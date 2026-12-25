/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared AES-256-GCM vectors (docs/crypto-test-vectors.json)
 * against the hand-written streaming GcmStream via
 * PackageCrypto.encryptChunk/decryptChunk, plus LAN EncSession
 * deterministic-nonce seal/open and renumbered-replay rejection.
 * Same vector file is executed by iOS (tools/crypto-crosscheck.py),
 * desktop (desktop/test/crypto-vectors-test.js) and tools.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *   app/src/main/java/com/mystar/htmlshell/PackageCrypto.java \
 *   app/src/main/java/com/mystar/htmlshell/PackageManifest.java \
 *   app/src/main/java/com/mystar/htmlshell/LanProtocol.java \
 *   tests/CryptoVectorsTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.CryptoVectorsTest \
 *        ../docs/crypto-test-vectors.json
 */
public final class CryptoVectorsTest {
    private static int passed, failed;

    private static void check(boolean ok, String name) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }

    private static byte[] unhex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(
                    s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static String field(String obj, String name) {
        Matcher m = Pattern.compile(
                "\"" + name + "\":\\s*\"([0-9a-f]*)\"").matcher(obj);
        return m.find() ? m.group(1) : null;
    }

    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(
                Paths.get(args.length > 0 ? args[0]
                        : "../docs/crypto-test-vectors.json")),
                StandardCharsets.UTF_8);
        Matcher cases = Pattern.compile(
                "\\{\\s*\"id\":\\s*\"([^\"]+)\"(.*?)\\n    \\}",
                Pattern.DOTALL).matcher(json);
        int n = 0;
        while (cases.find()) {
            n++;
            String id = cases.group(1), body = cases.group(2);
            byte[] key = unhex(field(body, "key"));
            byte[] nonce = unhex(field(body, "nonce"));
            byte[] pt = unhex(field(body, "pt"));
            byte[] aad = unhex(field(body, "aad"));
            byte[] expect = unhex(field(body, "ct") + field(body, "tag"));
            byte[] sealed = PackageCrypto.encryptChunk(
                    key, nonce, aad, pt);
            check(Arrays.equals(sealed, expect), id + " seal");
            check(Arrays.equals(PackageCrypto.decryptChunk(
                    key, nonce, aad, sealed), pt), id + " open");
            // Negatives: tampered ct/tag/aad/nonce/key, truncated.
            byte[][] badSealed = new byte[3][];
            badSealed[0] = sealed.clone();
            if (badSealed[0].length > 16) badSealed[0][0] ^= 1;
            else badSealed[0][0] ^= 1; // empty pt: flip tag
            badSealed[1] = sealed.clone();
            badSealed[1][badSealed[1].length - 1] ^= 1;
            badSealed[2] = Arrays.copyOf(sealed, sealed.length - 1);
            String[] names = {"tamper-ct/tag", "tamper-tag", "truncate"};
            for (int i = 0; i < 3; i++) {
                boolean rejected = false;
                try {
                    PackageCrypto.decryptChunk(
                            key, nonce, aad, badSealed[i]);
                } catch (Exception e) { rejected = true; }
                check(rejected, id + " " + names[i] + " rejected");
            }
            byte[] badNonce = nonce.clone(); badNonce[0] ^= 1;
            byte[] badKey = key.clone(); badKey[0] ^= 1;
            byte[] badAad = aad.length > 0 ? aad.clone()
                    : new byte[]{1};
            if (aad.length > 0) badAad[0] ^= 1;
            boolean r1 = false, r2 = false, r3 = false;
            try { PackageCrypto.decryptChunk(key, badNonce, aad, sealed); }
            catch (Exception e) { r1 = true; }
            try { PackageCrypto.decryptChunk(badKey, nonce, aad, sealed); }
            catch (Exception e) { r2 = true; }
            try { PackageCrypto.decryptChunk(key, nonce, badAad, sealed); }
            catch (Exception e) { r3 = true; }
            check(r1 && r2 && r3, id + " wrong nonce/key/aad rejected");
        }
        check(n >= 8, "vector count >= 8 (" + n + ")");

        // LAN: deterministic nonce, counter from 1, renumber rejected.
        byte[] k = new byte[32];
        Arrays.fill(k, (byte) 0x42);
        LanProtocol.EncSession a = new LanProtocol.EncSession(
                k, k, new SecureRandom());
        LanProtocol.EncSession b = new LanProtocol.EncSession(
                k, k, new SecureRandom());
        LanProtocol.EncFrame f1 = a.seal("hello");
        check(f1.counter == 1, "lan first counter == 1");
        check("hello".equals(b.open(f1.counter, f1.data)),
                "lan cross open");
        LanProtocol.EncFrame f2 = a.seal("world");
        boolean renumberRejected = false;
        try { b.open(99, f2.data); }
        catch (Exception e) { renumberRejected = true; }
        check(renumberRejected, "lan renumbered frame rejected");
        check("world".equals(b.open(f2.counter, f2.data)),
                "lan second frame still opens after reject");

        System.out.println("CryptoVectorsTest: " + passed
                + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
