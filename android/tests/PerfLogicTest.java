/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.nio.charset.StandardCharsets;

/**
 * Desktop-JVM tests for the 1.3 pure logic: perf tiers / blur policy,
 * suspended-preview store policy, import safety fuses, local-site
 * ETag + charset sniffing, download filename sanitizing and capture
 * URI name checks. Android-bound behaviour (PixelCopy, RenderEffect,
 * MediaStore, SAF) is covered by the TESTING.md checklist.
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/PerfPolicy.java \
 *        app/src/main/java/com/mystar/htmlshell/SuspendedStore.java \
 *        app/src/main/java/com/mystar/htmlshell/Importer.java \
 *        app/src/main/java/com/mystar/htmlshell/LocalSite.java \
 *        app/src/main/java/com/mystar/htmlshell/ShellBridge.java \
 *        app/src/main/java/com/mystar/htmlshell/CaptureProvider.java \
 *        app/src/main/java/com/mystar/htmlshell/Profiles.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/CrashLog.java \
 *        tests/PerfLogicTest.java
 *      java -cp /tmp/t:<android.jar> com.mystar.htmlshell.PerfLogicTest
 * (The test lives in the app package to reach package-private
 *  pure-logic helpers.)
 */
public class PerfLogicTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    public static void main(String[] args) throws Exception {
        // Perf tiers.
        check(PerfPolicy.tier(true, 8L << 30, 8) == 0, "lowRam -> tier0");
        check(PerfPolicy.tier(false, 2L << 30, 8) == 0, "2GB -> tier0");
        check(PerfPolicy.tier(false, 4L << 30, 8) == 1, "4GB -> tier1");
        check(PerfPolicy.tier(false, 8L << 30, 8) == 2, "8GB/8core -> tier2");
        check(PerfPolicy.tier(false, 8L << 30, 4) == 1, "8GB/4core -> tier1");
        check(!PerfPolicy.useBackdropBlur(30, 2, false), "API30 no blur");
        check(PerfPolicy.useBackdropBlur(31, 1, false), "API31 tier1 blur");
        check(!PerfPolicy.useBackdropBlur(34, 0, false), "tier0 no blur");
        check(!PerfPolicy.useBackdropBlur(34, 2, true), "powerSave no blur");
        check(PerfPolicy.backdropBlurDp(2, false) == 22, "settled blur 22");
        check(PerfPolicy.backdropBlurDp(1, false) == 18, "tier1 blur 18");
        check(PerfPolicy.backdropBlurDp(2, true) < 22, "animating blur lower");
        check(PerfPolicy.dockStaggerMs(0) == 0, "tier0 no stagger");
        check(!PerfPolicy.offscreenPreRaster(0), "tier0 no pre-raster");
        check(PerfPolicy.snapshotWidthPx(1, 4000) == 480, "snapshot cap 480");
        check(PerfPolicy.snapshotWidthPx(0, 4000) == 360, "snapshot tier0 360");
        check(PerfPolicy.snapshotWidthPx(1, 300) == 300, "snapshot small view");
        check(PerfPolicy.webViewKernelOld(80), "kernel 80 old");
        check(!PerfPolicy.webViewKernelOld(120), "kernel 120 fine");
        check(!PerfPolicy.webViewKernelOld(-1), "kernel unknown not old");
        check(PerfPolicy.parseMajorVersion("120.0.6099.43") == 120,
                "parse major");
        check(PerfPolicy.parseMajorVersion("x") == -1, "parse major bad");
        check(PerfPolicy.parseMajorVersion(null) == -1, "parse major null");
        // 1.8.2 perf budgets.
        check(PerfPolicy.backdropCaptureScale(2) == 0.22f,
                "backdrop scale tier2 0.22");
        check(PerfPolicy.backdropCaptureScale(1) == 0.16f,
                "backdrop scale tier1 0.16");
        double areaRatio = Math.pow(
                PerfPolicy.backdropCaptureScale(1) / 0.22f, 2);
        check(areaRatio < 0.55,
                "backdrop pixels cut >45% vs 1.8.1");
        check(PerfPolicy.thumbCacheMaxEntries(0)
                < PerfPolicy.thumbCacheMaxEntries(1),
                "thumb cache bounded by tier");
        check(PerfPolicy.profileIconCacheMaxEntries(1) == 32,
                "icon cache cap 32");
        check(PerfPolicy.localSitePathCacheMax() == 512,
                "localsite path cache cap");
        check(PerfPolicy.sheetStaggerMaxRows() == 16,
                "sheet stagger row cap");

