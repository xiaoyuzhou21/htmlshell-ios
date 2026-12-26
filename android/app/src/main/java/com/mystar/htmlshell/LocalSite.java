/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Serves the current profile's www/ directory under the virtual HTTPS
 * origin https://app.htmlshell.local/ via shouldInterceptRequest.
 * Gives imported pages a secure context (localStorage / fetch / modules),
 * correct relative paths, MIME types and HTTP Range for media seeking.
 *
 * Wider MIME table, ETag/Last-Modified conditional responses
 * (304) so repeat loads of unchanged local assets skip the file
 * read, buffered streams, a cached canonical root, and charset
 * sniffing so GBK/GB18030 pages are not force-fed as UTF-8
 * (BOM > meta declaration > UTF-8 validity > GB18030 fallback).
 *
 * Identity boundary: profile files are served to the local
 * origin only. There is no wildcard CORS (a remote page used to
 * fetch profile files cross-origin and read them); cross-site
 * subresource/iframe requests are refused, responses carry
 * Cross-Origin-Resource-Policy: same-origin, and documents carry
 * frame-ancestors 'self' so a remote page cannot embed the
 * local site. See BridgeGuard for the pure policy.
 */
public class LocalSite {
    public static final String HOST = "app.htmlshell.local";
    public static final String ORIGIN = "https://" + HOST;

    private final File wwwDir;
    private final String entry;
    private volatile String rootCanon;
    /** 1.8.2: resolved path -> file cache. resolve() used to run
     *  getCanonicalPath() (filesystem round-trip) on EVERY request,
     *  including every image/script of a page load. A re-import or
     *  profile switch builds a fresh LocalSite, so cached entries
     *  cannot go stale across sites; existence is still rechecked
     *  by the caller (isFile) on each serve. True access-order LRU
     *  (was cleared wholesale at the cap, which made the request
     *  after every clear pay full canonicalisation for the whole
     *  working set again); the cap follows the perf mode via
     *  setPathCacheMax. Synchronized because access order mutates
     *  on get and resolve() runs on WebView intercept threads. */
    private volatile int pathCacheMax =
            PerfPolicy.localSitePathCacheMax();
    private final Map<String, File> pathCache =
            Collections.synchronizedMap(
                    new LinkedHashMap<String, File>(64, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(
                                Map.Entry<String, File> eldest) {
                            return size() > pathCacheMax;
                        }
                    });

    /** Perf-mode cap for the resolved-path LRU; trims immediately
     *  when shrinking so eco/severe-heat actually releases memory. */
    void setPathCacheMax(int max) {
        pathCacheMax = Math.max(16, max);
        synchronized (pathCache) {
            java.util.Iterator<String> it =
                    pathCache.keySet().iterator();
            while (pathCache.size() > pathCacheMax && it.hasNext()) {
                it.next();
                it.remove();
            }
        }
    }

    public LocalSite(File wwwDir, String entry) {
        this.wwwDir = wwwDir;
        this.entry = entry;
    }

    /** Resolve a site path to a file inside www/, or null. Also used
     *  by the local-file download bridge. */
    File resolveSitePath(String path) {
        try {
            return resolve(path);
        } catch (IOException e) {
            return null;
        }
    }

    public boolean isLocal(Uri uri) {
        return uri != null && HOST.equals(uri.getHost())
                && "https".equals(uri.getScheme());
    }

    public String entryUrl() {
        if (entry == null) return "about:blank";
        StringBuilder sb = new StringBuilder(ORIGIN);
        for (String seg : entry.split("/")) {
            if (!seg.isEmpty()) sb.append('/').append(Uri.encode(seg));
        }
        return sb.toString();
    }

