#!/usr/bin/env node
'use strict';
/**
 * 星坞 StarDock LAN 互通一致性检查（docs/lan-protocol.md §13）。
 *
 * 用法：node tools/lan-conformance.js [--json] [--root <repo>]
 * 退出码：0 = 无 FAIL（WARN 为已登记的已知差异，不阻断）；1 = 有 FAIL。
 *
 * 三层检查：
 *  1. 向量文件完整性：id 唯一、条款齐全、分组齐全。
 *  2. crypto 向量独立复算（只用 node:crypto，不依赖任何一端实现）：
 *     ECDH+HKDF 派生、AES-256-GCM enc 帧、device-proof 指纹与验签。
 *  3. 桌面实现实跑：desktop/lan.js 的 CAPS/DEFAULTS 与规范参数表对表，
 *     _internals 与固定向量交叉验证。
 *  4. 三端静态核对：桌面/Android/iOS 源码中 caps、错误码、transcript、
 *     关键常量的语义一致性（静态证据不等于真机互通，见 §13）。
 */
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const args = process.argv.slice(2);
const asJson = args.includes('--json');
const rootIdx = args.indexOf('--root');
const ROOT = rootIdx >= 0 ? path.resolve(args[rootIdx + 1])
  : path.join(__dirname, '..');

const results = [];
function record(level, id, detail) {
  results.push({ level, id, detail: detail || '' });
}
const pass = (id, d) => record('PASS', id, d);
const warn = (id, d) => record('WARN', id, d);
const fail = (id, d) => record('FAIL', id, d);

/* ---------- 规范常量（docs/lan-protocol.md §2/§12.1 单一事实源的镜像） ---------- */
const SPEC = {
  caps: ['resume', 'clock', 'sync-hook', 'bye-reason', 'enc', 'replay-log',
    'chunk', 'approve', 'roles', 'device-proof'],
  // clock 为可选宣告（§0）：未宣告不影响 ping ts 回显义务
  capsOptionalAdvertise: ['clock'],
  wireRejectCodes: ['bad_code', 'rate_limited', 'bad_version', 'room_full',
    'bad_hello', 'bad_enc', 'enc_required', 'approve_disabled',
    'approval_denied', 'approval_timeout', 'approval_pending', 'id_in_use',
    'blocked'],
  desktopDefaults: {
    maxPeers: 16, helloTimeoutMs: 5000, heartbeatMs: 10000,
    heartbeatTimeoutMs: 30000, rateLimitFails: 5, rateLimitCooldownMs: 30000,
    maxOversizeLines: 3, maxBadJsonLines: 10, maxMsgsPerSecond: 300,
    msgBurst: 600, backpressureBytes: 4 * 1024 * 1024, maxConnections: 32,
    maxPendingConnections: 16, resumeSeatMs: 90000,
    reconnectWindowMs: 120000, sendQueueMax: 100, joinTimeoutMs: 5000,
    replayLogMaxEntries: 500, replayLogMaxBytes: 2 * 1024 * 1024,
    chunkFragmentBytes: 96 * 1024, maxChunkedBytes: 8 * 1024 * 1024,
    maxChunkTotal: 128, chunkReassemblyTimeoutMs: 30000, maxEncFailures: 3,
    maxSpectators: 32, approveTimeoutMs: 30000, maxPendingApprovals: 8,
    maxChunkAssemblies: 4, approveAttemptsPerMinute: 5,
    approveGlobalPerMinute: 60, deviceProofTimeoutMs: 10000,
  },
};

/* ---------- 1. 向量文件完整性 ---------- */
const vectorsPath = path.join(ROOT, 'docs', 'lan-test-vectors.json');
let vectors = null;
try {
  vectors = JSON.parse(fs.readFileSync(vectorsPath, 'utf8'));
} catch (e) {
  fail('vectors.load', String(e.message || e));
}
const byId = new Map();
if (vectors) {
  const requiredGroups = ['framing', 'handshake', 'relay', 'jsapi', 'v2',
    'device-proof', 'approve-roles', 'resume-replay'];
  for (const g of requiredGroups) {
    if (!Array.isArray(vectors.groups[g]) || !vectors.groups[g].length) {
      fail('vectors.group.' + g, '分组缺失或为空');
    }
  }
  let dup = 0; let noClause = 0; let total = 0;
  for (const group of Object.values(vectors.groups)) {
    for (const v of group) {
      total += 1;
      if (byId.has(v.id)) dup += 1;
      byId.set(v.id, v);
      if (!v.clause) noClause += 1;
    }
  }
  if (dup) fail('vectors.unique-ids', dup + ' 个重复 id');
  else pass('vectors.unique-ids', total + ' 条向量 id 唯一');
  if (noClause) fail('vectors.clause', noClause + ' 条缺 clause');
  else pass('vectors.clause', '每条向量带规范条款');
  if (vectors.protocol !== 'stardock-lan/1') {
    fail('vectors.protocol', 'protocol=' + vectors.protocol);
  } else pass('vectors.protocol', 'stardock-lan/1 v' + vectors.version);
}

