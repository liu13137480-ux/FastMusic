package com.fastmusic.app;

import java.io.IOException;
import java.io.InputStream;

/**
 * 极简 LZMA1（.lzma alone 格式）流式解码器：只用标准库，按需解出前缀字节。
 * 仅用于在设备上解压 assets/kugou_key.lzma（酷狗 KGM/VPR 解密用公钥表，解压后约 70MB），
 * 避免把未压缩大表打进 APK，也避免引入第三方解压库。
 */
final class Lzma {
    private static final long TOP_VALUE = 1L << 24;
    private static final int PROB_INIT = 2048 >>> 1;
    // 固定概率表布局（与 LZMA SDK 一致）：isMatch(192) isRep(12) isRepG0(12) isRepG1(12) isRepG2(12)
    // isRep0Long(192) posSlot(4*64) posDecoders(115) posAlign(16) lenDecoder(514) repLenDecoder(514) = 1846
    private static final int OFF_IS_REP = 192;
    private static final int OFF_IS_REP_G0 = 204;
    private static final int OFF_IS_REP_G1 = 216;
    private static final int OFF_IS_REP_G2 = 228;
    private static final int OFF_IS_REP0_LONG = 240;
    private static final int OFF_POS_SLOT = 432;
    private static final int OFF_POS_DECODERS = 688;
    private static final int OFF_POS_ALIGN = 803;
    private static final int OFF_LEN = 819;
    private static final int OFF_REP_LEN = 1333;
    private static final int OFF_LITERALS = 1846;

    private final InputStream in;
    private final byte[] inBuf = new byte[1 << 16];
    private int inPos, inLen;
    private boolean inEof;

    private long range, code;
    private final short[] probs;
    private final int lc, lp, pb, posStateMask, lpMask;
    private int state;
    private final int[] rep = new int[4];

    private byte[] out;
    private int outLen;
    private boolean finished;
    private final long uncompressedSize;

    private Lzma(InputStream in, int lc, int lp, int pb, long uncompressedSize) {
        this.in = in;
        this.lc = lc;
        this.lp = lp;
        this.pb = pb;
        this.posStateMask = (1 << pb) - 1;
        this.lpMask = (1 << lp) - 1;
        this.probs = new short[OFF_LITERALS + (0x300 << (lc + lp))];
        java.util.Arrays.fill(probs, (short) PROB_INIT);
        this.uncompressedSize = uncompressedSize;
        this.out = new byte[1 << 20];
    }

    static Lzma open(InputStream in) throws IOException {
        int props = in.read();
        if (props < 0) throw new IOException("LZMA 头部缺失");
        int d = props & 0xFF;
        int lc = d % 9;
        d /= 9;
        int lp = d % 5;
        int pb = d / 5;
        if (pb > 4) throw new IOException("LZMA 属性非法");
        byte[] hdr = new byte[12];
        readFully(in, hdr, 0, 12);
        long unp = 0;
        for (int i = 0; i < 8; i++) unp |= ((long) (hdr[4 + i] & 0xFF)) << (8 * i);
        Lzma z = new Lzma(in, lc, lp, pb, unp);
        z.rcInit();
        return z;
    }

