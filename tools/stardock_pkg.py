#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""stardock_pkg — .stardock 可选加密模式的共享实现（规范 docs/package-encryption.md）。

pack-stardock / unpack-stardock / test / bench 共用本模块，请与它们放在同一目录。

设计要点（字节级规范见 docs/package-encryption.md，三端原生实现以此为准）:
  - 内容加密 AES-256-GCM，每包独立随机内容密钥 CEK（绝不复用）；
  - CEK 用授权密钥 AK 包装（key wrapping），AK 由 .key 文件里的
    licenseSecret 经 HKDF-SHA256 派生，可绑定设备指纹；
  - 文件分块（默认 256KiB）逐块 AEAD，先逐块 zlib 压缩（压不动则存原文），
    按需/流式解密，单块内存有界；
  - 每份分发包唯一 distributionId，进 manifest provenance、内容水印与
    每块 AAD，改指纹即解密失败。

AES-GCM 后端（按序自动选择，可用环境变量 STARDOCK_CRYPTO_BACKEND 强制）:
  1. cryptography 库（若已安装，速度最快）: pip install cryptography
  2. 系统 OpenSSL libcrypto（ctypes 调用 EVP，Linux 常见）
  3. 本文件内置纯 Python 实现（零依赖兜底，慢但正确，经 NIST 向量测试）
