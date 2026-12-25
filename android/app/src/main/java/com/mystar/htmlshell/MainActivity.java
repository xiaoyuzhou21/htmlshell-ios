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
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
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
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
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
 * separate storage, liquid-glass style floating dock (translucent +
 * highlight stroke approximation — Android framework has no backdrop
 * blur for arbitrary views).
 */
public class MainActivity extends Activity {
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
    private LinearLayout dockPanel;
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
    private SharedPreferences prefs;
    /** True once a profile switch restart is in flight (double-tap guard). */
    private boolean switching = false;

    // ------------------------------------------------------------------ life

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.setLastOp("main-oncreate");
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
        root.setBackgroundColor(Color.rgb(16, 19, 31));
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
        refreshGuide();
        if (web != null && current.entry != null) {
            // Restore the last page of this profile (recorded on every
            // page finish and on every flush); fall back to the entry.
            String last = prefs.getString(lastUrlKey(), null);
            web.loadUrl(isRestorable(last) ? last : site.entryUrl());
        }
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
     *   no history       -> show home/guide page (data flushed first)
     *   already home     -> minimize to launcher (moveTaskToBack);
     *                       the process and all site data stay intact.
     * Back NEVER clears cache/history/storage and never finishes the
     * activity, so no profile data can be lost by pressing back.
     */
    private void handleBack() {
        if (customView != null) {
            hideCustomView();
        } else if (dockExpanded) {
            setDockExpanded(false);
        } else if (!isHomeVisible() && web != null && web.canGoBack()) {
            web.goBack();
        } else if (!isHomeVisible()) {
            goHome();
        } else {
            minimizeApp();
        }
    }

    private boolean isHomeVisible() {
        return current.entry == null || homeShown;
    }

    /** Show the home/guide page over the site; site + data stay loaded. */
    private void goHome() {
        flushWebData("home");
        homeShown = true;
        refreshGuide();
        log("back -> home");
        Toast.makeText(this, R.string.toast_home, Toast.LENGTH_SHORT).show();
    }

