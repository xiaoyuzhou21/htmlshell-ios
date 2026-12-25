/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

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

        System.out.println("LanProtocolTest: " + passed + " passed");
    }
}
