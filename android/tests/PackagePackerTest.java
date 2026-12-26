/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Desktop-JVM tests for in-app share packaging (PackagePacker):
 * plain pack by default, opt-in encrypted pack round-trips
 * through the real manifest parser + PackageCrypto unwrap/decrypt,
 * wrong key fails, .key file parse (key-first import) is strict.
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/PackageCrypto.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        app/src/main/java/com/mystar/htmlshell/PermissionCore.java \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/PackagePacker.java \
 *        tests/PackagePackerTest.java
 *      java -cp /tmp/t:<android.jar> \
 *        com.mystar.htmlshell.PackagePackerTest
 */
public class PackagePackerTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static byte[] zipEntry(File zip, String name)
            throws Exception {
        try (ZipInputStream in = new ZipInputStream(
                Files.newInputStream(zip.toPath()))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.getName().equals(name)) {
                    ByteArrayOutputStream out =
                            new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                    return out.toByteArray();
                }
            }
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("sdpack-test")
                .toFile();
        File www = new File(root, "www");
        new File(www, "assets").mkdirs();
        String index = "<html><body><h1>hi</h1></body></html>";
        String big = "x".repeat(600 * 1024);
        Files.write(new File(www, "index.html").toPath(),
                index.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(www, "assets/app.js").toPath(),
                ("console.log(1);" + big)
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(www, "assets/empty.txt").toPath(),
                new byte[0]);
        // Stale root manifest must be replaced, not packed as-is.
        Files.write(new File(www, "manifest.json").toPath(),
                "{\"formatVersion\":1,\"name\":\"stale\"}"
                        .getBytes(StandardCharsets.UTF_8));

        PackageManifest base = PackageManifest.parse(
                "{\"formatVersion\":1,\"id\":\"com.example.app\","
                        + "\"name\":\"示例\",\"version\":\"1.2\","
                        + "\"author\":\"作者\",\"entry\":\"index.html\","
                        + "\"permissions\":[\"storage\"]}");

        // ---- plain pack (default) ----
        File plain = new File(root, "plain.stardock");
        PackagePacker.Result r = PackagePacker.pack(www, base,
                "示例", "index.html", false, plain, null);
        check(r.distributionId == null, "plain pack has no dist id");
        PackageManifest pm = PackageManifest.parse(new String(
                zipEntry(plain, "manifest.json"),
                StandardCharsets.UTF_8));
        check(!pm.isEncrypted() && pm.formatVersion == 1,
                "plain manifest formatVersion=1 unencrypted");
        check("示例".equals(pm.name)
                        && "com.example.app".equals(pm.pkgId)
                        && pm.permissions.contains("storage"),
                "plain manifest carries declared metadata");
        check(index.equals(new String(
                        zipEntry(plain, "index.html"),
                        StandardCharsets.UTF_8)),
                "plain index.html packed verbatim");

        // ---- encrypted pack (opt-in) ----
        File enc = new File(root, "enc.stardock");
        File key = new File(root, "enc.key");
        r = PackagePacker.pack(www, base, "示例", "index.html",
                true, enc, key);
        check(r.distributionId != null
                        && r.distributionId.length() == 32,
                "encrypted pack has distribution id");
        check(key.isFile(), "key file written separately");
        byte[] keyBytes = Files.readAllBytes(key.toPath());
        PackageCrypto.ParsedKey parsed =
                PackageCrypto.parseKeyFile(keyBytes);
        check(parsed != null
                        && r.distributionId.equals(
                                parsed.distributionId)
                        && "com.example.app".equals(parsed.packageId)
                        && parsed.secret.length == 32,
                "key file parses (key-first shape)");
        check(("dist:" + r.distributionId).equals(
                        PackageCrypto.storageIdForDistribution(
                                parsed.distributionId)),
                "key-first vault slot matches package slot");

        PackageManifest em = PackageManifest.parse(new String(
                zipEntry(enc, "manifest.json"),
                StandardCharsets.UTF_8));
        check(em.isChunkedEncrypted() && em.formatVersion == 2,
                "encrypted manifest formatVersion=2 chunked");
        check(r.distributionId.equals(em.encDistributionId)
                        && r.distributionId.equals(
                                em.provDistributionId),
                "provenance id matches watermark id");
        check(em.encEncryptedFiles.size() == 3
                        && em.encPlainFiles.isEmpty(),
                "all content files encrypted, none plain");
        check(("dist:" + r.distributionId).equals(
                        PackageCrypto.storageId(em)),
                "package vault slot matches key-first slot");

        byte[] secret = PackageCrypto.resolveKey(null, keyBytes, em);
        byte[] cek = PackageCrypto.unwrapContentKey(secret, em,
                null);
        check(cek != null, "key unwraps CEK");
        for (int i = 0; i < em.encEncryptedFiles.size(); i++) {
            String rel = em.encEncryptedFiles.get(i);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PackageCrypto.decryptChunkedStream(
                    new ByteArrayInputStream(zipEntry(enc, rel)),
                    out, cek, em, rel, i, null);
            String text = out.toString(StandardCharsets.UTF_8);
            if (rel.equals("index.html")) {
                check(text.contains("<!--stardock-wm:"
                                + r.distributionId + "--></body>"),
                        "html watermark before </body>");
            } else if (rel.equals("assets/app.js")) {
                check(text.equals("console.log(1);" + big),
                        "multi-chunk file decrypts verbatim");
            } else {
                check(text.isEmpty(), "empty file decrypts empty");
            }
        }

        // Wrong key must not unwrap.
        byte[] wrong = parsed.secret.clone();
        wrong[0] ^= 1;
        check(PackageCrypto.unwrapContentKey(wrong, em, null)
                        == null,
                "wrong key does not unwrap");

        // Two encrypted packs never share keys/ids.
        File enc2 = new File(root, "enc2.stardock");
        File key2 = new File(root, "enc2.key");
        PackagePacker.Result r2 = PackagePacker.pack(www, base,
                "示例", "index.html", true, enc2, key2);
        check(!r2.distributionId.equals(r.distributionId),
                "each encrypted pack gets a fresh distribution id");

        // ---- strict .key parse ----
        check(PackageCrypto.parseKeyFile(null) == null,
                "null key file rejected");
        check(PackageCrypto.parseKeyFile(
                        "not json".getBytes(StandardCharsets.UTF_8))
                        == null,
                "non-json key file rejected");
        check(PackageCrypto.parseKeyFile(("{\"format\":"
                        + "\"other\",\"distributionId\":\""
                        + r.distributionId
                        + "\",\"licenseSecret\":\"AAAA\"}")
                        .getBytes(StandardCharsets.UTF_8)) == null,
                "wrong format/short secret rejected");
        check(PackageCrypto.parseKeyFile(new byte[
                        PackageCrypto.MAX_KEY_FILE_BYTES + 1]) == null,
                "oversize key file rejected");

        System.out.println("PackagePackerTest: " + passed
                + " checks passed");
    }
}
