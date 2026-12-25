package com.fastmusic.app;

import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * 歌词动效绘制引擎：悬浮歌词与设置页预览共用同一套渲染。
 * 全部动效保持清晰锐利（不使用阴影/模糊叠画），当前实现 8 种：
 * 银河星尘 / 丝滑上推 / 3D翻页 / 立体旋转 / 弹性逐字 / 波浪逐字 / 逐字聚光 / 激光扫光。
 */
public final class LyricFx {

    public static final int COUNT = 8;
    public static final int COLS = 3;

    public static final String[] NAMES = {
            "银河星尘", "丝滑上推", "3D翻页",
            "立体旋转", "弹性逐字", "波浪逐字",
            "逐字聚光", "激光扫光"
    };

    /** 银河星尘背景专用彩色星点色板（独立于歌词字体颜色）。 */
    private static final int[] STAR_PALETTE = {
            0xFFFFFFFF, 0xFF7FE7FF, 0xFFFF8AD8, 0xFFFFE066,
            0xFFB39DFF, 0xFF7CFFB2, 0xFFFFB86B, 0xFF8FB8FF
    };

    private LyricFx() {
    }

    /** 每帧绘制用的复用画笔/矩阵，避免 60fps 下反复分配。 */
    public static final class Painter {
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint aux = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Camera cam = new Camera();
        final Matrix mat = new Matrix();
        final float[] cw = new float[512];
        float totalW;
        int n;
        // 激光扫光第二条（反弹激光）的连续运动状态
        private long laserLastNow;
        private float laserBx;
        private float laserDir;
        private int laserLine = -1;
        private float laserLastP = -1f;
        private long laserHitAt;

        public Painter() {
            fill.setTypeface(Typeface.DEFAULT_BOLD);
            stroke.setTypeface(Typeface.DEFAULT_BOLD);
            stroke.setStyle(Paint.Style.STROKE);
        }

        void layout(String text, float size) {
            fill.setTextSize(size);
            n = Math.min(text.length(), cw.length);
            float w = 0f;
            for (int i = 0; i < n; i++) {
                float x = fill.measureText(text, i, i + 1);
                cw[i] = x;
                w += x;
            }
            totalW = w;
        }

        /** 计算一行文字实际绘制宽度（超过 maxW 时按字号自适应缩放后等于 maxW）。 */
        public float lineTextWidth(String text, float sizePx, float maxW) {
            if (text == null || text.isEmpty()) return 0f;
            layout(text, sizePx);
            if (totalW > maxW && maxW > 0f && totalW > 0f) return maxW;
            return totalW;
        }

        /**
         * 计算指定字符在该行中的中心坐标（与 drawLine 的字号自适应缩放一致）。
         * out[0]=中心 x，out[1]=中心 y，out[2]=实际字号 px。
         */
        public void charPos(String text, float sizePx, float maxW, float cx, float cy, int index,
                            float[] out) {
            if (text == null || text.isEmpty() || out == null || out.length < 3) return;
            layout(text, sizePx);
            float s = 1f;
            if (totalW > maxW && maxW > 0f && totalW > 0f) s = maxW / totalW;
            float startX = cx - totalW * s / 2f;
            int lim = Math.min(Math.max(0, index), n - 1);
            float x = startX;
            for (int i = 0; i < lim; i++) x += cw[i] * s;
            out[0] = x + cw[lim] * s / 2f;
            out[1] = cy;
            out[2] = sizePx * s;
        }