/* ---------- 2. crypto 向量独立复算 ---------- */
function hkdf(ikm, salt, info) {
  return Buffer.from(crypto.hkdfSync('sha256', ikm, salt, info, 32));
}
function seal(keyHex, counter, plaintext) {
  const nonce = Buffer.alloc(12);
  nonce.writeBigUInt64BE(BigInt(counter), 4);
  const c = crypto.createCipheriv('aes-256-gcm',
    Buffer.from(keyHex, 'hex'), nonce, { authTagLength: 16 });
  c.setAAD(Buffer.from('stardock-lan-v2', 'utf8'));
  const body = Buffer.concat([c.update(plaintext, 'utf8'), c.final(),
    c.getAuthTag()]);
  return { t: 'enc', n: counter, d: Buffer.concat([nonce, body]).toString('base64') };
}
if (vectors) {
  const kd = byId.get('v2.enc.key-derivation-qr');
  if (kd) {
    const inp = kd.input;
    const ecdh = crypto.createECDH('prime256v1');
    ecdh.setPrivateKey(Buffer.from(inp.clientPrivHex, 'hex'));
    const pubOk = ecdh.getPublicKey(null, 'uncompressed')
      .toString('base64') === inp.clientPubB64;
    const shared = ecdh.computeSecret(Buffer.from(inp.hostPubB64, 'base64'));
    const salt = Buffer.concat([Buffer.from(inp.clientNonceHex, 'hex'),
      Buffer.from(inp.hostNonceHex, 'hex')]);
    const psk = Buffer.from(inp.pskHex, 'hex');
    const c2h = hkdf(Buffer.concat([shared, psk]), salt, 'stardock-lan-v2/c2h');
    const h2c = hkdf(Buffer.concat([shared, psk]), salt, 'stardock-lan-v2/h2c');
    const ok = pubOk && shared.toString('hex') === kd.expect.sharedHex &&
      c2h.toString('hex') === kd.expect.c2hHex &&
      h2c.toString('hex') === kd.expect.h2cHex;
    (ok ? pass : fail)('crypto.key-derivation-qr',
      ok ? 'ECDH+HKDF(qr psk) 与向量一致' : '派生结果与向量不一致');
    const kd2 = byId.get('v2.enc.key-derivation-code-no-psk');
    if (kd2) {
      const c2h2 = hkdf(shared, salt, 'stardock-lan-v2/c2h');
      const h2c2 = hkdf(shared, salt, 'stardock-lan-v2/h2c');
      const ok2 = c2h2.toString('hex') === kd2.expect.c2hHex &&
        h2c2.toString('hex') === kd2.expect.h2cHex;
      (ok2 ? pass : fail)('crypto.key-derivation-code-no-psk',
        ok2 ? 'HKDF(无 psk) 与向量一致' : '派生结果与向量不一致');
    }
  }
  for (const id of ['v2.enc.frame-seal', 'v2.enc.frame-seal-counter-2']) {
    const v = byId.get(id);
    if (!v) { fail('crypto.' + id, '向量缺失'); continue; }
    const got = seal(v.input.keyHex, v.input.counter, v.input.plaintext);
    const ok = got.n === v.expect.n && got.d === v.expect.d;
    (ok ? pass : fail)('crypto.' + id,
      ok ? 'AES-256-GCM 帧与向量逐字节一致' : '密封帧与向量不一致');
  }
  const fp = byId.get('device-proof.fingerprint');
  const tv = byId.get('device-proof.transcript-verify');
  if (fp && tv) {
    const pub = Buffer.from(fp.input.devicePubB64, 'base64');
    const gotFp = crypto.createHash('sha256').update(pub)
      .digest('hex').slice(0, 32);
    (gotFp === fp.expect.fingerprint ? pass : fail)(
      'crypto.device-proof-fingerprint',
      gotFp === fp.expect.fingerprint ? '指纹=' + gotFp : '指纹不一致');
    const transcript = 'stardock-lan-device-proof/v1|' + tv.input.peerId +
      '|' + tv.input.clientNonceB64 + '|' + tv.input.hostNonceB64;
    const key = crypto.createPublicKey({
      key: { kty: 'EC', crv: 'P-256',
        x: pub.subarray(1, 33).toString('base64url'),
        y: pub.subarray(33, 65).toString('base64url') },
      format: 'jwk',
    });
    const verify = (text) => {
      const vfy = crypto.createVerify('sha256');
      vfy.update(text, 'utf8'); vfy.end();
      return vfy.verify({ key, dsaEncoding: 'der' },
        Buffer.from(tv.input.deviceProofB64, 'base64'));
    };
    const okT = transcript === tv.input.transcript && verify(transcript);
    (okT ? pass : fail)('crypto.device-proof-verify',
      okT ? 'transcript 构造与 ECDSA 验签通过' : 'transcript/验签失败');
    const tampered = transcript.replace(tv.input.peerId, 'peer-vector-2');
    (!verify(tampered) ? pass : fail)('crypto.device-proof-tamper',
      '篡改 peerId 后验签拒绝');
  }
}

