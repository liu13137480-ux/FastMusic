package com.fastmusic.app;

/** 歌曲模型：本地曲目（MediaStore / 文件直扫）或在线曲目（在线搜索结果）。 */
final class Song {
    long id;
    String title;
    String artist;
    String album;
    String uri;
    String path;
    String mime;
    long durationMs;
    long size;
    /** 码率（kbps）：本地按文件大小/时长估算或读取，在线默认 128。 */
    int bitrate;

    // ---- 在线曲目 ----
    boolean online;
    String coverUrl;
    String source;
    /** 本次播放由音源匹配得到的临时直链（不持久化，避免过期地址写回歌单）。 */
    String resolvedUri;
    long resolvedAt;
    /** 第五十四轮：本次直链实际匹配到的音质档位（128k / 320k / flac / flac24bit），未知为 null。 */
    String resolvedQuality;
    /** 平台单曲播放量 / 热度值（如网易云 popularity、酷我 score100、咪咕 playNumDesc）；平台未提供时为 0。 */
    long playCount;
    /** 在线曲目：来源平台（tx/kg/kw/wy/mg 等）与平台原始 id，供 MusicFree 协议优先匹配同平台音源。 */
    String onlinePlatform;
    String onlineKeyId;
    /** MusicFree 协议：来源插件 key、插件平台（qq/kugou/...）与插件返回的原始 musicItem JSON（不写入歌单）。 */
    String mfPluginKey;
    String mfPlatform;
    String mfItemJson;

    /** 在线音源预匹配状态：0 未知 / 1 匹配中 / 2 已匹配 / 3 无可用音源（失败置灰不可点）。 */
    public static final int MATCH_UNKNOWN = 0;
    public static final int MATCHING = 1;
    public static final int MATCH_READY = 2;
    public static final int MATCH_FAILED = 3;
    volatile int matchState = MATCH_UNKNOWN;

    /** 是否需要在后台预匹配音源。 */
    boolean needsMatch() {
        return online;
    }

    /** 本地文件直扫的 id 区间：-1 .. -999,999,999。 */
    static long fileId(String path) {
        long h = path == null ? 0 : (path.hashCode() & 0x7FFFFFFF);
        long v = h % 999999999L + 1L;
        return -v;
    }

    /** 在线曲目 id 区间：从 -2,000,000,000 起（与本地/文件直扫区间不冲突）。 */
    static long onlineId(long remoteId) {
        long v = Math.abs(remoteId) % 2000000000L;
        return -(v + 2000000000L) - 1L;
    }

    String titleText() {
        String t = title == null || title.trim().isEmpty() ? "未知歌曲" : title;
        return Zh.convert(t);
    }

    String artistText() {
        if (artist == null) return "未知歌手";
        String a = artist.trim();
        if (a.isEmpty() || "<unknown>".equalsIgnoreCase(a)) return "未知歌手";
        return Zh.convert(a);
    }

    String albumText() {
        if (album == null) return "未知专辑";
        String a = album.trim();
        if (a.isEmpty() || "<unknown>".equalsIgnoreCase(a)) return "未知专辑";
        return Zh.convert(a);
    }

    /** 列表右侧的格式角标：按扩展名/MIME 取；在线曲目固定「在线」。 */
    String format() {
        if (online) return "在线";
        String p = path == null ? "" : path.toLowerCase();
        if (p.endsWith(".flac")) return "FLAC";
        if (p.endsWith(".wav")) return "WAV";
        if (p.endsWith(".ogg") || p.endsWith(".opus")) return "OGG";
        if (p.endsWith(".m4a") || p.endsWith(".aac")) return "AAC";
        if (p.endsWith(".mp3")) return "MP3";
        String m = mime == null ? "" : mime.toLowerCase();
        if (m.contains("flac")) return "FLAC";
        if (m.contains("wav")) return "WAV";
        if (m.contains("ogg") || m.contains("opus")) return "OGG";
        if (m.contains("mp4") || m.contains("aac")) return "AAC";
        return "MP3";
    }

    boolean lossless() {
        String f = format();
        return "FLAC".equals(f) || "WAV".equals(f);
    }

    /** 码率（kbps）：优先使用已读取值；本地按 大小*8/时长 估算并对齐到常见档位；在线默认 128k。 */
    int bitrateKbps() {
        if (bitrate > 0) return bitrate;
        if (!online && size > 0 && durationMs > 1000) {
            int raw = (int) Math.round(size * 8.0 / durationMs);
            int[] common = new int[]{64, 96, 128, 160, 192, 224, 256, 320};
            int best = raw;
            int bestDiff = Integer.MAX_VALUE;
            for (int c : common) {
                int diff = Math.abs(raw - c);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = c;
                }
            }
            // 接近常见档位（±18% 内）就显示常见值，否则保留实测值
            if (raw > 0 && bestDiff <= Math.max(12, raw * 18 / 100)) return best;
            return Math.max(1, raw);
        }
        if (online) return 128;
        return 0;
    }

    /** 列表里显示的码率文字，如 128k / 320k；在线曲目按实际匹配到的音质显示，未知时返回空串。 */
    String bitrateText() {
        if (online) {
            String q = resolvedQuality == null ? "" : resolvedQuality.trim().toLowerCase();
            if (q.equals("flac24bit") || q.equals("flac_24bit") || q.equals("hires")) return "FLAC 24bit";
            if (q.equals("flac") || q.equals("lossless")) return "FLAC";
            if (q.equals("320k") || q.equals("320")) return "320k";
            if (q.equals("192k") || q.equals("192")) return "192k";
            if (q.equals("128k") || q.equals("128")) return "128k";
            return "";
        }
        int kb = bitrateKbps();
        return kb > 0 ? kb + "k" : "";
    }
}