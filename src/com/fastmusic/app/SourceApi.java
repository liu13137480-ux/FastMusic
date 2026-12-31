package com.fastmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 音源中心：
 * 1) 不内置任何在线音源；
 * 2) 仅使用用户在设置中手动添加并启用的音源脚本（.js）或 URL 模板；
 * 3) 未添加音源时直接提示并在设置页由用户自行添加。
 */
final class SourceApi {
    static final class Custom {
        String name;
        String url = "";
    }

    static final class Hit {
        String url;
        String source;
        String platform;
        String quality;
        int score;
        long costMs;
        /** 第五十八轮：发布该结果的音源信息（手动匹配锁定后用同一音源重新取链）。 */
        String kind;      // lx / custom / template
        String key;
        String scriptUrl;
        String accel;
        String candJson;  // 命中的候选 musicInfo（JSON），锁定后复用同一首歌
    }

    /** 匹配过程回调：供播放条 / 播放页实时展示「正在匹配 · 音源数 · 延迟 · 相似度 · 匹配成功」。 */
    interface MatchListener {
        void onProgress(String text);
    }

    /** 第六十轮：手动匹配流式回调——每返回一个可用音源就回调一次（后台线程），列表边搜边出，不用等 9 秒全部结束。 */
    interface OnHit {
        void onHit(List<Hit> sortedHits, int done, int total);
    }

    private static void sortHits(List<Hit> out) {
        Collections.sort(out, new Comparator<Hit>() {
            @Override
            public int compare(Hit a, Hit b) {
                if (a.score != b.score) return b.score - a.score;
                return Long.compare(a.costMs, b.costMs);
            }
        });
    }

