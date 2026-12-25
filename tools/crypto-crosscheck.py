#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Noncommercial license.
"""三端 AES-256-GCM 互验：同一向量文件 docs/crypto-test-vectors.json
在 iOS 手写 C 核心（抽 ios/HSGCMCore.h 标记区，OpenSSL shim CCCrypt）、
tools 打包后端（openssl + pure-python）、桌面 Node 代码路径上执行，
含篡改/截断/错 nonce/错 key/错 AAD 必须失败。安卓 JVM 版见
android/tests/CryptoVectorsTest.java（CI crypto-vectors job 跑）。

用法: python3 tools/crypto-crosscheck.py [--require-android]
缺 clang/OpenSSL 头文件或 javac 时对应项 SKIP 并打印；CI 传
--require-android 且装 libssl-dev，SKIP 即失败（防假绿）。
"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VECTORS = json.loads((ROOT / "docs/crypto-test-vectors.json")
                     .read_text(encoding="utf-8"))["cases"]
FAILURES = []


def check(ok, name):
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        FAILURES.append(name)


def run_ios():
    lan = (ROOT / "ios/HSGCMCore.h").read_text(encoding="utf-8")
    m = re.search(r"// HSGCM-CORE-BEGIN(.*?)// HSGCM-CORE-END",
                  lan, re.S)
    cc = shutil.which("clang") or shutil.which("cc")
    if not m or not cc or not Path("/usr/include/openssl/evp.h").exists():
        print("SKIP ios (no cc/openssl headers)")
        return False
    shim = r"""
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <openssl/evp.h>
#include <openssl/hmac.h>
typedef int CCCryptorStatus; enum { kCCSuccess = 0 };
enum { kCCEncrypt = 0, kCCAlgorithmAES = 0,
       kCCOptionECBMode = 2, kCCHmacAlgSHA256 = 3 };
typedef struct { HMAC_CTX *ctx; } CCHmacContext;
static void CCHmac(int alg, const void *k, size_t kl,
                   const void *d, size_t dl, void *out) {
    unsigned int l = 32; (void)alg;
    HMAC(EVP_sha256(), k, (int)kl, d, dl, out, &l);
}
static void CCHmacInit(CCHmacContext *c, int alg,
                       const void *k, size_t kl) {
    (void)alg; c->ctx = HMAC_CTX_new();
    HMAC_Init_ex(c->ctx, k, (int)kl, EVP_sha256(), NULL);
}
static void CCHmacUpdate(CCHmacContext *c, const void *d, size_t dl) {
    HMAC_Update(c->ctx, d, dl);
}
static void CCHmacFinal(CCHmacContext *c, void *out) {
    unsigned int l = 32; HMAC_Final(c->ctx, out, &l);
    HMAC_CTX_free(c->ctx);
}
static CCCryptorStatus CCCrypt(int op, int alg, int opts,
    const void *key, size_t kl, const void *iv, const void *in,
    size_t inlen, void *out, size_t outcap, size_t *moved) {
    (void)op; (void)alg; (void)opts; (void)kl; (void)iv; (void)outcap;
    EVP_CIPHER_CTX *ctx = EVP_CIPHER_CTX_new();
    int l1 = 0, l2 = 0;
    EVP_EncryptInit_ex(ctx, EVP_aes_256_ecb(), NULL, key, NULL);
    EVP_CIPHER_CTX_set_padding(ctx, 0);
    EVP_EncryptUpdate(ctx, out, &l1, in, (int)inlen);
    EVP_EncryptFinal_ex(ctx, (uint8_t *)out + l1, &l2);
    EVP_CIPHER_CTX_free(ctx);
    *moved = (size_t)(l1 + l2);
    return 0;
}
"""
    cases_c = []
    for cs in VECTORS:
        cases_c.append(
            '  run_case("%s", "%s", "%s", "%s", "%s", "%s", "%s");'
            % (cs["id"], cs["key"], cs["nonce"], cs["pt"],
               cs["aad"], cs["ct"], cs["tag"]))
    main = r"""
