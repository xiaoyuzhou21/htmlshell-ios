/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-logic helpers for 1.6.1 quick import + multiple LAN
 * connection methods: {@code stardock://} deep links, shared-text
 * classification and the connection-method fallback order.
 *
 * Deep links (all of them only ever open a confirmation dialog in
 * MainActivity — nothing is imported or joined silently; the one
 * exception is open, which only navigates to an existing local
 * profile, e.g. from a pinned home-screen shortcut):
 *   stardock://open?profile=<profile-id>
 *   stardock://import?url=https%3A%2F%2Fexample.com%2Fapp.stardock
 *   stardock://join?host=192.168.1.5&port=54321&code=1234&room=Name
 *     &s=<base64url 16B>   (v2 pairing-QR secret, auth=qr: the
 *     secret is mixed into the ECDH key derivation, so scanning
 *     the host's QR code verifies the encrypted channel; a
 *     malformed s is rejected outright, never silently dropped
 *     to an unverified join)
 *   stardock://join?addr=192.168.1.5%3A54321&code=1234
 *   stardock://lan?method=scan|nsd|manual|hotspot|usb
 *   stardock://paste   stardock://file   stardock://scan
 *
 * No Android dependency, so this class is unit-tested on the
 * desktop JVM (tests/QuickConnectTest.java).
 */
final class QuickConnect {

    // ---- LAN connection methods (panel selector, remembered) ----
    static final String METHOD_NSD = "nsd";
    static final String METHOD_SCAN = "scan";
    static final String METHOD_MANUAL = "manual";
    static final String METHOD_HOTSPOT = "hotspot";
    static final String METHOD_USB = "usb";

    /** Selector order; also the failure-recommendation order. */
    static final String[] METHODS = {
            METHOD_NSD, METHOD_SCAN, METHOD_MANUAL,
            METHOD_HOTSPOT, METHOD_USB};

    // ---- shared-text kinds ----
    static final int TEXT_EMPTY = 0;
    static final int TEXT_URL = 1;
    static final int TEXT_HTML = 2;
    static final int TEXT_DEEP_LINK = 3;
    static final int TEXT_PLAIN = 4;

    // ---- incoming-file kinds ----
    static final int FILE_UNKNOWN = 0;
    static final int FILE_HTML = 1;
    static final int FILE_ARCHIVE = 2;
    /** Archive whose display name/MIME is opaque: sniff ZIP magic
     *  after staging instead of trusting the sender's label. */
    static final int FILE_SNIFF = 3;

    /** Incoming text/link caps (audit 8.1): shared text and deep
     *  links are untrusted and handled on the main thread, so
     *  classification/parsing never scan unbounded input. HTML
     *  shares larger than this still import via paste/file; the
     *  classifier only needs a bounded prefix to decide. */
    static final int MAX_CLASSIFY_CHARS = 64 * 1024;
    static final int MAX_DEEP_LINK_CHARS = 8 * 1024;
    static final int MAX_URL_CHARS = 2048;
    static final int MAX_ROOM_CHARS = 64;
    static final int MAX_HOST_CHARS = 255;
    static final int MAX_QUERY_PAIRS = 32;
    /** Profile ids are "default" or a 32-char hex UUID (Profiles);
     *  64 leaves headroom while keeping open links bounded. */
    static final int MAX_PROFILE_ID_CHARS = 64;

    private QuickConnect() {
    }

    /** A parsed stardock:// deep link (or pasted pairing text). */
    static final class DeepLink {
        /** open | import | join | lan | paste | file | scan */
        String kind = "";
        /** Target profile id for kind=open, "" otherwise. */
        String profileId = "";
        String url = "";
        String host = "";
        int port = 0;
        String code = "";
        String room = "";
        String method = "";
        /** v2 pairing-QR secret (base64url 16B), "" when the
         *  link carries none (manual-code join, unverified). */
        String secret = "";
    }

    static boolean isValidMethod(String method) {
        if (method == null) return false;
        for (String m : METHODS) {
            if (m.equals(method)) return true;
        }
        return false;
    }

    /** Stored/last-used method, falling back to NSD discovery. */
    static String normalizeMethod(String method) {
        return isValidMethod(method) ? method : METHOD_NSD;
    }

    /**
     * The method to recommend after {@code method} failed: the next
     * one in selector order, wrapping from USB/file back to NSD.
     * A wrong pairing code is most often a typing error, so from
     * manual entry it recommends scanning/pasting the pairing link
     * (which carries the code) instead of the hotspot detour.
     */
    static String recommendedAfterFailure(String method,
                                          String errorCode) {
        String current = normalizeMethod(method);
        if ("bad_code".equals(errorCode)
                && METHOD_MANUAL.equals(current)) {
            return METHOD_SCAN;
        }
        for (int i = 0; i < METHODS.length; i++) {
            if (METHODS[i].equals(current)) {
                return METHODS[(i + 1) % METHODS.length];
            }
        }
        return METHOD_NSD;
    }

    /**
     * Strip trailing temp/duplicate suffixes senders (notably
     * WeChat "open with other app") append: "site.zip.1",
     * "page.html.tmp", "app.stardock.part". Only suffixes after a
     * real extension are removed, repeatedly, so "archive.1"
     * (no inner extension) is left alone.
     */
    static String stripTempSuffix(String lowerName) {
        if (lowerName == null) return "";
        String s = lowerName.trim();
        while (true) {
            int dot = s.lastIndexOf('.');
            if (dot <= 0) return s;
            String tail = s.substring(dot + 1);
            boolean temp = tail.equals("tmp") || tail.equals("part")
                    || tail.equals("download")
                    || tail.equals("crdownload")
                    || (tail.length() <= 3 && !tail.isEmpty()
                            && tail.chars().allMatch(
                                    c -> c >= '0' && c <= '9'));
            if (!temp) return s;
            String inner = s.substring(0, dot);
            // Only strip when what remains still has an
            // extension of its own ("site.zip.1" -> "site.zip",
            // but "12345.1" stays "12345.1").
            if (inner.lastIndexOf('.') <= 0) return s;
            s = inner;
        }
    }

    /** True for names the existing import pipeline accepts. */
    static boolean isImportableFileName(String name) {
        if (name == null) return false;
        String lower = stripTempSuffix(
                name.toLowerCase(Locale.ROOT));
        return lower.endsWith(".html") || lower.endsWith(".htm")
                || lower.endsWith(".zip")
                || lower.endsWith(".stardock");
    }

    /**
     * True when the name says ".stardock" anywhere a sender may
     * have mangled it ("app.stardock.1", "app.stardock.txt"):
     * such a file must carry a manifest or be refused, never
     * silently imported as a plain ZIP. Skill packages excluded.
     */
    static boolean isStardockFileName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        int at = lower.indexOf(".stardock");
        if (at < 0) return false;
        String rest = lower.substring(at + ".stardock".length());
        return !rest.startsWith("-skill");
    }

    /**
     * Classify an incoming file by display name first, then MIME.
     * Senders often label a .stardock as application/octet-stream
     * (or give it an opaque display name); those come back as
     * FILE_SNIFF so the staged bytes decide (ZIP magic + manifest
     * peek), and the package confirmation dialog still gates the
     * actual import.
     */
    static int fileKind(String name, String mimeType) {
        String lower = stripTempSuffix(name == null ? ""
                : name.toLowerCase(Locale.ROOT));
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            return FILE_HTML;
        }
        if (lower.endsWith(".zip") || lower.endsWith(".stardock")) {
            return FILE_ARCHIVE;
        }
        String mime = mimeType == null ? ""
                : mimeType.toLowerCase(Locale.ROOT);
        int semi = mime.indexOf(';');
        if (semi >= 0) mime = mime.substring(0, semi).trim();
        if (mime.equals("text/html")) return FILE_HTML;
        if (mime.equals("application/zip")
                || mime.equals("application/x-zip-compressed")
                || mime.equals("application/x-zip")
                || mime.equals("application/x-compressed")
                || mime.equals("multipart/x-zip")) {
            return FILE_ARCHIVE;
        }
        if (mime.equals("application/octet-stream")
                || mime.equals("*/*") || mime.isEmpty()
                // WeChat and friends label an extensionless or
                // renamed HTML/ZIP as text/plain; the staged
                // bytes (sniffContentKind) decide, and anything
                // that is neither ZIP nor HTML is refused there.
                || mime.equals("text/plain")) {
            // …unless the name clearly says it is something else
            // (a photo mislabelled octet-stream stays refused).
            String[] refused = {".png", ".jpg", ".jpeg", ".gif",
                    ".webp", ".mp4", ".mov", ".mp3", ".wav", ".pdf",
                    ".apk", ".doc", ".docx", ".xls", ".xlsx",
                    ".ppt", ".pptx", ".rar", ".7z"};
            for (String ext : refused) {
                if (lower.endsWith(ext)) return FILE_UNKNOWN;
            }
            return FILE_SNIFF;
        }
        return FILE_UNKNOWN;
    }

    /**
     * Content sniff for a staged file whose name/MIME could not
     * be trusted (WeChat temp names, lost extensions,
     * octet-stream): ZIP magic (local header, empty-archive and
     * spanned variants) -> FILE_ARCHIVE, after which the caller
     * peeks manifest.json and the package dialog gates the
     * import; HTML-looking text (BOM/whitespace, then a tag, no
     * NUL bytes) -> FILE_HTML; anything else FILE_UNKNOWN so the
     * caller refuses instead of importing binary as a page.
     * {@code head} is the first bytes of the file (8KB is plenty).
     */
    static int sniffContentKind(byte[] head, int length) {
        if (head == null || length <= 0) return FILE_UNKNOWN;
        int n = Math.min(length, head.length);
        if (n >= 4 && head[0] == 'P' && head[1] == 'K'
                && ((head[2] == 3 && head[3] == 4)
                        || (head[2] == 5 && head[3] == 6)
                        || (head[2] == 7 && head[3] == 8))) {
            return FILE_ARCHIVE;
        }
        int i = 0;
        // UTF-8 BOM.
        if (n >= 3 && (head[0] & 0xFF) == 0xEF
                && (head[1] & 0xFF) == 0xBB
                && (head[2] & 0xFF) == 0xBF) {
            i = 3;
        }
        while (i < n && (head[i] == ' ' || head[i] == '\t'
                || head[i] == '\r' || head[i] == '\n'
                || head[i] == '\f')) {
            i++;
        }
        if (i >= n || head[i] != '<' || i + 1 >= n) {
            return FILE_UNKNOWN;
        }
        byte next = head[i + 1];
        boolean tagStart = next == '!' || next == '?'
                || (next >= 'a' && next <= 'z')
                || (next >= 'A' && next <= 'Z');
        if (!tagStart) return FILE_UNKNOWN;
        boolean closed = false;
        for (int j = i; j < n; j++) {
            if (head[j] == 0) return FILE_UNKNOWN;
            if (head[j] == '>') closed = true;
        }
        return closed ? FILE_HTML : FILE_UNKNOWN;
    }

    /**
     * Suggested new-profile name for an incoming file: display
     * name minus temp suffixes and its final extension
     * ("我的站点.zip.1" -> "我的站点"), path stripped, capped.
     * Empty string when nothing usable remains.
     */
    static String suggestedProfileName(String fileName) {
        if (fileName == null) return "";
        String s = fileName.trim();
        int slash = Math.max(s.lastIndexOf('/'),
                s.lastIndexOf('\\'));
        if (slash >= 0) s = s.substring(slash + 1);
        // Strip temp suffixes case-insensitively by length.
        String stripped = stripTempSuffix(
                s.toLowerCase(Locale.ROOT));
        if (stripped.length() < s.length()) {
            s = s.substring(0, stripped.length());
        }
        int dot = s.lastIndexOf('.');
        if (dot > 0) s = s.substring(0, dot);
        s = s.trim();
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return s;
    }

    /** First http(s) URL in shared text, or null. Trailing prose
     *  punctuation (including CJK brackets) is trimmed. */
    static String firstHttpUrl(String text) {
        if (text == null) return null;
        if (text.length() > MAX_CLASSIFY_CHARS) {
            text = text.substring(0, MAX_CLASSIFY_CHARS);
        }
        String lower = text.toLowerCase(Locale.ROOT);
        int at = lower.indexOf("http://");
        int ats = lower.indexOf("https://");
        if (at < 0 || (ats >= 0 && ats < at)) at = ats;
        if (at < 0) return null;
        int end = at;
        while (end < text.length()
                && !Character.isWhitespace(text.charAt(end))
                && text.charAt(end) != '"'
                && text.charAt(end) != '\''
                && text.charAt(end) != '<'
                && text.charAt(end) != '>') {
            end++;
        }
        String url = text.substring(at, end);
        while (!url.isEmpty()) {
            char c = url.charAt(url.length() - 1);
            if (".,;:!?)]}\u3002\uff0c\uff1b\uff1a\uff01\uff1f"
                    .indexOf(c) >= 0) {
                url = url.substring(0, url.length() - 1);
            } else {
                break;
            }
        }
        if (url.length() > MAX_URL_CHARS) return null;
        // Require something after the scheme + host-ish text.
        int schemeEnd = url.indexOf("://");
        return schemeEnd >= 0 && url.length() > schemeEnd + 3
                ? url : null;
    }

    static int classifySharedText(String text) {
        if (text == null || text.trim().isEmpty()) return TEXT_EMPTY;
        String trimmed = text.trim();
        // Decide on a bounded prefix; the full text is only used
        // after the user confirms an HTML import.
        String probe = trimmed.length() > MAX_CLASSIFY_CHARS
                ? trimmed.substring(0, MAX_CLASSIFY_CHARS) : trimmed;
        if (trimmed.toLowerCase(Locale.ROOT)
                .startsWith("stardock://")) {
            return TEXT_DEEP_LINK;
        }
        // HTML wins over a URL mentioned inside the markup: a shared
        // page that links somewhere is still a page to import.
        if (looksLikeHtml(probe)) return TEXT_HTML;
        if (firstHttpUrl(probe) != null) return TEXT_URL;
        return TEXT_PLAIN;
    }

    static boolean looksLikeHtml(String text) {
        if (text == null) return false;
        String probe = text.length() > MAX_CLASSIFY_CHARS
                ? text.substring(0, MAX_CLASSIFY_CHARS) : text;
        String lower = probe.toLowerCase(Locale.ROOT);
        if (lower.contains("<!doctype html")
                || lower.contains("<html")) {
            return true;
        }
        // Any real tag (<h1>, </div>, <br/>…): linear scan, no
        // regex backtracking on hostile tag-free text. The import
        // still asks first, so erring towards HTML is safe.
        for (int i = 0; i + 2 < lower.length(); i++) {
            if (lower.charAt(i) != '<') continue;
            int j = i + 1;
            if (lower.charAt(j) == '/') j++;
            if (j >= lower.length()
                    || lower.charAt(j) < 'a'
                    || lower.charAt(j) > 'z') {
                continue;
            }
            while (j < lower.length()) {
                char c = lower.charAt(j);
                if ((c >= 'a' && c <= 'z')
                        || (c >= '0' && c <= '9')) {
                    j++;
                } else {
                    break;
                }
            }
            // Tag name must end at whitespace, '/' or '>' and the
            // tag must close reasonably soon.
            if (j < lower.length()) {
                char c = lower.charAt(j);
                if (c == '>' || c == '/'
                        || Character.isWhitespace(c)) {
                    int close = lower.indexOf('>', j);
                    if (close >= 0 && close - i <= 1024) return true;
                }
            }
        }
        return false;
    }

    /**
     * Parse a stardock:// deep link. Returns null when the link is
     * malformed or asks for something unsupported/unsafe (e.g. an
     * import URL that is not http/https, a join without a valid
     * 4-digit code). Callers must still confirm with the user.
     */
    static DeepLink parseDeepLink(String raw) {
        if (raw == null || raw.length() > MAX_DEEP_LINK_CHARS) {
            return null;
        }
        String s = raw.trim();
        // A pasted/shared link may carry trailing prose; the link
        // itself ends at the first whitespace.
        int ws = indexOfWhitespace(s);
        if (ws >= 0) s = s.substring(0, ws);
        if (!s.toLowerCase(Locale.ROOT).startsWith("stardock://")) {
            return null;
        }
        String rest = s.substring("stardock://".length());
        String query = "";
        int q = rest.indexOf('?');
        if (q >= 0) {
            query = rest.substring(q + 1);
            rest = rest.substring(0, q);
        }
        int hash = rest.indexOf('#');
        if (hash >= 0) rest = rest.substring(0, hash);
        // Action is the authority or the first path segment:
        // stardock://join?... and stardock:///join?... both work.
        while (rest.startsWith("/")) rest = rest.substring(1);
        int slash = rest.indexOf('/');
        String action = (slash >= 0 ? rest.substring(0, slash) : rest)
                .toLowerCase(Locale.ROOT);
        Map<String, String> params = parseQuery(query);

        DeepLink link = new DeepLink();
        switch (action) {
            case "open": {
                // Home-screen shortcut straight to a profile. The
                // id is taken verbatim (no trimming) and strictly
                // validated, so a crafted link cannot smuggle path
                // separators, whitespace or a second parameter
                // into the profile lookup.
                String profileId = params.get("profile");
                if (!isValidProfileId(profileId)) return null;
                link.kind = "open";
                link.profileId = profileId;
                return link;
            }
            case "import": {
                String url = params.get("url");
                if (url == null) url = params.get("u");
                url = url == null ? "" : url.trim();
                if (url.length() > MAX_URL_CHARS) return null;
                String lower = url.toLowerCase(Locale.ROOT);
                if (!lower.startsWith("http://")
                        && !lower.startsWith("https://")) {
                    return null;
                }
                link.kind = "import";
                link.url = url;
                return link;
            }
            case "join": {
                String host = trimOrEmpty(params.get("host"));
                String portStr = trimOrEmpty(params.get("port"));
                String addr = trimOrEmpty(params.get("addr"));
                if ((host.isEmpty() || portStr.isEmpty())
                        && !addr.isEmpty()) {
                    String[] hp = LanProtocol.parseHostPort(addr);
                    if (hp == null) return null;
                    host = hp[0];
                    portStr = hp[1];
                }
                int port;
                try {
                    port = Integer.parseInt(portStr);
                } catch (NumberFormatException e) {
                    return null;
                }
                String code = trimOrEmpty(params.get("code"));
                if (host.isEmpty() || host.length() > MAX_HOST_CHARS
                        || port < 1 || port > 65535
                        || !LanProtocol.isValidCode(code)
                        || !isValidHostChars(host)) {
                    return null;
                }
                String secret = trimOrEmpty(params.get("s"));
                if (!secret.isEmpty()
                        && LanProtocol.decodeSecret(secret) == null) {
                    return null; // malformed s: never downgrade
                }
                link.kind = "join";
                link.host = host;
                link.port = port;
                link.code = code;
                link.secret = secret;
                String room = trimOrEmpty(params.get("room"));
                link.room = room.length() > MAX_ROOM_CHARS
                        ? room.substring(0, MAX_ROOM_CHARS) : room;
                return link;
            }
            case "lan":
            case "connect": {
                link.kind = "lan";
                String method = trimOrEmpty(params.get("method"));
                link.method = isValidMethod(method) ? method : "";
                return link;
            }
            case "paste":
            case "file":
            case "scan": {
                link.kind = action;
                return link;
            }
            default:
                return null;
        }
    }

    /**
     * Parse pasted pairing text: either a stardock://join link or
     * a bare "192.168.1.5:54321 1234" pair (what the host panel
     * shows). Returns null when neither parses.
     */
    static DeepLink parsePairingText(String raw) {
        if (raw == null || raw.length() > MAX_DEEP_LINK_CHARS) {
            return null;
        }
        String s = raw.trim();
        if (s.toLowerCase(Locale.ROOT).startsWith("stardock://")) {
            DeepLink link = parseDeepLink(s);
            return link != null && "join".equals(link.kind)
                    ? link : null;
        }
        String[] tokens = s.split("\\s+");
        if (tokens.length < 2) return null;
        String[] hp = LanProtocol.parseHostPort(tokens[0]);
        String code = tokens[1].trim();
        if (code.toLowerCase(Locale.ROOT).startsWith("code=")) {
            code = code.substring("code=".length());
        }
        if (hp == null || !LanProtocol.isValidCode(code)) return null;
        DeepLink link = new DeepLink();
        link.kind = "join";
        link.host = hp[0];
        link.port = Integer.parseInt(hp[1]);
        link.code = code;
        return link;
    }

    /**
     * Strict profile-id shape for stardock://open links and
     * home-screen shortcuts: 1–64 chars of [A-Za-z0-9_-] only.
     * Real ids are "default" or 32-char hex; anything with path
     * separators, dots, whitespace, controls or query syntax is
     * refused outright instead of being sanitized into a
     * different profile.
     */
    static boolean isValidProfileId(String profileId) {
        if (profileId == null || profileId.isEmpty()
                || profileId.length() > MAX_PROFILE_ID_CHARS) {
            return false;
        }
        for (int i = 0; i < profileId.length(); i++) {
            char c = profileId.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    /** Deep link a pinned home-screen shortcut points at, or
     *  null when the id could never parse back. */
    static String buildOpenLink(String profileId) {
        if (!isValidProfileId(profileId)) return null;
        return "stardock://open?profile=" + encode(profileId);
    }

    /** Pairing link the host can copy/share (or turn into a QR
     *  code with any external tool; scanning it with the system
     *  camera opens StarDock via the stardock:// intent filter). */
    static String buildJoinLink(String host, int port, String code,
                                String room) {
        return buildJoinLink(host, port, code, room, null);
    }

    /** Pairing link with the v2 QR secret (s=...). Whoever holds
     *  the link can join as QR-verified, so the UI labels it as a
     *  credential, not a plain address. */
    static String buildJoinLink(String host, int port, String code,
                                String room, String secret) {
        StringBuilder sb = new StringBuilder("stardock://join?host=");
        sb.append(encode(host == null ? "" : host));
        sb.append("&port=").append(port);
        sb.append("&code=").append(encode(code == null ? "" : code));
        if (room != null && !room.trim().isEmpty()) {
            sb.append("&room=").append(encode(room.trim()));
        }
        if (secret != null && !secret.isEmpty()) {
            sb.append("&s=").append(encode(secret));
        }
        return sb.toString();
    }

    private static int indexOfWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        return -1;
    }

    private static String trimOrEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    /** Host from a deep link: hostname / IPv4 / IPv6 literal
     *  characters only, no controls, spaces or separators that
     *  could smuggle UI text or a second authority. */
    private static boolean isValidHostChars(String host) {
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_'
                    || c == ':' || c == '[' || c == ']'
                    || c == '%';
            if (!ok) return false;
        }
        return true;
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> out = new HashMap<>();
        if (query == null || query.isEmpty()) return out;
        int pairs = 0;
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            if (++pairs > MAX_QUERY_PAIRS) break;
            if (pair.length() > MAX_URL_CHARS + 64) continue;
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            out.put(decode(key).toLowerCase(Locale.ROOT),
                    decode(value));
        }
        return out;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException
                | IllegalArgumentException e) {
            return s;
        }
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8")
                    .replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }
}
