// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * crypto-package.js — .stardock 加密包（纯 Node，无 Electron 依赖，可单测）
 *
 * 导入兼容两种加密格式，打包产出 tools 格式：
 *  A) tools/pack-stardock 分块格式（docs/package-encryption.md，
 *     formatVersion=2）：CEK 经 HKDF 派生 AK 包装存 wrappedKey，
 *     文件逐 256KiB 块 zlib+AES-256-GCM（AAD 含 distributionId/路径/
 *     块序），记录 [u32be 长][flags][ct||tag]，路径不变、水印注入。
 *  B) .enc 单文件格式（formatVersion=1）：
 *   manifest.json 明文，内含
 *     "encryption": {"algorithm":"AES-256-GCM","version":1,
 *                    "keyId":"<密钥指纹>","nonceBytes":12,"tagBytes":16}
 *   其余每个内容文件单独加密，包内路径 = 逻辑路径 + ".enc"
 *   （index.html -> index.html.enc，assets/app.js -> assets/app.js.enc），
 *   manifest.entry / icon 仍写逻辑路径。每文件密文布局：
 *     nonce(12B 随机) || AES-256-GCM 密文 || authTag(16B)
 *   无 AAD（格式只约定 nonce 前置 + tag 尾随，各端逐字节可互解）。
 *   密钥 32B 随机；keyId = SHA-256(key) 前 16 位小写 hex（指纹，非密钥）。
 *
 * 密钥交付二选一，内容等价：
 *   .key 文件：JSON {"format":"stardock-key","version":1,
 *     "algorithm":"AES-256-GCM","keyId":"…","key":"<base64>","keyCode":"SDKEY1-…"}
 *   密钥码：SDKEY1-<base64url 分组>（解析时容忍裸 base64/base64url/64 位 hex/
 *     JSON 全文，方便用户从任何渠道粘贴）。
 *
 * 本机存储：createKeyVault 把密钥交给调用方注入的 safeStorage
 * encryptString/decryptString 包裹后落盘（0600）；包裹串与本机
 * Keychain/DPAPI/libsecret 绑定，拷到另一台机器解不开 -> 按无密钥处理，
 * 须重新提供 .key/密钥码。safeStorage 不可用时拒绝落盘（绝不明文存），
 * 调用方降级为本次运行内存缓存。
 *
 * 解密流式/按需：createDecryptStream 逐块解密（尾部 16B tag 先扣留，
 * 流结束才验签；验签前产出的明文只能进临时 staging，验签失败整包丢弃，
 * 见 guards.materializeSite 的 staging->原子替换）。导入端按文件逐个
 * 解密落盘，不整包驻留内存。
 */
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { Transform } = require('stream');

const ALGORITHM = 'AES-256-GCM';
const ENCRYPTION_VERSION = 1;
const KEY_BYTES = 32;
const NONCE_BYTES = 12;
const TAG_BYTES = 16;
const ENC_SUFFIX = '.enc';
const KEY_ID_RE = /^[0-9a-f]{16}$/;
const MAX_KEY_FILE_BYTES = 64 * 1024;
const MAX_VAULT_BYTES = 256 * 1024;
const MAX_VAULT_KEYS = 128;

function keyRequiredError(keyId) {
  const e = new Error('这是加密包，需要授权密钥（.key 文件或密钥码）才能导入' +
    (keyId ? '（密钥指纹 ' + keyId + '）' : ''));
  e.code = 'STARDOCK_KEY_REQUIRED';
  e.keyId = keyId || null;
  return e;
}
function wrongKeyError() {
  const e = new Error('密钥不正确或包内容已损坏（AES-GCM 验签失败），已拒绝导入');
  e.code = 'STARDOCK_KEY_INVALID';
  return e;
}

function generateKey() { return crypto.randomBytes(KEY_BYTES); }
function assertKey(key) {
  if (!Buffer.isBuffer(key) || key.length !== KEY_BYTES) {
    throw new Error('授权密钥无效（须为 32 字节 AES-256 密钥）');
  }
  return key;
}
function keyIdOf(key) {
  assertKey(key);
  return crypto.createHash('sha256').update(key).digest('hex').slice(0, 16);
}

/* ---------------- manifest.encryption 校验 ---------------- */
/**
 * 净化 manifest.encryption：缺失返回 null（无加密包照常）；
 * 存在但算法/版本/字段非法一律抛错拒绝（绝不半信任降级为明文导入，
 * 防把 encryption 字段改坏绕过解密门控）。
 */
