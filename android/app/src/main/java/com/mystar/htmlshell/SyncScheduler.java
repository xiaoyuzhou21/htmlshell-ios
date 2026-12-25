/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * PolyForm Noncommercial License 1.0.0 — personal use free,
 * commercial use requires the author's written permission.
 */
package com.mystar.htmlshell;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PersistableBundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * System-level background sync for StarDock API v2
 * (window.StarDock.backgroundSync).
 *
 * The build chain is javac + aapt2 with no AndroidX/Gradle, so
 * WorkManager (an AndroidX library) cannot be linked without
 * vendoring it. This uses the platform JobScheduler directly —
 * the same system service WorkManager delegates to on modern
 * Android: periodic jobs with network/charging constraints,
 * persisted across reboot (RECEIVE_BOOT_COMPLETED), woken by
 * the OS even when the app process is dead. The system only
 * guarantees "not before the interval, constraints met"; OEM
 * battery policy can delay further. That is stated in
 * docs/capability-api.md, not hidden.
 *
 * When a job fires, the host (SyncJobService) optionally GETs
 * the registered https endpoint — page JS never runs in the
 * background — and queues a {tag, firedAt, source, status}
 * event that the page pulls via backgroundSync.onSync() on
 * next open. Registrations and the pending queue live in
 * SharedPreferences so they survive process death.
 */
final class SyncScheduler {
    static final String PREFS = "stardock-sync";
    private static final String KEY_REGS = "registrations";
    private static final String KEY_PENDING = "pending";
    private static final String KEY_LEGACY_TAGS = "tags";
    static final int MIN_INTERVAL_MINUTES = 15;
    static final int MAX_INTERVAL_MINUTES = 1440;
    private static final int MAX_PENDING = 64;

    private SyncScheduler() {}

    static int clampIntervalMinutes(int minutes) {
        if (minutes < MIN_INTERVAL_MINUTES) return MIN_INTERVAL_MINUTES;
        return Math.min(minutes, MAX_INTERVAL_MINUTES);
    }

    /** Stable job id per (profile, tag); kept clear of small ids
     *  other features might use. */
    static int jobId(String profileId, String tag) {
        int h = (String.valueOf(profileId) + "\u0000"
                + String.valueOf(tag)).hashCode() & 0x3fffffff;
        return 0x5d000000 + (h % 0x00fffff0);
    }

    static final class Registration {
        String profileId;
        String tag;
        String url = "";
        int intervalMinutes = 60;
        boolean requiresNetwork = true;
        boolean requiresCharging;
        long registeredAt;
        long lastFiredAt;
        String lastStatus = "";

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("profileId", profileId);
            o.put("tag", tag);
            o.put("url", url);
            o.put("minIntervalMinutes", intervalMinutes);
            o.put("requiresNetwork", requiresNetwork);
            o.put("requiresCharging", requiresCharging);
            o.put("registeredAt", registeredAt);
            o.put("lastFiredAt", lastFiredAt);
            o.put("lastStatus", lastStatus);
            return o;
        }

