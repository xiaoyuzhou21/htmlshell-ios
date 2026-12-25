/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Pure performance decisions (1.3), kept free of Android types so the
 * desktop-JVM tests can pin them down. MainActivity feeds in the real
 * device signals (API level, ActivityManager.isLowRamDevice, total RAM,
 * power-save mode); everything here is a deterministic function of
 * those inputs, so a low-end phone and a flagship get predictably
 * different budgets instead of one-size-fits-all constants.
 *
 * Design rule: degrade the *expensive decoration* first (backdrop
 * blur radius / capture scale, stagger counts, snapshot size), never
 * behaviour. Buttons, back semantics, data safety and profile
 * isolation are identical on every tier.
 */
final class PerfPolicy {

    private PerfPolicy() {
    }

    /** Device tier: 0 = constrained, 1 = normal, 2 = roomy. */
    static int tier(boolean lowRamDevice, long totalMemBytes, int cores) {
        if (lowRamDevice) return 0;
        if (totalMemBytes > 0 && totalMemBytes < 3L * 1024 * 1024 * 1024) {
            return 0;
        }
        if (totalMemBytes >= 6L * 1024 * 1024 * 1024 && cores >= 6) return 2;
        return 1;
    }

    /**
     * Whether the dock may use a real RenderEffect backdrop blur.
     * API 31+ only (framework limit); constrained devices and
     * power-save mode fall back to the translucent glass overlay,
     * which is the same degradation API 28-30 already used in 1.2.
     */
    static boolean useBackdropBlur(int sdkInt, int tier, boolean powerSave) {
        return sdkInt >= 31 && tier > 0 && !powerSave;
    }

    /** Capture scale for the backdrop snapshot (panel-sized, not full
     *  screen, since 1.3). Blur hides the downscale; smaller bitmap =
     *  less raster work, less memory, cheaper blur pass. */
    static float backdropCaptureScale(int tier) {
        // 1.8.2: 0.30/0.22 -> 0.22/0.16. The snapshot is blurred
        // at 18-22dp and tinted, so the extra pixels were never
        // visible; this cuts capture raster + blur input pixels
        // by ~46% on both tiers (measured area ratio in tests).
        return tier >= 2 ? 0.22f : 0.16f;
    }

    /** In-memory suspended-thumbnail cache cap (entries). The old
     *  unbounded HashMap kept every decoded thumbnail for the
     *  process lifetime; 12 suspended entries max exist, so this
     *  only bites after churn, which is exactly when it matters. */
    static int thumbCacheMaxEntries(int tier) {
        return tier == 0 ? 8 : 16;
    }

    /** Profile package-icon cache cap (entries, ~44dp bitmaps). */
    static int profileIconCacheMaxEntries(int tier) {
        return tier == 0 ? 16 : 32;
    }

    /** Resolved-path cache cap for LocalSite (per site instance;
     *  a re-import creates a fresh instance, so no staleness). */
    static int localSitePathCacheMax() {
        return 512;
    }

    /** Rows that get the staggered entrance animation in a sheet;
     *  beyond this rows appear settled instead of spawning an
     *  animator per row on long profile lists. */
    static int sheetStaggerMaxRows() {
        return 16;
    }

    /**
     * Blur radius in dp. Settled radius keeps the 1.2 look on roomy
     * devices (22dp) and steps down on normal ones (18dp, visually
     * near-identical under the tint overlay); while the expand
     * animation is running the radius drops further because the panel
     * is also scaling/translating — the eye cannot judge blur quality
     * mid-motion, but the GPU still pays for it every frame.
     */
    static int backdropBlurDp(int tier, boolean animating) {
        if (animating) return tier >= 2 ? 10 : 8;
        return tier >= 2 ? 22 : 18;
    }

    /** Row stagger step for the dock expand; 0 = rows appear together. */
    static long dockStaggerMs(int tier) {
        return tier == 0 ? 0L : tier == 1 ? 18L : 24L;
    }

    /** Dock expand duration; constrained devices get a shorter,
     *  cheaper transition instead of no feedback at all. */
    static long dockExpandMs(int tier) {
        return tier == 0 ? 240L : 420L;
    }

    /**
     * WebView offscreen pre-raster trades memory for scroll smoothness;
     * only worth it when RAM is not constrained.
     */
    static boolean offscreenPreRaster(int tier) {
        return tier > 0;
    }

    /** Suspended-page snapshot target width in px (thumbnail, not a
     *  screenshot archive): capped so JPEG size and decode cost stay
     *  bounded even on huge displays. */
    static int snapshotWidthPx(int tier, int viewWidthPx) {
        int cap = tier == 0 ? 360 : 480;
        return Math.max(1, Math.min(cap, viewWidthPx));
    }

    /** JPEG quality ladder for snapshot compression: try in order
     *  until the file fits the byte cap. */
    static int[] snapshotQualityLadder() {
        return new int[]{72, 60, 48, 36};
    }

    /** Hard cap for one snapshot file; the whole suspended list is
     *  additionally capped by entry count in SuspendedStore. */
    static int snapshotMaxBytes() {
        return 128 * 1024;
    }

    /** Chromium major version below which we warn (non-blocking) that
     *  the WebView kernel is old. 90 shipped in early 2021; imported
     *  sites using newer JS/CSS may degrade below it. */
    static boolean webViewKernelOld(int chromiumMajor) {
        return chromiumMajor > 0 && chromiumMajor < 105; // <105: no :has/container queries; dvh/oklch newer still
    }

    /** Parse the leading major number of a version string such as
     *  "120.0.6099.43"; returns -1 when unparseable. */
    /** Extract Chrome major from a UA string (vendor WebViews whose
     *  versionName does not start with the Chromium major). */
    static int parseChromeMajorFromUa(String ua) {
        if (ua == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("Chrome/(\\d+)").matcher(ua);
        if (!m.find()) return -1;
        try { return Integer.parseInt(m.group(1)); }
        catch (NumberFormatException e) { return -1; }
    }

    static int parseMajorVersion(String version) {
        if (version == null) return -1;
        int end = 0;
        while (end < version.length()
                && Character.isDigit(version.charAt(end))) {
            end++;
        }
        if (end == 0) return -1;
        try {
            return Integer.parseInt(version.substring(0, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