    private static void emit(MatchListener l, String text) {
        if (l == null || text == null) return;
        try {
            l.onProgress(text);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 第八十五轮（v0.0.62）匹配算法开关：
     * true  = 新匹配算法 V2（版本标签感知 + 歌名相似度 + 歌手/专辑/时长多因子 + 同平台加权）；
     * false = 完全回退到 v0.0.61 旧算法（旧 matchScoreLegacy 逐字保留）。
     * 旧源码同时备份在 backup/v0.0.61-match-before/，详见交付目录《匹配算法-v0.0.61-旧版记录与回滚说明.md》。
     */
    static final boolean MATCH_V2 = true;

    static final class Candidate {
        String platform;
        JSONObject musicInfo;
        int score;
        /** 第五十六轮：候选歌曲时长（毫秒，0 表示该平台没返回时长），用于时长匹配打分。 */
        long durationMs;
        /** 第八十五轮：候选专辑名，参与匹配度打分（平台未返回时为空串）。 */
        String album = "";
    }

    private static final class CacheItem {
        String url;
        String quality;
        long time;
    }

    private static final Map<String, CacheItem> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, List<Candidate>> CAND_CACHE = new ConcurrentHashMap<>();
    private static final long CACHE_TTL = 8 * 60 * 1000L;
    private static final long CAND_TTL = 30 * 60 * 1000L;
    private static final Map<String, long[]> CAND_TIME = new ConcurrentHashMap<>();
    /** 负缓存：短时间无结果的歌曲直接返回，避免来回切歌反复卡；第五十九轮 120s → 20s，失败后能尽快自动重试。 */
    private static final Map<String, Long> NEG_CACHE = new ConcurrentHashMap<>();
    private static final long NEG_TTL = 20 * 1000L;

    /** 音源健康画像（滑动成功/失败统计 + 熔断冷却）。 */
    private static final class Health {
        int ok, fail, consecFail;
        long totalMs;
        long cooldownUntil;

        synchronized void report(boolean success, long ms) {
            if (success) {
                ok++;
                consecFail = 0;
                totalMs += Math.max(1, ms);
                if (fail > 6) fail = fail / 2; // 滑动衰减
            } else {
                fail++;
                consecFail++;
                if (consecFail >= 3) cooldownUntil = System.currentTimeMillis() + 45_000L;
            }
        }

        synchronized boolean healthy() {
            return System.currentTimeMillis() >= cooldownUntil;
        }

        synchronized int adjust() {
            int total = ok + fail;
            if (total < 2) return 0;
            double rate = (double) ok / total;
            int d = (int) Math.round((rate - 0.5) * 12.0);
            if (consecFail >= 2) d -= 8;
            return Math.max(-12, Math.min(8, d));
        }
    }

    private static final Map<String, Health> HEALTH = new ConcurrentHashMap<>();

    private static Health healthOf(String key) {
        Health h = HEALTH.get(key);
        if (h == null) {
            h = new Health();
            Health old = HEALTH.putIfAbsent(key, h);
            if (old != null) h = old;
        }
        return h;
    }

    private static final String UA_PC = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    private static final String UA_MOBILE = "Mozilla/5.0 (iPhone; CPU iPhone OS 14_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148";

    private SourceApi() {
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Throwable e) {
            return s == null ? "" : s;
        }
    }

    private static String keyOf(Song s) {
        return s.titleText().toLowerCase(Locale.ROOT) + "|" + s.artistText().toLowerCase(Locale.ROOT);
    }

    // ==================== 自定义音源设置存取 ====================

    static boolean isEnabled(Prefs prefs, String key) {
        if (prefs == null) return true;
        String csv = prefs.enabledSources();
        if (csv == null) return false;
        for (String k : csv.split(",")) {
            if (key.equals(k.trim())) return true;
        }
        return false;
    }

    static void setEnabled(Prefs prefs, String key, boolean on) {
        if (prefs == null) return;
        List<String> keys = new ArrayList<>();
        String csv = prefs.enabledSources();
        if (csv != null) {
            for (String k : csv.split(",")) {
                String t = k.trim();
                if (!t.isEmpty() && !keys.contains(t)) keys.add(t);
            }
        }
        if (on && !keys.contains(key)) keys.add(key);
        if (!on) keys.remove(key);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) sb.append(',');
            sb.append(k);
        }
        prefs.setEnabledSources(sb.toString());
    }

    static List<Custom> loadCustom(Prefs prefs) {
        List<Custom> out = new ArrayList<>();
        if (prefs == null) return out;
        try {
            JSONArray arr = new JSONArray(prefs.customSources());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Custom c = new Custom();
                c.name = o.optString("name", "");
                c.url = o.optString("url", "");
                if (!c.url.trim().isEmpty()) out.add(c);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static void saveCustom(Prefs prefs, List<Custom> list) {
        if (prefs == null) return;
        try {
            JSONArray arr = new JSONArray();
            if (list != null) {
                for (Custom c : list) {
                    if (c == null || c.url == null || c.url.trim().isEmpty()) continue;
                    JSONObject o = new JSONObject();
                    o.put("name", c.name == null || c.name.trim().isEmpty() ? "自定义音源" : c.name.trim());
                    o.put("url", c.url.trim());
                    arr.put(o);
                }
            }
            prefs.setCustomSources(arr.toString());
        } catch (Throwable ignored) {
        }
    }

    static void addCustom(Prefs prefs, String name, String url) {
        List<Custom> list = loadCustom(prefs);
        Custom c = new Custom();
        c.name = name == null ? "" : name.trim();
        if (c.name.isEmpty()) c.name = "自定义音源 " + (list.size() + 1);
        c.url = url == null ? "" : url.trim();
        list.add(c);
        saveCustom(prefs, list);
        setEnabled(prefs, "custom:" + c.url, true);
    }

    static void removeCustom(Prefs prefs, int index) {
        List<Custom> list = loadCustom(prefs);
        if (index >= 0 && index < list.size()) {
            String url = list.get(index).url;
            list.remove(index);
            saveCustom(prefs, list);
            setEnabled(prefs, "custom:" + url, false);
        }
    }

    /** 自定义音源不填名称时自动获取：优先读取音源脚本 @name，其次网页 title / 域名。 */
    static String suggestName(String url) {
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return "自定义音源";
        String lower = u.toLowerCase(Locale.ROOT);
        String host = "自定义音源";
        try {
            host = new URL(u).getHost();
        } catch (Throwable ignored) {
        }
        try {
            String body = null;
            if (lower.contains(".js")) {
                try {
                    body = OnlineApi.get(u, 6000, 10000, UA_PC, null);
                } catch (Throwable ignored) {
                }
                if ((body == null || body.length() < 50) && lower.startsWith("https://raw.githubusercontent.com/")) {
                    try {
                        body = OnlineApi.get("https://gh-proxy.org/" + u, 6000, 10000, UA_PC, null);
                    } catch (Throwable ignored) {
                    }
                }
                if (body != null) {
                    Matcher m = Pattern.compile("@name\\s+([^\\r\\n*]+)").matcher(body);
                    if (m.find()) {
                        String n = m.group(1).trim();
                        if (!n.isEmpty()) return n.length() > 30 ? n.substring(0, 30) : n;
                    }
                    Matcher t = Pattern.compile("<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(body);
                    if (t.find() && !t.group(1).trim().isEmpty()) return t.group(1).trim();
                }
                if (body == null || body.length() < 50) {
                    Matcher pm = Pattern.compile("/([A-Za-z0-9_-]+)/latest\\.js").matcher(lower);
                    if (pm.find()) return pm.group(1) + " 音源";
                }
            } else {
                body = OnlineApi.get(u, 5000, 8000, UA_PC, null);
                if (body != null) {
                    String tt = body.trim();
                    if (tt.startsWith("{")) {
                        JSONObject o = new JSONObject(tt);
                        for (String k : new String[]{"name", "title", "sourceName"}) {
                            String v = o.optString(k, "");
                            if (!v.isEmpty()) return v;
                        }
                    }
                    Matcher t = Pattern.compile("<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(body);
                    if (t.find() && !t.group(1).trim().isEmpty()) return t.group(1).trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return host == null || host.isEmpty() ? "自定义音源" : host;
    }

    static int enabledCount(Prefs prefs) {
        if (prefs != null && prefs.sourceProtocol() == Prefs.PROTOCOL_MF) return MusicFreeManager.enabledCount();
        int n = LxSourceStore.selected(prefs).size();
        for (Custom c : loadCustom(prefs)) if (isEnabled(prefs, "custom:" + c.url)) n++;
        return n;
    }

    /** 启动时后台预热所有已选音源的 WebView / 脚本，避免第一首歌冷启动超过 3s 被误判为无音源。 */
    static void warmup(final Context ctx, final Prefs prefs) {
        if (ctx == null || prefs == null) return;
        final Context app = ctx.getApplicationContext();
        if (prefs.sourceProtocol() == Prefs.PROTOCOL_MF) {
            MusicFreeManager.attach(app, prefs);
            for (MusicFreeManager.Source src : MusicFreeManager.enabledSources()) {
                MusicFreeEngine.warmup(app, src.key);
            }
            return;
        }
        final List<LxSourceStore.Source> srcs = LxSourceStore.selected(prefs);
        final List<Custom> customs = loadCustom(prefs);
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(8, srcs.size() + customs.size())));
        try {
            for (final LxSourceStore.Source src : srcs) {
                pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        LxJsEngine.warmup(app, src.key, src.url, src.accel);
                    }
                });
            }
            for (final Custom c : customs) {
                if (c == null || c.url == null) continue;
                final String u = c.url.trim();
                if (!u.toLowerCase(Locale.ROOT).contains(".js")) continue;
                if (!isEnabled(prefs, "custom:" + c.url)) continue;
                pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        LxJsEngine.warmup(app, "custom_" + Integer.toHexString(c.url.hashCode()), c.url, null);
                    }
                });
            }
        } catch (Throwable ignored) {
        }
        pool.shutdown();
    }

    // ==================== 并发匹配最快音源 ====================

    /**
     * 优先播放音质顺序。
     * 第五十六轮：自动档（0）按用户要求改为先 320k、再 flac，本音源两档都没有就放弃该源换下一个源，不再降到 128k。
     * 手动指定的档位仍按指定档优先，其余档位依次兜底。
     */
    static String[] qualityOrder(int pref) {
        switch (pref) {
            case 1:
                return new String[]{"128k", "320k", "flac", "flac24bit"};
            case 2:
                return new String[]{"320k", "flac", "flac24bit"};
            case 3:
                return new String[]{"flac", "320k", "flac24bit"};
            case 4:
                return new String[]{"flac24bit", "flac", "320k"};
            default:
                return new String[]{"320k", "flac"};
        }
    }

    /**
     * 第三十一轮：只读取已匹配成功的直链缓存，不发起任何网络请求。
     * 同一首歌（即使 Song 对象被复制/重建）之前匹配过，可直接复用，不必重新匹配。
     */
    static String cachedUrl(Song s, Prefs prefs) {
        if (s == null) return null;
        try {
            String base = keyOf(s);
            long now = System.currentTimeMillis();
            // 第六十五轮：缓存键只可能是 base 或 base#q0..q4，直接按 6 个键查表，不再遍历整个 CACHE（恢复列表时每首歌都会调用）
            CacheItem bestItem = null;
            for (int q = -1; q <= 4; q++) {
                String ck = q < 0 ? base : base + "#q" + q;
                CacheItem ci = CACHE.get(ck);
                if (ci == null || now - ci.time >= CACHE_TTL || ci.url == null || !ci.url.startsWith("http")) continue;
                if (bestItem == null || ci.time > bestItem.time) bestItem = ci;
            }
            return bestItem == null ? null : bestItem.url;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 第五十四轮：只取当前优先音质档位（#qN）对应的缓存直链，不回退到其它档位；用于手动切换音质后的重新匹配。 */
    static String cachedUrlForQuality(Song s, Prefs prefs) {
        if (s == null) return null;
        try {
            String ck = keyOf(s) + (prefs == null ? "" : "#q" + prefs.audioQuality());
            CacheItem ci = CACHE.get(ck);
            if (ci != null && System.currentTimeMillis() - ci.time < CACHE_TTL
                    && ci.url != null && ci.url.startsWith("http")) {
                return ci.url;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 第五十四轮：读取某首歌已匹配直链对应的实际音质档位（优先当前档位缓存，其次最新缓存）。 */
    static String cachedQuality(Song s, Prefs prefs) {
        if (s == null) return null;
        try {
            String base = keyOf(s);
            long now = System.currentTimeMillis();
            CacheItem exact = CACHE.get(base + (prefs == null ? "" : "#q" + prefs.audioQuality()));
            if (exact != null && exact.quality != null && now - exact.time < CACHE_TTL) return exact.quality;
            String prefix = base + "#";
            String q = null;
            long bestTime = 0;
            for (Map.Entry<String, CacheItem> e : CACHE.entrySet()) {
                if (e.getKey() == null || !e.getKey().startsWith(prefix)) continue;
                CacheItem it = e.getValue();
                if (it == null || it.quality == null || now - it.time >= CACHE_TTL) continue;
                if (it.time > bestTime) {
                    bestTime = it.time;
                    q = it.quality;
                }
            }
            return q;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 第五十九轮：该歌曲是否仍在负缓存保护期内（保护期 20s 内不重复发起，过期后窗口重入即可自动重试）。 */
    static boolean negativeActive(Song s) {
        if (s == null) return false;
        try {
            Long at = NEG_CACHE.get(keyOf(s));
            return at != null && System.currentTimeMillis() - at < NEG_TTL;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void clearNegative(Song s) {
        if (s == null) return;
        try {
            String k = keyOf(s);
            NEG_CACHE.remove(k);
            for (String ck : new ArrayList<>(CACHE.keySet())) {
                if (ck != null && ck.startsWith(k)) CACHE.remove(ck);
            }
        } catch (Throwable ignored) {
        }
    }

    // ==================== 第五十八轮：手动匹配锁定 ====================

    /** 手动匹配后锁定的音源：以后这首歌优先用同一音源同一候选同一音质取链。 */
    static final class LockInfo {
        String sourceName = "";
        String quality = "";
        String platform = "";
        String kind = "";
        String key = "";
        String scriptUrl = "";
        String accel = "";
        String candJson = "";
        String url = "";
        int score;
        long costMs;
        long time;
    }

    private static final String LOCK_SP = "fastmusic_locks";

    private static String lockKey(Song s) {
        return Integer.toHexString(keyOf(s).hashCode());
    }

    static LockInfo getLock(Context ctx, Song s) {
        if (ctx == null || s == null) return null;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(LOCK_SP, Context.MODE_PRIVATE);
            String js = sp.getString(lockKey(s), null);
            if (js == null || js.isEmpty()) return null;
            JSONObject o = new JSONObject(js);
            LockInfo l = new LockInfo();
            l.sourceName = o.optString("sourceName", "");
            l.quality = o.optString("quality", "");
            l.platform = o.optString("platform", "");
            l.kind = o.optString("kind", "");
            l.key = o.optString("key", "");
            l.scriptUrl = o.optString("scriptUrl", "");
            l.accel = o.optString("accel", "");
            l.candJson = o.optString("candJson", "");
            l.url = o.optString("url", "");
            l.score = o.optInt("score", 0);
            l.costMs = o.optLong("costMs", 0);
            l.time = o.optLong("time", 0);
            if (l.scriptUrl.isEmpty() && l.url.isEmpty()) return null;
            return l;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static void setLock(Context ctx, Song s, Hit h) {
        if (ctx == null || s == null || h == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("sourceName", h.source == null ? "" : h.source);
            o.put("quality", h.quality == null ? "" : h.quality);
            o.put("platform", h.platform == null ? "" : h.platform);
            o.put("kind", h.kind == null ? "" : h.kind);
            o.put("key", h.key == null ? "" : h.key);
            o.put("scriptUrl", h.scriptUrl == null ? "" : h.scriptUrl);
            o.put("accel", h.accel == null ? "" : h.accel);
            o.put("candJson", h.candJson == null ? "" : h.candJson);
            o.put("url", h.url == null ? "" : h.url);
            o.put("score", h.score);
            o.put("costMs", h.costMs);
            o.put("time", System.currentTimeMillis());
            ctx.getApplicationContext().getSharedPreferences(LOCK_SP, Context.MODE_PRIVATE)
                    .edit().putString(lockKey(s), o.toString()).commit();
            clearNegative(s);
            try {
                OnlineCache.clearSongCache(ctx.getApplicationContext(), s);
            } catch (Throwable ignored) {
            }
            ReadyStore.mark(s);
        } catch (Throwable ignored) {
        }
    }

    /** 第六十一轮：锁定音源的稳定标识，用于标记整曲缓存来源。 */
    static String lockTag(LockInfo lk) {
        if (lk == null) return "";
        return (lk.sourceName == null ? "" : lk.sourceName) + "|"
                + (lk.quality == null ? "" : lk.quality) + "|"
                + (lk.key == null ? "" : lk.key) + "|"
                + (lk.kind == null ? "" : lk.kind);
    }

    static void removeLock(Context ctx, Song s) {
        if (ctx == null || s == null) return;
        try {
            ctx.getApplicationContext().getSharedPreferences(LOCK_SP, Context.MODE_PRIVATE)
                    .edit().remove(lockKey(s)).commit();
            clearNegative(s);
        } catch (Throwable ignored) {
        }
    }

    /** 按锁定信息重新取链：先试保存的直链（还新鲜且探测可播），不行再用锁定的音源+候选重新解析。 */
    private static String resolveLocked(Song s, Prefs prefs, Context ctx, LockInfo lk) {
        try {
            if (lk.url != null && lk.url.startsWith("http") && System.currentTimeMillis() - lk.time < 20 * 60 * 1000L
                    && probePlayable(lk.url, s.durationMs)) {
                return lk.url;
            }
            if ("lx".equals(lk.kind) || "custom".equals(lk.kind)) {
                List<Candidate> cands = new ArrayList<>();
                Candidate c = new Candidate();
                c.platform = lk.platform;
                c.score = lk.score;
                if (lk.candJson != null && !lk.candJson.isEmpty()) c.musicInfo = new JSONObject(lk.candJson);
                cands.add(c);
                LxJsEngine.Resolved r = LxJsEngine.resolveHit(ctx, lk.key, lk.scriptUrl, lk.accel, cands, lk.quality, 0);
                if (r != null && r.url != null && r.url.startsWith("http") && probePlayable(r.url, s.durationMs)) return r.url;
            } else if ("mf".equals(lk.kind)) {
                MusicFreeManager.Source ms = MusicFreeManager.find(lk.key);
                if (ms != null) {
                    String[] order = new String[]{lk.quality};
                    if (lk.quality == null || lk.quality.isEmpty()) order = qualityOrder(prefs == null ? 0 : prefs.audioQuality());
                    MusicFreeManager.Resolved rr = MusicFreeManager.resolveLockedItem(ctx, ms, s, lk.candJson, order,
                            System.currentTimeMillis() + 12000L);
                    if (rr != null && rr.url != null && rr.url.startsWith("http") && probePlayable(rr.url, s.durationMs)) return rr.url;
                }
            } else if ("template".equals(lk.kind)) {
                Custom c = new Custom();
                c.name = lk.sourceName;
                c.url = lk.scriptUrl;
                String u = resolveCustom(c, s);
                if (u != null && u.startsWith("http") && probePlayable(u, s.durationMs)) return u;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (lk.url != null && lk.url.startsWith("http") && probePlayable(lk.url, s.durationMs)) return lk.url;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 第六十二轮：是否至少有一个手动添加并启用的音源（用于首次使用无音源时的播放前提示）。 */
    static boolean hasUsableSource(Prefs prefs) {
        if (prefs == null) return true;
        if (prefs.sourceProtocol() == Prefs.PROTOCOL_MF) return MusicFreeManager.enabledCount() > 0;
        try {
            if (!LxSourceStore.selected(prefs).isEmpty()) return true;
        } catch (Throwable ignored) {
        }
        try {
            for (Custom c : loadCustom(prefs)) {
                if (isEnabled(prefs, "custom:" + c.url)) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 匹配取消令牌：点击暂停/播放按钮或切换窗口时立即中断正在进行的候选搜索与音源请求。 */
    static final class Cancel {
        private volatile boolean cancelled;
        void cancel() { cancelled = true; }
        boolean isCancelled() { return cancelled; }
    }

    static String resolveFastest(final Song s, final Prefs prefs, final Context ctx) {
        return resolveFastest(s, prefs, ctx, null, null);
    }

    static String resolveFastest(final Song s, final Prefs prefs, final Context ctx, final MatchListener listener) {
        return resolveFastest(s, prefs, ctx, listener, null);
    }

    static String resolveFastest(final Song s, final Prefs prefs, final Context ctx, final MatchListener listener, final Cancel cancel) {
        if (s == null || (cancel != null && cancel.isCancelled())) return null;
        String baseKey = keyOf(s);
        // 第五十八轮：手动匹配锁定过音源的歌曲，固定先用锁定的音源（在负缓存 / 自动匹配缓存之前判断）
        if (ctx != null) {
            LockInfo lk = getLock(ctx, s);
            if (lk != null) {
                emit(listener, "正在使用锁定音源 · " + lk.sourceName);
                String lu = resolveLocked(s, prefs, ctx, lk);
                if (lu != null) {
                    String ck0 = baseKey + (prefs == null ? "" : "#q" + prefs.audioQuality());
                    cacheResult(ck0, lu, lk.quality);
                    NEG_CACHE.remove(baseKey);
                    try {
                        OnlineCache.setCacheOwner(ctx.getApplicationContext(), s, lockTag(lk));
                    } catch (Throwable ignored) {
                    }
                    Log.d("FastMusicSrc", "locked winner=" + lk.sourceName + " score=" + lk.score
                            + " q=" + lk.quality + " url=" + lu);
                    emit(listener, "已锁定音源 · " + lk.sourceName + " · 相似度 " + lk.score + "% · 延迟 " + lk.costMs + "ms");
                    return lu;
                }
                Log.d("FastMusicSrc", "locked source failed, fallback auto: " + lk.sourceName);
            }
        }
        Long negAt = NEG_CACHE.get(baseKey);
        if (negAt != null && System.currentTimeMillis() - negAt < NEG_TTL) {
            Log.d("FastMusicSrc", "negative cache hit title=" + s.titleText());
            emit(listener, "无可用音源（近期已匹配失败）");
            return null;
        }
        String ck = baseKey + (prefs == null ? "" : "#q" + prefs.audioQuality());
        CacheItem ci = CACHE.get(ck);
        if (ci != null && System.currentTimeMillis() - ci.time < CACHE_TTL) {
            emit(listener, "匹配成功 · 已缓存音源");
            return ci.url;
        }
        final String[] qualityOrder = qualityOrder(prefs == null ? 0 : prefs.audioQuality());
        final int timeoutSec = prefs == null ? 5 : prefs.sourceTimeoutSec();
        // 第一轮：MusicFree 协议独立走插件搜索/取链，不依赖原 LX 脚本与候选搜索
        if (prefs != null && prefs.sourceProtocol() == Prefs.PROTOCOL_MF) {
            return resolveMfFastest(s, prefs, ctx, listener, cancel, qualityOrder, timeoutSec, baseKey, ck);
        }
        // 不内置音源：没有任何手动添加并启用的音源时，直接提示，不发起任何在线搜索
        boolean hasCustom = false;
        for (Custom c : loadCustom(prefs)) {
            if (prefs == null || isEnabled(prefs, "custom:" + c.url)) {
                hasCustom = true;
                break;
            }
        }
        if (LxSourceStore.selected(prefs).isEmpty() && !hasCustom) {
            emit(listener, "未添加音源 · 请在设置中手动添加音源");
            return null;
        }
        emit(listener, "正在匹配 · 获取候选歌曲…");

        ExecutorService pool = null;
        try {
            // 1) 候选元数据四路并行，每个入口取匹配度最高的前 3 首（快速平台先返回就先用，候选阶段最多 2.2s）
            final List<Candidate> candidates = candidatesFor(s, ck, System.currentTimeMillis() + 2200L, cancel);
            if (cancel != null && cancel.isCancelled()) return null;
            // 第五十九轮：音源解析的超时从候选拿到之后再单独计算，不再和候选搜索共用 5s（之前候选占掉约 2.2s，慢音源刚好被截断）
            final long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
            final List<Callable<Hit>> tasks = buildTasks(s, prefs, ctx, candidates, qualityOrder, deadline);

            if (tasks.isEmpty()) {
                emit(listener, "无可用音源（未启用音源）");
                return null;
            }
            if (deadline - System.currentTimeMillis() <= 0) {
                emit(listener, "无可用音源（获取候选超时）");
                return null;
            }
            final int totalTasks = tasks.size();
            emit(listener, "正在匹配 · " + totalTasks + " 个音源并发 · 超时 " + timeoutSec + "s");

            // 所有选中音源同时开跑（最多 24 路），收集全部命中后按「匹配度最高 → 耗时最短」挑选
            pool = Executors.newFixedThreadPool(Math.max(1, Math.min(24, tasks.size())));
            CompletionService<Hit> cs = new ExecutorCompletionService<>(pool);
            List<Future<Hit>> futures = new ArrayList<>();
            for (Callable<Hit> t : tasks) futures.add(cs.submit(t));
            Hit best = null;
            long matchStart = System.currentTimeMillis();
            int done = 0;
            try {
                for (int i = 0; i < tasks.size(); i++) {
                    long remain = deadline - System.currentTimeMillis();
                    if (remain <= 0) break;
                    if (cancel != null && cancel.isCancelled()) break;
                    Hit h = null;
                    boolean got = false;
                    // 分片等待，最多 100ms 检查一次取消令牌，保证点击暂停/播放能立即中断匹配
                    while (remain > 0) {
                        if (cancel != null && cancel.isCancelled()) break;
                        Future<Hit> fx = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                        if (fx != null) {
                            got = true;
                            try {
                                h = fx.get();
                            } catch (Throwable ignored) {
                            }
                            break;
                        }
                        remain = deadline - System.currentTimeMillis();
                    }
                    if (cancel != null && cancel.isCancelled()) break;
                    // 第五十六轮：修复“某个音源失败（返回 null）就中断整轮收集”的问题——
                    // 只有等到超时还没完成（!got）才停止，失败音源只算完成一个，继续等其他音源的结果
                    if (!got) break;
                    done++;
                    if (h != null && h.url != null && h.url.startsWith("http")) {
                        if (best == null || h.score > best.score
                                || (h.score == best.score && h.costMs < best.costMs)) {
                            best = h;
                        }
                    }
                    long elapsed = System.currentTimeMillis() - matchStart;
                    if (best != null) {
                        emit(listener, "正在匹配 " + done + "/" + totalTasks + " 个音源 · 最高相似度 "
                                + best.score + "% · 延迟 " + best.costMs + "ms");
                    } else {
                        emit(listener, "正在匹配 " + done + "/" + totalTasks + " 个音源 · 已等待 " + elapsed + "ms");
                    }
                    // 满分匹配（歌名 + 时长 + 歌手完全一致）立即采用；
                    // 90 分以上高置信度结果再等一小会儿，若没有更高分/更快的就直接用，避免每次死等满超时
                    if (best != null && best.score >= 100) break;
                    if (best != null && best.score >= 90 && elapsed >= 850L) break;
                }
            } catch (Throwable ignored) {
            } finally {
                for (Future<Hit> f : futures) {
                    try {
                        f.cancel(true);
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (cancel != null && cancel.isCancelled()) {
                Log.d("FastMusicSrc", "match cancelled title=" + s.titleText());
                return null;
            }
            if (best != null) {
                Log.d("FastMusicSrc", "winner=" + best.source + " score=" + best.score + " q=" + best.quality
                        + " cost=" + best.costMs + " platform=" + best.platform + " url=" + best.url);
                cacheResult(ck, best.url, best.quality);
                NEG_CACHE.remove(baseKey);
                emit(listener, "匹配成功 · " + best.source + " · 相似度 " + best.score + "% · 延迟 " + best.costMs + "ms");
                Log.d("FastMusicSrc", "match success shown: " + best.source + " " + best.score + "% " + best.costMs + "ms");
                return best.url;
            }
        } catch (Throwable ignored) {
        } finally {
            if (pool != null) try {
                pool.shutdownNow();
            } catch (Throwable ignored) {
            }
        }

        if (cancel != null && cancel.isCancelled()) return null;
        // 第二十轮：强制走音源匹配，不再回退官方预览链接；超时未命中直接返回 null，
        // 由播放服务提示「无可用音源」并自动切到下一首。
        Log.d("FastMusicSrc", "no source within " + timeoutSec + "s for " + s.titleText());
        // 记录短负缓存：未匹配歌曲在列表里应灰显不可点，短时间内不重复发起匹配拖慢界面
        NEG_CACHE.put(baseKey, System.currentTimeMillis());
        emit(listener, "无可用音源 · " + timeoutSec + "s 内未匹配到");
        return null;
    }

    /** 切换音源协议时清空内存匹配缓存，避免 LX 与 MusicFree 结果互相串用。 */
    static void resetForProtocolSwitch() {
        CACHE.clear();
        NEG_CACHE.clear();
        CAND_CACHE.clear();
        CAND_TIME.clear();
    }

    /** MusicFree 协议：把已启用插件按平台优先排序后，每个插件一个并发解析任务。 */
    private static List<Callable<Hit>> buildMfTasks(final Song s, final Prefs prefs, final Context ctx,
                                                    final String[] qualityOrder, final long deadline) {
        List<Callable<Hit>> tasks = new ArrayList<>();
        List<MusicFreeManager.Source> srcs = MusicFreeManager.enabledSources();
        if (srcs.isEmpty()) return tasks;
        String prefPlatform = s.mfPlatform != null && !s.mfPlatform.isEmpty()
                ? s.mfPlatform : MusicFreeManager.nativePlatformToMf(s.onlinePlatform);
        if (prefPlatform != null && !prefPlatform.isEmpty()) {
            final String pp = prefPlatform;
            Collections.sort(srcs, new Comparator<MusicFreeManager.Source>() {
                @Override
                public int compare(MusicFreeManager.Source a, MusicFreeManager.Source b) {
                    boolean aa = pp.equalsIgnoreCase(a.platform);
                    boolean bb = pp.equalsIgnoreCase(b.platform);
                    if (aa == bb) return 0;
                    return aa ? -1 : 1;
                }
            });
        }
        final Context c = ctx != null ? ctx : MusicFreeManager.ctx();
        for (final MusicFreeManager.Source src : srcs) {
            tasks.add(new Callable<Hit>() {
                @Override
                public Hit call() {
                    long t0 = System.currentTimeMillis();
                    MusicFreeManager.Resolved rr = MusicFreeManager.resolveForSource(c, src, s, qualityOrder, deadline);
                    if (rr == null || rr.url == null || !rr.url.startsWith("http")) return null;
                    Hit h = new Hit();
                    h.url = rr.url;
                    h.source = src.displayName();
                    h.platform = src.platform;
                    h.quality = rr.quality;
                    h.score = rr.score;
                    h.costMs = System.currentTimeMillis() - t0;
                    h.kind = "mf";
                    h.key = src.key;
                    h.scriptUrl = src.url == null || src.url.isEmpty() ? src.key : src.url;
                    h.candJson = rr.itemJson;
                    return h;
                }
            });
        }
        return tasks;
    }

    private static String resolveMfFastest(final Song s, final Prefs prefs, final Context ctx, final MatchListener listener,
                                           final Cancel cancel, final String[] qualityOrder, final int timeoutSec,
                                           final String baseKey, final String ck) {
        final Context c = ctx != null ? ctx : MusicFreeManager.ctx();
        if (c == null) return null;
        MusicFreeManager.attach(c, prefs);
        if (MusicFreeManager.enabledCount() == 0) {
            emit(listener, "未添加音源 · 请在设置中添加 MusicFree 音源");
            return null;
        }
        // MusicFree 插件需要先走插件搜索/取链，冷启动比 LX 脚本略慢：超时取 设置值×2（至少 9s，最多 20s）
        final int waitSec = Math.max(9, Math.min(20, timeoutSec * 2));
        final long deadline = System.currentTimeMillis() + waitSec * 1000L;
        final List<Callable<Hit>> tasks = buildMfTasks(s, prefs, c, qualityOrder, deadline);
        if (tasks.isEmpty()) {
            emit(listener, "无可用音源（未启用 MusicFree 插件）");
            return null;
        }
        emit(listener, "正在匹配 · " + tasks.size() + " 个 MusicFree 插件 · 超时 " + waitSec + "s");
        ExecutorService pool = null;
        try {
            pool = Executors.newFixedThreadPool(Math.max(1, Math.min(8, tasks.size())));
            CompletionService<Hit> cs = new ExecutorCompletionService<>(pool);
            List<Future<Hit>> futures = new ArrayList<>();
            for (Callable<Hit> t : tasks) futures.add(cs.submit(t));
            Hit best = null;
            int done = 0;
            long start = System.currentTimeMillis();
            for (int i = 0; i < tasks.size(); i++) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) break;
                if (cancel != null && cancel.isCancelled()) break;
                Future<Hit> fx = null;
                while (remain > 0) {
                    if (cancel != null && cancel.isCancelled()) break;
                    fx = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                    if (fx != null) break;
                    remain = deadline - System.currentTimeMillis();
                }
                if (cancel != null && cancel.isCancelled()) break;
                if (fx == null) break;
                done++;
                Hit h = null;
                try {
                    h = fx.get();
                } catch (Throwable ignored) {
                }
                if (h != null && h.url != null && h.url.startsWith("http")) {
                    if (best == null || h.score > best.score || (h.score == best.score && h.costMs < best.costMs)) best = h;
                }
                long elapsed = System.currentTimeMillis() - start;
                if (best != null) {
                    emit(listener, "正在匹配 " + done + "/" + tasks.size() + " 个插件 · 最高相似度 " + best.score
                            + "% · 延迟 " + best.costMs + "ms");
                } else {
                    emit(listener, "正在匹配 " + done + "/" + tasks.size() + " 个插件 · 已等待 " + elapsed + "ms");
                }
                if (best != null && best.score >= 100) break;
                if (best != null && best.score >= 90 && elapsed >= 900L) break;
            }
            for (Future<Hit> f : futures) {
                try {
                    f.cancel(true);
                } catch (Throwable ignored) {
                }
            }
            if (cancel != null && cancel.isCancelled()) return null;
            if (best != null) {
                cacheResult(ck, best.url, best.quality);
                NEG_CACHE.remove(baseKey);
                emit(listener, "匹配成功 · " + best.source + " · 相似度 " + best.score + "% · 延迟 " + best.costMs + "ms");
                Log.d("FastMusicSrc", "mf winner=" + best.source + " score=" + best.score + " q=" + best.quality
                        + " cost=" + best.costMs + " url=" + best.url);
                return best.url;
            }
        } catch (Throwable ignored) {
        } finally {
            if (pool != null) try {
                pool.shutdownNow();
            } catch (Throwable ignored) {
            }
        }
        if (cancel != null && cancel.isCancelled()) return null;
        NEG_CACHE.put(baseKey, System.currentTimeMillis());
        emit(listener, "无可用音源 · MusicFree 插件未匹配到");
        return null;
    }

    private static List<Hit> matchMfAll(final Song s, final Prefs prefs, final Context ctx, final MatchListener listener, final OnHit onHit) {
        List<Hit> out = new ArrayList<>();
        final Context c = ctx != null ? ctx : MusicFreeManager.ctx();
        if (c == null) return out;
        MusicFreeManager.attach(c, prefs);
        if (MusicFreeManager.enabledCount() == 0) {
            emit(listener, "未添加音源 · 请在设置中添加 MusicFree 音源");
            return out;
        }
        final String[] qOrder = qualityOrder(prefs == null ? 0 : prefs.audioQuality());
        final long deadline = System.currentTimeMillis() + 14000L;
        final List<Callable<Hit>> tasks = buildMfTasks(s, prefs, c, qOrder, deadline);
        if (tasks.isEmpty()) {
            emit(listener, "无可用音源（未启用 MusicFree 插件）");
            return out;
        }
        emit(listener, "正在搜索全部 MusicFree 插件…");
        ExecutorService pool = null;
        try {
            pool = Executors.newFixedThreadPool(Math.max(1, Math.min(8, tasks.size())));
            CompletionService<Hit> cs = new ExecutorCompletionService<>(pool);
            List<Future<Hit>> futures = new ArrayList<>();
            for (Callable<Hit> t : tasks) futures.add(cs.submit(t));
            int done = 0;
            for (int i = 0; i < tasks.size(); i++) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) break;
                Future<Hit> fx = null;
                while (remain > 0) {
                    fx = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                    if (fx != null) break;
                    remain = deadline - System.currentTimeMillis();
                }
                if (fx == null) break;
                done++;
                Hit h = null;
                try {
                    h = fx.get();
                } catch (Throwable ignored) {
                }
                if (h != null && h.url != null && h.url.startsWith("http")) {
                    out.add(h);
                    if (onHit != null) {
                        try {
                            List<Hit> snap = new ArrayList<>(out);
                            sortHits(snap);
                            onHit.onHit(snap, done, tasks.size());
                        } catch (Throwable ignored) {
                        }
                    }
                }
                emit(listener, "已找到 " + out.size() + " 个可用音源 · 已完成 " + done + "/" + tasks.size());
            }
            for (Future<Hit> f : futures) {
                try {
                    f.cancel(true);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (pool != null) try {
                pool.shutdownNow();
            } catch (Throwable ignored) {
            }
        }
        sortHits(out);
        return out;
    }

    /** 第五十八轮：构建所有选中音源（网页脚本 + 自定义音源）的并发匹配任务，自动匹配和手动匹配共用。 */
    private static List<Callable<Hit>> buildTasks(final Song s, final Prefs prefs, final Context ctx,
                                                 final List<Candidate> candidates, final String[] qualityOrder, final long deadline) {
        List<Callable<Hit>> tasks = new ArrayList<>();

        // 2) 网页音源里选中的脚本音源：所有选中音源同时并发匹配
        if (prefs != null) {
            for (final LxSourceStore.Source src : LxSourceStore.selected(prefs)) {
                final Health hh = healthOf("lx:" + src.key);
                if (!hh.healthy()) {
                    Log.d("FastMusicSrc", "source in cooldown " + src.key);
                    continue;
                }
                tasks.add(new Callable<Hit>() {
                    @Override
                    public Hit call() {
                        long t0 = System.currentTimeMillis();
                        LxJsEngine.Resolved res = null;
                        String qUsed = null;
                        try {
                            // 第五十六轮：音源按音质顺序（自动 320k → flac）尝试；脚本给出直链后先探测是否真能拉流，
                            // 403/404/HTML/JSON 等坏链从下一个候选继续，本音源连试 3 个候选都不行或两档都没有就放弃该源，换下一个音源
                            for (int qi = 0; qi < qualityOrder.length && res == null; qi++) {
                                if (System.currentTimeMillis() >= deadline) break;
                                int startIdx = 0;
                                int probes = 0;
                                while (probes < 3 && startIdx < candidates.size() && System.currentTimeMillis() < deadline) {
                                    LxJsEngine.Resolved r = LxJsEngine.resolveHit(ctx, src.key, src.url, src.accel, candidates, qualityOrder[qi], startIdx);
                                    if (r == null || !isUsableUrl(r.url)) {
                                        if (r != null && r.url != null) Log.d("FastMusicSrc", "lx " + src.key + " bad url=" + r.url);
                                        break;
                                    }
                                    probes++;
                                    if (probePlayable(r.url, s.durationMs)) {
                                        res = r;
                                        qUsed = qualityOrder[qi];
                                        break;
                                    }
                                    Log.d("FastMusicSrc", "lx " + src.key + " probe fail idx=" + r.candidateIndex + " q=" + qualityOrder[qi]);
                                    int next = r.candidateIndex + 1;
                                    if (next <= startIdx) break;
                                    startIdx = next;
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        if (res == null || res.url == null || !res.url.startsWith("http")) {
                            hh.report(false, System.currentTimeMillis() - t0);
                            Log.d("FastMusicSrc", "lx " + src.key + " fail cost=" + (System.currentTimeMillis() - t0));
                            return null;
                        }
                        hh.report(true, System.currentTimeMillis() - t0);
                        int idx = res.candidateIndex;
                        Candidate used = (idx >= 0 && idx < candidates.size()) ? candidates.get(idx) : null;
                        Hit h = new Hit();
                        h.url = res.url;
                        h.source = src.name;
                        h.platform = used == null ? "" : used.platform;
                        h.quality = qUsed;
                        h.score = used == null ? 40 : used.score;
                        h.score = Math.max(0, Math.min(100, h.score + hh.adjust()));
                        h.costMs = System.currentTimeMillis() - t0;
                        h.kind = "lx";
                        h.key = src.key;
                        h.scriptUrl = src.url;
                        h.accel = src.accel;
                        h.candJson = used == null || used.musicInfo == null ? null : used.musicInfo.toString();
                        Log.d("FastMusicSrc", "lx " + src.key + " hit cost=" + h.costMs + " score=" + h.score
                                + " q=" + qUsed + " cand=" + idx + " url=" + h.url);
                        return h;
                    }
                });
            }
        }

        // 3) 自定义音源（.js 走音源脚本，其他按 URL 模板），同样并发参与评分
        final List<Custom> customs = loadCustom(prefs);
        for (final Custom c : customs) {
            if (prefs != null && !isEnabled(prefs, "custom:" + c.url)) continue;
            tasks.add(new Callable<Hit>() {
                @Override
                public Hit call() {
                    long t0 = System.currentTimeMillis();
                    LxJsEngine.Resolved res = null;
                    String qUsed = null;
                    try {
                        String uu = c.url.trim().toLowerCase(Locale.ROOT);
                        if (uu.contains(".js")) {
                            // 第五十六轮：与网页音源同样按 320k → flac 尝试，直链探测不过则换下一个候选
                            final String ckey = "custom_" + Integer.toHexString(c.url.hashCode());
                            for (int qi = 0; qi < qualityOrder.length && res == null; qi++) {
                                if (System.currentTimeMillis() >= deadline) break;
                                int startIdx = 0;
                                int probes = 0;
                                while (probes < 3 && startIdx < candidates.size() && System.currentTimeMillis() < deadline) {
                                    LxJsEngine.Resolved r = LxJsEngine.resolveHit(ctx, ckey, c.url, null, candidates, qualityOrder[qi], startIdx);
                                    if (r == null || !isUsableUrl(r.url)) {
                                        if (r != null && r.url != null) Log.d("FastMusicSrc", "custom " + c.name + " bad url=" + r.url);
                                        break;
                                    }
                                    probes++;
                                    if (probePlayable(r.url, s.durationMs)) {
                                        res = r;
                                        qUsed = qualityOrder[qi];
                                        break;
                                    }
                                    Log.d("FastMusicSrc", "custom " + c.name + " probe fail idx=" + r.candidateIndex + " q=" + qualityOrder[qi]);
                                    int next = r.candidateIndex + 1;
                                    if (next <= startIdx) break;
                                    startIdx = next;
                                }
                            }
                        } else {
                            String u = resolveCustom(c, s);
                            if (isUsableUrl(u) && probePlayable(u, s.durationMs)) {
                                res = new LxJsEngine.Resolved();
                                res.url = u;
                                res.candidateIndex = -1;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    if (res == null || res.url == null || !res.url.startsWith("http")) {
                        Log.d("FastMusicSrc", "custom " + c.name + " fail cost=" + (System.currentTimeMillis() - t0));
                        return null;
                    }
                    int idx = res.candidateIndex;
                    Candidate used = (idx >= 0 && idx < candidates.size()) ? candidates.get(idx) : null;
                    Hit h = new Hit();
                    h.url = res.url;
                    h.source = c.name;
                    h.platform = used == null ? "custom" : used.platform;
                    h.quality = qUsed;
                    h.score = used == null ? 60 : used.score;
                    h.costMs = System.currentTimeMillis() - t0;
                    boolean jsKind = c.url != null && c.url.toLowerCase(Locale.ROOT).contains(".js");
                    h.kind = jsKind ? "custom" : "template";
                    h.key = jsKind ? ("custom_" + Integer.toHexString(c.url.hashCode())) : "";
                    h.scriptUrl = c.url;
                    h.candJson = used == null || used.musicInfo == null ? null : used.musicInfo.toString();
                    Log.d("FastMusicSrc", "custom " + c.name + " hit cost=" + h.costMs + " score=" + h.score
                            + " q=" + qUsed + " url=" + h.url);
                    return h;
                }
            });
        }
        return tasks;
    }

    /**
     * 第五十八轮：手动匹配——同时跑全部已启用音源，不提前停止，收集所有能播的结果（每个音源最多一条），
     * 按「评分高 → 延迟短」排序返回。给足 9 秒让慢一点的音源也能回来。
     */
    static List<Hit> matchAll(final Song s, final Prefs prefs, final Context ctx, final MatchListener listener) {
        return matchAll(s, prefs, ctx, listener, null);
    }

    static List<Hit> matchAll(final Song s, final Prefs prefs, final Context ctx, final MatchListener listener, final OnHit onHit) {
        if (s != null && prefs != null && prefs.sourceProtocol() == Prefs.PROTOCOL_MF) {
            return matchMfAll(s, prefs, ctx, listener, onHit);
        }
        List<Hit> out = new ArrayList<>();
        if (s == null) return out;
        boolean hasCustom = false;
        for (Custom c : loadCustom(prefs)) {
            if (prefs == null || isEnabled(prefs, "custom:" + c.url)) {
                hasCustom = true;
                break;
            }
        }
        if (LxSourceStore.selected(prefs).isEmpty() && !hasCustom) {
            emit(listener, "未添加音源 · 请在设置中手动添加音源");
            return out;
        }
        final String[] qOrder = qualityOrder(prefs == null ? 0 : prefs.audioQuality());
        emit(listener, "正在搜索全部音源…");
        ExecutorService pool = null;
        try {
            final List<Candidate> candidates = candidatesFor(s, keyOf(s), System.currentTimeMillis() + 2200L, null);
            final long deadline = System.currentTimeMillis() + 9000L;
            final List<Callable<Hit>> tasks = buildTasks(s, prefs, ctx, candidates, qOrder, deadline);
            if (tasks.isEmpty()) {
                emit(listener, "无可用音源（未启用音源）");
                return out;
            }
            emit(listener, "正在匹配 " + tasks.size() + " 个音源…");
            pool = Executors.newFixedThreadPool(Math.max(1, Math.min(24, tasks.size())));
            CompletionService<Hit> cs = new ExecutorCompletionService<>(pool);
            List<Future<Hit>> futures = new ArrayList<>();
            for (Callable<Hit> t : tasks) futures.add(cs.submit(t));
            int done = 0;
            for (int i = 0; i < tasks.size(); i++) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) break;
                boolean got = false;
                Hit h = null;
                while (remain > 0) {
                    Future<Hit> fx = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                    if (fx != null) {
                        got = true;
                        try {
                            h = fx.get();
                        } catch (Throwable ignored) {
                        }
                        break;
                    }
                    remain = deadline - System.currentTimeMillis();
                }
                if (!got) break;
                done++;
                if (h != null && h.url != null && h.url.startsWith("http")) {
                    out.add(h);
                    if (onHit != null) {
                        try {
                            List<Hit> snap = new ArrayList<>(out);
                            sortHits(snap);
                            onHit.onHit(snap, done, tasks.size());
                        } catch (Throwable ignored) {
                        }
                    }
                }
                emit(listener, "已找到 " + out.size() + " 个可用音源 · 已完成 " + done + "/" + tasks.size());
            }
            for (Future<Hit> f : futures) {
                try {
                    f.cancel(true);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (pool != null) try {
                pool.shutdownNow();
            } catch (Throwable ignored) {
            }
        }
        sortHits(out);
        Log.d("FastMusicSrc", "matchAll done count=" + out.size() + " title=" + s.titleText());
        return out;
    }

    private static void cacheResult(String ck, String url, String quality) {
        CacheItem item = new CacheItem();
        item.url = url;
        item.quality = quality;
        item.time = System.currentTimeMillis();
        CACHE.put(ck, item);
    }

    private static String resolveNativeFallback(final Song s) {
        ExecutorService pool = Executors.newFixedThreadPool(3);
        CompletionService<Hit> cs = new ExecutorCompletionService<>(pool);
        List<Future<Hit>> fs = new ArrayList<>();
        String[] keys = {"itunes", "netease", "kuwo"};
        for (final String k : keys) {
            fs.add(cs.submit(new Callable<Hit>() {
                @Override
                public Hit call() {
                    String u = null;
                    try {
                        if ("itunes".equals(k)) u = resolveItunes(s);
                        else if ("netease".equals(k)) u = resolveNetease(s);
                        else u = resolveKuwo(s);
                    } catch (Throwable ignored) {
                    }
                    if (u == null || !u.startsWith("http")) return null;
                    Hit h = new Hit();
                    h.url = u;
                    h.source = k;
                    return h;
                }
            }));
        }
        try {
            long deadline = System.currentTimeMillis() + 8000L;
            for (int i = 0; i < fs.size(); i++) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) break;
                Future<Hit> f = cs.poll(remain, TimeUnit.MILLISECONDS);
                if (f == null) break;
                try {
                    Hit h = f.get();
                    if (h != null && h.url != null) return h.url;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            for (Future<Hit> f : fs) try {
                f.cancel(true);
            } catch (Throwable ignored) {
            }
            pool.shutdownNow();
        }
        return null;
    }

    // ==================== 平台搜索：构造音源脚本需要的 musicInfo ====================

    /** 第五十六轮：一轮四平台并行候选搜索（关键词由调用方给出），每个平台内部按打分保留前 3 首。 */
    private static List<Candidate> searchAll(final Song s, final String kw, long endMs, final Cancel cancel) {
        final String[] platforms = new String[]{"tx", "wy", "kg", "kw"};
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Candidate> all = new ArrayList<>();
        List<Future<List<Candidate>>> futuresCand = new ArrayList<>();
        try {
            CompletionService<List<Candidate>> cs = new ExecutorCompletionService<>(pool);
            for (final String p : platforms) {
                futuresCand.add(cs.submit(new Callable<List<Candidate>>() {
                    @Override
                    public List<Candidate> call() {
                        List<Candidate> out = new ArrayList<>();
                        try {
                            if ("tx".equals(p)) searchQQ(kw, s, out);
                            else if ("wy".equals(p)) searchNetease(kw, s, out);
                            else if ("kg".equals(p)) searchKugou(kw, s, out);
                            else searchKuwo(kw, s, out);
                        } catch (Throwable ignored) {
                        }
                        return out;
                    }
                }));
            }
            int done = 0;
            // 第五十九轮：流式候选——第一个能返回候选的平台到达后再多等 700ms 收其它平台，
            // 酷我/网易云 0.2~0.4s 就返回、QQ 要 2s+，不必为慢平台干等到 2.2s 才开跑音源
            long softEnd = 0;
            while (done < 4) {
                long now = System.currentTimeMillis();
                long end = endMs;
                if (softEnd > 0 && softEnd < end) end = softEnd;
                long remain = end - now;
                if (remain <= 0) break;
                if (cancel != null && cancel.isCancelled()) break;
                // 分片等待，取消时 100ms 内退出候选搜索
                Future<List<Candidate>> f = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                if (f == null) continue;
                done++;
                try {
                    List<Candidate> one = f.get();
                    if (one != null && !one.isEmpty()) {
                        all.addAll(one);
                        if (softEnd == 0) {
                            softEnd = System.currentTimeMillis() + 700L;
                        } else if (MATCH_V2) {
                            // 第八十五轮 V2：已有高置信度候选（≥85）就不再为慢平台多等，最多再等 250ms
                            int topNow = 0;
                            for (Candidate cc : all) if (cc != null && cc.score > topNow) topNow = cc.score;
                            if (topNow >= 85) {
                                long fast = System.currentTimeMillis() + 250L;
                                if (fast < softEnd) softEnd = fast;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            for (Future<List<Candidate>> f : futuresCand) {
                try {
                    f.cancel(true);
                } catch (Throwable ignored) {
                }
            }
            pool.shutdownNow();
        }
        return all;
    }

    private static List<Candidate> candidatesFor(final Song s, String ck, long deadline, final Cancel cancel) {
        if (cancel != null && cancel.isCancelled()) return new ArrayList<>();
        final String candKey = keyOf(s);
        List<Candidate> cached = CAND_CACHE.get(candKey);
        long[] ts = CAND_TIME.get(candKey);
        if (cached != null && ts != null && System.currentTimeMillis() - ts[0] < CAND_TTL) return cached;

        // 候选搜索与音源匹配共用总超时（默认 5s）：给候选搜索最多 2.2s，四路谁先返回先收谁，避免慢平台拖垮全部
        final long candEnd = Math.min(deadline, System.currentTimeMillis() + 2200L);
        // 第五十六轮：搜索关键词改成归一化歌名（去括号后缀 / feat / 标点，不拼歌手），候选按「歌名 + 时长」打分
        // 第八十五轮：V2 保留括号里的版本关键词（Live/伴奏/DJ 等）作为搜索词，减少搜到同名但版本不对的候选
        String kw = MATCH_V2 ? searchKeyKeepVersion(s.titleText()) : searchKey(s.titleText());
        if (kw.isEmpty()) kw = s.titleText() == null ? "" : s.titleText().trim();
        if (kw.isEmpty()) kw = s.artistText() == null ? "" : s.artistText().trim();
        List<Candidate> all = searchAll(s, kw, candEnd, cancel);
        if (cancel != null && cancel.isCancelled()) return new ArrayList<>();

        // 归一化歌名搜不到像样的结果（无候选或最高分低于阈值）时，用「原始歌名 + 歌手」再补搜一轮兜底
        int top = 0;
        for (Candidate c : all) {
            if (c != null && c.score > top) top = c.score;
        }
        String artist = s.artistText();
        boolean hasArtist = artist != null && !artist.trim().isEmpty() && !"未知歌手".equals(artist.trim());
        int fallbackThreshold = MATCH_V2 ? 55 : 40;
        if ((all.isEmpty() || top < fallbackThreshold) && hasArtist) {
            long now = System.currentTimeMillis();
            long end2 = Math.min(deadline, now + 1200L);
            if (end2 - now > 300L) {
                Log.d("FastMusicSrc", "candidate fallback kw2=" + s.titleText() + " " + artist);
                List<Candidate> more = searchAll(s, s.titleText().trim() + " " + artist.trim(), end2, cancel);
                if (more != null) all.addAll(more);
            }
        }
        if (cancel != null && cancel.isCancelled()) return new ArrayList<>();

        // 按匹配度从高到低排序（同分时长差更小的在前），同一平台最多保留前 3 首，总共最多 12 首交给音源脚本逐个尝试
        final long songDur = s.durationMs;
        Collections.sort(all, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                int c = Integer.compare(b.score, a.score);
                if (c != 0) return c;
                long da = (songDur > 0 && a.durationMs > 0) ? Math.abs(songDur - a.durationMs) : Long.MAX_VALUE;
                long db = (songDur > 0 && b.durationMs > 0) ? Math.abs(songDur - b.durationMs) : Long.MAX_VALUE;
                c = Long.compare(da, db);
                if (c != 0) return c;
                String pa = a.platform == null ? "" : a.platform;
                String pb = b.platform == null ? "" : b.platform;
                return pa.compareTo(pb);
            }
        });
        List<Candidate> list = new ArrayList<>();
        Map<String, Integer> per = new HashMap<>();
        for (Candidate c : all) {
            String p = c.platform == null ? "" : c.platform;
            Integer n = per.get(p);
            if (n != null && n >= 3) continue;
            per.put(p, n == null ? 1 : n + 1);
            list.add(c);
            if (list.size() >= 12) break;
        }
        StringBuilder sb = new StringBuilder();
        for (Candidate c : list) sb.append(c.platform).append(':').append(c.score).append('/').append(c.durationMs).append(' ');
        Log.d("FastMusicSrc", "candidates song=" + s.titleText() + " kw=" + kw + " songDur=" + songDur + " n=" + list.size() + " -> " + sb);
        CAND_CACHE.put(candKey, list);
        CAND_TIME.put(candKey, new long[]{System.currentTimeMillis()});
        return list;
    }

    private static void addTopCandidate(List<Candidate> out, Candidate c) {
        if (c == null) return;
        out.add(c);
        Collections.sort(out, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return Integer.compare(b.score, a.score);
            }
        });
        while (out.size() > 3) out.remove(out.size() - 1);
    }

    private static JSONObject safeJson(String body) {
        try {
            String t = extractJson(body);
            if (t.trim().startsWith("jsonp")) return null;
            if (t.trim().startsWith("callback")) {
                int s = t.indexOf('{');
                int e = t.lastIndexOf('}');
                if (s >= 0 && e > s) t = t.substring(s, e + 1);
            }
            return new JSONObject(t);
        } catch (Throwable e) {
            return null;
        }
    }

    private static void searchQQ(String kw, Song s, List<Candidate> out) {
        try {
            String url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=20&w=" + enc(kw)
                    + "&format=json&cr=1&new_json=1";
            JSONObject j = safeJson(OnlineApi.get(url, 5000, 8000, UA_PC, "https://y.qq.com/"));
            if (j == null) return;
            JSONObject data = j.optJSONObject("data");
            JSONObject songObj = data == null ? null : data.optJSONObject("song");
            JSONArray list = songObj == null ? null : songObj.optJSONArray("list");
            if (list == null) return;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                String mid = o.optString("mid", o.optString("songmid", ""));
                if (mid.isEmpty()) continue;
                String name = o.optString("title", o.optString("name", ""));
                StringBuilder singer = new StringBuilder();
                JSONArray sa = o.optJSONArray("singer");
                if (sa != null) {
                    for (int k = 0; k < sa.length(); k++) {
                        JSONObject a = sa.optJSONObject(k);
                        if (a == null) continue;
                        if (singer.length() > 0) singer.append(" / ");
                        singer.append(a.optString("name", ""));
                    }
                }
                JSONObject album = o.optJSONObject("album");
                String albumName = album == null ? "" : album.optString("name", "");
                String albumId = album == null ? "" : String.valueOf(album.opt("id"));
                int interval = o.optInt("interval", 0);
                long durMs = Math.max(0, interval * 1000L);
                if (isTrial(s.durationMs, durMs)) continue;
                int score = addPlatformBonus(s, "tx", matchScore(name, singer.toString(), albumName, s, durMs));
                JSONObject mi = new JSONObject();
                mi.put("source", "tx");
                mi.put("songmid", mid);
                mi.put("mid", mid);
                mi.put("id", mid);
                mi.put("name", name);
                mi.put("singer", singer.toString());
                mi.put("albumName", albumName);
                mi.put("albumId", albumId);
                mi.put("album", albumName);
                mi.put("interval", interval);
                mi.put("strMediaMid", mid);
                Candidate c = new Candidate();
                c.platform = "tx";
                c.musicInfo = mi;
                c.score = score;
                c.durationMs = durMs;
                c.album = albumName;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static void searchNetease(String kw, Song s, List<Candidate> out) {
        try {
            // 第五十六轮：老接口 /api/search/get/web 频繁返回 {"code":405,"msg":"操作频繁，请稍候再试"}，
            // 一旦拿不到歌曲就换备用接口 /api/cloudsearch/pc 再搜一次（字段：ar/al/dt，dt 为毫秒）
            String url = "https://music.163.com/api/search/get/web?csrf_token=&s=" + enc(kw)
                    + "&type=1&offset=0&total=true&limit=20";
            JSONObject j = safeJson(OnlineApi.get(url, 5000, 8000, UA_PC, "https://music.163.com/"));
            JSONObject result = j == null ? null : j.optJSONObject("result");
            JSONArray songs = result == null ? null : result.optJSONArray("songs");
            boolean cloud = false;
            if (songs == null || songs.length() == 0) {
                String url2 = "https://music.163.com/api/cloudsearch/pc?s=" + enc(kw) + "&type=1&limit=20&offset=0";
                JSONObject j2 = safeJson(OnlineApi.get(url2, 5000, 8000, UA_PC, "https://music.163.com/"));
                JSONObject result2 = j2 == null ? null : j2.optJSONObject("result");
                songs = result2 == null ? null : result2.optJSONArray("songs");
                cloud = true;
            }
            if (songs == null) return;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject o = songs.optJSONObject(i);
                if (o == null) continue;
                String id = String.valueOf(o.opt("id"));
                if (id == null || id.isEmpty() || "null".equals(id)) continue;
                String name = o.optString("name", "");
                StringBuilder ar = new StringBuilder();
                JSONArray artists = o.optJSONArray(cloud ? "ar" : "artists");
                if (artists != null) {
                    for (int k = 0; k < artists.length(); k++) {
                        JSONObject a = artists.optJSONObject(k);
                        if (a == null) continue;
                        if (ar.length() > 0) ar.append(" / ");
                        ar.append(a.optString("name", ""));
                    }
                }
                JSONObject album = o.optJSONObject(cloud ? "al" : "album");
                String albumName = album == null ? "" : album.optString("name", "");
                String albumId = album == null ? "" : String.valueOf(album.opt("id"));
                long durMs = cloud ? Math.max(0, o.optLong("dt", 0)) : Math.max(0, o.optLong("duration", 0));
                if (isTrial(s.durationMs, durMs)) continue;
                int score = addPlatformBonus(s, "wy", matchScore(name, ar.toString(), albumName, s, durMs));
                JSONObject mi = new JSONObject();
                mi.put("source", "wy");
                mi.put("id", id);
                mi.put("songId", id);
                mi.put("name", name);
                mi.put("singer", ar.toString());
                mi.put("albumName", albumName);
                mi.put("albumId", albumId);
                mi.put("album", albumName);
                mi.put("interval", Math.max(0, durMs / 1000L));
                JSONObject meta = new JSONObject();
                meta.put("songId", id);
                meta.put("albumId", albumId);
                meta.put("albumName", albumName);
                mi.put("meta", meta);
                Candidate c = new Candidate();
                c.platform = "wy";
                c.musicInfo = mi;
                c.score = score;
                c.durationMs = durMs;
                c.album = albumName;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static void searchKugou(String kw, Song s, List<Candidate> out) {
        try {
            String url = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=" + enc(kw)
                    + "&page=1&pagesize=20&showtype=1";
            JSONObject j = safeJson(OnlineApi.get(url, 5000, 8000, UA_MOBILE, "https://m.kugou.com/"));
            if (j == null) return;
            JSONObject data = j.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("info");
            if (list == null) return;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                String hash = o.optString("hash", "");
                if (hash.isEmpty()) continue;
                String filename = o.optString("filename", "");
                String name = o.optString("songname", "");
                String singer = o.optString("singername", "");
                if (name.isEmpty() && filename.contains(" - ")) {
                    int idx = filename.indexOf(" - ");
                    singer = filename.substring(0, idx);
                    name = filename.substring(idx + 3);
                }
                long durMs = Math.max(0, o.optLong("duration", 0));
                if (isTrial(s.durationMs, durMs)) continue;
                String albumName = o.optString("album_name", "");
                int score = addPlatformBonus(s, "kg", matchScore(name, singer, albumName, s, durMs));
                JSONObject mi = new JSONObject();
                mi.put("source", "kg");
                mi.put("hash", hash);
                mi.put("name", name);
                mi.put("singer", singer);
                mi.put("albumName", albumName);
                mi.put("albumId", o.optString("album_id", ""));
                mi.put("audio_id", o.optString("audio_id", ""));
                mi.put("duration", o.optInt("duration", 0));
                Candidate c = new Candidate();
                c.platform = "kg";
                c.musicInfo = mi;
                c.score = score;
                c.durationMs = durMs;
                c.album = albumName;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static void searchKuwo(String kw, Song s, List<Candidate> out) {
        try {
            String url = "https://search.kuwo.cn/r.s?all=" + enc(kw)
                    + "&ft=music&itemset=web_2013&client=kt&pn=0&rn=20&rformat=json&encoding=utf8";
            String body = OnlineApi.get(url, 5000, 8000, UA_PC, "https://www.kuwo.cn/");
            if (body == null) return;
            // 第五十六轮：酷我返回的是单引号伪 JSON，而且每条歌曲里还嵌着 payInfo/mvpayinfo 等子对象，
            // 老的 `\{[^{}]*MUSICRID[^{}]*\}` 正则遇到嵌套花括号整条匹配不上（酷我候选一直是空的）；
            // 改成按引号/括号配对切出 abslist 里每个顶层歌曲对象，再逐字段取。
            List<String> items = splitTopObjects(body);
            for (String item : items) {
                String mr = firstField(item, "MUSICRID");
                if (mr == null) continue;
                int us = mr.indexOf("MUSIC_");
                String rid = us >= 0 ? mr.substring(us + 6) : mr;
                rid = rid.replaceAll("[^0-9]", "");
                if (rid.isEmpty()) continue;
                String name = firstField(item, "SONGNAME");
                String artist = firstField(item, "ARTIST");
                if (name == null) name = "";
                if (artist == null) artist = "";
                // 酷我 DURATION 单位是秒
                long durMs = firstLongField(item, "DURATION") * 1000L;
                if (isTrial(s.durationMs, durMs)) continue;
                String albumName = firstField(item, "ALBUM");
                if (albumName == null) albumName = "";
                int score = addPlatformBonus(s, "kw", matchScore(name, artist, albumName, s, durMs) + (name.isEmpty() ? -2 : 0));
                JSONObject mi = new JSONObject();
                mi.put("source", "kw");
                mi.put("rid", rid);
                mi.put("musicrid", "MUSIC_" + rid);
                mi.put("id", rid);
                mi.put("name", name);
                mi.put("singer", artist);
                mi.put("albumName", albumName);
                Candidate c = new Candidate();
                c.platform = "kw";
                c.musicInfo = mi;
                c.score = score;
                c.durationMs = durMs;
                c.album = albumName;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    /** 第五十六轮：读取伪 JSON 里的数字字段（单引号或双引号包裹均可），缺失返回 0。 */
    private static long firstLongField(String item, String key) {
        try {
            String v = firstField(item, key);
            if (v == null || v.isEmpty()) return 0L;
            return Long.parseLong(v.trim());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static String firstField(String item, String key) {
        // 第五十六轮：加左边界，避免 ARTIST 误命中 AARTIST、id 误命中 albumid 之类的前缀相同字段
        Matcher m = Pattern.compile("(?<![A-Za-z0-9_])['\"]?" + key + "['\"]?\\s*[:=]\\s*'([^']*)'").matcher(item);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(?<![A-Za-z0-9_])['\"]?" + key + "['\"]?\\s*[:=]\\s*\"([^\"]*)\"").matcher(item);
        if (m.find()) return m.group(1);
        return null;
    }

    /** 第五十六轮：从酷我伪 JSON 里按引号与花括号配对，切出 abslist 数组中的每个顶层歌曲对象（对象内部可含嵌套子对象）。 */
    private static List<String> splitTopObjects(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        int i = body.indexOf("abslist");
        if (i < 0) return out;
        int n = body.length();
        int p = body.indexOf('[', i);
        if (p < 0) return out;
        int depth = 0;
        int start = -1;
        boolean inQ = false;
        char q = 0;
        for (p = p + 1; p < n; p++) {
            char ch = body.charAt(p);
            if (inQ) {
                if (ch == '\\') {
                    p++;
                    continue;
                }
                if (ch == q) inQ = false;
                continue;
            }
            if (ch == '\'' || ch == '"') {
                inQ = true;
                q = ch;
                continue;
            }
            if (ch == '{') {
                if (depth == 0) start = p;
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth <= 0) {
                    if (start >= 0) out.add(body.substring(start, p + 1));
                    start = -1;
                    depth = 0;
                }
            } else if (ch == ']' && depth == 0) {
                break;
            }
        }
        return out;
    }

    // ==================== 原生内置兜底 ====================

    private static String resolveItunes(Song s) {
        try {
            String term = s.titleText() + " " + s.artistText();
            String url = "https://itunes.apple.com/search?term=" + enc(term)
                    + "&media=music&entity=song&limit=5";
            JSONObject j = new JSONObject(OnlineApi.get(url, 5000, 8000));
            JSONArray arr = j.optJSONArray("results");
            if (arr == null) return null;
            String best = null;
            int bestScore = -1;
            String title = s.titleText().toLowerCase(Locale.ROOT);
            String artist = s.artistText().toLowerCase(Locale.ROOT);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String pv = o.optString("previewUrl", "");
                if (pv == null || !pv.startsWith("http")) continue;
                String tn = o.optString("trackName", "").toLowerCase(Locale.ROOT);
                String an = o.optString("artistName", "").toLowerCase(Locale.ROOT);
                int score = 0;
                if (tn.equals(title)) score += 4;
                else if (tn.contains(title) || title.contains(tn)) score += 2;
                if (!artist.isEmpty() && (an.contains(artist) || artist.contains(an))) score += 4;
                if (score > bestScore) {
                    bestScore = score;
                    best = pv;
                }
            }
            return best;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 归一化歌名/歌手：去括号补充说明（Live/伴奏/DJ版 等）、大小写、空白与标点，只保留中英文数字。 */
    private static String normKey(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT)
                .replace('（', '(').replace('）', ')')
                .replace('【', '[').replace('】', ']')
                .replace('《', ' ').replace('》', ' ');
        t = t.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}", " ");
        t = t.replaceAll("\\b(?:feat|ft|featuring)\\b.*$", " ");
        return t.replaceAll("[^0-9a-z\\u4e00-\\u9fa5]", "");
    }

    private static int commonChars(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0;
        boolean[] used = new boolean[b.length()];
        int common = 0;
        for (int i = 0; i < a.length(); i++) {
            char c = a.charAt(i);
            for (int j = 0; j < b.length(); j++) {
                if (!used[j] && b.charAt(j) == c) {
                    used[j] = true;
                    common++;
                    break;
                }
            }
        }
        return common;
    }

    /** 匹配度 0~100（第五十六轮旧版，v0.0.61 原样保留，回滚时由 MATCH_V2=false 直接启用）。
     *  - 歌名：归一化后完全相同 50，互相包含 35，字符重合 ≥50% 按比例最多 30；
     *  - 时长：与歌曲时长（Song.durationMs）差 ≤2s 得 40，≤5s 得 20，任一方时长未知则不计分；
     *  - 歌手：归一化后完全相同 10，互相包含 8（“未知歌手”不计）。
     */
    private static int matchScore(String name, String artist, Song s) {
        return matchScore(name, artist, s, 0L);
    }

    /** 兼容旧调用（4 参数）：传入空专辑名。 */
    static int matchScore(String name, String artist, Song s, long candDurMs) {
        return matchScore(name, artist, "", s, candDurMs);
    }

    /** 第八十五轮：5 参数入口，按开关选择 V2 新算法或 v0.0.61 旧算法。 */
    static int matchScore(String name, String artist, String album, Song s, long candDurMs) {
        if (!MATCH_V2) return matchScoreLegacy(name, artist, s, candDurMs);
        return matchScoreV2(name, artist, album, s, candDurMs);
    }

    /** v0.0.61 旧匹配打分：歌名 50 + 时长 40 + 歌手 10，原样冻结用于回滚。 */
    private static int matchScoreLegacy(String name, String artist, Song s, long candDurMs) {
        String t = normKey(s.titleText());
        String n = normKey(name);
        String a = normKey(s.artistText());
        String ar = normKey(artist);
        if ("未知歌手".equals(a) || "unknown".equals(a)) a = "";
        int score = 0;
        if (!t.isEmpty() && !n.isEmpty()) {
            if (n.equals(t)) {
                score += 50;
            } else if (n.contains(t) || t.contains(n)) {
                score += 35;
            } else {
                int common = commonChars(n, t);
                double ratio = common / (double) Math.max(t.length(), n.length());
                if (ratio >= 0.5) score += (int) Math.round(30 * ratio);
            }
        }
        long songDur = s.durationMs;
        if (songDur > 0 && candDurMs > 0) {
            long diff = Math.abs(songDur - candDurMs);
            if (diff <= 2000L) score += 40;
            else if (diff <= 5000L) score += 20;
        }
        if (!a.isEmpty() && !ar.isEmpty()) {
            if (ar.equals(a)) {
                score += 10;
            } else if (ar.contains(a) || a.contains(ar)) {
                score += 8;
            }
        }
        return Math.min(100, Math.max(0, score));
    }

    /**
     * 第八十五轮 V2 匹配打分（满分 100）：
     *  - 歌名最高 50：归一化完全相同 50；包含关系按覆盖度 38~48；其它按最长公共子序列相似度折算；
     *    额外按版本标签（Live/伴奏/DJ/Remix/纯音乐/加速版/翻唱/吉他版/片段）纠偏：版本不一致扣 10 分，目标要版本但候选没有再扣 4 分；
     *  - 歌手最高 20：相同 20，互相包含 16，多歌手有一人重合 12，相似度 ≥0.65 给 10；双方都有歌手但毫无交集扣 4；
     *  - 专辑最高 10：相同 10，包含 6，相似度 ≥0.6 按比例最多 8；
     *  - 时长最高 20：差 ≤1.5s 给 20，≤3s 给 14，≤6s 给 7，≤15s 给 2，差 >15s 扣 6；
     *  - 同平台加权：歌曲来源平台与候选平台一致 +5（跨平台翻唱/同名歌多时优先原平台）。
     */
    private static int matchScoreV2(String name, String artist, String album, Song s, long candDurMs) {
        String rawTitle = s.titleText();
        String rawCandTitle = name == null ? "" : name;
        String t = normKey(rawTitle);
        String n = normKey(rawCandTitle);
        int score = 0;
        if (!t.isEmpty() && !n.isEmpty()) {
            int titleScore = 0;
            if (n.equals(t)) {
                titleScore = 50;
            } else if (n.contains(t) || t.contains(n)) {
                double cover = Math.min(n.length(), t.length()) / (double) Math.max(n.length(), t.length());
                titleScore = (int) Math.round(38 + 10 * cover);
            } else {
                double sim = lcsRatio(n, t);
                if (sim >= 0.60) titleScore = (int) Math.round(50 * sim);
                else if (sim >= 0.40) titleScore = (int) Math.round(30 * sim);
            }
            int vt = versionMask(rawTitle);
            int vn = versionMask(rawCandTitle);
            if (vt != 0 || vn != 0) {
                if ((vt & vn) == 0) titleScore -= 10;
                if (vt != 0 && vn == 0) titleScore -= 4;
            }
            score += Math.max(0, Math.min(50, titleScore));
        }
        long songDur = s.durationMs;
        if (songDur > 0 && candDurMs > 0) {
            long diff = Math.abs(songDur - candDurMs);
            if (diff <= 1500L) score += 20;
            else if (diff <= 3000L) score += 14;
            else if (diff <= 6000L) score += 7;
            else if (diff <= 15000L) score += 2;
            else score -= 6;
        }
        String rawSongArtist = s.artistText();
        String rawCandArtist = artist == null ? "" : artist;
        String a = normKey(rawSongArtist);
        String ar = normKey(rawCandArtist);
        if ("未知歌手".equals(a) || "unknown".equals(a)) a = "";
        if ("未知歌手".equals(ar) || "unknown".equals(ar)) ar = "";
        if (!a.isEmpty() && !ar.isEmpty()) {
            if (ar.equals(a)) score += 20;
            else if (ar.contains(a) || a.contains(ar)) score += 16;
            else if (artistTokenOverlap(rawSongArtist, rawCandArtist)) score += 12;
            else {
                double sim = lcsRatio(a, ar);
                if (sim >= 0.65) score += 10;
                else score -= 4;
            }
        }
        String al = normKey(s.albumText());
        String alr = normKey(album);
        if ("未知专辑".equals(al) || "unknown".equals(al)) al = "";
        if ("未知专辑".equals(alr) || "unknown".equals(alr)) alr = "";
        if (!al.isEmpty() && !alr.isEmpty()) {
            if (alr.equals(al)) score += 10;
            else if (alr.contains(al) || al.contains(alr)) score += 6;
            else {
                double sim = lcsRatio(al, alr);
                if (sim >= 0.60) score += (int) Math.round(8 * sim);
            }
        }
        return Math.min(100, Math.max(0, score));
    }

    /** V2 同平台加权（+5）：歌曲来源平台与候选平台一致时调用。 */
    private static int addPlatformBonus(Song s, String candidatePlatform, int score) {
        if (!MATCH_V2 || s == null || candidatePlatform == null || candidatePlatform.isEmpty()) return score;
        String p = s.onlinePlatform == null ? "" : s.onlinePlatform.trim().toLowerCase(Locale.ROOT);
        if (!p.isEmpty() && p.equalsIgnoreCase(candidatePlatform)) return Math.min(100, score + 5);
        return score;
    }

    /** 最长公共子序列相似度（0~1），比只算字符重合更能区分顺序不同的歌名。 */
    private static double lcsRatio(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0D;
        int n = a.length(), m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int i = 1; i <= n; i++) {
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                if (ca == b.charAt(j - 1)) cur[j] = prev[j - 1] + 1;
                else cur[j] = Math.max(prev[j], cur[j - 1]);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[m] / (double) Math.max(n, m);
    }

    /** 版本标签位掩码：Live/现场、伴奏、DJ/Remix、纯音乐、加速/降速、翻唱、吉他/不插电、片段/铃声。 */
    private static int versionMask(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String t = raw.toLowerCase(Locale.ROOT);
        int mask = 0;
        if (t.contains("live") || t.contains("现场") || t.contains("演唱会") || t.contains("concert")) mask |= 1;
        if (t.contains("伴奏") || t.contains("instrumental") || t.contains("inst") || t.contains("消音") || t.contains("karaoke")) mask |= 2;
        if (t.contains("remix") || t.contains("dj") || t.contains("混音") || t.contains("舞曲") || t.contains("电音")) mask |= 4;
        if (t.contains("纯音乐") || t.contains("钢琴版") || t.contains("piano")) mask |= 8;
        if (t.contains("加速") || t.contains("降速") || t.contains("speed") || t.contains("sped") || t.contains("nightcore")) mask |= 16;
        if (t.contains("翻唱") || t.contains("cover")) mask |= 32;
        if (t.contains("不插电") || t.contains("acoustic") || t.contains("吉他")) mask |= 64;
        if (t.contains("片段") || t.contains("铃声") || t.contains("剪辑")) mask |= 128;
        return mask;
    }

    /** 多歌手（如「周杰伦 / 费玉清」）是否有任意一位同名歌手重合。 */
    private static boolean artistTokenOverlap(String a, String b) {
        if (a == null || b == null) return false;
        String[] aa = a.toLowerCase(Locale.ROOT).split("\\s*(?:/|&|,|，|、|;|；|\\+)\\s*");
        String[] bb = b.toLowerCase(Locale.ROOT).split("\\s*(?:/|&|,|，|、|;|；|\\+)\\s*");
        for (String x : aa) {
            String nx = normKey(x);
            if (nx.isEmpty() || nx.length() < 2) continue;
            for (String y : bb) {
                String ny = normKey(y);
                if (ny.isEmpty() || ny.length() < 2) continue;
                if (nx.equals(ny) || nx.contains(ny) || ny.contains(nx)) return true;
            }
        }
        return false;
    }

    /** 第五十六轮：候选是试听片段（约 30~60 秒）且远短于原曲时排除，避免匹配成试听。 */
    private static boolean isTrial(long songDur, long candDur) {
        if (candDur <= 0) return false;
        if (songDur > 0) return candDur <= 60000L && songDur >= 150000L;
        return candDur <= 30000L;
    }

    /**
     * 第五十六轮：在线搜索关键词 —— 归一化歌名：去掉括号补充说明（Live/伴奏/DJ 版）、feat 之后、标点，
     * 保留英文词间空格并转小写，不拼歌手。
     */
    static String searchKey(String title) {
        if (title == null) return "";
        String t = title.toLowerCase(Locale.ROOT)
                .replace('（', '(').replace('）', ')')
                .replace('【', '[').replace('】', ']')
                .replace('《', ' ').replace('》', ' ');
        t = t.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}", " ");
        t = t.replaceAll("\\b(?:feat|ft|featuring)\\b.*$", " ");
        t = t.replaceAll("[\\p{Punct}，。、；：！？·—…“”‘’~～「」『』]", " ");
        t = t.replaceAll("\\s+", " ").trim();
        return t;
    }

    /**
     * 第八十五轮 V2 搜索关键词：与 searchKey 类似清理标点，但保留括号里的版本关键词
     * （例如「晴天 (Live)」→「晴天 live」），避免把 Live/伴奏/DJ 版当成普通版搜索。
     */
    static String searchKeyKeepVersion(String title) {
        if (title == null) return "";
        String t = title.toLowerCase(Locale.ROOT)
                .replace('（', ' ').replace('）', ' ')
                .replace('【', ' ').replace('】', ' ')
                .replace('《', ' ').replace('》', ' ')
                .replace('(', ' ').replace(')', ' ')
                .replace('[', ' ').replace(']', ' ')
                .replace('{', ' ').replace('}', ' ');
        t = t.replaceAll("\\b(?:feat|ft|featuring)\\b.*$", " ");
        t = t.replaceAll("[\\p{Punct}，。、；：！？·—…“”‘’~～「」『』]", " ");
        t = t.replaceAll("\\s+", " ").trim();
        return t;
    }

    private static final String PROBE_UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    /**
     * 第五十九轮：过滤明显坏掉的直链——如长青 SVIP 音源候选缺失时拼出的
     * `.../kw.php?type=mp3&id=undefined&level=standard`，直接判失败，不再占着探测超时。
     */
    static boolean isUsableUrl(String u) {
        if (u == null || !u.startsWith("http")) return false;
        String l = u.toLowerCase(Locale.ROOT);
        if (l.contains("=undefined") || l.contains("=null") || l.contains("/undefined") || l.contains("id=undefined")) return false;
        return true;
    }

    /**
     * 第五十六轮：直链可用性探测。用与本地缓存代理（CacheProxy）一致的 UA、不带 Referer、Range 取前 1KB：
     * 只有返回 200/206 且内容不是 HTML/JSON/XML 错误页才算真的能播；403/404/502、超时、空内容一律判不可播。
     * 第五十九轮：超时 2.5s 缩短到连接 1.2s / 读取 1.5s，坏音源（如海棠/长青）不会再拖住整轮。
     */
    private static boolean probePlayable(String url) {
        return probePlayable(url, 0L);
    }

    /** 从响应头取音频总字节数：206 取 Content-Range 的 total，200 取 Content-Length，取不到返回 -1。 */
    private static long probeTotalBytes(HttpURLConnection conn, int code) {
        try {
            if (code == 206) {
                String cr = conn.getHeaderField("Content-Range");
                if (cr != null) {
                    int sl = cr.lastIndexOf('/');
                    if (sl >= 0) {
                        String t = cr.substring(sl + 1).trim();
                        if (!t.isEmpty() && !"*".equals(t)) return Long.parseLong(t);
                    }
                }
                return -1;
            }
            String cl = conn.getHeaderField("Content-Length");
            if (cl != null && !cl.trim().isEmpty()) return Long.parseLong(cl.trim());
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /**
     * 第六十轮：识别「试听片段」直链（如 helloworld 的酷我 nmobi 接口对所有歌都返回同一段 5 秒 mp3，约 85KB）。
     * 用响应头里的总字节数按歌曲时长反推实际码率：整首歌最低也有 32kbps（4000 字节/秒），
     * 推算码率低于它或体积不足 50KB（且已知歌曲 ≥30 秒）就判为试听片段/残片，直接淘汰换下一个音源。
     */
    private static boolean probeLooksLikeTrial(long totalBytes, long songDurMs) {
        if (totalBytes <= 0) return false;
        // 1) 体积绝对下限：整首歌不会小于 120KB（128kbps 约 7.6 秒、48kbps 约 20 秒）；5 秒试听片段约 85KB
        // 2) 榜单/歌单里的歌曲时长经常不可信（韩语榜大量显示 6:20、甚至 1 秒），所以按时长反推码率只在
        //    离谱地低（<1500 字节/秒，比任何正常音频码率都低）时才判为片段，避免把 48k 的完整 AAC 误杀
        if (songDurMs >= 30000L && songDurMs <= 600000L) {
            double bytesPerSec = totalBytes * 1000.0 / songDurMs;
            if (bytesPerSec < 1500.0) return true;
        }
        return totalBytes < 120000L;
    }

    static boolean probePlayable(String url, long songDurMs) {
        if (!isUsableUrl(url)) {
            if (url != null) Log.d("FastMusicSrc", "probe bad url=" + url);
            return false;
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(1200);
            conn.setReadTimeout(1500);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", PROBE_UA);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Range", "bytes=0-1023");
            int code = conn.getResponseCode();
            if (code != 200 && code != 206) {
                Log.d("FastMusicSrc", "probe code=" + code + " url=" + url);
                return false;
            }
            String ct = conn.getContentType();
            if (ct != null) {
                String lc = ct.toLowerCase(Locale.ROOT);
                if (lc.contains("text/html") || lc.contains("application/json") || lc.contains("application/xml")) {
                    Log.d("FastMusicSrc", "probe ct=" + ct + " url=" + url);
                    return false;
                }
            }
            long total = probeTotalBytes(conn, code);
            if (probeLooksLikeTrial(total, songDurMs)) {
                Log.d("FastMusicSrc", "probe trial size=" + total + " songDur=" + songDurMs + " url=" + url);
                return false;
            }
            InputStream in = conn.getInputStream();
            byte[] buf = new byte[512];
            int n = 0;
            try {
                while (n < buf.length) {
                    int r = in.read(buf, n, buf.length - n);
                    if (r <= 0) break;
                    n += r;
                }
            } catch (Throwable ignored) {
            } finally {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
            if (n <= 0) {
                Log.d("FastMusicSrc", "probe empty url=" + url);
                return false;
            }
            int i = 0;
            while (i < n && (buf[i] == '\r' || buf[i] == '\n' || buf[i] == ' ' || buf[i] == '\t')) i++;
            if (i < n && (buf[i] == '{' || buf[i] == '<' || buf[i] == '[')) {
                Log.d("FastMusicSrc", "probe body-sniff fail url=" + url);
                return false;
            }
            return true;
        } catch (Throwable e) {
            Log.d("FastMusicSrc", "probe error " + e + " url=" + url);
            return false;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String resolveNetease(Song s) {
        try {
            String kw = s.titleText() + " " + s.artistText();
            String url = "https://music.163.com/api/search/get/web?csrf_token=&s=" + enc(kw)
                    + "&type=1&offset=0&total=true&limit=6";
            String body = OnlineApi.get(url, 5000, 8000, UA_PC, "https://music.163.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject result = j.optJSONObject("result");
            JSONArray songs = result == null ? null : result.optJSONArray("songs");
            if (songs == null) return null;
            String bestId = null;
            int bestScore = -1;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject o = songs.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "");
                StringBuilder ar = new StringBuilder();
                JSONArray artists = o.optJSONArray("artists");
                if (artists != null) {
                    for (int k = 0; k < artists.length(); k++) {
                        JSONObject a = artists.optJSONObject(k);
                        if (a == null) continue;
                        if (ar.length() > 0) ar.append(" / ");
                        ar.append(a.optString("name", ""));
                    }
                }
                int score = matchScore(name, ar.toString(), s);
                String id = o.optString("id", "");
                if (!id.isEmpty() && score > bestScore) {
                    bestScore = score;
                    bestId = id;
                }
            }
            if (bestId == null) return null;
            String outer = "https://music.163.com/song/media/outer/url?id=" + enc(bestId) + ".mp3";
            String finalUrl = resolveFinalUrl(outer, UA_PC, "https://music.163.com/");
            if (finalUrl == null) return null;
            if (finalUrl.contains("music.163.com/song/media/outer")) return null;
            return finalUrl;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String resolveKuwo(Song s) {
        try {
            String kw = s.titleText() + " " + s.artistText();
            String url = "https://search.kuwo.cn/r.s?all=" + enc(kw)
                    + "&ft=music&itemset=web_2013&client=kt&pn=0&rn=6&rformat=json&encoding=utf8";
            String body = OnlineApi.get(url, 5000, 9000, UA_PC, "https://www.kuwo.cn/");
            if (body == null) return null;
            String bestRid = null;
            int bestScore = -1;
            Matcher bm = Pattern.compile("\\{[^{}]*MUSICRID[^{}]*\\}").matcher(body);
            while (bm.find()) {
                String item = bm.group();
                Matcher mr = Pattern.compile("MUSICRID\\s*[:=]\\s*'?MUSIC_(\\d+)").matcher(item);
                if (!mr.find()) continue;
                String rid = mr.group(1);
                String name = firstField(item, "SONGNAME");
                String artist = firstField(item, "ARTIST");
                int score = matchScore(name, artist, s);
                if (score > bestScore) {
                    bestScore = score;
                    bestRid = rid;
                }
            }
            if (bestRid == null) return null;
            String anti = "https://antiserver.kuwo.cn/anti.s?type=convert_url&format=mp3&response=url&rid=MUSIC_" + enc(bestRid);
            String out = OnlineApi.get(anti, 5000, 8000, UA_PC, "https://www.kuwo.cn/").trim();
            if (out.startsWith("http://")) out = "https://" + out.substring(7);
            if (!out.startsWith("http")) return null;
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    // ==================== 自定义模板音源 ====================

    private static String resolveCustom(Custom c, Song s) {
        if (c == null || c.url == null) return null;
        String template = c.url.trim();
        String title = s.titleText();
        String artist = s.artistText();
        String keyword = title + " " + artist;
        String url = template;
        boolean hasPlaceholder = url.contains("{keyword}") || url.contains("{title}") || url.contains("{artist}");
        url = url.replace("{keyword}", enc(keyword))
                .replace("{title}", enc(title))
                .replace("{artist}", enc(artist));
        if (!hasPlaceholder) {
            url = url + (url.contains("?") ? "&" : "?") + "keyword=" + enc(keyword);
        }
        try {
            String body = OnlineApi.get(url, 6000, 9000, UA_PC, null);
            if (body == null) return null;
            String t = body.trim();
            if (t.startsWith("http://") || t.startsWith("https://")) {
                int nl = t.indexOf('\n');
                if (nl > 0) t = t.substring(0, nl).trim();
                return t;
            }
            if (t.startsWith("{") || t.startsWith("[")) {
                try {
                    Object parsed = new JSONTokener(t).nextValue();
                    String found = findUrlInJson(parsed);
                    if (found != null) return normalizeHttp(found);
                } catch (Throwable ignored) {
                }
            }
            Matcher m = Pattern.compile("https?://[^\\s\"'<>\\\\]+\\.(?:mp3|m4a|flac|wav|aac|ogg|ape)(?:\\?[^\\s\"'<>\\\\]*)?", Pattern.CASE_INSENSITIVE).matcher(body);
            if (m.find()) return normalizeHttp(m.group());
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String findUrlInJson(Object node) {
        if (node == null) return null;
        if (node instanceof String) return null;
        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String u = findUrlInJson(a.opt(i));
                if (u != null) return u;
            }
            return null;
        }
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            String[] keys = {"url", "play_url", "playUrl", "previewUrl", "src", "mp3", "musicUrl", "audio", "songUrl"};
            for (String k : keys) {
                Object v = o.opt(k);
                if (v instanceof String && ((String) v).startsWith("http")) return (String) v;
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                String u = findUrlInJson(o.opt(k));
                if (u != null) return u;
            }
        }
        return null;
    }

    private static String normalizeHttp(String u) {
        if (u == null) return null;
        String s = u.trim();
        if (s.startsWith("http://")) s = "https://" + s.substring(7);
        return s.startsWith("http") ? s : null;
    }

    // ==================== 工具 ====================

    private static String extractJson(String body) {
        if (body == null) return "";
        int s = body.indexOf('{');
        int e = body.lastIndexOf('}');
        return (s >= 0 && e > s) ? body.substring(s, e + 1) : body;
    }

    private static String resolveFinalUrl(String urlStr, String ua, String referer) {
        String[] methods = {"HEAD", "GET"};
        for (String method : methods) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(7000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestMethod(method);
                conn.setRequestProperty("User-Agent", ua);
                if (referer != null) conn.setRequestProperty("Referer", referer);
                if ("GET".equals(method)) conn.setRequestProperty("Range", "bytes=0-512");
                int code = conn.getResponseCode();
                String finalUrl = conn.getURL().toString();
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
                conn = null;
                if ((code == 200 || code == 206) && finalUrl != null && finalUrl.startsWith("http")) {
                    return normalizeHttp(finalUrl);
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}