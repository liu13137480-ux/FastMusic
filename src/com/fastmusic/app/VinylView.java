package com.fastmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 圆形旋转封面（播放页 / 迷你播放条共用）：
 * - 有专辑图：整圆专辑图，播放时 8 秒一圈缓慢旋转，暂停冻结；
 * - 没有专辑图（未播放 / 无封面）：黑胶唱片占位（黑底盘 + 同心纹路 + 主题色圆形标签 + 主轴孔，无白色音符）；
 * - 播放页支持点击（不移动手指）暂停/继续，以及按住绕圆心拖动旋转调进度；
 * - 旋转使用显示帧回调 + 纳秒时钟按真实帧间隔累加角度，避免固定 33ms 定时器与屏幕刷新不同步造成的抖动。
 */
final class VinylView extends View implements Runnable {
    private static final float SPIN_MS_PER_TURN = 8000f;

    interface OnRotateListener {
        void onRotateStart();

        void onRotate(float deltaDeg);

        void onRotateEnd();
    }

    private OnRotateListener rotateListener;
    private boolean touching;
    private boolean dragging;
    private float downX, downY;
    private float lastTouchAngle;
    private final int touchSlop;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Path flag = new Path();
    private final Path clipCircle = new Path();

    private Bitmap cover;
    private boolean playing;
    private boolean attached;
    private boolean scheduled;
    private float angle;
    private long lastNanos;
    private int accent = 0xFF007AFF;
    private int ringColor = 0x33171C2B;
    private float density = 1f;

    VinylView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        touchSlop = Math.max(ViewConfiguration.get(c).getScaledTouchSlop(), Math.round(density * 6f));
        fill.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        bmp.setFilterBitmap(true);
        bmp.setDither(true);
    }

    void setAccent(int color) {
        accent = color;
        invalidate();
    }

    void setRingColor(int color) {
        ringColor = color;
        invalidate();
    }

    void setCover(Bitmap b) {
        cover = b;
        invalidate();
    }

    void setPlaying(boolean p) {
        if (playing == p) return;
        playing = p;
        lastNanos = System.nanoTime();
        if (playing) schedule();
        else {
            removeCallbacks(this);
            scheduled = false;
        }
        invalidate();
    }

    void setRotateListener(OnRotateListener l) {
        rotateListener = l;
    }

    private float angleOf(float x, float y) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        return (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
    }

    private void schedule() {
        if (playing && attached && !scheduled) {
            scheduled = true;
            postOnAnimation(this);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (rotateListener == null) return super.onTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                touching = true;
                dragging = false;
                lastTouchAngle = angleOf(downX, downY);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!touching) return true;
                if (!dragging) {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (dx * dx + dy * dy <= (float) touchSlop * touchSlop) return true;
                    dragging = true;
                    lastTouchAngle = angleOf(downX, downY);
                    rotateListener.onRotateStart();
                }
                float a = angleOf(ev.getX(), ev.getY());
                float delta = a - lastTouchAngle;
                while (delta > 180f) delta -= 360f;
                while (delta < -180f) delta += 360f;
                lastTouchAngle = a;
                if (Math.abs(delta) > 0.001f) {
                    angle = (angle + delta + 360f) % 360f;
                    invalidate();
                    rotateListener.onRotate(delta);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!touching) return true;
                touching = false;
                lastNanos = System.nanoTime();
                if (dragging) {
                    dragging = false;
                    rotateListener.onRotateEnd();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    performClick();
                }
                return true;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        lastNanos = System.nanoTime();
        if (playing) schedule();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        scheduled = false;
        removeCallbacks(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void run() {
        scheduled = false;
        if (!playing || !attached) return;
        long now = System.nanoTime();
        if (lastNanos == 0L) lastNanos = now;
        float dtSec = (now - lastNanos) / 1_000_000_000f;
        lastNanos = now;
        // 限制单帧步进，卡顿恢复后不会突然跳转一大段角度
        if (!touching && dtSec > 0f) {
            if (dtSec > 0.08f) dtSec = 0.08f;
            angle = (angle + dtSec * 360f / (SPIN_MS_PER_TURN / 1000f)) % 360f;
            invalidate();
        }
        schedule();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        if (s <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        float r = s / 2f - Math.max(1f, density);
        if (r <= 0) return;
        clipCircle.reset();
        clipCircle.addCircle(cx, cy, r, Path.Direction.CW);

        if (cover != null) {
            // 圆形封面（居中裁成正方形）
            int bw = cover.getWidth(), bh = cover.getHeight();
            int side = Math.min(bw, bh);
            int sx = (bw - side) / 2, sy = (bh - side) / 2;
            src.set(sx, sy, sx + side, sy + side);

            int save = c.save();
            c.clipPath(clipCircle);
            c.rotate(angle, cx, cy);
            dst.set(cx - r, cy - r, cx + r, cy + r);
            c.drawBitmap(cover, src, dst, bmp);
            c.restoreToCount(save);

            // 细描边让圆形边界干净（不随图旋转）
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(density * 0.9f, 1f));
            line.setColor(ringColor);
            c.drawCircle(cx, cy, r - line.getStrokeWidth() / 2f, line);
            line.setStyle(Paint.Style.FILL);
        } else {
            // 黑胶唱片占位（旋转时整个盘面（含纹理/标签）一起转）
            int save = c.save();
            c.clipPath(clipCircle);
            c.translate(cx, cy);
            c.rotate(angle);

            fill.setColor(0xFF141414);
            c.drawCircle(0, 0, r, fill);
            // 纹路
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(density * 0.7f, r * 0.022f));
            line.setColor(0xFF343434);
            c.drawCircle(0, 0, r * 0.84f, line);
            c.drawCircle(0, 0, r * 0.72f, line);
            c.drawCircle(0, 0, r * 0.60f, line);
            // 中心标签（不再绘制白色音符，纯色标签 + 主轴孔）
            float lr = r * 0.50f;
            fill.setColor(accent);
            c.drawCircle(0, 0, lr, fill);
            // 外圈装饰细环
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(density, r * 0.018f));
            line.setColor(U.alpha(0xFFFFFFFF, 70));
            c.drawCircle(0, 0, lr * 0.78f, line);
            // 主轴孔
            fill.setColor(0xFF141414);
            c.drawCircle(0, 0, Math.max(density * 1.5f, r * 0.06f), fill);
            c.restoreToCount(save);

            // 外圈细描边
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(density * 0.9f, 1f));
            line.setColor(ringColor);
            c.drawCircle(cx, cy, r - line.getStrokeWidth() / 2f, line);
            line.setStyle(Paint.Style.FILL);
        }
    }
}