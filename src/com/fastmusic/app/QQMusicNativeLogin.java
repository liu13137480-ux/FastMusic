package com.fastmusic.app;

import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.Charset;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.RSAPublicKeySpec;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 第七十二轮：QQ 音乐 App 扫码登录（原生协议）。
 * 流程：QIMEI 设备引导 -> musicu CreateQRCode 生成 QQ 音乐 App 专用二维码 ->
 * MQTT over WebSocket 监听 management.qrcode_login/<id> 事件 -> cookies 事件里的 musicid/token
 * 走 musicu LoginServer/Login 换 musickey -> 生成 QQ 插件变量（qqUin/qqAuthst/qqCookie）。
 */
final class QQMusicNativeLogin {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final SecureRandom RND = new SecureRandom();
    private static final String QIMEI_URL = "https://api.tencentmusic.com/tme/trpc/proxy";
    private static final String MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String QIMEI_SECRET = "ZdJqM15EeO2zWc08";
    private static final String QIMEI_APP_KEY = "0AND0HD6FE4HY80F";
    private static final String CHANNEL_ID = "10003505";
    private static final String PACKAGE_ID = "com.tencent.qqmusic";
    private static final String RSA_MODULUS_HEX =
            "c4231830a2eb5fc2827170641e79d80fec51bda9a22e4b4ab37d1f205a4ae44d928cda25879f66a3429051663312a12"
            + "7faf8a246bdaaf63918417e90d7c95b5908aa6a2d0f852e4a6770294a548ac1c2fe8f1f252fb826f4ac86ab9a00e7ce4"
            + "7d002a56e7c4b51eb889acc60ca6adbc9f72e81f4d31b1dd7464805264530ab1d";

    private static Device DEVICE;
    private static Session ACTIVE;

    private QQMusicNativeLogin() {}

    private static final class Device {
        String display, product = "iarim", device = "sagit", board = "eomam", model = "MI 6";
        String fingerprint, procVersion, imei, brand = "Xiaomi", androidId, openUdid;
        String osRelease = "10";
        int sdk = 29;
        String qimei, qimei36;
    }

    private static final class Session {
        String qrId;
        Ws ws;
    }

    // ==================== 对外接口 ====================