"""
import base64
import hashlib
import hmac as hmac_mod
import os
import re
import struct
import zlib

ENCRYPTION_VERSION = 1
ALGORITHM = "AES-256-GCM"
KDF_NAME = "HKDF-SHA256"
DEFAULT_CHUNK_SIZE = 256 * 1024
MIN_CHUNK_SIZE = 16 * 1024
MAX_CHUNK_SIZE = 4 * 1024 * 1024
CEK_BYTES = 32
SECRET_BYTES = 32
NONCE_BYTES = 12
TAG_BYTES = 16
SALT_BYTES = 16
DISTRIBUTION_ID_BYTES = 16
FLAG_COMPRESSED = 0x01
_KNOWN_FLAGS = FLAG_COMPRESSED
HEX32 = re.compile(r"^[0-9a-f]{32}$")
HEX64 = re.compile(r"^[0-9a-f]{64}$")


class PackageCryptoError(Exception):
    """解密/校验失败（密钥不对、绑定不符、内容被篡改等）。"""


# ---------------------------------------------------------------- AES-GCM 后端

def _backend_cryptography():
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM

    def encrypt(key, nonce, plaintext, aad):
        return AESGCM(key).encrypt(nonce, plaintext, aad)  # ct || tag

    def decrypt(key, nonce, ct_and_tag, aad):
        try:
            return AESGCM(key).decrypt(nonce, ct_and_tag, aad)
        except Exception as e:
            raise PackageCryptoError("AEAD 校验失败（密钥不对或内容被篡改）") from e

    return "cryptography", encrypt, decrypt


def _backend_openssl():
    import ctypes
    import ctypes.util

    libname = ctypes.util.find_library("crypto")
    if not libname:
        raise ImportError("未找到 libcrypto")
    lib = ctypes.CDLL(libname)
    lib.EVP_CIPHER_CTX_new.restype = ctypes.c_void_p
    lib.EVP_CIPHER_CTX_new.argtypes = []
    lib.EVP_aes_256_gcm.restype = ctypes.c_void_p
    lib.EVP_aes_256_gcm.argtypes = []
    # 必须声明 argtypes，否则 64 位指针会被 ctypes 按 int 截断（段错误）
    for fn in ("EVP_EncryptInit_ex", "EVP_DecryptInit_ex"):
        f = getattr(lib, fn)
        f.restype = ctypes.c_int
        f.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p,
                      ctypes.c_char_p, ctypes.c_char_p]
    for fn in ("EVP_EncryptUpdate", "EVP_DecryptUpdate"):
        f = getattr(lib, fn)
        f.restype = ctypes.c_int
        f.argtypes = [ctypes.c_void_p, ctypes.c_void_p,
                      ctypes.POINTER(ctypes.c_int), ctypes.c_char_p,
                      ctypes.c_int]
    for fn in ("EVP_EncryptFinal_ex", "EVP_DecryptFinal_ex"):
        f = getattr(lib, fn)
        f.restype = ctypes.c_int
        f.argtypes = [ctypes.c_void_p, ctypes.c_void_p,
                      ctypes.POINTER(ctypes.c_int)]
    lib.EVP_CIPHER_CTX_ctrl.restype = ctypes.c_int
    lib.EVP_CIPHER_CTX_ctrl.argtypes = [ctypes.c_void_p, ctypes.c_int,
                                        ctypes.c_int, ctypes.c_void_p]
    lib.EVP_CIPHER_CTX_free.argtypes = [ctypes.c_void_p]
    EVP_CTRL_GCM_SET_IVLEN = 0x9
    EVP_CTRL_GCM_GET_TAG = 0x10
    EVP_CTRL_GCM_SET_TAG = 0x11

    def _run(encrypting, key, nonce, data, aad):
        ctx = lib.EVP_CIPHER_CTX_new()
        if not ctx:
            raise PackageCryptoError("OpenSSL 上下文创建失败")
        try:
            init = lib.EVP_EncryptInit_ex if encrypting else lib.EVP_DecryptInit_ex
            update = lib.EVP_EncryptUpdate if encrypting else lib.EVP_DecryptUpdate
            final = lib.EVP_EncryptFinal_ex if encrypting else lib.EVP_DecryptFinal_ex
            if init(ctx, lib.EVP_aes_256_gcm(), None, None, None) != 1:
                raise PackageCryptoError("OpenSSL 初始化失败")
            if lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_SET_IVLEN,
                                       len(nonce), None) != 1:
                raise PackageCryptoError("OpenSSL IV 长度设置失败")
            if init(ctx, None, None, key, nonce) != 1:
                raise PackageCryptoError("OpenSSL 密钥设置失败")
            out_len = ctypes.c_int(0)
            if aad:
                if update(ctx, None, ctypes.byref(out_len), aad, len(aad)) != 1:
                    raise PackageCryptoError("OpenSSL AAD 失败")
            if encrypting:
                buf = ctypes.create_string_buffer(len(data) + TAG_BYTES)
                if update(ctx, ctypes.cast(buf, ctypes.c_void_p),
                          ctypes.byref(out_len), data, len(data)) != 1:
                    raise PackageCryptoError("OpenSSL 加密失败")
                total = out_len.value
                fin_len = ctypes.c_int(0)
                if final(ctx, ctypes.c_void_p(
                        ctypes.addressof(buf) + total),
                        ctypes.byref(fin_len)) != 1:
                    raise PackageCryptoError("OpenSSL 加密收尾失败")
                total += fin_len.value
                tag = ctypes.create_string_buffer(TAG_BYTES)
                if lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_GET_TAG,
                                           TAG_BYTES, ctypes.cast(tag, ctypes.c_void_p)) != 1:
                    raise PackageCryptoError("OpenSSL 取 tag 失败")
                return buf.raw[:total] + tag.raw
            if len(data) < TAG_BYTES:
                raise PackageCryptoError("密文短于 GCM tag")
            ct, tag = data[:-TAG_BYTES], data[-TAG_BYTES:]
            buf = ctypes.create_string_buffer(len(ct) + TAG_BYTES)
            if update(ctx, ctypes.cast(buf, ctypes.c_void_p),
                      ctypes.byref(out_len), ct, len(ct)) != 1:
                raise PackageCryptoError("OpenSSL 解密失败")
            total = out_len.value
            tag_buf = ctypes.create_string_buffer(tag, TAG_BYTES)
            if lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_SET_TAG,
                                       TAG_BYTES, ctypes.cast(tag_buf, ctypes.c_void_p)) != 1:
                raise PackageCryptoError("OpenSSL 设 tag 失败")
            fin_len = ctypes.c_int(0)
            if final(ctx, ctypes.c_void_p(ctypes.addressof(buf) + total),
                     ctypes.byref(fin_len)) != 1:
                raise PackageCryptoError("AEAD 校验失败（密钥不对或内容被篡改）")
            total += fin_len.value
            return buf.raw[:total]
        finally:
            lib.EVP_CIPHER_CTX_free(ctx)

    return ("openssl",
            lambda k, n, p, a: _run(True, k, n, p, a),
            lambda k, n, c, a: _run(False, k, n, c, a))


# ---- 纯 Python AES-256（仅加密方向，GCM-CTR 两向都用）+ GHASH，零依赖兜底 ----

def _build_aes_tables():
    # GF(2^8) 生成 S-box，避免硬编码 256 项抄错
    p = q = 1
    sbox = [0] * 256
    while True:
        p = p ^ ((p << 1) & 0xFF) ^ (0x1B if p & 0x80 else 0)
        q ^= q << 1
        q ^= q << 2
        q ^= q << 4
        q &= 0xFF
        if q & 0x80:
            q ^= 0x09
        q &= 0xFF
        x = q
        s = x
        for _ in range(4):
            x = ((x << 1) | (x >> 7)) & 0xFF
            s ^= x
        sbox[p] = (s ^ 0x63) & 0xFF
        if p == 1:
            break
    sbox[0] = 0x63

    def mul(a, b):
        r = 0
        while b:
            if b & 1:
                r ^= a
            a = ((a << 1) ^ (0x1B if a & 0x80 else 0)) & 0xFF
            b >>= 1
        return r

    te = [[0] * 256 for _ in range(4)]
    for i in range(256):
        s = sbox[i]
        s2, s3 = mul(s, 2), mul(s, 3)
        te[0][i] = (s2 << 24) | (s << 16) | (s << 8) | s3
        te[1][i] = (s3 << 24) | (s2 << 16) | (s << 8) | s
        te[2][i] = (s << 24) | (s3 << 16) | (s2 << 8) | s
        te[3][i] = (s << 24) | (s << 16) | (s3 << 8) | s2
    return sbox, te


_SBOX, _TE = _build_aes_tables()
_RCON = [0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40]


class _PureAES256:
    def __init__(self, key):
        assert len(key) == 32
        w = [struct.unpack(">I", key[i:i + 4])[0] for i in range(0, 32, 4)]
        for i in range(8, 60):
            t = w[i - 1]
            if i % 8 == 0:
                t = ((_SBOX[(t >> 16) & 0xFF] << 24) |
                     (_SBOX[(t >> 8) & 0xFF] << 16) |
                     (_SBOX[t & 0xFF] << 8) |
                     _SBOX[(t >> 24) & 0xFF]) ^ (_RCON[i // 8 - 1] << 24)
            elif i % 8 == 4:
                t = ((_SBOX[(t >> 24) & 0xFF] << 24) |
                     (_SBOX[(t >> 16) & 0xFF] << 16) |
                     (_SBOX[(t >> 8) & 0xFF] << 8) |
                     _SBOX[t & 0xFF])
            w.append(w[i - 8] ^ t)
        self._rk = w

    def encrypt_block(self, block):
        rk, te, sbox = self._rk, _TE, _SBOX
        a, b, c, d = struct.unpack(">IIII", block)
        a ^= rk[0]; b ^= rk[1]; c ^= rk[2]; d ^= rk[3]
        for rnd in range(1, 14):
            k = rnd * 4
            a, b, c, d = (
                te[0][a >> 24] ^ te[1][(b >> 16) & 0xFF] ^
                te[2][(c >> 8) & 0xFF] ^ te[3][d & 0xFF] ^ rk[k],
                te[0][b >> 24] ^ te[1][(c >> 16) & 0xFF] ^
                te[2][(d >> 8) & 0xFF] ^ te[3][a & 0xFF] ^ rk[k + 1],
                te[0][c >> 24] ^ te[1][(d >> 16) & 0xFF] ^
                te[2][(a >> 8) & 0xFF] ^ te[3][b & 0xFF] ^ rk[k + 2],
                te[0][d >> 24] ^ te[1][(a >> 16) & 0xFF] ^
                te[2][(b >> 8) & 0xFF] ^ te[3][c & 0xFF] ^ rk[k + 3],
            )
        out = bytes([
            sbox[a >> 24], sbox[(b >> 16) & 0xFF],
            sbox[(c >> 8) & 0xFF], sbox[d & 0xFF],
            sbox[b >> 24], sbox[(c >> 16) & 0xFF],
            sbox[(d >> 8) & 0xFF], sbox[a & 0xFF],
            sbox[c >> 24], sbox[(d >> 16) & 0xFF],
            sbox[(a >> 8) & 0xFF], sbox[b & 0xFF],
            sbox[d >> 24], sbox[(a >> 16) & 0xFF],
            sbox[(b >> 8) & 0xFF], sbox[c & 0xFF],
        ])
        return bytes(x ^ y for x, y in
                     zip(out, struct.pack(">IIII", rk[56], rk[57], rk[58], rk[59])))


def _gf128_mul(x, y):
    """GHASH 的 GF(2^128) 乘法（NIST SP 800-38D 约定），x/y 为 128 位整数。"""
    z, v = 0, y
    for i in range(128):
        if (x >> (127 - i)) & 1:
            z ^= v
        v = (v >> 1) ^ (0xE1000000000000000000000000000000 if v & 1 else 0)
    return z


class _PureGCM:
    """单密钥的纯 Python AES-256-GCM；GHASH 用 4-bit 窗口表加速。"""

    def __init__(self, key):
        self._aes = _PureAES256(key)
        h = int.from_bytes(self._aes.encrypt_block(b"\x00" * 16), "big")
        # 表[pos][nibble] = (nibble << (124-4*pos)) 在 GF 中乘 H；乘法对异或线性
        self._table = [[_gf128_mul(n << (124 - 4 * pos), h) for n in range(16)]
                       for pos in range(32)]

    def _ghash(self, aad, ct):
        def absorb(state, data):
            for off in range(0, len(data), 16):
                block = data[off:off + 16].ljust(16, b"\x00")
                x = state ^ int.from_bytes(block, "big")
                state = 0
                for pos in range(32):
                    state ^= self._table[pos][(x >> (124 - 4 * pos)) & 0xF]
            return state

        state = absorb(0, aad)
        state = absorb(state, ct)
        lens = struct.pack(">QQ", len(aad) * 8, len(ct) * 8)
        return absorb(state, lens)

    def _ctr_crypt(self, nonce, data):
        out = bytearray()
        counter = int.from_bytes(nonce + b"\x00\x00\x00\x02", "big")
        for off in range(0, len(data), 16):
            keystream = self._aes.encrypt_block(counter.to_bytes(16, "big"))
            chunk = data[off:off + 16]
            out += bytes(x ^ y for x, y in zip(chunk, keystream))
            counter = (counter & ~0xFFFFFFFF) | ((counter + 1) & 0xFFFFFFFF)
        return bytes(out)

    def encrypt(self, nonce, plaintext, aad):
        ct = self._ctr_crypt(nonce, plaintext)
        s = self._ghash(aad, ct)
        tag_mask = int.from_bytes(
            self._aes.encrypt_block(nonce + b"\x00\x00\x00\x01"), "big")
        return ct + (s ^ tag_mask).to_bytes(16, "big")

    def decrypt(self, nonce, ct_and_tag, aad):
        if len(ct_and_tag) < TAG_BYTES:
            raise PackageCryptoError("密文短于 GCM tag")
        ct, tag = ct_and_tag[:-TAG_BYTES], ct_and_tag[-TAG_BYTES:]
        s = self._ghash(aad, ct)
        tag_mask = int.from_bytes(
            self._aes.encrypt_block(nonce + b"\x00\x00\x00\x01"), "big")
        expected = (s ^ tag_mask).to_bytes(16, "big")
        if not hmac_mod.compare_digest(expected, tag):
            raise PackageCryptoError("AEAD 校验失败（密钥不对或内容被篡改）")
        return self._ctr_crypt(nonce, ct)


def _backend_pure():
    cache = {}

    def _gcm(key):
        if key not in cache:
            if len(cache) > 4:
                cache.clear()
            cache[key] = _PureGCM(key)
        return cache[key]

    return ("pure-python",
            lambda k, n, p, a: _gcm(k).encrypt(n, p, a),
            lambda k, n, c, a: _gcm(k).decrypt(n, c, a))


_BACKENDS = {"cryptography": _backend_cryptography,
             "openssl": _backend_openssl,
             "pure-python": _backend_pure,
             "pure": _backend_pure}
_selected = None


def backend():
    """返回 (名称, encrypt, decrypt)；encrypt 返回 ct||tag。"""
    global _selected
    if _selected is None:
        forced = os.environ.get("STARDOCK_CRYPTO_BACKEND", "").strip().lower()
        if forced:
            if forced not in _BACKENDS:
                raise PackageCryptoError(
                    f"未知 STARDOCK_CRYPTO_BACKEND: {forced}"
                    "（可选 cryptography/openssl/pure-python）")
            _selected = _BACKENDS[forced]()
        else:
            for name in ("cryptography", "openssl", "pure-python"):
                try:
                    _selected = _BACKENDS[name]()
                    break
                except Exception:
                    continue
    return _selected


def aes_gcm_encrypt(key, nonce, plaintext, aad):
    if len(key) != 32 or len(nonce) != NONCE_BYTES:
        raise PackageCryptoError("AES-256-GCM 需要 32 字节密钥与 12 字节 nonce")
    return backend()[1](key, nonce, plaintext, aad)


def aes_gcm_decrypt(key, nonce, ct_and_tag, aad):
    if len(key) != 32 or len(nonce) != NONCE_BYTES:
        raise PackageCryptoError("AES-256-GCM 需要 32 字节密钥与 12 字节 nonce")
    return backend()[2](key, nonce, ct_and_tag, aad)


# ---------------------------------------------------------------- 密钥派生与包装

def hkdf_sha256(ikm, salt, info, length=32):
    """RFC 5869 HKDF-SHA256（标准库实现）。"""
    prk = hmac_mod.new(salt, ikm, hashlib.sha256).digest()
    out, block, counter = b"", b"", 1
    while len(out) < length:
        block = hmac_mod.new(prk, block + info + bytes([counter]),
                             hashlib.sha256).digest()
        out += block
        counter += 1
    return out[:length]


def device_fingerprint_hash(fingerprint):
    """manifest 里只存设备指纹的 SHA-256，不存原文（隐私）。"""
    return hashlib.sha256(fingerprint.encode("utf-8")).hexdigest()


def derive_authorization_key(license_secret, salt, binding_type,
                             device_fingerprint=None):
    """AK = HKDF(licenseSecret, salt, info)。

    info 字节规范: b"stardock-ak-v1\\x00" + bindingType(ascii)
    [+ b"\\x00" + deviceFingerprint(utf8)]。设备绑定时指纹参与派生，
    换设备即派生出错误 AK，解包 CEK 失败。
    """
    info = b"stardock-ak-v1\x00" + binding_type.encode("ascii")
    if binding_type == "device":
        if not device_fingerprint:
            raise PackageCryptoError(
                "此包绑定了设备，需要设备指纹才能解开"
                "（星坞 App 内自动提供；命令行用 --device-fingerprint）")
        info += b"\x00" + device_fingerprint.encode("utf-8")
    return hkdf_sha256(license_secret, salt, info, 32)


def _wrap_aad(distribution_id, package_id, binding_type, fingerprint_hash):
    return b"\x00".join([
        b"stardock-wrap-v1",
        distribution_id.encode("ascii"),
        (package_id or "").encode("utf-8"),
        binding_type.encode("ascii"),
        (fingerprint_hash or "").encode("ascii"),
    ])


def wrap_content_key(ak, cek, distribution_id, package_id, binding_type,
                     fingerprint_hash):
    """wrappedKey = wrapNonce(12) || AES-256-GCM(AK, CEK) 的 ct||tag。"""
    nonce = os.urandom(NONCE_BYTES)
    aad = _wrap_aad(distribution_id, package_id, binding_type, fingerprint_hash)
    return nonce + aes_gcm_encrypt(ak, nonce, cek, aad)


def unwrap_content_key(ak, wrapped, distribution_id, package_id, binding_type,
                       fingerprint_hash):
    if len(wrapped) != NONCE_BYTES + CEK_BYTES + TAG_BYTES:
        raise PackageCryptoError("wrappedKey 长度异常")
    nonce, blob = wrapped[:NONCE_BYTES], wrapped[NONCE_BYTES:]
    aad = _wrap_aad(distribution_id, package_id, binding_type, fingerprint_hash)
    try:
        return aes_gcm_decrypt(ak, nonce, blob, aad)
    except PackageCryptoError:
        raise PackageCryptoError(
            "授权密钥解不开内容密钥：.key 不对、设备指纹不符，"
            "或 manifest 加密字段被改过") from None


# ---------------------------------------------------------------- 分块文件加解密

def _chunk_nonce(base_nonce, file_index, chunk_index):
    """nonce = baseNonce XOR ((fileIndex << 32) | chunkIndex)，96 位大端。

    CEK 每包随机且绝不复用，(fileIndex, chunkIndex) 在包内唯一，
    故 (CEK, nonce) 永不重复。fileIndex 为路径在 encryptedFiles
    排序列表中的下标。
    """
    counter = (file_index << 32) | chunk_index
    return (int.from_bytes(base_nonce, "big") ^ counter).to_bytes(12, "big")


def _chunk_aad(distribution_id, path, file_index, chunk_index, flags, is_last):
    return b"\x00".join([
        b"stardock-enc-v1",
        distribution_id.encode("ascii"),
        path.encode("utf-8"),
        str(file_index).encode("ascii"),
        str(chunk_index).encode("ascii"),
        str(flags).encode("ascii"),
        b"1" if is_last else b"0",
    ])


def encrypt_file(cek, base_nonce, distribution_id, path, file_index,
                 plaintext, chunk_size=DEFAULT_CHUNK_SIZE):
    """明文 -> 分块记录流: 每块 [u32be 密文长(含tag)][1B flags][ct||tag]。

    每块先 zlib 压缩、压不动存原文（flags bit0 标记），等效 ZIP 的
    deflate 收益但在加密内完成；空文件也产出一块（末块标记防截断）。
    """
    chunks = [plaintext[i:i + chunk_size]
              for i in range(0, len(plaintext), chunk_size)] or [b""]
    out = bytearray()
    for idx, chunk in enumerate(chunks):
        flags, payload = 0, chunk
        if chunk:
            compressed = zlib.compress(chunk, 9)
            if len(compressed) < len(chunk):
                flags, payload = FLAG_COMPRESSED, compressed
        aad = _chunk_aad(distribution_id, path, file_index, idx, flags,
                         idx == len(chunks) - 1)
        blob = aes_gcm_encrypt(cek, _chunk_nonce(base_nonce, file_index, idx),
                               payload, aad)
        out += struct.pack(">I", len(blob)) + bytes([flags]) + blob
    return bytes(out)


def parse_chunk_records(blob, chunk_size, path="?"):
    """校验分块记录 framing（不解密），返回 [(flags, ct_and_tag), ...]。"""
    records, off = [], 0
    while off < len(blob):
        if off + 5 > len(blob):
            raise PackageCryptoError(f"{path}: 分块记录头截断")
        (length,) = struct.unpack(">I", blob[off:off + 4])
        flags = blob[off + 4]
        if flags & ~_KNOWN_FLAGS:
            raise PackageCryptoError(f"{path}: 未知分块 flags {flags}")
        if length < TAG_BYTES or length > chunk_size + TAG_BYTES:
            raise PackageCryptoError(f"{path}: 分块密文长异常 {length}")
        off += 5
        if off + length > len(blob):
            raise PackageCryptoError(f"{path}: 分块记录截断")
        records.append((flags, blob[off:off + length]))
        off += length
    if not records:
        raise PackageCryptoError(f"{path}: 加密文件为空（至少应有一块）")
    return records


def decrypt_file(cek, base_nonce, distribution_id, path, file_index, blob,
                 chunk_size=DEFAULT_CHUNK_SIZE):
    """分块记录流 -> 明文；任一块 tag 不符即整文件失败（防篡改/截断/调包）。

    末块标记在 AAD 内：截掉尾块或追加块都会让原末块的 is_last 判定
    与加密时不一致，tag 校验失败。
    """
    records = parse_chunk_records(blob, chunk_size, path)
    out = bytearray()
    for idx, (flags, ct_and_tag) in enumerate(records):
        aad = _chunk_aad(distribution_id, path, file_index, idx, flags,
                         idx == len(records) - 1)
        payload = aes_gcm_decrypt(
            cek, _chunk_nonce(base_nonce, file_index, idx), ct_and_tag, aad)
        if flags & FLAG_COMPRESSED:
            try:
                # 输出上限 = chunk_size，防解压炸弹
                chunk = zlib.decompress(payload, bufsize=chunk_size)
            except zlib.error as e:
                raise PackageCryptoError(f"{path}: 解压失败 {e}") from e
            if len(chunk) > chunk_size:
                raise PackageCryptoError(f"{path}: 解压后超过分块上限")
            out += chunk
        else:
            out += payload
    return bytes(out)


# ---------------------------------------------------------------- manifest 字段

def _b64encode(raw):
    return base64.b64encode(raw).decode("ascii")


def _b64decode(value, expected_len, field):
    if not isinstance(value, str):
        raise PackageCryptoError(f"encryption.{field} 必须是 base64 字符串")
    try:
        raw = base64.b64decode(value, validate=True)
    except Exception:
        raise PackageCryptoError(f"encryption.{field} 不是合法 base64") from None
    if expected_len is not None and len(raw) != expected_len:
        raise PackageCryptoError(
            f"encryption.{field} 解码后应为 {expected_len} 字节，实际 {len(raw)}")
    return raw


def validate_encryption(manifest, names):
    """结构校验 encryption 字段（不解密）。返回 (errors, warnings, parsed)。

    parsed 为解码后的字段 dict，errors 非空时可能为 None。
    names 为包内全部条目路径。
    """
    errors, warnings = [], []
    enc = manifest.get("encryption")
    if not isinstance(enc, dict):
        return ["encryption 必须是对象"], [], None
    if enc.get("version") != ENCRYPTION_VERSION:
        errors.append(f"encryption.version 必须为 {ENCRYPTION_VERSION}，"
                      f"实际 {enc.get('version')!r}（请升级星坞/工具）")
    if enc.get("algorithm") != ALGORITHM:
        errors.append(f"encryption.algorithm 必须为 {ALGORITHM}，"
                      f"实际 {enc.get('algorithm')!r}")
    kdf = enc.get("kdf")
    salt = None
    if not isinstance(kdf, dict) or kdf.get("name") != KDF_NAME:
        errors.append(f"encryption.kdf.name 必须为 {KDF_NAME}")
    else:
        try:
            salt = _b64decode(kdf.get("salt"), SALT_BYTES, "kdf.salt")
        except PackageCryptoError as e:
            errors.append(str(e))
    parsed = {"salt": salt}
    for field, length in (("wrappedKey", NONCE_BYTES + CEK_BYTES + TAG_BYTES),
                          ("baseNonce", NONCE_BYTES)):
        try:
            parsed[field] = _b64decode(enc.get(field), length, field)
        except PackageCryptoError as e:
            errors.append(str(e))
            parsed[field] = None
    chunk_size = enc.get("chunkSize", DEFAULT_CHUNK_SIZE)
    if (isinstance(chunk_size, bool) or not isinstance(chunk_size, int)
            or not MIN_CHUNK_SIZE <= chunk_size <= MAX_CHUNK_SIZE):
        errors.append(f"encryption.chunkSize 必须为 {MIN_CHUNK_SIZE}.."
                      f"{MAX_CHUNK_SIZE} 整数")
        chunk_size = DEFAULT_CHUNK_SIZE
    parsed["chunkSize"] = chunk_size
    binding = enc.get("binding") or {}
    if not isinstance(binding, dict):
        errors.append("encryption.binding 必须是对象")
        binding = {}
    binding_type = binding.get("type", "key-file")
    if binding_type not in ("key-file", "device"):
        errors.append(f"encryption.binding.type 未知: {binding_type!r}")
    fingerprint_hash = binding.get("fingerprintHash")
    if binding_type == "device":
        if not isinstance(fingerprint_hash, str) or not HEX64.match(fingerprint_hash):
            errors.append("device 绑定须有 encryption.binding.fingerprintHash"
                          "（64 位小写十六进制 SHA-256）")
    elif fingerprint_hash is not None:
        warnings.append("非 device 绑定却带 fingerprintHash，将忽略")
        fingerprint_hash = None
    parsed["bindingType"] = binding_type
    parsed["fingerprintHash"] = fingerprint_hash
    watermark = enc.get("watermark") or {}
    distribution_id = watermark.get("distributionId") if isinstance(watermark, dict) else None
    if not isinstance(distribution_id, str) or not HEX32.match(distribution_id):
        errors.append("encryption.watermark.distributionId 必须是 32 位小写十六进制")
        distribution_id = None
    parsed["distributionId"] = distribution_id
    prov = manifest.get("provenance")
    if isinstance(prov, dict) and prov.get("distributionId") is not None:
        if prov["distributionId"] != distribution_id:
            errors.append("provenance.distributionId 与 "
                          "encryption.watermark.distributionId 不一致"
                          "（指纹被改过，拒绝）")
    elif distribution_id:
        warnings.append("provenance 缺 distributionId（加密包应写入溯源指纹）")
    encrypted_files = enc.get("encryptedFiles")
    plain_files = enc.get("plainFiles", [])
    for label, value in (("encryptedFiles", encrypted_files),
                         ("plainFiles", plain_files)):
        if not isinstance(value, list) or any(not isinstance(p, str) for p in value):
            errors.append(f"encryption.{label} 必须是字符串数组")
            value = []
        if value != sorted(set(value)):
            errors.append(f"encryption.{label} 必须排序且无重复"
                          "（fileIndex 由排序决定）")
        for p in value:
            if p not in names:
                errors.append(f"encryption.{label} 含包内不存在的路径: {p}")
            if p == "manifest.json":
                errors.append("manifest.json 必须明文，不得列入加密/明文清单")
        parsed[label] = value
    if isinstance(encrypted_files, list) and isinstance(plain_files, list):
        overlap = set(encrypted_files) & set(plain_files)
        if overlap:
            errors.append(f"文件同时列入加密与明文清单: {sorted(overlap)}")
        unclassified = [n for n in names
                        if n != "manifest.json"
                        and n not in encrypted_files and n not in plain_files]
        if unclassified:
            errors.append(f"包内文件未分类（加密/明文清单外）: {unclassified[:5]}")
        entry = manifest.get("entry", "index.html")
        if entry in plain_files:
            warnings.append("入口文件明文存放，加密保护不覆盖入口（--plain 的代价）")
    for field in ("plaintextBytes", "ciphertextBytes"):
        v = enc.get(field)
        if v is not None and (isinstance(v, bool) or not isinstance(v, int) or v < 0):
            errors.append(f"encryption.{field} 必须是非负整数")
    return errors, warnings, parsed


def build_encryption_field(*, salt, wrapped_key, base_nonce, chunk_size,
                           binding_type, fingerprint_hash, distribution_id,
                           encrypted_files, plain_files,
                           plaintext_bytes, ciphertext_bytes):
    binding = {"type": binding_type}
    if binding_type == "device":
        binding["fingerprintHash"] = fingerprint_hash
    return {
        "version": ENCRYPTION_VERSION,
        "algorithm": ALGORITHM,
        "kdf": {"name": KDF_NAME, "salt": _b64encode(salt)},
        "wrappedKey": _b64encode(wrapped_key),
        "baseNonce": _b64encode(base_nonce),
        "chunkSize": chunk_size,
        "binding": binding,
        "watermark": {
            "distributionId": distribution_id,
            "locations": ["manifest.provenance.distributionId",
                          "html-comment", "aad"],
        },
        "encryptedFiles": encrypted_files,
        "plainFiles": plain_files,
        "plaintextBytes": plaintext_bytes,
        "ciphertextBytes": ciphertext_bytes,
    }


# ---------------------------------------------------------------- 水印

def watermark_comment(distribution_id):
    return f"<!--stardock-wm:{distribution_id}-->"


def inject_watermark(path, content, distribution_id):
    """HTML 文件注入分发指纹注释（解密后泄露可溯源到这一份分发包）。

    插在 </body> 前（大小写不敏感），无则追加文件尾。非 HTML 不动。
    已含同一水印则不重复注入。
    """
    if not path.lower().endswith((".html", ".htm")):
        return content
    comment = watermark_comment(distribution_id).encode("ascii")
    if comment in content:
        return content
    match = re.search(rb"</body\s*>", content, re.IGNORECASE)
    if match:
        return content[:match.start()] + comment + content[match.start():]
    return content + comment


def has_watermark(content, distribution_id):
    return watermark_comment(distribution_id).encode("ascii") in content


# ---------------------------------------------------------------- .key 文件

def build_key_file(*, license_secret, distribution_id, package_id,
                   binding_type, fingerprint_hash, created_at):
    """授权密钥文件内容（单独交付，切勿与包同渠道同发、切勿进仓库）。"""
    binding = {"type": binding_type}
    if binding_type == "device":
        binding["fingerprintHash"] = fingerprint_hash
    return {
        "format": "stardock-key",
        "version": 1,
        "packageId": package_id,
        "distributionId": distribution_id,
        "licenseSecret": _b64encode(license_secret),
        "binding": binding,
        "createdAt": created_at,
        "warning": "授权密钥：与 .stardock 包分开交付；丢失后加密包无法恢复；"
                   "切勿提交到代码仓库。 / License key: deliver separately "
                   "from the package; loss is unrecoverable; never commit it.",
    }


def parse_key_file(obj):
    """校验 .key JSON 对象，返回 (license_secret, meta)。"""
    if not isinstance(obj, dict) or obj.get("format") != "stardock-key":
        raise PackageCryptoError("不是 stardock-key 授权密钥文件")
    if obj.get("version") != 1:
        raise PackageCryptoError(f"不支持的 .key 版本: {obj.get('version')!r}")
    secret = _b64decode(obj.get("licenseSecret"), SECRET_BYTES, "licenseSecret")
    return secret, obj


def decrypt_package_files(manifest, parsed, files, license_secret,
                          device_fingerprint=None):
    """用授权密钥解开全部加密文件，返回 {路径: 明文字节}（含明文文件原样）。

    files 为包内 {路径: 存储字节}（不含 manifest.json 亦可）。
    任一校验失败抛 PackageCryptoError，不返回部分结果。
    """
    distribution_id = parsed["distributionId"]
    binding_type = parsed["bindingType"]
    fingerprint_hash = parsed["fingerprintHash"]
    if binding_type == "device" and device_fingerprint:
        if device_fingerprint_hash(device_fingerprint) != fingerprint_hash:
            raise PackageCryptoError(
                "设备指纹与此包绑定不符：此授权是发给另一台设备的，"
                "复制到本机无效（需作者按本机指纹重新签发）")
    ak = derive_authorization_key(license_secret, parsed["salt"], binding_type,
                                  device_fingerprint)
    cek = unwrap_content_key(ak, parsed["wrappedKey"], distribution_id,
                             manifest.get("id"), binding_type, fingerprint_hash)
    out = {}
    for path in parsed["plainFiles"]:
        out[path] = files[path]
    for index, path in enumerate(parsed["encryptedFiles"]):
        out[path] = decrypt_file(cek, parsed["baseNonce"], distribution_id,
                                 path, index, files[path],
                                 parsed["chunkSize"])
    return out
