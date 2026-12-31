package com.fastmusic.app;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 加密音乐解密引擎（纯 Java 移植自 music-key 的公开算法，MIT）：
 * 网易云 .ncm；QQ 音乐 .mflac/.mgg/.qmc0~8/.tkm 等（QMC v1 静态密钥 + v2 Map/RC4，EKey 内嵌解析）；
 * 酷狗 .kgm/.kgma/.vpr（公钥表以 LZMA 资源打包）；酷我 .kwm（32 字节循环密钥）。
 * 解密结果写出为普通音频容器（flac/mp3/ogg/m4a/wav）；NCM 额外把歌名/歌手/专辑/封面写进 MP3/FLAC 标签。
 */
final class MusicDecrypt {
    static final String PLAT_NETEASE = "网易云音乐";
    static final String PLAT_QQ = "QQ音乐";
    static final String PLAT_KUGOU = "酷狗音乐";
    static final String PLAT_KUWO = "酷我音乐";
    static final String PLAT_SODA = "汽水音乐";

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");

    /** 解密结果元信息。 */
    static final class Result {
        String platform;
        String ext;        // 输出容器扩展名 flac / mp3 / ogg / m4a / wav
        String title;      // NCM 元数据（可空）
        String artist;
        String album;
        byte[] cover;      // NCM 封面（可空）
    }

    /** 可预期的解密失败（文案直接展示给用户）。 */
    static final class Fail extends Exception {
        Fail(String msg) {
            super(msg);
        }
    }

    private MusicDecrypt() {
    }

    // ==================== 扩展名识别 ====================

    private static final String[] EXTS_NCM = {".ncm"};
    private static final String[] EXTS_QQ_V1 = {".tkm", ".bkcmp3", ".bkcm4a", ".bkcflac", ".bkcwav", ".bkcape",
            ".bkcogg", ".bkcwma", ".666c6163", ".6d7033", ".6f6767", ".6d3461", ".776176"};
    private static final String[] EXTS_QQ_V2 = {".mflac", ".mflac0", ".mgg", ".mgg0", ".mgg1", ".mggl", ".mmp4",
            ".qmcflac", ".qmcogg", ".qmc0", ".qmc2", ".qmc3", ".qmc4", ".qmc6", ".qmc8"};
    private static final String[] EXTS_KUGOU = {".kgstd", ".kgm.flac", ".vpr.flac", ".kgg.flac", ".kgm", ".kgma", ".vpr", ".kgg"};
    private static final String[] EXTS_KUWO = {".kwm"};

    private static boolean endsAny(String lower, String[] exts) {
        for (String e : exts) if (lower.endsWith(e)) return true;
        return false;
    }

    /** 按文件名判断属于哪个平台；不是受支持的加密音乐返回 null。 */
    static String platformFor(String fileName) {
        if (fileName == null) return null;
        String n = fileName.toLowerCase(Locale.ROOT);
        if (endsAny(n, EXTS_NCM)) return PLAT_NETEASE;
        if (endsAny(n, EXTS_KUGOU)) return PLAT_KUGOU;
        if (endsAny(n, EXTS_KUWO)) return PLAT_KUWO;
        if (endsAny(n, EXTS_QQ_V1) || endsAny(n, EXTS_QQ_V2)) return PLAT_QQ;
        return null;
    }

    static boolean isEncrypted(String fileName) {
        return platformFor(fileName) != null;
    }

    /** 文件名是否属于 QQ 系加密后缀（.mflac/.mgg/.qmc* 等；酷我新版“臻品音质”也复用这些后缀，靠文件头区分）。 */
    static boolean isQmcLikeName(String lowerName) {
        return endsAny(lowerName, EXTS_QQ_V1) || endsAny(lowerName, EXTS_QQ_V2);
    }

    /** 去掉加密扩展名（含 .kgm.flac 这类双后缀）后的干净文件名。 */
    static String baseStem(String fileName) {
        String s = fileName == null ? "" : fileName;
        String[][] tables = {EXTS_KUGOU, EXTS_KUWO, EXTS_NCM, EXTS_QQ_V1, EXTS_QQ_V2};
        for (int round = 0; round < 2; round++) {
            String lower = s.toLowerCase(Locale.ROOT);
            boolean cut = false;
            for (String[] tbl : tables) {
                for (String e : tbl) {
                    if (lower.endsWith(e) && s.length() > e.length()) {
                        s = s.substring(0, s.length() - e.length());
                        cut = true;
                        break;
                    }
                }
                if (cut) break;
            }
            if (!cut) break;
        }
        // QQ 手机版下载文件名形如「歌手 - 歌名 [mqms2].flac」，去掉结尾的 [mqmsN] 标记
        String t = s.replaceFirst("(?i)\\s*\\[mqms\\d*\\]\\s*$", "").trim();
        return t.isEmpty() ? s : t;
    }

    static String sanitizeStem(String name) {
        if (name == null) return "audio";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '\\' || c == '/' || c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>'
                    || c == '|' || c < 32) {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        String s = sb.toString();
        while (s.endsWith(".") || s.endsWith(" ")) s = s.substring(0, s.length() - 1);
        while (s.startsWith(".") || s.startsWith(" ")) s = s.substring(1);
        if (s.length() > 90) s = s.substring(0, 90);
        return s.isEmpty() ? "audio" : s;
    }

    // ==================== 入口 ====================

    /**
     * 解密 src 到 dst（普通音频文件，临时目录即可）。失败抛异常，调用方负责删除 dst。
     */
    static Result decrypt(Context ctx, File src, File dst) throws Exception {
        String name = src.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        Result r = new Result();
        if (isKuwoContainer(src)) {
            // 酷我容器（文件头 yeelion-kuwo*）：含 .kwm 与酷我新版加密的 .mflac / .mgg
            r.platform = PLAT_KUWO;
            decodeKuwoHeader(ctx, src, dst, r);
        } else if (endsAny(lower, EXTS_NCM)) {
            r.platform = PLAT_NETEASE;
            decodeNcm(src, dst, r);
            if (r.title != null || r.artist != null || r.album != null || r.cover != null) {
                try {
                    embedTags(dst, r);
                } catch (Throwable ignored) {
                    // 标签写入失败不影响音频本身
                }
            }
        } else if (endsAny(lower, EXTS_KUGOU)) {
            r.platform = PLAT_KUGOU;
            decodeKgm(ctx, src, dst, r);
        } else if (endsAny(lower, EXTS_KUWO)) {
            r.platform = PLAT_KUWO;
            decodeKwm(src, dst, r);
        } else if (endsAny(lower, EXTS_QQ_V1)) {
            r.platform = PLAT_QQ;
            decodeQmcV1(src, dst, r);
        } else if (endsAny(lower, EXTS_QQ_V2)) {
            r.platform = PLAT_QQ;
            decodeQmcV2(src, dst, r);
            if ("ogg".equals(r.ext)) readOggMeta(dst, r);
        } else {
            throw new Fail("不支持的加密格式");
        }
        if (r.ext == null || "bin".equals(r.ext)) throw new Fail("解密结果不是可识别的音频");
        return r;
    }

    // ==================== 通用工具 ====================