const HEX32_RE = /^[0-9a-f]{32}$/;
const HEX64_RE = /^[0-9a-f]{64}$/;
function b64Field(value, expectedLen, field) {
  if (typeof value !== 'string' || !/^[A-Za-z0-9+/]+={0,2}$/.test(value)) {
    throw new Error('.stardock 包的 encryption.' + field + ' 不是合法 base64，已拒绝导入');
  }
  const raw = Buffer.from(value, 'base64');
  if (raw.length !== expectedLen || raw.toString('base64') !== value) {
    throw new Error('.stardock 包的 encryption.' + field + ' 长度异常，已拒绝导入');
  }
  return value;
}
function parseEncryption(raw, rawManifest) {
  if (raw == null) return null;
  if (typeof raw !== 'object' || Array.isArray(raw)) {
    throw new Error('.stardock 包的 manifest.encryption 格式无效，已拒绝导入');
  }
  if (raw.algorithm !== ALGORITHM) {
    throw new Error('.stardock 包的加密算法不受支持（' +
      String(raw.algorithm == null ? '未声明' : raw.algorithm).slice(0, 40) +
      '），请升级星坞后再导入');
  }
  if (raw.version !== ENCRYPTION_VERSION) {
    throw new Error('.stardock 包的加密格式版本不受支持（version=' +
      String(raw.version).slice(0, 20) + '），请升级星坞后再导入');
  }
  const isChunked = raw.wrappedKey != null || raw.encryptedFiles != null ||
    (raw.kdf && typeof raw.kdf === 'object');
  if (!isChunked) {
    // .enc 单文件格式
    if (raw.nonceBytes != null && raw.nonceBytes !== NONCE_BYTES) {
      throw new Error('.stardock 包的 encryption.nonceBytes 无效，已拒绝导入');
    }
    if (raw.tagBytes != null && raw.tagBytes !== TAG_BYTES) {
      throw new Error('.stardock 包的 encryption.tagBytes 无效，已拒绝导入');
    }
    let keyId = null;
    if (raw.keyId != null) {
      if (typeof raw.keyId !== 'string' || !KEY_ID_RE.test(raw.keyId.toLowerCase())) {
        throw new Error('.stardock 包的 encryption.keyId 无效，已拒绝导入');
      }
      keyId = raw.keyId.toLowerCase();
    }
    return {
      format: 'enc', algorithm: ALGORITHM, version: ENCRYPTION_VERSION,
      keyId, distributionId: null, bindingType: 'key-file', fingerprintHash: null,
      nonceBytes: NONCE_BYTES, tagBytes: TAG_BYTES
    };
  }
  // tools 分块格式（docs/package-encryption.md 字节级规范）
  const kdf = raw.kdf;
  if (!kdf || typeof kdf !== 'object' || kdf.name !== 'HKDF-SHA256') {
    throw new Error('.stardock 包的 encryption.kdf 无效，已拒绝导入');
  }
  const salt = b64Field(kdf.salt, 16, 'kdf.salt');
  const wrappedKey = b64Field(raw.wrappedKey, NONCE_BYTES + KEY_BYTES + TAG_BYTES, 'wrappedKey');
  const baseNonce = b64Field(raw.baseNonce, NONCE_BYTES, 'baseNonce');
  const chunkSize = raw.chunkSize == null ? 256 * 1024 : raw.chunkSize;
  if (!Number.isInteger(chunkSize) || chunkSize < 16 * 1024 || chunkSize > 4 * 1024 * 1024) {
    throw new Error('.stardock 包的 encryption.chunkSize 无效，已拒绝导入');
  }
  const binding = raw.binding && typeof raw.binding === 'object' && !Array.isArray(raw.binding)
    ? raw.binding : {};
  const bindingType = binding.type == null ? 'key-file' : binding.type;
  if (bindingType !== 'key-file' && bindingType !== 'device') {
    throw new Error('.stardock 包的 encryption.binding.type 未知，已拒绝导入');
  }
  let fingerprintHash = null;
  if (bindingType === 'device') {
    if (typeof binding.fingerprintHash !== 'string' ||
        !HEX64_RE.test(binding.fingerprintHash)) {
      throw new Error('.stardock 包的 device 绑定缺少 fingerprintHash，已拒绝导入');
    }
    fingerprintHash = binding.fingerprintHash;
  }
  const watermark = raw.watermark && typeof raw.watermark === 'object' ? raw.watermark : {};
  const distributionId = watermark.distributionId;
  if (typeof distributionId !== 'string' || !HEX32_RE.test(distributionId)) {
    throw new Error('.stardock 包的 encryption.watermark.distributionId 无效，已拒绝导入');
  }
  const prov = rawManifest && rawManifest.provenance;
  if (prov && typeof prov === 'object' && prov.distributionId != null &&
      prov.distributionId !== distributionId) {
    throw new Error('.stardock 包的分发指纹不一致（provenance 与 encryption），已拒绝导入');
  }
  const fileList = (value, field, required) => {
    if (value == null && !required) return [];
    if (!Array.isArray(value) || value.some((x) => typeof x !== 'string' || !x) ||
        value.length > 10000) {
      throw new Error('.stardock 包的 encryption.' + field + ' 无效，已拒绝导入');
    }
    const sorted = [...value].sort();
    if (JSON.stringify(sorted) !== JSON.stringify(value) ||
        new Set(value).size !== value.length) {
      throw new Error('.stardock 包的 encryption.' + field +
        ' 必须排序且无重复，已拒绝导入');
    }
    if (value.includes('manifest.json')) {
      throw new Error('manifest.json 必须明文，不得列入 encryption.' + field);
    }
    return value.slice();
  };
  const encryptedFiles = fileList(raw.encryptedFiles, 'encryptedFiles', true);
  const plainFiles = fileList(raw.plainFiles, 'plainFiles', false);
  if (encryptedFiles.some((f) => plainFiles.includes(f))) {
    throw new Error('.stardock 包的文件同时列入加密与明文清单，已拒绝导入');
  }
  return {
    format: 'chunked', algorithm: ALGORITHM, version: ENCRYPTION_VERSION,
    keyId: null, distributionId, bindingType, fingerprintHash,
    kdf: { name: 'HKDF-SHA256', salt }, wrappedKey, baseNonce, chunkSize,
    encryptedFiles, plainFiles,
    binding: fingerprintHash ? { type: bindingType, fingerprintHash } : { type: bindingType },
    watermark: { distributionId }
  };
}

/** 分块格式条目分类校验：包内文件（除 manifest）必须全部分类且清单路径都在包内。 */
function validateChunkedEntries(enc, names) {
  const nameSet = new Set(names);
  for (const f of [...enc.encryptedFiles, ...enc.plainFiles]) {
    if (!nameSet.has(f)) {
      throw new Error('加密包清单含包内不存在的路径：' + f.slice(0, 80) + '，已拒绝导入');
    }
  }
  const classified = new Set([...enc.encryptedFiles, ...enc.plainFiles]);
  for (const n of names) {
    if (n !== 'manifest.json' && !classified.has(n)) {
      throw new Error('加密包内含未分类文件（' + n.slice(0, 80) + '），已拒绝导入');
    }
  }
  if (!nameSet.has('manifest.json')) {
    throw new Error('加密包缺少 manifest.json，已拒绝导入');
  }
}

