package com.mystar.htmlshell;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-logic core of the 1.6 DevPush receiver (电脑推送接收),
 * protocol v1 shared with desktop/iOS (see devpush-protocol.md):
 *
 *   Channel A (LAN TCP): phone advertises NSD _stardock-dev._tcp,
 *   desktop connects and sends one JSON header line; the phone
 *   confirms with the user BEFORE reading any file body, replies
 *   accept/reject, then receives exactly `size` bytes, verifies
 *   sha256 and replies done ok/error. hot:true skips the
 *   confirmation only for a prior per sender+project auto-sync
 *   grant that also presents its pairing token (below).
 *
 *   Pairing token + pair-auth-v2 (mirroring iOS HSDevPush):
 *   sender+projectId are self-reported (mDNS-visible), so they
 *   alone prove nothing. When the user authorises hot auto-sync
 *   AND the import succeeds, done carries "pairToken" (64 hex,
 *   256-bit random; phone stores only its SHA-256) plus
 *   "pairTokenExpiresAt" (90 days). The token is a bearer and
 *   is NEVER sent again: a hot push header carries
 *   pairAuth{v:2,clientNonce}; the phone replies auth-challenge
 *   {serverNonce,proof} and the desktop answers auth-proof,
 *   both HMAC-SHA256 keyed by SHA-256(pairToken) over
 *   "stardock-pair-auth-v2\n<role>\n<clientNonce>\n<serverNonce>
 *   \n<sender>\n<projectId>\n<sha256>\n<size>" (role server/
 *   client) — mutual proof before accept/body. Every successful
 *   hot/manual-authorised import rotates the token; a rotation
 *   with an old token in hand is sealed pair-rotate-v1
 *   (AES-GCM under an old-tokenHash-derived key + transcript
 *   MAC over the full head hash, see rotateDoneLine), never
 *   plaintext — plaintext done tokens are first/manual pairing
 *   only, labelled "manual-plain". Expired or
 *   legacy (no-expiry) grants fail hot closed; the user re-pairs
 *   with a manual push. A legacy desktop sending the bearer
 *   pairToken header field is downgraded to manual confirmation
 *   (field ignored and stripped).
 *   Channel B (QR): stardock://import?url=<http://LAN-IP:port/d/token>
 *   one-time download link.
 *
 *   Resume (断点续传): a sender that understands resume sends
 *   header {"resume":true,"offset":<hint>}; the accept reply
 *   carries the authoritative {"offset":M} = bytes of this exact
 *   sha256 the phone already holds in its partial cache, and the
 *   sender streams only size-M bytes. Interrupted transfers keep
 *   the partial (keyed by sha256, 24h) so the next push of the
 *   same package continues instead of restarting; a sha256
 *   mismatch discards it. Senders without "resume" get offset 0
 *   behaviour exactly as before.
 *
 * No Android or org.json dependency (the tiny JSON reader below is
 * enough for headers/manifests), so everything here is unit-tested
 * on the desktop JVM (tests/DevPushTest.java). Socket/NSD/UI live
 * in DevPushManager + MainActivity.
 */
final class DevPush {

    static final String SERVICE_TYPE = "_stardock-dev._tcp.";
    static final int PROTOCOL_V = 1;
    /** Hard package-size cap from the protocol (200MB). */
    static final long MAX_PACKAGE_BYTES = 200L * 1024 * 1024;
    /** Header line cap; a manifest rides inside, still small. */
    static final int MAX_HEADER_BYTES = 64 * 1024;
    /** manifest.json inside a .stardock is capped the same way. */
    static final int MAX_MANIFEST_BYTES = 64 * 1024;
    /** User-confirmation window before auto-reject (protocol: 60s). */
    static final long CONFIRM_TIMEOUT_MS = 60_000L;

    private DevPush() {
    }

    // ------------------------------------------------------------ model

    /** Parsed .stardock manifest.json (all fields optional). */
    static final class Manifest {
        String name;
        String entry;
        String id;              // manifest "id" or "projectId", if any
        boolean lan;
        int formatVersion;
        final List<String> permissions = new ArrayList<>();
    }

    /** Parsed dev-push header line. */
    static final class Header {
        String projectId;
        String name;
        String fileName;
        long size;
        String sha256;
        String sender;
        boolean hot;
        /** Legacy bearer pairToken (normalised 64 hex or null):
         *  parsed only to strip it — never accepted as proof. */
        String pairToken;
        /** pair-auth-v2 client nonce (hot pushes), or null. */
        String pairAuthClientNonce;
        /** Sender understands accept.offset resume. */
        boolean resume;
        /** Sender's offset hint (receiver is authoritative). */
        long offset;
        /** Bytes already held for this sha256, filled in by
         *  DevPushManager before confirmation (UI/log only). */
        long resumeOffset;
        Manifest manifest;      // may be null
    }

    /** Header parse outcome: header XOR a machine-readable reason. */
    static final class HeaderResult {
        final Header header;
        final String error;     // reject reason when header == null

        HeaderResult(Header header, String error) {
            this.header = header;
            this.error = error;
        }
    }

    // ---------------------------------------------------- header parsing

