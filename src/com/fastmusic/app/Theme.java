package com.fastmusic.app;

import android.content.Context;

/**
 * 主题色板：浅色 / 深色两套明暗底 + 一个主题色（色卡选出的强调色）派生整套强调色。
 * 做法沿用极速桌面：色卡 16 色 + 自定义取色，默认浅色 + iOS 蓝。
 */
final class Theme {
    static final int DEFAULT_COLOR = 0xFF007AFF;

    boolean dark;
    int themeColor;
    int text, sub, accent, accent2;
    int panel, panelSolid, card, cardPressed, cardStroke, divider, rowSel, chipBg, chipStroke;
    int scrimTop, scrimMid, scrimBottom;
    int lyricNormal;

    private Theme() {
    }

    static Theme of(Context c) {
        Prefs p = new Prefs(c);
        return of(p.dark(), p.themeColor());
    }

    static Theme of(boolean dark, int color) {
        Theme t = new Theme();
        int tc = color == 0 ? DEFAULT_COLOR : color;
        t.dark = dark;
        t.themeColor = tc;
        t.accent = tc;
        if (!dark) {
            t.text = 0xFF14181F;
            t.sub = 0xFF7A8292;
            t.accent2 = U.mix(tc, 0xFF000000, 0.20f);
            t.panel = 0xEBFFFFFF;
            t.panelSolid = 0xFFF7F8FB;
            t.card = 0xFFFFFFFF;
            t.cardPressed = 0xFFE9EAF0;
            t.cardStroke = 0x14000000;
            t.divider = 0x12000000;
            t.rowSel = U.alpha(tc, 38);
            t.chipBg = U.alpha(tc, 30);
            t.chipStroke = U.alpha(tc, 110);
            t.scrimTop = 0x33F4F7FE;
            t.scrimMid = 0x33F4F7FE;
            t.scrimBottom = 0x66E8EEFA;
            t.lyricNormal = 0xFF39415A;
        } else {
            t.text = 0xFFF2F5FC;
            t.sub = 0xFF8D96AC;
            t.accent2 = U.mix(tc, 0xFFFFFFFF, 0.36f);
            t.panel = 0xE6111622;
            t.panelSolid = 0xFF111622;
            t.card = 0xFF141A26;
            t.cardPressed = 0xFF232B3A;
            t.cardStroke = 0x14FFFFFF;
            t.divider = 0x14FFFFFF;
            t.rowSel = U.alpha(tc, 52);
            t.chipBg = U.alpha(tc, 40);
            t.chipStroke = U.alpha(tc, 110);
            t.scrimTop = 0x99101522;
            t.scrimMid = 0x66101522;
            t.scrimBottom = 0xCC0B0E12;
            t.lyricNormal = 0xFFD5DEF4;
        }
        return t;
    }
}