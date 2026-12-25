package com.fastmusic.app;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 本地音乐歌词：定位正在播放的音频文件，先找同目录同名 .lrc 边车，
 * 再解析音频内嵌歌词标签（ID3v2 USLT/TXXX、FLAC Vorbis LYRICS、MP4 ©lyr）。
 * 只读公共存储/USB 卷里的音频文件本身，不访问播放器私有目录。
 */
final class LocalLyrics {

    static final class Hit {
        final String lrc;       // LRC 原文
        final String source;    // 来源说明（边车lrc / 内嵌标签），写日志用
        final String path;      // 定位到的音频文件
        final long offsetMs;    // [offset:xxx] 毫秒

        Hit(String lrc, String source, String path) {
            this.lrc = lrc;
            this.source = source;
            this.path = path;
            this.offsetMs = parseOffset(lrc);
        }
    }

    private LocalLyrics() {
    }

    /** 入口：按歌曲 URI 定位音频文件，先找同目录同名 .lrc 边车，再解析内嵌歌词标签。 */
    static Hit load(Context ctx, String mediaUri, String title, String artist, long durationMs) {
        try {
            File f = locate(ctx, mediaUri, title, artist, durationMs);
            if (f == null) {
                android.util.Log.i("FastMusic", "本地歌词：未定位到音频文件 title=" + title);
                return null;
            }
            String side = readSidecar(f);
            if (side != null) return new Hit(side, "边车lrc", f.getAbsolutePath());
            String emb = readEmbedded(f);
            if (emb != null && hasTime(emb)) return new Hit(emb, "内嵌标签", f.getAbsolutePath());
            android.util.Log.i("FastMusic", "本地歌词：文件内无歌词 " + f.getAbsolutePath());
            return null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** [offset:±ms]：正数让歌词提前（时间轴减 offset），负数延后。 */
    static long parseOffset(String lrc) {
        if (lrc == null) return 0L;
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\\[offset:\\s*([+-]?\\d+)\\s*\\]", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(lrc);
            if (m.find()) return Long.parseLong(m.group(1));
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    // ==================== 定位音频文件 ====================

    private static File locate(Context ctx, String mediaUri, String title, String artist, long durationMs) {
        // 1. 播放列表给出的歌曲位置（content:// 或 file:// / 绝对路径）
        if (mediaUri != null && !mediaUri.isEmpty()) {
            try {
                File f = fileFromMetaValue(ctx, mediaUri);
                if (f != null) return f;
            } catch (Throwable ignored) {
            }
        }
        // 2. 系统媒体库按歌名/歌手/时长反查（覆盖不暴露 URI 的媒体库条目）
        File f = queryMediaStore(ctx, title, artist, durationMs);
        if (f != null) return f;
        // 3. 兜底：扫常见挂载目录（未进媒体库的 U 盘音频）
        return scanByTitle(title);
    }

    /** 解析 metadata 里的位置：content:// 查 _data，file:// 或绝对路径直接返回。 */
    private static File fileFromMetaValue(Context ctx, String v) {
        if (v == null || v.isEmpty()) return null;
        try {
            if (v.startsWith("content://")) {
                Cursor c = null;
                try {
                    c = ctx.getContentResolver().query(Uri.parse(v), new String[]{"_data"},
                            null, null, null);
                    if (c != null && c.moveToFirst()) {
                        String p = c.getString(0);
                        if (p != null && !p.isEmpty()) {
                            File f = new File(p);
                            if (f.exists() && f.isFile()) return f;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                }
                return null;
            }
            if (v.startsWith("file://")) v = Uri.parse(v).getPath();
            if (v != null && v.startsWith("/")) {
                File f = new File(v);
                if (f.exists() && f.isFile()) return f;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** MediaStore 各卷（内部共享存储 + 外置 U 盘卷）里按标题精确/模糊查，综合歌手与时长挑最优。 */
    private static File queryMediaStore(Context ctx, String title, String artist, long durMs) {
        if (title == null || title.trim().isEmpty()) return null;
        List<Uri> uris = new ArrayList<>();
        uris.add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                for (String vol : MediaStore.getExternalVolumeNames(ctx)) {
                    try { uris.add(MediaStore.Audio.Media.getContentUri(vol)); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {
        }
        String nt = norm(title);
        String na = norm(artist);
        File best = null;
        int bestScore = 0;
        String[] cols = {"_data", "TITLE", "ARTIST", "DURATION"};
        for (Uri base : uris) {
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(base, cols,
                        MediaStore.Audio.Media.TITLE + "=?", new String[]{title}, null);
                if (c == null || !c.moveToFirst()) {
                    if (c != null) c.close();
                    c = ctx.getContentResolver().query(base, cols,
                            MediaStore.Audio.Media.TITLE + " LIKE ?", new String[]{"%" + title + "%"}, null);
                }
                if (c == null) continue;
                int n = 0;
                do {
                    if (++n > 60) break;
                    String p = c.getString(0);
                    if (p == null || p.isEmpty()) continue;
                    String gt = norm(c.getString(1));
                    if (gt.isEmpty()) continue;
                    int s = 0;
                    if (gt.equals(nt)) s += 50;
                    else if (gt.contains(nt) || nt.contains(gt)) s += 25;
                    else continue;
                    String ga = norm(c.getString(2));
                    if (!na.isEmpty() && !ga.isEmpty() && (ga.contains(na) || na.contains(ga))) s += 20;
                    long d = c.getLong(3);
                    if (durMs > 0 && d > 0) {
                        long diff = Math.abs(d - durMs);
                        if (diff <= 3000) s += 40;
                        else if (diff <= 10000) s += 15;
                        else if (diff > 30000) continue;
                    }
                    if (s > bestScore) {
                        File f = new File(p);
                        if (f.exists() && f.isFile()) { best = f; bestScore = s; }
                    }
                } while (c.moveToNext());
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
            if (best != null && bestScore >= 70) break;
        }
        return best;
    }

    /** 兜底扫描：在共享存储与常见 USB 挂载点里按文件名找音频，限深 4 层、8000 项、2 秒。 */
    private static File scanByTitle(String title) {
        String nt = norm(title);
        if (nt.length() < 2) return null;
        List<File> roots = new ArrayList<>();
        try { roots.add(Environment.getExternalStorageDirectory()); } catch (Throwable ignored) {}
        collectRoots(new File("/storage"), roots);
        collectRoots(new File("/mnt/media_rw"), roots);
        collectRoots(new File("/mnt/usb"), roots);
        long deadline = System.currentTimeMillis() + 2000L;
        int seen = 0;
        java.util.ArrayDeque<File> q = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<Integer> dq = new java.util.ArrayDeque<>();
        for (File r : roots) {
            if (r != null && r.isDirectory()) { q.add(r); dq.add(0); }
        }
        while (!q.isEmpty() && System.currentTimeMillis() < deadline && seen < 8000) {
            File dir = q.poll();
            Integer depthObj = dq.poll();
            int depth = depthObj == null ? 0 : depthObj;
            File[] list = dir.listFiles();
            if (list == null) continue;
            for (File c : list) {
                if (++seen > 8000) break;
                String n = c.getName();
                if (n.startsWith(".")) continue;
                if (c.isDirectory()) {
                    if (depth < 4) { q.add(c); dq.add(depth + 1); }
                } else if (isAudioName(n)) {
                    String base = n;
                    int dot = base.lastIndexOf('.');
                    if (dot > 0) base = base.substring(0, dot);
                    String nb = norm(base);
                    if (nb.equals(nt) || nb.contains(nt) || nt.contains(nb)) return c;
                }
            }
        }
        return null;
    }

    private static void collectRoots(File parent, List<File> out) {
        try {
            File[] list = parent.listFiles();
            if (list == null) return;
            for (File f : list) {
                if (f.isDirectory() && !f.getName().startsWith(".")) out.add(f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isAudioName(String n) {
        String s = n.toLowerCase(Locale.ROOT);
        return s.endsWith(".mp3") || s.endsWith(".flac") || s.endsWith(".m4a")
                || s.endsWith(".mp4") || s.endsWith(".ogg") || s.endsWith(".opus")
                || s.endsWith(".wav") || s.endsWith(".ape") || s.endsWith(".wma")
                || s.endsWith(".aac");
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("\\s+", "").trim();
    }

    private static boolean hasTime(String lrc) {
        return lrc != null && java.util.regex.Pattern.compile("\\[\\d+:\\d+").matcher(lrc).find();
    }

    // ==================== 边车 .lrc ====================

    private static String readSidecar(File audio) {
        try {
            File dir = audio.getParentFile();
            if (dir == null) return null;
            String name = audio.getName();
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            String want = base + ".lrc";
            File hit = new File(dir, want);
            if (!hit.exists()) {
                hit = null;
                File[] list = dir.listFiles();
                if (list != null) {
                    for (File f : list) {
                        if (f.isFile() && f.getName().equalsIgnoreCase(want)) { hit = f; break; }
                    }
                }
            }
            if (hit == null || !hit.isFile()) return null;
            byte[] data = readHead(hit, 512 * 1024);
            String s = decodeText(data);
            return hasTime(s) ? s : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static byte[] readHead(File f, int max) throws IOException {
        long len = f.length();
        if (len <= 0) return null;
        int n = (int) Math.min(len, max);
        byte[] b = new byte[n];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < n) {
                int r = in.read(b, off, n - off);
                if (r < 0) break;
                off += r;
            }
            if (off == n) return b;
            byte[] t = new byte[off];
            System.arraycopy(b, 0, t, 0, off);
            return t;
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
    }

    /** 文本文件解码：BOM 优先，其次严格 UTF-8（失败回落 GB18030，兼容中文老歌词）。 */
    private static String decodeText(byte[] b) {
        if (b == null || b.length == 0) return "";
        try {
            if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
                return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
            }
            if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
                return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
            }
            if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
                return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
            }
            try {
                CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT);
                return dec.decode(ByteBuffer.wrap(b)).toString();
            } catch (Throwable notUtf8) {
                return new String(b, Charset.forName("GB18030"));
            }
        } catch (Throwable e) {
            return "";
        }
    }

    // ==================== 内嵌歌词标签 ====================

    /** 按文件魔数/扩展名分派到对应标签解析器。 */
    private static String readEmbedded(File f) {
        try {
            byte[] magic = readHead(f, 12);
            if (magic == null || magic.length < 4) return null;
            if (magic[0] == 'I' && magic[1] == 'D' && magic[2] == '3') return readId3(f);
            if (magic[0] == 'f' && magic[1] == 'L' && magic[2] == 'a' && magic[3] == 'C') return readFlac(f);
            if (magic.length >= 8 && magic[4] == 'f' && magic[5] == 't' && magic[6] == 'y' && magic[7] == 'p') {
                return readMp4(f);
            }
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".mp3")) return readId3(f);
            if (n.endsWith(".flac")) return readFlac(f);
            if (n.endsWith(".m4a") || n.endsWith(".mp4") || n.endsWith(".m4b")) return readMp4(f);
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 两个候选里优先带时间轴的；都有/都没有保留先到的。 */
    private static String pick(String best, String cand) {
        if (cand == null || cand.trim().isEmpty()) return best;
        if (best == null) return cand;
        if (hasTime(best)) return best;
        return hasTime(cand) ? cand : best;
    }

    /** ID3v2（2.2/2.3/2.4）：读 USLT（非同步歌词）与 TXXX（描述含 lyric/lrc/歌词）。 */
    private static String readId3(File f) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            byte[] h = new byte[10];
            raf.readFully(h);
            if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') return null;
            int ver = h[3] & 0xFF;
            int size = ((h[6] & 0x7F) << 21) | ((h[7] & 0x7F) << 14)
                    | ((h[8] & 0x7F) << 7) | (h[9] & 0x7F);
            if (size <= 0 || size > 2 * 1024 * 1024) return null;
            byte[] tag = new byte[size];
            raf.readFully(tag);
            String best = null;
            int pos = 0;
            while (pos < size) {
                if (ver == 2) {
                    if (pos + 6 > size) break;
                    String id = new String(tag, pos, 3, StandardCharsets.ISO_8859_1);
                    int fs = ((tag[pos + 3] & 0xFF) << 16) | ((tag[pos + 4] & 0xFF) << 8)
                            | (tag[pos + 5] & 0xFF);
                    pos += 6;
                    if (fs <= 0 || pos + fs > size) break;
                    if ("ULT".equals(id)) best = pick(best, parseUslt(tag, pos, fs));
                    pos += fs;
                } else {
                    if (pos + 10 > size) break;
                    String id = new String(tag, pos, 4, StandardCharsets.ISO_8859_1);
                    if (id.charAt(0) == '\0') break;
                    int fs;
                    if (ver >= 4) {
                        fs = ((tag[pos + 4] & 0x7F) << 21) | ((tag[pos + 5] & 0x7F) << 14)
                                | ((tag[pos + 6] & 0x7F) << 7) | (tag[pos + 7] & 0x7F);
                    } else {
                        fs = ((tag[pos + 4] & 0xFF) << 24) | ((tag[pos + 5] & 0xFF) << 16)
                                | ((tag[pos + 6] & 0xFF) << 8) | (tag[pos + 7] & 0xFF);
                    }
                    pos += 10;
                    if (fs <= 0 || fs > size - pos) break;
                    if ("USLT".equals(id)) best = pick(best, parseUslt(tag, pos, fs));
                    else if ("TXXX".equals(id)) best = pick(best, parseTxxx(tag, pos, fs));
                    pos += fs;
                }
            }
            return best;
        } finally {
            try { raf.close(); } catch (Throwable ignored) {}
        }
    }

    /** USLT 帧体：1 字节编码 + 3 字节语言 + 描述（按编码终止）+ 歌词正文。 */
    private static String parseUslt(byte[] b, int off, int len) {
        if (len < 5) return null;
        int enc = b[off] & 0xFF;
        int end = off + len;
        int p = skipTerminated(b, off + 4, end, enc);
        if (p < 0 || p >= end) return null;
        return decodeTag(b, p, end - p, enc);
    }

    /** TXXX 帧体：1 字节编码 + 描述 + 值；描述是 lyrics/lyric/lrc/歌词 时取值为歌词。 */
    private static String parseTxxx(byte[] b, int off, int len) {
        if (len < 2) return null;
        int enc = b[off] & 0xFF;
        int end = off + len;
        int ds = off + 1;
        int dp = skipTerminated(b, ds, end, enc);
        if (dp < 0) return null;
        int term = (enc == 1 || enc == 2) ? 2 : 1;
        String desc = decodeTag(b, ds, Math.max(0, dp - ds - term), enc).toLowerCase(Locale.ROOT);
        if (!desc.contains("lyric") && !desc.contains("lrc") && !desc.contains("歌词")) return null;
        return decodeTag(b, dp, end - dp, enc);
    }

    /** 跳过以 0 结尾的描述串，返回正文起始位置；UTF-16 按双字节对齐找 00 00。 */
    private static int skipTerminated(byte[] b, int p, int end, int enc) {
        if (enc == 1 || enc == 2) {
            while (p + 1 < end) {
                if (b[p] == 0 && b[p + 1] == 0) return p + 2;
                p += 2;
            }
            return -1;
        }
        while (p < end) {
            if (b[p] == 0) return p + 1;
            p++;
        }
        return -1;
    }

    /** ID3 文本编码：0=GB18030（兼容中文工具误标 ISO-8859-1）、1=UTF-16 带 BOM、2=UTF-16BE、3=UTF-8。 */
    private static String decodeTag(byte[] b, int off, int len, int enc) {
        if (len <= 0) return "";
        try {
            String s;
            if (enc == 1) {
                int st = off, n = len;
                Charset cs = StandardCharsets.UTF_16LE;
                if (n >= 2) {
                    if ((b[st] & 0xFF) == 0xFF && (b[st + 1] & 0xFF) == 0xFE) {
                        st += 2; n -= 2; cs = StandardCharsets.UTF_16LE;
                    } else if ((b[st] & 0xFF) == 0xFE && (b[st + 1] & 0xFF) == 0xFF) {
                        st += 2; n -= 2; cs = StandardCharsets.UTF_16BE;
                    }
                }
                s = new String(b, st, Math.max(0, n), cs);
            } else if (enc == 0) {
                s = new String(b, off, len, Charset.forName("GB18030"));
            } else if (enc == 2) {
                s = new String(b, off, len, StandardCharsets.UTF_16BE);
            } else {
                s = new String(b, off, len, StandardCharsets.UTF_8);
            }
            int e = s.length();
            while (e > 0 && (s.charAt(e - 1) == '\0' || s.charAt(e - 1) == ' ')) e--;
            return s.substring(0, e);
        } catch (Throwable e) {
            return "";
        }
    }

    // ==================== FLAC / MP4 内嵌歌词 ====================

    /** FLAC：跳过文件头，遍历元数据块，读 VORBIS_COMMENT（type=4）里的 LYRICS/UNSYNCEDLYRICS。 */
    private static String readFlac(File f) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            if (raf.length() < 8) return null;
            raf.seek(4);
            for (int guard = 0; guard < 64; guard++) {
                int h = raf.read();
                if (h < 0) break;
                int type = h & 0x7F;
                boolean last = (h & 0x80) != 0;
                int b1 = raf.read(), b2 = raf.read(), b3 = raf.read();
                if (b1 < 0 || b2 < 0 || b3 < 0) break;
                int len = (b1 << 16) | (b2 << 8) | b3;
                if (len < 0) break;
                if (type == 4) {
                    if (len > 4 * 1024 * 1024) return null;
                    byte[] d = new byte[len];
                    raf.readFully(d);
                    return parseVorbisComment(d);
                }
                if (last) break;
                long next = raf.getFilePointer() + len;
                if (next > raf.length()) break;
                raf.seek(next);
            }
            return null;
        } finally {
            try { raf.close(); } catch (Throwable ignored) {}
        }
    }

    /** Vorbis comment：小端 vendor 长度 + vendor + 小端条数 + 每条（长度 + "KEY=value" UTF-8）。 */
    private static String parseVorbisComment(byte[] d) {
        try {
            int p = 0;
            if (p + 4 > d.length) return null;
            long vlen = (d[p] & 0xFFL) | ((d[p + 1] & 0xFFL) << 8)
                    | ((d[p + 2] & 0xFFL) << 16) | ((d[p + 3] & 0xFFL) << 24);
            p += 4;
            if (vlen < 0 || vlen > d.length - p) return null;
            p += (int) vlen;
            if (p + 4 > d.length) return null;
            long count = (d[p] & 0xFFL) | ((d[p + 1] & 0xFFL) << 8)
                    | ((d[p + 2] & 0xFFL) << 16) | ((d[p + 3] & 0xFFL) << 24);
            p += 4;
            String best = null;
            for (int i = 0; i < count && i < 4096 && p + 4 <= d.length; i++) {
                long clen = (d[p] & 0xFFL) | ((d[p + 1] & 0xFFL) << 8)
                        | ((d[p + 2] & 0xFFL) << 16) | ((d[p + 3] & 0xFFL) << 24);
                p += 4;
                if (clen < 0 || clen > d.length - p) break;
                String kv = new String(d, p, (int) clen, StandardCharsets.UTF_8);
                p += (int) clen;
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                String k = kv.substring(0, eq).trim().toUpperCase(Locale.ROOT);
                if (k.equals("LYRICS") || k.equals("UNSYNCEDLYRICS") || k.equals("LYRIC")
                        || k.equals("LRC") || k.equals("SYNCEDLYRICS")) {
                    best = pick(best, kv.substring(eq + 1));
                }
            }
            return best;
        } catch (Throwable e) {
            return null;
        }
    }

    /** MP4/M4A：递归找 moov/udta/meta/ilst 下的 ©lyr（或 lyr ）atom 里的 data 文本。 */
    private static String readMp4(File f) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            return findMp4Lyrics(raf, 0, raf.length(), 0);
        } finally {
            try { raf.close(); } catch (Throwable ignored) {}
        }
    }

    private static String findMp4Lyrics(RandomAccessFile raf, long start, long end, int depth)
            throws IOException {
        if (depth > 8) return null;
        long p = start;
        while (p + 8 <= end) {
            raf.seek(p);
            long size = raf.readInt() & 0xFFFFFFFFL;
            String type = readFourCC(raf);
            long header = 8;
            if (size == 1) {
                if (p + 16 > end) break;
                size = raf.readLong();
                header = 16;
            } else if (size == 0) {
                size = end - p;
            }
            if (size < header || p + size > end) break;
            long bodyStart = p + header;
            long bodyEnd = p + size;
            if ("moov".equals(type) || "udta".equals(type) || "ilst".equals(type)
                    || "trak".equals(type) || "mdia".equals(type)) {
                String r = findMp4Lyrics(raf, bodyStart, bodyEnd, depth + 1);
                if (r != null) return r;
            } else if ("meta".equals(type)) {
                String r = findMp4Lyrics(raf, bodyStart + 4, bodyEnd, depth + 1);
                if (r != null) return r;
            } else if ("\u00A9lyr".equals(type) || "lyr ".equals(type)) {
                if (bodyStart + 16 > bodyEnd) { p += size; continue; }
                raf.seek(bodyStart);
                long dsize = raf.readInt() & 0xFFFFFFFFL;
                String dtype = readFourCC(raf);
                if ("data".equals(dtype) && dsize >= 16) {
                    raf.skipBytes(8);
                    long n = Math.min(dsize - 16, bodyEnd - (bodyStart + 16));
                    if (n > 0 && n <= 1024 * 1024) {
                        byte[] d = new byte[(int) n];
                        raf.readFully(d);
                        String s = new String(d, StandardCharsets.UTF_8).trim();
                        if (!s.isEmpty()) return s;
                    }
                }
            }
            p += size;
        }
        return null;
    }

    private static String readFourCC(RandomAccessFile raf) throws IOException {
        byte[] b = new byte[4];
        raf.readFully(b);
        return new String(b, StandardCharsets.ISO_8859_1);
    }
}
