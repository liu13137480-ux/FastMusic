package com.fastmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 封面读取：内嵌专辑图，内存缓存 + 后台线程加载。 */
final class CoverLoader {
    interface Callback {
        void onCover(Song s, Bitmap b);
    }

    // 封面缓存按可用堆内存动态放大（至少 24MB），避免方格快速滚动时反复淘汰重解码造成闪烁
    private static int cacheKb() {
        try {
            int max = (int) (Runtime.getRuntime().maxMemory() / 1024L);
            return Math.max(24 * 1024, max / 3);
        } catch (Throwable e) {
            return 24 * 1024;
        }
    }

    private static final LruCache<Long, Bitmap> CACHE = new LruCache<Long, Bitmap>(cacheKb()) {
        @Override
        protected int sizeOf(Long key, Bitmap value) {
            return value == null ? 0 : value.getByteCount() / 1024;
        }
    };
    // 第六十五轮：二级列表行封面单独用小图缓存（约 160~220px），不污染播放页的大图缓存
    private static final LruCache<Long, Bitmap> THUMB_CACHE = new LruCache<Long, Bitmap>(thumbCacheKb()) {
        @Override
        protected int sizeOf(Long key, Bitmap value) {
            return value == null ? 0 : value.getByteCount() / 1024;
        }
    };
    private static final java.util.HashMap<Long, java.util.ArrayList<Callback>> WAITERS =
            new java.util.HashMap<>();
    private static final java.util.HashMap<Long, java.util.ArrayList<Callback>> WAITERS_THUMB =
            new java.util.HashMap<>();
    private static final java.util.HashSet<Long> NO_COVER = new java.util.HashSet<>();
    private static final java.util.HashSet<Long> NO_COVER_THUMB = new java.util.HashSet<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static int thumbGen = 0;

    private static int thumbCacheKb() {
        try {
            int max = (int) (Runtime.getRuntime().maxMemory() / 1024L);
            return Math.max(8 * 1024, max / 10);
        } catch (Throwable e) {
            return 8 * 1024;
        }
    }

    private CoverLoader() {
    }

    static Bitmap peek(long id) {
        try {
            return CACHE.get(id);
        } catch (Throwable e) {
            return null;
        }
    }

    static Bitmap peekThumb(long id) {
        try {
            return THUMB_CACHE.get(id);
        } catch (Throwable e) {
            return null;
        }
    }

    /** 切换列表/翻页时调用：使旧页面仍在排队的行封面任务直接作废，不再下载和解码。 */
    static void cancelThumbPending() {
        synchronized (WAITERS_THUMB) {
            thumbGen++;
            WAITERS_THUMB.clear();
        }
    }