    static synchronized JSONObject startQr() {
        JSONObject out = new JSONObject();
        try {
            closeActiveLocked();
            Device dev = deviceLocked();
            ensureQimei(dev);
            JSONObject params = new JSONObject();
            params.put("tmeAppID", "qqmusic");
            params.put("ct", 11);
            params.put("cv", 14090008);
            JSONObject data = callMusicu(dev, "music.login.LoginServer", "CreateQRCode", params, null, null, null);
            if (data == null) throw new IllegalStateException("CreateQRCode 返回为空");
            String qrId = data.optString("qrcodeID", "");
            String qrcode = data.optString("qrcode", "");
            int comma = qrcode.indexOf(',');
            if (comma >= 0) qrcode = qrcode.substring(comma + 1);
            if (qrId.isEmpty() || qrcode.isEmpty()) throw new IllegalStateException("QQ 音乐二维码数据不完整");

            Session ses = new Session();
            ses.qrId = qrId;
            ses.ws = Ws.open("mu.y.qq.com", "/ws/handshake", qrId);
            ACTIVE = ses;

            out.put("ok", true);
            out.put("session", qrId);
            out.put("qrImageBase64", qrcode);
            out.put("expiresIn", data.optInt("expiresIn", 180));
            out.put("hint", "请使用手机 QQ 音乐 App 扫一扫（我的 → 右上角设置 → 扫一扫）");
            return out;
        } catch (Throwable e) {
            closeActiveLocked();
            try {
                out.put("ok", false);
                out.put("error", "QQ 音乐扫码获取二维码失败：" + msg(e));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    /** 阻塞等待一段 MQTT 事件；MainActivity 后台线程每隔约 1.8 秒调用一次。 */
    static synchronized JSONObject poll(String qrId) {
        JSONObject out = new JSONObject();
        try {
            Session ses = ACTIVE;
            if (ses == null || qrId == null || !qrId.equals(ses.qrId)) {
                out.put("state", "failed");
                out.put("message", "二维码会话已失效，请点击刷新二维码");
                return out;
            }
            if (ses.ws == null) {
                out.put("state", "failed");
                out.put("message", "二维码连接已断开，请点击刷新二维码");
                return out;
            }
            long deadline = System.currentTimeMillis() + 2600L;
            while (System.currentTimeMillis() < deadline) {
                MqttEvent ev = ses.ws.nextEvent(Math.max(300L, deadline - System.currentTimeMillis()));
                if (ev == null) continue;
                String type = ev.type == null ? "" : ev.type;
                if ("waiting".equals(type)) {
                    out.put("state", "pending");
                    out.put("message", "等待手机 QQ 音乐 App 扫码");
                    return out;
                }
                if ("scanned".equals(type)) {
                    out.put("state", "pending");
                    out.put("message", "已扫码，请在手机上确认登录");
                    return out;
                }
                if ("cookies".equals(type) || "authorized".equals(type)) {
                    String musicid = "";
                    String token = "";
                    if (ev.payload != null) {
                        JSONObject cks = ev.payload.optJSONObject("cookies");
                        if (cks != null) {
                            musicid = cookieValue(cks, "qqmusic_uin");
                            if (musicid.isEmpty()) musicid = cookieValue(cks, "uin");
                            if (musicid.isEmpty()) musicid = cookieValue(cks, "musicid");
                            token = cookieValue(cks, "qqmusic_key");
                            if (token.isEmpty()) token = cookieValue(cks, "musickey");
                            if (token.isEmpty()) token = cookieValue(cks, "qm_keyst");
                        }
                        if (musicid.isEmpty()) musicid = ev.payload.optString("musicid", ev.payload.optString("str_musicid", ""));
                        if (token.isEmpty()) token = ev.payload.optString("token", "");
                    }
                    if (musicid.isEmpty() || token.isEmpty()) {
                        out.put("state", "failed");
                        out.put("message", "扫码已确认，但登录票据缺失，请刷新重试");
                        return out;
                    }
                    Device dev = deviceLocked();
                    JSONObject param = new JSONObject();
                    param.put("musicid", "__MUSICID__");
                    param.put("qrCodeID", ses.qrId);
                    param.put("token", token);
                    JSONObject override = new JSONObject();
                    override.put("tmeLoginType", 6);
                    JSONObject cred = callMusicu(dev, "music.login.LoginServer", "Login", param, musicid, null, override);
                    if (cred == null) {
                        out.put("state", "failed");
                        out.put("message", "QQ 音乐登录凭证换取失败，请刷新重试");
                        return out;
                    }
                    String musickey = cred.optString("musickey", "");
                    String uid = cred.optString("str_musicid", "");
                    if (uid.isEmpty()) uid = cred.optString("musicid", "");
                    if (uid.isEmpty()) uid = musicid;
                    if (musickey.isEmpty()) {
                        out.put("state", "failed");
                        out.put("message", "QQ 音乐登录成功但未返回凭据，请刷新重试");
                        return out;
                    }
                    String cookie = "uin=" + uid + "; qqmusic_uin=" + uid + "; qm_keyst=" + musickey + "; qqmusic_key=" + musickey;
                    JSONObject vars = new JSONObject();
                    vars.put("qqUin", uid);
                    vars.put("qqAuthst", musickey);
                    vars.put("qqCookie", cookie);
                    out.put("state", "confirmed");
                    out.put("message", "QQ 音乐登录成功");
                    out.put("variables", vars);
                    closeActiveLocked();
                    return out;
                }
                if ("canceled".equals(type) || "loginFailed".equals(type)) {
                    out.put("state", "failed");
                    out.put("message", "手机上已取消登录，请刷新二维码重试");
                    closeActiveLocked();
                    return out;
                }
                if ("timeout".equals(type)) {
                    out.put("state", "expired");
                    out.put("message", "二维码已过期，请点击刷新二维码");
                    closeActiveLocked();
                    return out;
                }
            }
            out.put("state", "pending");
            out.put("message", "等待手机 QQ 音乐 App 扫码");
            return out;
        } catch (Throwable e) {
            try {
                out.put("state", "failed");
                out.put("message", "QQ 音乐扫码状态查询失败：" + msg(e));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    static synchronized void cancel() {
        closeActiveLocked();
    }

    private static void closeActiveLocked() {
        if (ACTIVE != null) {
            try {
                if (ACTIVE.ws != null) ACTIVE.ws.close();
            } catch (Throwable ignored) {
            }
            ACTIVE = null;
        }
    }

    // ==================== 设备 / QIMEI ====================

    private static Device deviceLocked() {
        if (DEVICE != null) return DEVICE;
        Device d = new Device();
        d.display = "QMAPI." + randDigits(6) + ".001";
        d.fingerprint = "xiaomi/iarim/sagit:10/eomam.200122.001/" + randDigits(7) + ":user/release-keys";
        d.procVersion = "Linux 5.4.0-54-generic-" + randHex(8) + " (android-build@google.com)";
        d.imei = randomImei();
        d.androidId = randHex(16);
        d.openUdid = randHex(32);
        DEVICE = d;
        return d;
    }

    private static void ensureQimei(Device d) throws Exception {
        if (d.qimei != null && !d.qimei.isEmpty() && d.qimei36 != null && !d.qimei36.isEmpty()) return;
        long now = System.currentTimeMillis();
        String cryptKey = randHex(16);
        byte[] keyBytes = cryptKey.getBytes(UTF8);
        String nonce = randHex(16);
        long timestamp = now / 1000L;
        byte[] encryptedKey = rsaPkcs1(keyBytes);
        String payload = buildQimeiPayload(d, now).toString();
        Cipher aes = Cipher.getInstance("AES/CBC/PKCS5Padding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(keyBytes));
        byte[] encPayload = aes.doFinal(payload.getBytes(UTF8));
        String keyB64 = android.util.Base64.encodeToString(encryptedKey, android.util.Base64.NO_WRAP);
        String paramsB64 = android.util.Base64.encodeToString(encPayload, android.util.Base64.NO_WRAP);
        String extra = "{\"appKey\":\"" + QIMEI_APP_KEY + "\"}";
        String sign = md5(keyB64 + paramsB64 + String.valueOf(timestamp * 1000L) + nonce + QIMEI_SECRET + extra);

        JSONObject qp = new JSONObject();
        qp.put("key", keyB64);
        qp.put("params", paramsB64);
        qp.put("time", String.valueOf(timestamp));
        qp.put("nonce", nonce);
        qp.put("sign", sign);
        qp.put("extra", extra);
        JSONObject body = new JSONObject();
        body.put("app", 0);
        body.put("os", 1);
        body.put("qimeiParams", qp);

        HttpResp r = httpPost(QIMEI_URL, body.toString(), new String[][]{
                {"method", "GetQimei"},
                {"service", "trpc.tme_datasvr.qimeiproxy.QimeiProxy"},
                {"appid", "qimei_qq_android"},
                {"sign", md5("qimei_qq_androidpzAuCmaFAaFaHrdakPjLIEqKrGnSOOvH" + String.valueOf(timestamp))},
                {"user-agent", "QQMusic"},
                {"timestamp", String.valueOf(timestamp)}
        }, null);
        if (r.status != 200) throw new IllegalStateException("QIMEI HTTP " + r.status + (r.err.isEmpty() ? "" : " " + r.err));
        JSONObject outer = parseMaybeObject(r.body);
        Object dataObj = outer.opt("data");
        JSONObject inner = parseMaybeObject(dataObj);
        JSONObject data = inner.optJSONObject("data");
        if (data == null) data = inner;
        String q16 = data.optString("q16", "");
        String q36 = data.optString("q36", "");
        if (q16.isEmpty() || q36.isEmpty()) throw new IllegalStateException("QIMEI 返回缺失（code=" + outer.optInt("code", -1) + "/" + inner.optInt("code", -1) + "）");
        d.qimei = q16;
        d.qimei36 = q36;
    }

    private static JSONObject buildQimeiPayload(Device d, long now) throws Exception {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        String uptime = fmt.format(new Date(now - randInt(14401) * 1000L));
        JSONObject reserved = new JSONObject();
        reserved.put("harmony", "0");
        reserved.put("clone", "0");
        reserved.put("containe", "");
        reserved.put("oz", "UhYmelwouA+V2nPWbOvLTgN2/m8jwGB+yUB5v9tysQg=");
        reserved.put("oo", "Xecjt+9S1+f8Pz2VLSxgpw==");
        reserved.put("kelong", "0");
        reserved.put("uptimes", uptime);
        reserved.put("multiUser", "0");
        reserved.put("bod", d.brand);
        reserved.put("dv", d.device);
        reserved.put("firstLevel", "");
        reserved.put("manufact", d.brand);
        reserved.put("name", d.model);
        reserved.put("host", "se.infra");
        reserved.put("kernel", d.procVersion);

        JSONObject p = new JSONObject();
        p.put("androidId", d.androidId);
        p.put("platformId", 1);
        p.put("appKey", QIMEI_APP_KEY);
        p.put("appVersion", "14.9.0.8");
        p.put("beaconIdSrc", beaconIdSrc(now));
        p.put("brand", d.brand);
        p.put("channelId", CHANNEL_ID);
        p.put("cid", "");
        p.put("imei", d.imei);
        p.put("imsi", "");
        p.put("mac", "");
        p.put("model", d.model);
        p.put("networkType", "unknown");
        p.put("oaid", "");
        p.put("osVersion", "Android " + d.osRelease + ",level " + d.sdk);
        p.put("qimei", "");
        p.put("qimei36", "");
        p.put("sdkVersion", "1.2.13.6");
        p.put("targetSdkVersion", "33");
        p.put("audit", "");
        p.put("userId", "{}");
        p.put("packageId", PACKAGE_ID);
        p.put("deviceType", "Phone");
        p.put("sdkName", "");
        p.put("reserved", reserved.toString());
        return p;
    }

    private static String beaconIdSrc(long now) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        String month = fmt.format(new Date(now)) + "-01";
        String first = randDigits(6);
        String second = randDigits(9);
        StringBuilder sb = new StringBuilder();
        for (int key = 1; key <= 40; key++) {
            sb.append("k").append(key).append(':');
            if (key == 3) sb.append("0000000000000000");
            else if (key == 4) sb.append(randHex(16).replace('0', '1'));
            else if (key == 1 || key == 2 || key == 13 || key == 14 || key == 17 || key == 18
                    || key == 21 || key == 22 || key == 25 || key == 26 || key == 29 || key == 30
                    || key == 33 || key == 34 || key == 37 || key == 38) sb.append(month).append(first).append('.').append(second);
            else sb.append(randInt(10000));
            sb.append(';');
        }
        return sb.toString();
    }

    private static byte[] rsaPkcs1(byte[] message) throws Exception {
        RSAPublicKeySpec spec = new RSAPublicKeySpec(new java.math.BigInteger(RSA_MODULUS_HEX, 16), java.math.BigInteger.valueOf(65537L));
        java.security.PublicKey pk = KeyFactory.getInstance("RSA").generatePublic(spec);
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, pk);
        return c.doFinal(message);
    }

    // ==================== musicu ====================

    private static JSONObject callMusicu(Device dev, String module, String method, JSONObject param,
                                         String exactMusicId, JSONObject credential, JSONObject overrides) throws Exception {
        JSONObject comm = new JSONObject();
        comm.put("ct", overrides != null && overrides.has("ct") ? overrides.opt("ct") : 11);
        comm.put("cv", overrides != null && overrides.has("cv") ? overrides.opt("cv") : 14090008);
        comm.put("v", 14090008);
        comm.put("chid", CHANNEL_ID);
        comm.put("tmeAppID", "qqmusic");
        comm.put("QIMEI", dev.qimei == null ? "" : dev.qimei);
        comm.put("QIMEI36", dev.qimei36 == null ? "" : dev.qimei36);
        comm.put("OpenUDID", dev.openUdid);
        comm.put("udid", dev.openUdid);
        comm.put("OpenUDID2", dev.openUdid);
        comm.put("aid", dev.androidId);
        comm.put("os_ver", dev.osRelease);
        comm.put("phonetype", dev.model);
        comm.put("devicelevel", String.valueOf(dev.sdk));
        comm.put("newdevicelevel", String.valueOf(dev.sdk));
        comm.put("rom", dev.fingerprint);
        if (overrides != null) {
            Iterator<String> it = overrides.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("ct".equals(k) || "cv".equals(k)) continue;
                comm.put(k, overrides.opt(k));
            }
        }
        JSONObject req0 = new JSONObject();
        req0.put("module", module);
        req0.put("method", method);
        req0.put("param", param);
        JSONObject body = new JSONObject();
        body.put("comm", comm);
        body.put("req_0", req0);
        String json = body.toString();
        if (exactMusicId != null && !exactMusicId.isEmpty() && exactMusicId.matches("\\d{1,30}")) {
            json = json.replace("\"__MUSICID__\"", exactMusicId);
        }
        String cookie = null;
        if (credential != null) {
            String uid = credential.optString("str_musicid", "");
            if (uid.isEmpty()) uid = credential.optString("musicid", "");
            String key = credential.optString("musickey", "");
            cookie = "uin=" + uid + "; qqmusic_uin=" + uid + "; qm_keyst=" + key + "; qqmusic_key=" + key;
        }
        String[][] headers = new String[][]{
                {"User-Agent", "QQMusic 14090008(android " + dev.osRelease + ")"},
                {"Content-Type", "application/json"}
        };
        HttpResp r = httpPost(MUSICU_URL, json, headers, cookie);
        if (r.status != 200) throw new IllegalStateException("musicu HTTP " + r.status + (r.err.isEmpty() ? "" : " " + r.err));
        JSONObject resp = parseMaybeObject(r.body);
        JSONObject item = resp.optJSONObject("req_0");
        int globalCode = resp.optInt("code", 0);
        int upCode = item == null ? 0 : item.optInt("code", 0);
        if (item == null || globalCode != 0 || upCode != 0) {
            throw new IllegalStateException(module + "/" + method + " 失败（" + globalCode + "/" + upCode + "）");
        }
        return item.optJSONObject("data");
    }

    // ==================== HTTP ====================

    private static final class HttpResp {
        int status;
        String body = "";
        String err = "";
    }

    private static HttpResp httpPost(String urlStr, String body, String[][] headers, String cookie) {
        HttpResp out = new HttpResp();
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(16000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json");
            if (headers != null) {
                for (String[] h : headers) {
                    if (h != null && h.length == 2) conn.setRequestProperty(h[0], h[1]);
                }
            }
            if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
            byte[] data = body.getBytes(UTF8);
            OutputStream os = conn.getOutputStream();
            os.write(data);
            os.flush();
            os.close();
            int status = conn.getResponseCode();
            InputStream in = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
            }
            out.status = status;
            out.body = new String(bos.toByteArray(), UTF8);
        } catch (Throwable e) {
            out.err = msg(e);
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static JSONObject parseMaybeObject(Object o) {
        if (o instanceof JSONObject) return (JSONObject) o;
        if (o instanceof String) {
            try {
                String s = ((String) o).trim();
                if (s.startsWith("{")) return new JSONObject(s);
            } catch (Throwable ignored) {
            }
        }
        return new JSONObject();
    }

    private static String md5(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest(s.getBytes(UTF8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    private static String cookieValue(JSONObject cookies, String key) {
        if (cookies == null) return "";
        Object o = cookies.opt(key);
        if (o == null) return "";
        if (o instanceof JSONObject) return ((JSONObject) o).optString("value", "");
        return String.valueOf(o);
    }

    private static String msg(Throwable e) {
        return e == null ? "未知错误" : (e.getMessage() == null ? String.valueOf(e) : e.getMessage());
    }

    private static int randInt(int max) {
        return max <= 1 ? 0 : RND.nextInt(max);
    }

    private static String randHex(int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(String.format(Locale.ROOT, "%x", RND.nextInt(16)));
        return sb.toString();
    }

    private static String randDigits(int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append((char) ('0' + RND.nextInt(10)));
        return sb.toString();
    }

    private static String randomImei() {
        int[] digits = new int[14];
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            digits[i] = RND.nextInt(10);
            int v = digits[i];
            if (i % 2 == 1) v = v * 2 > 9 ? v * 2 - 9 : v * 2;
            sum += v;
        }
        StringBuilder sb = new StringBuilder();
        for (int d : digits) sb.append(d);
        sb.append((10 - (sum % 10)) % 10);
        return sb.toString();
    }

    // ==================== WebSocket + MQTT ====================

    private static final class MqttEvent {
        String type;
        String raw;
        JSONObject payload;
    }

    private static final class Ws {
        private SSLSocket sock;
        private InputStream in;
        private OutputStream out;
        private byte[] pending = new byte[0];
        private long lastSentAt;

        static Ws open(String host, String path, String qrId) throws Exception {
            Ws ws = new Ws();
            ws.connect(host, path, qrId, 0);
            return ws;
        }

        private void connect(String host, String path, String qrId, int attempt) throws Exception {
            SSLSocketFactory sf = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket s = (SSLSocket) sf.createSocket();
            s.connect(new InetSocketAddress(host, 443), 10000);
            try {
                List<String> sup = new ArrayList<String>();
                for (String p : s.getSupportedProtocols()) sup.add(p);
                List<String> want = new ArrayList<String>();
                if (sup.contains("TLSv1.3")) want.add("TLSv1.3");
                if (sup.contains("TLSv1.2")) want.add("TLSv1.2");
                if (!want.isEmpty()) s.setEnabledProtocols(want.toArray(new String[0]));
            } catch (Throwable ignored) {
            }
            if (Build.VERSION.SDK_INT >= 24) {
                try {
                    SSLParameters sp = s.getSSLParameters();
                    sp.setEndpointIdentificationAlgorithm("HTTPS");
                    try {
                        java.util.List<javax.net.ssl.SNIServerName> sn = new ArrayList<javax.net.ssl.SNIServerName>();
                        sn.add(new javax.net.ssl.SNIHostName(host));
                        sp.setServerNames(sn);
                    } catch (Throwable ignored2) {
                    }
                    s.setSSLParameters(sp);
                } catch (Throwable ignored) {
                }
            }
            s.startHandshake();
            if (Build.VERSION.SDK_INT < 24) {
                try {
                    HostnameVerifier hv = HttpsURLConnection.getDefaultHostnameVerifier();
                    if (!hv.verify(host, s.getSession())) throw new IllegalStateException("证书域名校验失败");
                } catch (IllegalStateException ise) {
                    throw ise;
                } catch (Throwable ignored) {
                }
            }
            sock = s;
            in = s.getInputStream();
            out = s.getOutputStream();
            String key = android.util.Base64.encodeToString(randomBytes(16), android.util.Base64.NO_WRAP);
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + host + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Sec-WebSocket-Protocol: mqtt\r\n\r\n";
            out.write(req.getBytes(UTF8));
            out.flush();
            String head = readHttpHead();
            if (!head.contains(" 101 ")) throw new IllegalStateException("WebSocket 握手失败");

            // MQTT CONNECT
            byte[] connectPkt = buildConnect(qrId);
            sendFrame(0x2, connectPkt);
            s.setSoTimeout(20000);
            boolean connected = false;
            String redirect = null;
            long end = System.currentTimeMillis() + 20000L;
            while (System.currentTimeMillis() < end) {
                byte[] pkt = nextPacket(Math.max(100L, end - System.currentTimeMillis()));
                if (pkt == null) continue;
                int type = (pkt[0] >> 4) & 0x0f;
                if (type == 2) {
                    int[] rem = decodeVarint(pkt, 1);
                    int reason = pkt[1 + rem[0] + 1] & 0xff;
                    if (reason == 0) {
                        connected = true;
                        break;
                    }
                    redirect = connackReference(pkt, 1 + rem[0] + 2);
                    if ((reason == 0x9c || reason == 0x9d) && redirect != null && !redirect.isEmpty() && attempt < 3) {
                        close();
                        String np = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
                        int slash = np.lastIndexOf('/');
                        String last = np.substring(slash + 1);
                        if (last.contains(":")) np = np.substring(0, slash + 1) + redirect;
                        else np = np + "/" + redirect;
                        connect(host, np, qrId, attempt + 1);
                        return;
                    }
                    throw new IllegalStateException("MQTT 连接被拒绝（0x" + Integer.toHexString(reason) + "）");
                }
            }
            if (!connected) throw new IllegalStateException("MQTT 连接超时");

            // SUBSCRIBE
            sendFrame(0x2, buildSubscribe(qrId));
            end = System.currentTimeMillis() + 20000L;
            boolean subbed = false;
            while (System.currentTimeMillis() < end) {
                byte[] pkt = nextPacket(Math.max(100L, end - System.currentTimeMillis()));
                if (pkt == null) continue;
                int type = (pkt[0] >> 4) & 0x0f;
                if (type == 9) {
                    int rc = pkt[pkt.length - 1] & 0xff;
                    if (rc >= 0x80) throw new IllegalStateException("MQTT 订阅被拒绝（0x" + Integer.toHexString(rc) + "）");
                    subbed = true;
                    break;
                }
                if (type == 3) {
                    MqttEvent ev = parsePublish(pkt);
                    if (ev != null && ev.type != null) {
                        // 极少数情况下订阅确认前就收到事件：存入待处理队列
                        queuedEvent = ev;
                        subbed = true;
                        break;
                    }
                }
            }
            if (!subbed) throw new IllegalStateException("MQTT 订阅超时");
        }

        private MqttEvent queuedEvent;

        private String readHttpHead() throws Exception {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            int state = 0;
            while (state < 4) {
                int b = in.read();
                if (b < 0) throw new IllegalStateException("连接已关闭");
                bos.write(b);
                if ((state == 0 || state == 2) && b == '\r') state++;
                else if ((state == 1 || state == 3) && b == '\n') state++;
                else state = (b == '\r') ? 1 : 0;
                if (bos.size() > 16384) throw new IllegalStateException("WebSocket 握手响应过长");
            }
            return new String(bos.toByteArray(), UTF8);
        }

        private void sendFrame(int opcode, byte[] payload) throws Exception {
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            f.write(0x80 | opcode);
            int len = payload.length;
            if (len < 126) {
                f.write(0x80 | len);
            } else if (len < 65536) {
                f.write(0x80 | 126);
                f.write((len >> 8) & 0xff);
                f.write(len & 0xff);
            } else {
                f.write(0x80 | 127);
                for (int i = 7; i >= 0; i--) f.write((int) (((long) len >> (8 * i)) & 0xff));
            }
            byte[] mask = randomBytes(4);
            f.write(mask);
            byte[] masked = new byte[len];
            for (int i = 0; i < len; i++) masked[i] = (byte) (payload[i] ^ mask[i & 3]);
            f.write(masked);
            out.write(f.toByteArray());
            out.flush();
            lastSentAt = System.currentTimeMillis();
        }

        private ByteArrayOutputStream frameBuf;

        private MqttEvent nextEvent(long timeoutMs) throws Exception {
            if (queuedEvent != null) {
                MqttEvent e = queuedEvent;
                queuedEvent = null;
                return e;
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                if (System.currentTimeMillis() - lastSentAt > 25000L) {
                    sendFrame(0x2, new byte[]{(byte) 0xC0, 0x00});
                }
                byte[] pkt = extractPacket();
                while (pkt != null) {
                    int type = (pkt[0] >> 4) & 0x0f;
                    if (type == 3) {
                        MqttEvent ev = parsePublish(pkt);
                        if (ev != null && ev.type != null) return ev;
                    }
                    pkt = extractPacket();
                }
                int remain = (int) Math.max(50L, deadline - System.currentTimeMillis());
                try {
                    sock.setSoTimeout(remain);
                } catch (Throwable ignored) {
                }
                try {
                    readOneFrame();
                } catch (java.net.SocketTimeoutException te) {
                    return null;
                }
            }
            return null;
        }

        private void readOneFrame() throws Exception {
            int b0 = in.read();
            if (b0 < 0) throw new java.io.EOFException("WebSocket 连接已断开");
            int b1 = in.read();
            if (b1 < 0) throw new java.io.EOFException("WebSocket 连接已断开");
            int opcode = b0 & 0x0f;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7f;
            if (len == 126) {
                len = ((long) readByte() << 8) | readByte();
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | readByte();
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                readFully(mask);
            }
            if (len > 4 * 1024 * 1024) throw new IllegalStateException("WebSocket 帧过大");
            byte[] data = new byte[(int) len];
            readFully(data);
            if (masked) {
                for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
            }
            if (opcode == 8) throw new IllegalStateException("WebSocket 连接已关闭");
            if (opcode == 9) {
                sendFrame(0xA, data);
                return;
            }
            if (opcode == 2 || opcode == 0) {
                if (frameBuf == null) frameBuf = new ByteArrayOutputStream();
                frameBuf.write(data);
                if ((b0 & 0x80) != 0) {
                    byte[] whole = frameBuf.toByteArray();
                    frameBuf = null;
                    pending = concat(pending, whole);
                }
            }
        }

        private int readByte() throws Exception {
            int b = in.read();
            if (b < 0) throw new java.io.EOFException("WebSocket 连接已断开");
            return b;
        }

        private void readFully(byte[] buf) throws Exception {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n <= 0) throw new java.io.EOFException("WebSocket 连接已断开");
                off += n;
            }
        }

        private byte[] nextPacket(long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                byte[] pkt = extractPacket();
                if (pkt != null) return pkt;
                try {
                    sock.setSoTimeout((int) Math.max(50L, deadline - System.currentTimeMillis()));
                } catch (Throwable ignored) {
                }
                try {
                    readOneFrame();
                } catch (java.net.SocketTimeoutException te) {
                    return null;
                }
            }
            return null;
        }

        private byte[] extractPacket() {
            if (pending.length < 2) return null;
            int[] vi = decodeVarint(pending, 1);
            if (vi == null) return null;
            int total = 1 + vi[0] + vi[1];
            if (pending.length < total) return null;
            byte[] pkt = new byte[total];
            System.arraycopy(pending, 0, pkt, 0, total);
            byte[] rest = new byte[pending.length - total];
            System.arraycopy(pending, total, rest, 0, rest.length);
            pending = rest;
            return pkt;
        }

        void close() {
            try {
                if (sock != null) sock.close();
            } catch (Throwable ignored) {
            }
            sock = null;
            in = null;
            out = null;
        }
    }

    private static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        RND.nextBytes(b);
        return b;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** 返回 {varint字节数, 值}；不完整返回 null。 */
    private static int[] decodeVarint(byte[] b, int off) {
        int value = 0, mult = 1;
        for (int i = 0; i < 4; i++) {
            if (off + i >= b.length) return null;
            int digit = b[off + i] & 0xff;
            value += (digit & 0x7f) * mult;
            if ((digit & 0x80) == 0) return new int[]{i + 1, value};
            mult *= 128;
        }
        throw new IllegalStateException("MQTT 变长整数非法");
    }

    private static byte[] varint(int v) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int x = v;
        do {
            int d = x % 128;
            x = x / 128;
            if (x > 0) d |= 0x80;
            bos.write(d);
        } while (x > 0);
        return bos.toByteArray();
    }

    private static void writeUtf8(ByteArrayOutputStream bos, String s) throws Exception {
        byte[] b = (s == null ? "" : s).getBytes(UTF8);
        bos.write((b.length >> 8) & 0xff);
        bos.write(b.length & 0xff);
        bos.write(b);
    }

    private static byte[] wrapPacket(int header, byte[] body) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(header);
        byte[] len = varint(body.length);
        bos.write(len, 0, len.length);
        bos.write(body, 0, body.length);
        return bos.toByteArray();
    }

    private static byte[] encodeProperties(String authMethod, String[][] props) throws Exception {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        if (authMethod != null) {
            data.write(0x15);
            writeUtf8(data, authMethod);
        }
        if (props != null) {
            for (String[] kv : props) {
                if (kv == null || kv.length < 2) continue;
                data.write(0x26);
                writeUtf8(data, kv[0]);
                writeUtf8(data, kv[1]);
            }
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] dl = data.toByteArray();
        byte[] len = varint(dl.length);
        bos.write(len, 0, len.length);
        bos.write(dl, 0, dl.length);
        return bos.toByteArray();
    }

    private static byte[] buildConnect(String qrId) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeUtf8(body, "MQTT");
        body.write(0x05);
        body.write(0x02);
        body.write(0x00);
        body.write(0x2d);
        byte[] props = encodeProperties("pass", new String[][]{
                {"tmeAppID", "qqmusic"},
                {"business", "management"},
                {"hashTag", qrId},
                {"clientTag", "management.user"},
                {"userID", qrId}
        });
        body.write(props, 0, props.length);
        writeUtf8(body, String.valueOf(System.currentTimeMillis()) + randDigits(4));
        return wrapPacket(0x10, body.toByteArray());
    }

    private static byte[] buildSubscribe(String qrId) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(0x00);
        body.write(0x01);
        byte[] props = encodeProperties(null, new String[][]{
                {"authorization", "tmelogin"},
                {"pubsub", "unicast"}
        });
        body.write(props, 0, props.length);
        writeUtf8(body, "management.qrcode_login/" + qrId);
        body.write(0x00);
        return wrapPacket(0x82, body.toByteArray());
    }

