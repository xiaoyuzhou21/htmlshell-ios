/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.Arrays;

/**
 * Desktop-JVM tests for the window.StarDock capability helpers
 * (haptic patterns, vibrate clamping, openExternal allow-list)
 * and share-card links. ShellBridge/ShareCard reference Android
 * types, so android.jar is on the classpath (only pure static
 * methods run).
 *
 * Run: javac -encoding UTF-8 -cp $ANDROID_HOME/platforms/android-34/android.jar \
 *        -d /tmp/t app/src/main/java/com/mystar/htmlshell/ShellBridge.java \
 *        app/src/main/java/com/mystar/htmlshell/ShareCard.java \
 *        tests/StarDockApiTest.java
 *      java -cp /tmp/t:$ANDROID_HOME/platforms/android-34/android.jar \
 *        com.mystar.htmlshell.StarDockApiTest
 */
public class StarDockApiTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    public static void main(String[] args) {
        // Haptics: known styles, unknown falls back to light.
        check(Arrays.equals(ShellBridge.hapticPattern("light"),
                new long[]{0, 12}), "haptic light");
        check(Arrays.equals(ShellBridge.hapticPattern("HEAVY"),
                new long[]{0, 45}), "haptic heavy case-insensitive");
        check(Arrays.equals(ShellBridge.hapticPattern("success"),
                new long[]{0, 15, 60, 25}), "haptic success");
        check(Arrays.equals(ShellBridge.hapticPattern(null),
                ShellBridge.hapticPattern("light")), "haptic null");
        check(Arrays.equals(ShellBridge.hapticPattern("bogus"),
                ShellBridge.hapticPattern("light")), "haptic unknown");

        // Vibrate: single, pattern, clamping, garbage.
        check(Arrays.equals(ShellBridge.parseVibratePattern("200"),
                new long[]{0, 200}), "vibrate single");
        check(Arrays.equals(
                ShellBridge.parseVibratePattern("100,50,100"),
                new long[]{0, 100, 50, 100}), "vibrate pattern");
        check(Arrays.equals(ShellBridge.parseVibratePattern("0"),
                new long[]{0, 0}), "vibrate cancel");
        check(Arrays.equals(ShellBridge.parseVibratePattern("99999"),
                new long[]{0, 2000}), "vibrate entry clamp");
        long[] total = ShellBridge.parseVibratePattern(
                "2000,2000,2000,2000");
        long sum = 0;
        for (long v : total) sum += v;
        check(sum <= 5000, "vibrate total clamp");
        check(ShellBridge.parseVibratePattern("abc") == null,
                "vibrate garbage refused");
        check(ShellBridge.parseVibratePattern("") == null,
                "vibrate empty refused");
        check(ShellBridge.parseVibratePattern(null) == null,
                "vibrate null refused");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 40; i++) many.append("10,");
        check(ShellBridge.parseVibratePattern(many.toString()).length
                <= 17, "vibrate entry count clamp");

        // openExternal allow-list.
        check(ShellBridge.isHttpUrl("https://example.com/x?y=1"),
                "url https ok");
        check(ShellBridge.isHttpUrl("http://sub.example.co.uk"),
                "url http ok");
        check(ShellBridge.isHttpUrl("https://localhost:8080/a"),
                "url localhost ok");
        check(!ShellBridge.isHttpUrl("javascript:alert(1)"),
                "url javascript refused");
        check(!ShellBridge.isHttpUrl("file:///etc/passwd"),
                "url file refused");
        check(!ShellBridge.isHttpUrl("intent://x#Intent;end"),
                "url intent refused");
        check(!ShellBridge.isHttpUrl("https://exa mple.com"),
                "url space refused");
        check(!ShellBridge.isHttpUrl("https://"),
                "url no host refused");
        check(!ShellBridge.isHttpUrl(null), "url null refused");

        // Share-card links.
        check(ShareCard.linkFor(null).equals(ShareCard.SHARE_BASE),
                "share link local");
        check(ShareCard.linkFor("  ").equals(ShareCard.SHARE_BASE),
                "share link blank id");
        check(ShareCard.linkFor("game-1").equals(
                ShareCard.SHARE_BASE + "?id=game-1"),
                "share link catalog id");
        check(ShareCard.linkFor("a b&c").contains("id=a+b%26c"),
                "share link id encoded");

        System.out.println(passed + " checks passed");
    }
}