    /** 二级列表行封面：按实际显示尺寸解码的小图（约 160~220px），只给已构建的可见附近行加载。 */
    static void loadThumbAsync(final Context ctx, final Song s, final int maxSizePx, final Callback cb) {
        if (s == null) {
            if (cb != null) cb.onCover(null, null);
            return;
        }
        final Bitmap cached = peekThumb(s.id);
        if (cached != null) {
            if (cb != null) cb.onCover(s, cached);
            return;
        }
        final long id = s.id;
        synchronized (NO_COVER_THUMB) {
            if (NO_COVER_THUMB.contains(id)) {
                if (cb != null) cb.onCover(s, null);
                return;
            }
        }
        final int myGen;
        synchronized (WAITERS_THUMB) {
            java.util.ArrayList<Callback> list = WAITERS_THUMB.get(id);
            if (list != null) {
                if (cb != null) list.add(cb);
                return;
            }
            myGen = thumbGen;
            list = new java.util.ArrayList<>();
            if (cb != null) list.add(cb);
            WAITERS_THUMB.put(id, list);
        }
        final Context app = ctx.getApplicationContext();
        final int maxSize = Math.max(96, Math.min(240, maxSizePx <= 0 ? 200 : maxSizePx));
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                synchronized (WAITERS_THUMB) {
                    if (myGen != thumbGen) return;
                }
                final Bitmap bm = loadThumb(app, s, maxSize);
                synchronized (WAITERS_THUMB) {
                    if (myGen != thumbGen) return;
                    if (bm == null) {
                        synchronized (NO_COVER_THUMB) {
                            NO_COVER_THUMB.add(id);
                        }
                    }
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        java.util.ArrayList<Callback> list;
                        synchronized (WAITERS_THUMB) {
                            if (myGen != thumbGen) return;
                            list = WAITERS_THUMB.remove(id);
                        }
                        if (list != null) {
                            for (Callback c : list) c.onCover(s, bm);
                        }
                    }
                });
            }
        });
    }

    /** 小图加载：在线歌曲只下载封面原图并按小尺寸解码；本地歌曲优先读内嵌图小尺寸解码，缺失再走原逻辑。 */
    private static Bitmap loadThumb(Context ctx, Song s, int maxSize) {
        if (s.online) {
            // 先试歌曲自带封面；为空或下载失败时沿用原逻辑按歌名/歌手搜封面兜底，避免平台歌单整页无封面
            String url = s.coverUrl == null ? null : s.coverUrl.trim();
            if (url != null && !url.isEmpty()) {
                byte[] data = fetchCoverData(ctx, url);
                if (data != null && data.length > 0) {
                    Bitmap bm = decodeScaled(data, maxSize);
                    if (bm != null) {
                        THUMB_CACHE.put(s.id, bm);
                        return bm;
                    }
                }
            }
            String remote = resolveRemoteCover(ctx, s);
            if (remote != null && !remote.trim().isEmpty()) {
                byte[] data = fetchCoverData(ctx, remote);
                if (data != null && data.length > 0) {
                    Bitmap bm = decodeScaled(data, maxSize);
                    if (bm != null) {
                        THUMB_CACHE.put(s.id, bm);
                        return bm;
                    }
                }
            }
            return null;
        }
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(ctx.getApplicationContext(), Uri.parse(s.uri));
            byte[] art = mmr.getEmbeddedPicture();
            if (art != null && art.length > 0) {
                Bitmap bm = decodeScaled(art, maxSize);
                if (bm != null) {
                    THUMB_CACHE.put(s.id, bm);
                    return bm;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (mmr != null) try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
        // 没有内嵌封面时保持原有兜底（在线搜索封面 / 补歌词），仅本地缺失封面歌曲走这里
        Bitmap full = load(ctx, s);
        if (full != null) THUMB_CACHE.put(s.id, full);
        return full;
    }

    static void put(long id, Bitmap b) {
        if (b != null) CACHE.put(id, b);
    }

    /** 同步读取（后台线程用）。本地歌曲没有内嵌封面时，用歌名+歌手从在线音源拉取封面并持久化映射。 */
    static Bitmap load(Context ctx, Song s) {
        Bitmap cached = peek(s.id);
        if (cached != null) return cached;
        if (s.online) {
            Bitmap bm = loadOnline(ctx, s);
            if (bm != null) return bm;
            String url = resolveRemoteCover(ctx, s);
            if (url != null) return downloadBitmap(ctx, url, s.id, 720);
            return null;
        }
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(ctx.getApplicationContext(), Uri.parse(s.uri));
            byte[] art = mmr.getEmbeddedPicture();
            if (art != null && art.length > 0) {
                Bitmap bm = decodeScaled(art, 480);
                if (bm != null) {
                    CACHE.put(s.id, bm);
                    // 已有内嵌封面：后台检查是否缺歌词，缺就搜歌词嵌入（不缺直接返回，不发请求）
                    enrichLocalIfNeeded(ctx, s, null, null);
                    return bm;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (mmr != null) try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
        // 内嵌封面缺失或解码失败：从音源搜索封面
        String url = resolveRemoteCover(ctx, s);
        if (url != null) {
            byte[] data = fetchCoverData(ctx, url);
            if (data != null && data.length > 0) {
                // 搜到的封面直接嵌进文件（仅 下载/极速音乐/ 里的 FLAC / MP3，后台执行），同时补歌词
                enrichLocalIfNeeded(ctx, s, data, OnlineApi.imageMime(data));
                Bitmap bm = decodeScaled(data, 720);
                if (bm != null) {
                    CACHE.put(s.id, bm);
                    return bm;
                }
            }
        } else {
            // 没搜到封面也试着补歌词
            enrichLocalIfNeeded(ctx, s, null, null);
        }
        return null;
    }

    /** 本地文件在解密输出目录且是 FLAC/MP3 时，后台把缺的封面 / 歌词嵌入文件。 */
    private static void enrichLocalIfNeeded(Context ctx, Song s, byte[] cover, String mime) {
        try {
            if (s.path == null || s.path.isEmpty()) return;
            if (!AutoTag.inOutputDir(s.path) || !AutoTag.isEditable(s.path)) return;
            AutoTag.enrichAsync(ctx.getApplicationContext(), new java.io.File(s.path), s.title, s.artist, s.album, cover, mime);
        } catch (Throwable ignored) {
        }
    }

    private static Bitmap decodeScaled(byte[] data, int maxSize) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            int max = Math.max(bounds.outWidth, bounds.outHeight);
            while (max / sample > maxSize) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Throwable e) {
            return null;
        }
    }

    /** 在线歌曲封面：下载封面图（600x600 左右），带采样解码与内存缓存。 */
    private static Bitmap loadOnline(Context ctx, Song s) {
        if (s.coverUrl == null || s.coverUrl.trim().isEmpty()) return null;
        return downloadBitmap(ctx, s.coverUrl, s.id, 720);
    }

    /** 音源封面地址缓存：本地歌曲第一次拉到后记住 URL，下次启动直接下载，不再重复搜索。 */
    private static String resolveRemoteCover(Context ctx, Song s) {
        try {
            android.content.SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences("fastmusic_cover_urls", Context.MODE_PRIVATE);
            String key = String.valueOf(s.id);
            String saved = sp.getString(key, "");
            if (saved != null && !saved.trim().isEmpty()) return saved;
            String url = OnlineApi.searchCover(s.titleText(), s.artistText());
            if (url != null && !url.trim().isEmpty()) {
                sp.edit().putString(key, url.trim()).apply();
                return url.trim();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 下载（或读缓存）封面原始字节。 */
    private static byte[] fetchCoverData(Context ctx, String coverUrl) {
        if (coverUrl == null || coverUrl.trim().isEmpty()) return null;
        byte[] data = OnlineCache.readCover(ctx, coverUrl);
        if (data != null && data.length > 0) return data;
        java.net.HttpURLConnection conn = null;
        try {
            java.net.URL url = new java.net.URL(coverUrl);
            conn = (java.net.HttpURLConnection) url.openConnection();
            if (conn instanceof javax.net.ssl.HttpsURLConnection && android.os.Build.VERSION.SDK_INT < 21) {
                try {
                    javax.net.ssl.SSLContext sc = javax.net.ssl.SSLContext.getInstance("TLSv1.2");
                    sc.init(null, null, null);
                    ((javax.net.ssl.HttpsURLConnection) conn).setSSLSocketFactory(sc.getSocketFactory());
                } catch (Throwable ignored) {
                }
            }
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "FastMusic/0.0.46 (Android)");
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) return null;
            java.io.InputStream in = conn.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            data = bo.toByteArray();
            if (data.length == 0) return null;
            OnlineCache.writeCover(ctx, coverUrl, data);
            return data;
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Bitmap downloadBitmap(Context ctx, String coverUrl, long id, int maxSize) {
        if (coverUrl == null || coverUrl.trim().isEmpty()) return null;
        byte[] data = fetchCoverData(ctx, coverUrl);
        if (data == null || data.length == 0) return null;
        Bitmap bm = decodeScaled(data, maxSize);
        if (bm != null) CACHE.put(id, bm);
        return bm;
    }

    static void loadAsync(final Context ctx, final Song s, final Callback cb) {
        final Bitmap cached = peek(s.id);
        if (cached != null) {
            cb.onCover(s, cached);
            return;
        }
        final long id = s.id;
        final boolean knownNone;
        synchronized (NO_COVER) {
            knownNone = NO_COVER.contains(id);
        }
        if (knownNone) {
            cb.onCover(s, null);
            return;
        }
        synchronized (WAITERS) {
            java.util.ArrayList<Callback> list = WAITERS.get(id);
            if (list != null) {
                // 同一首歌已在线加载：合并等待，避免重复排队
                list.add(cb);
                return;
            }
            list = new java.util.ArrayList<>();
            list.add(cb);
            WAITERS.put(id, list);
        }
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bm = load(app, s);
                if (bm == null) {
                    synchronized (NO_COVER) {
                        NO_COVER.add(id);
                    }
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        java.util.ArrayList<Callback> list;
                        synchronized (WAITERS) {
                            list = WAITERS.remove(id);
                        }
                        if (list != null) {
                            for (Callback c : list) c.onCover(s, bm);
                        }
                    }
                });
            }
        });
    }
}