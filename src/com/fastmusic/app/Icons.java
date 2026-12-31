package com.fastmusic.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/** 自绘矢量图标库：24x24 网格，不依赖任何图片/字体资源。 */
final class Icons {
    static final int MENU = 1, BACK = 2, SEARCH = 3, PLAY = 4, PAUSE = 5, PREV = 6, NEXT = 7,
            MODE_LOOP = 8, MODE_ONE = 9, MODE_SHUFFLE = 10, LIST = 11, MORE = 12,
            HEART = 13, HEART_FILL = 14, PLAYLIST = 15, CHART = 16, FOLDER = 18,
            SHIELD = 19, INFO = 20, NOTE = 21, CLOSE = 22, CHECK = 23, DOWNLOAD = 25, SETTINGS = 26, GRID = 27, REFRESH = 28, RING = 29, ALBUM = 30, ARTIST = 31, SCAN = 32, KEY = 33, FX = 34,
            QUALITY = 35, SELECT_ALL = 36, SELECT_NONE = 37, FOLDER_ADD = 38, FOLDER_NEW = 39,
            SORT = 40, SORT_AZ = 41, SORT_DESC = 42, SORT_ASC = 43, CHEVRON_UP = 44, CHEVRON_DOWN = 45;

    private Icons() {
    }

    static void draw(Canvas c, int type, float w, float h, int color) {
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h) / 24f;
        int save = c.save();
        c.translate((w - 24f * s) / 2f, (h - 24f * s) / 2f);
        c.scale(s, s);

        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setColor(color);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeWidth(2.0f);
        st.setStrokeCap(Paint.Cap.ROUND);
        st.setStrokeJoin(Paint.Join.ROUND);

        Paint fl = new Paint(Paint.ANTI_ALIAS_FLAG);
        fl.setColor(color);
        fl.setStyle(Paint.Style.FILL);

