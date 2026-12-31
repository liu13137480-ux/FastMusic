package com.fastmusic.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 汽水音乐（com.luna.music 手机版 / com.luna.music.car 车机版）本地数据库读取：
 * 1) 手机版：下载记录在 databases/download_*.db，downloaded_track 表里有歌名 / 歌手 / 专辑 / 加密密钥载荷(m_spadea)；
 *    文件名 &lt;歌曲id&gt;_&lt;音质&gt; 开头数字就是歌曲 id。
 * 2) 车机版：没有下载，播放缓存是 files/media/&lt;file_hash&gt;.mdl；
 *    播放队列缓存 cached_queue*.db 里每条 track 的 player_info 带 video_model，里面 video_list 的
 *    video_meta.file_hash 就是缓存文件名，encrypt_info.spade_a 是密钥载荷。
 * 数据库都在 /data/data/&lt;pkg&gt;/databases/，普通应用读不到，通过 Root 复制到应用缓存再查询。
 * 只在本机内存解析，不上传任何内容。
 */
final class SodaMeta {
    static final String PKG_PHONE = "com.luna.music";
    static final String PKG_CAR = "com.luna.music.car";

    static final class Info {
        String title = "";
        String artist = "";
        String album = "";
        String spade = "";
        String kid = "";
        String quality = "";
    }

    private static final Object LOCK = new Object();
    private static boolean loadedPhone = false;
    private static boolean loadedCar = false;
    /** 手机版：歌曲 id -&gt; Info */
    private static final Map<String, Info> PHONE = new HashMap<>();
    /** 车机版：file_hash -&gt; Info */
    private static final Map<String, Info> CAR = new HashMap<>();

    private SodaMeta() {
    }

    static void invalidate() {
        synchronized (LOCK) {
            PHONE.clear();
            CAR.clear();
            loadedPhone = false;
            loadedCar = false;
        }
    }

    /** 查 {歌名, 歌手, 专辑}；查不到返回 null。必须在后台线程调用。 */
    static String[] lookup(Context app, String variant, String fileName) {
        Info inf = lookupInfo(app, variant, fileName);
        if (inf == null) return null;
        if (inf.title == null || inf.title.trim().isEmpty()) return null;
        return new String[]{inf.title, inf.artist == null ? "" : inf.artist, inf.album == null ? "" : inf.album};
    }

    /** 查完整信息（含密钥载荷）；查不到返回 null。必须在后台线程调用。 */
    static Info lookupInfo(Context app, String variant, String fileName) {
        if (app == null || fileName == null || variant == null) return null;
        synchronized (LOCK) {
            if (variant.contains("car")) {
                if (!loadedCar) {
                    loadedCar = true;
                    try {
                        loadCar(app);
                    } catch (Throwable ignored) {
                    }
                    if (CAR.isEmpty()) loadedCar = false;
                }
                String key = fileName.toLowerCase(Locale.ROOT);
                if (key.endsWith(".mdl")) key = key.substring(0, key.length() - 4);
                return CAR.get(key);
            }
            if (!loadedPhone) {
                loadedPhone = true;
                try {
                    loadPhone(app);
                } catch (Throwable ignored) {
                }
                if (PHONE.isEmpty()) loadedPhone = false;
            }
            String id = trackIdOf(fileName);
            return id == null ? null : PHONE.get(id);
        }
    }

    /** 手机版下载文件名「7700909044869269540_highest」：下划线前的数字是歌曲 id。 */
    static String trackIdOf(String fileName) {
        if (fileName == null) return null;
        int us = fileName.indexOf('_');
        String id = us > 0 ? fileName.substring(0, us) : fileName;
        id = id.trim();
        if (id.isEmpty()) return null;
        for (int i = 0; i < id.length(); i++) {
            if (!Character.isDigit(id.charAt(i))) return null;
        }
        return id;
    }

    // ==================== 手机版 ====================

