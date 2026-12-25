// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// HSGCMCore.h — the ONE hand-written AES-256-GCM core on iOS,
// shared by LAN v2 (HSLAN.m) and encrypted packages
// (HSPackageCrypto.m). Why hand-written: the app is ObjC built
// by Linux clang cross-compile (ios/build.sh, ubuntu CI) —
// CryptoKit is Swift-only and CommonCrypto exposes no public
// GCM API (CCCryptorGCM* is SPI/private). AES block encryption
// itself is CommonCrypto CCCrypt ECB (hardware AES); only
// CTR keystream + GHASH are here. Pinned by NIST/McGrew
// known-answer vectors in docs/crypto-test-vectors.json,
// executed in CI by tools/crypto-crosscheck.py against this
// exact marked region. Do not add a second copy anywhere.
#ifndef HS_GCM_CORE_H
#define HS_GCM_CORE_H
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <CommonCrypto/CommonCryptor.h>
// HSGCM-CORE-BEGIN
// AES-256 block encryption of `blocks` 16-byte blocks (ECB).
static int hs_gcm_aes256_ecb_encrypt(const uint8_t key[32],
                                    const uint8_t *in, uint8_t *out,
                                    size_t blocks) {
    size_t moved = 0;
    CCCryptorStatus st = CCCrypt(kCCEncrypt, kCCAlgorithmAES,
        kCCOptionECBMode, key, 32, NULL, in, blocks * 16,
        out, blocks * 16, &moved);
    return st == kCCSuccess && moved == blocks * 16;
}
// GHASH multiplication in GF(2^128), SP 800-38D Algorithm 1
// (bit-reflected convention, R = 11100001 || 0^120).
static void hs_gcm_gf128_mul(const uint8_t x[16], const uint8_t y[16],
                            uint8_t out[16]) {
    uint8_t z[16] = {0};
    uint8_t v[16];
    memcpy(v, y, 16);
    for (int i = 0; i < 16; i++) {
        for (int bit = 7; bit >= 0; bit--) {
            // Branchless: mask is 0xff when the bit is set.
            uint8_t mask = (uint8_t)(0 - ((x[i] >> bit) & 1));
            for (int j = 0; j < 16; j++) z[j] ^= v[j] & mask;
            int lsb = v[15] & 1;
            for (int j = 15; j > 0; j--)
                v[j] = (uint8_t)((v[j] >> 1) | ((v[j - 1] & 1) << 7));
            v[0] >>= 1;
            v[0] ^= 0xe1 & (uint8_t)(0 - lsb);
        }
    }
    memcpy(out, z, 16);
}
static void hs_gcm_ghash(const uint8_t h[16], const uint8_t *aad,
                        size_t aadLen, const uint8_t *ct,
                        size_t ctLen, uint8_t out[16]) {
    uint8_t y[16] = {0};
    const uint8_t *parts[2] = {aad, ct};
    size_t lens[2] = {aadLen, ctLen};
    for (int part = 0; part < 2; part++) {
        size_t off = 0;
        while (off < lens[part]) {
            size_t take = lens[part] - off < 16
                ? lens[part] - off : 16;
            for (size_t i = 0; i < take; i++)
                y[i] ^= parts[part][off + i];
            hs_gcm_gf128_mul(y, h, y);
            off += take;
        }
    }
    uint8_t lenBlock[16] = {0};
    uint64_t aadBits = (uint64_t)aadLen * 8;
    uint64_t ctBits = (uint64_t)ctLen * 8;
    for (int i = 0; i < 8; i++) {
        lenBlock[7 - i] = (uint8_t)(aadBits >> (8 * i));
        lenBlock[15 - i] = (uint8_t)(ctBits >> (8 * i));
    }
    for (int i = 0; i < 16; i++) y[i] ^= lenBlock[i];
    hs_gcm_gf128_mul(y, h, y);
    memcpy(out, y, 16);
}
// AES-256-GCM seal/open, 12-byte nonce, 16-byte tag.
// ct may alias pt. Returns 1 on success (open: tag verified in
// constant time before any plaintext is released).
static int hs_gcm_aes256_gcm(const uint8_t key[32],
                            const uint8_t nonce[12],
                            const uint8_t *in, size_t len,
                            const uint8_t *aad, size_t aadLen,
                            uint8_t *out, uint8_t tag[16],
                            int encrypt) {
    // inc32 must never wrap into J0: refuse > (2^32-2) blocks.
    if (len > (size_t)0xfffffffe * 16) return 0;
    size_t blocks = (len + 15) / 16;
    // Counter blocks: J0 = nonce||1 (tag mask), data counters
    // start at nonce||2 (inc32). One ECB batch for all of them.
    uint8_t *counters = malloc((blocks + 1) * 16);
    uint8_t *stream = malloc((blocks + 1) * 16);
    if (!counters || !stream) {
        free(counters); free(stream);
        return 0;
    }
    for (size_t i = 0; i <= blocks; i++) {
        memcpy(counters + i * 16, nonce, 12);
        uint32_t ctr = (uint32_t)(i + 1);
        counters[i * 16 + 12] = (uint8_t)(ctr >> 24);
        counters[i * 16 + 13] = (uint8_t)(ctr >> 16);
        counters[i * 16 + 14] = (uint8_t)(ctr >> 8);
        counters[i * 16 + 15] = (uint8_t)ctr;
    }
    int ok = hs_gcm_aes256_ecb_encrypt(key, counters, stream,
                                      blocks + 1);
    if (!ok) { free(counters); free(stream); return 0; }
    const uint8_t *ctForTag = encrypt ? out : in;
    if (!encrypt) {
        // Verify first: GHASH over the received ciphertext.
        uint8_t h[16] = {0};
        uint8_t hEnc[16];
        if (!hs_gcm_aes256_ecb_encrypt(key, h, hEnc, 1)) {
            free(counters); free(stream);
            return 0;
        }
        uint8_t s[16], expect[16];
        hs_gcm_ghash(hEnc, aad, aadLen, in, len, s);
        for (int i = 0; i < 16; i++)
            expect[i] = (uint8_t)(s[i] ^ stream[i]);
        uint8_t diff = 0;
        for (int i = 0; i < 16; i++) diff |= expect[i] ^ tag[i];
        if (diff != 0) { free(counters); free(stream); return 0; }
    }
    for (size_t i = 0; i < len; i++)
        out[i] = (uint8_t)(in[i] ^ stream[16 + i]);
    if (encrypt) {
        uint8_t h[16] = {0};
        uint8_t hEnc[16];
        if (!hs_gcm_aes256_ecb_encrypt(key, h, hEnc, 1)) {
            free(counters); free(stream);
            return 0;
        }
        uint8_t s[16];
        hs_gcm_ghash(hEnc, aad, aadLen, ctForTag, len, s);
        for (int i = 0; i < 16; i++)
            tag[i] = (uint8_t)(s[i] ^ stream[i]);
    }
    { volatile uint8_t *p1 = counters, *p2 = stream;
      for (size_t i = 0; i < (blocks + 1) * 16; i++) { p1[i] = 0; p2[i] = 0; } }
    free(counters);
    free(stream);
    return 1;
}
// HSGCM-CORE-END
#endif
