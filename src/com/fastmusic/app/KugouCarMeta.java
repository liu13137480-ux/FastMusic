package com.fastmusic.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 酷狗音乐车机版（com.kugou.android.auto）本地数据库读取：用 songId 查「歌名 / 歌手」。
 * 解密出的 FLAC 没有内嵌标签，文件名开头数字就是酷狗 songId（778074605_7_2_5_1.kgstd → 778074605）。
 * 数据库在 /data/data/com.kugou.android.auto/databases/，普通应用读不到，通过 Root 复制到应用缓存再查询。
 * 只在本机内存解析，不上传任何内容。
 */
final class KugouCarMeta {
    private static final String PKG = "com.kugou.android.auto";
    private static final Object LOCK = new Object();
    private static volatile boolean loaded = false;
    /** songId -&gt; {歌名, 歌手} */
    private static final Map<String, String[]> MAP = new HashMap<>();

    /** 数据库名 + 表名（按可信度排序）。 */
    private static final String[][] SOURCES = {
            {"acc.db", "SongDescInfo"},
            {"file.db", "KGFile"},
            {"recent.db", "RecentSongLocal"},
            {"recent.db", "RecentSongCloud"},
            {"recent.db", "RecentSongMerge"},
            {"history.db", "RecentSong"}
    };

    private KugouCarMeta() {
    }

    static void invalidate() {
        synchronized (LOCK) {
            MAP.clear();
            loaded = false;
        }
    }

    /** 从加密文件名解析酷狗 songId（开头连续数字）；不是数字开头返回 null。 */
    static String songIdOf(String fileName) {
        if (fileName == null) return null;
        String n = fileName;
        int dot = n.lastIndexOf('.');
        if (dot > 0) n = n.substring(0, dot);
        int us = n.indexOf('_');
        if (us >= 0) n = n.substring(0, us);
        n = n.trim();
        if (n.isEmpty()) return null;
        for (int i = 0; i < n.length(); i++) {
            if (!Character.isDigit(n.charAt(i))) return null;
        }
        return n;
    }

    /** 查询某首车机版加密歌曲的 {歌名, 歌手}；查不到返回 null。必须在后台线程调用。 */
    static String[] lookup(Context app, String fileName) {
        String id = songIdOf(fileName);
        if (id == null || app == null) return null;
        synchronized (LOCK) {
            if (!loaded) {
                loaded = true;
                try {
                    load(app);
                } catch (Throwable ignored) {
                }
                if (MAP.isEmpty()) loaded = false; // 没读到内容不缓存，下次重新读
            }
            String[] v = MAP.get(id);
            return v == null ? null : new String[]{v[0], v[1]};
        }
    }

    private static void load(Context app) {
        if (!RootUtil.isKnown()) RootUtil.check();
        if (!RootUtil.cachedRoot()) return;
        String[] bases = {
                "/data/data/" + PKG + "/databases",
                "/data/user/0/" + PKG + "/databases",
                "/data_mirror/data_ce/null/0/" + PKG + "/databases",
                "/data_mirror/data_de/null/0/" + PKG + "/databases"
        };
        File cacheDir = new File(app.getCacheDir(), "kgcar_meta");
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
        String base = null;
        for (String b : bases) {
            File probe = new File(b, "acc.db");
            File dst = new File(cacheDir, "probe_acc.db");
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            if (RootUtil.copyTo(probe, dst)) {
                base = b;
                //noinspection ResultOfMethodCallIgnored
                dst.delete();
                break;
            }
        }
        if (base == null) return;
        Map<String, File> copied = new HashMap<>();
        try {
            for (String[] src : SOURCES) {
                File dbFile = copyDb(base, src[0], cacheDir, copied);
                if (dbFile == null) continue;
                readTable(dbFile, src[1]);
            }
        } finally {
            for (File f : copied.values()) {
                if (f == null) continue;
                try {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                } catch (Throwable ignored) {
                }
            }
            String[] extras = {"-wal", "-shm"};
            for (String n : copied.keySet()) {
                for (String ex : extras) {
                    try {
                        //noinspection ResultOfMethodCallIgnored
                        new File(cacheDir, n + ex).delete();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    /** 把 db 及其 -wal / -shm 复制到应用缓存（同一 db 只复制一次）。 */
    private static File copyDb(String base, String name, File cacheDir, Map<String, File> copied) {
        if (copied.containsKey(name)) return copied.get(name);
        File dst = new File(cacheDir, name);
        //noinspection ResultOfMethodCallIgnored
        dst.delete();
        new File(cacheDir, name + "-wal").delete();
        new File(cacheDir, name + "-shm").delete();
        if (!RootUtil.copyTo(new File(base, name), dst)) {
            copied.put(name, null);
            return null;
        }
        // WAL 里可能还有最新记录，一并复制
        RootUtil.copyTo(new File(base, name + "-wal"), new File(cacheDir, name + "-wal"));
        RootUtil.copyTo(new File(base, name + "-shm"), new File(cacheDir, name + "-shm"));
        copied.put(name, dst);
        return dst;
    }

    private static void readTable(File dbFile, String table) {
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            db = SQLiteDatabase.openOrCreateDatabase(dbFile.getAbsolutePath(), null);
            c = db.rawQuery("SELECT * FROM " + table, null);
            int idCol = c.getColumnIndex("songId");
            int nameCol = c.getColumnIndex("songName");
            int singerCol = c.getColumnIndex("singerName");
            if (idCol < 0) idCol = findCol(c, "songid");
            if (nameCol < 0) nameCol = findCol(c, "songname");
            if (singerCol < 0) singerCol = findCol(c, "singername");
            if (idCol < 0 || nameCol < 0) return;
            while (c.moveToNext()) {
                String id = c.getString(idCol);
                String name = c.getString(nameCol);
                if (id == null || name == null) continue;
                id = id.trim();
                name = name.trim();
                if (id.isEmpty() || name.isEmpty()) continue;
                if (MAP.containsKey(id)) continue;
                String singer = singerCol >= 0 ? c.getString(singerCol) : "";
                MAP.put(id, new String[]{name, singer == null ? "" : singer.trim()});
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

    private static int findCol(Cursor c, String lower) {
        String[] names = c.getColumnNames();
        if (names == null) return -1;
        for (int i = 0; i < names.length; i++) {
            if (names[i] != null && names[i].toLowerCase(Locale.ROOT).equals(lower)) return i;
        }
        return -1;
    }
}