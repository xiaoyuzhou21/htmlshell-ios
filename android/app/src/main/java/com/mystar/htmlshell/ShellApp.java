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
 * the process (see MainActivity.switchProfile). Each profile therefore gets
 * its own WebView data directory: localStorage, cookies, cache and
 * IndexedDB are fully separated between profiles (Android 9 / API 28+,
 * which is also this app's minSdk).
 */
public class ShellApp extends Application {
    public static final String PREFS = "shell";
    public static final String KEY_CURRENT_PROFILE = "currentProfileId";

    @Override
    public void onCreate() {
        super.onCreate();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String id = prefs.getString(KEY_CURRENT_PROFILE, Profiles.DEFAULT_ID);
        String suffix = "p_" + Profiles.sanitize(id);
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                WebView.setDataDirectorySuffix(suffix);
            } catch (IllegalStateException ignored) {
                // A WebView was already created in this process; isolation
                // falls back to per-profile file directories only.
            }
        }
    }
}
