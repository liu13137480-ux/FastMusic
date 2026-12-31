package com.fastmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 极速音乐设置项。键名集中在此，避免多处硬编码。 */
final class Prefs {
    private static final String FILE = "fastmusic";

    // 主题
    static final int THEME_LIGHT = 0;
    static final int THEME_DARK = 1;

    // 歌词
    static final int LYRIC_LOCAL = 0;
    static final int LYRIC_SOURCE = 1;
    static final int LYRIC_ONLINE = 2;

    private final SharedPreferences sp;

    Prefs(Context ctx) {
        sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        // 第十七轮：准备歌词默认色由旧版默认蓝(#007AFF)改为纯黑，仅迁移一次，之后用户仍可自由选蓝
        if (!sp.getBoolean("lyricNextBlackMigrated", false)) {
            int oldNext = sp.getInt("lyricColorNext", 0xFF000000) | 0xFF000000;
            if (oldNext == 0xFF007AFF) {
                sp.edit().putInt("lyricColorNext", 0xFF000000).apply();
            }
            sp.edit().putBoolean("lyricNextBlackMigrated", true).apply();
        }
        // 第二十八轮：彻底移除旧版内置音源缓存，只保留用户手动添加的自定义音源
        if (!sp.getBoolean("builtinSourceCleanV4", false)) {
            sp.edit().remove("lxSourcesJson")
                    .remove("enabledLxSources")
                    .remove("hebSourceMigrated")
                    .putBoolean("builtinSourceCleanV4", true).apply();
        }
        // 第五十六轮：在线匹配超时默认从 3s 放宽到 5s；老版本存下的旧默认 3s 一次性迁到 5s（手动改过的其它值保留）
        if (!sp.getBoolean("timeoutDefault5Migrated", false)) {
            if (sp.contains("sourceTimeoutSec") && sp.getInt("sourceTimeoutSec", 5) == 3) {
                sp.edit().putInt("sourceTimeoutSec", 5).apply();
            }
            sp.edit().putBoolean("timeoutDefault5Migrated", true).apply();
        }
    }

    /** 首次打开必须同意的用户协议与免责声明（仅本机保存）。 */
    boolean agreedTerms() {
        return sp.getBoolean("agreedTermsV4", false);
    }

    void setAgreedTerms(boolean v) {
        sp.edit().putBoolean("agreedTermsV4", v).apply();
    }

    int theme() {
        return sp.getInt("theme", THEME_LIGHT);
    }

    void setTheme(int v) {
        sp.edit().putInt("theme", v).apply();
    }

    boolean dark() {
        return theme() == THEME_DARK;
    }

    // 色卡主题色
    int themeColor() {
        return sp.getInt("themeColor", Theme.DEFAULT_COLOR);
    }

    void setThemeColor(int argb) {
        sp.edit().putInt("themeColor", argb).apply();
    }

    // 第三十三轮：主题玻璃效果（0~100%，默认 0 即当前效果）
    /** 透明：越高玻璃面板越透明。 */
    int glassTransparency() {
        return Math.max(0, Math.min(100, sp.getInt("glassTransparency", 0)));
    }

    void setGlassTransparency(int v) {
        sp.edit().putInt("glassTransparency", Math.max(0, Math.min(100, v))).apply();
    }

    /** 磨砂：越高磨砂颗粒与雾面感越强。 */
    int glassFrost() {
        return Math.max(0, Math.min(100, sp.getInt("glassFrost", 0)));
    }

    void setGlassFrost(int v) {
        sp.edit().putInt("glassFrost", Math.max(0, Math.min(100, v))).apply();
    }

    /** 液态玻璃：越高流光光带与镜面高光越强。 */
    int glassLiquid() {
        return Math.max(0, Math.min(100, sp.getInt("glassLiquid", 0)));
    }

    void setGlassLiquid(int v) {
        sp.edit().putInt("glassLiquid", Math.max(0, Math.min(100, v))).apply();
    }

