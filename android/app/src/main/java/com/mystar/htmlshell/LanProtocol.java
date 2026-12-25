/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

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
        for (int i = 0; i < s.length() && sb.length() < 32; i++) {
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
