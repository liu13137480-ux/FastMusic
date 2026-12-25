package com.fastmusic.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 主界面（第三轮）：
 * 横屏 = 左侧整条常驻侧栏（无圆角，左上角「关闭」文字按钮）+ 右侧内容（顶栏玻璃图标 + 列表/方格切换 + 右侧 A-Z 索引）
 *        + 底部流动光效迷你播放条（上一曲/播放/下一曲 + 最底部进度线）；
 * 竖屏 = 抽屉式侧栏 + 内容 + 底部迷你播放条。默认浅色主题，色卡可换主题色。
 */
public class MainActivity extends Activity implements PlaybackService.StateListener {
    private static final int REQ_PERM = 100;
    private static final int REQ_PERM_NOTI = 101;
    private boolean lastStorageOk;
    private static final int M = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int W = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final int[] THEME_COLORS = {
            0xFF007AFF, 0xFF34C759, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00,
            0xFFAF52DE, 0xFFFF2D55, 0xFF5AC8FA, 0xFF8E8E93, 0xFFA2845E,
            0xFF30B0C7, 0xFF5856D6, 0xFFFF9F0A, 0xFFA3E635, 0xFFE11D48,
            0xFF7C4DFF, 0xFFB8860B
    };

    /** 歌词色卡：第一格固定纯黑，随后与主题预设色一致；不受主题色控制。 */
    private static final int[] LYRIC_COLORS = {
            0xFF000000, 0xFF007AFF, 0xFF34C759, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00,
            0xFFAF52DE, 0xFFFF2D55, 0xFF5AC8FA, 0xFF8E8E93, 0xFFA2845E,
            0xFF30B0C7, 0xFF5856D6, 0xFFFF9F0A, 0xFFA3E635, 0xFFE11D48,
            0xFF7C4DFF, 0xFFB8860B
    };

    private interface OnPick {
        void pick(int which);
    }

    private interface PrefSetter {
        void set(boolean v);
    }

    private Prefs prefs;
    private Theme th;
    private boolean landscape;
    private boolean sidebarOpen = true;

    // service
    private PlaybackService svc;
    private boolean bound;
    private boolean pendingPlay;
    private List<Song> pendingList;
    private int pendingIndex;
    private String pendingName;

    // root views
    private FrameLayout root;
    private FlowBgView flow;
    private LinearLayout column, topRow, rightCol;
    private View sidebar;
    private LinearLayout topBar, searchRow, topLeftHost, topToolsHost;
    private HorizontalScrollView topToolsScroll;
    private FrameLayout catAlbumBtn, catArtistBtn, catFolderBtn, catFavBtn;
    private String localCatMode = "album", localCatGroup = null;
    private final List<FrameLayout> localCatBtns = new ArrayList<>();
    private TextView topTitle, topSub, searchCancel;
    private EditText searchEdit;
    private View menuBtn;
    private View topBackBtn;
    private FrameLayout viewToggleSlot;
    private LinearLayout playlistToolsSlot, chartToolsSlot, localToolsSlot, favToolsSlot;
    private FrameLayout favSelectBtn, favDeleteBtn, favBackBtn, favDownloadBtn;
    private IconView favSelectIcon, favDeleteIcon;
    private final java.util.List<FlowDrawable> glassDrawables = new ArrayList<>();
    private View importHintView;
    private TextView importHintTv;
    private boolean importRunning = false;
    private boolean favBatchDownloading = false;
    private final java.util.List<Song> favBatchQueue = new ArrayList<>();
    private int favBatchTotal = 0, favBatchDone = 0, favBatchFail = 0;
    private AppDialog termsDialog;
    private boolean startedAfterTerms;
    private String mainTitle = "主界面";
    private boolean playerStartDone = false;
    private PlaylistStore.Playlist actionPlaylist = null;
    private long lastAnchorSongId = Long.MIN_VALUE;
    private final java.util.List<Runnable> detailRowUpdaters = new ArrayList<>();
    private boolean matchRefreshPending = false;
    private FrameLayout selectBtn, deleteBtn;
    private IconView selectIcon, deleteIcon;
    private boolean selectingLocal = false;
    private final java.util.HashSet<String> selectedLocalKeys = new java.util.HashSet<>();
    private Switch rainbowSwitch;
    private final java.util.List<Runnable> lyricColorRefreshers = new ArrayList<>();
    private IconView viewToggleIcon;
    private FrameLayout body, pageBox, miniWrap, miniCard, miniPlayBox;
    private ListView listView;
    private GridView gridView;
    private AzIndexBar azBar;
    private TextView azBubble;
    private LinearLayout emptyView;
    private TextView emptyTitle, emptySub, emptyBtn;
    private VinylView miniCover;
    private TextView miniTitle, miniArtist, miniTime, miniMatch;
    private KaraokeTextView miniLyric;
    private static final String[] IDLE_POEMS = new String[]{
            "锦瑟无端五十弦，一弦一柱思华年。",
            "泉迸幽音离石底，松含细韵在霜枝。",
            "响遏行云横碧落，清和冷月到帘栊。",
            "风飘律吕相和切，月傍关山几处明。"
    };
    private final String idlePoem = IDLE_POEMS[new java.util.Random().nextInt(IDLE_POEMS.length)];
    private boolean miniScrubbing = false;
    private boolean uiActive = false;
    private IconView miniPlayBtn, miniNextBtn, miniPrevBtn;
    private ProgressLine miniProg;
    private FlowDrawable miniFlow;
    private long miniCoverId = -1;

    // 在线（二期）：搜索 / 榜单 / 下载 / 歌单
    private final List<Song> onlineResults = new ArrayList<>();
    private String onlineQueryFor = "";
    private boolean onlineLoading = false;
    private LinearLayout suggestPanel;
    private String songListKey = "";
    private String songListLabel = "";
    private String songListArtist = "";
    private String songListAlbum = "";
    private final ExecutorService netPool = Executors.newSingleThreadExecutor();

    // 在线榜单状态：平台筛选 + 当前打开的榜单 + 缓存
    private static final class BoardRef {
        final LxApi.Board board;
        BoardRef(LxApi.Board b) { board = b; }
    }
    private LxApi.Board chartOpenBoard = null;
    private String chartPlat = "tx";
    private static boolean lxRefreshing = false;
    private static boolean lxStartupDone = false;
    private static long lxRefreshedAt = 0L;
    private String chartLoadingKey = null;
    private final java.util.HashMap<String, List<Song>> chartCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, String> chartCoverCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, ImageView> chartCoverViews = new java.util.HashMap<>();
    private final java.util.HashSet<String> chartCoverLoading = new java.util.HashSet<>();
    private final ExecutorService chartCoverPool = Executors.newFixedThreadPool(3);
    private final java.util.HashMap<String, Integer> chartCountCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, TextView> chartCountViews = new java.util.HashMap<>();
    private final java.util.HashSet<String> chartCountLoading = new java.util.HashSet<>();
    private final ExecutorService chartCountPool = Executors.newFixedThreadPool(3);
    private ChartRefreshView chartRefresh;
    private LinearLayout chartListContainer;

    // 歌单（本地持久化）
    private List<PlaylistStore.Playlist> playlists = new ArrayList<>();
    private long playlistOpenId = -1;
    /** 我的歌单详情来源页：从主界面进入时返回主界面，而非歌单页。 */
    private String playlistReturnPage = "playlist";
    private String queueNameOverride = null;
    // 歌单页：local=我的歌单；tx/kg/kw/wy/mg=对应平台推荐歌单
    private String plMode = "local";
    private String plLoadingMode = null;
    private String plLoadingKey = null;
    private final java.util.HashMap<String, List<LxApi.Pl>> lxPlCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> lxPlPage = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> lxPlCachePage = new java.util.HashMap<>();
    private static final int LX_PL_MAX_PAGE = 100;
    private String lxPlOpenPlatform = null, lxPlOpenId = null, lxPlOpenName = null;
    private String lxPlSongsLoadingKey = null;
    private final java.util.HashMap<String, List<Song>> lxPlSongsCache = new java.util.HashMap<>();
    private final Runnable onlineDebounce = new Runnable() {
        @Override
        public void run() {
            final String q = query == null ? "" : query.trim();
            if (!searching || q.isEmpty() || prefs == null || !prefs.onlineSearch()) return;
            if (!OnlineApi.isNetworkAvailable(MainActivity.this)) return;
            if (q.equals(onlineQueryFor) && !onlineResults.isEmpty()) return;
            onlineLoading = true;
            onlineQueryFor = q;
            onlineResults.clear();
            applyCurrentList();
            netPool.execute(new Runnable() {
                @Override
                public void run() {
                    final List<Song> res = OnlineApi.search(q, 20);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            String cur = query == null ? "" : query.trim();
                            if (!searching || !q.equals(cur)) return;
                            onlineResults.clear();
                            onlineResults.addAll(res);
                            onlineLoading = false;
                            onlineQueryFor = q;
                            applyCurrentList();
                        }
                    });
                }
            });
        }
    };

    // portrait overlay drawer
    private FrameLayout drawerRoot;
    private View drawerDim;
    private final Map<String, DrawerItem> menuItems = new HashMap<>();

    // list
    private final List<Song> shown = new ArrayList<>();
    private SongAdapter adapter;
    private GridAdapter gridAdapter;
    private final Map<Long, String> initialCache = new HashMap<>();
    private String page = "home";
    private String pageBeforeSearch = "local";
    private String query = "";
    private boolean searching = false;
    private boolean scanning = false;
    private boolean autoStartDone = false;
    private TextView refreshHeader;
    private int refreshHeaderH;
    private PullBounce listBounce, gridBounce;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService scanPool = Executors.newSingleThreadExecutor();

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateMiniProgress();
            // 不能依赖 bound：从播放页返回时 onResume 的第一次 tick 可能早于 onServiceConnected，
            // 早先 if (bound) 会让 ticker 提前断掉，导致音乐条时间停在 0:00、迷你歌词不动。
            if (uiActive) ui.postDelayed(this, 500);
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            svc = ((PlaybackService.LocalBinder) service).get();
            bound = true;
            svc.addListener(MainActivity.this);
            // 服务连接成功后确保进度 ticker 一定在跑（修复返回主界面后时间停在 0:00 / 歌词不动）
            ui.removeCallbacks(ticker);
            ui.post(ticker);
            refreshNowPlaying();
            if (pendingPlay) {
                pendingPlay = false;
                doPendingPlay();
            }
            maybeAutoPlayOnStart();
            maybeOpenPlayerStartFromDefault();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            svc = null;
            bound = false;
        }
    };

    private static final class DrawerItem {
        LinearLayout row;
        IconView icon;
        TextView label;
    }

    // ==================== 生命周期 ====================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        Zh.setEnabled(prefs.t2s());
        th = Theme.of(this);
        landscape = U.isLandscape(this);
        Compat.immersive(this, !th.dark);
        buildUi();
        setContentView(root);
        if (!prefs.agreedTerms()) {
            showTermsDialog();
            return;
        }
        startAfterAgreement();
    }

    /** 同意用户协议后才启动播放服务与页面初始化。 */
    private void startAfterAgreement() {
        if (startedAfterTerms) return;
        startedAfterTerms = true;
        // 软件启动默认：主界面 / 歌单 / 榜单 / 本地 / 播放页面
        String start = prefs.startPage();
        if ("player".equals(start)) {
            page = "home";
            selectPage("home", false);
        } else {
            selectPage(start, false);
        }
        if (!hasAudioPerm()) {
            if (Build.VERSION.SDK_INT >= 23) requestPermissions(neededPerms(), REQ_PERM);
        } else if (Library.count() == 0) {
            scanAsync();
        } else if (isListPage()) {
            applyCurrentList();
        }
        // 第二十八轮：内置音源已移除，不再自动刷新或预热任何内置音源
        SourceApi.warmup(this, prefs);
        OnlineCache.trimAsync(this);
    }

    /** 首次打开软件：必须同意“24 小时内删除、仅供学习研究”的用户协议后才能使用。 */
    private void showTermsDialog() {
        TextView body = new TextView(this);
        body.setText("欢迎使用极速音乐。请在使用前仔细阅读并同意以下条款：\n\n"
                + "1. 本软件完全免费，仅供个人对音频播放技术的学习、研究与交流使用，不得用于任何商业用途或违法用途。\n\n"
                + "2. 本软件不内置任何在线音源，不提供、不存储、不传播任何音乐内容。在线播放所需音源均由用户自行手动添加，用户应确保所添加音源及所访问内容的来源合法，并自行承担相应责任。\n\n"
                + "3. 在线缓存、歌词、封面等临时数据仅用于提升加载速度，将在 24 小时内自动清理；请于 24 小时内删除相关临时文件，切勿长期保存或传播。\n\n"
                + "4. 如权利人认为相关内容侵犯其合法权益，请联系删除，我们将及时处理。\n\n"
                + "点击「同意并继续」即表示你已阅读、理解并同意本协议全部内容；如不同意，请退出并停止使用本软件。");
        body.setTextColor(th.text);
        body.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 13.5f));
        body.setLineSpacing(0f, 1.35f);
        body.setPadding(d(4), d(4), d(4), d(4));
        body.setHeight(d(300));
        body.setVerticalScrollBarEnabled(true);
        body.setMovementMethod(android.text.method.ScrollingMovementMethod.getInstance());
        termsDialog = AppDialog.create(this, th)
                .title("用户协议与免责声明")
                .wide()
                .view(body)
                .cancelable(false)
                .button("不同意并退出", AppDialog.NEUTRAL, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        termsDialog = null;
                        finishAffinity();
                    }
                })
                .button("同意并继续", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        termsDialog = null;
                        prefs.setAgreedTerms(true);
                        startAfterAgreement();
                        // onStart/onResume 在协议弹窗期间已提前 return，此处补上服务绑定与界面刷新
                        uiActive = true;
                        bindService(new Intent(MainActivity.this, PlaybackService.class), conn, BIND_AUTO_CREATE);
                        if (miniFlow != null) miniFlow.setVisible(true, false);
                        ui.removeCallbacks(ticker);
                        ui.post(ticker);
                    }
                });
        termsDialog.show(root);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!prefs.agreedTerms()) return;
        uiActive = true;
        bindService(new Intent(this, PlaybackService.class), conn, BIND_AUTO_CREATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!prefs.agreedTerms()) return;
        if (svc != null) refreshNowPlaying();
        if ("perm".equals(page)) showCustomPage(buildPermPage());
        boolean ok = hasAudioPerm();
        if (ok && (!lastStorageOk || Library.count() == 0) && !scanning) scanAsync();
        lastStorageOk = ok;
        if (miniFlow != null) miniFlow.setVisible(true, false);
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onStop() {
        uiActive = false;
        ui.removeCallbacks(ticker);
        if (miniFlow != null) miniFlow.setVisible(false, false);
        if (svc != null) svc.saveProgress();
        if (bound) {
            if (svc != null) svc.removeListener(this);
            unbindService(conn);
            bound = false;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        scanPool.shutdownNow();
        netPool.shutdownNow();
        ui.removeCallbacks(onlineDebounce);
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Compat.immersive(this, th == null || !th.dark);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean wasSearching = searching;
        String savedPage = page;
        String savedQuery = query;
        rebuildUi();
        if (wasSearching) {
            openSearch();
            if (savedQuery != null && !savedQuery.isEmpty()) searchEdit.setText(savedQuery);
        } else {
            selectPage(savedPage, false);
        }
        refreshNowPlaying();
    }

    @Override
    public void onBackPressed() {
        if (!prefs.agreedTerms()) {
            return;
        }
        if (drawerRoot != null && drawerRoot.getVisibility() == View.VISIBLE) {
            closeDrawer();
            return;
        }
        if (searching) {
            closeSearch();
            return;
        }
        if ("chart".equals(page) && chartOpenBoard != null) {
            closeChartDetail();
            return;
        }
        if (isPlaylistDetail()) {
            closePlaylistDetail();
            return;
        }
        if ("songlists".equals(page)) {
            closeSongLists();
            return;
        }
        if ("localcat".equals(page)) {
            closeLocalCat();
            return;
        }
        // 返回上一级：统一回到主界面（当前歌单歌曲列表）
        if (!"home".equals(page)) {
            selectPage("home", false);
            return;
        }
        super.onBackPressed();
    }

    /** 主题 / 主题色变化后整体重建（保留当前页面与会话）。 */
    private void rebuildUi() {
        boolean wasSearching = searching;
        String savedPage = page;
        String savedQuery = query;
        landscape = U.isLandscape(this);
        if (landscape) sidebarOpen = true;
        th = Theme.of(this);
        prefs = new Prefs(this);
        Zh.setEnabled(prefs.t2s());
        Compat.immersive(this, !th.dark);
        buildUi();
        setContentView(root);
        if (wasSearching) {
            openSearch();
            if (savedQuery != null && !savedQuery.isEmpty()) searchEdit.setText(savedQuery);
        } else {
            selectPage(savedPage, false);
        }
        refreshNowPlaying();
        if (bound && svc != null) {
            svc.removeListener(this);
            svc.addListener(this);
        }
    }

    // ==================== 尺寸工具 ====================

    private int d(float dp) {
        return U.dpi(this, dp);
    }

    private int sw() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels;
    }

    private int sh() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.heightPixels;
    }

    /** 顶部安全留白：状态栏显示时=状态栏高度；隐藏时（默认）只留一点呼吸空间。 */
    private int topPad() {
        return prefs.statusBarVisible() ? U.statusBarHeight(this) : d(8);
    }

    /** 横屏侧栏宽度：比最初 296dp 收窄 40% 左右，并随屏宽自适应（148~200dp）。 */
    private int sidebarWidth() {
        return (int) U.clamp(sw() * 0.142f, d(148), d(200));
    }

    private int portraitDrawerWidth() {
        // 第三十二轮：竖屏抽屉在原 80%/304dp 基础上缩减 60%（宽度变为原来的 40%，上限约 122dp）
        return (int) Math.min(sw() * 0.32f, d(122));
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

    // ==================== 界面搭建 ====================

    private void buildUi() {
        root = new FrameLayout(this);
        glassDrawables.clear();
        flow = new FlowBgView(this);
        flow.setDark(th.dark);
        flow.setPalette(stagePalette());
        flow.setAnimate(prefs.flowAnim());
        root.addView(flow, new FrameLayout.LayoutParams(M, M));

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{th.scrimTop, th.scrimMid, th.scrimBottom}));
        root.addView(scrim, new FrameLayout.LayoutParams(M, M));

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        // 顶部不再整体留出状态栏；第三十一轮：竖屏去掉音乐条下方的导航栏空白，让音乐条下沉到屏幕底部（只保留与顶栏一致的 8dp 视觉留白）
        column.setPadding(0, 0, 0, 0);

        topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        sidebar = buildSidebar();
        if (landscape) {
            // 横屏：侧栏是一条从顶到底的整条（无圆角），右侧为内容 + 底部播放条
            if (sidebarOpen) topRow.addView(sidebar, new LinearLayout.LayoutParams(sidebarWidth(), M));
            topRow.addView(buildRightWrap(), new LinearLayout.LayoutParams(0, M, 1));
            column.addView(topRow, new LinearLayout.LayoutParams(M, 0, 1));
        } else {
            column.addView(buildRightWrap(), new LinearLayout.LayoutParams(M, 0, 1));
        }
        root.addView(column, new FrameLayout.LayoutParams(M, M));

        // 竖屏抽屉（横屏侧栏固定显示，不用抽屉）
        drawerRoot = new FrameLayout(this);
        drawerRoot.setVisibility(View.GONE);
        if (!landscape) {
            drawerDim = new View(this);
            drawerDim.setBackgroundColor(0x99000000);
            drawerDim.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeDrawer();
                }
            });
            drawerRoot.addView(drawerDim, new FrameLayout.LayoutParams(M, M));
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(portraitDrawerWidth(), M);
            plp.gravity = Gravity.START;
            drawerRoot.addView(sidebar, plp);
        }
        root.addView(drawerRoot, new FrameLayout.LayoutParams(M, M));
    }

    private View buildRightWrap() {
        // 列表/内容铺满整列，底部播放条浮在上层：半透明玻璃质感，列表可从下方透出
        FrameLayout wrap = new FrameLayout(this);
        rightCol = buildRightCol();
        wrap.addView(rightCol, new FrameLayout.LayoutParams(M, M));
        miniWrap = buildMiniBar();
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(M, miniHeight() + d(8));
        mlp.gravity = Gravity.BOTTOM;
        // 竖屏让音乐条下沉：贴底后额外留 4dp + 卡片自身 4dp 阴影留白 = 与顶栏一致的 8dp 视觉间距
        if (!landscape) mlp.bottomMargin = d(4);
        wrap.addView(miniWrap, mlp);
        return wrap;
    }

    private int miniHeight() {
        return (int) U.clamp(sh() * 0.058f, d(58), d(72));
    }

    private int[] stagePalette() {
        int a = th.accent, b = th.accent2;
        if (th.dark) return new int[]{a, b, 0xFF0F1A3A, U.mix(a, 0xFFFF5FA8, 0.55f)};
        return new int[]{
                U.mix(a, 0xFFFFFFFF, 0.55f),
                U.mix(b, 0xFFFFFFFF, 0.62f),
                0xFFF0F4FF,
                U.mix(U.mix(a, 0xFFFF8FC7, 0.5f), 0xFFFFFFFF, 0.45f)};
    }

    /** 第三十三轮：主题玻璃效果（透明/磨砂/液态玻璃）统一底色，默认 0 时与顶栏、播放条当前 0xB8FFFFFF 效果一致。 */
    private int glassBaseColor() {
        int base = th.dark ? U.alpha(th.panelSolid, 180) : 0xB8FFFFFF;
        int a = (base >>> 24) & 0xFF;
        int t = prefs.glassTransparency();
        // 0% 保持当前透明度；100% 降至约 50/255，透出更多背景流光
        int na = Math.round(a - (a - 50) * (t / 100f));
        return U.alpha(base, Math.max(50, Math.min(a, na)));
    }

    /** 创建并登记一块玻璃面板背景；主题设置里的透明/磨砂/液态玻璃滑条变化时实时更新。 */
    private FlowDrawable newGlass(float radiusPx, float strokePx, int strokeColor, float shadowPadPx) {
        FlowDrawable d = new FlowDrawable(glassBaseColor(), th.accent, th.accent2, radiusPx, strokePx,
                strokeColor, shadowPadPx, prefs.glassFrost(), prefs.glassLiquid());
        glassDrawables.add(d);
        return d;
    }

    private void applyGlassStyle() {
        int base = glassBaseColor();
        int f = prefs.glassFrost();
        int l = prefs.glassLiquid();
        for (int i = 0; i < glassDrawables.size(); i++) {
            try {
                glassDrawables.get(i).setGlassStyle(base, f, l);
            } catch (Throwable ignored) {
            }
        }
        // 竖屏抽屉里的侧栏背景也需要同步（横屏侧栏在 glassDrawables 中）
        if (drawerRoot != null && sidebar != null && sidebar.getParent() == drawerRoot) {
            // 同一个 sidebar 的 FlowDrawable 已登记，无需额外处理
        }
    }

    // ---------- 侧栏 ----------

    private View buildSidebar() {
        FrameLayout box = new FrameLayout(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        FlowDrawable bg;
        if (landscape) {
            // 第三十三轮：菜单栏整体改为与播放条一致的半透明流光玻璃（无圆角，整条从顶到底）
            bg = newGlass(0f, d(1), U.alpha(th.text, 26), 0f);
            panel.setPadding(0, topPad(), 0, d(12));
        } else {
            // 竖屏抽屉：与播放条一致的圆角 + 半透明玻璃
            bg = newGlass(d(18), d(1), U.alpha(th.text, 26), 0f);
            panel.setPadding(0, topPad(), 0, d(16));
            U.elev(panel, d(14));
        }
        panel.setBackground(bg);
        box.addView(panel, new FrameLayout.LayoutParams(M, M));

        // 左上角圆形「×」关闭按钮：与右侧放大镜/搜索按钮同一套尺寸与玻璃圆形样式，垂直位置一致
        int sideTopH = (int) U.clamp(sh() * 0.072f, d(48), d(66));
        int sideBtnSize = (int) U.clamp(sideTopH * 0.84f, d(34), d(44));
        int sideBtnPad = Math.round(sideBtnSize * 0.235f);
        int sidePadH = (int) U.clamp(sw() * 0.016f, d(6), d(20));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(sidePadH, 0, sidePadH, 0);
        FrameLayout closeBtn = glassBtn(Icons.CLOSE, th.text, sideBtnSize, sideBtnPad);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onSidebarClose();
            }
        });
        top.addView(closeBtn, new LinearLayout.LayoutParams(sideBtnSize, sideBtnSize));
        panel.addView(top, new LinearLayout.LayoutParams(M, sideTopH));

        menuItems.clear();
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setPadding(0, d(8), 0, 0);
        addDrawerItem(items, "playlist", Icons.PLAYLIST, "歌单");
        addDrawerItem(items, "chart", Icons.CHART, "榜单");
        addDrawerItem(items, "fav", Icons.HEART, "收藏");
        addDrawerItem(items, "local", Icons.FOLDER, "本地");
        addDrawerItem(items, "settings", Icons.SETTINGS, "设置");
        addDrawerItem(items, "perm", Icons.SHIELD, "权限");
        addDrawerItem(items, "about", Icons.INFO, "关于");
        panel.addView(items, new LinearLayout.LayoutParams(M, W));

        View spacer = new View(this);
        panel.addView(spacer, new LinearLayout.LayoutParams(M, 0, 1));

        if (landscape) {
            View line = new View(this);
            line.setBackgroundColor(th.divider);
            FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(d(1), M);
            lineLp.gravity = Gravity.END;
            box.addView(line, lineLp);
        }
        return box;
    }

    private void addDrawerItem(LinearLayout parent, final String key, int icon, String label) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(d(16), 0, d(10), 0);
        item.setClickable(true);
        DrawerItem di = new DrawerItem();
        di.row = item;
        di.icon = new IconView(this, icon, th.sub);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(d(24), d(24));
        ilp.rightMargin = d(12);
        item.addView(di.icon, ilp);
        di.label = tv(label, 14.5f, th.text, false);
        item.addView(di.label);
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("fav".equals(key) || "local".equals(key)) prefs.setCurrentList(key);
                selectPage(key, !landscape);
            }
        });
        int itemH = (int) U.clamp(sh() * 0.062f, d(42), d(52));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, itemH);
        lp.leftMargin = d(8);
        lp.rightMargin = d(8);
        lp.topMargin = d(1);
        lp.bottomMargin = d(1);
        parent.addView(item, lp);
        menuItems.put(key, di);
    }

    private void updateDrawerSelection(String key) {
        for (Map.Entry<String, DrawerItem> e : menuItems.entrySet()) {
            boolean sel = e.getKey().equals(key);
            DrawerItem di = e.getValue();
            di.row.setBackground(U.roundBg(sel ? th.rowSel : 0x00000000, d(12)));
            di.icon.setIconColor(sel ? th.accent : th.sub);
            di.label.setTextColor(sel ? th.text : U.mix(th.text, th.sub, 0.35f));
            di.label.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void onSidebarClose() {
        // 恢复昨天原版行为：左上角关闭按钮收起侧栏后，直接进入主界面（歌曲列表）
        if (landscape) {
            sidebarOpen = false;
            if (sidebar != null && sidebar.getParent() == topRow) topRow.removeView(sidebar);
            if (menuBtn != null) menuBtn.setVisibility(View.VISIBLE);
        } else {
            closeDrawer();
        }
        if (!"home".equals(page)) {
            selectPage("home", false);
        } else {
            updateTopBackState();
            applyViewMode();
        }
    }

    private void openSidebarOrDrawer() {
        if (landscape) {
            if (!sidebarOpen) {
                sidebarOpen = true;
                topRow.addView(sidebar, 0, new LinearLayout.LayoutParams(sidebarWidth(), M));
                if (menuBtn != null) menuBtn.setVisibility(View.GONE);
                if (viewToggleSlot != null && ("local".equals(page) || "home".equals(page) || "fav".equals(page) || "search".equals(page))) {
                    viewToggleSlot.setVisibility(View.VISIBLE);
                }
                // 侧栏展开后「本地」恢复选择/删除按钮
                applyViewMode();
            }
        } else {
            openDrawer();
        }
    }

    // ---------- 右侧内容 ----------

    /** 按压明暗反馈：音乐条三个控制按钮按下变暗、松手恢复，点击成功可感知。 */
    private void pressFlash(final View v) {
        if (v == null) return;
        v.setClickable(true);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) view.setAlpha(0.48f);
                else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) view.setAlpha(1f);
                return false;
            }
        });
    }

    private FrameLayout glassBtn(int icon, int color, int sizePx, int padPx) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        IconView iv = new IconView(this, icon, color);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(M, M);
        lp.setMargins(padPx, padPx, padPx, padPx);
        box.addView(iv, lp);
        return box;
    }

    private LinearLayout buildRightCol() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int topH = (int) U.clamp(sh() * 0.072f, d(48), d(66));
        int padH = (int) U.clamp(sw() * 0.016f, d(6), d(20));
        int btnSize = (int) U.clamp(topH * 0.84f, d(34), d(44));
        int btnPad = Math.round(btnSize * 0.235f);

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        int barSide = (int) U.clamp(sw() * 0.007f, d(8), d(14));
        int barShadow = d(4);
        // 与底部播放条同一套圆角 / 宽度 / 半透明流光玻璃质感，列表从下方透出
        topBar.setPadding(padH + barShadow, barShadow, padH + barShadow, barShadow);
        topBar.setBackground(newGlass(d(18), d(1), U.alpha(th.text, 26), barShadow));

        // 竖屏：顶部横条左侧（菜单/返回 + 标题）占一半，右侧按钮区占一半并可横向滑动查看后面的按钮；横屏保持原排布
        if (!landscape) {
            topLeftHost = new LinearLayout(this);
            topLeftHost.setOrientation(LinearLayout.HORIZONTAL);
            topLeftHost.setGravity(Gravity.CENTER_VERTICAL);
            topBar.addView(topLeftHost, llp(0, W, 1));

            topToolsScroll = new HorizontalScrollView(this);
            topToolsScroll.setHorizontalScrollBarEnabled(false);
            // fillViewport=true：按钮较少时撑满右半区，配合 END 让搜索/方格按钮靠最右；按钮较多时按内容宽度横向滚动
            topToolsScroll.setFillViewport(true);
            topToolsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            topToolsHost = new LinearLayout(this);
            topToolsHost.setOrientation(LinearLayout.HORIZONTAL);
            topToolsHost.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            topToolsScroll.addView(topToolsHost, new FrameLayout.LayoutParams(W, W));
            topBar.addView(topToolsScroll, llp(0, W, 1));
        } else {
            topLeftHost = topBar;
            topToolsHost = topBar;
        }

        FrameLayout mb = glassBtn(Icons.MENU, th.text, btnSize, btnPad);
        menuBtn = mb;
        topLeftHost.addView(mb, new LinearLayout.LayoutParams(btnSize, btnSize));
        mb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSidebarOrDrawer();
            }
        });
        if (landscape && sidebarOpen) menuBtn.setVisibility(View.GONE);

        // 榜单二级页：顶栏左侧圆形返回按钮（替代原来的“返回榜单/重新加载”和 hero 卡）
        topBackBtn = glassBtn(Icons.BACK, th.text, btnSize, btnPad);
        topBackBtn.setVisibility(View.GONE);
        topLeftHost.addView(topBackBtn, new LinearLayout.LayoutParams(btnSize, btnSize));
        topBackBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("chart".equals(page)) closeChartDetail();
                else if ("playlist".equals(page)) {
                    if (isPlaylistDetail()) closePlaylistDetail();
                    else if (plMode != null && !"local".equals(plMode)) closePlaylistPlatformGrid();
                } else if ("songlists".equals(page)) {
                    closeSongLists();
                } else if ("localcat".equals(page)) {
                    closeLocalCat();
                }
            }
        });

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setGravity(Gravity.CENTER_VERTICAL);
        titleCol.setPadding(d(10), 0, d(4), 0);
        topTitle = tv("歌曲", 19f, th.text, true);
        topTitle.setIncludeFontPadding(false);
        topTitle.setSingleLine(true);
        topTitle.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        topTitle.setMarqueeRepeatLimit(-1);
        topTitle.setSelected(true);
        topSub = tv("", 10.5f, th.sub, false);
        topSub.setVisibility(View.GONE);
        titleCol.addView(topTitle, new LinearLayout.LayoutParams(M, W));
        titleCol.addView(topSub, new LinearLayout.LayoutParams(M, W));
        topLeftHost.addView(titleCol, llp(0, W, 1));

        // 歌单页：搜索按钮左侧一排等大圆形按钮（新建 / 导入 / 八家代号入口）
        playlistToolsSlot = new LinearLayout(this);
        playlistToolsSlot.setOrientation(LinearLayout.HORIZONTAL);
        playlistToolsSlot.setGravity(Gravity.CENTER_VERTICAL);
        playlistToolsSlot.setVisibility(View.GONE);
        LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(W, W);
        topToolsHost.addView(playlistToolsSlot, ptlp);

        
        // 榜单页：右上角圆形平台选择按钮（替换原来中间的说明行与平台胶囊）
        chartToolsSlot = new LinearLayout(this);
        chartToolsSlot.setOrientation(LinearLayout.HORIZONTAL);
        chartToolsSlot.setGravity(Gravity.CENTER_VERTICAL);
        chartToolsSlot.setVisibility(View.GONE);
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(W, W);
        topToolsHost.addView(chartToolsSlot, ctlp);

        // 本地页：右上角圆形图标按钮（选择=√，进入选择模式后=← 取消；删除=×），支持单选/多选并真正删除本地文件
        localToolsSlot = new LinearLayout(this);
        localToolsSlot.setOrientation(LinearLayout.HORIZONTAL);
        localToolsSlot.setGravity(Gravity.CENTER_VERTICAL);
        localToolsSlot.setVisibility(View.GONE);
        // 第二十五轮：本地右上角 4 个圆形分类图像按钮（专辑 / 艺术家 / 文件夹 / 收藏）
        final String[] catModes = {"album", "artist", "folder", "fav"};
        final int[] catIcons = {Icons.ALBUM, Icons.ARTIST, Icons.FOLDER, Icons.HEART};
        final int[] catColors = {0xFF6366F1, 0xFFEC4899, 0xFFF59E0B, 0xFFE0384E};
        final String[] catNames = {"专辑", "艺术家", "文件夹", "收藏"};
        localCatBtns.clear();
        for (int ci = 0; ci < 4; ci++) {
            final String mode = catModes[ci];
            final FrameLayout cb = new FrameLayout(this);
            cb.setClickable(true);
            cb.setBackground(U.oval(catColors[ci], 0, 0x55FFFFFF, 1));
            cb.setContentDescription(catNames[ci]);
            IconView civ = new IconView(this, catIcons[ci], 0xFFFFFFFF);
            FrameLayout.LayoutParams cilp = new FrameLayout.LayoutParams(M, M);
            cilp.setMargins(btnPad, btnPad, btnPad, btnPad);
            cb.addView(civ, cilp);
            pressFlash(cb);
            cb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openLocalCategory(mode);
                }
            });
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(btnSize, btnSize);
            // 顶栏所有圆形按钮统一 4dp 间距
            if (ci > 0) cblp.leftMargin = d(4);
            localToolsSlot.addView(cb, cblp);
            localCatBtns.add(cb);
            if (ci == 0) catAlbumBtn = cb;
            else if (ci == 1) catArtistBtn = cb;
            else if (ci == 2) catFolderBtn = cb;
            else catFavBtn = cb;
        }
        selectBtn = new FrameLayout(this);
        selectBtn.setClickable(true);
        selectBtn.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        selectIcon = new IconView(this, Icons.CHECK, th.text);
        FrameLayout.LayoutParams selectIconLp = new FrameLayout.LayoutParams(M, M);
        selectIconLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        selectBtn.addView(selectIcon, selectIconLp);
        selectBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleLocalSelectMode();
            }
        });
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(btnSize, btnSize);
        stlp.leftMargin = d(4);
        localToolsSlot.addView(selectBtn, stlp);
        deleteBtn = new FrameLayout(this);
        deleteBtn.setClickable(true);
        deleteBtn.setBackground(U.oval(0xFFD93636, 0, U.alpha(0xFFFFFFFF, 70), 1));
        deleteIcon = new IconView(this, Icons.CLOSE, 0xFFFFFFFF);
        FrameLayout.LayoutParams deleteIconLp = new FrameLayout.LayoutParams(M, M);
        deleteIconLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        deleteBtn.addView(deleteIcon, deleteIconLp);
        deleteBtn.setVisibility(View.GONE);
        deleteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDeleteSelectedLocal();
            }
        });
        LinearLayout.LayoutParams dlpTop = new LinearLayout.LayoutParams(btnSize, btnSize);
        dlpTop.leftMargin = d(4);
        localToolsSlot.addView(deleteBtn, dlpTop);
        topToolsHost.addView(localToolsSlot, new LinearLayout.LayoutParams(W, W));

        // 收藏页：右上角圆形按钮（勾选 / 返回 / 删除 / 一键下载），全部与顶栏圆形按钮同尺寸同风格
        // 第三十五轮：顺序 返回 → 勾选 → 删除 → 下载（返回在勾选左侧，且仅勾选后显示）；
