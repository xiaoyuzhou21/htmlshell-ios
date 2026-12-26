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
 * QR import-link parsing (LAN-only), hot-sync grant + pairing
 * token decisions (round-3 R3-P1-1) and display sanitising.
 * Socket/NSD/UI behaviour needs a real phone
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
        check(txt.length == 6
                && "name".equals(txt[0][0]) && "小明的手机".equals(txt[0][1])
                && "platform".equals(txt[1][0])
                && "android".equals(txt[1][1])
                && "app".equals(txt[2][0]) && "StarDock".equals(txt[2][1])
                && "v".equals(txt[3][0]) && "1".equals(txt[3][1])
                && "resume".equals(txt[4][0])
                && "1".equals(txt[4][1])
                && "pairAuth".equals(txt[5][0])
                && "2".equals(txt[5][1]),
                "TXT attributes name/platform/app/v/resume/pairAuth");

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

        // ---- resume （断点续传）: header, accept offset, body
        DevPush.HeaderResult rh = DevPush.parseHeader(header(
                "100", sha, "\"resume\":true,\"offset\":40"));
        check(rh.header != null && rh.header.resume
                && rh.header.offset == 40,
                "resume header parses resume+offset");
        check("bad_offset".equals(DevPush.parseHeader(header(
                "100", sha, "\"resume\":true,\"offset\":101"))
                .error), "offset past size refused");
        check("bad_offset".equals(DevPush.parseHeader(header(
                "100", sha, "\"offset\":-1")).error),
                "negative offset refused");
        check("{\"type\":\"accept\",\"offset\":40}".equals(
                DevPush.acceptLine(40)), "accept carries offset");
        check(DevPush.doneLineWithOffset("truncated", 40)
                .contains("\"offset\":40"),
                "done failure carries held offset");
        // Held prefix 6 bytes + streamed remainder verifies.
        byte[] prefix = java.util.Arrays.copyOf(body, 6);
        byte[] rest = java.util.Arrays.copyOfRange(
                body, 6, body.length);
        ByteArrayOutputStream resumedOut =
                new ByteArrayOutputStream();
        resumedOut.write(prefix);
        rr = DevPush.receiveBodyResumed(
                new ByteArrayInputStream(rest),
                new ByteArrayInputStream(prefix), resumedOut,
                prefix.length, body.length, sha256(body));
        check(rr.ok && rr.bytes == body.length
                && java.util.Arrays.equals(
                        resumedOut.toByteArray(), body),
                "resumed body appends + verifies whole file");
        // Complete prefix, zero body bytes (import-failed retry).
        rr = DevPush.receiveBodyResumed(
                new ByteArrayInputStream(new byte[0]),
                new ByteArrayInputStream(body),
                new ByteArrayOutputStream(),
                body.length, body.length, sha256(body));
        check(rr.ok && rr.bytes == body.length,
                "full prefix resumes with no body bytes");
        // Truncated resume reports total held for the next try.
        rr = DevPush.receiveBodyResumed(
                new ByteArrayInputStream(
                        java.util.Arrays.copyOf(rest, 3)),
                new ByteArrayInputStream(prefix),
                new ByteArrayOutputStream(),
                prefix.length, body.length, sha256(body));
        check(!rr.ok && "truncated".equals(rr.error)
                && rr.bytes == prefix.length + 3,
                "truncated resume reports held total");
        // Wrong prefix bytes fail the whole-file hash.
        byte[] wrongPrefix = prefix.clone();
        wrongPrefix[0] ^= 1;
        rr = DevPush.receiveBodyResumed(
                new ByteArrayInputStream(rest),
                new ByteArrayInputStream(wrongPrefix),
                new ByteArrayOutputStream(),
                prefix.length, body.length, sha256(body));
        check(!rr.ok && "sha256_mismatch".equals(rr.error),
                "corrupt prefix fails sha256");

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

        // ---- pairing token (round-3 R3-P1-1 regression):
        // sender+projectId are self-reported, so silent receive
        // additionally requires the token issued at authorisation
        // time; only its SHA-256 is ever persisted.
        String token = DevPush.newPairToken();
        check(token.length() == 64 && DevPush.isSha256Hex(token)
                && token.equals(token.toLowerCase()),
                "pair token is 256-bit lowercase hex");
        check(!token.equals(DevPush.newPairToken()),
                "pair tokens are random");
        String tokenHash = DevPush.pairTokenHash(token);
        check(tokenHash != null && !tokenHash.equals(token)
                && tokenHash.equals(sha256(
                        token.getBytes(StandardCharsets.UTF_8))),
                "only SHA-256 of token is stored");
        check(DevPush.normalizePairToken(token.toUpperCase())
                .equals(token), "uppercase token normalised");
        check(DevPush.normalizePairToken("xyz") == null
                && DevPush.normalizePairToken(null) == null
                && DevPush.pairTokenHash("xyz") == null,
                "malformed token never matches");

        // Header carries the token (normalised); absent/malformed
        // parses to null, i.e. manual confirmation, not rejection.
        r = DevPush.parseHeader(header("10", sha,
                "\"hot\":true,\"pairToken\":\""
                        + token.toUpperCase() + "\""));
        check(r.header != null && token.equals(r.header.pairToken),
                "header pairToken parsed + normalised");
        r = DevPush.parseHeader(header("10", sha,
                "\"hot\":true,\"pairToken\":\"not-a-token\""));
        check(r.header != null && r.header.pairToken == null,
                "malformed header pairToken dropped, push still parses");
        r = DevPush.parseHeader(header("10", sha, "\"hot\":true"));
        check(r.header != null && r.header.pairToken == null,
                "absent pairToken is null");

        // Done reply carries a freshly issued token on success
        // only; failures never carry one.
        check(("{\"type\":\"done\",\"ok\":true,\"pairToken\":\""
                + token
                + "\",\"pairTokenTransport\":\"manual-plain\"}")
                        .equals(DevPush.doneLine(
                                true, null, token)),
                "manual done carries token labelled manual-plain");
        check("{\"type\":\"done\",\"ok\":true}".equals(
                DevPush.doneLine(true, null, "junk")),
                "done ok drops malformed token");
        check(!DevPush.doneLine(false, "import_failed", token)
                .contains(token),
                "done failure never carries a token");

        // ---- pair-auth-v2 grant decision + HMAC proofs
        java.util.List<String> approved =
                java.util.Arrays.asList("camera", "lan");
        long now = System.currentTimeMillis();
        long expires = now + DevPush.PAIR_TOKEN_TTL_MS;
        Set<String> grants = DevPush.updatedGrants(null, "Mac",
                "proj-1", tokenHash, approved, expires);
        check(grants.size() == 1
                && !grants.iterator().next().contains(token),
                "grant record stores hash, never the token");
        DevPush.Grant decoded =
                DevPush.decodeGrant(grants.iterator().next());
        check(decoded != null && "Mac".equals(decoded.sender)
                && "proj-1".equals(decoded.projectId)
                && tokenHash.equals(decoded.tokenHash)
                && decoded.expiresAt == expires
                && decoded.permissions.equals(approved),
                "grant record round-trips with expiry");
        check(tokenHash.equals(DevPush.grantTokenHashFor(true, true,
                grants, "Mac", "proj-1", approved, now)),
                "hot + granted + unexpired proceeds to challenge");
        check(tokenHash.equals(DevPush.grantTokenHashFor(true, true,
                grants, "Mac", "proj-1",
                java.util.Collections.singletonList("camera"), now)),
                "declared permissions subset proceeds");
        check(DevPush.grantTokenHashFor(true, true, grants, "Mac",
                "proj-1", java.util.Arrays.asList("camera", "storage"),
                now) == null,
                "permissions beyond approved fail closed");
        check(DevPush.grantTokenHashFor(false, true, grants,
                "Mac", "proj-1", approved, now) == null,
                "cold push never challenges");
        check(DevPush.grantTokenHashFor(true, false, grants,
                "Mac", "proj-1", approved, now) == null,
                "global auto-sync off fails closed");
        check(DevPush.grantTokenHashFor(true, true, grants,
                "OtherPC", "proj-1", approved, now) == null,
                "other sender fails closed");
        check(DevPush.grantTokenHashFor(true, true, grants,
                "Mac", "proj-2", approved, now) == null,
                "other project fails closed");
        check(DevPush.grantTokenHashFor(true, true, grants,
                "Mac", "proj-1", approved, expires + 1) == null,
                "expired grant fails closed (re-pair manually)");
        check(DevPush.grantTokenHashFor(true, true, null, "Mac",
                "proj-1", approved, now) == null, "no grants fails closed");

        // Pre-expiry / pre-token legacy grants are inert for hot.
        Set<String> legacy = new HashSet<>();
        legacy.add(DevPush.pairKey("Mac", "proj-1"));
        DevPush.Grant legacyGrant =
                DevPush.decodeGrant(legacy.iterator().next());
        check(legacyGrant != null && legacyGrant.tokenHash.isEmpty(),
                "legacy grant decodes without token hash");
        check(DevPush.grantTokenHashFor(true, true, legacy, "Mac",
                "proj-1", null, now) == null,
                "legacy grant never challenges");
        Set<String> noExpiry = new HashSet<>();
        noExpiry.add("Mac\nproj-1\n" + tokenHash + "\ncamera\nlan");
        check(DevPush.decodeGrant(noExpiry.iterator().next())
                        .permissions.equals(approved),
                "pre-expiry record permissions still decode");
        check(DevPush.grantTokenHashFor(true, true, noExpiry, "Mac",
                "proj-1", approved, now) == null,
                "pre-expiry grant fails hot closed");

        // Re-authorising rotates: old hash dies, new one works.
        String token2 = DevPush.newPairToken();
        Set<String> rotated = DevPush.updatedGrants(legacy, "Mac",
                "proj-1", DevPush.pairTokenHash(token2), approved,
                expires);
        check(rotated.size() == 1, "re-authorise replaces record");
        check(DevPush.pairTokenHash(token2).equals(
                DevPush.grantTokenHashFor(true, true, rotated,
                        "Mac", "proj-1", approved, now)),
                "rotated-in grant challenges with new hash");

        check(DevPush.decodeGrant("") == null
                && DevPush.decodeGrant("only-one-field") == null
                && DevPush.decodeGrant(null) == null,
                "malformed grant records refused");
        Set<String> many = null;
        for (int i = 0; i < DevPush.MAX_GRANTS + 5; i++) {
            many = DevPush.updatedGrants(many, "Mac", "proj-" + i,
                    tokenHash, null, expires);
        }
        check(many.size() == DevPush.MAX_GRANTS,
                "grant table capped at " + DevPush.MAX_GRANTS);
        check(tokenHash.equals(DevPush.grantTokenHashFor(true, true,
                many, "Mac", "proj-" + (DevPush.MAX_GRANTS + 4),
                null, now)),
                "newest grant survives the cap");

        // pair-auth-v2 HMAC cross-platform vector (desktop
        // devpush.js pairAuthProofWithKey, key=SHA-256(token)).
        String vecHash = "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb";
        check("7dac5f2b77a1c96af67104f2d3263c222be6c46bb192b1d6e88e0b31956d86ac".equals(DevPush.pairAuthProof(
                vecHash, "server", "clientNonce-123456",
                "serverNonce-654321", "Mac", "proj-1",
                "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", 12345)),
                "pair-auth server proof matches desktop vector");
        check(DevPush.verifyPairAuthProof(vecHash, "client",
                "clientNonce-123456", "serverNonce-654321", "Mac",
                "proj-1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", 12345, "e3d3819261cc0b26d0b9fd941ddcf7a717d6c2e5d4e166cf25f73762a9d612aa"),
                "pair-auth client proof verifies");
        check(!DevPush.verifyPairAuthProof(vecHash, "client",
                "clientNonce-123456", "serverNonce-654321", "Mac",
                "proj-1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", 999, "e3d3819261cc0b26d0b9fd941ddcf7a717d6c2e5d4e166cf25f73762a9d612aa"),
                "pair-auth proof binds package size");
        check(DevPush.parseAuthProof(
                "{\"type\":\"auth-proof\",\"proof\":\""
                        + "e3d3819261cc0b26d0b9fd941ddcf7a717d6c2e5d4e166cf25f73762a9d612aa" + "\"}")
                        .equals("e3d3819261cc0b26d0b9fd941ddcf7a717d6c2e5d4e166cf25f73762a9d612aa"),
                "auth-proof line parses");
        r = DevPush.parseHeader(header("10", sha,
                "\"hot\":true,\"pairAuth\":{\"v\":2,"
                        + "\"clientNonce\":\"clientNonce-123456\"}"));
        check(r.header != null && "clientNonce-123456".equals(
                r.header.pairAuthClientNonce),
                "pairAuth clientNonce parsed");
        r = DevPush.parseHeader(header("10", sha,
                "\"hot\":true,\"pairAuth\":{\"v\":1,"
                        + "\"clientNonce\":\"clientNonce-123456\"}"));
        check(r.header == null, "pairAuth v1 refused");
        check(DevPush.doneLine(true, null, token, expires).contains(
                "\"pairTokenExpiresAt\":" + expires),
                "done carries token expiry");

        // pair-rotate-v1 known-answer vector, shared with
        // desktop devpush.js pairRotateEncryptWithKey and iOS
        // HSDevPushRotateDoneFields: old token a*64 (hash is the
        // sealing key), new token b*64, nonce 12x0x07.
        String oldToken = "a".repeat(64);
        String newToken = "b".repeat(64);
        byte[] rotateNonce = new byte[12];
        java.util.Arrays.fill(rotateNonce, (byte) 7);
        String sealed = DevPush.rotateDoneLine(newToken, 999,
                DevPush.pairTokenHash(oldToken), "c".repeat(64),
                "cn", "sn", "s", "p", "d".repeat(64), 123,
                rotateNonce);
        check(sealed != null
                && sealed.contains("\"pairTokenEnc\"")
                && sealed.contains(
                        "\"nonce\":\"BwcHBwcHBwcHBwcH\"")
                && sealed.contains("\"ct\":\"4DONaD4ccpvm45LJ_"
                        + "VSlra3uWfTXOmHb1z8OPXcUwlFyyzqUQRwp2wox"
                        + "wOCA9Ff4\"")
                && sealed.contains("\"doneMac\":\"3557a2fd6c04c72"
                        + "f9e82d85622d4fef33eede90999fe94b6e60ea0d"
                        + "691dfd165\"")
                && sealed.contains(
                        "\"pairTokenTransport\":\"enc-v1\""),
                "pair-rotate-v1 sealed done matches desktop vector");
        check(sealed != null && !sealed.contains(newToken)
                && !sealed.contains("\"pairToken\":"),
                "sealed rotation carries no plaintext token");
        check(DevPush.rotateDoneLine(newToken, 999, "junk",
                "c".repeat(64), "cn", "sn", "s", "p",
                "d".repeat(64), 123, rotateNonce) == null,
                "sealing without old tokenHash refused");

        // Claimed permissions are cleaned like approved ones
        // (lowercase/dedupe), so case cannot smuggle a subset
        // mismatch either way.
        DevPush.Header claimedHeader = DevPush.parseHeader(
                header("10", sha, "\"manifest\":{\"permissions\":"
                        + "[\"Camera\",\"camera\",\"LAN\"]}")).header;
        check(DevPush.claimedPermissions(claimedHeader).equals(
                java.util.Arrays.asList("camera", "lan")),
                "claimed permissions cleaned + deduped");
        check(DevPush.claimedPermissions(
                DevPush.parseHeader(header("10", sha, null)).header)
                .isEmpty(), "no manifest claims no permissions");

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
