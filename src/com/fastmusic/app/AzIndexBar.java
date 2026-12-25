package com.fastmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** 列表最右侧的 A-Z 快速索引条：# + A..Z，按下滑动定位首字母并回调；滑动时字母随手指距离动态放大。 */
final class AzIndexBar extends View {
    interface Listener {
        void onLetter(String letter, boolean pressing);
    }

    static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#";
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int colorNormal = 0xFF8D96AC;
    private int colorActive = 0xFF7C9BFF;
    private int active = -1;
    private float touchIdx = -1f;
    private Listener listener;

    AzIndexBar(Context c) {
        super(c);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(Typeface.DEFAULT_BOLD);
        setClickable(true);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setColors(int normal, int activeBg) {
        colorNormal = normal;
        colorActive = activeBg;
        invalidate();
    }

    private int indexAt(float y) {
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (h <= 0) return 0;
        float cell = h / LETTERS.length();
        int i = (int) ((y - getPaddingTop()) / cell);
        if (i < 0) i = 0;
        if (i >= LETTERS.length()) i = LETTERS.length() - 1;
        return i;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;
        int n = LETTERS.length();
        float cell = h / (float) n;
        float base = Math.min(cell * 0.58f, w * 0.62f);
        float fs = base;
        for (int i = 0; i < n; i++) {
            float cy = getPaddingTop() + cell * i + cell / 2f;
            float boost = 0f;
            if (touchIdx >= 0f) {
                float dist = Math.abs(i - touchIdx);
                if (dist < 2.2f) {
                    float k = 1f - dist / 2.2f;
                    boost = k * k;
                }
            }
            txt.setTextSize(base * (1f + 0.68f * boost));
            Paint.FontMetrics fm = txt.getFontMetrics();
            float baseOff = -(fm.ascent + fm.descent) / 2f;
            if (i == active) {
                bg.setColor(colorActive);
                float r = Math.min(cell, w) * (0.40f + 0.14f * boost);
                canvas.drawCircle(w / 2f, cy, r, bg);
                txt.setColor(0xFFFFFFFF);
            } else {
                txt.setColor(U.alpha(colorNormal, Math.round(190 + 65 * boost)));
            }
            canvas.drawText(LETTERS.substring(i, i + 1), w / 2f, cy + baseOff, txt);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            int idx = indexAt(e.getY());
            float h = getHeight() - getPaddingTop() - getPaddingBottom();
            float cell = h > 0 ? h / (float) LETTERS.length() : 1f;
            float ti = (e.getY() - getPaddingTop()) / cell - 0.5f;
            if (ti < 0f) ti = 0f;
            if (ti > LETTERS.length() - 1) ti = LETTERS.length() - 1;
            touchIdx = ti;
            boolean changed = idx != active;
            active = idx;
            invalidate();
            if (changed && listener != null) listener.onLetter(LETTERS.substring(idx, idx + 1), true);
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            active = -1;
            touchIdx = -1f;
            invalidate();
            if (listener != null) listener.onLetter("", false);
            return true;
        }
        return super.onTouchEvent(e);
    }
}