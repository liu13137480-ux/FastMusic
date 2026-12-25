package com.fastmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 自定义主题色弹层（沿用极速桌面的做法）：上为色相条，下为饱和度/亮度面板，挂在页面根 FrameLayout 上。
 */
final class ColorPickerDialog extends FrameLayout {

    interface Listener {
        void onColor(int argb);
    }

    private final Theme t;
    private final Listener listener;
    private final PickerView pick;

    ColorPickerDialog(Context ctx, Theme t, int initial, Listener listener) {
        super(ctx);
        this.t = t;
        this.listener = listener;
        setClickable(true);

        View scrim = new View(ctx);
        scrim.setBackgroundColor(t.dark ? 0xAA000000 : 0x66000000);
        scrim.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(U.roundBg(t.card, U.dp(ctx, 16), t.cardStroke, 1));
        U.elev(card, U.dp(ctx, 18));
        int pad = U.dpi(ctx, 20);
        card.setPadding(pad, U.dpi(ctx, 16), pad, U.dpi(ctx, 14));
        card.setClickable(true);

        TextView title = new TextView(ctx);
        title.setText("自定义主题色");
        title.setTextColor(t.text);
        title.setTextSize(17f);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, U.dpi(ctx, 14));
        card.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pick = new PickerView(ctx);
        float[] hsv = new float[3];
        Color.colorToHSV(initial == 0 ? Theme.DEFAULT_COLOR : initial, hsv);
        pick.hue = hsv[0];
        pick.sat = Math.max(0.15f, hsv[1]);
        pick.val = Math.max(0.55f, hsv[2]);
        card.addView(pick, new LinearLayout.LayoutParams(U.dpi(ctx, 300), U.dpi(ctx, 200)));

        TextView hint = new TextView(ctx);
        hint.setText("上：色相　下：饱和度（左右）/ 亮度（上下）");
        hint.setTextColor(t.sub);
        hint.setTextSize(12f);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, U.dpi(ctx, 10), 0, 0);
        card.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        btns.setPadding(0, U.dpi(ctx, 16), 0, 0);
        TextView cancel = btn(ctx, "取消");
        TextView ok = btn(ctx, "确定");
        cancel.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        ok.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                int argb = pick.color();
                dismiss();
                if (listener != null) listener.onColor(argb);
            }
        });
        int bw = U.dpi(ctx, 78);
        btns.addView(cancel, new LinearLayout.LayoutParams(bw, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams okp = new LinearLayout.LayoutParams(bw, ViewGroup.LayoutParams.WRAP_CONTENT);
        okp.leftMargin = U.dpi(ctx, 10);
        btns.addView(ok, okp);
        card.addView(btns, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LayoutParams cp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.CENTER;
        addView(card, cp);
    }

    private TextView btn(Context ctx, String s) {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextColor(t.accent);
        tv.setTextSize(16f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, U.dpi(ctx, 10), 0, U.dpi(ctx, 10));
        tv.setBackground(U.roundBg(t.cardPressed, U.dp(ctx, 10)));
        return tv;
    }

    void show(ViewGroup host) {
        host.addView(this, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setAlpha(0f);
        animate().alpha(1f).setDuration(160).start();
    }

    void dismiss() {
        ViewGroup par = (ViewGroup) getParent();
        if (par != null) par.removeView(this);
    }

    private static class PickerView extends View {
        float hue, sat, val;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Bitmap svBitmap;
        private int lastW, lastH;
        private float lastHue = -1;
        private int barH;

        PickerView(Context c) {
            super(c);
        }

        int color() {
            return Color.HSVToColor(new float[]{hue, Math.max(0.05f, sat), Math.max(0.25f, val)});
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            barH = U.dpi(getContext(), 30);
            int gap = U.dpi(getContext(), 10);
            int svTop = barH + gap;
            int svH = Math.max(1, h - svTop);

            paint.setStyle(Paint.Style.FILL);
            float[] hsv = {0f, 1f, 1f};
            for (int x = 0; x < w; x++) {
                hsv[0] = 360f * x / w;
                paint.setColor(Color.HSVToColor(hsv));
                c.drawRect(x, 0, x + 1, barH, paint);
            }
            float hx = hue / 360f * w;
            paint.setColor(0xFFFFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(U.dp(getContext(), 2));
            c.drawRoundRect(new android.graphics.RectF(hx - 4, -1, hx + 4, barH + 1), 4, 4, paint);

            if (svBitmap == null || lastW != w || lastH != svH || lastHue != hue) {
                svBitmap = makeSV(w, svH, hue);
                lastW = w;
                lastH = svH;
                lastHue = hue;
            }
            paint.setStyle(Paint.Style.FILL);
            c.drawBitmap(svBitmap, 0, svTop, null);

            float sx = sat * w;
            float sy = svTop + (1f - val) * svH;
            paint.setColor(0xFFFFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(U.dp(getContext(), 2.5f));
            c.drawCircle(sx, sy, U.dp(getContext(), 9), paint);
            paint.setColor(0xFF000000);
            paint.setStrokeWidth(U.dp(getContext(), 1));
            c.drawCircle(sx, sy, U.dp(getContext(), 10), paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return true;
            int action = e.getActionMasked();
            if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE) return true;
            int gap = U.dpi(getContext(), 10);
            int svTop = barH + gap;
            int svH = Math.max(1, h - svTop);
            float x = Math.max(0, Math.min(w, e.getX()));
            float y = Math.max(0, Math.min(h, e.getY()));
            if (y <= barH) {
                hue = x / w * 360f;
            } else {
                sat = x / w;
                val = 1f - (y - svTop) / svH;
            }
            sat = Math.max(0, Math.min(1, sat));
            val = Math.max(0, Math.min(1, val));
            invalidate();
            return true;
        }

        private Bitmap makeSV(int w, int h, float hue) {
            int[] px = new int[w * h];
            float[] hsv = {hue, 0f, 1f};
            for (int y = 0; y < h; y++) {
                hsv[2] = 1f - (float) y / Math.max(1, h - 1);
                for (int x = 0; x < w; x++) {
                    hsv[1] = (float) x / Math.max(1, w - 1);
                    px[y * w + x] = Color.HSVToColor(hsv);
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        }
    }
}