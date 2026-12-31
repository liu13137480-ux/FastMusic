package com.fastmusic.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 网易云音乐车机版（com.netease.cloudmusic.iot）本地数据库读取：
 * 车机版没有下载按钮，播放过的歌以明文 mp3 / flac 缓存在
 * /data/data/com.netease.cloudmusic.iot/cache/player_music_cache2/&lt;x&gt;/&lt;num&gt;_&lt;码率&gt;_&lt;flag&gt;#&lt;md5&gt;#&lt;RESOURCE_ID&gt;_0.nmsf，
 * 歌名 / 歌手 / 专辑在 databases/cloudmusic.db 的 recent_play / cur_play_list / history_play_list 表里，
 * 缓存文件名最后一个 # 后面的那串就是表里的 resource_id。
 * 数据库普通应用读不到，通过 Root 复制到应用缓存再查询；只在本机内存解析，不上传任何内容。
 */
final class NeteaseMeta {
    static final String PKG_CAR = "com.netease.cloudmusic.iot";
    static final String PKG_PHONE = "com.netease.cloudmusic";

    static final class Info {
        String title = "";
        String artist = "";
        String album = "";
    }

    private static final Object LOCK = new Object();
    private static boolean loadedCar = false;
    /** 车机版：resource_id（大写） -&gt; Info */
    private static final Map<String, Info> CAR = new HashMap<String, Info>();

    private NeteaseMeta() {
    }

    static void invalidate() {
        synchronized (LOCK) {
            CAR.clear();
            loadedCar = false;
        }
    }

    /** 查 {歌名, 歌手, 专辑}；查不到返回 null。必须在后台线程调用。 */
    static String[] lookup(Context app, String variant, String fileName) {
        Info inf = lookupInfo(app, variant, fileName);
        if (inf == null || inf.title == null || inf.title.trim().isEmpty()) return null;
        return new String[]{inf.title, inf.artist == null ? "" : inf.artist, inf.album == null ? "" : inf.album};
    }

    /** 查缓存文件的歌曲信息（只有车机版缓存需要查库）；查不到返回 null。必须在后台线程调用。 */
    static Info lookupInfo(Context app, String variant, String fileName) {
        if (app == null || fileName == null) return null;
        if (variant != null && variant.contains("phone")) return null;
        synchronized (LOCK) {
            if (!loadedCar) {
                loadedCar = true;
                try {
                    loadCar(app);
                } catch (Throwable ignored) {
                }
                if (CAR.isEmpty()) loadedCar = false;
            }
            String rid = resourceIdOf(fileName);
            return rid == null ? null : CAR.get(rid);
        }
    }

    /** 缓存文件名「-395663160_4999000_false#673dc852...#4093FAC33225714404CABFF44A1AED83_0.nmsf」→ 最后一个 # 后面的 resource_id（大写）。 */
    static String resourceIdOf(String fileName) {
        if (fileName == null) return null;
        String n = fileName.trim();
        int h = n.lastIndexOf('#');
        if (h < 0 || h + 1 >= n.length()) return null;
        String tail = n.substring(h + 1);
        int us = tail.indexOf('_');
        if (us > 0) tail = tail.substring(0, us);
        tail = tail.trim().toUpperCase(Locale.ROOT);
        if (tail.length() < 8) return null;
        return tail;
    }

    /** 缓存文件名里的码率（「&lt;num&gt;_&lt;码率&gt;_&lt;flag&gt;#…」中间那段）；解析不到返回 0。 */
    static int bitrateOf(String fileName) {
        if (fileName == null) return 0;
        int u1 = fileName.indexOf('_');
        if (u1 < 0) return 0;
        int u2 = fileName.indexOf('_', u1 + 1);
        if (u2 < 0) return 0;
        try {
            return Integer.parseInt(fileName.substring(u1 + 1, u2).trim());
        } catch (Throwable e) {
            return 0;
        }
    }

