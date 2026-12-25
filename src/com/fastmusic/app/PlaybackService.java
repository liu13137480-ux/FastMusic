package com.fastmusic.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 播放核心：MediaPlayer + MediaSession + 前台通知。 */
public class PlaybackService extends Service {
    private static final String TAG = "FastMusic";
    private static final String CHANNEL_ID = "playback";
    private static final int NOTIF_ID = 1001;
    private static final String ACTION_TOGGLE = "com.fastmusic.app.action.TOGGLE";
    private static final String ACTION_NEXT = "com.fastmusic.app.action.NEXT";
    private static final String ACTION_PREV = "com.fastmusic.app.action.PREV";
    public static final int MODE_LOOP = 0;
    public static final int MODE_ONE = 1;
    public static final int MODE_SHUFFLE = 2;

    public interface StateListener {
        void onPlaybackState();
    }

    public class LocalBinder extends Binder {
        public PlaybackService get() {
            return PlaybackService.this;
        }
    }

    static volatile PlaybackService INSTANCE;

    private final IBinder binder = new LocalBinder();
    private final List<StateListener> listeners = new CopyOnWriteArrayList<>();
    private final List<Song> queue = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** 第二十五轮：匹配过程状态（正在匹配 · 音源数 · 延迟 · 相似度 → 匹配成功），供音乐条 / 播放页展示。 */
    private volatile String liveMatchText = "";
    private volatile long liveMatchAt = 0L;
    private final Random rnd = new Random();

