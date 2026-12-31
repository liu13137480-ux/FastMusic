package com.fastmusic.app;

import android.content.Context;

import java.io.File;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 酷狗新版加密（KGG / KGM v5，文件后缀 .kgg / .kgg.flac）密钥库读取。
 * 新版酷狗（KGG / KGM v5）的音频用 QMCv2 流加密，密钥不在文件里：
 * 文件头 0x44 处记录 32 位音频哈希（audioHash），酷狗把「audioHash -&gt; ekey」存在
 * App 私有目录的 MMKV 数据库 files/mmkv/mggkey_multi_process 里（Android 手机版）；
 * Windows 版存在 KGMusicV3.db。读取手机版密钥库需要 Root。
 * 另外也支持把别人手机上拷贝出来的 mggkey_multi_process 放到 下载/kugou/ 或 下载/ 目录里直接读取（不需要 Root）。
 * 只在本机内存解析，不上传任何内容。
 */
final class KugouKeys {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    private static final int MAX_DB_BYTES = 32 << 20;
    private static final String DB_NAME = "mggkey_multi_process";

    /** audioHash（小写 32 位十六进制）-&gt; base64 ekey 文本 */
    private static final Map<String, String> KEYS = new HashMap<>();
    private static volatile boolean loaded = false;
    private static volatile String dbg = "";

    private KugouKeys() {
    }

    static synchronized void invalidate() {
        KEYS.clear();
        loaded = false;
    }

    static synchronized int count() {
        ensureLoaded();
        return KEYS.size();
    }

    /** 仅桌面自测用：直接注入一条密钥。 */
    static synchronized void putKeyForTest(String audioHash, String ekey) {
        loaded = true;
        if (audioHash != null && ekey != null) KEYS.put(audioHash.trim().toLowerCase(Locale.ROOT), ekey);
    }

    static synchronized void clearForTest() {
        KEYS.clear();
        loaded = true;
    }

    /** 取某首歌（audioHash）对应的 ekey；找不到返回 null。必须在后台线程调用。 */
    static synchronized String ekeyFor(Context ctx, String audioHash) {
        if (audioHash == null) return null;
        String h = audioHash.trim().toLowerCase(Locale.ROOT);
        if (h.isEmpty()) return null;
        ensureLoaded();
        String v = KEYS.get(h);
        if (v != null) return v;
        for (Map.Entry<String, String> e : KEYS.entrySet()) {
            if (e.getKey().equalsIgnoreCase(h)) return e.getValue();
        }
        return null;
    }

    /** 最近一次加载密钥库的诊断摘要（用于解密失败时提示排查）。 */
    static String debugInfo() {
        return dbg;
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        dbg = "（正在读取酷狗密钥库…）";
        int nRead = 0;
        try {
            List<File> dbs = findMmkvFiles();
            for (File f : dbs) {
                try {
                    byte[] data = RootUtil.readAll(f, MAX_DB_BYTES);
                    if (data != null && data.length > 0) {
                        nRead++;
                        parseMmkvInto(data, KEYS);
                    }
                } catch (Throwable ignored) {
                }
            }
            dbg = "枚举密钥库文件 " + dbs.size() + " 个，读取成功 " + nRead + " 个，解析密钥 " + KEYS.size() + " 条";
        } catch (Throwable t) {
            dbg = "读取酷狗密钥库异常：" + t.getClass().getSimpleName();
        }
        // 没读到任何密钥时不缓存“空结果”，下次再解密会重新读（例如刚在酷狗里下载过新歌、或刚把 mggkey_multi_process 拷进来）
        if (KEYS.isEmpty()) loaded = false;
    }