function encryptionField(key) {
  return {
    algorithm: ALGORITHM, version: ENCRYPTION_VERSION,
    keyId: keyIdOf(key), nonceBytes: NONCE_BYTES, tagBytes: TAG_BYTES
  };
}
/** 密钥库索引：分块格式用 distributionId，.enc 格式用 keyId。 */
function vaultIdOf(enc) {
  if (!enc) return null;
  return enc.distributionId || enc.keyId || null;
}

/* ---------------- 单文件加解密（Buffer 与流式） ---------------- */
function encryptBuffer(key, plain) {
  assertKey(key);
  const nonce = crypto.randomBytes(NONCE_BYTES);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, nonce, { authTagLength: TAG_BYTES });
  const body = Buffer.concat([cipher.update(plain), cipher.final()]);
  return Buffer.concat([nonce, body, cipher.getAuthTag()]);
}
function decryptBuffer(key, sealed) {
  assertKey(key);
  if (!Buffer.isBuffer(sealed) || sealed.length < NONCE_BYTES + TAG_BYTES) {
    throw wrongKeyError();
  }
  const nonce = sealed.subarray(0, NONCE_BYTES);
  const tag = sealed.subarray(sealed.length - TAG_BYTES);
  const body = sealed.subarray(NONCE_BYTES, sealed.length - TAG_BYTES);
  const decipher = crypto.createDecipheriv('aes-256-gcm', key, nonce, { authTagLength: TAG_BYTES });
  decipher.setAuthTag(tag);
  try {
    return Buffer.concat([decipher.update(body), decipher.final()]);
  } catch (e) { throw wrongKeyError(); }
}

/** 流式加密：首块输出 nonce，flush 时输出 tag。 */
function createEncryptStream(key) {
  assertKey(key);
  const nonce = crypto.randomBytes(NONCE_BYTES);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, nonce, { authTagLength: TAG_BYTES });
  let sentNonce = false;
  return new Transform({
    transform(chunk, _enc, cb) {
      try {
        if (!sentNonce) { this.push(nonce); sentNonce = true; }
        const out = cipher.update(chunk);
        if (out.length) this.push(out);
        cb();
      } catch (e) { cb(e); }
    },
    flush(cb) {
      try {
        if (!sentNonce) this.push(nonce);
        const tail = cipher.final();
        if (tail.length) this.push(tail);
        this.push(cipher.getAuthTag());
        cb();
      } catch (e) { cb(e); }
    }
  });
}

/**
 * 流式解密：先攒满 12B nonce 建 decipher，之后始终扣留尾部 16B
 * （可能是 tag），flush 时 setAuthTag + final 验签。验签失败以
 * STARDOCK_KEY_INVALID 报错——调用方必须丢弃已产出的明文
 * （导入流程只写 staging，失败不换入，天然满足）。
 */
function createDecryptStream(key) {
  assertKey(key);
  let head = Buffer.alloc(0);   // nonce 攒取区
  let decipher = null;
  let hold = Buffer.alloc(0);   // 尾部扣留区（>= tag 时才放行超出部分）
  return new Transform({
    transform(chunk, _enc, cb) {
      try {
        let buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
        if (!decipher) {
          head = Buffer.concat([head, buf]);
          if (head.length < NONCE_BYTES) return cb();
          decipher = crypto.createDecipheriv('aes-256-gcm', key,
            head.subarray(0, NONCE_BYTES), { authTagLength: TAG_BYTES });
          buf = head.subarray(NONCE_BYTES);
          head = Buffer.alloc(0);
          if (!buf.length) return cb();
        }
        hold = hold.length ? Buffer.concat([hold, buf]) : buf;
        if (hold.length > TAG_BYTES) {
          const feed = hold.subarray(0, hold.length - TAG_BYTES);
          hold = Buffer.from(hold.subarray(hold.length - TAG_BYTES));
          const out = decipher.update(feed);
          if (out.length) this.push(out);
        }
        cb();
      } catch (e) { cb(e); }
    },
    flush(cb) {
      try {
        if (!decipher || hold.length !== TAG_BYTES) return cb(wrongKeyError());
        decipher.setAuthTag(hold);
        const tail = decipher.final();
        if (tail.length) this.push(tail);
        cb();
      } catch (e) { cb(wrongKeyError()); }
    }
  });
}

/**
 * 同步分块解密器（导入落盘用）：update 逐块喂密文、返回可写明文，
 * 尾部 16B tag 扣留到 final 验签。验签失败抛 STARDOCK_KEY_INVALID，
 * 调用方丢弃 staging 即可，旧站不受影响。
 */
function createSyncDecryptor(key) {
  assertKey(key);
  let head = Buffer.alloc(0);
  let decipher = null;
  let hold = Buffer.alloc(0);
  return {
    update(chunk) {
      let buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
      if (!decipher) {
        head = Buffer.concat([head, buf]);
        if (head.length < NONCE_BYTES) return Buffer.alloc(0);
        decipher = crypto.createDecipheriv('aes-256-gcm', key,
          head.subarray(0, NONCE_BYTES), { authTagLength: TAG_BYTES });
        buf = head.subarray(NONCE_BYTES);
        head = Buffer.alloc(0);
        if (!buf.length) return Buffer.alloc(0);
      }
      hold = hold.length ? Buffer.concat([hold, buf]) : buf;
      if (hold.length <= TAG_BYTES) return Buffer.alloc(0);
      const feed = hold.subarray(0, hold.length - TAG_BYTES);
      hold = Buffer.from(hold.subarray(hold.length - TAG_BYTES));
      return decipher.update(feed);
    },
    final() {
      if (!decipher || hold.length !== TAG_BYTES) throw wrongKeyError();
      decipher.setAuthTag(hold);
      try { return decipher.final(); } catch (e) { throw wrongKeyError(); }
    }
  };
}

