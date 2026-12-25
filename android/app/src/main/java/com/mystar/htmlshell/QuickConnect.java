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
 * MainActivity — nothing is imported or joined silently):
 *   stardock://import?url=https%3A%2F%2Fexample.com%2Fapp.stardock
 *   stardock://join?host=192.168.1.5&port=54321&code=1234&room=Name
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

    private QuickConnect() {
    }

    /** A parsed stardock:// deep link (or pasted pairing text). */
    static final class DeepLink {
        /** import | join | lan | paste | file | scan */
        String kind = "";
        String url = "";
        String host = "";
        int port = 0;
        String code = "";
        String room = "";
        String method = "";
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

    /** True for names the existing import pipeline accepts. */
    static boolean isImportableFileName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".html") || lower.endsWith(".htm")
                || lower.endsWith(".zip")
                || lower.endsWith(".stardock");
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
        String lower = name == null ? ""
                : name.toLowerCase(Locale.ROOT);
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
                || mime.equals("application/x-zip")) {
            return FILE_ARCHIVE;
        }
        if (mime.equals("application/octet-stream")
                || mime.equals("*/*") || mime.isEmpty()) {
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

    /** First http(s) URL in shared text, or null. Trailing prose
     *  punctuation (including CJK brackets) is trimmed. */
    static String firstHttpUrl(String text) {
        if (text == null) return null;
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
        // Require something after the scheme + host-ish text.
        int schemeEnd = url.indexOf("://");
        return schemeEnd >= 0 && url.length() > schemeEnd + 3
                ? url : null;
    }

    static int classifySharedText(String text) {
        if (text == null || text.trim().isEmpty()) return TEXT_EMPTY;
        String trimmed = text.trim();
        if (trimmed.toLowerCase(Locale.ROOT)
                .startsWith("stardock://")) {
            return TEXT_DEEP_LINK;
        }
        // HTML wins over a URL mentioned inside the markup: a shared
        // page that links somewhere is still a page to import.
        if (looksLikeHtml(trimmed)) return TEXT_HTML;
        if (firstHttpUrl(trimmed) != null) return TEXT_URL;
        return TEXT_PLAIN;
    }

    static boolean looksLikeHtml(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("<!doctype html")
                || lower.contains("<html")) {
            return true;
        }
        // Any real tag (<h1>, </div>, <br/>…): the import still
        // asks first, so erring towards HTML here is safe.
        return lower.matches("(?s).*</?[a-z][a-z0-9]*"
                + "(\\s[^>]*)?/?>.*");
    }

    /**
     * Parse a stardock:// deep link. Returns null when the link is
     * malformed or asks for something unsupported/unsafe (e.g. an
     * import URL that is not http/https, a join without a valid
     * 4-digit code). Callers must still confirm with the user.
     */
    static DeepLink parseDeepLink(String raw) {
        if (raw == null) return null;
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
            case "import": {
                String url = params.get("url");
                if (url == null) url = params.get("u");
                url = url == null ? "" : url.trim();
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
                if (host.isEmpty() || port < 1 || port > 65535
                        || !LanProtocol.isValidCode(code)
                        || host.indexOf(' ') >= 0
                        || host.indexOf('/') >= 0) {
                    return null;
                }
                link.kind = "join";
                link.host = host;
                link.port = port;
                link.code = code;
                link.room = trimOrEmpty(params.get("room"));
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
        if (raw == null) return null;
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

    /** Pairing link the host can copy/share (or turn into a QR
     *  code with any external tool; scanning it with the system
     *  camera opens StarDock via the stardock:// intent filter). */
    static String buildJoinLink(String host, int port, String code,
                                String room) {
        StringBuilder sb = new StringBuilder("stardock://join?host=");
        sb.append(encode(host == null ? "" : host));
        sb.append("&port=").append(port);
        sb.append("&code=").append(encode(code == null ? "" : code));
        if (room != null && !room.trim().isEmpty()) {
            sb.append("&room=").append(encode(room.trim()));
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

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> out = new HashMap<>();
        if (query == null || query.isEmpty()) return out;
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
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
