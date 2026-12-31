package com.fastmusic.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** 播放页：竖屏封面缩小 + 歌词在下；横屏左封面右歌词（尺寸全部随屏幕自适应，支持深浅主题）。 */
public class PlayerActivity extends Activity implements PlaybackService.StateListener {
    private static final int M = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int W = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Prefs prefs;
    private Theme th;
    private PlaybackService svc;
    private boolean bound;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private FlowBgView bg;
    private LyricsView lyrics;
    private TextView matchTv;
    private String lastMatchText = "";
    private FrameLayout lyricBox;
    private VinylView vinyl;
    private TextView titleTv, artistTv, curTime, durTime;
    private SeekBar seek;
    private IconView playBtn, modeBtn, prevBtn, nextBtn, favBtn, fxBtn;
    private boolean vinylScrubbing;
    private long vinylScrubTarget;

    private boolean dragging;
    private int[] palette = PaletteUtil.DEFAULT.clone();
    private Song lastSong;
    private Lrc lastLrc;
    private String lastRaw = "";

    private int textCol() {
        return th.dark ? 0xFFF4F7FE : 0xFF171C2B;
    }

    private int subCol() {
        return th.dark ? 0xCCE2E8F5 : 0xB350586C;
    }

    private int iconDim() {
        return th.dark ? 0xE6FFFFFF : 0xCC1A1F2E;
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshProgress();
            updateMatchGate();
            ui.postDelayed(this, 150);
        }
    };

    private final LyricsView.PositionSource posSource = new LyricsView.PositionSource() {
        @Override
        public long position() {
            return svc != null ? svc.position() : 0;
        }

        @Override
        public boolean playing() {
            return svc != null && svc.isPlaying();
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            svc = ((PlaybackService.LocalBinder) service).get();
            bound = true;
            svc.addListener(PlayerActivity.this);
            if (svc.currentSong() == null) {
                finish();
                return;
            }
            updateAll(true);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            svc = null;
            bound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        th = Theme.of(this);
        buildUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, PlaybackService.class), conn, BIND_AUTO_CREATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(ticker);
        if (bound) {
            if (svc != null) svc.removeListener(this);
            unbindService(conn);
            bound = false;
        }
        super.onStop();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        th = Theme.of(this);
        prefs = new Prefs(this);
        lastSong = null;
        buildUi();
        if (svc != null) updateAll(true);
    }

    // ==================== 视图 ====================

    private int d(float dp) {
        return U.dpi(this, dp);
    }

    private int winW = 0, winH = 0;
    private int builtW = 0, builtH = 0;
    private long lastRebuildAt = 0L;
    private boolean rebuildScheduled = false;

    /** 第七十八轮：实际窗口宽高（支持车机桌面非固定比例小窗/PiP，不再用整块屏幕尺寸估算）。 */
    private int sw() {
        if (winW > 0) return winW;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Rect b = getWindowManager().getCurrentWindowMetrics().getBounds();
                if (b.width() > 0) return b.width();
            }
        } catch (Throwable ignored) {
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels;
    }

    private int topPad() {
        return prefs.statusBarVisible() ? U.statusBarHeight(this) : d(8);
    }

    private int sh() {
        if (winH > 0) return winH;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Rect b = getWindowManager().getCurrentWindowMetrics().getBounds();
                if (b.height() > 0) return b.height();
            }
        } catch (Throwable ignored) {
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.heightPixels;
    }

    /** 窗口尺寸变化（小窗拖动改比例、横竖屏、桌面画中画）时按真实窗口重新计算布局。
     *  第八十轮：增加稳定阈值与节流，避免部分车机系统（TS10S Android 12）因状态栏/沉浸式
     *  反复触发 layout 导致 buildUi 无限重建而崩溃。 */
    private void watchWindowSize(final FrameLayout r) {
        r.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int w = right - left, h = bottom - top;
                if (w <= 0 || h <= 0) return;
                int refW = winW > 0 ? winW : builtW;
                int refH = winH > 0 ? winH : builtH;
                int tolW = Math.max(d(20), Math.round(refW * 0.08f));
                int tolH = Math.max(d(20), Math.round(refH * 0.08f));
                if (Math.abs(w - refW) <= tolW && Math.abs(h - refH) <= tolH) {
                    if (winW <= 0) { winW = w; winH = h; }
                    return;
                }
                winW = w;
                winH = h;
                long now = System.currentTimeMillis();
                if (rebuildScheduled || now - lastRebuildAt < 450L) return;
                rebuildScheduled = true;
                lastRebuildAt = now;
                r.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        rebuildScheduled = false;
                        if (isFinishing() || isDestroyed()) return;
                        try {
                            lastSong = null;
                            buildUi();
                            if (svc != null) updateAll(true);
                        } catch (Throwable ignored) {
                        }
                    }
                }, 120L);
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && th != null) Compat.immersive(this, !th.dark);
    }

    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, sp));
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams llp(int w, int h, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.weight = weight;
        return lp;
    }

    private FrameLayout.LayoutParams flp(int w, int h, int gravity) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = gravity;
        return lp;
    }

    private void buildUi() {
        boolean land = U.isLandscape(this);
        builtW = sw();
        builtH = sh();
        Compat.immersive(this, !th.dark);
        root = new FrameLayout(this);
        watchWindowSize(root);

        bg = new FlowBgView(this);
        bg.setDark(th.dark);
        bg.setPalette(palette);
        bg.setAnimate(true);
        root.addView(bg, new FrameLayout.LayoutParams(M, M));

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, th.dark
                ? new int[]{0x33000000, 0x55000000, 0xAA000000}
                : new int[]{0x22FFFFFF, 0x44FFFFFF, 0xB8EEF3FF}));
        root.addView(scrim, new FrameLayout.LayoutParams(M, M));

        FrameLayout content = new FrameLayout(this);
        content.setPadding(0, topPad(), 0, 0);
        root.addView(content, new FrameLayout.LayoutParams(M, M));

        // 与主页关闭按钮/顶栏列表按钮对齐：尺寸一致，距左/右/上边缘统一内缩（不再贴边）
        int mainTopH = (int) U.clamp(sh() * 0.072f, d(48), d(66));
        int topBtn = (int) U.clamp(mainTopH * 0.84f, d(34), d(44));
        int inset = (int) U.clamp(sw() * 0.016f, d(14), d(20));
        int topPad = Math.round(topBtn * 0.235f);
        int topMargin = Math.max(d(6), inset - topPad());
        FrameLayout back = glassBtn(Icons.BACK, textCol(), topBtn, topPad);
        FrameLayout.LayoutParams blp = flp(topBtn, topBtn, Gravity.TOP | Gravity.START);
        blp.leftMargin = inset;
        blp.topMargin = topMargin;
        content.addView(back, blp);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishWithZoom();
            }
        });

        FrameLayout queueBox = glassBtn(Icons.LIST, textCol(), topBtn, topPad);
        FrameLayout.LayoutParams qlp = flp(topBtn, topBtn, Gravity.TOP | Gravity.END);
        qlp.rightMargin = inset;
        qlp.topMargin = topMargin;
        content.addView(queueBox, qlp);
        queueBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showQueueDialog();
            }
        });

        if (land) content.addView(buildLandscape(), new FrameLayout.LayoutParams(M, M));
        else content.addView(buildPortrait(), new FrameLayout.LayoutParams(M, M));

        setContentView(root);
        if (svc != null && lastSong != null) applyPaletteToLyrics();
    }

    /** 与主页一致的玻璃圆形按钮（圆形半透明底 + 细亮边 + 内缩图标）。 */
    private FrameLayout glassBtn(int icon, int color, int sizePx, int padPx) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        IconView iv = new IconView(this, icon, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(M, M);
        lp.setMargins(padPx, padPx, padPx, padPx);
        box.addView(iv, lp);
        return box;
    }

    /** 播放控制玻璃圆钮：图标内缩在玻璃圆底中，整体一套玻璃质感。 */
    private FrameLayout glassControl(IconView icon, int sizePx) {
        FrameLayout box = new FrameLayout(this);
        int fill = th.dark ? 0x3DFFFFFF : 0x66FFFFFF;
        int stroke = th.dark ? 0x66FFFFFF : 0x99FFFFFF;
        box.setBackground(U.oval(fill, 0, stroke, 1));
        U.elev(box, d(3));
        int ip = Math.round(sizePx * 0.22f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(M, M);
        lp.setMargins(ip, ip, ip, ip);
        box.addView(icon, lp);
        return box;
    }

    private SeekBar makeSeek() {
        SeekBar s = new SeekBar(this);
        s.setMax(1000);
        int tint = th.dark ? 0xFFFFFFFF : th.accent;
        if (Build.VERSION.SDK_INT >= 21) {
            // tint 相关方法是 API21+，4.4 用 SeekBar 默认样式
            s.setProgressTintList(ColorStateList.valueOf(tint));
            s.setProgressBackgroundTintList(ColorStateList.valueOf(U.alpha(th.text, 64)));
            s.setThumbTintList(ColorStateList.valueOf(tint));
        }
        s.setSplitTrack(false);
        // 左右留出滑块半径：圆点拖到最左/最右时完整显示，不被 SeekBar 边界裁掉半个
        int thumbPad = Math.max(d(12), Math.round(s.getThumbOffset() * 1.4f));
        s.setPadding(thumbPad, 0, thumbPad, 0);
        s.setThumbOffset(0);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && svc != null) {
                    long dur = svc.duration();
                    curTime.setText(U.mmss(dur * progress / 1000L));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                dragging = false;
                if (svc != null) {
                    long dur = svc.duration();
                    if (dur > 0) svc.seekTo(dur * seekBar.getProgress() / 1000L);
                }
            }
        });
        return s;
    }

    private View makeCover(int sizePx) {
        vinyl = new VinylView(this);
        vinyl.setAccent(th.accent);
        vinyl.setRingColor(U.alpha(th.text, 42));
        vinyl.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        U.elev(vinyl, d(12));
        // 点击圆形封面：直接暂停 / 继续（拖动旋转由 VinylView 内部按移动距离区分，不会误触发点击）
        vinyl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) {
                    svc.toggle();
                    updateAll(false);
                }
            }
        });
        vinyl.setRotateListener(new VinylView.OnRotateListener() {
            @Override
            public void onRotateStart() {
                if (svc == null) return;
                long dur = svc.duration();
                if (dur <= 0) return;
                vinylScrubbing = true;
                dragging = true;
                vinylScrubTarget = svc.position();
            }

            @Override
            public void onRotate(float deltaDeg) {
                if (!vinylScrubbing || svc == null) return;
                long dur = svc.duration();
                if (dur <= 0) return;
                long target = vinylScrubTarget + Math.round(deltaDeg / 360f * dur);
                if (target < 0) target = 0;
                if (target > dur) target = dur;
                vinylScrubTarget = target;
                if (seek != null) seek.setProgress((int) (target * 1000L / dur));
                if (curTime != null) curTime.setText(U.mmss(target));
            }

            @Override
            public void onRotateEnd() {
                if (!vinylScrubbing) return;
                vinylScrubbing = false;
                dragging = false;
                if (svc != null) svc.seekTo(vinylScrubTarget);
            }
        });
        return vinyl;
    }

    private View buildPlayButton(int sizePx) {
        playBtn = new IconView(this, Icons.PLAY, 0xFFFFFFFF);
        FrameLayout box = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{U.alpha(th.accent, 215), U.alpha(th.accent2, 215)});
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(d(1.5f), 0x66FFFFFF);
        box.setBackground(g);
        U.elev(box, d(6));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        int ip = Math.round(sizePx * 0.26f);
        ilp.setMargins(ip, ip, ip, ip);
        box.addView(playBtn, ilp);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.toggle();
            }
        });
        pressFlash(box);
        return box;
    }

    /** 按压明暗反馈：按下变暗、松手恢复，给用户明确的点击成功感知。 */
    private void pressFlash(final View v) {
        if (v == null) return;
        v.setClickable(true);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) view.setAlpha(0.55f);
                else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) view.setAlpha(1f);
                return false;
            }
        });
    }

    private LinearLayout makeProgressRow() {
        // 第十八轮：进度条放在两个时间中间（横向 当前时间 — 进度条 — 总时长），整体与下方按钮行同宽
        LinearLayout pr = new LinearLayout(this);
        pr.setOrientation(LinearLayout.HORIZONTAL);
        pr.setGravity(Gravity.CENTER_VERTICAL);
        curTime = tv("0:00", 22f, subCol(), true);
        curTime.setSingleLine(true);
        curTime.setGravity(Gravity.CENTER);
        curTime.setIncludeFontPadding(false);
        // 固定时间标签宽度：秒数/分钟数字跳动只改文字，不挤占进度条，进度条长短与时间互不影响
        int timeW = Math.max(d(40), (int) Math.ceil(curTime.getPaint().measureText("00:00")) + d(3));
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(timeW, W);
        ctlp.rightMargin = d(8);
        pr.addView(curTime, ctlp);
        seek = makeSeek();
        pr.addView(seek, new LinearLayout.LayoutParams(0, d(40), 1f));
        durTime = tv("0:00", 22f, subCol(), true);
        durTime.setSingleLine(true);
        durTime.setGravity(Gravity.CENTER);
        durTime.setIncludeFontPadding(false);
        LinearLayout.LayoutParams dtlp = new LinearLayout.LayoutParams(timeW, W);
        dtlp.leftMargin = d(8);
        pr.addView(durTime, dtlp);
        return pr;
    }

    private LinearLayout makeControlsRow(int playSizePx) {
        int prevNext = Math.round(playSizePx * 0.78f * 0.95f);
        int small = (int) (playSizePx * 0.58f);
        int gap = Math.max(d(4), Math.round(playSizePx * 0.10f));
        int dim = iconDim();
        LinearLayout cr = new LinearLayout(this);
        cr.setOrientation(LinearLayout.HORIZONTAL);
        cr.setGravity(Gravity.CENTER_VERTICAL);

        // 第三十六轮：恢复播放页左下角播放模式按钮（列表循环 / 单曲循环 / 随机播放），
        // 尺寸与右下角收藏按钮一致，保证上一曲 / 播放 / 下一曲仍居中。
        final int initMode = svc != null ? svc.mode() : prefs.playMode();
        modeBtn = new IconView(this, modeIcon(initMode), dim);
        FrameLayout modeWrap = glassControl(modeBtn, small);
        cr.addView(modeWrap, new LinearLayout.LayoutParams(small, small));
        modeWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.cycleMode();
                int m = svc != null ? svc.mode() : prefs.playMode();
                if (modeBtn != null) modeBtn.setIcon(modeIcon(m));
                String label = m == PlaybackService.MODE_ONE ? "单曲循环"
                        : (m == PlaybackService.MODE_SHUFFLE ? "随机播放" : "列表循环");
                U.toast(PlayerActivity.this, label);
            }
        });
        pressFlash(modeWrap);

        // 第五十四轮：随机（播放模式）按钮右侧增加音质选择按钮（喇叭 + 声波图形图标，样式同左侧随机按钮）
        IconView qualIcon = new IconView(this, Icons.QUALITY, iconDim());
        FrameLayout qualWrap = glassControl(qualIcon, small);
        LinearLayout.LayoutParams qualLp = new LinearLayout.LayoutParams(small, small);
        qualLp.leftMargin = d(4);
        cr.addView(qualWrap, qualLp);
        qualWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showQualityDialog();
            }
        });
        pressFlash(qualWrap);

        View sp1 = new View(this);
        cr.addView(sp1, llp(0, 1, 1));

        prevBtn = new IconView(this, Icons.PREV, textCol());
        FrameLayout prevWrap = glassControl(prevBtn, prevNext);
        cr.addView(prevWrap, new LinearLayout.LayoutParams(prevNext, prevNext));
        prevWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.prev();
            }
        });
        pressFlash(prevWrap);

        int shrunkPlay = Math.round(playSizePx * 0.95f);
        View play = buildPlayButton(shrunkPlay);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(shrunkPlay, shrunkPlay);
        plp.leftMargin = d(12);
        plp.rightMargin = d(12);
        cr.addView(play, plp);

        nextBtn = new IconView(this, Icons.NEXT, textCol());
        FrameLayout nextWrap = glassControl(nextBtn, prevNext);
        cr.addView(nextWrap, new LinearLayout.LayoutParams(prevNext, prevNext));
        nextWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.next(false);
            }
        });
        pressFlash(nextWrap);

        View sp2 = new View(this);
        cr.addView(sp2, llp(0, 1, 1));

        // 第四十六轮：恢复音效按钮（均衡器 / MAX / 混响 / 压限器），开启时图标变主题色
        fxBtn = new IconView(this, Icons.FX, (prefs != null && prefs.fxEnabled()) ? th.accent : dim);
        FrameLayout fxWrap = glassControl(fxBtn, small);
        LinearLayout.LayoutParams fxlp = new LinearLayout.LayoutParams(small, small);
        fxlp.rightMargin = d(8);
        cr.addView(fxWrap, fxlp);
        fxWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFxDialog();
            }
        });
        pressFlash(fxWrap);

        favBtn = new IconView(this, Icons.HEART, dim);
        FrameLayout favWrap = glassControl(favBtn, small);
        cr.addView(favWrap, new LinearLayout.LayoutParams(small, small));
        favWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Song cur = svc != null ? svc.currentSong() : null;
                if (cur == null) return;
                boolean added = FavStore.toggle(PlayerActivity.this, cur);
                updateFavIcon(cur);
                U.toast(PlayerActivity.this, added ? "已收藏" : "已取消收藏");
            }
        });
        return cr;
    }

    private View buildPortrait() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = (int) U.clamp(sw() * 0.045f, d(18), d(34));
        // 第七十八轮：桌面画中画/自由小窗比例不固定，底部留白按窗口真实高度和实际系统 inset 计算；
        // 画中画/小窗没有底部导航栏时不再叠加 navBarHeight，避免底部多出一整块空白。
        boolean pipMode = false, multiMode = false;
        try {
            pipMode = Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode();
            multiMode = Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode();
        } catch (Throwable ignored) {
        }
        boolean compactWindow = pipMode || multiMode || sh() < d(560);
        int insetBottom = 0;
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                android.view.WindowInsets wi = getWindow().getDecorView().getRootWindowInsets();
                if (wi != null) insetBottom = wi.getSystemWindowInsetBottom();
            } catch (Throwable ignored) {
            }
        }
        int bottomPad;
        if (pipMode || multiMode || sh() < 1200) {
            // 第七十九轮：车机桌面小窗/画中画/嵌入式窗口（无底部系统导航栏）一律只留 8dp，
            // 不再拿 navigation_bar_height 资源值硬垫 48dp（嵌入式小窗不报 multiWindow 也照样生效）。
            bottomPad = d(8);
        } else if (insetBottom > 0) {
            bottomPad = insetBottom + d(8);
        } else {
            // 全屏手机：保持原来的底部留白
            bottomPad = U.navBarHeight(this) + d(10);
        }
        col.setPadding(padH, topPad() + d(42), padH, bottomPad);

        int topBtnSpace = (int) U.clamp(Math.min(sw(), sh()) * 0.045f, d(38), d(48));
        int coverSize = (int) Math.min(sw() * 0.58f, sh() * 0.30f);
        coverSize = Math.max(coverSize, (int) (sw() * 0.36f));
        col.addView(makeCover(coverSize));

        titleTv = tv("", 21f, textCol(), true);
        U.marquee(titleTv);
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
        tlp.topMargin = d(16);
        col.addView(titleTv, tlp);

        artistTv = tv("", 13f, subCol(), false);
        U.marquee(artistTv);
        artistTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(M, W);
        alp.topMargin = d(4);
        col.addView(artistTv, alp);

        lyricBox = new FrameLayout(this);
        lyrics = new LyricsView(this);
        lyrics.setSource(posSource);
        lyrics.setSizeSp(prefs.lyricFontSize());
        lyrics.setLyricLayout(prefs.lyricLinesFor(false), prefs.lyricLineHeightDp());
        applyLyricColors();
        lyricBox.addView(lyrics, new FrameLayout.LayoutParams(M, M));
        matchTv = tv("正在匹配音源…", 16f, subCol(), true);
        matchTv.setGravity(Gravity.CENTER);
        matchTv.setPadding(d(18), 0, d(18), 0);
        matchTv.setVisibility(View.GONE);
        U.marquee(matchTv);
        lyricBox.addView(matchTv, new FrameLayout.LayoutParams(M, W, Gravity.CENTER));
        LinearLayout.LayoutParams lylp = new LinearLayout.LayoutParams(M, 0, 1);
        lylp.topMargin = d(2);
        col.addView(lyricBox, lylp);

        col.addView(makeProgressRow(), new LinearLayout.LayoutParams(M, W));

        int playPx = (int) U.clamp(sw() * 0.165f, d(54), d(80));
        LinearLayout cr = makeControlsRow(playPx);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(M, W);
        crlp.topMargin = d(2);
        crlp.bottomMargin = d(4);
        col.addView(cr, crlp);
        return col;
    }

    private View buildLandscape() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padH = (int) U.clamp(sw() * 0.022f, d(22), d(44));
        int topBtnSpace = (int) U.clamp(Math.min(sw(), sh()) * 0.045f, d(38), d(48));
        row.setPadding(padH, d(4) + topBtnSpace / 3, padH, d(8));

        int coverSize = (int) Math.min(sw() * 0.32f, sh() * 0.54f);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout coverWrap = new LinearLayout(this);
        coverWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        coverWrap.addView(makeCover(coverSize));
        left.addView(coverWrap, new LinearLayout.LayoutParams(M, W));

        titleTv = tv("", 20f, textCol(), true);
        U.marquee(titleTv);
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
        tlp.topMargin = d(14);
        left.addView(titleTv, tlp);

        artistTv = tv("", 12.5f, subCol(), false);
        U.marquee(artistTv);
        artistTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(M, W);
        alp.topMargin = d(3);
        left.addView(artistTv, alp);

        LinearLayout pr = makeProgressRow();
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(M, W);
        prlp.topMargin = d(12);
        left.addView(pr, prlp);

        int playPx = (int) U.clamp(sh() * 0.085f, d(52), d(74));
        LinearLayout cr = makeControlsRow(playPx);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(M, W);
        crlp.topMargin = d(6);
        left.addView(cr, crlp);

        row.addView(left, new LinearLayout.LayoutParams(0, W, 42f));

        lyricBox = new FrameLayout(this);
        lyrics = new LyricsView(this);
        lyrics.setSource(posSource);
        lyrics.setSizeSp(Math.min(108, prefs.lyricFontSize() + 5));
        lyrics.setLyricLayout(prefs.lyricLinesFor(true), prefs.lyricLineHeightDp());
        applyLyricColors();
        lyricBox.addView(lyrics, new FrameLayout.LayoutParams(M, M));
        matchTv = tv("正在匹配音源…", 17f, subCol(), true);
        matchTv.setGravity(Gravity.CENTER);
        matchTv.setPadding(d(20), 0, d(20), 0);
        matchTv.setVisibility(View.GONE);
        U.marquee(matchTv);
        lyricBox.addView(matchTv, new FrameLayout.LayoutParams(M, W, Gravity.CENTER));
        LinearLayout.LayoutParams lylp = new LinearLayout.LayoutParams(0, M, 58f);
        lylp.leftMargin = (int) U.clamp(sw() * 0.018f, d(16), d(34));
        row.addView(lyricBox, lylp);
        return row;
    }

    // ==================== 状态联动 ====================

    private int modeIcon(int mode) {
        if (mode == PlaybackService.MODE_ONE) return Icons.MODE_ONE;
        if (mode == PlaybackService.MODE_SHUFFLE) return Icons.MODE_SHUFFLE;
        return Icons.MODE_LOOP;
    }

    @Override
    public void onBackPressed() {
        finishWithZoom();
    }

    /** 后退时整体缩小并淡出到音乐条位置，与主页打开时的放大动画呼应。 */
    private void finishWithZoom() {
        if (isFinishing()) return;
        finish();
        overridePendingTransition(0, R.anim.zoom_out);
    }

    @Override
    public void onPlaybackState() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                updateAll(false);
            }
        });
    }

    private void updateAll(boolean force) {
        if (svc == null) return;
        Song cur = svc.currentSong();
        if (cur == null) {
            finish();
            return;
        }
        titleTv.setText(cur.titleText());
        artistTv.setText(cur.artistText());

        if (force || lastSong == null || lastSong.id != cur.id) {
            lastSong = cur;
            onSongChanged(cur);
        }
        Lrc l = svc.lyric();
        String raw = svc.lyricRaw();
        if (l != lastLrc || (raw == null ? "" : raw) != (lastRaw == null ? "" : lastRaw)) {
            lastLrc = l;
            lastRaw = raw == null ? "" : raw;
            lyrics.setLrc(l, lastRaw);
        }
        playBtn.setIcon(svc.isPlayingOrLoading() ? Icons.PAUSE : Icons.PLAY);
        updateMatchGate();
        if (modeBtn != null) modeBtn.setIcon(modeIcon(svc.mode()));
        updateFavIcon(cur);
        updateFxIcon();
        refreshProgress();
    }

    /** 匹配成功前隐藏歌词，改为显示匹配过程（正在匹配 / 音源数 / 延迟 / 相似度）；成功提示后恢复歌词。 */
    private void updateMatchGate() {
        if (svc == null || lyrics == null || matchTv == null) return;
        String mt = svc.matchDisplayText();
        if (mt != null && !mt.isEmpty()) {
            // 第三十四轮：匹配进度文字未变化时不重复 setText，避免跑马灯被反复重置造成抖动
            if (!mt.contentEquals(lastMatchText)) {
                lastMatchText = mt;
                matchTv.setText(mt);
            }
            matchTv.setVisibility(View.VISIBLE);
            lyrics.setVisibility(View.INVISIBLE);
        } else {
            lastMatchText = "";
            matchTv.setVisibility(View.GONE);
            lyrics.setVisibility(View.VISIBLE);
        }
    }

    private void onSongChanged(final Song cur) {
        lyrics.setLrc(null, "");
        lastLrc = null;
        lastRaw = "";
        Bitmap b = svc.cover();
        if (b == null) b = CoverLoader.peek(cur.id);
        if (b != null) {
            applyCover(cur, b);
        } else {
            if (vinyl != null) {
                vinyl.setCover(null);
                vinyl.setAccent(th.accent);
            }
            palette = PaletteUtil.DEFAULT.clone();
            bg.setPalette(palette);
            applyPaletteToLyrics();
            final long want = cur.id;
            CoverLoader.loadAsync(this, cur, new CoverLoader.Callback() {
                @Override
                public void onCover(Song s, Bitmap bm) {
                    if (bm != null && s.id == want && lastSong != null && lastSong.id == want) {
                        applyCover(s, bm);
                    }
                }
            });
        }
    }

    private void applyCover(Song s, Bitmap bm) {
        palette = PaletteUtil.from(bm);
        if (vinyl != null) {
            vinyl.setCover(bm);
            vinyl.setAccent(palette[0]);
        }
        bg.setPalette(palette);
        applyPaletteToLyrics();
    }

    private void applyLyricColors() {
        if (lyrics == null) return;
        // 歌词颜色独立于主题：当前歌词颜色 / 准备歌词颜色，均由设置里的同一套色卡选择
        int active = prefs == null ? 0xFF007AFF : prefs.lyricCurrentColor();
        int next = prefs == null ? 0xFF8E8E93 : prefs.lyricNextColor();
        lyrics.setColors(active, next);
        lyrics.setRainbow(prefs != null && prefs.lyricRainbow());
    }

    private void applyPaletteToLyrics() {
        applyLyricColors();
    }

    private void updateFavIcon(Song cur) {
        boolean fav = cur != null && FavStore.isFav(this, cur);
        favBtn.setIcon(fav ? Icons.HEART_FILL : Icons.HEART);
        favBtn.setIconColor(fav ? U.HEART_RED : iconDim());
    }

    private void updateFxIcon() {
        if (fxBtn == null || prefs == null) return;
        fxBtn.setIconColor(prefs.fxEnabled() ? th.accent : iconDim());
    }

    private void showFxDialog() {
        if (isFinishing() || prefs == null) return;
        FxDialog.show(root, th, prefs, svc, new Runnable() {
            @Override
            public void run() {
                updateFxIcon();
            }
        });
    }

    // ==================== 第五十四轮：音质选择 ====================

    private static final String[] QUALITY_NAMES = {"自动", "128K", "320K", "FLAC", "FLAC 24bit"};
    private static final String[] QUALITY_ITEMS = {
            "自动 · 先 320K，再 FLAC",
            "128K · MP3 · 128 kbps",
            "320K · MP3 · 320 kbps",
            "FLAC · 无损 · 约 900 kbps",
            "FLAC 24bit · 无损 · 约 2000 kbps"
    };

    private void showQualityDialog() {
        if (isFinishing() || svc == null) return;
        final Song cur = svc.currentSong();
        if (cur == null) return;
        if (cur.online) showOnlineQualityDialog(cur);
        else showLocalQualityDialog(cur);
    }

    /** 本地歌曲：显示格式、码率、文件大小、具体文件位置。 */
    private void showLocalQualityDialog(final Song s) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int kb = s.bitrateKbps();
        String br = kb > 0 ? kb + " kbps" : "未知";
        String sz = fmtSize(s.size);
        String loc = (s.path != null && !s.path.isEmpty()) ? s.path
                : (s.uri != null && !s.uri.isEmpty() ? s.uri : "未知");
        addQualityInfoRow(panel, "格式", s.format(), true);
        addQualityInfoRow(panel, "码率", br, false);
        addQualityInfoRow(panel, "文件大小", sz, false);
        addQualityInfoRow(panel, "文件位置", loc, false);
        AppDialog.create(this, th).title("音质").view(panel)
                .button("确定", AppDialog.POSITIVE, null).show(root);
    }

    private void addQualityInfoRow(LinearLayout parent, String label, String value, boolean first) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        TextView l = tv(label, 13f, subCol(), false);
        l.setSingleLine(true);
        row.addView(l, new LinearLayout.LayoutParams(d(70), W));
        TextView v = tv(value == null || value.isEmpty() ? "未知" : value, 13.5f, textCol(), true);
        v.setLineSpacing(0f, 1.2f);
        row.addView(v, new LinearLayout.LayoutParams(0, W, 1f));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
        rlp.topMargin = first ? 0 : d(8);
        parent.addView(row, rlp);
    }

    private static String qualityKeyForPref(int pref) {
        switch (pref) {
            case 1:
                return "128k";
            case 2:
                return "320k";
            case 3:
                return "flac";
            case 4:
                return "flac24bit";
            default:
                return null;
        }
    }

    /** 音质档位 → 格式 / 码率说明；未知档位返回 null。 */
    private static String qualityDesc(String q) {
        if ("128k".equals(q)) return "128K · MP3 · 128 kbps";
        if ("320k".equals(q)) return "320K · MP3 · 320 kbps";
        if ("flac".equals(q)) return "FLAC · 无损 · 约 900 kbps";
        if ("flac24bit".equals(q)) return "FLAC 24bit · 无损 · 约 2000 kbps";
        return null;
    }

    /** 在线（音源）歌曲：显示当前播放的格式码率，可手动选择播放音质档位。 */
    private void showOnlineQualityDialog(final Song cur) {
        final int sel = safeQuality(prefs != null ? prefs.audioQuality() : 0);
        String cq = cur.resolvedQuality;
        if (cq == null && svc != null && prefs != null) cq = SourceApi.cachedQuality(cur, prefs);
        String curDesc = qualityDesc(cq);
        String msg = "当前播放：" + (curDesc != null ? curDesc : "自动匹配（先 320K，再 FLAC）")
                + "\n手动选择后按所选档位重新匹配并继续播放";
        AppDialog.create(this, th)
                .title("音质选择")
                .message(msg)
                .items(QUALITY_ITEMS, sel, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        int q = safeQuality(which);
                        if (q == sel) return;
                        if (prefs != null) prefs.setAudioQuality(q);
                        if (svc != null) svc.switchOnlineQuality(q);
                        U.toast(PlayerActivity.this, "正在切换音质：" + QUALITY_NAMES[q]);
                    }
                })
                .show(root);
    }

    private static int safeQuality(int v) {
        return Math.max(0, Math.min(4, v));
    }

    private static String fmtSize(long b) {
        if (b <= 0) return "未知";
        if (b >= 1L << 30) return String.format(java.util.Locale.US, "%.2f GB", b / (double) (1L << 30));
        if (b >= 1L << 20) return String.format(java.util.Locale.US, "%.1f MB", b / (double) (1L << 20));
        if (b >= 1L << 10) return String.format(java.util.Locale.US, "%.0f KB", b / (double) (1L << 10));
        return b + " B";
    }

    private void refreshProgress() {
        if (svc == null || svc.currentSong() == null) return;
        long dur = svc.duration();
        long pos = svc.position();
        if (!dragging) {
            seek.setProgress(dur > 0 ? (int) Math.max(0, Math.min(1000, pos * 1000L / dur)) : 0);
            curTime.setText(U.mmss(pos));
        }
        durTime.setText(U.mmss(dur));
        if (vinyl != null) vinyl.setPlaying(svc.isPlaying());
    }

    private void showQueueDialog() {
        if (svc == null) return;
        final List<Song> q = new ArrayList<>(svc.queue());
        if (q.isEmpty()) return;
        String[] names = new String[q.size()];
        int idx = svc.index();
        for (int i = 0; i < q.size(); i++) {
            names[i] = (i == idx ? "▶ " : "    ") + q.get(i).titleText() + " - " + q.get(i).artistText();
        }
        AppDialog.create(this, th)
                .title("播放队列 · " + svc.queueName())
                .items(names, idx, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        if (svc != null && which >= 0 && which < q.size()) svc.playAt(which);
                    }
                })
                // 第三十七轮：删除播放队列弹窗左下角「关闭」按钮，点击弹窗外空白或歌曲条目即可关闭
                .show(root);
    }
}