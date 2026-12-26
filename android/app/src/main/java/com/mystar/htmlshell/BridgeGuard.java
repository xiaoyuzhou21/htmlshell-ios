/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Identity boundary for the Android page bridge (pure Java, unit
 * tested on the desktop JVM).
 *
 * A {@code @JavascriptInterface} object is reachable from EVERY
 * frame in the WebView and the platform does not tell the host
 * which frame/origin called it, so checking the top-page URL is
 * not an identity check: a remote iframe inside the imported
 * local site used to inherit the local page's bridge. The host
 * therefore mints a per-navigation capability token and hands it
 * only to the main frame of the local origin, inside the closure
 * of the injected script (never on {@code window}). Every bridge
 * method must present the token; a remote top page is never
 * injected, and a sub-frame cannot read the main frame's closure.
 * The token is bound to (profile, origin, navigation generation)
 * so a call or an asynchronous reply from a previous page,
 * profile or origin is dropped instead of landing in the next
 * page (currentTopUrl race).
 *
 * Web-standard permission callbacks (getUserMedia, geolocation)
 * do carry the requesting origin; those are bound to the local
 * origin here. The file chooser carries no origin, so it is
 * bound to a local top page plus an explicit host confirmation.
 */
final class BridgeGuard {

    static final String LOCAL_HOST = "app.htmlshell.local";
    static final String LOCAL_ORIGIN = "https://" + LOCAL_HOST;

    private BridgeGuard() {
    }

    /** One main-frame bridge session: who may call, and which
     *  navigation async replies may land in. */
    static final class Session {
        final String profileId;
        final String origin;
        final long generation;
        private final String token;
        /** Token bytes precomputed once at mint: tokenMatches runs
         *  on every bridge call and used to allocate two UTF-8
         *  byte arrays per check. */
        private final byte[] tokenBytes;

        Session(String profileId, String origin, long generation,
                String token) {
            this.profileId = profileId == null ? "" : profileId;
            this.origin = origin;
            this.generation = generation;
            this.token = token;
            this.tokenBytes = token == null ? null
                    : token.getBytes(StandardCharsets.UTF_8);
        }

        /** Token for the injected main-frame closure only.
         *  Package-private: page JS never sees this accessor,
         *  only the value inside the closure. */
        String injectionToken() {
            return token;
        }

        /** Constant-time token check; null/short tokens fail.
         *  Compares against the precomputed token bytes (one
         *  allocation for the presented token instead of two). */
        boolean tokenMatches(String presented) {
            if (presented == null || token == null
                    || presented.length() != token.length()
                    || token.length() < 32) {
                return false;
            }
            return java.security.MessageDigest.isEqual(
                    presented.getBytes(StandardCharsets.UTF_8),
                    tokenBytes);
        }

        /** Same principal + same navigation: async replies and
         *  pending picker/permission results may only land while
         *  this still holds against the live session. */
        boolean sameBinding(Session other) {
            return other != null
                    && generation == other.generation
                    && profileId.equals(other.profileId)
                    && origin != null && origin.equals(other.origin);
        }
    }

