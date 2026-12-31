package com.fastmusic.app;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 本地音乐解密面板（第三十九轮重做流程）：
 * 点本地页「解密」→ ① 选择解密哪家的（酷我音乐 / QQ音乐 / 酷狗音乐 / 网易云音乐）
 * → ② 选择要解密的文件夹（自绘文件夹浏览器，开启 Root 后可直接进入 /sdcard/Android/data/cn.kuwo.kwmusiccar/files/Song 等目录）
 * → ③ 扫描并勾选确认 → 后台解密 → 写入「下载/极速音乐/&lt;平台文件夹&gt;/」→ 刷新本地曲库。
 */
final class DecryptPanel {
    private static final int MAX_DEPTH = 6;
    private static final int MAX_FILES = 4000;
    private static final int MAX_SHOW = 500;
    private static final int MAX_DB_CANDIDATES = 5000;

    private static final String DEC_DONE_SP = "fastmusic_dec_done";
    private static final String DEC_DONE_KEY = "done";

    private static final class Item {
        File file;
        String platform;
        /** 版本标识（kuwo_phone / kugou_car …）。 */
        String variant;
        /** 该版本对应的中文名（酷我音乐手机版 / 酷狗音乐车机版 …），用于弹窗标题和输出文件夹。 */
        String outLabel;
        long size;
        boolean checked = true;
        /** 之前已经解密过（已记录，或输出目录里已有同名成品）。 */
        boolean decrypted = false;
        /** 第五十七轮：未加密的普通音频（mp3/flac/m4a…），不解密，直接复制到对应版本文件夹。 */
        boolean plain = false;
        /** 确认列表里显示的名字（网易云车机版缓存文件显示数据库里的「歌名 - 歌手」；为空则显示原文件名）。 */
        String displayName;
    }

    /** 8 个版本各自的名字（弹窗标题、输出文件夹都用它）。 */
    private static String variantLabel(String variant) {
        if ("kuwo_phone".equals(variant)) return "酷我音乐手机版";
        if ("kuwo_car".equals(variant)) return "酷我音乐车机版";
        if ("kugou_phone".equals(variant)) return "酷狗音乐手机版";
        if ("kugou_car".equals(variant)) return "酷狗音乐车机版";
        if ("soda_phone".equals(variant)) return "汽水音乐手机版";
        if ("soda_car".equals(variant)) return "汽水音乐车机版";
        if ("qq_car".equals(variant)) return "QQ音乐车机版";
        if ("qq_phone".equals(variant)) return "QQ音乐手机版";
        if ("netease_car".equals(variant)) return "网易云音乐车机版";
        if ("netease_phone".equals(variant)) return "网易云音乐手机版";
        return variant == null ? "" : variant;
    }

    private static final class DirEntry {
        String name;
        boolean dir;
    }

    private DecryptPanel() {
    }

    // ==================== ① 选择平台 ====================