    private static void loadPhone(Context app) {
        if (!RootUtil.isKnown()) RootUtil.check();
        if (!RootUtil.cachedRoot()) return;
        String base = "/data/data/" + PKG_PHONE + "/databases";
        if (!RootUtil.isDirectory(base)) {
            base = "/data/user/0/" + PKG_PHONE + "/databases";
            if (!RootUtil.isDirectory(base)) return;
        }
        List<File> files = RootUtil.listFiles(base);
        if (files == null || files.isEmpty()) return;
        File cacheDir = new File(app.getCacheDir(), "soda_meta");
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
        List<String> copied = new ArrayList<String>();
        try {
            for (File f : files) {
                String n = f.getName();
                if (!n.startsWith("download_") || n.endsWith("-wal") || n.endsWith("-shm") || n.endsWith("-journal")) continue;
                if (!n.endsWith(".db")) continue;
                File dst = new File(cacheDir, n);
                copied.add(n);
                //noinspection ResultOfMethodCallIgnored
                dst.delete();
                if (!RootUtil.copyTo(new File(base, n), dst)) continue;
                RootUtil.copyTo(new File(base, n + "-wal"), new File(cacheDir, n + "-wal"));
                RootUtil.copyTo(new File(base, n + "-shm"), new File(cacheDir, n + "-shm"));
                readPhoneDb(dst);
            }
        } finally {
            for (String n : copied) {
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

    private static void readPhoneDb(File dbFile) {
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            db = SQLiteDatabase.openOrCreateDatabase(dbFile.getAbsolutePath(), null);
            c = db.rawQuery("SELECT id, track, videoInfo FROM downloaded_track", null);
            while (c.moveToNext()) {
                String id = c.getString(0);
                if (id == null) continue;
                id = id.trim();
                if (id.isEmpty()) continue;
                Info inf = new Info();
                try {
                    JSONObject tr = new JSONObject(c.getString(1));
                    inf.title = tr.optString("name", "").trim();
                    inf.artist = joinNames(tr.optJSONArray("artists"));
                    JSONObject al = tr.optJSONObject("album");
                    if (al != null) inf.album = al.optString("name", "").trim();
                } catch (Throwable ignored) {
                }
                try {
                    JSONObject vi = new JSONObject(c.getString(2));
                    inf.spade = vi.optString("m_spadea", "").trim();
                    inf.kid = vi.optString("m_kid", "").trim();
                    inf.quality = vi.optString("m_quality", "").trim();
                } catch (Throwable ignored) {
                }
                if (!inf.spade.isEmpty() || !inf.title.isEmpty()) PHONE.put(id, inf);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
            try {
                if (db != null) db.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String joinNames(JSONArray arr) {
        if (arr == null || arr.length() == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = o.optString("name", "").trim();
            if (n.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" / ");
            sb.append(n);
        }
        return sb.toString();
    }

    // ==================== 车机版 ====================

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
        File cacheDir = new File(app.getCacheDir(), "soda_meta_car");
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
        List<String> copied = new ArrayList<String>();
        try {
            for (File f : files) {
                String n = f.getName();
                if (!n.startsWith("cached_queue") || !n.endsWith(".db")) continue;
                File dst = new File(cacheDir, n);
                copied.add(n);
                //noinspection ResultOfMethodCallIgnored
                dst.delete();
                if (!RootUtil.copyTo(new File(base, n), dst)) continue;
                RootUtil.copyTo(new File(base, n + "-wal"), new File(cacheDir, n + "-wal"));
                RootUtil.copyTo(new File(base, n + "-shm"), new File(cacheDir, n + "-shm"));
                readCarDb(dst);
            }
        } finally {
            for (String n : copied) {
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
        Cursor c = null;
        try {
            db = SQLiteDatabase.openOrCreateDatabase(dbFile.getAbsolutePath(), null);
            c = db.rawQuery("SELECT queue_item_json FROM cached_queue_item", null);
            while (c.moveToNext()) {
                String j = c.getString(0);
                if (j == null || j.isEmpty()) continue;
                try {
                    JSONObject o = new JSONObject(j);
                    JSONObject tr = o.optJSONObject("track");
                    if (tr == null) continue;
                    JSONObject bi = tr.optJSONObject("base_info");
                    String title = bi == null ? "" : bi.optString("name", "").trim();
                    String artist = "";
                    String album = "";
                    JSONObject ri = tr.optJSONObject("related_info");
                    if (ri != null) {
                        artist = joinNames(ri.optJSONArray("artist_links"));
                        JSONObject al = ri.optJSONObject("album_link");
                        if (al != null) album = al.optString("name", "").trim();
                    }
                    JSONObject pi = tr.optJSONObject("player_info");
                    if (pi == null) continue;
                    List<String> models = new ArrayList<String>();
                    collectModels(pi.optJSONObject("full"), models);
                    collectModels(pi.optJSONObject("preview"), models);
                    JSONObject frags = pi.optJSONObject("fragments");
                    if (frags != null) {
                        Iterator<String> it = frags.keys();
                        while (it.hasNext()) collectModels(frags.optJSONObject(it.next()), models);
                    }
                    for (String m : models) {
                        addCarModel(m, title, artist, album);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
            try {
                if (db != null) db.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void collectModels(JSONObject playerInfoPart, List<String> out) {
        if (playerInfoPart == null) return;
        JSONObject vmi = playerInfoPart.optJSONObject("video_model_info");
        if (vmi == null) return;
        String vm = vmi.optString("video_model", "");
        if (vm != null && vm.length() > 2) out.add(vm);
    }

    private static void addCarModel(String videoModel, String title, String artist, String album) {
        JSONObject v;
        try {
            v = new JSONObject(videoModel);
        } catch (Throwable t) {
            return;
        }
        JSONArray vl = v.optJSONArray("video_list");
        if (vl == null) return;
        for (int i = 0; i < vl.length(); i++) {
            JSONObject e = vl.optJSONObject(i);
            if (e == null) continue;
            JSONObject vm = e.optJSONObject("video_meta");
            JSONObject ei = e.optJSONObject("encrypt_info");
            if (vm == null || ei == null) continue;
            String fh = vm.optString("file_hash", "").trim().toLowerCase(Locale.ROOT);
            String spade = ei.optString("spade_a", "").trim();
            if (fh.isEmpty() || spade.isEmpty()) continue;
            Info old = CAR.get(fh);
            if (old != null && !old.spade.isEmpty()) continue;
            Info inf = new Info();
            inf.title = title == null ? "" : title;
            inf.artist = artist == null ? "" : artist;
            inf.album = album == null ? "" : album;
            inf.spade = spade;
            inf.kid = ei.optString("kid", "").trim();
            inf.quality = vm.optString("quality", "").trim();
            CAR.put(fh, inf);
        }
    }
}