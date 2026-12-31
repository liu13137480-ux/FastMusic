package com.fastmusic.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 收藏统一存储：
 * - 本地歌曲沿用 Library 的 id 集合（fastmusic_fav）；
 * - 在线 / 榜单 / 歌单歌曲保存完整 Song JSON（fastmusic_fav_online），这样在任意列表点红心后
 *   收藏页也能看到并再次播放（播放时照常走音源匹配）。
 */
final class FavStore {
    private static final String PREF = "fastmusic_fav_online";
    /** 第六十五轮：在线收藏内存缓存，isFav 变 O(1)，不再每行重新解析整段 JSON。 */
    private static Map<Long, Song> onlineCache;

    private FavStore() {
    }

    static boolean isFav(Context ctx, Song s) {
        if (ctx == null || s == null) return false;
        if (s.online) return loadOnlineMap(ctx).containsKey(s.id);
        return Library.isFav(ctx, s.id);
    }

    /** 切换收藏状态，返回切换后是否为已收藏。 */
    static boolean toggle(Context ctx, Song s) {
        if (ctx == null || s == null) return false;
        if (s.online) {
            Map<Long, Song> map = loadOnlineMap(ctx);
            boolean added;
            if (map.containsKey(s.id)) {
                map.remove(s.id);
                added = false;
            } else {
                map.put(s.id, s);
                added = true;
            }
            saveOnlineMap(ctx, map);
            return added;
        }
        return Library.toggleFav(ctx, s.id);
    }

    /** 收藏列表：本地收藏 + 在线收藏。 */
    static List<Song> favorites(Context ctx, List<Song> localAll) {
        List<Song> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        if (localAll != null) {
            for (Song s : Library.favorites(ctx, localAll)) {
                if (s != null && seen.add(s.id)) out.add(s);
            }
        }
        for (Song s : loadOnlineMap(ctx).values()) {
            if (s != null && seen.add(s.id)) out.add(s);
        }
        return out;
    }

    private static synchronized Map<Long, Song> loadOnlineMap(Context ctx) {
        if (onlineCache != null) return onlineCache;
        Map<Long, Song> out = new LinkedHashMap<>();
        try {
            String raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("songs", "");
            if (raw != null && !raw.trim().isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Song s = PlaylistStore.fromJson(o);
                    if (s != null) out.put(s.id, s);
                }
            }
        } catch (Throwable ignored) {
        }
        onlineCache = out;
        return onlineCache;
    }

    private static synchronized void saveOnlineMap(Context ctx, Map<Long, Song> map) {
        onlineCache = map;
        try {
            JSONArray arr = new JSONArray();
            for (Song s : map.values()) {
                try {
                    arr.put(PlaylistStore.toJson(s));
                } catch (Throwable ignored) {
                }
            }
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putString("songs", arr.toString()).apply();
        } catch (Throwable ignored) {
        }
    }
}