    /**
     * 枚举酷狗密钥库文件：
     * 1) App 私有目录（手机版 / 轻量版等包名）files/mmkv/ 下的 mggkey_multi_process（需要 Root，走 data_mirror / data / user 多个挂载点，和 KuwoKeys 同样处理）；
     * 2) 公开目录（用户手动从别的手机拷过来的 mggkey_multi_process）：/sdcard/Download/kugou/、/sdcard/Download/ 等。
     * 全部走「单条字面量路径」命令，不用 shell 通配符。
     */
    private static List<File> findMmkvFiles() {
        List<File> out = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        LinkedHashSet<String> dirs = new LinkedHashSet<>();
        String[] pkgs = {"com.kugou.android", "com.kugou.android.lite", "com.kugou.android.elder", "com.kugou.android.tablet"};
        String[] pkgBases = {
                "/data_mirror/data_ce/null/0",
                "/data_mirror/data_de/null/0",
                "/data/data",
                "/data/user/0",
        };
        // 1) Root 列一遍包目录，凡是包名带 kugou 的都把它的 files/mmkv 加进来（兼容其它渠道包）
        if (RootUtil.cachedRoot()) {
            String[] bases = {"/data_mirror/data_ce/null/0", "/data/data", "/sdcard/Android/data",
                    "/storage/emulated/0/Android/data", "/data/media/0/Android/data"};
            for (String base : bases) {
                List<String> sub = RootUtil.listDirs(base);
                if (sub == null) continue;
                for (String s : sub) {
                    if (s.toLowerCase(Locale.ROOT).contains("kugou")) dirs.add(s + "/files/mmkv");
                }
            }
        }
        // 2) 已知包名的固定目录
        for (String p : pkgs) {
            for (String b : pkgBases) dirs.add(b + "/" + p + "/files/mmkv");
        }
        // 3) 列出 mmkv 目录里的文件（只收 mggkey* 密钥库文件）
        for (String d : dirs) {
            try {
                List<File> fs = RootUtil.listFiles(d);
                if (fs != null) {
                    for (File f : fs) addDb(out, seen, f);
                }
            } catch (Throwable ignored) {
            }
        }
        // 4) 直读兜底：列目录都失败时，直接猜常见的密钥库文件名
        if (out.isEmpty() && RootUtil.cachedRoot()) {
            for (String p : pkgs) {
                for (String b : pkgBases) addDb(out, seen, new File(b + "/" + p + "/files/mmkv/" + DB_NAME));
            }
        }
        // 5) 公开目录：用户手动拷贝出来的密钥库文件（无需 Root，普通文件读取即可）
        String[] pubDirs = {
                "/sdcard/Download/kugou", "/storage/emulated/0/Download/kugou",
                "/sdcard/Download", "/storage/emulated/0/Download",
                "/sdcard/kugou", "/storage/emulated/0/kugou"
        };
        for (String d : pubDirs) {
            try {
                List<File> fs = RootUtil.listFiles(d);
                if (fs != null) {
                    for (File f : fs) addDb(out, seen, f);
                }
            } catch (Throwable ignored) {
            }
            addDb(out, seen, new File(d + "/" + DB_NAME));
        }
        return out;
    }

    private static void addDb(List<File> out, java.util.HashSet<String> seen, File f) {
        String n = f.getName();
        if (n.endsWith(".crc") || n.startsWith(".")) return;
        String low = n.toLowerCase(Locale.ROOT);
        if (!low.equals(DB_NAME) && !low.startsWith("mggkey")) return;
        if (seen.add(f.getAbsolutePath())) out.add(f);
    }

    // ==================== MMKV 解析 ====================

    private static final class Entry {
        int offset;
        int size;
    }

    /**
     * 解析酷狗 MMKV 密钥库字节：键列表 = MMKV 条目序列（varint 键长 + 键名 + varint 容器长 + 容器）。
     * 键名是 32 位十六进制 audioHash，字符串值就是 base64 ekey（QQ 系 ekey，可能带 QQMusic EncV2 双层包装）。
     */
    static void parseMmkvInto(byte[] data, Map<String, String> out) {
        if (data == null || data.length < 16) return;
        LinkedHashMap<String, Entry> walk = new LinkedHashMap<>();
        walkMmkv(data, walk);
        for (Map.Entry<String, Entry> e : walk.entrySet()) {
            if (!isAudioHash(e.getKey())) continue;
            Entry sl = e.getValue();
            String txt = decodeEkeyText(data, sl.offset, sl.size);
            if (txt != null) out.put(e.getKey().toLowerCase(Locale.ROOT), txt);
        }
        // 兜底扫描：结构遍历没解析到任何键（或实际大小字段损坏）时，按「0x20 + 32 位十六进制键名」扫描
        if (out.isEmpty()) scanHexKeys(data, out);
    }

