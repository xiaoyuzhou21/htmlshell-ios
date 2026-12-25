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
 * Desktop-JVM tests for the 1.5 LAN protocol v1 pure logic:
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

        System.out.println("LanProtocolTest: " + passed + " passed");
    }
}
