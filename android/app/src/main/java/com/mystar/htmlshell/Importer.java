package com.mystar.htmlshell;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Import pipeline: single HTML, ZIP site bundle (stored/deflate via
 * java.util.zip), GBK fallback for Chinese filenames, path-traversal
 * protection, staging + rollback (previous site kept as www_prev).
 */
public class Importer {

    public static class Result {
        public int fileCount;
        public String entry;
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
        File index = new File(staging, "index.html");
        copy(in, index);
        Result r = new Result();
        r.fileCount = 1;
        r.entry = "index.html";
        swapIn(staging);
        return r;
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
        ZipInputStream zip = new ZipInputStream(new BufferedInputStream(in), fallback);
        byte[] buf = new byte[64 * 1024];
        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
            String name = entry.getName().replace('\\', '/');
            if (name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")
                    || name.equals(".DS_Store")) {
                continue;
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
            if (parent != null) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(target));
            int n;
            while ((n = zip.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
            count++;
            if (progress != null) progress.onFile(name, count);
        }
        zip.close();
        String entryPath = findEntry(staging);
        if (entryPath == null) {
            Profiles.deleteRecursive(staging);
            throw new IOException("NO_HTML");
        }
        Result r = new Result();
        r.fileCount = count;
        r.entry = entryPath;
        swapIn(staging);
        return r;
    }

    /** Locate index.html: root first, then shallowest html anywhere. */
    static String findEntry(File root) {
        File idx = new File(root, "index.html");
        if (idx.isFile()) return "index.html";
        idx = new File(root, "index.htm");
        if (idx.isFile()) return "index.htm";
        List<File> htmls = new ArrayList<>();
        collectHtml(root, htmls);
        if (htmls.isEmpty()) return null;
        htmls.sort(new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int da = depth(root, a), db = depth(root, b);
                if (da != db) return da - db;
                boolean ia = a.getName().equalsIgnoreCase("index.html");
                boolean ib = b.getName().equalsIgnoreCase("index.html");
                if (ia != ib) return ia ? -1 : 1;
                return a.getPath().compareTo(b.getPath());
            }
        });
        return relativize(root, htmls.get(0));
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

    private static void collectHtml(File dir, List<File> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) collectHtml(k, out);
            else {
                String n = k.getName().toLowerCase();
                if (n.endsWith(".html") || n.endsWith(".htm")) out.add(k);
            }
        }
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
        BufferedInputStream bin = new BufferedInputStream(in);
        FileOutputStream fos = new FileOutputStream(target);
        BufferedOutputStream out = new BufferedOutputStream(fos);
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = bin.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
        fos.getFD().sync(); // imported files durable before swap-in
        out.close();
    }
}