    /**
     * Parse + validate one dev-push header line. Anything malformed,
     * oversize or off-protocol yields a reject reason; the caller
     * replies {"type":"reject","reason":...} and never reads a body.
     */
    static HeaderResult parseHeader(String line) {
        Object root;
        try {
            root = Json.parse(line);
        } catch (Exception e) {
            return new HeaderResult(null, "bad_header");
        }
        if (!(root instanceof Map)) return new HeaderResult(null, "bad_header");
        Map<?, ?> m = (Map<?, ?>) root;
        if (!"dev-push".equals(str(m, "type"))) {
            return new HeaderResult(null, "bad_type");
        }
        long v = num(m, "v", -1);
        if (v != PROTOCOL_V) return new HeaderResult(null, "bad_version");

        Header h = new Header();
        h.projectId = sanitizeId(str(m, "projectId"));
        if (h.projectId == null) return new HeaderResult(null, "bad_project_id");
        h.name = sanitizeDisplay(str(m, "name"), 80, "未命名项目");
        h.fileName = sanitizeFileName(str(m, "fileName"));
        h.sender = sanitizeDisplay(str(m, "sender"), 64, "电脑");
        h.hot = Boolean.TRUE.equals(m.get("hot"));
        h.resume = Boolean.TRUE.equals(m.get("resume"));
        h.pairToken = normalizePairToken(str(m, "pairToken"));
        Object pairAuth = m.get("pairAuth");
        if (pairAuth != null) {
            if (!(pairAuth instanceof Map)
                    || num((Map<?, ?>) pairAuth, "v", -1) != 2) {
                return new HeaderResult(null, "bad_pair_auth");
            }
            String nonce = str((Map<?, ?>) pairAuth, "clientNonce");
            if (!isPairAuthNonce(nonce)) {
                return new HeaderResult(null, "bad_pair_auth");
            }
            h.pairAuthClientNonce = nonce;
        }

        Object sizeObj = m.get("size");
        if (!(sizeObj instanceof Number)) {
            return new HeaderResult(null, "bad_size");
        }
        double sizeD = ((Number) sizeObj).doubleValue();
        if (sizeD != Math.floor(sizeD) || sizeD <= 0) {
            return new HeaderResult(null, "bad_size");
        }
        h.size = (long) sizeD;
        if (h.size > MAX_PACKAGE_BYTES) {
            return new HeaderResult(null, "too_large");
        }

        String sha = str(m, "sha256");
        if (!isSha256Hex(sha)) return new HeaderResult(null, "bad_sha256");
        h.sha256 = sha.toLowerCase(Locale.ROOT);

        Object offsetObj = m.get("offset");
        if (offsetObj != null) {
            if (!(offsetObj instanceof Number)) {
                return new HeaderResult(null, "bad_offset");
            }
            double offsetD = ((Number) offsetObj).doubleValue();
            if (offsetD != Math.floor(offsetD) || offsetD < 0
                    || offsetD > h.size) {
                return new HeaderResult(null, "bad_offset");
            }
            h.offset = (long) offsetD;
        }

        Object man = m.get("manifest");
        if (man instanceof Map) h.manifest = parseManifest(man);
        return new HeaderResult(h, null);
    }

    /** Parse a manifest.json document; null when unparseable. */
    static Manifest parseManifestJson(String json) {
        if (json == null) return null;
        try {
            Object root = Json.parse(json);
            return root instanceof Map ? parseManifest(root) : null;
        } catch (Exception e) {
            return null;
        }
    }

    static Manifest parseManifest(Object obj) {
        if (!(obj instanceof Map)) return null;
        Map<?, ?> m = (Map<?, ?>) obj;
        Manifest man = new Manifest();
        String name = str(m, "name");
        man.name = name == null ? null : sanitizeDisplay(name, 80, null);
        String entry = str(m, "entry");
        if (entry != null) {
            String e = entry.replace('\\', '/').trim();
            while (e.startsWith("./")) e = e.substring(2);
            man.entry = isSafeEntryPath(e) ? e : null;
        }
        man.id = sanitizeId(str(m, "projectId"));
        if (man.id == null) man.id = sanitizeId(str(m, "id"));
        man.lan = Boolean.TRUE.equals(m.get("lan"));
        man.formatVersion = (int) num(m, "formatVersion", 0);
        Object perms = m.get("permissions");
        if (perms instanceof List) {
            for (Object p : (List<?>) perms) {
                if (p instanceof String) {
                    String s = sanitizeDisplay((String) p, 48, null);
                    if (s != null && !man.permissions.contains(s)
                            && man.permissions.size() < 32) {
                        man.permissions.add(s);
                    }
                }
            }
        }
        return man;
    }

    // --------------------------------------------------------- replies

    static String acceptLine() {
        return "{\"type\":\"accept\"}";
    }

    /** Accept with the authoritative resume offset: the sender
     *  streams only size-offset bytes. Old senders ignore the
     *  extra field and stream the whole body (offset is 0 for
     *  them, since they never ask to resume). */
    static String acceptLine(long offset) {
        return "{\"type\":\"accept\",\"offset\":" + offset + "}";
    }

