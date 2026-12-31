package com.fastmusic.app;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 酷我新版加密（KWMv2，文件后缀 .mflac / .mgg）密钥库读取：
 * 酷我把每首歌的 ekey 存在 MMKV 数据库里（键名 sec_ekey#&lt;rid&gt;-&lt;音质&gt;），
 * 位于 App 私有目录（手机版 cn.kuwo.player、车机版 cn.kuwo.kwmusiccar），读取需要 Root。
 * 只在本机内存解析，不上传任何内容。
 */
final class KuwoKeys {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    /** 键名实测有两种：手机版 sec_ekey#&lt;rid&gt;-&lt;音质&gt;，车机版 sec_ekey@kuwo@&lt;rid&gt;-&lt;音质&gt; */
    private static final Pattern EKEY_KEY = Pattern.compile("^sec_ekey[^0-9]*?(\\d+)-([0-9A-Za-z_]+)$");
    private static final byte[] EKEY_MARK = "sec_ekey".getBytes(UTF8);
    private static final int MAX_DB_BYTES = 32 << 20;

    /** "rid-音质数字" -&gt; ekey */
    private static final Map<String, String> KEYS = new HashMap<>();
    private static volatile boolean loaded = false;

    private KuwoKeys() {
    }

    static synchronized void invalidate() {
        KEYS.clear();
        loaded = false;
    }

    static synchronized boolean hasAnyKey() {
        return !KEYS.isEmpty();
    }

    /** 仅桌面自测用：直接注入一条密钥。 */
    static synchronized void putKeyForTest(long rid, int quality, String ekey) {
        loaded = true;
        KEYS.put(rid + "-" + quality, ekey);
    }

    static synchronized void clearForTest() {
        KEYS.clear();
        loaded = true;
    }

    /** 取某首歌（资源 id + 音质 id）对应的 ekey；找不到返回 null。必须在后台线程调用。 */
    static synchronized String ekeyFor(Context ctx, long rid, int quality) {
        ensureLoaded();
        String k = rid + "-" + quality;
        String v = KEYS.get(k);
        if (v != null) return v;
        // 音质对不上时退而求其次：同一 rid 的任一密钥
        for (Map.Entry<String, String> e : KEYS.entrySet()) {
            if (e.getKey().startsWith(rid + "-")) return e.getValue();
        }
        return null;
    }