    private static String sniff(byte[] h, int len) {
        if (len >= 4 && h[0] == 'f' && h[1] == 'L' && h[2] == 'a' && h[3] == 'C') return "flac";
        if (len >= 4 && h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') return "ogg";
        if (len >= 3 && h[0] == 'I' && h[1] == 'D' && h[2] == '3') return "mp3";
        if (len >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'A' && h[10] == 'V' && h[11] == 'E') return "wav";
        if (len >= 8 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') return "m4a";
        if (len >= 2 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xE0) == 0xE0) return "mp3";
        return "bin";
    }

    private static String sniffSkipZeros(byte[] data, int len) {
        int i = 0;
        while (i < len && data[i] == 0) i++;
        int n = Math.min(64, len - i);
        if (n <= 0) return "bin";
        byte[] h = new byte[n];
        System.arraycopy(data, i, h, 0, n);
        return sniff(h, n);
    }

    private static boolean knownContainer(String s) {
        return "flac".equals(s) || "mp3".equals(s) || "ogg".equals(s) || "m4a".equals(s) || "wav".equals(s);
    }

    private static long le32(byte[] b, int off) {
        return (b[off] & 0xFFL) | ((b[off + 1] & 0xFFL) << 8) | ((b[off + 2] & 0xFFL) << 16) | ((b[off + 3] & 0xFFL) << 24);
    }

    private static long be32(byte[] b, int off) {
        return ((b[off] & 0xFFL) << 24) | ((b[off + 1] & 0xFFL) << 16) | ((b[off + 2] & 0xFFL) << 8) | (b[off + 3] & 0xFFL);
    }

    private static void readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = in.read(b, off + done, len - done);
            if (n <= 0) throw new IOException("文件读取不完整");
            done += n;
        }
    }

    private static long readLE32(InputStream in) throws IOException {
        byte[] b = new byte[4];
        readFully(in, b, 0, 4);
        return le32(b, 0);
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) {
                if (in.read() < 0) break;
                s = 1;
            }
            n -= s;
        }
    }

    private static boolean startsWith(byte[] data, int len, byte[] prefix) {
        if (len < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }

    /** 自实现 Base64 解码（不依赖 android.util.Base64，方便桌面 JVM 自测）。 */
    private static byte[] b64decode(byte[] src, int off, int len) {
        int[] map = new int[256];
        Arrays.fill(map, -1);
        String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        for (int i = 0; i < 64; i++) map[alpha.charAt(i)] = i;
        ByteArrayOutputStream bo = new ByteArrayOutputStream(len * 3 / 4 + 3);
        int buf = 0, bits = 0;
        for (int i = off; i < off + len && i < src.length; i++) {
            int c = src[i] & 0xFF;
            if (c == '=') break;
            int v = map[c];
            if (v < 0) continue;
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                bo.write((buf >> bits) & 0xFF);
            }
        }
        return bo.toByteArray();
    }

    private static byte[] b64decode(byte[] ascii) {
        return b64decode(ascii, 0, ascii.length);
    }

    private static boolean isB64Text(byte[] v, int len) {
        if (len <= 0) return false;
        for (int i = 0; i < len; i++) {
            int c = v[i] & 0xFF;
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '/' || c == '=';
            if (!ok) return false;
        }
        return true;
    }

    private static byte[] aesEcb(byte[] key, int mode, byte[] data) throws Exception {
        Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
        c.init(mode, new SecretKeySpec(key, "AES"));
        return c.doFinal(data);
    }

    // ==================== 网易云 NCM ====================

    private static final byte[] NCM_MAGIC = ascii("CTENFDAM");
    private static final byte[] NCM_CORE_KEY = ascii("hzHRAmso5kInbaxW");
    private static final byte[] NCM_META_KEY = ascii("#14ljk_!\\]&0U<'(");
    private static final byte[] NCM_META_PREFIX = ascii("163 key(Don't modify):");

    private static byte[] ascii(String s) {
        return s.getBytes(LATIN1);
    }

    /** 统计已读字节数的缓冲输入流。 */
    private static final class CountingIn extends InputStream {
        private final InputStream in;
        long count;

        CountingIn(InputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) count++;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long s = in.skip(n);
            if (s > 0) count += s;
            return s;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    private static void decodeNcm(File src, File dst, Result r) throws Exception {
        long fileLen = src.length();
        if (fileLen < 0x2C) throw new Fail("文件过短，不是合法的 NCM");
        CountingIn cin = new CountingIn(new java.io.BufferedInputStream(new FileInputStream(src), 1 << 16));
        OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
        try {
            byte[] magic = new byte[8];
            readFully(cin, magic, 0, 8);
            if (!Arrays.equals(magic, NCM_MAGIC)) throw new Fail("不是合法的 NCM 文件");
            skipFully(cin, 2);
            long keyLen = readLE32(cin);
            if (keyLen <= 0 || keyLen > (1 << 20)) throw new Fail("NCM 密钥长度非法");
            byte[] keyBlob = new byte[(int) keyLen];
            readFully(cin, keyBlob, 0, keyBlob.length);
            for (int i = 0; i < keyBlob.length; i++) keyBlob[i] ^= 0x64;
            byte[] keyPlain;
            try {
                keyPlain = aesEcb(NCM_CORE_KEY, Cipher.DECRYPT_MODE, keyBlob);
            } catch (Exception e) {
                throw new Fail("NCM 核心密钥解密失败");
            }
            if (keyPlain.length <= 17) throw new Fail("NCM 核心密钥为空");
            byte[] rc4Key = Arrays.copyOfRange(keyPlain, 17, keyPlain.length);

            long metaLen = readLE32(cin);
            byte[] metaBlob = null;
            if (metaLen > 0) {
                if (metaLen > (64L << 20)) throw new Fail("NCM 元数据过大");
                metaBlob = new byte[(int) metaLen];
                readFully(cin, metaBlob, 0, metaBlob.length);
                for (int i = 0; i < metaBlob.length; i++) metaBlob[i] ^= 0x63;
            }
            String metaFormat = parseNcmMeta(metaBlob, r);

            skipFully(cin, 5);
            byte[] coverHdr = new byte[8];
            int got = 0;
            while (got < 8) {
                int n = cin.read(coverHdr, got, 8 - got);
                if (n <= 0) break;
                got += n;
            }
            if (got == 8) {
                long imageSpace = le32(coverHdr, 0);
                long imageSize = le32(coverHdr, 4);
                if (imageSize > 0 && imageSize <= (128L << 20)) {
                    if (imageSize > fileLen) throw new Fail("NCM 封面长度非法");
                    byte[] cover = new byte[(int) imageSize];
                    readFully(cin, cover, 0, cover.length);
                    r.cover = cover;
                }
                long skip = imageSpace - imageSize;
                if (skip > 0) skipFully(cin, skip);
            }
            long audioOffset = cin.count;
            long audioTotal = fileLen - audioOffset;
            if (audioTotal <= 0) throw new Fail("NCM 音频流为空");

            byte[] box = ncmBox(rc4Key);
            int firstLen = (int) Math.min(64, audioTotal);
            byte[] first = new byte[firstLen];
            readFully(cin, first, 0, firstLen);
            for (int i = 0; i < firstLen; i++) first[i] ^= box[(i + 1) & 0xFF];
            String sniffed = sniff(first, firstLen);
            r.ext = knownContainer(metaFormat) ? metaFormat : sniffed;
            out.write(first);

            long consumed = firstLen;
            byte[] buf = new byte[1 << 16];
            while (consumed < audioTotal) {
                int n = cin.read(buf, 0, (int) Math.min(buf.length, audioTotal - consumed));
                if (n <= 0) break;
                for (int i = 0; i < n; i++) buf[i] ^= box[(int) ((consumed + i + 1) & 0xFF)];
                out.write(buf, 0, n);
                consumed += n;
            }
        } finally {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
            try {
                cin.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static byte[] ncmBox(byte[] key) {
        int[] sbox = new int[256];
        for (int i = 0; i < 256; i++) sbox[i] = i;
        int j = 0;
        int kl = key.length;
        for (int i = 0; i < 256; i++) {
            j = (j + sbox[i] + (key[i % kl] & 0xFF)) & 0xFF;
            int t = sbox[i];
            sbox[i] = sbox[j];
            sbox[j] = t;
        }
        byte[] box = new byte[256];
        for (int i = 0; i < 256; i++) {
            box[i] = (byte) sbox[(sbox[i] + sbox[(i + sbox[i]) & 0xFF]) & 0xFF];
        }
        return box;
    }

    private static String parseNcmMeta(byte[] blob, Result r) {
        if (blob == null || blob.length <= NCM_META_PREFIX.length) return "";
        if (!startsWith(blob, blob.length, NCM_META_PREFIX)) return "";
        try {
            byte[] payload = b64decode(blob, NCM_META_PREFIX.length, blob.length - NCM_META_PREFIX.length);
            byte[] plain = aesEcb(NCM_META_KEY, Cipher.DECRYPT_MODE, payload);
            if (plain.length < 6 || !startsWith(plain, plain.length, ascii("music:"))) return "";
            Object parsed = MiniJson.parse(new String(plain, 6, plain.length - 6, UTF8));
            if (!(parsed instanceof Map)) return "";
            Map<?, ?> m = (Map<?, ?>) parsed;
            Object mn = m.get("musicName");
            if (mn instanceof String) r.title = (String) mn;
            Object ar = m.get("artist");
            if (ar instanceof List && !((List<?>) ar).isEmpty()) {
                Object a0 = ((List<?>) ar).get(0);
                if (a0 instanceof List && !((List<?>) a0).isEmpty() && ((List<?>) a0).get(0) != null) {
                    r.artist = String.valueOf(((List<?>) a0).get(0));
                } else if (a0 instanceof String) {
                    r.artist = (String) a0;
                }
            }
            Object al = m.get("album");
            if (al instanceof String) r.album = (String) al;
            Object fmt = m.get("format");
            return fmt instanceof String ? ((String) fmt).toLowerCase(Locale.ROOT) : "";
        } catch (Throwable e) {
            r.title = null;
            r.artist = null;
            r.album = null;
            return "";
        }
    }

    /** 极简 JSON 解析（仅解析 NCM 元数据用）：对象/数组/字符串/数字/布尔/null。 */
    private static final class MiniJson {
        private final String s;
        private int i;

        private MiniJson(String s) {
            this.s = s;
        }

        static Object parse(String s) {
            MiniJson j = new MiniJson(s);
            j.ws();
            Object v = j.value();
            return v;
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private Object value() {
            ws();
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') {
                i++;
                Map<String, Object> m = new HashMap<>();
                ws();
                if (i < s.length() && s.charAt(i) == '}') {
                    i++;
                    return m;
                }
                while (i < s.length()) {
                    ws();
                    String k = str();
                    ws();
                    if (i >= s.length() || s.charAt(i) != ':') return m;
                    i++;
                    Object v = value();
                    m.put(k, v);
                    ws();
                    if (i < s.length() && s.charAt(i) == ',') {
                        i++;
                        continue;
                    }
                    if (i < s.length() && s.charAt(i) == '}') i++;
                    return m;
                }
                return m;
            }
            if (c == '[') {
                i++;
                List<Object> l = new ArrayList<>();
                ws();
                if (i < s.length() && s.charAt(i) == ']') {
                    i++;
                    return l;
                }
                while (i < s.length()) {
                    l.add(value());
                    ws();
                    if (i < s.length() && s.charAt(i) == ',') {
                        i++;
                        continue;
                    }
                    if (i < s.length() && s.charAt(i) == ']') i++;
                    return l;
                }
                return l;
            }
            if (c == '"') return str();
            int st = i;
            while (i < s.length() && ",}] \t\r\n".indexOf(s.charAt(i)) < 0) i++;
            String tok = s.substring(st, i);
            if (tok.isEmpty()) return null;
            if ("true".equals(tok)) return Boolean.TRUE;
            if ("false".equals(tok)) return Boolean.FALSE;
            if ("null".equals(tok)) return null;
            try {
                return Double.valueOf(tok);
            } catch (Throwable e) {
                return tok;
            }
        }

        private String str() {
            if (i >= s.length() || s.charAt(i) != '"') return null;
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') break;
                if (c == '\\' && i < s.length()) {
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n':
                            sb.append('\n');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 'b':
                            sb.append('\b');
                            break;
                        case 'f':
                            sb.append('\f');
                            break;
                        case 'u':
                            if (i + 4 <= s.length()) {
                                try {
                                    sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                                } catch (Throwable ignored) {
                                }
                                i += 4;
                            }
                            break;
                        default:
                            sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
    }

    // ==================== QQ 音乐 QMC ====================

    private static final byte[] V1_STATIC_KEY = new byte[]{
            (byte) 0xC3, 0x4A, (byte) 0xD6, (byte) 0xCA, (byte) 0x90, 0x67, (byte) 0xF7, 0x52, (byte) 0xD8, (byte) 0xA1, 0x66, 0x62, (byte) 0x9F, 0x5B, 0x09, 0x00,
            (byte) 0xC3, 0x5E, (byte) 0x95, 0x23, (byte) 0x9F, 0x13, 0x11, 0x7E, (byte) 0xD8, (byte) 0x92, 0x3F, (byte) 0xBC, (byte) 0x90, (byte) 0xBB, 0x74, 0x0E,
            (byte) 0xC3, 0x47, 0x74, 0x3D, (byte) 0x90, (byte) 0xAA, 0x3F, 0x51, (byte) 0xD8, (byte) 0xF4, 0x11, (byte) 0x84, (byte) 0x9F, (byte) 0xDE, (byte) 0x95, 0x1D,
            (byte) 0xC3, (byte) 0xC6, 0x09, (byte) 0xD5, (byte) 0x9F, (byte) 0xFA, 0x66, (byte) 0xF9, (byte) 0xD8, (byte) 0xF0, (byte) 0xF7, (byte) 0xA0, (byte) 0x90, (byte) 0xA1, (byte) 0xD6, (byte) 0xF3,
            (byte) 0xC3, (byte) 0xF3, (byte) 0xD6, (byte) 0xA1, (byte) 0x90, (byte) 0xA0, (byte) 0xF7, (byte) 0xF0, (byte) 0xD8, (byte) 0xF9, 0x66, (byte) 0xFA, (byte) 0x9F, (byte) 0xD5, 0x09, (byte) 0xC6,
            (byte) 0xC3, 0x1D, (byte) 0x95, (byte) 0xDE, (byte) 0x9F, (byte) 0x84, 0x11, (byte) 0xF4, (byte) 0xD8, 0x51, 0x3F, (byte) 0xAA, (byte) 0x90, 0x3D, 0x74, 0x47,
            (byte) 0xC3, 0x0E, 0x74, (byte) 0xBB, (byte) 0x90, (byte) 0xBC, 0x3F, (byte) 0x92, (byte) 0xD8, 0x7E, 0x11, 0x13, (byte) 0x9F, 0x23, (byte) 0x95, 0x5E,
            (byte) 0xC3, 0x00, 0x09, 0x5B, (byte) 0x9F, 0x62, 0x66, (byte) 0xA1, (byte) 0xD8, 0x52, (byte) 0xF7, 0x67, (byte) 0x90, (byte) 0xCA, (byte) 0xD6, 0x4A,
    };

    private static final byte[] EKEY_V2_PREFIX = ascii("UVFNdXNpYyBFbmNWMixLZXk6"); // base64("QQMusic EncV2,Key:")
    private static final byte[] EKEY_V2_KEY1 = new byte[]{0x33, 0x38, 0x36, 0x5A, 0x4A, 0x59, 0x21, 0x40, 0x23, 0x2A, 0x24, 0x25, 0x5E, 0x26, 0x29, 0x28};
    private static final byte[] EKEY_V2_KEY2 = new byte[]{0x2A, 0x2A, 0x23, 0x21, 0x28, 0x23, 0x24, 0x25, 0x26, 0x5E, 0x61, 0x31, 0x63, 0x5A, 0x2C, 0x54};
    private static final byte[] SIMPLE_KEY_8 = new byte[]{105, 86, 70, 56, 43, 32, 21, 11};

    private static final int TEA_DELTA = 0x9E3779B9;
    private static final int TEA_ROUNDS = 16;

    private static long teaMix(long v, int s, int k1, int k2) {
        long left = (((v << 4) & 0xFFFFFFFFL) + (k1 & 0xFFFFFFFFL)) & 0xFFFFFFFFL;
        long right = ((v >>> 5) + (k2 & 0xFFFFFFFFL)) & 0xFFFFFFFFL;
        long mid = ((s & 0xFFFFFFFFL) + v) & 0xFFFFFFFFL;
        return (left ^ mid ^ right) & 0xFFFFFFFFL;
    }

    private static long teaDecryptBlock(long block, int[] k) {
        long hi = (block >>> 32) & 0xFFFFFFFFL;
        long lo = block & 0xFFFFFFFFL;
        int s = (int) ((TEA_DELTA & 0xFFFFFFFFL) * TEA_ROUNDS);
        for (int r = 0; r < TEA_ROUNDS; r++) {
            lo = (lo - teaMix(hi, s, k[2], k[3])) & 0xFFFFFFFFL;
            hi = (hi - teaMix(lo, s, k[0], k[1])) & 0xFFFFFFFFL;
            s -= TEA_DELTA;
        }
        return (hi << 32) | lo;
    }

    private static byte[] teaCbcDecrypt(byte[] ct, byte[] key16) throws Fail {
        if (ct == null || ct.length % 8 != 0 || ct.length < 10) throw new Fail("EKey 密文长度非法");
        int[] k = new int[4];
        for (int i = 0; i < 4; i++) k[i] = (int) be32(key16, i * 4);
        long ivPrev = 0;
        long ivCur = 0;
        byte[] plain = new byte[ct.length];
        for (int off = 0; off < ct.length; off += 8) {
            long block = 0;
            for (int i = 0; i < 8; i++) block = (block << 8) | (ct[off + i] & 0xFF);
            long mixed = block ^ ivCur;
            long nextIv = teaDecryptBlock(mixed, k);
            long chunk = nextIv ^ ivPrev;
            for (int i = 0; i < 8; i++) plain[off + i] = (byte) (chunk >>> (56 - 8 * i));
            ivPrev = block;
            ivCur = nextIv;
        }
        int pad = plain[0] & 7;
        int bodyStart = 1 + pad + 2;
        int bodyEnd = ct.length - 7;
        if (bodyStart > bodyEnd) throw new Fail("EKey 解密结果非法");
        for (int i = bodyEnd; i < ct.length; i++) {
            if (plain[i] != 0) throw new Fail("EKey 尾部校验失败");
        }
        return Arrays.copyOfRange(plain, bodyStart, bodyEnd);
    }

    private static byte[] ekeyV1(byte[] ekey) throws Fail {
        byte[] decoded = b64decode(ekey);
        if (decoded.length < 8) throw new Fail("EKey 解码后不足 8 字节");
        byte[] header = Arrays.copyOfRange(decoded, 0, 8);
        byte[] cipher = Arrays.copyOfRange(decoded, 8, decoded.length);
        byte[] teaKey = new byte[16];
        for (int i = 0; i < 8; i++) {
            teaKey[i * 2] = SIMPLE_KEY_8[i];
            teaKey[i * 2 + 1] = header[i];
        }
        byte[] body = teaCbcDecrypt(cipher, teaKey);
        byte[] out = new byte[8 + body.length];
        System.arraycopy(header, 0, out, 0, 8);
        System.arraycopy(body, 0, out, 8, body.length);
        return out;
    }

    private static byte[] deriveMasterKey(byte[] ekeyAscii) throws Fail {
        if (startsWith(ekeyAscii, ekeyAscii.length, EKEY_V2_PREFIX)) {
            byte[] payload = b64decode(ekeyAscii, EKEY_V2_PREFIX.length, ekeyAscii.length - EKEY_V2_PREFIX.length);
            payload = teaCbcDecrypt(payload, EKEY_V2_KEY1);
            payload = teaCbcDecrypt(payload, EKEY_V2_KEY2);
            int z = -1;
            for (int i = 0; i < payload.length; i++) {
                if (payload[i] == 0) {
                    z = i;
                    break;
                }
            }
            if (z >= 0) payload = Arrays.copyOf(payload, z);
            return ekeyV1(payload);
        }
        return ekeyV1(ekeyAscii);
    }

    private static final class Footer {
        long size;
        String ekey;
        String kind;
    }

    private static boolean tailEndsWith(byte[] tail, int len, byte[] suffix) {
        if (len < suffix.length) return false;
        int base = len - suffix.length;
        for (int i = 0; i < suffix.length; i++) if (tail[base + i] != suffix[i]) return false;
        return true;
    }

    private static Footer parseFooter(byte[] tail, int len) throws Fail {
        if (len < 8) return null;
        // STag / QTag：payload + 4 字节大端长度 + tag
        for (int t = 0; t < 2; t++) {
            boolean stag = t == 0;
            byte[] tag = ascii(stag ? "STag" : "QTag");
            if (!tailEndsWith(tail, len, tag)) continue;
            int payloadEnd = len - 8;
            long payloadLen = be32(tail, payloadEnd);
            if (payloadLen <= 0 || payloadLen > payloadEnd) throw new Fail(stag ? "STag 长度不一致" : "QTag 长度不一致");
            String txt = new String(tail, payloadEnd - (int) payloadLen, (int) payloadLen, UTF8);
            String[] parts = txt.split(",", -1);
            Footer f = new Footer();
            f.size = payloadLen + 8;
            f.kind = stag ? "STag" : "QTag";
            if (parts.length != 3) throw new Fail(f.kind + " 内容非法");
            if (stag) {
                if (!"2".equals(parts[1]) || !isDigits(parts[0])) throw new Fail("STag 内容非法");
                f.ekey = null;
            } else {
                if (!"2".equals(parts[2]) || !isDigits(parts[1])) throw new Fail("QTag 内容非法");
                byte[] ek = parts[0].getBytes(LATIN1);
                if (!isB64Text(ek, ek.length)) throw new Fail("QTag EKey 非法");
                f.ekey = parts[0];
            }
            return f;
        }
        byte[] mex = new byte[]{'m', 'u', 's', 'i', 'c', 'e', 'x', 0};
        if (tailEndsWith(tail, len, mex)) {
            int payloadLen = len - 8;
            if (payloadLen < 4) throw new Fail("MusicEx 过短");
            long ver = le32(tail, payloadLen - 4);
            if (ver != 1) throw new Fail("MusicEx 版本不支持");
            int dataLen = payloadLen - 4;
            if (dataLen < 4) throw new Fail("MusicEx 过短");
            long innerLen = le32(tail, dataLen - 4);
            if (innerLen != 0xC0) throw new Fail("MusicEx 长度非法");
            if (0xC0 - 0x10 > dataLen - 4) throw new Fail("MusicEx 过短");
            Footer f = new Footer();
            f.size = 0xC0 + 12;
            f.kind = "MusicEx";
            f.ekey = null;
            return f;
        }
        // PcV1Legacy：ekey 文本 + 4 字节小端长度
        long payloadLen = le32(tail, len - 4);
        if (payloadLen > 0x500) return null;
        if (payloadLen <= 0 || payloadLen > len - 4) throw new Fail("PcV1Legacy 长度不一致");
        int st = len - 4 - (int) payloadLen;
        int end = len - 4;
        for (int i = st; i < end; i++) {
            if (tail[i] == 0) {
                end = i;
                break;
            }
        }
        byte[] ek = Arrays.copyOfRange(tail, st, Math.max(st, end));
        if (!isB64Text(ek, ek.length)) throw new Fail("PcV1Legacy EKey 非法");
        Footer f = new Footer();
        f.size = payloadLen + 4;
        f.kind = "PcV1Legacy";
        f.ekey = new String(ek, LATIN1);
        return f;
    }

    private static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        return true;
    }

    /** QMC v1：0x7FFF 边界前后取模规则不同，128 字节静态密钥循环异或。 */
    private static void qmc1Transform(byte[] buf, int len, byte[] key, long offsetStart) {
        long pos = offsetStart;
        int index = 0;
        while (index < len) {
            int take, phase;
            if (pos <= 0x7FFF) {
                take = (int) Math.min(0x8000 - pos, len - index);
                phase = (int) (pos % 128);
            } else {
                long m = pos % 0x7FFF;
                phase = (int) (m % 128);
                take = (int) Math.min(0x7FFF - m, len - index);
            }
            for (int i = 0; i < take; i++) buf[index + i] ^= key[(phase + i) & 127];
            index += take;
            pos += take;
        }
    }

    private static void decodeQmcV1(File src, File dst, Result r) throws Exception {
        long size = src.length();
        if (size < 64) throw new Fail("文件过短");
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
        try {
            byte[] first = new byte[64];
            raf.readFully(first);
            qmc1Transform(first, 64, V1_STATIC_KEY, 0);
            r.ext = sniff(first, 64);
            out.write(first);
            long pos = 64;
            byte[] buf = new byte[1 << 16];
            while (pos < size) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, size - pos));
                if (n <= 0) break;
                qmc1Transform(buf, n, V1_STATIC_KEY, pos);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** QMC v2 流密码：短主密钥（<=300 字节）走 Map（128 字节压缩密钥 + qmc1 变换），否则走分段 RC4。 */
    private static final class Qmc2Stream {
        final byte[] mapKey;
        final byte[] key;
        final int n;
        final int[] state;
        int ci, cj;
        final long hash;
        final byte[] keyStream;

        Qmc2Stream(byte[] master) {
            if (master.length <= 300) {
                mapKey = compressKey(master);
                key = null;
                n = 0;
                state = null;
                hash = 0;
                keyStream = null;
            } else {
                mapKey = null;
                key = master;
                n = master.length;
                state = new int[n];
                for (int i = 0; i < n; i++) state[i] = i & 0xFF;
                int j = 0;
                for (int i = 0; i < n; i++) {
                    j = (j + state[i] + (key[i % n] & 0xFF)) % n;
                    int t = state[i];
                    state[i] = state[j];
                    state[j] = t;
                }
                hash = qmc2Hash(key);
                keyStream = new byte[0x1400 + 512];
                for (int i = 0; i < keyStream.length; i++) keyStream[i] = (byte) nextByte();
            }
        }

        private int nextByte() {
            ci = (ci + 1) % n;
            cj = (cj + state[ci]) % n;
            int t = state[ci];
            state[ci] = state[cj];
            state[cj] = t;
            return state[(state[ci] + state[cj]) % n];
        }

        void decrypt(byte[] data, int len, long offset) {
            if (mapKey != null) {
                qmc1Transform(data, len, mapKey, offset);
                return;
            }
            int start = 0;
            long pos = offset;
            if (pos < 0x80) {
                int take = (int) Math.min(0x80 - pos, len);
                for (int k = 0; k < take; k++) {
                    long p = pos + k;
                    int seed = key[(int) (p % n)] & 0xFF;
                    long sk = (long) (segmentKey(p, seed, hash) % n);
                    data[k] ^= key[(int) sk];
                }
                start += take;
                pos += take;
            }
            while (start < len) {
                long segId = pos / 0x1400;
                int blockOff = (int) (pos % 0x1400);
                int seed = key[(int) (segId % n)] & 0xFF;
                int skip = (int) (segmentKey(segId, seed, hash) & 0x1FF);
                int take = (int) Math.min(0x1400 - blockOff, len - start);
                for (int k = 0; k < take; k++) data[start + k] ^= keyStream[skip + blockOff + k];
                start += take;
                pos += take;
            }
        }
    }

    private static byte[] compressKey(byte[] longKey) {
        int length = longKey.length;
        byte[] out = new byte[128];
        for (int i = 0; i < 128; i++) {
            int idx = (int) (((long) i * i + 71214) % length);
            int shift = (idx + 4) % 8;
            int v = longKey[idx] & 0xFF;
            out[i] = (byte) (((v << shift) | (v >> shift)) & 0xFF);
        }
        return out;
    }

    private static long qmc2Hash(byte[] key) {
        long h = 1;
        for (int i = 0; i < key.length; i++) {
            int v = key[i] & 0xFF;
            if (v == 0) continue;
            long next = (h * v) & 0xFFFFFFFFL;
            if (next == 0 || next <= h) break;
            h = next;
        }
        return h;
    }

    private static long segmentKey(long segId, int seed, long hash) {
        if (seed == 0) return 0;
        long denom = ((segId + 1) * (long) seed);
        if (denom == 0) return 0;
        return (long) (((double) hash) / (double) denom * 100.0);
    }

    private static void decodeQmcV2(File src, File dst, Result r) throws Exception {
        long size = src.length();
        if (size < 12) throw new Fail("文件过短");
        int tailLen = (int) Math.min(4096, size);
        byte[] tail = new byte[tailLen];
        RandomAccessFile rf = new RandomAccessFile(src, "r");
        try {
            rf.seek(size - tailLen);
            rf.readFully(tail);
        } finally {
            rf.close();
        }
        Footer f = null;
        try {
            f = parseFooter(tail, tailLen);
        } catch (Fail e) {
            f = null;
        }
        if (f == null) {
            // 无尾包：尝试 QMC v1 静态密钥
            byte[] first = new byte[(int) Math.min(64, size)];
            RandomAccessFile raf = new RandomAccessFile(src, "r");
            try {
                raf.readFully(first);
            } finally {
                raf.close();
            }
            byte[] test = first.clone();
            qmc1Transform(test, test.length, V1_STATIC_KEY, 0);
            if (!"bin".equals(sniff(test, test.length))) {
                decodeQmcV1(src, dst, r);
                return;
            }
            throw new Fail("未找到 QMC 尾包或静态密钥特征");
        }
        if (f.ekey == null) {
            throw new Fail("该文件没有内嵌密钥（" + f.kind + " 类型），暂不支持解密");
        }
        byte[] master = deriveMasterKey(f.ekey.getBytes(LATIN1));
        if (master.length == 0) throw new Fail("EKey 派生主密钥为空");
        Qmc2Stream stream = new Qmc2Stream(master);
        long audioLen = size - f.size;
        if (audioLen <= 0) throw new Fail("QMC 音频长度非法");
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
        try {
            int firstLen = 64;
            byte[] first = new byte[firstLen];
            raf.readFully(first);
            stream.decrypt(first, firstLen, 0);
            r.ext = sniff(first, firstLen);
            out.write(first);
            long pos = firstLen;
            byte[] buf = new byte[1 << 16];
            while (pos < audioLen) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, audioLen - pos));
                if (n <= 0) break;
                stream.decrypt(buf, n, pos);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 只解 QQ 音乐（车机版 / 手机版）：不论文件名后缀，只要尾部有 QTag/STag 就按 QMCv2 流解。 */
    static Result decryptQq(File src, File dst) throws Exception {
        Result r = new Result();
        r.platform = PLAT_QQ;
        decodeQmcV2(src, dst, r);
        if ("ogg".equals(r.ext)) readOggMeta(dst, r);
        if (r.ext == null || "bin".equals(r.ext)) throw new Fail("解密结果不是可识别的音频");
        return r;
    }

    /** 文件尾部 8 字节内是否有 QMC 的 QTag / STag 标记（QQ 手机版下载的 .flac/.ogg 有的没加密，靠它区分）。 */
    static boolean hasQmcTail(File f) {
        RandomAccessFile raf = null;
        try {
            long size = f.length();
            if (size < 16) return false;
            raf = new RandomAccessFile(f, "r");
            int n = (int) Math.min(16, size);
            byte[] tail = new byte[n];
            raf.seek(size - n);
            raf.readFully(tail);
            return tailEndsWith(tail, n, ascii("QTag")) || tailEndsWith(tail, n, ascii("STag"));
        } catch (Throwable e) {
            return false;
        } finally {
            try {
                if (raf != null) raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 从解密出的 Ogg Vorbis 文件头里读 TITLE / ARTIST / ALBUM（QQ 音乐下载时写进了 Vorbis 注释）。 */
    private static void readOggMeta(File f, Result r) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[128 * 1024];
            int n = 0;
            while (n < buf.length) {
                int k = in.read(buf, n, buf.length - n);
                if (k <= 0) break;
                n += k;
            }
            int v = indexOfBytes(buf, n, new byte[]{0x03, 'v', 'o', 'r', 'b', 'i', 's'}, 0);
            if (v < 0) return;
            int p = v + 7;
            if (p + 4 > n) return;
            long vendorLen = le32(buf, p);
            p += 4;
            if (vendorLen < 0 || p + vendorLen + 4 > n) return;
            p += (int) vendorLen;
            long cnt = le32(buf, p);
            p += 4;
            for (int i = 0; i < cnt && p + 4 <= n; i++) {
                long len = le32(buf, p);
                p += 4;
                if (len < 0 || p + len > n) break;
                int eq = -1;
                for (int j = 0; j < len; j++) {
                    if (buf[p + j] == '=') {
                        eq = j;
                        break;
                    }
                }
                if (eq > 0) {
                    String key = new String(buf, p, eq, UTF8).toUpperCase(Locale.ROOT);
                    String val = new String(buf, p + eq + 1, (int) len - eq - 1, UTF8).trim();
                    if ("TITLE".equals(key) && r.title == null) r.title = val;
                    else if ("ARTIST".equals(key) && r.artist == null) r.artist = val;
                    else if ("ALBUM".equals(key) && r.album == null) r.album = val;
                }
                p += (int) len;
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static int indexOfBytes(byte[] data, int len, byte[] pat, int from) {
        int last = len - pat.length;
        for (int i = Math.max(0, from); i <= last; i++) {
            boolean ok = true;
            for (int j = 0; j < pat.length; j++) {
                if (data[i + j] != pat[j]) {
                    ok = false;
                    break;
                }
            }
            if (ok) return i;
        }
        return -1;
    }

    // ==================== 酷狗 KGM / KGMA / VPR ====================

    private static final byte[] KGM_MAGIC = new byte[]{(byte) 0x7C, (byte) 0xD5, 0x32, (byte) 0xEB, (byte) 0x86, 0x02, 0x7F, 0x4B,
            (byte) 0xA8, (byte) 0xAF, (byte) 0xA6, (byte) 0x8E, 0x0F, (byte) 0xFF, (byte) 0x99, 0x14};
    private static final byte[] VPR_MAGIC = new byte[]{0x05, 0x28, (byte) 0xBC, (byte) 0x96, (byte) 0xE9, (byte) 0xE4, 0x5A, 0x43,
            (byte) 0x91, (byte) 0xAA, (byte) 0xBD, (byte) 0xD0, 0x7A, (byte) 0xF5, 0x36, 0x31};
    private static final byte[] MEND_TABLE = new byte[]{
            (byte) 0xB8, (byte) 0xD5, 0x3D, (byte) 0xB2, (byte) 0xE9, (byte) 0xAF, 0x78, (byte) 0x8C, (byte) 0x83, 0x33, 0x71, 0x51, 0x76, (byte) 0xA0, (byte) 0xCD, 0x37,
            0x2F, 0x3E, 0x35, (byte) 0x8D, (byte) 0xA9, (byte) 0xBE, (byte) 0x98, (byte) 0xB7, (byte) 0xE7, (byte) 0x8C, 0x22, (byte) 0xCE, 0x5A, 0x61, (byte) 0xDF, 0x68,
            0x69, (byte) 0x89, (byte) 0xFE, (byte) 0xA5, (byte) 0xB6, (byte) 0xDE, (byte) 0xA9, 0x77, (byte) 0xFC, (byte) 0xC8, (byte) 0xBD, (byte) 0xBD, (byte) 0xE5, 0x6D, 0x3E, 0x5A,
            0x36, (byte) 0xEF, 0x69, 0x4E, (byte) 0xBE, (byte) 0xE1, (byte) 0xE9, 0x66, 0x1C, (byte) 0xF3, (byte) 0xD9, 0x02, (byte) 0xB6, (byte) 0xF2, 0x12, (byte) 0x9B,
            0x44, (byte) 0xD0, 0x6F, (byte) 0xB9, 0x35, (byte) 0x89, (byte) 0xB6, 0x46, 0x6D, 0x73, (byte) 0x82, 0x06, 0x69, (byte) 0xC1, (byte) 0xED, (byte) 0xD7,
            (byte) 0x85, (byte) 0xC2, 0x30, (byte) 0xDF, (byte) 0xA2, 0x62, (byte) 0xBE, 0x79, 0x2D, 0x62, 0x62, 0x3D, 0x0D, 0x7E, (byte) 0xBE, 0x48,
            (byte) 0x89, 0x23, 0x02, (byte) 0xA0, (byte) 0xE4, (byte) 0xD5, 0x75, 0x51, 0x32, 0x02, 0x53, (byte) 0xFD, 0x16, 0x3A, 0x21, 0x3B,
            0x16, 0x0F, (byte) 0xC3, (byte) 0xB2, (byte) 0xBB, (byte) 0xB3, (byte) 0xE2, (byte) 0xBA, 0x3A, 0x3D, 0x13, (byte) 0xEC, (byte) 0xF6, 0x01, 0x45, (byte) 0x84,
            (byte) 0xA5, 0x70, 0x0F, (byte) 0x93, 0x49, 0x0C, 0x64, (byte) 0xCD, 0x31, (byte) 0xD5, (byte) 0xCC, 0x4C, 0x07, 0x01, (byte) 0x9E, 0x00,
            0x1A, 0x23, (byte) 0x90, (byte) 0xBF, (byte) 0x88, 0x1E, 0x3B, (byte) 0xAB, (byte) 0xA6, 0x3E, (byte) 0xC4, 0x73, 0x47, 0x10, 0x7E, 0x3B,
            0x5E, (byte) 0xBC, (byte) 0xE3, 0x00, (byte) 0x84, (byte) 0xFF, 0x09, (byte) 0xD4, (byte) 0xE0, (byte) 0x89, 0x0F, 0x5B, 0x58, 0x70, 0x4F, (byte) 0xFB,
            0x65, (byte) 0xD8, 0x5C, 0x53, 0x1B, (byte) 0xD3, (byte) 0xC8, (byte) 0xC6, (byte) 0xBF, (byte) 0xEF, (byte) 0x98, (byte) 0xB0, 0x50, 0x4F, 0x0F, (byte) 0xEA,
            (byte) 0xE5, (byte) 0x83, 0x58, (byte) 0x8C, 0x28, 0x2C, (byte) 0x84, 0x67, (byte) 0xCD, (byte) 0xD0, (byte) 0x9E, 0x47, (byte) 0xDB, 0x27, 0x50, (byte) 0xCA,
            (byte) 0xF4, 0x63, 0x63, (byte) 0xE8, (byte) 0x97, 0x7F, 0x1B, 0x4B, 0x0C, (byte) 0xC2, (byte) 0xC1, 0x21, 0x4C, (byte) 0xCC, 0x58, (byte) 0xF5,
            (byte) 0x94, 0x52, (byte) 0xA3, (byte) 0xF3, (byte) 0xD3, (byte) 0xE0, 0x68, (byte) 0xF4, 0x00, 0x23, (byte) 0xF3, 0x5E, 0x0A, 0x7B, (byte) 0x93, (byte) 0xDD,
            (byte) 0xAB, 0x12, (byte) 0xB2, 0x13, (byte) 0xE8, (byte) 0x84, (byte) 0xD7, (byte) 0xA7, (byte) 0x9F, 0x0F, 0x32, 0x4C, 0x55, 0x1D, 0x04, 0x36,
            0x52, (byte) 0xDC, 0x03, (byte) 0xF3, (byte) 0xF9, 0x4E, 0x42, (byte) 0xE9, 0x3D, 0x61, (byte) 0xEF, 0x7C, (byte) 0xB6, (byte) 0xB3, (byte) 0x93, 0x50,
    };
    private static final byte[] SCRAMBLE = new byte[256];

    static {
        for (int v = 0; v < 256; v++) SCRAMBLE[v] = (byte) (v ^ ((v & 0x0F) << 4));
    }

    /** 酷狗公钥（73MB 原始表以 LZMA 资源打包，按需解压前缀并静态缓存）。 */
    private static volatile byte[] sPubKey;
    private static volatile int sPubLen;
    private static final Object PUB_LOCK = new Object();
    private static Lzma sPubLzma;

    private static byte[] kugouPubKey(Context ctx, int need) throws IOException {
        if (sPubKey != null && sPubLen >= need) return sPubKey;
        synchronized (PUB_LOCK) {
            if (sPubKey != null && sPubLen >= need) return sPubKey;
            if (sPubLzma == null) {
                if (ctx == null) throw new IOException("缺少上下文，无法读取公钥资源");
                InputStream in = ctx.getAssets().open("kugou_key.lzma");
                sPubLzma = Lzma.open(new java.io.BufferedInputStream(in, 1 << 16));
            }
            sPubLzma.ensure(need);
            byte[] buf = sPubLzma.buffer();
            int len = sPubLzma.length();
            if (len < need) throw new IOException("酷狗公钥资源不完整");
            sPubLen = len;
            sPubKey = buf;
            return buf;
        }
    }

    /** 仅离线自测用：直接注入已解压公钥表。 */
    static void setPubKeyForTest(byte[] data) {
        sPubKey = data;
        sPubLen = data == null ? 0 : data.length;
    }

    private static void kgmDecryptChunk(byte[] buf, int len, long position, byte[] own, byte[] pub) {
        for (int i = 0; i < len; i++) {
            long gi = position + i;
            int packed = (buf[i] & 0xFF) ^ (own[(int) (gi % 17)] & 0xFF);
            int p = pub[(int) (gi >>> 4)] & 0xFF;
            int mend = MEND_TABLE[(int) (gi % 272)] & 0xFF;
            buf[i] = (byte) (SCRAMBLE[packed] ^ SCRAMBLE[(p ^ mend) & 0xFF]);
        }
    }

    private static void decodeKgm(Context ctx, File src, File dst, Result r) throws Exception {
        long size = src.length();
        if (size < 1024 + 16) throw new Fail("文件过短");
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = null;
        try {
            byte[] header = new byte[1024];
            raf.readFully(header);
            byte[] magic = Arrays.copyOfRange(header, 0, 16);
            if (!Arrays.equals(magic, KGM_MAGIC) && !Arrays.equals(magic, VPR_MAGIC)) throw new Fail("不是 KGM/VPR 文件");
            long audioOffset = le32(header, 0x10);
            long cryptoVer = le32(header, 0x14);
            if (audioOffset < 1024 || audioOffset > size) throw new Fail("KGM 音频偏移非法");
            if (cryptoVer == 5) {
                // 酷狗新版 KGG / KGM v5：QMCv2 流加密 + 密钥库（mggkey_multi_process）里的 ekey
                decodeKgmV5(ctx, src, dst, r, header, audioOffset);
                return;
            }
            byte[] own = new byte[17];
            System.arraycopy(header, 0x1C, own, 0, 16);
            own[16] = 0;
            long audioTotal = size - audioOffset;
            long blocks = (audioTotal + 15) / 16;
            if (blocks > 73155904L) throw new Fail("文件过大");
            byte[] pub;
            try {
                pub = kugouPubKey(ctx, (int) blocks);
            } catch (IOException e) {
                throw new Fail("酷狗公钥资源不可用：" + e.getMessage());
            }
            raf.seek(audioOffset);
            int firstLen = (int) Math.min(64, audioTotal);
            byte[] first = new byte[firstLen];
            raf.readFully(first);
            kgmDecryptChunk(first, firstLen, 0, own, pub);
            r.ext = sniff(first, firstLen);
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(first);
            long pos = firstLen;
            byte[] buf = new byte[1 << 16];
            while (pos < audioTotal) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, audioTotal - pos));
                if (n <= 0) break;
                kgmDecryptChunk(buf, n, pos, own, pub);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 酷狗新版 KGG / KGM v5（手机版 VIP 下载常见 .kgg.flac / .kgg）：
     * 文件头 0x44 是 audioHash 长度，0x48 起是 32 位十六进制的音频哈希；
     * 音频从 audioOffset 起整段是 QMCv2 流加密，ekey 不在文件里，要按 audioHash 到酷狗密钥库
     * （App 私有目录 files/mmkv/mggkey_multi_process，或手动拷到 下载/kugou/ 的同名文件）里查。
     */
    private static void decodeKgmV5(Context ctx, File src, File dst, Result r, byte[] header, long audioOffset) throws Exception {
        long hashLen = le32(header, 0x44);
        if (hashLen <= 0 || hashLen > 128 || 0x48 + hashLen > header.length) throw new Fail("KGG 文件头音频哈希非法");
        String audioHash = new String(header, 0x48, (int) hashLen, UTF8).trim();
        String ekey = KugouKeys.ekeyFor(ctx, audioHash);
        if (ekey == null || ekey.isEmpty()) {
            String tip = "找不到酷狗新版(.kgg)的密钥：密钥不在文件里，只存在下载它的酷狗 App 密钥库中。";
            if (RootUtil.cachedRoot()) {
                throw new Fail(tip + "本机未找到可用密钥库（" + KugouKeys.debugInfo()
                        + "），请把酷狗手机的 mggkey_multi_process 复制到本机 下载/kugou/ 再试");
            }
            throw new Fail(tip + "请先到「权限」页开启 Root，或把酷狗手机的 mggkey_multi_process 复制到本机 下载/kugou/ 再试");
        }
        byte[] master;
        try {
            master = deriveMasterKey(ekey.getBytes(LATIN1));
        } catch (Throwable t) {
            String m = t.getMessage();
            throw new Fail("酷狗密钥库里的 ekey 无法解析：" + (m == null ? t.getClass().getSimpleName() : m));
        }
        if (master == null || master.length == 0) throw new Fail("酷狗 ekey 派生主密钥为空");
        long size = src.length();
        long audioTotal = size - audioOffset;
        if (audioTotal < 64) throw new Fail("KGG 音频数据过短");
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = null;
        try {
            raf.seek(audioOffset);
            Qmc2Stream stream = new Qmc2Stream(master);
            byte[] first = new byte[64];
            raf.readFully(first);
            stream.decrypt(first, first.length, 0);
            r.ext = sniff(first, first.length);
            if ("bin".equals(r.ext)) r.ext = sniffSkipZeros(first, first.length);
            if (!knownContainer(r.ext)) throw new Fail("酷狗密钥库里这首歌的密钥解不开文件（密钥不匹配）");
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(first);
            long pos = first.length;
            byte[] buf = new byte[1 << 16];
            while (pos < audioTotal) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, audioTotal - pos));
                if (n <= 0) break;
                stream.decrypt(buf, n, pos);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ==================== 酷我 KWM ====================

    private static final int KWM_HEADER = 1024;
    private static final int KWM_KEY_LEN = 32;

    private static void xorKwm(byte[] buf, int len, long pos, byte[] key) {
        for (int i = 0; i < len; i++) buf[i] ^= key[(int) ((pos + i) & 31)];
    }

    private static String tryKwmKey(byte[] body, int len, byte[] key) {
        int n = Math.min(4096, len);
        byte[] probe = new byte[n];
        for (int i = 0; i < n; i++) probe[i] = (byte) (body[i] ^ key[i & 31]);
        return sniffSkipZeros(probe, n);
    }

    private static byte[] recoverKwmKey(byte[] scan) {
        int chunks = scan.length / KWM_KEY_LEN;
        List<byte[]> cands = new ArrayList<>();
        byte[] prev = Arrays.copyOfRange(scan, 0, KWM_KEY_LEN);
        for (int i = 1; i < chunks; i++) {
            byte[] chunk = Arrays.copyOfRange(scan, i * KWM_KEY_LEN, i * KWM_KEY_LEN + KWM_KEY_LEN);
            if (Arrays.equals(chunk, prev)) cands.add(chunk);
            prev = chunk;
        }
        byte[] rot = new byte[KWM_KEY_LEN];
        System.arraycopy(prev, 16, rot, 0, 16);
        System.arraycopy(prev, 0, rot, 16, 16);
        cands.add(rot);
        for (byte[] c : cands) {
            if (!"bin".equals(tryKwmKey(scan, scan.length, c))) return c;
        }
        int lim = Math.min(64, chunks);
        for (int i = 0; i < lim; i++) {
            byte[] c = Arrays.copyOfRange(scan, i * KWM_KEY_LEN, i * KWM_KEY_LEN + KWM_KEY_LEN);
            if (!"bin".equals(tryKwmKey(scan, scan.length, c))) return c;
        }
        return cands.get(0);
    }

    private static void decodeKwm(File src, File dst, Result r) throws Exception {
        long size = src.length();
        if (size < KWM_HEADER + 64) throw new Fail("文件过短");
        long bodyLen = size - KWM_HEADER;
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = null;
        try {
            raf.seek(KWM_HEADER);
            int scanSize = (int) Math.min(bodyLen, 2048L * KWM_KEY_LEN);
            byte[] scan = new byte[scanSize];
            raf.readFully(scan);
            byte[] key = recoverKwmKey(scan);
            raf.seek(KWM_HEADER);
            int firstLen = (int) Math.min(64, bodyLen);
            byte[] first = new byte[firstLen];
            raf.readFully(first);
            xorKwm(first, firstLen, 0, key);
            r.ext = sniffSkipZeros(first, firstLen);
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(first);
            long pos = firstLen;
            byte[] buf = new byte[1 << 16];
            while (pos < bodyLen) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, bodyLen - pos));
                if (n <= 0) break;
                xorKwm(buf, n, pos, key);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ==================== NCM 标签 / 封面写入（仅 MP3 / FLAC） ====================

    // ==================== 酷我 KWMv2 / TME 容器（.mflac/.mgg，需密钥库 ekey） ====================

    private static final byte[] KUWO_MAGIC_TME = ascii("yeelion-kuwo-tme");
    private static final byte[] KUWO_MAGIC_LEGACY = new byte[]{'y', 'e', 'e', 'l', 'i', 'o', 'n', '-', 'k', 'u', 'w', 'o', 0, 0, 0, 0};
    private static final int KUWO_HDR = 0x400;
    private static final byte[] KUWO_V1_KEY = ascii("MoOtOiTvINGwd2E6n0E1i7L5t2IoOoNk");
    private static final byte[] KUWO_BODIAN_KEY = ascii("ylzsxkwm");

    /** 16 字节文件头是否为酷我容器（yeelion-kuwo-tme / yeelion-kuwo）。 */
    static boolean isKuwoHead(byte[] head) {
        if (head == null || head.length < 16) return false;
        return startsWith(head, 16, KUWO_MAGIC_TME) || startsWith(head, 16, KUWO_MAGIC_LEGACY);
    }

    static boolean isKuwoContainer(File f) {
        try {
            InputStream in = new FileInputStream(f);
            try {
                byte[] h = new byte[16];
                int done = 0, r;
                while (done < 16 && (r = in.read(h, done, 16 - done)) > 0) done += r;
                return done == 16 && isKuwoHead(h);
            } finally {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable e) {
            return false;
        }
    }

    private static void decodeKuwoHeader(Context ctx, File src, File dst, Result r) throws Exception {
        long size = src.length();
        if (size < KUWO_HDR + 64) throw new Fail("文件过短");
        byte[] hdr = new byte[KUWO_HDR];
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        try {
            raf.readFully(hdr);
        } finally {
            raf.close();
        }
        long version = le32(hdr, 0x10);
        long rid = le32(hdr, 0x18);
        StringBuilder fnsb = new StringBuilder();
        for (int i = 0x30; i < 0x3C; i++) {
            int ch = hdr[i] & 0xFF;
            if (ch == 0) break;
            fnsb.append((char) ch);
        }
        String fns = fnsb.toString();
        int quality = 0;
        int qi = 0;
        while (qi < fns.length() && fns.charAt(qi) >= '0' && fns.charAt(qi) <= '9') {
            quality = quality * 10 + (fns.charAt(qi) - '0');
            qi++;
        }
        if (version == 1) {
            // 酷我旧版（TME 容器 v1）：32 字节密钥 = 常量表与 resourceId 十进制字符串循环异或
            byte[] key = KUWO_V1_KEY.clone();
            byte[] ridBytes = Long.toString(rid).getBytes(LATIN1);
            for (int i = 0; i < key.length; i++) key[i] ^= ridBytes[i % ridBytes.length];
            decodeKuwoXor(src, dst, r, key);
            return;
        }
        if (version == 0) {
            // 老版 .kwm：头部只有魔数没有版本/资源 id，沿用 32 字节循环密钥启发式恢复
            decodeKwm(src, dst, r);
            return;
        }
        if (version != 2) throw new Fail("暂不支持的酷我加密版本（v" + version + "）");
        String ekey = KuwoKeys.ekeyFor(ctx, rid, quality);
        if (ekey == null || ekey.isEmpty()) {
            throw new Fail(RootUtil.cachedRoot()
                    ? "酷我密钥库里没有这首歌的密钥（请先用酷我 App 播放一次该歌曲后再试）"
                    : "酷我新版加密(.mflac/.mgg)需要密钥：请先到「权限」页开启 Root 权限");
        }
        byte[] master = deriveKuwoMaster(ekey);
        if (master == null || master.length == 0) throw new Fail("酷我密钥解析失败");
        decodeKuwoQmc2(src, dst, r, master);
    }

    /**
     * 酷我平台专用入口：容器版（yeelion-kuwo 文件头，手机版）和车机版 7.x 无头 QMCv2 都从这里走。
     */
    static Result decryptKuwo(Context ctx, File src, File dst) throws Exception {
        String lower = src.getName().toLowerCase(Locale.ROOT);
        Result r = new Result();
        r.platform = PLAT_KUWO;
        if (isKuwoContainer(src)) {
            decodeKuwoHeader(ctx, src, dst, r);
        } else {
            // 其余候选（.mflac/.mgg/.kwm，含经 Root 复制到缓存后丢失后缀名的临时文件）都按「无头 QMCv2」处理
            decodeKuwoRaw(ctx, src, dst, r);
        }
        if (r.ext == null || "bin".equals(r.ext)) throw new Fail("解密结果不是可识别的音频");
        return r;
    }

    /**
     * 酷我车机版 7.x 的 .mflac/.mgg（实测 7.6.6.21）：没有 yeelion 文件头，整个文件从第 0 字节起就是 QMCv2 流加密，
     * ekey 存在酷我 MMKV 里（键名 sec_ekey@kuwo@&lt;rid&gt;-&lt;音质&gt;）。文件本身不含 rid，
     * 所以把密钥库里的 ekey 逐条拿来试解文件头，能解出 fLaC/ID3/OggS 等音频魔数的就是正确密钥。
     */
    private static void decodeKuwoRaw(Context ctx, File src, File dst, Result r) throws Exception {
        long size = src.length();
        if (size < 1024) throw new Fail("文件过短");
        byte[] head0 = new byte[64];
        RandomAccessFile rf = new RandomAccessFile(src, "r");
        try {
            rf.readFully(head0);
        } finally {
            rf.close();
        }
        String[] extOut = new String[1];
        List<String> ekeys = KuwoKeys.allEkeys();
        byte[] foundMaster = ekeys.isEmpty() ? null : matchKuwoMaster(head0, ekeys, extOut);
        if (foundMaster == null) {
            // 第四十五轮：密钥库可能刚更新（用户刚在酷我 App 里下载了新歌，kwcar 里多了新密钥），
            // 缓存里没有就强制重读一次密钥库再试，避免“新下载的歌一直解密失败”。
            KuwoKeys.invalidate();
            ekeys = KuwoKeys.allEkeys();
            if (!ekeys.isEmpty()) foundMaster = matchKuwoMaster(head0, ekeys, extOut);
        }
        if (foundMaster == null) {
            if (ekeys.isEmpty()) {
                throw new Fail(RootUtil.cachedRoot()
                        ? "酷我密钥库里没有可用的密钥（" + KuwoKeys.debugInfo() + "）。请先用酷我 App 播放或下载一次该歌曲后再试"
                        : "酷我新版加密(.mflac/.mgg)需要密钥：请先到「权限」页开启 Root 权限");
            }
            throw new Fail("酷我密钥库里没有这首歌的密钥（请先用酷我 App 播放或下载一次该歌曲后再试）");
        }
        String foundExt = extOut[0];
        Qmc2Stream stream = new Qmc2Stream(foundMaster);
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = null;
        try {
            byte[] first = new byte[64];
            raf.readFully(first);
            stream.decrypt(first, first.length, 0);
            r.ext = foundExt;
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(first);
            long pos = first.length;
            byte[] buf = new byte[1 << 16];
            while (pos < size) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, size - pos));
                if (n <= 0) break;
                stream.decrypt(buf, n, pos);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 把密钥库里的 ekey 逐条拿来试解文件头，返回能解出可识别容器的主密钥（同时回填 ext）；都不行返回 null。 */
    private static byte[] matchKuwoMaster(byte[] head0, List<String> ekeys, String[] extOut) {
        for (String ek : ekeys) {
            if (ek == null || ek.isEmpty()) continue;
            byte[] master;
            try {
                master = deriveKuwoMaster(ek);
            } catch (Throwable t) {
                continue;
            }
            if (master == null || master.length == 0) continue;
            try {
                Qmc2Stream st = new Qmc2Stream(master);
                byte[] first = head0.clone();
                st.decrypt(first, first.length, 0);
                String ext = sniff(first, first.length);
                if ("bin".equals(ext)) ext = sniffSkipZeros(first, first.length);
                if (knownContainer(ext)) {
                    extOut[0] = ext;
                    return master;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 酷我 ekey -> QMCv2 主密钥；普通版直接派生，波点音乐（BoDian）先 DES 解密再派生。 */
    private static byte[] deriveKuwoMaster(String ekey) {
        try {
            byte[] m = deriveMasterKey(ekey.getBytes(LATIN1));
            if (m != null && m.length > 0) return m;
        } catch (Throwable ignored) {
        }
        try {
            byte[] raw = b64decode(ekey.getBytes(LATIN1));
            if (raw.length == 0 || raw.length % 8 != 0) return null;
            Cipher c = Cipher.getInstance("DES/ECB/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KUWO_BODIAN_KEY, "DES"));
            byte[] plain = c.doFinal(raw);
            int len = plain.length;
            while (len > 0 && plain[len - 1] == 0) len--;
            if (len <= 16) return null;
            String s = new String(plain, 16, len - 16, LATIN1);
            return deriveMasterKey(s.getBytes(LATIN1));
        } catch (Throwable e) {
            return null;
        }
    }

    private static void decodeKuwoXor(File src, File dst, Result r, byte[] key) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = null;
        try {
            long bodyLen = raf.length() - KUWO_HDR;
            raf.seek(KUWO_HDR);
            int firstLen = (int) Math.min(64, bodyLen);
            byte[] first = new byte[firstLen];
            raf.readFully(first);
            for (int i = 0; i < firstLen; i++) first[i] ^= key[i % key.length];
            r.ext = sniff(first, firstLen);
            if ("bin".equals(r.ext)) r.ext = sniffSkipZeros(first, firstLen);
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(first);
            long pos = firstLen;
            byte[] buf = new byte[1 << 16];
            while (pos < bodyLen) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, bodyLen - pos));
                if (n <= 0) break;
                for (int i = 0; i < n; i++) buf[i] ^= key[(int) ((pos + i) % key.length)];
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void decodeKuwoQmc2(File src, File dst, Result r, byte[] master) throws Exception {
        long size = src.length();
        long bodyLen = size - KUWO_HDR;
        if (bodyLen < 64) throw new Fail("文件过短");
        Qmc2Stream stream = new Qmc2Stream(master);
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        OutputStream out = null;
        try {
            raf.seek(KUWO_HDR);
            int firstLen = 64;
            byte[] first = new byte[firstLen];
            raf.readFully(first);
            stream.decrypt(first, firstLen, 0);
            r.ext = sniff(first, firstLen);
            if ("bin".equals(r.ext)) r.ext = sniffSkipZeros(first, firstLen);
            if (!knownContainer(r.ext)) throw new Fail("酷我密钥不正确或文件已损坏");
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(first);
            long pos = firstLen;
            byte[] buf = new byte[1 << 16];
            while (pos < bodyLen) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, bodyLen - pos));
                if (n <= 0) break;
                stream.decrypt(buf, n, pos);
                out.write(buf, 0, n);
                pos += n;
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ==== 以下两个仅用于桌面自测构造/验证 Kuwo KWMv2 样本 ====
    static byte[] deriveForTest(String ekey) {
        try {
            return deriveMasterKey(ekey.getBytes(LATIN1));
        } catch (Throwable e) {
            return null;
        }
    }

    static void qmc2CryptForTest(byte[] master, byte[] data, int len, long offset) {
        new Qmc2Stream(master).decrypt(data, len, offset);
    }

    private static void embedTags(File f, Result r) throws IOException {
        if ("mp3".equals(r.ext)) embedMp3(f, r);
        else if ("flac".equals(r.ext)) embedFlac(f, r);
    }

    private static byte[] utf16Bom(String s) {
        byte[] b = s.getBytes(UTF8);
        // 用 UTF-16LE 编码（含 BOM）
        byte[] out = new byte[2 + s.length() * 2];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xFE;
        int p = 2;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out[p++] = (byte) (c & 0xFF);
            out[p++] = (byte) ((c >> 8) & 0xFF);
        }
        return out;
    }

    private static void writeId3Frame(ByteArrayOutputStream bo, String id, byte[] body) {
        for (int i = 0; i < 4; i++) bo.write(id.charAt(i));
        int n = body.length;
        bo.write((n >>> 24) & 0xFF);
        bo.write((n >>> 16) & 0xFF);
        bo.write((n >>> 8) & 0xFF);
        bo.write(n & 0xFF);
        bo.write(0);
        bo.write(0);
        bo.write(body, 0, body.length);
    }

    private static void embedMp3(File f, Result r) throws IOException {
        byte[] all = readAll(f);
        int audioStart = 0;
        if (all.length >= 10 && all[0] == 'I' && all[1] == 'D' && all[2] == '3') {
            int flags = all[5] & 0xFF;
            long sz = ((all[6] & 0x7FL) << 21) | ((all[7] & 0x7FL) << 14) | ((all[8] & 0x7FL) << 7) | (all[9] & 0x7FL);
            audioStart = (int) Math.min(all.length, 10 + sz + ((flags & 0x10) != 0 ? 10 : 0));
        }
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        String[][] texts = {{"TIT2", r.title}, {"TPE1", r.artist}, {"TALB", r.album}};
        for (String[] t : texts) {
            if (t[1] != null && !t[1].isEmpty()) {
                byte[] enc = utf16Bom(t[1]);
                byte[] body = new byte[1 + enc.length];
                body[0] = 0x01;
                System.arraycopy(enc, 0, body, 1, enc.length);
                writeId3Frame(frames, t[0], body);
            }
        }
        if (r.cover != null && r.cover.length > 0) {
            String mime = (r.cover.length >= 4 && (r.cover[0] & 0xFF) == 0x89 && r.cover[1] == 'P' && r.cover[2] == 'N' && r.cover[3] == 'G')
                    ? "image/png" : "image/jpeg";
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            // 编码(0x00 latin1) + mime\0 + pictureType(3) + 描述\0 + 图片数据
            b.write(0x00);
            byte[] mb = mime.getBytes(LATIN1);
            b.write(mb, 0, mb.length);
            b.write(0x00);
            b.write(0x03);
            b.write(0x00);
            b.write(r.cover, 0, r.cover.length);
            writeId3Frame(frames, "APIC", b.toByteArray());
        }
        byte[] fr = frames.toByteArray();
        if (fr.length == 0) return;
        int total = 10 + fr.length;
        byte[] tag = new byte[total];
        tag[0] = 'I';
        tag[1] = 'D';
        tag[2] = '3';
        tag[3] = 0x03;
        tag[4] = 0x00;
        tag[5] = 0x00;
        tag[6] = (byte) ((fr.length >>> 21) & 0x7F);
        tag[7] = (byte) ((fr.length >>> 14) & 0x7F);
        tag[8] = (byte) ((fr.length >>> 7) & 0x7F);
        tag[9] = (byte) (fr.length & 0x7F);
        System.arraycopy(fr, 0, tag, 10, fr.length);
        File tmp = new File(f.getParentFile(), f.getName() + ".tag");
        FileOutputStream fo = new FileOutputStream(tmp);
        try {
            fo.write(tag);
            fo.write(all, audioStart, all.length - audioStart);
        } finally {
            fo.close();
        }
        if (!tmp.renameTo(f)) {
            // 重命名失败：直接覆盖写回
            FileOutputStream fo2 = new FileOutputStream(f);
            try {
                fo2.write(tag);
                fo2.write(all, audioStart, all.length - audioStart);
            } finally {
                fo2.close();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static void embedFlac(File f, Result r) throws IOException {
        byte[] all = readAll(f);
        if (all.length < 8 || all[0] != 'f' || all[1] != 'L' || all[2] != 'a' || all[3] != 'C') return;
        List<int[]> blocks = new ArrayList<>(); // [type, off, len]
        List<Integer> keep = new ArrayList<>();
        int pos = 4;
        int streamInfoLen = 0;
        while (pos + 4 <= all.length) {
            int h = all[pos] & 0xFF;
            int type = h & 0x7F;
            int len = ((all[pos + 1] & 0xFF) << 16) | ((all[pos + 2] & 0xFF) << 8) | (all[pos + 3] & 0xFF);
            if (pos + 4 + len > all.length) return;
            if (type == 0 && blocks.isEmpty()) streamInfoLen = 4 + len;
            if (type != 4 && type != 6) keep.add(pos);
            pos += 4 + len;
            if ((h & 0x80) != 0) break;
        }
        if (pos > all.length || streamInfoLen == 0) return;
        int audioPos = pos;

        // 新增块：VORBIS_COMMENT + PICTURE
        List<byte[]> newBlocks = new ArrayList<>();
        List<Integer> newTypes = new ArrayList<>();
        ByteArrayOutputStream vc = new ByteArrayOutputStream();
        byte[] vendor = "FastMusic".getBytes(UTF8);
        writeLE32(vc, vendor.length);
        vc.write(vendor, 0, vendor.length);
        List<byte[]> ents = new ArrayList<>();
        if (r.title != null && !r.title.isEmpty()) ents.add(("TITLE=" + r.title).getBytes(UTF8));
        if (r.artist != null && !r.artist.isEmpty()) ents.add(("ARTIST=" + r.artist).getBytes(UTF8));
        if (r.album != null && !r.album.isEmpty()) ents.add(("ALBUM=" + r.album).getBytes(UTF8));
        writeLE32(vc, ents.size());
        for (byte[] e : ents) {
            writeLE32(vc, e.length);
            vc.write(e, 0, e.length);
        }
        if (ents.size() > 0) {
            newBlocks.add(vc.toByteArray());
            newTypes.add(4);
        }
        if (r.cover != null && r.cover.length > 0) {
            ByteArrayOutputStream pic = new ByteArrayOutputStream();
            writeBE32(pic, 3);
            String mime = (r.cover.length >= 4 && (r.cover[0] & 0xFF) == 0x89 && r.cover[1] == 'P' && r.cover[2] == 'N' && r.cover[3] == 'G')
                    ? "image/png" : "image/jpeg";
            byte[] mb = mime.getBytes(LATIN1);
            writeBE32(pic, mb.length);
            pic.write(mb, 0, mb.length);
            writeBE32(pic, 0); // description len
            writeBE32(pic, 0); // width
            writeBE32(pic, 0); // height
            writeBE32(pic, 0); // depth
            writeBE32(pic, 0); // colors
            writeBE32(pic, r.cover.length);
            pic.write(r.cover, 0, r.cover.length);
            newBlocks.add(pic.toByteArray());
            newTypes.add(6);
        }
        if (newBlocks.isEmpty()) return;

        // 计算总块数与输出
        List<Integer> order = new ArrayList<>();
        // 第 0 块：STREAMINFO 原样
        int siPos = 4;
        File tmp = new File(f.getParentFile(), f.getName() + ".tag");
        FileOutputStream fo = new FileOutputStream(tmp);
        try {
            fo.write(all, 0, 4);
            int totalBlocks = keep.size() + newBlocks.size();
            int idx = 0;
            // STREAMINFO：必须保持第 0 块，且后面还有块，所以清除 last 标志位
            int siLen = streamInfoLen - 4;
            fo.write(0); // type 0, 非最后一块
            fo.write((siLen >>> 16) & 0xFF);
            fo.write((siLen >>> 8) & 0xFF);
            fo.write(siLen & 0xFF);
            fo.write(all, siPos + 4, siLen);
            idx++;
            // 新增块插在 STREAMINFO 之后
            for (int i = 0; i < newBlocks.size(); i++) {
                byte[] b = newBlocks.get(i);
                int last = (idx == totalBlocks - 1) ? 0x80 : 0;
                fo.write(last | newTypes.get(i));
                fo.write((b.length >>> 16) & 0xFF);
                fo.write((b.length >>> 8) & 0xFF);
                fo.write(b.length & 0xFF);
                fo.write(b, 0, b.length);
                idx++;
            }
            for (int i = 1; i < keep.size(); i++) {
                int bp = keep.get(i);
                int h = all[bp] & 0xFF;
                int type = h & 0x7F;
                int len = ((all[bp + 1] & 0xFF) << 16) | ((all[bp + 2] & 0xFF) << 8) | (all[bp + 3] & 0xFF);
                int last = (idx == totalBlocks - 1) ? 0x80 : 0;
                fo.write(last | type);
                fo.write(all, bp + 1, 3 + len);
                idx++;
            }
            fo.write(all, audioPos, all.length - audioPos);
        } finally {
            fo.close();
        }
        if (!tmp.renameTo(f)) {
            byte[] rewritten = readAll(tmp);
            FileOutputStream fo2 = new FileOutputStream(f);
            try {
                fo2.write(rewritten);
            } finally {
                fo2.close();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static void writeLE32(OutputStream o, long v) throws IOException {
        o.write((int) (v & 0xFF));
        o.write((int) ((v >>> 8) & 0xFF));
        o.write((int) ((v >>> 16) & 0xFF));
        o.write((int) ((v >>> 24) & 0xFF));
    }

    private static void writeBE32(OutputStream o, long v) throws IOException {
        o.write((int) ((v >>> 24) & 0xFF));
        o.write((int) ((v >>> 16) & 0xFF));
        o.write((int) ((v >>> 8) & 0xFF));
        o.write((int) (v & 0xFF));
    }

    private static byte[] readAll(File f) throws IOException {
        long len = f.length();
        if (len > (256L << 20)) throw new IOException("文件过大");
        byte[] b = new byte[(int) len];
        InputStream in = new FileInputStream(f);
        try {
            int done = 0;
            while (done < b.length) {
                int n = in.read(b, done, b.length - done);
                if (n <= 0) break;
                done += n;
            }
        } finally {
            in.close();
        }
        return b;
    }
}