        static Registration fromJson(JSONObject o) {
            Registration r = new Registration();
            r.profileId = o.optString("profileId", "?");
            r.tag = o.optString("tag", "");
            r.url = o.optString("url", "");
            r.intervalMinutes = clampIntervalMinutes(
                    o.optInt("minIntervalMinutes", 60));
            r.requiresNetwork = o.optBoolean("requiresNetwork", true);
            r.requiresCharging = o.optBoolean("requiresCharging", false);
            r.registeredAt = o.optLong("registeredAt", 0);
            r.lastFiredAt = o.optLong("lastFiredAt", 0);
            r.lastStatus = o.optString("lastStatus", "");
            return r;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized List<Registration> registrations(Context ctx) {
        List<Registration> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(
                    prefs(ctx).getString(KEY_REGS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                Registration r = Registration.fromJson(
                        arr.getJSONObject(i));
                if (!r.tag.isEmpty()) out.add(r);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static synchronized void saveRegistrations(
            Context ctx, List<Registration> regs) {
        try {
            JSONArray arr = new JSONArray();
            for (Registration r : regs) arr.put(r.toJson());
            prefs(ctx).edit().putString(KEY_REGS, arr.toString())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /** Register (or replace) and hand the schedule to the OS.
     *  Returns false only when JobScheduler refuses the job. */
    static synchronized boolean register(Context ctx, Registration reg) {
        reg.intervalMinutes = clampIntervalMinutes(reg.intervalMinutes);
        if (reg.registeredAt == 0) {
            reg.registeredAt = System.currentTimeMillis();
        }
        List<Registration> regs = registrations(ctx);
        regs.removeIf(r -> r.profileId.equals(reg.profileId)
                && r.tag.equals(reg.tag));
        regs.add(reg);
        saveRegistrations(ctx, regs);
        return schedule(ctx, reg);
    }

    static synchronized boolean schedule(Context ctx, Registration reg) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return false;
            long periodMs = reg.intervalMinutes * 60_000L;
            PersistableBundle extras = new PersistableBundle();
            extras.putString("profileId", reg.profileId);
            extras.putString("tag", reg.tag);
            extras.putString("url", reg.url == null ? "" : reg.url);
            JobInfo.Builder b = new JobInfo.Builder(
                    jobId(reg.profileId, reg.tag),
                    new ComponentName(ctx, SyncJobService.class))
                    .setPeriodic(periodMs, Math.min(periodMs / 2,
                            15 * 60_000L))
                    .setPersisted(true)
                    .setExtras(extras);
            if (reg.requiresNetwork) {
                b.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            }
            if (reg.requiresCharging) b.setRequiresCharging(true);
            return js.schedule(b.build())
                    == JobScheduler.RESULT_SUCCESS;
        } catch (Throwable e) {
            return false;
        }
    }

    static synchronized boolean unregister(
            Context ctx, String profileId, String tag) {
        List<Registration> regs = registrations(ctx);
        boolean removed = regs.removeIf(
                r -> r.profileId.equals(profileId)
                        && r.tag.equals(tag));
        if (removed) saveRegistrations(ctx, regs);
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(jobId(profileId, tag));
        } catch (Throwable ignored) {
        }
        return removed;
    }

    /** Re-arm every registration (app start / upgrade): periodic
     *  persisted jobs survive reboot on their own, this covers
     *  jobs lost to force-stop or OEM cleanup. */
    static synchronized void rescheduleAll(Context ctx) {
        for (Registration r : registrations(ctx)) schedule(ctx, r);
    }

    /** Legacy pre-system-schedule tags ("profile:tag" set): fold
     *  them into real registrations once, then clear the set. */
    static synchronized void migrateLegacyTags(Context ctx) {
        SharedPreferences p = prefs(ctx);
        java.util.Set<String> tags = p.getStringSet(KEY_LEGACY_TAGS, null);
        if (tags == null || tags.isEmpty()) return;
        for (String entry : new ArrayList<>(tags)) {
            int colon = entry.indexOf(':');
            if (colon <= 0 || colon == entry.length() - 1) continue;
            Registration r = new Registration();
            r.profileId = entry.substring(0, colon);
            r.tag = entry.substring(colon + 1);
            register(ctx, r);
        }
        p.edit().remove(KEY_LEGACY_TAGS).apply();
    }

    /** Record a firing: update the registration's last-fired
     *  fields and queue the event for the page to pull. */
    static synchronized void recordFired(Context ctx, String profileId,
                                         String tag, String status) {
        long now = System.currentTimeMillis();
        List<Registration> regs = registrations(ctx);
        for (Registration r : regs) {
            if (r.profileId.equals(profileId) && r.tag.equals(tag)) {
                r.lastFiredAt = now;
                r.lastStatus = status == null ? "" : status;
            }
        }
        saveRegistrations(ctx, regs);
        try {
            JSONArray pending = new JSONArray(
                    prefs(ctx).getString(KEY_PENDING, "[]"));
            JSONObject event = new JSONObject();
            event.put("profileId", profileId);
            event.put("tag", tag);
            event.put("firedAt", now);
            event.put("source", "job-scheduler");
            event.put("status", status == null ? "" : status);
            pending.put(event);
            while (pending.length() > MAX_PENDING) pending.remove(0);
            prefs(ctx).edit()
                    .putString(KEY_PENDING, pending.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** Pending events for one profile; drained on read. */
    static synchronized JSONArray drainPending(
            Context ctx, String profileId) {
        JSONArray out = new JSONArray();
        try {
            JSONArray pending = new JSONArray(
                    prefs(ctx).getString(KEY_PENDING, "[]"));
            JSONArray keep = new JSONArray();
            for (int i = 0; i < pending.length(); i++) {
                JSONObject e = pending.getJSONObject(i);
                if (profileId.equals(e.optString("profileId"))) {
                    JSONObject copy = new JSONObject(e.toString());
                    copy.remove("profileId");
                    out.put(copy);
                } else {
                    keep.put(e);
                }
            }
            prefs(ctx).edit()
                    .putString(KEY_PENDING, keep.toString()).apply();
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Host-side sync GET. Returns "http-<code>" or "error".
     *  https only (enforced again here, not just in JS). */
    static String fetchSyncUrl(String url) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            if (!"https".equalsIgnoreCase(u.getProtocol())) {
                return "error";
            }
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(10_000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "StarDock-Sync");
            int code = conn.getResponseCode();
            try (InputStream in = code >= 400
                    ? conn.getErrorStream() : conn.getInputStream()) {
                if (in != null) {
                    byte[] buf = new byte[4096];
                    int total = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 64 * 1024) break;
                    }
                }
            } catch (Throwable ignored) {
            }
            return "http-" + code;
        } catch (Throwable e) {
            return "error";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
