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
import java.util.HashMap;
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
    /** Resolved path -> file cache. resolve() used to run
     *  getCanonicalPath() (filesystem round-trip) on EVERY request,
     *  including every image/script of a page load. A re-import or
     *  profile switch builds a fresh LocalSite, so cached entries
     *  cannot go stale across sites; existence is still rechecked
     *  by the caller (isFile) on each serve. KernelCache replaces
     *  the synchronized access-order LinkedHashMap: intercept
     *  threads no longer serialise on one lock per subresource,
     *  and eviction is approximate-LRU under an entry cap that
     *  follows the perf mode. */
    private final KernelCache<String, File> pathCache =
            new KernelCache<>(PerfPolicy.localSitePathCacheMax(),
                    Long.MAX_VALUE / 4, f -> 1L);

    /** One cached small-asset body, revalidated by length+mtime
     *  on every serve so a changed file is never served stale. */
    private static final class CachedBody {
        final byte[] bytes;
        final long length;
        final long modified;
        final String encoding;

        CachedBody(byte[] bytes, long length, long modified,
                   String encoding) {
            this.bytes = bytes;
            this.length = length;
            this.modified = modified;
            this.encoding = encoding;
        }
    }

    /** Small static assets (js/css/img/font of a page load) served
     *  from RAM on repeat loads: one length+mtime stat pair
     *  instead of open+read+close per subresource. Byte-budgeted
     *  by perf mode; files above the per-file cap stream from
     *  disk exactly as before (Range/media included). Concurrent
     *  duplicate loads of the same asset are benign (last put
     *  wins, both validated against the same length+mtime). */
    private final KernelCache<String, CachedBody> bodyCache =
            new KernelCache<>(512,
                    PerfPolicy.localSiteByteCacheBytes(
                            PerfPolicy.MODE_BALANCED),
                    b -> b.bytes.length);
    private volatile long bodyCacheMaxFile =
            PerfPolicy.localSiteByteCacheMaxFileBytes(
                    PerfPolicy.MODE_BALANCED);

    /** Perf-mode caps; trims immediately when shrinking so
     *  eco/severe-heat actually releases memory. */
    void setPathCacheMax(int max) {
        pathCache.setBudgets(Math.max(16, max), Long.MAX_VALUE / 4);
    }

    /** Push the whole perf-mode cache budget set at once. */
    void setCacheBudgets(int effective) {
        pathCache.setBudgets(
                PerfPolicy.localSitePathCacheMax(effective),
                Long.MAX_VALUE / 4);
        bodyCache.setBudgets(512,
                PerfPolicy.localSiteByteCacheBytes(effective));
        bodyCacheMaxFile =
                PerfPolicy.localSiteByteCacheMaxFileBytes(effective);
    }

    /** Graded memory shed (onTrimMemory): keep a fraction of
     *  both caches, coldest first. Path entries are cheap to
     *  rebuild; bodies are the memory that matters. */
    void trimCaches(double keepFraction) {
        pathCache.trimToFraction(keepFraction);
        bodyCache.trimToFraction(keepFraction);
    }

    /** Cache counters for the self-check log / measurability. */
    String cacheStats() {
        return "path " + pathCache.hits() + "/" + pathCache.misses()
                + " body " + bodyCache.hits() + "/"
                + bodyCache.misses() + " " + bodyCache.bytes()
                + "B evict " + (pathCache.evictions()
                + bodyCache.evictions());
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
            // Single-pass header extraction: the old header()
            // helper rescanned the whole map case-insensitively
            // for each of ~6 names on every subresource request.
            Headers hdrs = Headers.of(reqHeaders);
            String requestOrigin = hdrs.origin;
            if (BridgeGuard.crossSiteBlocked(requestOrigin,
                    hdrs.secFetchSite, hdrs.secFetchDest)) {
                return text(403, "Forbidden", "403");
            }
            String path = Uri.decode(request.getUrl().getPath());
            // Windows-authored pages reference css\style.css;
            // normalize separators (traversal checks still run
            // in resolve()).
            if (path != null) path = path.replace('\\', '/');
            if (path == null || path.equals("/")) path = "/" + (entry == null ? "index.html" : entry);
            // CORS preflight before file resolution: a preflight
            // to a missing/extensionless path used to 404, and
            // Allow-Headers was too narrow for custom headers.
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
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
                headers.put("Access-Control-Allow-Headers", "*");
                headers.put("Content-Length", "0");
                return new WebResourceResponse("text/plain", null, 204,
                        "No Content", headers,
                        new ByteArrayInputStream(new byte[0]));
            }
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
                    // Encode segments (Chinese dir names) and
                    // keep the query (?theme=dark) across the
                    // redirect; a raw decoded Location breaks
                    // header construction / drops parameters.
                    StringBuilder loc = new StringBuilder();
                    for (String seg : path.split("/")) {
                        if (!seg.isEmpty()) {
                            loc.append('/').append(Uri.encode(seg));
                        }
                    }
                    loc.append('/');
                    String query = request.getUrl().getQuery();
                    if (query != null && !query.isEmpty()) {
                        loc.append('?').append(query);
                    }
                    h.put("Location", loc.toString());
                    h.put("Cache-Control", "no-cache");
                    h.put("Cross-Origin-Resource-Policy",
                            "same-origin");
                    return new WebResourceResponse("text/plain", null,
                            301, "Moved", h,
                            new ByteArrayInputStream(new byte[0]));
                }
            }
            File file = resolve(path);
            boolean spaFallback = false;
            if (file == null || !file.isFile()) {
                // SPA fallback: navigation requests only (Accept
                // html), never /api/ or asset-like paths.
                String last = path.substring(path.lastIndexOf('/') + 1);
                String accept = hdrs.accept;
                boolean nav = accept != null
                        && accept.contains("text/html");
                if (nav && !path.startsWith("/api/")
                        && !last.matches(".*\\.[a-zA-Z0-9]{1,8}$")
                        && entry != null) {
                    file = resolve("/" + entry);
                    spaFallback = file != null && file.isFile();
                }
            }
            if (file == null || !file.isFile()) {
                // Entry-directory fallback: entry dist/index.html
                // + root-absolute /assets/x.css resolves to the
                // site root and 404s (whole page unstyled).
                // Retry under the entry folder; real root files
                // already won above.
                if (entry != null && entry.contains("/")) {
                    String entryDir = entry.substring(
                            0, entry.lastIndexOf('/'));
                    File retry = resolve("/" + entryDir + path);
                    if (retry != null && retry.isFile()) file = retry;
                }
            }
            if (file == null || !file.isFile()) {
                return text(404, "Not Found", "404 — " + path);
            }
            if (spaFallback && file.length() <= 2L * 1024 * 1024
                    && !path.equals("/") && entry != null
                    && !path.equals("/" + entry)) {
                // SPA deep route: relative asset refs would
                // resolve under the deep path and 404. Inject
                // <base> to the entry directory (align iOS)
                // when the page has none of its own.
                try {
                    String html = new String(
                            java.nio.file.Files.readAllBytes(
                                    file.toPath()),
                            StandardCharsets.UTF_8);
                    if (!html.toLowerCase(Locale.ROOT)
                            .contains("<base")) {
                        int head = html.toLowerCase(Locale.ROOT)
                                .indexOf("<head");
                        int close = head >= 0
                                ? html.indexOf('>', head) : -1;
                        if (close >= 0) {
                            String entryDir = entry.contains("/")
                                    ? "/" + entry.substring(0,
                                            entry.lastIndexOf('/'))
                                            + "/"
                                    : "/";
                            html = html.substring(0, close + 1)
                                    + "<base href=\"" + entryDir
                                    + "\">"
                                    + html.substring(close + 1);
                            Map<String, String> h = new HashMap<>();
                            h.put("Content-Type",
                                    "text/html; charset=UTF-8");
                            h.put("Cache-Control", "no-store");
                            h.put("X-Content-Type-Options",
                                    "nosniff");
                            byte[] body = html.getBytes(
                                    StandardCharsets.UTF_8);
                            h.put("Content-Length",
                                    String.valueOf(body.length));
                            return new WebResourceResponse(
                                    "text/html", "UTF-8", 200, "OK",
                                    h, new ByteArrayInputStream(
                                            body));
                        }
                    }
                } catch (Throwable ignored) {
                    // fall through to normal serve
                }
            }
            return fileResponse(file, hdrs);
        } catch (Throwable e) {
            return text(500, "Error", "500");
        }
    }

    private File resolve(String path) throws IOException {
        File cached = pathCache.get(path);
        if (cached != null) return cached;
        File resolved = resolveUncached(path);
        if (resolved != null) {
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

    /** The request headers this server actually reads, extracted
     *  in one pass over the (small) header map. */
    private static final class Headers {
        String origin;
        String secFetchSite;
        String secFetchDest;
        String accept;
        String range;
        String ifNoneMatch;

        static Headers of(Map<String, String> map) {
            Headers h = new Headers();
            if (map == null) return h;
            for (Map.Entry<String, String> e : map.entrySet()) {
                String k = e.getKey();
                if (k == null) continue;
                // Length-first dispatch: most header names are
                // rejected by length alone, no string compare.
                switch (k.length()) {
                    case 5:
                        if (k.equalsIgnoreCase("Range")) {
                            h.range = e.getValue();
                        }
                        break;
                    case 6:
                        if (k.equalsIgnoreCase("Origin")) {
                            h.origin = e.getValue();
                        } else if (k.equalsIgnoreCase("Accept")) {
                            h.accept = e.getValue();
                        }
                        break;
                    case 13:
                        if (k.equalsIgnoreCase("If-None-Match")) {
                            h.ifNoneMatch = e.getValue();
                        } else if (k.equalsIgnoreCase(
                                "Sec-Fetch-Dest")) {
                            h.secFetchDest = e.getValue();
                        }
                        break;
                    case 14:
                        if (k.equalsIgnoreCase("Sec-Fetch-Site")) {
                            h.secFetchSite = e.getValue();
                        }
                        break;
                    default:
                        break;
                }
            }
            return h;
        }
    }

    private WebResourceResponse fileResponse(File file, Headers req)
            throws IOException {
        String mime = mimeOf(file.getName());
        long len = file.length();
        long modified = file.lastModified();
        // Small files: content-hash ETag (see etagOfBytes) and
        // reuse the bytes for the body-cache path below.
        byte[] smallBytes = len <= 2L * 1024 * 1024
                ? readFully(file, (int) len) : null;
        String etag = smallBytes != null
                ? etagOfBytes(smallBytes) : etagOf(len, modified);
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
        String allowOrigin =
                BridgeGuard.corsAllowOrigin(req.origin);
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

        String range = req.range;
        if (range == null) {
            String ifNoneMatch = req.ifNoneMatch;
            if (ifNoneMatch != null && ifNoneMatch.contains(etag)) {
                return new WebResourceResponse(mime, null, 304,
                        "Not Modified", headers,
                        new ByteArrayInputStream(new byte[0]));
            }
        }

        // Sniff CSS/JS/JSON too: forcing UTF-8 on a GBK
        // stylesheet garbles Chinese class names / font names /
        // content strings while ASCII rules keep working --
        // "部分 CSS 没生效". Transport charset outranks the
        // stylesheet's own @charset, so it must be right.
        boolean sniffCharset = isHtmlMime(mime)
                || "text/plain".equals(mime)
                || "text/css".equals(mime)
                || mime.contains("javascript")
                || mime.contains("json");
        String encoding = mime.startsWith("text/")
                || mime.contains("javascript") || mime.contains("json")
                ? "UTF-8" : null;

        // Small-asset body cache: revalidate length+mtime (already
        // statted above for the ETag) and serve from RAM. The 304
        // path above already returned for unchanged validators;
        // this covers the full-body repeat load (cache cleared,
        // hard reload, second profile view of the same site).
        String cacheKey = file.getPath();
        CachedBody cached = len <= bodyCacheMaxFile
                ? bodyCache.get(cacheKey) : null;
        if (cached != null && smallBytes != null
                && !etagOfBytes(cached.bytes).equals(etag)) {
            // Same size+mtime, different content (re-import):
            // never serve the stale body.
            bodyCache.remove(cacheKey);
            cached = null;
        }
        if (cached != null && cached.length == len
                && cached.modified == modified) {
            if (range != null && range.startsWith("bytes=")) {
                return rangeResponse(mime, cached.encoding, headers,
                        len, range,
                        new ByteArrayInputStream(cached.bytes));
            }
            headers.put("Content-Length", String.valueOf(len));
            return new WebResourceResponse(mime, cached.encoding,
                    200, "OK", headers,
                    new ByteArrayInputStream(cached.bytes));
        }
        if (cached != null) {
            // Changed on disk: never serve the stale body.
            bodyCache.remove(cacheKey);
        }
        if (range != null && range.startsWith("bytes=")) {
            return rangeResponse(mime, encoding, headers, len, range,
                    null, file);
        }
        headers.put("Content-Length", String.valueOf(len));
        if (len <= bodyCacheMaxFile) {
            // Read once into RAM, cache, and serve the same bytes:
            // the next load of this asset skips the file entirely.
            byte[] bytes = smallBytes != null ? smallBytes
                    : readFully(file, (int) len);
            if (bytes != null) {
                String enc = sniffCharset && bytes.length > 0
                        ? sniffCharset(bytes,
                                Math.min(bytes.length, 8192))
                        : encoding;
                bodyCache.put(cacheKey,
                        new CachedBody(bytes, len, modified, enc));
                return new WebResourceResponse(mime, enc, 200, "OK",
                        headers, new ByteArrayInputStream(bytes));
            }
            // Short read / IO error: fall through to streaming.
        }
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

    /** Range response over either a cached body stream or the
     *  file itself (seek, not read-and-discard, for media). */
    private WebResourceResponse rangeResponse(
            String mime, String encoding,
            Map<String, String> headers, long len, String range,
            InputStream cachedStream) throws IOException {
        return rangeResponse(mime, encoding, headers, len, range,
                cachedStream, null);
    }

    private WebResourceResponse rangeResponse(
            String mime, String encoding,
            Map<String, String> headers, long len, String range,
            InputStream cachedStream, File file) throws IOException {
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
        headers.put("Content-Range",
                "bytes " + start + "-" + end + "/" + len);
        headers.put("Content-Length", String.valueOf(count));
        InputStream in = cachedStream;
        if (in == null) {
            FileInputStream fin = new FileInputStream(file);
            try {
                fin.getChannel().position(start);
            } catch (IOException e) {
                skipFully(fin, start);
            }
            in = new BufferedInputStream(fin, 64 * 1024);
        } else if (start > 0) {
            skipFully(in, start);
        }
        return new WebResourceResponse(mime, encoding, 206,
                "Partial Content", headers,
                new LimitedInputStream(in, count));
    }

    /** Exact-length read for the body cache; null on any short
     *  read or IO error (caller falls back to streaming). */
    private static byte[] readFully(File file, int len) {
        byte[] bytes = new byte[len];
        try (FileInputStream in = new FileInputStream(file)) {
            int read = 0;
            while (read < len) {
                int n = in.read(bytes, read, len - read);
                if (n < 0) return null;
                read += n;
            }
            return bytes;
        } catch (IOException e) {
            return null;
        }
    }

    /** Strong validator from size + mtime (pure, unit-tested). */
    static String etagOf(long length, long modifiedMillis) {
        return "\"" + Long.toHexString(length) + "-"
                + Long.toHexString(modifiedMillis) + "\"";
    }

    /** Content-hash validator for small files: size+mtime alone
     *  collides after re-import (ZIP extraction preserves the
     *  archive mtime), so a same-length edited stylesheet kept
     *  the old ETag and WebView served stale CSS on 304.
     *  FNV-1a is a cache validator, not a security hash. */
    static String etagOfBytes(byte[] bytes) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : bytes) {
            hash ^= (b & 0xFFL);
            hash *= 0x100000001b3L;
        }
        return "\"" + bytes.length + "-"
                + String.format(Locale.ROOT, "%016x", hash) + "\"";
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
    // CSS @charset must be the very first rule; anchor it so a
    // comment/string mentioning charset cannot hijack decoding.
    private static final Pattern CSS_CHARSET = Pattern.compile(
            "(?i)^\\s*@charset\\s+[\"']([A-Za-z0-9_\\-]+)[\"']");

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
        // Most heads declare no charset: a byte scan for the
        // literal avoids allocating an 8KB ISO-8859-1 string and
        // running the regex on every HTML/text serve.
        if (!containsAsciiIgnoreCase(head, length, "charset")) {
            return isValidUtf8(head, length) ? "UTF-8" : "GB18030";
        }
        String ascii = new String(head, 0, length,
                StandardCharsets.ISO_8859_1);
        Matcher m = META_CHARSET.matcher(ascii);
        if (m.find()) {
            String declared = normalizeCharset(m.group(1));
            if (declared != null) return declared;
        }
        Matcher cm = CSS_CHARSET.matcher(ascii);
        if (cm.find()) {
            String declared = normalizeCharset(cm.group(1));
            if (declared != null) return declared;
        }
        return isValidUtf8(head, length) ? "UTF-8" : "GB18030";
    }

    private static boolean containsAsciiIgnoreCase(
            byte[] hay, int length, String needle) {
        int n = needle.length();
        for (int i = 0; i + n <= length; i++) {
            int first = hay[i] & 0xFF;
            if (first >= 'A' && first <= 'Z') first += 'a' - 'A';
            if (first != needle.charAt(0)) continue;
            boolean match = true;
            for (int j = 1; j < n; j++) {
                int c = hay[i + j] & 0xFF;
                if (c >= 'A' && c <= 'Z') c += 'a' - 'A';
                if (c != needle.charAt(j)) {
                    match = false;
                    break;
                }
            }
            if (match) return true;
        }
        return false;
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
        // ASCII fast skip, unrolled: most heads are pure ASCII
        // markup, and the per-byte branch loop dominated sniffing.
        while (i + 8 <= length) {
            if (((b[i] | b[i + 1] | b[i + 2] | b[i + 3]
                    | b[i + 4] | b[i + 5] | b[i + 6] | b[i + 7])
                    & 0x80) != 0) {
                break;
            }
            i += 8;
        }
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
        // Lower-case only the extension, not the whole file name.
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0
                ? PermissionCore.lowerIfNeeded(name.substring(dot + 1))
                : "";
        switch (ext) {
            case "html": case "htm": return "text/html";
            case "xhtml": return "application/xhtml+xml";
            case "webmanifest": return "application/manifest+json";
            case "md": return "text/markdown";
            case "csv": return "text/csv";
            case "css": case "scss": case "sass": case "less":
            case "styl": return "text/css";
            case "js": case "mjs": case "cjs": case "jsx":
            case "tsx": case "mts": case "cts":
                return "text/javascript";
            case "shtml": return "text/html";
            case "eot": return "application/vnd.ms-fontobject";
            case "svgz": return "image/svg+xml";
            case "cur": return "image/x-icon";
            case "jfif": return "image/jpeg";
            case "yaml": case "yml": return "application/yaml";
            case "ics": return "text/calendar";
            case "vcf": return "text/vcard";
            case "epub": return "application/epub+zip";
            case "usdz": return "model/vnd.usdz+zip";
            case "ktx2": return "image/ktx2";
            case "aif": case "aiff": return "audio/aiff";
            case "caf": return "audio/x-caf";
            case "ogv": return "video/ogg";
            case "oga": return "audio/ogg";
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
