package com.fastmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 在线播放统一缓存：歌曲音频（含 HLS 分段）、封面、歌词。
 * 容量上限由设置里的「缓存空间」控制（1~100GB，默认 5GB），满了自动优先删除最不常听的歌。
 */
final class OnlineCache {
    static final long GB = 1024L * 1024L * 1024L;
    private static final String STATS = "fastmusic_cache_stats";
    private static final ExecutorService TRIM = Executors.newSingleThreadExecutor();
    private static volatile boolean trimming = false;

    private OnlineCache() {
    }

    private static volatile File ROOT_CACHE;
    private static volatile File AUDIO_DIR_CACHE;

    private static File root(Context ctx) {
        File cached = ROOT_CACHE;
        if (cached != null) return cached;
        File base = null;
        try {
            base = ctx.getApplicationContext().getExternalFilesDir("OnlineCache");
        } catch (Throwable ignored) {
        }
        if (base == null) base = new File(ctx.getApplicationContext().getFilesDir(), "online_cache");
        if (!base.exists()) base.mkdirs();
        ROOT_CACHE = base;
        return base;
    }

    private static File sub(Context ctx, String name) {
        File d = new File(root(ctx), name);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 第六十五轮：audioDir 结果缓存，恢复列表时每首歌都要查缓存，避免反复 exists/mkdirs 系统调用。 */
    static File audioDir(Context ctx) {
        File d = AUDIO_DIR_CACHE;
        if (d != null) return d;
        d = sub(ctx, "audio");
        AUDIO_DIR_CACHE = d;
        return d;
    }

    static File hlsDir(Context ctx) {
        return sub(ctx, "hls");
    }

    static File coverDir(Context ctx) {
        return sub(ctx, "cover");
    }

    static File lyricDir(Context ctx) {
        return sub(ctx, "lyric");
    }

    static String md5(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest((raw == null ? "" : raw).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable e) {
            return Integer.toHexString(raw == null ? 0 : raw.hashCode());
        }
    }

    /** 同一首歌稳定 key：按歌名+歌手；不依赖会过期的播放地址。 */
    static String audioKey(Song s) {
        if (s == null) return "unknown";
        return md5("online:" + s.titleText() + "|" + s.artistText());
    }

    static File audioFile(Context ctx, Song s) {
        return new File(audioDir(ctx), audioKey(s) + ".audio");
    }

    /** 已完整缓存的音频文件（只读判断，不写盘；LRU 时间戳在真正播放命中时由 PlaybackService 更新）。 */
    static File cachedAudio(Context ctx, Song s) {
        try {
            File f = audioFile(ctx, s);
            if (f.exists() && f.isFile() && f.length() > 0) return f;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 播放命中整曲缓存时更新访问时间（后台线程调用，切换页面/恢复列表时不再每首写盘）。 */
    static void touchCached(File f) {
        try {
            if (f != null && f.exists()) f.setLastModified(System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
    }

    static void touchPlay(Context ctx, Song s) {
        try {
            String key = audioKey(s);
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(STATS, Context.MODE_PRIVATE);
            int n = sp.getInt("plays_" + key, 0);
            if (n < 100000) n++;
            sp.edit().putInt("plays_" + key, n).putLong("last_" + key, System.currentTimeMillis()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 第五十四轮：清除某首歌的整曲音频与 HLS 缓存（手动切换播放音质后避免继续命中旧码率缓存）。 */
    static void clearSongCache(Context ctx, Song s) {
        if (ctx == null || s == null) return;
        try {
            String key = audioKey(s);
            File af = new File(audioDir(ctx), key + ".audio");
            if (af.exists()) af.delete();
            File pf = new File(audioDir(ctx), key + ".part");
            if (pf.exists()) pf.delete();
            File of = new File(audioDir(ctx), key + ".owner");
            if (of.exists()) of.delete();
            deleteRecursive(new File(hlsDir(ctx), key));
        } catch (Throwable ignored) {
        }
    }

    // 第六十一轮：整曲缓存的来源标记（手动锁定的音源标识），用于判断已有整曲缓存是否来自锁定音源
    static boolean cacheOwnedBy(Context ctx, Song s, String tag) {
        if (ctx == null || s == null || tag == null || tag.isEmpty()) return false;
        try {
            File f = new File(audioDir(ctx), audioKey(s) + ".owner");
            if (!f.exists() || f.length() <= 0) return false;
            byte[] d = readAll(f);
            return d != null && tag.equals(new String(d, "UTF-8"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void setCacheOwner(Context ctx, Song s, String tag) {
        if (ctx == null || s == null) return;
        try {
            File f = new File(audioDir(ctx), audioKey(s) + ".owner");
            writeAtomic(f, (tag == null ? "" : tag).getBytes("UTF-8"));
        } catch (Throwable ignored) {
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] list = f.listFiles();
        if (list != null) {
            for (File c : list) deleteRecursive(c);
        }
        f.delete();
    }

    /**
     * 把在线直链包装成本地缓存代理地址；已完整缓存的歌曲直接返回本地文件 URI。
     * HLS（.m3u8）走分片缓存代理，mp3/flac 等走边播边写缓存代理。
     */
    static String preparePlay(Context ctx, Song s, String upstreamUrl) {
        if (ctx == null || s == null || upstreamUrl == null || upstreamUrl.trim().isEmpty()) return upstreamUrl;
        CacheProxy.attach(ctx);
        touchPlay(ctx, s);
        trimAsync(ctx);
        String u = upstreamUrl.trim();
        if (u.toLowerCase(Locale.ROOT).contains(".m3u8")) {
            return CacheProxy.hlsUrl(ctx, s, u);
        }
        File cached = cachedAudio(ctx, s);
        if (cached != null) return Uri.fromFile(cached).toString();
        return CacheProxy.audioUrl(ctx, s, u);
    }

    // ==================== 封面 / 歌词缓存 ====================

    static byte[] readCover(Context ctx, String url) {
        if (ctx == null || url == null || url.trim().isEmpty()) return null;
        try {
            File f = new File(coverDir(ctx), md5(url) + ".img");
            if (!f.exists() || f.length() <= 0) return null;
            f.setLastModified(System.currentTimeMillis());
            byte[] data = readAll(f);
            return (data != null && data.length > 0) ? data : null;
        } catch (Throwable e) {
            return null;
        }
    }

    static void writeCover(Context ctx, String url, byte[] data) {
        if (ctx == null || url == null || url.trim().isEmpty() || data == null || data.length == 0) return;
        try {
            File f = new File(coverDir(ctx), md5(url) + ".img");
            writeAtomic(f, data);
            trimAsync(ctx);
        } catch (Throwable ignored) {
        }
    }

    static String readLyric(Context ctx, String key) {
        if (ctx == null || key == null || key.trim().isEmpty()) return null;
        try {
            File f = new File(lyricDir(ctx), key + ".lrc");
            if (!f.exists() || f.length() <= 0) return null;
            f.setLastModified(System.currentTimeMillis());
            byte[] data = readAll(f);
            return data == null ? null : new String(data, "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }

    static void writeLyric(Context ctx, String key, String lrc) {
        if (ctx == null || key == null || key.trim().isEmpty() || lrc == null || lrc.trim().isEmpty()) return;
        try {
            File f = new File(lyricDir(ctx), key + ".lrc");
            writeAtomic(f, lrc.getBytes("UTF-8"));
            trimAsync(ctx);
        } catch (Throwable ignored) {
        }
    }

    // ==================== 容量统计与自动清理 ====================

    static long usedBytes(Context ctx) {
        return totalSize(root(ctx));
    }

    private static long totalSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0;
        File[] list = f.listFiles();
        if (list != null) for (File c : list) n += totalSize(c);
        return n;
    }

    private static void listFiles(File dir, List<File> out) {
        if (dir == null || !dir.exists()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) listFiles(f, out);
            else out.add(f);
        }
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] data = new byte[(int) Math.min(Integer.MAX_VALUE, f.length())];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n <= 0) break;
                off += n;
            }
            return data;
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void writeAtomic(File f, byte[] data) throws Exception {
        File tmp = new File(f.getAbsolutePath() + ".tmp");
        FileOutputStream fo = new FileOutputStream(tmp);
        try {
            fo.write(data);
            fo.flush();
        } finally {
            try {
                fo.close();
            } catch (Throwable ignored) {
            }
        }
        if (f.exists()) f.delete();
        if (!tmp.renameTo(f)) {
            // rename 失败时退化为直接写
            FileOutputStream f2 = new FileOutputStream(f);
            try {
                f2.write(data);
                f2.flush();
            } finally {
                try {
                    f2.close();
                } catch (Throwable ignored) {
                }
            }
            tmp.delete();
        }
    }

    static void trimAsync(final Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        try {
            TRIM.execute(new Runnable() {
                @Override
                public void run() {
                    enforceLimit(app);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static synchronized void enforceLimit(Context ctx) {
        if (trimming) return;
        trimming = true;
        try {
            File root = root(ctx);
            long cap = new Prefs(ctx).onlineCacheGb() * GB;
            if (cap <= 0) return;
            List<File> all = new ArrayList<>();
            listFiles(root, all);
            long total = 0;
            for (File f : all) total += f.length();
            if (total <= cap) return;

            final SharedPreferences stats = ctx.getSharedPreferences(STATS, Context.MODE_PRIVATE);
            List<File> audio = new ArrayList<>();
            List<File> others = new ArrayList<>();
            for (File f : all) {
                String name = f.getName();
                if (name.endsWith(".part") || name.endsWith(".tmp")) {
                    // 残留的半成品先清理
                    long len = f.length();
                    if (f.delete()) total -= len;
                    continue;
                }
                if (name.endsWith(".audio") && f.getParentFile() != null
                        && "audio".equals(f.getParentFile().getName())) {
                    audio.add(f);
                } else {
                    others.add(f);
                }
            }

            // 1) 歌曲：播放次数少的优先删除，同次数最早使用的先删
            Collections.sort(audio, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    int pa = plays(stats, a.getName());
                    int pb = plays(stats, b.getName());
                    if (pa != pb) return pa < pb ? -1 : 1;
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            long target = cap - Math.min(cap / 20, 256L * 1024L * 1024L); // 清到约 95%，留余量
            for (File f : audio) {
                if (total <= target) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }

            // 2) 歌曲清完仍超限：按最近使用时间清理 HLS 分段 / 封面 / 歌词
            if (total > target) {
                Collections.sort(others, new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return Long.compare(a.lastModified(), b.lastModified());
                    }
                });
                for (File f : others) {
                    if (total <= target) break;
                    long len = f.length();
                    if (f.delete()) total -= len;
                }
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "online cache trim fail", e);
        } finally {
            trimming = false;
        }
    }

    private static int plays(SharedPreferences sp, String name) {
        String key = name;
        if (key.endsWith(".audio")) key = key.substring(0, key.length() - 6);
        return sp == null ? 0 : sp.getInt("plays_" + key, 0);
    }
}