/* ---------- 3. 桌面实现实跑对表 ---------- */
const desktopLan = path.join(ROOT, 'desktop', 'lan.js');
if (fs.existsSync(desktopLan)) {
  try {
    const lan = require(desktopLan);
    const missingCaps = SPEC.caps.filter((c) => !lan.CAPS.includes(c));
    (missingCaps.length ? fail : pass)('desktop.caps',
      missingCaps.length ? '缺 cap: ' + missingCaps.join(',')
        : 'CAPS 全集 ' + lan.CAPS.join(','));
    const bad = Object.entries(SPEC.desktopDefaults)
      .filter(([k, v]) => lan.DEFAULTS[k] !== v)
      .map(([k, v]) => k + '=' + lan.DEFAULTS[k] + '≠' + v);
    (bad.length ? fail : pass)('desktop.defaults',
      bad.length ? bad.join('; ') : '参数总表 ' +
        Object.keys(SPEC.desktopDefaults).length + ' 项全对');
    if (lan.MAX_LINE_BYTES !== 262144) {
      fail('desktop.max-line', String(lan.MAX_LINE_BYTES));
    } else pass('desktop.max-line', '262144');
    const tv = byId.get('device-proof.transcript-verify');
    if (tv && lan._internals) {
      const pub = Buffer.from(tv.input.devicePubB64, 'base64');
      const ok = lan._internals.verifyDeviceProof(pub, tv.input.peerId,
        tv.input.clientNonceB64, tv.input.hostNonceB64,
        tv.input.deviceProofB64) === true &&
        lan._internals.deviceFingerprint(pub) ===
          byId.get('device-proof.fingerprint').expect.fingerprint;
      (ok ? pass : fail)('desktop.device-proof-vector',
        ok ? '桌面 _internals 验固定向量通过' : '桌面验签/指纹与向量不一致');
      const fs2 = byId.get('v2.enc.frame-seal-counter-2');
      const frame = lan._internals.encSeal(
        Buffer.from(fs2.input.keyHex, 'hex'), fs2.input.counter,
        Buffer.from(fs2.input.plaintext, 'utf8'));
      (frame.d === fs2.expect.d ? pass : fail)('desktop.enc-seal-vector',
        frame.d === fs2.expect.d ? '桌面 encSeal 与固定向量一致'
          : '桌面 encSeal 与向量不一致');
    }
  } catch (e) {
    fail('desktop.load', String(e.message || e));
  }
} else {
  warn('desktop.load', 'desktop/lan.js 不存在，跳过桌面实跑');
}

