/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Desktop-JVM tests for BridgeGuard (Android identity boundary):
 * origin normalization, main-frame session binding, web
 * permission origin binding, LocalSite cross-origin policy and
 * the native tier decision (incl. per-read clipboard prompts).
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/BridgeGuard.java \
 *        app/src/main/java/com/mystar/htmlshell/PermissionCore.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageCrypto.java \
 *        tests/BridgeGuardTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.BridgeGuardTest
 */
public class BridgeGuardTest {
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
        String local = "https://app.htmlshell.local/index.html";
        String remote = "https://evil.example/page";

        // ---- origin normalization ----
        check(BridgeGuard.isLocalOrigin(local), "local origin");
        check(BridgeGuard.isLocalOrigin(
                "https://APP.HTMLSHELL.LOCAL:443/x"),
                "local origin case + default port");
        check(BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local./x"),
                "local origin trailing dot");
        check(!BridgeGuard.isLocalOrigin(
                "http://app.htmlshell.local/x"),
                "http local host is not the local origin");
        check(!BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local:8443/x"),
                "local host non-default port is not local origin");
        check(!BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local@evil.example/"),
                "userinfo trick is the evil origin");
        check(!BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local.evil.example/"),
                "suffix host is not local");
        check(!BridgeGuard.isLocalOrigin("javascript:alert(1)"),
                "javascript scheme refused");
        check(!BridgeGuard.isLocalOrigin(null), "null refused");
        check("https://example.com:8443".equals(
                BridgeGuard.normalizeOrigin(
                        "https://Example.COM:8443/a?b#c")),
                "normalize keeps non-default port");
        check(BridgeGuard.isSameOrigin(
                "https://a.example/x", "https://a.example:443/y"),
                "same origin default port");
        check(!BridgeGuard.isSameOrigin(
                "https://a.example/x", "https://b.example/x"),
                "different origins");

        // ---- session binding (profile + origin + generation) ----
        String token = "0123456789abcdef0123456789abcdef"
                + "0123456789abcdef0123456789abcdef";
        BridgeGuard.Session session = new BridgeGuard.Session(
                "profile-a", BridgeGuard.LOCAL_ORIGIN, 7, token);
        check(session.tokenMatches(token), "token matches");
        check(!session.tokenMatches(null), "null token refused");
        check(!session.tokenMatches(""), "empty token refused");
        check(!session.tokenMatches(token.substring(1) + "0"),
                "wrong token refused");
        check(!session.tokenMatches("short"), "short token refused");
        check(session.sameBinding(new BridgeGuard.Session(
                "profile-a", BridgeGuard.LOCAL_ORIGIN, 7, "x")),
                "same binding same generation");
        check(!session.sameBinding(new BridgeGuard.Session(
                "profile-a", BridgeGuard.LOCAL_ORIGIN, 8, token)),
                "reply after navigation dropped (generation)");
        check(!session.sameBinding(new BridgeGuard.Session(
                "profile-b", BridgeGuard.LOCAL_ORIGIN, 7, token)),
                "reply across profiles dropped");
        check(!session.sameBinding(new BridgeGuard.Session(
                "profile-a", "https://evil.example", 7, token)),
                "reply across origins dropped");
        check(!session.sameBinding(null), "no live session dropped");

        // ---- web-standard permission origin binding ----
        check(BridgeGuard.webPermissionOriginAllowed(
                BridgeGuard.LOCAL_ORIGIN, local),
                "local frame under local top allowed");
        check(!BridgeGuard.webPermissionOriginAllowed(
                "https://evil.example", local),
                "remote iframe in local app denied");
        check(!BridgeGuard.webPermissionOriginAllowed(
                "https://evil.example", remote),
                "remote top page denied");
        check(!BridgeGuard.webPermissionOriginAllowed(
                BridgeGuard.LOCAL_ORIGIN, remote),
                "local origin under remote top denied");
        check(!BridgeGuard.webPermissionOriginAllowed(null, local),
                "missing origin denied");
        check(BridgeGuard.fileChooserAllowed(local),
                "file chooser local top");
        check(!BridgeGuard.fileChooserAllowed(remote),
                "file chooser remote top denied");
        check(BridgeGuard.jsDialogAllowed(local, local),
                "js dialog local");
        check(!BridgeGuard.jsDialogAllowed(remote, local),
                "js dialog remote sub-frame spoof denied");
        check(BridgeGuard.jsDialogAllowed(remote, remote),
                "js dialog remote browsing allowed");

