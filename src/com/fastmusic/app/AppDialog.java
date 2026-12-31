package com.fastmusic.app;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一弹窗：与自定义主题色弹层（ColorPickerDialog）完全同一套视觉——
 * 半透明遮罩 + 居中圆角卡片（th.card + 16dp 圆角 + 1dp 描边 + 18dp 投影 + 20/16/20/14 内边距）、
 * 居中 17sp 标题、底部右对齐 78dp 主题色按钮（th.cardPressed 10dp 圆角底）。
 * 直接挂到页面根 FrameLayout 上，覆盖全屏。
 */
final class AppDialog extends FrameLayout {
    interface OnItem {
        void onItem(int which);
    }

    interface OnButton {
        void onClick();
    }

    static final int NEUTRAL = 0, NEGATIVE = 1, POSITIVE = 2;

    private static final class Btn {
        String text;
        int kind;
        OnButton cb;

        Btn(String text, int kind, OnButton cb) {
            this.text = text;
            this.kind = kind;
            this.cb = cb;
        }
    }

    private final Context ctx;
    private final Theme t;
    private String titleStr;
    private String msgStr;
    private View customView;
    private String[] itemArr;
    private int selected = -1;
    private OnItem itemCb;
    private boolean wide = false;
    private final List<Btn> buttons = new ArrayList<>();
    private Runnable dismissCb;
    private boolean dismissed = false;
    private boolean cancelable = true;

    /** 是否允许点遮罩 / 返回键关闭；用户协议等必须明确选择的弹窗设为 false。 */
    AppDialog cancelable(boolean v) {
        cancelable = v;
        return this;
    }

    /** 弹窗关闭（取消/确定/点遮罩/返回键）时统一回调，用于关闭临时局域网服务等资源。 */
    AppDialog onDismiss(Runnable r) {
        dismissCb = r;
        return this;
    }

    private AppDialog(Context ctx, Theme t) {
        super(ctx);
        this.ctx = ctx;
        this.t = t;
        setClickable(true);
        setFocusableInTouchMode(true);
    }

    static AppDialog create(Context ctx, Theme t) {
        return new AppDialog(ctx, t);
    }

    AppDialog title(String s) {
        titleStr = s;
        return this;
    }

    AppDialog message(String s) {
        msgStr = s;
        return this;
    }

    AppDialog view(View v) {
        customView = v;
        return this;
    }

    /** 输入/解析类弹窗加宽模式：宽度约为普通弹窗的 2 倍（上限 640dp / 屏宽 92%）。 */
    AppDialog wide() {
        wide = true;
        return this;
    }

    AppDialog items(String[] items, int selectedIndex, OnItem cb) {
        itemArr = items;
        selected = selectedIndex;
        itemCb = cb;
        return this;
    }

    AppDialog button(String text, int kind, OnButton cb) {
        buttons.add(new Btn(text, kind, cb));
        return this;
    }