    // 主界面显示方式：0 列表 / 1 方格
    int viewMode() {
        return sp.getInt("viewMode", 0);
    }

    void setViewMode(int v) {
        sp.edit().putInt("viewMode", v).apply();
    }

    // 歌单 / 榜单详情排序：0 默认顺序 / 1 歌曲名 A-Z / 2 歌手名 A-Z / 3 播放量高→低 / 4 播放量低→高
    int plSortMode() {
        int v = sp.getInt("plSortMode", 0);
        return Math.max(0, Math.min(4, v));
    }

    void setPlSortMode(int v) {
        sp.edit().putInt("plSortMode", Math.max(0, Math.min(4, v))).apply();
    }

    // 主界面排序：默认保持第六十八轮的歌曲名 A-Z；0 默认顺序 / 1 歌曲名 A-Z / 2 歌手名 A-Z / 3 播放量高→低 / 4 播放量低→高
    int homeSortMode() {
        int v = sp.getInt("homeSortMode", 1);
        return Math.max(0, Math.min(4, v));
    }

    void setHomeSortMode(int v) {
        sp.edit().putInt("homeSortMode", Math.max(0, Math.min(4, v))).apply();
    }

    // 本地歌曲列表排序：0 默认顺序（曲库原顺序）/ 1 歌曲名 A-Z / 2 歌手名 A-Z / 3 播放量高→低 / 4 播放量低→高
    int localSortMode() {
        int v = sp.getInt("localSortMode", 0);
        return Math.max(0, Math.min(4, v));
    }

    void setLocalSortMode(int v) {
        sp.edit().putInt("localSortMode", Math.max(0, Math.min(4, v))).apply();
    }

    // ---- 歌词 ----
    int lyricSourceOrder() {
        return sp.getInt("lyricSourceOrder", LYRIC_ONLINE);
    }

    void setLyricSourceOrder(int v) {
        sp.edit().putInt("lyricSourceOrder", v).apply();
    }

    int lyricEffect() {
        int v = sp.getInt("lyricEffect", 0);
        // 第十七轮删除「3D飞行」：旧索引 8 / 13 一律回退到默认动效
        return Math.max(0, Math.min(LyricFx.COUNT - 1, v));
    }

    void setLyricEffect(int v) {
        sp.edit().putInt("lyricEffect", Math.max(0, Math.min(LyricFx.COUNT - 1, v))).apply();
    }

    /** 当前歌词颜色（已唱 / 当前句），默认蓝色；不受主题控制。 */
    int lyricCurrentColor() {
        return sp.getInt("lyricColorCurrent", 0xFF007AFF) | 0xFF000000;
    }

    void setLyricCurrentColor(int argb) {
        sp.edit().putInt("lyricColorCurrent", argb | 0xFF000000).apply();
    }

    /** 准备歌词颜色（未唱 / 待唱句），默认纯黑；不受主题控制。 */
    int lyricNextColor() {
        return sp.getInt("lyricColorNext", 0xFF000000) | 0xFF000000;
    }

    void setLyricNextColor(int argb) {
        sp.edit().putInt("lyricColorNext", argb | 0xFF000000).apply();
    }

    boolean karaoke() {
        return sp.getBoolean("karaoke", true);
    }

    void setKaraoke(boolean v) {
        sp.edit().putBoolean("karaoke", v).apply();
    }

    int lyricFontSize() {
        return sp.getInt("lyricFontSize", 19);
    }

    void setLyricFontSize(int v) {
        sp.edit().putInt("lyricFontSize", v).apply();
    }

    /** 歌词显示行数：0 表示未自定义（横屏默认 12 行 / 竖屏默认 7 行）；自定义范围 1~20。 */
    int lyricLines() {
        return sp.getInt("lyricLines", 0);
    }

    int lyricLinesFor(boolean landscape) {
        int v = lyricLines();
        if (v <= 0) return landscape ? 12 : 7;
        return Math.max(1, Math.min(20, v));
    }

    void setLyricLines(int v) {
        sp.edit().putInt("lyricLines", Math.max(1, Math.min(20, v))).apply();
    }

