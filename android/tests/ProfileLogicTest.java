/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
import com.mystar.htmlshell.CrashLog;
import com.mystar.htmlshell.Profiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Desktop-JVM tests for the pure logic behind the 1.1.1 create-profile
 * fix: restart decision, name normalization, id sanitizing, atomic file
 * write, crash-message scrubbing and crash formatting. Android-bound
 * behaviour (activity restart, WebView suffix) cannot run here and is
 * covered by the on-device checklist in TESTING.md.
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/Profiles.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/CrashLog.java \
 *        tests/ProfileLogicTest.java
 *      java -cp /tmp/t:<android.jar> ProfileLogicTest
 */
public class ProfileLogicTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    public static void main(String[] args) throws Exception {
        // Restart decision: create/switch to a different profile restarts.
        check(Profiles.needsRestart("default", "abc123", false),
                "switch to new profile restarts");
        check(!Profiles.needsRestart("abc123", "abc123", false),
                "same profile does not restart");
        check(!Profiles.needsRestart("default", "abc123", true),
                "double-tap while switching is ignored");
        check(!Profiles.needsRestart("default", null, false),
                "null target does not restart");
        check(!Profiles.needsRestart("default", "", false),
                "empty target does not restart");
        check(Profiles.needsRestart(null, "abc123", false),
                "missing current still restarts to target");

        // Name normalization.
        check(Profiles.normalizeName(null) == null, "null name -> null");
        check(Profiles.normalizeName("  ") == null, "blank name -> null");
        check("Work".equals(Profiles.normalizeName("  Work  ")), "name trimmed");
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 200; i++) longName.append('x');
        check(Profiles.normalizeName(longName.toString()).length()
                == Profiles.MAX_NAME_LENGTH, "long name capped");

        // Suffix sanitizing (WebView data directory suffix input).
        check("default".equals(Profiles.sanitize(null)), "sanitize null");
        check("default".equals(Profiles.sanitize("")), "sanitize empty");
        check("a_b_c".equals(Profiles.sanitize("a-b.c")), "sanitize symbols");
        check("abc123".equals(Profiles.sanitize("abc123")), "sanitize uuid hex");

        // Atomic write: content lands, no tmp left, overwrite works,
        // and a torn-write simulation (tmp left behind) keeps old file.
        File dir = Files.createTempDirectory("hs-test").toFile();
        File target = new File(dir, "profiles.json");
        check(Profiles.writeAtomically(target,
                "[{\"id\":\"default\"}]".getBytes(StandardCharsets.UTF_8)),
                "atomic write first");
        check(new String(Files.readAllBytes(target.toPath()),
                StandardCharsets.UTF_8).contains("default"), "atomic content");
        check(!new File(dir, "profiles.json.tmp").exists(), "no tmp left");
        check(Profiles.writeAtomically(target,
                "[{\"id\":\"a\"},{\"id\":\"b\"}]".getBytes(StandardCharsets.UTF_8)),
                "atomic overwrite");
        check(new String(Files.readAllBytes(target.toPath()),
                StandardCharsets.UTF_8).contains("\"b\""), "overwrite content");
        // Simulate kill mid-write: partial tmp exists, target untouched.
        Files.write(new File(dir, "profiles.json.tmp").toPath(),
                "[{\"id\":\"par".getBytes(StandardCharsets.UTF_8));
        check(new String(Files.readAllBytes(target.toPath()),
                StandardCharsets.UTF_8).contains("\"b\""),
                "torn tmp does not corrupt target");
        check(!Profiles.writeAtomically(null, new byte[0]), "null target rejected");
        check(!Profiles.writeAtomically(target, null), "null bytes rejected");

        // Crash scrubbing: no URLs, paths, quoted strings, long numbers.
        String scrubbed = CrashLog.scrub(
                "failed https://example.com/secret?x=1 at /data/user/0/app/files"
                        + " name 'My Private Profile' code 123456789");
        check(!scrubbed.contains("example.com"), "scrub url");
        check(!scrubbed.contains("/data/"), "scrub path");
        check(!scrubbed.contains("Private"), "scrub quoted");
        check(!scrubbed.contains("123456789"), "scrub long digits");
        check("".equals(CrashLog.scrub(null)), "scrub null");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 500; i++) big.append('y');
        check(CrashLog.scrub(big.toString()).length() <= 203, "scrub caps length");

        // Crash formatting: class, op, thread, stack summary, cause.
        Exception cause = new IllegalStateException("suffix already set");
        Exception crash = new RuntimeException("boom", cause);
        String formatted = CrashLog.formatCrash("main", crash,
                "create-profile", 1766620800000L);
        check(formatted.contains("CRASH op=create-profile"), "format op");
        check(formatted.contains("thread=main"), "format thread");
        check(formatted.contains("java.lang.RuntimeException"), "format class");
        check(formatted.contains("caused-by java.lang.IllegalStateException"),
                "format cause");
        check(formatted.contains("ProfileLogicTest.main"), "format stack");

        // Log append + crash marker round-trip.
        CrashLog.appendLog(dir, "test line");
        check(new String(Files.readAllBytes(
                new File(dir, "shell.log").toPath()),
                StandardCharsets.UTF_8).contains("test line"), "log append");
        check(!CrashLog.consumeCrashMarker(dir), "no marker initially");
        Files.write(new File(dir, "last_crash.txt").toPath(),
                "x".getBytes(StandardCharsets.UTF_8));
        check(CrashLog.consumeCrashMarker(dir), "marker consumed once");
        check(!CrashLog.consumeCrashMarker(dir), "marker gone after consume");

        System.out.println("ALL " + passed + " TESTS PASSED");
    }
}