    private static void readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = in.read(b, off + done, len - done);
            if (n <= 0) throw new IOException("LZMA 头部不完整");
            done += n;
        }
    }

    private void rcInit() throws IOException {
        int b = rb();
        if (b != 0) throw new IOException("LZMA 范围编码头非法");
        long v = 0;
        for (int i = 0; i < 4; i++) v = (v << 8) | rb();
        code = v;
        range = 0xFFFFFFFFL;
    }

    /** 读一个字节；流结束按 SDK 约定返回 0。 */
    private int rb() {
        if (inPos >= inLen) {
            if (inEof) return 0;
            int n;
            try {
                n = in.read(inBuf, 0, inBuf.length);
            } catch (IOException e) {
                n = -1;
            }
            if (n <= 0) {
                inEof = true;
                return 0;
            }
            inPos = 0;
            inLen = n;
        }
        return inBuf[inPos++] & 0xFF;
    }

    private int decodeBit(int idx) {
        int prob = probs[idx];
        long bound = (range >>> 11) * prob;
        int bit;
        if (code < bound) {
            range = bound;
            probs[idx] = (short) (prob + ((2048 - prob) >>> 5));
            bit = 0;
        } else {
            range -= bound;
            code -= bound;
            probs[idx] = (short) (prob - (prob >>> 5));
            bit = 1;
        }
        if (range < TOP_VALUE) {
            range = (range << 8) & 0xFFFFFFFFL;
            code = ((code << 8) | rb()) & 0xFFFFFFFFL;
        }
        return bit;
    }

    private int decodeBitTree(int base, int numBits) {
        int m = 1;
        for (int i = 0; i < numBits; i++) m = (m << 1) | decodeBit(base + m);
        return m - (1 << numBits);
    }

    private int decodeBitTreeReverse(int base, int numBits) {
        int m = 1;
        int symbol = 0;
        for (int i = 0; i < numBits; i++) {
            int bit = decodeBit(base + m);
            m = (m << 1) | bit;
            symbol |= bit << i;
        }
        return symbol;
    }

    private long decodeDirectBits(int numBits) {
        long res = 0;
        for (int i = numBits; i != 0; i--) {
            range >>>= 1;
            long t = (code - range) >>> 63;
            code -= range & (t - 1);
            res = (res << 1) | (1 - t);
            if (range < TOP_VALUE) {
                range = (range << 8) & 0xFFFFFFFFL;
                code = ((code << 8) | rb()) & 0xFFFFFFFFL;
            }
        }
        return res;
    }

    private int lenDecode(int base, int posState) {
        if (decodeBit(base) == 0) return decodeBitTree(base + 2 + posState * 8, 3);
        if (decodeBit(base + 1) == 0) return 8 + decodeBitTree(base + 2 + 128 + posState * 8, 3);
        return 16 + decodeBitTree(base + 258, 8);
    }

    private void grow(int need) {
        int n = out.length;
        while (n < need) n = n > (1 << 29) ? need : n * 2;
        out = java.util.Arrays.copyOf(out, n);
    }

    private void run(int need) throws IOException {
        while (outLen < need && !finished) {
            if (uncompressedSize >= 0 && outLen >= uncompressedSize) {
                finished = true;
                break;
            }
            final int posState = outLen & posStateMask;
            if (decodeBit((state << 4) + posState) == 0) {
                int litBase = OFF_LITERALS + 0x300 * (((outLen & lpMask) << lc) + ((outLen > 0 ? (out[outLen - 1] & 0xFF) : 0) >>> (8 - lc)));
                int symbol = 1;
                if (state >= 7) {
                    int matchByte = out[outLen - rep[0] - 1] & 0xFF;
                    do {
                        int matchBit = (matchByte >>> 7) & 1;
                        matchByte <<= 1;
                        int bit = decodeBit(litBase + ((1 + matchBit) << 8) + symbol);
                        symbol = (symbol << 1) | bit;
                        if (matchBit != bit) {
                            while (symbol < 0x100) symbol = (symbol << 1) | decodeBit(litBase + symbol);
                            break;
                        }
                    } while (symbol < 0x100);
                } else {
                    do {
                        symbol = (symbol << 1) | decodeBit(litBase + symbol);
                    } while (symbol < 0x100);
                }
                if (outLen >= out.length) grow(outLen + 1);
                out[outLen++] = (byte) symbol;
                state = state < 4 ? 0 : (state < 10 ? state - 3 : state - 6);
                continue;
            }
            int len;
            if (decodeBit(OFF_IS_REP + state) != 0) {
                if (decodeBit(OFF_IS_REP_G0 + state) == 0) {
                    if (decodeBit(OFF_IS_REP0_LONG + ((state << 4) + posState)) == 0) {
                        state = state < 7 ? 9 : 11;
                        if (rep[0] < 0 || rep[0] >= outLen) throw new IOException("LZMA 数据损坏(shortrep) out=" + outLen + " rep0=" + rep[0]);
                        if (outLen >= out.length) grow(outLen + 1);
                        out[outLen] = out[outLen - rep[0] - 1];
                        outLen++;
                        continue;
                    }
                    len = lenDecode(OFF_REP_LEN, posState) + 2;
                    state = state < 7 ? 8 : 11;
                } else {
                    int dist;
                    if (decodeBit(OFF_IS_REP_G1 + state) == 0) {
                        dist = rep[1];
                    } else {
                        if (decodeBit(OFF_IS_REP_G2 + state) == 0) {
                            dist = rep[2];
                        } else {
                            dist = rep[3];
                            rep[3] = rep[2];
                        }
                        rep[2] = rep[1];
                    }
                    rep[1] = rep[0];
                    rep[0] = dist;
                    len = lenDecode(OFF_REP_LEN, posState) + 2;
                    state = state < 7 ? 8 : 11;
                }
            } else {
                rep[3] = rep[2];
                rep[2] = rep[1];
                rep[1] = rep[0];
                len = lenDecode(OFF_LEN, posState) + 2;
                state = state < 7 ? 7 : 10;
                int lps = len - 2;
                if (lps > 3) lps = 3;
                int posSlot = decodeBitTree(OFF_POS_SLOT + lps * 64, 6);
                rep[0] = posSlot;
                if (posSlot >= 4) {
                    int numDirectBits = (posSlot >>> 1) - 1;
                    rep[0] = (2 | (posSlot & 1)) << numDirectBits;
                    if (posSlot < 14) {
                        rep[0] += decodeBitTreeReverse(OFF_POS_DECODERS + rep[0] - posSlot, numDirectBits);
                    } else {
                        rep[0] += (int) (decodeDirectBits(numDirectBits - 4) << 4);
                        rep[0] += decodeBitTreeReverse(OFF_POS_ALIGN, 4);
                    }
                }
                if (rep[0] == -1) {
                    finished = true;
                    break;
                }
            }
            if (rep[0] < 0 || rep[0] >= outLen) throw new IOException("LZMA 数据损坏 out=" + outLen + " rep0=" + rep[0] + " len=" + len + " state=" + state);
            int dist = rep[0] + 1;
            if (outLen + len > out.length) grow(outLen + len);
            for (int i = 0; i < len; i++) out[outLen + i] = out[outLen + i - dist];
            outLen += len;
        }
        if (need > outLen && (finished || (uncompressedSize >= 0 && outLen >= uncompressedSize))) {
            return;
        }
        if (need > outLen && inEof) {
            // 输入耗尽仍不足：继续尝试也没有数据
            finished = true;
        }
    }

    /** 确保已解出至少 need 字节（不超过流的真实长度）。 */
    void ensure(int need) throws IOException {
        if (need > out.length) grow(need);
        run(need);
    }

    int length() {
        return outLen;
    }

    byte[] buffer() {
        return out;
    }

    boolean finished() {
        return finished;
    }
}