package com.fastmusic.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Enumeration;

/**
 * 局域网临时网页：弹窗打开期间启动，手机扫描二维码打开网页填写链接，
 * 提交后通过回调把链接送回车机弹窗；弹窗关闭即停止服务，不做任何持久监听。
 */
final class LanLinkServer {
    interface Callback {
        void onLink(String link);
    }

    private final String mode; // source / mf
    private final Callback callback;
    private ServerSocket server;
    private volatile boolean running;
    private Thread thread;
    private int port;

    LanLinkServer(String mode, Callback callback) {
        this.mode = mode == null ? "source" : mode;
        this.callback = callback;
    }

    private boolean isMf() {
        return "mf".equals(mode);
    }

    boolean start() {
        try {
            for (int p = 18765; p < 18790; p++) {
                try {
                    ServerSocket ss = new ServerSocket();
                    ss.setReuseAddress(true);
                    ss.bind(new InetSocketAddress("0.0.0.0", p));
                    server = ss;
                    port = p;
                    break;
                } catch (IOException ignored) {
                }
            }
            if (server == null) return false;
            running = true;
            thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    acceptLoop();
                }
            }, "FastMusic-LanLink");
            thread.setDaemon(true);
            thread.start();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (Throwable ignored) {
        }
        server = null;
    }

    int port() {
        return port;
    }

    String url() {
        if (port <= 0) return "";
        return "http://" + localIp() + ":" + port + "/";
    }

    private void acceptLoop() {
        while (running) {
            Socket s = null;
            try {
                ServerSocket ss = server;
                if (ss == null) break;
                s = ss.accept();
                s.setSoTimeout(5000);
                handle(s);
            } catch (Throwable ignored) {
            } finally {
                if (s != null) try {
                    s.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void handle(Socket s) throws IOException {
        InputStream in = s.getInputStream();
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int prev = 0, c;
        while ((c = in.read()) != -1) {
            head.write(c);
            if (prev == '\r' && c == '\n' && head.toString("ISO-8859-1").endsWith("\r\n\r\n")) break;
            prev = c;
            if (head.size() > 16384) break;
        }
        String headers = head.toString("ISO-8859-1");
        String[] lines = headers.split("\r\n");
        if (lines.length == 0) return;
        String[] first = lines[0].split(" ");
        if (first.length < 2) return;
        String method = first[0];
        String path = first[1];
        OutputStream os = s.getOutputStream();
        if ("/favicon.ico".equals(path)) {
            respond(os, 204, "image/x-icon", "");
            return;
        }
        if ("GET".equalsIgnoreCase(method) && (path.startsWith("/") && !path.startsWith("/submit"))) {
            respond(os, 200, "text/html; charset=utf-8", formHtml("", null));
            return;
        }
        if ("POST".equalsIgnoreCase(method) && path.startsWith("/submit")) {
            int len = 0;
            for (String ln : lines) {
                int colon = ln.indexOf(':');
                if (colon > 0 && "content-length".equalsIgnoreCase(ln.substring(0, colon).trim())) {
                    try {
                        len = Integer.parseInt(ln.substring(colon + 1).trim());
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (len < 0) len = 0;
            if (len > 32768) len = 32768;
            byte[] buf = new byte[len];
            int off = 0;
            while (off < len) {
                int n = in.read(buf, off, len - off);
                if (n <= 0) break;
                off += n;
            }
            String body = new String(buf, 0, off, "UTF-8");
            String link = "";
            for (String kv : body.split("&")) {
                if (kv.startsWith("link=")) {
                    try {
                        link = URLDecoder.decode(kv.substring(5), "UTF-8").trim();
                    } catch (Throwable ignored) {
                    }
                    break;
                }
            }
            if (link.isEmpty()) {
                respond(os, 200, "text/html; charset=utf-8", formHtml("", "请先粘贴分享链接再提交"));
                return;
            }
            respond(os, 200, "text/html; charset=utf-8", doneHtml(link));
            try {
                os.flush();
            } catch (Throwable ignored) {
            }
            if (callback != null) {
                try {
                    callback.onLink(link);
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        respond(os, 404, "text/plain; charset=utf-8", "404");
    }

    private void respond(OutputStream os, int code, String type, String body) throws IOException {
        byte[] data = body == null ? new byte[0] : body.getBytes("UTF-8");
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(code).append(code == 200 ? " OK" : (code == 204 ? " No Content" : " Not Found")).append("\r\n");
        sb.append("Content-Type: ").append(type).append("\r\n");
        sb.append("Content-Length: ").append(data.length).append("\r\n");
        sb.append("Cache-Control: no-store\r\n");
        sb.append("Connection: close\r\n\r\n");
        os.write(sb.toString().getBytes("ISO-8859-1"));
        if (data.length > 0) os.write(data);
        os.flush();
    }

    private String formHtml(String old, String error) {
        boolean mf = isMf();
        String title = mf ? "填写 MusicFree 音源链接" : "填写自定义音源链接";
        String hint = mf ? "粘贴 MusicFree 插件 .js / 订阅 .json / txt 地址列表链接" : "粘贴 JS 音源脚本 .js 链接或 URL 模板";
        String tip = mf ? "车机会自动下载、解析并启用该音源" : "车机会自动添加并启用该音源";
        String safeOld = esc(old);
        String err = error == null ? "" : "<div class=\"err\">" + esc(error) + "</div>";
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\">"
                + "<title>极速音乐 · " + title + "</title><style>"
                + "*{box-sizing:border-box}body{margin:0;background:#eef2fb;font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;color:#16203a;display:flex;min-height:100vh;align-items:center;justify-content:center;padding:20px}"
                + ".card{width:100%;max-width:520px;background:#fff;border-radius:22px;padding:26px 22px 22px;box-shadow:0 12px 40px rgba(28,55,120,.16)}"
                + "h1{font-size:22px;margin:0 0 6px;text-align:center;color:#2563eb}.sub{font-size:14px;line-height:1.6;color:#5b6785;text-align:center;margin:0 0 18px}"
                + "textarea{width:100%;height:150px;padding:14px;border-radius:14px;border:1.5px solid #cdd8f0;background:#f7f9ff;color:#16203a;font-size:16px;line-height:1.5;resize:vertical;outline:none}"
                + "textarea:focus{border-color:#2563eb;box-shadow:0 0 0 4px rgba(37,99,235,.12)}"
                + "button{width:100%;height:52px;margin-top:16px;border:none;border-radius:14px;background:linear-gradient(135deg,#2563eb,#6366f1);color:#fff;font-size:17px;font-weight:700;letter-spacing:1px}"
                + "button:active{transform:scale(.98)}.tip{font-size:13px;color:#7b86a3;text-align:center;margin:14px 0 0}"
                + ".err{margin:0 0 12px;padding:10px 12px;border-radius:12px;background:#fff1f0;color:#d93025;font-size:14px;text-align:center}"
                + "</style></head><body><div class=\"card\"><h1>极速音乐</h1><p class=\"sub\">" + title + "</p>" + err
                + "<form method=\"post\" action=\"/submit\"><textarea name=\"link\" required autofocus placeholder=\"" + esc(hint) + "\">" + safeOld + "</textarea>"
                + "<button type=\"submit\">提交到车机</button></form><p class=\"tip\">" + tip + " · 手机与车机需在同一局域网</p></div></body></html>";
    }

    private String doneHtml(String link) {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>已提交</title><style>"
                + "body{margin:0;background:#eef2fb;font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center;padding:20px}"
                + ".card{width:100%;max-width:520px;background:#fff;border-radius:22px;padding:32px 24px;text-align:center;box-shadow:0 12px 40px rgba(28,55,120,.16)}"
                + ".ok{width:64px;height:64px;line-height:64px;border-radius:50%;background:#e8f7ee;color:#16a34a;font-size:34px;margin:0 auto 14px;font-weight:700}"
                + "h1{font-size:22px;margin:0 0 8px;color:#16203a}p{font-size:15px;color:#5b6785;line-height:1.6;margin:0}"
                + ".link{margin-top:14px;padding:12px;border-radius:12px;background:#f4f7ff;color:#2563eb;font-size:13px;word-break:break-all}"
                + "</style></head><body><div class=\"card\"><div class=\"ok\">✓</div><h1>已提交到车机</h1>"
                + "<p>" + (isMf() ? "车机正在下载并解析 MusicFree 音源，可以关闭本页面了。" : "车机正在添加自定义音源，可以关闭本页面了。") + "</p>"
                + "<div class=\"link\">" + esc(link) + "</div></div></body></html>";
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    /** 获取当前局域网 IPv4（优先 Wi-Fi / 以太网）。 */
    static String localIp() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName() == null ? "" : ni.getName().toLowerCase();
                boolean likely = n.startsWith("wlan") || n.startsWith("wifi") || n.startsWith("eth") || n.startsWith("en");
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address)) continue;
                    if (a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ip == null || ip.startsWith("127.")) continue;
                    if (likely && a.isSiteLocalAddress()) return ip;
                    if (fallback == null && a.isSiteLocalAddress()) fallback = ip;
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback == null ? "127.0.0.1" : fallback;
    }
}