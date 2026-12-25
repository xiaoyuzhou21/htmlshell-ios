/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Desktop-JVM tests for the 1.6 .stardock package manifest pure
 * logic: parsing, validation, default-deny permissions, LAN
 * declaration, minAppVersion, theme color and the profiles.json
 * round-trip. The import dialog, ZIP peek and runtime permission
 * gates in MainActivity/Importer are covered by the TESTING.md
 * checklist.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        tests/PackageManifestTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.PackageManifestTest
 * (The test lives in the app package to reach package-private
 * pure-logic helpers.)
 */
public class PackageManifestTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static void checkEq(Object actual, Object expected,
                                String name) {
        if (expected == null ? actual != null
                : !expected.equals(actual)) {
            throw new AssertionError("FAIL: " + name
                    + " expected=" + expected + " actual=" + actual);
        }
        passed++;
        System.out.println("ok - " + name);
    }

    private static String parseError(String json) {
        try {
            PackageManifest.parse(json);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] args) {
        // Full manifest.
        PackageManifest m = PackageManifest.parse("{"
                + "\"formatVersion\":1,"
                + "\"name\":\"星际小游戏\","
                + "\"version\":\"1.2.0\","
                + "\"author\":\"xiaoyuzhou21\","
                + "\"description\":\"联机小游戏\","
                + "\"icon\":\"assets/icon.png\","
                + "\"entry\":\"game/index.html\","
                + "\"permissions\":[\"network\",\"storage\",\"lan\"],"
                + "\"lan\":{\"supported\":true,\"required\":true,"
                + "\"protocol\":\"stardock-lan/1\"},"
                + "\"minAppVersion\":\"1.6\","
                + "\"themeColor\":\"#1B2A4A\""
                + "}");
        checkEq(m.name, "星际小游戏", "name parsed");
        checkEq(m.version, "1.2.0", "version parsed");
        checkEq(m.author, "xiaoyuzhou21", "author parsed");
        checkEq(m.icon, "assets/icon.png", "icon path parsed");
        checkEq(m.entry, "game/index.html", "entry path parsed");
        check(m.hasPermission("network"), "network declared");
        check(m.hasPermission("storage"), "storage declared");
        check(!m.hasPermission("camera"),
                "undeclared camera denied by default");
        check(!m.hasPermission("location"),
                "undeclared location denied by default");
        check(!m.hasPermission("downloads"),
                "undeclared downloads denied by default");
        check(!m.hasPermission(null), "null permission denied");
        check(m.isLan(), "lan badge from lan block");
        check(m.lanRequired, "lan required parsed");
        checkEq(m.lanProtocol, "stardock-lan/1", "lan protocol");
        checkEq(m.themeColor, "#1b2a4a", "theme color normalized");
        check(m.requiresNewerApp("1.5.1"),
                "minAppVersion 1.6 blocks 1.5.1");
        check(!m.requiresNewerApp("1.6"),
                "minAppVersion 1.6 allows 1.6");
        check(!m.requiresNewerApp("1.6.0"),
                "minAppVersion 1.6 allows 1.6.0");
        check(!m.requiresNewerApp("2.0"),
                "minAppVersion 1.6 allows 2.0");

        // Minimal manifest: everything optional except name.
        PackageManifest minimal = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"Bare\"}");
        checkEq(minimal.name, "Bare", "minimal name");
        check(minimal.version == null && minimal.icon == null
                && minimal.entry == null, "minimal optionals null");
        check(!minimal.isLan(), "minimal not lan");
        for (String perm : PackageManifest.ALL_PERMISSIONS) {
            check(!minimal.hasPermission(perm),
                    "minimal denies " + perm);
        }
        check(!minimal.requiresNewerApp("1.0"),
                "no minAppVersion never blocks");

        // lan.supported alone declares the lan permission.
        PackageManifest lanOnly = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"L\","
                        + "\"lan\":{\"supported\":true}}");
        check(lanOnly.hasPermission("lan"),
                "lan.supported declares lan permission");
        check(lanOnly.isLan(), "lan.supported badge");
        PackageManifest lanPerm = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"L\","
                        + "\"permissions\":[\"lan\"]}");
        check(lanPerm.isLan(), "lan permission badge");
        check(!lanPerm.lanSupported, "lan block absent");

        // Unknown permissions grant nothing but are remembered.
        PackageManifest unknown = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"U\","
                        + "\"permissions\":[\"camera\",\"teleport\","
                        + "\"CAMERA\"]}");
        check(unknown.hasPermission("camera"),
                "known permission kept, case-insensitive");
        check(!unknown.hasPermission("teleport"),
                "unknown permission grants nothing");
        checkEq(unknown.unknownPermissions.size(), 1,
                "unknown permission remembered once");
        checkEq(unknown.unknownPermissions.get(0), "teleport",
                "unknown permission name kept");

        // Invalid manifests are refused, never half-parsed.
        checkEq(parseError(null), PackageManifest.ERR_INVALID,
                "null manifest invalid");
        checkEq(parseError(""), PackageManifest.ERR_INVALID,
                "empty manifest invalid");
        checkEq(parseError("not json"), PackageManifest.ERR_INVALID,
                "garbage manifest invalid");
        checkEq(parseError("[]"), PackageManifest.ERR_INVALID,
                "array root invalid");
        checkEq(parseError("{\"name\":\"X\"}"),
                PackageManifest.ERR_INVALID,
                "missing formatVersion invalid");
        checkEq(parseError("{\"formatVersion\":2,\"name\":\"X\"}"),
                PackageManifest.ERR_FORMAT,
                "future formatVersion unsupported");
        checkEq(parseError("{\"formatVersion\":1}"),
                PackageManifest.ERR_INVALID,
                "missing name invalid");
        checkEq(parseError(
                "{\"formatVersion\":1,\"name\":\"  \"}"),
                PackageManifest.ERR_INVALID,
                "blank name invalid");
        checkEq(parseError("{\"formatVersion\":1,\"name\":\"X\","
                        + "\"permissions\":\"network\"}"),
                PackageManifest.ERR_INVALID,
                "permissions must be an array");
        checkEq(parseError("{\"formatVersion\":1,\"name\":\"X\"} x"),
                PackageManifest.ERR_INVALID,
                "trailing garbage invalid");

        // Unsafe icon/entry paths are dropped, not trusted.
        PackageManifest unsafe = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"S\","
                        + "\"icon\":\"../secret.png\","
                        + "\"entry\":\"/etc/passwd\"}");
        check(unsafe.icon == null, "traversal icon dropped");
        check(unsafe.entry == null, "absolute entry dropped");
        PackageManifest dotted = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"S\","
                        + "\"entry\":\"./index.html\"}");
        checkEq(dotted.entry, "index.html",
                "leading ./ normalized");

        // Theme color validation.
        checkEq(PackageManifest.normalizeThemeColor("#abc"),
                "#aabbcc", "short theme color expanded");
        checkEq(PackageManifest.normalizeThemeColor("#A1B2C3"),
                "#a1b2c3", "theme color lowercased");
        check(PackageManifest.normalizeThemeColor("red") == null,
                "named theme color rejected");
        check(PackageManifest.normalizeThemeColor("#12345") == null,
                "bad length theme color rejected");
        check(PackageManifest.normalizeThemeColor("#gggggg") == null,
                "non-hex theme color rejected");

        // Unparseable minAppVersion is ignored, never guessed.
        PackageManifest badMin = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"B\","
                        + "\"minAppVersion\":\"soon\"}");
        check(badMin.minAppVersion == null,
                "unparseable minAppVersion dropped");

        // String escapes survive parsing.
        PackageManifest escaped = PackageManifest.parse(
                "{\"formatVersion\":1,"
                        + "\"name\":\"A \\\"quoted\\\" \\u661f\","
                        + "\"description\":\"line1\\nline2\"}");
        checkEq(escaped.name, "A \"quoted\" 星",
                "escaped name parsed");
        checkEq(escaped.description, "line1\nline2",
                "escaped description parsed");

        // profiles.json round-trip.
        PackageManifest round = PackageManifest.parse(m.toJson());
        checkEq(round.name, m.name, "round-trip name");
        checkEq(round.version, m.version, "round-trip version");
        checkEq(round.author, m.author, "round-trip author");
        checkEq(round.icon, m.icon, "round-trip icon");
        checkEq(round.entry, m.entry, "round-trip entry");
        check(round.hasPermission("network")
                && round.hasPermission("storage")
                && round.hasPermission("lan")
                && !round.hasPermission("camera"),
                "round-trip permissions");
        check(round.isLan() && round.lanRequired,
                "round-trip lan");
        checkEq(round.lanProtocol, m.lanProtocol,
                "round-trip lan protocol");
        checkEq(round.minAppVersion, m.minAppVersion,
                "round-trip minAppVersion");
        checkEq(round.themeColor, m.themeColor,
                "round-trip theme color");
        PackageManifest unknownRound =
                PackageManifest.parse(unknown.toJson());
        checkEq(unknownRound.unknownPermissions.size(), 1,
                "round-trip unknown permission kept");

        // File-name recognition.
        check(PackageManifest.isPackageFileName("game.stardock"),
                ".stardock recognized");
        check(PackageManifest.isPackageFileName("GAME.STARDOCK"),
                ".STARDOCK recognized");
        check(!PackageManifest.isPackageFileName("game.zip"),
                ".zip is not a package name");
        check(!PackageManifest.isPackageFileName(null),
                "null name safe");
        check(PackageManifest.isArchiveFileName("a.zip")
                && PackageManifest.isArchiveFileName("a.stardock")
                && !PackageManifest.isArchiveFileName("a.html"),
                "archive names");

        // Undeclared defaults (plain ZIP/HTML/paste/share): only
        // network+storage baseline, sensitive permissions denied —
        // no manifest never grants more than declaring.
        check(PackageManifest.undeclaredAllows("network")
                && PackageManifest.undeclaredAllows("storage"),
                "undeclared baseline network+storage");
        for (String perm : new String[]{"lan", "camera",
                "microphone", "location", "clipboard", "downloads",
                "notifications", "bogus", null}) {
            check(!PackageManifest.undeclaredAllows(perm),
                    "undeclared denies " + perm);
        }
        PackageManifest plain = PackageManifest.undeclaredDefaults();
        check(plain.undeclared && plain.name == null,
                "undeclared record marked, nameless");
        check(plain.hasPermission("network")
                && plain.hasPermission("storage")
                && !plain.hasPermission("lan") && !plain.isLan(),
                "undeclared record permissions");
        PackageManifest plainRound =
                PackageManifest.parseStored(plain.toJson());
        check(plainRound.undeclared
                && plainRound.hasPermission("network")
                && !plainRound.hasPermission("camera"),
                "undeclared record round-trips via parseStored");
        // A real package manifest may not claim undeclared, and a
        // tampered stored record cannot widen the baseline.
        check(parseError("{\"formatVersion\":1,"
                + "\"undeclared\":true,"
                + "\"permissions\":[\"camera\"]}") != null,
                "package manifest claiming undeclared refused");
        PackageManifest tampered = PackageManifest.parseStored(
                "{\"formatVersion\":1,\"undeclared\":true,"
                + "\"permissions\":[\"camera\",\"lan\"],"
                + "\"lan\":{\"supported\":true}}");
        check(!tampered.hasPermission("camera")
                && !tampered.hasPermission("lan")
                && tampered.hasPermission("network"),
                "tampered undeclared record clamped to baseline");

        System.out.println("PackageManifestTest: " + passed
                + " checks passed");
    }
}