static int unhex(const char *s, uint8_t *out) {
    int n = 0;
    while (s[2 * n]) { unsigned v; sscanf(s + 2 * n, "%2x", &v);
        out[n++] = (uint8_t)v; }
    return n;
}
static int fails = 0;
static void run_case(const char *id, const char *k, const char *nn,
                     const char *p, const char *a, const char *c,
                     const char *t) {
    static uint8_t key[32], nonce[12], pt[8192], aad[1024];
    static uint8_t ct[8192], tag[16], back[8192], ect[8192], etag[16];
    unhex(k, key); unhex(nn, nonce);
    int plen = unhex(p, pt), alen = unhex(a, aad);
    unhex(c, ect); unhex(t, etag);
    int ok = hs_gcm_aes256_gcm(key, nonce, pt, plen, aad, alen,
                              ct, tag, 1);
    int seal = ok && memcmp(ct, ect, plen) == 0
               && memcmp(tag, etag, 16) == 0;
    printf("%s %s seal\n", seal ? "PASS" : "FAIL", id);
    if (!seal) fails++;
    ok = hs_gcm_aes256_gcm(key, nonce, ect, plen, aad, alen,
                          back, etag, 0);
    int open = ok && memcmp(back, pt, plen) == 0;
    printf("%s %s open\n", open ? "PASS" : "FAIL", id);
    if (!open) fails++;
    /* negatives: tamper tag, tamper ct (or tag if empty),
       wrong nonce, wrong key, wrong aad */
    uint8_t badtag[16]; memcpy(badtag, etag, 16); badtag[15] ^= 1;
    int r1 = !hs_gcm_aes256_gcm(key, nonce, ect, plen, aad, alen,
                               back, badtag, 0);
    uint8_t badct[8192]; memcpy(badct, ect, plen ? plen : 1);
    badct[0] ^= 1;
    int r2 = plen == 0 || !hs_gcm_aes256_gcm(
        key, nonce, badct, plen, aad, alen, back, etag, 0);
    uint8_t badnonce[12]; memcpy(badnonce, nonce, 12);
    badnonce[0] ^= 1;
    int r3 = !hs_gcm_aes256_gcm(key, badnonce, ect, plen, aad, alen,
                               back, etag, 0);
    uint8_t badkey[32]; memcpy(badkey, key, 32); badkey[0] ^= 1;
    int r4 = !hs_gcm_aes256_gcm(badkey, nonce, ect, plen, aad, alen,
                               back, etag, 0);
    uint8_t badaad[1024]; memcpy(badaad, aad, alen ? alen : 1);
    badaad[0] ^= 1;
    int r5 = !hs_gcm_aes256_gcm(key, nonce, ect, plen, badaad,
                               alen ? alen : 1, back, etag, 0);
    int neg = r1 && r2 && r3 && r4 && r5;
    printf("%s %s negatives rejected\n", neg ? "PASS" : "FAIL", id);
    if (!neg) fails++;
}
int main(void) {
""" + "\n".join(cases_c) + r"""
    printf("ios-core fails=%d\n", fails);
    return fails ? 1 : 0;
}
"""
    with tempfile.TemporaryDirectory() as td:
        src = Path(td) / "kat.c"
        src.write_text(shim + m.group(1) + main, encoding="utf-8")
        exe = Path(td) / "kat"
        r = subprocess.run([cc, "-O1", "-o", str(exe), str(src),
                            "-lcrypto"], capture_output=True, text=True)
        if r.returncode != 0:
            check(False, "ios compile: " + r.stderr[:400])
            return True
        r = subprocess.run([str(exe)], capture_output=True, text=True)
        print(r.stdout, end="")
        check(r.returncode == 0, "ios hand-written GCM vectors")
    return True


def run_tools():
    sys.path.insert(0, str(ROOT / "tools"))
    import stardock_pkg as pkg
    for backend in ("openssl", "pure-python"):
        os.environ["STARDOCK_CRYPTO_BACKEND"] = backend
        pkg._selected = None
        try:
            name = pkg.backend()[0]
        except Exception as e:
            print(f"SKIP tools/{backend} ({e})")
            continue
        for cs in VECTORS:
            key, nonce = bytes.fromhex(cs["key"]), bytes.fromhex(cs["nonce"])
            pt, aad = bytes.fromhex(cs["pt"]), bytes.fromhex(cs["aad"])
            expect = bytes.fromhex(cs["ct"] + cs["tag"])
            sealed = pkg.aes_gcm_encrypt(key, nonce, pt, aad)
            check(sealed == expect, f"tools/{name} {cs['id']} seal")
            check(pkg.aes_gcm_decrypt(key, nonce, sealed, aad) == pt,
                  f"tools/{name} {cs['id']} open")
            bad = bytearray(sealed); bad[-1] ^= 1
            rejected = False
            try:
                pkg.aes_gcm_decrypt(key, nonce, bytes(bad), aad)
            except Exception:
                rejected = True
            check(rejected, f"tools/{name} {cs['id']} tamper rejected")
    os.environ.pop("STARDOCK_CRYPTO_BACKEND", None)
    pkg._selected = None


def run_desktop():
    node = shutil.which("node")
    if not node:
        print("SKIP desktop (no node)")
        return False
    r = subprocess.run(
        [node, "test/crypto-vectors-test.js"],
        cwd=ROOT / "desktop", capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr:
        print(r.stderr[:500])
    check(r.returncode == 0, "desktop vectors")
    return True


def run_android():
    javac, java = shutil.which("javac"), shutil.which("java")
    if not javac or not java:
        print("SKIP android (no JDK)")
        return False
    base = ROOT / "android/app/src/main/java/com/mystar/htmlshell"
    with tempfile.TemporaryDirectory() as td:
        r = subprocess.run(
            [javac, "-encoding", "UTF-8", "-d", td,
             str(base / "PackageCrypto.java"),
             str(base / "PackageManifest.java"),
             str(base / "PermissionCore.java"),
             str(base / "UpdateCheck.java"),
             str(base / "LanProtocol.java"),
             str(ROOT / "android/tests/CryptoVectorsTest.java")],
            capture_output=True, text=True)
        if r.returncode != 0:
            check(False, "android compile: " + r.stderr[:600])
            return True
        r = subprocess.run(
            [java, "-cp", td, "com.mystar.htmlshell.CryptoVectorsTest",
             str(ROOT / "docs/crypto-test-vectors.json")],
            capture_output=True, text=True)
        print(r.stdout, end="")
        if r.stderr:
            print(r.stderr[:500])
        check(r.returncode == 0, "android vectors")
    return True


def main():
    require_android = "--require-android" in sys.argv
    ios_ran = run_ios()
    run_tools()
    desktop_ran = run_desktop()
    android_ran = run_android()
    if require_android:
        check(ios_ran, "ios actually ran (no SKIP in CI)")
        check(desktop_ran, "desktop actually ran (no SKIP in CI)")
        check(android_ran, "android actually ran (no SKIP in CI)")
    print(f"crypto-crosscheck: {'FAIL ' + str(FAILURES) if FAILURES else 'ALL PASS'}")
    return 1 if FAILURES else 0


if __name__ == "__main__":
    sys.exit(main())
