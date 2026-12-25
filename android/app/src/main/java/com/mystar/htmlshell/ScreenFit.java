/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * 1.4 screen-fit (屏幕适配) pure logic: display modes, safe-area
 * arithmetic and dock clamping. No Android dependencies so the whole
 * policy is unit-testable on a desktop JVM (tests/ScreenFitTest.java);
 * MainActivity only feeds it real WindowInsets values (px) and applies
 * the result to the WebView margins, guide padding, dock position and
 * the CSS variables injected into the page.
 *
 * Display modes (user-selectable in Settings, persisted globally or
 * per profile):
 *   MODE_SAFE        安全区模式 — status + navigation bars stay visible,
 *                    content is padded inside status/nav/cutout.
 *   MODE_IMMERSIVE   全屏沉浸 — both bars hidden (edge swipe reveals
 *                    them transiently), content is full-bleed; the
 *                    cutout / gesture areas are reported to the page
 *                    as CSS safe-area variables instead of padding.
 *   MODE_FULL_STATUS 全屏+状态栏 — status bar visible, navigation bar
 *                    hidden (edge swipe reveals it), content padded
 *                    at the top only.
 *
 * Extra user margins (dp, slider-adjustable) are added on top of the
 * mode padding on every side; the top/bottom sliders double as the
 * 顶部避让 / 底部避让 (top/bottom avoidance) controls. The dock's
 * distance from the screen edge is adjustable too.
 */
public final class ScreenFit {

    public static final int MODE_SAFE = 0;
    public static final int MODE_IMMERSIVE = 1;
    public static final int MODE_FULL_STATUS = 2;

    // Spec ranges (dp): top/bottom -32..+96, left/right -24..+64,
    // dock offset 4..64 (default 12 from the safe-area edge).
    public static final int MIN_PAD_VERTICAL_DP = -32;
    public static final int MAX_PAD_VERTICAL_DP = 96;
    public static final int MIN_PAD_HORIZONTAL_DP = -24;
    public static final int MAX_PAD_HORIZONTAL_DP = 64;
    public static final int MIN_DOCK_EDGE_DP = 4;
    public static final int MAX_DOCK_EDGE_DP = 64;
    public static final int DEFAULT_DOCK_EDGE_DP = 12;
    /** Content rect floor so tuning can never shrink the page away. */
    public static final int MIN_CONTENT_W_DP = 240;
    public static final int MIN_CONTENT_H_DP = 320;

    private ScreenFit() {
    }

    /** User-adjustable settings (all margins in dp). */
    public static final class Settings {
        public int mode = MODE_SAFE;
        public int padLeftDp = 0;
        public int padTopDp = 0;
        public int padRightDp = 0;
        public int padBottomDp = 0;
        public int dockEdgeDp = DEFAULT_DOCK_EDGE_DP;
        /** Advanced: allow negative margins into the safe area. */
        public boolean allowIntrusion = false;
        /** Immersive dock fades to 18% after 3s (never disappears). */
        public boolean dockAutoFade = true;

        public Settings copy() {
            Settings s = new Settings();
            s.mode = mode;
            s.padLeftDp = padLeftDp;
            s.padTopDp = padTopDp;
            s.padRightDp = padRightDp;
            s.padBottomDp = padBottomDp;
            s.dockEdgeDp = dockEdgeDp;
            s.allowIntrusion = allowIntrusion;
            s.dockAutoFade = dockAutoFade;
            return s;
        }

