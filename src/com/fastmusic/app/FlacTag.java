package com.fastmusic.app;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 给解密出来的 FLAC 写入标签（TITLE / ARTIST / ALBUM）、内嵌封面（PICTURE 块）和歌词（LYRICS），
 * 这样系统媒体库、本 App 和其它播放器都能识别歌名、歌手、封面和歌词。
 * 纯 Java 重写元数据块，音频帧原样拷贝，不重新编码。
 */
final class FlacTag {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String DEFAULT_VENDOR = "FastMusic";

    private FlacTag() {
    }

    /** 要一起写入的可选内容（为 null 表示不改动对应部分）。 */
    static final class Extra {
        final byte[] cover;
        final String coverMime;
        final String lyrics;

        Extra(byte[] cover, String coverMime, String lyrics) {
            this.cover = cover;
            this.coverMime = coverMime;
            this.lyrics = lyrics;
        }
    }

    private static boolean lyricsKey(String key) {
        return key.equals("LYRICS") || key.equals("UNSYNCEDLYRICS") || key.equals("UNSYNCED LYRICS")
                || key.equals("LYRIC") || key.equals("LRC") || key.equals("SYNCEDLYRICS");
    }

    static boolean write(File src, File dst, String title, String artist, String album) {
        return write(src, dst, title, artist, album, null);
    }