/* ---------- 4. 三端静态核对 ---------- */
const PLATFORMS = [
  { name: 'desktop', files: ['desktop/lan.js'] },
  { name: 'android', files: [
    'android/app/src/main/java/com/mystar/htmlshell/LanProtocol.java',
    'android/app/src/main/java/com/mystar/htmlshell/LanManager.java'] },
  { name: 'ios', files: ['ios/HSLAN.m'] },
];
const sources = {};
for (const p of PLATFORMS) {
  sources[p.name] = p.files.map((f) => {
    const fp = path.join(ROOT, f);
    return fs.existsSync(fp) ? fs.readFileSync(fp, 'utf8') : '';
  }).join('\n');
  if (!sources[p.name]) warn('static.' + p.name, '源码缺失，跳过');
}
// 已登记的已知差异（WARN 不阻断；修掉后应从此表移除，见 §13.3）
const KNOWN_WARNS = {
  'static.android.caps.clock':
    'Android/iOS 未宣告 clock cap（可选宣告，ping ts 回显仍必须，§0）',
  'static.ios.caps.clock':
    'Android/iOS 未宣告 clock cap（可选宣告，ping ts 回显仍必须，§0）',
  'static.android.wire.id_in_use':
    'Android 未见 id_in_use 字面量（桌面/iOS 已实现）；规范码已定版，待 Android 对齐',
};
for (const p of PLATFORMS) {
  const src = sources[p.name];
  if (!src) continue;
  for (const cap of SPEC.caps) {
    const id = 'static.' + p.name + '.caps.' + cap;
    if (src.includes('"' + cap + '"') || src.includes("'" + cap + "'") ||
        src.includes('@"' + cap + '"')) {
      pass(id, '宣告 ' + cap);
    } else if (KNOWN_WARNS[id]) warn(id, KNOWN_WARNS[id]);
    else fail(id, '源码未见 cap 字面量 ' + cap);
  }
  for (const code of SPEC.wireRejectCodes) {
    const id = 'static.' + p.name + '.wire.' + code;
    if (src.includes(code)) pass(id, '线缆错误码 ' + code);
    else if (KNOWN_WARNS[id]) warn(id, KNOWN_WARNS[id]);
    else fail(id, '源码未见线缆错误码 ' + code);
  }
  const tid = 'static.' + p.name + '.device-proof-transcript';
  if (src.includes('stardock-lan-device-proof/v1')) {
    pass(tid, 'transcript 前缀一致');
  } else fail(tid, '未见 device-proof transcript 前缀');
  const aid = 'static.' + p.name + '.enc-aad';
  if (src.includes('stardock-lan-v2')) pass(aid, 'enc AAD/info 前缀一致');
  else fail(aid, '未见 stardock-lan-v2');
}
// 关键常量静态抽查（各端命名不同，逐端给模式）
const CONST_CHECKS = [
  ['desktop', /maxChunkAssemblies:\s*4/, 'chunk 并发重组=4/连接'],
  ['android', /CHUNK_MAX_CONCURRENT\s*=\s*4/, 'chunk 并发重组=4/连接'],
  ['ios', /_chunkAssemblies\.count >= 4/, 'chunk 并发重组=4/连接'],
  ['android', /APPROVE_LIMIT\s*=\s*5/, 'approve 限流=5/分钟/来源'],
  ['android', /APPROVE_GLOBAL_LIMIT\s*=\s*60/, 'approve 全局限流=60/分钟'],
  ['ios', /kLANProofTimeout\s*=\s*10\.0/, 'device-proof 超时=10s'],
  ['ios', /kLANMaxSpectators\s*=\s*32/, '观战独立名额=32'],
  ['android', /MAX_SPECTATORS\s*=\s*32/, '观战独立名额=32'],
];
for (const [platform, re, label] of CONST_CHECKS) {
  const id = 'static.' + platform + '.const.' + label;
  if (!sources[platform]) { warn(id, '源码缺失'); continue; }
  if (re.test(sources[platform])) pass(id, label);
  else fail(id, '未匹配 ' + re);
}

/* ---------- 报告 ---------- */
const counts = { PASS: 0, WARN: 0, FAIL: 0 };
for (const r of results) counts[r.level] += 1;
if (asJson) {
  console.log(JSON.stringify({ root: ROOT, counts, results }, null, 2));
} else {
  console.log('星坞 LAN 互通一致性报告（docs/lan-protocol.md §13）');
  console.log('向量: ' + (vectors ? vectors.version : '?') + ' · ' +
    byId.size + ' 条 · 根目录 ' + ROOT);
  for (const r of results) {
    if (r.level !== 'PASS') {
      console.log('  ' + r.level + ' ' + r.id +
        (r.detail ? ' — ' + r.detail : ''));
    }
  }
  console.log('PASS ' + counts.PASS + ' · WARN ' + counts.WARN +
    ' · FAIL ' + counts.FAIL);
  console.log(counts.FAIL
    ? '结论: 不通过（FAIL 须修复或登记为已知差异并说明）'
    : '结论: 通过（WARN 为已登记已知差异；静态核对不等于真机互通）');
}
process.exit(counts.FAIL ? 1 : 0);