        /**
         * 绘制一行。o = 相对当前行的偏移，t = 当前换行过渡进度 0~1。
         * karaoke 开启时，当前句未唱部分会以准备色覆盖，形成由左向右的卡拉OK扫光。
         */
        public void drawLine(Canvas c, String text, float cx, float cy, float sizePx,
                             int alpha, boolean current, boolean rainbow, boolean karaoke,
                             int activeColor, int normalColor, int effect,
                             long now, float progress, float t, int o,
                             float lineH, float maxW, float dens, int lineIndex) {
            if (text == null || text.isEmpty() || alpha <= 0) return;
            activeColor |= 0xFF000000;
            normalColor |= 0xFF000000;
            fill.setShader(null);
            fill.clearShadowLayer();
            fill.setStyle(Paint.Style.FILL);
            stroke.clearShadowLayer();
            aux.clearShadowLayer();
            aux.setShader(null);
            layout(text, sizePx);
            if (totalW > maxW && maxW > 0f && totalW > 0f) {
                sizePx = sizePx * maxW / totalW;
                layout(text, sizePx);
            }
            Paint.FontMetrics fm = fill.getFontMetrics();
            float baseline = cy - (fm.ascent + fm.descent) / 2f;
            float startX = cx - totalW / 2f;
            float span = Math.max(1f, totalW);

            // 第十八轮「彩虹字体」：整行所有字都是彩虹色（逐字渐变、随节奏流动），
            // 不再受卡拉OK进度压暗/覆盖，也不区分当前句与准备句；卡拉OK开关独立保留。
            if (rainbow) {
                // 彩虹字体同样保留卡拉OK逐字扫光（参考极速桌面 KaraokeLayer 的画法）：
                // 未唱部分整行画压暗彩虹，已唱部分按进度裁剪叠加高亮彩虹。
                if (!current || !karaoke || progress >= 0.995f) {
                    drawSolid(c, text, startX, baseline, alpha, activeColor, true, now, n);
                    return;
                }
                fill.setStyle(Paint.Style.FILL);
                fill.setShader(null);
                fill.clearShadowLayer();
                fill.setAlpha(clamp(alpha));
                float rx = startX;
                for (int i = 0; i < n; i++) {
                    float hue = (now * 0.06f + i * (320f / Math.max(1, n))) % 360f;
                    if (hue < 0f) hue += 360f;
                    fill.setColor(Color.HSVToColor(new float[]{hue, 0.72f, 0.32f}));
                    c.drawText(text, i, i + 1, rx, baseline, fill);
                    rx += cw[i];
                }
                fill.setAlpha(255);
                float rp = clamp01(progress);
                if (rp > 0f) {
                    int rsv = c.save();
                    c.clipRect(startX, cy - lineH * 1.1f, startX + span * rp, cy + lineH * 1.1f);
                    drawSolid(c, text, startX, baseline, alpha, activeColor, true, now, n);
                    c.restoreToCount(rsv);
                }
                return;
            }

            if (!current) {
                // 非当前行统一清晰实色，不做任何模糊/阴影
                drawSolid(c, text, startX, baseline, alpha, normalColor, rainbow, now, n);
                return;
            }

            switch (effect) {
                case 0: { // 银河星尘：先画丰富星尘背景，再画清晰实色字（无渐变）
                    drawStardust(c, startX, span, cy, lineH, alpha, activeColor, now,
                            dens, lineIndex, rainbow);
                    drawSolid(c, text, startX, baseline, alpha, activeColor, rainbow, now, n);
                    break;
                }
                case 1: { // 丝滑上推：弹簧位移（transformLine），清晰实色
                    drawSolid(c, text, startX, baseline, alpha, activeColor, rainbow, now, n);
                    break;
                }
                case 2: { // 3D 翻页：持续翻页（transformLine），清晰实色
                    drawSolid(c, text, startX, baseline, alpha, activeColor, rainbow, now, n);
                    break;
                }
                case 3: { // 立体旋转：持续旋转（transformLine），清晰纵向渐变
                    if (rainbow) {
                        drawSolid(c, text, startX, baseline, alpha, activeColor, true, now, n);
                    } else {
                        LinearGradient lg = new LinearGradient(0f, cy - lineH * 0.55f,
                                0f, cy + lineH * 0.55f,
                                new int[]{mix(activeColor, 0xFFFFFFFF, 0.30f), activeColor,
                                        shiftHue(activeColor, -16f)},
                                null, Shader.TileMode.CLAMP);
                        drawGradient(c, text, startX, baseline, alpha, lg);
                    }
                    break;
                }
                case 4: { // 弹性逐字：唱到的字阻尼弹跳，清晰实色
                    float sung = progress * n;
                    float x = startX;
                    for (int i = 0; i < n; i++) {
                        float local = sung - i;
                        float dy = 0f, sc = 1f;
                        boolean lit = local > 0f;
                        if (lit) {
                            float e = (float) Math.exp(-local * 2.6f) * (float) Math.sin(local * 7.2f);
                            dy = -e * lineH * 0.36f;
                            sc = 1f + 0.10f * e;
                        }
                        int ca = rainbow ? alpha : (lit ? alpha : (int) (alpha * 0.72f));
                        int col = lit ? activeColor : normalColor;
                        drawCharStyled(c, text, i, x, baseline, sizePx, sc, dy, 0f,
                                ca, col, rainbow, rainbow && !lit, now);
                        x += cw[i];
                    }
                    break;
                }
                case 5: { // 波浪逐字：整行按正弦起伏（清晰基准效果）
                    float sung = progress * n;
                    float x = startX;
                    for (int i = 0; i < n; i++) {
                        float wave = (float) Math.sin(now * 0.0046f - i * 0.55f + lineIndex * 0.9f);
                        float dy = wave * lineH * 0.16f;
                        boolean lit = sung > i;
                        int ca = rainbow ? alpha : (lit ? alpha : (int) (alpha * 0.72f));
                        int col = lit ? activeColor : normalColor;
                        drawCharStyled(c, text, i, x, baseline, sizePx, 1f, dy, 0f,
                                ca, col, rainbow, rainbow && !lit, now);
                        x += cw[i];
                    }
                    break;
                }
                case 6: { // 逐字聚光：整行分段批量绘制（最多 3 次 drawText），聚光字平滑脉冲放大
                    float sung = progress * n;
                    int spot = (int) Math.floor(sung);
                    if (spot < 0) spot = 0;
                    if (spot > n - 1) spot = n - 1;
                    float local = clamp01(sung - spot);
                    float pulse = (float) Math.sin(Math.PI * local);
                    float sc = 1f + 0.22f * pulse;
                    int unAlpha = (int) (alpha * 0.62f);

                    fill.setStyle(Paint.Style.FILL);
                    fill.clearShadowLayer();
                    Shader brightSh = null;
                    if (rainbow) {
                        brightSh = makeRainbowShader(startX, span, now, 1f);
                        // 未唱底色用压暗 72% 的彩虹色（不透明，避免浅色背景下发透发灰）
                        fill.setShader(makeRainbowShader(startX, span, now, 0.28f));
                        fill.setColor(0xFFFFFFFF);
                        fill.setAlpha(clamp(alpha));
                    } else {
                        fill.setShader(null);
                        fill.setColor(normalColor);
                        fill.setAlpha(clamp(unAlpha));
                    }
                    // 未唱底色整行一次绘制
                    c.drawText(text, startX, baseline, fill);

                    // 已唱部分（含当前聚光字）一次绘制，保持 100% 亮度
                    int upto = Math.min(n, spot + 1);
                    if (upto > 0) {
                        if (rainbow) fill.setShader(brightSh);
                        else fill.setColor(activeColor);
                        fill.setAlpha(clamp(alpha));
                        c.drawText(text, 0, upto, startX, baseline, fill);
                    }

                    // 聚光字平滑放大（保持原色与满亮度）
                    if (sc > 1.001f && spot < n) {
                        float sx = startX;
                        for (int i = 0; i < spot; i++) sx += cw[i];
                        float px = sx + cw[spot] / 2f;
                        float py = baseline - sizePx * 0.36f;
                        if (rainbow) fill.setShader(brightSh);
                        else fill.setColor(activeColor);
                        fill.setAlpha(clamp(alpha));
                        int sv = c.save();
                        c.translate(px, py);
                        c.scale(sc, sc);
                        c.translate(-px, -py);
                        c.drawText(text, spot, spot + 1, sx, baseline, fill);
                        c.restoreToCount(sv);
                    }
                    fill.setAlpha(255);
                    fill.setShader(null);
                    break;
                }
                case 7: { // 激光扫光：清晰实色底字，激光带在下方统一叠加
                    drawSolid(c, text, startX, baseline, alpha, activeColor, rainbow, now, n);
                    break;
                }
            }

            // 通用卡拉OK逐字扫光：非逐字类动效在未唱区域覆盖准备色；
            // 彩虹模式下未唱部分压暗 72%，已唱部分保持 100% 高亮
            if (karaoke && effect != 4 && effect != 5 && effect != 6 && progress < 0.995f) {
                float p = clamp01(progress);
                float f = rainbow
                        ? Math.min(0.10f, Math.max(0.04f, 16f * dens / span))
                        : Math.min(0.07f, Math.max(0.02f, 10f * dens / span));
                float p0 = Math.max(0f, p - f * 0.15f);
                float p1 = Math.min(1f, p + f);
                int rgb = rainbow ? 0x000000 : (normalColor & 0x00FFFFFF);
                float oaF = (rainbow ? 0.72f : 1f) * (alpha / 255f);
                int solid = (clamp((int) (255 * oaF)) << 24) | rgb;
                int trans = solid & 0x00FFFFFF;
                LinearGradient lg = new LinearGradient(startX, 0f, startX + span, 0f,
                        new int[]{trans, trans, solid, solid},
                        new float[]{0f, p0, p1, 1f}, Shader.TileMode.CLAMP);
                fill.setStyle(Paint.Style.FILL);
                fill.clearShadowLayer();
                fill.setShader(lg);
                fill.setColor(0xFFFFFFFF);
                fill.setAlpha(255);
                c.drawText(text, startX, baseline, fill);
                fill.clearShadowLayer();
                fill.setShader(null);
                fill.setAlpha(255);
            }

            // 激光扫光：第一条跟随当前句扫字进度，第二条撞到跟随激光立即弹反；唱完不再弹反
            if (effect == 7) {
                int hi = rainbow ? 0x99FFFFFF : 0xF2FFFFFF;
                int md = rainbow ? 0x40FFFFFF : 0x66FFFFFF;
                // 激光 1：跟唱进度
                float p = clamp01(progress);
                float bx1 = -0.14f + p * 1.28f;
                drawLaserBand(c, text, startX, baseline, span, alpha, bx1, 0.075f, hi, md);

                // 激光 2：反弹激光
                boolean finished = p >= 0.995f;
                long gapNs = now - laserLastNow;
                boolean reinit = laserLine != lineIndex || laserLastP < 0f
                        || p < laserLastP - 0.15f || gapNs > 800L || gapNs < 0L;
                if (reinit) {
                    // 新一句 / 新一轮 / 跳转后：从左侧向右进入
                    laserBx = -0.14f;
                    laserDir = 1f;
                    laserLastNow = now;
                    laserLastP = p;
                    laserHitAt = 0L;
                    laserLine = lineIndex;
                    gapNs = 0L;
                }
                float dt = gapNs / 1000f;
                if (dt > 0.06f) dt = 0.06f;
                if (dt > 0f && !finished) {
                    float nx = laserBx + laserDir * 0.85f * dt;
                    // 与跟随激光相遇/越过：立即弹反
                    boolean cross = (laserBx - bx1) * (nx - bx1) <= 0f;
                    if (cross && (now - laserHitAt) > 120L) {
                        nx = 2f * bx1 - nx;
                        laserDir = -laserDir;
                        laserHitAt = now;
                    }
                    // 唱的过程中碰到两端也来回弹反
                    if (nx < -0.14f) {
                        nx = -0.14f;
                        if (laserDir < 0f) laserDir = 1f;
                    } else if (nx > 1.14f) {
                        nx = 1.14f;
                        if (laserDir > 0f) laserDir = -1f;
                    }
                    laserBx = nx;
                } else if (dt > 0f && finished) {
                    // 唱完：不再弹反，保持当前方向直接飞出
                    laserBx = laserBx + laserDir * 0.85f * dt;
                }
                laserLastNow = now;
                laserLastP = p;
                if (laserBx > -0.30f && laserBx < 1.30f) {
                    drawLaserBand(c, text, startX, baseline, span, alpha, laserBx, 0.062f,
                            hi, md);
                }
            }
        }