/** 文件->文件流式解密（64KiB 分块，内存恒定），返回明文字节数。 */
function decryptFileSync(key, inPath, outPath) {
  const dec = createSyncDecryptor(key);
  const inFd = fs.openSync(inPath, 'r');
  let outFd = null;
  let written = 0;
  try {
    fs.mkdirSync(path.dirname(outPath), { recursive: true });
    outFd = fs.openSync(outPath, 'w');
    const buf = Buffer.alloc(64 * 1024);
    for (;;) {
      const n = fs.readSync(inFd, buf, 0, buf.length, null);
      if (n === 0) break;
      const out = dec.update(buf.subarray(0, n));
      if (out.length) { fs.writeSync(outFd, out); written += out.length; }
    }
    const tail = dec.final();
    if (tail.length) { fs.writeSync(outFd, tail); written += tail.length; }
    return written;
  } finally {
    fs.closeSync(inFd);
    if (outFd !== null) fs.closeSync(outFd);
  }
}

/* ---------------- 包内条目级加解密 ---------------- */
function isEncryptedEntryName(name) {
  return typeof name === 'string' && name.toLowerCase().endsWith(ENC_SUFFIX) &&
    name.length > ENC_SUFFIX.length;
}
function logicalEntryName(name) {
  return isEncryptedEntryName(name) ? name.slice(0, -ENC_SUFFIX.length) : name;
}

/**
 * 校验加密包条目清单（逻辑路径集合）：manifest.json 必须明文存在，
 * 其余条目必须全部 .enc、逻辑路径不重复、密文长度至少 nonce+tag。
 * names: [{name, size}]（size 可缺省）。返回逻辑路径数组。
 * 明文内容混入加密包一律拒绝（防一半加密一半明文的含糊包）。
 */
function validateEncryptedEntries(entries) {
  const logical = [];
  const seen = new Set();
  let sawManifest = false;
  for (const e of entries || []) {
    const name = e && e.name;
    if (!name || name.endsWith('/')) continue;
    if (name === 'manifest.json') { sawManifest = true; continue; }
    if (!isEncryptedEntryName(name)) {
      throw new Error('加密包内含未加密文件（' + String(name).slice(0, 80) +
        '），已拒绝导入');
    }
    if (typeof e.size === 'number' && e.size < NONCE_BYTES + TAG_BYTES) {
      throw new Error('加密包文件损坏（密文过短）：' + String(name).slice(0, 80));
    }
    const logicalName = logicalEntryName(name);
    if (seen.has(logicalName)) {
      throw new Error('加密包内含重复文件（' + logicalName.slice(0, 80) + '），已拒绝导入');
    }
    seen.add(logicalName);
    logical.push(logicalName);
  }
  if (!sawManifest) throw new Error('加密包缺少 manifest.json，已拒绝导入');
  return logical;
}

/**
 * 加密一组条目：manifest.json 原样（调用方已写入 encryption 字段），
 * 其余改名 +.enc 并加密。不改入参。
 */
function encryptEntries(entries, key) {
  assertKey(key);
  return (entries || []).map((e) => {
    if (e.name === 'manifest.json') return { name: e.name, data: e.data };
    return { name: e.name + ENC_SUFFIX, data: encryptBuffer(key, e.data) };
  });
}


/* ---------------- tools 分块格式（docs/package-encryption.md） ----------------
 * AK = HKDF-SHA256(licenseSecret, salt, "stardock-ak-v1\0"+bindingType
 *      [+ "\0"+设备指纹])；CEK 随机生成后 AES-GCM 包装进 wrappedKey；
 * 文件逐 chunkSize 块 zlib 压缩（压不动存原文）后 AES-256-GCM，
 * nonce = baseNonce XOR ((fileIndex<<32)|chunkIndex)，
 * AAD = "stardock-enc-v1\0"+distributionId+"\0"+路径+"\0"+fileIndex
 *       +"\0"+chunkIndex+"\0"+flags+"\0"+(末块?"1":"0")，
 * 记录 = [u32be 密文长(含tag)][1B flags][ct||tag] 顺序拼接。 */
const zlib = require('zlib');
const DEFAULT_CHUNK_SIZE = 256 * 1024;
const FLAG_COMPRESSED = 0x01;

function deviceFingerprintHash(fingerprint) {
  return crypto.createHash('sha256').update(String(fingerprint), 'utf8').digest('hex');
}
function deriveAuthorizationKey(licenseSecret, salt, bindingType, deviceFingerprint) {
  assertKey(licenseSecret);
  let info = Buffer.concat([
    Buffer.from('stardock-ak-v1\0', 'ascii'),
    Buffer.from(bindingType, 'ascii')
  ]);
  if (bindingType === 'device') {
    if (!deviceFingerprint) {
      const e = new Error('此包绑定了设备，需要本机设备指纹才能解开');
      e.code = 'STARDOCK_DEVICE_REQUIRED';
      throw e;
    }
    info = Buffer.concat([info, Buffer.from('\0', 'ascii'),
      Buffer.from(String(deviceFingerprint), 'utf8')]);
  }
  return Buffer.from(crypto.hkdfSync('sha256', licenseSecret, salt, info, KEY_BYTES));
}
function wrapAad(distributionId, packageId, bindingType, fingerprintHash) {
  return Buffer.concat([
    Buffer.from('stardock-wrap-v1', 'ascii'), Buffer.from([0]),
    Buffer.from(distributionId, 'ascii'), Buffer.from([0]),
    Buffer.from(packageId || '', 'utf8'), Buffer.from([0]),
    Buffer.from(bindingType, 'ascii'), Buffer.from([0]),
    Buffer.from(fingerprintHash || '', 'ascii')
  ]);
}
function wrapContentKey(ak, cek, distributionId, packageId, bindingType, fingerprintHash) {
  const nonce = crypto.randomBytes(NONCE_BYTES);
  const cipher = crypto.createCipheriv('aes-256-gcm', ak, nonce,
    { authTagLength: TAG_BYTES });
  cipher.setAAD(wrapAad(distributionId, packageId, bindingType, fingerprintHash));
  const body = Buffer.concat([cipher.update(cek), cipher.final()]);
  return Buffer.concat([nonce, body, cipher.getAuthTag()]);
}
/**
 * 用 licenseSecret 解包 CEK。device 绑定时先核对本机指纹哈希，
 * 不符给人话错误（授权发给另一台设备，复制到本机无效）。
 */
