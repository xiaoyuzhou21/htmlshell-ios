/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Desktop-JVM tests for 1.8.2 encrypted official packages:
 * manifest encryption block, licence-key material parsing
 * (.key file / key code), streaming AES-256-GCM decrypt, and the
 * Importer end-to-end (peek / verify / import / wrong key /
 * plain package untouched). Android Keystore wrapping (KeyVault)
 * is device-only and covered by the TESTING.md checklist.
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/PackageCrypto.java \
 *        app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *        app/src/main/java/com/mystar/htmlshell/UpdateCheck.java \
 *        app/src/main/java/com/mystar/htmlshell/Importer.java \
 *        app/src/main/java/com/mystar/htmlshell/Profiles.java \
 *        app/src/main/java/com/mystar/htmlshell/DevPush.java \
 *        app/src/main/java/com/mystar/htmlshell/LanProtocol.java \
 *        app/src/main/java/com/mystar/htmlshell/CrashLog.java \
 *        tests/PackageCryptoTest.java
 *      java -cp /tmp/t:<android.jar> \
 *        com.mystar.htmlshell.PackageCryptoTest
 */
public class PackageCryptoTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static byte[] key(int seed) {
        byte[] k = new byte[32];
        for (int i = 0; i < k.length; i++) k[i] = (byte) (seed + i);
        return k;
    }

    private static String manifestJson(boolean encrypted) {
        return "{\"formatVersion\":1,\"name\":\"官方精选\","
                + "\"version\":\"2.0\",\"author\":\"stardock\","
                + "\"entry\":\"index.html\",\"icon\":\"icon.png\","
                + "\"permissions\":[\"storage\"]"
                + (encrypted
                        ? ",\"encryption\":{\"algorithm\":"
                                + "\"AES-256-GCM\",\"version\":1,"
                                + "\"keyId\":\"official-2026-001\"}"
                        : "")
                + "}";
    }

    private static byte[] encrypt(byte[] plain, byte[] key,
                                  String aad) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PackageCrypto.encryptStream(
                new ByteArrayInputStream(plain), out, key, aad,
                new byte[12]);
        return out.toByteArray();
    }

    private static File writeZip(File file, String[] names,
                                 byte[][] bodies) throws Exception {
        try (ZipOutputStream zip = new ZipOutputStream(
                new FileOutputStream(file))) {
            for (int i = 0; i < names.length; i++) {
                zip.putNextEntry(new ZipEntry(names[i]));
                zip.write(bodies[i]);
                zip.closeEntry();
            }
        }
        return file;
    }

    public static void main(String[] args) throws Exception {
        byte[] key = key(7);

        // ---- manifest encryption block ----
        PackageManifest enc = PackageManifest.parse(
                manifestJson(true));
        check(enc.isEncrypted(), "encryption block parsed");
        check("official-2026-001".equals(enc.encKeyId),
                "keyId parsed");
        PackageManifest plain = PackageManifest.parse(
                manifestJson(false));
        check(!plain.isEncrypted(), "plain package not encrypted");
        PackageManifest round = PackageManifest.parse(enc.toJson());
        check(round.isEncrypted()
                && "official-2026-001".equals(round.encKeyId),
                "encryption round-trips toJson");
        check(enc.toJson().indexOf("official-2026-001") >= 0
                && !enc.toJson().contains(
                        Base64.getEncoder().encodeToString(key)),
                "toJson never carries key material");
        String[] bad = {
            // wrong algorithm / version: unsupported, never guessed
            "{\"formatVersion\":1,\"name\":\"X\",\"encryption\":"
                    + "{\"algorithm\":\"AES-128-GCM\",\"version\":1}}",
            "{\"formatVersion\":1,\"name\":\"X\",\"encryption\":"
                    + "{\"algorithm\":\"AES-256-GCM\",\"version\":2}}",
            "{\"formatVersion\":1,\"name\":\"X\",\"encryption\":"
                    + "{\"version\":1}}",
        };
        for (String json : bad) {
            String err = null;
            try {
                PackageManifest.parse(json);
            } catch (IllegalArgumentException e) {
                err = e.getMessage();
            }
            check(PackageCrypto.ERR_ENC_UNSUPPORTED.equals(err),
                    "unsupported encryption refused");
        }
        String err = null;
        try {
            PackageManifest.parse("{\"formatVersion\":1,"
                    + "\"name\":\"X\",\"encryption\":true}");
        } catch (IllegalArgumentException e) {
            err = e.getMessage();
        }
        check(PackageCrypto.ERR_ENC_INVALID.equals(err),
                "non-object encryption invalid");

        // ---- key material parsing (.key / code) ----
        String b64 = Base64.getEncoder().encodeToString(key);
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                b64, null, enc)), "base64 code");
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(key), null, enc)),
                "base64url code");
        StringBuilder hex = new StringBuilder();
        for (byte b : key) hex.append(String.format("%02x", b));
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                hex.toString(), null, enc)), "hex code");
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                null, key.clone(), enc)), "raw 32-byte .key file");
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                null, ("{\"licenseKey\":\"" + b64 + "\"}")
                        .getBytes(StandardCharsets.UTF_8), enc)),
                "JSON .key file");
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                null, (b64 + "\n").getBytes(
                        StandardCharsets.UTF_8), enc)),
                "text .key file with newline");
        check(PackageCrypto.resolveKey("short", null, enc) == null,
                "short code refused");
        check(PackageCrypto.resolveKey("", null, enc) == null,
                "empty code refused");
        check(PackageCrypto.resolveKey(null,
                new byte[PackageCrypto.MAX_KEY_FILE_BYTES + 1],
                enc) == null, "oversized .key refused");
        // Human code fallback is deterministic (SHA-256).
        byte[] human1 = PackageCrypto.resolveKey(
                "official-code-2026", null, enc);
        byte[] human2 = PackageCrypto.resolveKey(
                "official-code-2026", null, enc);
        check(human1 != null && human1.length == 32
                && Arrays.equals(human1, human2),
                "human code derives deterministically");
        check("keyid:official-2026-001".equals(
                PackageCrypto.storageId(enc)), "storage id by keyId");
        check(PackageCrypto.storageId(plain).startsWith("pkg:"),
                "storage id fallback by identity");

        // PBKDF2-declared package: passphrase + salt.
        byte[] salt = new byte[16];
        Arrays.fill(salt, (byte) 3);
        PackageManifest kdf = PackageManifest.parse(
                "{\"formatVersion\":1,\"name\":\"K\","
                        + "\"encryption\":{\"algorithm\":"
                        + "\"AES-256-GCM\",\"version\":1,"
                        + "\"kdf\":\"PBKDF2-HMAC-SHA256\",\"salt\":\""
                        + Base64.getEncoder().encodeToString(salt)
                        + "\",\"iterations\":1000}}");
        byte[] derived1 = PackageCrypto.resolveKey(
                "correct horse", null, kdf);
        byte[] derived2 = PackageCrypto.resolveKey(
                "correct horse", null, kdf);
        byte[] derived3 = PackageCrypto.resolveKey(
                "wrong horse", null, kdf);
        check(derived1 != null && Arrays.equals(derived1, derived2)
                && !Arrays.equals(derived1, derived3),
                "PBKDF2 passphrase derivation");

        // ---- streaming crypto ----
        byte[] big = new byte[3 * 1024 * 1024 + 123];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 31);
        }
        byte[] sealed = encrypt(big, key, null);
        check(sealed.length == big.length
                + PackageCrypto.OVERHEAD_BYTES,
                "nonce+tag overhead exact");
        ByteArrayOutputStream opened = new ByteArrayOutputStream();
        long[] chunks = {0};
        long plainLen = PackageCrypto.decryptStream(
                new ByteArrayInputStream(sealed), opened, key, null,
                chunk -> chunks[0]++);
        check(plainLen == big.length
                && Arrays.equals(big, opened.toByteArray()),
                "3MB stream round-trip");
        check(chunks[0] > 4, "decrypt is chunked, not whole-file");
        // Empty plaintext.
        byte[] sealedEmpty = encrypt(new byte[0], key, null);
        check(sealedEmpty.length == PackageCrypto.OVERHEAD_BYTES,
                "empty file seals to nonce+tag");
        // Wrong key / tamper / truncation all fail as KEY_INVALID.
        check(decryptFails(sealed, key(99), null), "wrong key fails");
        byte[] tampered = sealed.clone();
        tampered[20] ^= 1;
        check(decryptFails(tampered, key, null), "tamper fails");
        check(decryptFails(
                Arrays.copyOf(sealed, sealed.length - 5),
                key, null), "truncation fails");
        check(decryptFails(new byte[10], key, null),
                "short entry fails");
        // AAD binding when declared.
        byte[] sealedAad = encrypt(big, key, "official-2026-001");
        check(!decryptFails(sealedAad, key, "official-2026-001"),
                "AAD match opens");
        check(decryptFails(sealedAad, key, "other"),
                "AAD mismatch fails");
        check(decryptFails(sealedAad, key, null),
                "missing AAD fails");

        // Byte-identical to the platform Cipher (packagers on
        // other platforms use their native AES-GCM): manual
        // encrypt == Cipher encrypt, Cipher sealed opens manually.
        for (int size : new int[]{0, 1, 15, 16, 17, 1000, 65537}) {
            byte[] plainBytes = new byte[size];
            for (int i = 0; i < size; i++) plainBytes[i] = (byte) (i * 7);
            for (String aad : new String[]{null, "official-1"}) {
                javax.crypto.Cipher cipher = javax.crypto.Cipher
                        .getInstance("AES/GCM/NoPadding");
                cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                        new javax.crypto.spec.SecretKeySpec(
                                key, "AES"),
                        new javax.crypto.spec.GCMParameterSpec(
                                128, new byte[12]));
                if (aad != null) {
                    cipher.updateAAD(aad.getBytes(
                            StandardCharsets.UTF_8));
                }
                byte[] cipherSealed = cipher.doFinal(plainBytes);
                byte[] manual = encrypt(plainBytes, key, aad);
                check(Arrays.equals(
                        Arrays.copyOfRange(manual, 12,
                                manual.length),
                        cipherSealed),
                        "manual GCM == Cipher GCM size=" + size
                                + " aad=" + aad);
                ByteArrayOutputStream opened2 =
                        new ByteArrayOutputStream();
                byte[] withNonce = new byte[12
                        + cipherSealed.length];
                System.arraycopy(cipherSealed, 0, withNonce, 12,
                        cipherSealed.length);
                PackageCrypto.decryptStream(
                        new ByteArrayInputStream(withNonce),
                        opened2, key, aad, null);
                check(Arrays.equals(plainBytes, opened2.toByteArray()),
                        "Cipher sealed opens manually size=" + size);
            }
        }

        // ---- importer end-to-end ----
        File dir = Files.createTempDirectory("sd-enc-test")
                .toFile();
        byte[] indexHtml = "<html>official</html>"
                .getBytes(StandardCharsets.UTF_8);
        byte[] appJs = "console.log(1)".getBytes(
                StandardCharsets.UTF_8);
        byte[] icon = {1, 2, 3, 4};
        File pkg = writeZip(new File(dir, "official.stardock"),
                new String[]{"manifest.json", "index.html.enc",
                        "assets/app.js.enc", "icon.png"},
                new byte[][]{
                        manifestJson(true).getBytes(
                                StandardCharsets.UTF_8),
                        encrypt(indexHtml, key, null),
                        encrypt(appJs, key, null),
                        icon});
        Importer.Peek peek = Importer.peekPackage(pkg);
        check(peek.manifest != null && peek.manifest.isEncrypted(),
                "peek sees encrypted package");
        check(peek.iconBytes != null
                && Arrays.equals(icon, peek.iconBytes),
                "plain preview icon still shown");
        check(Importer.verifyPackageKey(pkg, peek.manifest, key),
                "verify correct key");
        check(!Importer.verifyPackageKey(pkg, peek.manifest,
                key(99)), "verify wrong key rejected");

        File profile = new File(dir, "profile");
        Importer importer = new Importer(profile);
        String importErr = null;
        try {
            importer.importZipFile(pkg, null, peek.manifest);
        } catch (Exception e) {
            importErr = e.getMessage();
        }
        check(PackageCrypto.ERR_KEY_REQUIRED.equals(importErr),
                "encrypted import without key refused");
        importErr = null;
        try {
            new Importer(profile).importZipFile(pkg, null,
                    peek.manifest, key(99));
        } catch (Exception e) {
            importErr = e.getMessage();
        }
        check(PackageCrypto.ERR_KEY_INVALID.equals(importErr),
                "encrypted import with wrong key refused: " + importErr);
        check(!new File(profile, "www/index.html").exists(),
                "failed decrypt installs nothing");

        Importer.Result result = new Importer(profile)
                .importZipFile(pkg, null, peek.manifest, key);
        check("index.html".equals(result.entry),
                "decrypted entry is logical name");
        check(Arrays.equals(indexHtml, Files.readAllBytes(
                new File(profile, "www/index.html").toPath())),
                "index.html decrypted to profile dir");
        check(Arrays.equals(appJs, Files.readAllBytes(
                new File(profile, "www/assets/app.js").toPath())),
                "nested asset decrypted");
        check(!new File(profile, "www/index.html.enc").exists(),
                "no ciphertext left in profile dir");
        check(result.manifest != null
                && result.manifest.isEncrypted(),
                "result manifest records encryption");

        // Logical collision refused at peek.
        File collide = writeZip(new File(dir, "collide.stardock"),
                new String[]{"manifest.json", "index.html",
                        "index.html.enc"},
                new byte[][]{
                        manifestJson(true).getBytes(
                                StandardCharsets.UTF_8),
                        indexHtml, encrypt(indexHtml, key, null)});
        String peekErr = null;
        try {
            Importer.peekPackage(collide);
        } catch (Exception e) {
            peekErr = e.getMessage();
        }
        check("PKG_DUPLICATE_ENTRY".equals(peekErr),
                "logical name collision refused");

        // Encrypted declared but nothing encrypted: invalid.
        File fake = writeZip(new File(dir, "fake.stardock"),
                new String[]{"manifest.json", "index.html"},
                new byte[][]{
                        manifestJson(true).getBytes(
                                StandardCharsets.UTF_8),
                        indexHtml});
        peekErr = null;
        try {
            Importer.peekPackage(fake);
        } catch (Exception e) {
            peekErr = e.getMessage();
        }
        check(PackageCrypto.ERR_ENC_INVALID.equals(peekErr),
                "encryption declared but no .enc refused");

        // Plain package / plain ZIP: completely unaffected.
        File plainPkg = writeZip(new File(dir, "plain.stardock"),
                new String[]{"manifest.json", "index.html",
                        "notes.enc"},
                new byte[][]{
                        manifestJson(false).getBytes(
                                StandardCharsets.UTF_8),
                        indexHtml, appJs});
        Importer.Peek plainPeek = Importer.peekPackage(plainPkg);
        File profile2 = new File(dir, "profile2");
        Importer.Result plainResult = new Importer(profile2)
                .importZipFile(plainPkg, null, plainPeek.manifest);
        check("index.html".equals(plainResult.entry)
                && new File(profile2, "www/notes.enc").isFile(),
                "plain package imports as before (.enc is a file)");
        File plainZip = writeZip(new File(dir, "site.zip"),
                new String[]{"index.html"},
                new byte[][]{indexHtml});
        File profile3 = new File(dir, "profile3");
        check("index.html".equals(new Importer(profile3)
                .importZipFile(plainZip, null, null).entry),
                "plain ZIP imports as before");

        // ---- SDKEY1 key code (Crockford base32) ----
        String code = PackageCrypto.formatKeyCode(key);
        check(code.startsWith("SDKEY1-"), "key code prefix");
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                code, null, enc)), "SDKEY1 code parses");
        check(Arrays.equals(key, PackageCrypto.resolveKey(
                code.toLowerCase(java.util.Locale.ROOT), null, enc)),
                "SDKEY1 lowercase parses");
        check(PackageCrypto.resolveKey("SDKEY1-XXXX", null, enc)
                == null, "short SDKEY1 refused");

        // ---- chunked tools format end-to-end ----
        byte[] secret = key(41);
        byte[] cek = key(97);
        byte[] salt16 = new byte[16];
        Arrays.fill(salt16, (byte) 5);
        byte[] baseNonce = new byte[12];
        Arrays.fill(baseNonce, (byte) 9);
        String distId = "0123456789abcdef0123456789abcdef";
        // Build manifest via parse of a template, then fill the
        // wrapped key using the packager-parity helpers.
        String chunkedTemplate = "{\"formatVersion\":2,"
                + "\"id\":\"com.example.official\","
                + "\"name\":\"官方精选\",\"entry\":\"index.html\","
                + "\"icon\":\"icon.png\","
                + "\"permissions\":[\"storage\"],"
                + "\"provenance\":{\"distributionId\":\""
                + distId + "\"},"
                + "\"encryption\":{\"algorithm\":\"AES-256-GCM\","
                + "\"version\":1,"
                + "\"kdf\":{\"name\":\"HKDF-SHA256\",\"salt\":\""
                + Base64.getEncoder().encodeToString(salt16)
                + "\"},\"wrappedKey\":\""
                + Base64.getEncoder().encodeToString(new byte[60])
                + "\",\"baseNonce\":\""
                + Base64.getEncoder().encodeToString(baseNonce)
                + "\",\"chunkSize\":16384,"
                + "\"binding\":{\"type\":\"key-file\"},"
                + "\"watermark\":{\"distributionId\":\""
                + distId + "\"},"
                + "\"encryptedFiles\":[\"assets/app.js\","
                + "\"index.html\"],"
                + "\"plainFiles\":[\"icon.png\"]}}";
        PackageManifest chunked = PackageManifest.parse(
                chunkedTemplate);
        check(chunked.isChunkedEncrypted(), "chunked parsed");
        check(chunked.formatVersion == 2, "formatVersion 2 accepted");
        byte[] wrapped = PackageCrypto.wrapContentKey(secret, cek,
                chunked, null, new byte[12]);
        chunked.encWrappedKey = Base64.getEncoder()
                .encodeToString(wrapped);
        String chunkedJson = chunked.toJson();
        PackageManifest chunkedRound = PackageManifest.parse(
                chunkedJson);
        check(chunkedRound.isChunkedEncrypted()
                && distId.equals(chunkedRound.encDistributionId)
                && chunkedRound.encEncryptedFiles.size() == 2,
                "chunked round-trips toJson");
        byte[] unwrapped = PackageCrypto.unwrapContentKey(secret,
                chunkedRound, null);
        check(Arrays.equals(cek, unwrapped), "CEK unwraps");
        check(PackageCrypto.unwrapContentKey(key(3), chunkedRound,
                null) == null, "wrong secret cannot unwrap");
        check(("dist:" + distId).equals(
                PackageCrypto.storageId(chunkedRound)),
                "storage id by distributionId");

        // Big compressible index (multi-chunk, zlib) + small js.
        byte[] bigHtml = new byte[40000];
        Arrays.fill(bigHtml, (byte) 'a');
        System.arraycopy("<html>official</html>".getBytes(
                StandardCharsets.UTF_8), 0, bigHtml, 0, 21);
        ByteArrayOutputStream encIndex = new ByteArrayOutputStream();
        PackageCrypto.encryptChunkedStream(
                new ByteArrayInputStream(bigHtml), encIndex, cek,
                chunkedRound, "index.html", 1);
        ByteArrayOutputStream encJs = new ByteArrayOutputStream();
        PackageCrypto.encryptChunkedStream(
                new ByteArrayInputStream(appJs), encJs, cek,
                chunkedRound, "assets/app.js", 0);
        check(encIndex.size() < bigHtml.length,
                "chunked zlib shrinks compressible content");
        File chunkedPkg = writeZip(
                new File(dir, "chunked.stardock"),
                new String[]{"manifest.json", "index.html",
                        "assets/app.js", "icon.png"},
                new byte[][]{
                        chunkedJson.getBytes(
                                StandardCharsets.UTF_8),
                        encIndex.toByteArray(),
                        encJs.toByteArray(), icon});
        Importer.Peek chunkedPeek = Importer.peekPackage(chunkedPkg);
        check(chunkedPeek.manifest.isChunkedEncrypted(),
                "peek chunked package");
        check(Importer.verifyPackageKey(chunkedPkg,
                chunkedPeek.manifest, cek), "verify chunked CEK");
        check(!Importer.verifyPackageKey(chunkedPkg,
                chunkedPeek.manifest, secret),
                "licence secret alone is not the CEK");
        File profile4 = new File(dir, "profile4");
        Importer.Result chunkedResult = new Importer(profile4)
                .importZipFile(chunkedPkg, null,
                        chunkedPeek.manifest, cek);
        check("index.html".equals(chunkedResult.entry)
                && Arrays.equals(bigHtml, Files.readAllBytes(
                        new File(profile4, "www/index.html")
                                .toPath())),
                "chunked index decrypted multi-chunk");
        check(Arrays.equals(appJs, Files.readAllBytes(
                new File(profile4, "www/assets/app.js").toPath())),
                "chunked asset decrypted");

        // Device-bound chunked: mismatch is its own error.
        PackageManifest deviceBound = PackageManifest.parse(
                chunkedJson);
        deviceBound.encBindingType = "device";
        deviceBound.encFingerprintHash =
                PackageCrypto.deviceFingerprintHash(
                        "android:other-device");
        String mismatchErr = null;
        try {
            PackageCrypto.unwrapContentKey(secret, deviceBound,
                    "android:this-device");
        } catch (Exception e) {
            mismatchErr = e.getMessage();
        }
        check(PackageCrypto.ERR_DEVICE_MISMATCH.equals(mismatchErr),
                "device mismatch distinguished");

        System.out.println("PackageCryptoTest: " + passed
                + " checks passed");
    }

    private static boolean decryptFails(byte[] sealed, byte[] key,
                                        String aad) {
        try {
            PackageCrypto.decryptStream(
                    new ByteArrayInputStream(sealed),
                    new ByteArrayOutputStream(), key, aad, null);
            return false;
        } catch (Exception e) {
            return PackageCrypto.ERR_KEY_INVALID.equals(
                    e.getMessage());
        }
    }
}
