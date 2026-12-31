package com.fastmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * MusicFree 插件音源管理：保存用户导入的插件/订阅，提供搜索、榜单、歌单、扫码登录与取直链。
 * 不内置任何插件地址或订阅地址，所有插件脚本均由用户自行导入。
 */
final class MusicFreeManager {
    private static final String TAG = "FastMusicMF";
    private static final String VARS_SP = "fastmusic_mf_vars";
    private static final String COOKIE_SP = "fastmusic_mf_cookies";
    private static volatile Context app;
    private static volatile Prefs prefs;

    static final String[] PLATFORM_LABELS = {"QQ音乐", "酷狗音乐", "酷我音乐", "网易云音乐", "咪咕音乐", "汽水音乐", "哔哩哔哩"};
    static final String[] PLATFORM_KEYS = {"qq", "kugou", "kuwo", "netease", "migu", "qishui", "bilibili"};

    private static final Map<String, JSONArray> TOP_CACHE = new HashMap<>();
    private static final Map<String, JSONObject> SHEET_CACHE = new HashMap<>();
    private static final Map<String, JSONObject> TAG_CACHE = new HashMap<>();
    private static final Map<String, JSONObject> INFO_CACHE = new HashMap<>();

    private MusicFreeManager() {
    }

    static void attach(Context ctx, Prefs p) {
        if (ctx != null) app = ctx.getApplicationContext();
        prefs = p;
        MusicFreeEngine.AppCtx.set(ctx);
    }

    static Context ctx() {
        return app;
    }

    static boolean isMode() {
        return prefs != null && prefs.sourceProtocol() == Prefs.PROTOCOL_MF;
    }

    static String platformLabel(String platform) {
        if (platform == null) return "MusicFree 插件";
        for (int i = 0; i < PLATFORM_KEYS.length; i++) {
            if (PLATFORM_KEYS[i].equalsIgnoreCase(platform)) return PLATFORM_LABELS[i];
        }
        if ("tx".equalsIgnoreCase(platform)) return "QQ音乐";
        if ("kg".equalsIgnoreCase(platform)) return "酷狗音乐";
        if ("kw".equalsIgnoreCase(platform)) return "酷我音乐";
        if ("wy".equalsIgnoreCase(platform)) return "网易云音乐";
        if ("mg".equalsIgnoreCase(platform)) return "咪咕音乐";
        return platform;
    }

    static String nativePlatformToMf(String p) {
        if ("tx".equals(p)) return "qq";
        if ("kg".equals(p)) return "kugou";
        if ("kw".equals(p)) return "kuwo";
        if ("wy".equals(p)) return "netease";
        if ("mg".equals(p)) return "migu";
        return null;
    }

    /** 第七十七轮：插件平台名转回极速音乐内部平台代号（qq→tx 等）。 */
    static String mfPlatformToNative(String mfp) {
        if (mfp == null) return null;
        String p = mfp.toLowerCase(java.util.Locale.ROOT);
        if (p.contains("qq")) return "tx";
        if (p.contains("kugou") || p.contains("kg")) return "kg";
        if (p.contains("kuwo") || p.contains("kw")) return "kw";
        if (p.contains("netease") || p.contains("wy") || p.contains("163")) return "wy";
        if (p.contains("migu") || p.contains("mg")) return "mg";
        return null;
    }

    // ==================== 插件数据结构与存储 ====================

