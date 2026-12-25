/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.TextView;

/**
 * Phoenix-style profile-switch restarter, running in the ":restart"
 * process (see AndroidManifest).
 *
 * Why this exists (the 1.1 "adding a profile flash-exits" bug): the old
 * switchProfile() scheduled an AlarmManager PendingIntent 150 ms ahead,
 * then finish() + Process.killProcess(). Relaunching an activity from an
 * alarm after the process is dead is a background activity launch, which
 * Android 10+ blocks and many OEM ROMs additionally gate behind
 * auto-start permissions; inexact alarms may also be deferred far beyond
 * 150 ms. Net effect on a real phone: tap "create profile", the app
 * vanishes and never comes back -- indistinguishable from a crash.
 *
 * Now MainActivity starts THIS activity while it is still in the
 * foreground (always allowed), then kills its own process. This process
 * has a visible window, waits briefly for the old process (and its
 * WebView renderer) to die, then starts MainActivity fresh. The new
 * process reads the already-committed current-profile id in ShellApp and
 * sets the new WebView data-directory suffix before any WebView exists.
 * If even this launch fails, the committed profile id still points at
 * the new profile, so reopening the app manually lands in it; no data
 * is lost either way.
 */
public class RestartActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean launched = false;
    private int attempts = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.setLastOp("restart-activity");
        TextView tv = new TextView(this);
        tv.setText(R.string.switching_profile);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(17);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundColor(Color.rgb(16, 19, 31));
        setContentView(tv);
        // Give the old main process time to die completely so the new
        // WebView data directory is never contended by the old renderer.
        handler.postDelayed(this::launchMain, 400);
    }

    private void launchMain() {
        if (launched) return;
        attempts++;
        try {
            Intent intent = new Intent(this, MainActivity.class);
            // Forward the profile-switch marker so MainActivity goes
            // straight to the new profile's site (1.2.2 cold-start home
            // applies to launcher/process-kill starts, not switches).
            intent.putExtra(MainActivity.EXTRA_PROFILE_SWITCH, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            launched = true;
            CrashLog.appendLog(getFilesDir(),
                    "restart: main relaunched (attempt " + attempts + ")");
            finish();
        } catch (Throwable e) {
            CrashLog.appendLog(getFilesDir(), "restart: launch failed "
                    + e.getClass().getSimpleName() + " "
                    + CrashLog.scrub(e.getMessage()));
            if (attempts < 2) {
                handler.postDelayed(this::launchMain, 500);
            } else {
                // Give up gracefully: the new profile id is already
                // committed, so a manual reopen lands in the new profile.
                finish();
            }
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
