/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.Context;
import android.util.Base64;
import android.webkit.JavascriptInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

/**
 * Page-facing bridge (1.3), aligning Android with the iOS shellBridge
 * polyfills: navigator.share, navigator.clipboard (text), window.print,
 * theme-color reporting and blob:/data:/local-file downloads.
 *
 * The injected script (MainActivity.INJECTED_JS) only runs in the main
 * frame, but a JavascriptInterface object is technically reachable
 * from sub-frames that know its name, so the host re-checks context
 * for sensitive actions:
 *  - clipboard read always asks the user first;
 *  - blob/data downloads from a non-local top page ask before the
 *    file is moved into Downloads (bytes land in a private temp file
 *    first and are deleted on cancel);
 *  - share/print are throttled and end in system UI the user controls.
 *
 * Downloads are chunked base64 (512KB-ish slices) written straight to
 * a temp file, so a 50MB export never exists as one giant JS string +
 * Java string + byte[] triple copy the way a single-shot bridge would.
 */
final class ShellBridge {

    static final long MAX_DOWNLOAD_BYTES = 50L * 1024 * 1024;
    /** One base64 chunk cap (~1MB decoded). The injected script
     *  sends ~32KB slices; anything far larger is refused BEFORE
     *  decoding so a page cannot OOM the bridge thread with one
     *  giant string (audit 9.1). */
    static final int MAX_CHUNK_BASE64_CHARS = 1536 * 1024;
    static final int MAX_MIME_CHARS = 128;

    interface Host {
        /** True when the top page is the imported local site. */
        boolean isLocalTopPage();

        void bridgeShare(String title, String text, String url);

        void bridgePrint();

        void bridgeClipboardWrite(String text);

        void bridgeClipboardRead();

        void bridgeThemeColor(String color);

        /** A finished blob/data download temp file is ready; the host
         *  confirms (remote pages) and moves it into Downloads. */
        void bridgeDownloadReady(File tempFile, String name, String mime);

        /** a[download] pointing at a file of the local site. */
        void bridgeDownloadLocal(String path, String name);

        void bridgeDownloadTooBig();

        /** .stardock permission gate (1.6): false when the current
         *  package did not declare "downloads" — downloadBegin then
         *  refuses before any bytes land in a temp file. */
        boolean bridgeDownloadsAllowed();

        void bridgeLog(String message);

        // 1.5 experimental LAN multiplayer (window.StarDockLAN).
        // Host enforces local-top-page-only for sending.
        boolean bridgeLanSend(String dataJson, String toId);

        /** Error code for the last refused bridgeLanSend, so the
         *  injected JS can dispatch its kind:'error' event in the
         *  same turn send() returns false. */
        String bridgeLanSendError();

        String bridgeLanState();

        String bridgeLanPeers();

        // Content capability API (window.StarDock). Host gates
        // these to the imported local site and rate-limits them.
        boolean bridgeHaptics(String style);

        boolean bridgeVibrate(String patternCsv);

        boolean bridgeKeepAwake(boolean on);

        String bridgeDeviceInfo();

        String bridgeAppVersion();

        boolean bridgeOpenExternal(String url);

        /** StarDock API v2 generic host call: action + JSON payload,
         *  host replies asynchronously via window.__sdCb[id](json). */
        void bridgeSdCall(String action, String payloadJson, int callbackId);

        /** 完整备份采集/恢复结果回传（token 校验，见 MainActivity）。 */
        void bridgeBackupResult(String token, String json);
    }

    private final Context appContext;
    private final Host host;

    // One in-flight chunked download at a time (pages exporting two
    // files at once queue in JS; a second begin cancels the first).
    private String activeToken;
    private File activeTemp;
    private FileOutputStream activeOut;
    private String activeName;
    private String activeMime;
    private long activeBytes;
    private long declaredBytes;

    ShellBridge(Context context, Host host) {
        this.appContext = context.getApplicationContext();
        this.host = host;
    }

