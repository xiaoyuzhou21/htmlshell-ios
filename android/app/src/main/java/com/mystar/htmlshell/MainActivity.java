package com.mystar.htmlshell;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.animation.Keyframe;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewOutlineProvider;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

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
public class MainActivity extends Activity {
    /** Intent extra: this cold start is a user-initiated profile switch
     *  (via RestartActivity), so go straight to that profile's site
     *  instead of the cold-start home page. */
    public static final String EXTRA_PROFILE_SWITCH =
            "com.mystar.htmlshell.extra.PROFILE_SWITCH";
    private static final int REQ_IMPORT = 1001;
    private static final int REQ_FILE_CHOOSER = 1002;
    private static final int REQ_PERMISSIONS = 1003;

    private Profiles profiles;
    private Profiles.Profile current;
    private LocalSite site;
    private WebView web;
    private FrameLayout root;
    private View guide;
    private TextView guideProfile;
    private ProgressBar progress;
    private Button dockHandle;
    private FrameLayout dockPanel;
    private LinearLayout dockContent;
    private View dockBackdrop;
    private View dockGlassOverlay;
    private TextView guideStar;
    private TextView guideStatus;
    private boolean darkMode = true;
    private boolean starBreathing = false;
    private View edgeStrip;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingPermission;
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

    // ------------------------------------------------------------------ life

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.setLastOp("main-oncreate");
        darkMode = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        prefs = getSharedPreferences(ShellApp.PREFS, MODE_PRIVATE);
        profiles = new Profiles(this);
        String curId = prefs.getString(ShellApp.KEY_CURRENT_PROFILE, Profiles.DEFAULT_ID);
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
        site = new LocalSite(profiles.wwwDir(current.id), current.entry);

