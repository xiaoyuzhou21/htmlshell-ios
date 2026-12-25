/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure logic for the 1.5.1 GitHub links + update self-check, kept
 * free of Android types so the desktop-JVM tests can pin it down.
 * MainActivity does the actual HTTP fetch (background thread) and
 * the dialogs; everything here is a deterministic function of the
 * release JSON text and the version strings.
 *
 * Versioning trap this class exists to avoid: the GitHub release
 * tag is a REPO-level version (e.g. v3.6.0 / v3.7.0, shared with
 * iOS) while the Android app has its own version line (1.5.1).
 * Comparing the tag against the Android versionName would report
 * a phantom update forever, so the Android version is read from
 * the release ASSET name (StarDock-android-X.Y.Z-...apk) or, as a
 * fallback, from an explicit "Android 版 X.Y.Z" mention in the
 * release notes. If neither is present the answer is "unknown"
 * (null) — never a guess from the tag.
 *
 * Mirror fallback: api.github.com is unreachable or rate-limited
 * for some users, so when the API yields no Android version the
 * check falls back to version.json on the repo's main branch —
 * first via the jsDelivr CDN mirror, then raw.githubusercontent.
 * version.json carries an explicit per-platform field
 * ({"tag":"v3.9.4","ios":"3.9.4","android":"1.7.4",...}); only
 * its "android" field is ever compared, never "tag" or "ios".
 */
final class UpdateCheck {

    private UpdateCheck() {
    }

    static final String REPO_URL =
            "https://github.com/xiaoyuzhou21/htmlshell-ios";
    static final String RELEASES_LATEST_URL = REPO_URL + "/releases/latest";
    static final String ISSUES_URL = REPO_URL + "/issues";
    static final String APPS_JSON_URL =
            "https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json";
    static final String INSTALL_PAGE_URL =
            "https://xiaoyuzhou21.github.io/htmlshell-ios/";
    static final String LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/xiaoyuzhou21/htmlshell-ios/releases/latest";
    /** version.json mirrors, tried in this order when the GitHub
     *  API fails or yields no Android version: jsDelivr CDN first
     *  (reachable where api.github.com is not), then raw. */
    static final String VERSION_JSON_JSDELIVR_URL =
            "https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json";
    static final String VERSION_JSON_RAW_URL =
            "https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/version.json";

    /** Update-check sources in fallback order. The first source
     *  that yields a determinate Android version wins; the check
     *  only fails when every source fails. */
    static final String[] UPDATE_SOURCE_URLS = {
            LATEST_RELEASE_API_URL,
            VERSION_JSON_JSDELIVR_URL,
            VERSION_JSON_RAW_URL,
    };

    /** StarDock-android-1.6.0-debug.apk (also matches the same name
     *  inside browser_download_url). Two to four numeric components;
     *  the trailing lookahead keeps "android-1.5.1beta" style names
     *  from silently truncating, while -debug.apk still matches. */
    private static final Pattern ASSET_VERSION = Pattern.compile(
            "(?i)StarDock-android-(\\d+(?:\\.\\d+){1,3})(?=[-._\\s\"']|$)");

    /** Fallback: explicit Android version in the release notes,
     *  e.g. "Android 版 1.6.0", "Android version: 1.6.0",
     *  "安卓版 1.6.0". Three components are required so an OS
     *  mention like "Android 14" can never match. The \\uXXXX
     *  alternatives cover JSON that escapes Chinese characters
     *  （安卓版 = U+5B89 U+5353 U+7248）. */
    private static final Pattern BODY_VERSION = Pattern.compile(
            "(?i)(?:android[-_ ]?(?:版|\\\\u7248|version)?"
                    + "|安卓版?|\\\\u5b89\\\\u5353(?:\\\\u7248)?)"
                    + "\\s*[:：]?\\s*v?(\\d+\\.\\d+\\.\\d+)");

    private static final Pattern HTML_URL = Pattern.compile(
            "\"html_url\"\\s*:\\s*\"([^\"]+)\"");

