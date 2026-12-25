#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""test-stardock-encryption — 加密包自测（零依赖，python3 直接跑）。

覆盖: NIST GCM 向量（纯 Python 后端必测，OpenSSL 可用时交叉验证）、
HKDF RFC 5869 向量、打包/校验/解包往返、错钥匙、设备绑定对/错、
密文篡改、manifest 指纹篡改、截断、文件调包、空文件、多块文件、
--plain 明文图标、普通包默认不加密不受影响。
规范 docs/package-encryption.md。
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

sys.path.insert(0, os.path.dirname(os.path.realpath(__file__)))
import stardock_pkg as sp  # noqa: E402

TOOLS = os.path.dirname(os.path.realpath(__file__))
PACK = os.path.join(TOOLS, "pack-stardock")
UNPACK = os.path.join(TOOLS, "unpack-stardock")
PASSED = []


def check(name, condition):
    if not condition:
        raise AssertionError(f"失败: {name}")
    PASSED.append(name)
    print(f"  ✓ {name}")


def run(args, expect=0):
    r = subprocess.run([sys.executable] + args, capture_output=True,
                       text=True)
    if expect is not None and r.returncode != expect:
        raise AssertionError(
            f"{args} 退出码 {r.returncode} != {expect}\n{r.stdout}{r.stderr}")
    return r


def test_vectors():
    print("向量:")
    # NIST SP 800-38D / McGrew-Viega AES-256-GCM 向量
    cases = [
        (bytes(32), bytes(12), bytes(16), b"",
         "cea7403d4d606b6e074ec5d3baf39d18"
         "d0d1c8a799996bf0265b98b5d48ab919"),
        (bytes.fromhex("feffe9928665731c6d6a8f9467308308"
                       "feffe9928665731c6d6a8f9467308308"),
         bytes.fromhex("cafebabefacedbaddecaf888"),
         bytes.fromhex("d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2"
                       "e4c303d8a318a721c3c0c95956809532fcf0e2449a6b525"
                       "b16aedf5aa0de657ba637b391aafd255"),
         bytes.fromhex("feedfacedeadbeeffeedfacedeadbeefabaddad2"),
         "522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0c97598a2bd2555d1aa"
         "8cb08e48590dbb3da7b08b1056828838c5f61e6393ba7a0abcc9f662"
         "898015ad2df7cd675b4f09163b41ebf980a7f638"),
    ]
    backends = ["pure-python"]
    try:
        sp._BACKENDS["openssl"]()
        backends.append("openssl")
    except Exception:
        print("  (本机无 libcrypto，跳过 OpenSSL 交叉验证)")
    try:
        sp._BACKENDS["cryptography"]()
        backends.append("cryptography")
    except Exception:
        pass
    for name in backends:
        os.environ["STARDOCK_CRYPTO_BACKEND"] = name
        sp._selected = None
        for key, nonce, pt, aad, expected in cases:
            out = sp.aes_gcm_encrypt(key, nonce, pt, aad)
            check(f"{name} GCM 向量", out.hex() == expected)
            check(f"{name} GCM 解密往返",
                  sp.aes_gcm_decrypt(key, nonce, out, aad) == pt)
            try:
                sp.aes_gcm_decrypt(key, nonce, out[:-1] + b"\x00", aad)
                check(f"{name} 篡改 tag 被拒", False)
            except sp.PackageCryptoError:
                check(f"{name} 篡改 tag 被拒", True)
    os.environ.pop("STARDOCK_CRYPTO_BACKEND", None)
    sp._selected = None
    okm = sp.hkdf_sha256(bytes.fromhex("0b" * 22),
                         bytes.fromhex("000102030405060708090a0b0c"),
                         bytes.fromhex("f0f1f2f3f4f5f6f7f8f9"), 42)
    check("HKDF RFC 5869 向量",
          okm.hex() == "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5"
                       "db02d56ecc4c5bf34007208d5b887185865")


