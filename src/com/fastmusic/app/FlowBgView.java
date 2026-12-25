package com.fastmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * 流光溢彩背景：深/浅底 + 多团随主色缓慢漂移的径向光斑（支持 3 色或 4 色）。
 * 性能优化：
 * - 尺寸 / 配色 / 深浅主题不变时，所有 LinearGradient / RadialGradient 只创建一次并缓存，
 *   每帧通过 canvas.translate 移动已缓存的光斑着色器，不再逐帧 new Shader（大幅减少 GC 与绘制对象分配）；
 * - 背景光斑运动速度很慢，帧率限制到约 30fps，降低 GPU 占用。
 */
final class FlowBgView extends View {
    private final Paint base = new Paint();
    private final Paint blob1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blob2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blob3 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blob4 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int c1 = 0xFF3D6BFF;
    private int c2 = 0xFF9B4DFF;
    private int c3 = 0xFF10182E;
    private int c4 = 0xFFFF5FA8;
    private boolean hasFourth = false;
    private boolean dark = true;
    private long t0 = SystemClock.uptimeMillis();
    private boolean anim = true;

    private int cacheW, cacheH;
    private int cacheC1, cacheC2, cacheC3, cacheC4;
    private boolean cacheFourth, cacheDark, cacheValid;
    private float r1, r2, r3, r4;
    // 第三十二轮：流光背景先画到 1/4 分辨率的离屏位图再放大铺满，渐变填充像素降到 1/16，避免主线程繁忙时流光卡顿
    private Bitmap layer;
    private Canvas layerCanvas;
    private final Paint blit = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dstRect = new Rect();
    private int layerW, layerH;

    FlowBgView(Context c) {
        super(c);
    }

    void setPalette(int[] p) {
        if (p == null || p.length < 3) p = PaletteUtil.DEFAULT;
        c1 = p[0];
        c2 = p[1];
        c3 = p[2];
        hasFourth = p.length >= 4;
        if (hasFourth) c4 = p[3];
        cacheValid = false;
        invalidate();
    }

    void setDark(boolean d) {
        if (dark != d) {
            dark = d;
            cacheValid = false;
            invalidate();
        }
    }

    void setAnimate(boolean a) {
        anim = a;
        if (a) {
            t0 = SystemClock.uptimeMillis();
            invalidate();
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (anim) postInvalidateOnAnimation();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (anim && visibility == VISIBLE) postInvalidateOnAnimation();
    }

    private void ensureShaders(int w, int h) {
        if (cacheValid && cacheW == w && cacheH == h && cacheDark == dark && cacheFourth == hasFourth
                && cacheC1 == c1 && cacheC2 == c2 && cacheC3 == c3 && cacheC4 == c4) return;
        cacheValid = true;
        cacheW = w;
        cacheH = h;
        cacheDark = dark;
        cacheFourth = hasFourth;
        cacheC1 = c1;
        cacheC2 = c2;
        cacheC3 = c3;
        cacheC4 = c4;

        if (dark) {
            base.setShader(new LinearGradient(0, 0, w * 0.7f, h,
                    new int[]{U.mix(c3, 0xFF000000, 0.35f), c3, U.mix(c2, c3, 0.62f)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        } else {
            base.setShader(new LinearGradient(0, 0, w * 0.4f, h,
                    new int[]{0xFFF8FAFF, 0xFFEEF3FF, 0xFFE7EDFB},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }

        float maxR = Math.max(w, h);
        r1 = maxR * 0.60f;
        r2 = maxR * 0.66f;
        r3 = maxR * 0.44f;
        r4 = maxR * 0.40f;
        blob1.setShader(blobShader(c1, r1, dark ? 168 : 118));
        blob2.setShader(blobShader(c2, r2, dark ? 152 : 112));
        blob3.setShader(blobShader(U.mix(c1, 0xFFFFFFFF, 0.30f), r3, dark ? 84 : 96));
        if (hasFourth) blob4.setShader(blobShader(c4, r4, dark ? 110 : 92));
    }

    private static Shader blobShader(int color, float radius, int alpha) {
        return new RadialGradient(0f, 0f, radius,
                new int[]{U.alpha(color, alpha), U.alpha(color, alpha * 55 / 100), U.alpha(color, 0)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    }

    private void drawBlob(Canvas c, Paint p, float radius, float cx, float cy) {
        int save = c.save();
        c.translate(cx, cy);
        c.drawCircle(0f, 0f, radius, p);
        c.restoreToCount(save);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        ensureShaders(w, h);
        int lw = Math.max(1, w / 4), lh = Math.max(1, h / 4);
        if (layer == null || layerW != lw || layerH != lh) {
            if (layer != null && !layer.isRecycled()) layer.recycle();
            layer = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888);
            layerCanvas = new Canvas(layer);
            layerW = lw;
            layerH = lh;
        }
        Canvas c = layerCanvas;
        c.save();
        c.scale(lw / (float) w, lh / (float) h);
        c.drawRect(0, 0, w, h, base);
        float t = (SystemClock.uptimeMillis() - t0) / 1000f;
        drawBlob(c, blob1, r1,
                w * (0.18f + 0.06f * (float) Math.sin(t * 0.21f)),
                h * (0.24f + 0.05f * (float) Math.cos(t * 0.17f)));
        drawBlob(c, blob2, r2,
                w * (0.82f + 0.05f * (float) Math.cos(t * 0.19f)),
                h * (0.74f + 0.06f * (float) Math.sin(t * 0.23f)));
        drawBlob(c, blob3, r3,
                w * (0.52f + 0.09f * (float) Math.sin(t * 0.13f + 1.3f)),
                h * (0.10f + 0.06f * (float) Math.cos(t * 0.11f)));
        if (hasFourth) {
            drawBlob(c, blob4, r4,
                    w * (0.70f + 0.10f * (float) Math.sin(t * 0.16f + 2.1f)),
                    h * (0.42f + 0.12f * (float) Math.cos(t * 0.14f + 0.6f)));
        }
        c.restore();
        dstRect.set(0, 0, w, h);
        canvas.drawBitmap(layer, null, dstRect, blit);
        // 仅保留柔和径向光斑流动（已移除竖直扫光高光条，避免背景出现白色竖条）
        // 光斑移动很慢：约 20fps，降低主线程/GPU 占用
        if (anim && isAttachedToWindow() && getVisibility() == VISIBLE) postInvalidateDelayed(48);
    }
}