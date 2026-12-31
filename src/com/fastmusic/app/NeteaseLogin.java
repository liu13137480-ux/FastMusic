package com.fastmusic.app;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 第七十三轮：网易云音乐二维码登录原生实现。
 * 插件旧流程使用 qrcode type=3，手机确认后服务端会返回「请切换其他登录方式或升级新版本再试」；
 * 这里直接走标准的 type=1 网页扫码协议，拿 code=803 后把 cookie 写回插件变量 neteaseCookie。
 */
final class NeteaseLogin {
    private static final String UA = "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    private NeteaseLogin() {
    }

    static JSONObject startQr() {
        JSONObject out = new JSONObject();
        try {
            HttpResp r = request("https://interface.music.163.com/api/login/qrcode/unikey", "POST", "type=1");
            if (r.status != 200 || r.body == null) {
                out.put("ok", false);
                out.put("error", "网易云二维码获取失败（HTTP " + r.status + (r.err.isEmpty() ? "" : " " + r.err) + "）");
                return out;
            }
            JSONObject j = new JSONObject(r.body);
            int code = j.optInt("code", -1);
            String key = j.optString("unikey", "");
            if (code != 200 || key.isEmpty()) {
                out.put("ok", false);
                out.put("error", "网易云二维码获取失败：" + j.optString("message", "状态 " + code));
                return out;
            }
            out.put("ok", true);
            out.put("session", key);
            out.put("qrText", "https://music.163.com/login?codekey=" + key);
            out.put("expiresIn", 180);
            return out;
        } catch (Throwable e) {
            try {
                out.put("ok", false);
                out.put("error", "网易云二维码获取失败：" + String.valueOf(e.getMessage()));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    static JSONObject poll(String key) {
        JSONObject out = new JSONObject();
        try {
            if (key == null || key.isEmpty()) {
                out.put("state", "failed");
                out.put("message", "网易云扫码会话为空，请刷新二维码");
                return out;
            }
            String body = "key=" + URLEncoder.encode(key, "UTF-8") + "&type=1";
            HttpResp r = request("https://interface.music.163.com/api/login/qrcode/client/login", "POST", body);
            if (r.status != 200 || r.body == null) {
                out.put("state", "failed");
                out.put("message", "网易云登录查询失败（HTTP " + r.status + (r.err.isEmpty() ? "" : " " + r.err) + "）");
                return out;
            }
            JSONObject j = new JSONObject(r.body);
            int code = j.optInt("code", -1);
            String msg = j.optString("message", "");
            if (code == 801) {
                out.put("state", "pending");
                out.put("message", "等待手机扫码");
                return out;
            }
            if (code == 802) {
                out.put("state", "pending");
                out.put("message", "已扫码，请在手机上确认");
                return out;
            }
            if (code == 800) {
                out.put("state", "expired");
                out.put("message", "二维码已过期，请点击刷新二维码");
                return out;
            }
            if (code == 803) {
                String cookie = j.optString("cookie", "");
                if (cookie == null) cookie = "";
                cookie = cookie.trim();
                if (!cookie.isEmpty()) {
                    // 兼容 JSON 里 cookie 是数组/字符串两种返回
                    cookie = cookie.replaceAll("\\s*\\r?\\n\\s*", "; ");
                }
                String headerCookies = joinSetCookies(r.setCookies);
                if (cookie.isEmpty()) {
                    cookie = headerCookies;
                } else if (!headerCookies.isEmpty() && !cookie.contains("MUSIC_U=")) {
                    cookie = cookie + "; " + headerCookies;
                }
                if (!cookie.contains("MUSIC_U=")) {
                    out.put("state", "failed");
                    out.put("message", "登录已确认但未返回网易云 Cookie，请刷新重试");
                    return out;
                }
                MusicFreeEngine.saveCookieHeader("https://music.163.com/", cookie);
                JSONObject vars = new JSONObject();
                vars.put("neteaseCookie", cookie);
                out.put("state", "confirmed");
                out.put("message", "网易云登录成功");
                out.put("variables", vars);
                return out;
            }
            out.put("state", "failed");
            out.put("message", msg.isEmpty() ? ("网易云扫码登录失败（状态 " + code + "）") : msg);
            return out;
        } catch (Throwable e) {
            try {
                out.put("state", "failed");
                out.put("message", "网易云登录失败：" + String.valueOf(e.getMessage()));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    private static String joinSetCookies(List<String> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String sc : list) {
            if (sc == null) continue;
            int semi = sc.indexOf(';');
            String nv = (semi >= 0 ? sc.substring(0, semi) : sc).trim();
            if (nv.isEmpty()) continue;
            if (sb.length() > 0) sb.append("; ");
            sb.append(nv);
        }
        return sb.toString();
    }

    private static final class HttpResp {
        int status;
        String body = "";
        String err = "";
        List<String> setCookies = new ArrayList<String>();
    }

    private static HttpResp request(String urlStr, String method, String body) {
        HttpResp out = new HttpResp();
        URL current;
        try {
            current = new URL(urlStr);
        } catch (Throwable e) {
            out.err = String.valueOf(e.getMessage());
            return out;
        }
        String curMethod = method;
        String curBody = body;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = null;
            try {
                URL u = current;
                conn = (HttpURLConnection) u.openConnection();
                conn.setConnectTimeout(9000);
                conn.setReadTimeout(15000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod(curMethod);
                conn.setRequestProperty("User-Agent", UA);
                conn.setRequestProperty("Accept", "application/json, text/plain, */*");
                conn.setRequestProperty("Referer", "https://music.163.com/");
                conn.setRequestProperty("Origin", "https://music.163.com");
                if (curBody != null && !"GET".equals(curMethod)) {
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
                    byte[] data = curBody.getBytes("UTF-8");
                    OutputStream os = conn.getOutputStream();
                    os.write(data);
                    os.flush();
                    os.close();
                }
                int status = conn.getResponseCode();
                Map<String, List<String>> hf = conn.getHeaderFields();
                String location = null;
                if (hf != null) {
                    for (Map.Entry<String, List<String>> e : hf.entrySet()) {
                        String k = e.getKey();
                        if (k == null || e.getValue() == null) continue;
                        if ("Set-Cookie".equalsIgnoreCase(k)) {
                            out.setCookies.addAll(e.getValue());
                        } else if ("Location".equalsIgnoreCase(k) && !e.getValue().isEmpty()) {
                            location = e.getValue().get(0);
                        }
                    }
                }
                if ((status == 301 || status == 302 || status == 303 || status == 307 || status == 308)
                        && location != null && !location.isEmpty() && hop < 5) {
                    URL next = new URL(u, location);
                    if (status == 301 || status == 302 || status == 303) {
                        curMethod = "GET";
                        curBody = null;
                    }
                    current = next;
                    continue;
                }
                InputStream in = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                if (in != null) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                }
                out.status = status;
                out.body = new String(bos.toByteArray(), "UTF-8");
                return out;
            } catch (Throwable e) {
                out.err = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                return out;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        out.err = "too many redirects";
        return out;
    }
}