    /** 歌词行高（每行额外行间距）：1dp ~ 20dp，默认 12dp。 */
    int lyricLineHeightDp() {
        return Math.max(1, Math.min(20, sp.getInt("lyricLineHeightDp", 12)));
    }

    void setLyricLineHeightDp(int v) {
        sp.edit().putInt("lyricLineHeightDp", Math.max(1, Math.min(20, v))).apply();
    }

    // 流光动效
    boolean flowAnim() {
        return sp.getBoolean("flowAnim", true);
    }

    void setFlowAnim(boolean v) {
        sp.edit().putBoolean("flowAnim", v).apply();
    }

    // 状态栏显示：默认隐藏（更沉浸），可在设置里打开
    boolean statusBarVisible() {
        return sp.getBoolean("statusBarVisible", false);
    }

    void setStatusBarVisible(boolean v) {
        sp.edit().putBoolean("statusBarVisible", v).apply();
    }

    // ---- 旧版内置音源（已停用，仅保留旧偏好键清理） ----
    String lxSourcesJson() {
        return sp.getString("lxSourcesJson", "");
    }

    void setLxSourcesJson(String json) {
        sp.edit().putString("lxSourcesJson", json == null ? "" : json).apply();
    }

    String enabledLxSources() {
        // 第十三轮：拉取的音源默认全选；旧版本默认只选一个，这里做一次性迁移。
        if (!sp.getBoolean("lxAllDefaultV2", false)) {
            sp.edit().putBoolean("lxAllDefaultV2", true).putString("enabledLxSources", "__all__").apply();
            return "__all__";
        }
        return sp.getString("enabledLxSources", "__all__");
    }

    void setEnabledLxSources(String csv) {
        sp.edit().putString("enabledLxSources", csv == null ? "" : csv).apply();
    }

    // ---- 音源 ----
    /** 第二十轮新增 MusicFree 插件站「六源合一」音源的一次性迁移标记。 */
    boolean hebSourceMigrated() {
        return sp.getBoolean("hebSourceMigrated", false);
    }

    void setHebSourceMigrated(boolean v) {
        sp.edit().putBoolean("hebSourceMigrated", v).apply();
    }

    /** 在线歌曲音源匹配超时（秒），范围 1~10，默认 5 秒（第五十六轮由 3 秒放宽）；超过即跳过当前歌曲。 */
    int sourceTimeoutSec() {
        int v = sp.getInt("sourceTimeoutSec", 5);
        return Math.max(1, Math.min(10, v));
    }

    void setSourceTimeoutSec(int v) {
        sp.edit().putInt("sourceTimeoutSec", Math.max(1, Math.min(10, v))).apply();
    }

    /** 第六十五轮：当前列表「同时解析数量」——自动匹配时一次从当前歌曲周围顺带解析多少首歌，范围 1~10，默认 3。 */
    int matchParseCount() {
        int v = sp.getInt("matchParseCount", 3);
        return Math.max(1, Math.min(10, v));
    }

    void setMatchParseCount(int v) {
        sp.edit().putInt("matchParseCount", Math.max(1, Math.min(10, v))).apply();
    }

    /** 主界面当前展示的歌单 id（主界面 = 所选歌单的歌曲列表，不是歌单方格）。 */
    long mainPlaylistId() {
        return sp.getLong("mainPlaylistId", -1L);
    }

    void setMainPlaylistId(long id) {
        sp.edit().putLong("mainPlaylistId", id).apply();
    }

    /** 软件启动默认页：主界面 / 歌单 / 榜单 / 本地 / 播放页面；默认主界面。 */
    String startPage() {
        String v = sp.getString("startPage", "home");
        if ("home".equals(v) || "playlist".equals(v) || "chart".equals(v)
                || "local".equals(v) || "player".equals(v)) return v;
        return "home";
    }