    /** Failure done reply carrying how many bytes the phone
     *  holds, so the sender knows a retry will resume. */
    static String doneLineWithOffset(String error, long offset) {
        return "{\"type\":\"done\",\"ok\":false,\"error\":"
                + Json.quote(error == null ? "import_failed" : error)
                + ",\"offset\":" + offset + "}";
    }

    static String rejectLine(String reason) {
        return "{\"type\":\"reject\",\"reason\":"
                + Json.quote(reason == null ? "rejected" : reason) + "}";
    }

    static String doneLine(boolean ok, String error) {
        return doneLine(ok, error, null);
    }

    /**
     * Done reply; on success after a fresh auto-sync
     * authorisation it also carries the newly issued pairing
     * token (the desktop stores it and presents it on later hot
     * pushes; senders that do not understand the field simply
     * keep getting the manual confirmation). A token is never
     * attached to a failure reply.
     */
    static String doneLine(boolean ok, String error, String pairToken) {
        return doneLine(ok, error, pairToken, 0);
    }

    static String doneLine(boolean ok, String error, String pairToken,
                           long pairTokenExpiresAt) {
        if (ok) {
            String token = normalizePairToken(pairToken);
            if (token == null) {
                return "{\"type\":\"done\",\"ok\":true}";
            }
            // Plaintext only for first/manual pairing (no old
            // token to seal under); labelled so the desktop
            // never mistakes it for an authenticated rotation.
            return "{\"type\":\"done\",\"ok\":true,\"pairToken\":"
                    + Json.quote(token)
                    + (pairTokenExpiresAt > 0
                            ? ",\"pairTokenExpiresAt\":"
                                    + pairTokenExpiresAt
                            : "")
                    + ",\"pairTokenTransport\":\"manual-plain\"}";
        }
        return "{\"type\":\"done\",\"ok\":false,\"error\":"
                + Json.quote(error == null ? "import_failed" : error) + "}";
    }

    /** NSD TXT attributes from the protocol, as key/value pairs. */
    static String[][] txtAttributes(String deviceName) {
        return new String[][]{
                {"name", sanitizeDisplay(deviceName, 64, "StarDock")},
                {"platform", "android"},
                {"app", "StarDock"},
                {"v", Integer.toString(PROTOCOL_V)},
                {"resume", "1"},
                {"pairAuth", "2"},
        };
    }

    // ------------------------------------------------------ body intake

    /** Outcome of receiving a package body. */
    static final class ReceiveResult {
        final boolean ok;
        final String error;     // sha256_mismatch / truncated / io_error
        final long bytes;

        ReceiveResult(boolean ok, String error, long bytes) {
            this.ok = ok;
            this.error = error;
            this.bytes = bytes;
        }
    }