    void show(ViewGroup host) {
        if (host == null) return;
        removeAllViews();

        View scrim = new View(ctx);
        scrim.setBackgroundColor(t.dark ? 0xAA000000 : 0x66000000);
        scrim.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cancelable) dismiss();
            }
        });
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(U.roundBg(t.card, U.dp(ctx, 16), t.cardStroke, 1));
        U.elev(card, U.dp(ctx, 18));
        int pad = U.dpi(ctx, 20);
        card.setPadding(pad, U.dpi(ctx, 16), pad, U.dpi(ctx, 14));
        card.setClickable(true);

        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        // 按内容自适应宽高：短确认框更窄，列表/长文案/输入框按内容加宽，不再所有弹窗同一规格
        int maxW = Math.min(U.dpi(ctx, wide ? 640 : 384), (int) (sw * (wide ? 0.92f : 0.90f)));
        int minW = Math.min(U.dpi(ctx, wide ? 300 : 224), maxW);
        int desired = wide ? U.dpi(ctx, 600) : 0;
        android.graphics.Paint pm = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        if (titleStr != null && !titleStr.isEmpty()) {
            pm.setTextSize(U.ts(ctx, 17f));
            pm.setTypeface(Typeface.DEFAULT_BOLD);
            desired = Math.max(desired, (int) pm.measureText(titleStr) + U.dpi(ctx, 64));
        }
        if (msgStr != null && !msgStr.isEmpty()) {
            pm.setTypeface(Typeface.DEFAULT);
            pm.setTextSize(U.ts(ctx, 13.5f));
            float maxLine = 0f;
            for (String ln : msgStr.split("\\r?\\n")) {
                maxLine = Math.max(maxLine, pm.measureText(ln));
            }
            if (maxLine <= U.dpi(ctx, 260)) desired = Math.max(desired, (int) maxLine + U.dpi(ctx, 72));
            else desired = Math.max(desired, U.dpi(ctx, 316));
        }
        if (itemArr != null && itemArr.length > 0) {
            pm.setTypeface(Typeface.DEFAULT);
            pm.setTextSize(U.ts(ctx, 14.5f));
            float maxItem = 0f;
            for (String it : itemArr) {
                if (it != null) maxItem = Math.max(maxItem, pm.measureText(it));
            }
            // 行左右 padding 24 + 卡片左右 padding 40 + 额外余量
            desired = Math.max(desired, (int) maxItem + U.dpi(ctx, 84));
        }
        if (customView != null) desired = Math.max(desired, U.dpi(ctx, 306));
        if (!buttons.isEmpty() && titleStr != null && (msgStr == null || msgStr.isEmpty()) && (itemArr == null || itemArr.length == 0) && customView == null) {
            desired = Math.max(desired, U.dpi(ctx, 232));
        }
        int cardW = Math.max(minW, Math.min(maxW, desired == 0 ? minW : desired));

        if (titleStr != null && !titleStr.isEmpty()) {
            TextView title = new TextView(ctx);
            title.setText(titleStr);
            title.setTextColor(t.text);
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(ctx, 17f));
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(Gravity.CENTER);
            title.setPadding(0, 0, 0, U.dpi(ctx, 14));
            card.addView(title, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (msgStr != null && !msgStr.isEmpty()) {
            TextView msg = new TextView(ctx);
            msg.setText(msgStr);
            msg.setTextColor(t.sub);
            msg.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(ctx, 13.5f));
            msg.setLineSpacing(0f, 1.3f);
            msg.setGravity(Gravity.CENTER);
            msg.setPadding(0, U.dpi(ctx, 2), 0, U.dpi(ctx, 12));
            card.addView(msg, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (itemArr != null && itemArr.length > 0) {
            ScrollView sv = new ScrollView(ctx);
            sv.setVerticalScrollBarEnabled(false);
            LinearLayout list = new LinearLayout(ctx);
            list.setOrientation(LinearLayout.VERTICAL);
            int rowH = U.dpi(ctx, 46);
            for (int i = 0; i < itemArr.length; i++) {
                final int idx = i;
                final boolean sel = i == selected;
                TextView row = new TextView(ctx);
                row.setText(itemArr[i]);
                row.setTextColor(sel ? t.accent : t.text);
                row.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                row.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(ctx, 14.5f));
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setSingleLine(true);
                row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.setPadding(U.dpi(ctx, 12), 0, U.dpi(ctx, 12), 0);
                if (sel) row.setBackground(U.roundBg(t.chipBg, U.dp(ctx, 10)));
                row.setClickable(true);
                row.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        if (itemCb != null) itemCb.onItem(idx);
                    }
                });
                list.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, rowH));
                if (i < itemArr.length - 1) {
                    View div = new View(ctx);
                    div.setBackgroundColor(t.divider);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 1);
                    dlp.leftMargin = U.dpi(ctx, 10);
                    dlp.rightMargin = U.dpi(ctx, 10);
                    list.addView(div, dlp);
                }
            }
            sv.addView(list, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            int maxH = (int) (sh * 0.68f);
            int contentH = itemArr.length * rowH + (itemArr.length - 1);
            int svH = Math.min(contentH, maxH);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(cardW - 2 * pad, svH);
            if (itemArr.length > 0) slp.topMargin = U.dpi(ctx, 2);
            card.addView(sv, slp);
        }

        if (customView != null) {
            if (customView.getParent() instanceof ViewGroup) {
                ((ViewGroup) customView.getParent()).removeView(customView);
            }
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vlp.topMargin = U.dpi(ctx, 4);
            card.addView(customView, vlp);
        }

        if (!buttons.isEmpty()) {
            LinearLayout btns = new LinearLayout(ctx);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.CENTER_VERTICAL);
            btns.setPadding(0, U.dpi(ctx, 16), 0, 0);
            Btn neutral = null, negative = null, positive = null;
            final List<Btn> neutrals = new ArrayList<>();
            for (Btn b : buttons) {
                if (b.kind == NEUTRAL) {
                    neutral = b;
                    neutrals.add(b);
                } else if (b.kind == NEGATIVE) negative = b;
                else positive = b;
            }
            int bw = U.dpi(ctx, 78);
            int bh = U.dpi(ctx, 46);
            // 任意恰好两个按钮的弹窗（取消+确认 / 取消+删除 / 否定+确认）统一等宽等高、平分整行
            boolean equalPair = buttons.size() == 2 && neutral != null && positive == null && negative != null;
            if (equalPair) {
                TextView nv = makeBtn(neutral);
                btns.addView(nv, new LinearLayout.LayoutParams(0, bh, 1f));
                TextView nv2 = makeBtn(negative != null ? negative : positive);
                LinearLayout.LayoutParams nlp2 = new LinearLayout.LayoutParams(0, bh, 1f);
                nlp2.leftMargin = U.dpi(ctx, 10);
                btns.addView(nv2, nlp2);
            } else if (buttons.size() == 2) {
                // 双按钮同样等宽等高；按原顺序布局，避免改变文案顺序
                for (int i = 0; i < 2; i++) {
                    TextView bv = makeBtn(buttons.get(i));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, bh, 1f);
                    if (i > 0) blp.leftMargin = U.dpi(ctx, 10);
                    btns.addView(bv, blp);
                }
            } else {
                // 左侧可放多个辅助按钮（如「重选文件夹」+「刷新」），按添加顺序从左到右排列
                for (int i = 0; i < neutrals.size(); i++) {
                    TextView nv = makeBtn(neutrals.get(i));
                    // 第五十四轮：辅助按钮最小宽度与「取消」等按钮一致（78dp），「刷新」等短文案不再比「取消」窄
                    nv.setMinWidth(bw);
                    LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, bh);
                    if (i > 0) nlp.leftMargin = U.dpi(ctx, 8);
                    btns.addView(nv, nlp);
                }
                View spacer = new View(ctx);
                btns.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
                // 按钮最小 78dp，文字较长时按内容自适应宽度，避免被截断
                if (negative != null) {
                    TextView nv = makeBtn(negative);
                    nv.setMinWidth(bw);
                    btns.addView(nv, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, bh));
                }
                if (positive != null) {
                    TextView pv = makeBtn(positive);
                    pv.setMinWidth(bw);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, bh);
                    if (negative != null) plp.leftMargin = U.dpi(ctx, 10);
                    if (neutral == null && negative == null) {
                        // 仅有确认按钮时右对齐
                        pv.setMinWidth(U.dpi(ctx, 96));
                    }
                    btns.addView(pv, plp);
                }
            }
            card.addView(btns, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LayoutParams cp = new LayoutParams(cardW, LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.CENTER;
        addView(card, cp);

        host.addView(this, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setAlpha(0f);
        animate().alpha(1f).setDuration(160).start();
        requestFocus();
    }

    private TextView makeBtn(final Btn b) {
        TextView tv = new TextView(ctx);
        tv.setText(b.text);
        tv.setTextColor(t.accent);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(ctx, 15.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setMinHeight(U.dpi(ctx, 46));
        tv.setPadding(U.dpi(ctx, 12), 0, U.dpi(ctx, 12), 0);
        tv.setBackground(U.roundBg(t.cardPressed, U.dp(ctx, 10)));
        tv.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (b.cb != null) b.cb.onClick();
            }
        });
        return tv;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (cancelable) dismiss();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    void dismiss() {
        if (dismissed) return;
        dismissed = true;
        if (dismissCb != null) {
            Runnable r = dismissCb;
            dismissCb = null;
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
        ViewGroup par = (ViewGroup) getParent();
        if (par != null) par.removeView(this);
    }
}