    /** 密钥库里的全部 ekey（去重）。车机版 .mflac/.mgg 文件头里没有 rid，解密时逐条试解。必须在后台线程调用。 */
    static synchronized List<String> allEkeys() {
        ensureLoaded();
        List<String> out = new ArrayList<>();
        for (String v : KEYS.values()) {
            if (v != null && !v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    private static volatile String dbg = "";

    /** 最近一次加载密钥库的诊断摘要（用于解密失败时提示排查）。 */
    static String debugInfo() {
        return dbg;
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        dbg = "（正在读取酷我密钥库…）";
        int nRead = 0, total = 0;
        try {
            List<File> dbs = findMmkvFiles();
            for (File f : dbs) {
                try {
                    byte[] data = RootUtil.readAll(f, MAX_DB_BYTES);
                    if (data != null && data.length > 0) {
                        nRead++;
                        total += data.length;
                        parseMmkvInto(data, KEYS);
                    }
                } catch (Throwable ignored) {
                }
            }
            dbg = "Root=" + RootUtil.diag() + "；枚举密钥库文件 " + dbs.size() + " 个，读取成功 " + nRead
                    + " 个（" + total + " 字节），解析出密钥 " + KEYS.size() + " 条";
        } catch (Throwable t) {
            dbg = "Root=" + RootUtil.diag() + "；读取密钥库异常：" + t.getClass().getSimpleName();
        }
        // 没读到任何密钥时不缓存“空结果”，下次再解密会重新读（例如刚在酷我里播放过新歌）
        if (KEYS.isEmpty()) loaded = false;
    }

    /** 已知文件名（直读兜底用） */
    private static final String[] DB_NAMES = {"kwcar", "kwmusic", "kuwo", "ekey", "ekey_kmflac", "ekey_kgm", "kwm"};

    /**
     * 枚举酷我（手机版 / 车机版 / 其他渠道包）的 mmkv 数据库文件。
     * 全部走「单条字面量路径」的 Root 命令（RootUtil.listFiles / listDirs 内部就是 ls -1p '&lt;路径&gt;'），
     * 这条路径在 App 内已验证可用；不使用 shell 通配符（* / 分号 / 多参数），避免不同 su 实现下行为不一致。
     *
     * 重要（MuMu/安卓12 实测）：App 通过 su 启动的 root shell 里，/data/data 只挂载了少数几个包
     * （ls /data/data 只有 com.fastmusic.app、com.google.android.gms），看不到 cn.kuwo.*；
     * 而同一进程里 /data_mirror/data_ce/null/0（Android 12+ 的数据镜像目录）能看到全部包，
     * 因此把 data_mirror 也作为一等候选路径（真机上 /data/data 可用时同样有效）。
     */
    private static List<File> findMmkvFiles() {
        List<File> out = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        java.util.LinkedHashSet<String> dirs = new java.util.LinkedHashSet<>();
        String[] pkgs = {"cn.kuwo.kwmusiccar", "cn.kuwo.player", "cn.kuwo.kwmusic", "cn.kuwo.bodian"};
        String[] pkgBases = {
                "/data_mirror/data_ce/null/0",
                "/data_mirror/data_de/null/0",
                "/data/data",
                "/data/user/0",
        };
        // 1) Root 列一遍包目录，凡是包名带 kuwo 的都把它的 files/mmkv 加进来（兼容其它包名）
        if (RootUtil.cachedRoot()) {
            String[] bases = {"/data_mirror/data_ce/null/0", "/data/data", "/sdcard/Android/data",
                    "/storage/emulated/0/Android/data", "/data/media/0/Android/data"};
            for (String base : bases) {
                List<String> sub = RootUtil.listDirs(base);
                if (sub == null) continue;
                for (String s : sub) {
                    if (s.toLowerCase(Locale.ROOT).contains("kuwo")) dirs.add(s + "/files/mmkv");
                }
            }
        }
        // 2) 已知包名的固定目录
        for (String p : pkgs) {
            for (String b : pkgBases) dirs.add(b + "/" + p + "/files/mmkv");
            dirs.add("/storage/emulated/0/Android/data/" + p + "/files/mmkv");
            dirs.add("/sdcard/Android/data/" + p + "/files/mmkv");
        }
        for (String d : dirs) {
            try {
                List<File> fs = RootUtil.listFiles(d);
                if (fs != null) {
                    for (File f : fs) addDb(out, seen, f);
                }
            } catch (Throwable ignored) {
            }
        }
        // 3) 直读兜底：列目录都失败时，直接猜几个常见的数据库文件名
        if (out.isEmpty() && RootUtil.cachedRoot()) {
            for (String p : pkgs) {
                for (String b : pkgBases) {
                    for (String n : DB_NAMES) addDb(out, seen, new File(b + "/" + p + "/files/mmkv/" + n));
                }
            }
        }
        return out;
    }

    private static void addDb(List<File> out, java.util.HashSet<String> seen, File f) {
        String n = f.getName();
        if (n.endsWith(".crc") || n.startsWith(".")) return;
        if (seen.add(f.getAbsolutePath())) out.add(f);
    }

    // ==================== MMKV 解析（与 UnlockMusic 的 MMKVParser 同规格） ====================

    /** 解析 MMKV 数据库字节，提取 sec_ekey#rid-quality -&gt; ekey。 */
    static Map<String, String> parseMmkv(byte[] data) {
        Map<String, String> out = new LinkedHashMap<>();
        parseMmkvInto(data, out);
        return out;
    }

    /**
     * 在 MMKV 原始字节里按 "sec_ekey" 标记定位键名，再按「容器长度 → 内层字符串长度 → UTF-8」取值。
     * 不依赖整库逐条对齐（真实库里 bool/int 等类型的编码长短不一，逐条解析容易错位）。
     */
    static void parseMmkvInto(byte[] data, Map<String, String> out) {
        if (data == null || data.length < 16) return;
        int from = 0;
        while (from < data.length) {
            int at = indexOf(data, EKEY_MARK, from);
            if (at < 0) break;
            from = at + EKEY_MARK.length;
            int ke = at;
            while (ke < data.length && isKeyChar(data[ke])) ke++;
            String key;
            try {
                key = new String(data, at, ke - at, UTF8);
            } catch (Throwable t) {
                continue;
            }
            Matcher m = EKEY_KEY.matcher(key);
            if (!m.matches()) continue;
            String ekey = readMmkvStringValue(data, ke);
            if (ekey == null) continue;
            String rid = m.group(1);
            String q = m.group(2);
            String digits = q.replaceAll("\\D", "");
            if (!digits.isEmpty() && digits.length() <= 9) {
                out.put(rid + "-" + Integer.parseInt(digits), ekey);
            }
            out.put(rid + "-" + q, ekey);
        }
    }

    private static boolean isKeyChar(byte b) {
        return (b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z') || (b >= '0' && b <= '9')
                || b == '@' || b == '_' || b == '#' || b == '-';
    }

    private static int indexOf(byte[] d, byte[] mark, int from) {
        int last = d.length - mark.length;
        outer:
        for (int i = Math.max(0, from); i <= last; i++) {
            for (int j = 0; j < mark.length; j++) {
                if (d[i + j] != mark[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** 读键后面的字符串值：varint(容器长度) 容器内 varint(字符串长度) + UTF-8。 */
    private static String readMmkvStringValue(byte[] d, int pos) {
        int[] p = new int[]{pos};
        int containerLen = readVarint(d, d.length, p);
        if (containerLen <= 0 || containerLen > d.length - p[0]) return null;
        int cstart = p[0];
        int cend = cstart + containerLen;
        int[] q = new int[]{cstart};
        int strLen = readVarint(d, cend, q);
        if (strLen > 0 && strLen <= cend - q[0]) {
            String s = new String(d, q[0], strLen, UTF8);
            if (isEkeyText(s)) return s;
        }
        // 兜底：容器内容本身就是 ekey 文本
        String s2 = new String(d, cstart, containerLen, UTF8);
        return isEkeyText(s2) ? s2 : null;
    }

    private static boolean isEkeyText(String s) {
        if (s == null || s.length() < 16) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '+' || c == '/' || c == '=' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    private static int readVarint(byte[] d, int end, int[] p) {
        int pos = p[0];
        if (pos >= end) return -1;
        long value = 0;
        int shift = 0;
        while (pos < end) {
            int b = d[pos++] & 0xFF;
            value |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) {
                p[0] = pos;
                if (value > Integer.MAX_VALUE) return -1;
                return (int) value;
            }
            shift += 7;
            if (shift > 35) break;
        }
        p[0] = pos;
        return -1;
    }
}