        root = new FrameLayout(this);
        // Design-system gradient: deep navy (dark) / mist blue-white
        // (light), via drawable + drawable-night.
        root.setBackgroundResource(R.drawable.bg_gradient);
        try {
            web = buildWebView();
        } catch (Throwable e) {
            // Missing/broken WebView provider must not crash the shell:
            // the guide, profiles and settings still work, and the
            // failure is recorded in the self-check log.
            web = null;
            log("webview unavailable " + e.getClass().getSimpleName()
                    + " " + CrashLog.scrub(e.getMessage()));
        }
        if (web != null) {
            root.addView(web, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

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

        buildDock();
        setContentView(root);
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
        if (current.entry != null && profileSwitch) {
            homeShown = false;
            pageClosed = false;
            // Switching into a profile resumes it: a stale suspended
            // marker for it no longer applies once its page is shown.
            prefs.edit().remove(suspendedKey()).commit();
            if (web != null) {
                String last = prefs.getString(lastUrlKey(), null);
                web.loadUrl(isRestorable(last) ? last : site.entryUrl());
            }
            log("launch profile-switch -> site");
        } else if (current.entry != null) {
            homeShown = true;
            log("launch cold -> home (last page kept for continue)");
        }
        refreshGuide();
        if (web == null) {
            Toast.makeText(this, R.string.webview_unavailable,
                    Toast.LENGTH_LONG).show();
        }
        log("launch profile=" + current.id + " entry=" + current.entry);
        if (CrashLog.consumeCrashMarker(getFilesDir())) {
            Toast.makeText(this, R.string.crash_detected,
                    Toast.LENGTH_LONG).show();
            log("previous crash reported to user");
        }
        handleIncoming(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncoming(intent);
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
        return prefs.getBoolean(suspendedKey(), false);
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
                new SheetItem("⏸", getString(R.string.exit_suspend),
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
        homeShown = true;
        refreshGuide();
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
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        prefs.edit().remove(lastUrlKey()).remove(suspendedKey()).commit();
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
        if (current.entry == null) return;
        boolean wasClosed = pageClosed;
        boolean livePage = web != null && !wasClosed
                && isRestorable(web.getUrl());
        homeShown = false;
        pageClosed = false;
        if (isSuspended()) {
            prefs.edit().remove(suspendedKey()).commit();
        }
        refreshGuide();
        if (web != null && !livePage) {
            String last = wasClosed ? null
                    : prefs.getString(lastUrlKey(), null);
            web.loadUrl(isRestorable(last) ? last : site.entryUrl());
        }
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
        if (!pageClosed && isRestorable(url)) {
            // commit() (synchronous) so the value survives an immediate
            // process kill / profile-switch restart.
            prefs.edit().putString(lastUrlKey(), url).commit();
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
    protected void onPause() {
        // Going to background / minimizing / switching apps: persist now.
        flushWebData("pause");
        super.onPause();
    }

    @Override
    protected void onStop() {
        flushWebData("stop");
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        // Flush only — destroying the view must not clear any data.
        flushWebData("destroy");
        if (web != null) {
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }

    // -------------------------------------------------------------- webview

    private WebView buildWebView() {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadsImagesAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setGeolocationEnabled(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);

        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                                                              WebResourceRequest req) {
                if (site.isLocal(req.getUrl())) return site.serve(req);
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri uri = req.getUrl();
                String scheme = uri.getScheme();
                if (site.isLocal(uri) || "http".equals(scheme) || "https".equals(scheme)
                        || "about".equals(scheme) || "data".equals(scheme)
                        || "blob".equals(scheme)) {
                    return false;
                }
                promptExternal(uri);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (pageClosed && "about:blank".equals(url)) {
                    // Direct exit settled: drop back/forward history so
                    // the exited page cannot be navigated back to.
                    // Storage/cookies/cache are untouched.
                    view.clearHistory();
                }
                recordLastUrl(url);
                updateDockButtons();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req,
                                        WebResourceError error) {
                if (req.isForMainFrame()) {
                    String msg = getString(R.string.page_error,
                            String.valueOf(error.getDescription()));
                    log("page error: " + error.getDescription() + " url=" + req.getUrl());
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view,
                                               android.webkit.RenderProcessGoneDetail detail) {
                log("render process gone, reloading");
                view.reload();
                return true;
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                loading = newProgress < 100;
                progress.setProgress(newProgress);
                progress.setVisibility(loading ? View.VISIBLE : View.GONE);
                updateDockButtons();
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message,
                                     final JsResult result) {
                builder()
                        .setMessage(message)
                        .setPositiveButton(R.string.ok, (d, i) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message,
                                       final JsResult result) {
                builder()
                        .setMessage(message)
                        .setPositiveButton(R.string.ok, (d, i) -> result.confirm())
                        .setNegativeButton(R.string.cancel, (d, i) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message,
                                      String defaultValue, final JsPromptResult result) {
                final EditText input = glassInput(null, false);
                input.setText(defaultValue == null ? "" : defaultValue);
                builder()
                        .setMessage(message)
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
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                if (params != null && params.getMode()
                        == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(
                    final String origin, final GeolocationPermissions.Callback callback) {
                builder()
                        .setMessage(R.string.geo_prompt)
                        .setPositiveButton(R.string.allow, (d, i) -> {
                            requestPermissionsIfNeeded(new String[]{
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION});
                            callback.invoke(origin, true, false);
                        })
                        .setNegativeButton(R.string.deny,
                                (d, i) -> callback.invoke(origin, false, false))
                        .setOnCancelListener(d -> callback.invoke(origin, false, false))
                        .show();
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                List<String> need = new ArrayList<>();
                for (String res : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) {
                        need.add(Manifest.permission.CAMERA);
                    } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)) {
                        need.add(Manifest.permission.RECORD_AUDIO);
                    }
                }
                if (need.isEmpty()) {
                    request.grant(request.getResources());
                    return;
                }
                pendingPermission = request;
                requestPermissions(need.toArray(new String[0]), REQ_PERMISSIONS);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                dockHandle.setVisibility(View.GONE);
                dockPanel.setVisibility(View.GONE);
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
            root.removeView(customView);
            customView = null;
        }
        if (customCallback != null) {
            customCallback.onCustomViewHidden();
            customCallback = null;
        }
        applyDockMode();
    }

    private void startDownload(String url, String disposition, String mime) {
        try {
            if (url.startsWith("http://") || url.startsWith("https://")) {
                String name = Uri.parse(url).getLastPathSegment();
                if (name == null || name.isEmpty()) name = "download";
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                req.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                if (mime != null) req.setMimeType(mime);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                dm.enqueue(req);
                log("download " + url);
                Toast.makeText(this, getString(R.string.download_started, name),
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.download_unsupported, Toast.LENGTH_LONG).show();
                log("unsupported download " + url);
            }
        } catch (Exception e) {
            log("download failed " + e.getMessage());
            Toast.makeText(this, getString(R.string.import_failed, e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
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
        // Transparent: the root design-system gradient shows through,
        // and the glass card below tints it (background colour bleed).
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        // 20dp page margin (8dp grid), generous top for the status bar.
        col.setPadding(dp(20), dp(48), dp(20), dp(40));
        scroll.addView(col);

        // Experimental banner: amber glass pill-card, 13sp, readable in
        // both modes (deep amber text on light, cream-amber on dark).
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

        // Hero glass card (24dp continuous corners, 20dp inner padding):
        // breathing star, 28sp bold title, 15sp subtitle, profile chip,
        // empty-state / site-ready status line.
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(Glass.surface(glassSpec(24, true)));
        hero.setElevation(dp(10));
        hero.setPadding(dp(20), dp(24), dp(20), dp(20));
        col.addView(hero, matchWrap(0, 0, 0, dp(24)));

        guideStar = text("★", 56, darkMode ? cream() : Color.rgb(232, 176, 32));
        guideStar.setGravity(Gravity.CENTER);
        guideStar.setShadowLayer(dp(12), 0, dp(2),
                darkMode ? Color.argb(120, 255, 209, 102)
                        : Color.argb(70, 232, 176, 32));
        hero.addView(guideStar, matchWrap(0, 0, 0, dp(8)));

        TextView title = text(getString(R.string.guide_title), 28, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        hero.addView(title, matchWrap(0, 0, 0, dp(8)));

        TextView sub = text(getString(R.string.guide_subtitle), 15, ink2());
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(0, 1.25f);
        hero.addView(sub, matchWrap(0, 0, 0, dp(16)));

        guideProfile = text("", 13, accentText());
        guideProfile.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        guideProfile.setGravity(Gravity.CENTER);
        guideProfile.setBackground(Glass.surface(new Glass.Spec(dp(999), dp(1),
                darkMode ? Color.argb(41, 127, 231, 196)
                        : Color.argb(120, 255, 255, 255),
                darkMode ? Color.argb(20, 127, 231, 196)
                        : Color.argb(56, 127, 231, 196),
                darkMode).gloss(darkMode ? 46 : 80, 18)));
        guideProfile.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.gravity = Gravity.CENTER_HORIZONTAL;
        chipLp.bottomMargin = dp(12);
        hero.addView(guideProfile, chipLp);

        guideStatus = text("", 13, ink2());
        guideStatus.setGravity(Gravity.CENTER);
        hero.addView(guideStatus, matchWrap(0, 0, 0, 0));

        TextView section = text(getString(R.string.guide_section_actions),
                13, ink2());
        section.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.NORMAL));
        section.setLetterSpacing(0.08f);
        col.addView(section, matchWrap(dp(4), 0, 0, dp(12)));

        guideOpenBtn = bigButton("▶  " + getString(R.string.guide_open_site), true);
        guideOpenBtn.setOnClickListener(v -> openSite());
        col.addView(guideOpenBtn, matchWrap(0, 0, 0, dp(12)));

        Button importBtn = bigButton("⬇  " + getString(R.string.import_file), true);
        importBtn.setOnClickListener(v -> pickImportFile());
        col.addView(importBtn, matchWrap(0, 0, 0, dp(12)));

        Button pasteBtn = bigButton("✎  " + getString(R.string.import_paste), false);
        pasteBtn.setOnClickListener(v -> showPasteDialog());
        col.addView(pasteBtn, matchWrap(0, 0, 0, dp(12)));

        Button urlBtn = bigButton("↗  " + getString(R.string.import_url), false);
        urlBtn.setOnClickListener(v -> showUrlDialog());
        col.addView(urlBtn, matchWrap(0, 0, 0, dp(12)));

        Button profilesBtn = bigButton("⧉  " + getString(R.string.profiles), false);
        profilesBtn.setOnClickListener(v -> showProfiles());
        col.addView(profilesBtn, matchWrap(0, 0, 0, dp(12)));

        guideMinBtn = bigButton("⌂  " + getString(R.string.guide_minimize), false);
        guideMinBtn.setOnClickListener(v -> minimizeApp());
        col.addView(guideMinBtn, matchWrap(0, 0, 0, 0));
        return scroll;
    }

    private void refreshGuide() {
        boolean empty = current.entry == null;
        boolean wasVisible = guide.getVisibility() == View.VISIBLE;
        boolean show = empty || homeShown;
        guide.setVisibility(show ? View.VISIBLE : View.GONE);
        if (guideOpenBtn != null) {
            guideOpenBtn.setVisibility(empty ? View.GONE : View.VISIBLE);
            // 1.2.2: home distinguishes a suspended page, a saved last
            // page (cold start), and a plain open (after direct exit).
            if (!empty) {
                String last = prefs.getString(lastUrlKey(), null);
                boolean hasLast = !pageClosed && (isRestorable(last)
                        || (web != null && isRestorable(web.getUrl())));
                guideOpenBtn.setText(isSuspended()
                        ? "⏸  " + getString(R.string.guide_resume_suspended)
                        : hasLast
                        ? "▶  " + getString(R.string.guide_continue_last)
                        : "▶  " + getString(R.string.guide_open_site));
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
                    && isRestorable(prefs.getString(lastUrlKey(), null))
                    && (web == null || !isRestorable(web.getUrl()))) {
                guideStatus.setText(R.string.guide_last_page_hint);
            } else {
                guideStatus.setText(getString(R.string.guide_site_ready,
                        current.entry));
            }
        }
        updateDockButtons();
        if (show && !wasVisible) {
            // Page transition: fade in + rise (respecting system
            // animation settings).
            if (animationsEnabled()) {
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
        if (guideStar == null || starBreathing || !animationsEnabled()) return;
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

    private String displayName(Profiles.Profile p) {
        if (p.name != null && !p.name.isEmpty()) return p.name;
        if (Profiles.DEFAULT_ID.equals(p.id)) return getString(R.string.profile_default_name);
        return getString(R.string.profile_unnamed, profiles.list.indexOf(p) + 1);
    }

    // ----------------------------------------------------------------- dock

    // Dock geometry (8dp grid): 200dp panel, 48dp rows, 4dp gaps.
    private static final int DOCK_PANEL_W = 200;
    private static final int DOCK_ROW_H = 48;
    private static final int DOCK_ROW_GAP = 4;
    private static final int DOCK_ROWS = 7;

    private int dockPanelHeight() {
        return dp(16 + DOCK_ROWS * DOCK_ROW_H + (DOCK_ROWS - 1) * DOCK_ROW_GAP);
    }

    private void buildDock() {
        // Edge strip to reveal a fully hidden dock.
        edgeStrip = new View(this);
        edgeStrip.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(dp(18),
                ViewGroup.LayoutParams.MATCH_PARENT);
        ep.gravity = Gravity.END;
        root.addView(edgeStrip, ep);
        edgeStrip.setOnClickListener(v -> {
            dockHandle.setAlpha(1f);
            setDockExpanded(true);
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
        dockPanel.addView(dockContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Back mirrors the system back key exactly (history -> home ->
        // minimize) and is therefore ALWAYS enabled — in 1.0 it greyed
        // out with no history, leaving no way out of an imported site.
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
                dp(DOCK_PANEL_W), dockPanelHeight());
        root.addView(dockPanel, panelLp);
        dockPanel.setVisibility(View.GONE);

        // Star handle: circular glass capsule, cream star, soft shadow.
        dockHandle = new Button(this);
        dockHandle.setText("★");
        dockHandle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        // Light mode (1.2.1): milky glass capsule + deep-amber star
        // (cream on milky would vanish); dark mode unchanged.
        dockHandle.setTextColor(darkMode ? cream()
                : Color.rgb(214, 158, 24));
        dockHandle.setShadowLayer(dp(8), 0, dp(1),
                darkMode ? Color.argb(140, 255, 209, 102)
                        : Color.argb(90, 232, 176, 32));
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
        dockHandle.setPadding(0, 0, 0, 0);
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
                ViewGroup.LayoutParams.MATCH_PARENT, dp(DOCK_ROW_H));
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

    private void captureDockBackdrop() {
        if (Build.VERSION.SDK_INT < 31 || dockBackdrop == null) return;
        try {
            int rw = root.getWidth(), rh = root.getHeight();
            if (rw <= 0 || rh <= 0) return;
            FrameLayout.LayoutParams pp =
                    (FrameLayout.LayoutParams) dockPanel.getLayoutParams();
            float scale = 0.35f;
            Bitmap full = Bitmap.createBitmap(
                    Math.max(1, (int) (rw * scale)),
                    Math.max(1, (int) (rh * scale)), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(full);
            canvas.scale(scale, scale);
            int panelVis = dockPanel.getVisibility();
            dockPanel.setVisibility(View.INVISIBLE);
            root.draw(canvas);
            dockPanel.setVisibility(panelVis);
            int x = clamp((int) (pp.leftMargin * scale), 0, full.getWidth() - 1);
            int y = clamp((int) (pp.topMargin * scale), 0, full.getHeight() - 1);
            int w = Math.min(full.getWidth() - x,
                    Math.max(1, (int) (dp(DOCK_PANEL_W) * scale)));
            int h = Math.min(full.getHeight() - y,
                    Math.max(1, (int) (dockPanelHeight() * scale)));
            Bitmap crop = Bitmap.createBitmap(full, x, y, w, h);
            if (crop != full) full.recycle();
            dockBackdrop.setBackground(new BitmapDrawable(
                    getResources(), crop));
            // Adapt tint to sampled backdrop luminance (spec 3.6).
            float luminance = 0.5f;
            try {
                long sum = 0;
                int count = 0;
                for (int yy = 0; yy < crop.getHeight(); yy += 6) {
                    for (int xx = 0; xx < crop.getWidth(); xx += 6) {
                        int px = crop.getPixel(xx, yy);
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
            // Spec 3.2/3.6: saturate 185% + brightness 109% (dark),
            // saturate 160% (light, avoids dirty colours), blur 22.
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(darkMode ? 1.85f : 1.6f);
            float bright = darkMode ? 1.09f : 1.05f;
            ColorMatrix lift = new ColorMatrix(new float[]{
                    bright, 0, 0, 0, 0,
                    0, bright, 0, 0, 0,
                    0, 0, bright, 0, 0,
                    0, 0, 0, 1, 0});
            sat.postConcat(lift);
            dockBackdrop.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createColorFilterEffect(
                            new ColorMatrixColorFilter(sat)),
                    RenderEffect.createBlurEffect(dp(22), dp(22),
                            android.graphics.Shader.TileMode.CLAMP)));
        } catch (Throwable e) {
            // Never let glass break the dock: fall back to translucent.
            try {
                dockBackdrop.setBackground(null);
                if (Build.VERSION.SDK_INT >= 31) {
                    dockBackdrop.setRenderEffect(null);
                }
            } catch (Throwable ignored) {
            }
            log("dock backdrop capture failed "
                    + e.getClass().getSimpleName());
        }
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
                        if (Math.abs(dx) + Math.abs(dy) > dp(8)) moved = true;
                        if (moved) {
                            lp.gravity = Gravity.TOP | Gravity.START;
                            lp.leftMargin = clamp(startLeft + dx, 0,
                                    root.getWidth() - v.getWidth());
                            lp.topMargin = clamp(startTop + dy, 0,
                                    root.getHeight() - v.getHeight());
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
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        boolean left = prefs.getBoolean("dockLeft", false);
        float yFrac = prefs.getFloat("dockY", 0.68f);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = left ? dp(12) : Math.max(dp(12), root.getWidth() - dp(68));
        lp.topMargin = (int) (root.getHeight() * yFrac);
        dockHandle.setLayoutParams(lp);
        positionPanel();
    }

    private void snapDock() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        boolean left = lp.leftMargin + dockHandle.getWidth() / 2 < root.getWidth() / 2;
        lp.leftMargin = left ? dp(12) : Math.max(dp(12), root.getWidth() - dp(68));
        dockHandle.setLayoutParams(lp);
        prefs.edit().putBoolean("dockLeft", left)
                .putFloat("dockY", root.getHeight() == 0 ? 0.68f
                        : (float) lp.topMargin / root.getHeight())
                .apply();
        positionPanel();
        if (dockExpanded) captureDockBackdrop();
        log("dock snapped " + (left ? "left" : "right"));
    }

    private void positionPanel() {
        FrameLayout.LayoutParams hp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) dockPanel.getLayoutParams();
        pp.gravity = Gravity.TOP | Gravity.START;
        boolean left = hp.leftMargin + dockHandle.getWidth() / 2 < root.getWidth() / 2;
        pp.leftMargin = left ? hp.leftMargin
                : Math.max(dp(8), hp.leftMargin + dockHandle.getWidth()
                        - dp(DOCK_PANEL_W));
        int panelH = dockPanelHeight();
        pp.topMargin = clamp(hp.topMargin + dockHandle.getHeight() - panelH,
                dp(8), Math.max(dp(8), root.getHeight() - panelH - dp(8)));
        dockPanel.setLayoutParams(pp);
    }

    private void setDockExpanded(boolean expanded) {
        dockExpanded = expanded;
        dockHandle.setAlpha(1f);
        dockPanel.animate().cancel();
        if (expanded) {
            positionPanel();
            updateDockButtons();
            // Fresh backdrop snapshot before the panel appears.
            dockPanel.setVisibility(View.INVISIBLE);
            captureDockBackdrop();
            dockPanel.setVisibility(View.VISIBLE);
            if (animationsEnabled()) {
                // Liquid materialisation from the handle (spec 3.5):
                // stretch overshoot scale(1.02,.94) then settle, rows
                // stagger in 24ms apart, sheen sweeps across.
                FrameLayout.LayoutParams hp =
                        (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
                boolean left = hp.leftMargin + dockHandle.getWidth() / 2
                        < root.getWidth() / 2;
                dockPanel.setPivotX(left ? dp(28) : dp(DOCK_PANEL_W - 28));
                dockPanel.setPivotY(dockPanelHeight());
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
                ObjectAnimator anim = ObjectAnimator.ofPropertyValuesHolder(
                        dockPanel, sx, sy, al, ty);
                anim.setDuration(420);
                anim.setInterpolator(new DecelerateInterpolator());
                anim.start();
                for (int i = 0; i < dockContent.getChildCount(); i++) {
                    View row = dockContent.getChildAt(i);
                    row.setAlpha(0f);
                    row.setTranslationY(dp(8));
                    row.animate().alpha(1f).translationY(0f)
                            .setStartDelay(60 + i * 24L)
                            .setDuration(260)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }
                if (dockGlassOverlay != null) {
                    final android.graphics.drawable.Drawable overlay =
                            dockGlassOverlay.getBackground();
                    ValueAnimator sweep = ValueAnimator.ofFloat(-1f, 1f, 0f);
                    sweep.setDuration(420);
                    sweep.addUpdateListener(a -> Glass.setGlossShift(
                            overlay, (Float) a.getAnimatedValue()));
                    sweep.start();
                }
            } else {
                dockPanel.setScaleX(1f);
                dockPanel.setScaleY(1f);
                dockPanel.setAlpha(1f);
                dockPanel.setTranslationY(0f);
            }
        } else if (dockPanel.getVisibility() == View.VISIBLE
                && animationsEnabled()) {
            dockPanel.animate().scaleX(0.9f).scaleY(0.9f).alpha(0f)
                    .translationY(dp(10)).setDuration(180)
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(() -> {
                        if (!dockExpanded) {
                            dockPanel.setVisibility(View.GONE);
                        }
                    }).start();
        } else {
            dockPanel.setVisibility(View.GONE);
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
        fwdBtn.setEnabled(canFwd);
        fwdBtn.setAlpha(canFwd ? 1f : 0.4f);
        reloadBtn.setText((loading ? "■   " : "↻   ")
                + getString(loading ? R.string.dock_stop : R.string.dock_reload));
    }

    /** Dock visibility modes: 0 auto-hide, 1 always, 2 hidden. */
    private int dockMode() {
        return prefs.getInt("dockMode", 0);
    }

    private void applyDockMode() {
        int mode = dockMode();
        edgeStrip.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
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
        if (dockMode() != 0) return;
        fadeRunnable = () -> {
            if (dockExpanded) {
                setDockExpanded(false);
            }
            dockHandle.animate().alpha(0.35f).setDuration(400).start();
        };
        handler.postDelayed(fadeRunnable, dockExpanded ? 4000 : 3000);
    }

    // --------------------------------------------------------------- import

    private void showImportChooser() {
        showSheet(getString(R.string.import_choose_title, displayName(current)),
                null,
                new SheetItem("⬇", getString(R.string.import_from_file),
                        getString(R.string.import_desc_file), false,
                        this::pickImportFile),
                new SheetItem("✎", getString(R.string.import_from_paste),
                        getString(R.string.import_desc_paste), false,
                        this::showPasteDialog),
                new SheetItem("↗", getString(R.string.import_from_url),
                        getString(R.string.import_desc_url), false,
                        this::showUrlDialog));
    }

    private void pickImportFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // */* so HTML/ZIP are always selectable in the system picker;
        // the extension is validated after picking.
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_IMPORT);
            log("open document picker");
        } catch (Exception e) {
            log("picker failed " + e.getMessage());
            Toast.makeText(this, getString(R.string.import_failed, e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showPasteDialog() {
        final EditText input = glassInput(getString(R.string.paste_hint), true);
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
                    runImport("paste", () -> new Importer(profiles.profileDir(current.id))
                            .importPaste(html));
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showUrlDialog() {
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

    private void importFromUrl(final String url) {
        runImport("url " + url, () -> {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "HTMLShell-Android");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            String name = Uri.parse(url).getLastPathSegment();
            if (name == null) name = "";
            String lower = name.toLowerCase(Locale.ROOT);
            String type = conn.getContentType() == null ? "" : conn.getContentType();
            Importer importer = new Importer(profiles.profileDir(current.id));
            try (InputStream in = conn.getInputStream()) {
                if (lower.endsWith(".zip") || type.contains("zip")) {
                    return importer.importZip(in, null);
                }
                return importer.importHtml(in);
            }
        });
    }

    private interface ImportTask {
        Importer.Result run() throws Exception;
    }

    private void runImport(final String source, final ImportTask task) {
        final AlertDialog dialog = showProgress();
        new Thread(() -> {
            try {
                Importer.Result r = task.run();
                runOnUiThread(() -> {
                    dialog.dismiss();
                    current.entry = r.entry;
                    current.updatedAt = System.currentTimeMillis();
                    profiles.save();
                    prefs.edit().remove(lastUrlKey())
                            .remove(suspendedKey()).commit();
                    pageClosed = false;
                    homeShown = false;
                    site = new LocalSite(profiles.wwwDir(current.id), current.entry);
                    refreshGuide();
                    if (web != null) {
                        web.clearCache(true);
                        web.loadUrl(site.entryUrl());
                    }
                    log("import ok " + source + " files=" + r.fileCount + " entry=" + r.entry);
                    Toast.makeText(this,
                            getString(R.string.import_success, r.fileCount, r.entry),
                            Toast.LENGTH_LONG).show();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    dialog.dismiss();
                    String msg = "NO_HTML".equals(e.getMessage())
                            ? getString(R.string.no_html_in_zip)
                            : getString(R.string.import_failed, String.valueOf(e.getMessage()));
                    log("import failed " + source + " " + e.getMessage());
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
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
        TextView label = text(getString(R.string.importing), 15, ink());
        label.setGravity(Gravity.CENTER);
        col.addView(label, matchWrap(0, dp(16), 0, 0));
        AlertDialog dialog = builder().setView(col)
                .setCancelable(false).create();
        dialog.show();
        return dialog;
    }

    private void importUri(final Uri uri) {
        String name = queryDisplayName(uri);
        final String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".html") && !lower.endsWith(".htm") && !lower.endsWith(".zip")) {
            log("unsupported file " + name);
            Toast.makeText(this, getString(R.string.unsupported_file, String.valueOf(name)),
                    Toast.LENGTH_LONG).show();
            return;
        }
        runImport("file " + name, () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new Exception("Cannot open file");
                Importer importer = new Importer(profiles.profileDir(current.id));
                return lower.endsWith(".zip")
                        ? importer.importZip(in, null)
                        : importer.importHtml(in);
            }
        });
    }

    private String queryDisplayName(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {
        }
        if (name == null) name = uri.getLastPathSegment();
        return name;
    }

    private void handleIncoming(Intent intent) {
        if (intent == null) return;
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        }
        if (uri == null) return;
        final Uri target = uri;
        builder()
                .setMessage(getString(R.string.incoming_import_prompt, displayName(current)))
                .setPositiveButton(R.string.import_action, (d, i) -> importUri(target))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------- profiles

    private void showProfiles() {
        CrashLog.setLastOp("show-profiles");
        try {
            final List<Profiles.Profile> items = new ArrayList<>(profiles.list);
            List<SheetItem> rows = new ArrayList<>();
            for (Profiles.Profile p : items) {
                boolean isCurrent = p.id != null && p.id.equals(current.id);
                rows.add(new SheetItem(isCurrent ? "★" : "○",
                        displayName(p) + (isCurrent
                                ? "  ·  " + getString(R.string.profile_current_badge)
                                : ""),
                        p.entry == null
                                ? getString(R.string.profile_empty_site) : p.entry,
                        false, () -> profileOptions(p)));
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
                new SheetItem("✎", getString(R.string.profile_rename), null,
                        false, () -> renameProfile(p)),
                new SheetItem("✕", getString(R.string.profile_delete), null,
                        true, () -> confirmDeleteProfile(p)));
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
        builder()
                .setMessage(getString(R.string.profile_delete_confirm, displayName(p)))
                .setPositiveButton(R.string.profile_delete, (d, i) -> {
                    try {
                        boolean wasCurrent = p.id != null && p.id.equals(current.id);
                        if (!profiles.remove(p)) {
                            // Metadata save failed: profile + files kept.
                            Toast.makeText(this, R.string.profile_delete_failed,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        log("profile deleted " + p.id);
                        if (profiles.list.isEmpty()) {
                            profiles.list.add(new Profiles.Profile(Profiles.DEFAULT_ID,
                                    null, null, System.currentTimeMillis()));
                            profiles.save();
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
     * Note: deleting a profile removes its files; its WebView data
     * directory is reclaimed when the app data is cleared (framework
     * limitation -- there is no API to delete another suffix's data).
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
        if (p == null || !Profiles.needsRestart(current.id, p.id, switching)) {
            if (p != null && p.id != null && !p.id.equals(current.id) && switching) {
                log("switch ignored (already switching) -> " + p.id);
            }
            return;
        }
        switching = true;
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

    private void showSettings() {
        String modeName = getString(dockMode() == 1 ? R.string.dock_mode_always
                : dockMode() == 2 ? R.string.dock_mode_hidden : R.string.dock_mode_auto);
        showSheet(getString(R.string.settings_title), null,
                new SheetItem("★", getString(R.string.settings_about),
                        getString(R.string.settings_about_desc), false,
                        this::showAbout),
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
                new SheetItem("↻", getString(R.string.settings_clear_cache),
                        getString(R.string.settings_clear_cache_desc), false,
                        () -> {
                            if (web != null) web.clearCache(true);
                            log("cache cleared");
                            Toast.makeText(this, R.string.cleared,
                                    Toast.LENGTH_SHORT).show();
                        }),
                new SheetItem("✕", getString(R.string.settings_clear_data),
                        getString(R.string.settings_clear_data_desc), true,
                        () -> {
                            CookieManager.getInstance()
                                    .removeAllCookies(null);
                            WebStorage.getInstance().deleteAllData();
                            if (web != null) {
                                web.clearCache(true);
                                web.clearHistory();
                                web.clearFormData();
                            }
                            prefs.edit().remove(lastUrlKey())
                                    .remove(suspendedKey()).commit();
                            pageClosed = false;
                            log("web data cleared");
                            Toast.makeText(this, R.string.cleared,
                                    Toast.LENGTH_SHORT).show();
                            if (web != null && current.entry != null) {
                                web.loadUrl(site.entryUrl());
                            }
                        }));
    }

    private void showAbout() {
        LinearLayout col = sheetColumn();
        TextView star = text("★", 40, darkMode ? cream()
                : Color.rgb(232, 176, 32));
        star.setGravity(Gravity.CENTER);
        col.addView(star, matchWrap(0, 0, 0, dp(4)));
        TextView title = text(getString(R.string.about_title), 20, ink());
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        col.addView(title, matchWrap(0, 0, 0, dp(4)));
        String version = "";
        try {
            version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        TextView ver = text(getString(R.string.about_version, version),
                13, accentText());
        ver.setGravity(Gravity.CENTER);
        col.addView(ver, matchWrap(0, 0, 0, dp(16)));
        TextView body = text(getString(R.string.about_body), 15, ink2());
        body.setLineSpacing(0, 1.3f);
        body.setTextIsSelectable(true);
        col.addView(body, matchWrap(0, 0, 0, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        builder().setView(scroll)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void showLog() {
        String body = readLog();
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
        builder().setView(scroll)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // --------------------------------------------------------------- result

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importUri(data.getData());
            } else {
                log("import picker cancelled");
            }
        } else if (requestCode == REQ_FILE_CHOOSER) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    result = new Uri[n];
                    for (int i = 0; i < n; i++) {
                        result[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
            if (fileCallback != null) {
                fileCallback.onReceiveValue(result);
                fileCallback = null;
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS && pendingPermission != null) {
            boolean all = grantResults.length > 0;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) all = false;
            }
            if (all) pendingPermission.grant(pendingPermission.getResources());
            else pendingPermission.deny();
            pendingPermission = null;
        }
    }

    private void requestPermissionsIfNeeded(String[] perms) {
        List<String> need = new ArrayList<>();
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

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
    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(this, R.style.StarDockDialog) {
            @Override
            public AlertDialog create() {
                AlertDialog dialog = super.create();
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
                dialog.show();
                return dialog;
            }
        };
    }

    /** True unless the user turned animations off system-wide. */
    private boolean animationsEnabled() {
        try {
            if (!ValueAnimator.areAnimatorsEnabled()) return false;
            return Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * Press feedback: scale to 0.96 while held (glass compressing),
     * elastic release. Does not consume the touch, so clicks, ripples
     * and pressed states behave exactly as before.
     */
    @SuppressWarnings("ClickableViewAccessibility")
    private void installPressScale(final View v) {
        v.setOnTouchListener((view, e) -> {
            if (!animationsEnabled() || !view.isEnabled()) return false;
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f)
                        .setDuration(110)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else if (e.getAction() == MotionEvent.ACTION_UP
                    || e.getAction() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(260)
                        .setInterpolator(new OvershootInterpolator(2.4f))
                        .start();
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
        b.setMinHeight(dp(56));
        installPressScale(b);
        return b;
    }

    // ------------------------------------------------------ glass sheets

    private static final class SheetItem {
        final String glyph;
        final String title;
        final String subtitle;
        final boolean danger;
        final Runnable action;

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
            row.setContentDescription(item.title);

            TextView glyph = text(item.glyph, 18,
                    item.danger ? dangerText() : accentText());
            glyph.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams glyphLp = new LinearLayout.LayoutParams(
                    dp(32), ViewGroup.LayoutParams.WRAP_CONTENT);
            row.addView(glyph, glyphLp);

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

            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (item.action != null) item.action.run();
            });
            installPressScale(row);
            col.addView(row, matchWrap(0, 0, 0, dp(8)));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        holder[0] = builder().setView(scroll)
                .setNegativeButton(R.string.cancel, null)
                .create();
        if (onDismiss != null) {
            holder[0].setOnDismissListener(d -> onDismiss.run());
        }
        holder[0].show();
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
        String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT)
                .format(new Date()) + " " + msg;
        CrashLog.appendLog(getFilesDir(), line);
    }

    private String readLog() {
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
