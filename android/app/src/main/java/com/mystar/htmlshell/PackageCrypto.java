/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypted {@code .stardock} packages (1.8.2).
 *
 * Scope, deliberately narrow: encryption is opt-in content
 * protection (curated listings, or a creator packing a share
 * package with protection explicitly switched on — default off).
 * Ordinary self-made / shared packages carry no {@code encryption}
 * block, import exactly as before, and are never gated,
 * re-encrypted or restricted by anything in this class.
 *
 * Format (agreed cross-platform):
 * <pre>
 * manifest.json (plaintext, so the confirm dialog can show it):
 *   "encryption": {"algorithm": "AES-256-GCM", "version": 1,
 *                  "keyId": "...",            // optional
 *                  "aad": "...",              // optional
 *                  "kdf": "PBKDF2-HMAC-SHA256",// optional
 *                  "salt": "&lt;base64|hex&gt;", "iterations": 210000}
 * content files:  index.html.enc, assets/app.js.enc, ...
 *   bytes = nonce(12) || AES-256-GCM ciphertext || tag(16)
 *   logical name = entry name with the ".enc" suffix stripped.
 * Plain files next to the .enc files (e.g. a preview icon) are
 * allowed and imported as-is; the packager chooses what to encrypt.
 * </pre>
 *
 * The licence key is supplied by the user at import time, either as
 * a {@code .key} file or as a pasted key code. Accepted material:
 * raw 32 bytes, 64-char hex, base64/base64url of 32 bytes, a small
 * JSON object carrying one of those under key/code/licenseKey, or —
 * when the manifest declares a PBKDF2 kdf — a human passphrase.
 * A bare human code with no declared kdf falls back to
 * SHA-256(code) so simple packagers that hash a code still work;
 * official packages should ship a random 32-byte key (or PBKDF2).
 *
 * Decryption is streaming: fixed buffers, plaintext written chunk by
 * chunk to the import staging directory, never whole-file in memory.
 * Note the AEAD streaming caveat: plaintext reaches staging before
 * the tag is verified at end-of-stream. That is safe here because
 * staging is only swapped into the profile after EVERY entry (and
 * the manifest binding) verifies; any failure deletes staging and
 * the previous site is untouched.
 *
 * Pure Java (no Android types) so desktop-JVM tests pin the format;
 * Android Keystore storage of the resolved key lives in KeyVault.
 */
final class PackageCrypto {

    private PackageCrypto() {
    }

    static final String ALGORITHM = "AES-256-GCM";
    static final int ENCRYPTION_VERSION = 1;
    static final int KEY_BYTES = 32;
    static final int NONCE_BYTES = 12;
    static final int TAG_BYTES = 16;
    /** nonce + tag: smallest legal .enc entry (empty plaintext). */
    static final int OVERHEAD_BYTES = NONCE_BYTES + TAG_BYTES;
    static final String ENC_SUFFIX = ".enc";
    /** .key files are tiny; anything bigger is not a key file. */
    static final int MAX_KEY_FILE_BYTES = 64 * 1024;

    /** Error codes, mapped to strings by MainActivity. */
    static final String ERR_KEY_REQUIRED = "PKG_KEY_REQUIRED";
    /** Wrong key, corrupt ciphertext, or a key bound to another
     *  device: GCM cannot (and must not) distinguish these. */
    static final String ERR_KEY_INVALID = "PKG_KEY_INVALID";
    static final String ERR_ENC_UNSUPPORTED =
            "PKG_ENCRYPTION_UNSUPPORTED";
    static final String ERR_ENC_INVALID = "PKG_ENCRYPTION_INVALID";
    /** Chunked package bound to a different device fingerprint. */
    static final String ERR_DEVICE_MISMATCH =
            "PKG_DEVICE_MISMATCH";

    private static final int BUFFER_BYTES = 128 * 1024;

    /** Called with each plaintext chunk before it is written; the
     *  importer enforces cancel / total-size / free-space there. */
    interface ChunkSink {
        void onPlaintext(long chunkBytes) throws IOException;
    }

    static boolean isEncryptedEntry(String name) {
        return name != null && name.length() > ENC_SUFFIX.length()
                && name.toLowerCase(Locale.ROOT).endsWith(ENC_SUFFIX);
    }

    /** "a/b.js.enc" -> "a/b.js"; non-.enc names pass through. */
    static String logicalName(String name) {
        if (!isEncryptedEntry(name)) return name;
        return name.substring(0, name.length() - ENC_SUFFIX.length());
    }

    /**
     * Where a resolved key is stored in the vault: the manifest
     * keyId when the packager set one, else a package-identity slot
     * so re-importing the same official package on this device does
     * not ask again. A different package colliding on the identity
     * slot simply fails GCM verification and the user is re-prompted.
     */
    static String storageId(PackageManifest manifest) {
        if (manifest == null) return null;
        if (manifest.isChunkedEncrypted()
                && manifest.encDistributionId != null) {
            return "dist:" + manifest.encDistributionId;
        }
        if (manifest.encKeyId != null
                && !manifest.encKeyId.trim().isEmpty()) {
            return "keyid:" + manifest.encKeyId.trim();
        }
        return "pkg:" + String.valueOf(manifest.name) + "|"
                + String.valueOf(manifest.author);
    }

