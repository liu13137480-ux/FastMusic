package com.fastmusic.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 第二十九/三十/三十一轮：当前列表「附近 3 首」逐个匹配调度。
 *
 * 第三十一轮调整（用户反馈：5 首仍可能被音源端封 IP，改成附近 3 首）：
 * 1) 只处理锚点附近最多 3 首（前 1 + 当前 + 后 1），严格一次只匹配 1 首：轮到的那一首才标记「匹配中」，
 *    完成后再开始下一首，其余等待中的歌曲保持未知状态、不显示转圈；
 * 2) 两首之间间隔 320ms，降低连续请求触发音源限流/断开的概率；
 * 3) 已经匹配过（新鲜直链或匹配缓存命中）的歌曲直接复用，不重新请求、不重新转圈；
 *    例如先播放第 1 首匹配了 1~2 首，下次点第 2/3 首时其中已匹配过的不会再匹配；
 * 4) 单线程串行执行，任何新窗口/取消都会中断当前匹配（Cancel 令牌会打断候选搜索和脚本等待）；
 * 5) 260ms 防抖，避免列表重建/切歌瞬间重复发起任务。
 */
final class MatchScheduler {
    private static final int WINDOW_SIZE = 3;
    private static final long DEBOUNCE_MS = 260L;
    private static final long GAP_BETWEEN_SONGS_MS = 320L;
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile int generation = 0;
    private static volatile SourceApi.Cancel activeCancel;
    private static final List<Song> ACTIVE = new ArrayList<>();
    private static Runnable pendingTask;
    /** 第三十二轮：本次会话内已匹配成功的直链（按歌曲稳定键缓存），页面重建/重新载入歌曲对象时仍能恢复绿色√，不重复自动匹配。 */
    private static final Map<String, String> READY_URLS = new HashMap<>();

    private MatchScheduler() {
    }

    private static String readyKey(Song s) {
        if (s == null) return "";
        return s.id + "|" + (s.title == null ? "" : s.title) + "|" + (s.artist == null ? "" : s.artist)
                + "|" + (s.source == null ? "" : s.source);
    }

    /** 记录已匹配成功的直链（会话级）。 */
    static void rememberReady(Song s) {
        if (s == null || s.resolvedUri == null || !s.resolvedUri.startsWith("http")) return;
        synchronized (READY_URLS) {
            READY_URLS.put(readyKey(s), s.resolvedUri);
        }
    }

    /** 新歌曲对象若在本会话匹配成功过，恢复直链与绿色√状态。 */
    private static boolean restoreReady(Song s) {
        if (s == null || !s.needsMatch() || s.matchState == Song.MATCH_READY) return s != null && s.matchState == Song.MATCH_READY;
        String url;
        synchronized (READY_URLS) {
            url = READY_URLS.get(readyKey(s));
        }
        if (url == null || !url.startsWith("http")) return false;
        s.resolvedUri = url;
        s.resolvedAt = System.currentTimeMillis();
        s.matchState = Song.MATCH_READY;
        return true;
    }

    /** 播放失败/失效时移除会话缓存，避免下次又恢复坏直链。 */
    static void forget(Song s) {
        if (s == null) return;
        synchronized (READY_URLS) {
            READY_URLS.remove(readyKey(s));
        }
    }

    /** 立即中断当前匹配（点击暂停/播放按钮、切歌、切换列表时调用）。 */
    static void cancel() {
        generation++;
        SourceApi.Cancel c = activeCancel;
        activeCancel = null;
        if (c != null) c.cancel();
        if (pendingTask != null) {
            MAIN.removeCallbacks(pendingTask);
            pendingTask = null;
        }
        resetActive();
    }

    private static void resetActive() {
        synchronized (ACTIVE) {
            for (Song s : ACTIVE) {
                if (s != null && s.matchState == Song.MATCHING) s.matchState = Song.MATCH_UNKNOWN;
            }
            ACTIVE.clear();
        }
    }

    /** 兼容旧调用：默认以第 0 首为锚点。 */
    static void matchAll(final Context ctx, final List<Song> list, final Prefs prefs, final Runnable onChanged) {
        matchWindow(ctx, list, 0, prefs, onChanged);
    }

