// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * devpush.js — 电脑开发 → 手机直接导入一条龙（DevPush 协议 v1）
 * 打包 .stardock / mDNS 发现手机 / TCP 直推（确认后传）/ 扫码一次性 HTTP / 热同步。
 * 断点续传：accept 回已收分片位图 have 时只补缺片（帧式），扫码 HTTP 支持 Range。
 * 零第三方依赖。试验性：仅局域网、明文传输，勿在公共 Wi-Fi 传敏感数据。
 */
const fs = require('fs');
const path = require('path');
const net = require('net');
const dgram = require('dgram');
const http = require('http');
const os = require('os');
const crypto = require('crypto');
const zlib = require('zlib');
const { crc32, listEntries, extractEntry } = require('./zip.js');
const provenance = require('./provenance.js');
const cryptoPkg = require('./crypto-package.js');

const SERVICE = '_stardock-dev._tcp.local';
const MAX_SIZE = 200 * 1024 * 1024;
const DEFAULT_CHUNK_SIZE = 64 * 1024; // 断点续传分片大小（head.chunkSize 协商）

/* ---------------- 断点续传：已收分片位图 ----------------
 * 接收端在 accept 中回 have:"<base64 位图>"（bit i = 第 i 片已收，
 * 字节 i>>3、位 i&7、LSB 优先），发送端只补发缺片，每片帧：
 * [4B 大端 idx][4B 大端 len][数据]，结束帧 idx=0xFFFFFFFF,len=0。
 * accept 无 have = 旧接收端，走 legacy 整包原始字节流（向后兼容）。
 * pushToPhone 自动重试时接收端按 sha256 回已有位图，即断点续传。 */
function encodeChunkBitmap(receivedIndexes, chunkCount) {
  const bytes = Buffer.alloc(Math.ceil(chunkCount / 8));
  for (const i of receivedIndexes) {
    if (Number.isInteger(i) && i >= 0 && i < chunkCount) bytes[i >> 3] |= 1 << (i & 7);
  }
  return bytes.toString('base64');
}
function decodeChunkBitmap(have, chunkCount) {
  const out = new Set();
  if (typeof have !== 'string') return out;
  let bytes;
  try { bytes = Buffer.from(have, 'base64'); } catch (_) { return out; }
  for (let i = 0; i < chunkCount; i++) {
    if (bytes[i >> 3] & (1 << (i & 7))) out.add(i);
  }
  return out;
}
function missingChunkIndexes(have, chunkCount) {
  const got = decodeChunkBitmap(have, chunkCount);
  const missing = [];
  for (let i = 0; i < chunkCount; i++) if (!got.has(i)) missing.push(i);
  return missing;
}
const MAX_RESPONSE_BYTES = 64 * 1024; // 接收端回行上限：超限断开，防无换行洪水撑爆主进程
const MAX_PACK_FILES = 10000;
const MAX_PACK_DEPTH = 32;

/* ---------------- ZIP 写（.stardock 打包） ---------------- */
function zipStore(entries) { // entries: [{name, data:Buffer}]
  if (entries.length > 65535) throw new Error('文件数量过多（>65535）');
  const chunks = [], central = [];
  let offset = 0;
  for (const e of entries) {
    const name = Buffer.from(e.name, 'utf8');
    if (name.length > 65535) throw new Error('文件名过长：' + e.name.slice(0, 80));
    if (e.data.length > 0xffffffff) throw new Error('单文件过大（>4GB）：' + e.name);
    const crc = crc32(e.data);
    let method = 8, body;
    // 密文/已压缩媒体 deflate 无收益纯耗 CPU，直接 store
    if (e.store || /\.(enc|png|jpe?g|gif|webp|avif|mp4|mov|mp3|ogg|woff2?|zip|gz)$/i.test(e.name)) {
      method = 0; body = e.data;
    } else {
      try { body = zlib.deflateRawSync(e.data, { level: 6 }); } catch (_) { method = 0; body = e.data; }
      if (body.length >= e.data.length) { method = 0; body = e.data; }
    }
    const head = Buffer.alloc(30);
    head.writeUInt32LE(0x04034b50, 0); head.writeUInt16LE(20, 4); head.writeUInt16LE(0x800, 6);
    head.writeUInt16LE(method, 8); head.writeUInt32LE(crc, 14);
    head.writeUInt32LE(body.length, 18); head.writeUInt32LE(e.data.length, 22);
    head.writeUInt16LE(name.length, 26);
    chunks.push(head, name, body);
    const cen = Buffer.alloc(46);
    cen.writeUInt32LE(0x02014b50, 0); cen.writeUInt16LE(20, 4); cen.writeUInt16LE(20, 6);
    cen.writeUInt16LE(0x800, 8); cen.writeUInt16LE(method, 10); cen.writeUInt32LE(crc, 16);
    cen.writeUInt32LE(body.length, 20); cen.writeUInt32LE(e.data.length, 24);
    cen.writeUInt16LE(name.length, 28); cen.writeUInt32LE(offset, 42);
    central.push(cen, name);
    offset += head.length + name.length + body.length;
  }
  const cenBuf = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 8); end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(cenBuf.length, 12); end.writeUInt32LE(offset, 16);
  return Buffer.concat([...chunks, cenBuf, end]);
}

/** 迭代扫描文件夹（深度/数量/总量上限），只收普通文件，跳过符号链接与 FIFO 等。 */
function listFiles(dir, maxSize) {
  const out = [];
  let totalBytes = 0;
  const stack = [{ dir, rel: '', depth: 0 }];
  while (stack.length) {
    const cur = stack.pop();
    if (cur.depth > MAX_PACK_DEPTH) throw new Error('文件夹嵌套太深（>' + MAX_PACK_DEPTH + ' 层）');
    for (const name of fs.readdirSync(cur.dir)) {
      if (name === '.DS_Store' || name === '.git' || name === 'node_modules') continue;
      const full = path.join(cur.dir, name);
      const rel = cur.rel ? cur.rel + '/' + name : name;
      const st = fs.lstatSync(full);
      if (st.isSymbolicLink()) continue;
      if (st.isDirectory()) {
        stack.push({ dir: full, rel, depth: cur.depth + 1 });
      } else if (st.isFile()) {
        totalBytes += st.size;
        if (totalBytes > maxSize) throw new Error('项目总量超过 ' + Math.round(maxSize / 1048576) + 'MB 上限');
        out.push({ rel, full, size: st.size });
        if (out.length > MAX_PACK_FILES) throw new Error('文件数量过多（>' + MAX_PACK_FILES + '）');
      }
      // FIFO/socket/设备文件跳过，绝不打开（打开 FIFO 无写入端会永久阻塞）
    }
  }
  return out;
}
function pickEntry(names) {
  const htmls = names.filter((f) => /\.html?$/i.test(f));
  const idx = htmls.filter((f) => /(^|\/)index\.html?$/i.test(f));
  const pool = idx.length ? idx : htmls;
  pool.sort((a, b) => a.split('/').length - b.split('/').length || a.length - b.length);
  return pool[0] || null;
}
function titleOf(html, fallback) {
  const m = /<title[^>]*>([^<]{1,80})<\/title>/i.exec(html || '');
  return m ? m[1].trim() : fallback;
}