        /** Clamp every field into its supported range (bad prefs,
         *  downgrade leftovers or slider races can never produce a
         *  layout that pushes content off screen). */
        public Settings sanitized() {
            mode = clampMode(mode);
            padLeftDp = clamp(padLeftDp, MIN_PAD_HORIZONTAL_DP,
                    MAX_PAD_HORIZONTAL_DP);
            padRightDp = clamp(padRightDp, MIN_PAD_HORIZONTAL_DP,
                    MAX_PAD_HORIZONTAL_DP);
            padTopDp = clamp(padTopDp, MIN_PAD_VERTICAL_DP,
                    MAX_PAD_VERTICAL_DP);
            padBottomDp = clamp(padBottomDp, MIN_PAD_VERTICAL_DP,
                    MAX_PAD_VERTICAL_DP);
            if (!allowIntrusion) {
                // Negative = intruding into the safe area; without
                // the advanced switch negatives clamp back to 0.
                padLeftDp = Math.max(0, padLeftDp);
                padTopDp = Math.max(0, padTopDp);
                padRightDp = Math.max(0, padRightDp);
                padBottomDp = Math.max(0, padBottomDp);
            }
            dockEdgeDp = clamp(dockEdgeDp, MIN_DOCK_EDGE_DP,
                    MAX_DOCK_EDGE_DP);
            return this;
        }

        public boolean hasNegativePad() {
            return padLeftDp < 0 || padTopDp < 0 || padRightDp < 0
                    || padBottomDp < 0;
        }

        public boolean isDefault() {
            return mode == MODE_SAFE && padLeftDp == 0 && padTopDp == 0
                    && padRightDp == 0 && padBottomDp == 0
                    && dockEdgeDp == DEFAULT_DOCK_EDGE_DP
                    && !allowIntrusion && dockAutoFade;
        }
    }

    /** Four-sided insets in px. */
    public static final class Insets {
        public final int left, top, right, bottom;

        public Insets(int left, int top, int right, int bottom) {
            this.left = Math.max(0, left);
            this.top = Math.max(0, top);
            this.right = Math.max(0, right);
            this.bottom = Math.max(0, bottom);
        }

        public static final Insets ZERO = new Insets(0, 0, 0, 0);
    }

    /**
     * Computed layout for one insets snapshot.
     *  webPadPx    — margins applied around the WebView.
     *  nativeSafePx— area native UI (guide content, dock, panel, edge
     *                strip) must stay inside: visible bars + cutout +
     *                (bottom) gesture bar when bars are hidden.
     *  cssSafeDp   — remaining safe-area inside the page viewport, in
     *                CSS px (= dp), injected as --shell-safe-* /
     *                --stardock-safe-* variables. Zero on a side the
     *                native padding already avoided, so a page that
     *                pads by env()/var() never double-pads.
     */
    public static final class Result {
        public final Insets webPadPx;
        public final Insets nativeSafePx;
        public final int cssLeftDp, cssTopDp, cssRightDp, cssBottomDp;
        public final boolean statusVisible;
        public final boolean navVisible;

        Result(Insets webPadPx, Insets nativeSafePx,
               int cssLeftDp, int cssTopDp, int cssRightDp, int cssBottomDp,
               boolean statusVisible, boolean navVisible) {
            this.webPadPx = webPadPx;
            this.nativeSafePx = nativeSafePx;
            this.cssLeftDp = cssLeftDp;
            this.cssTopDp = cssTopDp;
            this.cssRightDp = cssRightDp;
            this.cssBottomDp = cssBottomDp;
            this.statusVisible = statusVisible;
            this.navVisible = navVisible;
        }
    }

    public static int clampMode(int mode) {
        return (mode == MODE_IMMERSIVE || mode == MODE_FULL_STATUS)
                ? mode : MODE_SAFE;
    }

    public static String modeKey(int mode) {
        switch (clampMode(mode)) {
            case MODE_IMMERSIVE:
                return "immersive";
            case MODE_FULL_STATUS:
                return "full-status";
            default:
                return "safe";
        }
    }

