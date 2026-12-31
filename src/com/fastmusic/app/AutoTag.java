package com.fastmusic.app;

import android.content.Context;
import android.media.MediaScannerConnection;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 自动补全内嵌封面 / 歌词：文件里没有就联网搜索，搜到直接写进音频文件（FLAC / MP3）。
 * 浏览 / 播放已有文件时后台补全；解密输出时由 DecryptPanel 同步调用。
 */
final class AutoTag {
    private static final HashSet<String> BUSY = new HashSet<>();
    private static final java.util.HashMap<String, Long> LAST_TRY = new java.util.HashMap<>();
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();

    private AutoTag() {
    }

    /** 只处理 App 自己解密输出的目录（下载/极速音乐），不动用户其它本地音乐文件。 */
    static boolean inOutputDir(String path) {
        if (path == null) return false;
        String p = path.replace('\\', '/');
        return p.contains("/极速音乐/");
    }

    static boolean isFlac(String path) {
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".flac");
    }

    static boolean isMp3(String path) {
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".mp3");
    }

    static boolean isEditable(String path) {
        return isFlac(path) || isMp3(path);
    }

    /**
     * 解密源文件本身没有歌名 / 歌手标签时，按文件名拆出 {歌名, 歌手}。
     * 酷狗音乐手机版原文件名是「歌手 - 歌名_SQ」，其余版本是「歌名 - 歌手」；拆不出返回 null。
     */
    static String[] titleArtistFromName(String variant, String fileName) {
        String base = MusicDecrypt.baseStem(fileName);
        int idx = base.lastIndexOf(" - ");
        if (idx <= 0 || idx + 3 >= base.length()) return null;
        String left = base.substring(0, idx).trim();
        String right = base.substring(idx + 3).trim();
        if (left.isEmpty() || right.isEmpty()) return null;
        if (variant != null && variant.contains("kugou_phone")) {
            String ti = right.replaceAll("(?i)_(sq|mq|hq|flac|ape|ogg)$", "").trim();
            if (ti.isEmpty()) return null;
            return new String[]{ti, left};
        }
        return new String[]{left, right};
    }

    private static String cleanTitle(String t) {
        if (t == null) return "";
        String s = t.trim();
        if ("未知歌曲".equals(s)) return "";
        return s;
    }

    private static String cleanArtist(String a) {
        if (a == null) return "";
        String s = a.trim();
        if ("未知歌手".equals(s) || "<unknown>".equalsIgnoreCase(s)) return "";
        return s;
    }

    /** 在线搜索封面图片字节（QQ 优先，iTunes 兜底），失败返回 null。 */
    static byte[] findCoverBytes(String title, String artist) {
        try {
            String t = cleanTitle(title);
            if (t.isEmpty()) return null;
            String url = OnlineApi.searchCover(t, cleanArtist(artist));
            if (url == null || url.trim().isEmpty()) return null;
            byte[] b = OnlineApi.getBytes(url.trim(), 7000, 12000, 3 * 1024 * 1024);
            if (b == null || b.length < 512) return null;
            if (OnlineApi.imageMime(b) == null) return null;
            return b;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 在线搜索歌词（带时间轴的标准 LRC），失败返回 null。 */
    static String findLyrics(String title, String artist) {
        try {
            String t = cleanTitle(title);
            if (t.isEmpty()) return null;
            OnlineApi.LyricResult r = LyricFetch.fetch(t, cleanArtist(artist));
            if (r == null || r.raw == null) return null;
            String lrc = r.raw.trim();
            if (lrc.isEmpty() || lrc.length() > 200 * 1024) return null;
            if (!lrc.contains("[") || !lrc.contains("]") || !lrc.matches("(?s).*\\[\\d{1,2}:\\d{2}.*")) return null;
            return lrc;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 后台补全已有本地文件（不阻塞调用方）。同一文件 30 分钟内只自动尝试一次，避免反复联网。 */
    static void enrichAsync(final Context ctx, final File file, final String title, final String artist,
                            final String album, final byte[] coverBytes, final String coverMime) {
        if (ctx == null || file == null || !file.exists() || !file.canWrite()) return;
        final String path = file.getAbsolutePath();
        if (!isEditable(path)) return;
        long now = System.currentTimeMillis();
        synchronized (LAST_TRY) {
            Long last = LAST_TRY.get(path);
            if (last != null && now - last < 30 * 60 * 1000L) return;
            LAST_TRY.put(path, now);
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    enrich(ctx, file, title, artist, album, coverBytes, coverMime);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /**
     * 同步补全：缺少封面就嵌入封面、缺少歌词就嵌入歌词（已有的不重复写）。
     * 写成功返回 true；都没缺 / 没搜到 / 写入失败返回 false。
     */
    static boolean enrich(Context ctx, File file, String title, String artist, String album,
                          byte[] coverBytes, String coverMime) {
        if (file == null || !file.exists() || !file.canWrite()) return false;
        final String path = file.getAbsolutePath();
        if (!isEditable(path)) return false;
        synchronized (BUSY) {
            if (BUSY.contains(path)) return false;
            BUSY.add(path);
        }
        File tmp = null;
        try {
            final boolean flac = isFlac(path);
            boolean hasCover = flac ? FlacTag.hasPicture(file) : Id3Tag.hasPicture(file);
            boolean hasLyr = flac ? FlacTag.hasLyrics(file) : Id3Tag.hasLyrics(file);
            if (hasCover && hasLyr) return false;

            String t = cleanTitle(title);
            String a = cleanArtist(artist);
            String al = album == null ? "" : album.trim();
            if (flac) {
                // 文件已有标签（部分酷狗手机版来源自带）优先拿来搜索
                String[] ex = FlacTag.read(file);
                if (t.isEmpty() && !ex[0].trim().isEmpty()) t = ex[0].trim();
                if (a.isEmpty() && !ex[1].trim().isEmpty()) a = cleanArtist(ex[1]);
                if (al.isEmpty() && !ex[2].trim().isEmpty()) al = ex[2].trim();
            }
            if (t.isEmpty()) return false;

            byte[] cover = hasCover ? null : coverBytes;
            if (!hasCover && (cover == null || cover.length == 0)) cover = findCoverBytes(t, a);
            String mime = null;
            if (cover != null && cover.length > 0) {
                mime = coverMime != null && !coverMime.isEmpty() ? coverMime : OnlineApi.imageMime(cover);
            } else {
                cover = null;
            }
            String lrc = hasLyr ? null : findLyrics(t, a);
            if (cover == null && lrc == null) return false;

            tmp = new File(file.getParentFile(), "." + file.getName() + ".fme");
            boolean ok = flac
                    ? FlacTag.write(file, tmp, t, a.isEmpty() ? null : a, al.isEmpty() ? null : al, new FlacTag.Extra(cover, mime, lrc))
                    : Id3Tag.write(file, tmp, t, a.isEmpty() ? null : a, al.isEmpty() ? null : al, cover, mime, lrc);
            if (!ok) return false;
            if (!replaceFile(tmp, file)) return false;
            tmp = null;
            try {
                if (ctx != null) {
                    MediaScannerConnection.scanFile(ctx.getApplicationContext(), new String[]{path}, null, null);
                }
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            if (tmp != null) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            synchronized (BUSY) {
                BUSY.remove(path);
            }
        }
    }

    private static boolean replaceFile(File tmp, File target) {
        try {
            if (tmp.renameTo(target)) return true;
        } catch (Throwable ignored) {
        }
        // 重命名失败：直接覆盖写回
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(tmp);
            out = new FileOutputStream(target, false);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }
}