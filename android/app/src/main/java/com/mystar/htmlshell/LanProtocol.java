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
 * protocol v1 (shared with iOS): newline-delimited JSON over TCP,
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

            Seat(String id, String name, String token,
                 long expiresAtMs) {
                this.id = id;
                this.name = name;
                this.token = token;
                this.expiresAtMs = expiresAtMs;
            }
        }

        private final Map<String, Seat> byId = new HashMap<>();

        synchronized void reserve(Seat seat) {
            byId.put(seat.id, seat);
        }

        /** Claim by id + token; null when unknown/expired/wrong. */
        synchronized Seat claim(String id, String token,
                                long nowMs) {
            Seat seat = live(id, nowMs);
            if (seat == null || token == null
                    || !codeEquals(seat.token, token)) {
                return null;
            }
            byId.remove(id);
            return seat;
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
}