    static void open(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host, final Runnable onLibraryChanged) {
        // 后台静默检测一次 Root（已授权则秒返回；未授权不弹窗打扰）
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!RootUtil.cachedRoot()) RootUtil.check();
            }
        }, "fm-root-probe").start();
        choosePlatform(act, prefs, th, host, onLibraryChanged);
    }

    private static void choosePlatform(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host,
                                       final Runnable onLibraryChanged) {
        // 第四十七轮：8 项（4 平台 × 车机版 / 手机版），每项带 variant 用于定位各自的真实下载目录
        final String[][] entries = {
                {MusicDecrypt.PLAT_KUWO, "酷我音乐手机版", "支持 .kwm / .mflac / .mgg", "1", "kuwo_phone"},
                {MusicDecrypt.PLAT_KUWO, "酷我音乐车机版", "支持 .kwm / .mflac / .mgg", "1", "kuwo_car"},
                {MusicDecrypt.PLAT_KUGOU, "酷狗音乐手机版", "支持 .kgm / .kgma / .vpr / .kgg", "1", "kugou_phone"},
                {MusicDecrypt.PLAT_KUGOU, "酷狗音乐车机版", "支持 .kgstd / .kgm / .kgg", "1", "kugou_car"},
                {MusicDecrypt.PLAT_SODA, "汽水音乐手机版", "支持 .m4a", "1", "soda_phone"},
                {MusicDecrypt.PLAT_SODA, "汽水音乐车机版", "支持 .mdl", "1", "soda_car"},
                {MusicDecrypt.PLAT_QQ, "QQ音乐手机版", "支持 .mgg / .mflac", "1", "qq_phone"},
                {MusicDecrypt.PLAT_QQ, "QQ音乐车机版", "支持 .mgg / .mflac", "1", "qq_car"},
                {MusicDecrypt.PLAT_NETEASE, "网易云音乐手机版", "支持 .ncm", "1", "netease_phone"},
                {MusicDecrypt.PLAT_NETEASE, "网易云音乐车机版", "支持 .nmsf", "1", "netease_car"}
        };
        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        final AppDialog[] holder = new AppDialog[1];
        for (int i = 0; i < entries.length; i++) {
            final String plat = entries[i][0];
            final String variant = entries[i][4];
            final boolean enabled = "1".equals(entries[i][3]);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(U.dpi(act, 14), U.dpi(act, 9), U.dpi(act, 14), U.dpi(act, 9));
            row.setBackground(U.roundBg(th.cardPressed, U.dp(act, 12)));
            TextView name = new TextView(act);
            name.setText(entries[i][1]);
            name.setTextColor(enabled ? th.text : (th.sub & 0x00FFFFFF) | 0x80000000);
            name.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 15f));
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView dsc = new TextView(act);
            dsc.setText(entries[i][2]);
            dsc.setTextColor((th.sub & 0x00FFFFFF) | (enabled ? 0xFF000000 : 0x80000000));
            dsc.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 11.5f));
            dsc.setSingleLine(true);
            dsc.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = U.dpi(act, 10);
            row.addView(dsc, dlp);
            if (enabled) {
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder[0] != null) holder[0].dismiss();
                        openFolder(act, prefs, th, host, plat, variant, onLibraryChanged);
                    }
                });
            } else {
                row.setClickable(false);
                row.setAlpha(0.55f);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = U.dpi(act, 6);
            panel.addView(row, rlp);
        }
        AppDialog dlg = AppDialog.create(act, th).title("选择要解密的音乐是哪个平台的").view(panel).wide()
                .button("取消", AppDialog.NEGATIVE, null);
        holder[0] = dlg;
        dlg.show(host);
    }

    // ==================== ② 选择文件夹 ====================

    private static String[] startCandidates(String variant) {
        if ("kuwo_phone".equals(variant)) {
            // 酷我音乐手机版真实下载目录（MuMu 实测）：/sdcard/Download/KuwoMusic/music
            return new String[]{
                    "/sdcard/Download/KuwoMusic/music",
                    "/storage/emulated/0/Download/KuwoMusic/music",
                    "/sdcard/Download/KuwoMusic",
                    "/storage/emulated/0/Download/KuwoMusic",
                    "/sdcard/Android/data/cn.kuwo.player/files/Song"
            };
        }
        if ("kuwo_car".equals(variant) || MusicDecrypt.PLAT_KUWO.equals(variant)) {
            return new String[]{
                    "/sdcard/Android/data/cn.kuwo.kwmusiccar/files/Song",
                    "/storage/emulated/0/Android/data/cn.kuwo.kwmusiccar/files/Song"
            };
        }
        if ("kugou_car".equals(variant)) {
            // 酷狗音乐车机版真实下载目录（MuMu 实测）：/sdcard/Android/data/com.kugou.android.auto/files/dwl
            return new String[]{
                    "/sdcard/Android/data/com.kugou.android.auto/files/dwl",
                    "/storage/emulated/0/Android/data/com.kugou.android.auto/files/dwl",
                    "/sdcard/Android/data/com.kugou.android.auto/files",
                    "/storage/emulated/0/Android/data/com.kugou.android.auto/files"
            };
        }
        if ("soda_phone".equals(variant)) {
            // 汽水音乐手机版：/data/data/com.luna.music/files/download/<uid>/<歌曲id>_<音质>
            return new String[]{
                    "/data/data/com.luna.music/files/download",
                    "/data/user/0/com.luna.music/files/download",
                    "/data/data/com.luna.music/files",
                    "/data/user/0/com.luna.music/files"
            };
        }
        if ("soda_car".equals(variant)) {
            // 汽水音乐车机版：/data/data/com.luna.music.car/files/media/<file_hash>.mdl
            return new String[]{
                    "/data/data/com.luna.music.car/files/media",
                    "/data/user/0/com.luna.music.car/files/media",
                    "/data/data/com.luna.music.car/files",
                    "/data/user/0/com.luna.music.car/files"
            };
        }
        if ("netease_car".equals(variant)) {
            // 网易云音乐车机版：没有下载按钮，播放缓存 /data/data/com.netease.cloudmusic.iot/cache/player_music_cache2/<x>/*.nmsf
            return new String[]{
                    "/data/data/com.netease.cloudmusic.iot/cache/player_music_cache2",
                    "/data/user/0/com.netease.cloudmusic.iot/cache/player_music_cache2",
                    "/data/data/com.netease.cloudmusic.iot/cache",
                    "/data/user/0/com.netease.cloudmusic.iot/cache"
            };
        }
        if ("netease_phone".equals(variant)) {
            // 网易云音乐手机版：下载默认目录 Download/netease/cloudmusic/Music（旧默认目录兜底）
            return new String[]{
                    "/sdcard/Download/netease/cloudmusic/Music",
                    "/storage/emulated/0/Download/netease/cloudmusic/Music",
                    "/sdcard/netease/cloudmusic/Music",
                    "/storage/emulated/0/netease/cloudmusic/Music",
                    "/sdcard/Android/data/com.netease.cloudmusic/files/netease/play/Music",
                    "/storage/emulated/0/Android/data/com.netease.cloudmusic/files/netease/play/Music"
            };
        }
        if ("qq_car".equals(variant)) {
            // QQ音乐车机版（com.tencent.qqmusiccar）：/sdcard/Android/data/com.tencent.qqmusiccar/files/Music/song/*.mgg
            return new String[]{
                    "/sdcard/Android/data/com.tencent.qqmusiccar/files/Music/song",
                    "/storage/emulated/0/Android/data/com.tencent.qqmusiccar/files/Music/song",
                    "/sdcard/Android/data/com.tencent.qqmusiccar/files/Music",
                    "/storage/emulated/0/Android/data/com.tencent.qqmusiccar/files/Music"
            };
        }
        if ("qq_phone".equals(variant)) {
            // QQ音乐手机版（com.tencent.qqmusic）：/sdcard/Music/qqmusic/song/歌手 - 歌名 [mqms2].flac
            return new String[]{
                    "/sdcard/Music/qqmusic/song",
                    "/storage/emulated/0/Music/qqmusic/song",
                    "/sdcard/Music/qqmusic",
                    "/storage/emulated/0/Music/qqmusic",
                    "/sdcard/qqmusic/song",
                    "/sdcard/Android/data/com.tencent.qqmusic/files/qqmusic/song"
            };
        }
        if ("qq_car".equals(variant) || "qq_phone".equals(variant) || MusicDecrypt.PLAT_QQ.equals(variant)) {
            return new String[]{
                    "/sdcard/Android/data/com.tencent.qqmusic/files/qqmusic/song",
                    "/storage/emulated/0/Android/data/com.tencent.qqmusic/files/qqmusic/song"
            };
        }
        if ("kugou_phone".equals(variant) || MusicDecrypt.PLAT_KUGOU.equals(variant)) {
            // 酷狗手机版真实下载目录：/sdcard/Download/kgmusic/download/kgmusic/
            // （下面依次退回到它的上级目录、手动拷贝的 kugou 目录、旧版路径）
            return new String[]{
                    "/sdcard/Download/kgmusic/download/kgmusic",
                    "/storage/emulated/0/Download/kgmusic/download/kgmusic",
                    "/sdcard/Download/kgmusic/download",
                    "/sdcard/Download/kugou",
                    "/storage/emulated/0/Download/kugou",
                    "/sdcard/kgmusic/download",
                    "/sdcard/Android/data/com.kugou.android/files/kugou/download"
            };
        }
        return new String[]{
                "/sdcard/netease/cloudmusic/Music",
                "/storage/emulated/0/netease/cloudmusic/Music"
        };
    }

    private static String defaultStart(String variant) {
        for (String c : startCandidates(variant)) {
            if (RootUtil.isDirectory(c)) return c;
        }
        String ext = null;
        try {
            ext = Environment.getExternalStorageDirectory().getAbsolutePath();
        } catch (Throwable ignored) {
        }
        return ext == null ? "/sdcard" : ext;
    }

    private static void openFolder(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host,
                                   final String platform, final String variant, final Runnable onLibraryChanged) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final String vLabel = variantLabel(variant);
        final AppDialog prep = AppDialog.create(act, th).title(vLabel + " · 选择解密文件夹")
                .message("正在准备文件夹…").cancelable(false);
        prep.show(host);
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!RootUtil.cachedRoot()) RootUtil.check();
                final String start = defaultStart(variant);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            prep.dismiss();
                        } catch (Throwable ignored) {
                        }
                        showBrowser(act, prefs, th, host, platform, variant, start, onLibraryChanged);
                    }
                });
            }
        }, "fm-dec-start").start();
    }

    /** 自绘文件夹浏览器：列出子文件夹，可「上一级」「内部存储」「选择此文件夹」。 */
    private static void showBrowser(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host,
                                    final String platform, final String variant, final String startPath, final Runnable onLibraryChanged) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final String[] cur = {startPath};
        final boolean[] closed = {false};

        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);

        final TextView pathTv = new TextView(act);
        pathTv.setTextColor(th.text);
        pathTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 13f));
        pathTv.setTypeface(Typeface.DEFAULT_BOLD);
        pathTv.setSingleLine(true);
        pathTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        pathTv.setPadding(U.dpi(act, 10), U.dpi(act, 8), U.dpi(act, 10), U.dpi(act, 8));
        pathTv.setBackground(U.roundBg(th.chipBg, U.dp(act, 10)));
        panel.addView(pathTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView hintTv = new TextView(act);
        hintTv.setTextColor(th.sub);
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 12f));
        hintTv.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = U.dpi(act, 8);
        hlp.bottomMargin = U.dpi(act, 6);
        panel.addView(hintTv, hlp);

        final ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackground(U.roundBg(th.dark ? 0x33000000 : 0x0D000000, U.dp(act, 10)));
        final LinearLayout listBox = new LinearLayout(act);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.dpi(act, 200)));

        // 底部按钮行：内部存储 | 上一级 ......... 取消 | 选择此文件夹
        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blpTop = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blpTop.topMargin = U.dpi(act, 12);

        // 先创建占位，dialog 建好后赋值（按钮需要引用 dlg.dismiss）
        final AppDialog[] holder = new AppDialog[1];

        View.OnClickListener onUp = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String p = cur[0];
                int idx = p.lastIndexOf('/');
                if (idx <= 0) return;
                String parent = p.substring(0, idx);
                if (parent.isEmpty()) parent = "/";
                loadDir(ui, act, th, platform, parent, cur, closed, pathTv, hintTv, listBox, sv);
            }
        };
        View.OnClickListener onSd = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String ext = null;
                try {
                    ext = Environment.getExternalStorageDirectory().getAbsolutePath();
                } catch (Throwable ignored) {
                }
                if (ext == null) ext = "/sdcard";
                loadDir(ui, act, th, platform, ext, cur, closed, pathTv, hintTv, listBox, sv);
            }
        };
        View.OnClickListener onOk = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String dir = cur[0];
                if (holder[0] != null) holder[0].dismiss();
                scanAndConfirm(act, prefs, th, host, platform, variant, dir, onLibraryChanged);
            }
        };
        View.OnClickListener onCancel = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        };

        btns.addView(makeTextBtn(act, th, "内部存储", 13f, onSd), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, U.dpi(act, 40)));
        LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, U.dpi(act, 40));
        upLp.leftMargin = U.dpi(act, 6);
        btns.addView(makeTextBtn(act, th, "上一级", 13f, onUp), upLp);
        View spacer = new View(act);
        btns.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        btns.addView(makeTextBtn(act, th, "取消", 13f, onCancel), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, U.dpi(act, 40)));
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, U.dpi(act, 40));
        okLp.leftMargin = U.dpi(act, 8);
        btns.addView(makeAccentBtn(act, th, "选择此文件夹", onOk), okLp);
        panel.addView(btns, blpTop);

        AppDialog dlg = AppDialog.create(act, th).title(variantLabel(variant) + " · 选择解密文件夹").view(panel).wide()
                .onDismiss(new Runnable() {
                    @Override
                    public void run() {
                        closed[0] = true;
                    }
                });
        holder[0] = dlg;
        dlg.show(host);
        loadDir(ui, act, th, platform, startPath, cur, closed, pathTv, hintTv, listBox, sv);
    }

    private static TextView makeTextBtn(Activity act, Theme th, String text, float sp, final View.OnClickListener l) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextColor(th.text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, sp));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(U.dpi(act, 12), 0, U.dpi(act, 12), 0);
        b.setBackground(U.roundBg(th.chipBg, U.dp(act, 10)));
        b.setOnClickListener(l);
        return b;
    }

    private static TextView makeAccentBtn(Activity act, Theme th, String text, final View.OnClickListener l) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextColor(th.accent);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 13.5f));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(U.dpi(act, 14), 0, U.dpi(act, 14), 0);
        b.setBackground(U.roundBg(th.cardPressed, U.dp(act, 10)));
        b.setOnClickListener(l);
        return b;
    }

    /** 后台列出目录里的子文件夹；受限目录自动走 Root（未检测过会先申请一次）。 */
    private static void loadDir(final Handler ui, final Activity act, final Theme th, final String platform,
                                final String path, final String[] cur, final boolean[] closed,
                                final TextView pathTv, final TextView hintTv, final LinearLayout listBox, final ScrollView sv) {
        cur[0] = path;
        pathTv.setText(path);
        hintTv.setText("正在读取…");
        listBox.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<DirEntry> entries = listEntriesWithRoot(path);
                final boolean ok = entries != null;
                final List<DirEntry> dirs = new ArrayList<>();
                if (entries != null) {
                    for (DirEntry e : entries) if (e.dir) dirs.add(e);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (closed[0]) return;
                        listBox.removeAllViews();
                        if (!ok && dirs.isEmpty()) {
                            hintTv.setText("无法读取该文件夹。\n访问 Android/data 等目录需要先到「权限」页开启 Root 权限"
                                    + (RootUtil.cachedRoot() ? "（当前 Root 已授权，但读取失败：" + RootUtil.diag() + "）" : "（当前 Root 未授权：" + RootUtil.diag() + "）")
                                    + "；也可以点「内部存储」换到公共目录。");
                            sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.dpi(act, 120)));
                            return;
                        }
                        if (dirs.isEmpty()) {
                            hintTv.setText("这里没有子文件夹，可以直接点「选择此文件夹」扫描本文件夹内的加密音乐。");
                        } else {
                            hintTv.setText("共 " + dirs.size() + " 个子文件夹，点文件夹进入；确定后点右下角「选择此文件夹」。");
                        }
                        int rowH = U.dpi(act, 46);
                        for (int i = 0; i < dirs.size(); i++) {
                            final String child = joinPath(path, dirs.get(i).name);
                            TextView row = new TextView(act);
                            row.setText("📁  " + dirs.get(i).name);
                            row.setTextColor(th.text);
                            row.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 13.5f));
                            row.setGravity(Gravity.CENTER_VERTICAL);
                            row.setSingleLine(true);
                            row.setEllipsize(TextUtils.TruncateAt.END);
                            row.setPadding(U.dpi(act, 14), 0, U.dpi(act, 14), 0);
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    loadDir(ui, act, th, platform, child, cur, closed, pathTv, hintTv, listBox, sv);
                                }
                            });
                            listBox.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH));
                            if (i < dirs.size() - 1) {
                                View div = new View(act);
                                div.setBackgroundColor(th.divider);
                                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
                                dlp.leftMargin = U.dpi(act, 12);
                                dlp.rightMargin = U.dpi(act, 12);
                                listBox.addView(div, dlp);
                            }
                        }
                        int sh = act.getResources().getDisplayMetrics().heightPixels;
                        int h = Math.min(Math.max(dirs.size(), 1) * rowH, (int) (sh * 0.42f));
                        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));
                    }
                });
            }
        }, "fm-dec-ls").start();
    }

    private static List<DirEntry> listEntriesWithRoot(String path) {
        List<DirEntry> out = new ArrayList<>();
        List<String> dirs = RootUtil.listDirs(path);
        if (dirs == null && !RootUtil.isKnown()) {
            RootUtil.check();
            dirs = RootUtil.listDirs(path);
        }
        if (dirs == null) return null;
        for (String d : dirs) {
            DirEntry e = new DirEntry();
            int idx = d.lastIndexOf('/');
            e.name = idx >= 0 ? d.substring(idx + 1) : d;
            e.dir = true;
            out.add(e);
        }
        Collections.sort(out, new Comparator<DirEntry>() {
            @Override
            public int compare(DirEntry a, DirEntry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private static String joinPath(String base, String name) {
        return base.endsWith("/") ? base + name : base + "/" + name;
    }

    // ==================== ③ 扫描并确认 ====================

    private static void scanAndConfirm(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host,
                                       final String platform, final String variant, final String dir, final Runnable onLibraryChanged) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final Context app = act.getApplicationContext();
        final String vLabel = variantLabel(variant);
        AppDialog loading = AppDialog.create(act, th).title(vLabel + " · 扫描加密文件")
                .message("正在扫描：\n" + dir).cancelable(false);
        loading.show(host);
        final AppDialog ld = loading;
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!RootUtil.cachedRoot()) RootUtil.check();
                try {
                    NeteaseMeta.invalidate();
                } catch (Throwable ignored) {
                }
                final List<Item> found = new ArrayList<>();
                final int[] stat = new int[]{0};
                try {
                    walk(app, dir, 0, platform, variant, found, stat);
                } catch (Throwable ignored) {
                }
                // 网易云车机版：同一首歌会缓存多个音质，按 resource_id 去重只留音质最高的一份；列表显示数据库里的「歌名 - 歌手」
                final List<Item> items = "netease_car".equals(variant) ? dedupeNeteaseCar(found) : found;
                if ("netease_car".equals(variant)) {
                    for (Item it : items) {
                        try {
                            String[] m = NeteaseMeta.lookup(app, variant, it.file.getName());
                            if (m != null) it.displayName = titleArtistStem(m[0], m.length > 1 ? m[1] : "");
                        } catch (Throwable ignored) {
                        }
                    }
                }
                // QQ 音乐车机版：文件是 O6M....mgg 这种随机名，列表显示车机版数据库里的「歌名 - 歌手」
                if ("qq_car".equals(variant)) {
                    for (Item it : items) {
                        try {
                            String[] m = QqCarMeta.lookup(app, it.file.getName());
                            if (m != null) {
                                String nm = titleArtistStem(m[0], m.length > 1 ? m[1] : "");
                                if (!nm.isEmpty()) it.displayName = nm;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
                Collections.sort(items, new Comparator<Item>() {
                    @Override
                    public int compare(Item a, Item b) {
                        return a.file.getName().compareToIgnoreCase(b.file.getName());
                    }
                });
                // 第四十五轮：已解过密的标绿勾、默认不勾选（后台线程判断，避免主线程读目录）
                for (Item it : items) {
                    try {
                        it.decrypted = isDecrypted(app, prefs, platform, it);
                    } catch (Throwable ignored) {
                    }
                    it.checked = !it.decrypted;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ld.dismiss();
                        } catch (Throwable ignored) {
                        }
                        if (items.isEmpty()) {
                            String rootLine;
                            if (RootUtil.cachedRoot()) {
                                rootLine = "Root 权限：已授权（" + RootUtil.diag() + "）";
                            } else {
                                rootLine = RootUtil.diag().length() > 0
                                        ? "Root 权限：未授权（" + RootUtil.diag() + "）\nAndroid/data 等私有目录里的文件读不到，请先到「权限」页开启 Root 权限，或把文件复制到公共目录再解密"
                                        : "Root 权限：未授权，Android/data 等私有目录里的文件读不到";
                            }
                            AppDialog.create(act, th).title("没有找到" + vLabel + "的加密文件")
                                    .message("文件夹：\n" + dir + "\n\n" + rootLine + "\n\n"
                                            + "共检查 " + stat[0] + " 个文件，没有发现可解密的 " + vLabel + " 加密文件。\n"
                                            + matchHint(platform, variant) + "\n可以换一个文件夹再试。")
                                    .button("取消", AppDialog.NEGATIVE, null)
                                    .button("重选文件夹", AppDialog.POSITIVE, new AppDialog.OnButton() {
                                        @Override
                                        public void onClick() {
                                            openFolder(act, prefs, th, host, platform, variant, onLibraryChanged);
                                        }
                                    }).show(host);
                            return;
                        }
                        showConfirm(act, prefs, th, host, platform, variant, dir, items, onLibraryChanged);
                    }
                });
            }
        }, "fm-dec-scan").start();
    }

    private static String matchHint(String platform, String variant) {
        if (MusicDecrypt.PLAT_KUWO.equals(platform)) return "酷我加密文件：.kwm 或酷我新版 .mflac / .mgg";
        if (MusicDecrypt.PLAT_QQ.equals(platform)) return "QQ音乐加密文件：.mflac / .mgg / .qmc* / .tkm / .bkc*";
        if (MusicDecrypt.PLAT_KUGOU.equals(platform)) return "酷狗加密文件：.kgstd / .kgm / .kgma / .vpr / .kgg";
        if (MusicDecrypt.PLAT_SODA.equals(platform)) return "汽水音乐加密文件：下载目录里的无后缀文件 / 缓存目录里的 .mdl";
        if ("netease_car".equals(variant)) return "网易云音乐车机版缓存的音频：.nmsf";
        return "网易云加密文件：.ncm";
    }

    /** 网易云车机版缓存去重：同一 resource_id 只留音质最高的一份（码率高优先，其次非试听、体积大）。 */
    private static List<Item> dedupeNeteaseCar(List<Item> all) {
        List<Item> out = new ArrayList<>();
        java.util.Map<String, Item> best = new java.util.HashMap<>();
        for (Item it : all) {
            String rid = NeteaseMeta.resourceIdOf(it.file.getName());
            if (rid == null) {
                out.add(it);
                continue;
            }
            Item cur = best.get(rid);
            if (cur == null || betterNeteaseCar(it, cur)) best.put(rid, it);
        }
        out.addAll(best.values());
        return out;
    }

    private static boolean betterNeteaseCar(Item a, Item b) {
        int ba = NeteaseMeta.bitrateOf(a.file.getName());
        int bb = NeteaseMeta.bitrateOf(b.file.getName());
        if (ba != bb) return ba > bb;
        boolean ta = NeteaseMeta.isTrial(a.file.getName());
        boolean tb = NeteaseMeta.isTrial(b.file.getName());
        if (ta != tb) return !ta;
        return a.size > b.size;
    }

    private static void walk(Context app, String dir, int depth, String platform, String variant, List<Item> out, int[] stat) {
        if (dir == null || depth > MAX_DEPTH || out.size() >= MAX_FILES) return;
        List<File> files = RootUtil.listFiles(dir);
        if (files != null) {
            for (File f : files) {
                if (out.size() >= MAX_FILES) return;
                stat[0]++;
                if (f.getName().startsWith(".")) continue; // 隐藏文件（如酷狗回收站的 .trashed-* 副本）不参与解密
                int kind = classify(f, platform, variant);
                if (kind == 0) continue;
                // 第四十六轮：Android/data 下经 Root 拿到的 File.length() 为 0，改用 Root stat 取真实大小
                long len = RootUtil.length(f);
                if (len > 0 && len < 1024) continue;
                Item it = new Item();
                it.file = f;
                it.platform = platform;
                it.variant = variant;
                it.outLabel = variantLabel(variant);
                it.size = len;
                it.plain = kind == 2;
                out.add(it);
            }
        }
        List<String> dirs = RootUtil.listDirs(dir);
        if (dirs == null) return;
        for (String d : dirs) {
            if (out.size() >= MAX_FILES) return;
            String base = d.substring(d.lastIndexOf('/') + 1);
            String low = base.toLowerCase(Locale.US);
            if (base.startsWith(".") || low.equals("lost.dir") || low.equals("cache") || low.equals("tmp")
                    || low.equals("miui") || low.equals("thumbnails")) continue;
            // 进入 Android/data 时只下钻对应平台的 App 目录，避免遍历其他无关应用
            if (dir.endsWith("/Android/data")) {
                if (MusicDecrypt.PLAT_KUWO.equals(platform) && !low.startsWith("cn.kuwo")) continue;
                if (MusicDecrypt.PLAT_QQ.equals(platform) && !low.startsWith("com.tencent.qqmusic")) continue;
                if (MusicDecrypt.PLAT_KUGOU.equals(platform) && !low.startsWith("com.kugou")) continue;
                if (MusicDecrypt.PLAT_NETEASE.equals(platform) && !low.startsWith("com.netease.cloudmusic")) continue;
            }
            walk(app, d, depth + 1, platform, variant, out, stat);
        }
    }

    /** 0=不是音乐文件 1=需要解密 2=未加密普通音频（直接复制到对应版本文件夹）。 */
    private static int classify(File f, String platform, String variant) {
        if (matches(f, platform, variant)) return 1;
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (!isPlainAudioName(n)) return 0;
        // 名字是 .flac/.ogg/.mp3/.m4a 但尾部带 QMC 密钥标记的其实是加密文件（如 QQ 手机版 / 酷狗车机版）
        if (MusicDecrypt.hasQmcTail(f)) return 1;
        // 酷我 / QQ 的 .mflac/.mgg 属于加密文件，不算普通音频
        if (MusicDecrypt.isQmcLikeName(n)) return 0;
        return 2;
    }

    private static boolean isPlainAudioName(String n) {
        return n.endsWith(".mp3") || n.endsWith(".flac") || n.endsWith(".m4a") || n.endsWith(".ogg")
                || n.endsWith(".wav") || n.endsWith(".ape") || n.endsWith(".aac") || n.endsWith(".opus");
    }

    private static boolean matches(File f, String platform, String variant) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (MusicDecrypt.PLAT_SODA.equals(platform)) {
            if ("soda_car".equals(variant)) {
                // 车机版播放缓存：<file_hash>.mdl（同名 .mdlnodeconf 不是音频）
                return n.endsWith(".mdl");
            }
            // 手机版下载：<歌曲id>_<音质>，无扩展名
            if (n.indexOf('.') >= 0) return false;
            return SodaMeta.trackIdOf(f.getName()) != null && f.getName().indexOf('_') > 0;
        }
        if (MusicDecrypt.PLAT_NETEASE.equals(platform)) {
            if ("netease_car".equals(variant)) {
                // 车机版播放缓存：<num>_<码率>_<flag>#<md5>#<RESOURCE_ID>_0.nmsf（同名 .nmsfi 索引不算）
                return n.endsWith(".nmsf");
            }
            return n.endsWith(".ncm");
        }
        if (MusicDecrypt.PLAT_KUGOU.equals(platform)) {
            return n.endsWith(".kgm") || n.endsWith(".kgma") || n.endsWith(".vpr") || n.endsWith(".kgg") || n.endsWith(".kgstd")
                    || n.endsWith(".kgm.flac") || n.endsWith(".vpr.flac") || n.endsWith(".kgg.flac");
        }
        if (MusicDecrypt.PLAT_KUWO.equals(platform)) {
            if (n.endsWith(".kwm")) return true;
            // 酷我新版：手机版是带 yeelion-kuwo 头的 .mflac/.mgg，车机版 7.x 的同后缀文件没有文件头（整文件 QMCv2 流加密），
            // 一律列入候选，解密时再按密钥库试解。
            return MusicDecrypt.isQmcLikeName(n);
        }
        if (MusicDecrypt.PLAT_QQ.equals(platform)) {
            if (MusicDecrypt.isQmcLikeName(n)) {
                byte[] h = RootUtil.readHead(f, 16);
                return h == null || !MusicDecrypt.isKuwoHead(h);
            }
            // QQ 手机版下载目录里的 .flac / .ogg / .mp3 / .m4a：只有尾部带 QTag / STag 密钥标记的才是加密文件
            if (n.endsWith(".flac") || n.endsWith(".ogg") || n.endsWith(".mp3") || n.endsWith(".m4a")) {
                return MusicDecrypt.hasQmcTail(f);
            }
            return false;
        }
        return false;
    }

    // ==================== 已解密记录 ====================

    /** 已解密记录的键：平台 + 文件名 + 大小。 */
    private static String doneKey(Item it) {
        return (it.platform == null ? "" : it.platform) + "|" + it.file.getName() + "|" + it.size;
    }

    /** 解密成功后记一笔，下次打开确认列表就能标绿勾、默认不勾选。 */
    private static void markDone(Context app, Item it) {
        try {
            SharedPreferences sp = app.getSharedPreferences(DEC_DONE_SP, Context.MODE_PRIVATE);
            Set<String> old = sp.getStringSet(DEC_DONE_KEY, null);
            Set<String> now = new HashSet<String>();
            if (old != null) now.addAll(old);
            if (now.add(doneKey(it))) sp.edit().putStringSet(DEC_DONE_KEY, now).commit();
        } catch (Throwable ignored) {
        }
    }

    /** 去掉输出文件名的扩展名和「 (1)」这类重复序号后的小写比较键。 */
    private static String outStemKey(String fileName) {
        String n = fileName == null ? "" : fileName;
        int dot = n.lastIndexOf('.');
        String stem = dot > 0 ? n.substring(0, dot) : n;
        stem = stem.replaceAll("\\s*\\(\\d+\\)\\s*$", "").trim();
        return stem.toLowerCase(Locale.ROOT);
    }

    /**
     * 这个加密文件是否已经解密过：
     * 1) 之前在本 App 成功解密过（有记录）；或
     * 2) 输出目录 下载/极速音乐/&lt;平台&gt;/ 里已经有同名的成品文件（兼容旧版本解出来的）。
     */
    private static boolean isDecrypted(Context app, Prefs prefs, String platform, Item it) {
        try {
            String key = doneKey(it);
            Set<String> done = app.getSharedPreferences(DEC_DONE_SP, Context.MODE_PRIVATE).getStringSet(DEC_DONE_KEY, null);
            if (done != null && done.contains(key)) return true;
        } catch (Throwable ignored) {
        }
        try {
            String srcStem = MusicDecrypt.baseStem(it.file.getName()).trim();
            if (!srcStem.isEmpty()) {
                String want = srcStem.toLowerCase(Locale.ROOT);
                String label = it.outLabel != null && !it.outLabel.isEmpty() ? it.outLabel : platform;
                File base = new File(Environment.getExternalStorageDirectory(), Downloader.relativeDir(prefs));
                // 第四十八轮：先查版本目录（下载/极速音乐/<版本名>/），旧平台目录兼容
                if (findStemInDir(new File(base, label), want)) return true;
                if (!label.equals(platform) && findStemInDir(new File(base, platform), want)) return true;
                // 酷狗音乐车机版：成品按酷狗 DB 的「歌名 - 歌手」命名
                if (it.file.getName().toLowerCase(Locale.ROOT).endsWith(".kgstd")) {
                    String[] meta = KugouCarMeta.lookup(app, it.file.getName());
                    if (meta != null) {
                        String named = titleArtistStem(meta[0], meta.length > 1 ? meta[1] : "");
                        if (!named.isEmpty()) {
                            named = named.toLowerCase(Locale.ROOT);
                            if (findStemInDir(new File(base, label), named)) return true;
                            if (!label.equals(platform) && findStemInDir(new File(base, platform), named)) return true;
                        }
                    }
                }
            // 汽水音乐：成品按数据库里的「歌名 - 歌手」命名
                if (MusicDecrypt.PLAT_SODA.equals(platform)) {
                    String[] meta = SodaMeta.lookup(app, it.variant, it.file.getName());
                    if (meta != null) {
                        String named = titleArtistStem(meta[0], meta.length > 1 ? meta[1] : "");
                        if (!named.isEmpty()) {
                            named = named.toLowerCase(Locale.ROOT);
                            File base2 = new File(Environment.getExternalStorageDirectory(), Downloader.relativeDir(prefs));
                            String lbl = label.isEmpty() ? platform : label;
                            if (findStemInDir(new File(base2, lbl), named)) return true;
                            if (!lbl.equals(platform) && findStemInDir(new File(base2, platform), named)) return true;
                        }
                    }
                }
                // 网易云音乐车机版：成品按车机版数据库里的「歌名 - 歌手」命名
                if (MusicDecrypt.PLAT_NETEASE.equals(platform) && "netease_car".equals(it.variant)) {
                    String[] meta = NeteaseMeta.lookup(app, it.variant, it.file.getName());
                    if (meta != null) {
                        String named = titleArtistStem(meta[0], meta.length > 1 ? meta[1] : "");
                        if (!named.isEmpty()) {
                            named = named.toLowerCase(Locale.ROOT);
                            File base3 = new File(Environment.getExternalStorageDirectory(), Downloader.relativeDir(prefs));
                            String lbl = label.isEmpty() ? platform : label;
                            if (findStemInDir(new File(base3, lbl), named)) return true;
                            if (!lbl.equals(platform) && findStemInDir(new File(base3, platform), named)) return true;
                        }
                    }
                }
                // QQ 音乐车机版：成品按车机版数据库里的「歌名 - 歌手」命名
                if (MusicDecrypt.PLAT_QQ.equals(platform) && "qq_car".equals(it.variant)) {
                    String[] meta = QqCarMeta.lookup(app, it.file.getName());
                    if (meta != null) {
                        String named = titleArtistStem(meta[0], meta.length > 1 ? meta[1] : "");
                        if (!named.isEmpty()) {
                            named = named.toLowerCase(Locale.ROOT);
                            File base4 = new File(Environment.getExternalStorageDirectory(), Downloader.relativeDir(prefs));
                            String lbl = label.isEmpty() ? platform : label;
                            if (findStemInDir(new File(base4, lbl), named)) return true;
                            if (!lbl.equals(platform) && findStemInDir(new File(base4, platform), named)) return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean findStemInDir(File dir, String want) {
        File[] fs = dir.listFiles();
        if (fs == null) return false;
        for (File f : fs) {
            if (f.isFile() && outStemKey(f.getName()).equals(want)) return true;
        }
        return false;
    }

    /** 用「歌名 - 歌手」生成安全文件名主干（空则返回空串）。 */
    private static String titleArtistStem(String title, String artist) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) return "";
        String a = artist == null ? "" : artist.trim();
        return MusicDecrypt.sanitizeStem(a.isEmpty() ? t : (t + " - " + a));
    }

    // ==================== 确认列表弹窗 ====================

    private static void showConfirm(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host,
                                    final String platform, final String variant, final String dir, final List<Item> items,
                                    final Runnable onLibraryChanged) {
        final boolean truncated = items.size() > MAX_SHOW;
        final List<Item> shown = truncated ? new ArrayList<Item>(items.subList(0, MAX_SHOW)) : items;
        final String vLabel = variantLabel(variant);

        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);

        final TextView hint = new TextView(act);
        hint.setTextColor(th.sub);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 12.5f));
        hint.setLineSpacing(0f, 1.25f);
        panel.addView(hint, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout ops = new LinearLayout(act);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = U.dpi(act, 8);
        olp.bottomMargin = U.dpi(act, 6);
        final List<CheckBox> boxes = new ArrayList<CheckBox>();

        final Runnable refreshHint = new Runnable() {
            @Override
            public void run() {
                int sel = 0, plainCnt = 0;
                for (int i = 0; i < shown.size(); i++) {
                    if (shown.get(i).checked) sel++;
                    if (shown.get(i).plain) plainCnt++;
                }
                hint.setText("文件夹：" + dir + "\n共找到 " + items.size() + " 个" + vLabel + "文件"
                        + (plainCnt > 0 ? "（含 " + plainCnt + " 首未加密，将直接复制）" : "（加密文件）")
                        + (truncated ? "（仅列出前 " + MAX_SHOW + " 个）" : "") + "，已选 " + sel + " 个。\n"
                        + "解密后保存到 下载/极速音乐/" + vLabel + "/");
            }
        };

        // 第五十四轮：全选 / 全不选改用图形图标按钮（圆角方框对勾 / 圆角方框横杠），不再用文字
        final int[] opIcons = {Icons.SELECT_ALL, Icons.SELECT_NONE};
        final boolean[] opOn = {true, false};
        final String[] opDesc = {"全选", "全不选"};
        for (int i = 0; i < opIcons.length; i++) {
            final boolean on = opOn[i];
            FrameLayout b = new FrameLayout(act);
            b.setClickable(true);
            b.setContentDescription(opDesc[i]);
            b.setBackground(U.roundBg(th.cardPressed, U.dp(act, 8)));
            IconView iv = new IconView(act, opIcons[i], th.accent);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            ilp.setMargins(U.dpi(act, 11), U.dpi(act, 8), U.dpi(act, 11), U.dpi(act, 8));
            b.addView(iv, ilp);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int k = 0; k < shown.size(); k++) {
                        shown.get(k).checked = on;
                        boxes.get(k).setChecked(on);
                    }
                    refreshHint.run();
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(U.dpi(act, 44), U.dpi(act, 34));
            if (i > 0) blp.leftMargin = U.dpi(act, 8);
            ops.addView(b, blp);
        }
        View spacer = new View(act);
        ops.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView tip = new TextView(act);
        tip.setText("点整行可勾选 / 取消");
        tip.setTextColor(th.sub);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 11.5f));
        ops.addView(tip);
        panel.addView(ops, olp);

        ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        int rowH = U.dpi(act, 54);
        for (int i = 0; i < shown.size(); i++) {
            final Item it = shown.get(i);
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(U.dpi(act, 4), 0, U.dpi(act, 4), 0);

            final CheckBox cb = new CheckBox(act);
            cb.setChecked(it.checked);
            cb.setClickable(false);
            cb.setFocusable(false);
            if (Build.VERSION.SDK_INT >= 21) cb.setButtonTintList(ColorStateList.valueOf(th.accent));
            row.addView(cb, new LinearLayout.LayoutParams(U.dpi(act, 40), U.dpi(act, 40)));

            LinearLayout texts = new LinearLayout(act);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout nameRow = new LinearLayout(act);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView nameTv = new TextView(act);
            nameTv.setText(it.displayName != null && !it.displayName.isEmpty() ? it.displayName : it.file.getName());
            nameTv.setTextColor(th.text);
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 13.5f));
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameRow.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (it.decrypted) {
                // 已经解过密：歌名后面画一个圆形绿色的勾
                FrameLayout badge = new FrameLayout(act);
                badge.setBackground(U.oval(0xFF22C55E, 0, 0, 0));
                IconView tick = new IconView(act, Icons.CHECK, 0xFFFFFFFF);
                int isz = U.dpi(act, 9);
                FrameLayout.LayoutParams ilp2 = new FrameLayout.LayoutParams(isz, isz);
                ilp2.gravity = Gravity.CENTER;
                badge.addView(tick, ilp2);
                LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(U.dpi(act, 15), U.dpi(act, 15));
                blp2.leftMargin = U.dpi(act, 6);
                nameRow.addView(badge, blp2);
            }
            TextView subTv = new TextView(act);
            subTv.setText(vLabel + (it.plain ? " · 未加密（直接复制）" : "") + " · " + (it.size > 0 ? fmtSize(it.size) : "大小未知"));
            subTv.setTextColor(th.sub);
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 11.5f));
            subTv.setSingleLine(true);
            texts.addView(nameRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            texts.addView(subTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = U.dpi(act, 4);
            row.addView(texts, tlp);

            boxes.add(cb);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    it.checked = !it.checked;
                    cb.setChecked(it.checked);
                    refreshHint.run();
                }
            });
            list.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH));
            if (i < shown.size() - 1) {
                View div = new View(act);
                div.setBackgroundColor(th.divider);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dlp.leftMargin = U.dpi(act, 10);
                dlp.rightMargin = U.dpi(act, 10);
                list.addView(div, dlp);
            }
        }
        sv.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int sh = act.getResources().getDisplayMetrics().heightPixels;
        int maxH = (int) (sh * 0.40f);
        int contentH = shown.size() * rowH;
        int svH = Math.min(contentH, maxH);
        sv.setBackground(U.roundBg(th.dark ? 0x33000000 : 0x0D000000, U.dp(act, 10)));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, svH));

        refreshHint.run();

        AppDialog.create(act, th).title("确认解密 · " + vLabel).view(panel).wide()
                .button("重选文件夹", AppDialog.NEUTRAL, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        openFolder(act, prefs, th, host, platform, variant, onLibraryChanged);
                    }
                })
                .button("刷新", AppDialog.NEUTRAL, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        scanAndConfirm(act, prefs, th, host, platform, variant, dir, onLibraryChanged);
                    }
                })
                .button("取消", AppDialog.NEGATIVE, null)
                .button("开始解密", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        final List<Item> todo = new ArrayList<Item>();
                        for (Item it : shown) if (it.checked) todo.add(it);
                        if (todo.isEmpty()) {
                            U.toast(act, "还没有勾选任何文件");
                            return;
                        }
                        startDecrypt(act, prefs, th, host, todo, onLibraryChanged);
                    }
                }).show(host);
    }

    private static String fmtSize(long b) {
        if (b >= 1L << 30) return String.format(Locale.US, "%.2f GB", b / (double) (1L << 30));
        if (b >= 1L << 20) return String.format(Locale.US, "%.1f MB", b / (double) (1L << 20));
        if (b >= 1L << 10) return String.format(Locale.US, "%.0f KB", b / (double) (1L << 10));
        return b + " B";
    }

    // ==================== 后台批量解密 ====================

    private static void startDecrypt(final Activity act, final Prefs prefs, final Theme th, final ViewGroup host,
                                     final List<Item> todo, final Runnable onLibraryChanged) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final Context app = act.getApplicationContext();
        final AtomicBoolean cancel = new AtomicBoolean(false);

        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        final ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(todo.size() * 100);
        pb.setProgress(0);
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                pb.setProgressTintList(ColorStateList.valueOf(th.accent));
            } catch (Throwable ignored) {
            }
        }
        panel.addView(pb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.dpi(act, 10)));
        final TextView fileTv = new TextView(act);
        fileTv.setTextColor(th.text);
        fileTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 13.5f));
        fileTv.setSingleLine(true);
        fileTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = U.dpi(act, 12);
        panel.addView(fileTv, flp);
        final TextView statTv = new TextView(act);
        statTv.setTextColor(th.sub);
        statTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(act, 12f));
        statTv.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = U.dpi(act, 4);
        panel.addView(statTv, slp);

        final AppDialog dlg = AppDialog.create(act, th).title("正在解密").view(panel).cancelable(false)
                .button("后台运行", AppDialog.NEUTRAL, null)
                .button("取消", AppDialog.NEGATIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        cancel.set(true);
                    }
                });
        dlg.show(host);

        new Thread(new Runnable() {
            @Override
            public void run() {
                // 每次开始解密都重新读一遍密钥库：用户可能刚在酷我 / 酷狗 App 里下载了新歌，密钥库已经更新
                try {
                    KuwoKeys.invalidate();
                } catch (Throwable ignored) {
                }
                try {
                    KugouKeys.invalidate();
                } catch (Throwable ignored) {
                }
                try {
                    KugouCarMeta.invalidate();
                } catch (Throwable ignored) {
                }
                try {
                    SodaMeta.invalidate();
                } catch (Throwable ignored) {
                }
                try {
                    NeteaseMeta.invalidate();
                } catch (Throwable ignored) {
                }
                try {
                    QqCarMeta.invalidate();
                } catch (Throwable ignored) {
                }
                int ok = 0, fail = 0;
                final List<String> failNotes = new ArrayList<String>();
                for (int i = 0; i < todo.size(); i++) {
                    if (cancel.get()) break;
                    final Item it = todo.get(i);
                    final int idx = i;
                    final int okNow = ok, failNow = fail;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            fileTv.setText("(" + (idx + 1) + "/" + todo.size() + ")  " + it.file.getName());
                            statTv.setText("成功 " + okNow + " · 失败 " + failNow + " · 正在解密…");
                            pb.setProgress(idx * 100 + 40);
                        }
                    });
                    File tmp = new File(app.getCacheDir(), "fm_dec_" + System.nanoTime() + ".tmp");
                    File tmpSrc = null;
                    try {
                        File src = it.file;
                        String abs = src.getAbsolutePath();
                        if (!src.canRead() || RootUtil.isRestricted(abs) || abs.contains("/Android/data") || abs.contains("/Android/obb")) {
                            // Android/data 等受限目录：普通读取不可靠，统一通过 Root 复制到缓存后再解密
                            tmpSrc = new File(app.getCacheDir(), "fm_dec_src_" + System.nanoTime() + "_" + it.file.getName());
                            if (!RootUtil.copyTo(it.file, tmpSrc)) {
                                throw new IOException("无法读取源文件（请到「权限」页开启 Root 权限）");
                            }
                            src = tmpSrc;
                        }
                        if (it.plain) {
                            // 第五十七轮：未加密歌曲无需解密，按原文件名直接复制到对应版本文件夹
                            String relLabelP = it.outLabel != null && !it.outLabel.isEmpty() ? it.outLabel : it.platform;
                            String relDirP = Downloader.relativeDir(prefs) + "/" + relLabelP;
                            String nmP = it.file.getName();
                            String extP = nmP.lastIndexOf('.') > 0 ? nmP.substring(nmP.lastIndexOf('.') + 1) : "";
                            if (!writeOut(app, relDirP, nmP, mimeOf(extP), src)) {
                                throw new IOException("复制到「" + relDirP + "」失败，请检查存储权限");
                            }
                            ok++;
                            markDone(app, it);
                            final int okAfterP = ok, failAfterP = fail;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    pb.setProgress((idx + 1) * 100);
                                    statTv.setText("成功 " + okAfterP + " · 失败 " + failAfterP + " · 已处理 " + (idx + 1) + "/" + todo.size());
                                }
                            });
                            continue;
                        }
                        MusicDecrypt.Result r;
                        if (MusicDecrypt.PLAT_KUWO.equals(it.platform)) {
                            r = MusicDecrypt.decryptKuwo(app, src, tmp);
                        } else if (MusicDecrypt.PLAT_SODA.equals(it.platform)) {
                            r = SodaDecrypt.decrypt(app, src, tmp, it.variant, it.file.getName());
                        } else if (MusicDecrypt.PLAT_NETEASE.equals(it.platform) && "netease_car".equals(it.variant)) {
                            r = NeteaseCarDecrypt.decrypt(app, src, tmp, it.file.getName());
                        } else if (MusicDecrypt.PLAT_QQ.equals(it.platform)) {
                            r = MusicDecrypt.decryptQq(src, tmp);
                        } else {
                            r = MusicDecrypt.decrypt(app, src, tmp);
                        }
                        String relLabel = it.outLabel != null && !it.outLabel.isEmpty() ? it.outLabel : r.platform;
                        String relDir = Downloader.relativeDir(prefs) + "/" + relLabel;
                        String[] meta = null;
                        if (it.file.getName().toLowerCase(Locale.ROOT).endsWith(".kgstd")) {
                            try {
                                meta = KugouCarMeta.lookup(app, it.file.getName());
                            } catch (Throwable ignored) {
                            }
                        } else if (MusicDecrypt.PLAT_SODA.equals(it.platform)) {
                            try {
                                meta = SodaMeta.lookup(app, it.variant, it.file.getName());
                            } catch (Throwable ignored) {
                            }
                        } else if (MusicDecrypt.PLAT_NETEASE.equals(it.platform) && "netease_car".equals(it.variant)) {
                            try {
                                meta = NeteaseMeta.lookup(app, it.variant, it.file.getName());
                            } catch (Throwable ignored) {
                            }
                        } else if (MusicDecrypt.PLAT_QQ.equals(it.platform) && "qq_car".equals(it.variant)) {
                            try {
                                meta = QqCarMeta.lookup(app, it.file.getName());
                            } catch (Throwable ignored) {
                            }
                        }
                        // 第四十九轮：给 FLAC 写入歌名/歌手标签，避免系统媒体库和其它播放器显示「未知歌手」
                        String tagTitle = r.title == null ? "" : r.title.trim();
                        String tagArtist = r.artist == null ? "" : r.artist.trim();
                        String tagAlbum = r.album == null ? "" : r.album.trim();
                        if (tagTitle.isEmpty() && meta != null && meta.length > 0) {
                            tagTitle = meta[0] == null ? "" : meta[0].trim();
                            tagArtist = meta.length > 1 && meta[1] != null ? meta[1].trim() : "";
                        }
                        String extLower = r.ext == null ? "" : r.ext.toLowerCase(Locale.ROOT);
                        boolean flacOut = "flac".equals(extLower);
                        boolean mp3Out = "mp3".equals(extLower);
                        File uploadTmp = tmp;
                        File taggedTmp = null;
                        if (flacOut || mp3Out) {
                            try {
                                if (flacOut && (tagTitle.isEmpty() || tagArtist.isEmpty() || tagAlbum.isEmpty())) {
                                    // 酷狗手机版等来源自带的标签：先读出来用于搜封面 / 歌词
                                    String[] ex = FlacTag.read(tmp);
                                    if (tagTitle.isEmpty() && ex[0] != null && !ex[0].trim().isEmpty()) tagTitle = ex[0].trim();
                                    if (tagArtist.isEmpty() && ex[1] != null && !ex[1].trim().isEmpty()) tagArtist = ex[1].trim();
                                    if (tagAlbum.isEmpty() && ex[2] != null && !ex[2].trim().isEmpty()) tagAlbum = ex[2].trim();
                                }
                                if (tagTitle.isEmpty() || tagArtist.isEmpty()) {
                                    // 源文件没有标签（如酷狗音乐手机版）：按原文件名「歌手 - 歌名_SQ」拆出歌名 / 歌手
                                    String[] na = AutoTag.titleArtistFromName(it.variant, it.file.getName());
                                    if (na != null) {
                                        if (tagTitle.isEmpty()) tagTitle = na[0];
                                        if (tagArtist.isEmpty()) tagArtist = na[1];
                                    }
                                }
                                // 第五十轮：解密成品里没有内嵌封面 / 歌词时，联网搜索后直接嵌入文件
                                byte[] cover = r.cover;
                                if (cover == null && !tagTitle.isEmpty()) cover = AutoTag.findCoverBytes(tagTitle, tagArtist);
                                String lrc = tagTitle.isEmpty() ? null : AutoTag.findLyrics(tagTitle, tagArtist);
                                String coverMime = cover == null ? null : OnlineApi.imageMime(cover);
                                boolean needWrite = !tagTitle.isEmpty() || cover != null || lrc != null;
                                if (needWrite) {
                                    taggedTmp = new File(app.getCacheDir(), "fm_tag_" + System.nanoTime() + (flacOut ? ".flac" : ".mp3"));
                                    boolean okWrite = flacOut
                                            ? FlacTag.write(tmp, taggedTmp, tagTitle.isEmpty() ? null : tagTitle,
                                                    tagArtist.isEmpty() ? null : tagArtist, tagAlbum.isEmpty() ? null : tagAlbum,
                                                    new FlacTag.Extra(cover, coverMime, lrc))
                                            : Id3Tag.write(tmp, taggedTmp, tagTitle.isEmpty() ? null : tagTitle,
                                                    tagArtist.isEmpty() ? null : tagArtist, tagAlbum.isEmpty() ? null : tagAlbum,
                                                    cover, coverMime, lrc);
                                    if (okWrite) {
                                        uploadTmp = taggedTmp;
                                    } else {
                                        //noinspection ResultOfMethodCallIgnored
                                        taggedTmp.delete();
                                        taggedTmp = null;
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        String outName = buildOutName(it, r, meta, tagTitle, tagArtist);
                        boolean written = writeOut(app, relDir, outName, mimeOf(r.ext), uploadTmp);
                        if (taggedTmp != null) {
                            //noinspection ResultOfMethodCallIgnored
                            taggedTmp.delete();
                        }
                        if (!written) throw new IOException("写入「" + relDir + "」失败，请检查存储权限");
                        ok++;
                        markDone(app, it);
                    } catch (MusicDecrypt.Fail fe) {
                        fail++;
                        if (failNotes.size() < 6) failNotes.add(it.file.getName() + "：" + fe.getMessage());
                    } catch (Throwable e) {
                        fail++;
                        String m = e.getMessage();
                        if (failNotes.size() < 6) failNotes.add(it.file.getName() + "：" + (m == null ? e.getClass().getSimpleName() : m));
                    } finally {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                        if (tmpSrc != null) {
                            //noinspection ResultOfMethodCallIgnored
                            tmpSrc.delete();
                        }
                    }
                    final int okAfter = ok, failAfter = fail;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            pb.setProgress((idx + 1) * 100);
                            statTv.setText("成功 " + okAfter + " · 失败 " + failAfter + " · 已处理 " + (idx + 1) + "/" + todo.size());
                        }
                    });
                }
                final boolean wasCancelled = cancel.get();
                final int okF = ok, failF = fail;
                final int done = ok + fail;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            dlg.dismiss();
                        } catch (Throwable ignored) {
                        }
                        StringBuilder sb = new StringBuilder();
                        if (wasCancelled && done < todo.size()) {
                            sb.append("已停止：成功 ").append(okF).append(" 个，失败 ").append(failF).append(" 个");
                        } else {
                            sb.append("解密完成：成功 ").append(okF).append(" 个");
                            if (failF > 0) sb.append("，失败 ").append(failF).append(" 个");
                        }
                        sb.append("，保存在 下载/极速音乐/ 对应版本文件夹");
                        if (!failNotes.isEmpty()) sb.append("。失败原因：").append(failNotes.get(0));
                        U.toast(act, sb.toString());
                        if (okF > 0) {
                            try {
                                if (onLibraryChanged != null) onLibraryChanged.run();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                });
            }
        }, "fastmusic-decrypt").start();
    }

    private static String buildOutName(Item it, MusicDecrypt.Result r, String[] dbMeta, String tagTitle, String tagArtist) {
        String stem = titleArtistStem(tagTitle, tagArtist);
        if (stem.isEmpty()) stem = titleArtistStem(r.title, r.artist);
        if (stem.isEmpty() && dbMeta != null && dbMeta.length > 0) {
            stem = titleArtistStem(dbMeta[0], dbMeta.length > 1 ? dbMeta[1] : "");
        }
        if (stem.isEmpty()) {
            stem = MusicDecrypt.sanitizeStem(MusicDecrypt.baseStem(it.file.getName()));
        }
        return stem + "." + r.ext;
    }

    private static String mimeOf(String ext) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.US);
        if (e.equals("flac")) return "audio/flac";
        if (e.equals("wav")) return "audio/wav";
        if (e.equals("ogg")) return "audio/ogg";
        if (e.equals("m4a")) return "audio/mp4";
        return "audio/mpeg";
    }

    private static String uniqueName(String relDir, String name) {
        try {
            File dir = new File(Environment.getExternalStorageDirectory(), relDir);
            if (!new File(dir, name).exists()) return name;
            int dot = name.lastIndexOf('.');
            String stem = dot > 0 ? name.substring(0, dot) : name;
            String ext = dot > 0 ? name.substring(dot) : "";
            for (int i = 1; i < 1000; i++) {
                String n = stem + " (" + i + ")" + ext;
                if (!new File(dir, n).exists()) return n;
            }
        } catch (Throwable ignored) {
        }
        return name;
    }

    /** 把已解密的临时文件落到公共目录：Android 10+ 走 MediaStore（自动进入媒体库），失败回退直接写文件。 */
    private static boolean writeOut(Context app, String relDir, String name, String mime, File tmp) {
        String finalName = uniqueName(relDir, name);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = app.getContentResolver();
            Uri uri = null;
            OutputStream os = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Audio.Media.DISPLAY_NAME, finalName);
                v.put(MediaStore.Audio.Media.MIME_TYPE, mime);
                v.put(MediaStore.Audio.Media.RELATIVE_PATH, relDir + "/");
                v.put(MediaStore.Audio.Media.IS_PENDING, 1);
                uri = cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
                if (uri != null) {
                    os = cr.openOutputStream(uri);
                    if (os == null) throw new IOException("openOutputStream 返回空");
                    copyFile(tmp, os);
                    os.flush();
                    os.close();
                    os = null;
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Audio.Media.IS_PENDING, 0);
                    cr.update(uri, done, null, null);
                    return true;
                }
            } catch (Throwable e) {
                try {
                    if (os != null) os.close();
                } catch (Throwable ignored) {
                }
                if (uri != null) {
                    try {
                        cr.delete(uri, null, null);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        // 回退：直接写公共 Download 目录（需要存储写权限 / 所有文件访问权限）
        try {
            File dir = new File(Environment.getExternalStorageDirectory(), relDir);
            if (!dir.exists() && !dir.mkdirs()) return false;
            File dest = new File(dir, finalName);
            int n = 1;
            while (dest.exists() && n < 1000) {
                int dot = finalName.lastIndexOf('.');
                String alt = dot > 0 ? finalName.substring(0, dot) + " (" + n + ")" + finalName.substring(dot) : finalName + " (" + n + ")";
                dest = new File(dir, alt);
                n++;
            }
            FileOutputStream fo = new FileOutputStream(dest);
            try {
                copyFile(tmp, fo);
                fo.flush();
            } finally {
                try {
                    fo.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                android.media.MediaScannerConnection.scanFile(app, new String[]{dest.getAbsolutePath()}, new String[]{mime}, null);
            } catch (Throwable ignored) {
            }
            return dest.exists() && dest.length() > 0;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void copyFile(File src, OutputStream out) throws IOException {
        InputStream in = new FileInputStream(src);
        try {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
