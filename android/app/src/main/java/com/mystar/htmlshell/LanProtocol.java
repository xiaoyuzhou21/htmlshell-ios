/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Pure-logic helpers for the 1.5 experimental LAN multiplayer
 * protocol v1/v2 (shared with iOS/desktop): newline-delimited JSON over TCP,
 * one JSON object per line, UTF-8, at most 256KB per line.
 *
 * No Android or org.json dependency, so this class is unit-tested
 * on the desktop JVM (tests/LanProtocolTest.java). The socket/NSD
 * engine lives in LanManager.
 */
final class LanProtocol {

    /** Hard cap for one protocol line, in bytes (256KB). */
    static final int MAX_LINE_BYTES = 256 * 1024;

    // ---- Standard parameter table (lan-protocol standardization).
    // Every endpoint must use exactly these values; they are the
    // single source of truth the unit tests pin down.
    /** Absolute hello deadline; dripping bytes never extends it. */
    static final int HELLO_TIMEOUT_MS = 5_000;
    /** Keepalive ping interval, both directions. */
    static final int PING_INTERVAL_MS = 10_000;
    /** No complete inbound line for this long = peer is dead. */
    static final int DEAD_AFTER_MS = 30_000;
    /** Room capacity including the host. */
    static final int MAX_ROOM_PEOPLE = 16;
    /** Display-name cap in chars (sanitizeName). */
    static final int MAX_NAME_CHARS = 32;
    /** Pairing-code failures before cooldown, per source address. */
    static final int CODE_FAIL_LIMIT = 5;
    /** Pairing-code cooldown after CODE_FAIL_LIMIT failures. */
    static final int CODE_COOLDOWN_MS = 30_000;
    /** Application messages per second per connection. */
    static final int MSG_RATE_PER_SEC = 300;
    /** Token-bucket burst allowance for application messages. */
    static final int MSG_BURST = 600;
    /** Consecutive invalid-JSON lines before disconnect. */
    static final int BAD_JSON_LIMIT = 10;
    /** Consecutive oversize lines before disconnect. */
    static final int OVERSIZE_LINE_LIMIT = 3;
    /** A line with no newline past this many bytes is fatal. */
    static final int MAX_DISCARD_BYTES = 512 * 1024;
    /** Per-connection queued write bytes before the slow member
     *  is disconnected instead of stalling the relay. */
    static final int WRITE_BACKLOG_LIMIT_BYTES = 4 * 1024 * 1024;
    /** Unauthenticated (pre-hello) connections the host holds. */
    static final int MAX_UNAUTHENTICATED = 16;
    /** Total simultaneous host-side connections. */
    static final int MAX_TOTAL_CONNECTIONS = 32;
    /** How long a dropped member's seat is held for resume. */
    static final int RESUME_SEAT_MS = 90_000;
    /** Total auto-reconnect window after an unexpected drop. */
    static final int RECONNECT_WINDOW_MS = 120_000;
    /** Page sends queued while reconnecting. */
    static final int SEND_QUEUE_LIMIT = 100;
    /** Max JSON nesting accepted from a peer. org.json parses
     *  recursively and a 256KB line can nest ~120k deep, which
     *  overflows the stack (StackOverflowError, not Exception).
     *  Lines deeper than this are rejected BEFORE parsing. */
    static final int MAX_JSON_DEPTH = 64;
    /** NSD resolve queue / discovered-room caps (mDNS flood). */
    static final int MAX_DISCOVERED = 64;
    /** Pairing-code limiter table cap (spoofed-source flood). */
    static final int MAX_CODE_LIMITER_IPS = 1024;

    /** Thrown when a peer sends a line longer than the cap. */
    static final class LineTooLongException extends IOException {
        LineTooLongException() {
            super("line too long");
        }
    }

    private LanProtocol() {
    }