    /**
     * Read exactly {@code size} bytes from {@code in} into
     * {@code out}, hashing as we go, and verify against
     * {@code expectedSha256} (lowercase hex). Never reads past
     * {@code size}; early EOF is "truncated"; a digest mismatch is
     * "sha256_mismatch" (the caller reports it verbatim so the
     * desktop/user can retry — nothing is imported). The socket
     * read timeout is the caller's job (idle-body timeout).
     */
    static ReceiveResult receiveBody(InputStream in, OutputStream out,
                                     long size, String expectedSha256) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            return new ReceiveResult(false, "io_error", 0);
        }
        byte[] buf = new byte[64 * 1024];
        long remaining = size;
        long total = 0;
        try {
            while (remaining > 0) {
                int want = (int) Math.min(buf.length, remaining);
                int n = in.read(buf, 0, want);
                if (n < 0) return new ReceiveResult(false, "truncated", total);
                if (n == 0) continue;
                digest.update(buf, 0, n);
                out.write(buf, 0, n);
                remaining -= n;
                total += n;
            }
            out.flush();
        } catch (IOException e) {
            return new ReceiveResult(false, "io_error", total);
        }
        String actual = hex(digest.digest());
        if (expectedSha256 != null
                && !constantTimeEquals(actual, expectedSha256)) {
            return new ReceiveResult(false, "sha256_mismatch", total);
        }
        return new ReceiveResult(true, null, total);
    }

    /**
     * Resume variant of receiveBody: hash the already-held
     * prefix (read from prefixIn, exactly alreadyHave bytes),
     * then stream the remaining totalSize-alreadyHave bytes from
     * in into out (opened in append mode by the caller), hashing
     * as we go, and verify the whole file. Result bytes is the
     * total now held, so a truncated retry can resume again
     * from there. alreadyHave == totalSize is legal (a previous
     * attempt received everything but the import failed): no
     * body bytes are read, the prefix hash alone decides.
     */
    static ReceiveResult receiveBodyResumed(
            InputStream in, InputStream prefixIn, OutputStream out,
            long alreadyHave, long totalSize,
            String expectedSha256) {
        if (alreadyHave < 0 || alreadyHave > totalSize) {
            return new ReceiveResult(false, "io_error", 0);
        }
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            return new ReceiveResult(false, "io_error", alreadyHave);
        }
        byte[] buf = new byte[64 * 1024];
        long total = alreadyHave;
        try {
            long prefixLeft = alreadyHave;
            while (prefixLeft > 0) {
                int want = (int) Math.min(buf.length, prefixLeft);
                int n = prefixIn == null ? -1
                        : prefixIn.read(buf, 0, want);
                if (n < 0) {
                    return new ReceiveResult(
                            false, "io_error", alreadyHave);
                }
                if (n == 0) continue;
                digest.update(buf, 0, n);
                prefixLeft -= n;
            }
            long remaining = totalSize - alreadyHave;
            while (remaining > 0) {
                int want = (int) Math.min(buf.length, remaining);
                int n = in.read(buf, 0, want);
                if (n < 0) {
                    out.flush();
                    return new ReceiveResult(
                            false, "truncated", total);
                }
                if (n == 0) continue;
                digest.update(buf, 0, n);
                out.write(buf, 0, n);
                remaining -= n;
                total += n;
            }
            out.flush();
        } catch (IOException e) {
            return new ReceiveResult(false, "io_error", total);
        }
        String actual = hex(digest.digest());
        if (expectedSha256 != null
                && !constantTimeEquals(actual, expectedSha256)) {
            return new ReceiveResult(
                    false, "sha256_mismatch", totalSize);
        }
        return new ReceiveResult(true, null, totalSize);
    }

    /**
     * Streaming copy with the 200MB cap for the QR-download channel
     * (no declared size/sha to check against; the package itself is
     * validated at import). Returns bytes copied, or -1 when the
     * cap is exceeded.
     */
    static long copyCapped(InputStream in, OutputStream out, long cap)
            throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > cap) return -1;
            out.write(buf, 0, n);
        }
        out.flush();
        return total;
    }

    static boolean isSha256Hex(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        int diff = a.length() ^ b.length();
        int n = Math.max(a.length(), b.length());
        for (int i = 0; i < n; i++) {
            char ca = i < a.length() ? a.charAt(i) : 0;
            char cb = i < b.length() ? b.charAt(i) : 0;
            diff |= ca ^ cb;
        }
        return diff == 0;
    }

    // ---------------------------------------------------- QR import URL

    /** Parsed stardock://import?url=... one-time download link. */
    static final class ImportLink {
        String url;             // inner http://LAN-IP:port/d/<token>
        String host;            // for the confirmation prompt
        int port;
    }

    /**
     * Parse a scanned stardock://import link. The inner URL must be
     * plain http to a LAN address (protocol: LAN-only, one-time
     * token); anything else returns null so a hostile QR code
     * cannot point the phone at the open internet.
     */
    static ImportLink parseImportLink(String link) {
        if (link == null) return null;
        String s = link.trim();
        String prefix = "stardock://import";
        if (!s.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return null;
        }
        String rest = s.substring(prefix.length());
        if (!rest.startsWith("?") && !rest.startsWith("/?")) return null;
        int q = rest.indexOf('?');
        String query = rest.substring(q + 1);
        String encoded = null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals("url")) {
                encoded = pair.substring(eq + 1);
                break;
            }
        }
        if (encoded == null || encoded.isEmpty()) return null;
        String inner = urlDecode(encoded);
        if (inner == null) return null;
        return parseLanHttpUrl(inner);
    }

    /** Validate http://<LAN host>[:port]/path — no userinfo, no https. */
    static ImportLink parseLanHttpUrl(String url) {
        if (url == null) return null;
        String s = url.trim();
        if (!s.regionMatches(true, 0, "http://", 0, 7)) return null;
        String rest = s.substring(7);
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        if (authority.isEmpty() || authority.contains("@")) return null;
        String host;
        int port = 80;
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            if (close < 0) return null;
            host = authority.substring(1, close);
            String tail = authority.substring(close + 1);
            if (!tail.isEmpty()) {
                if (!tail.startsWith(":")) return null;
                port = parsePort(tail.substring(1));
                if (port < 0) return null;
            }
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon >= 0) {
                host = authority.substring(0, colon);
                port = parsePort(authority.substring(colon + 1));
                if (port < 0) return null;
            } else {
                host = authority;
            }
        }
        if (host.isEmpty() || !LanProtocol.isLanAddress(host)) return null;
        ImportLink out = new ImportLink();
        out.url = s;
        out.host = host;
        out.port = port;
        return out;
    }

    private static int parsePort(String s) {
        try {
            int p = Integer.parseInt(s);
            return (p >= 1 && p <= 65535) ? p : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Percent-decoding for the url= parameter ('+' stays literal:
     *  the desktop url-encodes the whole inner URL). */
    static String urlDecode(String s) {
        try {
            java.io.ByteArrayOutputStream bytes =
                    new java.io.ByteArrayOutputStream(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '%' && i + 2 < s.length()) {
                    int hi = Character.digit(s.charAt(i + 1), 16);
                    int lo = Character.digit(s.charAt(i + 2), 16);
                    if (hi < 0 || lo < 0) return null;
                    bytes.write((hi << 4) | lo);
                    i += 2;
                } else {
                    byte[] b = String.valueOf(c)
                            .getBytes(StandardCharsets.UTF_8);
                    bytes.write(b, 0, b.length);
                }
            }
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------- auto-sync

    /** Grant/mapping key: two fields joined by '\n' (neither field
     *  can contain control characters after sanitising). */
    static String pairKey(String a, String b) {
        return (a == null ? "" : a) + "\n" + (b == null ? "" : b);
    }

    // ------------------------------------------------- pairing token

    /** Authorised hot-sync pairs kept (iOS parity). */
    static final int MAX_GRANTS = 64;

    /**
     * One persisted auto-sync authorisation. tokenHash is the
     * SHA-256 of the issued pairing token ("" for pre-token
     * legacy records, which no longer auto-sync until
     * re-authorised); permissions is the declared set the user
     * approved. The token itself is never stored.
     */
    static final class Grant {
        String sender;
        String projectId;
        String tokenHash = "";
        /** Epoch ms; 0 = legacy record (hot fails closed). */
        long expiresAt = 0;
        final List<String> permissions = new ArrayList<>();
    }

    /** Pairing token lifetime issued to the desktop (90 days). */
    static final long PAIR_TOKEN_TTL_MS =
            90L * 24 * 3600 * 1000;

    /** A well-formed token/hash is exactly 64 hex chars; anything
     *  else normalises to null (never matches, manual confirm). */
    static String normalizePairToken(String value) {
        if (!isSha256Hex(value)) return null;
        return value.toLowerCase(Locale.ROOT);
    }

    /** Fresh 256-bit pairing token, 64 lowercase hex chars. */
    static String newPairToken() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        return hex(raw);
    }

    /** SHA-256 hex of a token — the only form ever persisted. */
    static String pairTokenHash(String token) {
        String clean = normalizePairToken(token);
        if (clean == null) return null;
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(
                    clean.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null; // SHA-256 is guaranteed on Android/JVM
        }
    }

    /** Declared permissions, cleaned the same way on the way in
     *  (authorise) and on later pushes (subset check): trimmed
     *  display text, lowercased like PackageManifest, deduped,
     *  capped. */
    static List<String> cleanPermissions(List<String> perms) {
        List<String> out = new ArrayList<>();
        if (perms == null) return out;
        for (String p : perms) {
            if (out.size() >= 32) break;
            String s = sanitizeDisplay(p, 40, null);
            if (s == null) continue;
            s = s.toLowerCase(Locale.ROOT);
            if (!out.contains(s)) out.add(s);
        }
        return out;
    }

    /** Permissions the header declares (empty without a manifest). */
    static List<String> claimedPermissions(Header header) {
        return header == null || header.manifest == null
                ? new ArrayList<>()
                : cleanPermissions(header.manifest.permissions);
    }

    /**
     * Grant record encoding for the persisted StringSet:
     * sender \n projectId \n tokenHash \n expiresAt \n perm...
     * (no field can contain a newline after sanitising).
     * Pre-expiry records omit expiresAt (permissions start at
     * field 3) and decode with expiresAt 0 = hot fails closed.
     * Pre-token records are just sender \n projectId.
     */
    static String encodeGrant(String sender, String projectId,
                              String tokenHash,
                              List<String> permissions,
                              long expiresAt) {
        StringBuilder sb = new StringBuilder();
        sb.append(sender == null ? "" : sender).append('\n')
                .append(projectId == null ? "" : projectId).append('\n');
        String hash = normalizePairToken(tokenHash);
        sb.append(hash == null ? "" : hash).append('\n')
                .append(Math.max(0, expiresAt));
        for (String perm : cleanPermissions(permissions)) {
            sb.append('\n').append(perm);
        }
        return sb.toString();
    }

    /** Decode one persisted grant record; null when malformed. */
    static Grant decodeGrant(String record) {
        if (record == null) return null;
        String[] f = record.split("\n", -1);
        if (f.length < 2 || f[0].isEmpty() || f[0].length() > 64
                || f[1].isEmpty() || f[1].length() > 128) {
            return null;
        }
        Grant g = new Grant();
        g.sender = f[0];
        g.projectId = f[1];
        if (f.length >= 3) {
            String hash = normalizePairToken(f[2]);
            g.tokenHash = hash == null ? "" : hash;
            int permFrom = 3;
            if (f.length >= 4 && f[3].matches("[0-9]{1,16}")) {
                try {
                    g.expiresAt = Long.parseLong(f[3]);
                } catch (NumberFormatException e) {
                    g.expiresAt = 0;
                }
                permFrom = 4;
            }
            List<String> perms = new ArrayList<>();
            for (int i = permFrom; i < f.length && perms.size() < 32; i++) {
                perms.add(f[i]);
            }
            g.permissions.addAll(cleanPermissions(perms));
        }
        return g;
    }

    /**
     * Grant set after (re-)authorising sender+projectId: any
     * previous record for the pair is replaced, so issuing
     * rotates the token and invalidates the previous one.
     * Bounded to MAX_GRANTS (newest last, never evicted).
     */
    static Set<String> updatedGrants(Set<String> existing,
                                     String sender, String projectId,
                                     String tokenHash,
                                     List<String> permissions,
                                     long expiresAt) {
        Set<String> out = new LinkedHashSet<>();
        if (existing != null) {
            for (String record : existing) {
                Grant g = decodeGrant(record);
                if (g != null && g.sender.equals(sender)
                        && g.projectId.equals(projectId)) {
                    continue; // replaced below
                }
                out.add(record);
            }
        }
        out.add(encodeGrant(sender, projectId, tokenHash,
                permissions, expiresAt));
        while (out.size() > MAX_GRANTS) {
            out.remove(out.iterator().next());
        }
        return out;
    }

    /**
     * pair-auth-v2 grant lookup: the stored tokenHash for this
     * sender+project when a hot push may proceed to the HMAC
     * challenge — global switch on, grant present, unexpired,
     * declared permissions within the approved set. Null fails
     * hot closed (manual re-pair). The bearer token itself is
     * never presented or accepted.
     */
    static String grantTokenHashFor(boolean hot,
                                    boolean autoSyncEnabled,
                                    Set<String> grants,
                                    String sender, String projectId,
                                    List<String> claimedPermissions,
                                    long nowMs) {
        if (!hot || !autoSyncEnabled || grants == null) return null;
        List<String> claimed = cleanPermissions(claimedPermissions);
        for (String record : grants) {
            Grant g = decodeGrant(record);
            if (g == null || !g.sender.equals(sender)
                    || !g.projectId.equals(projectId)
                    || g.tokenHash.isEmpty()) {
                continue;
            }
            if (g.expiresAt <= nowMs) return null; // expired/legacy
            return g.permissions.containsAll(claimed)
                    ? g.tokenHash : null;
        }
        return null;
    }

    /** Nonce shape: 16..128 chars of [A-Za-z0-9_-]. */
    static boolean isPairAuthNonce(String nonce) {
        if (nonce == null || nonce.length() < 16
                || nonce.length() > 128) {
            return false;
        }
        for (int i = 0; i < nonce.length(); i++) {
            char c = nonce.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    /** Fresh server nonce (64 hex chars; opaque on the wire). */
    static String newPairAuthNonce() {
        return newPairToken();
    }

    /**
     * pair-auth-v2 proof: HMAC-SHA256 with key = the stored
     * tokenHash bytes (SHA-256 of the token), message as in the
     * class doc. role "server" = phone proves to desktop,
     * "client" = desktop proves to phone. Null on bad input.
     */
    static String pairAuthProof(String tokenHash, String role,
                                String clientNonce, String serverNonce,
                                String sender, String projectId,
                                String sha256, long size) {
        String hash = normalizePairToken(tokenHash);
        if (hash == null || role == null) return null;
        try {
            byte[] key = new byte[32];
            for (int i = 0; i < 32; i++) {
                key[i] = (byte) Integer.parseInt(
                        hash.substring(i * 2, i * 2 + 2), 16);
            }
            String msg = "stardock-pair-auth-v2\n" + role + "\n"
                    + (clientNonce == null ? "" : clientNonce) + "\n"
                    + (serverNonce == null ? "" : serverNonce) + "\n"
                    + (sender == null ? "" : sender) + "\n"
                    + (projectId == null ? "" : projectId) + "\n"
                    + (sha256 == null ? "" : sha256) + "\n" + size;
            javax.crypto.Mac mac =
                    javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(
                    key, "HmacSHA256"));
            return hex(mac.doFinal(
                    msg.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    /** Constant-time proof check. */
    static boolean verifyPairAuthProof(String tokenHash, String role,
                                       String clientNonce,
                                       String serverNonce,
                                       String sender, String projectId,
                                       String sha256, long size,
                                       String proof) {
        String expected = pairAuthProof(tokenHash, role, clientNonce,
                serverNonce, sender, projectId, sha256, size);
        String clean = normalizePairToken(proof);
        return expected != null && clean != null
                && constantTimeEquals(expected, clean);
    }

    // ------------------------------------------- pair-rotate-v1
    // Rotation tokens never ride done in plaintext when an old
    // token exists: the new token is AES-256-GCM sealed under a
    // key derived from the old tokenHash, with a transcript MAC
    // the desktop verifies before storing. Context binds the
    // SHA-256 of the complete head line (not picked fields),
    // both nonces, sender/project/sha256/size and expiry.
    //   ctx  = "stardock-pair-rotate-v1\n<headHash>\n<clientNonce>
    //           \n<serverNonce>\n<sender>\n<projectId>\n<sha256>
    //           \n<size>\n<expiresAt>"
    //   Kenc = HMAC(tokenHashBytes, "enc\n"+ctx)   (AAD = ctx)
    //   Kmac = HMAC(tokenHashBytes, "mac\n"+ctx)
    //   doneMac = HMAC(Kmac, "done\n"+ctx+"\n"+nonceB64+"\n"+ctB64)
    // First/manual pairing (no old token) stays plaintext in
    // doneLine, labelled pairTokenTransport:"manual-plain".
    // Identical construction on desktop devpush.js / iOS
    // HSDevPush; pinned by a shared known-answer vector in tests.

    static String pairRotateContext(String headHash,
                                    String clientNonce,
                                    String serverNonce,
                                    String sender,
                                    String projectId,
                                    String sha256, long size,
                                    long expiresAt) {
        return "stardock-pair-rotate-v1\n"
                + (headHash == null ? "" : headHash) + "\n"
                + (clientNonce == null ? "" : clientNonce) + "\n"
                + (serverNonce == null ? "" : serverNonce) + "\n"
                + (sender == null ? "" : sender) + "\n"
                + (projectId == null ? "" : projectId) + "\n"
                + (sha256 == null ? "" : sha256) + "\n"
                + size + "\n" + expiresAt;
    }

    /** SHA-256 hex of the exact head line (no trailing newline). */
    static String headHash(String headLine) {
        if (headLine == null) return null;
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(
                    headLine.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] hmacSha256(byte[] key, String msg)
            throws Exception {
        javax.crypto.Mac mac =
                javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(
                key, "HmacSHA256"));
        return mac.doFinal(msg.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hexBytes(String hexText) {
        byte[] out = new byte[hexText.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(
                    hexText.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /**
     * Done reply carrying the rotated token sealed under the
     * old tokenHash (pair-rotate-v1), or null when sealing is
     * impossible — the caller then sends a plain done with no
     * token at all, never a plaintext rotation.
     */
    static String rotateDoneLine(String newToken, long expiresAt,
                                 String oldTokenHash, String headHash,
                                 String clientNonce,
                                 String serverNonce, String sender,
                                 String projectId, String sha256,
                                 long size) {
        byte[] nonce = new byte[12];
        new SecureRandom().nextBytes(nonce);
        return rotateDoneLine(newToken, expiresAt, oldTokenHash,
                headHash, clientNonce, serverNonce, sender,
                projectId, sha256, size, nonce);
    }

    /** Deterministic-nonce form for known-answer tests. */
    static String rotateDoneLine(String newToken, long expiresAt,
                                 String oldTokenHash, String headHash,
                                 String clientNonce,
                                 String serverNonce, String sender,
                                 String projectId, String sha256,
                                 long size, byte[] nonce) {
        String cleanNew = normalizePairToken(newToken);
        String cleanOldHash = normalizePairToken(oldTokenHash);
        if (cleanNew == null || cleanOldHash == null
                || nonce == null || nonce.length != 12) {
            return null;
        }
        try {
            String ctx = pairRotateContext(headHash, clientNonce,
                    serverNonce, sender, projectId, sha256, size,
                    expiresAt);
            byte[] key = hexBytes(cleanOldHash);
            byte[] encKey = hmacSha256(key, "enc\n" + ctx);
            byte[] macKey = hmacSha256(key, "mac\n" + ctx);
            javax.crypto.Cipher cipher = javax.crypto.Cipher
                    .getInstance("AES/GCM/NoPadding");
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                    new javax.crypto.spec.SecretKeySpec(
                            encKey, "AES"),
                    new javax.crypto.spec.GCMParameterSpec(
                            128, nonce));
            cipher.updateAAD(ctx.getBytes(StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(hexBytes(cleanNew));
            java.util.Base64.Encoder b64 = java.util.Base64
                    .getUrlEncoder().withoutPadding();
            String nonceB64 = b64.encodeToString(nonce);
            String ctB64 = b64.encodeToString(ct);
            String doneMac = hex(hmacSha256(macKey,
                    "done\n" + ctx + "\n" + nonceB64 + "\n" + ctB64));
            return "{\"type\":\"done\",\"ok\":true"
                    + ",\"pairTokenEnc\":{\"v\":1"
                    + ",\"alg\":\"A256GCM\""
                    + ",\"nonce\":" + Json.quote(nonceB64)
                    + ",\"ct\":" + Json.quote(ctB64) + "}"
                    + ",\"pairTokenExpiresAt\":" + expiresAt
                    + ",\"pairTokenTransport\":\"enc-v1\""
                    + ",\"doneMac\":" + Json.quote(doneMac) + "}";
        } catch (Exception e) {
            return null;
        }
    }

    static String authChallengeLine(String serverNonce,
                                    String proof) {
        return "{\"type\":\"auth-challenge\",\"serverNonce\":"
                + Json.quote(serverNonce == null ? "" : serverNonce)
                + ",\"proof\":"
                + Json.quote(proof == null ? "" : proof) + "}";
    }

    /** Parse the desktop auth-proof reply; proof hex or null. */
    static String parseAuthProof(String line) {
        try {
            Object root = Json.parse(line);
            if (!(root instanceof Map)) return null;
            Map<?, ?> m = (Map<?, ?>) root;
            if (!"auth-proof".equals(str(m, "type"))) return null;
            return normalizePairToken(str(m, "proof"));
        } catch (Exception e) {
            return null;
        }
    }

    // --------------------------------------------------------- display

    /** Human size for the confirmation prompt, locale-independent. */
    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return trim1(kb) + " KB";
        double mb = kb / 1024.0;
        if (mb < 1024) return trim1(mb) + " MB";
        return trim1(mb / 1024.0) + " GB";
    }

    private static String trim1(double v) {
        String s = String.format(Locale.ROOT, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    // ------------------------------------------------------- sanitising

    /**
     * Stable project id: printable, no whitespace/control, capped.
     * Returns null when unusable (header is then rejected).
     */
    static String sanitizeId(String id) {
        if (id == null) return null;
        String s = id.trim();
        if (s.isEmpty() || s.length() > 128) return null;
        // Whitelist (fuzz F14): ids are mapping keys today, but
        // must never be usable as a path segment tomorrow, so
        // '/', "\\" and ".." are refused outright.
        if (s.contains("..") || s.startsWith(".")) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.'
                    || c == ':';
            if (!ok) return null;
        }
        return s;
    }

    /** Peer-supplied display text: strip controls, collapse
     *  whitespace, cap length, fall back when empty. */
    static String sanitizeDisplay(String s, int cap, String fallback) {
        if (s == null) return fallback;
        StringBuilder sb = new StringBuilder();
        boolean lastSpace = true;
        for (int i = 0; i < s.length() && sb.length() < cap; i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) continue;
            if (Character.isWhitespace(c)) {
                if (!lastSpace) {
                    sb.append(' ');
                    lastSpace = true;
                }
                continue;
            }
            sb.append(c);
            lastSpace = false;
        }
        String out = sb.toString().trim();
        return out.isEmpty() ? fallback : out;
    }

    /** File name is display-only (never used as a path), but keep
     *  it tame: basename, no controls, capped. */
    static String sanitizeFileName(String name) {
        String s = sanitizeDisplay(name, 120, "package.stardock");
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0 && slash + 1 < s.length()) s = s.substring(slash + 1);
        return s.isEmpty() ? "package.stardock" : s;
    }

    /**
     * Manifest entry must stay inside the imported site: relative,
     * no ".." segment, no drive letter, no NUL. (Importer applies
     * the same rule to every ZIP entry plus a canonical check.)
     */
    static boolean isSafeEntryPath(String name) {
        if (name == null || name.isEmpty() || name.length() > 512) {
            return false;
        }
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

    private static String str(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v instanceof String ? (String) v : null;
    }

    private static long num(Map<?, ?> m, String key, long fallback) {
        Object v = m.get(key);
        return v instanceof Number ? ((Number) v).longValue() : fallback;
    }

    // ------------------------------------------------------ tiny JSON
    // Just enough JSON for protocol headers/manifests: objects,
    // arrays, strings (with escapes), numbers, true/false/null.
    // Depth-capped so a hostile header cannot blow the stack.

    static final class Json {
        private final String s;
        private int pos;

        private Json(String s) {
            this.s = s == null ? "" : s;
        }

        static Object parse(String s) {
            Json j = new Json(s);
            Object v = j.value(0);
            j.ws();
            if (j.pos != j.s.length()) throw new IllegalArgumentException(
                    "trailing data");
            return v;
        }

        static String quote(String s) {
            StringBuilder sb = new StringBuilder(s.length() + 2);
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

        private void ws() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }

        private char peek() {
            ws();
            if (pos >= s.length()) throw new IllegalArgumentException("eof");
            return s.charAt(pos);
        }

        private Object value(int depth) {
            if (depth > 32) throw new IllegalArgumentException("deep");
            char c = peek();
            switch (c) {
                case '{': return object(depth);
                case '[': return array(depth);
                case '"': return string();
                case 't': literal("true"); return Boolean.TRUE;
                case 'f': literal("false"); return Boolean.FALSE;
                case 'n': literal("null"); return null;
                default: return number();
            }
        }

        private void literal(String lit) {
            if (!s.regionMatches(pos, lit, 0, lit.length())) {
                throw new IllegalArgumentException("literal");
            }
            pos += lit.length();
        }

        private Map<String, Object> object(int depth) {
            pos++; // {
            Map<String, Object> map = new LinkedHashMap<>();
            if (peek() == '}') {
                pos++;
                return map;
            }
            while (true) {
                if (peek() != '"') throw new IllegalArgumentException("key");
                String key = string();
                if (peek() != ':') throw new IllegalArgumentException(":");
                pos++;
                map.put(key, value(depth + 1));
                char c = peek();
                if (c == ',') {
                    pos++;
                } else if (c == '}') {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException(",/}");
                }
            }
        }

        private List<Object> array(int depth) {
            pos++; // [
            List<Object> list = new ArrayList<>();
            if (peek() == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(value(depth + 1));
                char c = peek();
                if (c == ',') {
                    pos++;
                } else if (c == ']') {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException(",/]");
                }
            }
        }

        private String string() {
            pos++; // opening quote
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) break;
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) {
                                throw new IllegalArgumentException("\\u");
                            }
                            int code = Integer.parseInt(
                                    s.substring(pos, pos + 4), 16);
                            pos += 4;
                            // Surrogate pair: combine when followed
                            // by a low-surrogate escape.
                            if (Character.isHighSurrogate((char) code)
                                    && pos + 6 <= s.length()
                                    && s.charAt(pos) == '\\'
                                    && s.charAt(pos + 1) == 'u') {
                                int lo = Integer.parseInt(
                                        s.substring(pos + 2, pos + 6), 16);
                                if (Character.isLowSurrogate((char) lo)) {
                                    pos += 6;
                                    sb.appendCodePoint(Character
                                            .toCodePoint((char) code,
                                                    (char) lo));
                                    break;
                                }
                            }
                            sb.append((char) code);
                            break;
                        default:
                            throw new IllegalArgumentException("escape");
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("unterminated string");
        }

        private Number number() {
            int start = pos;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+'
                        || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            if (start == pos) throw new IllegalArgumentException("number");
            try {
                return Double.parseDouble(s.substring(start, pos));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("number");
            }
        }
    }
}
