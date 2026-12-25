package com.fastmusic.app;

import java.util.ArrayList;
import java.util.List;

/**
 * 旧版内置在线音源已全部移除。
 * 本类仅保留空的数据结构以兼容旧调用，不再内置、抓取或展示任何第三方音源；
 * 在线播放只使用用户在设置中手动添加并启用的自定义音源（SourceApi.Custom）。
 */
final class LxSourceStore {
    static final class Source {
        String key = "";
        String name = "";
        String maintainer = "";
        String status = "";
        String url = "";
        String accel = "";
        boolean failed = false;
        boolean builtin = true;
        int latency = -1;
    }

    private LxSourceStore() {
    }

    static List<Source> load(Prefs prefs) {
        return new ArrayList<>();
    }

    static List<Source> visible(Prefs prefs) {
        return new ArrayList<>();
    }

    static List<Source> selected(Prefs prefs) {
        return new ArrayList<>();
    }

    static boolean isSelected(Prefs prefs, String key) {
        return false;
    }

    static void setSelected(Prefs prefs, String key, boolean on) {
    }

    static boolean refresh(Prefs prefs) {
        return false;
    }

    static void refreshAndProbe(Prefs prefs) {
    }
}