    private MediaPlayer player;
    private SessionBridge sessionBridge;
    private AudioManager audioManager;
    private Object focusRequest;
        private int consecutiveMiss = 0;
    private int index = -1;
    private int mode = MODE_LOOP;
    private boolean prepared;
    private boolean playing;
    private boolean pendingAutoPlay;
    private boolean focusPaused;
    private boolean foreground;
    /** 第二十六轮：播放卡住自愈与点击暂停/播放自动重新匹配。 */
    private long playStartedAt = 0L;
    private long lastProgressAt = 0L;
    private long lastProgressPos = 0L;
    private int prepareSeq = 0;
    private int prepareRetryCount = 0;
    private long durationMs;
    /** 第二十一轮：系统播放器偶发 getCurrentPosition() 恒为 0（声音正常）时的墙钟兜底进度。 */
    private long clockPosMs = 0;
    private long clockWallMs = 0;
    private Song current;
    private String lrcRaw = "";
    private String lyricSource = "";
    private Lrc lrc;
    private boolean lyricsReady;
    private Bitmap cover;
    private String queueName = "本地音乐";
    private int loadToken = 0;
    /** 第三十轮：当前是否正在为歌曲准备/匹配；true 时点击暂停/播放按钮直接中断匹配。 */
    private volatile boolean preparing = false;
    private volatile boolean resolving = false;
    private volatile SourceApi.Cancel activeCancel;
    private Prefs prefs;
    private BroadcastReceiver carSleepReceiver;
    private boolean carSleepDone = false;

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int f) {
                    if (f == AudioManager.AUDIOFOCUS_LOSS || f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (playing) {
                            focusPaused = true;
                            pause();
                        }
                    } else if (f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        if (player != null) try {
                            player.setVolume(0.25f, 0.25f);
                        } catch (Throwable ignored) {
                        }
                    } else if (f == AudioManager.AUDIOFOCUS_GAIN) {
                        if (player != null) try {
                            player.setVolume(1f, 1f);
                        } catch (Throwable ignored) {
                        }
                        if (focusPaused) {
                            focusPaused = false;
                            play();
                        }
                    }
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();
        INSTANCE = this;
        prefs = new Prefs(this);
        Zh.setEnabled(prefs.t2s());
        mode = prefs.playMode();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        createChannel();
        initSession();
        registerCarSleepReceiver();
    }

    /**
     * 第十八轮：车机休眠守护。
     * 只监听系统休眠/熄屏广播（以及调试广播），收到后暂停播放、保存进度、撤下通知、停止自身服务，
     * 最后仅结束本应用进程；绝不调用 PowerManager 休眠 API，也不触碰车机其他进程与休眠流程。
     */
    private void registerCarSleepReceiver() {
        try {
            if (carSleepReceiver != null) return;
            carSleepReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    String a = intent.getAction();
                    boolean sleep = false;
                    if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                        sleep = true;
                    } else if (Intent.ACTION_SHUTDOWN.equals(a)
                            || "android.intent.action.QUICKBOOT_POWEROFF".equals(a)
                            || "android.intent.action.ACTION_SHUTDOWN".equals(a)) {
                        sleep = true;
                    } else if ("com.fastmusic.app.action.CAR_SLEEP".equals(a)) {
                        sleep = true;
                    } else if ("android.intent.action.CLOSE_SYSTEM_DIALOGS".equals(a)) {
                        String reason = intent.getStringExtra("reason");
                        sleep = "sleep".equals(reason) || "dream".equals(reason) || "lock".equals(reason);
                    }
                    if (sleep) handleCarSleep();
                }
            };
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SHUTDOWN);
            f.addAction("android.intent.action.QUICKBOOT_POWEROFF");
            f.addAction("android.intent.action.ACTION_SHUTDOWN");
            f.addAction("android.intent.action.CLOSE_SYSTEM_DIALOGS");
            f.addAction("com.fastmusic.app.action.CAR_SLEEP");
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(carSleepReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(carSleepReceiver, f);
            }
        } catch (Throwable e) {
            Log.w(TAG, "register sleep receiver fail", e);
            carSleepReceiver = null;
        }
    }

    void handleCarSleep() {
        if (carSleepDone) return;
        carSleepDone = true;
        try {
            // 1) 自动暂停并保存播放进度
            if (player != null && prepared && playing) {
                try {
                    player.pause();
                } catch (Throwable ignored) {
                }
                playing = false;
            }
            saveProgress();
            try {
                updateSession();
                notifyState();
            } catch (Throwable ignored) {
            }
            // 2) 移除通知并停止前台，避免占用车机休眠资源
            try {
                stopForeground(true);
            } catch (Throwable ignored) {
            }
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(NOTIF_ID);
            } catch (Throwable ignored) {
            }
            try {
                if (focusRequest != null) {
                    AudioCompat.abandon(audioManager, focusRequest, focusListener);
                    focusRequest = null;
                }
            } catch (Throwable ignored) {
            }
            // 3) 停止自身服务，随后只结束本应用进程（不影响车机系统休眠进程）
            try {
                stopSelf();
            } catch (Throwable ignored) {
            }
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        android.os.Process.killProcess(android.os.Process.myPid());
                    } catch (Throwable ignored) {
                    }
                }
            }, 260);
        } catch (Throwable e) {
            Log.w(TAG, "car sleep fail", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_TOGGLE.equals(a)) toggle();
        else if (ACTION_NEXT.equals(a)) next(false);
        else if (ACTION_PREV.equals(a)) prev();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        saveProgress();
        if (carSleepReceiver != null) {
            try {
                unregisterReceiver(carSleepReceiver);
            } catch (Throwable ignored) {
            }
            carSleepReceiver = null;
        }
        loadToken++;
        preparing = false;
        cancelActiveResolve();
        MatchScheduler.cancel();
        releasePlayer();
        if (sessionBridge != null) {
            sessionBridge.release();
            sessionBridge = null;
        }
        if (focusRequest != null) {
            AudioCompat.abandon(audioManager, focusRequest, focusListener);
            focusRequest = null;
        }
        io.shutdownNow();
        if (INSTANCE == this) INSTANCE = null;
        super.onDestroy();
    }

    // ==================== 对外状态 ====================

    void addListener(StateListener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    void removeListener(StateListener l) {
        listeners.remove(l);
    }

    private void notifyState() {
        for (StateListener l : listeners) {
            try {
                l.onPlaybackState();
            } catch (Throwable ignored) {
            }
        }
    }

    private void setMatchStatus(String text, boolean success) {
        liveMatchText = text == null ? "" : text;
        liveMatchAt = success || text != null ? System.currentTimeMillis() : 0L;
        notifyState();
    }

    private void clearMatchStatus() {
        liveMatchText = "";
        liveMatchAt = 0L;
    }

    /** 当前应展示的匹配状态；空串表示可以显示歌词。匹配成功提示保留 1.4 秒后切回歌词。 */
    String matchDisplayText() {
        Song c = current;
        if (c == null) return "";
        if (c.needsMatch() && c.matchState != Song.MATCH_READY) {
            return liveMatchText.isEmpty() ? "正在匹配音源…" : liveMatchText;
        }
        if (liveMatchAt > 0L && System.currentTimeMillis() - liveMatchAt < 1400L && !liveMatchText.isEmpty()) {
            return liveMatchText;
        }
        return "";
    }

    boolean isMatchPending() {
        Song c = current;
        return c != null && c.needsMatch() && c.matchState != Song.MATCH_READY;
    }

    List<Song> queue() {
        return queue;
    }

    String queueName() {
        return queueName;
    }

    int index() {
        return index;
    }

    Song currentSong() {
        return current;
    }

    boolean isPlaying() {
        return playing;
    }

    /** 切歌加载中且准备自动播放：播放页用它保持暂停图标，避免上一曲/下一曲时图标闪动跳变。 */
    boolean isPlayingOrLoading() {
        return playing || (current != null && !prepared && pendingAutoPlay);
    }

    boolean isPrepared() {
        return prepared;
    }

    long duration() {
        return durationMs;
    }

    private void anchorClock(long posMs) {
        clockPosMs = Math.max(0, posMs);
        clockWallMs = SystemClock.elapsedRealtime();
    }

    /** 直接向 MediaPlayer 询问进度（异常时返回 0）。 */
    private long rawPosition() {
        if (player != null && prepared) {
            try {
                return player.getCurrentPosition();
            } catch (Throwable ignored) {
            }
        }
        return 0;
    }

    long position() {
        if (player != null && prepared) {
            long real = rawPosition();
            long now = SystemClock.elapsedRealtime();
            if (real > 0) {
                anchorClock(real);
                return real;
            }
            if (playing) {
                // 某些车机/流媒体解码下声音正常但 getCurrentPosition() 偶发一直返回 0：
                // 用「起播/暂停时的位置 + 经过的墙钟时间」兜底，保证时间条和歌词继续走。
                if (clockWallMs <= 0) anchorClock(clockPosMs);
                long est = clockPosMs + Math.max(0, now - clockWallMs);
                if (durationMs > 0) est = Math.min(est, durationMs);
                return Math.max(0, est);
            }
            return clockPosMs;
        }
        return 0;
    }

    Lrc lyric() {
        return lrc;
    }

    /** 当前歌曲歌词是否已经拉取完成（包括确认没有歌词），用于区分“加载中”和“纯音乐”。 */
    boolean lyricsReady() {
        return lyricsReady;
    }

    String lyricRaw() {
        return lrcRaw;
    }

    String lyricSource() {
        return lyricSource;
    }

    Bitmap cover() {
        return cover;
    }

    int mode() {
        return mode;
    }

    void cycleMode() {
        mode = (mode + 1) % 3;
        if (prefs != null) prefs.setPlayMode(mode);
        notifyState();
    }

    void setMode(int m) {
        mode = ((m % 3) + 3) % 3;
        if (prefs != null) prefs.setPlayMode(mode);
        notifyState();
    }

    // ==================== 播放控制 ====================

    void setQueue(List<Song> list, int start, String name, boolean autoPlay) {
        if (list == null || list.isEmpty()) return;
        queue.clear();
        queue.addAll(list);
        queueName = name == null || name.isEmpty() ? "本地音乐" : name;
        index = Math.max(0, Math.min(start, queue.size() - 1));
        // 第三十二轮：新队列不再清空/重置任何歌曲的匹配状态。
        // 之前这里会把所有非 10 分钟内匹配的歌曲强制改成未匹配并清空直链，
        // 导致点播另一首歌时整列已匹配的绿色√变成未匹配，甚至自动重新开始匹配。
        // 匹配成功的状态在本会话内保持，只有播放失败时才由 stopOnFailure 标为失败。
        MainQueueStore.save(getApplicationContext(), queueName, index, queue);
        loadCurrent(autoPlay);
    }

    /** 当前播放队列快照（主界面显示当前歌单用）。 */
    List<Song> queueSnapshot() {
        return new ArrayList<>(queue);
    }

    private void handleNoSource(final int token) {
        if (token != loadToken) return;
        // 第三十一轮：匹配不到不再自动跳下一首，停在当前歌曲等用户点击重试
        stopOnFailure(token, current, "匹配失败，点击播放重试");
        U.toast(getApplicationContext(), "匹配失败，点击播放可重新匹配");
    }

    /** 匹配失败/播放失败：停在当前歌曲并置为失败状态，不自动切歌，避免一首接一首不停跳过。 */
    private void stopOnFailure(final int token, final Song s, final String msg) {
        if (token != loadToken) return;
        cancelActiveResolve();
        preparing = false;
        resolving = false;
        prepared = false;
        playing = false;
        pendingAutoPlay = false;
        if (s != null && s.needsMatch()) {
            s.matchState = Song.MATCH_FAILED;
            s.resolvedUri = null;
            s.resolvedAt = 0L;
            MatchScheduler.forget(s);
        }
        setMatchStatus(msg, false);
        notifyState();
    }

    private void cancelActiveResolve() {
        SourceApi.Cancel c = activeCancel;
        activeCancel = null;
        if (c != null) c.cancel();
        resolving = false;
    }

    /** 点击暂停/播放按钮：直接中断正在进行的匹配，不自动切歌；再次点击可重新开始匹配。 */
    private void abortPrepare(String msg) {
        loadToken++;
        prepareSeq++;
        cancelActiveResolve();
        MatchScheduler.cancel();
        preparing = false;
        prepared = false;
        playing = false;
        pendingAutoPlay = false;
        if (current != null && current.needsMatch()) {
            current.matchState = Song.MATCH_UNKNOWN;
            current.resolvedUri = null;
            current.resolvedAt = 0L;
        }
        setMatchStatus(msg == null ? "已中断匹配" : msg, false);
        notifyState();
    }

    /** 已匹配成功但无法播放（MediaPlayer 报错/准备超时）：标记失败并停在当前歌曲，不再自动切下一首。 */
    private void failMatchedAndStop(final int token, final Song s, final String msg) {
        if (token != loadToken) return;
        stopOnFailure(token, s, msg);
        U.toast(getApplicationContext(), msg);
    }

    private void loadCurrent(final boolean autoPlay) {
        if (index < 0 || index >= queue.size()) return;
        if (prefs != null && prefs.rememberProgress() && current != null && player != null && prepared) {
            prefs.setLastPlay(songKey(current), position());
        }
        releasePlayer();
        cancelActiveResolve();
        MatchScheduler.cancel();
        final int token = ++loadToken;
        prepareSeq++;
        current = queue.get(index);
        preparing = current != null && current.online;
        resolving = false;
        MainQueueStore.save(getApplicationContext(), queueName, index, queue);
        liveMatchText = "";
        liveMatchAt = 0L;
        if (current != null) {
            // 预匹配好的直链直接复用，不再清空（之前清空会让后台预匹配完全白做，每首都要重新等 3 秒）
            boolean fresh = current.resolvedUri != null && current.resolvedUri.startsWith("http")
                    && System.currentTimeMillis() - current.resolvedAt < 10 * 60 * 1000L;
            // 第三十二轮：已匹配成功的歌曲（绿色√）不清状态、不自动重新匹配；直链过期也先继续用，播放失败再标失败
            if (!fresh && current.matchState != Song.MATCH_READY) {
                // 之前匹配成功过（内存缓存命中）直接复用直链，不重新匹配
                String cached = SourceApi.cachedUrl(current, prefs);
                if (cached != null && cached.startsWith("http")) {
                    current.resolvedUri = cached;
                    current.resolvedAt = System.currentTimeMillis();
                    if (current.matchState != Song.MATCH_READY) current.matchState = Song.MATCH_READY;
                    MatchScheduler.rememberReady(current);
                } else {
                    current.resolvedUri = null;
                    current.resolvedAt = 0;
                }
            }
        }
        prepared = false;
        playing = false;
        pendingAutoPlay = autoPlay;
        playStartedAt = 0L;
        lastProgressAt = SystemClock.elapsedRealtime();
        lastProgressPos = 0L;
        anchorClock(0);
        focusPaused = false;
        durationMs = current.durationMs;
        lrc = null;
        lyricsReady = false;
        lrcRaw = "";
        lyricSource = "";
        cover = CoverLoader.peek(current.id);
        updateSession();
        notifyState();

        main.post(new Runnable() {
            @Override
            public void run() {
                if (token != loadToken) return;
                final Song target = current;
                if (target == null) return;
                if (target.online) {
                    io.execute(new Runnable() {
                        @Override
                        public void run() {
                            final Context app = getApplicationContext();
                            String found = null;
                            // 1) 已完整缓存（歌曲音频）：直接本地播放，无需联网
                            File cached = OnlineCache.cachedAudio(app, target);
                            if (cached != null) {
                                found = Uri.fromFile(cached).toString();
                                OnlineCache.touchPlay(app, target);
                                if (target.needsMatch()) {
                                    target.matchState = Song.MATCH_READY;
                                    setMatchStatus("匹配成功 · 已缓存音频，直接播放", true);
                                }
                                Log.d(TAG, "online cache hit title=" + target.titleText());
                            }
                            if (found == null && target.needsMatch()) {
                                // 2) 普通在线歌曲：优先使用后台预匹配好的直链；没预匹配到再现场匹配一次
                                boolean readyUrl = target.resolvedUri != null && target.resolvedUri.startsWith("http")
                                        && (System.currentTimeMillis() - target.resolvedAt < 10 * 60 * 1000L
                                        || target.matchState == Song.MATCH_READY);
                                if (readyUrl) {
                                    found = target.resolvedUri;
                                    target.matchState = Song.MATCH_READY;
                                    setMatchStatus("匹配成功 · 预匹配音源已就绪", true);
                                    Log.d(TAG, "use pre-matched source title=" + target.titleText());
                                } else if (target.matchState != Song.MATCH_FAILED) {
                                    target.matchState = Song.MATCHING;
                                    setMatchStatus("正在匹配音源…", false);
                                    final SourceApi.Cancel cancel = new SourceApi.Cancel();
                                    activeCancel = cancel;
                                    resolving = true;
                                    if (token != loadToken) {
                                        resolving = false;
                                        return;
                                    }
                                    String url = SourceApi.resolveFastest(target, prefs, app, new SourceApi.MatchListener() {
                                        @Override
                                        public void onProgress(String text) {
                                            if (token == loadToken && !cancel.isCancelled()) setMatchStatus(text, false);
                                        }
                                    }, cancel);
                                    if (activeCancel == cancel) activeCancel = null;
                                    resolving = false;
                                    if (token != loadToken || cancel.isCancelled()) {
                                        Log.d(TAG, "匹配已中断 title=" + target.titleText());
                                        return;
                                    }
                                    preparing = false;
                                    if (url != null && url.startsWith("http")) {
                                        found = url;
                                        target.resolvedUri = url;
                                        target.resolvedAt = System.currentTimeMillis();
                                        target.matchState = Song.MATCH_READY;
                                        MatchScheduler.rememberReady(target);
                                    } else {
                                        target.matchState = Song.MATCH_FAILED;
                                        setMatchStatus("匹配失败，点击播放重试", false);
                                    }
                                }
                            }
                            final String picked = found;
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (token != loadToken) return;
                                    if (picked != null && (picked.startsWith("http") || picked.startsWith("file://"))) {
                                        consecutiveMiss = 0;
                                        target.resolvedUri = picked;
                                        target.resolvedAt = System.currentTimeMillis();
                                        startPlayer(target, token, autoPlay);
                                    } else {
                                        Log.w(TAG, "在线音源匹配失败 title=" + target.titleText());
                                        handleNoSource(token);
                                    }
                                }
                            });
                        }
                    });
                    return;
                }
                startPlayer(target, token, autoPlay);
            }
        });
        loadLyricsAndCover(current, token);
    }

    /** 在主线创建 MediaPlayer 并准备播放（本地文件 / content Uri / 在线 http(s) 直链通用）。 */
    private void startPlayer(final Song s, final int token, final boolean autoPlay) {
        if (token != loadToken) return;
        try {
            final MediaPlayer mp = new MediaPlayer();
            AudioCompat.applyAttrs(mp);
            String playUrl = (s.resolvedUri != null && !s.resolvedUri.isEmpty()
                    && (s.resolvedUri.startsWith("file://")
                    || (s.resolvedUri.startsWith("http") && (System.currentTimeMillis() - s.resolvedAt < 10 * 60 * 1000L
                    || s.matchState == Song.MATCH_READY))))
                    ? s.resolvedUri : s.uri;
            if (playUrl == null || playUrl.isEmpty()) playUrl = s.uri;
            if (playUrl == null || playUrl.isEmpty()) {
                Log.w(TAG, "empty play url title=" + s.titleText());
                return;
            }
            // 所有在线直链统一走本地缓存代理：边播边缓存，完整缓存后下次直接本地播放
            if (playUrl.startsWith("http") && s.online) {
                playUrl = OnlineCache.preparePlay(getApplicationContext(), s, playUrl);
            }
            mp.setDataSource(PlaybackService.this, Uri.parse(playUrl));
                    mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                        @Override
                        public void onPrepared(MediaPlayer p) {
                            if (token != loadToken) return;
                            preparing = false;
                            resolving = false;
                            prepared = true;
                            pendingAutoPlay = false;
                            prepareSeq++;
                            prepareRetryCount = 0;
                            consecutiveMiss = 0;
                            int d = p.getDuration();
                            if (d > 0) durationMs = d;
                            long startPos = 0L;
                            // 记忆播放进度：同一首歌再次播放时自动回到上次位置
                            if (prefs != null && prefs.rememberProgress()
                                    && songKey(s).equals(prefs.lastPlayKey())) {
                                long lp = prefs.lastPlayPos();
                                if (lp > 1500L && (d <= 0 || lp < d - 3000L)) {
                                    try {
                                        p.seekTo((int) lp);
                                        startPos = lp;
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                            anchorClock(startPos);
                            if (autoPlay) {
                                requestFocus();
                                try {
                                    p.start();
                                } catch (Throwable ignored) {
                                }
                                playing = true;
                                long nowPlay = SystemClock.elapsedRealtime();
                                playStartedAt = nowPlay;
                                lastProgressAt = nowPlay;
                                lastProgressPos = startPos;
                                anchorClock(startPos);
                                startForegroundNow();
                            }
                            updateSession();
                            notifyState();
                        }
                    });
                    mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        @Override
                        public void onCompletion(MediaPlayer p) {
                            if (token != loadToken) return;
                            anchorClock(0);
                            if (prefs != null && current != null) prefs.setLastPlay(songKey(current), 0L);
                            next(true);
                        }
                    });
                    mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                        @Override
                        public boolean onError(MediaPlayer p, int what, int extra) {
                            Log.w(TAG, "播放失败 what=" + what + " extra=" + extra
                                    + " title=" + (current != null ? current.title : ""));
                            if (token != loadToken) return true;
                            prepared = false;
                            playing = false;
                            failMatchedAndStop(token, s, "播放失败，点击播放重试");
                            return true;
                        }
                    });
                    player = mp;
                    mp.prepareAsync();
                    // 播放准备超过 5 秒：提示匹配失败并停在当前歌曲，等用户点击重试（不再自动切下一首）
                    final int seq = ++prepareSeq;
                    main.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (token != loadToken || seq != prepareSeq || player != mp || prepared) return;
                            Log.w(TAG, "prepare timeout(5s) title=" + s.titleText());
                            failMatchedAndStop(token, s, "匹配超时，点击播放重试");
                        }
                    }, 5000);
        } catch (Throwable e) {
            Log.e(TAG, "load fail", e);
            pendingAutoPlay = false;
            notifyState();
        }
    }

    private void loadLyricsAndCover(final Song s, final int token) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = CoverLoader.load(getApplicationContext(), s);
                String raw = null;
                String srcName = "";
                // 1) 本地曲目：先读本地边车 / 内嵌歌词
                if (!s.online) {
                    try {
                        LocalLyrics.Hit hit = LocalLyrics.load(getApplicationContext(), s.uri, s.titleText(), s.artistText(), s.durationMs);
                        if (hit != null && hit.lrc != null && !hit.lrc.trim().isEmpty()) {
                            raw = hit.lrc;
                            srcName = hit.source;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                // 2) 本地没有 / 在线曲目：从在线歌词接口获取（设置里不再提供来源顺序选项，点击切换已删除）
                boolean allowOnline = prefs == null || prefs.onlineLyrics();
                String embeddedTrans = null;
                String lyricTitle = s.titleText();
                String lyricArtist = s.artistText();
                if ((raw == null || raw.trim().isEmpty()) && allowOnline && OnlineApi.isNetworkAvailable(getApplicationContext())) {
                    try {
                        OnlineApi.LyricResult hit = OnlineApi.fetchLyrics(getApplicationContext(), s, s.durationMs);
                        if (hit != null && hit.raw != null && !hit.raw.trim().isEmpty()) {
                            raw = hit.raw;
                            srcName = hit.source;
                            if (hit.trans != null && !hit.trans.trim().isEmpty()) embeddedTrans = hit.trans;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                final Bitmap fbm = bm;
                final String fraw = raw;
                final String fsrc = srcName;
                String trans = null;
                if (fraw != null && !fraw.trim().isEmpty()) {
                    String cachedTrans = LyricCache.getTrans(getApplicationContext(), lyricTitle, lyricArtist);
                    if (embeddedTrans != null && !embeddedTrans.trim().isEmpty()) {
                        trans = embeddedTrans;
                        LyricCache.putTrans(getApplicationContext(), lyricTitle, lyricArtist, embeddedTrans);
                    } else if (cachedTrans != null && !cachedTrans.trim().isEmpty()) {
                        trans = cachedTrans;
                    } else if (prefs != null && prefs.lyricTranslation()) {
                        // 内嵌翻译缺失时，按歌名+歌手在线补取双语歌词（与上面同一时间轴，Lrc.parse 会做对齐）
                        try {
                            trans = OnlineApi.fetchTranslation(getApplicationContext(), s);
                        } catch (Throwable ignored) {
                        }
                    }
                }
                final Lrc parsed = fraw != null ? Lrc.parse(fraw, trans) : null;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != loadToken || current != s) return;
                        if (fbm != null) cover = fbm;
                        lrc = parsed;
                        lrcRaw = fraw == null ? "" : fraw;
                        lyricSource = fsrc;
                        lyricsReady = true;
                        updateSession();
                        notifyState();
                    }
                });
            }
        });
    }

    /** 繁简转换 / 歌词翻译开关变化后，重新载入当前歌词。 */
    void reloadLyrics() {
        if (current == null) return;
        int token = ++loadToken;
        loadLyricsAndCover(current, token);
    }

    /** 判断当前在线播放是否已卡住：正在播放但 MediaPlayer 进度长时间不走。 */
    private boolean isStuckNow() {
        if (!prepared || current == null || !current.online) return false;
        long now = SystemClock.elapsedRealtime();
        long real = rawPosition();
        if (real > lastProgressPos + 150) {
            lastProgressPos = real;
            lastProgressAt = now;
            return false;
        }
        long base = Math.max(playStartedAt, lastProgressAt);
        return base > 0 && now - base > 6500 && real <= lastProgressPos + 100;
    }

    /** 第二十六轮：重新匹配当前歌曲并从当前进度重新起播（在线重新匹配音源、本地重新加载）。 */
    private void rematchCurrent(String msg) {
        if (current == null) return;
        final Song s = current;
        Log.w(TAG, "rematch current title=" + s.titleText() + " reason=" + msg);
        if (s.online) {
            s.resolvedUri = null;
            s.resolvedAt = 0L;
            if (s.needsMatch()) {
                s.matchState = Song.MATCH_UNKNOWN;
                SourceApi.clearNegative(s);
            }
        }
        prepared = false;
        playing = false;
        pendingAutoPlay = true;
        loadCurrent(true);
        if (msg != null && !msg.isEmpty()) setMatchStatus(msg, false);
    }

    void play() {
        if (preparing) return;
        if (current == null) {
            if (!queue.isEmpty()) {
                index = Math.max(0, index);
                loadCurrent(true);
            }
            return;
        }
        if (player != null && prepared) {
            requestFocus();
            long base = rawPosition();
            if (base <= 0) base = clockPosMs;
            anchorClock(base);
            try {
                player.start();
            } catch (Throwable ignored) {
            }
            playing = true;
            long now = SystemClock.elapsedRealtime();
            playStartedAt = now;
            lastProgressAt = now;
            lastProgressPos = Math.max(0, base);
            focusPaused = false;
            startForegroundNow();
            updateSession();
            notifyState();
        } else {
            // 第二十六轮：匹配成功但播放器没准备好 / 卡住时，点击暂停/播放立即自动重新匹配
            prepareRetryCount = 0;
            String msg = current.online ? "重新匹配音源…" : "正在重新加载歌曲…";
            rematchCurrent(msg);
        }
    }

    private String songKey(Song s) {
        if (s == null) return "";
        if (s.uri != null && !s.uri.isEmpty()) return s.uri;
        return s.titleText() + "|" + s.artistText();
    }

    /** 保存当前播放进度供下次启动恢复。 */
    void saveProgress() {
        if (prefs == null || current == null || player == null || !prepared) return;
        if (!prefs.rememberProgress()) return;
        try {
            prefs.setLastPlay(songKey(current), position());
        } catch (Throwable ignored) {
        }
    }

    void pause() {
        if (player != null && prepared && playing) {
            // 播放中暂停时也停掉后台附近歌曲的匹配，避免继续占用音源
            MatchScheduler.cancel();
            long cur = rawPosition();
            if (cur <= 0) cur = position();
            anchorClock(cur);
            try {
                player.pause();
            } catch (Throwable ignored) {
            }
            playing = false;
            lastProgressAt = SystemClock.elapsedRealtime();
            saveProgress();
            updateSession();
            notifyState();
        }
    }

    void toggle() {
        // 第三十轮：正在匹配/准备阶段点击暂停/播放，直接中断匹配（不切歌、不自动重试）
        if (preparing) {
            abortPrepare("已中断匹配");
            return;
        }
        if (playing) {
            // 正在播放但已经卡住 / 不出声：点击暂停键直接重新匹配，而不是只停在一个坏状态里
            if (isStuckNow()) {
                prepareRetryCount = 0;
                rematchCurrent("检测到播放卡住，正在自动重新匹配…");
                return;
            }
            pause();
        } else {
            play();
        }
    }

    void seekTo(long ms) {
        if (player != null && prepared) {
            long target = Math.max(0, ms);
            try {
                player.seekTo((int) target);
            } catch (Throwable ignored) {
            }
            anchorClock(target);
            updateSession();
            notifyState();
        }
    }

    void next(boolean auto) {
        if (queue.isEmpty()) return;
        if (auto && mode == MODE_ONE) {
            seekTo(0);
            if (!playing) play();
            return;
        }
        if (auto && mode == MODE_SHUFFLE && queue.size() > 1) {
            int n;
            do {
                n = rnd.nextInt(queue.size());
            } while (n == index);
            index = n;
        } else {
            index = (index + 1) % queue.size();
        }
        loadCurrent(true);
    }

    void prev() {
        if (queue.isEmpty()) return;
        if (position() > 3000) {
            seekTo(0);
            return;
        }
        index = (index - 1 + queue.size()) % queue.size();
        loadCurrent(true);
    }

    void playAt(int i) {
        if (i < 0 || i >= queue.size()) return;
        index = i;
        loadCurrent(true);
    }

    // ==================== 会话 / 通知 ====================

    private boolean requestFocus() {
        if (audioManager == null) return false;
        try {
            if (focusRequest == null) {
                focusRequest = AudioCompat.buildFocusRequest(focusListener, main);
            }
            return AudioCompat.request(audioManager, focusRequest, focusListener);
        } catch (Throwable e) {
            return false;
        }
    }

    private void initSession() {
        if (Build.VERSION.SDK_INT < 21) return;
        try {
            sessionBridge = new SessionBridge(this, main, new SessionBridge.Host() {
                @Override
                public void hostPlay() {
                    play();
                }

                @Override
                public void hostPause() {
                    pause();
                }

                @Override
                public void hostNext() {
                    next(false);
                }

                @Override
                public void hostPrev() {
                    prev();
                }

                @Override
                public void hostSeek(long ms) {
                    seekTo(ms);
                }
            });
        } catch (Throwable e) {
            sessionBridge = null;
        }
    }

    private void updateSession() {
        if (sessionBridge != null) {
            sessionBridge.update(current, playing, position(), durationMs, cover, lrcRaw);
        }
        if (current != null && foreground) notifyNotification();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            android.app.NotificationChannel ch = new android.app.NotificationChannel(
                    CHANNEL_ID, "播放控制", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("极速音乐 正在播放");
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            ch.enableLights(false);
            ch.enableVibration(false);
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {
        }
    }

    private PendingIntent actionIntent(String action, int requestCode) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getService(this, requestCode, i, flags);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent content = PendingIntent.getActivity(this, 10, open, flags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        String title = current != null ? current.titleText() : "极速音乐";
        String text = current != null ? current.artistText() : "未在播放";
        b.setSmallIcon(R.drawable.ic_stat_music)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(content)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .addAction(android.R.drawable.ic_media_previous, "上一首", actionIntent(ACTION_PREV, 1))
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "暂停" : "播放", actionIntent(ACTION_TOGGLE, 2))
                .addAction(android.R.drawable.ic_media_next, "下一首", actionIntent(ACTION_NEXT, 3));
        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
            if (sessionBridge != null) {
                try {
                    b.setStyle(new Notification.MediaStyle()
                            .setMediaSession((android.media.session.MediaSession.Token) sessionBridge.token())
                            .setShowActionsInCompactView(0, 1, 2));
                } catch (Throwable ignored) {
                }
            }
        } else {
            try {
                b.setStyle(new Notification.BigTextStyle().bigText(title + " - " + text));
            } catch (Throwable ignored) {
            }
        }
        if (cover != null) b.setLargeIcon(cover);
        if (durationMs > 0) b.setProgress((int) Math.min(Integer.MAX_VALUE, durationMs), (int) position(), false);
        return b.build();
    }

    private void startForegroundNow() {
        try {
            Notification n = buildNotification();
            if (!foreground) {
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } else {
                    startForeground(NOTIF_ID, n);
                }
                foreground = true;
            } else {
                notifyNotification();
            }
        } catch (Throwable e) {
            Log.w(TAG, "startForeground fail", e);
        }
    }

    private void notifyNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Throwable ignored) {
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.reset();
            } catch (Throwable ignored) {
            }
            try {
                player.release();
            } catch (Throwable ignored) {
            }
            player = null;
        }
    }
}