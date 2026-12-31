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
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import org.json.JSONArray;
import org.json.JSONObject;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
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
import android.text.TextUtils;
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
import java.io.File;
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
    private FrameLayout allSongsBtn;
    // 第六十四轮：本地·文件夹页右上角 手动添加文件夹 / 新建文件夹 圆钮
    private FrameLayout addFolderBtn, newFolderBtn;
    // 第六十三轮：本地文件夹复制剪贴板（长按文件夹「复制所有歌曲」→ 其他文件夹长按「粘贴所有歌曲」）
    private final List<String> copiedFolderPaths = new ArrayList<>();
    private String copiedFolderDir = "";
    // 第四十六轮：本地二级页（文件夹/分类内页）歌曲页支持普通/方格切换、格式码率大小、勾选删除
    private boolean localCatListView = false;
    private List<Song> localCatSongs = null;
    private final List<Runnable> localCatSelUpdaters = new ArrayList<>();
    private final List<FrameLayout> localCatBtns = new ArrayList<>();
    private TextView topTitle, topSub, searchCancel;
    private EditText searchEdit;
    private View menuBtn;
    private View topBackBtn;
    private FrameLayout viewToggleSlot;
    private FrameLayout listSortBtn;
    private IconView listSortIcon;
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
    /** 第五十四轮：选择模式下圆形勾选按钮右侧的「全选 / 取消全选」图形按钮（本地/分类内页、收藏页各一个）。 */
    private FrameLayout localSelectAllBtn, favSelectAllBtn;
    private IconView localSelectAllIcon, favSelectAllIcon;
    private boolean selectingLocal = false;
    private final java.util.HashSet<String> selectedLocalKeys = new java.util.HashSet<>();
    private FrameLayout decryptBtn;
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
    private String suggestPlQuery = "";
    private List<LxApi.Pl> suggestPlResults = new ArrayList<>();
    private boolean suggestCollapsed = true;
    private IconView suggestToggleIcon;
    private static final String SEARCH_HISTORY_PREF = "fm_search_history";
    private static final int SEARCH_HISTORY_MAX = 12;
    private final Runnable historyDebounce = new Runnable() {
        @Override
        public void run() {
            String q = query == null ? "" : query.trim();
            if (searching && !q.isEmpty()) saveSearchHistory(q);
        }
    };

    private List<String> loadSearchHistory() {
        List<String> out = new ArrayList<>();
        try {
            String raw = getSharedPreferences(SEARCH_HISTORY_PREF, MODE_PRIVATE).getString("items", "");
            if (raw != null && !raw.isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length() && out.size() < SEARCH_HISTORY_MAX; i++) {
                    String v = arr.optString(i, "");
                    if (v != null && !v.trim().isEmpty() && !out.contains(v.trim())) out.add(v.trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private void saveSearchHistory(String q) {
        if (q == null) return;
        String v = q.trim();
        if (v.isEmpty()) return;
        List<String> list = loadSearchHistory();
        list.remove(v);
        list.add(0, v);
        while (list.size() > SEARCH_HISTORY_MAX) list.remove(list.size() - 1);
        try {
            JSONArray arr = new JSONArray();
            for (String s : list) arr.put(s);
            getSharedPreferences(SEARCH_HISTORY_PREF, MODE_PRIVATE).edit().putString("items", arr.toString()).apply();
        } catch (Throwable ignored) {
        }
    }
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
    /** 第八十五轮：榜单内存+磁盘二级缓存（与歌单广场一致，跨启动先展示旧榜单再后台刷新）。 */
    private final java.util.HashMap<String, Long> chartCacheAt = new java.util.HashMap<>();
    private final java.util.HashMap<String, Long> chartRefreshTried = new java.util.HashMap<>();
    private String chartRefreshKey = null;
    private static final long CHART_CACHE_TTL = 5 * 60 * 1000L;
    private android.content.SharedPreferences chartMetaPrefs = null;
    private final java.util.HashMap<String, String> chartCoverCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, ImageView> chartCoverViews = new java.util.HashMap<>();
    private final java.util.HashSet<String> chartCoverLoading = new java.util.HashSet<>();
    // 第六十五轮：榜单方格封面/数量降到 2 线程 / 1 线程，避免同时几十个整榜请求打满车机 CPU
    private final ExecutorService chartCoverPool = Executors.newFixedThreadPool(2);
    private final java.util.HashMap<String, Integer> chartCountCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, TextView> chartCountViews = new java.util.HashMap<>();
    private final java.util.HashSet<String> chartCountLoading = new java.util.HashSet<>();
    private final ExecutorService chartCountPool = Executors.newSingleThreadExecutor();
    /** 第六十五轮：榜单方格任务代次，离开榜单页/进入榜单详情时递增，旧任务结果全部丢弃。 */
    private int chartTaskGen = 0;
    private ChartRefreshView chartRefresh;
    /** 第八十四轮：平台歌单广场下拉刷新视图与当前刷新请求 key。 */
    private ChartRefreshView playlistRefresh;
    private String playlistRefreshKey = null;
    private LinearLayout chartListContainer;
    private String chartRenderedKey;
    private int chartRenderedSize = -1;
    /** 第六十五轮：榜单/歌单二级列表分批渲染代次（每批 12 行，滑到底再追加，避免主线程一次建上千行）。 */
    private static final int DETAIL_BATCH = 30;
    private int detailPagerGen = 0;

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
    /** 第八十三轮：歌单广场按「平台#页码」缓存 + 独立加载态，避免慢请求被误判为“暂未加载”，也避免切平台/翻页互相卡住。 */
    private final java.util.HashMap<String, List<LxApi.Pl>> lxPlCache = new java.util.HashMap<>();
    private final java.util.HashMap<String, Long> lxPlCacheAt = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> lxPlPage = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> lxPlCachePage = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> lxPlKnownMax = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> lxPlPageSize = new java.util.HashMap<>();
    private final java.util.HashSet<String> lxPlLoadingKeys = new java.util.HashSet<>();
    private final java.util.HashSet<String> lxPlFailedKeys = new java.util.HashSet<>();
    private final java.util.HashMap<String, Long> lxPlRefreshTried = new java.util.HashMap<>();
    private static final long LX_PL_CACHE_TTL = 5 * 60 * 1000L;
    private final java.util.HashMap<String, List<Song>> lxDailyCache = new java.util.HashMap<>();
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
    /** 第六十四轮：竖屏抽屉侧栏单独使用高不透明度玻璃底（横屏侧栏仍在 glassDrawables 里随滑条变化），避免被遮罩压暗看不清。 */
    private FlowDrawable drawerGlass;
    private final Map<String, DrawerItem> menuItems = new HashMap<>();

    // list
    private final List<Song> shown = new ArrayList<>();
    private SongAdapter adapter;
    private GridAdapter gridAdapter;
    private final Map<Long, String> initialCache = new HashMap<>();
    private String page = "home";
    private String pageBeforeSearch = "local";
    private String query = "";
    // 第六十二轮：设置页重建时保留滚动位置；从「无可用音源」弹窗跳转时定位到「在线音源」区域
    private ScrollView settingsScrollRef;
    private int settingsScrollY = 0;
    /** 第六十四轮：设置页当前分组容器（同一分组下的行共用一张大圆角卡片背景，行间细分隔线）。 */
    private LinearLayout settingsGroup;
    private int settingsGroupRows = 0;
    private boolean settingsJumpToSources = false;
    private static final int REQ_SOURCE_FILE = 0x5A31;
    private static final int REQ_MF_FILE = 0x5A32;
    private static final int REQ_DIR_DOWNLOAD = 0x5A33;
    private static final int REQ_DIR_SCAN = 0x5A34;
    private AppDialog protocolDialog;
    private AppDialog mfLoginDialog;
    private volatile boolean mfLoginPolling = false;
    private volatile int mfLoginGen = 0;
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
        MusicFreeManager.attach(this, prefs);
        Zh.setEnabled(prefs.t2s());
        ReadyStore.attach(this);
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
        // 第一轮：首次启动先让用户选择默认音源协议（LX / MusicFree），之后可在设置里随时切换
        if (prefs.sourceProtocol() == Prefs.PROTOCOL_UNSET) showProtocolChooser(true);
        // 软件启动默认：主界面 / 歌单 / 榜单 / 本地 / 播放页面
        String start = prefs.startPage();
        if ("player".equals(start)) {
            page = "home";
            selectPage("home", false);
        } else {
            selectPage(start, false);
        }
        if (!hasAudioPerm()) {
            // 第八十二轮：修复 TS10S（Android 12）启动崩溃——系统已默认授予存储权限但未给
            // 「所有文件访问权限」时，neededPerms() 为空数组，直接 requestPermissions([]) 会抛
            // IllegalArgumentException: permission cannot be null or empty。空数组改去引导所有文件权限。
            if (Build.VERSION.SDK_INT >= 23) {
                String[] need = neededPerms();
                if (need != null && need.length > 0) {
                    requestPermissions(need, REQ_PERM);
                } else if (Build.VERSION.SDK_INT >= 30 && !hasAllFilesAccess()) {
                    requestAllFilesAccess();
                } else {
                    scanAsync();
                }
            }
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

    // ==================== 第一轮：音源协议选择（LX / MusicFree） ====================

    private View buildProtocolCard(final String title, final String subtitle, final boolean selectedNow, final Runnable onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(d(16), d(14), d(16), d(14));
        card.setClickable(true);
        card.setBackground(U.roundBg(selectedNow ? U.alpha(th.accent, th.dark ? 36 : 20) : U.alpha(th.card, th.dark ? 230 : 255),
                d(14), selectedNow ? U.alpha(th.accent, 180) : th.cardStroke, selectedNow ? 2 : 1));
        TextView t = tv(title, 15.5f, th.text, true);
        card.addView(t);
        TextView s = tv(subtitle, 12f, th.sub, false);
        s.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(M, W);
        slp.topMargin = d(4);
        card.addView(s, slp);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });
        return card;
    }

    /** 首次启动协议选择（必须二选一）；设置里切换时可取消，已导入的两类音源都不会删除。 */
    private void showProtocolChooser(final boolean firstRun) {
        if (isFinishing()) return;
        if (protocolDialog != null) return;
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(d(2), d(4), d(2), d(2));
        TextView intro = tv(firstRun
                ? "极速音乐底层同时兼容两种音源协议。请先选择一个默认模式：首选 MusicFree 音源（兼容插件与订阅、支持各平台账号扫码登录，榜单/歌单/搜索播放更准）。之后可在「设置 → 在线音源 → 音源协议」随时切换；已导入的两类音源都会保留。"
                : "选择默认音源协议，选择后立即生效；首选 MusicFree 音源。已导入的 LX 音源与 MusicFree 音源都会保留，不会删除。",
                12.5f, th.sub, false);
        intro.setLineSpacing(0f, 1.25f);
        wrap.addView(intro, new LinearLayout.LayoutParams(M, W));
        final int cur = prefs.sourceProtocol();
        View c1 = buildProtocolCard("MusicFree 音源（首选）",
                "首选这个。兼容 MusicFree 插件与订阅，支持 QQ/酷我/酷狗/咪咕/网易云/汽水/B 站账号扫码登录；榜单、歌单、搜索、播放优先走同平台插件，匹配更准。",
                cur == Prefs.PROTOCOL_MF, new Runnable() {
                    @Override
                    public void run() {
                        applyProtocol(Prefs.PROTOCOL_MF);
                    }
                });
        LinearLayout.LayoutParams c1lp = new LinearLayout.LayoutParams(M, W);
        c1lp.topMargin = d(12);
        wrap.addView(c1, c1lp);
        View c2 = buildProtocolCard("LX 音源",
                "兼容现有 LX Music JS 音源脚本与 URL 模板，轻量省资源；只负责解析播放地址，榜单/歌单使用内置抓取。",
                cur == Prefs.PROTOCOL_LX, new Runnable() {
                    @Override
                    public void run() {
                        applyProtocol(Prefs.PROTOCOL_LX);
                    }
                });
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(M, W);
        c2lp.topMargin = d(10);
        wrap.addView(c2, c2lp);
        AppDialog dlg = AppDialog.create(this, th)
                .title(firstRun ? "选择音源协议" : "切换音源协议")
                .wide()
                .cancelable(!firstRun)
                .view(wrap)
                .onDismiss(new Runnable() {
                    @Override
                    public void run() {
                        protocolDialog = null;
                    }
                });
        if (!firstRun) dlg.button("取消", AppDialog.NEUTRAL, null);
        protocolDialog = dlg;
        dlg.show(root);
    }

    private void applyProtocol(int protocol) {
        prefs.setSourceProtocol(protocol);
        if (protocolDialog != null) {
            protocolDialog.dismiss();
            protocolDialog = null;
        }
        SourceApi.resetForProtocolSwitch();
        MusicFreeManager.attach(this, prefs);
        SourceApi.warmup(this, prefs);
        U.toast(this, protocol == Prefs.PROTOCOL_MF ? "已切换为 MusicFree 协议" : "已切换为 LX 音源协议");
        if ("settings".equals(page)) refreshSettingsIfVisible();
    }

    private void buildMfSourceSettings(LinearLayout v) {
        final List<MusicFreeManager.Source> srcs = MusicFreeManager.allSources();
        if (srcs.isEmpty()) {
            TextView none = tv("尚未添加 MusicFree 音源，点击下方「添加 MusicFree 音源」导入插件或订阅。", 12f, th.sub, false);
            none.setPadding(d(16), d(10), d(16), d(6));
            v.addView(none, new LinearLayout.LayoutParams(M, W));
        }
        for (int i = 0; i < srcs.size(); i++) addMfSourceRow(v, srcs.get(i));
        addValueRow(v, "添加 MusicFree 音源",
                "支持插件 .js 链接、订阅 .json 链接（如 MusicFree 插件订阅）、txt 地址列表，或从本地文件导入；本软件不内置任何音源",
                "添加", new Runnable() {
                    @Override
                    public void run() {
                        showMfAddDialog();
                    }
                });
        addSection(v, "云端账号（MusicFree）");
        final List<MusicFreeManager.Source> all = MusicFreeManager.allSources();
        if (all.isEmpty()) {
            TextView none = tv("先在上方添加 MusicFree 音源，再回来扫码登录各平台账号。", 12f, th.sub, false);
            none.setPadding(d(16), d(10), d(16), d(6));
            v.addView(none, new LinearLayout.LayoutParams(M, W));
            return;
        }
        for (int i = 0; i < all.size(); i++) {
            final MusicFreeManager.Source s = all.get(i);
            final boolean logged = MusicFreeManager.hasSavedVars(s.key);
            addValueRow(v, MusicFreeManager.platformLabel(s.platform) + " · 账号管理",
                    "插件：" + s.displayName() + (s.version == null || s.version.isEmpty() ? "" : " v" + s.version)
                            + (logged ? " · 已保存登录凭据，点击打开扫码弹窗（二维码显示已登录），可刷新登录其他账号" : " · 尚未登录，点击直接打开扫码登录弹窗"),
                    logged ? "已登录" : "去登录", new Runnable() {
                        @Override
                        public void run() {
                            showMfAccountDialog(s);
                        }
                    });
        }
    }

    private void addMfSourceRow(LinearLayout parent, final MusicFreeManager.Source s) {
        final LinearLayout row = settingsCard(parent);
        final boolean[] state = {MusicFreeManager.isEnabled(s.key)};
        StringBuilder sub = new StringBuilder();
        sub.append(MusicFreeManager.platformLabel(s.platform));
        if (s.version != null && !s.version.isEmpty()) sub.append(" · v").append(s.version);
        if (s.author != null && !s.author.isEmpty()) sub.append(" · ").append(s.author);
        sub.append("\n").append(state[0] ? "已启用" : "已停用");
        if (s.url != null && !s.url.isEmpty()) sub.append(" · ").append(s.url);
        settingsTextCol(row, s.displayName(), sub.toString());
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
                MusicFreeManager.remove(s);
                SourceApi.resetForProtocolSwitch();
                U.toast(MainActivity.this, "已删除 MusicFree 音源：" + s.displayName());
                refreshSettingsIfVisible();
            }
        });
        row.addView(del);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                state[0] = !state[0];
                MusicFreeManager.setEnabled(s.key, state[0]);
                applyCheckBoxStyle(box, check, state[0]);
                SourceApi.resetForProtocolSwitch();
            }
        });
    }

    private void showMfAddDialog() {
        if (isFinishing()) return;
        final EditText urlIn = new EditText(this);
        urlIn.setSingleLine(true);
        urlIn.setHint("插件 .js / 订阅 .json / txt 地址链接");
        urlIn.setTextColor(th.text);
        urlIn.setHintTextColor(U.alpha(th.sub, 180));
        urlIn.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 14f));
        urlIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlIn.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        urlIn.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(urlIn, new LinearLayout.LayoutParams(M, W));
        // 第八十四轮：MusicFree 添加音源弹窗与 LX 自定义音源保持一致，支持手机扫码填写链接
        final AppDialog[] dlgRef = new AppDialog[1];
        TextView importFileBtn = tv("从本地文件导入（.js / .json / .txt）", 13.2f, th.accent, true);
        importFileBtn.setGravity(Gravity.CENTER);
        importFileBtn.setPadding(d(12), d(10), d(12), d(10));
        importFileBtn.setBackground(U.roundBg(th.chipBg, d(10), th.chipStroke, 1));
        importFileBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                pickMfFile();
            }
        });
        LinearLayout.LayoutParams iflp = new LinearLayout.LayoutParams(M, W);
        iflp.topMargin = d(10);
        wrap.addView(importFileBtn, iflp);
        final LanLinkServer[] srv = new LanLinkServer[1];
        View qrBlock = buildLanQrPanel("mf", new LanLinkServer.Callback() {
            @Override
            public void onLink(final String link) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        urlIn.setText(link);
                        if (dlgRef[0] != null) dlgRef[0].dismiss();
                        submitMfUrl(link);
                    }
                });
            }
        }, srv);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(M, W);
        qlp.topMargin = d(10);
        wrap.addView(qrBlock, qlp);
        AppDialog dlg = AppDialog.create(this, th)
                .title("添加 MusicFree 音源")
                .wide()
                .message("支持 MusicFree 插件 .js 链接、订阅 .json 链接（如 hebijunge 插件订阅）、txt 地址列表；可本地选择文件，或手机扫码填写链接。本软件不内置任何音源。")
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
                        submitMfUrl(urlIn.getText().toString().trim());
                    }
                });
        dlgRef[0] = dlg;
        dlg.show(root);
    }

    private void submitMfUrl(final String url) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            U.toast(this, "请输入以 http:// 或 https:// 开头的插件/订阅地址");
            return;
        }
        U.toast(this, "正在下载并解析 MusicFree 音源…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final MusicFreeManager.ImportResult r = MusicFreeManager.importUrl(getApplicationContext(), url);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        U.toast(MainActivity.this, r.summary());
                        refreshSettingsIfVisible();
                    }
                });
            }
        }, "mf-import-url").start();
    }

    private void pickMfFile() {
        try {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "application/json", "application/javascript", "*/*"});
            startActivityForResult(Intent.createChooser(it, "选择 MusicFree 插件 / 订阅文件（.js / .json / .txt）"), REQ_MF_FILE);
        } catch (Throwable t) {
            try {
                Intent it = new Intent(Intent.ACTION_GET_CONTENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("*/*");
                startActivityForResult(Intent.createChooser(it, "选择 MusicFree 插件 / 订阅文件"), REQ_MF_FILE);
            } catch (Throwable t2) {
                U.toast(this, "无法打开文件选择器");
            }
        }
    }

    private void handleMfFileResult(final Uri uri) {
        if (uri == null) return;
        U.toast(this, "正在读取 MusicFree 文件…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text = null;
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(uri);
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    text = new String(bo.toByteArray(), "UTF-8");
                } catch (Throwable ignored) {
                }
                final String label = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
                String trimmed = text == null ? "" : text.trim();
                if (trimmed.startsWith("\uFEFF")) trimmed = trimmed.substring(1).trim();
                final String summary;
                if (trimmed.isEmpty()) {
                    summary = "文件内容为空";
                } else {
                    boolean isJs = (label.toLowerCase(java.util.Locale.ROOT).endsWith(".js")) || trimmed.contains("module.exports");
                    if (trimmed.startsWith("{") || trimmed.startsWith("[") || isJs) {
                        MusicFreeManager.ImportResult r = MusicFreeManager.importText(getApplicationContext(), text, label);
                        summary = r.summary();
                    } else {
                        List<String[]> lxPairs = new ArrayList<>();
                        List<String[]> mfPairs = new ArrayList<>();
                        splitTxtSourceLists(text, TXT_SEC_MF, lxPairs, mfPairs);
                        if (lxPairs.isEmpty() && mfPairs.isEmpty()) {
                            MusicFreeManager.ImportResult r = MusicFreeManager.importText(getApplicationContext(), text, label);
                            summary = r.summary();
                        } else {
                            List<SourceApi.Custom> existing = SourceApi.loadCustom(prefs);
                            java.util.HashSet<String> seen = new java.util.HashSet<>();
                            for (SourceApi.Custom c : existing) {
                                if (c != null && c.url != null) seen.add(c.url.trim());
                            }
                            int lxAdded = addLxSourcePairs(lxPairs, seen);
                            int lxDup = lxPairs.size() - lxAdded;
                            int mfAdded = 0, mfSkipped = 0;
                            for (String[] pr : mfPairs) {
                                String u = pr == null || pr.length < 2 || pr[1] == null ? "" : pr[1].trim();
                                if (u.isEmpty()) continue;
                                MusicFreeManager.ImportResult mr = MusicFreeManager.importUrl(getApplicationContext(), u);
                                mfAdded += mr.added;
                                if (mr.added == 0) mfSkipped++;
                            }
                            summary = sourceImportSummary(lxAdded, lxDup, mfAdded, mfSkipped);
                        }
                    }
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        U.toast(MainActivity.this, summary);
                        refreshSettingsIfVisible();
                    }
                });
            }
        }, "mf-import-file").start();
    }

    private static final class MfQrSlot {
        String methodKey;
        String methodName;
        String startCookie;
        int gen;
        boolean migu;
        boolean qqMusicApp;
        boolean netease;
        boolean logged;
        ImageView qr;
        TextView mask;
        TextView status;
        TextView refresh;
        FrameLayout box;
    }

    private static boolean isMiguSource(MusicFreeManager.Source s) {
        if (s == null) return false;
        String p = s.platform == null ? "" : s.platform.toLowerCase(java.util.Locale.ROOT);
        String n = s.displayName() == null ? "" : s.displayName();
        return p.contains("migu") || n.contains("咪咕");
    }

    private static boolean isQqSource(MusicFreeManager.Source s) {
        if (s == null) return false;
        String p = s.platform == null ? "" : s.platform.toLowerCase(java.util.Locale.ROOT);
        String n = s.displayName() == null ? "" : s.displayName();
        return p.contains("qq") || n.contains("QQ音乐") || n.contains("QQ 音乐");
    }

    private void showMfAccountDialog(final MusicFreeManager.Source s) {
        showMfAccountDialog(s, false);
    }

    private void showMfAccountDialog(final MusicFreeManager.Source s, final boolean forceQr) {
        if (isFinishing() || s == null) return;
        final List<String> methodKeys = new ArrayList<>();
        final List<String> methodNames = new ArrayList<>();
        JSONArray lm = s.loginMethods == null ? new JSONArray() : s.loginMethods;
        for (int i = 0; i < lm.length(); i++) {
            JSONObject m = lm.optJSONObject(i);
            if (m == null) continue;
            String k = m.optString("key", "");
            if (k.isEmpty()) continue;
            // QQ 音乐只保留「微信扫码」和「QQ 音乐扫码」，不再显示网页 QQ 扫码
            if (isQqSource(s) && "qq".equals(k)) continue;
            methodKeys.add(k);
            String nm = m.optString("name", k);
            if (isQqSource(s) && "wx".equals(k)) nm = "微信扫码";
            methodNames.add(nm);
        }
        // QQ 音乐 App 专用扫码：插件本身只暴露 QQ/微信两种网页协议，这里补上官方 QQ 音乐 App 原生二维码通道。
        if (isQqSource(s) && methodKeys.contains("wx") && !methodKeys.contains("__qqmusic_app_qr__")) {
            methodKeys.add("__qqmusic_app_qr__");
            methodNames.add("QQ 音乐扫码");
        }
        if (methodKeys.isEmpty() && isMiguSource(s)) {
            methodKeys.add("__migu_qr__");
            methodNames.add("咪咕扫码登录");
        }
        if (methodKeys.isEmpty()) {
            showMfVarsEditor(s);
            return;
        }
        final boolean savedLogged = MusicFreeManager.hasSavedVars(s.key);
        final boolean showLogged = savedLogged && !forceQr;
        final boolean twoCol = U.isLandscape(this) && methodKeys.size() == 2;
        final int qrSize = methodKeys.size() > 1 ? d(134) : d(210);
        LinearLayout rootBox = new LinearLayout(this);
        rootBox.setOrientation(twoCol ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        rootBox.setGravity(twoCol ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
        rootBox.setPadding(0, d(4), 0, d(2));
        final List<MfQrSlot> slots = new ArrayList<>();
        for (int i = 0; i < methodKeys.size(); i++) {
            final String mk = methodKeys.get(i);
            final String mn = methodNames.get(i);
            final MfQrSlot slot = new MfQrSlot();
            slot.methodKey = mk;
            slot.methodName = mn;
            slot.migu = "__migu_qr__".equals(mk);
            slot.qqMusicApp = "__qqmusic_app_qr__".equals(mk);
            slot.netease = !slot.migu && !slot.qqMusicApp && isNeteaseSource(s);
            slot.logged = showLogged;
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView title = tv(mn, 13f, th.text, true);
            title.setGravity(Gravity.CENTER);
            title.setSingleLine(true);
            panel.addView(title, new LinearLayout.LayoutParams(M, W));
            FrameLayout qbox = new FrameLayout(this);
            slot.box = qbox;
            ImageView qr = new ImageView(this);
            qr.setAdjustViewBounds(true);
            qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
            qr.setPadding(d(6), d(6), d(6), d(6));
            slot.qr = qr;
            qbox.addView(qr, new FrameLayout.LayoutParams(M, M));
            TextView mask = tv("已登录", 16f, 0xFFFFFFFF, true);
            mask.setGravity(Gravity.CENTER);
            mask.setVisibility(View.GONE);
            slot.mask = mask;
            qbox.addView(mask, new FrameLayout.LayoutParams(M, M));
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(qrSize, qrSize);
            qlp.gravity = Gravity.CENTER_HORIZONTAL;
            qlp.topMargin = d(6);
            panel.addView(qbox, qlp);
            TextView status = tv("", 12f, th.sub, false);
            status.setGravity(Gravity.CENTER);
            status.setPadding(d(2), d(8), d(2), d(4));
            slot.status = status;
            panel.addView(status, new LinearLayout.LayoutParams(M, W));
            TextView refresh = tv("刷新二维码", 12f, th.accent, true);
            refresh.setGravity(Gravity.CENTER);
            refresh.setIncludeFontPadding(false);
            refresh.setPadding(d(14), 0, d(14), 0);
            refresh.setBackground(U.roundBg(U.alpha(th.accent, 26), d(15), U.alpha(th.accent, 90), 1));
            slot.refresh = refresh;
            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER);
            int btnH = d(30);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(W, btnH);
            rlp.gravity = Gravity.CENTER_HORIZONTAL;
            btnRow.addView(refresh, rlp);
            LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(M, W);
            brlp.topMargin = d(4);
            panel.addView(btnRow, brlp);
            LinearLayout.LayoutParams plp;
            if (twoCol) {
                plp = new LinearLayout.LayoutParams(0, W, 1f);
                if (i > 0) plp.leftMargin = d(10);
            } else {
                plp = new LinearLayout.LayoutParams(M, W);
                if (i > 0) plp.topMargin = d(14);
            }
            rootBox.addView(panel, plp);
            slots.add(slot);
            applyMfSlotStyle(slot, showLogged, showLogged ? "已登录，点击「刷新二维码」可登录其他账号" : "正在获取二维码…", showLogged);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(rootBox);
        final AppDialog[] ref = new AppDialog[1];
        final AppDialog[] dlgHolder = new AppDialog[1];
        AppDialog dlg = AppDialog.create(this, th)
                .title(s.displayName() + " · 扫码登录")
                .wide()
                .view(sv)
                .cancelable(true)
                .onDismiss(new Runnable() {
                    @Override
                    public void run() {
                        if (mfLoginDialog == ref[0]) {
                            mfLoginPolling = false;
                            mfLoginGen++;
                            mfLoginDialog = null;
                            QQMusicNativeLogin.cancel();
                        }
                    }
                })
                .button("关闭", AppDialog.NEUTRAL, null)
                .button("手动填写", AppDialog.NEUTRAL, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                showMfVarsEditor(s);
                            }
                        });
                    }
                });
        ref[0] = dlg;
        dlgHolder[0] = dlg;
        // 让刷新按钮回调能引用到当前弹窗
        for (final MfQrSlot slot : slots) {
            slot.refresh.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    slot.logged = false;
                    applyMfSlotStyle(slot, false, "正在获取二维码…", false);
                    startMfSlot(s, slots, dlgHolder[0], slot);
                }
            });
        }
        // 第七十六轮：删除「APP授权」按钮（无公开授权接口，不再展示）
        mfLoginDialog = dlg;
        dlg.show(root);
        if (!showLogged) {
            startMfQrPanels(s, slots, dlg);
        }
    }

    private void showMfVarsEditor(final MusicFreeManager.Source s) {
        if (isFinishing()) return;
        final JSONArray defs = s.userVariables == null ? new JSONArray() : s.userVariables;
        final JSONObject cur = MusicFreeManager.varsObject(s.key);
        final List<String> keys = new ArrayList<>();
        final List<EditText> inputs = new ArrayList<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(d(2), d(4), d(2), d(2));
        if (defs.length() == 0) {
            TextView tip = tv("该插件没有声明可填写的变量；请先通过扫码登录。", 12.5f, th.sub, false);
            box.addView(tip);
        }
        for (int i = 0; i < defs.length(); i++) {
            JSONObject d = defs.optJSONObject(i);
            if (d == null) continue;
            String k = d.optString("key", "");
            if (k.isEmpty()) continue;
            String name = d.optString("name", k);
            TextView lab = tv(name, 12.5f, th.text, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
            if (i > 0) lp.topMargin = d(10);
            box.addView(lab, lp);
            EditText et = new EditText(this);
            et.setSingleLine(true);
            et.setText(cur.optString(k, ""));
            et.setHint(k);
            et.setTextColor(th.text);
            et.setHintTextColor(U.alpha(th.sub, 180));
            et.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 13f));
            et.setInputType(InputType.TYPE_CLASS_TEXT);
            box.addView(et, new LinearLayout.LayoutParams(M, W));
            keys.add(k);
            inputs.add(et);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AppDialog.create(this, th)
                .title(s.displayName() + " · 手动填写凭据")
                .wide()
                .message("将保存到当前插件的用户变量中；留空表示不使用该项。Cookie / Token 属于个人敏感凭据，请勿分享给他人。")
                .view(sv)
                .button("取消", AppDialog.NEUTRAL, null)
                .button("保存", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        try {
                            JSONObject upd = new JSONObject();
                            for (int i = 0; i < keys.size(); i++) {
                                upd.put(keys.get(i), inputs.get(i).getText().toString().trim());
                            }
                            MusicFreeManager.saveVars(s.key, upd);
                            MusicFreeManager.reloadAfterLogin(s);
                            U.toast(MainActivity.this, "凭据已保存");
                            refreshSettingsIfVisible();
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .show(root);
    }
    private void applyMfAppAuthStyle(TextView btn, MfQrSlot slot) {
        if (btn == null || slot == null) return;
        if (slot.migu || slot.qqMusicApp || slot.netease || "wx".equals(slot.methodKey)) {
            btn.setVisibility(View.VISIBLE);
        } else {
            btn.setVisibility(View.VISIBLE);
        }
    }

    /** 第七十四轮：拉起本机已安装的对应官方音乐 App 进行授权（未安装时提示使用二维码扫码）。 */
    private void openOfficialAppAuth(MusicFreeManager.Source src, MfQrSlot slot) {
        if (isFinishing() || slot == null) return;
        String pkg = "";
        String uri = "";
        if (slot.migu) {
            pkg = "cmccwm.mobilemusic";
            uri = "migu://";
        } else if (slot.netease) {
            pkg = "com.netease.cloudmusic";
            uri = "orpheus://";
        } else if (slot.qqMusicApp || isQqSource(src)) {
            pkg = "com.tencent.qqmusic";
            uri = "qqmusic://";
        } else if ("wx".equals(slot.methodKey)) {
            pkg = "com.tencent.mm";
            uri = "weixin://";
        } else {
            String p = src == null || src.platform == null ? "" : src.platform.toLowerCase(java.util.Locale.ROOT);
            String n = src == null ? "" : src.displayName();
            if (p.contains("kugou") || n.contains("酷狗")) {
                pkg = "com.kugou.android";
                uri = "kugou://";
            } else if (p.contains("kuwo") || n.contains("酷我")) {
                pkg = "cn.kuwo.player";
                uri = "kuwo://";
            } else if (p.contains("qq") || n.contains("QQ")) {
                pkg = "com.tencent.qqmusic";
                uri = "qqmusic://";
            }
        }
        boolean opened = false;
        try {
            if (!pkg.isEmpty()) {
                Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(li);
                    opened = true;
                }
            }
        } catch (Throwable ignored) {
        }
        if (!opened && !uri.isEmpty()) {
            try {
                Intent vi = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
                vi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(vi);
                opened = true;
            } catch (Throwable ignored) {
            }
        }
        if (opened) {
            U.toast(MainActivity.this, "已打开官方 App，完成授权后返回极速音乐");
        } else {
            U.toast(MainActivity.this, "本机未安装对应的官方 App，请使用手机扫码登录");
        }
    }

    private void applyMfSlotStyle(final MfQrSlot slot, final boolean logged, final String msg, final boolean accent) {
        if (slot == null) return;
        slot.logged = logged;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || slot.box == null) return;
                if (logged) {
                    slot.box.setBackground(U.roundBg(0xFF2EBD6B, d(12), 0xFF2EBD6B, 1));
                    slot.qr.setVisibility(View.INVISIBLE);
                    slot.mask.setVisibility(View.VISIBLE);
                    slot.status.setTextColor(0xFF2EBD6B);
                } else {
                    slot.box.setBackground(U.roundBg(0xFFFFFFFF, d(12), U.alpha(th.text, 30), 1));
                    slot.qr.setVisibility(View.VISIBLE);
                    slot.mask.setVisibility(View.GONE);
                    slot.status.setTextColor(accent ? th.accent : th.sub);
                }
                if (msg != null) slot.status.setText(msg);
            }
        });
    }

    private boolean mfQrActive(int gen, AppDialog dlg) {
        return mfLoginPolling && mfLoginGen == gen && mfLoginDialog == dlg && !isFinishing();
    }

    private boolean mfSlotActive(final MfQrSlot slot, final int gen, final AppDialog dlg) {
        return mfLoginPolling && slot != null && slot.gen == gen && mfLoginDialog == dlg && !isFinishing();
    }

    private static boolean isNeteaseSource(MusicFreeManager.Source s) {
        if (s == null) return false;
        String p = s.platform == null ? "" : s.platform.toLowerCase(java.util.Locale.ROOT);
        String n = s.displayName() == null ? "" : s.displayName();
        return p.contains("netease") || p.contains("wy") || n.contains("网易");
    }

    private void startMfQrPanels(final MusicFreeManager.Source src, final List<MfQrSlot> slots, final AppDialog dlg) {
        if (isFinishing() || src == null || slots == null) return;
        mfLoginPolling = true;
        for (final MfQrSlot slot : slots) {
            if (slot.logged) continue;
            startMfSlot(src, slots, dlg, slot);
        }
    }

    /** 启动单个二维码槽位的获取与轮询；每个槽位有独立代号，刷新某一个不会打断其他槽位。 */
    private void startMfSlot(final MusicFreeManager.Source src, final List<MfQrSlot> slots, final AppDialog dlg, final MfQrSlot slot) {
        if (isFinishing() || src == null || slot == null || dlg == null) return;
        mfLoginPolling = true;
        mfLoginDialog = dlg;
        final int gen = ++mfLoginGen;
        slot.gen = gen;
        applyMfSlotStyle(slot, false, "正在获取二维码…", false);
        final String neteaseBase = (!slot.migu && !slot.qqMusicApp && isNeteaseSource(src))
                ? MusicFreeEngine.cookieHeader(getApplicationContext(), "https://music.163.com/") : "";
        slot.startCookie = neteaseBase;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!mfSlotActive(slot, gen, dlg)) return;
                    JSONObject first;
                    Object ses;
                    if (slot.qqMusicApp) {
                        first = QQMusicNativeLogin.startQr();
                        if (first == null || !first.optBoolean("ok", false)) {
                            String em = first == null ? "获取 QQ 音乐二维码失败，请刷新重试" : first.optString("error", "获取 QQ 音乐二维码失败，请刷新重试");
                            postMfSlotStatus(gen, dlg, slot, em, false);
                            return;
                        }
                        ses = first.optString("session", "");
                        if (ses == null || String.valueOf(ses).isEmpty()) {
                            postMfSlotStatus(gen, dlg, slot, "QQ 音乐二维码会话为空，请刷新重试", false);
                            return;
                        }
                    } else if (slot.migu) {
                        first = MiguLogin.startQr();
                        if (first == null || !first.optBoolean("ok", false)) {
                            String em = first == null ? "获取二维码失败，请刷新重试" : first.optString("error", "获取二维码失败，请刷新重试");
                            postMfSlotStatus(gen, dlg, slot, em, false);
                            return;
                        }
                        ses = first.optString("session", "");
                        if (ses == null || String.valueOf(ses).isEmpty()) {
                            postMfSlotStatus(gen, dlg, slot, "咪咕二维码会话为空，请刷新重试", false);
                            return;
                        }
                    } else if (slot.netease) {
                        first = NeteaseLogin.startQr();
                        if (first == null || !first.optBoolean("ok", false)) {
                            String em = first == null ? "获取网易云二维码失败，请刷新重试" : first.optString("error", "获取网易云二维码失败，请刷新重试");
                            postMfSlotStatus(gen, dlg, slot, em, false);
                            return;
                        }
                        ses = first.optString("session", "");
                        if (ses == null || String.valueOf(ses).isEmpty()) {
                            postMfSlotStatus(gen, dlg, slot, "网易云二维码会话为空，请刷新重试", false);
                            return;
                        }
                    } else {
                        List<String> methods = new ArrayList<String>();
                        methods.add(slot.methodKey);
                        first = MusicFreeManager.getLoginSession(src, methods);
                        if (first == null) {
                            postMfSlotStatus(gen, dlg, slot, "获取二维码失败，请检查网络后刷新重试", false);
                            return;
                        }
                        ses = first.opt("session");
                        if (ses == null) ses = first;
                    }
                    if (!mfSlotActive(slot, gen, dlg)) {
                        if (slot.qqMusicApp) QQMusicNativeLogin.cancel();
                        return;
                    }
                    postMfSlotQr(gen, dlg, slot, first);
                    long expires = first.optLong("expiresIn", 120L);
                    if (expires <= 0) expires = 120L;
                    final long deadline = System.currentTimeMillis() + Math.min(300L, expires + 5L) * 1000L;
                    while (mfSlotActive(slot, gen, dlg) && !slot.logged && System.currentTimeMillis() < deadline) {
                        try {
                            Thread.sleep(1800L);
                        } catch (InterruptedException ie) {
                            break;
                        }
                        if (!mfSlotActive(slot, gen, dlg) || slot.logged) {
                            if (slot.qqMusicApp) QQMusicNativeLogin.cancel();
                            break;
                        }
                        JSONObject r;
                        if (slot.qqMusicApp) r = QQMusicNativeLogin.poll(String.valueOf(ses));
                        else if (slot.migu) r = MiguLogin.poll(String.valueOf(ses));
                        else if (slot.netease) r = NeteaseLogin.poll(String.valueOf(ses));
                        else r = MusicFreeManager.pollLoginStatus(src, ses, neteaseBase);
                        if (r == null) continue;
                        if (!slot.migu && !slot.qqMusicApp) {
                            Object so = r.opt("session");
                            if (so != null) ses = so;
                        }
                        if (r.has("qrImageBase64") || r.has("qrText") || r.has("qrUrl")) postMfSlotQr(gen, dlg, slot, r);
                        String state = r.optString("state", "");
                        if ("confirmed".equals(state)) {
                            JSONObject vars = r.optJSONObject("variables");
                            if (vars != null && vars.length() > 0) MusicFreeManager.saveVars(src.key, vars);
                            MusicFreeManager.reloadAfterLogin(src);
                            String okMsg = slot.migu ? "登录成功，咪咕凭据已自动保存"
                                    : (slot.qqMusicApp ? "登录成功，QQ 音乐凭据已自动保存" : "登录成功，凭据已自动保存");
                            applyMfSlotStyle(slot, true, okMsg, true);
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (isFinishing()) return;
                                    U.toast(MainActivity.this, okMsg);
                                    refreshSettingsIfVisible();
                                }
                            });
                            break;
                        } else if ("expired".equals(state) || "failed".equals(state)) {
                            String msg = r.optString("message", "");
                            if (msg == null || msg.trim().isEmpty()) msg = "expired".equals(state) ? "二维码已过期，请点击刷新二维码" : "本次登录未完成，请刷新二维码重试";
                            if (isNeteaseSource(src) && !slot.migu && !slot.qqMusicApp && "failed".equals(state)
                                    && System.currentTimeMillis() < deadline) {
                                // 网易云插件轮询偶发失败（如接口限流）时不要停止轮询；
                                // 继续等扫码确认，确认后的 MUSIC_U Cookie 会由 pollLoginStatus 兜底识别。
                                postMfSlotStatus(gen, dlg, slot, msg, false);
                                continue;
                            }
                            postMfSlotStatus(gen, dlg, slot, msg, false);
                            break;
                        } else if ("pending".equals(state)) {
                            String msg = r.optString("message", "");
                            if (msg == null || msg.trim().isEmpty()) msg = "请使用官方 App 扫码确认";
                            postMfSlotStatus(gen, dlg, slot, msg, false);
                        }
                    }
                    if (mfSlotActive(slot, gen, dlg) && !slot.logged && System.currentTimeMillis() >= deadline) {
                        if (slot.qqMusicApp) QQMusicNativeLogin.cancel();
                        postMfSlotStatus(gen, dlg, slot, "二维码已过期，请点击刷新二维码", false);
                    }
                } catch (Throwable ignored) {
                }
            }
        }, slot.qqMusicApp ? "qqmusic-app-qr-login" : (slot.migu ? "migu-qr-login" : "mf-qr-login")).start();
    }

    private void postMfSlotQr(final int gen, final AppDialog dlg, final MfQrSlot slot, final JSONObject ses) {
        if (ses == null || dlg == null || slot == null) return;
        String b64 = ses.optString("qrImageBase64", "");
        if (b64 == null || b64.trim().isEmpty()) b64 = ses.optString("qrUrl", "");
        final String b64f = b64;
        final String qrText = ses.optString("qrText", "");
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!mfSlotActive(slot, gen, dlg) || isFinishing() || slot.logged) return;
                Bitmap bmp = null;
                // 第七十四轮：有 qrText 时优先按文本重画二维码（咪咕需要把 sessionid 换成真实值后再画，
                // 之前先解码官方 qrUrl 原图导致补丁后的 qrText 被忽略，手机仍扫到占位符 sessionid=mg）。
                if (qrText != null && !qrText.trim().isEmpty()) {
                    try {
                        bmp = QrCode.make(qrText.trim(), slot.qr != null ? d(148) : d(220));
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    if (bmp == null && b64f != null && !b64f.trim().isEmpty()) {
                        String data = b64f.trim();
                        int comma = data.indexOf(',');
                        if (data.startsWith("data:") && comma > 0) data = data.substring(comma + 1);
                        byte[] raw = android.util.Base64.decode(data, android.util.Base64.DEFAULT);
                        bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                    }
                } catch (Throwable ignored) {
                }
                if (bmp == null && qrText != null && !qrText.trim().isEmpty()) {
                    try {
                        bmp = QrCode.make(qrText.trim(), slot.qr != null ? d(148) : d(220));
                    } catch (Throwable ignored) {
                    }
                }
                if (bmp != null) {
                    slot.qr.setImageBitmap(bmp);
                    slot.qr.setVisibility(View.VISIBLE);
                    slot.mask.setVisibility(View.GONE);
                    slot.status.setTextColor(th.sub);
                    slot.status.setText("");
                } else {
                    slot.status.setTextColor(th.sub);
                    slot.status.setText("二维码解析失败，请点击刷新二维码");
                }
            }
        });
    }

    private void postMfSlotStatus(final int gen, final AppDialog dlg, final MfQrSlot slot, final String msg, final boolean accent) {
        if (slot == null) return;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!mfSlotActive(slot, gen, dlg) || isFinishing() || slot.status == null || slot.logged) return;
                slot.status.setTextColor(accent ? th.accent : th.sub);
                slot.status.setText(msg == null ? "" : msg);
            }
        });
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
        mfLoginPolling = false;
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
        // 第六十三轮：「所有本地音乐」返回本地文件夹页
        if ("localsongs".equals(page)) {
            selectPage("local", false);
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
        drawerGlass = null;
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
            // 第六十四轮：竖屏抽屉遮罩从 60% 黑降到 40% 黑，配合高不透明度侧栏底，整体亮度与横屏侧栏接近
            drawerDim.setBackgroundColor(0x66000000);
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

    /**
     * 第六十四轮：竖屏抽屉侧栏专用底色。横屏侧栏底下是明亮的主界面，玻璃底即使很透明也看得清；
     * 竖屏侧栏叠在抽屉遮罩上，若沿用同一透明度会被压成深灰、文字对比度差，这里保持约 94% 不透明、亮度与横屏一致。
     */
    private int drawerGlassBaseColor() {
        if (th.dark) return U.alpha(th.panelSolid, 246);
        return 0xF2FFFFFF;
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
        // 第六十四轮：竖屏抽屉侧栏有自己的高不透明度玻璃底，透明/磨砂/液态玻璃滑条变化时同步刷新
        if (drawerGlass != null) {
            try {
                drawerGlass.setGlassStyle(drawerGlassBaseColor(), f, l);
            } catch (Throwable ignored) {
            }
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
            // 竖屏抽屉：与播放条一致的圆角 + 半透明玻璃；第六十四轮改为高不透明度底（不再随透明滑条被压暗）
            bg = new FlowDrawable(drawerGlassBaseColor(), th.accent, th.accent2, d(18), d(1),
                    U.alpha(th.text, 26), 0f, prefs.glassFrost(), prefs.glassLiquid());
            drawerGlass = bg;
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
        // 第六十三轮：本地子页（所有本地音乐 / 本地二级分类）仍高亮抽屉里的「本地」
        if ("localsongs".equals(key) || "localcat".equals(key)) key = "local";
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
                if (viewToggleSlot != null && ("localsongs".equals(page) || "home".equals(page) || "fav".equals(page) || "search".equals(page))) {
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

    /** 第五十四轮：选择模式「全选 / 取消全选」圆形图形按钮（与顶栏其它圆形按钮同尺寸同玻璃样式，图标切换全选/取消全选）。 */
    private FrameLayout makeSelectAllBtn(int padPx, IconView icon) {
        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        box.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(M, M);
        lp.setMargins(padPx, padPx, padPx, padPx);
        box.addView(icon, lp);
        box.setVisibility(View.GONE);
        pressFlash(box);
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

        // 竖屏：顶部横条左侧（菜单/返回 + 标题）自适应剩余宽度，右侧固定显示 3 个完整圆形按钮，可左右滑动并自动吸附对齐（所有页面共用）
        if (!landscape) {
            topLeftHost = new LinearLayout(this);
            topLeftHost.setOrientation(LinearLayout.HORIZONTAL);
            topLeftHost.setGravity(Gravity.CENTER_VERTICAL);
            topBar.addView(topLeftHost, llp(0, W, 1));

            // 第六十二轮：右侧按钮区宽度 = 3 个按钮节距（按钮宽 + 4dp 间距），保证一屏刚好 3 个完整圆钮、不露半个
            final int toolsPitch = btnSize + d(4);
            final int toolsW = Math.min(3 * toolsPitch, sw());
            topToolsScroll = new HorizontalScrollView(this) {
                private final Runnable snapTask = new Runnable() {
                    @Override
                    public void run() {
                        snapToPage();
                    }
                };
                private boolean touching = false;

                @Override
                public boolean onTouchEvent(MotionEvent ev) {
                    int a = ev.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) touching = true;
                    boolean r = super.onTouchEvent(ev);
                    if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        touching = false;
                        removeCallbacks(snapTask);
                        postDelayed(snapTask, 60);
                    }
                    return r;
                }

                @Override
                protected void onScrollChanged(int l, int t, int oldl, int oldt) {
                    super.onScrollChanged(l, t, oldl, oldt);
                    if (touching) return;
                    removeCallbacks(snapTask);
                    postDelayed(snapTask, 130);
                }

                /** 滑动停止后吸附到最近的一页（整 3 个按钮对齐），不做半按钮停留。 */
                private void snapToPage() {
                    View ch = getChildCount() > 0 ? getChildAt(0) : null;
                    if (ch == null) return;
                    int max = ch.getWidth() - getWidth();
                    if (max <= 0) return;
                    int cur = getScrollX();
                    int target = Math.round(cur / (float) toolsPitch) * toolsPitch;
                    if (target > max) target = max;
                    if (target < 0) target = 0;
                    if (Math.abs(target - cur) <= 1) return;
                    smoothScrollTo(target, 0);
                }
            };
            topToolsScroll.setHorizontalScrollBarEnabled(false);
            // fillViewport=true：按钮较少时撑满右侧区，配合 END 让按钮靠最右；按钮较多时按内容宽度横向滚动
            topToolsScroll.setFillViewport(true);
            topToolsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            topToolsHost = new LinearLayout(this);
            topToolsHost.setOrientation(LinearLayout.HORIZONTAL);
            topToolsHost.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            topToolsScroll.addView(topToolsHost, new FrameLayout.LayoutParams(W, W));
            topBar.addView(topToolsScroll, new LinearLayout.LayoutParams(toolsW, W));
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
                } else if ("localsongs".equals(page)) {
                    selectPage("local", false);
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
        // 第二十五轮：本地右上角圆形分类图像按钮（专辑 / 艺术家 / 收藏）
        // 第六十三轮：本地默认页改为「带歌曲的文件夹」，去掉顶栏文件夹分类按钮；「所有本地音乐」变成一个圆形按钮放到顶栏
        final String[] catModes = {"album", "artist", "fav"};
        final int[] catIcons = {Icons.ALBUM, Icons.ARTIST, Icons.HEART};
        final int[] catColors = {0xFF6366F1, 0xFFEC4899, 0xFFE0384E};
        final String[] catNames = {"专辑", "艺术家", "收藏"};
        // 第三十八轮：本地页「解密」圆钮（放在最前；扫描本机加密音乐并解密到 下载/极速音乐/<平台>/）
        decryptBtn = new FrameLayout(this);
        decryptBtn.setClickable(true);
        decryptBtn.setContentDescription("解密");
        decryptBtn.setBackground(U.oval(0xFF10B981, 0, 0x55FFFFFF, 1));
        IconView decIcon = new IconView(this, Icons.KEY, 0xFFFFFFFF);
        FrameLayout.LayoutParams decLp = new FrameLayout.LayoutParams(M, M);
        decLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        decryptBtn.addView(decIcon, decLp);
        pressFlash(decryptBtn);
        decryptBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DecryptPanel.open(MainActivity.this, prefs, th, root, new Runnable() {
                    @Override
                    public void run() {
                        scanAsync();
                    }
                });
            }
        });
        localToolsSlot.addView(decryptBtn, new LinearLayout.LayoutParams(btnSize, btnSize));
        // 第六十三轮：「所有本地音乐」圆钮（原来的本地默认歌曲列表，自动去重后只显示一次）
        allSongsBtn = new FrameLayout(this);
        allSongsBtn.setClickable(true);
        allSongsBtn.setContentDescription("所有本地音乐");
        allSongsBtn.setBackground(U.oval(0xFF0EA5E9, 0, 0x55FFFFFF, 1));
        IconView allIcon = new IconView(this, Icons.PLAYLIST, 0xFFFFFFFF);
        FrameLayout.LayoutParams allLp = new FrameLayout.LayoutParams(M, M);
        allLp.setMargins(btnPad, btnPad, btnPad, btnPad);
        allSongsBtn.addView(allIcon, allLp);
        pressFlash(allSongsBtn);
        allSongsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectPage("localsongs", false);
            }
        });
        LinearLayout.LayoutParams aslp = new LinearLayout.LayoutParams(btnSize, btnSize);
        aslp.leftMargin = d(4);
        localToolsSlot.addView(allSongsBtn, aslp);
        localCatBtns.clear();
        catFolderBtn = null;
        for (int ci = 0; ci < catModes.length; ci++) {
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
            cblp.leftMargin = d(4);
            localToolsSlot.addView(cb, cblp);
            localCatBtns.add(cb);
            if (ci == 0) catAlbumBtn = cb;
            else if (ci == 1) catArtistBtn = cb;
            else catFavBtn = cb;
        }
        // 第六十四轮：本地·文件夹页右上角新增两个圆钮：手动添加文件夹（隐藏目录 / U盘 / 移动硬盘路径）、新建文件夹
        addFolderBtn = new FrameLayout(this);
        addFolderBtn.setClickable(true);
        addFolderBtn.setContentDescription("手动添加文件夹");
        addFolderBtn.setBackground(U.oval(0xFFF59E0B, 0, 0x55FFFFFF, 1));
        IconView addFolderIcon = new IconView(this, Icons.FOLDER_ADD, 0xFFFFFFFF);
        FrameLayout.LayoutParams aflp = new FrameLayout.LayoutParams(M, M);
        aflp.setMargins(btnPad, btnPad, btnPad, btnPad);
        addFolderBtn.addView(addFolderIcon, aflp);
        pressFlash(addFolderBtn);
        addFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddManualFolderDialog();
            }
        });
        LinearLayout.LayoutParams aflp2 = new LinearLayout.LayoutParams(btnSize, btnSize);
        aflp2.leftMargin = d(4);
        localToolsSlot.addView(addFolderBtn, aflp2);

        newFolderBtn = new FrameLayout(this);
        newFolderBtn.setClickable(true);
        newFolderBtn.setContentDescription("新建文件夹");
        newFolderBtn.setBackground(U.oval(0xFF14B8A6, 0, 0x55FFFFFF, 1));
        IconView newFolderIcon = new IconView(this, Icons.FOLDER_NEW, 0xFFFFFFFF);
        FrameLayout.LayoutParams nflp = new FrameLayout.LayoutParams(M, M);
        nflp.setMargins(btnPad, btnPad, btnPad, btnPad);
        newFolderBtn.addView(newFolderIcon, nflp);
        pressFlash(newFolderBtn);
        newFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showNewFolderDialog();
            }
        });
        LinearLayout.LayoutParams nflp2 = new LinearLayout.LayoutParams(btnSize, btnSize);
        nflp2.leftMargin = d(4);
        localToolsSlot.addView(newFolderBtn, nflp2);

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
        // 第五十四轮：点击圆形勾选进入选择模式后，在勾选按钮右侧显示「全选 / 取消全选」图形按钮
        localSelectAllIcon = new IconView(this, Icons.SELECT_ALL, th.text);
        localSelectAllBtn = makeSelectAllBtn(btnPad, localSelectAllIcon);
        localSelectAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSelectAllCurrent();
            }
        });
        LinearLayout.LayoutParams lsallp = new LinearLayout.LayoutParams(btnSize, btnSize);
        lsallp.leftMargin = d(4);
        localToolsSlot.addView(localSelectAllBtn, lsallp);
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
        // 第五十四轮：选择模式下在勾选按钮右侧显示「全选 / 取消全选」图形按钮
        favSelectAllIcon = new IconView(this, Icons.SELECT_ALL, th.text);
        favSelectAllBtn = makeSelectAllBtn(btnPad, favSelectAllIcon);
        favSelectAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSelectAllCurrent();
            }
        });
        favToolsSlot.removeAllViews();
        favToolsSlot.addView(favBackBtn, new LinearLayout.LayoutParams(btnSize, btnSize));
        LinearLayout.LayoutParams fslpOrder = new LinearLayout.LayoutParams(btnSize, btnSize);
        fslpOrder.leftMargin = d(4);
        favToolsSlot.addView(favSelectBtn, fslpOrder);
        LinearLayout.LayoutParams fsallp = new LinearLayout.LayoutParams(btnSize, btnSize);
        fsallp.leftMargin = d(4);
        favToolsSlot.addView(favSelectAllBtn, fsallp);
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
                if (isLocalCatSongPage()) toggleLocalCatView();
                else toggleViewMode();
            }
        });
        // 第六十九轮：主界面 / 本地歌曲列表顶栏右上角圆形排序按钮（放在最右侧，与搜索、排列切换按钮同尺寸、间距 4dp）
        listSortBtn = new FrameLayout(this);
        listSortBtn.setClickable(true);
        listSortBtn.setContentDescription("排序");
        listSortBtn.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        listSortIcon = new IconView(this, Icons.SORT, th.text);
        FrameLayout.LayoutParams lsilp = new FrameLayout.LayoutParams(M, M);
        lsilp.setMargins(btnPad, btnPad, btnPad, btnPad);
        listSortBtn.addView(listSortIcon, lsilp);
        pressFlash(listSortBtn);
        listSortBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onListSortClick();
            }
        });
        LinearLayout.LayoutParams lslp = new LinearLayout.LayoutParams(btnSize, btnSize);
        lslp.leftMargin = d(4);
        topToolsHost.addView(listSortBtn, lslp);
        listSortBtn.setVisibility(View.GONE);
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
        searchEdit.setBackgroundColor(0x00000000);
        searchEdit.setPadding(d(14), 0, d(4), 0);
        searchEdit.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEdit.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(android.widget.TextView v, int actionId, android.view.KeyEvent event) {
                String q = query == null ? "" : query.trim();
                if (!q.isEmpty()) {
                    saveSearchHistory(q);
                    hideSearchSuggestions();
                }
                return false;
            }
        });
        searchEdit.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus && searching && (query == null || query.trim().isEmpty())) refreshSearchSuggestions();
            }
        });
        searchEdit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (searching && (query == null || query.trim().isEmpty())) refreshSearchSuggestions();
            }
        });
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
                ui.removeCallbacks(historyDebounce);
                onlineLoading = false;
                onlineQueryFor = "";
                onlineResults.clear();
                applyCurrentList();
                refreshSearchSuggestions();
                String q = query == null ? "" : query.trim();
                if (!q.isEmpty()) {
                    ui.postDelayed(historyDebounce, 1200L);
                    if (prefs.onlineSearch()) ui.postDelayed(onlineDebounce, 450);
                }
            }
        });
        int searchH = (int) U.clamp(topH * 0.74f, d(36), d(46));
        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(U.roundBg(U.alpha(th.text, 18), d(21), U.alpha(th.text, 26), 1));
        searchBox.setPadding(d(2), 0, d(3), 0);
        searchBox.addView(searchEdit, new LinearLayout.LayoutParams(0, M, 1f));
        FrameLayout suggestToggle = new FrameLayout(this);
        suggestToggle.setBackground(U.oval(U.alpha(th.text, 18), 0, U.alpha(th.text, 28), 1));
        int stSize = searchH - d(8);
        suggestToggleIcon = new IconView(this, Icons.CHEVRON_UP, th.accent);
        FrameLayout.LayoutParams tglp = new FrameLayout.LayoutParams(M, M);
        int stPad = d(5);
        tglp.setMargins(stPad, stPad, stPad, stPad);
        suggestToggle.addView(suggestToggleIcon, tglp);
        pressFlash(suggestToggle);
        suggestToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                suggestCollapsed = !suggestCollapsed;
                if (suggestToggleIcon != null) suggestToggleIcon.setIcon(suggestCollapsed ? Icons.CHEVRON_DOWN : Icons.CHEVRON_UP);
                if (suggestCollapsed) {
                    if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
                } else {
                    refreshSearchSuggestions();
                }
            }
        });
        searchBox.addView(suggestToggle, new LinearLayout.LayoutParams(stSize, stSize));
        searchRow.addView(searchBox, llp(0, searchH, 1));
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

    /** 本地二级页歌曲页：普通排列 ⇄ 方格排列。 */
    private void toggleLocalCatView() {
        localCatListView = !localCatListView;
        if (viewToggleIcon != null) viewToggleIcon.setIcon(localCatListView ? Icons.GRID : Icons.LIST);
        showCustomPage(buildLocalCatPage());
    }

    private void applyViewMode() {
        updateListSortBtn();
        boolean listPage = "localsongs".equals(page) || "home".equals(page) || "fav".equals(page) || "search".equals(page);
        if (!listPage) {
            listView.setVisibility(View.GONE);
            gridView.setVisibility(View.GONE);
            if (viewToggleSlot != null) viewToggleSlot.setVisibility(View.GONE);
            if ("localcat".equals(page) || "local".equals(page)) {
                // 本地二级分类页 / 本地文件夹页：圆形工具按钮显示在顶栏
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
        if (("local".equals(page) || "localsongs".equals(page)) && (!landscape || sidebarOpen)) {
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
        boolean azSortable = true;
        if ("home".equals(page)) azSortable = prefs.homeSortMode() == SongSort.TITLE_AZ;
        else if ("localsongs".equals(page)) azSortable = prefs.localSortMode() == SongSort.TITLE_AZ;
        if (azBar != null) azBar.setVisibility((shown.isEmpty() || !azSortable) ? View.GONE : View.VISIBLE);
        if ((shown.isEmpty() || !azSortable) && azBubble != null) azBubble.setVisibility(View.GONE);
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
        boolean localPage = "localsongs".equals(page);
        boolean favPage = "fav".equals(page);
        boolean catPage = isLocalCatSongPage();
        if (!localPage && !favPage && !catPage) return;
        List<Song> src = catPage ? localCatSongs : shown;
        if (selectingLocal) {
            selectingLocal = false;
            selectedLocalKeys.clear();
        } else {
            if (src == null || src.isEmpty()) {
                U.toast(this, favPage ? "收藏列表是空的，没有可选择取消收藏的歌曲" : "当前没有可选择的本地歌曲");
                return;
            }
            selectingLocal = true;
            selectedLocalKeys.clear();
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        updateLocalTools();
        if (!catPage) updateFavTools();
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
        // 第五十四轮：选择模式下圆形勾选按钮右侧显示「全选 / 取消全选」图形按钮（未全选=全选图标，已全选=取消全选图标）
        if (favSelectAllBtn != null) {
            favSelectAllBtn.setVisibility(selectingLocal ? View.VISIBLE : View.GONE);
            if (selectingLocal) {
                boolean all = allCurrentSelected(shown);
                if (favSelectAllIcon != null) favSelectAllIcon.setIcon(all ? Icons.SELECT_NONE : Icons.SELECT_ALL);
                favSelectAllBtn.setContentDescription(all ? "取消全选" : "全选");
            }
        }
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
        // 第六十三轮：本地默认页 = 带歌曲的文件夹方格（page=local）；「所有本地音乐」歌曲列表 = page=localsongs；
        // 本地二级分类页（专辑/艺术家/收藏/文件夹内页）= page=localcat。
        boolean sideOk = (!landscape || sidebarOpen);
        boolean onLocalFolders = "local".equals(page) && sideOk;
        boolean onLocalSongs = "localsongs".equals(page) && sideOk;
        boolean onLocal = onLocalFolders || onLocalSongs;
        boolean onCat = "localcat".equals(page);
        boolean onCatInner = onCat && isLocalCatSongPage();
        boolean allow = onLocal || onCat;
        localToolsSlot.setVisibility(allow ? View.VISIBLE : View.GONE);
        final String[] modes = {"album", "artist", "fav"};
        final int[] colors = {0xFF6366F1, 0xFFEC4899, 0xFFE0384E};
        // 解密圆钮：本地文件夹页与所有本地音乐页显示（选择模式/分类页隐藏）
        if (decryptBtn != null) decryptBtn.setVisibility(onLocal && !selectingLocal ? View.VISIBLE : View.GONE);
        // 第六十四轮：手动添加文件夹 / 新建文件夹圆钮：只在「本地 · 文件夹」默认页、非选择模式显示
        if (addFolderBtn != null) addFolderBtn.setVisibility(onLocalFolders && !selectingLocal ? View.VISIBLE : View.GONE);
        if (newFolderBtn != null) newFolderBtn.setVisibility(onLocalFolders && !selectingLocal ? View.VISIBLE : View.GONE);
        // 所有本地音乐圆钮：在本地各页显示，位于该页时高亮描边
        if (allSongsBtn != null) {
            boolean show = allow && !selectingLocal;
            allSongsBtn.setVisibility(show ? View.VISIBLE : View.GONE);
            allSongsBtn.setBackground(onLocalSongs
                    ? U.oval(0xFF0EA5E9, d(3), 0xFFFFFFFF, d(2))
                    : U.oval(0xFF0EA5E9, 0, 0x55FFFFFF, 1));
        }
        // 分类圆钮（专辑 / 艺术家 / 收藏；文件夹分类已改为本地默认页）
        for (int i = 0; i < localCatBtns.size(); i++) {
            FrameLayout cb = localCatBtns.get(i);
            if (cb == null) continue;
            if (!allow || selectingLocal) {
                cb.setVisibility(View.GONE);
                continue;
            }
            cb.setVisibility(View.VISIBLE);
            boolean on = onCat && i < modes.length && modes[i].equals(localCatMode);
            cb.setAlpha(on ? 1f : (onCat ? 0.58f : 1f));
            if (onCat) {
                cb.setBackground(U.oval(colors[Math.min(i, colors.length - 1)], on ? d(3) : 0, on ? 0xFFFFFFFF : 0, on ? d(2) : 0));
            } else {
                cb.setBackground(U.oval(colors[Math.min(i, colors.length - 1)], 0, 0x55FFFFFF, 1));
            }
        }
        // 只有歌曲列表页（所有本地音乐 / 分类歌曲内页）可以勾选与删除；文件夹方格页不显示勾选
        boolean songPage = onLocalSongs || onCatInner;
        if (selectBtn != null) {
            selectBtn.setVisibility(songPage ? View.VISIBLE : View.GONE);
            // 选择模式外显示 √，选择模式内显示 ←（取消选择）
            selectIcon.setIcon(selectingLocal ? Icons.BACK : Icons.CHECK);
            selectIcon.setIconColor(th.text);
        }
        if (deleteBtn != null) {
            deleteBtn.setVisibility(selectingLocal && songPage ? View.VISIBLE : View.GONE);
            // 圆形删除按钮内为 ×；数量在顶栏副标题显示
            deleteBtn.setAlpha(selectedLocalKeys.size() > 0 ? 1f : 0.45f);
            deleteBtn.setEnabled(selectedLocalKeys.size() > 0);
        }
        // 第五十四轮：选择模式下圆形勾选按钮右侧显示「全选 / 取消全选」图形按钮（未全选=全选图标，已全选=取消全选图标）
        if (localSelectAllBtn != null) {
            boolean showAll = selectingLocal && songPage;
            localSelectAllBtn.setVisibility(showAll ? View.VISIBLE : View.GONE);
            if (showAll) {
                List<Song> srcAll = onCatInner ? localCatSongs : shown;
                boolean all = allCurrentSelected(srcAll);
                if (localSelectAllIcon != null) localSelectAllIcon.setIcon(all ? Icons.SELECT_NONE : Icons.SELECT_ALL);
                localSelectAllBtn.setContentDescription(all ? "取消全选" : "全选");
            }
        }
        // 排列切换圆钮：分类歌曲内页 / 所有本地音乐歌曲页显示，文件夹方格页隐藏
        if (viewToggleSlot != null && (onCat || onLocal)) {
            if (onCatInner) {
                viewToggleSlot.setVisibility(View.VISIBLE);
                viewToggleSlot.setAlpha(1f);
                if (viewToggleIcon != null) viewToggleIcon.setIcon(localCatListView ? Icons.GRID : Icons.LIST);
            } else if (onLocalSongs) {
                viewToggleSlot.setVisibility(View.VISIBLE);
                viewToggleSlot.setAlpha(1f);
                if (viewToggleIcon != null) viewToggleIcon.setIcon(prefs.viewMode() == 1 ? Icons.LIST : Icons.GRID);
            } else {
                viewToggleSlot.setVisibility(View.GONE);
            }
        }
        if (onCatInner) {
            for (Runnable r : localCatSelUpdaters) {
                try {
                    r.run();
                } catch (Throwable ignored) {
                }
            }
            if (selectingLocal) setTopSub("已选 " + selectedLocalKeys.size() + " 首");
            else if (localCatSongs != null) setTopSub(localCatSongs.size() + " 首");
        }
        if (onLocalFolders) {
            LinkedHashMap<String, List<Song>> groups = folderGroups();
            int songCount = 0;
            for (List<Song> l : groups.values()) songCount += l.size();
            setTopSub(groups.size() + " 个文件夹 · " + songCount + " 首");
        }
        if (onLocalSongs) {
            if (selectingLocal) setTopSub("已选 " + selectedLocalKeys.size() + " 首");
            else {
                List<Song> raw = Library.snapshot();
                List<Song> ded = Library.deduped(raw);
                int removed = Math.max(0, raw.size() - ded.size());
                setTopSub(ded.size() + " 首" + (removed > 0 ? " · 已自动去重 " + removed + " 首" : " · 已自动去重"));
            }
        }
        updateListSortBtn();
    }

    /** 本地二级页（分类/文件夹/收藏内页）是否正在展示歌曲列表。 */
    private boolean isLocalCatSongPage() {
        return "localcat".equals(page) && (localCatGroup != null || "fav".equals(localCatMode));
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
            // 第六十三轮：文件夹按所在目录绝对路径分组（避免不同上级目录的同名文件夹被合在一起）
            String dir = folderDirOf(s);
            return dir.isEmpty() ? "未知文件夹" : dir;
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

    /** 第五十四轮：当前列表是否已全部勾选（空列表视为未全选）。 */
    private boolean allCurrentSelected(List<Song> src) {
        if (src == null || src.isEmpty()) return false;
        int n = 0;
        for (Song s : src) {
            if (s == null) continue;
            String k = localSongKey(s);
            if (k == null || k.isEmpty()) continue;
            n++;
            if (!selectedLocalKeys.contains(k)) return false;
        }
        return n > 0;
    }

    /** 第五十四轮：选择模式下「全选 / 取消全选」：未全选则勾选当前列表全部歌曲，已全选则清空勾选。 */
    private void toggleSelectAllCurrent() {
        if (!selectingLocal) return;
        String pg = page;
        boolean catPage = isLocalCatSongPage();
        List<Song> src = catPage ? localCatSongs : shown;
        if (src == null || src.isEmpty()) return;
        boolean allSelected = allCurrentSelected(src);
        if (allSelected) {
            selectedLocalKeys.clear();
        } else {
            selectedLocalKeys.clear();
            for (Song s : src) {
                if (s == null) continue;
                String k = localSongKey(s);
                if (k != null && !k.isEmpty()) selectedLocalKeys.add(k);
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        updateLocalTools();
        if (!catPage) updateFavTools();
        if ("fav".equals(pg) && selectingLocal) setTopSub("已选 " + selectedLocalKeys.size() + " 首");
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
        List<Song> src = ("localcat".equals(page) && localCatSongs != null) ? localCatSongs : shown;
        for (Song s : src) {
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
                        if ("local".equals(page)) showCustomPage(buildLocalFoldersPage());
                        else if ("localcat".equals(page)) showCustomPage(buildLocalCatPage());
                        else {
                            if (isListPage()) applyCurrentList();
                            updateLocalTools();
                        }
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
        if (shown.isEmpty() || letter == null || letter.isEmpty()) return 0;
        if ("#".equals(letter)) {
            for (int i = 0; i < shown.size(); i++) {
                if ("#".equals(initialOf(shown.get(i)))) return i;
            }
            return Math.max(0, shown.size() - 1);
        }
        int target = SongSort.initialRank(letter);
        int insert = -1;
        for (int i = 0; i < shown.size(); i++) {
            String c = initialOf(shown.get(i));
            if (c.equals(letter)) return i;
            if (insert < 0 && SongSort.initialRank(c) > target) insert = i;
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
        if ("local".equals(key)) return "本地 · 文件夹";
        if ("localsongs".equals(key)) return "所有本地音乐";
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
        return "localsongs".equals(page) || "home".equals(page) || "fav".equals(page) || "search".equals(page);
    }

    private void selectPage(String key, boolean fromUser) {
        MatchScheduler.cancel();
        detailRowUpdaters.clear();
        actionPlaylist = null;
        page = key;
        if (!"settings".equals(key)) {
            settingsScrollY = 0;
            settingsJumpToSources = false;
        }
        if (topToolsScroll != null) topToolsScroll.scrollTo(0, 0);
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
        } else if ("local".equals(key)) {
            // 第六十三轮：本地默认页 = 所有带歌曲的文件夹方格
            showCustomPage(buildLocalFoldersPage());
        } else if ("localcat".equals(key)) {
            // 第六十二轮：修复本地文件夹/分类内页搜索后取消回退到「后续版本开放」空白页
            showCustomPage(buildLocalCatPage());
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
            if ("folder".equals(localCatMode)) {
                // 第六十三轮：文件夹内页返回 → 本地默认的文件夹方格页
                localCatGroup = null;
                selectPage("local", false);
                return;
            }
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
                || "songlists".equals(page) || "localcat".equals(page) || "localsongs".equals(page);
        if (topBackBtn != null) topBackBtn.setVisibility(detail ? View.VISIBLE : View.GONE);
        if (menuBtn != null) {
            boolean showMenu = !(landscape && sidebarOpen) && !detail;
            menuBtn.setVisibility(showMenu ? View.VISIBLE : View.GONE);
        }
    }

    private void showCustomPage(View v) {
        // 第六十五轮：离开榜单页时立即作废仍在排队/进行中的榜单方格任务
        if (!"chart".equals(page)) chartTaskGen++;
        // 第六十二轮：设置页内部刷新（添加/删除音源等）重建前先记住当前滚动位置，避免跳回最上方
        if ("settings".equals(page) && settingsScrollRef != null && settingsScrollRef.getParent() != null) {
            settingsScrollY = settingsScrollRef.getScrollY();
        }
        listView.setVisibility(View.GONE);
        gridView.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        if (viewToggleSlot != null) viewToggleSlot.setVisibility(View.GONE);
        if ("localcat".equals(page) || "local".equals(page)) {
            // 本地二级分类页 / 本地文件夹页：圆形工具按钮显示在顶栏搜索按钮左侧
            updateLocalTools();
        } else if (localToolsSlot != null) {
            localToolsSlot.setVisibility(View.GONE);
        }
        if (favToolsSlot != null) favToolsSlot.setVisibility(View.GONE);
        if (selectingLocal) {
            resetLocalSelectState();
            if ("localcat".equals(page) || "local".equals(page)) updateLocalTools();
        }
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
        // 第六十三轮：showCustomPage 末尾会清空副标题，本地文件夹页（文件夹数 · 歌曲数）需在其后重新写入
        if ("local".equals(page)) updateLocalTools();
        updateListSortBtn();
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
        } else if ("localsongs".equals(page)) {
            // 第六十三轮：「所有本地音乐」歌曲列表：自动去重，一首歌出现在多个文件夹时只显示一次
            List<Song> raw = Library.snapshot();
            src = Library.deduped(raw);
            int dup = Math.max(0, raw.size() - src.size());
            sub = src.size() + " 首" + (dup > 0 ? " · 已自动去重 " + dup + " 首" : " · 已自动去重");
            topTitle.setText(pageTitle("localsongs"));
        } else {
            src = Library.snapshot();
            sub = src.size() + " 首 · A-Z 索引快速定位";
        }
        setTopSub(sub);
        shown.clear();
        if ("home".equals(page)) {
            // 第六十九轮：主界面按顶栏排序按钮选择排序，默认仍为歌曲名 A-Z（保持 A-Z 索引条按歌名定位）
            shown.addAll(SongSort.apply(src, prefs.homeSortMode()));
        } else if ("localsongs".equals(page)) {
            // 第六十九轮：所有本地音乐支持顶栏排序按钮，默认保持曲库原顺序
            shown.addAll(SongSort.apply(src, prefs.localSortMode()));
        } else {
            shown.addAll(src);
        }
        // 第六十二轮：重新打开列表时，缓存 / 匹配成功 / 锁定的在线歌曲直接恢复绿色√（不发起网络）
        MatchScheduler.restorePersisted(this, shown, prefs);
        adapter.localCatSize = false;
        adapter.setData(shown);
        gridAdapter.setData(shown);
        if (src.isEmpty()) {
            if ("fav".equals(page)) {
                showEmpty("还没有收藏的歌曲", "在列表点亮 ♥ 即可收藏", false, null);
            } else if ("search".equals(page)) {
                if (onlineLoading) showEmpty("正在搜索在线歌曲…", "正在同时匹配本地与在线曲库", false, null);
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
        suggestCollapsed = true;
        if (suggestToggleIcon != null) suggestToggleIcon.setIcon(Icons.CHEVRON_DOWN);
        if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
        searchEdit.setText("");
        refreshSearchSuggestions();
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
            // 第七十四轮：搜索框为空且获得焦点/点击时，在下方展开本地搜索历史记录
            List<String> hist = loadSearchHistory();
            suggestPanel.removeAllViews();
            if (hist.isEmpty()) {
                suggestPanel.setVisibility(View.GONE);
                return;
            }
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(d(16), 0, d(10), 0);
            TextView ht = tv("搜索历史", 12f, th.sub, true);
            head.addView(ht, llp(0, W, 1));
            TextView clear = tv("清空", 11.5f, th.accent, false);
            clear.setPadding(d(10), d(6), d(10), d(6));
            clear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    getSharedPreferences(SEARCH_HISTORY_PREF, MODE_PRIVATE).edit().remove("items").apply();
                    refreshSearchSuggestions();
                }
            });
            head.addView(clear);
            suggestPanel.addView(head, new LinearLayout.LayoutParams(M, d(38)));
            for (int i = 0; i < hist.size(); i++) {
                final String item = hist.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(d(16), 0, d(14), 0);
                IconView ic = new IconView(this, Icons.SEARCH, th.sub);
                row.addView(ic, new LinearLayout.LayoutParams(d(16), d(16)));
                TextView tvItem = tv(item, 14f, th.text, false);
                tvItem.setSingleLine(true);
                tvItem.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams ilp = llp(0, W, 1);
                ilp.leftMargin = d(10);
                row.addView(tvItem, ilp);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        saveSearchHistory(item);
                        query = item;
                        searchEdit.setText(item);
                        searchEdit.setSelection(item.length());
                        hideSearchSuggestions();
                    }
                });
                suggestPanel.addView(row, new LinearLayout.LayoutParams(M, d(46)));
                if (i < hist.size() - 1) {
                    View div = new View(this);
                    div.setBackgroundColor(U.alpha(th.text, 16));
                    LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(M, d(1));
                    dl.leftMargin = d(14);
                    dl.rightMargin = d(14);
                    suggestPanel.addView(div, dl);
                }
            }
            suggestPanel.setVisibility(View.VISIBLE);
            return;
        }
        if (suggestCollapsed) {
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
        // 第七十七轮：同步搜索在线公开歌单（关键词可直接匹配歌单名，如「经典歌曲500首」）
        final String rawQ = query == null ? "" : query.trim();
        if (!rawQ.equals(suggestPlQuery)) {
            final String reqQ = rawQ;
            suggestPlQuery = reqQ;
            suggestPlResults = new ArrayList<>();
            netPool.execute(new Runnable() {
                @Override
                public void run() {
                    final List<LxApi.Pl> got = LxApi.searchPlaylists(reqQ);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (reqQ.equals(suggestPlQuery) && searching) {
                                suggestPlResults = got == null ? new ArrayList<LxApi.Pl>() : got;
                                refreshSearchSuggestions();
                            }
                        }
                    });
                }
            });
        }
        int rowCount = 0;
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
            rowCount++;
            View div = new View(this);
            div.setBackgroundColor(U.alpha(th.text, 16));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(M, d(1));
            dl.leftMargin = d(14);
            dl.rightMargin = d(14);
            suggestPanel.addView(div, dl);
        }
        // 在线歌单结果
        LinearLayout plHead = new LinearLayout(this);
        plHead.setPadding(d(16), 0, d(12), 0);
        plHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView pht = tv(suggestPlResults.isEmpty() ? "正在搜索相关歌单…" : "相关歌单 / 专辑", 11.5f, th.sub, true);
        plHead.addView(pht, llp(0, W, 1));
        suggestPanel.addView(plHead, new LinearLayout.LayoutParams(M, d(34)));
        for (int i = 0; i < suggestPlResults.size() && i < 6; i++) {
            final LxApi.Pl pl = suggestPlResults.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(d(16), 0, d(12), 0);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = tv(pl.name == null ? "" : pl.name, 14f, th.text, true);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title, new LinearLayout.LayoutParams(M, W));
            String sub = "";
            if (pl.author != null && !pl.author.isEmpty()) sub = pl.author;
            if (pl.count > 0) sub += (sub.isEmpty() ? "" : " · ") + pl.count + " 首";
            if (pl.playCount != null && !pl.playCount.isEmpty()) sub += (sub.isEmpty() ? "" : " · ") + "▶ " + pl.playCount;
            TextView subTv = tv(sub, 11.3f, th.sub, false);
            subTv.setSingleLine(true);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(subTv, new LinearLayout.LayoutParams(M, W));
            row.addView(texts, llp(0, W, 1));
            TextView go = tv("打开 ›", 12f, th.accent, true);
            go.setPadding(d(10), 0, d(4), 0);
            row.addView(go);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    openLxPlaylistFromSearch(pl);
                }
            });
            suggestPanel.addView(row, new LinearLayout.LayoutParams(M, d(54)));
            rowCount++;
        }
        if (rowCount == 0) {
            suggestPanel.setVisibility(View.GONE);
            return;
        }
        suggestPanel.setVisibility(View.VISIBLE);
    }

    private void openLxPlaylistFromSearch(LxApi.Pl pl) {
        if (pl == null) return;
        hideSearchSuggestions();
        searching = false;
        query = "";
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchEdit.getWindowToken(), 0);
        searchRow.setVisibility(View.GONE);
        topBar.setVisibility(View.VISIBLE);
        playlistOpenId = -1;
        String pfm = pl.platform == null ? "" : pl.platform;
        if (LxApi.plat(pfm) == null) {
            U.toast(MainActivity.this, "该歌单来源暂不支持直接打开");
            return;
        }
        page = "playlist";
        lxPlOpenPlatform = pfm;
        lxPlOpenId = pl.id;
        lxPlOpenName = pl.name == null ? "歌单" : pl.name;
        topTitle.setText("歌单 · " + Wording.clean(lxPlOpenName));
        updateDrawerSelection("playlist");
        showCustomPage(buildPlaylistPage());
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
        // 第七十七轮：在线匹配包含这首歌的公开歌单/专辑（异步加载，不阻塞本页）
        final LinearLayout onlineBox = new LinearLayout(this);
        onlineBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams oblp = new LinearLayout.LayoutParams(M, W);
        oblp.topMargin = d(14);
        v.addView(onlineBox, oblp);
        TextView loadTv = tv("正在搜索包含这首歌的在线歌单 / 专辑…", 12f, th.sub, false);
        onlineBox.addView(loadTv, new LinearLayout.LayoutParams(M, W));
        final String[] kwArr = new String[]{songListLabel, (songListLabel + (songListArtist.isEmpty() ? "" : " " + songListArtist)).trim()};
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                List<LxApi.Pl> got = LxApi.searchPlaylists(kwArr[1]);
                if (got == null || got.isEmpty()) got = LxApi.searchPlaylists(kwArr[0]);
                final List<LxApi.Pl> res = got == null ? new ArrayList<LxApi.Pl>() : got;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        onlineBox.removeAllViews();
                        TextView oh = tv(res.isEmpty() ? "在线歌单 / 专辑：暂无匹配" : "在线歌单 / 专辑（" + res.size() + "）", 13f, th.text, true);
                        LinearLayout.LayoutParams ohlp = new LinearLayout.LayoutParams(M, W);
                        ohlp.bottomMargin = d(8);
                        onlineBox.addView(oh, ohlp);
                        for (int i = 0; i < res.size() && i < 10; i++) {
                            final LxApi.Pl pl = res.get(i);
                            LinearLayout row = new LinearLayout(MainActivity.this);
                            row.setOrientation(LinearLayout.HORIZONTAL);
                            row.setGravity(Gravity.CENTER_VERTICAL);
                            row.setPadding(d(14), d(10), d(12), d(10));
                            row.setBackground(U.roundBg(th.card, d(14), th.cardStroke, 1));
                            LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(M, W);
                            rlp2.bottomMargin = d(8);
                            LinearLayout col = new LinearLayout(MainActivity.this);
                            col.setOrientation(LinearLayout.VERTICAL);
                            TextView name = tv(pl.name == null ? "" : pl.name, 14f, th.text, true);
                            name.setSingleLine(true);
                            name.setEllipsize(TextUtils.TruncateAt.END);
                            col.addView(name, new LinearLayout.LayoutParams(M, W));
                            String sub = "";
                            LxApi.Plat pt = LxApi.plat(pl.platform == null ? "" : pl.platform);
                            if (pt != null) sub = pt.label;
                            if (pl.author != null && !pl.author.isEmpty()) sub += (sub.isEmpty() ? "" : " · ") + pl.author;
                            if (pl.count > 0) sub += (sub.isEmpty() ? "" : " · ") + pl.count + " 首";
                            TextView meta = tv(sub, 11.3f, th.sub, false);
                            meta.setSingleLine(true);
                            meta.setEllipsize(TextUtils.TruncateAt.END);
                            col.addView(meta, new LinearLayout.LayoutParams(M, W));
                            row.addView(col, llp(0, W, 1));
                            TextView go = tv("进入 ›", 12.5f, th.accent, true);
                            row.addView(go);
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View vv) {
                                    openLxPlaylistFromSearch(pl);
                                }
                            });
                            onlineBox.addView(row, rlp2);
                        }
                    }
                });
            }
        });
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        sv.setClipToPadding(false);
        return sv;
    }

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
        for (String p : mediaRuntimePerms()) if (p != null && !p.trim().isEmpty()) l.add(p);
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
        if (showHint && ("localsongs".equals(page) || "search".equals(page))) {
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
                        // 第六十三轮：本地文件夹页 / 本地二级分类页在扫描（含改名、粘贴后的重扫）完成后自动刷新
                        if ("local".equals(page)) showCustomPage(buildLocalFoldersPage());
                        if ("localcat".equals(page)) showCustomPage(buildLocalCatPage());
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
        // 第六十二轮：重建设置页时恢复滚动位置；从「无可用音源」弹窗进入时直接定位到「在线音源」区域
        // 注意：showCustomPage(buildSettingsPage()) 会先执行 buildSettingsPage 再进入 showCustomPage，
        // 所以这里必须直接从旧的 settingsScrollRef 实时读取滚动位置，不能等 showCustomPage 里记录
        if ("settings".equals(page) && settingsScrollRef != null && settingsScrollRef.getParent() != null) {
            settingsScrollY = settingsScrollRef.getScrollY();
        }
        final int restoreScrollY = settingsScrollY;
        final boolean jumpSources = settingsJumpToSources;
        settingsJumpToSources = false;
        ScrollView sv = new ScrollView(this);
        settingsScrollRef = sv;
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

        // ---------- 音效（第四十六轮恢复） ----------
        addSection(v, "音效");
        final TextView[] fxValRef = new TextView[1];
        fxValRef[0] = addValueRow(v, "音效", "均衡器预设 / MAX 音乐厅氛围 / V3 混响 / 压限器，播放页实时生效",
                AudioFx.name(prefs.fxPreset()), new Runnable() {
                    @Override
                    public void run() {
                        FxDialog.show(root, th, prefs, svc, new Runnable() {
                            @Override
                            public void run() {
                                if (fxValRef[0] != null) fxValRef[0].setText(AudioFx.name(prefs.fxPreset()));
                            }
                        });
                    }
                });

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

        // ---------- 在线音源（底层兼容 LX Music 与 MusicFree 两种协议，默认协议首次启动时选择） ----------
        final int srcSectionIdx = v.getChildCount();
        addSection(v, "在线音源（需手动添加）");
        final boolean mfMode = prefs.sourceProtocol() == Prefs.PROTOCOL_MF;
        addValueRow(v, "音源协议",
                "当前：" + (mfMode ? "MusicFree 插件（支持 7 家平台账号扫码登录；榜单、歌单、搜索优先走插件）" : "LX 音源（JS 脚本 / URL 模板）")
                        + "\n两种协议底层都兼容，切换不会删除已导入的音源",
                mfMode ? "MusicFree" : "LX", new Runnable() {
                    @Override
                    public void run() {
                        showProtocolChooser(false);
                    }
                });
        TextView srcTip = tv(mfMode
                ? "本软件不内置任何在线音源。请自行导入 MusicFree 插件（.js）、订阅（.json）或 txt 地址列表；登录对应平台账号后扫码即可自动保存凭据；所有在线内容均由你自行添加的音源提供。"
                : "本软件不内置任何在线音源。请自行手动添加音源脚本（.js）或 URL 模板，并确保来源合法；在线歌曲、歌单与榜单仅使用你手动添加并启用的音源匹配播放地址，未匹配到会自动跳过当前歌曲。", 11.5f, th.sub, false);
        srcTip.setLineSpacing(0f, 1.2f);
        srcTip.setPadding(d(6), 0, d(6), d(2));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(M, W);
        stlp.topMargin = d(2);
        v.addView(srcTip, stlp);
        if (mfMode) {
            buildMfSourceSettings(v);
        } else {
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
            addValueRow(v, "添加自定义音源", "支持音源脚本链接（.js）或 URL 模板，也可从 txt / json 文件批量导入；名称不填时自动获取", "添加", new Runnable() {
                @Override
                public void run() {
                    showCustomSourceDialog();
                }
            });
        }
        addSourceTimeoutSlider(v);
        addIntSliderCard(v, "同时解析数量",
                "当前列表自动匹配时，一次从当前歌曲向前/向后顺带解析多少首；1 ~ 10 首，默认 3 首；数值越大越耗流量、越容易被音源限流",
                prefs.matchParseCount(), 1, 10, "首", new IntSetter() {
                    @Override
                    public void set(int x) {
                        prefs.setMatchParseCount(x);
                    }
                });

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
        addValueRow(v, "下载目录", "下载歌曲保存的完整目录（点击可手动修改或选择文件夹）\n当前：" + Downloader.displayDir(this, prefs),
                "修改", new Runnable() {
                    @Override
                    public void run() {
                        showDownloadDirDialog();
                    }
                });

        // ---------- 本地 ----------
        addSection(v, "本地");
        addValueRow(v, "扫描目录", "留空为全部目录；可点选文件夹或填写路径关键词，多个关键词用逗号分隔（如 music,download）",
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
        // 第六十二轮：布局完成后恢复滚动位置 / 定位到在线音源区域
        // 用 OnGlobalLayoutListener 而不是 sv.post：post 可能早于首次 measure/layout，此时内容高度为 0，scrollTo 会被夹回顶部
        final int anchorIdx = (jumpSources && srcSectionIdx < v.getChildCount()) ? srcSectionIdx : -1;
        sv.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                if (v.getHeight() <= 0 || sv.getHeight() <= 0) return;
                sv.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                int y;
                if (anchorIdx >= 0 && anchorIdx < v.getChildCount()) {
                    y = Math.max(0, v.getChildAt(anchorIdx).getTop() - d(6));
                } else {
                    y = Math.max(0, restoreScrollY);
                }
                sv.scrollTo(0, y);
                settingsScrollY = sv.getScrollY();
            }
        });
        return sv;
    }

    /** 主题色卡（沿用极速桌面做法）：16+1 个圆点，前 17 个为预设色，最后一个是彩虹圆「＋」打开自定义取色。 */
    private void addThemeColorCard(LinearLayout parent) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        int cardPad = d(14);
        wrap.setPadding(cardPad, d(10), cardPad, d(12));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(wrap, wlp);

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
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        int cardPad = d(14);
        wrap.setPadding(cardPad, d(10), cardPad, d(12));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(wrap, wlp);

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
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        card.setPadding(d(16), d(12), d(16), d(10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(card, clp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv("超时匹配", 14.5f, th.text, true));
        TextView sum = tv("音源匹配超时时间，1s ~ 10s，默认 5s；超过时限仍未匹配到直接跳过当前歌曲", 11.2f, th.sub, false);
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
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        card.setPadding(d(16), d(12), d(16), d(10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(card, clp);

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
        tip.setPadding(d(16), d(0), d(16), d(10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(tip, tlp);
    }

    private void addLyricFontSlider(LinearLayout parent) {
        final int cur = Math.max(8, Math.min(108, prefs.lyricFontSize()));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        card.setPadding(d(16), d(12), d(16), d(8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(card, clp);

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
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        card.setPadding(d(16), d(12), d(16), d(8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(card, clp);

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
        LinearLayout cardTarget = settingsGroupTarget(parent);
        settingsGroupRowStart();
        card.setPadding(d(16), d(12), d(16), d(10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
        cardTarget.addView(card, clp);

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
        t.setPadding(d(10), 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        lp.topMargin = d(16);
        lp.bottomMargin = d(2);
        parent.addView(t, lp);
        // 第六十四轮：新分组开始；分组容器延迟到第一行时创建，分组内所有行共用一张大圆角卡片背景（行间细分隔线）
        settingsGroup = null;
        settingsGroupRows = 0;
    }

    /** 取得当前分组的容器（同组行放进去），不存在时追加到 parent 末尾创建一张圆角大卡片。 */
    private LinearLayout settingsGroupTarget(LinearLayout parent) {
        if (settingsGroup == null || settingsGroup.getParent() == null) {
            LinearLayout g = new LinearLayout(this);
            g.setOrientation(LinearLayout.VERTICAL);
            g.setBackground(U.roundBg(U.alpha(th.card, th.dark ? 230 : 255), d(16), th.cardStroke, 1));
            g.setClipToOutline(true);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(M, W);
            glp.topMargin = d(8);
            parent.addView(g, glp);
            settingsGroup = g;
            settingsGroupRows = 0;
        }
        return settingsGroup;
    }

    /** 同组内新增一项前调用：第一项不加，之后每项前加一条左右留白的细分隔线。 */
    private void settingsGroupRowStart() {
        if (settingsGroup == null) return;
        if (settingsGroupRows > 0) {
            View div = new View(this);
            div.setBackgroundColor(U.alpha(th.text, th.dark ? 24 : 14));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(M, Math.max(1, Math.round(d(0.8f))));
            dlp.leftMargin = d(16);
            dlp.rightMargin = d(16);
            settingsGroup.addView(div, dlp);
        }
        settingsGroupRows++;
    }

    private LinearLayout settingsCard(LinearLayout parent) {
        LinearLayout target = settingsGroupTarget(parent);
        settingsGroupRowStart();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(d(16), d(12), d(14), d(12));
        row.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M, W);
        target.addView(row, lp);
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
        // 第六十二轮：支持从本地 .txt（每行「名称：链接」）或 .json 文件批量导入音源
        TextView importFileBtn = tv("从 txt / json 文件导入音源", 13.2f, th.accent, true);
        importFileBtn.setGravity(Gravity.CENTER);
        importFileBtn.setPadding(d(12), d(10), d(12), d(10));
        importFileBtn.setBackground(U.roundBg(th.chipBg, d(10), th.chipStroke, 1));
        importFileBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                pickSourceFile();
            }
        });
        LinearLayout.LayoutParams iflp = new LinearLayout.LayoutParams(M, W);
        iflp.topMargin = d(10);
        wrap.addView(importFileBtn, iflp);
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
                .message("支持 JS 音源脚本链接（.js）或音源接口 URL 模板，也可从 txt（每行「名称：链接」）/ json 文件批量导入；名称留空时自动从脚本 / 网页获取")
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

    // ==================== 第六十二轮：从 txt / json 文件批量导入音源 ====================

    private void pickSourceFile() {
        try {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "application/json", "*/*"});
            startActivityForResult(Intent.createChooser(it, "选择音源文件（.txt / .json）"), REQ_SOURCE_FILE);
        } catch (Throwable t) {
            try {
                Intent it = new Intent(Intent.ACTION_GET_CONTENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("*/*");
                startActivityForResult(Intent.createChooser(it, "选择音源文件（.txt / .json）"), REQ_SOURCE_FILE);
            } catch (Throwable t2) {
                U.toast(this, "无法打开文件选择器");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MF_FILE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) handleMfFileResult(data.getData());
            return;
        }
        if (requestCode == REQ_DIR_DOWNLOAD || requestCode == REQ_DIR_SCAN) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            String path = treeUriToPath(data.getData());
            if (path == null || path.isEmpty()) {
                U.toast(this, "无法读取所选文件夹路径，请手动填写");
                return;
            }
            if (requestCode == REQ_DIR_DOWNLOAD) {
                prefs.setDownloadDir(path);
                refreshSettingsIfVisible();
                U.toast(this, "下载目录已改为：" + Downloader.displayDir(this, prefs));
            } else {
                prefs.setScanFolders(path);
                scanAsync();
                refreshSettingsIfVisible();
                U.toast(this, "扫描目录已改为：" + path);
            }
            return;
        }
        if (requestCode != REQ_SOURCE_FILE || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        U.toast(this, "正在读取音源文件…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text = null;
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(uri);
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    text = new String(bo.toByteArray(), "UTF-8");
                } catch (Throwable ignored) {
                }
                String trimmed = text == null ? "" : text.trim();
                if (trimmed.startsWith("\uFEFF")) trimmed = trimmed.substring(1).trim();
                List<String[]> lxPairs = new ArrayList<>();
                List<String[]> mfPairs = new ArrayList<>();
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    lxPairs = parseSourceFile(trimmed);
                } else {
                    splitTxtSourceLists(text, TXT_SEC_LX, lxPairs, mfPairs);
                    if (lxPairs.isEmpty() && mfPairs.isEmpty()) lxPairs = parseSourceFile(text);
                }
                if (lxPairs.isEmpty() && mfPairs.isEmpty()) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) U.toast(MainActivity.this, "文件中未找到可用的 http/https 音源链接");
                        }
                    });
                    return;
                }
                // 去重（与已有音源 URL 比对）后批量添加，名称为空时自动获取
                List<SourceApi.Custom> existing = SourceApi.loadCustom(prefs);
                java.util.HashSet<String> seen = new java.util.HashSet<>();
                for (SourceApi.Custom c : existing) {
                    if (c != null && c.url != null) seen.add(c.url.trim());
                }
                final int lxAdded = addLxSourcePairs(lxPairs, seen);
                final int lxDup = lxPairs.size() - lxAdded;
                int mfAdded = 0, mfSkipped = 0;
                for (String[] pr : mfPairs) {
                    String u = pr == null || pr.length < 2 || pr[1] == null ? "" : pr[1].trim();
                    if (u.isEmpty()) continue;
                    MusicFreeManager.ImportResult mr = MusicFreeManager.importUrl(getApplicationContext(), u);
                    mfAdded += mr.added;
                    if (mr.added == 0) mfSkipped++;
                }
                final int fMfAdded = mfAdded, fMfSkipped = mfSkipped;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        U.toast(MainActivity.this, sourceImportSummary(lxAdded, lxDup, fMfAdded, fMfSkipped));
                        refreshSettingsIfVisible();
                    }
                });
            }
        }, "source-file-import").start();
    }

    private static final int TXT_SEC_NONE = 0, TXT_SEC_LX = 1, TXT_SEC_MF = 2;

    /** 第七十一轮：把混合 txt 按「落雪LX协议 / MusicFree协议」分组，分别导入两种音源。 */
    private static void splitTxtSourceLists(String raw, int defaultMode, List<String[]> lxOut, List<String[]> mfOut) {
        if (raw == null) return;
        String text = raw;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        int mode = TXT_SEC_NONE;
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine == null ? "" : rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
            int h = line.indexOf("http://");
            int h2 = line.indexOf("https://");
            int idx = h < 0 ? h2 : (h2 < 0 ? h : Math.min(h, h2));
            if (idx < 0) {
                String low = line.toLowerCase(java.util.Locale.ROOT);
                if (low.contains("musicfree") || low.contains("music free") || low.contains("mf协议") || low.contains("mf 协议")) {
                    mode = TXT_SEC_MF;
                } else if (low.contains("落雪") || low.contains("洛雪") || low.contains("lx协议") || low.contains("lx 协议") || low.equals("lx")) {
                    mode = TXT_SEC_LX;
                }
                continue;
            }
            String url = line.substring(idx).trim();
            int sp = url.indexOf(' ');
            if (sp > 0) url = url.substring(0, sp).trim();
            if (!looksLikeSourceUrl(url)) continue;
            String name = line.substring(0, idx).trim();
            name = name.replaceAll("[\"'“”‘’]", "");
            name = name.replaceAll("[:：\\-—–|｜\\s]+$", "").replaceAll("^[\\-—–|｜\\s]+", "").trim();
            int m = mode == TXT_SEC_NONE ? defaultMode : mode;
            if (m == TXT_SEC_LX) lxOut.add(new String[]{name, url});
            else mfOut.add(new String[]{name, url});
        }
    }

    private int addLxSourcePairs(List<String[]> pairs, java.util.HashSet<String> seen) {
        if (pairs == null) return 0;
        int added = 0;
        for (String[] pr : pairs) {
            String url = pr == null || pr.length < 2 || pr[1] == null ? "" : pr[1].trim();
            if (url.isEmpty() || !seen.add(url)) continue;
            String name = pr[0] == null ? "" : pr[0].trim();
            if (name.isEmpty()) name = SourceApi.suggestName(url);
            SourceApi.addCustom(prefs, name, url);
            SourceApi.setEnabled(prefs, "custom:" + url, true);
            added++;
        }
        return added;
    }

    private static String sourceImportSummary(int lxAdded, int lxDup, int mfAdded, int mfSkipped) {
        StringBuilder sb = new StringBuilder("已导入：");
        sb.append("LX 音源 ").append(lxAdded).append(" 个");
        sb.append("、MusicFree 音源 ").append(mfAdded).append(" 个");
        int skip = lxDup + mfSkipped;
        if (skip > 0) sb.append("（跳过重复/失败 ").append(skip).append(" 个）");
        return sb.toString();
    }

    private static boolean looksLikeSourceUrl(String v) {
        if (v == null) return false;
        String s = v.trim();
        if (!(s.startsWith("http://") || s.startsWith("https://"))) return false;
        return s.length() >= 10 && s.length() <= 400 && !s.contains(" ") && !s.contains("\n");
    }

    /** 自动识别：内容以 { 或 [ 开头按 JSON 解析，否则按 txt（每行「名称：链接」或单独链接）解析。 */
    private static List<String[]> parseSourceFile(String raw) {
        List<String[]> out = new ArrayList<>();
        if (raw == null) return out;
        String text = raw.trim();
        if (text.startsWith("\uFEFF")) text = text.substring(1).trim();
        if (text.startsWith("{") || text.startsWith("[")) {
            try {
                Object node = new org.json.JSONTokener(text).nextValue();
                harvestSourceJson(node, null, out);
                if (!out.isEmpty()) return dedupePairs(out);
            } catch (Throwable ignored) {
            }
        }
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine == null ? "" : rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
            int h = line.indexOf("http://");
            int h2 = line.indexOf("https://");
            int idx = h < 0 ? h2 : (h2 < 0 ? h : Math.min(h, h2));
            if (idx < 0) continue;
            String url = line.substring(idx).trim();
            int sp = url.indexOf(' ');
            if (sp > 0) url = url.substring(0, sp).trim();
            if (!looksLikeSourceUrl(url)) continue;
            String name = line.substring(0, idx).trim();
            name = name.replaceAll("[\"'“”‘’]", "");
            name = name.replaceAll("[:：\\-—–|｜\\s]+$", "").replaceAll("^[\\-—–|｜\\s]+", "").trim();
            out.add(new String[]{name, url});
        }
        return dedupePairs(out);
    }

    private static List<String[]> dedupePairs(List<String[]> list) {
        List<String[]> res = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (String[] p : list) {
            if (p == null || p.length < 2 || p[1] == null) continue;
            String u = p[1].trim();
            if (u.isEmpty() || !seen.add(u)) continue;
            res.add(new String[]{p[0] == null ? "" : p[0].trim(), u});
        }
        return res;
    }

    /** 递归收集 JSON 中的音源条目：数组 [ {name,url} ]、对象映射 {名称:链接}、嵌套 sources/list/plugins 等都兼容。 */
    private static void harvestSourceJson(Object node, String hintName, List<String[]> out) {
        if (node == null) return;
        if (node instanceof org.json.JSONArray) {
            org.json.JSONArray arr = (org.json.JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                Object it = arr.opt(i);
                if (it instanceof String) {
                    String s = ((String) it).trim();
                    if (looksLikeSourceUrl(s)) out.add(new String[]{null, s});
                } else {
                    harvestSourceJson(it, null, out);
                }
            }
            return;
        }
        if (node instanceof org.json.JSONObject) {
            org.json.JSONObject o = (org.json.JSONObject) node;
            String url = null;
            String[] urlKeys = {"url", "src", "link", "scriptUrl", "script", "source", "api"};
            for (String k : urlKeys) {
                Object v = o.opt(k);
                if (v instanceof String && looksLikeSourceUrl((String) v)) {
                    url = ((String) v).trim();
                    break;
                }
            }
            if (url != null) {
                String nm = null;
                String[] nameKeys = {"name", "title", "label", "id", "author"};
                for (String k : nameKeys) {
                    Object v = o.opt(k);
                    if (v instanceof String && !((String) v).trim().isEmpty()) {
                        nm = ((String) v).trim();
                        break;
                    }
                }
                if (nm == null) nm = hintName == null ? "" : hintName;
                out.add(new String[]{nm, url});
                return;
            }
            java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object v = o.opt(k);
                if (v instanceof String && looksLikeSourceUrl((String) v)) {
                    out.add(new String[]{k == null ? "" : k.trim(), ((String) v).trim()});
                } else if (v instanceof org.json.JSONObject || v instanceof org.json.JSONArray) {
                    harvestSourceJson(v, k, out);
                }
            }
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
        // 第八十四轮：支持系统文件夹选择器直接选扫描目录
        final AppDialog[] dlgRef = new AppDialog[1];
        TextView pickBtn = tv("选择文件夹", 13.2f, th.accent, true);
        pickBtn.setGravity(Gravity.CENTER);
        pickBtn.setPadding(d(12), d(10), d(12), d(10));
        pickBtn.setBackground(U.roundBg(th.chipBg, d(10), th.chipStroke, 1));
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                pickFolder(REQ_DIR_SCAN);
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(M, W);
        plp.topMargin = d(10);
        wrap.addView(pickBtn, plp);
        AppDialog sdlg = AppDialog.create(this, th)
                .title("扫描目录")
                .message("可填写路径关键词（多个用逗号分隔），或点「选择文件夹」只扫描指定文件夹；留空为全部目录。")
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
                });
        dlgRef[0] = sdlg;
        sdlg.show(root);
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
        // 第八十四轮：支持系统文件夹选择器直接选下载目录
        final AppDialog[] dlgRef = new AppDialog[1];
        TextView pickBtn = tv("选择文件夹", 13.2f, th.accent, true);
        pickBtn.setGravity(Gravity.CENTER);
        pickBtn.setPadding(d(12), d(10), d(12), d(10));
        pickBtn.setBackground(U.roundBg(th.chipBg, d(10), th.chipStroke, 1));
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                pickFolder(REQ_DIR_DOWNLOAD);
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(M, W);
        plp.topMargin = d(10);
        wrap.addView(pickBtn, plp);
        AppDialog ddlg = AppDialog.create(this, th)
                .title("下载目录")
                .message("可填写相对存储根目录的路径（如 Download/极速音乐），或完整路径（如 /storage/emulated/0/Download/极速音乐）；也可点「选择文件夹」。当前完整目录：" + Downloader.displayDir(this, prefs))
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
                });
        dlgRef[0] = ddlg;
        ddlg.show(root);
    }

    /** 第八十四轮：系统文件夹选择器（与导入音源选本地文件一样走系统选择器）。 */
    private void pickFolder(int requestCode) {
        try {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(it, requestCode);
        } catch (Throwable t) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), requestCode);
            } catch (Throwable t2) {
                U.toast(this, "当前系统不支持文件夹选择器，请手动填写路径");
            }
        }
    }

    /** 把系统文件夹选择器返回的 tree URI 转成真实存储路径。 */
    private static String treeUriToPath(Uri uri) {
        if (uri == null) return null;
        String docId = null;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                docId = android.provider.DocumentsContract.getTreeDocumentId(uri);
            }
        } catch (Throwable ignored) {
        }
        if (docId == null || docId.isEmpty()) {
            String p = uri.getPath();
            if (p != null) {
                int idx = p.indexOf("/tree/");
                if (idx >= 0) docId = p.substring(idx + 6);
            }
        }
        if (docId == null || docId.isEmpty()) return null;
        try {
            docId = Uri.decode(docId);
        } catch (Throwable ignored) {
        }
        int colon = docId.indexOf(':');
        String vol = colon < 0 ? "primary" : docId.substring(0, colon);
        String rel = colon < 0 ? docId : docId.substring(colon + 1);
        while (rel.startsWith("/")) rel = rel.substring(1);
        while (rel.endsWith("/") && rel.length() > 1) rel = rel.substring(0, rel.length() - 1);
        String base;
        if ("primary".equalsIgnoreCase(vol)) {
            base = android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
        } else if ("home".equalsIgnoreCase(vol)) {
            base = "/storage/emulated/0/Documents";
        } else if ("root".equalsIgnoreCase(vol)) {
            base = "/storage";
        } else {
            base = "/storage/" + vol;
        }
        return rel.isEmpty() ? base : base + "/" + rel;
    }

    // ==================== 页面内容：在线榜单 / 下载 / 占位 / 权限 / 关于 ====================

