package com.fastmusic.app;

import java.io.ByteArrayOutputStream;
import java.util.zip.Inflater;

/**
 * 逐字歌词解密器。
 *
 * 密文是 hex 字符串，解密链：hex → 专用 3DES(DES-EDE3/ECB) → zlib → UTF-8。
 * 这里的 DES 是非标准变体：密钥位序、PC-2 压缩偏移、IP/FP 表、两个 S-box
 * 都与教科书 DES 不同，标准库 javax.crypto 解出来是乱码，故完整自实现。
 * 算法逐行移植自公开的 TaskbarLyrics / amll-lyric 实现，并已用真实歌曲端到端验证。
 */
final class QrcCipher {
    private QrcCipher() {}

    private static final int[] BOX1={14,4,13,1,2,15,11,8,3,10,6,12,5,9,0,7,0,15,7,4,14,2,13,1,10,6,12,11,9,5,3,8,4,1,14,8,13,6,2,11,15,12,9,7,3,10,5,0,15,12,8,2,4,9,1,7,5,11,3,14,10,0,6,13};
    private static final int[] BOX2={15,1,8,14,6,11,3,4,9,7,2,13,12,0,5,10,3,13,4,7,15,2,8,15,12,0,1,10,6,9,11,5,0,14,7,11,10,4,13,1,5,8,12,6,9,3,2,15,13,8,10,1,3,15,4,2,11,6,7,12,0,5,14,9};
    private static final int[] BOX3={10,0,9,14,6,3,15,5,1,13,12,7,11,4,2,8,13,7,0,9,3,4,6,10,2,8,5,14,12,11,15,1,13,6,4,9,8,15,3,0,11,1,2,12,5,10,14,7,1,10,13,0,6,9,8,7,4,15,14,3,11,5,2,12};
    private static final int[] BOX4={7,13,14,3,0,6,9,10,1,2,8,5,11,12,4,15,13,8,11,5,6,15,0,3,4,7,2,12,1,10,14,9,10,6,9,0,12,11,7,13,15,1,3,14,5,2,8,4,3,15,0,6,10,10,13,8,9,4,5,11,12,7,2,14};
    private static final int[] BOX5={2,12,4,1,7,10,11,6,8,5,3,15,13,0,14,9,14,11,2,12,4,7,13,1,5,0,15,10,3,9,8,6,4,2,1,11,10,13,7,8,15,9,12,5,6,3,0,14,11,8,12,7,1,14,2,13,6,15,0,9,10,4,5,3};
    private static final int[] BOX6={12,1,10,15,9,2,6,8,0,13,3,4,14,7,5,11,10,15,4,2,7,12,9,5,6,1,13,14,0,11,3,8,9,14,15,5,2,8,12,3,7,0,4,10,1,13,11,6,4,3,2,12,9,5,15,10,11,14,1,7,6,0,8,13};
    private static final int[] BOX7={4,11,2,14,15,0,8,13,3,12,9,7,5,10,6,1,13,0,11,7,4,9,1,10,14,3,5,12,2,15,8,6,1,4,11,13,12,3,7,14,10,15,6,8,0,5,9,2,6,11,13,8,1,4,10,7,9,5,0,15,14,2,3,12};
    private static final int[] BOX8={13,2,8,4,6,15,11,1,10,9,3,14,5,0,12,7,1,15,13,8,10,3,7,4,12,5,6,11,0,14,9,2,7,11,4,1,9,12,14,2,0,6,10,13,15,3,5,8,2,1,14,7,4,10,8,13,15,12,9,0,3,5,6,11};
    private static final int[][] BOX = {BOX1,BOX2,BOX3,BOX4,BOX5,BOX6,BOX7,BOX8};
    private static final int[] KEY_RND_SHIFT={1,1,2,2,2,2,2,2,1,2,2,2,2,2,2,1};
    private static final int[] KEY_PERM_C={56,48,40,32,24,16,8,0,57,49,41,33,25,17,9,1,58,50,42,34,26,18,10,2,59,51,43,35};
    private static final int[] KEY_PERM_D={62,54,46,38,30,22,14,6,61,53,45,37,29,21,13,5,60,52,44,36,28,20,12,4,27,19,11,3};
    private static final int[] KEY_COMPRESSION={13,16,10,23,0,4,2,27,14,5,20,9,22,18,11,3,25,7,15,6,26,19,12,1,40,51,30,36,46,54,29,39,50,44,32,47,43,48,38,55,33,52,45,41,49,35,28,31};
    private static final int[] O0={57,49,41,33,25,17,9,1,59,51,43,35,27,19,11,3,61,53,45,37,29,21,13,5,63,55,47,39,31,23,15,7};
    private static final int[] O1={56,48,40,32,24,16,8,0,58,50,42,34,26,18,10,2,60,52,44,36,28,20,12,4,62,54,46,38,30,22,14,6};
    private static final int[] OI={3,2,1,0,7,6,5,4}, BO={7,6,5,4,3,2,1,0};
    private static final int[][] SHIFTS={
            {15,0},{6,1},{19,2},{20,3},{28,4},{11,5},{27,6},{16,7},
            {0,8},{14,9},{22,10},{25,11},{4,12},{17,13},{30,14},{9,15},
            {1,16},{7,17},{23,18},{13,19},{31,20},{26,21},{2,22},{8,23},
            {18,24},{12,25},{29,26},{5,27},{21,28},{10,29},{3,30},{24,31}
    };
    private static final int ENCRYPT=1, DECRYPT=0;