    /** Short non-secret fingerprint for logs (never log the key). */
    static String fingerprint(byte[] key) {
        if (key == null) return "-";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(key);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format(Locale.ROOT, "%02x",
                        digest[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "-";
        }
    }

    /**
     * Resolve user-supplied material to the 32-byte package key.
     * Exactly one of {@code code} (pasted) / {@code fileBytes}
     * (.key file) is expected; returns null when the material is
     * unusable (caller shows the invalid-key message).
     */
    static byte[] resolveKey(String code, byte[] fileBytes,
                             PackageManifest manifest) {
        String text = null;
        if (code != null && !code.trim().isEmpty()) {
            text = code.trim();
        } else if (fileBytes != null && fileBytes.length > 0
                && fileBytes.length <= MAX_KEY_FILE_BYTES) {
            // Raw binary key file: exactly 32 bytes that are not
            // plain printable text (a 32-char text code is handled
            // by the text path below).
            if (fileBytes.length == KEY_BYTES
                    && !looksLikeText(fileBytes)) {
                return fileBytes.clone();
            }
            text = new String(fileBytes, StandardCharsets.UTF_8)
                    .trim();
        }
        if (text == null || text.isEmpty()) return null;
        text = extractJsonKey(text);
        if (text == null || text.isEmpty()) return null;

        if (manifest != null && manifest.encKdf != null
                && manifest.encKdf.toUpperCase(Locale.ROOT)
                        .startsWith("PBKDF2")) {
            return derivePbkdf2(text, manifest);
        }
        // Chunked format: HKDF is applied later, when unwrapping
        // the CEK; here the material is the raw licence secret.
        byte[] parsed = parseKeyText(text);
        if (parsed != null) return parsed;
        if (text.regionMatches(true, 0, "SDKEY1-", 0, 7)) {
            // A malformed SDKEY1 code is a typo/truncation, not a
            // human passphrase: never derive a key from it.
            return null;
        }
        // Human code with no declared kdf: SHA-256 fallback (see
        // class doc). Short codes are refused outright — they are
        // typos or truncated pastes, not licences.
        if (text.length() >= 8) {
            try {
                return MessageDigest.getInstance("SHA-256").digest(
                        text.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private static boolean looksLikeText(byte[] bytes) {
        for (byte b : bytes) {
            int c = b & 0xff;
            if (c < 0x09 || (c > 0x0d && c < 0x20) || c == 0x7f) {
                return false;
            }
        }
        return true;
    }

    /** {"key":"..."} / {"code":...} / {"licenseKey":...} -> value;
     *  non-JSON text passes through unchanged. */
    static String extractJsonKey(String text) {
        String t = text.trim();
        if (!t.startsWith("{")) return t;
        for (String field : new String[]{"licenseSecret",
                "licenseKey", "key", "keyCode", "code", "secret"}) {
            String value = jsonStringField(t, field);
            if (value != null && !value.isEmpty()) return value;
        }
        return null;
    }

    /** First "field":"value" string in a flat JSON object, or
     *  null. Deliberately tiny: .key files are machine-written
     *  flat JSON (docs/package-encryption.md); anything fancier
     *  is rejected by the caller's shape checks. */
    static String jsonStringField(String json, String field) {
        if (json == null || field == null) return null;
        String needle = "\"" + field + "\"";
        int at = json.indexOf(needle);
        if (at < 0) return null;
        int colon = json.indexOf(':', at + needle.length());
        if (colon < 0) return null;
        int open = json.indexOf('"', colon);
        if (open < 0) return null;
        int close = json.indexOf('"', open + 1);
        if (close < 0) return null;
        return json.substring(open + 1, close).trim();
    }

    /** A parsed .key licence file (key-first import: the key is
     *  stored device-bound before its package arrives). */
    static final class ParsedKey {
        final String distributionId;
        final String packageId;
        final byte[] secret;

        ParsedKey(String distributionId, String packageId,
                  byte[] secret) {
            this.distributionId = distributionId;
            this.packageId = packageId;
            this.secret = secret;
        }
    }

    /**
     * Strict .key file parse for key-first import: format must be
     * "stardock-key", distributionId 32 lowercase hex, licence
     * secret base64 of exactly 32 bytes. Returns null on any
     * deviation (caller shows the invalid-key-file message; never
     * throws, never partially stores).
     */
    static ParsedKey parseKeyFile(byte[] fileBytes) {
        if (fileBytes == null || fileBytes.length == 0
                || fileBytes.length > MAX_KEY_FILE_BYTES) {
            return null;
        }
        String text = new String(fileBytes,
                StandardCharsets.UTF_8).trim();
        if (!text.startsWith("{")
                || !"stardock-key".equals(
                        jsonStringField(text, "format"))) {
            return null;
        }
        String distId = jsonStringField(text, "distributionId");
        if (distId == null || distId.length() != 32
                || !isHex(distId)
                || !distId.equals(distId.toLowerCase(Locale.ROOT))) {
            return null;
        }
        byte[] secret = tryBase64(
                jsonStringField(text, "licenseSecret"));
        if (secret == null || secret.length != KEY_BYTES) {
            return null;
        }
        return new ParsedKey(distId,
                jsonStringField(text, "packageId"), secret);
    }

    /** Vault slot for a key imported before its package. Matches
     *  storageId() for chunked packages, so the later package
     *  import finds it without asking again. */
    static String storageIdForDistribution(String distributionId) {
        return distributionId == null ? null
                : "dist:" + distributionId;
    }

    /** Hex (64) or base64/base64url (32 bytes) -> key, else null. */
    static byte[] parseKeyText(String text) {
        if (text == null) return null;
        String t = text.trim();
        // SDKEY1-<Crockford base32, grouped by 4> key codes
        // (desktop/tools format; O->0, I/L->1 tolerated on input).
        if (t.regionMatches(true, 0, "SDKEY1-", 0, 7)) {
            String body = t.substring(7).replaceAll("[\\s\\-]", "");
            byte[] decoded = body.length() == 52
                    ? decodeBase32(body) : null;
            if (decoded != null && decoded.length == KEY_BYTES
                    && encodeBase32(decoded).equals(
                            body.toUpperCase(Locale.ROOT))) {
                return decoded;
            }
            return null;
        }
        // Tolerate grouping separators in pasted codes.
        String compact = t.replaceAll("[\\s\\-]", "");
        String hex = compact;
        if (hex.startsWith("0x") || hex.startsWith("0X")) {
            hex = hex.substring(2);
        }
        if (hex.length() == KEY_BYTES * 2 && isHex(hex)) {
            byte[] out = new byte[KEY_BYTES];
            for (int i = 0; i < KEY_BYTES; i++) {
                out[i] = (byte) Integer.parseInt(
                        hex.substring(i * 2, i * 2 + 2), 16);
            }
            return out;
        }
        // Base64: try the original (url-safe alphabet keeps -/_)
        // and the whitespace-stripped form.
        for (String candidate : new String[]{
                t.replaceAll("\\s", ""), compact}) {
            byte[] decoded = tryBase64(candidate);
            if (decoded != null && decoded.length == KEY_BYTES) {
                return decoded;
            }
        }
        return null;
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    static byte[] tryBase64(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return Base64.getDecoder().decode(s);
        } catch (IllegalArgumentException ignored) {
        }
        try {
            return Base64.getUrlDecoder().decode(s);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /** Salt fields accept base64 or hex. */
    static byte[] decodeSalt(String salt) {
        if (salt == null) return null;
        String t = salt.trim();
        if (t.length() % 2 == 0 && isHex(t) && t.length() >= 16) {
            byte[] out = new byte[t.length() / 2];
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) Integer.parseInt(
                        t.substring(i * 2, i * 2 + 2), 16);
            }
            return out;
        }
        return tryBase64(t);
    }

    private static byte[] derivePbkdf2(String passphrase,
                                       PackageManifest manifest) {
        try {
            byte[] salt = decodeSalt(manifest.encSalt);
            if (salt == null || salt.length < 8) return null;
            // Floor: a manifest claiming 1 iteration must not
            // weaken passphrase derivation below the default.
            int iterations = Math.max(manifest.encIterations, 210_000);
            PBEKeySpec spec = new PBEKeySpec(
                    passphrase.toCharArray(), salt, iterations,
                    KEY_BYTES * 8);
            try {
                return SecretKeyFactory
                        .getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (Exception e) {
            return null;
        }
    }

    /*
     * Streaming AES-256-GCM, implemented as AES-CTR + GHASH.
     *
     * Why not Cipher "AES/GCM/NoPadding" update()? Several
     * providers (SunJCE measured; Conscrypt builds vary) buffer
     * ALL decrypt input until doFinal so no unauthenticated
     * plaintext is released — a 500MB official package would sit
     * whole in memory, breaking the streaming contract. Manual
     * CTR+GHASH is constant-memory on every provider and produces
     * byte-identical output (pinned against Cipher test vectors
     * in PackageCryptoTest). Plaintext reaches staging before the
     * tag check at end-of-stream; staging is discarded on any
     * failure, so nothing unauthenticated is ever installed.
     */
    private static final class GcmStream {
        private final Cipher ecb;
        private final long[][] tableHi = new long[16][256];
        private final long[][] tableLo = new long[16][256];
        private long sHi, sLo;         // GHASH accumulator
        private final byte[] j0 = new byte[16];
        private long counter = 2;      // first CTR counter (J0+1)
        private long aadBytes;
        private long cipherBytes;
        private final byte[] partial = new byte[16];
        private int partialLen;

        GcmStream(byte[] key, byte[] nonce, String aad)
                throws IOException {
            this(key, nonce, aad == null || aad.isEmpty() ? null
                    : aad.getBytes(StandardCharsets.UTF_8));
        }

        GcmStream(byte[] key, byte[] nonce, byte[] aad)
                throws IOException {
            if (key == null || key.length != KEY_BYTES
                    || nonce == null
                    || nonce.length != NONCE_BYTES) {
                throw new IOException(ERR_KEY_INVALID);
            }
            try {
                ecb = Cipher.getInstance("AES/ECB/NoPadding");
                ecb.init(Cipher.ENCRYPT_MODE,
                        new SecretKeySpec(key, "AES"));
            } catch (Exception e) {
                throw new IOException(ERR_KEY_INVALID);
            }
            System.arraycopy(nonce, 0, j0, 0, NONCE_BYTES);
            j0[15] = 1;
            // H = E_K(0^128); build byte-table for GHASH multiply:
            // table[i][v] = (block with byte v at position i) * H.
            // Multiplication distributes over XOR, so a block
            // multiply becomes 16 lookups + XORs instead of a
            // 128-step bit loop per block.
            byte[] h = encryptBlock(new byte[16]);
            long hHi = getLong(h, 0), hLo = getLong(h, 8);
            for (int i = 0; i < 16; i++) {
                for (int v = 1; v < 256; v++) {
                    byte[] block = new byte[16];
                    block[i] = (byte) v;
                    long[] product = multiply(
                            getLong(block, 0), getLong(block, 8),
                            hHi, hLo);
                    tableHi[i][v] = product[0];
                    tableLo[i][v] = product[1];
                }
            }
            if (aad != null && aad.length > 0) {
                aadBytes = aad.length;
                ghashUpdate(aad, 0, aad.length);
                ghashPadPartial();
            }
        }

        private byte[] encryptBlock(byte[] block) throws IOException {
            try {
                return ecb.doFinal(block);
            } catch (Exception e) {
                throw new IOException(ERR_KEY_INVALID);
            }
        }

        private static long getLong(byte[] b, int off) {
            long v = 0;
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (b[off + i] & 0xffL);
            }
            return v;
        }

        /** GF(2^128) multiply, GCM bit convention (SP 800-38D). */
        private static long[] multiply(long xHi, long xLo,
                                       long yHi, long yLo) {
            long zHi = 0, zLo = 0;
            long vHi = yHi, vLo = yLo;
            for (int i = 0; i < 128; i++) {
                long word = i < 64 ? xHi : xLo;
                int bit = (int) ((word >>> (63 - (i % 64))) & 1L);
                if (bit != 0) {
                    zHi ^= vHi;
                    zLo ^= vLo;
                }
                boolean lsb = (vLo & 1L) != 0;
                vLo = (vLo >>> 1) | (vHi << 63);
                vHi = vHi >>> 1;
                if (lsb) {
                    vHi ^= 0xe100000000000000L;
                }
            }
            return new long[]{zHi, zLo};
        }

        private void ghashBlock(long bHi, long bLo) {
            long xHi = sHi ^ bHi, xLo = sLo ^ bLo;
            long rHi = 0, rLo = 0;
            for (int i = 0; i < 8; i++) {
                int v = (int) (xHi >>> (56 - i * 8)) & 0xff;
                rHi ^= tableHi[i][v];
                rLo ^= tableLo[i][v];
            }
            for (int i = 0; i < 8; i++) {
                int v = (int) (xLo >>> (56 - i * 8)) & 0xff;
                rHi ^= tableHi[8 + i][v];
                rLo ^= tableLo[8 + i][v];
            }
            sHi = rHi;
            sLo = rLo;
        }

        /** Feed ciphertext bytes into GHASH (partial-block aware). */
        void ghashUpdate(byte[] buf, int off, int len) {
            int pos = off, remaining = len;
            if (partialLen > 0) {
                int take = Math.min(16 - partialLen, remaining);
                System.arraycopy(buf, pos, partial, partialLen,
                        take);
                partialLen += take;
                pos += take;
                remaining -= take;
                if (partialLen == 16) {
                    ghashBlock(getLong(partial, 0),
                            getLong(partial, 8));
                    partialLen = 0;
                }
            }
            while (remaining >= 16) {
                ghashBlock(getLong(buf, pos), getLong(buf, pos + 8));
                pos += 16;
                remaining -= 16;
            }
            if (remaining > 0) {
                System.arraycopy(buf, pos, partial, 0, remaining);
                partialLen = remaining;
            }
        }

        private void ghashPadPartial() {
            if (partialLen == 0) return;
            Arrays.fill(partial, partialLen, 16, (byte) 0);
            ghashBlock(getLong(partial, 0), getLong(partial, 8));
            partialLen = 0;
        }

        /**
         * CTR-transform len bytes in place (encrypt == decrypt).
         * Caller GHASHes the ciphertext side. Counter overflow
         * (2^32 blocks) is refused; import caps are far below it.
         */
        void ctrTransform(byte[] buf, int off, int len)
                throws IOException {
            int blocks = (len + 15) / 16;
            if (counter + blocks > 0xffffffffL) {
                throw new IOException(ERR_ENC_INVALID);
            }
            byte[] counters = new byte[blocks * 16];
            for (int i = 0; i < blocks; i++) {
                System.arraycopy(j0, 0, counters, i * 16, 12);
                long c = counter + i;
                counters[i * 16 + 12] = (byte) (c >>> 24);
                counters[i * 16 + 13] = (byte) (c >>> 16);
                counters[i * 16 + 14] = (byte) (c >>> 8);
                counters[i * 16 + 15] = (byte) c;
            }
            counter += blocks;
            byte[] keystream;
            try {
                keystream = ecb.doFinal(counters);
            } catch (Exception e) {
                throw new IOException(ERR_KEY_INVALID);
            }
            for (int i = 0; i < len; i++) {
                buf[off + i] ^= keystream[i];
            }
            Arrays.fill(keystream, (byte) 0);
            cipherBytes += len;
        }

        /** Final tag: GHASH(AAD, C, lengths) xor E_K(J0). */
        byte[] tag() throws IOException {
            ghashPadPartial();
            ghashBlock(aadBytes * 8, cipherBytes * 8);
            byte[] mask = encryptBlock(j0);
            byte[] tag = new byte[TAG_BYTES];
            long tHi = sHi ^ getLong(mask, 0);
            long tLo = sLo ^ getLong(mask, 8);
            for (int i = 0; i < 8; i++) {
                tag[i] = (byte) (tHi >>> (56 - i * 8));
                tag[8 + i] = (byte) (tLo >>> (56 - i * 8));
            }
            return tag;
        }
    }


    private static final String B32_ALPHABET =
            "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    static String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder();
        int bits = 0, value = 0;
        for (byte b : data) {
            value = (value << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                out.append(B32_ALPHABET.charAt(
                        (value >>> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) {
            out.append(B32_ALPHABET.charAt(
                    (value << (5 - bits)) & 31));
        }
        return out.toString();
    }

    static byte[] decodeBase32(String text) {
        String clean = text.toUpperCase(Locale.ROOT)
                .replace('O', '0').replace('I', '1')
                .replace('L', '1');
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        int bits = 0, value = 0;
        for (int i = 0; i < clean.length(); i++) {
            int idx = B32_ALPHABET.indexOf(clean.charAt(i));
            if (idx < 0) return null;
            value = (value << 5) | idx;
            bits += 5;
            if (bits >= 8) {
                out.write((value >>> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }

    /** SDKEY1-XXXX-... display form of a key (for tests/logs of
     *  format parity; the app never shows a stored key). */
    static String formatKeyCode(byte[] key) {
        String body = encodeBase32(key);
        StringBuilder sb = new StringBuilder("SDKEY1-");
        for (int i = 0; i < body.length(); i += 4) {
            if (i > 0) sb.append('-');
            sb.append(body, i, Math.min(body.length(), i + 4));
        }
        return sb.toString();
    }

    // ---- chunked tools format (docs/package-encryption.md) ----

    /** HKDF-SHA256 (RFC 5869), 32-byte output. */
    static byte[] hkdfSha256(byte[] ikm, byte[] salt, byte[] info) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance(
                    "HmacSHA256");
            mac.init(new SecretKeySpec(
                    salt != null && salt.length > 0 ? salt
                            : new byte[32], "HmacSHA256"));
            byte[] prk = mac.doFinal(ikm);
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            mac.update(info);
            mac.update((byte) 1);
            return mac.doFinal();
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] joinBytes(Object... parts) {
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        for (Object part : parts) {
            if (part instanceof byte[]) {
                byte[] b = (byte[]) part;
                out.write(b, 0, b.length);
            } else if (part instanceof String) {
                byte[] b = ((String) part).getBytes(
                        StandardCharsets.UTF_8);
                out.write(b, 0, b.length);
            } else if (part instanceof Integer) {
                out.write((Integer) part);
            }
        }
        return out.toByteArray();
    }

    static String deviceFingerprintHash(String fingerprint) {
        if (fingerprint == null) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(fingerprint.getBytes(
                            StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x",
                        b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] deriveAuthorizationKey(
            byte[] licenseSecret, PackageManifest manifest,
            String deviceFingerprint) {
        java.io.ByteArrayOutputStream info =
                new java.io.ByteArrayOutputStream();
        byte[] prefix = joinBytes("stardock-ak-v1", 0,
                manifest.encBindingType);
        info.write(prefix, 0, prefix.length);
        if ("device".equals(manifest.encBindingType)) {
            if (deviceFingerprint == null) return null;
            byte[] fp = joinBytes(0, deviceFingerprint);
            info.write(fp, 0, fp.length);
        }
        return hkdfSha256(licenseSecret,
                tryBase64(manifest.encSalt), info.toByteArray());
    }

    private static byte[] wrapAad(PackageManifest manifest) {
        return joinBytes("stardock-wrap-v1", 0,
                manifest.encDistributionId, 0,
                manifest.pkgId == null ? "" : manifest.pkgId, 0,
                manifest.encBindingType, 0,
                manifest.encFingerprintHash == null
                        ? "" : manifest.encFingerprintHash);
    }

    /**
     * Unwrap the chunked format's content key (CEK) from the
     * user-supplied licence secret. Returns null on wrong secret;
     * throws IOException(ERR_DEVICE_MISMATCH) when the package is
     * bound to a different device fingerprint — that case must be
     * told apart so the UI can say "issued for another device"
     * instead of "wrong key".
     */
    static byte[] unwrapContentKey(byte[] licenseSecret,
                                   PackageManifest manifest,
                                   String deviceFingerprint)
            throws IOException {
        if (licenseSecret == null
                || licenseSecret.length != KEY_BYTES
                || manifest == null
                || !manifest.isChunkedEncrypted()) {
            return null;
        }
        if ("device".equals(manifest.encBindingType)) {
            String hash = deviceFingerprintHash(deviceFingerprint);
            if (hash == null
                    || !hash.equals(manifest.encFingerprintHash)) {
                throw new IOException(ERR_DEVICE_MISMATCH);
            }
        }
        byte[] ak = deriveAuthorizationKey(licenseSecret, manifest,
                deviceFingerprint);
        byte[] wrapped = tryBase64(manifest.encWrappedKey);
        if (ak == null || wrapped == null
                || wrapped.length != NONCE_BYTES + KEY_BYTES
                        + TAG_BYTES) {
            return null;
        }
        byte[] nonce = Arrays.copyOfRange(wrapped, 0, NONCE_BYTES);
        byte[] body = Arrays.copyOfRange(wrapped, NONCE_BYTES,
                wrapped.length);
        try {
            return decryptChunk(ak, nonce, wrapAad(manifest), body);
        } catch (IOException e) {
            return null;
        } finally {
            wipe(ak);
        }
    }

    /** Packager parity: wrap a CEK for a manifest being built. */
    static byte[] wrapContentKey(byte[] licenseSecret, byte[] cek,
                                 PackageManifest manifest,
                                 String deviceFingerprint,
                                 byte[] nonce) throws IOException {
        byte[] ak = deriveAuthorizationKey(licenseSecret, manifest,
                deviceFingerprint);
        if (ak == null) throw new IOException(ERR_ENC_INVALID);
        try {
            byte[] sealed = encryptChunk(ak, nonce,
                    wrapAad(manifest), cek);
            byte[] out = new byte[nonce.length + sealed.length];
            System.arraycopy(nonce, 0, out, 0, nonce.length);
            System.arraycopy(sealed, 0, out, nonce.length,
                    sealed.length);
            return out;
        } finally {
            wipe(ak);
        }
    }

    /** One-shot GCM encrypt of a bounded chunk (ct || tag). */
    static byte[] encryptChunk(byte[] key, byte[] nonce,
                               byte[] aad, byte[] plain)
            throws IOException {
        GcmStream gcm = new GcmStream(key, nonce, aad);
        byte[] body = plain.clone();
        gcm.ctrTransform(body, 0, body.length);
        gcm.ghashUpdate(body, 0, body.length);
        byte[] tag = gcm.tag();
        byte[] out = new byte[body.length + tag.length];
        System.arraycopy(body, 0, out, 0, body.length);
        System.arraycopy(tag, 0, out, body.length, tag.length);
        return out;
    }

    /** One-shot GCM decrypt of a bounded chunk (ct || tag). */
    static byte[] decryptChunk(byte[] key, byte[] nonce,
                               byte[] aad, byte[] sealed)
            throws IOException {
        if (sealed.length < TAG_BYTES) {
            throw new IOException(ERR_KEY_INVALID);
        }
        int bodyLen = sealed.length - TAG_BYTES;
        GcmStream gcm = new GcmStream(key, nonce, aad);
        gcm.ghashUpdate(sealed, 0, bodyLen);
        byte[] body = Arrays.copyOf(sealed, bodyLen);
        gcm.ctrTransform(body, 0, bodyLen);
        byte[] expected = gcm.tag();
        byte[] actual = Arrays.copyOfRange(sealed, bodyLen,
                sealed.length);
        if (!MessageDigest.isEqual(expected, actual)) {
            wipe(body);
            throw new IOException(ERR_KEY_INVALID);
        }
        return body;
    }

    private static byte[] chunkNonce(byte[] baseNonce, int fileIndex,
                                     long chunkIndex) {
        byte[] nonce = baseNonce.clone();
        long counter = ((long) fileIndex << 32) | chunkIndex;
        for (int i = 0; i < 8; i++) {
            nonce[11 - i] ^= (byte) (counter >>> (i * 8));
        }
        return nonce;
    }

    private static byte[] chunkAad(PackageManifest manifest,
                                   String path, int fileIndex,
                                   long chunkIndex, int flags,
                                   boolean isLast) {
        return joinBytes("stardock-enc-v1", 0,
                manifest.encDistributionId, 0, path, 0,
                String.valueOf(fileIndex), 0,
                String.valueOf(chunkIndex), 0,
                String.valueOf(flags), 0, isLast ? "1" : "0");
    }

    /**
     * Stream-decrypt one chunked-format file: records of
     * [u32be ctLen][flags][ct||tag], one chunk (<= chunkSize
     * plaintext) in memory at a time, zlib-inflated when flags
     * bit0 is set. One-record lookahead determines the last chunk
     * (bound into the AAD, so truncation/appendix fails the tag).
     */
    static long decryptChunkedStream(InputStream in,
                                     OutputStream out, byte[] cek,
                                     PackageManifest manifest,
                                     String path, int fileIndex,
                                     ChunkSink sink)
            throws IOException {
        if (cek == null || cek.length != KEY_BYTES) {
            throw new IOException(ERR_KEY_REQUIRED);
        }
        byte[] baseNonce = tryBase64(manifest.encBaseNonce);
        if (baseNonce == null) {
            throw new IOException(ERR_ENC_INVALID);
        }
        RecordReader reader = new RecordReader(in);
        byte[] record = reader.readRecord(manifest.encChunkSize);
        if (record == null) {
            throw new IOException(ERR_KEY_INVALID);
        }
        long chunkIndex = 0;
        long total = 0;
        while (record != null) {
            int flags = record[0] & 0xff;
            byte[] sealed = Arrays.copyOfRange(record, 1,
                    record.length);
            byte[] next = reader.readRecord(manifest.encChunkSize);
            boolean isLast = next == null;
            if ((flags & ~1) != 0) {
                throw new IOException(ERR_KEY_INVALID);
            }
            byte[] payload = decryptChunk(cek,
                    chunkNonce(baseNonce, fileIndex, chunkIndex),
                    chunkAad(manifest, path, fileIndex, chunkIndex,
                            flags, isLast),
                    sealed);
            byte[] plain = (flags & 1) != 0
                    ? inflateCapped(payload, manifest.encChunkSize)
                    : payload;
            if (plain.length > manifest.encChunkSize
                    || (!isLast
                            && plain.length
                                    != manifest.encChunkSize)) {
                throw new IOException(ERR_KEY_INVALID);
            }
            if (sink != null) sink.onPlaintext(plain.length);
            out.write(plain);
            total += plain.length;
            chunkIndex++;
            record = next;
        }
        return total;
    }

    /** Packager parity: chunked-encrypt one file. */
    static long encryptChunkedStream(InputStream in,
                                     OutputStream out, byte[] cek,
                                     PackageManifest manifest,
                                     String path, int fileIndex)
            throws IOException {
        byte[] baseNonce = tryBase64(manifest.encBaseNonce);
        if (baseNonce == null) {
            throw new IOException(ERR_ENC_INVALID);
        }
        byte[] current = readChunk(in, manifest.encChunkSize);
        if (current == null) current = new byte[0];
        long chunkIndex = 0;
        long total = 0;
        while (true) {
            byte[] next = current.length == manifest.encChunkSize
                    ? readChunk(in, manifest.encChunkSize) : null;
            boolean isLast = next == null;
            int flags = 0;
            byte[] payload = current;
            if (current.length > 0) {
                byte[] compressed = deflate(current);
                if (compressed.length < current.length) {
                    flags = 1;
                    payload = compressed;
                }
            }
            byte[] sealed = encryptChunk(cek,
                    chunkNonce(baseNonce, fileIndex, chunkIndex),
                    chunkAad(manifest, path, fileIndex, chunkIndex,
                            flags, isLast),
                    payload);
            out.write((sealed.length >>> 24) & 0xff);
            out.write((sealed.length >>> 16) & 0xff);
            out.write((sealed.length >>> 8) & 0xff);
            out.write(sealed.length & 0xff);
            out.write(flags);
            out.write(sealed);
            total += 5L + sealed.length;
            chunkIndex++;
            if (isLast) break;
            current = next;
        }
        return total;
    }

    private static byte[] readChunk(InputStream in, int size)
            throws IOException {
        byte[] buf = new byte[size];
        int got = 0;
        while (got < size) {
            int n = in.read(buf, got, size - got);
            if (n < 0) break;
            got += n;
        }
        if (got == 0) return null;
        return got == size ? buf : Arrays.copyOf(buf, got);
    }

    private static byte[] deflate(byte[] plain) throws IOException {
        java.util.zip.Deflater deflater =
                new java.util.zip.Deflater(
                        java.util.zip.Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(plain);
            deflater.finish();
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!deflater.finished()) {
                int n = deflater.deflate(buf);
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static byte[] inflateCapped(byte[] compressed, int cap)
            throws IOException {
        java.util.zip.Inflater inflater =
                new java.util.zip.Inflater();
        try {
            inflater.setInput(compressed);
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0) {
                    if (inflater.needsInput()
                            || inflater.needsDictionary()) {
                        throw new IOException(ERR_KEY_INVALID);
                    }
                }
                if (out.size() + n > cap) {
                    throw new IOException(ERR_KEY_INVALID);
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (java.util.zip.DataFormatException e) {
            throw new IOException(ERR_KEY_INVALID);
        } finally {
            inflater.end();
        }
    }

    /** Record framing reader: [u32be len][flags][blob]. Returns
     *  flags||blob, or null at clean EOF. */
    private static final class RecordReader {
        private final InputStream in;

        RecordReader(InputStream in) {
            this.in = in;
        }

        byte[] readRecord(int chunkSize) throws IOException {
            byte[] header = new byte[5];
            int got = 0;
            while (got < header.length) {
                int n = in.read(header, got, header.length - got);
                if (n < 0) break;
                got += n;
            }
            if (got == 0) return null;
            if (got < header.length) {
                throw new IOException(ERR_KEY_INVALID);
            }
            long len = ((header[0] & 0xffL) << 24)
                    | ((header[1] & 0xffL) << 16)
                    | ((header[2] & 0xffL) << 8)
                    | (header[3] & 0xffL);
            if (len < TAG_BYTES || len > chunkSize + TAG_BYTES) {
                throw new IOException(ERR_KEY_INVALID);
            }
            byte[] record = new byte[1 + (int) len];
            record[0] = header[4];
            got = 0;
            while (got < len) {
                int n = in.read(record, 1 + got, (int) len - got);
                if (n < 0) throw new IOException(ERR_KEY_INVALID);
                got += n;
            }
            return record;
        }
    }

    /**
     * Stream-decrypt one .enc entry: nonce(12) prefix, then
     * ciphertext+tag. Writes plaintext to {@code out} chunk by
     * chunk; returns the plaintext byte count. Any authentication
     * failure (wrong key / tampered / truncated) throws
     * IOException(ERR_KEY_INVALID) — possibly after some plaintext
     * reached {@code out}, which is why callers decrypt only into
     * disposable staging (see class doc).
     */
    static long decryptStream(InputStream in, OutputStream out,
                              byte[] key, String aad,
                              ChunkSink sink) throws IOException {
        if (key == null || key.length != KEY_BYTES) {
            throw new IOException(ERR_KEY_REQUIRED);
        }
        byte[] nonce = new byte[NONCE_BYTES];
        int got = 0;
        while (got < NONCE_BYTES) {
            int n = in.read(nonce, got, NONCE_BYTES - got);
            if (n < 0) throw new IOException(ERR_KEY_INVALID);
            got += n;
        }
        GcmStream gcm = new GcmStream(key, nonce, aad);
        // Hold back the trailing tag: only bytes beyond the last
        // TAG_BYTES in the window are ciphertext.
        byte[] window = new byte[BUFFER_BYTES + TAG_BYTES];
        int windowLen = 0;
        long total = 0;
        boolean eof = false;
        while (!eof) {
            while (windowLen < window.length && !eof) {
                int n = in.read(window, windowLen,
                        window.length - windowLen);
                if (n < 0) {
                    eof = true;
                } else {
                    windowLen += n;
                }
            }
            int cipherLen = windowLen - TAG_BYTES;
            if (cipherLen < 0) {
                throw new IOException(ERR_KEY_INVALID);
            }
            if (cipherLen > 0 && (eof || windowLen == window.length)) {
                gcm.ghashUpdate(window, 0, cipherLen);
                gcm.ctrTransform(window, 0, cipherLen);
                if (sink != null) sink.onPlaintext(cipherLen);
                out.write(window, 0, cipherLen);
                total += cipherLen;
                System.arraycopy(window, cipherLen, window, 0,
                        TAG_BYTES);
                windowLen = TAG_BYTES;
            }
        }
        if (windowLen != TAG_BYTES) {
            throw new IOException(ERR_KEY_INVALID);
        }
        byte[] expected = gcm.tag();
        byte[] actual = Arrays.copyOf(window, TAG_BYTES);
        boolean ok = MessageDigest.isEqual(expected, actual);
        Arrays.fill(window, (byte) 0);
        if (!ok) throw new IOException(ERR_KEY_INVALID);
        return total;
    }

    /**
     * Stream-encrypt (packager/test parity; the app itself never
     * encrypts user packages). {@code nonce} may be null for a
     * fresh random nonce.
     */
    static long encryptStream(InputStream in, OutputStream out,
                              byte[] key, String aad, byte[] nonce)
            throws IOException {
        if (key == null || key.length != KEY_BYTES) {
            throw new IOException(ERR_KEY_REQUIRED);
        }
        byte[] useNonce = nonce != null ? nonce.clone()
                : randomNonce();
        GcmStream gcm = new GcmStream(key, useNonce, aad);
        out.write(useNonce);
        byte[] buf = new byte[BUFFER_BYTES];
        long total = useNonce.length;
        int n;
        while ((n = readFully(in, buf)) > 0) {
            gcm.ctrTransform(buf, 0, n);
            gcm.ghashUpdate(buf, 0, n);
            out.write(buf, 0, n);
            total += n;
        }
        byte[] tag = gcm.tag();
        out.write(tag);
        return total + tag.length;
    }

    /** Read until buffer full or EOF (short reads are normal on
     *  zip streams; CTR/GHASH handle any length, but full buffers
     *  keep chunk counts and allocations down). */
    private static int readFully(InputStream in, byte[] buf)
            throws IOException {
        int got = 0;
        while (got < buf.length) {
            int n = in.read(buf, got, buf.length - got);
            if (n < 0) break;
            got += n;
        }
        return got;
    }

    private static byte[] randomNonce() {
        byte[] nonce = new byte[NONCE_BYTES];
        new SecureRandom().nextBytes(nonce);
        return nonce;
    }

    /** Zero a key copy when the caller is done with it. */
    static void wipe(byte[] key) {
        if (key != null) Arrays.fill(key, (byte) 0);
    }
}