/** 在线榜单：平台切换 + 方格榜单网格（每个格子是一个榜单）。 */
    private View buildChartPage() {
        // 每次重建榜单页（含切换平台/点开榜单详情）都作废旧方格页正在跑的封面/数量任务
        chartTaskGen++;
        if (chartOpenBoard != null) {
            chartCoverViews.clear();
            chartCountViews.clear();
            final LxApi.Board open = chartOpenBoard;
            View content = buildChartDetail(open);
            ChartRefreshView rv = new ChartRefreshView(this);
            rv.setContent(content, new ChartRefreshOnRefresh() {
                @Override
                public void onRefresh() {
                    final String k = boardKey(open);
                    if (k.equals(chartLoadingKey)) {
                        U.toast(MainActivity.this, "正在加载榜单，请稍候…");
                        if (chartRefresh != null) chartRefresh.finishRefresh();
                        return;
                    }
                    // 第八十五轮：下拉刷新保留旧榜单，后台强制刷新；成功替换并提示，失败保留旧缓存
                    chartRefreshKey = k;
                    Long oldAt = chartCacheAt.get(k);
                    chartRefreshTried.put(k, oldAt == null ? 0L : oldAt);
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
        chartCoverLoading.clear();
        chartCountLoading.clear();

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
                clearChartCacheAll();
                chartCoverCache.clear();
                chartCoverLoading.clear();
                chartCountCache.clear();
                chartCountLoading.clear();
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
        boolean detail = chartOpenBoard != null;
        int n = LxApi.PLATS.length + (detail ? 1 : 0);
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
                    clearChartCacheAll();
                    chartCoverCache.clear();
                    chartCountCache.clear();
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
        if (detail) addPlSortCircle(chartToolsSlot, sz, gap);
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
        if (cachedCover == null) {
            String savedCover = chartMetaGet("c_" + key);
            if (savedCover != null) {
                cachedCover = savedCover;
                chartCoverCache.put(key, savedCover);
            }
        }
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
        if (cntCached == null) {
            String savedCnt = chartMetaGet("n_" + key);
            if (savedCnt != null) {
                try {
                    int n = Integer.parseInt(savedCnt);
                    if (n > 0) {
                        cntCached = n;
                        chartCountCache.put(key, n);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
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
                if (cur != null && cur.isAttachedToWindow() && key.equals(cur.getTag())) {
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
        final int gen = chartTaskGen;
        chartCoverPool.execute(new Runnable() {
            @Override
            public void run() {
                if (gen != chartTaskGen || !"chart".equals(page) || chartOpenBoard != null) return;
                final String url = LxApi.boardCover(board);
                if (gen != chartTaskGen || !"chart".equals(page) || chartOpenBoard != null) return;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != chartTaskGen) return;
                        chartCoverLoading.remove(key);
                        chartCoverCache.put(key, url == null ? "" : url);
                        chartMetaPut("c_" + key, url == null ? "" : url);
                        if (url != null && !url.isEmpty() && chartOpenBoard == null && "chart".equals(page)) {
                            ImageView iv = chartCoverViews.get(key);
                            if (iv != null && key.equals(iv.getTag()) && iv.isAttachedToWindow()) loadChartTileCover(iv, key, url);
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
        final int gen = chartTaskGen;
        chartCountPool.execute(new Runnable() {
            @Override
            public void run() {
                if (gen != chartTaskGen || !"chart".equals(page) || chartOpenBoard != null) return;
                final int n = LxApi.boardCount(board);
                if (gen != chartTaskGen || !"chart".equals(page) || chartOpenBoard != null) return;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != chartTaskGen) return;
                        chartCountLoading.remove(key);
                        if (n > 0) {
                            chartCountCache.put(key, n);
                            chartMetaPut("n_" + key, String.valueOf(n));
                            TextView tv = chartCountViews.get(key);
                            if (tv != null && tv.isAttachedToWindow() && chartOpenBoard == null && "chart".equals(page)) {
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

    // ==================== 第八十五轮：榜单二级缓存（内存 + 磁盘 + 封面/数量元数据） ====================

    private android.content.SharedPreferences chartMetaPrefs() {
        if (chartMetaPrefs == null) chartMetaPrefs = getSharedPreferences("fastmusic_chart_meta", MODE_PRIVATE);
        return chartMetaPrefs;
    }

    private String chartMetaGet(String k) {
        try {
            return chartMetaPrefs().getString(k, null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void chartMetaPut(String k, String v) {
        try {
            chartMetaPrefs().edit().putString(k, v == null ? "" : v).apply();
        } catch (Throwable ignored) {
        }
    }

    private java.io.File chartCacheDir() {
        java.io.File dir = new java.io.File(getFilesDir(), "chartcache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private java.io.File chartCacheFile(String key) {
        return new java.io.File(chartCacheDir(), "chart_" + OnlineCache.md5(key == null ? "" : key) + ".json");
    }

    /** 读取榜单缓存：先内存，再磁盘（跨启动恢复上次榜单）。 */
    private List<Song> chartCacheGet(String key) {
        if (key == null) return null;
        List<Song> mem = chartCache.get(key);
        if (mem != null && !mem.isEmpty()) return mem;
        List<Song> disk = chartCacheReadDisk(key);
        if (disk != null && !disk.isEmpty()) {
            chartCache.put(key, disk);
            java.io.File f = chartCacheFile(key);
            chartCacheAt.put(key, f.exists() ? f.lastModified() : System.currentTimeMillis());
            return disk;
        }
        return null;
    }

    private List<Song> chartCacheReadDisk(String key) {
        java.io.File f = chartCacheFile(key);
        if (!f.exists() || f.length() <= 0 || f.length() > 4 * 1024 * 1024) return null;
        java.io.BufferedReader br = null;
        try {
            br = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            JSONArray arr = new JSONArray(sb.toString());
            List<Song> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Song s = new Song();
                s.online = true;
                s.id = o.optLong("id", 0L);
                s.title = o.optString("title", "");
                s.artist = o.optString("artist", "");
                s.album = o.optString("album", "");
                s.durationMs = o.optLong("durationMs", 0L);
                s.coverUrl = o.optString("coverUrl", "");
                s.source = o.optString("source", "");
                s.playCount = o.optLong("playCount", 0L);
                s.onlinePlatform = o.optString("onlinePlatform", "");
                s.onlineKeyId = o.optString("onlineKeyId", "");
                s.mfPluginKey = o.optString("mfPluginKey", "");
                s.mfPlatform = o.optString("mfPlatform", "");
                s.mfItemJson = o.optString("mfItemJson", "");
                if (!s.title.isEmpty()) out.add(s);
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (br != null) try { br.close(); } catch (Throwable ignored) {}
        }
    }

    /** 榜单写盘在后台线程执行，先写临时文件再改名，避免写到一半被杀进程损坏缓存。 */
    private void chartCacheSaveDisk(final String key, final List<Song> list) {
        if (key == null || list == null || list.isEmpty()) return;
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                java.io.File dir = chartCacheDir();
                java.io.File tmp = new java.io.File(dir, "chart_" + OnlineCache.md5(key) + ".tmp");
                java.io.File dst = chartCacheFile(key);
                java.io.Writer w = null;
                try {
                    JSONArray arr = new JSONArray();
                    for (Song s : list) {
                        if (s == null) continue;
                        JSONObject o = new JSONObject();
                        o.put("id", s.id);
                        o.put("title", s.title == null ? "" : s.title);
                        o.put("artist", s.artist == null ? "" : s.artist);
                        o.put("album", s.album == null ? "" : s.album);
                        o.put("durationMs", s.durationMs);
                        o.put("coverUrl", s.coverUrl == null ? "" : s.coverUrl);
                        o.put("source", s.source == null ? "" : s.source);
                        o.put("playCount", s.playCount);
                        o.put("onlinePlatform", s.onlinePlatform == null ? "" : s.onlinePlatform);
                        o.put("onlineKeyId", s.onlineKeyId == null ? "" : s.onlineKeyId);
                        o.put("mfPluginKey", s.mfPluginKey == null ? "" : s.mfPluginKey);
                        o.put("mfPlatform", s.mfPlatform == null ? "" : s.mfPlatform);
                        o.put("mfItemJson", s.mfItemJson == null ? "" : s.mfItemJson);
                        arr.put(o);
                    }
                    w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(tmp), "UTF-8");
                    w.write(arr.toString());
                    w.flush();
                    w.close();
                    w = null;
                    if (dst.exists()) dst.delete();
                    tmp.renameTo(dst);
                } catch (Throwable ignored) {
                    try { if (w != null) w.close(); } catch (Throwable ignored2) {}
                }
            }
        });
    }

    /** 清空全部榜单内存/磁盘缓存 + 封面/数量元数据（下拉刷新榜单广场或长按平台按钮时调用）。 */
    private void clearChartCacheAll() {
        chartCache.clear();
        chartCacheAt.clear();
        chartRefreshTried.clear();
        chartRefreshKey = null;
        try {
            java.io.File[] files = chartCacheDir().listFiles();
            if (files != null) for (java.io.File f : files) f.delete();
        } catch (Throwable ignored) {
        }
        try {
            chartMetaPrefs().edit().clear().apply();
        } catch (Throwable ignored) {
        }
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
                    startPlayWithName(SongSort.apply(cur, prefs.plSortMode()), 0, source);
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
        // 第八十五轮：榜单先读内存/磁盘缓存立即展示，缓存过期或不存在时再后台刷新
        List<Song> cached = chartCacheGet(key);
        renderBoardDetail(board);
        boolean loading = key.equals(chartLoadingKey);
        if (cached == null && !loading) {
            loadBoardAsync(board);
        } else if (cached != null && !loading) {
            Long atObj = chartCacheAt.get(key);
            long cachedAt = atObj == null ? 0L : atObj;
            boolean stale = cachedAt <= 0 || System.currentTimeMillis() - cachedAt > CHART_CACHE_TTL;
            Long tried = chartRefreshTried.get(key);
            if (stale && (tried == null || tried.longValue() != cachedAt)) {
                chartRefreshTried.put(key, cachedAt);
                loadBoardAsync(board);
            }
        }
        return v;
    }

    private void loadBoardAsync(final LxApi.Board board) {
        final String key = boardKey(board);
        if (key.equals(chartLoadingKey)) return;
        chartLoadingKey = key;
        if (chartListContainer != null) renderBoardDetail(board);
        final boolean manual = key.equals(chartRefreshKey);
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                // 第八十五轮：榜单请求偶发超时自动重试一次，避免车机弱网误判为空榜
                List<Song> res = LxApi.board(board);
                if ((res == null || res.isEmpty())) {
                    try { Thread.sleep(500L); } catch (Throwable ignored) {}
                    res = LxApi.board(board);
                }
                final List<Song> got = res == null ? new ArrayList<Song>() : res;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(chartLoadingKey)) chartLoadingKey = null;
                        final boolean isManual = manual && key.equals(chartRefreshKey);
                        if (isManual) {
                            chartRefreshKey = null;
                            if (chartRefresh != null) chartRefresh.finishRefresh();
                        }
                        if (!got.isEmpty()) {
                            chartCache.put(key, got);
                            chartCacheAt.put(key, System.currentTimeMillis());
                            chartRefreshTried.remove(key);
                            chartCacheSaveDisk(key, got);
                            // 榜单歌曲数量与列表一致，顺便持久化右下角数量
                            chartCountCache.put(key, got.size());
                            chartMetaPut("n_" + key, String.valueOf(got.size()));
                            if (isManual) U.toast(MainActivity.this, "榜单已刷新");
                        } else if (isManual) {
                            U.toast(MainActivity.this, "榜单刷新失败，请稍后重试");
                        }
                        if ("chart".equals(page) && chartOpenBoard != null && key.equals(boardKey(chartOpenBoard))) {
                            if (chartListContainer != null) renderBoardDetail(board);
                            if (got.isEmpty() && !isManual) {
                                LxApi.Plat p = LxApi.plat(board.platform);
                                U.toast(MainActivity.this, "「" + (p == null ? "" : p.label) + " · " + board.name + "」加载失败，请稍后重试");
                            }
                        }
                    }
                });
            }
        });
    }

    /** 第六十五轮：二级列表（榜单/平台歌单/我的歌单）分批渐进渲染，首批 12 行，滑近底部再追加，主线程不再一次建几百上千行。 */
    private final class DetailPager {
        final LinearLayout container;
        final List<Song> list;
        final String source;
        final int gen;
        int next = 0;
        TextView footer;
        boolean scheduled = false;
        ScrollView scroll;

        DetailPager(LinearLayout container, List<Song> list, String source) {
            this.container = container;
            this.list = list;
            this.source = source;
            this.gen = ++detailPagerGen;
        }

        void start() {
            container.removeAllViews();
            detailRowUpdaters.clear();
            CoverLoader.cancelThumbPending();
            addRows(DETAIL_BATCH);
            if (next >= list.size()) return;
            footer = new TextView(MainActivity.this);
            footer.setText("继续上滑加载更多…");
            footer.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(MainActivity.this, 12f));
            footer.setTextColor(th.sub);
            footer.setGravity(Gravity.CENTER);
            footer.setPadding(0, d(14), 0, d(18));
            container.addView(footer, new LinearLayout.LayoutParams(M, W));
            container.post(new Runnable() {
                @Override
                public void run() {
                    if (gen != detailPagerGen || !container.isAttachedToWindow()) return;
                    scroll = findScrollParent(container);
                    if (scroll == null) return;
                    scroll.getViewTreeObserver().addOnScrollChangedListener(new android.view.ViewTreeObserver.OnScrollChangedListener() {
                        @Override
                        public void onScrollChanged() {
                            check();
                        }
                    });
                    check();
                }
            });
        }

        void addRows(int count) {
            int insertAt = footer == null ? -1 : container.indexOfChild(footer);
            for (int k = 0; k < count && next < list.size(); k++, next++) {
                View row = buildUnifiedSongRow(next, list.get(next), list, source);
                if (insertAt >= 0) {
                    container.addView(row, insertAt);
                    insertAt++;
                } else {
                    container.addView(row);
                }
            }
            if (next >= list.size()) {
                if (footer != null && footer.getParent() == container) container.removeView(footer);
                footer = null;
            }
        }

        void check() {
            if (scheduled || gen != detailPagerGen || next >= list.size() || !container.isAttachedToWindow()) return;
            if (scroll == null) scroll = findScrollParent(container);
            if (scroll == null) return;
            View child = scroll.getChildCount() > 0 ? scroll.getChildAt(0) : null;
            if (child == null || child.getHeight() <= 0) {
                // 首帧布局还没完成，稍后再检查
                container.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        check();
                    }
                }, 80L);
                return;
            }
            int remain = child.getHeight() - (scroll.getScrollY() + scroll.getHeight());
            // 第七十五轮：提前在离底部还有 1400dp 时同步追加，不等下一次 16ms 消息循环，
            // 避免快速甩动时先滑到当前已构建行的底部被系统/拉伸截停（看起来像列表往回退）。
            int guard = 0;
            while (remain <= d(1400) && next < list.size() && guard < 12 && gen == detailPagerGen && container.isAttachedToWindow()) {
                addRows(DETAIL_BATCH);
                guard++;
                child = scroll.getChildCount() > 0 ? scroll.getChildAt(0) : null;
                if (child == null) break;
                remain = child.getHeight() - (scroll.getScrollY() + scroll.getHeight());
            }
        }

        void schedule() {
            check();
        }
    }

    private static ScrollView findScrollParent(View v) {
        android.view.ViewParent p = v == null ? null : v.getParent();
        while (p != null) {
            if (p instanceof ScrollView) return (ScrollView) p;
            p = p.getParent();
        }
        return null;
    }

    private void startDetailList(LinearLayout container, List<Song> list, String source) {
        if (container == null || list == null || list.isEmpty()) return;
        new DetailPager(container, list, source).start();
    }

    private void renderBoardDetail(final LxApi.Board board) {
        if (chartListContainer == null || board == null) return;
        final String key = boardKey(board);
        final LxApi.Plat plat = LxApi.plat(board.platform);
        final String source = (plat == null ? "" : plat.shortName) + " · " + Wording.clean(board.name);
        detailRowUpdaters.clear();
        final List<Song> list = chartCache.get(key);
        boolean loading = key.equals(chartLoadingKey);
        if (list == null || list.isEmpty()) {
            chartRenderedKey = null;
            chartRenderedSize = -1;
            chartListContainer.removeAllViews();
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
        // 第六十二轮：打开过的榜单再次打开时，缓存/匹配成功的在线歌曲直接显示绿色√
        MatchScheduler.restorePersisted(this, list, prefs);
        // 第六十五轮：分批渲染（首屏 30 行，滑近底部再追加），不再主线程一次性 add 200 行
        List<Song> displaySongs = SongSort.apply(list, prefs.plSortMode());
        // 第七十五轮：同一榜单静默刷新数据返回时不再整表重建；重建会把 ScrollView 滚动位置清掉，
        // 快速滑动时刚好刷新完成就会看到列表自动退回顶部。
        if (key.equals(chartRenderedKey) && displaySongs.size() == chartRenderedSize && chartListContainer.getChildCount() > 0) {
            MatchScheduler.matchWindow(this, displaySongs, anchorIndexIn(displaySongs), prefs, new Runnable() {
                @Override
                public void run() {
                    refreshMatchUi();
                }
            });
            return;
        }
        chartRenderedKey = key;
        chartRenderedSize = displaySongs.size();
        startDetailList(chartListContainer, displaySongs, source);
        MatchScheduler.matchWindow(this, displaySongs, anchorIndexIn(displaySongs), prefs, new Runnable() {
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
        // 第六十五轮：列表行不做无限跑马灯（几百行同时跑会持续占用 CPU），改为单行省略号
        tag.title.setEllipsize(TextUtils.TruncateAt.END);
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
        String brText = s.online ? qualityText(s) : s.bitrateText();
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
        tag.sub.setEllipsize(TextUtils.TruncateAt.END);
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
        // 第六十五轮：转圈 ProgressBar 改为真正进入「匹配中」时才创建，普通行不再创建大量动画 View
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

    /** 第七十四轮：在线歌曲的列表音质以实际匹配/当前播放到的音质为准，不再固定显示 128k。 */
    private String qualityText(Song s) {
        if (s == null) return "";
        if (s.online) {
            Song cur = svc != null ? svc.currentSong() : null;
            if (cur != null && cur.id == s.id && cur.resolvedQuality != null && !cur.resolvedQuality.isEmpty()) {
                s.resolvedQuality = cur.resolvedQuality;
            }
            return s.bitrateText();
        }
        return s.bitrateText();
    }

    private int detailMatchSig(Song s, boolean isCur) {
        int st = s == null ? 0 : s.matchState;
        int qh = 0;
        if (s != null && s.online) {
            Song cur = svc != null ? svc.currentSong() : null;
            String q = (isCur && cur != null && cur.resolvedQuality != null) ? cur.resolvedQuality : s.resolvedQuality;
            qh = q == null ? 0 : (q.hashCode() & 0x3F);
        }
        return (s != null && s.needsMatch() ? 1 : 0) | ((st & 3) << 1) | (isCur ? (1 << 4) : 0) | (qh << 5);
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
        if (h.br != null) {
            String qb = qualityText(s);
            h.br.setText(qb);
            h.br.setVisibility(qb.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (s.needsMatch()) {
            if (s.matchState == Song.MATCHING) ensureDetailSpinner(h);
            bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
        } else h.matchBox.setVisibility(View.GONE);
    }

    /** 第六十五轮：按需为当前行创建匹配中转圈，避免每一行都 new ProgressBar。 */
    private void ensureDetailSpinner(final DetailRowTag h) {
        if (h == null || h.matchBox == null || h.matchSpinner != null) return;
        android.widget.ProgressBar sp = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        sp.setIndeterminate(true);
        try {
            sp.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(th.accent));
        } catch (Throwable ignored) {
        }
        FrameLayout.LayoutParams splp = new FrameLayout.LayoutParams(d(20), d(20));
        splp.gravity = Gravity.CENTER;
        h.matchBox.addView(sp, 0, splp);
        h.matchSpinner = sp;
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
        if (h.br != null) {
            String qb = qualityText(s);
            h.br.setText(qb);
            h.br.setVisibility(qb.isEmpty() ? View.GONE : View.VISIBLE);
        }
        h.dur.setText(s.durationMs > 0 ? U.mmss(s.durationMs) : (s.online ? "在线" : "0:00"));
        boolean fav = FavStore.isFav(MainActivity.this, s);
        h.heart.setIcon(fav ? Icons.HEART_FILL : Icons.HEART);
        h.heart.setIconColor(fav ? U.HEART_RED : U.alpha(th.text, 140));
        if (s.needsMatch()) {
            if (s.matchState == Song.MATCHING) ensureDetailSpinner(h);
            bindMatchBox(h.matchBox, h.matchSpinner, h.matchCircle, h.matchIcon, s);
        } else h.matchBox.setVisibility(View.GONE);
        // 同一首歌不清空、不重复加载封面；第六十五轮改为按行高实际尺寸解码的小图（约 160~220px）
        Bitmap bm = CoverLoader.peekThumb(s.id);
        boolean sameCover = h.cover.getTag() != null && h.cover.getTag().equals(s.id);
        if (bm != null) {
            h.cover.setImageBitmap(bm);
            h.cover.setTag(s.id);
        } else if (!sameCover) {
            h.cover.setTag(s.id);
            h.cover.setImageDrawable(null);
            final ImageView cov = h.cover;
            int cw = cov.getLayoutParams() == null ? 0 : cov.getLayoutParams().width;
            int thumbPx = cw > 0 ? Math.max(160, Math.min(220, cw * 2)) : 200;
            CoverLoader.loadThumbAsync(MainActivity.this, s, thumbPx, new CoverLoader.Callback() {
                @Override
                public void onCover(Song song, Bitmap b) {
                    if (b != null && cov.isAttachedToWindow() && Long.valueOf(song.id).equals(cov.getTag())) cov.setImageBitmap(b);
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
        boolean detail = playlistOpenId >= 0 || lxPlOpenId != null;
        int n = 2 + LxApi.PLATS.length + (detail ? 1 : 0);
        // 第三十二轮：竖屏顶栏按钮多时可横向滚动，所有圆形按钮统一保持完整尺寸，不再压缩
        int sz = !landscape ? topBtnSize() : Math.min(topBtnSize(), Math.max(d(24), (avail - gap * n) / n));
        addPlCircle("new", "新建", 0xFF2563EB, 0xFF6366F1, false, sz, gap);
        addPlCircle("import", "导入", 0xFF0EA5E9, 0xFF06B6D4, false, sz, gap);
        for (LxApi.Plat p : LxApi.PLATS) {
            addPlCircle(p.key, p.shortName, p.c1, p.c2, p.key.equals(plMode), sz, gap);
        }
        if (detail) addPlSortCircle(playlistToolsSlot, sz, gap);
    }

    /** 第六十八轮：歌单 / 榜单二级页顶栏的圆形排序按钮（默认顺序、歌曲名 A-Z、歌手名 A-Z、播放量高→低、播放量低→高）。 */
    private void addPlSortCircle(LinearLayout slot, int sz, int gap) {
        if (slot == null) return;
        final int mode = prefs.plSortMode();
        boolean active = mode != SongSort.DEFAULT;
        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        if (active) {
            GradientDrawable gd = U.gradientRoundBg(new int[]{th.accent, th.accent2}, sz / 2f);
            gd.setShape(GradientDrawable.OVAL);
            box.setBackground(gd);
        } else {
            box.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        }
        IconView iv = new IconView(this, plSortIcon(mode), active ? 0xFFFFFFFF : th.text);
        int pad = Math.max(d(3), sz / 5);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
        ilp.setMargins(pad, pad, pad, pad);
        box.addView(iv, ilp);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onPlSortClick();
            }
        });
        pressFlash(box);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        if (slot.getChildCount() > 0) lp.leftMargin = gap;
        slot.addView(box, lp);
    }

    private int plSortIcon(int mode) {
        switch (mode) {
            case SongSort.TITLE_AZ: return Icons.SORT_AZ;
            case SongSort.ARTIST_AZ: return Icons.ARTIST;
            case SongSort.PLAY_DESC: return Icons.SORT_DESC;
            case SongSort.PLAY_ASC: return Icons.SORT_ASC;
            default: return Icons.SORT;
        }
    }

    private void onPlSortClick() {
        int next = (prefs.plSortMode() + 1) % SongSort.COUNT;
        prefs.setPlSortMode(next);
        boolean noCount = (next == SongSort.PLAY_DESC || next == SongSort.PLAY_ASC) && !currentDetailHasPlayCount();
        String msg = "排序：" + SongSort.label(next) + (noCount ? "（平台未提供播放量，按歌单顺序/反序）" : "");
        U.toast(MainActivity.this, msg);
        if ("playlist".equals(page)) showCustomPage(buildPlaylistPage());
        else if ("chart".equals(page)) showCustomPage(buildChartPage());
    }

    private boolean currentDetailHasPlayCount() {
        List<Song> list = null;
        if (playlistOpenId >= 0) {
            PlaylistStore.Playlist p = findPlaylist(playlistOpenId);
            if (p != null) list = p.songs;
        } else if (lxPlOpenId != null) {
            list = lxPlSongsCache.get((lxPlOpenPlatform == null ? "tx" : lxPlOpenPlatform) + ":" + lxPlOpenId);
        } else if (chartOpenBoard != null) {
            list = chartCache.get(boardKey(chartOpenBoard));
        }
        if (list == null) return false;
        for (Song s : list) if (s != null && s.playCount > 0) return true;
        return false;
    }

    /** 第六十九轮：主界面 / 本地歌曲列表顶栏排序按钮的显示与状态刷新。 */
    private void updateListSortBtn() {
        if (listSortBtn == null || listSortIcon == null) return;
        boolean onHome = "home".equals(page);
        boolean onLocalSongs = "localsongs".equals(page);
        boolean onLocalCat = isLocalCatSongPage();
        boolean show = onHome || onLocalSongs || onLocalCat;
        if (selectingLocal) show = false;
        listSortBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        int mode = onHome ? prefs.homeSortMode() : prefs.localSortMode();
        int defaultMode = onHome ? SongSort.TITLE_AZ : SongSort.DEFAULT;
        boolean active = mode != defaultMode;
        if (active) {
            GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{th.accent, th.accent2});
            gd.setShape(GradientDrawable.OVAL);
            listSortBtn.setBackground(gd);
        } else {
            listSortBtn.setBackground(U.oval(U.alpha(th.text, 16), 0, U.alpha(th.text, 26), 1));
        }
        listSortIcon.setIcon(plSortIcon(mode));
        listSortIcon.setIconColor(active ? 0xFFFFFFFF : th.text);
    }

    /** 判断当前主界面 / 本地歌曲列表是否有任意歌曲带播放量数据（用于无播放量时的兜底提示）。 */
    private boolean currentListHasPlayCount() {
        List<Song> list = isLocalCatSongPage() ? localCatSongs : shown;
        if (list == null) return false;
        for (Song s : list) if (s != null && s.playCount > 0) return true;
        return false;
    }

    private void onListSortClick() {
        boolean onHome = "home".equals(page);
        boolean onLocalSongs = "localsongs".equals(page);
        if (!onHome && !onLocalSongs && !isLocalCatSongPage()) return;
        int cur = onHome ? prefs.homeSortMode() : prefs.localSortMode();
        int next = (cur + 1) % SongSort.COUNT;
        if (onHome) prefs.setHomeSortMode(next);
        else prefs.setLocalSortMode(next);
        boolean noCount = (next == SongSort.PLAY_DESC || next == SongSort.PLAY_ASC) && !currentListHasPlayCount();
        String msg = "排序：" + SongSort.label(next) + (noCount ? "（列表未提供播放量，按原顺序/反序）" : "");
        U.toast(MainActivity.this, msg);
        if (onHome || onLocalSongs) {
            applyCurrentList();
        } else if (isLocalCatSongPage()) {
            showCustomPage(buildLocalCatPage());
            updateLocalTools();
            updateListSortBtn();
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
            String ck = key + "#" + pg;
            if (plCacheGet(key, pg) == null && !lxPlLoadingKeys.contains(ck)) lxPlFailedKeys.remove(ck);
            showCustomPage(buildPlaylistPage());
        }
    }

    /** 导入歌单：粘贴 8 家音乐平台的歌单分享链接。 */
    private void showImportPlaylistDialog() {
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("粘贴歌单分享链接或酷狗码");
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
                            U.toast(MainActivity.this, "未识别链接或酷狗码，请粘贴 8 家音乐平台的歌单分享链接或纯数字酷狗码");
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
        final boolean isKgCode = ref.kgCode;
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
                            U.toast(MainActivity.this, isKgCode ? "导入失败：酷狗码无效或已过期，请核对后重试" : "导入失败：请检查链接或网络");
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
                            U.toast(MainActivity.this, isKgCode ? "导入失败：酷狗码无效、未公开或已过期，请核对后重试" : "导入失败：未获取到歌曲，请检查链接或网络");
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
        // 第四十六轮补充：进入本地文件夹内页时，顶栏标题显示当前文件夹名称
        topTitle.setText(localCatGroup != null
                ? ("folder".equals(localCatMode) ? folderDisplayName(localCatGroup) : localCatGroup)
                : catTitle(localCatMode));
        localCatSongs = null;
        localCatSelUpdaters.clear();
        if ("fav".equals(localCatMode)) {
            List<Song> favs = new ArrayList<>();
            for (Song s : all) {
                if (FavStore.isFav(this, s)) favs.add(s);
            }
            favs = SongSort.apply(favs, prefs.localSortMode());
            if (localCatListView && !favs.isEmpty()) return buildLocalCatSongList(favs, "本地收藏");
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
                                boolean folderMode = "folder".equals(localCatMode);
                                String gkey = item.getKey();
                                String gname = folderMode ? folderDisplayName(gkey) : gkey;
                                row.addView(buildLocalGroupTile(gkey, gname, item.getValue(), tileW,
                                        colors[folderMode ? 2 : (localCatMode.equals("album") ? 0 : (localCatMode.equals("artist") ? 1 : 3))], folderMode), clp);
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
            filtered = SongSort.apply(filtered, prefs.localSortMode());
            String groupName = "folder".equals(localCatMode) ? folderDisplayName(localCatGroup) : localCatGroup;
            if (localCatListView && !filtered.isEmpty()) return buildLocalCatSongList(filtered, groupName);
            if (filtered.isEmpty()) {
                v.addView(buildLocalCatEmpty("该分类下暂无歌曲", "可能文件已被移动或删除，请返回本地刷新"), new LinearLayout.LayoutParams(M, W));
            } else {
                addLocalSongGrid(v, filtered, groupName, avail, gap);
            }
        }
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

    /** 本地文件夹内页「普通排列」：直接复用「本地」页的歌曲列表适配器（行样式、勾选圆圈、收藏红心、长按菜单完全一致）。 */
    private View buildLocalCatSongList(final List<Song> songs, final String queueName) {
        localCatSongs = songs;
        localCatSelUpdaters.clear();
        adapter.localCatSize = true;
        adapter.setData(songs);
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setSelector(new ColorDrawable(0));
        lv.setVerticalScrollBarEnabled(false);
        lv.setClipToPadding(false);
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (localCatSongs == null || position < 0 || position >= localCatSongs.size()) return;
                if (selectingLocal) {
                    toggleLocalSelection(localCatSongs.get(position));
                    return;
                }
                startPlayWithName(localCatSongs, position, queueName);
            }
        });
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (localCatSongs == null || position < 0 || position >= localCatSongs.size()) return false;
                final Song s = localCatSongs.get(position);
                if (selectingLocal) {
                    toggleLocalSelection(s);
                    return true;
                }
                showSongActions(s);
                return true;
            }
        });
        return lv;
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

    /** 分类方格卡：首曲封面（或分类色图标）+ 名称 + 数量；文件夹模式下长按弹出文件夹操作。 */
    private View buildLocalGroupTile(final String groupKey, final String displayName, final List<Song> songs, int tileW, int accent, final boolean folderMode) {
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
        IconView bi = new IconView(this, folderMode ? Icons.FOLDER : (localCatMode.equals("album") ? Icons.ALBUM : Icons.ARTIST), 0xFFFFFFFF);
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
        TextView t = tv(displayName, 13.5f, th.text, true);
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
                if (folderMode) {
                    openLocalFolder(groupKey);
                } else {
                    localCatGroup = groupKey;
                    showCustomPage(buildLocalCatPage());
                }
            }
        });
        if (folderMode) {
            final List<Song> fSongs = songs;
            cell.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View vv) {
                    showFolderActions(groupKey, displayName, fSongs);
                    return true;
                }
            });
        }
        return cell;
    }

    // ==================== 第六十三轮：本地文件夹页（本地默认页）与文件夹操作 ====================

    /** 本地文件夹分组：key = 歌曲所在目录绝对路径，value = 该目录下歌曲（保持曲库顺序）。 */
    private LinkedHashMap<String, List<Song>> folderGroups() {
        LinkedHashMap<String, List<Song>> groups = new LinkedHashMap<>();
        List<Song> all = Library.snapshot();
        for (Song s : all) {
            if (s == null || s.online) continue;
            String dir = folderDirOf(s);
            if (dir.isEmpty()) continue;
            List<Song> list = groups.get(dir);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(dir, list);
            }
            list.add(s);
        }
        return groups;
    }

    private String folderDirOf(Song s) {
        if (s == null) return "";
        String p = s.path == null ? "" : s.path.trim().replace('\\', '/');
        if (p.isEmpty()) return "";
        int slash = p.lastIndexOf('/');
        return slash > 0 ? p.substring(0, slash) : "";
    }

    private String folderDisplayName(String dir) {
        if (dir == null || dir.isEmpty()) return "未知文件夹";
        String dd = dir.replace('\\', '/');
        while (dd.length() > 1 && dd.endsWith("/")) dd = dd.substring(0, dd.length() - 1);
        int slash = dd.lastIndexOf('/');
        String n = slash >= 0 ? dd.substring(slash + 1) : dd;
        return n == null || n.isEmpty() ? dd : n;
    }

    /** 解密相关文件夹（解密输出目录 下载/极速音乐/… 以及各平台默认下载/缓存源目录）：不支持改文件夹名称。 */
    private boolean isDecryptRelatedFolder(String dir) {
        if (dir == null || dir.isEmpty()) return false;
        String low = dir.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        if (low.contains("/极速音乐")) return true;
        if (low.contains("/download/kugou") || low.contains("/download/kgmusic") || low.contains("/download/kuwomusic")) return true;
        if (low.contains("/netease/cloudmusic") || low.contains("/qqmusic")) return true;
        if (low.contains("/android/data/com.kugou") || low.contains("/android/data/cn.kuwo")
                || low.contains("/android/data/com.tencent.qqmusic") || low.contains("/android/data/com.netease.cloudmusic")
                || low.contains("/android/data/com.luna.music")) return true;
        if (low.startsWith("/data/data/") || low.startsWith("/data/user/")) return true;
        return false;
    }

    /** 本地默认页：直接展示所有带歌曲的文件夹方格（支持下拉刷新重新扫描）。 */
    private View buildLocalFoldersPage() {
        final ChartRefreshView rv = new ChartRefreshView(this);
        rv.setNoun("本地音乐");
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        v.setPadding(padH, d(12), padH, d(24));
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int avail = sw() - sideW - 2 * padH;
        int gap = d(10);
        localCatSongs = null;
        localCatSelUpdaters.clear();
        topTitle.setText(pageTitle("local"));
        LinkedHashMap<String, List<Song>> groups = folderGroups();
        if (groups.isEmpty()) {
            v.addView(buildLocalCatEmpty("还没有本地歌曲", "把音乐文件放进本机 Music 或 Download 目录，或在设置中重新扫描音乐"), new LinearLayout.LayoutParams(M, W));
        } else {
            int cols = landscape ? 5 : 3;
            int tileW = (avail - gap * (cols - 1)) / cols;
            List<Map.Entry<String, List<Song>>> entries = new ArrayList<>(groups.entrySet());
            int ci = 0;
            while (ci < entries.size()) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
                rlp.topMargin = ci == 0 ? d(12) : gap;
                for (int c = 0; c < cols; c++) {
                    int idx = ci + c;
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, W, 1);
                    if (c > 0) clp.leftMargin = gap;
                    if (idx < entries.size()) {
                        final String dir = entries.get(idx).getKey();
                        final String display = folderDisplayName(dir);
                        final List<Song> songs = entries.get(idx).getValue();
                        row.addView(buildLocalGroupTile(dir, display, songs, tileW, 0xFFF59E0B, true), clp);
                    } else {
                        row.addView(new View(this), clp);
                    }
                }
                v.addView(row, rlp);
                ci += cols;
            }
        }
        rv.setContent(v, new ChartRefreshOnRefresh() {
            @Override
            public void onRefresh() {
                if (scanning) {
                    U.toast(MainActivity.this, "正在扫描本地音乐，请稍候…");
                    rv.finishRefresh();
                    return;
                }
                U.toast(MainActivity.this, "正在重新扫描本地音乐…");
                scanAsync(true);
            }
        });
        return rv;
    }

    /** 打开本地文件夹内页（歌曲列表/方格）。 */
    private void openLocalFolder(String dirPath) {
        if (dirPath == null || dirPath.isEmpty()) return;
        localCatMode = "folder";
        localCatGroup = dirPath;
        page = "localcat";
        playlistOpenId = -1;
        lxPlOpenId = null;
        searching = false;
        topBar.setVisibility(View.VISIBLE);
        searchRow.setVisibility(View.GONE);
        topTitle.setText(folderDisplayName(dirPath));
        updateTopBackState();
        showCustomPage(buildLocalCatPage());
    }

    /** 长按本地文件夹：改文件夹名称 / 删除文件夹内所有歌曲 / 复制所有歌曲；有复制内容时其他文件夹多「粘贴所有歌曲」。 */
    private void showFolderActions(final String dir, final String displayName, final List<Song> songs) {
        if (dir == null || dir.isEmpty() || isFinishing()) return;
        final boolean decryptFolder = isDecryptRelatedFolder(dir);
        final List<String> opts = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        if (!decryptFolder) {
            opts.add("改文件夹名称");
            keys.add("rename");
        }
        opts.add("删除文件夹内所有歌曲");
        keys.add("delete");
        opts.add("复制所有歌曲");
        keys.add("copy");
        if (!copiedFolderPaths.isEmpty() && !dir.equals(copiedFolderDir)) {
            opts.add("粘贴所有歌曲");
            keys.add("paste");
        }
        AppDialog.create(this, th)
                .title(displayName + " · " + (songs == null ? 0 : songs.size()) + " 首")
                .message(dir + (decryptFolder ? "\n解密相关文件夹不支持修改名称" : ""))
                .items(opts.toArray(new String[0]), -1, new AppDialog.OnItem() {
                    @Override
                    public void onItem(int which) {
                        if (which < 0 || which >= keys.size()) return;
                        String key = keys.get(which);
                        if ("rename".equals(key)) showRenameFolderDialog(dir);
                        else if ("delete".equals(key)) confirmDeleteFolderSongs(dir, displayName, songs);
                        else if ("copy".equals(key)) copyFolderSongs(dir, displayName, songs);
                        else if ("paste".equals(key)) pasteIntoFolder(dir, displayName);
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .show(root);
    }

    private void showRenameFolderDialog(final String dir) {
        if (isDecryptRelatedFolder(dir)) {
            U.toast(this, "解密相关文件夹不支持修改名称");
            return;
        }
        final String oldName = folderDisplayName(dir);
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(oldName);
        input.setSelection(input.getText().length());
        input.setHint("输入新的文件夹名称");
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, d(6), 0, d(2));
        wrap.addView(input, new LinearLayout.LayoutParams(M, W));
        AppDialog.create(this, th)
                .title("改文件夹名称")
                .message(dir)
                .view(wrap)
                .button("取消", AppDialog.NEUTRAL, null)
                .button("保存", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        String nn = input.getText() == null ? "" : input.getText().toString().trim();
                        if (nn.isEmpty() || oldName.equals(nn)) return;
                        if (nn.contains("/") || nn.contains("\\") || ".".equals(nn) || "..".equals(nn)) {
                            U.toast(MainActivity.this, "文件夹名称不能包含斜杠");
                            return;
                        }
                        int slash = dir.lastIndexOf('/');
                        final String parent = slash > 0 ? dir.substring(0, slash) : "";
                        final File src = new File(dir);
                        final File dst = new File(parent, nn);
                        if (dst.exists()) {
                            U.toast(MainActivity.this, "已存在同名文件夹：" + nn);
                            return;
                        }
                        U.toast(MainActivity.this, "正在修改文件夹名称…");
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                boolean ok = false;
                                try {
                                    ok = src.exists() && !dst.exists() && src.renameTo(dst);
                                } catch (Throwable ignored) {
                                }
                                final boolean okF = ok;
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (okF) {
                                            U.toast(MainActivity.this, "已改名为「" + dst.getName() + "」");
                                            if ("localcat".equals(page) && localCatGroup != null && localCatGroup.equals(dir)) {
                                                localCatGroup = null;
                                            }
                                            if (!"local".equals(page)) selectPage("local", false);
                                            rescanAndRefreshLocal();
                                        } else {
                                            U.toast(MainActivity.this, "改名失败：请检查存储权限或文件夹是否被占用");
                                        }
                                    }
                                });
                            }
                        }, "fastmusic-rename").start();
                    }
                })
                .show(root);
    }

    private void confirmDeleteFolderSongs(final String dir, final String displayName, final List<Song> songs) {
        final List<Song> targets = new ArrayList<>();
        if (songs != null) {
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (Song s : songs) {
                if (s == null || s.online) continue;
                String p = s.path == null ? "" : s.path.trim();
                if (!p.isEmpty() && seen.add(p.toLowerCase(java.util.Locale.ROOT))) targets.add(s);
            }
        }
        if (targets.isEmpty()) {
            U.toast(this, "该文件夹里没有可删除的本地歌曲");
            return;
        }
        AppDialog.create(this, th)
                .title("删除文件夹内所有歌曲")
                .message("文件夹：「" + displayName + "」\n共 " + targets.size() + " 首歌曲，将永久删除该文件夹内的全部本地音频文件（含 U 盘 / 移动硬盘上的文件），删除后无法恢复。")
                .button("取消", AppDialog.NEUTRAL, null)
                .button("删除", AppDialog.NEGATIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        deleteLocalSongs(targets);
                    }
                })
                .show(root);
    }

    private void copyFolderSongs(String dir, String displayName, List<Song> songs) {
        copiedFolderPaths.clear();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        if (songs != null) {
            for (Song s : songs) {
                if (s == null || s.online) continue;
                String p = s.path == null ? "" : s.path.trim();
                if (p.isEmpty() || !seen.add(p)) continue;
                try {
                    File f = new File(p);
                    if (f.exists() && f.isFile()) copiedFolderPaths.add(p);
                } catch (Throwable ignored) {
                }
            }
        }
        if (copiedFolderPaths.isEmpty()) {
            copiedFolderDir = "";
            U.toast(this, "该文件夹里没有可复制的歌曲文件");
            return;
        }
        copiedFolderDir = dir;
        U.toast(this, "已复制「" + displayName + "」的 " + copiedFolderPaths.size() + " 首歌曲，长按其他文件夹可粘贴");
    }

    private void pasteIntoFolder(final String dir, final String displayName) {
        if (copiedFolderPaths.isEmpty()) {
            U.toast(this, "还没有复制的歌曲，请先长按文件夹选择「复制所有歌曲」");
            return;
        }
        if (dir.equals(copiedFolderDir)) {
            U.toast(this, "这是刚才复制的同一个文件夹，请长按其他文件夹粘贴");
            return;
        }
        final List<String> srcList = new ArrayList<>(copiedFolderPaths);
        U.toast(this, "正在粘贴 " + srcList.size() + " 首歌曲到「" + displayName + "」…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0, skip = 0, fail = 0;
                final List<String> scanned = new ArrayList<>();
                for (String srcPath : srcList) {
                    java.io.FileInputStream in = null;
                    java.io.FileOutputStream out = null;
                    File dst = null;
                    try {
                        File src = new File(srcPath);
                        if (!src.exists() || !src.isFile()) {
                            fail++;
                            continue;
                        }
                        dst = new File(dir, src.getName());
                        if (dst.exists()) {
                            skip++;
                            continue;
                        }
                        if (dst.getParentFile() != null && !dst.getParentFile().exists()) dst.getParentFile().mkdirs();
                        in = new java.io.FileInputStream(src);
                        out = new java.io.FileOutputStream(dst);
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        out.flush();
                        in.close();
                        in = null;
                        out.close();
                        out = null;
                        ok++;
                        scanned.add(dst.getAbsolutePath());
                    } catch (Throwable e) {
                        fail++;
                        if (in != null) try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                        if (out != null) try {
                            out.close();
                        } catch (Throwable ignored) {
                        }
                        if (dst != null && dst.exists()) try {
                            dst.delete();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                final int okF = ok, skipF = skip, failF = fail;
                if (!scanned.isEmpty()) {
                    try {
                        android.media.MediaScannerConnection.scanFile(getApplicationContext(), scanned.toArray(new String[0]), null, null);
                    } catch (Throwable ignored) {
                    }
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        String msg = "已粘贴 " + okF + " 首";
                        if (skipF > 0) msg += "，跳过同名 " + skipF + " 首";
                        if (failF > 0) msg += "，失败 " + failF + " 首";
                        U.toast(MainActivity.this, msg);
                        if (okF > 0) rescanAndRefreshLocal();
                    }
                });
            }
        }, "fastmusic-paste").start();
    }

    /** 文件夹改名 / 粘贴后：等当前扫描结束再重新扫描，扫描完成后自动刷新本地文件夹页。 */
    private void rescanAndRefreshLocal() {
        if (scanning) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    rescanAndRefreshLocal();
                }
            }, 400);
            return;
        }
        scanAsync(false);
    }

    /** 第六十四轮：手动添加文件夹弹窗（隐藏目录、U 盘、移动硬盘路径；可点选存储位置，已添加的可移除）。 */
    private void showAddManualFolderDialog() {
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHorizontallyScrolling(true);
        input.setText("/storage/emulated/0/");
        input.setSelection(input.getText().length());
        input.setHint("输入文件夹完整路径，如 /storage/emulated/0/Download/.secret");
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 13f));
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0, d(4), 0, d(2));
        panel.addView(tv("文件夹路径", 12f, th.sub, true));
        LinearLayout.LayoutParams inpLp = new LinearLayout.LayoutParams(M, W);
        inpLp.topMargin = d(6);
        panel.addView(input, inpLp);

        // 可点选的存储位置：内部存储 / SD 卡 / U 盘 / 移动硬盘挂载点 + 已手动添加的目录
        List<File> places = Library.storageCandidates(this);
        final List<String> placePaths = new ArrayList<>();
        for (File f : places) {
            if (f == null) continue;
            String p = f.getAbsolutePath();
            if (!placePaths.contains(p)) placePaths.add(p);
        }
        if (!placePaths.isEmpty()) {
            TextView pl = tv("存储位置（点击填入，可再补全子目录）", 12f, th.sub, true);
            LinearLayout.LayoutParams pllp = new LinearLayout.LayoutParams(M, W);
            pllp.topMargin = d(12);
            panel.addView(pl, pllp);
            for (int i = 0; i < placePaths.size() && i < 8; i++) {
                final String p = placePaths.get(i);
                TextView chip = tv(p, 12.5f, th.accent, true);
                chip.setSingleLine(true);
                chip.setEllipsize(android.text.TextUtils.TruncateAt.START);
                chip.setPadding(d(12), d(8), d(12), d(8));
                chip.setBackground(U.roundBg(th.chipBg, d(10), th.chipStroke, 1));
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        input.setText(p.endsWith("/") ? p : p + "/");
                        input.setSelection(input.getText().length());
                    }
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(M, W);
                clp.topMargin = d(6);
                panel.addView(chip, clp);
            }
        }
        final List<String> manualNow = prefs.manualFolderList();
        if (!manualNow.isEmpty()) {
            TextView ml = tv("已手动添加（点右侧可移除）", 12f, th.sub, true);
            LinearLayout.LayoutParams mllp = new LinearLayout.LayoutParams(M, W);
            mllp.topMargin = d(12);
            panel.addView(ml, mllp);
            for (int i = 0; i < manualNow.size(); i++) {
                final String p = manualNow.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(d(12), d(4), d(6), d(4));
                row.setBackground(U.roundBg(U.alpha(th.text, 14), d(10), U.alpha(th.text, 22), 1));
                TextView pv = tv(p, 12.2f, th.text, false);
                pv.setSingleLine(true);
                pv.setEllipsize(android.text.TextUtils.TruncateAt.START);
                row.addView(pv, llp(0, W, 1));
                TextView rm = tv("移除", 12f, th.accent, true);
                rm.setPadding(d(10), d(6), d(8), d(6));
                rm.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        prefs.removeManualFolder(p);
                        U.toast(MainActivity.this, "已移除手动文件夹，正在重新扫描…");
                        rescanAndRefreshLocal();
                        // 移除后关闭当前弹窗（重新打开即可看到更新后的列表）
                        View cur = v;
                        while (cur != null && !(cur instanceof AppDialog)) {
                            android.view.ViewParent vp = cur.getParent();
                            cur = vp instanceof View ? (View) vp : null;
                        }
                        if (cur instanceof AppDialog) {
                            try {
                                ((AppDialog) cur).dismiss();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                });
                LinearLayout.LayoutParams rmlp = new LinearLayout.LayoutParams(W, W);
                rmlp.leftMargin = d(4);
                row.addView(rm, rmlp);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
                rlp.topMargin = d(6);
                panel.addView(row, rlp);
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(panel, new ViewGroup.LayoutParams(M, W));
        int svh = (int) (getResources().getDisplayMetrics().heightPixels * 0.40f);
        LinearLayout svWrap = new LinearLayout(this);
        svWrap.setOrientation(LinearLayout.VERTICAL);
        svWrap.addView(sv, new LinearLayout.LayoutParams(M, svh));
        AppDialog.create(this, th)
                .title("手动添加文件夹")
                .message("添加隐藏目录、U 盘或移动硬盘里的文件夹路径，扫描时不再跳过")
                .view(svWrap)
                .wide()
                .button("取消", AppDialog.NEGATIVE, null)
                .button("添加", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        String p = input.getText() == null ? "" : input.getText().toString().trim().replace('\\', '/');
                        if (p.isEmpty()) {
                            U.toast(MainActivity.this, "请输入文件夹路径");
                            return;
                        }
                        if (!p.startsWith("/")) {
                            // 「Download/xxx」这类相对路径默认挂到内部存储根目录
                            p = "/storage/emulated/0/" + p;
                        }
                        while (p.contains("//")) p = p.replace("//", "/");
                        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
                        File f = new File(p);
                        if (!f.exists() || !f.isDirectory()) {
                            U.toast(MainActivity.this, "路径不存在或不是文件夹：" + p);
                            return;
                        }
                        if (!f.canRead()) {
                            U.toast(MainActivity.this, "无法读取该文件夹（可能缺少存储权限）：" + p);
                            return;
                        }
                        if (!prefs.addManualFolder(p)) {
                            U.toast(MainActivity.this, "该文件夹已在手动列表中：" + p);
                            return;
                        }
                        U.toast(MainActivity.this, "已添加文件夹：" + p + "，正在扫描…");
                        rescanAndRefreshLocal();
                    }
                })
                .show(root);
    }

    /** 第六十四轮：新建文件夹弹窗（选择新建位置 + 输入名称；若剪贴板里有已复制的歌曲，可直接粘贴进新文件夹）。 */
    private void showNewFolderDialog() {
        if (isFinishing()) return;
        final List<String> parents = new ArrayList<>();
        try {
            File primary = android.os.Environment.getExternalStorageDirectory();
            if (primary != null) parents.add(primary.getAbsolutePath());
        } catch (Throwable ignored) {
        }
        for (File f : Library.storageCandidates(this)) {
            if (f == null) continue;
            String p = f.getAbsolutePath();
            if (!parents.contains(p)) parents.add(p);
        }
        if (parents.isEmpty()) parents.add("/storage/emulated/0");
        final int[] parentIdx = {0};

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0, d(4), 0, d(2));

        panel.addView(tv("新建位置", 12f, th.sub, true));
        final List<LinearLayout> parentRows = new ArrayList<>();
        final List<FrameLayout> parentChecks = new ArrayList<>();
        final List<IconView> parentIcons = new ArrayList<>();
        for (int i = 0; i < parents.size() && i < 8; i++) {
            final int idx = i;
            final String p = parents.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(d(12), d(7), d(12), d(7));
            row.setBackground(U.roundBg(U.alpha(th.text, 14), d(10), U.alpha(th.text, 22), 1));
            TextView pv = tv(p, 12.5f, th.text, false);
            pv.setSingleLine(true);
            pv.setEllipsize(android.text.TextUtils.TruncateAt.START);
            row.addView(pv, llp(0, W, 1));
            FrameLayout box = new FrameLayout(this);
            IconView ck = new IconView(this, Icons.CHECK, 0xFFFFFFFF);
            int ip = d(4);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M, M);
            ilp.setMargins(ip, ip, ip, ip);
            box.addView(ck, ilp);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(d(24), d(24));
            blp.leftMargin = d(8);
            row.addView(box, blp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    parentIdx[0] = idx;
                    for (int k = 0; k < parentChecks.size(); k++) applyCheckBoxStyle(parentChecks.get(k), parentIcons.get(k), k == parentIdx[0]);
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = d(6);
            panel.addView(row, rlp);
            parentRows.add(row);
            parentChecks.add(box);
            parentIcons.add(ck);
            applyCheckBoxStyle(box, ck, idx == 0);
        }

        TextView nameLabel = tv("文件夹名称", 12f, th.sub, true);
        LinearLayout.LayoutParams nllp = new LinearLayout.LayoutParams(M, W);
        nllp.topMargin = d(12);
        panel.addView(nameLabel, nllp);
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("输入新文件夹名称");
        input.setTextColor(th.text);
        input.setHintTextColor(th.sub);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 13f));
        input.setBackground(U.roundBg(U.alpha(th.text, 18), d(10), U.alpha(th.text, 26), 1));
        input.setPadding(d(14), d(10), d(14), d(10));
        LinearLayout.LayoutParams inpLp = new LinearLayout.LayoutParams(M, W);
        inpLp.topMargin = d(6);
        panel.addView(input, inpLp);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(panel, new ViewGroup.LayoutParams(M, W));
        int svh = (int) (getResources().getDisplayMetrics().heightPixels * 0.40f);
        LinearLayout svWrap = new LinearLayout(this);
        svWrap.setOrientation(LinearLayout.VERTICAL);
        svWrap.addView(sv, new LinearLayout.LayoutParams(M, svh));
        AppDialog.create(this, th)
                .title("新建文件夹")
                .message("选择新建位置并输入名称；新建后如需显示在「本地 · 文件夹」，请往里面复制或放入歌曲")
                .view(svWrap)
                .wide()
                .button("取消", AppDialog.NEGATIVE, null)
                .button("创建", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        String name = input.getText() == null ? "" : input.getText().toString().trim();
                        if (name.isEmpty()) {
                            U.toast(MainActivity.this, "请输入文件夹名称");
                            return;
                        }
                        if (name.contains("/") || name.contains("\\") || ".".equals(name) || "..".equals(name)) {
                            U.toast(MainActivity.this, "文件夹名称不能包含斜杠");
                            return;
                        }
                        String parent = parents.get(Math.max(0, Math.min(parents.size() - 1, parentIdx[0])));
                        final File target = new File(parent, name);
                        if (target.exists()) {
                            U.toast(MainActivity.this, "已存在同名文件夹：" + target.getAbsolutePath());
                            return;
                        }
                        boolean ok = false;
                        try {
                            ok = target.mkdirs();
                        } catch (Throwable ignored) {
                        }
                        if (!ok) {
                            U.toast(MainActivity.this, "创建失败：请检查存储权限或名称是否合法");
                            return;
                        }
                        final String newPath = target.getAbsolutePath();
                        U.toast(MainActivity.this, "已创建文件夹：" + newPath);
                        if (!copiedFolderPaths.isEmpty()) {
                            final int n = copiedFolderPaths.size();
                            AppDialog.create(MainActivity.this, th)
                                    .title("粘贴已复制的歌曲")
                                    .message("是否把已复制的 " + n + " 首歌曲粘贴到「" + name + "」？")
                                    .button("取消", AppDialog.NEUTRAL, null)
                                    .button("粘贴", AppDialog.POSITIVE, new AppDialog.OnButton() {
                                        @Override
                                        public void onClick() {
                                            pasteIntoFolder(newPath, name);
                                        }
                                    })
                                    .show(root);
                        }
                    }
                })
                .show(root);
    }

    /** 本地二级页歌曲：方格 / 普通列表两种排列；显示格式、码率、文件大小；支持勾选与收藏。 */
    private void addLocalSongGrid(LinearLayout v, final List<Song> songs, final String queueName, int avail, int gap) {
        localCatSongs = songs;
        localCatSelUpdaters.clear();
        // 普通排列走 buildLocalCatSongList（复用本地页 SongAdapter），这里只负责方格排列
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
                    // 封面右下角：平时为收藏红心；勾选模式下变为圆形勾选圈
                    final FrameLayout heartBox = new FrameLayout(this);
                    heartBox.setBackground(U.oval(0x73000000, 0, 0, 0));
                    final IconView heart = new IconView(this, Icons.HEART, 0xFFFFFFFF);
                    FrameLayout.LayoutParams hip = new FrameLayout.LayoutParams(d(14), d(14));
                    hip.gravity = Gravity.CENTER;
                    heartBox.addView(heart, hip);
                    FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(d(26), d(26));
                    hlp.gravity = Gravity.BOTTOM | Gravity.END;
                    hlp.rightMargin = d(7);
                    hlp.bottomMargin = d(7);
                    heartBox.setClickable(true);
                    heartBox.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View vv) {
                            if (selectingLocal) {
                                toggleLocalSelection(s);
                                return;
                            }
                            boolean added = FavStore.toggle(MainActivity.this, s);
                            U.toast(MainActivity.this, added ? "已收藏" : "已取消收藏");
                            for (Runnable r : localCatSelUpdaters) {
                                try {
                                    r.run();
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    });
                    cb.addView(heartBox, hlp);
                    // 第四十八轮：封面左上角 = 格式 · 码率，右上角 = 文件大小（样式同「本地」方格列表）
                    String fmtBr = s.format();
                    String br = s.bitrateText();
                    if (!br.isEmpty()) fmtBr = fmtBr.isEmpty() ? br : fmtBr + " · " + br;
                    if (!fmtBr.isEmpty()) {
                        TextView fb = tv(fmtBr, 10f, 0xFFFFFFFF, true);
                        fb.setGravity(Gravity.CENTER);
                        fb.setSingleLine(true);
                        fb.setPadding(d(8), 0, d(8), 0);
                        fb.setBackground(U.roundBg(0x73000000, d(14)));
                        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(W, d(28));
                        flp.gravity = Gravity.TOP | Gravity.START;
                        flp.leftMargin = d(7);
                        flp.topMargin = d(7);
                        cb.addView(fb, flp);
                    }
                    String szTxt = sizeText(s.size);
                    if (!szTxt.isEmpty()) {
                        TextView szb = tv(szTxt, 10f, 0xFFFFFFFF, true);
                        szb.setGravity(Gravity.CENTER);
                        szb.setSingleLine(true);
                        szb.setPadding(d(8), 0, d(8), 0);
                        szb.setBackground(U.roundBg(0x73000000, d(14)));
                        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(W, d(28));
                        slp.gravity = Gravity.TOP | Gravity.END;
                        slp.rightMargin = d(7);
                        slp.topMargin = d(7);
                        cb.addView(szb, slp);
                    }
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
                    final FrameLayout heartBoxRef = heartBox;
                    final IconView heartRef = heart;
                    Runnable upd = new Runnable() {
                        @Override
                        public void run() {
                            boolean chk = selectingLocal && selectedLocalKeys.contains(localSongKey(s));
                            if (selectingLocal) {
                                heartRef.setIcon(chk ? Icons.CHECK : Icons.RING);
                                heartRef.setIconColor(chk ? 0xFFFFFFFF : 0xFFE8EEF9);
                                heartBoxRef.setBackground(U.oval(chk ? th.accent : 0x73000000, 0, chk ? 0xFFFFFFFF : 0, chk ? 1.5f : 0f));
                            } else {
                                boolean fav = FavStore.isFav(MainActivity.this, s);
                                heartRef.setIcon(fav ? Icons.HEART_FILL : Icons.HEART);
                                heartRef.setIconColor(fav ? U.HEART_RED : 0xFFFFFFFF);
                                heartBoxRef.setBackground(U.oval(0x73000000, 0, 0, 0));
                            }
                        }
                    };
                    localCatSelUpdaters.add(upd);
                    upd.run();
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View vv) {
                            if (selectingLocal) {
                                toggleLocalSelection(s);
                                return;
                            }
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

    /** 普通排列（列表）：勾选圆圈 + 封面 + 歌名 / 歌手 / 格式·码率·大小 + 时长。 */
    private void addLocalCatList(LinearLayout v, final List<Song> songs, final String queueName, int avail, int gap) {
        int coverSize = d(46);
        for (int i = 0; i < songs.size(); i++) {
            final int playIdx = i;
            final Song s = songs.get(i);
            final LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClickable(true);
            row.setPadding(d(8), d(6), d(10), d(6));

            final FrameLayout selBox = new FrameLayout(this);
            final IconView selIcon = new IconView(this, Icons.RING, U.alpha(th.text, 120));
            FrameLayout.LayoutParams sip = new FrameLayout.LayoutParams(d(18), d(18));
            sip.gravity = Gravity.CENTER;
            selBox.addView(selIcon, sip);

            ImageView cov = new ImageView(this);
            cov.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cov.setBackground(U.roundBg(U.mix(th.card, th.accent, 0.18f), d(8)));
            U.roundClip(cov, d(8));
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

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView t = tv(s.titleText(), 14f, th.text, false);
            t.setSingleLine(true);
            U.marquee(t);
            texts.addView(t, new LinearLayout.LayoutParams(M, W));
            TextView a = tv(s.artistText(), 11.5f, th.sub, false);
            a.setSingleLine(true);
            U.marquee(a);
            texts.addView(a, new LinearLayout.LayoutParams(M, W));
            TextView meta = tv(localSongMetaText(s), 11f, th.sub, false);
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(meta, new LinearLayout.LayoutParams(M, W));

            TextView dur = tv(s.durationMs > 0 ? U.mmss(s.durationMs) : "", 12f, U.alpha(th.text, 130), false);
            dur.setSingleLine(true);

            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(d(34), d(34));
            row.addView(selBox, sblp);
            LinearLayout.LayoutParams cvlp = new LinearLayout.LayoutParams(coverSize, coverSize);
            cvlp.leftMargin = d(2);
            row.addView(cov, cvlp);
            LinearLayout.LayoutParams txlp = new LinearLayout.LayoutParams(0, W, 1f);
            txlp.leftMargin = d(10);
            row.addView(texts, txlp);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(W, W);
            dlp.leftMargin = d(8);
            row.addView(dur, dlp);

            final Runnable upd = new Runnable() {
                @Override
                public void run() {
                    boolean chk = selectingLocal && selectedLocalKeys.contains(localSongKey(s));
                    row.setBackground(songRowBackground(chk));
                    // setBackground 会重置 padding，需重新设置
                    row.setPadding(d(8), d(6), d(10), d(6));
                    selBox.setVisibility(selectingLocal ? View.VISIBLE : View.GONE);
                    selIcon.setIcon(chk ? Icons.CHECK : Icons.RING);
                    selIcon.setIconColor(chk ? th.accent : U.alpha(th.text, 120));
                }
            };
            localCatSelUpdaters.add(upd);
            upd.run();
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    if (selectingLocal) {
                        toggleLocalSelection(s);
                        return;
                    }
                    startPlayWithName(songs, playIdx, queueName);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View vv) {
                    if (selectingLocal) {
                        toggleLocalSelection(s);
                        return true;
                    }
                    showSongActions(s);
                    return true;
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = i == 0 ? d(12) : d(4);
            v.addView(row, rlp);
        }
    }

    /** 本地歌曲的格式 · 码率 · 文件大小 文字。 */
    private String localSongMetaText(Song s) {
        StringBuilder sb = new StringBuilder();
        try {
            String fmt = s.format();
            if (fmt != null && !fmt.isEmpty()) sb.append(fmt);
            String br = s.bitrateText();
            if (!br.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(br);
            }
            String sz = sizeText(s.size);
            if (!sz.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(sz);
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    private String sizeText(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(java.util.Locale.US, "%.2f GB", bytes / 1073741824.0);
    }

    private void toastCenter(TextView t) {
        t.setGravity(Gravity.CENTER);
    }

        private View buildPlaylistPage() {
        ensurePlaylistsLoaded();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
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
        final String platName = plat == null ? "平台" : plat.shortName;
        List<LxApi.Pl> pls = plCacheGet(plMode, pageNow);
        boolean loading = lxPlLoadingKeys.contains(loadKey);
        boolean failed = lxPlFailedKeys.contains(loadKey);
        if (pls == null) {
            // 第八十三轮：没有缓存时保持加载态 / 明确显示超时失败，不再出现“第1页暂未加载”这种像功能没做完的提示
            final boolean canRetry = failed && !loading;
            TextView tip = tv(loading || !failed ? "正在加载「" + platName + "」歌单…" + (loading ? "\n网络较慢时请多等一会，正在继续加载" : "")
                            : "加载超时了，网络开小差了\n点这里重新加载",
                    13f, th.sub, false);
            tip.setGravity(Gravity.CENTER);
            tip.setLineSpacing(0f, 1.35f);
            tip.setPadding(0, d(44), 0, d(44));
            if (canRetry) {
                tip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View vv) {
                        lxPlFailedKeys.remove(loadKey);
                        loadPlAsync(plMode, pageNow);
                    }
                });
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(M, W);
            tlp.topMargin = d(14);
            v.addView(tip, tlp);
            sv.addView(v, new ViewGroup.LayoutParams(M, W));
            if (!loading && !failed) loadPlAsync(plMode, pageNow);
            return sv;
        }
        final boolean hasDaily = pageNow == 1 && dailySupported(plMode);
        if (pls.isEmpty() && !hasDaily) {
            TextView tip = tv("这页没有更多歌单了，点这里重新加载", 13f, th.sub, false);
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
        final int offset = hasDaily ? 1 : 0;
        final int total = pls.size() + offset;
        for (int start = 0; start < total; start += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(M, W);
            rlp.topMargin = gap;
            for (int c = 0; c < cols; c++) {
                int idx = start + c;
                if (idx < total) {
                    View card;
                    if (offset == 1 && idx == 0) card = buildDailyPlCard(plat, cardW, coverH);
                    else card = buildLxPlCard(pls.get(idx - offset), cardW, coverH, plat);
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
        // 第八十四轮：平台歌单广场支持下拉刷新；先展示已有缓存，再后台静默刷新（同一份缓存只刷新一次，失败也不会无限重试）
        final ChartRefreshView prv = new ChartRefreshView(this);
        prv.setNoun("歌单");
        prv.setContent(v, new ChartRefreshOnRefresh() {
            @Override
            public void onRefresh() {
                playlistRefreshKey = loadKey;
                lxPlFailedKeys.remove(loadKey);
                Long oldAt = lxPlCacheAt.get(loadKey);
                lxPlRefreshTried.put(loadKey, oldAt == null ? 0L : oldAt);
                if (!lxPlLoadingKeys.contains(loadKey)) {
                    // 已有旧歌单时保留旧内容，后台强制刷新一次，完成后替换；失败时保留旧歌单
                    loadPlAsync(plMode, pageNow, true);
                } else {
                    U.toast(MainActivity.this, "正在加载歌单，请稍候…");
                    prv.finishRefresh();
                }
            }
        });
        playlistRefresh = prv;
        Long atObj = lxPlCacheAt.get(loadKey);
        long cachedAt = atObj == null ? 0L : atObj;
        boolean stale = cachedAt <= 0 || System.currentTimeMillis() - cachedAt > LX_PL_CACHE_TTL;
        Long tried = lxPlRefreshTried.get(loadKey);
        if (!loading && stale && (tried == null || tried.longValue() != cachedAt)) {
            lxPlRefreshTried.put(loadKey, cachedAt);
            loadPlAsync(plMode, pageNow, true);
        }
        return prv;
    }

    /** 歌单广场最大页数：按实际返回结果动态判断，不再固定写死 100 页；单页平台不显示翻页条。 */
    private int plMaxPage(String platform) {
        if ("soda".equals(platform) || "fanqie".equals(platform)) return 1;
        Integer known = lxPlKnownMax.get(platform);
        if (known == null) return 1;
        return Math.max(1, Math.min(LX_PL_MAX_PAGE, known));
    }

    /** 歌单广场底部翻页条：左圆 <（回首页）+ 页码（竖屏 7 个 / 横屏 10 个）+ 右圆 >（到尾页）；页码上左右滑动翻上/下一页。 */
    private void addPlPageNav(LinearLayout parent, final String platform, final int pageNow, final int maxPage) {
        if (maxPage <= 1) return;
        final int wanted = landscape ? 10 : 7;
        final int count = Math.min(wanted, maxPage);
        int start = Math.max(1, Math.min(pageNow - count / 2, maxPage - count + 1));
        int padH = (int) U.clamp(sw() * 0.018f, d(14), d(26));
        int sideW = (landscape && sidebarOpen) ? sidebarWidth() : 0;
        int avail = Math.max(d(120), sw() - sideW - 2 * padH - d(2));
        int slots = count + 2;
        int gap = d(5);
        int sz = Math.min(d(32), Math.max(d(20), (avail - gap * slots) / slots));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(M, W);
        nlp.topMargin = d(16);
        nlp.bottomMargin = d(8);

        // 左滑（手指从右往左）翻到下一页，右滑翻到上一页
        PlPageBar nav = new PlPageBar(new Runnable() {
            @Override
            public void run() {
                if (pageNow >= maxPage) return;
                lxPlPage.put(platform, pageNow + 1);
                loadPlAsync(platform, pageNow + 1);
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (pageNow <= 1) return;
                lxPlPage.put(platform, pageNow - 1);
                loadPlAsync(platform, pageNow - 1);
            }
        });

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

    /** 页码条横向滑动容器：只拦截明显的横向手势，普通点击页码/两侧按钮不受影响。 */
    private final class PlPageBar extends LinearLayout {
        private final Runnable onSwipeLeft;
        private final Runnable onSwipeRight;
        private final int touchSlop;
        private final int swipeThreshold;
        private final int maxShift;
        private float downX;
        private float downY;
        private boolean horizontalDrag;
        private boolean translated;

        PlPageBar(Runnable onSwipeLeft, Runnable onSwipeRight) {
            super(MainActivity.this);
            this.onSwipeLeft = onSwipeLeft;
            this.onSwipeRight = onSwipeRight;
            touchSlop = ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
            swipeThreshold = Math.max(d(24), touchSlop * 3);
            maxShift = d(18);
            setClickable(true);
            setOrientation(LinearLayout.HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    horizontalDrag = false;
                    return false;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (!horizontalDrag && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                        horizontalDrag = true;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return false;
                }
                default:
                    return false;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    horizontalDrag = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (!horizontalDrag && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                        horizontalDrag = true;
                    }
                    if (horizontalDrag) {
                        float tx = Math.max(-maxShift, Math.min(maxShift, dx * 0.35f));
                        setTranslationX(tx);
                        translated = true;
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    resetDrag();
                    return true;
                case MotionEvent.ACTION_UP: {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    boolean dragged = horizontalDrag;
                    boolean isHorizontal = Math.abs(dx) >= Math.abs(dy);
                    resetDrag();
                    if (dragged && isHorizontal) {
                        if (dx <= -swipeThreshold) {
                            if (onSwipeLeft != null) onSwipeLeft.run();
                        } else if (dx >= swipeThreshold) {
                            if (onSwipeRight != null) onSwipeRight.run();
                        }
                    }
                    return true;
                }
                default:
                    return super.onTouchEvent(ev);
            }
        }

        private void resetDrag() {
            horizontalDrag = false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            if (translated) {
                translated = false;
                animate().translationX(0f).setDuration(120).start();
            }
        }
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
    /** 第八十三轮：每个平台歌单广场第一格的「每日推荐」入口。 */
    private boolean dailySupported(String platform) {
        return LxApi.plat(platform) != null;
    }

    private View buildDailyPlCard(final LxApi.Plat plat, int cardW, int coverH) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        FrameLayout cover = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{plat == null ? th.accent : plat.c1, plat == null ? th.accent2 : plat.c2});
        bg.setCornerRadius(d(12));
        cover.setBackground(bg);
        U.roundClip(cover, d(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(d(8), d(8), d(8), d(8));
        java.util.Calendar cal = java.util.Calendar.getInstance();
        TextView date = tv((cal.get(java.util.Calendar.MONTH) + 1) + "月" + cal.get(java.util.Calendar.DAY_OF_MONTH) + "日", 11f, 0xCCFFFFFF, false);
        date.setGravity(Gravity.CENTER);
        col.addView(date);
        TextView big = tv("每日推荐", 19f, 0xFFFFFFFF, true);
        big.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(W, W);
        blp.topMargin = d(4);
        col.addView(big, blp);
        TextView sub = tv("为你精选 30 首", 10.5f, 0xCCFFFFFF, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(W, W);
        slp.topMargin = d(3);
        col.addView(sub, slp);
        cover.addView(col, new FrameLayout.LayoutParams(M, M));
        card.addView(cover, new LinearLayout.LayoutParams(cardW, coverH));
        TextView name = tv("每日推荐", 12.5f, th.text, true);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(cardW, W);
        nlp.topMargin = d(6);
        card.addView(name, nlp);
        TextView tip = tv("每天更新 · 点开即听", 10.5f, th.sub, false);
        tip.setSingleLine(true);
        U.marquee(tip);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(cardW, W);
        tlp.topMargin = d(2);
        card.addView(tip, tlp);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lxPlOpenPlatform = plat == null ? "tx" : plat.key;
                lxPlOpenId = "__daily__";
                lxPlOpenName = "每日推荐";
                topTitle.setText("歌单 · 每日推荐");
                showCustomPage(buildPlaylistPage());
            }
        });
        return card;
    }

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

    /** 根据实际返回条数更新平台歌单总页数：空页 = 上一页即尾页；不足一页 = 当前即尾页；满页 = 至少还有下一页。 */
    private void updatePlKnownMax(String platform, int pg, int count) {
        int known = lxPlKnownMax.containsKey(platform) ? lxPlKnownMax.get(platform) : 0;
        if (count <= 0) {
            int m = Math.max(1, pg - 1);
            lxPlKnownMax.put(platform, known > 0 ? Math.min(known, m) : m);
            return;
        }
        Integer psObj = lxPlPageSize.get(platform);
        int ps = psObj == null ? 0 : psObj;
        if (ps <= 0) {
            ps = count;
            lxPlPageSize.put(platform, ps);
        }
        if (count < ps) {
            lxPlKnownMax.put(platform, pg);
        } else {
            lxPlKnownMax.put(platform, Math.max(known, pg + 1));
        }
    }

    private void loadPlAsync(final String platform) {
        loadPlAsync(platform, lxPlPage.containsKey(platform) ? lxPlPage.get(platform) : 1);
    }

    private void loadPlAsync(final String platform, final int pageNum) {
        loadPlAsync(platform, pageNum, false);
    }

    /** 歌单广场页内存缓存 + 磁盘二级缓存（跨启动先展示旧数据，再后台刷新）。 */
    private List<LxApi.Pl> plCacheGet(String platform, int page) {
        final String key = platform + "#" + page;
        List<LxApi.Pl> mem = lxPlCache.get(key);
        if (mem != null) return mem;
        List<LxApi.Pl> disk = plCacheReadDisk(platform, page);
        if (disk != null) {
            lxPlCache.put(key, disk);
            lxPlCacheAt.put(key, plCacheFile(platform, page).lastModified());
        }
        return disk;
    }

    private java.io.File plCacheDir() {
        java.io.File dir = new java.io.File(getFilesDir(), "plcache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private java.io.File plCacheFile(String platform, int page) {
        return new java.io.File(plCacheDir(), platform + "_" + page + ".json");
    }

    private List<LxApi.Pl> plCacheReadDisk(String platform, int page) {
        java.io.File f = plCacheFile(platform, page);
        if (!f.exists() || f.length() <= 0 || f.length() > 2 * 1024 * 1024) return null;
        java.io.BufferedReader br = null;
        try {
            br = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            JSONArray arr = new JSONArray(sb.toString());
            List<LxApi.Pl> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                LxApi.Pl p = new LxApi.Pl();
                p.platform = o.optString("platform", platform);
                p.id = o.optString("id", "");
                p.name = o.optString("name", "");
                p.author = o.optString("author", "");
                p.cover = o.optString("cover", "");
                p.playCount = o.optString("playCount", "");
                p.count = o.optInt("count", 0);
                if (!p.id.isEmpty() && !p.name.isEmpty()) out.add(p);
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (br != null) try { br.close(); } catch (Throwable ignored) {}
        }
    }

    private void plCacheSaveDisk(final String platform, final int page, final List<LxApi.Pl> list) {
        if (list == null || list.isEmpty()) return;
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                java.io.File tmp = new java.io.File(plCacheDir(), platform + "_" + page + ".tmp");
                java.io.File dst = plCacheFile(platform, page);
                java.io.Writer w = null;
                try {
                    JSONArray arr = new JSONArray();
                    for (LxApi.Pl p : list) {
                        if (p == null) continue;
                        JSONObject o = new JSONObject();
                        o.put("platform", p.platform == null ? platform : p.platform);
                        o.put("id", p.id == null ? "" : p.id);
                        o.put("name", p.name == null ? "" : p.name);
                        o.put("author", p.author == null ? "" : p.author);
                        o.put("cover", p.cover == null ? "" : p.cover);
                        o.put("playCount", p.playCount == null ? "" : p.playCount);
                        o.put("count", p.count);
                        arr.put(o);
                    }
                    w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(tmp), "UTF-8");
                    w.write(arr.toString());
                    w.flush();
                    w.close();
                    w = null;
                    if (dst.exists()) dst.delete();
                    tmp.renameTo(dst);
                } catch (Throwable ignored) {
                    try { if (w != null) w.close(); } catch (Throwable ignored2) {}
                }
            }
        });
    }

    private void loadPlAsync(final String platform, final int pageNum, final boolean silent) {
        if (platform == null) return;
        final int pg = Math.max(1, Math.min(LX_PL_MAX_PAGE, pageNum));
        final String loadKey = platform + "#" + pg;
        if (lxPlLoadingKeys.contains(loadKey)) return;
        lxPlLoadingKeys.add(loadKey);
        lxPlFailedKeys.remove(loadKey);
        plLoadingKey = loadKey;
        plLoadingMode = platform;
        lxPlPage.put(platform, pg);
        if (!silent && "playlist".equals(page) && platform.equals(plMode) && lxPlOpenId == null) {
            showCustomPage(buildPlaylistPage());
        }
        netPool.execute(new Runnable() {
            @Override
            public void run() {
                // 第八十三轮：慢请求不再立刻判失败，自动重试一次，成功结果才写入缓存
                List<LxApi.Pl> res = null;
                for (int attempt = 0; attempt < 2; attempt++) {
                    res = LxApi.playlists(platform, pg);
                    boolean ok = res != null && (!res.isEmpty() || pg > 1);
                    if (ok || attempt == 1) break;
                    try { Thread.sleep(800L); } catch (Throwable ignored) {}
                }
                final boolean failed = res == null || (res.isEmpty() && pg == 1);
                final List<LxApi.Pl> got = failed ? null : res;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        lxPlLoadingKeys.remove(loadKey);
                        if (loadKey.equals(plLoadingKey)) plLoadingKey = null;
                        if (platform.equals(plLoadingMode)) plLoadingMode = null;
                        final boolean manual = loadKey.equals(playlistRefreshKey);
                        if (manual) {
                            playlistRefreshKey = null;
                            if (playlistRefresh != null) playlistRefresh.finishRefresh();
                        }
                        if (got == null) {
                            // 失败不写空缓存：保留旧数据（如果有），没有旧数据时显示超时重试提示
                            lxPlFailedKeys.add(loadKey);
                            if (manual) U.toast(MainActivity.this, "歌单刷新失败，请稍后重试");
                            if ("playlist".equals(page) && platform.equals(plMode) && lxPlOpenId == null
                                    && lxPlPage.containsKey(platform) && lxPlPage.get(platform) == pg) {
                                showCustomPage(buildPlaylistPage());
                            }
                            return;
                        }
                        lxPlFailedKeys.remove(loadKey);
                        lxPlCache.put(loadKey, got);
                        lxPlCacheAt.put(loadKey, System.currentTimeMillis());
                        lxPlRefreshTried.remove(loadKey);
                        plCacheSaveDisk(platform, pg, got);
                        updatePlKnownMax(platform, pg, got.size());
                        if (manual) U.toast(MainActivity.this, "歌单已刷新");
                        if ("playlist".equals(page) && platform.equals(plMode) && lxPlOpenId == null
                                && lxPlPage.containsKey(platform) && lxPlPage.get(platform) == pg) {
                            showCustomPage(buildPlaylistPage());
                        }
                        // 首屏返回满页时，后台探测下一页是否为空：只有一页的平台直接隐藏翻页条
                        if (pg == 1 && !got.isEmpty() && !"soda".equals(platform) && !"fanqie".equals(platform)
                                && plMaxPage(platform) > 1) {
                            final String pfm = platform;
                            netPool.execute(new Runnable() {
                                @Override
                                public void run() {
                                    final List<LxApi.Pl> probe = LxApi.playlists(pfm, 2);
                                    if (probe == null) return;
                                    ui.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!probe.isEmpty()) {
                                                // 第二页已有结果时直接放进缓存，翻页不再等待
                                                String k2 = pfm + "#2";
                                                if (!lxPlCache.containsKey(k2)) {
                                                    lxPlCache.put(k2, probe);
                                                    lxPlCacheAt.put(k2, System.currentTimeMillis());
                                                }
                                            } else if (plMaxPage(pfm) > 1) {
                                                lxPlKnownMax.put(pfm, 1);
                                                if ("playlist".equals(page) && pfm.equals(plMode) && lxPlPage.get(pfm) != null
                                                        && lxPlPage.get(pfm) == 1 && lxPlOpenId == null) {
                                                    showCustomPage(buildPlaylistPage());
                                                }
                                            }
                                        }
                                    });
                                }
                            });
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
                    startPlayWithName(SongSort.apply(cur, prefs.plSortMode()), 0, "歌单 · " + (lxPlOpenName == null ? "平台歌单" : lxPlOpenName));
                } else {
                    if (!key.equals(lxPlSongsLoadingKey)) loadLxPlSongsAsync(platform, key);
                    U.toast(MainActivity.this, "歌曲还在加载中，请稍候再试");
                }
            }
        });
        actions.addView(playAll, new LinearLayout.LayoutParams(W, d(44)));
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        boolean isDaily = "__daily__".equals(lxPlOpenId);
        if (!isDaily) {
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
        }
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
                final boolean isDaily = "__daily__".equals(id);
                List<Song> got = isDaily ? LxApi.dailySongs(platform) : LxApi.playlistSongs(platform, id, srcLabel);
                if ((got == null || got.isEmpty()) && key.equals(lxPlSongsLoadingKey)) {
                    try {
                        Thread.sleep(450L);
                    } catch (Throwable ignored) {
                    }
                    got = isDaily ? LxApi.dailySongs(platform) : LxApi.playlistSongs(platform, id, srcLabel);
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
        // 第六十二轮：打开过的平台歌单再次打开时，缓存/匹配成功的在线歌曲直接显示绿色√
        MatchScheduler.restorePersisted(this, list, prefs);
        // 第六十五轮：平台歌单最多 1500 首，分批渲染，避免主线程一次建整表
        List<Song> displaySongs = SongSort.apply(list, prefs.plSortMode());
        startDetailList(chartListContainer, displaySongs, source);
        MatchScheduler.matchWindow(this, displaySongs, anchorIndexIn(displaySongs), prefs, new Runnable() {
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
                    handleSongClick(SongSort.apply(p.songs, prefs.plSortMode()), 0, plSource);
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

        // 第六十二轮：重新打开我的歌单时，缓存/匹配成功的在线歌曲直接显示绿色√
        MatchScheduler.restorePersisted(this, p.songs, prefs);
        // 第六十五轮：我的歌单（如酷狗码导入 300+ 首）也分批渲染，首屏只建 12 行
        LinearLayout rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        v.addView(rowsBox, new LinearLayout.LayoutParams(M, W));
        List<Song> displaySongs = SongSort.apply(p.songs, prefs.plSortMode());
        startDetailList(rowsBox, displaySongs, plSource);
        MatchScheduler.matchWindow(this, displaySongs, anchorIndexIn(displaySongs), prefs, new Runnable() {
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
            opts.add("手动匹配");
            keys.add("manual_match");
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
                        } else if ("manual_match".equals(key)) {
                            showManualMatch(s);
                        }
                    }
                })
                .button("取消", AppDialog.NEUTRAL, null)
                .show(root);
    }

    /** 第五十八轮：手动匹配——列出全部音源的匹配结果（评分 · 延迟 · 音质），点击试听，右下角「锁定」后以后固定用该音源。 */
    private void showManualMatch(final Song s) {
        if (s == null || isFinishing()) return;
        // 第八十三轮：打开手动匹配先暂停正在播放的歌曲，避免试听/锁定切换时两路声音叠加导致破音
        final boolean[] resumeOnDismiss = new boolean[]{false};
        final boolean[] lockedNow = new boolean[]{false};
        if (svc != null) {
            try {
                if (svc.isPlaying()) {
                    resumeOnDismiss[0] = true;
                    svc.pause();
                }
            } catch (Throwable ignored) {
            }
        }
        final List<SourceApi.Hit> hits = new ArrayList<SourceApi.Hit>();
        final SourceApi.Hit[] selected = new SourceApi.Hit[1];
        final int[] previewIdx = new int[]{-1};
        final boolean[] previewPaused = new boolean[]{false};
        final boolean[] loaded = new boolean[]{false};
        final MediaPlayer[] mpRef = new MediaPlayer[1];
        final Runnable[] releaseRef = new Runnable[1];
        final Runnable[] renderRef = new Runnable[1];
        final int[] reqIdx = new int[]{-1};
        final Runnable[] startPreview = new Runnable[1];
        // 第六十轮：试听高亮按命中对象（而不是列表下标）记录，手动匹配流式新增/重排时不会错位
        final SourceApi.Hit[] previewHit = new SourceApi.Hit[1];

        releaseRef[0] = new Runnable() {
            @Override
            public void run() {
                MediaPlayer mp = mpRef[0];
                mpRef[0] = null;
                previewIdx[0] = -1;
                previewHit[0] = null;
                previewPaused[0] = false;
                if (mp != null) {
                    try {
                        mp.stop();
                    } catch (Throwable ignored) {
                    }
                    try {
                        mp.release();
                    } catch (Throwable ignored) {
                    }
                }
            }
        };
        startPreview[0] = new Runnable() {
            @Override
            public void run() {
                final int i = reqIdx[0];
                if (i < 0 || i >= hits.size()) return;
                releaseRef[0].run();
                final SourceApi.Hit h = hits.get(i);
                try {
                    MediaPlayer mp = new MediaPlayer();
                    mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
                    mp.setDataSource(h.url);
                    mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                        @Override
                        public void onPrepared(MediaPlayer p) {
                            if (mpRef[0] != p) return;
                            try {
                                p.start();
                            } catch (Throwable ignored) {
                            }
                            previewPaused[0] = false;
                        }
                    });
                    mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        @Override
                        public void onCompletion(MediaPlayer p) {
                            previewPaused[0] = true;
                            try {
                                p.seekTo(0);
                            } catch (Throwable ignored) {
                            }
                            if (renderRef[0] != null) renderRef[0].run();
                        }
                    });
                    mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                        @Override
                        public boolean onError(MediaPlayer p, int what, int extra) {
                            if (mpRef[0] == p) {
                                previewIdx[0] = -1;
                                previewHit[0] = null;
                                previewPaused[0] = false;
                            }
                            U.toast(MainActivity.this, "试听失败，该音源链接不可用");
                            if (renderRef[0] != null) renderRef[0].run();
                            return true;
                        }
                    });
                    mpRef[0] = mp;
                    previewIdx[0] = i;
                    previewHit[0] = h;
                    previewPaused[0] = false;
                    mp.prepareAsync();
                } catch (Throwable e) {
                    previewIdx[0] = -1;
                    previewHit[0] = null;
                    U.toast(MainActivity.this, "试听失败：" + e.getMessage());
                }
                if (renderRef[0] != null) renderRef[0].run();
            }
        };

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        final TextView status = new TextView(this);
        status.setTextColor(th.sub);
        status.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(this, 12.5f));
        status.setLineSpacing(0f, 1.25f);
        SourceApi.LockInfo curLock = SourceApi.getLock(getApplicationContext(), s);
        final String lockLine = (curLock != null && curLock.sourceName != null && !curLock.sourceName.isEmpty())
                ? "\n当前已锁定：" + curLock.sourceName + (curLock.quality != null && !curLock.quality.isEmpty() ? " · " + qualityLabel(curLock.quality) : "") : "";
        status.setText("正在搜索全部音源，请稍候…" + lockLine);
        panel.addView(status, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int svH = (int) (getResources().getDisplayMetrics().heightPixels * 0.32f);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, svH);
        svlp.topMargin = U.dpi(this, 8);
        panel.addView(sv, svlp);

        renderRef[0] = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                if (hits.isEmpty()) {
                    if (loaded[0]) {
                        TextView empty = new TextView(MainActivity.this);
                        empty.setText("没有找到可用音源，可在设置里启用更多音源后重试");
                        empty.setTextColor(th.sub);
                        empty.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(MainActivity.this, 12.5f));
                        empty.setPadding(U.dpi(MainActivity.this, 10), U.dpi(MainActivity.this, 16), U.dpi(MainActivity.this, 10), U.dpi(MainActivity.this, 16));
                        list.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    }
                    return;
                }
                for (int i = 0; i < hits.size(); i++) {
                    final int idx = i;
                    final SourceApi.Hit h = hits.get(i);
                    final boolean sel = selected[0] == h;
                    final boolean playingRow = previewHit[0] == h;
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(U.dpi(MainActivity.this, 12), U.dpi(MainActivity.this, 8), U.dpi(MainActivity.this, 12), U.dpi(MainActivity.this, 8));
                    if (playingRow) {
                        row.setBackground(U.roundBg(th.rowSel, U.dp(MainActivity.this, 10), th.accent, U.dp(MainActivity.this, 1.5f)));
                    } else if (sel) {
                        row.setBackground(U.roundBg(th.chipBg, U.dp(MainActivity.this, 10), th.accent, U.dp(MainActivity.this, 1.5f)));
                    } else {
                        row.setBackground(U.roundBg(th.cardPressed, U.dp(MainActivity.this, 10)));
                    }
                    LinearLayout texts = new LinearLayout(MainActivity.this);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    TextView nameTv = new TextView(MainActivity.this);
                    nameTv.setText(h.source + " · " + qualityLabel(h.quality));
                    nameTv.setTextColor(th.text);
                    nameTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(MainActivity.this, 13.5f));
                    nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                    nameTv.setSingleLine(true);
                    nameTv.setEllipsize(TextUtils.TruncateAt.END);
                    TextView subTv = new TextView(MainActivity.this);
                    String plat = platformLabel(h.platform);
                    subTv.setText("评分 " + h.score + "% · 延迟 " + h.costMs + "ms" + (plat.isEmpty() ? "" : " · " + plat));
                    subTv.setTextColor(th.sub);
                    subTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(MainActivity.this, 11.5f));
                    subTv.setSingleLine(true);
                    texts.addView(nameTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    texts.addView(subTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView actTv = new TextView(MainActivity.this);
                    actTv.setText(playingRow ? (previewPaused[0] ? "已暂停" : "试听中…") : "试听");
                    actTv.setTextColor(th.accent);
                    actTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.ts(MainActivity.this, 12f));
                    actTv.setTypeface(Typeface.DEFAULT_BOLD);
                    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    alp.leftMargin = U.dpi(MainActivity.this, 8);
                    row.addView(actTv, alp);
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            selected[0] = h;
                            if (previewHit[0] == h && mpRef[0] != null) {
                                MediaPlayer mp = mpRef[0];
                                try {
                                    if (mp.isPlaying()) {
                                        mp.pause();
                                        previewPaused[0] = true;
                                    } else if (previewPaused[0]) {
                                        mp.start();
                                        previewPaused[0] = false;
                                    }
                                } catch (Throwable ignored) {
                                }
                                renderRef[0].run();
                                return;
                            }
                            reqIdx[0] = idx;
                            startPreview[0].run();
                        }
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rlp.topMargin = U.dpi(MainActivity.this, 6);
                    list.addView(row, rlp);
                }
            }
        };

        AppDialog.create(this, th)
                .title("手动匹配 · " + s.titleText())
                .message(s.artistText())
                .view(panel)
                .wide()
                .onDismiss(new Runnable() {
                    @Override
                    public void run() {
                        releaseRef[0].run();
                        // 延迟 150ms 判断：点「锁定」时 dismiss 先执行、onClick 后执行，锁定后由 applyLockedMatch 接管播放
                        ui.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (!lockedNow[0] && resumeOnDismiss[0] && svc != null && !svc.isPlaying()) {
                                    try { svc.play(); } catch (Throwable ignored) {}
                                }
                            }
                        }, 150L);
                    }
                })
                .button("取消", AppDialog.NEGATIVE, null)
                .button("锁定", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        final SourceApi.Hit pick = selected[0];
                        if (pick == null) {
                            U.toast(MainActivity.this, "请先点击一首试听，选择要锁定的音源");
                            return;
                        }
                        lockedNow[0] = true;
                        // 先释放试听播放器并确保主播放器停稳，再清缓存按锁定音源重新加载
                        releaseRef[0].run();
                        if (svc != null) {
                            try { svc.pause(); } catch (Throwable ignored) {}
                        }
                        SourceApi.setLock(getApplicationContext(), s, pick);
                        U.toast(MainActivity.this, "已锁定音源：" + pick.source + (pick.quality != null && !pick.quality.isEmpty() ? " · " + qualityLabel(pick.quality) : ""));
                        if (svc != null) svc.applyLockedMatch(s);
                    }
                })
                .show(root);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<SourceApi.Hit> res = SourceApi.matchAll(s, prefs, getApplicationContext(), new SourceApi.MatchListener() {
                    @Override
                    public void onProgress(final String text) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!loaded[0]) status.setText(text + lockLine);
                            }
                        });
                    }
                }, new SourceApi.OnHit() {
                    @Override
                    public void onHit(final List<SourceApi.Hit> sortedHits, final int done, final int total) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing()) return;
                                loaded[0] = true;
                                hits.clear();
                                hits.addAll(sortedHits);
                                status.setText("已找到 " + hits.size() + " 个可用音源 · 正在继续搜索（已完成 " + done + "/" + total + "）\n点击可先试听，选中后点右下角「锁定」" + lockLine);
                                renderRef[0].run();
                            }
                        });
                    }
                });
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        loaded[0] = true;
                        hits.clear();
                        if (res != null) hits.addAll(res);
                        status.setText(hits.isEmpty() ? "没有找到可用音源，可在设置里启用更多音源后重试"
                                : "找到 " + hits.size() + " 个可用音源，点击试听，选中后点右下角「锁定」" + lockLine);
                        renderRef[0].run();
                    }
                });
            }
        }, "fm-manual-match").start();
    }

    private static String qualityLabel(String q) {
        if (q == null) return "";
        if ("128k".equals(q)) return "128K";
        if ("320k".equals(q)) return "320K";
        if ("flac".equals(q)) return "FLAC";
        if ("flac24bit".equals(q)) return "FLAC 24bit";
        return q;
    }

    private static String platformLabel(String p) {
        if ("wy".equals(p)) return "网易云";
        if ("tx".equals(p)) return "QQ音乐";
        if ("kg".equals(p)) return "酷狗";
        if ("kw".equals(p)) return "酷我";
        return "";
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

        // 第四十七轮：按用户要求删掉所有解释性字段（副标题、每行说明、读取酷我/解密酷我等字样），只留权限名称 + 授权状态 + 去授权
        TextView head = tv("权限管理", 18f, th.text, true);
        v.addView(head);

        boolean noti = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        addPermRow(v, "通知权限", noti, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM_NOTI);
            }
        });
        addPermRow(v, "悬浮窗权限", hasOverlayPerm(), new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                openOverlaySettings();
            }
        });
        addPermRow(v, "本地音乐读取", hasAudioPerm(), new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                requestStoragePermissionFlow();
            }
        });
        final boolean rootOk = RootUtil.cachedRoot();
        addPermRow(v, "Root 权限", rootOk, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                U.toast(MainActivity.this, "正在申请 Root 权限…");
                RootUtil.reset();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final boolean ok = RootUtil.check();
                        KuwoKeys.invalidate();
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                U.toast(MainActivity.this, ok ? "Root 权限已授权" : "未获得 Root 权限");
                                if ("perm".equals(page)) showCustomPage(buildPermPage());
                            }
                        });
                    }
                }, "fm-root-request").start();
            }
        });
        if (!RootUtil.isKnown()) {
            // 首次进入权限页：后台检测一次 Root 状态并刷新显示
            new Thread(new Runnable() {
                @Override
                public void run() {
                    RootUtil.check();
                    final boolean ok = RootUtil.cachedRoot();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if ("perm".equals(page)) showCustomPage(buildPermPage());
                        }
                    });
                }
            }, "fm-root-detect").start();
        }
        sv.addView(v, new ViewGroup.LayoutParams(M, W));
        return sv;
    }

    private void addPermRow(LinearLayout parent, String title, boolean granted, final View.OnClickListener action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(d(16), d(14), d(16), d(14));
        card.setBackground(U.roundBg(th.card, d(14), th.cardStroke, 1));

        TextView t = tv(title, 14.5f, th.text, true);
        card.addView(t, llp(0, W, 1));
        TextView st = tv(granted ? "已授权" : "未授权", 11.5f, granted ? 0xFF34C77B : 0xFFE5484D, true);
        st.setPadding(d(10), d(4), d(10), d(4));
        st.setBackground(U.roundBg(granted ? 0x1F34C77B : 0x22E5484D, d(12)));
        card.addView(st);

        if (!granted && action != null) {
            TextView btn = tv("去授权", 12.5f, th.accent, true);
            btn.setPadding(d(10), d(4), 0, d(4));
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

        String verName = "0.0.46";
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
            // 第六十四轮：匹配失败的歌点击后重新匹配，匹配成功（出现绿勾）时自动开始播放（之前只重匹配不播放）
            MatchScheduler.retryOne(this, s, prefs, new Runnable() {
                @Override
                public void run() {
                    refreshMatchUi();
                    if (s.matchState == Song.MATCH_READY) {
                        startPlayWithName(list, pos, source);
                    }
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
        // 第六十二轮：首次使用未添加任何音源时，点在线歌曲先弹窗提示并可直接跳转到音源设置
        final Song target = list.get(index);
        if (target != null && target.online && !SourceApi.hasUsableSource(prefs)
                && SourceApi.getLock(getApplicationContext(), target) == null) {
            showNoSourceDialog();
            return;
        }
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

    /** 第六十二轮：未添加任何音源时点在线歌曲的引导弹窗（左下角取消 / 右下角转到音源设置）。 */
    private void showNoSourceDialog() {
        if (isFinishing()) return;
        AppDialog.create(this, th)
                .title("还没有可用音源")
                .message(prefs.sourceProtocol() == Prefs.PROTOCOL_MF
                        ? "在线歌曲需要先在设置里添加并启用 MusicFree 音源才能播放。\n本软件不内置任何音源，请前往「设置 → 在线音源」导入 MusicFree 插件或订阅。"
                        : "在线歌曲需要先在设置里添加并启用音源才能播放。\n本软件不内置任何音源，请前往「设置 → 在线音源」手动添加。")
                .button("取消", AppDialog.NEGATIVE, null)
                .button("转到音源设置", AppDialog.POSITIVE, new AppDialog.OnButton() {
                    @Override
                    public void onClick() {
                        settingsScrollY = 0;
                        settingsJumpToSources = true;
                        selectPage("settings", true);
                    }
                })
                .show(root);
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
        /** 第四十六轮：本地文件夹内页的普通排列复用此适配器，副标题末尾追加文件大小。 */
        boolean localCatSize = false;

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
                h.title.setEllipsize(TextUtils.TruncateAt.END);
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
                h.sub.setEllipsize(TextUtils.TruncateAt.END);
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
            String brText = qualityText(s);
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
                String subLine = s.artistText() + " · " + s.albumText();
                if (localCatSize) {
                    String sz = sizeText(s.size);
                    if (!sz.isEmpty()) subLine = subLine + " · " + sz;
                }
                h.sub.setText(subLine);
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
                            // 第七十四轮：快速上滑到底时不再进入底部上拉回弹，避免列表看着像自动往回退
                            tracking = false;
                            break;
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
                        // 底部不再做负方向上拉位移（原逻辑会让快速滑动到底的列表回弹）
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
        private String noun = "榜单";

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

        /** 第八十四轮：下拉刷新提示语按页面定制（榜单 / 歌单 / 本地音乐）。 */
        void setNoun(String n) {
            if (n != null && !n.isEmpty()) noun = n;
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
            boolean wasRefreshing = refreshing;
            refreshing = false;
            pulling = false;
            pull = 0;
            setTipHeight(0);
            if (tip != null) tip.setText("");
            // 第七十四轮：只有用户主动下拉刷新结束才回到顶部；榜单后台静默加载完成不能重置滚动位置，
            // 否则快速滑动时数据刚好返回，列表会被瞬间拉回顶部（看起来像自动往回退）。
            if (wasRefreshing) scrollTo(0, 0);
        }

        private void startRefresh() {
            refreshing = true;
            setTipHeight(d(38));
            if (tip != null) {
                tip.setAlpha(1f);
                tip.setText("正在刷新" + noun + "…");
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
                    tip.setText(pull >= trigger ? "松开刷新" + noun : "下拉刷新" + noun);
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
            String br = qualityText(s);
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