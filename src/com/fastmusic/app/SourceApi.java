package com.fastmusic.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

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
    }

    /** 匹配过程回调：供播放条 / 播放页实时展示「正在匹配 · 音源数 · 延迟 · 相似度 · 匹配成功」。 */
    interface MatchListener {
        void onProgress(String text);
    }

    private static void emit(MatchListener l, String text) {
        if (l == null || text == null) return;
        try {
            l.onProgress(text);
        } catch (Throwable ignored) {
        }
    }

    static final class Candidate {
        String platform;
        JSONObject musicInfo;
        int score;
    }

    private static final class CacheItem {
        String url;
        long time;
    }

    private static final Map<String, CacheItem> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, List<Candidate>> CAND_CACHE = new ConcurrentHashMap<>();
    private static final long CACHE_TTL = 8 * 60 * 1000L;
    private static final long CAND_TTL = 30 * 60 * 1000L;
    private static final Map<String, long[]> CAND_TIME = new ConcurrentHashMap<>();
    /** 负缓存：短时间无结果的歌曲直接返回，避免来回切歌反复卡 3 秒（TTL 120 秒）。 */
    private static final Map<String, Long> NEG_CACHE = new ConcurrentHashMap<>();
    private static final long NEG_TTL = 120 * 1000L;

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
        int n = LxSourceStore.selected(prefs).size();
        for (Custom c : loadCustom(prefs)) if (isEnabled(prefs, "custom:" + c.url)) n++;
        return n;
    }

    /** 启动时后台预热所有已选音源的 WebView / 脚本，避免第一首歌冷启动超过 3s 被误判为无音源。 */
    static void warmup(final Context ctx, final Prefs prefs) {
        if (ctx == null || prefs == null) return;
        final Context app = ctx.getApplicationContext();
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

    /** 优先播放音质顺序：自动/兜底从低到高 128k → 320k → flac → flac24bit；指定档位优先，其次自动。 */
    static String[] qualityOrder(int pref) {
        switch (pref) {
            case 1:
                return new String[]{"128k", "320k", "flac", "flac24bit"};
            case 2:
                return new String[]{"320k", "128k", "flac", "flac24bit"};
            case 3:
                return new String[]{"flac", "128k", "320k", "flac24bit"};
            case 4:
                return new String[]{"flac24bit", "128k", "320k", "flac"};
            default:
                return new String[]{"128k", "320k", "flac", "flac24bit"};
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
            String ck = base + (prefs == null ? "" : "#q" + prefs.audioQuality());
            CacheItem ci = CACHE.get(ck);
            if (ci != null && now - ci.time < CACHE_TTL
                    && ci.url != null && ci.url.startsWith("http")) {
                return ci.url;
            }
            String prefix = base + "#";
            String best = null;
            long bestTime = 0;
            for (Map.Entry<String, CacheItem> e : CACHE.entrySet()) {
                if (e.getKey() == null || !e.getKey().startsWith(prefix)) continue;
                CacheItem it = e.getValue();
                if (it == null || it.url == null || !it.url.startsWith("http")) continue;
                if (now - it.time >= CACHE_TTL) continue;
                if (it.time > bestTime) {
                    bestTime = it.time;
                    best = it.url;
                }
            }
            return best;
        } catch (Throwable ignored) {
            return null;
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
        final int timeoutSec = prefs == null ? 3 : prefs.sourceTimeoutSec();
        final long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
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
            // 1) 候选元数据四路并行，每个入口取匹配度最高的前 3 首
            final List<Candidate> candidates = candidatesFor(s, ck, deadline, cancel);
            if (cancel != null && cancel.isCancelled()) return null;
            final List<Callable<Hit>> tasks = new ArrayList<>();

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
                                for (int qi = 0; qi < qualityOrder.length; qi++) {
                                    res = LxJsEngine.resolveHit(ctx, src.key, src.url, src.accel, candidates, qualityOrder[qi]);
                                    if (res != null && res.url != null && res.url.startsWith("http")) {
                                        qUsed = qualityOrder[qi];
                                        break;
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
                                for (int qi = 0; qi < qualityOrder.length; qi++) {
                                    res = LxJsEngine.resolveHit(ctx, "custom_" + Integer.toHexString(c.url.hashCode()), c.url, null, candidates, qualityOrder[qi]);
                                    if (res != null && res.url != null && res.url.startsWith("http")) {
                                        qUsed = qualityOrder[qi];
                                        break;
                                    }
                                }
                            } else {
                                String u = resolveCustom(c, s);
                                if (u != null && u.startsWith("http")) {
                                    res = new LxJsEngine.Resolved();
                                    res.url = u;
                                    res.candidateIndex = -1;
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        if (res == null || res.url == null || !res.url.startsWith("http")) return null;
                        int idx = res.candidateIndex;
                        Candidate used = (idx >= 0 && idx < candidates.size()) ? candidates.get(idx) : null;
                        Hit h = new Hit();
                        h.url = res.url;
                        h.source = c.name;
                        h.platform = used == null ? "custom" : used.platform;
                        h.quality = qUsed;
                        h.score = used == null ? 60 : used.score;
                        h.costMs = System.currentTimeMillis() - t0;
                        Log.d("FastMusicSrc", "custom " + c.name + " hit cost=" + h.costMs + " score=" + h.score
                                + " q=" + qUsed + " url=" + h.url);
                        return h;
                    }
                });
            }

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
                    // 分片等待，最多 100ms 检查一次取消令牌，保证点击暂停/播放能立即中断匹配
                    while (remain > 0) {
                        if (cancel != null && cancel.isCancelled()) break;
                        Future<Hit> fx = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                        if (fx != null) {
                            try {
                                h = fx.get();
                            } catch (Throwable ignored) {
                            }
                            break;
                        }
                        remain = deadline - System.currentTimeMillis();
                    }
                    if (cancel != null && cancel.isCancelled()) break;
                    if (h == null) break;
                    done++;
                    if (h.url != null && h.url.startsWith("http")) {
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
                    // 满分匹配（歌名 + 歌手完全一致）立即采用；
                    // 90 分以上高置信度结果再等一小会儿，若没有更高分/更快的就直接用，避免每次死等满 3 秒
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
                cacheResult(ck, best.url);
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

    private static void cacheResult(String ck, String url) {
        CacheItem item = new CacheItem();
        item.url = url;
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

    private static List<Candidate> candidatesFor(final Song s, String ck, long deadline, final Cancel cancel) {
        if (cancel != null && cancel.isCancelled()) return new ArrayList<>();
        final String candKey = keyOf(s);
        List<Candidate> cached = CAND_CACHE.get(candKey);
        long[] ts = CAND_TIME.get(candKey);
        if (cached != null && ts != null && System.currentTimeMillis() - ts[0] < CAND_TTL) return cached;

        // 候选搜索与音源匹配共用总超时：给候选搜索最多 1.8s，四路谁先返回先收谁，避免慢平台拖垮全部
        final long candEnd = Math.min(deadline, System.currentTimeMillis() + 1800L);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CompletionService<List<Candidate>> cs = new ExecutorCompletionService<>(pool);
        List<Future<List<Candidate>>> futuresCand = new ArrayList<>();
        final String[] platforms = new String[]{"tx", "wy", "kg", "kw"};
        for (final String p : platforms) {
            futuresCand.add(cs.submit(new Callable<List<Candidate>>() {
                @Override
                public List<Candidate> call() {
                    List<Candidate> out = new ArrayList<>();
                    try {
                        if ("tx".equals(p)) searchQQ(s, out);
                        else if ("wy".equals(p)) searchNetease(s, out);
                        else if ("kg".equals(p)) searchKugou(s, out);
                        else searchKuwo(s, out);
                    } catch (Throwable ignored) {
                    }
                    return out;
                }
            }));
        }
        List<Candidate> all = new ArrayList<>();
        int done = 0;
        try {
            while (done < 4) {
                long remain = candEnd - System.currentTimeMillis();
                if (remain <= 0) break;
                if (cancel != null && cancel.isCancelled()) break;
                // 分片等待，取消时 100ms 内退出候选搜索
                Future<List<Candidate>> f = cs.poll(Math.min(100L, remain), TimeUnit.MILLISECONDS);
                if (f == null) continue;
                done++;
                try {
                    List<Candidate> one = f.get();
                    if (one != null) all.addAll(one);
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
        if (cancel != null && cancel.isCancelled()) return new ArrayList<>();

        // 按匹配度从高到低排序，同一平台最多保留前 3 首，总共最多 12 首交给音源脚本逐个尝试
        Collections.sort(all, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                int c = Integer.compare(b.score, a.score);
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

    private static void searchQQ(Song s, List<Candidate> out) {
        try {
            String kw = s.titleText() + " " + s.artistText();
            String url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=12&w=" + enc(kw)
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
                int score = matchScore(name, singer.toString(), s);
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
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static void searchNetease(Song s, List<Candidate> out) {
        try {
            String kw = s.titleText() + " " + s.artistText();
            String url = "https://music.163.com/api/search/get/web?csrf_token=&s=" + enc(kw)
                    + "&type=1&offset=0&total=true&limit=12";
            String body = OnlineApi.get(url, 5000, 8000, UA_PC, "https://music.163.com/");
            JSONObject j = safeJson(body);
            if (j == null) return;
            JSONObject result = j.optJSONObject("result");
            JSONArray songs = result == null ? null : result.optJSONArray("songs");
            if (songs == null) return;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject o = songs.optJSONObject(i);
                if (o == null) continue;
                String id = String.valueOf(o.opt("id"));
                if (id == null || id.isEmpty() || "null".equals(id)) continue;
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
                JSONObject album = o.optJSONObject("album");
                String albumName = album == null ? "" : album.optString("name", "");
                String albumId = album == null ? "" : String.valueOf(album.opt("id"));
                int score = matchScore(name, ar.toString(), s);
                JSONObject mi = new JSONObject();
                mi.put("source", "wy");
                mi.put("id", id);
                mi.put("songId", id);
                mi.put("name", name);
                mi.put("singer", ar.toString());
                mi.put("albumName", albumName);
                mi.put("albumId", albumId);
                mi.put("album", albumName);
                mi.put("interval", Math.max(0, o.optInt("duration", 0) / 1000));
                JSONObject meta = new JSONObject();
                meta.put("songId", id);
                meta.put("albumId", albumId);
                meta.put("albumName", albumName);
                mi.put("meta", meta);
                Candidate c = new Candidate();
                c.platform = "wy";
                c.musicInfo = mi;
                c.score = score;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static void searchKugou(Song s, List<Candidate> out) {
        try {
            String kw = s.titleText() + " " + s.artistText();
            String url = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=" + enc(kw)
                    + "&page=1&pagesize=12&showtype=1";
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
                int score = matchScore(name, singer, s);
                JSONObject mi = new JSONObject();
                mi.put("source", "kg");
                mi.put("hash", hash);
                mi.put("name", name);
                mi.put("singer", singer);
                mi.put("albumName", o.optString("album_name", ""));
                mi.put("albumId", o.optString("album_id", ""));
                mi.put("audio_id", o.optString("audio_id", ""));
                mi.put("duration", o.optInt("duration", 0));
                Candidate c = new Candidate();
                c.platform = "kg";
                c.musicInfo = mi;
                c.score = score;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static void searchKuwo(Song s, List<Candidate> out) {
        try {
            String kw = s.titleText() + " " + s.artistText();
            String url = "https://search.kuwo.cn/r.s?all=" + enc(kw)
                    + "&ft=music&itemset=web_2013&client=kt&pn=0&rn=12&rformat=json&encoding=utf8";
            String body = OnlineApi.get(url, 5000, 8000, UA_PC, "https://www.kuwo.cn/");
            if (body == null) return;
            // 单引号伪 JSON：逐条抓 MUSICRID / SONGNAME / ARTIST，不依赖字段顺序
            Pattern block = Pattern.compile("\\{[^{}]*MUSICRID[^{}]*\\}");
            Matcher bm = block.matcher(body);
            while (bm.find()) {
                String item = bm.group();
                String rid = null;
                Matcher mr = Pattern.compile("MUSICRID\\s*[:=]\\s*'?MUSIC_(\\d+)").matcher(item);
                if (mr.find()) rid = mr.group(1);
                if (rid == null) continue;
                String name = firstField(item, "SONGNAME");
                String artist = firstField(item, "ARTIST");
                if (name == null) name = "";
                if (artist == null) artist = "";
                int score = matchScore(name, artist, s) + (name.isEmpty() ? -2 : 0);
                JSONObject mi = new JSONObject();
                mi.put("source", "kw");
                mi.put("rid", rid);
                mi.put("musicrid", "MUSIC_" + rid);
                mi.put("id", rid);
                mi.put("name", name);
                mi.put("singer", artist);
                mi.put("albumName", "");
                Candidate c = new Candidate();
                c.platform = "kw";
                c.musicInfo = mi;
                c.score = score;
                addTopCandidate(out, c);
            }
        } catch (Throwable e) {
        }
    }

    private static String firstField(String item, String key) {
        Matcher m = Pattern.compile("['\"]?" + key + "['\"]?\\s*[:=]\\s*'([^']*)'").matcher(item);
        if (m.find()) return m.group(1);
        m = Pattern.compile("['\"]?" + key + "['\"]?\\s*[:=]\\s*\"([^\"]*)\"").matcher(item);
        if (m.find()) return m.group(1);
        return null;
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

    /** 匹配度 0~100：歌名最高 60（完全一致满分），歌手最高 40；括号后缀/简繁小差异用字符重合度兜底。 */
    private static int matchScore(String name, String artist, Song s) {
        String t = normKey(s.titleText());
        String n = normKey(name);
        String a = normKey(s.artistText());
        String ar = normKey(artist);
        if ("未知歌手".equals(a) || "unknown".equals(a)) a = "";
        int score = 0;
        if (!t.isEmpty() && !n.isEmpty()) {
            if (n.equals(t)) {
                score += 60;
            } else if (n.contains(t) || t.contains(n)) {
                score += 42;
            } else {
                int common = commonChars(n, t);
                double ratio = common / (double) Math.max(t.length(), n.length());
                if (ratio >= 0.5) score += (int) Math.round(34 * ratio);
            }
        }
        if (!a.isEmpty() && !ar.isEmpty()) {
            if (ar.equals(a)) {
                score += 40;
            } else if (ar.contains(a) || a.contains(ar)) {
                score += 32;
            } else {
                int common = commonChars(ar, a);
                double ratio = common / (double) Math.max(a.length(), ar.length());
                if (ratio >= 0.5) score += (int) Math.round(26 * ratio);
            }
        }
        return Math.min(100, Math.max(0, score));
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