    // ------------------------------------------------------ polyfills

    @JavascriptInterface
    public void backupResult(String token, String json) {
        // 上限防页面塞爆桥线程；超限如实拒绝（备份失败明示）
        if (json != null && json.length() > 64 * 1024 * 1024) {
            host.bridgeBackupResult(token, "{\"error\":\"storage dump too large\"}");
            return;
        }
        host.bridgeBackupResult(token, json);
    }

    @JavascriptInterface
    public void share(String title, String text, String url) {
        host.bridgeShare(title, text, url);
    }

    @JavascriptInterface
    public void printPage() {
        host.bridgePrint();
    }

    @JavascriptInterface
    public void clipboardWrite(String text) {
        if (text != null) host.bridgeClipboardWrite(text);
    }

    @JavascriptInterface
    public void clipboardRead() {
        host.bridgeClipboardRead();
    }

    @JavascriptInterface
    public void themeColor(String color) {
        host.bridgeThemeColor(color);
    }

    @JavascriptInterface
    public void downloadLocal(String path, String name) {
        host.bridgeDownloadLocal(path, name);
    }

    @JavascriptInterface
    public void downloadTooBig() {
        host.bridgeDownloadTooBig();
    }

    // --------------------------------- 1.5 LAN multiplayer bridge

    // ----------------------- content capability API (StarDock)

    @JavascriptInterface
    public boolean haptics(String style) {
        return host.bridgeHaptics(style);
    }

    /** patternCsv: comma-separated ms durations (JS-normalised). */
    @JavascriptInterface
    public boolean vibrate(String patternCsv) {
        return host.bridgeVibrate(patternCsv);
    }

    @JavascriptInterface
    public boolean keepAwake(boolean on) {
        return host.bridgeKeepAwake(on);
    }

    @JavascriptInterface
    public String deviceInfo() {
        String json = host.bridgeDeviceInfo();
        return json == null ? "{}" : json;
    }

    @JavascriptInterface
    public String appVersion() {
        String v = host.bridgeAppVersion();
        return v == null ? "" : v;
    }

    @JavascriptInterface
    public boolean openExternal(String url) {
        return host.bridgeOpenExternal(url);
    }

    @JavascriptInterface
    public void sdCall(String action, String payloadJson, int callbackId) {
        if (action == null || action.length() > 64) return;
        if (payloadJson != null && payloadJson.length() > 8 * 1024 * 1024) {
            return;
        }
        host.bridgeSdCall(action, payloadJson == null ? "{}" : payloadJson,
                callbackId);
    }

    // Pure capability helpers (unit-tested on the desktop JVM).

    /** Haptic style -> vibration waveform timings (ms, starting
     *  with a 0 delay). Unknown styles fall back to light. */
    static long[] hapticPattern(String style) {
        String s = style == null ? "" : style.trim()
                .toLowerCase(Locale.ROOT);
        switch (s) {
            case "selection": return new long[]{0, 8};
            case "medium": return new long[]{0, 25};
            case "heavy": return new long[]{0, 45};
            case "success": return new long[]{0, 15, 60, 25};
            case "warning": return new long[]{0, 30, 70, 30};
            case "error": return new long[]{0, 40, 60, 40, 60, 40};
            case "light":
            default: return new long[]{0, 12};
        }
    }

    static final int MAX_VIBRATE_ENTRIES = 16;
    static final long MAX_VIBRATE_ENTRY_MS = 2000;
    static final long MAX_VIBRATE_TOTAL_MS = 5000;

