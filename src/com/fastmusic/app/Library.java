package com.fastmusic.app;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 本地曲库：MediaStore 扫描 + 外部存储目录直扫（新加入但未被系统媒体库索引的文件也能扫到）、搜索、收藏。 */
final class Library {
    static final List<Song> songs = Collections.synchronizedList(new ArrayList<Song>());
    private static final String[] AUDIO_EXT = {
            ".mp3", ".flac", ".wav", ".ogg", ".opus", ".m4a", ".aac", ".mp4a"
    };
    private static final int MAX_VISIT_FILES = 20000;
    private static final int MAX_DEPTH = 8;

    private Library() {
    }

    /** 同步扫描本机音乐。调用方放在后台线程。filter 为空表示全部目录。 */
    static void scan(Context ctx) {
        String filter = new Prefs(ctx).scanFolders();
        scan(ctx, filter);
    }

    static void scan(Context ctx, String folderFilter) {
        final Context app = ctx.getApplicationContext();
        String filter = folderFilter == null ? "" : folderFilter.trim().toLowerCase();
        List<Song> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();       // 已收录的规范化路径（小写）
        Set<String> mediaPaths = new HashSet<>(); // MediaStore 已索引的路径
        ContentResolver cr = app.getContentResolver();
        String[] cols = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.MIME_TYPE
        };
        String sel = MediaStore.Audio.Media.IS_MUSIC + "!=0 AND " + MediaStore.Audio.Media.DURATION + ">5000";
        // 遍历所有外部存储卷（内置存储 + SD 卡 + U 盘 / 移动硬盘），Android 10+ 每个卷单独查询
        List<Uri> queryUris = new ArrayList<>();
        queryUris.add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI);
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                Set<String> vols = MediaStore.getExternalVolumeNames(app);
                if (vols != null) {
                    for (String vol : vols) {
                        Uri vu = MediaStore.Audio.Media.getContentUri(vol);
                        if (vu != null && !queryUris.contains(vu)) queryUris.add(vu);
                    }
                }
            } catch (Throwable e) {
                android.util.Log.w("FastMusic", "getExternalVolumeNames fail", e);
            }
        }
        for (Uri uri : queryUris) {
            Cursor c = null;
            try {
                c = cr.query(uri, cols, sel, null, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        try {
                            Song s = new Song();
                            s.id = c.getLong(0);
                            s.title = c.getString(1);
                            s.artist = c.getString(2);
                            s.album = c.getString(3);
                            s.durationMs = c.getLong(4);
                            s.path = c.getString(5);
                            s.size = c.getLong(6);
                            s.mime = c.getString(7);
                            s.uri = ContentUris.withAppendedId(uri, s.id).toString();
                            if (s.path != null) mediaPaths.add(s.path.toLowerCase(Locale.US));
                            if (!matchFilter(s.path, filter)) continue;
                            String key = s.path == null ? s.uri : s.path.toLowerCase(Locale.US);
                            if (seen.add(key)) out.add(s);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable e) {
                android.util.Log.w("FastMusic", "scan mediaStore fail " + uri, e);
            } finally {
                if (c != null) try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
        }

        // 直扫所有存储卷（内置存储、SD 卡、U 盘 / 移动硬盘）：解决「新加入音乐 / 媒体库未索引 / IS_MUSIC 不准」的问题
        List<File> files = new ArrayList<>();
        List<File> roots = storageRoots(app);
        for (File root : roots) {
            try {
                collectAudio(root, 0, filter, files);
            } catch (Throwable e) {
                android.util.Log.w("FastMusic", "walk storage fail " + root, e);
            }
        }

        // 对媒体库尚未索引的新文件，主动通知系统媒体扫描（异步，不阻塞本次结果）
        List<String> needIndex = new ArrayList<>();
        Set<String> filePaths = new HashSet<>();
        for (File f : files) {
            String p = f.getAbsolutePath();
            String low = p.toLowerCase(Locale.US);
            if (!filePaths.add(low)) continue;
            if (seen.contains(low)) continue;
            if (!mediaPaths.contains(low)) needIndex.add(p);
            Song s = probeFile(f);
            if (s != null && seen.add(low)) out.add(s);
        }
        if (!needIndex.isEmpty()) {
            try {
                MediaScannerConnection.scanFile(app, needIndex.toArray(new String[0]), null, null);
            } catch (Throwable e) {
                android.util.Log.w("FastMusic", "media scanner trigger fail", e);
            }
        }

        final Collator col = Collator.getInstance(Locale.CHINA);
        Collections.sort(out, new Comparator<Song>() {
            @Override
            public int compare(Song a, Song b) {
                return col.compare(a.titleText().toLowerCase(), b.titleText().toLowerCase());
            }
        });
        synchronized (songs) {
            songs.clear();
            songs.addAll(out);
        }
        android.util.Log.i("FastMusic", "扫描完成 songs=" + songs.size() + " 文件系统音频=" + files.size()
                + " 需索引=" + needIndex.size());
    }

    /** 收集所有可访问的存储卷根目录：内置存储、SD 卡、U 盘 / 移动硬盘（Android 11+ 需「所有文件访问权限」才能完整直扫）。 */
    private static List<File> storageRoots(Context app) {
        List<File> roots = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        try {
            addStorageRoot(Environment.getExternalStorageDirectory(), roots, keys);
        } catch (Throwable ignored) {
        }
        try {
            // getExternalFilesDirs 会为每个已挂载的外部卷（含 U 盘 / SD 卡）返回路径，去掉 /Android/data/... 即卷根目录
            File[] dirs = app.getExternalFilesDirs(null);
            if (dirs != null) {
                for (File d : dirs) {
                    if (d == null) continue;
                    String p = d.getAbsolutePath();
                    int idx = p.indexOf("/Android/data/");
                    if (idx > 0) addStorageRoot(new File(p.substring(0, idx)), roots, keys);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            // 兜底枚举 /storage 下的独立卷（如 XXXXXXXX-XXXX 格式的 U 盘 / 移动硬盘挂载点）
            File storage = new File("/storage");
            File[] subs = storage.listFiles();
            if (subs != null) {
                for (File f : subs) {
                    String n = f.getName();
                    if ("emulated".equals(n) || "self".equals(n)) continue;
                    if (f.isDirectory()) addStorageRoot(f, roots, keys);
                }
            }
        } catch (Throwable ignored) {
        }
        return roots;
    }

    private static void addStorageRoot(File f, List<File> roots, Set<String> keys) {
        if (f == null) return;
        try {
            File canon = f.getCanonicalFile();
            if (!canon.exists() || !canon.isDirectory() || !canon.canRead()) return;
            String key = canon.getAbsolutePath().toLowerCase(Locale.US);
            if (keys.add(key)) roots.add(canon);
        } catch (Throwable ignored) {
        }
    }

    private static boolean matchFilter(String path, String filter) {
        if (filter == null || filter.isEmpty()) return true;
        String p = path == null ? "" : path.toLowerCase(Locale.US);
        for (String kw : filter.split("[,，;；\\s]+")) {
            if (!kw.isEmpty() && p.contains(kw)) return true;
        }
        return false;
    }

    private static boolean isAudioFile(File f) {
        String n = f.getName().toLowerCase(Locale.US);
        for (String ext : AUDIO_EXT) if (n.endsWith(ext)) return true;
        return false;
    }

    /** 递归遍历外部存储，跳过系统/应用私有/隐藏目录；目录关键词过滤在这里提前生效。 */
    private static void collectAudio(File dir, int depth, String filter, List<File> out) {
        if (dir == null || depth > MAX_DEPTH || out.size() >= MAX_VISIT_FILES) return;
        File[] list = null;
        try {
            list = dir.listFiles();
        } catch (Throwable ignored) {
        }
        if (list == null) return;
        for (File f : list) {
            if (out.size() >= MAX_VISIT_FILES) return;
            String name = f.getName();
            if (f.isDirectory()) {
                String low = name.toLowerCase(Locale.US);
                if (name.startsWith(".") || low.equals("android") || low.equals("lost.dir")
                        || low.equals("cache") || low.equals("tmp") || low.equals("miui")) continue;
                // 目录名可参与过滤：若设置了目录关键词且本目录不可能匹配，仍继续向下（关键词可能命中子目录/文件名）
                collectAudio(f, depth + 1, filter, out);
            } else if (f.isFile()) {
                if (!isAudioFile(f)) continue;
                if (f.length() < 40 * 1024L) continue;   // 小于 40KB 基本是提示音/损坏文件
                if (!matchFilter(f.getAbsolutePath(), filter)) continue;
                out.add(f);
            }
        }
    }

    /** 读取单个音频文件的标签/时长；失败也保留文件（用文件名兜底），保证能播。 */
    private static Song probeFile(File f) {
        Song s = new Song();
        s.id = Song.fileId(f.getAbsolutePath());
        s.uri = Uri.fromFile(f).toString();
        s.path = f.getAbsolutePath();
        s.size = f.length();
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        s.title = dot > 0 ? name.substring(0, dot) : name;
        s.artist = "";
        s.album = "";
        s.mime = mimeOf(name);
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(f.getAbsolutePath());
            String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long ms = 0;
            try {
                ms = dur == null ? 0 : Long.parseLong(dur.trim());
            } catch (Throwable ignored) {
            }
            if (ms > 0 && ms < 5000) return null;   // 过短：提示音
            s.durationMs = Math.max(0, ms);
            String t = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String a = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String al = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String mt = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            if (t != null && !t.trim().isEmpty()) s.title = t.trim();
            if (a != null) s.artist = a.trim();
            if (al != null) s.album = al.trim();
            if (mt != null && !mt.trim().isEmpty()) s.mime = mt.trim();
            return s;
        } catch (Throwable e) {
            // 标签读取失败：仍作为音频文件收录（时长未知，播放时由 MediaPlayer 补全）
            return s;
        } finally {
            if (mmr != null) try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".flac")) return "audio/flac";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".ogg") || n.endsWith(".opus")) return "audio/ogg";
        if (n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".mp4a")) return "audio/mp4";
        return "audio/mpeg";
    }

    static int count() {
        synchronized (songs) {
            return songs.size();
        }
    }

    static List<Song> snapshot() {
        synchronized (songs) {
            return new ArrayList<>(songs);
        }
    }

    static List<Song> search(String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        List<Song> all = snapshot();
        if (q.isEmpty()) return all;
        List<Song> out = new ArrayList<>();
        for (Song s : all) {
            String hay = (s.titleText() + " " + s.artistText() + " " + s.albumText()).toLowerCase();
            if (hay.contains(q)) out.add(s);
        }
        return out;
    }

    static List<Song> favorites(Context ctx, List<Song> all) {
        Set<Long> ids = loadFavIds(ctx);
        List<Song> out = new ArrayList<>();
        for (Song s : all) if (ids.contains(s.id)) out.add(s);
        return out;
    }

    static Set<Long> loadFavIds(Context ctx) {
        Set<Long> out = new HashSet<>();
        Set<String> raw = ctx.getSharedPreferences("fastmusic_fav", Context.MODE_PRIVATE)
                .getStringSet("ids", null);
        if (raw != null) {
            for (String v : raw) {
                try {
                    out.add(Long.parseLong(v));
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    static boolean isFav(Context ctx, long id) {
        return loadFavIds(ctx).contains(id);
    }

    static boolean toggleFav(Context ctx, long id) {
        Set<Long> ids = loadFavIds(ctx);
        boolean added;
        if (ids.contains(id)) {
            ids.remove(id);
            added = false;
        } else {
            ids.add(id);
            added = true;
        }
        Set<String> raw = new HashSet<>();
        for (Long v : ids) raw.add(String.valueOf(v));
        ctx.getSharedPreferences("fastmusic_fav", Context.MODE_PRIVATE).edit().putStringSet("ids", raw).apply();
        return added;
    }
}