    /** 是否试听 / 临时缓存（文件名里「&lt;码率&gt;_true#…」）。 */
    static boolean isTrial(String fileName) {
        if (fileName == null) return false;
        int u1 = fileName.indexOf('_');
        if (u1 < 0) return false;
        int u2 = fileName.indexOf('_', u1 + 1);
        if (u2 < 0) return false;
        int h = fileName.indexOf('#', u2);
        if (h <= u2) return false;
        return "true".equalsIgnoreCase(fileName.substring(u2 + 1, h).trim());
    }

    // ==================== 车机版数据库 ====================

    private static void loadCar(Context app) {
        if (!RootUtil.isKnown()) RootUtil.check();
        if (!RootUtil.cachedRoot()) return;
        String base = "/data/data/" + PKG_CAR + "/databases";
        if (!RootUtil.isDirectory(base)) {
            base = "/data/user/0/" + PKG_CAR + "/databases";
            if (!RootUtil.isDirectory(base)) return;
        }
        List<File> files = RootUtil.listFiles(base);
        if (files == null || files.isEmpty()) return;
        File cacheDir = new File(app.getCacheDir(), "netease_meta");
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
        String[] names = {"cloudmusic.db"};
        for (String n : names) {
            File dst = new File(cacheDir, n);
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            if (!RootUtil.copyTo(new File(base, n), dst)) continue;
            RootUtil.copyTo(new File(base, n + "-wal"), new File(cacheDir, n + "-wal"));
            RootUtil.copyTo(new File(base, n + "-shm"), new File(cacheDir, n + "-shm"));
            try {
                readCarDb(dst);
            } finally {
                for (String suf : new String[]{"", "-wal", "-shm", "-journal"}) {
                    try {
                        //noinspection ResultOfMethodCallIgnored
                        new File(cacheDir, n + suf).delete();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static void readCarDb(File dbFile) {
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openOrCreateDatabase(dbFile.getAbsolutePath(), null);
            String[] tables = {"recent_play", "cur_play_list", "history_play_list"};
            for (String t : tables) {
                Cursor c = null;
                try {
                    c = db.rawQuery("SELECT resource_id, resource_content FROM " + t, null);
                    while (c.moveToNext()) {
                        String rid = c.getString(0);
                        String json = c.getString(1);
                        if (rid == null || json == null) continue;
                        rid = rid.trim().toUpperCase(Locale.ROOT);
                        if (rid.isEmpty()) continue;
                        Info inf = parse(json);
                        if (inf == null) continue;
                        Info old = CAR.get(rid);
                        // 保留信息最全的一条（优先有歌手、专辑）
                        if (old != null && score(old) >= score(inf)) continue;
                        CAR.put(rid, inf);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        if (c != null) c.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (db != null) db.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static int score(Info i) {
        int s = 0;
        if (i.artist != null && !i.artist.isEmpty()) s += 2;
        if (i.album != null && !i.album.isEmpty()) s += 1;
        return s;
    }

    private static Info parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            Info inf = new Info();
            inf.title = o.optString("name", "").trim();
            if (inf.title.isEmpty()) inf.title = o.optString("audioName", "").trim();
            if (inf.title.isEmpty()) return null;
            String ar = namesOf(o.opt("artistName"));
            if (ar.isEmpty()) ar = namesOf(o.opt("artistsName"));
            if (ar.isEmpty()) ar = namesOf(o.opt("artists"));
            inf.artist = ar;
            String al = namesOf(o.opt("albumName"));
            if (al.isEmpty()) {
                JSONObject alb = o.optJSONObject("album");
                if (alb != null) al = alb.optString("name", "").trim();
            }
            inf.album = al;
            return inf;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 字符串 / 数组（[{"name":"…"}] 或 ["…"]）都拼成「A / B」。 */
    private static String namesOf(Object v) {
        if (v == null || v == JSONObject.NULL) return "";
        if (v instanceof String) return ((String) v).trim();
        if (!(v instanceof JSONArray)) return "";
        JSONArray arr = (JSONArray) v;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            Object e = arr.opt(i);
            String n = "";
            if (e instanceof JSONObject) n = ((JSONObject) e).optString("name", "").trim();
            else if (e instanceof String) n = ((String) e).trim();
            if (n.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" / ");
            sb.append(n);
        }
        return sb.toString();
    }
}