    /** 以 anchorIndex 为中心，只匹配附近最多 3 首在线歌曲；严格逐个顺序匹配，已匹配过的直接复用。 */
    static void matchWindow(final Context ctx, final List<Song> list, final int anchorIndex, final Prefs prefs, final Runnable onChanged) {
        if (ctx == null || list == null || list.isEmpty()) {
            cancel();
            return;
        }
        final int gen = ++generation;
        SourceApi.Cancel old = activeCancel;
        if (old != null) old.cancel();
        final SourceApi.Cancel token = new SourceApi.Cancel();
        activeCancel = token;
        if (pendingTask != null) {
            MAIN.removeCallbacks(pendingTask);
            pendingTask = null;
        }
        resetActive();
        final Context app = ctx.getApplicationContext();
        final List<Song> snap = new ArrayList<>(list);
        final int anchor = Math.max(0, Math.min(snap.size() - 1, anchorIndex));
        final int start;
        if (snap.size() <= WINDOW_SIZE) start = 0;
        else start = Math.max(0, Math.min(snap.size() - WINDOW_SIZE, anchor - WINDOW_SIZE / 2));
        final int end = Math.min(snap.size(), start + WINDOW_SIZE);

        // 只把已缓存 / 已有新鲜直链的歌曲先置为成功；其余全部保持未知，轮到哪一首才标记「匹配中」
        final List<Song> todo = new ArrayList<>();
        for (int i = start; i < end; i++) {
            final Song s = snap.get(i);
            if (s == null || !s.needsMatch()) continue;
            // 同会话内已匹配成功过：即使列表重建产生了新的歌曲对象也直接恢复成功状态
            if (restoreReady(s)) continue;
            if (OnlineCache.cachedAudio(app, s) != null) {
                s.matchState = Song.MATCH_READY;
                continue;
            }
            if (s.resolvedUri != null && s.resolvedUri.startsWith("http")
                    && System.currentTimeMillis() - s.resolvedAt < 10 * 60 * 1000L) {
                s.matchState = Song.MATCH_READY;
                continue;
            }
            // 同一首歌本次会话内之前匹配成功过（内存缓存命中）：直接复用直链，不再重新匹配
            String cached = SourceApi.cachedUrl(s, prefs);
            if (cached != null && cached.startsWith("http")) {
                s.resolvedUri = cached;
                s.resolvedAt = System.currentTimeMillis();
                s.matchState = Song.MATCH_READY;
                continue;
            }
            // 第三十二轮：已经显示绿色√的歌曲保持成功状态，不因窗口滑动/点击其他歌曲被重置为未匹配或重新匹配
            if (s.matchState == Song.MATCH_READY) continue;
            if (s.matchState == Song.MATCH_FAILED) continue; // 失败歌曲点击后再单独重新匹配
            if (s.matchState == Song.MATCHING) continue; // 正在被播放服务现场解析，避免重复请求
            s.matchState = Song.MATCH_UNKNOWN;
            todo.add(s);
        }

        pendingTask = new Runnable() {
            @Override
            public void run() {
                if (gen != generation) return;
                pendingTask = null;
                if (onChanged != null) onChanged.run();
                if (todo.isEmpty()) return;
                POOL.execute(new Runnable() {
                    @Override
                    public void run() {
                        for (int ti = 0; ti < todo.size(); ti++) {
                            if (gen != generation || token.isCancelled()) return;
                            final Song s = todo.get(ti);
                            if (s.matchState == Song.MATCH_READY || s.matchState == Song.MATCHING) continue;
                            // 两首之间留一点间隔，防止连续请求触发音源限流/断开
                            if (ti > 0) {
                                try {
                                    Thread.sleep(GAP_BETWEEN_SONGS_MS);
                                } catch (InterruptedException ie) {
                                    Thread.currentThread().interrupt();
                                    return;
                                }
                                if (gen != generation || token.isCancelled()) return;
                            }
                            synchronized (ACTIVE) {
                                ACTIVE.add(s);
                            }
                            s.matchState = Song.MATCHING;
                            postChanged(gen, onChanged);
                            String url = null;
                            try {
                                url = SourceApi.resolveFastest(s, prefs, app, null, token);
                            } catch (Throwable ignored) {
                            }
                            synchronized (ACTIVE) {
                                ACTIVE.remove(s);
                            }
                            if (gen != generation || token.isCancelled()) return; // cancel() 已负责复位状态
                            if (url != null && url.startsWith("http")) {
                                s.resolvedUri = url;
                                s.resolvedAt = System.currentTimeMillis();
                                s.matchState = Song.MATCH_READY;
                                rememberReady(s);
                            } else {
                                s.matchState = Song.MATCH_FAILED;
                            }
                            postChanged(gen, onChanged);
                        }
                    }
                });
            }
        };
        MAIN.postDelayed(pendingTask, DEBOUNCE_MS);
    }

    private static void postChanged(final int gen, final Runnable onChanged) {
        if (onChanged == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (gen == generation) onChanged.run();
            }
        });
    }

    /** 失败歌曲点击后重新匹配（单曲，优先于窗口任务）。 */
    static void retryOne(final Context ctx, final Song s, final Prefs prefs, final Runnable onChanged) {
        if (ctx == null || s == null || !s.needsMatch()) return;
        cancel();
        final int gen = ++generation;
        final SourceApi.Cancel token = new SourceApi.Cancel();
        activeCancel = token;
        final Context app = ctx.getApplicationContext();
        s.resolvedUri = null;
        s.resolvedAt = 0L;
        s.matchState = Song.MATCHING;
        forget(s);
        SourceApi.clearNegative(s);
        synchronized (ACTIVE) {
            ACTIVE.add(s);
        }
        if (onChanged != null) onChanged.run();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                if (gen != generation || token.isCancelled()) return;
                String url = null;
                try {
                    url = SourceApi.resolveFastest(s, prefs, app, null, token);
                } catch (Throwable ignored) {
                }
                synchronized (ACTIVE) {
                    ACTIVE.remove(s);
                }
                if (gen != generation || token.isCancelled()) return;
                if (url != null && url.startsWith("http")) {
                    s.resolvedUri = url;
                    s.resolvedAt = System.currentTimeMillis();
                    s.matchState = Song.MATCH_READY;
                    rememberReady(s);
                } else {
                    s.matchState = Song.MATCH_FAILED;
                }
                postChanged(gen, onChanged);
            }
        });
    }
}