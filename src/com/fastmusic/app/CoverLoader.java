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
    private static final java.util.HashMap<Long, java.util.ArrayList<Callback>> WAITERS =
            new java.util.HashMap<>();
    private static final java.util.HashSet<Long> NO_COVER = new java.util.HashSet<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CoverLoader() {
    }

    static Bitmap peek(long id) {
        try {
            return CACHE.get(id);
        } catch (Throwable e) {
            return null;
        }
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
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(art, 0, art.length, opts);
                int sample = 1;
                int max = Math.max(opts.outWidth, opts.outHeight);
                while (max / sample > 480) sample *= 2;
                opts.inJustDecodeBounds = false;
                opts.inSampleSize = sample;
                Bitmap bm = BitmapFactory.decodeByteArray(art, 0, art.length, opts);
                if (bm != null) {
                    CACHE.put(s.id, bm);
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
            Bitmap bm = downloadBitmap(ctx, url, s.id, 720);
            if (bm != null) return bm;
        }
        return null;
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

    private static Bitmap downloadBitmap(Context ctx, String coverUrl, long id, int maxSize) {
        if (coverUrl == null || coverUrl.trim().isEmpty()) return null;
        byte[] data = OnlineCache.readCover(ctx, coverUrl);
        if (data == null || data.length == 0) {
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
                conn.setRequestProperty("User-Agent", "FastMusic/0.0.13 (Android)");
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
            } catch (Throwable e) {
                return null;
            } finally {
                if (conn != null) try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            int max = Math.max(bounds.outWidth, bounds.outHeight);
            while (max / sample > maxSize) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (bm != null) CACHE.put(id, bm);
            return bm;
        } catch (Throwable e) {
            return null;
        }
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