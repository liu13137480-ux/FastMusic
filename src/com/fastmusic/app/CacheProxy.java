package com.fastmusic.app;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本机 127.0.0.1 缓存代理：
 * - /a：普通在线音频（mp3/flac 等）边播边写入完整缓存，下次直接读本地文件；
 * - /h：HLS（m3u8）播放列表重写到本机代理，分片边播边缓存，下次直接从本地分片读取。
 */
final class CacheProxy {
    private static final String TAG = "FastMusicCache";
    private static final String UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    private static ServerSocket server;
    private static int port;
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    private CacheProxy() {
    }

    private static synchronized void ensureServer() throws Exception {
        if (server != null && !server.isClosed()) return;
        ServerSocket ss = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        server = ss;
        port = ss.getLocalPort();
        Log.d(TAG, "proxy started port=" + port);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop(ss);
            }
        }, "fm-cache-proxy");
        t.setDaemon(true);
        t.start();
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Throwable e) {
            return s == null ? "" : s;
        }
    }

    static String audioUrl(Context ctx, Song s, String upstream) {
        try {
            ensureServer();
            return "http://127.0.0.1:" + port + "/a?k=" + OnlineCache.audioKey(s) + "&u=" + enc(upstream);
        } catch (Throwable e) {
            Log.w(TAG, "start proxy fail", e);
            return upstream;
        }
    }

    static String hlsUrl(Context ctx, Song s, String upstream) {
        try {
            ensureServer();
            return "http://127.0.0.1:" + port + "/h?k=" + OnlineCache.audioKey(s) + "&u=" + enc(upstream);
        } catch (Throwable e) {
            Log.w(TAG, "start proxy fail", e);
            return upstream;
        }
    }

    private static String hlsChildUrl(String key, String upstream) {
        return "http://127.0.0.1:" + port + "/h?k=" + key + "&u=" + enc(upstream);
    }

    private static void acceptLoop(ServerSocket ss) {
        while (ss != null && !ss.isClosed()) {
            try {
                final Socket sock = ss.accept();
                POOL.execute(new Runnable() {
                    @Override
                    public void run() {
                        handle(sock);
                    }
                });
            } catch (Throwable e) {
                if (ss != null && ss.isClosed()) break;
            }
        }
    }

    private static void handle(Socket sock) {
        try {
            sock.setSoTimeout(30000);
            BufferedReader br = new BufferedReader(new InputStreamReader(sock.getInputStream(), "ISO-8859-1"));
            String reqLine = br.readLine();
            if (reqLine == null || reqLine.trim().isEmpty()) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String target = parts[1];
            HashMap<String, String> headers = new HashMap<>();
            String line;
            while ((line = br.readLine()) != null && !line.isEmpty()) {
                int c = line.indexOf(':');
                if (c > 0) headers.put(line.substring(0, c).trim().toLowerCase(Locale.ROOT), line.substring(c + 1).trim());
            }
            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) {
                path = target.substring(0, q);
                query = target.substring(q + 1);
            }
            Map<String, String> ps = parseQuery(query);
            String key = ps.get("k");
            String u = ps.get("u");
            if (key == null) key = "unknown";
            if (u == null || !u.startsWith("http")) {
                sendError(sock, 400, "bad url");
                return;
            }
            Context ctx = currentApp();
            if (ctx == null) {
                sendError(sock, 500, "no context");
                return;
            }
            if ("HEAD".equalsIgnoreCase(method)) {
                sendError(sock, 200, "");
                return;
            }
            Log.d(TAG, "req " + path + " key=" + key + " u=" + (u == null ? "" : u.substring(0, Math.min(120, u.length()))));
            if ("/a".equals(path)) {
                handleAudio(sock, ctx, key, u, headers);
            } else if ("/h".equals(path)) {
                handleHls(sock, ctx, key, u, headers);
            } else {
                sendError(sock, 404, "not found");
            }
        } catch (Throwable e) {
            Log.w(TAG, "proxy handle fail", e);
        } finally {
            try {
                sock.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Context appContext;

    static void attach(Context ctx) {
        if (ctx != null) appContext = ctx.getApplicationContext();
    }

    private static Context currentApp() {
        return appContext;
    }

    private static Map<String, String> parseQuery(String q) {
        HashMap<String, String> map = new HashMap<>();
        if (q == null || q.isEmpty()) return map;
        String[] arr = q.split("&");
        for (String kv : arr) {
            int i = kv.indexOf('=');
            if (i <= 0) continue;
            try {
                String k = URLDecoder.decode(kv.substring(0, i), "UTF-8");
                String v = URLDecoder.decode(kv.substring(i + 1), "UTF-8");
                map.put(k, v);
            } catch (Throwable ignored) {
            }
        }
        return map;
    }

    private static void sendError(Socket sock, int code, String msg) {
        try {
            OutputStream out = sock.getOutputStream();
            String body = msg == null ? "" : msg;
            String head = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : "Error") + "\r\n"
                    + "Content-Type: text/plain; charset=utf-8\r\n"
                    + "Content-Length: " + body.getBytes("UTF-8").length + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes("ISO-8859-1"));
            out.write(body.getBytes("UTF-8"));
            out.flush();
        } catch (Throwable ignored) {
        }
    }

    private static void writeHead(OutputStream out, String status, String contentType,
                                  long contentLength, String contentRange, boolean acceptRanges) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append("\r\n");
        sb.append("Content-Type: ").append(contentType == null ? "application/octet-stream" : contentType).append("\r\n");
        if (contentLength >= 0) sb.append("Content-Length: ").append(contentLength).append("\r\n");
        if (contentRange != null && !contentRange.isEmpty()) sb.append("Content-Range: ").append(contentRange).append("\r\n");
        if (acceptRanges) sb.append("Accept-Ranges: bytes\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes("ISO-8859-1"));
    }

    // ==================== 普通音频：边播边缓存 ====================

    private static void handleAudio(Socket sock, Context ctx, String key, String upstream, Map<String, String> headers) throws Exception {
        File finalFile = new File(OnlineCache.audioDir(ctx), key + ".audio");
        if (finalFile.exists() && finalFile.length() > 0) {
            finalFile.setLastModified(System.currentTimeMillis());
            serveLocal(sock, finalFile, "audio/mpeg", headers.get("range"));
            return;
        }
        String range = headers.get("range");
        HttpURLConnection conn = null;
        InputStream in = null;
        OutputStream out = null;
        FileOutputStream cacheOut = null;
        File part = new File(OnlineCache.audioDir(ctx), key + ".part");
        try {
            conn = (HttpURLConnection) new URL(upstream).openConnection();
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(25000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (range != null && !range.isEmpty()) conn.setRequestProperty("Range", range);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) {
                sendError(sock, 502, "upstream " + code);
                return;
            }
            long start = 0;
            long totalLen = -1;
            String cr = conn.getHeaderField("Content-Range");
            if (cr != null) {
                try {
                    int slash = cr.indexOf('/');
                    if (slash > 0) totalLen = Long.parseLong(cr.substring(slash + 1).trim());
                } catch (Throwable ignored) {
                }
                long[] rg = parseRange(range, totalLen);
                if (rg != null) start = rg[0];
            } else if (code == 200) {
                long cl = conn.getContentLengthLong();
                if (cl > 0) totalLen = cl;
                if (range != null) {
                    long[] rg = parseRange(range, totalLen);
                    if (rg != null) start = rg[0];
                }
            }
            String contentType = conn.getContentType();
            if (contentType == null || contentType.trim().isEmpty()) contentType = "audio/mpeg";
            long respLen = conn.getContentLengthLong();
            String respCr = conn.getHeaderField("Content-Range");
            if (respCr == null && range != null && totalLen > 0) {
                long[] rg = parseRange(range, totalLen);
                if (rg != null) {
                    long e = rg[1] < 0 ? totalLen - 1 : rg[1];
                    respCr = "bytes " + rg[0] + "-" + Math.min(e, totalLen - 1) + "/" + totalLen;
                }
            }
            out = sock.getOutputStream();
            boolean partial = (range != null) || code == 206 || respCr != null;
            writeHead(out, partial ? "206 Partial Content" : "200 OK", contentType,
                    respLen, respCr, true);

            // 仅在顺序播放时写缓存：从 0 开始重建 part，或从已有 part 末尾继续追加
            if (start == 0) {
                try {
                    cacheOut = new FileOutputStream(part, false);
                } catch (Throwable ignored) {
                    cacheOut = null;
                }
            } else if (part.exists() && part.length() == start) {
                try {
                    cacheOut = new FileOutputStream(part, true);
                } catch (Throwable ignored) {
                    cacheOut = null;
                }
            }

            in = conn.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (cacheOut != null) {
                    try {
                        cacheOut.write(buf, 0, n);
                    } catch (Throwable ignored) {
                    }
                }
            }
            out.flush();
            if (cacheOut != null) {
                try {
                    cacheOut.flush();
                    cacheOut.close();
                } catch (Throwable ignored) {
                }
                cacheOut = null;
                if (totalLen > 0 && part.exists() && part.length() >= totalLen) {
                    if (finalFile.exists()) finalFile.delete();
                    if (part.renameTo(finalFile)) {
                        finalFile.setLastModified(System.currentTimeMillis());
                        OnlineCache.trimAsync(ctx);
                    }
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "audio proxy fail " + e);
        } finally {
            if (cacheOut != null) try {
                cacheOut.close();
            } catch (Throwable ignored) {
            }
            if (in != null) try {
                in.close();
            } catch (Throwable ignored) {
            }
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    // ==================== HLS：播放列表重写 + 分片缓存 ====================

    private static void handleHls(Socket sock, Context ctx, String key, String upstream, Map<String, String> headers) throws Exception {
        String cleanPath = upstream;
        int q = cleanPath.indexOf('?');
        if (q >= 0) cleanPath = cleanPath.substring(0, q);
        boolean isPlaylist = cleanPath.toLowerCase(Locale.ROOT).endsWith(".m3u8");
        if (!isPlaylist) {
            File dir = new File(OnlineCache.hlsDir(ctx), key);
            if (!dir.exists()) dir.mkdirs();
            File cached = new File(dir, hlsFileName(upstream));
            if (cached.exists() && cached.length() > 0) {
                cached.setLastModified(System.currentTimeMillis());
                serveLocal(sock, cached, guessMime(upstream), headers.get("range"));
                return;
            }
        }
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fo = null;
        File part = null;
        File target = null;
        try {
            conn = (HttpURLConnection) new URL(upstream).openConnection();
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            String range = headers.get("range");
            if (range != null && !range.isEmpty()) conn.setRequestProperty("Range", range);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) {
                sendError(sock, 502, "upstream " + code);
                return;
            }
            in = conn.getInputStream();
            String ct = conn.getContentType();
            OutputStream out = sock.getOutputStream();
            if (isPlaylist || (ct != null && ct.toLowerCase(Locale.ROOT).contains("mpegurl"))) {
                // 播放列表：每次拉最新签名，内部子地址改写到本机代理
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                String text = new String(bo.toByteArray(), "UTF-8");
                String rewritten = rewritePlaylist(text, upstream, key);
                byte[] data = rewritten.getBytes("UTF-8");
                writeHead(out, "200 OK", "application/vnd.apple.mpegurl", data.length, null, false);
                out.write(data);
                out.flush();
                return;
            }
            long respLen = conn.getContentLengthLong();
            String cr = conn.getHeaderField("Content-Range");
            boolean partial = (range != null) || code == 206 || cr != null;
            writeHead(out, partial ? "206 Partial Content" : "200 OK",
                    ct == null || ct.isEmpty() ? guessMime(upstream) : ct, respLen, cr, true);
            if (!partial) {
                File dir = new File(OnlineCache.hlsDir(ctx), key);
                if (!dir.exists()) dir.mkdirs();
                target = new File(dir, hlsFileName(upstream));
                part = new File(target.getAbsolutePath() + ".part");
                try {
                    fo = new FileOutputStream(part, false);
                } catch (Throwable ignored) {
                    fo = null;
                }
            }
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (fo != null) {
                    try {
                        fo.write(buf, 0, n);
                    } catch (Throwable ignored) {
                    }
                }
            }
            out.flush();
            if (fo != null) {
                try {
                    fo.flush();
                    fo.close();
                } catch (Throwable ignored) {
                }
                fo = null;
                if (part != null && target != null && part.exists() && part.length() > 0) {
                    if (target.exists()) target.delete();
                    if (part.renameTo(target)) {
                        target.setLastModified(System.currentTimeMillis());
                        OnlineCache.trimAsync(ctx);
                    }
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "hls proxy fail " + e);
        } finally {
            if (fo != null) try {
                fo.close();
            } catch (Throwable ignored) {
            }
            if (in != null) try {
                in.close();
            } catch (Throwable ignored) {
            }
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String rewritePlaylist(String text, String baseUrl, String key) {
        StringBuilder sb = new StringBuilder();
        try {
            URL base = new URL(baseUrl);
            String[] lines = text.split("\\r?\\n");
            for (String line : lines) {
                String t = line == null ? "" : line.trim();
                if (t.isEmpty()) continue;
                if (t.startsWith("#")) {
                    // 处理 #EXT-X-KEY / #EXT-X-MAP 里的 URI 属性（音频一般没有）
                    sb.append(t).append('\n');
                } else {
                    String abs;
                    try {
                        abs = new URL(base, t).toString();
                    } catch (Throwable e) {
                        abs = t;
                    }
                    sb.append(hlsChildUrl(key, abs)).append('\n');
                }
            }
        } catch (Throwable e) {
            return text;
        }
        return sb.toString();
    }

    private static String hlsFileName(String url) {
        try {
            String p = url;
            int q = p.indexOf('?');
            if (q >= 0) p = p.substring(0, q);
            int hash = p.indexOf('#');
            if (hash >= 0) p = p.substring(0, hash);
            int slash = p.lastIndexOf('/');
            String name = slash >= 0 ? p.substring(slash + 1) : p;
            name = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (name.isEmpty()) name = OnlineCache.md5(url) + ".seg";
            return name;
        } catch (Throwable e) {
            return OnlineCache.md5(url) + ".seg";
        }
    }

    private static String guessMime(String url) {
        String u = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (u.contains(".mp3")) return "audio/mpeg";
        if (u.contains(".flac")) return "audio/flac";
        if (u.contains(".aac") || u.contains(".m4a")) return "audio/mp4";
        if (u.contains(".ogg")) return "audio/ogg";
        if (u.contains(".ts")) return "video/mp2t";
        return "application/octet-stream";
    }

    private static void serveLocal(Socket sock, File f, String contentType, String rangeHeader) throws Exception {
        long len = f.length();
        long start = 0;
        long end = len - 1;
        boolean hasRange = rangeHeader != null && !rangeHeader.isEmpty();
        if (hasRange) {
            long[] rg = parseRange(rangeHeader, len);
            if (rg != null) {
                start = rg[0];
                if (rg[1] >= 0) end = rg[1];
            }
        }
        if (start < 0) start = 0;
        if (end >= len) end = len - 1;
        if (start > end || len <= 0) {
            sendError(sock, 416, "range");
            return;
        }
        long count = end - start + 1;
        OutputStream out = sock.getOutputStream();
        String cr = hasRange ? ("bytes " + start + "-" + end + "/" + len) : null;
        writeHead(out, hasRange ? "206 Partial Content" : "200 OK", contentType, count, cr, true);
        FileInputStream in = new FileInputStream(f);
        try {
            in.skip(start);
            byte[] buf = new byte[16384];
            long left = count;
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n <= 0) break;
                out.write(buf, 0, n);
                left -= n;
            }
            out.flush();
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 解析 Range: bytes=start-end（end 可省略）；totalLen<=0 表示总长未知。 */
    private static long[] parseRange(String range, long totalLen) {
        if (range == null) return null;
        try {
            String t = range.trim();
            int eq = t.indexOf('=');
            if (eq >= 0) t = t.substring(eq + 1).trim();
            int comma = t.indexOf(',');
            if (comma > 0) t = t.substring(0, comma);
            int dash = t.indexOf('-');
            if (dash < 0) return null;
            String a = t.substring(0, dash).trim();
            String b = t.substring(dash + 1).trim();
            long start;
            long end;
            if (a.isEmpty()) {
                // bytes=-N 后缀范围
                long suffix = Long.parseLong(b);
                if (totalLen <= 0) return null;
                start = Math.max(0, totalLen - suffix);
                end = totalLen - 1;
            } else {
                start = Long.parseLong(a);
                end = b.isEmpty() ? -1 : Long.parseLong(b);
            }
            return new long[]{start, end};
        } catch (Throwable e) {
            return null;
        }
    }
}