    void setStartPage(String v) {
        if ("home".equals(v) || "playlist".equals(v) || "chart".equals(v)
                || "local".equals(v) || "player".equals(v)) {
            sp.edit().putString("startPage", v).apply();
        }
    }

    /** 在线播放缓存空间上限（GB），范围 1~100，默认 5GB。 */
    int onlineCacheGb() {
        int v = sp.getInt("onlineCacheGb", 5);
        return Math.max(1, Math.min(100, v));
    }

    void setOnlineCacheGb(int v) {
        sp.edit().putInt("onlineCacheGb", Math.max(1, Math.min(100, v))).apply();
    }

    String enabledSources() {
        return sp.getString("enabledSources", "");
    }

    void setEnabledSources(String csv) {
        sp.edit().putString("enabledSources", csv == null ? "" : csv).apply();
    }

    // ---- 第一轮：音源协议（0=LX Music 脚本，1=MusicFree 插件，-1=尚未选择，首次启动时弹窗选择） ----
    static final int PROTOCOL_UNSET = -1;
    static final int PROTOCOL_LX = 0;
    static final int PROTOCOL_MF = 1;

    int sourceProtocol() {
        int v = sp.getInt("sourceProtocol", PROTOCOL_UNSET);
        if (v != PROTOCOL_LX && v != PROTOCOL_MF) return PROTOCOL_UNSET;
        return v;
    }

    void setSourceProtocol(int v) {
        sp.edit().putInt("sourceProtocol", v == PROTOCOL_MF ? PROTOCOL_MF : PROTOCOL_LX).apply();
    }

    String mfSourcesJson() {
        return sp.getString("mfSourcesJson", "[]");
    }

    void setMfSourcesJson(String json) {
        sp.edit().putString("mfSourcesJson", json == null ? "[]" : json).apply();
    }

    String customSources() {
        return sp.getString("customSources", "[]");
    }

    void setCustomSources(String json) {
        sp.edit().putString("customSources", json == null ? "[]" : json).apply();
    }

    // ---- 在线能力 ----
    boolean onlineSearch() {
        return sp.getBoolean("onlineSearch", true);
    }

    void setOnlineSearch(boolean v) {
        sp.edit().putBoolean("onlineSearch", v).apply();
    }

    boolean onlineLyrics() {
        return sp.getBoolean("onlineLyrics", true);
    }

    void setOnlineLyrics(boolean v) {
        sp.edit().putBoolean("onlineLyrics", v).apply();
    }

    boolean lyricRainbow() {
        return sp.getBoolean("lyricRainbow", false);
    }

    void setLyricRainbow(boolean v) {
        sp.edit().putBoolean("lyricRainbow", v).apply();
    }

    // ---- 播放体验 ----
    boolean autoPlayOnStart() {
        return sp.getBoolean("autoPlayOnStart", false);
    }

    void setAutoPlayOnStart(boolean v) {
        sp.edit().putBoolean("autoPlayOnStart", v).apply();
    }

    boolean rememberProgress() {
        return sp.getBoolean("rememberProgress", true);
    }

    void setRememberProgress(boolean v) {
        sp.edit().putBoolean("rememberProgress", v).apply();
    }

    boolean t2s() {
        return sp.getBoolean("t2s", false);
    }

    void setT2s(boolean v) {
        sp.edit().putBoolean("t2s", v).apply();
    }

    boolean lyricTranslation() {
        return sp.getBoolean("lyricTranslation", false);
    }

    void setLyricTranslation(boolean v) {
        sp.edit().putBoolean("lyricTranslation", v).apply();
    }

    /** 优先播放音质：0 自动 / 1 128K / 2 320K / 3 FLAC / 4 FLAC 24bit。 */
    int audioQuality() {
        return Math.max(0, Math.min(4, sp.getInt("audioQuality", 0)));
    }

    void setAudioQuality(int v) {
        sp.edit().putInt("audioQuality", Math.max(0, Math.min(4, v))).apply();
    }

    String lastPlayKey() {
        return sp.getString("lastPlayKey", "");
    }

