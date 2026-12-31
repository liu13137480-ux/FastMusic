package com.fastmusic.app;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 网易云音乐车机版（com.netease.cloudmusic.iot）播放缓存导出：
 * 车机版没有下载按钮，播放过的歌缓存在 cache/player_music_cache2/&lt;x&gt;/*.nmsf，
 * 缓存文件本身就是明文音频（mp3 / flac / m4a 等），按文件头识别格式后原样复制即可；
 * 歌名 / 歌手 / 专辑从车机版数据库查（NeteaseMeta），封面和歌词由上层联网搜索后嵌入。
 */
final class NeteaseCarDecrypt {
    private NeteaseCarDecrypt() {
    }

    /**
     * 导出一首车机版缓存：src 为已复制到应用缓存的 .nmsf 文件，dst 为输出音频，origName 为原缓存文件名。
     */
    static MusicDecrypt.Result decrypt(Context app, File src, File dst, String origName) throws MusicDecrypt.Fail {
        byte[] head = new byte[16];
        int got = 0;
        InputStream in = null;
        try {
            in = new BufferedInputStream(new FileInputStream(src), 1 << 16);
            while (got < head.length) {
                int n = in.read(head, got, head.length - got);
                if (n <= 0) break;
                got += n;
            }
        } catch (Throwable e) {
            throw new MusicDecrypt.Fail("无法读取缓存文件");
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
        final String ext = sniffExt(head, got);
        if (ext == null) throw new MusicDecrypt.Fail("无法识别的网易云缓存格式");

        InputStream fin = null;
        OutputStream out = null;
        try {
            fin = new BufferedInputStream(new FileInputStream(src), 1 << 16);
            out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = fin.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } catch (Throwable e) {
            throw new MusicDecrypt.Fail("导出缓存失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        } finally {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
            try {
                if (fin != null) fin.close();
            } catch (Throwable ignored) {
            }
        }
        MusicDecrypt.Result r = new MusicDecrypt.Result();
        r.platform = MusicDecrypt.PLAT_NETEASE;
        r.ext = ext;
        try {
            String[] meta = NeteaseMeta.lookup(app, "netease_car", origName);
            if (meta != null) {
                r.title = meta[0];
                r.artist = meta.length > 1 ? meta[1] : null;
                r.album = meta.length > 2 ? meta[2] : null;
            }
        } catch (Throwable ignored) {
        }
        return r;
    }

    /** 按文件头识别缓存音频的容器格式：flac / mp3 / m4a / ogg / wav；识别不了返回 null。 */
    static String sniffExt(byte[] h, int n) {
        if (n >= 4 && h[0] == 'f' && h[1] == 'L' && h[2] == 'a' && h[3] == 'C') return "flac";
        if (n >= 3 && h[0] == 'I' && h[1] == 'D' && h[2] == '3') return "mp3";
        if (n >= 2 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xE0) == 0xE0) return "mp3";
        if (n >= 8 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') return "m4a";
        if (n >= 4 && h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') return "ogg";
        if (n >= 4 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F') return "wav";
        return null;
    }
}