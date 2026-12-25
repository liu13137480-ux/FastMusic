package com.fastmusic.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 歌词抓取：逐字歌词 → 解密 → 转成标准 LRC。
 * 歌名 / 歌手严格校验并打分，避免串词。
 */
final class LyricFetch {
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36";
    private static final String REF = "https://y.qq.com/";

    private LyricFetch() {
    }

    private static final class Cand {
        String title, artist, songmid;
        long songid;
        int score;
    }

    static OnlineApi.LyricResult fetch(String title, String artist) {
        if (title == null || title.trim().isEmpty()) return null;
        String want = title.trim();
        String ar = artist == null ? "" : artist.trim();
        try {
            String kw = ar.isEmpty() || "未知歌手".equals(ar) ? want : want + " " + cleanArtist(ar);
            String url = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp?w=" + enc(kw)
                    + "&format=json&n=10&p=1&t=0&remoteplace=txt.yqq.song&platform=yqq.json";
            String body = httpGet(url);
            if (body == null || !body.trim().startsWith("{")) return null;
            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            JSONObject song = data == null ? null : data.optJSONObject("song");
            JSONArray list = song == null ? null : song.optJSONArray("list");
            if (list == null || list.length() == 0) return null;
            List<Cand> cands = new ArrayList<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject s = list.optJSONObject(i);
                if (s == null) continue;
                String name = s.optString("songname", s.optString("title", "")).trim();
                if (!titleMatch(want, name)) continue;
                Cand c = new Cand();
                c.title = name;
                c.songmid = s.optString("songmid", s.optString("mid", ""));
                c.songid = s.optLong("songid", 0);
                if (c.songid <= 0 && c.songmid.isEmpty()) continue;
                JSONArray sa = s.optJSONArray("singer");
                StringBuilder sb = new StringBuilder();
                if (sa != null) {
                    for (int j = 0; j < sa.length(); j++) {
                        JSONObject o = sa.optJSONObject(j);
                        if (o == null) continue;
                        if (sb.length() > 0) sb.append('/');
                        sb.append(o.optString("name", ""));
                    }
                }
                c.artist = sb.toString();
                c.score = score(want, ar, name, c.artist);
                cands.add(c);
            }
            Collections.sort(cands, new Comparator<Cand>() {
                @Override
                public int compare(Cand a, Cand b) {
                    return Integer.compare(b.score, a.score);
                }
            });
            int tried = 0;
            for (Cand c : cands) {
                if (tried >= 3) break;
                tried++;
                OnlineApi.LyricResult hit = fetchOne(c, want, ar);
                if (hit != null && hit.raw != null && !hit.raw.trim().isEmpty()) {
                    hit.source = "极速音乐 · 小扣";
                    return hit;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static OnlineApi.LyricResult fetchOne(Cand c, String wantTitle, String wantArtist) {
        try {
            String xml = null;
            if (c.songid > 0) {
                xml = httpPost("https://c.y.qq.com/qqmusic/fcgi-bin/lyric_download.fcg",
                        "version=15&miniversion=100&lrctype=4&musicid=" + c.songid);
            }
            String hex = cdata(xml, "content");
            String tsHex = cdata(xml, "contentts");
            String trans = decryptTag(tsHex);
            if (hex != null && !hex.isEmpty()) {
                String decrypted = QrcCipher.decrypt(hex);
                if (decrypted != null) {
                    String qrc = decrypted;
                    Matcher lc = Pattern.compile("LyricContent=\"([\\s\\S]*?)\"").matcher(decrypted);
                    if (lc.find()) qrc = lc.group(1);
                    qrc = qrc.replace("&#10;", "\n").replace("&#13;", "").replace("&apos;", "'").replace("&quot;", "\"");
                    String lrc = qrcToLrc(qrc);
                    if (lrc != null && !lrc.trim().isEmpty()) {
                        OnlineApi.LyricResult res = new OnlineApi.LyricResult();
                        res.raw = lrc;
                        res.trans = trans;
                        return res;
                    }
                }
            }
            // 没有 QRC 时退回到普通 LRC 接口（部分歌的 trans 字段含翻译）
            if (!c.songmid.isEmpty()) {
                String u = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + enc(c.songmid)
                        + "&format=json&nobase64=1&g_tk=5381";
                String b = httpGet(u);
                if (b != null && b.trim().startsWith("{")) {
                    JSONObject lj = new JSONObject(b);
                    String lyr = stripHtml(lj.optString("lyric", ""));
                    if (lyr != null && lyr.contains("[") && lyr.contains("]")) {
                        OnlineApi.LyricResult res = new OnlineApi.LyricResult();
                        res.raw = lyr;
                        String tr = stripHtml(lj.optString("trans", ""));
                        res.trans = (tr != null && tr.contains("[") && tr.contains("]")) ? tr : trans;
                        return res;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 解密 lyrics XML 的 contentts 节点并转成标准 LRC（译文）。 */
    private static String decryptTag(String hex) {
        if (hex == null || hex.isEmpty()) return null;
        try {
            String dec = QrcCipher.decrypt(hex);
            if (dec == null || dec.trim().isEmpty()) return null;
            String qrc = dec;
            Matcher lc = Pattern.compile("LyricContent=\"([\\s\\S]*?)\"").matcher(dec);
            if (lc.find()) qrc = lc.group(1);
            qrc = qrc.replace("&#10;", "\n").replace("&#13;", "").replace("&apos;", "'").replace("&quot;", "\"");
            if (qrc.contains("[") && qrc.contains("]") && !Pattern.compile("\\[\\d+,\\d+\\]").matcher(qrc).find()) {
                return stripHtml(qrc);
            }
            String lrc = qrcToLrc(qrc);
            return lrc == null ? null : stripHtml(lrc);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String stripHtml(String s) {
        if (s == null) return null;
        return s.replace("&#58;", ":").replace("&#10;", "\n").replace("&#13;", "")
                .replace("&#39;", "'").replace("&#40;", "(").replace("&#41;", ")")
                .replace("&apos;", "'").replace("&quot;", "\"")
                .replaceAll("<[^>]+>", "");
    }

    /** QRC 文本：[begin,dur]字(begin,dur)字... → 标准 LRC。 */
    private static String qrcToLrc(String qrc) {
        if (qrc == null || qrc.isEmpty()) return null;
        Pattern linePat = Pattern.compile("\\[(\\d+),(\\d+)\\]");
        Matcher lm = linePat.matcher(qrc);
        List<int[]> hits = new ArrayList<>();
        while (lm.find()) {
            try {
                hits.add(new int[]{lm.start(), lm.end(), Integer.parseInt(lm.group(1)), Integer.parseInt(lm.group(2))});
            } catch (Throwable ignored) {
            }
        }
        if (hits.isEmpty()) {
            // 可能是普通 LRC
            return (qrc.contains("[") && qrc.contains("]")) ? qrc : null;
        }
        Pattern wordPat = Pattern.compile("([^()\\r\\n]*)\\((\\d+),(\\d+)\\)");
        List<long[]> rows = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            int[] h = hits.get(i);
            int end = (i + 1 < hits.size()) ? hits.get(i + 1)[0] : qrc.length();
            String body = qrc.substring(h[1], Math.min(end, qrc.length()));
            Matcher wm = wordPat.matcher(body);
            StringBuilder text = new StringBuilder();
            while (wm.find()) {
                String ch = wm.group(1);
                if (ch == null) continue;
                text.append(ch);
            }
            String lineText = text.toString();
            if (lineText.isEmpty()) lineText = body.replaceAll("\\(\\d+,\\d+\\)", "");
            lineText = lineText.replace('\r', ' ').replace('\n', ' ').trim();
            if (lineText.isEmpty()) continue;
            rows.add(new long[]{h[2], 0});
            texts.add(lineText);
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) order.add(i);
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Long.compare(rows.get(a)[0], (rows.get(b))[0]);
            }
        });
        StringBuilder sb = new StringBuilder();
        for (int idx : order) sb.append('[').append(fmt(rows.get(idx)[0])).append(']').append(texts.get(idx)).append('\n');
        return sb.toString();
    }

    private static String fmt(long ms) {
        if (ms < 0) ms = 0;
        long min = ms / 60000L;
        long sec = (ms % 60000L) / 1000L;
        long cen = (ms % 1000L) / 10L;
        return String.format(Locale.US, "%02d:%02d.%02d", min, sec, cen);
    }

    private static int score(String wantTitle, String wantArtist, String gotTitle, String gotArtist) {
        int s = 0;
        String a = normTitle(wantTitle), b = normTitle(gotTitle);
        if (!a.isEmpty() && a.equals(b)) s += 60;
        else if (!a.isEmpty() && !b.isEmpty() && (b.contains(a) || a.contains(b))) s += 40;
        String wa = normArtist(cleanArtist(wantArtist)), ga = normArtist(gotArtist);
        if (!wa.isEmpty() && !wa.equals("未知歌手")) {
            if (!ga.isEmpty() && (ga.contains(wa) || wa.contains(ga))) s += 40;
        } else {
            s += 10;
        }
        return s;
    }

    private static String cleanArtist(String artist) {
        if (artist == null) return "";
        return artist.split("&|/|,|，|、|\\bfeat\\b|\\bft\\b|×")[0].trim();
    }

    private static String normArtist(String s) {
        return s == null ? "" : s.replaceAll("\\s", "").toLowerCase(Locale.ROOT);
    }

    private static String normTitle(String s) {
        return s == null ? "" : s.replaceAll("[（(\\[【][^)）\\]】]*[)）\\]】]", "").replaceAll("\\s", "").toLowerCase(Locale.ROOT);
    }

    private static boolean titleMatch(String want, String got) {
        String a = normTitle(want), b = normTitle(got);
        if (a.isEmpty() || b.isEmpty()) return false;
        return b.contains(a) || a.contains(b);
    }

    private static String cdata(String xml, String tag) {
        if (xml == null) return null;
        Matcher m = Pattern.compile("<" + tag + "[^>]*>[\\s\\S]*?<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>").matcher(xml);
        return m.find() ? m.group(1).trim() : null;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Throwable e) {
            return s == null ? "" : s;
        }
    }

    private static String httpGet(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", REF);
            if (conn.getResponseCode() != 200) return null;
            return read(conn.getInputStream());
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String httpPost(String url, String body) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", REF);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] b = body.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(b.length);
            conn.getOutputStream().write(b);
            conn.getOutputStream().flush();
            if (conn.getResponseCode() != 200) return null;
            return read(conn.getInputStream());
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String read(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), "UTF-8");
    }
}