def make_app(root):
    os.makedirs(os.path.join(root, "assets"))
    manifest = {"formatVersion": 1, "id": "com.example.enc-test",
                "name": "加密测试", "version": "1.0.0", "author": "test",
                "entry": "index.html", "icon": "icon.png",
                "permissions": ["storage"]}
    with open(os.path.join(root, "manifest.json"), "w") as f:
        json.dump(manifest, f)
    with open(os.path.join(root, "index.html"), "w") as f:
        f.write("<html><body><h1>秘密内容 secret</h1></body></html>")
    with open(os.path.join(root, "icon.png"), "wb") as f:
        f.write(b"\x89PNG" + os.urandom(2048))
    with open(os.path.join(root, "assets", "empty.txt"), "wb") as f:
        pass
    with open(os.path.join(root, "assets", "big.bin"), "wb") as f:
        f.write(os.urandom(600 * 1024))  # 多块（>256KiB）且压不动
    with open(os.path.join(root, "assets", "text.js"), "w") as f:
        f.write("console.log('hello');\n" * 20000)  # 可压缩


def rewrite_zip(src, dst, transform):
    with zipfile.ZipFile(src) as zin, \
            zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        for info in zin.infolist():
            data = zin.read(info)
            data = transform(info.filename, data)
            if data is not None:
                zout.writestr(info.filename, data)