    /**
     * Parse a JS-supplied vibrate pattern ("200,100,200") into a
     * clamped waveform, or null when nothing usable remains.
     * Entries are capped in count/length/total so a page cannot
     * pin the motor; a single value means vibrate that long.
     */
    static long[] parseVibratePattern(String csv) {
        if (csv == null || csv.isEmpty() || csv.length() > 256) {
            return null;
        }
        String[] parts = csv.split(",");
        java.util.List<Long> out = new java.util.ArrayList<>();
        long total = 0;
        for (String part : parts) {
            if (out.size() >= MAX_VIBRATE_ENTRIES) break;
            long v;
            try {
                v = Math.round(Double.parseDouble(part.trim()));
            } catch (Exception e) {
                return null;
            }
            if (v < 0) v = 0;
            if (v > MAX_VIBRATE_ENTRY_MS) v = MAX_VIBRATE_ENTRY_MS;
            if (total + v > MAX_VIBRATE_TOTAL_MS) {
                v = MAX_VIBRATE_TOTAL_MS - total;
            }
            out.add(v);
            total += v;
            if (total >= MAX_VIBRATE_TOTAL_MS) break;
        }
        while (out.size() > 1 && out.get(out.size() - 1) == 0) {
            out.remove(out.size() - 1);
        }
        if (out.isEmpty()) return null;
        long[] pattern = new long[out.size() + 1];
        pattern[0] = 0;
        for (int i = 0; i < out.size(); i++) pattern[i + 1] = out.get(i);
        return pattern;
    }

    /** openExternal allow-list: absolute http/https with a host,
     *  no whitespace/control characters, bounded length. */
    static boolean isHttpUrl(String url) {
        if (url == null || url.length() < 10 || url.length() > 8192) {
            return false;
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= 0x20 || c == 0x7F) return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        int schemeEnd;
        if (lower.startsWith("https://")) schemeEnd = 8;
        else if (lower.startsWith("http://")) schemeEnd = 7;
        else return false;
        String rest = url.substring(schemeEnd);
        int hostEnd = rest.length();
        for (char sep : new char[]{'/', '?', '#'}) {
            int i = rest.indexOf(sep);
            if (i >= 0 && i < hostEnd) hostEnd = i;
        }
        String host = rest.substring(0, hostEnd);
        int at = host.lastIndexOf('@');
        if (at >= 0) host = host.substring(at + 1);
        if (host.startsWith("[")) {
            return host.contains("]");
        }
        int colon = host.lastIndexOf(':');
        if (colon > 0) host = host.substring(0, colon);
        return (!host.isEmpty() && host.indexOf('.') >= 0)
                || "localhost".equalsIgnoreCase(host);
    }

    /**
     * StarDockLAN.send/broadcast: dataJson is the page's data
     * already JSON-stringified by the injected script; toId empty
     * means broadcast. Size cap and room routing live in
     * LanManager; the host refuses non-local top pages.
     */
    @JavascriptInterface
    public boolean lanSend(String dataJson, String toId) {
        return host.bridgeLanSend(dataJson, toId);
    }

    @JavascriptInterface
    public String lanSendError() {
        return host.bridgeLanSendError();
    }

    @JavascriptInterface
    public String lanState() {
        return host.bridgeLanState();
    }

    @JavascriptInterface
    public String lanPeers() {
        return host.bridgeLanPeers();
    }

    // ------------------------------------------- chunked blob download

    /** Returns a session token, or "" when refused (too big / IO). */
    @JavascriptInterface
    public synchronized String downloadBegin(String name, String mime,
                                             double size) {
        cancelActiveLocked();
        if (!host.bridgeDownloadsAllowed()) return "";
        if (Double.isNaN(size) || Double.isInfinite(size)
                || size < 0) {
            return "";
        }
        long declared = (long) size;
        if (declared > MAX_DOWNLOAD_BYTES) {
            host.bridgeDownloadTooBig();
            return "";
        }
        try {
            File dir = new File(appContext.getCacheDir(),
                    "bridge-downloads");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            activeToken = UUID.randomUUID().toString().replace("-", "");
            activeTemp = new File(dir, activeToken + ".part");
            activeOut = new FileOutputStream(activeTemp);
            activeName = sanitizeFileName(name, mime);
            activeMime = mime == null || mime.isEmpty()
                    || mime.length() > MAX_MIME_CHARS
                    ? "application/octet-stream" : mime;
            activeBytes = 0;
            declaredBytes = declared;
            return activeToken;
        } catch (IOException e) {
            cancelActiveLocked();
            host.bridgeLog("bridge download begin failed");
            return "";
        }
    }

