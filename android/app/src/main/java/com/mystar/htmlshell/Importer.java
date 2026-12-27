/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Import pipeline: single HTML, ZIP site bundle (stored/deflate via
 * java.util.zip), GBK fallback for Chinese filenames, path-traversal
 * protection, staging + rollback (previous site kept as www_prev).
 *
 * Crash-audit hardening (2026-12-25):
 *  - peek and import read the SAME central directory (ZipFile).
 *    The old import streamed local headers (ZipInputStream), so a
 *    crafted CD/local-differential archive could show a benign
 *    manifest in the confirmation dialog and install a different
 *    site (fuzz F1, reproduced). Duplicate entries (incl. case /
 *    Unicode-normalisation collisions) are refused outright.
 *  - Swap is recoverable: a kill between www-&gt;www_prev and
 *    staging-&gt;www is healed by recoverProfileDir() at startup
 *    (www_prev restored), and a failed staging rename rolls
 *    www_prev back instead of bricking the site. The old site is
 *    never deleted to make a rename succeed.
 *  - Path depth, paste size and free-space are bounded during
 *    extraction, not just at entry boundaries.
 *  - Entry CRC32 is verified against the central directory on
 *    every read (peek + extraction): ZipFile alone does not
 *    check it on all runtimes, so a corrupt archive used to
 *    import silently (round-2 audit R4).
 */
public class Importer {

    /** Safety/perf caps (1.3): generous for real sites, but a zip
     *  bomb or a runaway archive fails cleanly instead of filling the
     *  phone. Staging + rollback still protects the previous site. */
    static final int MAX_ZIP_ENTRIES = 20000;
    /**
     * 解压总量上限 512MB，与桌面 zip.js LIMITS.maxTotalBytes /
     * guards maxFolderBytes 对齐（原 2GB，审计 P2 收紧）。正常
     * 大站（带视频/模型资产）512MB 内不受影响；再大请拆分或
     * 走文件夹分批。单文件 256MB 与桌面 maxFileBytes 对齐。
     */
    static final long MAX_TOTAL_BYTES = 512L * 1024 * 1024;
    static final long MAX_FILE_BYTES = 256L * 1024 * 1024;
    /** 单 HTML 上限 50MB，与桌面 guards maxHtmlBytes 对齐。 */
    static final long MAX_HTML_BYTES = 50L * 1024 * 1024;
    /**
     * Zip-bomb pattern: >128MB output at >100:1 ratio. Real
     * sites compress text ~3-10:1, wasm/media less; 100:1 at
     * this scale is repetitive filler, not a real site.
     */
    static final long BOMB_MIN_BYTES = 128L * 1024 * 1024;
    static final long BOMB_RATIO = 100;
    /** Keep at least this much free space after importing. */
    static final long SPACE_RESERVE_BYTES = 64L * 1024 * 1024;
    /** Max path segments in an imported entry / folder tree. */
    static final int MAX_PATH_DEPTH = 32;
    /** Paste/share HTML cap; bigger pages import from file/URL. */
    static final int MAX_PASTE_BYTES = 16 * 1024 * 1024;
    private static final int BUFFER_BYTES = 128 * 1024;
    /** Free-space re-check cadence inside one big entry. */
    private static final long SPACE_CHECK_EVERY_BYTES =
            16L * 1024 * 1024;
    /** 1.8.2 perf: getUsableSpace() is a syscall; checking it for
     *  every one of up to 20000 entries measurably slowed many-
     *  small-file imports. Entry-count cadence + the byte cadence
     *  above still bounds how far past the reserve we can write
     *  (64 entries, and the 16MB in-entry check, worst case). */
    private static final int SPACE_CHECK_EVERY_ENTRIES = 64;

    private volatile boolean cancelled = false;

    /** Cooperative cancel from the progress dialog (1.3). Checked
     *  between entries and inside the copy loop; staging is dropped
     *  and the previous site stays untouched. */
    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    private void checkCancelled() throws IOException {
        if (cancelled || Thread.currentThread().isInterrupted()) {
            throw new IOException("IMPORT_CANCELLED");
        }
    }

    /** Pure zip-bomb predicate (unit-tested), aligned with iOS. */
    static boolean isZipBomb(long totalOut, long totalCompressedIn) {
        return totalOut > BOMB_MIN_BYTES
                && (totalCompressedIn <= 0
                        || totalOut / totalCompressedIn > BOMB_RATIO);
    }

    /** Per-entry ratio cap (aligned with desktop/iOS): a single
     *  entry over 16MB at >100:1 is a bomb pattern even when the
     *  archive total stays under the aggregate threshold. */
    static final long BOMB_MIN_FILE_BYTES = 16L * 1024 * 1024;
    static boolean isEntryZipBomb(long entryOut, long entryCompressed) {
        return entryOut > BOMB_MIN_FILE_BYTES
                && (entryCompressed <= 0
                        || entryOut / entryCompressed > BOMB_RATIO);
    }

    public static class Result {
        public int fileCount;
        public String entry;
        /** Parsed .stardock manifest, null for a plain import. */
        public PackageManifest manifest;
    }

    /** What peekPackage found in an archive before importing it:
     *  the parsed manifest (null = plain ZIP, no manifest.json at
     *  the root) plus the raw icon bytes for the confirm dialog. */
    public static class Peek {
        public PackageManifest manifest;
        public byte[] iconBytes;
    }

    /** manifest.json / icon read caps for the pre-import peek. */
    private static final int MAX_MANIFEST_BYTES = 256 * 1024;
    private static final int MAX_ICON_BYTES = 4 * 1024 * 1024;

