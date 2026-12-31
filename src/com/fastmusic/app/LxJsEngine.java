package com.fastmusic.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 在隐藏 WebView 中运行用户手动添加的 JS 音源脚本：
 * 提供 globalThis.lx 兼容层（request/on/send/utils/currentScriptInfo 等），
 * 由脚本自己决定搜索与解析逻辑，原生只负责桥接网络请求与回传结果。
 */
public final class LxJsEngine {
    private static final String TAG = "FastMusicLxJs";
    private static final String BASE_URL = "https://fastmusic.local/";
    private static final Map<String, LxJsEngine> ENGINES = new ConcurrentHashMap<>();
    private static final Map<String, String> SCRIPT_CACHE = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService HTTP_POOL = Executors.newFixedThreadPool(16);

    private final String key;
    private final WebView web;
    private final ArrayBlockingQueue<String> resultQueue = new ArrayBlockingQueue<>(4);
    private final CountDownLatch pageLatch = new CountDownLatch(1);
    private CountDownLatch initLatch = new CountDownLatch(1);
    private volatile boolean pageReady = false;
    private volatile boolean inited = false;
    private volatile String loadedUrl = "";
    private volatile String currentToken = "";
    private final String scriptRaw;

    private LxJsEngine(Context ctx, String key, String scriptRaw) {
        this.key = key;
        this.scriptRaw = scriptRaw == null ? "" : scriptRaw;
        this.web = new WebView(ctx.getApplicationContext());
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(false);
        try {
            ws.setAllowFileAccessFromFileURLs(false);
            ws.setAllowUniversalAccessFromFileURLs(false);
        } catch (Throwable ignored) {
        }
        web.setBackgroundColor(0x00000000);
        web.addJavascriptInterface(new Bridge(), "AndroidLx");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                Log.w(TAG, "[" + key + "] pageError " + errorCode + " " + description + " " + failingUrl);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                Log.d(TAG, "[" + key + "] pageFinished " + url);
                if (url == null || url.startsWith("about:")) return;
                pageReady = true;
                pageLatch.countDown();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage cm) {
                if (cm != null) Log.d(TAG, "[" + key + "] " + cm.message());
                return true;
            }
        });
        web.loadDataWithBaseURL(BASE_URL, SHIM_HTML, "text/html", "utf-8", null);
    }

    // ==================== 对外入口 ====================

    static final class Resolved {
        String url;
        int candidateIndex = -1;
    }

    static String resolve(Context ctx, String key, String scriptUrl, String accelUrl, List<SourceApi.Candidate> candidates) {
        return resolve(ctx, key, scriptUrl, accelUrl, candidates, "128k");
    }

    /** quality：128k / 320k / flac / flac24bit，传给音源脚本 musicUrl(info.type)。 */
    static String resolve(Context ctx, String key, String scriptUrl, String accelUrl, List<SourceApi.Candidate> candidates, String quality) {
        Resolved r = resolveHit(ctx, key, scriptUrl, accelUrl, candidates, quality);
        return r == null ? null : r.url;
    }

    /** 与 resolve 相同，但额外返回命中的候选下标，供多音源评分排序。 */
    static Resolved resolveHit(Context ctx, String key, String scriptUrl, String accelUrl, List<SourceApi.Candidate> candidates, String quality) {
        return resolveHit(ctx, key, scriptUrl, accelUrl, candidates, quality, 0);
    }

    /**
     * 第五十六轮：从候选列表的 startIndex 开始让脚本逐个尝试（前面返回的直链探测不可播时，从下一个候选继续）。
     */
    static Resolved resolveHit(Context ctx, String key, String scriptUrl, String accelUrl, List<SourceApi.Candidate> candidates, String quality, int startIndex) {
        if (ctx == null || key == null || key.isEmpty() || candidates == null || candidates.isEmpty()) return null;
        if (startIndex < 0) startIndex = 0;
        if (startIndex >= candidates.size()) return null;
        String script = fetchScript(scriptUrl, accelUrl);
        if (script == null || script.trim().isEmpty()) return null;
        LxJsEngine engine = getOrCreate(ctx, key, scriptUrl, script);
        if (engine == null) return null;
        return engine.run(scriptUrl, script, candidates, quality, startIndex);
    }

    /** 启动时后台预热：提前拉脚本、建 WebView、注入 shim 并等待 inited，避免第一次匹配被 3s 超时切掉。 */
    static void warmup(Context ctx, String key, String scriptUrl, String accelUrl) {
        try {
            if (ctx == null || key == null || key.isEmpty() || scriptUrl == null || scriptUrl.trim().isEmpty()) return;
            String script = fetchScript(scriptUrl, accelUrl);
            if (script == null || script.trim().isEmpty()) return;
            LxJsEngine engine = getOrCreate(ctx, key, scriptUrl, script);
            if (engine != null) engine.ensureInit(scriptUrl, script);
        } catch (Throwable ignored) {
        }
    }

    private static LxJsEngine getOrCreate(Context ctx, String key, String scriptUrl, String script) {
        String engineKey = key + ":" + Integer.toHexString((scriptUrl == null ? "" : scriptUrl).hashCode());
        LxJsEngine engine = ENGINES.get(engineKey);
        if (engine != null) return engine;
        final CountDownLatch latch = new CountDownLatch(1);
        final LxJsEngine[] holder = new LxJsEngine[1];
        final Context app = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    holder[0] = new LxJsEngine(app, key, script);
                } catch (Throwable e) {
                    Log.w(TAG, "create webview fail", e);
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            if (!latch.await(6, TimeUnit.SECONDS)) return null;
        } catch (Throwable e) {
            return null;
        }
        engine = holder[0];
        if (engine == null) return null;
        ENGINES.put(engineKey, engine);
        return engine;
    }

    private static String fetchScript(String url, String accel) {
        if (url == null || url.trim().isEmpty()) return null;
        String cacheKey = url.trim();
        String cached = SCRIPT_CACHE.get(cacheKey);
        if (cached != null) return cached;
        List<String> urls = new ArrayList<>();
        if (accel != null && !accel.trim().isEmpty()) urls.add(accel.trim());
        urls.add(url.trim());
        String low = url.trim().toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("https://raw.githubusercontent.com/")) {
            String proxy = "https://gh-proxy.org/" + url.trim();
            if (!urls.contains(proxy)) urls.add(proxy);
        }
        for (String u : urls) {
            try {
                String body = OnlineApi.get(u, 8000, 15000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36", null);
                if (body != null && body.length() > 50) {
                    SCRIPT_CACHE.put(cacheKey, body);
                    return body;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private synchronized boolean ensureInit(final String scriptUrl, final String script) {
        try {
            if (Thread.currentThread().isInterrupted()) return false;
            if (scriptUrl != null && scriptUrl.equals(loadedUrl) && inited) return true;
            if (!pageReady) {
                if (!pageLatch.await(8, TimeUnit.SECONDS)) return false;
            }
            if (!scriptUrl.equals(loadedUrl) || !inited) {
                if (!pageReady) {
                    if (!pageLatch.await(8, TimeUnit.SECONDS)) return false;
                }
                Thread.sleep(120);
                if (!loadedUrl.isEmpty()) {
                    // 重新载入干净的 shim 页面，避免上一次脚本的全局状态残留
                    pageReady = false;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            web.loadDataWithBaseURL(BASE_URL, SHIM_HTML, "text/html", "utf-8", null);
                        }
                    });
                    for (int i = 0; i < 60 && !pageReady; i++) Thread.sleep(50);
                    if (!pageReady) return false;
                }
                final CountDownLatch diag = new CountDownLatch(1);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        web.evaluateJavascript("location.href+'|'+(document.body?document.body.innerHTML.length:-1)+'|'+typeof window.lx", new android.webkit.ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                Log.d(TAG, "[" + key + "] diag " + value);
                                diag.countDown();
                            }
                        });
                    }
                });
                diag.await(3, TimeUnit.SECONDS);
                initLatch = new CountDownLatch(1);
                inited = false;
                final CountDownLatch shimDone = new CountDownLatch(1);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        web.evaluateJavascript(SHIM_JS, new android.webkit.ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                Log.d(TAG, "[" + key + "] shim injected");
                                shimDone.countDown();
                            }
                        });
                    }
                });
                shimDone.await(3, TimeUnit.SECONDS);
                final String quotedScript = JSONObject.quote(script);
                final CountDownLatch evalDone = new CountDownLatch(1);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        web.evaluateJavascript("window.__SCRIPT_RAW__=" + quotedScript + ";(function(){try{" + script + "\n}catch(e){console.error('SCRIPT_ERR:'+e);}})();", new android.webkit.ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                evalDone.countDown();
                            }
                        });
                    }
                });
                evalDone.await(5, TimeUnit.SECONDS);
                // 等待脚本初始化完成（多数脚本会异步发 inited）
                initLatch.await(5, TimeUnit.SECONDS);
                loadedUrl = scriptUrl;
                Log.d(TAG, "[" + key + "] init done inited=" + inited);
                if (!inited) Log.w(TAG, "[" + key + "] inited timeout, continue anyway");
            }
            return true;
        } catch (Throwable e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return false;
        }
    }

    // 同一个音源共享一个 WebView / currentToken，必须串行执行：
    // 否则当前播放匹配与后台预匹配同时命中同一音源时会互相覆盖 token，导致结果被丢弃、看起来卡死无音源。
    private synchronized Resolved run(final String scriptUrl, final String script, final List<SourceApi.Candidate> candidates, final String quality, final int startIndex) {
        try {
            if (Thread.currentThread().isInterrupted()) return null;
            if (!ensureInit(scriptUrl, script)) return null;
            if (Thread.currentThread().isInterrupted()) return null;

            // 构造候选平台参数（JSON 数组）
            JSONArray arr = new JSONArray();
            for (SourceApi.Candidate c : candidates) {
                JSONObject o = new JSONObject();
                o.put("source", c.platform);
                JSONObject info = new JSONObject();
                info.put("type", quality == null || quality.isEmpty() ? "128k" : quality);
                info.put("musicInfo", c.musicInfo);
                o.put("info", info);
                arr.put(o);
            }
            String token = "t" + System.nanoTime();
            currentToken = token;
            resultQueue.clear();
            final String js = "window.__lxRun(" + JSONObject.quote(token) + "," + JSONObject.quote(arr.toString()) + "," + startIndex + ");";
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    web.evaluateJavascript(js, null);
                }
            });
            String raw;
            try {
                raw = resultQueue.poll(14, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                Log.d(TAG, "[" + key + "] resolve interrupted");
                return null;
            }
            if (raw != null && raw.startsWith("__STALE__:")) return null;
            Log.d(TAG, "[" + key + "] resolve result=" + raw);
            if (raw == null) return null;
            int idx = -1;
            String res = raw;
            int nl = raw.indexOf('\n');
            if (nl > 0) {
                res = raw.substring(0, nl);
                String meta = raw.substring(nl + 1);
                if (meta.startsWith("IDX:")) {
                    try {
                        idx = Integer.parseInt(meta.substring(4).trim());
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (res.startsWith("ERR:")) {
                Log.w(TAG, "[" + key + "] resolve fail " + res);
                return null;
            }
            if (res.startsWith("http://")) res = "https://" + res.substring(7);
            if (!res.startsWith("http")) return null;
            Resolved out = new Resolved();
            out.url = res;
            out.candidateIndex = idx;
            return out;
        } catch (Throwable e) {
            Log.w(TAG, "[" + key + "] run error", e);
            return null;
        }
    }

    // ==================== JS Bridge ====================

    public final class Bridge {
        @JavascriptInterface
        public void http(final String id, final String url, final String optionsJson) {
            HTTP_POOL.execute(new Runnable() {
                @Override
                public void run() {
                    String err = "";
                    int status = 0;
                    String body = "";
                    JSONObject headersOut = new JSONObject();
                    HttpURLConnection conn = null;
                    try {
                        JSONObject opt = new JSONObject(optionsJson == null || optionsJson.isEmpty() ? "{}" : optionsJson);
                        String method = opt.optString("method", "GET").toUpperCase();
                        int timeout = opt.optInt("timeout", 12000);
                        if (timeout > 15000) timeout = 15000;
                        if (timeout < 3000) timeout = 3000;
                        URL u = new URL(url);
                        conn = (HttpURLConnection) u.openConnection();
                        conn.setConnectTimeout(Math.min(8000, timeout));
                        conn.setReadTimeout(timeout);
                        conn.setInstanceFollowRedirects(true);
                        conn.setRequestMethod(method);
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                        JSONObject hs = opt.optJSONObject("headers");
                        if (hs != null) {
                            Iterator<String> it = hs.keys();
                            while (it.hasNext()) {
                                String k = it.next();
                                Object v = hs.opt(k);
                                if (v != null) conn.setRequestProperty(k, String.valueOf(v));
                            }
                        }
                        Object bodyObj = opt.opt("body");
                        if (bodyObj != null && !"GET".equals(method) && !"HEAD".equals(method)) {
                            String bodyStr;
                            if (bodyObj instanceof JSONObject || bodyObj instanceof JSONArray) bodyStr = bodyObj.toString();
                            else bodyStr = String.valueOf(bodyObj);
                            conn.setDoOutput(true);
                            byte[] data = bodyStr.getBytes("UTF-8");
                            if (conn.getRequestProperty("Content-Type") == null) {
                                conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
                            }
                            OutputStream os = conn.getOutputStream();
                            os.write(data);
                            os.flush();
                            os.close();
                        }
                        status = conn.getResponseCode();
                        InputStream in = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
                        body = readLimited(in, 2 * 1024 * 1024);
                        Map<String, List<String>> hf = conn.getHeaderFields();
                        if (hf != null) {
                            for (Map.Entry<String, List<String>> e : hf.entrySet()) {
                                String k = e.getKey();
                                if (k == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                                StringBuilder sb = new StringBuilder();
                                for (String v : e.getValue()) {
                                    if (sb.length() > 0) sb.append("; ");
                                    sb.append(v);
                                }
                                headersOut.put(k.toLowerCase(java.util.Locale.ROOT), sb.toString());
                            }
                        }
                    } catch (Throwable e) {
                        err = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                    } finally {
                        if (conn != null) try {
                            conn.disconnect();
                        } catch (Throwable ignored) {
                        }
                    }
                    final String fErr = err;
                    final int fStatus = status;
                    final String fBody = body;
                    final String fHeaders = headersOut.toString();
                    final String fId = id;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            String js = "window.__lxResp(" + JSONObject.quote(fId) + "," + JSONObject.quote(fErr) + ","
                                    + fStatus + "," + JSONObject.quote(fBody) + "," + JSONObject.quote(fHeaders) + ");";
                            web.evaluateJavascript(js, null);
                        }
                    });
                }
            });
        }

        @JavascriptInterface
        public void onEvent(String event, String data) {
            Log.d(TAG, "[" + key + "] event " + event);
            if ("inited".equals(event)) {
                inited = true;
                try {
                    initLatch.countDown();
                } catch (Throwable ignored) {
                }
            }
        }

        @JavascriptInterface
        public void result(String token, String url, String err) {
            // 丢弃上一次已超时/已切歌请求的迟到结果，避免污染当前歌曲的匹配
            if (token == null || !token.equals(currentToken)) return;
            if (url != null && url.startsWith("http")) {
                resultQueue.offer(url + (err != null && err.startsWith("IDX:") ? "\n" + err : ""));
            } else {
                resultQueue.offer("ERR:" + (err == null ? "" : err));
            }
        }
    }

    private static String readLimited(InputStream in, int limit) {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                int allow = Math.min(n, limit - total);
                if (allow <= 0) break;
                bos.write(buf, 0, allow);
                total += allow;
                if (total >= limit) break;
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
        try {
            return bos.toString("UTF-8");
        } catch (Throwable e) {
            return new String(bos.toByteArray());
        }
    }

    // ==================== 兼容层 ====================

        private static final String SHIM_JS =
            "window.__SCRIPT_RAW__='';window.__lxHandlers={};window.__lxPending={};window.__lxSeq=0;window.__lxInited=false;function __lxParse(t){try{return JSON.parse(t)}catch(e){return t}}function __md5(str){var s=encodeURIComponent(String(str));var b=[];for(var i=0;i<s.length;i++){if(s.charAt(i)==='%'){b.push(parseInt(s.substr(i+1,2),16));i+=2}else b.push(s.charCodeAt(i))}var n=b.length;b.push(128);while(b.length%64!==56)b.push(0);var bl=n*8;b.push(bl&255,(bl>>>8)&255,(bl>>>16)&255,(bl>>>24)&255,0,0,0,0);var A=1732584193,B=-271733879,C=-1732584194,D=271733878;function F(x,y,z){return (x&y)|((~x)&z)}function G(x,y,z){return (x&z)|(y&(~z))}function H(x,y,z){return x^y^z}function I(x,y,z){return y^(x|(~z))}function rot(x,c){return (x<<c)|(x>>>(32-c))}var K=[-680876936,-389564586,606105819,-1044525330,-176418897,1200080426,-1473231341,-45705983,1770035416,-1958414417,-42063,-1990404162,1804603682,-40341101,-1502002290,1236535329,-165796510,-1069501632,643717713,-373897302,-701558691,38016083,-660478335,-405537848,568446438,-1019803690,-187363961,1163531501,-1444681467,-51403784,1735328473,-1926607734,1839030562,-35309556,-1530992060,1272893353,-155497632,-1094730640,681279174,-358537222,-722521979,76029189,-640364487,-421815835,530742520,-995338651,718787259,-343485551];var S=[7,12,17,22,5,9,14,20,4,11,16,23,6,10,15,21];for(var off=0;off<b.length;off+=64){var w=[];for(var j=0;j<64;j+=4)w[j>>2]=b[off+j]|(b[off+j+1]<<8)|(b[off+j+2]<<16)|(b[off+j+3]<<24);var a0=A,b0=B,c0=C,d0=D;for(var i=0;i<64;i++){var f0,g;if(i<16){f0=F(b0,c0,d0);g=i}else if(i<32){f0=G(b0,c0,d0);g=(5*i+1)%16}else if(i<48){f0=H(b0,c0,d0);g=(3*i+5)%16}else{f0=I(b0,c0,d0);g=(7*i)%16}var tmp=d0;var sum=(a0+f0+K[i]+w[g])|0;var nb=(b0+rot(sum,S[i%4]))|0;d0=c0;c0=b0;b0=nb;a0=tmp}A=(A+a0)|0;B=(B+b0)|0;C=(C+c0)|0;D=(D+d0)|0}function hx(x){var t='0123456789abcdef';var out='';for(var i=0;i<4;i++){var v=(x>>>(i*8))&255;out+=t.charAt((v>>>4)&15)+t.charAt(v&15)}return out}return hx(A)+hx(B)+hx(C)+hx(D)}window.lx={EVENT_NAMES:{request:'request',inited:'inited',updateAlert:'updateAlert'},env:'mobile',version:'2.12.6',get currentScriptInfo(){return {rawScript:window.__SCRIPT_RAW__||''}},on:function(ev,fn){window.__lxHandlers[ev]=fn},send:function(ev,data){if(ev==='inited'){window.__lxInited=true;}try{AndroidLx.onEvent(String(ev),JSON.stringify(data||{}))}catch(e){}},request:function(url,options,cb){var id=++window.__lxSeq;window.__lxPending[String(id)]=cb;try{AndroidLx.http(String(id),String(url),JSON.stringify(options||{}))}catch(e){delete window.__lxPending[String(id)];try{cb(String(e))}catch(_){}}},utils:{buffer:{from:function(v,enc){if(typeof v==='string'){if(enc==='base64'){var bin=atob(v);var arr=new Uint8Array(bin.length);for(var i=0;i<bin.length;i++)arr[i]=bin.charCodeAt(i);return arr}if(enc==='hex'){var out=[];for(var i=0;i<v.length;i+=2)out.push(parseInt(v.substr(i,2),16));return new Uint8Array(out)}var es=encodeURIComponent(v);var bs=[];for(var i=0;i<es.length;i++){if(es.charAt(i)==='%'){bs.push(pars" +
            "eInt(es.substr(i+1,2),16));i+=2}else bs.push(es.charCodeAt(i))}return new Uint8Array(bs)}return new Uint8Array(v)},bufToString:function(buf,enc){var u=buf instanceof Uint8Array?buf:new Uint8Array(buf);var s='';for(var i=0;i<u.length;i++)s+=String.fromCharCode(u[i]);if(enc==='base64')return btoa(s);if(enc==='hex'){var h='';for(var i=0;i<u.length;i++)h+=('0'+u[i].toString(16)).slice(-2);return h}try{return decodeURIComponent(escape(s))}catch(e){return s}}},crypto:{md5:function(str){return __md5(str)},aesEncrypt:function(){throw new Error('aesEncrypt not supported')}}}};window.__lxResp=function(id,err,status,bodyText,headers){var cb=window.__lxPending[String(id)];if(!cb)return;delete window.__lxPending[String(id)];if(err){try{cb(err)}catch(e){}return}try{cb(null,{statusCode:status,status:status,body:__lxParse(bodyText),headers:__lxParse(headers)||{}})}catch(e){try{cb(String(e))}catch(_){}}};window.__lxRun=function(token,candsJson,startIdx){var cands=JSON.parse(candsJson);var h=window.__lxHandlers['request'];if(!h){AndroidLx.result(token,'','no handler');return}var last='';function step(i){if(i>=cands.length){AndroidLx.result(token,'','no url '+(last||''));return}var c=cands[i];try{var r=h({action:'musicUrl',source:c.source,info:c.info});Promise.resolve(r).then(function(u){if(typeof u==='string'&&u.indexOf('http')===0){AndroidLx.result(token,u,'IDX:'+i)}else{step(i+1)}},function(e){last=String(e);step(i+1)})}catch(e){last=String(e);step(i+1)}}step(startIdx||0)};";

    private static final String SHIM_HTML =
            "<!doctype html><html><head><meta charset=\"utf-8\"></head><body></body></html>";

}