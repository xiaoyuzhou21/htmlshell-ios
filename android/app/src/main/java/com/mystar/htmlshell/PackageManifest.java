/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The {@code .stardock} package format (1.6): a ZIP whose root holds
 * {@code manifest.json}. Fields:
 *
 * <pre>
 * {
 *   "formatVersion": 1,
 *   "name": "My App",            // required, shown on import/list
 *   "version": "1.2.0",
 *   "author": "someone",
 *   "description": "...",
 *   "icon": "icon.png",          // path inside the package
 *   "entry": "index.html",       // path inside the package
 *   "permissions": ["network", "lan", "storage", "camera",
 *                   "microphone", "location", "clipboard",
 *                   "downloads", "notifications"],
 *   "lan": {"supported": true, "required": false,
 *           "protocol": "stardock-lan/1"},
 *   "minAppVersion": "1.6",
 *   "themeColor": "#1b2a4a"
 * }
 * </pre>
 *
 * Permissions are default-deny: anything not declared is refused at
 * runtime (see MainActivity's pkgAllows gates). Unknown permission
 * names grant nothing and are kept in {@link #unknownPermissions} so
 * the import dialog can show them instead of silently dropping them.
 *
 * Pure Java on purpose (own tiny JSON reader, no org.json / Android
 * types) so the desktop-JVM tests can pin parsing and validation;
 * MainActivity/Importer do the file IO and dialogs.
 */
final class PackageManifest {

    static final String MANIFEST_NAME = "manifest.json";
    static final int SUPPORTED_FORMAT_VERSION = 1;

    static final String PERM_NETWORK = "network";
    static final String PERM_LAN = "lan";
    static final String PERM_STORAGE = "storage";
    static final String PERM_CAMERA = "camera";
    static final String PERM_MICROPHONE = "microphone";
    static final String PERM_LOCATION = "location";
    static final String PERM_CLIPBOARD = "clipboard";
    static final String PERM_DOWNLOADS = "downloads";
    static final String PERM_NOTIFICATIONS = "notifications";

    /** Every known permission, in dialog display order. */
    static final String[] ALL_PERMISSIONS = {
            PERM_NETWORK, PERM_LAN, PERM_STORAGE, PERM_CAMERA,
            PERM_MICROPHONE, PERM_LOCATION, PERM_CLIPBOARD,
            PERM_DOWNLOADS, PERM_NOTIFICATIONS,
    };

    /** Parse failure codes, mapped to strings by MainActivity. */
    static final String ERR_INVALID = "PKG_MANIFEST_INVALID";
    static final String ERR_FORMAT = "PKG_FORMAT_UNSUPPORTED";

    /** Unknown-permission caps: a 256KB manifest must not be
     *  able to force tens of thousands of confirm-dialog rows
     *  or bloat profiles.json (audit 5.6 / fuzz F7). */
    static final int MAX_UNKNOWN_PERMISSIONS = 32;
    static final int MAX_UNKNOWN_PERMISSION_CHARS = 48;

    int formatVersion = SUPPORTED_FORMAT_VERSION;
    String name;
    String version;
    String author;
    String description;
    /** Package-relative icon path, or null. */
    String icon;
    /** Package-relative entry html path, or null (auto-detect). */
    String entry;
    final Set<String> permissions = new LinkedHashSet<>();
    final List<String> unknownPermissions = new ArrayList<>();
    /** Unknown permissions dropped by the cap above (shown as
     *  "and N more" instead of silently vanishing). */
    int unknownPermissionsOverflow = 0;
    boolean lanSupported;
    boolean lanRequired;
    String lanProtocol;
    String minAppVersion;
    /** Normalized "#rrggbb", or null. */
    String themeColor;
    // provenance (share traceability, optional)
    String provAuthor, provSource, provSharedBy, provSharedAt, provSha256;

    private PackageManifest() {
    }

    static boolean isKnownPermission(String perm) {
        if (perm == null) return false;
        for (String known : ALL_PERMISSIONS) {
            if (known.equals(perm)) return true;
        }
        return false;
    }

    /** Declared permissions only; undeclared is denied by default.
     *  "lan" also counts as declared when lan.supported is true —
     *  the lan block is itself a declaration of LAN capability. */
    boolean hasPermission(String perm) {
        if (perm == null) return false;
        if (permissions.contains(perm)) return true;
        return PERM_LAN.equals(perm) && lanSupported;
    }

    /** 联机标记： the package can use LAN multiplayer. */
    boolean isLan() {
        return lanSupported || permissions.contains(PERM_LAN);
    }

    /** True when minAppVersion is set, parseable and newer than the
     *  running app version (import must then be refused). */
    boolean requiresNewerApp(String appVersion) {
        return minAppVersion != null
                && UpdateCheck.parseVersion(minAppVersion) != null
                && UpdateCheck.parseVersion(appVersion) != null
                && UpdateCheck.compareVersions(
                        minAppVersion, appVersion) > 0;
    }

    static boolean isPackageFileName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT)
                .endsWith(".stardock");
    }

    static boolean isArchiveFileName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".zip") || lower.endsWith(".stardock");
    }

    /**
     * Parse + validate manifest.json text. Throws
     * IllegalArgumentException with ERR_INVALID / ERR_FORMAT as the
     * message; never returns a half-valid manifest.
     */
    static PackageManifest parse(String json) {
        Object root;
        try {
            root = new JsonReader(json).readValue();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(ERR_INVALID);
        }
        if (!(root instanceof java.util.Map)) {
            throw new IllegalArgumentException(ERR_INVALID);
        }
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> map =
                (java.util.Map<String, Object>) root;
        PackageManifest m = new PackageManifest();

        Object fv = map.get("formatVersion");
        if (fv instanceof Number) {
            double fvValue = ((Number) fv).doubleValue();
            if (fvValue != Math.floor(fvValue)
                    || Double.isInfinite(fvValue)) {
                // 1.9 is not format 1; never truncate into trust.
                throw new IllegalArgumentException(ERR_INVALID);
            }
            m.formatVersion = (int) fvValue;
            if (m.formatVersion != SUPPORTED_FORMAT_VERSION) {
                throw new IllegalArgumentException(ERR_FORMAT);
            }
        } else {
            throw new IllegalArgumentException(ERR_INVALID);
        }

        m.name = cleanText(map.get("name"), 80);
        if (m.name == null) {
            throw new IllegalArgumentException(ERR_INVALID);
        }
        m.version = cleanText(map.get("version"), 40);
        m.author = cleanText(map.get("author"), 80);
        m.description = cleanText(map.get("description"), 500, true);
        m.icon = cleanPath(map.get("icon"));
        m.entry = cleanPath(map.get("entry"));
        m.minAppVersion = cleanText(map.get("minAppVersion"), 40);
        if (m.minAppVersion != null
                && UpdateCheck.parseVersion(m.minAppVersion) == null) {
            m.minAppVersion = null; // unparseable: ignore, never guess
        }
        m.themeColor = normalizeThemeColor(
                cleanText(map.get("themeColor"), 16));

        Object perms = map.get("permissions");
        if (perms != null) {
            if (!(perms instanceof List)) {
                throw new IllegalArgumentException(ERR_INVALID);
            }
            Set<String> seenUnknown = new java.util.HashSet<>();
            for (Object item : (List<?>) perms) {
                if (!(item instanceof String)) continue;
                String perm = ((String) item).trim()
                        .toLowerCase(Locale.ROOT);
                if (perm.isEmpty()) continue;
                if (isKnownPermission(perm)) {
                    m.permissions.add(perm);
                } else if (seenUnknown.add(perm)) {
                    if (perm.length()
                            > MAX_UNKNOWN_PERMISSION_CHARS) {
                        perm = perm.substring(0,
                                MAX_UNKNOWN_PERMISSION_CHARS);
                    }
                    if (m.unknownPermissions.size()
                            < MAX_UNKNOWN_PERMISSIONS) {
                        if (!m.unknownPermissions.contains(perm)) {
                            m.unknownPermissions.add(perm);
                        }
                    } else {
                        m.unknownPermissionsOverflow++;
                    }
                }
            }
        }

        Object lan = map.get("lan");
        if (lan instanceof java.util.Map) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> lanMap =
                    (java.util.Map<String, Object>) lan;
            m.lanSupported = Boolean.TRUE.equals(
                    lanMap.get("supported"));
            m.lanRequired = Boolean.TRUE.equals(
                    lanMap.get("required"));
            m.lanProtocol = cleanText(lanMap.get("protocol"), 80);
            if (m.lanRequired) m.lanSupported = true;
        }
        Object prov = map.get("provenance");
        if (prov instanceof java.util.Map) {
            java.util.Map<?,?> pm=(java.util.Map<?,?>)prov;
            m.provAuthor=cleanText(pm.get("author"),80);
            m.provSource=cleanText(pm.get("source"),80);
            m.provSharedBy=cleanText(pm.get("sharedBy"),80);
            m.provSharedAt=cleanText(pm.get("sharedAt"),40);
            m.provSha256=cleanText(pm.get("packageSha256"),64);
        }
        return m;
    }

    /** Normalized JSON for profiles.json storage; parse(toJson())
     *  round-trips every field above. */
    String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"formatVersion\":").append(formatVersion);
        appendField(sb, "name", name);
        appendField(sb, "version", version);
        appendField(sb, "author", author);
        appendField(sb, "description", description);
        appendField(sb, "icon", icon);
        appendField(sb, "entry", entry);
        sb.append(",\"permissions\":[");
        boolean first = true;
        for (String perm : ALL_PERMISSIONS) {
            if (!permissions.contains(perm)) continue;
            if (!first) sb.append(',');
            sb.append(quote(perm));
            first = false;
        }
        for (String perm : unknownPermissions) {
            if (!first) sb.append(',');
            sb.append(quote(perm));
            first = false;
        }
        sb.append(']');
        sb.append(",\"lan\":{\"supported\":").append(lanSupported)
                .append(",\"required\":").append(lanRequired);
        if (lanProtocol != null) {
            sb.append(",\"protocol\":").append(quote(lanProtocol));
        }
        sb.append('}');
        appendField(sb, "minAppVersion", minAppVersion);
        appendField(sb, "themeColor", themeColor);
        sb.append('}');
        return sb.toString();
    }

    private static void appendField(StringBuilder sb, String key,
                                    String value) {
        if (value == null) return;
        sb.append(',').append(quote(key)).append(':')
                .append(quote(value));
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder();
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(
                                Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /** Trimmed, length-capped string field; null when absent/blank.
     *  Control / bidi-override characters are stripped so a package
     *  name cannot spoof the confirmation dialog, and truncation
     *  never splits a surrogate pair. */
    private static String cleanText(Object value, int maxLength) {
        return cleanText(value, maxLength, false);
    }

    private static String cleanText(Object value, int maxLength,
                                    boolean allowNewline) {
        if (!(value instanceof String)) return null;
        String raw = (String) value;
        StringBuilder sb = new StringBuilder(
                Math.min(raw.length(), maxLength + 16));
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (allowNewline && c == '\n') {
                sb.append(c);
                continue;
            }
            if (c < 0x20 || c == 0x7F
                    || (c >= 0x202A && c <= 0x202E)
                    || (c >= 0x2066 && c <= 0x2069)
                    || c == 0xFEFF) {
                continue;
            }
            sb.append(c);
            if (sb.length() > maxLength + 1) break;
        }
        String s = sb.toString().trim();
        if (s.isEmpty()) return null;
        if (s.length() > maxLength) {
            s = s.substring(0, maxLength);
            if (Character.isHighSurrogate(s.charAt(s.length() - 1))) {
                s = s.substring(0, s.length() - 1);
            }
            s = s.trim();
        }
        return s.isEmpty() ? null : s;
    }

    /** Package-relative path or null: absolute paths, drive letters,
     *  NUL and ".." segments are rejected (same rule as Importer). */
    private static String cleanPath(Object value) {
        String s = cleanText(value, 300);
        if (s == null) return null;
        s = s.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        if (s.isEmpty() || s.startsWith("/") || s.indexOf('\0') >= 0) {
            return null;
        }
        if (s.length() >= 2 && s.charAt(1) == ':'
                && Character.isLetter(s.charAt(0))) {
            return null;
        }
        for (String seg : s.split("/")) {
            if (seg.equals("..")) return null;
        }
        return s;
    }

    /** "#rgb" / "#rrggbb" -> "#rrggbb" lowercase, else null. */
    static String normalizeThemeColor(String color) {
        if (color == null) return null;
        String s = color.trim().toLowerCase(Locale.ROOT);
        if (!s.startsWith("#")) return null;
        String hex = s.substring(1);
        if (hex.length() == 3) {
            StringBuilder sb = new StringBuilder("#");
            for (int i = 0; i < 3; i++) {
                char c = hex.charAt(i);
                if (!isHex(c)) return null;
                sb.append(c).append(c);
            }
            return sb.toString();
        }
        if (hex.length() == 6) {
            for (int i = 0; i < 6; i++) {
                if (!isHex(hex.charAt(i))) return null;
            }
            return s;
        }
        return null;
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
    }

    /**
     * Minimal JSON reader (objects, arrays, strings with escapes,
     * numbers, booleans, null) — just enough for manifest.json,
     * with depth/size sanity so a hostile manifest cannot blow the
     * stack. Values map to Map/List/String/Double/Boolean/null.
     */
    private static final class JsonReader {
        private final String text;
        private int pos;

        JsonReader(String text) {
            if (text == null || text.length() > 1024 * 1024) {
                throw new IllegalArgumentException("size");
            }
            this.text = text;
        }

        Object readValue() {
            Object value = readValue(0);
            skipWhitespace();
            if (pos != text.length()) {
                throw new IllegalArgumentException("trailing");
            }
            return value;
        }

        private Object readValue(int depth) {
            if (depth > 32) {
                throw new IllegalArgumentException("depth");
            }
            skipWhitespace();
            if (pos >= text.length()) {
                throw new IllegalArgumentException("eof");
            }
            char c = text.charAt(pos);
            switch (c) {
                case '{': return readObject(depth);
                case '[': return readArray(depth);
                case '"': return readString();
                case 't': expect("true"); return Boolean.TRUE;
                case 'f': expect("false"); return Boolean.FALSE;
                case 'n': expect("null"); return null;
                default: return readNumber();
            }
        }

        private java.util.Map<String, Object> readObject(int depth) {
            java.util.Map<String, Object> map =
                    new java.util.LinkedHashMap<>();
            pos++; // {
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                String key = readString();
                skipWhitespace();
                if (!peek(':')) {
                    throw new IllegalArgumentException("colon");
                }
                pos++;
                map.put(key, readValue(depth + 1));
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek('}')) {
                    pos++;
                    return map;
                }
                throw new IllegalArgumentException("object");
            }
        }

        private List<Object> readArray(int depth) {
            List<Object> list = new ArrayList<>();
            pos++; // [
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(readValue(depth + 1));
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek(']')) {
                    pos++;
                    return list;
                }
                throw new IllegalArgumentException("array");
            }
        }

        private String readString() {
            if (!peek('"')) {
                throw new IllegalArgumentException("string");
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= text.length()) break;
                    char esc = text.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > text.length()) {
                                throw new IllegalArgumentException(
                                        "unicode");
                            }
                            sb.append((char) Integer.parseInt(
                                    text.substring(pos, pos + 4), 16));
                            pos += 4;
                            break;
                        default:
                            throw new IllegalArgumentException(
                                    "escape");
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("unterminated");
        }

        private Double readNumber() {
            int start = pos;
            while (pos < text.length()
                    && "-+0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) {
                throw new IllegalArgumentException("value");
            }
            try {
                return Double.valueOf(text.substring(start, pos));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("number");
            }
        }

        private void expect(String literal) {
            if (!text.startsWith(literal, pos)) {
                throw new IllegalArgumentException("literal");
            }
            pos += literal.length();
        }

        private boolean peek(char c) {
            return pos < text.length() && text.charAt(pos) == c;
        }

        private void skipWhitespace() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}
