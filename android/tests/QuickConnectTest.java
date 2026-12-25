/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Desktop-JVM tests for the 1.6.1 quick-import / connection-method
 * pure logic: stardock:// deep links, pairing text, shared-text
 * and incoming-file classification, and the failure-recommendation
 * order. Intent delivery, the shortcut UI and real scanning need
 * a device (see TESTING.md); they are not covered here.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/LanProtocol.java \
 *        app/src/main/java/com/mystar/htmlshell/QuickConnect.java \
 *        tests/QuickConnectTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.QuickConnectTest
 */
public class QuickConnectTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    public static void main(String[] args) {
        // ---- connection methods: remember + recommend next
        check(QuickConnect.normalizeMethod("scan")
                .equals("scan"), "known method kept");
        check(QuickConnect.normalizeMethod(null)
                .equals("nsd"), "null method defaults to nsd");
        check(QuickConnect.normalizeMethod("bluetooth")
                .equals("nsd"), "unknown method defaults to nsd");
        check(QuickConnect.recommendedAfterFailure("nsd",
                "discovery_failed").equals("scan"),
                "nsd failure recommends scan");
        check(QuickConnect.recommendedAfterFailure("scan",
                "connect_failed").equals("manual"),
                "scan failure recommends manual");
        check(QuickConnect.recommendedAfterFailure("manual",
                "connect_failed").equals("hotspot"),
                "manual failure recommends hotspot");
        check(QuickConnect.recommendedAfterFailure("manual",
                "bad_code").equals("scan"),
                "manual bad code recommends scan (no typing)");
        check(QuickConnect.recommendedAfterFailure("hotspot",
                "connect_failed").equals("usb"),
                "hotspot failure recommends usb fallback");
        check(QuickConnect.recommendedAfterFailure("usb",
                "connect_failed").equals("nsd"),
                "usb failure wraps to nsd");

        // ---- deep link: import
        QuickConnect.DeepLink imp = QuickConnect.parseDeepLink(
                "stardock://import?url=https%3A%2F%2Fexample.com"
                        + "%2Fapp.stardock");
        check(imp != null && imp.kind.equals("import")
                && imp.url.equals(
                        "https://example.com/app.stardock"),
                "import deep link decodes url");
        check(QuickConnect.parseDeepLink(
                "stardock://import?url=file%3A%2F%2F%2Fetc%2Fpasswd")
                == null, "import deep link refuses file:// url");
        check(QuickConnect.parseDeepLink("stardock://import")
                == null, "import deep link needs a url");
        check(QuickConnect.parseDeepLink(
                "https://example.com/app.stardock") == null,
                "non-stardock scheme refused");

        // ---- deep link: join (+ build/parse round-trip)
        String built = QuickConnect.buildJoinLink(
                "192.168.1.5", 54321, "0123", "小明的房间");
        QuickConnect.DeepLink join =
                QuickConnect.parseDeepLink(built);
        check(join != null && join.kind.equals("join")
                && join.host.equals("192.168.1.5")
                && join.port == 54321
                && join.code.equals("0123")
                && join.room.equals("小明的房间"),
                "join link round-trips host/port/code/room");
        QuickConnect.DeepLink addr = QuickConnect.parseDeepLink(
                "stardock://join?addr=192.168.1.5%3A54321&code=1234");
        check(addr != null && addr.host.equals("192.168.1.5")
                && addr.port == 54321, "join link accepts addr=");
        check(QuickConnect.parseDeepLink(
                "stardock://join?host=192.168.1.5&port=54321")
                == null, "join link needs a pairing code");
        check(QuickConnect.parseDeepLink(
                "stardock://join?host=192.168.1.5&port=99999"
                        + "&code=1234") == null,
                "join link rejects out-of-range port");
        check(QuickConnect.parseDeepLink(
                "stardock://join?host=192.168.1.5&port=54321"
                        + "&code=12") == null,
                "join link rejects short code");
        // v2 pairing-QR secret (s=base64url 16B, auth=qr)
        String builtSecret = QuickConnect.buildJoinLink(
                "192.168.1.5", 54321, "0123", "room",
                "oKGio6SlpqeoqaqrrK2urw");
        check(builtSecret.contains("&s=oKGio6SlpqeoqaqrrK2urw"),
                "join link carries s secret");
        QuickConnect.DeepLink joinSecret =
                QuickConnect.parseDeepLink(builtSecret);
        check(joinSecret != null
                && "oKGio6SlpqeoqaqrrK2urw".equals(joinSecret.secret),
                "join link secret round-trips");
        check(join != null && join.secret.isEmpty(),
                "link without s has empty secret (code join)");
        check(QuickConnect.parseDeepLink(
                "stardock://join?host=192.168.1.5&port=54321"
                        + "&code=1234&s=tooshort") == null,
                "malformed s rejected, never downgraded");
        check(QuickConnect.parsePairingText(builtSecret) != null
                && "oKGio6SlpqeoqaqrrK2urw".equals(
                        QuickConnect.parsePairingText(
                                builtSecret).secret),
                "pasted pairing link keeps secret");