        /** 单条激光带：横向白色高光带叠加在底字上。 */
        private void drawLaserBand(Canvas c, String text, float startX, float baseline,
                                   float span, int alpha, float bx, float hw, int hi, int md) {
            float x0 = startX + (bx - hw) * span;
            float x1 = startX + (bx + hw) * span;
            LinearGradient lg = new LinearGradient(x0, 0f, x1, 0f,
                    new int[]{0x00FFFFFF, md, hi, md, 0x00FFFFFF},
                    new float[]{0f, 0.30f, 0.5f, 0.70f, 1f}, Shader.TileMode.CLAMP);
            fill.setStyle(Paint.Style.FILL);
            fill.clearShadowLayer();
            fill.setShader(lg);
            fill.setColor(0xFFFFFFFF);
            fill.setAlpha(clamp(alpha));
            c.drawText(text, startX, baseline, fill);
            fill.clearShadowLayer();
            fill.setShader(null);
            fill.setAlpha(255);
        }

        /**
         * 行级变换（位移/缩放/3D）。effect 2/3 为持续动画，始终随时间 now 运动。
         * 返回 save 计数，调用方负责 restoreToCount。
         */
        public int transformLine(Canvas c, int effect, int o, float t,
                                 float cx, float cy, float lineH, long now) {
            int save = c.save();
            float e = easeOut(t);
            switch (effect) {
                case 1: { // 丝滑上推：弹簧回弹（整行滚动位移对齐一行高度，衔接不跳）
                    float eb = easeOutBack(t);
                    if (o == 0) {
                        float sc = 0.94f + 0.06f * eb;
                        c.scale(sc, sc, cx, cy);
                    }
                    break;
                }
                case 2: { // 3D 翻页：一直翻页（持续摆动 + 换行入场；垂直滚动由 LyricsView 连续轨道统一负责）
                    float osc = (float) Math.sin(now * 0.0019f + o * 0.75f)
                            * (o == 0 ? 34f : 24f);
                    float deg;
                    if (o == 0) deg = -(1f - e) * 82f + osc;
                    else if (o < 0) deg = (1f - e) * 48f + osc;
                    else deg = (1f - e) * 36f + osc;
                    cam.save();
                    cam.rotateX(deg);
                    mat.reset();
                    cam.getMatrix(mat);
                    cam.restore();
                    mat.preTranslate(-cx, -cy);
                    mat.postTranslate(cx, cy);
                    c.concat(mat);
                    break;
                }
                case 3: { // 立体旋转：一直旋转（持续绕 Y 轴转动；垂直滚动由 LyricsView 连续轨道统一负责）
                    float osc = (float) Math.sin(now * 0.0015f + o * 0.9f) * 42f;
                    float deg = o * 16f + osc
                            + (1f - e) * (o == 0 ? 62f : (o < 0 ? -26f : 26f));
                    cam.save();
                    cam.rotateY(deg);
                    mat.reset();
                    cam.getMatrix(mat);
                    cam.restore();
                    mat.preTranslate(-cx, -cy);
                    mat.postTranslate(cx, cy);
                    c.concat(mat);
                    if (o != 0) {
                        float sc = 1f / (1f + Math.abs(o) * 0.10f);
                        c.scale(sc, sc, cx, cy);
                    }
                    break;
                }
                default: {
                    // 垂直滚动由 LyricsView 的连续轨道统一负责，避免二次位移造成跳行
                    e = easeOut(t);
                    break;
                }
            }
            return save;
        }

