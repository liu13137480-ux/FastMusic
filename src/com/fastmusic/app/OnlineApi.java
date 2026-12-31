package com.fastmusic.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;

/**
 * 在线能力（二期第一批）：在线搜索 + 在线歌词。
 * - 搜索：iTunes Search API（合法公开的 30 秒试听片段 + 封面 + 曲目信息），纯 HttpURLConnection 实现，无第三方库；
 * - 歌词：lrclib.net 公开接口（优先同步歌词 syncedLyrics，其次纯文本）；
 * 兼容 Android 4.4：低版本手动启用 TLS 1.2。
 */
final class OnlineApi {
    static final String SOURCE_ITUNES = "iTunes";
    private static final String UA = "FastMusic/0.0.46 (Android)";

    private OnlineApi() {
    }

    static final class LyricResult {
        String raw;
        String source;
        String trans; // 内嵌翻译歌词，没有则为 null
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Throwable e) {
            return s == null ? "" : s;
        }
    }

    private static boolean isHttps(URL u) {
        return "https".equalsIgnoreCase(u.getProtocol());
    }

    private static void enableTls12(HttpsURLConnection h) {
        try {
            SSLContext sc = SSLContext.getInstance("TLSv1.2");
            sc.init(null, null, null);
            if (h != null) h.setSSLSocketFactory(sc.getSocketFactory());
        } catch (Throwable ignored) {
        }
    }

    static String get(String urlStr, int connectMs, int readMs) throws IOException {
        return get(urlStr, connectMs, readMs, null, null);
    }

    static String get(String urlStr, int connectMs, int readMs, String ua, String referer) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) conn);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", ua == null ? UA : ua);
            conn.setRequestProperty("Accept", "*/*");
            if (referer != null) conn.setRequestProperty("Referer", referer);
                        int code = conn.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return body;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    /** 下载二进制内容（封面图等）；限制最大字节数，防止异常大图。 */
    static byte[] getBytes(String urlStr, int connectMs, int readMs, int maxBytes) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) conn);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "image/*,*/*;q=0.8");
            conn.setRequestProperty("Referer", "https://y.qq.com/");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            String ct = conn.getContentType();
            if (ct != null && ct.toLowerCase(Locale.ROOT).startsWith("text/")) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (bo.size() + n > maxBytes) {
                    in.close();
                    return null;
                }
                bo.write(buf, 0, n);
            }
            in.close();
            byte[] b = bo.toByteArray();
            return b.length == 0 ? null : b;
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 判断字节是否为 JPG / PNG / WEBP 图片，返回 MIME；不是图片返回 null。 */
    static String imageMime(byte[] b) {
        if (b == null || b.length < 12) return null;
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return "image/jpeg";
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    /** 简单 POST JSON 请求。 */
    static String postJson(String urlStr, String jsonBody, int connectMs, int readMs, String ua, String referer) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) conn);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", ua == null ? UA : ua);
            conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            if (referer != null) conn.setRequestProperty("Referer", referer);
                        byte[] data = (jsonBody == null ? "" : jsonBody).getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(data.length);
            java.io.OutputStream os = conn.getOutputStream();
            os.write(data);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return body;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 带额外请求头的 GET（部分接口需要 x-luna-* 头）。 */
    static String getWithHeaders(String urlStr, int connectMs, int readMs, String ua, String referer, String... extra) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) conn);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", ua == null ? UA : ua);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            if (referer != null) conn.setRequestProperty("Referer", referer);
                        if (extra != null) {
                for (int i = 0; i + 1 < extra.length; i += 2) conn.setRequestProperty(extra[i], extra[i + 1]);
            }
            int code = conn.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return body;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 带额外请求头的 POST JSON。 */
    static String postJsonWithHeaders(String urlStr, String jsonBody, int connectMs, int readMs, String ua, String referer, String... extra) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) conn);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", ua == null ? UA : ua);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            if (referer != null) conn.setRequestProperty("Referer", referer);
                        if (extra != null) {
                for (int i = 0; i + 1 < extra.length; i += 2) conn.setRequestProperty(extra[i], extra[i + 1]);
            }
            byte[] data = (jsonBody == null ? "" : jsonBody).getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(data.length);
            java.io.OutputStream os = conn.getOutputStream();
            os.write(data);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return body;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 带额外请求头的 POST 表单。 */
    static String postFormWithHeaders(String urlStr, String formBody, int connectMs, int readMs, String ua, String referer, String... extra) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) conn);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", ua == null ? UA : ua);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json;charset=UTF-8");
            if (referer != null) conn.setRequestProperty("Referer", referer);
                        if (extra != null) {
                for (int i = 0; i + 1 < extra.length; i += 2) conn.setRequestProperty(extra[i], extra[i + 1]);
            }
            byte[] data = (formBody == null ? "" : formBody).getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(data.length);
            java.io.OutputStream os = conn.getOutputStream();
            os.write(data);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return body;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 搜专辑封面用的浏览器 UA 和 Referer（QQ 接口不带 Referer 会返回「禁止跨域访问」）。 */
    private static final String UA_COVER = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    private static final String REF_QQ = "https://y.qq.com/";

    /** QQ 专辑 mid 固定是 14 位字母数字；某些新歌返回的是纯数字专辑 id，拼出来的封面地址是 404。 */
    private static boolean validAlbumMid(String mid) {
        if (mid == null) return false;
        String m = mid.trim();
        if (m.length() != 14) return false;
        for (int i = 0; i < m.length(); i++) {
            char c = m.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
            if (!ok) return false;
        }
        return true;
    }

    /** 搜索专辑封面（优先使用国内源）。带 Referer，校验专辑 mid，首个关键词没拿到有效封面就换关键词再搜。 */
    static String searchQQCover(String title, String artist) {
        try {
            String t = title == null ? "" : title.trim();
            if (t.isEmpty()) return null;
            String ar = artist == null ? "" : artist.trim();
            if ("未知歌手".equals(ar) || "<unknown>".equalsIgnoreCase(ar)) ar = "";
            String firstArtist = "";
            if (!ar.isEmpty()) {
                firstArtist = ar.split("&|/|,|，|、|\\bfeat\\b|\\bft\\b|×")[0].trim();
            }
            String shortTitle = t.replaceAll("[（(\\[【][^)）\\]】]*[)）\\]】]", "").trim();
            if (shortTitle.isEmpty()) shortTitle = t;
            java.util.LinkedHashSet<String> terms = new java.util.LinkedHashSet<>();
            if (!ar.isEmpty()) terms.add(t + " " + ar);
            if (!ar.isEmpty() && !shortTitle.equals(t)) terms.add(shortTitle + " " + ar);
            if (!firstArtist.isEmpty()) terms.add(t + " " + firstArtist);
            if (!firstArtist.isEmpty() && !shortTitle.equals(t)) terms.add(shortTitle + " " + firstArtist);
            terms.add(shortTitle);
            if (!t.equals(shortTitle)) terms.add(t);
            for (String term : terms) {
                String url = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp?w=" + enc(term)
                        + "&format=json&n=5&p=1&t=0&remoteplace=txt.yqq.song&platform=yqq.json";
                String body;
                try {
                    body = get(url, 5000, 8000, UA_COVER, REF_QQ);
                } catch (Throwable e) {
                    continue;
                }
                if (body == null || !body.trim().startsWith("{")) continue;
                JSONObject j = new JSONObject(body);
                JSONObject data = j.optJSONObject("data");
                JSONObject song = data == null ? null : data.optJSONObject("song");
                JSONArray list = song == null ? null : song.optJSONArray("list");
                if (list == null) continue;
                for (int i = 0; i < list.length(); i++) {
                    JSONObject o = list.optJSONObject(i);
                    if (o == null) continue;
                    String mid = o.optString("albummid", "");
                    if (!validAlbumMid(mid)) {
                        JSONObject al = o.optJSONObject("album");
                        String alt = al == null ? "" : al.optString("mid", al.optString("albummid", ""));
                        if (validAlbumMid(alt)) mid = alt;
                    }
                    if (validAlbumMid(mid)) {
                        return "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + mid.trim() + ".jpg";
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 用歌名 + 歌手搜索封面：优先国内源，失败再用 iTunes（给本地/榜单做自动封面补充）。 */
    static String searchCover(String title, String artist) {
        String qq = searchQQCover(title, artist);
        if (qq != null && !qq.trim().isEmpty()) return qq;
        try {
            String term = (title == null ? "" : title) + " " + (artist == null ? "" : artist);
            String url = "https://itunes.apple.com/search?term=" + enc(term)
                    + "&media=music&entity=song&limit=1";
            JSONObject j = new JSONObject(get(url, 5000, 8000));
            JSONArray arr = j.optJSONArray("results");
            if (arr == null || arr.length() == 0) return null;
            JSONObject o = arr.optJSONObject(0);
            if (o == null) return null;
            String art = o.optString("artworkUrl100", "");
            if (art == null || art.trim().isEmpty()) return null;
            return art.replace("100x100bb", "600x600bb");
        } catch (Throwable e) {
            return null;
        }
    }

    // ==================== 在线搜索（iTunes） ====================

    static List<Song> search(String keyword, int limit) {
        List<Song> out = new ArrayList<>();
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return out;
        if (limit <= 0) limit = 20;
        if (limit > 50) limit = 50;
        // 第一轮：MusicFree 协议下，搜索优先走已启用的 MusicFree 插件；全部失败才回退原搜索
        if (MusicFreeManager.isMode()) {
            try {
                List<Song> mf = MusicFreeManager.searchAll(kw, limit);
                if (mf != null && !mf.isEmpty()) return mf;
            } catch (Throwable ignored) {
            }
        }
        String url = "https://itunes.apple.com/search?term=" + enc(kw)
                + "&media=music&entity=song&limit=" + limit;
        try {
            String body = get(url, 3500, 5500);
            JSONObject j = new JSONObject(body);
            JSONArray arr = j.optJSONArray("results");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String preview = o.optString("previewUrl", "");
                    if (preview == null || preview.trim().isEmpty()) continue;
                    String kind = o.optString("kind", "");
                    if (!kind.isEmpty() && !"song".equals(kind)) continue;
                    Song s = new Song();
                    long tid = o.optLong("trackId", 0);
                    if (tid == 0) tid = Math.abs((o.optString("trackName", "") + o.optString("artistName", "")).hashCode());
                    s.id = Song.onlineId(tid);
                    s.title = o.optString("trackName", "");
                    s.artist = o.optString("artistName", "");
                    s.album = o.optString("collectionName", "");
                    s.durationMs = o.optLong("trackTimeMillis", 0);
                    s.uri = preview;
                    s.mime = "audio/mp4";
                    s.online = true;
                    s.source = SOURCE_ITUNES;
                    String art = o.optString("artworkUrl100", "");
                    s.coverUrl = art.isEmpty() ? null : art.replace("100x100bb", "600x600bb");
                    if (s.title != null && !s.title.trim().isEmpty()) out.add(s);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "online search fail", e);
        }
        return out;
    }

    // ==================== 在线歌词（lrclib） ====================

    /** 歌词翻译（NetEase 双语歌词接口）：命中后缓存到本地，关闭开关时不展示。 */
    static String fetchTranslation(android.content.Context ctx, Song s) {
        if (s == null) return null;
        String title = s.titleText();
        String artist = s.artistText();
        if (title == null || title.trim().isEmpty()) return null;
        String cached = LyricCache.getTrans(ctx, title, artist);
        if (cached != null && !cached.trim().isEmpty()) return cached;
        try {
            String kw = title + " " + cleanArtist(artist);
            String search = "https://music.163.com/api/search/get?s=" + enc(kw) + "&type=1&limit=5&offset=0";
            String sb = get(search, 6000, 9000);
            if (sb == null || !sb.trim().startsWith("{")) return null;
            JSONObject root = new JSONObject(sb);
            JSONObject result = root.optJSONObject("result");
            JSONArray songs = result == null ? null : result.optJSONArray("songs");
            if (songs == null || songs.length() == 0) return null;
            long bestId = 0;
            int bestScore = -1;
            String nt = title.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
            String na = cleanArtist(artist).toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
            for (int i = 0; i < songs.length(); i++) {
                JSONObject o = songs.optJSONObject(i);
                if (o == null) continue;
                String n = o.optString("name", "").toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
                int sc = 0;
                if (!n.isEmpty() && (n.equals(nt) || n.contains(nt) || nt.contains(n))) sc += 60;
                JSONArray ar = o.optJSONArray("artists");
                if (ar != null && ar.length() > 0) {
                    StringBuilder as = new StringBuilder();
                    for (int j = 0; j < ar.length(); j++) {
                        JSONObject a = ar.optJSONObject(j);
                        if (a != null) as.append(a.optString("name", ""));
                    }
                    String ga = as.toString().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
                    if (!na.isEmpty() && (ga.contains(na) || na.contains(ga))) sc += 40;
                }
                if (sc > bestScore) {
                    bestScore = sc;
                    bestId = o.optLong("id", 0);
                }
            }
            if (bestId <= 0 || bestScore < 50) return null;
            String lu = "https://music.163.com/api/song/lyric?id=" + bestId + "&lv=1&kv=1&tv=1";
            String lb = get(lu, 6000, 9000);
            if (lb == null || !lb.trim().startsWith("{")) return null;
            JSONObject lo = new JSONObject(lb);
            JSONObject tl = lo.optJSONObject("tlyric");
            String trans = tl == null ? "" : tl.optString("lyric", "");
            if (trans == null || !trans.contains("[") || !trans.contains("]")) return null;
            LyricCache.putTrans(ctx, title, artist, trans);
            return trans;
        } catch (Throwable ignored) {
        }
        return null;
    }

    static LyricResult fetchLyrics(Song s, long durationMs) {
        return fetchLyrics(null, s, durationMs);
    }

    static LyricResult fetchLyrics(android.content.Context ctx, Song s, long durationMs) {
        if (s == null) return null;
        long dur = durationMs > 0 ? durationMs : s.durationMs;
        return fetchLyricsBy(ctx, s.titleText(), s.artistText(), s.albumText(), dur);
    }

    private static String cleanArtist(String artist) {
        if (artist == null) return "";
        String a = artist.split("&|/|,|，|、|\\bfeat\\b|\\bft\\b|×|x\\s")[0].trim();
        return a.isEmpty() ? artist : a;
    }

    static LyricResult fetchLyricsBy(String title, String artist, String album, long durationMs) {
        return fetchLyricsBy(null, title, artist, album, durationMs);
    }

    static LyricResult fetchLyricsBy(android.content.Context ctx, String title, String artist, String album, long durationMs) {
        if (title == null || title.trim().isEmpty()) return null;
        String t = title.trim();
        String rawArtist = artist == null ? "" : artist.trim();
        String a = cleanArtist(rawArtist);
        // 0) 本地缓存命中：上次已经拿到过歌词，不再联网
        String cached = LyricCache.get(ctx, t, rawArtist);
        if (cached != null && cached.trim().length() > 8) {
            LyricResult hit = new LyricResult();
            hit.raw = cached;
            hit.source = "本地缓存歌词";
            hit.trans = LyricCache.getTrans(ctx, t, rawArtist);
            android.util.Log.d("FastMusicLyric", "cache hit: " + t + " - " + rawArtist + " len=" + cached.length());
            return hit;
        }
        // 1) 极速桌面同款：逐字歌词 → 解密转 LRC
        LyricResult r = LyricFetch.fetch(t, rawArtist);
        if (r != null && r.raw != null && !r.raw.trim().isEmpty()) {
            LyricCache.put(ctx, t, rawArtist, r.raw);
            if (r.trans != null && !r.trans.trim().isEmpty()) LyricCache.putTrans(ctx, t, rawArtist, r.trans);
            android.util.Log.d("FastMusicLyric", "fetched " + r.source + ": " + t + " - " + rawArtist + " len=" + r.raw.length() + (r.trans != null && !r.trans.trim().isEmpty() ? " +trans" : ""));
            return r;
        }
        // 2) 未命中时 lrclib 兜底
        r = lrclibSearch(t, a);
        if (r != null) {
            LyricCache.put(ctx, t, rawArtist, r.raw);
            return r;
        }
        // 去掉括号后缀再试一次（如 "晴天 (Live)" → "晴天"）
        String shortT = t.replaceAll("[（(\\[【].*?[)）\\]】]", "").trim();
        if (!shortT.isEmpty() && !shortT.equals(t)) {
            r = lrclibSearch(shortT, a);
            if (r != null) {
                LyricCache.put(ctx, t, rawArtist, r.raw);
                return r;
            }
        }
        // 最后尝试 lrclib 精确 get（有些歌只有 get 能命中）
        try {
            String url = "https://lrclib.net/api/get?track_name=" + enc(t) + "&artist_name=" + enc(a)
                    + (album != null && !album.isEmpty() ? "&album_name=" + enc(album) : "")
                    + (durationMs > 0 ? "&duration=" + Math.round(durationMs / 1000.0) : "");
            JSONObject o = new JSONObject(get(url, 7000, 10000));
            String synced = o.optString("syncedLyrics", "");
            String plain = o.optString("plainLyrics", "");
            String raw = !synced.trim().isEmpty() ? synced : plain;
            if (raw != null && !raw.trim().isEmpty()) {
                LyricResult hit = new LyricResult();
                hit.raw = normalizeLrc(raw);
                hit.source = "在线歌词 · lrclib";
                LyricCache.put(ctx, t, rawArtist, hit.raw);
                return hit;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static LyricResult lrclibSearch(String title, String artist) {
        try {
            String url = "https://lrclib.net/api/search?track_name=" + enc(title)
                    + (artist.isEmpty() ? "" : "&artist_name=" + enc(artist));
            JSONArray arr = new JSONArray(get(url, 7000, 10000));
            String plainFallback = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String synced = o.optString("syncedLyrics", "");
                if (synced != null && !synced.trim().isEmpty()) {
                    LyricResult hit = new LyricResult();
                    hit.raw = normalizeLrc(synced);
                    hit.source = "在线歌词 · lrclib";
                    return hit;
                }
                if (plainFallback == null) {
                    String plain = o.optString("plainLyrics", "");
                    if (plain != null && !plain.trim().isEmpty()) plainFallback = plain;
                }
            }
            if (plainFallback != null) {
                LyricResult hit = new LyricResult();
                hit.raw = normalizeLrc(plainFallback);
                hit.source = "在线歌词 · lrclib（纯文本）";
                return hit;
            }
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "lrclib fail", e);
        }
        return null;
    }

    /** 纯文本歌词转成简单 LRC（每行间隔 4 秒），没有时间标签的保持原样。 */
    private static String normalizeLrc(String raw) {
        if (raw == null) return "";
        if (raw.contains("[") && raw.contains("]")) return raw;
        String[] lines = raw.replace("\r", "").split("\n");
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        for (String ln : lines) {
            if (ln.trim().isEmpty()) continue;
            long ms = idx * 4000L;
            sb.append(String.format(Locale.US, "[%02d:%02d.00]%s\n", ms / 60000, (ms / 1000) % 60, ln.trim()));
            idx++;
        }
        return sb.toString();
    }

    // ==================== 在线榜单（Apple 热门歌曲 RSS） ====================

    /**
     * 热门榜单：读取 Apple RSS 热门歌曲榜（标题/歌手/封面），播放链接按需在 resolvePreview 时解析。
     * 榜单条目 uri 为空，第一次播放前调用 resolvePreview 获取试听片段地址。
     */
    static List<Song> chart(String country) {
        List<Song> out = new ArrayList<>();
        String c = (country == null || country.isEmpty()) ? "cn" : country;
        String url = "https://rss.applemarketingtools.com/api/v2/" + c + "/music/most-played/25/songs.json";
        try {
            JSONObject j = new JSONObject(get(url, 7000, 12000));
            JSONArray arr = j.optJSONObject("feed") == null ? null : j.optJSONObject("feed").optJSONArray("results");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Song s = new Song();
                long rid = 0;
                try {
                    rid = Long.parseLong(o.optString("id", "0"));
                } catch (Throwable ignored) {
                }
                if (rid == 0) rid = Math.abs((o.optString("name") + o.optString("artistName")).hashCode());
                s.id = Song.onlineId(rid);
                s.title = o.optString("name", "");
                s.artist = o.optString("artistName", "");
                s.album = "";
                s.online = true;
                s.source = "Apple 热门榜";
                String art = o.optString("artworkUrl100", "");
                s.coverUrl = art.isEmpty() ? null : art.replace("100x100bb", "600x600bb");
                s.uri = ""; // 待解析
                if (!s.titleText().isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "chart fail", e);
        }
        return out;
    }

    private static String extractJson(String body) {
        if (body == null) return "";
        int s = body.indexOf('{');
        int e = body.lastIndexOf('}');
        if (s >= 0 && e > s) return body.substring(s, e + 1);
        return body;
    }

    /** 小沄榜单（公开 playlist 详情接口，只取歌名/歌手/专辑/封面等元数据）。 */
    static List<Song> chartNetease(String playlistId, String sourceName) {
        return chartNetease(playlistId, sourceName, 500);
    }

    /** 小沄榜单歌曲数量（轻量请求）。 */
    static int chartNeteaseCount(String playlistId) {
        try {
            String url = "https://music.163.com/api/v6/playlist/detail?id=" + enc(playlistId) + "&n=1&s=0";
            String body = get(url, 8000, 12000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)", "https://music.163.com/");
            JSONObject pl = new JSONObject(extractJson(body)).optJSONObject("playlist");
            return pl == null ? 0 : pl.optInt("trackCount", 0);
        } catch (Throwable e) {
            return 0;
        }
    }

    static List<Song> chartNetease(String playlistId, String sourceName, int limit) {
        List<Song> out = chartNeteaseInner(playlistId, sourceName, limit);
        // 小沄很多榜单原生只有 100 首：不足 200 时用热歌榜补足，尽量靠拢桌面版的数量
        if (out.size() < 200 && !"3778678".equals(playlistId)) {
            java.util.HashSet<String> keys = new java.util.HashSet<>();
            for (Song s : out) keys.add((s.title + "|" + s.artist).toLowerCase());
            for (Song s : chartNeteaseInner("3778678", sourceName, 500)) {
                if (out.size() >= 200) break;
                if (keys.add((s.title + "|" + s.artist).toLowerCase())) out.add(s);
            }
        }
        return out;
    }

    /** 第六十五轮：榜单方格封面预览只取少量歌曲，不补拉热歌榜（原来 limit=3 仍会顺带拉 500 首热歌）。 */
    static List<Song> chartNeteaseBrief(String playlistId, String sourceName, int limit) {
        return chartNeteaseInner(playlistId, sourceName, limit);
    }

    private static List<Song> chartNeteaseInner(String playlistId, String sourceName, int limit) {
        List<Song> out = new ArrayList<>();
        try {
            String url = "https://music.163.com/api/v6/playlist/detail?id=" + enc(playlistId) + "&n=" + limit + "&s=0";
            String body = get(url, 8000, 12000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)", "https://music.163.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject pl = j.optJSONObject("playlist");
            if (pl == null) return out;
            JSONArray arr = pl.optJSONArray("tracks");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Song s = new Song();
                    s.online = true;
                    s.source = Wording.clean(sourceName);
                    s.title = o.optString("name", "");
                    StringBuilder ar = new StringBuilder();
                    JSONArray artists = o.optJSONArray("ar");
                    if (artists != null) {
                        for (int k = 0; k < artists.length(); k++) {
                            JSONObject a = artists.optJSONObject(k);
                            if (a == null) continue;
                            if (ar.length() > 0) ar.append(" / ");
                            ar.append(a.optString("name", ""));
                        }
                    }
                    s.artist = ar.toString();
                    JSONObject al = o.optJSONObject("al");
                    if (al != null) {
                        s.album = al.optString("name", "");
                        String pic = al.optString("picUrl", "");
                        if (pic.startsWith("http://")) pic = "https://" + pic.substring(7);
                        s.coverUrl = pic.isEmpty() ? null : pic;
                    }
                    s.durationMs = o.optLong("dt", 0);
                    s.playCount = Math.max(0, o.optLong("pop", o.optLong("popularity", o.optLong("score", 0))));
                    long id = o.optLong("id", 0);
                    if (id == 0) id = Math.abs((s.title + s.artist).hashCode());
                    s.id = Song.onlineId(id);
                    s.uri = "";
                    if (s.title != null && !s.title.trim().isEmpty()) out.add(s);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "chartB fail", e);
        }
        return out;
    }

    /** 小扣榜单（topid：26=热歌榜，4=飙升榜），最高取平台允许的最大数量（上限 500）。 */
    static List<Song> chartQQ(String topId, String sourceName) {
        return chartQQ(topId, sourceName, 500);
    }

    static List<Song> chartQQ(String topId, String sourceName, int limit) {
        List<Song> out = chartQQPages(topId, sourceName, limit);
        // 部分小扣榜单原生只有 100 首：不足 200 时用热歌榜（26）和新歌榜（27）补足
        if (out.size() < 200) {
            String[] extra = {"26", "27"};
            java.util.HashSet<String> keys = new java.util.HashSet<>();
            for (Song s : out) keys.add((s.title + "|" + s.artist).toLowerCase());
            for (String tid : extra) {
                if (tid.equals(topId) || out.size() >= 200) continue;
                for (Song s : chartQQPages(tid, sourceName, 500)) {
                    if (out.size() >= 200) break;
                    if (keys.add((s.title + "|" + s.artist).toLowerCase())) out.add(s);
                }
            }
        }
        int max = Math.max(1, Math.min(500, limit));
        if (out.size() > max) return new ArrayList<>(out.subList(0, max));
        return out;
    }

    /** 第六十五轮：榜单方格封面预览只取少量歌曲，不触发「不足 200 用热歌/新歌补足」的整榜拉取。 */
    static List<Song> chartQQBrief(String topId, String sourceName, int limit) {
        return chartQQPages(topId, sourceName, limit);
    }

    /** 小扣榜单分页抓取：接口 song_begin 可翻页，每页 100，最多 500 首，并按歌名+歌手去重。 */
    private static List<Song> chartQQPages(String topId, String sourceName, int limit) {
        List<Song> out = new ArrayList<>();
        int max = Math.max(1, Math.min(500, limit));
        try {
            int pageSize = Math.min(100, max);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (int begin = 0; begin < max && out.size() < max; begin += pageSize) {
                String url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?topid=" + enc(topId)
                        + "&format=json&page=detail&num=" + pageSize + "&song_begin=" + begin + "&song_num=" + pageSize + "&needNewCode=1&platform=yqq.json";
                String body = get(url, 8000, 12000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)", "https://y.qq.com/");
                JSONObject j = new JSONObject(extractJson(body));
                JSONArray arr = j.optJSONArray("songlist");
                if (arr == null || arr.length() == 0) break;
                int added = 0;
                for (int i = 0; i < arr.length() && out.size() < max; i++) {
                    try {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        JSONObject d = item.optJSONObject("data");
                        if (d == null) continue;
                        String title = d.optString("songname", "");
                        if (title == null || title.trim().isEmpty()) continue;
                        StringBuilder ar = new StringBuilder();
                        JSONArray singers = d.optJSONArray("singer");
                        if (singers != null) {
                            for (int k = 0; k < singers.length(); k++) {
                                JSONObject a = singers.optJSONObject(k);
                                if (a == null) continue;
                                if (ar.length() > 0) ar.append(" / ");
                                ar.append(a.optString("name", ""));
                            }
                        }
                        String artist = ar.toString();
                        if (!seen.add((title + "|" + artist).toLowerCase())) continue;
                        Song s = new Song();
                        s.online = true;
                        s.source = Wording.clean(sourceName);
                        s.title = title;
                        s.artist = artist;
                        s.album = d.optString("albumname", "");
                        try {
                            s.durationMs = d.optLong("interval", 0) * 1000L;
                        } catch (Throwable ignored) {
                        }
                        String albumMid = d.optString("albummid", "");
                        if (!albumMid.isEmpty()) {
                            s.coverUrl = "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                        }
                        long id = Math.abs(d.optString("songmid", s.title + s.artist).hashCode());
                        s.id = Song.onlineId(id * 1000003L + 17);
                        s.uri = "";
                        out.add(s);
                        added++;
                    } catch (Throwable ignored) {
                    }
                }
                if (added == 0 || arr.length() < pageSize) break;
            }
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "chartA fail", e);
        }
        return out;
    }

    /** 小扣榜单歌曲数量（第六十五轮改为轻量请求：song_num=1，只读 total_song_num，不再整榜拉取）。 */
    static int chartQQCount(String topId) {
        try {
            String url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?topid=" + enc(topId)
                    + "&format=json&page=detail&num=1&song_begin=0&song_num=1&needNewCode=1&platform=yqq.json";
            String body = get(url, 8000, 12000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)", "https://y.qq.com/");
            JSONObject j = new JSONObject(extractJson(body));
            int n = j.optInt("total_song_num", 0);
            if (n <= 0) n = j.optInt("cur_song_num", 0);
            return Math.max(0, Math.min(500, n));
        } catch (Throwable e) {
            return 0;
        }
    }

    /** 小钩榜单（rankid：8888=TOP500），分页抓取最高 500 首。 */
    static List<Song> chartKugou(String rankId, String sourceName) {
        return chartKugou(rankId, sourceName, 500);
    }

    /** 小钩榜单按数量上限抓取（封面预览 limit=3 时只请求 1 页 3 首，不再固定拉 5 页 500 首）。 */
    static List<Song> chartKugou(String rankId, String sourceName, int limit) {
        List<Song> out = new ArrayList<>();
        try {
            int lim = Math.max(1, Math.min(500, limit));
            int pageSize = Math.min(100, lim);
            int maxPage = (lim + pageSize - 1) / pageSize;
            for (int page = 1; page <= maxPage && out.size() < lim; page++) {
                String url = "https://mobiles.kugou.com/api/v3/rank/song?rankid=" + enc(rankId)
                        + "&page=" + page + "&pagesize=" + pageSize + "&plat=0&version=8000";
                String body = get(url, 8000, 15000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)", "https://www.kugou.com/");
                JSONObject j = new JSONObject(extractJson(body));
                JSONObject data = j.optJSONObject("data");
                JSONArray arr = data == null ? null : data.optJSONArray("info");
                if (arr == null || arr.length() == 0) break;
                int before = out.size();
                for (int i = 0; i < arr.length() && out.size() < lim; i++) {
                    try {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        Song s = new Song();
                        s.online = true;
                        s.source = Wording.clean(sourceName);
                        String title = o.optString("songname", "");
                        String artist = o.optString("singername", "");
                        String fn = o.optString("filename", "");
                        if (fn.contains(" - ")) {
                            String[] parts = fn.split(" - ", 2);
                            if (artist.trim().isEmpty()) artist = parts[0].trim();
                            if (title.trim().isEmpty()) title = parts[1].trim();
                        }
                        if (artist.trim().isEmpty()) {
                            JSONArray authors = o.optJSONArray("authors");
                            if (authors != null) {
                                StringBuilder ab = new StringBuilder();
                                for (int k = 0; k < authors.length(); k++) {
                                    JSONObject a = authors.optJSONObject(k);
                                    if (a == null) continue;
                                    String nm = a.optString("author_name", "");
                                    if (nm.trim().isEmpty()) continue;
                                    if (ab.length() > 0) ab.append(" / ");
                                    ab.append(nm.trim());
                                }
                                artist = ab.toString();
                            }
                        }
                        if (title.trim().isEmpty()) title = fn;
                        s.title = title;
                        s.artist = artist;
                        s.album = o.optString("album_name", "");
                        try {
                            s.durationMs = o.optLong("duration", 0) * 1000L;
                        } catch (Throwable ignored) {
                        }
                        String hash = o.optString("hash", "");
                        long id = hash.isEmpty() ? Math.abs((title + artist).hashCode()) : Math.abs(hash.hashCode());
                        s.id = Song.onlineId(id * 1000033L + 29);
                        s.uri = "";
                        String img = o.optString("imgUrl", "");
                        if (img.isEmpty()) img = o.optString("album_sizable_cover", "");
                        if (img.isEmpty()) img = o.optString("album_img", "");
                        if (img.isEmpty()) {
                            JSONObject tp = o.optJSONObject("trans_param");
                            if (tp != null) img = tp.optString("union_cover", "");
                        }
                        if (img.contains("{size}")) img = img.replace("{size}", "400");
                        s.coverUrl = img.isEmpty() ? null : img;
                        if (!s.title.trim().isEmpty()) out.add(s);
                    } catch (Throwable ignored) {
                    }
                }
                if (out.size() == before) break;
            }
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "chartC fail", e);
        }
        return out;
    }

    /** 小钩榜单歌曲数量（轻量请求，data.total 即总数）。 */
    static int chartKugouCount(String rankId) {
        try {
            String url = "https://mobiles.kugou.com/api/v3/rank/song?rankid=" + enc(rankId)
                    + "&page=1&pagesize=1&plat=0&version=8000";
            String body = get(url, 8000, 12000, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)", "https://www.kugou.com/");
            JSONObject data = new JSONObject(extractJson(body)).optJSONObject("data");
            return data == null ? 0 : Math.min(500, data.optInt("total", 0));
        } catch (Throwable e) {
            return 0;
        }
    }

    /** 解析榜单/无直链在线歌曲的试听地址（iTunes 搜索 歌名+歌手，取匹配的 previewUrl）。 */
    static boolean resolvePreview(Song s) {
        if (s == null || !s.online) return false;
        if (s.uri != null && s.uri.startsWith("http")) return true;
        try {
            String term = s.titleText() + " " + s.artistText();
            String url = "https://itunes.apple.com/search?term=" + enc(term)
                    + "&media=music&entity=song&limit=5";
            JSONObject j = new JSONObject(get(url, 7000, 12000));
            JSONArray arr = j.optJSONArray("results");
            if (arr == null) return false;
            JSONObject best = null;
            int bestScore = -1;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String pv = o.optString("previewUrl", "");
                if (pv == null || pv.trim().isEmpty()) continue;
                String tn = o.optString("trackName", "").toLowerCase();
                String an = o.optString("artistName", "").toLowerCase();
                int score = 0;
                if (tn.equals(s.titleText().toLowerCase())) score += 4;
                else if (tn.contains(s.titleText().toLowerCase()) || s.titleText().toLowerCase().contains(tn)) score += 2;
                if (an.contains(s.artistText().toLowerCase()) || s.artistText().toLowerCase().contains(an)) score += 4;
                if (score > bestScore) {
                    bestScore = score;
                    best = o;
                }
            }
            if (best == null) return false;
            s.uri = best.optString("previewUrl", "");
            long dur = best.optLong("trackTimeMillis", 0);
            if (dur > 0) s.durationMs = dur;
            if (s.album == null || s.album.isEmpty()) s.album = best.optString("collectionName", "");
            String art = best.optString("artworkUrl100", "");
            if ((s.coverUrl == null || s.coverUrl.isEmpty()) && !art.isEmpty()) {
                s.coverUrl = art.replace("100x100bb", "600x600bb");
            }
            return s.uri != null && s.uri.startsWith("http");
        } catch (Throwable e) {
            android.util.Log.w("FastMusic", "resolve preview fail", e);
            return false;
        }
    }

    static boolean isNetworkAvailable(Context ctx) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Throwable e) {
            return true;
        }
    }
}