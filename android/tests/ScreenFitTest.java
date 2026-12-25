/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Desktop-JVM tests for the 1.4 screen-fit pure logic: display-mode
 * padding / CSS safe-area arithmetic, slider clamping, dock
 * cutout/corner avoidance and wide-window guide layout.
 * Android-bound behaviour (real WindowInsets, bar hiding, WebView
 * margins) is covered by the TESTING.md checklist.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/ScreenFit.java \
 *        tests/ScreenFitTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.ScreenFitTest
 */
public class ScreenFitTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static ScreenFit.Insets ins(int l, int t, int r, int b) {
        return new ScreenFit.Insets(l, t, r, b);
    }

    public static void main(String[] args) {
        // Typical phone @ density 2: status 24dp, gesture nav 16dp,
        // punch-hole cutout top 28dp, gesture bottom 16dp.
        ScreenFit.Insets status = ins(0, 48, 0, 0);
        ScreenFit.Insets nav = ins(0, 0, 0, 32);
        ScreenFit.Insets cutout = ins(0, 56, 0, 0);
        ScreenFit.Insets gesture = ins(0, 0, 0, 32);

        // Safe mode: padded inside max(status, cutout) / nav, CSS 0.
        ScreenFit.Settings s = new ScreenFit.Settings();
        ScreenFit.Result r = ScreenFit.compute(s, status, nav, cutout,
                gesture, 0, 2f);
        check(r.webPadPx.top == 56, "safe top = cutout");
        check(r.webPadPx.bottom == 32, "safe bottom = nav");
        check(r.cssTopDp == 0 && r.cssBottomDp == 0, "safe css zero");
        check(r.statusVisible && r.navVisible, "safe bars visible");
        check(r.nativeSafePx.top == 56 && r.nativeSafePx.bottom == 32,
                "safe native safe");

        // Immersive: full-bleed, cutout/gesture reported to page.
        s.mode = ScreenFit.MODE_IMMERSIVE;
        r = ScreenFit.compute(s, status, nav, cutout, gesture, 0, 2f);
        check(r.webPadPx.top == 0 && r.webPadPx.bottom == 0,
                "immersive full bleed");
        check(r.cssTopDp == 28, "immersive css top = cutout dp");
        check(r.cssBottomDp == 16, "immersive css bottom = gesture dp");
        check(!r.statusVisible && !r.navVisible, "immersive bars hidden");
        check(r.nativeSafePx.top == 56, "immersive native avoids cutout");
        check(r.nativeSafePx.bottom == 32,
                "immersive native avoids gesture strip");

        // Fullscreen + status: content full-bleed, status/cutout
        // extent reported to the page (scrim guards readability).
        s.mode = ScreenFit.MODE_FULL_STATUS;
        r = ScreenFit.compute(s, status, nav, cutout, gesture, 0, 2f);
        check(r.webPadPx.top == 0 && r.webPadPx.bottom == 0,
                "full-status full bleed");
        check(r.cssTopDp == 28 && r.cssBottomDp == 16,
                "full-status css");
        check(r.statusVisible && !r.navVisible, "full-status bars");

        // Extra margins add to padding and shrink remaining CSS area.
        s.mode = ScreenFit.MODE_IMMERSIVE;
        s.padTopDp = 10;
        s.padBottomDp = 20;
        s.padLeftDp = 4;
        r = ScreenFit.compute(s, status, nav, cutout, gesture, 0, 2f);
        check(r.webPadPx.top == 20 && r.webPadPx.left == 8,
                "extra margins in px");
        check(r.cssTopDp == 18, "css top reduced by margin");
        check(r.cssBottomDp == 0, "css bottom fully avoided by margin");

        // Landscape side cutout + side nav (3-button).
        ScreenFit.Settings s2 = new ScreenFit.Settings();
        r = ScreenFit.compute(s2, ins(0, 0, 0, 0), ins(0, 0, 96, 0),
                ins(80, 0, 0, 0), ins(0, 0, 0, 0), 0, 2f);
        check(r.webPadPx.left == 80 && r.webPadPx.right == 96,
                "landscape side cutout/nav padded");
        s2.mode = ScreenFit.MODE_IMMERSIVE;
        r = ScreenFit.compute(s2, ins(0, 0, 0, 0), ins(0, 0, 96, 0),
                ins(80, 0, 0, 0), ins(0, 0, 0, 0), 0, 2f);
        check(r.cssLeftDp == 40 && r.cssRightDp == 0,
                "immersive side cutout css, nav not reported");

        // Keyboard lifts the page in every mode.
        r = ScreenFit.compute(s2, status, nav, cutout, gesture, 600, 2f);
        check(r.webPadPx.bottom == 600, "ime bottom wins");

        // Sanitizing: bad prefs can never break layout.
        ScreenFit.Settings bad = new ScreenFit.Settings();
        bad.mode = 99;
        bad.padLeftDp = -5;
        bad.padTopDp = 10000;
        bad.dockEdgeDp = -1;
        bad.sanitized();
        check(bad.mode == ScreenFit.MODE_SAFE, "bad mode -> safe");
        check(bad.padLeftDp == 0
                        && bad.padTopDp == ScreenFit.MAX_PAD_VERTICAL_DP,
                "pads clamped, negative needs intrusion switch");
        check(bad.dockEdgeDp == ScreenFit.MIN_DOCK_EDGE_DP,
                "dock edge clamped to 4..64");
        check(new ScreenFit.Settings().isDefault(), "defaults detected");
        check("immersive".equals(ScreenFit.modeKey(1)), "mode key");
        check("safe".equals(ScreenFit.modeKey(42)), "mode key fallback");

        // Dock placement avoids cutout/nav + user edge distance.
        ScreenFit.Insets safe = ins(80, 56, 96, 32);
        check(ScreenFit.dockLeftMargin(true, 2000, 112, safe, 24) == 104,
                "dock left = cutout + edge");
        check(ScreenFit.dockLeftMargin(false, 2000, 112, safe, 24)
                        == 2000 - 96 - 24 - 112,
                "dock right = width - nav - edge - handle");
        check(ScreenFit.dockLeftMargin(false, 300, 112, safe, 24) == 104,
                "dock right never crosses left safe bound");

        // Dock top clamp: safe area + rounded-corner push.
        int top = ScreenFit.dockTopMargin(0, 2000, 112, safe, 80, 16);
        check(top == 56 + 16 + 40, "dock top pushed out of corner");
        int bottom = ScreenFit.dockTopMargin(99999, 2000, 112, safe,
                80, 16);
        check(bottom == 2000 - 32 - 16 - 40 - 112,
                "dock bottom pushed out of corner");
        int mid = ScreenFit.dockTopMargin(1000, 2000, 112, safe, 80, 16);
        check(mid == 1000, "dock mid untouched");
        int sliver = ScreenFit.dockTopMargin(0, 200, 112, safe, 80, 16);
        check(sliver == 44, "split sliver centres dock");

        // Wide windows: centred column, no stretch.
        check(ScreenFit.guideSidePaddingDp(390) == 20, "phone padding");
        check(ScreenFit.guideSidePaddingDp(800) == 40,
                "600-839 column cap 720");
        check(ScreenFit.guideSidePaddingDp(1280) == 280,
                "expanded column cap 720");
        check(ScreenFit.widthClass(390) == 0, "width compact");
        check(ScreenFit.widthClass(700) == 1, "width medium");
        check(ScreenFit.widthClass(1000) == 2, "width expanded");

        // Negative tuning only with the advanced switch.
        ScreenFit.Settings neg = new ScreenFit.Settings();
        neg.allowIntrusion = true;
        neg.padTopDp = -32;
        neg.padLeftDp = -24;
        neg.sanitized();
        check(neg.padTopDp == -32 && neg.padLeftDp == -24,
                "negative range kept with switch");
        r = ScreenFit.compute(neg, status, nav, cutout, gesture, 0, 2f);
        check(r.webPadPx.top == 0,
                "intrusion eats safe padding");
        check(r.cssTopDp == 28, "intruded area reported to page");
        neg.allowIntrusion = false;
        neg.sanitized();
        check(neg.padTopDp == 0 && neg.padLeftDp == 0,
                "switch off clamps negatives to 0");

        // Magnetic snap.
        check(ScreenFit.snapPadDp(2, true) == 0, "snap to 0");
        check(ScreenFit.snapPadDp(10, true) == 8, "snap to 8");
        check(ScreenFit.snapPadDp(-14, false) == -16, "snap to -16");
        check(ScreenFit.snapPadDp(30, true) == 32, "snap to 32 vertical");
        check(ScreenFit.snapPadDp(30, false) == 30,
                "no 32 snap horizontal");
        check(ScreenFit.snapPadDp(50, true) == 50, "no snap far");

        // Content rect floor 240x320dp.
        ScreenFit.Insets clamped = ScreenFit.clampPadsForMinContent(
                ins(400, 400, 400, 400), 1000, 2000, 2f);
        check(1000 - clamped.left - clamped.right >= 480,
                "min content width kept");
        check(2000 - clamped.top - clamped.bottom >= 640,
                "min content height kept");

        // Hinge band: vertical on wide foldable, horizontal on flip.
        int[] band = ScreenFit.hingeBandPx(1600, 2000, 2f, true);
        check(band != null && band[0] == 800 - 24 && band[2] == 800 + 24,
                "vertical hinge band centred");
        int[] flip = ScreenFit.hingeBandPx(800, 2000, 2f, true);
        check(flip != null && flip[0] == 0 && flip[1] == 1000 - 24,
                "horizontal hinge band centred");
        check(ScreenFit.hingeBandPx(1600, 2000, 2f, false) == null,
                "no sensor no band");
        check(ScreenFit.avoidHingeTop(980, 112, flip) != 980,
                "dock pushed out of hinge band");
        check(ScreenFit.avoidHingeTop(100, 112, flip) == 100,
                "dock clear of hinge untouched");

        // Null-safety.
        r = ScreenFit.compute(null, null, null, null, null, 0, 0f);
        check(r.webPadPx.top == 0 && r.cssTopDp == 0, "null inputs safe");

        // Edge-reveal strip (L1/L2): direction follows parked
        // side, ratio 1.3, narrow handle-centred band.
        check(ScreenFit.EDGE_STRIP_WIDTH_DP == 12,
                "edge strip 12dp wide");
        check(ScreenFit.EDGE_STRIP_HALF_HEIGHT_DP == 90,
                "edge strip handle Y +/-90dp");
        check(ScreenFit.edgeReveal(false, 100f, 70f, 0f, 18f),
                "right edge inward (leftward) reveals");
        check(!ScreenFit.edgeReveal(false, 100f, 130f, 0f, 18f),
                "right edge outward does not reveal");
        check(ScreenFit.edgeReveal(true, 100f, 130f, 0f, 18f),
                "left edge inward (rightward) reveals");
        check(!ScreenFit.edgeReveal(true, 100f, 70f, 0f, 18f),
                "left edge outward does not reveal");
        check(!ScreenFit.edgeReveal(true, 100f, 115f, 0f, 18f),
                "travel under threshold does not reveal");
        check(!ScreenFit.edgeReveal(false, 100f, 60f, 40f, 18f),
                "vertical-dominant swipe does not reveal");
        check(ScreenFit.edgeReveal(false, 100f, 60f, 30f, 18f),
                "inward dominates dy by 1.3x reveals");
        check(!ScreenFit.edgeReveal(false, 100f, 61f, 30f, 18f),
                "inward exactly at 1.3x boundary held");

        System.out.println("ScreenFitTest: " + passed + " passed");
    }
}