    /** 返回一把钥匙的 16 轮子密钥，每轮 6 字节：int[16][6]。 */
    private static int[][] keySchedule(byte[] key, int offset, int mode) {
        int c=0, d=0;
        for (int i=0;i<28;i++) {
            c |= gba(key, KEY_PERM_C[i]+offset*8, 31-i);
            d |= gba(key, KEY_PERM_D[i]+offset*8, 31-i);
        }
        int[][] sched = new int[16][6];
        for (int i=0;i<16;i++) {
            int sh = KEY_RND_SHIFT[i];
            c = ((c<<sh) | (c>>>(28-sh))) & 0xFFFFFFF0;
            d = ((d<<sh) | (d>>>(28-sh))) & 0xFFFFFFF0;
            int toGen = mode==DECRYPT ? 15-i : i;
            int[] k = sched[toGen];
            for (int j=0;j<6;j++) k[j]=0;
            for (int kk=0;kk<24;kk++) k[kk/8] |= gbR(c, KEY_COMPRESSION[kk], 7-(kk%8));
            for (int kk=24;kk<48;kk++) k[kk/8] |= gbR(d, KEY_COMPRESSION[kk]-27, 7-(kk%8));
        }
        return sched;
    }

    private static int[][][] tripleDesKeySetup(byte[] key, int mode) {
        int[][][] s = new int[3][][];
        if (mode==ENCRYPT) {
            s[0]=keySchedule(key,0,ENCRYPT); s[1]=keySchedule(key,8,DECRYPT); s[2]=keySchedule(key,16,ENCRYPT);
        } else {
            // 解密顺序：schedule[0]=K3(offset16), [1]=K2, [2]=K1 —— 关键，顺序错则全盘乱码
            s[0]=keySchedule(key,16,DECRYPT); s[1]=keySchedule(key,8,ENCRYPT); s[2]=keySchedule(key,0,DECRYPT);
        }
        return s;
    }

    private static int gba(byte[] a, int b, int c) {
        int idx = (b/32)*4 + 3 - ((b%32)/8);
        return ((a[idx] & 0xFF) >>> (7-(b%8)) & 1) << c;
    }
    private static int gbR(int a, int b, int c) { return ((a>>>(31-b)) & 1) << c; }
    private static int gbL(int a, int b, int c) { return ((a<<b) & 0x80000000) >>> c; }
    private static int fsb(int a) { return (a & 0x20) | ((a & 0x1f) >>> 1) | ((a & 0x01) << 4); }

    private static int[] initialPerm(byte[] input) {
        int[] st = new int[2];
        for (int j=0;j<32;j++) { st[0] |= gba(input, O0[j], 31-j); st[1] |= gba(input, O1[j], 31-j); }
        return st;
    }

    private static byte[] invInitialPerm(int[] st) {
        byte[] out = new byte[8];
        for (int i=0;i<8;i++) {
            out[OI[i]] = (byte)(gbR(st[1],BO[i],7)|gbR(st[0],BO[i],6)|gbR(st[1],BO[i]+8,5)|gbR(st[0],BO[i]+8,4)
                    |gbR(st[1],BO[i]+16,3)|gbR(st[0],BO[i]+16,2)|gbR(st[1],BO[i]+24,1)|gbR(st[0],BO[i]+24,0));
        }
        return out;
    }