function unwrapContentKey(enc, packageId, licenseSecret, deviceFingerprint) {
  assertKey(licenseSecret);
  if (enc.bindingType === 'device') {
    if (!deviceFingerprint ||
        deviceFingerprintHash(deviceFingerprint) !== enc.fingerprintHash) {
      const e = new Error('此授权是发给另一台设备的，复制到本机无效' +
        '（需作者按本机设备指纹重新签发）');
      e.code = 'STARDOCK_DEVICE_MISMATCH';
      throw e;
    }
  }
  const ak = deriveAuthorizationKey(licenseSecret,
    Buffer.from(enc.kdf.salt, 'base64'), enc.bindingType, deviceFingerprint);
  const wrapped = Buffer.from(enc.wrappedKey, 'base64');
  const nonce = wrapped.subarray(0, NONCE_BYTES);
  const tag = wrapped.subarray(wrapped.length - TAG_BYTES);
  const body = wrapped.subarray(NONCE_BYTES, wrapped.length - TAG_BYTES);
  const decipher = crypto.createDecipheriv('aes-256-gcm', ak, nonce,
    { authTagLength: TAG_BYTES });
  decipher.setAAD(wrapAad(enc.distributionId, packageId,
    enc.bindingType, enc.fingerprintHash));
  decipher.setAuthTag(tag);
  try {
    return Buffer.concat([decipher.update(body), decipher.final()]);
  } catch (e) { throw wrongKeyError(); }
}
function chunkNonce(baseNonce, fileIndex, chunkIndex) {
  const counter = (BigInt(fileIndex) << 32n) | BigInt(chunkIndex);
  const value = BigInt('0x' + baseNonce.toString('hex')) ^ counter;
  return Buffer.from(value.toString(16).padStart(24, '0'), 'hex');
}
function chunkAad(distributionId, filePath, fileIndex, chunkIndex, flags, isLast) {
  return Buffer.concat([
    Buffer.from('stardock-enc-v1', 'ascii'), Buffer.from([0]),
    Buffer.from(distributionId, 'ascii'), Buffer.from([0]),
    Buffer.from(filePath, 'utf8'), Buffer.from([0]),
    Buffer.from(String(fileIndex), 'ascii'), Buffer.from([0]),
    Buffer.from(String(chunkIndex), 'ascii'), Buffer.from([0]),
    Buffer.from(String(flags), 'ascii'), Buffer.from([0]),
    Buffer.from(isLast ? '1' : '0', 'ascii')
  ]);
}
function encryptChunkedFile(cek, baseNonce, distributionId, filePath, fileIndex,
                            plaintext, chunkSize) {
  const size = chunkSize || DEFAULT_CHUNK_SIZE;
  const chunks = [];
  if (plaintext.length === 0) chunks.push(Buffer.alloc(0));
  for (let i = 0; i < plaintext.length; i += size) {
    chunks.push(plaintext.subarray(i, i + size));
  }
  const out = [];
  chunks.forEach((chunk, idx) => {
    let flags = 0;
    let payload = chunk;
    if (chunk.length) {
      const compressed = zlib.deflateSync(chunk, { level: 9 });
      if (compressed.length < chunk.length) { flags = FLAG_COMPRESSED; payload = compressed; }
    }
    const cipher = crypto.createCipheriv('aes-256-gcm', cek,
      chunkNonce(baseNonce, fileIndex, idx), { authTagLength: TAG_BYTES });
    cipher.setAAD(chunkAad(distributionId, filePath, fileIndex, idx, flags,
      idx === chunks.length - 1));
    const blob = Buffer.concat([cipher.update(payload), cipher.final(),
      cipher.getAuthTag()]);
    const head = Buffer.alloc(5);
    head.writeUInt32BE(blob.length, 0);
    head[4] = flags;
    out.push(head, blob);
  });
  return Buffer.concat(out);
}
/** 解一块记录（ct||tag），验签+按 flags 解压，输出上限 chunkSize。 */
function decryptChunk(cek, baseNonce, enc, filePath, fileIndex, chunkIndex,
                      flags, blob, isLast) {
  if (flags & ~FLAG_COMPRESSED) throw wrongKeyError();
  if (blob.length < TAG_BYTES || blob.length > enc.chunkSize + TAG_BYTES) {
    throw wrongKeyError();
  }
  const decipher = crypto.createDecipheriv('aes-256-gcm', cek,
    chunkNonce(baseNonce, fileIndex, chunkIndex), { authTagLength: TAG_BYTES });
  decipher.setAAD(chunkAad(enc.distributionId, filePath, fileIndex, chunkIndex,
    flags, isLast));
  decipher.setAuthTag(blob.subarray(blob.length - TAG_BYTES));
  let payload;
  try {
    payload = Buffer.concat([
      decipher.update(blob.subarray(0, blob.length - TAG_BYTES)),
      decipher.final()
    ]);
  } catch (e) { throw wrongKeyError(); }
  if (flags & FLAG_COMPRESSED) {
    try {
      payload = zlib.inflateSync(payload, { maxOutputLength: enc.chunkSize });
    } catch (e) { throw wrongKeyError(); }
  }
  if (payload.length > enc.chunkSize) throw wrongKeyError();
  return payload;
}
/** 整文件分块解密（Buffer 版，导入大文件走 guards 的逐记录流式版）。 */
function decryptChunkedFile(cek, enc, filePath, fileIndex, blob) {
  const baseNonce = Buffer.from(enc.baseNonce, 'base64');
  const records = [];
  let off = 0;
  while (off < blob.length) {
    if (off + 5 > blob.length) throw wrongKeyError();
    const length = blob.readUInt32BE(off);
    const flags = blob[off + 4];
    off += 5;
    if (length < TAG_BYTES || length > enc.chunkSize + TAG_BYTES ||
        off + length > blob.length) throw wrongKeyError();
    records.push({ flags, blob: blob.subarray(off, off + length) });
    off += length;
  }
  if (!records.length) throw wrongKeyError();
  return Buffer.concat(records.map((r, idx) => decryptChunk(
    cek, baseNonce, enc, filePath, fileIndex, idx, r.flags, r.blob,
    idx === records.length - 1)));
}
function injectWatermark(filePath, content, distributionId) {
  if (!/\.html?$/i.test(filePath)) return content;
  const comment = Buffer.from('<!--stardock-wm:' + distributionId + '-->', 'ascii');
  if (content.includes(comment)) return content;
  const text = content.toString('latin1');
  const m = /<\/body\s*>/i.exec(text);
  if (!m) return Buffer.concat([content, comment]);
  return Buffer.concat([
    content.subarray(0, m.index), comment, content.subarray(m.index)
  ]);
}
/**
 * 按 tools 格式加密一组条目（打包用）：每份分发包随机 CEK/secret/
 * distributionId，水印注入 HTML，manifest.json 原样（调用方写字段）。
 * opts: {plainFiles, bindingType, deviceFingerprint, packageId, chunkSize}
 * 返回 {entries, encryption(字段对象), licenseSecret, distributionId}
 */