    /**
     * Core arithmetic. All inset inputs are px as reported by the
     * platform for the *currently visible* bars (a hidden bar reports
     * 0 on API 30+; MainActivity passes the raw type insets and this
     * method decides visibility by mode, so transiently-revealed bars
     * in immersive mode do not make the layout jump — the caller
     * passes ignoreTransient=true semantics by feeding bar insets
     * only when the mode shows them; see MainActivity).
     *
     * @param status   statusBars insets (top; sides in landscape)
     * @param nav      navigationBars insets (bottom, or side in
     *                 landscape 3-button navigation)
     * @param cutout   displayCutout safe insets （刘海/挖孔）
     * @param gesture  systemGestures insets （手势条/边缘手势）; only
     *                 the bottom (home gesture) is treated as a
     *                 safe-area, side back-gesture zones stay
     *                 tappable so they are not padded away
     * @param imeBottom keyboard (IME) bottom inset, 0 when the window
     *                 already resized for the keyboard
     * @param density  px per dp (>0)
     */
    public static Result compute(Settings s, Insets status, Insets nav,
                                 Insets cutout, Insets gesture,
                                 int imeBottomPx, float density) {
        Settings cfg = (s == null ? new Settings() : s.copy()).sanitized();
        if (status == null) status = Insets.ZERO;
        if (nav == null) nav = Insets.ZERO;
        if (cutout == null) cutout = Insets.ZERO;
        if (gesture == null) gesture = Insets.ZERO;
        float d = density > 0 ? density : 1f;

        boolean statusVisible = cfg.mode != MODE_IMMERSIVE;
        boolean navVisible = cfg.mode == MODE_SAFE;

        int visTop = statusVisible ? status.top : 0;
        int visBottom = navVisible ? nav.bottom : 0;
        int visLeft = Math.max(statusVisible ? status.left : 0,
                navVisible ? nav.left : 0);
        int visRight = Math.max(statusVisible ? status.right : 0,
                navVisible ? nav.right : 0);

        int extraL = Math.round(cfg.padLeftDp * d);
        int extraT = Math.round(cfg.padTopDp * d);
        int extraR = Math.round(cfg.padRightDp * d);
        int extraB = Math.round(cfg.padBottomDp * d);

        // Native UI always avoids visible bars + cutout; when the nav
        // bar is hidden the home-gesture strip still counts at the
        // bottom so guide buttons / dock never sit in the swipe zone.
        int nativeTop = Math.max(visTop, cutout.top);
        int nativeBottom = Math.max(Math.max(visBottom, cutout.bottom),
                navVisible ? 0 : gesture.bottom);
        int nativeLeft = Math.max(visLeft, cutout.left);
        int nativeRight = Math.max(visRight, cutout.right);

        int webL, webT, webR, webB;
        // Unsafe (must-avoid or report) extent per side for this mode.
        int unsafeL, unsafeT, unsafeR, unsafeB;
        if (cfg.mode == MODE_SAFE) {
            // Content = screen - safe area + user tuning. Negative
            // tuning (advanced) intrudes back into the safe area.
            webL = nativeLeft + extraL;
            webT = nativeTop + extraT;
            webR = nativeRight + extraR;
            webB = nativeBottom + extraB;
            unsafeL = nativeLeft;
            unsafeT = nativeTop;
            unsafeR = nativeRight;
            unsafeB = nativeBottom;
        } else {
            // Fullscreen modes: content is full-bleed + tuning
            // (tuning can still pull edges in, or push out when
            // negative); cutout/gesture/status extents are reported
            // to the page as CSS safe-area instead of padding.
            webL = extraL;
            webT = extraT;
            webR = extraR;
            webB = extraB;
            unsafeL = cutout.left;
            unsafeR = cutout.right;
            unsafeB = Math.max(cutout.bottom, gesture.bottom);
            unsafeT = cfg.mode == MODE_FULL_STATUS
                    ? nativeTop : cutout.top;
        }
        webL = Math.max(0, webL);
        webT = Math.max(0, webT);
        webR = Math.max(0, webR);
        webB = Math.max(0, webB);
        int cssL = remainingDp(unsafeL, webL, d);
        int cssT = remainingDp(unsafeT, webT, d);
        int cssR = remainingDp(unsafeR, webR, d);
        int cssB = remainingDp(unsafeB, webB, d);

        // Keyboard: keep the page above the IME (edge-to-edge windows
        // are not resized by adjustResize on API 30+).
        if (imeBottomPx > webB) webB = imeBottomPx;

        return new Result(
                new Insets(webL, webT, webR, webB),
                new Insets(nativeLeft, nativeTop, nativeRight, nativeBottom),
                cssL, cssT, cssR, cssB, statusVisible, navVisible);
    }