    private static int f(int stateIn, int[] key) {
        int t1 = gbL(stateIn,31,0)|((stateIn&0xF0000000)>>>1)|gbL(stateIn,4,5)|gbL(stateIn,3,6)
                |((stateIn&0x0f000000)>>>3)|gbL(stateIn,8,11)|gbL(stateIn,7,12)|((stateIn&0x00f00000)>>>5)
                |gbL(stateIn,12,17)|gbL(stateIn,11,18)|((stateIn&0x000f0000)>>>7)|gbL(stateIn,16,23);
        int t2 = gbL(stateIn,15,0)|((stateIn&0x0000f000)<<15)|gbL(stateIn,20,5)|gbL(stateIn,19,6)
                |((stateIn&0x00000f00)<<13)|gbL(stateIn,24,11)|gbL(stateIn,23,12)|((stateIn&0x000000f0)<<11)
                |gbL(stateIn,28,17)|gbL(stateIn,27,18)|((stateIn&0x0000000f)<<9)|gbL(stateIn,0,23);
        int x0=((t1>>>24)&0xFF)^(key[0]&0xFF), x1=((t1>>>16)&0xFF)^(key[1]&0xFF), x2=((t1>>>8)&0xFF)^(key[2]&0xFF);
        int x3=((t2>>>24)&0xFF)^(key[3]&0xFF), x4=((t2>>>16)&0xFF)^(key[4]&0xFF), x5=((t2>>>8)&0xFF)^(key[5]&0xFF);
        int s = (BOX[0][fsb(x0>>>2)]<<28)|(BOX[1][fsb(((x0&3)<<4)|(x1>>>4))]<<24)
                |(BOX[2][fsb(((x1&0x0f)<<2)|(x2>>>6))]<<20)|(BOX[3][fsb(x2&0x3f)]<<16)
                |(BOX[4][fsb(x3>>>2)]<<12)|(BOX[5][fsb(((x3&3)<<4)|(x4>>>4))]<<8)
                |(BOX[6][fsb(((x4&0x0f)<<2)|(x5>>>6))]<<4)|BOX[7][fsb(x5&0x3f)];
        int r=0;
        for (int[] sc: SHIFTS) r |= gbL(s, sc[0], sc[1]);
        return r;
    }

    private static byte[] crypt(byte[] input, int[][] key) {
        int[] st = initialPerm(input);
        for (int i=0;i<15;i++) { int t=st[1]; st[1]=f(st[1],key[i])^st[0]; st[0]=t; }
        st[0] = f(st[1],key[15])^st[0];
        return invInitialPerm(st);
    }

    private static byte[] tripleCrypt(byte[] blk, int[][][] sched) {
        byte[] o = crypt(blk, sched[0]);
        o = crypt(o, sched[1]);
        return crypt(o, sched[2]);
    }

    private static final int[][][] SCHEDULE = tripleDesKeySetup(
            "!@#)(*$%123ZXC!@!@#)(NHL".getBytes(java.nio.charset.StandardCharsets.US_ASCII), DECRYPT);

    /** hex 密文 → 明文 QRC/XML；非 hex 原样返回（contentts 是明文）。 */
    static String decrypt(String hex) {
        if (hex==null) return null;
        String s = hex.trim();
        if (s.isEmpty()) return null;
        if ((s.length()&1)!=0 || !s.matches("[0-9a-fA-F]+")) return s;
        byte[] enc = hexToBytes(s);
        if (enc==null || enc.length==0 || (enc.length%8)!=0) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream(enc.length);
        for (int i=0;i<enc.length;i+=8) {
            byte[] blk = new byte[8];
            System.arraycopy(enc, i, blk, 0, 8);
            byte[] dec = tripleCrypt(blk, SCHEDULE);
            out.write(dec, 0, 8);
        }
        return inflateUtf8(out.toByteArray());
    }

    private static byte[] hexToBytes(String s) {
        int n = s.length()/2;
        byte[] out = new byte[n];
        for (int i=0;i<n;i++) {
            int h = Character.digit(s.charAt(i*2),16), l = Character.digit(s.charAt(i*2+1),16);
            if (h<0||l<0) return null;
            out[i]=(byte)((h<<4)|l);
        }
        return out;
    }

    /** zlib 解压（兼容 raw deflate），UTF-8 解码，去 BOM。 */
    private static String inflateUtf8(byte[] data) {
        for (boolean nowrap : new boolean[]{false, true}) {
            try {
                Inflater inf = new Inflater(nowrap);
                inf.setInput(data);
                ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length*4);
                byte[] buf = new byte[4096];
                while (!inf.finished()) {
                    int k = inf.inflate(buf);
                    if (k<=0) { if (inf.needsInput()||inf.finished()) break; else break; }
                    bos.write(buf,0,k);
                }
                inf.end();
                byte[] raw = bos.toByteArray();
                if (raw.length>0 && (raw[0]&0xFF)==0xEF && raw.length>=3
                        && (raw[1]&0xFF)==0xBB && (raw[2]&0xFF)==0xBF) {
                    return new String(raw,3,raw.length-3,"UTF-8");
                }
                return new String(raw,"UTF-8");
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
