package com.fastmusic.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import java.util.Random;

/**
 * 顶栏 / 迷你播放条的流动特效背景：圆角卡片底 + 两道沿横向缓缓流动的主题色光带。
 * 性能优化：三条渐变着色器只在组件宽高变化时创建一次，之后每帧只更新平移矩阵局部变换（setLocalMatrix），
 * 不再 30fps 反复 new LinearGradient；描边矩形等对象也复用，降低主界面滑动与刷新时的 CPU / GC 占用。
 */
final class FlowDrawable extends Drawable implements Runnable {
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topShine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frostVeil = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frostGrain = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liquidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static Bitmap noiseBitmap;
    private static BitmapShader noiseShader;
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private final RectF sr = new RectF();
    private final RectF inset = new RectF();
    private final Matrix mat = new Matrix();
    private int baseColor;
    private final int accent, accent2, strokeColor;
    private final float radius;
    private final float strokeW;
    private final float shadowPad;
    private final long t0 = SystemClock.uptimeMillis();
    private boolean running;
    private long lastBeat;
    private int cacheW, cacheH, cacheFrost = -1, cacheLiquid = -1;
    private LinearGradient sh1, sh2, shTop, sh3;
    private int frost, liquid;

    FlowDrawable(int baseColor, int accent, int accent2, float radiusPx, float strokePx, int strokeColor) {
        this(baseColor, accent, accent2, radiusPx, strokePx, strokeColor, 0f, 0, 0);
    }

    FlowDrawable(int baseColor, int accent, int accent2, float radiusPx, float strokePx, int strokeColor,
                 float shadowPadPx) {
        this(baseColor, accent, accent2, radiusPx, strokePx, strokeColor, shadowPadPx, 0, 0);
    }

    FlowDrawable(int baseColor, int accent, int accent2, float radiusPx, float strokePx, int strokeColor,
                 float shadowPadPx, int frostPct, int liquidPct) {
        this.baseColor = baseColor;
        this.accent = accent;
        this.accent2 = accent2;
        this.radius = radiusPx;
        this.strokeW = strokePx;
        this.strokeColor = strokeColor;
        this.shadowPad = Math.max(0f, shadowPadPx);
        this.frost = Math.max(0, Math.min(100, frostPct));
        this.liquid = Math.max(0, Math.min(100, liquidPct));
        base.setStyle(Paint.Style.FILL);
        base.setColor(baseColor);
        band1.setStyle(Paint.Style.FILL);
        band2.setStyle(Paint.Style.FILL);
        topShine.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(strokePx);
        stroke.setColor(strokeColor);
        shadow.setStyle(Paint.Style.FILL);
        shadow.setColor(0xFF000000);
        frostVeil.setStyle(Paint.Style.FILL);
        frostGrain.setStyle(Paint.Style.FILL);
        liquidPaint.setStyle(Paint.Style.FILL);
    }

    /** 主题设置：透明 / 磨砂 / 液态玻璃滑条变化时实时更新所有玻璃面板。 */
    void setGlassStyle(int newBaseColor, int frostPct, int liquidPct) {
        int f = Math.max(0, Math.min(100, frostPct));
        int l = Math.max(0, Math.min(100, liquidPct));
        boolean changed = newBaseColor != baseColor || f != frost || l != liquid;
        baseColor = newBaseColor;
        base.setColor(baseColor);
        frost = f;
        liquid = l;
        if (changed) {
            sh1 = null;
            sh2 = null;
            sh3 = null;
            shTop = null;
            cacheW = -1;
            cacheFrost = -1;
            cacheLiquid = -1;
            invalidateSelf();
        }
    }

    private static void ensureNoise() {
        if (noiseBitmap != null && noiseShader != null) return;
        int n = 72;
        int[] px = new int[n * n];
        Random rnd = new Random(20261225L);
        for (int i = 0; i < px.length; i++) {
            // 细小的白/黑颗粒，叠加在玻璃底上形成磨砂质感
            int a = 10 + rnd.nextInt(52);
            boolean light = rnd.nextBoolean();
            int v = light ? 255 : 20;
            px[i] = (a << 24) | (v << 16) | (v << 8) | v;
        }
        Bitmap b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        BitmapShader sh = new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        noiseBitmap = b;
        noiseShader = sh;
    }

