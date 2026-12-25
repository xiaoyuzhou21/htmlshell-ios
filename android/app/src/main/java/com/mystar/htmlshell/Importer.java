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
import java.util.HashSet;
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
    /** Aligned with iOS HS_MAX_TOTAL_BYTES. */
    static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    /** Zip-bomb pattern (iOS): huge output at extreme ratio. */
    static final long BOMB_MIN_BYTES = 512L * 1024 * 1024;
    static final long BOMB_RATIO = 500;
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
        return totalOut > BOMB_MIN_BYTES && totalCompressedIn > 0
                && totalOut / totalCompressedIn > BOMB_RATIO;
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
        String n = Normalizer.normalize(
                name.replace('\\', '/'), Normalizer.Form.NFC);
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
            if (peek.manifest.entry != null
                    && !names.contains(peek.manifest.entry)) {
                throw new IOException("PKG_ENTRY_MISSING");
            }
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
            copy(in, index);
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
                            if (total[0] > MAX_TOTAL_BYTES) {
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
        if (html == null) throw new IOException("NO_HTML");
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
        File staging = freshStaging();
        String stagingCanon = staging.getCanonicalPath();
        int count = 0;
        long totalBytes = 0;
        long compressedTotal = 0;
        int entriesSeen = 0;
        Set<String> seenKeys = new HashSet<>();
        Set<String> madeDirs = new HashSet<>();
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
                if (!isSafeRelativePath(name)) {
                    throw new IOException(
                            "Blocked unsafe path in ZIP: " + name);
                }
                if (pathDepth(name) > MAX_PATH_DEPTH) {
                    throw new IOException("ZIP_TOO_DEEP");
                }
                if (!entry.isDirectory()
                        && !seenKeys.add(duplicateKey(name))) {
                    throw new IOException("PKG_DUPLICATE_ENTRY");
                }
                File target = new File(staging, name);
                String canon = target.getCanonicalPath();
                if (!canon.equals(stagingCanon)
                        && !canon.startsWith(
                        stagingCanon + File.separator)) {
                    throw new IOException(
                            "Blocked unsafe path in ZIP: " + name);
                }
                if (entry.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.mkdirs();
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null && madeDirs.add(parent.getPath())) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                checkSpace();
                long declared = entry.getSize();
                if (declared > 0
                        && totalBytes + declared > MAX_TOTAL_BYTES) {
                    throw new IOException("ZIP_TOO_LARGE");
                }
                long comp = entry.getCompressedSize();
                if (comp > 0) compressedTotal += comp;
                InputStream raw = zip.getInputStream(entry);
                if (raw == null) {
                    throw new IOException("PKG_NOT_ARCHIVE");
                }
                long entryBytes = 0;
                long sinceSpaceCheck = 0;
                CRC32 crc = new CRC32();
                try (InputStream zin = new BufferedInputStream(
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
                        if (totalBytes > MAX_TOTAL_BYTES) {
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
                if (progress != null) progress.onFile(name, count);
            }
        } catch (IOException | RuntimeException e) {
            Profiles.deleteRecursive(staging);
            if (e instanceof java.util.zip.ZipException) {
                throw new IOException("PKG_NOT_ARCHIVE");
            }
            throw e;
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
                    if (!n.endsWith(".html")
                            && !n.endsWith(".htm")) {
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

    private static boolean isBetterEntry(File root, File cand, File cur) {
        int dc = depth(root, cand), du = depth(root, cur);
        if (dc != du) return dc < du;
        boolean ic = cand.getName().equalsIgnoreCase("index.html");
        boolean iu = cur.getName().equalsIgnoreCase("index.html");
        if (ic != iu) return ic;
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
            File prev = new File(profileDir, "www_prev");
            if (!prev.isDirectory()) return;
            String[] prevKids = prev.list();
            if (prevKids == null || prevKids.length == 0) return;
            if (!www.exists()) {
                //noinspection ResultOfMethodCallIgnored
                prev.renameTo(www);
                return;
            }
            if (www.isDirectory()) {
                String[] kids = www.list();
                if (kids != null && kids.length == 0) {
                    //noinspection ResultOfMethodCallIgnored
                    www.delete();
                    if (!prev.renameTo(www)) {
                        //noinspection ResultOfMethodCallIgnored
                        www.mkdirs();
                    }
                }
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
    }

    private void copy(InputStream in, File target) throws IOException {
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
                if (total > MAX_TOTAL_BYTES) {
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
        }
    }

    /**
     * Pure relative-path safety check (unit-tested): rejects absolute
     * paths, drive letters, NUL and any ".." segment. "." and empty
     * segments are harmless and allowed.
     */
    static boolean isSafeRelativePath(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith("/") || name.indexOf('\0') >= 0) return false;
        if (name.length() >= 2 && name.charAt(1) == ':'
                && Character.isLetter(name.charAt(0))) {
            return false;
        }
        int start = 0;
        while (start <= name.length()) {
            int slash = name.indexOf('/', start);
            String seg = slash < 0 ? name.substring(start)
                    : name.substring(start, slash);
            if (seg.equals("..")) return false;
            if (slash < 0) break;
            start = slash + 1;
        }
        return true;
    }
}
