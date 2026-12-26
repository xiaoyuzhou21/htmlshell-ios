/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.webkit.WebView;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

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
    /** Profile ids whose WebView data dir still needs deleting
     *  (deleted while current/in-use; purged next launch before
     *  any WebView exists, audit P1 真删). */
    public static final String KEY_PENDING_WEBVIEW_PURGE =
            "pendingWebViewPurge";

    /** app_webview_<suffix> for a profile (suffix = p_<id>). */
    static File webViewDataDir(Context ctx, String profileId) {
        return new File(ctx.getDataDir(),
                "app_webview_p_" + Profiles.sanitize(profileId));
    }

    /** Queue a profile's WebView data dir for purge at next
     *  launch (used when it is the live one and cannot be
     *  deleted under the running WebView). */
    static void queueWebViewPurge(Context ctx, String profileId) {
        try {
            SharedPreferences prefs =
                    ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
            Set<String> pending = new HashSet<>(prefs.getStringSet(
                    KEY_PENDING_WEBVIEW_PURGE, new HashSet<>()));
            pending.add(profileId);
            prefs.edit().putStringSet(KEY_PENDING_WEBVIEW_PURGE,
                    pending).commit();
        } catch (Throwable ignored) {
        }
    }

    private void purgePendingWebViewDirs(String currentId) {
        try {
            SharedPreferences prefs =
                    getSharedPreferences(PREFS, MODE_PRIVATE);
            Set<String> pending = new HashSet<>(prefs.getStringSet(
                    KEY_PENDING_WEBVIEW_PURGE, new HashSet<>()));
            if (pending.isEmpty()) return;
            Set<String> remaining = new HashSet<>();
            for (String id : pending) {
                if (id != null && id.equals(currentId)) {
                    remaining.add(id); // live store: never delete
                    continue;
                }
                File dir = webViewDataDir(this, id);
                if (!Profiles.deleteRecursive(dir)) {
                    remaining.add(id); // retry next launch
                }
            }
            prefs.edit().putStringSet(KEY_PENDING_WEBVIEW_PURGE,
                    remaining).commit();
        } catch (Throwable e) {
            CrashLog.appendLog(getFilesDir(), "webview purge failed "
                    + e.getClass().getSimpleName());
        }
    }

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
            // 真删已删配置的 WebView 数据目录：必须在
            // setDataDirectorySuffix / 任何 WebView 创建之前，
            // 且绝不删当前配置的目录。
            purgePendingWebViewDirs(id);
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