    public WebResourceResponse serve(WebResourceRequest request) {
        try {
            Map<String, String> reqHeaders =
                    request.getRequestHeaders();
            String requestOrigin = header(reqHeaders, "Origin");
            if (BridgeGuard.crossSiteBlocked(requestOrigin,
                    header(reqHeaders, "Sec-Fetch-Site"),
                    header(reqHeaders, "Sec-Fetch-Dest"))) {
                return text(403, "Forbidden", "403");
            }
            String path = Uri.decode(request.getUrl().getPath());
            if (path == null || path.equals("/")) path = "/" + (entry == null ? "index.html" : entry);
            // Directory without trailing slash: 301 so relative
            // references resolve against the directory, not parent.
            String lastSeg = path.substring(path.lastIndexOf('/') + 1)
                    .toLowerCase(Locale.ROOT);
            if (!path.endsWith("/") && !lastSeg.startsWith("index.")) {
                File dirCheck = resolve(path);
                if (dirCheck != null && dirCheck.isFile()
                        && dirCheck.getParentFile() != null
                        && dirCheck.getName().toLowerCase(Locale.ROOT)
                                .startsWith("index.")) {
                    Map<String, String> h = new HashMap<>();
                    h.put("Location", path + "/");
                    h.put("Cross-Origin-Resource-Policy",
                            "same-origin");
                    return new WebResourceResponse("text/plain", null,
                            301, "Moved", h,
                            new ByteArrayInputStream(new byte[0]));
                }
            }
            File file = resolve(path);
            if (file == null || !file.isFile()) {
                // SPA fallback: navigation requests only (Accept
                // html), never /api/ or asset-like paths.
                String last = path.substring(path.lastIndexOf('/') + 1);
                String accept = header(request.getRequestHeaders(),
                        "Accept");
                boolean nav = accept != null
                        && accept.contains("text/html");
                if (nav && !path.startsWith("/api/")
                        && !last.matches(".*\\.[a-zA-Z0-9]{1,8}$")
                        && entry != null) {
                    file = resolve("/" + entry);
                }
            }
            if (file == null || !file.isFile()) {
                return text(404, "Not Found", "404 — " + path);
            }
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                // Preflight: only the local origin itself may be
                // reflected; anything else was refused above.
                String allowOrigin =
                        BridgeGuard.corsAllowOrigin(requestOrigin);
                if (allowOrigin == null) {
                    return text(403, "Forbidden", "403");
                }
                Map<String, String> headers = new HashMap<>();
                headers.put("Access-Control-Allow-Origin",
                        allowOrigin);
                headers.put("Vary", "Origin");
                headers.put("Access-Control-Allow-Methods",
                        "GET, HEAD, OPTIONS");
                headers.put("Access-Control-Allow-Headers",
                        "Content-Type, Range");
                headers.put("Content-Length", "0");
                return new WebResourceResponse("text/plain", null, 204,
                        "No Content", headers,
                        new ByteArrayInputStream(new byte[0]));
            }
            return fileResponse(file, reqHeaders);
        } catch (Throwable e) {
            return text(500, "Error", "500");
        }
    }

    private File resolve(String path) throws IOException {
        File cached = pathCache.get(path);
        if (cached != null) return cached;
        File resolved = resolveUncached(path);
        if (resolved != null) {
            // LRU eviction happens inside the map (removeEldestEntry).
            pathCache.put(path, resolved);
        }
        return resolved;
    }

    private File resolveUncached(String path) throws IOException {
        String rel = path.startsWith("/") ? path.substring(1) : path;
        // Fast reject before touching the filesystem; canonical check
        // below remains the authority (symlinks inside www/).
        if (!Importer.isSafeRelativePath(rel) && !rel.isEmpty()) {
            return null;
        }
        File f = new File(wwwDir, rel);
        String root = rootCanon;
        if (root == null) {
            root = wwwDir.getCanonicalPath();
            rootCanon = root;
        }
        String canon = f.getCanonicalPath();
        if (!canon.equals(root) && !canon.startsWith(root + File.separator)) {
            return null; // traversal attempt
        }
        if (!f.exists()) {
            // Case/NFC-insensitive fallback: sites authored on
            // case-insensitive filesystems referencing App.JS
            // while the file is app.js (or NFD vs NFC names).
            File cur = wwwDir;
            for (String seg : rel.split("/")) {
                if (seg.isEmpty() || seg.equals(".")) continue;
                File exact = new File(cur, seg);
                if (exact.exists()) { cur = exact; continue; }
                File[] kids = cur.listFiles();
                File hit = null;
                if (kids != null) {
                    String want = java.text.Normalizer.normalize(
                            seg, java.text.Normalizer.Form.NFC)
                            .toLowerCase(Locale.ROOT);
                    for (File k : kids) {
                        if (java.text.Normalizer.normalize(k.getName(),
                                java.text.Normalizer.Form.NFC)
                                .toLowerCase(Locale.ROOT).equals(want)) {
                            hit = k; break;
                        }
                    }
                }
                if (hit == null) return f;
                cur = hit;
            }
            f = cur;
            String c2 = f.getCanonicalPath();
            if (!c2.equals(root) && !c2.startsWith(root + File.separator)) {
                return null;
            }
        }
        if (f.isDirectory()) {
            for (String n : new String[]{"index.html", "index.htm",
                    "index.xhtml", "Index.html", "INDEX.HTML"}) {
                File idx = new File(f, n);
                if (idx.isFile()) return idx;
            }
            return null;
        }
        return f;
    }

    private WebResourceResponse fileResponse(File file,
                                             Map<String, String> reqHeaders)
            throws IOException {
        String mime = mimeOf(file.getName());
        long len = file.length();
        long modified = file.lastModified();
        String etag = etagOf(len, modified);
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept-Ranges", "bytes");
        // Local files only change on re-import, which clears the
        // WebView cache; validation (ETag) makes repeat loads cheap
        // without ever serving a stale imported site.
        headers.put("Cache-Control", "no-cache");
        headers.put("ETag", etag);
        headers.put("Last-Modified", httpDate(modified));
        // Profile files belong to the local origin only: reflect
        // CORS for that origin alone (never "*"), and tell the
        // browser to refuse no-cors embedding from other sites.
        String allowOrigin = BridgeGuard.corsAllowOrigin(
                header(reqHeaders, "Origin"));
        if (allowOrigin != null) {
            headers.put("Access-Control-Allow-Origin", allowOrigin);
            headers.put("Vary", "Origin");
            headers.put("Access-Control-Allow-Methods",
                    "GET, HEAD, OPTIONS");
            headers.put("Access-Control-Expose-Headers",
                    "Content-Length, Content-Range, ETag");
        }
        headers.put("Cross-Origin-Resource-Policy", "same-origin");
        headers.put("X-Content-Type-Options", "nosniff");
        if (isHtmlMime(mime)) {
            headers.put("Content-Security-Policy",
                    "frame-ancestors 'self'");
            headers.put("X-Frame-Options", "SAMEORIGIN");
        }

        String range = header(reqHeaders, "Range");
        if (range == null) {
            String ifNoneMatch = header(reqHeaders, "If-None-Match");
            if (ifNoneMatch != null && ifNoneMatch.contains(etag)) {
                return new WebResourceResponse(mime, null, 304,
                        "Not Modified", headers,
                        new ByteArrayInputStream(new byte[0]));
            }
        }

        boolean sniffCharset = isHtmlMime(mime)
                || "text/plain".equals(mime);
        String encoding = mime.startsWith("text/")
                || mime.contains("javascript") || mime.contains("json")
                ? "UTF-8" : null;

        if (range != null && range.startsWith("bytes=")) {
            long start = 0, end = len - 1;
            try {
                String spec = range.substring(6).split(",")[0].trim();
                int dash = spec.indexOf('-');
                if (dash > 0) start = Long.parseLong(spec.substring(0, dash));
                if (dash >= 0 && dash < spec.length() - 1) {
                    end = Math.min(Long.parseLong(spec.substring(dash + 1)), len - 1);
                }
                if (dash == 0) { // suffix range
                    long suffix = Long.parseLong(spec.substring(1));
                    start = Math.max(0, len - suffix);
                }
            } catch (NumberFormatException ignored) {
                start = 0;
                end = len - 1;
            }
            if (start > end || start >= len) {
                headers.put("Content-Range", "bytes */" + len);
                return new WebResourceResponse(mime, encoding, 416,
                        "Range Not Satisfiable", headers,
                        new ByteArrayInputStream(new byte[0]));
            }
            long count = end - start + 1;
            headers.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
            headers.put("Content-Length", String.valueOf(count));
            FileInputStream in = new FileInputStream(file);
            // Seek instead of read-and-discard for media ranges.
            try {
                in.getChannel().position(start);
            } catch (IOException e) {
                skipFully(in, start);
            }
            return new WebResourceResponse(mime, encoding, 206, "Partial Content",
                    headers, new LimitedInputStream(
                            new BufferedInputStream(in, 64 * 1024), count));
        }
        headers.put("Content-Length", String.valueOf(len));
        InputStream body = new BufferedInputStream(
                new FileInputStream(file), 64 * 1024);
        if (sniffCharset && len > 0) {
            // Peek at the head to pick the real charset instead of
            // forcing UTF-8 (GBK pages used to render as mojibake).
            int peekLen = (int) Math.min(len, 8192);
            byte[] head = new byte[peekLen];
            int read = 0;
            while (read < peekLen) {
                int n = body.read(head, read, peekLen - read);
                if (n < 0) break;
                read += n;
            }
            encoding = sniffCharset(head, read);
            body = new SequenceInputStream(
                    new ByteArrayInputStream(head, 0, read), body);
        }
        return new WebResourceResponse(mime, encoding, 200, "OK", headers, body);
    }

    private static String header(Map<String, String> headers, String name) {
        if (headers == null) return null;
        String v = headers.get(name);
        if (v != null) return v;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    /** Strong validator from size + mtime (pure, unit-tested). */
    static String etagOf(long length, long modifiedMillis) {
        return "\"" + Long.toHexString(length) + "-"
                + Long.toHexString(modifiedMillis) + "\"";
    }

    // 1.8.2: SimpleDateFormat construction per request was pure
    // allocation on the page-load path; one per thread instead
    // (format objects are not thread-safe, requests are not
    // single-threaded).
    private static final ThreadLocal<java.text.SimpleDateFormat>
            HTTP_DATE = new ThreadLocal<java.text.SimpleDateFormat>() {
        @Override
        protected java.text.SimpleDateFormat initialValue() {
            java.text.SimpleDateFormat fmt =
                    new java.text.SimpleDateFormat(
                            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
                            Locale.US);
            fmt.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
            return fmt;
        }
    };

    private static String httpDate(long millis) {
        return HTTP_DATE.get().format(new java.util.Date(millis));
    }

    private static boolean isHtmlMime(String mime) {
        return "text/html".equals(mime)
                || "application/xhtml+xml".equals(mime);
    }

    private static final Pattern META_CHARSET = Pattern.compile(
            "(?i)<meta[^>]+charset\\s*=\\s*[\"']?\\s*([A-Za-z0-9_\\-]+)");

    /**
     * Charset sniffing aligned with iOS: BOM > meta declaration >
     * UTF-8 validity > GB18030 fallback. Pure function over the head
     * bytes (unit-tested). Returns a charset name WebView accepts.
     */
    static String sniffCharset(byte[] head, int length) {
        if (head == null || length <= 0) return "UTF-8";
        if (length >= 3 && (head[0] & 0xFF) == 0xEF
                && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF) {
            return "UTF-8";
        }
        if (length >= 2 && (((head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xFE)
                || ((head[0] & 0xFF) == 0xFE && (head[1] & 0xFF) == 0xFF))) {
            return "UTF-16";
        }
        String ascii = new String(head, 0, length,
                StandardCharsets.ISO_8859_1);
        Matcher m = META_CHARSET.matcher(ascii);
        if (m.find()) {
            String declared = normalizeCharset(m.group(1));
            if (declared != null) return declared;
        }
        return isValidUtf8(head, length) ? "UTF-8" : "GB18030";
    }

    static String normalizeCharset(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT);
        switch (n) {
            case "utf-8":
            case "utf8":
                return "UTF-8";
            case "gbk":
            case "gb2312":
            case "gb_2312":
            case "gb-2312":
            case "gb18030":
            case "x-gbk":
                // GB18030 is a superset of GBK/GB2312.
                return "GB18030";
            case "big5":
                return "Big5";
            case "shift_jis":
            case "shift-jis":
            case "sjis":
                return "Shift_JIS";
            case "euc-jp":
                return "EUC-JP";
            case "euc-kr":
                return "EUC-KR";
            case "iso-8859-1":
            case "latin1":
                return "ISO-8859-1";
            case "windows-1252":
                return "windows-1252";
            case "utf-16":
            case "utf-16le":
            case "utf-16be":
                return "UTF-16";
            default:
                return null; // unknown declaration: fall through to sniffing
        }
    }

    /** Strict UTF-8 validity over a possibly truncated head buffer:
     *  an incomplete sequence at the very end counts as valid (the
     *  rest of the file continues it). Pure, unit-tested. */
    static boolean isValidUtf8(byte[] b, int length) {
        int i = 0;
        while (i < length) {
            int c = b[i] & 0xFF;
            if (c < 0x80) {
                i++;
                continue;
            }
            int extra;
            int min;
            int code;
            if ((c & 0xE0) == 0xC0) {
                extra = 1; min = 0x80; code = c & 0x1F;
            } else if ((c & 0xF0) == 0xE0) {
                extra = 2; min = 0x800; code = c & 0x0F;
            } else if ((c & 0xF8) == 0xF0) {
                extra = 3; min = 0x10000; code = c & 0x07;
            } else {
                return false;
            }
            if (i + extra >= length) {
                // Truncated at buffer end: check the continuation
                // bytes we do have, then accept.
                for (int j = 1; j <= extra && i + j < length; j++) {
                    if ((b[i + j] & 0xC0) != 0x80) return false;
                }
                return true;
            }
            for (int j = 1; j <= extra; j++) {
                int cc = b[i + j] & 0xFF;
                if ((cc & 0xC0) != 0x80) return false;
                code = (code << 6) | (cc & 0x3F);
            }
            if (code < min || code > 0x10FFFF
                    || (code >= 0xD800 && code <= 0xDFFF)) {
                return false;
            }
            i += extra + 1;
        }
        return true;
    }

    private static void skipFully(InputStream in, long bytes) throws IOException {
        long left = bytes;
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped <= 0) {
                if (in.read() < 0) break;
                skipped = 1;
            }
            left -= skipped;
        }
    }

    private static WebResourceResponse text(int status, String reason, String body) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "text/plain; charset=UTF-8");
        return new WebResourceResponse("text/plain", "UTF-8", status, reason, headers,
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "html": case "htm": return "text/html";
            case "xhtml": return "application/xhtml+xml";
            case "webmanifest": return "application/manifest+json";
            case "md": return "text/markdown";
            case "csv": return "text/csv";
            case "css": return "text/css";
            case "js": case "mjs": return "text/javascript";
            case "json": case "map": return "application/json";
            case "png": return "image/png";
            case "bmp": return "image/bmp";
            case "heic": return "image/heic";
            case "heif": return "image/heif";
            case "tif": case "tiff": return "image/tiff";
            case "jpg": case "jpeg": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "avif": return "image/avif";
            case "mp4": case "m4v": return "video/mp4";
            case "mkv": return "video/x-matroska";
            case "avi": return "video/x-msvideo";
            case "3gp": return "video/3gpp";
            case "webm": return "video/webm";
            case "mov": return "video/quicktime";
            case "mp3": return "audio/mpeg";
            case "aac": return "audio/aac";
            case "opus": return "audio/opus";
            case "mid": case "midi": return "audio/midi";
            case "wav": return "audio/wav";
            case "ogg": return "audio/ogg";
            case "m4a": return "audio/mp4";
            case "flac": return "audio/flac";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "txt": return "text/plain";
            case "xml": return "application/xml";
            case "pdf": return "application/pdf";
            case "wasm": return "application/wasm";
            case "glb": return "model/gltf-binary";
            case "gltf": return "model/gltf+json";
            case "obj": return "model/obj";
            case "stl": return "model/stl";
            case "zip": return "application/zip";
            case "gz": return "application/gzip";
            case "tar": return "application/x-tar";
            case "m3u8": return "application/vnd.apple.mpegurl";
            case "ts": return "video/mp2t";
            case "vtt": return "text/vtt";
            case "srt": return "application/x-subrip";
            default: return "application/octet-stream";
        }
    }

    private static class LimitedInputStream extends FilterInputStream {
        private long remaining;

        LimitedInputStream(InputStream in, long limit) {
            super(in);
            remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) return -1;
            int r = super.read();
            if (r >= 0) remaining--;
            return r;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) return -1;
            int r = super.read(b, off, (int) Math.min(len, remaining));
            if (r > 0) remaining -= r;
            return r;
        }
    }
}
