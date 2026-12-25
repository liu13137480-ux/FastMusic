package com.fastmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 通用小工具：dp 换算、颜色混合、圆角矩形、文本格式化。 */
final class U {
    /** 收藏红心统一深红色，避免各页面出现浅红/深红不一致。 */
    static final int HEART_RED = 0xFFD32F2F;

    private U() {
    }

    static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    static int dpi(Context c, float v) {
        return Math.round(dp(c, v));
    }

    static float sp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().scaledDensity;
    }

    /** 文本尺寸：低 dpi 车机屏自动放大（sp 在 density=1 时太小）。 */
    static float ts(Context c, float spValue) {
        float dens = c.getResources().getDisplayMetrics().density;
        float scaled = c.getResources().getDisplayMetrics().scaledDensity;
        return spValue * scaled * (dens < 1.25f ? 1.45f : 1f);
    }

    static int mix(int a, int b, float t) {
        float u = Math.max(0f, Math.min(1f, t));
        int ar = (a >> 24) & 0xFF, rr = (a >> 16) & 0xFF, gr = (a >> 8) & 0xFF, br = a & 0xFF;
        int ab = (b >> 24) & 0xFF, rb = (b >> 16) & 0xFF, gb = (b >> 8) & 0xFF, bb = b & 0xFF;
        int oa = (int) (ar + (ab - ar) * u);
        int or = (int) (rr + (rb - rr) * u);
        int og = (int) (gr + (gb - gr) * u);
        int ob = (int) (br + (bb - br) * u);
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }

    static int alpha(int c, int a) {
        return (c & 0x00FFFFFF) | ((Math.max(0, Math.min(255, a))) << 24);
    }

    static int withAlpha(int c, float f) {
        return alpha(c, (int) (((c >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, f))));
    }

    static void rr(Canvas c, RectF r, float rad, Paint p) {
        c.drawRoundRect(r, rad, rad, p);
    }

    static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    static GradientDrawable roundBg(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radiusPx);
        g.setColor(color);
        return g;
    }

    static GradientDrawable roundBg(int color, float radiusPx, int strokeColor, float strokePx) {
        GradientDrawable g = roundBg(color, radiusPx);
        g.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        return g;
    }

    static GradientDrawable gradientRoundBg(int[] colors, float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable oval(int color, float radiusPx, int strokeColor, float strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (strokePx > 0) g.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        return g;
    }

    /** 给任意 View 加圆角裁剪（API 21+ Outline 方案；4.4 上跳过裁剪，圆角背景仍生效）。 */
    static void roundClip(final View v, final float radiusPx) {
        Compat.roundClip(v, radiusPx);
    }

    /** 阴影：API 21+ 生效，低版本忽略。 */
    static void elev(final View v, final float px) {
        Compat.elev(v, px);
    }

    static String mmss(long ms) {
        if (ms < 0) ms = 0;
        long total = ms / 1000L;
        long m = total / 60L;
        long s = total % 60L;
        return String.format(java.util.Locale.US, "%d:%02d", m, s);
    }

    static int statusBarHeight(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : 0;
    }

    static int navBarHeight(Context c) {
        int id = c.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : 0;
    }

    static boolean isLandscape(Context c) {
        return c.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    static float max(float a, float b) {
        return a > b ? a : b;
    }

    /**
     * 应用风格提示：深色玻璃胶囊 + 主题色描边 + 左侧主题色圆点，替代系统原生 Toast。
     * 屏幕底部统一上移避开迷你播放条与播放页控制栏。
     */
    static void toast(Context ctx, CharSequence msg) {
        if (ctx == null || msg == null || msg.length() == 0) return;
        try {
            int accent = 0xFF4F8CFF;
            try {
                accent = new Prefs(ctx).themeColor();
            } catch (Throwable ignored) {
            }
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            int padH = dpi(ctx, 16), padV = dpi(ctx, 10);
            box.setPadding(padH, padV, padH, padV);
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xF21B2233, 0xF2131926});
            bg.setCornerRadius(dp(ctx, 24));
            bg.setStroke(Math.max(2, dpi(ctx, 1)), alpha(accent, 190));
            box.setBackground(bg);
            if (Build.VERSION.SDK_INT >= 21) {
                box.setElevation(dp(ctx, 10));
            }
            View dot = new View(ctx);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(accent);
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dpi(ctx, 8), dpi(ctx, 8));
            dlp.rightMargin = dpi(ctx, 9);
            box.addView(dot, dlp);
            TextView tv = new TextView(ctx);
            tv.setText(msg);
            tv.setTextColor(0xFFF4F7FF);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ts(ctx, 13.2f));
            tv.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            tv.setSingleLine(false);
            tv.setMaxLines(3);
            tv.setLineSpacing(0f, 1.15f);
            box.addView(tv);
            Toast t = new Toast(ctx);
            t.setView(box);
            t.setDuration(msg.length() > 18 ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
            t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dpi(ctx, 104));
            t.show();
        } catch (Throwable e) {
            try {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        }
    }

    static int safeColor(int c) {
        return (c & 0x00FFFFFF) | 0xFF000000;
    }

    static float lum(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
    }

    // ---------- A-Z 索引：取标题首字母（中文用系统 ICU 转拼音首字母，需 API 29+） ----------
    static String initialOf(String title) {
        if (title == null) return "#";
        String t = title.trim();
        if (t.isEmpty()) return "#";
        char c = Character.toUpperCase(t.charAt(0));
        if (c >= 'A' && c <= 'Z') return String.valueOf(c);
        if (c >= '0' && c <= '9') return "#";
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                String r = Pinyin.initial(t);
                if (r != null) return r;
            } catch (Throwable ignored) {
            }
        }
        return "#";
    }

    /** 极速桌面同款跑马灯：单行、无限循环滚动，超出宽度时文字自动横向滚动（歌名 / 歌手 / 歌词通用）。 */
    static void marquee(TextView t) {
        if (t == null) return;
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        t.setMarqueeRepeatLimit(-1);
        t.setHorizontallyScrolling(true);
        t.setSelected(true);
    }
}