    /**
     * Normalize a URL or origin string to {@code scheme://host}
     * (plus a non-default port), or null when it is not an
     * http/https origin we can reason about. Userinfo, missing
     * hosts and non-http(s) schemes are refused rather than
     * guessed at: {@code https://app.htmlshell.local@evil/} is
     * the evil origin, never the local one.
     */
    static String normalizeOrigin(String urlOrOrigin) {
        if (urlOrOrigin == null) return null;
        // Fast path: the exact local origin / a local URL is the
        // overwhelmingly common call (every navigation, dialog,
        // permission and intercept check). Exact-prefix equality
        // only — anything that merely resembles the local origin
        // (userinfo, suffix hosts, ports, case tricks) falls
        // through to the full validation below, unchanged.
        if (urlOrOrigin.equals(LOCAL_ORIGIN)
                || urlOrOrigin.startsWith(LOCAL_ORIGIN + "/")) {
            return LOCAL_ORIGIN;
        }
        String s = urlOrOrigin;
        if (!s.isEmpty() && (s.charAt(0) <= ' '
                || s.charAt(s.length() - 1) <= ' ')) {
            s = s.trim();
        }
        int schemeEnd = s.indexOf("://");
        if (schemeEnd <= 0) return null;
        String scheme;
        if (schemeEnd == 5 && s.regionMatches(true, 0, "https", 0, 5)) {
            scheme = "https";
        } else if (schemeEnd == 4
                && s.regionMatches(true, 0, "http", 0, 4)) {
            scheme = "http";
        } else {
            return null;
        }
        String rest = s.substring(schemeEnd + 3);
        int authorityEnd = rest.length();
        for (char sep : new char[]{'/', '?', '#'}) {
            int i = rest.indexOf(sep);
            if (i >= 0 && i < authorityEnd) authorityEnd = i;
        }
        String authority = rest.substring(0, authorityEnd);
        if (authority.isEmpty() || authority.indexOf('@') >= 0
                || authority.indexOf('%') >= 0) {
            return null;
        }
        String host;
        String port = null;
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            if (close < 0) return null;
            host = authority.substring(0, close + 1);
            if (close + 1 < authority.length()) {
                if (authority.charAt(close + 1) != ':') return null;
                port = authority.substring(close + 2);
            }
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon >= 0) {
                host = authority.substring(0, colon);
                port = authority.substring(colon + 1);
            } else {
                host = authority;
            }
        }
        host = PermissionCore.lowerIfNeeded(host);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (!isValidHost(host)) {
            return null;
        }
        if (port != null) {
            if (!isValidPort(port)) return null;
            int p;
            try {
                p = Integer.parseInt(port);
            } catch (NumberFormatException e) {
                return null;
            }
            if (p <= 0 || p > 65535) return null;
            boolean isDefault = ("https".equals(scheme) && p == 443)
                    || ("http".equals(scheme) && p == 80);
            if (!isDefault) return scheme + "://" + host + ":" + p;
        }
        return scheme + "://" + host;
    }

    /** Manual equivalent of the previous host regex
     *  \[[0-9a-f:]+\]|[a-z0-9]([a-z0-9.-]*[a-z0-9])? — regex
     *  compilation/matching per call was the dominant cost of
     *  normalizeOrigin (~2.3us measured). Input is already
     *  lower-cased. Equivalence is pinned by BridgeGuardTest. */
    private static boolean isValidHost(String host) {
        int n = host.length();
        if (n == 0) return false;
        if (host.charAt(0) == '[') {
            if (n < 3 || host.charAt(n - 1) != ']') return false;
            for (int i = 1; i < n - 1; i++) {
                char c = host.charAt(i);
                if (!((c >= '0' && c <= '9')
                        || (c >= 'a' && c <= 'f') || c == ':')) {
                    return false;
                }
            }
            return true;
        }
        if (!isHostAlnum(host.charAt(0))) return false;
        if (n == 1) return true;
        if (!isHostAlnum(host.charAt(n - 1))) return false;
        for (int i = 1; i < n - 1; i++) {
            char c = host.charAt(i);
            if (!isHostAlnum(c) && c != '.' && c != '-') return false;
        }
        return true;
    }

    private static boolean isHostAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    private static boolean isValidPort(String port) {
        int n = port.length();
        if (n == 0 || n > 5) return false;
        for (int i = 0; i < n; i++) {
            char c = port.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    static boolean isLocalOrigin(String urlOrOrigin) {
        return LOCAL_ORIGIN.equals(normalizeOrigin(urlOrOrigin));
    }

    static boolean isSameOrigin(String a, String b) {
        String oa = normalizeOrigin(a);
        return oa != null && oa.equals(normalizeOrigin(b));
    }

    /**
     * getUserMedia / geolocation: the requesting frame's origin
     * must be the local site origin AND the top page must be the
     * local site. A remote top page gets no package permissions,
     * and a remote sub-frame inside the local page gets none
     * either (its origin is not the local origin). A same-origin
     * local sub-frame is the imported app itself.
     */
    static boolean webPermissionOriginAllowed(String requestOrigin,
                                              String topUrl) {
        return isLocalOrigin(requestOrigin) && isLocalOrigin(topUrl);
    }

    /** File chooser: the platform gives no requesting origin, so
     *  the strongest available binding is a local top page (the
     *  host additionally confirms with the user before opening
     *  the picker, naming the local site). */
    static boolean fileChooserAllowed(String topUrl) {
        return isLocalOrigin(topUrl);
    }

    /** JS dialog (alert/confirm/prompt): when the top page is
     *  the local site, only the local origin may raise shell
     *  dialogs; a remote sub-frame must not spoof the app. On a
     *  remote top page, dialogs are ordinary browsing. */
    static boolean jsDialogAllowed(String dialogUrl, String topUrl) {
        if (!isLocalOrigin(topUrl)) return true;
        return isLocalOrigin(dialogUrl);
    }

    // ---- LocalSite cross-origin policy ----

    /** CORS: only the local origin itself is reflected. Remote
     *  pages get no Access-Control-Allow-Origin at all, so a
     *  cross-origin fetch of profile files fails in the browser
     *  instead of reading them. */
    static String corsAllowOrigin(String requestOrigin) {
        return isLocalOrigin(requestOrigin) ? LOCAL_ORIGIN : null;
    }

    /**
     * Whether serving a local file to this request would cross
     * the identity boundary: any non-local Origin header, or a
     * cross-site subresource/iframe fetch (script/img inclusion
     * and embedding the local site inside a remote page). A
     * cross-site top-level document navigation is the user
     * opening the site and is allowed; same-origin and
     * header-less main-frame loads are allowed.
     */
    static boolean crossSiteBlocked(String requestOrigin,
                                    String secFetchSite,
                                    String secFetchDest) {
        if (requestOrigin != null && !requestOrigin.trim().isEmpty()
                && !"null".equals(requestOrigin.trim())) {
            return !isLocalOrigin(requestOrigin);
        }
        if ("cross-site".equals(secFetchSite)) {
            // Top-level navigation (dest=document) may open the
            // site; embedding it (iframe) or pulling its files
            // as subresources from another site may not.
            return !"document".equals(secFetchDest);
        }
        return false;
    }

    // ---- StarDock action -> permission (native tier gate) ----

    /** Permission a StarDock host action needs, or null for
     *  local-session-only actions (hostInfo, shortcut, widget). */
    static String sdActionPerm(String action) {
        if (action == null) return null;
        switch (action) {
            case "notify":
                return PackageManifest.PERM_NOTIFICATIONS;
            case "secureGet":
            case "secureSet":
            case "secureRemove":
                return PackageManifest.PERM_SECURE_STORE;
            case "pickFile":
            case "saveFile":
                return PackageManifest.PERM_FILES;
            case "pickMedia":
                return PackageManifest.PERM_PHOTOS;
            case "takePhoto":
                return PackageManifest.PERM_CAMERA;
            case "getLocation":
                return PackageManifest.PERM_LOCATION;
            case "clipboardRead":
            case "clipboardWrite":
                return PackageManifest.PERM_CLIPBOARD;
            case "requestBluetooth":
                return PackageManifest.PERM_BLUETOOTH;
            case "nfcRead":
            case "nfcWrite":
                return PackageManifest.PERM_NFC;
            case "discoverLAN":
                return PackageManifest.PERM_LAN;
            case "backgroundSyncRegister":
            case "backgroundSyncUnregister":
            case "backgroundSyncList":
            case "backgroundSyncPending":
                return PackageManifest.PERM_BACKGROUND_SYNC;
            default:
                return null;
        }
    }

    /**
     * Native tier decision for one call: "allow" | "prompt" |
     * "deny". This is the enforcement point — the JS layer's
     * authorize() is only a convenience that pre-asks; a direct
     * bridge call that skips it lands here and prompts natively.
     *
     * Clipboard READS always prompt per read (both the
     * navigator.clipboard polyfill and StarDock.clipboard), so
     * there is no silent-read path; the one exception is a read
     * immediately following an authorize() the user just
     * approved, which is that same consent, consumed once.
     */
    static String tierDecision(Set<String> declared,
                               Map<String, Boolean> granted,
                               Map<String, String> tiers, String perm,
                               Set<String> sessionApproved,
                               boolean clipboardRead,
                               boolean justAuthorized) {
        String decision = PermissionCore.decide(declared, granted,
                tiers, perm, sessionApproved);
        if ("deny".equals(decision)) return "deny";
        // The user just approved authorize() for this call:
        // that consent covers it, once.
        if (justAuthorized) return "allow";
        if (clipboardRead) return "prompt";
        return decision;
    }
}
