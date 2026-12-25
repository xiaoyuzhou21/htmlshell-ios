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
        // ---- deep link: open (home-screen shortcut to a profile)
        QuickConnect.DeepLink open = QuickConnect.parseDeepLink(
                "stardock://open?profile=default");
        check(open != null && open.kind.equals("open")
                && open.profileId.equals("default"),
                "open deep link carries profile id");
        String hexId = "0123456789abcdef0123456789abcdef";
        QuickConnect.DeepLink openHex = QuickConnect.parseDeepLink(
                QuickConnect.buildOpenLink(hexId));
        check(openHex != null && openHex.kind.equals("open")
                && openHex.profileId.equals(hexId),
                "open link build/parse round-trips hex id");
        check(QuickConnect.buildOpenLink("../etc") == null
                && QuickConnect.buildOpenLink(null) == null
                && QuickConnect.buildOpenLink("") == null,
                "buildOpenLink refuses invalid ids");
        check(QuickConnect.parseDeepLink("stardock://open")
                == null, "open deep link needs a profile id");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile=") == null,
                "open deep link rejects empty profile id");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile") == null,
                "open deep link rejects valueless profile");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile=%2E%2E%2Fetc") == null,
                "open deep link rejects path traversal id");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile=a/b") == null,
                "open deep link rejects slash in id");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile=a%20b") == null,
                "open deep link rejects space in id");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile=%20default") == null,
                "open deep link does not trim id into validity");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile=a%26b%3Dc") == null,
                "open deep link rejects smuggled parameter syntax");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile="
                        + "a".repeat(65)) == null,
                "open deep link rejects over-long id");
        check(QuickConnect.parseDeepLink(
                "stardock://open?profile="
                        + "a".repeat(64)) != null,
                "open deep link accepts max-length id");
        check(QuickConnect.isValidProfileId("default")
                && QuickConnect.isValidProfileId(hexId)
                && !QuickConnect.isValidProfileId(null)
                && !QuickConnect.isValidProfileId("")
                && !QuickConnect.isValidProfileId("a.b"),
                "profile id shape check");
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

        // ---- WeChat share/open compatibility: temp names,
        // lost extensions, octet-stream / text-plain labels.
        check(QuickConnect.fileKind("site.zip.1",
                "application/octet-stream")
                == QuickConnect.FILE_ARCHIVE,
                "wechat duplicate suffix site.zip.1 is archive");
        check(QuickConnect.fileKind("page.html.tmp", null)
                == QuickConnect.FILE_HTML,
                "temp suffix page.html.tmp is html");
        check(QuickConnect.fileKind("app.stardock.part",
                "application/octet-stream")
                == QuickConnect.FILE_ARCHIVE,
                "partial-download suffix app.stardock.part");
        check(QuickConnect.fileKind("mmexport1735689600000",
                "application/octet-stream")
                == QuickConnect.FILE_SNIFF,
                "wechat opaque temp name is sniffed");
        check(QuickConnect.fileKind("download",
                "text/plain; charset=utf-8")
                == QuickConnect.FILE_SNIFF,
                "text/plain label is sniffed, not refused");
        check(QuickConnect.fileKind("photo.png.1",
                "application/octet-stream")
                == QuickConnect.FILE_UNKNOWN,
                "photo with temp suffix still refused");
        check(QuickConnect.fileKind("site", "application/x-zip")
                == QuickConnect.FILE_ARCHIVE,
                "application/x-zip MIME is archive");
        check(QuickConnect.isStardockFileName("app.stardock.1")
                && QuickConnect.isStardockFileName("app.stardock")
                && !QuickConnect.isStardockFileName(
                        "x.stardock-skill")
                && !QuickConnect.isStardockFileName("site.zip"),
                "mangled .stardock name still a package");

        // ---- content sniff (staged bytes decide)
        byte[] zipHead = {'P', 'K', 3, 4, 20, 0, 0, 0};
        check(QuickConnect.sniffContentKind(zipHead,
                zipHead.length) == QuickConnect.FILE_ARCHIVE,
                "sniff ZIP magic PK\\x03\\x04");
        byte[] emptyZip = {'P', 'K', 5, 6, 0, 0};
        check(QuickConnect.sniffContentKind(emptyZip,
                emptyZip.length) == QuickConnect.FILE_ARCHIVE,
                "sniff empty-zip magic PK\\x05\\x06");
        byte[] htmlHead = ("\uFEFF  <!DOCTYPE html><html>"
                + "<body>hi</body></html>")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        check(QuickConnect.sniffContentKind(htmlHead,
                htmlHead.length) == QuickConnect.FILE_HTML,
                "sniff BOM + doctype html");
        byte[] bareHtml = "<div>hi</div>".getBytes(
                java.nio.charset.StandardCharsets.UTF_8);
        check(QuickConnect.sniffContentKind(bareHtml,
                bareHtml.length) == QuickConnect.FILE_HTML,
                "sniff bare html fragment");
        byte[] pngHead = {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0};
        check(QuickConnect.sniffContentKind(pngHead,
                pngHead.length) == QuickConnect.FILE_UNKNOWN,
                "sniff refuses PNG binary");
        byte[] textHead = "hello world".getBytes(
                java.nio.charset.StandardCharsets.UTF_8);
        check(QuickConnect.sniffContentKind(textHead,
                textHead.length) == QuickConnect.FILE_UNKNOWN,
                "sniff refuses plain text");
        check(QuickConnect.sniffContentKind(new byte[0], 0)
                == QuickConnect.FILE_UNKNOWN,
                "sniff refuses empty file");

        // ---- suggested new-profile name (filename sans ext)
        check(QuickConnect.suggestedProfileName("我的站点.zip")
                .equals("我的站点"),
                "suggested name strips .zip");
        check(QuickConnect.suggestedProfileName("我的站点.zip.1")
                .equals("我的站点"),
                "suggested name strips temp suffix + ext");
        check(QuickConnect.suggestedProfileName("page.html")
                .equals("page"),
                "suggested name strips .html");
        check(QuickConnect.suggestedProfileName(
                "/tmp/mmexport123").equals("mmexport123"),
                "suggested name strips path, keeps opaque name");
        check(QuickConnect.suggestedProfileName(null).isEmpty()
                && QuickConnect.suggestedProfileName("")
                        .isEmpty(),
                "suggested name empty for no name");

        System.out.println("QuickConnectTest: " + passed
                + " checks passed");
    }
}
