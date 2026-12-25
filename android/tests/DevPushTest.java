package com.mystar.htmlshell;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;

/**
 * Desktop-JVM tests for the 1.6 DevPush receiver pure logic:
 * header/manifest parsing + validation, accept/reject/done reply
 * lines, body intake with sha256 verification, the 200MB cap,
 * QR import-link parsing (LAN-only), hot-sync grant decisions and
 * display sanitising. Socket/NSD/UI behaviour needs a real phone
 * + computer on one Wi-Fi (see TESTING.md); it is not covered here.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/LanProtocol.java \
 *        app/src/main/java/com/mystar/htmlshell/DevPush.java \
 *        tests/DevPushTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.DevPushTest
 */
public class DevPushTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static String sha256(byte[] data) throws Exception {
        return DevPush.hex(MessageDigest.getInstance("SHA-256")
                .digest(data));
    }

    private static String header(String size, String sha, String extra) {
        return "{\"type\":\"dev-push\",\"v\":1,"
                + "\"projectId\":\"proj-abc_123\","
                + "\"name\":\"我的项目\","
                + "\"fileName\":\"x.stardock\","
                + "\"size\":" + size + ","
                + "\"sha256\":\"" + sha + "\","
                + "\"sender\":\"Alejandro 的 Mac\""
                + (extra == null ? "" : "," + extra) + "}";
    }

    public static void main(String[] args) throws Exception {
        String sha = sha256("hello".getBytes(StandardCharsets.UTF_8));

        // ---- header: happy path with manifest + hot
        DevPush.HeaderResult r = DevPush.parseHeader(header("12345", sha,
                "\"hot\":true,\"manifest\":{\"name\":\"我的项目\","
                        + "\"entry\":\"index.html\","
                        + "\"permissions\":[\"camera\",\"lan\"],"
                        + "\"lan\":true,\"formatVersion\":1}"));
        check(r.header != null && r.error == null, "valid header parses");
        check("proj-abc_123".equals(r.header.projectId), "projectId");
        check("我的项目".equals(r.header.name), "name UTF-8");
        check(r.header.size == 12345, "size");
        check(sha.equals(r.header.sha256), "sha256 kept lowercase");
        check(r.header.hot, "hot flag");
        check(r.header.manifest != null
                && "index.html".equals(r.header.manifest.entry)
                && r.header.manifest.lan
                && r.header.manifest.formatVersion == 1
                && r.header.manifest.permissions.size() == 2,
                "manifest fields");

        // ---- header: manifest null / absent, hot absent
        r = DevPush.parseHeader(header("10", sha, "\"manifest\":null"));
        check(r.header != null && r.header.manifest == null
                && !r.header.hot, "null manifest, cold push");

        // ---- header: rejections carry machine-readable reasons
        check("bad_header".equals(
                DevPush.parseHeader("not json").error), "garbage header");
        check("bad_header".equals(
                DevPush.parseHeader("[1,2]").error), "non-object header");
        check("bad_type".equals(DevPush.parseHeader(
                header("10", sha, null).replace("dev-push", "hello"))
                .error), "wrong type");
        check("bad_version".equals(DevPush.parseHeader(
                header("10", sha, null).replace("\"v\":1", "\"v\":2"))
                .error), "wrong version");
        check("bad_project_id".equals(DevPush.parseHeader(
                header("10", sha, null).replace("proj-abc_123", ""))
                .error), "empty projectId");
        check("bad_project_id".equals(DevPush.parseHeader(
                header("10", sha, null).replace(
                        "proj-abc_123", "a b\\nc")).error),
                "projectId with whitespace/control");
        check("bad_size".equals(
                DevPush.parseHeader(header("0", sha, null)).error),
                "zero size");
        check("bad_size".equals(
                DevPush.parseHeader(header("-5", sha, null)).error),
                "negative size");
        check("bad_size".equals(
                DevPush.parseHeader(header("1.5", sha, null)).error),
                "fractional size");
        check("too_large".equals(DevPush.parseHeader(header(
                String.valueOf(DevPush.MAX_PACKAGE_BYTES + 1), sha, null))
                .error), "over 200MB cap");
        check(DevPush.parseHeader(header(
                String.valueOf(DevPush.MAX_PACKAGE_BYTES), sha, null))
                .header != null, "exactly 200MB allowed");
        check("bad_sha256".equals(
                DevPush.parseHeader(header("10", "xyz", null)).error),
                "bad sha256");
        check("bad_sha256".equals(DevPush.parseHeader(
                header("10", sha.substring(1), null)).error),
                "short sha256");
        // Uppercase sha is normalised, not rejected.
        r = DevPush.parseHeader(header("10", sha.toUpperCase(), null));
        check(r.header != null && sha.equals(r.header.sha256),
                "uppercase sha normalised");

        // ---- header: hostile display fields are tamed
        r = DevPush.parseHeader("{\"type\":\"dev-push\",\"v\":1,"
                + "\"projectId\":\"p1\",\"name\":\"a\\u0001b  c\","
                + "\"fileName\":\"../../etc/passwd\","
                + "\"size\":10,\"sha256\":\"" + sha + "\","
                + "\"sender\":\"x\"}");
        check(r.header != null && "ab c".equals(r.header.name),
                "control chars stripped from name");
        check("passwd".equals(r.header.fileName),
                "fileName reduced to basename");

        // ---- manifest parsing
        DevPush.Manifest man = DevPush.parseManifestJson(
                "{\"name\":\"Demo\",\"entry\":\"./sub/main.html\","
                        + "\"projectId\":\"stable-1\","
                        + "\"permissions\":[\"camera\",\"camera\",42,\"\"],"
                        + "\"formatVersion\":1}");
        check(man != null && "sub/main.html".equals(man.entry),
                "manifest entry ./ stripped");
        check("stable-1".equals(man.id), "manifest projectId");
        check(man.permissions.size() == 1, "permissions deduped/filtered");
        check(DevPush.parseManifestJson("{broken") == null,
                "broken manifest is null, not fatal");
        man = DevPush.parseManifestJson(
                "{\"entry\":\"../escape.html\"}");
        check(man != null && man.entry == null,
                "traversal entry dropped");
        man = DevPush.parseManifestJson("{\"entry\":\"/abs.html\"}");
        check(man != null && man.entry == null, "absolute entry dropped");
        man = DevPush.parseManifestJson("{\"entry\":\"C:\\\\x.html\"}");
        check(man != null && man.entry == null, "drive entry dropped");

        // ---- reply lines
        check("{\"type\":\"accept\"}".equals(DevPush.acceptLine()),
                "accept line");
        check("{\"type\":\"reject\",\"reason\":\"busy\"}"
                .equals(DevPush.rejectLine("busy")), "reject line");
        check("{\"type\":\"done\",\"ok\":true}"
                .equals(DevPush.doneLine(true, null)), "done ok line");
        check("{\"type\":\"done\",\"ok\":false,"
                .concat("\"error\":\"sha256_mismatch\"}")
                .equals(DevPush.doneLine(false, "sha256_mismatch")),
                "done error line");
        check(DevPush.rejectLine("a\"b").contains("a\\\"b"),
                "reply reason JSON-escaped");

        // ---- NSD TXT attributes (protocol)
        String[][] txt = DevPush.txtAttributes("小明的手机");
        check(txt.length == 4
                && "name".equals(txt[0][0]) && "小明的手机".equals(txt[0][1])
                && "platform".equals(txt[1][0])
                && "android".equals(txt[1][1])
                && "app".equals(txt[2][0]) && "StarDock".equals(txt[2][1])
                && "v".equals(txt[3][0]) && "1".equals(txt[3][1]),
                "TXT attributes name/platform/app/v");

        // ---- body intake + sha256
        byte[] body = "hello stardock".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DevPush.ReceiveResult rr = DevPush.receiveBody(
                new ByteArrayInputStream(body), out, body.length,
                sha256(body));
        check(rr.ok && rr.bytes == body.length
                && java.util.Arrays.equals(out.toByteArray(), body),
                "body received + verified");

        // Extra bytes after the declared size are never consumed.
        byte[] padded = new byte[body.length + 5];
        System.arraycopy(body, 0, padded, 0, body.length);
        ByteArrayInputStream pin = new ByteArrayInputStream(padded);
        rr = DevPush.receiveBody(pin, new ByteArrayOutputStream(),
                body.length, sha256(body));
        check(rr.ok && pin.available() == 5,
                "reads exactly size bytes");

        rr = DevPush.receiveBody(new ByteArrayInputStream(body),
                new ByteArrayOutputStream(), body.length,
                sha256("other".getBytes(StandardCharsets.UTF_8)));
        check(!rr.ok && "sha256_mismatch".equals(rr.error),
                "sha mismatch reported");
        rr = DevPush.receiveBody(new ByteArrayInputStream(body),
                new ByteArrayOutputStream(), body.length + 10,
                sha256(body));
        check(!rr.ok && "truncated".equals(rr.error)
                && rr.bytes == body.length, "truncated body reported");

        // ---- capped copy (QR download)
        out = new ByteArrayOutputStream();
        check(DevPush.copyCapped(new ByteArrayInputStream(body), out,
                1024) == body.length, "copyCapped under cap");
        check(DevPush.copyCapped(new ByteArrayInputStream(body),
                new ByteArrayOutputStream(), 4) == -1,
                "copyCapped over cap");

        // ---- QR import link
        DevPush.ImportLink link = DevPush.parseImportLink(
                "stardock://import?url="
                        + "http%3A%2F%2F192.168.1.5%3A54321%2Fd%2Ftok123");
        check(link != null
                && "http://192.168.1.5:54321/d/tok123".equals(link.url)
                && "192.168.1.5".equals(link.host) && link.port == 54321,
                "QR link parses");
        check(DevPush.parseImportLink(
                "stardock://import?url=https%3A%2F%2F192.168.1.5%2Fd%2Ft")
                == null, "https inner link refused");
        check(DevPush.parseImportLink(
                "stardock://import?url=http%3A%2F%2F8.8.8.8%2Fd%2Ft")
                == null, "public-IP inner link refused");
        check(DevPush.parseImportLink(
                "stardock://import?url=http%3A%2F%2Fevil.example%2Fd%2Ft")
                == null, "hostname inner link refused");
        check(DevPush.parseImportLink("stardock://import") == null,
                "missing url param refused");
        check(DevPush.parseImportLink(
                "stardock://other?url=http%3A%2F%2F10.0.0.2%2Fd%2Ft")
                == null, "wrong host refused");
        check(DevPush.parseImportLink(
                "https://example.com/?url=x") == null,
                "wrong scheme refused");
        check(DevPush.parseImportLink(null) == null, "null link refused");
        link = DevPush.parseImportLink(
                "stardock://import?url=http%3A%2F%2F10.0.0.2%2Fd%2Ft");
        check(link != null && link.port == 80, "default port 80");
        check(DevPush.parseLanHttpUrl("http://user@192.168.1.5/d/t")
                == null, "userinfo refused");
        check(DevPush.parseLanHttpUrl("http://192.168.1.5:99999/d/t")
                == null, "bad port refused");

        // ---- hot-sync grant decision
        Set<String> grants = new HashSet<>();
        grants.add(DevPush.pairKey("Mac", "proj-1"));
        check(DevPush.shouldAutoAccept(true, true, grants, "Mac", "proj-1"),
                "hot + granted auto-accepts");
        check(!DevPush.shouldAutoAccept(false, true, grants,
                "Mac", "proj-1"), "cold push always confirms");
        check(!DevPush.shouldAutoAccept(true, false, grants,
                "Mac", "proj-1"), "global auto-sync off confirms");
        check(!DevPush.shouldAutoAccept(true, true, grants,
                "OtherPC", "proj-1"), "other sender confirms");
        check(!DevPush.shouldAutoAccept(true, true, grants,
                "Mac", "proj-2"), "other project confirms");
        check(!DevPush.shouldAutoAccept(true, true, null, "Mac", "proj-1"),
                "no grants confirms");

        // ---- display helpers
        check("512 B".equals(DevPush.formatSize(512)), "size B");
        check("1.5 KB".equals(DevPush.formatSize(1536)), "size KB");
        check("12 MB".equals(DevPush.formatSize(12L * 1024 * 1024)),
                "size MB");
        check("200 MB".equals(DevPush.formatSize(
                DevPush.MAX_PACKAGE_BYTES)), "size cap display");
        check(DevPush.isSafeEntryPath("a/b/index.html"), "safe entry");
        check(!DevPush.isSafeEntryPath("a/../b.html"), "unsafe entry ..");
        check(!DevPush.isSafeEntryPath(""), "empty entry unsafe");
        check(DevPush.sanitizeId("abc-DEF_123.x") != null, "id ok");
        check(DevPush.sanitizeId("has space") == null, "id space refused");
        check(DevPush.sanitizeId(null) == null, "id null refused");

        // ---- JSON reader robustness
        Object parsed = DevPush.Json.parse(
                "{\"a\":[1,true,null,\"x\\u661f\\ud83d\\ude00\"]}");
        check(parsed instanceof java.util.Map, "json object");
        java.util.List<?> arr = (java.util.List<?>)
                ((java.util.Map<?, ?>) parsed).get("a");
        check("x星😀".equals(arr.get(3)), "json unicode + surrogate pair");
        boolean threw = false;
        try {
            StringBuilder deep = new StringBuilder();
            for (int i = 0; i < 100; i++) deep.append('[');
            DevPush.Json.parse(deep.toString());
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "json depth capped");

        System.out.println("ALL " + passed + " DevPush tests passed");
    }
}
