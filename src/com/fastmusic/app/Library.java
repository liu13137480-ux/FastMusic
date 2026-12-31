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
        // 第六十四轮：手动添加的文件夹（隐藏目录 / U 盘 / 移动硬盘目录等）：绕过关键词过滤与隐藏目录跳过规则
        List<File> manualDirs = manualDirs(app);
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
                            String mt = c.getString(1);
                            // 媒体库给加密下载文件起的标题会带 .kgm / .kgg 等加密后缀，列表里去掉它（只留真正的音频后缀）
                            if (mt != null && MusicDecrypt.isEncrypted(mt.trim())) mt = cleanTitle(mt.trim());
                            s.title = mt;
                            s.artist = c.getString(2);
                            s.album = c.getString(3);
                            s.durationMs = c.getLong(4);
                            s.path = c.getString(5);
                            // 第六十三轮：跳过媒体库残留的失效条目（文件已被改名/移动/删除但 MediaStore 尚未刷新）
                            if (s.path != null && !s.path.isEmpty()) {
                                try {
                                    if (!new File(s.path).exists()) continue;
                                } catch (Throwable ignored) {
                                }
                            }
                            s.size = c.getLong(6);
                            s.mime = c.getString(7);
                            s.uri = ContentUris.withAppendedId(uri, s.id).toString();
                            splitArtistFromTitle(s);
                            if (s.path != null) mediaPaths.add(s.path.toLowerCase(Locale.US));
                            if (!matchFilter(s.path, filter) && !inDirs(s.path, manualDirs)) continue;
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
        // 第六十四轮：手动添加的文件夹直扫（不跳过隐藏目录 / android 目录，也不受「扫描目录」关键词限制）
        for (File md : manualDirs) {
            try {
                collectAudioForce(md, 0, files);
            } catch (Throwable e) {
                android.util.Log.w("FastMusic", "walk manual dir fail " + md, e);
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
            if (s != null && seen.add(low)) {
                splitArtistFromTitle(s);
                out.add(s);
            }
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
    static List<File> storageRoots(Context app) {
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

    /** 第六十四轮：读取手动添加的文件夹（只保留真实存在且可读的目录）。 */
    static List<File> manualDirs(Context app) {
        List<File> list = new ArrayList<>();
        if (app == null) return list;
        try {
            List<String> paths = new Prefs(app).manualFolderList();
            for (String p : paths) {
                try {
                    File f = new File(p);
                    if (f.exists() && f.isDirectory() && f.canRead()) list.add(f);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    /** 路径是否位于任一手动添加的文件夹之内（含其本身）。 */
    private static boolean inDirs(String path, List<File> dirs) {
        if (path == null || path.isEmpty() || dirs == null || dirs.isEmpty()) return false;
        String p = path.replace('\\', '/');
        if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        for (File d : dirs) {
            if (d == null) continue;
            String dp = d.getAbsolutePath().replace('\\', '/');
            while (dp.length() > 1 && dp.endsWith("/")) dp = dp.substring(0, dp.length() - 1);
            if (p.equals(dp) || p.startsWith(dp + "/")) return true;
        }
        return false;
    }

    /** 手动添加文件夹专用直扫：不跳过隐藏目录 / Android 目录，不受关键词过滤；同名文件靠外层 seen 去重。 */
    private static void collectAudioForce(File dir, int depth, List<File> out) {
        if (dir == null || depth > MAX_DEPTH || out.size() >= MAX_VISIT_FILES) return;
        File[] list = null;
        try {
            list = dir.listFiles();
        } catch (Throwable ignored) {
        }
        if (list == null) return;
        for (File f : list) {
            if (out.size() >= MAX_VISIT_FILES) return;
            try {
                if (f.isDirectory()) {
                    collectAudioForce(f, depth + 1, out);
                } else if (f.isFile() && isAudioFile(f) && f.length() >= 40 * 1024L) {
                    out.add(f);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 第六十四轮：手动添加文件夹弹窗里的「存储位置」候选：
     * 内部存储、SD 卡、U 盘 / 移动硬盘挂载点（/storage/*、/mnt/media_rw/*、/mnt/usb* 等）以及用户已手动添加的目录。
     */
    static List<File> storageCandidates(Context app) {
        List<File> roots = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        try {
            for (File f : storageRoots(app)) addStorageRoot(f, roots, keys);
        } catch (Throwable ignored) {
        }
        try {
            addStorageRoot(Environment.getExternalStorageDirectory(), roots, keys);
        } catch (Throwable ignored) {
        }
        String[] extra = {"/storage", "/mnt/media_rw", "/mnt/usb", "/mnt/usbhost", "/mnt/usbhost1", "/mnt/extsd", "/mnt/sdcard", "/mnt/external_sd"};
        for (String base : extra) {
            try {
                if ("/storage".equals(base)) {
                    File st = new File("/storage");
                    File[] subs = st.listFiles();
                    if (subs != null) {
                        for (File s : subs) {
                            if (s == null || !s.isDirectory()) continue;
                            String n = s.getName();
                            if ("emulated".equals(n) || "self".equals(n)) continue;
                            addStorageRoot(s, roots, keys);
                        }
                    }
                } else {
                    addStorageRoot(new File(base), roots, keys);
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            for (File f : manualDirs(app)) addStorageRoot(f, roots, keys);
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

    private static final String[] REAL_AUDIO_EXTS = {".flac", ".wav", ".mp3", ".ogg", ".m4a", ".aac", ".opus"};

    /**
     * 列表显示名：普通音频文件取去掉扩展名的文件名；
     * 加密文件（.kgm / .kgg / .mflac / .mgg 等）去掉加密后缀，只保留真正的音频格式后缀
     * （例如「xxx.kgm.flac」→「xxx.flac」，「xxx.kgg」→「xxx」）。
     */
    static String cleanTitle(String fileName) {
        if (fileName == null) return "";
        if (MusicDecrypt.isEncrypted(fileName)) {
            String base = MusicDecrypt.baseStem(fileName).trim();
            if (base.isEmpty()) base = fileName;
            String low = fileName.toLowerCase(Locale.US);
            String stemLow = base.toLowerCase(Locale.US);
            String tail = low.startsWith(stemLow) ? low.substring(stemLow.length()) : "";
            for (String e : REAL_AUDIO_EXTS) {
                if (tail.endsWith(e)) return base + e;
            }
            return base;
        }
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    /**
     * 酷狗音乐车机版等解密出来的 FLAC 没有内嵌歌手标签，成品文件名是「歌名 - 歌手」；
     * 曲库没有读到歌手时，从标题里按最后一个「 - 」拆出歌名和歌手，避免显示「未知歌手」。
     */
    private static void splitArtistFromTitle(Song s) {
        if (s == null) return;
        String p = s.path == null ? "" : s.path.replace('\\', '/');
        if (!p.contains("/极速音乐/")) return; // 只处理本 App 解密输出的文件（旧版未写标签的成品）
        String a = s.artist == null ? "" : s.artist.trim();
        if (!(a.isEmpty() || "<unknown>".equalsIgnoreCase(a))) return;
        String t = s.title == null ? "" : s.title.trim();
        int idx = t.lastIndexOf(" - ");
        if (idx <= 0) return;
        // 酷狗音乐手机版的成品保留原下载文件名「歌手 - 歌名_SQ」：左边是歌手，右边是歌名
        if (p.contains("/酷狗音乐手机版/")) {
            int dot = t.lastIndexOf('.');
            String name = dot > idx + 3 ? t.substring(0, dot) : t;
            idx = name.lastIndexOf(" - ");
            if (idx <= 0 || idx + 3 >= name.length()) return;
            String ar = name.substring(0, idx).trim();
            String ti = name.substring(idx + 3).trim().replaceAll("(?i)_(sq|mq|hq|flac|ape|ogg)$", "").trim();
            if (ar.isEmpty() || ti.isEmpty()) return;
            s.title = ti;
            s.artist = ar;
            return;
        }
        if (idx + 3 >= t.length()) return;
        String left = t.substring(0, idx).trim();
        String right = t.substring(idx + 3).trim();
        if (left.isEmpty() || right.isEmpty()) return;
        s.title = left;
        s.artist = right;
    }

    /** 读取单个音频文件的标签/时长；失败也保留文件（用文件名兜底），保证能播。 */
    private static Song probeFile(File f) {
        Song s = new Song();
        s.id = Song.fileId(f.getAbsolutePath());
        s.uri = Uri.fromFile(f).toString();
        s.path = f.getAbsolutePath();
        s.size = f.length();
        String name = f.getName();
        s.title = cleanTitle(name);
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

    // ==================== 第六十三轮：本地列表自动去重 ====================

    /** 规范化用于去重比较的文本：去空白/标点、转小写。 */
    private static String normCompare(String v) {
        if (v == null) return "";
        String t = v.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    private static String rawTitleOf(Song s) {
        if (s == null) return "";
        String t = s.title == null ? "" : s.title.trim();
        if (t.isEmpty() || "<unknown>".equalsIgnoreCase(t)) t = s.titleText();
        return t == null ? "" : t;
    }

    private static String rawArtistOf(Song s) {
        if (s == null || s.artist == null) return "";
        String a = s.artist.trim();
        if ("<unknown>".equalsIgnoreCase(a) || "unknown".equalsIgnoreCase(a)) return "";
        return a;
    }

    /** 去重候选索引键：歌名规范化；标题里带「歌手 - 歌名」时追加后半段做候选键。 */
    private static List<String> dedupeKeysOf(Song s) {
        List<String> keys = new ArrayList<>(2);
        if (s == null || s.online) return keys;
        String t = rawTitleOf(s);
        String nt = normCompare(t);
        if (nt.isEmpty()) return keys;
        keys.add("t:" + nt);
        int idx = t.lastIndexOf(" - ");
        if (idx > 0 && idx + 3 < t.length()) {
            String sub = normCompare(t.substring(idx + 3));
            if (!sub.isEmpty() && !sub.equals(nt)) keys.add("t:" + sub);
        }
        return keys;
    }

    /** 两首本地歌曲是否是同一首歌：歌名一致（或一方带歌手前缀）、歌手不冲突（允许一方缺失）、时长相差不超过 1.5 秒。 */
    private static boolean sameLocalSong(Song a, Song b) {
        if (a == null || b == null) return false;
        String ta = normCompare(rawTitleOf(a));
        String tb = normCompare(rawTitleOf(b));
        if (ta.isEmpty() || tb.isEmpty()) return false;
        if (!ta.equals(tb)) {
            boolean titleContains = ta.endsWith(tb) || tb.endsWith(ta);
            if (!titleContains) {
                int ia = rawTitleOf(a).lastIndexOf(" - ");
                int ib = rawTitleOf(b).lastIndexOf(" - ");
                String sa = ia > 0 ? normCompare(rawTitleOf(a).substring(ia + 3)) : "";
                String sb = ib > 0 ? normCompare(rawTitleOf(b).substring(ib + 3)) : "";
                boolean subMatch = (!sa.isEmpty() && (sa.equals(tb) || titleContains)) || (!sb.isEmpty() && (sb.equals(ta) || titleContains));
                if (!subMatch) return false;
            }
        }
        String aa = normCompare(rawArtistOf(a));
        String ab = normCompare(rawArtistOf(b));
        if (!aa.isEmpty() && !ab.isEmpty() && !aa.equals(ab)) return false;
        if (a.durationMs > 0 && b.durationMs > 0 && Math.abs(a.durationMs - b.durationMs) > 1500) return false;
        return true;
    }

    /** 重复时优先保留：极速音乐解密成品 > 未加密的真实音频文件 > 其它；同级保留先出现的。 */
    private static int dedupeRank(Song s) {
        if (s == null) return 0;
        String p = s.path == null ? "" : s.path.replace('\\', '/');
        int r = 0;
        if (p.contains("/极速音乐/")) r += 100;
        String low = p.toLowerCase(Locale.ROOT);
        for (String ext : AUDIO_EXT) {
            if (low.endsWith(ext)) {
                r += 10;
                break;
            }
        }
        if (s.durationMs > 0) r += 1;
        return r;
    }

    /**
     * 自动去重：同一首歌出现在多个文件夹时只显示一次。
     * 返回保持原列表顺序的歌曲列表；被合并的歌曲（同歌名、歌手不冲突、时长接近）只保留优先级最高的一份。
     */
    static List<Song> deduped(List<Song> all) {
        if (all == null) return new ArrayList<>();
        int n = all.size();
        if (n < 2) return new ArrayList<>(all);
        boolean[] dropped = new boolean[n];
        java.util.HashMap<String, List<Integer>> buckets = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) {
            Song s = all.get(i);
            List<String> keys = dedupeKeysOf(s);
            if (keys.isEmpty()) continue;
            int match = -1;
            for (String k : keys) {
                List<Integer> reps = buckets.get(k);
                if (reps == null) continue;
                for (int idx : reps) {
                    if (idx != i && !dropped[idx] && sameLocalSong(s, all.get(idx))) {
                        match = idx;
                        break;
                    }
                }
                if (match >= 0) break;
            }
            if (match < 0) {
                for (String k : keys) {
                    List<Integer> reps = buckets.get(k);
                    if (reps == null) {
                        reps = new ArrayList<>();
                        buckets.put(k, reps);
                    }
                    reps.add(i);
                }
            } else if (dedupeRank(s) > dedupeRank(all.get(match))) {
                dropped[match] = true;
                // 用新的代表替换旧代表（各候选键里都替换掉）
                List<String> oldKeys = dedupeKeysOf(all.get(match));
                for (String k : oldKeys) {
                    List<Integer> reps = buckets.get(k);
                    if (reps != null) {
                        for (int j = 0; j < reps.size(); j++) {
                            if (reps.get(j) == match) {
                                reps.set(j, i);
                                break;
                            }
                        }
                    }
                }
                for (String k : keys) {
                    List<Integer> reps = buckets.get(k);
                    if (reps == null) {
                        reps = new ArrayList<>();
                        buckets.put(k, reps);
                    }
                    boolean has = false;
                    for (int idx : reps) if (idx == i) has = true;
                    if (!has) reps.add(i);
                }
            } else {
                dropped[i] = true;
            }
        }
        List<Song> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            if (!dropped[i]) out.add(all.get(i));
        }
        return out;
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

    /** 第六十五轮：本地收藏 id 集合内存缓存，isFav 变 O(1)，不再每行重建整个 Set。 */
    private static Set<Long> favIdCache;

    static synchronized Set<Long> loadFavIds(Context ctx) {
        if (favIdCache != null) return favIdCache;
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
        favIdCache = out;
        return favIdCache;
    }

    static synchronized boolean isFav(Context ctx, long id) {
        return loadFavIds(ctx).contains(id);
    }

    static synchronized boolean toggleFav(Context ctx, long id) {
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