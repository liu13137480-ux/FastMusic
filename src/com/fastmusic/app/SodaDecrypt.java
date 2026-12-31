package com.fastmusic.app;

import android.content.Context;
import android.util.Base64;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 汽水音乐（手机版下载 / 车机版播放缓存）解密：
 * 文件是标准 CENC（cenc-aes-ctr）加密的 M4A（enca + sinf/schi/tenc + senc），
 * 密钥两层：spade_a（数据库里的加密密钥载荷）→ decodeSpade 得到 16 字节 AES-128 密钥，
 * 再按 senc 里每个 sample 的 8 字节 IV 做 AES-128-CTR 解密。算法参考开源 soda-decrypt（MIT）。
 */
final class SodaDecrypt {
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final class Tables {
        int[] sizes;
        long[] offsets;
        byte[][] ivs;
        int ivSize = 8;
        int entryOff = -1;
        int sinfOff = -1;
        boolean flac;
        final List<Integer> freeOffs = new ArrayList<Integer>();
    }

    private SodaDecrypt() {
    }

    /**
     * 解密一首汽水音乐文件：src 为已复制到应用缓存的加密文件，dst 为输出 m4a。
     * variant：soda_phone / soda_car，origName：源文件名（用于查密钥）。
     */
    static MusicDecrypt.Result decrypt(Context app, File src, File dst, String variant, String origName) throws MusicDecrypt.Fail {
        SodaMeta.Info info = SodaMeta.lookupInfo(app, variant, origName);
        if (info == null || info.spade == null || info.spade.trim().isEmpty()) {
            throw new MusicDecrypt.Fail("没有找到密钥（先用汽水音乐播放或下载一次）");
        }
        byte[] key = decodeSpade(info.spade);
        if (key == null) throw new MusicDecrypt.Fail("密钥解析失败");
        try {
            if (!decryptCenc(src, dst, key)) throw new MusicDecrypt.Fail("不是汽水音乐加密格式或文件不完整");
        } catch (MusicDecrypt.Fail fe) {
            throw fe;
        } catch (Throwable e) {
            throw new MusicDecrypt.Fail("解密失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        MusicDecrypt.Result r = new MusicDecrypt.Result();
        r.platform = MusicDecrypt.PLAT_SODA;
        r.ext = "m4a";
        r.title = info.title;
        r.artist = info.artist;
        r.album = info.album;
        return r;
    }

    // ==================== 第一层：spade_a → 16 字节 AES 密钥 ====================

    static byte[] decodeSpade(String playAuth) {
        if (playAuth == null) return null;
        try {
            byte[] b = Base64.decode(playAuth.trim(), Base64.DEFAULT);
            if (b == null || b.length < 4) return null;
            int pad = ((b[0] & 0xff) ^ (b[1] & 0xff) ^ (b[2] & 0xff)) - 48;
            if (pad < 0 || b.length < pad + 3) return null;
            int innerStart = 1;
            int innerLen = b.length - pad - 1;
            if (innerLen <= 2) return null;
            byte[] res = new byte[innerLen];
            for (int i = 0; i < innerLen; i++) {
                int bi = b[innerStart + i] & 0xff;
                int buff = i == 0 ? 0xfa : (i == 1 ? 0x55 : (b[innerStart + i - 2] & 0xff));
                int raw = (bi ^ buff) - Integer.bitCount(i) - 21;
                if (raw < 0) raw = ((raw % 255) + 255) % 255;
                res[i] = (byte) raw;
            }
            int v0 = res[0] & 0xff;
            int b36;
            if (v0 >= 48 && v0 <= 57) b36 = v0 - 48;
            else if (v0 >= 97 && v0 <= 122) b36 = v0 - 97 + 10;
            else return null;
            int endIndex = 1 + (b.length - pad - 2) - b36;
            if (endIndex <= 1 || endIndex > innerLen) return null;
            String keyStr = new String(res, 1, endIndex - 1, UTF8).trim();
            if (keyStr.length() != 32) return null;
            byte[] key = new byte[16];
            for (int i = 0; i < 16; i++) {
                int hi = Character.digit(keyStr.charAt(i * 2), 16);
                int lo = Character.digit(keyStr.charAt(i * 2 + 1), 16);
                if (hi < 0 || lo < 0) return null;
                key[i] = (byte) ((hi << 4) | lo);
            }
            return key;
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== 第二层：CENC（AES-128-CTR）解密 M4A ====================

    private static boolean decryptCenc(File src, File dst, byte[] key) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        try {
            long fileLen = raf.length();
            if (fileLen < 16) return false;
            // 顶层 box
            List<long[]> boxes = new ArrayList<long[]>(); // {off, hdr, size}
            List<String> types = new ArrayList<String>();
            int moovIdx = -1;
            int mdatIdx = -1;
            long p = 0;
            while (p + 8 <= fileLen) {
                raf.seek(p);
                byte[] bh = new byte[16];
                int rd = raf.read(bh, 0, 16);
                if (rd < 8) break;
                long size = u32(bh, 0);
                String type = new String(bh, 4, 4, LATIN1);
                int hdr = 8;
                if (size == 1) {
                    if (rd < 16) break;
                    size = u64(bh, 8);
                    hdr = 16;
                } else if (size == 0) {
                    size = fileLen - p;
                }
                if (size < hdr) break;
                if ("moof".equals(type)) return false; // 分片 MP4 不支持
                if ("moov".equals(type)) moovIdx = boxes.size();
                if ("mdat".equals(type)) mdatIdx = boxes.size();
                boxes.add(new long[]{p, hdr, size});
                types.add(type);
                p += size;
            }
            if (moovIdx < 0 || mdatIdx < 0) return false;
            long moovOff = boxes.get(moovIdx)[0];
            long moovSize = boxes.get(moovIdx)[2];
            if (moovSize <= 0 || moovSize > (16L << 20)) return false;
            if (mdatIdx < moovIdx) return false; // 正常都是 moov 在 mdat 前
            byte[] moov = new byte[(int) moovSize];
            raf.seek(moovOff);
            raf.readFully(moov);
            Tables t = parseMoov(moov);
            if (t == null || t.ivs == null || t.sizes == null || t.offsets == null) return false;
            patchMoov(moov, t);

            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            SecretKeySpec sk = new SecretKeySpec(key, "AES");

            OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            try {
                int n = t.sizes.length;
                int si = 0;
                int decrypted = 0;
                byte[] hdrBuf = new byte[16];
                for (int bi = 0; bi < boxes.size(); bi++) {
                    long boff = boxes.get(bi)[0];
                    int bhdr = (int) boxes.get(bi)[1];
                    long bsize = boxes.get(bi)[2];
                    String type = types.get(bi);
                    if ("moov".equals(type)) {
                        out.write(moov);
                        continue;
                    }
                    raf.seek(boff);
                    raf.readFully(hdrBuf, 0, bhdr);
                    out.write(hdrBuf, 0, bhdr);
                    long payloadStart = boff + bhdr;
                    long payloadLen = Math.max(0, Math.min(bsize - bhdr, fileLen - payloadStart));
                    if (!"mdat".equals(type)) {
                        copyRange(raf, out, payloadStart, payloadLen);
                        continue;
                    }
                    long pos = payloadStart;
                    long end = payloadStart + payloadLen;
                    while (pos < end) {
                        if (si < n) {
                            long so = t.offsets[si];
                            int sl = t.sizes[si];
                            if (so == pos) {
                                int len = (int) Math.min((long) sl, end - pos);
                                byte[] buf = new byte[len];
                                raf.seek(pos);
                                raf.readFully(buf);
                                decryptSample(cipher, sk, t.ivs[si], buf);
                                out.write(buf);
                                pos += len;
                                if (len == sl) {
                                    si++;
                                    decrypted++;
                                } else {
                                    break; // 缓存文件被截断
                                }
                                continue;
                            } else if (so > pos) {
                                long gap = Math.min(so, end) - pos;
                                copyRange(raf, out, pos, gap);
                                pos += gap;
                                continue;
                            }
                        }
                        copyRange(raf, out, pos, end - pos);
                        pos = end;
                    }
                }
                return decrypted > 0;
            } finally {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        } finally {
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void decryptSample(Cipher cipher, SecretKeySpec sk, byte[] iv, byte[] buf) throws Exception {
        byte[] iv16 = new byte[16];
        int n = Math.min(16, iv.length);
        System.arraycopy(iv, 0, iv16, 0, n);
        cipher.init(Cipher.DECRYPT_MODE, sk, new IvParameterSpec(iv16));
        byte[] plain = cipher.doFinal(buf);
        System.arraycopy(plain, 0, buf, 0, buf.length);
    }

    private static void copyRange(RandomAccessFile raf, OutputStream out, long off, long len) throws IOException {
        if (len <= 0) return;
        raf.seek(off);
        byte[] buf = new byte[(int) Math.min(1 << 16, len)];
        long left = len;
        while (left > 0) {
            int r = raf.read(buf, 0, (int) Math.min(buf.length, left));
            if (r <= 0) break;
            out.write(buf, 0, r);
            left -= r;
        }
    }

    // ==================== moov 解析 / 补丁 ====================

    private static int[] findChild(byte[] d, int start, int end, String type) {
        int p = start;
        while (p + 8 <= end) {
            long size = u32(d, p);
            int hdr = 8;
            if (size == 1) {
                if (p + 16 > end) break;
                size = u64(d, p + 8);
                hdr = 16;
            } else if (size == 0) {
                size = end - p;
            }
            if (size < hdr || p + size > end) break;
            String t = new String(d, p + 4, 4, LATIN1);
            if (type.equals(t)) return new int[]{p, hdr, (int) size};
            p += (int) size;
        }
        return null;
    }

    private static Tables parseMoov(byte[] moov) {
        int hdr = 8;
        if (u32(moov, 0) == 1) hdr = 16;
        int[] trak = findChild(moov, hdr, moov.length, "trak");
        if (trak == null) return null;
        int[] mdia = findChild(moov, trak[0] + trak[1], trak[0] + trak[2], "mdia");
        if (mdia == null) return null;
        int[] minf = findChild(moov, mdia[0] + mdia[1], mdia[0] + mdia[2], "minf");
        if (minf == null) return null;
        int[] stbl = findChild(moov, minf[0] + minf[1], minf[0] + minf[2], "stbl");
        if (stbl == null) return null;
        Tables t = new Tables();
        List<Integer> sizes = new ArrayList<Integer>();
        long[] stco = null;
        List<int[]> stsc = new ArrayList<int[]>();
        int s = stbl[0] + stbl[1];
        int e = stbl[0] + stbl[2];
        int sencP = -1;
        int sencEnd = -1;
        int p = s;
        while (p + 8 <= e) {
            long size = u32(moov, p);
            int bh = 8;
            if (size == 1) {
                size = u64(moov, p + 8);
                bh = 16;
            }
            if (size < bh || p + size > e) break;
            String type = new String(moov, p + 4, 4, LATIN1);
            int body = p + bh;
            if ("stsd".equals(type)) {
                int entry = body + 8;
                int entrySize = (int) u32(moov, entry);
                t.entryOff = entry;
                String etype = new String(moov, entry + 4, 4, LATIN1);
                if (!"enca".equals(etype)) return null;
                int cs = entry + 8 + 28; // 8 字节 entry 头 + 28 字节音频 sample entry 固定字段
                int ce = entry + entrySize;
                int q = cs;
                while (q + 8 <= ce) {
                    long csz = u32(moov, q);
                    if (csz < 8 || q + csz > ce) break;
                    String ct = new String(moov, q + 4, 4, LATIN1);
                    if ("sinf".equals(ct)) {
                        t.sinfOff = q;
                        int[] schi = findChild(moov, q + 8, (int) (q + csz), "schi");
                        if (schi != null) {
                            int[] tenc = findChild(moov, schi[0] + schi[1], schi[0] + schi[2], "tenc");
                            if (tenc != null) {
                                int ivs = moov[tenc[0] + 15] & 0xff;
                                if (ivs > 0 && ivs <= 16) t.ivSize = ivs;
                            }
                        }
                    } else if ("dfLa".equals(ct)) {
                        t.flac = true;
                    }
                    q += (int) csz;
                }
            } else if ("stsz".equals(type)) {
                long fixed = u32(moov, body + 4);
                int count = (int) u32(moov, body + 8);
                int off = body + 12;
                for (int i = 0; i < count; i++) {
                    if (fixed > 0) sizes.add((int) fixed);
                    else {
                        if (off + 4 > p + size) return null;
                        sizes.add((int) u32(moov, off));
                        off += 4;
                    }
                }
            } else if ("stco".equals(type)) {
                int count = (int) u32(moov, body + 4);
                stco = new long[count];
                int off = body + 8;
                for (int i = 0; i < count; i++) {
                    stco[i] = u32(moov, off);
                    off += 4;
                }
            } else if ("co64".equals(type)) {
                int count = (int) u32(moov, body + 4);
                stco = new long[count];
                int off = body + 8;
                for (int i = 0; i < count; i++) {
                    stco[i] = u64(moov, off);
                    off += 8;
                }
            } else if ("stsc".equals(type)) {
                int count = (int) u32(moov, body + 4);
                int off = body + 8;
                for (int i = 0; i < count; i++) {
                    stsc.add(new int[]{(int) u32(moov, off), (int) u32(moov, off + 4)});
                    off += 12;
                }
            } else if ("senc".equals(type)) {
                sencP = p;
                sencEnd = (int) (p + size);
                t.freeOffs.add(p);
            } else if ("saiz".equals(type) || "saio".equals(type) || "sgpd".equals(type) || "sbgp".equals(type)) {
                t.freeOffs.add(p);
            }
            p += (int) size;
        }
        if (stco == null || stsc.isEmpty()) return null;
        if (sencP < 0) return null;
        {
            int p2 = sencP;
            int sz = sencEnd;
            int flags = ((moov[p2 + 9] & 0xff) << 16) | ((moov[p2 + 10] & 0xff) << 8) | (moov[p2 + 11] & 0xff);
            if ((flags & 2) != 0) return null; // 子样本加密不支持
            int q = p2 + 8 + 4;
            if ((flags & 1) != 0) q += 8;
            int count = (int) u32(moov, q);
            q += 4;
            byte[][] ivs = new byte[count][];
            for (int i = 0; i < count; i++) {
                if (q + t.ivSize > sz) return null;
                ivs[i] = Arrays.copyOfRange(moov, q, q + t.ivSize);
                q += t.ivSize;
            }
            t.ivs = ivs;
        }
        int n = sizes.size();
        t.sizes = new int[n];
        for (int i = 0; i < n; i++) t.sizes[i] = sizes.get(i);
        long[] offs = new long[n];
        int si = 0;
        for (int i = 0; i < stsc.size() && si < n; i++) {
            int firstChunk = stsc.get(i)[0];
            int spc = stsc.get(i)[1];
            int nextFirst = i + 1 < stsc.size() ? stsc.get(i + 1)[0] : stco.length + 1;
            for (int c = firstChunk; c < nextFirst && si < n; c++) {
                if (c - 1 < 0 || c - 1 >= stco.length) return null;
                long off = stco[c - 1];
                for (int k = 0; k < spc && si < n; k++) {
                    offs[si] = off;
                    off += t.sizes[si];
                    si++;
                }
            }
        }
        if (si != n) return null;
        t.offsets = offs;
        if (t.ivs == null || t.ivs.length < n) return null;
        return t;
    }

    /** 原地补丁（不改 moov 大小，stco 偏移仍然有效）：enca→mp4a/fLaC，sinf 与加密辅助 box 改名 free。 */
    private static void patchMoov(byte[] moov, Tables t) {
        if (t.entryOff >= 0) {
            byte[] fourcc = t.flac ? "fLaC".getBytes(LATIN1) : "mp4a".getBytes(LATIN1);
            System.arraycopy(fourcc, 0, moov, t.entryOff + 4, 4);
        }
        if (t.sinfOff >= 0) {
            byte[] free = "free".getBytes(LATIN1);
            System.arraycopy(free, 0, moov, t.sinfOff + 4, 4);
        }
        byte[] free = "free".getBytes(LATIN1);
        for (int off : t.freeOffs) {
            System.arraycopy(free, 0, moov, off + 4, 4);
        }
    }

    private static long u32(byte[] d, int p) {
        return ((d[p] & 0xffL) << 24) | ((d[p + 1] & 0xffL) << 16) | ((d[p + 2] & 0xffL) << 8) | (d[p + 3] & 0xffL);
    }

    private static long u64(byte[] d, int p) {
        return (u32(d, p) << 32) | u32(d, p + 4);
    }
}