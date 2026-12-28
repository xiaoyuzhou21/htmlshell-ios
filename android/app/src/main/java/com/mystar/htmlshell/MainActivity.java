/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.BroadcastReceiver;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.Keyframe;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.PixelCopy;
import android.view.ViewConfiguration;
import android.view.MotionEvent;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.graphics.RenderEffect;
import android.view.View;
import android.view.ViewGroup;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 星坞 StarDock for Android — HTML runner shell (EXPERIMENTAL — only lightly verified on an
 * emulator, may contain potential issues; community testing on real
 * devices is welcome).
 * Empty shell: import HTML/ZIP inside the app, multi-open profiles with
 * separate storage, liquid-glass floating dock. 1.2/1.2.1 glass: on API 31+
 * the dock gets a real RenderEffect backdrop blur + saturation boost
 * (snapshot of what is behind it, refreshed on every expand — the
 * framework has no live backdrop-blur API for arbitrary views); below
 * API 31 it degrades to translucent navy glass. All glass surfaces
 * share Glass.java: gradient rim light, specular sheen, inner
 * shadow/highlight and continuous (squircle) corners.
 */
public class MainActivity extends Activity implements ShellBridge.Host {
    /** Intent extra: this cold start is a user-initiated profile switch
     *  (via RestartActivity), so go straight to that profile's site
     *  instead of the cold-start home page. */
    public static final String EXTRA_PROFILE_SWITCH =
            "com.mystar.htmlshell.extra.PROFILE_SWITCH";
    private static final int REQ_IMPORT = 1001;
    private static final int REQ_FILE_CHOOSER = 1002;
    private static final int REQ_PERMISSIONS = 1003;
    private static final int REQ_GEO_PERMISSIONS = 1004;
    private static final int REQ_CAPTURE = 1005;
    private static final int REQ_WRITE_DOWNLOADS = 1006;
    private static final int REQ_IMPORT_TREE = 1007;
    private static final int REQ_QR_SCAN = 1008;
    /** .key licence file picker for encrypted official packages. */
    private static final int REQ_PKG_KEY = 1009;
    // 1.6.1 app-shortcut actions (res/xml/shortcuts.xml).
    private static final String ACTION_SHORTCUT_IMPORT =
            "com.mystar.htmlshell.action.IMPORT_FILE";
    private static final String ACTION_SHORTCUT_PASTE =
            "com.mystar.htmlshell.action.PASTE_IMPORT";
    private static final String ACTION_SHORTCUT_SCAN =
            "com.mystar.htmlshell.action.SCAN_CONNECT";
    /** Last LAN connection method the user picked (1.6.1). */
    private static final String KEY_LAN_METHOD = "lan_connect_method";

    private Profiles profiles;
    private Profiles.Profile current;
    private LocalSite site;
    private WebView web;
    private FrameLayout root;
    private View guide;
    private TextView guideProfile;
    private ProgressBar progress;
    private android.widget.ImageButton dockHandle;
    private FrameLayout dockPanel;
    private LinearLayout dockContent;
    private View dockBackdrop;
    private View dockGlassOverlay;
    private ImageView guideStar;
    private LinearLayout guideCol;
    private int insetTop = 0, insetBottom = 0, insetLeft = 0, insetRight = 0;
    // ---- 1.4 screen-fit （屏幕适配） state ----
    // Raw platform insets (px) from the last WindowInsets dispatch,
    // split by type so each display mode can decide what to pad,
    // what to hide and what to report to the page as CSS variables.
    private ScreenFit.Insets rawStatus = ScreenFit.Insets.ZERO;
    private ScreenFit.Insets rawNav = ScreenFit.Insets.ZERO;
    private ScreenFit.Insets rawCutout = ScreenFit.Insets.ZERO;
    private ScreenFit.Insets rawGesture = ScreenFit.Insets.ZERO;
    private int rawImeBottom = 0;
    private int cornerRadiusPx = 0;
    private ScreenFit.Settings screenFit = new ScreenFit.Settings();
    private ScreenFit.Result screenResult = null;
    private boolean screenLandscape = false;
    private boolean hingeSensorPresent = false;
    private int[] hingeBand = null;
    private View statusScrim;
    private Button exitImmersiveBtn;
    private AlertDialog screenDialog;
    private Runnable screenDialogRefresh;
    private boolean screenRefreshLight = false;
    private boolean lastImeVisible = false;
    private LinearLayout undoBar;
    private Runnable undoDismiss;
    private String lastCssPushKey = "";
    private Integer lastThemeColor = null;
    private int lastRootW = 0, lastRootH = 0;
    private Button guideImportBtn;
    private TextView guideStatus;
    private boolean darkMode = true;
    private boolean starBreathing = false;
    private View edgeStrip;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private ValueCallback<Uri[]> fileCallback;
    /** Session the open file chooser belongs to; a result that
     *  arrives after navigation/profile change is dropped. */
    private BridgeGuard.Session fileCallbackSession;
    private PermissionRequest pendingPermission;
    private BridgeGuard.Session pendingPermissionSession;
    private String pendingPermissionOrigin;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable fadeRunnable;
    private boolean dockExpanded = false;
    private boolean loading = false;
    private Button reloadBtn, backBtn, fwdBtn, homeBtn;
    private Button guideOpenBtn, guideMinBtn;
    /** True while the guide/home page is shown over an imported site. */
    private boolean homeShown = false;
    /** True after the user directly exited the page (1.2.2): the page is
     *  closed (about:blank), its last-URL record is cleared, and flushes
     *  must not re-record the old URL while the blank page settles.
     *  Cleared when a site is opened/imported again. Data (cookies /
     *  localStorage / profile config) is never touched by exiting. */
    private boolean pageClosed = false;
    /** Guards against stacking two exit-choice dialogs (dock + back). */
    private boolean exitDialogShown = false;
    private SharedPreferences prefs;
    /** True once a profile switch restart is in flight (double-tap guard). */
    private boolean switching = false;
    // ---- 1.3 performance / suspended previews / bridge state ----
    private int perfTier = 1;
    private boolean powerSave = false;
    // Perf modes (performance / balanced / eco): userMode is the
    // persisted choice; effectiveLevel is userMode capped by
    // thermal status, system power-save and device tier (see
    // PerfPolicy). Every budget keys off effectiveLevel.
    private static final String KEY_PERF_MODE = "perf_mode";
    private int perfUserMode = PerfPolicy.MODE_BALANCED;
    private int perfEffective = PerfPolicy.MODE_BALANCED;
    private int thermalStatus = PerfPolicy.THERMAL_UNKNOWN;
    private PowerManager.OnThermalStatusChangedListener thermalListener;
    private BroadcastReceiver powerSaveReceiver;
    private Runnable perfUpgradeRunnable;
    private long lastGlassCaptureAt = 0;
    private boolean timersPausedByPerf = false;
    private long lastPerfToastAt = 0;
    private boolean destroyed = false;
    private SuspendedStore suspendedStore;
    private LinearLayout guideSuspendedSection;
    // Developer convenience: clipboard hint + recent imports +
    // dev-log/handoff copy on Home (DevConvenience pure logic).
    private LinearLayout guideDevSection;
    private String devSectionSignature = "";
    private static final String KEY_RECENT_IMPORTS = "recent_imports";
    private static final String KEY_CLIP_IGNORED = "clip_hint_ignored";
    private String suspendedSignature = "";
    // 1.3.1 suspended-section expand/collapse: persisted, default
    // expanded, restored on cold start. The header row stays visible
    // (title + count) while collapsed; the card body is GONE so it
    // takes no space. Views are rebuilt by refreshSuspendedSection(),
    // so these references always point at the current generation.
    private static final String KEY_SUSPENDED_EXPANDED =
            "suspended_section_expanded";
    private boolean suspendedExpanded = true;
    private int suspendedCount = 0;
    private LinearLayout suspendedHeaderRow;
    private LinearLayout suspendedBody;
    private TextView suspendedToggleLabel;
    private TextView suspendedArrow;
    private ValueAnimator suspendedAnim;
    /** 1.8.2: bounded LRU (was unbounded). Access-ordered so the
     *  visible cards' thumbnails survive churn; evicted bitmaps are
     *  not recycled (one may still be on screen). */
    private final int[] thumbCacheCap =
            {PerfPolicy.thumbCacheMaxEntries(1)};
    private final long[] thumbCacheByteCap =
            {PerfPolicy.bitmapCacheByteBudget(1, 1, 0)};
    private final Map<String, Bitmap> thumbCache =
            lruBitmapCache(thumbCacheCap);
    private final ExecutorService bgExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "stardock-bg");
                t.setDaemon(true);
                return t;
            });
    private ShellBridge bridge;
    // 1.5 experimental LAN multiplayer panel/engine state.
    private LanManager lan;
    private LanManager.State lanPrevState = LanManager.State.IDLE;
    private volatile String lanBridgeSendError = "";
    private AlertDialog lanDialog;
    private TextView lanStatusText, lanCodeLabel, lanCodeText;
    private TextView lanAddressText, lanPeersTitle;
    private TextView lanSecurityText;
    private CheckBox lanEncOnlyCheck;
    private CheckBox lanApproveCheck;
    private LinearLayout lanPeersBox, lanDiscoveredBox;
    private LinearLayout lanInputsBox, lanActionBox;
    private Button lanDiscoverBtn, lanDisconnectBtn;
    private EditText lanNameInput, lanManualAddrInput;
    private EditText lanManualCodeInput;
    // 1.6.1 multiple connection methods in one panel: selector
    // rows + one detail section per method, last choice
    // remembered, failure recommends the next method.
    private LinearLayout lanMethodBox;
    private LinearLayout[] lanMethodSections;
    private TextView lanSuggestText, lanPairingLabel;
    private TextView lanPairingLinkText;
    private Button lanSuggestBtn, lanCopyLinkBtn;
    private EditText lanScanPasteInput;
    private String lanMethod = QuickConnect.METHOD_NSD;
    private String lanMethodAtOpen = QuickConnect.METHOD_NSD;
    private String lanAttemptMethod = null;
    private String lanSuggestedMethod = null;
    // 1.6 DevPush receiver （接收电脑推送，试验性） state.
    private static final String KEY_DEVPUSH_ENABLED = "devpush_enabled";
    private static final String KEY_DEVPUSH_AUTOSYNC = "devpush_autosync";
    private static final String KEY_DEVPUSH_GRANTS =
            "devpush_autosync_grants";
    private static final String KEY_DEVPUSH_PROJECTS = "devpush_projects";
    private DevPushManager devPush;
    /** Serialises grant read-modify-write (issue on the DevPush
     *  connection thread vs clear/count on the UI thread). */
    private final Object devPushGrantLock = new Object();
    private boolean devPushListenFailed = false;
    private AlertDialog devPushDialog;
    private LinearLayout devPushPanelBox;
    private AlertDialog devPushConfirmDialog;
    /** Serialises every site import (manual, push, QR) so two
     *  imports can never share a profile's www_staging directory. */
    private final Object importLock = new Object();
    private long lastShareAt = 0;
    private long lastPrintAt = 0;
    // Content capability API (window.StarDock) abuse guards:
    // haptics/vibrate share a sliding window, openExternal is
    // throttled like share, keepAwake auto-resets (pause/destroy
    // and a 30-minute ceiling) so a page cannot pin the screen.
    private long capVibrateWindowStart = 0;
    private int capVibrateCount = 0;
    private long lastOpenExternalAt = 0;
    private long lastKeepAwakeToggleAt = 0;
    private volatile boolean keepAwakeOn = false;
    private String cachedAppVersion = null;
    // 1.5.1 GitHub links + update self-check state. The ignored
    // version is the Android version the user chose "关闭该版本
    // 提醒" for; the silent startup check respects it, a manual
    // check always reports what it found (see UpdateCheck).
    private static final String KEY_IGNORED_UPDATE_VERSION =
            "ignored_update_version";
    // 国内便利：优选镜像线路 + 更新检查离线缓存（首启竞速测速）
    private static final String KEY_NET_PREF_HOST = "net_pref_host";
    private static final String KEY_NET_PREF_MS = "net_pref_ms";
    private static final String KEY_NET_PREF_AT = "net_pref_at";
    private static final String KEY_UPDATE_CACHE_LATEST =
            "update_cache_latest";
    private static final String KEY_UPDATE_CACHE_TAG =
            "update_cache_tag";
    private static final String KEY_UPDATE_CACHE_URL =
            "update_cache_url";
    private static final String KEY_UPDATE_CACHE_AT =
            "update_cache_at";
    private boolean updateCheckInFlight = false;
    /** A manual check tapped while the silent one is still in
     *  flight upgrades that result to manual feedback. */
    private boolean updateCheckManualPending = false;
    private boolean updateDialogShowing = false;
    private GeolocationPermissions.Callback pendingGeoCallback;
    private BridgeGuard.Session pendingGeoSession;
    // 1.6 .stardock permission gates: last denial toast time, so a
    // page hammering a denied API cannot spam toasts.
    private long lastPkgDenyToastAt = 0;
    private long lastResourceErrorToastAt = 0;
    private volatile long lastNetworkDenyLogAt = 0;
    private String pendingGeoOrigin;
    /** Manual/QR import in flight (UI-thread owned). DevPush
     *  imports run on receiver threads and are counted separately
     *  below; isImporting() is the union every guard must check
     *  (round-2 audit R3: DevPush/QR imports used to leave this
     *  flag false, so profile switch/create/delete could race
     *  the swap). */
    private boolean importing = false;
    /** Target of the in-flight manual import when it is NOT the
     *  current profile: a shared/opened file defaults to a brand
     *  new profile (created in confirmIncomingImport) so it can
     *  never silently overwrite the current site. Null = current
     *  profile (in-app import, or the user explicitly chose
     *  "replace current"). UI-thread owned, cleared at every
     *  terminal import outcome; a failed/cancelled import into a
     *  new profile rolls that profile back (see
     *  rollbackImportTarget). */
    private Profiles.Profile importTargetProfile;
    private boolean importTargetIsNew;
    private final AtomicInteger devPushImportsInFlight =
            new AtomicInteger();
    private TextView importProgressLabel;
    // 1.8.2 encrypted official packages: device-bound licence
    // keys + the staged import waiting on a .key file pick.
    private KeyVault keyVault;
    private String pendingKeySource;
    private StagedImport pendingKeyStaged;
    private Importer.Peek pendingKeyPeek;
    private long lastImportProgressAt = 0;
    private ObjectAnimator dockAnimator;
    private ValueAnimator sweepAnimator;
    private Bitmap backdropBitmap;
    /** Reused luminance sample buffer (was a fresh int[w*h] per
     *  glass capture) and the cached backdrop RenderEffect chain
     *  keyed by radius+mode (was rebuilt on every throttled
     *  re-apply, allocating ColorMatrices per frame tick). */
    private int[] luminancePixels;
    private android.graphics.RenderEffect backdropEffect;
    private int backdropEffectRadius = -1;
    private boolean backdropEffectDark;
    /** Access-log write coalescer: log-only saves batch inside a
     *  perf-mode window instead of two fsync'd writes per entry. */
    private final IoCoalescer logSaveCoalescer = new IoCoalescer();
    private final Runnable logSaveFlush = () -> {
        if (logSaveCoalescer.consumeDue(
                System.currentTimeMillis())) {
            profiles.save();
        }
    };
    private View switchingOverlay;
    private Uri captureUri;
    private File captureFile;
    private Runnable pendingDownloadAfterPermission;
    private long lastFlushAt = 0;
    private String lastFlushedUrl;
    private String lastRecordedUrl;
    // ---- crash-audit hardening state ----
    /** Top-page URL mirrored on the main thread; bridge threads
     *  read this instead of calling web.getUrl() off-thread. It
     *  is only ever a hint for UI/backup checks — bridge identity
     *  is the session below, never this URL alone. */
    private volatile String currentTopUrl;
    /** Live main-frame bridge session (local origin only), or
     *  null on a remote/blank top page. Minted per navigation,
     *  bound to (profile, origin, generation); the capability
     *  token inside it is handed only to the injected script's
     *  closure. Bridge threads read this snapshot atomically. */
    private volatile BridgeGuard.Session bridgeSession;
    private final java.util.concurrent.atomic.AtomicLong
            bridgeGeneration =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.security.SecureRandom bridgeRandom =
            new java.security.SecureRandom();
    /** One-shot authorize() approvals awaiting the action they
     *  approved: perm -> {generation, expiryMillis}. Consumed by
     *  the native tier gate; direct bridge calls without a prior
     *  authorize prompt natively instead of slipping through. */
    private final Map<String, long[]> sdAuthorizeGrants =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** Tier confirmation dialog currently on screen (UI thread);
     *  further prompt-needing calls are refused, not stacked. */
    private boolean tierPromptShowing = false;
    private int renderCrashCount = 0;
    private long lastRenderCrashAt = 0;
    private boolean activityResumed = false;
    private Intent pendingIncomingIntent;
    /** Live dialogs, for onDestroy cleanup. Every dialog
     *  unregisters itself on dismiss (see builder() and
     *  setDialogDismissListener), so the set only ever holds
     *  dialogs that are actually open — it used to only grow
     *  (round-2 audit R1). */
    private final java.util.Set<AlertDialog> openDialogs =
            new HashSet<>();
    /** Written by the profile-icon loader thread, read/cleared
     *  on the UI thread: synchronized LRU (round-2 audit R2: a
     *  plain HashMap can corrupt under concurrent put/get;
     *  1.8.2: bounded instead of growing forever). Keys are
     *  profile ids (never null) and values are only put when
     *  non-null. */
    private final int[] profileIconCacheCap =
            {PerfPolicy.profileIconCacheMaxEntries(1)};
    private final long[] profileIconCacheByteCap =
            {PerfPolicy.bitmapCacheByteBudget(1, 1, 1)};
    private final Map<String, Bitmap> profileIconCache =
            lruBitmapCache(profileIconCacheCap);

    /** Synchronized access-order LRU map capped at maxEntries.
     *  Synchronized (not concurrent) because LinkedHashMap access
     *  order mutates on get; contention is negligible (icon loads
     *  on one loader thread, reads on UI). */
    /** Cap is a holder so a perf-mode change can shrink/grow the
     *  live cache (trimLruToCap enforces a shrink immediately;
     *  growth just raises the ceiling for future puts). */
    private static Map<String, Bitmap> lruBitmapCache(
            final int[] capHolder) {
        return Collections.synchronizedMap(
                new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(
                            Map.Entry<String, Bitmap> eldest) {
                        return size() > capHolder[0];
                    }
                });
    }

    private static void trimLruToCap(Map<String, Bitmap> cache,
                                     int cap) {
        trimLruToCap(cache, cap, Long.MAX_VALUE);
    }

    /** Entry cap AND byte budget: evict eldest (access-order)
     *  until both hold. A single bitmap larger than the whole
     *  budget is kept (it is presumably on screen); evicted
     *  bitmaps are never recycled here (audit 3.9). */
    private static void trimLruToCap(Map<String, Bitmap> cache,
                                     int cap, long byteCap) {
        synchronized (cache) {
            long bytes = 0;
            for (Bitmap b : cache.values()) {
                if (b != null && !b.isRecycled()) {
                    bytes += b.getByteCount();
                }
            }
            java.util.Iterator<Map.Entry<String, Bitmap>> it =
                    cache.entrySet().iterator();
            while ((cache.size() > cap || bytes > byteCap)
                    && cache.size() > 1 && it.hasNext()) {
                Map.Entry<String, Bitmap> eldest = it.next();
                Bitmap b = eldest.getValue();
                if (b != null && !b.isRecycled()) {
                    bytes -= b.getByteCount();
                }
                it.remove();
            }
        }
    }
    private volatile java.net.HttpURLConnection activeImportConn;
    private long lastClipboardReadAt = 0;
    private boolean clipboardReadPending = false;
    private long lastClipboardWriteAt = 0;
    private long lastThemeColorAt = 0;
    private long lastBridgeLogAt = 0;
    private long lastDownloadLocalAt = 0;
    private Boolean animationsCached;
    private long animationsCachedAt = 0;

    // ------------------------------------------------------ safe accessors

    /** SharedPreferences reads that survive type corruption
     *  (backup restore / downgrade): a wrong-typed value returns
     *  the default instead of crashing startup in a loop. */
    private boolean prefBool(String key, boolean def) {
        try {
            return prefs.getBoolean(key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private int prefInt(String key, int def) {
        try {
            return prefs.getInt(key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private float prefFloat(String key, float def) {
        try {
            return prefs.getFloat(key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private String prefString(String key, String def) {
        try {
            return prefs.getString(key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private Set<String> prefStringSet(String key) {
        try {
            Set<String> v = prefs.getStringSet(key, null);
            return v == null ? new HashSet<>() : new HashSet<>(v);
        } catch (Throwable e) {
            return new HashSet<>();
        }
    }

    /** bgExecutor.execute that cannot throw RejectedExecution
     *  after onDestroy shutdown (audit 4.7). */
    private boolean bgExecute(Runnable task) {
        if (destroyed) return false;
        try {
            bgExecutor.execute(task);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static String truncateForDialog(String text) {
        if (text == null) return "";
        return text.length() > 4000
                ? text.substring(0, 4000) + "…" : text;
    }

    /** Any import in flight — manual/QR (importing) or DevPush
     *  receiver threads (counted, since several pushes can queue
     *  on importLock). Profile switch/create/delete and starting
     *  another import must all check this, not importing alone. */
    private boolean isImporting() {
        return importing || devPushImportsInFlight.get() > 0;
    }

    /** Profile the in-flight manual import lands in. */
    private Profiles.Profile importTarget() {
        Profiles.Profile target = importTargetProfile;
        if (target != null && profiles.byId(target.id) == target) {
            return target;
        }
        return current;
    }

    /** Forget the import target without touching any profile. */
    private void clearImportTarget() {
        importTargetProfile = null;
        importTargetIsNew = false;
    }

    /**
     * Terminal failure/cancel of an import that was aimed at a
     * just-created profile: remove that empty profile again so a
     * rejected package or a failed download never leaves an
     * orphan behind (and never touches the current profile).
     * No-op for imports into the current profile. UI thread.
     */
    private void rollbackImportTarget() {
        Profiles.Profile target = importTargetProfile;
        boolean wasNew = importTargetIsNew;
        clearImportTarget();
        if (!wasNew || target == null
                || target.id.equals(current.id)
                || profiles.byId(target.id) != target) {
            return;
        }
        if (profiles.removeMetadataOnly(target)) {
            final File doomed = profiles.profileDir(target.id);
            Thread deleter = new Thread(() ->
                    Profiles.deleteRecursive(doomed),
                    "stardock-import-rollback");
            deleter.setDaemon(true);
            deleter.start();
            log("import target profile rolled back " + target.id);
        }
        if (!destroyed) refreshGuide();
    }

    /** Set a dialog's dismiss listener without breaking the
     *  openDialogs registry: unregister first, then run the
     *  caller's listener (even if it throws, the dialog is out
     *  of the registry). Call sites must use this instead of
     *  dialog.setOnDismissListener, which would overwrite the
     *  unregistering listener builder() installed. */
    private void setDialogDismissListener(
            AlertDialog dialog,
            DialogInterface.OnDismissListener listener) {
        dialog.setOnDismissListener(d -> {
            openDialogs.remove(dialog);
            if (listener != null) listener.onDismiss(d);
        });
    }

    /** Show a dialog only while the activity can host a window;
     *  returns false when suppressed (destroyed/finishing). */
    private boolean showDialogSafely(AlertDialog dialog) {
        if (dialog == null || destroyed || isFinishing()) {
            // Never shown => dismiss listener will never fire;
            // unregister now so suppressed dialogs cannot pile
            // up in the registry either.
            if (dialog != null) openDialogs.remove(dialog);
            return false;
        }
        try {
            dialog.show();
            return true;
        } catch (Throwable e) {
            openDialogs.remove(dialog);
            log("dialog show suppressed "
                    + e.getClass().getSimpleName());
            return false;
        }
    }

    // ------------------------------------------------------------------ life

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.setLastOp("main-oncreate");
        darkMode = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        prefs = getSharedPreferences(ShellApp.PREFS, MODE_PRIVATE);
        // API v2 backgroundSync: fold legacy register-and-dispatch
        // tags into system-scheduled jobs and re-arm all jobs
        // (persisted periodic jobs survive reboot; this covers
        // force-stop / OEM cleanup).
        try {
            SyncScheduler.migrateLegacyTags(this);
            SyncScheduler.rescheduleAll(this);
        } catch (Throwable ignored) {
        }
        suspendedExpanded = prefBool(KEY_SUSPENDED_EXPANDED, true);
        initLan();
        initDevPush();
        profiles = new Profiles(this);
        String curId = prefString(ShellApp.KEY_CURRENT_PROFILE, Profiles.DEFAULT_ID);
        current = profiles.byId(curId);
        if (current == null) {
            if (profiles.list.isEmpty()) {
                profiles.list.add(new Profiles.Profile(Profiles.DEFAULT_ID,
                        null, null, System.currentTimeMillis()));
                profiles.save();
            }
            current = profiles.list.get(0);
            prefs.edit().putString(ShellApp.KEY_CURRENT_PROFILE, current.id).commit();
        }
        loadScreenFit();
        try {
            android.hardware.SensorManager sm =
                    (android.hardware.SensorManager) getSystemService(
                            SENSOR_SERVICE);
            // TYPE_HINGE_ANGLE (API 30+): presence proves a folding
            // device; bounds are not in the public framework SDK.
            hingeSensorPresent = sm != null
                    && Build.VERSION.SDK_INT >= 30
                    && sm.getDefaultSensor(36) != null;
        } catch (Throwable ignored) {
            hingeSensorPresent = false;
        }
        site = new LocalSite(profiles.wwwDir(current.id), current.entry);
        initPerfTier();
        suspendedStore = new SuspendedStore(this);
        List<String> liveIds = new ArrayList<>();
        for (Profiles.Profile pr : profiles.list) liveIds.add(pr.id);
        suspendedStore.pruneProfiles(liveIds);
        migrateSuspendedMarker();

        root = new FrameLayout(this);
        // Design-system gradient: deep navy (dark) / mist blue-white
        // (light), via drawable + drawable-night.
        root.setBackgroundResource(R.drawable.bg_gradient);
        // 1.3 cold start: the WebView is created lazily. Cold start
        // lands on the native home page and loads nothing, so paying
        // WebView provider init before the first frame was pure cost.
        // ensureWebView() creates it on first site open / import /
        // profile-switch-direct, with an idle pre-warm below once the
        // home page is on screen (site present, non-constrained tier).

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(mint()));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        pp.gravity = Gravity.TOP;
        root.addView(progress, pp);
        progress.setVisibility(View.GONE);

        guide = buildGuide();
        root.addView(guide, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top gradient scrim for fullscreen+status-bar mode: keeps
        // status icons readable over light pages (contrast guard),
        // never intercepts touches.
        statusScrim = new View(this);
        statusScrim.setBackground(new android.graphics.drawable
                .GradientDrawable(
                android.graphics.drawable.GradientDrawable
                        .Orientation.TOP_BOTTOM,
                new int[]{Color.argb(140, 5, 8, 24),
                        Color.TRANSPARENT}));
        statusScrim.setClickable(false);
        statusScrim.setFocusable(false);
        statusScrim.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        statusScrim.setVisibility(View.GONE);
        FrameLayout.LayoutParams scrimLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
        scrimLp.gravity = Gravity.TOP;
        root.addView(statusScrim, scrimLp);

        buildDock();
        // 1.4: always edge-to-edge (API 30+ decorFits=false, API
        // 28-29 layout flags in applyDisplayMode); guide/dock/WebView
        // padding is driven by real WindowInsets per display mode.
        applyDisplayMode();
        setContentView(root);
        installWindowInsets();
        installRootLayoutWatch();
        registerPredictiveBack();
        // 1.2.2 cold start: after the process was killed (swiped away /
        // system reclaim) or launched from the launcher, land on the
        // guide/home page -- do NOT jump straight back into the HTML.
        // The last page stays recorded; the home button offers
        // "continue last page" / "resume suspended page" and only a tap
        // restores it. Nothing is loaded into the WebView yet and no
        // data is cleared. Two deliberate exceptions go straight to the
        // site: (a) a user-initiated profile switch/create/delete restart
        // (EXTRA_PROFILE_SWITCH via RestartActivity) -- landing on home
        // there would just confuse; (b) import success / incoming share
        // import, handled in runImport()/handleIncoming() below.
        // A hot start (process alive, task brought forward) never reaches
        // onCreate, and onNewIntent() does not reset homeShown/page, so
        // the current page is kept exactly as left.
        boolean profileSwitch = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_PROFILE_SWITCH, false);
        // Activity recreation (config change we do not absorb /
        // process death with saved state): restore the visible
        // state instead of always landing cold on home.
        boolean restoredState = false;
        if (savedInstanceState != null) {
            homeShown = savedInstanceState.getBoolean(
                    "homeShown", homeShown);
            pageClosed = savedInstanceState.getBoolean(
                    "pageClosed", pageClosed);
            String capUri = savedInstanceState.getString("captureUri");
            String capFile = savedInstanceState.getString("captureFile");
            if (capUri != null) captureUri = Uri.parse(capUri);
            if (capFile != null) captureFile = new File(capFile);
            restoredState = true;
        }
        // Finish interrupted profile deletions off-thread.
        // 子集注册表时 orphanProfileDirs 为空（守卫在 Profiles），
        // 这里只记录告警，绝不删被净化丢弃配置的站点本体。
        if (profiles.registrySubset) {
            log("registry subset: dropped=" + profiles.registryDropped
                    + ", orphan cleanup skipped this launch");
        }
        bgExecute(() -> {
            for (File orphan : profiles.orphanProfileDirs()) {
                boolean gone = Profiles.deleteRecursive(orphan);
                // 孤儿配置的 WebView 数据目录一并真删（非当前）。
                if (!orphan.getName().equals(
                        Profiles.sanitize(current.id))) {
                    gone = Profiles.deleteRecursive(
                            ShellApp.webViewDataDir(this,
                                    orphan.getName())) && gone;
                }
                if (!gone) {
                    log("orphan cleanup incomplete: "
                            + orphan.getName());
                }
            }
        });
        if (restoredState && current.entry != null && !homeShown
                && !pageClosed) {
            ensureWebView();
            if (web != null) {
                String last = prefString(lastUrlKey(), null);
                web.loadUrl(isRestorable(last) ? last
                        : site.entryUrl());
            }
            log("launch restored-state -> site");
        } else if (current.entry != null && profileSwitch) {
            ensureWebView();
            homeShown = false;
            pageClosed = false;
            // Switching into a profile resumes it: a stale suspended
            // marker for it no longer applies once its page is shown.
            prefs.edit().remove(suspendedKey()).commit();
            suspendedStore.removeForProfile(current.id);
            if (web != null) {
                String last = prefString(lastUrlKey(), null);
                web.loadUrl(isRestorable(last) ? last : site.entryUrl());
            }
            log("launch profile-switch -> site");
        } else if (current.entry != null) {
            homeShown = true;
            log("launch cold -> home (last page kept for continue)");
        }
        refreshGuide();
        // 1.8.2 startup: kernel check (PackageManager IPC) and
        // WebView pre-warm both wait for a genuinely idle main
        // queue instead of competing with first-frame draw /
        // home scrolling at a fixed 1.6s mark. Pre-warm still
        // skipped on constrained devices / no site to open.
        final boolean prewarm = web == null
                && current.entry != null && !profileSwitch
                && PerfPolicy.shouldPrewarm(perfTier, perfEffective,
                        thermalStatus, powerSave);
        Looper.myQueue().addIdleHandler(() -> {
            if (destroyed) return false;
            checkWebViewKernel();
            if (prewarm && web == null && isHomeVisible()) {
                ensureWebView();
                log("webview idle pre-warm");
            }
            return false;
        });
        log("launch profile=" + current.id + " entry=" + current.entry);
        if (CrashLog.consumeCrashMarker(getFilesDir())) {
            Toast.makeText(this, R.string.crash_detected,
                    Toast.LENGTH_LONG).show();
            log("previous crash reported to user");
        }
        // Defer incoming share/deep-link handling to first
        // onResume: showing dialogs from onCreate can BadToken
        // on some OEM ROMs (audit 4.8).
        pendingIncomingIntent = getIntent();
        // 1.5.1 update self-check: one silent check shortly after
        // a cold start (never on the profile-switch restart, which
        // is the same session continuing). Offline / unknown /
        // already-latest all stay silent; only a genuinely newer
        // Android version prompts, and only if the user has not
        // ignored that version. Manual check lives in About.
        long updateDelay = PerfPolicy.updateCheckDelayMs(perfEffective);
        if (!profileSwitch && updateDelay >= 0) {
            handler.postDelayed(() -> {
                if (!destroyed) checkForUpdate(false);
            }, updateDelay);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (activityResumed) {
            handleIncoming(intent);
        } else {
            pendingIncomingIntent = intent;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("homeShown", homeShown);
        outState.putBoolean("pageClosed", pageClosed);
        if (captureUri != null) {
            outState.putString("captureUri", captureUri.toString());
        }
        if (captureFile != null) {
            outState.putString("captureFile",
                    captureFile.getAbsolutePath());
        }
        if (currentTopUrl != null) {
            outState.putString("currentTopUrl", currentTopUrl);
        }
    }

    /**
     * Predictive back (Android 13+, targetSdk 34): the manifest opts in
     * with android:enableOnBackInvokedCallback="true", so on API 33+ the
     * system back gesture/button is delivered to this callback instead of
     * onBackPressed(). On API 28-32 onBackPressed() below is used. Both
     * funnel into handleBack() so semantics are identical everywhere.
     */
    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new OnBackInvokedCallback() {
                        @Override
                        public void onBackInvoked() {
                            handleBack();
                        }
                    });
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    /**
     * One back semantics for the system back key/gesture AND the dock
     * "Back" button (1.1 fix — previously, with no web history, back
     * finished the activity and the dock back button was disabled, so
     * there was no convenient way out):
     *   fullscreen video -> exit fullscreen
     *   dock expanded    -> collapse dock
     *   web history      -> go back one page
     *   no history       -> exit-choice dialog (1.2.2): suspend the page
     *                       (state kept, one-tap resume from home) or exit
     *                       it directly (page closed, data kept, next
     *                       open starts at the site entry); cancel stays.
     *   already home     -> minimize to launcher (moveTaskToBack);
     *                       the process and all site data stay intact.
     * Back NEVER clears cache/storage and never finishes the activity,
     * so no profile data can be lost by pressing back.
     */
    private void handleBack() {
        if (customView != null) {
            hideCustomView();
        } else if (dockExpanded) {
            setDockExpanded(false);
        } else if (!isHomeVisible() && web != null && web.canGoBack()) {
            web.goBack();
        } else if (!isHomeVisible()) {
            showExitChoice();
        } else {
            minimizeApp();
        }
    }

    private boolean isHomeVisible() {
        return current.entry == null || homeShown;
    }

    private String suspendedKey() {
        return "suspended_" + Profiles.sanitize(current.id);
    }

    private boolean isSuspended() {
        return prefBool(suspendedKey(), false);
    }

    /**
     * 1.2.2 exit choice, shown by the dock home button and by system
     * back with no web history. Liquid-glass sheet (same showSheet as
     * import/profiles/settings, so it inherits the glass dialog rim);
     * Cancel / outside tap / system back all stay on the page -- no
     * dead keys, every path does something visible.
     */
    private void showExitChoice() {
        if (isHomeVisible() || exitDialogShown) return;
        exitDialogShown = true;
        showSheet(() -> exitDialogShown = false,
                getString(R.string.exit_title),
                getString(R.string.exit_subtitle),
                new SheetItem("●", getString(R.string.exit_suspend)
                                + " · " + getString(R.string.recommended),
                        getString(R.string.exit_suspend_desc), false,
                        this::suspendPage),
                new SheetItem("✕", getString(R.string.exit_direct),
                        getString(R.string.exit_direct_desc), false,
                        this::exitPageDirectly));
        // Cancel / outside tap / system back dismiss via showSheet's
        // onDismiss hook (see showSheet overload), clearing the guard
        // and staying on the page.
    }

    /**
     * Suspend: flush + record the current URL, persist the suspended
     * marker for this profile, and show home OVER the still-loaded page.
     * The WebView keeps its exact state (scroll, JS, form input) for a
     * one-tap resume while the process lives; if the process is killed
     * meanwhile, the marker + recorded URL restore the same page from
     * the cold-start home ("resume suspended page").
     */
    private void suspendPage() {
        flushWebData("suspend");
        prefs.edit().putBoolean(suspendedKey(), true).commit();
        // 1.3 suspended preview: record the entry now (title/profile/
        // time show immediately), capture the thumbnail asynchronously
        // so the suspend action itself never waits on compression.
        String url = web != null ? web.getUrl() : null;
        if (!isRestorable(url)) {
            url = prefString(lastUrlKey(), null);
        }
        SuspendedStore.Entry entry = null;
        if (isRestorable(url)) {
            entry = suspendedStore.upsert(current.id, url,
                    web != null ? web.getTitle() : null,
                    System.currentTimeMillis());
            suspendedSignature = "";
        }
        // Capture BEFORE the guide covers the page (PixelCopy reads
        // the window; capturing after showing home would photograph
        // the home page). Compression still happens in background;
        // only the pixel copy gates the transition, with a timeout.
        final Runnable showHome = () -> {
            homeShown = true;
            // Eco / severe heat: a page left running behind the
            // home page is pure background burn. Pause it (state
            // kept); openSite resumes. Other modes keep the legacy
            // instant-resume behaviour.
            if (web != null && PerfPolicy.backgroundPauseTimers(
                    perfEffective, thermalStatus)) {
                web.onPause();
                pausePageTimers();
            }
            refreshGuide();
        };
        if (entry != null && web != null && !isHomeVisible()
                && PerfPolicy.snapshotAllowed(thermalStatus)) {
            captureSuspendedSnapshot(entry, showHome);
        } else {
            showHome.run();
        }
        haptic(root, HapticFeedbackConstants.CLOCK_TICK);
        log("page suspended -> home");
        Toast.makeText(this, R.string.toast_suspended,
                Toast.LENGTH_SHORT).show();
    }

    /**
     * Direct exit: close the current page and show home. Cookies are
     * flushed and all site data (localStorage / IndexedDB / cookies /
     * profile config) stays on disk untouched -- only the last-URL
     * record and the suspended marker are cleared, so the next open
     * starts from the site entry (home page). pageClosed stops later
     * flushes (onPause/onStop/destroy) from re-recording the old URL
     * while about:blank settles; the blank page's history is cleared
     * on finish so back cannot resurrect the exited page. Cache and
     * storage are deliberately NOT cleared.
     */
    private void exitPageDirectly() {
        pageClosed = true;
        invalidateBridgeSession();
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        prefs.edit().remove(lastUrlKey()).remove(suspendedKey()).commit();
        // Direct exit cleans this profile's suspended previews.
        suspendedStore.removeForProfile(current.id);
        suspendedSignature = "";
        lastRecordedUrl = null;
        if (web != null) {
            web.stopLoading();
            web.loadUrl("about:blank");
        }
        homeShown = true;
        refreshGuide();
        // Cookie flush + storage probe; recordLastUrl is suppressed by
        // pageClosed, so this cannot resurrect the exited URL.
        flushWebData("exit-direct");
        log("page exited directly -> home (data kept)");
        Toast.makeText(this, R.string.toast_exited,
                Toast.LENGTH_SHORT).show();
    }

    /**
     * Open the site from home. A still-loaded page (suspended in this
     * process) is simply revealed with its state intact; otherwise the
     * recorded last page is restored (cold-start continue / suspended
     * resume), or -- after a direct exit, which cleared the record --
     * the site entry. Resuming clears the suspended marker.
     */
    private void openSite() {
        boolean wasSuspended = isSuspended();
        SuspendedStore.Entry newest = wasSuspended
                ? suspendedStore.newestForProfile(current.id) : null;
        openSite(newest != null ? newest.url : null);
        if (newest != null) {
            suspendedStore.remove(newest);
            suspendedSignature = "";
            syncSuspendedMarker();
            refreshGuide();
        }
    }

    /** Open the site, optionally at a specific (suspended) URL. A
     *  still-loaded live page at that URL is revealed with exact
     *  state; anything else loads the URL (data intact). */
    private void openSite(String targetUrl) {
        if (current.entry == null) return;
        ensureWebView();
        boolean wasClosed = pageClosed;
        boolean livePage = web != null && !wasClosed
                && isRestorable(web.getUrl())
                && (targetUrl == null || targetUrl.equals(web.getUrl()));
        homeShown = false;
        pageClosed = false;
        if (isSuspended()) {
            prefs.edit().remove(suspendedKey()).commit();
        }
        refreshGuide();
        if (web != null) {
            web.onResume();
            resumePageTimersIfPaused();
        }
        if (web != null && !livePage) {
            String last = wasClosed ? null
                    : prefString(lastUrlKey(), null);
            String dest = isRestorable(targetUrl) ? targetUrl
                    : isRestorable(last) ? last : site.entryUrl();
            web.loadUrl(dest);
        }
        animatePageReveal();
        log("home -> site" + (livePage ? " (live page)" : ""));
    }

    /**
     * Minimize instead of exiting: flush everything, then move the task
     * to the back. Reopening from the launcher/recents resumes the same
     * profile and page; even if the system later kills the process, the
     * flushed cookies/storage and the recorded last URL restore it.
     */
    private void minimizeApp() {
        flushWebData("minimize");
        log("minimize (moveTaskToBack)");
        Toast.makeText(this, R.string.toast_minimized, Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    // ------------------------------------------------------- data safety

    private String lastUrlKey() {
        return "lastUrl_" + Profiles.sanitize(current.id);
    }

    private boolean isRestorable(String url) {
        if (url == null || url.isEmpty() || "about:blank".equals(url)) return false;
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        return site.isLocal(uri) || "http".equals(scheme) || "https".equals(scheme);
    }

    private void recordLastUrl(String url) {
        // After a direct exit the old URL must never be re-recorded by a
        // late flush/page-finish, or "next open from entry" would break.
        if (!pageClosed && isRestorable(url)
                && !url.equals(lastRecordedUrl)) {
            lastRecordedUrl = url;
            // commit() (synchronous) so the value survives an immediate
            // process kill / profile-switch restart. Skipped when the
            // URL is unchanged (onPageFinished fires repeatedly).
            prefs.edit().putString(lastUrlKey(), url).apply();
        }
    }

    /**
     * Flush web data to disk WITHOUT clearing anything:
     *  - CookieManager.flush() writes cookies to persistent storage.
     *  - localStorage / IndexedDB / WebSQL are persisted by the WebView
     *    itself (domStorageEnabled + databaseEnabled are on); there is no
     *    framework flush API for them, so we poke the page with a tiny JS
     *    read-back (localStorage length + a no-op IndexedDB open probe is
     *    deliberately avoided to not create databases) and log the result
     *    as verification that storage is alive, then flush cookies again
     *    in the callback. WebStorage has no flush API either; its data is
     *    managed/persisted by the WebView and is only ever deleted from
     *    Settings at the user's explicit request.
     *  - The current URL is recorded (commit) for restore on reopen.
     * Called on home/minimize, onPause, onStop, before profile switch
     * (via flushThen) and onDestroy. Never clears cache/history/storage.
     */
    private void flushWebData(final String reason) {
        flushThen(reason, null);
    }

    private void flushThen(final String reason, final Runnable after) {
        // 1.3 de-dupe: onPause immediately followed by onStop used to
        // run the whole flush (JS probe + cookie flush + commit)
        // twice. A stop-flush within 1.5s of the pause-flush with no
        // new navigation only re-flushes cookies. Critical flushes
        // (suspend/exit/switch/minimize/destroy) always run in full.
        String currentUrl = null;
        try {
            if (web != null) currentUrl = web.getUrl();
        } catch (Exception ignored) {
        }
        long now = System.currentTimeMillis();
        if ("stop".equals(reason) && after == null
                && now - lastFlushAt < 1500
                && java.util.Objects.equals(currentUrl, lastFlushedUrl)) {
            try {
                CookieManager.getInstance().flush();
            } catch (Exception ignored) {
            }
            return;
        }
        lastFlushAt = now;
        lastFlushedUrl = currentUrl;
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        try {
            if (web != null) recordLastUrl(web.getUrl());
        } catch (Exception ignored) {
        }
        final boolean[] done = {false};
        final Runnable finish = () -> {
            if (done[0]) return;
            done[0] = true;
            try {
                CookieManager.getInstance().flush();
            } catch (Exception ignored) {
            }
            if (after != null) {
                try {
                    after.run();
                } catch (Throwable e) {
                    // A failing follow-up (e.g. profile switch) must be
                    // reported, never crash the app from a JS callback or
                    // the flush timeout. 1.1 let this propagate uncaught.
                    log("flush follow-up failed " + e.getClass().getSimpleName()
                            + " " + CrashLog.scrub(e.getMessage()));
                    switching = false;
                    Toast.makeText(MainActivity.this,
                            R.string.profile_switch_failed,
                            Toast.LENGTH_LONG).show();
                }
            }
        };
        if (web == null) {
            finish.run();
            return;
        }
        try {
            web.evaluateJavascript(
                    "(function(){try{return 'ls='+(window.localStorage"
                            + "?localStorage.length:-1)}catch(e){return 'ls=err'}})()",
                    value -> {
                        log("flush " + reason + " " + value);
                        finish.run();
                    });
            // Never let a hung page block exit/switch: hard timeout.
            handler.postDelayed(finish, 700);
        } catch (Exception e) {
            finish.run();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (pendingIncomingIntent != null) {
            Intent pending = pendingIncomingIntent;
            pendingIncomingIntent = null;
            handleIncoming(pending);
        }
        if (web != null && !isHomeVisible()) {
            web.onResume();
            resumePageTimersIfPaused();
        }
        refreshPerfSignals(false);
        // Returning from an AI/chat app after copying HTML: refresh
        // the Home clipboard hint + recent imports (hint only; the
        // import itself still needs the normal confirmation).
        if (isHomeVisible()) refreshDevSection();
        // 1.6 DevPush: foreground receiver. start() re-registers
        // NSD on every resume — several OEM ROMs silently drop
        // the registration while backgrounded, and re-registering
        // is what makes the phone discoverable again.
        startDevPushIfEnabled();
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        // keepAwake never survives backgrounding; the page must
        // ask again after resume (wakeLock sentinel is released
        // page-side by the same rule).
        setKeepAwakeFlag(false);
        // Going to background / minimizing / switching apps: persist
        // now, then pause the WebView so page timers/animations stop
        // burning CPU/battery in the background (1.3). State is kept;
        // onResume/openSite resumes it. Flush first: evaluateJavascript
        // would not run on a paused WebView.
        flushWebData("pause");
        if (web != null) {
            web.onPause();
            if (PerfPolicy.backgroundPauseTimers(
                    perfEffective, thermalStatus)) {
                pausePageTimers();
            }
        }
        // A pending thermal-recovery upgrade is re-evaluated on
        // the next resume instead of firing (and toasting) while
        // backgrounded.
        cancelPerfUpgrade();
        flushDeferredLogSave();
        super.onPause();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // Graded shed (PerfPolicy.trimKeepFraction): half the
        // decoration caches at RUNNING_MODERATE / UI_HIDDEN, most
        // at RUNNING_LOW, all at RUNNING_CRITICAL+. The old
        // handler ignored early pressure and then cleared
        // everything, paying a full cold rebuild afterwards.
        // Never site data; drop references only (ImageViews may
        // still display these bitmaps, audit 3.9).
        double keep = level == TRIM_MEMORY_UI_HIDDEN
                ? PerfPolicy.trimKeepFractionUiHidden()
                : PerfPolicy.trimKeepFraction(level);
        if (keep >= 1.0) return;
        if (keep <= 0.0) {
            releaseDockBackdrop();
            thumbCache.clear();
            profileIconCache.clear();
            suspendedSignature = "";
        } else {
            trimLruToCap(thumbCache,
                    (int) (thumbCache.size() * keep),
                    thumbCacheByteCap[0]);
            trimLruToCap(profileIconCache,
                    (int) (profileIconCache.size() * keep),
                    profileIconCacheByteCap[0]);
        }
        if (site != null) site.trimCaches(keep);
        log("trim memory level=" + level + " keep=" + keep);
    }

    @Override
    protected void onStop() {
        flushWebData("stop");
        // Foreground-only receiver: stop advertising/listening in
        // the background; a pending confirmation is rejected so
        // the desktop is not left hanging until the 60s timeout.
        if (devPushConfirmDialog != null
                && devPushConfirmDialog.isShowing()) {
            devPushConfirmDialog.cancel();
        }
        if (devPush != null) devPush.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        unregisterPerfListeners();
        setKeepAwakeFlag(false);
        // Flush only — destroying the view must not clear any data.
        flushWebData("destroy");
        handler.removeCallbacksAndMessages(null);
        // Dismiss every dialog we created (audit 4.3): leaked
        // windows + callbacks into a dead activity otherwise.
        for (AlertDialog dialog
                : new ArrayList<>(openDialogs)) {
            try {
                if (dialog.isShowing()) dialog.dismiss();
            } catch (Throwable ignored) {
            }
        }
        openDialogs.clear();
        if (customView != null) hideCustomView();
        if (suspendedAnim != null) suspendedAnim.cancel();
        if (dockAnimator != null) dockAnimator.cancel();
        if (sweepAnimator != null) sweepAnimator.cancel();
        if (guideStar != null) guideStar.animate().cancel();
        if (dockPanel != null) dockPanel.animate().cancel();
        if (dockHandle != null) dockHandle.animate().cancel();
        releaseDockBackdrop();
        thumbCache.clear();
        profileIconCache.clear();
        if (lan != null) lan.shutdown();
        if (devPush != null) devPush.stop();
        if (bridge != null) bridge.shutdown();
        bgExecutor.shutdownNow();
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
            fileCallbackSession = null;
        }
        if (pendingPermission != null) {
            pendingPermission.deny();
            pendingPermission = null;
            pendingPermissionSession = null;
            pendingPermissionOrigin = null;
        }
        if (pendingGeoCallback != null) {
            try {
                pendingGeoCallback.invoke(
                        pendingGeoOrigin, false, false);
            } catch (Throwable ignored) {
            }
        }
        pendingGeoCallback = null;
        pendingGeoOrigin = null;
        pendingGeoSession = null;
        invalidateBridgeSession();
        if (web != null) {
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.setWebViewClient(null);
            web.setWebChromeClient(null);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    // -------------------------------------------------------------- webview

    /**
     * Create the WebView on first use (1.3 lazy cold start). Returns
     * false when the provider is missing/broken: guide, profiles and
     * settings still work and the failure is logged + toasted once.
     */
    private boolean ensureWebView() {
        if (web != null) return true;
        if (destroyed) return false;
        WebView created = null;
        try {
            created = buildWebView();
            root.addView(created, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            web = created;
            applyScreenFitLayout();
            // pauseTimers is process-global: a WebView rebuilt
            // after a render crash must not inherit a perf pause
            // while its page is on screen.
            if (!isHomeVisible()) resumePageTimersIfPaused();
            return true;
        } catch (Throwable e) {
            web = null;
            if (created != null) {
                try {
                    ViewGroup parent =
                            (ViewGroup) created.getParent();
                    if (parent != null) parent.removeView(created);
                    created.destroy();
                } catch (Throwable ignored) {
                }
            }
            log("webview unavailable " + e.getClass().getSimpleName()
                    + " " + CrashLog.scrub(e.getMessage()));
            Toast.makeText(this, R.string.webview_unavailable,
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private WebView buildWebView() {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        // Storage is baseline on all three ends (desktop/iOS
        // never gate it): disabling DOM storage makes
        // localStorage access throw and whole apps white-screen
        // at startup for a missing declaration. The declaration
        // remains informational in the permission UI.
        boolean storageAllowed = true;
        s.setDomStorageEnabled(storageAllowed);
        s.setDatabaseEnabled(storageAllowed);
        s.setAllowFileAccess(false);
        // No content:// reads from page JS: file inputs still
        // deliver user-picked files through the chooser callback.
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(
                !PerfPolicy.mediaAutoplayAllowed(perfEffective));
        s.setLoadsImagesAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setGeolocationEnabled(true);
        // window.open is handled by the injected script on the
        // local site; remote pages get no automatic windows.
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setCacheMode(PerfPolicy.webCacheMode(perfEffective));
        // 1.3 WebView tuning: hardware acceleration is the platform
        // default for WebView; make it explicit on the view, keep
        // images/text defaults sane, and only spend memory on
        // offscreen pre-raster when the device is not constrained.
        w.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        s.setTextZoom(100);
        s.setBlockNetworkImage(false);
        s.setBlockNetworkLoads(false);
        s.setOffscreenPreRaster(PerfPolicy.offscreenPreRaster(
                perfTier, perfEffective));
        // Safe Browsing (API 27+ setting, minSdk 28): leave the
        // platform default on for remote pages.
        try {
            s.setSafeBrowsingEnabled(true);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= 33) {
            // No algorithmic darkening: Chromium recoloring a
            // light-designed page under system dark mode looks
            // exactly like "CSS 没生效/串色", and iOS/desktop
            // never do it. Pages opt into dark via
            // prefers-color-scheme / color-scheme themselves.
            try {
                s.setAlgorithmicDarkeningAllowed(false);
            } catch (Throwable ignored) {
            }
        }
        CookieManager.getInstance().setAcceptCookie(storageAllowed);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w,
                storageAllowed);
        // 1.3 page bridge (share/clipboard/print/theme/downloads),
        // aligning Android with the iOS shellBridge polyfills.
        bridge = new ShellBridge(this, this);
        w.addJavascriptInterface(bridge, "shellBridge");

        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                                                              WebResourceRequest req) {
                if (site.isLocal(req.getUrl())) return site.serve(req);
                // 1.6: package without "network" may not load remote
                // subresources (fetch/XHR/img/script/...). WebSocket
                // is not interceptable here — see TESTING.md notes.
                String scheme = req.getUrl().getScheme();
                if (("http".equals(scheme) || "https".equals(scheme))
                        && !networkHostAllowed(req.getUrl().getHost())) {
                    long now = System.currentTimeMillis();
                    if (now - lastNetworkDenyLogAt > 5000) {
                        lastNetworkDenyLogAt = now;
                        log("pkg denied network " + req.getUrl());
                    }
                    // Visible diagnosis: a blocked CDN stylesheet
                    // otherwise reads as "CSS 没生效". Toast at
                    // most once a minute, naming the host (the
                    // classic miss is fonts.gstatic.com when only
                    // fonts.googleapis.com was allowlisted).
                    String deniedPath = String.valueOf(
                            req.getUrl().getPath()).toLowerCase(
                            java.util.Locale.ROOT);
                    if ((deniedPath.endsWith(".css")
                            || deniedPath.endsWith(".js")
                            || deniedPath.endsWith(".mjs")
                            || deniedPath.endsWith(".wasm")
                            || deniedPath.endsWith(".json")
                            || deniedPath.endsWith(".woff2")
                            || deniedPath.endsWith(".woff"))
                            && now - lastResourceErrorToastAt > 60_000L) {
                        lastResourceErrorToastAt = now;
                        String host = String.valueOf(
                                req.getUrl().getHost());
                        runOnUiThread(() -> Toast.makeText(
                                MainActivity.this,
                                getString(R.string.network_resource_blocked,
                                        host),
                                Toast.LENGTH_LONG).show());
                    }
                    return new WebResourceResponse("text/plain",
                            "UTF-8", 403, "Forbidden", null,
                            new java.io.ByteArrayInputStream(
                                    new byte[0]));
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri uri = req.getUrl();
                String scheme = uri.getScheme();
                if (!req.isForMainFrame()) {
                    // A sub-frame may not navigate itself into the
                    // local site (embedding it under a remote top
                    // page) nor trigger external-app prompts; only
                    // the main frame speaks for the shell.
                    if (site.isLocal(uri)
                            && !BridgeGuard.isLocalOrigin(
                                    currentTopUrl)) {
                        return true;
                    }
                    if (!"http".equals(scheme)
                            && !"https".equals(scheme)
                            && !"about".equals(scheme)
                            && !"data".equals(scheme)
                            && !"blob".equals(scheme)) {
                        return true;
                    }
                    return false;
                }
                if (("http".equals(scheme) || "https".equals(scheme))
                        && !site.isLocal(uri)
                        && !pkgAllows(PackageManifest.PERM_NETWORK)) {
                    denyPkgPermission(PackageManifest.PERM_NETWORK);
                    return true;
                }
                if (site.isLocal(uri) || "http".equals(scheme) || "https".equals(scheme)
                        || "about".equals(scheme) || "data".equals(scheme)
                        || "blob".equals(scheme)) {
                    return false;
                }
                promptExternal(uri);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url,
                                      Bitmap favicon) {
                // New navigation = new identity: mint a fresh
                // session for the local origin, or none at all
                // for a remote/blank top page. Any async reply
                // still holding the old session is now stale and
                // will be dropped instead of landing here.
                currentTopUrl = url;
                bridgeSession = BridgeGuard.isLocalOrigin(url)
                        ? mintBridgeSession() : null;
                if (bridgeSession == null) {
                    bridgeGeneration.incrementAndGet();
                    sdAuthorizeGrants.clear();
                }
                // Early injection attempt (viewport fallback works
                // best before layout); the script is idempotent and
                // re-arms itself on DOMContentLoaded. onPageFinished
                // injects again as the reliable point. No androidx
                // document-start API in this no-Gradle build.
                injectShellScript(view);
            }

            @Override
            public void doUpdateVisitedHistory(WebView view,
                                               String url,
                                               boolean isReload) {
                // SPA/history navigation stays in the same
                // document (same session); only the URL mirror
                // moves. A cross-origin history entry cannot
                // happen, but if the origin ever stops being
                // local the session dies with it.
                currentTopUrl = url;
                if (!BridgeGuard.isLocalOrigin(url)
                        && bridgeSession != null) {
                    bridgeSession = null;
                    bridgeGeneration.incrementAndGet();
                    sdAuthorizeGrants.clear();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                currentTopUrl = url;
                if (BridgeGuard.isLocalOrigin(url)) {
                    if (bridgeSession == null) {
                        bridgeSession = mintBridgeSession();
                    }
                } else if (bridgeSession != null) {
                    bridgeSession = null;
                    bridgeGeneration.incrementAndGet();
                    sdAuthorizeGrants.clear();
                }
                renderCrashCount = 0;
                injectShellScript(view);
                if (pageClosed && "about:blank".equals(url)) {
                    // Direct exit settled: drop back/forward history so
                    // the exited page cannot be navigated back to.
                    // Storage/cookies/cache are untouched.
                    view.clearHistory();
                }
                recordLastUrl(url);
                updateDockButtons();
                applyPendingRestore(view, url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req,
                                        WebResourceError error) {
                if (req.isForMainFrame()) {
                    String msg = getString(R.string.page_error,
                            String.valueOf(error.getDescription()));
                    log("page error: " + error.getDescription() + " url=" + req.getUrl());
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                    return;
                }
                // Subresource failures used to be silent: a missing
                // stylesheet or unreachable CDN just left the page
                // unstyled ("CSS 没生效") with no clue. Log all,
                // toast stylesheet/script failures at most once a
                // minute, naming the likely cause.
                Uri failed = req.getUrl();
                String path = failed == null ? "" : String.valueOf(failed.getPath());
                String lower = path.toLowerCase(java.util.Locale.ROOT);
                boolean stylesheet = lower.endsWith(".css");
                boolean script = lower.endsWith(".js")
                        || lower.endsWith(".mjs");
                if (!stylesheet && !script) return;
                log("resource error: " + error.getDescription()
                        + " url=" + failed);
                long now = System.currentTimeMillis();
                if (now - lastResourceErrorToastAt < 60_000L) return;
                lastResourceErrorToastAt = now;
                String name = failed.getLastPathSegment();
                if (name == null || name.isEmpty()) {
                    name = String.valueOf(failed.getHost());
                }
                boolean external = failed.getHost() != null
                        && !LocalSite.HOST.equals(failed.getHost());
                String msg = getString(external
                                ? R.string.resource_error_external
                                : R.string.resource_error_local,
                        getString(stylesheet
                                ? R.string.resource_kind_stylesheet
                                : R.string.resource_kind_script),
                        name);
                Toast.makeText(MainActivity.this, msg,
                        Toast.LENGTH_LONG).show();
            }


            @Override
            public void onReceivedHttpError(WebView view,
                    WebResourceRequest req,
                    android.webkit.WebResourceResponse errorResponse) {
                // A 404 stylesheet/script is the same silent
                // "CSS 没生效" as a network failure; route it
                // through the same throttled diagnostic.
                if (req.isForMainFrame()) return;
                Uri failed = req.getUrl();
                String path = failed == null ? ""
                        : String.valueOf(failed.getPath());
                String lower = path.toLowerCase(java.util.Locale.ROOT);
                boolean stylesheet = lower.endsWith(".css");
                boolean script = lower.endsWith(".js")
                        || lower.endsWith(".mjs");
                if (!stylesheet && !script) return;
                log("resource http error: "
                        + errorResponse.getStatusCode()
                        + " url=" + failed);
                long now = System.currentTimeMillis();
                if (now - lastResourceErrorToastAt < 60_000L) return;
                lastResourceErrorToastAt = now;
                String name = failed.getLastPathSegment();
                if (name == null || name.isEmpty()) {
                    name = String.valueOf(failed.getHost());
                }
                boolean external = failed.getHost() != null
                        && !LocalSite.HOST.equals(failed.getHost());
                String msg = getString(external
                                ? R.string.resource_error_external
                                : R.string.resource_error_local,
                        getString(stylesheet
                                ? R.string.resource_kind_stylesheet
                                : R.string.resource_kind_script),
                        name);
                Toast.makeText(MainActivity.this, msg,
                        Toast.LENGTH_LONG).show();
            }

            @Override
            public void onReceivedSslError(WebView view,
                    final android.webkit.SslErrorHandler handler,
                    android.net.http.SslError error) {
                // Self-signed LAN devices (NAS/router/dev server):
                // never silently proceed; user confirms per host.
                final String host = error != null && error.getUrl() != null
                        ? Uri.parse(error.getUrl()).getHost() : "?";
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle(R.string.ssl_error_title)
                        .setMessage(getString(R.string.ssl_error_msg, host))
                        .setPositiveButton(R.string.ssl_continue,
                                (d, w) -> handler.proceed())
                        .setNegativeButton(android.R.string.cancel,
                                (d, w) -> handler.cancel())
                        .setOnCancelListener(d -> handler.cancel())
                        .show();
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view,
                    final android.webkit.HttpAuthHandler handler,
                    String host, String realm) {
                final android.widget.EditText user =
                        new android.widget.EditText(MainActivity.this);
                user.setHint(R.string.auth_user);
                final android.widget.EditText pass =
                        new android.widget.EditText(MainActivity.this);
                pass.setHint(R.string.auth_pass);
                pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
                android.widget.LinearLayout box =
                        new android.widget.LinearLayout(MainActivity.this);
                box.setOrientation(android.widget.LinearLayout.VERTICAL);
                box.addView(user); box.addView(pass);
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle(host)
                        .setView(box)
                        .setPositiveButton(android.R.string.ok, (d, w) ->
                                handler.proceed(user.getText().toString(),
                                        pass.getText().toString()))
                        .setNegativeButton(android.R.string.cancel,
                                (d, w) -> handler.cancel())
                        .setOnCancelListener(d -> handler.cancel())
                        .show();
            }

            @Override
            public boolean onRenderProcessGone(WebView view,
                                               android.webkit.RenderProcessGoneDetail detail) {
                // Platform contract: returning true means WE
                // dispose of this WebView. Reloading/keeping it
                // crashes or white-screens (audit 1.1, P0).
                boolean crashed = detail != null && detail.didCrash();
                String url = currentTopUrl;
                if (url == null) {
                    url = prefString(lastUrlKey(), null);
                }
                log("render process gone crashed=" + crashed
                        + " rebuilding webview");
                try {
                    ViewGroup parent =
                            (ViewGroup) view.getParent();
                    if (parent != null) parent.removeView(view);
                } catch (Throwable ignored) {
                }
                if (web == view) web = null;
                currentTopUrl = null;
                bridgeSession = null;
                bridgeGeneration.incrementAndGet();
                sdAuthorizeGrants.clear();
                try {
                    view.setWebViewClient(null);
                    view.setWebChromeClient(null);
                    view.destroy();
                } catch (Throwable ignored) {
                }
                if (destroyed) return true;
                long now = System.currentTimeMillis();
                if (now - lastRenderCrashAt > 60_000L) {
                    renderCrashCount = 0;
                }
                lastRenderCrashAt = now;
                renderCrashCount++;
                if (renderCrashCount > 3) {
                    // Crash loop: stay on home, do not rebuild.
                    homeShown = true;
                    refreshGuide();
                    Toast.makeText(MainActivity.this,
                            R.string.webview_unavailable,
                            Toast.LENGTH_LONG).show();
                    return true;
                }
                if (ensureWebView() && web != null
                        && !isHomeVisible()) {
                    web.loadUrl(isRestorable(url) ? url
                            : site.entryUrl());
                }
                return true;
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(
                    android.webkit.ConsoleMessage msg) {
                // Page JS errors leave a dev-log trace (log-only,
                // no toast) instead of a silently inert page.
                if (msg != null && msg.messageLevel()
                        == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    log("page js error: " + msg.message()
                            + " @" + msg.sourceId() + ":"
                            + msg.lineNumber());
                }
                return true;
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                boolean wasLoading = loading;
                loading = newProgress < 100;
                progress.setProgress(newProgress);
                progress.setVisibility(loading ? View.VISIBLE : View.GONE);
                // Dock labels only depend on the loading edge, not on
                // every percentage tick (1.3 callback de-noise).
                if (wasLoading != loading) updateDockButtons();
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message,
                                     final JsResult result) {
                if (destroyed || isFinishing()
                        || !BridgeGuard.jsDialogAllowed(url,
                                currentTopUrl)) {
                    result.cancel();
                    return true;
                }
                builder()
                        .setTitle(jsDialogTitle(url))
                        .setMessage(truncateForDialog(message))
                        .setPositiveButton(R.string.ok, (d, i) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message,
                                       final JsResult result) {
                if (destroyed || isFinishing()
                        || !BridgeGuard.jsDialogAllowed(url,
                                currentTopUrl)) {
                    result.cancel();
                    return true;
                }
                builder()
                        .setTitle(jsDialogTitle(url))
                        .setMessage(truncateForDialog(message))
                        .setPositiveButton(R.string.ok, (d, i) -> result.confirm())
                        .setNegativeButton(R.string.cancel, (d, i) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message,
                                      String defaultValue, final JsPromptResult result) {
                if (destroyed || isFinishing()
                        || !BridgeGuard.jsDialogAllowed(url,
                                currentTopUrl)) {
                    result.cancel();
                    return true;
                }
                final EditText input = glassInput(null, false);
                input.setText(defaultValue == null ? ""
                        : truncateForDialog(defaultValue));
                builder()
                        .setTitle(jsDialogTitle(url))
                        .setMessage(truncateForDialog(message))
                        .setView(padInput(input))
                        .setPositiveButton(R.string.ok,
                                (d, i) -> result.confirm(input.getText().toString()))
                        .setNegativeButton(R.string.cancel, (d, i) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                // The platform gives no requesting origin/frame,
                // so bind to the local top page + live session,
                // then confirm with the user (or run the declared
                // files/photos/camera tier gate) before any
                // picker opens. A remote top page gets no chooser;
                // a remote sub-frame cannot silently trigger one
                // either — the confirmation names the local site.
                final BridgeGuard.Session session = bridgeSession;
                if (session == null
                        || !BridgeGuard.fileChooserAllowed(
                                currentTopUrl)
                        || !isLiveSession(session)) {
                    callback.onReceiveValue(null);
                    return true;
                }
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                    fileCallback = null;
                    fileCallbackSession = null;
                }
                final String[] accepts = params != null
                        ? params.getAcceptTypes() : null;
                boolean capture = params != null
                        && params.isCaptureEnabled();
                Runnable openPicker = () -> openFilePicker(
                        session, callback, params, accepts, false);
                if (capture && pkgAllows(
                        PackageManifest.PERM_CAMERA)) {
                    enforceTier(session,
                            PackageManifest.PERM_CAMERA, false,
                            () -> openFilePicker(session, callback,
                                    params, accepts, true),
                            () -> callback.onReceiveValue(null));
                    return true;
                }
                if (capture) {
                    // Camera not declared: no direct capture; the
                    // plain picker below still needs confirmation.
                    denyPkgPermission(PackageManifest.PERM_CAMERA);
                }
                String perm = fileChooserPerm(accepts);
                PackageManifest pkg = current == null
                        ? null : current.pkg;
                if (pkg != null
                        && pkg.declaredPermissions().contains(perm)) {
                    enforceTier(session, perm, false, openPicker,
                            () -> callback.onReceiveValue(null));
                    return true;
                }
                builder()
                        .setTitle(displayName(current))
                        .setMessage("本地站点请求选择文件，选中的文件将交给该站点。")
                        .setPositiveButton(R.string.allow,
                                (d, i) -> {
                                    if (isLiveSession(session)) {
                                        openPicker.run();
                                    } else {
                                        callback.onReceiveValue(null);
                                    }
                                })
                        .setNegativeButton(R.string.deny,
                                (d, i) -> callback
                                        .onReceiveValue(null))
                        .setOnCancelListener(d -> callback
                                .onReceiveValue(null))
                        .show();
                return true;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(
                    final String origin,
                    final GeolocationPermissions.Callback callback) {
                // Bound to the requesting origin: only the local
                // site origin, under a local top page, may ask.
                // Remote top pages and remote sub-frames are
                // denied without a prompt.
                final BridgeGuard.Session session = bridgeSession;
                if (session == null || !isLiveSession(session)
                        || !BridgeGuard.webPermissionOriginAllowed(
                                origin, currentTopUrl)) {
                    callback.invoke(origin, false, false);
                    return;
                }
                // Native tier gate first (once/session/always),
                // then the runtime permission on its own code;
                // only invoke with the real result. Retain stays
                // false so Chromium asks again next time and the
                // tier decides.
                enforceTier(session,
                        PackageManifest.PERM_LOCATION, false,
                        () -> {
                            if (!isLiveSession(session)) {
                                callback.invoke(origin, false,
                                        false);
                                return;
                            }
                            if (checkSelfPermission(
                                    Manifest.permission
                                            .ACCESS_FINE_LOCATION)
                                    == PackageManager
                                            .PERMISSION_GRANTED
                                    || checkSelfPermission(
                                    Manifest.permission
                                            .ACCESS_COARSE_LOCATION)
                                    == PackageManager
                                            .PERMISSION_GRANTED) {
                                callback.invoke(origin, true,
                                        false);
                                return;
                            }
                            if (pendingGeoCallback != null) {
                                try {
                                    pendingGeoCallback.invoke(
                                            pendingGeoOrigin,
                                            false, false);
                                } catch (Throwable ignored) {
                                }
                            }
                            pendingGeoCallback = callback;
                            pendingGeoOrigin = origin;
                            pendingGeoSession = session;
                            try {
                                requestPermissions(new String[]{
                                        Manifest.permission
                                                .ACCESS_FINE_LOCATION,
                                        Manifest.permission
                                                .ACCESS_COARSE_LOCATION},
                                        REQ_GEO_PERMISSIONS);
                            } catch (Exception e) {
                                pendingGeoCallback = null;
                                pendingGeoOrigin = null;
                                pendingGeoSession = null;
                                callback.invoke(origin, false,
                                        false);
                            }
                        },
                        () -> callback.invoke(origin, false, false));
            }

            @Override
            public void onPermissionRequest(
                    final PermissionRequest request) {
                // Bound to the requesting frame's origin: only
                // the local site origin under a local top page.
                // A remote iframe asking for camera/mic inside
                // the local app, and any remote top page, are
                // denied before any prompt. Unknown resources
                // (MIDI, protected media) are denied, not granted.
                final String origin = request.getOrigin() == null
                        ? null : request.getOrigin().toString();
                final BridgeGuard.Session session = bridgeSession;
                if (session == null || !isLiveSession(session)
                        || !BridgeGuard.webPermissionOriginAllowed(
                                origin, currentTopUrl)) {
                    request.deny();
                    return;
                }
                List<String> perms = new ArrayList<>();
                List<String> runtime = new ArrayList<>();
                for (String res : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE
                            .equals(res)) {
                        perms.add(PackageManifest.PERM_CAMERA);
                        runtime.add(Manifest.permission.CAMERA);
                    } else if (PermissionRequest
                            .RESOURCE_AUDIO_CAPTURE.equals(res)) {
                        perms.add(PackageManifest.PERM_MICROPHONE);
                        runtime.add(Manifest.permission
                                .RECORD_AUDIO);
                    } else {
                        request.deny();
                        return;
                    }
                }
                if (perms.isEmpty()) {
                    request.deny();
                    return;
                }
                enforceTiers(session, perms, 0, () -> {
                    if (!isLiveSession(session)) {
                        request.deny();
                        return;
                    }
                    if (pendingPermission != null) {
                        try {
                            pendingPermission.deny();
                        } catch (Throwable ignored) {
                        }
                    }
                    pendingPermission = request;
                    pendingPermissionSession = session;
                    pendingPermissionOrigin = origin;
                    try {
                        requestPermissions(
                                runtime.toArray(new String[0]),
                                REQ_PERMISSIONS);
                    } catch (Exception e) {
                        pendingPermission = null;
                        pendingPermissionSession = null;
                        pendingPermissionOrigin = null;
                        request.deny();
                    }
                }, request::deny);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null || destroyed || root == null
                        || view == null) {
                    if (callback != null) {
                        callback.onCustomViewHidden();
                    }
                    return;
                }
                customView = view;
                customCallback = callback;
                if (view.getParent() instanceof ViewGroup) {
                    ((ViewGroup) view.getParent()).removeView(view);
                }
                root.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                if (dockHandle != null) {
                    dockHandle.setVisibility(View.GONE);
                }
                if (dockPanel != null) dockPanel.setVisibility(View.GONE);
                // Fullscreen video: hide both bars whatever the
                // display mode; hideCustomView restores the mode.
                applyDisplayMode();
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }
        });

        w.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent,
                                        String contentDisposition, String mimeType,
                                        long contentLength) {
                startDownload(url, contentDisposition, mimeType);
            }
        });
        return w;
    }

    private void hideCustomView() {
        if (customView != null) {
            ViewGroup parent =
                    (ViewGroup) customView.getParent();
            if (parent != null) parent.removeView(customView);
            customView = null;
        }
        if (customCallback != null) {
            customCallback.onCustomViewHidden();
            customCallback = null;
        }
        applyDockMode();
        applyDisplayMode();
    }

    private void startDownload(String url, String disposition,
                               String mime) {
        // DownloadListener carries no frame/origin. Local files
        // need the live local session; remote URLs always need
        // an explicit confirmation naming the host (a sub-frame
        // or remote page must not silently drop files into
        // Downloads, with the page's cookies attached).
        try {
            Uri uri = Uri.parse(url);
            if (site.isLocal(uri)) {
                BridgeGuard.Session session = bridgeSession;
                if (!isLiveSession(session)) return;
                String name = uri.getLastPathSegment();
                bridgeDownloadLocal(session, uri.getPath(),
                        name == null ? "download" : name);
                return;
            }
            if (url.startsWith("blob:") || url.startsWith("data:")) {
                // Normally intercepted by the injected script
                // before it reaches here; a JS-driven navigation
                // to blob: cannot be read back natively.
                Toast.makeText(this, R.string.download_unsupported,
                        Toast.LENGTH_LONG).show();
                log("blob/data download via listener (unintercepted)");
                return;
            }
            if (url.startsWith("http://")
                    || url.startsWith("https://")) {
                BridgeGuard.Session session = bridgeSession;
                if (isLiveSession(session)
                        && !enforceTierSync(session,
                                PackageManifest.PERM_DOWNLOADS)) {
                    return;
                }
                String name = downloadNameFromDisposition(
                        disposition);
                if (name == null) {
                    name = Uri.parse(url).getLastPathSegment();
                }
                final String safeName = ShellBridge
                        .sanitizeFileName(name == null
                                || name.isEmpty() ? "download"
                                        : name, mime);
                String host = uri.getHost();
                builder()
                        .setMessage(getString(
                                R.string.download_confirm,
                                safeName + "（"
                                        + (host == null ? ""
                                                : host)
                                        + "）"))
                        .setPositiveButton(R.string.download_save,
                                (d, i) -> enqueueRemoteDownload(
                                        url, safeName, mime))
                        .setNegativeButton(R.string.cancel, null)
                        .show();
                return;
            }
            Toast.makeText(this, R.string.download_unsupported,
                    Toast.LENGTH_LONG).show();
            log("unsupported download " + url);
        } catch (Exception e) {
            log("download failed " + e.getClass().getSimpleName());
            Toast.makeText(this, R.string.download_unsupported,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void enqueueRemoteDownload(String url, String name,
                                       String mime) {
        try {
            DownloadManager.Request req =
                    new DownloadManager.Request(Uri.parse(url));
            req.setNotificationVisibility(
                    DownloadManager.Request
                            .VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, name);
            if (mime != null) req.setMimeType(mime);
            // Forward the page's cookies + UA so login-gated
            // downloads work — only after the confirmation above.
            try {
                String cookie = CookieManager.getInstance()
                        .getCookie(url);
                if (cookie != null) {
                    req.addRequestHeader("Cookie", cookie);
                }
                if (web != null) {
                    req.addRequestHeader("User-Agent",
                            web.getSettings()
                                    .getUserAgentString());
                }
            } catch (Exception ignored) {
            }
            DownloadManager dm = (DownloadManager)
                    getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) throw new Exception("no download manager");
            dm.enqueue(req);
            log("download confirmed " + Uri.parse(url).getHost());
            Toast.makeText(this,
                    getString(R.string.download_started, name),
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            // OEM ROMs with DownloadManager disabled: hand the
            // URL to the browser instead of dead-ending. The user
            // already confirmed this exact download.
            log("download failed " + e.getClass().getSimpleName());
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(url)));
            } catch (Exception e2) {
                Toast.makeText(this, R.string.download_unsupported,
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private static String downloadNameFromDisposition(String disposition) {
        if (disposition == null) return null;
        String lower = disposition.toLowerCase(Locale.ROOT);
        int idx = lower.indexOf("filename=");
        if (idx < 0) return null;
        String rest = disposition.substring(idx + "filename=".length()).trim();
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            return end > 1 ? rest.substring(1, end) : null;
        }
        int semi = rest.indexOf(';');
        if (semi >= 0) rest = rest.substring(0, semi);
        rest = rest.trim();
        return rest.isEmpty() ? null : rest;
    }

    private void promptExternal(final Uri uri) {
        builder()
                .setMessage(getString(R.string.external_link_prompt, uri.toString()))
                .setPositiveButton(R.string.open, (d, i) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Exception e) {
                        log("external open failed " + uri);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---------------------------------------------------------------- guide

    private View buildGuide() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        guideCol = col;
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(48), dp(20), dp(40));
        scroll.addView(col);

        // Hero glass card: master star artwork (not a glyph), title,
        // subtitle, tappable profile pill (>=48dp), status line.
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(Glass.surface(glassSpec(24, true)));
        hero.setElevation(dp(10));
        hero.setPadding(dp(20), dp(24), dp(20), dp(20));
        col.addView(hero, matchWrap(0, 0, 0, dp(16)));

        guideStar = new ImageView(this);
        guideStar.setImageResource(R.drawable.ic_launcher_foreground);
        guideStar.setContentDescription(null);
        guideStar.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams starLp = new LinearLayout.LayoutParams(
                dp(104), dp(104));
        starLp.gravity = Gravity.CENTER_HORIZONTAL;
        starLp.bottomMargin = dp(4);
        hero.addView(guideStar, starLp);

        TextView title = text(getString(R.string.guide_title), 28, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        hero.addView(title, matchWrap(0, 0, 0, dp(8)));

        TextView sub = text(getString(R.string.guide_subtitle), 15, ink2());
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(0, 1.25f);
        hero.addView(sub, matchWrap(0, 0, 0, dp(16)));

        guideProfile = text("", 14, accentText());
        guideProfile.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        guideProfile.setGravity(Gravity.CENTER);
        guideProfile.setMinHeight(dp(48));
        guideProfile.setClickable(true);
        guideProfile.setFocusable(true);
        guideProfile.setOnClickListener(v -> showProfiles());
        installPressScale(guideProfile);
        guideProfile.setBackground(Glass.button(new Glass.Spec(dp(999), dp(1),
                darkMode ? Color.argb(41, 127, 231, 196)
                        : Color.argb(120, 255, 255, 255),
                darkMode ? Color.argb(20, 127, 231, 196)
                        : Color.argb(56, 127, 231, 196),
                darkMode).gloss(darkMode ? 46 : 80, 18),
                darkMode ? Color.argb(70, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        guideProfile.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.gravity = Gravity.CENTER_HORIZONTAL;
        chipLp.bottomMargin = dp(12);
        hero.addView(guideProfile, chipLp);

        guideStatus = text("", 13, ink2());
        guideStatus.setGravity(Gravity.CENTER);
        hero.addView(guideStatus, matchWrap(0, 0, 0, 0));

        // Experimental banner demoted below the hero (design P0):
        // it must not take the first visual slot from the brand hero,
        // but the emulator-lightly-verified labelling stays on home.
        TextView banner = text(getString(R.string.experimental_banner), 13,
                amberText());
        banner.setBackground(Glass.surface(new Glass.Spec(dp(18), dp(1),
                darkMode ? Color.argb(46, 255, 233, 168)
                        : Color.argb(90, 255, 233, 168),
                darkMode ? Color.argb(26, 255, 209, 102)
                        : Color.argb(56, 255, 209, 102),
                darkMode).gloss(darkMode ? 52 : 80, 26)));
        banner.setPadding(dp(16), dp(12), dp(16), dp(12));
        banner.setLineSpacing(0, 1.15f);
        col.addView(banner, matchWrap(0, 0, 0, dp(20)));

        // Suspended-page previews (1.3; expand/collapse header 1.3.1).
        guideSuspendedSection = new LinearLayout(this);
        guideSuspendedSection.setOrientation(LinearLayout.VERTICAL);
        col.addView(guideSuspendedSection, matchWrap(0, 0, 0, 0));

        // Developer convenience card (clipboard hint / recent
        // imports / dev-log + handoff copy), rebuilt by
        // refreshDevSection() whenever Home is shown or resumed.
        guideDevSection = new LinearLayout(this);
        guideDevSection.setOrientation(LinearLayout.VERTICAL);
        col.addView(guideDevSection, matchWrap(0, 0, 0, 0));

        TextView section = text(getString(R.string.guide_section_actions),
                13, ink2());
        section.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        section.setLetterSpacing(0.08f);
        col.addView(section, matchWrap(dp(4), 0, 0, dp(12)));

        // One primary action: open/resume when a site exists, import
        // when empty (empty-state action). The other demotes to ghost
        // in refreshGuide() so a screen never has two cream buttons.
        guideOpenBtn = bigButton("", true);
        guideOpenBtn.setOnClickListener(v -> openSite());
        col.addView(guideOpenBtn, matchWrap(0, 0, 0, dp(12)));

        guideImportBtn = bigButton("⬇  " + getString(R.string.import_file),
                false);
        guideImportBtn.setContentDescription(getString(R.string.import_file));
        guideImportBtn.setOnClickListener(v -> pickImportFile());
        col.addView(guideImportBtn, matchWrap(0, 0, 0, dp(12)));

        // 2x2 ghost grid: folder / profiles / URL / clipboard.
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button folderBtn = bigButton("▦  " + getString(R.string.import_folder),
                false);
        folderBtn.setContentDescription(getString(R.string.import_folder));
        folderBtn.setOnClickListener(v -> pickImportFolder());
        row1.addView(folderBtn, gridLp(false));
        Button profilesBtn = bigButton("⧉  " + getString(R.string.profiles),
                false);
        profilesBtn.setContentDescription(getString(R.string.profiles));
        profilesBtn.setOnClickListener(v -> showProfiles());
        row1.addView(profilesBtn, gridLp(true));
        col.addView(row1, matchWrap(0, 0, 0, dp(12)));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button urlBtn = bigButton("↗  " + getString(R.string.import_url),
                false);
        urlBtn.setContentDescription(getString(R.string.import_url));
        urlBtn.setOnClickListener(v -> showUrlDialog());
        row2.addView(urlBtn, gridLp(false));
        Button clipBtn = bigButton("⎘  " + getString(R.string.import_clipboard),
                false);
        clipBtn.setContentDescription(getString(R.string.import_clipboard));
        clipBtn.setOnClickListener(v -> importFromClipboard());
        row2.addView(clipBtn, gridLp(true));
        col.addView(row2, matchWrap(0, 0, 0, dp(12)));

        Button pasteBtn = bigButton("✎  " + getString(R.string.import_paste),
                false);
        pasteBtn.setContentDescription(getString(R.string.import_paste));
        pasteBtn.setOnClickListener(v -> showPasteDialog());
        col.addView(pasteBtn, matchWrap(0, 0, 0, dp(12)));

        // Curated catalog in-app (mirror-first, offline cache).
        Button catalogBtn = bigButton("⭐  "
                + getString(R.string.catalog_title), false);
        catalogBtn.setContentDescription(
                getString(R.string.catalog_title));
        catalogBtn.setOnClickListener(v -> showCatalog());
        col.addView(catalogBtn, matchWrap(0, 0, 0, dp(12)));

        // 官方仓库链接（首页可见，不藏设置里）：主仓库/精选仓库/
        // 安装页/国内镜像，系统浏览器打开。
        TextView repoTitle = text(getString(R.string.repo_links_title),
                13, ink2());
        repoTitle.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        col.addView(repoTitle, matchWrap(dp(4), dp(4), 0, dp(8)));
        LinearLayout repoRow1 = new LinearLayout(this);
        repoRow1.setOrientation(LinearLayout.HORIZONTAL);
        Button repoBtn = bigButton("⌂  "
                + getString(R.string.link_github_repo), false);
        repoBtn.setOnClickListener(v ->
                openExternalUrl(UpdateCheck.REPO_URL));
        repoRow1.addView(repoBtn, gridLp(false));
        Button gamesBtn = bigButton("⭐  "
                + getString(R.string.link_games_repo), false);
        gamesBtn.setOnClickListener(v ->
                openExternalUrl(UpdateCheck.GAMES_REPO_URL));
        repoRow1.addView(gamesBtn, gridLp(true));
        col.addView(repoRow1, matchWrap(0, 0, 0, dp(12)));
        LinearLayout repoRow2 = new LinearLayout(this);
        repoRow2.setOrientation(LinearLayout.HORIZONTAL);
        Button installBtn = bigButton("⬇  "
                + getString(R.string.link_install_page), false);
        installBtn.setOnClickListener(v ->
                openExternalUrl(UpdateCheck.INSTALL_PAGE_URL));
        repoRow2.addView(installBtn, gridLp(false));
        Button mirrorBtn = bigButton("◎  "
                + getString(R.string.link_mirror_repo_short), false);
        mirrorBtn.setOnClickListener(v ->
                openExternalUrl(UpdateCheck.MIRROR_README_URL));
        repoRow2.addView(mirrorBtn, gridLp(true));
        col.addView(repoRow2, matchWrap(0, 0, 0, dp(12)));

        // 1.5 experimental LAN multiplayer entry (also in Settings).
        Button lanBtn = bigButton("◎  "
                + getString(R.string.lan_settings), false);
        lanBtn.setContentDescription(
                getString(R.string.lan_settings));
        lanBtn.setOnClickListener(v -> showLanPanel());
        col.addView(lanBtn, matchWrap(0, 0, 0, dp(12)));

        // 1.6 DevPush receiver entry (also in Settings).
        Button devPushBtn = bigButton("⇩  "
                + getString(R.string.devpush_settings), false);
        devPushBtn.setContentDescription(
                getString(R.string.devpush_settings));
        devPushBtn.setOnClickListener(v -> showDevPushPanel());
        col.addView(devPushBtn, matchWrap(0, 0, 0, dp(8)));

        // Minimize demoted to a footer text button.
        guideMinBtn = new Button(this);
        guideMinBtn.setText(getString(R.string.guide_minimize));
        guideMinBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        guideMinBtn.setTextColor(ink2());
        guideMinBtn.setAllCaps(false);
        guideMinBtn.setBackgroundColor(Color.TRANSPARENT);
        guideMinBtn.setMinHeight(dp(48));
        guideMinBtn.setOnClickListener(v -> minimizeApp());
        installPressScale(guideMinBtn);
        col.addView(guideMinBtn, matchWrap(0, 0, 0, 0));
        return scroll;
    }

    private LinearLayout.LayoutParams gridLp(boolean second) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (second) lp.leftMargin = dp(12);
        return lp;
    }

    // ------------------------------------------------- 1.4 screen-fit

    /**
     * Storage model (spec section 4): mode + allowIntrusion +
     * dockAutoFade per profile; four-side tuning + dock offset per
     * profile x orientation. A new profile has no keys, so it starts
     * from the global defaults (safe mode, zero tuning) and never
     * inherits another profile's immersive mode.
     */
    private String screenProfilePrefix() {
        return "screen_profile_" + Profiles.sanitize(current.id) + "_";
    }

    private String screenOrientPrefix() {
        return screenProfilePrefix()
                + (screenLandscape ? "land_" : "port_");
    }

    private boolean isLandscapeConfig() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Load persisted screen-fit settings for profile+orientation. */
    private void loadScreenFit() {
        loadScreenFit(getResources().getConfiguration());
    }

    private void loadScreenFit(Configuration config) {
        screenLandscape = config.orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        String pp = screenProfilePrefix();
        String op = screenOrientPrefix();
        ScreenFit.Settings cfg = new ScreenFit.Settings();
        cfg.mode = prefInt(pp + "mode", ScreenFit.MODE_SAFE);
        cfg.allowIntrusion = prefBool(pp + "allow_intrusion",
                false);
        cfg.dockAutoFade = prefBool(pp + "dock_auto_fade", true);
        cfg.padLeftDp = prefInt(op + "pad_left", 0);
        cfg.padTopDp = prefInt(op + "pad_top", 0);
        cfg.padRightDp = prefInt(op + "pad_right", 0);
        cfg.padBottomDp = prefInt(op + "pad_bottom", 0);
        cfg.dockEdgeDp = prefInt(op + "dock_edge",
                ScreenFit.DEFAULT_DOCK_EDGE_DP);
        screenFit = cfg.sanitized();
    }

    private void saveScreenFit() {
        String pp = screenProfilePrefix();
        String op = screenOrientPrefix();
        prefs.edit()
                .putInt(pp + "mode", screenFit.mode)
                .putBoolean(pp + "allow_intrusion",
                        screenFit.allowIntrusion)
                .putBoolean(pp + "dock_auto_fade",
                        screenFit.dockAutoFade)
                .putInt(op + "pad_left", screenFit.padLeftDp)
                .putInt(op + "pad_top", screenFit.padTopDp)
                .putInt(op + "pad_right", screenFit.padRightDp)
                .putInt(op + "pad_bottom", screenFit.padBottomDp)
                .putInt(op + "dock_edge", screenFit.dockEdgeDp)
                .apply();
    }

    /** Dock side/height memory, also per profile x orientation
     *  (falls back to the pre-1.4 global keys once). */
    private boolean dockLeftPref() {
        String key = screenOrientPrefix() + "dock_left";
        if (prefs.contains(key)) return prefBool(key, false);
        return prefBool("dockLeft", false);
    }

    private float dockYPref() {
        String key = screenOrientPrefix() + "dock_y";
        if (prefs.contains(key)) return prefFloat(key, 0.68f);
        return prefFloat("dockY", 0.68f);
    }

    /** Delete every screen-fit key of a profile (spec section 4.3). */
    private void deleteScreenFitForProfile(String profileId) {
        String prefix = "screen_profile_"
                + Profiles.sanitize(profileId) + "_";
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(prefix)) editor.remove(key);
        }
        editor.apply();
    }

    /**
     * Apply the display mode to the system bars （刘海/挖孔/手势条）:
     * safe = both bars, immersive = hide both (edge swipe reveals
     * transiently), full-status = status only. Content may draw into
     * the cutout area in every mode (padding/CSS vars keep real
     * content out of it where the mode requires).
     */
    private void applyDisplayMode() {
        try {
            android.view.Window window = getWindow();
            if (window == null) return;
            WindowManager.LayoutParams attrs = window.getAttributes();
            if (Build.VERSION.SDK_INT >= 30) {
                attrs.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams
                                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            } else {
                attrs.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams
                                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            window.setAttributes(attrs);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
                window.setNavigationBarContrastEnforced(false);
            }
            boolean immersiveMode = customView != null
                    || screenFit.mode == ScreenFit.MODE_IMMERSIVE;
            // Keyboard up in immersive: status bar returns briefly
            // so the user is not lost; it hides again with the IME.
            boolean immersive = immersiveMode && rawImeBottom == 0;
            boolean hideNav = immersiveMode
                    || screenFit.mode == ScreenFit.MODE_FULL_STATUS;
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                android.view.WindowInsetsController c =
                        window.getInsetsController();
                if (c != null) {
                    c.setSystemBarsBehavior(android.view
                            .WindowInsetsController
                            .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    if (immersive) {
                        c.hide(android.view.WindowInsets.Type.statusBars());
                    } else {
                        c.show(android.view.WindowInsets.Type.statusBars());
                    }
                    if (hideNav) {
                        c.hide(android.view.WindowInsets.Type
                                .navigationBars());
                    } else {
                        c.show(android.view.WindowInsets.Type
                                .navigationBars());
                    }
                }
            } else {
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (immersive) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN;
                if (hideNav) {
                    flags |= View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
                }
                if (!darkMode) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                window.getDecorView().setSystemUiVisibility(flags);
            }
            applyBarAppearance();
        } catch (Throwable e) {
            log("applyDisplayMode failed " + e.getClass().getSimpleName());
        }
        if (root != null) root.requestApplyInsets();
    }

    /** Status/nav icon contrast: page theme-color wins while a page
     *  is showing, otherwise the shell light/dark mode decides. */
    private void applyBarAppearance() {
        try {
            if (Build.VERSION.SDK_INT < 30 || getWindow() == null) return;
            android.view.WindowInsetsController c =
                    getWindow().getInsetsController();
            if (c == null) return;
            boolean lightBars;
            if (!isHomeVisible() && lastThemeColor != null) {
                lightBars = luminance(lastThemeColor) > 0.6f;
            } else if (!isHomeVisible() && screenFit.mode
                    == ScreenFit.MODE_FULL_STATUS) {
                // Dark scrim behind the status bar: white icons.
                lightBars = false;
            } else {
                lightBars = !darkMode;
            }
            int mask = android.view.WindowInsetsController
                    .APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController
                    .APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(lightBars ? mask : 0, mask);
            if (!isHomeVisible() && lastThemeColor != null
                    && screenFit.mode != ScreenFit.MODE_IMMERSIVE) {
                getWindow().setStatusBarColor(lastThemeColor);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // Sticky immersive (API 28-29) and transient bar reveals need
        // the mode re-asserted when focus returns (dialogs, pickers).
        if (hasFocus) applyDisplayMode();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean newDark = (newConfig.uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (newDark != darkMode) {
            darkMode = newDark;
            log("uiMode -> " + (darkMode ? "dark" : "light"));
            if (root != null) {
                root.setBackgroundResource(R.drawable.bg_gradient);
                // Rebuild native chrome in the new palette; the
                // WebView/page itself is untouched.
                if (guide != null) {
                    int index = root.indexOfChild(guide);
                    root.removeView(guide);
                    guide = buildGuide();
                    root.addView(guide,
                            Math.max(0, Math.min(index,
                                    root.getChildCount())),
                            new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                    suspendedSignature = "";
                }
                if (dockPanel != null) {
                    root.removeView(dockPanel);
                    dockPanel = null;
                    dockBackdrop = null;
                    dockGlassOverlay = null;
                    dockExpanded = false;
                }
                releaseDockBackdrop();
                refreshGuide();
                applyDockMode();
                positionDock();
            }
        }
        // Rotation / fold-unfold / split-screen / density change:
        // configChanges keeps the activity (and page) alive; reflow
        // everything from fresh insets instead of recreating.
        log("config changed " + newConfig.screenWidthDp + "x"
                + newConfig.screenHeightDp + "dp widthClass="
                + ScreenFit.widthClass(newConfig.screenWidthDp));
        boolean wasLandscape = screenLandscape;
        loadScreenFit(newConfig);
        if (wasLandscape != screenLandscape) {
            log("screen-fit orientation -> "
                    + (screenLandscape ? "landscape" : "portrait"));
        }
        if (screenDialog != null && screenDialog.isShowing()
                && screenDialogRefresh != null) {
            screenDialogRefresh.run();
        }
        applyDisplayMode();
        if (root != null) {
            root.requestApplyInsets();
            root.post(() -> {
                applyScreenFitLayout();
                positionDock();
            });
        }
    }

    /** Split-screen / multi-window resizes do not always arrive as a
     *  configuration change first; watch the root size directly. */
    private void installRootLayoutWatch() {
        root.addOnLayoutChangeListener((v, l, t, r, b,
                                        ol, ot, orr, ob) -> {
            int w = r - l, h = b - t;
            if (w == lastRootW && h == lastRootH) return;
            boolean first = lastRootW == 0 && lastRootH == 0;
            lastRootW = w;
            lastRootH = h;
            if (first) return;
            applyScreenFitLayout();
            positionDock();
        });
    }

    /**
     * WindowInsets, full 1.4 treatment: statusBars / navigationBars /
     * displayCutout / systemGestures / IME are tracked separately
     * (API 30+ types; API 28-29 falls back to system-window + cutout
     * safe insets) plus rounded-corner radius (API 31+). The pure
     * ScreenFit policy turns them into WebView margins, native safe
     * area and page CSS variables for the current display mode.
     * Transiently revealed bars in immersive mode report through
     * getInsetsIgnoringVisibility on the *other* types only — bar
     * types are read with visibility applied, and ScreenFit ignores
     * hidden-bar sizes by mode, so an edge-swipe reveal never makes
     * the page jump.
     */
    private void installWindowInsets() {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets st = insets.getInsets(
                        android.view.WindowInsets.Type.statusBars());
                android.graphics.Insets nv = insets.getInsets(
                        android.view.WindowInsets.Type.navigationBars());
                android.graphics.Insets co = insets.getInsets(
                        android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ge = insets.getInsets(
                        android.view.WindowInsets.Type.systemGestures());
                android.graphics.Insets ime = insets.getInsets(
                        android.view.WindowInsets.Type.ime());
                // Bar sizes ignoring visibility, so switching modes
                // can pad correctly before the show animation ends.
                android.graphics.Insets stAll = insets
                        .getInsetsIgnoringVisibility(
                                android.view.WindowInsets.Type.statusBars());
                android.graphics.Insets nvAll = insets
                        .getInsetsIgnoringVisibility(
                                android.view.WindowInsets.Type
                                        .navigationBars());
                rawStatus = new ScreenFit.Insets(
                        Math.max(st.left, stAll.left),
                        Math.max(st.top, stAll.top),
                        Math.max(st.right, stAll.right),
                        Math.max(st.bottom, stAll.bottom));
                rawNav = new ScreenFit.Insets(
                        Math.max(nv.left, nvAll.left),
                        Math.max(nv.top, nvAll.top),
                        Math.max(nv.right, nvAll.right),
                        Math.max(nv.bottom, nvAll.bottom));
                rawCutout = new ScreenFit.Insets(
                        co.left, co.top, co.right, co.bottom);
                rawGesture = new ScreenFit.Insets(
                        ge.left, ge.top, ge.right, ge.bottom);
                rawImeBottom = ime.bottom;
                if (Build.VERSION.SDK_INT >= 31) {
                    int radius = 0;
                    int[] corners = {
                            android.view.RoundedCorner.POSITION_TOP_LEFT,
                            android.view.RoundedCorner.POSITION_TOP_RIGHT,
                            android.view.RoundedCorner
                                    .POSITION_BOTTOM_LEFT,
                            android.view.RoundedCorner
                                    .POSITION_BOTTOM_RIGHT};
                    for (int pos : corners) {
                        android.view.RoundedCorner rc =
                                insets.getRoundedCorner(pos);
                        if (rc != null) {
                            radius = Math.max(radius, rc.getRadius());
                        }
                    }
                    cornerRadiusPx = radius;
                }
            } else {
                // API 28-29: system-window insets already exclude
                // hidden bars; cutout safe insets come separately.
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                int left = insets.getSystemWindowInsetLeft();
                int right = insets.getSystemWindowInsetRight();
                int coL = 0, coT = 0, coR = 0, coB = 0;
                if (insets.getDisplayCutout() != null) {
                    android.view.DisplayCutout cutout =
                            insets.getDisplayCutout();
                    coL = cutout.getSafeInsetLeft();
                    coT = cutout.getSafeInsetTop();
                    coR = cutout.getSafeInsetRight();
                    coB = cutout.getSafeInsetBottom();
                }
                rawCutout = new ScreenFit.Insets(coL, coT, coR, coB);
                // Attribute the top inset to the status bar and the
                // rest to navigation; ScreenFit max()es with cutout.
                rawStatus = new ScreenFit.Insets(0, top, 0, 0);
                rawNav = new ScreenFit.Insets(left, 0, right, bottom);
                rawGesture = ScreenFit.Insets.ZERO;
                // Window resizes for the keyboard pre-API-30.
                rawImeBottom = 0;
            }
            boolean imeVisible = rawImeBottom > 0;
            if (imeVisible != lastImeVisible) {
                lastImeVisible = imeVisible;
                applyDisplayMode();
            }
            applyScreenFitLayout();
            return insets;
        });
        root.requestApplyInsets();
    }

    /**
     * Recompute and apply the whole screen-fit layout from the latest
     * raw insets + settings: WebView margins, guide padding, progress
     * offset, dock/panel/edge-strip placement and page CSS variables.
     * Safe to call before the WebView/dock panel exist (lazy build).
     */
    private void applyScreenFitLayout() {
        float density = getResources().getDisplayMetrics().density;
        screenResult = ScreenFit.compute(screenFit, rawStatus, rawNav,
                rawCutout, rawGesture, rawImeBottom, density);
        ScreenFit.Insets safe = screenResult.nativeSafePx;
        insetLeft = safe.left;
        insetTop = safe.top;
        insetRight = safe.right;
        insetBottom = safe.bottom;
        hingeBand = ScreenFit.hingeBandPx(root.getWidth(),
                root.getHeight(), density, hingeSensorPresent);
        if (statusScrim != null) {
            boolean showScrim = screenFit.mode
                    == ScreenFit.MODE_FULL_STATUS && customView == null;
            statusScrim.setVisibility(showScrim
                    ? View.VISIBLE : View.GONE);
            if (showScrim) {
                FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams)
                        statusScrim.getLayoutParams();
                int h = Math.max(dp(48), rawStatus.top + dp(28));
                if (sl.height != h) {
                    sl.height = h;
                    statusScrim.setLayoutParams(sl);
                }
            }
        }
        if (exitImmersiveBtn != null) {
            exitImmersiveBtn.setVisibility(
                    screenFit.mode == ScreenFit.MODE_IMMERSIVE
                            ? View.VISIBLE : View.GONE);
        }
        if (web != null) {
            FrameLayout.LayoutParams wl =
                    (FrameLayout.LayoutParams) web.getLayoutParams();
            ScreenFit.Insets pad = ScreenFit.clampPadsForMinContent(
                    screenResult.webPadPx, root.getWidth(),
                    root.getHeight(), density);
            if (wl.leftMargin != pad.left || wl.topMargin != pad.top
                    || wl.rightMargin != pad.right
                    || wl.bottomMargin != pad.bottom) {
                wl.leftMargin = pad.left;
                wl.topMargin = pad.top;
                wl.rightMargin = pad.right;
                wl.bottomMargin = pad.bottom;
                web.setLayoutParams(wl);
            }
        }
        if (progress != null) {
            FrameLayout.LayoutParams pl =
                    (FrameLayout.LayoutParams) progress.getLayoutParams();
            int top = screenResult.webPadPx.top;
            if (pl.topMargin != top
                    || pl.leftMargin != screenResult.webPadPx.left
                    || pl.rightMargin != screenResult.webPadPx.right) {
                pl.topMargin = top;
                pl.leftMargin = screenResult.webPadPx.left;
                pl.rightMargin = screenResult.webPadPx.right;
                progress.setLayoutParams(pl);
            }
        }
        applyGuidePadding();
        positionEdgeStrip();
        if (dockHandle != null && root.getWidth() > 0) positionDock();
        pushSafeAreaToPage(false);
    }

    private void applyGuidePadding() {
        if (guideCol == null) return;
        int widthDp = root != null && root.getWidth() > 0
                ? Math.round(root.getWidth()
                        / getResources().getDisplayMetrics().density)
                : getResources().getConfiguration().screenWidthDp;
        int side = dp(ScreenFit.guideSidePaddingDp(widthDp));
        // Guide is native UI: always inside the native safe area,
        // plus positive user margins, in every display mode.
        // Negative (intrusion) tuning applies to page content only,
        // never to native key controls.
        int padL = side + insetLeft
                + dp(Math.max(0, screenFit.padLeftDp));
        int padR = side + insetRight
                + dp(Math.max(0, screenFit.padRightDp));
        if (hingeBand != null && hingeBand[0] > 0
                && root != null && root.getWidth() > 0) {
            // Vertical hinge: keep the whole guide column (key
            // controls included) in the left pane, clear of the
            // hinge keep-out band.
            padL = dp(20) + insetLeft
                    + dp(Math.max(0, screenFit.padLeftDp));
            padR = Math.max(padR, root.getWidth() - hingeBand[0]
                    + dp(20));
        }
        guideCol.setPadding(padL,
                dp(24) + insetTop
                        + dp(Math.max(0, screenFit.padTopDp)),
                padR,
                dp(24) + insetBottom
                        + dp(Math.max(0, screenFit.padBottomDp)));
    }

    /** Edge-reveal strip follows the dock side, centred on the
     *  handle (handle Y +/- 90dp, 12dp wide) so it eats as little
     *  edge scrolling as possible, and stays clear of cutout /
     *  navigation / gesture areas. */
    private void positionEdgeStrip() {
        if (edgeStrip == null || root == null) return;
        boolean left = dockLeftPref();
        FrameLayout.LayoutParams ep =
                (FrameLayout.LayoutParams) edgeStrip.getLayoutParams();
        ep.width = dp(ScreenFit.EDGE_STRIP_WIDTH_DP);
        ep.height = dp(ScreenFit.EDGE_STRIP_HALF_HEIGHT_DP * 2);
        ep.gravity = (left ? Gravity.START : Gravity.END)
                | Gravity.TOP;
        ep.leftMargin = left ? insetLeft : 0;
        ep.rightMargin = left ? 0 : insetRight;
        ep.bottomMargin = 0;
        int centreY;
        if (dockHandle != null && root.getHeight() > 0) {
            FrameLayout.LayoutParams hp = (FrameLayout.LayoutParams)
                    dockHandle.getLayoutParams();
            int handleH = dockHandle.getHeight() > 0
                    ? dockHandle.getHeight() : dp(56);
            centreY = hp.topMargin + handleH / 2;
        } else {
            centreY = (int) (root.getHeight() * dockYPref());
        }
        int top = centreY - dp(ScreenFit.EDGE_STRIP_HALF_HEIGHT_DP);
        int maxTop = root.getHeight() - insetBottom - ep.height;
        ep.topMargin = Math.max(insetTop,
                Math.min(top, Math.max(insetTop, maxTop)));
        edgeStrip.setLayoutParams(ep);
    }

    /**
     * Push the current safe-area to the page: CSS variables
     * --shell-safe-* and --stardock-safe-* (CSS px), a
     * data-stardock-display-mode attribute on <html>, and a
     * 'stardock-safe-area' CustomEvent. Pages can also use
     * env(safe-area-inset-*) with viewport-fit=cover (ensured by the
     * injected script); the variables carry the exact remaining
     * inset after native padding, so neither double-pads.
     */
    private void pushSafeAreaToPage(boolean force) {
        if (web == null || screenResult == null) return;
        String key = screenFit.mode + ":" + screenResult.cssLeftDp
                + "," + screenResult.cssTopDp + ","
                + screenResult.cssRightDp + ","
                + screenResult.cssBottomDp;
        if (!force && key.equals(lastCssPushKey)) return;
        lastCssPushKey = key;
        String js = "(function(){try{"
                + "var d={mode:'" + ScreenFit.modeKey(screenFit.mode)
                + "',left:" + screenResult.cssLeftDp
                + ",top:" + screenResult.cssTopDp
                + ",right:" + screenResult.cssRightDp
                + ",bottom:" + screenResult.cssBottomDp + "};"
                + "window.__stardockSafeArea=d;"
                + "var st=document.getElementById('stardock-safe-vars');"
                + "if(!st){st=document.createElement('style');"
                + "st.id='stardock-safe-vars';"
                + "(document.head||document.documentElement)"
                + ".appendChild(st);}"
                + "st.textContent=':root{"
                + "--shell-safe-left:'+d.left+'px;"
                + "--shell-safe-top:'+d.top+'px;"
                + "--shell-safe-right:'+d.right+'px;"
                + "--shell-safe-bottom:'+d.bottom+'px;"
                + "--stardock-safe-left:'+d.left+'px;"
                + "--stardock-safe-top:'+d.top+'px;"
                + "--stardock-safe-right:'+d.right+'px;"
                + "--stardock-safe-bottom:'+d.bottom+'px;}';"
                + "if(document.documentElement){"
                + "document.documentElement.dataset"
                + ".stardockDisplayMode=d.mode;}"
                + "window.dispatchEvent(new CustomEvent("
                + "'stardock-safe-area',{detail:d}));"
                + "}catch(e){}})();";
        try {
            web.evaluateJavascript(js, null);
        } catch (Throwable ignored) {
        }
    }

    private void refreshGuide() {
        boolean empty = current.entry == null;
        boolean wasVisible = guide.getVisibility() == View.VISIBLE;
        boolean show = empty || homeShown;
        guide.setVisibility(show ? View.VISIBLE : View.GONE);
        if (guideOpenBtn != null) {
            guideOpenBtn.setVisibility(empty ? View.GONE : View.VISIBLE);
            if (guideImportBtn != null) {
                // Exactly one cream primary: import when empty,
                // open/resume otherwise (import demotes to ghost).
                styleBigButton(guideImportBtn, empty);
            }
            // 1.2.2: home distinguishes a suspended page, a saved last
            // page (cold start), and a plain open (after direct exit).
            if (!empty) {
                String last = prefString(lastUrlKey(), null);
                boolean hasLast = !pageClosed && (isRestorable(last)
                        || (web != null && isRestorable(web.getUrl())));
                String label = isSuspended()
                        ? getString(R.string.guide_resume_suspended)
                        : hasLast
                        ? getString(R.string.guide_continue_last)
                        : getString(R.string.guide_open_site);
                guideOpenBtn.setText((isSuspended() ? "⏸  " : "▶  ") + label);
                guideOpenBtn.setContentDescription(label);
            }
        }
        guideProfile.setText(getString(R.string.current_profile, displayName(current)));
        if (guideStatus != null) {
            if (empty) {
                guideStatus.setText(R.string.guide_empty_hint);
            } else if (isSuspended()) {
                guideStatus.setText(getString(R.string.guide_suspended_hint,
                        current.entry));
            } else if (!pageClosed
                    && isRestorable(prefString(lastUrlKey(), null))
                    && (web == null || !isRestorable(web.getUrl()))) {
                guideStatus.setText(R.string.guide_last_page_hint);
            } else {
                guideStatus.setText(getString(R.string.guide_site_ready,
                        current.entry));
            }
        }
        updateDockButtons();
        if (show) {
            refreshSuspendedSection();
            refreshDevSection();
            // Home uses the shell theme bars, not the page theme-color:
            // transparent bar over the guide gradient + shell contrast.
            try {
                getWindow().setStatusBarColor(Color.TRANSPARENT);
                applyBarAppearance();
            } catch (Throwable ignored) {
            }
        }
        if (show && !wasVisible) {
            // Page transition: fade in + rise (respecting system
            // animation settings and the perf budget).
            if (decorAnimationsEnabled()) {
                guide.setAlpha(0f);
                guide.setTranslationY(dp(8));
                guide.animate().alpha(1f).translationY(0f)
                        .setDuration(320)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else {
                guide.setAlpha(1f);
                guide.setTranslationY(0f);
            }
            startStarBreathing();
        } else if (!show) {
            starBreathing = false;
            if (guideStar != null) guideStar.animate().cancel();
        }
    }

    /** Gentle star breathing (scale + glow alpha), guide page only. */
    private void startStarBreathing() {
        if (guideStar == null || starBreathing
                || !decorAnimationsEnabled()) return;
        starBreathing = true;
        breatheStar(true);
    }

    private void breatheStar(final boolean up) {
        if (!starBreathing || guideStar == null
                || guide.getVisibility() != View.VISIBLE) {
            starBreathing = false;
            return;
        }
        guideStar.animate()
                .scaleX(up ? 1.03f : 1f)
                .scaleY(up ? 1.03f : 1f)
                .alpha(up ? 1f : 0.92f)
                .setDuration(1600)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> breatheStar(!up))
                .start();
    }

    // ------------------------------------- developer convenience (Home)

    private java.util.List<DevConvenience.RecentImport>
            recentImports() {
        return DevConvenience.decodeRecent(
                prefs.getString(KEY_RECENT_IMPORTS, ""));
    }

    private void recordRecentImport(Profiles.Profile target,
                                    String source,
                                    Importer.Result r) {
        try {
            DevConvenience.RecentImport item =
                    new DevConvenience.RecentImport();
            item.profileId = target.id;
            item.name = r != null && r.manifest != null
                    && r.manifest.name != null
                    ? r.manifest.name : displayName(target);
            item.source = source;
            item.atMillis = System.currentTimeMillis();
            prefs.edit().putString(KEY_RECENT_IMPORTS,
                    DevConvenience.encodeRecent(
                            DevConvenience.pushRecent(
                                    recentImports(), item)))
                    .apply();
            devSectionSignature = "";
        } catch (Throwable ignored) {
            // Convenience only: never fail an import over this.
        }
    }

    private String devSourceLabel(String source) {
        switch (DevConvenience.sanitizeSource(source)) {
            case "clipboard":
                return getString(R.string.dev_source_clipboard);
            case "paste":
                return getString(R.string.dev_source_paste);
            case "url":
            case "deeplink":
                return getString(R.string.dev_source_url);
            case "folder":
                return getString(R.string.dev_source_folder);
            case "file":
            case "single":
            case "external":
            case "share":
                return getString(R.string.dev_source_file);
            default:
                return getString(R.string.dev_source_other);
        }
    }

    private String appVersionName() {
        try {
            return getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** Standardised dev-log report (handoff block + log tail). */
    private String devReportText() {
        return DevConvenience.buildDevReport("Android",
                appVersionName(), displayName(current),
                current.entry, recentImports(), readLog());
    }

    private void copyText(String label, String text, int toastRes) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) {
                throw new IllegalStateException("no clipboard");
            }
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(this, toastRes, Toast.LENGTH_LONG).show();
        } catch (Throwable e) {
            log("copy failed " + e.getClass().getSimpleName());
            Toast.makeText(this, R.string.copy_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void shareDevReport() {
        // Read the log off the UI thread, share on it.
        Thread reader = new Thread(() -> {
            String report = devReportText();
            runOnUiThread(() -> {
                if (destroyed) return;
                try {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT,
                            getString(R.string.dev_log_share));
                    send.putExtra(Intent.EXTRA_TEXT, report);
                    startActivity(Intent.createChooser(send,
                            getString(R.string.dev_log_share)));
                    log("dev report shared");
                } catch (Throwable e) {
                    log("dev report share failed");
                    Toast.makeText(this, R.string.share_failed,
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "stardock-dev-report");
        reader.setDaemon(true);
        reader.start();
    }

    private void copyDevReport() {
        Thread reader = new Thread(() -> {
            String report = devReportText();
            runOnUiThread(() -> {
                if (!destroyed) {
                    copyText("StarDock dev log", report,
                            R.string.dev_log_copied);
                    log("dev report copied");
                }
            });
        }, "stardock-dev-report");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Home developer card: clipboard HTML/link hint (one-tap into
     * the normal confirmed import flow — never a silent import),
     * recent imports one-tap reopen, dev-log copy/share back to an
     * AI, and a copyable handoff instruction for the next tool.
     * Rebuilt only when its inputs change (signature check), so
     * refreshGuide() stays cheap.
     */
    private void refreshDevSection() {
        if (guideDevSection == null || prefs == null) return;
        DevConvenience.ClipHint hint =
                new DevConvenience.ClipHint();
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0)
                        .coerceToText(this);
                if (cs != null) {
                    hint = DevConvenience.classifyClipboard(
                            cs.toString());
                }
            }
        } catch (Throwable ignored) {
            // Clipboard unreadable: no hint, manual entries remain.
        }
        boolean hintVisible = hint.kind != DevConvenience.CLIP_NONE
                && !hint.fingerprint.equals(
                prefs.getString(KEY_CLIP_IGNORED, ""));
        java.util.List<DevConvenience.RecentImport> recent =
                recentImports();
        StringBuilder sig = new StringBuilder();
        sig.append(hintVisible ? hint.fingerprint : "-")
                .append('|').append(current.id);
        for (DevConvenience.RecentImport r : recent) {
            sig.append('|').append(r.profileId).append(':')
                    .append(r.atMillis);
        }
        if (sig.toString().equals(devSectionSignature)) return;
        devSectionSignature = sig.toString();
        guideDevSection.removeAllViews();

        TextView section = text(getString(R.string.dev_section),
                13, ink2());
        section.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        section.setLetterSpacing(0.08f);
        guideDevSection.addView(section,
                matchWrap(dp(4), 0, 0, dp(12)));

        if (hintVisible) {
            String message = hint.kind == DevConvenience.CLIP_URL
                    ? getString(R.string.dev_clip_url, hint.title)
                    : getString(R.string.dev_clip_html,
                    hint.title.isEmpty() ? ""
                            : getString(R.string.dev_clip_title_suffix,
                            hint.title));
            TextView hintText = text(message, 14, ink());
            hintText.setLineSpacing(0, 1.2f);
            guideDevSection.addView(hintText,
                    matchWrap(dp(4), 0, dp(4), dp(8)));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button importBtn = bigButton("⎘  "
                    + getString(R.string.dev_clip_import), true);
            importBtn.setContentDescription(
                    getString(R.string.dev_clip_import));
            final int hintKind = hint.kind;
            importBtn.setOnClickListener(v -> {
                log("clipboard hint accepted kind=" + hintKind);
                importFromClipboard();
            });
            row.addView(importBtn, gridLp(false));
            final String fingerprint = hint.fingerprint;
            Button ignoreBtn = bigButton(
                    getString(R.string.dev_clip_ignore), false);
            ignoreBtn.setContentDescription(
                    getString(R.string.dev_clip_ignore));
            ignoreBtn.setOnClickListener(v -> {
                prefs.edit().putString(KEY_CLIP_IGNORED,
                        fingerprint).apply();
                devSectionSignature = "";
                refreshDevSection();
            });
            row.addView(ignoreBtn, gridLp(true));
            guideDevSection.addView(row, matchWrap(0, 0, 0, dp(12)));
        }

        if (!recent.isEmpty()) {
            TextView recentTitle = text(
                    getString(R.string.dev_recent_title), 13, ink2());
            guideDevSection.addView(recentTitle,
                    matchWrap(dp(4), 0, 0, dp(8)));
            int shown = 0;
            for (DevConvenience.RecentImport r : recent) {
                final Profiles.Profile target =
                        profiles.byId(r.profileId);
                if (target == null || target.entry == null) continue;
                String label = getString(R.string.dev_recent_item,
                        r.name.isEmpty() ? displayName(target)
                                : r.name)
                        + " · " + devSourceLabel(r.source);
                Button reopen = bigButton(label, false);
                reopen.setContentDescription(label);
                reopen.setOnClickListener(v -> {
                    log("recent import reopen "
                            + DevConvenience.sanitizeSource(r.source));
                    if (target.id.equals(current.id)) {
                        openSite();
                    } else {
                        switchProfile(target);
                    }
                });
                guideDevSection.addView(reopen,
                        matchWrap(0, 0, 0, dp(12)));
                if (++shown >= 3) break;
            }
        }

        LinearLayout logRow = new LinearLayout(this);
        logRow.setOrientation(LinearLayout.HORIZONTAL);
        Button copyLog = bigButton("☰  "
                + getString(R.string.dev_log_copy), false);
        copyLog.setContentDescription(
                getString(R.string.dev_log_copy));
        copyLog.setOnClickListener(v -> copyDevReport());
        logRow.addView(copyLog, gridLp(false));
        Button shareLog = bigButton("↗  "
                + getString(R.string.dev_log_share), false);
        shareLog.setContentDescription(
                getString(R.string.dev_log_share));
        shareLog.setOnClickListener(v -> shareDevReport());
        logRow.addView(shareLog, gridLp(true));
        guideDevSection.addView(logRow, matchWrap(0, 0, 0, dp(12)));

        Button handoff = bigButton("⇪  "
                + getString(R.string.dev_handoff_copy), false);
        handoff.setContentDescription(
                getString(R.string.dev_handoff_copy));
        handoff.setOnClickListener(v -> {
            copyText("StarDock handoff",
                    DevConvenience.buildHandoffInstruction(
                            "Android", appVersionName(),
                            displayName(current), current.entry,
                            recentImports()),
                    R.string.dev_handoff_copied);
            log("handoff instruction copied");
        });
        guideDevSection.addView(handoff, matchWrap(0, 0, 0, dp(20)));
    }

    private String displayName(Profiles.Profile p) {
        if (p.name != null && !p.name.isEmpty()) return p.name;
        if (Profiles.DEFAULT_ID.equals(p.id)) return getString(R.string.profile_default_name);
        return getString(R.string.profile_unnamed, profiles.list.indexOf(p) + 1);
    }

    // ----------------------------------------------------------------- dock

    // Dock geometry: 184dp panel (design P0), 48dp rows, 6dp gaps.
    private static final int DOCK_PANEL_W = 184;
    private static final int DOCK_ROW_GAP = 6;
    private static final int DOCK_ROWS = 7;

    /** Row height grows with font scale (capped) so labels are not
     *  truncated at fontScale 1.3; the panel scrolls if needed. */
    private int dockRowHeight() {
        float scale = Math.min(1.3f,
                getResources().getConfiguration().fontScale);
        return dp(Math.round(48 * Math.max(1f, scale)));
    }

    private int dockVisibleRows() {
        return DOCK_ROWS + (screenFit.mode == ScreenFit.MODE_IMMERSIVE
                ? 1 : 0);
    }

    private int dockPanelHeight() {
        int rows = dockVisibleRows();
        return dp(16) + rows * dockRowHeight()
                + (rows - 1) * dp(DOCK_ROW_GAP);
    }

    /** Panel height clamped to the safe area (landscape overflow fix:
     *  the old 376dp panel exceeded landscape height and the last
     *  row was unreachable; content now scrolls inside). */
    private int dockPanelClampedHeight() {
        int available = root.getHeight() - insetTop - insetBottom - dp(16); // native safe area
        if (available <= 0) return dockPanelHeight();
        return Math.min(dockPanelHeight(), Math.max(dp(160), available));
    }

    private void buildDock() {
        // Edge strip to reveal a fully hidden dock: a 12dp-wide
        // band at handle Y +/- 90dp instead of a full-height wall
        // — the old strip ate
        // edge taps/scroll starts and fought the system back gesture
        // along the whole right edge. Reveal by tapping the band or
        // swiping inward from it; vertical scrolls pass through
        // (movement mostly vertical = not a reveal).
        edgeStrip = new View(this);
        edgeStrip.setBackgroundColor(Color.TRANSPARENT);
        edgeStrip.setContentDescription(
                getString(R.string.dock_expand_desc));
        // TalkBack / keyboard path: the strip is a real clickable,
        // focusable control, not only a touch band.
        edgeStrip.setClickable(true);
        edgeStrip.setFocusable(true);
        edgeStrip.setOnClickListener(v -> {
            if (dockHandle != null) dockHandle.setAlpha(1f);
            haptic(v, HapticFeedbackConstants.CLOCK_TICK);
            setDockExpanded(true);
        });
        FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(
                dp(ScreenFit.EDGE_STRIP_WIDTH_DP),
                dp(ScreenFit.EDGE_STRIP_HALF_HEIGHT_DP * 2));
        ep.gravity = Gravity.END | Gravity.TOP;
        root.addView(edgeStrip, ep);
        edgeStrip.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private long downAt;
            private boolean revealed;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        downAt = e.getEventTime();
                        revealed = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        // Inward depends on the parked side: a
                        // left-parked dock reveals rightward.
                        float dy = e.getRawY() - downY;
                        if (!revealed && ScreenFit.edgeReveal(
                                dockLeftPref(), downX, e.getRawX(),
                                dy, dp(ScreenFit
                                        .EDGE_REVEAL_TRAVEL_DP))) {
                            revealed = true;
                            dockHandle.setAlpha(1f);
                            haptic(v, HapticFeedbackConstants.CLOCK_TICK);
                            setDockExpanded(true);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        float moved = Math.abs(e.getRawX() - downX)
                                + Math.abs(e.getRawY() - downY);
                        if (!revealed && moved < dp(10)
                                && e.getEventTime() - downAt < 350) {
                            // Route taps through performClick so
                            // touch and TalkBack share one path.
                            v.performClick();
                        }
                        return true;
                    }
                    default:
                        return true;
                }
            }
        });

        // Floating glass dock. Layer stack (bottom -> top):
        //   1. dockBackdrop — API 31+: snapshot of what is behind the
        //      panel, RenderEffect-blurred + saturation-boosted (real
        //      backdrop blur, refreshed on every expand);
        //      API 28-30: empty, the translucent fill below is the
        //      documented degradation.
        //   2. glass overlay — translucent tint + specular sheen
        //      + gradient rim (Glass.java), following the system mode
        //      (1.2.1): navy glass + white labels in dark mode, milky
        //      glass + navy labels in light mode; either way the tint
        //      adapts to backdrop luminance so labels stay readable
        //      over any site (dockOverlaySpec).
        //   3. dockContent — the tappable rows.
        // Dock panel (7 rows + glass layers) is built lazily on first
        // expand (1.3 cold start); only the star handle exists at
        // launch. See ensureDockPanel().
        buildDockHandle();
    }

    private void ensureDockPanel() {
        if (dockPanel != null) return;
        dockPanel = new FrameLayout(this);
        dockPanel.setElevation(dp(18));
        dockPanel.setClipToOutline(true);
        dockPanel.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(), dp(34));
            }
        });

        dockBackdrop = new View(this);
        dockPanel.addView(dockBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        dockGlassOverlay = new View(this);
        // Default (pre-capture / API 28-30 degradation): mode-matched
        // glass at mid strength. On API 31+ captureDockBackdrop()
        // adapts this tint to the sampled backdrop luminance (spec
        // 3.6 extreme-background safeguard) so labels never sit on a
        // same-tone background.
        dockGlassOverlay.setBackground(Glass.surface(dockOverlaySpec(0.5f)));
        dockPanel.addView(dockGlassOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        dockContent = new LinearLayout(this);
        dockContent.setOrientation(LinearLayout.VERTICAL);
        dockContent.setPadding(dp(8), dp(8), dp(8), dp(8));
        ScrollView dockScroll = new ScrollView(this);
        dockScroll.setVerticalScrollBarEnabled(false);
        dockScroll.addView(dockContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        dockPanel.addView(dockScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Back mirrors the system back key exactly (history -> home ->
        // minimize) and is therefore ALWAYS enabled — in 1.0 it greyed
        // out with no history, leaving no way out of an imported site.
        // Immersive exit path 3 of 3 (edge swipe + system gesture
        // are the others): always reachable from the dock, shown
        // only while immersive. Screen-reader reachable too.
        exitImmersiveBtn = dockRow("⤢", R.string.screen_exit_immersive,
                v -> {
                    setDockExpanded(false);
                    exitImmersive();
                });
        exitImmersiveBtn.setVisibility(
                screenFit.mode == ScreenFit.MODE_IMMERSIVE
                        ? View.VISIBLE : View.GONE);
        backBtn = dockRow("←", R.string.dock_back, v -> {
            setDockExpanded(false);
            handleBack();
        });
        homeBtn = dockRow("⌂", R.string.dock_home, v -> {
            setDockExpanded(false);
            if (!isHomeVisible()) showExitChoice();
        });
        fwdBtn = dockRow("→", R.string.dock_forward, v -> {
            if (web != null && web.canGoForward()) web.goForward();
            setDockExpanded(false);
        });
        reloadBtn = dockRow("↻", R.string.dock_reload, v -> {
            if (web == null) { /* no WebView provider */ }
            else if (loading) web.stopLoading(); else web.reload();
            setDockExpanded(false);
        });
        dockRow("⬇", R.string.dock_import, v -> {
            setDockExpanded(false);
            showImportChooser();
        });
        dockRow("⧉", R.string.dock_profiles, v -> {
            setDockExpanded(false);
            showProfiles();
        });
        dockRow("⚙", R.string.dock_settings, v -> {
            setDockExpanded(false);
            showSettings();
        });
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                dp(DOCK_PANEL_W), dockPanelClampedHeight());
        root.addView(dockPanel, panelLp);
        dockPanel.setVisibility(View.GONE);
        positionPanel();
        updateDockButtons();
    }

    private void buildDockHandle() {
        // Star handle: circular glass capsule with the master star
        // artwork (design P0, replacing the glyph).
        dockHandle = new android.widget.ImageButton(this);
        dockHandle.setImageResource(R.drawable.ic_launcher_foreground);
        dockHandle.setScaleType(ImageView.ScaleType.CENTER_CROP);
        dockHandle.setPadding(dp(6), dp(6), dp(6), dp(6));
        dockHandle.setBackground(Glass.button(new Glass.Spec(dp(999),
                dp(1),
                darkMode ? Color.argb(120, 52, 70, 140)
                        : Color.argb(205, 246, 249, 255),
                darkMode ? Color.argb(160, 15, 23, 54)
                        : Color.argb(225, 228, 236, 252),
                darkMode).gloss(96, darkMode ? 40 : 20),
                darkMode ? Color.argb(70, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        dockHandle.setElevation(dp(14));
        dockHandle.setContentDescription(getString(R.string.dock_handle_desc));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(dp(56), dp(56));
        root.addView(dockHandle, hp);
        installDockDrag();
        root.post(this::positionDock);
        applyDockMode();
    }

    private Button dockRow(String glyph, int labelRes, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(glyph + "   " + getString(labelRes));
        // White on navy glass (dark) / navy ink on milky glass
        // (light, 1.2.1): the overlay tint adapts to the backdrop
        // luminance either way, so contrast holds over any site.
        b.setTextColor(darkMode ? Color.WHITE : ink());
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(12), 0);
        b.setAllCaps(false);
        b.setShadowLayer(dp(8), 0, dp(1),
                darkMode ? Color.argb(90, 0, 0, 0)
                        : Color.argb(110, 255, 255, 255));
        b.setBackground(Glass.button(Glass.soft(dp(18), dp(1), darkMode),
                darkMode ? Color.argb(80, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        b.setContentDescription(getString(labelRes));
        b.setOnClickListener(click);
        installPressScale(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dockRowHeight());
        if (dockContent.getChildCount() < DOCK_ROWS - 1) {
            lp.bottomMargin = dp(DOCK_ROW_GAP);
        }
        dockContent.addView(b, lp);
        return b;
    }

    /**
     * Real backdrop blur for the dock (API 31+): snapshot the root
     * (guide / web page) at reduced scale, crop the panel's rect, and
     * show it in the backdrop layer with a RenderEffect chain —
     * saturation 1.85x dark / 1.6x light + brightness lift
     * (background colours bloom through the glass, Liquid Glass
     * style) then a 22dp-equivalent blur. The framework
     * has no live backdrop-blur API for arbitrary views (RenderEffect
     * blurs a view's own layer), so this is a snapshot refreshed on
     * every expand and on snap-while-expanded; the panel auto-collapses
     * after a few seconds, so staleness is not observable in practice.
     * Below API 31, or if capture fails (e.g. a WebView surface that
     * will not draw to a software canvas), the backdrop stays empty and
     * the mode-matched translucent glass overlay at mid strength is
     * the documented fallback — labels remain readable either way.
     */
    /**
     * Dock glass tint adapted to backdrop luminance (spec 3.6) and,
     * since 1.2.1, to the system mode. Dark mode: navy glass, white
     * labels — colourful/dark backdrop gets a light tint so saturated
     * colour blooms through, bright/white backdrop a stronger navy
     * scrim. Light mode: milky-white glass, navy labels — the mirror
     * image: bright backdrop needs only a light milky tint, while a
     * dark backdrop needs a near-opaque milky layer or the navy
     * labels would sink into it (colour bloom is traded for contrast
     * there; over bright/colourful pages the milky glass stays
     * translucent). luminance 0..1, 0.5 = unknown (pre-capture /
     * API 28-30 default, chosen readable over black and white alike).
     */
    private Glass.Spec dockOverlaySpec(float luminance) {
        if (!darkMode) {
            int topAlpha = luminance > 0.72f ? 160
                    : luminance > 0.45f ? 188
                    : luminance > 0.22f ? 210 : 232;
            int bottomAlpha = luminance > 0.72f ? 180
                    : luminance > 0.45f ? 206
                    : luminance > 0.22f ? 226 : 242;
            return new Glass.Spec(dp(34), dp(1),
                    new int[]{Color.argb(topAlpha, 255, 255, 255),
                            Color.argb((topAlpha + bottomAlpha) / 2,
                                    240, 246, 255),
                            Color.argb(bottomAlpha, 228, 238, 252)},
                    new float[]{0f, 0.45f, 1f},
                    Glass.rimStops(false), Glass.rimPositions())
                    .gloss(87, 26);
        }
        int topAlpha = luminance > 0.72f ? 168
                : luminance > 0.5f ? 112 : 72;
        int bottomAlpha = luminance > 0.72f ? 196
                : luminance > 0.5f ? 140 : 100;
        return new Glass.Spec(dp(34), dp(1),
                new int[]{Color.argb(topAlpha, 46, 62, 120),
                        Color.argb((topAlpha + bottomAlpha) / 2, 24, 34, 80),
                        Color.argb(bottomAlpha, 12, 18, 46)},
                new float[]{0f, 0.45f, 1f},
                Glass.rimStops(true), Glass.rimPositions()).gloss(87, 64);
    }

    /**
     * Backdrop snapshot for the dock glass (API 31+), 1.3 cost controls:
     *  - captures only the panel rect (translated canvas), not the
     *    whole screen — the old full-root draw rasterized the entire
     *    page on the main thread at every expand;
     *  - capture scale and blur radius come from PerfPolicy (tier /
     *    power-save / animating): blur is cheaper mid-animation and
     *    settles to full radius afterwards;
     *  - constrained devices, power-save and API 28-30 skip the blur
     *    entirely and use the translucent overlay (same degradation
     *    1.2 shipped for API 28-30), tinted at mid strength;
     *  - the previous bitmap is recycled, and collapse releases it.
     */
    private void captureDockBackdrop(boolean animating) {
        if (dockBackdrop == null || dockPanel == null) return;
        // Thermal/power-save state is listener-maintained; no
        // PowerManager IPC on this hot path.
        if (!PerfPolicy.useBackdropBlur(Build.VERSION.SDK_INT, perfTier,
                perfEffective, thermalStatus)) {
            releaseDockBackdrop();
            if (dockGlassOverlay != null) {
                dockGlassOverlay.setBackground(
                        Glass.surface(dockOverlaySpec(0.5f)));
            }
            return;
        }
        try {
            FrameLayout.LayoutParams pp =
                    (FrameLayout.LayoutParams) dockPanel.getLayoutParams();
            int panelW = dp(DOCK_PANEL_W);
            int panelH = dockPanelClampedHeight();
            long minGap = PerfPolicy.glassCaptureMinIntervalMs(
                    perfEffective, thermalStatus);
            long nowMs = System.currentTimeMillis();
            if (backdropBitmap != null && minGap > 0
                    && nowMs - lastGlassCaptureAt < minGap) {
                // Throttled: reuse the previous blurred snapshot
                // (blur hides the small offset) at the right radius.
                applyBackdropBlur(animating);
                return;
            }
            lastGlassCaptureAt = nowMs;
            // Pixel-budgeted scale: capture cost no longer grows
            // with panel size x display density (PerfPolicy).
            float scale = PerfPolicy.glassCaptureScaleForPanel(
                    perfTier, perfEffective, thermalStatus,
                    panelW, panelH);
            int cropW = Math.max(1, (int) (panelW * scale));
            int cropH = Math.max(1, (int) (panelH * scale));
            // Reuse the previous bitmap when the size matches:
            // allocate+recycle per expand was pure GC/native churn
            // on the animation's first frame.
            Bitmap crop = backdropBitmap;
            boolean reused = crop != null && !crop.isRecycled()
                    && crop.getWidth() == cropW
                    && crop.getHeight() == cropH;
            if (!reused) {
                crop = Bitmap.createBitmap(cropW, cropH,
                        Bitmap.Config.ARGB_8888);
            } else {
                crop.eraseColor(Color.TRANSPARENT);
            }
            Canvas canvas = new Canvas(crop);
            canvas.scale(scale, scale);
            canvas.translate(-pp.leftMargin, -pp.topMargin);
            int panelVis = dockPanel.getVisibility();
            int handleVis = dockHandle == null ? View.GONE
                    : dockHandle.getVisibility();
            dockPanel.setVisibility(View.INVISIBLE);
            if (dockHandle != null) {
                dockHandle.setVisibility(View.INVISIBLE);
            }
            try {
                root.draw(canvas);
            } finally {
                dockPanel.setVisibility(panelVis);
                if (dockHandle != null) {
                    dockHandle.setVisibility(handleVis);
                }
            }
            Bitmap old = backdropBitmap;
            backdropBitmap = crop;
            if (!reused) {
                dockBackdrop.setBackground(new BitmapDrawable(
                        getResources(), crop));
            } else {
                dockBackdrop.invalidate();
            }
            if (old != null && old != crop && !old.isRecycled()) {
                old.recycle();
            }
            // Adapt tint to sampled backdrop luminance (spec 3.6);
            // wider sampling step than 1.2 (blur hides detail anyway).
            float luminance = 0.5f;
            try {
                // One bulk getPixels into a reused buffer, sampled
                // at a stride that touches ~1k pixels whatever
                // the capture size.
                int w = crop.getWidth(), h = crop.getHeight();
                if (luminancePixels == null
                        || luminancePixels.length < w * h) {
                    luminancePixels = new int[w * h];
                }
                int[] pixels = luminancePixels;
                crop.getPixels(pixels, 0, w, 0, 0, w, h);
                int stride = PerfPolicy.luminanceSampleStride(w, h);
                long sum = 0;
                int count = 0;
                for (int yy = 0; yy < h; yy += stride) {
                    int row = yy * w;
                    for (int xx = 0; xx < w; xx += stride) {
                        int px = pixels[row + xx];
                        sum += (int) (0.299f * Color.red(px)
                                + 0.587f * Color.green(px)
                                + 0.114f * Color.blue(px));
                        count++;
                    }
                }
                if (count > 0) luminance = sum / (255f * count);
            } catch (Throwable ignored) {
            }
            if (dockGlassOverlay != null) {
                dockGlassOverlay.setBackground(
                        Glass.surface(dockOverlaySpec(luminance)));
            }
            applyBackdropBlur(animating);
        } catch (Throwable e) {
            // Never let glass break the dock: fall back to translucent.
            releaseDockBackdrop();
            if (dockGlassOverlay != null) {
                dockGlassOverlay.setBackground(
                        Glass.surface(dockOverlaySpec(0.5f)));
            }
            log("dock backdrop capture failed "
                    + e.getClass().getSimpleName());
        }
    }

    private void applyBackdropBlur(boolean animating) {
        if (Build.VERSION.SDK_INT < 31 || dockBackdrop == null
                || backdropBitmap == null) {
            return;
        }
        try {
            int radius = dp(PerfPolicy.backdropBlurDp(
                    perfTier, animating, perfEffective));
            // Cache the effect chain by (radius, mode): throttled
            // re-applies during the expand animation used to
            // rebuild ColorMatrices + effects every tick.
            if (backdropEffect == null
                    || backdropEffectRadius != radius
                    || backdropEffectDark != darkMode) {
                ColorMatrix sat = new ColorMatrix();
                sat.setSaturation(darkMode ? 1.85f : 1.6f);
                float bright = darkMode ? 1.09f : 1.05f;
                ColorMatrix lift = new ColorMatrix(new float[]{
                        bright, 0, 0, 0, 0,
                        0, bright, 0, 0, 0,
                        0, 0, bright, 0, 0,
                        0, 0, 0, 1, 0});
                sat.postConcat(lift);
                backdropEffect = RenderEffect.createChainEffect(
                        RenderEffect.createColorFilterEffect(
                                new ColorMatrixColorFilter(sat)),
                        RenderEffect.createBlurEffect(radius, radius,
                                android.graphics.Shader.TileMode.CLAMP));
                backdropEffectRadius = radius;
                backdropEffectDark = darkMode;
            }
            dockBackdrop.setRenderEffect(backdropEffect);
        } catch (Throwable ignored) {
        }
    }

    private void releaseDockBackdrop() {
        if (dockBackdrop != null) {
            dockBackdrop.setBackground(null);
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    dockBackdrop.setRenderEffect(null);
                } catch (Throwable ignored) {
                }
            }
        }
        if (backdropBitmap != null && !backdropBitmap.isRecycled()) {
            backdropBitmap.recycle();
        }
        backdropBitmap = null;
        backdropEffect = null;
        backdropEffectRadius = -1;
        luminancePixels = null;
    }

    private void installDockDrag() {
        dockHandle.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startLeft, startTop;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams) v.getLayoutParams();
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startLeft = lp.leftMargin;
                        startTop = lp.topMargin;
                        moved = false;
                        v.setAlpha(1f);
                        if (animationsEnabled()) {
                            // Glass under pressure: compress slightly.
                            v.animate().scaleX(0.94f).scaleY(0.94f)
                                    .setDuration(110).start();
                        }
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int dx = (int) (e.getRawX() - downX);
                        int dy = (int) (e.getRawY() - downY);
                        int slop = ViewConfiguration.get(MainActivity.this)
                                .getScaledTouchSlop();
                        if (!moved && Math.abs(dx) + Math.abs(dy) > slop) {
                            moved = true;
                            haptic(v, HapticFeedbackConstants.LONG_PRESS);
                        }
                        if (moved) {
                            lp.gravity = Gravity.TOP | Gravity.START;
                            lp.leftMargin = clamp(startLeft + dx,
                                    insetLeft + dp(4),
                                    Math.max(insetLeft + dp(4),
                                            root.getWidth() - insetRight
                                                    - dp(4) - v.getWidth()));
                            lp.topMargin = clamp(startTop + dy,
                                    insetTop + dp(4),
                                    Math.max(insetTop + dp(4),
                                            root.getHeight() - insetBottom
                                                    - dp(4) - v.getHeight()));
                            v.setLayoutParams(lp);
                            positionPanel();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (animationsEnabled()) {
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(240)
                                    .setInterpolator(
                                            new OvershootInterpolator(2.2f))
                                    .start();
                        }
                        if (e.getAction() == MotionEvent.ACTION_CANCEL) {
                            scheduleFade();
                            return true;
                        }
                        if (!moved) {
                            setDockExpanded(!dockExpanded);
                        } else {
                            snapDock();
                        }
                        scheduleFade();
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void positionDock() {
        if (dockHandle == null || root == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        boolean left = dockLeftPref();
        float yFrac = dockYPref();
        int handleW = dockHandle.getWidth() > 0
                ? dockHandle.getWidth() : dp(56);
        int handleH = dockHandle.getHeight() > 0
                ? dockHandle.getHeight() : dp(56);
        ScreenFit.Insets safe = screenResult != null
                ? screenResult.nativeSafePx
                : new ScreenFit.Insets(insetLeft, insetTop,
                        insetRight, insetBottom);
        lp.gravity = Gravity.TOP | Gravity.START;
        // Avoid cutout/nav on the dock side + user edge distance.
        lp.leftMargin = ScreenFit.dockLeftMargin(left, root.getWidth(),
                handleW, safe, dp(screenFit.dockEdgeDp));
        lp.topMargin = ScreenFit.avoidHingeTop(
                ScreenFit.dockTopMargin(
                        (int) (root.getHeight() * yFrac),
                        root.getHeight(), handleH, safe,
                        cornerRadiusPx, dp(8)),
                handleH, hingeBand);
        dockHandle.setLayoutParams(lp);
        positionEdgeStrip();
        positionPanel();
    }

    private void snapDock() {
        final FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        boolean left = lp.leftMargin + dockHandle.getWidth() / 2
                < root.getWidth() / 2;
        ScreenFit.Insets safe = screenResult != null
                ? screenResult.nativeSafePx
                : new ScreenFit.Insets(insetLeft, insetTop,
                        insetRight, insetBottom);
        final int target = ScreenFit.dockLeftMargin(left,
                root.getWidth(),
                dockHandle.getWidth() > 0 ? dockHandle.getWidth()
                        : dp(56),
                safe, dp(screenFit.dockEdgeDp));
        prefs.edit()
                .putBoolean(screenOrientPrefix() + "dock_left", left)
                .putFloat(screenOrientPrefix() + "dock_y",
                        root.getHeight() == 0 ? 0.68f
                                : (float) lp.topMargin / root.getHeight())
                .apply();
        haptic(dockHandle, HapticFeedbackConstants.CLOCK_TICK);
        if (animationsEnabled() && lp.leftMargin != target) {
            // Elastic snap to the edge instead of teleporting.
            final int from = lp.leftMargin;
            ValueAnimator snap = ValueAnimator.ofInt(from, target);
            snap.setDuration(280);
            snap.setInterpolator(new OvershootInterpolator(1.6f));
            snap.addUpdateListener(a -> {
                lp.leftMargin = (Integer) a.getAnimatedValue();
                dockHandle.setLayoutParams(lp);
                positionPanel();
            });
            snap.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator anim) {
                    lp.leftMargin = target;
                    dockHandle.setLayoutParams(lp);
                    positionPanel();
                    if (dockExpanded && dockPanel != null) {
                        captureDockBackdrop(false);
                    }
                }
            });
            snap.start();
        } else {
            lp.leftMargin = target;
            dockHandle.setLayoutParams(lp);
            positionPanel();
            if (dockExpanded && dockPanel != null) {
                captureDockBackdrop(false);
            }
        }
        positionEdgeStrip();
        log("dock snapped " + (left ? "left" : "right"));
    }

    private void positionPanel() {
        if (dockPanel == null || dockHandle == null) return;
        FrameLayout.LayoutParams hp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) dockPanel.getLayoutParams();
        pp.gravity = Gravity.TOP | Gravity.START;
        boolean left = hp.leftMargin + dockHandle.getWidth() / 2 < root.getWidth() / 2;
        pp.leftMargin = left ? hp.leftMargin
                : Math.max(dp(8), hp.leftMargin + dockHandle.getWidth()
                        - dp(DOCK_PANEL_W));
        int panelH = dockPanelClampedHeight();
        pp.height = panelH;
        pp.leftMargin = clamp(pp.leftMargin, insetLeft + dp(8),
                Math.max(insetLeft + dp(8),
                        root.getWidth() - insetRight - dp(DOCK_PANEL_W) - dp(8)));
        pp.topMargin = ScreenFit.avoidHingeTop(
                clamp(hp.topMargin + dockHandle.getHeight() - panelH,
                        insetTop + dp(8),
                        Math.max(insetTop + dp(8),
                                root.getHeight() - insetBottom - panelH
                                        - dp(8))),
                panelH, hingeBand);
        pp.width = dp(DOCK_PANEL_W);
        if (hingeBand != null && hingeBand[0] > 0) {
            // Panel must not cross a vertical hinge band.
            if (left) {
                pp.width = Math.min(pp.width,
                        Math.max(dp(140), hingeBand[0] - pp.leftMargin
                                - dp(8)));
            } else if (pp.leftMargin < hingeBand[2]) {
                pp.leftMargin = hingeBand[2] + dp(8);
                pp.width = Math.min(pp.width, Math.max(dp(140),
                        root.getWidth() - insetRight - pp.leftMargin
                                - dp(8)));
            }
        }
        dockPanel.setLayoutParams(pp);
    }

    private void setDockExpanded(boolean expanded) {
        if (expanded) ensureDockPanel();
        boolean changed = dockExpanded != expanded;
        dockExpanded = expanded;
        dockHandle.setAlpha(1f);
        if (dockAnimator != null) dockAnimator.cancel();
        if (sweepAnimator != null) sweepAnimator.cancel();
        if (dockPanel != null) dockPanel.animate().cancel();
        if (changed) {
            haptic(dockHandle, HapticFeedbackConstants.CLOCK_TICK);
        }
        if (expanded) {
            positionPanel();
            updateDockButtons();
            // Fresh backdrop snapshot before the panel appears, at
            // the cheaper mid-animation blur radius.
            dockPanel.setVisibility(View.INVISIBLE);
            captureDockBackdrop(true);
            dockPanel.setVisibility(View.VISIBLE);
            if (animationsEnabled()) {
                FrameLayout.LayoutParams hp =
                        (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
                boolean left = hp.leftMargin + dockHandle.getWidth() / 2
                        < root.getWidth() / 2;
                dockPanel.setPivotX(left ? dp(28) : dp(DOCK_PANEL_W - 28));
                dockPanel.setPivotY(dockPanelClampedHeight());
                PropertyValuesHolder sx = PropertyValuesHolder.ofKeyframe(
                        "scaleX",
                        Keyframe.ofFloat(0f, 0.82f),
                        Keyframe.ofFloat(0.62f, 1.02f),
                        Keyframe.ofFloat(1f, 1f));
                PropertyValuesHolder sy = PropertyValuesHolder.ofKeyframe(
                        "scaleY",
                        Keyframe.ofFloat(0f, 0.82f),
                        Keyframe.ofFloat(0.62f, 0.94f),
                        Keyframe.ofFloat(1f, 1f));
                PropertyValuesHolder al = PropertyValuesHolder.ofFloat(
                        "alpha", 0f, 1f);
                PropertyValuesHolder ty = PropertyValuesHolder.ofFloat(
                        "translationY", dp(14), 0f);
                dockAnimator = ObjectAnimator.ofPropertyValuesHolder(
                        dockPanel, sx, sy, al, ty);
                long duration = PerfPolicy.dockExpandMs(
                        perfTier, perfEffective);
                dockAnimator.setDuration(duration);
                dockAnimator.setInterpolator(new DecelerateInterpolator());
                dockAnimator.addListener(
                        new android.animation.AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(
                                    android.animation.Animator animation) {
                                // Settle to full blur radius once the
                                // panel stops moving.
                                if (dockExpanded) applyBackdropBlur(false);
                            }
                        });
                dockAnimator.start();
                long stagger = PerfPolicy.dockStaggerMs(
                        perfTier, perfEffective);
                for (int i = 0; i < dockContent.getChildCount(); i++) {
                    View row = dockContent.getChildAt(i);
                    row.animate().cancel();
                    if (stagger == 0) {
                        row.setAlpha(1f);
                        row.setTranslationY(0f);
                    } else {
                        // Alpha floor .35 (same rule as iOS): rows stay
                        // visible while tappable — no blind taps on
                        // invisible keys; no 60ms dead delay either.
                        row.setAlpha(0.35f);
                        row.setTranslationY(dp(8));
                        row.animate().alpha(1f).translationY(0f)
                                .setStartDelay(i * stagger)
                                .setDuration(260)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                    }
                }
                if (dockGlassOverlay != null && perfTier > 0
                        && decorAnimationsEnabled()) {
                    final android.graphics.drawable.Drawable overlay =
                            dockGlassOverlay.getBackground();
                    sweepAnimator = ValueAnimator.ofFloat(-1f, 1f, 0f);
                    sweepAnimator.setDuration(duration);
                    sweepAnimator.addUpdateListener(a -> Glass.setGlossShift(
                            overlay, (Float) a.getAnimatedValue()));
                    sweepAnimator.start();
                }
            } else {
                dockPanel.setScaleX(1f);
                dockPanel.setScaleY(1f);
                dockPanel.setAlpha(1f);
                dockPanel.setTranslationY(0f);
                applyBackdropBlur(false);
            }
        } else if (dockPanel != null
                && dockPanel.getVisibility() == View.VISIBLE
                && animationsEnabled()) {
            dockPanel.animate().scaleX(0.9f).scaleY(0.9f).alpha(0f)
                    .translationY(dp(10)).setDuration(180)
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(() -> {
                        if (!dockExpanded) {
                            dockPanel.setVisibility(View.GONE);
                            releaseDockBackdrop();
                        }
                    }).start();
        } else if (dockPanel != null) {
            dockPanel.setVisibility(View.GONE);
            releaseDockBackdrop();
        }
        scheduleFade();
        log("dock " + (expanded ? "expanded" : "collapsed"));
    }

    private void updateDockButtons() {
        if (backBtn == null) return;
        // Back/Home always work (history -> home -> minimize), never greyed.
        backBtn.setEnabled(true);
        backBtn.setAlpha(1f);
        if (homeBtn != null) {
            homeBtn.setEnabled(true);
            homeBtn.setAlpha(isHomeVisible() ? 0.55f : 1f);
        }
        boolean canFwd = web != null && web.canGoForward();
        if (fwdBtn != null) {
            fwdBtn.setEnabled(canFwd);
            fwdBtn.setAlpha(canFwd ? 1f : 0.4f);
        }
        if (reloadBtn == null) return;
        reloadBtn.setText((loading ? "■   " : "↻   ")
                + getString(loading ? R.string.dock_stop : R.string.dock_reload));
    }

    /** Leave immersive for safe mode (dock button path). */
    private void exitImmersive() {
        if (screenFit.mode != ScreenFit.MODE_IMMERSIVE) return;
        screenFit.mode = ScreenFit.MODE_SAFE;
        saveScreenFit();
        applyDisplayMode();
        applyScreenFitLayout();
        pushSafeAreaToPage(true);
        applyDockMode();
        log("screen-fit exit immersive -> safe");
        Toast.makeText(this, R.string.screen_mode_safe,
                Toast.LENGTH_SHORT).show();
    }

    /** Dock visibility modes: 0 auto-hide, 1 always, 2 hidden. */
    private int dockMode() {
        return prefInt("dockMode", 0);
    }

    private void applyDockMode() {
        if (edgeStrip == null || dockHandle == null) return;
        int mode = dockMode();
        // Edge strip is also the immersive edge-swipe exit path, so
        // it stays armed in immersive even when the dock is shown.
        edgeStrip.setVisibility(mode == 2
                || screenFit.mode == ScreenFit.MODE_IMMERSIVE
                ? View.VISIBLE : View.GONE);
        if (mode == 2 && !dockExpanded) {
            dockHandle.setVisibility(View.INVISIBLE);
        } else {
            dockHandle.setVisibility(View.VISIBLE);
            dockHandle.setAlpha(1f);
        }
        scheduleFade();
    }

    private void scheduleFade() {
        if (fadeRunnable != null) handler.removeCallbacks(fadeRunnable);
        boolean immersive = screenFit.mode == ScreenFit.MODE_IMMERSIVE;
        boolean fade = dockMode() == 0
                || (immersive && screenFit.dockAutoFade
                        && dockMode() != 2);
        if (!fade) return;
        fadeRunnable = () -> {
            if (dockExpanded) {
                setDockExpanded(false);
            }
            // Immersive: fade to 18%, never disappear, still tappable
            // (touch restores 100% in the drag handler). Normal
            // auto-hide keeps the 1.3 35% resting alpha.
            float target = screenFit.mode == ScreenFit.MODE_IMMERSIVE
                    ? 0.18f : 0.35f;
            if (animationsEnabled()) {
                dockHandle.animate().alpha(target)
                        .setDuration(400).start();
            } else {
                dockHandle.setAlpha(target);
            }
        };
        handler.postDelayed(fadeRunnable, dockExpanded ? 4000 : 3000);
    }

    // --------------------------------------------------------------- import

    private void showImportChooser() {
        clearImportTarget();
        showSheet(getString(R.string.import_choose_title, displayName(current)),
                getString(R.string.import_wechat_guide),
                new SheetItem("⬇", getString(R.string.import_from_file),
                        getString(R.string.import_desc_file), false,
                        this::pickImportFile),
                new SheetItem("⎘", getString(R.string.import_clipboard),
                        getString(R.string.clipboard_empty), false,
                        this::importFromClipboard),
                new SheetItem("✎", getString(R.string.import_from_paste),
                        getString(R.string.import_desc_paste), false,
                        this::showPasteDialog),
                new SheetItem("↗", getString(R.string.import_from_url),
                        getString(R.string.import_desc_url), false,
                        this::showUrlDialog));
    }

    private void pickImportFile() {
        clearImportTarget();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // */* so HTML/ZIP/.stardock are always selectable in the
        // system picker; the extension is validated after picking.
        intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_IMPORT);
            log("open document picker");
        } catch (Exception e) {
            // OEM ROM without DocumentsUI: generic content picker.
            try {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType("*/*");
                startActivityForResult(fallback, REQ_IMPORT);
                log("open content picker (SAF fallback)");
            } catch (Exception e2) {
                log("picker failed " + e2.getMessage());
                Toast.makeText(this,
                        getString(R.string.import_failed, e2.getMessage()),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Folder import via SAF document tree (design P0, iOS parity). */
    private void pickImportFolder() {
        clearImportTarget();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_IMPORT_TREE);
            log("open folder picker");
        } catch (Exception e) {
            Toast.makeText(this, R.string.import_folder_unavailable,
                    Toast.LENGTH_LONG).show();
            log("folder picker unavailable");
        }
    }

    private void importTree(final Uri treeUri) {
        // Folder import does not run package permission
        // confirmation (a root manifest.json inside a folder is
        // NOT honoured as a declaration here), so it imports
        // under undeclared defaults after this confirmation.
        showUndeclaredConfirm(() -> runImport("folder", () -> {
            File tmp = new File(getCacheDir(),
                    "folder-import-" + System.currentTimeMillis());
            //noinspection ResultOfMethodCallIgnored
            tmp.mkdirs();
            try {
                String treeId = android.provider.DocumentsContract
                        .getTreeDocumentId(treeUri);
                int[] count = {0};
                long[] total = {0};
                Importer importer = newImporter();
                copyDocumentTree(treeUri, treeId, tmp, count, total, 0);
                return importer.importFolder(tmp, importProgress());
            } finally {
                Profiles.deleteRecursive(tmp);
            }
        }), null);
    }

    private void copyDocumentTree(Uri treeUri, String parentDocId,
                                  File dstDir, int[] count, long[] total,
                                  int depth)
            throws Exception {
        if (depth > 32) throw new Exception("folder too deep");
        Uri children = android.provider.DocumentsContract
                .buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        try (Cursor c = getContentResolver().query(children,
                new String[]{
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE},
                null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (name == null || name.equals(".DS_Store")
                        || name.length() > 255) {
                    continue;
                }
                if (++count[0] > Importer.MAX_ZIP_ENTRIES) {
                    throw new java.io.IOException(
                            "ZIP_TOO_MANY_FILES");
                }
                // Display names come from the provider; never let one
                // escape the temp dir.
                name = name.replace('/', '_').replace('\\', '_');
                if (name.equals(".") || name.equals("..")) continue;
                if (android.provider.DocumentsContract.Document
                        .MIME_TYPE_DIR.equals(mime)) {
                    File sub = new File(dstDir, name);
                    //noinspection ResultOfMethodCallIgnored
                    sub.mkdirs();
                    copyDocumentTree(treeUri, docId, sub, count, total, depth + 1);
                } else {
                    Uri docUri = android.provider.DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, docId);
                    File target = new File(dstDir, name);
                    try (InputStream in = getContentResolver()
                            .openInputStream(docUri);
                         OutputStream out = new java.io.BufferedOutputStream(
                                 new FileOutputStream(target), 128 * 1024)) {
                        if (in == null) continue;
                        byte[] buf = new byte[128 * 1024];
                        int n;
                        long sinceSpace = 0;
                        while ((n = in.read(buf)) > 0) {
                            if (activeImporter != null
                                    && activeImporter.isCancelled()) {
                                throw new java.io.IOException(
                                        "IMPORT_CANCELLED");
                            }
                            total[0] += n;
                            if (total[0] > Importer.MAX_TOTAL_BYTES) {
                                throw new java.io.IOException(
                                        "ZIP_TOO_LARGE");
                            }
                            sinceSpace += n;
                            if (sinceSpace >= 16L * 1024 * 1024) {
                                sinceSpace = 0;
                                long usable = getCacheDir()
                                        .getUsableSpace();
                                if (usable > 0 && usable
                                        < Importer.SPACE_RESERVE_BYTES) {
                                    throw new java.io.IOException(
                                            "ZIP_NO_SPACE");
                                }
                            }
                            out.write(buf, 0, n);
                        }
                    }
                }
            }
        }
    }

    /** Clipboard import: URL -> link import, HTML -> paste import. */
    private void importFromClipboard() {
        clearImportTarget();
        String text = null;
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0)
                        .coerceToText(this);
                text = cs == null ? null : cs.toString().trim();
            }
        } catch (Exception ignored) {
        }
        if (text == null || text.isEmpty()) {
            Toast.makeText(this, R.string.clipboard_empty,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String probe = text.length() > 65536
                ? text.substring(0, 65536) : text;
        if (probe.startsWith("http://")
                || probe.startsWith("https://")) {
            importFromUrl(probe.split("\\s+")[0]);
        } else if (probe.contains("<")) {
            final String html = text;
            showUndeclaredConfirm(() -> runImport("clipboard",
                    () -> newImporter().importPaste(html)), null);
        } else {
            Toast.makeText(this, R.string.clipboard_empty,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void showPasteDialog() {
        showPasteDialog(null);
    }

    private void showPasteDialog(String prefill) {
        clearImportTarget();
        if (prefill != null && prefill.length() > 256 * 1024) {
            Toast.makeText(this, R.string.import_too_large,
                    Toast.LENGTH_LONG).show();
            return;
        }
        final EditText input = glassInput(getString(R.string.paste_hint), true);
        if (prefill != null && !prefill.isEmpty()) {
            input.setText(prefill);
        }
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(8);
        input.setGravity(Gravity.TOP);
        builder()
                .setTitle(R.string.paste_title)
                .setView(padInput(input))
                .setPositiveButton(R.string.import_action, (d, i) -> {
                    String html = input.getText().toString();
                    if (html.trim().isEmpty()) {
                        Toast.makeText(this, R.string.empty_paste, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showUndeclaredConfirm(() -> runImport("paste",
                            () -> newImporter().importPaste(html)),
                            null);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showUrlDialog() {
        clearImportTarget();
        final EditText input = glassInput(getString(R.string.url_hint), false);
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        builder()
                .setTitle(R.string.url_title)
                .setView(padInput(input))
                .setPositiveButton(R.string.import_action, (d, i) -> {
                    String url = input.getText().toString().trim();
                    if (!url.isEmpty()) importFromUrl(url);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * URL import (1.6): download to a temp file first so a ZIP /
     * .stardock can be peeked for manifest.json and confirmed by
     * the user before anything is imported. Plain HTML/ZIP
     * downloads take the same staged path and get the
     * undeclared-permission confirmation.
     */
    private void importFromUrl(final String url) {
        importFromUrl(url, null, -1);
    }

    /**
     * Deep-link catalog imports carry &sha256=&size= pins: the bytes
     * are re-downloaded natively and must match exactly before the
     * staged file reaches the confirm/import pipeline. The web
     * page's own check does not count -- the package could be
     * swapped between the two downloads. A null pin (paste/share
     * URL imports) keeps the previous confirm-first behavior.
     */
    private void importFromUrl(final String url,
                               final String expectedSha256,
                               final long expectedSize) {
        beginStagedImport("url " + url, () ->
                downloadStagedWithMirrors(url, expectedSha256,
                        expectedSize));
    }

    /**
     * 国内便利包下载：已下载包按 sha256 离线缓存（命中复验大小+
     * 哈希，断网可重装；缓存被改过删掉重下）；未命中按镜像优先
     * 候选逐条下载（目录页已多源竞速选过线路，原生二次下载失败
     * 自动切换备用镜像），整轮失败弱网退避重试一轮。哈希/大小
     * 不符的镜像跳过换下一条，全部不符才按校验失败拒绝——镜像
     * 只送达，可信靠深链 pin 的 sha256+size，不回退。
     */
    private StagedImport downloadStagedWithMirrors(
            String url, String expectedSha256, long expectedSize)
            throws Exception {
        boolean pinned = expectedSha256 != null
                && expectedSha256.matches("[0-9a-fA-F]{64}");
        File cacheFile = null;
        if (pinned) {
            File dir = new File(getCacheDir(), "catalog-cache");
            cacheFile = new File(dir,
                    expectedSha256.toLowerCase(Locale.ROOT)
                            + ".stardock");
            if (cacheFile.isFile()) {
                boolean ok = (expectedSize <= 0
                        || cacheFile.length() == expectedSize)
                        && expectedSha256.equalsIgnoreCase(
                                sha256Hex(cacheFile));
                if (ok) {
                    cacheFile.setLastModified(
                            System.currentTimeMillis());
                    StagedImport staged = new StagedImport();
                    try (InputStream in =
                                 new FileInputStream(cacheFile)) {
                        staged.file = copyToImportTemp(in);
                    }
                    String name = Uri.parse(url)
                            .getLastPathSegment();
                    staged.displayName = name == null ? "" : name;
                    staged.stardock = QuickConnect
                            .isStardockFileName(staged.displayName);
                    staged.archive = true;
                    log("catalog package cache hit (offline)");
                    return staged;
                }
                //noinspection ResultOfMethodCallIgnored
                cacheFile.delete();
            }
        }
        String[] candidates = UpdateCheck.mirrorCandidates(url);
        // 优选线路（首启测速记忆）排最前
        String prefHost = prefString(KEY_NET_PREF_HOST, null);
        long prefAt = prefs.getLong(KEY_NET_PREF_AT, 0);
        long prefAge = System.currentTimeMillis() - prefAt;
        if (prefHost != null && prefAge >= 0
                && prefAge <= UpdateCheck.NET_PREF_TTL_MS) {
            for (int i = 1; i < candidates.length; i++) {
                if (UpdateCheck.hostIdOf(candidates[i])
                        .equals(prefHost)) {
                    String hit = candidates[i];
                    System.arraycopy(candidates, 0, candidates, 1, i);
                    candidates[0] = hit;
                    break;
                }
            }
        }
        Exception last = null;
        boolean sawMismatch = false;
        for (int round = 0; round < 2; round++) {
            for (String candidate : candidates) {
                try {
                    StagedImport staged = downloadStagedOnce(
                            candidate, expectedSha256, expectedSize);
                    if (cacheFile != null) {
                        storeCatalogCache(cacheFile, staged.file);
                    }
                    return staged;
                } catch (Exception e) {
                    last = e;
                    String msg = String.valueOf(e.getMessage());
                    if (msg.contains("SHA256")
                            || msg.contains("大小与深链")) {
                        sawMismatch = true;
                    }
                    log("package download route failed "
                            + UpdateCheck.hostIdOf(candidate)
                            + " round " + round + ": " + msg);
                }
            }
            if (round == 0 && candidates.length > 0) {
                try {
                    Thread.sleep(UpdateCheck.retryDelayMs(0));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (sawMismatch && last != null) throw last;
        throw new Exception(getString(
                R.string.download_mirror_failed));
    }

    /** Verified package into the offline cache; prune to
     *  20 files / 256MB, oldest first. Best-effort. */
    private void storeCatalogCache(File cacheFile, File staged) {
        try {
            File dir = cacheFile.getParentFile();
            if (dir != null && !dir.isDirectory()) dir.mkdirs();
            File tmp = new File(dir, cacheFile.getName() + ".tmp");
            try (InputStream in = new FileInputStream(staged);
                 OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            if (!tmp.renameTo(cacheFile)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return;
            }
            File[] files = dir.listFiles((d, name) ->
                    name.matches("[0-9a-f]{64}\\.stardock"));
            if (files == null) return;
            java.util.Arrays.sort(files, (a, b) ->
                    Long.compare(b.lastModified(), a.lastModified()));
            long total = 0;
            for (int i = 0; i < files.length; i++) {
                total += files[i].length();
                if (i >= 20 || total > 256L * 1024 * 1024) {
                    //noinspection ResultOfMethodCallIgnored
                    files[i].delete();
                }
            }
        } catch (Exception e) {
            log("catalog cache store failed " + e);
        }
    }

    private StagedImport downloadStagedOnce(
            final String url, final String expectedSha256,
            final long expectedSize) throws Exception {
            String current = url;
            HttpURLConnection conn = null;
            try {
                for (int hop = 0; hop <= 5; hop++) {
                    URL parsed = new URL(current);
                    String scheme = parsed.getProtocol()
                            .toLowerCase(Locale.ROOT);
                    if (!"http".equals(scheme)
                            && !"https".equals(scheme)) {
                        throw new Exception("unsupported scheme");
                    }
                    java.net.URLConnection raw =
                            parsed.openConnection();
                    if (!(raw instanceof HttpURLConnection)) {
                        throw new Exception("unsupported scheme");
                    }
                    conn = (HttpURLConnection) raw;
                    activeImportConn = conn;
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(60000);
                    conn.setInstanceFollowRedirects(false);
                    conn.setRequestProperty("User-Agent",
                            "HTMLShell-Android");
                    int code = conn.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String location =
                                conn.getHeaderField("Location");
                        conn.disconnect();
                        activeImportConn = null;
                        if (location == null || hop == 5) {
                            throw new Exception("HTTP " + code);
                        }
                        URL next = new URL(parsed, location);
                        if ("https".equals(scheme)
                                && !"https".equalsIgnoreCase(
                                next.getProtocol())) {
                            throw new Exception(
                                    "redirect downgrade refused");
                        }
                        // Redirect target re-check: a public URL
                        // must not bounce into loopback/LAN; an
                        // initially-LAN (QR) URL may only stay on
                        // the same host.
                        String initialHost = new URL(url).getHost();
                        boolean initialPrivate =
                                UpdateCheck.isPrivateHost(initialHost);
                        if (UpdateCheck.isPrivateHost(next.getHost())
                                && (!initialPrivate
                                        || !next.getHost()
                                                .equalsIgnoreCase(
                                                        initialHost))) {
                            throw new Exception(
                                    "redirect to local/LAN refused");
                        }
                        current = next.toString();
                        continue;
                    }
                    if (code < 200 || code >= 300) {
                        throw new Exception("HTTP " + code);
                    }
                    long declared = conn.getContentLengthLong();
                    long usable = getCacheDir().getUsableSpace();
                    if (declared > Importer.MAX_TOTAL_BYTES) {
                        throw new Exception("ZIP_TOO_LARGE");
                    }
                    if (usable > 0 && declared > 0 && usable
                            < declared
                            + Importer.SPACE_RESERVE_BYTES) {
                        throw new Exception("ZIP_NO_SPACE");
                    }
                    String name = Uri.parse(current)
                            .getLastPathSegment();
                    if (name == null) name = "";
                    String type = conn.getContentType() == null
                            ? "" : conn.getContentType();
                    StagedImport staged = new StagedImport();
                    staged.displayName = name;
                    staged.stardock =
                            QuickConnect.isStardockFileName(name);
                    try (InputStream in = conn.getInputStream()) {
                        staged.file = copyToImportTemp(in);
                    }
                    if (expectedSize > 0
                            && staged.file.length() != expectedSize) {
                        //noinspection ResultOfMethodCallIgnored
                        staged.file.delete();
                        throw new Exception("下载文件大小与深链登记"
                                + "不一致，已取消导入。包可能被换过，"
                                + "请从星坞精选重新导入。");
                    }
                    if (expectedSha256 != null
                            && !expectedSha256.isEmpty()) {
                        String got = sha256Hex(staged.file);
                        if (!expectedSha256.equals(got)) {
                            //noinspection ResultOfMethodCallIgnored
                            staged.file.delete();
                            log("deep link import sha256 mismatch");
                            throw new Exception("SHA256 校验失败，"
                                    + "已取消导入。下载到的包与深链"
                                    + "登记不一致，可能被换过，"
                                    + "请从星坞精选重新导入。");
                        }
                        log("deep link import sha256 verified");
                    }
                    staged.archive = staged.stardock
                            || PackageManifest
                            .isArchiveFileName(name)
                            || type.contains("zip");
                    // Name/MIME said nothing conclusive: let the
                    // staged bytes decide (ZIP magic vs HTML
                    // features), refusing anything else.
                    staged.sniffArchive = !staged.archive;
                    staged.sniffRefuseUnknown = staged.sniffArchive
                            && !type.contains("html")
                            && QuickConnect.fileKind(name, null)
                                    != QuickConnect.FILE_HTML;
                    return staged;
                }
                throw new Exception("too many redirects");
            } finally {
                activeImportConn = null;
                if (conn != null) conn.disconnect();
            }
    }

    /** Streaming SHA-256 hex of a staged download. */
    private static String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : md.digest()) {
            hex.append(Character.forDigit((b >> 4) & 0xf, 16));
            hex.append(Character.forDigit(b & 0xf, 16));
        }
        return hex.toString();
    }

    private interface ImportTask {
        Importer.Result run() throws Exception;
    }

    /** A downloaded / picked file staged in cache, pre-import. */
    private static class StagedImport {
        File file;
        boolean archive;
        boolean stardock;
        /** Sender's display name, for refusal messages. */
        String displayName;
        /** Opaque name/MIME (share intents, WeChat temp files):
         *  decide archive vs HTML vs refuse from the staged
         *  bytes (QuickConnect.sniffContentKind). */
        boolean sniffArchive;
        /** Sniffed content that is neither ZIP nor HTML is
         *  refused (opaque sender label) instead of imported
         *  as a page. False when the name/MIME already said
         *  HTML, so an odd-but-named .html still imports. */
        boolean sniffRefuseUnknown;
    }

    private interface StageFetch {
        StagedImport fetch() throws Exception;
    }

    private Importer activeImporter;
    private Thread importThread;

    private void runImport(final String source, final ImportTask task) {
        if (isImporting()) {
            rollbackImportTarget();
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        importing = true;
        executeImport(source, task, null);
    }

    /**
     * Stage-then-confirm import for archives (1.6): fetch the file
     * to cache, peek for a root manifest.json, and only import
     * after the user confirms the package dialog. A plain ZIP (no
     * manifest) and bare HTML get the undeclared-permission
     * confirmation instead (default limits, not a complete
     * sandbox); a .stardock without a
     * manifest, an invalid manifest, or a minAppVersion newer than
     * this app is refused and the staged file deleted. Rejecting
     * the dialog likewise deletes the staged file and imports
     * nothing.
     */
    private void beginStagedImport(final String source,
                                   final StageFetch fetch) {
        if (isImporting()) {
            rollbackImportTarget();
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        importing = true;
        final AlertDialog dialog = showProgress();
        importThread = new Thread(() -> {
            StagedImport staged = null;
            try {
                staged = fetch.fetch();
                if (Thread.currentThread().isInterrupted()) {
                    throw new Exception("IMPORT_CANCELLED");
                }
                final StagedImport ready = staged;
                if (ready.sniffArchive) {
                    // Content sniff (WeChat temp names / lost
                    // extensions / octet-stream): ZIP magic ->
                    // archive (manifest peek + package dialog
                    // next), HTML features -> page, anything
                    // else refused when the label was opaque.
                    int sniffed = sniffStagedKind(ready.file);
                    ready.archive = sniffed
                            == QuickConnect.FILE_ARCHIVE;
                    if (!ready.archive && ready.sniffRefuseUnknown
                            && sniffed
                                    != QuickConnect.FILE_HTML) {
                        runOnUiThread(() -> {
                            importing = false;
                            deleteStaged(ready);
                            rollbackImportTarget();
                            if (destroyed) return;
                            dialog.dismiss();
                            log("sniff refused " + ready.displayName);
                            Toast.makeText(this, getString(
                                    R.string.unsupported_file,
                                    String.valueOf(
                                            ready.displayName)),
                                    Toast.LENGTH_LONG).show();
                        });
                        return;
                    }
                }
                if (!ready.archive) {
                    // Bare HTML: no manifest, no declared
                    // permissions — undeclared confirmation first.
                    runOnUiThread(() -> {
                        dialog.dismiss();
                        if (destroyed) {
                            importing = false;
                            deleteStaged(ready);
                            rollbackImportTarget();
                            return;
                        }
                        showUndeclaredConfirm(() ->
                                executeImport(source, () -> {
                                    try (InputStream in =
                                            new FileInputStream(
                                                    ready.file)) {
                                        return newImporter()
                                                .importHtml(in);
                                    }
                                }, ready.file),
                            () -> {
                                importing = false;
                                deleteStaged(ready);
                                rollbackImportTarget();
                                log("undeclared html import rejected");
                            });
                    });
                    return;
                }
                final Importer.Peek peek =
                        Importer.peekPackage(ready.file);
                // 完整备份包（backup.json）优先识别：恢复站点 +
                // 存储，不走普通 ZIP/包权限管线
                final String backupManifest =
                        ProfileSnapshots.peekFullBackup(ready.file);
                if (Thread.currentThread().isInterrupted()) {
                    throw new Exception("IMPORT_CANCELLED");
                }
                runOnUiThread(() -> {
                    dialog.dismiss();
                    if (destroyed) {
                        importing = false;
                        deleteStaged(ready);
                        rollbackImportTarget();
                        return;
                    }
                    if (backupManifest != null) {
                        String name = "恢复的备份";
                        String entryHint = null;
                        boolean entryInvalid = false;
                        String detail = "将恢复站点文件、localStorage、"
                                + "IndexedDB 与 Cookie（含登录状态）"
                                + "到导入目标配置。只恢复你自己导出的"
                                + "可信备份。";
                        try {
                            org.json.JSONObject m =
                                    new org.json.JSONObject(backupManifest);
                            // 清单真实性：peek 只做子串识别，这里
                            // 正式校验 format/formatVersion/profile，
                            // 畸形清单不靠默认值洗白成可恢复备份。
                            Object fv = m.opt("formatVersion");
                            if (!"stardock-full-backup".equals(
                                            m.optString("format"))
                                    || !(fv instanceof Number)
                                    || ((Number) fv).intValue() != 1
                                    || m.optJSONObject("profile")
                                            == null) {
                                entryInvalid = true;
                            }
                            org.json.JSONObject prof =
                                    m.optJSONObject("profile");
                            if (prof != null) {
                                name = prof.optString("name", name);
                                // entry 须为字符串且为 www/ 内安全
                                // 相对路径（同桌面/tools 口径）：
                                // 非字符串不靠 optString 强转洗白，
                                // 穿越/绝对/反斜杠声明整包拒绝，
                                // 不弹恢复确认。unpackFullBackup
                                // 内还有同口径复检。
                                if (prof.has("entry")
                                        && !prof.isNull("entry")) {
                                    Object rawEntry = prof.opt("entry");
                                    if (rawEntry instanceof String
                                            && ((String) rawEntry)
                                                    .isEmpty()) {
                                        entryHint = null;
                                    } else if (rawEntry
                                            instanceof String) {
                                        entryHint = ProfileSnapshots
                                                .safeBackupEntry(
                                                        (String) rawEntry);
                                        entryInvalid = entryHint == null;
                                    } else {
                                        entryInvalid = true;
                                    }
                                }
                            }
                            org.json.JSONObject c =
                                    m.optJSONObject("contents");
                            detail = "来源平台 "
                                    + m.optString("sourcePlatform")
                                    + "，localStorage "
                                    + (c == null ? 0 : c.optInt(
                                            "localStorageEntries"))
                                    + " 条，IndexedDB "
                                    + (c == null ? 0 : c.optInt(
                                            "indexedDBRecords"))
                                    + " 条，Cookie "
                                    + (c == null ? 0 : c.optInt("cookies"))
                                    + " 个。\n" + detail;
                        } catch (Exception e) {
                            entryInvalid = true;
                        }
                        if (entryInvalid) {
                            importing = false;
                            deleteStaged(ready);
                            rollbackImportTarget();
                            log("full backup entry unsafe, refused");
                            Toast.makeText(this,
                                    "完整备份包的入口页路径不安全，已拒绝恢复",
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        final String fEntryHint = entryHint;
                        builder()
                                .setTitle("从完整备份恢复「" + name + "」？")
                                .setMessage(detail)
                                .setPositiveButton("恢复", (d, i) ->
                                        executeImport(source, () -> {
                                            Profiles.Profile target =
                                                    importTarget();
                                            ProfileSnapshots.FullBackup fb =
                                                    ProfileSnapshots
                                                            .unpackFullBackup(
                                                                    ready.file,
                                                                    profiles.profileDir(target.id),
                                                                    fEntryHint);
                                            Importer.Result r =
                                                    new Importer.Result();
                                            r.entry = fb.entry;
                                            r.fileCount = fb.fileCount;
                                            r.manifest = null;
                                            return r;
                                        }, ready.file))
                                .setNegativeButton(R.string.cancel,
                                        (d, i) -> {
                                            importing = false;
                                            deleteStaged(ready);
                                            rollbackImportTarget();
                                        })
                                .setOnCancelListener(d -> {
                                    importing = false;
                                    deleteStaged(ready);
                                    rollbackImportTarget();
                                })
                                .show();
                        return;
                    }
                    if (peek.manifest == null) {
                        if (ready.stardock) {
                            importing = false;
                            deleteStaged(ready);
                            rollbackImportTarget();
                            log("stardock without manifest refused");
                            Toast.makeText(this,
                                    R.string.pkg_no_manifest,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        // Plain ZIP without manifest: undeclared
                        // confirmation, default-deny sensitive
                        // permissions — not a silent bypass of the
                        // .stardock permission dialog.
                        showUndeclaredConfirm(() ->
                                executeImport(source,
                                        () -> newImporter()
                                                .importZipFile(
                                                        ready.file,
                                                        importProgress(),
                                                        null),
                                        ready.file),
                            () -> {
                                importing = false;
                                deleteStaged(ready);
                                rollbackImportTarget();
                                log("undeclared zip import rejected");
                            });
                        return;
                    }
                    if (peek.manifest.requiresNewerApp(
                            currentVersionName())) {
                        importing = false;
                        deleteStaged(ready);
                        rollbackImportTarget();
                        log("pkg minAppVersion refused "
                                + peek.manifest.minAppVersion);
                        Toast.makeText(this, getString(
                                R.string.pkg_min_app,
                                peek.manifest.minAppVersion,
                                currentVersionName()),
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    showPackageConfirm(source, ready, peek);
                });
            } catch (final Throwable e) {
                final StagedImport failed = staged;
                runOnUiThread(() -> {
                    importing = false;
                    activeImporter = null;
                    deleteStaged(failed);
                    rollbackImportTarget();
                    if (destroyed) return;
                    dialog.dismiss();
                    log("import staging failed " + source + " "
                            + e.getMessage());
                    haptic(root, rejectHaptic());
                    Toast.makeText(this, importErrorMessage(e),
                            Toast.LENGTH_LONG).show();
                });
            }
        }, "stardock-import-stage");
        importThread.setPriority(perfEffective <= PerfPolicy.MODE_ECO
                ? Thread.MIN_PRIORITY + 2 : Thread.NORM_PRIORITY);
        importThread.start();
    }

    private static void deleteStaged(StagedImport staged) {
        if (staged != null && staged.file != null) {
            //noinspection ResultOfMethodCallIgnored
            staged.file.delete();
        }
    }

    /** Copy a stream into the import staging cache file (capped). */
    private File copyToImportTemp(InputStream in) throws Exception {
        File dir = new File(getCacheDir(), "import-staging");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File temp = File.createTempFile("pkg-", ".tmp", dir);
        long total = 0;
        long sinceSpace = 0;
        long deadline = System.currentTimeMillis()
                + 10L * 60 * 1000;
        byte[] buf = new byte[128 * 1024];
        try (OutputStream out = new java.io.BufferedOutputStream(
                new FileOutputStream(temp), 128 * 1024)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new Exception("IMPORT_CANCELLED");
                }
                if (System.currentTimeMillis() > deadline) {
                    throw new Exception("import timed out");
                }
                total += n;
                if (total > Importer.MAX_TOTAL_BYTES) {
                    throw new Exception("ZIP_TOO_LARGE");
                }
                sinceSpace += n;
                if (sinceSpace >= 16L * 1024 * 1024) {
                    sinceSpace = 0;
                    long usable = dir.getUsableSpace();
                    if (usable > 0 && usable
                            < Importer.SPACE_RESERVE_BYTES) {
                        throw new Exception("ZIP_NO_SPACE");
                    }
                }
                out.write(buf, 0, n);
            }
        } catch (Throwable e) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            if (e instanceof Exception) throw (Exception) e;
            throw new Exception(e);
        }
        return temp;
    }

    /** Sniff a staged file's first bytes: ZIP magic, HTML
     *  features, or unknown (QuickConnect.sniffContentKind). */
    private static int sniffStagedKind(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] head = new byte[8192];
            int read = 0;
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n < 0) break;
                read += n;
            }
            return QuickConnect.sniffContentKind(head, read);
        } catch (Exception e) {
            return QuickConnect.FILE_UNKNOWN;
        }
    }

    /** Glyph shown in the permission row's glass disc. */
    private static String permGlyph(String perm) {
        if (perm == null) return "?";
        switch (perm) {
            case PackageManifest.PERM_NETWORK: return "↗";
            case PackageManifest.PERM_LAN: return "◎";
            case PackageManifest.PERM_STORAGE: return "▣";
            case PackageManifest.PERM_CAMERA: return "◉";
            case PackageManifest.PERM_MICROPHONE: return "♪";
            case PackageManifest.PERM_LOCATION: return "●";
            case PackageManifest.PERM_CLIPBOARD: return "⎘";
            case PackageManifest.PERM_DOWNLOADS: return "⬇";
            case PackageManifest.PERM_NOTIFICATIONS: return "◐";
            case PackageManifest.PERM_SENSORS: return "∿";
            case PackageManifest.PERM_BLUETOOTH: return "ᛒ";
            case PackageManifest.PERM_NFC: return "≋";
            case PackageManifest.PERM_SECURE_STORE: return "⚿";
            case PackageManifest.PERM_BACKGROUND_SYNC: return "↻";
            case PackageManifest.PERM_FILES: return "▤";
            case PackageManifest.PERM_PHOTOS: return "▦";
            default: return "?";
        }
    }

    /** One-line permission explanation for the confirm dialog. */
    private String permDesc(String perm) {
        if (perm == null) return "";
        switch (perm) {
            case PackageManifest.PERM_NETWORK:
                return getString(R.string.pkg_perm_network_desc);
            case PackageManifest.PERM_LAN:
                return getString(R.string.pkg_perm_lan_desc);
            case PackageManifest.PERM_STORAGE:
                return getString(R.string.pkg_perm_storage_desc);
            case PackageManifest.PERM_CAMERA:
                return getString(R.string.pkg_perm_camera_desc);
            case PackageManifest.PERM_MICROPHONE:
                return getString(R.string.pkg_perm_microphone_desc);
            case PackageManifest.PERM_LOCATION:
                return getString(R.string.pkg_perm_location_desc);
            case PackageManifest.PERM_CLIPBOARD:
                return getString(R.string.pkg_perm_clipboard_desc);
            case PackageManifest.PERM_DOWNLOADS:
                return getString(R.string.pkg_perm_downloads_desc);
            case PackageManifest.PERM_NOTIFICATIONS:
                return getString(
                        R.string.pkg_perm_notifications_desc);
            case PackageManifest.PERM_SENSORS:
                return getString(R.string.pkg_perm_sensors_desc);
            case PackageManifest.PERM_BLUETOOTH:
                return getString(R.string.pkg_perm_bluetooth_desc);
            case PackageManifest.PERM_NFC:
                return getString(R.string.pkg_perm_nfc_desc);
            case PackageManifest.PERM_SECURE_STORE:
                return getString(R.string.pkg_perm_secure_store_desc);
            case PackageManifest.PERM_BACKGROUND_SYNC:
                return getString(
                        R.string.pkg_perm_background_sync_desc);
            case PackageManifest.PERM_FILES:
                return getString(R.string.pkg_perm_files_desc);
            case PackageManifest.PERM_PHOTOS:
                return getString(R.string.pkg_perm_photos_desc);
            default:
                return "";
        }
    }

    /** Rounded-corner clip + glass backing for package icons. */
    private void applyRoundedIcon(ImageView icon, int radiusDp) {
        final int radius = dp(radiusDp);
        icon.setBackground(Glass.surface(glassSpec(radiusDp, true)));
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(), radius);
            }
        });
        icon.setElevation(dp(4));
    }

    /**
     * Gentle staggered entrance (fade + rise) for dialog/sheet
     * rows; a no-op when the system animator scale is off.
     */
    private void staggerIn(List<View> views) {
        if (!decorAnimationsEnabled()) return;
        int index = 0;
        for (View view : views) {
            // 1.8.2: cap animated rows; a long profile list used
            // to spawn an animator per row. Rows past the cap are
            // simply settled (they are below the fold anyway).
            if (index >= PerfPolicy.sheetStaggerMaxRows(
                    perfEffective)) break;
            view.setAlpha(0.35f); // visible while tappable, no blind taps
            view.setTranslationY(dp(14));
            view.animate().alpha(1f).translationY(0f)
                    .setStartDelay(Math.min(index, 10) * 45L)
                    .setDuration(320)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            index++;
        }
    }

    /** Glass pill label (version / author / LAN badge). */
    private TextView glassPill(String label, int color) {
        TextView pill = text(label, 12, color);
        pill.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        pill.setBackground(Glass.surface(glassSpec(999, true)));
        pill.setPadding(dp(12), dp(5), dp(12), dp(5));
        pill.setMinHeight(dp(28));
        pill.setGravity(Gravity.CENTER);
        return pill;
    }

    /**
     * Package confirmation dialog (1.6): rounded glass icon, name,
     * version/author pills, description, LAN badge and the full
     * declared permission list as glass rows (glyph disc + label +
     * explanation, >=56dp). Confirm imports; cancel deletes the
     * staged file and imports nothing. Colours come from the
     * theme-aware ink/accent/amber helpers, so both dark and light
     * modes keep AA contrast on the glass dialog surface.
     */
    private void showPackageConfirm(final String source,
                                    final StagedImport staged,
                                    final Importer.Peek peek) {
        final PackageManifest manifest = peek.manifest;
        final List<View> animated = new ArrayList<>();
        LinearLayout col = sheetColumn();

        ImageView icon = new ImageView(this);
        Bitmap iconBitmap = decodeIcon(peek.iconBytes);
        if (iconBitmap != null) {
            icon.setImageBitmap(iconBitmap);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        } else {
            icon.setImageResource(R.drawable.ic_launcher_foreground);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setPadding(dp(10), dp(10), dp(10), dp(10));
        }
        icon.setContentDescription(manifest.name);
        applyRoundedIcon(icon, 22);
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(dp(84), dp(84));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        iconLp.bottomMargin = dp(10);
        col.addView(icon, iconLp);
        animated.add(icon);

        TextView title = text(getString(R.string.pkg_import_title),
                13, accentText());
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.08f);
        col.addView(title, matchWrap(0, 0, 0, dp(2)));
        animated.add(title);
        TextView name = text(manifest.name, 22, ink());
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        name.setGravity(Gravity.CENTER);
        col.addView(name, matchWrap(0, 0, 0, dp(8)));
        animated.add(name);

        // Version / author / LAN pills, centred as one row.
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER);
        if (manifest.version != null) {
            pills.addView(glassPill(getString(R.string.pkg_version,
                    manifest.version), ink()));
        }
        if (manifest.author != null) {
            TextView authorPill = glassPill(getString(
                    R.string.pkg_author, manifest.author), ink2());
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(8);
            pills.addView(authorPill, lp);
        }
        if (manifest.isLan()) {
            TextView lanPill = glassPill("◎ " + getString(
                    R.string.pkg_lan_badge) + " · " + getString(
                    manifest.lanRequired
                            ? R.string.pkg_lan_required
                            : R.string.pkg_lan_supported),
                    amberText());
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(8);
            pills.addView(lanPill, lp);
        }
        if (pills.getChildCount() > 0) {
            col.addView(pills, matchWrap(0, 0, 0, dp(10)));
            animated.add(pills);
        }
        if (manifest.isLan() && manifest.lanProtocol != null) {
            TextView protocol = text(getString(
                    R.string.pkg_lan_protocol, manifest.lanProtocol),
                    12, ink2());
            protocol.setGravity(Gravity.CENTER);
            col.addView(protocol, matchWrap(0, 0, 0, dp(8)));
            animated.add(protocol);
        }
        if (manifest.description != null) {
            TextView desc = text(manifest.description, 14, ink2());
            desc.setLineSpacing(0, 1.35f);
            col.addView(desc, matchWrap(0, 0, 0, dp(10)));
            animated.add(desc);
        }
        if (manifest.themeColor != null) {
            LinearLayout themeRow = new LinearLayout(this);
            themeRow.setOrientation(LinearLayout.HORIZONTAL);
            themeRow.setGravity(Gravity.CENTER_VERTICAL);
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            try {
                dotBg.setColor(Color.parseColor(manifest.themeColor));
            } catch (Exception ignored) {
            }
            dotBg.setStroke(dp(1), ink2());
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams dotLp =
                    new LinearLayout.LayoutParams(dp(18), dp(18));
            dotLp.rightMargin = dp(8);
            themeRow.addView(dot, dotLp);
            themeRow.addView(text(getString(
                    R.string.pkg_theme_color, manifest.themeColor),
                    13, ink2()));
            col.addView(themeRow, matchWrap(0, 0, 0, dp(10)));
            animated.add(themeRow);
        }

        TextView permsTitle = text(
                getString(R.string.pkg_permissions_title), 13, ink());
        permsTitle.setTypeface(Typeface.create(
                "sans-serif", Typeface.BOLD));
        col.addView(permsTitle, matchWrap(dp(4), dp(2), 0, dp(8)));
        animated.add(permsTitle);
        boolean anyPerm = false;
        for (String perm : PackageManifest.ALL_PERMISSIONS) {
            if (!manifest.hasPermission(perm)) continue;
            anyPerm = true;
            LinearLayout row = permissionRow(permGlyph(perm),
                    permLabel(perm), permDesc(perm), accentText());
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
            animated.add(row);
        }
        if (manifest.networkAllowlist != null) {
            anyPerm = true;
            col.addView(permissionRow("↗", "联网范围",
                    "仅 " + String.join("、",
                            manifest.networkAllowlist),
                    accentText()), matchWrap(0, 0, 0, dp(8)));
        } else if (manifest.hasPermission(
                PackageManifest.PERM_NETWORK)) {
            col.addView(permissionRow("↗", "联网范围",
                    "可连接任意服务器（未声明域名白名单）",
                    dangerText()), matchWrap(0, 0, 0, dp(8)));
        }
        // 更新/重导入 diff：同 id 旧配置逐项对比，新增敏感单独警示
        if (manifest.pkgId != null) {
            for (Profiles.Profile old : profiles.list) {
                if (old.pkg == null
                        || !manifest.pkgId.equals(old.pkg.pkgId)) {
                    continue;
                }
                PermissionCore.Diff diff = PermissionCore.diff(
                        old.pkg.declaredPermissions(),
                        manifest.declaredPermissions(),
                        old.pkg.networkAllowlist,
                        manifest.networkAllowlist);
                if (!diff.added.isEmpty()) {
                    StringBuilder names = new StringBuilder();
                    for (String perm : diff.added) {
                        if (names.length() > 0) names.append("、");
                        names.append(permLabel(perm));
                    }
                    col.addView(permissionRow("⚠", "新增权限",
                            names + (diff.addedSensitive.isEmpty()
                                    ? "" : "（含敏感权限，导入即授予，可在权限区随时撤销）"),
                            dangerText()), matchWrap(0, 0, 0, dp(8)));
                }
                if (!diff.removed.isEmpty()) {
                    StringBuilder names = new StringBuilder();
                    for (String perm : diff.removed) {
                        if (names.length() > 0) names.append("、");
                        names.append(permLabel(perm));
                    }
                    col.addView(permissionRow("✓", "移除权限",
                            names.toString(), accentText()),
                            matchWrap(0, 0, 0, dp(8)));
                }
                if ("loosened".equals(diff.allowlistChange)) {
                    col.addView(permissionRow("⚠", "联网范围放宽",
                            "较已导入版本可连接更多域名",
                            dangerText()), matchWrap(0, 0, 0, dp(8)));
                }
                break;
            }
        }
        for (String perm : manifest.unknownPermissions) {
            anyPerm = true;
            LinearLayout row = permissionRow("?",
                    getString(R.string.pkg_unknown_permission, perm),
                    "", dangerText());
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
            animated.add(row);
        }
        if (manifest.unknownPermissionsOverflow > 0) {
            anyPerm = true;
            LinearLayout row = permissionRow("?",
                    getString(R.string.pkg_unknown_more,
                            manifest.unknownPermissionsOverflow),
                    "", dangerText());
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
            animated.add(row);
        }
        if (!anyPerm) {
            LinearLayout row = permissionRow("✓",
                    getString(R.string.pkg_permissions_none), "",
                    accentText());
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
            animated.add(row);
        }
        if (manifest.isEncrypted()) {
            // Official curated package: say so up front, and that
            // a licence key bound to this device is needed. Plain
            // packages never see this row (never gated).
            LinearLayout row = permissionRow("🔒",
                    getString(R.string.pkg_encrypted_title),
                    getString(R.string.pkg_encrypted_desc),
                    amberText());
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
            animated.add(row);
        }
        String provLine = manifest.provSource != null
            ? getString(R.string.pkg_provenance, manifest.provSource,
                manifest.provSharedBy == null ? "-" : manifest.provSharedBy,
                manifest.provSharedAt == null ? "-" : manifest.provSharedAt,
                manifest.provSha256 == null ? "-"
                    : manifest.provSha256.substring(0,
                        Math.min(12, manifest.provSha256.length())))
            : getString(R.string.pkg_provenance_unknown);
        TextView provView = text(provLine, 12, ink2());
        provView.setLineSpacing(0, 1.3f);
        col.addView(provView, matchWrap(dp(4), dp(2), 0, dp(4)));
        animated.add(provView);
        TextView note = text(getString(
                R.string.pkg_permissions_note), 12, ink2());
        note.setLineSpacing(0, 1.3f);
        col.addView(note, matchWrap(dp(4), dp(2), 0, dp(4)));
        animated.add(note);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        final boolean[] decided = {false};
        Runnable reject = () -> {
            if (decided[0]) return;
            decided[0] = true;
            importing = false;
            deleteStaged(staged);
            rollbackImportTarget();
            log("pkg import rejected " + manifest.name);
            Toast.makeText(this, R.string.import_cancelled,
                    Toast.LENGTH_SHORT).show();
        };
        AlertDialog dialog = builder().setView(scroll)
                .setPositiveButton(R.string.import_action, (d, i) -> {
                    if (decided[0]) return;
                    decided[0] = true;
                    beginPackageImport(source, staged, peek);
                })
                .setNegativeButton(R.string.cancel,
                        (d, i) -> reject.run())
                .setOnCancelListener(d -> reject.run())
                .create();
        showDialogSafely(dialog);
        // Icon pops in, rows cascade; dialog window animation
        // (StarDockDialogAnim) handles the surface itself.
        if (animationsEnabled()) {
            icon.setScaleX(0.82f);
            icon.setScaleY(0.82f);
            icon.animate().scaleX(1f).scaleY(1f)
                    .setDuration(380)
                    .setInterpolator(
                            new DecelerateInterpolator())
                    .start();
        }
        staggerIn(animated);
    }


    private KeyVault vault() {
        if (keyVault == null) keyVault = new KeyVault(this);
        return keyVault;
    }

    /**
     * Confirmed package import. Plain packages import directly
     * (never gated). Encrypted official packages: reuse the
     * device-bound licence key when this device already has one;
     * otherwise ask for the .key file / key code, explaining that
     * a licence from another device does not work here.
     * importing stays true across the whole flow.
     */
    private void beginPackageImport(final String source,
                                    final StagedImport staged,
                                    final Importer.Peek peek) {
        PackageManifest manifest = peek.manifest;
        if (manifest == null || !manifest.isEncrypted()) {
            executeImport(source, () -> newImporter()
                    .importZipFile(staged.file,
                            importProgress(), manifest),
                    staged.file);
            return;
        }
        KeyVault.Result stored = vault().get(
                PackageCrypto.storageId(manifest));
        if (stored.state == KeyVault.State.FOUND) {
            log("pkg encrypted: using device-bound key fp="
                    + PackageCrypto.fingerprint(stored.key));
            attemptEncryptedImport(source, staged, peek,
                    null, null, stored.key);
        } else if (stored.state == KeyVault.State.INVALIDATED) {
            log("pkg encrypted: stored key invalidated on this "
                    + "device (bound elsewhere)");
            showPackageKeyDialog(source, staged, peek,
                    getString(R.string.pkg_key_invalidated));
        } else {
            showPackageKeyDialog(source, staged, peek, null);
        }
    }

    /** Stable per-device fingerprint string for device-bound
     *  official packages. ANDROID_ID is scoped to this app's
     *  signing key + user, survives reinstall with same signature,
     *  and is not a hardware serial. The user shares it with the
     *  author, who binds the package to its SHA-256. */
    private String deviceFingerprint() {
        try {
            String id = android.provider.Settings.Secure.getString(
                    getContentResolver(),
                    android.provider.Settings.Secure.ANDROID_ID);
            return id == null || id.isEmpty() ? null
                    : "android:" + id;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Licence secret -> content key. .enc format: the secret IS
     * the content key. Chunked format: HKDF + unwrap the CEK from
     * the manifest (device-bound packages check this device's
     * fingerprint first). Null = wrong secret; device mismatch
     * throws IOException(ERR_DEVICE_MISMATCH).
     */
    private byte[] contentKeyFor(byte[] secret,
                                 PackageManifest manifest)
            throws java.io.IOException {
        if (secret == null) return null;
        if (!manifest.isChunkedEncrypted()) return secret;
        return PackageCrypto.unwrapContentKey(secret, manifest,
                deviceFingerprint());
    }

    /**
     * Resolve (when material is given) + verify a licence key off
     * the UI thread, then import. A wrong key re-opens the key
     * dialog with the staged package kept, so the user can retry
     * without picking the package again. Verified keys are stored
     * device-bound (KeyVault) for the next import on this device.
     */
    private void attemptEncryptedImport(final String source,
                                        final StagedImport staged,
                                        final Importer.Peek peek,
                                        final String code,
                                        final byte[] fileBytes,
                                        final byte[] directKey) {
        final PackageManifest manifest = peek.manifest;
        new Thread(() -> {
            byte[] secret = directKey != null ? directKey
                    : PackageCrypto.resolveKey(code, fileBytes,
                            manifest);
            byte[] contentKey = null;
            boolean deviceMismatch = false;
            try {
                contentKey = contentKeyFor(secret, manifest);
            } catch (java.io.IOException e) {
                deviceMismatch = PackageCrypto.ERR_DEVICE_MISMATCH
                        .equals(e.getMessage());
            }
            boolean ok = contentKey != null
                    && Importer.verifyPackageKey(
                            staged.file, manifest, contentKey);
            final byte[] verifiedSecret = ok ? secret : null;
            final byte[] verifiedKey = ok ? contentKey : null;
            final boolean mismatch = deviceMismatch;
            final String fp = PackageCrypto.fingerprint(secret);
            if (!ok) {
                PackageCrypto.wipe(secret);
                if (contentKey != secret) {
                    PackageCrypto.wipe(contentKey);
                }
            }
            runOnUiThread(() -> {
                if (destroyed) {
                    importing = false;
                    deleteStaged(staged);
                    rollbackImportTarget();
                    PackageCrypto.wipe(verifiedSecret);
                    if (verifiedKey != verifiedSecret) {
                        PackageCrypto.wipe(verifiedKey);
                    }
                    return;
                }
                if (!ok) {
                    log("pkg encrypted: key rejected fp=" + fp
                            + (mismatch ? " device-mismatch" : ""));
                    showPackageKeyDialog(source, staged, peek,
                            getString(mismatch
                                    ? R.string.pkg_device_mismatch
                                    : R.string.pkg_key_invalid));
                    return;
                }
                // Store the licence secret (device-bound in the
                // vault); the CEK is re-derived on each import.
                vault().put(PackageCrypto.storageId(manifest),
                        verifiedSecret);
                if (verifiedKey != verifiedSecret) {
                    PackageCrypto.wipe(verifiedSecret);
                }
                log("pkg encrypted: key verified fp="
                        + PackageCrypto.fingerprint(verifiedKey));
                executeImport(source, () -> {
                    try {
                        return newImporter().importZipFile(
                                staged.file, importProgress(),
                                manifest, verifiedKey);
                    } finally {
                        PackageCrypto.wipe(verifiedKey);
                    }
                }, staged.file);
            });
        }, "stardock-pkg-key").start();
    }

    /**
     * Licence prompt for an encrypted official package: paste a
     * key code, or pick the .key file. Cancelling deletes the
     * staged package and imports nothing (previous site intact).
     */
    private void showPackageKeyDialog(final String source,
                                      final StagedImport staged,
                                      final Importer.Peek peek,
                                      String message) {
        LinearLayout col = sheetColumn();
        TextView title = text(
                getString(R.string.pkg_key_title), 18, ink());
        title.setTypeface(Typeface.create(
                "sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(8)));
        String bodyText = message != null ? message
                : getString(R.string.pkg_key_body,
                        peek.manifest.name);
        if (peek.manifest.isChunkedEncrypted()
                && "device".equals(
                        peek.manifest.encBindingType)) {
            bodyText += "\n" + getString(
                    R.string.pkg_device_fingerprint,
                    String.valueOf(deviceFingerprint()));
        }
        TextView body = text(bodyText, 14, ink2());
        body.setLineSpacing(0, 1.3f);
        col.addView(body, matchWrap(0, 0, 0, dp(12)));
        final EditText input = glassInput(
                getString(R.string.pkg_key_hint), false);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        col.addView(input, matchWrap(0, 0, 0, dp(4)));
        final boolean[] decided = {false};
        Runnable reject = () -> {
            if (decided[0]) return;
            decided[0] = true;
            importing = false;
            deleteStaged(staged);
            rollbackImportTarget();
            log("pkg encrypted: key prompt cancelled");
            Toast.makeText(this, R.string.import_cancelled,
                    Toast.LENGTH_SHORT).show();
        };
        AlertDialog dialog = builder().setView(col)
                .setPositiveButton(R.string.import_action, (d, i) -> {
                    if (decided[0]) return;
                    decided[0] = true;
                    String code = input.getText() == null ? ""
                            : input.getText().toString();
                    attemptEncryptedImport(source, staged, peek,
                            code, null, null);
                })
                .setNeutralButton(R.string.pkg_key_pick_file,
                        (d, i) -> {
                            if (decided[0]) return;
                            decided[0] = true;
                            pendingKeySource = source;
                            pendingKeyStaged = staged;
                            pendingKeyPeek = peek;
                            pickKeyFile(source, staged, peek);
                        })
                .setNegativeButton(R.string.cancel,
                        (d, i) -> reject.run())
                .setOnCancelListener(d -> reject.run())
                .create();
        if (!showDialogSafely(dialog)) {
            // Suppressed (finishing/destroyed): nothing will ever
            // clear the importing flag or the staged file.
            importing = false;
            deleteStaged(staged);
            rollbackImportTarget();
        }
    }

    private void pickKeyFile(final String source,
                             final StagedImport staged,
                             final Importer.Peek peek) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_PKG_KEY);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(
                        Intent.ACTION_GET_CONTENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType("*/*");
                startActivityForResult(fallback, REQ_PKG_KEY);
            } catch (Exception e2) {
                pendingKeySource = null;
                pendingKeyStaged = null;
                pendingKeyPeek = null;
                log("key picker failed " + e2.getMessage());
                showPackageKeyDialog(source, staged, peek,
                        getString(R.string.pkg_key_picker_failed));
            }
        }
    }

    static boolean isKeyFileName(String name) {
        return name != null && name.toLowerCase(
                java.util.Locale.ROOT).endsWith(".key");
    }

    /** Read a .key candidate, capped; null when unreadable or
     *  over the key-file size limit. Blocking: call off-UI. */
    private byte[] readKeyBytes(Uri uri) {
        try (InputStream in = getContentResolver()
                .openInputStream(uri)) {
            if (in == null) return null;
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n
                        > PackageCrypto.MAX_KEY_FILE_BYTES) {
                    return null;
                }
                out.write(buf, 0, n);
            }
            return out.size() == 0 ? null : out.toByteArray();
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Key-first import: parse a .key file and store its licence
     * secret device-bound (KeyVault), so importing the matching
     * encrypted package afterwards needs no key prompt. A bad
     * file is a clear dialog, never a crash and never a partial
     * store. onStored (nullable) runs on the UI thread after a
     * successful store — used when package+key arrive together.
     */
    private void importKeyUri(final Uri uri,
                              final Runnable onStored) {
        new Thread(() -> {
            PackageCrypto.ParsedKey parsed =
                    PackageCrypto.parseKeyFile(readKeyBytes(uri));
            runOnUiThread(() -> {
                if (destroyed) return;
                if (parsed == null) {
                    log("pkg key-first: invalid key file");
                    builder().setTitle(
                                    R.string.pkg_key_import_title)
                            .setMessage(
                                    R.string.pkg_key_file_invalid)
                            .setPositiveButton(R.string.ok, null)
                            .show();
                    return;
                }
                vault().put(PackageCrypto
                        .storageIdForDistribution(
                                parsed.distributionId),
                        parsed.secret);
                PackageCrypto.wipe(parsed.secret);
                log("pkg key-first: licence stored");
                if (onStored != null) {
                    onStored.run();
                } else {
                    builder().setTitle(
                                    R.string.pkg_key_import_title)
                            .setMessage(
                                    R.string.pkg_key_imported)
                            .setPositiveButton(R.string.ok, null)
                            .show();
                }
            });
        }, "stardock-pkg-key-first").start();
    }

    /** .key file picked (or picker cancelled -> back to prompt). */
    private void onKeyFilePicked(Uri uri) {
        final String source = pendingKeySource;
        final StagedImport staged = pendingKeyStaged;
        final Importer.Peek peek = pendingKeyPeek;
        pendingKeySource = null;
        pendingKeyStaged = null;
        pendingKeyPeek = null;
        if (staged == null || peek == null) return;
        if (destroyed) {
            importing = false;
            deleteStaged(staged);
            rollbackImportTarget();
            return;
        }
        if (uri == null) {
            showPackageKeyDialog(source, staged, peek, null);
            return;
        }
        new Thread(() -> {
            byte[] bytes = null;
            try (InputStream in = getContentResolver()
                    .openInputStream(uri)) {
                if (in != null) {
                    java.io.ByteArrayOutputStream out =
                            new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (out.size() + n
                                > PackageCrypto.MAX_KEY_FILE_BYTES) {
                            out = null;
                            break;
                        }
                        out.write(buf, 0, n);
                    }
                    if (out != null) bytes = out.toByteArray();
                }
            } catch (Throwable e) {
                bytes = null;
            }
            final byte[] keyBytes = bytes;
            runOnUiThread(() -> {
                if (destroyed) {
                    importing = false;
                    deleteStaged(staged);
                    rollbackImportTarget();
                    return;
                }
                if (keyBytes == null || keyBytes.length == 0) {
                    showPackageKeyDialog(source, staged, peek,
                            getString(R.string.pkg_key_invalid));
                    return;
                }
                attemptEncryptedImport(source, staged, peek,
                        null, keyBytes, null);
            });
        }, "stardock-pkg-key-file").start();
    }

    /** One glass permission row: glyph disc + label + explanation. */
    private LinearLayout permissionRow(String glyph, String label,
                                       String desc, int glyphColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Glass.surface(glassSpec(18, false)));
        row.setElevation(dp(2));
        row.setPadding(dp(12), dp(10), dp(14), dp(10));
        row.setMinimumHeight(dp(56));
        row.setContentDescription(desc == null || desc.isEmpty()
                ? label : label + "，" + desc);

        TextView disc = text(glyph, 17, glyphColor);
        disc.setGravity(Gravity.CENTER);
        disc.setBackground(Glass.surface(glassSpec(999, true)));
        disc.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams discLp =
                new LinearLayout.LayoutParams(dp(38), dp(38));
        discLp.rightMargin = dp(12);
        row.addView(disc, discLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView labelView = text(label, 15, ink());
        labelView.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        texts.addView(labelView, matchWrap(0, 0, 0,
                desc == null || desc.isEmpty() ? 0 : dp(2)));
        if (desc != null && !desc.isEmpty()) {
            TextView descView = text(desc, 13, ink2());
            descView.setLineSpacing(0, 1.25f);
            texts.addView(descView, matchWrap(0, 0, 0, 0));
        }
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** Decode a package icon, sampled down for dialog/list use. */
    private static Bitmap decodeIcon(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            BitmapFactory.Options bounds =
                    new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
                    bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 1;
            while (bounds.outWidth / opts.inSampleSize > 192
                    || bounds.outHeight / opts.inSampleSize > 192) {
                opts.inSampleSize *= 2;
            }
            return BitmapFactory.decodeByteArray(bytes, 0,
                    bytes.length, opts);
        } catch (Throwable e) {
            return null;
        }
    }

    /** File variant of decodeIcon: same sampling, no byte[] copy. */
    private static Bitmap decodeIconFile(File file) {
        try {
            BitmapFactory.Options bounds =
                    new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 1;
            while (bounds.outWidth / opts.inSampleSize > 192
                    || bounds.outHeight / opts.inSampleSize > 192) {
                opts.inSampleSize *= 2;
            }
            return BitmapFactory.decodeFile(
                    file.getAbsolutePath(), opts);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Localized import failure for an error code / exception. */
    private String importErrorMessage(Throwable e) {
        String code = e == null ? null : e.getMessage();
        if ("IMPORT_CANCELLED".equals(code)) {
            return getString(R.string.import_cancelled);
        }
        if ("NO_HTML".equals(code)) {
            return getString(R.string.no_html_in_zip);
        }
        if ("ZIP_EMPTY".equals(code)) {
            return getString(R.string.zip_empty);
        }
        if ("ZIP_TOO_MANY_FILES".equals(code)) {
            return getString(R.string.import_too_many);
        }
        if ("ZIP_TOO_LARGE".equals(code)) {
            return getString(R.string.import_too_large);
        }
        if ("EMPTY_HTML".equals(code)) {
            return getString(R.string.empty_html);
        }
        if ("ZIP_BOMB".equals(code)) {
            return getString(R.string.import_zip_bomb);
        }
        if ("ZIP_NO_SPACE".equals(code)) {
            return getString(R.string.import_no_space);
        }
        if (PackageManifest.ERR_INVALID.equals(code)) {
            return getString(R.string.pkg_manifest_invalid);
        }
        if (PackageManifest.ERR_FORMAT.equals(code)) {
            return getString(R.string.pkg_format_unsupported);
        }
        if ("PKG_ENTRY_MISSING".equals(code)) {
            return getString(R.string.pkg_entry_missing);
        }
        if ("PKG_NOT_ARCHIVE".equals(code)) {
            return getString(R.string.pkg_not_archive);
        }
        if (PackageCrypto.ERR_KEY_REQUIRED.equals(code)) {
            return getString(R.string.pkg_key_required);
        }
        if (PackageCrypto.ERR_KEY_INVALID.equals(code)) {
            return getString(R.string.pkg_key_invalid);
        }
        if (PackageCrypto.ERR_DEVICE_MISMATCH.equals(code)) {
            return getString(R.string.pkg_device_mismatch);
        }
        if (PackageCrypto.ERR_ENC_UNSUPPORTED.equals(code)) {
            return getString(R.string.pkg_encryption_unsupported);
        }
        if (PackageCrypto.ERR_ENC_INVALID.equals(code)) {
            return getString(R.string.pkg_encryption_invalid);
        }
        if ("PKG_DUPLICATE_ENTRY".equals(code)) {
            return getString(R.string.import_duplicate_entry);
        }
        if ("ZIP_TOO_DEEP".equals(code)) {
            return getString(R.string.import_too_deep);
        }
        return getString(R.string.import_failed,
                String.valueOf(code));
    }

    /**
     * Run an import task with progress; importing must already be
     * true. tempToDelete (staged archive) is removed afterwards.
     * On success the profile records the package manifest (the
     * undeclared-defaults record for plain imports, clearing any
     * previous package identity) and the
     * storage gate is re-applied before the site loads.
     */
    private void executeImport(final String source,
                               final ImportTask task,
                               final File tempToDelete) {
        final AlertDialog dialog = showProgress();
        importThread = new Thread(() -> {
            try {
                Importer.Result r;
                // Serialise with DevPush/QR imports: one staging
                // directory per profile, never two writers.
                synchronized (importLock) {
                    r = task.run();
                }
                runOnUiThread(() -> {
                    importing = false;
                    activeImporter = null;
                    if (tempToDelete != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tempToDelete.delete();
                    }
                    // Land in the import target: the current
                    // profile, or the brand-new one a shared/
                    // opened file defaulted to.
                    final Profiles.Profile target = importTarget();
                    final boolean intoOther = !target.id
                            .equals(current.id);
                    clearImportTarget();
                    if (destroyed) return;
                    dialog.dismiss();
                    if (profiles.byId(target.id) == null) {
                        log("import finished for removed profile");
                        Toast.makeText(this,
                                "导入目标配置已被删除，导入未生效",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    profileIconCache.remove(target.id);
                    target.entry = r.entry;
                    // Plain import: record undeclared defaults
                    // instead of null-as-unrestricted.
                    target.pkg = r.manifest != null ? r.manifest
                            : PackageManifest.undeclaredDefaults();
                    if (r.manifest != null && target.name == null) {
                        target.name = Profiles.normalizeName(
                                r.manifest.name);
                    }
                    target.updatedAt = System.currentTimeMillis();
                    if (!profiles.save()) {
                        // 站点已换入但元数据没落盘：明确报错，
                        // 不报导入成功（重启后入口可能回退）。
                        log("import save failed target=" + target.id);
                        Toast.makeText(this,
                                "导入已写入站点，但配置保存失败，"
                                        + "请重试导入或重启后再看",
                                Toast.LENGTH_LONG).show();
                        refreshGuide();
                        return;
                    }
                    recordRecentImport(target, source, r);
                    if (intoOther) {
                        // New profile: its files are already in
                        // its own directory; switching restarts
                        // the process so WebView data (storage /
                        // cookies / cache) is isolated too, and
                        // lands straight on the imported site.
                        suspendedStore.removeForProfile(target.id);
                        suspendedSignature = "";
                        refreshGuide();
                        haptic(root, confirmHaptic());
                        log("import ok " + source + " files="
                                + r.fileCount + " entry=" + r.entry
                                + " newProfile=" + target.id);
                        Toast.makeText(this, getString(
                                R.string.import_success,
                                r.fileCount, r.entry),
                                Toast.LENGTH_LONG).show();
                        announce(getString(R.string.import_success,
                                r.fileCount, r.entry));
                        switchProfile(target);
                        return;
                    }
                    prefs.edit().remove(lastUrlKey())
                            .remove(suspendedKey()).commit();
                    // Importing over a profile invalidates its
                    // suspended previews (they pointed at the old site).
                    suspendedStore.removeForProfile(current.id);
                    suspendedSignature = "";
                    pageClosed = false;
                    homeShown = false;
                    invalidateBridgeSession();
                    sdSessionApproved.clear();
                    site = new LocalSite(profiles.wwwDir(current.id), current.entry);
                    site.setCacheBudgets(perfEffective);
                    refreshGuide();
                    if (ensureWebView()) {
                        applyPackageStorageSettings();
                        if (r.manifest != null
                                && r.manifest.themeColor != null) {
                            applyThemeColor(r.manifest.themeColor);
                        }
                        web.loadUrl(site.entryUrl());
                    }
                    animatePageReveal();
                    haptic(root, confirmHaptic());
                    log("import ok " + source + " files=" + r.fileCount + " entry=" + r.entry
                            + (r.manifest != null
                                    ? " pkg=" + r.manifest.name : ""));
                    Toast.makeText(this,
                            getString(R.string.import_success, r.fileCount, r.entry),
                            Toast.LENGTH_LONG).show();
                    announce(getString(R.string.import_success,
                            r.fileCount, r.entry));
                });
            } catch (final Throwable e) {
                runOnUiThread(() -> {
                    importing = false;
                    activeImporter = null;
                    if (tempToDelete != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tempToDelete.delete();
                    }
                    rollbackImportTarget();
                    if (destroyed) return;
                    dialog.dismiss();
                    log("import failed " + source + " " + e.getMessage());
                    haptic(root, rejectHaptic());
                    Toast.makeText(this, importErrorMessage(e),
                            Toast.LENGTH_LONG).show();
                });
            }
        }, "stardock-import");
        importThread.setPriority(perfEffective <= PerfPolicy.MODE_ECO
                ? Thread.MIN_PRIORITY + 2 : Thread.NORM_PRIORITY);
        importThread.start();
    }

    /** Throttled import progress -> dialog label (1.3: the callback
     *  used to be passed null, so big imports looked frozen). */
    private Importer.Progress importProgress() {
        return (name, count) -> {
            long now = System.currentTimeMillis();
            if (now - lastImportProgressAt
                    < PerfPolicy.importProgressIntervalMs(perfEffective)
                    && count % 50 != 0) return;
            lastImportProgressAt = now;
            runOnUiThread(() -> {
                if (importProgressLabel != null && !destroyed) {
                    importProgressLabel.setText(getString(
                            R.string.importing_files, count));
                }
            });
        };
    }

    private Importer newImporter() {
        Importer importer = new Importer(
                profiles.profileDir(importTarget().id));
        activeImporter = importer;
        return importer;
    }

    private AlertDialog showProgress() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(24), dp(24), dp(24), dp(24));
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(
                ColorStateList.valueOf(accentText()));
        col.addView(spinner);
        importProgressLabel = text(getString(R.string.importing), 15, ink());
        importProgressLabel.setGravity(Gravity.CENTER);
        col.addView(importProgressLabel, matchWrap(0, dp(16), 0, 0));
        AlertDialog dialog = builder().setView(col)
                .setCancelable(false)
                .setNegativeButton(R.string.import_cancel, (d, i) -> {
                    // Cooperative cancel: Importer checks between
                    // entries/chunks; staging rollback keeps the old
                    // site. Interrupt alone cannot unblock a socket
                    // read, so disconnect the connection too.
                    if (activeImporter != null) activeImporter.cancel();
                    HttpURLConnection conn = activeImportConn;
                    if (conn != null) conn.disconnect();
                    if (importThread != null) importThread.interrupt();
                    log("import cancel requested");
                })
                .create();
        showDialogSafely(dialog);
        return dialog;
    }

    private void importUri(final Uri uri) {
        if (uri == null) {
            rollbackImportTarget();
            return;
        }
        if (isImporting()) {
            rollbackImportTarget();
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        // Hold the importing flag across the async name/MIME
        // query too: otherwise the user could switch/delete
        // profiles (including the just-created import target)
        // in the gap and the import would land elsewhere.
        // Cleared on the UI thread right before the staged
        // import re-acquires it synchronously.
        importing = true;
        // ContentResolver queries are IPC to another app; a slow
        // or hostile provider must not ANR the main thread.
        Thread query = new Thread(() -> {
            String name = queryDisplayName(uri);
            String mime = null;
            try {
                mime = getContentResolver().getType(uri);
            } catch (Throwable ignored) {
            }
            final String fName = name;
            final String fMime = mime;
            runOnUiThread(() -> {
                importing = false;
                if (!destroyed) {
                    importUriResolved(uri, fName, fMime);
                } else {
                    rollbackImportTarget();
                }
            });
        }, "stardock-import-query");
        query.setDaemon(true);
        query.start();
    }

    private void importUriResolved(final Uri uri, String name,
                                   String mime) {
        if (SkillCenter.isSkillFileName(name)) {
            rollbackImportTarget();
            handleSkillFileUri(uri);
            return;
        }
        if (isKeyFileName(name)) {
            // Picked in the import chooser before its package:
            // store the licence, import nothing else.
            rollbackImportTarget();
            importKeyUri(uri, null);
            return;
        }
        int kind = QuickConnect.fileKind(name, mime);
        if (kind == QuickConnect.FILE_UNKNOWN) {
            rollbackImportTarget();
            log("unsupported file " + name);
            Toast.makeText(this, getString(R.string.unsupported_file, String.valueOf(name)),
                    Toast.LENGTH_LONG).show();
            return;
        }
        // Everything stages to cache first: ZIP / .stardock peek
        // manifest.json and confirm packages before importing
        // (plain ZIP unchanged), and anything whose label may
        // lie (WeChat temp name, lost extension, octet-stream,
        // even a .html that is really a package) is decided by
        // content sniff once staged — ZIP magic + manifest peek
        // for archives, HTML features for pages, refusal for
        // the rest when the label was opaque.
        final boolean archive = kind == QuickConnect.FILE_ARCHIVE;
        beginStagedImport("file " + name, () -> {
            StagedImport staged = new StagedImport();
            staged.displayName = name;
            staged.archive = archive;
            staged.sniffArchive = !archive;
            staged.sniffRefuseUnknown =
                    kind == QuickConnect.FILE_SNIFF;
            staged.stardock =
                    QuickConnect.isStardockFileName(name);
            try (InputStream in =
                         getContentResolver().openInputStream(uri)) {
                if (in == null) throw new Exception("Cannot open file");
                staged.file = copyToImportTemp(in);
            }
            return staged;
        });
    }

    private String queryDisplayName(Uri uri) {
        if (uri == null) return null;
        String name = null;
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Throwable ignored) {
        }
        if (name == null) {
            try {
                name = uri.getLastPathSegment();
            } catch (Throwable ignored) {
            }
        }
        if (name != null && name.length() > 255) {
            name = name.substring(0, 255);
        }
        return name;
    }

    /**
     * 1.6.1 quick import entry points: app shortcuts, ACTION_VIEW
     * (.stardock/.html/.zip + stardock:// deep links) and
     * ACTION_SEND (file or text). Everything funnels into the
     * existing import pipeline and every path asks first — an
     * incoming file/link is never imported or joined silently,
     * and .stardock packages still get their permission dialog
     * inside beginStagedImport().
     */
    private void handleIncoming(Intent intent) {
        try {
            handleIncomingInner(intent);
        } catch (Throwable e) {
            // Malformed share/deep-link extras from another app
            // must never crash the shell (audit 2.6).
            log("incoming intent refused "
                    + e.getClass().getSimpleName());
        }
    }

    private void handleIncomingInner(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;
        boolean handled = true;
        if (ACTION_SHORTCUT_IMPORT.equals(action)) {
            log("shortcut import-file");
            pickImportFile();
        } else if (ACTION_SHORTCUT_PASTE.equals(action)) {
            log("shortcut paste-import");
            showPasteDialog();
        } else if (ACTION_SHORTCUT_SCAN.equals(action)) {
            log("shortcut scan-connect");
            openLanWithMethod(QuickConnect.METHOD_SCAN);
            startQrScan();
        } else if (Intent.ACTION_VIEW.equals(action)) {
            Uri data = intent.getData();
            if (data == null) {
                handled = false;
            } else if ("stardock".equalsIgnoreCase(data.getScheme())) {
                handleDeepLinkText(data.toString());
            } else {
                confirmIncomingFile(data);
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            // Share sheet with several files: import is one site
            // at a time, so only the first file is offered (still
            // confirm-first) — except an encrypted package shared
            // together with its .key: store the key first, then
            // offer the package, so the pair just works.
            java.util.ArrayList<Uri> uris = streamUrisFrom(intent);
            if (uris.size() > 1) {
                confirmIncomingPair(uris);
            } else if (!uris.isEmpty()) {
                confirmIncomingFile(uris.get(0));
            } else {
                handled = false;
            }
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri stream = streamUriFrom(intent);
            if (stream != null) {
                confirmIncomingFile(stream);
            } else {
                CharSequence text = intent.getCharSequenceExtra(
                        Intent.EXTRA_TEXT);
                if (text == null && intent.getClipData() != null
                        && intent.getClipData().getItemCount() > 0) {
                    // getText() only: coerceToText can do IO /
                    // load a URI on the main thread.
                    text = intent.getClipData().getItemAt(0)
                            .getText();
                }
                if (text == null || text.toString().trim().isEmpty()) {
                    handled = false;
                } else {
                    handleSharedText(text.toString());
                }
            }
        } else {
            handled = false;
        }
        if (handled) {
            // Consume the intent so a recreate/restore does not
            // re-prompt for the same share/link/shortcut.
            setIntent(new Intent(this, MainActivity.class));
        }
    }

    /** EXTRA_STREAM, falling back to the first ClipData URI. */
    private Uri streamUriFrom(Intent intent) {
        Uri uri = null;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                uri = intent.getParcelableExtra(Intent.EXTRA_STREAM,
                        Uri.class);
            } else {
                Object extra = intent.getParcelableExtra(
                        Intent.EXTRA_STREAM);
                if (extra instanceof Uri) uri = (Uri) extra;
            }
        } catch (Throwable ignored) {
            uri = null;
        }
        if (uri == null && intent.getClipData() != null) {
            for (int i = 0;
                    i < intent.getClipData().getItemCount(); i++) {
                uri = intent.getClipData().getItemAt(i).getUri();
                if (uri != null) break;
            }
        }
        return uri;
    }

    /** First EXTRA_STREAM entry of an ACTION_SEND_MULTIPLE. */
    private Uri firstStreamUriFrom(Intent intent) {
        try {
            java.util.ArrayList<Uri> list;
            if (Build.VERSION.SDK_INT >= 33) {
                list = intent.getParcelableArrayListExtra(
                        Intent.EXTRA_STREAM, Uri.class);
            } else {
                @SuppressWarnings("deprecation")
                java.util.ArrayList<Uri> raw =
                        intent.getParcelableArrayListExtra(
                                Intent.EXTRA_STREAM);
                list = raw;
            }
            if (list != null) {
                for (Uri uri : list) {
                    if (uri != null) return uri;
                }
            }
        } catch (Throwable ignored) {
        }
        return streamUriFrom(intent);
    }

    /** All EXTRA_STREAM entries of an ACTION_SEND_MULTIPLE. */
    private java.util.ArrayList<Uri> streamUrisFrom(Intent intent) {
        java.util.ArrayList<Uri> out = new java.util.ArrayList<>();
        try {
            java.util.ArrayList<Uri> list;
            if (Build.VERSION.SDK_INT >= 33) {
                list = intent.getParcelableArrayListExtra(
                        Intent.EXTRA_STREAM, Uri.class);
            } else {
                @SuppressWarnings("deprecation")
                java.util.ArrayList<Uri> raw =
                        intent.getParcelableArrayListExtra(
                                Intent.EXTRA_STREAM);
                list = raw;
            }
            if (list != null) {
                for (Uri uri : list) {
                    if (uri != null) out.add(uri);
                }
            }
        } catch (Throwable ignored) {
        }
        if (out.isEmpty()) {
            Uri single = streamUriFrom(intent);
            if (single != null) out.add(single);
        }
        return out;
    }

    /**
     * Several files shared at once. When exactly one is a .key
     * and another is a package/site, confirm once, store the key,
     * then run the normal package confirmation (which now finds
     * the licence already on this device). Anything else keeps
     * the first-file-only behaviour.
     */
    private void confirmIncomingPair(
            final java.util.ArrayList<Uri> uris) {
        Thread query = new Thread(() -> {
            Uri keyUri = null;
            Uri pkgUri = null;
            String pkgName = null;
            for (Uri uri : uris) {
                String name = queryDisplayName(uri);
                if (isKeyFileName(name)) {
                    if (keyUri == null) keyUri = uri;
                } else if (pkgUri == null) {
                    pkgUri = uri;
                    pkgName = name;
                }
            }
            final Uri fKey = keyUri;
            final Uri fPkg = pkgUri;
            final String fName = pkgName == null ? ""
                    : pkgName;
            runOnUiThread(() -> {
                if (destroyed) return;
                if (fKey == null || fPkg == null) {
                    confirmIncomingFile(uris.get(0));
                    return;
                }
                builder().setTitle(R.string.pkg_pair_title)
                        .setMessage(getString(
                                R.string.pkg_pair_body, fName))
                        .setPositiveButton(
                                R.string.pkg_pair_action,
                                (d, i) -> importKeyUri(fKey,
                                        () -> confirmIncomingFile(
                                                fPkg)))
                        .setNegativeButton(R.string.cancel, null)
                        .show();
            });
        }, "stardock-incoming-pair");
        query.setDaemon(true);
        query.start();
    }

    /** Confirm-then-import for a viewed/shared file. */
    private void confirmIncomingFile(final Uri uri) {
        if (uri == null) return;
        Thread query = new Thread(() -> {
            String name = queryDisplayName(uri);
            final String shown = name == null || name.isEmpty()
                    ? String.valueOf(uri.getLastPathSegment())
                    : name;
            runOnUiThread(() -> {
                if (!destroyed) {
                    confirmIncomingFileNamed(uri, shown);
                }
            });
        }, "stardock-incoming-query");
        query.setDaemon(true);
        query.start();
    }

    private void confirmIncomingFileNamed(final Uri uri,
                                          String name) {
        log("incoming file " + name);
        // 1.6 DevPush QR import (stardock://import?url=...).
        if ("stardock".equalsIgnoreCase(uri.getScheme())) {
            handleDevPushScan(uri);
            return;
        }
        if (SkillCenter.isSkillFileName(name)) {
            handleSkillFileUri(uri);
            return;
        }
        if (isKeyFileName(name)) {
            // Key-first: store the licence device-bound; the
            // matching package import then needs no prompt.
            builder().setTitle(R.string.pkg_key_import_title)
                    .setMessage(getString(
                            R.string.pkg_key_import_body, name))
                    .setPositiveButton(R.string.pkg_key_import_action,
                            (d, i) -> importKeyUri(uri, null))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        confirmIncomingImport(
                getString(R.string.incoming_file_prompt,
                        name, displayName(current)),
                QuickConnect.suggestedProfileName(name),
                () -> importUri(uri));
    }

    /**
     * Confirmation for anything shared/opened into StarDock
     * (file, link, HTML text, stardock:// import): the default
     * (positive) action imports into a BRAND-NEW profile — name
     * prefilled, editable — so an incoming file can never
     * overwrite the current profile's site by accident.
     * Replacing the current profile is the explicit secondary
     * choice. The new profile is only created on tap, and a
     * failed/cancelled import rolls it back
     * (rollbackImportTarget); on success executeImport switches
     * to it (process restart = isolated WebView data).
     * .stardock packages still get their permission dialog
     * inside the staged-import pipeline either way.
     */
    private void confirmIncomingImport(final String message,
                                       String suggestedName,
                                       final Runnable startImport) {
        final EditText input = glassInput(
                getString(R.string.profile_name_hint), false);
        if (suggestedName != null && !suggestedName.isEmpty()) {
            input.setText(suggestedName);
            input.setSelection(suggestedName.length());
        }
        builder()
                .setMessage(message)
                .setView(padInput(input))
                .setPositiveButton(
                        R.string.incoming_new_profile_import,
                        (d, i) -> {
                            if (isImporting()) {
                                Toast.makeText(this,
                                        R.string.importing,
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            String name = input.getText() == null
                                    ? "" : input.getText().toString();
                            Profiles.Profile created =
                                    profiles.create(name);
                            if (created == null) {
                                log("incoming new profile failed");
                                Toast.makeText(this,
                                        R.string.profile_create_failed,
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            importTargetProfile = created;
                            importTargetIsNew = true;
                            log("incoming import -> new profile "
                                    + created.id);
                            refreshGuide();
                            startImport.run();
                        })
                .setNeutralButton(
                        R.string.incoming_overwrite_current,
                        (d, i) -> {
                            if (isImporting()) {
                                Toast.makeText(this,
                                        R.string.importing,
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            clearImportTarget();
                            log("incoming import -> overwrite "
                                    + "current profile");
                            startImport.run();
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Prefill name for a shared/deep-link URL import. */
    private static String suggestedNameForUrl(String url) {
        try {
            Uri parsed = Uri.parse(url);
            String segment = parsed.getLastPathSegment();
            String name = QuickConnect.suggestedProfileName(
                    segment == null ? "" : segment);
            if (!name.isEmpty()) return name;
            String host = parsed.getHost();
            return host == null ? "" : host;
        } catch (Throwable e) {
            return "";
        }
    }

    /** Shared text: deep link / URL / HTML code / plain text. */
    private void handleSharedText(final String text) {
        switch (QuickConnect.classifySharedText(text)) {
            case QuickConnect.TEXT_DEEP_LINK:
                handleDeepLinkText(text.trim());
                break;
            case QuickConnect.TEXT_URL: {
                final String url = QuickConnect.firstHttpUrl(text);
                log("incoming shared url");
                confirmIncomingImport(
                        getString(R.string.incoming_text_url_prompt,
                                truncateForDialog(url),
                                displayName(current)),
                        suggestedNameForUrl(url),
                        () -> importFromUrl(url));
                break;
            }
            case QuickConnect.TEXT_HTML: {
                log("incoming shared html");
                confirmIncomingImport(
                        getString(R.string.incoming_text_html_prompt,
                                displayName(current)),
                        getString(R.string.incoming_shared_html_name),
                        () -> showUndeclaredConfirm(
                                () -> runImport("share-text",
                                        () -> newImporter()
                                                .importPaste(text)),
                                // Roll back the just-created
                                // import target on rejection.
                                this::rollbackImportTarget));
                break;
            }
            default:
                // Not importable as-is: park it in the paste box
                // for the user to check instead of dropping it.
                log("incoming shared plain text");
                Toast.makeText(this, R.string.incoming_text_plain,
                        Toast.LENGTH_LONG).show();
                showPasteDialog(text);
                break;
        }
    }

    private void handleDeepLinkText(String raw) {
        String skillId = SkillCenter.parseSkillDeepLink(raw);
        if (skillId != null) {
            log("incoming skill deep link id=" + skillId);
            handleSkillDeepLink(skillId);
            return;
        }
        QuickConnect.DeepLink link = QuickConnect.parseDeepLink(raw);
        if (link == null) {
            log("incoming deep link invalid");
            Toast.makeText(this, R.string.incoming_link_invalid,
                    Toast.LENGTH_LONG).show();
            return;
        }
        log("incoming deep link kind=" + link.kind);
        switch (link.kind) {
            case "open":
                openProfileFromDeepLink(link.profileId);
                break;
            case "import": {
                final String url = link.url;
                // Integrity pins (&sha256=&size=, sent by catalog /
                // share pages for official picks) are parsed here in
                // the deep-link zone. A malformed pin refuses the
                // whole link instead of being silently dropped --
                // dropping it would downgrade a pinned import to an
                // unpinned one.
                String pinSha = null;
                long pinSize = -1;
                try {
                    Uri rawUri = Uri.parse(raw.trim());
                    String shaParam =
                            rawUri.getQueryParameter("sha256");
                    if (shaParam != null && !shaParam.isEmpty()) {
                        pinSha = shaParam.trim()
                                .toLowerCase(Locale.ROOT);
                        if (!pinSha.matches("[0-9a-f]{64}")) {
                            log("incoming deep link sha256 malformed");
                            Toast.makeText(this,
                                    R.string.incoming_link_invalid,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                    }
                    String sizeParam =
                            rawUri.getQueryParameter("size");
                    if (sizeParam != null && !sizeParam.isEmpty()) {
                        pinSize = Long.parseLong(sizeParam.trim());
                        if (pinSize <= 0) throw new NumberFormatException();
                    }
                } catch (NumberFormatException e) {
                    log("incoming deep link size malformed");
                    Toast.makeText(this, R.string.incoming_link_invalid,
                            Toast.LENGTH_LONG).show();
                    return;
                }
                final String expectedSha = pinSha;
                final long expectedSize = pinSize;
                String schemeNote = url != null
                        && url.toLowerCase(Locale.ROOT)
                                .startsWith("http://")
                        ? getString(R.string.deeplink_http_warning)
                        : "";
                confirmIncomingImport(
                        getString(
                                R.string.incoming_deeplink_import_prompt,
                                truncateForDialog(url),
                                displayName(current)) + schemeNote,
                        suggestedNameForUrl(url),
                        () -> importFromUrl(url, expectedSha,
                                expectedSize));
                break;
            }
            case "join":
                confirmLanJoin(link.host, link.port, link.code,
                        link.room, QuickConnect.METHOD_SCAN,
                        link.secret);
                break;
            case "lan":
                openLanWithMethod(link.method.isEmpty()
                        ? lastLanMethod() : link.method);
                break;
            case "paste":
                showPasteDialog();
                break;
            case "file":
                pickImportFile();
                break;
            case "scan":
                openLanWithMethod(QuickConnect.METHOD_SCAN);
                startQrScan();
                break;
            default:
                Toast.makeText(this, R.string.incoming_link_invalid,
                        Toast.LENGTH_LONG).show();
                break;
        }
    }

    /**
     * stardock://open?profile=<id> — a pinned home-screen
     * shortcut (or any other sender of the link) goes straight
     * to that profile's site. This is the one deep link without
     * a confirmation dialog: it only navigates inside the app,
     * imports/joins nothing, and the id was strictly validated
     * by QuickConnect. A deleted profile just toasts; switching
     * to another profile goes through switchProfile(), so the
     * process restart keeps web data fully isolated.
     */
    private void openProfileFromDeepLink(String profileId) {
        Profiles.Profile target = profiles.byId(profileId);
        if (target == null) {
            log("open deep link: profile gone " + profileId);
            Toast.makeText(this, R.string.shortcut_profile_gone,
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (isImporting()) {
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (target.id != null && target.id.equals(current.id)) {
            // Already this profile: cold start lands on home, so
            // the shortcut still has to take the user straight
            // into the HTML (openSite reveals a live page as-is,
            // otherwise restores the last page / entry).
            if (current.entry == null) {
                Toast.makeText(this, R.string.profile_empty_site,
                        Toast.LENGTH_LONG).show();
                return;
            }
            log("open deep link: current profile -> site");
            openSite();
        } else {
            log("open deep link: switch -> " + target.id);
            switchProfile(target);
        }
    }

    /** Shortcut id for a profile's home-screen icon. */
    private static String profileShortcutId(String profileId) {
        return "profile-" + profileId;
    }

    /**
     * 「添加到主屏幕」: pin a launcher icon that deep-links
     * straight to this profile (stardock://open?profile=<id>).
     * The package icon is preferred; showProfiles() preloads it
     * into profileIconCache, and a cache miss decodes off the
     * main thread instead of stalling the tap.
     */
    private void addProfileToHomeScreen(final Profiles.Profile p) {
        if (p == null || !QuickConnect.isValidProfileId(p.id)) {
            Toast.makeText(this, R.string.shortcut_add_failed,
                    Toast.LENGTH_LONG).show();
            return;
        }
        Bitmap cached = profileIconCache.get(p.id);
        if (cached == null && p.pkg != null && p.pkg.icon != null) {
            Thread loader = new Thread(() -> {
                Bitmap icon = profilePackageIcon(p);
                if (icon != null) {
                    profileIconCache.put(p.id, icon);
                    trimLruToCap(profileIconCache,
                            profileIconCacheCap[0],
                            profileIconCacheByteCap[0]);
                }
                runOnUiThread(() -> {
                    if (!destroyed) requestProfileShortcut(p, icon);
                });
            }, "stardock-shortcut-icon");
            loader.setDaemon(true);
            loader.start();
            return;
        }
        requestProfileShortcut(p, cached);
    }

    private void requestProfileShortcut(Profiles.Profile p,
                                        Bitmap iconBitmap) {
        try {
            ShortcutManager sm =
                    getSystemService(ShortcutManager.class);
            String link = QuickConnect.buildOpenLink(p.id);
            if (sm == null || link == null) {
                Toast.makeText(this, R.string.shortcut_add_failed,
                        Toast.LENGTH_LONG).show();
                return;
            }
            String label = displayName(p);
            Intent intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(link));
            intent.setClass(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            Icon icon = iconBitmap != null && !iconBitmap.isRecycled()
                    ? Icon.createWithBitmap(iconBitmap)
                    : Icon.createWithResource(this,
                            R.mipmap.ic_launcher);
            ShortcutInfo info = new ShortcutInfo.Builder(this,
                    profileShortcutId(p.id))
                    .setShortLabel(label)
                    .setLongLabel(label)
                    .setIcon(icon)
                    .setIntent(intent)
                    .build();
            if (sm.isRequestPinShortcutSupported()) {
                boolean ok = sm.requestPinShortcut(info, null);
                log("pin shortcut " + info.getId() + " ok=" + ok);
                Toast.makeText(this, ok
                                ? getString(
                                        R.string.shortcut_pin_confirm,
                                        label)
                                : getString(
                                        R.string.shortcut_add_failed),
                        Toast.LENGTH_LONG).show();
            } else {
                // Launcher cannot pin on request: publish it as
                // a dynamic shortcut so it shows in the
                // long-press menu, where it can be dragged out.
                boolean ok = sm.addDynamicShortcuts(
                        Collections.singletonList(info));
                log("dynamic shortcut " + info.getId()
                        + " ok=" + ok);
                Toast.makeText(this, ok
                                ? getString(
                                        R.string.shortcut_pin_unsupported,
                                        label)
                                : getString(
                                        R.string.shortcut_add_failed),
                        Toast.LENGTH_LONG).show();
            }
        } catch (Throwable e) {
            log("add shortcut failed "
                    + e.getClass().getSimpleName() + " "
                    + CrashLog.scrub(e.getMessage()));
            Toast.makeText(this, R.string.shortcut_add_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Grey out a deleted profile's home-screen / long-press
     *  shortcut; tapping it then explains the profile is gone
     *  instead of silently opening whatever profile is current. */
    private void disableProfileShortcut(String profileId) {
        try {
            ShortcutManager sm =
                    getSystemService(ShortcutManager.class);
            if (sm != null && profileId != null) {
                sm.disableShortcuts(Collections.singletonList(
                                profileShortcutId(profileId)),
                        getString(R.string.shortcut_profile_gone));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Confirm-then-join for a pairing link / QR scan. The link
     * carries the pairing code, so the explicit tap here is the
     * consent gate — a scanned code never connects by itself.
     */
    private void confirmLanJoin(final String host, final int port,
                                final String code, final String room,
                                final String method,
                                final String secret) {
        if (!pkgAllows(PackageManifest.PERM_LAN)) {
            denyPkgPermission(PackageManifest.PERM_LAN);
            return;
        }
        String where = host + ":" + port
                + (room == null || room.isEmpty()
                        ? "" : " · " + room);
        String prompt = getString(
                R.string.incoming_deeplink_join_prompt, where)
                + "\n" + getString(secret != null
                        && !secret.isEmpty()
                        ? R.string.lan_join_verified_qr
                        : R.string.lan_join_unverified);
        builder()
                .setMessage(prompt)
                .setPositiveButton(R.string.lan_join, (d, i) -> {
                    rememberLanMethod(method);
                    lanAttemptMethod = method;
                    lanSuggestedMethod = null;
                    saveLanNameFromInput();
                    if (lan != null && lan.isActive()) {
                        showLanPanel();
                    } else if (lan != null) {
                        lan.join(host, port, code,
                                room == null ? "" : room, secret);
                        showLanPanel();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------- profiles

    private void showProfiles() {
        CrashLog.setLastOp("show-profiles");
        // Icon files are read/decoded off the main thread; the
        // sheet opens once missing icons are cached (audit 3.2).
        List<Profiles.Profile> missing = new ArrayList<>();
        for (Profiles.Profile p : profiles.list) {
            if (p.pkg != null && p.pkg.icon != null
                    && !profileIconCache.containsKey(p.id)) {
                missing.add(p);
            }
        }
        if (!missing.isEmpty()) {
            Thread loader = new Thread(() -> {
                for (Profiles.Profile p : missing) {
                    Bitmap icon = profilePackageIcon(p);
                    if (icon != null) {
                        profileIconCache.put(p.id, icon);
                        trimLruToCap(profileIconCache,
                                profileIconCacheCap[0],
                                profileIconCacheByteCap[0]);
                    }
                }
                runOnUiThread(() -> {
                    if (!destroyed) showProfilesSheet();
                });
            }, "stardock-profile-icons");
            loader.setDaemon(true);
            loader.start();
            return;
        }
        showProfilesSheet();
    }

    private void showProfilesSheet() {
        try {
            final List<Profiles.Profile> items = new ArrayList<>(profiles.list);
            List<SheetItem> rows = new ArrayList<>();
            for (Profiles.Profile p : items) {
                boolean isCurrent = p.id != null && p.id.equals(current.id);
                String subtitle;
                if (p.pkg != null && !p.pkg.undeclared
                        && p.pkg.name != null) {
                    // Package profile: name/version + entry.
                    StringBuilder sb = new StringBuilder(p.pkg.name);
                    if (p.pkg.version != null) {
                        sb.append(" · ").append(getString(
                                R.string.pkg_version, p.pkg.version));
                    }
                    if (p.entry != null) {
                        sb.append(" · ").append(p.entry);
                    }
                    subtitle = sb.toString();
                } else {
                    subtitle = p.entry == null
                            ? getString(R.string.profile_empty_site)
                            : p.entry;
                }
                SheetItem row = new SheetItem(isCurrent ? "★" : "○",
                        displayName(p) + (isCurrent
                                ? "  ·  " + getString(R.string.profile_current_badge)
                                : ""),
                        subtitle,
                        false, () -> profileOptions(p));
                if (p.pkg != null) {
                    row.icon = profileIconCache.get(p.id);
                    if (p.pkg.isLan()) {
                        row.badge = "◎ " + getString(
                                R.string.pkg_lan_badge);
                    }
                }
                rows.add(row);
            }
            rows.add(new SheetItem("+", getString(R.string.profile_new),
                    getString(R.string.profile_new_desc), false,
                    this::createProfile));
            showSheet(getString(R.string.profiles_title),
                    getString(R.string.profiles_subtitle),
                    rows.toArray(new SheetItem[0]));
        } catch (Throwable e) {
            log("show profiles failed " + e.getClass().getSimpleName()
                    + " " + CrashLog.scrub(e.getMessage()));
            Toast.makeText(this, R.string.profile_switch_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Package icon bitmap from the profile's www/, or null. */
    private Bitmap profilePackageIcon(Profiles.Profile p) {
        if (p == null || p.pkg == null || p.pkg.icon == null) {
            return null;
        }
        try {
            File www = new File(profiles.profileDir(p.id), "www");
            File iconFile = new File(www, p.pkg.icon);
            String wwwPath = www.getCanonicalPath();
            if (!iconFile.getCanonicalPath()
                    .startsWith(wwwPath + File.separator)) {
                return null;
            }
            if (!iconFile.isFile()
                    || iconFile.length() > 4L * 1024 * 1024) {
                return null;
            }
            // 1.8.2: decode straight from the file (bounds pass +
            // sampled decode); the old path copied up to 4MB into
            // a byte[] first for no reason.
            return decodeIconFile(iconFile);
        } catch (Throwable e) {
            return null;
        }
    }

    private void createProfile() {
        CrashLog.setLastOp("create-profile");
        final EditText input = glassInput(
                getString(R.string.profile_name_hint), false);
        builder()
                .setTitle(R.string.profile_new)
                .setMessage(R.string.profile_switch_restart)
                .setView(padInput(input))
                .setPositiveButton(R.string.ok, (d, i) -> {
                    try {
                        if (isImporting()) {
                            Toast.makeText(this, R.string.importing,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        String name = input.getText() == null ? ""
                                : input.getText().toString();
                        Profiles.Profile p = profiles.create(name);
                        if (p == null) {
                            // Save/dir creation failed: nothing was added,
                            // existing profiles and data are untouched.
                            log("profile create failed (rolled back)");
                            Toast.makeText(this, R.string.profile_create_failed,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        log("profile created " + p.id);
                        switchProfile(p);
                    } catch (Throwable e) {
                        log("profile create failed " + e.getClass().getSimpleName()
                                + " " + CrashLog.scrub(e.getMessage()));
                        Toast.makeText(this, R.string.profile_create_failed,
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void profileOptions(final Profiles.Profile p) {
        if (p == null) return;
        showSheet(displayName(p),
                getString(R.string.profile_switch_restart),
                new SheetItem("★", getString(R.string.profile_switch_to),
                        p.entry == null
                                ? getString(R.string.profile_empty_site) : p.entry,
                        false, () -> {
                            try {
                                if (p.id != null && !p.id.equals(current.id)) {
                                    switchProfile(p);
                                }
                            } catch (Throwable e) {
                                log("profile option failed "
                                        + e.getClass().getSimpleName() + " "
                                        + CrashLog.scrub(e.getMessage()));
                                Toast.makeText(this,
                                        R.string.profile_switch_failed,
                                        Toast.LENGTH_LONG).show();
                            }
                        }),
                new SheetItem("⚿", "权限",
                        "逐项开关 / 时效 / 访问记录 / 一键撤销",
                        false, () -> showPermissionPanel(p)),
                new SheetItem("⌂", getString(R.string.profile_add_home),
                        getString(R.string.profile_add_home_desc),
                        false, () -> addProfileToHomeScreen(p)),
                new SheetItem("↗", getString(R.string.share_card),
                        getString(R.string.share_card_desc),
                        false, () -> shareProfileCard(p)),
                new SheetItem("◷", "版本快照 / 回滚",
                        "保存当前版本、回滚到旧版（回滚可再回滚）",
                        false, () -> showSnapshotPanel(p)),
                new SheetItem("⇪", "完整备份",
                        "站点+localStorage+IndexedDB+Cookie 打包（需当前配置已打开站点）",
                        false, () -> exportProfile(p)),
                new SheetItem("▣", getString(R.string.pack_share),
                        getString(R.string.pack_share_desc),
                        false, () -> showPackShareDialog(p)),
                new SheetItem("✎", getString(R.string.profile_rename), null,
                        false, () -> renameProfile(p)),
                new SheetItem("✕", getString(R.string.profile_delete), null,
                        true, () -> confirmDeleteProfile(p)));
    }


    /** 细粒度权限区：逐项开关/时效/撤销/日志（permission-audit.md）。
     *  未声明项不可开；撤销即时生效并推送到页面 capabilities()。 */
    private void showPermissionPanel(final Profiles.Profile p) {
        if (p == null) return;
        if (p.pkg == null) {
            p.pkg = PackageManifest.undeclaredDefaults();
        }
        final PackageManifest pkg = p.pkg;
        LinearLayout col = sheetColumn();
        TextView title = text("权限 · " + displayName(p), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(8)));
        String scope = pkg.networkAllowlist != null
                ? "联网范围：仅 " + String.join("、", pkg.networkAllowlist)
                : "联网范围：任意服务器（未声明域名白名单）";
        if (pkg.userAllowlist != null && !pkg.userAllowlist.isEmpty()) {
            scope += "；用户放行：" + String.join("、", pkg.userAllowlist);
        }
        col.addView(text(scope, 13, ink2()), matchWrap(0, 0, 0, dp(12)));
        for (String perm : PermissionCore.PERMISSIONS) {
            if (!pkg.declaredPermissions().contains(perm)) continue;
            final String permName = perm;
            boolean on = pkg.granted == null
                    || !Boolean.FALSE.equals(pkg.granted.get(perm));
            String tier = PermissionCore.tierOf(pkg.tiers, perm);
            String tierLabel = "once".equals(tier) ? "仅一次"
                    : "session".equals(tier) ? "本次运行" : "始终";
            String reason = pkg.permissionReasons.get(perm);
            TextView row = text(permGlyph(perm) + " " + permLabel(perm)
                    + "：" + (on ? "已授权" : "已撤销")
                    + "（" + tierLabel + "）"
                    + (reason != null ? "\n" + reason : ""), 15, ink());
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackground(Glass.surface(glassSpec(14, false)));
            row.setOnClickListener(v -> {
                String[] choices = on
                        ? new String[]{"撤销此权限", "改为仅一次",
                                "改为本次运行", "改为始终"}
                        : new String[]{"恢复此权限"};
                builder().setTitle(permLabel(permName))
                        .setItems(choices, (d, which) -> {
                            if (pkg.granted == null) {
                                pkg.granted =
                                        new java.util.LinkedHashMap<>();
                            }
                            if (!on) {
                                pkg.granted.put(permName, true);
                                pkg.logAccess("grant", permName, null,
                                        "allow", null);
                            } else if (which == 0) {
                                pkg.granted = PermissionCore.revoke(
                                        pkg.declaredPermissions(),
                                        pkg.granted, "one", permName);
                                sdSessionApproved.remove(
                                        sessionApprovalKey(p.id, permName));
                                pkg.logAccess("revoke", permName, null,
                                        "deny", null);
                            } else {
                                if (pkg.tiers == null) {
                                    pkg.tiers = new java.util
                                            .LinkedHashMap<>();
                                }
                                pkg.tiers.put(permName,
                                        new String[]{"once", "session",
                                                "always"}[which - 1]);
                                sdSessionApproved.remove(
                                        sessionApprovalKey(p.id, permName));
                            }
                            profiles.save();
                            if (p == current) {
                                pushStarDockPermissions(web);
                                applyPackageStorageSettings();
                            }
                            showPermissionPanel(p);
                        }).show();
            });
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
        }
        TextView revokeAll = text("撤销全部权限（不删数据）", 15,
                dangerText());
        revokeAll.setPadding(dp(12), dp(10), dp(12), dp(10));
        revokeAll.setOnClickListener(v -> {
            pkg.granted = PermissionCore.revoke(
                    pkg.declaredPermissions(), pkg.granted, "app", null);
            clearSessionApprovedFor(p.id);
            pkg.logAccess("revoke", null, null, "deny", "app");
            profiles.save();
            if (p == current) pushStarDockPermissions(web);
            showPermissionPanel(p);
        });
        col.addView(revokeAll, matchWrap(0, 0, 0, dp(8)));
        TextView restore = text("恢复到声明集", 15, ink());
        restore.setPadding(dp(12), dp(10), dp(12), dp(10));
        restore.setOnClickListener(v -> {
            pkg.granted = new java.util.LinkedHashMap<>();
            for (String perm : pkg.declaredPermissions()) {
                pkg.granted.put(perm, true);
            }
            pkg.logAccess("grant", null, null, "allow", "restore");
            profiles.save();
            if (p == current) pushStarDockPermissions(web);
            showPermissionPanel(p);
        });
        col.addView(restore, matchWrap(0, 0, 0, dp(8)));
        TextView global = text("撤销所有应用的敏感权限", 15, dangerText());
        global.setPadding(dp(12), dp(10), dp(12), dp(10));
        global.setOnClickListener(v -> builder()
                .setMessage("撤销全部配置的敏感权限？基线联网/存储保留，数据不删。")
                .setPositiveButton("撤销", (d, i) -> {
                    for (Profiles.Profile prof : profiles.list) {
                        if (prof.pkg == null) continue;
                        prof.pkg.granted = PermissionCore.revoke(
                                prof.pkg.declaredPermissions(),
                                prof.pkg.granted, "sensitive", null);
                        prof.pkg.logAccess("revoke", null, null,
                                "deny", "global sensitive");
                    }
                    sdSessionApproved.clear();
                    profiles.save();
                    pushStarDockPermissions(web);
                    showPermissionPanel(p);
                })
                .setNegativeButton(R.string.cancel, null)
                .show());
        col.addView(global, matchWrap(0, 0, 0, dp(16)));
        col.addView(text("访问记录（本地，不上报）", 15, ink()),
                matchWrap(0, 0, 0, dp(8)));
        StringBuilder logText = new StringBuilder();
        java.util.List<String> entries = pkg.accessLog == null
                ? new java.util.ArrayList<>() : pkg.accessLog;
        for (int i = entries.size() - 1;
                i >= 0 && i >= entries.size() - 50; i--) {
            String[] parts = entries.get(i).split("\\|", -1);
            if (parts.length < 5) continue;
            logText.append(new java.text.SimpleDateFormat(
                            "MM-dd HH:mm", java.util.Locale.ROOT)
                            .format(new java.util.Date(
                                    Long.parseLong(parts[0]))))
                    .append(" · ").append(parts[1]);
            if (!parts[2].isEmpty()) {
                logText.append(" · ").append(permLabel(parts[2]));
            }
            if (!parts[3].isEmpty()) {
                logText.append(" · ").append(parts[3]);
            }
            if (!parts[4].isEmpty()) {
                logText.append(" · ").append(parts[4]);
            }
            logText.append('\n');
        }
        col.addView(text(logText.length() == 0 ? "暂无记录。"
                : logText.toString(), 13, ink2()),
                matchWrap(0, 0, 0, dp(8)));
        TextView clearLog = text("清空记录", 14, ink());
        clearLog.setPadding(dp(12), dp(10), dp(12), dp(10));
        clearLog.setOnClickListener(v -> {
            pkg.accessLog = new java.util.ArrayList<>();
            pkg.logAccess("revoke", null, null, null, "log cleared");
            profiles.save();
            showPermissionPanel(p);
        });
        col.addView(clearLog, matchWrap(0, 0, 0, dp(8)));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        builder().setView(scroll)
                .setPositiveButton(R.string.ok, null)
                .show();
    }


    /** 版本快照面板：打快照 / 回滚（交换语义）/ 删除。文件操作
     *  走后台线程；回滚当前配置后重载页面。 */
    private void showSnapshotPanel(final Profiles.Profile p) {
        if (p == null) return;
        final File profileDir = profiles.profileDir(p.id);
        bgExecute(() -> {
            java.util.List<ProfileSnapshots.Meta> snaps =
                    ProfileSnapshots.list(profileDir);
            runOnUiThread(() -> {
                if (destroyed) return;
                java.util.List<SheetItem> rows = new ArrayList<>();
                rows.add(new SheetItem("＋", "保存当前版本快照",
                        "最多保留 " + ProfileSnapshots.MAX_SNAPSHOTS
                                + " 个，超限删最旧",
                        false, () -> bgExecute(() -> {
                            try {
                                ProfileSnapshots.snapshot(profileDir,
                                        p.entry, "手动快照");
                                runOnUiThread(() -> {
                                    Toast.makeText(this, "快照已保存",
                                            Toast.LENGTH_SHORT).show();
                                    showSnapshotPanel(p);
                                });
                            } catch (Exception e) {
                                runOnUiThread(() -> Toast.makeText(this,
                                        "快照失败：" + e.getMessage(),
                                        Toast.LENGTH_LONG).show());
                            }
                        })));
                java.text.SimpleDateFormat fmt =
                        new java.text.SimpleDateFormat(
                                "MM-dd HH:mm", java.util.Locale.ROOT);
                for (ProfileSnapshots.Meta m : snaps) {
                    final ProfileSnapshots.Meta meta = m;
                    rows.add(new SheetItem("◷",
                            fmt.format(new java.util.Date(m.createdAt))
                                    + " · " + (m.label == null
                                            ? "" : m.label),
                            m.files + " 文件 · "
                                    + (m.bytes / 1024) + "KB · 点按回滚",
                            false, () -> builder()
                                    .setTitle("回滚到此版本？")
                                    .setMessage("当前版本会先自动存为"
                                            + "新快照，回滚本身可再回滚。")
                                    .setPositiveButton("回滚", (d, i) ->
                                            bgExecute(() -> {
                                                try {
                                                    ProfileSnapshots
                                                            .rollback(
                                                                    profileDir,
                                                                    meta.id,
                                                                    p.entry);
                                                    runOnUiThread(() -> {
                                                        Toast.makeText(this,
                                                                "已回滚",
                                                                Toast.LENGTH_SHORT)
                                                                .show();
                                                        if (p.id != null
                                                                && p.id.equals(
                                                                        current.id)
                                                                && web != null) {
                                                            web.reload();
                                                        }
                                                        showSnapshotPanel(p);
                                                    });
                                                } catch (Exception e) {
                                                    runOnUiThread(() ->
                                                            Toast.makeText(
                                                                    this,
                                                                    "回滚失败："
                                                                            + e.getMessage(),
                                                                    Toast.LENGTH_LONG)
                                                                    .show());
                                                }
                                            }))
                                    .setNeutralButton("删除快照", (d, i) ->
                                            bgExecute(() -> {
                                                boolean gone =
                                                        ProfileSnapshots
                                                                .delete(
                                                                        profileDir,
                                                                        meta.id);
                                                runOnUiThread(() -> {
                                                    if (!gone) {
                                                        Toast.makeText(
                                                                this,
                                                                "快照删除失败，请重试",
                                                                Toast.LENGTH_LONG)
                                                                .show();
                                                    }
                                                    showSnapshotPanel(p);
                                                });
                                            }))
                                    .setNegativeButton(R.string.cancel, null)
                                    .show()));
                }
                if (snaps.isEmpty()) {
                    rows.add(new SheetItem("○", "暂无快照",
                            "导入新版前先存一个，出问题可回滚",
                            false, () -> showSnapshotPanel(p)));
                }
                showSheet("版本快照 · " + displayName(p),
                        "站点文件快照；localStorage/IndexedDB 不在快照内",
                        rows.toArray(new SheetItem[0]));
            });
        });
    }

    /* ---------------- 完整备份（docs/full-backup.md） ----------------
     * Android 每配置独立 WebView 数据目录且进程内只能访问当前配置，
     * 故完整备份导出要求先切换到该配置并打开站点；恢复走
     * pending-restore.json，页面加载后在源内应用。Cookie 经
     * CookieManager 按站点源采集（无法枚举全部域，如实标注）。 */
    /* One in-flight full-backup dump/restore. The result token is
     * bound to the bridge session (profile + origin + navigation
     * generation) that was live when the host started the
     * operation and expires after BACKUP_RESULT_TIMEOUT_MS: a
     * result arriving after navigation, a profile switch or the
     * deadline is dropped, never applied to whatever is current. */
    private static final long BACKUP_RESULT_TIMEOUT_MS = 180_000L;
    private final Object backupLock = new Object();
    private String pendingBackupToken;
    private Profiles.Profile pendingBackupProfile;
    private BridgeGuard.Session pendingBackupSession;
    private String pendingBackupProfileId;
    private long pendingBackupDeadlineMs;
    private Runnable pendingBackupTimeout;
    private boolean pendingRestoreApplying;

    /** Arm the one-shot backup result slot for the live session.
     *  Returns the token to embed in the host script, or null
     *  when there is no live local session to bind to. */
    private String beginPendingBackup(Profiles.Profile profile) {
        BridgeGuard.Session session = bridgeSession;
        if (!isLiveSession(session) || current == null
                || (profile != null
                    && !profile.id.equals(session.profileId))) {
            return null;
        }
        final String token = java.util.UUID.randomUUID().toString();
        Runnable timeout = () -> {
            boolean expired;
            boolean wasRestore;
            synchronized (backupLock) {
                expired = token.equals(pendingBackupToken);
                wasRestore = pendingBackupProfile == null;
                if (expired) clearPendingBackupLocked();
            }
            if (expired) {
                if (wasRestore) pendingRestoreApplying = false;
                if (!destroyed) {
                    Toast.makeText(this,
                            "完整备份超时，已取消（请重新操作）",
                            Toast.LENGTH_LONG).show();
                }
            }
        };
        synchronized (backupLock) {
            if (pendingBackupTimeout != null) {
                handler.removeCallbacks(pendingBackupTimeout);
            }
            pendingBackupToken = token;
            pendingBackupProfile = profile;
            pendingBackupSession = session;
            pendingBackupProfileId = current.id;
            pendingBackupDeadlineMs = System.currentTimeMillis()
                    + BACKUP_RESULT_TIMEOUT_MS;
            pendingBackupTimeout = timeout;
        }
        handler.postDelayed(timeout, BACKUP_RESULT_TIMEOUT_MS);
        return token;
    }

    private void clearPendingBackupLocked() {
        if (pendingBackupTimeout != null) {
            handler.removeCallbacks(pendingBackupTimeout);
        }
        pendingBackupToken = null;
        pendingBackupProfile = null;
        pendingBackupSession = null;
        pendingBackupProfileId = null;
        pendingBackupDeadlineMs = 0;
        pendingBackupTimeout = null;
    }
    private String backupCoreJs;

    private String loadBackupCoreJs() {
        if (backupCoreJs == null) {
            try (java.io.InputStream in = getAssets()
                    .open("backup-core.js")) {
                java.io.ByteArrayOutputStream out =
                        new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                backupCoreJs = out.toString("UTF-8");
            } catch (Throwable e) {
                backupCoreJs = "";
            }
        }
        return backupCoreJs;
    }

    private void exportProfile(final Profiles.Profile p) {
        if (p == null) return;
        if (current == null || !p.id.equals(current.id)) {
            Toast.makeText(this,
                    "完整备份需先切换到该配置并打开站点再导出"
                            + "（Android 每配置存储隔离，进程内只能"
                            + "采集当前配置）",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (web == null || currentTopUrl == null
                || !currentTopUrl.startsWith(LocalSite.ORIGIN)) {
            Toast.makeText(this, "请先打开该配置的站点，再导出完整备份",
                    Toast.LENGTH_LONG).show();
            return;
        }
        builder()
                .setTitle("导出完整备份？")
                .setMessage("备份包包含站点文件、localStorage、"
                        + "IndexedDB、Cookie（含登录状态）与配置"
                        + "元数据。拿到备份包的人可恢复你的登录状态，"
                        + "请妥善保管，不要随意分享。")
                .setPositiveButton("导出完整备份", (d, i) -> {
                    String backupToken = beginPendingBackup(p);
                    if (backupToken == null) {
                        Toast.makeText(this,
                                "页面已离开本地站点，完整备份已取消",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    String js = loadBackupCoreJs()
                            + "\n;(async()=>{try{"
                            + "var dump=await window.StarDockBackup"
                            + ".dumpStorage({localStorage:window.localStorage,"
                            + "indexedDB:window.indexedDB,document:document,"
                            + "origin:location.origin});"
                            + "shellBridge.backupResult("
                            + org.json.JSONObject.quote(backupToken)
                            + ",JSON.stringify(dump));"
                            + "}catch(e){shellBridge.backupResult("
                            + org.json.JSONObject.quote(backupToken)
                            + ",JSON.stringify({error:String(e&&e.message||e)}));}})();";
                    web.evaluateJavascript(js, null);
                    Toast.makeText(this, "正在采集存储并打包完整备份…",
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void bridgeBackupResult(String token, String json) {
        // token + 会话 + 时限校验：只有本机发起、且发起时的
        // 会话（配置+源+导航代次）仍存活、未超时的备份/恢复
        // 操作才接受回传；导航/切配置/超时后的回传直接丢弃。
        final Profiles.Profile p;
        final boolean isRestore;
        synchronized (backupLock) {
            if (token == null || pendingBackupToken == null
                    || !java.security.MessageDigest.isEqual(
                            token.getBytes(
                                    java.nio.charset.StandardCharsets.UTF_8),
                            pendingBackupToken.getBytes(
                                    java.nio.charset.StandardCharsets.UTF_8))) {
                return;
            }
            boolean bound = System.currentTimeMillis()
                        <= pendingBackupDeadlineMs
                    && isLiveSession(pendingBackupSession)
                    && current != null
                    && current.id.equals(pendingBackupProfileId);
            p = pendingBackupProfile;
            isRestore = p == null;
            clearPendingBackupLocked();
            if (!bound) {
                if (isRestore) pendingRestoreApplying = false;
                runOnUiThread(() -> {
                    if (!destroyed) {
                        Toast.makeText(this,
                                "完整备份已失效（页面已导航或超时），已取消",
                                Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
        }
        runOnUiThread(() -> {
            if (destroyed) return;
            try {
                org.json.JSONObject result =
                        new org.json.JSONObject(json == null ? "{}" : json);
                if (result.has("error")) {
                    Toast.makeText(this, "完整备份失败："
                            + result.optString("error"),
                            Toast.LENGTH_LONG).show();
                    if (isRestore) pendingRestoreApplying = false;
                    return;
                }
                if (isRestore) {
                    pendingRestoreApplying = false;
                    File pending = new File(
                            profiles.profileDir(current.id),
                            "pending-restore.json");
                    //noinspection ResultOfMethodCallIgnored
                    pending.delete();
                    Toast.makeText(this, "完整备份存储已恢复",
                            Toast.LENGTH_LONG).show();
                    if (web != null) web.reload();
                    return;
                }
                finishFullBackupExport(p, json, result);
            } catch (Exception e) {
                Toast.makeText(this, "完整备份失败：" + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void finishFullBackupExport(final Profiles.Profile p,
                                        final String storageJson,
                                        org.json.JSONObject dump) {
        final File profileDir = profiles.profileDir(p.id);
        bgExecute(() -> {
            File out = null;
            String error = null;
            try {
                // Cookie：CookieManager 只能按 URL 取，采集站点源
                org.json.JSONArray cookies = new org.json.JSONArray();
                String header = CookieManager.getInstance()
                        .getCookie(LocalSite.ORIGIN + "/");
                if (header != null) {
                    for (String part : header.split(";")) {
                        int eq = part.indexOf('=');
                        if (eq <= 0) continue;
                        org.json.JSONObject c = new org.json.JSONObject();
                        c.put("name", part.substring(0, eq).trim());
                        c.put("value", part.substring(eq + 1).trim());
                        c.put("domain", LocalSite.HOST);
                        c.put("path", "/");
                        // CookieManager 只给 name=value 串，
                        // secure/httpOnly/expires 无从得知：
                        // 不硬编码假值，缺字段 + completeness
                        // .cookies=false 如实标注（审计 P1）。
                        c.put("attributesKnown", false);
                        c.put("source", "cookie-manager");
                        cookies.put(c);
                    }
                }
                int idbRecords = 0;
                org.json.JSONArray dbs = dump.optJSONArray("indexedDB");
                if (dbs != null) {
                    for (int i = 0; i < dbs.length(); i++) {
                        org.json.JSONArray stores = dbs.optJSONObject(i)
                                .optJSONArray("stores");
                        if (stores == null) continue;
                        for (int j = 0; j < stores.length(); j++) {
                            org.json.JSONArray recs = stores
                                    .optJSONObject(j)
                                    .optJSONArray("records");
                            if (recs != null) idbRecords += recs.length();
                        }
                    }
                }
                org.json.JSONObject profile = new org.json.JSONObject();
                profile.put("id", p.id);
                profile.put("name", displayName(p));
                profile.put("entry", p.entry);
                profile.put("updatedAt", p.updatedAt);
                if (p.pkg != null) {
                    profile.put("manifest",
                            new org.json.JSONObject(p.pkg.toJson()));
                }
                org.json.JSONObject contents = new org.json.JSONObject();
                org.json.JSONArray ls = dump.optJSONArray("localStorage");
                contents.put("localStorageEntries",
                        ls == null ? 0 : ls.length());
                contents.put("indexedDBDatabases",
                        dbs == null ? 0 : dbs.length());
                contents.put("indexedDBRecords", idbRecords);
                contents.put("cookies", cookies.length());
                contents.put("indexedDBEnumeration",
                        dump.optString("enumeration", "unavailable"));
                // completeness 按实际采集如实标注：IndexedDB
                // 枚举不可用（enumeration=unavailable）时库
                // 清单未知，不能报完整；localStorage 以转储
                // 里确有数组为准；Cookie 属性/全域不可枚举。
                String enumeration =
                        dump.optString("enumeration", "unavailable");
                org.json.JSONObject completeness =
                        new org.json.JSONObject();
                completeness.put("site", true);
                completeness.put("localStorage", ls != null);
                completeness.put("indexedDB",
                        !"unavailable".equals(enumeration));
                completeness.put("cookies", false);
                completeness.put("config", true);
                org.json.JSONObject manifest = new org.json.JSONObject();
                manifest.put("format", "stardock-full-backup");
                manifest.put("formatVersion", 1);
                manifest.put("exportedAt", System.currentTimeMillis());
                manifest.put("sourcePlatform", "android");
                manifest.put("appVersion", currentVersionName());
                manifest.put("profile", profile);
                manifest.put("contents", contents);
                manifest.put("completeness", completeness);
                manifest.put("notes", new org.json.JSONArray()
                        .put("Android CookieManager 只能按站点源采集"
                                + " Cookie，第三方域与 HttpOnly 属性"
                                + "无法完整枚举")
                        .put("包内含登录数据，妥善保管"));
                File dir = new File(getCacheDir(), "export");
                dir.mkdirs();
                String safe = displayName(p).replaceAll(
                        "[^\\p{L}\\p{N}_-]+", "-");
                if (safe.length() > 40) safe = safe.substring(0, 40);
                out = new File(dir, "stardock-" + safe + "-"
                        + System.currentTimeMillis() + ".sdbackup.zip");
                ProfileSnapshots.exportFullBackup(profileDir, out,
                        manifest.toString(2), storageJson,
                        cookies.toString(2));
            } catch (Exception e) {
                error = e.getMessage();
                out = null;
            }
            final File ready = out;
            final String fError = error;
            runOnUiThread(() -> {
                if (destroyed) return;
                if (ready == null) {
                    Toast.makeText(this, "完整备份导出失败"
                            + (fError == null ? "" : "：" + fError),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Uri uri = new Uri.Builder().scheme("content")
                        .authority(CaptureProvider.AUTHORITY)
                        .appendPath("export")
                        .appendPath(ready.getName()).build();
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/zip");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.putExtra(Intent.EXTRA_TEXT,
                        "星坞完整备份：" + displayName(p)
                                + "（含站点/localStorage/IndexedDB/"
                                + "Cookie，含登录数据，妥善保管）");
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send,
                            getString(R.string.share_chooser)));
                } catch (Exception e) {
                    Toast.makeText(this, "完整备份导出失败",
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    /* ---------------- 打包分享（.stardock，可选加密） ----------------
     * Plain by default. Content protection is an explicit opt-in
     * checkbox (default off): the package and its .key are then
     * shared separately, never bundled into one send. */

    private void showPackShareDialog(final Profiles.Profile p) {
        if (p == null || p.entry == null) {
            Toast.makeText(this, R.string.pack_share_empty,
                    Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout col = sheetColumn();
        TextView body = text(getString(R.string.pack_share_body,
                displayName(p)), 14, ink2());
        body.setLineSpacing(0, 1.3f);
        col.addView(body, matchWrap(0, 0, 0, dp(8)));
        final CheckBox protect = new CheckBox(this);
        protect.setText(R.string.pack_share_protect);
        protect.setTextColor(ink());
        protect.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        protect.setMinHeight(dp(48));
        protect.setChecked(false);
        col.addView(protect, matchWrap(0, 0, 0, dp(4)));
        TextView note = text(getString(
                R.string.pack_share_protect_note), 13, ink2());
        note.setLineSpacing(0, 1.3f);
        col.addView(note, matchWrap(0, 0, 0, dp(4)));
        builder().setTitle(R.string.pack_share)
                .setView(col)
                .setPositiveButton(R.string.pack_share_action,
                        (d, i) -> packAndShare(p,
                                protect.isChecked()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void packAndShare(final Profiles.Profile p,
                              final boolean encrypt) {
        Toast.makeText(this, R.string.pack_share_working,
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File pkgFile = null;
            File keyFile = null;
            String error = null;
            try {
                File dir = new File(getCacheDir(), "export");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                String safe = displayName(p).replaceAll(
                        "[^\\p{L}\\p{N}_-]+", "-");
                if (safe.length() > 24) {
                    safe = safe.substring(0, 24);
                }
                if (safe.isEmpty()) safe = "stardock";
                String stamp = String.valueOf(
                        System.currentTimeMillis() % 100000000L);
                pkgFile = new File(dir,
                        safe + "-" + stamp + ".stardock");
                keyFile = encrypt ? new File(dir,
                        safe + "-" + stamp + ".key") : null;
                PackagePacker.pack(profiles.wwwDir(p.id),
                        p.pkg != null ? p.pkg
                                : PackageManifest
                                        .undeclaredDefaults(),
                        displayName(p), p.entry, encrypt,
                        pkgFile, keyFile);
            } catch (Throwable e) {
                error = e.getMessage();
                pkgFile = null;
                keyFile = null;
            }
            final File readyPkg = pkgFile;
            final File readyKey = keyFile;
            final String fError = error;
            runOnUiThread(() -> {
                if (destroyed) return;
                if (readyPkg == null) {
                    Toast.makeText(this, getString(
                            R.string.pack_share_failed,
                            String.valueOf(fError)),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                log("pack share ready encrypt=" + encrypt);
                if (!encrypt) {
                    shareExportFile(readyPkg,
                            getString(R.string.pack_share_text,
                                    displayName(p)));
                    return;
                }
                // Package and key go out separately: one dialog,
                // two explicit sends, plain warning in between.
                builder().setTitle(R.string.pack_share_done_title)
                        .setMessage(R.string.pack_share_done_body)
                        .setPositiveButton(
                                R.string.pack_share_send_pkg,
                                (d, i) -> shareExportFile(readyPkg,
                                        getString(
                                                R.string.pack_share_text,
                                                displayName(p))))
                        .setNeutralButton(
                                R.string.pack_share_send_key,
                                (d, i) -> shareExportFile(readyKey,
                                        getString(
                                                R.string.pack_share_key_text,
                                                displayName(p))))
                        .setNegativeButton(R.string.done, null)
                        .show();
            });
        }, "stardock-pack-share").start();
    }

    /** Share one file from cache/export via CaptureProvider. */
    private void shareExportFile(File file, String text) {
        if (file == null) return;
        Uri uri = new Uri.Builder().scheme("content")
                .authority(CaptureProvider.AUTHORITY)
                .appendPath("export")
                .appendPath(file.getName()).build();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/octet-stream");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_TEXT, text);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send,
                    getString(R.string.share_chooser)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.pack_share_failed_plain,
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 页面加载后应用待恢复存储（完整备份导入落盘的
     *  pending-restore.json），只在本地站点源内执行一次。 */
    private void applyPendingRestore(WebView view, String url) {
        if (pendingRestoreApplying || current == null || view == null
                || url == null || !url.startsWith(LocalSite.ORIGIN)) {
            return;
        }
        File pending = new File(profiles.profileDir(current.id),
                "pending-restore.json");
        if (!pending.isFile()) return;
        pendingRestoreApplying = true;
        bgExecute(() -> {
            String text;
            try {
                text = new String(java.nio.file.Files.readAllBytes(
                        pending.toPath()), "UTF-8");
                // 先验 JSON 可解析：损坏 pending 隔离 + 提示，
                // 不每次进站静默重试（审计 P1）。
                new org.json.JSONObject(text);
            } catch (Exception e) {
                pendingRestoreApplying = false;
                File bad = new File(pending.getParentFile(),
                        "pending-restore.json.bad-"
                                + System.currentTimeMillis());
                boolean moved = pending.renameTo(bad);
                log("pending restore corrupt, quarantined=" + moved);
                runOnUiThread(() -> {
                    if (!destroyed) {
                        Toast.makeText(this,
                                "完整备份待恢复数据已损坏，已隔离，"
                                        + "存储未恢复",
                                Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
            runOnUiThread(() -> {
                if (destroyed || web == null) {
                    pendingRestoreApplying = false;
                    return;
                }
                try {
                    org.json.JSONObject root =
                            new org.json.JSONObject(text);
                    org.json.JSONArray cookies =
                            root.optJSONArray("cookies");
                    if (cookies != null) {
                        for (int i = 0; i < cookies.length(); i++) {
                            org.json.JSONObject c =
                                    cookies.optJSONObject(i);
                            if (c == null) continue;
                            StringBuilder sb = new StringBuilder();
                            sb.append(c.optString("name")).append('=')
                                    .append(c.optString("value"));
                            sb.append("; Path=")
                                    .append(c.optString("path", "/"));
                            // expires 为毫秒（iOS/Android 口径）；
                            // 兼容桌面 expirationDate（秒）。
                            long exp = c.optLong("expires", 0);
                            if (exp <= 0) {
                                long expSec = c.optLong(
                                        "expirationDate", 0);
                                if (expSec > 0) exp = expSec * 1000L;
                            } else if (exp < 100_000_000_000L) {
                                exp = exp * 1000L; // 秒级误写兼容
                            }
                            if (exp > 0) {
                                sb.append("; Expires=").append(
                                        new java.text.SimpleDateFormat(
                                                "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
                                                java.util.Locale.US)
                                                .format(new java.util.Date(exp)));
                            }
                            if (c.optBoolean("secure")) {
                                sb.append("; Secure");
                            }
                            if (c.optBoolean("httpOnly")) {
                                sb.append("; HttpOnly");
                            }
                            CookieManager.getInstance().setCookie(
                                    LocalSite.ORIGIN + "/",
                                    sb.toString());
                        }
                        CookieManager.getInstance().flush();
                    }
                    String backupToken = beginPendingBackup(null);
                    if (backupToken == null) {
                        pendingRestoreApplying = false;
                        return;
                    }
                    String storage = root.optJSONObject("storage") == null
                            ? "{}" : root.optJSONObject("storage").toString();
                    String js = loadBackupCoreJs()
                            + "\n;(async()=>{try{"
                            + "var report=await window.StarDockBackup"
                            + ".restoreStorage(" + storage
                            + ",{localStorage:window.localStorage,"
                            + "indexedDB:window.indexedDB,document:document,"
                            + "origin:location.origin});"
                            + "shellBridge.backupResult("
                            + org.json.JSONObject.quote(backupToken)
                            + ",JSON.stringify(report));"
                            + "}catch(e){shellBridge.backupResult("
                            + org.json.JSONObject.quote(backupToken)
                            + ",JSON.stringify({error:String(e&&e.message||e)}));}})();";
                    web.evaluateJavascript(js, null);
                } catch (Exception e) {
                    pendingRestoreApplying = false;
                    Toast.makeText(this, "完整备份存储恢复失败："
                            + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void renameProfile(final Profiles.Profile p) {
        CrashLog.setLastOp("rename-profile");
        final EditText input = glassInput(
                getString(R.string.profile_name_hint), false);
        input.setText(p.name == null ? "" : p.name);
        builder()
                .setTitle(R.string.profile_rename)
                .setView(padInput(input))
                .setPositiveButton(R.string.ok, (d, i) -> {
                    try {
                        String name = input.getText() == null ? ""
                                : input.getText().toString();
                        if (!profiles.rename(p, name)) {
                            Toast.makeText(this, R.string.profile_rename_failed,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        refreshGuide();
                        log("profile renamed " + p.id);
                    } catch (Throwable e) {
                        log("profile rename failed " + e.getClass().getSimpleName()
                                + " " + CrashLog.scrub(e.getMessage()));
                        Toast.makeText(this, R.string.profile_rename_failed,
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void confirmDeleteProfile(final Profiles.Profile p) {
        CrashLog.setLastOp("delete-profile");
        if (isImporting()) {
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_LONG).show();
            return;
        }
        builder()
                .setMessage(getString(R.string.profile_delete_confirm, displayName(p)))
                .setPositiveButton(R.string.profile_delete, (d, i) -> {
                    try {
                        if (isImporting()) {
                            Toast.makeText(this, R.string.importing,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        boolean wasCurrent = p.id != null && p.id.equals(current.id);
                        if (!profiles.removeMetadataOnly(p)) {
                            // Metadata save failed: profile + files kept.
                            Toast.makeText(this, R.string.profile_delete_failed,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        // Files deleted off the main thread; if the
                        // process restarts first (deleting current),
                        // orphan cleanup on next launch finishes it.
                        final File doomed = profiles.profileDir(p.id);
                        // WebView 数据目录真删：非当前直接删，
                        // 当前的排队到切换重启后、WebView 创建前
                        // 由 ShellApp purge（审计 P1）。
                        ShellApp.queueWebViewPurge(this, p.id);
                        final boolean purgeNow = !wasCurrent;
                        final String doomedId = p.id;
                        Thread deleter = new Thread(() -> {
                            boolean gone = Profiles
                                    .deleteRecursive(doomed);
                            if (purgeNow) {
                                gone = Profiles.deleteRecursive(
                                        ShellApp.webViewDataDir(
                                                this, doomedId))
                                        && gone;
                            }
                            if (!gone) {
                                log("profile delete incomplete "
                                        + doomedId);
                                runOnUiThread(() -> {
                                    if (!destroyed) {
                                        Toast.makeText(this,
                                                R.string.profile_delete_failed,
                                                Toast.LENGTH_LONG)
                                                .show();
                                    }
                                });
                            }
                        }, "stardock-profile-delete");
                        deleter.setDaemon(true);
                        deleter.start();
                        disableProfileShortcut(p.id);
                        profileIconCache.remove(p.id);
                        suspendedStore.removeForProfile(p.id);
                        deleteScreenFitForProfile(p.id);
                        suspendedSignature = "";
                        log("profile deleted " + p.id);
                        if (profiles.list.isEmpty()) {
                            profiles.list.add(new Profiles.Profile(Profiles.DEFAULT_ID,
                                    null, null, System.currentTimeMillis()));
                            if (!profiles.save()) {
                                Toast.makeText(this,
                                        R.string.profile_delete_failed,
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                        refreshGuide();
                        if (wasCurrent) switchProfile(profiles.list.get(0));
                    } catch (Throwable e) {
                        log("profile delete failed " + e.getClass().getSimpleName()
                                + " " + CrashLog.scrub(e.getMessage()));
                        Toast.makeText(this, R.string.profile_delete_failed,
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * Switching restarts the process so ShellApp can set a fresh
     * WebView data-directory suffix for the new profile. Imported files
     * live in per-profile directories; web data (localStorage / cookies /
     * cache / IndexedDB) lives in per-profile WebView data directories.
     * Note: deleting a profile removes its files AND its
     * app_webview_p_<id> data directory (immediately when not
     * current; queued for ShellApp to purge before WebView
     * creation after the switch restart when current).
     *
     * 1.1.1 restart fix: the old code scheduled an AlarmManager
     * PendingIntent 150 ms ahead and then finish()+killProcess().
     * Relaunching from an alarm with the process dead is a background
     * activity launch (blocked on Android 10+, gated by OEM auto-start
     * rules, and inexact alarms can be deferred far beyond 150 ms), so
     * on a real phone creating a profile made the app vanish and never
     * return -- reported as a flash-exit/crash. Now RestartActivity is
     * started in the ":restart" process while this activity is still in
     * the foreground (always allowed), and only then is this process
     * killed; RestartActivity relaunches MainActivity once the old
     * process is gone. The target profile id is committed BEFORE the
     * kill, so even if relaunch somehow fails, reopening the app lands
     * in the new profile with all data intact. If starting
     * RestartActivity itself throws, we stay alive on the old profile,
     * restore the old id, and tell the user -- no crash, no data loss.
     */
    private void switchProfile(final Profiles.Profile p) {
        CrashLog.setLastOp("switch-profile");
        if (isImporting()) {
            // killProcess mid-swap could strand the import
            // (audit 4.4); www_prev recovery is the backstop,
            // not a license to race it.
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (p == null || !Profiles.needsRestart(current.id, p.id, switching)) {
            if (p != null && p.id != null && !p.id.equals(current.id) && switching) {
                log("switch ignored (already switching) -> " + p.id);
            }
            return;
        }
        switching = true;
        showSwitchingOverlay();
        final String previousId = current.id;
        // Flush the outgoing profile's cookies/storage + record its last
        // URL BEFORE the process restart, so nothing is lost in the kill.
        flushThen("switch-profile", () -> {
            boolean committed = prefs.edit()
                    .putString(ShellApp.KEY_CURRENT_PROFILE, p.id).commit();
            boolean saved = profiles.save();
            log("switch profile -> " + p.id + " (restart, committed="
                    + committed + " saved=" + saved + ")");
            try {
                Intent intent = new Intent(this, RestartActivity.class);
                // User-initiated switch: the relaunched MainActivity goes
                // straight to the new profile's site, not cold-start home.
                intent.putExtra(EXTRA_PROFILE_SWITCH, true);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
            } catch (Throwable e) {
                // Stay alive: restore the previous profile id if that
                // profile still exists; if it was just deleted, keep the
                // target id and ask for a manual reopen instead.
                switching = false;
                hideSwitchingOverlay();
                log("restart launch failed " + e.getClass().getSimpleName()
                        + " " + CrashLog.scrub(e.getMessage()));
                if (profiles.byId(previousId) != null) {
                    prefs.edit().putString(ShellApp.KEY_CURRENT_PROFILE,
                            previousId).commit();
                    Toast.makeText(this, R.string.profile_switch_failed,
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, R.string.profile_switch_manual,
                            Toast.LENGTH_LONG).show();
                }
                return;
            }
            finish();
            Process.killProcess(Process.myPid());
        });
    }

    // ------------------------------------------------------------- settings

    /** Settings subtitle: live effective level + downgrade reason,
     *  so an automatic thermal/power-save step-down is visible
     *  state, not a silent behaviour change. */
    private String perfSettingsSubtitle() {
        String reason = perfReasonText();
        if (reason != null) {
            return getString(R.string.perf_effective_now,
                    perfModeName(perfEffective)) + " · " + reason;
        }
        return getString(R.string.settings_perf_desc);
    }

    private void showPerfModeSettings() {
        // Refresh signals so the reason line is current.
        refreshPerfSignals(false);
        String reason = perfReasonText();
        String subtitle = getString(R.string.perf_effective_now,
                perfModeName(perfEffective))
                + (reason != null ? " · " + reason : "");
        showSheet(getString(R.string.settings_perf_mode,
                        perfModeName(perfUserMode)), subtitle,
                perfModeItem(PerfPolicy.MODE_PERFORMANCE, "⚡",
                        R.string.perf_desc_performance),
                perfModeItem(PerfPolicy.MODE_BALANCED, "◐",
                        R.string.perf_desc_balanced),
                perfModeItem(PerfPolicy.MODE_ECO, "🍃",
                        R.string.perf_desc_eco));
    }

    private SheetItem perfModeItem(final int mode, String glyph,
                                   int descRes) {
        String title = perfModeName(mode)
                + (mode == perfUserMode ? " ✓" : "");
        return new SheetItem(glyph, title, getString(descRes),
                false, () -> {
                    perfUserMode = PerfPolicy.clampMode(mode);
                    prefs.edit().putInt(KEY_PERF_MODE,
                            perfUserMode).apply();
                    // Manual choice applies now (still capped by
                    // heat / power-save / device tier).
                    refreshPerfSignals(true);
                    log("perf mode set=" + perfUserMode
                            + " effective=" + perfEffective);
                    Toast.makeText(this, getString(
                            R.string.perf_mode_changed,
                            perfModeName(perfUserMode)),
                            Toast.LENGTH_SHORT).show();
                    String reason = perfReasonText();
                    if (reason != null) {
                        Toast.makeText(this, reason,
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void showSettings() {
        String modeName = getString(dockMode() == 1 ? R.string.dock_mode_always
                : dockMode() == 2 ? R.string.dock_mode_hidden : R.string.dock_mode_auto);
        showSheet(getString(R.string.settings_title), null,
                new SheetItem("★", getString(R.string.settings_about),
                        getString(R.string.settings_about_desc), false,
                        this::showAbout),
                new SheetItem("✦", getString(R.string.skill_center),
                        getString(R.string.skill_center_desc), false,
                        () -> showSkillCenter("")),
                new SheetItem("☰", getString(R.string.settings_log),
                        getString(R.string.settings_log_desc), false,
                        this::showLog),
                new SheetItem("◐",
                        getString(R.string.settings_dock_mode, modeName),
                        getString(R.string.settings_dock_desc), false, () -> {
                            prefs.edit().putInt("dockMode",
                                    (dockMode() + 1) % 3).apply();
                            setDockExpanded(false);
                            applyDockMode();
                            log("dock mode=" + dockMode());
                            String name = getString(dockMode() == 1
                                    ? R.string.dock_mode_always
                                    : dockMode() == 2
                                    ? R.string.dock_mode_hidden
                                    : R.string.dock_mode_auto);
                            Toast.makeText(this, getString(
                                    R.string.dock_mode_changed, name),
                                    Toast.LENGTH_SHORT).show();
                        }),
                new SheetItem("⚡",
                        getString(R.string.settings_perf_mode,
                                perfModeName(perfUserMode)),
                        perfSettingsSubtitle(), false,
                        this::showPerfModeSettings),
                new SheetItem("▣",
                        getString(R.string.settings_screen_fit,
                                getString(screenModeNameRes(screenFit.mode))),
                        getString(R.string.settings_screen_fit_desc), false,
                        this::showScreenFitSettings),
                new SheetItem("◎", getString(R.string.lan_settings),
                        getString(R.string.lan_settings_desc), false,
                        this::showLanPanel),
                new SheetItem("⇩", getString(R.string.devpush_settings),
                        getString(R.string.devpush_settings_desc), false,
                        this::showDevPushPanel),
                new SheetItem("↻", getString(R.string.settings_clear_cache),
                        getString(R.string.settings_clear_cache_desc), false,
                        () -> builder()
                                .setMessage(R.string.settings_clear_cache_confirm)
                                .setPositiveButton(R.string.settings_clear_cache,
                                        (d, i) -> {
                                            try {
                                                if (web != null) {
                                                    web.clearCache(true);
                                                }
                                            } catch (Throwable e) {
                                                log("clear cache failed "
                                                        + e.getClass()
                                                                .getSimpleName());
                                                Toast.makeText(this,
                                                        R.string.clear_failed,
                                                        Toast.LENGTH_LONG)
                                                        .show();
                                                return;
                                            }
                                            log("cache cleared");
                                            Toast.makeText(this, R.string.cleared,
                                                    Toast.LENGTH_SHORT).show();
                                        })
                                .setNegativeButton(R.string.cancel, null)
                                .show()),
                new SheetItem("✕", getString(R.string.settings_clear_data),
                        getString(R.string.settings_clear_data_desc), true,
                        () -> builder()
                                .setMessage(R.string.settings_clear_data_confirm)
                                .setPositiveButton(R.string.settings_clear_data,
                                        (d, i) -> {
                                            // 等 removeAllCookies 回调
                                            // 再报已清理/重载：旧实现
                                            // 传 null 立即 reload，
                                            // Cookie 可能还没删掉就
                                            // 被页面重新读到/写回，
                                            // 异常也被吞（审计 P1）。
                                            final boolean[] failed =
                                                    {false};
                                            try {
                                                WebStorage.getInstance()
                                                        .deleteAllData();
                                            } catch (Throwable e) {
                                                failed[0] = true;
                                                log("deleteAllData failed "
                                                        + e.getClass()
                                                                .getSimpleName());
                                            }
                                            try {
                                                if (web != null) {
                                                    web.clearCache(true);
                                                    web.clearHistory();
                                                    web.clearFormData();
                                                }
                                            } catch (Throwable e) {
                                                failed[0] = true;
                                                log("clear webview failed "
                                                        + e.getClass()
                                                                .getSimpleName());
                                            }
                                            Runnable finish = () -> {
                                                prefs.edit()
                                                        .remove(lastUrlKey())
                                                        .remove(suspendedKey())
                                                        .commit();
                                                suspendedStore
                                                        .removeForProfile(
                                                                current.id);
                                                suspendedSignature = "";
                                                pageClosed = false;
                                                if (failed[0]) {
                                                    log("web data clear "
                                                            + "partial");
                                                    Toast.makeText(this,
                                                            R.string.clear_failed,
                                                            Toast.LENGTH_LONG)
                                                            .show();
                                                } else {
                                                    log("web data cleared");
                                                    Toast.makeText(this,
                                                            R.string.cleared,
                                                            Toast.LENGTH_SHORT)
                                                            .show();
                                                }
                                                if (web != null
                                                        && current.entry
                                                                != null) {
                                                    web.loadUrl(
                                                            site.entryUrl());
                                                }
                                            };
                                            try {
                                                CookieManager.getInstance()
                                                        .removeAllCookies(
                                                                removed -> {
                                                                    CookieManager
                                                                            .getInstance()
                                                                            .flush();
                                                                    runOnUiThread(
                                                                            finish);
                                                                });
                                            } catch (Throwable e) {
                                                failed[0] = true;
                                                log("removeAllCookies failed "
                                                        + e.getClass()
                                                                .getSimpleName());
                                                finish.run();
                                            }
                                        })
                                .setNegativeButton(R.string.cancel, null)
                                .show()));
    }

    private int screenModeNameRes(int mode) {
        switch (ScreenFit.clampMode(mode)) {
            case ScreenFit.MODE_IMMERSIVE:
                return R.string.screen_mode_immersive;
            case ScreenFit.MODE_FULL_STATUS:
                return R.string.screen_mode_full_status;
            default:
                return R.string.screen_mode_safe;
        }
    }

    private int screenModeDescRes(int mode) {
        switch (ScreenFit.clampMode(mode)) {
            case ScreenFit.MODE_IMMERSIVE:
                return R.string.screen_mode_immersive_desc;
            case ScreenFit.MODE_FULL_STATUS:
                return R.string.screen_mode_full_status_desc;
            default:
                return R.string.screen_mode_safe_desc;
        }
    }

    /**
     * 1.4 显示适配 settings (spec sections 2-4): display-mode picker
     * （安全区 default / 全屏沉浸 / 全屏+状态栏）, advanced intrusion
     * switch gating negative margins, immersive dock-fade switch,
     * four-side sliders with steppers （上/下 -32..+96, 左/右
     * -24..+64) + dock offset (4..64), magnetic snap, double-tap
     * zero, live preview behind the sheet, insets readout and
     * reset-with-undo. Parameters are per profile, tuning per
     * profile x orientation; the title names both.
     */
    private void showScreenFitSettings() {
        LinearLayout col = sheetColumn();
        final TextView title = text("", 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(4)));
        TextView sub = text(getString(R.string.screen_fit_subtitle),
                13, ink2());
        sub.setLineSpacing(0, 1.25f);
        col.addView(sub, matchWrap(0, 0, 0, dp(16)));

        final TextView readout = text("", 12, ink2());
        readout.setLineSpacing(0, 1.3f);
        readout.setBackground(Glass.surface(glassSpec(18, false)));
        readout.setPadding(dp(16), dp(12), dp(16), dp(12));

        final Runnable[] refresh = new Runnable[1];
        final LinearLayout modeCol = new LinearLayout(this);
        modeCol.setOrientation(LinearLayout.VERTICAL);
        col.addView(modeCol, matchWrap(0, 0, 0, dp(4)));

        // Advanced switches: intrusion (negative margins) + fade.
        final TextView intrusionRow = toggleRow();
        intrusionRow.setOnClickListener(v -> {
            screenFit.allowIntrusion = !screenFit.allowIntrusion;
            if (!screenFit.allowIntrusion
                    && screenFit.hasNegativePad()) {
                screenFit.sanitized();
                Toast.makeText(this,
                        R.string.screen_intrusion_clamped,
                        Toast.LENGTH_SHORT).show();
            }
            saveScreenFit();
            applyScreenFitLayout();
            log("screen-fit allowIntrusion="
                    + screenFit.allowIntrusion);
            refresh[0].run();
        });
        col.addView(intrusionRow, matchWrap(0, 0, 0, dp(8)));
        final TextView fadeRow = toggleRow();
        fadeRow.setOnClickListener(v -> {
            screenFit.dockAutoFade = !screenFit.dockAutoFade;
            saveScreenFit();
            applyDockMode();
            log("screen-fit dockAutoFade=" + screenFit.dockAutoFade);
            refresh[0].run();
        });
        col.addView(fadeRow, matchWrap(0, 0, 0, dp(16)));

        TextView tuneTitle = text(getString(R.string.screen_tune_title),
                13, ink2());
        tuneTitle.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        tuneTitle.setLetterSpacing(0.08f);
        col.addView(tuneTitle, matchWrap(dp(4), 0, 0, dp(8)));

        final TextView warning = text(
                "⚠ " + getString(R.string.screen_intrusion_warning),
                13, dangerText());
        warning.setPadding(dp(4), dp(4), dp(4), dp(8));
        warning.setVisibility(View.GONE);
        col.addView(warning, matchWrap(0, 0, 0, 0));

        final SeekBar[] bars = new SeekBar[5];
        final TextView[] valueLabels = new TextView[5];
        final int[] labelRes = {
                R.string.screen_pad_left, R.string.screen_pad_top,
                R.string.screen_pad_right, R.string.screen_pad_bottom,
                R.string.screen_dock_edge};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = text(getString(labelRes[i]), 14, ink());
            label.setMinHeight(dp(48));
            label.setGravity(Gravity.CENTER_VERTICAL);
            final long[] lastTap = {0};
            label.setOnClickListener(v -> {
                long now = System.currentTimeMillis();
                if (now - lastTap[0] < 350) {
                    setScreenSliderValue(idx,
                            idx == 4 ? ScreenFit.DEFAULT_DOCK_EDGE_DP
                                    : 0);
                    saveScreenFit();
                    applyScreenFitLayout();
                    refresh[0].run();
                }
                lastTap[0] = now;
            });
            row.addView(label, new LinearLayout.LayoutParams(
                    dp(92), ViewGroup.LayoutParams.WRAP_CONTENT));
            Button minus = stepperButton("−", labelRes[i], -1);
            minus.setOnClickListener(v -> {
                setScreenSliderValue(idx, screenSliderValue(idx) - 1);
                saveScreenFit();
                applyScreenFitLayout();
                refresh[0].run();
            });
            row.addView(minus, new LinearLayout.LayoutParams(
                    dp(44), dp(48)));
            SeekBar bar = new SeekBar(this);
            bar.setMinimumHeight(dp(48));
            bar.setOnSeekBarChangeListener(
                    new SeekBar.OnSeekBarChangeListener() {
                        @Override
                        public void onProgressChanged(SeekBar seekBar,
                                                      int progress,
                                                      boolean fromUser) {
                            if (!fromUser) return;
                            setScreenSliderValue(idx,
                                    progress + sliderMin(idx));
                            saveScreenFit();
                            // Live preview: layout + dock + CSS
                            // vars update while the finger is down;
                            // the WebView itself is never reloaded.
                            applyScreenFitLayout();
                            screenRefreshLight = true;
                            refresh[0].run();
                            screenRefreshLight = false;
                        }

                        @Override
                        public void onStartTrackingTouch(SeekBar seekBar) {
                        }

                        @Override
                        public void onStopTrackingTouch(SeekBar seekBar) {
                            if (idx < 4) {
                                int snapped = ScreenFit.snapPadDp(
                                        screenSliderValue(idx),
                                        idx == 1 || idx == 3);
                                if (snapped != screenSliderValue(idx)) {
                                    setScreenSliderValue(idx, snapped);
                                    saveScreenFit();
                                    applyScreenFitLayout();
                                    refresh[0].run();
                                }
                            }
                            log("screen-fit slider " + idx + "="
                                    + screenSliderValue(idx) + "dp");
                        }
                    });
            final long[] lastDown = {0};
            bar.setOnTouchListener((v, e) -> {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    long now = System.currentTimeMillis();
                    if (now - lastDown[0] < 300) {
                        setScreenSliderValue(idx,
                                idx == 4
                                        ? ScreenFit.DEFAULT_DOCK_EDGE_DP
                                        : 0);
                        saveScreenFit();
                        applyScreenFitLayout();
                        refresh[0].run();
                    }
                    lastDown[0] = now;
                }
                return false;
            });
            row.addView(bar, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button plus = stepperButton("+", labelRes[i], 1);
            plus.setOnClickListener(v -> {
                setScreenSliderValue(idx, screenSliderValue(idx) + 1);
                saveScreenFit();
                applyScreenFitLayout();
                refresh[0].run();
            });
            row.addView(plus, new LinearLayout.LayoutParams(
                    dp(44), dp(48)));
            TextView value = text("", 13, accentText());
            value.setGravity(Gravity.END);
            row.addView(value, new LinearLayout.LayoutParams(
                    dp(60), ViewGroup.LayoutParams.WRAP_CONTENT));
            bars[i] = bar;
            valueLabels[i] = value;
            col.addView(row, matchWrap(0, 0, 0, dp(2)));
        }

        col.addView(readout, matchWrap(0, dp(12), 0, dp(12)));

        Button reset = bigButton(getString(R.string.screen_reset),
                false);
        reset.setOnClickListener(v -> {
            final ScreenFit.Settings before = screenFit.copy();
            screenFit = new ScreenFit.Settings();
            saveScreenFit();
            applyDisplayMode();
            applyScreenFitLayout();
            applyDockMode();
            log("screen-fit reset to defaults");
            refresh[0].run();
            if (screenDialog != null && screenDialog.isShowing()) {
                screenDialog.dismiss();
            }
            showUndoBar(() -> {
                screenFit = before;
                saveScreenFit();
                applyDisplayMode();
                applyScreenFitLayout();
                applyDockMode();
                if (screenDialog != null && screenDialog.isShowing()
                        && screenDialogRefresh != null) {
                    screenDialogRefresh.run();
                }
                log("screen-fit reset undone");
            });
        });
        col.addView(reset, matchWrap(0, 0, 0, dp(8)));

        refresh[0] = () -> {
            if (!screenRefreshLight) {
            title.setText(getString(R.string.screen_fit_title_profile,
                    displayName(current),
                    getString(screenLandscape
                            ? R.string.screen_landscape
                            : R.string.screen_portrait)));
            modeCol.removeAllViews();
            // Spec order: safe (default), fullscreen+status
            // (recommended), immersive.
            int[] order = {ScreenFit.MODE_SAFE,
                    ScreenFit.MODE_FULL_STATUS,
                    ScreenFit.MODE_IMMERSIVE};
            for (int mode : order) {
                final int m = mode;
                boolean selected = screenFit.mode == m;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Glass.button(
                        glassSpec(18, selected),
                        darkMode ? Color.argb(80, 255, 255, 255)
                                : Color.argb(60, 60, 90, 180)));
                row.setElevation(dp(3));
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setMinimumHeight(dp(56));
                row.setClickable(true);
                row.setFocusable(true);
                row.setContentDescription(
                        getString(screenModeNameRes(m)) + "，"
                                + getString(screenModeDescRes(m)));
                TextView radio = text(selected ? "●" : "○", 16,
                        selected ? accentText() : ink2());
                radio.setGravity(Gravity.CENTER);
                radio.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                row.addView(radio, new LinearLayout.LayoutParams(
                        dp(32), ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView t = text(getString(screenModeNameRes(m))
                        + (m == ScreenFit.MODE_FULL_STATUS
                                ? " · " + getString(
                                        R.string.screen_recommended)
                                : ""), 15, ink());
                t.setTypeface(Typeface.create(selected
                        ? "sans-serif" : "sans-serif-medium",
                        selected ? Typeface.BOLD : Typeface.NORMAL));
                texts.addView(t, matchWrap(0, 0, 0, dp(2)));
                TextView d = text(getString(screenModeDescRes(m)), 13,
                        ink2());
                d.setMaxLines(2);
                texts.addView(d, matchWrap(0, 0, 0, 0));
                row.addView(texts, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.setOnClickListener(v -> {
                    if (screenFit.mode == m) return;
                    screenFit.mode = m;
                    saveScreenFit();
                    applyDisplayMode();
                    applyScreenFitLayout();
                    applyDockMode();
                    pushSafeAreaToPage(true);
                    log("screen-fit mode=" + ScreenFit.modeKey(m)
                            + " profile=" + current.id
                            + " orient=" + (screenLandscape
                            ? "landscape" : "portrait"));
                    refresh[0].run();
                    if (m == ScreenFit.MODE_IMMERSIVE) {
                        maybeShowImmersiveHint();
                    }
                });
                installPressScale(row);
                modeCol.addView(row, matchWrap(0, 0, 0, dp(8)));
            }
            }
            intrusionRow.setText((screenFit.allowIntrusion
                    ? "● " : "○ ")
                    + getString(R.string.screen_allow_intrusion));
            intrusionRow.setContentDescription(
                    getString(R.string.screen_allow_intrusion) + "，"
                            + getString(screenFit.allowIntrusion
                            ? R.string.screen_on
                            : R.string.screen_off));
            fadeRow.setText((screenFit.dockAutoFade ? "● " : "○ ")
                    + getString(R.string.screen_dock_auto_fade));
            fadeRow.setContentDescription(
                    getString(R.string.screen_dock_auto_fade) + "，"
                            + getString(screenFit.dockAutoFade
                            ? R.string.screen_on
                            : R.string.screen_off));
            warning.setVisibility(screenFit.hasNegativePad()
                    ? View.VISIBLE : View.GONE);
            for (int i = 0; i < 5; i++) {
                int v = screenSliderValue(i);
                int min = sliderMin(i);
                bars[i].setMax(sliderMax(i) - min);
                int progress = v - min;
                if (bars[i].getProgress() != progress) {
                    bars[i].setProgress(progress);
                }
                boolean warn = v < 0;
                bars[i].setProgressTintList(ColorStateList.valueOf(
                        warn ? dangerText()
                                : darkMode ? mint()
                                : Color.rgb(11, 122, 92)));
                bars[i].setThumbTintList(ColorStateList.valueOf(
                        warn ? dangerText()
                                : darkMode ? cream()
                                : Color.rgb(138, 109, 0)));
                bars[i].setContentDescription(
                        getString(labelRes[i]) + "，"
                                + getString(R.string.screen_dp_value, v));
                valueLabels[i].setText(getString(
                        R.string.screen_dp_value, v));
                valueLabels[i].setTextColor(warn ? dangerText()
                        : accentText());
            }
            readout.setText(screenReadoutText());
        };
        refresh[0].run();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        AlertDialog dialog = builder().setView(scroll)
                .setPositiveButton(R.string.screen_done, null)
                .create();
        screenDialog = dialog;
        screenDialogRefresh = refresh[0];
        setDialogDismissListener(dialog, d -> {
            if (screenDialog == dialog) {
                screenDialog = null;
                screenDialogRefresh = null;
            }
        });
        showDialogSafely(dialog);
        // Bottom sheet with light dim so the live preview (page /
        // guide / dock behind) stays visible while tuning. On a
        // vertical-hinge foldable the sheet stays in the left pane.
        try {
            android.view.Window w = dialog.getWindow();
            if (w != null) {
                boolean hingeLeft = hingeBand != null
                        && hingeBand[0] > 0;
                w.setGravity(Gravity.BOTTOM
                        | (hingeLeft ? Gravity.START : Gravity.CENTER));
                w.setDimAmount(0.25f);
                int maxH = root.getHeight() > 0
                        ? (int) (root.getHeight() * 0.82f)
                        : ViewGroup.LayoutParams.WRAP_CONTENT;
                int width = hingeLeft
                        ? Math.max(dp(300), hingeBand[0] - dp(16))
                        : ViewGroup.LayoutParams.MATCH_PARENT;
                w.setLayout(width, maxH);
            }
        } catch (Throwable ignored) {
        }
    }

    private TextView toggleRow() {
        TextView row = text("", 15, ink());
        row.setBackground(Glass.button(glassSpec(18, false),
                darkMode ? Color.argb(80, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        row.setMinHeight(dp(56));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        installPressScale(row);
        return row;
    }

    private Button stepperButton(String glyph, int labelRes, int dir) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setTextColor(ink());
        b.setAllCaps(false);
        b.setBackground(Glass.button(glassSpec(14, false),
                darkMode ? Color.argb(80, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        b.setContentDescription(getString(labelRes) + " "
                + getString(dir > 0 ? R.string.screen_step_up
                        : R.string.screen_step_down));
        installPressScale(b);
        return b;
    }

    private int sliderMin(int idx) {
        switch (idx) {
            case 0:
            case 2:
                return screenFit.allowIntrusion
                        ? ScreenFit.MIN_PAD_HORIZONTAL_DP : 0;
            case 1:
            case 3:
                return screenFit.allowIntrusion
                        ? ScreenFit.MIN_PAD_VERTICAL_DP : 0;
            default:
                return ScreenFit.MIN_DOCK_EDGE_DP;
        }
    }

    private int sliderMax(int idx) {
        switch (idx) {
            case 0:
            case 2:
                return ScreenFit.MAX_PAD_HORIZONTAL_DP;
            case 1:
            case 3:
                return ScreenFit.MAX_PAD_VERTICAL_DP;
            default:
                return ScreenFit.MAX_DOCK_EDGE_DP;
        }
    }

    /** First immersive entry: one-time occlusion/exit hint with a
     *  "don't show again" checkbox, remembered globally. */
    private void maybeShowImmersiveHint() {
        if (prefBool("screen_immersive_hint_done", false)) {
            return;
        }
        CheckBox check = new CheckBox(this);
        check.setText(R.string.screen_hint_never);
        check.setTextColor(ink());
        check.setMinHeight(dp(48));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(12), dp(20), dp(4));
        wrap.addView(check);
        builder().setMessage(R.string.screen_immersive_hint)
                .setView(wrap)
                .setPositiveButton(R.string.ok, (d, i) -> {
                    if (check.isChecked()) {
                        prefs.edit().putBoolean(
                                "screen_immersive_hint_done", true)
                                .apply();
                    }
                })
                .show();
    }

    /** Glass undo bar (5s) for reset-to-defaults. */
    private void showUndoBar(final Runnable undo) {
        if (undoBar != null) {
            root.removeView(undoBar);
            undoBar = null;
        }
        if (undoDismiss != null) handler.removeCallbacks(undoDismiss);
        undoBar = new LinearLayout(this);
        undoBar.setOrientation(LinearLayout.HORIZONTAL);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setBackground(Glass.surface(glassSpec(18, true)));
        undoBar.setElevation(dp(20));
        undoBar.setPadding(dp(16), dp(8), dp(8), dp(8));
        TextView label = text(getString(R.string.screen_reset_done),
                14, ink());
        undoBar.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button btn = new Button(this);
        btn.setText(R.string.screen_undo);
        btn.setTextColor(accentText());
        btn.setAllCaps(false);
        btn.setMinHeight(dp(48));
        btn.setBackgroundColor(Color.TRANSPARENT);
        btn.setOnClickListener(v -> {
            if (undoBar != null) {
                root.removeView(undoBar);
                undoBar = null;
            }
            undo.run();
        });
        undoBar.addView(btn);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = dp(20) + insetLeft;
        lp.rightMargin = dp(20) + insetRight;
        lp.bottomMargin = dp(16) + insetBottom;
        root.addView(undoBar, lp);
        undoDismiss = () -> {
            if (undoBar != null) {
                root.removeView(undoBar);
                undoBar = null;
            }
        };
        handler.postDelayed(undoDismiss, 5000);
    }

    private int screenSliderValue(int idx) {
        switch (idx) {
            case 0:
                return screenFit.padLeftDp;
            case 1:
                return screenFit.padTopDp;
            case 2:
                return screenFit.padRightDp;
            case 3:
                return screenFit.padBottomDp;
            default:
                return screenFit.dockEdgeDp;
        }
    }

    private void setScreenSliderValue(int idx, int dpValue) {
        switch (idx) {
            case 0:
                screenFit.padLeftDp = dpValue;
                break;
            case 1:
                screenFit.padTopDp = dpValue;
                break;
            case 2:
                screenFit.padRightDp = dpValue;
                break;
            case 3:
                screenFit.padBottomDp = dpValue;
                break;
            default:
                screenFit.dockEdgeDp = dpValue;
                break;
        }
        screenFit.sanitized();
    }

    /** Live readout of raw insets + computed CSS vars (dp), so the
     *  user/community testers can verify cutout/gesture handling on
     *  their exact device and screenshot it into a bug report. */
    private String screenReadoutText() {
        float density = getResources().getDisplayMetrics().density;
        ScreenFit.Result r = screenResult;
        return getString(R.string.screen_readout,
                Math.round(rawStatus.top / density),
                Math.round(rawNav.bottom / density),
                Math.round(rawCutout.left / density),
                Math.round(rawCutout.top / density),
                Math.round(rawCutout.right / density),
                Math.round(rawCutout.bottom / density),
                Math.round(rawGesture.bottom / density),
                Math.round(cornerRadiusPx / density),
                r == null ? 0 : r.cssLeftDp,
                r == null ? 0 : r.cssTopDp,
                r == null ? 0 : r.cssRightDp,
                r == null ? 0 : r.cssBottomDp);
    }

    // ----------------------------------------------------- Skill 中心

    private boolean skillEnglish() {
        java.util.Locale locale = getResources().getConfiguration()
                .getLocales().get(0);
        return locale != null && "en".equals(locale.getLanguage());
    }

    /** Skill 中心 list; highlightId (from a deep link) is marked. */
    private void showSkillCenter(String highlightId) {
        boolean english = skillEnglish();
        LinearLayout col = sheetColumn();
        TextView title = text(getString(R.string.skill_center), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(4)));
        TextView hint = text(getString(R.string.skill_center_hint),
                13, ink2());
        hint.setLineSpacing(0, 1.25f);
        col.addView(hint, matchWrap(0, 0, 0, dp(16)));
        for (SkillCenter.Skill skill : SkillCenter.BUILTIN) {
            boolean highlighted = skill.id.equals(highlightId);
            TextView name = text((highlighted ? "★ " : "")
                    + skill.name(english) + " · "
                    + SkillCenter.platformLabel(skill.platform, english),
                    16, ink());
            name.setTypeface(Typeface.create("sans-serif-medium",
                    Typeface.NORMAL));
            col.addView(name, matchWrap(0, dp(8), 0, dp(2)));
            TextView desc = text(skill.id + " · " + skill.desc(english)
                    + "\n" + SkillCenter.deepLink(skill.id), 13, ink2());
            desc.setLineSpacing(0, 1.25f);
            col.addView(desc, matchWrap(0, 0, 0, dp(8)));
            Button copy = bigButton(
                    getString(R.string.skill_copy_install), highlighted);
            copy.setOnClickListener(v -> copySkillText(
                    skill.name(english),
                    SkillCenter.installText(skill, english),
                    R.string.skill_copied));
            col.addView(copy, matchWrap(0, 0, 0, dp(8)));
            Button share = bigButton(getString(R.string.skill_share),
                    false);
            share.setOnClickListener(v -> shareSkillText(
                    skill.name(english),
                    SkillCenter.shareText(skill, english)));
            col.addView(share, matchWrap(0, 0, 0, dp(8)));
            Button repo = bigButton(
                    getString(R.string.skill_open_repo), false);
            repo.setOnClickListener(v -> openExternalUrl(
                    SkillCenter.repoSkillUrl(skill.id)));
            col.addView(repo, matchWrap(0, 0, 0, dp(12)));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        builder().setView(scroll)
                .setPositiveButton(R.string.ok, null)
                .show();
        log("skill center open highlight=" + highlightId);
    }

    /** Deep link: land on the item in Skill 中心, then ask. */
    private void handleSkillDeepLink(String id) {
        SkillCenter.Skill skill = SkillCenter.builtinById(id);
        showSkillCenter(skill == null ? "" : skill.id);
        if (skill == null) {
            Toast.makeText(this, R.string.skill_unknown,
                    Toast.LENGTH_LONG).show();
            return;
        }
        boolean english = skillEnglish();
        builder()
                .setMessage(getString(R.string.skill_deep_confirm,
                        skill.name(english)))
                .setPositiveButton(R.string.skill_copy_install,
                        (d, i) -> copySkillText(skill.name(english),
                                SkillCenter.installText(skill, english),
                                R.string.skill_copied))
                .setNeutralButton(R.string.skill_share,
                        (d, i) -> shareSkillText(skill.name(english),
                                SkillCenter.shareText(skill, english)))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void copySkillText(String label, String text, int toastRes) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) throw new IllegalStateException("no clipboard");
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.link_copy_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void shareSkillText(String title, String text) {
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_SUBJECT, title);
            intent.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(intent, title));
        } catch (Exception e) {
            copySkillText(title, text, R.string.skill_copied);
        }
    }

    /**
     * .stardock-skill import: parse manifest.json + SKILL.md from the
     * ZIP (size-capped, nothing executed), confirm name/version/
     * platform, then show the markdown with copy/share.
     */
    private void handleSkillFileUri(final Uri uri) {
        new Thread(() -> {
            String manifestJson = null;
            String markdown = null;
            String manifestDir = null;
            String markdownDir = null;
            String error = null;
            try (InputStream in = getContentResolver()
                    .openInputStream(uri)) {
                if (in == null) throw new Exception("Cannot open file");
                java.util.zip.ZipInputStream zip =
                        new java.util.zip.ZipInputStream(in);
                java.util.zip.ZipEntry entry;
                int entries = 0;
                long total = 0;
                byte[] buf = new byte[8192];
                while ((entry = zip.getNextEntry()) != null) {
                    if (++entries > SkillCenter.MAX_ENTRIES) {
                        throw new Exception("Skill 包条目过多");
                    }
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    String[] parts = name.split("/");
                    String base = parts[parts.length - 1];
                    String dir = parts.length > 1 ? parts[0] : "";
                    boolean wantManifest = parts.length <= 2
                            && "manifest.json".equals(base)
                            && manifestJson == null;
                    boolean wantMarkdown = parts.length <= 2
                            && "SKILL.md".equals(base) && markdown == null;
                    int cap = wantManifest
                            ? SkillCenter.MAX_MANIFEST_BYTES
                            : wantMarkdown
                            ? SkillCenter.MAX_MARKDOWN_BYTES : 0;
                    ByteArrayOutputStream out = cap > 0
                            ? new ByteArrayOutputStream() : null;
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        total += n;
                        if (total > SkillCenter.MAX_TOTAL_BYTES) {
                            throw new Exception("Skill 包解压总量过大（>10MB）");
                        }
                        if (out != null) {
                            if (out.size() + n > cap) {
                                throw new Exception(base + " 太大");
                            }
                            out.write(buf, 0, n);
                        }
                    }
                    if (wantManifest) {
                        manifestJson = out.toString(
                                StandardCharsets.UTF_8.name());
                        manifestDir = dir;
                    } else if (wantMarkdown) {
                        markdown = out.toString(
                                StandardCharsets.UTF_8.name());
                        markdownDir = dir;
                    }
                }
                if (manifestJson == null) {
                    throw new Exception("Skill 包里没有 manifest.json");
                }
                if (markdown == null || markdown.trim().isEmpty()) {
                    throw new Exception("Skill 包里没有 SKILL.md");
                }
                if (!String.valueOf(manifestDir)
                        .equals(String.valueOf(markdownDir))) {
                    throw new Exception(
                            "manifest.json 与 SKILL.md 不在同一目录");
                }
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String fManifest = manifestJson;
            final String fMarkdown = markdown;
            final String fError = error;
            runOnUiThread(() -> {
                if (destroyed) return;
                if (fError != null) {
                    Toast.makeText(this, getString(
                            R.string.skill_import_failed, fError),
                            Toast.LENGTH_LONG).show();
                    log("skill import failed " + fError);
                    return;
                }
                SkillCenter.Manifest manifest;
                try {
                    manifest = SkillCenter.parseManifest(fManifest);
                } catch (IllegalArgumentException e) {
                    Toast.makeText(this, getString(
                            R.string.skill_import_failed, e.getMessage()),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                confirmSkillPackage(manifest, fMarkdown);
            });
        }, "stardock-skill-import").start();
    }

    private void confirmSkillPackage(SkillCenter.Manifest manifest,
                                     String markdown) {
        boolean english = skillEnglish();
        String meta = manifest.name
                + (manifest.version.isEmpty() ? ""
                        : " · v" + manifest.version)
                + " · " + SkillCenter.platformLabel(manifest.platform,
                        english)
                + (manifest.author.isEmpty() ? ""
                        : " · " + manifest.author)
                + (manifest.description.isEmpty() ? ""
                        : "\n" + manifest.description);
        builder()
                .setTitle(R.string.skill_confirm_title)
                .setMessage(getString(R.string.skill_confirm_body, meta))
                .setPositiveButton(R.string.skill_view,
                        (d, i) -> showImportedSkill(manifest, markdown))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showImportedSkill(SkillCenter.Manifest manifest,
                                   String markdown) {
        LinearLayout col = sheetColumn();
        TextView title = text(manifest.name, 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(4)));
        TextView meta = text((manifest.version.isEmpty() ? ""
                : "v" + manifest.version + " · ")
                + SkillCenter.platformLabel(manifest.platform,
                        skillEnglish()), 13, accentText());
        col.addView(meta, matchWrap(0, 0, 0, dp(12)));
        TextView body = text(markdown, 14, ink2());
        body.setTextIsSelectable(true);
        body.setLineSpacing(0, 1.3f);
        col.addView(body, matchWrap(0, 0, 0, dp(16)));
        Button copy = bigButton(getString(R.string.skill_copy_md), true);
        copy.setOnClickListener(v -> copySkillText(manifest.name,
                markdown, R.string.skill_md_copied));
        col.addView(copy, matchWrap(0, 0, 0, dp(8)));
        Button share = bigButton(getString(R.string.skill_share), false);
        share.setOnClickListener(v -> shareSkillText(manifest.name,
                manifest.name
                        + (manifest.version.isEmpty() ? ""
                                : " v" + manifest.version)
                        + "\n\n" + markdown));
        col.addView(share, matchWrap(0, 0, 0, dp(8)));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        builder().setView(scroll)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void showAbout() {
        LinearLayout col = sheetColumn();
        ImageView star = new ImageView(this);
        star.setImageResource(R.drawable.ic_launcher_foreground);
        star.setContentDescription(null);
        star.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams starLp = new LinearLayout.LayoutParams(
                dp(72), dp(72));
        starLp.gravity = Gravity.CENTER_HORIZONTAL;
        starLp.bottomMargin = dp(4);
        col.addView(star, starLp);
        TextView title = text(getString(R.string.about_title), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        col.addView(title, matchWrap(0, 0, 0, dp(4)));
        TextView ver = text(getString(R.string.about_version,
                currentVersionName()), 13, accentText());
        ver.setGravity(Gravity.CENTER);
        col.addView(ver, matchWrap(0, 0, 0, dp(16)));
        TextView body = text(getString(R.string.about_body), 15, ink2());
        body.setLineSpacing(0, 1.3f);
        body.setTextIsSelectable(true);
        col.addView(body, matchWrap(0, 0, 0, dp(16)));
        // 1.5.1 links & updates: every row is wired — external
        // links open in the system browser, the install source
        // copies to the clipboard, and 检查更新 runs the same
        // check as the silent startup one, but with feedback.
        TextView linksTitle = text(getString(R.string.about_links_title),
                13, ink2());
        linksTitle.setTypeface(Typeface.create("sans-serif",
                Typeface.BOLD));
        col.addView(linksTitle, matchWrap(dp(4), 0, 0, dp(8)));
        col.addView(aboutLinkRow("↻", R.string.update_check,
                R.string.update_check_desc,
                () -> checkForUpdate(true)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("↗", R.string.link_github_repo,
                R.string.link_github_repo_desc,
                () -> openExternalUrl(UpdateCheck.REPO_URL)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("↗", R.string.link_games_repo,
                R.string.link_games_repo_desc,
                () -> openExternalUrl(UpdateCheck.GAMES_REPO_URL)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("↗", R.string.link_mirror_repo,
                R.string.link_mirror_repo_desc,
                () -> openExternalUrl(UpdateCheck.MIRROR_README_URL)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("↗", R.string.link_latest_release,
                R.string.link_latest_release_desc,
                () -> openExternalUrl(UpdateCheck.RELEASES_LATEST_URL)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("↗", R.string.link_feedback_issue,
                R.string.link_feedback_issue_desc,
                () -> openExternalUrl(UpdateCheck.ISSUES_URL)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("⧉", R.string.link_install_source,
                R.string.link_install_source_desc,
                this::copyInstallSource),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("↗", R.string.link_install_page,
                R.string.link_install_page_desc,
                () -> openExternalUrl(UpdateCheck.INSTALL_PAGE_URL)),
                matchWrap(0, 0, 0, dp(8)));
        col.addView(aboutLinkRow("✦", R.string.skill_center,
                R.string.skill_center_desc,
                () -> showSkillCenter("")),
                matchWrap(0, 0, 0, dp(16)));
        // Copyright + license (1.6): always shown on the About
        // page, never behind a toggle.
        TextView copyright = text(
                getString(R.string.about_copyright), 13, ink());
        copyright.setGravity(Gravity.CENTER);
        copyright.setTextIsSelectable(true);
        col.addView(copyright, matchWrap(0, 0, 0, dp(4)));
        TextView license = text(
                getString(R.string.about_license), 12, ink2());
        license.setGravity(Gravity.CENTER);
        license.setLineSpacing(0, 1.3f);
        license.setTextIsSelectable(true);
        col.addView(license, matchWrap(0, 0, 0, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        builder().setView(scroll)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    /** Glass link row for the About sheet, same construction as
     *  the showSheet rows but without dismissing the dialog —
     *  copying the install source or checking for updates should
     *  keep the About sheet where it is. */
    private LinearLayout aboutLinkRow(String glyph, int titleRes,
                                      int descRes, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Glass.button(glassSpec(18, false),
                darkMode ? Color.argb(80, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        row.setElevation(dp(3));
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setMinimumHeight(dp(56));
        row.setClickable(true);
        row.setFocusable(true);
        String title = getString(titleRes);
        String desc = getString(descRes);
        row.setContentDescription(title + "，" + desc);

        TextView glyphView = text(glyph, 18, accentText());
        glyphView.setGravity(Gravity.CENTER);
        glyphView.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(glyphView, new LinearLayout.LayoutParams(
                dp(32), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(title, 15, ink());
        t.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        texts.addView(t, matchWrap(0, 0, 0, dp(2)));
        TextView st = text(desc, 13, ink2());
        st.setMaxLines(2);
        texts.addView(st, matchWrap(0, 0, 0, 0));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(v -> {
            if (action != null) action.run();
        });
        installPressScale(row);
        return row;
    }

    private String currentVersionName() {
        try {
            String version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
            return version == null ? "" : version;
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Open a link in the system browser. A device with no
     *  browser (or a ROM that blocks the intent) gets a toast,
     *  never a crash. */
    private void openExternalUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
            log("open external " + url);
        } catch (Exception e) {
            log("open external failed " + url + " " + e);
            Toast.makeText(this, R.string.link_open_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Copy the apps.json install-source URL for installers that
     *  accept a source address. */
    private void copyInstallSource() {
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) {
                throw new IllegalStateException("no clipboard service");
            }
            cm.setPrimaryClip(ClipData.newPlainText(
                    getString(R.string.link_install_source),
                    UpdateCheck.APPS_JSON_URL));
            log("install source copied");
            Toast.makeText(this, R.string.link_copied,
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            log("copy install source failed " + e);
            Toast.makeText(this, R.string.link_copy_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------- 1.5.1 update self-check

    /**
     * Check for a newer Android build, mirror-first racing:
     * version.json mirrors (jsDelivr nodes, Statically) launch
     * first, raw and the GitHub API staggered behind; failures
     * switch routes immediately, the highest version seen in
     * the grace window wins (CDN lag must not hide an update),
     * a failed round retries once after backoff （弱网）, and a
     * total failure falls back to the last successful result
     * (7 days, marked stale). First launch doubles as the
     * route probe: the fastest mirror is remembered and tried
     * first next time. Manual always reports back in Chinese;
     * silent only ever shows the new-version dialog. The repo
     * tag (v3.x) is never compared against the Android
     * version — only the asset name / version.json "android".
     */
    private void checkForUpdate(final boolean manual) {
        if (updateCheckInFlight) {
            if (manual) {
                updateCheckManualPending = true;
                Toast.makeText(this, R.string.update_checking,
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
        updateCheckInFlight = true;
        if (manual) {
            Toast.makeText(this, R.string.update_checking,
                    Toast.LENGTH_SHORT).show();
        }
        final String current = currentVersionName();
        // Dedicated thread, not bgExecutor: a slow network must
        // not queue suspended-preview snapshots behind it.
        Thread thread = new Thread(() -> {
            UpdateCheck.UpdateInfo info = null;
            String sourceUsed = null;
            String error = null;
            boolean fetchedAny = false;
            boolean stale = false;
            boolean partial = false;
            for (int round = 0; round < 2 && info == null
                    || (round < 2 && info != null
                            && info.androidVersion == null
                            && !fetchedAny); round++) {
                if (round > 0) {
                    try {
                        Thread.sleep(UpdateCheck.retryDelayMs(0));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                Object[] raced = raceUpdateSources(current);
                UpdateCheck.UpdateInfo best =
                        (UpdateCheck.UpdateInfo) raced[0];
                UpdateCheck.UpdateInfo reachable =
                        (UpdateCheck.UpdateInfo) raced[1];
                if (raced.length > 5 && Boolean.TRUE.equals(raced[5])) {
                    partial = true;
                }
                if (best != null) {
                    info = best;
                    sourceUsed = (String) raced[2];
                    fetchedAny = true;
                    long ms = (Long) raced[3];
                    long now = System.currentTimeMillis();
                    String host = UpdateCheck.hostIdOf(sourceUsed);
                    if (UpdateCheck.shouldRecordPref(
                            prefString(KEY_NET_PREF_HOST, null),
                            prefs.getLong(KEY_NET_PREF_MS, Long.MAX_VALUE),
                            prefs.getLong(KEY_NET_PREF_AT, 0),
                            host, ms, now)) {
                        prefs.edit()
                                .putString(KEY_NET_PREF_HOST, host)
                                .putLong(KEY_NET_PREF_MS, ms)
                                .putLong(KEY_NET_PREF_AT, now)
                                .apply();
                    }
                    prefs.edit()
                            .putString(KEY_UPDATE_CACHE_LATEST,
                                    best.androidVersion)
                            .putString(KEY_UPDATE_CACHE_TAG, best.tag)
                            .putString(KEY_UPDATE_CACHE_URL,
                                    best.releaseUrl)
                            .putLong(KEY_UPDATE_CACHE_AT, now)
                            .apply();
                    break;
                }
                if (reachable != null) {
                    fetchedAny = true;
                    if (info == null) info = reachable;
                }
                error = (String) raced[4];
            }
            if (!fetchedAny) {
                // Offline fallback: last successful check within
                // 7 days, clearly marked stale to the UI.
                long at = prefs.getLong(KEY_UPDATE_CACHE_AT, 0);
                String cachedLatest = prefString(
                        KEY_UPDATE_CACHE_LATEST, null);
                long cacheAge = System.currentTimeMillis() - at;
                if (cachedLatest != null && cacheAge >= 0
                        && cacheAge <= UpdateCheck.NET_PREF_TTL_MS) {
                    info = new UpdateCheck.UpdateInfo(cachedLatest,
                            prefString(KEY_UPDATE_CACHE_URL,
                                    UpdateCheck.RELEASES_LATEST_URL),
                            prefString(KEY_UPDATE_CACHE_TAG, null));
                    fetchedAny = true;
                    stale = true;
                    sourceUsed = "cache";
                }
            }
            final UpdateCheck.UpdateInfo resultInfo = info;
            final String resultSource = sourceUsed;
            final String resultError = error;
            final boolean resultFetchedAny = fetchedAny;
            final boolean resultStale = stale;
            final boolean resultPartial = partial;
            runOnUiThread(() -> {
                updateCheckInFlight = false;
                boolean effectiveManual = manual
                        || updateCheckManualPending;
                updateCheckManualPending = false;
                if (destroyed || isFinishing()) return;
                onUpdateCheckResult(effectiveManual, current,
                        resultInfo, resultSource,
                        resultFetchedAny, resultError, resultStale,
                        resultPartial);
            });
        }, "stardock-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * One racing round: mirror-first sources launch staggered
     * (700ms apart, failure launches the next immediately);
     * after the first determinate version the remaining routes
     * launch at once and a 1200ms grace window collects them,
     * highest version wins (the stagger chain alone took 4.2s,
     * so a lagging mirror answering "up to date" used to end
     * the race before the origin was even asked). An
     * "up to date" verdict additionally waits for every route
     * to settle, capped at 6s; hitting the cap with routes
     * still outstanding marks the result partial (the caller
     * must not claim "up to date"). Returns {best,
     * reachableFallback, sourceUrl, bestMs, lastError, partial}.
     */
    private Object[] raceUpdateSources(String current) {
        String[] sources = UpdateCheck.orderedSources(
                prefString(KEY_NET_PREF_HOST, null),
                prefs.getLong(KEY_NET_PREF_AT, 0),
                System.currentTimeMillis());
        final List<UpdateCheck.UpdateInfo> results =
                Collections.synchronizedList(new ArrayList<>());
        final Map<UpdateCheck.UpdateInfo, String> sourceOf =
                Collections.synchronizedMap(new HashMap<>());
        final Map<UpdateCheck.UpdateInfo, Long> msOf =
                Collections.synchronizedMap(new HashMap<>());
        final String[] lastError = {null};
        final int[] launched = {0};
        final int[] finished = {0};
        final long[] firstBestAt = {0};
        Object lock = new Object();
        for (int i = 0; i < sources.length; i++) {
            final String url = sources[i];
            final int index = i;
            Thread t = new Thread(() -> {
                // Stagger: later routes only launch if earlier
                // ones have not already produced a version, or
                // after their stagger delay (hedged request).
                synchronized (lock) {
                    long deadline = System.currentTimeMillis()
                            + index * 700L;
                    while (System.currentTimeMillis() < deadline
                            && firstBestAt[0] == 0
                            && finished[0] < index) {
                        try {
                            lock.wait(Math.max(1,
                                    deadline - System
                                            .currentTimeMillis()));
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    launched[0]++;
                }
                long started = System.currentTimeMillis();
                try {
                    String body = fetchUpdateSource(url, current);
                    UpdateCheck.UpdateInfo parsed =
                            UpdateCheck.parseUpdateSource(url, body);
                    if (parsed != null) {
                        results.add(parsed);
                        sourceOf.put(parsed, url);
                        msOf.put(parsed, System.currentTimeMillis()
                                - started);
                        synchronized (lock) {
                            if (parsed.androidVersion != null
                                    && firstBestAt[0] == 0) {
                                firstBestAt[0] = System
                                        .currentTimeMillis();
                                // Wake staggered routes: launch
                                // the rest now so the origin/API
                                // answer lands inside the grace
                                // window instead of after it.
                                lock.notifyAll();
                            }
                        }
                    }
                } catch (Exception e) {
                    synchronized (lock) {
                        lastError[0] = url + " " + e;
                    }
                    log("update check route failed "
                            + UpdateCheck.hostIdOf(url) + " " + e);
                } finally {
                    synchronized (lock) {
                        finished[0]++;
                        lock.notifyAll();
                    }
                }
            }, "stardock-update-route-" + i);
            t.setDaemon(true);
            t.start();
        }
        synchronized (lock) {
            long hardDeadline = System.currentTimeMillis() + 20000;
            while (finished[0] < sources.length) {
                long now = System.currentTimeMillis();
                if (firstBestAt[0] != 0) {
                    UpdateCheck.UpdateInfo soFar =
                            UpdateCheck.pickBest(results);
                    boolean hasUpdate = soFar != null
                            && UpdateCheck.compareVersions(
                                    soFar.androidVersion, current) > 0;
                    // Update found: grace window is enough.
                    // "Up to date": every route must settle
                    // (6s cap) -- one lagging mirror must not
                    // hide a live update.
                    if (hasUpdate
                            && now - firstBestAt[0] >= 1200) break;
                    if (!hasUpdate
                            && now - firstBestAt[0] >= 6000) break;
                }
                if (now >= hardDeadline) break;
                try {
                    lock.wait(100);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        boolean partial;
        synchronized (lock) {
            partial = finished[0] < sources.length;
        }
        UpdateCheck.UpdateInfo best = UpdateCheck.pickBest(results);
        UpdateCheck.UpdateInfo reachable = null;
        for (UpdateCheck.UpdateInfo r : results) {
            if (reachable == null) reachable = r;
        }
        String sourceUsed = best == null ? null : sourceOf.get(best);
        long bestMs = best == null || msOf.get(best) == null
                ? 0 : msOf.get(best);
        return new Object[]{best, reachable, sourceUsed, bestMs,
                lastError[0], partial};
    }

    /** One update source's body, 8s timeouts, capped at 512KB
     *  (a release payload is far smaller and version.json is a
     *  few hundred bytes; the cap only guards against a
     *  pathological response). Throws on any non-2xx so the
     *  caller falls through to the next source. */
    private String fetchUpdateSource(String url, String current)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent",
                "StarDock-Android/" + current
                        + " (+" + UpdateCheck.REPO_URL + ")");
        conn.setRequestProperty("Accept",
                UpdateCheck.LATEST_RELEASE_API_URL.equals(url)
                        ? "application/vnd.github+json"
                        : "application/json");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 512 * 1024) break;
                }
                return new String(out.toByteArray(), "UTF-8");
            }
        } finally {
            conn.disconnect();
        }
    }

    private void onUpdateCheckResult(boolean manual, String current,
                                     UpdateCheck.UpdateInfo info,
                                     String sourceUsed,
                                     boolean fetchedAny,
                                     String error, boolean stale,
                                     boolean partial) {
        if (!fetchedAny) {
            // Every source failed (offline, blocked, HTTP
            // errors). Silent stays silent — no network is not
            // an update and must not nag; manual gets the
            // failure toast.
            log("update check failed manual=" + manual
                    + " all sources " + error);
            if (manual) {
                Toast.makeText(this, R.string.update_check_failed,
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        String latest = info == null ? null : info.androidVersion;
        log("update check manual=" + manual + " current=" + current
                + " latestAndroid=" + latest
                + " tag=" + (info == null ? null : info.tag)
                + " source=" + sourceUsed);
        if (latest == null
                || UpdateCheck.parseVersion(current) == null) {
            // Cannot tell — never guess from the repo tag. Silent
            // stays silent; manual points at the Release page.
            if (manual) {
                final String releaseUrl = info != null
                        ? info.releaseUrl
                        : UpdateCheck.RELEASES_LATEST_URL;
                builder().setTitle(R.string.update_check)
                        .setMessage(R.string.update_unknown)
                        .setPositiveButton(R.string.update_view_release,
                                (d, i) -> openExternalUrl(releaseUrl))
                        .setNegativeButton(R.string.cancel, null)
                        .show();
            }
            return;
        }
        String ignored = prefString(
                KEY_IGNORED_UPDATE_VERSION, null);
        if (UpdateCheck.shouldPrompt(current, latest, ignored, manual)) {
            showUpdateDialog(current, latest, info.releaseUrl);
        } else if (manual) {
            // Partial race (cap hit, routes outstanding) must not
            // claim "up to date" -- a lagging mirror could be
            // hiding the update the slow route would have shown.
            Toast.makeText(this,
                    getString(stale
                            ? R.string.update_up_to_date_stale
                            : partial
                            ? R.string.update_no_update_partial
                            : R.string.update_up_to_date, current),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showUpdateDialog(String current, final String latest,
                                  final String releaseUrl) {
        if (updateDialogShowing) return;
        updateDialogShowing = true;
        AlertDialog dialog = builder()
                .setTitle(R.string.update_available_title)
                .setMessage(getString(R.string.update_available_body,
                        latest, current))
                .setPositiveButton(R.string.update_download,
                        (d, i) -> openExternalUrl(releaseUrl))
                .setNegativeButton(R.string.update_later, null)
                .setNeutralButton(R.string.update_ignore_version,
                        (d, i) -> {
                            prefs.edit().putString(
                                    KEY_IGNORED_UPDATE_VERSION, latest)
                                    .apply();
                            log("update version ignored " + latest);
                        })
                .create();
        setDialogDismissListener(dialog,
                d -> updateDialogShowing = false);
        showDialogSafely(dialog);
    }

    private void showLog() {
        Thread reader = new Thread(() -> {
            String body = readLog();
            runOnUiThread(() -> {
                if (!destroyed) showLogSheet(body);
            });
        }, "stardock-log-read");
        reader.setDaemon(true);
        reader.start();
    }

    private void showLogSheet(String body) {
        TextView tv = text(body.isEmpty() ? getString(R.string.log_empty) : body,
                13, ink());
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(0, 1.25f);
        tv.setTextIsSelectable(true);
        tv.setBackground(Glass.surface(glassSpec(18, false)));
        tv.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout col = sheetColumn();
        TextView title = text(getString(R.string.log_title), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(16)));
        col.addView(tv, matchWrap(0, 0, 0, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        // One-tap copy/share back to an AI: the standardised
        // handoff report (machine-readable block + log tail),
        // not just the raw log text on screen.
        builder().setView(scroll)
                .setPositiveButton(R.string.dev_log_copy,
                        (d, i) -> copyDevReport())
                .setNeutralButton(R.string.dev_log_share,
                        (d, i) -> shareDevReport())
                .setNegativeButton(R.string.ok, null)
                .show();
    }

    // --------------------------------------------------------------- result

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SD_PICK || requestCode == REQ_SD_SAVE) {
            int callbackId = sdPendingCallback;
            final BridgeGuard.Session caller = sdPendingSession;
            sdPendingCallback = -1;
            sdPendingSession = null;
            if (callbackId < 0) return;
            if (!isLiveSession(caller)) {
                // Page navigated/profile changed while the picker
                // was open: drop the result, write nothing.
                sdPendingSaveDataUrl = null;
                return;
            }
            if (resultCode != RESULT_OK || data == null
                    || data.getData() == null) {
                sdPendingSaveDataUrl = null;
                sdReply(caller, callbackId, "false");
                return;
            }
            final Uri uri = data.getData();
            final android.content.ClipData clip = data.getClipData();
            final String saveDataUrl = sdPendingSaveDataUrl;
            sdPendingSaveDataUrl = null;
            new Thread(() -> {
                try {
                    if (requestCode == REQ_SD_SAVE) {
                        String b64 = saveDataUrl.substring(
                                saveDataUrl.indexOf(',') + 1);
                        byte[] bytes = android.util.Base64.decode(b64,
                                android.util.Base64.DEFAULT);
                        try (java.io.OutputStream out =
                                getContentResolver()
                                        .openOutputStream(uri)) {
                            if (out == null) throw new java.io
                                    .IOException("no stream");
                            out.write(bytes);
                        }
                        sdReply(caller, callbackId, "true");
                        return;
                    }
                    java.util.List<Uri> uris = new java.util.ArrayList<>();
                    if (clip != null) {
                        for (int i = 0; i < Math.min(16,
                                clip.getItemCount()); i++) {
                            uris.add(clip.getItemAt(i).getUri());
                        }
                    } else {
                        uris.add(uri);
                    }
                    org.json.JSONArray out = new org.json.JSONArray();
                    for (Uri u : uris) {
                        String mime = getContentResolver().getType(u);
                        byte[] bytes;
                        try (java.io.InputStream in =
                                getContentResolver().openInputStream(u)) {
                            if (in == null) throw new java.io
                                    .IOException("no stream");
                            java.io.ByteArrayOutputStream buf =
                                    new java.io.ByteArrayOutputStream();
                            byte[] chunk = new byte[8192];
                            int n;
                            while ((n = in.read(chunk)) > 0) {
                                buf.write(chunk, 0, n);
                                if (buf.size() > 10 * 1024 * 1024) {
                                    throw new java.io.IOException(
                                            "too big");
                                }
                            }
                            bytes = buf.toByteArray();
                        }
                        org.json.JSONObject item =
                                new org.json.JSONObject();
                        item.put("name", u.getLastPathSegment());
                        item.put("size", bytes.length);
                        item.put("type", mime == null
                                ? "application/octet-stream" : mime);
                        item.put("dataUrl", "data:"
                                + (mime == null
                                        ? "application/octet-stream"
                                        : mime)
                                + ";base64," + android.util.Base64
                                        .encodeToString(bytes,
                                                android.util.Base64
                                                        .NO_WRAP));
                        out.put(item);
                    }
                    sdReply(caller, callbackId, out.toString());
                } catch (Throwable e) {
                    sdReply(caller, callbackId, "false");
                }
            }).start();
            return;
        }
        if (requestCode == REQ_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importUri(data.getData());
            } else {
                log("import picker cancelled");
            }
        } else if (requestCode == REQ_PKG_KEY) {
            onKeyFilePicked(resultCode == RESULT_OK && data != null
                    ? data.getData() : null);
        } else if (requestCode == REQ_IMPORT_TREE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importTree(data.getData());
            } else {
                log("folder picker cancelled");
            }
        } else if (requestCode == REQ_QR_SCAN) {
            String scanned = resultCode == RESULT_OK && data != null
                    ? data.getStringExtra("SCAN_RESULT") : null;
            if (scanned != null && !scanned.trim().isEmpty()) {
                log("qr scan result received");
                QuickConnect.DeepLink link = QuickConnect
                        .parsePairingText(scanned);
                if (link != null) {
                    confirmLanJoin(link.host, link.port, link.code,
                            link.room, QuickConnect.METHOD_SCAN,
                            link.secret);
                } else if (QuickConnect.parseDeepLink(scanned)
                        != null
                        || SkillCenter.parseSkillDeepLink(scanned)
                                != null) {
                    handleDeepLinkText(scanned.trim());
                } else {
                    Toast.makeText(this, R.string.lan_scan_invalid,
                            Toast.LENGTH_LONG).show();
                    lanSuggestedMethod =
                            QuickConnect.METHOD_MANUAL;
                    refreshLanPanel();
                }
            } else {
                log("qr scan cancelled");
            }
        } else if (requestCode == REQ_CAPTURE) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && captureUri != null
                    && captureFile != null && captureFile.isFile()
                    && captureFile.length() > 0) {
                result = new Uri[]{captureUri};
            }
            if (fileCallback != null) {
                fileCallback.onReceiveValue(
                        isLiveSession(fileCallbackSession)
                                ? result : null);
                fileCallback = null;
                fileCallbackSession = null;
            }
            if (result == null && captureFile != null) {
                //noinspection ResultOfMethodCallIgnored
                captureFile.delete();
            }
            if (captureUri != null) {
                try {
                    revokeUriPermission(captureUri,
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                    | Intent
                                    .FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Throwable ignored) {
                }
            }
            captureUri = null;
            captureFile = null;
        } else if (requestCode == REQ_FILE_CHOOSER) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = Math.min(100,
                            data.getClipData().getItemCount());
                    result = new Uri[n];
                    for (int i = 0; i < n; i++) {
                        result[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
            if (fileCallback != null) {
                fileCallback.onReceiveValue(
                        isLiveSession(fileCallbackSession)
                                ? result : null);
                fileCallback = null;
                fileCallbackSession = null;
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_GEO_PERMISSIONS
                && pendingGeoCallback != null) {
            boolean granted = false;
            for (int r : grantResults) {
                if (r == PackageManager.PERMISSION_GRANTED) granted = true;
            }
            // Only now invoke: the runtime permission result is
            // real — and only for the session/origin that asked.
            boolean live = isLiveSession(pendingGeoSession)
                    && BridgeGuard.webPermissionOriginAllowed(
                            pendingGeoOrigin, currentTopUrl);
            pendingGeoCallback.invoke(pendingGeoOrigin,
                    granted && live, false);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
            pendingGeoSession = null;
            return;
        }
        if (requestCode == REQ_WRITE_DOWNLOADS) {
            Runnable pending = pendingDownloadAfterPermission;
            pendingDownloadAfterPermission = null;
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted && pending != null) {
                try {
                    pending.run();
                } catch (Throwable e) {
                    log("pending download failed");
                }
            } else {
                Toast.makeText(this, R.string.download_unsupported,
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode == REQ_PERMISSIONS && pendingPermission != null) {
            boolean all = grantResults.length > 0;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) all = false;
            }
            boolean live = isLiveSession(pendingPermissionSession)
                    && BridgeGuard.webPermissionOriginAllowed(
                            pendingPermissionOrigin, currentTopUrl);
            if (all && live) {
                pendingPermission.grant(
                        pendingPermission.getResources());
            } else {
                pendingPermission.deny();
            }
            pendingPermission = null;
            pendingPermissionSession = null;
            pendingPermissionOrigin = null;
        }
    }


    // ------------------------------------------------- 1.3 perf / haptics

    private void initPerfTier() {
        try {
            ActivityManager am = (ActivityManager)
                    getSystemService(ACTIVITY_SERVICE);
            boolean lowRam = am != null && am.isLowRamDevice();
            long totalMem = 0;
            if (am != null) {
                ActivityManager.MemoryInfo info =
                        new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                totalMem = info.totalMem;
            }
            perfTier = PerfPolicy.tier(lowRam, totalMem,
                    Runtime.getRuntime().availableProcessors());
        } catch (Throwable e) {
            perfTier = 1;
        }
        perfUserMode = PerfPolicy.clampMode(
                prefInt(KEY_PERF_MODE, PerfPolicy.MODE_BALANCED));
        readPerfSignals();
        perfEffective = PerfPolicy.effectiveLevel(
                perfUserMode, thermalStatus, powerSave, perfTier);
        applyPerfBudgets();
        registerPerfListeners();
        log("perf tier=" + perfTier + " mode=" + perfUserMode
                + " effective=" + perfEffective
                + " thermal=" + thermalStatus
                + " powerSave=" + powerSave);
    }

    /** Read power-save + thermal status. Thermal needs API 29+;
     *  on API 28 (and if the service is unavailable) the status
     *  stays UNKNOWN, which never caps the mode — power-save
     *  listening still applies there. */
    private void readPerfSignals() {
        try {
            PowerManager pm = (PowerManager)
                    getSystemService(POWER_SERVICE);
            powerSave = pm != null && pm.isPowerSaveMode();
            if (pm != null && Build.VERSION.SDK_INT >= 29) {
                thermalStatus = PerfPolicy.clampThermal(
                        pm.getCurrentThermalStatus());
            } else {
                thermalStatus = PerfPolicy.THERMAL_UNKNOWN;
            }
        } catch (Throwable e) {
            powerSave = false;
            thermalStatus = PerfPolicy.THERMAL_UNKNOWN;
        }
    }

    private void refreshPowerSave() {
        refreshPerfSignals(false);
    }

    private void registerPerfListeners() {
        try {
            PowerManager pm = (PowerManager)
                    getSystemService(POWER_SERVICE);
            if (pm != null && Build.VERSION.SDK_INT >= 29
                    && thermalListener == null) {
                thermalListener = status -> {
                    thermalStatus = PerfPolicy.clampThermal(status);
                    refreshPerfSignals(false);
                };
                pm.addThermalStatusListener(
                        getMainExecutor(), thermalListener);
            }
        } catch (Throwable ignored) {
            thermalListener = null;
        }
        try {
            if (powerSaveReceiver == null) {
                powerSaveReceiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context,
                                          Intent intent) {
                        refreshPerfSignals(false);
                    }
                };
                registerReceiver(powerSaveReceiver, new IntentFilter(
                        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
            }
        } catch (Throwable ignored) {
            powerSaveReceiver = null;
        }
    }

    private void unregisterPerfListeners() {
        cancelPerfUpgrade();
        try {
            PowerManager pm = (PowerManager)
                    getSystemService(POWER_SERVICE);
            if (pm != null && thermalListener != null
                    && Build.VERSION.SDK_INT >= 29) {
                pm.removeThermalStatusListener(thermalListener);
            }
        } catch (Throwable ignored) {
        }
        thermalListener = null;
        try {
            if (powerSaveReceiver != null) {
                unregisterReceiver(powerSaveReceiver);
            }
        } catch (Throwable ignored) {
        }
        powerSaveReceiver = null;
    }

    private void cancelPerfUpgrade() {
        if (perfUpgradeRunnable != null) {
            handler.removeCallbacks(perfUpgradeRunnable);
            perfUpgradeRunnable = null;
        }
    }

    /**
     * Recompute the effective level from live signals. Downgrades
     * (heat / power-save) apply immediately; upgrades wait out
     * PerfPolicy.UPGRADE_HOLD_MS and are re-checked then, so a
     * thermal status flapping around MODERATE/SEVERE cannot make
     * blur/animation/WebView settings oscillate. A manual mode
     * change (immediate=true) applies at once — still capped by
     * heat/power-save, which is the point of the cap.
     */
    private void refreshPerfSignals(boolean immediate) {
        if (destroyed) return;
        readPerfSignals();
        int target = PerfPolicy.effectiveLevel(
                perfUserMode, thermalStatus, powerSave, perfTier);
        if (target == perfEffective) {
            cancelPerfUpgrade();
            return;
        }
        if (target < perfEffective || immediate) {
            cancelPerfUpgrade();
            int before = perfEffective;
            perfEffective = target;
            applyPerfBudgets();
            log("perf effective " + before + " -> " + target
                    + " thermal=" + thermalStatus
                    + " powerSave=" + powerSave);
            if (!immediate) {
                perfToast(target < before
                        ? R.string.perf_auto_downgraded
                        : R.string.perf_auto_restored);
            }
            return;
        }
        // Upgrade: hold, then re-verify the signals still allow it.
        if (perfUpgradeRunnable != null) return;
        perfUpgradeRunnable = () -> {
            perfUpgradeRunnable = null;
            if (destroyed || !activityResumed) return;
            readPerfSignals();
            int now = PerfPolicy.effectiveLevel(
                    perfUserMode, thermalStatus, powerSave, perfTier);
            if (now > perfEffective) {
                int before = perfEffective;
                perfEffective = now;
                applyPerfBudgets();
                log("perf effective " + before + " -> " + now
                        + " (thermal recovery)");
                perfToast(R.string.perf_auto_restored);
            }
        };
        handler.postDelayed(perfUpgradeRunnable,
                PerfPolicy.UPGRADE_HOLD_MS);
    }

    /** Toast for automatic step-down/restore, throttled so repeated
     *  thermal events cannot spam; the settings row always shows
     *  the live state regardless. */
    private void perfToast(int resId) {
        long now = System.currentTimeMillis();
        if (!activityResumed || now - lastPerfToastAt < 60_000L) return;
        lastPerfToastAt = now;
        Toast.makeText(this, getString(resId,
                perfModeName(perfEffective)), Toast.LENGTH_LONG).show();
        announce(getString(resId, perfModeName(perfEffective)));
    }

    private String perfModeName(int mode) {
        switch (PerfPolicy.clampMode(mode)) {
            case PerfPolicy.MODE_PERFORMANCE:
                return getString(R.string.perf_mode_performance);
            case PerfPolicy.MODE_ECO:
                return getString(R.string.perf_mode_eco);
            default:
                return getString(R.string.perf_mode_balanced);
        }
    }

    private String perfReasonText() {
        switch (PerfPolicy.downgradeReason(perfUserMode,
                thermalStatus, powerSave, perfTier)) {
            case PerfPolicy.REASON_POWER_SAVE:
                return getString(R.string.perf_reason_power_save);
            case PerfPolicy.REASON_THERMAL_SEVERE:
                return getString(R.string.perf_reason_thermal_severe);
            case PerfPolicy.REASON_THERMAL_MODERATE:
                return getString(
                        R.string.perf_reason_thermal_moderate);
            case PerfPolicy.REASON_DEVICE_TIER:
                return getString(R.string.perf_reason_device_tier);
            default:
                return null;
        }
    }

    /** Push the current effective level into every budget holder:
     *  memory LRU caps, LocalSite path cache, live WebView settings
     *  and the dock glass. Safe before the WebView/dock exist. */
    private void applyPerfBudgets() {
        thumbCacheCap[0] = PerfPolicy.thumbCacheMaxEntries(
                perfTier, perfEffective);
        thumbCacheByteCap[0] = PerfPolicy.bitmapCacheByteBudget(
                perfTier, perfEffective, 0);
        trimLruToCap(thumbCache, thumbCacheCap[0],
                thumbCacheByteCap[0]);
        profileIconCacheCap[0] =
                PerfPolicy.profileIconCacheMaxEntries(
                        perfTier, perfEffective);
        profileIconCacheByteCap[0] =
                PerfPolicy.bitmapCacheByteBudget(
                        perfTier, perfEffective, 1);
        trimLruToCap(profileIconCache, profileIconCacheCap[0],
                profileIconCacheByteCap[0]);
        if (site != null) {
            site.setCacheBudgets(perfEffective);
        }
        if (web != null) applyWebViewPerfSettings(web);
        if (!PerfPolicy.decorAnimations(perfEffective,
                thermalStatus)) {
            starBreathing = false;
            if (guideStar != null) guideStar.animate().cancel();
            if (sweepAnimator != null) sweepAnimator.cancel();
        } else if (isHomeVisible()) {
            startStarBreathing();
        }
        // Glass follows the level at once: eco/severe releases the
        // backdrop bitmap; an expanded dock re-captures (throttled)
        // at the new scale/blur.
        if (!PerfPolicy.useBackdropBlur(Build.VERSION.SDK_INT,
                perfTier, perfEffective, thermalStatus)) {
            releaseDockBackdrop();
            if (dockGlassOverlay != null) {
                dockGlassOverlay.setBackground(
                        Glass.surface(dockOverlaySpec(0.5f)));
            }
        } else if (dockExpanded) {
            lastGlassCaptureAt = 0;
            captureDockBackdrop(false);
        }
    }

    /** WebView settings per effective level. Hardware acceleration
     *  stays on in every mode (software raster is slower and
     *  hotter for WebView); what changes is pre-raster memory,
     *  HTTP-cache preference and autoplay. Security settings
     *  (file/content access, safe browsing, storage gates) are
     *  deliberately not touched here. */
    private void applyWebViewPerfSettings(WebView w) {
        try {
            WebSettings s = w.getSettings();
            w.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            s.setOffscreenPreRaster(PerfPolicy.offscreenPreRaster(
                    perfTier, perfEffective));
            s.setCacheMode(PerfPolicy.webCacheMode(perfEffective));
            s.setMediaPlaybackRequiresUserGesture(
                    !PerfPolicy.mediaAutoplayAllowed(perfEffective));
            s.setLoadsImagesAutomatically(true);
            s.setBlockNetworkImage(false);
        } catch (Throwable ignored) {
        }
    }

    private void pausePageTimers() {
        if (web == null || timersPausedByPerf) return;
        try {
            web.pauseTimers();
            timersPausedByPerf = true;
        } catch (Throwable ignored) {
        }
    }

    private void resumePageTimersIfPaused() {
        if (web == null || !timersPausedByPerf) return;
        try {
            web.resumeTimers();
        } catch (Throwable ignored) {
        }
        timersPausedByPerf = false;
    }

    /** Decorative animation gate: system setting AND perf budget. */
    private boolean decorAnimationsEnabled() {
        return animationsEnabled() && PerfPolicy.decorAnimations(
                perfEffective, thermalStatus);
    }

    /**
     * Light haptics (1.3). Uses the platform constants and respects
     * the system haptic setting (no IGNORE_GLOBAL_SETTING flag), so
     * users who turned vibration off feel nothing. Never a raw
     * Vibrator pattern.
     */
    /** TalkBack live announcement for key outcomes (design P0). */
    private void announce(String message) {
        try {
            if (root != null && message != null) {
                root.announceForAccessibility(message);
            }
        } catch (Throwable ignored) {
        }
    }

    private void haptic(View view, int constant) {
        try {
            View target = view != null ? view : root;
            if (target != null && target.isHapticFeedbackEnabled()) {
                target.performHapticFeedback(constant);
            }
        } catch (Throwable ignored) {
        }
    }

    private int confirmHaptic() {
        return Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CONFIRM
                : HapticFeedbackConstants.CLOCK_TICK;
    }

    private int rejectHaptic() {
        return Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.REJECT
                : HapticFeedbackConstants.LONG_PRESS;
    }

    /** Page reveal transition for suspend-resume / open / import. */
    private void animatePageReveal() {
        if (web == null || !decorAnimationsEnabled()) return;
        web.animate().cancel();
        web.setAlpha(0.35f);
        web.setScaleX(0.985f);
        web.setScaleY(0.985f);
        web.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(perfTier == 0 ? 180 : 300)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void showSwitchingOverlay() {
        if (switchingOverlay != null || root == null) return;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setBackgroundColor(darkMode
                ? Color.argb(235, 10, 15, 36)
                : Color.argb(235, 244, 247, 255));
        TextView star = text("★", 44, darkMode ? cream()
                : Color.rgb(232, 176, 32));
        star.setGravity(Gravity.CENTER);
        col.addView(star, matchWrap(0, 0, 0, dp(12)));
        TextView label = text(getString(R.string.switching_profile),
                15, ink());
        label.setGravity(Gravity.CENTER);
        col.addView(label, matchWrap(0, 0, 0, 0));
        switchingOverlay = col;
        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (animationsEnabled()) {
            col.setAlpha(0f);
            col.animate().alpha(1f).setDuration(160).start();
            star.animate().scaleX(1.08f).scaleY(1.08f)
                    .setDuration(420)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private void hideSwitchingOverlay() {
        if (switchingOverlay != null && root != null) {
            root.removeView(switchingOverlay);
        }
        switchingOverlay = null;
    }

    /** Old WebView kernel: warn once, never block (1.3). */
    private void checkWebViewKernel() {
        try {
            android.content.pm.PackageInfo info =
                    WebView.getCurrentWebViewPackage();
            if (info == null) {
                log("webview package unknown");
                return;
            }
            int major = PerfPolicy.parseMajorVersion(info.versionName);
            if (major < 0) {
                major = PerfPolicy.parseChromeMajorFromUa(
                        android.webkit.WebSettings.getDefaultUserAgent(this));
            }
            log("webview " + info.packageName + " " + info.versionName);
            if (PerfPolicy.webViewKernelOld(major)) {
                Toast.makeText(this,
                        getString(R.string.webview_old, info.versionName),
                        Toast.LENGTH_LONG).show();
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------- suspended previews (1.3)

    /** Pre-1.3 installs only have the boolean marker + last URL:
     *  synthesize a preview entry (no snapshot) so it shows in the
     *  list instead of only on the resume button. */
    private void migrateSuspendedMarker() {
        try {
            if (isSuspended()
                    && !suspendedStore.hasForProfile(current.id)) {
                String last = prefString(lastUrlKey(), null);
                if (isRestorable(last)) {
                    suspendedStore.upsert(current.id, last,
                            current.entry, System.currentTimeMillis());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncSuspendedMarker() {
        boolean has = suspendedStore.hasForProfile(current.id);
        if (has != isSuspended()) {
            if (has) {
                prefs.edit().putBoolean(suspendedKey(), true).commit();
            } else {
                prefs.edit().remove(suspendedKey()).commit();
            }
        }
    }

    private String suspendedSignatureOf(List<SuspendedStore.Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (SuspendedStore.Entry e : list) {
            sb.append(e.id).append('|').append(e.suspendedAt)
                    .append('|').append(e.snapshot == null ? "-" : e.snapshot)
                    .append(';');
        }
        return sb.toString();
    }

    private void refreshSuspendedSection() {
        if (guideSuspendedSection == null) return;
        List<SuspendedStore.Entry> list = suspendedStore.all();
        String sig = suspendedSignatureOf(list);
        if (sig.equals(suspendedSignature)) return;
        suspendedSignature = sig;
        cancelSuspendedAnim();
        guideSuspendedSection.removeAllViews();
        suspendedHeaderRow = null;
        suspendedBody = null;
        suspendedToggleLabel = null;
        suspendedArrow = null;
        suspendedCount = list.size();
        if (list.isEmpty()) {
            // No suspended pages: the whole section takes no space.
            guideSuspendedSection.setVisibility(View.GONE);
            return;
        }
        guideSuspendedSection.setVisibility(View.VISIBLE);

        // Header row (1.3.1): whole row is the expand/collapse
        // toggle (>=48dp touch target), liquid-glass bar with the
        // title + count on the left and a glass capsule
        // (label + rotating chevron) on the right.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(48));
        header.setBackground(Glass.button(glassSpec(18, false),
                darkMode ? Color.argb(80, 255, 255, 255)
                        : Color.argb(60, 60, 90, 180)));
        header.setElevation(dp(4));
        header.setPadding(dp(16), dp(6), dp(8), dp(6));
        header.setClickable(true);
        header.setFocusable(true);
        header.setOnClickListener(v -> toggleSuspendedSection());
        installPressScale(header);
        suspendedHeaderRow = header;

        TextView title = text(getString(R.string.suspended_section),
                14, ink());
        title.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        title.setLetterSpacing(0.06f);
        title.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        header.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView count = text(getString(R.string.suspended_count,
                suspendedCount), 12, accentText());
        count.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        count.setBackground(Glass.surface(new Glass.Spec(dp(999), dp(1),
                darkMode ? Color.argb(41, 127, 231, 196)
                        : Color.argb(120, 255, 255, 255),
                darkMode ? Color.argb(20, 127, 231, 196)
                        : Color.argb(56, 127, 231, 196),
                darkMode).gloss(darkMode ? 46 : 80, 18)));
        count.setPadding(dp(8), dp(2), dp(8), dp(2));
        count.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.leftMargin = dp(8);
        header.addView(count, countLp);

        View spacer = new View(this);
        spacer.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        header.addView(spacer, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Right glass capsule: Expand/Collapse label + chevron that
        // rotates (down = expanded, right = collapsed). The capsule
        // is decorative; the whole row handles the tap and carries
        // the accessibility description.
        LinearLayout capsule = new LinearLayout(this);
        capsule.setOrientation(LinearLayout.HORIZONTAL);
        capsule.setGravity(Gravity.CENTER);
        capsule.setMinimumHeight(dp(36));
        capsule.setBackground(Glass.surface(new Glass.Spec(dp(999), dp(1),
                darkMode ? Color.argb(41, 127, 231, 196)
                        : Color.argb(120, 255, 255, 255),
                darkMode ? Color.argb(20, 127, 231, 196)
                        : Color.argb(56, 127, 231, 196),
                darkMode).gloss(darkMode ? 46 : 80, 18)));
        capsule.setPadding(dp(12), dp(6), dp(12), dp(6));
        capsule.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        suspendedToggleLabel = text("", 13, accentText());
        suspendedToggleLabel.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        capsule.addView(suspendedToggleLabel,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        suspendedArrow = text("\u25be", 14, accentText());
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        arrowLp.leftMargin = dp(4);
        capsule.addView(suspendedArrow, arrowLp);
        header.addView(capsule, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        guideSuspendedSection.addView(header,
                matchWrap(0, 0, 0, dp(12)));

        // Body: privacy note + preview cards. GONE while collapsed
        // so it occupies no space; only the header row remains.
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        suspendedBody = body;
        TextView privacy = text(getString(R.string.suspended_privacy),
                13, ink2());
        body.addView(privacy, matchWrap(dp(4), 0, 0, dp(12)));
        for (SuspendedStore.Entry entry : list) {
            body.addView(buildSuspendedCard(entry),
                    matchWrap(0, 0, 0, dp(12)));
        }
        body.setVisibility(suspendedExpanded
                ? View.VISIBLE : View.GONE);
        guideSuspendedSection.addView(body, matchWrap(0, 0, 0, 0));
        updateSuspendedToggleUi(false);
    }

    /** Sync capsule label, chevron rotation and accessibility text
     *  with the current expanded state. */
    private void updateSuspendedToggleUi(boolean animateArrow) {
        if (suspendedToggleLabel != null) {
            suspendedToggleLabel.setText(suspendedExpanded
                    ? R.string.suspended_collapse
                    : R.string.suspended_expand);
        }
        if (suspendedArrow != null) {
            float target = suspendedExpanded ? 0f : -90f;
            suspendedArrow.animate().cancel();
            if (animateArrow && animationsEnabled()) {
                suspendedArrow.animate().rotation(target)
                        .setDuration(300)
                        .setInterpolator(new OvershootInterpolator(1.6f))
                        .start();
            } else {
                suspendedArrow.setRotation(target);
            }
        }
        if (suspendedHeaderRow != null) {
            suspendedHeaderRow.setContentDescription(getString(
                    suspendedExpanded
                            ? R.string.suspended_collapse_desc
                            : R.string.suspended_expand_desc,
                    suspendedCount));
            if (Build.VERSION.SDK_INT >= 30) {
                suspendedHeaderRow.setStateDescription(getString(
                        suspendedExpanded
                                ? R.string.suspended_state_expanded
                                : R.string.suspended_state_collapsed));
            }
        }
    }

    private void toggleSuspendedSection() {
        suspendedExpanded = !suspendedExpanded;
        // commit (not apply): the choice must survive a process kill
        // right after the tap, same as the suspended marker.
        prefs.edit().putBoolean(KEY_SUSPENDED_EXPANDED,
                suspendedExpanded).commit();
        haptic(root, HapticFeedbackConstants.CLOCK_TICK);
        updateSuspendedToggleUi(true);
        animateSuspendedBody();
        log("suspended section " + (suspendedExpanded
                ? "expanded" : "collapsed"));
    }

    private void cancelSuspendedAnim() {
        if (suspendedAnim != null) {
            // Drop listeners first: a cancelled animator still fires
            // onAnimationEnd, which must not snap the rebuilt body.
            suspendedAnim.removeAllListeners();
            suspendedAnim.removeAllUpdateListeners();
            suspendedAnim.cancel();
            suspendedAnim = null;
        }
    }

    /** Elastic height animation for the card body: expand overshoots
     *  slightly and settles, collapse eases shut, then the body goes
     *  GONE (no placeholder space). Respects the system animation
     *  setting; toggling mid-animation reverses from the current
     *  height instead of jumping. */
    private void animateSuspendedBody() {
        final LinearLayout body = suspendedBody;
        if (body == null || guideSuspendedSection == null) return;
        cancelSuspendedAnim();
        final boolean expand = suspendedExpanded;
        int width = guideSuspendedSection.getWidth();
        if (!animationsEnabled() || width <= 0) {
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) body.getLayoutParams();
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            body.setLayoutParams(lp);
            body.setAlpha(1f);
            body.setVisibility(expand ? View.VISIBLE : View.GONE);
            return;
        }
        body.measure(View.MeasureSpec.makeMeasureSpec(width,
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED));
        final int full = body.getMeasuredHeight();
        final int start = body.getVisibility() == View.VISIBLE
                ? body.getHeight() : 0;
        final int end = expand ? full : 0;
        if (expand && body.getVisibility() != View.VISIBLE) {
            // Start from zero height so the first frame never flashes
            // the full card list before the animation takes over.
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) body.getLayoutParams();
            lp.height = 0;
            body.setLayoutParams(lp);
            body.setAlpha(0.35f);
            body.setVisibility(View.VISIBLE);
        }
        ValueAnimator anim = ValueAnimator.ofInt(start, end);
        anim.setDuration(expand ? 380 : 300);
        anim.setInterpolator(expand
                ? new OvershootInterpolator(0.7f)
                : new DecelerateInterpolator(1.2f));
        anim.addUpdateListener(a -> {
            int h = Math.max(0, (Integer) a.getAnimatedValue());
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) body.getLayoutParams();
            lp.height = h;
            body.setLayoutParams(lp);
            float f = a.getAnimatedFraction();
            body.setAlpha(expand
                    ? Math.min(1f, 0.35f + 0.65f * f)
                    : Math.max(0.3f, 1f - 0.7f * f));
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (suspendedAnim == anim) suspendedAnim = null;
                LinearLayout.LayoutParams lp =
                        (LinearLayout.LayoutParams) body.getLayoutParams();
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                body.setLayoutParams(lp);
                body.setAlpha(1f);
                body.setVisibility(expand ? View.VISIBLE : View.GONE);
            }
        });
        suspendedAnim = anim;
        anim.start();
    }

    private View buildSuspendedCard(final SuspendedStore.Entry entry) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Glass.button(glassSpec(24, true),
                darkMode ? Color.argb(70, 255, 255, 255)
                        : Color.argb(50, 60, 90, 180)));
        card.setElevation(dp(8));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setClickable(true);
        card.setFocusable(true);
        String title = entry.title != null ? entry.title
                : getString(R.string.suspended_untitled);
        Profiles.Profile ownerForDesc = profiles.byId(entry.profileId);
        card.setContentDescription(getString(
                R.string.suspended_resume_desc, title)
                + "，" + (ownerForDesc != null
                        ? displayName(ownerForDesc) : entry.profileId)
                + "，" + new SimpleDateFormat("MM-dd HH:mm",
                        Locale.getDefault()).format(new Date(entry.suspendedAt)));
        card.setOnClickListener(v -> resumeSuspended(entry));
        installPressScale(card);

        // Thumbnail with placeholder star behind it.
        FrameLayout thumbWrap = new FrameLayout(this);
        thumbWrap.setBackground(Glass.surface(glassSpec(18, false)));
        TextView placeholder = text("★", 40, darkMode ? cream()
                : Color.rgb(232, 176, 32));
        placeholder.setGravity(Gravity.CENTER);
        thumbWrap.addView(placeholder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setContentDescription(null);
        thumbWrap.addView(thumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(168));
        thumbLp.bottomMargin = dp(12);
        card.addView(thumbWrap, thumbLp);
        loadThumbnail(entry, thumb);

        TextView titleView = text(title, 15, ink());
        titleView.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(titleView, matchWrap(dp(4), 0, dp(4), dp(2)));

        Profiles.Profile owner = profiles.byId(entry.profileId);
        String profileName = owner != null ? displayName(owner)
                : entry.profileId;
        String when = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                .format(new Date(entry.suspendedAt));
        TextView meta = text(getString(R.string.suspended_meta,
                profileName, when), 13, ink2());
        meta.setMaxLines(1);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(meta, matchWrap(dp(4), 0, dp(4), dp(12)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button resume = smallGlassButton(
                "▶  " + getString(R.string.suspended_resume), true);
        resume.setOnClickListener(v -> resumeSuspended(entry));
        actions.addView(resume, new LinearLayout.LayoutParams(0,
                dp(48), 1f));
        Button close = smallGlassButton(
                "✕  " + getString(R.string.suspended_close), false);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                0, dp(48), 1f);
        closeLp.leftMargin = dp(8);
        close.setOnClickListener(v -> closeSuspended(entry));
        actions.addView(close, closeLp);
        card.addView(actions, matchWrap(0, 0, 0, 0));
        return card;
    }

    private Button smallGlassButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setAllCaps(false);
        if (primary) {
            b.setTextColor(Color.rgb(35, 26, 5));
            b.setBackground(Glass.button(new Glass.Spec(dp(18), dp(1),
                    new int[]{Color.rgb(255, 243, 196), cream(),
                            Color.rgb(255, 216, 115)},
                    new float[]{0f, 0.55f, 1f},
                    Glass.rimStops(darkMode), Glass.rimPositions())
                    .gloss(120, 30),
                    Color.argb(70, 120, 90, 0)));
        } else {
            b.setTextColor(ink());
            b.setBackground(Glass.button(glassSpec(18, false),
                    darkMode ? Color.argb(80, 255, 255, 255)
                            : Color.argb(60, 60, 90, 180)));
        }
        installPressScale(b);
        return b;
    }

    /** Async thumbnail decode with an in-memory cache; the JPEG on
     *  disk is already capped (<=480px wide, <=128KB). */
    private void loadThumbnail(final SuspendedStore.Entry entry,
                               final ImageView target) {
        File file = suspendedStore.snapshotFile(entry);
        if (file == null || !file.isFile()) return;
        Bitmap cached = thumbCache.get(entry.id);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setTag(entry.id);
        bgExecute(() -> {
            Bitmap decoded = null;
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                        || file.length() > 4L * 1024 * 1024) {
                    return;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 1;
                while (bounds.outWidth / (opts.inSampleSize * 2) >= 360
                        || bounds.outHeight
                        / (opts.inSampleSize * 2) >= 720) {
                    opts.inSampleSize *= 2;
                }
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                decoded = BitmapFactory.decodeFile(
                        file.getAbsolutePath(), opts);
            } catch (Throwable ignored) {
            }
            if (decoded == null) return;
            final Bitmap bitmap = decoded;
            runOnUiThread(() -> {
                if (destroyed) {
                    bitmap.recycle();
                    return;
                }
                // Replace reference only; the old bitmap may
                // still be on screen in another card.
                thumbCache.put(entry.id, bitmap);
                trimLruToCap(thumbCache, thumbCacheCap[0],
                        thumbCacheByteCap[0]);
                if (entry.id.equals(target.getTag())) {
                    target.setImageBitmap(bitmap);
                    if (animationsEnabled()) {
                        target.setAlpha(0f);
                        target.animate().alpha(1f).setDuration(240).start();
                    }
                }
            });
        });
    }

    private void resumeSuspended(SuspendedStore.Entry entry) {
        if (entry == null) return;
        haptic(root, HapticFeedbackConstants.CLOCK_TICK);
        if (entry.profileId != null && entry.profileId.equals(current.id)) {
            // Same profile: exact live state when still loaded.
            suspendedStore.remove(entry);
            suspendedSignature = "";
            syncSuspendedMarker();
            openSite(entry.url);
            refreshGuide();
            log("suspended resumed (current profile)");
            return;
        }
        Profiles.Profile target = profiles.byId(entry.profileId);
        if (target == null) {
            suspendedStore.remove(entry);
            suspendedSignature = "";
            refreshGuide();
            return;
        }
        // Other profile: isolation requires the restart switch. Point
        // its last-URL at the suspended page first; the switch launch
        // clears the marker/entry and opens that page. If relaunch
        // fails, cold-start home still offers "continue last page".
        prefs.edit()
                .putString("lastUrl_" + Profiles.sanitize(target.id),
                        entry.url)
                .putBoolean("suspended_" + Profiles.sanitize(target.id),
                        true)
                .commit();
        suspendedStore.remove(entry);
        suspendedSignature = "";
        log("suspended resumed via profile switch -> " + target.id);
        switchProfile(target);
    }

    private void closeSuspended(SuspendedStore.Entry entry) {
        if (entry == null) return;
        boolean isCurrent = entry.profileId != null
                && entry.profileId.equals(current.id);
        boolean wasNewestCurrent = isCurrent
                && suspendedStore.newestForProfile(current.id) == entry;
        suspendedStore.remove(entry);
        thumbCache.remove(entry.id);
        suspendedSignature = "";
        if (isCurrent) {
            syncSuspendedMarker();
            if (wasNewestCurrent && !suspendedStore.hasForProfile(current.id)
                    && web != null && isRestorable(web.getUrl())
                    && entry.url != null
                    && entry.url.equals(web.getUrl())) {
                // Closing the live suspended page = direct exit for
                // that page (data kept, preview + snapshot deleted).
                pageClosed = true;
                invalidateBridgeSession();
                try {
                    CookieManager.getInstance().flush();
                } catch (Exception ignored) {
                }
                prefs.edit().remove(lastUrlKey())
                        .remove(suspendedKey()).commit();
                lastRecordedUrl = null;
                web.stopLoading();
                web.loadUrl("about:blank");
            }
        }
        refreshGuide();
        haptic(root, HapticFeedbackConstants.CLOCK_TICK);
        Toast.makeText(this, R.string.suspended_closed,
                Toast.LENGTH_SHORT).show();
        log("suspended entry closed");
    }

    /**
     * Capture the suspended page thumbnail without slowing the
     * suspend action: PixelCopy the WebView rect into a capped-size
     * bitmap (async), JPEG-compress + write on the background thread,
     * then refresh the card. Falls back to drawing the WebView into
     * a scaled canvas when PixelCopy fails (some OEM surfaces).
     * Snapshot stays in app-private storage, excluded from backup.
     */
    private void captureSuspendedSnapshot(
            final SuspendedStore.Entry entry, final Runnable onDone) {
        if (web == null || entry == null) {
            if (onDone != null) onDone.run();
            return;
        }
        final int viewW = web.getWidth();
        final int viewH = web.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            if (onDone != null) onDone.run();
            return;
        }
        int targetW = PerfPolicy.snapshotWidthPx(
                perfTier, viewW, perfEffective);
        int targetH = Math.max(1,
                (int) ((long) viewH * targetW / viewW));
        // Cap height too (very tall foldables): crop, don't stretch.
        targetH = Math.min(targetH, targetW * 2);
        final int snapW = targetW;
        final int snapH = targetH;
        final Bitmap bitmap;
        try {
            bitmap = Bitmap.createBitmap(targetW, targetH,
                    Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            log("snapshot skipped (OOM)");
            if (onDone != null) onDone.run();
            return;
        }
        int[] loc = new int[2];
        web.getLocationInWindow(loc);
        Rect src = new Rect(loc[0], loc[1],
                loc[0] + viewW,
                loc[1] + (int) ((long) viewW * targetH / targetW));
        final boolean[] finished = {false};
        final int handleVis = dockHandle != null
                ? dockHandle.getVisibility() : View.GONE;
        if (dockHandle != null) dockHandle.setVisibility(View.INVISIBLE);
        final Runnable finish = () -> {
            if (finished[0]) return;
            finished[0] = true;
            if (dockHandle != null) dockHandle.setVisibility(handleVis);
            if (onDone != null) onDone.run();
        };
        // Never let a hung PixelCopy stall the suspend transition.
        handler.postDelayed(finish, 400);
        try {
            PixelCopy.request(getWindow(), src, bitmap, result -> {
                if (result == PixelCopy.SUCCESS) {
                    compressSnapshot(entry, bitmap);
                } else {
                    bitmap.recycle();
                    drawSnapshotFallback(entry, snapW, snapH);
                }
                finish.run();
            }, handler);
        } catch (Throwable e) {
            bitmap.recycle();
            drawSnapshotFallback(entry, snapW, snapH);
            finish.run();
        }
    }

    private void drawSnapshotFallback(SuspendedStore.Entry entry,
                                      int targetW, int targetH) {
        if (web == null || destroyed) return;
        try {
            Bitmap bitmap = Bitmap.createBitmap(targetW, targetH,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            float scale = (float) targetW / Math.max(1, web.getWidth());
            canvas.scale(scale, scale);
            web.draw(canvas);
            compressSnapshot(entry, bitmap);
        } catch (Throwable e) {
            log("snapshot fallback failed");
        }
    }

    private void compressSnapshot(final SuspendedStore.Entry entry,
                                  final Bitmap bitmap) {
        boolean queued = bgExecute(() -> {
            try {
                byte[] jpeg = null;
                for (int quality : PerfPolicy.snapshotQualityLadder()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bos);
                    jpeg = bos.toByteArray();
                    if (jpeg.length <= PerfPolicy.snapshotMaxBytes()) break;
                }
                if (jpeg == null
                        || jpeg.length > PerfPolicy.snapshotMaxBytes() * 2) {
                    return;
                }
                String name = SuspendedStore.snapshotNameFor(entry.id);
                File target = new File(suspendedStore.snapshotDir(), name);
                if (SuspendedStore.writeSnapshot(target, jpeg)) {
                    suspendedStore.setSnapshot(entry, name);
                    runOnUiThread(() -> {
                        if (destroyed) return;
                        thumbCache.remove(entry.id);
                        suspendedSignature = "";
                        if (isHomeVisible()) refreshGuide();
                    });
                }
            } catch (Throwable e) {
                log("snapshot compress failed");
            } finally {
                if (!bitmap.isRecycled()) bitmap.recycle();
            }
        });
        if (!queued && !bitmap.isRecycled()) bitmap.recycle();
    }

    // ------------------------------------- 1.6 .stardock permissions

    /**
     * Default-deny gate: a profile imported from a .stardock package
     * may only use declared permissions. Plain HTML/ZIP/paste/share
     * profiles carry the synthetic undeclared-defaults record
     * (network+storage only); legacy profiles with pkg == null are
     * gated by the same defaults — no manifest never means more
     * permission than declaring.
     */
    /** network 有效权限 + 域名白名单（声明白名单时名单外拦截并记
     *  访问日志；未声明白名单 = 任意域名，导入确认已明示）。 */
    private boolean networkHostAllowed(String host) {
        if (current != null && current.pkgCorrupt) return false;
        if (current == null || current.pkg == null) {
            return PackageManifest.undeclaredAllows(
                    PackageManifest.PERM_NETWORK);
        }
        boolean ok = current.pkg.networkHostAllowed(host);
        if (!ok && current.pkg.networkAllowlist != null) {
            current.pkg.logAccess("network", "network", host,
                    "deny", "blocked");
            scheduleLogSave();
        }
        return ok;
    }

    /** Batch access-log persistence (IoCoalescer): the first log
     *  entry arms a perf-mode window, the rest are absorbed, one
     *  save flushes them. Grant/revoke/metadata saves stay
     *  synchronous; only the metadata-only log is deferred, and
     *  onPause flushes it (flushDeferredLogSave). */
    private void scheduleLogSave() {
        long delay = logSaveCoalescer.markDirty(
                System.currentTimeMillis(),
                PerfPolicy.deferredSaveWindowMs(perfEffective));
        if (delay >= 0) {
            handler.postDelayed(logSaveFlush, delay);
        }
    }

    private void flushDeferredLogSave() {
        handler.removeCallbacks(logSaveFlush);
        if (logSaveCoalescer.consumePending()) {
            profiles.save();
        }
    }

    private boolean pkgAllows(String perm) {
        if (current != null && current.pkgCorrupt) {
            return false; // corrupt permission record: zero
        }
        if (current == null) {
            return PackageManifest.undeclaredAllows(perm);
        }
        if (current.pkg == null) {
            return PackageManifest.undeclaredAllows(perm);
        }
        return current.pkg.hasPermission(perm);
    }

    /**
     * Undeclared-permission confirmation for plain ZIP / bare HTML /
     * paste / share / folder imports: states the default limits and
     * that this is not a complete sandbox; nothing imports until
     * the user confirms. onCancel must clean up staged files and
     * roll back any import target, exactly like a rejected package.
     */
    private void showUndeclaredConfirm(final Runnable onConfirm,
                                       final Runnable onCancel) {
        final boolean[] decided = {false};
        Runnable reject = () -> {
            if (decided[0]) return;
            decided[0] = true;
            if (onCancel != null) onCancel.run();
        };
        AlertDialog dialog = builder()
                .setTitle(R.string.undeclared_import_title)
                .setMessage(R.string.undeclared_import_body)
                .setPositiveButton(R.string.undeclared_import_action,
                        (d, i) -> {
                            if (decided[0]) return;
                            decided[0] = true;
                            onConfirm.run();
                        })
                .setNegativeButton(R.string.cancel,
                        (d, i) -> reject.run())
                .setOnCancelListener(d -> reject.run())
                .create();
        if (!showDialogSafely(dialog)) reject.run();
    }

    /** Localized permission name for dialogs and denial toasts. */
    private String permLabel(String perm) {
        if (perm == null) return "";
        switch (perm) {
            case PackageManifest.PERM_NETWORK:
                return getString(R.string.pkg_perm_network);
            case PackageManifest.PERM_LAN:
                return getString(R.string.pkg_perm_lan);
            case PackageManifest.PERM_STORAGE:
                return getString(R.string.pkg_perm_storage);
            case PackageManifest.PERM_CAMERA:
                return getString(R.string.pkg_perm_camera);
            case PackageManifest.PERM_MICROPHONE:
                return getString(R.string.pkg_perm_microphone);
            case PackageManifest.PERM_LOCATION:
                return getString(R.string.pkg_perm_location);
            case PackageManifest.PERM_CLIPBOARD:
                return getString(R.string.pkg_perm_clipboard);
            case PackageManifest.PERM_DOWNLOADS:
                return getString(R.string.pkg_perm_downloads);
            case PackageManifest.PERM_NOTIFICATIONS:
                return getString(R.string.pkg_perm_notifications);
            case PackageManifest.PERM_SENSORS:
                return getString(R.string.pkg_perm_sensors);
            case PackageManifest.PERM_BLUETOOTH:
                return getString(R.string.pkg_perm_bluetooth);
            case PackageManifest.PERM_NFC:
                return getString(R.string.pkg_perm_nfc);
            case PackageManifest.PERM_SECURE_STORE:
                return getString(R.string.pkg_perm_secure_store);
            case PackageManifest.PERM_BACKGROUND_SYNC:
                return getString(R.string.pkg_perm_background_sync);
            case PackageManifest.PERM_FILES:
                return getString(R.string.pkg_perm_files);
            case PackageManifest.PERM_PHOTOS:
                return getString(R.string.pkg_perm_photos);
            default:
                return perm;
        }
    }

    /** Tell the user a package permission was denied (throttled). */
    private void denyPkgPermission(final String perm) {
        log("pkg denied " + perm);
        runOnUiThread(() -> {
            long now = System.currentTimeMillis();
            if (destroyed || now - lastPkgDenyToastAt < 3000) return;
            lastPkgDenyToastAt = now;
            Toast.makeText(this, getString(R.string.pkg_perm_denied,
                    permLabel(perm)), Toast.LENGTH_LONG).show();
        });
    }

    /** Storage stays baseline-on (see configureWebView). */
    private void applyPackageStorageSettings() {
        if (web == null) return;
        boolean allowed = true;
        web.getSettings().setDomStorageEnabled(allowed);
        web.getSettings().setDatabaseEnabled(allowed);
        CookieManager.getInstance().setAcceptCookie(allowed);
        CookieManager.getInstance().setAcceptThirdPartyCookies(
                web, allowed);
    }

    // ------------------------------------------------ shell bridge host

    /** Mint the main-frame session for a fresh local navigation.
     *  The token is 256 bits from SecureRandom, hex-encoded; it
     *  reaches page JS only inside the injected closure. */
    private BridgeGuard.Session mintBridgeSession() {
        byte[] raw = new byte[32];
        bridgeRandom.nextBytes(raw);
        StringBuilder hex = new StringBuilder(64);
        for (byte b : raw) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        sdAuthorizeGrants.clear();
        return new BridgeGuard.Session(
                current == null ? "" : current.id,
                BridgeGuard.LOCAL_ORIGIN,
                bridgeGeneration.incrementAndGet(),
                hex.toString());
    }

    /** Invalidate the live session (site replaced by an import,
     *  direct exit, profile content swap): outstanding tokens
     *  and async replies die with it. */
    private void invalidateBridgeSession() {
        bridgeSession = null;
        bridgeGeneration.incrementAndGet();
        sdAuthorizeGrants.clear();
    }

    @Override
    public BridgeGuard.Session bridgeSessionForToken(String token) {
        BridgeGuard.Session session = bridgeSession;
        if (session == null || !session.tokenMatches(token)) {
            return null;
        }
        // Bound to the current profile and the local origin, not
        // merely to whoever once held the token.
        if (current == null
                || !session.profileId.equals(current.id)
                || !BridgeGuard.LOCAL_ORIGIN.equals(session.origin)
                || !BridgeGuard.isLocalOrigin(currentTopUrl)) {
            return null;
        }
        return session;
    }

    /** True while {@code caller} is still the live session: the
     *  gate every asynchronous reply / dialog result must pass
     *  before it may land in the page. */
    private boolean isLiveSession(BridgeGuard.Session caller) {
        BridgeGuard.Session session = bridgeSession;
        return caller != null && session != null
                && caller.sameBinding(session)
                && current != null
                && caller.profileId.equals(current.id)
                && BridgeGuard.isLocalOrigin(currentTopUrl);
    }

    private boolean isLocalTopPage() {
        return bridgeSession != null
                && BridgeGuard.isLocalOrigin(currentTopUrl);
    }

    // ---- native tier enforcement (once/session/always) ----
    // The JS authorize() pre-ask is a convenience only. Every
    // native entry point that needs a permission runs this gate
    // itself, so calling shellBridge.sdCall (or the clipboard /
    // download / LAN bridges) directly, skipping window.StarDock,
    // prompts or is denied exactly the same way.

    /** Consume a one-shot authorize() approval for {@code perm}
     *  bound to this session; true when one was waiting. */
    private boolean consumeAuthorizeGrant(
            BridgeGuard.Session caller, String perm) {
        long[] grant = sdAuthorizeGrants.remove(perm);
        return grant != null && caller != null
                && grant[0] == caller.generation
                && System.currentTimeMillis() <= grant[1];
    }

    private void recordAuthorizeGrant(
            BridgeGuard.Session caller, String perm) {
        if (caller == null || perm == null) return;
        sdAuthorizeGrants.put(perm, new long[]{
                caller.generation,
                System.currentTimeMillis() + 60_000L});
    }

    /**
     * Run {@code onAllow} only when the permission's tier allows
     * this call, prompting natively first when the tier says so.
     * {@code clipboardRead} forces a per-read prompt (no silent
     * clipboard path) unless the user just approved authorize().
     * UI thread only. Exactly one of onAllow/onDeny runs, and
     * only while the caller's session is still live.
     */
    private void enforceTier(final BridgeGuard.Session caller,
                             final String perm,
                             final boolean clipboardRead,
                             final Runnable onAllow,
                             final Runnable onDeny) {
        if (!isLiveSession(caller)) {
            if (onDeny != null) onDeny.run();
            return;
        }
        PackageManifest pkg = current == null ? null : current.pkg;
        if (pkg == null) {
            // Undeclared content: baseline only, never promptable
            // into a sensitive permission it never declared.
            if (PackageManifest.undeclaredAllows(perm)
                    && !clipboardRead) {
                onAllow.run();
            } else if (onDeny != null) {
                onDeny.run();
            }
            return;
        }
        boolean justAuthorized = consumeAuthorizeGrant(caller, perm);
        String decision = BridgeGuard.tierDecision(
                pkg.declaredPermissions(), pkg.granted, pkg.tiers,
                perm, sessionApprovedFor(caller.profileId),
                clipboardRead, justAuthorized);
        if ("allow".equals(decision)) {
            pkg.logAccess("use", perm, null, "allow", null);
            scheduleLogSave();
            onAllow.run();
            return;
        }
        if ("deny".equals(decision)) {
            pkg.logAccess("deny", perm, null, "deny", null);
            scheduleLogSave();
            denyPkgPermission(perm);
            if (onDeny != null) onDeny.run();
            return;
        }
        promptTier(caller, perm, clipboardRead, onAllow, onDeny);
    }

    /** Synchronous variant for bridge methods that must answer
     *  in the same turn (downloads/LAN/clipboard-write): true
     *  only when the tier already allows; when a prompt is due
     *  it is shown and the call is refused — approval records
     *  session/always (or a one-shot grant the retry consumes),
     *  so the page's next attempt proceeds. */
    private boolean enforceTierSync(
            final BridgeGuard.Session caller, final String perm) {
        if (!isLiveSession(caller)) return false;
        PackageManifest pkg = current == null ? null : current.pkg;
        if (pkg == null) {
            return PackageManifest.undeclaredAllows(perm);
        }
        boolean justAuthorized = consumeAuthorizeGrant(caller, perm);
        String decision = BridgeGuard.tierDecision(
                pkg.declaredPermissions(), pkg.granted, pkg.tiers,
                perm, sessionApprovedFor(caller.profileId),
                false, justAuthorized);
        if ("allow".equals(decision)) {
            // No per-call access log here: LAN sends and similar
            // sync paths are high-frequency; prompts and denials
            // are logged, routine allowed calls are not.
            return true;
        }
        if ("deny".equals(decision)) {
            pkg.logAccess("deny", perm, null, "deny", null);
            scheduleLogSave();
            denyPkgPermission(perm);
            return false;
        }
        runOnUiThread(() -> promptTier(caller, perm, false,
                () -> recordAuthorizeGrant(caller, perm), null));
        return false;
    }

    /** The once/session/always/deny confirmation. For clipboard
     *  reads the choices collapse to allow-once/deny: approving
     *  a read never makes future reads silent. */
    private void promptTier(final BridgeGuard.Session caller,
                            final String perm,
                            final boolean clipboardRead,
                            final Runnable onAllow,
                            final Runnable onDeny) {
        if (destroyed || isFinishing() || tierPromptShowing
                || !isLiveSession(caller)) {
            if (onDeny != null) onDeny.run();
            return;
        }
        final PackageManifest pkg =
                current == null ? null : current.pkg;
        if (pkg == null) {
            if (onDeny != null) onDeny.run();
            return;
        }
        tierPromptShowing = true;
        String reason = pkg.permissionReasons.get(perm);
        String[] choices = clipboardRead
                ? new String[]{"仅本次", "拒绝"}
                : new String[]{"仅本次", "本次运行", "始终允许",
                        "拒绝"};
        builder()
                .setTitle(displayName(current) + " 请求"
                        + permLabel(perm) + "权限")
                .setMessage(reason != null ? reason
                        : "作者未说明用途。拒绝不会影响已保存的数据，可随时在配置的权限区改判。")
                .setItems(choices, (d, which) -> {
                    tierPromptShowing = false;
                    boolean denied = clipboardRead
                            ? which == 1 : which == 3;
                    if (denied || !isLiveSession(caller)) {
                        pkg.logAccess("deny", perm, null, "deny",
                                null);
                        profiles.save();
                        if (onDeny != null) onDeny.run();
                        return;
                    }
                    if (!clipboardRead && which == 1) {
                        sdSessionApproved.add(sessionApprovalKey(
                                caller.profileId, perm));
                    }
                    if (!clipboardRead && which == 2) {
                        if (pkg.tiers == null) {
                            pkg.tiers = new java.util
                                    .LinkedHashMap<>();
                        }
                        pkg.tiers.put(perm, "always");
                    }
                    pkg.logAccess("grant", perm, null, "allow",
                            clipboardRead ? "once"
                                    : new String[]{"once", "session",
                                            "always"}[which]);
                    profiles.save();
                    onAllow.run();
                })
                .setOnCancelListener(d -> {
                    tierPromptShowing = false;
                    if (onDeny != null) onDeny.run();
                })
                .show();
    }

    /** Dialog title identifying who is asking: the local app by
     *  name, a remote page by its origin host. */
    private String jsDialogTitle(String url) {
        if (BridgeGuard.isLocalOrigin(url)) {
            return current == null ? getString(R.string.app_name)
                    : displayName(current);
        }
        String origin = BridgeGuard.normalizeOrigin(url);
        return origin == null ? getString(R.string.app_name)
                : origin;
    }

    /** Which declared permission a file chooser maps to. */
    private String fileChooserPerm(String[] accepts) {
        if (accepts != null) {
            for (String accept : accepts) {
                if (accept == null) continue;
                String a = accept.trim().toLowerCase(
                        java.util.Locale.ROOT);
                if (a.startsWith("image/") || a.startsWith("video/")
                        || a.equals(".png") || a.equals(".jpg")
                        || a.equals(".jpeg") || a.equals(".gif")
                        || a.equals(".webp") || a.equals(".mp4")
                        || a.equals(".mov")) {
                    return PackageManifest.PERM_PHOTOS;
                }
            }
        }
        return PackageManifest.PERM_FILES;
    }

    /** Open the system picker/capture for an already-confirmed
     *  file chooser, bound to the session that asked. */
    private void openFilePicker(BridgeGuard.Session session,
                                ValueCallback<Uri[]> callback,
                                WebChromeClient.FileChooserParams params,
                                String[] accepts, boolean capture) {
        if (!isLiveSession(session)) {
            callback.onReceiveValue(null);
            return;
        }
        fileCallback = callback;
        fileCallbackSession = session;
        if (capture && startCapture(accepts)) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        String[] mimes = acceptMimes(accepts);
        if (mimes.length == 1) {
            intent.setType(mimes[0]);
        } else if (mimes.length > 1) {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
        } else {
            intent.setType("*/*");
        }
        if (params != null && params.getMode()
                == WebChromeClient.FileChooserParams
                        .MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_FILE_CHOOSER);
        } catch (Exception e) {
            // Some OEM ROMs lack a DocumentsUI: fall back to
            // the generic content picker before giving up.
            try {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType(intent.getType());
                if (mimes.length > 1) {
                    fallback.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
                }
                if (params != null && params.getMode()
                        == WebChromeClient.FileChooserParams
                                .MODE_OPEN_MULTIPLE) {
                    fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,
                            true);
                }
                startActivityForResult(fallback, REQ_FILE_CHOOSER);
            } catch (Exception e2) {
                fileCallback = null;
                fileCallbackSession = null;
                callback.onReceiveValue(null);
            }
        }
    }

    /** enforceTier for several permissions in sequence (camera +
     *  microphone in one getUserMedia request). */
    private void enforceTiers(final BridgeGuard.Session caller,
                              final List<String> perms,
                              final int index,
                              final Runnable onAllow,
                              final Runnable onDeny) {
        if (index >= perms.size()) {
            onAllow.run();
            return;
        }
        enforceTier(caller, perms.get(index), false,
                () -> enforceTiers(caller, perms, index + 1,
                        onAllow, onDeny),
                onDeny);
    }

    @Override
    public void bridgeShare(BridgeGuard.Session caller, String title,
                            String text, String url) {
        runOnUiThread(() -> {
            long now = System.currentTimeMillis();
            if (now - lastShareAt < 1000 || destroyed
                    || !isLiveSession(caller)) return;
            lastShareAt = now;
            StringBuilder body = new StringBuilder();
            if (text != null && !text.isEmpty()) {
                body.append(text.length() > 65536
                        ? text.substring(0, 65536) : text);
            }
            if (url != null && url.length() <= 8192
                    && (url.startsWith("http://")
                    || url.startsWith("https://"))) {
                if (body.length() > 0) body.append('\n');
                body.append(url);
            }
            if (body.length() == 0 && title != null) {
                body.append(title.length() > 512
                        ? title.substring(0, 512) : title);
            }
            if (body.length() == 0) return;
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            if (title != null) {
                send.putExtra(Intent.EXTRA_SUBJECT,
                        title.length() > 512
                                ? title.substring(0, 512) : title);
            }
            send.putExtra(Intent.EXTRA_TEXT, body.toString());
            try {
                startActivity(Intent.createChooser(send,
                        getString(R.string.share_chooser)));
            } catch (Exception e) {
                log("share failed");
            }
        });
    }

    @Override
    public void bridgePrint(BridgeGuard.Session caller) {
        runOnUiThread(() -> {
            long now = System.currentTimeMillis();
            if (now - lastPrintAt < 1000 || destroyed || web == null
                    || !isLiveSession(caller)) return;
            lastPrintAt = now;
            try {
                PrintManager pm = (PrintManager)
                        getSystemService(PRINT_SERVICE);
                if (pm == null) return;
                String job = web.getTitle() != null
                        ? web.getTitle() : getString(R.string.app_name);
                PrintDocumentAdapter adapter =
                        web.createPrintDocumentAdapter(job);
                pm.print(job, adapter, null);
            } catch (Exception e) {
                log("print failed");
            }
        });
    }

    @Override
    public void bridgeClipboardWrite(BridgeGuard.Session caller,
                                     String text) {
        // The polyfill bypasses Chromium's gesture gate, so the
        // write needs the local main-frame session plus the
        // clipboard permission's native tier decision.
        if (text == null || text.length() > 1024 * 1024) return;
        if (!enforceTierSync(caller,
                PackageManifest.PERM_CLIPBOARD)) return;
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastClipboardWriteAt < 250) return;
            lastClipboardWriteAt = now;
        }
        runOnUiThread(() -> {
            if (!isLiveSession(caller)) return;
            try {
                ClipboardManager cm = (ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText(
                            getString(R.string.app_name), text));
                }
            } catch (Throwable ignored) {
            }
        });
    }

    @Override
    public void bridgeClipboardRead(
            final BridgeGuard.Session caller) {
        runOnUiThread(() -> {
            if (destroyed || !isLiveSession(caller)) {
                rejectClipboardRead(caller);
                return;
            }
            long now = System.currentTimeMillis();
            if (clipboardReadPending
                    || now - lastClipboardReadAt < 1000) {
                rejectClipboardRead(caller);
                return;
            }
            clipboardReadPending = true;
            lastClipboardReadAt = now;
            // Per-read confirmation, same gate as the StarDock
            // clipboard path: no silent-read route exists.
            enforceTier(caller, PackageManifest.PERM_CLIPBOARD,
                    true, () -> {
                        clipboardReadPending = false;
                        if (!isLiveSession(caller)) return;
                        String text = readClipboardText();
                        resolveClipboardRead(caller, text);
                    }, () -> {
                        clipboardReadPending = false;
                        rejectClipboardRead(caller);
                    });
        });
    }

    private String readClipboardText() {
        String text = "";
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip()
                        .getItemAt(0).coerceToText(this);
                text = cs == null ? "" : cs.toString();
            }
        } catch (Throwable ignored) {
        }
        return text.length() > 1024 * 1024
                ? text.substring(0, 1024 * 1024) : text;
    }

    private void resolveClipboardRead(BridgeGuard.Session caller,
                                      String text) {
        if (web == null || !isLiveSession(caller)) return;
        String quoted = org.json.JSONObject.quote(text == null ? "" : text);
        web.evaluateJavascript(
                "if(window.__shellClipResolve)window.__shellClipResolve("
                        + quoted + ");"
                        + "window.__shellClipResolve=null;"
                        + "window.__shellClipReject=null;", null);
    }

    private void rejectClipboardRead(BridgeGuard.Session caller) {
        if (web == null || !isLiveSession(caller)) return;
        web.evaluateJavascript(
                "if(window.__shellClipReject)window.__shellClipReject("
                        + "new Error('denied'));"
                        + "window.__shellClipResolve=null;"
                        + "window.__shellClipReject=null;", null);
    }

    @Override
    public void bridgeThemeColor(BridgeGuard.Session caller,
                                 String color) {
        if (!isLiveSession(caller)) return;
        if (color == null || color.length() > 64) return;
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastThemeColorAt < 250) return;
            lastThemeColorAt = now;
        }
        runOnUiThread(() -> {
            if (isLiveSession(caller)) applyThemeColor(color);
        });
    }


    // --------------------- content capability API (window.StarDock)
    // Same shape as iOS: {available, version, platform, haptics,
    // vibrate, keepAwake, device, share, openExternal}. Gated to
    // the imported local site (like silent clipboard writes);
    // remote pages keep their native web APIs and get no bridge
    // at all. Everything is rate-limited so a page cannot
    // buzz/pin/redirect-spam.

    /** Sliding window: at most 20 haptic/vibrate calls per 5s. */
    private synchronized boolean capVibrateAllowed() {
        long now = System.currentTimeMillis();
        if (now - capVibrateWindowStart >= 5000) {
            capVibrateWindowStart = now;
            capVibrateCount = 0;
        }
        if (capVibrateCount >= 20) return false;
        capVibrateCount++;
        return true;
    }

    private boolean vibratePattern(long[] pattern) {
        if (pattern == null || pattern.length == 0) return false;
        try {
            Vibrator vib = (Vibrator) getSystemService(
                    Context.VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return false;
            boolean allZero = true;
            for (long v : pattern) if (v > 0) { allZero = false; break; }
            if (allZero) {
                vib.cancel();
                return true;
            }
            vib.vibrate(VibrationEffect.createWaveform(pattern, -1));
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    @Override
    public boolean bridgeHaptics(BridgeGuard.Session caller,
                                 String style) {
        if (!isLiveSession(caller) || !capVibrateAllowed()) {
            return false;
        }
        return vibratePattern(ShellBridge.hapticPattern(style));
    }

    @Override
    public boolean bridgeVibrate(BridgeGuard.Session caller,
                                 String patternCsv) {
        if (!isLiveSession(caller) || !capVibrateAllowed()) {
            return false;
        }
        return vibratePattern(
                ShellBridge.parseVibratePattern(patternCsv));
    }

    @Override
    public boolean bridgeKeepAwake(BridgeGuard.Session caller,
                                   boolean on) {
        if (!isLiveSession(caller)) return false;
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastKeepAwakeToggleAt < 250
                    && on != keepAwakeOn) {
                return keepAwakeOn;
            }
            lastKeepAwakeToggleAt = now;
        }
        runOnUiThread(() -> setKeepAwakeFlag(on));
        return on;
    }

    /** FLAG_KEEP_SCREEN_ON with a 30-minute ceiling; cleared on
     *  pause/destroy. UI thread only (runOnUiThread-safe). */
    private void setKeepAwakeFlag(boolean on) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> setKeepAwakeFlag(on));
            return;
        }
        keepAwakeOn = on;
        handler.removeCallbacks(keepAwakeTimeout);
        try {
            if (getWindow() != null) {
                if (on) {
                    getWindow().addFlags(
                            WindowManager.LayoutParams
                                    .FLAG_KEEP_SCREEN_ON);
                } else {
                    getWindow().clearFlags(
                            WindowManager.LayoutParams
                                    .FLAG_KEEP_SCREEN_ON);
                }
            }
        } catch (Throwable ignored) {
        }
        if (on) {
            handler.postDelayed(keepAwakeTimeout, 30L * 60 * 1000);
        }
    }

    private final Runnable keepAwakeTimeout = () -> {
        log("keepAwake auto-reset after 30min");
        setKeepAwakeFlag(false);
    };

    @Override
    public String bridgeAppVersion(BridgeGuard.Session caller) {
        return isLiveSession(caller) ? appVersionValue() : "";
    }

    private String appVersionValue() {
        if (cachedAppVersion == null) {
            try {
                cachedAppVersion = getPackageManager()
                        .getPackageInfo(getPackageName(), 0)
                        .versionName;
            } catch (Throwable e) {
                cachedAppVersion = "";
            }
            if (cachedAppVersion == null) cachedAppVersion = "";
        }
        return cachedAppVersion;
    }

    @Override
    public String bridgeDeviceInfo(BridgeGuard.Session caller) {
        // Device fingerprint: local main-frame session only.
        if (!isLiveSession(caller)) return "{}";
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("platform", "android");
            o.put("appVersion", appVersionValue());
            o.put("model", Build.MODEL == null ? "" : Build.MODEL);
            o.put("manufacturer", Build.MANUFACTURER == null
                    ? "" : Build.MANUFACTURER);
            o.put("osVersion", Build.VERSION.RELEASE == null
                    ? "" : Build.VERSION.RELEASE);
            o.put("os", Build.VERSION.RELEASE == null
                    ? "" : Build.VERSION.RELEASE);
            o.put("sdkInt", Build.VERSION.SDK_INT);
            o.put("language", Locale.getDefault().toLanguageTag());
            o.put("locale", Locale.getDefault().toLanguageTag());
            o.put("darkMode", darkMode);
            o.put("dark", darkMode);
            DisplayMetrics dm = getResources().getDisplayMetrics();
            org.json.JSONObject screen = new org.json.JSONObject();
            screen.put("width", dm.widthPixels);
            screen.put("height", dm.heightPixels);
            screen.put("density", dm.density);
            screen.put("scale", dm.density);
            o.put("screen", screen);
            return o.toString();
        } catch (Throwable e) {
            return "{\"platform\":\"android\"}";
        }
    }

    @Override
    public boolean bridgeOpenExternal(BridgeGuard.Session caller,
                                      String url) {
        if (!isLiveSession(caller) || !ShellBridge.isHttpUrl(url)) {
            return false;
        }
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastOpenExternalAt < 1000) return false;
            lastOpenExternalAt = now;
        }
        runOnUiThread(() -> {
            if (destroyed || !isLiveSession(caller)) return;
            try {
                Intent view = new Intent(Intent.ACTION_VIEW,
                        Uri.parse(url));
                view.addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(view);
            } catch (Exception e) {
                log("openExternal failed");
            }
        });
        return true;
    }


    // ------------------------------------- StarDock API v2 host bridge

    /** Session-tier approvals, keyed "profileId|perm" so an
     *  approval in one profile can never authorize another, even
     *  on same-process paths that skip the profile-switch
     *  restart. Permission UI revoke/tier changes remove the
     *  edited profile's entries. Synchronized: sync bridge gates
     *  read it off the UI thread. */
    private final java.util.Set<String> sdSessionApproved =
            java.util.Collections.synchronizedSet(
                    new java.util.HashSet<>());
    private static String sessionApprovalKey(String profileId,
                                             String perm) {
        return (profileId == null ? "" : profileId) + "|" + perm;
    }

    /** Snapshot of the perms session-approved for one profile,
     *  in the bare-perm shape PermissionCore.decide expects. */
    private java.util.Set<String> sessionApprovedFor(String profileId) {
        String prefix = (profileId == null ? "" : profileId) + "|";
        java.util.Set<String> out = new java.util.HashSet<>();
        synchronized (sdSessionApproved) {
            for (String key : sdSessionApproved) {
                if (key.startsWith(prefix)) {
                    out.add(key.substring(prefix.length()));
                }
            }
        }
        return out;
    }

    private void clearSessionApprovedFor(String profileId) {
        String prefix = (profileId == null ? "" : profileId) + "|";
        synchronized (sdSessionApproved) {
            sdSessionApproved.removeIf(
                    key -> key.startsWith(prefix));
        }
    }

    private int sdPendingCallback = -1;
    private BridgeGuard.Session sdPendingSession;
    private String sdPendingSaveDataUrl;
    // Unique request codes: these used to collide with
    // REQ_IMPORT_TREE/REQ_QR_SCAN, so a picker result could be
    // delivered to the wrong flow.
    private static final int REQ_SD_PICK = 1021;
    private static final int REQ_SD_SAVE = 1022;

    /** Reply only into the navigation that asked: if the page
     *  navigated, the profile changed or the origin left the
     *  local site meanwhile, the reply is dropped rather than
     *  evaluated in whatever page is current now. */
    private void sdReply(BridgeGuard.Session caller, int callbackId,
                         String json) {
        runOnUiThread(() -> {
            if (web == null || destroyed
                    || !isLiveSession(caller)) return;
            web.evaluateJavascript("if(window.__sdReply)window.__sdReply("
                    + callbackId + "," + org.json.JSONObject.quote(json)
                    + ");", null);
        });
    }

    private void pushStarDockPermissions(WebView view) {
        if (view == null || current == null
                || !isLocalTopPage()) return;
        java.util.Set<String> effective = current.pkgCorrupt
                ? new java.util.LinkedHashSet<>()
                : current.pkg == null
                ? new java.util.LinkedHashSet<>(java.util.Arrays.asList(
                        PackageManifest.UNDECLARED_DEFAULTS))
                : PermissionCore.effective(
                        current.pkg.declaredPermissions(),
                        current.pkg.granted);
        StringBuilder js = new StringBuilder(
                "if(window.StarDock&&window.StarDock._setPermissions)"
                        + "window.StarDock._setPermissions([");
        boolean first = true;
        for (String perm : effective) {
            if (!first) js.append(',');
            js.append(org.json.JSONObject.quote(perm));
            first = false;
        }
        js.append("]);");
        try {
            view.evaluateJavascript(js.toString(), null);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void bridgeSdCall(BridgeGuard.Session caller,
                             String action, String payloadJson,
                             int callbackId) {
        org.json.JSONObject payload;
        try {
            payload = new org.json.JSONObject(payloadJson);
        } catch (Exception e) {
            sdReply(caller, callbackId, "false");
            return;
        }
        runOnUiThread(() -> {
            try {
                sdHandle(caller, action, payload, callbackId);
            } catch (Throwable e) {
                log("sdCall " + action + " failed "
                        + e.getClass().getSimpleName());
                sdReply(caller, callbackId, "false");
            }
        });
    }

    private void sdHandle(final BridgeGuard.Session caller,
                          final String action,
                          final org.json.JSONObject payload,
                          final int callbackId) throws Exception {
        if (!isLiveSession(caller)) return;
        PackageManifest pkg = current == null ? null : current.pkg;
        if ("hostInfo".equals(action)) {
            org.json.JSONObject out = new org.json.JSONObject();
            out.put("appVersion", appVersionValue());
            org.json.JSONArray perms = new org.json.JSONArray();
            java.util.Set<String> effective = current.pkgCorrupt
                    ? new java.util.LinkedHashSet<>()
                    : pkg == null
                    ? new java.util.LinkedHashSet<>(java.util.Arrays
                            .asList(PackageManifest.UNDECLARED_DEFAULTS))
                    : PermissionCore.effective(
                            pkg.declaredPermissions(), pkg.granted);
            for (String perm : effective) perms.put(perm);
            out.put("permissions", perms);
            sdReply(caller, callbackId, out.toString());
            return;
        }
        if ("permissionState".equals(action)) {
            org.json.JSONObject out = new org.json.JSONObject();
            for (String perm : PermissionCore.PERMISSIONS) {
                out.put(perm, pkg == null
                        || !pkg.declaredPermissions().contains(perm)
                        ? "undeclared"
                        : pkg.hasPermission(perm)
                                ? "granted" : "denied");
            }
            sdReply(caller, callbackId, out.toString());
            return;
        }
        if ("authorize".equals(action)) {
            sdAuthorize(caller, payload.optString("perm"),
                    callbackId);
            return;
        }
        String perm = BridgeGuard.sdActionPerm(action);
        if (perm == null) {
            sdDispatch(caller, action, payload, callbackId);
            return;
        }
        // Native tier gate: declared/granted plus once/session
        // confirmation, enforced here whether or not the JS
        // layer called authorize() first. Clipboard reads prompt
        // per read inside the gate.
        enforceTier(caller, perm,
                "clipboardRead".equals(action),
                () -> {
                    try {
                        sdDispatch(caller, action, payload,
                                callbackId);
                    } catch (Throwable e) {
                        log("sdCall " + action + " failed "
                                + e.getClass().getSimpleName());
                        sdReply(caller, callbackId, "false");
                    }
                },
                () -> sdReply(caller, callbackId, "false"));
    }

    private void sdDispatch(final BridgeGuard.Session caller,
                            String action,
                            org.json.JSONObject payload,
                            final int callbackId) throws Exception {
        if (!isLiveSession(caller)) return;
        switch (action) {
            case "notify": {
                String title = payload.optString("title");
                if (title.isEmpty() || !sdNotify(title,
                        payload.optString("body"))) {
                    sdReply(caller, callbackId, "false");
                } else {
                    sdReply(caller, callbackId, "true");
                }
                break;
            }
            case "secureGet": {
                String v = sdSecureGet(payload.optString("key"));
                sdReply(caller, callbackId, v == null ? "null"
                        : org.json.JSONObject.quote(v));
                break;
            }
            case "secureSet":
                sdReply(caller, callbackId, sdSecureSet(
                        payload.optString("key"),
                        payload.optString("value")) ? "true" : "false");
                break;
            case "secureRemove":
                sdReply(caller, callbackId, sdSecureRemove(
                        payload.optString("key")) ? "true" : "false");
                break;
            case "addShortcut": {
                String title = payload.optString("title");
                if (title.isEmpty() || current == null) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                Profiles.Profile p = current;
                String oldName = p.name;
                // Reuse the profile pin-shortcut path with the
                // page-provided label, then restore the name.
                p.name = title.length() > 60
                        ? title.substring(0, 60) : title;
                requestProfileShortcut(p, null);
                p.name = oldName;
                sdReply(caller, callbackId, "true");
                break;
            }
            case "discoverLAN": {
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("state", new org.json.JSONObject(
                        bridgeLanState(caller)));
                out.put("peers", new org.json.JSONArray(
                        bridgeLanPeers(caller)));
                sdReply(caller, callbackId, out.toString());
                break;
            }
            case "updateWidget": {
                // Real AppWidget: store the push and refresh every
                // placed widget; pin=true additionally asks the
                // launcher to pin it (system dialog, user decides).
                String title = payload.optString("title");
                String text = payload.optString("text");
                if (title.isEmpty() && text.isEmpty()) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                String url = payload.optString("url");
                if (!url.isEmpty() && !ShellBridge.isHttpUrl(url)) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                StarDockWidgetProvider.push(this,
                        current == null ? "" : current.id,
                        title, text, url);
                if (payload.optBoolean("pin")) {
                    boolean pinned = false;
                    try {
                        android.appwidget.AppWidgetManager awm =
                                android.appwidget.AppWidgetManager
                                        .getInstance(this);
                        if (awm.isRequestPinAppWidgetSupported()) {
                            pinned = awm.requestPinAppWidget(
                                    new android.content.ComponentName(
                                            this,
                                            StarDockWidgetProvider.class),
                                    null, null);
                        }
                    } catch (Throwable ignored) {
                    }
                    sdReply(caller, callbackId, pinned ? "true" : "false");
                } else {
                    sdReply(caller, callbackId, "true");
                }
                break;
            }
            case "backgroundSyncRegister": {
                // System-scheduled periodic job (JobScheduler —
                // the platform service WorkManager delegates to;
                // no AndroidX in this build chain). The OS wakes
                // the process on its own schedule; see
                // SyncScheduler / docs/capability-api.md.
                String tag = payload.optString("tag");
                if (tag.isEmpty()) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                String url = payload.optString("url");
                if (!url.isEmpty()) {
                    // Host-side background GET must pass the same
                    // network permission + allowlist as the page.
                    String host = null;
                    try {
                        java.net.URL u = new java.net.URL(url);
                        if ("https".equalsIgnoreCase(u.getProtocol())) {
                            host = u.getHost();
                        }
                    } catch (Throwable ignored) {
                    }
                    if (host == null || !networkHostAllowed(host)) {
                        sdReply(caller, callbackId, "false");
                        break;
                    }
                }
                SyncScheduler.Registration reg =
                        new SyncScheduler.Registration();
                reg.profileId = current == null ? "?" : current.id;
                reg.tag = tag.substring(0, Math.min(64, tag.length()));
                reg.url = url;
                reg.intervalMinutes = payload.optInt(
                        "minIntervalMinutes", 60);
                reg.requiresNetwork =
                        payload.optBoolean("requiresNetwork", true);
                reg.requiresCharging =
                        payload.optBoolean("requiresCharging", false);
                sdReply(caller, callbackId, SyncScheduler.register(this, reg)
                        ? "true" : "false");
                break;
            }
            case "backgroundSyncUnregister": {
                String tag = payload.optString("tag");
                sdReply(caller, callbackId, !tag.isEmpty()
                        && SyncScheduler.unregister(this,
                                current == null ? "?" : current.id, tag)
                        ? "true" : "false");
                break;
            }
            case "backgroundSyncList": {
                org.json.JSONArray out = new org.json.JSONArray();
                String pid = current == null ? "?" : current.id;
                for (SyncScheduler.Registration r
                        : SyncScheduler.registrations(this)) {
                    if (pid.equals(r.profileId)) out.put(r.toJson());
                }
                sdReply(caller, callbackId, out.toString());
                break;
            }
            case "backgroundSyncPending": {
                sdReply(caller, callbackId, SyncScheduler.drainPending(this,
                        current == null ? "?" : current.id).toString());
                break;
            }
            case "clipboardRead": {
                // The tier gate already confirmed this exact read
                // with the user (or consumed a just-approved
                // authorize()); there is no silent path here.
                sdReply(caller, callbackId, org.json.JSONObject.quote(
                        readClipboardText()));
                break;
            }
            case "clipboardWrite": {
                String text = payload.optString("text");
                if (text.length() > 1024 * 1024) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                ClipboardManager cm = (ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                if (cm == null) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                cm.setPrimaryClip(ClipData.newPlainText("StarDock",
                        text));
                sdReply(caller, callbackId, "true");
                break;
            }
            case "getLocation":
                sdGetLocation(caller, callbackId);
                break;
            case "pickFile":
            case "pickMedia":
            case "takePhoto": {
                if (sdPendingCallback >= 0) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                sdPendingCallback = callbackId;
                sdPendingSession = caller;
                Intent intent;
                if ("takePhoto".equals(action)) {
                    intent = new Intent(
                            android.provider.MediaStore
                                    .ACTION_IMAGE_CAPTURE);
                } else {
                    intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    if ("pickMedia".equals(action)) {
                        String kind = payload.optString("kind");
                        intent.setType("video".equals(kind)
                                ? "video/*" : "image/*");
                        if (!"video".equals(kind)
                                && !"image".equals(kind)) {
                            intent.setType("*/*");
                            intent.putExtra(Intent.EXTRA_MIME_TYPES,
                                    new String[]{"image/*", "video/*"});
                        }
                    } else {
                        intent.setType("*/*");
                    }
                    if (payload.optBoolean("multiple")) {
                        intent.putExtra(
                                Intent.EXTRA_ALLOW_MULTIPLE, true);
                    }
                }
                try {
                    startActivityForResult(intent, REQ_SD_PICK);
                } catch (Exception e) {
                    sdPendingCallback = -1;
                    sdPendingSession = null;
                    sdReply(caller, callbackId, "false");
                }
                break;
            }
            case "saveFile": {
                if (sdPendingCallback >= 0) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                String dataUrl = payload.optString("dataUrl");
                if (!dataUrl.startsWith("data:")
                        || dataUrl.length() > 70 * 1024 * 1024) {
                    sdReply(caller, callbackId, "false");
                    break;
                }
                sdPendingCallback = callbackId;
                sdPendingSession = caller;
                sdPendingSaveDataUrl = dataUrl;
                Intent intent = new Intent(
                        Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(payload.optString("type",
                        "application/octet-stream"));
                intent.putExtra(Intent.EXTRA_TITLE,
                        payload.optString("name", "download"));
                try {
                    startActivityForResult(intent, REQ_SD_SAVE);
                } catch (Exception e) {
                    sdPendingCallback = -1;
                    sdPendingSession = null;
                    sdPendingSaveDataUrl = null;
                    sdReply(caller, callbackId, "false");
                }
                break;
            }
            case "requestBluetooth":
                sdBluetoothScan(caller, callbackId);
                break;
            case "nfcRead":
                sdNfcRead(caller, callbackId);
                break;
            case "nfcWrite":
                // Writing needs a tag in range; reuse reader mode
                // and write on discovery (one-shot).
                sdNfcWrite(caller, payload, callbackId);
                break;
            default:
                sdReply(caller, callbackId, "false");
        }
    }

    /**
     * JS-layer pre-ask (window.StarDock authorize()). This is a
     * convenience, not the enforcement point: approval records a
     * one-shot grant bound to this session that the native tier
     * gate consumes for the action that follows, and a direct
     * bridge call that skips authorize() prompts in the gate
     * itself. An already-allowed tier records NO grant, so e.g.
     * session-tier clipboard reads still confirm per read.
     */
    private void sdAuthorize(final BridgeGuard.Session caller,
                             final String perm,
                             final int callbackId) {
        PackageManifest pkg = current == null ? null : current.pkg;
        if (pkg == null || !PermissionCore.isKnown(perm)
                || !isLiveSession(caller)) {
            if (pkg == null && PermissionCore.isKnown(perm)
                    && !PackageManifest.undeclaredAllows(perm)) {
                denyPkgPermission(perm);
            }
            sdReply(caller, callbackId, "false");
            return;
        }
        String decision = PermissionCore.decide(
                pkg.declaredPermissions(), pkg.granted, pkg.tiers,
                perm, sessionApprovedFor(caller.profileId));
        if ("allow".equals(decision)) {
            sdReply(caller, callbackId, "true");
            return;
        }
        if ("deny".equals(decision)) {
            pkg.logAccess("deny", perm, null, "deny", null);
            scheduleLogSave();
            sdReply(caller, callbackId, "false");
            return;
        }
        promptTier(caller, perm, false, () -> {
            recordAuthorizeGrant(caller, perm);
            sdReply(caller, callbackId, "true");
        }, () -> sdReply(caller, callbackId, "false"));
    }

    private boolean sdNotify(String title, String body) {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager)
                            getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return false;
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(
                            Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        Manifest.permission.POST_NOTIFICATIONS}, 1009);
                return false; // honest: not posted without grant
            }
            String channel = "stardock-content";
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                        new android.app.NotificationChannel(channel,
                                "星坞内容通知",
                                android.app.NotificationManager
                                        .IMPORTANCE_DEFAULT));
            }
            android.app.Notification.Builder b =
                    Build.VERSION.SDK_INT >= 26
                            ? new android.app.Notification.Builder(
                                    this, channel)
                            : new android.app.Notification.Builder(this);
            b.setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title.length() > 120
                            ? title.substring(0, 120) : title)
                    .setContentText(body == null ? ""
                            : body.length() > 500
                                    ? body.substring(0, 500) : body)
                    .setAutoCancel(true);
            nm.notify((int) (System.currentTimeMillis() & 0x7fffffff),
                    b.build());
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    // Encrypted store: AES-GCM key in AndroidKeyStore, ciphertext
    // in SharedPreferences, namespaced per profile.
    private javax.crypto.SecretKey sdSecureKey() throws Exception {
        java.security.KeyStore ks = java.security.KeyStore
                .getInstance("AndroidKeyStore");
        ks.load(null);
        String alias = "stardock-secure-store";
        if (!ks.containsAlias(alias)) {
            javax.crypto.KeyGenerator gen = javax.crypto.KeyGenerator
                    .getInstance(
                            android.security.keystore.KeyProperties
                                    .KEY_ALGORITHM_AES,
                            "AndroidKeyStore");
            gen.init(new android.security.keystore
                    .KeyGenParameterSpec.Builder(alias,
                            android.security.keystore.KeyProperties
                                    .PURPOSE_ENCRYPT
                            | android.security.keystore.KeyProperties
                                    .PURPOSE_DECRYPT)
                    .setBlockModes(android.security.keystore
                            .KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore
                            .KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            gen.generateKey();
        }
        return ((java.security.KeyStore.SecretKeyEntry)
                ks.getEntry(alias, null)).getSecretKey();
    }

    private String sdSecureName(String key) {
        return (current == null ? "?" : current.id) + "\u0000"
                + (key == null ? ""
                        : key.substring(0, Math.min(128, key.length())));
    }

    private boolean sdSecureSet(String key, String value) {
        try {
            javax.crypto.Cipher cipher = javax.crypto.Cipher
                    .getInstance("AES/GCM/NoPadding");
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, sdSecureKey());
            byte[] iv = cipher.getIV();
            byte[] data = cipher.doFinal((value == null ? ""
                    : value.substring(0, Math.min(8192, value.length())))
                    .getBytes("UTF-8"));
            String stored = android.util.Base64.encodeToString(iv,
                    android.util.Base64.NO_WRAP) + ":"
                    + android.util.Base64.encodeToString(data,
                            android.util.Base64.NO_WRAP);
            getSharedPreferences("stardock-secure", MODE_PRIVATE)
                    .edit().putString(sdSecureName(key), stored).apply();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private String sdSecureGet(String key) {
        try {
            String stored = getSharedPreferences("stardock-secure",
                    MODE_PRIVATE).getString(sdSecureName(key), null);
            if (stored == null) return null;
            String[] parts = stored.split(":", 2);
            javax.crypto.Cipher cipher = javax.crypto.Cipher
                    .getInstance("AES/GCM/NoPadding");
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, sdSecureKey(),
                    new javax.crypto.spec.GCMParameterSpec(128,
                            android.util.Base64.decode(parts[0],
                                    android.util.Base64.NO_WRAP)));
            return new String(cipher.doFinal(android.util.Base64
                    .decode(parts[1], android.util.Base64.NO_WRAP)),
                    "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }

    private boolean sdSecureRemove(String key) {
        getSharedPreferences("stardock-secure", MODE_PRIVATE)
                .edit().remove(sdSecureName(key)).apply();
        return true;
    }

    private void sdGetLocation(final BridgeGuard.Session caller,
                               final int callbackId) {
        try {
            if (checkSelfPermission(
                    Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(
                            Manifest.permission.ACCESS_COARSE_LOCATION)
                            != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, 1010);
                sdReply(caller, callbackId, "false");
                return;
            }
            android.location.LocationManager lm =
                    (android.location.LocationManager)
                            getSystemService(LOCATION_SERVICE);
            android.location.Location best = null;
            if (lm != null) {
                for (String provider : lm.getProviders(true)) {
                    android.location.Location loc =
                            lm.getLastKnownLocation(provider);
                    if (loc != null && (best == null
                            || loc.getTime() > best.getTime())) {
                        best = loc;
                    }
                }
            }
            if (best == null) {
                sdReply(caller, callbackId, "false");
                return;
            }
            org.json.JSONObject out = new org.json.JSONObject();
            out.put("latitude", best.getLatitude());
            out.put("longitude", best.getLongitude());
            out.put("accuracy", best.hasAccuracy()
                    ? best.getAccuracy() : org.json.JSONObject.NULL);
            out.put("timestamp", best.getTime());
            sdReply(caller, callbackId, out.toString());
        } catch (Throwable e) {
            sdReply(caller, callbackId, "false");
        }
    }

    private void sdBluetoothScan(final BridgeGuard.Session caller,
                                 final int callbackId) {
        try {
            android.bluetooth.BluetoothManager bm =
                    (android.bluetooth.BluetoothManager)
                            getSystemService(BLUETOOTH_SERVICE);
            android.bluetooth.BluetoothAdapter adapter =
                    bm == null ? null : bm.getAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                sdReply(caller, callbackId, "false");
                return;
            }
            if (Build.VERSION.SDK_INT >= 31
                    && checkSelfPermission(
                            Manifest.permission.BLUETOOTH_SCAN)
                            != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT}, 1011);
                sdReply(caller, callbackId, "false");
                return;
            }
            android.bluetooth.le.BluetoothLeScanner scanner =
                    adapter.getBluetoothLeScanner();
            if (scanner == null) {
                sdReply(caller, callbackId, "false");
                return;
            }
            final boolean[] done = {false};
            android.bluetooth.le.ScanCallback cb =
                    new android.bluetooth.le.ScanCallback() {
                        @Override
                        public void onScanResult(int type,
                                android.bluetooth.le.ScanResult result) {
                            if (done[0]) return;
                            String name = result.getDevice().getName();
                            if (name == null) return;
                            done[0] = true;
                            try {
                                scanner.stopScan(this);
                            } catch (Throwable ignored) {
                            }
                            try {
                                org.json.JSONObject out =
                                        new org.json.JSONObject();
                                out.put("id", result.getDevice()
                                        .getAddress());
                                out.put("name", name);
                                out.put("rssi", result.getRssi());
                                sdReply(caller, callbackId, out.toString());
                            } catch (Exception e) {
                                sdReply(caller, callbackId, "false");
                            }
                        }
                    };
            scanner.startScan(cb);
            handler.postDelayed(() -> {
                if (!done[0]) {
                    done[0] = true;
                    try {
                        scanner.stopScan(cb);
                    } catch (Throwable ignored) {
                    }
                    sdReply(caller, callbackId, "false");
                }
            }, 8000);
        } catch (Throwable e) {
            sdReply(caller, callbackId, "false");
        }
    }

    private void sdNfcRead(BridgeGuard.Session caller,
                           int callbackId) {
        sdNfcSession(caller, callbackId, null);
    }

    private void sdNfcWrite(BridgeGuard.Session caller,
                            org.json.JSONObject payload,
                            int callbackId) {
        sdNfcSession(caller, callbackId, payload);
    }

    private void sdNfcSession(final BridgeGuard.Session caller,
                              final int callbackId,
                              org.json.JSONObject writePayload) {
        try {
            android.nfc.NfcAdapter adapter =
                    android.nfc.NfcAdapter.getDefaultAdapter(this);
            if (adapter == null || !adapter.isEnabled()) {
                sdReply(caller, callbackId, "false");
                return;
            }
            final boolean[] done = {false};
            adapter.enableReaderMode(this, tag -> {
                if (done[0]) return;
                done[0] = true;
                try {
                    adapter.disableReaderMode(this);
                } catch (Throwable ignored) {
                }
                if (writePayload != null) {
                    sdReply(caller, callbackId, sdNfcWriteTag(tag,
                            writePayload) ? "true" : "false");
                    return;
                }
                try {
                    org.json.JSONObject out = new org.json.JSONObject();
                    StringBuilder id = new StringBuilder();
                    for (byte b : tag.getId()) {
                        id.append(String.format("%02x", b));
                    }
                    out.put("serialNumber", id.toString());
                    org.json.JSONArray records =
                            new org.json.JSONArray();
                    android.nfc.tech.Ndef ndef =
                            android.nfc.tech.Ndef.get(tag);
                    if (ndef != null) {
                        ndef.connect();
                        android.nfc.NdefMessage msg =
                                ndef.getNdefMessage();
                        if (msg != null) {
                            for (android.nfc.NdefRecord r
                                    : msg.getRecords()) {
                                org.json.JSONObject rec =
                                        new org.json.JSONObject();
                                rec.put("recordType", new String(
                                        r.getType(), "UTF-8"));
                                org.json.JSONArray data =
                                        new org.json.JSONArray();
                                for (byte b : r.getPayload()) {
                                    data.put(b & 0xff);
                                }
                                rec.put("data", data);
                                records.put(rec);
                            }
                        }
                        ndef.close();
                    }
                    out.put("records", records);
                    sdReply(caller, callbackId, out.toString());
                } catch (Throwable e) {
                    sdReply(caller, callbackId, "false");
                }
            }, android.nfc.NfcAdapter.FLAG_READER_NFC_A
                    | android.nfc.NfcAdapter.FLAG_READER_NFC_B
                    | android.nfc.NfcAdapter.FLAG_READER_NFC_F
                    | android.nfc.NfcAdapter.FLAG_READER_NFC_V,
                    null);
            handler.postDelayed(() -> {
                if (!done[0]) {
                    done[0] = true;
                    try {
                        adapter.disableReaderMode(this);
                    } catch (Throwable ignored) {
                    }
                    sdReply(caller, callbackId, "false");
                }
            }, 60000);
        } catch (Throwable e) {
            sdReply(caller, callbackId, "false");
        }
    }

    private boolean sdNfcWriteTag(android.nfc.Tag tag,
                                  org.json.JSONObject payload) {
        try {
            org.json.JSONArray records = payload.optJSONArray("records");
            if (records == null || records.length() == 0) return false;
            java.util.List<android.nfc.NdefRecord> out =
                    new java.util.ArrayList<>();
            for (int i = 0; i < Math.min(16, records.length()); i++) {
                org.json.JSONObject r = records.optJSONObject(i);
                if (r == null) continue;
                String data = r.optString("data");
                out.add(android.nfc.NdefRecord.createTextRecord(
                        "en", data.length() > 1024
                                ? data.substring(0, 1024) : data));
            }
            if (out.isEmpty()) return false;
            android.nfc.NdefMessage msg = new android.nfc.NdefMessage(
                    out.toArray(new android.nfc.NdefRecord[0]));
            android.nfc.tech.Ndef ndef = android.nfc.tech.Ndef.get(tag);
            if (ndef == null) return false;
            ndef.connect();
            boolean ok = ndef.isWritable()
                    && msg.getByteArrayLength() <= ndef.getMaxSize();
            if (ok) ndef.writeNdefMessage(msg);
            ndef.close();
            return ok;
        } catch (Throwable e) {
            return false;
        }
    }

    // ----------------------------------------------------- share card

    private ShareCard.Labels shareCardLabels() {
        ShareCard.Labels labels = new ShareCard.Labels();
        labels.byAuthor = getString(R.string.share_card_by_author,
                "%1$s");
        labels.openNote = getString(R.string.share_card_open_note);
        labels.localNote = getString(R.string.share_card_local_note);
        labels.footer = getString(R.string.share_card_footer);
        return labels;
    }

    /** Profile （配置） share card: local content, install-page link. */
    private void shareProfileCard(final Profiles.Profile profile) {
        if (profile == null) return;
        final String name = profile.pkg != null
                && profile.pkg.name != null
                ? profile.pkg.name : displayName(profile);
        final String author = profile.pkg != null
                ? profile.pkg.author : null;
        bgExecute(() -> {
            Bitmap icon = profileIconCache.get(profile.id);
            if (icon == null) icon = profilePackageIcon(profile);
            final Bitmap poster = ShareCard.render(icon, name, author,
                    ShareCard.linkFor(null), true, shareCardLabels());
            runOnUiThread(() -> sharePoster(poster, name,
                    ShareCard.linkFor(null)));
        });
    }

    /** Curated （精选） share card from catalog.html:
     *  stardock://sharecard?id=&name=&author=&icon= (icon https). */
    private void shareCatalogCard(Uri uri) {
        final String id = uri.getQueryParameter("id");
        final String name = uri.getQueryParameter("name");
        final String author = uri.getQueryParameter("author");
        final String iconUrl = uri.getQueryParameter("icon");
        final String link = ShareCard.linkFor(id);
        bgExecute(() -> {
            Bitmap icon = fetchShareIcon(iconUrl);
            final Bitmap poster = ShareCard.render(icon,
                    name == null ? "" : name, author, link, false,
                    shareCardLabels());
            runOnUiThread(() -> sharePoster(poster,
                    name == null ? "" : name, link));
        });
    }

    /** Best-effort catalog icon download (https, 2MB cap). */
    private Bitmap fetchShareIcon(String url) {
        if (url == null || !url.startsWith("https://")
                || url.length() > 2048) {
            return null;
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 2 * 1024 * 1024) return null;
                }
                byte[] bytes = out.toByteArray();
                return BitmapFactory.decodeByteArray(bytes, 0,
                        bytes.length);
            }
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Write the poster to cache/sharecard/ and open the system
     *  share sheet with image + text. UI thread. */
    private void sharePoster(Bitmap poster, String name, String link) {
        if (destroyed || poster == null) return;
        bgExecute(() -> {
            File file = null;
            try {
                File dir = new File(getCacheDir(), "sharecard");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                // Keep only the newest poster.
                File[] old = dir.listFiles();
                if (old != null) {
                    for (File f : old) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
                file = new File(dir, "sharecard-"
                        + System.currentTimeMillis() + ".png");
                try (FileOutputStream out =
                             new FileOutputStream(file)) {
                    poster.compress(Bitmap.CompressFormat.PNG, 100,
                            out);
                }
            } catch (Throwable e) {
                file = null;
            }
            final File ready = file;
            runOnUiThread(() -> {
                if (destroyed) return;
                if (ready == null) {
                    Toast.makeText(this, R.string.share_card_failed,
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Uri uri = new Uri.Builder()
                        .scheme("content")
                        .authority(CaptureProvider.AUTHORITY)
                        .appendPath("sharecard")
                        .appendPath(ready.getName())
                        .build();
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("image/png");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.putExtra(Intent.EXTRA_TEXT, getString(
                        R.string.share_card_text,
                        name == null ? "" : name, link));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send,
                            getString(R.string.share_chooser)));
                } catch (Exception e) {
                    log("share card failed");
                    Toast.makeText(this, R.string.share_card_failed,
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    /** Page theme-color -> status bar (align iOS reporting). */
    private void applyThemeColor(String color) {
        if (destroyed || getWindow() == null) return;
        Integer parsed = parseCssColor(color);
        if (parsed == null) return;
        lastThemeColor = parsed;
        try {
            if (screenFit.mode != ScreenFit.MODE_IMMERSIVE) {
                getWindow().setStatusBarColor(parsed);
            }
            applyBarAppearance();
        } catch (Throwable ignored) {
        }
    }

    private static float luminance(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color)
                + 0.114f * Color.blue(color)) / 255f;
    }

    static Integer parseCssColor(String css) {
        if (css == null || css.length() > 64) return null;
        String s = css.trim().toLowerCase(Locale.ROOT);
        try {
            if (s.startsWith("#") && s.length() == 4) {
                int r = Integer.parseInt(s.substring(1, 2), 16);
                int g = Integer.parseInt(s.substring(2, 3), 16);
                int b = Integer.parseInt(s.substring(3, 4), 16);
                return Color.rgb(r * 17, g * 17, b * 17);
            }
            if (s.startsWith("#") && s.length() == 7) {
                return Color.parseColor(s);
            }
            if (s.startsWith("rgb")) {
                String inside = s.substring(s.indexOf('(') + 1,
                        s.indexOf(')'));
                String[] parts = inside.split(",");
                if (parts.length >= 3) {
                    return Color.rgb(
                            clamp255(Float.parseFloat(parts[0].trim())),
                            clamp255(Float.parseFloat(parts[1].trim())),
                            clamp255(Float.parseFloat(parts[2].trim())));
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int clamp255(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    @Override
    public boolean bridgeDownloadsAllowed(
            BridgeGuard.Session caller) {
        // Declared/granted plus the downloads tier, natively.
        return enforceTierSync(caller,
                PackageManifest.PERM_DOWNLOADS);
    }

    @Override
    public void bridgeDownloadReady(final BridgeGuard.Session caller,
                                    final File tempFile,
                                    final String name,
                                    final String mime) {
        // Caller is the local main-frame session by construction
        // (token-checked in ShellBridge); if that navigation is
        // gone, the file goes nowhere.
        if (!isLiveSession(caller)
                || !pkgAllows(PackageManifest.PERM_DOWNLOADS)) {
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
            return;
        }
        runOnUiThread(() -> {
            if (destroyed || !isLiveSession(caller)) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
                return;
            }
            saveToDownloads(tempFile, name, mime, true);
        });
    }

    @Override
    public void bridgeDownloadLocal(BridgeGuard.Session caller,
                                    String path, String name) {
        if (!enforceTierSync(caller,
                PackageManifest.PERM_DOWNLOADS)) {
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastDownloadLocalAt < 1000) return;
            lastDownloadLocalAt = now;
        }
        if (path == null || path.length() > 4096 || site == null) {
            runOnUiThread(() -> Toast.makeText(this,
                    R.string.download_unsupported,
                    Toast.LENGTH_LONG).show());
            return;
        }
        bgExecute(() -> {
            File temp = null;
            try {
                final File file = site.resolveSitePath(path);
                if (file == null || !file.isFile()
                        || file.length()
                        > 50L * 1024 * 1024) {
                    runOnUiThread(() -> {
                        if (!destroyed) {
                            Toast.makeText(this,
                                    R.string.download_unsupported,
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                final String safeName =
                        ShellBridge.sanitizeFileName(
                                name == null ? file.getName() : name,
                                LocalSite.mimeOf(file.getName()));
                temp = File.createTempFile("local-download-", "",
                        getCacheDir());
                final File tempFile = temp;
                try (InputStream in = new FileInputStream(file);
                     OutputStream out = new FileOutputStream(temp)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 50L * 1024 * 1024) {
                            throw new java.io.IOException(
                                    "too big");
                        }
                        out.write(buf, 0, n);
                    }
                }
                runOnUiThread(() -> {
                    if (destroyed || !isLiveSession(caller)) {
                        //noinspection ResultOfMethodCallIgnored
                        tempFile.delete();
                        return;
                    }
                    saveToDownloads(tempFile, safeName,
                            LocalSite.mimeOf(file.getName()), true);
                });
            } catch (Throwable e) {
                if (temp != null) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
                runOnUiThread(() -> {
                    if (!destroyed) {
                        Toast.makeText(this,
                                R.string.download_unsupported,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    @Override
    public void bridgeDownloadTooBig(BridgeGuard.Session caller) {
        if (!isLiveSession(caller)) return;
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastDownloadLocalAt < 2000) return;
            lastDownloadLocalAt = now;
        }
        runOnUiThread(() -> {
            if (!destroyed) {
                Toast.makeText(this, R.string.download_too_big,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void bridgeLog(String message) {
        if (message == null) return;
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (now - lastBridgeLogAt < 100) return;
            lastBridgeLogAt = now;
        }
        log(message.length() > 512
                ? message.substring(0, 512) : message);
    }

    /**
     * Move a temp file into the public Downloads folder. API 29+ via
     * MediaStore (no permission); API 28 via the public dir after a
     * runtime WRITE_EXTERNAL_STORAGE grant (maxSdkVersion 28).
     */
    private void saveToDownloads(final File tempFile, final String name,
                                 final String mime,
                                 final boolean deleteTemp) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(
                        Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadAfterPermission = () ->
                    saveToDownloads(tempFile, name, mime, deleteTemp);
            try {
                requestPermissions(new String[]{
                        Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        REQ_WRITE_DOWNLOADS);
            } catch (Exception e) {
                pendingDownloadAfterPermission = null;
                Toast.makeText(this, R.string.download_unsupported,
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        bgExecute(() -> {
            boolean ok = false;
            String savedName = name;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    if (mime != null) {
                        values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    }
                    values.put(MediaStore.Downloads.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS);
                    values.put(MediaStore.Downloads.IS_PENDING, 1);
                    Uri uri = getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri != null) {
                        try (InputStream in = new FileInputStream(tempFile);
                             OutputStream out = getContentResolver()
                                     .openOutputStream(uri)) {
                            if (out == null) throw new java.io.IOException(
                                    "no output stream");
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                out.write(buf, 0, n);
                            }
                        }
                        values.clear();
                        values.put(MediaStore.Downloads.IS_PENDING, 0);
                        getContentResolver().update(uri, values, null, null);
                        ok = true;
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS);
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                    File dest = uniqueFile(dir, name);
                    savedName = dest.getName();
                    try (InputStream in = new FileInputStream(tempFile);
                         OutputStream out = new FileOutputStream(dest)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    ok = true;
                }
            } catch (Exception e) {
                log("save download failed " + e.getClass().getSimpleName());
            } finally {
                if (deleteTemp) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                }
            }
            final boolean success = ok;
            final String shown = savedName;
            runOnUiThread(() -> {
                if (destroyed) return;
                if (success) {
                    haptic(root, confirmHaptic());
                    Toast.makeText(this,
                            getString(R.string.download_saved, shown),
                            Toast.LENGTH_LONG).show();
                    log("download saved " + shown);
                } else {
                    Toast.makeText(this, R.string.download_unsupported,
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private static File uniqueFile(File dir, String name) {
        File dest = new File(dir, name);
        if (!dest.exists()) return dest;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            dest = new File(dir, base + " (" + i + ")" + ext);
            if (!dest.exists()) return dest;
        }
        return dest;
    }

    // ------------------------------------------ file chooser accept/capture

    /** Map accept tokens (MIME or .ext) to MIME types for the picker. */
    private String[] acceptMimes(String[] accepts) {
        List<String> mimes = new ArrayList<>();
        if (accepts != null) {
            int tokens = 0;
            for (String token : accepts) {
                if (token == null || ++tokens > 64
                        || token.length() > 512) {
                    continue;
                }
                for (String part : token.split(",")) {
                    if (mimes.size() >= 32) break;
                    String t = part.trim().toLowerCase(Locale.ROOT);
                    if (t.isEmpty()) continue;
                    if (t.contains("/")) {
                        if (!mimes.contains(t)) mimes.add(t);
                    } else if (t.startsWith(".")) {
                        String mime = android.webkit.MimeTypeMap
                                .getSingleton().getMimeTypeFromExtension(
                                        t.substring(1));
                        if (mime == null) {
                            mime = LocalSite.mimeOf("file" + t);
                        }
                        if (mime != null
                                && !"application/octet-stream".equals(mime)
                                && !mimes.contains(mime)) {
                            mimes.add(mime);
                        }
                    }
                }
            }
        }
        return mimes.toArray(new String[0]);
    }

    /** capture attribute: camera (image) / camcorder (video) direct. */
    private boolean startCapture(String[] accepts) {
        boolean video = false;
        boolean image = false;
        if (accepts != null) {
            for (String token : accepts) {
                if (token == null) continue;
                String t = token.toLowerCase(Locale.ROOT);
                if (t.contains("video")) video = true;
                if (t.contains("image")) image = true;
            }
        }
        try {
            String ext = video && !image ? ".mp4" : ".jpg";
            File dir = new File(getCacheDir(), "capture");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            captureFile = new File(dir,
                    "capture-" + System.currentTimeMillis() + ext);
            captureUri = new Uri.Builder()
                    .scheme("content")
                    .authority(CaptureProvider.AUTHORITY)
                    .appendPath(captureFile.getName())
                    .build();
            Intent intent = new Intent(video && !image
                    ? MediaStore.ACTION_VIDEO_CAPTURE
                    : MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, captureUri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Some OEM camera apps need an explicit per-package grant
            // for EXTRA_OUTPUT content URIs.
            try {
                for (android.content.pm.ResolveInfo info : getPackageManager()
                        .queryIntentActivities(intent,
                                PackageManager.MATCH_DEFAULT_ONLY)) {
                    grantUriPermission(info.activityInfo.packageName,
                            captureUri,
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            } catch (Exception ignored) {
            }
            startActivityForResult(intent, REQ_CAPTURE);
            log("capture started " + ext);
            return true;
        } catch (Exception e) {
            captureUri = null;
            captureFile = null;
            log("capture unavailable, falling back to picker");
            return false;
        }
    }

    // --------------------------------- 1.6 DevPush receiver （试验性）
    // 接收电脑推送： foreground NSD broadcast (_stardock-dev._tcp) +
    // TCP listener via DevPushManager; confirmation before any file
    // body is read; sha256 verified before import; same projectId
    // overwrites its profile in place (data kept); hot:true with a
    // prior auto-sync grant presenting its pairing token receives
    // silently and refreshes (no/wrong token: manual confirmation;
    // authorising + successful import issues/rotates the token in
    // the done reply, only its SHA-256 is stored); QR
    // links (stardock://import?url=...) confirm, download once,
    // then import. Experimental plaintext LAN transfer — the
    // warning copy stays in every prompt and the panel.

    private void initDevPush() {
        devPush = new DevPushManager(this, new DevPushManager.Listener() {
            @Override
            public String pairAuthTokenHash(DevPush.Header header) {
                return DevPush.grantTokenHashFor(true,
                        prefBool(KEY_DEVPUSH_AUTOSYNC, true),
                        devPushGrants(), header.sender, header.projectId,
                        DevPush.claimedPermissions(header),
                        System.currentTimeMillis());
            }

            @Override
            public void requestConfirmation(DevPush.Header header,
                                            String remoteIp,
                                            DevPushManager.ConfirmCallback cb) {
                showDevPushConfirmation(header, remoteIp, cb);
            }

            @Override
            public String importPackage(File file, DevPush.Header header,
                                        boolean silent) {
                return importDevPushPackage(file, header, silent);
            }

            @Override
            public String issuePairToken(DevPush.Header header,
                                         long expiresAt) {
                return issueDevPushPairToken(header, expiresAt);
            }

            @Override
            public void onEvent(String code, String detail) {
                log("devpush " + code
                        + (detail == null ? "" : " " + detail));
                runOnUiThread(() -> onDevPushEvent(code, detail));
            }
        });
    }

    private void startDevPushIfEnabled() {
        if (devPush == null || destroyed) return;
        if (prefBool(KEY_DEVPUSH_ENABLED, true)) {
            String name = prefString("lan_name", null);
            if (name == null || name.trim().isEmpty()) name = Build.MODEL;
            String id = prefString("lan_id", "");
            devPush.start(name, LanProtocol.shortId(id));
        } else {
            devPush.stop();
        }
        refreshDevPushPanel();
    }

    /** User-facing follow-ups for receiver events (main thread). */
    private void onDevPushEvent(String code, String detail) {
        if (destroyed) return;
        switch (code) {
            case "receive_failed":
                // Explicit, retryable errors: a sha256 mismatch or
                // a dropped connection imports nothing and says so.
                if (detail != null && detail.startsWith("sha256_mismatch")) {
                    Toast.makeText(this, R.string.devpush_sha_mismatch,
                            Toast.LENGTH_LONG).show();
                } else {
                    String reason = detail == null ? ""
                            : detail.split(" ")[0];
                    Toast.makeText(this, getString(
                            R.string.devpush_receive_failed, reason),
                            Toast.LENGTH_LONG).show();
                }
                break;
            case "import_failed":
                Toast.makeText(this, getString(R.string.import_failed,
                        detail == null ? "" : detail),
                        Toast.LENGTH_LONG).show();
                break;
            case "rejected_busy":
                Toast.makeText(this, R.string.devpush_busy,
                        Toast.LENGTH_SHORT).show();
                break;
            case "listen_failed":
                devPushListenFailed = true;
                Toast.makeText(this, R.string.devpush_status_failed,
                        Toast.LENGTH_LONG).show();
                break;
            case "listening":
                devPushListenFailed = false;
                break;
            default:
                break;
        }
        refreshDevPushPanel();
    }

    // ---- persisted grants + project->profile mapping (StringSets
    // of newline-joined fields; no field can contain a newline
    // after sanitising). Grant records are
    // sender/projectId/tokenHash/permissions... (see
    // DevPush.encodeGrant; pre-token two-field records decode
    // with no token hash and never auto-sync). Same projectId
    // always lands in the same profile, so overwriting keeps
    // that profile's web data.

    private Set<String> devPushGrants() {
        synchronized (devPushGrantLock) {
            return prefStringSet(KEY_DEVPUSH_GRANTS);
        }
    }

    /**
     * Persist a fresh auto-sync grant and return its pairing
     * token for the done reply. Called by DevPushManager only
     * after the user authorised auto-sync AND the import
     * succeeded. Only the token's SHA-256 is stored; the write
     * is committed before the token is handed out, so a token
     * whose hash never landed is never issued (null instead,
     * next push confirms manually). Re-authorising replaces
     * the pair's record, rotating/invalidating the old token.
     * The token itself is never logged or shown.
     */
    private String issueDevPushPairToken(DevPush.Header header,
                                         long expiresAt) {
        String token = DevPush.newPairToken();
        String tokenHash = DevPush.pairTokenHash(token);
        if (tokenHash == null) return null;
        synchronized (devPushGrantLock) {
            // Rotation preserves the approved permission set;
            // a first authorisation records the claimed set.
            java.util.List<String> permissions =
                    DevPush.claimedPermissions(header);
            for (String record : prefStringSet(KEY_DEVPUSH_GRANTS)) {
                DevPush.Grant g = DevPush.decodeGrant(record);
                if (g != null && g.sender.equals(header.sender)
                        && g.projectId.equals(header.projectId)
                        && !g.permissions.isEmpty()) {
                    permissions = g.permissions;
                    break;
                }
            }
            Set<String> grants = DevPush.updatedGrants(
                    prefStringSet(KEY_DEVPUSH_GRANTS),
                    header.sender, header.projectId, tokenHash,
                    permissions, expiresAt);
            if (!prefs.edit()
                    .putStringSet(KEY_DEVPUSH_GRANTS, grants)
                    .commit()) {
                return null;
            }
        }
        log("devpush autosync grant " + header.projectId);
        return token;
    }

    private String devPushProfileForProject(String projectId) {
        for (String pair : prefStringSet(KEY_DEVPUSH_PROJECTS)) {
            int nl = pair.indexOf('\n');
            if (nl > 0 && pair.substring(0, nl).equals(projectId)) {
                return pair.substring(nl + 1);
            }
        }
        return null;
    }

    private String devPushProjectForProfile(String profileId) {
        for (String pair : prefStringSet(KEY_DEVPUSH_PROJECTS)) {
            int nl = pair.indexOf('\n');
            if (nl > 0 && pair.substring(nl + 1).equals(profileId)) {
                return pair.substring(0, nl);
            }
        }
        return null;
    }

    private void saveDevPushProjectMapping(String projectId,
                                           String profileId) {
        Set<String> map = prefStringSet(KEY_DEVPUSH_PROJECTS);
        map.removeIf(pair -> {
            int nl = pair.indexOf('\n');
            return nl > 0 && (pair.substring(0, nl).equals(projectId)
                    || pair.substring(nl + 1).equals(profileId));
        });
        map.add(DevPush.pairKey(projectId, profileId));
        prefs.edit().putStringSet(KEY_DEVPUSH_PROJECTS, map).apply();
    }

    // ---- confirmation prompt (glass, bilingual via strings)

    private void showDevPushConfirmation(
            final DevPush.Header header, String remoteIp,
            final DevPushManager.ConfirmCallback callback) {
        if (destroyed || profiles == null) {
            callback.reject();
            return;
        }
        if (devPushConfirmDialog != null
                && devPushConfirmDialog.isShowing()) {
            callback.reject();
            return;
        }
        LinearLayout col = sheetColumn();
        TextView title = text(getString(R.string.devpush_confirm_title),
                20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(title, matchWrap(0, 0, 0, dp(12)));
        col.addView(text(getString(R.string.devpush_confirm_project,
                header.name), 15, ink()), matchWrap(0, 0, 0, dp(6)));
        col.addView(text(getString(R.string.devpush_confirm_from,
                header.sender, remoteIp), 14, ink2()),
                matchWrap(0, 0, 0, dp(6)));
        col.addView(text(getString(R.string.devpush_confirm_size,
                DevPush.formatSize(header.size), header.fileName),
                14, ink2()), matchWrap(0, 0, 0, dp(6)));
        String perms;
        if (header.manifest == null) {
            perms = getString(
                    R.string.devpush_confirm_unknown_permissions);
        } else if (header.manifest.permissions.isEmpty()) {
            perms = getString(R.string.devpush_confirm_no_permissions);
        } else {
            perms = getString(R.string.devpush_confirm_permissions,
                    joinStrings(header.manifest.permissions));
        }
        col.addView(text(perms, 14, ink2()), matchWrap(0, 0, 0, dp(10)));
        TextView warn = text(getString(R.string.devpush_confirm_warning),
                13, amberText());
        warn.setLineSpacing(0, 1.25f);
        col.addView(warn, matchWrap(0, 0, 0, dp(12)));
        final CheckBox remember = new CheckBox(this);
        remember.setText(R.string.devpush_remember_autosync);
        remember.setTextColor(ink());
        remember.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        col.addView(remember, matchWrap(0, 0, 0, dp(4)));

        final boolean[] answered = {false};
        final boolean[] timedOut = {false};
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        AlertDialog dialog = builder().setView(scroll)
                .setPositiveButton(R.string.devpush_accept_open, (d, i) -> {
                    if (answered[0]) return;
                    answered[0] = true;
                    // No grant is persisted here: the manager
                    // issues it (with the pairing token) only
                    // after the import succeeds, so a failed
                    // import leaves no authorisation behind.
                    callback.accept(remember.isChecked());
                })
                .setNegativeButton(R.string.devpush_reject, (d, i) -> {
                    if (answered[0]) return;
                    answered[0] = true;
                    callback.reject();
                })
                .setOnCancelListener(d -> {
                    if (answered[0]) return;
                    answered[0] = true;
                    callback.reject();
                })
                .create();
        setDialogDismissListener(dialog, d -> {
            if (devPushConfirmDialog == dialog) {
                devPushConfirmDialog = null;
            }
            // Dismissed without an answer (e.g. backgrounded):
            // reject so the desktop gets a reply. On the 60s
            // protocol timeout we stay silent and let the manager
            // report reason "timeout" instead.
            if (!answered[0] && !timedOut[0]) {
                answered[0] = true;
                callback.reject();
            }
        });
        devPushConfirmDialog = dialog;
        if (!showDialogSafely(dialog)) {
            answered[0] = true;
            devPushConfirmDialog = null;
            callback.reject();
            return;
        }
        handler.postDelayed(() -> {
            if (!answered[0] && dialog.isShowing()) {
                timedOut[0] = true;
                dialog.dismiss();
            }
        }, DevPush.CONFIRM_TIMEOUT_MS);
    }

    private static String joinStrings(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append("、");
            sb.append(s);
        }
        return sb.toString();
    }

    // ---- import a verified package (background thread)

    /**
     * Import into the project's profile: the mapped profile when
     * this projectId was seen before (overwrite, data kept), the
     * current profile when it is still empty and unmapped, else a
     * fresh profile named after the project. Returns null on
     * success or a short error for the desktop done line.
     */
    /** Second confirmation when the package's actual permissions
     *  exceed what the sender declared (background thread; blocks
     *  up to 60s for the UI answer). */
    private boolean confirmActualPermissions(String name,
                                             List<String> extra) {
        if (destroyed) return false;
        java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        boolean[] accepted = {false};
        runOnUiThread(() -> {
            if (destroyed || isFinishing()) {
                latch.countDown();
                return;
            }
            builder().setTitle(R.string.devpush_title)
                    .setMessage(getString(
                            R.string.devpush_scan_permissions_body,
                            name == null ? "" : name,
                            joinStrings(extra)))
                    .setPositiveButton(R.string.devpush_accept_open,
                            (d, i) -> {
                                accepted[0] = true;
                                latch.countDown();
                            })
                    .setNegativeButton(R.string.devpush_reject,
                            (d, i) -> latch.countDown())
                    .setOnCancelListener(
                            d -> latch.countDown())
                    .show();
        });
        try {
            return latch.await(60,
                    java.util.concurrent.TimeUnit.SECONDS)
                    && accepted[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Licence-code prompt from a DevPush/QR background thread;
     *  blocks up to 120s for the UI answer, null = rejected. */
    private String promptPackageKeyBlocking(
            PackageManifest manifest, boolean invalidated) {
        if (destroyed) return null;
        java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        String[] answer = {null};
        runOnUiThread(() -> {
            if (destroyed || isFinishing()) {
                latch.countDown();
                return;
            }
            final EditText input = glassInput(
                    getString(R.string.pkg_key_hint), false);
            input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            LinearLayout col = sheetColumn();
            TextView body = text(invalidated
                    ? getString(R.string.pkg_key_invalidated)
                    : getString(R.string.pkg_key_body,
                            manifest.name), 14, ink2());
            body.setLineSpacing(0, 1.3f);
            col.addView(body, matchWrap(0, 0, 0, dp(12)));
            col.addView(input, matchWrap(0, 0, 0, dp(4)));
            AlertDialog dialog = builder()
                    .setTitle(R.string.pkg_key_title)
                    .setView(col)
                    .setPositiveButton(R.string.import_action,
                            (d, i) -> {
                                answer[0] = input.getText() == null
                                        ? "" : input.getText()
                                                .toString();
                                latch.countDown();
                            })
                    .setNegativeButton(R.string.cancel,
                            (d, i) -> latch.countDown())
                    .setOnCancelListener(d -> latch.countDown())
                    .create();
            if (!showDialogSafely(dialog)) latch.countDown();
        });
        try {
            return latch.await(120,
                    java.util.concurrent.TimeUnit.SECONDS)
                    ? answer[0] : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private String importDevPushPackage(File file,
                                        DevPush.Header header,
                                        boolean silent) {
        // Round-2 audit R3: hold the importing guard for the
        // whole DevPush/QR import, not just importLock. Counted
        // (not a boolean) because pushes queue on importLock and
        // the QR path also holds the manual importing flag; each
        // caller releases exactly its own count in finally, on
        // every return path of the locked body.
        devPushImportsInFlight.incrementAndGet();
        try {
            return importDevPushPackageLocked(file, header, silent);
        } finally {
            devPushImportsInFlight.decrementAndGet();
        }
    }

    private String importDevPushPackageLocked(File file,
                                              DevPush.Header header,
                                              boolean silent) {
        synchronized (importLock) {
            // Bind the confirmation to the package's ACTUAL
            // manifest, read from the same central directory the
            // import will use — never the sender's self-reported
            // header copy (audit 5.5 / fuzz F1).
            boolean isZip = false;
            PackageManifest actual = null;
            byte[] importKey = null;
            try (InputStream probe = new FileInputStream(file)) {
                int b1 = probe.read();
                int b2 = probe.read();
                isZip = b1 == 'P' && b2 == 'K';
            } catch (Throwable e) {
                return "import_failed";
            }
            if (isZip) {
                try {
                    actual = Importer.peekPackage(file).manifest;
                } catch (Throwable e) {
                    String msg = e.getMessage();
                    log("devpush peek refused " + msg);
                    return msg == null ? "import_failed" : msg;
                }
                if (actual != null && actual.requiresNewerApp(
                        currentVersionName())) {
                    return "PKG_REQUIRES_NEWER";
                }
                // Encrypted official package via push/QR: reuse
                // this device's bound key; prompt for a code when
                // the user is present; silent hot-sync never
                // prompts and is refused without a stored key.
                if (actual != null && actual.isEncrypted()) {
                    KeyVault.Result stored = vault().get(
                            PackageCrypto.storageId(actual));
                    byte[] storedContentKey = null;
                    try {
                        storedContentKey = stored.state
                                == KeyVault.State.FOUND
                                ? contentKeyFor(stored.key, actual)
                                : null;
                    } catch (java.io.IOException e) {
                        storedContentKey = null;
                    }
                    if (storedContentKey != null
                            && Importer.verifyPackageKey(file,
                                    actual, storedContentKey)) {
                        importKey = storedContentKey;
                        if (storedContentKey != stored.key) {
                            PackageCrypto.wipe(stored.key);
                        }
                    } else {
                        if (storedContentKey != null
                                && storedContentKey != stored.key) {
                            PackageCrypto.wipe(storedContentKey);
                        }
                        PackageCrypto.wipe(stored.key);
                        if (silent) {
                            log("devpush encrypted: no device key, "
                                    + "silent push refused");
                            return PackageCrypto.ERR_KEY_REQUIRED;
                        }
                        String code = promptPackageKeyBlocking(
                                actual,
                                stored.state
                                        == KeyVault.State.INVALIDATED);
                        if (code == null) return "rejected";
                        byte[] secret = PackageCrypto.resolveKey(
                                code, null, actual);
                        try {
                            importKey = contentKeyFor(secret, actual);
                        } catch (java.io.IOException e) {
                            PackageCrypto.wipe(secret);
                            runOnUiThread(() -> {
                                if (!destroyed) {
                                    Toast.makeText(this,
                                            R.string
                                                    .pkg_device_mismatch,
                                            Toast.LENGTH_LONG).show();
                                }
                            });
                            return PackageCrypto.ERR_DEVICE_MISMATCH;
                        }
                        if (importKey == null
                                || !Importer.verifyPackageKey(file,
                                        actual, importKey)) {
                            PackageCrypto.wipe(secret);
                            PackageCrypto.wipe(importKey);
                            runOnUiThread(() -> {
                                if (!destroyed) {
                                    Toast.makeText(this,
                                            R.string.pkg_key_invalid,
                                            Toast.LENGTH_LONG).show();
                                }
                            });
                            return PackageCrypto.ERR_KEY_INVALID;
                        }
                        vault().put(PackageCrypto.storageId(actual),
                                secret);
                        if (importKey != secret) {
                            PackageCrypto.wipe(secret);
                        }
                    }
                }
                java.util.Set<String> claimed =
                        new java.util.HashSet<>();
                if (header.manifest != null) {
                    claimed.addAll(header.manifest.permissions);
                }
                List<String> extra = new ArrayList<>();
                if (actual != null) {
                    for (String perm : actual.permissions) {
                        if (!claimed.contains(perm)) {
                            extra.add(perm);
                        }
                    }
                    if (actual.lanSupported
                            && !claimed.contains(
                            PackageManifest.PERM_LAN)
                            && !extra.contains(
                            PackageManifest.PERM_LAN)) {
                        extra.add(PackageManifest.PERM_LAN);
                    }
                    extra.addAll(actual.unknownPermissions);
                }
                if (!extra.isEmpty()) {
                    if (silent) {
                        log("devpush silent manifest mismatch "
                                + extra);
                        PackageCrypto.wipe(importKey);
                        return "manifest_mismatch";
                    }
                    if (!confirmActualPermissions(header.name,
                            extra)) {
                        PackageCrypto.wipe(importKey);
                        return "rejected";
                    }
                }
            }
            final Profiles.Profile[] targetBox = new Profiles.Profile[1];
            final boolean[] createdBox = {false};
            // Profile bookkeeping on the UI thread (the list is
            // UI-owned); file work stays on this background thread.
            if (!runOnUiAndWait(() -> {
                String mappedId = devPushProfileForProject(
                        header.projectId);
                Profiles.Profile target = mappedId == null ? null
                        : profiles.byId(mappedId);
                if (target == null) {
                    if (current.entry == null
                            && devPushProjectForProfile(current.id)
                            == null) {
                        target = current;
                    } else {
                        target = profiles.create(header.name);
                        createdBox[0] = target != null;
                    }
                }
                targetBox[0] = target;
            })) {
                PackageCrypto.wipe(importKey);
                return "ui_unavailable";
            }
            Profiles.Profile target = targetBox[0];
            if (target == null) {
                PackageCrypto.wipe(importKey);
                return "profile_create_failed";
            }
            String oldEntry = target.entry;

            Importer importer = new Importer(
                    profiles.profileDir(target.id));
            Importer.Result result;
            try {
                // .stardock / ZIP by magic, imported from the
                // central directory peekPackage just confirmed;
                // a bare HTML push is a single page.
                if (isZip) {
                    result = importer.importZipFile(file, null,
                            actual, importKey);
                } else {
                    try (InputStream in =
                                 new java.io.BufferedInputStream(
                                         new FileInputStream(file),
                                         64 * 1024)) {
                        result = importer.importHtml(in);
                    }
                }
            } catch (Throwable e) {
                PackageCrypto.wipe(importKey);
                if (createdBox[0]) {
                    runOnUiAndWait(() ->
                            profiles.removeMetadataOnly(target));
                    Profiles.deleteRecursive(
                            profiles.profileDir(target.id));
                }
                String msg = e.getMessage();
                log("devpush import failed " + msg);
                return msg == null ? "import_failed" : msg;
            }

            PackageCrypto.wipe(importKey);
            final Importer.Result r = result;
            runOnUiAndWait(() -> {
                target.entry = r.entry;
                // Actual landed manifest; a plain push records
                // undeclared defaults (clears any stale package
                // identity/permissions from a previous import).
                target.pkg = r.manifest != null ? r.manifest
                        : PackageManifest.undeclaredDefaults();
                profileIconCache.remove(target.id);
                target.updatedAt = System.currentTimeMillis();
                if (target.name == null && header.name != null) {
                    target.name = Profiles.normalizeName(header.name);
                }
                profiles.save();
                saveDevPushProjectMapping(header.projectId, target.id);
                onDevPushImported(target, r, header, silent, oldEntry);
            });
            return null;
        }
    }

    /** Open/refresh after a push import (UI thread). */
    private void onDevPushImported(Profiles.Profile target,
                                   Importer.Result r,
                                   DevPush.Header header,
                                   boolean silent, String oldEntry) {
        boolean isCurrent = target.id != null
                && target.id.equals(current.id);
        log("devpush imported " + header.projectId
                + " profile=" + target.id + " entry=" + r.entry
                + " silent=" + silent);
        if (!isCurrent) {
            refreshGuide();
            if (!silent) {
                Toast.makeText(this, getString(
                        R.string.devpush_imported, header.name),
                        Toast.LENGTH_LONG).show();
                // Brief delay so the done reply reaches the desktop
                // before the profile-switch process restart.
                handler.postDelayed(() -> {
                    if (!destroyed && !isImporting()) {
                        switchProfile(target);
                    }
                }, 800);
            }
            return;
        }
        suspendedStore.removeForProfile(current.id);
        suspendedSignature = "";
        invalidateBridgeSession();
        sdSessionApproved.clear();
        site = new LocalSite(profiles.wwwDir(current.id), current.entry);
        site.setPathCacheMax(
                PerfPolicy.localSitePathCacheMax(perfEffective));
        refreshGuide();
        if (silent) {
            // Hot-sync: refresh the current page in place when the
            // entry did not change; never yank the user off home.
            if (!isHomeVisible() && !pageClosed && web != null) {
                if (r.entry != null && r.entry.equals(oldEntry)) {
                    web.reload();
                } else {
                    web.loadUrl(site.entryUrl());
                }
            }
            return;
        }
        prefs.edit().remove(lastUrlKey()).remove(suspendedKey()).commit();
        pageClosed = false;
        homeShown = false;
        if (ensureWebView()) web.loadUrl(site.entryUrl());
        animatePageReveal();
        haptic(root, confirmHaptic());
        Toast.makeText(this, getString(R.string.devpush_imported,
                header.name), Toast.LENGTH_LONG).show();
        announce(getString(R.string.devpush_imported, header.name));
    }

    /** Run on the UI thread and wait (bounded); false on timeout. */
    private boolean runOnUiAndWait(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                action.run();
                return true;
            } catch (Throwable e) {
                log("ui action failed "
                        + e.getClass().getSimpleName());
                return false;
            }
        }
        java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean();
        boolean[] ok = {false};
        runOnUiThread(() -> {
            // Timed-out actions must not run late against state
            // the caller already abandoned (audit 2.8).
            if (cancelled.get()) {
                latch.countDown();
                return;
            }
            try {
                action.run();
                ok[0] = true;
            } catch (Throwable e) {
                log("ui action failed "
                        + e.getClass().getSimpleName());
            } finally {
                latch.countDown();
            }
        });
        try {
            boolean done = latch.await(10,
                    java.util.concurrent.TimeUnit.SECONDS);
            if (!done) cancelled.set(true);
            return done && ok[0];
        } catch (InterruptedException e) {
            cancelled.set(true);
            Thread.currentThread().interrupt();
            return false;
        }
    }

    // ---- QR import channel (stardock://import?url=...)

    private void handleDevPushScan(Uri uri) {
        DevPush.ImportLink link = DevPush.parseImportLink(uri.toString());
        if (link == null) {
            log("devpush scan invalid link");
            Toast.makeText(this, R.string.devpush_scan_invalid,
                    Toast.LENGTH_LONG).show();
            return;
        }
        String source = link.port == 80 ? link.host
                : link.host + ":" + link.port;
        builder().setTitle(R.string.devpush_scan_title)
                .setMessage(getString(R.string.devpush_scan_body, source))
                .setPositiveButton(R.string.devpush_accept_open,
                        (d, i) -> downloadDevPushLink(link))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void downloadDevPushLink(final DevPush.ImportLink link) {
        if (isImporting()) {
            Toast.makeText(this, R.string.importing,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        importing = true;
        final AlertDialog dialog = showProgress();
        if (importProgressLabel != null) {
            importProgressLabel.setText(R.string.devpush_downloading);
        }
        importThread = new Thread(() -> {
            File temp = null;
            try {
                File dir = new File(getCacheDir(), "devpush");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                temp = File.createTempFile("scan-", ".pkg", dir);
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(link.url).openConnection();
                activeImportConn = conn;
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(60_000);
                // One-time LAN link: never follow a redirect off it.
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", "StarDock-Android");
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new Exception("HTTP " + code);
                }
                if (conn.getContentLengthLong()
                        > DevPush.MAX_PACKAGE_BYTES) {
                    throw new Exception("TOO_LARGE");
                }
                long copied;
                try (InputStream in = new java.io.BufferedInputStream(
                        conn.getInputStream(), 64 * 1024);
                     OutputStream out = new java.io.BufferedOutputStream(
                             new FileOutputStream(temp), 64 * 1024)) {
                    copied = DevPush.copyCapped(
                            in, out, DevPush.MAX_PACKAGE_BYTES);
                } finally {
                    activeImportConn = null;
                    conn.disconnect();
                }
                if (copied < 0) throw new Exception("TOO_LARGE");
                if (Thread.currentThread().isInterrupted()) {
                    throw new Exception("IMPORT_CANCELLED");
                }
                // Actual manifest via the same central-directory
                // peek the import binds to; an invalid package is
                // refused here, not legacy-imported (audit 5.5).
                PackageManifest actual = null;
                boolean zipMagic = false;
                try (InputStream probe =
                             new FileInputStream(temp)) {
                    zipMagic = probe.read() == 'P'
                            && probe.read() == 'K';
                }
                if (zipMagic) {
                    actual = Importer.peekPackage(temp).manifest;
                    if (actual != null && actual.requiresNewerApp(
                            currentVersionName())) {
                        throw new Exception("PKG_REQUIRES_NEWER");
                    }
                }
                DevPush.Manifest manifest = null;
                if (actual != null) {
                    manifest = new DevPush.Manifest();
                    manifest.name = actual.name;
                    manifest.permissions.addAll(actual.permissions);
                    if (actual.lanSupported && !manifest.permissions
                            .contains(PackageManifest.PERM_LAN)) {
                        manifest.permissions.add(
                                PackageManifest.PERM_LAN);
                    }
                    manifest.permissions.addAll(
                            actual.unknownPermissions);
                }
                DevPush.Header header = new DevPush.Header();
                String name = manifest != null && manifest.name != null
                        ? manifest.name : getString(R.string.devpush_title);
                header.name = name;
                header.projectId = "scan:" + name;
                header.sender = link.host;
                header.fileName = "package.stardock";
                header.size = temp.length();
                header.manifest = manifest;
                final File pkg = temp;
                final DevPush.Manifest shownManifest = manifest;
                temp = null; // ownership moves to the import step
                runOnUiThread(() -> {
                    dialog.dismiss();
                    if (destroyed) {
                        importing = false;
                        //noinspection ResultOfMethodCallIgnored
                        pkg.delete();
                        return;
                    }
                    // importing stays true through the permission
                    // confirm and the import itself (round-2 audit
                    // R3: it used to clear here, leaving switch/
                    // delete free to race importScannedPackage).
                    // importScannedPackage clears it when done;
                    // rejecting/cancelling below clears it too.
                    // Permissions were not known before the download:
                    // confirm again before importing — declared list
                    // for a package, undeclared defaults for plain
                    // content (never a silent import either way).
                    if (shownManifest == null) {
                        showUndeclaredConfirm(
                                () -> importScannedPackage(pkg, header),
                                () -> {
                                    importing = false;
                                    //noinspection ResultOfMethodCallIgnored
                                    pkg.delete();
                                });
                    } else {
                        AlertDialog confirm = builder()
                                .setTitle(R.string.devpush_scan_title)
                                .setMessage(getString(
                                        R.string.devpush_scan_permissions_body,
                                        name, shownManifest
                                                .permissions.isEmpty()
                                                ? getString(R.string
                                                        .pkg_permissions_none)
                                                : joinStrings(
                                                        shownManifest
                                                                .permissions)))
                                .setPositiveButton(
                                        R.string.devpush_accept_open,
                                        (d, i) -> importScannedPackage(
                                                pkg, header))
                                .setNegativeButton(R.string.devpush_reject,
                                        (d, i) -> {
                                            importing = false;
                                            //noinspection ResultOfMethodCallIgnored
                                            pkg.delete();
                                        })
                                .setOnCancelListener(d -> {
                                    importing = false;
                                    //noinspection ResultOfMethodCallIgnored
                                    pkg.delete();
                                })
                                .create();
                        if (!showDialogSafely(confirm)) {
                            // Suppressed (finishing/destroyed): no
                            // button will ever clear the flag.
                            importing = false;
                            //noinspection ResultOfMethodCallIgnored
                            pkg.delete();
                        }
                    }
                });
            } catch (final Throwable e) {
                if (temp != null) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
                runOnUiThread(() -> {
                    importing = false;
                    dialog.dismiss();
                    if (destroyed) return;
                    boolean cancelled = "IMPORT_CANCELLED".equals(
                            e.getMessage())
                            || e instanceof InterruptedException;
                    String msg = cancelled
                            ? getString(R.string.import_cancelled)
                            : "TOO_LARGE".equals(e.getMessage())
                            ? getString(R.string.devpush_too_large)
                            : getString(R.string.devpush_download_failed,
                                    String.valueOf(e.getMessage()));
                    log("devpush scan download failed " + e.getMessage());
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                });
            }
        }, "devpush-scan");
        importThread.setPriority(perfEffective <= PerfPolicy.MODE_ECO
                ? Thread.MIN_PRIORITY + 2 : Thread.NORM_PRIORITY);
        importThread.start();
    }

    /** Import a QR-downloaded package. importing must already
     *  be true (held since downloadDevPushLink); it is cleared
     *  here on the UI thread on every outcome, so profile
     *  switch/create/delete stay blocked until the swap lands
     *  or fails (round-2 audit R3). */
    private void importScannedPackage(final File pkg,
                                      final DevPush.Header header) {
        new Thread(() -> {
            String error;
            try {
                error = importDevPushPackage(pkg, header, false);
            } catch (Throwable e) {
                log("devpush scan import failed "
                        + e.getClass().getSimpleName());
                error = "import_failed";
            }
            //noinspection ResultOfMethodCallIgnored
            pkg.delete();
            final String result = error;
            runOnUiThread(() -> {
                importing = false;
                if (result != null && !destroyed) {
                    Toast.makeText(this, importErrorMessage(
                            new Exception(result)),
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "devpush-scan-import").start();
    }


    // ---- settings panel

    private void showDevPushPanel() {
        if (devPushDialog != null && devPushDialog.isShowing()) return;
        LinearLayout col = sheetColumn();
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(getString(R.string.devpush_title), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = text(getString(R.string.devpush_badge), 12,
                amberText());
        badge.setBackground(Glass.surface(glassSpec(999, true)));
        badge.setPadding(dp(10), dp(3), dp(10), dp(3));
        titleRow.addView(badge);
        col.addView(titleRow, matchWrap(0, 0, 0, dp(10)));
        TextView desc = text(getString(R.string.devpush_desc), 13, ink2());
        desc.setLineSpacing(0, 1.25f);
        col.addView(desc, matchWrap(0, 0, 0, dp(10)));
        TextView note = text(getString(
                R.string.devpush_experimental_note), 13, amberText());
        note.setLineSpacing(0, 1.25f);
        col.addView(note, matchWrap(0, 0, 0, dp(14)));
        devPushPanelBox = new LinearLayout(this);
        devPushPanelBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(devPushPanelBox, matchWrap(0, 0, 0, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        devPushDialog = builder().setView(scroll)
                .setNegativeButton(R.string.lan_close, null)
                .create();
        setDialogDismissListener(devPushDialog, d -> {
            devPushDialog = null;
            devPushPanelBox = null;
        });
        showDialogSafely(devPushDialog);
        refreshDevPushPanel();
    }

    /** Rebuild the panel body: status (incl. manual IP:port),
     *  toggles, grants, AP-isolation/permission guidance. */
    private void refreshDevPushPanel() {
        if (devPushPanelBox == null || devPushDialog == null
                || !devPushDialog.isShowing() || destroyed) {
            return;
        }
        LinearLayout box = devPushPanelBox;
        box.removeAllViews();
        boolean enabled = prefBool(KEY_DEVPUSH_ENABLED, true);
        boolean autoSync = prefBool(KEY_DEVPUSH_AUTOSYNC, true);

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setBackground(Glass.surface(glassSpec(18, false)));
        statusCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        String address = devPush == null ? null : devPush.manualAddress();
        String status = !enabled
                ? getString(R.string.devpush_status_off)
                : devPush == null || !devPush.isRunning()
                ? getString(devPushListenFailed
                        ? R.string.devpush_status_failed
                        : R.string.devpush_status_off)
                : address != null
                ? getString(R.string.devpush_status_listening, address)
                : getString(R.string.devpush_status_listening_no_ip);
        TextView statusText = text(status, 15, ink());
        statusText.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        statusCard.addView(statusText, matchWrap(0, 0, 0, dp(4)));
        String name = prefString("lan_name", null);
        if (name == null || name.trim().isEmpty()) name = Build.MODEL;
        statusCard.addView(text(getString(R.string.devpush_device_name,
                name), 13, ink2()), matchWrap(0, 0, 0, dp(4)));
        if (enabled && devPush != null && devPush.isRunning()) {
            statusCard.addView(text(getString(devPush.isNsdRegistered()
                    ? R.string.devpush_status_nsd_ok
                    : R.string.devpush_status_nsd_pending), 13, ink2()),
                    matchWrap(0, 0, 0, 0));
        }
        box.addView(statusCard, matchWrap(0, 0, 0, dp(12)));

        Button receiveBtn = bigButton(getString(
                R.string.devpush_toggle_receive) + " · " + getString(
                enabled ? R.string.devpush_on : R.string.devpush_off),
                enabled);
        receiveBtn.setContentDescription(getString(
                R.string.devpush_toggle_receive_desc));
        receiveBtn.setOnClickListener(v -> {
            prefs.edit().putBoolean(KEY_DEVPUSH_ENABLED, !enabled).apply();
            startDevPushIfEnabled();
            refreshDevPushPanel();
        });
        box.addView(receiveBtn, matchWrap(0, 0, 0, dp(6)));
        box.addView(text(getString(R.string.devpush_toggle_receive_desc),
                12, ink2()), matchWrap(dp(4), 0, 0, dp(12)));

        Button autoBtn = bigButton(getString(
                R.string.devpush_toggle_autosync) + " · " + getString(
                autoSync ? R.string.devpush_on : R.string.devpush_off),
                autoSync);
        autoBtn.setContentDescription(getString(
                R.string.devpush_toggle_autosync_desc));
        autoBtn.setOnClickListener(v -> {
            prefs.edit().putBoolean(KEY_DEVPUSH_AUTOSYNC, !autoSync)
                    .apply();
            refreshDevPushPanel();
        });
        box.addView(autoBtn, matchWrap(0, 0, 0, dp(6)));
        box.addView(text(getString(R.string.devpush_toggle_autosync_desc),
                12, ink2()), matchWrap(dp(4), 0, 0, dp(12)));

        int grants = devPushGrants().size();
        if (grants > 0) {
            Button clearBtn = bigButton(getString(
                    R.string.devpush_clear_grants, grants), false);
            clearBtn.setOnClickListener(v -> {
                // Deleting the stored hashes invalidates every
                // issued pairing token at once.
                synchronized (devPushGrantLock) {
                    prefs.edit().remove(KEY_DEVPUSH_GRANTS).apply();
                }
                Toast.makeText(this, R.string.devpush_grants_cleared,
                        Toast.LENGTH_SHORT).show();
                refreshDevPushPanel();
            });
            box.addView(clearBtn, matchWrap(0, 0, 0, dp(6)));
            box.addView(text(getString(
                    R.string.devpush_clear_grants_desc), 12, ink2()),
                    matchWrap(dp(4), 0, 0, dp(12)));
        }

        TextView guideTitle = text(getString(
                R.string.devpush_guide_title), 15, ink());
        guideTitle.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        box.addView(guideTitle, matchWrap(0, dp(4), 0, dp(6)));
        TextView guide = text(getString(R.string.devpush_guide_body),
                13, ink2());
        guide.setLineSpacing(0, 1.3f);
        box.addView(guide, matchWrap(0, 0, 0, dp(8)));
    }

    // ------------------------------------- 1.5 LAN multiplayer (试验性)
    // Experimental same-Wi-Fi rooms: NSD discovery + TCP relay via
    // LanManager, page API window.StarDockLAN via ShellBridge.
    // Closing the panel does not leave the room — the page needs
    // the connection while it runs; disconnect is explicit.

    private void initLan() {
        String id = prefString("lan_id", null);
        if (id == null || id.isEmpty()) {
            id = java.util.UUID.randomUUID().toString();
            prefs.edit().putString("lan_id", id).apply();
        }
        String name = prefString("lan_name", null);
        if (name == null || name.trim().isEmpty()) name = Build.MODEL;
        lan = new LanManager(this, new LanManager.Listener() {
            @Override
            public void onLanStateChanged() {
                if (destroyed) return;
                LanManager.State now = lan.state();
                if (now == LanManager.State.HOSTING
                        || now == LanManager.State.CONNECTED
                        || now == LanManager.State.RECONNECTING) {
                    lan.stopDiscovery();
                    lanSuggestedMethod = null;
                }
                if (now == LanManager.State.HOSTING
                        && lanPrevState != LanManager.State.HOSTING) {
                    Toast.makeText(MainActivity.this,
                            R.string.lan_toast_hosting,
                            Toast.LENGTH_SHORT).show();
                }
                if (now == LanManager.State.CONNECTED
                        && lanPrevState
                        == LanManager.State.RECONNECTING) {
                    Toast.makeText(MainActivity.this,
                            R.string.lan_toast_reconnected,
                            Toast.LENGTH_SHORT).show();
                } else if (now == LanManager.State.CONNECTED
                        && lanPrevState != LanManager.State.CONNECTED) {
                    Toast.makeText(MainActivity.this,
                            R.string.lan_toast_connected,
                            Toast.LENGTH_SHORT).show();
                }
                lanPrevState = now;
                log("lan state=" + now);
                refreshLanPanel();
                pushLanStateToPage();
            }

            @Override
            public void onLanPeersChanged() {
                refreshLanPanel();
            }

            @Override
            public void onLanDiscoveredChanged() {
                refreshLanPanel();
            }

            @Override
            public void onLanMessage(org.json.JSONObject envelope) {
                dispatchLanToPage(envelope);
            }

            @Override
            public void onLanError(String error) {
                if (destroyed) return;
                log("lan error=" + error);
                int msg;
                switch (error == null ? "" : error) {
                    case "bad_code":
                        msg = R.string.lan_err_bad_code;
                        break;
                    case "room_full":
                        msg = R.string.lan_err_room_full;
                        break;
                    case "rate_limited":
                        msg = R.string.lan_err_rate_limited;
                        break;
                    case "bad_version":
                        msg = R.string.lan_err_bad_version;
                        break;
                    case "host_timeout":
                        msg = R.string.lan_err_host_timeout;
                        break;
                    case "kicked":
                        msg = R.string.lan_err_kicked;
                        break;
                    case "host_left":
                    case "host_closed":
                        msg = R.string.lan_err_host_closed;
                        break;
                    case "discovery_failed":
                        msg = R.string.lan_err_discovery;
                        break;
                    case "host_failed":
                        msg = R.string.lan_err_host;
                        break;
                    case "not_lan":
                        msg = R.string.lan_err_not_lan;
                        break;
                    case "nsd_register_failed":
                        msg = R.string.lan_err_nsd;
                        break;
                    case "enc_required":
                        msg = R.string.lan_err_enc_required;
                        break;
                    case "enc_auth_failed":
                        msg = R.string.lan_err_enc_auth;
                        break;
                    case "bad_enc":
                    case "enc_failed":
                        msg = R.string.lan_err_enc_failed;
                        break;
                    default:
                        msg = R.string.lan_err_connect;
                        break;
                }
                // 1.6.1: a failed method recommends the next one
                // (banner in the panel + line in the toast).
                boolean recommend = "discovery_failed".equals(error)
                        || "bad_code".equals(error)
                        || "not_lan".equals(error)
                        || "nsd_register_failed".equals(error)
                        || "host_failed".equals(error)
                        || "connect_failed".equals(error);
                String toastText = getString(msg);
                if (recommend) {
                    String from = lanAttemptMethod != null
                            ? lanAttemptMethod : lanMethod;
                    if ("nsd_register_failed".equals(error)) {
                        // Hosting broadcast failed: the peer should
                        // join manually with the shown address.
                        lanSuggestedMethod =
                                QuickConnect.METHOD_MANUAL;
                    } else if ("host_failed".equals(error)) {
                        lanSuggestedMethod =
                                QuickConnect.METHOD_HOTSPOT;
                    } else {
                        lanSuggestedMethod = QuickConnect
                                .recommendedAfterFailure(from, error);
                    }
                    toastText += "\n" + getString(
                            R.string.lan_method_recommended,
                            getString(lanMethodLabelRes(
                                    lanSuggestedMethod)));
                }
                Toast.makeText(MainActivity.this, toastText,
                        Toast.LENGTH_LONG).show();
                dispatchLanErrorToPage(error);
                refreshLanPanel();
            }

            @Override
            public void onLanTrustChanged() {
                prefs.edit().putStringSet("lan_trusted_devices",
                        lan.trustedDevices()).apply();
            }

            @Override
            public void onLanJoinRequest(String requestId, String peerId,
                                         String peerName, String role,
                                         String fingerprint) {
                // 房主批准弹窗（原生 UI）：附近一键申请，无配对码。
                // 超时由 LanManager 侧 latch 兜底拒绝；弹窗关闭
                // （返回键）视为拒绝，不留悬空申请。
                if (destroyed || lan == null) {
                    if (lan != null) lan.denyJoin(requestId);
                    return;
                }
                String roleLabel = "spectator".equals(role)
                        ? "观战" : "display".equals(role)
                        ? "大屏" : "gamepad".equals(role)
                        ? "手柄" : "玩家";
                builder()
                        .setTitle("附近设备申请加入")
                        .setMessage((peerName == null || peerName.isEmpty()
                                ? "未命名设备" : peerName)
                                + " 想以「" + roleLabel + "」身份加入你的房间。\n"
                                + "设备指纹：" + (fingerprint == null
                                ? "未知" : fingerprint.substring(0,
                                        Math.min(12, fingerprint.length())))
                                + "…\n不认识就拒绝；信任后该设备下次免批准。")
                        .setPositiveButton("批准", (d, i) -> {
                            lan.approveJoin(requestId, false);
                            refreshLanPanel();
                        })
                        .setNeutralButton("批准并信任", (d, i) -> {
                            // Trust persists via onLanTrustChanged
                            // once the deviceProof verifies.
                            lan.approveJoin(requestId, true);
                            refreshLanPanel();
                        })
                        .setNegativeButton("拒绝", (d, i) -> {
                            lan.denyJoin(requestId);
                        })
                        .setOnCancelListener(d -> lan.denyJoin(requestId))
                        .show();
            }
        }, id, name);
        lan.setEncOnly(prefBool("lan_enc_only", false));
        lan.setAllowApprove(prefBool("lan_allow_approve", false));
        lan.setTrustedDevices(prefStringSet("lan_trusted_devices"));
        lan.setBlockedDevices(prefStringSet("lan_blocked_devices"));
    }

    // ShellBridge.Host LAN methods. All of them need the local
    // main-frame session: a remote page/iframe must not inject
    // traffic into a room the user joined for their imported
    // page, nor read room state/peers.
    @Override
    public boolean bridgeLanSend(BridgeGuard.Session caller,
                                 String dataJson, String toId) {
        if (!enforceTierSync(caller, PackageManifest.PERM_LAN)) {
            lanBridgeSendError = "permission_denied";
            return false;
        }
        if (lan == null) {
            lanBridgeSendError = "not_connected";
            return false;
        }
        boolean ok = lan.sendData(dataJson, toId);
        if (!ok) {
            String err = lan.lastSendError();
            lanBridgeSendError = err.isEmpty()
                    ? "send_failed" : err;
        }
        return ok;
    }

    @Override
    public String bridgeLanSendError(BridgeGuard.Session caller) {
        return isLiveSession(caller) ? lanBridgeSendError
                : "not_connected";
    }

    @Override
    public String bridgeLanState(BridgeGuard.Session caller) {
        if (!isLiveSession(caller)
                || !pkgAllows(PackageManifest.PERM_LAN)) {
            return "{\"connected\":false,\"role\":\"none\","
                    + "\"room\":\"\",\"selfId\":\"\","
                    + "\"peerCount\":0,\"state\":\"idle\","
                    + "\"id\":\"\",\"peers\":0}";
        }
        return lan == null
                ? "{\"connected\":false,\"role\":\"none\","
                + "\"room\":\"\",\"selfId\":\"\","
                + "\"peerCount\":0,\"state\":\"idle\","
                + "\"id\":\"\",\"peers\":0}"
                : lan.stateJson();
    }

    @Override
    public String bridgeLanPeers(BridgeGuard.Session caller) {
        if (!isLiveSession(caller)
                || !pkgAllows(PackageManifest.PERM_LAN)) return "[]";
        return lan == null ? "[]" : lan.peersJson();
    }

    /** Forward one envelope to the page; the injected JS turns
     *  it into the standard onMessage payload / event kind. */
    private void dispatchLanToPage(org.json.JSONObject envelope) {
        if (!pkgAllows(PackageManifest.PERM_LAN)) return;
        if (web == null || destroyed || envelope == null) return;
        // Room traffic lands only in the live local session,
        // never in a remote page that replaced it meanwhile.
        final BridgeGuard.Session session = bridgeSession;
        if (!isLiveSession(session)) return;
        final String js;
        try {
            js = "window.__sdLanDispatch&&window.__sdLanDispatch("
                    + org.json.JSONObject.quote(envelope.toString())
                    + ");";
        } catch (Throwable e) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                web.evaluateJavascript(js, null);
            } catch (Throwable ignored) {
            }
            return;
        }
        // Bridge sends arrive on the JS thread; WebView calls
        // belong on the main thread.
        handler.post(() -> {
            if (web == null || destroyed
                    || !isLiveSession(session)) return;
            try {
                web.evaluateJavascript(js, null);
            } catch (Throwable ignored) {
            }
        });
    }

    /** kind:'error' event for the page (send failures, terminal
     *  connection errors). Toasts remain the user-facing path. */
    private void dispatchLanErrorToPage(String code) {
        try {
            org.json.JSONObject env = new org.json.JSONObject();
            env.put("t", "error");
            env.put("code", code);
            dispatchLanToPage(env);
        } catch (Exception ignored) {
        }
    }

    /** {t:"state", ...state()} so pages can react to join/leave. */
    private void pushLanStateToPage() {
        if (lan == null) return;
        try {
            org.json.JSONObject env =
                    new org.json.JSONObject(lan.stateJson());
            env.put("t", "state");
            dispatchLanToPage(env);
        } catch (Exception ignored) {
        }
    }

    private void saveLanNameFromInput() {
        if (lanNameInput == null || lan == null) return;
        String name = LanProtocol.sanitizeName(
                lanNameInput.getText().toString(), lan.selfName());
        prefs.edit().putString("lan_name", name).apply();
        lan.setSelfName(name);
    }

    private void showLanPanel() {
        if (!pkgAllows(PackageManifest.PERM_LAN)) {
            denyPkgPermission(PackageManifest.PERM_LAN);
            return;
        }
        if (lan == null) return;
        if (lanDialog != null && lanDialog.isShowing()) return;
        LinearLayout col = sheetColumn();

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(getString(R.string.lan_title), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = text(getString(R.string.lan_badge), 12,
                amberText());
        badge.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        badge.setBackground(Glass.surface(glassSpec(999, true)));
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        titleRow.addView(badge);
        col.addView(titleRow, matchWrap(0, 0, 0, dp(8)));

        TextView desc = text(getString(R.string.lan_desc), 13, ink2());
        desc.setLineSpacing(0, 1.25f);
        col.addView(desc, matchWrap(0, 0, 0, dp(8)));
        TextView note = text(getString(
                R.string.lan_experimental_note), 13, amberText());
        note.setLineSpacing(0, 1.25f);
        note.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        col.addView(note, matchWrap(0, 0, 0, dp(16)));

        // Status card: state, pairing code, manual address.
        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setBackground(Glass.surface(glassSpec(18, false)));
        statusCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        lanStatusText = text("", 15, ink());
        lanStatusText.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        statusCard.addView(lanStatusText, matchWrap(0, 0, 0, 0));
        // v2 security label: verified QR / unverified code /
        // plaintext v1, plus the host enc-only switch.
        lanSecurityText = text("", 13, accentText());
        lanSecurityText.setLineSpacing(0, 1.25f);
        statusCard.addView(lanSecurityText,
                matchWrap(0, dp(8), 0, 0));
        lanEncOnlyCheck = new CheckBox(this);
        lanEncOnlyCheck.setText(R.string.lan_enc_only);
        lanEncOnlyCheck.setTextColor(ink());
        lanEncOnlyCheck.setMinHeight(dp(48));
        lanEncOnlyCheck.setChecked(
                prefBool("lan_enc_only", false));
        lanEncOnlyCheck.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("lan_enc_only", on).apply();
            if (lan != null) lan.setEncOnly(on);
            refreshLanPanel();
        });
        statusCard.addView(lanEncOnlyCheck,
                matchWrap(0, dp(4), 0, 0));
        lanApproveCheck = new CheckBox(this);
        lanApproveCheck.setText(R.string.lan_allow_approve);
        lanApproveCheck.setTextColor(ink());
        lanApproveCheck.setMinHeight(dp(48));
        lanApproveCheck.setChecked(
                prefBool("lan_allow_approve", false));
        lanApproveCheck.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("lan_allow_approve", on).apply();
            if (lan != null) lan.setAllowApprove(on);
            refreshLanPanel();
        });
        statusCard.addView(lanApproveCheck,
                matchWrap(0, dp(4), 0, 0));
        lanCodeLabel = text(getString(R.string.lan_code_label), 12,
                ink2());
        lanCodeLabel.setGravity(Gravity.CENTER);
        statusCard.addView(lanCodeLabel, matchWrap(0, dp(10), 0, 0));
        lanCodeText = text("", 34, accentText());
        lanCodeText.setTypeface(Typeface.create("sans-serif",
                Typeface.BOLD));
        lanCodeText.setGravity(Gravity.CENTER);
        lanCodeText.setLetterSpacing(0.3f);
        statusCard.addView(lanCodeText, matchWrap(0, 0, 0, 0));
        lanAddressText = text("", 13, ink2());
        lanAddressText.setGravity(Gravity.CENTER);
        lanAddressText.setTextIsSelectable(true);
        statusCard.addView(lanAddressText, matchWrap(0, dp(6), 0, 0));
        // 1.6.1 pairing link: copy/share it, or turn it into a QR
        // code with any tool — scanning it opens StarDock via the
        // stardock:// filter and still asks before joining.
        lanPairingLabel = text(getString(
                R.string.lan_pairing_link_label), 12, ink2());
        lanPairingLabel.setGravity(Gravity.CENTER);
        statusCard.addView(lanPairingLabel, matchWrap(0, dp(10), 0, 0));
        lanPairingLinkText = text("", 12, accentText());
        lanPairingLinkText.setGravity(Gravity.CENTER);
        lanPairingLinkText.setTextIsSelectable(true);
        statusCard.addView(lanPairingLinkText,
                matchWrap(0, dp(2), 0, 0));
        lanCopyLinkBtn = bigButton(getString(
                R.string.lan_copy_pairing_link), false);
        lanCopyLinkBtn.setOnClickListener(v -> copyLanPairingLink());
        statusCard.addView(lanCopyLinkBtn, matchWrap(0, dp(10), 0, 0));
        col.addView(statusCard, matchWrap(0, 0, 0, dp(16)));

        lanPeersTitle = text("", 13, ink2());
        lanPeersTitle.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        col.addView(lanPeersTitle, matchWrap(dp(4), 0, 0, dp(8)));
        lanPeersBox = new LinearLayout(this);
        lanPeersBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(lanPeersBox, matchWrap(0, 0, 0, dp(8)));

        // Idle-only inputs: name / create room / connection
        // method selector (1.6.1: NSD auto-discover, scan or
        // pairing link, manual IP + code, hotspot guide, USB /
        // file fallback — one place, last choice remembered).
        lanMethod = lastLanMethod();
        lanMethodAtOpen = lanMethod;
        lanInputsBox = new LinearLayout(this);
        lanInputsBox.setOrientation(LinearLayout.VERTICAL);
        TextView nameLabel = text(getString(R.string.lan_name_label),
                13, ink2());
        lanInputsBox.addView(nameLabel, matchWrap(dp(4), 0, 0, dp(6)));
        lanNameInput = glassInput(getString(R.string.lan_name_hint),
                false);
        lanNameInput.setText(lan.selfName());
        lanNameInput.setSingleLine(true);
        lanInputsBox.addView(lanNameInput, matchWrap(0, 0, 0, dp(12)));
        Button createBtn = bigButton(getString(R.string.lan_create),
                true);
        createBtn.setOnClickListener(v -> {
            saveLanNameFromInput();
            lanAttemptMethod = lanMethod;
            lan.startHosting(lan.selfName());
        });
        lanInputsBox.addView(createBtn, matchWrap(0, 0, 0, dp(16)));

        TextView methodTitle = text(getString(
                R.string.lan_method_title), 13, ink2());
        methodTitle.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        lanInputsBox.addView(methodTitle, matchWrap(dp(4), 0, 0, dp(8)));
        lanMethodBox = new LinearLayout(this);
        lanMethodBox.setOrientation(LinearLayout.VERTICAL);
        lanInputsBox.addView(lanMethodBox, matchWrap(0, 0, 0, dp(4)));

        // Failure recommendation banner (hidden until a method
        // fails; tapping it switches to the recommended method).
        lanSuggestText = text("", 13, amberText());
        lanSuggestText.setLineSpacing(0, 1.25f);
        lanInputsBox.addView(lanSuggestText,
                matchWrap(dp(4), dp(4), 0, dp(8)));
        lanSuggestBtn = bigButton("", false);
        lanSuggestBtn.setOnClickListener(v -> {
            if (lanSuggestedMethod != null) {
                selectLanMethod(lanSuggestedMethod);
                lanSuggestedMethod = null;
                refreshLanPanel();
            }
        });
        lanInputsBox.addView(lanSuggestBtn, matchWrap(0, 0, 0, dp(12)));

        lanMethodSections = new LinearLayout[
                QuickConnect.METHODS.length];
        for (int i = 0; i < lanMethodSections.length; i++) {
            LinearLayout section = new LinearLayout(this);
            section.setOrientation(LinearLayout.VERTICAL);
            lanMethodSections[i] = section;
            lanInputsBox.addView(section, matchWrap(0, 0, 0, 0));
        }

        // -- NSD auto-discover section
        LinearLayout nsdSection = lanMethodSection(
                QuickConnect.METHOD_NSD);
        lanDiscoverBtn = bigButton(
                getString(R.string.lan_discover), false);
        lanDiscoverBtn.setOnClickListener(v -> {
            if (lan.isDiscovering()) {
                lan.stopDiscovery();
            } else {
                saveLanNameFromInput();
                lanAttemptMethod = QuickConnect.METHOD_NSD;
                lanSuggestedMethod = null;
                lan.startDiscovery();
            }
            refreshLanPanel();
        });
        nsdSection.addView(lanDiscoverBtn, matchWrap(0, 0, 0, dp(16)));
        TextView discoveredTitle = text(
                getString(R.string.lan_discovered_title), 13, ink2());
        discoveredTitle.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        nsdSection.addView(discoveredTitle,
                matchWrap(dp(4), 0, 0, dp(8)));
        lanDiscoveredBox = new LinearLayout(this);
        lanDiscoveredBox.setOrientation(LinearLayout.VERTICAL);
        nsdSection.addView(lanDiscoveredBox, matchWrap(0, 0, 0, dp(8)));

        // -- Scan / pairing-link section. No QR library is bundled
        // (zero third-party dependencies): startQrScan() calls an
        // installed ZXing-compatible scanner when present, the
        // system camera can scan stardock:// QR codes straight
        // into the deep-link filter, and pasting the pairing link
        // always works.
        LinearLayout scanSection = lanMethodSection(
                QuickConnect.METHOD_SCAN);
        TextView scanNote = text(getString(R.string.lan_scan_note),
                13, ink2());
        scanNote.setLineSpacing(0, 1.25f);
        scanSection.addView(scanNote, matchWrap(dp(4), 0, 0, dp(12)));
        Button scanBtn = bigButton(getString(R.string.lan_scan_start),
                true);
        scanBtn.setOnClickListener(v -> startQrScan());
        scanSection.addView(scanBtn, matchWrap(0, 0, 0, dp(12)));
        lanScanPasteInput = glassInput(
                getString(R.string.lan_scan_paste_hint), false);
        lanScanPasteInput.setSingleLine(true);
        lanScanPasteInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        scanSection.addView(lanScanPasteInput,
                matchWrap(0, 0, 0, dp(8)));
        Button scanPasteBtn = bigButton(
                getString(R.string.lan_scan_paste_join), false);
        scanPasteBtn.setOnClickListener(v -> {
            QuickConnect.DeepLink link = QuickConnect
                    .parsePairingText(lanScanPasteInput.getText()
                            .toString());
            if (link == null) {
                Toast.makeText(this, R.string.lan_scan_invalid,
                        Toast.LENGTH_LONG).show();
                lanSuggestedMethod = QuickConnect.METHOD_MANUAL;
                refreshLanPanel();
                return;
            }
            confirmLanJoin(link.host, link.port, link.code,
                    link.room, QuickConnect.METHOD_SCAN,
                    link.secret);
        });
        scanSection.addView(scanPasteBtn, matchWrap(0, 0, 0, dp(8)));

        // -- Manual IP + pairing code section
        LinearLayout manualSection = lanMethodSection(
                QuickConnect.METHOD_MANUAL);
        TextView manualTitle = text(
                getString(R.string.lan_manual_title), 13, ink2());
        manualTitle.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        manualSection.addView(manualTitle, matchWrap(dp(4), dp(8), 0,
                dp(8)));
        lanManualAddrInput = glassInput(
                getString(R.string.lan_manual_addr_hint), false);
        lanManualAddrInput.setSingleLine(true);
        lanManualAddrInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        manualSection.addView(lanManualAddrInput,
                matchWrap(0, 0, 0, dp(8)));
        lanManualCodeInput = glassInput(
                getString(R.string.lan_manual_code_hint), false);
        lanManualCodeInput.setSingleLine(true);
        lanManualCodeInput.setInputType(
                InputType.TYPE_CLASS_NUMBER);
        manualSection.addView(lanManualCodeInput,
                matchWrap(0, 0, 0, dp(12)));
        Button manualJoinBtn = bigButton(
                getString(R.string.lan_join), false);
        manualJoinBtn.setOnClickListener(v -> {
            String[] hp = LanProtocol.parseHostPort(
                    lanManualAddrInput.getText().toString());
            String joinCode =
                    lanManualCodeInput.getText().toString().trim();
            if (hp == null || !LanProtocol.isValidCode(joinCode)) {
                Toast.makeText(this, R.string.lan_err_invalid,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            saveLanNameFromInput();
            lanAttemptMethod = QuickConnect.METHOD_MANUAL;
            lanSuggestedMethod = null;
            lan.join(hp[0], Integer.parseInt(hp[1]), joinCode, "");
        });
        manualSection.addView(manualJoinBtn, matchWrap(0, 0, 0, dp(8)));
        TextView manualNote = text(getString(
                R.string.lan_join_unverified), 12, amberText());
        manualNote.setLineSpacing(0, 1.25f);
        manualSection.addView(manualNote,
                matchWrap(dp(4), 0, 0, dp(8)));

        // -- Hotspot direct-connect guide
        LinearLayout hotspotSection = lanMethodSection(
                QuickConnect.METHOD_HOTSPOT);
        TextView hotspotSteps = text(getString(
                R.string.lan_hotspot_steps), 13, ink2());
        hotspotSteps.setLineSpacing(0, 1.3f);
        hotspotSection.addView(hotspotSteps,
                matchWrap(dp(4), 0, 0, dp(12)));
        Button hotspotSettingsBtn = bigButton(getString(
                R.string.lan_open_hotspot_settings), false);
        hotspotSettingsBtn.setOnClickListener(v -> openSystemSettings(
                "android.settings.TETHER_SETTINGS",
                Settings.ACTION_WIRELESS_SETTINGS));
        hotspotSection.addView(hotspotSettingsBtn,
                matchWrap(0, 0, 0, dp(8)));
        Button wifiSettingsBtn = bigButton(getString(
                R.string.lan_open_wifi_settings), false);
        wifiSettingsBtn.setOnClickListener(v -> openSystemSettings(
                Settings.ACTION_WIFI_SETTINGS,
                Settings.ACTION_WIRELESS_SETTINGS));
        hotspotSection.addView(wifiSettingsBtn,
                matchWrap(0, 0, 0, dp(8)));
        Button hotspotManualBtn = bigButton(getString(
                R.string.lan_hotspot_joined_manual), true);
        hotspotManualBtn.setOnClickListener(v ->
                selectLanMethod(QuickConnect.METHOD_MANUAL));
        hotspotSection.addView(hotspotManualBtn,
                matchWrap(0, 0, 0, dp(8)));

        // -- USB / file fallback
        LinearLayout usbSection = lanMethodSection(
                QuickConnect.METHOD_USB);
        TextView usbSteps = text(getString(R.string.lan_usb_steps),
                13, ink2());
        usbSteps.setLineSpacing(0, 1.3f);
        usbSection.addView(usbSteps, matchWrap(dp(4), 0, 0, dp(12)));
        Button usbImportBtn = bigButton(getString(
                R.string.lan_usb_import_file), true);
        usbImportBtn.setOnClickListener(v -> {
            if (lanDialog != null) lanDialog.dismiss();
            pickImportFile();
        });
        usbSection.addView(usbImportBtn, matchWrap(0, 0, 0, dp(8)));

        col.addView(lanInputsBox, matchWrap(0, 0, 0, 0));

        lanActionBox = new LinearLayout(this);
        lanActionBox.setOrientation(LinearLayout.VERTICAL);
        lanDisconnectBtn = bigButton(
                getString(R.string.lan_disconnect), false);
        lanDisconnectBtn.setTextColor(dangerText());
        lanDisconnectBtn.setOnClickListener(v -> {
            lan.disconnect();
            refreshLanPanel();
        });
        lanActionBox.addView(lanDisconnectBtn, matchWrap(0, 0, 0,
                dp(8)));
        col.addView(lanActionBox, matchWrap(0, 0, 0, 0));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        lanDialog = builder().setView(scroll)
                .setNegativeButton(R.string.lan_close, null)
                .create();
        setDialogDismissListener(lanDialog, d -> {
            lanDialog = null;
            // Panel closed while merely searching: stop the
            // multicast scan. An active room stays connected.
            if (lan != null
                    && lan.state() == LanManager.State.IDLE) {
                lan.stopDiscovery();
            }
        });
        showDialogSafely(lanDialog);
        refreshLanPanel();
    }

    private void refreshLanPanel() {
        if (lan == null || lanDialog == null
                || !lanDialog.isShowing()) {
            return;
        }
        LanManager.State state = lan.state();
        String status;
        switch (state) {
            case HOSTING:
                status = getString(R.string.lan_status_hosting);
                break;
            case JOINING:
                status = getString(R.string.lan_status_joining);
                break;
            case CONNECTED:
                status = getString(R.string.lan_status_connected);
                break;
            case RECONNECTING:
                status = getString(
                        R.string.lan_status_reconnecting);
                break;
            default:
                status = lan.isDiscovering()
                        ? getString(R.string.lan_status_discovering)
                        : getString(R.string.lan_status_idle);
                break;
        }
        if (!lan.room().isEmpty()
                && state != LanManager.State.IDLE) {
            status += "\n" + getString(R.string.lan_room, lan.room());
        }
        lanStatusText.setText(status);
        boolean hosting = state == LanManager.State.HOSTING;
        if (lanSecurityText != null) {
            String security;
            int securityColor = accentText();
            if (hosting) {
                int encPeers = lan.encryptedPeerCount();
                int plainPeers = lan.plaintextPeerCount();
                if (lan.encOnly()) {
                    security = getString(
                            R.string.lan_sec_host_enc_only,
                            encPeers);
                } else if (plainPeers > 0) {
                    security = getString(
                            R.string.lan_sec_host_mixed,
                            encPeers, plainPeers);
                    securityColor = amberText();
                } else {
                    security = getString(
                            R.string.lan_sec_host_waiting);
                }
            } else if (state == LanManager.State.CONNECTED
                    || state == LanManager.State.RECONNECTING
                    || state == LanManager.State.JOINING) {
                if (lan.sessionLegacy()) {
                    security = getString(
                            R.string.lan_sec_plaintext_v1);
                    securityColor = amberText();
                } else if (lan.sessionEncrypted()
                        && "qr".equals(lan.sessionAuth())) {
                    security = getString(
                            R.string.lan_sec_verified_qr);
                } else if (lan.sessionEncrypted()) {
                    security = getString(
                            R.string.lan_sec_enc_unverified);
                    securityColor = amberText();
                } else {
                    security = getString(
                            R.string.lan_sec_negotiating);
                }
            } else {
                security = getString(R.string.lan_sec_idle_hint);
                securityColor = ink2();
            }
            lanSecurityText.setText(security);
            lanSecurityText.setTextColor(securityColor);
        }
        if (lanEncOnlyCheck != null
                && lanEncOnlyCheck.isChecked() != lan.encOnly()) {
            lanEncOnlyCheck.setChecked(lan.encOnly());
        }
        lanCodeLabel.setVisibility(hosting ? View.VISIBLE : View.GONE);
        lanCodeText.setVisibility(hosting ? View.VISIBLE : View.GONE);
        if (hosting) lanCodeText.setText(lan.code());
        String address = hosting ? lan.localAddress() : null;
        lanAddressText.setVisibility(address == null
                ? View.GONE : View.VISIBLE);
        if (address != null) {
            lanAddressText.setText(getString(
                    R.string.lan_address, address));
        }
        // Pairing link (host side): only while hosting with a
        // reachable LAN address to put in it.
        String pairingLink = hosting ? lanPairingLink() : null;
        int pairingVis = pairingLink == null
                ? View.GONE : View.VISIBLE;
        lanPairingLabel.setVisibility(pairingVis);
        lanPairingLinkText.setVisibility(pairingVis);
        lanCopyLinkBtn.setVisibility(pairingVis);
        if (pairingLink != null) {
            lanPairingLinkText.setText(pairingLink);
        }

        // Members.
        List<LanManager.Peer> peers = lan.peers();
        lanPeersTitle.setVisibility(peers.isEmpty()
                ? View.GONE : View.VISIBLE);
        lanPeersTitle.setText(getString(R.string.lan_peers_title,
                peers.size()));
        lanPeersBox.removeAllViews();
        for (LanManager.Peer peer : peers) {
            String label = peer.name;
            if (lan.isHostPeer(peer.id)) {
                label += " · " + getString(R.string.lan_peer_host);
            }
            if (peer.id.equals(lan.selfId())) {
                label += " · " + getString(R.string.lan_peer_me);
            }
            if (peer.away) {
                label += " · " + getString(R.string.lan_peer_away);
            }
            if (!peer.id.equals(lan.selfId())) {
                if (peer.encrypted && "qr".equals(peer.auth)) {
                    label += " · " + getString(
                            R.string.lan_peer_verified_qr);
                } else if (peer.encrypted) {
                    label += " · " + getString(
                            R.string.lan_peer_enc_unverified);
                } else if (peer.legacy) {
                    label += " · " + getString(
                            R.string.lan_peer_plaintext_v1);
                } else {
                    label += " · " + getString(
                            R.string.lan_peer_plaintext);
                }
            }
            TextView row = text("●  " + label, 14, ink());
            row.setBackground(Glass.surface(glassSpec(14, false)));
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            lanPeersBox.addView(row, matchWrap(0, 0, 0, dp(6)));
        }

        boolean idle = state == LanManager.State.IDLE;
        lanInputsBox.setVisibility(idle ? View.VISIBLE : View.GONE);
        lanActionBox.setVisibility(idle ? View.GONE : View.VISIBLE);
        lanDisconnectBtn.setText(hosting
                ? R.string.lan_close_room : R.string.lan_disconnect);
        if (idle) {
            refreshLanMethodSelector();
            lanDiscoverBtn.setText(lan.isDiscovering()
                    ? R.string.lan_discover_stop
                    : R.string.lan_discover);
            lanDiscoveredBox.removeAllViews();
            List<LanManager.Discovered> rooms =
                    lan.discoveredRooms();
            if (rooms.isEmpty()) {
                TextView empty = text(
                        getString(R.string.lan_no_rooms), 13, ink2());
                empty.setLineSpacing(0, 1.25f);
                lanDiscoveredBox.addView(empty,
                        matchWrap(dp(4), 0, 0, dp(8)));
            }
            for (final LanManager.Discovered roomInfo : rooms) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(Glass.button(glassSpec(18, false),
                        darkMode ? Color.argb(80, 255, 255, 255)
                                : Color.argb(60, 60, 90, 180)));
                row.setElevation(dp(3));
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setClickable(true);
                row.setFocusable(true);
                TextView name = text(roomInfo.room, 15, ink());
                name.setTypeface(Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL));
                row.addView(name, matchWrap(0, 0, 0, dp(2)));
                String subText = roomInfo.address + ":"
                        + roomInfo.port;
                if (roomInfo.incompatible) {
                    subText += " · " + getString(
                            R.string.lan_room_needs_upgrade);
                } else if (!roomInfo.encCapable) {
                    subText += " · " + getString(
                            R.string.lan_room_legacy_v1);
                }
                TextView sub = text(subText,
                        13, roomInfo.incompatible
                                || !roomInfo.encCapable
                                ? amberText() : ink2());
                row.addView(sub, matchWrap(0, 0, 0, 0));
                row.setContentDescription(roomInfo.room + "，"
                        + subText);
                row.setOnClickListener(v -> {
                    if (roomInfo.incompatible) {
                        Toast.makeText(this,
                                R.string.lan_err_bad_version,
                                Toast.LENGTH_LONG).show();
                    } else {
                        promptLanCode(roomInfo);
                    }
                });
                installPressScale(row);
                lanDiscoveredBox.addView(row, matchWrap(0, 0, 0,
                        dp(8)));
            }
        }
    }

    private void promptLanCode(final LanManager.Discovered roomInfo) {
        EditText input = glassInput(
                getString(R.string.lan_code_input_hint), false);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        builder().setTitle(getString(R.string.lan_join_room,
                        roomInfo.room))
                .setMessage(getString(!roomInfo.encCapable
                        ? R.string.lan_join_plaintext_v1
                        : R.string.lan_join_unverified))
                .setView(padInput(input))
                .setPositiveButton(R.string.lan_join, (d, i) -> {
                    String joinCode =
                            input.getText().toString().trim();
                    if (!LanProtocol.isValidCode(joinCode)) {
                        Toast.makeText(this, R.string.lan_err_invalid,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    saveLanNameFromInput();
                    lanAttemptMethod = QuickConnect.METHOD_NSD;
                    lanSuggestedMethod = null;
                    lan.join(roomInfo.address, roomInfo.port,
                            joinCode, roomInfo.room);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------- 1.6.1 connection methods

    private String lastLanMethod() {
        return QuickConnect.normalizeMethod(
                prefString(KEY_LAN_METHOD, null));
    }

    private void rememberLanMethod(String method) {
        lanMethod = QuickConnect.normalizeMethod(method);
        prefs.edit().putString(KEY_LAN_METHOD, lanMethod).apply();
    }

    /** Open the LAN panel on a specific connection method. */
    private void openLanWithMethod(String method) {
        rememberLanMethod(method);
        if (lanDialog != null && lanDialog.isShowing()) {
            refreshLanPanel();
        } else {
            showLanPanel();
        }
    }

    private void selectLanMethod(String method) {
        rememberLanMethod(method);
        refreshLanPanel();
    }

    private LinearLayout lanMethodSection(String method) {
        for (int i = 0; i < QuickConnect.METHODS.length; i++) {
            if (QuickConnect.METHODS[i].equals(method)) {
                return lanMethodSections[i];
            }
        }
        return lanMethodSections[0];
    }

    private int lanMethodLabelRes(String method) {
        switch (QuickConnect.normalizeMethod(method)) {
            case QuickConnect.METHOD_SCAN:
                return R.string.lan_method_scan;
            case QuickConnect.METHOD_MANUAL:
                return R.string.lan_method_manual;
            case QuickConnect.METHOD_HOTSPOT:
                return R.string.lan_method_hotspot;
            case QuickConnect.METHOD_USB:
                return R.string.lan_method_usb;
            default:
                return R.string.lan_method_nsd;
        }
    }

    private int lanMethodDescRes(String method) {
        switch (QuickConnect.normalizeMethod(method)) {
            case QuickConnect.METHOD_SCAN:
                return R.string.lan_method_scan_desc;
            case QuickConnect.METHOD_MANUAL:
                return R.string.lan_method_manual_desc;
            case QuickConnect.METHOD_HOTSPOT:
                return R.string.lan_method_hotspot_desc;
            case QuickConnect.METHOD_USB:
                return R.string.lan_method_usb_desc;
            default:
                return R.string.lan_method_nsd_desc;
        }
    }

    /**
     * Rebuild the method selector rows + show only the selected
     * method's detail section + the failure-recommendation banner.
     * Called from refreshLanPanel() while idle.
     */
    private void refreshLanMethodSelector() {
        if (lanMethodBox == null || lanMethodSections == null) return;
        lanMethodBox.removeAllViews();
        for (final String method : QuickConnect.METHODS) {
            boolean selected = method.equals(lanMethod);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Glass.button(
                    glassSpec(18, selected),
                    darkMode ? Color.argb(80, 255, 255, 255)
                            : Color.argb(60, 60, 90, 180)));
            row.setElevation(dp(3));
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setMinimumHeight(dp(56));
            row.setClickable(true);
            row.setFocusable(true);
            String label = getString(lanMethodLabelRes(method));
            String desc = getString(lanMethodDescRes(method));
            boolean lastUsed = method.equals(lanMethodAtOpen);
            row.setContentDescription(label
                    + (lastUsed ? "，" + getString(
                            R.string.lan_method_last) : "")
                    + "，" + desc);
            TextView glyph = text(selected ? "●" : "○", 16,
                    selected ? accentText() : ink2());
            glyph.setGravity(Gravity.CENTER);
            glyph.setImportantForAccessibility(
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(glyph, new LinearLayout.LayoutParams(
                    dp(28), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView title = text(label + (lastUsed
                    ? "  ·  " + getString(R.string.lan_method_last)
                    : ""), 15, selected ? accentText() : ink());
            title.setTypeface(Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL));
            texts.addView(title, matchWrap(0, 0, 0, dp(2)));
            TextView sub = text(desc, 13, ink2());
            sub.setMaxLines(2);
            texts.addView(sub, matchWrap(0, 0, 0, 0));
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> selectLanMethod(method));
            installPressScale(row);
            lanMethodBox.addView(row, matchWrap(0, 0, 0, dp(8)));
        }
        for (int i = 0; i < QuickConnect.METHODS.length; i++) {
            lanMethodSections[i].setVisibility(
                    QuickConnect.METHODS[i].equals(lanMethod)
                            ? View.VISIBLE : View.GONE);
        }
        boolean suggest = lanSuggestedMethod != null
                && !lanSuggestedMethod.equals(lanMethod);
        lanSuggestText.setVisibility(suggest
                ? View.VISIBLE : View.GONE);
        lanSuggestBtn.setVisibility(suggest
                ? View.VISIBLE : View.GONE);
        if (suggest) {
            String label = getString(
                    lanMethodLabelRes(lanSuggestedMethod));
            lanSuggestText.setText(getString(
                    R.string.lan_method_recommended, label));
            lanSuggestBtn.setText(getString(
                    R.string.lan_try_method, label));
        }
    }

    /**
     * Scan-to-connect without a bundled QR library (zero
     * third-party dependencies): call an installed
     * ZXing-compatible scanner app when one exists. Otherwise
     * say so plainly — the system camera scanning a stardock://
     * QR code, pasting the pairing link, and manual IP all remain
     * available, and the panel recommends manual next.
     */
    private void startQrScan() {
        if (!pkgAllows(PackageManifest.PERM_LAN)) {
            denyPkgPermission(PackageManifest.PERM_LAN);
            return;
        }
        rememberLanMethod(QuickConnect.METHOD_SCAN);
        lanAttemptMethod = QuickConnect.METHOD_SCAN;
        Intent scan = new Intent(
                "com.google.zxing.client.android.SCAN");
        scan.putExtra("SCAN_MODE", "QR_CODE_MODE");
        try {
            startActivityForResult(scan, REQ_QR_SCAN);
            log("qr scan via installed scanner app");
        } catch (Exception e) {
            log("qr scan unavailable: no scanner app");
            Toast.makeText(this, R.string.lan_scan_unavailable,
                    Toast.LENGTH_LONG).show();
            lanSuggestedMethod = QuickConnect.METHOD_MANUAL;
            refreshLanPanel();
        }
    }

    /** stardock://join?… link for the room this phone hosts. */
    private String lanPairingLink() {
        if (lan == null) return null;
        String address = lan.localAddress();
        if (address == null) return null;
        String[] hp = LanProtocol.parseHostPort(address);
        if (hp == null) return null;
        return QuickConnect.buildJoinLink(hp[0],
                Integer.parseInt(hp[1]), lan.code(), lan.room(),
                lan.roomSecretB64());
    }

    private void copyLanPairingLink() {
        String link = lanPairingLink();
        if (link == null) return;
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) throw new IllegalStateException(
                    "no clipboard service");
            cm.setPrimaryClip(ClipData.newPlainText(
                    "StarDock pairing link", link));
            Toast.makeText(this, R.string.lan_pairing_link_copied,
                    Toast.LENGTH_SHORT).show();
            log("lan pairing link copied");
        } catch (Exception e) {
            Toast.makeText(this, R.string.link_copy_failed,
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** Hotspot/Wi-Fi guide buttons: system settings, with a
     *  fallback action for OEM ROMs that hide the first one. */
    private void openSystemSettings(String action, String fallback) {
        try {
            startActivity(new Intent(action));
            return;
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(fallback));
        } catch (Exception e) {
            Toast.makeText(this, R.string.lan_settings_open_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    // --------------------------------------------------- injected script

    private String starDockApiJs;

    private void injectShellScript(WebView view) {
        if (view == null) return;
        BridgeGuard.Session session = bridgeSession;
        boolean local = isLiveSession(session);
        try {
            if (!local) {
                // Remote top page: no StarDock API, no bridge
                // polyfills, no token. Viewport/safe-area only;
                // the page keeps its native web APIs.
                view.evaluateJavascript(REMOTE_JS, null);
                pushSafeAreaToPage(true);
                return;
            }
            if (starDockApiJs == null) {
                try (java.io.InputStream in = getAssets()
                        .open("stardock-api.js")) {
                    java.io.ByteArrayOutputStream out =
                            new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    starDockApiJs = out.toString("UTF-8");
                } catch (Throwable e) {
                    starDockApiJs = "";
                }
            }
            if (!starDockApiJs.isEmpty()) {
                view.evaluateJavascript(starDockApiJs, null);
            }
            // The capability token exists only inside the
            // injected closure of this main-frame document.
            view.evaluateJavascript(INJECTED_JS.replace(
                    "__SD_BRIDGE_TOKEN__",
                    org.json.JSONObject.quote(
                            session.injectionToken())), null);
            pushStarDockPermissions(view);
        } catch (Throwable ignored) {
        }
        // Page (re)loaded while in a LAN room: tell it right away.
        if (local && lan != null && lan.isActive()) {
            pushLanStateToPage();
        }
        // Exact native safe-area vars on top of the env() fallback.
        pushSafeAreaToPage(true);
    }

    /** Bridge-free script for remote top pages: viewport and
     *  safe-area variables only, no shellBridge references. */
    private static final String REMOTE_JS =
            "(function(){"
            + "if(location.origin==='https://app.htmlshell.local')return;"
            + "if(window.__shellInjected)return;"
            + "window.__shellInjected=true;"
            + "function viewport(){try{var m=document.querySelector('meta[name=\"viewport\"]');"
            + "if(!m&&document.head){m=document.createElement('meta');m.name='viewport';"
            + "m.content='width=device-width, initial-scale=1, viewport-fit=cover';"
            + "document.head.appendChild(m);}"
            + "else if(m&&m.content.indexOf('viewport-fit')<0){"
            + "m.content=m.content+', viewport-fit=cover';}}catch(e){}}"
            + "viewport();"
            + "try{document.addEventListener('DOMContentLoaded',viewport);}catch(e){}"
            + "try{if(!document.getElementById('stardock-safe-vars')){"
            + "var st=document.createElement('style');st.id='stardock-safe-vars';st.textContent="
            + "':root{--shell-safe-top:env(safe-area-inset-top,0px);--shell-safe-bottom:env(safe-area-inset-bottom,0px);"
            + "--shell-safe-left:env(safe-area-inset-left,0px);--shell-safe-right:env(safe-area-inset-right,0px);"
            + "--stardock-safe-top:env(safe-area-inset-top,0px);--stardock-safe-bottom:env(safe-area-inset-bottom,0px);"
            + "--stardock-safe-left:env(safe-area-inset-left,0px);--stardock-safe-right:env(safe-area-inset-right,0px);}';"
            + "(document.head||document.documentElement).appendChild(st);}}catch(e){}"
            + "})();";

    /**
     * Injected polyfills aligned with iOS injectedScript (viewport
     * fallback, safe-area vars, share/clipboard/print, theme-color,
     * blob/data/local download interception) plus the compatibility
     * feature guards (SW/Notification/vibrate silent degradation).
     * Every block is try/caught; runs in the main frame of the
     * local origin only, with the session capability token in
     * this closure (never on window), so sub-frames and remote
     * pages — which can see the shellBridge object but not this
     * closure — cannot call it. Native side: ShellBridge.
     */
    private static final String INJECTED_JS =
            "(function(){"
            + "if(location.origin!=='https://app.htmlshell.local')return;"
            + "var __sdTok=__SD_BRIDGE_TOKEN__;"
            + "if(window.__shellInjected){"
            + "if(window.__sdTokSetter)window.__sdTokSetter(__sdTok);return;}"
            + "window.__shellInjected=true;"
            + "window.__sdTokSetter=function(t){__sdTok=t;};"
            + "function bridge(){return window.shellBridge;}"
            + "var sdSeq=0;window.__sdCb={};"
            + "function sdCall(action,payload){return new Promise(function(res){"
            + "var id=++sdSeq;window.__sdCb[id]=res;"
            + "try{bridge().sdCall(__sdTok,action,JSON.stringify(payload||{}),id);}"
            + "catch(e){delete window.__sdCb[id];res(false);}"
            + "setTimeout(function(){if(window.__sdCb[id]){delete window.__sdCb[id];res(false);}},300000);});}"
            + "window.__sdReply=function(id,json){var cb=window.__sdCb[id];"
            + "if(!cb)return;delete window.__sdCb[id];"
            + "try{cb(JSON.parse(json));}catch(e){cb(false);}};"
            + "function authorizePerm(perm){return sdCall('authorize',{perm:perm}).then(function(r){return !!r;});}"
            + "function viewport(){try{var m=document.querySelector('meta[name=\"viewport\"]');"
            + "if(!m&&document.head){m=document.createElement('meta');m.name='viewport';"
            + "m.content='width=device-width, initial-scale=1, viewport-fit=cover';"
            + "document.head.appendChild(m);}"
            + "else if(m&&m.content.indexOf('viewport-fit')<0){"
            + "m.content=m.content+', viewport-fit=cover';}}catch(e){}}"
            + "viewport();"
            + "try{document.addEventListener('DOMContentLoaded',viewport);}catch(e){}"
            + "try{if(!document.getElementById('stardock-safe-vars')){"
            + "var st=document.createElement('style');st.id='stardock-safe-vars';st.textContent="
            + "':root{--shell-safe-top:env(safe-area-inset-top,0px);--shell-safe-bottom:env(safe-area-inset-bottom,0px);"
            + "--shell-safe-left:env(safe-area-inset-left,0px);--shell-safe-right:env(safe-area-inset-right,0px);"
            + "--stardock-safe-top:env(safe-area-inset-top,0px);--stardock-safe-bottom:env(safe-area-inset-bottom,0px);"
            + "--stardock-safe-left:env(safe-area-inset-left,0px);--stardock-safe-right:env(safe-area-inset-right,0px);}';"
            + "(document.head||document.documentElement).appendChild(st);}}catch(e){}"
            + "try{if(!navigator.share){navigator.share=function(d){d=d||{};"
            + "bridge().share(__sdTok,d.title||document.title||'',d.text||'',d.url||location.href);"
            + "return Promise.resolve();};}}catch(e){}"
            + "try{if(true){/* bridge clipboard always: native readText rejects in WebView */"
            + "var clip={writeText:function(t){return authorizePerm('clipboard').then(function(ok){"
            + "if(!ok)throw new Error('denied');bridge().clipboardWrite(__sdTok,String(t));});},"
            + "readText:function(){return new Promise(function(res,rej){"
            + "window.__shellClipResolve=res;window.__shellClipReject=rej;"
            + "bridge().clipboardRead(__sdTok);"
            + "setTimeout(function(){if(window.__shellClipReject){"
            + "window.__shellClipReject(new Error('clipboard timeout'));"
            + "window.__shellClipResolve=null;window.__shellClipReject=null;}},15000);});}};"
            + "try{Object.defineProperty(navigator,'clipboard',{value:clip,configurable:true});}"
            + "catch(e){navigator.clipboard=clip;}}}catch(e){}"
            + "try{window.print=function(){bridge().printPage(__sdTok);};}catch(e){}"
            + "function theme(){try{var meta=document.querySelector('meta[name=\"theme-color\"]');"
            + "if(meta&&meta.content)bridge().themeColor(__sdTok,meta.content);}catch(e){}}"
            + "try{if(document.readyState==='complete')theme();"
            + "else window.addEventListener('load',function(){theme();setTimeout(theme,800);});}catch(e){}"
            // blob:/data: download links -> chunked native save
            + "try{document.addEventListener('click',function(e){"
            + "var a=e.target&&e.target.closest?e.target.closest('a[download]'):null;"
            + "if(!a||!a.href)return;"
            + "var href=a.href;"
            + "if(href.indexOf('blob:')===0||href.indexOf('data:')===0){"
            + "e.preventDefault();"
            + "authorizePerm('downloads').then(function(ok){if(!ok)return;"
            + "return fetch(href).then(function(r){return r.blob();}).then(function(b){"
            + "if(b.size>50*1024*1024){bridge().downloadTooBig(__sdTok);return;}"
            + "var name=a.download||'download';"
            + "var dlToken=bridge().downloadBegin(__sdTok,name,b.type||'application/octet-stream',b.size);"
            + "if(!dlToken)return;"
            + "return b.arrayBuffer().then(function(buf){"
            + "var bytes=new Uint8Array(buf);var CH=32766;"
            + "for(var i=0;i<bytes.length;i+=CH){"
            + "var slice=bytes.subarray(i,Math.min(i+CH,bytes.length));"
            + "var bin='';for(var j=0;j<slice.length;j++)bin+=String.fromCharCode(slice[j]);"
            + "if(!bridge().downloadChunk(__sdTok,dlToken,btoa(bin))){"
            + "bridge().downloadCancel(__sdTok,dlToken);return;}}"
            + "bridge().downloadEnd(__sdTok,dlToken);});"
            + "});}).catch(function(){});"
            + "}else{try{var u=new URL(href);"
            + "if(u.host==='app.htmlshell.local'){"
            + "e.preventDefault();"
            + "var dlName=a.download||u.pathname.split('/').pop()||'download';"
            + "var dlPath=decodeURIComponent(u.pathname);"
            + "authorizePerm('downloads').then(function(ok){if(ok)"
            + "bridge().downloadLocal(__sdTok,dlPath,dlName);});"
            + "}}catch(err){}}"
            + "},true);}catch(e){}"
            // feature guards: silent degradation, never break the page
            + "try{if('serviceWorker' in navigator){"
            + "var register=navigator.serviceWorker.register.bind(navigator.serviceWorker);"
            + "navigator.serviceWorker.register=function(){"
            + "return register.apply(null,arguments).catch(function(){return {scope:location.href,active:null,installing:null,waiting:null,update:function(){return Promise.resolve();},unregister:function(){return Promise.resolve(true);},addEventListener:function(){},removeEventListener:function(){}};});};"
            + "try{var __sdReady=navigator.serviceWorker.ready;"
            + "Object.defineProperty(navigator.serviceWorker,'ready',{get:function(){"
            + "return Promise.race([__sdReady,new Promise(function(res){"
            + "setTimeout(function(){res({scope:location.href,active:null,installing:null,waiting:null,update:function(){return Promise.resolve();},unregister:function(){return Promise.resolve(true);},addEventListener:function(){},removeEventListener:function(){}});},3000);})]);}});}catch(e){}"
            + "}}catch(e){}"
            + "try{if(!('Notification' in window)){"
            + "window.Notification=function(){};"
            + "window.Notification.permission='denied';"
            + "window.Notification.requestPermission=function(){return Promise.resolve('denied');};}}catch(e){}"
            + "try{if(navigator.vibrate){var vibrate=navigator.vibrate.bind(navigator);"
            + "navigator.vibrate=function(p){try{return vibrate(p);}catch(e){return false;}};}}catch(e){}"
            // Content capability API v2: window.StarDock from the
            // shared layer (assets/stardock-api.js, same file on
            // iOS/desktop/PWA) + this host adapter. Native actions
            // go through bridge.sdCall with async __sdCb replies;
            // haptics/vibrate/keepAwake/device/share/openExternal
            // keep their synchronous native paths.
            + "try{if(!window.StarDock&&window.StarDockAPI){"
            + "var sdVersion='';try{sdVersion=String(bridge().appVersion(__sdTok)||'');}catch(e){}"
            + "window.StarDock=window.StarDockAPI.createStarDock({"
            + "platform:'android',appVersion:sdVersion,env:window,"
            + "permissions:null,"
            + "hostCaps:{haptics:true,vibrate:true,keepAwake:true,share:true,"
            + "openExternal:true,notifications:true,secureStore:true,shortcut:true,"
            + "files:true,photos:true,camera:true,location:true,clipboard:true,"
            + "bluetooth:true,nfc:true,lan:true,backgroundSync:true,widget:true,permissionState:true},"
            + "call:function(action,payload){"
            + "if(action==='keepAwake'){try{return Promise.resolve(!!bridge().keepAwake(__sdTok,!!payload.on));}catch(e){return Promise.resolve(false);}}"
            + "if(action==='share'){try{bridge().share(__sdTok,payload.title||'',payload.text||'',payload.url||'');return Promise.resolve(true);}catch(e){return Promise.resolve(false);}}"
            + "if(action==='openExternal'){try{return Promise.resolve(!!bridge().openExternal(__sdTok,String(payload.url||'')));}catch(e){return Promise.resolve(false);}}"
            + "return sdCall(action,payload);},"
            + "authorize:function(perm){return authorizePerm(perm);},"
            + "syncHaptics:function(style){try{return !!bridge().haptics(__sdTok,String(style||'light'));}catch(e){return false;}},"
            + "syncVibrate:function(p){try{var a=Array.isArray(p)?p:[p];"
            + "var csv=a.map(function(v){return Math.max(0,Math.round(Number(v)||0));}).join(',');"
            + "return !!bridge().vibrate(__sdTok,csv);}catch(e){return false;}},"
            + "deviceInfo:function(){try{return JSON.parse(bridge().deviceInfo(__sdTok));}catch(e){return null;}}"
            + "});"
            + "window.addEventListener('pagehide',function(){try{bridge().keepAwake(__sdTok,false);}catch(e){}});"
            + "}}catch(e){}"
            + "try{if(!navigator.canShare){navigator.canShare=function(d){return !!(d&&(d.title||d.text||d.url));};}}catch(e){}"
            + "try{if(navigator.clipboard&&!navigator.clipboard.write){navigator.clipboard.write=function(items){try{var it=items&&items[0];if(it&&it.getType)return it.getType('text/plain').then(function(b){return b.text();}).then(function(t){return navigator.clipboard.writeText(t);});}catch(e){}return Promise.reject(new Error('unsupported'));};"
            + "navigator.clipboard.read=function(){return navigator.clipboard.readText().then(function(t){return[{types:['text/plain'],getType:function(){return Promise.resolve(new Blob([t],{type:'text/plain'}));}}];});};}}catch(e){}"
            + "try{if(!navigator.vibrate){navigator.vibrate=function(p){return window.StarDock?window.StarDock.vibrate(p):false;};}}catch(e){}"
            + "try{if(!navigator.wakeLock){navigator.wakeLock={request:function(type){if(type&&type!=='screen')return Promise.reject(new Error('unsupported'));return Promise.resolve(window.StarDock?window.StarDock.keepAwake(true):false).then(function(ok){if(!ok)throw new Error('denied');var cbs=[];var sentinel={type:'screen',released:false,release:function(){if(!sentinel.released){sentinel.released=true;if(window.StarDock)window.StarDock.keepAwake(false);cbs.forEach(function(cb){try{cb();}catch(e){}});}return Promise.resolve();},addEventListener:function(n,cb){if(n==='release')cbs.push(cb);},removeEventListener:function(n,cb){var i=cbs.indexOf(cb);if(i>=0)cbs.splice(i,1);}};return sentinel;});}};}}catch(e){}"
            // window.open/_blank: no popup windows in shell; external
            // http(s) goes to system browser, local stays in-page.
            + "try{var __sdOpen=window.open;window.open=function(u){try{var url=u?new URL(u,location.href):null;"
            + "if(url&&/^https?:$/.test(url.protocol)&&url.host!=='app.htmlshell.local'){bridge().openExternal(__sdTok,url.href);return null;}"
            + "if(url){location.href=url.href;return window;}}catch(e){}return null;};"
            + "document.addEventListener('click',function(e){var a=e.target&&e.target.closest?e.target.closest('a[target=\"_blank\"]'):null;"
            + "if(!a||!a.href)return;try{var u=new URL(a.href);"
            + "if(/^https?:$/.test(u.protocol)&&u.host!=='app.htmlshell.local'){e.preventDefault();bridge().openExternal(__sdTok,u.href);}}catch(err){}},true);}catch(e){}"
            // Experimental LAN multiplayer: window.StarDockLAN,
            // standard dialect (same shape on every platform):
            //   state() -> {connected, role:'host'|'peer'|'none',
            //     room, selfId, peerCount, ...legacy fields}
            //   peers() -> [{id, name, host, self, away}]
            //   send(data[, to]) / broadcast(data) -> boolean;
            //     refusal also fires a kind:'error' event
            //   onMessage(cb) -> unsubscribe fn; cb receives only
            //     application messages {data, from, fromName?, to?}
            //   onSync(cb) -> unsubscribe fn; host page is asked
            //     to push a snapshot when a member joins/resumes
            //   window 'stardock-lan' CustomEvent, detail.kind in
            //     message/peers/state/error/sync (detail.t kept
            //     for compatibility with older pages).
            + "try{var lanCbs=window.__sdLanCbs||(window.__sdLanCbs=[]);"
            + "var lanSyncCbs=window.__sdLanSyncCbs||(window.__sdLanSyncCbs=[]);"
            + "function lanFire(d){window.dispatchEvent(new CustomEvent('stardock-lan',{detail:d}));}"
            + "function lanErr(code){lanFire({kind:'error',t:'error',code:code,error:code});}"
            + "window.__sdLanDispatch=function(s){try{var m=JSON.parse(s);var d=null;"
            + "if(m.t==='msg'){var p={data:m.data,from:m.from};"
            + "if(m.fromName!==undefined)p.fromName=m.fromName;"
            + "if(m.to!==undefined)p.to=m.to;"
            + "if(m.seq!==undefined)p.seq=m.seq;"
            + "d={kind:'message',t:'msg',data:p.data,from:p.from};"
            + "if(p.fromName!==undefined)d.fromName=p.fromName;"
            + "if(p.to!==undefined)d.to=p.to;"
            + "if(p.seq!==undefined)d.seq=p.seq;"
            + "var cbs=lanCbs.slice();"
            + "for(var i=0;i<cbs.length;i++){try{cbs[i](p);}catch(e){}}}"
            + "else if(m.t==='peers'){d={kind:'peers',t:'peers',peers:m.peers||[]};}"
            + "else if(m.t==='state'){d={kind:'state',t:'state'};"
            + "for(var k in m){if(k!=='t')d[k]=m[k];}}"
            + "else if(m.t==='error'){var c=m.code||'error';"
            + "d={kind:'error',t:'error',code:c,error:c};}"
            + "else if(m.t==='need_snapshot'){d={kind:'need_snapshot',"
            + "t:'need_snapshot',seq:m.seq};}"
            + "else if(m.t==='sync'){d={kind:'sync',t:'sync',peer:m.peer,"
            + "peers:m.peers||[],resumed:!!m.resumed};"
            + "var scbs=lanSyncCbs.slice();"
            + "for(var j=0;j<scbs.length;j++){try{scbs[j](d);}catch(e){}}}"
            + "else{return;}"
            + "lanFire(d);}catch(e){}};"
            + "if(!window.StarDockLAN){window.StarDockLAN={available:true,"
            + "send:function(data,to){var s;"
            + "try{s=JSON.stringify(data===undefined?null:data);}"
            + "catch(e){lanErr('not_serializable');return false;}"
            + "if(s===undefined){lanErr('not_serializable');return false;}"
            + "var bytes;try{bytes=new TextEncoder().encode(s).length;}"
            + "catch(e){bytes=unescape(encodeURIComponent(s)).length;}"
            + "if(bytes>2097152){lanErr('message_too_large');return false;}"
            + "try{var ok=!!bridge().lanSend(__sdTok,s,to?String(to):'');"
            + "if(!ok){var code='send_failed';"
            + "try{code=bridge().lanSendError(__sdTok)||code;}catch(e){}"
            + "lanErr(code);}return ok;}"
            + "catch(e){lanErr('send_failed');return false;}},"
            + "broadcast:function(data){return window.StarDockLAN.send(data);},"
            + "onMessage:function(cb){if(typeof cb!=='function')"
            + "return function(){};lanCbs.push(cb);"
            + "return function(){var i=lanCbs.indexOf(cb);"
            + "if(i>=0)lanCbs.splice(i,1);};},"
            + "onSync:function(cb){if(typeof cb!=='function')"
            + "return function(){};lanSyncCbs.push(cb);"
            + "return function(){var i=lanSyncCbs.indexOf(cb);"
            + "if(i>=0)lanSyncCbs.splice(i,1);};},"
            + "peers:function(){try{return JSON.parse(bridge().lanPeers(__sdTok));}catch(e){return[];}},"
            + "state:function(){try{return JSON.parse(bridge().lanState(__sdTok));}"
            + "catch(e){return{connected:false,role:'none',room:'',"
            + "selfId:'',peerCount:0,state:'idle',id:'',peers:0};}}"
            + "};}}catch(e){}"
            + "})();";


    // -------------------------------------------------------------- helpers

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private TextView text(String s, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        return tv;
    }

    private LinearLayout.LayoutParams matchWrap(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    // --------------------------------------------------- design system 1.2
    // Deep navy #0A0F24 -> #16204A (dark) / mist #F4F7FF -> #E8EEFC
    // (light); cream #FFE9A8 primary accent, mint #7FE7C4 secondary.
    // Pure cream/mint are fills (navy text on top) or dark-mode text;
    // on light glass, accent text uses darkened variants so contrast
    // and readability are never sacrificed for the glass look.

    private int cream() { return Color.rgb(255, 233, 168); }
    private int mint() { return Color.rgb(127, 231, 196); }
    private int ink() {
        return darkMode ? Color.rgb(245, 247, 255) : Color.rgb(27, 36, 71);
    }
    private int ink2() {
        // Dark: rgba(245,247,255,.62). Light: solid #5A6585 (spec 7 —
        // the .62-alpha version only reaches 4.32:1 on mist, fails AA).
        return darkMode ? Color.argb(158, 245, 247, 255)
                : Color.rgb(90, 101, 133);
    }
    private int accentText() {
        return darkMode ? mint() : Color.rgb(11, 122, 92);
    }
    private int amberText() {
        return darkMode ? cream() : Color.rgb(138, 109, 0);
    }
    private int dangerText() {
        return darkMode ? Color.rgb(255, 107, 107) : Color.rgb(217, 45, 32);
    }

    /** Standard glass surface spec for cards/rows in the current mode. */
    private Glass.Spec glassSpec(int radiusDp, boolean strong) {
        // Rim width is 1dp everywhere (spec 3.3), density-converted
        // here and at every direct Glass.Spec call site.
        return strong ? Glass.strong(dp(radiusDp), dp(1), darkMode)
                : Glass.soft(dp(radiusDp), dp(1), darkMode);
    }

    /**
     * Every dialog in the app is built here, so this is the single
     * place that gives dialogs the five-stop mirror-rim glass
     * (Glass.dialog, 1.2.1): create() swaps the window background
     * from the dialog_bg.xml fallback (three-stop gradient rim --
     * XML shapes cannot express five stops) to the exact spec rim.
     * Call sites keep the plain Builder API; show() routes through
     * create() so no dialog can slip past with the fallback.
     */
    /** In-app curated catalog: bundled catalog.html in a dialog
     *  WebView; import taps (stardock://import) route into the
     *  confirm-first deep-link import flow. */
    private void showCatalog() {
        WebView wv = new WebView(this);
        wv.getSettings().setJavaScriptEnabled(true);
        wv.getSettings().setDomStorageEnabled(true);
        final AlertDialog[] holder = new AlertDialog[1];
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest req) {
                String u = String.valueOf(req.getUrl());
                if (u.startsWith("stardock://sharecard")) {
                    // Curated share card: handled in place, the
                    // catalog dialog stays open behind the share
                    // sheet. Only reachable from the bundled
                    // catalog page, not from external deep links.
                    shareCatalogCard(req.getUrl());
                    return true;
                }
                if (u.startsWith("stardock://")) {
                    if (holder[0] != null) holder[0].dismiss();
                    handleDeepLinkText(u);
                    return true;
                }
                if (u.startsWith("https://") || u.startsWith("http://")) {
                    // 官方链接（主仓库/精选仓库/安装页/镜像）走
                    // 系统浏览器，不在目录页内嵌打开顶掉目录。
                    openExternalUrl(u);
                    return true;
                }
                return false;
            }
        });
        wv.loadUrl("file:///android_asset/catalog.html");
        holder[0] = builder()
                .setTitle(R.string.catalog_title)
                .setView(wv)
                .setPositiveButton(R.string.catalog_close, null)
                .create();
        holder[0].show();
        if (holder[0].getWindow() != null) {
            holder[0].getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics()
                            .heightPixels * 0.92));
        }
    }

    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(this, R.style.StarDockDialog) {
            /** Caller's builder-level dismiss listener, captured
             *  so create() can chain it after unregistering the
             *  dialog from openDialogs instead of letting it
             *  overwrite (or be overwritten by) that step. */
            private DialogInterface.OnDismissListener
                    userDismissListener;

            @Override
            public AlertDialog.Builder setOnDismissListener(
                    DialogInterface.OnDismissListener listener) {
                userDismissListener = listener;
                return this;
            }

            @Override
            public AlertDialog create() {
                AlertDialog dialog = super.create();
                openDialogs.add(dialog);
                // Unregister on dismiss (round-2 audit R1: the
                // registry only ever grew). A caller that needs
                // its own listener after create() must go through
                // setDialogDismissListener, which re-chains this.
                setDialogDismissListener(dialog,
                        userDismissListener);
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setBackgroundDrawable(
                            Glass.surface(Glass.dialog(
                                    dp(24), dp(1), darkMode)));
                }
                return dialog;
            }

            @Override
            public AlertDialog show() {
                AlertDialog dialog = create();
                showDialogSafely(dialog);
                return dialog;
            }
        };
    }

    /** True unless the user turned animations off system-wide. */
    private boolean animationsEnabled() {
        long now = System.currentTimeMillis();
        if (animationsCached != null
                && now - animationsCachedAt < 5000) {
            return animationsCached;
        }
        boolean enabled;
        try {
            enabled = ValueAnimator.areAnimatorsEnabled()
                    && Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        } catch (Exception e) {
            enabled = true;
        }
        animationsCached = enabled;
        animationsCachedAt = now;
        return enabled;
    }

    /**
     * Press feedback: scale to 0.96 while held (glass compressing),
     * elastic release. Does not consume the touch, so clicks, ripples
     * and pressed states behave exactly as before.
     */
    @SuppressWarnings("ClickableViewAccessibility")
    private void installPressScale(final View v) {
        v.setOnTouchListener((view, e) -> {
            if (!view.isEnabled()) return false;
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                haptic(view, HapticFeedbackConstants.CLOCK_TICK);
                if (animationsEnabled()) {
                    view.animate().cancel();
                    view.animate().scaleX(0.96f).scaleY(0.96f)
                            .setDuration(110)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }
            } else if (e.getAction() == MotionEvent.ACTION_UP
                    || e.getAction() == MotionEvent.ACTION_CANCEL) {
                if (animationsEnabled()) {
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(260)
                            .setInterpolator(new OvershootInterpolator(2.4f))
                            .start();
                } else {
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                }
            }
            return false;
        });
    }

    private Button bigButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setAllCaps(false);
        b.setMinHeight(dp(56));
        styleBigButton(b, primary);
        installPressScale(b);
        return b;
    }

    private void styleBigButton(Button b, boolean primary) {
        if (primary) {
            // Cream glass: cream fill gradient, navy text (contrast),
            // white rim + gloss so it still reads as glass, not paint.
            b.setTextColor(Color.rgb(35, 26, 5));
            b.setBackground(Glass.button(new Glass.Spec(dp(18), dp(1),
                    new int[]{Color.rgb(255, 243, 196), cream(),
                            Color.rgb(255, 216, 115)},
                    new float[]{0f, 0.55f, 1f},
                    Glass.rimStops(darkMode), Glass.rimPositions())
                    .gloss(120, 30),
                    Color.argb(70, 120, 90, 0)));
            b.setElevation(dp(8));
        } else {
            b.setTextColor(ink());
            b.setBackground(Glass.button(glassSpec(18, false),
                    darkMode ? Color.argb(80, 255, 255, 255)
                            : Color.argb(60, 60, 90, 180)));
            b.setElevation(dp(4));
        }
    }

    // ------------------------------------------------------ glass sheets

    private static final class SheetItem {
        final String glyph;
        final String title;
        final String subtitle;
        final boolean danger;
        final Runnable action;
        /** Package icon (1.6); replaces the glyph when set. */
        Bitmap icon;
        /** Small trailing badge, e.g. the LAN 联机 mark (1.6). */
        String badge;

        SheetItem(String glyph, String title, String subtitle,
                  boolean danger, Runnable action) {
            this.glyph = glyph;
            this.title = title;
            this.subtitle = subtitle;
            this.danger = danger;
            this.action = action;
        }
    }

    private LinearLayout sheetColumn() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(20), dp(20), dp(8));
        return col;
    }

    /**
     * Glass list sheet used for import / profiles / settings: 20sp
     * title, optional 13sp subtitle, 18dp-radius glass rows with glyph,
     * 15sp title and 13sp description. Row taps dismiss then run the
     * exact same actions the old AlertDialog item lists ran.
     */
    private void showSheet(String title, String subtitle,
                           SheetItem... items) {
        showSheet(null, title, subtitle, items);
    }

    private void showSheet(Runnable onDismiss, String title,
                           String subtitle, SheetItem... items) {
        LinearLayout col = sheetColumn();
        TextView titleView = text(title, 20, ink());
        titleView.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        col.addView(titleView, matchWrap(0, 0, 0, subtitle == null
                ? dp(16) : dp(4)));
        if (subtitle != null) {
            TextView sub = text(subtitle, 13, ink2());
            sub.setLineSpacing(0, 1.25f);
            col.addView(sub, matchWrap(0, 0, 0, dp(16)));
        }
        final AlertDialog[] holder = new AlertDialog[1];
        final List<View> animatedRows = new ArrayList<>();
        for (final SheetItem item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Glass.button(glassSpec(18, false),
                    darkMode ? Color.argb(80, 255, 255, 255)
                            : Color.argb(60, 60, 90, 180)));
            row.setElevation(dp(3));
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setMinimumHeight(dp(56));
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription(item.title
                    + (item.badge == null ? "" : "，" + item.badge)
                    + (item.subtitle == null
                            ? "" : "，" + item.subtitle));

            if (item.icon != null) {
                ImageView iconView = new ImageView(this);
                iconView.setImageBitmap(item.icon);
                iconView.setScaleType(
                        ImageView.ScaleType.CENTER_CROP);
                iconView.setContentDescription(null);
                iconView.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                applyRoundedIcon(iconView, 13);
                LinearLayout.LayoutParams iconLp =
                        new LinearLayout.LayoutParams(dp(44), dp(44));
                iconLp.rightMargin = dp(10);
                row.addView(iconView, iconLp);
            } else {
                TextView glyph = text(item.glyph, 18,
                        item.danger ? dangerText() : accentText());
                glyph.setGravity(Gravity.CENTER);
                glyph.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams glyphLp =
                        new LinearLayout.LayoutParams(
                                dp(32),
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                row.addView(glyph, glyphLp);
            }

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView t = text(item.title, 15,
                    item.danger ? dangerText() : ink());
            t.setTypeface(Typeface.create("sans-serif-medium",
                    Typeface.NORMAL));
            texts.addView(t, matchWrap(0, 0, 0,
                    item.subtitle == null ? 0 : dp(2)));
            if (item.subtitle != null) {
                TextView st = text(item.subtitle, 13, ink2());
                st.setMaxLines(2);
                texts.addView(st, matchWrap(0, 0, 0, 0));
            }
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (item.badge != null) {
                TextView badge = text(item.badge, 12, amberText());
                badge.setTypeface(Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL));
                badge.setBackground(Glass.surface(
                        glassSpec(999, true)));
                badge.setPadding(dp(10), dp(4), dp(10), dp(4));
                LinearLayout.LayoutParams badgeLp =
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.leftMargin = dp(8);
                row.addView(badge, badgeLp);
            }

            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (item.action != null) item.action.run();
            });
            installPressScale(row);
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
            animatedRows.add(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        holder[0] = builder().setView(scroll)
                .setNegativeButton(R.string.cancel, null)
                .create();
        if (onDismiss != null) {
            setDialogDismissListener(holder[0],
                    d -> onDismiss.run());
        }
        showDialogSafely(holder[0]);
        staggerIn(animatedRows);
    }

    private EditText glassInput(String hint, boolean multiline) {
        EditText input = new EditText(this);
        if (hint != null) input.setHint(hint);
        input.setTextColor(ink());
        input.setHintTextColor(ink2());
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setBackground(Glass.surface(glassSpec(18, false)));
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        if (multiline) {
            input.setGravity(Gravity.TOP);
        }
        return input;
    }

    private View padInput(EditText input) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(12), dp(20), dp(4));
        wrap.addView(input, matchWrap(0, 0, 0, 0));
        return wrap;
    }

    private File logFile() {
        return new File(getFilesDir(), "shell.log");
    }

    private void log(String msg) {
        CrashLog.appendLogAsync(getFilesDir(),
                CrashLog.logTimestamp(System.currentTimeMillis()) + " " + msg);
    }

    private String readLog() {
        CrashLog.awaitLogQueue(300);
        try {
            File f = logFile();
            if (!f.exists()) return "";
            byte[] buf = new byte[(int) Math.min(f.length(), 64 * 1024)];
            InputStream in = new java.io.FileInputStream(f);
            if (f.length() > buf.length) {
                //noinspection ResultOfMethodCallIgnored
                in.skip(f.length() - buf.length);
            }
            int n = in.read(buf);
            in.close();
            return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
        } catch (Exception e) {
            return "";
        }
    }
}