    private static final Pattern TAG_NAME = Pattern.compile(
            "\"tag_name\"\\s*:\\s*\"([^\"]*)\"");

    /** version.json fields. The quoted key names are exact, so
     *  "tag" never matches the API's "tag_name" and the "android"
     *  value is read as a whole string, then validated as a
     *  version — the neighbouring "ios"/"desktop" fields and the
     *  repo "tag" can never leak into the comparison. */
    private static final Pattern VERSION_JSON_ANDROID = Pattern.compile(
            "\"android\"\\s*:\\s*\"([^\"]*)\"");

    private static final Pattern VERSION_JSON_TAG = Pattern.compile(
            "\"tag\"\\s*:\\s*\"([^\"]*)\"");

    private static final Pattern VERSION_JSON_RELEASE_URL =
            Pattern.compile("\"releaseUrl\"\\s*:\\s*\"([^\"]+)\"");

    /**
     * Parse "1.5.1" / "v1.5" / "1.5.1-debug" into numeric
     * components, or null when the string is not a version at all.
     * A non-numeric suffix on the last component ("1.5.1beta") is
     * ignored; a component with no leading digits rejects the
     * whole string so garbage never compares as a version.
     */
    static int[] parseVersion(String version) {
        if (version == null) return null;
        String s = version.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        if (s.isEmpty()) return null;
        String[] parts = s.split("\\.");
        if (parts.length == 0 || parts.length > 4) return null;
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            int digits = 0;
            while (digits < p.length()
                    && Character.isDigit(p.charAt(digits))) {
                digits++;
            }
            if (digits == 0) return null;
            // Only the last component may carry a suffix.
            if (digits != p.length() && i != parts.length - 1) return null;
            try {
                out[i] = Integer.parseInt(p.substring(0, digits));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }

    /** Numeric compare, missing components count as 0, so
     *  1.6 == 1.6.0 and 1.10 > 1.9. Unparseable input compares
     *  equal (callers that must distinguish use parseVersion). */
    static int compareVersions(String a, String b) {
        int[] pa = parseVersion(a);
        int[] pb = parseVersion(b);
        if (pa == null || pb == null) return 0;
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? pa[i] : 0;
            int vb = i < pb.length ? pb[i] : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    /** True only when both parse and latest is strictly newer. */
    static boolean isNewer(String latest, String current) {
        return parseVersion(latest) != null
                && parseVersion(current) != null
                && compareVersions(latest, current) > 0;
    }

    /**
     * The Android version offered by a latest-release JSON body,
     * or null when it cannot be determined (asset renamed, notes
     * silent) — the caller must then stay quiet on the silent
     * startup check and only point manual checkers at the
     * Release page. When several candidates appear (multiple
     * assets, changelog history in the notes) the highest wins.
     */
    static String extractAndroidVersion(String releaseJson) {
        if (releaseJson == null || releaseJson.isEmpty()) return null;
        String best = maxMatch(ASSET_VERSION, releaseJson);
        if (best != null) return best;
        return maxMatch(BODY_VERSION, releaseJson);
    }

    private static String maxMatch(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        String best = null;
        while (m.find()) {
            String candidate = m.group(1);
            if (parseVersion(candidate) == null) continue;
            if (best == null || compareVersions(candidate, best) > 0) {
                best = candidate;
            }
        }
        return best;
    }

    /** Repo-level tag (e.g. "v3.7.0") for logging only — never
     *  compared against the Android version. Reads the API's
     *  "tag_name" or version.json's "tag". Null when absent. */
    static String extractTagName(String json) {
        if (json == null) return null;
        Matcher m = TAG_NAME.matcher(json);
        if (m.find()) return m.group(1);
        m = VERSION_JSON_TAG.matcher(json);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Release page to open for downloading: the first html_url in
     * the JSON that really points at this repo's releases (asset
     * uploaders also carry html_url fields — those must not win),
     * otherwise the stable /releases/latest URL.
     */
    static String extractReleaseUrl(String releaseJson) {
        if (releaseJson != null) {
            Matcher m = HTML_URL.matcher(releaseJson);
            while (m.find()) {
                String url = m.group(1).replace("\\/", "/");
                if (url.startsWith(REPO_URL + "/releases/")) return url;
            }
        }
        return RELEASES_LATEST_URL;
    }

    /**
     * The Android version from a version.json body
     * ({"tag":"v3.9.4","ios":"3.9.4","android":"1.7.4",...}), or
     * null when the field is missing or not a version. A dotted
     * value is required so a stray "14" (an OS level, a build
     * number) can never pose as the app version; a leading "v"
     * is stripped for display. Only this field is read — "tag"
     * and "ios" are repo/iOS versions and comparing either
     * against the Android versionName would phantom-prompt.
     */
    static String extractAndroidVersionFromVersionJson(String json) {
        if (json == null || json.isEmpty()) return null;
        Matcher m = VERSION_JSON_ANDROID.matcher(json);
        if (!m.find()) return null;
        String version = m.group(1).trim();
        if (version.startsWith("v") || version.startsWith("V")) {
            version = version.substring(1);
        }
        if (!version.contains(".")) return null;
        return parseVersion(version) != null ? version : null;
    }

    /**
     * Download page from a version.json "releaseUrl", validated
     * the same way as the API's html_url: only this repo's own
     * release pages are honoured (a mirror must not be able to
     * send the download button somewhere else), otherwise the
     * stable /releases/latest URL.
     */
    static String extractVersionJsonReleaseUrl(String json) {
        if (json != null) {
            Matcher m = VERSION_JSON_RELEASE_URL.matcher(json);
            if (m.find()) {
                String url = m.group(1).replace("\\/", "/");
                if (url.startsWith(REPO_URL + "/releases/")) return url;
            }
        }
        return RELEASES_LATEST_URL;
    }

    /** What one update source said. androidVersion is null when
     *  the source was fetched but the Android version could not
     *  be determined from it (the caller then tries the next
     *  source, keeping this only for its release-page pointer).
     *  releaseUrl is never null; tag is logging-only. */
    static final class UpdateInfo {
        final String androidVersion;
        final String releaseUrl;
        final String tag;

        UpdateInfo(String androidVersion, String releaseUrl,
                   String tag) {
            this.androidVersion = androidVersion;
            this.releaseUrl = releaseUrl;
            this.tag = tag;
        }
    }

    /** Parse a GitHub latest-release API body; null only for a
     *  null/empty body. */
    static UpdateInfo parseLatestReleaseJson(String json) {
        if (json == null || json.isEmpty()) return null;
        return new UpdateInfo(extractAndroidVersion(json),
                extractReleaseUrl(json), extractTagName(json));
    }

    /** Parse a version.json mirror body; null only for a
     *  null/empty body. */
    static UpdateInfo parseVersionJson(String json) {
        if (json == null || json.isEmpty()) return null;
        return new UpdateInfo(
                extractAndroidVersionFromVersionJson(json),
                extractVersionJsonReleaseUrl(json),
                extractTagName(json));
    }

    /** Parse one UPDATE_SOURCE_URLS response with the parser for
     *  that source's format (API release JSON vs version.json). */
    static UpdateInfo parseUpdateSource(String url, String body) {
        return LATEST_RELEASE_API_URL.equals(url)
                ? parseLatestReleaseJson(body)
                : parseVersionJson(body);
    }

    /**
     * Whether to show the "new version" prompt. A version the
     * user chose to ignore stays silent on the startup check,
     * but a manual "check for updates" always reports what it
     * found — answering "already latest" there would be a lie.
     */
    static boolean shouldPrompt(String current, String latest,
                                String ignoredVersion, boolean manual) {
        if (!isNewer(latest, current)) return false;
        if (manual) return true;
        return ignoredVersion == null
                || compareVersions(ignoredVersion, latest) != 0;
    }
}
