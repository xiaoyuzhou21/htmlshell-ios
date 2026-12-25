/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * PolyForm Noncommercial License 1.0.0 — personal use free,
 * commercial use requires the author's written permission.
 */
package com.mystar.htmlshell;

import org.json.JSONObject;

/**
 * Desktop-JVM tests for the background-sync scheduler's pure
 * logic (interval clamping, stable job ids, registration JSON
 * round-trip, https-only host fetch gate). Android types are
 * on the classpath via android.jar; only pure statics run.
 *
 * Run: javac -encoding UTF-8 -cp $ANDROID_HOME/platforms/android-34/android.jar \
 *        -d /tmp/t app/src/main/java/com/mystar/htmlshell/SyncScheduler.java \
 *        app/src/main/java/com/mystar/htmlshell/SyncJobService.java \
 *        tests/WidgetsSyncTest.java
 *      java -cp /tmp/t:$ANDROID_HOME/platforms/android-34/android.jar \
 *        com.mystar.htmlshell.WidgetsSyncTest
 * (org.json stubs in android.jar throw at runtime, so the JSON
 * checks are skipped when the stub is detected.)
 */
public class WidgetsSyncTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    public static void main(String[] args) throws Exception {
        check(SyncScheduler.clampIntervalMinutes(1) == 15,
                "interval floor 15 (JobScheduler periodic minimum)");
        check(SyncScheduler.clampIntervalMinutes(60) == 60,
                "interval passthrough");
        check(SyncScheduler.clampIntervalMinutes(99999) == 1440,
                "interval ceiling 1440");

        int a = SyncScheduler.jobId("profile-a", "sync");
        check(a == SyncScheduler.jobId("profile-a", "sync"),
                "job id stable");
        check(a != SyncScheduler.jobId("profile-b", "sync"),
                "job id per profile");
        check(a != SyncScheduler.jobId("profile-a", "other"),
                "job id per tag");
        check(a > 0, "job id positive");

        check("error".equals(
                SyncScheduler.fetchSyncUrl("http://example.com/")),
                "host fetch https only");
        check("error".equals(
                SyncScheduler.fetchSyncUrl("not a url")),
                "host fetch rejects garbage");

        try {
            SyncScheduler.Registration r =
                    new SyncScheduler.Registration();
            r.profileId = "p1";
            r.tag = "daily";
            r.url = "https://api.example.com/sync";
            r.intervalMinutes = 30;
            r.requiresCharging = true;
            JSONObject json = r.toJson();
            SyncScheduler.Registration back =
                    SyncScheduler.Registration.fromJson(json);
            check("p1".equals(back.profileId)
                    && "daily".equals(back.tag)
                    && back.intervalMinutes == 30
                    && back.requiresNetwork
                    && back.requiresCharging,
                    "registration JSON round-trip");
        } catch (RuntimeException stub) {
            System.out.println("skip - org.json stub in android.jar");
        }

        System.out.println("WidgetsSyncTest: " + passed + " passed");
    }
}