        // Perf modes + thermal caps.
        check(PerfPolicy.clampMode(99) == PerfPolicy.MODE_PERFORMANCE,
                "mode clamp high");
        check(PerfPolicy.clampMode(-5) == PerfPolicy.MODE_BALANCED,
                "mode clamp bad -> balanced");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_NONE,
                false, 2) == 2, "perf cool flagship full");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_LIGHT,
                false, 2) == 2, "light thermal keeps perf");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_MODERATE,
                false, 2) == 1, "moderate caps to balanced");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_SEVERE,
                false, 2) == 0, "severe caps to eco");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_CRITICAL,
                false, 2) == 0, "critical caps to eco");
        check(PerfPolicy.effectiveLevel(1, PerfPolicy.THERMAL_SEVERE,
                false, 2) == 0, "balanced severe -> eco");
        check(PerfPolicy.effectiveLevel(0, PerfPolicy.THERMAL_NONE,
                false, 2) == 0, "eco stays eco");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_UNKNOWN,
                false, 2) == 2, "unknown thermal (API28) no cap");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_NONE,
                true, 2) == 0, "powerSave caps to eco");
        check(PerfPolicy.effectiveLevel(2, PerfPolicy.THERMAL_NONE,
                false, 0) == 1, "tier0 perf capped balanced");
        check(PerfPolicy.downgradeReason(2, PerfPolicy.THERMAL_SEVERE,
                false, 2) == PerfPolicy.REASON_THERMAL_SEVERE,
                "reason severe");
        check(PerfPolicy.downgradeReason(2, PerfPolicy.THERMAL_NONE,
                true, 2) == PerfPolicy.REASON_POWER_SAVE,
                "reason powerSave");
        check(PerfPolicy.downgradeReason(1, PerfPolicy.THERMAL_NONE,
                false, 2) == PerfPolicy.REASON_NONE, "reason none");
        // Mode budgets: eco sheds decoration, perf releases, balanced legacy.
        check(!PerfPolicy.useBackdropBlur(34, 2, 0, 0), "eco no blur");
        check(PerfPolicy.useBackdropBlur(34, 2, 2, 0), "perf blur");
        check(!PerfPolicy.useBackdropBlur(34, 2, 2, 3),
                "severe no blur even perf");
        check(PerfPolicy.backdropCaptureScale(2, 0, 0) == 0f,
                "eco no capture");
        check(PerfPolicy.backdropCaptureScale(2, 2, 0) == 0.28f,
                "perf capture 0.28");
        check(PerfPolicy.backdropCaptureScale(2, 1, 0) == 0.22f,
                "balanced capture legacy");
        check(PerfPolicy.backdropCaptureScale(2, 2, 1) < 0.28f,
                "light thermal shrinks capture");
        check(PerfPolicy.glassCaptureMinIntervalMs(0, 0) == -1L,
                "eco glass never");
        check(PerfPolicy.glassCaptureMinIntervalMs(2, 3) == -1L,
                "severe glass never");
        check(PerfPolicy.glassCaptureMinIntervalMs(1, 2)
                > PerfPolicy.glassCaptureMinIntervalMs(1, 0),
                "moderate glass slower");
        check(PerfPolicy.backdropBlurDp(2, false, 0) == 0, "eco blur 0");
        check(PerfPolicy.backdropBlurDp(2, false, 2) == 24,
                "perf blur 24");
        check(PerfPolicy.backdropBlurDp(2, false, 1) == 22,
                "balanced blur legacy");
        check(PerfPolicy.dockStaggerMs(2, 0) == 0, "eco no stagger");
        check(PerfPolicy.dockExpandMs(2, 0)
                < PerfPolicy.dockExpandMs(2, 1), "eco expand shorter");
        check(PerfPolicy.sheetStaggerMaxRows(0) == 0, "eco sheet rows 0");
        check(PerfPolicy.sheetStaggerMaxRows(1) == 16,
                "balanced sheet rows legacy");
        check(!PerfPolicy.decorAnimations(0, 0), "eco no decor anim");
        check(PerfPolicy.decorAnimations(2, 1), "perf decor anim");
        check(!PerfPolicy.offscreenPreRaster(2, 0), "eco no preraster");
        check(PerfPolicy.offscreenPreRaster(2, 2), "perf preraster");
        check(!PerfPolicy.offscreenPreRaster(0, 2),
                "tier0 no preraster even perf");
        check(PerfPolicy.snapshotWidthPx(2, 4000, 0) == 320,
                "eco snapshot 320");
        check(PerfPolicy.snapshotWidthPx(2, 4000, 2) == 560,
                "perf snapshot 560");
        check(PerfPolicy.snapshotWidthPx(2, 4000, 1) == 480,
                "balanced snapshot legacy");
        check(PerfPolicy.snapshotAllowed(3), "severe snapshot allowed");
        check(!PerfPolicy.snapshotAllowed(4), "critical snapshot skipped");
        check(PerfPolicy.thumbCacheMaxEntries(2, 0)
                < PerfPolicy.thumbCacheMaxEntries(2, 1)
                && PerfPolicy.thumbCacheMaxEntries(2, 1)
                < PerfPolicy.thumbCacheMaxEntries(2, 2),
                "thumb cache ladder");
        check(PerfPolicy.profileIconCacheMaxEntries(2, 0)
                < PerfPolicy.profileIconCacheMaxEntries(2, 2),
                "icon cache ladder");
        check(PerfPolicy.localSitePathCacheMax(0) == 256
                && PerfPolicy.localSitePathCacheMax(1) == 512
                && PerfPolicy.localSitePathCacheMax(2) == 1024,
                "path cache ladder");
        check(PerfPolicy.webCacheMode(0) == 1, "eco cache-else-network");
        check(PerfPolicy.webCacheMode(1) == -1
                && PerfPolicy.webCacheMode(2) == -1,
                "balanced/perf cache default");
        check(!PerfPolicy.mediaAutoplayAllowed(0), "eco no autoplay");
        check(PerfPolicy.mediaAutoplayAllowed(1), "balanced autoplay");
        check(!PerfPolicy.shouldPrewarm(2, 0, 0, false),
                "eco no prewarm");
        check(PerfPolicy.shouldPrewarm(2, 2, 0, false), "perf prewarm");
        check(PerfPolicy.shouldPrewarm(2, 1, -1, false),
                "unknown thermal prewarm ok");
        check(!PerfPolicy.shouldPrewarm(2, 2, 2, false),
                "moderate no prewarm");
        check(!PerfPolicy.shouldPrewarm(2, 2, 0, true),
                "powerSave no prewarm");
        check(PerfPolicy.importProgressIntervalMs(0)
                > PerfPolicy.importProgressIntervalMs(1),
                "eco import progress slower");
        check(PerfPolicy.updateCheckDelayMs(0) == -1L,
                "eco skips silent update check");
        check(PerfPolicy.backgroundPauseTimers(0, 0),
                "eco background timers paused");
        check(!PerfPolicy.backgroundPauseTimers(1, 0),
                "balanced background timers legacy");
        check(PerfPolicy.backgroundPauseTimers(2, 3),
                "severe background timers paused");

        // Suspended store policy.
        check(SuspendedStore.evictionCount(15, 12) == 3, "evict 3 over cap");
        check(SuspendedStore.evictionCount(5, 12) == 0, "no evict under cap");
        check("abc123.jpg".equals(SuspendedStore.snapshotNameFor("abc123")),
                "snapshot name");
        check(SuspendedStore.snapshotNameFor("../evil").indexOf('/') < 0,
                "snapshot name sanitized");
        check(SuspendedStore.normalizeTitle("  hello   world ")
                .equals("hello world"), "title normalized");
        check(SuspendedStore.normalizeTitle("   ") == null, "blank title null");
        check(SuspendedStore.normalizeTitle(null) == null, "null title null");

        // Import safety.
        check(Importer.isSafeRelativePath("index.html"), "safe index");
        check(Importer.isSafeRelativePath("a/b/c.js"), "safe nested");
        check(!Importer.isSafeRelativePath("../evil"), "reject dotdot");
        check(!Importer.isSafeRelativePath("a/../../evil"), "reject nested dotdot");
        check(!Importer.isSafeRelativePath("/abs/path"), "reject absolute");
        check(!Importer.isSafeRelativePath("C:/windows"), "reject drive");
        check(!Importer.isSafeRelativePath(""), "reject empty");
        check(!Importer.isSafeRelativePath(null), "reject null");
        // Desktop sanitizeEntryPath alignment (audit P2).
        check(!Importer.isSafeRelativePath("CON.html"),
                "reject reserved name");
        check(!Importer.isSafeRelativePath("a/nul"),
                "reject reserved segment");
        check(!Importer.isSafeRelativePath("index.html:ads"),
                "reject ADS colon");
        check(!Importer.isSafeRelativePath(".. /evil"),
                "reject trailing-space dotdot");
        check(!Importer.isSafeRelativePath("a/b. "),
                "reject trailing dot/space");
        check(!Importer.isSafeRelativePath("a/\u0001b"),
                "reject control char");
        check(Importer.isSafeRelativePath("console.html"),
                "console is not reserved");
        check(Importer.MAX_TOTAL_BYTES == 512L * 1024 * 1024
                && Importer.MAX_HTML_BYTES == 50L * 1024 * 1024
                && Importer.MAX_FILE_BYTES == 256L * 1024 * 1024,
                "import caps aligned with desktop");
        check(Importer.isZipBomb(600L << 20, 1L << 20), "zip bomb detected");
        check(!Importer.isZipBomb(100L << 20, 1L << 10),
                "small high-ratio ok");
        check(!Importer.isZipBomb(600L << 20, 100L << 20),
                "large normal ratio ok");
        check(Importer.isZipBomb(200L << 20, 1L << 20),
                "200MB at 200:1 is a bomb");
        check(!Importer.isZipBomb(200L << 20, 10L << 20),
                "200MB at 20:1 ok");

        // LocalSite ETag / MIME / charset.
        check(LocalSite.etagOf(100, 200).equals(LocalSite.etagOf(100, 200)),
                "etag stable");
        check(!LocalSite.etagOf(100, 200).equals(LocalSite.etagOf(100, 201)),
                "etag changes with mtime");
        // Content-hash ETag: same length, different bytes (the
        // re-import stale-CSS collision) must differ.
        check(!LocalSite.etagOfBytes(".a{color:red} "
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .equals(LocalSite.etagOfBytes(".a{color:tan} "
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))),
                "etagOfBytes changes with content");
        check(LocalSite.etagOfBytes(new byte[]{1, 2, 3})
                .equals(LocalSite.etagOfBytes(new byte[]{1, 2, 3})),
                "etagOfBytes stable");
        check("text/css".equals(LocalSite.mimeOf("STYLE.CSS")),
                "css mime case-insensitive ext");
        check("application/manifest+json".equals(
                LocalSite.mimeOf("app.webmanifest")), "webmanifest mime");
        check("audio/aac".equals(LocalSite.mimeOf("a.aac")), "aac mime");
        check("video/x-matroska".equals(LocalSite.mimeOf("a.mkv")), "mkv mime");
        check("model/gltf-binary".equals(LocalSite.mimeOf("a.glb")), "glb mime");
        check("image/heic".equals(LocalSite.mimeOf("a.heic")), "heic mime");

        byte[] utf8 = "<html><head><title>中文</title>".getBytes(
                StandardCharsets.UTF_8);
        check("UTF-8".equals(LocalSite.sniffCharset(utf8, utf8.length)),
                "sniff utf8");
        byte[] metaGbk = ("<meta charset=\"gbk\"><html>中文")
                .getBytes(StandardCharsets.ISO_8859_1);
        check("GB18030".equals(LocalSite.sniffCharset(metaGbk, metaGbk.length)),
                "sniff meta gbk");
        byte[] metaUtf8 = ("<meta http-equiv=\"Content-Type\" "
                + "content=\"text/html; charset=UTF-8\">")
                .getBytes(StandardCharsets.ISO_8859_1);
        check("UTF-8".equals(LocalSite.sniffCharset(metaUtf8, metaUtf8.length)),
                "sniff meta utf8");
        // Raw GBK bytes for 中文 without declaration: invalid UTF-8.
        byte[] gbkRaw = {(byte) 0xD6, (byte) 0xD0, (byte) 0xCE, (byte) 0xC4};
        check("GB18030".equals(LocalSite.sniffCharset(gbkRaw, gbkRaw.length)),
                "sniff gbk fallback");
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '<'};
        check("UTF-8".equals(LocalSite.sniffCharset(bom, bom.length)),
                "sniff bom");
        check(LocalSite.isValidUtf8(utf8, utf8.length), "valid utf8");
        check(!LocalSite.isValidUtf8(gbkRaw, gbkRaw.length), "invalid utf8 gbk");
        check("GB18030".equals(LocalSite.normalizeCharset("gb2312")),
                "normalize gb2312");
        check(LocalSite.normalizeCharset("klingon") == null,
                "normalize unknown null");

        // Download filename sanitizing.
        check("report.pdf".equals(
                ShellBridge.sanitizeFileName("report.pdf", "application/pdf")),
                "keep good name");
        check("evil.txt".equals(
                ShellBridge.sanitizeFileName("../../evil.txt", "text/plain")),
                "strip path traversal");
        check("download.png".equals(
                ShellBridge.sanitizeFileName("", "image/png")),
                "fallback name from mime");
        check("download".equals(
                ShellBridge.sanitizeFileName(null, null)),
                "fallback bare download");
        check(ShellBridge.sanitizeFileName(".hidden", null)
                .equals("hidden"), "strip leading dot");
        check(ShellBridge.sanitizeFileName("a:b*c?.txt", null)
                .indexOf(':') < 0, "strip illegal chars");

        // Capture provider names.
        check(CaptureProvider.isSafeCaptureName("capture-1.jpg"),
                "capture jpg ok");
        check(!CaptureProvider.isSafeCaptureName("../secret.jpg"),
                "capture traversal rejected");
        check(!CaptureProvider.isSafeCaptureName("x.txt"),
                "capture txt rejected");
        check(!CaptureProvider.isSafeCaptureName(null), "capture null");

        System.out.println("ALL " + passed + " TESTS PASSED");
    }
}
