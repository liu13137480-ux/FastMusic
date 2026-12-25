package com.fastmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.MessageDigest;

/** 在线歌词本地缓存：按「歌名|歌手」哈希存到 SharedPreferences，下次直接命中不再联网。 */
final class LyricCache {
    private static final String PREFS = "fastmusic_lyric_cache_v1";

    private LyricCache() {
    }

    static String key(String title, String artist) {
        String raw = (title == null ? "" : title.trim()) + "|" + (artist == null ? "" : artist.trim());
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(raw.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    static String get(Context ctx, String title, String artist) {
        if (ctx == null) return null;
        String k = key(title, artist);
        try {
            String v = OnlineCache.readLyric(ctx, k);
            if (v != null && !v.trim().isEmpty()) return v;
        } catch (Throwable ignored) {
        }
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String v = sp.getString(k, null);
            if (v != null && !v.trim().isEmpty()) {
                // 旧版本存在 SharedPreferences 里的歌词：迁移到统一缓存目录
                OnlineCache.writeLyric(ctx, k, v);
                return v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static String getTrans(Context ctx, String title, String artist) {
        return get(ctx, "__trans__" + (title == null ? "" : title), artist);
    }

    static void putTrans(Context ctx, String title, String artist, String trans) {
        put(ctx, "__trans__" + (title == null ? "" : title), artist, trans);
    }

    static void put(Context ctx, String title, String artist, String lrc) {
        if (ctx == null || lrc == null || lrc.trim().isEmpty()) return;
        OnlineCache.writeLyric(ctx, key(title, artist), lrc);
    }
}