function encryptEntriesChunked(entries, opts) {
  opts = opts || {};
  const plainFiles = [...(opts.plainFiles || [])].sort();
  const bindingType = opts.bindingType || 'key-file';
  const fingerprintHash = bindingType === 'device'
    ? deviceFingerprintHash(opts.deviceFingerprint || '') : null;
  const distributionId = crypto.randomBytes(16).toString('hex');
  const cek = crypto.randomBytes(KEY_BYTES);
  const licenseSecret = crypto.randomBytes(KEY_BYTES);
  const salt = crypto.randomBytes(16);
  const baseNonce = crypto.randomBytes(NONCE_BYTES);
  const chunkSize = opts.chunkSize || DEFAULT_CHUNK_SIZE;
  const names = entries.map((e) => e.name).filter((n) => n !== 'manifest.json');
  const encryptedFiles = names.filter((n) => !plainFiles.includes(n)).sort();
  const byName = new Map(entries.map((e) => [e.name, e.data]));
  let plaintextBytes = 0;
  let ciphertextBytes = 0;
  const out = [];
  for (const e of entries) {
    if (e.name === 'manifest.json' || plainFiles.includes(e.name)) {
      out.push({ name: e.name, data: e.data, store: false });
      continue;
    }
    const watermarked = injectWatermark(e.name, e.data, distributionId);
    plaintextBytes += watermarked.length;
    const sealed = encryptChunkedFile(cek, baseNonce, distributionId, e.name,
      encryptedFiles.indexOf(e.name), watermarked, chunkSize);
    ciphertextBytes += sealed.length;
    out.push({ name: e.name, data: sealed, store: true });
  }
  void byName;
  const ak = deriveAuthorizationKey(licenseSecret, salt, bindingType,
    opts.deviceFingerprint);
  const wrapped = wrapContentKey(ak, cek, distributionId, opts.packageId,
    bindingType, fingerprintHash);
  const encryption = {
    version: ENCRYPTION_VERSION, algorithm: ALGORITHM,
    kdf: { name: 'HKDF-SHA256', salt: salt.toString('base64') },
    wrappedKey: wrapped.toString('base64'),
    baseNonce: baseNonce.toString('base64'),
    chunkSize,
    binding: fingerprintHash ? { type: bindingType, fingerprintHash } : { type: bindingType },
    watermark: {
      distributionId,
      locations: ['manifest.provenance.distributionId', 'html-comment', 'aad']
    },
    encryptedFiles, plainFiles, plaintextBytes, ciphertextBytes
  };
  return { entries: out, encryption, licenseSecret, distributionId };
}
/** tools 格式 .key 文件（licenseSecret 单独交付，0600 写盘由调用方负责）。 */
function formatToolsKeyFile(licenseSecret, meta) {
  assertKey(licenseSecret);
  meta = meta || {};
  const binding = { type: meta.bindingType || 'key-file' };
  if (binding.type === 'device' && meta.fingerprintHash) {
    binding.fingerprintHash = meta.fingerprintHash;
  }
  return JSON.stringify({
    format: 'stardock-key', version: 1,
    packageId: meta.packageId || null,
    distributionId: meta.distributionId || null,
    licenseSecret: licenseSecret.toString('base64'),
    binding,
    createdAt: meta.createdAt || new Date().toISOString(),
    warning: '授权密钥：与 .stardock 包分开交付；丢失后加密包无法恢复；' +
      '切勿提交到代码仓库。 / License key: deliver separately from the ' +
      'package; loss is unrecoverable; never commit it.'
  }, null, 2) + '\n';
}

