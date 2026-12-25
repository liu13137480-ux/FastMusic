package com.fastmusic.app;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/** 可点击图标：用 Icons 自绘，带按下/禁用态颜色反馈。 */
final class IconView extends View {
    private int icon;
    private int color;

    IconView(Context c) {
        super(c);
        init();
    }

    IconView(Context c, int icon, int color) {
        super(c);
        this.icon = icon;
        this.color = color;
        init();
    }

    // 不默认 setClickable：作为容器子视图时让点击冒泡给父容器；直接 setOnClickListener 时会自动变为可点击
    private void init() {
        setWillNotDraw(false);
    }

    void setIcon(int i) {
        if (icon != i) {
            icon = i;
            invalidate();
        }
    }

    int icon() {
        return icon;
    }

    void setIconColor(int c) {
        if (color != c) {
            color = c;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int col = color;
        // 收藏红心统一为唯一深红：按下/禁用/复用状态都不做透明变浅，避免出现浅红/深红不一致
        boolean fixedHeart = (icon == Icons.HEART_FILL && (color | 0xFF000000) == U.HEART_RED);
        if (fixedHeart) {
            col = U.HEART_RED;
        } else {
            if (!isEnabled()) col = U.alpha(col, 70);
            else if (isPressed()) col = U.alpha(col, 130);
        }
        Icons.draw(canvas, icon, getWidth(), getHeight(), col);
    }
}