    static final class Source {
        String key, name, platform, version, author, description, url, subscription, file;
        JSONArray loginMethods = new JSONArray();
        JSONArray userVariables = new JSONArray();
        JSONArray qualities = new JSONArray();

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("key", key);
                o.put("name", name);
                o.put("platform", platform);
                o.put("version", version);
                o.put("author", author);
                o.put("description", description);
                o.put("url", url);
                o.put("subscription", subscription);
                o.put("file", file);
                o.put("loginMethods", loginMethods == null ? new JSONArray() : loginMethods);
                o.put("userVariables", userVariables == null ? new JSONArray() : userVariables);
                o.put("qualities", qualities == null ? new JSONArray() : qualities);
            } catch (Throwable ignored) {
            }
            return o;
        }

        static Source fromJson(JSONObject o) {
            if (o == null) return null;
            Source s = new Source();
            s.key = o.optString("key", "");
            s.name = o.optString("name", "");
            s.platform = o.optString("platform", "");
            s.version = o.optString("version", "");
            s.author = o.optString("author", "");
            s.description = o.optString("description", "");
            s.url = o.optString("url", "");
            s.subscription = o.optString("subscription", "");
            s.file = o.optString("file", "");
            s.loginMethods = o.optJSONArray("loginMethods");
            s.userVariables = o.optJSONArray("userVariables");
            s.qualities = o.optJSONArray("qualities");
            if (s.loginMethods == null) s.loginMethods = new JSONArray();
            if (s.userVariables == null) s.userVariables = new JSONArray();
            if (s.qualities == null) s.qualities = new JSONArray();
            if (s.name == null || s.name.isEmpty()) s.name = platformLabel(s.platform);
            if (s.key == null) s.key = "";
            return s;
        }

        String displayName() {
            String n = name == null || name.trim().isEmpty() ? platformLabel(platform) : name;
            return n;
        }
    }

    static List<Source> allSources() {
        List<Source> list = new ArrayList<>();
        if (prefs == null) return list;
        try {
            JSONArray arr = new JSONArray(prefs.mfSourcesJson());
            for (int i = 0; i < arr.length(); i++) {
                Source s = Source.fromJson(arr.optJSONObject(i));
                if (s != null && !s.key.isEmpty()) list.add(s);
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    private static void saveAll(List<Source> list) {
        if (prefs == null) return;
        JSONArray arr = new JSONArray();
        for (Source s : list) arr.put(s.toJson());
        prefs.setMfSourcesJson(arr.toString());
    }

    static Source find(String key) {
        if (key == null) return null;
        for (Source s : allSources()) if (key.equals(s.key)) return s;
        return null;
    }

    static boolean isEnabled(String key) {
        if (prefs == null || key == null) return false;
        String csv = prefs.enabledSources();
        if (csv == null || csv.isEmpty()) return false;
        for (String part : csv.split(",")) {
            if (part.trim().equals("mf:" + key)) return true;
        }
        return false;
    }

    static List<Source> enabledSources() {
        List<Source> out = new ArrayList<>();
        for (Source s : allSources()) if (isEnabled(s.key)) out.add(s);
        return out;
    }

    static int enabledCount() {
        return enabledSources().size();
    }

    static void setEnabled(String key, boolean enabled) {
        if (prefs == null || key == null) return;
        LinkedHashSet<String> set = new LinkedHashSet<>();
        String csv = prefs.enabledSources();
        if (csv != null) {
            for (String part : csv.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) set.add(t);
            }
        }
        String token = "mf:" + key;
        if (enabled) set.add(token);
        else set.remove(token);
        StringBuilder sb = new StringBuilder();
        for (String t : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(t);
        }
        prefs.setEnabledSources(sb.toString());
    }

    static void remove(Source s) {
        if (s == null || prefs == null) return;
        List<Source> list = allSources();
        Iterator<Source> it = list.iterator();
        boolean removed = false;
        while (it.hasNext()) {
            Source x = it.next();
            if (s.key.equals(x.key)) {
                it.remove();
                removed = true;
            }
        }
        if (!removed) return;
        saveAll(list);
        setEnabled(s.key, false);
        clearCaches();
        try {
            File f = scriptFile(s);
            if (f != null && f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
        try {
            if (app != null) {
                app.getSharedPreferences(VARS_SP, Context.MODE_PRIVATE).edit().remove(s.key).apply();
                app.getSharedPreferences(COOKIE_SP, Context.MODE_PRIVATE).edit().remove(s.key).apply();
            }
        } catch (Throwable ignored) {
        }
    }

    static void clearCaches() {
        synchronized (TOP_CACHE) { TOP_CACHE.clear(); }
        synchronized (SHEET_CACHE) { SHEET_CACHE.clear(); }
        synchronized (TAG_CACHE) { TAG_CACHE.clear(); }
        synchronized (INFO_CACHE) { INFO_CACHE.clear(); }
    }

    static File pluginDir() {
        if (app == null) return null;
        File d = new File(app.getFilesDir(), "mf_plugins");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File scriptFile(Source s) {
        if (s == null || s.file == null || s.file.isEmpty()) return null;
        File d = pluginDir();
        return d == null ? null : new File(d, s.file);
    }

    static String readScript(Source s) {
        try {
            File f = scriptFile(s);
            if (f == null || !f.exists()) return null;
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    private static SharedPreferences varsSp() {
        return app.getSharedPreferences(VARS_SP, Context.MODE_PRIVATE);
    }

    static String vars(String key) {
        if (app == null || key == null) return "{}";
        String v = app.getSharedPreferences(VARS_SP, Context.MODE_PRIVATE).getString(key, "{}");
        if (v == null || v.trim().isEmpty()) return "{}";
        return v;
    }

    static JSONObject varsObject(String key) {
        try {
            JSONObject o = new JSONObject(vars(key));
            return o;
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    static boolean hasSavedVars(String key) {
        JSONObject o = varsObject(key);
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = o.optString(k, "");
            if (v != null && !v.trim().isEmpty()) return true;
        }
        return false;
    }

    static void saveVars(String key, JSONObject variables) {
        if (app == null || key == null || variables == null) return;
        try {
            JSONObject cur = varsObject(key);
            Iterator<String> it = variables.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = variables.opt(k);
                if (v != null) cur.put(k, v);
            }
            varsSp().edit().putString(key, cur.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    static int savedVarCount(String key) {
        JSONObject o = varsObject(key);
        int n = 0;
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = o.optString(k, "");
            if (v != null && !v.trim().isEmpty()) n++;
        }
        return n;
    }

    // ==================== 导入插件 / 订阅 ====================

    static final class ImportResult {
        int added = 0, skipped = 0;
        String error = "";
        String summary() {
            if (added > 0 && skipped > 0) return "已添加 " + added + " 个音源，跳过 " + skipped + " 个已存在项";
            if (added > 0) return "已添加 " + added + " 个 MusicFree 音源";
            if (skipped > 0) return "这些音源已存在，无需重复添加";
            return error.isEmpty() ? "未找到可添加的 MusicFree 音源" : error;
        }
    }

    static ImportResult importUrl(Context ctx, String url) {
        ImportResult r = new ImportResult();
        url = url == null ? "" : url.trim();
        if (url.isEmpty()) {
            r.error = "请输入插件或订阅地址";
            return r;
        }
        try {
            String text = fetchText(url, 16000);
            if (text == null || text.trim().isEmpty()) {
                r.error = "下载失败，请检查网络或地址";
                return r;
            }
            importTextInternal(ctx, text, url, r);
        } catch (Throwable e) {
            r.error = "导入失败：" + (e.getMessage() == null ? String.valueOf(e) : e.getMessage());
        }
        return r;
    }

    static ImportResult importText(Context ctx, String text, String label) {
        ImportResult r = new ImportResult();
        if (text == null || text.trim().isEmpty()) {
            r.error = "文件内容为空";
            return r;
        }
        try {
            String t = text.trim();
            if (!(t.startsWith("{") || t.startsWith("["))) {
                // txt：按行解析 URL
                String[] lines = text.split("\\r?\\n");
                boolean anyUrl = false;
                for (String ln : lines) {
                    String s = ln.trim();
                    if (s.isEmpty() || s.startsWith("#")) continue;
                    int sp = s.indexOf(' ');
                    if (sp > 0) s = s.substring(0, sp).trim();
                    if (!s.startsWith("http://") && !s.startsWith("https://")) continue;
                    anyUrl = true;
                    String sub = fetchText(s, 16000);
                    if (sub == null) {
                        r.skipped++;
                        continue;
                    }
                    importTextInternal(ctx, sub, s, r);
                }
                if (!anyUrl) r.error = "文件里没有可用的音源地址";
                return r;
            }
            importTextInternal(ctx, text, label, r);
        } catch (Throwable e) {
            r.error = "解析失败：" + (e.getMessage() == null ? String.valueOf(e) : e.getMessage());
        }
        return r;
    }

    private static void importTextInternal(Context ctx, String text, String baseUrl, ImportResult r) {
        String t = text.trim();
        if (t.startsWith("{") || t.startsWith("[")) {
            List<String> urls = new ArrayList<>();
            List<String> names = new ArrayList<>();
            try {
                Object root = new org.json.JSONTokener(t).nextValue();
                if (root instanceof JSONObject) {
                    JSONObject o = (JSONObject) root;
                    JSONArray plugins = o.optJSONArray("plugins");
                    if (plugins == null) plugins = o.optJSONArray("urls");
                    if (plugins == null && o.has("url")) {
                        urls.add(o.optString("url", ""));
                        names.add(o.optString("name", ""));
                    } else if (plugins != null) {
                        parsePluginArray(plugins, urls, names);
                    }
                    if (urls.isEmpty() && o.has("plugins") && o.opt("plugins") instanceof JSONObject) {
                        JSONObject pl = o.optJSONObject("plugins");
                        if (pl != null) parsePluginArray(new JSONArray().put(pl), urls, names);
                    }
                } else if (root instanceof JSONArray) {
                    parsePluginArray((JSONArray) root, urls, names);
                }
            } catch (Throwable ignored) {
            }
            if (urls.isEmpty()) {
                // 既不是订阅 JSON，也不是插件脚本；按脚本再试一次
                if (t.contains("module.exports")) addScript(ctx, text, baseUrl, "", baseUrl, r);
                return;
            }
            int count = 0;
            for (int i = 0; i < urls.size() && count < 30; i++) {
                String u = urls.get(i);
                if (u == null || u.trim().isEmpty()) continue;
                count++;
                try {
                    String script = fetchTextSmart(u.trim(), 16000);
                    if (script == null || script.trim().isEmpty()) {
                        r.skipped++;
                        continue;
                    }
                    addScript(ctx, script, u.trim(), i < names.size() ? names.get(i) : "", baseUrl, r);
                } catch (Throwable e) {
                    r.skipped++;
                }
            }
            if (r.added == 0 && r.skipped == 0) r.error = "订阅里没有可下载的插件";
            return;
        }
        // 单个插件脚本
        addScript(ctx, t, baseUrl, "", "", r);
    }

    private static void parsePluginArray(JSONArray arr, List<String> urls, List<String> names) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            Object v = arr.opt(i);
            if (v instanceof String) {
                urls.add((String) v);
                names.add("");
            } else if (v instanceof JSONObject) {
                JSONObject o = (JSONObject) v;
                String u = o.optString("url", "");
                if (u.isEmpty()) {
                    String src = o.optString("src", "");
                    if (src.startsWith("http")) u = src;
                }
                if (!u.isEmpty()) {
                    urls.add(u);
                    names.add(o.optString("name", ""));
                }
            }
        }
    }

    private static void addScript(Context ctx, String script, String url, String hintName, String subscription, ImportResult r) {
        try {
            String keySeed = (url == null || url.isEmpty()) ? script : url;
            String key = "mf_" + sha1(keySeed).substring(0, 10);
            for (Source x : allSources()) {
                if (key.equals(x.key) || (url != null && !url.isEmpty() && url.equals(x.url))) {
                    r.skipped++;
                    return;
                }
            }
            String desc = MusicFreeEngine.describe(ctx, "desc_" + key, script);
            if (desc == null) {
                r.error = "插件解析失败，可能不是有效的 MusicFree 插件";
                r.skipped++;
                return;
            }
            JSONObject meta = new JSONObject(desc);
            if (meta.has("error")) {
                r.error = "插件解析失败：" + meta.optString("error");
                r.skipped++;
                return;
            }
            Source s = new Source();
            s.key = key;
            s.platform = meta.optString("platform", "");
            String nm = meta.optString("name", "");
            if (nm == null || nm.trim().isEmpty()) nm = hintName;
            if (nm == null || nm.trim().isEmpty()) nm = platformLabel(s.platform);
            s.name = nm;
            s.version = meta.optString("version", "");
            s.author = meta.optString("author", "");
            s.description = meta.optString("description", "");
            s.url = url == null ? "" : url;
            s.subscription = subscription == null ? "" : subscription;
            s.loginMethods = meta.optJSONArray("loginMethods");
            s.userVariables = meta.optJSONArray("userVariables");
            s.qualities = meta.optJSONArray("supportedQualities");
            if (s.loginMethods == null) s.loginMethods = new JSONArray();
            if (s.userVariables == null) s.userVariables = new JSONArray();
            if (s.qualities == null) s.qualities = new JSONArray();
            s.file = key + ".js";
            File f = new File(pluginDir(), s.file);
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(script.getBytes("UTF-8"));
            fo.flush();
            fo.close();
            List<Source> list = allSources();
            list.add(s);
            saveAll(list);
            setEnabled(s.key, true);
            clearCaches();
            r.added++;
        } catch (Throwable e) {
            r.skipped++;
            if (r.error.isEmpty()) r.error = "插件添加失败：" + (e.getMessage() == null ? String.valueOf(e) : e.getMessage());
        }
    }

    static String fetchTextSmart(String url, int timeoutMs) {
        String text = fetchText(url, timeoutMs);
        if (text != null && !text.trim().isEmpty()) return text;
        String stripped = url;
        int idx = stripped.indexOf("https://raw.githubusercontent.com");
        if (idx > 0) stripped = stripped.substring(idx);
        if (!stripped.equals(url)) {
            text = fetchText(stripped, timeoutMs);
            if (text != null && !text.trim().isEmpty()) return text;
        }
        if (url.contains("https://raw.githubusercontent.com")) {
            text = fetchText("https://edgeone.gh-proxy.org/" + url, timeoutMs);
            if (text != null && !text.trim().isEmpty()) return text;
        }
        return null;
    }

    static String fetchText(String url, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(Math.min(9000, timeoutMs));
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                if (total > 5000000) break;
                bo.write(buf, 0, n);
                total += n;
            }
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest((s == null ? "" : s).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s == null ? 0 : s.hashCode());
        }
    }

    // ==================== 调用封装 ====================

    private static String invoke(Source s, String script, String vars, String method, String argsJson, long timeoutMs) {
        if (s == null || script == null || app == null) return null;
        return MusicFreeEngine.invoke(app, s.key, script, vars, method, argsJson, timeoutMs);
    }

    static String invokeSimple(Source s, String method, String argsJson, long timeoutMs) {
        if (s == null) return null;
        String script = readScript(s);
        return invoke(s, script, vars(s.key), method, argsJson, timeoutMs);
    }

    static JSONObject getLoginSession(Source s, List<String> methods) {
        try {
            if (methods == null || methods.isEmpty()) return null;
            // MusicFree 协议：getLoginSession(methodKey: string)，不是数组
            String r = invokeSimple(s, "getLoginSession", "[" + JSONObject.quote(methods.get(0)) + "]", 14000L);
            return r == null ? null : new JSONObject(r);
        } catch (Throwable e) {
            return null;
        }
    }

    static JSONObject pollLoginStatus(Source s, Object session) {
        return pollLoginStatus(s, session, null);
    }

    static JSONObject pollLoginStatus(Source s, Object session, String baselineCookie) {
        try {
            if (s == null || session == null) return null;
            // MusicFree 协议的 session 可能是普通字符串，也可能是 JSON 对象，原样作为第一个参数回传
            String arg;
            if (session instanceof String) arg = JSONObject.quote((String) session);
            else arg = session.toString();
            String r = invokeSimple(s, "pollLoginStatus", "[" + arg + "]", 10000L);
            if (r == null) return null;
            JSONObject out = new JSONObject(r);
            String state = out.optString("state", "");
            String msg = out.optString("message", "");
            if ("failed".equals(state) && msg != null && msg.contains("SESSDATA")) {
                String ck = MusicFreeEngine.cookieHeader(app, "https://www.bilibili.com/");
                if (ck != null && ck.contains("SESSDATA=")) {
                    JSONObject vars = new JSONObject();
                    vars.put("biliCookie", ck);
                    out.put("state", "confirmed");
                    out.put("message", "B站登录成功");
                    out.put("variables", vars);
                    return out;
                }
            }
            // 网易云扫码确认后，登录 Cookie 由轮询接口的 Set-Cookie 写入 Cookie Jar；
            // 插件只从响应体解析状态时可能返回 failed/pending 或 confirmed 但没有变量，这里用 Cookie 兜底。
            String plat = s.platform == null ? "" : s.platform.toLowerCase(java.util.Locale.ROOT);
            String disp = s.displayName() == null ? "" : s.displayName();
            if (plat.contains("netease") || plat.contains("wy") || disp.contains("网易")) {
                String ck = MusicFreeEngine.cookieHeader(app, "https://music.163.com/");
                if (ck != null && ck.contains("MUSIC_U=")) {
                    JSONObject vars = out.optJSONObject("variables");
                    boolean hasVars = vars != null && vars.length() > 0;
                    boolean changed = baselineCookie == null || !ck.equals(baselineCookie);
                    boolean failed = "failed".equals(state) || "expired".equals(state);
                    boolean confirmedNoVars = "confirmed".equals(state) && !hasVars;
                    boolean pendingWithNewCookie = "pending".equals(state) && changed;
                    if (failed || confirmedNoVars || pendingWithNewCookie) {
                        JSONObject nv = new JSONObject();
                        nv.put("neteaseCookie", ck);
                        out.put("state", "confirmed");
                        out.put("message", "网易云登录成功");
                        out.put("variables", nv);
                    }
                }
            }
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    static void reloadAfterLogin(Source s) {
        try {
            String script = readScript(s);
            if (script != null && app != null) {
                MusicFreeEngine.reloadVariables(app, s.key, script, vars(s.key));
            }
        } catch (Throwable ignored) {
        }
    }

    // ==================== 搜索 ====================

    static List<Song> searchAll(final String query, final int limit) {
        final List<Source> list = enabledSources();
        final List<Song> out = new ArrayList<>();
        if (list.isEmpty() || query == null || query.trim().isEmpty()) return out;
        // 第七十六轮：所有插件真正并行，且最多等 3 秒就先返回已完成的搜索结果；
        // 原来是 4 线程排队 + 等最慢插件 12 秒，插件多时搜索要等十几秒。
        ExecutorService ex = Executors.newFixedThreadPool(Math.min(16, list.size()));
        List<Future<List<Song>>> futures = new ArrayList<>();
        List<List<Song>> lists = new ArrayList<>();
        final String q = query.trim();
        for (final Source s : list) {
            lists.add(new ArrayList<Song>());
            futures.add(ex.submit(new Callable<List<Song>>() {
                @Override
                public List<Song> call() {
                    List<Song> got = new ArrayList<>();
                    try {
                        String r = invokeSimple(s, "search", "[" + JSONObject.quote(q) + ",1,\"music\"]", 4500L);
                        if (r == null) return got;
                        JSONObject o = new JSONObject(r);
                        JSONArray data = o.optJSONArray("data");
                        if (data == null) return got;
                        for (int i = 0; i < data.length() && i < 10; i++) {
                            JSONObject item = data.optJSONObject(i);
                            if (item != null) got.add(toSong(item, s));
                        }
                    } catch (Throwable ignored) {
                    }
                    return got;
                }
            }));
        }
        try {
            long deadline = System.currentTimeMillis() + 3000L;
            long startAt = System.currentTimeMillis();
            boolean[] done = new boolean[futures.size()];
            int remain = futures.size();
            while (remain > 0 && System.currentTimeMillis() < deadline) {
                boolean progressed = false;
                for (int i = 0; i < futures.size(); i++) {
                    if (done[i]) continue;
                    Future<List<Song>> f = futures.get(i);
                    if (f.isDone()) {
                        done[i] = true;
                        remain--;
                        progressed = true;
                        try {
                            List<Song> g = f.get();
                            if (g != null) lists.set(i, g);
                        } catch (Throwable ignored) {
                        }
                    }
                }
                int gotCount = 0;
                for (List<Song> l : lists) gotCount += l.size();
                // 已有足够结果就立即返回，不等慢插件
                if (gotCount >= limit) break;
                long elapsed = System.currentTimeMillis() - startAt;
                if (elapsed >= 1200L && gotCount >= Math.min(6, limit)) break;
                if (remain <= 0) break;
                if (!progressed) {
                    try {
                        Thread.sleep(30L);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }
            ex.shutdownNow();
            // 多插件轮询合并，避免第一页全被同一个平台占满
            int maxLen = 0;
            for (List<Song> l : lists) maxLen = Math.max(maxLen, l.size());
            for (int i = 0; i < maxLen && out.size() < limit; i++) {
                for (List<Song> l : lists) {
                    if (i < l.size()) {
                        out.add(l.get(i));
                        if (out.size() >= limit) break;
                    }
                }
            }
        } catch (Throwable ignored) {
            ex.shutdownNow();
        }
        return out;
    }

    static Song toSong(JSONObject item, Source src) {
        if (item == null || src == null) return null;
        Song s = new Song();
        s.online = true;
        s.title = clean(item.optString("title", item.optString("name", "")));
        String artist = item.optString("artist", "");
        if (artist.isEmpty()) {
            JSONArray ar = item.optJSONArray("artists");
            if (ar != null) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < ar.length(); i++) {
                    JSONObject a = ar.optJSONObject(i);
                    if (a != null) {
                        if (sb.length() > 0) sb.append(" / ");
                        sb.append(a.optString("name", ""));
                    }
                }
                artist = sb.toString();
            }
        }
        s.artist = clean(artist);
        s.album = clean(item.optString("album", ""));
        double dur = item.optDouble("duration", 0);
        s.durationMs = dur > 0 ? (dur > 10000 ? (long) dur : (long) (dur * 1000.0)) : 0L;
        String art = item.optString("artwork", "");
        if (art.isEmpty()) art = item.optString("coverImg", "");
        if (art.isEmpty()) art = item.optString("cover", "");
        s.coverUrl = art;
        s.source = src.displayName();
        s.mfPluginKey = src.key;
        s.mfPlatform = src.platform;
        s.mfItemJson = item.toString();
        String sid = item.optString("id", "");
        s.id = Song.onlineId((long) (src.platform + ":" + sid + ":" + s.title).hashCode() * 1000003L + 31);
        return s;
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    // ==================== 榜单 ====================

    private static JSONArray topLists(Source s) {
        if (s == null) return null;
        synchronized (TOP_CACHE) {
            JSONArray c = TOP_CACHE.get(s.key);
            if (c != null) return c;
        }
        String r = invokeSimple(s, "getTopLists", "[]", 11000L);
        if (r == null) return null;
        try {
            JSONArray arr = new JSONArray(r);
            synchronized (TOP_CACHE) { TOP_CACHE.put(s.key, arr); }
            return arr;
        } catch (Throwable t) {
            return null;
        }
    }

    private static JSONObject findTopListItem(Source s, String boardName) {
        JSONArray groups = topLists(s);
        if (groups == null || boardName == null) return null;
        String target = norm(boardName);
        JSONObject fuzzy = null;
        for (int g = 0; g < groups.length(); g++) {
            JSONObject grp = groups.optJSONObject(g);
            if (grp == null) continue;
            JSONArray data = grp.optJSONArray("data");
            if (data == null) continue;
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                String t = norm(item.optString("title", ""));
                if (t.equals(target)) return item;
                if (fuzzy == null && !t.isEmpty() && (t.contains(target) || target.contains(t))) fuzzy = item;
            }
        }
        return fuzzy;
    }

    private static String norm(String s) {
        if (s == null) return "";
        String x = s.toLowerCase(Locale.ROOT).replaceAll("[\\s·\\-_/（）()【】\\[\\]]+", "");
        return x;
    }

    /** 用 MusicFree 插件取榜单歌曲；该平台没有插件或没有对应榜单时返回 null，由原接口兜底。 */
    static List<Song> boardSongs(String platform, String boardName, int limit) {
        String mfp = nativePlatformToMf(platform);
        if (mfp == null) return null;
        Source src = firstEnabledForPlatform(mfp);
        if (src == null) return null;
        JSONObject item = findTopListItem(src, boardName);
        if (item == null) return null;
        String r = invokeSimple(src, "getTopListDetail", "[" + item.toString() + ",1]", 14000L);
        if (r == null) return null;
        try {
            JSONObject o = new JSONObject(r);
            JSONArray arr = o.optJSONArray("musicList");
            if (arr == null || arr.length() == 0) return null;
            List<Song> out = new ArrayList<>();
            for (int i = 0; i < arr.length() && (limit <= 0 || out.size() < limit); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null) out.add(toSong(it, src));
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Source firstEnabledForPlatform(String mfp) {
        for (Source s : enabledSources()) {
            if (mfp.equalsIgnoreCase(s.platform)) return s;
        }
        return null;
    }

    // ==================== 歌单 ====================

    // ==================== 歌单搜索（按关键词找公开歌单/专辑） ====================

    static List<LxApi.Pl> searchSheets(final String query, int limit) {
        final List<Source> list = enabledSources();
        final List<LxApi.Pl> out = new ArrayList<>();
        if (list.isEmpty() || query == null || query.trim().isEmpty()) return out;
        ExecutorService ex = Executors.newFixedThreadPool(Math.min(12, list.size()));
        List<Future<List<LxApi.Pl>>> futures = new ArrayList<>();
        final String q = query.trim();
        for (final Source s : list) {
            futures.add(ex.submit(new Callable<List<LxApi.Pl>>() {
                @Override
                public List<LxApi.Pl> call() {
                    List<LxApi.Pl> got = new ArrayList<>();
                    String nativeP = mfPlatformToNative(s.platform);
                    String[][] types = new String[][]{{"sheet", "1"}, {"playlist", "1"}, {"album", "1"}};
                    for (String[] ty : types) {
                        try {
                            String r = invokeSimple(s, "search", "[" + JSONObject.quote(q) + ",1,\"" + ty[0] + "\"]", 3500L);
                            if (r == null) continue;
                            JSONObject o = new JSONObject(r);
                            JSONArray arr = o.optJSONArray("data");
                            if (arr == null) arr = o.optJSONArray("sheetList");
                            if (arr == null || arr.length() == 0) continue;
                            for (int i = 0; i < arr.length() && got.size() < 8; i++) {
                                JSONObject item = arr.optJSONObject(i);
                                if (item == null) continue;
                                LxApi.Pl pl = new LxApi.Pl();
                                pl.id = item.optString("id", "");
                                pl.name = clean(item.optString("title", item.optString("name", "歌单")));
                                if (pl.id.isEmpty() || pl.name.isEmpty()) continue;
                                pl.platform = nativeP == null ? s.platform : nativeP;
                                pl.author = clean(item.optString("artist", item.optString("author", "")));
                                pl.cover = item.optString("artwork", item.optString("coverImg", item.optString("cover", "")));
                                long num = item.optLong("worksNum", item.optLong("worksnum", item.optLong("playCount", 0)));
                                pl.count = (int) Math.max(0, num);
                                pl.playCount = num > 0 ? String.valueOf(num) : "";
                                synchronized (SHEET_CACHE) { SHEET_CACHE.put(s.key + "|" + pl.platform + "|" + pl.id, item); }
                                synchronized (INFO_CACHE) { INFO_CACHE.put(s.key + "|" + pl.platform + "|" + pl.id, item); }
                                got.add(pl);
                            }
                            if (!got.isEmpty()) break;
                        } catch (Throwable ignored) {
                        }
                    }
                    return got;
                }
            }));
        }
        long deadline = System.currentTimeMillis() + 2600L;
        boolean[] done = new boolean[futures.size()];
        List<List<LxApi.Pl>> lists = new ArrayList<>();
        for (int i = 0; i < futures.size(); i++) lists.add(new ArrayList<LxApi.Pl>());
        int remain = futures.size();
        while (remain > 0 && System.currentTimeMillis() < deadline) {
            boolean progressed = false;
            for (int i = 0; i < futures.size(); i++) {
                if (done[i] || !futures.get(i).isDone()) continue;
                done[i] = true;
                remain--;
                progressed = true;
                try {
                    List<LxApi.Pl> g = futures.get(i).get();
                    if (g != null) lists.set(i, g);
                } catch (Throwable ignored) {
                }
            }
            int gotCount = 0;
            for (List<LxApi.Pl> l : lists) gotCount += l.size();
            if (gotCount >= limit) break;
            if (remain > 0 && !progressed) {
                try { Thread.sleep(30L); } catch (InterruptedException ie) { break; }
            }
        }
        ex.shutdownNow();
        for (int i = 0; i < lists.size(); i++) {
            for (LxApi.Pl pl : lists.get(i)) {
                if (out.size() >= limit) return out;
                boolean dup = false;
                for (LxApi.Pl e : out) {
                    if (e.platform.equals(pl.platform) && e.id.equals(pl.id)) { dup = true; break; }
                }
                if (!dup) out.add(pl);
            }
        }
        return out;
    }

    static List<LxApi.Pl> playlists(String platform, int pageNum) {
        String mfp = nativePlatformToMf(platform);
        if (mfp == null) return null;
        Source src = firstEnabledForPlatform(mfp);
        if (src == null) return null;
        JSONObject tag = sheetTag(src);
        if (tag == null) return null;
        String r = invokeSimple(src, "getRecommendSheetsByTag", "[" + tag.toString() + "," + Math.max(1, pageNum) + "]", 26000L);
        if (r == null) return null;
        try {
            JSONObject o = new JSONObject(r);
            JSONArray arr = o.optJSONArray("data");
            if (arr == null) return new ArrayList<>();
            List<LxApi.Pl> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                LxApi.Pl pl = new LxApi.Pl();
                pl.platform = platform;
                pl.id = item.optString("id", "");
                if (pl.id.isEmpty()) continue;
                pl.name = clean(item.optString("title", "歌单"));
                pl.author = clean(item.optString("artist", item.optString("author", "")));
                pl.cover = item.optString("artwork", item.optString("coverImg", ""));
                long num = item.optLong("worksNum", item.optLong("worksnum", 0));
                if (num <= 0) num = item.optLong("playCount", 0);
                pl.playCount = num > 0 ? String.valueOf(num) : "";
                pl.count = (int) Math.max(0, num);
                synchronized (SHEET_CACHE) { SHEET_CACHE.put(src.key + "|" + platform + "|" + pl.id, item); }
                synchronized (INFO_CACHE) { INFO_CACHE.put(src.key + "|" + platform + "|" + pl.id, item); }
                out.add(pl);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static JSONObject sheetTag(Source s) {
        synchronized (TAG_CACHE) {
            JSONObject c = TAG_CACHE.get(s.key + "|" + s.platform);
            if (c != null) return c;
        }
        String r = invokeSimple(s, "getRecommendSheetTags", "[]", 20000L);
        if (r == null) return null;
        try {
            JSONObject o = new JSONObject(r);
            JSONArray pinned = o.optJSONArray("pinned");
            if (pinned != null && pinned.length() > 0) {
                JSONObject tag = pinned.optJSONObject(0);
                if (tag != null) {
                    synchronized (TAG_CACHE) { TAG_CACHE.put(s.key + "|" + s.platform, tag); }
                    return tag;
                }
            }
            JSONArray groups = o.optJSONArray("data");
            if (groups != null && groups.length() > 0) {
                JSONObject grp = groups.optJSONObject(0);
                JSONArray data = grp == null ? null : grp.optJSONArray("data");
                if (data != null && data.length() > 0) {
                    JSONObject tag = data.optJSONObject(0);
                    if (tag != null) {
                        synchronized (TAG_CACHE) { TAG_CACHE.put(s.key + "|" + s.platform, tag); }
                        return tag;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static LxApi.Pl playlistInfo(String platform, String id) {
        String mfp = nativePlatformToMf(platform);
        if (mfp == null) return null;
        Source src = firstEnabledForPlatform(mfp);
        if (src == null || id == null) return null;
        JSONObject sheet;
        synchronized (SHEET_CACHE) { sheet = SHEET_CACHE.get(src.key + "|" + platform + "|" + id); }
        if (sheet == null) return null;
        LxApi.Pl pl = new LxApi.Pl();
        pl.platform = platform;
        pl.id = id;
        pl.name = clean(sheet.optString("title", "平台歌单"));
        pl.author = clean(sheet.optString("artist", ""));
        pl.cover = sheet.optString("artwork", sheet.optString("coverImg", ""));
        int n = sheet.optInt("worksNum", sheet.optInt("worksnum", 0));
        pl.count = n;
        pl.playCount = n > 0 ? String.valueOf(n) : "";
        return pl;
    }

    static List<Song> playlistSongs(String platform, String id, String sourceLabel) {
        String mfp = nativePlatformToMf(platform);
        if (mfp == null || id == null) return null;
        Source src = firstEnabledForPlatform(mfp);
        if (src == null) return null;
        JSONObject sheet;
        synchronized (SHEET_CACHE) { sheet = SHEET_CACHE.get(src.key + "|" + platform + "|" + id); }
        if (sheet == null) {
            // 进程重启后缓存丢失，尽量用 id/platform 还原一个最小 sheet 对象
            try {
                sheet = new JSONObject();
                sheet.put("id", id);
                sheet.put("platform", mfp);
                sheet.put("title", sourceLabel == null ? "平台歌单" : sourceLabel);
            } catch (Throwable ignored) {
                return null;
            }
        }
        List<Song> out = new ArrayList<>();
        long deadline = System.currentTimeMillis() + 22000L;
        for (int page = 1; page <= 12 && System.currentTimeMillis() < deadline; page++) {
            long remain = Math.max(4000L, Math.min(13000L, deadline - System.currentTimeMillis()));
            String r = invoke(src, readScript(src), vars(src.key), "getMusicSheetInfo", "[" + sheet.toString() + "," + page + "]", remain);
            if (r == null) break;
            try {
                JSONObject o = new JSONObject(r);
                JSONObject si = o.optJSONObject("sheetItem");
                if (si != null) {
                    sheet = si;
                    synchronized (SHEET_CACHE) { SHEET_CACHE.put(src.key + "|" + platform + "|" + id, si); }
                }
                JSONArray arr = o.optJSONArray("musicList");
                if (arr == null || arr.length() == 0) break;
                int before = out.size();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject it = arr.optJSONObject(i);
                    if (it != null) out.add(toSong(it, src));
                }
                if (o.optBoolean("isEnd", false) || out.size() == before) break;
            } catch (Throwable t) {
                break;
            }
        }
        return out.isEmpty() ? null : out;
    }

    // ==================== 播放直链解析 ====================

    static final class Resolved {
        String url;
        String quality;
        String pluginKey;
        String pluginName;
        String itemJson;
        int score;
        long latencyMs;
        long elapsedMs;
    }

    /**
     * 用指定 MusicFree 插件解析这首歌：优先使用歌曲自带的平台 item 直连 getMediaSource，
     * 否则用歌名+歌手在该插件里搜索并打分选最匹配的结果。
     */
    static Resolved resolveForSource(Context ctx, Source src, Song song, String[] qualityOrder, long deadlineMs) {
        long start = System.currentTimeMillis();
        if (src == null || song == null || ctx == null) return null;
        String script = readScript(src);
        if (script == null) return null;
        String vars = vars(src.key);
        int matchScore = 100;
        JSONObject item = null;
        try {
            if (song.mfItemJson != null && !song.mfItemJson.isEmpty() && src.key.equals(song.mfPluginKey)) {
                item = new JSONObject(song.mfItemJson);
            }
        } catch (Throwable ignored) {
        }
        if (item == null) {
            // 同一平台但来自旧缓存/其他插件，先尝试按歌名搜索
            String query = song.titleText() + " " + song.artistText();
            long remain = Math.min(9000L, deadlineMs - System.currentTimeMillis());
            if (remain < 2500L) return null;
            String r = invoke(src, script, vars, "search", "[" + JSONObject.quote(query) + ",1,\"music\"]", remain);
            if (r == null) return null;
            JSONObject best = null;
            int bestScore = -1;
            try {
                JSONObject o = new JSONObject(r);
                JSONArray arr = o.optJSONArray("data");
                if (arr == null) return null;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject it = arr.optJSONObject(i);
                    if (it == null) continue;
                    double dur = it.optDouble("duration", 0);
                    long candDur = dur > 0 ? (dur > 10000 ? (long) dur : (long) (dur * 1000.0)) : 0L;
                    int sc = SourceApi.matchScore(it.optString("title", ""), it.optString("artist", ""), it.optString("album", ""), song, candDur);
                    if (sc > bestScore) {
                        bestScore = sc;
                        best = it;
                    }
                }
            } catch (Throwable ignored) {
            }
            if (best == null || bestScore < 45) return null;
            item = best;
            matchScore = Math.max(1, Math.min(100, bestScore));
        }
        if (qualityOrder == null || qualityOrder.length == 0) qualityOrder = new String[]{"320k", "flac"};
        for (String q : qualityOrder) {
            if (System.currentTimeMillis() >= deadlineMs) break;
            long remain = Math.min(8000L, Math.max(3000L, deadlineMs - System.currentTimeMillis()));
            String r = invoke(src, script, vars, "getMediaSource", "[" + item.toString() + "," + JSONObject.quote(q) + "]", remain);
            if (r == null) continue;
            try {
                JSONObject o = new JSONObject(r);
                JSONObject data = o.optJSONObject("data");
                if (data == null) data = o;
                String url = data.optString("url", "");
                if (url != null && !url.startsWith("http") && data != o) {
                    // 某些插件返回 data.url 或 url 字段
                    url = o.optString("url", url);
                }
                if (SourceApi.isUsableUrl(url) && SourceApi.probePlayable(url, song.durationMs)) {
                    Resolved rr = new Resolved();
                    rr.url = url;
                    rr.quality = data.optString("actualQuality", data.optString("quality", q));
                    rr.pluginKey = src.key;
                    rr.pluginName = src.displayName();
                    rr.itemJson = item.toString();
                    rr.score = matchScore;
                    rr.latencyMs = System.currentTimeMillis() - start;
                    rr.elapsedMs = rr.latencyMs;
                    return rr;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 手动匹配锁定 MusicFree 音源后：复用锁定的 musicItem（candJson），直接用锁定音源重新取链。 */
    static Resolved resolveLockedItem(Context ctx, Source src, Song song, String itemJson, String[] qualityOrder, long deadlineMs) {
        if (src == null || song == null || itemJson == null || itemJson.isEmpty()) return null;
        Song tmp = new Song();
        tmp.title = song.title;
        tmp.artist = song.artist;
        tmp.album = song.album;
        tmp.durationMs = song.durationMs;
        tmp.online = true;
        tmp.mfPluginKey = src.key;
        tmp.mfItemJson = itemJson;
        return resolveForSource(ctx, src, tmp, qualityOrder, deadlineMs);
    }
}