    /**
     * Read one newline-terminated UTF-8 line. Returns null on clean
     * EOF before any byte; a final partial line at EOF is returned
     * as-is. A trailing '\r' is stripped. Lines longer than
     * maxBytes (counted in bytes, excluding the '\n') throw
     * LineTooLongException so a hostile or buggy peer cannot make
     * us buffer unbounded data. Callers pass a BufferedInputStream;
     * byte-at-a-time reads on it are cheap.
     */
    static String readLineLimited(InputStream in, int maxBytes)
            throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256);
        int b;
        boolean any = false;
        while ((b = in.read()) != -1) {
            any = true;
            if (b == '\n') break;
            buf.write(b);
            if (buf.size() > maxBytes) throw new LineTooLongException();
        }
        if (!any) return null;
        byte[] bytes = buf.toByteArray();
        int len = bytes.length;
        if (len > 0 && bytes[len - 1] == '\r') len--;
        return new String(bytes, 0, len, StandardCharsets.UTF_8);
    }

    /** Lets the frame reader arm the socket timeout per byte. */
    interface TimeoutSetter {
        void setTimeoutMs(int ms) throws IOException;
    }

    enum FrameKind { LINE, OVERSIZE, EOF }

    static final class Frame {
        final FrameKind kind;
        final String line; // only for LINE

        Frame(FrameKind kind, String line) {
            this.kind = kind;
            this.line = line;
        }
    }

    /**
     * Read one NDJSON frame with an absolute deadline.
     *
     * Unlike readLineLimited this never throws for a merely
     * oversize line: the line is discarded up to its newline and
     * reported as OVERSIZE so the caller can count consecutive
     * violations (disconnect at OVERSIZE_LINE_LIMIT). A peer that
     * never sends a newline is cut off after MAX_DISCARD_BYTES
     * (LineTooLongException) so buffering stays bounded.
     *
     * deadlineMs is an absolute epoch-ms instant (0 = none). The
     * socket timeout is re-armed to the *remaining* time before
     * every byte, so drip-feeding bytes cannot extend the hello
     * deadline or the dead-peer window. A partial line at EOF is
     * discarded and reported as EOF, never delivered.
     */
    static Frame readFrame(InputStream in, int maxBytes,
                           long deadlineMs, TimeoutSetter setter)
            throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256);
        boolean oversize = false;
        long discarded = 0;
        long lastArmedRemaining = -1;
        while (true) {
            if (deadlineMs > 0) {
                long remaining = deadlineMs
                        - System.currentTimeMillis();
                if (remaining <= 0) {
                    throw new SocketTimeoutException("deadline");
                }
                // Re-arm at most every ~100ms of remaining-time
                // change: per-byte setSoTimeout was ~262k
                // setsockopt calls for one 256KB line. The armed
                // value is never larger than the true remaining
                // time at arm moment, and the deadline check above
                // still runs per byte, so drip-feeding cannot
                // stretch the absolute deadline.
                if (setter != null && (lastArmedRemaining < 0
                        || lastArmedRemaining - remaining >= 100
                        || remaining < 100)) {
                    setter.setTimeoutMs((int) Math.min(
                            remaining, Integer.MAX_VALUE));
                    lastArmedRemaining = remaining;
                }
            }
            int b = in.read();
            if (b == -1) return new Frame(FrameKind.EOF, null);
            if (b == '\n') {
                if (oversize) {
                    return new Frame(FrameKind.OVERSIZE, null);
                }
                byte[] bytes = buf.toByteArray();
                int len = bytes.length;
                if (len > 0 && bytes[len - 1] == '\r') len--;
                return new Frame(FrameKind.LINE, new String(
                        bytes, 0, len, StandardCharsets.UTF_8));
            }
            if (oversize) {
                if (++discarded > MAX_DISCARD_BYTES) {
                    throw new LineTooLongException();
                }
                continue;
            }
            buf.write(b);
            if (buf.size() > maxBytes) {
                oversize = true;
                discarded = buf.size();
                buf.reset();
            }
        }
    }

    /** hello.id rule: non-empty, at most 64 chars, never the
     *  host's own id (that would impersonate the host in the
     *  roster and break directed routing). */
    static boolean isValidPeerId(String id, String hostId) {
        if (id == null) return false;
        String s = id.trim();
        return !s.isEmpty() && s.length() <= 64
                && !s.equals(hostId);
    }

    /** Token bucket: MSG_RATE_PER_SEC sustained, MSG_BURST burst. */
    static final class RateLimiter {
        private final double ratePerSec;
        private final double burst;
        private double tokens;
        private long lastMs = -1;

        RateLimiter() {
            this(MSG_RATE_PER_SEC, MSG_BURST);
        }

        RateLimiter(double ratePerSec, double burst) {
            this.ratePerSec = ratePerSec;
            this.burst = burst;
            this.tokens = burst;
        }

        synchronized boolean tryAcquire(long nowMs) {
            if (lastMs < 0) lastMs = nowMs;
            double refill = (nowMs - lastMs)
                    * (ratePerSec / 1000.0);
            if (refill > 0) {
                tokens = Math.min(burst, tokens + refill);
                lastMs = nowMs;
            }
            if (tokens >= 1.0) {
                tokens -= 1.0;
                return true;
            }
            return false;
        }
    }

    /**
     * Pairing-code throttle, unified across endpoints: after
     * CODE_FAIL_LIMIT consecutive wrong codes from one source
     * address, that address is cooled down for CODE_COOLDOWN_MS
     * and even a correct code is refused (rate_limited) until the
     * cooldown expires. Attempts during cooldown neither extend
     * it nor count; a success clears the record.
     */
    static final class CodeRateLimiter {
        // ip -> {consecutiveFailures, cooldownUntilMs}
        private final Map<String, long[]> byIp = new HashMap<>();

        synchronized boolean isCoolingDown(String ip, long nowMs) {
            long[] rec = byIp.get(ip);
            if (rec == null) return false;
            if (rec[1] > nowMs) return true;
            if (rec[1] > 0) byIp.remove(ip); // cooldown served
            return false;
        }

        /** Record one wrong code. True when this failure starts
         *  (or is inside) a cooldown. */
        synchronized boolean recordFailure(String ip, long nowMs) {
            if (isCoolingDown(ip, nowMs)) return true;
            long[] rec = byIp.get(ip);
            if (rec == null) {
                if (byIp.size() >= MAX_CODE_LIMITER_IPS) {
                    pruneExpired(nowMs);
                }
                if (byIp.size() >= MAX_CODE_LIMITER_IPS) {
                    // Table full of live records (source flood):
                    // refuse rather than grow without bound.
                    return true;
                }
                rec = new long[]{0, 0};
                byIp.put(ip, rec);
            }
            rec[0]++;
            if (rec[0] >= CODE_FAIL_LIMIT) {
                rec[1] = nowMs + CODE_COOLDOWN_MS;
                return true;
            }
            return false;
        }

        synchronized void recordSuccess(String ip) {
            byIp.remove(ip);
        }

        synchronized void clear() {
            byIp.clear();
        }

        synchronized int size() {
            return byIp.size();
        }

        /** Drop records whose cooldown has been served. */
        private void pruneExpired(long nowMs) {
            Iterator<Map.Entry<String, long[]>> it =
                    byIp.entrySet().iterator();
            while (it.hasNext()) {
                long[] rec = it.next().getValue();
                if (rec[1] > 0 && rec[1] <= nowMs) it.remove();
            }
        }
    }

    /**
     * True when a JSON text nests deeper than maxDepth. Linear
     * scan that skips string contents (with escapes), so brackets
     * inside strings do not count. Unbalanced closers are left to
     * the real parser; this only bounds recursion depth before
     * handing untrusted text to org.json.
     */
    static boolean jsonTooDeep(String text, int maxDepth) {
        if (text == null) return false;
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                if (++depth > maxDepth) return true;
            } else if (c == '}' || c == ']') {
                if (depth > 0) depth--;
            }
        }
        return false;
    }

    /** 128-bit resume token as 32 lowercase hex chars. */
    static String generateResumeToken(SecureRandom random) {
        byte[] raw = new byte[16];
        random.nextBytes(raw);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : raw) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /**
     * Seats held for dropped members (resume). A seat keeps the
     * member in the roster as away:true for RESUME_SEAT_MS; the
     * member reclaims it by presenting the resume token issued
     * in its welcome, without the pairing code. Claiming consumes
     * the seat (the host issues a fresh token in the new
     * welcome, so tokens rotate on every resume).
     */
    static final class ResumeSeats {
        static final class Seat {
            final String id;
            final String name;
            final String token;
            final long expiresAtMs;
            /** v2 security label kept while the seat is held. */
            final boolean encrypted;
            final String auth;
            final boolean legacy;
            /** Proven device fingerprint the seat is bound to
             *  ("" = legacy seat, token-only resume). A bound
             *  seat can only be claimed by the same device
             *  identity, so a sniffed resumeToken alone cannot
             *  hijack it. */
            final String fingerprint;
            /** Role restored on resume (never hello's claim). */
            final String role;
            /** Room seq at first activation: replay floor. */
            final long joinSeq;

            Seat(String id, String name, String token,
                 long expiresAtMs) {
                this(id, name, token, expiresAtMs,
                        false, "none", false);
            }

            Seat(String id, String name, String token,
                 long expiresAtMs, boolean encrypted,
                 String auth, boolean legacy) {
                this(id, name, token, expiresAtMs, encrypted,
                        auth, legacy, "", "player", 0);
            }

            Seat(String id, String name, String token,
                 long expiresAtMs, boolean encrypted,
                 String auth, boolean legacy, String fingerprint,
                 String role, long joinSeq) {
                this.id = id;
                this.name = name;
                this.token = token;
                this.expiresAtMs = expiresAtMs;
                this.encrypted = encrypted;
                this.auth = auth == null ? "none" : auth;
                this.legacy = legacy;
                this.fingerprint = fingerprint == null
                        ? "" : fingerprint;
                this.role = normalizeRole(role);
                this.joinSeq = Math.max(0, joinSeq);
            }
        }

        private final Map<String, Seat> byId = new HashMap<>();

        synchronized void reserve(Seat seat) {
            byId.put(seat.id, seat);
        }

        /** Claim by id + token; null when unknown/expired/wrong. */
        synchronized Seat claim(String id, String token,
                                long nowMs) {
            return claim(id, token, nowMs, null);
        }

        /**
         * Claim with device binding: when the seat carries a
         * proven fingerprint, expectedFingerprint must match it
         * exactly or the seat is left untouched (a stolen token
         * presented by another device neither claims nor
         * destroys the seat).
         */
        synchronized Seat claim(String id, String token,
                                long nowMs,
                                String expectedFingerprint) {
            Seat seat = live(id, nowMs);
            if (seat == null || token == null
                    || !codeEquals(seat.token, token)) {
                return null;
            }
            if (!seat.fingerprint.isEmpty()
                    && !seat.fingerprint.equals(
                            expectedFingerprint)) {
                return null;
            }
            byId.remove(id);
            return seat;
        }

        /** Drop every seat bound to a fingerprint (block list:
         *  a blocked device must not resume back in). */
        synchronized void removeByFingerprint(String fingerprint) {
            if (fingerprint == null || fingerprint.isEmpty()) {
                return;
            }
            Iterator<Seat> it = byId.values().iterator();
            while (it.hasNext()) {
                if (fingerprint.equals(it.next().fingerprint)) {
                    it.remove();
                }
            }
        }

        synchronized Seat live(String id, long nowMs) {
            Seat seat = byId.get(id);
            if (seat != null && seat.expiresAtMs <= nowMs) {
                byId.remove(id);
                return null;
            }
            return seat;
        }

        synchronized void remove(String id) {
            byId.remove(id);
        }

        synchronized void clear() {
            byId.clear();
        }

        /** Live seats, expired ones purged. True when purging
         *  changed the set (caller rebroadcasts the roster). */
        synchronized boolean purgeExpired(long nowMs) {
            boolean changed = false;
            Iterator<Seat> it = byId.values().iterator();
            while (it.hasNext()) {
                if (it.next().expiresAtMs <= nowMs) {
                    it.remove();
                    changed = true;
                }
            }
            return changed;
        }

        synchronized List<Seat> seats(long nowMs) {
            purgeExpired(nowMs);
            return new ArrayList<>(byId.values());
        }

        synchronized int size(long nowMs) {
            purgeExpired(nowMs);
            return byId.size();
        }
    }

    /** Auto-reconnect backoff: 1/2/4/8/15s, then 15s steps. */
    static long reconnectDelayMs(int attempt) {
        long[] steps = {1_000, 2_000, 4_000, 8_000, 15_000};
        if (attempt < 0) attempt = 0;
        return steps[Math.min(attempt, steps.length - 1)];
    }

    /** Bounded FIFO of page sends held while reconnecting. */
    static final class SendQueue {
        private final ArrayDeque<String[]> queue =
                new ArrayDeque<>();

        synchronized boolean offer(String dataJson, String toId) {
            if (queue.size() >= SEND_QUEUE_LIMIT) return false;
            queue.add(new String[]{dataJson, toId});
            return true;
        }

        synchronized String[] peek() {
            return queue.peek();
        }

        synchronized String[] poll() {
            return queue.poll();
        }

        synchronized int size() {
            return queue.size();
        }

        synchronized void clear() {
            queue.clear();
        }
    }

    /** 4-digit pairing code, zero-padded ("0000".."9999"). */
    static String generateCode(SecureRandom random) {
        int n = random.nextInt(10000);
        String s = Integer.toString(n);
        StringBuilder sb = new StringBuilder(4);
        for (int i = s.length(); i < 4; i++) sb.append('0');
        sb.append(s);
        return sb.toString();
    }

    static boolean isValidCode(String code) {
        if (code == null || code.length() != 4) return false;
        for (int i = 0; i < 4; i++) {
            char c = code.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    /** Constant-time-ish equality for pairing-code comparison. */
    static boolean codeEquals(String a, String b) {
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

    /**
     * Parse a manual "host:port" (or "[ipv6]:port") join target.
     * Returns {host, port} or null when malformed.
     */
    static String[] parseHostPort(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty()) return null;
        String host;
        String portStr;
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            if (close < 0 || close + 1 >= s.length()
                    || s.charAt(close + 1) != ':') {
                return null;
            }
            host = s.substring(1, close);
            portStr = s.substring(close + 2);
        } else {
            int colon = s.lastIndexOf(':');
            if (colon <= 0 || colon == s.length() - 1) return null;
            host = s.substring(0, colon).trim();
            portStr = s.substring(colon + 1).trim();
        }
        if (host.isEmpty()) return null;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c <= ' ' || c == '/' || c == '\\') return null;
        }
        final int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            return null;
        }
        if (port < 1 || port > 65535) return null;
        return new String[]{host, Integer.toString(port)};
    }

    /**
     * True for addresses that can only be on a local network:
     * RFC1918, loopback, link-local, CGNAT (100.64/10, used by
     * some LANs / mesh VPNs) and IPv6 loopback/link-local/ULA.
     * Join targets resolving outside these ranges are refused —
     * the feature is LAN-only by design.
     */
    static boolean isLanAddress(String ip) {
        if (ip == null) return false;
        String s = ip.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.equals("::1")) return true;
        if (s.startsWith("fe80:") || s.startsWith("fe80::")) return true;
        if (s.startsWith("fc") || s.startsWith("fd")) {
            // fc00::/7 unique-local; require a ':' soon after so a
            // hostname starting with "fc" is not waved through.
            int colon = s.indexOf(':');
            if (colon > 0 && colon <= 4) return true;
        }
        String[] parts = s.split("\\.");
        if (parts.length != 4) return false;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                o[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return false;
            }
            if (o[i] < 0 || o[i] > 255) return false;
        }
        if (o[0] == 10) return true;
        if (o[0] == 127) return true;
        if (o[0] == 172 && o[1] >= 16 && o[1] <= 31) return true;
        if (o[0] == 192 && o[1] == 168) return true;
        if (o[0] == 169 && o[1] == 254) return true;
        if (o[0] == 100 && o[1] >= 64 && o[1] <= 127) return true;
        return false;
    }

    /**
     * Display name from the user or a peer: strip control
     * characters, collapse whitespace, cap at 32 chars, fall back
     * when empty. Peer-supplied names are untrusted input.
     */
    static String sanitizeName(String name, String fallback) {
        String s = name == null ? "" : name;
        StringBuilder sb = new StringBuilder();
        boolean lastSpace = true; // also trims leading space
        for (int i = 0; i < s.length()
                && sb.length() < MAX_NAME_CHARS; i++) {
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

    /** Short id for the NSD instance name "StarDock-<shortid>". */
    static String shortId(String uuid) {
        if (uuid == null) return "000000";
        String s = uuid.replace("-", "").toLowerCase(
                java.util.Locale.ROOT);
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < s.length() && sb.length() < 6; i++) {
            char c = s.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')) {
                sb.append(c);
            }
        }
        while (sb.length() < 6) sb.append('0');
        return sb.toString();
    }

    // ================================================================
    // Protocol v2: encryption, replay log, chunking (shared spec).
    //
    // Handshake: client hello v=2 carries caps + enc{suites:
    // ["P256-AES256GCM"], eph:<b64 uncompressed P-256 pubkey 65B>,
    // nonce:<b64 16B>, auth:"qr"|"code"|"none"}. The host replies
    // enc-hello with the same enc shape, then every later frame in
    // both directions is {"t":"enc","n":counter,"d":<b64
    // nonce12||ct+tag>} (AES-256-GCM, AAD "stardock-lan-v2",
    // counter strictly increasing per direction, replay rejected).
    // Keys: ECDH, HKDF-SHA256(ikm = shared || psk, salt =
    // clientNonce || hostNonce, info "stardock-lan-v2/c2h" and
    // ".../h2c"). psk is the 128-bit secret from the pairing QR
    // (stardock://join?...&s=<base64url 16B>, auth=qr, verified);
    // manual 4-digit code joins use auth=code with no psk
    // (encrypted but unverified); legacy v1 peers stay plaintext
    // and are labelled as such in the UI. The first encrypted
    // frame the client sends (enc-ack) proves psk possession to
    // the host before the seat is activated.
    // ================================================================

    /** Feature level; the wire "v" stays 1 on all platforms
     *  and v2 features negotiate via caps + hello enc. */
    static final int PROTOCOL_V2 = 2;
    static final String[] CAPS_V2 = {"resume", "sync-hook",
            "bye-reason", "enc", "replay-log", "chunk",
            "approve", "roles", "device-proof"};
    // "device-proof" (additive cap, wire v stays 1): hello
    // carries devicePub (b64 65B P-256 identity key) and the
    // sealed enc-ack carries deviceProof (ECDSA signature over
    // the handshake nonces). The host sends enc-hello only and
    // withholds welcome/roster/resumeToken/replay until that
    // proof verifies; trusted-device auto-admit, resume-seat
    // binding and block-list identity all key on the proven
    // fingerprint, never on a self-claimed deviceKey/id. Peers
    // without the cap keep the legacy flow (and its limits).

    // Social caps (additive, wire v stays 1): "approve" = nearby
    // one-tap join with host approval / trusted-device TOFU;
    // "roles" = player/spectator/display/controller with native
    // read-only enforcement for spectator+display. Spectators and
    // displays use a separate quota beyond MAX_ROOM_PEOPLE.
    static final String[] ROLES = {"player", "spectator",
            "display", "controller"};
    static final int MAX_SPECTATORS = 32;
    static final long APPROVE_TIMEOUT_MS = 30_000;
    static final int MAX_PENDING_APPROVALS = 8;
    /** Nearby-approve requests per source address per window
     *  (mirrors desktop _approveAttempts: 5 per 60s). Applies on
     *  top of the pairing-code cooldown, never instead of it. */
    static final int APPROVE_LIMIT = 5;
    /** Whole-room nearby-approve requests per window (mirrors
     *  desktop approveGlobalPerMinute: 60 per 60s), so rotating
     *  source addresses cannot flood the host prompt. */
    static final int APPROVE_GLOBAL_LIMIT = 60;
    static final long APPROVE_WINDOW_MS = 60_000;
    /** Spectator-delay queue bounds per member: delayed app
     *  messages beyond this are dropped, never queued (and
     *  never one thread per message). */
    static final int SPECTATOR_DELAY_MAX_MSGS = 512;
    static final int SPECTATOR_DELAY_MAX_BYTES = 4 * 1024 * 1024;
    /** Room templates: id -> {maxPlayers, resumeSeatMs,
     *  spectatorDelayMs}. Mirrors desktop/lan-social.js. */
    static final java.util.Map<String, long[]> TEMPLATES =
            new java.util.HashMap<>();
    static {
        TEMPLATES.put("quiz", new long[]{16, 90_000, 0});
        TEMPLATES.put("draw", new long[]{12, 180_000, 10_000});
        TEMPLATES.put("board", new long[]{8, 600_000, 15_000});
        TEMPLATES.put("vote", new long[]{16, 180_000, 0});
        TEMPLATES.put("class", new long[]{16, 600_000, 0});
        TEMPLATES.put("party", new long[]{16, 90_000, 0});
    }

    /**
     * Approve-path seat collision (lan-protocol §12.8): a
     * nearby-approve hello whose id is already an online member
     * (activated, or mid-admission pending its enc-ack) is
     * refused with wire code id_in_use — it must neither prompt
     * the host nor evict the live member. Away (resume-held)
     * seats do not count: they are not online, and reclaiming
     * one still needs the resume token / proven identity on
     * the resume path, which never reaches this check.
     * Mirrors desktop _handleHello/approveJoin and iOS HSLAN.
     */
    static boolean approveIdInUse(
            java.util.Collection<String> onlineIds,
            java.util.Collection<String> pendingAckIds,
            String peerId) {
        if (peerId == null || peerId.isEmpty()) return false;
        return (onlineIds != null && onlineIds.contains(peerId))
                || (pendingAckIds != null
                        && pendingAckIds.contains(peerId));
    }

    static String normalizeRole(String role) {
        if (role != null) {
            for (String r : ROLES) if (r.equals(role)) return r;
        }
        return "player";
    }

    static boolean isReadonlyRole(String role) {
        return "spectator".equals(role) || "display".equals(role);
    }

    /**
     * Role granted at join. Read-only roles (spectator/display)
     * may be self-selected — they only restrict the joiner.
     * "controller" is a writable role and is never self-granted:
     * it requires host consent (an approved nearby request whose
     * requested role the host saw, or a later host setRole).
     * Code/QR/trusted joins asking for controller get player.
     * Resume restores the seat's role instead of hello's.
     */
    static String grantedJoinRole(String requested,
                                  boolean hostApproved) {
        String role = normalizeRole(requested);
        if ("controller".equals(role) && !hostApproved) {
            return "player";
        }
        return role;
    }

    /**
     * Replay floor for a joining member, or -1 for no replay.
     * Only a resumed seat replays, and never history from
     * before that member first joined (joinSeq = room seq at
     * first activation): a fresh joiner presenting lastSeq=0
     * must not harvest pre-join history (broadcast or directed
     * to a peerId it merely claims). Fresh joins sync via the
     * host page's snapshot hook instead.
     */
    static long replayFromSeq(boolean resumed, long joinSeq,
                              long lastSeq) {
        if (!resumed) return -1;
        long floor = Math.max(0, joinSeq);
        if (lastSeq > floor) floor = lastSeq;
        return floor;
    }

    /** Per-address + whole-room nearby-approve request limiter
     *  (sliding window, bounded table). Every approve attempt
     *  is counted here BEFORE the caller judges allowApprove /
     *  trusted / pending capacity, so disabled, blocked-by-
     *  policy and trusted attempts all spend quota exactly as
     *  on desktop (_noteApproveAttempt). A refused attempt
     *  (either cap full) records nothing, mirroring desktop. */
    static final class ApproveRateLimiter {
        private final Map<String, ArrayDeque<Long>> byIp =
                new HashMap<>();
        private final ArrayDeque<Long> global = new ArrayDeque<>();

        synchronized boolean tryAcquire(String ip, long nowMs) {
            ArrayDeque<Long> hits = byIp.get(ip);
            if (hits == null) {
                if (byIp.size() >= MAX_CODE_LIMITER_IPS) {
                    prune(nowMs);
                }
                if (byIp.size() >= MAX_CODE_LIMITER_IPS) {
                    return false; // table full: refuse, stay bounded
                }
                hits = new ArrayDeque<>();
                byIp.put(ip, hits);
            }
            while (!hits.isEmpty()
                    && nowMs - hits.peekFirst() >= APPROVE_WINDOW_MS) {
                hits.pollFirst();
            }
            while (!global.isEmpty()
                    && nowMs - global.peekFirst()
                            >= APPROVE_WINDOW_MS) {
                global.pollFirst();
            }
            if (hits.size() >= APPROVE_LIMIT
                    || global.size() >= APPROVE_GLOBAL_LIMIT) {
                return false;
            }
            hits.addLast(nowMs);
            global.addLast(nowMs);
            return true;
        }

        private void prune(long nowMs) {
            Iterator<ArrayDeque<Long>> it =
                    byIp.values().iterator();
            while (it.hasNext()) {
                ArrayDeque<Long> hits = it.next();
                while (!hits.isEmpty() && nowMs - hits.peekFirst()
                        >= APPROVE_WINDOW_MS) {
                    hits.pollFirst();
                }
                if (hits.isEmpty()) it.remove();
            }
        }

        synchronized void clear() {
            byIp.clear();
            global.clear();
        }
    }

    /**
     * Bounded spectator-delay queue for one member. offer()
     * returns the due time (monotonic, so delivery order is
     * FIFO even under bursts) or -1 when the message/byte bound
     * is hit and the message must be dropped. One shared
     * scheduler drains queues; threads never scale with
     * message count.
     */
    static final class SpectatorDelayQueue {
        static final class Entry {
            final long dueMs;
            final String json;
            final int bytes;

            Entry(long dueMs, String json, int bytes) {
                this.dueMs = dueMs;
                this.json = json;
                this.bytes = bytes;
            }
        }

        private final ArrayDeque<Entry> queue = new ArrayDeque<>();
        private long queuedBytes = 0;
        private long lastDueMs = 0;

        synchronized long offer(String json, long nowMs,
                                long delayMs) {
            int bytes = json.getBytes(
                    StandardCharsets.UTF_8).length;
            if (queue.size() >= SPECTATOR_DELAY_MAX_MSGS
                    || queuedBytes + bytes
                    > SPECTATOR_DELAY_MAX_BYTES) {
                return -1;
            }
            long due = Math.max(nowMs + Math.max(0, delayMs),
                    lastDueMs);
            lastDueMs = due;
            queue.addLast(new Entry(due, json, bytes));
            queuedBytes += bytes;
            return due;
        }

        /** All entries due at or before nowMs, in FIFO order. */
        synchronized List<Entry> pollDue(long nowMs) {
            List<Entry> out = new ArrayList<>();
            while (!queue.isEmpty()
                    && queue.peekFirst().dueMs <= nowMs) {
                Entry e = queue.pollFirst();
                queuedBytes -= e.bytes;
                out.add(e);
            }
            if (queue.isEmpty()) lastDueMs = 0;
            return out;
        }

        synchronized int size() {
            return queue.size();
        }

        /** Due time of the head entry, or -1 when empty. */
        synchronized long nextDueMs() {
            return queue.isEmpty() ? -1
                    : queue.peekFirst().dueMs;
        }

        synchronized long queuedBytes() {
            return queuedBytes;
        }

        synchronized void clear() {
            queue.clear();
            queuedBytes = 0;
            lastDueMs = 0;
        }
    }

    /** Device fingerprint for approve TOFU/block lists: first
     *  32 hex chars of SHA-256(deviceKey). Never in mDNS TXT. */
    static String deviceFingerprint(String deviceKey) {
        return fingerprintOfBytes((deviceKey == null ? ""
                : deviceKey).getBytes(StandardCharsets.UTF_8));
    }

    /** First 32 hex chars of SHA-256(raw): the shared
     *  fingerprint shape for legacy deviceKey and devicePub. */
    static String fingerprintOfBytes(byte[] raw) {
        try {
            byte[] digest = java.security.MessageDigest
                    .getInstance("SHA-256").digest(raw);
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ---- Device identity proof ("device-proof" cap). The
    // identity keypair is persistent per device; hello carries
    // only devicePub, and possession is proven by an ECDSA
    // signature inside the sealed enc-ack over both handshake
    // nonces + peerId, so a sniffed fingerprint/id/resumeToken
    // cannot be replayed into another session.

    static java.security.KeyPair generateDeviceKeyPair(
            SecureRandom random) throws Exception {
        java.security.KeyPairGenerator gen =
                java.security.KeyPairGenerator.getInstance("EC");
        gen.initialize(new java.security.spec.ECGenParameterSpec(
                "secp256r1"), random);
        return gen.generateKeyPair();
    }

    static String devicePublicB64(
            java.security.PublicKey key) {
        return b64(encodePublicKey(key));
    }

    /** Fingerprint of a devicePub, or "" when malformed /
     *  off-curve (never trust an unvalidated point). */
    static String deviceFingerprintForPublicB64(String pubB64) {
        byte[] raw = unb64(pubB64);
        if (raw == null) return "";
        try {
            decodePublicKey(raw);
        } catch (Exception e) {
            return "";
        }
        return fingerprintOfBytes(raw);
    }

    static byte[] deviceProofTranscript(String peerId,
                                        String clientNonceB64,
                                        String hostNonceB64) {
        return ("stardock-lan-device-proof/v1|" + peerId + "|"
                + clientNonceB64 + "|" + hostNonceB64)
                .getBytes(StandardCharsets.UTF_8);
    }

    static String signDeviceProof(
            java.security.PrivateKey key, byte[] transcript)
            throws Exception {
        java.security.Signature sig =
                java.security.Signature.getInstance(
                        "SHA256withECDSA");
        sig.initSign(key);
        sig.update(transcript);
        return b64(sig.sign());
    }

    static boolean verifyDeviceProof(String pubB64,
                                     byte[] transcript,
                                     String proofB64) {
        try {
            byte[] raw = unb64(pubB64);
            byte[] proof = unb64(proofB64);
            if (raw == null || proof == null
                    || proof.length == 0 || proof.length > 128) {
                return false;
            }
            java.security.Signature sig =
                    java.security.Signature.getInstance(
                            "SHA256withECDSA");
            sig.initVerify(decodePublicKey(raw));
            sig.update(transcript);
            return sig.verify(proof);
        } catch (Throwable e) {
            return false;
        }
    }
    static final String ENC_SUITE = "P256-AES256GCM";
    static final String ENC_AAD = "stardock-lan-v2";
    static final int ENC_NONCE_BYTES = 16;   // handshake nonce
    static final int ENC_GCM_NONCE_BYTES = 12;
    static final int PSK_BYTES = 16;         // 128-bit QR secret
    /** Replay-log ring bounds (host side). */
    static final int REPLAY_LOG_MAX_ENTRIES = 500;
    static final int REPLAY_LOG_MAX_BYTES = 2 * 1024 * 1024;
    /** Chunking: raw envelope bytes per chunk frame (base64 in
     *  "data"); reassembled envelope cap; chunks per envelope. */
    static final int CHUNK_RAW_BYTES = 96 * 1024;
    static final int CHUNK_MAX_TOTAL = 128;
    static final int CHUNK_MAX_ASSEMBLED_BYTES = 8 * 1024 * 1024;
    static final int CHUNK_MAX_CONCURRENT = 4;
    static final long CHUNK_ASSEMBLY_TTL_MS = 30_000;
    /** Global reassembly budget across ALL connections (host
     *  members + our host link): per-connection caps alone
     *  allow 32 conns x 4 assemblies x 8MB. Reserved bytes are
     *  released on completion, expiry, rejection or close. */
    static final int CHUNK_GLOBAL_BUDGET_BYTES = 32 * 1024 * 1024;
    /** Page send cap; larger snapshots travel as chunk frames. */
    static final int MAX_PAGE_MSG_BYTES = 2 * 1024 * 1024;
    /** Plaintext envelope above this is chunked (when the peer
     *  advertised "chunk") so the enc frame stays under the
     *  256KB line cap after base64 expansion. */
    static final int CHUNK_THRESHOLD_BYTES = 150 * 1024;

    static String b64(byte[] raw) {
        return java.util.Base64.getEncoder().encodeToString(raw);
    }

    /** Strict standard-base64 decode; null on any malformation. */
    static byte[] unb64(String s) {
        if (s == null || s.length() > 512 * 1024) return null;
        try {
            return java.util.Base64.getDecoder().decode(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Pairing-QR secret: base64url without padding, 16 bytes. */
    static String encodeSecret(byte[] psk) {
        return java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(psk);
    }

    static byte[] decodeSecret(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.length() != 22) return null; // 16B unpadded b64url
        try {
            byte[] raw = java.util.Base64.getUrlDecoder().decode(t);
            return raw.length == PSK_BYTES ? raw : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static byte[] generateSecret(SecureRandom random) {
        byte[] raw = new byte[PSK_BYTES];
        random.nextBytes(raw);
        return raw;
    }

    // ---- P-256 parameters (secp256r1), spelled out so key specs
    // behave identically on Android (Conscrypt) and desktop JVMs.
    private static final java.math.BigInteger P256_P =
            new java.math.BigInteger("ffffffff000000010000000000000000"
                    + "00000000ffffffffffffffffffffffff", 16);
    private static final java.math.BigInteger P256_B =
            new java.math.BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc"
                    + "651d06b0cc53b0f63bce3c3e27d2604b", 16);
    private static final java.math.BigInteger P256_N =
            new java.math.BigInteger("ffffffff00000000ffffffffffffffff"
                    + "bce6faada7179e84f3b9cac2fc632551", 16);

    static java.security.spec.ECParameterSpec p256Params() {
        java.security.spec.EllipticCurve curve =
                new java.security.spec.EllipticCurve(
                        new java.security.spec.ECFieldFp(P256_P),
                        P256_P.subtract(java.math.BigInteger.valueOf(3)),
                        P256_B);
        java.security.spec.ECPoint g = new java.security.spec.ECPoint(
                new java.math.BigInteger("6b17d1f2e12c4247f8bce6e563a440f2"
                        + "77037d812deb33a0f4a13945d898c296", 16),
                new java.math.BigInteger("4fe342e2fe1a7f9b8ee7eb4a7c0f9e1"
                        + "62bce33576b315ececbb6406837bf51f5", 16));
        return new java.security.spec.ECParameterSpec(
                curve, g, P256_N, 1);
    }

    /** Uncompressed point encoding 0x04 || X(32) || Y(32). */
    static byte[] encodePublicKey(java.security.PublicKey key) {
        java.security.interfaces.ECPublicKey ec =
                (java.security.interfaces.ECPublicKey) key;
        byte[] out = new byte[65];
        out[0] = 0x04;
        byte[] x = fixed32(ec.getW().getAffineX());
        byte[] y = fixed32(ec.getW().getAffineY());
        System.arraycopy(x, 0, out, 1, 32);
        System.arraycopy(y, 0, out, 33, 32);
        return out;
    }

    private static byte[] fixed32(java.math.BigInteger v) {
        byte[] raw = v.toByteArray();
        byte[] out = new byte[32];
        int src = Math.max(0, raw.length - 32);
        int len = Math.min(32, raw.length);
        System.arraycopy(raw, src, out, 32 - len, len);
        return out;
    }

    /**
     * Parse + validate a peer ephemeral public key. Rejects
     * anything but a 65-byte uncompressed point actually on
     * P-256 (invalid-curve points must never reach ECDH).
     */
    static java.security.PublicKey decodePublicKey(byte[] raw)
            throws Exception {
        if (raw == null || raw.length != 65 || raw[0] != 0x04) {
            throw new IllegalArgumentException("bad eph key");
        }
        java.math.BigInteger x = new java.math.BigInteger(1,
                java.util.Arrays.copyOfRange(raw, 1, 33));
        java.math.BigInteger y = new java.math.BigInteger(1,
                java.util.Arrays.copyOfRange(raw, 33, 65));
        if (x.signum() < 0 || y.signum() < 0
                || x.compareTo(P256_P) >= 0
                || y.compareTo(P256_P) >= 0) {
            throw new IllegalArgumentException("eph out of field");
        }
        // y^2 == x^3 - 3x + b (mod p)
        java.math.BigInteger lhs = y.modPow(
                java.math.BigInteger.valueOf(2), P256_P);
        java.math.BigInteger rhs = x.modPow(
                java.math.BigInteger.valueOf(3), P256_P)
                .subtract(x.multiply(
                        java.math.BigInteger.valueOf(3)))
                .add(P256_B).mod(P256_P);
        if (!lhs.equals(rhs)) {
            throw new IllegalArgumentException("eph not on curve");
        }
        java.security.spec.ECPublicKeySpec spec =
                new java.security.spec.ECPublicKeySpec(
                        new java.security.spec.ECPoint(x, y),
                        p256Params());
        return java.security.KeyFactory.getInstance("EC")
                .generatePublic(spec);
    }

    /** ECDH shared secret normalised to the 32-byte X coordinate
     *  (some providers trim leading zero bytes). */
    static byte[] ecdh(java.security.PrivateKey mine,
                       java.security.PublicKey peer) throws Exception {
        javax.crypto.KeyAgreement ka =
                javax.crypto.KeyAgreement.getInstance("ECDH");
        ka.init(mine);
        ka.doPhase(peer, true);
        byte[] secret = ka.generateSecret();
        if (secret.length == 32) return secret;
        if (secret.length > 32) {
            // Defensive: keep the low 32 bytes (X coordinate).
            return java.util.Arrays.copyOfRange(
                    secret, secret.length - 32, secret.length);
        }
        byte[] out = new byte[32];
        System.arraycopy(secret, 0, out, 32 - secret.length,
                secret.length);
        return out;
    }

    /** HKDF-SHA256 (RFC 5869), one expand block is all we need
     *  but the loop is general. */
    static byte[] hkdfSha256(byte[] ikm, byte[] salt, byte[] info,
                             int length) throws Exception {
        javax.crypto.Mac mac =
                javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(
                salt == null || salt.length == 0
                        ? new byte[32] : salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        ByteArrayOutputStream okm = new ByteArrayOutputStream();
        byte[] t = new byte[0];
        for (int i = 1; okm.size() < length; i++) {
            mac.init(new javax.crypto.spec.SecretKeySpec(
                    prk, "HmacSHA256"));
            mac.update(t);
            if (info != null) mac.update(info);
            mac.update((byte) i);
            t = mac.doFinal();
            okm.write(t);
        }
        return java.util.Arrays.copyOf(okm.toByteArray(), length);
    }

    /**
     * Directional session keys {clientToHost, hostToClient} per
     * the v2 spec: ikm = shared || psk (psk empty when the join
     * was not QR-verified), salt = clientNonce || hostNonce.
     */
    static byte[][] deriveSessionKeys(byte[] shared, byte[] psk,
                                      byte[] clientNonce,
                                      byte[] hostNonce)
            throws Exception {
        ByteArrayOutputStream ikm = new ByteArrayOutputStream();
        ikm.write(shared);
        if (psk != null) ikm.write(psk);
        ByteArrayOutputStream salt = new ByteArrayOutputStream();
        salt.write(clientNonce);
        salt.write(hostNonce);
        byte[] c2h = hkdfSha256(ikm.toByteArray(),
                salt.toByteArray(),
                "stardock-lan-v2/c2h".getBytes(
                        StandardCharsets.UTF_8), 32);
        byte[] h2c = hkdfSha256(ikm.toByteArray(),
                salt.toByteArray(),
                "stardock-lan-v2/h2c".getBytes(
                        StandardCharsets.UTF_8), 32);
        return new byte[][]{c2h, h2c};
    }

    /** One ephemeral handshake side (client or host). */
    static final class EncHandshake {
        final java.security.KeyPair keyPair;
        final byte[] nonce;

        EncHandshake(SecureRandom random) throws Exception {
            java.security.KeyPairGenerator gen =
                    java.security.KeyPairGenerator.getInstance("EC");
            gen.initialize(new java.security.spec.ECGenParameterSpec(
                    "secp256r1"), random);
            keyPair = gen.generateKeyPair();
            nonce = new byte[ENC_NONCE_BYTES];
            random.nextBytes(nonce);
        }

        String ephBase64() {
            return b64(encodePublicKey(keyPair.getPublic()));
        }

        String nonceBase64() {
            return b64(nonce);
        }

        /**
         * Finish against the peer's enc block. psk may be null
         * (auth code/none). Throws on any malformed peer value —
         * callers treat that as a failed handshake, never as a
         * plaintext downgrade.
         */
        EncSession finish(String peerEphB64, String peerNonceB64,
                          byte[] psk, boolean iAmClient,
                          SecureRandom random) throws Exception {
            byte[] peerEph = unb64(peerEphB64);
            byte[] peerNonce = unb64(peerNonceB64);
            if (peerNonce == null
                    || peerNonce.length != ENC_NONCE_BYTES) {
                throw new IllegalArgumentException("bad enc nonce");
            }
            java.security.PublicKey peerKey =
                    decodePublicKey(peerEph);
            byte[] shared = ecdh(keyPair.getPrivate(), peerKey);
            byte[] clientNonce = iAmClient ? nonce : peerNonce;
            byte[] hostNonce = iAmClient ? peerNonce : nonce;
            byte[][] keys = deriveSessionKeys(
                    shared, psk, clientNonce, hostNonce);
            return new EncSession(
                    iAmClient ? keys[0] : keys[1],
                    iAmClient ? keys[1] : keys[0], random);
        }
    }

    /** One sealed frame: {"t":"enc","n":counter,"d":...}. */
    static final class EncFrame {
        final long counter;
        final String data; // b64 nonce12 || ciphertext+tag

        EncFrame(long counter, String data) {
            this.counter = counter;
            this.data = data;
        }
    }

    /**
     * AES-256-GCM frame sealer/opener for one connection.
     * Counters start at 1 and must strictly increase; a replayed
     * or reordered counter is rejected before decryption, and a
     * failed tag never advances the receive counter.
     */
    static final class EncSession {
        private final javax.crypto.spec.SecretKeySpec sendKey;
        private final javax.crypto.spec.SecretKeySpec recvKey;
        private final SecureRandom random;
        private long sendCounter = 0;
        private long recvCounter = 0;

        EncSession(byte[] sendKeyBytes, byte[] recvKeyBytes,
                   SecureRandom random) {
            this.sendKey = new javax.crypto.spec.SecretKeySpec(
                    sendKeyBytes, "AES");
            this.recvKey = new javax.crypto.spec.SecretKeySpec(
                    recvKeyBytes, "AES");
            this.random = random;
        }

        synchronized EncFrame seal(String plaintext) throws Exception {
            // Deterministic nonce per docs/lan-protocol.md:
            // 4 zero bytes || counter BE64, counter from 1.
            // Receiver re-derives it, authenticating the counter.
            return sealWithNonce(plaintext,
                    encNonce(sendCounter + 1));
        }

        static byte[] encNonce(long counter) {
            byte[] nonce = new byte[ENC_GCM_NONCE_BYTES];
            for (int i = 0; i < 8; i++) {
                nonce[11 - i] = (byte) (counter >>> (8 * i));
            }
            return nonce;
        }

        /** Fixed-nonce seal, for test vectors only. */
        synchronized EncFrame sealWithNonce(String plaintext,
                                            byte[] nonce)
                throws Exception {
            javax.crypto.Cipher cipher = javax.crypto.Cipher
                    .getInstance("AES/GCM/NoPadding");
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, sendKey,
                    new javax.crypto.spec.GCMParameterSpec(
                            128, nonce));
            cipher.updateAAD(ENC_AAD.getBytes(
                    StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(plaintext.getBytes(
                    StandardCharsets.UTF_8));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(nonce);
            out.write(ct);
            return new EncFrame(++sendCounter,
                    b64(out.toByteArray()));
        }

        synchronized String open(long counter, String dataB64)
                throws Exception {
            if (counter <= recvCounter) {
                throw new IllegalArgumentException(
                        "enc counter replay");
            }
            byte[] raw = unb64(dataB64);
            if (raw == null || raw.length
                    < ENC_GCM_NONCE_BYTES + 16) {
                throw new IllegalArgumentException("bad enc frame");
            }
            byte[] nonce = java.util.Arrays.copyOfRange(
                    raw, 0, ENC_GCM_NONCE_BYTES);
            if (!java.util.Arrays.equals(nonce, encNonce(counter))) {
                throw new IllegalArgumentException(
                        "enc nonce/counter mismatch");
            }
            javax.crypto.Cipher cipher = javax.crypto.Cipher
                    .getInstance("AES/GCM/NoPadding");
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, recvKey,
                    new javax.crypto.spec.GCMParameterSpec(
                            128, nonce));
            cipher.updateAAD(ENC_AAD.getBytes(
                    StandardCharsets.UTF_8));
            byte[] pt = cipher.doFinal(raw, ENC_GCM_NONCE_BYTES,
                    raw.length - ENC_GCM_NONCE_BYTES);
            recvCounter = counter;
            return new String(pt, StandardCharsets.UTF_8);
        }

        synchronized long sendCounter() {
            return sendCounter;
        }

        synchronized long recvCounter() {
            return recvCounter;
        }
    }

    /**
     * Host-side replay log: every routed application message gets
     * the next monotonic seq and is kept in a ring of at most
     * REPLAY_LOG_MAX_ENTRIES / REPLAY_LOG_MAX_BYTES. A resuming
     * member presents lastSeq; entries after it that the member
     * would have received are replayed, or null is returned when
     * the gap reaches outside the ring (caller answers
     * need_snapshot instead).
     */
    static final class ReplayLog {
        static final class Entry {
            final long seq;
            final String envelope; // full msg JSON, seq included
            final String toId;     // "" = broadcast
            final String fromId;
            final int bytes;

            Entry(long seq, String envelope, String toId,
                  String fromId) {
                this.seq = seq;
                this.envelope = envelope;
                this.toId = toId == null ? "" : toId;
                this.fromId = fromId == null ? "" : fromId;
                this.bytes = envelope.getBytes(
                        StandardCharsets.UTF_8).length;
            }

            boolean visibleTo(String peerId) {
                if (!toId.isEmpty()) return toId.equals(peerId);
                return !fromId.equals(peerId);
            }
        }

        private final ArrayDeque<Entry> ring = new ArrayDeque<>();
        private long currentSeq = 0;
        private long ringBytes = 0;

        synchronized long nextSeq() {
            return ++currentSeq;
        }

        synchronized long currentSeq() {
            return currentSeq;
        }

        synchronized void append(Entry entry) {
            ring.addLast(entry);
            ringBytes += entry.bytes;
            while (ring.size() > REPLAY_LOG_MAX_ENTRIES
                    || (ringBytes > REPLAY_LOG_MAX_BYTES
                    && ring.size() > 1)) {
                ringBytes -= ring.pollFirst().bytes;
            }
        }

        synchronized void clear() {
            ring.clear();
            ringBytes = 0;
            currentSeq = 0;
        }

        synchronized int size() {
            return ring.size();
        }

        /**
         * Entries with seq &gt; lastSeq visible to peerId, in
         * order; empty when already current; null when lastSeq
         * falls outside the retained window (too old, or ahead
         * of this room — e.g. the host restarted) so the caller
         * must answer need_snapshot.
         */
        synchronized List<Entry> since(long lastSeq, String peerId) {
            if (lastSeq > currentSeq) return null;
            if (lastSeq == currentSeq) return new ArrayList<>();
            Entry oldest = ring.peekFirst();
            if (oldest == null || lastSeq < oldest.seq - 1) {
                return null;
            }
            List<Entry> out = new ArrayList<>();
            for (Entry e : ring) {
                if (e.seq > lastSeq && e.visibleTo(peerId)) {
                    out.add(e);
                }
            }
            return out;
        }
    }

    /** Client-side seq de-duplication: accept only seq values
     *  newer than everything already delivered to the page. */
    static final class SeqDedup {
        private long last = 0;

        synchronized boolean accept(long seq) {
            if (seq <= 0) return true; // legacy peer, no seq
            if (seq <= last) return false;
            last = seq;
            return true;
        }

        synchronized long last() {
            return last;
        }

        /** Floor from welcome / need_snapshot: anything at or
         *  below seq is already reflected in the snapshot. */
        synchronized void advanceTo(long seq) {
            if (seq > last) last = seq;
        }

        synchronized void reset() {
            last = 0;
        }
    }

    /** One chunk frame's fields: {"t":"chunk","id","idx",
     *  "total","data"} with data = base64 envelope slice. */
    static final class Chunk {
        final String id;
        final int idx;
        final int total;
        final String data;

        Chunk(String id, int idx, int total, String data) {
            this.id = id;
            this.idx = idx;
            this.total = total;
            this.data = data;
        }
    }

    /** Split one envelope JSON into chunk frames. */
    static List<Chunk> splitChunks(String envelope, String id) {
        byte[] raw = envelope.getBytes(StandardCharsets.UTF_8);
        int total = Math.max(1, (raw.length + CHUNK_RAW_BYTES - 1)
                / CHUNK_RAW_BYTES);
        List<Chunk> out = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            int from = i * CHUNK_RAW_BYTES;
            int to = Math.min(raw.length, from + CHUNK_RAW_BYTES);
            out.add(new Chunk(id, i, total, b64(
                    java.util.Arrays.copyOfRange(raw, from, to))));
        }
        return out;
    }

    /**
     * Reassembles chunk frames from one peer. Bounded: at most
     * CHUNK_MAX_CONCURRENT assemblies, CHUNK_MAX_TOTAL chunks
     * each, CHUNK_MAX_ASSEMBLED_BYTES total, stale assemblies
     * expire. Inconsistent frames (changing total, conflicting
     * duplicate, oversize) drop that assembly and throw.
     */
    /** Shared chunk-reassembly byte budget. */
    static final class ChunkBudget {
        private final long limitBytes;
        private long reservedBytes = 0;

        ChunkBudget(long limitBytes) {
            this.limitBytes = limitBytes;
        }

        synchronized boolean tryReserve(long bytes) {
            if (bytes < 0
                    || reservedBytes + bytes > limitBytes) {
                return false;
            }
            reservedBytes += bytes;
            return true;
        }

        synchronized void release(long bytes) {
            reservedBytes = Math.max(0, reservedBytes - bytes);
        }

        synchronized long reservedBytes() {
            return reservedBytes;
        }
    }

    static final class ChunkAssembler {
        private static final class Assembly {
            final int total;
            final byte[][] parts;
            int have = 0;
            long bytes = 0;
            long updatedAtMs;

            Assembly(int total, long nowMs) {
                this.total = total;
                this.parts = new byte[total][];
                this.updatedAtMs = nowMs;
            }
        }

        private final Map<String, Assembly> byId = new HashMap<>();
        private final ChunkBudget budget;
        private long reservedBytes = 0;

        ChunkAssembler() {
            this(new ChunkBudget(CHUNK_GLOBAL_BUDGET_BYTES));
        }

        ChunkAssembler(ChunkBudget budget) {
            this.budget = budget;
        }

        /** Bytes this assembler currently holds against the
         *  shared budget. */
        synchronized long reservedBytes() {
            return reservedBytes;
        }

        private void drop(String id) {
            Assembly a = byId.remove(id);
            if (a != null && a.bytes > 0) {
                budget.release(a.bytes);
                reservedBytes -= a.bytes;
            }
        }

        /** Completed envelope JSON, or null while incomplete. */
        synchronized String accept(Chunk chunk, long nowMs) {
            if (chunk == null || chunk.id == null
                    || chunk.id.isEmpty()
                    || chunk.id.length() > 64
                    || chunk.total < 1
                    || chunk.total > CHUNK_MAX_TOTAL
                    || chunk.idx < 0 || chunk.idx >= chunk.total) {
                throw new IllegalArgumentException("bad chunk");
            }
            byte[] part = unb64(chunk.data);
            if (part == null || part.length > CHUNK_RAW_BYTES) {
                throw new IllegalArgumentException("bad chunk data");
            }
            purgeExpired(nowMs);
            Assembly a = byId.get(chunk.id);
            if (a == null) {
                if (byId.size() >= CHUNK_MAX_CONCURRENT) {
                    throw new IllegalArgumentException(
                            "too many chunk assemblies");
                }
                a = new Assembly(chunk.total, nowMs);
                byId.put(chunk.id, a);
            }
            if (a.total != chunk.total) {
                drop(chunk.id);
                throw new IllegalArgumentException(
                        "chunk total changed");
            }
            a.updatedAtMs = nowMs;
            if (a.parts[chunk.idx] != null) {
                if (!java.util.Arrays.equals(
                        a.parts[chunk.idx], part)) {
                    drop(chunk.id);
                    throw new IllegalArgumentException(
                            "conflicting chunk duplicate");
                }
                return null; // exact duplicate: harmless
            }
            if (a.bytes + part.length
                    > CHUNK_MAX_ASSEMBLED_BYTES) {
                drop(chunk.id);
                throw new IllegalArgumentException(
                        "chunk assembly too large");
            }
            if (!budget.tryReserve(part.length)) {
                drop(chunk.id);
                throw new IllegalArgumentException(
                        "chunk global budget exhausted");
            }
            reservedBytes += part.length;
            a.parts[chunk.idx] = part;
            a.have++;
            a.bytes += part.length;
            if (a.have < a.total) return null;
            drop(chunk.id); // releases the budget reservation
            ByteArrayOutputStream out = new ByteArrayOutputStream(
                    (int) a.bytes);
            for (byte[] p : a.parts) {
                out.write(p, 0, p.length);
            }
            return new String(out.toByteArray(),
                    StandardCharsets.UTF_8);
        }

        synchronized void purgeExpired(long nowMs) {
            Iterator<Map.Entry<String, Assembly>> it =
                    byId.entrySet().iterator();
            while (it.hasNext()) {
                Assembly a = it.next().getValue();
                if (nowMs - a.updatedAtMs
                        > CHUNK_ASSEMBLY_TTL_MS) {
                    it.remove();
                    if (a.bytes > 0) {
                        budget.release(a.bytes);
                        reservedBytes -= a.bytes;
                    }
                }
            }
        }

        synchronized int pending() {
            return byId.size();
        }

        synchronized void clear() {
            for (Assembly a : byId.values()) {
                if (a.bytes > 0) budget.release(a.bytes);
            }
            byId.clear();
            reservedBytes = 0;
        }
    }
}