        private void drawSolid(Canvas c, String text, float sx, float baseline, int alpha,
                               int color, boolean rainbow, long now, int upto) {
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.clearShadowLayer();
            fill.setAlpha(clamp(alpha));
            if (!rainbow) {
                fill.setColor(color);
                c.drawText(text, 0, Math.min(upto, text.length()), sx, baseline, fill);
            } else {
                float x = sx;
                int lim = Math.min(upto, n);
                for (int i = 0; i < lim; i++) {
                        // 彩虹字体：整行从红→橙→黄→绿→青→蓝→紫完整铺开，并随时间整体流动
                        float hue = (now * 0.06f + i * (320f / Math.max(1, lim))) % 360f;
                        if (hue < 0f) hue += 360f;
                        fill.setColor(Color.HSVToColor(new float[]{hue, 0.72f, 0.96f}));
                        c.drawText(text, i, i + 1, x, baseline, fill);
                        x += cw[i];
                    }
            }
            fill.setAlpha(255);
        }

        /** 横向彩虹渐变（brightness=1 高亮 / 0.28 压暗 72%，用于逐字聚光彩虹模式）。 */
        private Shader makeRainbowShader(float startX, float span, long now, float brightness) {
            int[] cols = new int[7];
            float base = (now * 0.08f) % 360f;
            for (int i = 0; i < 7; i++) {
                cols[i] = Color.HSVToColor(new float[]{(base + i * 36f) % 360f,
                        0.70f, 0.94f * brightness});
            }
            return new LinearGradient(startX, 0f, startX + span, 0f, cols, null,
                    Shader.TileMode.CLAMP);
        }

