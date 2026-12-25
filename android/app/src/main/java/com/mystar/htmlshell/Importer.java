/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Import pipeline: single HTML, ZIP site bundle (stored/deflate via
 * java.util.zip), GBK fallback for Chinese filenames, path-traversal
 * protection, staging + rollback (previous site kept as www_prev).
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
    private static final int BUFFER_BYTES = 128 * 1024;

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
        try (ZipFile zip = new ZipFile(archive)) {
            ZipEntry manifestEntry = null;
            java.util.Set<String> names = new java.util.HashSet<>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int seen = 0;
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (++seen > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP_TOO_MANY_FILES");
                }
                String name = e.getName().replace('\\', '/');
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

    /** Read one zip entry fully, or null when it exceeds the cap. */
    private static byte[] readEntry(ZipFile zip, ZipEntry entry,
                                    int maxBytes) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > maxBytes) return null;
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    public interface Progress {
        void onFile(String name, int count);
    }

    /** Counts compressed bytes read, for the ratio fuse. */
    private static final class CountingInputStream extends java.io.FilterInputStream {
        long count = 0;

        CountingInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int r = super.read();
            if (r >= 0) count++;
            return r;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
    }

    private final File profileDir;

    public Importer(File profileDir) {
        this.profileDir = profileDir;
    }

    public Result importHtml(InputStream in) throws IOException {
        File staging = freshStaging();
        File index = new File(staging, "index.html");
        copy(in, index);
        Result r = new Result();
        r.fileCount = 1;
        r.entry = "index.html";
        swapIn(staging);
        return r;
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
        } catch (IOException e) {
            Profiles.deleteRecursive(staging);
            throw e;
        }
        String entryPath = findEntry(staging);
        if (entryPath == null) {
            Profiles.deleteRecursive(staging);
            throw new IOException("NO_HTML");
        }
        Result r = new Result();
        r.fileCount = count[0];
        r.entry = entryPath;
        swapIn(staging);
        return r;
    }

    private void copyTree(File src, File dst, int[] count, long[] total,
                          Progress progress) throws IOException {
        checkCancelled();
        File[] kids = src.listFiles();
        if (kids == null) return;
        byte[] buf = new byte[BUFFER_BYTES];
        for (File kid : kids) {
            checkCancelled();
            if (kid.getName().equals(".DS_Store")) continue;
            File target = new File(dst, kid.getName());
            if (kid.isDirectory()) {
                //noinspection ResultOfMethodCallIgnored
                target.mkdirs();
                copyTree(kid, target, count, total, progress);
            } else {
                if (++count[0] > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP_TOO_MANY_FILES");
                }
                try (java.io.BufferedInputStream in =
                             new java.io.BufferedInputStream(
                                     new java.io.FileInputStream(kid),
                                     BUFFER_BYTES);
                     BufferedOutputStream out = new BufferedOutputStream(
                             new FileOutputStream(target), BUFFER_BYTES)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        checkCancelled();
                        total[0] += n;
                        if (total[0] > MAX_TOTAL_BYTES) {
                            throw new IOException("ZIP_TOO_LARGE");
                        }
                        out.write(buf, 0, n);
                    }
                }
                if (progress != null) progress.onFile(kid.getName(), count[0]);
            }
        }
    }

    public Result importPaste(String html) throws IOException {
        File staging = freshStaging();
        File index = new File(staging, "index.html");
        FileOutputStream out = new FileOutputStream(index);
        out.write(html.getBytes(StandardCharsets.UTF_8));
        out.flush();
        out.getFD().sync();
        out.close();
        Result r = new Result();
        r.fileCount = 1;
        r.entry = "index.html";
        swapIn(staging);
        return r;
    }

    public Result importZip(InputStream in, Progress progress) throws IOException {
        return importZip(in, progress, null);
    }

    /**
     * ZIP / .stardock import. When a confirmed package manifest is
     * given, its declared entry wins over auto-detection (and must
     * exist in the extracted tree); the manifest rides back in the
     * Result so the caller can store it on the profile.
     */
    public Result importZip(InputStream in, Progress progress,
                            PackageManifest manifest) throws IOException {
        File staging = freshStaging();
        String stagingCanon = staging.getCanonicalPath();
        int count = 0;
        // Charset is used for entries WITHOUT the UTF-8 flag: GBK fallback
        // keeps Chinese filenames from Windows-made ZIPs readable, while
        // UTF-8-flagged entries still decode as UTF-8.
        Charset fallback;
        try {
            fallback = Charset.forName("GBK");
        } catch (Exception e) {
            fallback = StandardCharsets.UTF_8;
        }
        CountingInputStream counting = new CountingInputStream(in);
        ZipInputStream zip = new ZipInputStream(
                new BufferedInputStream(counting, BUFFER_BYTES), fallback);
        java.util.Set<String> madeDirs = new java.util.HashSet<>();
        byte[] buf = new byte[BUFFER_BYTES];
        long totalBytes = 0;
        int entriesSeen = 0;
        ZipEntry entry;
        try {
        while ((entry = zip.getNextEntry()) != null) {
            checkCancelled();
            if (++entriesSeen > MAX_ZIP_ENTRIES) {
                throw new IOException("ZIP_TOO_MANY_FILES");
            }
            String name = entry.getName().replace('\\', '/');
            if (name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")
                    || name.equals(".DS_Store")) {
                continue;
            }
            // Fast path check first (pure segment walk); the canonical
            // check below remains the authority for anything unusual.
            // Staging is freshly created and ZipInputStream only ever
            // writes regular files here (no symlinks are created), so
            // a normalized in-tree path cannot escape staging.
            if (!isSafeRelativePath(name)) {
                throw new IOException("Blocked unsafe path in ZIP: " + name);
            }
            File target = new File(staging, name);
            String canon = target.getCanonicalPath();
            if (!canon.equals(stagingCanon) && !canon.startsWith(stagingCanon + File.separator)) {
                throw new IOException("Blocked unsafe path in ZIP: " + name);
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
            // Space fuse: never fill the phone to zero.
            if (profileDir.getUsableSpace() < SPACE_RESERVE_BYTES) {
                throw new IOException("ZIP_NO_SPACE");
            }
            // Explicit 128KB buffer: the default 8KB BufferedOutputStream
            // was the real bottleneck for many-small-file sites, not zip.
            try (BufferedOutputStream out = new BufferedOutputStream(
                    new FileOutputStream(target), BUFFER_BYTES)) {
                int n;
                while ((n = zip.read(buf)) > 0) {
                    checkCancelled();
                    totalBytes += n;
                    if (totalBytes > MAX_TOTAL_BYTES) {
                        throw new IOException("ZIP_TOO_LARGE");
                    }
                    if (isZipBomb(totalBytes, counting.count)) {
                        throw new IOException("ZIP_BOMB");
                    }
                    out.write(buf, 0, n);
                }
            }
            count++;
            if (progress != null) progress.onFile(name, count);
        }
        } catch (IOException e) {
            Profiles.deleteRecursive(staging);
            throw e;
        } finally {
            try { zip.close(); } catch (IOException ignored) { }
        }
        String entryPath;
        if (manifest != null && manifest.entry != null) {
            File declared = new File(staging, manifest.entry);
            if (!declared.isFile()) {
                Profiles.deleteRecursive(staging);
                throw new IOException("PKG_ENTRY_MISSING");
            }
            entryPath = manifest.entry;
        } else {
            entryPath = findEntry(staging);
        }
        if (entryPath == null) {
            Profiles.deleteRecursive(staging);
            throw new IOException("NO_HTML");
        }
        Result r = new Result();
        r.fileCount = count;
        r.entry = entryPath;
        r.manifest = manifest;
        swapIn(staging);
        return r;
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
     *  1.3: single traversal keeping the best candidate instead of
     *  collecting + sorting every html file in a huge site. */
    static String findEntry(File root) {
        File idx = new File(root, "index.html");
        if (idx.isFile()) return "index.html";
        idx = new File(root, "index.htm");
        if (idx.isFile()) return "index.htm";
        File[] best = new File[1];
        collectBestHtml(root, root, best);
        return best[0] == null ? null : relativize(root, best[0]);
    }

    private static void collectBestHtml(File root, File dir, File[] best) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) {
                collectBestHtml(root, k, best);
            } else {
                String n = k.getName().toLowerCase(java.util.Locale.ROOT);
                if (!n.endsWith(".html") && !n.endsWith(".htm")) continue;
                if (best[0] == null || isBetterEntry(root, k, best[0])) {
                    best[0] = k;
                }
            }
        }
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

    private File freshStaging() {
        File staging = new File(profileDir, "www_staging");
        Profiles.deleteRecursive(staging);
        //noinspection ResultOfMethodCallIgnored
        staging.mkdirs();
        return staging;
    }

    /** Replace www/ with staging, keeping the old site as www_prev. */
    private void swapIn(File staging) throws IOException {
        File www = new File(profileDir, "www");
        File prev = new File(profileDir, "www_prev");
        Profiles.deleteRecursive(prev);
        if (www.exists() && !www.renameTo(prev)) {
            Profiles.deleteRecursive(www);
        }
        if (!staging.renameTo(www)) {
            throw new IOException("Could not install imported site");
        }
    }

    private static void copy(InputStream in, File target) throws IOException {
        BufferedInputStream bin = new BufferedInputStream(in, BUFFER_BYTES);
        FileOutputStream fos = new FileOutputStream(target);
        BufferedOutputStream out = new BufferedOutputStream(fos, BUFFER_BYTES);
        byte[] buf = new byte[BUFFER_BYTES];
        long total = 0;
        int n;
        while ((n = bin.read(buf)) > 0) {
            if (Thread.currentThread().isInterrupted()) {
                out.close();
                throw new IOException("IMPORT_CANCELLED");
            }
            total += n;
            if (total > MAX_TOTAL_BYTES) {
                out.close();
                throw new IOException("ZIP_TOO_LARGE");
            }
            out.write(buf, 0, n);
        }
        out.flush();
        fos.getFD().sync(); // imported files durable before swap-in
        out.close();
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