    long lastPlayPos() {
        return sp.getLong("lastPlayPos", 0L);
    }

    void setLastPlay(String key, long pos) {
        sp.edit().putString("lastPlayKey", key == null ? "" : key).putLong("lastPlayPos", Math.max(0L, pos)).apply();
    }

    // ---- 通知/系统 ----
    boolean bootStart() {
        return sp.getBoolean("bootStart", false);
    }

    void setBootStart(boolean v) {
        sp.edit().putBoolean("bootStart", v).apply();
    }

    /** 第十八轮：移除开关，始终允许所有车机桌面读取歌词与播放信息。 */
    boolean visualize() {
        return true;
    }

    void setVisualize(boolean v) {
        sp.edit().putBoolean("visualize", true).apply();
    }

    int remoteMode() {
        return sp.getInt("remoteMode", 0);
    }

    void setRemoteMode(int v) {
        sp.edit().putInt("remoteMode", v).apply();
    }

    // ---- 下载 ----
    int downloadFormat() {
        return sp.getInt("downloadFormat", 0);
    }

    void setDownloadFormat(int v) {
        sp.edit().putInt("downloadFormat", v).apply();
    }

    /** 下载目录（相对存储根目录，默认 Download/极速音乐，即 0/Download/极速音乐）。 */
    String downloadDir() {
        String v = sp.getString("downloadDir", "Download/极速音乐");
        if (v == null) v = "Download/极速音乐";
        v = v.trim().replace('\\', '/');
        while (v.startsWith("/")) v = v.substring(1);
        while (v.endsWith("/") && v.length() > 1) v = v.substring(0, v.length() - 1);
        // 旧版本默认目录迁移到新默认目录
        if (v.isEmpty() || "Music/FastMusic".equalsIgnoreCase(v)) v = "Download/极速音乐";
        return v;
    }

    void setDownloadDir(String v) {
        sp.edit().putString("downloadDir", v == null ? "" : v.trim()).apply();
    }

    int nameStyle() {
        return sp.getInt("nameStyle", 0);
    }

    void setNameStyle(int v) {
        sp.edit().putInt("nameStyle", v).apply();
    }

    int nameSep() {
        return sp.getInt("nameSep", 0);
    }

    void setNameSep(int v) {
        sp.edit().putInt("nameSep", v).apply();
    }

    // ---- 扫描 ----
    String scanFolders() {
        return sp.getString("scanFolders", "");
    }

    void setScanFolders(String v) {
        sp.edit().putString("scanFolders", v == null ? "" : v).apply();
    }

    /** 第六十四轮：手动添加的文件夹（绝对路径，每行一个）；支持隐藏目录、U 盘、移动硬盘目录，扫描时不受「扫描目录」关键词与隐藏目录规则限制。 */
    String manualFolders() {
        return sp.getString("manualFolders", "");
    }

    void setManualFolders(String v) {
        sp.edit().putString("manualFolders", v == null ? "" : v).apply();
    }

    /** 读取手动添加的文件夹列表（去空行、去重、保持顺序）。 */
    java.util.List<String> manualFolderList() {
        java.util.List<String> list = new java.util.ArrayList<>();
        String raw = manualFolders();
        if (raw == null || raw.isEmpty()) return list;
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (String line : raw.split("\\r?\\n")) {
            String p = line == null ? "" : line.trim();
            if (p.isEmpty()) continue;
            while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
            if (seen.add(p.toLowerCase(java.util.Locale.ROOT))) list.add(p);
        }
        return list;
    }

