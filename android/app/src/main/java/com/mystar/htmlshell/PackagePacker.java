/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * In-app share packaging: pack a profile's www/ tree into a
 * .stardock package. Plain by default — encryption is opt-in
 * content protection the creator switches on explicitly
 * (docs/package-encryption.md, chunked formatVersion=2, key-file
 * binding). When encrypted, a separate .key file is written next
 * to the package; the two must be delivered through different
 * channels (the UI says so; this class never bundles them).
 *
 * The manifest is rebuilt from the profile's declared package
 * metadata (name/version/author/permissions/lan/allowlist) —
 * user state (granted/tiers/access log) is never packed. A root
 * manifest.json in www/ is replaced by the rebuilt one.
 *
 * Pure Java (no Android types) so desktop-JVM tests pin the
 * round-trip against PackageCrypto/Importer.
 */
final class PackagePacker {

    private PackagePacker() {
    }

    static final int CHUNK_SIZE = 256 * 1024;
    /** encryptedFiles cap in the manifest parser. */
    static final int MAX_FILES = 10000;
    /** HTML watermarking reads the file whole; bigger HTML gets
     *  the watermark appended at the end instead (spec allows
     *  file-tail placement when no </body> is used). */
    static final long MAX_WATERMARK_BYTES = 64L * 1024 * 1024;

    static final class Result {
        /** Null for a plain package. */
        final String distributionId;
        final int fileCount;

        Result(String distributionId, int fileCount) {
            this.distributionId = distributionId;
            this.fileCount = fileCount;
        }
    }

    /**
     * Pack wwwDir into outPackage. When encrypt is true, also
     * write the licence file to outKey (required non-null then).
     * On failure both outputs are deleted — a half-written
     * package/key pair must never be shared.
     */
    static Result pack(File wwwDir, PackageManifest base,
                       String fallbackName, String entry,
                       boolean encrypt, File outPackage, File outKey)
            throws IOException {
        if (wwwDir == null || !wwwDir.isDirectory()) {
            throw new IOException("no site files to pack");
        }
        if (encrypt && outKey == null) {
            throw new IOException("encrypted pack needs a key file");
        }
        List<String> files = new ArrayList<>();
        collect(wwwDir, wwwDir, files);
        Collections.sort(files);
        files.remove(PackageManifest.MANIFEST_NAME);
        if (files.isEmpty()) {
            throw new IOException("no site files to pack");
        }
        if (files.size() > MAX_FILES) {
            throw new IOException("too many files to pack");
        }
        String safeEntry = entry != null && files.contains(entry)
                ? entry : (files.contains("index.html")
                        ? "index.html" : files.get(0));
        try {
            if (!encrypt) {
                String manifest = manifestJson(base, fallbackName,
                        safeEntry, null, null);
                // Self-validate: a package our own importer would
                // refuse must not leave the app.
                PackageManifest.parse(manifest);
                writePlainZip(wwwDir, files, manifest, outPackage);
                return new Result(null, files.size());
            }
            return packEncrypted(wwwDir, files, base, fallbackName,
                    safeEntry, outPackage, outKey);
        } catch (IOException | RuntimeException e) {
            deleteQuietly(outPackage);
            if (encrypt) deleteQuietly(outKey);
            throw e instanceof IOException ? (IOException) e
                    : new IOException(String.valueOf(e.getMessage()));
        }
    }