    /** Charset for entries WITHOUT the UTF-8 flag: GBK fallback
     *  keeps Chinese filenames from Windows-made ZIPs readable,
     *  while UTF-8-flagged entries still decode as UTF-8. Used by
     *  BOTH peek and import (fuzz F11: peek previously used the
     *  platform default and rejected GBK archives import accepted). */
    private static Charset zipCharset() {
        try {
            return Charset.forName("GBK");
        } catch (Exception e) {
            return StandardCharsets.UTF_8;
        }
    }

    /** Normalised duplicate-detection key: NFC + lowercase, so
     *  "Index.html"/"index.html" and NFC/NFD twins collide here
     *  instead of silently overwriting on case-insensitive or
     *  normalising filesystems. */
    static String duplicateKey(String name) {
        // Normalise "." and empty segments away first: "./a.txt",
        // "a//b.txt" and "a/./b.txt" land on the same file as
        // "a.txt" / "a/b.txt" and must collide here, not overwrite.
        String raw = name.replace('\\', '/');
        StringBuilder sb = new StringBuilder();
        for (String seg : raw.split("/", -1)) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(seg);
        }
        String n = Normalizer.normalize(sb.toString(),
                Normalizer.Form.NFC);
        return n.toLowerCase(Locale.ROOT);
    }

    static int pathDepth(String name) {
        int depth = 0;
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) == '/') depth++;
        }
        // Trailing slash (directory entry) is not a segment.
        if (name.endsWith("/")) return depth;
        return depth + 1;
    }

    /**
     * Look inside a ZIP/.stardock file WITHOUT importing it: read a
     * root manifest.json if present, validate the declared entry
     * exists, and fetch the icon bytes for the confirmation dialog.
     * A plain ZIP (no root manifest.json) returns a Peek with a null
     * manifest and imports exactly as before. An invalid manifest
     * throws IOException with a PKG_* code so the caller can refuse
     * the import instead of guessing.
     */
    public static Peek peekPackage(File archive) throws IOException {
        Peek peek = new Peek();
        try (ZipFile zip = new ZipFile(archive, zipCharset())) {
            ZipEntry manifestEntry = null;
            Set<String> names = new HashSet<>();
            Set<String> seenKeys = new HashSet<>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int seen = 0;
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (++seen > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP_TOO_MANY_FILES");
                }
                String name = e.getName().replace('\\', '/');
                if (!e.isDirectory()
                        && !seenKeys.add(duplicateKey(name))) {
                    // Duplicate file entries make "what was
                    // confirmed" ambiguous; refuse the archive.
                    throw new IOException("PKG_DUPLICATE_ENTRY");
                }
                names.add(name);
                if (PackageManifest.MANIFEST_NAME.equals(name)
                        && !e.isDirectory()) {
                    manifestEntry = e;
                }
            }
            if (seen == 0) throw new IOException("ZIP_EMPTY");
            if (manifestEntry == null) return peek;
            byte[] manifestBytes = readEntry(zip, manifestEntry,
                    MAX_MANIFEST_BYTES);
            if (manifestBytes == null) {
                throw new IOException(PackageManifest.ERR_INVALID);
            }
            try {
                peek.manifest = PackageManifest.parse(new String(
                        manifestBytes, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                throw new IOException(e.getMessage());
            }
            if (peek.manifest.isChunkedEncrypted()) {
                // Chunked tools format: every content file is
                // classified encrypted/plain in the manifest, and
                // every classified path exists. Unclassified files
                // are refused (they would bypass the encryption
                // the user was told about).
                Set<String> classified = new HashSet<>();
                classified.addAll(
                        peek.manifest.encEncryptedFiles);
                classified.addAll(peek.manifest.encPlainFiles);
                for (String classifiedName : classified) {
                    if (!names.contains(classifiedName)) {
                        throw new IOException(
                                PackageCrypto.ERR_ENC_INVALID);
                    }
                }
                for (String name : names) {
                    if (PackageManifest.MANIFEST_NAME.equals(name)
                            || name.startsWith("__MACOSX/")
                            || name.endsWith("/.DS_Store")
                            || name.equals(".DS_Store")
                            || name.endsWith("/")) {
                        continue;
                    }
                    if (!classified.contains(name)) {
                        throw new IOException(
                                PackageCrypto.ERR_ENC_INVALID);
                    }
                }
                if (peek.manifest.entry != null
                        && !names.contains(peek.manifest.entry)) {
                    throw new IOException("PKG_ENTRY_MISSING");
                }
            } else if (peek.manifest.isEncrypted()) {
                // Official encrypted package: content lives under
                // "<logical>.enc". The declared entry/icon are
                // logical names, so validate against logical names
                // (a plain preview icon is also fine). A logical
                // collision (index.html AND index.html.enc) would
                // make the installed file ambiguous: refuse.
                Set<String> logicalKeys = new HashSet<>();
                boolean anyEncrypted = false;
                for (String name : names) {
                    if (PackageCrypto.isEncryptedEntry(name)) {
                        anyEncrypted = true;
                    }
                    String logical = PackageCrypto.logicalName(name);
                    if (!logicalKeys.add(duplicateKey(logical))) {
                        throw new IOException("PKG_DUPLICATE_ENTRY");
                    }
                }
                if (!anyEncrypted) {
                    throw new IOException(
                            PackageCrypto.ERR_ENC_INVALID);
                }
                if (peek.manifest.entry != null
                        && !names.contains(peek.manifest.entry)
                        && !names.contains(peek.manifest.entry
                                + PackageCrypto.ENC_SUFFIX)) {
                    throw new IOException("PKG_ENTRY_MISSING");
                }
            } else if (peek.manifest.entry != null
                    && !names.contains(peek.manifest.entry)) {
                throw new IOException("PKG_ENTRY_MISSING");
            }
            // Plain icon only: an encrypted icon cannot be shown
            // before the licence key is supplied (placeholder then).
            if (peek.manifest.icon != null
                    && names.contains(peek.manifest.icon)) {
                ZipEntry iconEntry = zip.getEntry(
                        peek.manifest.icon);
                if (iconEntry != null && !iconEntry.isDirectory()) {
                    peek.iconBytes = readEntry(zip, iconEntry,
                            MAX_ICON_BYTES);
                }
            }
            return peek;
        } catch (java.util.zip.ZipException e) {
            throw new IOException("PKG_NOT_ARCHIVE");
        }
    }

    /** Read one zip entry fully, or null when it exceeds the cap.
     *  A fully-read entry whose CRC32 does not match the central
     *  directory is a corrupt archive: PKG_NOT_ARCHIVE, so peek
     *  never confirms a manifest the import would reject (and
     *  vice versa). Entries abandoned at the cap return null
     *  unverified; extraction still CRC-checks them if imported. */
    private static byte[] readEntry(ZipFile zip, ZipEntry entry,
                                    int maxBytes) throws IOException {
        InputStream raw = zip.getInputStream(entry);
        if (raw == null) return null;
        try (InputStream in = raw) {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            CRC32 crc = new CRC32();
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > maxBytes) return null;
                crc.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            checkCrc(entry, crc);
            return out.toByteArray();
        }
    }

    /** Verify accumulated CRC32 against the entry's declared
     *  CRC (central directory). -1 means the runtime does not
     *  know it; a real CD always carries the field, including
     *  0 for empty files, which is checked like any other. */
    private static void checkCrc(ZipEntry entry, CRC32 crc)
            throws IOException {
        long declared = entry.getCrc();
        if (declared != -1 && crc.getValue() != declared) {
            throw new IOException("PKG_NOT_ARCHIVE");
        }
    }

    public interface Progress {
        void onFile(String name, int count);
    }

    private final File profileDir;

    public Importer(File profileDir) {
        this.profileDir = profileDir;
    }

    public Result importHtml(InputStream in) throws IOException {
        File staging = freshStaging();
        try {
            File index = new File(staging, "index.html");
            long bytes = copy(in, index, MAX_HTML_BYTES);
            if (bytes == 0) {
                // 空 HTML 不是站点：拒绝，旧站不动（审计 P2）。
                throw new IOException("EMPTY_HTML");
            }
            Result r = new Result();
            r.fileCount = 1;
            r.entry = "index.html";
            swapIn(staging);
            return r;
        } catch (IOException | RuntimeException e) {
            Profiles.deleteRecursive(staging);
            throw e;
        }
    }

    /**
     * Import a whole folder tree already copied to a local directory
     * (SAF tree walk happens in MainActivity). Same staging/rollback,
     * limits and cancel as ZIP import.
     */
    public Result importFolder(File srcDir, Progress progress)
            throws IOException {
        File staging = freshStaging();
        int[] count = {0};
        long[] total = {0};
        try {
            copyTree(srcDir, staging, count, total, progress);
            String entryPath = findEntry(staging);
            if (entryPath == null) {
                throw new IOException("NO_HTML");
            }
            if (new File(staging, entryPath).length() == 0) {
                throw new IOException("EMPTY_HTML");
            }
            Result r = new Result();
            r.fileCount = count[0];
            r.entry = entryPath;
            swapIn(staging);
            return r;
        } catch (IOException | RuntimeException e) {
            Profiles.deleteRecursive(staging);
            throw e;
        }
    }

    /** Iterative folder copy with depth/entry/space bounds; a
     *  symlinked directory is never followed out of the tree. */
    private void copyTree(File src, File dst, int[] count, long[] total,
                          Progress progress) throws IOException {
        ArrayDeque<File[]> stack = new ArrayDeque<>();
        stack.push(new File[]{src, dst});
        int[] dirs = {0};
        byte[] buf = new byte[BUFFER_BYTES];
        long sinceSpaceCheck = 0;
        while (!stack.isEmpty()) {
            checkCancelled();
            File[] pair = stack.pop();
            File[] kids = pair[0].listFiles();
            if (kids == null) continue;
            for (File kid : kids) {
                checkCancelled();
                if (kid.getName().equals(".DS_Store")) continue;
                if (!isSafeRelativePath(kid.getName())) {
                    throw new IOException(
                            "Blocked unsafe path in folder: "
                                    + kid.getName());
                }
                File target = new File(pair[1], kid.getName());
                boolean symlink = java.nio.file.Files
                        .isSymbolicLink(kid.toPath());
                if (!symlink && kid.isDirectory()) {
                    if (++dirs[0] > MAX_ZIP_ENTRIES) {
                        throw new IOException("ZIP_TOO_MANY_FILES");
                    }
                    int depth = depthOf(dst, target);
                    if (depth > MAX_PATH_DEPTH) {
                        throw new IOException("ZIP_TOO_DEEP");
                    }
                    //noinspection ResultOfMethodCallIgnored
                    target.mkdirs();
                    stack.push(new File[]{kid, target});
                } else if (!symlink) {
                    if (++count[0] > MAX_ZIP_ENTRIES) {
                        throw new IOException("ZIP_TOO_MANY_FILES");
                    }
                    if (depthOf(dst, target) > MAX_PATH_DEPTH) {
                        throw new IOException("ZIP_TOO_DEEP");
                    }
                    long fileBytes = 0;
                    try (BufferedInputStream in =
                                 new BufferedInputStream(
                                         new FileInputStream(kid),
                                         BUFFER_BYTES);
                         BufferedOutputStream out =
                                 new BufferedOutputStream(
                                         new FileOutputStream(target),
                                         BUFFER_BYTES)) {
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            checkCancelled();
                            total[0] += n;
                            fileBytes += n;
                            if (fileBytes > MAX_FILE_BYTES
                                    || total[0] > MAX_TOTAL_BYTES) {
                                throw new IOException("ZIP_TOO_LARGE");
                            }
                            sinceSpaceCheck += n;
                            if (sinceSpaceCheck
                                    >= SPACE_CHECK_EVERY_BYTES) {
                                sinceSpaceCheck = 0;
                                checkSpace();
                            }
                            out.write(buf, 0, n);
                        }
                    }
                    if (progress != null) {
                        progress.onFile(kid.getName(), count[0]);
                    }
                }
                // Symlinks are skipped, never followed.
            }
        }
    }

    private static int depthOf(File root, File f) {
        String rel = relativize(root, f);
        int d = 1;
        for (int i = 0; i < rel.length(); i++) {
            if (rel.charAt(i) == '/') d++;
        }
        return d;
    }

    public Result importPaste(String html) throws IOException {
        if (html == null || html.trim().isEmpty()) {
            throw new IOException("EMPTY_HTML");
        }
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_PASTE_BYTES) {
            throw new IOException("ZIP_TOO_LARGE");
        }
        File staging = freshStaging();
        try {
            File index = new File(staging, "index.html");
            try (FileOutputStream out = new FileOutputStream(index)) {
                out.write(bytes);
                out.flush();
                out.getFD().sync();
            }
            Result r = new Result();
            r.fileCount = 1;
            r.entry = "index.html";
            swapIn(staging);
            return r;
        } catch (IOException | RuntimeException e) {
            Profiles.deleteRecursive(staging);
            throw e;
        }
    }

    /**
     * Stream import kept for API compatibility: the stream is
     * spooled to a temp file first so extraction reads the central
     * directory exactly like peekPackage (fuzz F1). Callers with a
     * file should use importZipFile directly.
     */
    public Result importZip(InputStream in, Progress progress)
            throws IOException {
        return importZip(in, progress, null);
    }

    public Result importZip(InputStream in, Progress progress,
                            PackageManifest manifest)
            throws IOException {
        //noinspection ResultOfMethodCallIgnored
        profileDir.mkdirs();
        File spool = File.createTempFile("import-", ".zip",
                profileDir);
        try {
            long total = 0;
            byte[] buf = new byte[BUFFER_BYTES];
            try (BufferedOutputStream out = new BufferedOutputStream(
                    new FileOutputStream(spool), BUFFER_BYTES)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    checkCancelled();
                    total += n;
                    if (total > MAX_TOTAL_BYTES) {
                        throw new IOException("ZIP_TOO_LARGE");
                    }
                    out.write(buf, 0, n);
                }
            }
            return importZipFile(spool, progress, manifest);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            spool.delete();
        }
    }

    /**
     * Check a licence key against the smallest .enc entry without
     * importing anything: stream-decrypt it into a null sink (tag
     * verification is the check). Lets the UI reject a wrong key /
     * a key bound to another device and re-prompt, instead of
     * burning the whole import. Returns false on any mismatch;
     * a package with no .enc entry is not verifiable (false).
     */
    public static boolean verifyPackageKey(File archive,
                                           PackageManifest manifest,
                                           byte[] key) {
        if (manifest == null || !manifest.isEncrypted()
                || key == null) {
            return false;
        }
        try (ZipFile zip = new ZipFile(archive, zipCharset())) {
            ZipEntry smallest = null;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int seen = 0;
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (++seen > MAX_ZIP_ENTRIES) return false;
                String name = e.getName().replace('\\', '/');
                boolean candidate = manifest.isChunkedEncrypted()
                        ? manifest.encEncryptedFiles.contains(name)
                        : PackageCrypto.isEncryptedEntry(name);
                if (e.isDirectory() || !candidate) {
                    continue;
                }
                if (smallest == null
                        || e.getSize() < smallest.getSize()) {
                    smallest = e;
                }
            }
            if (smallest == null) return false;
            InputStream raw = zip.getInputStream(smallest);
            if (raw == null) return false;
            try (InputStream in = new BufferedInputStream(
                    raw, BUFFER_BYTES)) {
                if (manifest.isChunkedEncrypted()) {
                    String name = smallest.getName()
                            .replace('\\', '/');
                    PackageCrypto.decryptChunkedStream(in,
                            nullSink(), key, manifest, name,
                            manifest.encEncryptedFiles.indexOf(name),
                            null);
                    return true;
                }
                PackageCrypto.decryptStream(in,
                        nullSink(), key, manifest.encAad, null);
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static java.io.OutputStream nullSink() {
        return new java.io.OutputStream() {
            @Override
            public void write(int b) {
            }

            @Override
            public void write(byte[] b, int off, int len) {
            }
        };
    }

    /**
     * ZIP / .stardock import from a file, extracting via the
     * central directory — the same view peekPackage confirmed.
     * When a confirmed package manifest is given, the extracted
     * manifest.json must match it exactly, and its declared entry
     * wins over auto-detection. When no manifest is given but the
     * archive contains one, the import is refused: an unconfirmed
     * package must never slip in as a "plain" ZIP (audit 5.5).
     */
    public Result importZipFile(File archive, Progress progress,
                                PackageManifest manifest)
            throws IOException {
        return importZipFile(archive, progress, manifest, null);
    }

    /**
     * As above, with the licence key for an encrypted official
     * package (null for plain packages, which are never gated).
     * .enc entries are stream-decrypted into staging under their
     * logical names; a wrong key fails the whole import and
     * staging is discarded, previous site untouched.
     */
    public Result importZipFile(File archive, Progress progress,
                                PackageManifest manifest,
                                byte[] packageKey)
            throws IOException {
        boolean encrypted = manifest != null
                && manifest.isEncrypted();
        if (encrypted && (packageKey == null
                || packageKey.length != PackageCrypto.KEY_BYTES)) {
            throw new IOException(PackageCrypto.ERR_KEY_REQUIRED);
        }
        File staging = freshStaging();
        String stagingCanon = staging.getCanonicalPath();
        int count = 0;
        long totalBytes = 0;
        long compressedTotal = 0;
        int entriesSeen = 0;
        Set<String> seenKeys = new HashSet<>();
        // 1.8.2 perf: canonical-path cache per directory. The old
        // code called getCanonicalPath() (filesystem round-trip)
        // for every entry; staging is fresh and we create every
        // directory ourselves (zip symlinks are extracted as plain
        // files, never as links), so verifying each directory once
        // + the safe-relative-path check on the full logical name
        // gives the same traversal guarantee.
        Map<String, String> dirCanon = new HashMap<>();
        int entriesSinceSpaceCheck = SPACE_CHECK_EVERY_ENTRIES;
        byte[] buf = new byte[BUFFER_BYTES];
        try (ZipFile zip = new ZipFile(archive, zipCharset())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                checkCancelled();
                ZipEntry entry = entries.nextElement();
                if (++entriesSeen > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP_TOO_MANY_FILES");
                }
                String name = entry.getName().replace('\\', '/');
                if (name.startsWith("__MACOSX/")
                        || name.endsWith("/.DS_Store")
                        || name.equals(".DS_Store")) {
                    continue;
                }
                // Encrypted official package: "x.js.enc" installs
                // as "x.js". Plain packages keep every name as-is
                // (a stray .enc file in a plain ZIP is just a file).
                boolean chunked = encrypted
                        && manifest.isChunkedEncrypted();
                boolean encEntry = encrypted && (chunked
                        ? manifest.encEncryptedFiles.contains(name)
                        : PackageCrypto.isEncryptedEntry(name));
                if (chunked && !entry.isDirectory()
                        && !PackageManifest.MANIFEST_NAME.equals(name)
                        && !encEntry
                        && !manifest.encPlainFiles.contains(name)) {
                    throw new IOException(
                            PackageCrypto.ERR_ENC_INVALID);
                }
                String logical = encEntry && !chunked
                        ? PackageCrypto.logicalName(name) : name;
                final int chunkedFileIndex = encEntry && chunked
                        ? manifest.encEncryptedFiles.indexOf(name)
                        : -1;
                if (!isSafeRelativePath(logical)) {
                    throw new IOException(
                            "Blocked unsafe path in ZIP: " + name);
                }
                if (pathDepth(logical) > MAX_PATH_DEPTH) {
                    throw new IOException("ZIP_TOO_DEEP");
                }
                if (!entry.isDirectory()
                        && !seenKeys.add(duplicateKey(logical))) {
                    throw new IOException("PKG_DUPLICATE_ENTRY");
                }
                File target = new File(staging, logical);
                if (entry.isDirectory()) {
                    ensureDir(target, stagingCanon, dirCanon);
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null) {
                    ensureDir(parent, stagingCanon, dirCanon);
                }
                if (++entriesSinceSpaceCheck
                        >= SPACE_CHECK_EVERY_ENTRIES) {
                    entriesSinceSpaceCheck = 0;
                    checkSpace();
                }
                long declared = entry.getSize();
                if (encEntry && !chunked && declared >= 0
                        && declared < PackageCrypto.OVERHEAD_BYTES) {
                    // Too short to hold nonce+tag: corrupt or not
                    // really an encrypted entry.
                    throw new IOException(
                            PackageCrypto.ERR_KEY_INVALID);
                }
                long declaredPlain = encEntry && chunked ? -1
                        : encEntry && declared >= 0
                        ? declared - PackageCrypto.OVERHEAD_BYTES
                        : declared;
                if (declaredPlain > MAX_FILE_BYTES) {
                    throw new IOException("ZIP_TOO_LARGE");
                }
                if (declaredPlain > 0
                        && totalBytes + declaredPlain
                                > MAX_TOTAL_BYTES) {
                    throw new IOException("ZIP_TOO_LARGE");
                }
                long comp = entry.getCompressedSize();
                if (declaredPlain > 0
                        && isEntryZipBomb(declaredPlain, comp)) {
                    throw new IOException("ZIP_BOMB");
                }
                if (comp > 0) compressedTotal += comp;
                InputStream raw = zip.getInputStream(entry);
                if (raw == null) {
                    throw new IOException("PKG_NOT_ARCHIVE");
                }
                long entryBytes = 0;
                long sinceSpaceCheck = 0;
                CRC32 crc = new CRC32();
                if (encEntry) {
                    // Stream-decrypt into staging (never whole-file
                    // in memory). CRC still covers the ciphertext
                    // bytes as stored, exactly as the central
                    // directory declares; caps/bomb/space checks run
                    // on plaintext via the sink, before each write.
                    final long[] plainSoFar = {0};
                    final long[] spaceCadence = {0};
                    final long totalBefore = totalBytes;
                    final long compressedSoFar = compressedTotal;
                    CrcInputStream cin = new CrcInputStream(
                            new BufferedInputStream(
                                    raw, BUFFER_BYTES), crc);
                    try (InputStream zin = cin;
                         BufferedOutputStream out =
                                 new BufferedOutputStream(
                                         new FileOutputStream(target),
                                         BUFFER_BYTES)) {
                        PackageCrypto.ChunkSink sink = chunk -> {
                                    checkCancelled();
                                    plainSoFar[0] += chunk;
                                    if (totalBefore + plainSoFar[0]
                                            > MAX_TOTAL_BYTES) {
                                        throw new IOException(
                                                "ZIP_TOO_LARGE");
                                    }
                                    if (declaredPlain >= 0
                                            && plainSoFar[0]
                                                    > declaredPlain) {
                                        throw new IOException(
                                                "PKG_NOT_ARCHIVE");
                                    }
                                    if (isZipBomb(
                                            totalBefore
                                                    + plainSoFar[0],
                                            Math.max(1,
                                                    compressedSoFar))) {
                                        throw new IOException(
                                                "ZIP_BOMB");
                                    }
                            spaceCadence[0] += chunk;
                            if (spaceCadence[0]
                                    >= SPACE_CHECK_EVERY_BYTES) {
                                spaceCadence[0] = 0;
                                checkSpace();
                            }
                        };
                        entryBytes = chunked
                                ? PackageCrypto
                                        .decryptChunkedStream(zin, out,
                                                packageKey, manifest,
                                                name,
                                                chunkedFileIndex, sink)
                                : PackageCrypto.decryptStream(zin,
                                        out, packageKey,
                                        manifest.encAad, sink);
                    }
                    if (declared >= 0 && cin.count != declared) {
                        throw new IOException("PKG_NOT_ARCHIVE");
                    }
                    totalBytes += entryBytes;
                } else try (InputStream zin = new BufferedInputStream(
                        raw, BUFFER_BYTES);
                     BufferedOutputStream out =
                             new BufferedOutputStream(
                                     new FileOutputStream(target),
                                     BUFFER_BYTES)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        checkCancelled();
                        entryBytes += n;
                        totalBytes += n;
                        if (entryBytes > MAX_FILE_BYTES
                                || totalBytes > MAX_TOTAL_BYTES) {
                            throw new IOException("ZIP_TOO_LARGE");
                        }
                        if (declared >= 0
                                && entryBytes > declared) {
                            // Declared size lied; stop now instead
                            // of writing the whole entry first.
                            throw new IOException("PKG_NOT_ARCHIVE");
                        }
                        if (isZipBomb(totalBytes,
                                Math.max(1, compressedTotal))) {
                            throw new IOException("ZIP_BOMB");
                        }
                        sinceSpaceCheck += n;
                        if (sinceSpaceCheck
                                >= SPACE_CHECK_EVERY_BYTES) {
                            sinceSpaceCheck = 0;
                            checkSpace();
                        }
                        crc.update(buf, 0, n);
                        out.write(buf, 0, n);
                    }
                }
                // Corrupt entry (round-2 audit R4): refuse the
                // whole archive; staging is dropped by the catch
                // below and the previous site stays untouched.
                checkCrc(entry, crc);
                count++;
                if (progress != null) progress.onFile(logical, count);
            }
        } catch (IOException | RuntimeException e) {
            Profiles.deleteRecursive(staging);
            if (e instanceof java.util.zip.ZipException) {
                throw new IOException("PKG_NOT_ARCHIVE");
            }
            throw e;
        }

        if (entriesSeen == 0 || count == 0) {
            Profiles.deleteRecursive(staging);
            throw new IOException("ZIP_EMPTY");
        }
        // Confirm-vs-content binding: what landed in staging must
        // be what the user confirmed.
        try {
            File stagedManifest = new File(staging,
                    PackageManifest.MANIFEST_NAME);
            if (manifest == null) {
                if (stagedManifest.isFile()) {
                    throw new IOException(
                            PackageManifest.ERR_INVALID);
                }
            } else {
                if (!stagedManifest.isFile()
                        || stagedManifest.length()
                        > MAX_MANIFEST_BYTES) {
                    throw new IOException(
                            PackageManifest.ERR_INVALID);
                }
                byte[] bytes = readFileCapped(stagedManifest,
                        MAX_MANIFEST_BYTES);
                PackageManifest landed;
                try {
                    landed = PackageManifest.parse(new String(
                            bytes, StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    throw new IOException(e.getMessage());
                }
                if (!landed.toJson().equals(manifest.toJson())) {
                    throw new IOException(
                            PackageManifest.ERR_INVALID);
                }
            }
            String entryPath;
            if (manifest != null && manifest.entry != null) {
                File declared = new File(staging, manifest.entry);
                if (!declared.isFile()) {
                    throw new IOException("PKG_ENTRY_MISSING");
                }
                entryPath = manifest.entry;
            } else {
                entryPath = findEntry(staging);
            }
            if (entryPath == null) {
                throw new IOException("NO_HTML");
            }
            if (new File(staging, entryPath).length() == 0) {
                throw new IOException("EMPTY_HTML");
            }
            Result r = new Result();
            r.fileCount = count;
            r.entry = entryPath;
            r.manifest = manifest;
            swapIn(staging);
            return r;
        } catch (IOException | RuntimeException e) {
            Profiles.deleteRecursive(staging);
            throw e;
        }
    }

    /** Create a staging directory once and verify its canonical
     *  path stays inside staging (cached per directory, 1.8.2). */
    private static void ensureDir(File dir, String stagingCanon,
                                  Map<String, String> dirCanon)
            throws IOException {
        String key = dir.getPath();
        if (dirCanon.containsKey(key)) return;
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String canon = dir.getCanonicalPath();
        if (!canon.equals(stagingCanon)
                && !canon.startsWith(
                stagingCanon + File.separator)) {
            throw new IOException(
                    "Blocked unsafe path in ZIP: " + dir.getName());
        }
        dirCanon.put(key, canon);
    }

    /** InputStream that CRC32s and counts everything read through
     *  it (ciphertext CRC for .enc entries). */
    private static final class CrcInputStream
            extends java.io.FilterInputStream {
        private final CRC32 crc;
        long count;

        CrcInputStream(InputStream in, CRC32 crc) {
            super(in);
            this.crc = crc;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                crc.update(b);
                count++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len)
                throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                crc.update(b, off, n);
                count += n;
            }
            return n;
        }
    }

    private static byte[] readFileCapped(File f, int maxBytes)
            throws IOException {
        try (InputStream in = new BufferedInputStream(
                new FileInputStream(f))) {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > maxBytes) {
                    throw new IOException(
                            PackageManifest.ERR_INVALID);
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private void checkSpace() throws IOException {
        long usable = profileDir.getUsableSpace();
        if (usable > 0 && usable < SPACE_RESERVE_BYTES) {
            throw new IOException("ZIP_NO_SPACE");
        }
    }

    /**
     * Read + parse staging/manifest.json (capped). A missing or
     * broken manifest is not an import error — the package is
     * then treated as a plain ZIP.
     */
    static DevPush.Manifest readManifest(File staging) {
        File f = new File(staging, "manifest.json");
        if (!f.isFile() || f.length() > DevPush.MAX_MANIFEST_BYTES) {
            return null;
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            int n;
            while (off < buf.length
                    && (n = in.read(buf, off, buf.length - off)) > 0) {
                off += n;
            }
            return DevPush.parseManifestJson(
                    new String(buf, 0, off, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null;
        }
    }

    /** Locate index.html: root first, then shallowest html anywhere.
     *  Iterative traversal (deep trees cannot overflow the stack). */
    static String findEntry(File root) {
        File idx = new File(root, "index.html");
        if (idx.isFile()) return "index.html";
        idx = new File(root, "index.htm");
        if (idx.isFile()) return "index.htm";
        File best = null;
        ArrayDeque<File> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            File dir = stack.pop();
            File[] kids = dir.listFiles();
            if (kids == null) continue;
            for (File k : kids) {
                if (java.nio.file.Files.isSymbolicLink(k.toPath())) {
                    continue;
                }
                if (k.isDirectory()) {
                    stack.push(k);
                } else {
                    String n = k.getName()
                            .toLowerCase(Locale.ROOT);
                    if (!n.endsWith(".html") && !n.endsWith(".htm")
                            && !n.endsWith(".xhtml")
                            && !n.endsWith(".shtml")) {
                        continue;
                    }
                    if (best == null
                            || isBetterEntry(root, k, best)) {
                        best = k;
                    }
                }
            }
        }
        return best == null ? null : relativize(root, best);
    }

    private static int entryRank(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.equals("index.html") || n.equals("index.htm")
                || n.equals("index.xhtml")) return 0;
        if (n.equals("main.html") || n.equals("home.html")
                || n.equals("default.html") || n.equals("app.html")) return 1;
        return 2;
    }

    private static boolean isBetterEntry(File root, File cand, File cur) {
        // index anywhere beats a root non-index page (dist/index.html
        // over about.html); then shallower; then name priority.
        int rc = entryRank(cand), ru = entryRank(cur);
        if (rc != ru) return rc < ru;
        int dc = depth(root, cand), du = depth(root, cur);
        if (dc != du) return dc < du;
        return cand.getPath().compareTo(cur.getPath()) < 0;
    }

    private static int depth(File root, File f) {
        String rel = relativize(root, f);
        int d = 0;
        for (int i = 0; i < rel.length(); i++) if (rel.charAt(i) == '/') d++;
        return d;
    }

    private static String relativize(File root, File f) {
        String rp = root.getAbsolutePath();
        String fp = f.getAbsolutePath();
        String rel = fp.startsWith(rp) ? fp.substring(rp.length()) : fp;
        while (rel.startsWith("/")) rel = rel.substring(1);
        return rel;
    }

    private File freshStaging() throws IOException {
        recoverProfileDir(profileDir);
        File staging = new File(profileDir, "www_staging");
        Profiles.deleteRecursive(staging);
        if (!staging.mkdirs() && !staging.isDirectory()) {
            throw new IOException("Could not create staging dir");
        }
        return staging;
    }

    /**
     * Heal an interrupted swap. States after a kill:
     *  - www present: swap either never started or completed;
     *    www_prev is the retained previous site. Nothing to do.
     *  - www missing, www_prev present: killed between the two
     *    renames. Restore www_prev (metadata still describes it);
     *    the staged new site is dropped by the next import.
     *  - www present but empty, www_prev non-empty: something
     *    mkdir'd www after the kill (wwwDir()) before recovery
     *    ran. Same restore, replacing the empty shell.
     * Rename-only and cheap; safe on the main thread at startup.
     */
    static void recoverProfileDir(File profileDir) {
        try {
            if (profileDir == null) return;
            File www = new File(profileDir, "www");
            // 所有 rename 窗口的旧站候选（审计 P1 冷启补齐）：
            // 导入 www_prev、快照回滚 .rollback-old、完整备份
            // 恢复 .backup-restore-old。任一窗口被杀，www 缺失/
            // 空壳时都从候选恢复，而不是留空站。
            String[] oldNames = {"www_prev", ".rollback-old",
                    ".backup-restore-old"};
            String[] stagingNames = {".rollback-staging",
                    ".backup-restore-staging"};
            boolean wwwUsable = www.isDirectory()
                    && www.list() != null && www.list().length > 0;
            if (wwwUsable) {
                // www 已是完整站点：回滚/恢复的 old/staging 是
                // swap 完成后的残留，清理（www_prev 是保留的
                // 上一版，不动）。
                for (String name : new String[]{".rollback-old",
                        ".backup-restore-old",
                        ".rollback-staging",
                        ".backup-restore-staging"}) {
                    Profiles.deleteRecursive(
                            new File(profileDir, name));
                }
                return;
            }
            for (String name : oldNames) {
                File prev = new File(profileDir, name);
                if (!prev.isDirectory()) continue;
                String[] prevKids = prev.list();
                if (prevKids == null || prevKids.length == 0) {
                    continue;
                }
                if (www.exists()) {
                    // 空壳 www（wwwDir() 先 mkdir）或残缺文件：
                    // 先删空壳再恢复；删不掉就不动候选。
                    if (!Profiles.deleteRecursive(www)) return;
                }
                if (prev.renameTo(www)) {
                    for (String staging : stagingNames) {
                        Profiles.deleteRecursive(
                                new File(profileDir, staging));
                    }
                    return;
                }
                // rename 失败：候选原样保留，下次启动再试，
                // 不 mkdir 空 www 伪装恢复成功。
                return;
            }
            // 无候选可恢复：staging 残留清掉，www 缺失如实缺失
            // （上层按未导入处理，不拿陈旧备份伪装回填）。
            for (String staging : stagingNames) {
                Profiles.deleteRecursive(
                        new File(profileDir, staging));
            }
        } catch (Throwable ignored) {
            // Recovery must never block startup.
        }
    }

    /**
     * Replace www/ with staging, keeping the old site as www_prev.
     * Failure at any step rolls www_prev back to www; the old site
     * is never deleted to force a rename through. A process kill
     * between the renames is healed by recoverProfileDir().
     */
    private void swapIn(File staging) throws IOException {
        File www = new File(profileDir, "www");
        File prev = new File(profileDir, "www_prev");
        Profiles.deleteRecursive(prev);
        boolean movedOld = false;
        if (www.exists()) {
            if (!www.renameTo(prev)) {
                throw new IOException(
                        "Could not install imported site");
            }
            movedOld = true;
        }
        if (!staging.renameTo(www)) {
            if (movedOld && !www.exists()) {
                // Roll the previous site back into place.
                //noinspection ResultOfMethodCallIgnored
                prev.renameTo(www);
            }
            throw new IOException("Could not install imported site");
        }
        // 新站导入成功：旧完整备份的待恢复存储绝不能再应用到
        // 新站上（审计 P1 pending 入队）。完整备份恢复不走
        // swapIn，其 pending 在 unpackFullBackup 内落盘。
        Profiles.deleteRecursive(
                new File(profileDir, "pending-restore.json"));
    }

    private long copy(InputStream in, File target, long limit)
            throws IOException {
        long sinceSpaceCheck = 0;
        try (BufferedInputStream bin = new BufferedInputStream(
                in, BUFFER_BYTES);
             FileOutputStream fos = new FileOutputStream(target);
             BufferedOutputStream out = new BufferedOutputStream(
                     fos, BUFFER_BYTES)) {
            byte[] buf = new byte[BUFFER_BYTES];
            long total = 0;
            int n;
            while ((n = bin.read(buf)) > 0) {
                checkCancelled();
                total += n;
                if (total > limit) {
                    throw new IOException("ZIP_TOO_LARGE");
                }
                sinceSpaceCheck += n;
                if (sinceSpaceCheck >= SPACE_CHECK_EVERY_BYTES) {
                    sinceSpaceCheck = 0;
                    checkSpace();
                }
                out.write(buf, 0, n);
            }
            out.flush();
            fos.getFD().sync(); // durable before swap-in
            return total;
        }
    }

    /**
     * Pure relative-path safety check (unit-tested), aligned with
     * desktop shared.js sanitizeEntryPath: rejects absolute paths,
     * drive letters, NUL/control chars, any ".." segment, colon
     * (NTFS ADS / drive), segments ending in dot/space (Windows
     * strips them: ".. " lands as parent traversal), and Windows
     * reserved device names (con/prn/aux/nul/com1-9/lpt1-9, with
     * or without extension). "." and empty segments are allowed
     * (normalised away by the caller / filesystem). Duplicate /
     * case / NFC-NFD collisions are rejected separately via
     * duplicateKey() at extraction time.
     */
    static boolean isSafeRelativePath(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith("/") || name.startsWith("\\")) {
            return false;
        }
        if (name.length() >= 2 && name.charAt(1) == ':'
                && Character.isLetter(name.charAt(0))) {
            return false;
        }
        String p = name.replace('\\', '/');
        int start = 0;
        boolean anySegment = false;
        while (start <= p.length()) {
            int slash = p.indexOf('/', start);
            String seg = slash < 0 ? p.substring(start)
                    : p.substring(start, slash);
            if (!seg.isEmpty() && !seg.equals(".")) {
                anySegment = true;
                if (seg.equals("..")) return false;
                if (seg.endsWith(".") || seg.endsWith(" ")) {
                    return false;
                }
                for (int i = 0; i < seg.length(); i++) {
                    char c = seg.charAt(i);
                    if (c < 0x20 || c == 0x7f || c == ':') {
                        return false;
                    }
                }
                if (seg.matches(
                        "(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])"
                                + "(\\..*)?")) {
                    return false;
                }
            }
            if (slash < 0) break;
            start = slash + 1;
        }
        return anySegment;
    }
}