        Path p = new Path();
        switch (type) {
            case MENU: {
                // 与放大镜同笔触：2.0 圆头，三条等长横线，视觉重心居中
                st.setStrokeWidth(2.0f);
                c.drawLine(4.5f, 7.2f, 19.5f, 7.2f, st);
                c.drawLine(4.5f, 12f, 19.5f, 12f, st);
                c.drawLine(4.5f, 16.8f, 19.5f, 16.8f, st);
                break;
            }
            case BACK: {
                st.setStrokeWidth(2.2f);
                p.moveTo(14.6f, 4.8f);
                p.lineTo(7.6f, 12f);
                p.lineTo(14.6f, 19.2f);
                c.drawPath(p, st);
                break;
            }
            case SEARCH: {
                // 与三条横杠同笔触：2.0 圆头，圆环 + 45° 手柄
                st.setStrokeWidth(2.0f);
                c.drawCircle(10.8f, 10.8f, 6.0f, st);
                c.drawLine(15.3f, 15.3f, 19.8f, 19.8f, st);
                break;
            }
            case GRID: {
                c.drawRoundRect(new RectF(4.6f, 4.6f, 10.5f, 10.5f), 2.0f, 2.0f, fl);
                c.drawRoundRect(new RectF(13.5f, 4.6f, 19.4f, 10.5f), 2.0f, 2.0f, fl);
                c.drawRoundRect(new RectF(4.6f, 13.5f, 10.5f, 19.4f), 2.0f, 2.0f, fl);
                c.drawRoundRect(new RectF(13.5f, 13.5f, 19.4f, 19.4f), 2.0f, 2.0f, fl);
                break;
            }
            case FX: {
                // 音效（均衡器条）：四根高低不同的竖条
                c.drawRoundRect(new RectF(4.6f, 13.0f, 7.0f, 19.0f), 1.2f, 1.2f, fl);
                c.drawRoundRect(new RectF(8.9f, 8.0f, 11.3f, 19.0f), 1.2f, 1.2f, fl);
                c.drawRoundRect(new RectF(13.2f, 10.5f, 15.6f, 19.0f), 1.2f, 1.2f, fl);
                c.drawRoundRect(new RectF(17.5f, 6.0f, 19.9f, 19.0f), 1.2f, 1.2f, fl);
                break;
            }
            case PLAY: {
                st.setStrokeWidth(1.6f);
                st.setStyle(Paint.Style.FILL_AND_STROKE);
                p.moveTo(8f, 5.4f);
                p.lineTo(18.8f, 12f);
                p.lineTo(8f, 18.6f);
                p.close();
                c.drawPath(p, st);
                break;
            }
            case PAUSE: {
                c.drawRoundRect(new RectF(6.2f, 5f, 10.1f, 19f), 1.1f, 1.1f, fl);
                c.drawRoundRect(new RectF(13.9f, 5f, 17.8f, 19f), 1.1f, 1.1f, fl);
                break;
            }
            case PREV: {
                c.drawRoundRect(new RectF(5f, 6f, 7.3f, 18f), 0.9f, 0.9f, fl);
                p.moveTo(18.4f, 5.9f);
                p.lineTo(9.2f, 12f);
                p.lineTo(18.4f, 18.1f);
                p.close();
                c.drawPath(p, fl);
                break;
            }
            case NEXT: {
                c.drawRoundRect(new RectF(16.7f, 6f, 19f, 18f), 0.9f, 0.9f, fl);
                p.moveTo(5.6f, 5.9f);
                p.lineTo(14.8f, 12f);
                p.lineTo(5.6f, 18.1f);
                p.close();
                c.drawPath(p, fl);
                break;
            }
            case MODE_LOOP: {
                st.setStrokeWidth(2.0f);
                p.moveTo(6f, 10.4f);
                p.lineTo(6f, 8.2f);
                p.quadTo(6f, 6f, 8.2f, 6f);
                p.lineTo(17f, 6f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(14.4f, 3.4f);
                p.lineTo(17f, 6f);
                p.lineTo(14.4f, 8.6f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(18f, 13.6f);
                p.lineTo(18f, 15.8f);
                p.quadTo(18f, 18f, 15.8f, 18f);
                p.lineTo(7f, 18f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(9.6f, 15.4f);
                p.lineTo(7f, 18f);
                p.lineTo(9.6f, 20.6f);
                c.drawPath(p, st);
                break;
            }
            case MODE_ONE: {
                st.setStrokeWidth(2.0f);
                p.moveTo(6f, 10.4f);
                p.lineTo(6f, 8.2f);
                p.quadTo(6f, 6f, 8.2f, 6f);
                p.lineTo(17f, 6f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(14.4f, 3.4f);
                p.lineTo(17f, 6f);
                p.lineTo(14.4f, 8.6f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(18f, 13.6f);
                p.lineTo(18f, 15.8f);
                p.quadTo(18f, 18f, 15.8f, 18f);
                p.lineTo(7f, 18f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(9.6f, 15.4f);
                p.lineTo(7f, 18f);
                p.lineTo(9.6f, 20.6f);
                c.drawPath(p, st);
                Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
                tx.setColor(color);
                tx.setTypeface(Typeface.DEFAULT_BOLD);
                tx.setTextAlign(Paint.Align.CENTER);
                tx.setTextSize(8.6f);
                c.drawText("1", 12f, 15.1f, tx);
                break;
            }
            case MODE_SHUFFLE: {
                st.setStrokeWidth(2.0f);
                p.moveTo(4f, 7f);
                p.lineTo(7f, 7f);
                p.cubicTo(10.3f, 7f, 11.9f, 17f, 15.6f, 17f);
                p.lineTo(19f, 17f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(16.9f, 14.8f);
                p.lineTo(19.4f, 17f);
                p.lineTo(16.9f, 19.2f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(4f, 17f);
                p.lineTo(7f, 17f);
                p.cubicTo(10.3f, 17f, 11.9f, 7f, 15.6f, 7f);
                p.lineTo(19f, 7f);
                c.drawPath(p, st);
                p.reset();
                p.moveTo(16.9f, 4.8f);
                p.lineTo(19.4f, 7f);
                p.lineTo(16.9f, 9.2f);
                c.drawPath(p, st);
                break;
            }
            case LIST: {
                st.setStrokeWidth(2.1f);
                c.drawLine(4f, 7f, 20f, 7f, st);
                c.drawLine(4f, 12f, 20f, 12f, st);
                c.drawLine(4f, 17f, 14f, 17f, st);
                c.drawCircle(18.2f, 17f, 1.9f, fl);
                break;
            }
            case MORE: {
                c.drawCircle(12f, 5.4f, 1.9f, fl);
                c.drawCircle(12f, 12f, 1.9f, fl);
                c.drawCircle(12f, 18.6f, 1.9f, fl);
                break;
            }
            case HEART:
            case HEART_FILL: {
                p.moveTo(12f, 20f);
                p.cubicTo(5f, 15.2f, 3.2f, 12.4f, 3.2f, 9.2f);
                p.cubicTo(3.2f, 6.3f, 5.5f, 4f, 8.4f, 4f);
                p.cubicTo(10f, 4f, 11.4f, 4.9f, 12f, 6.1f);
                p.cubicTo(12.6f, 4.9f, 14f, 4f, 15.6f, 4f);
                p.cubicTo(18.5f, 4f, 20.8f, 6.3f, 20.8f, 9.2f);
                p.cubicTo(20.8f, 12.4f, 19f, 15.2f, 12f, 20f);
                p.close();
                if (type == HEART_FILL) {
                    c.drawPath(p, fl);
                } else {
                    st.setStrokeWidth(2.0f);
                    c.drawPath(p, st);
                }
                break;
            }
            case PLAYLIST: {
                // 统一描边风格 2.0：三条列表线 + 描边音符
                st.setStrokeWidth(2.0f);
                c.drawLine(4.5f, 7f, 13.8f, 7f, st);
                c.drawLine(4.5f, 12f, 13.8f, 12f, st);
                c.drawLine(4.5f, 17f, 10.6f, 17f, st);
                c.drawCircle(16.9f, 17.7f, 2.5f, st);
                c.drawLine(19.4f, 17.7f, 19.4f, 8.2f, st);
                break;
            }
            case CHART: {
                // 统一描边风格 2.0：三根圆角柱
                st.setStrokeWidth(2.0f);
                c.drawRoundRect(new RectF(5.0f, 13.2f, 8.4f, 19.4f), 1.2f, 1.2f, st);
                c.drawRoundRect(new RectF(10.3f, 9.2f, 13.7f, 19.4f), 1.2f, 1.2f, st);
                c.drawRoundRect(new RectF(15.6f, 4.6f, 19.0f, 19.4f), 1.2f, 1.2f, st);
                break;
            }
            case FOLDER: {
                st.setStrokeWidth(2.0f);
                p.moveTo(3.6f, 7.2f);
                p.quadTo(3.6f, 5.4f, 5.4f, 5.4f);
                p.lineTo(9.2f, 5.4f);
                p.lineTo(11.3f, 7.8f);
                p.lineTo(18.6f, 7.8f);
                p.quadTo(20.4f, 7.8f, 20.4f, 9.6f);
                p.lineTo(20.4f, 17f);
                p.quadTo(20.4f, 18.8f, 18.6f, 18.8f);
                p.lineTo(5.4f, 18.8f);
                p.quadTo(3.6f, 18.8f, 3.6f, 17f);
                p.close();
                c.drawPath(p, st);
                break;
            }
            case SHIELD: {
                // 更扁一些的盾牌，和其余菜单图标同样的 2.0 描边
                st.setStrokeWidth(2.0f);
                p.moveTo(4.8f, 7.2f);
                p.lineTo(12f, 4.6f);
                p.lineTo(19.2f, 7.2f);
                p.lineTo(19.2f, 11.4f);
                p.cubicTo(19.2f, 15.0f, 16.3f, 18.0f, 12f, 19.3f);
                p.cubicTo(7.7f, 18.0f, 4.8f, 15.0f, 4.8f, 11.4f);
                p.close();
                c.drawPath(p, st);
                p.reset();
                p.moveTo(9.1f, 11.7f);
                p.lineTo(11.2f, 13.8f);
                p.lineTo(15.0f, 9.7f);
                c.drawPath(p, st);
                break;
            }
            case INFO: {
                st.setStrokeWidth(2.0f);
                c.drawCircle(12f, 12f, 8.3f, st);
                c.drawCircle(12f, 7.8f, 1.25f, fl);
                c.drawLine(12f, 11f, 12f, 16.4f, st);
                break;
            }
            case NOTE: {
                c.drawOval(new RectF(4.5f, 15f, 10f, 20f), fl);
                c.drawOval(new RectF(13.5f, 13.5f, 19f, 18.5f), fl);
                c.drawRoundRect(new RectF(8.6f, 7f, 10.6f, 17.5f), 0.8f, 0.8f, fl);
                c.drawRoundRect(new RectF(17.4f, 5.5f, 19.4f, 16f), 0.8f, 0.8f, fl);
                p.moveTo(8.6f, 7f);
                p.lineTo(19.4f, 5.5f);
                p.lineTo(19.4f, 8.4f);
                p.lineTo(8.6f, 9.9f);
                p.close();
                c.drawPath(p, fl);
                break;
            }
            case CLOSE: {
                st.setStrokeWidth(2.2f);
                c.drawLine(6.5f, 6.5f, 17.5f, 17.5f, st);
                c.drawLine(17.5f, 6.5f, 6.5f, 17.5f, st);
                break;
            }
            case CHECK: {
                st.setStrokeWidth(2.2f);
                p.moveTo(5f, 12.5f);
                p.lineTo(9.8f, 17.2f);
                p.lineTo(19f, 7.2f);
                c.drawPath(p, st);
                break;
            }
            case DOWNLOAD: {
                st.setStrokeWidth(2.0f);
                c.drawLine(12f, 4f, 12f, 15f, st);
                p.moveTo(7.5f, 10.5f);
                p.lineTo(12f, 15f);
                p.lineTo(16.5f, 10.5f);
                c.drawPath(p, st);
                c.drawLine(5f, 19f, 19f, 19f, st);
                break;
            }
            case SETTINGS: {
                // 简约滑杆：三条等长横线 + 三个旋钮，2.0 圆头描边，与菜单其它图标风格一致
                st.setStrokeWidth(2.0f);
                c.drawLine(4.5f, 7f, 19.5f, 7f, st);
                c.drawLine(4.5f, 12f, 19.5f, 12f, st);
                c.drawLine(4.5f, 17f, 19.5f, 17f, st);
                c.drawCircle(9.2f, 7f, 2.3f, fl);
                c.drawCircle(15.2f, 12f, 2.3f, fl);
                c.drawCircle(7.6f, 17f, 2.3f, fl);
                break;
            }
            case RING: {
                st.setStrokeWidth(2.0f);
                c.drawCircle(12f, 12f, 7.8f, st);
                break;
            }
            case REFRESH: {
                st.setStrokeWidth(2.1f);
                RectF rf = new RectF(5f, 5f, 19f, 19f);
                c.drawArc(rf, -55f, 285f, false, st);
                p.moveTo(16.2f, 4.2f);
                p.lineTo(20.3f, 7.0f);
                p.lineTo(15.4f, 9.0f);
                c.drawPath(p, st);
                break;
            }
            case ALBUM: {
                // 唱片：圆盘 + 中心孔 + 外圈弧线
                st.setStrokeWidth(2.0f);
                c.drawCircle(12f, 12f, 8.4f, st);
                c.drawCircle(12f, 12f, 2.6f, st);
                c.drawCircle(12f, 12f, 1.0f, fl);
                c.drawArc(new RectF(5.6f, 5.6f, 18.4f, 18.4f), -70f, 55f, false, st);
                break;
            }
            case ARTIST: {
                // 艺术家：头像 + 肩部轮廓
                st.setStrokeWidth(2.0f);
                c.drawCircle(12f, 8.2f, 3.2f, st);
                p.moveTo(5.2f, 19.4f);
                p.cubicTo(5.6f, 15.4f, 8.4f, 13.4f, 12f, 13.4f);
                p.cubicTo(15.6f, 13.4f, 18.4f, 15.4f, 18.8f, 19.4f);
                c.drawPath(p, st);
                break;
            }
            case SCAN: {
                // 扫码：四角取景框 + 中间扫描横线
                st.setStrokeWidth(2.0f);
                p.moveTo(4.6f, 9f);
                p.lineTo(4.6f, 4.8f);
                p.lineTo(9f, 4.8f);
                p.moveTo(15f, 4.8f);
                p.lineTo(19.4f, 4.8f);
                p.lineTo(19.4f, 9f);
                p.moveTo(19.4f, 15f);
                p.lineTo(19.4f, 19.2f);
                p.lineTo(15f, 19.2f);
                p.moveTo(9f, 19.2f);
                p.lineTo(4.6f, 19.2f);
                p.lineTo(4.6f, 15f);
                c.drawPath(p, st);
                c.drawLine(7.2f, 12f, 16.8f, 12f, st);
                break;
            }
            case KEY: {
                // 解密：钥匙（左侧圆环 + 右侧钥匙杆 + 两枚齿，2.0 圆头描边）
                st.setStrokeWidth(2.0f);
                c.drawCircle(8.4f, 12f, 3.8f, st);
                c.drawLine(12.2f, 12f, 20f, 12f, st);
                c.drawLine(16.6f, 12f, 16.6f, 15.8f, st);
                c.drawLine(20f, 12f, 20f, 15.4f, st);
                break;
            }
            case QUALITY: {
                // 音质：HQ 字母标（加粗，居中于 24x24 网格；第五十六轮用户要求再放大 20%：12.4 → 14.88）
                Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
                tx.setColor(color);
                tx.setTypeface(Typeface.DEFAULT_BOLD);
                tx.setTextAlign(Paint.Align.CENTER);
                tx.setTextSize(14.88f);
                c.drawText("H", 6.5f, 17.3f, tx);
                c.drawText("Q", 17.5f, 17.3f, tx);
                break;
            }
            case SELECT_ALL: {
                // 全选：圆形边框 + 圆内对勾（第五十五轮用户指定：圆形对勾）
                st.setStrokeWidth(2.0f);
                c.drawCircle(12f, 12f, 8.3f, st);
                st.setStrokeWidth(2.2f);
                p.moveTo(8.0f, 12.2f);
                p.lineTo(10.9f, 15.1f);
                p.lineTo(16.0f, 9.3f);
                c.drawPath(p, st);
                break;
            }
            case FOLDER_ADD: {
                // 手动添加文件夹：文件夹轮廓 + 向下指向文件夹的箭头（导入已有目录）
                st.setStrokeWidth(2.0f);
                p.moveTo(3.6f, 7.2f);
                p.quadTo(3.6f, 5.4f, 5.4f, 5.4f);
                p.lineTo(9.2f, 5.4f);
                p.lineTo(11.3f, 7.8f);
                p.lineTo(18.6f, 7.8f);
                p.quadTo(20.4f, 7.8f, 20.4f, 9.6f);
                p.lineTo(20.4f, 17f);
                p.quadTo(20.4f, 18.8f, 18.6f, 18.8f);
                p.lineTo(5.4f, 18.8f);
                p.quadTo(3.6f, 18.8f, 3.6f, 17f);
                p.close();
                c.drawPath(p, st);
                c.drawLine(12f, 10.4f, 12f, 15.4f, st);
                p.reset();
                p.moveTo(9.6f, 13.2f);
                p.lineTo(12f, 15.6f);
                p.lineTo(14.4f, 13.2f);
                c.drawPath(p, st);
                break;
            }
            case FOLDER_NEW: {
                // 新建文件夹：文件夹轮廓 + 加号
                st.setStrokeWidth(2.0f);
                p.moveTo(3.6f, 7.2f);
                p.quadTo(3.6f, 5.4f, 5.4f, 5.4f);
                p.lineTo(9.2f, 5.4f);
                p.lineTo(11.3f, 7.8f);
                p.lineTo(18.6f, 7.8f);
                p.quadTo(20.4f, 7.8f, 20.4f, 9.6f);
                p.lineTo(20.4f, 17f);
                p.quadTo(20.4f, 18.8f, 18.6f, 18.8f);
                p.lineTo(5.4f, 18.8f);
                p.quadTo(3.6f, 18.8f, 3.6f, 17f);
                p.close();
                c.drawPath(p, st);
                c.drawLine(12f, 10.4f, 12f, 16.2f, st);
                c.drawLine(9.1f, 13.3f, 14.9f, 13.3f, st);
                break;
            }
            case SELECT_NONE: {
                // 取消全选 / 全不选：圆形边框 + 圆内横杠（第五十五轮用户指定：圆形横杠）
                st.setStrokeWidth(2.0f);
                c.drawCircle(12f, 12f, 8.3f, st);
                st.setStrokeWidth(2.2f);
                c.drawLine(8.3f, 12f, 15.7f, 12f, st);
                break;
            }
            case SORT: {
                // 默认顺序：由长到短三条横线 + 右侧向下箭头
                st.setStrokeWidth(2.0f);
                c.drawLine(4.5f, 6.6f, 13.2f, 6.6f, st);
                c.drawLine(4.5f, 12f, 10.8f, 12f, st);
                c.drawLine(4.5f, 17.4f, 8.4f, 17.4f, st);
                c.drawLine(17.6f, 5.6f, 17.6f, 18.4f, st);
                p.moveTo(14.8f, 15.6f);
                p.lineTo(17.6f, 18.6f);
                p.lineTo(20.4f, 15.6f);
                c.drawPath(p, st);
                break;
            }
            case SORT_AZ: {
                // 歌曲名 A-Z：字母 A / Z + 向下箭头
                Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
                tx.setColor(color);
                tx.setTypeface(Typeface.DEFAULT_BOLD);
                tx.setTextAlign(Paint.Align.CENTER);
                tx.setTextSize(10.6f);
                c.drawText("A", 7.4f, 11.2f, tx);
                c.drawText("Z", 7.4f, 20.8f, tx);
                st.setStrokeWidth(1.8f);
                c.drawLine(17.2f, 5.8f, 17.2f, 18.4f, st);
                p.moveTo(14.7f, 15.8f);
                p.lineTo(17.2f, 18.6f);
                p.lineTo(19.7f, 15.8f);
                c.drawPath(p, st);
                break;
            }
            case SORT_DESC: {
                // 播放量 从高到低：左高右低的三根柱
                c.drawRoundRect(new RectF(4.5f, 4.8f, 8.2f, 19.4f), 1.4f, 1.4f, fl);
                c.drawRoundRect(new RectF(10.15f, 9.2f, 13.85f, 19.4f), 1.4f, 1.4f, fl);
                c.drawRoundRect(new RectF(15.8f, 13.6f, 19.5f, 19.4f), 1.4f, 1.4f, fl);
                break;
            }
            case SORT_ASC: {
                // 播放量 从低到高：左低右高的三根柱
                c.drawRoundRect(new RectF(4.5f, 13.6f, 8.2f, 19.4f), 1.4f, 1.4f, fl);
                c.drawRoundRect(new RectF(10.15f, 9.2f, 13.85f, 19.4f), 1.4f, 1.4f, fl);
                c.drawRoundRect(new RectF(15.8f, 4.8f, 19.5f, 19.4f), 1.4f, 1.4f, fl);
                break;
            }
            case CHEVRON_UP: {
                // 收起：向上的折线箭头
                st.setStrokeWidth(2.1f);
                p.moveTo(6f, 14.5f);
                p.lineTo(12f, 8.8f);
                p.lineTo(18f, 14.5f);
                c.drawPath(p, st);
                break;
            }
            case CHEVRON_DOWN: {
                // 展开：向下的折线箭头
                st.setStrokeWidth(2.1f);
                p.moveTo(6f, 9.5f);
                p.lineTo(12f, 15.2f);
                p.lineTo(18f, 9.5f);
                c.drawPath(p, st);
                break;
            }
            default:
                break;
        }
        c.restoreToCount(save);
    }
}