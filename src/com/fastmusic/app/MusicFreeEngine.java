package com.fastmusic.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * MusicFree 协议插件运行时：在隐藏 WebView 中加载 MusicFree 插件脚本，
 * 提供 module.exports / require(axios、crypto-js、he、dayjs、qs、big-integer) / env.userVariables
 * 兼容层，网络与 Cookie 由原生桥接完成。每个插件独立一个 WebView，互不污染全局变量。
 *
 * 第六十九轮：插件体积普遍 400KB~800KB，直接 evaluateJavascript 注入会超过 WebView IPC 限制
 * 导致脚本被截断（Uncaught SyntaxError: missing ) after argument list）。改为把依赖库、兼容层、
 * 变量与插件脚本写到应用私有目录的本地文件，通过 file:// 页面加载，彻底避开 IPC 大小限制。
 */
final class MusicFreeEngine {
    private static final String TAG = "FastMusicMF";
    private static final String COOKIE_SP = "fastmusic_mf_cookies";
    private static final Map<String, MusicFreeEngine> ENGINES = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService HTTP_POOL = Executors.newFixedThreadPool(16);
    private static final String[] LIBS = {"axios.min.js", "crypto-js.min.js", "he.min.js", "dayjs.min.js", "qs.min.js", "big-integer.min.js"};
    private static volatile boolean runtimePrepared = false;

    private final Context appCtx;
    private final String key;
    private final String safeKey;
    private final WebView web;
    private final ArrayBlockingQueue<String> resultQueue = new ArrayBlockingQueue<>(4);
    private volatile CountDownLatch pageLatch = new CountDownLatch(1);
    private volatile boolean pageReady = false;
    private volatile String loadedScriptHash = "";
    private volatile String loadedVars = "";
    private volatile String currentToken = "";
    private long callSeq = 0;