// 勾选按钮始终 √（无 X 取消）；一键下载勾选超过 0 首即可点击
        favToolsSlot = new LinearLayout(this);
        favToolsSlot.setOrientation(LinearLayout.HORIZONTAL);
        favToolsSlot.setGravity(Gravity.CENTER_VERTICAL);
        favToolsSlot.setVisibility(View.GONE);

        favSelectBtn = new FrameLayout(this);
        favSelectBtn.setClickable(true);
        favSelectBtn.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        favSelectIcon = new IconView(this, Icons.CHECK, th.text);
        FrameLayout.LayoutParams fsiLp = new FrameLayout.LayoutParams(M, M);
        fsiLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        favSelectBtn.addView(favSelectIcon, fsiLp);
        pressFlash(favSelectBtn);
        favSelectBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFavSelectMode();
            }
        });
        LinearLayout.LayoutParams fslp = new LinearLayout.LayoutParams(btnSize, btnSize);
        // 第三十五轮：顺序在下方统一重排为 返回 → 勾选 → 删除 → 下载

        favBackBtn = new FrameLayout(this);
        favBackBtn.setClickable(true);
        favBackBtn.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        IconView fbi = new IconView(this, Icons.BACK, th.text);
        FrameLayout.LayoutParams fbiLp = new FrameLayout.LayoutParams(M, M);
        fbiLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        favBackBtn.addView(fbi, fbiLp);
        pressFlash(favBackBtn);
        favBackBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectingLocal) {
                    resetLocalSelectState();
                    updateFavTools();
                } else {
                    selectPage("home", true);
                }
            }
        });
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(btnSize, btnSize);
        fblp.leftMargin = d(4);
        favBackBtn.setVisibility(View.GONE);

        favDeleteBtn = new FrameLayout(this);
        favDeleteBtn.setClickable(true);
        favDeleteBtn.setBackground(U.oval(0xFFD93636, 0, U.alpha(0xFFFFFFFF, 70), 1));
        favDeleteIcon = new IconView(this, Icons.CLOSE, 0xFFFFFFFF);
        FrameLayout.LayoutParams fdiLp = new FrameLayout.LayoutParams(M, M);
        fdiLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        favDeleteBtn.addView(favDeleteIcon, fdiLp);
        pressFlash(favDeleteBtn);
        favDeleteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDeleteSelectedFavorites();
            }
        });
        LinearLayout.LayoutParams fdlp = new LinearLayout.LayoutParams(btnSize, btnSize);
        fdlp.leftMargin = d(4);

        favDownloadBtn = new FrameLayout(this);
        favDownloadBtn.setClickable(true);
        favDownloadBtn.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        IconView fdlIc = new IconView(this, Icons.DOWNLOAD, th.text);
        FrameLayout.LayoutParams fdlIcLp = new FrameLayout.LayoutParams(M, M);
        fdlIcLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        favDownloadBtn.addView(fdlIc, fdlIcLp);
        pressFlash(favDownloadBtn);
        favDownloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFavoritesBatchDownload();
            }
        });
        LinearLayout.LayoutParams fdnlp = new LinearLayout.LayoutParams(btnSize, btnSize);
        fdnlp.leftMargin = d(4);
        // 第三十五轮：收藏顶栏顺序 返回 → 勾选 → 删除 → 下载（返回在勾选左侧，未勾选时隐藏）
        favToolsSlot.removeAllViews();
        favToolsSlot.addView(favBackBtn, new LinearLayout.LayoutParams(btnSize, btnSize));
        LinearLayout.LayoutParams fslpOrder = new LinearLayout.LayoutParams(btnSize, btnSize);
        fslpOrder.leftMargin = d(4);
        favToolsSlot.addView(favSelectBtn, fslpOrder);
        LinearLayout.LayoutParams fdlpOrder = new LinearLayout.LayoutParams(btnSize, btnSize);
        fdlpOrder.leftMargin = d(4);
        favToolsSlot.addView(favDeleteBtn, fdlpOrder);
        LinearLayout.LayoutParams fdnlpOrder = new LinearLayout.LayoutParams(btnSize, btnSize);
        fdnlpOrder.leftMargin = d(4);
        favToolsSlot.addView(favDownloadBtn, fdnlpOrder);
        topToolsHost.addView(favToolsSlot, new LinearLayout.LayoutParams(W, W));

        FrameLayout sb = glassBtn(Icons.SEARCH, th.text, btnSize, btnPad);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(btnSize, btnSize);
        sblp.leftMargin = d(4);
        topToolsHost.addView(sb, sblp);
        sb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSearch();
            }
        });

        // 放大镜右侧：列表 / 方格 切换
        viewToggleSlot = new FrameLayout(this);
        viewToggleSlot.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        viewToggleIcon = new IconView(this, prefs.viewMode() == 1 ? Icons.LIST : Icons.GRID, th.text);
        FrameLayout.LayoutParams tilp = new FrameLayout.LayoutParams(M, M);
        tilp.setMargins(btnPad, btnPad, btnPad, btnPad);
        viewToggleSlot.addView(viewToggleIcon, tilp);
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(btnSize, btnSize);
        tvlp.leftMargin = d(4);
        topToolsHost.addView(viewToggleSlot, tvlp);
        viewToggleSlot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleViewMode();
            }
        });
        // topBar / searchRow 最后叠加到 body 顶部（半透明悬浮，列表从下方透出）
        // 搜索行
        searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(padH + d(6) + barShadow, barShadow, d(4) + barShadow, barShadow);
        searchRow.setVisibility(View.GONE);
        searchRow.setBackground(newGlass(d(18), d(1), U.alpha(th.text, 26), barShadow));
        searchEdit = new EditText(this);
        searchEdit.setSingleLine(true);
        searchEdit.setHint("搜索歌曲、歌手、专辑");
        searchEdit.setHintTextColor(U.mix(th.sub, th.text, 0.25f));
        searchEdit.setTextColor(th.text);
        searchEdit.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 14.5f));
        searchEdit.setBackground(U.roundBg(U.alpha(th.text, 18), d(21), U.alpha(th.text, 26), 1));
        searchEdit.setPadding(d(16), 0, d(16), 0);
        searchEdit.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString();
                if (!searching) return;
                ui.removeCallbacks(onlineDebounce);
                onlineLoading = false;
                onlineQueryFor = "";
                onlineResults.clear();
                applyCurrentList();
                refreshSearchSuggestions();
                String q = query == null ? "" : query.trim();
                if (!q.isEmpty() && prefs.onlineSearch()) ui.postDelayed(onlineDebounce, 450);
            }
        });
        searchRow.addView(searchEdit, llp(0, (int) U.clamp(topH * 0.74f, d(36), d(46)), 1));
        searchCancel = tv("取消", 14f, th.accent, false);
        searchCancel.setPadding(d(14), d(8), d(14), d(8));
        searchCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSearch();
            }
        });
        searchRow.addView(searchCancel);

        // 主体
        body = new FrameLayout(this);
        listView = new ListView(this);
        listView.setDivider(null);
        listView.setSelector(new ColorDrawable(0));
        listView.setVerticalScrollBarEnabled(false);
        int overlayTop = topPad() + topH;
        int overlayBottom = miniHeight() + d(8);
        listView.setClipToPadding(false);
        listView.setPadding(0, overlayTop, d(20), overlayBottom + d(10));
        listView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        adapter = new SongAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= shown.size()) return;
                if (selectingLocal) {
                    toggleLocalSelection(shown.get(position));
                    return;
                }
                handleSongClick(shown, position, listName());
            }
        });
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= shown.size()) return false;
                final Song s = shown.get(position);
                if (selectingLocal) {
                    toggleLocalSelection(s);
                    return true;
                }
                showSongActions(s);
                return true;
            }
        });
        body.addView(listView, new FrameLayout.LayoutParams(M, M));

        // NO_STRETCH 模式必须给定列宽（自适应用列数算出），否则列宽为 0 导致方格不可见
        // 用 applied 记录已下发的列数/列宽，避免在 onMeasure 里反复 setColumnWidth 触发重排循环
        final int[] applied = new int[]{-1, -1};
        gridView = new GridView(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(widthMeasureSpec);
                if (mode != MeasureSpec.UNSPECIFIED) {
                    int w = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
                    int cols = gridCols();
                    int cw = Math.max(d(56), (w - (cols - 1) * getHorizontalSpacing()) / cols);
                    if (applied[0] != cols) {
                        applied[0] = cols;
                        setNumColumns(cols);
                    }
                    if (applied[1] != cw) {
                        applied[1] = cw;
                        setColumnWidth(cw);
                    }
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        gridView.setNumColumns(gridCols());
        gridView.setHorizontalSpacing(d(10));
        gridView.setVerticalSpacing(d(12));
        gridView.setPadding(d(12), overlayTop + d(6), d(32), overlayBottom + d(12));
        gridView.setClipToPadding(false);
        gridView.setVerticalScrollBarEnabled(false);
        gridView.setSelector(new ColorDrawable(0));
        gridView.setStretchMode(GridView.NO_STRETCH);
        gridView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gridAdapter = new GridAdapter();
        gridView.setAdapter(gridAdapter);
        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= shown.size()) return;
                if (selectingLocal) {
                    toggleLocalSelection(shown.get(position));
                    return;
                }
                handleSongClick(shown, position, listName());
            }
        });
        gridView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= shown.size()) return false;
                final Song s = shown.get(position);
                if (selectingLocal) {
                    toggleLocalSelection(s);
                    return true;
                }
                showSongActions(s);
                return true;
            }
        });
        gridView.setVisibility(View.GONE);
        body.addView(gridView, new FrameLayout.LayoutParams(M, M));

        emptyView = new LinearLayout(this);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(d(30), overlayTop + d(10), d(30), overlayBottom + d(40));
        emptyView.setVisibility(View.GONE);
        IconView emptyIcon = new IconView(this, Icons.NOTE, U.alpha(th.text, 56));
        emptyView.addView(emptyIcon, new LinearLayout.LayoutParams(d(64), d(64)));
        emptyTitle = tv("", 16f, th.text, true);
        emptyTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(W, W);
        tlp.topMargin = d(14);
        emptyView.addView(emptyTitle, tlp);
        emptySub = tv("", 12.5f, th.sub, false);
        emptySub.setGravity(Gravity.CENTER);
        emptySub.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(W, W);
        slp.topMargin = d(8);
        emptyView.addView(emptySub, slp);
        emptyBtn = tv("扫描本地音乐", 14f, 0xFFFFFFFF, true);
        emptyBtn.setGravity(Gravity.CENTER);
        emptyBtn.setPadding(d(22), d(10), d(22), d(10));
        emptyBtn.setBackground(U.gradientRoundBg(new int[]{th.accent, th.accent2}, d(22)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(W, W);
        blp.topMargin = d(18);
        emptyView.addView(emptyBtn, blp);
        emptyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!hasAudioPerm()) requestStoragePermissionFlow();
                else scanAsync();
            }
        });
        body.addView(emptyView, new FrameLayout.LayoutParams(M, M));

        // 下拉刷新提示（随手指下拉露出，松手触发重新扫描）
        refreshHeaderH = (int) U.clamp(sh() * 0.05f, d(36), d(46));
        refreshHeader = tv("下拉刷新列表", 12.5f, th.accent, true);
        refreshHeader.setGravity(Gravity.CENTER);
        refreshHeader.setPadding(d(16), 0, d(16), 0);
        refreshHeader.setBackground(U.roundBg(th.card, refreshHeaderH / 2f, th.cardStroke, 1));
        FrameLayout.LayoutParams rhlp = new FrameLayout.LayoutParams(W, refreshHeaderH);
        rhlp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        rhlp.topMargin = overlayTop;
        refreshHeader.setTranslationY(-refreshHeaderH);
        refreshHeader.setAlpha(0f);
        body.addView(refreshHeader, rhlp);
        listBounce = new PullBounce(listView);
        listView.setOnTouchListener(listBounce);
        gridBounce = new PullBounce(gridView);
        gridView.setOnTouchListener(gridBounce);

        // A-Z 快速索引（贴最右侧）
        azBar = new AzIndexBar(this);
        azBar.setColors(th.sub, th.accent);
        azBar.setPadding(0, d(8), 0, d(8));
        azBar.setVisibility(View.GONE);
        azBar.setListener(new AzIndexBar.Listener() {
            @Override
            public void onLetter(String letter, boolean pressing) {
                if (!pressing || letter == null || letter.isEmpty()) {
                    azBubble.setVisibility(View.GONE);
                    return;
                }
                azBubble.setText(letter);
                azBubble.setVisibility(View.VISIBLE);
                scrollToLetter(letter);
            }
        });
        FrameLayout.LayoutParams azlp = new FrameLayout.LayoutParams(d(26), M);
        azlp.gravity = Gravity.END;
        azlp.topMargin = overlayTop;
        azlp.bottomMargin = overlayBottom;
        body.addView(azBar, azlp);

        azBubble = new TextView(this);
        azBubble.setGravity(Gravity.CENTER);
        azBubble.setTextColor(0xFFFFFFFF);
        azBubble.setTypeface(Typeface.DEFAULT_BOLD);
        azBubble.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 28f));
        azBubble.setBackground(U.oval(th.accent, 0, U.alpha(0xFFFFFFFF, 80), 1));
        U.elev(azBubble, d(12));
        azBubble.setVisibility(View.GONE);
        FrameLayout.LayoutParams bub = new FrameLayout.LayoutParams(d(66), d(66));
        bub.gravity = Gravity.CENTER;
        body.addView(azBubble, bub);

        pageBox = new FrameLayout(this);
        pageBox.setVisibility(View.GONE);
        pageBox.setPadding(0, 0, 0, 0);
        body.addView(pageBox, new FrameLayout.LayoutParams(M, M));

        // 顶部栏与搜索行浮在列表上方（和底部播放条同宽同圆角，半透明，列表可透出）
        FrameLayout.LayoutParams tblp = new FrameLayout.LayoutParams(M, topH + barShadow * 2);
        tblp.gravity = Gravity.TOP;
        tblp.topMargin = topPad() - barShadow;
        tblp.leftMargin = barSide;
        tblp.rightMargin = barSide;
        body.addView(topBar, tblp);
        FrameLayout.LayoutParams srlp = new FrameLayout.LayoutParams(M, topH + barShadow * 2);
        srlp.gravity = Gravity.TOP;
        srlp.topMargin = topPad() - barShadow;
        srlp.leftMargin = barSide;
        srlp.rightMargin = barSide;
        body.addView(searchRow, srlp);

        // 搜索联想下拉：按歌曲 / 歌名 / 歌手 / 专辑实时匹配，点击查看所有包含该歌曲的歌单
        suggestPanel = new LinearLayout(this);
        suggestPanel.setOrientation(LinearLayout.VERTICAL);
        suggestPanel.setBackground(U.roundBg(th.dark ? 0xF0182030 : 0xFAFFFFFF, d(16), th.cardStroke, 1));
        U.elev(suggestPanel, d(10));
        suggestPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams splp = new FrameLayout.LayoutParams(M, W);
        splp.gravity = Gravity.TOP;
        splp.topMargin = topPad() + topH + barShadow + d(4);
        splp.leftMargin = d(12);
        splp.rightMargin = d(12);
        body.addView(suggestPanel, splp);

        col.addView(body, llp(M, 0, 1));
        return col;
    }

    private int gridCols() {
        if (landscape) return sw() >= 1500 ? 5 : 4;
        return 3;
    }

    private void toggleViewMode() {
        boolean grid = prefs.viewMode() == 0;
        prefs.setViewMode(grid ? 1 : 0);
        if (viewToggleIcon != null) viewToggleIcon.setIcon(grid ? Icons.LIST : Icons.GRID);
        applyViewMode();
    }

    private void applyViewMode() {
        boolean listPage = "local".equals(page) || "home".equals(page) || "fav".equals(page) || "search".equals(page);
        if (!listPage) {
            listView.setVisibility(View.GONE);
            gridView.setVisibility(View.GONE);
            if (viewToggleSlot != null) viewToggleSlot.setVisibility(View.GONE);
            if ("localcat".equals(page)) {
                // 本地二级分类页：4 个圆形分类按钮显示在顶栏搜索按钮左侧
                updateLocalTools();
            } else if (localToolsSlot != null) {
                localToolsSlot.setVisibility(View.GONE);
            }
            if (favToolsSlot != null) favToolsSlot.setVisibility(View.GONE);
            if (selectingLocal) resetLocalSelectState();
            if (playlistToolsSlot != null) {
                if ("playlist".equals(page)) {
                    playlistToolsSlot.setVisibility(View.VISIBLE);
                    updatePlaylistTools();
                } else {
                    playlistToolsSlot.setVisibility(View.GONE);
                }
            }
            if (azBar != null) azBar.setVisibility(View.GONE);
            if (azBubble != null) azBubble.setVisibility(View.GONE);
            if (chartToolsSlot != null) chartToolsSlot.setVisibility(View.GONE);
            return;
        }
        if (viewToggleSlot != null) viewToggleSlot.setVisibility(View.VISIBLE);
        if (playlistToolsSlot != null) playlistToolsSlot.setVisibility(View.GONE);
        // 第二十一轮：从榜单页返回 收藏/本地/搜索 时，必须同时隐藏榜单的 8 个平台圆形按钮
        if (chartToolsSlot != null) chartToolsSlot.setVisibility(View.GONE);
        if ("local".equals(page) && (!landscape || sidebarOpen)) {
            if (!selectingLocal) {
                selectedLocalKeys.clear();
            }
            if (localToolsSlot != null) localToolsSlot.setVisibility(View.VISIBLE);
            if (favToolsSlot != null) favToolsSlot.setVisibility(View.GONE);
            updateLocalTools();
        } else if ("fav".equals(page)) {
            if (localToolsSlot != null) localToolsSlot.setVisibility(View.GONE);
            if (favToolsSlot != null) favToolsSlot.setVisibility(View.VISIBLE);
            updateFavTools();
        } else {
            if (selectingLocal) resetLocalSelectState();
            if (localToolsSlot != null) localToolsSlot.setVisibility(View.GONE);
            if (favToolsSlot != null) favToolsSlot.setVisibility(View.GONE);
        }
        boolean grid = prefs.viewMode() == 1 && !shown.isEmpty();
        boolean list = !shown.isEmpty() && !grid;
        listView.setVisibility(list ? View.VISIBLE : View.GONE);
        gridView.setVisibility(grid ? View.VISIBLE : View.GONE);
        if (azBar != null) azBar.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        if (shown.isEmpty() && azBubble != null) azBubble.setVisibility(View.GONE);
    }

    private String localSongKey(Song s) {
        if (s == null) return "";
        if (s.path != null && !s.path.isEmpty()) return "f:" + s.path;
        if (s.uri != null && !s.uri.isEmpty()) return "u:" + s.uri;
        return "id:" + s.id;
    }

    /** 歌曲行整条按动反馈；勾选背景上下内缩，避免相邻行圆角背景互相重叠。 */
    private android.graphics.drawable.Drawable songRowBackground(boolean checked) {
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        GradientDrawable pressed = U.roundBg(U.alpha(th.accent, 72), d(12), U.alpha(th.accent, 150), 1);
        sl.addState(new int[]{android.R.attr.state_pressed},
                new android.graphics.drawable.InsetDrawable(pressed, 0, d(4), 0, d(4)));
        if (checked) {
            GradientDrawable sel = U.roundBg(U.alpha(th.accent, 46), d(12), U.alpha(th.accent, 150), 1);
            sl.addState(new int[]{},
                    new android.graphics.drawable.InsetDrawable(sel, 0, d(5), 0, d(5)));
        } else {
            sl.addState(new int[]{}, new ColorDrawable(0x00000000));
        }
        return sl;
    }

    private void resetLocalSelectState() {
        selectingLocal = false;
        selectedLocalKeys.clear();
        if (adapter != null) adapter.notifyDataSetChanged();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        updateFavTools();
    }

    /** 本地 / 收藏通用选择模式：点亮顶栏勾选按钮后，歌曲行/方格左侧变为可勾选圆圈。 */
    private void toggleLocalSelectMode() {
        boolean localPage = "local".equals(page);
        boolean favPage = "fav".equals(page);
        if (!localPage && !favPage) return;
        if (selectingLocal) {
            selectingLocal = false;
            selectedLocalKeys.clear();
        } else {
            if (shown.isEmpty()) {
                U.toast(this, favPage ? "收藏列表是空的，没有可选择取消收藏的歌曲" : "当前没有可选择的本地歌曲");
                return;
            }
            selectingLocal = true;
            selectedLocalKeys.clear();
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        updateLocalTools();
        updateFavTools();
        if (favPage) {
            setTopSub(selectingLocal ? "已选 " + selectedLocalKeys.size() + " 首" : shown.size() + " 首 · 已收藏");
        }
    }

    private void toggleFavSelectMode() {
        if (!"fav".equals(page)) return;
        toggleLocalSelectMode();
    }

    private void updateFavTools() {
        if (favToolsSlot == null) return;
        boolean onFav = "fav".equals(page);
        favToolsSlot.setVisibility(onFav ? View.VISIBLE : View.GONE);
        if (!onFav) return;
        int selCount = selectedLocalKeys.size();
        // 第三十四轮：勾选按钮始终显示 √（不再切换为 X 取消），取消选择统一由返回按钮完成
        if (favSelectIcon != null) {
            favSelectIcon.setIcon(Icons.CHECK);
            favSelectIcon.setIconColor(selectingLocal ? th.accent : th.text);
        }
        if (favSelectBtn != null) {
            favSelectBtn.setBackground(U.oval(selectingLocal ? U.alpha(th.accent, 56) : U.alpha(th.text, 16),
                    0, U.alpha(selectingLocal ? th.accent : th.text, selectingLocal ? 150 : 26), 1));
        }
        // 返回仅勾选（选择模式）后显示，位于删除左侧
        if (favBackBtn != null) favBackBtn.setVisibility(selectingLocal ? View.VISIBLE : View.GONE);
        boolean canDelete = selectingLocal && selCount > 0;
        if (favDeleteBtn != null) {
            favDeleteBtn.setAlpha(canDelete ? 1f : 0.35f);
            favDeleteBtn.setEnabled(canDelete);
        }
        // 一键下载：只要勾选超过 0 首且未在下载中即可点击，平时禁用
        boolean canDownload = selectingLocal && selCount > 0 && !favBatchDownloading;
        if (favDownloadBtn != null) {
            favDownloadBtn.setAlpha(canDownload ? 1f : (favBatchDownloading ? 0.55f : 0.35f));
            favDownloadBtn.setEnabled(canDownload);
        }
        if (selectingLocal) setTopSub("已选 " + selCount + " 首");
        else if (shown != null) setTopSub(shown.size() + " 首 · 已收藏");
    }

    /** 删除收藏：仅取消收藏，不删除本地音频文件。 */
    private void confirmDeleteSelectedFavorites() {
        final List<Song> targets = new ArrayList<>();
        java.util.HashSet<String> seenKeys = new java.util.HashSet<>();
        for (Song s : shown) {
            if (s == null) continue;
            String k = localSongKey(s);
            if (selectedLocalKeys.contains(k) && seenKeys.add(k)) targets.add(s);
        }
        if (targets.isEmpty()) {
            U.toast(this, selectingLocal ? "请先点击歌曲左侧圆圈选择要取消收藏的歌曲" : "请先点击勾选按钮，再勾选要取消收藏的歌曲");
            return;
        }
        StringBuilder names = new StringBuilder();
        int maxShow = Math.min(5, targets.size());
        for (int i = 0; i < maxShow; i++) {
            Song t = targets.get(i);
            if (i > 0) names.append("\n");
            names.append("· ").append(t.title == null || t.title.isEmpty() ? "未命名" : t.title);
            if (t.artist != null && !t.artist.isEmpty()) names.append(" - ").append(t.artist);
        }
        if (targets.size() > maxShow) names.append("\n· …等共 ").append(targets.size()).append(" 首");
        AppDialog.create(this, th)
                .title("取消收藏（" + targets.size() + " 首）")
                .message(names + "\n\n仅从收藏列表移除，不会删除本地音频文件。")
                .button("取消", AppDialog.NEUTRAL, null)
                .button("取消收藏", AppDialog.NEGATIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        int removed = 0;
                        for (Song s : targets) {
                            if (s != null && FavStore.isFav(MainActivity.this, s)) {
                                FavStore.toggle(MainActivity.this, s);
                                removed++;
                            }
                        }
                        selectingLocal = false;
                        selectedLocalKeys.clear();
                        if (adapter != null) adapter.notifyDataSetChanged();
                        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
                        applyCurrentList();
                        updateFavTools();
                        U.toast(MainActivity.this, "已取消收藏 " + removed + " 首");
                    }
                })
                .show(root);
    }

    private void updateLocalTools() {
        if (localToolsSlot == null) return;
        // 主界面（横屏侧栏收起）不显示本地工具；侧栏展开的「本地」页显示选择/删除；
        // 第二十九轮：本地二级分类页（专辑/艺术家/文件夹/收藏）在顶栏搜索按钮左侧显示 4 个圆形分类按钮。
        boolean onLocal = "local".equals(page) && (!landscape || sidebarOpen);
        boolean onCat = "localcat".equals(page);
        boolean allow = onLocal || onCat;
        localToolsSlot.setVisibility(allow ? View.VISIBLE : View.GONE);
        final String[] modes = {"album", "artist", "folder", "fav"};
        final int[] colors = {0xFF6366F1, 0xFFEC4899, 0xFFF59E0B, 0xFFE0384E};
        for (int i = 0; i < localCatBtns.size(); i++) {
            FrameLayout cb = localCatBtns.get(i);
            if (cb == null) continue;
            if (onCat) {
                cb.setVisibility(View.VISIBLE);
                boolean on = i < modes.length && modes[i].equals(localCatMode);
                cb.setAlpha(on ? 1f : 0.58f);
                cb.setBackground(U.oval(colors[Math.min(i, colors.length - 1)], on ? d(3) : 0, 0xFFFFFFFF, on ? d(2) : 0));
            } else {
                cb.setVisibility(selectingLocal ? View.GONE : View.VISIBLE);
                cb.setAlpha(1f);
                cb.setBackground(U.oval(colors[Math.min(i, colors.length - 1)], 0, 0x55FFFFFF, 1));
            }
        }
        if (selectBtn != null) selectBtn.setVisibility(onCat ? View.GONE : View.VISIBLE);
        if (selectBtn != null) {
            // 选择模式外显示 √，选择模式内显示 ←（取消选择）
            selectIcon.setIcon(selectingLocal ? Icons.BACK : Icons.CHECK);
            selectIcon.setIconColor(th.text);
        }
        if (deleteBtn != null) {
            deleteBtn.setVisibility(!onCat && selectingLocal ? View.VISIBLE : View.GONE);
            // 圆形删除按钮内为 ×；数量在顶栏副标题显示
            deleteBtn.setAlpha(selectedLocalKeys.size() > 0 ? 1f : 0.45f);
        }
        if ("local".equals(page)) {
            if (selectingLocal) setTopSub("已选 " + selectedLocalKeys.size() + " 首");
            else setTopSub(shown.size() + " 首 · A-Z 索引快速定位");
        }
    }

    /** 打开本地分类（专辑 / 艺术家 / 文件夹 / 收藏），全部使用方格子展示。 */
    private void openLocalCategory(String mode) {
        localCatMode = mode == null ? "album" : mode;
        localCatGroup = null;
        page = "localcat";
        playlistOpenId = -1;
        lxPlOpenId = null;
        searching = false;
        topBar.setVisibility(View.VISIBLE);
        searchRow.setVisibility(View.GONE);
        topTitle.setText(catTitle(localCatMode));
        updateTopBackState();
        showCustomPage(buildLocalCatPage());
    }

    private int modeIndex(String[] arr, String m) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(m)) return i;
        return 0;
    }

    private String catTitle(String mode) {
        if ("artist".equals(mode)) return "本地 · 艺术家";
        if ("folder".equals(mode)) return "本地 · 文件夹";
        if ("fav".equals(mode)) return "本地 · 收藏";
        return "本地 · 专辑";
    }

    private String groupKeyOf(Song s, String mode) {
        if (s == null) return "未知";
        if ("artist".equals(mode)) {
            String a = s.artistText();
            return a == null || a.trim().isEmpty() ? "未知艺术家" : a.trim();
        }
        if ("folder".equals(mode)) {
            String path = s.path != null && !s.path.isEmpty() ? s.path : s.uri;
            if (path == null) return "未知文件夹";
            int slash = path.lastIndexOf('/');
            String dir = slash > 0 ? path.substring(0, slash) : path;
            int slash2 = dir.lastIndexOf('/');
            String name = slash2 >= 0 ? dir.substring(slash2 + 1) : dir;
            return name == null || name.trim().isEmpty() ? dir : name;
        }
        String al = s.albumText();
        return al == null || al.trim().isEmpty() ? "未知专辑" : al.trim();
    }

    private void toggleLocalSelection(Song s) {
        if (s == null) return;
        String k = localSongKey(s);
        if (!selectedLocalKeys.remove(k)) selectedLocalKeys.add(k);
        if (adapter != null) adapter.notifyDataSetChanged();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        updateLocalTools();
        if ("fav".equals(page)) {
            if (selectingLocal) setTopSub("已选 " + selectedLocalKeys.size() + " 首");
            updateFavTools();
        }
    }

    // ==================== 收藏：一键下载全部/选中在线歌曲 ====================

    private void startFavoritesBatchDownload() {
        if (favBatchDownloading) {
            U.toast(this, "一键下载正在进行中，请稍候…");
            return;
        }
        // 第三十五轮：先勾选，勾选超过 0 首即可下载；只下载勾选的在线收藏
        if (!selectingLocal || selectedLocalKeys.isEmpty()) {
            U.toast(this, "请先点击勾选，选择歌曲后再下载");
            return;
        }
        final List<Song> targets = new ArrayList<>();
        for (Song s : shown) {
            if (s == null || !s.online) continue;
            if (!selectedLocalKeys.contains(localSongKey(s))) continue;
            targets.add(s);
        }
        if (targets.isEmpty()) {
            U.toast(this, "勾选的收藏里没有在线歌曲需要下载");
            return;
        }
        if (!OnlineApi.isNetworkAvailable(this)) {
            U.toast(this, "当前没有网络，无法下载");
            return;
        }
        favBatchDownloading = true;
        favBatchQueue.clear();
        favBatchQueue.addAll(targets);
        favBatchTotal = targets.size();
        favBatchDone = 0;
        favBatchFail = 0;
        updateFavTools();
        showStatusHint("一键下载 0/" + favBatchTotal + "：准备中…");
        downloadNextFavBatch();
    }

    private void downloadNextFavBatch() {
        if (favBatchQueue.isEmpty()) {
            favBatchDownloading = false;
            updateFavTools();
            hideStatusHint();
            scanAsync();
            U.toast(this, "一键下载完成：成功 " + favBatchDone + " 首"
                    + (favBatchFail > 0 ? "，失败 " + favBatchFail + " 首" : ""));
            return;
        }
        final Song s = favBatchQueue.remove(0);
        final int idx = favBatchDone + favBatchFail + 1;
        showStatusHint("一键下载 " + idx + "/" + favBatchTotal + "：正在匹配完整音源 " + s.titleText() + "…");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                // 第三十四轮：不再使用官方试听链接（只有约 30 秒），改为用用户添加的音源匹配完整歌曲直链
                final String dlUrl = resolveFullDownloadUrl(s);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (dlUrl == null || !dlUrl.startsWith("http")) {
                            favBatchFail++;
                            downloadNextFavBatch();
                            return;
                        }
                        showStatusHint("一键下载 " + idx + "/" + favBatchTotal + "：正在下载 " + s.titleText() + "…");
                        Downloader.download(MainActivity.this, s, dlUrl, new Downloader.Callback() {
                            @Override
                            public void onProgress(int percent) {
                            }

                            @Override
                            public void onDone(String displayName, String location) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        favBatchDone++;
                                        downloadNextFavBatch();
                                    }
                                });
                            }

                            @Override
                            public void onError(String msg) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        favBatchFail++;
                                        downloadNextFavBatch();
                                    }
                                });
                            }
                        });
                    }
                });
            }
        }, "fastmusic-fav-dl-resolve");
        t.start();
    }

    /** 下载用完整音频直链：优先已匹配直链/会话缓存，否则通过用户添加的音源重新匹配；绝不回退官方试听片段。 */
    private String resolveFullDownloadUrl(Song s) {
        if (s == null || !s.online) return null;
        if (s.resolvedUri != null && s.resolvedUri.startsWith("http")) return s.resolvedUri;
        String cached = SourceApi.cachedUrl(s, prefs);
        if (cached != null && cached.startsWith("http")) {
            s.resolvedUri = cached;
            s.resolvedAt = System.currentTimeMillis();
            s.matchState = Song.MATCH_READY;
            return cached;
        }
        String url = null;
        try {
            url = SourceApi.resolveFastest(s, prefs, getApplicationContext());
        } catch (Throwable ignored) {
        }
        if (url != null && url.startsWith("http")) {
            s.resolvedUri = url;
            s.resolvedAt = System.currentTimeMillis();
            s.matchState = Song.MATCH_READY;
            MatchScheduler.rememberReady(s);
            return url;
        }
        return null;
    }

    /** 导入歌单 / 一键下载共用的屏幕底部进度提示条（持久显示，随进度更新）。 */
    private void showStatusHint(String text) {
        if (root == null) return;
        if (importHintView == null) {
            FrameLayout wrap = new FrameLayout(this);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xF21B2233, 0xF2131926});
            g.setCornerRadius(d(24));
            g.setStroke(Math.max(d(1), 1), U.alpha(th.accent, 190));
            wrap.setBackground(g);
            U.elev(wrap, d(10));
            int ph = d(16), pv = d(10);
            TextView tvHint = tv("", 13.2f, 0xFFF4F7FF, true);
            tvHint.setSingleLine(false);
            tvHint.setMaxLines(2);
            tvHint.setLineSpacing(0f, 1.15f);
            wrap.addView(tvHint, new FrameLayout.LayoutParams(W, W));
            wrap.setPadding(ph, pv, ph, pv);
            importHintView = wrap;
            importHintTv = tvHint;
        }
        if (importHintTv != null) importHintTv.setText(text);
        if (importHintView.getParent() == null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(W, W);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = miniHeight() + d(26);
            lp.leftMargin = d(20);
            lp.rightMargin = d(20);
            root.addView(importHintView, lp);
        }
        importHintView.setVisibility(View.VISIBLE);
        importHintView.bringToFront();
    }

    private void hideStatusHint() {
        if (importHintView != null) importHintView.setVisibility(View.GONE);
    }

    private void confirmDeleteSelectedLocal() {
        final List<Song> targets = new ArrayList<>();
        java.util.HashSet<String> seenKeys = new java.util.HashSet<>();
        for (Song s : shown) {
            if (s.online) continue;
            String k = localSongKey(s);
            if (selectedLocalKeys.contains(k) && seenKeys.add(k)) targets.add(s);
        }
        if (targets.isEmpty()) {
            U.toast(this, "请先点击歌曲左侧圆圈选择要删除的歌曲");
            return;
        }
        StringBuilder names = new StringBuilder();
        int maxShow = Math.min(5, targets.size());
        for (int i = 0; i < maxShow; i++) {
            Song t = targets.get(i);
            if (i > 0) names.append("\n");
            names.append("· ").append(t.title == null || t.title.isEmpty() ? "未命名" : t.title);
            if (t.artist != null && !t.artist.isEmpty()) names.append(" - ").append(t.artist);
        }
        if (targets.size() > maxShow) names.append("\n· …等共 ").append(targets.size()).append(" 首");
        AppDialog.create(this, th)
                .title("删除本地文件（" + targets.size() + " 首）")
                .message(names + "\n\n将永久删除以上本地音频文件（含 U 盘 / 移动硬盘上的文件），删除后无法恢复。")
                .button("取消", AppDialog.NEUTRAL, null)
                .button("删除", AppDialog.NEGATIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        deleteLocalSongs(targets);
                    }
                })
                .show(root);
    }

    /** 真正删除本地音频文件：先 File.delete()，再尝试 MediaStore 删除并通知媒体扫描；随后立即刷新列表并重扫。 */
    private void deleteLocalSongs(final List<Song> targets) {
        int uniqueCount = 0;
        try {
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (Song s : targets) {
                String k = (s.path != null && !s.path.trim().isEmpty()) ? "f:" + s.path.trim() : localSongKey(s);
                if (seen.add(k)) uniqueCount++;
            }
        } catch (Throwable ignored) {
            uniqueCount = targets.size();
        }
        final int totalUnique = Math.max(1, uniqueCount);
        U.toast(this, "正在删除 " + totalUnique + " 个本地文件…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int okCount = 0, failCount = 0;
                java.util.HashSet<String> doneKeys = new java.util.HashSet<>();
                for (Song s : targets) {
                    String path = s.path == null ? "" : s.path.trim();
                    String dedup = !path.isEmpty() ? ("f:" + path) : localSongKey(s);
                    if (!doneKeys.add(dedup)) continue;
                    boolean ok = false;
                    boolean fileGone = false;
                    if (!path.isEmpty()) {
                        try {
                            java.io.File f = new java.io.File(path);
                            if (f.exists() && f.delete()) fileGone = true;
                            else if (!f.exists()) fileGone = true;
                        } catch (Throwable ignored) {
                        }
                    }
                    // 无论 File.delete 是否成功，都同步清理对应的 MediaStore 行，防止下次扫描把已删除文件加回列表
                    boolean storeGone = false;
                    try {
                        String u = s.uri == null ? "" : s.uri;
                        if (u.matches("content://media/external/audio/media/\\d+")) {
                            int n = getContentResolver().delete(Uri.parse(u), null, null);
                            if (n > 0) storeGone = true;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!storeGone && !path.isEmpty() && (path.startsWith("/storage/") || path.startsWith("/mnt/"))) {
                        try {
                            int n = getContentResolver().delete(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                    android.provider.MediaStore.Audio.Media.DATA + "=?", new String[]{path});
                            if (n > 0) storeGone = true;
                        } catch (Throwable ignored) {
                        }
                    }
                    if (!fileGone && !path.isEmpty()) {
                        try {
                            java.io.File f = new java.io.File(path);
                            fileGone = !f.exists();
                        } catch (Throwable ignored) {
                        }
                    }
                    ok = fileGone || storeGone;
                    if (ok) {
                        okCount++;
                        try {
                            if (!path.isEmpty()) {
                                android.media.MediaScannerConnection.scanFile(getApplicationContext(), new String[]{path}, null, null);
                            }
                        } catch (Throwable ignored) {
                        }
                        try {
                            final String targetKey = localSongKey(s);
                            final String targetUri = s.uri == null ? "" : s.uri;
                            synchronized (Library.songs) {
                                java.util.Iterator<Song> it = Library.songs.iterator();
                                while (it.hasNext()) {
                                    Song ls = it.next();
                                    if (localSongKey(ls).equals(targetKey)
                                            || (!targetUri.isEmpty() && targetUri.equals(ls.uri))) it.remove();
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    } else {
                        failCount++;
                    }
                }
                final int okF = okCount, failF = failCount;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        selectingLocal = false;
                        selectedLocalKeys.clear();
                        if (adapter != null) adapter.notifyDataSetChanged();
                        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
                        if ("local".equals(page)) applyCurrentList();
                        updateLocalTools();
                        if (okF > 0) {
                            U.toast(MainActivity.this, failF == 0 ? "已删除 " + okF + " 个本地文件" : "已删除 " + okF + " 个，失败 " + failF + " 个（请检查存储权限）");
                        } else {
                            U.toast(MainActivity.this, "删除失败：请授予“所有文件访问权限”后重试");
                        }
                    }
                });
            }
        }, "fastmusic-delete").start();
    }

    private String initialOf(Song s) {
        String v = initialCache.get(s.id);
        if (v == null) {
            v = U.initialOf(s.titleText());
            initialCache.put(s.id, v);
        }
        return v;
    }

    private int indexForLetter(String letter) {
        int insert = -1;
        for (int i = 0; i < shown.size(); i++) {
            String c = initialOf(shown.get(i));
            if (c.equals(letter)) return i;
            if (insert < 0 && c.compareTo(letter) > 0) insert = i;
        }
        return insert >= 0 ? insert : Math.max(0, shown.size() - 1);
    }

    private void scrollToLetter(String letter) {
        if (shown.isEmpty()) return;
        int idx = indexForLetter(letter);
        if (prefs.viewMode() == 1) gridView.setSelection(idx);
        else listView.setSelection(idx);
    }

    // ---------- 底部迷你播放条（流动光效 + 上一曲 + 最底部进度线） ----------

    private FrameLayout buildMiniBar() {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setVisibility(View.VISIBLE);
        int padL = (int) U.clamp(sw() * 0.007f, d(8), d(14));
        int shadowPad = d(4);
        wrap.setPadding(padL, 0, padL, 0);

        int h = miniHeight();
        float radius = d(18);
        miniCard = new MiniBarLayout(this);
        // 阴影由 FlowDrawable 在 shadowPad 留白内自绘：不再用 elevation + clipToOutline，圆角四周没有灰色尖角
        // 半透明玻璃质感：列表可从播放条下方透出
        miniFlow = newGlass(radius, d(1), U.alpha(th.text, 26), shadowPad);
        miniCard.setBackground(miniFlow);
        wrap.addView(miniCard, new FrameLayout.LayoutParams(M, M));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(d(10), 0, d(8), 0);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPlayer();
            }
        });
        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(M, M);
        rowLp.setMargins(0, shadowPad, 0, shadowPad);
        miniCard.addView(row, rowLp);

        // 圆形旋转封面：有图整圆旋转（8 秒一圈），无图/未播放显示黑胶唱片
        int cover = (int) U.clamp(h * 0.64f, d(38), d(52));
        miniCover = new VinylView(this);
        miniCover.setAccent(th.accent);
        miniCover.setRingColor(U.alpha(th.text, 46));
        miniCover.setPlaying(false);
        row.addView(miniCover, new LinearLayout.LayoutParams(cover, cover));

        LinearLayout miniCol = new LinearLayout(this);
        miniCol.setOrientation(LinearLayout.VERTICAL);
        miniCol.setPadding(d(10), 0, d(6), 0);
        miniTitle = tv("", 14f, th.text, true);
        miniTitle.setSingleLine(true);
        U.marquee(miniTitle);
        miniArtist = tv("", 11f, th.sub, false);
        miniArtist.setSingleLine(true);
        U.marquee(miniArtist);
        miniCol.addView(miniTitle);
        miniCol.addView(miniArtist);
        row.addView(miniCol, llp(0, W, 1));

        // 播放条正中间：当前歌词（单行居中，没有歌词时隐藏；左右两侧等权重保证歌词位于整条正中）
        // 竖屏下音乐条不显示歌词；横屏下在匹配成功前显示匹配过程，成功后才显示歌词。
        FrameLayout miniCenter = new FrameLayout(this);
        miniLyric = new KaraokeTextView(this);
        miniLyric.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 18.75f));
        miniLyric.setTextColor(0xFF000000);
        miniLyric.setKaraokeColor(prefs.lyricCurrentColor());
        miniLyric.setSingleLine(true);
        miniLyric.setGravity(Gravity.CENTER);
        miniLyric.setIncludeFontPadding(false);
        U.marquee(miniLyric);
        miniLyric.setVisibility(View.GONE);
        miniCenter.addView(miniLyric, new FrameLayout.LayoutParams(M, M));
        miniMatch = tv("", 14f, th.accent, true);
        miniMatch.setSingleLine(true);
        miniMatch.setGravity(Gravity.CENTER);
        miniMatch.setIncludeFontPadding(false);
        // 第三十四轮：匹配进度不再用跑马灯，避免进度刷新时文字反复归位/抖动；超长时尾部省略
        miniMatch.setEllipsize(android.text.TextUtils.TruncateAt.END);
        miniMatch.setSelected(false);
        miniMatch.setVisibility(View.GONE);
        miniCenter.addView(miniMatch, new FrameLayout.LayoutParams(M, W, Gravity.CENTER));
        if (landscape) {
            int lyricW = (int) U.clamp(sw() * 0.34f, d(170), d(460));
            LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(lyricW, W);
            // 左侧有圆形封面，右侧权重区多留出封面宽度，使歌词无论长短都精确位于整条播放条正中
            lyricLp.leftMargin = d(6);
            lyricLp.rightMargin = d(6) + cover;
            row.addView(miniCenter, lyricLp);
        }

        // 右侧：时间 + 上一曲 / 播放 / 下一曲，固定靠右；与左侧等权重，整体视觉对称
        LinearLayout rightGroup = new LinearLayout(this);
        rightGroup.setOrientation(LinearLayout.HORIZONTAL);
        rightGroup.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        row.addView(rightGroup, llp(0, W, 1));

        // 播放时间显示（当前 / 总时长）
        miniTime = tv("0:00 / 0:00", 21f, th.sub, false);
        miniTime.setSingleLine(true);
        miniTime.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(W, W);
        timeLp.leftMargin = d(4);
        timeLp.rightMargin = d(6);
        // 竖屏音乐条不显示时间，只保留上一曲 / 播放 / 下一曲
        if (!landscape) miniTime.setVisibility(View.GONE);
        rightGroup.addView(miniTime, timeLp);

        int ctrl = (int) U.clamp(h * 0.52f, d(30), d(42));
        int playSz = (int) U.clamp(h * 0.60f, d(34), d(48));

        miniPrevBtn = new IconView(this, Icons.PREV, th.text);
        rightGroup.addView(miniPrevBtn, new LinearLayout.LayoutParams(ctrl, ctrl));
        miniPrevBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.prev();
            }
        });
        pressFlash(miniPrevBtn);

        miniPlayBox = new FrameLayout(this);
        GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{th.accent, th.accent2});
        pg.setShape(GradientDrawable.OVAL);
        miniPlayBox.setBackground(pg);
        U.elev(miniPlayBox, d(3));
        miniPlayBtn = new IconView(this, Icons.PLAY, 0xFFFFFFFF);
        int pp = Math.round(playSz * 0.25f);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(M, M);
        plp.setMargins(pp, pp, pp, pp);
        miniPlayBox.addView(miniPlayBtn, plp);
        LinearLayout.LayoutParams pboxLp = new LinearLayout.LayoutParams(playSz, playSz);
        pboxLp.leftMargin = d(4);
        pboxLp.rightMargin = d(4);
        rightGroup.addView(miniPlayBox, pboxLp);
        miniPlayBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.toggle();
            }
        });
        pressFlash(miniPlayBox);

        miniNextBtn = new IconView(this, Icons.NEXT, th.text);
        rightGroup.addView(miniNextBtn, new LinearLayout.LayoutParams(ctrl, ctrl));
        miniNextBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.next(false);
            }
        });
        pressFlash(miniNextBtn);

        ((MiniBarLayout) miniCard).setListener(new MiniBarListener() {
            @Override
            public void onScrubPreview(long target) {
                long dur = svc == null ? 0 : svc.duration();
                if (dur <= 0) return;
                miniScrubbing = true;
                if (miniTime != null) {
                    miniTime.setTextColor(th.accent);
                    miniTime.setText(U.mmss(target) + " / " + U.mmss(dur));
                }
                if (miniProg != null) miniProg.setFraction(target / (float) dur);
            }

            @Override
            public void onSeek(long target, boolean precise) {
                long dur = svc == null ? 0 : svc.duration();
                miniScrubbing = false;
                if (miniTime != null) miniTime.setTextColor(th.sub);
                if (svc != null && dur > 0) {
                    long t = Math.max(0, Math.min(dur, target));
                    svc.seekTo(t);
                    if (miniProg != null) miniProg.setFraction(t / (float) dur);
                    if (miniTime != null) miniTime.setText(U.mmss(t) + " / " + U.mmss(dur));
                    U.toast(MainActivity.this, (precise ? "已定位到 " : "已调整到 ") + U.mmss(t));
                }
            }

            @Override
            public void onScrubStart() {
                miniScrubbing = true;
                if (miniTime != null) miniTime.setTextColor(th.accent);
                U.toast(MainActivity.this, "按住拖动：左右滑动精确调整时间");
            }
        });

        // 进度线固定贴在卡片最下方，左右留白、宽度被卡片约束（不再越界）
        miniProg = new ProgressLine(this);
        miniProg.setFillColor(th.accent);
        miniProg.setTrackColor(U.alpha(th.text, 36));
        FrameLayout.LayoutParams prlp = new FrameLayout.LayoutParams(M, d(4));
        prlp.gravity = Gravity.BOTTOM;
        // 圆头细进度条：左右与卡片圆角留白协调，贴卡片底部
        prlp.leftMargin = d(18);
        prlp.rightMargin = d(18);
        prlp.bottomMargin = shadowPad + d(3);
        miniCard.addView(miniProg, prlp);

        miniCoverId = -1;
        return wrap;
    }

    private void openDrawer() {
        if (landscape || drawerRoot == null) return;
        drawerRoot.setVisibility(View.VISIBLE);
        if (sidebar != null && sidebar.getBackground() != null) sidebar.getBackground().setVisible(true, false);
        sidebar.setTranslationX(-d(340));
        sidebar.animate().translationX(0f).setDuration(220).start();
        if (drawerDim != null) {
            drawerDim.setAlpha(0f);
            drawerDim.animate().alpha(1f).setDuration(220).start();
        }
    }

    private void closeDrawer() {
        if (landscape || drawerRoot == null || drawerRoot.getVisibility() != View.VISIBLE) return;
        sidebar.animate().translationX(-d(340)).setDuration(180)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        drawerRoot.setVisibility(View.GONE);
                        if (sidebar != null && sidebar.getBackground() != null) sidebar.getBackground().setVisible(false, false);
                    }
                }).start();
        if (drawerDim != null) drawerDim.animate().alpha(0f).setDuration(180).start();
    }

    // ==================== 页面切换 ====================

    private String pageTitle(String key) {
        if ("home".equals(key)) return "主界面";
        if ("fav".equals(key)) return "收藏";
        if ("playlist".equals(key)) return "歌单";
        if ("chart".equals(key)) return "榜单";
        if ("settings".equals(key)) return "设置";
        if ("perm".equals(key)) return "权限";
        if ("about".equals(key)) return "关于";
        if ("search".equals(key)) return "搜索";
        if ("home".equals(key)) return "主界面";
        return "歌曲";
    }

    private String listName() {
        if (queueNameOverride != null) return queueNameOverride;
        if ("fav".equals(page)) return "我的收藏";
        if ("search".equals(page)) return "搜索结果";
        if ("chart".equals(page)) return "热门榜单";
        if ("home".equals(page)) return mainTitle == null ? "主界面" : mainTitle;
        return "本地音乐";
    }

    private boolean isListPage() {
        return "local".equals(page) || "home".equals(page) || "fav".equals(page) || "search".equals(page);
    }

    private void selectPage(String key, boolean fromUser) {
        MatchScheduler.cancel();
        detailRowUpdaters.clear();
        actionPlaylist = null;
        page = key;
        searching = false;
        query = "";
        ui.removeCallbacks(onlineDebounce);
        onlineLoading = false;
        onlineQueryFor = "";
        onlineResults.clear();
        searchRow.setVisibility(View.GONE);
        topBar.setVisibility(View.VISIBLE);
        searchEdit.setText("");
        topTitle.setText(pageTitle(key));
        updateDrawerSelection(key);
        chartOpenBoard = null;
        updateTopBackState();
        if ("playlist".equals(key)) {
            playlistOpenId = -1;
            plMode = "local";
            lxPlOpenId = null;
            lxPlOpenPlatform = null;
            playlistReturnPage = "playlist";
        }
        queueNameOverride = null;
        if (isListPage()) {
            pageBox.setVisibility(View.GONE);
            pageBox.removeAllViews();
            applyCurrentList();
        } else if ("home".equals(key)) {
            showCustomPage(buildHomePage());
        } else if ("perm".equals(key)) {
            showCustomPage(buildPermPage());
        } else if ("about".equals(key)) {
            showCustomPage(buildAboutPage());
        } else if ("settings".equals(key)) {
            showCustomPage(buildSettingsPage());
        } else if ("chart".equals(key)) {
            showCustomPage(buildChartPage());
        } else if ("playlist".equals(key)) {
            showCustomPage(buildPlaylistPage());
        } else if ("songlists".equals(key)) {
            showCustomPage(buildSongPlaylistsPage());
        } else {
            showCustomPage(buildPlaceholderPage(key));
        }
        if (fromUser && !landscape) closeDrawer();
    }

    private void closeChartDetail() {
        chartOpenBoard = null;
        detailRowUpdaters.clear();
        actionPlaylist = null;
        topTitle.setText(pageTitle("chart"));
        updateChartTools();
        showCustomPage(buildChartPage());
    }

    private boolean isPlaylistDetail() {
        return "playlist".equals(page) && (playlistOpenId >= 0 || lxPlOpenId != null);
    }

    /** 关闭歌单二级页（我的歌单详情 / 平台歌单详情），回到歌单方格主页。 */
    private void closePlaylistDetail() {
        String back = playlistReturnPage == null ? "playlist" : playlistReturnPage;
        playlistReturnPage = "playlist";
        playlistOpenId = -1;
        lxPlOpenId = null;
        lxPlOpenPlatform = null;
        lxPlOpenName = null;
        actionPlaylist = null;
        detailRowUpdaters.clear();
        if ("home".equals(back)) {
            // 从旧的主界面入口进入：回到当前主界面
            selectPage("home", false);
            return;
        }
        topTitle.setText(pageTitle("playlist"));
        showCustomPage(buildPlaylistPage());
    }

    /** 8 家代号歌单广场 → 返回歌单方形列表（我的歌单）。 */
    private void closePlaylistPlatformGrid() {
        plMode = "local";
        playlistOpenId = -1;
        lxPlOpenId = null;
        lxPlOpenPlatform = null;
        lxPlOpenName = null;
        topTitle.setText(pageTitle("playlist"));
        updatePlaylistTools();
        showCustomPage(buildPlaylistPage());
    }

    private void closeLocalCat() {
        if (localCatGroup != null) {
            localCatGroup = null;
            topTitle.setText(catTitle(localCatMode));
            showCustomPage(buildLocalCatPage());
            return;
        }
        selectPage("local", false);
    }

    private void closeSongLists() {
        String back = pageBeforeSearch == null ? "home" : pageBeforeSearch;
        if ("songlists".equals(back) || "search".equals(back)) back = "local";
        selectPage(back, false);
    }

    /** 榜单 / 歌单二级页时顶栏左侧显示圆形返回按钮，并隐藏抽屉菜单按钮。 */
    private void updateTopBackState() {
        boolean detail = ("chart".equals(page) && chartOpenBoard != null) || isPlaylistDetail()
                || ("playlist".equals(page) && plMode != null && !"local".equals(plMode))
                || "songlists".equals(page) || "localcat".equals(page);
        if (topBackBtn != null) topBackBtn.setVisibility(detail ? View.VISIBLE : View.GONE);
        if (menuBtn != null) {
            boolean showMenu = !(landscape && sidebarOpen) && !detail;
            menuBtn.setVisibility(showMenu ? View.VISIBLE : View.GONE);
        }
    }

    private void showCustomPage(View v) {
        listView.setVisibility(View.GONE);
        gridView.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        if (viewToggleSlot != null) viewToggleSlot.setVisibility(View.GONE);
        if ("localcat".equals(page)) {
            // 本地二级分类页：4 个圆形分类按钮显示在顶栏搜索按钮左侧
            updateLocalTools();
        } else if (localToolsSlot != null) {
            localToolsSlot.setVisibility(View.GONE);
        }
        if (favToolsSlot != null) favToolsSlot.setVisibility(View.GONE);
        if (selectingLocal) resetLocalSelectState();
        if (playlistToolsSlot != null) {
            if ("playlist".equals(page)) {
                playlistToolsSlot.setVisibility(View.VISIBLE);
                updatePlaylistTools();
            } else {
                playlistToolsSlot.setVisibility(View.GONE);
            }
        }
        if (chartToolsSlot != null) {
            if ("chart".equals(page)) {
                chartToolsSlot.setVisibility(View.VISIBLE);
                updateChartTools();
            } else {
                chartToolsSlot.setVisibility(View.GONE);
            }
        }
        updateTopBackState();
        if (azBar != null) azBar.setVisibility(View.GONE);
        if (azBubble != null) azBubble.setVisibility(View.GONE);
        int ot = topPad() + topBarH();
        int ob = miniHeight() + d(8);
        if (v instanceof ScrollView) {
            ScrollView psv = (ScrollView) v;
            psv.setClipToPadding(false);
            psv.setPadding(0, ot, 0, ob);
            pageBox.setPadding(0, 0, 0, 0);
        } else {
            pageBox.setPadding(0, ot, 0, ob);
        }
        pageBox.removeAllViews();
        pageBox.addView(v, new FrameLayout.LayoutParams(M, M));
        pageBox.setVisibility(View.VISIBLE);
        setTopSub("");
    }

    private void setTopSub(String sub) {
        if (topSub == null) return;
        boolean empty = sub == null || sub.isEmpty();
        topSub.setText(empty ? "" : sub);
        topSub.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void applyCurrentList() {
        List<Song> src;
        String sub;
        if ("fav".equals(page)) {
            src = FavStore.favorites(this, Library.snapshot());
            sub = src.size() + " 首 · 已收藏";
        } else if ("home".equals(page)) {
            List<Song> qsrc = null;
            String qname = null;
            if (svc != null) {
                List<Song> live = svc.queueSnapshot();
                if (!live.isEmpty()) {
                    qsrc = live;
                    qname = svc.queueName();
                }
            }
            if (qsrc == null || qsrc.isEmpty()) {
                MainQueueStore.Snapshot sn = MainQueueStore.load(this);
                if (sn != null && !sn.songs.isEmpty()) {
                    qsrc = sn.songs;
                    qname = sn.name;
                }
            }
            if (qsrc == null || qsrc.isEmpty()) {
                src = Library.snapshot();
                qname = "歌曲";
                sub = src.size() + " 首 · 当前暂无播放歌单";
            } else {
                src = qsrc;
                sub = src.size() + " 首 · 当前歌单";
            }
            mainTitle = Wording.clean((qname == null || qname.trim().isEmpty()) ? "主界面" : qname.trim());
            topTitle.setText(mainTitle);
        } else if ("search".equals(page)) {
            final String q = query == null ? "" : query.trim();
            src = new ArrayList<>(Library.search(query));
            int localN = src.size();
            if (!q.isEmpty() && prefs.onlineSearch()) {
                if (onlineQueryFor.equals(q) && !onlineLoading && !onlineResults.isEmpty()) {
                    java.util.HashSet<String> keys = new java.util.HashSet<>();
                    for (Song ls : src) keys.add((ls.titleText() + "|" + ls.artistText()).toLowerCase());
                    int added = 0;
                    for (Song os : onlineResults) {
                        String k = (os.titleText() + "|" + os.artistText()).toLowerCase();
                        if (keys.add(k)) {
                            src.add(os);
                            added++;
                        }
                    }
                    sub = localN + " 首本地 · " + added + " 首在线" + (added < onlineResults.size() ? "（已去重）" : "");
                } else if (onlineLoading) {
                    sub = localN + " 首本地 · 正在搜索在线…";
                } else if (onlineQueryFor.equals(q) && onlineResults.isEmpty()) {
                    sub = localN + " 首本地 · 在线无结果";
                } else {
                    sub = localN + " 首本地";
                }
            } else {
                sub = q.isEmpty() ? "输入关键词开始搜索" : ("找到 " + localN + " 首");
            }
        } else {
            src = Library.snapshot();
            sub = src.size() + " 首 · A-Z 索引快速定位";
        }
        setTopSub(sub);
        shown.clear();
        shown.addAll(src);
        adapter.setData(shown);
        gridAdapter.setData(shown);
        if (src.isEmpty()) {
            if ("fav".equals(page)) {
                showEmpty("还没有收藏的歌曲", "在列表点亮 ♥ 即可收藏", false, null);
            } else if ("search".equals(page)) {
                if (onlineLoading) showEmpty("正在搜索在线歌曲…", "同时匹配本地与在线曲库（iTunes 试听）", false, null);
                else showEmpty("没有找到相关歌曲", "换个关键词试试，支持歌名 / 歌手 / 专辑", false, null);
            } else if ("home".equals(page)) {
                showEmpty("当前歌单还是空的", "在歌单 / 榜单里播放歌曲后，这里会显示正在播放的歌曲列表", false, null);
            } else {
                showEmpty("还没有本地歌曲", "把音乐文件放进本机 Music 或 Download 目录，再点下方按钮重新扫描", true, "扫描本地音乐");
            }
        } else {
            emptyView.setVisibility(View.GONE);
        }
        applyViewMode();
        // 第二十九轮：只匹配当前歌曲附近的 5 首，串行调度防止音源过载
        MatchScheduler.matchWindow(this, shown, anchorIndexIn(shown), prefs, new Runnable() {
            @Override
            public void run() {
                refreshMatchUi();
            }
        });
    }

    /** 当前列表锚点：优先正在播放的歌曲位置，否则第 0 首。 */
    private int anchorIndexIn(List<Song> list) {
        if (list == null || list.isEmpty()) return 0;
        Song cur = svc != null ? svc.currentSong() : null;
        if (cur == null) return 0;
        for (int i = 0; i < list.size(); i++) {
            Song s = list.get(i);
            if (s != null && s.id == cur.id) return i;
        }
        return 0;
    }

    private void showEmpty(String title, String sub, boolean showBtn, String btnText) {
        emptyTitle.setText(title);
        emptySub.setText(sub);
        emptyBtn.setVisibility(showBtn ? View.VISIBLE : View.GONE);
        if (btnText != null) emptyBtn.setText(btnText);
        emptyView.setVisibility(View.VISIBLE);
    }

    // ==================== 搜索 ====================

    private void openSearch() {
        pageBeforeSearch = page;
        searching = true;
        page = "search";
        query = "";
        ui.removeCallbacks(onlineDebounce);
        onlineLoading = false;
        onlineQueryFor = "";
        onlineResults.clear();
        topBar.setVisibility(View.GONE);
        searchRow.setVisibility(View.VISIBLE);
        if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
        searchEdit.setText("");
        searchEdit.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(searchEdit, InputMethodManager.SHOW_IMPLICIT);
        pageBox.setVisibility(View.GONE);
        pageBox.removeAllViews();
        applyCurrentList();
    }

    private void closeSearch() {
        searching = false;
        query = "";
        searchEdit.setText("");
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchEdit.getWindowToken(), 0);
        searchRow.setVisibility(View.GONE);
        if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
        topBar.setVisibility(View.VISIBLE);
        selectPage(pageBeforeSearch == null ? "local" : pageBeforeSearch, false);
    }

    private void hideSearchSuggestions() {
        if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
    }

    /** 搜索栏下方的实时联想：歌曲名 / 歌手 / 专辑任意字段匹配，最多展示 8 条。 */
    private void refreshSearchSuggestions() {
        if (suggestPanel == null) return;
        String q = query == null ? "" : query.trim().toLowerCase();
        if (q.isEmpty()) {
            suggestPanel.removeAllViews();
            suggestPanel.setVisibility(View.GONE);
            return;
        }
        List<Song> all = Library.snapshot();
        List<Song> hits = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (Song s : all) {
            String t = s.titleText() == null ? "" : s.titleText();
            String a = s.artistText() == null ? "" : s.artistText();
            String al = s.albumText() == null ? "" : s.albumText();
            if (!(t.toLowerCase().contains(q) || a.toLowerCase().contains(q) || al.toLowerCase().contains(q))) continue;
            String k = (t + "|" + a).toLowerCase();
            if (seen.add(k)) hits.add(s);
            if (hits.size() >= 8) break;
        }
        suggestPanel.removeAllViews();
        if (hits.isEmpty()) {
            suggestPanel.setVisibility(View.GONE);
            return;
        }
        for (int i = 0; i < hits.size(); i++) {
            final Song s = hits.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(d(16), 0, d(12), 0);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = tv(s.titleText(), 14f, th.text, true);
            U.marquee(title);
            texts.addView(title, new LinearLayout.LayoutParams(M, W));
            String sub = s.artistText();
            if (s.albumText() != null && !s.albumText().isEmpty()) sub += " · " + s.albumText();
            TextView subTv = tv(sub, 11.3f, th.sub, false);
            U.marquee(subTv);
            texts.addView(subTv, new LinearLayout.LayoutParams(M, W));
            row.addView(texts, llp(0, W, 1));
            TextView go = tv("歌单 ›", 12f, th.accent, true);
            go.setPadding(d(10), 0, d(4), 0);
            row.addView(go);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    openSongPlaylists(s);
                }
            });
            suggestPanel.addView(row, new LinearLayout.LayoutParams(M, d(54)));
            if (i < hits.size() - 1) {
                View div = new View(this);
                div.setBackgroundColor(U.alpha(th.text, 16));
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(M, d(1));
                dl.leftMargin = d(14);
                dl.rightMargin = d(14);
                suggestPanel.addView(div, dl);
            }
        }
        suggestPanel.setVisibility(View.VISIBLE);
    }

    private boolean sameSongForLookup(Song a, Song b) {
        if (a == null || b == null) return false;
        String ta = (a.titleText() + "|" + a.artistText()).trim().toLowerCase();
        String tb = (b.titleText() + "|" + b.artistText()).trim().toLowerCase();
        if (ta.equals(tb)) return true;
        if (a.path != null && !a.path.isEmpty() && a.path.equals(b.path)) return true;
        return a.uri != null && !a.uri.isEmpty() && a.uri.equals(b.uri);
    }

    /** 点击搜索联想项：跳到「含这首歌的所有歌单」列表页。 */
    private void openSongPlaylists(Song s) {
        hideSearchSuggestions();
        songListLabel = s.titleText() == null ? "" : s.titleText();
        songListArtist = s.artistText() == null ? "" : s.artistText();
        songListAlbum = s.albumText() == null ? "" : s.albumText();
        songListKey = (songListLabel + "|" + songListArtist).toLowerCase();
        searching = false;
        query = "";
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchEdit.getWindowToken(), 0);
        searchRow.setVisibility(View.GONE);
        topBar.setVisibility(View.VISIBLE);
        page = "songlists";
        topTitle.setText("含这首歌的歌单");
        updateDrawerSelection("");
        showCustomPage(buildSongPlaylistsPage());
    }

    private View buildSongPlaylistsPage() {
        ScrollView sv = new ScrollView(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));

        TextView head = tv("「" + songListLabel + "」" + (songListArtist.isEmpty() ? "" : " - " + songListArtist), 17f, th.text, true);
        U.marquee(head);
        v.addView(head, new LinearLayout.LayoutParams(M, W));
        TextView tip = tv("以下歌单都包含这首歌，点击进入歌单", 11.8f, th.sub, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
        tlp.topMargin = d(4);
        tlp.bottomMargin = d(10);
        v.addView(tip, tlp);

        Song probe = new Song();
        probe.title = songListLabel;
        probe.artist = songListArtist;
        final List<PlaylistStore.Playlist> hits = new ArrayList<>();
        for (PlaylistStore.Playlist p : PlaylistStore.load(this)) {
            for (Song ps : p.songs) {
                if (sameSongForLookup(ps, probe)) {
                    hits.add(p);
                    break;
                }
            }
        }
        if (hits.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(d(16), d(34), d(16), d(34));
            empty.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 220 : 255), d(18), th.cardStroke, 1));
            TextView e1 = tv("还没有歌单包含这首歌", 15f, th.text, true);
            empty.addView(e1);
            TextView e2 = tv("长按歌曲选择「添加到歌单」，加入后就会出现在这里", 12f, th.sub, false);
            LinearLayout.LayoutParams e2lp = new LinearLayout.LayoutParams(W, W);
            e2lp.topMargin = d(6);
            empty.addView(e2, e2lp);
            v.addView(empty, new LinearLayout.LayoutParams(M, W));
        } else {
            for (int i = 0; i < hits.size(); i++) {
                final PlaylistStore.Playlist p = hits.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(d(16), d(10), d(14), d(10));
                row.setBackground(U.roundBg(th.card, d(14), th.cardStroke, 1));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
                rlp.bottomMargin = d(8);
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView name = tv(p.name == null ? "未命名歌单" : p.name, 14.5f, th.text, true);
                U.marquee(name);
                col.addView(name, new LinearLayout.LayoutParams(M, W));
                int cnt = 0;
                for (Song ps : p.songs) if (sameSongForLookup(ps, probe)) cnt++;
                TextView meta = tv("共 " + p.songs.size() + " 首 · 含这首歌 " + cnt + " 个版本", 11.3f, th.sub, false);
                col.addView(meta, new LinearLayout.LayoutParams(M, W));
                row.addView(col, llp(0, W, 1));
                TextView go = tv("进入 ›", 12.5f, th.accent, true);
                row.addView(go);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View vv) {
                        selectPage("playlist", false);
                        playlistOpenId = p.id;
                        lxPlOpenId = null;
                        topTitle.setText(playlistOpenId == p.id ? "歌单 · " + (p.name == null ? "未命名歌单" : p.name) : pageTitle("playlist"));
                        showCustomPage(buildPlaylistPage());
                    }
                });
                v.addView(row, rlp);
            }
        }
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        sv.setClipToPadding(false);
        return sv;
    }

    // ==================== 本地扫描与权限 ====================

    private boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) return true;
        try {
            return Environment.isExternalStorageManager();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 本地音乐完整读取权限：
     * - Android 4.4~5.x：安装时授予存储权限；
     * - Android 6~10：运行时 READ_EXTERNAL_STORAGE；
     * - Android 11~12：存储读取 + 「所有文件访问权限」（MANAGE_EXTERNAL_STORAGE），才能直扫所有文件夹；
     * - Android 13+：READ_MEDIA_AUDIO + 「所有文件访问权限」，才能覆盖 U 盘 / 移动硬盘等外接卷。
     */
    private boolean hasAudioPerm() {
        if (Build.VERSION.SDK_INT < 23) return true;
        String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return hasAllFilesAccess();
    }

    private String[] mediaRuntimePerms() {
        List<String> l = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 23) return new String[0];
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED)
                l.add(Manifest.permission.READ_MEDIA_AUDIO);
        } else {
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
                l.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        return l.toArray(new String[0]);
    }

    private boolean hasOverlayPerm() {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return Settings.canDrawOverlays(this);
        } catch (Throwable t) {
            return false;
        }
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable ignored) {
                openAppSettings();
            }
        }
    }

    private void openOverlaySettings() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) {
            openAppSettings();
        }
    }

    /** 点击「本地音乐读取 / 去授权」：按系统版本依次申请运行时权限 → 所有文件访问权限 → 扫描。 */
    private void requestStoragePermissionFlow() {
        if (Build.VERSION.SDK_INT < 23) {
            scanAsync();
            return;
        }
        String[] need = mediaRuntimePerms();
        if (need.length > 0) {
            prefs.setPermAsked(true);
            requestPermissions(need, REQ_PERM);
            return;
        }
        if (Build.VERSION.SDK_INT >= 30 && !hasAllFilesAccess()) {
            requestAllFilesAccess();
            return;
        }
        scanAsync();
    }

    private String[] neededPerms() {
        List<String> l = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 23) return new String[0];
        for (String p : mediaRuntimePerms()) l.add(p);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            l.add(Manifest.permission.POST_NOTIFICATIONS);
        return l.toArray(new String[0]);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (Build.VERSION.SDK_INT >= 23) super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM_NOTI) {
            if ("perm".equals(page)) showCustomPage(buildPermPage());
            return;
        }
        if (requestCode != REQ_PERM) return;
        if (Build.VERSION.SDK_INT >= 30 && mediaRuntimePerms().length == 0 && !hasAllFilesAccess()) {
            // 运行时媒体权限已给，继续引导开启「所有文件访问权限」以覆盖全部文件夹与 U 盘 / 移动硬盘
            requestAllFilesAccess();
        } else if (hasAudioPerm() && (Library.count() == 0 || !lastStorageOk)) {
            scanAsync();
        }
        if ("perm".equals(page)) showCustomPage(buildPermPage());
    }

    private void scanAsync() {
        scanAsync(true);
    }

    private void scanAsync(final boolean showHint) {
        if (scanning) return;
        if (!hasAudioPerm()) {
            String sub = Build.VERSION.SDK_INT >= 30
                    ? "需要授予“音乐与音频”及“所有文件访问权限”，才能扫描全部文件夹（含 U 盘 / 移动硬盘）"
                    : "授予“存储 / 音乐与音频”权限后才能扫描本机歌曲";
            showEmpty("需要读取本地音乐权限", sub, true, "去授权");
            return;
        }
        scanning = true;
        if (showHint && ("local".equals(page) || "search".equals(page))) {
            showEmpty("正在扫描本地音乐…", "正在读取媒体库中的音频文件", false, null);
        }
        scanPool.execute(new Runnable() {
            @Override
            public void run() {
                Library.scan(getApplicationContext());
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        scanning = false;
                        if (isListPage()) applyCurrentList();
                        if ("settings".equals(page)) {
                            showCustomPage(buildSettingsPage());
                            U.toast(MainActivity.this, "扫描完成，共 " + Library.count() + " 首本地歌曲");
                        }
                        refreshNowPlaying();
                        maybeAutoPlayOnStart();
                        if (listBounce != null) listBounce.finishRefresh();
                        if (gridBounce != null) gridBounce.finishRefresh();
                    }
                });
            }
        });
    }

    // ==================== 设置页（全部选项 + 主题色卡） ====================

    private void refreshSettingsIfVisible() {
        if ("settings".equals(page)) showCustomPage(buildSettingsPage());
    }

    private View buildSettingsPage() {
        lyricColorRefreshers.clear();
        rainbowSwitch = null;
        ScrollView sv = new ScrollView(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(2), padH, d(26));

        TextView intro = tv("所有选项集中在这里，修改后立即生效", 11.5f, th.sub, false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(M, W);
        ilp.topMargin = d(2);
        ilp.bottomMargin = d(2);
        v.addView(intro, ilp);

        // ---------- 启动 ----------
        addSection(v, "启动");
        final String[] startNames = {"主界面", "歌单", "榜单", "本地", "播放页面"};
        final String[] startKeys = {"home", "playlist", "chart", "local", "player"};
        int startIdx = 0;
        for (int i = 0; i < startKeys.length; i++) {
            if (startKeys[i].equals(prefs.startPage())) {
                startIdx = i;
                break;
            }
        }
        addValueRow(v, "软件启动默认", "打开软件后直接进入的页面（默认主界面）", startNames[startIdx], new Runnable() {
            @Override
            public void run() {
                int cur = 0;
                for (int i = 0; i < startKeys.length; i++) {
                    if (startKeys[i].equals(prefs.startPage())) {
                        cur = i;
                        break;
                    }
                }
                choose("软件启动默认", startNames, cur, new OnPick() {
                    @Override
                    public void pick(int which) {
                        prefs.setStartPage(startKeys[which]);
                        U.toast(MainActivity.this, "启动默认页已设为「" + startNames[which] + "」");
                    }
                });
            }
        });
        final String[] remoteNames = {"标准媒体键", "仅通知栏"};
        addValueRow(v, "方控模式", "方向盘 / 蓝牙媒体键的响应方式", remoteNames[safeIdx(prefs.remoteMode(), 2)], new Runnable() {
            @Override
            public void run() {
                choose("方控模式", remoteNames, safeIdx(prefs.remoteMode(), 2), new OnPick() {
                    @Override
                    public void pick(int which) {
                        prefs.setRemoteMode(which);
                    }
                });
            }
        });
        addSwitchRow(v, "开机自启", "开机完成后自动打开极速音乐", prefs.bootStart(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setBootStart(b);
            }
        });

        // ---------- 外观 ----------
        addSection(v, "外观");
        addValueRow(v, "主题", "浅色 / 深色，点击直接切换（默认浅色）", prefs.dark() ? "深色" : "浅色", new Runnable() {
            @Override
            public void run() {
                // 只有两个主题：点击直接切换，不弹窗
                prefs.setTheme(prefs.dark() ? Prefs.THEME_LIGHT : Prefs.THEME_DARK);
                rebuildUi();
            }
        });
        addThemeColorCard(v);
        // 第三十三轮：主题新增透明 / 磨砂 / 液态玻璃三档滑条（0~100%，默认 0 即当前效果）
        addGlassSlider(v, "透明", "玻璃面板透明度，0% 为当前效果，越高越透明", 0);
        addGlassSlider(v, "磨砂", "玻璃面板磨砂颗粒与雾面感，0% 为当前效果，越高越明显", 1);
        addGlassSlider(v, "液态玻璃", "流光光带与镜面高光强度，0% 为当前效果，越高越通透流动", 2);
        addSwitchRow(v, "流光动效", "背景光斑缓慢流动", prefs.flowAnim(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setFlowAnim(b);
                if (flow != null) flow.setAnimate(b);
            }
        });
        addSwitchRow(v, "状态栏显示", "关闭时隐藏系统状态栏，界面更沉浸（默认关闭）", prefs.statusBarVisible(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setStatusBarVisible(b);
                rebuildUi();
            }
        });

        // ---------- 播放 ----------
        addSection(v, "播放");
        addSwitchRow(v, "启动软件自动播放", "打开软件后自动恢复上次歌曲并开始播放", prefs.autoPlayOnStart(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setAutoPlayOnStart(b);
            }
        });
        final String[] modeNames = {"列表循环", "单曲循环", "随机播放"};
        addValueRow(v, "播放模式", "列表循环 / 单曲循环 / 随机播放", modeNames[safeIdx(prefs.playMode(), 3)], new Runnable() {
            @Override
            public void run() {
                choose("播放模式", modeNames, safeIdx(prefs.playMode(), 3), new OnPick() {
                    @Override
                    public void pick(int which) {
                        prefs.setPlayMode(which);
                        if (svc != null) svc.setMode(which);
                    }
                });
            }
        });
        addSwitchRow(v, "记忆播放进度", "下次打开从上次听到的位置继续播放", prefs.rememberProgress(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setRememberProgress(b);
            }
        });
        final String[] qualityNames = {"自动（从低到高依次尝试）", "128K", "320K", "FLAC", "FLAC 24bit"};
        addValueRow(v, "优先播放音质", "自动：从低到高依次选择；指定档位：有则优先该码率，缺档自动选可用音质",
                qualityNames[safeIdx(prefs.audioQuality(), qualityNames.length)], new Runnable() {
                    @Override
                    public void run() {
                        choose("优先播放音质", qualityNames, safeIdx(prefs.audioQuality(), qualityNames.length), new OnPick() {
                            @Override
                            public void pick(int which) {
                                prefs.setAudioQuality(which);
                            }
                        });
                    }
                });

        // ---------- 在线播放 ----------
        addSection(v, "在线播放");
        addOnlineCacheSlider(v);

        // ---------- 歌词 ----------
        addSection(v, "歌词");
        addValueRow(v, "歌词动效", "共 8 种动效，播放页实时生效", LyricFx.NAMES[safeIdx(prefs.lyricEffect(), LyricFx.COUNT)], new Runnable() {
            @Override
            public void run() {
                choose("歌词动效", LyricFx.NAMES, safeIdx(prefs.lyricEffect(), LyricFx.COUNT), new OnPick() {
                    @Override
                    public void pick(int which) {
                        prefs.setLyricEffect(which);
                    }
                });
            }
        });
        addSwitchRow(v, "卡拉OK", "当前句按时间逐字填充高亮", prefs.karaoke(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setKaraoke(b);
            }
        });
        rainbowSwitch = addSwitchRow(v, "彩虹字体", "所有歌词显示为彩虹渐变字体；选择歌词颜色时自动关闭", prefs.lyricRainbow(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setLyricRainbow(b);
                refreshLyricColorCards();
            }
        });
        addSwitchRow(v, "繁体转简体", "歌曲名、歌手、专辑与歌词中的繁体字自动转为简体", prefs.t2s(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setT2s(b);
                Zh.setEnabled(b);
                if (svc != null) svc.reloadLyrics();
                if (isListPage()) applyCurrentList();
                refreshNowPlaying();
            }
        });
        addSwitchRow(v, "歌词翻译", "外文歌词自动匹配中文翻译，译文与原歌词同时显示", prefs.lyricTranslation(), new PrefSetter() {
            @Override
            public void set(boolean b) {
                prefs.setLyricTranslation(b);
                if (svc != null) svc.reloadLyrics();
            }
        });
        addLyricColorCard(v);
        addLyricFontSlider(v);
        // 第三十五轮：歌词行数（1~20，横屏默认12 / 竖屏默认7）与歌词行高（1dp~20dp）
        addIntSliderCard(v, "歌词行数",
                "同时显示 1 ~ 20 行；横屏默认 12 行，竖屏默认 7 行；行数过多、字体或行高过大时自动压缩，防止超出屏幕",
                prefs.lyricLinesFor(landscape), 1, 20, "行", new IntSetter() {
                    @Override
                    public void set(int x) {
                        prefs.setLyricLines(x);
                    }
                });
        addIntSliderCard(v, "歌词行高",
                "每行歌词的额外高度 1dp ~ 20dp，默认 12dp；超出屏幕时自动压缩行高与字体",
                prefs.lyricLineHeightDp(), 1, 20, "dp", new IntSetter() {
                    @Override
                    public void set(int x) {
                        prefs.setLyricLineHeightDp(x);
                    }
                });

        // ---------- 自定义音源（内置音源已移除，需手动添加） ----------
        addSection(v, "在线音源（需手动添加）");
        TextView srcTip = tv("本软件不内置任何在线音源。请自行手动添加音源脚本（.js）或 URL 模板，并确保来源合法；在线歌曲、歌单与榜单仅使用你手动添加并启用的音源匹配播放地址，未匹配到会自动跳过当前歌曲。", 11.5f, th.sub, false);
        srcTip.setLineSpacing(0f, 1.2f);
        srcTip.setPadding(d(6), 0, d(6), d(2));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(M, W);
        stlp.topMargin = d(2);
        v.addView(srcTip, stlp);
        final List<SourceApi.Custom> customSources = SourceApi.loadCustom(prefs);
        if (customSources.isEmpty()) {
            TextView none = tv("尚未添加音源，点击下方「添加自定义音源」手动添加。", 12f, th.sub, false);
            none.setPadding(d(16), d(10), d(16), d(6));
            v.addView(none, new LinearLayout.LayoutParams(M, W));
        }
        for (int i = 0; i < customSources.size(); i++) {
            final SourceApi.Custom c = customSources.get(i);
            final int idx = i;
            addCustomSourceRow(v, c, idx);
        }
        addValueRow(v, "添加自定义音源", "支持音源脚本链接（.js）或 URL 模板；名称不填时自动获取", "添加", new Runnable() {
            @Override
            public void run() {
                showCustomSourceDialog();
            }
        });
        addSourceTimeoutSlider(v);

        // ---------- 下载与命名 ----------
        addSection(v, "下载与命名");
        final String[] dlNames = {"原始音质", "FLAC 无损", "MP3 320K", "MP3 128K"};
        addValueRow(v, "下载音质", "在线歌曲下载时优先请求的音质（随在线音源启用）", dlNames[safeIdx(prefs.downloadFormat(), 4)], new Runnable() {
            @Override
            public void run() {
                choose("下载音质", dlNames, safeIdx(prefs.downloadFormat(), 4), new OnPick() {
                    @Override
                    public void pick(int which) {
                        prefs.setDownloadFormat(which);
                    }
                });
            }
        });
        final String[] nameStyleNames = {
                "歌名-歌手",
                "歌手-歌名",
                "仅歌名"
        };
        addValueRow(v, "文件命名", "下载文件命名顺序（歌名与歌手的排列方式）",
                nameStyleNames[safeIdx(prefs.nameStyle(), 3)], new Runnable() {
                    @Override
                    public void run() {
                        choose("文件命名", nameStyleNames, safeIdx(prefs.nameStyle(), 3), new OnPick() {
                            @Override
                            public void pick(int which) {
                                prefs.setNameStyle(which);
                            }
                        });
                    }
                });
        final String[] sepNames = {
                "-（短横线）",
                "_（下划线）",
                "空格"
        };
        addValueRow(v, "命名分隔符", "歌名与歌手之间的分隔符",
                sepNames[safeIdx(prefs.nameSep(), 3)], new Runnable() {
                    @Override
                    public void run() {
                        choose("命名分隔符", sepNames, safeIdx(prefs.nameSep(), 3), new OnPick() {
                            @Override
                            public void pick(int which) {
                                prefs.setNameSep(which);
                            }
                        });
                    }
                });
        addValueRow(v, "下载目录", "下载歌曲保存的完整目录（点击可手动修改）\n当前：" + Downloader.displayDir(this, prefs),
                "修改", new Runnable() {
                    @Override
                    public void run() {
                        showDownloadDirDialog();
                    }
                });

        // ---------- 本地 ----------
        addSection(v, "本地");
        addValueRow(v, "扫描目录", "留空为全部目录；多个关键词用逗号分隔（如 music,download）",
                prefs.scanFolders().isEmpty() ? "全部目录" : prefs.scanFolders(), new Runnable() {
                    @Override
                    public void run() {
                        showScanFoldersDialog();
                    }
                });
        addValueRow(v, "重新扫描本地音乐", "重新读取媒体库并刷新歌曲列表", "立即扫描", new Runnable() {
            @Override
            public void run() {
                U.toast(MainActivity.this, "开始扫描本地音乐…");
                scanAsync();
            }
        });

        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        sv.setClipToPadding(false);
        return sv;
    }

    /** 主题色卡（沿用极速桌面做法）：16+1 个圆点，前 17 个为预设色，最后一个是彩虹圆「＋」打开自定义取色。 */
    private void addThemeColorCard(LinearLayout parent) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 235 : 255), d(14), th.cardStroke, 1));
        int cardPad = d(14);
        wrap.setPadding(cardPad, d(10), cardPad, d(12));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(M, W);
        wlp.topMargin = d(8);
        parent.addView(wrap, wlp);

        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.HORIZONTAL);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = tv("主题色卡", 13f, th.text, true);
        caption.addView(label, llp(0, W, 1));
        TextView hex = tv(String.format("#%06X", 0xFFFFFF & prefs.themeColor()), 11.5f, th.sub, false);
        caption.addView(hex);
        wrap.addView(caption, new LinearLayout.LayoutParams(M, W));

        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        int avail = sw() - sideW - 2 * padH - 2 * cardPad - d(4);
        int gap = d(6);
        final int n = THEME_COLORS.length + 1;
        int dot = (int) U.clamp((avail - gap * (n - 1)) / (float) n, d(17), d(36));
        int cur = prefs.themeColor();

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(M, W);
        lineLp.topMargin = d(10);
        wrap.addView(line, lineLp);

        for (int i = 0; i < n; i++) {
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dot, dot);
            if (i > 0) dlp.leftMargin = gap;
            if (i < THEME_COLORS.length) {
                final int color = THEME_COLORS[i];
                View dotView = new View(this);
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.OVAL);
                gd.setColor(color);
                boolean sel = cur == color;
                gd.setStroke(d(sel ? 2.4f : 1f), sel ? th.text : U.alpha(th.text, 46));
                dotView.setBackground(gd);
                dotView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        setThemeColor(color);
                    }
                });
                line.addView(dotView, dlp);
            } else {
                // 自定义：纯彩虹渐变圆（去掉中间的十字）
                TextView custom = new TextView(this);
                GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF5AC8FA, 0xFF007AFF, 0xFFAF52DE});
                gd.setShape(GradientDrawable.OVAL);
                boolean sel = isCustomColor(cur);
                gd.setStroke(d(sel ? 2.4f : 1f), sel ? th.text : U.alpha(th.text, 46));
                custom.setBackground(gd);
                custom.setText("");
                custom.setGravity(Gravity.CENTER);
                custom.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        new ColorPickerDialog(MainActivity.this, th, prefs.themeColor(), new ColorPickerDialog.Listener() {
                            @Override
                            public void onColor(int argb) {
                                setThemeColor(argb);
                            }
                        }).show(root);
                    }
                });
                line.addView(custom, dlp);
            }
        }
    }

    private boolean isCustomColor(int cur) {
        for (int c : THEME_COLORS) if (c == cur) return false;
        return true;
    }

    /** 歌词颜色色卡：当前歌词 / 准备歌词各一行，共用同一套 17 色预设 + 彩虹自定义；完全独立于主题。 */
    private void addLyricColorCard(LinearLayout parent) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 235 : 255), d(14), th.cardStroke, 1));
        int cardPad = d(14);
        wrap.setPadding(cardPad, d(10), cardPad, d(12));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(M, W);
        wlp.topMargin = d(8);
        parent.addView(wrap, wlp);

        TextView label = tv("歌词颜色", 13f, th.text, true);
        wrap.addView(label);

        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        int avail = sw() - sideW - 2 * padH - 2 * cardPad - d(4);

        int curActive = prefs.lyricCurrentColor();
        int curNext = prefs.lyricNextColor();
        LinearLayout head1 = new LinearLayout(this);
        head1.setOrientation(LinearLayout.HORIZONTAL);
        head1.setGravity(Gravity.CENTER_VERTICAL);
        TextView t1 = tv("当前歌词", 12f, th.sub, true);
        head1.addView(t1, llp(0, W, 1));
        TextView h1 = tv(String.format("#%06X", 0xFFFFFF & curActive), 11f, th.sub, false);
        head1.addView(h1);
        LinearLayout.LayoutParams h1lp = new LinearLayout.LayoutParams(M, W);
        h1lp.topMargin = d(9);
        wrap.addView(head1, h1lp);
        addLyricColorLine(wrap, true, avail, h1);

        LinearLayout head2 = new LinearLayout(this);
        head2.setOrientation(LinearLayout.HORIZONTAL);
        head2.setGravity(Gravity.CENTER_VERTICAL);
        TextView t2 = tv("准备歌词", 12f, th.sub, true);
        head2.addView(t2, llp(0, W, 1));
        TextView h2 = tv(String.format("#%06X", 0xFFFFFF & curNext), 11f, th.sub, false);
        head2.addView(h2);
        LinearLayout.LayoutParams h2lp = new LinearLayout.LayoutParams(M, W);
        h2lp.topMargin = d(9);
        wrap.addView(head2, h2lp);
        addLyricColorLine(wrap, false, avail, h2);
    }

    private void addLyricColorLine(LinearLayout wrap, final boolean current, int avail, final TextView hexView) {
        int gap = d(5);
        final int n = LYRIC_COLORS.length + 1; // 第一格纯黑 + 17 个预设色 + 最后 1 个彩虹自定义（无“自动”，不受主题控制）
        int dot = (int) U.clamp((avail - gap * (n - 1)) / (float) n, d(16), d(34));
        final int cur = current ? prefs.lyricCurrentColor() : prefs.lyricNextColor();
        final int[] colors = new int[n];
        System.arraycopy(LYRIC_COLORS, 0, colors, 0, LYRIC_COLORS.length);
        colors[n - 1] = cur;

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(M, W);
        lineLp.topMargin = d(8);
        wrap.addView(line, lineLp);

        final View[] dots = new View[n];
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = new Runnable() {
            @Override
            public void run() {
                int now = current ? prefs.lyricCurrentColor() : prefs.lyricNextColor();
                boolean rainbowOn = prefs.lyricRainbow();
                for (int i = 0; i < dots.length; i++) {
                    View dv = dots[i];
                    if (dv == null) continue;
                    boolean isCustom = i == n - 1;
                    if (isCustom) {
                        // 最后一格始终显示为自定义色卡（彩虹渐变）；彩虹字体开启时置灰；绝不被普通预设色覆盖
                        if (rainbowOn) {
                            GradientDrawable g = new GradientDrawable();
                            g.setShape(GradientDrawable.OVAL);
                            g.setColor(0xFF9AA0AA);
                            g.setStroke(d(1f), U.alpha(th.text, 46));
                            dv.setBackground(g);
                        } else {
                            GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                                    new int[]{0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF5AC8FA, 0xFF007AFF, 0xFFAF52DE});
                            gd.setShape(GradientDrawable.OVAL);
                            gd.setStroke(d(1f), U.alpha(th.text, 46));
                            dv.setBackground(gd);
                        }
                    } else {
                        GradientDrawable gd = new GradientDrawable();
                        gd.setShape(GradientDrawable.OVAL);
                        gd.setColor(rainbowOn ? 0xFF9AA0AA : colors[i]);
                        boolean sel = !rainbowOn && colors[i] == now;
                        gd.setStroke(d(sel ? 2.4f : 1f), sel ? th.text : U.alpha(th.text, 46));
                        dv.setBackground(gd);
                    }
                }
                if (hexView != null) hexView.setText(rainbowOn ? "彩虹字体" : String.format("#%06X", 0xFFFFFF & now));
            }
        };
        lyricColorRefreshers.add(refresh[0]);

        for (int i = 0; i < n; i++) {
            final int idx = i;
            final int color = colors[i];
            final boolean isCustom = i == n - 1;
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dot, dot);
            if (i > 0) dlp.leftMargin = gap;
            if (isCustom) {
                TextView custom = new TextView(this);
                custom.setClickable(true);
                dots[i] = custom;
                custom.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        exitRainbowForColorPick();
                        int init = current ? prefs.lyricCurrentColor() : prefs.lyricNextColor();
                        new ColorPickerDialog(MainActivity.this, th, init, new ColorPickerDialog.Listener() {
                            @Override
                            public void onColor(int argb) {
                                int c = U.safeColor(argb);
                                if (current) prefs.setLyricCurrentColor(c);
                                else prefs.setLyricNextColor(c);
                                colors[n - 1] = c;
                                refreshLyricColorCards();
                            }
                        }).show(root);
                    }
                });
                line.addView(custom, dlp);
            } else {
                View dv = new View(this);
                dv.setClickable(true);
                dots[i] = dv;
                dv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        exitRainbowForColorPick();
                        if (current) prefs.setLyricCurrentColor(color);
                        else prefs.setLyricNextColor(color);
                        refreshLyricColorCards();
                    }
                });
                line.addView(dv, dlp);
            }
        }
        refresh[0].run();
    }

    /** 歌词字号滑条：8dp ~ 108dp，默认 19dp 即当前标准字号。 */
    private void addSourceTimeoutSlider(LinearLayout parent) {
        final int cur = prefs.sourceTimeoutSec();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(12), d(16), d(10));
        card.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(8);
        parent.addView(card, clp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv("超时匹配", 14.5f, th.text, true));
        TextView sum = tv("音源匹配超时时间，1s ~ 10s，默认 3s；超过时限仍未匹配到直接跳过当前歌曲", 11.2f, th.sub, false);
        sum.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(2);
        col.addView(sum, slp);
        top.addView(col, llp(0, W, 1));
        final TextView val = tv(cur + "s", 15f, th.accent, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(W, W);
        vlp.leftMargin = d(10);
        top.addView(val, vlp);
        card.addView(top, new LinearLayout.LayoutParams(M, W));

        SeekBar sb = new SeekBar(this);
        sb.setMax(9); // 1 + progress = 1..10s
        sb.setProgress(cur - 1);
        if (Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(ColorStateList.valueOf(th.accent));
            sb.setThumbTintList(ColorStateList.valueOf(th.accent));
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(U.alpha(th.text, 40)));
        }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = Math.max(1, Math.min(10, 1 + progress));
                val.setText(v + "s");
                if (fromUser) prefs.setSourceTimeoutSec(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(M, W);
        blp.topMargin = d(2);
        card.addView(sb, blp);
    }

    private void addOnlineCacheSlider(LinearLayout parent) {
        final int cur = prefs.onlineCacheGb();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(12), d(16), d(10));
        card.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(8);
        parent.addView(card, clp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv("缓存空间", 14.5f, th.text, true));
        TextView sum = tv("在线播放缓存上限，1GB ~ 100GB，默认 5GB；歌曲、封面、歌词统一计入", 11.2f, th.sub, false);
        sum.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(2);
        col.addView(sum, slp);
        top.addView(col, llp(0, W, 1));
        final TextView val = tv(cur + "GB", 15f, th.accent, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(W, W);
        vlp.leftMargin = d(10);
        top.addView(val, vlp);
        card.addView(top, new LinearLayout.LayoutParams(M, W));

        SeekBar sb = new SeekBar(this);
        sb.setMax(99); // 1 + progress = 1..100GB
        sb.setProgress(Math.max(0, Math.min(99, cur - 1)));
        if (Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(ColorStateList.valueOf(th.accent));
            sb.setThumbTintList(ColorStateList.valueOf(th.accent));
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(U.alpha(th.text, 40)));
        }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = Math.max(1, Math.min(100, 1 + progress));
                val.setText(v + "GB");
                if (fromUser) prefs.setOnlineCacheGb(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                // 调小缓存上限后立即清理超出部分
                OnlineCache.trimAsync(MainActivity.this);
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(M, W);
        blp.topMargin = d(2);
        card.addView(sb, blp);

        TextView tip = tv("缓存满后会自动删除不常听的歌曲，省流量请下载到本地。在线播放过的歌曲、封面、歌词都会缓存，加快下次播放速度。", 11.2f, th.sub, false);
        tip.setLineSpacing(0f, 1.25f);
        tip.setPadding(d(6), d(4), d(6), d(2));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
        tlp.topMargin = d(2);
        parent.addView(tip, tlp);
    }

    private void addLyricFontSlider(LinearLayout parent) {
        final int cur = Math.max(8, Math.min(108, prefs.lyricFontSize()));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(12), d(16), d(8));
        card.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(8);
        parent.addView(card, clp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = tv("歌词字号", 14.5f, th.text, true);
        col.addView(title);
        TextView sum = tv("拖动滑条调节，8dp ~ 108dp（横屏自动 +5dp）；默认 19dp 即当前标准字号", 11.2f, th.sub, false);
        sum.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(2);
        col.addView(sum, slp);
        top.addView(col, llp(0, W, 1));
        final TextView val = tv(cur + "dp", 15f, th.accent, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(W, W);
        vlp.leftMargin = d(10);
        top.addView(val, vlp);
        card.addView(top, new LinearLayout.LayoutParams(M, W));

        SeekBar sb = new SeekBar(this);
        sb.setMax(100); // 8 + progress = 8..108
        sb.setProgress(cur - 8);
        if (Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(ColorStateList.valueOf(th.accent));
            sb.setThumbTintList(ColorStateList.valueOf(th.accent));
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(U.alpha(th.text, 40)));
        }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = Math.max(8, Math.min(108, 8 + progress));
                val.setText(v + "dp");
                if (fromUser) prefs.setLyricFontSize(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        // 第三十六轮：滑条铺满整张卡片宽度，与缓存空间 / 超时匹配等滑条保持一致，避免只能拖动左半段
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(M, W);
        blp.topMargin = d(2);
        card.addView(sb, blp);
    }

    private interface IntSetter {
        void set(int v);
    }

    /** 通用整数滑条卡：歌词行数 / 歌词行高共用，样式与歌词字号滑条保持一致。 */
    private void addIntSliderCard(LinearLayout parent, String title, String sumText, int cur, final int min, final int max,
                                  final String unit, final IntSetter setter) {
        final int curClamped = Math.max(min, Math.min(max, cur));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(12), d(16), d(8));
        card.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(8);
        parent.addView(card, clp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 14.5f, th.text, true));
        TextView sum = tv(sumText, 11.2f, th.sub, false);
        sum.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(2);
        col.addView(sum, slp);
        top.addView(col, llp(0, W, 1));
        final TextView val = tv(curClamped + unit, 15f, th.accent, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(W, W);
        vlp.leftMargin = d(10);
        top.addView(val, vlp);
        card.addView(top, new LinearLayout.LayoutParams(M, W));

        SeekBar sb = new SeekBar(this);
        sb.setMax(Math.max(0, max - min));
        sb.setProgress(Math.max(0, Math.min(max - min, curClamped - min)));
        if (Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(ColorStateList.valueOf(th.accent));
            sb.setThumbTintList(ColorStateList.valueOf(th.accent));
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(U.alpha(th.text, 40)));
        }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = Math.max(min, Math.min(max, min + progress));
                val.setText(v + unit);
                if (fromUser && setter != null) setter.set(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        // 第三十六轮：滑条铺满整张卡片宽度，与缓存空间 / 超时匹配等滑条保持一致，避免只能拖动左半段
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(M, W);
        blp.topMargin = d(2);
        card.addView(sb, blp);
    }

    /** 主题玻璃效果滑条：type 0=透明 1=磨砂 2=液态玻璃；0~100%，拖动时实时更新顶栏/播放条/菜单栏玻璃。 */
    private void addGlassSlider(LinearLayout parent, String title, String summary, final int type) {
        final int cur;
        if (type == 0) cur = prefs.glassTransparency();
        else if (type == 1) cur = prefs.glassFrost();
        else cur = prefs.glassLiquid();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(12), d(16), d(10));
        card.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(8);
        parent.addView(card, clp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 14.5f, th.text, true));
        TextView sum = tv(summary, 11.2f, th.sub, false);
        sum.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(2);
        col.addView(sum, slp);
        top.addView(col, llp(0, W, 1));
        final TextView val = tv(cur + "%", 15f, th.accent, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(W, W);
        vlp.leftMargin = d(10);
        top.addView(val, vlp);
        card.addView(top, new LinearLayout.LayoutParams(M, W));

        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(cur);
        if (Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(ColorStateList.valueOf(th.accent));
            sb.setThumbTintList(ColorStateList.valueOf(th.accent));
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(U.alpha(th.text, 40)));
        }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = Math.max(0, Math.min(100, progress));
                val.setText(v + "%");
                if (!fromUser) return;
                if (type == 0) prefs.setGlassTransparency(v);
                else if (type == 1) prefs.setGlassFrost(v);
                else prefs.setGlassLiquid(v);
                applyGlassStyle();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(M, W);
        blp.topMargin = d(2);
        card.addView(sb, blp);
    }

    private void setThemeColor(int argb) {
        prefs.setThemeColor(U.safeColor(argb));
        rebuildUi();
    }

    private int safeIdx(int v, int size) {
        if (v < 0) return 0;
        if (v >= size) return size - 1;
        return v;
    }

    private void addSection(LinearLayout parent, String label) {
        TextView t = tv(label, 12f, th.sub, true);
        t.setPadding(d(6), 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        lp.topMargin = d(14);
        lp.bottomMargin = d(2);
        parent.addView(t, lp);
    }

    private LinearLayout settingsCard(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(d(16), d(12), d(14), d(12));
        row.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
        row.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        lp.topMargin = d(8);
        parent.addView(row, lp);
        return row;
    }

    private LinearLayout settingsTextCol(LinearLayout row, String title, String summary) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = tv(title, 14.5f, th.text, true);
        col.addView(t);
        if (summary != null && !summary.isEmpty()) {
            TextView s = tv(summary, 11.3f, th.sub, false);
            s.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
            slp.topMargin = d(3);
            col.addView(s, slp);
        }
        row.addView(col, llp(0, W, 1));
        return col;
    }

    private Switch addSwitchRow(LinearLayout parent, String title, String summary, boolean checked, final PrefSetter setter) {
        LinearLayout row = settingsCard(parent);
        settingsTextCol(row, title, summary);
        final Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setClickable(false);
        // setThumbTintList / setTrackTintList 是 API 23+ 方法，低版本用系统默认样式，避免 4.4 崩溃
        if (Build.VERSION.SDK_INT >= 23) {
            int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
            sw.setThumbTintList(new ColorStateList(states, new int[]{th.accent, 0xFFB7BFCE}));
            sw.setTrackTintList(new ColorStateList(states, new int[]{U.alpha(th.accent, 140), 0x66768093}));
        }
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                setter.set(isChecked);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(W, W);
        slp.leftMargin = d(10);
        row.addView(sw, slp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.setChecked(!sw.isChecked());
            }
        });
        return sw;
    }

    private void refreshLyricColorCards() {
        for (Runnable r : lyricColorRefreshers) {
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 点击歌词任意颜色：自动关闭彩虹字体开关并刷新整张色卡为正常配色。 */
    private void exitRainbowForColorPick() {
        if (prefs.lyricRainbow()) {
            prefs.setLyricRainbow(false);
            if (rainbowSwitch != null) rainbowSwitch.setChecked(false);
        }
    }

    private interface CheckSetter {
        void set(boolean b);
    }

    /** 多选音源行：圆形勾选框 + 标题说明，点击切换勾选状态。 */
    private void addCheckRow(LinearLayout parent, String title, String summary, boolean checked, final CheckSetter setter) {
        LinearLayout row = settingsCard(parent);
        settingsTextCol(row, title, summary);
        final boolean[] state = {checked};
        final FrameLayout box = new FrameLayout(this);
        final int sz = d(26);
        final IconView check = new IconView(this, Icons.CHECK, 0xFFFFFFFF);
        int ip = d(4);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        ilp.setMargins(ip, ip, ip, ip);
        box.addView(check, ilp);
        applyCheckBoxStyle(box, check, state[0]);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(sz, sz);
        blp.leftMargin = d(10);
        row.addView(box, blp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                state[0] = !state[0];
                applyCheckBoxStyle(box, check, state[0]);
                setter.set(state[0]);
            }
        });
    }

    private void applyCheckBoxStyle(FrameLayout box, IconView check, boolean checked) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(checked ? th.accent : U.alpha(th.text, 12));
        gd.setStroke(d(1.5f), checked ? th.accent : U.alpha(th.text, 60));
        box.setBackground(gd);
        check.setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
    }

    /** 每次打开软件自动刷新音源列表并实测所有音源延迟；失效的默认隐藏。 */
    private void startLxAutoRefresh() {
        if (lxRefreshing) return;
        lxRefreshing = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    LxSourceStore.refreshAndProbe(prefs);
                } catch (Throwable ignored) {
                } finally {
                    lxRefreshing = false;
                    lxRefreshedAt = System.currentTimeMillis();
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        refreshSettingsIfVisible();
                        if ("chart".equals(page) || "playlist".equals(page)) {
                            // 音源列表刷新后无需重置页面，仅确保设置页数据最新
                        }
                    }
                });
            }
        }, "lx-source-refresh").start();
    }

    /** 旧版内置音源行（已停用，保留空实现以兼容旧调用）。 */
    private void addLxSourceRow(LinearLayout parent, final LxSourceStore.Source src) {
        LinearLayout row = settingsCard(parent);
        final boolean[] selected = {LxSourceStore.isSelected(prefs, src.key)};
        String latencyText = src.latency >= 0 ? ("延迟 " + src.latency + " ms") : "延迟检测中…";
        String sub = "维护：" + (src.maintainer.isEmpty() ? "未知" : src.maintainer) + " · " + latencyText;
        if (src.failed) return;
        settingsTextCol(row, src.name, sub);
        final FrameLayout box = new FrameLayout(this);
        final int sz = d(26);
        final IconView check = new IconView(this, Icons.CHECK, 0xFFFFFFFF);
        int ip = d(4);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        ilp.setMargins(ip, ip, ip, ip);
        box.addView(check, ilp);
        applyCheckBoxStyle(box, check, selected[0]);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(sz, sz);
        blp.leftMargin = d(10);
        row.addView(box, blp);
        applyLxRowBg(row, selected[0]);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selected[0]) {
                    int count = LxSourceStore.selected(prefs).size();
                    if (count <= 1) {
                        U.toast(MainActivity.this, "至少保留一个音源");
                        return;
                    }
                }
                selected[0] = !selected[0];
                LxSourceStore.setSelected(prefs, src.key, selected[0]);
                applyCheckBoxStyle(box, check, selected[0]);
                applyLxRowBg(row, selected[0]);
            }
        });
    }

    private void applyLxRowBg(LinearLayout row, boolean selected) {
        int bg = selected ? U.alpha(th.accent, th.dark ? 34 : 20) : U.alpha(th.card, th.dark ? 230 : 255);
        int stroke = selected ? U.alpha(th.accent, 170) : th.cardStroke;
        row.setBackground(U.roundBg(bg, d(14), stroke, selected ? 2 : 1));
    }

    private void addCustomSourceRow(LinearLayout parent, final SourceApi.Custom c, final int idx) {
        LinearLayout row = settingsCard(parent);
        settingsTextCol(row, c.name == null || c.name.trim().isEmpty() ? "自定义音源" : c.name, c.url);
        final boolean[] state = {SourceApi.isEnabled(prefs, "custom:" + c.url)};
        final FrameLayout box = new FrameLayout(this);
        final int sz = d(26);
        final IconView check = new IconView(this, Icons.CHECK, 0xFFFFFFFF);
        int ip = d(4);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        ilp.setMargins(ip, ip, ip, ip);
        box.addView(check, ilp);
        applyCheckBoxStyle(box, check, state[0]);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(sz, sz);
        blp.leftMargin = d(10);
        row.addView(box, blp);
        TextView del = tv("删除", 12f, th.accent, true);
        del.setPadding(d(10), d(6), d(4), d(6));
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SourceApi.removeCustom(prefs, idx);
                refreshSettingsIfVisible();
            }
        });
        row.addView(del);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                state[0] = !state[0];
                SourceApi.setEnabled(prefs, "custom:" + c.url, state[0]);
                applyCheckBoxStyle(box, check, state[0]);
            }
        });
    }

    private void showCustomSourceDialog() {
        if (isFinishing()) return;
        final EditText nameIn = new EditText(this);
        nameIn.setSingleLine(true);
        nameIn.setHint("音源名称（留空自动获取）");
        final EditText urlIn = new EditText(this);
        urlIn.setSingleLine(true);
        urlIn.setHint("JS 音源脚本 .js 链接，或 URL 模板");
        EditText[] inputs = new EditText[]{nameIn, urlIn};
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        for (int i = 0; i < inputs.length; i++) {
            EditText et = inputs[i];
            et.setInputType(InputType.TYPE_CLASS_TEXT);
            if (i == 1) et.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
            et.setTextColor(th.text);
            et.setHintTextColor(th.sub);
            et.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 13f));
            et.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
            et.setPadding(d(14), d(10), d(14), d(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
            if (i > 0) lp.topMargin = d(8);
            wrap.addView(et, lp);
        }
        final AppDialog[] dlgRef = new AppDialog[1];
        final LanLinkServer[] srv = new LanLinkServer[1];
        View qrBlock = buildLanQrPanel("source", new LanLinkServer.Callback() {
            @Override
            public void onLink(final String link) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        urlIn.setText(link);
                        if (dlgRef[0] != null) dlgRef[0].dismiss();
                        submitCustomSource("", link);
                    }
                });
            }
        }, srv);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(M, W);
        qlp.topMargin = d(10);
        wrap.addView(qrBlock, qlp);
        AppDialog dlg = AppDialog.create(this, th)
                .title("添加自定义音源")
                .wide()
                .message("支持 JS 音源脚本链接（.js）或音源接口 URL 模板；名称留空时自动从脚本 / 网页获取")
                .view(wrap)
                .onDismiss(new Runnable() {
                    @Override
                    public void run() {
                        if (srv[0] != null) srv[0].stop();
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .button("添加", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        submitCustomSource(nameIn.getText().toString().trim(), urlIn.getText().toString().trim());
                    }
                });
        dlgRef[0] = dlg;
        dlg.show(root);
    }

    /** 校验并添加自定义音源（弹窗按钮与手机扫码回填共用）。 */
    private void submitCustomSource(final String name, final String url) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            U.toast(MainActivity.this, "URL 模板需以 http:// 或 https:// 开头");
            return;
        }
        if (name == null || name.isEmpty()) {
            U.toast(MainActivity.this, "正在自动获取音源名称…");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String autoName = SourceApi.suggestName(url);
                    SourceApi.addCustom(prefs, autoName, url);
                    SourceApi.setEnabled(prefs, "custom:" + url, true);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            U.toast(MainActivity.this, "已添加自定义音源：" + autoName);
                            refreshSettingsIfVisible();
                        }
                    });
                }
            }, "custom-source-name").start();
        } else {
            SourceApi.addCustom(prefs, name, url);
            SourceApi.setEnabled(prefs, "custom:" + url, true);
            U.toast(MainActivity.this, "已添加自定义音源");
            refreshSettingsIfVisible();
        }
    }

    private TextView addValueRow(LinearLayout parent, String title, String summary, String value, final Runnable onClick) {
        LinearLayout row = settingsCard(parent);
        settingsTextCol(row, title, summary);
        TextView val = tv(value, 12.5f, th.accent, false);
        val.setMaxWidth((int) (sw() * 0.32f));
        val.setSingleLine(true);
        val.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(val);
        TextView arrow = tv("›", 17f, th.sub, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(W, W);
        alp.leftMargin = d(6);
        row.addView(arrow, alp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClick != null) onClick.run();
            }
        });
        return val;
    }

    private void choose(String title, String[] options, int selected, final OnPick cb) {
        if (isFinishing()) return;
        AppDialog.create(this, th)
                .title(title)
                .items(options, selected, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        cb.pick(which);
                        refreshSettingsIfVisible();
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .show(root);
    }

    private void showScanFoldersDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("例如：music,download（留空=全部）");
        input.setText(prefs.scanFolders());
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("扫描目录关键词")
                .message("仅扫描路径中包含这些关键词的文件夹，多个关键词用逗号分隔。")
                .view(wrap)
                .button("恢复全部", AppDialog.NEUTRAL, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        prefs.setScanFolders("");
                        scanAsync();
                        refreshSettingsIfVisible();
                    }
                })
                .button("取消", AppDialog.NEGATIVE, null)
                .button("保存并扫描", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        prefs.setScanFolders(input.getText().toString().trim());
                        scanAsync();
                        refreshSettingsIfVisible();
                    }
                })
                .show(root);
    }

    private void showDownloadDirDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("例如：Music/FastMusic");
        input.setText(prefs.downloadDir());
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("手动修改下载目录")
                .message("可填写相对存储根目录的路径（如 Download/极速音乐），或完整路径（如 /storage/emulated/0/Download/极速音乐）。当前完整目录：" + Downloader.displayDir(this, prefs))
                .view(wrap)
                .button("恢复默认", AppDialog.NEUTRAL, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        prefs.setDownloadDir("Download/极速音乐");
                        refreshSettingsIfVisible();
                    }
                })
                .button("取消", AppDialog.NEGATIVE, null)
                .button("保存", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        prefs.setDownloadDir(input.getText().toString());
                        refreshSettingsIfVisible();
                        U.toast(MainActivity.this, "下载目录已改为：" + Downloader.displayDir(MainActivity.this, prefs));
                    }
                })
                .show(root);
    }

    // ==================== 页面内容：在线榜单 / 下载 / 占位 / 权限 / 关于 ====================