    private static final class Utf8Val {
        String value;
        int next;
    }

    private static Utf8Val readUtf8(byte[] b, int off, int end) {
        int len = ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
        int start = off + 2;
        int stop = Math.min(end, start + len);
        Utf8Val v = new Utf8Val();
        v.value = new String(b, start, Math.max(0, stop - start), UTF8);
        v.next = start + len;
        return v;
    }

    private static String connackReference(byte[] pkt, int off) {
        try {
            int[] len = decodeVarint(pkt, off);
            if (len == null) return null;
            int cursor = off + len[0];
            int end = Math.min(pkt.length, cursor + len[1]);
            while (cursor < end) {
                int id = pkt[cursor++] & 0xff;
                if (id == 0x1c || id == 0x1f) {
                    Utf8Val v = readUtf8(pkt, cursor, end);
                    if (id == 0x1c) return v.value;
                    cursor = v.next;
                } else {
                    cursor = skipProperty(pkt, cursor, end, id);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int skipProperty(byte[] b, int off, int end, int id) {
        if (id == 0x03 || id == 0x08 || id == 0x12 || id == 0x15 || id == 0x1a || id == 0x1c || id == 0x1f)
            return readUtf8(b, off, end).next;
        if (id == 0x13 || id == 0x21 || id == 0x22 || id == 0x23) return off + 2;
        if (id == 0x02 || id == 0x11 || id == 0x18 || id == 0x27) return off + 4;
        if (id == 0x01 || id == 0x17 || id == 0x19 || id == 0x24 || id == 0x25 || id == 0x28 || id == 0x29 || id == 0x2a)
            return off + 1;
        if (id == 0x09 || id == 0x16) {
            int len = ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
            return off + 2 + len;
        }
        if (id == 0x0b) {
            int[] v = decodeVarint(b, off);
            return off + (v == null ? 1 : v[0]);
        }
        return end;
    }

    private static MqttEvent parsePublish(byte[] pkt) {
        try {
            int[] rem = decodeVarint(pkt, 1);
            int cursor = 1 + rem[0];
            int end = pkt.length;
            Utf8Val topic = readUtf8(pkt, cursor, end);
            cursor = topic.next;
            int qos = (pkt[0] >> 1) & 0x03;
            if (qos > 0) cursor += 2;
            int[] propLen = decodeVarint(pkt, cursor);
            if (propLen == null) return null;
            cursor += propLen[0];
            int propEnd = Math.min(end, cursor + propLen[1]);
            String type = null;
            while (cursor < propEnd) {
                int id = pkt[cursor++] & 0xff;
                if (id == 0x26) {
                    Utf8Val k = readUtf8(pkt, cursor, propEnd);
                    Utf8Val v = readUtf8(pkt, k.next, propEnd);
                    if ("type".equals(k.value)) type = v.value;
                    cursor = v.next;
                } else {
                    cursor = skipProperty(pkt, cursor, propEnd, id);
                }
            }
            MqttEvent ev = new MqttEvent();
            ev.type = type;
            if (propEnd < end) {
                ev.raw = new String(pkt, propEnd, end - propEnd, UTF8);
                if (ev.raw.trim().startsWith("{")) {
                    try {
                        ev.payload = new JSONObject(ev.raw);
                    } catch (Throwable ignored) {
                    }
                }
            }
            return ev;
        } catch (Throwable e) {
            return null;
        }
    }
}