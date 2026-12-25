package com.fastmusic.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 在线歌曲下载到本地 Music/FastMusic：API29+ 走 MediaStore，低版本写公共目录 + 媒体扫描；保存后由调用方重新扫描曲库。 */
final class Downloader {
    interface Callback {
        void onProgress(int percent); // -1 表示不确定进度

        void onDone(String displayName, String location);

        void onError(String msg);
    }

    private static final int MAX_TASKS = 6;
    private static final ExecutorService POOL = Executors.newFixedThreadPool(MAX_TASKS);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static final String DEFAULT_DIR = "Download/极速音乐";

    static String relativeDir(Prefs prefs) {
        String d = prefs == null ? DEFAULT_DIR : prefs.downloadDir();
        d = d.replace('\\', '/').replaceAll("/{2,}", "/");
        while (d.startsWith("/")) d = d.substring(1);
        while (d.endsWith("/") && d.length() > 1) d = d.substring(0, d.length() - 1);
        // 禁止 .. 越级与非法字符
        d = d.replace("..", "").replaceAll("[:*?\"<>|]", "_");
        if (d.isEmpty()) d = DEFAULT_DIR;
        return d;
    }

    static String displayDir(Context ctx, Prefs prefs) {
        String rel = relativeDir(prefs);
        try {
            return Environment.getExternalStorageDirectory().getAbsolutePath() + "/" + rel;
        } catch (Throwable e) {
            return "/storage/emulated/0/" + rel;
        }
    }

    private Downloader() {
    }

    static void download(final Context ctx, final Song s, final Callback cb) {
        download(ctx, s, s == null ? null : s.uri, cb);
    }

    /** 指定下载地址：调用方传入完整音源直链，避免误用官方试听片段。 */
    static void download(final Context ctx, final Song s, final String url, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        final String urlStr = url;
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    if (urlStr == null || urlStr.trim().isEmpty() || !urlStr.startsWith("http")) {
                        postError(cb, "这首歌没有可下载的在线地址");
                        return;
                    }
                    Prefs prefs = new Prefs(app);
                    final String relDir = relativeDir(prefs);
                    String name = buildName(prefs, s) + extOf(urlStr, s);
                    String mime = mimeOf(name);
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection) url.openConnection();
                    if (conn instanceof javax.net.ssl.HttpsURLConnection && Build.VERSION.SDK_INT < 21) {
                        try {
                            javax.net.ssl.SSLContext sc = javax.net.ssl.SSLContext.getInstance("TLSv1.2");
                            sc.init(null, null, null);
                            ((javax.net.ssl.HttpsURLConnection) conn).setSSLSocketFactory(sc.getSocketFactory());
                        } catch (Throwable ignored) {
                        }
                    }
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(20000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "FastMusic/0.0.13 (Android)");
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        postError(cb, "下载失败：HTTP " + code);
                        return;
                    }
                    long total = conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    try {
                        if (Build.VERSION.SDK_INT >= 29) {
                            downloadToMediaStore(app, in, name, mime, total, cb, relDir);
                        } else {
                            downloadToPublicDir(app, in, name, mime, total, cb, relDir);
                        }
                    } finally {
                        try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable e) {
                    Log.w("FastMusic", "download fail", e);
                    String m = e.getMessage();
                    postError(cb, "下载失败：" + (m == null ? e.getClass().getSimpleName() : m));
                } finally {
                    if (conn != null) try {
                        conn.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    private static void downloadToPublicDir(Context app, InputStream in, String name, String mime,
                                            long total, Callback cb, String relDir) throws Exception {
        File dir = new File(Environment.getExternalStorageDirectory(), relDir);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建 " + relDir + " 目录，请授予存储写入权限");
        File out = new File(dir, name);
        int n = 1;
        while (out.exists() && n < 100) { // 同名文件不覆盖，追加序号
            int dot = name.lastIndexOf('.');
            String alt = dot > 0 ? name.substring(0, dot) + "(" + n + ")" + name.substring(dot) : name + "(" + n + ")";
            out = new File(dir, alt);
            n++;
        }
        FileOutputStream fo = new FileOutputStream(out);
        try {
            copy(in, fo, total, cb);
            fo.flush();
        } finally {
            try {
                fo.close();
            } catch (Throwable ignored) {
            }
        }
        try {
            MediaScannerConnection.scanFile(app, new String[]{out.getAbsolutePath()}, new String[]{mime}, null);
        } catch (Throwable ignored) {
        }
        postDone(cb, out.getName(), relDir);
    }

    private static void downloadToMediaStore(Context app, InputStream in, String name, String mime,
                                             long total, Callback cb, String relDir) throws Exception {
        ContentResolver cr = app.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Audio.Media.MIME_TYPE, mime);
        v.put(MediaStore.Audio.Media.RELATIVE_PATH, relDir + "/");
        v.put(MediaStore.Audio.Media.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("媒体库插入失败");
        OutputStream os = null;
        try {
            os = cr.openOutputStream(uri);
            if (os == null) throw new Exception("无法写入媒体库");
            copy(in, os, total, cb);
            os.flush();
        } catch (Throwable e) {
            try {
                cr.delete(uri, null, null);
            } catch (Throwable ignored) {
            }
            throw e;
        } finally {
            if (os != null) try {
                os.close();
            } catch (Throwable ignored) {
            }
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Audio.Media.IS_PENDING, 0);
        try {
            cr.update(uri, done, null, null);
        } catch (Throwable ignored) {
        }
        postDone(cb, name, relDir);
    }

    private static void copy(InputStream in, OutputStream out, long total, Callback cb) throws Exception {
        byte[] buf = new byte[16384];
        long written = 0;
        int lastBucket = -100;
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            written += n;
            int pct = total > 0 ? (int) Math.min(100, written * 100 / total) : -1;
            int bucket = pct < 0 ? -1 : (pct == 100 ? 100 : pct / 5);
            if (bucket != lastBucket) {
                lastBucket = bucket;
                postProgress(cb, pct);
            }
        }
        out.flush();
    }

    private static void postProgress(final Callback cb, final int pct) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onProgress(pct);
            }
        });
    }

    private static void postDone(final Callback cb, final String name, final String loc) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onDone(name, loc);
            }
        });
    }

    private static void postError(final Callback cb, final String msg) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onError(msg);
            }
        });
    }

    private static String buildName(Prefs prefs, Song s) {
        String title = sanitize(s.titleText());
        String artist = sanitize(s.artistText());
        String sep = "-";
        int sp = prefs.nameSep();
        if (sp == 1) sep = "_";
        else if (sp == 2) sep = " ";
        int style = prefs.nameStyle();
        String name;
        if (style == 1) name = artist + sep + title;
        else if (style == 2) name = title;
        else name = title + sep + artist;
        if (name.length() > 120) name = name.substring(0, 120);
        return name;
    }

    private static String sanitize(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
    }

    private static String extOf(String url, Song s) {
        try {
            String path = url;
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            int dot = path.lastIndexOf('.');
            if (dot > 0 && path.length() - dot <= 5) {
                String ext = path.substring(dot).toLowerCase(Locale.US);
                if (ext.matches("\\.(m4a|mp3|aac|flac|wav|ogg|mp4)")) return ext;
            }
        } catch (Throwable ignored) {
        }
        return s != null && s.mime != null && s.mime.contains("mpeg") ? ".mp3" : ".m4a";
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".flac")) return "audio/flac";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".ogg")) return "audio/ogg";
        return "audio/mp4";
    }
}