/** 在线榜单：平台切换 + 方格榜单网格（每个格子是一个榜单）。 */
    private View buildChartPage() {
        if (chartOpenBoard != null) {
            final LxApi.Board open = chartOpenBoard;
            View content = buildChartDetail(open);
            ChartRefreshView rv = new ChartRefreshView(this);
            rv.setContent(content, new ChartRefreshOnRefresh() {
                @Override
                public void onRefresh() {
                    final String k = boardKey(open);
                    chartCache.remove(k);
                    chartLoadingKey = null;
                    // 保留 chartRefresh 引用，loadBoardAsync 完成后才能 finishRefresh，避免刷新卡死
                    loadBoardAsync(open);
                }
            });
            rv.setPageMode(false);
            chartRefresh = rv;
            return rv;
        }
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(4), padH, d(24));

        chartListContainer = new LinearLayout(this);
        chartListContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(2);
        v.addView(chartListContainer, clp);
        chartCoverViews.clear();
        chartCountViews.clear();

        List<LxApi.Board> boards = new ArrayList<>();
        for (LxApi.Plat p : LxApi.PLATS) {
            if ("all".equals(chartPlat) || p.key.equals(chartPlat)) boards.addAll(LxApi.boards(p.key));
        }
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int avail = sw() - sideW - 2 * padH;
        int cols = landscape ? 5 : 3;
        int gap = d(12);
        int tile = Math.max(d(96), (avail - gap * (cols - 1)) / cols);
        for (int start = 0; start < boards.size(); start += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = gap;
            for (int c = 0; c < cols; c++) {
                int idx = start + c;
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(tile, tile);
                if (c > 0) tlp.leftMargin = gap;
                if (idx < boards.size()) {
                    row.addView(buildChartTile(boards.get(idx)), tlp);
                } else {
                    row.addView(new View(this), tlp);
                }
            }
            chartListContainer.addView(row, rlp);
        }
        final ChartRefreshView rv = new ChartRefreshView(this);
        rv.setContent(v, new ChartRefreshOnRefresh() {
            @Override
            public void onRefresh() {
                chartCoverCache.clear();
                chartCoverLoading.clear();
                chartCountCache.clear();
                chartCountLoading.clear();
                chartCache.clear();
                chartLoadingKey = null;
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if ("chart".equals(page) && chartOpenBoard == null) showCustomPage(buildChartPage());
                        U.toast(MainActivity.this, "榜单已刷新");
                    }
                }, 350);
            }
        });
        rv.setPageMode(true);
        chartRefresh = rv;
        return rv;
    }

    /** 刷新榜单页右上角的一排 8 个平台圆形图标（与歌单页风格一致，直接切换，不再弹窗）。 */
    private void updateChartTools() {
        if (chartToolsSlot == null) return;
        chartToolsSlot.removeAllViews();
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int barW = rightCol != null && rightCol.getWidth() > 0 ? rightCol.getWidth() : sw() - sideW;
        int gap = d(4);
        int n = LxApi.PLATS.length;
        int avail = (int) (barW * 0.46f) - d(8);
        // 第三十二轮：竖屏顶栏按钮多时可横向滚动，所有圆形按钮统一保持完整尺寸，不再压缩
        int sz = !landscape ? topBtnSize() : Math.min(topBtnSize(), Math.max(d(26), (avail - gap * n) / n));
        for (LxApi.Plat p : LxApi.PLATS) {
            final String key = p.key;
            boolean sel = key.equals(chartPlat);
            FrameLayout box = new FrameLayout(this);
            GradientDrawable bg = U.gradientRoundBg(new int[]{p.c1, p.c2}, sz / 2f);
            bg.setShape(GradientDrawable.OVAL);
            if (sel) bg.setStroke(d(2), th.text);
            box.setBackground(bg);
            TextView t = tv(p.shortName, 10.5f, 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER);
            t.setIncludeFontPadding(false);
            t.setSingleLine(true);
            box.addView(t, new FrameLayout.LayoutParams(M, M));
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (key.equals(chartPlat)) return;
                    chartPlat = key;
                    chartOpenBoard = null;
                    topTitle.setText(pageTitle("chart"));
                    updateChartTools();
                    if ("chart".equals(page)) showCustomPage(buildChartPage());
                }
            });
            box.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    chartCache.clear();
                    chartCoverCache.clear();
                    chartLoadingKey = null;
                    if ("chart".equals(page)) showCustomPage(buildChartPage());
                    U.toast(MainActivity.this, "已刷新榜单缓存");
                    return true;
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            if (chartToolsSlot.getChildCount() > 0) lp.leftMargin = gap;
            chartToolsSlot.addView(box, lp);
        }
    }

    private void addChartTab(LinearLayout parent, final String key, String label) {
        boolean sel = key.equals(chartPlat);
        TextView tab = tv(label, 12.5f, sel ? 0xFFFFFFFF : th.text, sel);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(d(14), d(7), d(14), d(7));
        tab.setBackground(sel
                ? U.gradientRoundBg(new int[]{th.accent, th.accent2}, d(16))
                : U.roundBg(th.chipBg, d(16), th.chipStroke, 1));
        tab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chartPlat = key;
                showCustomPage(buildChartPage());
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(W, W);
        lp.rightMargin = d(8);
        parent.addView(tab, lp);
    }

    /** 方形榜单格子：自动加载榜单封面，加载中/失败用平台渐变兜底；白色文字 + 底部暗角保证可读。 */
    private View buildChartTile(final LxApi.Board board) {
        final LxApi.Plat plat = LxApi.plat(board.platform);
        final String key = boardKey(board);
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{plat == null ? th.accent : plat.c1, plat == null ? th.accent2 : plat.c2});
        bg.setCornerRadius(d(18));
        tile.setBackground(bg);
        tile.setClickable(true);

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setVisibility(View.INVISIBLE);
        cover.setTag(key);
        U.roundClip(cover, d(18));
        tile.addView(cover, new FrameLayout.LayoutParams(M, M));
        chartCoverViews.put(key, cover);

        View scrim = new View(this);
        GradientDrawable scrimBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x22000000, 0x44000000, 0xB0000000});
        scrimBg.setCornerRadius(d(18));
        scrim.setBackground(scrimBg);
        tile.addView(scrim, new FrameLayout.LayoutParams(M, M));

        String cachedCover = chartCoverCache.get(key);
        if (cachedCover != null && !cachedCover.isEmpty()) {
            loadChartTileCover(cover, key, cachedCover);
        } else if (cachedCover == null) {
            fetchChartCover(board);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(d(12), d(10), d(10), d(10));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = tv(plat == null ? "榜" : plat.shortName, 10.5f, 0xFFFFFFFF, true);
        tag.setPadding(d(7), d(2), d(7), d(2));
        tag.setBackground(U.roundBg(0x33FFFFFF, d(9)));
        top.addView(tag);
        View sp = new View(this);
        top.addView(sp, llp(0, 1, 1));
        IconView ic = new IconView(this, Icons.CHART, 0xE6FFFFFF);
        top.addView(ic, new LinearLayout.LayoutParams(d(18), d(18)));
        col.addView(top, new LinearLayout.LayoutParams(M, W));

        col.addView(new View(this), llp(0, 1, 1));

        TextView name = tv(board.name == null ? "" : Wording.clean(board.name), 16.5f, 0xFFFFFFFF, true);
        name.setSingleLine(true);
        U.marquee(name);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(M, W);
        nlp.rightMargin = d(42);
        col.addView(name, nlp);
        // 第二十八轮：榜单方格左下角不再显示任何平台名称（8 家代号均不显示）

        // 右下角歌曲数量（加载完成后写入；缓存后重建页面直接显示）
        final TextView countTv = tv("", 10.5f, 0xFFFFFFFF, true);
        countTv.setGravity(Gravity.CENTER);
        countTv.setPadding(d(7), d(2), d(7), d(2));
        countTv.setBackground(U.roundBg(0x73000000, d(10)));
        countTv.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams cntlp = new FrameLayout.LayoutParams(W, W);
        cntlp.gravity = Gravity.BOTTOM | Gravity.END;
        cntlp.rightMargin = d(10);
        cntlp.bottomMargin = d(10);
        tile.addView(countTv, cntlp);
        chartCountViews.put(key, countTv);
        Integer cntCached = chartCountCache.get(key);
        if (cntCached != null && cntCached > 0) {
            countTv.setText(cntCached + "首");
            countTv.setVisibility(View.VISIBLE);
        } else if (cntCached == null) {
            fetchChartCount(board);
        }

        tile.addView(col, new FrameLayout.LayoutParams(M, M));
        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chartOpenBoard = board;
                final String bname = board.name == null ? "" : Wording.clean(board.name);
        topTitle.setText("榜单 · " + (plat == null ? "" : plat.shortName) + " · " + bname);
                showCustomPage(buildChartPage());
            }
        });
        return tile;
    }

    private void loadChartTileCover(final ImageView cover, final String key, final String url) {
        final long imgId = Song.onlineId(Math.abs(("chartcover:" + key).hashCode()) * 1000003L + 77);
        Bitmap bm = CoverLoader.peek(imgId);
        if (bm != null) {
            cover.setImageBitmap(bm);
            cover.setVisibility(View.VISIBLE);
            return;
        }
        Song fake = new Song();
        fake.online = true;
        fake.id = imgId;
        fake.coverUrl = url;
        fake.title = key;
        CoverLoader.loadAsync(MainActivity.this, fake, new CoverLoader.Callback() {
            @Override
            public void onCover(Song song, Bitmap b) {
                if (b == null) return;
                ImageView cur = chartCoverViews.get(key);
                if (cur != null && key.equals(cur.getTag())) {
                    cur.setImageBitmap(b);
                    cur.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void fetchChartCover(final LxApi.Board board) {
        final String key = boardKey(board);
        if (chartCoverLoading.contains(key)) return;
        chartCoverLoading.add(key);
        chartCoverPool.execute(new Runnable() {
            @Override
            public void run() {
                final String url = LxApi.boardCover(board);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        chartCoverLoading.remove(key);
                        chartCoverCache.put(key, url == null ? "" : url);
                        if (url != null && !url.isEmpty()) {
                            ImageView iv = chartCoverViews.get(key);
                            if (iv != null && key.equals(iv.getTag())) loadChartTileCover(iv, key, url);
                        }
                    }
                });
            }
        });
    }

    private void fetchChartCount(final LxApi.Board board) {
        final String key = boardKey(board);
        if (chartCountLoading.contains(key) || chartCountCache.containsKey(key)) return;
        chartCountLoading.add(key);
        chartCountPool.execute(new Runnable() {
            @Override
            public void run() {
                final int n = LxApi.boardCount(board);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        chartCountLoading.remove(key);
                        if (n > 0) {
                            chartCountCache.put(key, n);
                            TextView tv = chartCountViews.get(key);
                            if (tv != null) {
                                tv.setText(n + "首");
                                tv.setVisibility(View.VISIBLE);
                            }
                        }
                    }
                });
            }
        });
    }

    private static String boardKey(LxApi.Board b) {
        return b.platform + ":" + b.id;
    }

    /** 单个榜单详情。 */
    private View buildChartDetail(final LxApi.Board board) {
        final String key = boardKey(board);
        final LxApi.Plat plat = LxApi.plat(board.platform);
        final String source = (plat == null ? "" : plat.shortName) + " · " + Wording.clean(board.name);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));

        // 榜单二级页：与歌单二级页统一，全部播放（缩短靠左）+ 导入到我的歌单（靠右）
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        TextView playAll = tv("▶ 全部播放", 13.5f, 0xFFFFFFFF, true);
        playAll.setGravity(Gravity.CENTER);
        playAll.setPadding(d(16), 0, d(16), 0);
        GradientDrawable pb = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.accent, th.accent2});
        pb.setCornerRadius(d(14));
        playAll.setBackground(pb);
        playAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                List<Song> cur = chartCache.get(key);
                if (cur != null && !cur.isEmpty()) {
                    startPlayWithName(cur, 0, source);
                } else {
                    loadBoardAsync(board);
                    U.toast(MainActivity.this, "榜单还在加载中，请稍候再试");
                }
            }
        });
        actions.addView(playAll, new LinearLayout.LayoutParams(W, d(44)));

        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView imp = tv("＋ 导入到我的歌单", 13f, th.accent, true);
        imp.setGravity(Gravity.CENTER);
        imp.setPadding(d(16), 0, d(16), 0);
        imp.setBackground(U.roundBg(th.chipBg, d(14), th.chipStroke, 1));
        imp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                List<Song> cur = chartCache.get(key);
                if (cur != null && !cur.isEmpty()) {
                    importSongsToNewPlaylist(cur, source, true);
                } else {
                    loadBoardAsync(board);
                    U.toast(MainActivity.this, "榜单还在加载中，请稍候再试");
                }
            }
        });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(W, d(44));
        ilp.leftMargin = d(10);
        actions.addView(imp, ilp);
        v.addView(actions, new LinearLayout.LayoutParams(M, W));

        chartListContainer = new LinearLayout(this);
        chartListContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        // 上方 12dp（父 padding）与下方 12dp（4dp + 歌曲行自身 topMargin 8dp）保持一致
        clp.topMargin = d(4);
        v.addView(chartListContainer, clp);
        renderBoardDetail(board);
        if (!chartCache.containsKey(key) && !key.equals(chartLoadingKey)) loadBoardAsync(board);
        return v;
    }

    private void loadBoardAsync(final LxApi.Board board) {
        final String key = boardKey(board);
        if (key.equals(chartLoadingKey)) return;
        chartLoadingKey = key;
        if (chartListContainer != null) renderBoardDetail(board);
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                final List<Song> res = LxApi.board(board);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(chartLoadingKey)) chartLoadingKey = null;
                        if (!res.isEmpty()) chartCache.put(key, res);
                        if (chartRefresh != null) chartRefresh.finishRefresh();
                        if ("chart".equals(page) && chartOpenBoard != null && key.equals(boardKey(chartOpenBoard))) {
                            if (chartListContainer != null) renderBoardDetail(board);
                            if (res.isEmpty()) {
                                LxApi.Plat p = LxApi.plat(board.platform);
                                U.toast(MainActivity.this, "「" + (p == null ? "" : p.label) + " · " + board.name + "」加载失败，请稍后重试");
                            }
                        }
                    }
                });
            }
        });
    }

    private void renderBoardDetail(final LxApi.Board board) {
        if (chartListContainer == null || board == null) return;
        final String key = boardKey(board);
        final LxApi.Plat plat = LxApi.plat(board.platform);
        final String source = (plat == null ? "" : plat.shortName) + " · " + Wording.clean(board.name);
        detailRowUpdaters.clear();
        chartListContainer.removeAllViews();
        final List<Song> list = chartCache.get(key);
        boolean loading = key.equals(chartLoadingKey);
        if (list == null || list.isEmpty()) {
            TextView tip = tv(loading ? "正在加载「" + source + "」…" : "榜单暂时为空，点此重试", 13f, th.sub, false);
            tip.setGravity(Gravity.CENTER);
            tip.setPadding(0, d(40), 0, d(40));
            if (!loading) {
                tip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        loadBoardAsync(board);
                    }
                });
            }
            chartListContainer.addView(tip, new LinearLayout.LayoutParams(M, W));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            final Song s = list.get(i);
            chartListContainer.addView(buildUnifiedSongRow(i, s, list, source));
        }
        MatchScheduler.matchWindow(this, list, anchorIndexIn(list), prefs, new Runnable() {
            @Override
            public void run() {
                refreshMatchUi();
            }
        });
    }

    /** 在线榜单/歌单歌曲行统一使用主界面样式。 */
    private static final class DetailRowTag {
        LinearLayout row;
        ImageView cover;
        TextView title, badge, br, sub, dur;
        IconView heart;
        FrameLayout matchBox, matchCircle;
        android.widget.ProgressBar matchSpinner;
        IconView matchIcon;
        Song song;
        int lastMatchSig = -1;
    }

    /** 二级列表统一歌曲行：与主界面一致的封面 + 标题/标签/歌手专辑 + 匹配状态 + 收藏 + 时长。 */
    private LinearLayout buildUnifiedSongRow(final int idx, final Song s, final List<Song> list, final String source) {
        int rowH = (int) U.clamp(sh() / 12.5f, d(64), d(84));
        int coverSize = (int) (rowH * 0.70f);
        final int padH = (int) U.clamp(sw() * 0.007f, d(8), d(14)) + d(4);
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(padH, 0, padH, 0);
        row.setClickable(true);
        final DetailRowTag tag = new DetailRowTag();
        tag.row = row;
        tag.song = s;
        tag.cover = new ImageView(this);
        tag.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tag.cover.setBackground(U.roundBg(U.mix(th.card, th.accent, 0.18f), d(8)));
        U.roundClip(tag.cover, d(8));
        row.addView(tag.cover, new LinearLayout.LayoutParams(coverSize, coverSize));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, W, 1);
        clp.leftMargin = d(12);
        row.addView(col, clp);
        tag.title = tv(s.titleText(), 15f, th.text, false);
        tag.title.setSingleLine(true);
        U.marquee(tag.title);
        col.addView(tag.title);
        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(4);
        tag.badge = tv(s.online ? "在线" : s.format(), 9.5f, th.accent, true);
        tag.badge.setPadding(d(5), d(1), d(5), d(1));
        tag.badge.setBackground(U.roundBg(th.chipBg, d(4), th.chipStroke, 1));
        subRow.addView(tag.badge);
        String brText = s.online ? "" : s.bitrateText();
        tag.br = tv(brText, 9.5f, th.accent, true);
        tag.br.setSingleLine(true);
        tag.br.setPadding(d(5), d(1), d(5), d(1));
        tag.br.setBackground(U.roundBg(th.chipBg, d(4), th.chipStroke, 1));
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(W, W);
        brlp.leftMargin = d(5);
        tag.br.setVisibility(brText.isEmpty() ? View.GONE : View.VISIBLE);
        subRow.addView(tag.br, brlp);
        tag.sub = tv("", 11.5f, th.sub, false);
        tag.sub.setSingleLine(true);
        U.marquee(tag.sub);
        LinearLayout.LayoutParams sulp = new LinearLayout.LayoutParams(0, W, 1);
        sulp.leftMargin = d(6);
        subRow.addView(tag.sub, sulp);
        col.addView(subRow, slp);

        LinearLayout tail = new LinearLayout(this);
        tail.setOrientation(LinearLayout.HORIZONTAL);
        tail.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        tag.matchBox = new FrameLayout(this);
        LinearLayout.LayoutParams mblp = new LinearLayout.LayoutParams(d(30), d(30));
        mblp.rightMargin = d(2);
        tail.addView(tag.matchBox, mblp);
        tag.matchSpinner = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        tag.matchSpinner.setIndeterminate(true);
        try {
            tag.matchSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(th.accent));
        } catch (Throwable ignored) {
        }
        FrameLayout.LayoutParams splp = new FrameLayout.LayoutParams(d(20), d(20));
        splp.gravity = Gravity.CENTER;
        tag.matchBox.addView(tag.matchSpinner, splp);
        tag.matchCircle = new FrameLayout(this);
        FrameLayout.LayoutParams mclp = new FrameLayout.LayoutParams(d(20), d(20));
        mclp.gravity = Gravity.CENTER;
        tag.matchBox.addView(tag.matchCircle, mclp);
        tag.matchIcon = new IconView(this, Icons.CHECK, 0xFFFFFFFF);
        int mip = d(4);
        FrameLayout.LayoutParams milp = new FrameLayout.LayoutParams(M, M);
        milp.setMargins(mip, mip, mip, mip);
        tag.matchCircle.addView(tag.matchIcon, milp);
        tag.heart = new IconView(this, Icons.HEART, U.alpha(th.text, 140));
        // 第三十二轮：收藏心形缩小到与匹配成功绿勾（22dp 圆形）视觉同高
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(d(24), d(24));
        hrlp.rightMargin = d(1);
        tail.addView(tag.heart, hrlp);
        tag.heart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean added = FavStore.toggle(MainActivity.this, s);
                U.toast(MainActivity.this, added ? "已收藏" : "已取消收藏");
                bindDetailRow(tag);
            }
        });
        tag.dur = tv("", 14f, U.alpha(th.text, 130), false);
        tag.dur.setSingleLine(true);
        tag.dur.setIncludeFontPadding(false);
        tag.dur.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(W, W);
        dlp.leftMargin = d(3);
        tail.addView(tag.dur, dlp);
        row.addView(tail, new LinearLayout.LayoutParams(W, d(42)));

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleSongClick(list, idx, source);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View vv) {
                showSongActions(s);
                return true;
            }
        });
        row.setTag(tag);
        detailRowUpdaters.add(new Runnable() {
            @Override
            public void run() {
                // 匹配状态变化只做局部刷新，不重新加载封面
                bindDetailRowMatchOnly(tag);
            }
        });
        bindDetailRow(tag);
        row.setLayoutParams(new LinearLayout.LayoutParams(M, rowH));
        return row;
    }

    private String detailRowSubText(Song s, boolean failed, boolean matching) {
        String artistAlbum = s.artistText() + (s.albumText() == null || "未知专辑".equals(s.albumText()) ? "" : " · " + s.albumText());
        if (s.online) {
            artistAlbum += "  ·  " + (s.source == null ? "在线" : s.source);
            if (failed) artistAlbum += "  ·  匹配失败，点击重试";
            else if (matching) artistAlbum += "  ·  匹配中…";
        }
        return artistAlbum;
    }

    private int detailMatchSig(Song s, boolean isCur) {
        int st = s == null ? 0 : s.matchState;
        return (s != null && s.needsMatch() ? 1 : 0) | ((st & 3) << 1) | (isCur ? (1 << 4) : 0);
    }

    /** 仅更新匹配相关状态（图标、置灰、副标题），绝不触碰封面，避免匹配刷新时封面闪烁。 */
    private void bindDetailRowMatchOnly(final DetailRowTag h) {
        if (h == null || h.song == null) return;
        final Song s = h.song;
        boolean failed = s.needsMatch() && s.matchState == Song.MATCH_FAILED;
        boolean matching = s.needsMatch() && s.matchState == Song.MATCHING;
        boolean isCur = svc != null && svc.currentSong() != null && svc.currentSong().id == s.id;
        // 第三十二轮：状态没变的行直接跳过，避免一次匹配刷新遍历整表重设文字/背景导致流光卡顿
        int sig = detailMatchSig(s, isCur);
        if (h.lastMatchSig == sig) return;
        h.lastMatchSig = sig;
        h.row.setAlpha(failed ? 0.55f : 1f);
        h.title.setTextColor(failed ? U.alpha(th.text, 90) : (isCur ? th.accent : th.text));
        h.sub.setText(detailRowSubText(s, failed, matching));
        if (s.needsMatch()) bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
        else h.matchBox.setVisibility(View.GONE);
    }

    private void bindDetailRow(final DetailRowTag h) {
        if (h == null || h.song == null) return;
        final Song s = h.song;
        boolean failed = s.needsMatch() && s.matchState == Song.MATCH_FAILED;
        h.row.setAlpha(failed ? 0.55f : 1f);
        boolean isCur = svc != null && svc.currentSong() != null && svc.currentSong().id == s.id;
        h.lastMatchSig = detailMatchSig(s, isCur);
        h.title.setText(s.titleText());
        h.title.setTextColor(failed ? U.alpha(th.text, 90) : (isCur ? th.accent : th.text));
        h.sub.setText(detailRowSubText(s, failed, s.needsMatch() && s.matchState == Song.MATCHING));
        h.dur.setText(s.durationMs > 0 ? U.mmss(s.durationMs) : (s.online ? "在线" : "0:00"));
        boolean fav = FavStore.isFav(MainActivity.this, s);
        h.heart.setIcon(fav ? Icons.HEART_FILL : Icons.HEART);
        h.heart.setIconColor(fav ? U.HEART_RED : U.alpha(th.text, 140));
        if (s.needsMatch()) bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
        else h.matchBox.setVisibility(View.GONE);
        // 同一首歌不清空、不重复加载封面
        Bitmap bm = CoverLoader.peek(s.id);
        boolean sameCover = h.cover.getTag() != null && h.cover.getTag().equals(s.id);
        if (bm != null) {
            h.cover.setImageBitmap(bm);
            h.cover.setTag(s.id);
        } else if (!sameCover) {
            h.cover.setTag(s.id);
            h.cover.setImageDrawable(null);
            final ImageView cov = h.cover;
            CoverLoader.loadAsync(MainActivity.this, s, new CoverLoader.Callback() {
                @Override
                public void onCover(Song song, Bitmap b) {
                    if (b != null && Long.valueOf(song.id).equals(cov.getTag())) cov.setImageBitmap(b);
                }
            });
        }
    }

    private LinearLayout buildOnlineRow(int i, final Song s, final List<Song> list, final String source) {
        return buildUnifiedSongRow(i, s, list, source);
    }

    // ==================== 歌单 ====================

    private boolean playlistsLoaded = false;

    private void ensurePlaylistsLoaded() {
        if (!playlistsLoaded) {
            playlists = PlaylistStore.load(this);
            playlistsLoaded = true;
        }
    }

    private PlaylistStore.Playlist findPlaylist(long id) {
        for (PlaylistStore.Playlist p : playlists) if (p.id == id) return p;
        return null;
    }

    private void savePlaylists() {
        PlaylistStore.save(this, playlists);
    }

    private int topBarH() {
        return (int) U.clamp(sh() * 0.072f, d(48), d(66));
    }

    private int topBtnSize() {
        return (int) U.clamp(topBarH() * 0.84f, d(34), d(44));
    }

    /** 刷新顶部栏搜索按钮左侧的圆形按钮：新建 / 导入 + 8 个音乐平台。 */
    private void updatePlaylistTools() {
        if (playlistToolsSlot == null) return;
        playlistToolsSlot.removeAllViews();
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int barW = rightCol != null && rightCol.getWidth() > 0 ? rightCol.getWidth() : sw() - sideW;
        int padH = (int) U.clamp(sw() * 0.016f, d(6), d(20));
        int barSide = (int) U.clamp(sw() * 0.007f, d(8), d(14));
        int barShadow = d(4);
        int bigBtn = topBtnSize();
        int avail = barW - (barSide + barShadow + padH) * 2 - bigBtn * 2 - d(20);
        int gap = d(4);
        int n = 2 + LxApi.PLATS.length;
        // 第三十二轮：竖屏顶栏按钮多时可横向滚动，所有圆形按钮统一保持完整尺寸，不再压缩
        int sz = !landscape ? topBtnSize() : Math.min(topBtnSize(), Math.max(d(24), (avail - gap * n) / n));
        addPlCircle("new", "新建", 0xFF2563EB, 0xFF6366F1, false, sz, gap);
        addPlCircle("import", "导入", 0xFF0EA5E9, 0xFF06B6D4, false, sz, gap);
        for (LxApi.Plat p : LxApi.PLATS) {
            addPlCircle(p.key, p.shortName, p.c1, p.c2, p.key.equals(plMode), sz, gap);
        }
    }

    private void addPlCircle(final String key, String label, int c1, int c2, boolean sel, int sz, int gap) {
        FrameLayout box = new FrameLayout(this);
        boolean plain = "new".equals(key) || "import".equals(key);
        GradientDrawable bg = sel && !plain
                ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2})
                : U.gradientRoundBg(new int[]{c1, c2}, sz / 2f);
        bg.setShape(GradientDrawable.OVAL);
        if (sel) bg.setStroke(d(2), th.text);
        box.setBackground(bg);
        TextView t = tv(label, label.length() > 2 ? 9.5f : 10.5f, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        box.addView(t, new FrameLayout.LayoutParams(M, M));
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onPlTool(key);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        // 统一左间距：第一个不额外留白，后续每个间隔 = gap，右侧搜索按钮自身也只用 4dp
        if (playlistToolsSlot.getChildCount() > 0) lp.leftMargin = gap;
        playlistToolsSlot.addView(box, lp);
    }

    private void onPlTool(String key) {
        if ("new".equals(key)) {
            plMode = "local";
            showNewPlaylistDialog(null);
            return;
        }
        if ("import".equals(key)) {
            showImportPlaylistDialog();
            return;
        }
        plMode = key;
        playlistOpenId = -1;
        lxPlOpenId = null;
        lxPlOpenPlatform = null;
        if (!lxPlPage.containsKey(key)) lxPlPage.put(key, 1);
        topTitle.setText(pageTitle("playlist"));
        updatePlaylistTools();
        if ("playlist".equals(page)) {
            int pg = lxPlPage.containsKey(key) ? lxPlPage.get(key) : 1;
            showCustomPage(buildPlaylistPage());
            Integer cachedPg = lxPlCachePage.get(key);
            if (cachedPg == null || cachedPg != pg) loadPlAsync(key, pg);
        }
    }

    /** 导入歌单：粘贴 8 家音乐平台的歌单分享链接。 */
    private void showImportPlaylistDialog() {
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("粘贴音乐平台歌单分享链接");
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 13f));
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("导入歌单")
                .wide()
                .view(wrap)
                .button("取消", AppDialog.NEUTRAL, null)
                .button("导入", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        String text = input.getText().toString().trim();
                        LxApi.Ref ref = LxApi.parseLink(text);
                        if (ref == null) {
                            U.toast(MainActivity.this, "未识别链接，请粘贴 8 家音乐平台的歌单分享链接");
                            return;
                        }
                        performImport(ref);
                    }
                })
                .show(root);
    }

    /**
     * 第二十一轮：弹窗左下角局域网二维码 + 地址。
     * 手机与车机同一局域网时扫码打开临时网页填写链接，提交后通过回调回填到车机弹窗。
     */
    private View buildLanQrPanel(final String mode, final LanLinkServer.Callback cb, final LanLinkServer[] out) {
        LanLinkServer server = new LanLinkServer(mode, cb);
        boolean ok = server.start();
        out[0] = server;
        final String url = ok ? server.url() : "";
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(d(10), d(10), d(12), d(10));
        row.setBackground(U.roundBg(U.alpha(th.text, 14), d(14), U.alpha(th.text, 24), 1));

        ImageView qr = new ImageView(this);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setBackground(U.roundBg(0xFFFFFFFF, d(10), U.alpha(th.text, 30), 1));
        int qp = d(5);
        qr.setPadding(qp, qp, qp, qp);
        int qsize = d(92);
        Bitmap bm = ok ? QrCode.make(url, qsize * 2) : null;
        if (bm != null) {
            qr.setImageBitmap(bm);
            qr.setContentDescription("手机扫码填写链接二维码");
        }
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(qsize, qsize);
        row.addView(qr, qlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(d(12), 0, 0, 0);
        TextView h = tv(ok ? "手机扫码填写链接" : "局域网服务启动失败", 13f, th.text, true);
        col.addView(h);
        TextView dev = tv("手机与车机连接同一局域网，扫码打开网页填写后会自动回填到此处", 11f, th.sub, false);
        dev.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(M, W);
        dlp.topMargin = d(4);
        col.addView(dev, dlp);
        if (ok) {
            final TextView addr = tv(url, 12f, th.accent, true);
            addr.setTextIsSelectable(true);
            addr.setLineSpacing(0f, 1.15f);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(M, W);
            alp.topMargin = d(5);
            col.addView(addr, alp);
            addr.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("局域网填写地址", url));
                        U.toast(MainActivity.this, "已复制地址：" + url);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } else {
            TextView addr = tv("请确认已连接 Wi-Fi 或热点后重试", 11.5f, th.sub, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(M, W);
            alp.topMargin = d(5);
            col.addView(addr, alp);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, W, 1f));
        return row;
    }

    private void performImport(final LxApi.Ref ref) {
        if (importRunning) {
            U.toast(this, "正在导入歌单，请稍候…");
            return;
        }
        importRunning = true;
        final LxApi.Plat plat = LxApi.plat(ref.platform);
        final String platName = plat == null ? "平台" : plat.shortName;
        showStatusHint("正在导入" + platName + "歌单… 已导入 0/读取中");
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                final LxApi.Pl meta;
                final List<Song> songs;
                final int[] totalRef = {0};
                try {
                    meta = LxApi.playlistInfo(ref.platform, ref.id);
                    final int metaCount = meta == null ? 0 : meta.count;
                    if (metaCount > 0) {
                        totalRef[0] = metaCount;
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (importRunning) showStatusHint("正在导入" + platName + "歌单… 已导入 0/" + metaCount);
                            }
                        });
                    }
                    songs = LxApi.playlistSongs(ref.platform, ref.id, platName, new LxApi.ImportProgress() {
                        @Override
                        public void onProgress(int done, int total) {
                            final int tot = total > 0 ? total : (metaCount > 0 ? metaCount : done);
                            final int d = Math.max(0, Math.min(done, Math.max(tot, done)));
                            if (tot <= 0) return;
                            totalRef[0] = Math.max(totalRef[0], tot);
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!importRunning) return;
                                    showStatusHint("正在导入" + platName + "歌单… 已导入 " + d + "/" + tot);
                                }
                            });
                        }
                    });
                } catch (Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            importRunning = false;
                            hideStatusHint();
                            U.toast(MainActivity.this, "导入失败：请检查链接或网络");
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        importRunning = false;
                        hideStatusHint();
                        ensurePlaylistsLoaded();
                        if (songs.isEmpty()) {
                            U.toast(MainActivity.this, "导入失败：未获取到歌曲，请检查链接或网络");
                            return;
                        }
                        String shareName = meta == null || meta.name == null ? "" : meta.name.trim();
                        String base = shareName.isEmpty() ? platName + "歌单" : shareName;
                        String name = base;
                        int n = 2;
                        while (hasPlaylistName(name)) {
                            name = base + " " + n;
                            n++;
                        }
                        PlaylistStore.Playlist p = new PlaylistStore.Playlist();
                        p.id = PlaylistStore.newId(playlists);
                        p.name = name;
                        for (Song s : songs) PlaylistStore.addSong(p, s);
                        playlists.add(p);
                        savePlaylists();
                        plMode = "local";
                        lxPlOpenId = null;
                        playlistOpenId = p.id;
                        topTitle.setText("歌单 · " + name);
                        updatePlaylistTools();
                        U.toast(MainActivity.this, "已导入「" + name + "」共 " + p.songs.size() + " 首");
                        if ("playlist".equals(page)) showCustomPage(buildPlaylistPage());
                    }
                });
            }
        });
    }

    /** 把已经加载好的歌曲列表导入为新歌单（用于榜单二级页的「导入到我的歌单」）。 */
    private void importSongsToNewPlaylist(final List<Song> songs, String baseName, boolean stayOnPage) {
        ensurePlaylistsLoaded();
        if (songs == null || songs.isEmpty()) {
            U.toast(this, "导入失败：未获取到歌曲");
            return;
        }
        String base = baseName == null ? "" : baseName.trim();
        if (base.isEmpty()) base = "榜单歌单";
        String name = base;
        int n = 2;
        while (hasPlaylistName(name)) {
            name = base + " " + n;
            n++;
        }
        PlaylistStore.Playlist p = new PlaylistStore.Playlist();
        p.id = PlaylistStore.newId(playlists);
        p.name = name;
        for (Song s : songs) PlaylistStore.addSong(p, s);
        playlists.add(p);
        savePlaylists();
        U.toast(MainActivity.this, "已导入「" + name + "」共 " + p.songs.size() + " 首");
        if (!stayOnPage) {
            plMode = "local";
            lxPlOpenId = null;
            playlistOpenId = p.id;
            topTitle.setText("歌单 · " + name);
            updatePlaylistTools();
            if ("playlist".equals(page)) showCustomPage(buildPlaylistPage());
        }
    }

    private boolean hasPlaylistName(String name) {
        for (PlaylistStore.Playlist p : playlists) if (name.equals(p.name)) return true;
        return false;
    }