    /**
     * 读取 src，把 tags / 封面 / 歌词合并后写到 dst（src 与 dst 不能是同一个文件）。
     * 成功返回 true；不是 FLAC 或解析失败返回 false。
     */
    static boolean write(File src, File dst, String title, String artist, String album, Extra extra) {
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new BufferedInputStream(new FileInputStream(src), 1 << 16);
            byte[] magic = readFully(in, 4);
            if (magic == null || magic.length < 4 || magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') return false;

            List<byte[]> blocks = new ArrayList<>(); // 每个元素：完整块数据（不含 4 字节块头）
            List<Integer> types = new ArrayList<>();
            while (true) {
                int h = in.read();
                if (h < 0) return false;
                boolean last = (h & 0x80) != 0;
                int type = h & 0x7F;
                byte[] lb = readFully(in, 3);
                if (lb == null) return false;
                int len = ((lb[0] & 0xFF) << 16) | ((lb[1] & 0xFF) << 8) | (lb[2] & 0xFF);
                byte[] data = len == 0 ? new byte[0] : readFully(in, len);
                if (data == null) return false;
                blocks.add(data);
                types.add(type);
                if (last) break;
            }

            boolean addCover = extra != null && extra.cover != null && extra.cover.length > 0;
            String newLyrics = extra != null && extra.lyrics != null ? extra.lyrics.trim() : "";
            String tTitle = title == null ? "" : title.trim();
            String tArtist = artist == null ? "" : artist.trim();
            String tAlbum = album == null ? "" : album.trim();

            // 组装新的 VORBIS_COMMENT 内容
            List<String> comments = new ArrayList<>();
            String vendor = DEFAULT_VENDOR;
            boolean sawVc = false;
            for (int i = 0; i < blocks.size(); i++) {
                if (types.get(i) == 4) {
                    sawVc = true;
                    try {
                        byte[] d = blocks.get(i);
                        int p = 0;
                        if (d.length < 8) break;
                        int vlen = le32(d, p);
                        p += 4;
                        if (vlen < 0 || p + vlen + 4 > d.length) break;
                        vendor = new String(d, p, vlen, UTF8);
                        p += vlen;
                        int cnt = le32(d, p);
                        p += 4;
                        for (int k = 0; k < cnt && p + 4 <= d.length; k++) {
                            int clen = le32(d, p);
                            p += 4;
                            if (clen < 0 || p + clen > d.length) break;
                            comments.add(new String(d, p, clen, UTF8));
                            p += clen;
                        }
                    } catch (Throwable ignored) {
                    }
                    break;
                }
            }
            // 去掉要替换的旧标签，保留其它字段（ENCODER / QMQUALITY 等）
            List<String> kept = new ArrayList<>();
            for (String c : comments) {
                int eq = c.indexOf('=');
                String key = eq > 0 ? c.substring(0, eq).trim().toUpperCase(Locale.ROOT) : "";
                if (!tTitle.isEmpty() && key.equals("TITLE")) continue;
                if (!tArtist.isEmpty() && key.equals("ARTIST")) continue;
                if (!tAlbum.isEmpty() && key.equals("ALBUM")) continue;
                if (!newLyrics.isEmpty() && lyricsKey(key)) continue;
                kept.add(c);
            }
            addField(kept, "TITLE", tTitle);
            addField(kept, "ARTIST", tArtist);
            addField(kept, "ALBUM", tAlbum);
            addField(kept, "LYRICS", newLyrics);

            byte[] newVc = null;
            if (sawVc || !kept.isEmpty()) {
                byte[] vendorBytes = vendor.getBytes(UTF8);
                ByteArrayOutputStream vb = new ByteArrayOutputStream();
                writeLe32(vb, vendorBytes.length);
                vb.write(vendorBytes);
                writeLe32(vb, kept.size());
                for (String c : kept) {
                    byte[] cb = c.getBytes(UTF8);
                    writeLe32(vb, cb.length);
                    vb.write(cb);
                }
                newVc = vb.toByteArray();
            }

            // 组装最终块序列
            List<byte[]> outData = new ArrayList<>();
            List<Integer> outTypes = new ArrayList<>();
            boolean vcWritten = false;
            for (int i = 0; i < blocks.size(); i++) {
                int type = types.get(i);
                byte[] data = blocks.get(i);
                if (type == 4) {
                    if (!vcWritten && newVc != null) {
                        outData.add(newVc);
                        outTypes.add(4);
                        vcWritten = true;
                    }
                    continue;
                }
                if (type == 6 && addCover) continue; // 替换旧封面
                outData.add(data);
                outTypes.add(type);
                if (i == 0 && !vcWritten && newVc != null) {
                    // 原来没有 VORBIS_COMMENT：紧跟在 STREAMINFO 后插入
                    outData.add(newVc);
                    outTypes.add(4);
                    vcWritten = true;
                }
            }
            if (!vcWritten && newVc != null) {
                outData.add(newVc);
                outTypes.add(4);
            }
            if (addCover) {
                outData.add(buildPictureBlock(extra.cover, extra.coverMime));
                outTypes.add(6);
            }
            if (outData.isEmpty()) return false;

            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            out.write(magic, 0, 4);
            for (int i = 0; i < outData.size(); i++) {
                byte[] data = outData.get(i);
                writeBlockHeader(out, i == outData.size() - 1, outTypes.get(i), data.length);
                out.write(data);
            }
            // 音频帧原样拷贝
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** FLAC PICTURE（type=6）块内容：正面封面，宽高填 0（播放器按图片自身尺寸解码）。 */
    private static byte[] buildPictureBlock(byte[] cover, String mimeIn) {
        String mime = mimeIn;
        if (mime == null || mime.trim().isEmpty()) mime = OnlineApi.imageMime(cover);
        if (mime == null || mime.trim().isEmpty()) mime = "image/jpeg";
        try {
            ByteArrayOutputStream pic = new ByteArrayOutputStream();
            writeBe32(pic, 3); // picture type: front cover
            byte[] mb = mime.getBytes("US-ASCII");
            writeBe32(pic, mb.length);
            pic.write(mb);
            writeBe32(pic, 0); // description length
            writeBe32(pic, 0); // width
            writeBe32(pic, 0); // height
            writeBe32(pic, 24); // color depth
            writeBe32(pic, 0); // colors used
            writeBe32(pic, cover.length);
            pic.write(cover);
            return pic.toByteArray();
        } catch (Throwable e) {
            return new byte[0];
        }
    }

    // ==================== 读取（判断是否需要补封面 / 歌词） ====================

    /** 遍历元数据块，返回 TITLE / ARTIST / ALBUM（缺失的为空串）；非 FLAC 返回全空数组。 */
    static String[] read(File f) {
        String[] out = new String[]{"", "", ""};
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            long len = raf.length();
            if (len < 8) return out;
            byte[] magic = new byte[4];
            raf.readFully(magic);
            if (magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') return out;
            for (int guard = 0; guard < 64; guard++) {
                int h = raf.read();
                if (h < 0) break;
                int type = h & 0x7F;
                boolean last = (h & 0x80) != 0;
                int b1 = raf.read(), b2 = raf.read(), b3 = raf.read();
                if (b1 < 0 || b2 < 0 || b3 < 0) break;
                int blen = (b1 << 16) | (b2 << 8) | b3;
                long next = raf.getFilePointer() + blen;
                if (type == 4 && blen > 8 && blen < 4 * 1024 * 1024) {
                    byte[] d = new byte[blen];
                    raf.readFully(d);
                    for (String c : parseComments(d)) {
                        int eq = c.indexOf('=');
                        if (eq <= 0) continue;
                        String k = c.substring(0, eq).trim().toUpperCase(Locale.ROOT);
                        String v = c.substring(eq + 1).trim();
                        if (k.equals("TITLE") && out[0].isEmpty()) out[0] = v;
                        else if (k.equals("ARTIST") && out[1].isEmpty()) out[1] = v;
                        else if (k.equals("ALBUM") && out[2].isEmpty()) out[2] = v;
                    }
                    return out;
                }
                if (last) break;
                if (next > len) break;
                raf.seek(next);
            }
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /** 是否已有内嵌封面（PICTURE 块，且长度大于 0）。 */
    static boolean hasPicture(File f) {
        return hasBlock(f, 6);
    }

    /** 是否已有带时间轴的内嵌歌词（VORBIS_COMMENT 里的 LYRICS / UNSYNCEDLYRICS 等）。 */
    static boolean hasLyrics(File f) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            long len = raf.length();
            if (len < 8) return false;
            raf.seek(4);
            for (int guard = 0; guard < 64; guard++) {
                int h = raf.read();
                if (h < 0) break;
                int type = h & 0x7F;
                boolean last = (h & 0x80) != 0;
                int b1 = raf.read(), b2 = raf.read(), b3 = raf.read();
                if (b1 < 0 || b2 < 0 || b3 < 0) break;
                int blen = (b1 << 16) | (b2 << 8) | b3;
                long next = raf.getFilePointer() + blen;
                if (type == 4 && blen > 8 && blen < 4 * 1024 * 1024) {
                    byte[] d = new byte[blen];
                    raf.readFully(d);
                    for (String c : parseComments(d)) {
                        int eq = c.indexOf('=');
                        if (eq <= 0) continue;
                        String k = c.substring(0, eq).trim().toUpperCase(Locale.ROOT);
                        String v = c.substring(eq + 1).trim();
                        if (lyricsKey(k) && !v.isEmpty()) return true;
                    }
                    return false;
                }
                if (last) break;
                if (next > len) break;
                raf.seek(next);
            }
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static boolean hasBlock(File f, int wantType) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            long len = raf.length();
            if (len < 8) return false;
            byte[] magic = new byte[4];
            raf.readFully(magic);
            if (magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') return false;
            for (int guard = 0; guard < 64; guard++) {
                int h = raf.read();
                if (h < 0) break;
                int type = h & 0x7F;
                boolean last = (h & 0x80) != 0;
                int b1 = raf.read(), b2 = raf.read(), b3 = raf.read();
                if (b1 < 0 || b2 < 0 || b3 < 0) break;
                int blen = (b1 << 16) | (b2 << 8) | b3;
                if (type == wantType && blen > 0) return true;
                if (last) break;
                long next = raf.getFilePointer() + blen;
                if (next > len) break;
                raf.seek(next);
            }
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /** 解析 VORBIS_COMMENT 块内容为 "KEY=value" 列表。 */
    private static List<String> parseComments(byte[] d) {
        List<String> out = new ArrayList<>();
        try {
            int p = 0;
            int vlen = le32(d, p);
            p += 4;
            if (vlen < 0 || p + vlen + 4 > d.length) return out;
            p += vlen;
            int cnt = le32(d, p);
            p += 4;
            for (int k = 0; k < cnt && p + 4 <= d.length; k++) {
                int clen = le32(d, p);
                p += 4;
                if (clen < 0 || p + clen > d.length) break;
                out.add(new String(d, p, clen, UTF8));
                p += clen;
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    // ==================== 工具 ====================

    private static void addField(List<String> list, String key, String value) {
        if (value == null) return;
        String v = value.trim();
        if (v.isEmpty()) return;
        list.add(key + "=" + v);
    }

    private static void writeBlockHeader(OutputStream out, boolean last, int type, int len) throws Exception {
        out.write((last ? 0x80 : 0) | (type & 0x7F));
        out.write((len >>> 16) & 0xFF);
        out.write((len >>> 8) & 0xFF);
        out.write(len & 0xFF);
    }

    private static void writeBe32(OutputStream out, int v) throws Exception {
        out.write((v >>> 24) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private static int le32(byte[] b, int off) {
        if (off + 4 > b.length) return -1;
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static void writeLe32(OutputStream out, int v) throws Exception {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static byte[] readFully(InputStream in, int n) {
        byte[] b = new byte[n];
        int done = 0;
        try {
            while (done < n) {
                int r = in.read(b, done, n - done);
                if (r <= 0) return done == 0 ? new byte[0] : null;
                done += r;
            }
        } catch (Throwable e) {
            return null;
        }
        return b;
    }
}