        // ---- LocalSite CORS / cross-site policy ----
        check(BridgeGuard.LOCAL_ORIGIN.equals(
                BridgeGuard.corsAllowOrigin(
                        BridgeGuard.LOCAL_ORIGIN)),
                "cors reflects local origin only");
        check(BridgeGuard.corsAllowOrigin("https://evil.example")
                == null, "cors never reflects remote origin");
        check(BridgeGuard.corsAllowOrigin(null) == null,
                "cors no origin no header");
        check(BridgeGuard.crossSiteBlocked(
                "https://evil.example", "cross-site", "empty"),
                "remote fetch of profile file blocked");
        check(BridgeGuard.crossSiteBlocked(
                "https://evil.example", null, "script"),
                "remote script inclusion blocked by origin");
        check(BridgeGuard.crossSiteBlocked(
                null, "cross-site", "iframe"),
                "embedding local site in remote page blocked");
        check(BridgeGuard.crossSiteBlocked(
                null, "cross-site", "image"),
                "cross-site subresource blocked");
        check(!BridgeGuard.crossSiteBlocked(
                null, "cross-site", "document"),
                "cross-site top navigation may open site");
        check(!BridgeGuard.crossSiteBlocked(
                BridgeGuard.LOCAL_ORIGIN, "same-origin", "empty"),
                "local fetch allowed");
        check(!BridgeGuard.crossSiteBlocked(null, null, "document"),
                "header-less main load allowed");
        check(BridgeGuard.crossSiteBlocked(
                "null", "cross-site", "empty"),
                "opaque origin cross-site blocked");

        // ---- StarDock action -> permission mapping ----
        check("clipboard".equals(
                BridgeGuard.sdActionPerm("clipboardRead")),
                "clipboardRead needs clipboard");
        check("location".equals(
                BridgeGuard.sdActionPerm("getLocation")),
                "getLocation needs location");
        check("secureStore".equals(
                BridgeGuard.sdActionPerm("secureGet")),
                "secureGet needs secureStore");
        check("lan".equals(BridgeGuard.sdActionPerm("discoverLAN")),
                "discoverLAN needs lan");
        check(BridgeGuard.sdActionPerm("hostInfo") == null,
                "hostInfo session-only");
        check(BridgeGuard.sdActionPerm("bogus") == null,
                "unknown action no perm (dispatch refuses)");

        // ---- native tier decision ----
        Set<String> declared = set("network", "storage", "camera",
                "clipboard", "files");
        Map<String, Boolean> granted = new HashMap<>();
        Map<String, String> tiers = PermissionCore
                .defaultTiers(declared);
        Set<String> sessionApproved = new HashSet<>();

        check("prompt".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "camera", sessionApproved,
                false, false)),
                "once tier prompts natively (direct call)");
        check("allow".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "camera", sessionApproved,
                false, true)),
                "just-approved authorize covers the call once");
        check("prompt".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "files", sessionApproved,
                false, false)),
                "session tier first call prompts");
        sessionApproved.add("files");
        check("allow".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "files", sessionApproved,
                false, false)),
                "session tier approved allows");
        check("deny".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "location", sessionApproved,
                false, true)),
                "undeclared denied even with authorize grant");
        granted.put("camera", false);
        check("deny".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "camera", sessionApproved,
                false, true)),
                "revoked denied even with authorize grant");
        granted.remove("camera");

        // Clipboard reads: per-read prompt, no silent path.
        sessionApproved.add("clipboard");
        check("prompt".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "clipboard", sessionApproved,
                true, false)),
                "clipboard read prompts despite session approval");
        check("allow".equals(BridgeGuard.tierDecision(declared,
                granted, tiers, "clipboard", sessionApproved,
                true, true)),
                "clipboard read right after authorize allowed");
        Map<String, String> always = new HashMap<>(tiers);
        always.put("clipboard", "always");
        check("prompt".equals(BridgeGuard.tierDecision(declared,
                granted, always, "clipboard", sessionApproved,
                true, false)),
                "clipboard read prompts despite always tier");
        check("allow".equals(BridgeGuard.tierDecision(declared,
                granted, always, "clipboard", sessionApproved,
                false, false)),
                "clipboard write follows tier");

        System.out.println("BridgeGuardTest: " + passed
                + " checks passed");
    }
}
