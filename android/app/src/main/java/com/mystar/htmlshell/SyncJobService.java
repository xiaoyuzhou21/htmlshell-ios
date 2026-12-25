/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * PolyForm Noncommercial License 1.0.0 — personal use free,
 * commercial use requires the author's written permission.
 */
package com.mystar.htmlshell;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.PersistableBundle;

/**
 * JobScheduler entry point for StarDock API v2 backgroundSync.
 * The OS starts the app process for this service even when the
 * user has not opened StarDock; the periodic schedule itself
 * is owned by the system (see SyncScheduler). Work is short:
 * optional https GET to the registered endpoint, then queue
 * the fired event for the page to pull on next open. Page JS
 * is never executed in the background.
 */
public class SyncJobService extends JobService {
    private volatile Thread worker;

    @Override
    public boolean onStartJob(JobParameters params) {
        PersistableBundle extras = params.getExtras();
        final String profileId = extras == null ? "?"
                : extras.getString("profileId", "?");
        final String tag = extras == null ? ""
                : extras.getString("tag", "");
        final String url = extras == null ? ""
                : extras.getString("url", "");
        worker = new Thread(() -> {
            String status = "fired";
            if (url != null && !url.isEmpty()) {
                status = SyncScheduler.fetchSyncUrl(url);
            }
            SyncScheduler.recordFired(
                    getApplicationContext(), profileId, tag, status);
            jobFinished(params, false);
        }, "stardock-sync-job");
        worker.start();
        return true; // work continues on the worker thread
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread t = worker;
        if (t != null) t.interrupt();
        return true; // ask the system to reschedule
    }
}