        private void drawGradient(Canvas c, String text, float sx, float baseline, int alpha,
                                  Shader sh) {
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(sh);
            fill.setColor(0xFFFFFFFF);
            fill.clearShadowLayer();
            fill.setAlpha(clamp(alpha));
            c.drawText(text, sx, baseline, fill);
            fill.clearShadowLayer();
            fill.setShader(null);
            fill.setAlpha(255);
        }

        private void drawCharStyled(Canvas c, String text, int i, float x, float baseline,
                                    float size, float scale, float dy, float rot,
                                    int alpha, int color, boolean rainbow, boolean dim, long now) {
            if (alpha <= 0) return;
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.clearShadowLayer();
            fill.setColor(rainbow ? (dim ? rainbowDimColor(now, i) : rainbowColor(now, i)) : color);
            fill.setAlpha(clamp(alpha));
            float charW = cw[Math.min(i, cw.length - 1)];
            float px = x + charW / 2f;
            float py = baseline - size * 0.36f + dy;
            int sv = c.save();
            if (scale != 1f || rot != 0f) {
                c.translate(px, py);
                if (rot != 0f) c.rotate(rot);
                if (scale != 1f) c.scale(scale, scale);
                c.translate(-px, -py);
            }
            c.drawText(text, i, i + 1, x, baseline + dy, fill);
            c.restoreToCount(sv);
            fill.setAlpha(255);
        }