/* ---------------- 密钥文件 / 密钥码 ---------------- */
/* 密钥码用 Crockford Base32（无易混字符、分组连字符无歧义——
 * base64url 本身含 '-'，拿它做分组分隔符会解错）。32B -> 52 字符。 */
const B32_ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
function encodeBase32(buf) {
  let bits = 0, value = 0, out = '';
  for (const byte of buf) {
    value = (value << 8) | byte; bits += 8;
    while (bits >= 5) { out += B32_ALPHABET[(value >>> (bits - 5)) & 31]; bits -= 5; }
  }
  if (bits > 0) out += B32_ALPHABET[(value << (5 - bits)) & 31];
  return out;
}
function decodeBase32(text) {
  const clean = text.toUpperCase().replace(/O/g, '0').replace(/[IL]/g, '1');
  let bits = 0, value = 0;
  const out = [];
  for (const ch of clean) {
    const idx = B32_ALPHABET.indexOf(ch);
    if (idx < 0) return null;
    value = (value << 5) | idx; bits += 5;
    if (bits >= 8) { out.push((value >>> (bits - 8)) & 0xff); bits -= 8; }
  }
  return Buffer.from(out);
}
function formatKeyCode(key) {
  assertKey(key);
  const b32 = encodeBase32(key);
  const groups = [];
  for (let i = 0; i < b32.length; i += 4) groups.push(b32.slice(i, i + 4));
  return 'SDKEY1-' + groups.join('-');
}
function formatKeyFile(key, meta) {
  assertKey(key);
  const obj = {
    format: 'stardock-key', version: 1, algorithm: ALGORITHM,
    keyId: keyIdOf(key),
    key: key.toString('base64'),
    keyCode: formatKeyCode(key)
  };
  if (meta && typeof meta.name === 'string' && meta.name) obj.name = meta.name.slice(0, 80);
  return JSON.stringify(obj, null, 2) + '\n';
}

/**
 * 解析用户提供的密钥：.key 文件全文（JSON）/ 密钥码 / 裸 base64(url) /
 * 64 位 hex。返回 {key, keyId}；无法解析抛错（不猜、不截断）。
 * JSON 内的 keyId 与实际指纹不一致时拒绝（文件被改过/配错包）。
 */
function parseKeyInput(input) {
  const text = Buffer.isBuffer(input) ? input.toString('utf8') : String(input == null ? '' : input);
  const trimmed = text.trim();
  if (!trimmed || trimmed.length > MAX_KEY_FILE_BYTES) {
    throw new Error('密钥为空或过长，无法识别');
  }
  let candidate = trimmed;
  let declaredKeyId = null;
  let declaredDistributionId = null;
  if (trimmed.startsWith('{')) {
    let obj;
    try { obj = JSON.parse(trimmed); } catch (e) {
      throw new Error('密钥文件不是合法 JSON，无法识别');
    }
    if (!obj || typeof obj !== 'object' || Array.isArray(obj)) {
      throw new Error('密钥文件格式无效');
    }
    if (obj.format != null && obj.format !== 'stardock-key') {
      throw new Error('这不是星坞密钥文件（format=' + String(obj.format).slice(0, 40) + '）');
    }
    if (obj.version != null && obj.version !== 1) {
      throw new Error('密钥文件版本不受支持（version=' + String(obj.version).slice(0, 20) + '）');
    }
    candidate = typeof obj.licenseSecret === 'string' && obj.licenseSecret
      ? obj.licenseSecret
      : typeof obj.key === 'string' && obj.key ? obj.key
      : typeof obj.keyCode === 'string' ? obj.keyCode : '';
    if (typeof obj.distributionId === 'string') declaredDistributionId = obj.distributionId;
    if (typeof obj.keyId === 'string') declaredKeyId = obj.keyId.toLowerCase();
    if (!candidate) throw new Error('密钥文件缺少 key/keyCode 字段');
  }
  let key = null;
  if (/^SDKEY1-/i.test(candidate.trim())) {
    const body32 = candidate.trim().replace(/^SDKEY1-/i, '').replace(/[\s-]/g, '');
    key = body32.length === 52 ? decodeBase32(body32) : null;
    if (!key || key.length !== KEY_BYTES || encodeBase32(key) !== body32.toUpperCase()) {
      throw new Error('密钥码无法识别（须为 SDKEY1- 开头的完整密钥码）');
    }
  }
  let body = candidate.trim().replace(/[\s-]/g, '');
  if (!key && /^[0-9a-fA-F]{64}$/.test(body)) {
    key = Buffer.from(body, 'hex');
  } else if (!key && /^[A-Za-z0-9+/=_-]+$/.test(body)) {
    // base64 与 base64url 统一解码；长度必须恰为 32 字节，填充缺失可补
    const normalized = body.replace(/-/g, '+').replace(/_/g, '/');
    try { key = Buffer.from(normalized, 'base64'); } catch (e) { key = null; }
    // 回编码校验：拒绝含非法字符被静默吞掉的串（如混入中文的粘贴）
    if (key && key.toString('base64').replace(/=+$/, '') !== normalized.replace(/=+$/, '')) {
      key = null;
    }
  }
  if (!key || key.length !== KEY_BYTES) {
    throw new Error('密钥无法识别（须为 .key 文件或 SDKEY1- 密钥码）');
  }
  const keyId = keyIdOf(key);
  if (declaredKeyId && declaredKeyId !== keyId) {
    throw new Error('密钥文件指纹与密钥不匹配，文件可能已损坏');
  }
  return { key, keyId, distributionId: declaredDistributionId };
}

