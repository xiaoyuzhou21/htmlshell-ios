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

    // -------------------------------------------------- user modes + thermal
    //
    // Three user-selectable modes (persisted by MainActivity) layered
    // over the device tier above. The *effective* level is what every
    // budget below keys off: it is the user mode capped by system
    // power-save, by the PowerManager thermal status (API 29+; older
    // devices report THERMAL_UNKNOWN and are never capped by it) and
    // by a constrained device tier, so "performance" can release the
    // full budget on a cool flagship yet can never pin a hot or
    // low-RAM phone at maximum decoration/render cost. Downgrades
    // apply immediately; upgrades are held (UPGRADE_HOLD_MS) so a
    // status flapping around a threshold cannot oscillate the UI.

    static final int MODE_ECO = 0;
    static final int MODE_BALANCED = 1;
    static final int MODE_PERFORMANCE = 2;

    /** Mirrors PowerManager.THERMAL_STATUS_* (API 29+). */
    static final int THERMAL_UNKNOWN = -1;
    static final int THERMAL_NONE = 0;
    static final int THERMAL_LIGHT = 1;
    static final int THERMAL_MODERATE = 2;
    static final int THERMAL_SEVERE = 3;
    static final int THERMAL_CRITICAL = 4;
    static final int THERMAL_EMERGENCY = 5;
    static final int THERMAL_SHUTDOWN = 6;

    /** Why the effective level sits below the user mode. */
    static final int REASON_NONE = 0;
    static final int REASON_POWER_SAVE = 1;
    static final int REASON_THERMAL_SEVERE = 2;
    static final int REASON_THERMAL_MODERATE = 3;
    static final int REASON_DEVICE_TIER = 4;

    /** A recovered (higher) level must stay valid this long before
     *  it is applied; downgrades never wait. */
    static final long UPGRADE_HOLD_MS = 15_000L;

    static int clampMode(int mode) {
        return mode < MODE_ECO ? MODE_BALANCED
                : Math.min(mode, MODE_PERFORMANCE);
    }

    static int clampThermal(int thermal) {
        if (thermal < THERMAL_NONE) return THERMAL_UNKNOWN;
        return Math.min(thermal, THERMAL_SHUTDOWN);
    }

    /** Highest effective level a thermal status permits. LIGHT is
     *  mild throttling with no UX impact, so it only shrinks the
     *  glass capture (below); MODERATE already impacts UX, so the
     *  performance budget is withdrawn; SEVERE and above drop to
     *  the eco budget until the device cools. */
    static int thermalCap(int thermal) {
        int t = clampThermal(thermal);
        if (t >= THERMAL_SEVERE) return MODE_ECO;
        if (t == THERMAL_MODERATE) return MODE_BALANCED;
        return MODE_PERFORMANCE;
    }

    static int effectiveLevel(int userMode, int thermal,
                              boolean powerSave, int tier) {
        int level = clampMode(userMode);
        level = Math.min(level, thermalCap(thermal));
        if (powerSave) level = MODE_ECO;
        // A constrained device never gets the performance budget:
        // pre-raster + backdrop blur on <3GB / low-RAM hardware is
        // exactly the memory pressure tier 0 exists to avoid.
        if (tier <= 0) level = Math.min(level, MODE_BALANCED);
        return level;
    }

    static int downgradeReason(int userMode, int thermal,
                               boolean powerSave, int tier) {
        int user = clampMode(userMode);
        if (effectiveLevel(user, thermal, powerSave, tier) >= user) {
            return REASON_NONE;
        }
        if (powerSave) return REASON_POWER_SAVE;
        int t = clampThermal(thermal);
        if (t >= THERMAL_SEVERE) return REASON_THERMAL_SEVERE;
        if (t == THERMAL_MODERATE) return REASON_THERMAL_MODERATE;
        return REASON_DEVICE_TIER;
    }

    // ---- budgets keyed by effective level (balanced == legacy) ----

    static boolean useBackdropBlur(int sdkInt, int tier,
                                   int effective, int thermal) {
        return sdkInt >= 31 && tier > 0 && effective > MODE_ECO
                && clampThermal(thermal) < THERMAL_SEVERE;
    }

    static float backdropCaptureScale(int tier, int effective,
                                      int thermal) {
        if (effective <= MODE_ECO) return 0f;
        float scale;
        if (effective >= MODE_PERFORMANCE) {
            scale = tier >= 2 ? 0.28f : tier == 1 ? 0.22f : 0.16f;
        } else {
            scale = backdropCaptureScale(tier);
        }
        int t = clampThermal(thermal);
        if (t == THERMAL_LIGHT) scale *= 0.75f;
        else if (t == THERMAL_MODERATE) scale *= 0.6f;
        return scale;
    }

    /** Minimum gap between backdrop re-captures; -1 = never capture
     *  (eco / severe heat: the translucent overlay carries the dock
     *  at zero raster cost). Within the gap the previous blurred
     *  snapshot is reused — blur hides the small offset. */
    static long glassCaptureMinIntervalMs(int effective, int thermal) {
        int t = clampThermal(thermal);
        if (effective <= MODE_ECO || t >= THERMAL_SEVERE) return -1L;
        if (t == THERMAL_MODERATE) return 600L;
        // LIGHT is already throttling: stretch the re-capture gap
        // instead of only shrinking the snapshot, so the raster
        // rate drops before MODERATE forces the eco budget.
        if (t == THERMAL_LIGHT) {
            return effective >= MODE_PERFORMANCE ? 200L : 400L;
        }
        return effective >= MODE_PERFORMANCE ? 120L : 250L;
    }

    static int backdropBlurDp(int tier, boolean animating,
                              int effective) {
        if (effective <= MODE_ECO) return 0;
        if (effective >= MODE_PERFORMANCE) {
            if (animating) return tier >= 2 ? 12 : 10;
            return tier >= 2 ? 24 : 20;
        }
        return backdropBlurDp(tier, animating);
    }

    static long dockStaggerMs(int tier, int effective) {
        if (effective <= MODE_ECO || tier <= 0) return 0L;
        if (effective >= MODE_PERFORMANCE) return tier >= 2 ? 20L : 16L;
        return dockStaggerMs(tier);
    }

    static long dockExpandMs(int tier, int effective) {
        if (effective <= MODE_ECO) return 180L;
        if (effective >= MODE_PERFORMANCE) return tier <= 0 ? 240L : 360L;
        return dockExpandMs(tier);
    }

    static int sheetStaggerMaxRows(int effective) {
        if (effective <= MODE_ECO) return 0;
        return effective >= MODE_PERFORMANCE ? 24 : 16;
    }

    /** Decorative/looping animation (breathing star, gloss sweep,
     *  row stagger, page reveal). Functional transitions keep a
     *  short form in eco; decoration is the first thing shed. */
    static boolean decorAnimations(int effective, int thermal) {
        return effective > MODE_ECO
                && clampThermal(thermal) < THERMAL_SEVERE;
    }

    static boolean offscreenPreRaster(int tier, int effective) {
        return tier > 0 && effective > MODE_ECO;
    }

    static int snapshotWidthPx(int tier, int viewWidthPx,
                               int effective) {
        int cap;
        if (effective <= MODE_ECO) cap = 320;
        else if (effective >= MODE_PERFORMANCE) {
            cap = tier >= 2 ? 560 : tier == 1 ? 480 : 360;
        } else {
            return snapshotWidthPx(tier, viewWidthPx);
        }
        return Math.max(1, Math.min(cap, viewWidthPx));
    }

    /** Suspended-thumbnail capture is skipped only at CRITICAL+
     *  heat, where PixelCopy + JPEG is pure added load; the entry
     *  still records without a preview. */
    static boolean snapshotAllowed(int thermal) {
        return clampThermal(thermal) < THERMAL_CRITICAL;
    }

    static int thumbCacheMaxEntries(int tier, int effective) {
        if (effective <= MODE_ECO) return tier <= 0 ? 4 : 6;
        if (effective >= MODE_PERFORMANCE) {
            return tier >= 2 ? 24 : tier == 1 ? 20 : 12;
        }
        return thumbCacheMaxEntries(tier);
    }

    static int profileIconCacheMaxEntries(int tier, int effective) {
        if (effective <= MODE_ECO) return tier <= 0 ? 12 : 16;
        if (effective >= MODE_PERFORMANCE) {
            return tier >= 2 ? 48 : tier == 1 ? 40 : 24;
        }
        return profileIconCacheMaxEntries(tier);
    }

    static int localSitePathCacheMax(int effective) {
        if (effective <= MODE_ECO) return 256;
        return effective >= MODE_PERFORMANCE ? 1024 : 512;
    }

    /** WebSettings cache-mode constants, mirrored so this class
     *  stays Android-free: LOAD_DEFAULT = -1,
     *  LOAD_CACHE_ELSE_NETWORK = 1. Eco prefers the HTTP cache for
     *  remote pages (local sites bypass it via interception);
     *  balanced/performance keep platform freshness semantics. */
    static int webCacheMode(int effective) {
        return effective <= MODE_ECO ? 1 : -1;
    }

    /** Autoplay media is a top background heat source; eco requires
     *  a user gesture, other modes keep the legacy behaviour. */
    static boolean mediaAutoplayAllowed(int effective) {
        return effective > MODE_ECO;
    }

    /** Idle WebView pre-warm only when it cannot add heat/pressure:
     *  never in eco, power-save, or once throttling is moderate. */
    static boolean shouldPrewarm(int tier, int effective,
                                 int thermal, boolean powerSave) {
        int t = clampThermal(thermal);
        return tier > 0 && effective > MODE_ECO && !powerSave
                && (t == THERMAL_UNKNOWN || t < THERMAL_MODERATE);
    }

    /** Import-progress UI update throttle: eco updates the label
     *  less often (the import itself is unchanged), performance a
     *  little more often for a livelier readout. */
    static long importProgressIntervalMs(int effective) {
        if (effective <= MODE_ECO) return 300L;
        return effective >= MODE_PERFORMANCE ? 80L : 120L;
    }

    /** Silent startup update check delay; -1 = skip in eco (the
     *  manual check in About always works). */
    static long updateCheckDelayMs(int effective) {
        if (effective <= MODE_ECO) return -1L;
        return effective >= MODE_PERFORMANCE ? 2_000L : 4_000L;
    }

    // ---- kernel pipeline budgets (capture / caches / IO) ----

    /** Hard pixel budget for one glass backdrop capture. The scale
     *  ladder alone made capture cost grow with panel size and
     *  display density (a tall panel on a 3x display rasterised
     *  ~2x the pixels of the same panel at 2x, all of it blurred
     *  away). Capping pixels bounds raster + blur input + bitmap
     *  memory per capture on every device. */
    static int glassCaptureMaxPixels(int effective, int thermal) {
        if (effective <= MODE_ECO) return 0;
        int cap = effective >= MODE_PERFORMANCE ? 96 * 1024 : 64 * 1024;
        int t = clampThermal(thermal);
        if (t == THERMAL_LIGHT) cap = cap * 3 / 4;
        else if (t == THERMAL_MODERATE) cap = cap / 2;
        return cap;
    }

    /** Capture scale for a concrete panel: the tier/mode scale,
     *  further reduced only when the panel would exceed the pixel
     *  budget. Never upscales past the ladder value. */
    static float glassCaptureScaleForPanel(int tier, int effective,
                                           int thermal, int panelW,
                                           int panelH) {
        float scale = backdropCaptureScale(tier, effective, thermal);
        int cap = glassCaptureMaxPixels(effective, thermal);
        if (scale <= 0f || cap <= 0 || panelW <= 0 || panelH <= 0) {
            return scale;
        }
        double pixels = (double) panelW * panelH * scale * scale;
        if (pixels <= cap) return scale;
        return (float) (scale * Math.sqrt(cap / pixels));
    }

    /** Luminance sampling stride so the tint sampler touches
     *  ~1k pixels regardless of capture size (was a fixed stride
     *  of 8: sample count grew with the bitmap). */
    static int luminanceSampleStride(int width, int height) {
        long pixels = (long) Math.max(1, width) * Math.max(1, height);
        int stride = (int) Math.sqrt(pixels / 1024.0);
        return Math.max(1, Math.min(16, stride));
    }

    /** Byte budget for the LocalSite small-asset cache (repeat
     *  js/css/img of a page load served from RAM after a
     *  length+mtime revalidation). Eco keeps a token cache: the
     *  working set of one page still hits, memory stays bounded. */
    static long localSiteByteCacheBytes(int effective) {
        if (effective <= MODE_ECO) return 512L * 1024;
        return effective >= MODE_PERFORMANCE
                ? 4L * 1024 * 1024 : 2L * 1024 * 1024;
    }

    /** Largest single file admitted to the byte cache; bigger
     *  assets stream from disk (Range/media path unchanged). */
    static long localSiteByteCacheMaxFileBytes(int effective) {
        if (effective <= MODE_ECO) return 32L * 1024;
        return effective >= MODE_PERFORMANCE
                ? 256L * 1024 : 128L * 1024;
    }

    /** Bitmap-cache byte budgets (entry caps alone let a few large
     *  thumbnails/icons blow the intended memory bound).
     *  kind: 0 = suspended thumbnails, 1 = profile icons. */
    static long bitmapCacheByteBudget(int tier, int effective,
                                      int kind) {
        long base = kind == 0 ? 6L * 1024 * 1024 : 3L * 1024 * 1024;
        if (effective <= MODE_ECO) base /= 3;
        else if (effective >= MODE_PERFORMANCE) base = base * 3 / 2;
        if (tier <= 0) base /= 2;
        return base;
    }

    /** Access-log write-coalescing window (IoCoalescer). Eco
     *  batches longer (fewer fsync wakeups); performance flushes
     *  sooner so the log the user inspects is fresher. */
    static long deferredSaveWindowMs(int effective) {
        if (effective <= MODE_ECO) return 4_000L;
        return effective >= MODE_PERFORMANCE ? 800L : 1_500L;
    }

    /** Graded onTrimMemory keep-fraction for decoration caches.
     *  Levels mirror ComponentCallbacks2.TRIM_MEMORY_* (kept
     *  Android-free): RUNNING_MODERATE=5, RUNNING_LOW=10,
     *  RUNNING_CRITICAL=15, UI_HIDDEN=20, BACKGROUND=40,
     *  MODERATE=60, COMPLETE=80. The old handler ignored
     *  everything below RUNNING_LOW and then cleared everything;
     *  shedding half early is cheaper than a full cold rebuild,
     *  and UI_HIDDEN (app backgrounded, UI not visible) is
     *  exactly when decoration bitmaps are dead weight. */
    static double trimKeepFraction(int level) {
        if (level >= 15) return 0.0;   // RUNNING_CRITICAL and up
        if (level >= 10) return 0.25;  // RUNNING_LOW
        if (level >= 5) return 0.5;    // RUNNING_MODERATE
        return 1.0;
    }

    /** UI_HIDDEN is reported separately from the running levels
     *  and is not ordered against them; treat it as a half shed. */
    static double trimKeepFractionUiHidden() {
        return 0.5;
    }

    /** Backgrounded page timers: eco / severe heat pause them in
     *  addition to WebView.onPause, so a suspended page cannot keep
     *  waking the CPU from behind the home page. */
    static boolean backgroundPauseTimers(int effective, int thermal) {
        return effective <= MODE_ECO
                || clampThermal(thermal) >= THERMAL_SEVERE;
    }
}