    /** Safe-area still inside the viewport after native padding. */
    static int remainingDp(int unsafePx, int paddedPx, float density) {
        int rem = unsafePx - paddedPx;
        if (rem <= 0) return 0;
        return Math.round(rem / density);
    }

    /**
     * Dock handle left margin for a side, avoiding cutout/nav and
     * honouring the user's edge distance. handleW/rootW in px.
     */
    public static int dockLeftMargin(boolean leftSide, int rootW,
                                     int handleW, Insets nativeSafe,
                                     int dockEdgePx) {
        int edge = Math.max(0, dockEdgePx);
        if (leftSide) return nativeSafe.left + edge;
        int maxLeft = rootW - nativeSafe.right - edge - handleW;
        return Math.max(nativeSafe.left + edge, maxLeft);
    }

    /**
     * Dock handle top margin clamped inside the native safe area and
     * pushed out of rounded screen corners: when the handle would sit
     * in a corner arc, the minimum top/bottom grows by up to half the
     * corner radius (capped), so the glass capsule is never clipped
     * by the physical corner.
     */
    public static int dockTopMargin(int desiredTop, int rootH, int handleH,
                                    Insets nativeSafe, int cornerRadiusPx,
                                    int gapPx) {
        int cornerPush = Math.min(Math.max(0, cornerRadiusPx) / 2,
                Math.max(0, gapPx) * 3);
        int minTop = nativeSafe.top + gapPx + cornerPush;
        int maxTop = rootH - nativeSafe.bottom - gapPx - cornerPush
                - handleH;
        if (maxTop < minTop) {
            // Very short window (split-screen sliver): centre what we
            // can instead of inverting the clamp.
            return Math.max(0, (rootH - handleH) / 2);
        }
        return clamp(desiredTop, minTop, maxTop);
    }

    /**
     * Guide/home content column cap for foldables, tablets and
     * split-screen: phones use the full width, wide windows get a
     * centred readable column instead of stretched cards.
     * Returns side padding in dp for the given window width in dp
     * (before adding native safe insets).
     */
    public static int guideSidePaddingDp(int windowWidthDp) {
        int base = 20;
        if (windowWidthDp < 600) return base;
        // 600-839 and >=840: single column capped at 720dp centred
        // (dual-pane is P1 per the expert vote).
        int cap = 720;
        return Math.max(base, (windowWidthDp - cap) / 2);
    }

    /** Window size class by width dp: 0 compact, 1 medium, 2 expanded. */
    public static int widthClass(int windowWidthDp) {
        if (windowWidthDp < 600) return 0;
        if (windowWidthDp < 840) return 1;
        return 2;
    }

    /** Magnetic snap points for sliders (threshold 3dp). */
    public static int snapPadDp(int valueDp, boolean vertical) {
        int[] points = vertical
                ? new int[]{0, 8, -8, 16, -16, 32}
                : new int[]{0, 8, -8, 16, -16};
        for (int point : points) {
            if (Math.abs(valueDp - point) <= 3) return point;
        }
        return valueDp;
    }