    /** 按 MMKV 文件结构逐条走：前 4 字节 actualSize（从第 4 字节起算），条目从偏移 8 开始。 */
    private static void walkMmkv(byte[] d, Map<String, Entry> table) {
        if (d.length < 16) return;
        long actualSize = le32(d, 0);
        long limitL = actualSize > 4 ? 4L + actualSize : d.length;
        int limit = (int) Math.min((long) d.length, limitL);
        if (limit <= 8) return;
        int cursor = 8;
        int guard = 0;
        while (cursor < limit && guard++ < 200000) {
            int[] p = new int[]{cursor};
            int keyLen = readVarint(d, limit, p);
            if (keyLen <= 0 || keyLen > 128 || keyLen > limit - p[0]) break;
            int ks = p[0];
            String key = printable(d, ks, keyLen);
            cursor = ks + keyLen;
            int[] q = new int[]{cursor};
            int containerLen = readVarint(d, limit, q);
            if (containerLen < 0 || containerLen > limit - q[0]) break;
            int cs = q[0];
            int ce = cs + containerLen;
            cursor = ce;
            if (key == null) continue;
            if (containerLen == 0) {
                table.remove(key); // MMKV 删除墓碑
                continue;
            }
            // 容器 = varint 内层长度 + 实际负载
            int[] r = new int[]{cs};
            int innerLen = readVarint(d, ce, r);
            if (innerLen >= 0 && r[0] + innerLen == ce) {
                Entry en = new Entry();
                en.offset = r[0];
                en.size = innerLen;
                table.put(key, en);
            } else {
                Entry en = new Entry();
                en.offset = cs;
                en.size = containerLen;
                table.put(key, en);
            }
        }
    }

    /** 兜底：在原始字节里找「长度前缀恰好 32（0x20）+ 32 位十六进制键名」，后接字符串容器（varint 内层长度 + 文本）。 */
    private static void scanHexKeys(byte[] d, Map<String, String> out) {
        for (int i = 0; i + 34 <= d.length; i++) {
            if ((d[i] & 0xFF) != 0x20) continue;
            int ks = i + 1;
            boolean hex = true;
            for (int j = 0; j < 32; j++) {
                char c = (char) (d[ks + j] & 0xFF);
                boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!ok) {
                    hex = false;
                    break;
                }
            }
            if (!hex) continue;
            String key = new String(d, ks, 32, LATIN1);
            // 键后紧跟容器：varint 容器长，容器内 varint 文本长 + 文本
            int[] p = new int[]{ks + 32};
            int containerLen = readVarint(d, d.length, p);
            if (containerLen <= 0 || containerLen > 4096 || containerLen > d.length - p[0]) continue;
            int cs = p[0];
            int ce = cs + containerLen;
            int[] q = new int[]{cs};
            int strLen = readVarint(d, ce, q);
            if (strLen <= 0 || q[0] + strLen > ce) continue;
            String txt = decodeEkeyText(d, q[0], strLen);
            if (txt != null) out.put(key.toLowerCase(Locale.ROOT), txt);
        }
    }

    /** 把 MMKV 字符串负载转成 ekey 文本（去引号/空白；不是合法 base64 就返回 null）。 */
    private static String decodeEkeyText(byte[] d, int off, int len) {
        if (len < 16 || off < 0 || off + len > d.length) return null;
        String s = new String(d, off, len, UTF8).trim();
        if (isEkeyText(s)) return s;
        return null;
    }

    private static boolean isAudioHash(String s) {
        if (s == null || s.length() != 32) return false;
        for (int i = 0; i < 32; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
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

    private static String printable(byte[] d, int off, int len) {
        if (len <= 0 || off < 0 || off + len > d.length) return null;
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            int c = d[off + i] & 0xFF;
            if (c < 0x20 || c > 0x7E) return null;
            sb.append((char) c);
        }
        return sb.toString();
    }

    private static long le32(byte[] b, int off) {
        if (off < 0 || off + 4 > b.length) return 0;
        return (b[off] & 0xFFL) | ((b[off + 1] & 0xFFL) << 8) | ((b[off + 2] & 0xFFL) << 16) | ((b[off + 3] & 0xFFL) << 24);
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