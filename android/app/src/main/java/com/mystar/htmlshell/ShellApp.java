/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Build;
import android.webkit.WebView;

/**
 * Per-profile WebView data isolation.
 *
 * WebView.setDataDirectorySuffix() must be called before any WebView is
 * created in the process, and only once per process. So the current profile
 * id is read from SharedPreferences here, and switching profiles restarts
 * the process (see MainActivity.switchProfile / RestartActivity). Each
 * profile therefore gets its own WebView data directory: localStorage,
 * cookies, cache and IndexedDB are fully separated between profiles
 * (Android 9 / API 28+, which is also this app's minSdk).
 *
 * 1.1.1 hardening: the crash handler is installed first, everything here
 * is guarded so Application startup can never crash the app, and the
 * suffix is only set in the main process (the ":restart" helper process
 * must not touch WebView state at all).
 */
public class ShellApp extends Application {
    public static final String PREFS = "shell";
    public static final String KEY_CURRENT_PROFILE = "currentProfileId";

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        CrashLog.setLastOp("startup");
        try {
            String process = Application.getProcessName();
            if (process != null && !process.equals(getPackageName())) {
                // ":restart" helper process: no WebView, no suffix.
                return;
            }
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            String id;
            try {
                id = prefs.getString(KEY_CURRENT_PROFILE,
                        Profiles.DEFAULT_ID);
            } catch (Throwable e) {
                id = Profiles.DEFAULT_ID;
            }
            String suffix = "p_" + Profiles.sanitize(id);
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    WebView.setDataDirectorySuffix(suffix);
                } catch (Throwable e) {
                    // A WebView was already created in this process, or the
                    // WebView provider is unavailable; isolation falls back
                    // to per-profile file directories only. Never crash.
                    CrashLog.appendLog(getFilesDir(), "suffix failed "
                            + e.getClass().getSimpleName() + " "
                            + CrashLog.scrub(e.getMessage()));
                }
            }
        } catch (Throwable e) {
            CrashLog.appendLog(getFilesDir(), "startup failed "
                    + e.getClass().getSimpleName() + " "
                    + CrashLog.scrub(e.getMessage()));
        }
    }
}