    @JavascriptInterface
    public synchronized boolean downloadChunk(String token, String base64) {
        if (token == null || !token.equals(activeToken)
                || activeOut == null || base64 == null) {
            return false;
        }
        if (base64.length() > MAX_CHUNK_BASE64_CHARS) {
            cancelActiveLocked();
            host.bridgeDownloadTooBig();
            return false;
        }
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            activeBytes += bytes.length;
            if (activeBytes > MAX_DOWNLOAD_BYTES
                    || (declaredBytes > 0
                    && activeBytes > declaredBytes)) {
                cancelActiveLocked();
                host.bridgeDownloadTooBig();
                return false;
            }
            activeOut.write(bytes);
            return true;
        } catch (Exception e) {
            cancelActiveLocked();
            host.bridgeLog("bridge download chunk failed");
            return false;
        }
    }

    @JavascriptInterface
    public synchronized void downloadEnd(String token) {
        if (token == null || !token.equals(activeToken)) return;
        File temp = activeTemp;
        String name = activeName;
        String mime = activeMime;
        long bytes = activeBytes;
        closeActiveLocked();
        activeToken = null;
        activeTemp = null;
        if (temp == null || !temp.isFile() || bytes <= 0) {
            if (temp != null) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
            host.bridgeLog("bridge download empty");
            return;
        }
        host.bridgeDownloadReady(temp, name, mime);
    }

    @JavascriptInterface
    public synchronized void downloadCancel(String token) {
        if (token != null && token.equals(activeToken)) {
            cancelActiveLocked();
        }
    }

    /** Activity teardown: drop any half-written temp download. */
    synchronized void shutdown() {
        cancelActiveLocked();
    }

    private void closeActiveLocked() {
        if (activeOut != null) {
            try {
                activeOut.flush();
                activeOut.close();
            } catch (IOException ignored) {
            }
            activeOut = null;
        }
    }

    private void cancelActiveLocked() {
        closeActiveLocked();
        if (activeTemp != null) {
            //noinspection ResultOfMethodCallIgnored
            activeTemp.delete();
        }
        activeToken = null;
        activeTemp = null;
        activeBytes = 0;
        declaredBytes = 0;
    }

    // ------------------------------------------------------- filenames

    /**
     * Make a page-supplied download name safe for the Downloads
     * folder: strip any path, control characters and leading dots,
     * cap length, and fall back to download + extension from MIME.
     * Pure function (unit-tested).
     */
    static String sanitizeFileName(String name, String mime) {
        String s = name == null ? "" : name.trim();
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0) s = s.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>'
                    || c == '|') {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        s = sb.toString().trim();
        while (s.startsWith(".")) s = s.substring(1).trim();
        if (s.length() > 120) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 && s.length() - dot <= 10
                    ? s.substring(dot) : "";
            s = s.substring(0, 120 - ext.length()) + ext;
        }
        if (s.isEmpty()) {
            s = "download" + extensionForMime(mime);
        }
        return s;
    }

    static String extensionForMime(String mime) {
        if (mime == null) return "";
        String m = mime.toLowerCase(Locale.ROOT);
        int semi = m.indexOf(';');
        if (semi >= 0) m = m.substring(0, semi).trim();
        switch (m) {
            case "image/png": return ".png";
            case "image/jpeg": return ".jpg";
            case "image/gif": return ".gif";
            case "image/webp": return ".webp";
            case "image/svg+xml": return ".svg";
            case "application/pdf": return ".pdf";
            case "application/json": return ".json";
            case "text/plain": return ".txt";
            case "text/html": return ".html";
            case "text/csv": return ".csv";
            case "application/zip": return ".zip";
            case "audio/mpeg": return ".mp3";
            case "video/mp4": return ".mp4";
            default: return "";
        }
    }
}
