/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.List;

/**
 * Desktop-JVM tests for the developer-convenience pure logic:
 * clipboard classification (hint only, never an import), recent
 * imports codec, and the paste-back-to-AI dev report bounds.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/DevConvenience.java \
 *        tests/DevConvenienceTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.DevConvenienceTest
 */
public class DevConvenienceTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static DevConvenience.RecentImport recent(
            String id, String name, String source, long at) {
        DevConvenience.RecentImport r =
                new DevConvenience.RecentImport();
        r.profileId = id;
        r.name = name;
        r.source = source;
        r.atMillis = at;
        return r;
    }

    public static void main(String[] args) {
        // ---- clipboard classification
        check(DevConvenience.classifyClipboard(null).kind
                == DevConvenience.CLIP_NONE, "null -> none");
        check(DevConvenience.classifyClipboard("  ").kind
                == DevConvenience.CLIP_NONE, "blank -> none");
        check(DevConvenience.classifyClipboard("今晚吃火锅").kind
                == DevConvenience.CLIP_NONE, "plain text -> none");
        check(DevConvenience.classifyClipboard("<div>hi").kind
                == DevConvenience.CLIP_NONE,
                "lone unclosed div -> none (no chat false positive)");
        DevConvenience.ClipHint html = DevConvenience
                .classifyClipboard("<!DOCTYPE html><html><head>"
                        + "<title>我的小应用</title></head>"
                        + "<body>hi</body></html>");
        check(html.kind == DevConvenience.CLIP_HTML, "doctype -> html");
        check(html.title.equals("我的小应用"), "title extracted");
        check(DevConvenience.classifyClipboard(
                "<div class=\"a\">x</div>").kind
                == DevConvenience.CLIP_HTML, "paired div -> html");
        check(DevConvenience.classifyClipboard(
                "<script>var a=1;</script>").kind
                == DevConvenience.CLIP_HTML, "paired script -> html");
        DevConvenience.ClipHint url = DevConvenience
                .classifyClipboard("https://example.com/app.stardock");
        check(url.kind == DevConvenience.CLIP_URL, "bare link -> url");
        check(url.title.equals("example.com"), "url host extracted");
        check(DevConvenience.classifyClipboard(
                "看这个 https://example.com/app.html 好玩").kind
                == DevConvenience.CLIP_NONE,
                "link buried in prose -> none");
        check(DevConvenience.classifyClipboard(
                "javascript:alert(1)").kind
                == DevConvenience.CLIP_NONE, "javascript: -> none");
        StringBuilder big = new StringBuilder("<html>");
        while (big.length() <= DevConvenience.MAX_HINT_CHARS) {
            big.append('x');
        }
        check(DevConvenience.classifyClipboard(big.toString()).kind
                == DevConvenience.CLIP_NONE, "oversize -> none");
        check(!html.fingerprint.isEmpty()
                && html.fingerprint.equals(DevConvenience
                .classifyClipboard("<!DOCTYPE html><html><head>"
                        + "<title>我的小应用</title></head>"
                        + "<body>hi</body></html>").fingerprint),
                "fingerprint stable for same content");
        check(!html.fingerprint.equals(url.fingerprint),
                "fingerprint differs across content");
        check(DevConvenience.extractTitle(
                "<TITLE> A &amp; B </TITLE>").equals("A & B"),
                "title entities + case");
        check(DevConvenience.extractTitle("<p>none</p>").isEmpty(),
                "no title -> empty");

        // ---- recent imports
        List<DevConvenience.RecentImport> list =
                DevConvenience.pushRecent(null,
                        recent("p1", "应用一", "clipboard", 100));
        list = DevConvenience.pushRecent(list,
                recent("p2", "应用二",
                        "url https://secret.example/x.stardock", 200));
        check(list.size() == 2 && list.get(0).profileId.equals("p2"),
                "newest first");
        check(list.get(0).source.equals("url"),
                "source sanitised, full URL never stored");
        list = DevConvenience.pushRecent(list,
                recent("p1", "应用一新版", "paste", 300));
        check(list.size() == 2 && list.get(0).profileId.equals("p1")
                && list.get(0).name.equals("应用一新版"),
                "re-import dedupes by profile and moves to front");
        for (int i = 0; i < 12; i++) {
            list = DevConvenience.pushRecent(list,
                    recent("px" + i, "x" + i, "file", 400 + i));
        }
        check(list.size() == DevConvenience.MAX_RECENT,
                "recent capped");
        String encoded = DevConvenience.encodeRecent(list);
        List<DevConvenience.RecentImport> decoded =
                DevConvenience.decodeRecent(encoded);
        check(decoded.size() == list.size()
                && decoded.get(0).profileId
                .equals(list.get(0).profileId)
                && decoded.get(0).atMillis == list.get(0).atMillis,
                "recent codec round-trips");
        check(DevConvenience.decodeRecent("garbage\n\t\t\t")
                .isEmpty(), "corrupt recent data ignored");
        check(DevConvenience.sanitizeSource(null).isEmpty()
                && DevConvenience.sanitizeSource("FILE").equals("file"),
                "sanitizeSource basics");

        // ---- dev report
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            log.append("line ").append(i).append('\n');
        }
        String report = DevConvenience.buildDevReport(
                "Android", "1.22.2", "默认", "index.html",
                decoded, log.toString());
        check(report.contains("```stardock-handoff")
                && report.contains("\"format\":\"stardock-handoff\"")
                && report.contains("\"kind\":\"dev-log\"")
                && report.contains("\"nextAction\":\"fix-and-redeliver\""),
                "report carries machine-readable handoff block");
        String handoff = DevConvenience.buildHandoffInstruction(
                "Android", "1.22.2", "默认\"x", "index.html", decoded);
        check(handoff.contains("交接指令")
                && handoff.contains("\"kind\":\"handoff\"")
                && handoff.contains("默认\\\"x")
                && handoff.contains(".stardock"),
                "handoff instruction copyable + JSON-escaped");
        check(report.contains("开发日志回传")
                && report.contains("Android")
                && report.contains("1.22.2")
                && report.contains("最近导入"),
                "report framing + environment + recent");
        check(report.contains("line 499")
                && !report.contains("line 0\n"),
                "report keeps log tail only");
        check(report.length() <= DevConvenience.MAX_REPORT_CHARS,
                "report size bounded for chat paste");
        String empty = DevConvenience.buildDevReport(
                null, null, null, null, null, "");
        check(empty.contains("(暂无日志)"), "empty log handled");

        System.out.println("ALL " + passed + " CHECKS PASSED");
    }
}
