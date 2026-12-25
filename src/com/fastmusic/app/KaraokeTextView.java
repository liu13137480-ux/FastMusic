package com.fastmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.Layout;
import android.text.TextPaint;
import android.widget.TextView;

/**
 * 迷你播放条歌词：支持卡拉 OK 逐字扫光（从左到右随歌曲进度着色）与彩虹字体。
 * 参考极速桌面 KaraokeLayer 的固定 30fps ticker：不再只靠单次 postInvalidateOnAnimation
 * 自驱动，避免父布局/系统节流时彩虹色相停住不动；彩虹开启时仍按卡拉 OK 进度裁剪，
 * 未唱部分保留底字、已唱部分叠加彩虹渐变。
 */
final class KaraokeTextView extends TextView {
    private static final long FRAME_MS = 33L;

    private boolean karaokeOn;
    private boolean animating;
    private float from, to;
    private float animStart;
    private long animDurMs = 460L;
    private int karaokeColor = 0xFF2F6BFF;
    private boolean rainbow;
    private boolean ticking;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            ticking = false;
            if (!isAttachedToWindow()) return;
            if (rainbow || karaokeOn || animating) {
                invalidate();
                startTicker();
            }
        }
    };

    KaraokeTextView(Context c) {
        super(c);
        setWillNotDraw(false);
    }

    private void startTicker() {
        if (ticking || !isAttachedToWindow()) return;
        ticking = true;
        postDelayed(tick, FRAME_MS);
    }

    private void stopTicker() {
        ticking = false;
        removeCallbacks(tick);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (rainbow || karaokeOn || animating) startTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicker();
        super.onDetachedFromWindow();
    }

    void setRainbow(boolean on) {
        if (rainbow != on) {
            rainbow = on;
            if (rainbow) {
                startTicker();
            } else if (!karaokeOn && !animating) {
                stopTicker();
            }
            invalidate();
        } else if (on) {
            startTicker();
        }
    }

    void setKaraokeColor(int color) {
        karaokeColor = color;
        if (rainbow) invalidate();
    }

    void clearKaraoke() {
        if (!karaokeOn && !animating) return;
        karaokeOn = false;
        animating = false;
        from = to = 0f;
        if (!rainbow) stopTicker();
        invalidate();
    }

    /** progress &lt; 0 表示关闭扫光；0..1 为当前句进度。 */
    void setKaraokeProgress(float progress) {
        if (progress < 0f) {
            clearKaraoke();
            return;
        }
        float p = Math.max(0f, Math.min(1f, progress));
        long now = SystemClock.uptimeMillis();
        float shown;
        if (!karaokeOn) {
            karaokeOn = true;
            from = 0f;
            to = 0f;
            animating = false;
            shown = 0f;
        } else {
            shown = currentShown(now);
        }
        // 跳转/新句/偏差较大时直接对齐，避免长距离倒扫
        if (p < shown - 0.06f || p - shown > 0.45f) {
            from = p;
            to = p;
            animating = false;
        } else if (Math.abs(p - shown) > 0.0005f) {
            from = shown;
            to = p;
            animStart = now;
            animating = true;
        } else {
            animating = false;
        }
        startTicker();
        invalidate();
    }

    private float currentShown(long now) {
        if (!animating) return to;
        float t = animDurMs <= 0 ? 1f : Math.min(1f, Math.max(0f, (now - animStart) / animDurMs));
        return from + (to - from) * t;
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        super.setText(text, type);
        from = to = 0f;
        animating = false;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // 1) 原生绘制底字（未唱/未彩虹状态）
        super.onDraw(canvas);

        float[] span = textSpan();
        float left = span[0];
        float width = span[1];
        if (width <= 0f || getHeight() <= 0) return;

        if (rainbow) {
            float prog = karaokeOn ? currentShown(SystemClock.uptimeMillis()) : 1f;
            if (prog > 0f) {
                int save = canvas.save();
                canvas.clipRect(left, 0f, left + width * prog, getHeight());
                drawRainbowOverlay(canvas, left, width);
                canvas.restoreToCount(save);
            }
            startTicker();
            return;
        }

        if (!karaokeOn) return;
        float prog = currentShown(SystemClock.uptimeMillis());
        if (prog > 0f) {
            // 2) 临时切换画笔颜色，按进度裁剪叠加一层主题色文字
            // 裁剪范围按文字实际左右边界计算（居中短句时不能按整个 View 宽度算）
            int orig = getCurrentTextColor();
            setTextColor(karaokeColor);
            int save = canvas.save();
            canvas.clipRect(left, 0f, left + width * prog, getHeight());
            super.onDraw(canvas);
            canvas.restoreToCount(save);
            setTextColor(orig);
        }
        if (animating) startTicker();
    }

    /** 当前文字实际占用的 x 起点和宽度。 */
    private float[] textSpan() {
        float left = 0f;
        float width = getWidth();
        Layout layout = getLayout();
        if (layout != null && layout.getLineCount() > 0) {
            left = getTotalPaddingLeft() + layout.getLineLeft(0);
            width = layout.getLineWidth(0);
        }
        return new float[]{left, width};
    }

    private void drawRainbowOverlay(Canvas canvas, float left, float width) {
        if (width <= 0f || getHeight() <= 0) return;
        long now = SystemClock.uptimeMillis();
        float base = (now * 0.09f) % 360f;
        int[] cols = new int[7];
        for (int i = 0; i < 7; i++) {
            cols[i] = Color.HSVToColor(new float[]{(base + i * 51f) % 360f, 0.82f, 1f});
        }
        TextPaint tp = getPaint();
        Shader oldShader = tp.getShader();
        int oldColor = getCurrentTextColor();
        tp.setShader(new LinearGradient(left, 0f, left + width, 0f, cols, null,
                Shader.TileMode.CLAMP));
        tp.setColor(0xFFFFFFFF);
        super.onDraw(canvas);
        tp.setShader(oldShader);
        tp.setColor(oldColor);
    }
}