    /** Leave the site view and return to the last page. */
    private void openSite() {
        homeShown = false;
        refreshGuide();
        if (web != null && web.getUrl() == null && current.entry != null) {
            String last = prefs.getString(lastUrlKey(), null);
            web.loadUrl(isRestorable(last) ? last : site.entryUrl());
        }
        log("home -> site");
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
        if (isRestorable(url)) {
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
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(R.string.ok, (d, i) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message,
                                       final JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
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
                final EditText input = new EditText(MainActivity.this);
                input.setText(defaultValue == null ? "" : defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setView(input)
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
                new AlertDialog.Builder(MainActivity.this)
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
        new AlertDialog.Builder(this)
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
        scroll.setBackgroundColor(Color.rgb(16, 19, 31));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(28), dp(56), dp(28), dp(40));
        scroll.addView(col);

        TextView banner = text(getString(R.string.experimental_banner), 13,
                Color.rgb(255, 209, 102));
        banner.setBackground(glassDrawable(Color.argb(60, 255, 209, 102)));
        banner.setPadding(dp(14), dp(10), dp(14), dp(10));
        col.addView(banner, matchWrap(0, 0, 0, dp(24)));

        TextView star = text("★", 64, Color.rgb(255, 233, 168));
        star.setGravity(Gravity.CENTER);
        col.addView(star, matchWrap(0, 0, 0, dp(8)));

        TextView title = text(getString(R.string.guide_title), 26, Color.WHITE);
        title.setGravity(Gravity.CENTER);
        col.addView(title, matchWrap(0, 0, 0, dp(10)));

        TextView sub = text(getString(R.string.guide_subtitle), 15,
                Color.argb(200, 255, 255, 255));
        sub.setGravity(Gravity.CENTER);
        col.addView(sub, matchWrap(0, 0, 0, dp(16)));

        guideProfile = text("", 14, Color.rgb(143, 227, 192));
        guideProfile.setGravity(Gravity.CENTER);
        col.addView(guideProfile, matchWrap(0, 0, 0, dp(24)));

        Button importBtn = bigButton(getString(R.string.import_file), true);
        importBtn.setOnClickListener(v -> pickImportFile());
        col.addView(importBtn, matchWrap(0, 0, 0, dp(12)));

        Button pasteBtn = bigButton(getString(R.string.import_paste), false);
        pasteBtn.setOnClickListener(v -> showPasteDialog());
        col.addView(pasteBtn, matchWrap(0, 0, 0, dp(12)));

        Button urlBtn = bigButton(getString(R.string.import_url), false);
        urlBtn.setOnClickListener(v -> showUrlDialog());
        col.addView(urlBtn, matchWrap(0, 0, 0, dp(12)));

        Button profilesBtn = bigButton(getString(R.string.profiles), false);
        profilesBtn.setOnClickListener(v -> showProfiles());
        col.addView(profilesBtn, matchWrap(0, 0, 0, dp(12)));

        guideOpenBtn = bigButton(getString(R.string.guide_open_site), true);
        guideOpenBtn.setOnClickListener(v -> openSite());
        col.addView(guideOpenBtn, matchWrap(0, 0, 0, dp(12)));

        guideMinBtn = bigButton(getString(R.string.guide_minimize), false);
        guideMinBtn.setOnClickListener(v -> minimizeApp());
        col.addView(guideMinBtn, matchWrap(0, 0, 0, dp(12)));
        return scroll;
    }

    private void refreshGuide() {
        boolean empty = current.entry == null;
        guide.setVisibility(empty || homeShown ? View.VISIBLE : View.GONE);
        if (guideOpenBtn != null) {
            guideOpenBtn.setVisibility(empty ? View.GONE : View.VISIBLE);
        }
        guideProfile.setText(getString(R.string.current_profile, displayName(current)));
    }

    private String displayName(Profiles.Profile p) {
        if (p.name != null && !p.name.isEmpty()) return p.name;
        if (Profiles.DEFAULT_ID.equals(p.id)) return getString(R.string.profile_default_name);
        return getString(R.string.profile_unnamed, profiles.list.indexOf(p) + 1);
    }

    // ----------------------------------------------------------------- dock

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

        dockPanel = new LinearLayout(this);
        dockPanel.setOrientation(LinearLayout.VERTICAL);
        dockPanel.setBackground(glassDrawable(Color.argb(185, 22, 27, 45)));
        dockPanel.setPadding(dp(8), dp(8), dp(8), dp(8));
        // Back mirrors the system back key exactly (history -> home ->
        // minimize) and is therefore ALWAYS enabled — in 1.0 it greyed
        // out with no history, leaving no way out of an imported site.
        backBtn = dockRow("←", R.string.dock_back, v -> {
            setDockExpanded(false);
            handleBack();
        });
        homeBtn = dockRow("⌂", R.string.dock_home, v -> {
            setDockExpanded(false);
            if (!isHomeVisible()) goHome();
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
                dp(176), ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(dockPanel, panelLp);
        dockPanel.setVisibility(View.GONE);

        dockHandle = new Button(this);
        dockHandle.setText("★");
        dockHandle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        dockHandle.setTextColor(Color.rgb(255, 233, 168));
        dockHandle.setBackground(glassDrawable(Color.argb(185, 22, 27, 45)));
        dockHandle.setContentDescription(getString(R.string.dock_handle_desc));
        dockHandle.setPadding(0, 0, 0, 0);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(dp(52), dp(52));
        root.addView(dockHandle, hp);
        installDockDrag();
        root.post(this::positionDock);
        applyDockMode();
    }

    private Button dockRow(String glyph, int labelRes, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(glyph + "  " + getString(labelRes));
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setBackground(rippleGlass(Color.argb(70, 255, 255, 255)));
        b.setContentDescription(getString(labelRes));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        lp.bottomMargin = dp(6);
        dockPanel.addView(b, lp);
        return b;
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
        lp.leftMargin = left ? dp(10) : Math.max(dp(10), root.getWidth() - dp(62));
        lp.topMargin = (int) (root.getHeight() * yFrac);
        dockHandle.setLayoutParams(lp);
        positionPanel();
    }

    private void snapDock() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        boolean left = lp.leftMargin + dockHandle.getWidth() / 2 < root.getWidth() / 2;
        lp.leftMargin = left ? dp(10) : Math.max(dp(10), root.getWidth() - dp(62));
        dockHandle.setLayoutParams(lp);
        prefs.edit().putBoolean("dockLeft", left)
                .putFloat("dockY", root.getHeight() == 0 ? 0.68f
                        : (float) lp.topMargin / root.getHeight())
                .apply();
        positionPanel();
        log("dock snapped " + (left ? "left" : "right"));
    }

    private void positionPanel() {
        FrameLayout.LayoutParams hp = (FrameLayout.LayoutParams) dockHandle.getLayoutParams();
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) dockPanel.getLayoutParams();
        pp.gravity = Gravity.TOP | Gravity.START;
        boolean left = hp.leftMargin + dockHandle.getWidth() / 2 < root.getWidth() / 2;
        pp.leftMargin = left ? hp.leftMargin
                : Math.max(dp(8), hp.leftMargin + dockHandle.getWidth() - dp(176));
        int panelH = dp(44 * 7 + 8 * 2 + 6 * 7);
        pp.topMargin = clamp(hp.topMargin + dockHandle.getHeight() - panelH,
                dp(8), Math.max(dp(8), root.getHeight() - panelH - dp(8)));
        dockPanel.setLayoutParams(pp);
    }

    private void setDockExpanded(boolean expanded) {
        dockExpanded = expanded;
        dockPanel.setVisibility(expanded ? View.VISIBLE : View.GONE);
        dockHandle.setAlpha(1f);
        if (expanded) {
            positionPanel();
            updateDockButtons();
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
        reloadBtn.setText((loading ? "■  " : "↻  ")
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
        String[] items = {
                getString(R.string.import_from_file),
                getString(R.string.import_from_paste),
                getString(R.string.import_from_url)};
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.import_choose_title, displayName(current)))
                .setItems(items, (d, which) -> {
                    if (which == 0) pickImportFile();
                    else if (which == 1) showPasteDialog();
                    else showUrlDialog();
                })
                .show();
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
        final EditText input = new EditText(this);
        input.setHint(R.string.paste_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(8);
        input.setGravity(Gravity.TOP);
        new AlertDialog.Builder(this)
                .setTitle(R.string.paste_title)
                .setView(input)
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
        final EditText input = new EditText(this);
        input.setHint(R.string.url_hint);
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this)
                .setTitle(R.string.url_title)
                .setView(input)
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
                    prefs.edit().remove(lastUrlKey()).commit();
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
        col.setPadding(dp(24), dp(20), dp(24), dp(20));
        col.addView(new ProgressBar(this));
        TextView label = text(getString(R.string.importing), 15, Color.WHITE);
        label.setGravity(Gravity.CENTER);
        col.addView(label);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(col)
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
        new AlertDialog.Builder(this)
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
            String[] labels = new String[items.size() + 1];
            for (int i = 0; i < items.size(); i++) {
                Profiles.Profile p = items.get(i);
                labels[i] = (p.id != null && p.id.equals(current.id) ? "\u25cf " : "\u25cb ")
                        + displayName(p)
                        + "\n" + (p.entry == null
                        ? getString(R.string.profile_empty_site) : p.entry);
            }
            labels[items.size()] = getString(R.string.profile_new);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.profiles_title)
                    .setItems(labels, (d, which) -> {
                        if (which == items.size()) createProfile();
                        else if (which >= 0 && which < items.size()) {
                            profileOptions(items.get(which));
                        }
                    })
                    .show();
        } catch (Throwable e) {
            log("show profiles failed " + e.getClass().getSimpleName()
                    + " " + CrashLog.scrub(e.getMessage()));
            Toast.makeText(this, R.string.profile_switch_failed,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void createProfile() {
        CrashLog.setLastOp("create-profile");
        final EditText input = new EditText(this);
        input.setHint(R.string.profile_name_hint);
        new AlertDialog.Builder(this)
                .setTitle(R.string.profile_new)
                .setMessage(R.string.profile_switch_restart)
                .setView(input)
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
        String[] items = {
                getString(R.string.ok) + " / " + displayName(p),
                getString(R.string.profile_rename),
                getString(R.string.profile_delete)};
        new AlertDialog.Builder(this)
                .setTitle(displayName(p))
                .setMessage(R.string.profile_switch_restart)
                .setItems(items, (d, which) -> {
                    try {
                        if (which == 0) {
                            if (p.id != null && !p.id.equals(current.id)) {
                                switchProfile(p);
                            }
                        } else if (which == 1) {
                            renameProfile(p);
                        } else if (which == 2) {
                            confirmDeleteProfile(p);
                        }
                    } catch (Throwable e) {
                        log("profile option failed " + e.getClass().getSimpleName()
                                + " " + CrashLog.scrub(e.getMessage()));
                        Toast.makeText(this, R.string.profile_switch_failed,
                                Toast.LENGTH_LONG).show();
                    }
                })
                .show();
    }

    private void renameProfile(final Profiles.Profile p) {
        CrashLog.setLastOp("rename-profile");
        final EditText input = new EditText(this);
        input.setText(p.name == null ? "" : p.name);
        input.setHint(R.string.profile_name_hint);
        new AlertDialog.Builder(this)
                .setTitle(R.string.profile_rename)
                .setView(input)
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
        new AlertDialog.Builder(this)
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
        String[] items = {
                getString(R.string.settings_about),
                getString(R.string.settings_log),
                getString(R.string.settings_dock_mode, modeName),
                getString(R.string.settings_clear_cache),
                getString(R.string.settings_clear_data)};
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_title)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            showAbout();
                            break;
                        case 1:
                            showLog();
                            break;
                        case 2:
                            prefs.edit().putInt("dockMode", (dockMode() + 1) % 3).apply();
                            setDockExpanded(false);
                            applyDockMode();
                            log("dock mode=" + dockMode());
                            break;
                        case 3:
                            if (web != null) web.clearCache(true);
                            log("cache cleared");
                            Toast.makeText(this, R.string.cleared, Toast.LENGTH_SHORT).show();
                            break;
                        case 4:
                            CookieManager.getInstance().removeAllCookies(null);
                            WebStorage.getInstance().deleteAllData();
                            if (web != null) {
                                web.clearCache(true);
                                web.clearHistory();
                                web.clearFormData();
                            }
                            prefs.edit().remove(lastUrlKey()).commit();
                            log("web data cleared");
                            Toast.makeText(this, R.string.cleared, Toast.LENGTH_SHORT).show();
                            if (web != null && current.entry != null) {
                                web.loadUrl(site.entryUrl());
                            }
                            break;
                    }
                })
                .show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.about_title)
                .setMessage(R.string.about_body)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void showLog() {
        String body = readLog();
        TextView tv = text(body.isEmpty() ? getString(R.string.log_empty) : body,
                13, Color.WHITE);
        tv.setPadding(dp(20), dp(16), dp(20), dp(16));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(R.string.log_title)
                .setView(scroll)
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

    private Button bigButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTextColor(primary ? Color.rgb(10, 30, 24) : Color.WHITE);
        b.setBackground(rippleGlass(primary
                ? Color.argb(235, 143, 227, 192)
                : Color.argb(120, 40, 48, 75)));
        b.setMinHeight(dp(56));
        return b;
    }

    /**
     * Liquid-glass approximation: translucent fill + bright highlight
     * stroke + large corner radius. (True backdrop blur is not available
     * for arbitrary views in the Android framework.)
     */
    private GradientDrawable glassDrawable(int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(24));
        d.setStroke(Math.max(1, dp(1)), Color.argb(170, 255, 255, 255));
        return d;
    }

    /** Glass fill + ripple so every tap has visible press feedback. */
    private RippleDrawable rippleGlass(int fill) {
        return new RippleDrawable(
                ColorStateList.valueOf(Color.argb(90, 255, 255, 255)),
                glassDrawable(fill), glassDrawable(Color.WHITE));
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