    private void ensureShaders(float w, float h) {
        int iw = Math.round(w), ih = Math.round(h);
        if (sh1 != null && cacheW == iw && cacheH == ih && cacheFrost == frost && cacheLiquid == liquid) return;
        cacheW = iw;
        cacheH = ih;
        cacheFrost = frost;
        cacheLiquid = liquid;
        int a1 = Math.min(210, 70 + Math.round(liquid * 1.25f));
        int a2 = Math.min(190, 56 + Math.round(liquid * 1.10f));
        sh1 = new LinearGradient(0f, 0f, w * 0.75f, h,
                new int[]{0x00FFFFFF, U.alpha(accent, a1), U.alpha(accent, 0), 0x00FFFFFF},
                new float[]{0f, 0.40f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        sh2 = new LinearGradient(0f, 0f, w * 0.65f, h,
                new int[]{0x00FFFFFF, U.alpha(accent2, a2), U.alpha(accent2, 0), 0x00FFFFFF},
                new float[]{0f, 0.42f, 0.60f, 1f}, Shader.TileMode.CLAMP);
        int topA = 0x22 + Math.round(liquid * 0.38f);
        shTop = new LinearGradient(0f, 0f, 0f, h * 0.5f,
                new int[]{U.alpha(0xFFFFFFFF, Math.min(140, topA)), 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        band1.setShader(sh1);
        band2.setShader(sh2);
        topShine.setShader(shTop);
        if (liquid > 0) {
            int la = Math.min(180, Math.round(liquid * 1.7f));
            sh3 = new LinearGradient(0f, 0f, w * 0.34f, h,
                    new int[]{0x00FFFFFF, U.alpha(0xFFFFFFFF, la), 0x66FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.46f, 0.54f, 1f}, Shader.TileMode.CLAMP);
            liquidPaint.setShader(sh3);
        } else {
            sh3 = null;
            liquidPaint.setShader(null);
        }
        if (frost > 0) {
            ensureNoise();
            frostGrain.setShader(noiseShader);
            frostGrain.setAlpha(Math.min(210, Math.round(frost * 1.9f)));
        } else {
            frostGrain.setShader(null);
        }
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        running = visible;
        if (visible) {
            lastBeat = SystemClock.uptimeMillis();
            unscheduleSelf(this);
            scheduleSelf(this, lastBeat + 48);
        } else {
            unscheduleSelf(this);
        }
        return changed;
    }

    @Override
    public void run() {
        if (!running || !isVisible()) return;
        lastBeat = SystemClock.uptimeMillis();
        invalidateSelf();
        // 重新排下一帧：系统偶发丢失回调时可自愈，不会永久卡住；缓慢流动约 20fps 足够顺滑
        scheduleSelf(this, lastBeat + 48);
    }

    @Override
    public void draw(Canvas c) {
        // 自愈：若动画处于运行态但回调长时间未触发（例如侧栏展开/切页/主线程繁忙导致丢帧），
        // 在下次绘制时立即补排定时器，顶栏与播放条的流光不会卡死。
        if (running && isVisible()) {
            long now = SystemClock.uptimeMillis();
            if (now - lastBeat > 120) {
                lastBeat = now;
                unscheduleSelf(this);
                scheduleSelf(this, now + 48);
            }
        }
        RectF r = rect;
        r.set(getBounds());
        if (r.width() <= 0 || r.height() <= 0) return;
        if (shadowPad > 0) r.inset(shadowPad, shadowPad);
        if (r.width() <= 0 || r.height() <= 0) return;
        float rad = Math.min(radius, Math.min(r.width(), r.height()) / 2f);

        // 自绘柔和投影：几层逐渐外扩、向下偏移的半透明圆角矩形，全部落在 shadowPad 留白内
        if (shadowPad > 0) {
            for (int i = 3; i >= 1; i--) {
                float e = shadowPad * 0.30f * i;
                sr.set(r.left - e, r.top - e * 0.45f + shadowPad * 0.10f,
                        r.right + e, r.bottom + e * 0.45f + shadowPad * 0.10f);
                shadow.setAlpha(i == 3 ? 10 : (i == 2 ? 16 : 22));
                c.drawRoundRect(sr, rad + e, rad + e, shadow);
            }
        }

        c.drawRoundRect(r, rad, rad, base);

        clip.reset();
        clip.addRoundRect(r, rad, rad, Path.Direction.CW);
        int s = c.save();
        c.clipPath(clip);
        float w = r.width(), h = r.height();
        ensureShaders(w, h);
        float t = (SystemClock.uptimeMillis() - t0) / 1000f;

        // 光带 1：主题色，从左到右缓缓流动（只更新着色器平移矩阵，绘制整块圆角区域）
        float p1 = (t * 0.135f) % 1.6f - 0.3f;
        float x1 = r.left + w * (p1 * 1.5f - 0.35f);
        mat.setTranslate(x1, r.top);
        sh1.setLocalMatrix(mat);
        c.drawRect(r.left, r.top, r.right, r.bottom, band1);

        // 光带 2：副色，错开半轮
        float p2 = ((t * 0.105f) + 0.55f) % 1.6f - 0.3f;
        float x2 = r.left + w * (p2 * 1.5f - 0.35f);
        mat.setTranslate(x2, r.top);
        sh2.setLocalMatrix(mat);
        c.drawRect(r.left, r.top, r.right, r.bottom, band2);

        // 顶部一道高光（相对坐标固定，无需每帧改矩阵）
        int s3 = c.save();
        c.translate(r.left, r.top);
        c.drawRect(0f, 0f, w, h * 0.5f, topShine);
        c.restoreToCount(s3);

        // 磨砂：在玻璃底上叠加一层乳白/乳暗雾面 + 细颗粒，强度由设置滑条控制（0 保持现状）
        if (frost > 0) {
            frostVeil.setColor(U.alpha(baseColor, Math.min(170, Math.round(frost * 1.25f))));
            c.drawRect(r.left, r.top, r.right, r.bottom, frostVeil);
            c.drawRect(r.left, r.top, r.right, r.bottom, frostGrain);
        }

        // 液态玻璃：一条斜向流动的镜面高光（强度由滑条控制，0 时不绘制）
        if (liquid > 0 && sh3 != null) {
            float p3 = ((t * 0.19f) + 0.20f) % 1.6f - 0.3f;
            float x3 = r.left + w * (p3 * 1.45f - 0.42f);
            mat.setTranslate(x3, r.top);
            sh3.setLocalMatrix(mat);
            c.drawRect(r.left, r.top, r.right, r.bottom, liquidPaint);
        }
        c.restoreToCount(s);

        if (strokeW > 0) {
            inset.set(r.left + strokeW / 2f, r.top + strokeW / 2f,
                    r.right - strokeW / 2f, r.bottom - strokeW / 2f);
            c.drawRoundRect(inset, rad, rad, stroke);
        }
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}