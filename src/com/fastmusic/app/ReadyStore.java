package com.fastmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 第六十二轮：在线歌曲「可直接播放」持久记录。
 *
 * 匹配成功 / 整曲已缓存 / 手动锁定音源的歌曲都会记一条（按 归一化歌名|歌手 去重），
 * 重新打开歌单、榜单或重启软件后，列表里仍显示绿色圆勾，自动匹配窗口也会绕过这些歌曲。
 */
final class ReadyStore {
    private static final String SP = "fastmusic_ready";
    private static final String KEY = "keys";
    private static Context appCtx;
    private static final Set<String> MEM = Collections.synchronizedSet(new HashSet<String>());
    private static boolean loaded = false;
    private static boolean dirty = false;

    private ReadyStore() {
    }

    static synchronized void attach(Context ctx) {
        if (ctx == null) return;
        appCtx = ctx.getApplicationContext();
    }

    static String keyOf(Song s) {
        if (s == null) return "";
        String t = s.titleText() == null ? "" : s.titleText().trim().toLowerCase(Locale.ROOT);
        String a = s.artistText() == null ? "" : s.artistText().trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() && a.isEmpty()) return "";
        return t + "|" + a;
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            if (appCtx != null) {
                SharedPreferences sp = appCtx.getSharedPreferences(SP, Context.MODE_PRIVATE);
                Set<String> old = sp.getStringSet(KEY, Collections.<String>emptySet());
                if (old != null) MEM.addAll(old);
            }
        } catch (Throwable ignored) {
        }
    }

    static boolean isReady(Song s) {
        if (s == null || !s.online) return false;
        String k = keyOf(s);
        if (k.isEmpty()) return false;
        ensureLoaded();
        return MEM.contains(k);
    }

    /** 只写入内存并标记待持久化，由调用方批量 flush，避免恢复列表时每首歌都整表复制 + apply。 */
    static synchronized boolean addKey(Song s) {
        if (s == null || !s.online) return false;
        String k = keyOf(s);
        if (k.isEmpty()) return false;
        ensureLoaded();
        if (MEM.add(k)) {
            dirty = true;
            return true;
        }
        return false;
    }

    /** 若本批次有新增，统一写盘一次。 */
    static synchronized void flush() {
        if (!dirty) return;
        dirty = false;
        persist();
    }

    static synchronized void mark(Song s) {
        if (addKey(s)) {
            dirty = false;
            persist();
        }
    }

    static synchronized void unmark(Song s) {
        if (s == null || !s.online) return;
        String k = keyOf(s);
        if (k.isEmpty()) return;
        ensureLoaded();
        if (MEM.remove(k)) {
            dirty = false;
            persist();
        }
    }

    private static void persist() {
        if (appCtx == null) return;
        try {
            if (!loaded) ensureLoaded();
            SharedPreferences.Editor ed = appCtx.getSharedPreferences(SP, Context.MODE_PRIVATE).edit();
            synchronized (MEM) {
                ed.putStringSet(KEY, new HashSet<String>(MEM));
            }
            ed.apply();
        } catch (Throwable ignored) {
        }
    }
}