/** 主界面：只展示当前所选歌单的歌曲列表（与「本地」完全解耦），不显示歌单方格、不显示选择/删除按钮。 */
    private View buildHomePage() {
        ensurePlaylistsLoaded();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));
        int avail = sw() - ((landscape && sidebarOpen) ? sidebarWidth() : 0) - 2 * padH;

        if (playlists.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(d(20), d(46), d(20), d(46));
            empty.setBackground(U.roundBg(th.card, d(18), th.cardStroke, 1));
            TextView et = tv("主界面暂无歌单", 15f, th.text, true);
            et.setGravity(Gravity.CENTER);
            TextView es = tv("请在「歌单」新建或导入歌单；本地歌曲请到「本地」查看", 12f, th.sub, false);
            es.setGravity(Gravity.CENTER);
            es.setPadding(0, d(6), 0, 0);
            empty.addView(et);
            empty.addView(es);
            v.addView(empty, new LinearLayout.LayoutParams(M, W));
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            return sv;
        }

        PlaylistStore.Playlist p = findPlaylist(prefs.mainPlaylistId());
        if (p == null) {
            p = playlists.get(0);
            prefs.setMainPlaylistId(p.id);
        }
        final PlaylistStore.Playlist fp = p;

        // 顶部细条：当前歌单名 + 切换歌单（横向可滑的胶囊）
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        final long curId = p.id;
        for (int i = 0; i < playlists.size(); i++) {
            final PlaylistStore.Playlist item = playlists.get(i);
            boolean on = item.id == curId;
            TextView chip = tv(item.name == null ? "未命名歌单" : item.name, 12.5f, on ? 0xFFFFFFFF : th.text, on);
            chip.setSingleLine(true);
            chip.setPadding(d(14), d(7), d(14), d(7));
            if (on) {
                GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.accent, th.accent2});
                gd.setCornerRadius(d(14));
                chip.setBackground(gd);
            } else {
                chip.setBackground(U.roundBg(th.chipBg, d(14), th.chipStroke, 1));
            }
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    prefs.setMainPlaylistId(item.id);
                    topTitle.setText("主界面 · " + (item.name == null ? "未命名歌单" : item.name));
                    showCustomPage(buildHomePage());
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(W, W);
            if (i > 0) clp.leftMargin = d(8);
            chips.addView(chip, clp);
        }
        hs.addView(chips, new ViewGroup.LayoutParams(W, W));
        v.addView(hs, new LinearLayout.LayoutParams(M, W));

        if (p.songs.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(d(16), d(38), d(16), d(38));
            empty.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 220 : 255), d(18), th.cardStroke, 1));
            TextView tip = tv("这首歌单还是空的", 15f, th.text, true);
            toastCenter(tip);
            TextView tip2 = tv("在「本地」或在线歌曲上长按，选择「添加到歌单」即可加入", 12f, th.sub, false);
            tip2.setGravity(Gravity.CENTER);
            tip2.setPadding(0, d(6), 0, 0);
            empty.addView(tip);
            empty.addView(tip2);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(M, W);
            elp.topMargin = d(12);
            v.addView(empty, elp);
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            return sv;
        }

        // 只显示歌曲列表，不显示选择/删除/移除按钮
        for (int i = 0; i < p.songs.size(); i++) {
            final int idx = i;
            final Song s = p.songs.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(d(12), d(10), d(12), d(10));
            row.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(14), th.cardStroke, 1));
            row.setClickable(true);

            TextView num = tv(String.valueOf(i + 1), 15f, th.accent, true);
            num.setGravity(Gravity.CENTER);
            num.setMinWidth(d(30));
            row.addView(num);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(d(6), 0, d(8), 0);
            TextView t = tv(s.titleText(), 14.5f, th.text, true);
            t.setSingleLine(true);
            U.marquee(t);
            col.addView(t);
            TextView a = tv(s.artistText() + (s.online && s.source != null && !s.source.isEmpty() ? " · " + s.source : ""), 11.5f, th.sub, false);
            a.setSingleLine(true);
            U.marquee(a);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(M, W);
            alp.topMargin = d(3);
            col.addView(a, alp);
            row.addView(col, llp(0, W, 1));

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    startPlayWithName(fp.songs, idx, "歌单 · " + (fp.name == null ? "未命名歌单" : fp.name));
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View vv) {
                    showSongActions(s);
                    return true;
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = i == 0 ? d(12) : d(8);
            v.addView(row, rlp);
        }
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