/**
 * 把 HTML/ZIP/文件夹/.stardock 打成 .stardock，返回 {buffer, manifest, name, projectId, sha256}。
 * 这是桌面端分享/导出/发送到手机（直推 + 扫码）的统一打包入口：
 * 默认注入 manifest.provenance 溯源信息（见 provenance.js，
 * source 固定 "stardock-desktop"）；opts.provenance === false 时跳过
 * （仅供内部/测试造旧包）。opts: {author, sharedBy, sharedAt, projectId}
 * 加密（仅官方精选包，默认关，普通自用/分享不加密不设限）：
 * opts.encrypt=true 生成新密钥，或 {key:Buffer} 指定密钥；内容逐文件
 * AES-256-GCM 加密为 .enc（见 crypto-package.js），结果附
 * encryption:{keyId, keyCode, keyFile} 供导出 .key。源本身是加密包时
 * 须 opts.decryptionKey 才能重打包，否则明确报错不透传密文。
 */
function packProject(sourcePath, opts) {
  opts = opts || {};
  const maxSize = opts.maxSize || MAX_SIZE;
  const st = fs.statSync(sourcePath);
  let entries = [], manifest = null, baseName = path.basename(sourcePath).replace(/\.(html?|zip|stardock)$/i, '');
  if (st.isDirectory()) {
    // 先扫描统计总量/数量，超限在读入内存前就报错
    entries = listFiles(sourcePath, maxSize).map((f) => ({ name: f.rel, data: fs.readFileSync(f.full) }));
  } else if (/\.(zip|stardock)$/i.test(sourcePath)) {
    // .stardock 转发/再分享也要重新打包注入本次溯源，不原样透传旧包
    if (st.size > maxSize) throw new Error('包超过 ' + Math.round(maxSize / 1048576) + 'MB 上限');
    const buf = fs.readFileSync(sourcePath);
    const ents = listEntries(buf).filter((e) => !e.name.endsWith('/'));
    let declared = 0;
    for (const e of ents) {
      declared += e.size;
      if (declared > maxSize) throw new Error('ZIP 解压总量超过 ' + Math.round(maxSize / 1048576) + 'MB 上限');
    }
    entries = ents.map((e) => ({ name: e.name, data: extractEntry(buf, e) }));
  } else if (/\.html?$/i.test(sourcePath)) {
    if (st.size > maxSize) throw new Error('HTML 超过 ' + Math.round(maxSize / 1048576) + 'MB 上限');
    entries = [{ name: 'index.html', data: fs.readFileSync(sourcePath) }];
  } else throw new Error('只支持 HTML / ZIP / 文件夹 / .stardock');
  let existing = entries.find((e) => e.name.replace(/^\.\//, '') === 'manifest.json');
  if (existing && existing.data.length <= 1024 * 1024) { try { manifest = JSON.parse(existing.data.toString('utf8')); } catch (_) {} }
  let manifestDirty = false;
  // 源是加密包：有密钥先解密回逻辑文件再打包；无密钥不透传/不转发密文。
  // 双格式兼容：tools 分块（formatVersion=2）与 .enc 单文件（=1）。
  if (manifest && typeof manifest === 'object' && !Array.isArray(manifest) &&
      manifest.encryption != null) {
    const enc = cryptoPkg.parseEncryption(manifest.encryption, manifest);
    if (!opts.decryptionKey) {
      throw cryptoPkg.keyRequiredError(cryptoPkg.vaultIdOf(enc));
    }
    cryptoPkg.assertKey(opts.decryptionKey);
    if (enc.format === 'chunked') {
      cryptoPkg.validateChunkedEntries(enc,
        entries.map((e) => e.name.replace(/^\.\//, '')));
      const cek = cryptoPkg.unwrapContentKey(enc, manifest.id || null,
        opts.decryptionKey, opts.deviceFingerprint);
      entries = entries.map((e) => {
        const rel = e.name.replace(/^\.\//, '');
        if (rel === 'manifest.json' || enc.plainFiles.includes(rel)) {
          return { name: rel, data: e.data };
        }
        return { name: rel, data: cryptoPkg.decryptChunkedFile(
          cek, enc, rel, enc.encryptedFiles.indexOf(rel), e.data) };
      });
      manifest.formatVersion = 1;
      if (manifest.provenance && typeof manifest.provenance === 'object') {
        delete manifest.provenance.distributionId;
      }
    } else {
      if (enc.keyId && cryptoPkg.keyIdOf(opts.decryptionKey) !== enc.keyId) {
        throw cryptoPkg.wrongKeyError();
      }
      cryptoPkg.validateEncryptedEntries(
        entries.map((e) => ({ name: e.name.replace(/^\.\//, ''), size: e.data.length })));
      entries = entries.map((e) => {
        const rel = e.name.replace(/^\.\//, '');
        return rel === 'manifest.json'
          ? { name: rel, data: e.data }
          : { name: cryptoPkg.logicalEntryName(rel),
              data: cryptoPkg.decryptBuffer(opts.decryptionKey, e.data) };
      });
    }
    delete manifest.encryption;
    manifestDirty = true;
    existing = entries.find((e) => e.name === 'manifest.json');
  }
  const names = entries.map((e) => e.name);
  const entry = pickEntry(names);
  if (!entry) throw new Error('没有找到 HTML 入口文件');
  if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) {
    const entryData = entries.find((e) => e.name === entry).data.toString('utf8');
    manifest = {
      formatVersion: 1,
      name: titleOf(entryData, baseName) || baseName,
      version: '1.0.0', author: opts.author || '',
      entry,
      permissions: [],
      lan: { supported: /StarDockLAN/.test(entryData), protocol: 1 }
    };
  }
  // 官方精选加密（默认关，普通自用/分享不加密）：默认产出 tools 分块
  // 格式（docs/package-encryption.md，formatVersion=2，每份分发包随机
  // CEK/secret/distributionId + 水印）；opts.encryptFormat='enc' 产出
  // .enc 单文件格式。provenance 哈希覆盖密文条目，无密钥也可校验完整性。
  let encInfo = null;
  if (opts.encrypt) {
    if (opts.encryptFormat === 'enc') {
      const encKey = Buffer.isBuffer(opts.encrypt) ? opts.encrypt
        : Buffer.isBuffer(opts.encrypt.key) ? opts.encrypt.key
        : cryptoPkg.generateKey();
      cryptoPkg.assertKey(encKey);
      manifest.formatVersion = 1;
      manifest.encryption = cryptoPkg.encryptionField(encKey);
      entries = cryptoPkg.encryptEntries(entries, encKey)
        .map((e) => (e.name === 'manifest.json' ? e : Object.assign({ store: true }, e)));
      encInfo = {
        format: 'enc', keyId: cryptoPkg.keyIdOf(encKey), distributionId: null,
        keyCode: cryptoPkg.formatKeyCode(encKey),
        keyFile: cryptoPkg.formatKeyFile(encKey, { name: manifest.name || baseName })
      };
    } else {
      const bindingType = opts.bindDevice ? 'device' : 'key-file';
      const sealed = cryptoPkg.encryptEntriesChunked(entries, {
        packageId: manifest.id || null,
        plainFiles: opts.plainFiles || [],
        bindingType,
        deviceFingerprint: opts.bindDevice || undefined
      });
      manifest.formatVersion = 2;
      manifest.encryption = sealed.encryption;
      entries = sealed.entries;
      encInfo = {
        format: 'chunked',
        keyId: sealed.distributionId,
        distributionId: sealed.distributionId,
        keyCode: cryptoPkg.formatKeyCode(sealed.licenseSecret),
        keyFile: cryptoPkg.formatToolsKeyFile(sealed.licenseSecret, {
          packageId: manifest.id || null,
          distributionId: sealed.distributionId,
          bindingType,
          fingerprintHash: bindingType === 'device'
            ? cryptoPkg.deviceFingerprintHash(opts.bindDevice) : null
        })
      };
    }
  } else if (manifest.encryption != null) {
    delete manifest.encryption; // 明文打包不残留加密声明（源解密后已删，双保险）
    if (manifest.formatVersion === 2) manifest.formatVersion = 1;
  }
  if (opts.provenance === false) {
    const manData = Buffer.from(JSON.stringify(manifest, null, 2));
    const idx = entries.findIndex((e) => e.name.replace(/^\.\//, '') === 'manifest.json');
    if (idx >= 0 && (encInfo || manifestDirty)) {
      entries[idx] = { name: 'manifest.json', data: manData };
    } else if (idx < 0) entries.unshift({ name: 'manifest.json', data: manData });
  } else {
    const injected = provenance.injectProvenance(entries, manifest, {
      author: opts.author, sharedBy: opts.sharedBy,
      sharedAt: opts.sharedAt, source: provenance.SOURCE_DESKTOP, entry,
      distributionId: encInfo ? encInfo.distributionId : undefined
    });
    entries = injected.entries;
    manifest = injected.manifest;
  }
  const result = finish(zipStore(entries), manifest,
    manifest.name || baseName, sourcePath, opts, maxSize);
  if (encInfo) result.encryption = encInfo;
  return result;
}
function finish(buffer, manifest, name, sourcePath, opts, maxSize) {
  if (buffer.length > (maxSize || MAX_SIZE)) throw new Error('包超过 ' + Math.round((maxSize || MAX_SIZE) / 1048576) + 'MB 上限');
  const projectId = opts.projectId ||
    crypto.createHash('sha256').update(path.resolve(sourcePath)).digest('hex').slice(0, 16);
  return { buffer, manifest, name, projectId,
    sha256: crypto.createHash('sha256').update(buffer).digest('hex') };
}

/* ---------------- mDNS 发现手机 ---------------- */
function encodeName(name) {
  const parts = [];
  for (const label of name.split('.')) {
    if (!label) continue;
    parts.push(Buffer.from([Buffer.byteLength(label)]), Buffer.from(label));
  }
  parts.push(Buffer.from([0]));
  return Buffer.concat(parts);
}
function readName(buf, off) {
  const labels = []; let jumped = false, end = off, guard = 0;
  while (off < buf.length && guard++ < 64) {
    const len = buf[off];
    if (len === 0) { if (!jumped) end = off + 1; break; }
    if ((len & 0xc0) === 0xc0) {
      if (!jumped) end = off + 2;
      off = ((len & 0x3f) << 8) | buf[off + 1]; jumped = true; continue;
    }
    labels.push(buf.toString('utf8', off + 1, off + 1 + len));
    off += 1 + len;
  }
  return { name: labels.join('.'), end };
}
function parseDns(buf) {
  if (buf.length < 12) return [];
  const qd = buf.readUInt16BE(4), an = buf.readUInt16BE(6), ns = buf.readUInt16BE(8), ar = buf.readUInt16BE(10);
  let off = 12; const records = [];
  for (let i = 0; i < qd; i++) { off = readName(buf, off).end + 4; }
  for (let i = 0; i < an + ns + ar && off + 10 <= buf.length; i++) {
    const r = readName(buf, off); off = r.end;
    const type = buf.readUInt16BE(off), rdlen = buf.readUInt16BE(off + 8);
    const rdata = off + 10;
    const rec = { name: r.name, type };
    if (type === 33 && rdlen >= 7) { rec.port = buf.readUInt16BE(rdata + 4); rec.target = readName(buf, rdata + 6).name; }
    if (type === 1 && rdlen === 4) rec.address = [...buf.slice(rdata, rdata + 4)].join('.');
    if (type === 16) {
      rec.txt = {}; let p = rdata;
      while (p < rdata + rdlen) { const l = buf[p]; const s = buf.toString('utf8', p + 1, p + 1 + l); const eq = s.indexOf('='); if (eq > 0) rec.txt[s.slice(0, eq)] = s.slice(eq + 1); p += 1 + l; }
    }
    if (type === 12) rec.ptr = readName(buf, rdata).name;
    records.push(rec);
    off = rdata + rdlen;
  }
  return records;
}
/** 浏览 _stardock-dev._tcp，timeoutMs 内收集，返回 [{name,host,port,platform}] */
function discoverPhones(timeoutMs) {
  return new Promise((resolve) => {
    const found = new Map(), addrs = new Map(), txts = new Map(), srvs = new Map();
    const sock = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    let done = false;
    const finish = () => {
      if (done) return; done = true;
      try { sock.close(); } catch (_) {}
      for (const [inst, srv] of srvs) {
        const host = addrs.get(srv.target) || srv.from;
        if (!host || !srv.port) continue;
        const txt = txts.get(inst) || {};
        if (!isPrivateLanAddress(host)) continue;
        found.set(host + ':' + srv.port, {
          name: String(txt.name || inst.split('.')[0]).slice(0, 64),
          host, port: srv.port,
          platform: String(txt.platform || '').slice(0, 32),
          id: host + ':' + srv.port
        });
      }
      resolve([...found.values()]);
    };
    sock.on('error', finish);
    sock.on('message', (msg, rinfo) => {
      let recs; try { recs = parseDns(msg); } catch (_) { return; }
      for (const r of recs) {
        // 发现表上限：局域网伪造实例洪水不能撑大内存
        if (r.type === 33 && (srvs.has(r.name) || srvs.size < 128)) srvs.set(r.name, { port: r.port, target: r.target, from: rinfo.address });
        if (r.type === 1 && (addrs.has(r.name) || addrs.size < 128)) addrs.set(r.name, r.address);
        if (r.type === 16 && (txts.has(r.name) || txts.size < 128)) txts.set(r.name, r.txt);
      }
    });
    sock.bind(0, () => {
      try { sock.addMembership('224.0.0.251'); } catch (_) {}
      const q = Buffer.concat([
        Buffer.from([0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0]),
        encodeName(SERVICE), Buffer.from([0, 12, 0, 1])
      ]);
      try { sock.send(q, 5353, '224.0.0.251'); } catch (_) {}
      setTimeout(() => { try { sock.send(q, 5353, '224.0.0.251'); } catch (_) {} }, 700);
    });
    setTimeout(finish, timeoutMs || 2500);
  });
}

/* ---------------- 配对令牌（热同步自动确认凭据） ----------------
 * 手机在用户授权自动同步且导入成功后，于 done 回复发放 pairToken
 * （64 位小写 hex，256-bit 随机；手机只存其 SHA-256）。桌面按
 * sender+projectId 存本地文件（权限 600）。
 * 安全口径（第二批）：令牌是 bearer，绝不在线上回传——热推送改走
 * 双向 HMAC 挑战应答（pair-auth-v2）：桌面先发 clientNonce，手机以
 * SHA-256(pairToken) 为键回 serverProof 证明自己是配对手机，桌面
 * 验过才回 clientProof 并发送包体；伪造手机拿不到令牌、也过不了
 * 证明。轮换令牌走 pair-rotate-v1：旧令牌派生密钥 AES-GCM
 * 加密 + transcript MAC（绑完整 head 哈希），桌面验 MAC 才
 * 落盘；明文只剩首次/手动配对并标注 manual-plain，已验明
 * 会话的明文轮换拒绝落盘。令牌有过期（默认 90 天，
 * 手机可下发更短/上限 180 天），过期即删、须手动重新配对。
 * 令牌绝不进日志、不回传渲染层：pushOnce 解析 done 时即剥离。 */
const PAIR_TOKEN_RE = /^[0-9a-f]{64}$/;
const MAX_PAIR_TOKENS = 64; // 与手机授权记录上限对齐
const MAX_TOKEN_STORE_BYTES = 256 * 1024;
const PAIR_TOKEN_TTL_MS = 90 * 24 * 3600 * 1000;
const PAIR_TOKEN_MAX_TTL_MS = 180 * 24 * 3600 * 1000;

/** 私网/回环/.local 校验：直推与发现结果只许局域网地址，防被诱导连公网伪造端。 */
function isPrivateLanAddress(host) {
  if (typeof host !== 'string') return false;
  let h = host.trim().toLowerCase().replace(/^\[|\]$/g, '');
  if (!h) return false;
  if (h === 'localhost' || h.endsWith('.local')) return true;
  if (h.startsWith('::ffff:')) h = h.slice(7);
  const v4 = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (v4) {
    const o = v4.slice(1).map(Number);
    if (o.some((n) => n > 255)) return false;
    return o[0] === 127 || o[0] === 10 ||
      (o[0] === 172 && o[1] >= 16 && o[1] <= 31) ||
      (o[0] === 192 && o[1] === 168) ||
      (o[0] === 169 && o[1] === 254);
  }
  if (h.includes(':')) {
    if (h === '::1') return true;
    const first = parseInt(h.split(':')[0] || '0', 16);
    if (Number.isNaN(first)) return false;
    return (first & 0xfe00) === 0xfc00 || (first & 0xffc0) === 0xfe80;
  }
  return false;
}

/**
 * pair-auth-v2 证明：HMAC-SHA256(key=SHA-256(pairToken utf8),
 * msg=role\nclientNonce\nserverNonce\nsender\nprojectId\nsha256\nsize)。
 * 手机只存 SHA-256(pairToken)，以该摘要字节为键即可同算，无需存原文。
 * role='server' 为手机向桌面证明，'client' 为桌面向手机证明。
 */
function pairAuthProof(token, role, ctx) {
  const clean = normalizePairToken(token);
  if (!clean) return null;
  const key = crypto.createHash('sha256').update(clean, 'utf8').digest();
  return pairAuthProofWithKey(key, role, ctx);
}
function pairAuthProofWithKey(key, role, ctx) {
  const msg = ['stardock-pair-auth-v2', role, ctx.clientNonce || '',
    ctx.serverNonce || '', ctx.sender || '', ctx.projectId || '',
    ctx.sha256 || '', String(ctx.size == null ? '' : ctx.size)].join('\n');
  return crypto.createHmac('sha256', key).update(msg, 'utf8').digest('hex');
}
function verifyPairAuthProof(token, role, ctx, proof) {
  const expected = pairAuthProof(token, role, ctx);
  if (!expected || typeof proof !== 'string' || proof.length !== expected.length) {
    return false;
  }
  return crypto.timingSafeEqual(Buffer.from(expected), Buffer.from(proof.toLowerCase()));
}

/**
 * pair-rotate-v1：轮换令牌不再明文走 done。已有旧令牌且双向证明
 * 通过时，手机以旧令牌派生密钥 AES-256-GCM 加密新令牌：
 *   K = SHA-256(旧 pairToken) 字节（手机存的 tokenHash 同值）
 *   ctx = "stardock-pair-rotate-v1\n<headHash>\n<clientNonce>\n
 *          <serverNonce>\n<sender>\n<projectId>\n<sha256>\n<size>\n
 *          <expiresAt>"，headHash = 完整 head 行（不含换行）的
 *          SHA-256 hex，绑定整头而非挑字段
 *   Kenc = HMAC(K, "enc\n"+ctx)，Kmac = HMAC(K, "mac\n"+ctx)
 *   pairTokenEnc = {v:1, alg:"A256GCM", nonce:b64url(12B),
 *                   ct:b64url(新令牌32B密文+16B tag)}，AAD=ctx
 *   doneMac = HMAC(Kmac, "done\n"+ctx+"\n"+nonce+"\n"+ct) hex
 * 桌面先验 doneMac、再解密、才落盘；任一失败都不覆盖旧令牌。
 * 无旧令牌的首次/手动配对仍明文 pairToken，但带
 * pairTokenTransport:"manual-plain" 标注（手动确认是信任锚）；
 * 已验明身份的会话里出现明文轮换一律不落盘（防剥 cap 降级，
 * 旧手机轮换失效后走手动重新配对）。三端口径一致
 * （Android DevPush / iOS HSDevPush 同构造）。
 */
function pairRotateContext(ctx) {
  return ['stardock-pair-rotate-v1', ctx.headHash || '',
    ctx.clientNonce || '', ctx.serverNonce || '', ctx.sender || '',
    ctx.projectId || '', ctx.sha256 || '',
    String(ctx.size == null ? '' : ctx.size),
    String(ctx.expiresAt == null ? '' : ctx.expiresAt)].join('\n');
}
function pairRotateKeys(key, ctx) {
  const context = pairRotateContext(ctx);
  return {
    context,
    encKey: crypto.createHmac('sha256', key)
      .update('enc\n' + context, 'utf8').digest(),
    macKey: crypto.createHmac('sha256', key)
      .update('mac\n' + context, 'utf8').digest(),
  };
}
function pairRotateDoneMac(macKey, context, nonceB64, ctB64) {
  return crypto.createHmac('sha256', macKey)
    .update('done\n' + context + '\n' + nonceB64 + '\n' + ctB64, 'utf8')
    .digest('hex');
}
/** 手机侧加密（桌面仅供测试/互通向量；key=旧 tokenHash 字节）。 */
function pairRotateEncryptWithKey(key, newToken, ctx, nonce) {
  const clean = normalizePairToken(newToken);
  if (!clean || !Buffer.isBuffer(key) || key.length !== 32) return null;
  const iv = nonce || crypto.randomBytes(12);
  if (!Buffer.isBuffer(iv) || iv.length !== 12) return null;
  const { context, encKey, macKey } = pairRotateKeys(key, ctx);
  const cipher = crypto.createCipheriv('aes-256-gcm', encKey, iv);
  cipher.setAAD(Buffer.from(context, 'utf8'));
  const ct = Buffer.concat([
    cipher.update(Buffer.from(clean, 'hex')), cipher.final(),
    cipher.getAuthTag(),
  ]);
  const nonceB64 = iv.toString('base64url');
  const ctB64 = ct.toString('base64url');
  return {
    pairTokenEnc: { v: 1, alg: 'A256GCM', nonce: nonceB64, ct: ctB64 },
    doneMac: pairRotateDoneMac(macKey, context, nonceB64, ctB64),
  };
}
/**
 * 验 doneMac 后解密轮换令牌；oldToken 为桌面存的旧令牌原文。
 * 返回新令牌 hex，任一校验失败返回 null（调用方不得落盘）。
 */
function pairRotateDecrypt(oldToken, enc, doneMac, ctx) {
  const cleanOld = normalizePairToken(oldToken);
  if (!cleanOld || !enc || typeof enc !== 'object' ||
      enc.v !== 1 || enc.alg !== 'A256GCM' ||
      typeof enc.nonce !== 'string' || typeof enc.ct !== 'string' ||
      typeof doneMac !== 'string') return null;
  const key = crypto.createHash('sha256').update(cleanOld, 'utf8').digest();
  const { context, encKey, macKey } = pairRotateKeys(key, ctx);
  const expectedMac = pairRotateDoneMac(macKey, context, enc.nonce, enc.ct);
  const mac = doneMac.toLowerCase();
  if (mac.length !== expectedMac.length ||
      !crypto.timingSafeEqual(Buffer.from(expectedMac), Buffer.from(mac))) {
    return null;
  }
  let iv, ct;
  try {
    iv = Buffer.from(enc.nonce, 'base64url');
    ct = Buffer.from(enc.ct, 'base64url');
  } catch (_) { return null; }
  // 严格形状：12B nonce、32B 密文+16B tag，且 b64url 须规范回编
  if (iv.length !== 12 || ct.length !== 48 ||
      iv.toString('base64url') !== enc.nonce ||
      ct.toString('base64url') !== enc.ct) return null;
  try {
    const decipher = crypto.createDecipheriv('aes-256-gcm', encKey, iv);
    decipher.setAAD(Buffer.from(context, 'utf8'));
    decipher.setAuthTag(ct.slice(32));
    const pt = Buffer.concat([
      decipher.update(ct.slice(0, 32)), decipher.final(),
    ]);
    return pt.length === 32 ? pt.toString('hex') : null;
  } catch (_) { return null; }
}

/** 规范化令牌：字符串转小写后须恰为 64 hex，否则 null（与手机口径一致）。 */
function normalizePairToken(value) {
  if (typeof value !== 'string') return null;
  const lower = value.toLowerCase();
  return PAIR_TOKEN_RE.test(lower) ? lower : null;
}

/**
 * 配对令牌本地存储：JSON 文件 {version, tokens:{sender\nprojectId:{token,updatedAt}}}。
 * 写盘走唯一 tmp（mode 600）+fsync+rename，落盘文件权限恒为 600；
 * 读盘限大小/校验形状，损坏按空表处理（降级手动确认，下次发放覆盖修复）。
 * get/set 失败不抛错打断推送：get 返回 null、set 返回 false。
 */
function createPairTokenStore(filePath) {
  const keyOf = (sender, projectId) =>
    String(sender == null ? '' : sender).slice(0, 200) + '\n' +
    String(projectId == null ? '' : projectId).slice(0, 200);
  let prunedExpired = false;
  function load() {
    prunedExpired = false;
    try {
      const st = fs.lstatSync(filePath);
      if (!st.isFile() || st.size > MAX_TOKEN_STORE_BYTES) return {};
      const raw = JSON.parse(fs.readFileSync(filePath, 'utf8'));
      if (!raw || typeof raw !== 'object' || Array.isArray(raw) ||
          !raw.tokens || typeof raw.tokens !== 'object' || Array.isArray(raw.tokens)) {
        return {};
      }
      const out = {};
      for (const [k, v] of Object.entries(raw.tokens)) {
        if (!v || typeof v !== 'object') continue;
        const token = normalizePairToken(v.token);
        if (!token) continue;
        const updatedAt = typeof v.updatedAt === 'number' &&
          Number.isFinite(v.updatedAt) ? v.updatedAt : 0;
        // 过期口径：显式 expiresAt 优先；旧记录按 updatedAt+TTL 推算；
        // 无时间戳的记录视为已过期（须手动重新配对，不无限期信任）
        const expiresAt = typeof v.expiresAt === 'number' &&
          Number.isFinite(v.expiresAt) && v.expiresAt > 0
          ? v.expiresAt : updatedAt + PAIR_TOKEN_TTL_MS;
        if (expiresAt <= Date.now()) { prunedExpired = true; continue; }
        out[k.slice(0, 512)] = { token, updatedAt, expiresAt };
      }
      return out;
    } catch (e) { return {}; }
  }
  function save(tokens) {
    const dir = path.dirname(filePath);
    fs.mkdirSync(dir, { recursive: true });
    const entries = Object.entries(tokens)
      .sort((a, b) => (b[1].updatedAt || 0) - (a[1].updatedAt || 0))
      .slice(0, MAX_PAIR_TOKENS);
    const data = JSON.stringify(
      { version: 1, tokens: Object.fromEntries(entries) }, null, 2);
    const tmp = filePath + '.tmp-' + process.pid + '-' +
      crypto.randomBytes(6).toString('hex');
    try {
      const fd = fs.openSync(tmp, 'w', 0o600);
      try { fs.writeFileSync(fd, data); fs.fsyncSync(fd); }
      finally { fs.closeSync(fd); }
      fs.renameSync(tmp, filePath);
      try { fs.chmodSync(filePath, 0o600); } catch (e) { /* Windows 等平台尽力而为 */ }
    } catch (e) {
      try { fs.rmSync(tmp, { force: true }); } catch (_) {}
      throw e;
    }
  }
  return {
    get(sender, projectId) {
      const tokens = load();
      if (prunedExpired) {
        try { save(tokens); } catch (e) { /* 过期令牌下次写盘再清 */ }
      }
      const rec = tokens[keyOf(sender, projectId)];
      return rec ? rec.token : null;
    },
    set(sender, projectId, token, opts) {
      const clean = normalizePairToken(token);
      if (!clean) return false;
      try {
        const now = Date.now();
        let expiresAt = opts && typeof opts.expiresAt === 'number' &&
          Number.isFinite(opts.expiresAt) ? opts.expiresAt : now + PAIR_TOKEN_TTL_MS;
        // 手机下发的过期时间封顶 180 天、不得已过期，防伪造端下发永生令牌
        expiresAt = Math.min(expiresAt, now + PAIR_TOKEN_MAX_TTL_MS);
        if (expiresAt <= now) return false;
        const tokens = load();
        tokens[keyOf(sender, projectId)] =
          { token: clean, updatedAt: now, expiresAt };
        save(tokens);
        return true;
      } catch (e) { return false; }
    },
    delete(sender, projectId) {
      try {
        const tokens = load();
        if (!tokens[keyOf(sender, projectId)]) return false;
        delete tokens[keyOf(sender, projectId)];
        save(tokens);
        return true;
      } catch (e) { return false; }
    }
  };
}

/* ---------------- TCP 直推（确认后传 + 重试） ---------------- */
function pushOnce(target, pkg, opts) {
  opts = opts || {};
  const maxResponseBytes = opts.maxResponseBytes || MAX_RESPONSE_BYTES;
  const sender = opts.sender || os.hostname();
  // 热推送必须已有未过期配对令牌并完成双向证明；无令牌不自动推送，
  // 须用户手动推送配对（防伪造手机诱导自动泄露包体/令牌）。
  let pairToken = null;
  if (opts.pairTokenStore) {
    try {
      pairToken = normalizePairToken(
        opts.pairTokenStore.get(sender, pkg.projectId));
    } catch (e) { pairToken = null; }
  }
  if (!target || !isPrivateLanAddress(target.host) ||
      !Number.isInteger(target.port) || target.port < 1 || target.port > 65535) {
    return Promise.reject(Object.assign(
      new Error('推送目标不是局域网地址'), { rejected: true }));
  }
  if (opts.hot && !pairToken) {
    return Promise.reject(Object.assign(
      new Error('热同步未配对或令牌已过期，请先手动推送配对'),
      { rejected: true, reason: 'pairing_required' }));
  }
  const clientNonce = crypto.randomBytes(32).toString('base64url');
  let serverAuthenticated = false;
  let serverNonce = '';
  let headHash = ''; // 完整 head 行哈希，pair-rotate-v1 上下文绑定
  return new Promise((resolve, reject) => {
    const sock = net.connect(target.port, target.host);
    let buf = '', phase = 'wait-accept', settled = false, deadline = null;
    const fail = (e) => {
      if (!settled) { settled = true; clearTimeout(deadline); try { sock.destroy(); } catch (_) {} reject(e); }
    };
    const ok = (v) => {
      if (!settled) { settled = true; clearTimeout(deadline); try { sock.end(); } catch (_) {} resolve(v); }
    };
    // 绝对截止（非空闲超时）：滴漏数据不能无限续命
    const armDeadline = (ms, msg) => {
      clearTimeout(deadline);
      deadline = setTimeout(() => fail(new Error(msg)), ms);
      if (deadline.unref) deadline.unref();
    };
    armDeadline(opts.confirmTimeoutMs || 60000, '等待手机确认超时');
    sock.on('error', fail);
    sock.on('connect', () => {
      const head = {
        type: 'dev-push', v: 1, projectId: pkg.projectId, name: pkg.name,
        fileName: pkg.name + '.stardock', size: pkg.buffer.length, sha256: pkg.sha256,
        manifest: pkg.manifest, sender, hot: !!opts.hot,
        // 断点续传协商：接收端已存有同 sha256 的部分分片时 accept 回 have 位图
        caps: ['chunk-resume', 'pair-auth-v2', 'pair-rotate-v1'],
        chunkSize: opts.chunkSize || DEFAULT_CHUNK_SIZE,
        chunkCount: Math.ceil(pkg.buffer.length / (opts.chunkSize || DEFAULT_CHUNK_SIZE)),
      };
      // 令牌原文绝不发送：热推送只发挑战 nonce，手机先以 HMAC 证明
      // 自己持有配对令牌，桌面验过才回证明并发送包体。
      if (opts.hot && pairToken) {
        head.pairAuth = { v: 2, clientNonce };
      }
      const headLine = JSON.stringify(head);
      headHash = crypto.createHash('sha256')
        .update(headLine, 'utf8').digest('hex');
      sock.write(headLine + '\n');
    });
    sock.on('data', (chunk) => {
      // 接收缓冲上限：无换行洪水超限即断开，防主进程 OOM
      if (buf.length + chunk.length > maxResponseBytes) {
        return fail(Object.assign(new Error('手机响应异常（数据过长），已断开'), { rejected: true }));
      }
      buf += chunk.toString('utf8');
      let idx;
      while ((idx = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, idx); buf = buf.slice(idx + 1);
        let msg; try { msg = JSON.parse(line); } catch (_) { continue; }
        if (phase === 'wait-accept') {
          if (msg.type === 'reject') return fail(Object.assign(new Error('手机拒绝了导入'), { rejected: true }));
          if (msg.type === 'auth-challenge') {
            // 手机证明持有令牌后，桌面才回 clientProof；证明绑本次包体
            if (!opts.hot || !pairToken || serverAuthenticated ||
                typeof msg.serverNonce !== 'string' ||
                msg.serverNonce.length > 128) {
              return fail(Object.assign(
                new Error('手机身份验证失败'), { rejected: true }));
            }
            const ctx = {
              clientNonce, serverNonce: msg.serverNonce, sender,
              projectId: pkg.projectId, sha256: pkg.sha256,
              size: pkg.buffer.length,
            };
            if (!verifyPairAuthProof(pairToken, 'server', ctx, msg.proof)) {
              return fail(Object.assign(
                new Error('手机身份验证失败'), { rejected: true }));
            }
            serverAuthenticated = true;
            serverNonce = msg.serverNonce;
            sock.write(JSON.stringify({
              type: 'auth-proof',
              proof: pairAuthProof(pairToken, 'client', ctx),
            }) + '\n');
            continue;
          }
          if (msg.type !== 'accept') continue;
          // 热推送未验明手机身份绝不发送包体（伪造 accept 也不行）
          if (opts.hot && !serverAuthenticated) {
            return fail(Object.assign(
              new Error('手机身份验证失败'), { rejected: true }));
          }
          phase = 'sending';
          armDeadline(opts.sendTimeoutMs || 120000, '发送超时');
          const total = pkg.buffer.length;
          if (typeof msg.have === 'string') {
            // 断点续传：只补发缺片（帧 [idx:4B BE][len:4B BE][数据] + 结束帧）
            const chunkSize = Number.isInteger(msg.chunkSize) && msg.chunkSize > 0
              ? msg.chunkSize : (opts.chunkSize || DEFAULT_CHUNK_SIZE);
            const chunkCount = Math.ceil(total / chunkSize);
            const missing = missingChunkIndexes(msg.have, chunkCount);
            let haveBytes = 0;
            for (const i of decodeChunkBitmap(msg.have, chunkCount)) {
              haveBytes += Math.min(chunkSize, total - i * chunkSize);
            }
            let sent = haveBytes;
            if (opts.onProgress) opts.onProgress(sent, total);
            let cursor = 0;
            const stepChunked = () => {
              while (cursor < missing.length) {
                const idx = missing[cursor++];
                const slice = pkg.buffer.slice(idx * chunkSize, (idx + 1) * chunkSize);
                const frameHead = Buffer.alloc(8);
                frameHead.writeUInt32BE(idx, 0);
                frameHead.writeUInt32BE(slice.length, 4);
                sent += slice.length;
                if (opts.onProgress) opts.onProgress(sent, total);
                if (!sock.write(Buffer.concat([frameHead, slice]))) {
                  sock.once('drain', stepChunked);
                  return;
                }
              }
              const end = Buffer.alloc(8);
              end.writeUInt32BE(0xffffffff, 0);
              end.writeUInt32BE(0, 4);
              sock.write(end);
            };
            stepChunked();
          } else {
            // legacy 整包原始字节流（旧接收端）
            let sent = 0;
            const step = () => {
              while (sent < total) {
                const slice = pkg.buffer.slice(sent, sent + 65536);
                sent += slice.length;
                if (opts.onProgress) opts.onProgress(sent, total);
                if (!sock.write(slice)) { sock.once('drain', step); return; }
              }
            };
            step();
          }
        } else if (phase === 'sending') {
          if (msg.type === 'done') {
            if (!msg.ok) return fail(new Error(msg.error || '手机导入失败'));
            // 手机发放/轮换的配对令牌：校验后存本地（sender+projectId），
            // 并从结果中剥离——令牌/密文/MAC 不进日志、不回渲染层。
            // 存储失败不算推送失败。
            const plainIssued = normalizePairToken(msg.pairToken);
            const issuedExpiresAt = msg.pairTokenExpiresAt;
            const encIssued = msg.pairTokenEnc;
            const doneMac = msg.doneMac;
            const transport = msg.pairTokenTransport;
            delete msg.pairToken;
            delete msg.pairTokenExpiresAt;
            delete msg.pairTokenEnc;
            delete msg.doneMac;
            delete msg.pairTokenTransport;
            let issued = null;
            let mayStore = false;
            if (encIssued !== undefined || doneMac !== undefined) {
              // pair-rotate-v1：先验 transcript MAC、再解密，
              // 全过才落盘；上下文绑完整 head 哈希+双 nonce。
              // 明文与密文同现视为伪造/降级，整单不落盘。
              const expiresAt = Number.isInteger(issuedExpiresAt)
                ? issuedExpiresAt : '';
              issued = (!plainIssued && serverAuthenticated && pairToken)
                ? pairRotateDecrypt(pairToken, encIssued, doneMac, {
                    headHash, clientNonce, serverNonce, sender,
                    projectId: pkg.projectId, sha256: pkg.sha256,
                    size: pkg.buffer.length, expiresAt,
                  })
                : null;
              mayStore = !!issued && !!opts.pairTokenStore;
              if (!mayStore && (encIssued !== undefined)) {
                msg.pairTokenRotationRejected = 'rotate_mac_invalid';
              }
            } else if (plainIssued) {
              // 明文只许首次/手动配对（无旧令牌，或用户显式
              // 重新配对且本会话未经双向证明）。已验明会话的
              // 明文轮换不落盘：防中间人剥 pair-rotate-v1 cap
              // 降级窃取；旧手机由此失效后走手动重新配对。
              issued = plainIssued;
              mayStore = !!opts.pairTokenStore && !serverAuthenticated &&
                (!pairToken || opts.allowPairTokenOverwrite === true);
              if (mayStore) {
                msg.pairTokenTransport = transport === 'manual-plain'
                  ? 'manual-plain' : 'plain-legacy';
              } else if (serverAuthenticated) {
                msg.pairTokenRotationRejected = 'plaintext_rotation';
              }
            }
            if (mayStore) {
              try {
                opts.pairTokenStore.set(sender, pkg.projectId, issued,
                  { expiresAt: issuedExpiresAt });
              } catch (e) { /* 下次手动确认重新发放 */ }
            }
            return ok(msg);
          }
        }
      }
    });
    sock.on('close', () => { if (!settled) fail(new Error('连接中断')); });
  });
}
async function pushToPhone(target, pkg, opts) {
  opts = opts || {};
  let lastErr;
  for (let attempt = 0; attempt < 3; attempt++) {
    try { return await pushOnce(target, pkg, opts); }
    catch (e) {
      lastErr = e;
      if (e.rejected) throw e; // 用户拒绝不重试
      if (attempt < 2) await new Promise((r) => setTimeout(r, 800 * Math.pow(2, attempt)));
    }
  }
  throw lastErr;
}

/* ---------------- 扫码一次性 HTTP ---------------- */
function lanIp() {
  for (const list of Object.values(os.networkInterfaces())) {
    for (const n of list || []) {
      if (n.family === 'IPv4' && !n.internal) return n.address;
    }
  }
  return '127.0.0.1';
}
function serveOnce(pkg, ttlMs) {
  return new Promise((resolve, reject) => {
    const token = crypto.randomBytes(12).toString('hex');
    let used = false, timer = null, settled = false;
    const shutdown = () => {
      clearTimeout(timer);
      try { server.close(); } catch (_) {}
      try { if (server.closeAllConnections) server.closeAllConnections(); } catch (_) {}
    };
    const server = http.createServer((req, res) => {
      if (used || req.url !== '/d/' + token) { res.writeHead(410); return res.end('gone'); }
      res.on('error', () => {}); // 客户端中断不作废：Range 可续下，完整下完/TTL 才失效
      const size = pkg.buffer.length;
      const headers = {
        'Content-Type': 'application/octet-stream',
        'Accept-Ranges': 'bytes', // 断点续传：Range 请求补下缺失区间
        'X-StarDock-Sha256': pkg.sha256,
        'X-StarDock-Name': encodeURIComponent(pkg.name),
      };
      // Range: bytes=start-end | start- | -suffix（单区间）
      const m = /^bytes=(\d*)-(\d*)$/.exec(String(req.headers.range || '').trim());
      if (m && (m[1] || m[2])) {
        let start;
        let end;
        if (!m[1]) { // suffix：最后 N 字节
          const suffix = Number(m[2]);
          start = Math.max(0, size - suffix);
          end = size - 1;
        } else {
          start = Number(m[1]);
          end = m[2] ? Math.min(Number(m[2]), size - 1) : size - 1;
        }
        if (start > end || start >= size) {
          res.writeHead(416, { 'Content-Range': 'bytes */' + size });
          return res.end();
        }
        if (end === size - 1) used = true; // 下到末尾才作废，区间补下可多次请求
        headers['Content-Range'] = `bytes ${start}-${end}/${size}`;
        headers['Content-Length'] = end - start + 1;
        res.writeHead(206, headers);
        return res.end(pkg.buffer.subarray(start, end + 1));
      }
      used = true;
      headers['Content-Length'] = size;
      res.writeHead(200, headers);
      res.end(pkg.buffer);
    });
    server.on('error', (e) => { if (!settled) { settled = true; reject(e); } });
    server.listen(0, '0.0.0.0', () => {
      settled = true;
      const port = server.address().port;
      const url = 'http://' + lanIp() + ':' + port + '/d/' + token;
      timer = setTimeout(shutdown, ttlMs || 600000);
      if (timer.unref) timer.unref();
      resolve({ url, qrText: 'stardock://import?url=' + encodeURIComponent(url),
        expiresAt: Date.now() + (ttlMs || 600000), close: shutdown });
    });
  });
}

/* ---------------- QR 编码（字节模式 / ECC M / V1-6，零依赖） ---------------- */
const QR_TABLE = { // version: [totalCodewords, ecPerBlock, blocks, alignCenters, remainderBits]
  1: [26, 10, 1, [], 0], 2: [44, 16, 1, [6, 18], 7], 3: [70, 26, 1, [6, 22], 7],
  4: [100, 18, 2, [6, 26], 7], 5: [134, 24, 2, [6, 30], 7], 6: [172, 16, 4, [6, 34], 7]
};
const GF_EXP = [], GF_LOG = new Array(256);
{ let x = 1; for (let i = 0; i < 255; i++) { GF_EXP[i] = x; GF_LOG[x] = i; x <<= 1; if (x & 0x100) x ^= 0x11d; } }
function gfMul(a, b) { return a && b ? GF_EXP[(GF_LOG[a] + GF_LOG[b]) % 255] : 0; }
function rsGenerator(deg) {
  let poly = [1];
  for (let i = 0; i < deg; i++) {
    const next = new Array(poly.length + 1).fill(0);
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= gfMul(poly[j], GF_EXP[i]);
      next[j + 1] ^= poly[j];
    }
    poly = next;
  }
  return poly.reverse(); // 高次在前
}
function rsEc(data, deg) {
  const gen = rsGenerator(deg);
  const res = new Array(deg).fill(0);
  for (const b of data) {
    const factor = b ^ res.shift(); res.push(0);
    for (let i = 0; i < deg; i++) res[i] ^= gfMul(gen[i + 1] || 0, factor);
  }
  return res;
}
function qrMatrix(text) {
  const bytes = Buffer.from(text, 'utf8');
  let version = 0, dataCw = 0;
  for (let v = 1; v <= 6; v++) {
    const [total, ec, blocks] = QR_TABLE[v];
    dataCw = total - ec * blocks;
    if (bytes.length <= dataCw - 2) { version = v; break; }
  }
  if (!version) throw new Error('二维码内容太长');
  const [, ecPer, blocks, aligns, remainder] = QR_TABLE[version];
  // 数据码字
  const bits = [];
  const push = (val, len) => { for (let i = len - 1; i >= 0; i--) bits.push((val >> i) & 1); };
  push(0b0100, 4); push(bytes.length, 8);
  for (const b of bytes) push(b, 8);
  push(0, Math.min(4, dataCw * 8 - bits.length));
  while (bits.length % 8) bits.push(0);
  const data = [];
  for (let i = 0; i < bits.length; i += 8) data.push(parseInt(bits.slice(i, i + 8).join(''), 2));
  for (let pad = 0xec; data.length < dataCw; pad ^= 0xec ^ 0x11) data.push(pad);
  // 分块 + 交织
  const per = dataCw / blocks, blockData = [], blockEc = [];
  for (let i = 0; i < blocks; i++) {
    const blk = data.slice(i * per, (i + 1) * per);
    blockData.push(blk); blockEc.push(rsEc(blk, ecPer));
  }
  const finalBits = [];
  for (let i = 0; i < per; i++) for (const blk of blockData) push2(finalBits, blk[i]);
  for (let i = 0; i < ecPer; i++) for (const blk of blockEc) push2(finalBits, blk[i]);
  for (let i = 0; i < remainder; i++) finalBits.push(0);
  function push2(arr, byte) { for (let i = 7; i >= 0; i--) arr.push((byte >> i) & 1); }

  const size = version * 4 + 17;
  const m = Array.from({ length: size }, () => new Array(size).fill(null));
  const set = (x, y, v) => { if (x >= 0 && x < size && y >= 0 && y < size) m[y][x] = v; };
  const finder = (x0, y0) => {
    for (let dy = -1; dy < 8; dy++) for (let dx = -1; dx < 8; dx++) {
      const x = x0 + dx, y = y0 + dy;
      if (x < 0 || y < 0 || x >= size || y >= size) continue;
      const edge = dx === 0 || dx === 6 || dy === 0 || dy === 6;
      const core = dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4;
      set(x, y, (dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6 && (edge || core)) ? 1 : 0);
    }
  };
  finder(0, 0); finder(size - 7, 0); finder(0, size - 7);
  for (let i = 8; i < size - 8; i++) { set(i, 6, i % 2 === 0 ? 1 : 0); set(6, i, i % 2 === 0 ? 1 : 0); }
  for (const cy of aligns) for (const cx of aligns) {
    if ((cx === 6 && cy === 6) || (cx === 6 && cy === size - 7) || (cx === size - 7 && cy === 6)) continue;
    for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++)
      set(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1 ? 1 : 0);
  }
  set(8, size - 8, 1); // dark module
  // 预留格式信息区
  for (let i = 0; i < 9; i++) { if (m[8][i] === null) m[8][i] = 0; if (m[i][8] === null) m[i][8] = 0; }
  for (let i = 0; i < 8; i++) { m[8][size - 1 - i] = 0; m[size - 1 - i][8] = 0; }
  set(8, size - 8, 1);
  // 填数据（之字形，掩码 0: (x+y)%2==0 翻转）
  let bitIdx = 0, upward = true;
  for (let col = size - 1; col > 0; col -= 2) {
    if (col === 6) col = 5;
    for (let i = 0; i < size; i++) {
      const y = upward ? size - 1 - i : i;
      for (const x of [col, col - 1]) {
        if (m[y][x] !== null) continue;
        let bit = bitIdx < finalBits.length ? finalBits[bitIdx++] : 0;
        if ((x + y) % 2 === 0) bit ^= 1;
        m[y][x] = bit;
      }
    }
    upward = !upward;
  }
  // 格式信息：ECC M = 00，掩码 000 → 数据 00000，BCH(15,5) 生成多项式 0x537，掩码 0x5412
  let fmt = 0; const fmtData = 0b00000;
  let rem = fmtData;
  for (let i = 0; i < 10; i++) rem = (rem << 1) ^ (((rem >> 9) & 1) ? 0x537 : 0);
  fmt = ((fmtData << 10) | (rem & 0x3ff)) ^ 0x5412;
  const fmtBit = (i) => (fmt >> i) & 1;
  const pos1 = [[0,8],[1,8],[2,8],[3,8],[4,8],[5,8],[7,8],[8,8],[8,7],[8,5],[8,4],[8,3],[8,2],[8,1],[8,0]];
  pos1.forEach(([x, y], i) => set(x, y, fmtBit(14 - i)));
  for (let i = 0; i < 7; i++) set(size - 1 - i, 8, fmtBit(14 - i));
  for (let i = 0; i < 7; i++) set(8, size - 7 + i, fmtBit(6 - i));
  set(8, size - 8, 1);
  return m;
}
function qrSvg(text, scale) {
  const m = qrMatrix(text), size = m.length, quiet = 4, s = scale || 6;
  const dim = (size + quiet * 2) * s;
  let d = '';
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++)
    if (m[y][x]) d += `M${(x + quiet) * s} ${(y + quiet) * s}h${s}v${s}h-${s}z`;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${dim}" height="${dim}" viewBox="0 0 ${dim} ${dim}"><rect width="${dim}" height="${dim}" fill="#fff"/><path d="${d}" fill="#000"/></svg>`;
}

module.exports = { packProject, discoverPhones, pushToPhone, serveOnce, qrMatrix, qrSvg, lanIp, zipStore, SERVICE, MAX_SIZE,
  createPairTokenStore, normalizePairToken, pairAuthProof, pairAuthProofWithKey,
  verifyPairAuthProof, pairRotateEncryptWithKey, pairRotateDecrypt,
  isPrivateLanAddress,
  PAIR_TOKEN_TTL_MS, PAIR_TOKEN_MAX_TTL_MS,
  encodeChunkBitmap, decodeChunkBitmap, missingChunkIndexes, DEFAULT_CHUNK_SIZE,
  _internals: { pushOnce, listFiles, zipStore, MAX_RESPONSE_BYTES } };