        // ---- deep link: lan / shortcuts / junk
        QuickConnect.DeepLink lan = QuickConnect.parseDeepLink(
                "stardock://lan?method=hotspot");
        check(lan != null && lan.kind.equals("lan")
                && lan.method.equals("hotspot"),
                "lan deep link carries method");
        QuickConnect.DeepLink lanBad = QuickConnect.parseDeepLink(
                "stardock://lan?method=bluetooth");
        check(lanBad != null && lanBad.method.isEmpty(),
                "lan deep link drops unknown method");
        check("paste".equals(QuickConnect.parseDeepLink(
                "stardock://paste").kind), "paste deep link");
        check("file".equals(QuickConnect.parseDeepLink(
                "stardock://file").kind), "file deep link");
        check("scan".equals(QuickConnect.parseDeepLink(
                "stardock://scan").kind), "scan deep link");
        check(QuickConnect.parseDeepLink("stardock://wipe")
                == null, "unknown deep-link action refused");
        check(QuickConnect.parseDeepLink(null) == null,
                "null deep link refused");

        // ---- pasted pairing text
        QuickConnect.DeepLink bare = QuickConnect.parsePairingText(
                "192.168.1.5:54321 1234");
        check(bare != null && bare.host.equals("192.168.1.5")
                && bare.port == 54321 && bare.code.equals("1234"),
                "bare addr + code pairing text");
        check(QuickConnect.parsePairingText(
                "192.168.1.5:54321") == null,
                "pairing text needs the code too");
        check(QuickConnect.parsePairingText(
                "stardock://import?url=https%3A%2F%2Fx.y%2Fa.zip")
                == null, "import link is not a pairing link");

        // ---- shared-text classification
        check(QuickConnect.classifySharedText("  ")
                == QuickConnect.TEXT_EMPTY, "blank text is empty");
        check(QuickConnect.classifySharedText(
                "stardock://join?host=192.168.1.5&port=1&code=1234")
                == QuickConnect.TEXT_DEEP_LINK, "deep link text");
        check(QuickConnect.classifySharedText(
                "看看这个 https://example.com/site.zip。")
                == QuickConnect.TEXT_URL, "url inside prose");
        check("https://example.com/site.zip".equals(
                QuickConnect.firstHttpUrl(
                        "看看这个 https://example.com/site.zip。")),
                "url trailing CJK punctuation trimmed");
        check(QuickConnect.classifySharedText(
                "<!DOCTYPE html><html><body>hi</body></html>")
                == QuickConnect.TEXT_HTML, "html document text");
        check(QuickConnect.classifySharedText(
                "<div><a href=\"https://example.com\">x</a></div>")
                == QuickConnect.TEXT_HTML,
                "html wins over a link inside it");
        check(QuickConnect.classifySharedText("<h1>你好</h1>")
                == QuickConnect.TEXT_HTML, "bare heading is html");
        check(QuickConnect.classifySharedText("今晚八点联机")
                == QuickConnect.TEXT_PLAIN, "plain text stays plain");

        // ---- incoming-file classification
        check(QuickConnect.fileKind("game.stardock", null)
                == QuickConnect.FILE_ARCHIVE, ".stardock by name");
        check(QuickConnect.fileKind("SITE.ZIP", null)
                == QuickConnect.FILE_ARCHIVE, ".ZIP upper-case name");
        check(QuickConnect.fileKind("page.htm", null)
                == QuickConnect.FILE_HTML, ".htm by name");
        check(QuickConnect.fileKind("download", "text/html")
                == QuickConnect.FILE_HTML, "html by MIME");
        check(QuickConnect.fileKind("download",
                "application/octet-stream")
                == QuickConnect.FILE_SNIFF,
                "opaque octet-stream is sniffed, not refused");
        check(QuickConnect.fileKind("photo.png", "image/png")
                == QuickConnect.FILE_UNKNOWN,
                "image share refused as unknown");
        check(QuickConnect.fileKind("photo.png",
                "application/octet-stream")
                == QuickConnect.FILE_UNKNOWN,
                "photo mislabelled octet-stream still refused");
        check(QuickConnect.isImportableFileName("a.stardock")
                && !QuickConnect.isImportableFileName("a.png"),
                "importable-name check");

        System.out.println("QuickConnectTest: " + passed
                + " checks passed");
    }
}
