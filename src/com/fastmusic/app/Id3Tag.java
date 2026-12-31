package com.fastmusic.app;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * 给 MP3 写 ID3v2 标签：歌名 / 歌手 / 专辑、内嵌封面（APIC）和歌词（USLT）。
 * 保留原有其它帧（v2.3 / v2.4），只替换/追加对应帧；音频数据原样拷贝。
 */
final class Id3Tag {
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");

    private Id3Tag() {
    }

    private static final class Frame {
        String id;
        byte[] raw; // 含 10 字节帧头
    }

    private static final class Parsed {
        int ver;
        long audioStart;
        boolean ok;
        List<Frame> frames = new ArrayList<>();
    }

    private static long be32(byte[] b, int off) {
        return ((b[off] & 0xFFL) << 24) | ((b[off + 1] & 0xFFL) << 16) | ((b[off + 2] & 0xFFL) << 8) | (b[off + 3] & 0xFFL);
    }

    private static int synchsafe(byte[] b, int off) {
        return ((b[off] & 0x7F) << 21) | ((b[off + 1] & 0x7F) << 14) | ((b[off + 2] & 0x7F) << 7) | (b[off + 3] & 0x7F);
    }

    private static Parsed parse(File f) {
        Parsed p = new Parsed();
        p.audioStart = 0;
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            long len = raf.length();
            if (len < 10) return p;
            byte[] h = new byte[10];
            raf.readFully(h);
            if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') return p;
            p.ver = h[3] & 0xFF;
            int flags = h[5] & 0xFF;
            int size = synchsafe(h, 6);
            p.audioStart = 10L + size + ((p.ver >= 4 && (flags & 0x10) != 0) ? 10 : 0);
            if (p.audioStart > len) p.audioStart = len;
            // 仅支持非同步处理的 v2.3 / v2.4 标签做帧级保留；其它版本按「重建标签」处理
            if ((p.ver != 3 && p.ver != 4) || (flags & 0x80) != 0 || size <= 0 || size > 16 * 1024 * 1024) {
                p.ok = false;
                return p;
            }
            byte[] tag = new byte[size];
            raf.readFully(tag);
            int pos = 0;
            while (pos + 10 <= size) {
                String id = new String(tag, pos, 4, LATIN1);
                if (id.charAt(0) == '\0') break;
                int fs;
                if (p.ver >= 4) fs = synchsafe(tag, pos + 4);
                else {
                    long v = be32(tag, pos + 4);
                    if (v > size) break;
                    fs = (int) v;
                }
                if (fs <= 0 || pos + 10 + fs > size) break;
                Frame fr = new Frame();
                fr.id = id;
                fr.raw = new byte[10 + fs];
                System.arraycopy(tag, pos, fr.raw, 0, 10 + fs);
                p.frames.add(fr);
                pos += 10 + fs;
            }
            p.ok = true;
            return p;
        } catch (Throwable e) {
            p.ok = false;
            return p;
        } finally {
            if (raf != null) try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 是否已有内嵌封面（APIC）。 */
    static boolean hasPicture(File f) {
        Parsed p = parse(f);
        if (!p.ok) return false;
        for (Frame fr : p.frames) if ("APIC".equals(fr.id)) return true;
        return false;
    }

    /** 是否已有内嵌歌词（USLT）。 */
    static boolean hasLyrics(File f) {
        Parsed p = parse(f);
        if (!p.ok) return false;
        for (Frame fr : p.frames) if ("USLT".equals(fr.id)) return true;
        return false;
    }

    /**
     * 读取 src，把标签 / 封面 / 歌词合并后写到 dst（src 与 dst 不能是同一个文件）。
     */
    static boolean write(File src, File dst, String title, String artist, String album,
                         byte[] cover, String coverMime, String lyrics) {
        RandomAccessFile raf = null;
        OutputStream out = null;
        try {
            Parsed p = parse(src);
            String tTitle = title == null ? "" : title.trim();
            String tArtist = artist == null ? "" : artist.trim();
            String tAlbum = album == null ? "" : album.trim();
            String lrc = lyrics == null ? "" : lyrics.trim();
            boolean addCover = cover != null && cover.length > 0;

            List<byte[]> framesOut = new ArrayList<>();
            if (p.ok) {
                for (Frame fr : p.frames) {
                    if (!tTitle.isEmpty() && "TIT2".equals(fr.id)) continue;
                    if (!tArtist.isEmpty() && "TPE1".equals(fr.id)) continue;
                    if (!tAlbum.isEmpty() && "TALB".equals(fr.id)) continue;
                    if (addCover && "APIC".equals(fr.id)) continue;
                    if (!lrc.isEmpty() && "USLT".equals(fr.id)) continue;
                    framesOut.add(fr.raw);
                }
            }
            int outVer = (p.ok && p.ver == 4) ? 4 : 3;
            if (!tTitle.isEmpty()) framesOut.add(textFrame(outVer, "TIT2", tTitle));
            if (!tArtist.isEmpty()) framesOut.add(textFrame(outVer, "TPE1", tArtist));
            if (!tAlbum.isEmpty()) framesOut.add(textFrame(outVer, "TALB", tAlbum));
            if (addCover) framesOut.add(makeFrame(outVer, "APIC", apicBody(cover, coverMime)));
            if (!lrc.isEmpty()) framesOut.add(makeFrame(outVer, "USLT", usltBody(lrc)));
            if (framesOut.isEmpty()) return false;

            int total = 0;
            for (byte[] fr : framesOut) total += fr.length;
            if (total <= 0 || total > 0x0FFFFFFE) return false;

            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write('I');
            out.write('D');
            out.write('3');
            out.write(outVer);
            out.write(0);
            out.write(0);
            out.write((total >>> 21) & 0x7F);
            out.write((total >>> 14) & 0x7F);
            out.write((total >>> 7) & 0x7F);
            out.write(total & 0x7F);
            for (byte[] fr : framesOut) out.write(fr);

            // 音频数据原样拷贝
            raf = new RandomAccessFile(src, "r");
            long len = raf.length();
            long pos = Math.min(p.audioStart, len);
            raf.seek(pos);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = raf.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            try {
                if (raf != null) raf.close();
            } catch (Throwable ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static byte[] makeFrame(int ver, String id, byte[] body) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(body.length + 10);
        for (int i = 0; i < 4; i++) bo.write(id.charAt(i));
        int n = body.length;
        if (ver >= 4) {
            bo.write((n >>> 21) & 0x7F);
            bo.write((n >>> 14) & 0x7F);
            bo.write((n >>> 7) & 0x7F);
            bo.write(n & 0x7F);
        } else {
            bo.write((n >>> 24) & 0xFF);
            bo.write((n >>> 16) & 0xFF);
            bo.write((n >>> 8) & 0xFF);
            bo.write(n & 0xFF);
        }
        bo.write(0);
        bo.write(0);
        bo.write(body, 0, body.length);
        return bo.toByteArray();
    }

    /** UTF-16LE + BOM 编码（和 MusicDecrypt 写入其它 MP3 标签的编码一致）。 */
    private static byte[] utf16Bom(String s) {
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

    private static byte[] textFrame(int ver, String id, String text) {
        byte[] enc = utf16Bom(text);
        byte[] body = new byte[1 + enc.length];
        body[0] = 0x01;
        System.arraycopy(enc, 0, body, 1, enc.length);
        return makeFrame(ver, id, body);
    }

    private static byte[] apicBody(byte[] cover, String mimeIn) {
        String mime = mimeIn;
        if (mime == null || mime.trim().isEmpty()) mime = OnlineApi.imageMime(cover);
        if (mime == null || mime.trim().isEmpty()) mime = "image/jpeg";
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(0x00); // ISO-8859-1
            byte[] mb = mime.getBytes(LATIN1);
            b.write(mb, 0, mb.length);
            b.write(0x00);
            b.write(0x03); // front cover
            b.write(0x00); // 空描述
            b.write(cover, 0, cover.length);
            return b.toByteArray();
        } catch (Throwable e) {
            return new byte[0];
        }
    }

    /** USLT：编码 0x01 + 语言 eng + 空描述（00 00）+ UTF-16 带 BOM 歌词正文。 */
    private static byte[] usltBody(String lrc) {
        try {
            byte[] enc = utf16Bom(lrc);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(0x01);
            b.write('e');
            b.write('n');
            b.write('g');
            b.write(0x00);
            b.write(0x00);
            b.write(enc, 0, enc.length);
            return b.toByteArray();
        } catch (Throwable e) {
            return new byte[0];
        }
    }
}