/** 读 .key 文件（限大小、只读普通文件）并解析。 */
function readKeyFile(filePath) {
  const st = fs.lstatSync(filePath);
  if (!st.isFile()) throw new Error('密钥文件不是普通文件');
  if (st.size > MAX_KEY_FILE_BYTES) throw new Error('密钥文件过大，无法识别');
  return parseKeyInput(fs.readFileSync(filePath));
}

/* ---------------- safeStorage 本机密钥库 ---------------- */
/**
 * createKeyVault(filePath, safe)：
 *   safe = { isAvailable():bool, encrypt(text)->Buffer, decrypt(Buffer)->string }
 *   （main.js 用 Electron safeStorage 适配；单测注入假实现）
 * 存储 {version:1, keys:{keyId:{wrapped:base64, createdAt}}}，文件 0600、
 * 原子写。get 解不开（换机/钥匙串重置/文件被拷走）返回 null，按无密钥
 * 处理由上层重新索要；set 在 safe 不可用时返回 false 绝不明文落盘。
 */
function createKeyVault(filePath, safe) {
  function load() {
    try {
      const st = fs.lstatSync(filePath);
      if (!st.isFile() || st.size > MAX_VAULT_BYTES) return {};
      const raw = JSON.parse(fs.readFileSync(filePath, 'utf8'));
      if (!raw || typeof raw !== 'object' || Array.isArray(raw) ||
          !raw.keys || typeof raw.keys !== 'object' || Array.isArray(raw.keys)) return {};
      const out = {};
      for (const [id, rec] of Object.entries(raw.keys)) {
        if (!/^[0-9a-f]{16,32}$/.test(id) || !rec || typeof rec !== 'object') continue;
        if (typeof rec.wrapped !== 'string' || !rec.wrapped || rec.wrapped.length > 8192) continue;
        out[id] = {
          wrapped: rec.wrapped,
          fp: typeof rec.fp === 'string' ? rec.fp : null,
          createdAt: typeof rec.createdAt === 'number' && Number.isFinite(rec.createdAt)
            ? rec.createdAt : 0
        };
      }
      return out;
    } catch (e) { return {}; }
  }
  function save(keys) {
    const entries = Object.entries(keys)
      .sort((a, b) => (b[1].createdAt || 0) - (a[1].createdAt || 0))
      .slice(0, MAX_VAULT_KEYS);
    const data = JSON.stringify({ version: 1, keys: Object.fromEntries(entries) }, null, 2);
    fs.mkdirSync(path.dirname(filePath), { recursive: true });
    const tmp = filePath + '.tmp-' + process.pid + '-' + crypto.randomBytes(6).toString('hex');
    try {
      const fd = fs.openSync(tmp, 'w', 0o600);
      try { fs.writeFileSync(fd, data); fs.fsyncSync(fd); } finally { fs.closeSync(fd); }
      fs.renameSync(tmp, filePath);
      try { fs.chmodSync(filePath, 0o600); } catch (e) { /* Windows 尽力而为 */ }
    } catch (e) {
      try { fs.rmSync(tmp, { force: true }); } catch (_) {}
      throw e;
    }
  }
  return {
    available() {
      try { return !!(safe && safe.isAvailable()); } catch (e) { return false; }
    },
    has(keyId) { return !!load()[String(keyId || '').toLowerCase()]; },
    get(vaultId) {
      const id = String(vaultId || '').toLowerCase();
      if (!/^[0-9a-f]{16,32}$/.test(id) || !this.available()) return null;
      const rec = load()[id];
      if (!rec) return null;
      try {
        const text = safe.decrypt(Buffer.from(rec.wrapped, 'base64'));
        const parsed = parseKeyInput(text);
        // 指纹对不上说明包裹串被换/损坏（或拷自另一台机器）：按无密钥处理
        const expectFp = rec.fp || (id.length === 16 ? id : null);
        if (expectFp && parsed.keyId !== expectFp) return null;
        return parsed.key;
      } catch (e) { return null; }
    },
    set(key, vaultId) {
      assertKey(key);
      if (!this.available()) return false;
      const id = String(vaultId || keyIdOf(key)).toLowerCase();
      if (!/^[0-9a-f]{16,32}$/.test(id)) return false;
      try {
        const wrapped = safe.encrypt(key.toString('base64'));
        if (!Buffer.isBuffer(wrapped) || !wrapped.length) return false;
        const keys = load();
        keys[id] = {
          wrapped: wrapped.toString('base64'), fp: keyIdOf(key),
          createdAt: Date.now()
        };
        save(keys);
        return true;
      } catch (e) { return false; }
    },
    delete(keyId) {
      try {
        const keys = load();
        const id = String(keyId || '').toLowerCase();
        if (!keys[id]) return false;
        delete keys[id];
        save(keys);
        return true;
      } catch (e) { return false; }
    }
  };
}

module.exports = {
  ALGORITHM, ENCRYPTION_VERSION, KEY_BYTES, NONCE_BYTES, TAG_BYTES, ENC_SUFFIX,
  generateKey, assertKey, keyIdOf,
  parseEncryption, encryptionField,
  encryptBuffer, decryptBuffer, createEncryptStream, createDecryptStream,
  createSyncDecryptor, decryptFileSync,
  isEncryptedEntryName, logicalEntryName, validateEncryptedEntries, encryptEntries,
  formatKeyCode, formatKeyFile, formatToolsKeyFile, parseKeyInput, readKeyFile,
  vaultIdOf, validateChunkedEntries, deviceFingerprintHash,
  deriveAuthorizationKey, unwrapContentKey, encryptChunkedFile,
  decryptChunk, decryptChunkedFile, encryptEntriesChunked, injectWatermark,
  DEFAULT_CHUNK_SIZE, FLAG_COMPRESSED,
  createKeyVault, keyRequiredError, wrongKeyError
};