def test_packages(tmp):
    print("包往返与攻击面:")
    app = os.path.join(tmp, "app")
    make_app(app)

    plain = os.path.join(tmp, "plain.stardock")
    run([PACK, app, "-o", plain, "--provenance"])
    with zipfile.ZipFile(plain) as z:
        m = json.loads(z.read("manifest.json"))
    check("普通包默认不加密 formatVersion=1 无 encryption",
          m["formatVersion"] == 1 and "encryption" not in m)
    run([PACK, "--check", plain])

    enc = os.path.join(tmp, "enc.stardock")
    run([PACK, app, "-o", enc, "--encrypt", "--provenance", "author=test"])
    key = os.path.join(tmp, "enc.key")
    check(".key 已生成且权限 0600",
          os.path.exists(key) and (os.stat(key).st_mode & 0o777) == 0o600)
    with zipfile.ZipFile(enc) as z:
        m = json.loads(z.read("manifest.json"))
        index_blob = z.read("index.html")
    check("加密包 formatVersion=2 + encryption 字段齐",
          m["formatVersion"] == 2
          and m["encryption"]["algorithm"] == "AES-256-GCM"
          and m["encryption"]["kdf"]["name"] == "HKDF-SHA256"
          and m["encryption"]["wrappedKey"]
          and m["encryption"]["baseNonce"])
    check("provenance.distributionId 与水印指纹一致",
          m["provenance"]["distributionId"]
          == m["encryption"]["watermark"]["distributionId"])
    check("入口密文不含明文", b"secret" not in index_blob)
    run([PACK, "--check", enc])                       # 无钥匙结构校验
    run([PACK, "--check", enc, "--key", key])         # 带钥匙全量验签
    run([PACK, app, "-o", enc, "--encrypt"], expect=1)  # .key 拒绝覆盖

    out = os.path.join(tmp, "out")
    run([UNPACK, enc, "--key", key, "-o", out])
    with open(os.path.join(out, "index.html")) as f:
        html = f.read()
    check("解包入口含水印且内容还原",
          "秘密内容 secret" in html
          and f"stardock-wm:{m['provenance']['distributionId']}" in html)
    with open(os.path.join(out, "assets", "big.bin"), "rb") as f:
        big = f.read()
    with open(os.path.join(app, "assets", "big.bin"), "rb") as f:
        check("多块文件往返一致", big == f.read())
    check("空文件往返", os.path.getsize(
        os.path.join(out, "assets", "empty.txt")) == 0)
    with open(os.path.join(out, "manifest.json")) as f:
        m2 = json.load(f)
    check("解包 manifest 还原 v1 且溯源转谱系",
          m2["formatVersion"] == 1 and "encryption" not in m2
          and m2["provenance"]["parentSha256"]
          == m["provenance"]["packageSha256"])
    run([UNPACK, enc, "-o", os.path.join(tmp, "nokey")], expect=1)

    # 另一份分发包的钥匙解不开这一份（每份唯一 CEK/secret）
    enc2 = os.path.join(tmp, "enc2.stardock")
    run([PACK, app, "-o", enc2, "--encrypt"])
    run([PACK, "--check", enc, "--key", os.path.join(tmp, "enc2.key")],
        expect=1)
    check("另一份分发的 .key 被拒", True)
    with zipfile.ZipFile(enc2) as z:
        m_enc2 = json.loads(z.read("manifest.json"))
    check("两份分发 distributionId 不同",
          m_enc2["provenance"]["distributionId"]
          != m["provenance"]["distributionId"])

    # 篡改密文一字节
    tampered = os.path.join(tmp, "tampered.stardock")

    def flip(name, data):
        if name == "index.html":
            return data[:-1] + bytes([data[-1] ^ 1])
        return data
    rewrite_zip(enc, tampered, flip)
    run([PACK, "--check", tampered, "--key", key], expect=1)
    check("密文篡改被拒（溯源哈希/AEAD）", True)

    # 篡改 manifest 指纹（想把泄露包改成别人的指纹）
    relabeled = os.path.join(tmp, "relabeled.stardock")

    def relabel(name, data):
        if name == "manifest.json":
            mm = json.loads(data)
            mm["provenance"]["distributionId"] = "0" * 32
            return json.dumps(mm).encode()
        return data
    rewrite_zip(enc, relabeled, relabel)
    run([PACK, "--check", relabeled], expect=1)
    check("provenance 指纹篡改被拒", True)

    def relabel_both(name, data):
        if name == "manifest.json":
            mm = json.loads(data)
            mm["provenance"]["distributionId"] = "0" * 32
            mm["encryption"]["watermark"]["distributionId"] = "0" * 32
            return json.dumps(mm).encode()
        return data
    rewrite_zip(enc, relabeled, relabel_both)
    # .key 的 distributionId 先拦；即使伪造 .key 指纹，AAD/wrap 也会拦
    run([PACK, "--check", relabeled, "--key", key], expect=1)
    check("双处指纹篡改被拒", True)

    # 截断尾块 / 两文件调包
    truncated = os.path.join(tmp, "truncated.stardock")
    rewrite_zip(enc, truncated,
                lambda n, d: d[:len(d) // 2] if n == "assets/big.bin" else d)
    run([PACK, "--check", truncated, "--key", key], expect=1)
    check("截断被拒", True)

    swapped = os.path.join(tmp, "swapped.stardock")
    with zipfile.ZipFile(enc) as z:
        icon_blob, text_blob = z.read("icon.png"), z.read("assets/text.js")
    rewrite_zip(enc, swapped, lambda n, d:
                text_blob if n == "icon.png"
                else icon_blob if n == "assets/text.js" else d)
    run([PACK, "--check", swapped, "--key", key], expect=1)
    check("文件调包被拒（AAD 绑路径）", True)

    # 设备绑定：对指纹可解，错指纹/无指纹拒绝（复制到另一端失效）
    dev = os.path.join(tmp, "dev.stardock")
    run([PACK, app, "-o", dev, "--encrypt",
         "--bind-device", "device-fingerprint-AAA"])
    dev_key = os.path.join(tmp, "dev.key")
    run([PACK, "--check", dev, "--key", dev_key,
         "--device-fingerprint", "device-fingerprint-AAA"])
    run([PACK, "--check", dev, "--key", dev_key,
         "--device-fingerprint", "device-fingerprint-BBB"], expect=1)
    run([PACK, "--check", dev, "--key", dev_key], expect=1)
    check("设备绑定：本机可解、异机/无指纹拒绝", True)
    with zipfile.ZipFile(dev) as z:
        dm = json.loads(z.read("manifest.json"))
    check("manifest 只存设备指纹哈希不存原文",
          b"device-fingerprint-AAA" not in json.dumps(dm).encode()
          and len(dm["encryption"]["binding"]["fingerprintHash"]) == 64)

    # --plain 预览图标
    prev = os.path.join(tmp, "prev.stardock")
    run([PACK, app, "-o", prev, "--encrypt", "--plain", "icon.png"])
    with zipfile.ZipFile(prev) as z:
        pm = json.loads(z.read("manifest.json"))
        check("--plain 图标明文、其余加密",
              pm["encryption"]["plainFiles"] == ["icon.png"]
              and z.read("icon.png").startswith(b"\x89PNG"))
    run([PACK, "--check", prev, "--key", os.path.join(tmp, "prev.key")])


def main():
    test_vectors()
    tmp = tempfile.mkdtemp(prefix="stardock-enc-test-")
    try:
        test_packages(tmp)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    print(f"\n全部通过（{len(PASSED)} 项断言，后端={sp.backend()[0]}）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
