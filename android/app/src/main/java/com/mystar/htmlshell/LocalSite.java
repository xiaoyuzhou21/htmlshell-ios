package com.mystar.htmlshell;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Serves the current profile's www/ directory under the virtual HTTPS
 * origin https://app.htmlshell.local/ via shouldInterceptRequest.
 * Gives imported pages a secure context (localStorage / fetch / modules),
 * correct relative paths, MIME types and HTTP Range for media seeking.
 */
public class LocalSite {
    public static final String HOST = "app.htmlshell.local";
    public static final String ORIGIN = "https://" + HOST;

    private final File wwwDir;
    private final String entry;

    public LocalSite(File wwwDir, String entry) {
        this.wwwDir = wwwDir;
        this.entry = entry;
    }

    public boolean isLocal(Uri uri) {
        return uri != null && HOST.equals(uri.getHost());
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
            String path = Uri.decode(request.getUrl().getPath());
            if (path == null || path.equals("/")) path = "/" + (entry == null ? "index.html" : entry);
            File file = resolve(path);
            if (file == null || !file.isFile()) {
                // SPA fallback: extension-less routes serve the entry page.
                String last = path.substring(path.lastIndexOf('/') + 1);
                if (!last.contains(".") && entry != null) {
                    file = resolve("/" + entry);
                }
            }
            if (file == null || !file.isFile()) {
                return text(404, "Not Found", "404 — " + path);
            }
            return fileResponse(file, request.getRequestHeaders().get("Range"));
        } catch (Exception e) {
            return text(500, "Error", "500 — " + e.getMessage());
        }
    }

    private File resolve(String path) throws IOException {
        String rel = path.startsWith("/") ? path.substring(1) : path;
        File f = new File(wwwDir, rel);
        String rootCanon = wwwDir.getCanonicalPath();
        String canon = f.getCanonicalPath();
        if (!canon.equals(rootCanon) && !canon.startsWith(rootCanon + File.separator)) {
            return null; // traversal attempt
        }
        if (f.isDirectory()) {
            File idx = new File(f, "index.html");
            if (idx.isFile()) return idx;
            idx = new File(f, "index.htm");
            if (idx.isFile()) return idx;
            return null;
        }
        return f;
    }

    private WebResourceResponse fileResponse(File file, String range) throws IOException {
        String mime = mimeOf(file.getName());
        String encoding = mime.startsWith("text/") || mime.contains("javascript")
                || mime.contains("json") ? "UTF-8" : null;
        long len = file.length();
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept-Ranges", "bytes");
        headers.put("Cache-Control", "no-cache");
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
            skipFully(in, start);
            return new WebResourceResponse(mime, encoding, 206, "Partial Content",
                    headers, new LimitedInputStream(in, count));
        }
        headers.put("Content-Length", String.valueOf(len));
        return new WebResourceResponse(mime, encoding, 200, "OK", headers,
                new FileInputStream(file));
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
        String n = name.toLowerCase();
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "html": case "htm": return "text/html";
            case "css": return "text/css";
            case "js": case "mjs": return "text/javascript";
            case "json": case "map": return "application/json";
            case "png": return "image/png";
            case "jpg": case "jpeg": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "avif": return "image/avif";
            case "mp4": case "m4v": return "video/mp4";
            case "webm": return "video/webm";
            case "mov": return "video/quicktime";
            case "mp3": return "audio/mpeg";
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