    private MusicFreeEngine(Context ctx, String key) {
        this.appCtx = ctx.getApplicationContext();
        this.key = key == null ? "" : key;
        this.safeKey = safeName(this.key);
        prepareRuntime(appCtx);
        this.web = new WebView(appCtx);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(false);
        // 需要从私有目录加载本地 JS 依赖与插件脚本（file:// 子资源）
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(false);
        try {
            ws.setAllowFileAccessFromFileURLs(true);
            ws.setAllowUniversalAccessFromFileURLs(false);
        } catch (Throwable ignored) {
        }
        web.setBackgroundColor(0x00000000);
        web.addJavascriptInterface(new Bridge(), "AndroidMf");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (url == null || url.startsWith("about:")) return;
                pageReady = true;
                pageLatch.countDown();
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                Log.w(TAG, "[" + key + "] pageError " + errorCode + " " + description);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage cm) {
                if (cm != null) Log.d(TAG, "[" + key + "] " + cm.message());
                return true;
            }
        });
    }

    private static String safeName(String s) {
        if (s == null) return "x";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-') sb.append(c);
            else sb.append('_');
        }
        return sb.length() == 0 ? "x" : sb.toString();
    }

    private static String readAsset(Context ctx, String name) {
        try {
            InputStream in = ctx.getAssets().open("mf/" + name);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable e) {
            Log.w(TAG, "read asset fail " + name, e);
            return "";
        }
    }

    private static void writeFile(File f, String text) {
        try {
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(text.getBytes("UTF-8"));
            fo.flush();
            fo.close();
        } catch (Throwable t) {
            Log.w(TAG, "write fail " + f, t);
        }
    }

    /** 把 JS 依赖库与兼容层写入 files/mf_runtime（只写一次）。 */
    private static synchronized void prepareRuntime(Context ctx) {
        if (runtimePrepared) return;
        try {
            File dir = new File(ctx.getFilesDir(), "mf_runtime");
            if (!dir.exists()) dir.mkdirs();
            for (String lib : LIBS) {
                File f = new File(dir, lib);
                if (!f.exists() || f.length() == 0) writeFile(f, readAsset(ctx, lib));
            }
            File shim = new File(dir, "mf_shim.js");
            writeFile(shim, SHIM_JS);
            runtimePrepared = true;
        } catch (Throwable t) {
            Log.w(TAG, "prepareRuntime fail", t);
        }
    }

    private File runtimeDir() {
        File d = new File(appCtx.getFilesDir(), "mf_runtime");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    // ==================== 对外入口 ====================

    static MusicFreeEngine get(Context ctx, String key) {
        if (ctx == null || key == null || key.isEmpty()) return null;
        AppCtx.set(ctx);
        MusicFreeEngine e = ENGINES.get(key);
        if (e != null) return e;
        final CountDownLatch latch = new CountDownLatch(1);
        final MusicFreeEngine[] holder = new MusicFreeEngine[1];
        final Context app = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    holder[0] = new MusicFreeEngine(app, key);
                } catch (Throwable t) {
                    Log.w(TAG, "create webview fail", t);
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            if (!latch.await(8, TimeUnit.SECONDS)) return null;
        } catch (Throwable ignored) {
            return null;
        }
        e = holder[0];
        if (e == null) return null;
        MusicFreeEngine old = ENGINES.putIfAbsent(key, e);
        if (old != null) return old;
        return e;
    }

    /** 后台预热：提前创建 WebView，避免首次搜索/播放时等待。 */
    static void warmup(final Context ctx, final String key) {
        if (ctx == null || key == null || key.isEmpty()) return;
        HTTP_POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    get(ctx, key);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 仅解析插件元数据，解析完成后释放临时 WebView，避免一次导入长期占用大量内存。 */
    static String describe(Context ctx, String key, String script) {
        MusicFreeEngine e = get(ctx, key);
        if (e == null) return null;
        try {
            return e.describeInternal(script);
        } finally {
            release(key);
        }
    }

    static void release(String key) {
        if (key == null || key.isEmpty()) return;
        final MusicFreeEngine e = ENGINES.remove(key);
        if (e == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    e.web.stopLoading();
                    e.web.destroy();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 调用插件方法，返回 JSON 字符串结果；失败返回 null。 */
    static String invoke(Context ctx, String key, String script, String varsJson, String method, String argsJson, long timeoutMs) {
        MusicFreeEngine e = get(ctx, key);
        if (e == null) return null;
        return e.invokeInternal(script, varsJson, method, argsJson, timeoutMs);
    }

    /** 仅更新插件变量并重新加载脚本（扫码登录成功后调用）。 */
    static void reloadVariables(Context ctx, String key, String script, String varsJson) {
        MusicFreeEngine e = get(ctx, key);
        if (e == null) return;
        e.reloadVarsOnly(script, varsJson);
    }

    private static int hash(String s) {
        return s == null ? 0 : s.hashCode();
    }

    private boolean ensurePage() {
        if (pageReady) return true;
        try {
            return pageLatch.await(9, TimeUnit.SECONDS) && pageReady;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private String pageHtml() {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head><body><script>");
        sb.append("window.onerror=function(m,s,l,c,e){window.__mfLoadError=String(m);try{console.error('MF_JS_ERR:'+m+' @'+l+':'+c);}catch(x){}};");
        sb.append("</script>");
        for (String lib : LIBS) sb.append("<script src=\"").append(lib).append("\"></script>");
        sb.append("<script src=\"mf_shim.js\"></script>");
        sb.append("<script src=\"mf_vars_").append(safeKey).append(".js\"></script>");
        sb.append("<script src=\"mf_plugin_").append(safeKey).append(".js\"></script>");
        sb.append("<script>try{window.__mfPlugin=(window.module&&window.module.exports)||(typeof module!=='undefined'&&module.exports)||{};}catch(e){window.__mfLoadError=String(e);}window.__mfReady=true;</script>");
        sb.append("</body></html>");
        return sb.toString();
    }

    private static String varsJs(String varsJson) {
        String vars = varsJson == null || varsJson.trim().isEmpty() ? "{}" : varsJson.trim();
        return "window.env={userVariables:" + vars + ",getUserVariables:function(){return window.env.userVariables},appVersion:'0.0.50',os:'android',lang:'zh-CN'};\n" +
                "window.process={platform:'android',version:'0.0.50',env:{}};\n" +
                "window.global=window;\n" +
                "window.module={exports:{}};window.exports=window.module.exports;\n" +
                "window.require=function(n){if(n==='axios')return window.axios;if(n==='crypto-js')return window.CryptoJS;if(n==='he')return window.he;if(n==='dayjs')return window.dayjs;if(n==='qs')return window.qs||window.Qs;if(n==='big-integer')return window.bigInt;if(n==='@react-native-cookies/cookies'||n==='react-native-cookies'||n==='@react-native-cookies/cookies/src')return window.__mfCookies;throw new Error('不支持的模块: '+n)};\n";
    }

    /** 写入插件脚本与变量并从本地文件加载页面；脚本或变量变化才重新加载。 */
    private boolean ensurePlugin(final String script, final String varsJson) {
        String s = script == null ? "" : script;
        String v = varsJson == null || varsJson.trim().isEmpty() ? "{}" : varsJson.trim();
        String sig = Integer.toHexString(hash(s)) + ":" + s.length() + ":" + Integer.toHexString(hash(v));
        if (sig.equals(loadedScriptHash) && v.equals(loadedVars) && pageReady) return true;
        try {
            File dir = runtimeDir();
            File html = new File(dir, "mf_page_" + safeKey + ".html");
            if (!sig.equals(loadedScriptHash) || !html.exists()) writeFile(new File(dir, "mf_plugin_" + safeKey + ".js"), s);
            if (!v.equals(loadedVars) || !(new File(dir, "mf_vars_" + safeKey + ".js")).exists()) {
                writeFile(new File(dir, "mf_vars_" + safeKey + ".js"), varsJs(v));
            }
            writeFile(html, pageHtml());
            final CountDownLatch done = new CountDownLatch(1);
            pageReady = false;
            pageLatch = done;
            final String fileUrl = "file://" + html.getAbsolutePath();
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        web.loadUrl(fileUrl);
                    } catch (Throwable t) {
                        Log.w(TAG, "[" + key + "] loadUrl fail", t);
                        pageLatch.countDown();
                    }
                }
            });
            boolean ok = done.await(14, TimeUnit.SECONDS);
            if (!ok) {
                Log.w(TAG, "[" + key + "] page load timeout");
                return false;
            }
            loadedScriptHash = sig;
            loadedVars = v;
            // 页面脚本若语法出错，__mfLoadError 会有值，插件对象为空
            String err = evalJsonRaw("(window.__mfLoadError||'')", 3000L);
            if (err != null && !err.isEmpty()) {
                Log.w(TAG, "[" + key + "] load error " + err);
                loadedScriptHash = "";
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "[" + key + "] ensurePlugin fail", t);
            return false;
        }
    }

    private String evalJson(String js, long timeoutMs) {
        if (!ensurePage()) return null;
        return evalJsonRaw(js, timeoutMs);
    }

    private String evalJsonRaw(final String js, long timeoutMs) {
        final CountDownLatch done = new CountDownLatch(1);
        final String[] out = {null};
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    web.evaluateJavascript(js, new android.webkit.ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                            out[0] = value;
                            done.countDown();
                        }
                    });
                } catch (Throwable t) {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) return null;
        } catch (Throwable ignored) {
            return null;
        }
        String v = out[0];
        if (v == null || "null".equals(v)) return null;
        // WebView ValueCallback 会给 JSON 字符串再加一层 JSON 引号，这里统一还原
        try {
            if (v.startsWith("\"") && v.endsWith("\"")) {
                v = new org.json.JSONArray("[" + v + "]").getString(0);
            }
        } catch (Throwable ignored) {
        }
        return v;
    }

    private synchronized String describeInternal(String script) {
        try {
            if (!ensurePlugin(script, "{}")) return null;
            return evalJsonRaw("(function(){try{var p=window.__mfPlugin||{};var o={platform:p.platform||'',name:p.name||'',version:p.version||'',author:p.author||'',description:p.description||'',primaryKey:p.primaryKey||'',supportedQualities:p.supportedQualities||[],userVariables:p.userVariables||[],loginMethods:p.loginMethods||[],supportedSearchType:p.supportedSearchType||[],hasSearch:typeof p.search==='function',hasMedia:typeof p.getMediaSource==='function',hasTopLists:typeof p.getTopLists==='function',hasTopDetail:typeof p.getTopListDetail==='function',hasSheets:typeof p.getRecommendSheetsByTag==='function',hasSheetInfo:typeof p.getMusicSheetInfo==='function',hasLyric:typeof p.getLyric==='function',hasLogin:typeof p.getLoginSession==='function'&&typeof p.pollLoginStatus==='function'};return JSON.stringify(o);}catch(e){return JSON.stringify({error:String(e)})}})()", 6000L);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private synchronized String invokeInternal(final String script, final String varsJson, final String method, final String argsJson, long timeoutMs) {
        try {
            if (!ensurePlugin(script, varsJson)) return null;
            final String token = "c" + (++callSeq) + "_" + System.nanoTime();
            currentToken = token;
            resultQueue.clear();
            final String args = argsJson == null || argsJson.trim().isEmpty() ? "[]" : argsJson;
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        String js = "(function(){var t=" + JSONObject.quote(token) + ",m=" + JSONObject.quote(method) + ",a=" + JSONObject.quote(args) + ";try{var p=window.__mfPlugin;if(!p)throw new Error('插件未加载');var f=p[m];if(typeof f!=='function')throw new Error('插件不支持 '+m);var r=f.apply(p,JSON.parse(a));Promise.resolve(r).then(function(v){AndroidMf.result(t,true,JSON.stringify(v===undefined?null:v),'')},function(e){AndroidMf.result(t,false,'',String(e&&e.message||e))});}catch(e){AndroidMf.result(t,false,'',String(e&&e.message||e));}})();";
                        web.evaluateJavascript(js, null);
                    } catch (Throwable ignored) {
                    }
                }
            });
            String raw;
            try {
                raw = resultQueue.poll(Math.max(1500L, timeoutMs), TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return null;
            }
            if (raw == null) return null;
            if (raw.startsWith("OK:")) return raw.substring(3);
            Log.d(TAG, "[" + key + "] " + method + " fail " + raw);
            return null;
        } catch (Throwable t) {
            Log.w(TAG, "[" + key + "] invoke error", t);
            return null;
        }
    }

    private void reloadVarsOnly(final String script, final String varsJson) {
        try {
            ensurePlugin(script, varsJson);
        } catch (Throwable ignored) {
        }
    }

    // ==================== JS Bridge ====================

    private static String quote(String s) {
        try {
            return JSONObject.quote(s == null ? "" : s);
        } catch (Throwable ignored) {
            return "\"\"";
        }
    }

    public final class Bridge {
        @JavascriptInterface
        public void http(final String id, final String url, final String optionsJson) {
            HTTP_POOL.execute(new Runnable() {
                @Override
                public void run() {
                    String err = "";
                    int status = 0;
                    String body = "";
                    String bodyB64 = "";
                    JSONObject headersOut = new JSONObject();
                    try {
                        JSONObject opt = new JSONObject(optionsJson == null || optionsJson.isEmpty() ? "{}" : optionsJson);
                        String method = opt.optString("method", "GET").toUpperCase(Locale.ROOT);
                        int timeout = opt.optInt("timeout", 15000);
                        if (timeout > 30000) timeout = 30000;
                        if (timeout < 1500) timeout = 1500;
                        String responseType = opt.optString("responseType", "");
                        JSONObject hs = opt.optJSONObject("headers");
                        String explicitCookie = null;
                        if (hs != null) {
                            Iterator<String> it = hs.keys();
                            while (it.hasNext()) {
                                String k = it.next();
                                if ("cookie".equalsIgnoreCase(k)) {
                                    Object v = hs.opt(k);
                                    if (v != null && !"null".equals(String.valueOf(v))) explicitCookie = String.valueOf(v);
                                }
                            }
                        }
                        String bodyStr = null;
                        Object bodyObj = opt.opt("body");
                        if (bodyObj != null && !"null".equals(String.valueOf(bodyObj)) && !"GET".equals(method) && !"HEAD".equals(method)) {
                            if (bodyObj instanceof JSONObject || bodyObj instanceof org.json.JSONArray) bodyStr = bodyObj.toString();
                            else bodyStr = String.valueOf(bodyObj);
                        }
                        HttpResult r = doHttpRequest(url, method, bodyStr, hs, explicitCookie, timeout);
                        err = r.err == null ? "" : r.err;
                        status = r.status;
                        headersOut = r.headers == null ? new JSONObject() : r.headers;
                        byte[] all = r.bytes == null ? new byte[0] : r.bytes;
                        body = new String(all, "UTF-8");
                        if ("arraybuffer".equals(responseType)) bodyB64 = Base64.encodeToString(all, Base64.NO_WRAP);
                        try {
                            if (err.isEmpty() && url != null && url.contains("passport.bilibili.com/x/passport-login/web/qrcode/poll")) {
                                JSONObject pollJson = new JSONObject(body);
                                JSONObject pollData = pollJson.optJSONObject("data");
                                String successUrl = pollData == null ? "" : pollData.optString("url", "");
                                if (successUrl != null && successUrl.contains("ticket=")) {
                                    JSONObject exHeaders = new JSONObject();
                                    exHeaders.put("Origin", "https://www.bilibili.com");
                                    exHeaders.put("Referer", "https://www.bilibili.com/");
                                    HttpResult ticketRes = doHttpRequest(successUrl, "GET", null, exHeaders, null, Math.min(timeout, 10000));
                                    mirrorBiliAuthCookies(ticketRes.cookies);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    } catch (Throwable e) {
                        err = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                    }
                    final String js = "window.__mfHttpResp(" + quote(id) + "," + quote(err) + "," + status + ","
                            + quote(body) + "," + quote(bodyB64) + "," + quote(headersOut.toString()) + ");";
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                web.evaluateJavascript(js, null);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
            });
        }

        @JavascriptInterface
        public String cookie(String action, String payloadJson) {
            try {
                JSONObject p = new JSONObject(payloadJson == null || payloadJson.isEmpty() ? "{}" : payloadJson);
                String act = action == null ? "" : action;
                if ("get".equals(act)) {
                    URL u = new URL(p.optString("url", ""));
                    return cookiesForUrl(u).toString();
                }
                if ("set".equals(act)) {
                    URL u = new URL(p.optString("url", ""));
                    JSONObject c = p.optJSONObject("cookie");
                    if (c != null) setCookieFromJs(u, c);
                    return "{\"ok\":true}";
                }
                if ("setFromResponse".equals(act)) {
                    URL u = new URL(p.optString("url", ""));
                    String resp = p.optString("response", "");
                    if (!resp.isEmpty()) {
                        List<String> list = new java.util.ArrayList<String>();
                        for (String line : resp.split("\\r?\\n")) if (!line.trim().isEmpty()) list.add(line.trim());
                        saveSetCookies(u, list);
                    }
                    return "{\"ok\":true}";
                }
                if ("clearAll".equals(act)) {
                    synchronized (JAR_LOCK) { jarSp().edit().remove(JAR_KEY).commit(); }
                    return "{\"ok\":true}";
                }
                return "{\"ok\":true}";
            } catch (Throwable e) {
                try {
                    return new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())).toString();
                } catch (Throwable ignored) {
                    return "{\"ok\":false}";
                }
            }
        }
        @JavascriptInterface
        public void result(String token, boolean ok, String payloadJson, String err) {
            if (token == null || !token.equals(currentToken)) return;
            if (ok) {
                resultQueue.offer("OK:" + (payloadJson == null ? "null" : payloadJson));
            } else {
                resultQueue.offer("ERR:" + (err == null ? "" : err));
            }
        }
    }

    private static final Object JAR_LOCK = new Object();
    private static final String JAR_KEY = "jar_v2";

    private static SharedPreferences jarSp() {
        return AppCtx.get().getSharedPreferences(COOKIE_SP, Context.MODE_PRIVATE);
    }

    private static JSONObject readJarUnlocked() {
        try {
            String s = jarSp().getString(JAR_KEY, "");
            if (s == null || s.isEmpty()) return new JSONObject();
            return new JSONObject(s);
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static void writeJarUnlocked(JSONObject jar) {
        try {
            jarSp().edit().putString(JAR_KEY, jar == null ? "{}" : jar.toString()).commit();
        } catch (Throwable ignored) {
        }
    }

    private static String defaultCookiePath(String urlPath) {
        if (urlPath == null || urlPath.isEmpty() || "/".equals(urlPath)) return "/";
        int idx = urlPath.lastIndexOf('/');
        if (idx <= 0) return "/";
        return urlPath.substring(0, idx);
    }

    private static boolean domainMatches(String host, String domain) {
        if (host == null || domain == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        domain = domain.toLowerCase(Locale.ROOT);
        if (domain.startsWith(".")) domain = domain.substring(1);
        if (domain.isEmpty()) return false;
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static boolean pathMatches(String reqPath, String cookiePath) {
        if (cookiePath == null || cookiePath.isEmpty()) cookiePath = "/";
        if (reqPath == null || reqPath.isEmpty()) reqPath = "/";
        if (reqPath.equals(cookiePath)) return true;
        if ("/".equals(cookiePath)) return true;
        return reqPath.startsWith(cookiePath.endsWith("/") ? cookiePath : cookiePath + "/");
    }

    private static long parseCookieDate(String v) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
            java.util.Date d = f.parse(v.trim());
            return d == null ? 0 : d.getTime();
        } catch (Throwable ignored) {
            try {
                java.text.SimpleDateFormat f2 = new java.text.SimpleDateFormat("EEE, dd-MMM-yyyy HH:mm:ss zzz", Locale.US);
                f2.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                java.util.Date d = f2.parse(v.trim());
                return d == null ? 0 : d.getTime();
            } catch (Throwable ignored2) {
                return 0;
            }
        }
    }

    private static void saveSetCookies(URL requestUrl, List<String> values) {
        if (requestUrl == null || values == null || values.isEmpty()) return;
        synchronized (JAR_LOCK) {
            try {
                JSONObject jar = readJarUnlocked();
                long now = System.currentTimeMillis();
                String host = requestUrl.getHost() == null ? "" : requestUrl.getHost().toLowerCase(Locale.ROOT);
                for (String sc : values) {
                    if (sc == null || sc.trim().isEmpty()) continue;
                    String[] parts = sc.split(";");
                    String nv = parts[0].trim();
                    int eq = nv.indexOf('=');
                    if (eq <= 0) continue;
                    String name = nv.substring(0, eq).trim();
                    String val = nv.substring(eq + 1).trim();
                    String domain = host;
                    String path = defaultCookiePath(requestUrl.getPath());
                    long expires = 0;
                    boolean del = false;
                    for (int i = 1; i < parts.length; i++) {
                        String a = parts[i].trim();
                        if (a.isEmpty()) continue;
                        int e2 = a.indexOf('=');
                        String k = (e2 >= 0 ? a.substring(0, e2) : a).trim().toLowerCase(Locale.ROOT);
                        String v = e2 >= 0 ? a.substring(e2 + 1).trim() : "";
                        if ("domain".equals(k) && !v.isEmpty()) {
                            v = v.toLowerCase(Locale.ROOT);
                            if (v.startsWith(".")) v = v.substring(1);
                            domain = v;
                        } else if ("path".equals(k) && !v.isEmpty()) {
                            path = v;
                        } else if ("max-age".equals(k)) {
                            try {
                                long sec = Long.parseLong(v);
                                if (sec <= 0) del = true;
                                else expires = now + sec * 1000L;
                            } catch (Throwable ignored) {
                            }
                        } else if ("expires".equals(k)) {
                            long t = parseCookieDate(v);
                            if (t > 0) expires = t;
                        }
                    }
                    String key = domain + "|" + path + "|" + name;
                    if (del || (expires > 0 && expires <= now)) {
                        jar.remove(key);
                    } else {
                        JSONObject c = new JSONObject();
                        c.put("v", val);
                        c.put("n", name);
                        c.put("d", domain);
                        c.put("p", path);
                        c.put("e", expires);
                        jar.put(key, c);
                    }
                }
                writeJarUnlocked(jar);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void setCookieFromJs(URL u, JSONObject c) {
        if (u == null || c == null) return;
        synchronized (JAR_LOCK) {
            try {
                JSONObject jar = readJarUnlocked();
                String name = c.optString("name", "").trim();
                String val = c.optString("value", "");
                if (name.isEmpty()) return;
                String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
                String domain = c.optString("domain", host);
                domain = domain == null ? host : domain.trim().toLowerCase(Locale.ROOT);
                if (domain.startsWith(".")) domain = domain.substring(1);
                if (domain.isEmpty()) domain = host;
                String path = c.optString("path", "/");
                if (path == null || path.isEmpty()) path = "/";
                long expires = 0;
                Object ex = c.opt("expires");
                if (ex instanceof Number) {
                    long t = ((Number) ex).longValue();
                    if (t > 0 && t < 100000000000L) t = t * 1000L;
                    expires = t;
                } else if (ex instanceof String) {
                    try {
                        expires = Long.parseLong((String) ex);
                        if (expires > 0 && expires < 100000000000L) expires = expires * 1000L;
                    } catch (Throwable ignored) {
                    }
                }
                String key = domain + "|" + path + "|" + name;
                JSONObject e = new JSONObject();
                e.put("v", val);
                e.put("n", name);
                e.put("d", domain);
                e.put("p", path);
                e.put("e", expires);
                jar.put(key, e);
                writeJarUnlocked(jar);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String cookieHeaderForUrl(URL url) {
        if (url == null) return "";
        synchronized (JAR_LOCK) {
            try {
                JSONObject jar = readJarUnlocked();
                String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
                String reqPath = url.getPath();
                if (reqPath == null || reqPath.isEmpty()) reqPath = "/";
                long now = System.currentTimeMillis();
                java.util.List<String> pairs = new java.util.ArrayList<String>();
                java.util.List<String> keys = new java.util.ArrayList<String>();
                Iterator<String> it = jar.keys();
                while (it.hasNext()) keys.add(it.next());
                boolean changed = false;
                for (String key : keys) {
                    JSONObject c = jar.optJSONObject(key);
                    if (c == null) continue;
                    long exp = c.optLong("e", 0);
                    if (exp > 0 && exp <= now) {
                        jar.remove(key);
                        changed = true;
                        continue;
                    }
                    if (!domainMatches(host, c.optString("d", ""))) continue;
                    if (!pathMatches(reqPath, c.optString("p", "/"))) continue;
                    String n = c.optString("n", "");
                    if (n.isEmpty()) continue;
                    pairs.add(n + "=" + c.optString("v", ""));
                }
                if (changed) writeJarUnlocked(jar);
                StringBuilder sb = new StringBuilder();
                for (String p : pairs) {
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(p);
                }
                return sb.toString();
            } catch (Throwable ignored) {
                return "";
            }
        }
    }

    private static JSONObject cookiesForUrl(URL url) {
        JSONObject out = new JSONObject();
        JSONObject cookies = new JSONObject();
        try {
            JSONObject jar = readJarUnlocked();
            String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
            String reqPath = url.getPath();
            if (reqPath == null || reqPath.isEmpty()) reqPath = "/";
            long now = System.currentTimeMillis();
            Iterator<String> it = jar.keys();
            while (it.hasNext()) {
                JSONObject c = jar.optJSONObject(it.next());
                if (c == null) continue;
                long exp = c.optLong("e", 0);
                if (exp > 0 && exp <= now) continue;
                if (!domainMatches(host, c.optString("d", ""))) continue;
                if (!pathMatches(reqPath, c.optString("p", "/"))) continue;
                String n = c.optString("n", "");
                if (n.isEmpty()) continue;
                JSONObject o = new JSONObject();
                o.put("name", n);
                o.put("value", c.optString("v", ""));
                o.put("domain", c.optString("d", ""));
                o.put("path", c.optString("p", "/"));
                if (exp > 0) o.put("expires", exp / 1000.0);
                cookies.put(n, o);
            }
        } catch (Throwable ignored) {
        }
        try {
            out.put("cookies", cookies);
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static final class HttpResult {
        String err = "";
        int status = 0;
        byte[] bytes = new byte[0];
        JSONObject headers = new JSONObject();
        JSONObject cookies = new JSONObject();
    }

    /** 读取当前 Cookie Jar 中适用于某个 URL 的 Cookie 请求头（供登录凭据兜底使用）。 */
    static String cookieHeader(Context ctx, String url) {
        try {
            return cookieHeaderForUrl(new URL(url));
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 把登录接口返回的 Cookie 字符串（a=b; c=d）写入 Cookie Jar，供插件后续请求自动携带。 */
    static void saveCookieHeader(String url, String cookieHeader) {
        if (cookieHeader == null || cookieHeader.trim().isEmpty()) return;
        try {
            URL u = new URL(url);
            List<String> list = new java.util.ArrayList<String>();
            for (String part : cookieHeader.split(";")) {
                String p = part == null ? "" : part.trim();
                if (!p.isEmpty()) list.add(p);
            }
            saveSetCookies(u, list);
        } catch (Throwable ignored) {
        }
    }

    /** 把 B 站跨域票据兑换到的登录 Cookie 同步一份到 .bilibili.com，供插件的 cookies.get 读取。 */
    private static void mirrorBiliAuthCookies(JSONObject acquired) {
        if (acquired == null || acquired.length() == 0) return;
        synchronized (JAR_LOCK) {
            try {
                JSONObject jar = readJarUnlocked();
                long expires = System.currentTimeMillis() + 180L * 24L * 3600L * 1000L;
                Iterator<String> it = acquired.keys();
                while (it.hasNext()) {
                    String name = it.next();
                    if (!("SESSDATA".equalsIgnoreCase(name) || "bili_jct".equalsIgnoreCase(name)
                            || "DedeUserID".equalsIgnoreCase(name) || "DedeUserID__ckMd5".equalsIgnoreCase(name)
                            || "sid".equalsIgnoreCase(name))) continue;
                    String val = acquired.optString(name, "");
                    if (val.isEmpty()) continue;
                    String key = "bilibili.com|/|" + name;
                    JSONObject c = new JSONObject();
                    c.put("v", val);
                    c.put("n", name);
                    c.put("d", "bilibili.com");
                    c.put("p", "/");
                    c.put("e", expires);
                    jar.put(key, c);
                }
                writeJarUnlocked(jar);
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isRedirectStatus(int s) {
        return s == 301 || s == 302 || s == 303 || s == 307 || s == 308;
    }

    private static boolean looksLikeFormBody(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.startsWith("{") || t.startsWith("[")) return false;
        return t.contains("=") && !t.contains("\n");
    }

    private static HttpResult doHttpRequest(String url, String method, String bodyStr, JSONObject hs, String explicitCookie, int timeout) {
        HttpResult out = new HttpResult();
        URL current;
        try {
            current = new URL(url);
        } catch (Throwable e) {
            out.err = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
            return out;
        }
        String curMethod = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
        String curBody = bodyStr;
        for (int hop = 0; hop < 8; hop++) {
            HttpURLConnection conn = null;
            try {
                URL u = current;
                conn = (HttpURLConnection) u.openConnection();
                conn.setConnectTimeout(Math.min(9000, timeout));
                conn.setReadTimeout(timeout);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod(curMethod);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
                if (hs != null) {
                    Iterator<String> it = hs.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        if ("cookie".equalsIgnoreCase(k)) continue;
                        Object v = hs.opt(k);
                        if (v != null && !"null".equals(String.valueOf(v))) {
                            try {
                                conn.setRequestProperty(k, String.valueOf(v));
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
                if (explicitCookie != null) {
                    try {
                        conn.setRequestProperty("Cookie", explicitCookie);
                    } catch (Throwable ignored) {
                    }
                } else {
                    String ck = cookieHeaderForUrl(u);
                    if (!ck.isEmpty()) {
                        try {
                            conn.setRequestProperty("Cookie", ck);
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (curBody != null && !"GET".equals(curMethod) && !"HEAD".equals(curMethod)) {
                    byte[] data = curBody.getBytes("UTF-8");
                    conn.setDoOutput(true);
                    if (conn.getRequestProperty("Content-Type") == null) {
                        conn.setRequestProperty("Content-Type", looksLikeFormBody(curBody) ? "application/x-www-form-urlencoded;charset=UTF-8" : "application/json;charset=UTF-8");
                    }
                    OutputStream os = conn.getOutputStream();
                    os.write(data);
                    os.flush();
                    os.close();
                }
                int status = conn.getResponseCode();
                Map<String, List<String>> hf = conn.getHeaderFields();
                List<String> setCookies = null;
                String location = null;
                if (hf != null) {
                    for (Map.Entry<String, List<String>> e : hf.entrySet()) {
                        String k = e.getKey();
                        if (k == null || e.getValue() == null) continue;
                        if ("Set-Cookie".equalsIgnoreCase(k)) {
                            if (setCookies == null) setCookies = new java.util.ArrayList<String>();
                            setCookies.addAll(e.getValue());
                        } else if ("Location".equalsIgnoreCase(k) && !e.getValue().isEmpty()) {
                            location = e.getValue().get(0);
                        }
                    }
                }
                if (setCookies != null && !setCookies.isEmpty()) {
                    saveSetCookies(u, setCookies);
                    for (String sc : setCookies) {
                        try {
                            String nv = sc == null ? "" : sc.split(";")[0].trim();
                            int eq = nv.indexOf('=');
                            if (eq > 0) out.cookies.put(nv.substring(0, eq).trim(), nv.substring(eq + 1).trim());
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (isRedirectStatus(status) && location != null && !location.isEmpty() && hop < 7) {
                    URL next = new URL(u, location);
                    if (status == 301 || status == 302 || status == 303) {
                        if (!"HEAD".equals(curMethod)) {
                            curMethod = "GET";
                            curBody = null;
                        }
                    }
                    current = next;
                    continue;
                }
                InputStream in = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                if (in != null) {
                    byte[] buf = new byte[8192];
                    int total = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        int allow = Math.min(n, 2600000 - total);
                        if (allow <= 0) break;
                        bos.write(buf, 0, allow);
                        total += allow;
                        if (total >= 2600000) break;
                    }
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
                JSONObject headersOut = new JSONObject();
                if (hf != null) {
                    for (Map.Entry<String, List<String>> e : hf.entrySet()) {
                        String k = e.getKey();
                        if (k == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                        StringBuilder sb = new StringBuilder();
                        for (String v : e.getValue()) {
                            if (sb.length() > 0) sb.append("; ");
                            sb.append(v);
                        }
                        headersOut.put(k.toLowerCase(Locale.ROOT), sb.toString());
                    }
                }
                out.status = status;
                out.bytes = bos.toByteArray();
                out.headers = headersOut;
                return out;
            } catch (Throwable e) {
                out.err = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                return out;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        out.err = "too many redirects";
        return out;
    }
    // ==================== 页面内兼容层 ====================

    private static final String SHIM_JS =
            "(function(){\n" +
            "window.__mfPending={};window.__mfReqSeq=0;window.__mfPlugin=null;window.__mfSource='';window.__mfLoadError='';\n" +
            "function parseMaybe(t){try{return JSON.parse(t)}catch(e){return t}}\n" +
            "function normHeaders(h){var o={};if(!h)return o;if(typeof h.toJSON==='function'){try{return h.toJSON()}catch(e){}}if(typeof h.forEach==='function'){try{h.forEach(function(v,k){o[k]=v});return o}catch(e){}}for(var k in h){if(Object.prototype.hasOwnProperty.call(h,k))o[k]=h[k]}return o}\n" +
            "function hasHeader(h,n){for(var k in h){if(String(k).toLowerCase()===n)return true}return false}\n" +
            "function makeHeaders(raw){\n" +
            "  raw=parseMaybe(raw||'{}')||{};var map={};for(var k in raw){if(Object.prototype.hasOwnProperty.call(raw,k))map[String(k).toLowerCase()]=String(raw[k])}\n" +
            "  var obj={get:function(n){var v=map[String(n).toLowerCase()];return v===undefined?null:v},has:function(n){return map[String(n).toLowerCase()]!==undefined},forEach:function(cb){for(var k in map){cb(map[k],k,obj)}},entries:function(){var out=[];for(var k in map){out.push([k,map[k]])}return out[Symbol.iterator]()},keys:function(){return Object.keys(map)[Symbol.iterator]()},values:function(){var out=[];for(var k in map){out.push(map[k])}return out[Symbol.iterator]()},raw:function(){return map}};\n" +
            "  return obj;\n" +
            "}\n" +
            "function makeFetchResp(status,bodyText,bodyB64,headersJson,url){\n" +
            "  var headers=makeHeaders(headersJson);\n" +
            "  var resp={ok:status>=200&&status<300,status:status,statusText:String(status),url:url||'',headers:headers,bodyUsed:false};\n" +
            "  resp.text=function(){return Promise.resolve(String(bodyText==null?'':bodyText))};\n" +
            "  resp.json=function(){return new Promise(function(res,rej){try{res(JSON.parse(String(bodyText==null?'':bodyText)))}catch(e){rej(e)}})};\n" +
            "  resp.arrayBuffer=function(){return new Promise(function(res){try{var b64=bodyB64||'';if(b64){var bin=atob(b64);var arr=new Uint8Array(bin.length);for(var i=0;i<bin.length;i++)arr[i]=bin.charCodeAt(i);res(arr.buffer)}else{var s=String(bodyText==null?'':bodyText);var buf=new ArrayBuffer(s.length);var v=new Uint8Array(buf);for(var j=0;j<s.length;j++)v[j]=s.charCodeAt(j)&255;res(buf)}}catch(e){res(new ArrayBuffer(0))}})};\n" +
            "  resp.clone=function(){return makeFetchResp(status,bodyText,bodyB64,headersJson,url)};\n" +
            "  return resp;\n" +
            "}\n" +
            "window.__mfHttpResp=function(id,err,status,bodyText,bodyB64,headersJson){\n" +
            "  var p=window.__mfPending[String(id)];if(!p)return;delete window.__mfPending[String(id)];\n" +
            "  if(p.kind==='fetch'){\n" +
            "    if(p.timer){clearTimeout(p.timer)}\n" +
            "    if(err||!status){p.reject(new TypeError('Failed to fetch'));return}\n" +
            "    try{p.resolve(makeFetchResp(status,bodyText,bodyB64,headersJson,p.url))}catch(e){p.reject(new TypeError('Failed to fetch'))}\n" +
            "    return;\n" +
            "  }\n" +
            "  if(err){p.reject(new Error(String(err)));return}\n" +
            "  var headers=parseMaybe(headersJson)||{};var data=bodyText;var rt=p.responseType||'';\n" +
            "  if(rt==='arraybuffer'&&bodyB64){try{var bin=atob(bodyB64);var arr=new Uint8Array(bin.length);for(var i=0;i<bin.length;i++)arr[i]=bin.charCodeAt(i);data=arr.buffer}catch(e){}}\n" +
            "  else if(rt!=='text'&&typeof data==='string'){var ct='';for(var k in headers){if(k.toLowerCase()==='content-type'){ct=String(headers[k]||'')}}if(ct.toLowerCase().indexOf('json')>=0||/^[\\s]*[\\[{]/.test(data)){try{data=JSON.parse(data)}catch(e){}}}\n" +
            "  var resp={data:data,status:status,statusText:String(status),headers:headers,config:p.config||{},request:{res:{responseUrl:p.url||''}}};\n" +
            "  var validate=(p.config&&typeof p.config.validateStatus==='function')?p.config.validateStatus:function(s){return s>=200&&s<300};\n" +
            "  if(validate(status)){p.resolve(resp)}else{var e=new Error('Request failed with status code '+status);e.response=resp;e.config=p.config;e.isAxiosError=true;p.reject(e)}\n" +
            "};\n" +
            "function mfAdapter(config){\n" +
            "  return new Promise(function(resolve,reject){\n" +
            "    try{\n" +
            "      var u=config.url||'';\n" +
            "      if(config.baseURL&&!/^https?:/i.test(u)){u=String(config.baseURL).replace(/\\/$/,'')+'/'+u.replace(/^\\//,'')}\n" +
            "      if(config.params){try{u=axios.getUri({url:u,params:config.params,paramsSerializer:config.paramsSerializer})}catch(e){}}\n" +
            "      var method=String(config.method||'get').toUpperCase();\n" +
            "      var headers=normHeaders(config.headers);\n" +
            "      var data=config.data;\n" +
            "      if(data!==undefined&&data!==null){if(typeof data==='string'){}else if(typeof URLSearchParams!=='undefined'&&data instanceof URLSearchParams){data=data.toString()}else if(typeof data==='object'&&!(data instanceof ArrayBuffer)&&!ArrayBuffer.isView(data)){data=JSON.stringify(data);var hasCT=false;for(var k in headers){if(k.toLowerCase()==='content-type')hasCT=true}if(!hasCT)headers['Content-Type']='application/json'}}\n" +
            "      var id=String(++window.__mfReqSeq);var timeout=(config.timeout&&config.timeout>0)?config.timeout:15000;\n" +
            "      var timer=setTimeout(function(){var q=window.__mfPending[id];if(q){delete window.__mfPending[id];q.reject(new Error('timeout of '+timeout+'ms exceeded'))}},timeout+6000);\n" +
            "      window.__mfPending[id]={resolve:function(r){clearTimeout(timer);resolve(r)},reject:function(e){clearTimeout(timer);reject(e)},config:config,url:u,responseType:config.responseType||''};\n" +
            "      AndroidMf.http(id,String(u),JSON.stringify({method:method,headers:headers,body:(data===undefined||data===null)?null:data,timeout:timeout,responseType:config.responseType||''}));\n" +
            "    }catch(e){reject(e)}\n" +
            "  });\n" +
            "}\n" +
            "window.fetch=function(input,init){\n" +
            "  return new Promise(function(resolve,reject){\n" +
            "    try{\n" +
            "      init=init||{};var url='',method='GET',headers={},body=null;\n" +
            "      if(typeof input==='string'){url=input}\n" +
            "      else if(input&&typeof input==='object'){url=input.url||String(input);if(input.method)method=input.method;if(input.headers)headers=normHeaders(input.headers);if(input.body!==undefined&&input.body!==null)body=input.body}\n" +
            "      if(init.method)method=init.method;if(init.headers)headers=normHeaders(init.headers);if(init.body!==undefined)body=init.body;\n" +
            "      method=String(method||'GET').toUpperCase();var data=body;\n" +
            "      if(data!==null&&data!==undefined){\n" +
            "        if(typeof data==='string'){}\n" +
            "        else if(typeof URLSearchParams!=='undefined'&&data instanceof URLSearchParams){data=data.toString();if(!hasHeader(headers,'content-type'))headers['Content-Type']='application/x-www-form-urlencoded;charset=UTF-8'}\n" +
            "        else if(typeof FormData!=='undefined'&&data instanceof FormData){var parts=[];try{data.forEach(function(v,k){parts.push(encodeURIComponent(k)+'='+encodeURIComponent(String(v)))})}catch(e){}data=parts.join('&');if(!hasHeader(headers,'content-type'))headers['Content-Type']='application/x-www-form-urlencoded;charset=UTF-8'}\n" +
            "        else if(data instanceof ArrayBuffer){}\n" +
            "        else if(typeof data==='object'){data=JSON.stringify(data);if(!hasHeader(headers,'content-type'))headers['Content-Type']='application/json'}\n" +
            "      }\n" +
            "      var id=String(++window.__mfReqSeq);var timeout=(init&&init.timeout&&init.timeout>0)?init.timeout:20000;\n" +
            "      var timer=setTimeout(function(){var q=window.__mfPending[id];if(q){delete window.__mfPending[id];q.reject(new TypeError('Failed to fetch'))}},timeout+6000);\n" +
            "      window.__mfPending[id]={kind:'fetch',resolve:resolve,reject:reject,url:url,timer:timer};\n" +
            "      AndroidMf.http(id,String(url),JSON.stringify({method:method,headers:headers,body:(data===undefined||data===null)?null:data,timeout:timeout,responseType:'arraybuffer'}));\n" +
            "    }catch(e){reject(new TypeError('Failed to fetch'))}\n" +
            "  });\n" +
            "};\n" +
            "window.__mfCookies={get:function(url){try{var r=parseMaybe(AndroidMf.cookie('get',JSON.stringify({url:String(url||'')})));return Promise.resolve(r&&r.cookies?r:{cookies:{}})}catch(e){return Promise.resolve({cookies:{}})}},set:function(url,cookie){try{AndroidMf.cookie('set',JSON.stringify({url:String(url||''),cookie:cookie||{}}))}catch(e){}return Promise.resolve(true)},setFromResponse:function(url,response){try{var resp=typeof response==='string'?response:String(response&&response.headers&&response.headers['set-cookie']||'');AndroidMf.cookie('setFromResponse',JSON.stringify({url:String(url||''),response:resp}))}catch(e){}return Promise.resolve(true)},clearAll:function(){try{AndroidMf.cookie('clearAll','{}')}catch(e){}return Promise.resolve(true)},flush:function(){try{AndroidMf.cookie('flush','{}')}catch(e){}return Promise.resolve(true)}};\n" +
            "try{window.__mfCookies.default=window.__mfCookies}catch(e){}\n" +
            "try{if(typeof axios!=='undefined'){axios.defaults.adapter=mfAdapter}}catch(e){}\n" +
            "})();";

    /** Application 级 Context 持有者，避免每个桥接实例重复传 Context。 */
    static final class AppCtx {
        private static Context ctx;
        static void set(Context c) { if (c != null) ctx = c.getApplicationContext(); }
        static Context get() { return ctx; }
    }
}