        /** 星尘背景：44 颗清晰星点 + 星芒 + 周期流星，全部锐利不模糊。 */
        private void drawStardust(Canvas c, float startX, float span, float cy, float lineH,
                                  int alpha, int activeColor, long now, float dens,
                                  int lineIndex, boolean rainbow) {
            float x0 = startX - span * 0.10f;
            float wS = span * 1.20f;
            float yTop = cy - lineH * 1.05f;
            float hS = lineH * 2.10f;

            // 星点
            aux.setStyle(Paint.Style.FILL);
            aux.setShader(null);
            for (int i = 0; i < 44; i++) {
                long seed = ((long) lineIndex * 1315423911L + (long) i * 2654435761L) & 0x7fffffffL;
                float rx = (seed % 1000) / 1000f;
                float ry = ((seed >> 10) % 1000) / 1000f;
                float speed = 0.00028f + ((seed >> 7) % 100) / 100f * 0.00045f;
                float ph = ((seed >> 13) % 628) / 100f;
                float px = x0 + rx * wS
                        + (float) Math.sin(now * speed * 1.7f + ph) * lineH * 0.10f;
                float py = yTop + ry * hS
                        + (float) Math.cos(now * speed * 1.3f + ph) * lineH * 0.08f;
                float tw = 0.35f + 0.65f
                        * (0.5f + 0.5f * (float) Math.sin(now * 0.0032f + ph * 2f));
                float tier = ((seed >> 21) % 100) / 100f;
                float rad = (0.75f + tier * 1.5f) * dens;
                int starBase = STAR_PALETTE[(int) (((seed >> 28) % STAR_PALETTE.length
                        + i + lineIndex) % STAR_PALETTE.length)];
                int star = mix(starBase, 0xFFFFFFFF, 0.10f + 0.25f * tier);
                aux.setColor(star);
                aux.setAlpha(clamp((int) (alpha * (0.35f + 0.65f * tw))));
                c.drawCircle(px, py, rad, aux);
                if (tier > 0.68f) {
                    float arm = rad * (3.2f + 1.8f * tw);
                    stroke.setColor(star);
                    stroke.setAlpha(clamp((int) (alpha * tw * 0.85f)));
                    stroke.setStrokeWidth(Math.max(1f, dens * 0.8f));
                    c.drawLine(px - arm, py, px + arm, py, stroke);
                    c.drawLine(px, py - arm, px, py + arm, stroke);
                    float d = arm * 0.5f;
                    stroke.setAlpha(clamp((int) (alpha * tw * 0.40f)));
                    c.drawLine(px - d, py - d, px + d, py + d, stroke);
                    c.drawLine(px - d, py + d, px + d, py - d, stroke);
                }
            }

            // 周期流星（清晰短线尾迹 + 头部亮点）
            for (int m = 0; m < 2; m++) {
                long period = 4800L + m * 1700L;
                long local = (now + m * 1900L) % period;
                float q = local / (float) period;
                if (q > 0.24f) continue;
                float k = q / 0.24f;
                long sd = ((long) lineIndex * 7877L + m * 104729L + 17L) & 0x7fffffffL;
                float sy = yTop + (((sd >> 5) % 1000) / 1000f) * hS * 0.65f;
                float sxStart = x0 + ((sd % 1000) / 1000f) * wS * 0.68f;
                float travel = wS * 0.42f;
                float px = sxStart + travel * k;
                float py = sy + travel * 0.35f * k;
                float tail = (10f + 8f * ((sd >> 17) % 100) / 100f) * dens;
                int mcol = mix(STAR_PALETTE[(int) (((sd >> 23) % STAR_PALETTE.length
                        + m + 1) % STAR_PALETTE.length)], 0xFFFFFFFF, 0.30f);
                stroke.setStrokeWidth(Math.max(1.2f, dens * 1.05f));
                stroke.setColor(mcol);
                float nx = px + tail * 0.92f;
                float ny = py + tail * 0.32f;
                for (int s = 0; s < 4; s++) {
                    float f0 = s / 4f;
                    float f1 = (s + 1) / 4f;
                    stroke.setAlpha(clamp((int) (alpha * (0.85f - 0.19f * s)
                            * (1f - k * 0.35f))));
                    c.drawLine(px + (nx - px) * f0, py + (ny - py) * f0,
                            px + (nx - px) * f1, py + (ny - py) * f1, stroke);
                }
                aux.setColor(mcol);
                aux.setAlpha(clamp((int) (alpha * (0.95f - 0.30f * k))));
                c.drawCircle(px, py, 1.7f * dens, aux);
            }
        }
    }

