package com.fastmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** 迷你播放条上的细进度线（圆头，按父容器宽度收敛，不再越界）。 */
final class ProgressLine extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float frac;

    ProgressLine(Context c) {
        super(c);
        track.setColor(0x26FFFFFF);
        fill.setColor(0xFFFFFFFF);
    }

    void setFraction(float f) {
        f = U.clamp(f, 0f, 1f);
        if (Math.abs(f - frac) > 0.0005f) {
            frac = f;
            invalidate();
        }
    }

    void setFillColor(int color) {
        fill.setColor(color);
        invalidate();
    }

    void setTrackColor(int color) {
        track.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h / 2f;
        canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, track);
        float fw = w * frac;
        if (fw > 0.5f) {
            float drawW = Math.max(fw, h);
            canvas.drawRoundRect(new RectF(0, 0, Math.min(w, drawW), h), r, r, fill);
        }
    }
}