    /** 追加一个手动文件夹；已存在返回 false。 */
    boolean addManualFolder(String path) {
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) return false;
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        java.util.List<String> list = manualFolderList();
        for (String e : list) if (e.equalsIgnoreCase(p)) return false;
        list.add(p);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(list.get(i));
        }
        setManualFolders(sb.toString());
        return true;
    }

    boolean removeManualFolder(String path) {
        if (path == null) return false;
        java.util.List<String> list = manualFolderList();
        boolean removed = false;
        StringBuilder sb = new StringBuilder();
        for (String e : list) {
            if (e.equalsIgnoreCase(path.trim())) {
                removed = true;
                continue;
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(e);
        }
        if (removed) setManualFolders(sb.toString());
        return removed;
    }

    // ---- 歌单 ----
    String currentList() {
        return sp.getString("currentList", "local");
    }

    void setCurrentList(String v) {
        sp.edit().putString("currentList", v).apply();
    }

    // ---- 播放模式 ----
    int playMode() {
        return sp.getInt("playMode", 0);
    }

    void setPlayMode(int v) {
        sp.edit().putInt("playMode", v).apply();
    }

    // ---- 权限引导 ----
    boolean permAsked() {
        return sp.getBoolean("permAsked", false);
    }

    void setPermAsked(boolean v) {
        sp.edit().putBoolean("permAsked", v).apply();
    }

    // ---- 音效（第四十六轮：恢复旧版音频效果，41 轮前被整体删除） ----
    boolean floatDecode() {
        return sp.getBoolean("floatDecode", false);
    }

    void setFloatDecode(boolean v) {
        sp.edit().putBoolean("floatDecode", v).apply();
    }

    boolean fxCompOn() {
        return sp.getBoolean("fxCompOn", false);
    }

    void setFxCompOn(boolean v) {
        sp.edit().putBoolean("fxCompOn", v).apply();
    }

    int fxCompRatioTenths() {
        return Math.max(10, Math.min(100, sp.getInt("fxCompRatio", 40)));
    }

    void setFxCompRatioTenths(int v) {
        sp.edit().putInt("fxCompRatio", Math.max(10, Math.min(100, v))).apply();
    }

    int fxCompThreshold() {
        return Math.max(-30, Math.min(0, sp.getInt("fxCompThreshold", -18)));
    }

    void setFxCompThreshold(int v) {
        sp.edit().putInt("fxCompThreshold", Math.max(-30, Math.min(0, v))).apply();
    }

    String fxCustomGains() {
        return sp.getString("fxCustomGains", "");
    }

    void setFxCustomGains(String v) {
        sp.edit().putString("fxCustomGains", v == null ? "" : v).apply();
    }

    boolean fxEnabled() {
        return fxPreset() != 0 || fxPreampTenths() != 0 || fxMaxOn() || fxReverbV3On() || fxCompOn();
    }

    int fxMaxLevel() {
        return Math.max(0, Math.min(100, sp.getInt("fxMaxLevel", 68)));
    }

    void setFxMaxLevel(int v) {
        sp.edit().putInt("fxMaxLevel", Math.max(0, Math.min(100, v))).apply();
    }

    boolean fxMaxOn() {
        return sp.getBoolean("fxMaxOn", false);
    }

    void setFxMaxOn(boolean v) {
        sp.edit().putBoolean("fxMaxOn", v).apply();
    }

    int fxPreampTenths() {
        return Math.max(-60, Math.min(60, sp.getInt("fxPreampTenths", 0)));
    }

    void setFxPreampTenths(int v) {
        sp.edit().putInt("fxPreampTenths", Math.max(-60, Math.min(60, v))).apply();
    }

    int fxPreset() {
        return Math.max(0, Math.min(AudioFx.count() - 1, sp.getInt("fxPresetV2", 0)));
    }

    void setFxPreset(int v) {
        sp.edit().putInt("fxPresetV2", Math.max(0, Math.min(AudioFx.count() - 1, v))).apply();
    }

    int fxReverbV3Level() {
        return Math.max(0, Math.min(100, sp.getInt("fxReverbV3Level", 45)));
    }

    void setFxReverbV3Level(int v) {
        sp.edit().putInt("fxReverbV3Level", Math.max(0, Math.min(100, v))).apply();
    }

    boolean fxReverbV3On() {
        return sp.getBoolean("fxReverbV3On", false);
    }

    void setFxReverbV3On(boolean v) {
        sp.edit().putBoolean("fxReverbV3On", v).apply();
    }
}
