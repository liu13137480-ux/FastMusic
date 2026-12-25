package com.fastmusic.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Outline;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;

/** 系统版本兼容封装：高版本 API 只在实际满足版本时执行，兼容 Android 4.4(19) ~ 18(34+)。 */
final class Compat {
    private Compat() {
    }

    /** 阴影（API 21+），低版本忽略。 */
    static void elev(View v, float px) {
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                v.setElevation(px);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 圆角裁剪（API 21+ 用 Outline；低版本不裁剪但背景圆角仍生效）。 */
    static void roundClip(final View v, final float radiusPx) {
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                v.setClipToOutline(true);
                v.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 沉浸式状态栏：内容延伸到状态栏下方，页面自己按顶部 inset 留出内容区。
     * lightUi=true 时浅色背景用深色状态栏图标（API 23+）。
     * showStatusBar=false 时整体隐藏系统状态栏（默认，更沉浸）。
     */
    static void immersive(Activity a, boolean lightUi) {
        immersive(a, lightUi, a == null || new Prefs(a).statusBarVisible());
    }

    static void immersive(Activity a, boolean lightUi, boolean showStatusBar) {
        if (a == null) return;
        try {
            Window w = a.getWindow();
            if (Build.VERSION.SDK_INT >= 21) {
                w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                        | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN);
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                w.setStatusBarColor(Color.TRANSPARENT);
                w.setNavigationBarColor(Color.TRANSPARENT);
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (!showStatusBar) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN;
                if (lightUi && Build.VERSION.SDK_INT >= 23) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                w.getDecorView().setSystemUiVisibility(flags);
            } else {
                // 4.4：隐藏状态栏走 FULLSCREEN，显示时用半透明状态栏
                if (!showStatusBar) {
                    w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                    w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
                } else {
                    w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                    w.addFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
                }
            }
        } catch (Throwable ignored) {
        }
    }
}