    // ===================== 颜色与缓动工具 =====================

    public static int rainbowColor(long now, int index) {
        float hue = (now * 0.07f + index * 12f) % 360f;
        if (hue < 0f) hue += 360f;
        return Color.HSVToColor(new float[]{hue, 0.70f, 0.94f});
    }

    /** 彩虹压暗色：保持色相与不透明度不变，只把亮度压到 28%（等效压暗 72%）。 */
    public static int rainbowDimColor(long now, int index) {
        float hue = (now * 0.07f + index * 12f) % 360f;
        if (hue < 0f) hue += 360f;
        return Color.HSVToColor(new float[]{hue, 0.70f, 0.94f * 0.28f});
    }

    public static int withAlpha(int color, int a) {
        return (color & 0x00FFFFFF) | ((clamp(a)) << 24);
    }

    public static int mix(int a, int b, float t) {
        t = clamp01(t);
        int aa = (a >>> 24) & 0xFF, ba = (b >>> 24) & 0xFF;
        int ar = (a >> 16) & 0xFF, br = (b >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF, bg = (b >> 8) & 0xFF;
        int ab = a & 0xFF, bb = b & 0xFF;
        int al = Math.round(aa + (ba - aa) * t);
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return (al << 24) | (r << 16) | (g << 8) | bl;
    }

    public static int shiftHue(int color, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(color | 0xFF000000, hsv);
        hsv[0] = (hsv[0] + deg) % 360f;
        if (hsv[0] < 0f) hsv[0] += 360f;
        return Color.HSVToColor(hsv);
    }

    public static int clamp(int a) {
        return a < 0 ? 0 : (a > 255 ? 255 : a);
    }

    public static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    public static float easeOut(float t) {
        t = clamp01(t);
        float u = 1f - t;
        return 1f - u * u * u;
    }

    public static float easeOutBack(float t) {
        t = clamp01(t);
        float u = t - 1f;
        return 1f + 2.70158f * u * u * u + 1.70158f * u * u;
    }
}
