/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Desktop-JVM regression tests for the 2026-12-25 crash audit
 * (audit-android.md + audit-fuzz.md Android items): CD/local
 * differential confirmation bypass (F1), duplicate entries, GBK
 * filenames (F11), deep-nested LAN JSON (2.1/F4),
 * unknownPermissions caps (5.6/F7), swap/www_prev recovery (5.1),
 * path depth, manifest binding, QuickConnect bounds (8.1),
 * DevPush id sanitising (F14) and entry CRC32 verification
 * (round-2 audit R4).
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/LanProtocol.java \
 *        app/src/main/java/com/mystar/htmlshell/QuickConnect.java \
 *        app/src/main/java/com/mystar/htmlshell/DevPush.java \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        app/src/main/java/com/mystar/htmlshell/Profiles.java \
 *        app/src/main/java/com/mystar/htmlshell/CrashLog.java \
 *        app/src/main/java/com/mystar/htmlshell/Importer.java \
 *        tests/CrashAuditRegressionTest.java
 *      java -cp /tmp/t:<android.jar> \
 *        com.mystar.htmlshell.CrashAuditRegressionTest
 */
public class CrashAuditRegressionTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static File tempDir(String tag) throws IOException {
        return Files.createTempDirectory("stardock-" + tag)
                .toFile();
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()),
                StandardCharsets.UTF_8);
    }

    private static void writeZip(File out, String[][] entries)
            throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(
                new FileOutputStream(out))) {
            for (String[] e : entries) {
                zip.putNextEntry(new ZipEntry(e[0]));
                zip.write(e[1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }

    /** Zero the first entry's CRC32 in both its local header
     *  and the central directory (fuzz z08 crc-zero shape):
     *  content stays readable, only the checksum lies. */
    private static void corruptFirstEntryCrc(File zip)
            throws IOException {
        byte[] bytes = Files.readAllBytes(zip.toPath());
        // Local header of entry 0 is at offset 0; CRC at +14.
        for (int i = 0; i < 4; i++) bytes[14 + i] = 0;
        // EOCD is the last 22 bytes (no archive comment);
        // central-directory offset is at EOCD+16, first CD
        // record's CRC at CD+16.
        int eocd = bytes.length - 22;
        int cd = (bytes[eocd + 16] & 0xff)
                | ((bytes[eocd + 17] & 0xff) << 8)
                | ((bytes[eocd + 18] & 0xff) << 16)
                | ((bytes[eocd + 19] & 0xff) << 24);
        for (int i = 0; i < 4; i++) bytes[cd + 16 + i] = 0;
        Files.write(zip.toPath(), bytes);
    }

    // ---- hand-built ZIP for the CD/local differential ----
    private static class LocalEntry {
        String name;
        byte[] data;
        int offset;
        long crc;
    }

    private static void put16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >> 8) & 0xff);
    }

    private static void put32(ByteArrayOutputStream out, long v) {
        out.write((int) (v & 0xff));
        out.write((int) ((v >> 8) & 0xff));
        out.write((int) ((v >> 16) & 0xff));
        out.write((int) ((v >> 24) & 0xff));
    }

    /** Local stream carries every entry; the central directory
     *  lists only the first {@code cdCount}. A local-stream reader
     *  (old importZip) would land the hidden later entries; a
     *  central-directory reader (peek + importZipFile) must not. */
    private static File writeDifferentialZip(File out,
                                             String[][] entries,
                                             int cdCount)
            throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        List<LocalEntry> locals = new ArrayList<>();
        for (String[] e : entries) {
            LocalEntry le = new LocalEntry();
            le.name = e[0];
            le.data = e[1].getBytes(StandardCharsets.UTF_8);
            CRC32 crc = new CRC32();
            crc.update(le.data);
            le.crc = crc.getValue();
            le.offset = body.size();
            byte[] name = le.name.getBytes(StandardCharsets.UTF_8);
            put32(body, 0x04034b50L);
            put16(body, 20);
            put16(body, 0x800); // UTF-8 flag
            put16(body, 0);     // stored
            put16(body, 0);
            put16(body, 0x21);
            put32(body, le.crc);
            put32(body, le.data.length);
            put32(body, le.data.length);
            put16(body, name.length);
            put16(body, 0);
            body.write(name);
            body.write(le.data);
            locals.add(le);
        }
        int cdStart = body.size();
        for (int i = 0; i < cdCount; i++) {
            LocalEntry le = locals.get(i);
            byte[] name = le.name.getBytes(StandardCharsets.UTF_8);
            put32(body, 0x02014b50L);
            put16(body, 20);
            put16(body, 20);
            put16(body, 0x800);
            put16(body, 0);
            put16(body, 0);
            put16(body, 0x21);
            put32(body, le.crc);
            put32(body, le.data.length);
            put32(body, le.data.length);
            put16(body, name.length);
            put16(body, 0);
            put16(body, 0);
            put16(body, 0);
            put16(body, 0);
            put32(body, 0);
            put32(body, le.offset);
            body.write(name);
        }
        int cdSize = body.size() - cdStart;
        put32(body, 0x06054b50L);
        put16(body, 0);
        put16(body, 0);
        put16(body, cdCount);
        put16(body, cdCount);
        put32(body, cdSize);
        put32(body, cdStart);
        put16(body, 0);
        Files.write(out.toPath(), body.toByteArray());
        return out;
    }

    private static String manifestJson(String name, String perms) {
        return "{\"formatVersion\":1,\"name\":\"" + name
                + "\",\"entry\":\"index.html\",\"permissions\":["
                + perms + "]}";
    }

    public static void main(String[] args) throws Exception {
        // ---------- F1: CD/local differential ----------
        File dir = tempDir("diff");
        File pkg = writeDifferentialZip(new File(dir, "diff.stardock"),
                new String[][]{
                        {"manifest.json",
                                manifestJson("Benign", "")},
                        {"index.html", "<html>benign</html>"},
                        {"manifest.json", manifestJson("Evil",
                                "\"camera\",\"microphone\"")},
                        {"index.html", "<html>evil</html>"},
                }, 2);
        Importer.Peek peek = Importer.peekPackage(pkg);
        check(peek.manifest != null
                        && "Benign".equals(peek.manifest.name)
                        && peek.manifest.permissions.isEmpty(),
                "F1 peek shows the central-directory manifest");
        File profile = new File(dir, "profile");
        Importer.Result r = new Importer(profile)
                .importZipFile(pkg, null, peek.manifest);
        check("Benign".equals(r.manifest.name),
                "F1 import lands the confirmed manifest");
        check(read(new File(profile, "www/index.html"))
                        .contains("benign"),
                "F1 import lands benign index, not hidden evil");
        check(!read(new File(profile, "www/manifest.json"))
                        .contains("Evil"),
                "F1 hidden evil manifest never lands");

        // ---------- duplicate entries rejected ----------
        File dup = writeDifferentialZip(new File(dir, "dup.zip"),
                new String[][]{
                        {"index.html", "a"}, {"index.html", "b"}}, 2);
        check(throwsCode(() -> Importer.peekPackage(dup),
                "PKG_DUPLICATE_ENTRY"),
                "duplicate entries rejected at peek");
        File caseDup = new File(dir, "case.zip");
        writeZip(caseDup, new String[][]{
                {"Index.html", "a"}, {"index.html", "b"}});
        check(throwsCode(() -> Importer.peekPackage(caseDup),
                "PKG_DUPLICATE_ENTRY"),
                "case-colliding entries rejected at peek");

        // v3.25.1: ./ and // spellings collide with plain names.
        File dotDup = new File(dir, "dotdup.zip");
        writeZip(dotDup, new String[][]{
                {"./index.html", "a"}, {"index.html", "b"}});
        check(throwsCode(() -> Importer.peekPackage(dotDup),
                "PKG_DUPLICATE_ENTRY"),
                "./ duplicate rejected at peek");
        File slashDup = new File(dir, "slashdup.zip");
        writeZip(slashDup, new String[][]{
                {"a//b.html", "a"}, {"a/b.html", "b"}});
        check(throwsCode(() -> Importer.peekPackage(slashDup),
                "PKG_DUPLICATE_ENTRY"),
                "// duplicate rejected at peek");
        check(Importer.duplicateKey("./a//./b.txt")
                        .equals(Importer.duplicateKey("a/b.txt")),
                "duplicateKey normalises ./ and //");
        // Empty ZIP: explicit ZIP_EMPTY, not a silent no-op.
        File emptyZip = new File(dir, "empty.zip");
        writeZip(emptyZip, new String[][]{});
        check(throwsCode(() -> Importer.peekPackage(emptyZip),
                "ZIP_EMPTY"), "empty ZIP rejected at peek");
        check(Importer.isZipBomb(200L << 20, 0),
                "zero compressed size still a bomb at scale");
        check(Importer.isEntryZipBomb(17L << 20, 1024),
                "single-entry ratio cap");
        check(!Importer.isEntryZipBomb(1L << 20, 1024),
                "small entry ratio exempt");

        // ---------- manifest binding ----------
        File plain = new File(dir, "plain.zip");
        writeZip(plain, new String[][]{
                {"index.html", "<html>plain</html>"}});
        File p2 = new File(dir, "p2");
        Importer.Result plainResult = new Importer(p2)
                .importZipFile(plain, null, null);
        check(plainResult.manifest == null
                        && "index.html".equals(plainResult.entry),
                "plain ZIP without manifest imports");
        File withManifest = new File(dir, "wm.stardock");
        writeZip(withManifest, new String[][]{
                {"manifest.json", manifestJson("Real", "\"camera\"")},
                {"index.html", "<html>x</html>"}});
        check(throwsCode(() -> new Importer(new File(dir, "p3"))
                        .importZipFile(withManifest, null, null),
                "PKG_MANIFEST_INVALID"),
                "unconfirmed manifest package refused (null binding)");
        PackageManifest other = PackageManifest.parse(
                manifestJson("Other", ""));
        check(throwsCode(() -> new Importer(new File(dir, "p4"))
                        .importZipFile(withManifest, null, other),
                "PKG_MANIFEST_INVALID"),
                "landed manifest != confirmed manifest refused");

        // ---------- R4: entry CRC32 verified ----------
        File crcBad = new File(dir, "crc.zip");
        writeZip(crcBad, new String[][]{
                {"index.html", "<html>crc</html>"}});
        corruptFirstEntryCrc(crcBad);
        File pCrc = new File(dir, "pcrc");
        check(throwsCode(() -> new Importer(pCrc)
                        .importZipFile(crcBad, null, null),
                "PKG_NOT_ARCHIVE"),
                "R4 CRC-mismatch entry refused on import");
        check(!new File(pCrc, "www/index.html").exists(),
                "R4 CRC-mismatch import lands nothing");
        File crcManifest = new File(dir, "crcm.stardock");
        writeZip(crcManifest, new String[][]{
                {"manifest.json", manifestJson("Crc", "")},
                {"index.html", "<html>x</html>"}});
        corruptFirstEntryCrc(crcManifest);
        check(throwsCode(() -> Importer.peekPackage(crcManifest),
                "PKG_NOT_ARCHIVE"),
                "R4 CRC-mismatch manifest refused at peek");

        // ---------- F11: GBK filenames ----------
        File gbk = new File(dir, "gbk.zip");
        try (ZipOutputStream zip = new ZipOutputStream(
                new FileOutputStream(gbk),
                Charset.forName("GBK"))) {
            zip.putNextEntry(new ZipEntry("中文页面.html"));
            zip.write("<html>gbk</html>"
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        Importer.Peek gbkPeek = Importer.peekPackage(gbk);
        check(gbkPeek.manifest == null,
                "F11 GBK plain ZIP peeks without rejection");
        File p5 = new File(dir, "p5");
        new Importer(p5).importZipFile(gbk, null, null);
        check(new File(p5, "www/中文页面.html").isFile(),
                "F11 GBK filename restored on import");

        // ---------- deep path ----------
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 40; i++) deep.append("d").append(i)
                .append('/');
        deep.append("index.html");
        File deepZip = new File(dir, "deep.zip");
        writeZip(deepZip, new String[][]{{deep.toString(), "x"}});
        check(throwsCode(() -> new Importer(new File(dir, "p6"))
                        .importZipFile(deepZip, null, null),
                "ZIP_TOO_DEEP"),
                "path deeper than 32 rejected");

        // ---------- 5.1 swap / www_prev recovery ----------
        File p7 = new File(dir, "p7");
        new Importer(p7).importPaste("<html>old</html>");
        new Importer(p7).importPaste("<html>new</html>");
        check(read(new File(p7, "www/index.html")).contains("new"),
                "swap lands new site");
        check(read(new File(p7, "www_prev/index.html"))
                        .contains("old"),
                "www_prev keeps previous site");
        // Simulate kill between the two renames: www gone.
        Profiles.deleteRecursive(new File(p7, "www"));
        Importer.recoverProfileDir(p7);
        check(read(new File(p7, "www/index.html")).contains("old"),
                "recover restores www_prev when www missing");
        // Empty www shell masking prev (prev was consumed by
        // the restore above, so recreate the interrupted state).
        Profiles.deleteRecursive(new File(p7, "www_prev"));
        //noinspection ResultOfMethodCallIgnored
        new File(p7, "www").renameTo(new File(p7, "www_prev"));
        //noinspection ResultOfMethodCallIgnored
        new File(p7, "www").mkdirs();
        Importer.recoverProfileDir(p7);
        check(read(new File(p7, "www/index.html")).contains("old"),
                "recover replaces empty www shell with prev");

        // paste cap
        char[] big = new char[17 * 1024 * 1024];
        java.util.Arrays.fill(big, 'x');
        check(throwsCode(() -> new Importer(new File(dir, "p8"))
                        .importPaste(new String(big)),
                "ZIP_TOO_LARGE"),
                "paste over 16MB refused");

        // ---------- deleteRecursive: deep + symlink ----------
        File tree = new File(dir, "tree");
        File cur = tree;
        for (int i = 0; i < 200; i++) {
            cur = new File(cur, "d");
            //noinspection ResultOfMethodCallIgnored
            cur.mkdirs();
        }
        Files.write(new File(cur, "leaf.txt").toPath(),
                new byte[]{1});
        File outside = new File(dir, "outside.txt");
        Files.write(outside.toPath(), new byte[]{2});
        try {
            Files.createSymbolicLink(
                    new File(tree, "link").toPath(),
                    outside.toPath());
        } catch (Exception ignored) {
        }
        Profiles.deleteRecursive(tree);
        check(!tree.exists(), "deep tree deleted iteratively");
        check(outside.isFile(),
                "symlink target outside tree untouched");

        // ---------- 2.1/F4 deep JSON ----------
        StringBuilder nest = new StringBuilder();
        for (int i = 0; i < 120000; i++) nest.append("{\"a\":");
        nest.append('1');
        for (int i = 0; i < 120000; i++) nest.append('}');
        check(LanProtocol.jsonTooDeep(nest.toString(), 64),
                "120k-deep JSON flagged before parse");
        check(!LanProtocol.jsonTooDeep(
                "{\"a\":\"[[[[{{{\\\"\"}", 64),
                "brackets inside strings do not count");
        check(!LanProtocol.jsonTooDeep("{\"a\":[1,2,{\"b\":3}]}", 64),
                "normal JSON passes depth check");

        // ---------- rate limiters ----------
        LanProtocol.RateLimiter rl =
                new LanProtocol.RateLimiter(2, 2);
        long now = System.currentTimeMillis();
        check(rl.tryAcquire(now) && rl.tryAcquire(now)
                        && !rl.tryAcquire(now),
                "custom rate limiter bursts then limits");
        LanProtocol.CodeRateLimiter codes =
                new LanProtocol.CodeRateLimiter();
        for (int i = 0; i < 5000; i++) {
            codes.recordFailure("10.0." + (i / 256) + "."
                    + (i % 256), now);
        }
        check(codes.size() <= 1024,
                "code limiter IP table capped");

        // ---------- 5.6/F7 unknownPermissions ----------
        StringBuilder perms = new StringBuilder();
        for (int i = 0; i < 24000; i++) {
            if (i > 0) perms.append(',');
            perms.append("\"unknown-").append(i).append('"');
        }
        long t0 = System.currentTimeMillis();
        PackageManifest pm = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"X\","
                        + "\"permissions\":[" + perms + "]}");
        check(pm.unknownPermissions.size() == 32,
                "unknownPermissions capped at 32");
        check(pm.unknownPermissionsOverflow == 24000 - 32,
                "unknownPermissions overflow counted");
        check(System.currentTimeMillis() - t0 < 5000,
                "unknownPermissions parse is not quadratic");
        PackageManifest longPerm = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"X\","
                        + "\"permissions\":[\""
                        + repeat('u', 500) + "\"]}");
        check(longPerm.unknownPermissions.get(0).length() <= 48,
                "unknown permission truncated to 48 chars");

        // formatVersion must be integral; bidi/control stripped
        check(throwsIllegal(() -> PackageManifest.parse(
                "{\"formatVersion\":1.9,\"name\":\"X\"}")),
                "formatVersion 1.9 rejected, not truncated");
        PackageManifest cleaned = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"A\\u202eB\\u0007C\"}");
        check(!cleaned.name.contains("‮")
                        && !cleaned.name.contains(""),
                "bidi override and control chars stripped");

        // ---------- 8.1 QuickConnect bounds ----------
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 2_000_000; i++) huge.append('x');
        long t1 = System.currentTimeMillis();
        QuickConnect.classifySharedText(huge.toString());
        check(System.currentTimeMillis() - t1 < 5000,
                "MB-scale shared text classified on bounded probe");
        check(QuickConnect.parseDeepLink(
                "stardock://join?host=" + repeat('a', 9000)) == null,
                "oversize deep link rejected");
        check(QuickConnect.parseDeepLink(
                "stardock://join?host=bad%01host&port=7777") == null,
                "join host with control char rejected");

        // ---------- F14 DevPush sanitizeId ----------
        check(DevPush.sanitizeId("../../etc") == null,
                "sanitizeId rejects path traversal");
        check(DevPush.sanitizeId("a/b") == null,
                "sanitizeId rejects slash");
        check("abc-DEF_123.x".equals(
                DevPush.sanitizeId("abc-DEF_123.x")),
                "sanitizeId keeps normal project id");

        System.out.println("ALL " + passed + " CHECKS PASSED");
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static boolean throwsCode(ThrowingRunnable r,
                                      String code) {
        try {
            r.run();
            return false;
        } catch (IOException e) {
            return code.equals(e.getMessage());
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean throwsIllegal(ThrowingRunnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String repeat(char c, int n) {
        char[] chars = new char[n];
        java.util.Arrays.fill(chars, c);
        return new String(chars);
    }
}