    private static Result packEncrypted(File wwwDir,
                                        List<String> files,
                                        PackageManifest base,
                                        String fallbackName,
                                        String entry,
                                        File outPackage, File outKey)
            throws IOException {
        SecureRandom random = new SecureRandom();
        byte[] cek = randomBytes(random, PackageCrypto.KEY_BYTES);
        byte[] secret = randomBytes(random, PackageCrypto.KEY_BYTES);
        byte[] salt = randomBytes(random, 16);
        byte[] baseNonce = randomBytes(random,
                PackageCrypto.NONCE_BYTES);
        byte[] wrapNonce = randomBytes(random,
                PackageCrypto.NONCE_BYTES);
        String distId = hex(randomBytes(random, 16));
        List<String> watermarked = new ArrayList<>();
        for (String rel : files) {
            if (isHtml(rel)) watermarked.add(rel);
        }
        try {
            // Placeholder wrappedKey (valid shape) lets the real
            // manifest parser build the object wrap/encrypt need;
            // the final JSON carries the real wrapped key and is
            // re-parsed as a self-check before anything is shared.
            String placeholder = Base64.getEncoder().encodeToString(
                    new byte[PackageCrypto.NONCE_BYTES
                            + PackageCrypto.KEY_BYTES
                            + PackageCrypto.TAG_BYTES]);
            EncryptionBlock block = new EncryptionBlock(distId,
                    Base64.getEncoder().encodeToString(salt),
                    placeholder,
                    Base64.getEncoder().encodeToString(baseNonce),
                    files, watermarked, 0, 0);
            PackageManifest manifest = PackageManifest.parse(
                    manifestJson(base, fallbackName, entry, block,
                            distId));
            byte[] wrapped = PackageCrypto.wrapContentKey(secret,
                    cek, manifest, null, wrapNonce);
            block.wrappedKey = Base64.getEncoder()
                    .encodeToString(wrapped);

            long plainBytes = 0;
            long cipherBytes = 0;
            File tmpDir = outPackage.getParentFile();
            try (ZipOutputStream zip = new ZipOutputStream(
                    new FileOutputStream(outPackage))) {
                for (int i = 0; i < files.size(); i++) {
                    String rel = files.get(i);
                    File src = new File(wwwDir, rel);
                    plainBytes += src.length();
                    File tmp = File.createTempFile("sdpack-", ".enc",
                            tmpDir);
                    try {
                        try (InputStream in = watermarkedInput(src,
                                rel, distId);
                             OutputStream out =
                                     new FileOutputStream(tmp)) {
                            cipherBytes += PackageCrypto
                                    .encryptChunkedStream(in, out,
                                            cek, manifest, rel, i);
                        }
                        // Ciphertext is incompressible: STORED
                        // (spec), which needs size+CRC up front.
                        ZipEntry zipEntry = new ZipEntry(rel);
                        zipEntry.setMethod(ZipEntry.STORED);
                        zipEntry.setSize(tmp.length());
                        zipEntry.setCrc(crc32(tmp));
                        zip.putNextEntry(zipEntry);
                        copy(tmp, zip);
                        zip.closeEntry();
                    } finally {
                        deleteQuietly(tmp);
                    }
                }
                block.plaintextBytes = plainBytes;
                block.ciphertextBytes = cipherBytes;
                String manifestJson = manifestJson(base,
                        fallbackName, entry, block, distId);
                PackageManifest.parse(manifestJson);
                zip.putNextEntry(new ZipEntry(
                        PackageManifest.MANIFEST_NAME));
                zip.write(manifestJson
                        .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            String pkgId = base != null && base.pkgId != null
                    ? base.pkgId : "";
            String keyJson = "{"
                    + "\"format\":\"stardock-key\",\"version\":1"
                    + ",\"packageId\":" + PackageManifest.quote(pkgId)
                    + ",\"distributionId\":"
                    + PackageManifest.quote(distId)
                    + ",\"licenseSecret\":" + PackageManifest.quote(
                            Base64.getEncoder()
                                    .encodeToString(secret))
                    + ",\"binding\":{\"type\":\"key-file\"}"
                    + ",\"createdAt\":" + PackageManifest.quote(
                            Instant.now().toString())
                    + "}\n";
            try (OutputStream out = new FileOutputStream(outKey)) {
                out.write(keyJson.getBytes(StandardCharsets.UTF_8));
            }
            return new Result(distId, files.size());
        } finally {
            PackageCrypto.wipe(cek);
            PackageCrypto.wipe(secret);
        }
    }

    private static void writePlainZip(File wwwDir,
                                      List<String> files,
                                      String manifest, File outPackage)
            throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(
                new FileOutputStream(outPackage))) {
            for (String rel : files) {
                zip.putNextEntry(new ZipEntry(rel));
                copy(new File(wwwDir, rel), zip);
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry(
                    PackageManifest.MANIFEST_NAME));
            zip.write(manifest.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    /** HTML gets the distribution watermark before </body>
     *  (tail when absent/oversize); other files stream as-is. */
    private static InputStream watermarkedInput(File src, String rel,
                                                String distId)
            throws IOException {
        if (!isHtml(rel)) return new FileInputStream(src);
        byte[] mark = ("<!--stardock-wm:" + distId + "-->")
                .getBytes(StandardCharsets.UTF_8);
        if (src.length() > MAX_WATERMARK_BYTES) {
            return new SequenceInputStream(new FileInputStream(src),
                    new ByteArrayInputStream(mark));
        }
        byte[] html = readAll(src);
        // ASCII case-insensitive search for the last </body>.
        String lower = new String(html, StandardCharsets.ISO_8859_1)
                .toLowerCase(Locale.ROOT);
        int at = lower.lastIndexOf("</body>");
        byte[] out = new byte[html.length + mark.length];
        if (at < 0) {
            System.arraycopy(html, 0, out, 0, html.length);
            System.arraycopy(mark, 0, out, html.length, mark.length);
        } else {
            System.arraycopy(html, 0, out, 0, at);
            System.arraycopy(mark, 0, out, at, mark.length);
            System.arraycopy(html, at, out, at + mark.length,
                    html.length - at);
        }
        return new ByteArrayInputStream(out);
    }

    private static boolean isHtml(String rel) {
        String lower = rel.toLowerCase(Locale.ROOT);
        return lower.endsWith(".html") || lower.endsWith(".htm");
    }

    private static final class EncryptionBlock {
        final String distId;
        final String salt;
        String wrappedKey;
        final String baseNonce;
        final List<String> files;
        final List<String> watermarked;
        long plaintextBytes;
        long ciphertextBytes;

        EncryptionBlock(String distId, String salt, String wrappedKey,
                        String baseNonce, List<String> files,
                        List<String> watermarked, long plain,
                        long cipher) {
            this.distId = distId;
            this.salt = salt;
            this.wrappedKey = wrappedKey;
            this.baseNonce = baseNonce;
            this.files = files;
            this.watermarked = watermarked;
            this.plaintextBytes = plain;
            this.ciphertextBytes = cipher;
        }
    }

    /** Manifest JSON from declared metadata only. block==null is
     *  a plain formatVersion=1 package; otherwise formatVersion=2
     *  with the encryption block + matching provenance id. */
    private static String manifestJson(PackageManifest base,
                                       String fallbackName,
                                       String entry,
                                       EncryptionBlock block,
                                       String distId) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"formatVersion\":").append(block == null ? 1 : 2);
        String name = base != null && base.name != null
                ? base.name : fallbackName;
        if (name == null || name.trim().isEmpty()) name = "StarDock";
        if (name.length() > 80) name = name.substring(0, 80);
        if (base != null) {
            appendField(sb, "id", base.pkgId);
        }
        appendField(sb, "name", name);
        if (base != null) {
            appendField(sb, "version", base.version);
            appendField(sb, "author", base.author);
            appendField(sb, "description", base.description);
            appendField(sb, "icon", base.icon);
        }
        appendField(sb, "entry", entry);
        sb.append(",\"permissions\":[");
        boolean first = true;
        if (base != null) {
            for (String perm : PackageManifest.ALL_PERMISSIONS) {
                if (!base.permissions.contains(perm)) continue;
                if (!first) sb.append(',');
                sb.append(PackageManifest.quote(perm));
                first = false;
            }
            for (String perm : base.unknownPermissions) {
                if (!first) sb.append(',');
                sb.append(PackageManifest.quote(perm));
                first = false;
            }
        }
        sb.append(']');
        if (base != null && (base.lanSupported || base.lanRequired)) {
            sb.append(",\"lan\":{\"supported\":")
                    .append(base.lanSupported)
                    .append(",\"required\":").append(base.lanRequired);
            if (base.lanProtocol != null) {
                sb.append(",\"protocol\":")
                        .append(PackageManifest.quote(base.lanProtocol));
            }
            sb.append('}');
        }
        if (base != null) {
            appendField(sb, "themeColor", base.themeColor);
            if (base.networkAllowlist != null) {
                appendList(sb, "networkAllowlist",
                        base.networkAllowlist);
            }
            if (!base.permissionReasons.isEmpty()) {
                sb.append(",\"permissionReasons\":{");
                boolean firstReason = true;
                for (java.util.Map.Entry<String, String> e
                        : base.permissionReasons.entrySet()) {
                    if (!firstReason) sb.append(',');
                    sb.append(PackageManifest.quote(e.getKey()))
                            .append(':')
                            .append(PackageManifest.quote(e.getValue()));
                    firstReason = false;
                }
                sb.append('}');
            }
        }
        if (block != null) {
            sb.append(",\"encryption\":{\"version\":")
                    .append(PackageCrypto.ENCRYPTION_VERSION)
                    .append(",\"algorithm\":")
                    .append(PackageManifest.quote(
                            PackageCrypto.ALGORITHM))
                    .append(",\"kdf\":{\"name\":\"HKDF-SHA256\"");
            appendField(sb, "salt", block.salt);
            sb.append('}');
            appendField(sb, "wrappedKey", block.wrappedKey);
            appendField(sb, "baseNonce", block.baseNonce);
            sb.append(",\"chunkSize\":").append(CHUNK_SIZE)
                    .append(",\"binding\":{\"type\":\"key-file\"}")
                    .append(",\"watermark\":{\"distributionId\":")
                    .append(PackageManifest.quote(block.distId));
            appendList(sb, "locations", block.watermarked);
            sb.append('}');
            appendList(sb, "encryptedFiles", block.files);
            sb.append(",\"plainFiles\":[]")
                    .append(",\"plaintextBytes\":")
                    .append(block.plaintextBytes)
                    .append(",\"ciphertextBytes\":")
                    .append(block.ciphertextBytes)
                    .append('}');
            sb.append(",\"provenance\":{\"distributionId\":")
                    .append(PackageManifest.quote(distId))
                    .append(",\"sharedAt\":")
                    .append(PackageManifest.quote(
                            Instant.now().toString()))
                    .append('}');
        }
        sb.append('}');
        return sb.toString();
    }

    private static void appendField(StringBuilder sb, String key,
                                    String value) {
        if (value == null) return;
        sb.append(',').append(PackageManifest.quote(key)).append(':')
                .append(PackageManifest.quote(value));
    }

    private static void appendList(StringBuilder sb, String key,
                                   List<String> values) {
        sb.append(',').append(PackageManifest.quote(key)).append(":[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(PackageManifest.quote(values.get(i)));
        }
        sb.append(']');
    }

    /** Recursive file list, '/'-separated relative paths.
     *  Symlinks are skipped (never pack through a link). */
    private static void collect(File root, File dir,
                                List<String> out) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children);
        for (File child : children) {
            if (java.nio.file.Files.isSymbolicLink(child.toPath())) {
                continue;
            }
            if (child.isDirectory()) {
                collect(root, child, out);
            } else if (child.isFile()) {
                String rel = root.toPath().relativize(child.toPath())
                        .toString().replace(File.separatorChar, '/');
                out.add(rel);
                if (out.size() > MAX_FILES + 1) {
                    throw new IOException("too many files to pack");
                }
            }
        }
    }

    private static byte[] randomBytes(SecureRandom random, int n) {
        byte[] out = new byte[n];
        random.nextBytes(out);
        return out;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static long crc32(File file) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
        }
        return crc.getValue();
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static void copy(File src, OutputStream out)
            throws IOException {
        try (InputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
