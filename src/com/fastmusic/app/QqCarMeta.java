package com.fastmusic.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * QQ 音乐车机版（com.tencent.qqmusiccar）本地数据库读取：用加密文件名（O6M....mgg）查「歌名 / 歌手 / 专辑」。
 * 数据库在 /data/data/com.tencent.qqmusiccar/databases/qq-music-data（带 -wal），普通应用读不到，通过 Root 复制到应用缓存再查询。
 * 只在本机内存解析，不上传任何内容。
 */
final class QqCarMeta {
    private static final String PKG = "com.tencent.qqmusiccar";
    private static final Object LOCK = new Object();
    private static volatile boolean loaded = false;
    /** 加密文件名（小写） -> {歌名, 歌手, 专辑} */
    private static final Map<String, String[]> MAP = new HashMap<>();

    /** 数据库文件名（MuMu 实测是 qq-music-data，无扩展名；带上 .db 兼容旧版）。 */
    private static final String[] DB_NAMES = {"qq-music-data", "qq-music-data.db"};
    private static final String TABLE = "download_song_table";

    private QqCarMeta() {
    }

    static void invalidate() {
        synchronized (LOCK) {
            MAP.clear();
            loaded = false;
        }
    }

    /** 查询某首车机版加密歌曲的 {歌名, 歌手, 专辑}；查不到返回 null。必须在后台线程调用。 */
    static String[] lookup(Context app, String fileName) {
        if (fileName == null || app == null) return null;
        String key = fileName.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return null;
        synchronized (LOCK) {
            if (!loaded) {
                loaded = true;
                try {
                    load(app);
                } catch (Throwable ignored) {
                }
                if (MAP.isEmpty()) loaded = false; // 没读到内容不缓存，下次重新读
            }
            String[] v = MAP.get(key);
            return v == null ? null : new String[]{v[0], v[1], v[2]};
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
        File cacheDir = new File(app.getCacheDir(), "qqcar_meta");
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
        for (String base : bases) {
            for (String dbName : DB_NAMES) {
                File dst = new File(cacheDir, dbName);
                //noinspection ResultOfMethodCallIgnored
                dst.delete();
                //noinspection ResultOfMethodCallIgnored
                new File(cacheDir, dbName + "-wal").delete();
                //noinspection ResultOfMethodCallIgnored
                new File(cacheDir, dbName + "-shm").delete();
                if (!RootUtil.copyTo(new File(base, dbName), dst)) continue;
                try {
                    // WAL 里可能还有最新记录，一并复制
                    RootUtil.copyTo(new File(base, dbName + "-wal"), new File(cacheDir, dbName + "-wal"));
                    RootUtil.copyTo(new File(base, dbName + "-shm"), new File(cacheDir, dbName + "-shm"));
                    readTable(dst);
                } finally {
                    for (String ex : new String[]{"", "-wal", "-shm"}) {
                        try {
                            //noinspection ResultOfMethodCallIgnored
                            new File(cacheDir, dbName + ex).delete();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (!MAP.isEmpty()) return;
            }
        }
    }

    private static void readTable(File dbFile) {
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            db = SQLiteDatabase.openOrCreateDatabase(dbFile.getAbsolutePath(), null);
            c = db.rawQuery("SELECT fileName, songName, singerName, albumName FROM " + TABLE, null);
            while (c.moveToNext()) {
                String file = c.getString(0);
                String name = c.getString(1);
                if (file == null || name == null) continue;
                file = file.trim().toLowerCase(Locale.ROOT);
                name = name.trim();
                if (file.isEmpty() || name.isEmpty()) continue;
                if (MAP.containsKey(file)) continue;
                String singer = c.getString(2);
                String album = c.getString(3);
                MAP.put(file, new String[]{name, singer == null ? "" : singer.trim(), album == null ? "" : album.trim()});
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
}