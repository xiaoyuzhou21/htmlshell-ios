/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Desktop-JVM tests for the LAN protocol v1/v2 pure logic:
 * line framing with the 256KB cap, pairing codes, manual
 * host:port parsing, LAN-only address checks and name/id
 * sanitising. Socket/NSD behaviour needs real devices on one
 * Wi-Fi (see TESTING.md); it is not covered here.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/LanProtocol.java \
 *        tests/LanProtocolTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.LanProtocolTest
 */
public class LanProtocolTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(
                    s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String hex(byte[] raw) {
        StringBuilder sb = new StringBuilder();
        for (byte b : raw) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static ByteArrayInputStream in(String s) {
        return new ByteArrayInputStream(
                s.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        // ---- line framing
        ByteArrayInputStream two = in("{\"t\":\"ping\"}\n{\"t\":\"pong\"}\n");
        check("{\"t\":\"ping\"}".equals(
                LanProtocol.readLineLimited(two, 1024)), "line 1");
        check("{\"t\":\"pong\"}".equals(
                LanProtocol.readLineLimited(two, 1024)), "line 2");
        check(LanProtocol.readLineLimited(two, 1024) == null,
                "clean EOF is null");
        check("abc".equals(LanProtocol.readLineLimited(
                in("abc\r\n"), 1024)), "CRLF stripped");
        check("partial".equals(LanProtocol.readLineLimited(
                in("partial"), 1024)), "partial line at EOF");
        check("".equals(LanProtocol.readLineLimited(in("\n"), 1024)),
                "empty line");
        check("星坞".equals(LanProtocol.readLineLimited(
                in("星坞\n"), 1024)), "UTF-8 round-trip");

        // Cap is in bytes: 6 bytes of UTF-8 over a 5-byte cap fails.
        boolean threw = false;
        try {
            LanProtocol.readLineLimited(in("星坞\n"), 5);
        } catch (LanProtocol.LineTooLongException e) {
            threw = true;
        }
        check(threw, "byte cap enforced (UTF-8)");
        check("12345".equals(LanProtocol.readLineLimited(
                in("12345\n"), 5)), "exactly at cap passes");
        threw = false;
        try {
            LanProtocol.readLineLimited(in("123456\n"), 5);
        } catch (LanProtocol.LineTooLongException e) {
            threw = true;
        }
        check(threw, "one byte over cap fails");
        check(LanProtocol.MAX_LINE_BYTES == 256 * 1024,
                "cap is 256KB");

        // ---- pairing codes
        SecureRandom rnd = new SecureRandom();
        boolean allValid = true;
        for (int i = 0; i < 500; i++) {
            if (!LanProtocol.isValidCode(
                    LanProtocol.generateCode(rnd))) {
                allValid = false;
            }
        }
        check(allValid, "generated codes are 4 digits");
        check(LanProtocol.isValidCode("0000"), "0000 valid");
        check(!LanProtocol.isValidCode("123"), "3 digits invalid");
        check(!LanProtocol.isValidCode("12345"), "5 digits invalid");
        check(!LanProtocol.isValidCode("12a4"), "letters invalid");
        check(!LanProtocol.isValidCode(null), "null code invalid");
        check(LanProtocol.codeEquals("1234", "1234"), "code equal");
        check(!LanProtocol.codeEquals("1234", "1235"), "code differ");
        check(!LanProtocol.codeEquals("1234", "123"), "code length");
        check(!LanProtocol.codeEquals(null, "1234"), "code null");

        // ---- manual host:port
        String[] hp = LanProtocol.parseHostPort("192.168.1.5:54321");
        check(hp != null && hp[0].equals("192.168.1.5")
                && hp[1].equals("54321"), "ipv4 host:port");
        hp = LanProtocol.parseHostPort(" 10.0.0.2:80 ");
        check(hp != null && hp[0].equals("10.0.0.2"), "trimmed");
        hp = LanProtocol.parseHostPort("[fe80::1]:9000");
        check(hp != null && hp[0].equals("fe80::1")
                && hp[1].equals("9000"), "bracketed ipv6");
        check(LanProtocol.parseHostPort("192.168.1.5") == null,
                "missing port");
        check(LanProtocol.parseHostPort("192.168.1.5:0") == null,
                "port 0");
        check(LanProtocol.parseHostPort("192.168.1.5:65536") == null,
                "port too big");
        check(LanProtocol.parseHostPort("192.168.1.5:abc") == null,
                "port not numeric");
        check(LanProtocol.parseHostPort(":9000") == null, "empty host");
        check(LanProtocol.parseHostPort("") == null, "empty input");
        check(LanProtocol.parseHostPort(null) == null, "null input");
        check(LanProtocol.parseHostPort("a b:9000") == null,
                "space in host");

        // ---- LAN-only addresses
        check(LanProtocol.isLanAddress("192.168.1.5"), "192.168 LAN");
        check(LanProtocol.isLanAddress("10.0.2.15"), "10/8 LAN");
        check(LanProtocol.isLanAddress("172.16.0.1"), "172.16 LAN");
        check(LanProtocol.isLanAddress("172.31.255.1"), "172.31 LAN");
        check(!LanProtocol.isLanAddress("172.32.0.1"), "172.32 public");
        check(LanProtocol.isLanAddress("127.0.0.1"), "loopback");
        check(LanProtocol.isLanAddress("169.254.1.1"), "link-local");
        check(LanProtocol.isLanAddress("100.64.0.1"), "CGNAT LAN");
        check(!LanProtocol.isLanAddress("100.128.0.1"),
                "100.128 public");
        check(!LanProtocol.isLanAddress("8.8.8.8"), "public refused");
        check(!LanProtocol.isLanAddress("1.1.1.1"), "public refused 2");
        check(LanProtocol.isLanAddress("::1"), "ipv6 loopback");
        check(LanProtocol.isLanAddress("fe80::1"), "ipv6 link-local");
        check(LanProtocol.isLanAddress("fd00::1"), "ipv6 ULA");
        check(!LanProtocol.isLanAddress("2606:4700::1"),
                "ipv6 public refused");
        check(!LanProtocol.isLanAddress("example.com"),
                "hostname not an address");
        check(!LanProtocol.isLanAddress("999.1.1.1"), "bad octet");
        check(!LanProtocol.isLanAddress(null), "null address");

        // ---- names and ids
        check("小明".equals(LanProtocol.sanitizeName("  小明  ", "x")),
                "name trimmed");
        check("a b".equals(LanProtocol.sanitizeName("a \n\t b", "x")),
                "name whitespace collapsed");
        check("fallback".equals(
                LanProtocol.sanitizeName("   ", "fallback")),
                "empty name falls back");
        check("fallback".equals(
                LanProtocol.sanitizeName(null, "fallback")),
                "null name falls back");
        check(LanProtocol.sanitizeName(
                "1234567890123456789012345678901234567890", "x")
                .length() == 32, "name capped at 32");
        check("ab".equals(LanProtocol.sanitizeName("ab", "x")),
                "control chars stripped");
        check("abcdef".equals(LanProtocol.shortId(
                "abcdef01-2345-6789-abcd-ef0123456789")), "short id");
        check("000000".equals(LanProtocol.shortId(null)),
                "short id null");

        // ---- standard parameter table (pinned values)
        check(LanProtocol.HELLO_TIMEOUT_MS == 5_000, "hello 5s");
        check(LanProtocol.PING_INTERVAL_MS == 10_000, "ping 10s");
        check(LanProtocol.DEAD_AFTER_MS == 30_000, "dead 30s");
        check(LanProtocol.MAX_ROOM_PEOPLE == 16,
                "room 16 incl host");
        check(LanProtocol.CODE_FAIL_LIMIT == 5
                && LanProtocol.CODE_COOLDOWN_MS == 30_000,
                "code limit 5 / cooldown 30s");
        check(LanProtocol.MSG_RATE_PER_SEC == 300
                && LanProtocol.MSG_BURST == 600, "msg 300/s burst 600");
        check(LanProtocol.BAD_JSON_LIMIT == 10
                && LanProtocol.OVERSIZE_LINE_LIMIT == 3,
                "bad json 10 / oversize 3");
        check(LanProtocol.WRITE_BACKLOG_LIMIT_BYTES
                == 4 * 1024 * 1024, "write backlog 4MB");
        check(LanProtocol.RESUME_SEAT_MS == 90_000, "seat 90s");
        check(LanProtocol.RECONNECT_WINDOW_MS == 120_000,
                "reconnect window 120s");
        check(LanProtocol.SEND_QUEUE_LIMIT == 100, "send queue 100");
        check(LanProtocol.MAX_UNAUTHENTICATED > 0
                && LanProtocol.MAX_TOTAL_CONNECTIONS
                > LanProtocol.MAX_UNAUTHENTICATED,
                "connection caps set");

        // ---- frame reader (test-vectors framing group)
        ByteArrayInputStream frames = in(
                "{\"t\":\"ping\"}\r\n\n{\"t\":\"pong\"}\npartial");
        LanProtocol.Frame fr = LanProtocol.readFrame(
                frames, 1024, 0, null);
        check(fr.kind == LanProtocol.FrameKind.LINE
                && "{\"t\":\"ping\"}".equals(fr.line),
                "frame CRLF stripped");
        fr = LanProtocol.readFrame(frames, 1024, 0, null);
        check(fr.kind == LanProtocol.FrameKind.LINE
                && fr.line.isEmpty(), "frame empty line");
        fr = LanProtocol.readFrame(frames, 1024, 0, null);
        check("{\"t\":\"pong\"}".equals(fr.line), "frame line 2");
        fr = LanProtocol.readFrame(frames, 1024, 0, null);
        check(fr.kind == LanProtocol.FrameKind.EOF,
                "partial line at EOF discarded");

        char[] exact = new char[LanProtocol.MAX_LINE_BYTES];
        Arrays.fill(exact, 'a');
        fr = LanProtocol.readFrame(
                in(new String(exact) + "\n"), 
                LanProtocol.MAX_LINE_BYTES, 0, null);
        check(fr.kind == LanProtocol.FrameKind.LINE
                && fr.line.length()
                == LanProtocol.MAX_LINE_BYTES,
                "exactly 256KB passes");
        char[] over = new char[LanProtocol.MAX_LINE_BYTES + 1];
        Arrays.fill(over, 'b');
        ByteArrayInputStream overIn = in(
                new String(over) + "\n{\"t\":\"ping\"}\n");
        fr = LanProtocol.readFrame(overIn,
                LanProtocol.MAX_LINE_BYTES, 0, null);
        check(fr.kind == LanProtocol.FrameKind.OVERSIZE,
                "256KB+1 is oversize frame, not fatal");
        fr = LanProtocol.readFrame(overIn,
                LanProtocol.MAX_LINE_BYTES, 0, null);
        check("{\"t\":\"ping\"}".equals(fr.line),
                "frame after oversize still readable");

        // UTF-8 counted in bytes: 2 chars = 6 bytes over a 5 cap.
        fr = LanProtocol.readFrame(in("星坞\n"), 5, 0, null);
        check(fr.kind == LanProtocol.FrameKind.OVERSIZE,
                "utf8 byte count oversize");

        // No newline past 512KB discarded: fatal, bounded buffer.
        char[] flood = new char[LanProtocol.MAX_DISCARD_BYTES
                + LanProtocol.MAX_LINE_BYTES + 10];
        Arrays.fill(flood, 'c');
        threw = false;
        try {
            LanProtocol.readFrame(in(new String(flood)),
                    LanProtocol.MAX_LINE_BYTES, 0, null);
        } catch (LanProtocol.LineTooLongException e) {
            threw = true;
        }
        check(threw, "unbounded no-newline line is fatal");

        // Absolute deadline: drip-feeding bytes does not extend it.
        InputStream drip = new InputStream() {
            @Override
            public int read() {
                try {
                    Thread.sleep(40);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 'x'; // never a newline
            }
        };
        long dripStart = System.currentTimeMillis();
        boolean timedOut = false;
        int[] lastTimeout = {-1};
        try {
            LanProtocol.readFrame(drip, 1024,
                    dripStart + 150, ms -> lastTimeout[0] = ms);
        } catch (SocketTimeoutException e) {
            timedOut = true;
        }
        long dripElapsed = System.currentTimeMillis() - dripStart;
        check(timedOut && dripElapsed < 1_000,
                "hello deadline absolute despite drip");
        check(lastTimeout[0] > 0 && lastTimeout[0] <= 150,
                "socket timeout armed to remaining time");

        // ---- hello.id validation
        check(LanProtocol.isValidPeerId("u1", "host"), "id ok");
        check(!LanProtocol.isValidPeerId("", "host"), "id empty");
        check(!LanProtocol.isValidPeerId("   ", "host"),
                "id blank");
        check(!LanProtocol.isValidPeerId(null, "host"), "id null");
        char[] id64 = new char[64];
        Arrays.fill(id64, 'i');
        check(LanProtocol.isValidPeerId(new String(id64), "host"),
                "id 64 ok");
        check(!LanProtocol.isValidPeerId(
                new String(id64) + "i", "host"), "id 65 refused");
        check(!LanProtocol.isValidPeerId("host", "host"),
                "id equals host refused");

        // ---- application message rate limit (300/s, burst 600)
        LanProtocol.RateLimiter rate = new LanProtocol.RateLimiter();
        int allowed = 0;
        for (int i = 0; i < 1000; i++) {
            if (rate.tryAcquire(1_000_000L)) allowed++;
        }
        check(allowed == LanProtocol.MSG_BURST,
                "burst capped at 600");
        check(!rate.tryAcquire(1_000_000L), "over rate dropped");
        allowed = 0;
        for (int i = 0; i < 1000; i++) {
            if (rate.tryAcquire(1_001_000L)) allowed++;
        }
        check(allowed == LanProtocol.MSG_RATE_PER_SEC,
                "refills 300 after 1s");

        // ---- pairing-code throttle (5 failures -> 30s cooldown)
        LanProtocol.CodeRateLimiter codes =
                new LanProtocol.CodeRateLimiter();
        long t0 = 2_000_000L;
        for (int i = 0; i < 4; i++) {
            check(!codes.recordFailure("10.0.0.9", t0),
                    "failure " + (i + 1) + " no cooldown yet");
        }
        check(!codes.isCoolingDown("10.0.0.9", t0),
                "4 failures still allowed");
        check(codes.recordFailure("10.0.0.9", t0),
                "5th failure starts cooldown");
        check(codes.isCoolingDown("10.0.0.9", t0 + 1_000),
                "cooling down (even correct code refused)");
        check(!codes.isCoolingDown("10.0.0.10", t0 + 1_000),
                "other address unaffected");
        codes.recordFailure("10.0.0.9", t0 + 20_000);
        check(codes.isCoolingDown("10.0.0.9", t0 + 29_999),
                "still cooling at 29.999s");
        check(!codes.isCoolingDown("10.0.0.9", t0 + 30_000),
                "cooldown ends at 30s, attempts did not extend");
        codes.recordFailure("10.0.0.9", t0 + 31_000);
        codes.recordSuccess("10.0.0.9");
        check(!codes.isCoolingDown("10.0.0.9", t0 + 31_000),
                "success clears failures");

        // ---- resume seats
        String token = LanProtocol.generateResumeToken(rnd);
        check(token.length() == 32
                && token.matches("[0-9a-f]{32}"),
                "resume token 32 hex");
        check(!token.equals(
                LanProtocol.generateResumeToken(rnd)),
                "resume tokens differ");
        LanProtocol.ResumeSeats seats =
                new LanProtocol.ResumeSeats();
        seats.reserve(new LanProtocol.ResumeSeats.Seat(
                "u1", "小明", token, t0 + LanProtocol.RESUME_SEAT_MS));
        check(seats.size(t0) == 1, "seat held");
        check(seats.claim("u1", "wrong-token", t0) == null,
                "wrong token cannot claim");
        check(seats.claim("u2", token, t0) == null,
                "wrong id cannot claim");
        check(seats.size(t0) == 1,
                "failed claims keep the seat");
        LanProtocol.ResumeSeats.Seat claimed =
                seats.claim("u1", token, t0 + 60_000);
        check(claimed != null && "小明".equals(claimed.name),
                "token claims seat within 90s");
        check(seats.claim("u1", token, t0 + 61_000) == null,
                "claim consumes seat (token rotates)");
        seats.reserve(new LanProtocol.ResumeSeats.Seat(
                "u3", "x", token, t0 + LanProtocol.RESUME_SEAT_MS));
        check(seats.claim("u3", token,
                t0 + LanProtocol.RESUME_SEAT_MS) == null,
                "seat expired at 90s");
        seats.reserve(new LanProtocol.ResumeSeats.Seat(
                "u4", "x", token, t0 + 1_000));
        check(seats.purgeExpired(t0 + 1_000)
                && seats.size(t0 + 1_000) == 0,
                "expired seats purged");

        // ---- reconnect backoff + send queue
        check(LanProtocol.reconnectDelayMs(0) == 1_000, "backoff 1s");
        check(LanProtocol.reconnectDelayMs(1) == 2_000, "backoff 2s");
        check(LanProtocol.reconnectDelayMs(2) == 4_000, "backoff 4s");
        check(LanProtocol.reconnectDelayMs(3) == 8_000, "backoff 8s");
        check(LanProtocol.reconnectDelayMs(4) == 15_000,
                "backoff 15s");
        check(LanProtocol.reconnectDelayMs(9) == 15_000,
                "backoff capped at 15s");
        LanProtocol.SendQueue queue = new LanProtocol.SendQueue();
        boolean queuedAll = true;
        for (int i = 0; i < LanProtocol.SEND_QUEUE_LIMIT; i++) {
            queuedAll &= queue.offer("{\"i\":" + i + "}", "");
        }
        check(queuedAll && queue.size() == 100, "queue holds 100");
        check(!queue.offer("{}", ""), "queue overflow refused");
        check("{\"i\":0}".equals(queue.poll()[0]),
                "queue is FIFO");


        // ---- v2 caps / QR secret
        check(java.util.Arrays.asList(LanProtocol.CAPS_V2)
                .containsAll(java.util.Arrays.asList(
                        "enc", "replay-log", "chunk")),
                "v2 caps enc/replay-log/chunk");
        byte[] psk = new byte[16];
        for (int i = 0; i < 16; i++) psk[i] = (byte) (0xa0 + i);
        check("oKGio6SlpqeoqaqrrK2urw".equals(
                LanProtocol.encodeSecret(psk)),
                "secret base64url vector");
        check(Arrays.equals(psk, LanProtocol.decodeSecret(
                "oKGio6SlpqeoqaqrrK2urw")), "secret round-trip");
        check(LanProtocol.decodeSecret("oKGio6SlpqeoqaqrrK2ur") == null,
                "short secret refused");
        check(LanProtocol.decodeSecret(
                "oKGio6SlpqeoqaqrrK2ur!") == null,
                "bad secret chars refused");
        check(LanProtocol.decodeSecret(null) == null,
                "null secret refused");

        // ---- v2 ECDH + HKDF known-answer vectors (computed
        // independently: client priv 01..20, host priv 21..40,
        // psk a0..af, clientNonce 10..1f, hostNonce 30..3f)
        java.security.KeyFactory kf =
                java.security.KeyFactory.getInstance("EC");
        java.math.BigInteger clientPriv = new java.math.BigInteger(
                "0102030405060708090a0b0c0d0e0f10"
                        + "1112131415161718191a1b1c1d1e1f20", 16);
        java.security.PrivateKey clientKey = kf.generatePrivate(
                new java.security.spec.ECPrivateKeySpec(
                        clientPriv, LanProtocol.p256Params()));
        java.security.PublicKey hostPub = LanProtocol
                .decodePublicKey(hex(
                        "041f140146bfb1b251f84f4ddbe0d4cdcfd77afd984a"
                        + "9520e35794021f8312bb9eec995a08b1fa7704df3dc"
                        + "c0b50a9665263fb7711f95f9f8a449c5096e47c892b"));
        byte[] shared = LanProtocol.ecdh(clientKey, hostPub);
        check("4fe243908f378aa1c2a69538822e6ed908c3225d869257550"
                .concat("7c649901245150a").equals(hex(shared)),
                "ECDH shared-secret vector");
        byte[] clientNonce = new byte[16];
        byte[] hostNonce = new byte[16];
        for (int i = 0; i < 16; i++) {
            clientNonce[i] = (byte) (0x10 + i);
            hostNonce[i] = (byte) (0x30 + i);
        }
        byte[][] keysQr = LanProtocol.deriveSessionKeys(
                shared, psk, clientNonce, hostNonce);
        check("4abeb390e4e8e1270b2bb461b2d7b890bf4a684eb387b537b"
                .concat("3138e934ee9d93b").equals(hex(keysQr[0])),
                "HKDF c2h vector (qr psk)");
        check("b1669ba9577a4b3d3c5e3e06519a3d734529897d2e44c690d"
                .concat("1131e06be036e63").equals(hex(keysQr[1])),
                "HKDF h2c vector (qr psk)");
        byte[][] keysNoPsk = LanProtocol.deriveSessionKeys(
                shared, null, clientNonce, hostNonce);
        check("c117931c858cad16250821709d5ecb0164012e143498158a"
                .concat("52c42ee37058ba7d").equals(hex(keysNoPsk[0])),
                "HKDF c2h vector (no psk)");

        // ---- v2 AES-256-GCM frame vector (c2h qr key, counter 1
        // => nonce 4 zero bytes || BE64(1), AAD stardock-lan-v2).
        // seal() derives the nonce from the counter and open()
        // re-derives it; a fixed-nonce sealWithNonce frame can
        // never open, so the vector must go through seal().
        LanProtocol.EncSession sealer = new LanProtocol.EncSession(
                keysQr[0], keysQr[1], rnd);
        LanProtocol.EncFrame sealed = sealer.seal(
                "{\"t\":\"msg\",\"data\":\"hi\",\"seq\":7}");
        check(sealed.counter == 1, "enc counter starts at 1");
        check("AAAAAAAAAAAAAAABhKaAvG5h61TebKLgfirnKH5qYN3i7LTOtx+"
                .concat("QdKI+VFD7HJSk1F36mZiExITxSYw=")
                .equals(sealed.data), "AES-GCM frame vector");
        LanProtocol.EncSession opener = new LanProtocol.EncSession(
                keysQr[1], keysQr[0], rnd);
        check("{\"t\":\"msg\",\"data\":\"hi\",\"seq\":7}".equals(
                opener.open(sealed.counter, sealed.data)),
                "enc frame opens");
        boolean replayThrew = false;
        try {
            opener.open(sealed.counter, sealed.data);
        } catch (Exception e) {
            replayThrew = true;
        }
        check(replayThrew, "enc counter replay rejected");
        // Tampered ciphertext and wrong-psk keys never open.
        LanProtocol.EncFrame second = sealer.seal(
                "{\"t\":\"ping\"}");
        check(second.counter == 2, "enc counter increments");
        char[] tampered = second.data.toCharArray();
        tampered[20] = tampered[20] == 'A' ? 'B' : 'A';
        boolean tamperThrew = false;
        try {
            opener.open(second.counter, new String(tampered));
        } catch (Exception e) {
            tamperThrew = true;
        }
        check(tamperThrew, "tampered enc frame rejected");
        check(opener.recvCounter() == 1,
                "failed tag does not advance recv counter");
        LanProtocol.EncSession wrongPsk =
                new LanProtocol.EncSession(
                        keysNoPsk[1], keysNoPsk[0], rnd);
        boolean wrongThrew = false;
        try {
            wrongPsk.open(second.counter, second.data);
        } catch (Exception e) {
            wrongThrew = true;
        }
        check(wrongThrew, "wrong QR secret cannot open frames");

        // ---- handshake round-trip + invalid peer keys
        LanProtocol.EncHandshake clientHs =
                new LanProtocol.EncHandshake(rnd);
        LanProtocol.EncHandshake hostHs =
                new LanProtocol.EncHandshake(rnd);
        check(LanProtocol.unb64(clientHs.ephBase64()).length == 65,
                "eph is 65B uncompressed point");
        check(LanProtocol.unb64(clientHs.nonceBase64()).length == 16,
                "handshake nonce is 16B");
        LanProtocol.EncSession clientSession = clientHs.finish(
                hostHs.ephBase64(), hostHs.nonceBase64(),
                psk, true, rnd);
        LanProtocol.EncSession hostSession = hostHs.finish(
                clientHs.ephBase64(), clientHs.nonceBase64(),
                psk, false, rnd);
        LanProtocol.EncFrame ack = clientSession.seal(
                "{\"t\":\"enc-ack\",\"lastSeq\":0}");
        check("{\"t\":\"enc-ack\",\"lastSeq\":0}".equals(
                hostSession.open(ack.counter, ack.data)),
                "handshake c2h direction");
        LanProtocol.EncFrame welcomeFrame = hostSession.seal(
                "{\"t\":\"welcome\"}");
        check("{\"t\":\"welcome\"}".equals(clientSession.open(
                welcomeFrame.counter, welcomeFrame.data)),
                "handshake h2c direction");
        boolean badKeyThrew = false;
        try {
            byte[] offCurve = LanProtocol.unb64(
                    clientHs.ephBase64());
            offCurve[64] ^= 1;
            LanProtocol.decodePublicKey(offCurve);
        } catch (Exception e) {
            badKeyThrew = true;
        }
        check(badKeyThrew, "off-curve eph key rejected");
        badKeyThrew = false;
        try {
            LanProtocol.decodePublicKey(new byte[33]);
        } catch (Exception e) {
            badKeyThrew = true;
        }
        check(badKeyThrew, "short eph key rejected");

        // ---- replay log: seq, visibility, gap, ring caps
        LanProtocol.ReplayLog log = new LanProtocol.ReplayLog();
        long s1 = log.nextSeq();
        log.append(new LanProtocol.ReplayLog.Entry(
                s1, "{\"t\":\"msg\",\"seq\":1}", "", "u1"));
        long s2 = log.nextSeq();
        log.append(new LanProtocol.ReplayLog.Entry(
                s2, "{\"t\":\"msg\",\"seq\":2}", "u2", "u1"));
        long s3 = log.nextSeq();
        log.append(new LanProtocol.ReplayLog.Entry(
                s3, "{\"t\":\"msg\",\"seq\":3}", "", "host"));
        check(s1 == 1 && s2 == 2 && s3 == 3
                && log.currentSeq() == 3, "seq monotonic from 1");
        java.util.List<LanProtocol.ReplayLog.Entry> forU2 =
                log.since(0, "u2");
        check(forU2.size() == 3, "replay: broadcast+directed to u2");
        java.util.List<LanProtocol.ReplayLog.Entry> forU1 =
                log.since(0, "u1");
        check(forU1.size() == 1 && forU1.get(0).seq == 3,
                "replay: own broadcasts and others' directed hidden");
        check(log.since(3, "u2").isEmpty(),
                "replay: already current is empty");
        check(log.since(99, "u2") == null,
                "replay: lastSeq ahead -> need_snapshot");
        LanProtocol.ReplayLog ring = new LanProtocol.ReplayLog();
        for (int i = 0; i < 600; i++) {
            long seq = ring.nextSeq();
            ring.append(new LanProtocol.ReplayLog.Entry(
                    seq, "{\"i\":" + i + "}", "", "host"));
        }
        check(ring.size() == LanProtocol.REPLAY_LOG_MAX_ENTRIES,
                "replay ring capped at 500");
        check(ring.since(50, "u2") == null,
                "replay: gap outside ring -> need_snapshot");
        check(ring.since(100, "u2").size() == 500,
                "replay: ring edge still servable");
        LanProtocol.ReplayLog byteRing =
                new LanProtocol.ReplayLog();
        char[] big = new char[300 * 1024];
        Arrays.fill(big, 'x');
        for (int i = 0; i < 20; i++) {
            long seq = byteRing.nextSeq();
            byteRing.append(new LanProtocol.ReplayLog.Entry(
                    seq, new String(big), "", "host"));
        }
        check(byteRing.size() <= 7,
                "replay ring capped at 2MB");

        // ---- seq dedup
        LanProtocol.SeqDedup dedup = new LanProtocol.SeqDedup();
        check(dedup.accept(1) && dedup.accept(3),
                "dedup accepts increasing seq");
        check(!dedup.accept(3) && !dedup.accept(2),
                "dedup drops replayed/older seq");
        check(dedup.accept(0), "dedup passes legacy no-seq");
        dedup.advanceTo(10);
        check(!dedup.accept(10) && dedup.accept(11),
                "need_snapshot floor advances dedup");

        // ---- chunk split / reassembly
        StringBuilder snapshot = new StringBuilder(
                "{\"t\":\"msg\",\"data\":\"");
        for (int i = 0; i < 500 * 1024; i++) {
            snapshot.append((char) ('a' + i % 26));
        }
        snapshot.append("\"}");
        String envelope = snapshot.toString();
        java.util.List<LanProtocol.Chunk> chunks =
                LanProtocol.splitChunks(envelope, "c1");
        check(chunks.size() > 1
                && chunks.get(0).total == chunks.size(),
                "snapshot split into chunks");
        boolean chunkFramesFit = true;
        for (LanProtocol.Chunk c : chunks) {
            if (c.data.length() > 140 * 1024) chunkFramesFit = false;
        }
        check(chunkFramesFit, "chunk data fits enc line cap");
        LanProtocol.ChunkAssembler assembler =
                new LanProtocol.ChunkAssembler();
        String reassembled = null;
        // Out of order + one exact duplicate.
        for (int i = chunks.size() - 1; i >= 0; i--) {
            reassembled = assembler.accept(chunks.get(i), 1000);
            if (i == chunks.size() - 1) {
                check(assembler.accept(chunks.get(i), 1000) == null,
                        "exact chunk duplicate harmless");
            }
        }
        check(envelope.equals(reassembled),
                "chunk reassembly round-trip (500KB snapshot)");
        boolean chunkThrew = false;
        try {
            assembler.accept(new LanProtocol.Chunk(
                    "x", 0, LanProtocol.CHUNK_MAX_TOTAL + 1,
                    LanProtocol.b64(new byte[4])), 1000);
        } catch (IllegalArgumentException e) {
            chunkThrew = true;
        }
        check(chunkThrew, "chunk total over cap rejected");
        assembler.accept(new LanProtocol.Chunk("y", 0, 2,
                LanProtocol.b64(new byte[]{1})), 1000);
        chunkThrew = false;
        try {
            assembler.accept(new LanProtocol.Chunk("y", 1, 3,
                    LanProtocol.b64(new byte[]{2})), 1000);
        } catch (IllegalArgumentException e) {
            chunkThrew = true;
        }
        check(chunkThrew, "chunk total change rejected");
        assembler.accept(new LanProtocol.Chunk("z", 0, 2,
                LanProtocol.b64(new byte[]{1})), 1000);
        chunkThrew = false;
        try {
            assembler.accept(new LanProtocol.Chunk("z", 0, 2,
                    LanProtocol.b64(new byte[]{9})), 1000);
        } catch (IllegalArgumentException e) {
            chunkThrew = true;
        }
        check(chunkThrew, "conflicting chunk duplicate rejected");

        // Social caps: approve + roles + templates.
        check(java.util.Arrays.asList(LanProtocol.CAPS_V2)
                .contains("approve"), "approve cap advertised");
        check(java.util.Arrays.asList(LanProtocol.CAPS_V2)
                .contains("roles"), "roles cap advertised");
        check("spectator".equals(
                LanProtocol.normalizeRole("spectator")),
                "role spectator kept");
        check("player".equals(
                LanProtocol.normalizeRole("hacker")),
                "unknown role falls back to player");
        check(LanProtocol.isReadonlyRole("display")
                && !LanProtocol.isReadonlyRole("controller"),
                "readonly roles are spectator/display");
        check(LanProtocol.deviceFingerprint("key-1").length() == 32
                && LanProtocol.deviceFingerprint("key-1").equals(
                        LanProtocol.deviceFingerprint("key-1"))
                && !LanProtocol.deviceFingerprint("key-1").equals(
                        LanProtocol.deviceFingerprint("key-2")),
                "device fingerprint stable and distinct");
        check(LanProtocol.TEMPLATES.size() == 6
                && LanProtocol.TEMPLATES.get("class")[1] == 600_000,
                "six room templates with presets");
        check(LanProtocol.MAX_SPECTATORS == 32,
                "spectator quota separate from players");

        // ---- security batch 2: approve limiter / roles / replay
        check(java.util.Arrays.asList(LanProtocol.CAPS_V2)
                .contains("device-proof"),
                "device-proof cap advertised");
        LanProtocol.ApproveRateLimiter approveLimiter =
                new LanProtocol.ApproveRateLimiter();
        boolean approveOk = true;
        for (int i = 0; i < LanProtocol.APPROVE_LIMIT; i++) {
            approveOk &= approveLimiter.tryAcquire(
                    "10.0.0.9", t0 + i);
        }
        check(approveOk, "approve requests within limit pass");
        check(!approveLimiter.tryAcquire("10.0.0.9", t0 + 100),
                "approve request over 5/min refused");
        check(approveLimiter.tryAcquire("10.0.0.10", t0 + 100),
                "approve limit is per-address");
        check(approveLimiter.tryAcquire("10.0.0.9",
                t0 + LanProtocol.APPROVE_WINDOW_MS),
                "approve window slides open again");
        // Whole-room cap: rotating source addresses cannot
        // exceed APPROVE_GLOBAL_LIMIT in one window.
        LanProtocol.ApproveRateLimiter globalLimiter =
                new LanProtocol.ApproveRateLimiter();
        boolean globalOk = true;
        for (int i = 0; i < LanProtocol.APPROVE_GLOBAL_LIMIT;
                i++) {
            globalOk &= globalLimiter.tryAcquire(
                    "10.1.0." + i, t0 + i);
        }
        check(globalOk, "approve global limit admits 60/min");
        check(!globalLimiter.tryAcquire("10.1.9.9", t0 + 100),
                "approve global limit refuses 61st from new IP");
        check(globalLimiter.tryAcquire("10.1.9.9",
                t0 + LanProtocol.APPROVE_WINDOW_MS),
                "approve global window slides open again");

        check("spectator".equals(LanProtocol.grantedJoinRole(
                "spectator", false)),
                "spectator may self-select (read-only)");
        check("display".equals(LanProtocol.grantedJoinRole(
                "display", false)),
                "display may self-select (read-only)");
        check("player".equals(LanProtocol.grantedJoinRole(
                "controller", false)),
                "controller never self-granted");
        check("controller".equals(LanProtocol.grantedJoinRole(
                "controller", true)),
                "controller with informed host consent");
        check("player".equals(LanProtocol.grantedJoinRole(
                "hacker", true)), "unknown role still player");

        // approve id_in_use (§12.8): online or mid-admission id
        // refused; away seats / other ids / empty id do not trip.
        java.util.List<String> online =
                java.util.Arrays.asList("u1", "u2");
        java.util.List<String> pendingAck =
                java.util.Arrays.asList("u3");
        check(LanProtocol.approveIdInUse(online, pendingAck, "u1"),
                "approve id_in_use: online member id refused");
        check(LanProtocol.approveIdInUse(online, pendingAck, "u3"),
                "approve id_in_use: pending-ack id refused");
        check(!LanProtocol.approveIdInUse(online, pendingAck, "u9"),
                "approve id_in_use: fresh id admitted to prompt");
        check(!LanProtocol.approveIdInUse(
                java.util.Collections.<String>emptyList(),
                java.util.Collections.<String>emptyList(), "u1"),
                "approve id_in_use: away-only seat not online");
        check(!LanProtocol.approveIdInUse(online, pendingAck, ""),
                "approve id_in_use: empty id never collides");
        check(!LanProtocol.approveIdInUse(null, null, "u1"),
                "approve id_in_use: null rosters safe");

        check(LanProtocol.replayFromSeq(false, 0, 0) == -1,
                "fresh join lastSeq=0 gets no replay");
        check(LanProtocol.replayFromSeq(false, 5, 9) == -1,
                "fresh join never replays pre-join history");
        check(LanProtocol.replayFromSeq(true, 40, 0) == 40,
                "resume replay floored at first-join seq");
        check(LanProtocol.replayFromSeq(true, 40, 55) == 55,
                "resume replay from member lastSeq");
        check(LanProtocol.replayFromSeq(true, 40, -1) == 40,
                "resume without lastSeq uses join floor");

        // ---- device identity proof
        java.security.KeyPair deviceA = LanProtocol
                .generateDeviceKeyPair(rnd);
        java.security.KeyPair deviceB = LanProtocol
                .generateDeviceKeyPair(rnd);
        String pubA = LanProtocol.devicePublicB64(
                deviceA.getPublic());
        String fpA = LanProtocol
                .deviceFingerprintForPublicB64(pubA);
        check(fpA.length() == 32 && fpA.equals(LanProtocol
                .deviceFingerprintForPublicB64(pubA)),
                "devicePub fingerprint stable 32 hex");
        check(!fpA.equals(LanProtocol
                .deviceFingerprintForPublicB64(LanProtocol
                        .devicePublicB64(deviceB.getPublic()))),
                "different devices, different fingerprints");
        check(LanProtocol.deviceFingerprintForPublicB64(
                "not-base64!!").isEmpty(),
                "malformed devicePub has no fingerprint");
        byte[] offCurvePub = LanProtocol.unb64(pubA);
        offCurvePub[64] ^= 1;
        check(LanProtocol.deviceFingerprintForPublicB64(
                LanProtocol.b64(offCurvePub)).isEmpty(),
                "off-curve devicePub has no fingerprint");
        byte[] transcript = LanProtocol.deviceProofTranscript(
                "u1", "clientNonce", "hostNonce");
        String proof = LanProtocol.signDeviceProof(
                deviceA.getPrivate(), transcript);
        check(LanProtocol.verifyDeviceProof(
                pubA, transcript, proof),
                "device proof verifies for owner");
        check(!LanProtocol.verifyDeviceProof(
                LanProtocol.devicePublicB64(deviceB.getPublic()),
                transcript, proof),
                "device proof fails for impersonator key");
        check(!LanProtocol.verifyDeviceProof(pubA,
                LanProtocol.deviceProofTranscript(
                        "u1", "clientNonce", "otherHostNonce"),
                proof),
                "device proof bound to handshake nonces");
        check(!LanProtocol.verifyDeviceProof(
                pubA, transcript, "AAAA"),
                "garbage device proof rejected");

        // ---- resume seat device binding
        LanProtocol.ResumeSeats boundSeats =
                new LanProtocol.ResumeSeats();
        boundSeats.reserve(new LanProtocol.ResumeSeats.Seat(
                "u9", "小明", token, t0 + 90_000, true, "qr",
                false, fpA, "spectator", 40));
        check(boundSeats.claim("u9", token, t0, "0".repeat(32))
                == null,
                "stolen token + wrong device cannot claim seat");
        check(boundSeats.size(t0) == 1,
                "failed bound claim leaves seat untouched");
        check(boundSeats.claim("u9", token, t0, null) == null,
                "bound seat refuses token-only claim");
        LanProtocol.ResumeSeats.Seat boundClaim =
                boundSeats.claim("u9", token, t0, fpA);
        check(boundClaim != null
                && "spectator".equals(boundClaim.role)
                && boundClaim.joinSeq == 40,
                "bound seat claims with device, role/floor kept");
        boundSeats.reserve(new LanProtocol.ResumeSeats.Seat(
                "u10", "x", token, t0 + 90_000, true, "code",
                false, fpA, "player", 7));
        boundSeats.removeByFingerprint(fpA);
        check(boundSeats.size(t0) == 0,
                "block list drops bound resume seats");

        // ---- spectator delay queue bounds/order
        LanProtocol.SpectatorDelayQueue delayQueue =
                new LanProtocol.SpectatorDelayQueue();
        long due1 = delayQueue.offer("{\"i\":1}", t0, 10_000);
        long due2 = delayQueue.offer("{\"i\":2}", t0 + 5, 10_000);
        check(due1 == t0 + 10_000 && due2 >= due1,
                "spectator delay due times monotonic FIFO");
        check(delayQueue.pollDue(t0 + 9_999).isEmpty(),
                "spectator messages held until due");
        java.util.List<LanProtocol.SpectatorDelayQueue.Entry>
                drained = delayQueue.pollDue(t0 + 20_000);
        check(drained.size() == 2
                && drained.get(0).json.contains("1")
                && drained.get(1).json.contains("2"),
                "spectator delay drains in order");
        LanProtocol.SpectatorDelayQueue floodQueue =
                new LanProtocol.SpectatorDelayQueue();
        int accepted = 0;
        for (int i = 0; i
                < LanProtocol.SPECTATOR_DELAY_MAX_MSGS + 50; i++) {
            if (floodQueue.offer("{\"i\":" + i + "}", t0,
                    15_000) >= 0) {
                accepted++;
            }
        }
        check(accepted == LanProtocol.SPECTATOR_DELAY_MAX_MSGS,
                "spectator delay queue message bound enforced");
        char[] delayBig = new char[1024 * 1024];
        Arrays.fill(delayBig, 'y');
        LanProtocol.SpectatorDelayQueue byteQueue =
                new LanProtocol.SpectatorDelayQueue();
        int byteAccepted = 0;
        for (int i = 0; i < 8; i++) {
            if (byteQueue.offer(new String(delayBig), t0,
                    15_000) >= 0) {
                byteAccepted++;
            }
        }
        check(byteAccepted == 4
                && byteQueue.queuedBytes()
                <= LanProtocol.SPECTATOR_DELAY_MAX_BYTES,
                "spectator delay queue byte bound enforced");

        // ---- chunk global budget across assemblers
        LanProtocol.ChunkBudget sharedBudget =
                new LanProtocol.ChunkBudget(1024);
        LanProtocol.ChunkAssembler assemblerA =
                new LanProtocol.ChunkAssembler(sharedBudget);
        LanProtocol.ChunkAssembler assemblerB =
                new LanProtocol.ChunkAssembler(sharedBudget);
        assemblerA.accept(new LanProtocol.Chunk("a", 0, 2,
                LanProtocol.b64(new byte[600])), t0);
        check(sharedBudget.reservedBytes() == 600,
                "chunk budget reserved on accept");
        boolean budgetThrew = false;
        try {
            assemblerB.accept(new LanProtocol.Chunk("b", 0, 2,
                    LanProtocol.b64(new byte[600])), t0);
        } catch (IllegalArgumentException e) {
            budgetThrew = true;
        }
        check(budgetThrew && sharedBudget.reservedBytes() == 600,
                "chunk global budget caps across connections");
        String completedA = assemblerA.accept(
                new LanProtocol.Chunk("a", 1, 2,
                        LanProtocol.b64(new byte[400])), t0);
        check(completedA != null
                && sharedBudget.reservedBytes() == 0,
                "chunk budget released on completion");
        assemblerB.accept(new LanProtocol.Chunk("b", 0, 2,
                LanProtocol.b64(new byte[600])), t0);
        assemblerB.purgeExpired(
                t0 + LanProtocol.CHUNK_ASSEMBLY_TTL_MS + 1);
        check(sharedBudget.reservedBytes() == 0,
                "chunk budget released on expiry");
        assemblerA.accept(new LanProtocol.Chunk("c", 0, 2,
                LanProtocol.b64(new byte[10])), t0);
        assemblerA.clear();
        check(sharedBudget.reservedBytes() == 0
                && assemblerA.reservedBytes() == 0,
                "chunk budget released on close/clear");
        check(LanProtocol.CHUNK_GLOBAL_BUDGET_BYTES
                == 32 * 1024 * 1024,
                "chunk global budget is 32MB");

        System.out.println("LanProtocolTest: " + passed + " passed");
    }
}
