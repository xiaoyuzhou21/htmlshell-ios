/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Desktop-JVM tests for PermissionCore (fine-grained permissions,
 * same semantics as api/permission-core.js).
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/PermissionCore.java \
 *        tests/PermissionCoreTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.PermissionCoreTest
 */
public class PermissionCoreTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static Set<String> set(String... items) {
        return new LinkedHashSet<>(Arrays.asList(items));
    }

    public static void main(String[] args) {
        check(PermissionCore.PERMISSIONS.length == 16, "16 permissions");
        check("secureStore".equals(
                PermissionCore.canonical("SECURESTORE")),
                "canonical camelCase");
        check(PermissionCore.canonical("bogus") == null,
                "canonical unknown null");

        Set<String> declared = set("network", "storage", "camera",
                "location");
        Map<String, Boolean> granted = new HashMap<>();
        granted.put("camera", false);
        check(PermissionCore.effective(declared, granted)
                        .equals(set("network", "storage", "location")),
                "effective = declared ∩ granted");
        check(PermissionCore.effective(null, null).isEmpty(),
                "missing/corrupt declared = zero permissions");
        check(!PermissionCore.allows(null, null, "network"),
                "missing/corrupt declared denies network");
        check(PermissionCore.effective(set(), null).isEmpty(),
                "declared empty means nothing");

        Map<String, String> tiers =
                PermissionCore.defaultTiers(declared);
        check("prompt".equals(PermissionCore.decide(declared, granted,
                        tiers, "location", new HashSet<>())),
                "once tier prompts");
        check("deny".equals(PermissionCore.decide(declared, granted,
                        tiers, "camera", new HashSet<>())),
                "revoked denies");
        check("allow".equals(PermissionCore.decide(declared, null,
                        null, "camera", null)),
                "legacy tier always");
        Set<String> approved = new HashSet<>(Arrays.asList("clipboard"));
        check("allow".equals(PermissionCore.decide(set("clipboard"),
                        null, PermissionCore.defaultTiers(
                                set("clipboard")),
                        "clipboard", approved)),
                "session approved allows");

        List<String> allow = PermissionCore.normalizeAllowlist(
                Arrays.asList("API.Example.com", "*.cdn.example.com",
                        "bad host!", "localhost"));
        check(allow.equals(Arrays.asList("api.example.com",
                        "*.cdn.example.com")),
                "allowlist normalize");
        check(PermissionCore.hostMatches("x.cdn.example.com", allow),
                "wildcard one level");
        check(!PermissionCore.hostMatches("a.b.cdn.example.com", allow),
                "wildcard not two levels");
        check(PermissionCore.networkAllowed(set("network"), null,
                        Arrays.asList("api.example.com"), null,
                        "api.example.com"),
                "allowlisted host");
        check(!PermissionCore.networkAllowed(set("network"), null,
                        Arrays.asList("api.example.com"), null,
                        "evil.example.com"),
                "non-allowlisted blocked");
        check(PermissionCore.networkAllowed(set("network"), null,
                        Arrays.asList("api.example.com"),
                        Arrays.asList("evil.example.com"),
                        "evil.example.com"),
                "user allowlist separate");

        PermissionCore.Diff diff = PermissionCore.diff(
                set("network", "camera"), set("network", "location"),
                null, Arrays.asList("api.example.com"));
        check(diff.added.equals(Arrays.asList("location"))
                        && diff.removed.equals(Arrays.asList("camera"))
                        && diff.addedSensitive.equals(
                                Arrays.asList("location"))
                        && "tightened".equals(diff.allowlistChange),
                "diff added/removed/tightened");

        String entry = PermissionCore.encodeLog(1000000, "use",
                "location", null, "allow", "coords 31.2 SECRET");
        check(!entry.contains("31.2"), "log detail sanitized");
        List<String> log = PermissionCore.appendLog(null, entry, 1000000);
        check(log.size() == 1, "log append");
        check(PermissionCore.pruneLog(log,
                        1000000 + PermissionCore.LOG_RETENTION_MS + 1)
                        .isEmpty(),
                "log 90d retention");

        Map<String, Boolean> revoked = PermissionCore.revoke(
                declared, granted, "sensitive", null);
        check(revoked.get("network") && !revoked.get("location"),
                "revoke sensitive keeps baseline");
        check(!PermissionCore.revoke(declared, granted, "app", null)
                        .get("network"),
                "revoke app");

        System.out.println("PermissionCoreTest: " + passed
                + " passed, 0 failed");
    }
}