/** 本地分类页：专辑 / 艺术家 / 文件夹 / 收藏，内容全部用方格子展示；收藏只显示本地文件的收藏。 */
    private View buildLocalCatPage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int avail = sw() - sideW - 2 * padH;
        int gap = d(10);

        List<Song> all = new ArrayList<>(Library.snapshot());
        final String[] modes = {"album", "artist", "folder", "fav"};
        final int[] colors = {0xFF6366F1, 0xFFEC4899, 0xFFF59E0B, 0xFFE0384E};

        // 第二十九轮：4 个圆形分类按钮已移到顶栏搜索按钮左侧（见 localToolsSlot），页面内不再重复显示图标和分类文字
        if ("fav".equals(localCatMode)) {
            List<Song> favs = new ArrayList<>();
            for (Song s : all) {
                if (FavStore.isFav(this, s)) favs.add(s);
            }
            if (favs.isEmpty()) {
                v.addView(buildLocalCatEmpty("本地收藏还是空的", "在本地歌曲上点击红心，或长按歌曲选择「收藏」即可加入"), new LinearLayout.LayoutParams(M, W));
            } else {
                addLocalSongGrid(v, favs, "本地收藏", avail, gap);
            }
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            return sv;
        }

        // 分组：专辑 / 艺术家 / 文件夹
        LinkedHashMap<String, List<Song>> groups = new LinkedHashMap<>();
        if (localCatGroup == null) {
            for (Song s : all) {
                String key = groupKeyOf(s, localCatMode);
                List<Song> list = groups.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                    groups.put(key, list);
                }
                list.add(s);
            }
            if (groups.isEmpty()) {
                v.addView(buildLocalCatEmpty("还没有本地歌曲", "请到「本地」下拉刷新扫描，或在设置中重新扫描音乐"), new LinearLayout.LayoutParams(M, W));
            } else {
                int cols = landscape ? 5 : 3;
                int tileW = (avail - gap * (cols - 1)) / cols;
                int ci = 0;
                for (Map.Entry<String, List<Song>> e : groups.entrySet()) {
                    final String name = e.getKey();
                    final List<Song> songs = e.getValue();
                    if (ci % cols == 0) {
                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
                        rlp.topMargin = ci == 0 ? d(12) : gap;
                        for (int c = 0; c < cols; c++) {
                            int idx = ci + c;
                            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, W, 1);
                            if (c > 0) clp.leftMargin = gap;
                            if (idx < groups.size()) {
                                List<Map.Entry<String, List<Song>>> entries = new ArrayList<>(groups.entrySet());
                                Map.Entry<String, List<Song>> item = entries.get(idx);
                                row.addView(buildLocalGroupTile(item.getKey(), item.getValue(), tileW, colors[localCatMode.equals("album") ? 0 : (localCatMode.equals("artist") ? 1 : 2)]), clp);
                            } else {
                                row.addView(new View(this), clp);
                            }
                        }
                        v.addView(row, rlp);
                    }
                    ci++;
                }
            }
        } else {
            List<Song> filtered = new ArrayList<>();
            for (Song s : all) {
                if (localCatGroup.equals(groupKeyOf(s, localCatMode))) filtered.add(s);
            }
            if (filtered.isEmpty()) {
                v.addView(buildLocalCatEmpty("该分类下暂无歌曲", "可能文件已被移动或删除，请返回本地刷新"), new LinearLayout.LayoutParams(M, W));
            } else {
                addLocalSongGrid(v, filtered, localCatGroup, avail, gap);
            }
        }
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

    private View buildLocalCatEmpty(String title, String sub) {
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(d(16), d(40), d(16), d(40));
        empty.setBackground(U.roundBg(th.card, d(18), th.cardStroke, 1));
        TextView t = tv(title, 15f, th.text, true);
        t.setGravity(Gravity.CENTER);
        TextView s = tv(sub, 12f, th.sub, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, d(6), 0, 0);
        empty.addView(t);
        empty.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        lp.topMargin = d(12);
        empty.setLayoutParams(lp);
        return empty;
    }

    /** 分类方格卡：首曲封面（或分类色图标）+ 名称 + 数量。 */
    private View buildLocalGroupTile(final String name, final List<Song> songs, int tileW, int accent) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setClickable(true);
        cell.setPadding(d(2), 0, d(2), d(2));
        final int coverSize = tileW - d(4);
        FrameLayout coverBox = new FrameLayout(this);
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(U.roundBg(U.mix(th.card, accent, 0.22f), d(14)));
        U.roundClip(cover, d(14));
        coverBox.addView(cover, new FrameLayout.LayoutParams(coverSize, coverSize));
        // 分类图标角标
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(U.oval(U.alpha(0xFF000000, 120), 0, 0, 0));
        IconView bi = new IconView(this, localCatMode.equals("album") ? Icons.ALBUM : (localCatMode.equals("artist") ? Icons.ARTIST : Icons.FOLDER), 0xFFFFFFFF);
        FrameLayout.LayoutParams bilp = new FrameLayout.LayoutParams(d(15), d(15));
        bilp.gravity = Gravity.CENTER;
        badge.addView(bi, bilp);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(d(26), d(26));
        blp.gravity = Gravity.BOTTOM | Gravity.START;
        blp.leftMargin = d(7);
        blp.bottomMargin = d(7);
        coverBox.addView(badge, blp);
        if (songs != null && !songs.isEmpty()) {
            final Song first = songs.get(0);
            Bitmap c = CoverLoader.peek(first.id);
            if (c != null) cover.setImageBitmap(c);
            else {
                final ImageView target = cover;
                CoverLoader.loadAsync(this, first, new CoverLoader.Callback() {
                    @Override
                    public void onCover(Song s, Bitmap b) {
                        if (b != null) target.setImageBitmap(b);
                    }
                });
            }
        }
        cell.addView(coverBox, new LinearLayout.LayoutParams(coverSize, coverSize));
        TextView t = tv(name, 13.5f, th.text, true);
        t.setSingleLine(true);
        U.marquee(t);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
        tlp.topMargin = d(6);
        cell.addView(t, tlp);
        TextView sub = tv((songs == null ? 0 : songs.size()) + " 首", 11f, th.sub, false);
        cell.addView(sub);
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                localCatGroup = name;
                showCustomPage(buildLocalCatPage());
            }
        });
        return cell;
    }

    /** 歌曲方格：封面 + 歌名 + 歌手，点击播放。 */
    private void addLocalSongGrid(LinearLayout v, final List<Song> songs, final String queueName, int avail, int gap) {
        int cols = landscape ? 5 : 3;
        int tileW = (avail - gap * (cols - 1)) / cols;
        for (int start = 0; start < songs.size(); start += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = start == 0 ? d(12) : gap;
            for (int c = 0; c < cols; c++) {
                int idx = start + c;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, W, 1);
                if (c > 0) clp.leftMargin = gap;
                if (idx < songs.size()) {
                    final int playIdx = idx;
                    final Song s = songs.get(idx);
                    LinearLayout cell = new LinearLayout(this);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setClickable(true);
                    cell.setPadding(d(2), 0, d(2), d(2));
                    int cs = tileW - d(4);
                    FrameLayout cb = new FrameLayout(this);
                    ImageView cov = new ImageView(this);
                    cov.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    cov.setBackground(U.roundBg(U.mix(th.card, th.accent, 0.18f), d(12)));
                    U.roundClip(cov, d(12));
                    cb.addView(cov, new FrameLayout.LayoutParams(cs, cs));
                    Bitmap bm = CoverLoader.peek(s.id);
                    if (bm != null) cov.setImageBitmap(bm);
                    else {
                        final ImageView target = cov;
                        CoverLoader.loadAsync(this, s, new CoverLoader.Callback() {
                            @Override
                            public void onCover(Song sg, Bitmap b) {
                                if (b != null) target.setImageBitmap(b);
                            }
                        });
                    }
                    // 收藏红心（本地收藏页显示实心红心）
                    TextView hb = tv("♥", 13f, U.HEART_RED, true);
                    hb.setGravity(Gravity.CENTER);
                    hb.setBackground(U.oval(0x73000000, 0, 0, 0));
                    FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(d(26), d(26));
                    hlp.gravity = Gravity.BOTTOM | Gravity.END;
                    hlp.rightMargin = d(7);
                    hlp.bottomMargin = d(7);
                    cb.addView(hb, hlp);
                    hb.setVisibility("fav".equals(localCatMode) ? View.VISIBLE : View.GONE);
                    cell.addView(cb, new LinearLayout.LayoutParams(cs, cs));
                    TextView t = tv(s.titleText(), 13.5f, th.text, false);
                    t.setSingleLine(true);
                    U.marquee(t);
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
                    tlp.topMargin = d(6);
                    cell.addView(t, tlp);
                    TextView a = tv(s.artistText(), 11f, th.sub, false);
                    a.setSingleLine(true);
                    U.marquee(a);
                    cell.addView(a);
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View vv) {
                            startPlayWithName(songs, playIdx, queueName);
                        }
                    });
                    cell.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override
                        public boolean onLongClick(View vv) {
                            showSongActions(s);
                            return true;
                        }
                    });
                    row.addView(cell, clp);
                } else {
                    row.addView(new View(this), clp);
                }
            }
            v.addView(row, rlp);
        }
    }

    private void toastCenter(TextView t) {
        t.setGravity(Gravity.CENTER);
    }

        private View buildPlaylistPage() {
        ensurePlaylistsLoaded();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        if (playlistOpenId >= 0) {
            PlaylistStore.Playlist open = findPlaylist(playlistOpenId);
            if (open != null) {
                sv.addView(buildPlaylistDetail(open), new ViewGroup.LayoutParams(M, W));
                return sv;
            }
            playlistOpenId = -1;
        }
        if (lxPlOpenId != null) {
            sv.addView(buildLxPlDetail(), new ViewGroup.LayoutParams(M, W));
            return sv;
        }
        actionPlaylist = null;
        detailRowUpdaters.clear();

        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(14), padH, d(24));
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int avail = sw() - sideW - 2 * padH;
        int gap = d(12);

        if ("local".equals(plMode)) {
            LinearLayout titleRow = new LinearLayout(this);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView intro = tv("我的歌单" + (playlists.isEmpty() ? " · 点右上角「新建」开始收藏歌曲" : " · 共 " + playlists.size() + " 个 · 长按可重命名或删除"), 12f, th.sub, false);
            titleRow.addView(intro, llp(0, W, 1));
            v.addView(titleRow, new LinearLayout.LayoutParams(M, W));

            if (playlists.isEmpty()) {
                LinearLayout empty = new LinearLayout(this);
                empty.setOrientation(LinearLayout.VERTICAL);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(d(20), d(46), d(20), d(46));
                empty.setBackground(U.roundBg(th.card, d(18), th.cardStroke, 1));
                TextView et = tv("还没有歌单", 15f, th.text, true);
                et.setGravity(Gravity.CENTER);
                TextView es = tv("点右上角「新建」创建歌单，或用「导入」解析歌单分享链接", 12f, th.sub, false);
                es.setGravity(Gravity.CENTER);
                es.setPadding(0, d(6), 0, 0);
                empty.addView(et);
                empty.addView(es);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(M, W);
                elp.topMargin = gap;
                v.addView(empty, elp);
                sv.addView(v, new ViewGroup.LayoutParams(M, W));
                return sv;
            }

            int cols = landscape ? 5 : 3;
            int tile = Math.max(d(110), (avail - gap * (cols - 1)) / cols);
            final int[][] palette = {
                    {0xFF6366F1, 0xFF8B5CF6}, {0xFFEC4899, 0xFFF97316}, {0xFF10B981, 0xFF06B6D4},
                    {0xFFF59E0B, 0xFFEF4444}, {0xFF3B82F6, 0xFF06B6D4}, {0xFF8B5CF6, 0xFFEC4899}
            };
            int total = playlists.size();
            for (int start = 0; start < total; start += cols) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
                rlp.topMargin = gap;
                for (int c = 0; c < cols; c++) {
                    int idx = start + c;
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(tile, tile);
                    if (c > 0) tlp.leftMargin = gap;
                    if (idx < playlists.size()) {
                        final PlaylistStore.Playlist p = playlists.get(idx);
                        int[] colors = palette[idx % palette.length];
                        row.addView(buildPlaylistTile(p, colors[0], colors[1], null), tlp);
                    } else {
                        row.addView(new View(this), tlp);
                    }
                }
                v.addView(row, rlp);
            }
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            return sv;
        }

        final LxApi.Plat plat = LxApi.plat(plMode);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView intro = tv((plat == null ? "平台" : plat.shortName) + " 歌单", 13f, th.text, true);
        titleRow.addView(intro, llp(0, W, 1));
        TextView backMine = tv("我的歌单", 11.5f, th.accent, true);
        backMine.setPadding(d(12), d(6), d(12), d(6));
        backMine.setBackground(U.roundBg(th.chipBg, d(14), th.chipStroke, 1));
        backMine.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                plMode = "local";
                updatePlaylistTools();
                showCustomPage(buildPlaylistPage());
            }
        });
        titleRow.addView(backMine);
        v.addView(titleRow, new LinearLayout.LayoutParams(M, W));

        final int pageNow = lxPlPage.containsKey(plMode) ? lxPlPage.get(plMode) : 1;
        final int maxPage = plMaxPage(plMode);
        final String loadKey = plMode + "#" + pageNow;
        Integer cachedPg = lxPlCachePage.get(plMode);
        boolean pageReady = cachedPg != null && cachedPg == pageNow;
        List<LxApi.Pl> pls = lxPlCache.get(plMode);
        if (pls == null || !pageReady) {
            boolean loading = loadKey.equals(plLoadingKey);
            TextView tip = tv(loading ? "正在加载「" + (plat == null ? "" : plat.shortName) + "」第 " + pageNow + " 页歌单…"
                            : "第 " + pageNow + " 页歌单暂未加载，点此重试",
                    13f, th.sub, false);
            tip.setGravity(Gravity.CENTER);
            tip.setPadding(0, d(44), 0, d(44));
            if (!loading) {
                tip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View vv) {
                        loadPlAsync(plMode, pageNow);
                    }
                });
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
            tlp.topMargin = d(14);
            v.addView(tip, tlp);
            if (!loading && plLoadingKey == null) loadPlAsync(plMode, pageNow);
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            return sv;
        }
        if (pls.isEmpty()) {
            TextView tip = tv("第 " + pageNow + " 页暂无歌单，点此重试", 13f, th.sub, false);
            tip.setGravity(Gravity.CENTER);
            tip.setPadding(0, d(44), 0, d(44));
            tip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    loadPlAsync(plMode, pageNow);
                }
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
            tlp.topMargin = d(14);
            v.addView(tip, tlp);
            addPlPageNav(v, plMode, pageNow, maxPage);
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            return sv;
        }

        final int cols = landscape ? 5 : 3;
        int cardW = Math.max(d(100), (avail - gap * (cols - 1)) / cols);
        int coverH = cardW;
        for (int start = 0; start < pls.size(); start += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = gap;
            for (int c = 0; c < cols; c++) {
                int idx = start + c;
                if (idx > start) {
                    // 列间距由卡片自身左边距控制
                }
                if (idx < pls.size()) {
                    View card = buildLxPlCard(pls.get(idx), cardW, coverH, plat);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, W);
                    if (c > 0) clp.leftMargin = gap;
                    row.addView(card, clp);
                } else {
                    View empty = new View(this);
                    LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(cardW, 1);
                    if (c > 0) elp.leftMargin = gap;
                    row.addView(empty, elp);
                }
            }
            v.addView(row, rlp);
        }
        addPlPageNav(v, plMode, pageNow, maxPage);
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

    /** 各平台歌单广场最大页数：主流平台 100 页，小琪/小帆仅首屏推荐。 */
    private int plMaxPage(String platform) {
        if ("soda".equals(platform) || "fanqie".equals(platform)) return 1;
        return LX_PL_MAX_PAGE;
    }

    /** 歌单广场底部翻页条：左侧圆形 <（回首页） + 中间 10 个圆形页码 + 右侧圆形 >（到末页）。 */
    private void addPlPageNav(LinearLayout parent, final String platform, final int pageNow, final int maxPage) {
        if (maxPage <= 1) return;
        final int count = Math.min(10, maxPage);
        int start = Math.max(1, Math.min(pageNow - count / 2, maxPage - count + 1));
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(M, W);
        nlp.topMargin = d(16);
        nlp.bottomMargin = d(8);
        int sz = d(32);
        int gap = d(5);

        TextView first = plPageCircle("<", false, false);
        first.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageNow <= 1) return;
                lxPlPage.put(platform, 1);
                loadPlAsync(platform, 1);
            }
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(sz, sz);
        flp.rightMargin = gap;
        nav.addView(first, flp);

        for (int i = 0; i < count; i++) {
            final int target = start + i;
            boolean cur = target == pageNow;
            TextView num = plPageCircle(String.valueOf(target), true, cur);
            num.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (target == pageNow) return;
                    lxPlPage.put(platform, target);
                    loadPlAsync(platform, target);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.leftMargin = gap;
            if (i == count - 1) lp.rightMargin = gap;
            nav.addView(num, lp);
        }

        TextView last = plPageCircle(">", false, false);
        last.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageNow >= maxPage) return;
                lxPlPage.put(platform, maxPage);
                loadPlAsync(platform, maxPage);
            }
        });
        LinearLayout.LayoutParams llp2 = new LinearLayout.LayoutParams(sz, sz);
        nav.addView(last, llp2);
        parent.addView(nav, nlp);
    }

    private TextView plPageCircle(String label, boolean isNumber, boolean current) {
        TextView t = tv(label, isNumber ? 12.5f : 17f, current ? 0xFFFFFFFF : th.accent, true);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        if (current) {
            t.setBackground(U.oval(th.accent, 0, U.alpha(0xFFFFFFFF, 90), 1));
        } else {
            t.setBackground(U.oval(th.chipBg, 0, th.chipStroke, 1));
        }
        return t;
    }

    private void showPlPageJumpDialog(final String platform, int current, final int maxPage) {
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("输入页码 1 - " + maxPage);
        input.setText(String.valueOf(current));
        input.setSelectAllOnFocus(true);
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 14f));
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("跳转到歌单页码")
                .message("支持 1 - " + maxPage + " 页，切换后自动加载该页歌单")
                .view(wrap)
                .button("取消", AppDialog.NEUTRAL, null)
                .button("跳转", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        int pg;
                        try {
                            pg = Integer.parseInt(input.getText().toString().trim());
                        } catch (Throwable e) {
                            pg = -1;
                        }
                        if (pg < 1 || pg > maxPage) {
                            U.toast(MainActivity.this, "请输入 1 - " + maxPage + " 之间的页码");
                            return;
                        }
                        lxPlPage.put(platform, pg);
                        loadPlAsync(platform, pg);
                    }
                })
                .show(root);
    }

    /** 平台小歌单卡片：方形封面 + 歌单名 + 播放量/歌手。 */
    private View buildLxPlCard(final LxApi.Pl p, int cardW, int coverH, final LxApi.Plat plat) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);

        final ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable ph = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{plat == null ? th.accent : plat.c1, plat == null ? th.accent2 : plat.c2});
        ph.setCornerRadius(d(12));
        cover.setBackground(ph);
        U.roundClip(cover, d(12));
        card.addView(cover, new LinearLayout.LayoutParams(cardW, coverH));

        final long imgId = Song.onlineId(Math.abs(("pl:" + (plat == null ? "" : plat.key) + ":" + p.id).hashCode()) * 1000003L + 31);
        cover.setTag(imgId);
        Bitmap bm = CoverLoader.peek(imgId);
        if (bm != null) {
            cover.setImageBitmap(bm);
        } else if (p.cover != null && !p.cover.isEmpty()) {
            Song fake = new Song();
            fake.online = true;
            fake.id = imgId;
            fake.coverUrl = p.cover;
            fake.title = p.name;
            CoverLoader.loadAsync(MainActivity.this, fake, new CoverLoader.Callback() {
                @Override
                public void onCover(Song song, Bitmap b) {
                    if (b != null && Long.valueOf(song.id).equals(cover.getTag())) cover.setImageBitmap(b);
                }
            });
        }

        TextView name = tv(p.name == null ? "" : Wording.clean(p.name), 12.5f, th.text, true);
        name.setSingleLine(true);
        U.marquee(name);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(cardW, W);
        nlp.topMargin = d(6);
        card.addView(name, nlp);
        String authorShown = p.author == null ? "" : Wording.clean(p.author);
        String subStr = (p.playCount == null || p.playCount.isEmpty() ? "" : "▶ " + p.playCount) + (authorShown.isEmpty() ? "" : (p.playCount == null || p.playCount.isEmpty() ? "" : " · ") + authorShown);
        TextView sub = tv(subStr, 10.5f, th.sub, false);
        sub.setSingleLine(true);
        U.marquee(sub);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(cardW, W);
        slp.topMargin = d(2);
        card.addView(sub, slp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lxPlOpenPlatform = plat == null ? "tx" : plat.key;
                lxPlOpenId = p.id;
                String safePlName = Wording.clean(p.name == null ? "歌单" : p.name);
                lxPlOpenName = safePlName;
                topTitle.setText("歌单 · " + safePlName);
                showCustomPage(buildPlaylistPage());
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                final String[] opts = {"导入到我的歌单", "打开歌单"};
                AppDialog.create(MainActivity.this, th)
                        .title(Wording.clean(p.name))
                        .items(opts, -1, new AppDialog.OnItem() {
                            @Override
                            public void onItem(int which) {
                                if (which == 0) {
                                    LxApi.Ref ref = new LxApi.Ref();
                                    ref.platform = plat == null ? "tx" : plat.key;
                                    ref.id = p.id;
                                    performImport(ref);
                                } else {
                                    lxPlOpenPlatform = plat == null ? "tx" : plat.key;
                                    lxPlOpenId = p.id;
                                    String safePlName2 = Wording.clean(p.name == null ? "歌单" : p.name);
                                    lxPlOpenName = safePlName2;
                                    topTitle.setText("歌单 · " + safePlName2);
                                    showCustomPage(buildPlaylistPage());
                                }
                            }
                        })
                        .button("取消", AppDialog.NEUTRAL, null)
                        .show(root);
                return true;
            }
        });
        return card;
    }

    private void loadPlAsync(final String platform) {
        loadPlAsync(platform, lxPlPage.containsKey(platform) ? lxPlPage.get(platform) : 1);
    }

    private void loadPlAsync(final String platform, final int pageNum) {
        if (platform == null) return;
        final int pg = Math.max(1, Math.min(plMaxPage(platform), pageNum));
        final String loadKey = platform + "#" + pg;
        if (loadKey.equals(plLoadingKey)) return;
        plLoadingKey = loadKey;
        plLoadingMode = platform;
        lxPlPage.put(platform, pg);
        if ("playlist".equals(page) && platform.equals(plMode)) showCustomPage(buildPlaylistPage());
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                final List<LxApi.Pl> res = LxApi.playlists(platform, pg);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (loadKey.equals(plLoadingKey)) plLoadingKey = null;
                        if (platform.equals(plLoadingMode)) plLoadingMode = null;
                        // 空结果同样记录页码，界面显示「该页暂无歌单」而不是无限转圈
                        lxPlCache.put(platform, res == null ? new ArrayList<LxApi.Pl>() : res);
                        lxPlCachePage.put(platform, pg);
                        if ("playlist".equals(page) && platform.equals(plMode) && lxPlOpenId == null
                                && lxPlPage.containsKey(platform) && lxPlPage.get(platform) == pg) {
                            showCustomPage(buildPlaylistPage());
                            if (res == null || res.isEmpty()) {
                                LxApi.Plat p = LxApi.plat(platform);
                                U.toast(MainActivity.this, "「" + (p == null ? "" : p.label) + "」第 " + pg + " 页暂无歌单或加载失败");
                            }
                        }
                    }
                });
            }
        });
    }

    /** 平台小歌单详情：播放全部/单曲播放/下载/导入到我的歌单。 */
    private View buildLxPlDetail() {
        actionPlaylist = null;
        detailRowUpdaters.clear();
        final String platform = lxPlOpenPlatform == null ? "tx" : lxPlOpenPlatform;
        final LxApi.Plat plat = LxApi.plat(platform);
        final String key = platform + ":" + lxPlOpenId;
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));

        // 二级歌单统一：返回改到顶栏左侧圆形按钮；不再显示「返回XX歌单」和中间的大标题卡；
        // 「全部播放」与「导入到我的歌单」美化后放在同一行。
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        TextView playAll = tv("▶ 全部播放", 13.5f, 0xFFFFFFFF, true);
        playAll.setGravity(Gravity.CENTER);
        playAll.setPadding(d(16), 0, d(16), 0);
        GradientDrawable pb = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.accent, th.accent2});
        pb.setCornerRadius(d(14));
        playAll.setBackground(pb);
        playAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                List<Song> cur = lxPlSongsCache.get(key);
                if (cur != null && !cur.isEmpty()) {
                    startPlayWithName(cur, 0, "歌单 · " + (lxPlOpenName == null ? "平台歌单" : lxPlOpenName));
                } else {
                    if (!key.equals(lxPlSongsLoadingKey)) loadLxPlSongsAsync(platform, key);
                    U.toast(MainActivity.this, "歌曲还在加载中，请稍候再试");
                }
            }
        });
        actions.addView(playAll, new LinearLayout.LayoutParams(W, d(44)));
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView imp = tv("＋ 导入到我的歌单", 13f, th.accent, true);
        imp.setGravity(Gravity.CENTER);
        imp.setPadding(d(16), 0, d(16), 0);
        imp.setBackground(U.roundBg(th.chipBg, d(14), th.chipStroke, 1));
        imp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                LxApi.Ref ref = new LxApi.Ref();
                ref.platform = platform;
                ref.id = lxPlOpenId;
                performImport(ref);
            }
        });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(W, d(44));
        ilp.leftMargin = d(10);
        actions.addView(imp, ilp);
        v.addView(actions, new LinearLayout.LayoutParams(M, W));

        chartListContainer = new LinearLayout(this);
        chartListContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        // 与榜单二级页统一：上方 12dp、下方 12dp（4dp + 歌曲行 topMargin 8dp）
        clp.topMargin = d(4);
        v.addView(chartListContainer, clp);
        renderLxPlSongs(platform, key, plat);
        if (!lxPlSongsCache.containsKey(key) && !key.equals(lxPlSongsLoadingKey)) loadLxPlSongsAsync(platform, key);
        return v;
    }

    private void loadLxPlSongsAsync(final String platform, final String key) {
        if (key.equals(lxPlSongsLoadingKey)) return;
        lxPlSongsLoadingKey = key;
        final String id = lxPlOpenId;
        final String nm = lxPlOpenName == null ? "平台歌单" : lxPlOpenName;
        final LxApi.Plat lp = LxApi.plat(platform);
        final String srcLabel = lp == null ? "平台歌单" : lp.label;
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                // 第二十九轮：接口偶发超时/波动时自动重试一次，减少出现「歌单歌曲加载失败」
                List<Song> got = LxApi.playlistSongs(platform, id, srcLabel);
                if ((got == null || got.isEmpty()) && key.equals(lxPlSongsLoadingKey)) {
                    try {
                        Thread.sleep(450L);
                    } catch (Throwable ignored) {
                    }
                    got = LxApi.playlistSongs(platform, id, srcLabel);
                }
                final List<Song> res = got == null ? new ArrayList<Song>() : got;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(lxPlSongsLoadingKey)) lxPlSongsLoadingKey = null;
                        if (!res.isEmpty()) lxPlSongsCache.put(key, res);
                        if ("playlist".equals(page) && lxPlOpenId != null && key.equals((lxPlOpenPlatform == null ? "tx" : lxPlOpenPlatform) + ":" + lxPlOpenId)) {
                            if (!res.isEmpty()) {
                                showCustomPage(buildPlaylistPage());
                            } else {
                                LxApi.Plat plat = LxApi.plat(lxPlOpenPlatform);
                                renderLxPlSongs(lxPlOpenPlatform, key, plat);
                                U.toast(MainActivity.this, "歌单歌曲加载失败，请稍后重试");
                            }
                        }
                    }
                });
            }
        });
    }

    private void renderLxPlSongs(final String platform, final String key, final LxApi.Plat plat) {
        if (chartListContainer == null) return;
        detailRowUpdaters.clear();
        chartListContainer.removeAllViews();
        final List<Song> list = lxPlSongsCache.get(key);
        boolean loading = key.equals(lxPlSongsLoadingKey);
        if (list == null || list.isEmpty()) {
            TextView tip = tv(loading ? "正在加载歌单歌曲…" : "歌单歌曲加载失败，点此重试", 13f, th.sub, false);
            tip.setGravity(Gravity.CENTER);
            tip.setPadding(0, d(40), 0, d(40));
            if (!loading) {
                tip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        loadLxPlSongsAsync(platform, key);
                    }
                });
            }
            chartListContainer.addView(tip, new LinearLayout.LayoutParams(M, W));
            return;
        }
        String source = plat == null ? (lxPlOpenName == null ? "平台歌单" : lxPlOpenName) : plat.shortName + " · " + (lxPlOpenName == null ? "歌单" : lxPlOpenName);
        for (int i = 0; i < list.size(); i++) {
            chartListContainer.addView(buildUnifiedSongRow(i, list.get(i), list, source));
        }
        MatchScheduler.matchWindow(this, list, anchorIndexIn(list), prefs, new Runnable() {
            @Override
            public void run() {
                refreshMatchUi();
            }
        });
    }

    private View buildNewPlaylistTile() {
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(U.alpha(th.accent, th.dark ? 32 : 20));
        bg.setCornerRadius(d(20));
        bg.setStroke(d(1), U.alpha(th.accent, 110));
        tile.setBackground(bg);
        tile.setClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(d(12), d(12), d(12), d(12));
        FrameLayout badge = new FrameLayout(this);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(U.alpha(th.accent, 34));
        badge.setBackground(bb);
        IconView ic = new IconView(this, Icons.PLAYLIST, th.accent);
        int ip = d(10);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        ilp.setMargins(ip, ip, ip, ip);
        badge.addView(ic, ilp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(d(48), d(48));
        col.addView(badge, blp);
        TextView name = tv("新建歌单", 17f, th.accent, true);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(W, W);
        nlp.topMargin = d(10);
        col.addView(name, nlp);
        TextView sub = tv("创建自己的歌单", 10.5f, th.sub, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(W, W);
        slp.topMargin = d(3);
        col.addView(sub, slp);
        tile.addView(col, new FrameLayout.LayoutParams(M, M));
        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showNewPlaylistDialog(null);
            }
        });
        return tile;
    }

    /** 我的歌单方格：渐变底 + 歌单名 + 歌曲数。 */
    private View buildPlaylistTile(final PlaylistStore.Playlist p, int c1, int c2, final Runnable onLongClick) {
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        bg.setCornerRadius(d(20));
        tile.setBackground(bg);
        tile.setClickable(true);
        tile.setLongClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(d(16), d(14), d(14), d(14));
        // 顶部留出左上角圆形图标的悬浮位置（图标改为与其它角标一致的 11dp 边距）
        col.addView(new View(this), new LinearLayout.LayoutParams(W, d(33)));
        col.addView(new View(this), llp(0, 1, 1));
        TextView name = tv(p.name == null ? "未命名歌单" : p.name, 17f, 0xFFFFFFFF, true);
        name.setSingleLine(true);
        U.marquee(name);
        col.addView(name);
        TextView count = tv(p.songs.size() + " 首歌曲", 11.5f, 0xE6FFFFFF, false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        clp.topMargin = d(4);
        col.addView(count, clp);
        tile.addView(col, new FrameLayout.LayoutParams(M, M));
        // 第二十九轮：左上角图标改为悬浮角标，四边统一 11dp 边距（与右上/右下角标一致）
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(tileCircleBg());
        IconView ic = new IconView(this, Icons.PLAYLIST, 0xFFFFFFFF);
        int ip = d(8);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        ilp.setMargins(ip, ip, ip, ip);
        badge.addView(ic, ilp);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(d(38), d(38));
        blp.gravity = Gravity.TOP | Gravity.START;
        blp.leftMargin = d(11);
        blp.topMargin = d(11);
        tile.addView(badge, blp);
        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String from = page;
                prefs.setMainPlaylistId(p.id);
                playlistOpenId = p.id;
                topTitle.setText("歌单 · " + (p.name == null ? "未命名歌单" : p.name));
                if (!"playlist".equals(page)) {
                    playlistReturnPage = from;
                    page = "playlist";
                    updateDrawerSelection("playlist");
                } else {
                    playlistReturnPage = "playlist";
                }
                updateTopBackState();
                showCustomPage(buildPlaylistPage());
            }
        });
        tile.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (onLongClick != null) onLongClick.run();
                else showPlaylistActions(p);
                return true;
            }
        });
        return tile;
    }

    /** 单个我的歌单详情：返回 + 播放全部 + 歌曲列表（点击播放，右侧移除）。 */
    private View buildPlaylistDetail(final PlaylistStore.Playlist p) {
        actionPlaylist = p;
        detailRowUpdaters.clear();
        final String plSource = "歌单 · " + (p.name == null ? "未命名歌单" : p.name);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));

        // 我的歌单二级页与第三方歌单统一：返回在顶栏左侧圆形按钮；去掉中间的标题卡；
        // 「播放全部」与「重命名 / 删除」同一行。
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        if (!p.songs.isEmpty()) {
            TextView playAll = tv("▶ 播放全部", 13.5f, 0xFFFFFFFF, true);
            playAll.setGravity(Gravity.CENTER);
            playAll.setPadding(d(16), 0, d(16), 0);
            GradientDrawable pb = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.accent, th.accent2});
            pb.setCornerRadius(d(14));
            playAll.setBackground(pb);
            playAll.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    handleSongClick(p.songs, 0, plSource);
                }
            });
            actions.addView(playAll, new LinearLayout.LayoutParams(W, d(44)));
            actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        TextView more = tv("重命名 / 删除", 13f, th.accent, true);
        more.setGravity(Gravity.CENTER);
        more.setPadding(d(16), 0, d(16), 0);
        more.setBackground(U.roundBg(th.chipBg, d(14), th.chipStroke, 1));
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View vv) {
                showPlaylistActions(p);
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(p.songs.isEmpty() ? M : W, d(44));
        if (!p.songs.isEmpty()) mlp.leftMargin = d(10);
        actions.addView(more, mlp);
        v.addView(actions, new LinearLayout.LayoutParams(M, W));
        // 与榜单/平台歌单二级页对齐：按钮行上下各 12dp（上方父 padding，下方 4dp + 行 topMargin 8dp）
        View actionGap = new View(this);
        v.addView(actionGap, new LinearLayout.LayoutParams(M, d(4)));

        if (p.songs.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(d(16), d(34), d(16), d(34));
            empty.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 220 : 255), d(18), th.cardStroke, 1));
            IconView ic = new IconView(this, Icons.PLAYLIST, U.alpha(th.accent, 110));
            empty.addView(ic, new LinearLayout.LayoutParams(d(54), d(54)));
            TextView tip = tv("歌单还是空的", 15f, th.text, true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(W, W);
            tlp.topMargin = d(10);
            empty.addView(tip, tlp);
            TextView tip2 = tv("在本地或在线歌曲上长按，选择「添加到歌单」即可加入", 12f, th.sub, false);
            tip2.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(W, W);
            t2lp.topMargin = d(5);
            empty.addView(tip2, t2lp);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(M, W);
            elp.topMargin = d(14);
            v.addView(empty, elp);
            return v;
        }

        for (int i = 0; i < p.songs.size(); i++) {
            v.addView(buildUnifiedSongRow(i, p.songs.get(i), p.songs, plSource));
        }
        MatchScheduler.matchWindow(this, p.songs, anchorIndexIn(p.songs), prefs, new Runnable() {
            @Override
            public void run() {
                refreshMatchUi();
            }
        });
        return v;
    }

    /** 新建歌单弹窗（取消与创建等宽、输入框同宽，不再显示多余提示语）。 */
    private void showNewPlaylistDialog(final Song pending) {
        ensurePlaylistsLoaded();
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("歌单名称");
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("新建歌单")
                .view(wrap)
                .button("取消", AppDialog.NEUTRAL, null)
                .button("创建", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) name = "我的歌单 " + (playlists.size() + 1);
                        PlaylistStore.Playlist p = new PlaylistStore.Playlist();
                        p.id = PlaylistStore.newId(playlists);
                        p.name = name;
                        boolean added = false;
                        if (pending != null) added = PlaylistStore.addSong(p, pending);
                        playlists.add(p);
                        savePlaylists();
                        plMode = "local";
                        playlistOpenId = -1;
                        lxPlOpenId = null;
                        U.toast(MainActivity.this, pending == null ? "已创建歌单「" + name + "」" : (added ? "已创建并添加到「" + name + "」" : "已创建歌单「" + name + "」"));
                        updatePlaylistTools();
                        if ("playlist".equals(page)) {
                            topTitle.setText(pageTitle("playlist"));
                            showCustomPage(buildPlaylistPage());
                        }
                    }
                })
                .show(root);
    }

    private void showPlaylistActions(final PlaylistStore.Playlist p) {
        if (isFinishing()) return;
        String[] opts = {"重命名", "删除歌单"};
        AppDialog.create(this, th)
                .title(p.name == null ? "未命名歌单" : p.name)
                .items(opts, -1, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        if (which == 0) showRenamePlaylistDialog(p);
                        else showDeletePlaylistDialog(p);
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .show(root);
    }

    private void showRenamePlaylistDialog(final PlaylistStore.Playlist p) {
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(p.name == null ? "" : p.name);
        input.setSelection(input.getText().length());
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("重命名歌单")
                .view(wrap)
                .button("取消", AppDialog.NEUTRAL, null)
                .button("保存", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) name = "未命名歌单";
                        p.name = name;
                        savePlaylists();
                        U.toast(MainActivity.this, "已重命名为「" + name + "」");
                        if ("playlist".equals(page)) {
                            topTitle.setText(playlistOpenId == p.id ? "歌单 · " + name : pageTitle("playlist"));
                            showCustomPage(buildPlaylistPage());
                        }
                    }
                })
                .show(root);
    }

    private void showDeletePlaylistDialog(final PlaylistStore.Playlist p) {
        if (isFinishing()) return;
        final String nm = p.name == null ? "未命名歌单" : p.name;
        AppDialog.create(this, th)
                .title("删除歌单")
                .message("确定删除「" + nm + "」吗？歌单里的歌曲文件不会被删除。")
                .button("取消", AppDialog.NEUTRAL, null)
                .button("删除", AppDialog.NEGATIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        playlists.remove(p);
                        savePlaylists();
                        if (playlistOpenId == p.id) playlistOpenId = -1;
                        U.toast(MainActivity.this, "已删除歌单「" + nm + "」");
                        if ("playlist".equals(page)) {
                            if (playlistOpenId < 0) topTitle.setText(pageTitle("playlist"));
                            showCustomPage(buildPlaylistPage());
                        }
                    }
                })
                .show(root);
    }

    /** 歌曲长按统一菜单：添加到歌单 / 下载（在线）。 */
    private void showSongActions(final Song s) {
        if (s == null || isFinishing()) return;
        final List<String> opts = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        opts.add("添加到歌单…");
        keys.add("add");
        if (actionPlaylist != null) {
            opts.add("从当前歌单移除");
            keys.add("remove_pl");
        }
        if (s.online) {
            opts.add("下载到本地");
            keys.add("download");
        }
        AppDialog.create(this, th)
                .title(s.titleText())
                .message(s.artistText() + (s.album != null && !s.album.isEmpty() && !s.album.equals("未知专辑") ? " · " + s.album : ""))
                .items(opts.toArray(new String[0]), -1, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        String key = keys.get(which);
                        if ("add".equals(key)) {
                            showAddToPlaylist(s);
                        } else if ("remove_pl".equals(key)) {
                            if (actionPlaylist != null) {
                                actionPlaylist.songs.remove(s);
                                savePlaylists();
                                U.toast(MainActivity.this, "已从歌单移除");
                                showCustomPage(buildPlaylistPage());
                            }
                        } else if ("download".equals(key)) {
                            downloadSong(s);
                        }
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .show(root);
    }

    /** 添加到歌单：列出已有歌单 + 新建歌单。 */
    private void showAddToPlaylist(final Song s) {
        ensurePlaylistsLoaded();
        if (isFinishing()) return;
        final String[] opts = new String[playlists.size() + 1];
        for (int i = 0; i < playlists.size(); i++) {
            PlaylistStore.Playlist p = playlists.get(i);
            opts[i] = (p.name == null ? "未命名歌单" : p.name) + "（" + p.songs.size() + " 首）";
        }
        opts[playlists.size()] = "＋ 新建歌单…";
        AppDialog.create(this, th)
                .title("添加到歌单")
                .message("《" + s.titleText() + "》")
                .items(opts, -1, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        if (which == playlists.size()) {
                            showNewPlaylistDialog(s);
                            return;
                        }
                        if (which < 0 || which >= playlists.size()) return;
                        PlaylistStore.Playlist p = playlists.get(which);
                        boolean added = PlaylistStore.addSong(p, s);
                        savePlaylists();
                        U.toast(MainActivity.this, added ? "已添加到「" + p.name + "」" : "「" + p.name + "」里已经有这首歌了");
                        if ("playlist".equals(page)) showCustomPage(buildPlaylistPage());
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .show(root);
    }

    /** 下载在线歌曲：通过用户添加的音源匹配完整直链后写入本地 Download/极速音乐，不用官方 30 秒试听片段。 */
    private void downloadSong(final Song s) {
        if (s == null) return;
        if (!OnlineApi.isNetworkAvailable(this)) {
            U.toast(this, "当前没有网络，无法下载");
            return;
        }
        U.toast(this, "正在匹配完整音源…");
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                final String dlUrl = resolveFullDownloadUrl(s);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (dlUrl == null || !dlUrl.startsWith("http")) {
                            U.toast(MainActivity.this, "未匹配到完整音源，请先在设置中添加可用音源");
                            return;
                        }
                        U.toast(MainActivity.this, "开始下载《" + s.titleText() + "》…");
                        Downloader.download(MainActivity.this, s, dlUrl, new Downloader.Callback() {
                            @Override
                            public void onProgress(int percent) {
                            }

                            @Override
                            public void onDone(final String displayName, final String location) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        U.toast(MainActivity.this, "已下载：" + displayName + " → " + location);
                                        scanAsync();
                                    }
                                });
                            }

                            @Override
                            public void onError(final String msg) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        U.toast(MainActivity.this, "下载失败：" + msg);
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }

    private View buildPlaceholderPage(String key) {
        String title = pageTitle(key);
        String desc;
        if ("playlist".equals(key)) {
            desc = "在左侧「歌单」里新建、管理并播放自己的歌单";
        } else if ("chart".equals(key)) {
            desc = "在左侧「榜单」里查看各音乐软件的热门榜单";
        } else {
            desc = "该页面暂无内容";
        }
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(d(30), d(20), d(30), d(20));
        IconView ic = new IconView(this, Icons.PLAYLIST, U.alpha(th.accent, 100));
        v.addView(ic, new LinearLayout.LayoutParams(d(72), d(72)));
        TextView t = tv(title, 20f, th.text, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(W, W);
        lp.topMargin = d(16);
        v.addView(t, lp);
        TextView s = tv(desc, 13f, th.sub, false);
        s.setGravity(Gravity.CENTER);
        s.setLineSpacing(0f, 1.3f);
        lp = new LinearLayout.LayoutParams(W, W);
        lp.topMargin = d(10);
        v.addView(s, lp);
        TextView chip = tv("后续版本开放", 11.5f, th.accent, false);
        chip.setPadding(d(14), d(6), d(14), d(6));
        chip.setBackground(U.roundBg(th.chipBg, d(16), th.chipStroke, 1));
        lp = new LinearLayout.LayoutParams(W, W);
        lp.topMargin = d(18);
        v.addView(chip, lp);
        return v;
    }

    private View buildPermPage() {
        ScrollView sv = new ScrollView(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(16), d(28));
        v.setPadding(padH, d(4), padH, d(24));

        TextView head = tv("权限管理", 18f, th.text, true);
        v.addView(head);
        TextView sub = tv("极速音乐只申请完成本地播放所必需的权限，全部只在本机使用，不上传任何内容。", 12f, th.sub, false);
        sub.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        lp.topMargin = d(6);
        lp.bottomMargin = d(6);
        v.addView(sub, lp);

        boolean noti = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        addPermRow(v, "通知权限", "在通知栏 / 锁屏显示正在播放与快捷控制按钮（Android 13+ 需单独授权）", noti, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM_NOTI);
            }
        });
        addPermRow(v, "悬浮窗权限", "桌面歌词 / 悬浮播控显示在其他应用上层（Android 6.0+ 需到系统设置开启「显示在其他应用上层」）", hasOverlayPerm(), new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                openOverlaySettings();
            }
        });
        String storageDesc;
        if (Build.VERSION.SDK_INT >= 33) {
            storageDesc = "Android 13+：申请「音乐和音频」读取权限 + 「所有文件访问权限」，可扫描内部存储、SD 卡、U 盘、移动硬盘里的全部文件夹";
        } else if (Build.VERSION.SDK_INT >= 30) {
            storageDesc = "Android 11~12：申请「存储」读取权限 + 「所有文件访问权限」，可扫描内部存储、SD 卡、U 盘、移动硬盘里的全部文件夹";
        } else if (Build.VERSION.SDK_INT >= 23) {
            storageDesc = "Android 6~10：运行时申请「存储」读取权限，可扫描内部存储与系统已挂载的外接存储设备";
        } else {
            storageDesc = "Android 4.4~5.x：安装时自动授予存储读取权限，可扫描内部存储与外接存储设备";
        }
        addPermRow(v, "本地音乐读取（全部文件夹 / U 盘 / 移动硬盘）", storageDesc, hasAudioPerm(), new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                requestStoragePermissionFlow();
            }
        });
        addPermRow(v, "网络访问", "在线音源脚本、在线歌词、歌单导入（安装即授予）", true, null);
        addPermRow(v, "前台播放服务", "后台持续播放时显示常驻播控通知（已声明，无需手动授权）", true, null);
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

    private void addPermRow(LinearLayout parent, String title, String desc, boolean granted, final View.OnClickListener action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(14), d(16), d(14));
        card.setBackground(U.roundBg(th.card, d(14), th.cardStroke, 1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = tv(title, 14.5f, th.text, true);
        top.addView(t, llp(0, W, 1));
        TextView st = tv(granted ? "已授权" : "未授权", 11.5f, granted ? 0xFF34C77B : 0xFFE5484D, true);
        st.setPadding(d(10), d(4), d(10), d(4));
        st.setBackground(U.roundBg(granted ? 0x1F34C77B : 0x22E5484D, d(12)));
        top.addView(st);
        card.addView(top);

        TextView dsc = tv(desc, 11.5f, th.sub, false);
        dsc.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        lp.topMargin = d(6);
        card.addView(dsc, lp);

        if (!granted && action != null) {
            TextView btn = tv("去授权 →", 12.5f, th.accent, true);
            btn.setPadding(0, d(8), 0, 0);
            btn.setOnClickListener(action);
            card.addView(btn);
        }
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(M, W);
        lp2.topMargin = d(10);
        parent.addView(card, lp2);
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private View buildAboutPage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.02f, d(20), d(30));
        v.setPadding(padH, d(18), padH, d(28));

        // 关于卡片：仅保留应用图标 + 标题/版本（第三十一轮按用户要求删除作者名与头像）
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(d(14), d(14), d(14), d(14));
        card.setBackground(U.roundBg(th.card, d(16), th.cardStroke, 1));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        U.roundClip(icon, d(10));
        card.addView(icon, new LinearLayout.LayoutParams(d(46), d(46)));

        String verName = "0.0.13";
        try {
            verName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, W, 1f);
        clp.leftMargin = d(12);
        card.addView(col, clp);

        TextView title = tv("极速音乐 " + verName, 17f, th.text, true);
        title.setIncludeFontPadding(false);
        col.addView(title);

        // 作者名与右侧头像已按用户要求删除，卡片内只显示应用图标与「极速音乐 版本号」
        v.addView(card, new LinearLayout.LayoutParams(M, W));

        // 第二十八轮：免责声明（24 小时内删除、仅供学习研究、不内置音源）
        LinearLayout disc = new LinearLayout(this);
        disc.setOrientation(LinearLayout.VERTICAL);
        disc.setPadding(d(16), d(14), d(16), d(14));
        disc.setBackground(U.roundBg(th.card, d(16), th.cardStroke, 1));
        TextView dh = tv("免责声明", 15.5f, th.text, true);
        disc.addView(dh);
        TextView db = tv("1. 本软件完全免费，代码仅供个人对音频播放新技术的学习与研究，不得用于任何商业用途或违法用途。\n\n"
                + "2. 本软件不内置任何在线音源，不提供、不存储、不传播任何音乐内容；所有在线内容均由用户自行手动添加音源后从公开网络获取，版权归原作者及权利人所有。\n\n"
                + "3. 在线缓存、歌词、封面等临时数据仅用于提升加载速度，将在 24 小时内自动清理；请在 24 小时内删除相关临时文件，切勿长期保存或传播。\n\n"
                + "4. 如权利人认为相关内容侵犯其合法权益，请联系作者删除，我们将在核实后及时处理。本软件不对用户自行添加的音源及使用行为承担责任。", 12.2f, th.sub, false);
        db.setLineSpacing(0f, 1.32f);
        LinearLayout.LayoutParams dblp = new LinearLayout.LayoutParams(M, W);
        dblp.topMargin = d(8);
        disc.addView(db, dblp);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(M, W);
        dlp.topMargin = d(14);
        v.addView(disc, dlp);
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

    // ==================== 播放联动 ====================

    private GradientDrawable tileCircleBg() {
        return U.oval(0x40000000, 0, 0x66FFFFFF, d(1));
    }

    /** 匹配状态图标：匹配中转圈，成功绿圈√，失败灰圈×（所有列表共用）。 */
    private void bindMatchBox(FrameLayout box, android.widget.ProgressBar spinner, FrameLayout circle, IconView icon, Song s) {
        if (box == null || s == null) return;
        if (!s.needsMatch()) {
            box.setVisibility(View.GONE);
            return;
        }
        box.setVisibility(View.VISIBLE);
        int st = s.matchState;
        if (st != Song.MATCH_READY && st != Song.MATCH_FAILED && st != Song.MATCHING) {
            // 不在当前匹配窗口内（未知状态）：不显示转圈图标
            if (spinner != null) spinner.setVisibility(View.GONE);
            if (circle != null) circle.setVisibility(View.GONE);
            box.setVisibility(View.GONE);
            return;
        }
        if (st == Song.MATCH_READY) {
            if (spinner != null) spinner.setVisibility(View.GONE);
            if (circle != null) {
                circle.setVisibility(View.VISIBLE);
                circle.setBackground(U.oval(0xFF22C55E, 0, 0, 0));
            }
            if (icon != null) icon.setIcon(Icons.CHECK);
        } else if (st == Song.MATCH_FAILED) {
            if (spinner != null) spinner.setVisibility(View.GONE);
            if (circle != null) {
                circle.setVisibility(View.VISIBLE);
                circle.setBackground(U.oval(0xFF9CA3AF, 0, 0, 0));
            }
            if (icon != null) icon.setIcon(Icons.CLOSE);
        } else {
            if (spinner != null) spinner.setVisibility(View.VISIBLE);
            if (circle != null) circle.setVisibility(View.GONE);
        }
    }

    /** 点击歌曲：匹配失败则重新匹配；否则正常播放。 */
    private void handleSongClick(final List<Song> list, final int pos, final String source) {
        if (list == null || pos < 0 || pos >= list.size()) return;
        final Song s = list.get(pos);
        if (s.needsMatch() && s.matchState == Song.MATCH_FAILED) {
            MatchScheduler.retryOne(this, s, prefs, new Runnable() {
                @Override
                public void run() {
                    refreshMatchUi();
                }
            });
            U.toast(this, "正在重新匹配「" + s.titleText() + "」…");
            return;
        }
        startPlayWithName(list, pos, source);
    }

    /** 匹配状态变化后刷新可见列表行的匹配图标（局部更新，不重绑整表、不清空封面）。 */
    private void refreshMatchUi() {
        // 第三十二轮：合并同一帧内的多次刷新请求，避免匹配开始/失败瞬间连续整表刷新造成流光卡顿
        if (matchRefreshPending) return;
        matchRefreshPending = true;
        ui.post(new Runnable() {
            @Override
            public void run() {
                matchRefreshPending = false;
                doRefreshMatchUi();
            }
        });
    }

    private void doRefreshMatchUi() {
        updateVisibleMatchStates();
        for (int i = 0; i < detailRowUpdaters.size(); i++) {
            try {
                detailRowUpdaters.get(i).run();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 仅更新当前可见的列表/方格行匹配状态与播放高亮，避免 notifyDataSetChanged 引起封面闪烁。 */
    private void updateVisibleMatchStates() {
        if (listView != null && listView.getVisibility() == View.VISIBLE) {
            int n = listView.getChildCount();
            for (int i = 0; i < n; i++) {
                View ch = listView.getChildAt(i);
                Object t = ch == null ? null : ch.getTag();
                if (t instanceof ViewHolder) {
                    ViewHolder h = (ViewHolder) t;
                    if (h.song != null) applyListMatchState(h, h.song, ch);
                }
            }
        }
        if (gridView != null && gridView.getVisibility() == View.VISIBLE) {
            int n = gridView.getChildCount();
            for (int i = 0; i < n; i++) {
                View ch = gridView.getChildAt(i);
                Object t = ch == null ? null : ch.getTag();
                if (t instanceof GridHolder) {
                    GridHolder h = (GridHolder) t;
                    if (h.song != null) applyGridMatchState(h, h.song, ch);
                }
            }
        }
    }

    private void applyListMatchState(ViewHolder h, Song s, View row) {
        boolean failed = s.needsMatch() && s.matchState == Song.MATCH_FAILED;
        boolean matching = s.needsMatch() && s.matchState == Song.MATCHING;
        boolean isCur = svc != null && svc.currentSong() != null && svc.currentSong().id == s.id;
        // 第三十二轮：状态未变直接跳过，避免每次刷新重建圆角背景/重设文字引发流光卡顿
        int sig = detailMatchSig(s, isCur);
        if (h.lastMatchSig == sig) return;
        h.lastMatchSig = sig;
        row.setAlpha(failed ? 0.55f : 1f);
        if (s.needsMatch()) bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
        else h.matchBox.setVisibility(View.GONE);
        h.title.setTextColor(failed ? U.alpha(th.text, 90) : (isCur ? th.accent : th.text));
        if (s.online) {
            h.sub.setText(s.artistText() + (s.albumText() == null || "未知专辑".equals(s.albumText()) ? "" : " · " + s.albumText()) + "  ·  " + (s.source == null ? "在线" : s.source)
                    + (failed ? "  ·  匹配失败，点击重试" : (matching ? "  ·  匹配中…" : "")));
        }
    }

    private void applyGridMatchState(GridHolder h, Song s, View root) {
        boolean failed = s.needsMatch() && s.matchState == Song.MATCH_FAILED;
        boolean isCur = svc != null && svc.currentSong() != null && svc.currentSong().id == s.id;
        int sig = detailMatchSig(s, isCur);
        if (h.lastMatchSig == sig) return;
        h.lastMatchSig = sig;
        if (s.needsMatch()) bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
        else h.matchBox.setVisibility(View.GONE);
        root.setAlpha(failed ? 0.55f : 1f);
        h.title.setTextColor(failed ? U.alpha(th.text, 90) : (isCur ? th.accent : th.text));
    }

    /** 播放歌曲切换/状态变化时，仅刷新可见行的当前播放高亮（不整表重绑）。 */
    private void refreshPlayingHighlight() {
        if (listView != null && listView.getVisibility() == View.VISIBLE) {
            int n = listView.getChildCount();
            for (int i = 0; i < n; i++) {
                View ch = listView.getChildAt(i);
                Object t = ch == null ? null : ch.getTag();
                if (t instanceof ViewHolder) {
                    ViewHolder h = (ViewHolder) t;
                    if (h.song != null) applyListMatchState(h, h.song, ch);
                }
            }
        }
        if (gridView != null && gridView.getVisibility() == View.VISIBLE) {
            int n = gridView.getChildCount();
            for (int i = 0; i < n; i++) {
                View ch = gridView.getChildAt(i);
                Object t = ch == null ? null : ch.getTag();
                if (t instanceof GridHolder) {
                    GridHolder h = (GridHolder) t;
                    if (h.song != null) applyGridMatchState(h, h.song, ch);
                }
            }
        }
    }

    private void startPlayWithName(List<Song> list, int index, String name) {
        String old = queueNameOverride;
        queueNameOverride = name;
        startPlayFrom(list, index);
        queueNameOverride = old;
    }

    private void startPlayFrom(List<Song> list, int index) {
        if (list == null || list.isEmpty() || index < 0 || index >= list.size()) return;
        List<Song> copy = new ArrayList<>(list);
        String qn = listName();
        if (svc != null) {
            startService(new Intent(this, PlaybackService.class));
            svc.setQueue(copy, index, qn, true);
            MainQueueStore.save(this, qn, index, copy);
        } else {
            pendingList = copy;
            pendingIndex = index;
            pendingName = qn;
            pendingPlay = true;
            MainQueueStore.save(this, qn, index, copy);
        }
        // 第二十九轮：只匹配当前播放位置附近的 5 首；切换窗口时旧任务自动取消并复位转圈
        MatchScheduler.matchWindow(this, copy, index, prefs, new Runnable() {
            @Override
            public void run() {
                refreshMatchUi();
            }
        });
    }

    private void doPendingPlay() {
        if (svc == null || pendingList == null) return;
        startService(new Intent(this, PlaybackService.class));
        svc.setQueue(pendingList, pendingIndex, pendingName, true);
        pendingList = null;
    }

    private void openPlayer() {
        if (svc == null || svc.currentSong() == null) return;
        startActivity(new Intent(this, PlayerActivity.class));
        overridePendingTransition(R.anim.zoom_in, 0);
    }

    /** 设置里「软件启动默认 = 播放页面」：冷启动恢复上次歌单并直接打开播放页。 */
    private void maybeOpenPlayerStartFromDefault() {
        if (playerStartDone) return;
        playerStartDone = true;
        if (!"player".equals(prefs.startPage())) return;
        if (svc == null) return;
        if (svc.currentSong() != null) {
            openPlayer();
            return;
        }
        MainQueueStore.Snapshot sn = MainQueueStore.load(this);
        if (sn == null || sn.songs.isEmpty()) {
            U.toast(this, "暂无上次播放的歌曲，已进入主界面");
            selectPage("home", false);
            return;
        }
        svc.setQueue(sn.songs, sn.index, sn.name, false);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing() && svc != null && svc.currentSong() != null) openPlayer();
            }
        }, 500);
    }

    /** 设置里开启「启动软件自动播放」后，冷启动自动恢复上次歌曲与进度。 */
    private void maybeAutoPlayOnStart() {
        if (autoStartDone || svc == null) return;
        if (Library.count() == 0) return;
        autoStartDone = true;
        if (!prefs.autoPlayOnStart() || svc.currentSong() != null) return;
        List<Song> lib = Library.snapshot();
        if (lib.isEmpty()) return;
        int idx = 0;
        String key = prefs.lastPlayKey();
        if (key != null && !key.isEmpty()) {
            for (int i = 0; i < lib.size(); i++) {
                Song s = lib.get(i);
                String k = (s.uri != null && !s.uri.isEmpty()) ? s.uri : (s.titleText() + "|" + s.artistText());
                if (key.equals(k) || key.equals(s.titleText() + "|" + s.artistText())) {
                    idx = i;
                    break;
                }
            }
        }
        startPlayWithName(lib, idx, "本地音乐");
    }

    @Override
    public void onPlaybackState() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                refreshNowPlaying();
                // 匹配状态/播放状态变化后刷新可见列表行的匹配图标（局部更新）
                refreshMatchUi();
                // 切歌后把匹配窗口滑动到新的当前歌曲附近 5 首
                Song cur = svc != null ? svc.currentSong() : null;
                if (cur != null && cur.id != lastAnchorSongId) {
                    lastAnchorSongId = cur.id;
                    if (("home".equals(page) || "fav".equals(page) || "search".equals(page)) && shown != null && !shown.isEmpty()) {
                        int idx = anchorIndexIn(shown);
                        if (idx >= 0 && idx < shown.size() && shown.get(idx) != null && shown.get(idx).id == cur.id) {
                            MatchScheduler.matchWindow(MainActivity.this, shown, idx, prefs, new Runnable() {
                                @Override
                                public void run() {
                                    refreshMatchUi();
                                }
                            });
                        }
                    }
                }
            }
        });
    }

    private void refreshNowPlaying() {
        Song cur = svc != null ? svc.currentSong() : null;
        if (cur == null) {
            // 播放条常驻所有页面底部：未播放时显示占位态（黑胶唱片 + 时间占位）
            miniWrap.setVisibility(View.VISIBLE);
            miniCoverId = -1;
            miniCover.setCover(null);
            miniCover.setPlaying(false);
            if (!"极速音乐".contentEquals(miniTitle.getText())) miniTitle.setText("极速音乐");
            if (!idlePoem.contentEquals(miniArtist.getText())) miniArtist.setText(idlePoem);
            miniArtist.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 10.5f));
            miniPrevBtn.setVisibility(View.GONE);
            miniPlayBox.setVisibility(View.GONE);
            miniNextBtn.setVisibility(View.GONE);
            miniProg.setFraction(0f);
            if (!"0:00 / 0:00".contentEquals(miniTime.getText())) miniTime.setText("0:00 / 0:00");
            miniTime.setTextColor(th.sub);
            miniScrubbing = false;
            if (miniLyric != null) {
                miniLyric.setText("");
                miniLyric.setVisibility(View.GONE);
            }
            return;
        }
        miniWrap.setVisibility(View.VISIBLE);
        miniPrevBtn.setVisibility(View.VISIBLE);
        miniPlayBox.setVisibility(View.VISIBLE);
        miniNextBtn.setVisibility(View.VISIBLE);
        if (miniCoverId != cur.id) {
            miniCoverId = cur.id;
            Bitmap bm = CoverLoader.peek(cur.id);
            if (bm != null) miniCover.setCover(bm);
            else {
                miniCover.setCover(null); // 加载中先显示黑胶
                final long want = cur.id;
                CoverLoader.loadAsync(this, cur, new CoverLoader.Callback() {
                    @Override
                    public void onCover(Song s, Bitmap b) {
                        if (b != null && s.id == want && miniCoverId == want) miniCover.setCover(b);
                    }
                });
            }
        }
        miniCover.setPlaying(svc.isPlaying());
        // 第三十四轮：标题/歌手/播放按键只在变化时更新，匹配进度高频回调时不再反复重排文本
        String curTitle = cur.titleText();
        if (!curTitle.contentEquals(miniTitle.getText())) miniTitle.setText(curTitle);
        miniArtist.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 11f));
        String curArtist = svc.currentSong().online ? (cur.source == null ? "在线" : cur.source) + " · " + cur.artistText() : cur.artistText();
        if (!curArtist.contentEquals(miniArtist.getText())) miniArtist.setText(curArtist);
        miniPlayBtn.setIcon(svc.isPlayingOrLoading() ? Icons.PAUSE : Icons.PLAY);
        updateMiniProgress();
        // 第二十九轮：只刷新可见行的播放高亮，不再整表 notifyDataSetChanged，避免封面闪动与卡顿
        refreshPlayingHighlight();
    }

    private void updateMiniProgress() {
        if (svc == null || svc.currentSong() == null) {
            if (miniTime != null) miniTime.setText("0:00 / 0:00");
            return;
        }
        if (miniScrubbing) return;
        long dur = svc.duration();
        long pos = svc.position();
        miniProg.setFraction(dur > 0 ? pos / (float) dur : 0f);
        String tm = U.mmss(pos) + " / " + U.mmss(dur);
        if (!tm.contentEquals(miniTime.getText())) miniTime.setText(tm);
        miniPlayBtn.setIcon(svc.isPlayingOrLoading() ? Icons.PAUSE : Icons.PLAY);
        if (miniCover != null) miniCover.setPlaying(svc.isPlaying());
        updateMiniLyric(pos);
    }

    private String miniLyricText = "";
    private String miniMatchText = "";

    private String miniArtistBaseText() {
        if (svc == null || svc.currentSong() == null) return "";
        Song cur = svc.currentSong();
        return cur.online ? (cur.source == null ? "在线" : cur.source) + " · " + cur.artistText() : cur.artistText();
    }

    private void updateMiniLyric(long pos) {
        if (miniLyric == null) return;
        // 第二十五轮：匹配成功前不显示歌词，改为在音乐条展示匹配进度；竖屏音乐条也完全隐藏歌词
        String mt = svc == null ? "" : svc.matchDisplayText();
        boolean matchActive = mt != null && !mt.isEmpty();
        if (matchActive) {
            if (miniMatch != null) {
                // 第三十四轮：只有文字确实变化才 setText，避免 500ms ticker 反复重置文本导致“一顿一顿”
                if (!mt.contentEquals(miniMatchText)) {
                    miniMatchText = mt;
                    miniMatch.setText(mt);
                }
                miniMatch.setVisibility(landscape ? View.VISIBLE : View.GONE);
            }
            if (miniLyric.getVisibility() != View.GONE) miniLyric.setVisibility(View.GONE);
            if (miniArtist != null) {
                // 横屏：匹配过程居中显示在音乐条中部，左侧仍显示歌手；竖屏：音乐条没有歌词位，匹配过程显示在歌手一行
                if (!landscape) {
                    miniArtist.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 11f));
                    if (!mt.contentEquals(miniArtist.getText())) miniArtist.setText(mt);
                    miniArtist.setTextColor(th.accent);
                } else {
                    String base = miniArtistBaseText();
                    if (!base.contentEquals(miniArtist.getText())) miniArtist.setText(base);
                    miniArtist.setTextColor(th.sub);
                }
            }
            return;
        }
        if (!miniMatchText.isEmpty()) miniMatchText = "";
        if (miniMatch != null && miniMatch.getVisibility() != View.GONE) miniMatch.setVisibility(View.GONE);
        if (miniArtist != null) {
            String base = miniArtistBaseText();
            if (!base.contentEquals(miniArtist.getText())) miniArtist.setText(base);
            miniArtist.setTextColor(th.sub);
        }
        if (!landscape) {
            if (miniLyric.getVisibility() != View.GONE) miniLyric.setVisibility(View.GONE);
            return;
        }
        String line = "";
        boolean hasLrc = false;
        Lrc lr = null;
        int lrcIdx = -1;
        try {
            lr = svc == null ? null : svc.lyric();
            if (lr != null && !lr.isEmpty()) {
                hasLrc = true;
                int idx = lr.indexAt(pos);
                if (idx >= 0 && idx < lr.lines.size()) {
                    lrcIdx = idx;
                    line = lr.lines.get(idx).text;
                }
            }
        } catch (Throwable ignored) {
        }
        if (line == null) line = "";
        line = line.trim();
        // 纯音乐 / 没有歌词：歌词拉取完成后固定提示；歌词仍在加载时不显示，避免闪烁
        boolean pureMusic = false;
        if (!hasLrc) {
            if (svc != null && svc.lyricsReady()) pureMusic = true;
        } else if (line.contains("没有填词") || (line.contains("纯音乐") && line.contains("欣赏"))) {
            pureMusic = true;
        }
        if (pureMusic) {
            line = "纯音乐，请欣赏！";
            if (miniLyric.getVisibility() != View.VISIBLE) {
                miniLyric.setTextColor(0xFF000000);
                miniLyric.setVisibility(View.VISIBLE);
            }
            miniLyric.clearKaraoke();
        } else if (line.isEmpty()) {
            if (miniLyric.getVisibility() != View.GONE) miniLyric.setVisibility(View.GONE);
            miniLyric.clearKaraoke();
            if (!miniLyricText.isEmpty()) {
                miniLyricText = "";
                miniLyric.setText("");
            }
            return;
        } else {
            if (miniLyric.getVisibility() != View.VISIBLE) {
                miniLyric.setTextColor(0xFF000000);
                miniLyric.setVisibility(View.VISIBLE);
            }
            if (!line.equals(miniLyricText)) {
                miniLyricText = line;
                miniLyric.setText(line);
            }
            boolean karaoke = true;
            try {
                karaoke = prefs == null || prefs.karaoke();
            } catch (Throwable ignored) {
            }
            boolean rainbow = prefs != null && prefs.lyricRainbow();
            miniLyric.setRainbow(rainbow);
            miniLyric.setKaraokeColor(prefs == null ? 0xFF2F6BFF : prefs.lyricCurrentColor());
            if (karaoke && lr != null && lrcIdx >= 0) {
                // 彩虹字体同样保留卡拉 OK 逐字扫光：已唱部分彩虹、未唱部分底字
                miniLyric.setKaraokeProgress(lr.progress(lrcIdx, pos));
            } else {
                miniLyric.clearKaraoke();
            }
        }
        if (miniLyric.getText() == null || !line.contentEquals(miniLyric.getText())) {
            miniLyricText = line;
            miniLyric.setText(line);
        }
    }

    /**
     * 播放条手势容器：
     * - 左右快速滑动：快退 / 快进 10 秒；
     * - 按住（长按）后左右滑动：精确拖动到具体时间位置，松手定位；
     * - 普通点击仍然透传给内部按钮 / 打开播放页。
     */
    private interface MiniBarListener {
        void onScrubPreview(long target);
        void onSeek(long target, boolean precise);
        void onScrubStart();
    }

    private final class MiniBarLayout extends FrameLayout {
        private MiniBarListener listener;
        private int touchSlop;
        private float downX, downY;
        private boolean swipeMode, scrubMode, longFired, gestureActive;
        private long scrubStartPos, scrubTarget;
        private boolean longPressedOnce;

        MiniBarLayout(Context c) {
            super(c);
            touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
            if (touchSlop <= 0) touchSlop = d(10);
        }

        void setListener(MiniBarListener l) {
            listener = l;
        }

        private final Runnable longPressRunnable = new Runnable() {
            @Override
            public void run() {
                if (!gestureActive || swipeMode || longFired) return;
                long dur = svc == null ? 0 : svc.duration();
                if (dur <= 0) return;
                longFired = true;
                scrubMode = true;
                scrubStartPos = svc.position();
                scrubTarget = scrubStartPos;
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                if (listener != null) listener.onScrubStart();
                if (listener != null) listener.onScrubPreview(scrubTarget);
            }
        };

        @Override
        public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                downX = ev.getX();
                downY = ev.getY();
                swipeMode = false;
                scrubMode = false;
                longFired = false;
                longPressedOnce = false;
                gestureActive = true;
                removeCallbacks(longPressRunnable);
                postDelayed(longPressRunnable, 320);
                return false;
            }
            if (action == android.view.MotionEvent.ACTION_MOVE) {
                if (!gestureActive) return false;
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (scrubMode) return true;
                if (!swipeMode && Math.abs(dx) > touchSlop * 2 && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    swipeMode = true;
                    removeCallbacks(longPressRunnable);
                    return true;
                }
                if (Math.abs(dy) > touchSlop * 3 && Math.abs(dy) > Math.abs(dx)) {
                    gestureActive = false;
                    removeCallbacks(longPressRunnable);
                }
                return false;
            }
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                boolean take = scrubMode || swipeMode;
                if (!take) {
                    gestureActive = false;
                    removeCallbacks(longPressRunnable);
                }
                return take;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                downX = ev.getX();
                return true;
            }
            if (action == android.view.MotionEvent.ACTION_MOVE) {
                if (scrubMode) {
                    long dur = svc == null ? 0 : svc.duration();
                    if (dur <= 0) return true;
                    int usable = Math.max(d(120), getWidth() - d(44));
                    float dx = ev.getX() - downX;
                    long delta = (long) ((double) dx / usable * dur);
                    scrubTarget = Math.max(0, Math.min(dur, scrubStartPos + delta));
                    if (listener != null) listener.onScrubPreview(scrubTarget);
                }
                return true;
            }
            if (action == android.view.MotionEvent.ACTION_UP) {
                removeCallbacks(longPressRunnable);
                gestureActive = false;
                long dur = svc == null ? 0 : svc.duration();
                if (scrubMode && dur > 0) {
                    scrubMode = false;
                    if (listener != null) listener.onSeek(scrubTarget, true);
                    return true;
                }
                if (swipeMode && dur > 0) {
                    float dx = ev.getX() - downX;
                    swipeMode = false;
                    long cur = svc.position();
                    long delta = dx > 0 ? 10000L : -10000L;
                    long target = Math.max(0, Math.min(dur, cur + delta));
                    if (listener != null) listener.onSeek(target, false);
                    return true;
                }
                return true;
            }
            if (action == android.view.MotionEvent.ACTION_CANCEL) {
                removeCallbacks(longPressRunnable);
                gestureActive = false;
                swipeMode = false;
                scrubMode = false;
                return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    // ==================== 歌曲列表适配器 ====================

    private final class ViewHolder {
        Song song;
        ImageView cover;
        TextView title;
        TextView badge;
        TextView br;
        TextView sub;
        TextView dur;
        IconView heart;
        FrameLayout matchBox;
        android.widget.ProgressBar matchSpinner;
        FrameLayout matchCircle;
        IconView matchIcon;
        int lastMatchSig = -1;
    }

    private final class SongAdapter extends BaseAdapter {
        private List<Song> data = new ArrayList<>();

        void setData(List<Song> list) {
            data = new ArrayList<>(list);
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return data.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder h;
            int rowH = (int) U.clamp(sh() / 12.5f, d(64), d(84));
            int coverSize = (int) (rowH * 0.70f);
            // 第二十轮：封面左边缘与顶部横条可见左边缘对齐（顶栏视图左偏移 barSide + 阴影内缩 4dp）
            final int padH = (int) U.clamp(sw() * 0.007f, d(8), d(14)) + d(4);
            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(padH, 0, padH, 0);
                h = new ViewHolder();
                h.cover = new ImageView(MainActivity.this);
                h.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.cover.setBackground(U.roundBg(U.mix(th.card, th.accent, 0.18f), d(8)));
                U.roundClip(h.cover, d(8));
                row.addView(h.cover, new LinearLayout.LayoutParams(coverSize, coverSize));
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, W, 1);
                clp.leftMargin = d(12);
                row.addView(col, clp);
                h.title = tv("", 15f, th.text, false);
                h.title.setSingleLine(true);
                U.marquee(h.title);
                col.addView(h.title);
                LinearLayout subRow = new LinearLayout(MainActivity.this);
                subRow.setOrientation(LinearLayout.HORIZONTAL);
                subRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
                slp.topMargin = d(4);
                h.badge = tv("MP3", 9.5f, th.accent, true);
                h.badge.setPadding(d(5), d(1), d(5), d(1));
                subRow.addView(h.badge);
                h.br = tv("", 9.5f, th.accent, true);
                h.br.setSingleLine(true);
                h.br.setPadding(d(5), d(1), d(5), d(1));
                LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(W, W);
                brlp.leftMargin = d(5);
                subRow.addView(h.br, brlp);
                h.sub = tv("", 11.5f, th.sub, false);
                h.sub.setSingleLine(true);
                U.marquee(h.sub);
                LinearLayout.LayoutParams sulp = new LinearLayout.LayoutParams(0, W, 1);
                sulp.leftMargin = d(6);
                subRow.addView(h.sub, sulp);
                col.addView(subRow, slp);
                // 右侧「匹配状态 + 收藏 + 时长」靠右对齐，时长右边缘与右上角方格图标右边缘对齐
                LinearLayout tail = new LinearLayout(MainActivity.this);
                tail.setOrientation(LinearLayout.HORIZONTAL);
                tail.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
                // 匹配图标：收藏左侧，匹配中转圈，成功绿圈√，失败灰圈×
                h.matchBox = new FrameLayout(MainActivity.this);
                LinearLayout.LayoutParams mblp = new LinearLayout.LayoutParams(d(30), d(30));
                mblp.rightMargin = d(2);
                tail.addView(h.matchBox, mblp);
                h.matchSpinner = new android.widget.ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleSmall);
                h.matchSpinner.setIndeterminate(true);
                try {
                    h.matchSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(th.accent));
                } catch (Throwable ignored) {
                }
                FrameLayout.LayoutParams splp = new FrameLayout.LayoutParams(d(20), d(20));
                splp.gravity = Gravity.CENTER;
                h.matchBox.addView(h.matchSpinner, splp);
                h.matchCircle = new FrameLayout(MainActivity.this);
                FrameLayout.LayoutParams mclp = new FrameLayout.LayoutParams(d(20), d(20));
                mclp.gravity = Gravity.CENTER;
                h.matchBox.addView(h.matchCircle, mclp);
                h.matchIcon = new IconView(MainActivity.this, Icons.CHECK, 0xFFFFFFFF);
                int mip = d(4);
                FrameLayout.LayoutParams milp = new FrameLayout.LayoutParams(M, M);
                milp.setMargins(mip, mip, mip, mip);
                h.matchCircle.addView(h.matchIcon, milp);
                // 时长左侧红心：未收藏空心描边，收藏后红色实心
                h.heart = new IconView(MainActivity.this, Icons.HEART, U.alpha(th.text, 140));
                // 第三十二轮：收藏心形缩小到与匹配成功绿勾（22dp 圆形）视觉同高
                LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(d(24), d(24));
                hrlp.rightMargin = d(1);
                tail.addView(h.heart, hrlp);
                // 第三十二轮：主列表与二级列表时长字号统一为 14sp，与心形/绿勾视觉等高
                h.dur = tv("", 14f, U.alpha(th.text, 110), false);
                h.dur.setSingleLine(true);
                h.dur.setIncludeFontPadding(false);
                h.dur.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(W, W);
                dlp.leftMargin = d(3);
                tail.addView(h.dur, dlp);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(W, d(42));
                row.addView(tail, tlp);
                row.setLayoutParams(new ListView.LayoutParams(M, rowH));
                final View pressRow = row;
                row.setOnTouchListener(new View.OnTouchListener() {
                    @Override
                    public boolean onTouch(View v, MotionEvent ev) {
                        int act = ev.getActionMasked();
                        if (act == MotionEvent.ACTION_DOWN) pressRow.setPressed(true);
                        else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) pressRow.setPressed(false);
                        return false;
                    }
                });
                row.setTag(h);
                convertView = row;
            } else {
                h = (ViewHolder) convertView.getTag();
            }
            Song s = data.get(position);
            h.song = s;
            boolean matchFailed = s.needsMatch() && s.matchState == Song.MATCH_FAILED;
            boolean matching = s.needsMatch() && s.matchState == Song.MATCHING;
            convertView.setAlpha(matchFailed ? 0.55f : 1f);
            if (s.needsMatch()) {
                bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
            } else {
                h.matchBox.setVisibility(View.GONE);
            }
            h.title.setText(s.titleText());
            boolean isCur = svc != null && svc.currentSong() != null && svc.currentSong().id == s.id;
            h.lastMatchSig = detailMatchSig(s, isCur);
            h.title.setTextColor(matchFailed ? U.alpha(th.text, 90) : (isCur ? th.accent : th.text));
            h.badge.setText(s.format());
            String brText = s.bitrateText();
            h.br.setText(brText);
            h.br.setVisibility(brText.isEmpty() ? View.GONE : View.VISIBLE);
            if (!brText.isEmpty()) {
                // 码率与格式标签保持一致：主题色文字 + 圆角边框 + 半透明底
                h.br.setTextColor(th.accent);
                h.br.setBackground(U.roundBg(th.chipBg, d(4), th.chipStroke, 1));
                h.br.setPadding(d(5), d(1), d(5), d(1));
            }
            final boolean favNow = FavStore.isFav(MainActivity.this, s);
            boolean rowChecked = selectingLocal && selectedLocalKeys.contains(localSongKey(s));
            convertView.setBackground(songRowBackground(rowChecked));
            // setBackground 会把 View 的 padding 重置为背景自带的 padding（此处为 0），必须重新设置左右留白
            convertView.setPadding(padH, 0, padH, 0);
            if (selectingLocal) {
                boolean checked = rowChecked;
                h.heart.setIcon(checked ? Icons.CHECK : Icons.RING);
                h.heart.setIconColor(checked ? th.accent : U.alpha(th.text, 120));
            } else {
                h.heart.setIcon(favNow ? Icons.HEART_FILL : Icons.HEART);
                h.heart.setIconColor(favNow ? U.HEART_RED : U.alpha(th.text, 140));
            }
            h.heart.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectingLocal) {
                        toggleLocalSelection(s);
                        return;
                    }
                    boolean added = FavStore.toggle(MainActivity.this, s);
                    h.heart.setIcon(added ? Icons.HEART_FILL : Icons.HEART);
                    h.heart.setIconColor(added ? U.HEART_RED : U.alpha(th.text, 140));
                    U.toast(MainActivity.this, added ? "已收藏" : "已取消收藏");
                    if ("fav".equals(page)) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                applyCurrentList();
                            }
                        });
                    }
                }
            });
            if (s.online) {
                h.badge.setTextColor(th.accent);
                h.badge.setBackground(U.roundBg(th.chipBg, d(4), th.chipStroke, 1));
                h.sub.setText(s.artistText() + (s.albumText() == null || "未知专辑".equals(s.albumText()) ? "" : " · " + s.albumText()) + "  ·  " + (s.source == null ? "在线" : s.source)
                        + (matchFailed ? "  ·  匹配失败，点击重试" : (matching ? "  ·  匹配中…" : "")));
                h.dur.setText(s.durationMs > 0 ? U.mmss(s.durationMs) : "在线");
                h.dur.setTextSize(14f);
                h.dur.setTextColor(U.alpha(th.text, 130));
                h.dur.setBackground(null);
                h.dur.setPadding(0, 0, 0, 0);
                h.dur.setClickable(false);
                h.dur.setOnClickListener(null);
            } else {
                if (s.lossless()) {
                    h.badge.setTextColor(0xFFD9962B);
                    h.badge.setBackground(U.roundBg(0x22FFB020, d(4), 0x55FFB020, 1));
                } else {
                    h.badge.setTextColor(th.accent);
                    h.badge.setBackground(U.roundBg(th.chipBg, d(4), th.chipStroke, 1));
                }
                h.sub.setText(s.artistText() + " · " + s.albumText());
                h.dur.setText(U.mmss(s.durationMs));
                h.dur.setTextSize(14f); // 与心形/匹配圈保持等高（第三十三轮统一 14sp）
                h.dur.setTextColor(U.alpha(th.text, 130));
                h.dur.setBackground(null);
                h.dur.setPadding(0, 0, 0, 0);
                h.dur.setClickable(false);
                h.dur.setOnClickListener(null);
            }
            // 第二十九轮：同一首歌复用 ViewHolder 时绝不清空已有封面，也不重复触发加载，避免匹配过程中封面乱闪
            Bitmap bm = CoverLoader.peek(s.id);
            boolean sameCover = h.cover.getTag() != null && h.cover.getTag().equals(s.id);
            if (bm != null) {
                h.cover.setImageBitmap(bm);
                h.cover.setTag(s.id);
            } else if (!sameCover) {
                h.cover.setTag(s.id);
                h.cover.setImageDrawable(null);
                final ImageView cov = h.cover;
                CoverLoader.loadAsync(MainActivity.this, s, new CoverLoader.Callback() {
                    @Override
                    public void onCover(Song song, Bitmap b) {
                        if (b != null && Long.valueOf(song.id).equals(cov.getTag())) cov.setImageBitmap(b);
                    }
                });
            }
            return convertView;
        }
    }

    /** 列表 / 方格：边缘橡皮筋回弹 + 顶部下拉刷新。 */
    private final class PullBounce implements View.OnTouchListener {
        private final AbsListView lv;
        private final int slop, maxPull, threshold;
        private float downY;
        private boolean tracking, dragging, fromTop;
        private boolean refreshing, animating;

        PullBounce(AbsListView lv) {
            this.lv = lv;
            slop = ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
            maxPull = Math.round(refreshHeaderH * 2.05f);
            threshold = Math.round(refreshHeaderH * 0.92f);
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (animating) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = e.getY();
                    tracking = !refreshing;
                    dragging = false;
                    fromTop = false;
                    break;
                case MotionEvent.ACTION_MOVE: {
                    if (!tracking) break;
                    float dy = e.getY() - downY;
                    if (!dragging) {
                        if (Math.abs(dy) <= slop) break;
                        if (dy > 0 && !lv.canScrollVertically(-1)) {
                            dragging = true;
                            fromTop = true;
                        } else if (dy < 0 && !lv.canScrollVertically(1)) {
                            dragging = true;
                            fromTop = false;
                        } else {
                            tracking = false;
                            break;
                        }
                    }
                    if (fromTop) {
                        float off = damp(dy, maxPull);
                        lv.setTranslationY(off);
                        refreshHeader.setVisibility(View.VISIBLE);
                        refreshHeader.setTranslationY(off - refreshHeaderH);
                        refreshHeader.setAlpha(U.clamp(off / refreshHeaderH, 0f, 1f));
                        refreshHeader.setText(off >= threshold ? "松手刷新列表" : "下拉刷新列表");
                    } else {
                        lv.setTranslationY(-damp(-dy, maxPull * 0.62f));
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!tracking) break;
                    tracking = false;
                    boolean wasDragging = dragging;
                    boolean top = fromTop;
                    dragging = false;
                    if (!wasDragging) break;
                    float off = lv.getTranslationY();
                    if (top && e.getActionMasked() == MotionEvent.ACTION_UP && off >= threshold) {
                        startRefresh();
                    } else {
                        springBack(top);
                    }
                    break;
                }
            }
            return false;
        }

        /** 橡胶阻尼：越拉越沉，有上限。 */
        private float damp(float d, float max) {
            if (d <= 0) return 0f;
            return max * (1f - 1f / (d / max * 0.55f + 1f));
        }

        private void springBack(boolean top) {
            animating = true;
            lv.animate().translationY(0f).setDuration(420)
                    .setInterpolator(new OvershootInterpolator(1.1f))
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            animating = false;
                        }
                    }).start();
            if (top && refreshHeader != null) {
                refreshHeader.animate().translationY(-refreshHeaderH).alpha(0f).setDuration(220).start();
            }
        }

        private void startRefresh() {
            refreshing = true;
            animating = true;
            refreshHeader.setText("正在刷新列表…");
            lv.animate().translationY(refreshHeaderH).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            animating = false;
                            if (scanning || !hasAudioPerm()) {
                                finishRefresh();
                            } else {
                                scanAsync(false);
                            }
                        }
                    }).start();
            refreshHeader.animate().translationY(0f).alpha(1f).setDuration(160).start();
        }

        void finishRefresh() {
            if (!refreshing) return;
            refreshing = false;
            animating = true;
            lv.animate().translationY(0f).setDuration(300)
                    .setInterpolator(new OvershootInterpolator(1.05f))
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            animating = false;
                        }
                    }).start();
            if (refreshHeader != null) {
                refreshHeader.animate().translationY(-refreshHeaderH).alpha(0f).setDuration(200).start();
            }
        }
    }

    private interface ChartRefreshOnRefresh {
        void onRefresh();
    }

    private final class ChartRefreshView extends ScrollView {
        private LinearLayout inner;
        private TextView tip;
        private int startY, pull, maxPull, trigger;
        private boolean pulling, refreshing;
        private ChartRefreshOnRefresh cb;

        ChartRefreshView(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setFillViewport(true);
            maxPull = d(72);
            trigger = d(46);
        }

        void setPageMode(boolean pageMode) {
        }

        void setContent(View content, ChartRefreshOnRefresh listener) {
            cb = listener;
            removeAllViews();
            inner = new LinearLayout(getContext());
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setLayoutParams(new LayoutParams(M, W));
            tip = tv("", 12f, th.sub, true);
            tip.setGravity(Gravity.CENTER);
            tip.setAlpha(0f);
            inner.addView(tip, new LinearLayout.LayoutParams(M, 0));
            inner.addView(content, new LinearLayout.LayoutParams(M, W));
            addView(inner, new LayoutParams(M, W));
        }

        private void setTipHeight(int h) {
            if (tip == null) return;
            ViewGroup.LayoutParams lp = tip.getLayoutParams();
            if (lp.height != h) {
                lp.height = h;
                tip.setLayoutParams(lp);
            }
        }

        void finishRefresh() {
            refreshing = false;
            pulling = false;
            pull = 0;
            setTipHeight(0);
            if (tip != null) tip.setText("");
            // 刷新指示条收起后回到列表顶部，避免操作按钮被顶栏遮住
            scrollTo(0, 0);
        }

        private void startRefresh() {
            refreshing = true;
            setTipHeight(d(38));
            if (tip != null) {
                tip.setAlpha(1f);
                tip.setText("正在刷新榜单…");
            }
            scrollTo(0, 0);
            if (cb != null) cb.onRefresh();
            else finishRefresh();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                startY = (int) ev.getY();
                pulling = false;
                super.onInterceptTouchEvent(ev);
                return false;
            }
            if (act == MotionEvent.ACTION_MOVE && !refreshing && !pulling
                    && getScrollY() <= 0 && !canScrollVertically(-1)) {
                int dy = (int) ev.getY() - startY;
                if (dy > d(8)) {
                    pulling = true;
                    pull = 0;
                    return true;
                }
            }
            // 其余情况交给 ScrollView 自己处理：否则不会进入拖动滚动状态，列表无法上下滑动
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                startY = (int) ev.getY();
                return super.onTouchEvent(ev);
            }
            if (act == MotionEvent.ACTION_MOVE && pulling) {
                int dy = Math.max(0, (int) ev.getY() - startY - d(8));
                pull = Math.min(maxPull, dy);
                setTipHeight((int) (pull * 0.72f));
                if (tip != null) {
                    tip.setAlpha(0.35f + 0.65f * Math.min(1f, pull / (float) trigger));
                    tip.setText(pull >= trigger ? "松开刷新榜单" : "下拉刷新榜单");
                }
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (pulling) {
                    pulling = false;
                    if (act == MotionEvent.ACTION_UP && pull >= trigger) {
                        startRefresh();
                    } else {
                        finishRefresh();
                    }
                    pull = 0;
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }
    }

    private static final class GridHolder {
        Song song;
        LinearLayout col;
        FrameLayout coverBox;
        ImageView cover;
        FrameLayout heartBox;
        IconView heart;
        FrameLayout matchBox;
        ProgressBar matchSpinner;
        FrameLayout matchCircle;
        IconView matchIcon;
        int lastMatchSig = -1;
        TextView title, artist, meta;
    }

    /** 方格视图适配器：方形封面 + 歌名 + 歌手（复用行视图 + 封面缓存）。 */
    private final class GridAdapter extends BaseAdapter {
        private List<Song> data = new ArrayList<>();

        void setData(List<Song> list) {
            data = new ArrayList<>(list);
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return data.get(position).id;
        }

        private int itemWidth() {
            int gw = gridView != null ? gridView.getWidth() : 0;
            if (gw <= 0 && gridView != null) gw = gridView.getMeasuredWidth();
            if (gw <= 0) gw = sw();
            int cols = gridCols();
            int pad = gridView != null ? gridView.getPaddingLeft() + gridView.getPaddingRight() : d(18);
            int gap = gridView != null ? gridView.getHorizontalSpacing() * (cols - 1) : d(40);
            int w = (gw - pad - gap) / cols;
            return Math.max(d(40), w - d(4));
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final Song s = data.get(position);
            int w = itemWidth();
            GridHolder h;
            if (convertView == null || !(convertView.getTag() instanceof GridHolder)) {
                h = new GridHolder();
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(d(2), 0, d(2), d(2));
                h.col = col;

                h.coverBox = new FrameLayout(MainActivity.this);
                h.cover = new ImageView(MainActivity.this);
                h.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.cover.setBackground(U.roundBg(U.mix(th.card, th.accent, 0.18f), d(12)));
                U.roundClip(h.cover, d(12));
                h.coverBox.addView(h.cover, new FrameLayout.LayoutParams(w, w));

                // 右下角红心：未收藏空心白色描边，收藏后红色实心（深色半透明圆底保证在任意封面上清晰可见）
                h.heartBox = new FrameLayout(MainActivity.this);
                h.heartBox.setBackground(U.oval(0x73000000, 0, 0, 0));
                h.heart = new IconView(MainActivity.this, Icons.HEART, 0xFFFFFFFF);
                FrameLayout.LayoutParams hip = new FrameLayout.LayoutParams(d(18), d(18));
                hip.gravity = Gravity.CENTER;
                h.heartBox.addView(h.heart, hip);
                FrameLayout.LayoutParams hblp = new FrameLayout.LayoutParams(d(28), d(28));
                hblp.gravity = Gravity.END | Gravity.BOTTOM;
                hblp.rightMargin = d(7);
                hblp.bottomMargin = d(7);
                h.coverBox.addView(h.heartBox, hblp);

                // 第三十四轮：封面左上角：格式 + 码率（右下角留给收藏红心）
                h.meta = tv("", 10f, 0xFFFFFFFF, true);
                h.meta.setGravity(Gravity.CENTER);
                h.meta.setSingleLine(true);
                h.meta.setPadding(d(8), 0, d(8), 0);
                h.meta.setBackground(U.roundBg(0x73000000, d(14)));
                FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(W, d(28));
                mlp.gravity = Gravity.TOP | Gravity.START;
                mlp.leftMargin = d(7);
                mlp.topMargin = d(7);
                h.coverBox.addView(h.meta, mlp);

                // 第三十四轮：封面左下角：匹配状态（匹配中转圈 / 成功绿圈√ / 失败灰圈×）
                // 左下角匹配状态与右下角收藏同款半透明灰底圆（28dp）
                h.matchBox = new FrameLayout(MainActivity.this);
                h.matchBox.setBackground(U.oval(0x73000000, 0, 0, 0));
                FrameLayout.LayoutParams mblp = new FrameLayout.LayoutParams(d(28), d(28));
                mblp.gravity = Gravity.BOTTOM | Gravity.START;
                mblp.leftMargin = d(7);
                mblp.bottomMargin = d(7);
                h.coverBox.addView(h.matchBox, mblp);
                h.matchBox.setVisibility(View.GONE);
                h.matchSpinner = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleSmall);
                h.matchSpinner.setIndeterminate(true);
                try {
                    h.matchSpinner.setIndeterminateTintList(ColorStateList.valueOf(th.accent));
                } catch (Throwable ignored) {
                }
                FrameLayout.LayoutParams gsplp = new FrameLayout.LayoutParams(d(20), d(20));
                gsplp.gravity = Gravity.CENTER;
                h.matchBox.addView(h.matchSpinner, gsplp);
                h.matchCircle = new FrameLayout(MainActivity.this);
                FrameLayout.LayoutParams gmclp = new FrameLayout.LayoutParams(d(20), d(20));
                gmclp.gravity = Gravity.CENTER;
                h.matchBox.addView(h.matchCircle, gmclp);
                h.matchIcon = new IconView(MainActivity.this, Icons.CHECK, 0xFFFFFFFF);
                int gmip = d(4);
                FrameLayout.LayoutParams gmilp = new FrameLayout.LayoutParams(M, M);
                gmilp.setMargins(gmip, gmip, gmip, gmip);
                h.matchCircle.addView(h.matchIcon, gmilp);
                col.addView(h.coverBox, new LinearLayout.LayoutParams(w, w));

                h.title = tv("", 13.5f, th.text, false);
                h.title.setSingleLine(true);
                U.marquee(h.title);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(w, W);
                tlp.topMargin = d(6);
                col.addView(h.title, tlp);

                h.artist = tv("", 11f, th.sub, false);
                h.artist.setSingleLine(true);
                U.marquee(h.artist);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(w, W);
                alp.topMargin = d(2);
                col.addView(h.artist, alp);

                col.setTag(h);
                convertView = col;
            } else {
                h = (GridHolder) convertView.getTag();
            }
            // 自适应尺寸变化时同步封面/文字宽度
            if (h.coverBox.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) h.coverBox.getLayoutParams();
                if (lp.width != w) {
                    lp.width = w;
                    lp.height = w;
                    if (h.cover.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                        FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) h.cover.getLayoutParams();
                        clp.width = w;
                        clp.height = w;
                        h.cover.setLayoutParams(clp);
                    }
                    h.title.getLayoutParams().width = w;
                    h.artist.getLayoutParams().width = w;
                    h.coverBox.requestLayout();
                }
            }

            h.title.setText(s.titleText());
            h.artist.setText(s.artistText());
            String meta = s.format();
            String br = s.bitrateText();
            if (!br.isEmpty()) meta = meta + " · " + br;
            h.meta.setText(meta);
            final boolean favNow = FavStore.isFav(MainActivity.this, s);
            if (selectingLocal) {
                boolean checked = selectedLocalKeys.contains(localSongKey(s));
                h.heart.setIcon(checked ? Icons.CHECK : Icons.RING);
                h.heart.setIconColor(checked ? 0xFFFFFFFF : 0xFFE8EEF9);
                h.heartBox.setBackground(U.oval(checked ? th.accent : 0x73000000, 0, checked ? 0xFFFFFFFF : 0, checked ? 1.5f : 0));
            } else {
                h.heart.setIcon(favNow ? Icons.HEART_FILL : Icons.HEART);
                h.heart.setIconColor(favNow ? U.HEART_RED : 0xFFFFFFFF);
                h.heartBox.setBackground(U.oval(0x73000000, 0, 0, 0));
            }
            h.heartBox.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectingLocal) {
                        toggleLocalSelection(s);
                        return;
                    }
                    boolean added = FavStore.toggle(MainActivity.this, s);
                    h.heart.setIcon(added ? Icons.HEART_FILL : Icons.HEART);
                    h.heart.setIconColor(added ? U.HEART_RED : 0xFFFFFFFF);
                    U.toast(MainActivity.this, added ? "已收藏" : "已取消收藏");
                    if ("fav".equals(page)) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                applyCurrentList();
                            }
                        });
                    }
                }
            });
            boolean isCur = svc != null && svc.currentSong() != null && svc.currentSong().id == s.id;
            boolean gFail = s.needsMatch() && s.matchState == Song.MATCH_FAILED;
            if (s.needsMatch()) bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
            else h.matchBox.setVisibility(View.GONE);
            h.lastMatchSig = detailMatchSig(s, isCur);
            convertView.setAlpha(gFail ? 0.55f : 1f);
            h.title.setTextColor(gFail ? U.alpha(th.text, 90) : (isCur ? th.accent : th.text));

            // 第二十九轮：同一首歌不清空、不重复加载封面，避免匹配时封面乱闪
            h.song = s;
            Bitmap bm = CoverLoader.peek(s.id);
            boolean sameCover = h.cover.getTag() != null && h.cover.getTag().equals(s.id);
            if (bm != null) {
                h.cover.setImageBitmap(bm);
                h.cover.setTag(s.id);
            } else if (!sameCover) {
                h.cover.setTag(s.id);
                h.cover.setImageDrawable(null);
                final ImageView cv = h.cover;
                CoverLoader.loadAsync(MainActivity.this, s, new CoverLoader.Callback() {
                    @Override
                    public void onCover(Song song, Bitmap b) {
                        if (b != null && Long.valueOf(song.id).equals(cv.getTag())) cv.setImageBitmap(b);
                    }
                });
            }
            return convertView;
        }
    }
}