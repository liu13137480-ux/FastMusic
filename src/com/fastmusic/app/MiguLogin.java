package com.fastmusic.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 第七十一轮：咪咕音乐二维码登录原生实现。
 * 当前订阅里的咪咕插件已移除 loginMethods/qrcode 支持，仅保留手动填 miguToken，
 * 因此宿主直接对接咪咕通行证二维码接口，扫码确认后换取 pacmtoken 并写回插件变量 miguToken。
 */
final class MiguLogin {
    private static final String UA = "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    private static final Map<String, String> COOKIES = new HashMap<String, String>();

    private MiguLogin() {}

    static JSONObject startQr() {
        JSONObject out = new JSONObject();
        try {
            synchronized (COOKIES) {
                COOKIES.clear();
            }
            HttpResp r = request("https://passport.migu.cn/api/qrcWeb/qrcLogin?sourceID=220015", "POST",
                    "isAsync=true&sourceid=220015");
            if (r.status != 200 || r.body == null) {
                out.put("ok", false);
                out.put("error", "咪咕二维码获取失败（HTTP " + r.status + (r.err.isEmpty() ? "" : " " + r.err) + "）");
                return out;
            }
            JSONObject j = new JSONObject(r.body);
            int status = j.optInt("status", -1);
            JSONObject res = j.optJSONObject("result");
            if (status != 2000 || res == null) {
                out.put("ok", false);
                out.put("error", "咪咕二维码获取失败：" + j.optString("message", "状态 " + status));
                return out;
            }
            String qrUrl = res.optString("qrcUrl", "");
            String session = res.optString("qrc_sessionid", "");
            if (qrUrl.isEmpty() || session.isEmpty()) {
                out.put("ok", false);
                out.put("error", "咪咕二维码返回内容不完整");
                return out;
            }
            out.put("ok", true);
            out.put("session", session);
            // 咪咕手机 App 扫到 UUID=mg 的二维码后，会用二维码里的 sessionid 调 aiChangLogin；
            // 官方 qrcLogin 返回的二维码把 sessionid 写成占位符 mg，手机端会提示「TV扫码登录失败」。
            // 这里解出二维码内容，把 sessionid 换成这次 qrc_sessionid 后由极速音乐重新绘制二维码。
            String patched = patchQrSession(qrUrl, session);
            if (!patched.isEmpty()) out.put("qrText", patched);
            else out.put("qrUrl", qrUrl);
            out.put("target", "https://passport.migu.cn/");
            return out;
        } catch (Throwable e) {
            try {
                out.put("ok", false);
                out.put("error", "咪咕二维码获取失败：" + String.valueOf(e.getMessage()));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    static JSONObject poll(String sessionId) {
        JSONObject out = new JSONObject();
        try {
            if (sessionId == null || sessionId.isEmpty()) {
                out.put("state", "failed");
                out.put("message", "咪咕扫码会话为空，请刷新二维码");
                return out;
            }
            String body = "isAsync=true&sourceid=220015&qrc_sessionid=" + URLEncoder.encode(sessionId, "UTF-8");
            HttpResp r = request("https://passport.migu.cn/api/qrcWeb/qrcquery", "POST", body);
            if (r.status != 200 || r.body == null) {
                out.put("state", "failed");
                out.put("message", "咪咕登录查询失败（HTTP " + r.status + (r.err.isEmpty() ? "" : " " + r.err) + "）");
                return out;
            }
            JSONObject j = new JSONObject(r.body);
            int status = j.optInt("status", -1);
            String msg = j.optString("message", "");
            JSONObject res = j.optJSONObject("result");
            if (status == 4074) {
                out.put("state", "pending");
                out.put("message", "等待手机咪咕音乐扫码");
                return out;
            }
            if (status == 4073) {
                out.put("state", "pending");
                out.put("message", "已扫码，请在手机上确认登录");
                return out;
            }
            if (status == 2000) {
                String token = res == null ? "" : res.optString("token", "");
                if (token.isEmpty() && res != null) {
                    for (String k : new String[]{"resToken", "accessToken", "tokenVal"}) {
                        String v = res.optString(k, "");
                        if (!v.isEmpty()) {
                            token = v;
                            break;
                        }
                    }
                }
                if (token.isEmpty()) {
                    out.put("state", "failed");
                    out.put("message", "登录已确认但未返回令牌，请重试");
                    return out;
                }
                String validateUrl = "https://c.musicapp.migu.cn/user/h5/token-validate/v3.0?token="
                        + URLEncoder.encode(token, "UTF-8") + "&type=2&sourceId=220015";
                HttpResp vr = request(validateUrl, "GET", null);
                String pac = extractPac(vr.body);
                if (pac.isEmpty()) {
                    synchronized (COOKIES) {
                        String c = COOKIES.get("pacmtoken");
                        if (c != null && !c.isEmpty()) pac = c;
                    }
                }
                if (pac.isEmpty()) {
                    out.put("state", "failed");
                    out.put("message", "登录已确认但未获取到咪咕令牌(pacmtoken)，请重试");
                    return out;
                }
                JSONObject vars = new JSONObject();
                vars.put("miguToken", pac);
                out.put("state", "confirmed");
                out.put("message", "咪咕登录成功");
                out.put("variables", vars);
                return out;
            }
            out.put("state", "failed");
            out.put("message", msg.isEmpty() ? ("咪咕扫码登录失败（状态 " + status + "）") : msg);
            return out;
        } catch (Throwable e) {
            try {
                out.put("state", "failed");
                out.put("message", "咪咕登录失败：" + String.valueOf(e.getMessage()));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    private static String patchQrSession(String dataUrl, String session) {
        if (dataUrl == null || dataUrl.trim().isEmpty() || session == null || session.isEmpty()) return "";
        try {
            String raw = dataUrl.trim();
            int comma = raw.indexOf(',');
            if (raw.startsWith("data:") && comma > 0) raw = raw.substring(comma + 1);
            byte[] bytes = Base64.decode(raw, Base64.DEFAULT);
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp == null) return "";
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int[] pixels = new int[w * h];
            bmp.getPixels(pixels, 0, w, 0, 0, w, h);
            bmp.recycle();
            RGBLuminanceSource src = new RGBLuminanceSource(w, h, pixels);
            Result res = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(src)));
            String text = res == null ? "" : res.getText();
            if (text == null || !text.contains("UUID=mg")) return "";
            String enc = URLEncoder.encode(session, "UTF-8");
            if (Pattern.compile("[?&]sessionid=[^&]*").matcher(text).find()) {
                return text.replaceAll("([?&])sessionid=[^&]*", "$1sessionid=" + Matcher.quoteReplacement(enc));
            }
            return text + (text.contains("?") ? "&" : "?") + "sessionid=" + enc;
        } catch (Throwable e) {
            return "";
        }
    }

    private static String extractPac(String body) {
        if (body == null || body.isEmpty()) return "";
        try {
            if (body.trim().startsWith("{")) {
                JSONObject j = new JSONObject(body);
                String p = findString(j, "pacmtoken");
                if (!p.isEmpty()) return p;
            }
        } catch (Throwable ignored) {
        }
        try {
            Matcher m = Pattern.compile("(?i)pacmtoken[\"'\\s:=]+([A-Za-z0-9%._\\-]{8,})").matcher(body);
            if (m.find()) return m.group(1);
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String findString(Object node, String key) {
        if (node == null) return "";
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            String direct = o.optString(key, "");
            if (!direct.isEmpty()) return direct;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String r = findString(o.opt(it.next()), key);
                if (!r.isEmpty()) return r;
            }
        } else if (node instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String r = findString(a.opt(i), key);
                if (!r.isEmpty()) return r;
            }
        }
        return "";
    }

    private static final class HttpResp {
        int status;
        String body = "";
        String err = "";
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
                conn.setRequestProperty("Referer", "https://passport.migu.cn/");
                String ck = cookieHeader();
                if (!ck.isEmpty()) conn.setRequestProperty("Cookie", ck);
                if (curBody != null && !"GET".equals(curMethod)) {
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    byte[] data = curBody.getBytes("UTF-8");
                    OutputStream os = conn.getOutputStream();
                    os.write(data);
                    os.flush();
                    os.close();
                }
                int status = conn.getResponseCode();
                Map<String, List<String>> hf = conn.getHeaderFields();
                List<String> setCookies = null;
                String location = null;
                if (hf != null) {
                    for (Map.Entry<String, List<String>> e : hf.entrySet()) {
                        String k = e.getKey();
                        if (k == null || e.getValue() == null) continue;
                        if ("Set-Cookie".equalsIgnoreCase(k)) {
                            if (setCookies == null) setCookies = new ArrayList<String>();
                            setCookies.addAll(e.getValue());
                        } else if ("Location".equalsIgnoreCase(k) && !e.getValue().isEmpty()) {
                            location = e.getValue().get(0);
                        }
                    }
                }
                if (setCookies != null) saveCookies(setCookies);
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

    private static void saveCookies(List<String> values) {
        synchronized (COOKIES) {
            for (String sc : values) {
                if (sc == null) continue;
                int semi = sc.indexOf(';');
                String nv = semi >= 0 ? sc.substring(0, semi) : sc;
                int eq = nv.indexOf('=');
                if (eq > 0) COOKIES.put(nv.substring(0, eq).trim(), nv.substring(eq + 1).trim());
            }
        }
    }

    private static String cookieHeader() {
        synchronized (COOKIES) {
            if (COOKIES.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : COOKIES.entrySet()) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            return sb.toString();
        }
    }
}

