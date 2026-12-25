package com.fastmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * 播放页歌词：居中滚动 + 直接调用 LyricFx 动效引擎。
 * 默认动效（银河星尘）采用极速桌面 dock 歌词同款手感：
 * - 行切换使用临界阻尼弹簧逐帧插值，不再按固定 360ms 分段跳转；
 * - 透明度 / 字号按与中心的连续距离平滑过渡，行进入与消失没有亮度阶跃；
 * - 播放进度按宿主时钟外推，逐字卡拉OK扫光不抖动。
 */
final class LyricsView extends View {
    interface PositionSource {
        long position();

        boolean playing();
    }

    private final LyricFx.Painter painter = new LyricFx.Painter();
    private Lrc lrc;
    private String raw = "";
    private PositionSource source;
    private long pos;
    private float sizeSp = 20f;
    // 第三十五轮：歌词显示行数（1~20，横屏默认12 / 竖屏默认7）与每行额外行高（1~20dp）
    private int lineCount = 12;
    private float lineHeightDp = 12f;
    private int activeColor = 0xFFFFFFFF;
    private int normalColor = 0xFFC6CFE6;
    private int effect = 0;
    private boolean rainbow = false;
    private boolean karaoke = true;
    private int lastIdx = -1;
    private long idxAt = 0;
    private float anchorFrom = 0f;
    private long lastPosAt = 0;
    private long lastRawPos = -1L;
    private float smoothAnchor = -1f;
    // 丝滑滚动状态：连续行位置 + 缓出时间段（极速桌面 dock 歌词手感）
    private float scrollPos = -1f;
    private float scrollFrom = -1f;
    private long scrollStartAt = 0L;
    private long scrollDur = 560L;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (source != null) {
                long rawPos = source.position();
                boolean pl = source.playing();
                long now = SystemClock.uptimeMillis();
                if (rawPos != lastRawPos || lastPosAt == 0L) {
                    lastRawPos = rawPos;
                    lastPosAt = now;
                    pos = rawPos;
                } else if (pl) {
                    // 播放器位置离散更新时，按宿主时钟最多外推 480ms，避免顿挫
                    long ext = now - lastPosAt;
                    if (ext > 0 && ext < 480) pos = rawPos + ext;
                    else pos = rawPos;
                } else {
                    pos = rawPos;
                }
            }
            invalidate();
            if (isAttachedToWindow()) {
                postDelayed(this, source != null && source.playing() ? 16 : 48);
            }
        }
    };

    LyricsView(Context c) {
        super(c);
        Prefs p = new Prefs(c);
        effect = p.lyricEffect();
        rainbow = p.lyricRainbow();
        karaoke = p.karaoke();
    }

    void setSource(PositionSource s) {
        source = s;
    }

    void setLrc(Lrc l, String rawText) {
        lrc = l;
        raw = rawText == null ? "" : rawText;
        lastIdx = -1;
        smoothAnchor = -1f;
        scrollPos = -1f;
        scrollFrom = -1f;
        scrollStartAt = 0L;
        scrollDur = 560L;
        lastRawPos = -1L;
        lastPosAt = 0L;
        invalidate();
    }

    void setPosition(long p) {
        pos = p;
    }

    void setSizeSp(float v) {
        if (sizeSp != v) {
            sizeSp = v;
            invalidate();
        }
    }

    /** 第三十五轮：设置同时显示的行数（1~20）与每行额外行高（1dp~20dp）。 */
    void setLyricLayout(int lines, float heightDp) {
        int nl = Math.max(1, Math.min(20, lines));
        float nh = Math.max(1f, Math.min(20f, heightDp));
        if (lineCount != nl || lineHeightDp != nh) {
            lineCount = nl;
            lineHeightDp = nh;
            invalidate();
        }
    }

    void setColors(int active, int normal) {
        activeColor = active;
        normalColor = normal;
        invalidate();
    }

    void setRainbow(boolean v) {
        if (rainbow != v) {
            rainbow = v;
            invalidate();
        }
    }

    void setEffect(int e) {
        if (effect != e) {
            effect = e;
            scrollPos = -1f;
            scrollFrom = -1f;
            scrollStartAt = 0L;
            invalidate();
        }
    }

    int effect() {
        return effect;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(ticker);
        post(ticker);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (lrc == null || lrc.isEmpty()) {
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(U.ts(getContext(), 15f));
            paint.setColor(U.alpha(normalColor, 120));
            String msg = raw != null && !raw.isEmpty() ? "歌词解析中…" : "暂无歌词";
            canvas.drawText(msg, w / 2f, h / 2f, paint);
            paint.setTextSize(U.ts(getContext(), 11.5f));
            paint.setColor(U.alpha(normalColor, 70));
            if (raw == null || raw.isEmpty()) {
                canvas.drawText("同目录同名 .lrc 或歌曲内嵌歌词会自动显示", w / 2f, h / 2f + U.dp(getContext(), 24f), paint);
            }
            return;
        }
        long now = SystemClock.uptimeMillis();
        int idx = lrc.indexAt(pos);
        if (idx != lastIdx) {
            anchorFrom = smoothAnchor < 0f ? idx : smoothAnchor;
            if (Math.abs(idx - anchorFrom) > 3.2f) anchorFrom = idx;
            float prev = scrollPos;
            if (prev < -0.5f || Math.abs(idx - prev) > 4.5f) {
                // 首次定位 / 拖动进度条大跳：直接落位，不做跨多行滚动
                scrollPos = idx;
                scrollFrom = idx;
                scrollStartAt = now;
                scrollDur = 1L;
            } else {
                // 相邻歌词切换：从当前连续位置缓出滚动到新句，约 0.5~0.75s，绝不瞬间跳一行
                scrollFrom = prev;
                scrollStartAt = now;
                float distLines = Math.abs(idx - prev);
                scrollDur = Math.round(U.clamp(490f + distLines * 120f, 500f, 780f));
            }
            lastIdx = idx;
            idxAt = now;
        }
        float t = Math.min(1f, (now - idxAt) / 360f);
        float ease = LyricFx.easeOut(t);
        float anchorPos = anchorFrom + (idx - anchorFrom) * ease;
        smoothAnchor = anchorPos;

        // 丝滑切换：对整段歌词列表做连续位置插值（easeOutCubic），当前句/上下句一起滑动
        if (scrollPos < -0.5f) {
            scrollPos = idx;
            scrollFrom = idx;
            scrollStartAt = now;
            scrollDur = 1L;
        } else if (scrollFrom > -0.5f && scrollDur > 0L) {
            float u = U.clamp((now - scrollStartAt) / (float) Math.max(1L, scrollDur), 0f, 1f);
            float omt = 1f - u;
            float eased = 1f - omt * omt * omt;
            scrollPos = scrollFrom + (idx - scrollFrom) * eased;
        }

        float sizePx = U.ts(getContext(), sizeSp);
        boolean hasTr = lrc.hasTranslation();
        // 第三十五轮：行高 = 字体基础高度 + 用户设置的额外行高；总高度超过视图时自动压缩行高与字体
        int nLines = Math.max(1, Math.min(20, lineCount));
        float gapPx = U.dp(getContext(), Math.max(1f, Math.min(20f, lineHeightDp)));
        float baseLineH = sizePx * (hasTr ? 2.55f : 1.25f) + gapPx;
        float maxLineH = Math.max(1f, h / nLines);
        float lineH = baseLineH;
        if (lineH > maxLineH) {
            float scale = maxLineH / lineH;
            lineH = maxLineH;
            sizePx = Math.max(1f, sizePx * scale);
        }
        float cx = w / 2f, cy = h / 2f;
        float maxW = w - U.dp(getContext(), 18f);
        float dens = getResources().getDisplayMetrics().density;

        boolean dockSmooth = effect == 0;
        // 所有歌词动效共用同一条连续滚动轨道：上下句位置/透明度/字号都随 scrollPos 平滑过渡
        float fadeSpan = Math.max(0.5f, nLines / 2f);
        float centerLine = scrollPos;
        int low = Math.max(0, (int) Math.floor(centerLine - fadeSpan - 0.5f));
        int high = Math.min(lrc.lines.size() - 1, (int) Math.ceil(centerLine + fadeSpan + 0.5f));
        for (int i = low; i <= high; i++) {
            int o = i - idx;
            float fpos = i - scrollPos;
            float dist = Math.abs(fpos);
            float fade = U.clamp(1f - dist / fadeSpan, 0f, 1f);
            fade = fade * fade * (3f - 2f * fade); // smoothstep：进入/消失完全连续
            float yy0 = cy + fpos * lineH;
            float ny = Math.abs(yy0 - cy) / (h * 0.50f);
            float edge = U.clamp(1.10f - ny, 0f, 1f);
            int a = (int) (255f * fade * Math.sqrt(edge));
            if (a <= 5) continue;
            // 字号随距中心距离连续变化，不随换句突变
            float focus = U.clamp(1f - dist, 0f, 1f);
            float sz = sizePx * (0.90f + 0.10f * focus);
            float yy = cy + fpos * lineH;
            boolean current = i == idx;
            float progress = current ? lrc.progress(idx, pos) : 1f;
            // 当前歌词超出可用宽度时不缩小字体，改为极速桌面式横向往返滚动（左右留 2dp 边）
            String lineText = lrc.lines.get(i).text == null ? "" : lrc.lines.get(i).text;
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(sz);
            float textW = paint.measureText(lineText);
            boolean scrollingLine = current && textW > maxW;
            float scrollShift = 0f;
            float drawCx = cx;
            float drawMaxW = maxW;
            if (scrollingLine) {
                float overflow = textW - maxW + U.dp(getContext(), 6f);
                float cycle = Math.max(3400f, overflow * 22f);
                float phase = ((now + 400L) % (long) cycle) / cycle;
                scrollShift = (float) ((1.0 - Math.cos(phase * Math.PI * 2.0)) * 0.5) * overflow;
                drawCx = cx - scrollShift;
                drawMaxW = Math.max(textW + U.dp(getContext(), 40f), maxW);
            }
            int save;
            if (dockSmooth) {
                save = canvas.save();
            } else {
                save = painter.transformLine(canvas, effect, o, t, cx, yy, lineH, now);
            }
            boolean clipLine = scrollingLine;
            if (clipLine) {
                canvas.clipRect(cx - maxW / 2f - U.dp(getContext(), 2f), yy - sz * 1.7f,
                        cx + maxW / 2f + U.dp(getContext(), 2f), yy + sz * (hasTr ? 3.2f : 1.9f));
            }
            painter.drawLine(canvas, lineText, drawCx, yy, sz, a, current, rainbow, karaoke,
                    activeColor, normalColor, effect, now, progress, t, o, lineH, drawMaxW, dens, i);
            String tr = lrc.lines.get(i).trans;
            if (hasTr && tr != null && !tr.isEmpty() && a > 18) {
                paint.setTypeface(Typeface.DEFAULT);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(sz); // 译文与原文同字号
                float tw = paint.measureText(tr);
                float trCx = cx;
                float trMax = maxW;
                boolean trScroll = current && tw > maxW;
                if (trScroll) {
                    float over = tw - maxW + U.dp(getContext(), 6f);
                    float cyc = Math.max(3600f, over * 26f);
                    float ph = ((now + 900L) % (long) cyc) / cyc;
                    trCx = cx - (float) ((1.0 - Math.cos(ph * Math.PI * 2.0)) * 0.5) * over;
                    trMax = tw + U.dp(getContext(), 40f);
                    int cs = canvas.save();
                    canvas.clipRect(cx - maxW / 2f - U.dp(getContext(), 2f), yy + sz * 0.72f,
                            cx + maxW / 2f + U.dp(getContext(), 2f), yy + sz * 2.35f);
                    trMax = tw + U.dp(getContext(), 40f);
                    drawTranslation(canvas, tr, trCx, yy, sz, a, current, trMax, activeColor, normalColor);
                    canvas.restoreToCount(cs);
                } else {
                    drawTranslation(canvas, tr, trCx, yy, sz, a, current, trMax, activeColor, normalColor);
                }
            }
            canvas.restoreToCount(save);
        }
    }

    private void drawTranslation(Canvas canvas, String tr, float cx, float yy, float sz, int a,
                                 boolean current, float maxW, int activeColor, int normalColor) {
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(sz); // 与原文同字号，过长时靠横向滚动处理，不缩小
        float tw = paint.measureText(tr);
        int tc = current ? U.mix(activeColor, normalColor, 0.40f) : normalColor;
        paint.setColor(U.alpha(tc, Math.round(a * (current ? 0.92f : 0.78f))));
        canvas.drawText(tr, cx, yy + sz * 1.24f, paint);
    }
}