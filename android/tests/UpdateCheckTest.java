/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Desktop-JVM tests for the 1.5.1 update self-check pure logic:
 * version parsing/comparison, Android-version extraction from a
 * GitHub latest-release JSON (asset name first, release notes as
 * fallback, repo tag NEVER used), the version.json mirror
 * fallback (jsDelivr, then raw; only its "android" field is
 * compared), release-URL validation and the prompt/ignore
 * decision. The HTTP fetch and dialogs in MainActivity are
 * covered by the TESTING.md checklist.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        tests/UpdateCheckTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.UpdateCheckTest
 * (The test lives in the app package to reach package-private
 * pure-logic helpers.)
 */
public class UpdateCheckTest {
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

    public static void main(String[] args) {
        // Link constants are exactly the published addresses.
        checkEq(UpdateCheck.REPO_URL,
                "https://github.com/xiaoyuzhou21/htmlshell-ios",
                "repo url");
        checkEq(UpdateCheck.RELEASES_LATEST_URL,
                "https://github.com/xiaoyuzhou21/htmlshell-ios/releases/latest",
                "releases latest url");
        checkEq(UpdateCheck.ISSUES_URL,
                "https://github.com/xiaoyuzhou21/htmlshell-ios/issues",
                "issues url");
        checkEq(UpdateCheck.APPS_JSON_URL,
                "https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json",
                "apps.json url");
        checkEq(UpdateCheck.GAMES_REPO_URL,
                "https://github.com/xiaoyuzhou21/stardock-games",
                "games repo url");
        checkEq(UpdateCheck.MIRROR_README_URL,
                "https://cdn.jsdelivr.net/gh/xiaoyuzhou21/"
                        + "htmlshell-ios@main/README.md",
                "mirror readme url");
        checkEq(UpdateCheck.INSTALL_PAGE_URL,
                "https://xiaoyuzhou21.github.io/htmlshell-ios/",
                "install page url");
        checkEq(UpdateCheck.LATEST_RELEASE_API_URL,
                "https://api.github.com/repos/xiaoyuzhou21/htmlshell-ios/releases/latest",
                "api url");
        checkEq(UpdateCheck.VERSION_JSON_JSDELIVR_URL,
                "https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json",
                "version.json jsdelivr url");
        checkEq(UpdateCheck.VERSION_JSON_RAW_URL,
                "https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/version.json",
                "version.json raw url");
        checkEq(UpdateCheck.VERSION_JSON_JSDMIRROR_URL,
                "https://cdn.jsdmirror.com/gh/xiaoyuzhou21/htmlshell-ios@main/version.json",
                "version.json jsdmirror url");
        // Mirror-first race order: jsDelivr, Fastly, JSDMirror,
        // gcore, Statically, raw, GitHub API last.
        check(UpdateCheck.UPDATE_SOURCE_URLS.length == 7,
                "seven update sources");
        checkEq(UpdateCheck.UPDATE_SOURCE_URLS[0],
                UpdateCheck.VERSION_JSON_JSDELIVR_URL,
                "source 1 is jsdelivr mirror");
        checkEq(UpdateCheck.UPDATE_SOURCE_URLS[2],
                UpdateCheck.VERSION_JSON_JSDMIRROR_URL,
                "source 3 is jsdmirror mirror");
        checkEq(UpdateCheck.UPDATE_SOURCE_URLS[5],
                UpdateCheck.VERSION_JSON_RAW_URL,
                "source 6 is raw");
        checkEq(UpdateCheck.UPDATE_SOURCE_URLS[6],
                UpdateCheck.LATEST_RELEASE_API_URL,
                "github api last");
        // Preferred route first; expired pref ignored.
        long now = System.currentTimeMillis();
        checkEq(UpdateCheck.orderedSources("statically", now, now)[0],
                UpdateCheck.VERSION_JSON_STATICALLY_URL,
                "preferred route first");
        checkEq(UpdateCheck.orderedSources("statically",
                        now - UpdateCheck.NET_PREF_TTL_MS - 1, now)[0],
                UpdateCheck.VERSION_JSON_JSDELIVR_URL,
                "expired pref ignored");
        check(UpdateCheck.shouldRecordPref(null, 0, 0, "jsdelivr",
                300, now), "first probe records pref");
        check(!UpdateCheck.shouldRecordPref("jsdelivr", 300, now,
                "raw", 250, now), "slightly faster does not flap");
        check(UpdateCheck.shouldRecordPref("jsdelivr", 300, now,
                "raw", 100, now), "clearly faster switches pref");
        check(UpdateCheck.retryDelayMs(2)
                > UpdateCheck.retryDelayMs(0), "retry backoff grows");
        // Race winner is the highest version (CDN lag safe).
        java.util.List<UpdateCheck.UpdateInfo> race =
                java.util.Arrays.asList(
                        new UpdateCheck.UpdateInfo("1.2.3", "u", "t"),
                        new UpdateCheck.UpdateInfo(null, "u", "t"),
                        new UpdateCheck.UpdateInfo("1.2.4", "u", "t"));
        checkEq(UpdateCheck.pickBest(race).androidVersion, "1.2.4",
                "pickBest highest version");
        // Official package mirror candidates, mirror-first.
        String[] cand = UpdateCheck.mirrorCandidates(
                "https://raw.githubusercontent.com/xiaoyuzhou21/"
                        + "stardock-games/main/packages/a.stardock");
        check(cand.length == 6
                        && cand[0].startsWith(
                                "https://cdn.jsdelivr.net/")
                        && cand[2].startsWith(
                                "https://cdn.jsdmirror.com/")
                        && cand[5].startsWith(
                                "https://raw.githubusercontent.com/"),
                "mirror candidates mirror-first incl jsdmirror");
        // A jsdmirror-form official URL is recognised as input too.
        check(UpdateCheck.mirrorCandidates(
                        "https://cdn.jsdmirror.com/gh/xiaoyuzhou21/"
                                + "stardock-games@main/packages/a.stardock")
                        .length == 6,
                "jsdmirror input url mirrored");
        check(UpdateCheck.mirrorCandidates(
                        "https://example.com/a.stardock").length == 1,
                "third-party url not mirrored");

        // Version parsing / comparison.
        check(UpdateCheck.parseVersion("1.5.1") != null, "parse 1.5.1");
        check(UpdateCheck.parseVersion("v1.5") != null, "parse v1.5");
        check(UpdateCheck.parseVersion("") == null, "parse empty null");
        check(UpdateCheck.parseVersion(null) == null, "parse null null");
        check(UpdateCheck.parseVersion("abc") == null, "parse abc null");
        check(UpdateCheck.parseVersion("1.5.1beta") == null,
                "parse suffix garbage rejected (strict)");
        check(UpdateCheck.parseVersion("1.5.1-debug") == null,
                "parse hyphen suffix rejected (strict)");
        check(UpdateCheck.parseVersion("1.5.1.4") == null,
                "parse four components rejected (strict)");
        check(UpdateCheck.isPrivateHost("127.0.0.1"),
                "loopback is private");
        check(UpdateCheck.isPrivateHost("192.168.1.2"),
                "LAN is private");
        check(!UpdateCheck.isPrivateHost("example.com"),
                "public host not private");
        check(UpdateCheck.orderedSources("statically",
                        now + 86400000L, now)[0]
                        .equals(UpdateCheck.VERSION_JSON_JSDELIVR_URL),
                "future-dated pref ignored");
        check(UpdateCheck.parseVersion("1.x.1") == null,
                "parse 1.x.1 null");
        check(UpdateCheck.compareVersions("1.5.1", "1.5") > 0,
                "1.5.1 > 1.5");
        check(UpdateCheck.compareVersions("1.6", "1.6.0") == 0,
                "1.6 == 1.6.0");
        check(UpdateCheck.compareVersions("1.10.0", "1.9.9") > 0,
                "1.10 > 1.9 numeric not lexical");
        check(UpdateCheck.compareVersions("v3.7.0", "3.7.0") == 0,
                "v prefix ignored");
        check(UpdateCheck.isNewer("1.6.0", "1.5.1"), "1.6.0 newer");
        check(!UpdateCheck.isNewer("1.5.1", "1.5.1"), "same not newer");
        check(!UpdateCheck.isNewer("1.5.0", "1.5.1"), "older not newer");
        check(!UpdateCheck.isNewer(null, "1.5.1"), "null latest safe");
        check(!UpdateCheck.isNewer("1.6.0", ""), "empty current safe");

        // Asset-name extraction (primary path).
        String withAsset = "{"
                + "\"tag_name\":\"v3.7.0\","
                + "\"html_url\":\"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.7.0\","
                + "\"body\":\"iOS 3.7.0 / Android 版同步更新\","
                + "\"assets\":["
                + "{\"name\":\"StarDock-3.7.0.ipa\","
                + "\"browser_download_url\":\"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/download/v3.7.0/StarDock-3.7.0.ipa\","
                + "\"uploader\":{\"html_url\":\"https://github.com/xiaoyuzhou21\"}},"
                + "{\"name\":\"StarDock-android-1.6.0-debug.apk\","
                + "\"browser_download_url\":\"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/download/v3.7.0/StarDock-android-1.6.0-debug.apk\"}"
                + "]}";
        checkEq(UpdateCheck.extractAndroidVersion(withAsset), "1.6.0",
                "android version from asset name, not tag v3.7.0");
        checkEq(UpdateCheck.extractTagName(withAsset), "v3.7.0",
                "tag extracted for logging");
        checkEq(UpdateCheck.extractReleaseUrl(withAsset),
                "https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.7.0",
                "release url, not uploader url");

        // Two-component asset names (the 1.5 shape) still parse.
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"assets\":[{\"name\":\"StarDock-android-1.5-debug.apk\"}]}"),
                "1.5", "two-component asset version");

        // Several Android assets: highest wins.
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"assets\":["
                                + "{\"name\":\"StarDock-android-1.5.1-debug.apk\"},"
                                + "{\"name\":\"StarDock-android-1.6.0-debug.apk\"}]}"),
                "1.6.0", "max asset version wins");

        // THE trap: tag-only release must be unknown, never a
        // phantom "3.7.0 > 1.5.1" update.
        String tagOnly = "{\"tag_name\":\"v3.7.0\","
                + "\"html_url\":\"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.7.0\","
                + "\"body\":\"iOS 版 3.7.0 发布。需要 Android 14 或更高。\","
                + "\"assets\":[{\"name\":\"StarDock-3.7.0.ipa\"}]}";
        checkEq(UpdateCheck.extractAndroidVersion(tagOnly), null,
                "tag-only release is unknown, no phantom update");

        // Body fallback shapes.
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"tag_name\":\"v3.7.0\",\"body\":\"Android 版 1.6.1 已发布\"}"),
                "1.6.1", "body Android 版 X.Y.Z");
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"body\":\"安卓版：1.6.2\"}"),
                "1.6.2", "body 安卓版：X.Y.Z");
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"body\":\"Android version: 1.6.3\"}"),
                "1.6.3", "body Android version X.Y.Z");
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"body\":\"Android \\u7248 1.6.4\"}"),
                "1.6.4", "body escaped-unicode 版");
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"body\":\"\\u5b89\\u5353\\u7248 1.6.5\"}"),
                "1.6.5", "body escaped-unicode 安卓版");
        // OS-version mentions must not match the fallback.
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"body\":\"Requires Android 14, iOS 17.4.1\"}"),
                null, "OS versions do not match body fallback");
        // Asset beats body when both exist.
        checkEq(UpdateCheck.extractAndroidVersion(
                        "{\"body\":\"Android 版 9.9.9\","
                                + "\"assets\":[{\"name\":\"StarDock-android-1.6.0-debug.apk\"}]}"),
                "1.6.0", "asset wins over body");

        // Release-URL validation / fallback.
        checkEq(UpdateCheck.extractReleaseUrl("{}"),
                UpdateCheck.RELEASES_LATEST_URL,
                "release url fallback");
        checkEq(UpdateCheck.extractReleaseUrl(
                        "{\"html_url\":\"https://evil.example/releases/tag/v9\"}"),
                UpdateCheck.RELEASES_LATEST_URL,
                "foreign html_url rejected");
        checkEq(UpdateCheck.extractReleaseUrl(null),
                UpdateCheck.RELEASES_LATEST_URL,
                "null json release url fallback");
        checkEq(UpdateCheck.extractAndroidVersion(null), null,
                "null json version null");
        checkEq(UpdateCheck.extractTagName("{}"), null,
                "missing tag null");

        // version.json mirror parsing: only the "android" field
        // counts — tag v3.9.4 and ios 3.9.4 must never leak into
        // the Android comparison (the same phantom-update trap
        // as the API tag).
        String versionJson = "{\"tag\":\"v3.9.4\",\"ios\":\"3.9.4\","
                + "\"android\":\"1.7.4\",\"desktop\":\"1.2.4\","
                + "\"releaseUrl\":\"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.9.4\"}";
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        versionJson),
                "1.7.4", "version.json android field, not tag/ios");
        checkEq(UpdateCheck.extractTagName(versionJson), "v3.9.4",
                "version.json tag for logging");
        checkEq(UpdateCheck.extractVersionJsonReleaseUrl(versionJson),
                "https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.9.4",
                "version.json releaseUrl");
        // Field order / whitespace / v-prefix shapes.
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "{ \"android\" : \"v1.8.0\" , \"tag\" : \"v3.10.0\" }"),
                "1.8.0", "version.json spacing and v prefix stripped");
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "{\"android\":\"1.8\"}"),
                "1.8", "version.json two-component android");
        // Missing / invalid android field is unknown, never a
        // guess from tag or ios.
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "{\"tag\":\"v3.9.4\",\"ios\":\"3.9.4\"}"),
                null, "version.json without android is unknown");
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "{\"android\":\"\"}"),
                null, "version.json empty android unknown");
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "{\"android\":\"abc\"}"),
                null, "version.json garbage android unknown");
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "{\"android\":\"14\"}"),
                null, "version.json bare number android unknown");
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(null),
                null, "version.json null unknown");
        checkEq(UpdateCheck.extractAndroidVersionFromVersionJson(
                        "<html>captive portal</html>"),
                null, "version.json non-json unknown");
        // releaseUrl validation mirrors the API html_url rules.
        checkEq(UpdateCheck.extractVersionJsonReleaseUrl(
                        "{\"android\":\"1.7.4\"}"),
                UpdateCheck.RELEASES_LATEST_URL,
                "version.json missing releaseUrl fallback");
        checkEq(UpdateCheck.extractVersionJsonReleaseUrl(
                        "{\"releaseUrl\":\"https://evil.example/releases/tag/v9\"}"),
                UpdateCheck.RELEASES_LATEST_URL,
                "version.json foreign releaseUrl rejected");
        checkEq(UpdateCheck.extractVersionJsonReleaseUrl(
                        "{\"releaseUrl\":\"https:\\/\\/github.com\\/xiaoyuzhou21\\/htmlshell-ios\\/releases\\/latest\"}"),
                "https://github.com/xiaoyuzhou21/htmlshell-ios/releases/latest",
                "version.json escaped-slash releaseUrl");

        // Per-source dispatch: API body via the API URL,
        // version.json via either mirror URL.
        UpdateCheck.UpdateInfo fromApi = UpdateCheck.parseUpdateSource(
                UpdateCheck.LATEST_RELEASE_API_URL, withAsset);
        checkEq(fromApi.androidVersion, "1.6.0",
                "dispatch api source");
        checkEq(fromApi.releaseUrl,
                "https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.7.0",
                "dispatch api release url");
        checkEq(fromApi.tag, "v3.7.0", "dispatch api tag");
        UpdateCheck.UpdateInfo fromJsdelivr =
                UpdateCheck.parseUpdateSource(
                        UpdateCheck.VERSION_JSON_JSDELIVR_URL,
                        versionJson);
        checkEq(fromJsdelivr.androidVersion, "1.7.4",
                "dispatch jsdelivr mirror");
        UpdateCheck.UpdateInfo fromRaw = UpdateCheck.parseUpdateSource(
                UpdateCheck.VERSION_JSON_RAW_URL, versionJson);
        checkEq(fromRaw.androidVersion, "1.7.4",
                "dispatch raw mirror");
        checkEq(fromRaw.tag, "v3.9.4", "dispatch mirror tag");
        // Fetched-but-unknown keeps a release-page pointer so a
        // manual check can still send the user somewhere real;
        // only a null/empty body parses to null.
        UpdateCheck.UpdateInfo unknownApi =
                UpdateCheck.parseLatestReleaseJson(tagOnly);
        checkEq(unknownApi.androidVersion, null,
                "tag-only api info version unknown");
        checkEq(unknownApi.releaseUrl,
                "https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.7.0",
                "tag-only api info keeps release url");
        check(UpdateCheck.parseVersionJson("") == null,
                "empty mirror body parses null");
        check(UpdateCheck.parseLatestReleaseJson(null) == null,
                "null api body parses null");
        // A mirror version drives the same prompt decision.
        check(UpdateCheck.shouldPrompt("1.7.3",
                        fromJsdelivr.androidVersion, null, false),
                "mirror newer version prompts");
        check(!UpdateCheck.shouldPrompt("1.7.4",
                        fromJsdelivr.androidVersion, null, false),
                "mirror same version quiet");

        // Prompt decision: ignore respected silently, manual
        // always reports, up-to-date never prompts.
        check(UpdateCheck.shouldPrompt("1.5.1", "1.6.0", null, false),
                "silent prompt on newer");
        check(!UpdateCheck.shouldPrompt("1.5.1", "1.6.0", "1.6.0",
                false), "ignored version stays silent");
        check(!UpdateCheck.shouldPrompt("1.5.1", "1.6", "1.6.0",
                false), "ignored 1.6.0 covers latest 1.6");
        check(UpdateCheck.shouldPrompt("1.5.1", "1.6.0", "1.6.0",
                true), "manual check reports ignored version");
        check(UpdateCheck.shouldPrompt("1.5.1", "1.7.0", "1.6.0",
                false), "newer than ignored prompts again");
        check(!UpdateCheck.shouldPrompt("1.5.1", "1.5.1", null, true),
                "up to date never prompts");
        check(!UpdateCheck.shouldPrompt("1.5.1", null, null, true),
                "unknown never prompts");

        System.out.println("UpdateCheckTest: " + passed
                + " checks passed");
    }
}