    /**
     * Clamp WebView pads so the content rect keeps at least
     * 240x320dp (when the window itself is that big): shrink the
     * larger pad first. Returns a new Insets.
     */
    public static Insets clampPadsForMinContent(Insets pad, int rootW,
                                                int rootH, float density) {
        float d = density > 0 ? density : 1f;
        int l = pad.left, t = pad.top, r = pad.right, b = pad.bottom;
        int maxPadW = rootW - Math.round(MIN_CONTENT_W_DP * d);
        if (maxPadW >= 0 && l + r > maxPadW) {
            int excess = l + r - maxPadW;
            int cutL = Math.min(l, (excess + 1) / 2);
            l -= cutL;
            r -= Math.min(r, excess - cutL);
            if (l + r > maxPadW) l = Math.max(0, maxPadW - r);
        }
        int maxPadH = rootH - Math.round(MIN_CONTENT_H_DP * d);
        if (maxPadH >= 0 && t + b > maxPadH) {
            int excess = t + b - maxPadH;
            int cutT = Math.min(t, (excess + 1) / 2);
            t -= cutT;
            b -= Math.min(b, excess - cutT);
            if (t + b > maxPadH) t = Math.max(0, maxPadH - b);
        }
        return new Insets(l, t, r, b);
    }

    /**
     * Hinge keep-out band (px) for foldables. The public framework
     * SDK exposes no hinge bounds (that is Jetpack Window, a Kotlin
     * dependency this zero-dependency build does not take), so when
     * a hinge-angle sensor proves the device folds, MainActivity
     * passes the window size and we reserve a centred band:
     * hinge width unknown -> 0 + 12dp clearance each side, vertical
     * for book-style (wide window), horizontal for flip-style.
     * Returns {left, top, right, bottom} or null when no band.
     */
    public static int[] hingeBandPx(int rootW, int rootH, float density,
                                    boolean hingeSensorPresent) {
        if (!hingeSensorPresent || rootW <= 0 || rootH <= 0) return null;
        float d = density > 0 ? density : 1f;
        int half = Math.round(12 * d);
        if (rootW >= Math.round(600 * d)) {
            int cx = rootW / 2;
            return new int[]{cx - half, 0, cx + half, rootH};
        }
        int cy = rootH / 2;
        return new int[]{0, cy - half, rootW, cy + half};
    }

    /** Push a rect's top out of a horizontal hinge band. */
    public static int avoidHingeTop(int top, int height, int[] hinge) {
        if (hinge == null) return top;
        boolean horizontalBand = hinge[0] == 0
                && (hinge[2] - hinge[0]) > (hinge[3] - hinge[1]);
        if (!horizontalBand) return top;
        if (top < hinge[3] && top + height > hinge[1]) {
            // Move below the band if that is the shorter escape,
            // else above it.
            int below = hinge[3];
            int above = hinge[1] - height;
            return (top - above <= below - top) ? Math.max(0, above)
                    : below;
        }
        return top;
    }

    public static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // Edge-reveal strip (hidden dock / immersive exit): narrow
    // band centred on the handle, so it eats as little edge
    // scrolling as possible while staying swipeable.
    public static final int EDGE_STRIP_WIDTH_DP = 12;
    /** Strip spans handle centre Y ± this many dp. */
    public static final int EDGE_STRIP_HALF_HEIGHT_DP = 90;
    /** Inward travel (dp) that counts as a reveal swipe. */
    public static final int EDGE_REVEAL_TRAVEL_DP = 18;
    /** Inward must dominate vertical drift by this ratio. */
    public static final float EDGE_REVEAL_RATIO = 1.3f;

    /**
     * Inward swipe distance from the edge strip, signed by the
     * side the dock is parked on: on the left edge inward is
     * rightward, on the right edge inward is leftward. (The old
     * code always assumed the right edge, so a left-parked dock
     * could never be swiped awake.)
     */
    public static float edgeInwardPx(boolean dockLeft, float downX,
                                     float x) {
        return dockLeft ? (x - downX) : (downX - x);
    }

    /** True when a strip swipe should reveal the dock. */
    public static boolean edgeReveal(boolean dockLeft, float downX,
                                     float x, float dyPx,
                                     float travelPx) {
        float inward = edgeInwardPx(dockLeft, downX, x);
        return inward > travelPx
                && inward > Math.abs(dyPx) * EDGE_REVEAL_RATIO;
    }
}
