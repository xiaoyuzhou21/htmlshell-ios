// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/**
 * 星坞 StarDock 局域网联机协议 v1 + v2 能力增补（caps 协商，向后兼容）—— Node 实现，零依赖。
 * 协议来源：htmlshell-repo/docs/lan-protocol.md（v1/v1.1）+ LAN v2 共同规范（三端一致）。
 *
 * - 发现：手写 mDNS/DNS-SD（224.0.0.251:5353，服务 _stardock._tcp，TXT v/room/host，
 *   绝不放配对码/秘密）。mDNS 失败不影响手动 IP:端口加入（join 兜底）。
 * - 传输：TCP 长连接，newline-delimited JSON，单行 ≤ 256KB。
 * - 拓扑：星型，主机中继广播/定向，转发时以真实连接 id 覆盖 from。
 * - v2 caps：enc / replay-log / chunk（wire v 仍为 1，靠 caps 交集协商；
 *   无 enc 能力旧端走明文 v1，房主可设 encOnly 拒绝明文）。
 *   enc：hello.enc{suites:["P256-AES256GCM"],eph,nonce,auth} → 房主 enc-hello（同结构）
 *   → 此后全部帧（含 welcome）走 {"t":"enc","n":counter,"d":b64(nonce12||ct+tag)}。
 *   密钥 ECDH P-256 + HKDF-SHA256(ikm=shared||psk, salt=clientNonce||hostNonce,
 *   info="stardock-lan-v2/c2h"|"/h2c")，AES-256-GCM，AAD="stardock-lan-v2"，
 *   nonce=4 零字节||counter 大端 8 字节，counter 自 1 单调递增防重放。
 *   auth=qr：psk=二维码携带的 128-bit 秘密（stardock://join?…&s=<base64url 16B>），
 *   已验证；auth=code：手动 4 位码，加密未验证；auth=none：加密无凭据。
 *   注意 hello 本身仍为明文（code/resumeToken 在 hello 内，与 v1 相同暴露面）。
 * - replay-log：房主为广播/定向消息分配全局单调 seq（自 1），环形日志 500 条/2MB；
 *   成员 hello 带 lastSeq，房主补发缺口（帧带 replay:true），缺口外回 need_snapshot
 *   并触发 sync 钩子；客户端按 seq 去重，message 事件带 seq/replay。
 * - chunk：超单行上限的帧传输层分片 {"t":"chunk","id","idx","total","data"}，
 *   data 为内层帧 JSON UTF-8 字节切片的 base64，接收端重组后按内层帧处理。
 *
 * 用法：
 *   const { createLan } = require('./lan');
 *   const lan = createLan({ deviceName: '我的电脑', deviceId: '<uuid>' });
 *   lan.on('message', ({ data, from, to, seq }) => {});
 *   lan.on('peers', (peers) => {});   // 每项含 enc: 'qr'|'code'|'none'|'plain'|null
 *   lan.on('state', (state) => {});   // 含 encMode/encVerified/encOnly
 *   lan.on('error', ({ reason }) => {});
 *   lan.on('sync', ({ kind, peer }) => {}); // peer-joined/peer-resumed/peer-away/peer-left/reconnected/need-snapshot
 *   const { code, port, secret } = await lan.host('房间名'); // secret 进二维码 s 参数
 *   const rooms = await lan.discover(3000);                  // 浏览房间
 *   await lan.join({ host: '192.168.1.5', port, code });     // 手动码加入（auth=code）
 *   await lan.join({ host, port, code, secret });            // 扫码加入（auth=qr）
 *   lan.broadcast({ hello: 'world' });
 *   lan.send({ secret: 1 }, peerId);                         // 定向（大 snapshot 自动 chunk）
 *   await lan.leave();
 */

const net = require('net');
const dgram = require('dgram');
const os = require('os');
const crypto = require('crypto');
const { EventEmitter } = require('events');

const PROTOCOL_VERSION = 1;
const MAX_LINE_BYTES = 256 * 1024; // 单行上限（不含换行）
const SERVICE_TYPE = '_stardock._tcp.local';
const MDNS_GROUP = '224.0.0.251';
const MDNS_PORT = 5353;

// 参数总表（docs/lan-protocol.md §2，MUST）：三端常量必须与此一致。
const CAPS = ['resume', 'clock', 'sync-hook', 'bye-reason', 'enc', 'replay-log', 'chunk', 'approve', 'roles', 'device-proof']; // v1.1+v2+社交增补（只增不改，旧端忽略未知 cap）
const ROLES = ['player', 'spectator', 'display', 'controller'];
const READONLY_ROLES = ['spectator', 'display'];
function normalizeRole(r) { return ROLES.includes(r) ? r : 'player'; }
function clampSpectatorDelay(ms, opts) {
  const cap = opts && Number.isFinite(opts.maxSpectatorDelayMs)
    ? Math.max(0, opts.maxSpectatorDelayMs) : DEFAULTS.maxSpectatorDelayMs;
  const n = Number(ms);
  return Number.isFinite(n) ? Math.min(cap, Math.max(0, n)) : 0;
}
const ENC_SUITE = 'P256-AES256GCM';
const ENC_INFO = 'stardock-lan-v2'; // HKDF info 前缀 + GCM AAD
const ENC_AUTHS = ['qr', 'code', 'none'];
const DEFAULTS = {
  maxPeers: 16, // 房间成员上限（含主机，含 away 保留席位）
  helloTimeoutMs: 5000, // 连接后首包 hello 绝对时限（滴漏不重置）
  heartbeatMs: 10000, // ping 间隔
  heartbeatTimeoutMs: 30000, // 无任何入站数据判定掉线
  rateLimitFails: 5, // 配对码同来源连续失败阈值
  rateLimitCooldownMs: 30000, // 冷却时长（冷却期内 reject rate_limited）
  maxOversizeLines: 3, // 连续超限行断开阈值
  maxBadJsonLines: 10, // 连续非法 JSON 行断开阈值
  maxMsgsPerSecond: 300, // 单连接应用消息令牌桶速率（条/s，超限丢弃）
  msgBurst: 600, // 令牌桶突发容量
  backpressureBytes: 4 * 1024 * 1024, // 单连接写积压上限，超限断开该成员
  maxConnections: 32, // 主机总连接上限（含未认证）
  maxPendingConnections: 16, // 主机未认证（hello 前）连接上限
  resumeSeatMs: 90000, // resume 席位保留时长（away:true）
  reconnectWindowMs: 120000, // 加入端自动重连总窗口
  reconnectDelaysMs: [1000, 2000, 4000, 8000, 15000], // 退避序列（末值重复）
  sendQueueMax: 100, // 重连期间 send 有界排队上限
  joinTimeoutMs: 5000, // 单次加入/重连尝试时限
  encOnly: false, // 房主仅加密：拒绝无 enc 能力的明文加入（reject enc_required）
  replayLogMaxEntries: 500, // 房主消息环形日志条数上限（v2 replay-log）
  replayLogMaxBytes: 2 * 1024 * 1024, // 环形日志字节上限（按帧 JSON 计）
  chunkFragmentBytes: 96 * 1024, // chunk 每片内层字节数（base64 后约 128KB，加密后仍 <256KB 行限）
  maxChunkedBytes: 8 * 1024 * 1024, // chunk 重组后内层帧上限（snapshot 上限）
  maxChunkTotal: 128, // 单帧分片数上限
  chunkReassemblyTimeoutMs: 30000, // 分片重组未完成清理时限
  maxEncFailures: 3, // 连续 enc 解密失败断开阈值（重放帧只丢弃不断开）
  maxSpectators: 32, // 观战+大屏独立名额（不占 maxPeers 玩家席位）
  allowApprove: false, // 附近一键入房：默认关，房主显式开启（防骚扰）
  approveTimeoutMs: 30000, // 房主批准等待上限
  maxPendingApprovals: 8, // 同时待批准申请上限
  spectatorDelayMs: 0, // 观战延迟（防窥屏报点，模板可设 10–30s）
  maxSpectatorDelayMs: 120000, // 观战延迟硬上限，防超长 timer 囤积帧
  maxDelayedFrames: 1024, // 全房观战延迟 timer 总数上限
  maxDelayedBytes: 16 * 1024 * 1024, // 全房观战延迟帧字节总上限
  maxDelayedFramesPerMember: 256,
  maxDelayedBytesPerMember: 4 * 1024 * 1024,
  chunkGlobalBytes: 32 * 1024 * 1024, // 全连接 chunk 重组字节总预算
  chunkPerConnectionBytes: 16 * 1024 * 1024, // 单连接 chunk 重组字节上限
  maxChunkAssemblies: 4, // 单连接并发重组上限
  approveAttemptsPerMinute: 5, // 单 IP approve 申请上限（含被拒/拉黑/未开启）
  approveGlobalPerMinute: 60, // 全房 approve 申请上限（防多 IP 轮换刷提示）
  deviceProofTimeoutMs: 10000, // device-proof 持有证明等待上限
  qrProofTimeoutMs: 10000, // QR 临时席位证明等待上限
  blockIpMs: 10 * 60 * 1000, // 拉黑时同 IP 临时封禁（0=关；防换 id/换钥匙绕过）
};

/* ---------------- 小工具 ---------------- */

function sanitizeName(name, fallback, maxChars) {
  let s = typeof name === 'string' ? name : '';
  // 去掉控制字符与首尾空白；设备名截断 32、房间名截断 48（展示用，不作身份凭据）
  s = s.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, maxChars || 32);
  return s || (fallback !== undefined ? fallback : '未知设备');
}

/**
 * 清洗房主下发的成员表（与 iOS sanitizedPeers 对齐）：恶意/畸形房主的
 * peers:[null] 等输入绝不能原样存入再在 peers() 里解引用崩主进程。
 * 只留对象条目、id 为非空字符串（截 64）、name 清洗截 32、
 * host/away 严格布尔 true、id 去重、条数上限 maxPeers（默认 16）。
 */
function sanitizePeers(raw, maxPeers) {
  if (!Array.isArray(raw)) return [];
  const cap = Number.isInteger(maxPeers) && maxPeers > 0 ? maxPeers : DEFAULTS.maxPeers;
  const out = [];
  const seen = new Set();
  for (const item of raw) {
    if (!item || typeof item !== 'object' || Array.isArray(item)) continue;
    const id = sanitizeName(item.id, '', 64);
    if (!id || seen.has(id)) continue;
    seen.add(id);
    const entry = {
      id,
      name: sanitizeName(item.name, '未知设备', 32),
      host: item.host === true,
      away: item.away === true,
    };
    // v2 加密状态标识（UI 标注）：qr 已验证 / code 加密未验证 / none 加密无凭据 /
    // plain 明文成员；旧房主不下发则不带字段（UI 按会话 encMode 标注）
    if (['qr', 'code', 'none', 'plain'].includes(item.enc)) {
      entry.enc = item.enc;
      entry.encVerified = item.encVerified === true;
    }
    if (ROLES.includes(item.role)) entry.role = item.role;
    if (['code', 'qr', 'approve', 'trusted', 'resume'].includes(item.trust)) entry.trust = item.trust;
    // proofRequired 是现行名且在场时优先；旧房主同值叫
    // verified/proofBound。恒带字段（含 false），与手机端一致。
    entry.proofRequired = 'proofRequired' in item
      ? item.proofRequired === true
      : (item.proofBound === true || item.verified === true);
    entry.proofBound = entry.proofRequired;
    out.push(entry);
    if (out.length >= cap) break;
  }
  return out;
}

/** 常量时间字符串比较（配对码 / resumeToken），长度不同也走完一遍。 */
function timingSafeEqualStr(a, b) {
  const ba = Buffer.from(String(a == null ? '' : a), 'utf8');
  const bb = Buffer.from(String(b == null ? '' : b), 'utf8');
  const len = Math.max(ba.length, bb.length, 1);
  let diff = ba.length ^ bb.length;
  for (let i = 0; i < len; i++) diff |= (ba[i] || 0) ^ (bb[i] || 0);
  return diff === 0;
}

/**
 * 手动加入私网校验（§2/§8 not_lan）：只允许回环、私网、链路本地与 .local 名字，
 * 拒绝公网地址与普通域名，避免被诱导连公网（与「仅局域网」定位一致）。
 */
function isPrivateLanAddress(host) {
  if (typeof host !== 'string') return false;
  let h = host.trim().toLowerCase().replace(/^\[|\]$/g, '');
  if (!h) return false;
  if (h === 'localhost' || h.endsWith('.local')) return true;
  if (h.startsWith('::ffff:')) h = h.slice(7); // IPv4-mapped IPv6
  const v4 = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (v4) {
    const o = v4.slice(1).map(Number);
    if (o.some((n) => n > 255)) return false;
    if (o[0] === 127 || o[0] === 10) return true; // 回环 / 10/8
    if (o[0] === 172 && o[1] >= 16 && o[1] <= 31) return true; // 172.16/12
    if (o[0] === 192 && o[1] === 168) return true; // 192.168/16
    if (o[0] === 169 && o[1] === 254) return true; // 链路本地
    return false;
  }
  if (h.includes(':')) { // IPv6：回环 / 唯一本地 fc00::/7 / 链路本地 fe80::/10
    if (h === '::1') return true;
    const head = h.split(':')[0];
    const first = parseInt(head || '0', 16);
    if (Number.isNaN(first)) return false;
    if ((first & 0xfe00) === 0xfc00) return true;
    if ((first & 0xffc0) === 0xfe80) return true;
    return false;
  }
  return false; // 普通域名一律拒绝
}

/** 应用消息令牌桶：速率 rate/s、突发 burst；take() 成功才放行。 */
function makeTokenBucket(rate, burst) {
  let tokens = burst;
  let last = Date.now();
  return {
    take() {
      const now = Date.now();
      tokens = Math.min(burst, tokens + ((now - last) / 1000) * rate);
      last = now;
      if (tokens < 1) return false;
      tokens -= 1;
      return true;
    },
  };
}

function shortId(id) {
  const hex = String(id || '').replace(/[^0-9a-fA-F]/g, '');
  return (hex.slice(0, 6) || '000000').toLowerCase();
}

function localIPv4s() {
  const out = [];
  const ifaces = os.networkInterfaces();
  for (const name of Object.keys(ifaces)) {
    for (const addr of ifaces[name] || []) {
      if (addr.family === 'IPv4' && !addr.internal) out.push(addr.address);
    }
  }
  return out;
}

function truncateUtf8(str, maxBytes) {
  let buf = Buffer.from(String(str), 'utf8');
  if (buf.length <= maxBytes) return String(str);
  buf = buf.subarray(0, maxBytes);
  // 避免截断多字节字符产生乱码
  return buf.toString('utf8').replace(/\uFFFD+$/, '');
}

/* ---------------- v2 enc：ECDH + HKDF + AES-256-GCM ---------------- */

/** 生成临时 P-256 密钥对；pub 为未压缩公钥 65B（0x04||X||Y）。 */
function generateEph() {
  const ecdh = crypto.createECDH('prime256v1');
  const pub = ecdh.generateKeys(null, 'uncompressed');
  return { ecdh, pub };
}

/** hello.enc / enc-hello.enc 结构（auth 为加入方式，房主回包回显协商结果）。 */
function encHelloField(ephPub, nonce, auth) {
  return {
    suites: [ENC_SUITE],
    eph: ephPub.toString('base64'),
    nonce: nonce.toString('base64'),
    auth,
  };
}

/**
 * 解析对端 enc 字段。返回 {eph, nonce, auth}；
 * {unsupported:true}=suites 不含本端套件（按无 enc 处理）；
 * {invalid:true}=字段畸形（房主 reject bad_enc，加入端 join 失败，绝不静默降明文）。
 */
function parseEncField(enc) {
  if (!enc || typeof enc !== 'object' || Array.isArray(enc)) return { invalid: true };
  if (!Array.isArray(enc.suites) || !enc.suites.includes(ENC_SUITE)) {
    return { unsupported: true };
  }
  if (!ENC_AUTHS.includes(enc.auth)) return { invalid: true };
  if (typeof enc.eph !== 'string' || typeof enc.nonce !== 'string') return { invalid: true };
  let eph;
  let nonce;
  try {
    eph = Buffer.from(enc.eph, 'base64');
    nonce = Buffer.from(enc.nonce, 'base64');
  } catch (_) {
    return { invalid: true };
  }
  if (eph.length !== 65 || eph[0] !== 0x04 || nonce.length !== 16) return { invalid: true };
  return { eph, nonce, auth: enc.auth };
}

/**
 * 派生双向密钥：HKDF-SHA256(ikm=ECDH shared(32B X 坐标)||psk,
 * salt=clientNonce||hostNonce, info="stardock-lan-v2/c2h"|"/h2c", L=32)。
 * psk 仅 auth=qr 时为二维码 16B 秘密，其余为空。peerPub 不在曲线上时抛错。
 */
function deriveEncKeys(ecdh, peerPub, psk, clientNonce, hostNonce) {
  const shared = ecdh.computeSecret(peerPub);
  const ikm = psk && psk.length ? Buffer.concat([shared, psk]) : shared;
  const salt = Buffer.concat([clientNonce, hostNonce]);
  const derive = (dir) => Buffer.from(
    crypto.hkdfSync('sha256', ikm, salt, ENC_INFO + '/' + dir, 32));
  return { c2h: derive('c2h'), h2c: derive('h2c') };
}

/** counter → GCM nonce：4 零字节 || counter 大端 8 字节（counter 自 1 递增）。 */
function encNonce(counter) {
  const nonce = Buffer.alloc(12);
  nonce.writeBigUInt64BE(BigInt(counter), 4);
  return nonce;
}

/** 密封一帧：{"t":"enc","n":counter,"d":base64(nonce12||ciphertext||tag16)}。 */
function encSeal(key, counter, plaintext) {
  const nonce = encNonce(counter);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, nonce,
    { authTagLength: 16 });
  cipher.setAAD(Buffer.from(ENC_INFO, 'utf8'));
  const body = Buffer.concat([
    cipher.update(plaintext), cipher.final(), cipher.getAuthTag(),
  ]);
  return { t: 'enc', n: counter, d: Buffer.concat([nonce, body]).toString('base64') };
}

/**
 * 解封一帧，成功返回明文字节，失败返回 null（调用方区分重放/解密失败）。
 * nonce 必须等于 encNonce(frame.n)（确定性构造，见协议规范）：
 * 校验它即认证 counter，改号重放帧在解密前被拒。
 */
function encOpen(key, frame) {
  if (!frame || !Number.isSafeInteger(frame.n) || frame.n < 1 ||
      typeof frame.d !== 'string') return null;
  let raw;
  try { raw = Buffer.from(frame.d, 'base64'); } catch (_) { return null; }
  if (raw.length < 12 + 16) return null;
  const nonce = raw.subarray(0, 12);
  if (!nonce.equals(encNonce(frame.n))) return null;
  const tag = raw.subarray(raw.length - 16);
  const ct = raw.subarray(12, raw.length - 16);
  try {
    const decipher = crypto.createDecipheriv('aes-256-gcm', key, nonce,
      { authTagLength: 16 });
    decipher.setAAD(Buffer.from(ENC_INFO, 'utf8'));
    decipher.setAuthTag(tag);
    return Buffer.concat([decipher.update(ct), decipher.final()]);
  } catch (_) {
    return null;
  }
}

/** 一条连接的 enc 会话状态（双向 counter 独立，均自 1 起、严格递增）。 */
function makeEncSession(sendKey, recvKey, auth) {
  return {
    sendKey, recvKey, auth,
    sendCounter: 0, recvCounter: 0,
    verified: false, // qr：对端证明持有秘密后置 true（加入端解开 welcome / 房主收到首个合法 enc 帧）
    failures: 0, // 连续解密失败计数
  };
}

/** 扫码秘密归一化：base64url 字符串或 Buffer → 16B Buffer，否则 null。 */
function normalizeSecret(secret) {
  if (Buffer.isBuffer(secret)) return secret.length === 16 ? secret : null;
  if (typeof secret === 'string' && secret) {
    try {
      const buf = Buffer.from(secret, 'base64url');
      return buf.length === 16 ? buf : null;
    } catch (_) { return null; }
  }
  return null;
}

/* ---------------- 设备身份：device-proof（三端统一语义） ----------------
 * cap "device-proof"：hello 带 devicePub（b64 65B P-256 公钥），房主只回
 * enc-hello 并扣留 welcome/roster/resumeToken/replay，加入端在密封
 * enc-ack 里带 deviceProof = ECDSA-P256-SHA256(DER) 签名，transcript
 * "stardock-lan-device-proof/v1|<peerId>|<clientNonceB64>|<hostNonceB64>"
 * （nonce 为标准 base64）。验过才入席/登记信任/resume 绑席；指纹 =
 * SHA-256(设备公钥) 前 32 hex。自报指纹/公钥本身不构成凭据；无 cap 的
 * 旧端降级配对码/QR/房主手动批准，永不自动信任、信任不登记。
 * deviceKey 仅作本地种子派生私钥
 * （同种子同身份，供宿主持久化种子时跨会话稳定）；未给种子则每 Lan
 * 实例随机生成，重启后需房主重新批准（安全降级，不冒充旧设备）。 */
const P256_ORDER = BigInt('0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551');
function makeDeviceIdentity(deviceKey) {
  const ecdh = crypto.createECDH('prime256v1');
  if (deviceKey != null && String(deviceKey)) {
    const seed = crypto.createHash('sha256')
      .update('stardock-device-key-v1\0' + String(deviceKey)).digest();
    const scalar = (BigInt('0x' + seed.toString('hex')) % (P256_ORDER - 1n)) + 1n;
    ecdh.setPrivateKey(Buffer.from(scalar.toString(16).padStart(64, '0'), 'hex'));
  } else {
    ecdh.generateKeys();
  }
  const pub = ecdh.getPublicKey(null, 'uncompressed');
  return {
    ecdh, pub,
    fingerprint: crypto.createHash('sha256').update(pub).digest('hex').slice(0, 32),
  };
}
function parseDevicePub(value) {
  if (typeof value !== 'string' || value.length > 128) return null;
  let pub;
  try { pub = Buffer.from(value, 'base64'); } catch (_) { return null; }
  if (pub.length !== 65 || pub[0] !== 0x04) return null;
  // 验点在曲线上：用临时 ECDH computeSecret 探活，畸形点直接拒
  try { const probe = crypto.createECDH('prime256v1'); probe.generateKeys(); probe.computeSecret(pub); }
  catch (_) { return null; }
  return pub;
}
function deviceFingerprint(pub) {
  return crypto.createHash('sha256').update(pub).digest('hex').slice(0, 32);
}
function deviceProofTranscript(peerId, clientNonceB64, hostNonceB64) {
  return Buffer.from('stardock-lan-device-proof/v1|' + (peerId || '') + '|' +
    (clientNonceB64 || '') + '|' + (hostNonceB64 || ''), 'utf8');
}
function signDeviceProof(identity, peerId, clientNonceB64, hostNonceB64) {
  const signer = crypto.createSign('sha256');
  signer.update(deviceProofTranscript(peerId, clientNonceB64, hostNonceB64));
  signer.end();
  const key = crypto.createPrivateKey({
    key: { kty: 'EC', crv: 'P-256',
      x: identity.pub.subarray(1, 33).toString('base64url'),
      y: identity.pub.subarray(33, 65).toString('base64url'),
      d: identity.ecdh.getPrivateKey().toString('base64url') },
    format: 'jwk',
  });
  return signer.sign({ key, dsaEncoding: 'der' });
}
function verifyDeviceProof(pub, peerId, clientNonceB64, hostNonceB64, sigB64) {
  if (typeof sigB64 !== 'string' || sigB64.length > 256) return false;
  let sig;
  try { sig = Buffer.from(sigB64, 'base64'); } catch (_) { return false; }
  if (sig.length < 64 || sig.length > 128) return false;
  try {
    const key = crypto.createPublicKey({
      key: { kty: 'EC', crv: 'P-256',
        x: pub.subarray(1, 33).toString('base64url'),
        y: pub.subarray(33, 65).toString('base64url') },
      format: 'jwk',
    });
    const verifier = crypto.createVerify('sha256');
    verifier.update(deviceProofTranscript(peerId, clientNonceB64, hostNonceB64));
    verifier.end();
    return verifier.verify({ key, dsaEncoding: 'der' }, sig);
  } catch (_) { return false; }
}

/* ---------------- v2 chunk：传输层分片重组 ---------------- */

/**
 * 分片重组器（每连接一个）：add(frame) 返回重组完成的内层帧 JSON 字符串，
 * 未完成/畸形返回 null。id 同连接内唯一；重复 idx 忽略；总量/片数有界；
 * 未完成重组超时清理，防恶意对端占内存。
 */
/** 全连接共享的 chunk 字节预算：多连接合谋也不能突破总上限。 */
function makeChunkBudget(limit) {
  return {
    limit: Number.isFinite(limit) && limit > 0 ? limit : DEFAULTS.chunkGlobalBytes,
    used: 0,
    tryAcquire(n) {
      if (this.used + n > this.limit) return false;
      this.used += n;
      return true;
    },
    release(n) { this.used = Math.max(0, this.used - n); },
  };
}

function makeChunkReassembler(opts, budget) {
  const pending = new Map(); // id -> {total, parts:Map, bytes, timer}
  let connBytes = 0;
  const perConnLimit = opts.chunkPerConnectionBytes || DEFAULTS.chunkPerConnectionBytes;
  const maxAssemblies = opts.maxChunkAssemblies || DEFAULTS.maxChunkAssemblies;
  const drop = (id) => {
    const entry = pending.get(id);
    if (!entry) return;
    clearTimeout(entry.timer);
    pending.delete(id);
    connBytes -= entry.bytes;
    if (budget) budget.release(entry.bytes);
  };
  return {
    get pendingBytes() { return connBytes; },
    get pendingCount() { return pending.size; },
    add(frame) {
      if (!frame || typeof frame.id !== 'string' || !frame.id || frame.id.length > 64 ||
          !Number.isInteger(frame.idx) || !Number.isInteger(frame.total) ||
          frame.total < 1 || frame.total > opts.maxChunkTotal ||
          frame.idx < 0 || frame.idx >= frame.total ||
          typeof frame.data !== 'string') return null;
      // 解码前先按 base64 长度封顶，防超大字符串先占内存再被拒
      const maxDataChars = Math.ceil(opts.chunkFragmentBytes / 3) * 4 + 4;
      if (frame.data.length > maxDataChars) return null;
      let part;
      try { part = Buffer.from(frame.data, 'base64'); } catch (_) { return null; }
      if (!part.length || part.length > opts.chunkFragmentBytes) return null;
      let entry = pending.get(frame.id);
      if (!entry) {
        if (pending.size >= maxAssemblies) return null; // 并发重组上限
        entry = { total: frame.total, parts: new Map(), bytes: 0, timer: null };
        entry.timer = setTimeout(() => drop(frame.id), opts.chunkReassemblyTimeoutMs);
        if (entry.timer.unref) entry.timer.unref();
        pending.set(frame.id, entry);
      }
      if (entry.total !== frame.total) { drop(frame.id); return null; }
      if (entry.parts.has(frame.idx)) return null; // 重复分片忽略，不重复计预算
      if (entry.bytes + part.length > opts.maxChunkedBytes ||
          connBytes + part.length > perConnLimit) {
        drop(frame.id); return null;
      }
      if (budget && !budget.tryAcquire(part.length)) { drop(frame.id); return null; }
      entry.bytes += part.length;
      connBytes += part.length;
      entry.parts.set(frame.idx, part);
      if (entry.parts.size < entry.total) return null;
      const ordered = [];
      for (let i = 0; i < entry.total; i++) ordered.push(entry.parts.get(i));
      drop(frame.id); // 释放预算后再拼接（拼接产物本身 ≤maxChunkedBytes）
      return Buffer.concat(ordered).toString('utf8');
    },
    clear() {
      for (const id of [...pending.keys()]) drop(id);
    },
  };
}

/* ---------------- v2 replay-log：房主环形日志 ---------------- */

/**
 * 房主消息日志：seq 全局单调（自 1），条目 {seq, frame, audience:Set<memberId>, bytes}。
 * 环形淘汰：条数 >500 或字节 >2MB 时从最旧淘汰（至少保留最新一条）。
 */
function makeReplayLog(opts) {
  let entries = [];
  let totalBytes = 0;
  let lastSeq = 0;
  return {
    append(frame, audience) {
      lastSeq += 1;
      const entry = {
        seq: lastSeq,
        ts: Date.now(),
        frame: { ...frame, seq: lastSeq },
        audience: new Set(audience),
        bytes: Buffer.byteLength(JSON.stringify(frame), 'utf8'),
      };
      entries.push(entry);
      totalBytes += entry.bytes;
      while (entries.length > 1 &&
             (entries.length > opts.replayLogMaxEntries ||
              totalBytes > opts.replayLogMaxBytes)) {
        totalBytes -= entries.shift().bytes;
      }
      return entry;
    },
    get lastSeq() { return lastSeq; },
    get size() { return entries.length; },
    /** 缺口是否可补：lastSeq 之后条目都在日志内（或本就无缺口）。 */
    canReplay(fromSeq) {
      if (fromSeq >= lastSeq) return fromSeq === lastSeq;
      if (!entries.length) return false;
      return entries[0].seq <= fromSeq + 1;
    },
    /** 取 fromSeq 之后、受众含 memberId 的条目（按 seq 升序）。 */
    since(fromSeq, memberId) {
      return entries.filter((e) => e.seq > fromSeq && e.audience.has(memberId));
    },
    /** 成员被移除/拉黑后抹掉其受众资格：同 id 后来者不得补看其历史。 */
    forget(memberId) {
      for (const e of entries) e.audience.delete(memberId);
    },
    clear() { entries = []; totalBytes = 0; lastSeq = 0; },
  };
}

/* ---------------- mDNS：DNS 报文编解码（手写，零依赖） ---------------- */

const DNS_TYPE = { A: 1, PTR: 12, TXT: 16, AAAA: 28, SRV: 33, ANY: 255 };
const DNS_CLASS_IN = 1;
const CACHE_FLUSH = 0x8000;

function encodeName(name) {
  const parts = [];
  for (const label of String(name).replace(/\.$/, '').split('.')) {
    if (!label) continue;
    const b = Buffer.from(truncateUtf8(label, 63), 'utf8');
    parts.push(Buffer.from([b.length]), b);
  }
  parts.push(Buffer.from([0]));
  return Buffer.concat(parts);
}

function decodeName(buf, offset) {
  const labels = [];
  let pos = offset;
  let next = null; // 压缩指针之后的位置（首个指针处）
  let hops = 0;
  while (pos < buf.length) {
    const len = buf[pos];
    if (len === 0) {
      pos += 1;
      break;
    }
    if ((len & 0xc0) === 0xc0) {
      if (pos + 1 >= buf.length) throw new Error('bad dns pointer');
      const ptr = ((len & 0x3f) << 8) | buf[pos + 1];
      if (next === null) next = pos + 2;
      pos = ptr;
      if (++hops > 20) throw new Error('dns pointer loop');
      continue;
    }
    if (pos + 1 + len > buf.length) throw new Error('bad dns label');
    labels.push(buf.subarray(pos + 1, pos + 1 + len).toString('utf8'));
    pos += 1 + len;
  }
  return { name: labels.join('.'), next: next === null ? pos : next };
}

function encodeTxt(strings) {
  const parts = [];
  for (const s of strings) {
    const b = Buffer.from(truncateUtf8(s, 255), 'utf8');
    parts.push(Buffer.from([b.length]), b);
  }
  if (!parts.length) parts.push(Buffer.from([0]));
  return Buffer.concat(parts);
}

function buildPacket({ id = 0, flags = 0, questions = [], answers = [], additionals = [] }) {
  const header = Buffer.alloc(12);
  header.writeUInt16BE(id, 0);
  header.writeUInt16BE(flags, 2);
  header.writeUInt16BE(questions.length, 4);
  header.writeUInt16BE(answers.length, 6);
  header.writeUInt16BE(0, 8);
  header.writeUInt16BE(additionals.length, 10);
  const parts = [header];
  for (const q of questions) {
    const tail = Buffer.alloc(4);
    tail.writeUInt16BE(q.type, 0);
    tail.writeUInt16BE(q.class == null ? DNS_CLASS_IN : q.class, 2);
    parts.push(encodeName(q.name), tail);
  }
  for (const r of [...answers, ...additionals]) {
    const tail = Buffer.alloc(10);
    tail.writeUInt16BE(r.type, 0);
    tail.writeUInt16BE(r.class == null ? DNS_CLASS_IN : r.class, 2);
    tail.writeUInt32BE(r.ttl >>> 0, 4);
    tail.writeUInt16BE(r.rdata.length, 8);
    parts.push(encodeName(r.name), tail, r.rdata);
  }
  return Buffer.concat(parts);
}

function parseRdata(buf, type, start, len) {
  const end = start + len;
  try {
    if (type === DNS_TYPE.PTR) return { target: decodeName(buf, start).name };
    if (type === DNS_TYPE.SRV && len >= 7) {
      return {
        priority: buf.readUInt16BE(start),
        weight: buf.readUInt16BE(start + 2),
        port: buf.readUInt16BE(start + 4),
        target: decodeName(buf, start + 6).name,
      };
    }
    if (type === DNS_TYPE.TXT) {
      const strings = [];
      let p = start;
      while (p < end) {
        const l = buf[p];
        strings.push(buf.subarray(p + 1, Math.min(end, p + 1 + l)).toString('utf8'));
        p += 1 + l;
      }
      const txt = {};
      for (const s of strings) {
        const i = s.indexOf('=');
        if (i > 0) txt[s.slice(0, i)] = s.slice(i + 1);
        else if (s) txt[s] = '';
      }
      return { strings, txt };
    }
    if (type === DNS_TYPE.A && len === 4) {
      return { address: [buf[start], buf[start + 1], buf[start + 2], buf[start + 3]].join('.') };
    }
    if (type === DNS_TYPE.AAAA && len === 16) {
      const groups = [];
      for (let i = 0; i < 16; i += 2) groups.push(buf.readUInt16BE(start + i).toString(16));
      return { address: groups.join(':') };
    }
  } catch (_) {
    return {};
  }
  return {};
}

function parsePacket(buf) {
  if (!Buffer.isBuffer(buf) || buf.length < 12) throw new Error('short dns packet');
  const flags = buf.readUInt16BE(2);
  const qd = buf.readUInt16BE(4);
  const an = buf.readUInt16BE(6);
  const ns = buf.readUInt16BE(8);
  const ar = buf.readUInt16BE(10);
  let pos = 12;
  const questions = [];
  for (let i = 0; i < qd; i++) {
    const { name, next } = decodeName(buf, pos);
    pos = next;
    questions.push({ name, type: buf.readUInt16BE(pos), class: buf.readUInt16BE(pos + 2) });
    pos += 4;
  }
  const readRecords = (count) => {
    const out = [];
    for (let i = 0; i < count; i++) {
      const { name, next } = decodeName(buf, pos);
      pos = next;
      const type = buf.readUInt16BE(pos);
      const cls = buf.readUInt16BE(pos + 2);
      const ttl = buf.readUInt32BE(pos + 4);
      const rdlen = buf.readUInt16BE(pos + 8);
      pos += 10;
      out.push({ name, type, class: cls & 0x7fff, ttl, ...parseRdata(buf, type, pos, rdlen) });
      pos += rdlen;
    }
    return out;
  };
  const answers = readRecords(an);
  readRecords(ns); // authority 段忽略
  const additionals = readRecords(ar);
  return { id: buf.readUInt16BE(0), flags, isResponse: !!(flags & 0x8000), questions, answers, additionals };
}

/**
 * 在每个本地接口（含回环）上依次发组播包，提高多网卡环境下的到达率。
 * 必须串行：setMulticastInterface 是 socket 级状态，并发 send 会互相覆盖。
 */
function sendMulticast(socket, packet, cb) {
  const ifaces = [...localIPv4s(), '127.0.0.1'];
  let i = 0;
  let lastErr = null;
  const next = () => {
    if (i >= ifaces.length) {
      try { socket.setMulticastInterface(undefined); } catch (_) {}
      if (cb) cb(lastErr);
      return;
    }
    const ip = ifaces[i++];
    try { socket.setMulticastInterface(ip); } catch (_) { /* 接口不支持组播时跳过 */ }
    try {
      socket.send(packet, MDNS_PORT, MDNS_GROUP, (err) => {
        if (err) lastErr = err;
        next();
      });
    } catch (e) {
      lastErr = e;
      next();
    }
  };
  next();
}

function joinMulticast(socket) {
  try { socket.addMembership(MDNS_GROUP); } catch (_) {}
  for (const ip of [...localIPv4s(), '127.0.0.1']) {
    try { socket.addMembership(MDNS_GROUP, ip); } catch (_) {}
  }
  try { socket.setMulticastTTL(255); } catch (_) {}
  try { socket.setMulticastLoopback(true); } catch (_) {}
}

/* ---------------- TCP newline-JSON 行读取 ---------------- */

/**
 * 按行缓冲，容忍任意分片/粘包。
 * - 完整行 >256KB：丢弃该行并计数，连续超限达阈值断开（协议 §3）。
 *   超限行分片到达时先进入「丢弃到换行」模式，避免误断正常连接；
 *   但单行总长超过 2×上限仍无换行（无界增长）则断开，防内存耗尽。
 * onLine(lineString) / onOversize(consecutiveCount, fatal)
 */
function attachLineReader(socket, opts, onLine, onOversize) {
  let buf = Buffer.alloc(0);
  let consecutiveOversize = 0;
  let discarding = false; // 正在丢弃一条超限行，等待其换行
  let discardBytes = 0;
  const noteOversize = () => {
    if (++consecutiveOversize >= opts.maxOversizeLines) {
      onOversize(consecutiveOversize, true);
      socket.destroy();
      return true;
    }
    onOversize(consecutiveOversize, false);
    return false;
  };
  socket.on('data', (chunk) => {
    buf = buf.length ? Buffer.concat([buf, chunk]) : chunk;
    for (;;) {
      const idx = buf.indexOf(0x0a);
      if (discarding) {
        if (idx === -1) {
          discardBytes += buf.length;
          buf = Buffer.alloc(0);
          if (discardBytes > 2 * MAX_LINE_BYTES) {
            onOversize(++consecutiveOversize, true);
            socket.destroy();
          }
          return;
        }
        discardBytes += idx;
        buf = buf.subarray(idx + 1);
        discarding = false;
        discardBytes = 0;
        if (noteOversize()) return;
        continue;
      }
      if (idx === -1) {
        if (buf.length > MAX_LINE_BYTES) {
          discarding = true;
          discardBytes = buf.length;
          buf = Buffer.alloc(0);
          if (discardBytes > 2 * MAX_LINE_BYTES) {
            onOversize(++consecutiveOversize, true);
            socket.destroy();
          }
        }
        return;
      }
      const line = buf.subarray(0, idx);
      buf = buf.subarray(idx + 1);
      if (line.length > MAX_LINE_BYTES) {
        if (noteOversize()) return;
        continue;
      }
      consecutiveOversize = 0;
      const text = line.toString('utf8').replace(/\r$/, '');
      if (text.trim()) {
        // 处理回调抛错（畸形入站触发的任何异常）只断开这一条连接，
        // 绝不冒泡成主进程 uncaughtException 把整个应用带走
        try { onLine(text); } catch (_) { socket.destroy(); return; }
      }
    }
  });
}

function writeLine(socket, obj, backpressureBytes) {
  if (!socket || socket.destroyed || !socket.writable) return false;
  let line;
  try {
    line = JSON.stringify(obj);
  } catch (_) {
    return false;
  }
  if (Buffer.byteLength(line, 'utf8') > MAX_LINE_BYTES) return false;
  // 慢客户端保护：写积压 >4MB 直接断开该成员，避免拖垮房间（§2 MUST）
  const limit = backpressureBytes || DEFAULTS.backpressureBytes;
  if (socket.writableLength > limit) {
    socket.destroy();
    return false;
  }
  socket.write(line + '\n');
  if (socket.writableLength > limit) socket.destroy();
  return true;
}

/* ---------------- Lan 主类 ---------------- */

class Lan extends EventEmitter {
  constructor(options = {}) {
    super();
    this.deviceName = sanitizeName(options.deviceName || os.hostname(), '电脑');
    this.deviceId = String(options.deviceId || crypto.randomUUID());
    this.appVersion = String(options.appVersion || '1.0.1');
    this.platform = String(options.platform || 'desktop');
    this.opts = { ...DEFAULTS };
    for (const k of Object.keys(DEFAULTS)) {
      if (options[k] != null) this.opts[k] = options[k];
    }
    this.role = 'none'; // 'host' | 'peer' | 'none'（reconnecting 时仍为 'peer'）
    this.room = null;
    this._server = null;
    this._port = null;
    this._code = null; // 仅主机持有，绝不进 TXT/日志/广播
    this._members = new Map(); // host 侧：id -> member 席位（不含主机本人，含 away）
    this._failures = new Map(); // host 侧：来源 IP -> {fails, cooldownUntil}
    this._connectionCount = 0; // host 侧：总连接数（含未认证）
    this._pendingCount = 0; // host 侧：hello 前连接数
    this._socket = null; // peer 侧：到主机的连接
    this._peers = []; // peer 侧：主机广播的成员表
    this._lastInboundAt = 0;
    this._heartbeatTimer = null;
    this._mdns = null; // 宣告器 {socket, instance, hostname, timer}
    this._leaving = false;
    this._joining = false;
    this._hosting = false; // host() 在途标志：与 join/leave/再次 host 互斥
    this._hostPromise = null;
    this._leavePromise = null;
    this._reconnecting = false;
    this._joinTarget = null; // peer 侧：{host, port, code}（仅内存，用于重连）
    this._resumeToken = null; // peer 侧：welcome 下发（仅内存）
    this._sendQueue = []; // peer 侧：重连期间排队 [{data, to}]
    this._reconnectTimer = null;
    this._reconnectDeadline = 0;
    this._reconnectAttempt = 0;
    this._attemptSocket = null; // peer 侧：正在尝试的重连 socket
    this._hostByeReason = null;
    // v2
    this._roomSecret = null; // host 侧：二维码 128-bit 秘密（仅内存，关房失效，绝不进 TXT/日志）
    this._encOnly = !!this.opts.encOnly; // host 侧：仅加密拒绝明文
    this._replayLog = makeReplayLog(this.opts); // host 侧：seq 分配 + 环形日志
    this._encSession = null; // peer 侧：与房主的 enc 会话（明文会话为 null）
    this._hostCaps = []; // peer 侧：welcome 协商 caps 交集
    this._lastSeq = 0; // peer 侧：已收最大 seq（去重 + resume 补发基线）
    // 社交增补：角色 / 附近批准 / 观战延迟 / 回放录制
    this._selfRole = 'player';
    this._template = null;
    this._allowApprove = !!this.opts.allowApprove;
    this._spectatorDelayMs = clampSpectatorDelay(this.opts.spectatorDelayMs, this.opts);
    this._pendingApprovals = new Map(); // requestId -> pending
    this._approveAttempts = new Map(); // ip -> [ts]
    this._trustedDevices = new Set(options.trustedDevices || []); // 已证明持有的设备公钥指纹
    // 拉黑名单可含指纹与 'id:<memberId>' 两类（后者防换钥匙后同 id 回房）
    this._blockedDevices = new Set();
    this._blockedIds = new Set();
    for (const entry of options.blockedDevices || []) {
      if (typeof entry !== 'string' || !entry) continue;
      if (entry.startsWith('id:')) this._blockedIds.add(entry.slice(3));
      else this._blockedDevices.add(entry);
    }
    this._blockedIps = new Map(); // ip -> 解封时间（拉黑时临时封禁）
    this._onTrustChange = typeof options.onTrustChange === 'function' ? options.onTrustChange : null;
    this._deviceKey = options.deviceKey || null; // 本地种子（绝不发送）；派生设备身份密钥对
    this._identity = makeDeviceIdentity(this._deviceKey);
    this._allowedRoles = Array.isArray(options.allowedRoles)
      ? ROLES.filter((r) => options.allowedRoles.includes(r)) : null;
    this._defaultRole = ROLES.includes(options.defaultRole) ? options.defaultRole : 'player';
    this._chunkBudget = makeChunkBudget(this.opts.chunkGlobalBytes);
    this._approveGlobalAttempts = [];
    this._provisional = new Set(); // QR 未证明临时席位（不在 _members 内）
    this._delayBytes = 0;
    this._recording = null; // {startedAt, events:[], peers, room, template}
    this._delayTimers = new Set();
  }

  _write(socket, obj) {
    return writeLine(socket, obj, this.opts.backpressureBytes);
  }

  /**
   * 写一帧到连接（v2 统一出口）：ctx={encSession, chunkCap}。
   * 超单行上限且对端协商 chunk 时传输层分片（chunk 帧本身再走 enc 密封）；
   * 无 chunk 能力则返回 false（不静默截断）。
   */
  _writeFrame(socket, obj, ctx) {
    const session = ctx && ctx.encSession;
    const seal = (frameObj) => {
      if (!session) return frameObj;
      session.sendCounter += 1;
      return encSeal(session.sendKey, session.sendCounter,
        Buffer.from(JSON.stringify(frameObj), 'utf8'));
    };
    let json;
    try { json = JSON.stringify(obj); } catch (_) { return false; }
    if (json === undefined) return false;
    const bytes = Buffer.from(json, 'utf8');
    if (bytes.length <= this.opts.maxChunkedBytes) {
      const frame = seal(obj);
      if (Buffer.byteLength(JSON.stringify(frame), 'utf8') <= MAX_LINE_BYTES) {
        return writeLine(socket, frame, this.opts.backpressureBytes);
      }
    }
    if (!ctx || !ctx.chunkCap || bytes.length > this.opts.maxChunkedBytes) return false;
    const total = Math.ceil(bytes.length / this.opts.chunkFragmentBytes);
    if (total > this.opts.maxChunkTotal) return false;
    const id = crypto.randomBytes(8).toString('hex');
    let ok = true;
    for (let idx = 0; idx < total; idx++) {
      const part = bytes.subarray(
        idx * this.opts.chunkFragmentBytes, (idx + 1) * this.opts.chunkFragmentBytes);
      const chunkFrame = {
        t: 'chunk', id, idx, total, data: part.toString('base64'),
      };
      ok = writeLine(socket, seal(chunkFrame), this.opts.backpressureBytes) && ok;
    }
    return ok;
  }

  /** host 侧：写帧给某成员（按其 enc 会话/chunk 能力）。 */
  _writeMember(member, obj) {
    if (!member || !member.socket || member.away) return false;
    return this._writeFrame(member.socket, obj, {
      encSession: member.encSession || null,
      chunkCap: !!(member.caps && member.caps.includes('chunk')),
    });
  }

  /** peer 侧：写帧给房主。 */
  _writeHost(obj) {
    if (!this._socket) return false;
    return this._writeFrame(this._socket, obj, {
      encSession: this._encSession,
      chunkCap: this._hostCaps.includes('chunk'),
    });
  }

  /**
   * 入站帧解包（v2）：enc 解密（counter 严格递增防重放）→ chunk 重组 → 内层帧。
   * conn={encSession, reassembler, onPlaintextDrop}；返回内层帧对象或 null（已丢弃）。
   * enc 会话建立后明文帧一律丢弃（防降级注入）；重放帧丢弃不断开；
   * 连续解密失败达阈值返回 {fatal:true} 由调用方断开。
   */
  _unwrapFrame(msg, conn, trusted) {
    const session = conn.encSession;
    if (msg.t === 'enc') {
      if (!session) return null; // 未协商 enc 却来 enc 帧：丢弃
      if (!Number.isSafeInteger(msg.n) || msg.n <= session.recvCounter) {
        this._emitError('enc_replay');
        return null; // 重放/乱序旧帧：拒绝
      }
      const plain = encOpen(session.recvKey, msg);
      if (!plain) {
        session.failures += 1;
        this._emitError('enc_decrypt_failed');
        // 证明期首帧解不开 = QR 秘密/密钥不符，立即断开让加入端
        // 快速 enc_failed，不等证明超时
        if (conn.proofRequired && !session.verified) {
          return { fatal: true, reason: 'enc_failed' };
        }
        return session.failures >= this.opts.maxEncFailures ? { fatal: true } : null;
      }
      session.failures = 0;
      session.recvCounter = msg.n; // 仅 AEAD 验证成功后推进，防伪造高 counter 锁死
      let inner;
      try { inner = JSON.parse(plain.toString('utf8')); } catch (_) { return null; }
      if (!inner || typeof inner !== 'object' || typeof inner.t !== 'string') return null;
      if (!session.verified && conn.markVerified &&
          (session.auth === 'qr' || conn.proofRequired)) {
        // 首个合法 enc 帧：QR 证明持有秘密；device-proof 还须
        // enc-ack 内 deviceProof 验过（markVerified 返回 false 断开）
        if (conn.markVerified(inner) === false) return { fatal: true };
        session.verified = true;
      }
      return this._unwrapFrame(inner, conn, true); // 解密所得内层帧可信（含 chunk）
    }
    if (session && !trusted && !conn.allowPlaintext) {
      this._emitError('enc_plaintext_rejected');
      return null; // 已加密会话的明文帧：降级注入，丢弃
    }
    if (msg.t === 'chunk') {
      const joined = conn.reassembler.add(msg);
      if (!joined) return null;
      let inner;
      try { inner = JSON.parse(joined); } catch (_) { return null; }
      if (!inner || typeof inner !== 'object' || typeof inner.t !== 'string') return null;
      return inner;
    }
    return msg;
  }

  _emitError(reason, extra) {
    // EventEmitter 的 'error' 无监听者会抛错；这里只在有监听者时派发
    if (this.listenerCount('error') > 0) {
      this.emit('error', { reason, ...(extra || {}) });
    }
  }

  /**
   * JS API 规范形状（§6 契约）：{connected, role, room, selfId, peerCount}
   * 另补 state（idle|joining|hosting|connected|reconnecting）与 reconnecting 布尔。
   * reconnecting 期间 connected 保持 true（会话/席位保留，send 排队），role 仍 peer。
   */
  state() {
    const connected = this.role !== 'none';
    const s = {
      connected,
      role: this.role,
      state: this._reconnecting ? 'reconnecting'
        : this._joining ? 'joining'
        : this._hosting ? 'hosting'
        : this.role === 'host' ? 'hosting'
        : this.role === 'peer' ? 'connected' : 'idle',
      reconnecting: !!this._reconnecting,
      room: connected ? this.room : null,
      selfId: this.deviceId,
      peerCount: connected ? this.peers().length : 0,
      // v2 加密状态（UI 标注）：peer 侧 encMode=qr|code|none|plain；
      // host 侧 encMode=mixed（逐成员看 peers[].enc），encOnly 为房主设置
      encMode: !connected ? null
        : this.role === 'host' ? 'mixed'
        : this._encSession ? this._encSession.auth : 'plain',
      encVerified: !!(this._encSession && this._encSession.verified),
      encOnly: this.role === 'host' ? !!this._encOnly : false,
      selfRole: this.role === 'host' ? 'player' : this._selfRole,
      template: this._template,
      allowApprove: this.role === 'host' ? !!this._allowApprove : false,
      recording: !!this._recording,
    };
    if (this.role === 'host') s.port = this._port;
    return s;
  }

  peers() {
    if (this.role === 'host') {
      const list = [{ id: this.deviceId, name: this.deviceName, host: true, away: false, role: 'player', proofRequired: false, proofBound: false }];
      for (const m of this._members.values()) {
        list.push({
          id: m.id, name: m.name, host: false, away: !!m.away,
          enc: m.encSession ? m.encSession.auth : 'plain',
          encVerified: !!(m.encSession && m.encSession.verified),
          role: m.role || 'player',
          trust: m.trust || 'code',
          proofRequired: !!m.proofBound,
          proofBound: !!m.proofBound,
        });
      }
      return list;
    }
    if (this.role === 'peer') {
      // 入站已清洗，这里再过一遍：_peers 无论被谁写坏都不能让 peers() 抛错
      return sanitizePeers(this._peers, this.opts.maxPeers + this.opts.maxSpectators);
    }
    return [];
  }

  _peerName(id) {
    if (id === this.deviceId) return this.deviceName;
    const p = this.peers().find((x) => x.id === id);
    return p ? p.name : undefined;
  }

  _emitStateAndPeers() {
    this.emit('peers', this.peers());
    this.emit('state', this.state());
  }

  /* ---------- 主机 ---------- */

  /**
   * 建房。返回 { code, port, room, mdns, secret, encOnly }；code 为 4 位配对码
   * （主机 UI 显示），secret 为二维码 128-bit 秘密 base64url（拼 stardock://join?…&s=）。
   * opts: { port=0（系统分配）, bind='0.0.0.0', announce=true, encOnly=false }
   */
  async host(roomName, opts = {}) {
    // 入口同步置 _hosting：await listen/announce 期间 role 仍为 none，
    // 没有这个标志双击建房/建房与加入并发会起两个 server 互相覆盖。
    if (this.role !== 'none' || this._joining || this._hosting) throw new Error('already connected; call leave() first');
    this._hosting = true;
    const p = this._hostImpl(roomName, opts);
    this._hostPromise = p;
    try {
      return await p;
    } finally {
      this._hosting = false;
      if (this._hostPromise === p) this._hostPromise = null;
    }
  }

  async _hostImpl(roomName, opts = {}) {
    if (roomName && typeof roomName === 'object') { // 容忍 host({roomName})
      opts = { ...roomName, ...opts };
      roomName = roomName.roomName || roomName.room;
    }
    this.room = sanitizeName(roomName, '星坞房间', 48) || '星坞房间';
    this._code = String(crypto.randomInt(0, 10000)).padStart(4, '0');
    this._roomSecret = crypto.randomBytes(16); // 二维码秘密，每次建房轮换
    this._encOnly = opts.encOnly !== undefined ? !!opts.encOnly : !!this.opts.encOnly;
    this._template = typeof opts.template === 'string' ? opts.template.slice(0, 32) : null;
    this._allowApprove = opts.allowApprove !== undefined ? !!opts.allowApprove : !!this.opts.allowApprove;
    this._spectatorDelayMs = clampSpectatorDelay(
      opts.spectatorDelayMs !== undefined ? opts.spectatorDelayMs : this.opts.spectatorDelayMs,
      this.opts);
    if (Array.isArray(opts.allowedRoles)) {
      this._allowedRoles = ROLES.filter((r) => opts.allowedRoles.includes(r));
    }
    if (ROLES.includes(opts.defaultRole)) this._defaultRole = opts.defaultRole;
    if (Number.isInteger(opts.maxPeers)) this.opts.maxPeers = opts.maxPeers;
    if (Number.isInteger(opts.resumeSeatMs)) this.opts.resumeSeatMs = opts.resumeSeatMs;
    if (Number.isInteger(opts.blockIpMs)) this.opts.blockIpMs = opts.blockIpMs;
    for (const k of ['qrProofTimeoutMs', 'deviceProofTimeoutMs',
      'approveAttemptsPerMinute', 'approveGlobalPerMinute']) {
      if (Number.isInteger(opts[k]) && opts[k] > 0) this.opts[k] = opts[k];
    }
    this._pendingApprovals.clear();
    this._recording = null;
    this._replayLog.clear();
    this._members.clear();
    this._failures.clear();
    this._leaving = false;

    const server = net.createServer((socket) => this._onHostConnection(socket));
    this._server = server;
    await new Promise((resolve, reject) => {
      const onErr = (e) => { server.off('listening', onOk); reject(e); };
      const onOk = () => { server.off('error', onErr); resolve(); };
      server.once('error', onErr);
      server.once('listening', onOk);
      server.listen(opts.port || 0, opts.bind || '0.0.0.0');
    }).catch((e) => {
      this._server = null;
      this._code = null;
      this._roomSecret = null;
      this.room = null;
      throw e;
    });
    server.on('error', (e) => this._emitError('server_error', { message: e.message }));
    this._port = server.address().port;
    this.role = 'host';

    let mdnsOk = false;
    if (opts.announce !== false) {
      try {
        await this._startAnnounce();
        mdnsOk = true;
      } catch (_) {
        mdnsOk = false; // mDNS 失败不阻塞建房，手动 IP 兜底仍可用
      }
    }
    this._startHeartbeat();
    this._emitStateAndPeers();
    return {
      code: this._code, port: this._port, room: this.room, mdns: mdnsOk,
      secret: this._roomSecret.toString('base64url'), encOnly: this._encOnly,
      template: this._template, allowApprove: this._allowApprove,
    };
  }

  _onHostConnection(socket) {
    // 连接上限（§2 MUST）：总连接 / 未认证连接超限直接断开，防洪水占坑
    if (this._connectionCount >= this.opts.maxConnections ||
        this._pendingCount >= this.opts.maxPendingConnections) {
      socket.destroy();
      return;
    }
    this._connectionCount += 1;
    this._pendingCount += 1;
    let pending = true;
    const settlePending = () => {
      if (pending) { pending = false; this._pendingCount -= 1; }
    };
    socket.setNoDelay(true);
    const remoteIp = socket.remoteAddress || 'unknown';
    let member = null; // 握手成功后赋值（含 QR 未证明临时席位）
    let helloSeen = false; // 一条连接只许一个 hello，防流水线猜码/刷申请
    let badJson = 0;
    const bucket = makeTokenBucket(this.opts.maxMsgsPerSecond, this.opts.msgBurst);
    // v2 每连接解包状态：encSession 握手成功后由 _handleHello 填入；
    // reassembler 共享全房 chunk 预算（见 makeChunkBudget）
    const conn = {
      encSession: null,
      reassembler: makeChunkReassembler(this.opts, this._chunkBudget),
      markVerified: () => this._broadcastPeers(), // qr 验证完成 → 更新成员 enc 标识
      proofRequired: false, // device-proof 未验：首帧须 enc-ack+deviceProof
      approvalPending: false,
    };

    // hello 5s 绝对时限：连接建立即起算，滴漏字节不重置（§2 MUST）
    const helloTimer = setTimeout(() => {
      if (!member) socket.destroy();
    }, this.opts.helloTimeoutMs);
    if (helloTimer.unref) helloTimer.unref();

    const reject = (reason) => {
      clearTimeout(helloTimer);
      settlePending();
      try { socket.end(JSON.stringify({ t: 'reject', reason }) + '\n'); } catch (_) { socket.destroy(); }
    };

    attachLineReader(socket, this.opts,
      (text) => {
        let msg;
        try {
          msg = JSON.parse(text);
        } catch (_) {
          if (++badJson >= this.opts.maxBadJsonLines) socket.destroy(); // 连续 10 行断开
          return;
        }
        badJson = 0;
        if (!msg || typeof msg !== 'object' || typeof msg.t !== 'string') {
          if (!member) socket.destroy();
          return;
        }

        if (!member) {
          // 等待房主批准期间不收任何帧（尤其第二个 hello 刷申请/猜码）
          if (conn.approvalPending) {
            if (msg.t === 'hello') socket.destroy();
            return;
          }
          // 握手前只能是 hello，且只能一个（§5.5 + 防流水线）
          if (msg.t !== 'hello' || helloSeen) { socket.destroy(); return; }
          helloSeen = true;
          const result = this._handleHello(socket, remoteIp, msg, reject, conn,
            settlePending, (m) => { member = m; });
          if (result === 'pending') {
            clearTimeout(helloTimer); // 等待批准/证明（各自超时兜底），pending 名额继续占用防洪水
          } else if (result) {
            member = result;
            clearTimeout(helloTimer); settlePending();
          }
          return;
        }
        if (member.socket !== socket) return; // 已被同 id 新连接替换的旧连接
        if (msg.t === 'hello') { socket.destroy(); return; }

        // v2 解包：enc 解密/防重放、chunk 重组；enc 会话的明文帧丢弃。
        // QR 临时席位在此收到首个合法 enc 帧时由 markVerified 晋升为正式成员，
        // 晋升发生在处理本帧之前，证明帧本身（ping/msg）不丢失。
        const inner = this._unwrapFrame(msg, conn);
        if (!inner) return;
        if (inner.fatal) {
          if (inner.reason) reject(inner.reason);
          else socket.destroy();
          return;
        }
        msg = inner;
        if (member.provisional) return; // 未证明（理论上 enc 帧已晋升）：不处理任何业务帧
        member.lastSeenAt = Date.now();
        switch (msg.t) {
          case 'msg':
            if (!bucket.take()) return; // 300/s 令牌桶（突发 600），超限丢弃不断线
            this._relayFromPeer(member, msg);
            break;
          case 'ping': {
            const pong = { t: 'pong' };
            if (typeof msg.ts === 'number') pong.ts = msg.ts; // ts 回显（时钟/RTT）
            this._writeMember(member, pong);
            break;
          }
          case 'pong':
            break; // lastSeenAt 已更新
          case 'bye':
            member.explicitBye = true; // 主动离开：立即释放席位，不保留 resume
            this._removeMember(member, true, 'left');
            socket.end();
            break;
          default:
            break; // 未知 t 忽略（§5.5）
        }
      },
      () => { /* 超限行已丢弃/断开由 line reader 处理（连续 3 行断开） */ });

    socket.on('close', () => {
      clearTimeout(helloTimer);
      settlePending();
      conn.reassembler.clear();
      this._connectionCount -= 1;
      if (member && member.provisional) {
        this._dropProvisional(member); // 未证明即断开：不留席位、不广播
      } else if (member && !member.replaced && member.socket === socket) {
        if (member.explicitBye) this._removeMember(member, true, 'left');
        else this._memberAway(member); // 意外断开：保留席位 90s（resume-capable 时）
      }
    });
    socket.on('error', () => { /* close 随后触发，统一清理 */ });
  }

  _emitTrustChange() {
    if (!this._onTrustChange) return;
    try {
      this._onTrustChange([...this._trustedDevices],
        [...this._blockedDevices,
          ...[...this._blockedIds].map((id) => 'id:' + id)]);
    } catch (_) {}
  }

  /** 拉黑判定（所有入房路径共用）：指纹 / 旧指纹 / 成员 id / 临时封禁 IP。 */
  _isBlocked({ id, fingerprint, legacyFingerprint, pubFingerprint, remoteIp }) {
    if (id && this._blockedIds.has(id)) return true;
    if (fingerprint && this._blockedDevices.has(fingerprint)) return true;
    if (legacyFingerprint && this._blockedDevices.has(legacyFingerprint)) return true;
    if (pubFingerprint && this._blockedDevices.has(pubFingerprint)) return true;
    if (remoteIp) {
      const until = this._blockedIps.get(remoteIp);
      if (until && until > Date.now()) return true;
      if (until) this._blockedIps.delete(remoteIp);
    }
    return false;
  }

  _noteCodeFailure(remoteIp) {
    const now = Date.now();
    let rec = this._failures.get(remoteIp);
    if (rec && rec.cooldownUntil && rec.cooldownUntil <= now) {
      this._failures.delete(remoteIp); rec = null;
    }
    rec = rec || { fails: 0, cooldownUntil: 0 };
    rec.fails += 1;
    if (rec.fails >= this.opts.rateLimitFails) {
      rec.cooldownUntil = now + this.opts.rateLimitCooldownMs;
      rec.fails = 0;
    }
    // 失败表有界：多 IP 轮换不能撑大内存（淘汰最旧条目）
    if (!this._failures.has(remoteIp) && this._failures.size >= 1024) {
      this._failures.delete(this._failures.keys().next().value);
    }
    this._failures.set(remoteIp, rec);
  }

  /** approve 申请计数：先计数后判定，未开启/拉黑/熟设备同样占额。 */
  _noteApproveAttempt(remoteIp) {
    const now = Date.now();
    const prune = (arr) => arr.filter((t) => now - t < 60000);
    this._approveGlobalAttempts = prune(this._approveGlobalAttempts);
    let attempts = prune(this._approveAttempts.get(remoteIp) || []);
    if (attempts.length >= this.opts.approveAttemptsPerMinute ||
        this._approveGlobalAttempts.length >= this.opts.approveGlobalPerMinute) {
      this._approveAttempts.set(remoteIp, attempts);
      return false;
    }
    attempts.push(now);
    this._approveGlobalAttempts.push(now);
    if (!this._approveAttempts.has(remoteIp) && this._approveAttempts.size >= 1024) {
      this._approveAttempts.delete(this._approveAttempts.keys().next().value);
    }
    this._approveAttempts.set(remoteIp, attempts);
    return true;
  }

  /** 角色裁决：已有席位保原角色（防 resume/重连自选升权）；新席位自选受房主 allowedRoles 约束。 */
  _resolveRole(msg, caps, existing, hostApproved) {
    if (existing && existing.role) return existing.role;
    const wanted = caps.includes('roles') ? normalizeRole(msg.role) : this._defaultRole;
    if (hostApproved) return wanted; // 房主在批准时已看到申请角色
    if (this._allowedRoles && !this._allowedRoles.includes(wanted)) {
      return this._allowedRoles.includes(this._defaultRole)
        ? this._defaultRole : (this._allowedRoles[0] || 'player');
    }
    return wanted;
  }

  /** 校验 hello；成功返回 member 并发 welcome+广播 peers，失败发 reject 返回 null。 */
  _handleHello(socket, remoteIp, msg, reject, conn, settlePending, onAdmit) {
    if (msg.v !== undefined && msg.v !== PROTOCOL_VERSION) { reject('bad_version'); return null; }
    // hello.id 校验：拒空 / >64 / 等于房主 id / 控制字符（防冒充房主与路由歧义）
    if (msg.v === undefined || typeof msg.id !== 'string' || !msg.id.trim() ||
        msg.id.length > 64 || msg.id === this.deviceId ||
        /[\u0000-\u001f\u007f]/.test(msg.id)) {
      reject('bad_hello');
      return null;
    }
    const caps = Array.isArray(msg.caps)
      ? CAPS.filter((c) => msg.caps.includes(c)) : [];
    // v2 enc 协商：caps 含 enc 且 hello.enc 合法才加密；畸形 enc 直接拒（不降明文）；
    // suites 不支持/无 enc 能力 = 明文旧端，encOnly 房主拒绝（enc_required）
    let encOffer = null;
    if (msg.enc !== undefined && caps.includes('enc')) {
      const parsed = parseEncField(msg.enc);
      if (parsed.invalid) { reject('bad_enc'); return null; }
      if (!parsed.unsupported) encOffer = parsed;
    }
    if (!encOffer && this._encOnly) { reject('enc_required'); return null; }
    const existing = this._members.get(msg.id);
    const now = Date.now();

    // 设备身份（device-proof 统一语义）：cap+devicePub 才算 proofBound，
    // 指纹为公钥指纹且入席前须在 enc-ack 证明持有；无 cap 的旧端即使
    // 带 devicePub 也按 legacy 自报指纹处理（仅拉黑匹配，永不信任）。
    // 畸形公钥直接拒，不留模糊身份。
    let devicePub = null;
    if (msg.devicePub !== undefined) {
      devicePub = parseDevicePub(msg.devicePub);
      if (!devicePub) { reject('bad_hello'); return null; }
    }
    const proofBound = !!(devicePub && caps.includes('device-proof'));
    if (proofBound && !encOffer) { reject('enc_required'); return null; }
    const pubFingerprint = devicePub ? deviceFingerprint(devicePub) : null;
    const legacyFingerprint = crypto.createHash('sha256')
      .update(String(typeof msg.deviceKey === 'string' && msg.deviceKey ? msg.deviceKey : msg.id))
      .digest('hex').slice(0, 32);
    const fingerprint = proofBound ? pubFingerprint : legacyFingerprint;
    if (!proofBound) devicePub = null;

    // 拉黑全路径生效：code/qr/resume/approve/trusted 无一例外
    if (this._isBlocked({ id: msg.id, fingerprint, legacyFingerprint,
        pubFingerprint, remoteIp })) {
      reject('blocked'); return null;
    }

    // resume 免码恢复：仅 away 保留席位 + token 匹配 + 未过期。
    // 在线成员不许被 resume 顶替；在线重连须走配对码/批准等正常认证。
    let resumed = false;
    if (existing && existing.away && typeof msg.resumeToken === 'string' &&
        msg.resumeToken && existing.resumeToken &&
        timingSafeEqualStr(msg.resumeToken, existing.resumeToken) &&
        now <= (existing.resumeExpiresAt ||
          (existing.awaySince || 0) + this.opts.resumeSeatMs) &&
        // 席位绑了已证明设备时，token 单独不够：须同设备 device-proof
        (!existing.proofBound ||
          (proofBound && fingerprint === existing.fingerprint))) {
      resumed = true;
    }
    if (resumed) {
      return this._admitMember(socket, msg, reject, conn, {
        caps, encOffer, existing, resumed, trust: 'resume',
        fingerprint, legacyFingerprint, devicePub, proofBound, remoteIp,
      });
    }

    // 配对码冷却期内一律 rate_limited：approve/trusted 不豁免（防绕冷却刷申请）
    const coolRec = this._failures.get(remoteIp);
    if (coolRec && coolRec.cooldownUntil > now) {
      reject('rate_limited'); return null;
    }

    const hasCode = typeof msg.code === 'string' && msg.code.length > 0;
    if (msg.code !== undefined && typeof msg.code !== 'string') {
      reject('bad_hello'); return null;
    }
    if (hasCode) {
      // 带了码就验码：错码计失败并拒绝，approve 标志不能把猜码变成
      // 不计失败的 oracle（正确入房/错误走批准的差异即泄露结果）。
      if (!timingSafeEqualStr(msg.code, this._code)) {
        this._noteCodeFailure(remoteIp);
        reject('bad_code');
        return null;
      }
      this._failures.delete(remoteIp);
      const trust = encOffer && encOffer.auth === 'qr' ? 'qr' : 'code';
      return this._admitMember(socket, msg, reject, conn, {
        caps, encOffer, existing, resumed: false, trust,
        fingerprint, legacyFingerprint, devicePub, proofBound, remoteIp,
      });
    }

    if (!(msg.approve === true && caps.includes('approve'))) {
      this._noteCodeFailure(remoteIp);
      reject('bad_code');
      return null;
    }

    // 附近一键入房：无码申请。先占申请配额，再判开启/信任/待批上限。
    if (!this._noteApproveAttempt(remoteIp)) { reject('rate_limited'); return null; }
    if (!this._allowApprove) { reject('approve_disabled'); return null; }
    if (existing && !existing.away) { reject('id_in_use'); return null; }

    // 熟设备免码：指纹命中只是候选，入席仍扣留到 enc-ack
    // deviceProof 验过；无 cap 旧端降级房主批准，不按自报指纹放行。
    if (proofBound && this._trustedDevices.has(fingerprint)) {
      const member = this._admitMember(socket, msg, reject, conn, {
        caps, encOffer, existing: this._members.get(msg.id),
        resumed: false, trust: 'trusted',
        fingerprint, legacyFingerprint, devicePub, proofBound, remoteIp,
      });
      if (member && onAdmit) onAdmit(member);
      return member;
    }

    if (this._pendingApprovals.size >= this.opts.maxPendingApprovals) {
      reject('rate_limited'); return null;
    }
    // 同 id 已有待批申请：新申请拒绝，不顶掉先到者（防冒充 id 踢掉真申请）
    for (const pend of this._pendingApprovals.values()) {
      if (pend.msg.id === msg.id) { reject('approval_pending'); return null; }
    }
    const requestId = crypto.randomBytes(8).toString('hex');
    const pend = {
      requestId, socket, remoteIp, msg, caps, encOffer, existing,
      fingerprint, legacyFingerprint, devicePub, proofBound, reject, conn,
      settlePending, onAdmit,
      name: sanitizeName(msg.name, '未知设备'),
      role: this._resolveRole(msg, caps, existing, true),
      timer: null,
    };
    pend.timer = setTimeout(() => {
      if (this._pendingApprovals.delete(requestId)) {
        conn.approvalPending = false;
        reject('approval_timeout'); settlePending();
      }
    }, this.opts.approveTimeoutMs);
    if (pend.timer.unref) pend.timer.unref();
    this._pendingApprovals.set(requestId, pend);
    conn.approvalPending = true;
    this._write(socket, { t: 'pending', reason: 'awaiting_approval' });
    this.emit('join-request', {
      requestId, id: msg.id, name: pend.name, role: pend.role, fingerprint,
      proofBound, proofRequired: proofBound,
    });
    socket.once('close', () => {
      if (this._pendingApprovals.delete(requestId)) {
        clearTimeout(pend.timer);
        conn.approvalPending = false;
        settlePending();
      }
    });
    return 'pending';
  }

  /**
   * 房主批准附近申请。trust=true 且申请 proofBound 时，信任登记
   * 延后到 enc-ack deviceProof 验过（晋升时）才落盘；无 cap 旧端
   * 可入席但不登记信任（下次仍需批准）。
   */
  approveJoin(requestId, opts = {}) {
    const pend = this._pendingApprovals.get(requestId);
    if (!pend || this.role !== 'host') return false;
    this._pendingApprovals.delete(requestId);
    clearTimeout(pend.timer);
    pend.conn.approvalPending = false;
    if (!this._allowApprove) { pend.reject('approve_disabled'); pend.settlePending(); return false; }
    if (this._isBlocked({ id: pend.msg.id, fingerprint: pend.fingerprint,
        legacyFingerprint: pend.legacyFingerprint, remoteIp: pend.remoteIp })) {
      pend.reject('blocked'); pend.settlePending(); return false;
    }
    const existing = this._members.get(pend.msg.id);
    if (existing && !existing.away) {
      pend.reject('id_in_use'); pend.settlePending(); return false;
    }
    const member = this._admitMember(pend.socket, pend.msg, pend.reject, pend.conn, {
      caps: pend.caps, encOffer: pend.encOffer, existing,
      resumed: false, trust: 'approve', fingerprint: pend.fingerprint,
      legacyFingerprint: pend.legacyFingerprint, devicePub: pend.devicePub,
      proofBound: pend.proofBound,
      registerTrust: opts.trust !== false && !!pend.proofBound,
      remoteIp: pend.remoteIp, hostApproved: true,
    });
    pend.settlePending();
    if (member && pend.onAdmit) pend.onAdmit(member);
    return !!member;
  }

  denyJoin(requestId) {
    const pend = this._pendingApprovals.get(requestId);
    if (!pend) return false;
    this._pendingApprovals.delete(requestId);
    clearTimeout(pend.timer);
    pend.conn.approvalPending = false;
    pend.reject('approval_denied');
    pend.settlePending();
    return true;
  }

  /**
   * 拉黑设备：指纹 + 同指纹成员/申请的 id 一并封禁，并临时封禁其 IP，
   * 换 id、换钥匙、改走配对码/resume 都不能绕过（IP 封禁到期自动解除）。
   */
  blockDevice(fingerprint) {
    if (!fingerprint || typeof fingerprint !== 'string') return false;
    this._blockedDevices.add(fingerprint);
    this._trustedDevices.delete(fingerprint);
    const blockIp = (ip) => {
      if (ip && this.opts.blockIpMs > 0) {
        this._blockedIps.set(ip, Date.now() + this.opts.blockIpMs);
      }
    };
    for (const [rid, pend] of [...this._pendingApprovals]) {
      if (pend.fingerprint === fingerprint ||
          pend.legacyFingerprint === fingerprint) {
        this._blockedIds.add(pend.msg.id);
        blockIp(pend.remoteIp);
        this.denyJoin(rid);
      }
    }
    for (const m of [...this._provisional]) {
      if (m.fingerprint === fingerprint || m.legacyFingerprint === fingerprint) {
        this._blockedIds.add(m.id);
        blockIp(m.remoteIp);
        this._dropProvisional(m);
        try { m.socket.destroy(); } catch (_) {}
      }
    }
    for (const m of [...this._members.values()]) {
      if (m.fingerprint === fingerprint || m.legacyFingerprint === fingerprint) {
        this._blockedIds.add(m.id);
        blockIp(m.remoteIp);
        if (m.socket && !m.away) {
          this._writeMember(m, { t: 'bye', reason: 'blocked' });
          m.socket.end();
        }
        this._removeMember(m, true, 'blocked');
      }
    }
    this._emitTrustChange();
    return true;
  }

  pendingApprovals() {
    return [...this._pendingApprovals.values()].map((p) => ({
      requestId: p.requestId, id: p.msg.id, name: p.name, role: p.role, fingerprint: p.fingerprint, proofBound: !!p.proofBound,
    }));
  }

  _quotaFull(role, excludeId) {
    let players = 1; let spectators = 0;
    const count = (m) => {
      if (m.id === excludeId) return;
      if (READONLY_ROLES.includes(m.role || 'player')) spectators += 1;
      else players += 1;
    };
    for (const m of this._members.values()) count(m);
    for (const m of this._provisional) count(m); // 临时席位预占名额
    return READONLY_ROLES.includes(role)
      ? spectators >= this.opts.maxSpectators
      : players >= this.opts.maxPeers;
  }

  _clearDelayQueue(member) {
    if (!member || !member.delayTimers) return;
    for (const rec of member.delayTimers) {
      clearTimeout(rec.timer);
      this._delayTimers.delete(rec.timer);
      this._delayBytes -= rec.bytes;
    }
    member.delayTimers.clear();
    member.delayBytes = 0;
    if (this._delayBytes < 0) this._delayBytes = 0;
  }

  _dropProvisional(member) {
    if (!member || !this._provisional.has(member)) return;
    this._provisional.delete(member);
    if (member.proofTimer) { clearTimeout(member.proofTimer); member.proofTimer = null; }
    member.provisional = false;
  }

  /**
   * QR 证明完成：临时席位晋升正式成员。此刻才替换同 id 旧连接、
   * 广播 peers、触发 sync 与 replay 补发——证明前不接纳、不顶替。
   */
  _promoteProvisional(member) {
    if (!this._provisional.has(member)) return false;
    const ctx = member._admitCtx || {};
    this._dropProvisional(member);
    if (this._isBlocked({ id: member.id, fingerprint: member.fingerprint,
        legacyFingerprint: member.legacyFingerprint, remoteIp: member.remoteIp })) {
      try { member.socket.destroy(); } catch (_) {}
      return false;
    }
    const existing = this._members.get(member.id);
    if (!existing && this._quotaFull(member.role, member.id)) {
      this._writeMember(member, { t: 'bye', reason: 'room_full' });
      try { member.socket.end(); } catch (_) {}
      return false;
    }
    if (existing && existing !== member) {
      // 角色以已有席位为准（防借重连自选升权）；旧连接通知 replaced
      member.role = existing.role || member.role;
      this._clearDelayQueue(existing);
      if (existing.awayTimer) clearTimeout(existing.awayTimer);
      if (existing.socket && existing.socket !== member.socket &&
          !existing.socket.destroyed) {
        const old = existing.socket;
        this._writeMember(existing, { t: 'bye', reason: 'replaced' });
        try { old.end(); } catch (_) {}
        setTimeout(() => { try { old.destroy(); } catch (_) {} }, 200).unref();
      }
    }
    this._members.set(member.id, member);
    if (ctx.registerTrust && member.proofBound) {
      this._trustedDevices.add(member.fingerprint);
      this._emitTrustChange();
    }
    if (ctx.withholdWelcome) this._sendWelcome(member, ctx);
    this._finishAdmission(member, ctx);
    return true;
  }

  /** 正式入席后的收尾：replay 补发（仅 resume）、广播、sync 钩子。 */
  _finishAdmission(member, { msg, caps, resumed }) {
    let needSnapshot = false;
    if (caps.includes('replay-log') && Number.isSafeInteger(msg.lastSeq) &&
        msg.lastSeq >= 0) {
      if (resumed && this._replayLog.canReplay(msg.lastSeq)) {
        for (const entry of this._replayLog.since(msg.lastSeq, member.id)) {
          // 补发同样走观战延迟，不许借重连绕过延迟看实时局势
          this._deliverMember(member, { ...entry.frame, replay: true });
        }
      } else {
        // 非 resume 不补历史（冒充 id 也看不到其受众消息）；只对齐 seq 基线
        needSnapshot = !!resumed;
        this._writeMember(member, { t: 'need_snapshot', seq: this._replayLog.lastSeq });
      }
    }
    this._broadcastPeers();
    this.emit('sync', {
      kind: resumed ? 'peer-resumed' : 'peer-joined',
      peer: { id: member.id, name: member.name, host: false, away: false, role: member.role },
      peers: this.peers(),
    });
    if (needSnapshot) {
      this.emit('sync', {
        kind: 'need-snapshot',
        peer: { id: member.id, name: member.name, host: false, away: false, role: member.role },
        peers: this.peers(),
      });
    }
  }

  /** welcome 帧（proofBound 扣留到证明验过后由晋升路径发送）。 */
  _sendWelcome(member, ctx) {
    const { caps, resumed } = ctx;
    const peerList = this.peers();
    if (member.provisional && !peerList.some((x) => x.id === member.id)) {
      peerList.push({
        id: member.id, name: member.name, host: false, away: false,
        enc: member.encSession ? member.encSession.auth : 'plain',
        encVerified: false, role: member.role, trust: member.trust,
        proofRequired: !!member.proofBound,
        proofBound: !!member.proofBound,
      });
    }
    const welcome = {
      t: 'welcome',
      v: PROTOCOL_VERSION,
      id: member.id,
      room: this.room,
      peers: peerList,
      host: { id: this.deviceId, name: this.deviceName },
      caps,
      role: member.role,
      trust: member.trust,
      template: this._template,
    };
    if (member.resumeToken) welcome.resumeToken = member.resumeToken;
    if (resumed) welcome.resumed = true;
    if (member.encSession) {
      welcome.enc = { suite: ENC_SUITE, auth: member.encSession.auth };
    }
    if (caps.includes('replay-log')) welcome.seq = this._replayLog.lastSeq;
    this._writeMember(member, welcome);
  }

  /** 认证通过后的入席：配额、席位替换、enc、welcome、补发。
   *  QR 未证明与 device-proof 未验都只给临时席位：不进成员表、
   *  不替换旧连接、不广播、不补发；device-proof 另扣留 welcome
   *  （roster/resumeToken/seq/trust 标签）到 enc-ack 证明验过。
   *  QR 旧端 welcome 仍以二维码秘密密封下发，首个 enc 帧晋升。 */
  _admitMember(socket, msg, reject, conn, ctx) {
    const { caps, encOffer, existing, resumed, trust, fingerprint,
      legacyFingerprint, devicePub, proofBound, registerTrust,
      remoteIp, hostApproved } = ctx;
    const now = Date.now();
    if (this._isBlocked({ id: msg.id, fingerprint, legacyFingerprint, remoteIp })) {
      reject('blocked'); return null;
    }
    const role = this._resolveRole(msg, caps, existing, hostApproved);
    if (!existing && this._quotaFull(role, msg.id)) {
      reject('room_full'); return null;
    }
    const provisional = !!((encOffer && encOffer.auth === 'qr') || proofBound);
    let member;
    if (existing && !provisional) {
      member = existing;
      if (member.awayTimer) { clearTimeout(member.awayTimer); member.awayTimer = null; }
      this._clearDelayQueue(member);
      if (member.socket && member.socket !== socket && !member.socket.destroyed) {
        const old = member.socket;
        this._writeMember(member, { t: 'bye', reason: 'replaced' });
        try { old.end(); } catch (_) {}
        setTimeout(() => { try { old.destroy(); } catch (_) {} }, 200).unref();
      }
      member.socket = socket;
      member.name = sanitizeName(msg.name, member.name || '未知设备');
      member.away = false;
      member.awaySince = 0;
      member.resumeExpiresAt = 0;
      member.explicitBye = false;
      member.replaced = false;
      member.lastSeenAt = now;
      member.caps = caps;
      member.role = role;
      member.trust = trust;
      member.fingerprint = fingerprint;
      member.legacyFingerprint = legacyFingerprint;
      member.devicePub = devicePub || null;
      member.proofBound = !!proofBound;
      member.remoteIp = remoteIp;
      member.encSession = null; // 新连接重新协商（下方按 encOffer 重建）
    } else {
      member = {
        id: msg.id,
        name: sanitizeName(msg.name, '未知设备'),
        socket,
        lastSeenAt: now,
        replaced: false,
        away: false,
        awaySince: 0,
        awayTimer: null,
        resumeExpiresAt: 0,
        explicitBye: false,
        caps,
        resumeToken: null,
        encSession: null,
        role,
        trust,
        fingerprint,
        legacyFingerprint,
        devicePub: devicePub || null,
        proofBound: !!proofBound,
        remoteIp,
        provisional,
        proofTimer: null,
        delayTimers: new Set(),
        delayBytes: 0,
        _admitCtx: null,
      };
      if (!provisional) this._members.set(member.id, member);
    }
    if (!member.delayTimers) { member.delayTimers = new Set(); member.delayBytes = 0; }
    // resumeToken 仅在协商到 resume cap 时下发；每次 welcome 轮换。
    // 临时席位 token 晋升前不进正式席位，welcome 扣留时更不外泄。
    member.resumeToken = caps.includes('resume')
      ? crypto.randomBytes(24).toString('base64url') : null;
    let hostNonceB64 = null;
    if (encOffer) {
      try {
        const hostEph = generateEph();
        const hostNonce = crypto.randomBytes(16);
        hostNonceB64 = hostNonce.toString('base64');
        const keys = deriveEncKeys(hostEph.ecdh, encOffer.eph,
          encOffer.auth === 'qr' ? this._roomSecret : null,
          encOffer.nonce, hostNonce);
        member.encSession = makeEncSession(keys.h2c, keys.c2h, encOffer.auth);
        conn.encSession = member.encSession;
        this._write(socket, {
          t: 'enc-hello',
          caps: CAPS.slice(),
          enc: encHelloField(hostEph.pub, hostNonce, encOffer.auth),
        });
      } catch (_) {
        if (this._members.get(member.id) === member) this._members.delete(member.id);
        reject('bad_enc');
        return null;
      }
    }
    const admitCtx = { msg, caps, resumed,
      registerTrust: !!registerTrust, withholdWelcome: !!proofBound };
    if (provisional) {
      member._admitCtx = admitCtx;
      this._provisional.add(member);
      conn.proofRequired = !!proofBound;
      const clientNonceB64 = encOffer ? encOffer.nonce.toString('base64') : '';
      conn.markVerified = (inner) => {
        if (proofBound) {
          if (!inner || inner.t !== 'enc-ack' ||
              !verifyDeviceProof(devicePub, msg.id, clientNonceB64,
                hostNonceB64, inner.deviceProof)) {
            return false; // 冒充/无证明：断开，绝不入席
          }
        }
        return this._promoteProvisional(member);
      };
      if (!proofBound) this._sendWelcome(member, admitCtx); // QR 旧端
      member.proofTimer = setTimeout(() => {
        if (this._provisional.has(member)) {
          this._dropProvisional(member);
          try { socket.destroy(); } catch (_) {}
        }
      }, proofBound ? this.opts.deviceProofTimeoutMs
        : this.opts.qrProofTimeoutMs);
      if (member.proofTimer.unref) member.proofTimer.unref();
      return member;
    }
    this._sendWelcome(member, admitCtx);
    this._finishAdmission(member, admitCtx);
    return member;
  }

  /**
   * 写应用消息帧给成员；观战/大屏延迟投递（peers/welcome 不延迟，
   * replay 补发同样延迟）。延迟队列全房与单成员双重有界：超限丢帧
   * 并报 spectator_delay_overflow，timer 不无界囤积。
   */
  _deliverMember(member, frame) {
    if (READONLY_ROLES.includes(member.role) && this._spectatorDelayMs > 0) {
      let bytes = 0;
      try { bytes = Buffer.byteLength(JSON.stringify(frame), 'utf8'); }
      catch (_) { return false; }
      if (!member.delayTimers) { member.delayTimers = new Set(); member.delayBytes = 0; }
      if (this._delayTimers.size >= this.opts.maxDelayedFrames ||
          this._delayBytes + bytes > this.opts.maxDelayedBytes ||
          member.delayTimers.size >= this.opts.maxDelayedFramesPerMember ||
          member.delayBytes + bytes > this.opts.maxDelayedBytesPerMember) {
        this._emitError('spectator_delay_overflow', { to: member.id });
        return false;
      }
      const rec = { timer: null, bytes };
      rec.timer = setTimeout(() => {
        member.delayTimers.delete(rec);
        member.delayBytes -= bytes;
        this._delayTimers.delete(rec.timer);
        this._delayBytes -= bytes;
        if (this._members.get(member.id) === member && !member.away) {
          this._writeMember(member, frame);
        }
      }, this._spectatorDelayMs);
      if (rec.timer.unref) rec.timer.unref();
      member.delayTimers.add(rec);
      member.delayBytes += bytes;
      this._delayTimers.add(rec.timer);
      this._delayBytes += bytes;
      return true;
    }
    return this._writeMember(member, frame);
  }

  _recordEvent(from, to, data, seq) {
    if (!this._recording) return;
    if (this._recording.events.length >= 100000) return;
    let copy;
    try { copy = JSON.parse(JSON.stringify(data === undefined ? null : data)); } catch (_) { return; }
    this._recording.events.push({ ts: Date.now(), from, ...(to ? { to } : {}), seq, data: copy });
  }

  /** 房主显式开启录制（全员可见：广播 recording 状态帧由页面展示标识）。 */
  startRecording() {
    if (this.role !== 'host' || this._recording) return false;
    this._recording = {
      startedAt: Date.now(), room: this.room, template: this._template,
      host: { id: this.deviceId, name: this.deviceName },
      peers: this.peers(), events: [],
    };
    this.broadcast({ kind: 'stardock-recording', recording: true });
    this._emitStateAndPeers();
    return true;
  }

  stopRecording() {
    if (!this._recording) return null;
    const rec = this._recording;
    this._recording = null;
    if (this.role === 'host') this.broadcast({ kind: 'stardock-recording', recording: false });
    this._emitStateAndPeers();
    return rec;
  }

  /** 导出 .stardock-replay NDJSON 文本（消息流回放，非录像）。 */
  exportReplay(rec) {
    const r = rec || this._recording;
    if (!r) return null;
    return require('./lan-social').encodeReplay(r);
  }

  /** 房主调整成员角色（观战/大屏/手柄/玩家），广播 peers 并通知本人。 */
  setRole(peerId, role) {
    if (this.role !== 'host' || !ROLES.includes(role)) return false;
    const m = this._members.get(peerId);
    if (!m) return false;
    this._clearDelayQueue(m); // 角色变更后旧延迟帧作废，防乱序/绕延迟
    m.role = role;
    this._writeMember(m, { t: 'role', role });
    this._broadcastPeers();
    return true;
  }

  /** 房主开关附近批准入房（默认关）。 */
  setAllowApprove(on) {
    this._allowApprove = !!on;
    if (!on) for (const rid of [...this._pendingApprovals.keys()]) this.denyJoin(rid);
    this._emitStateAndPeers();
    return this._allowApprove;
  }

  _relayFromPeer(sender, msg) {
    // 角色强制在原生层：观战/大屏只读，发送直接拒绝（不靠 UI 隐藏）
    if (READONLY_ROLES.includes(sender.role || 'player')) {
      this._writeMember(sender, { t: 'error', reason: 'role_readonly' });
      this._emitError('role_readonly', { from: sender.id });
      return;
    }
    const data = msg.data === undefined ? null : msg.data;
    const to = typeof msg.to === 'string' ? msg.to : undefined;
    // from/fromName 一律以连接真实身份覆盖，防伪造（§5.1）
    const base = { t: 'msg', data, from: sender.id, fromName: sender.name };
    if (to !== undefined) base.to = to;
    // v2 replay-log：全局单调 seq + 受众入环形日志（away 席位也在受众内，
    // 恢复时按 lastSeq 补发；定向给房主/不存在目标受众为空，seq 照常消耗）
    let audience;
    if (to === undefined) {
      audience = [...this._members.keys()].filter((id) => id !== sender.id);
    } else if (to === sender.id) {
      audience = [sender.id];
    } else if (to !== this.deviceId && this._members.has(to)) {
      audience = [to];
    } else {
      audience = [];
    }
    const entry = this._replayLog.append(base, audience);
    const frame = entry.frame;
    this._recordEvent(sender.id, to, data, entry.seq);
    if (to === undefined) {
      this.emit('message', { data, from: sender.id, fromName: sender.name, seq: entry.seq });
      for (const m of this._members.values()) {
        if (m.id !== sender.id && m.socket && !m.away &&
            !this._deliverMember(m, frame)) {
          this._emitError('message_too_large'); // 该成员无 chunk 能力收不了大帧
        }
      }
    } else if (to === this.deviceId) {
      this.emit('message', { data, from: sender.id, fromName: sender.name, to, seq: entry.seq });
    } else if (to === sender.id) {
      // 定向给自己：本地回送（经原连接回送一份，带 to/from/fromName/seq）
      this._writeMember(sender, frame);
    } else {
      const target = this._members.get(to);
      if (target && target.socket && !target.away &&
          !this._deliverMember(target, frame)) {
        this._emitError('message_too_large');
      }
      // 目标不存在：丢弃；away：已入日志，恢复时补发（v1 为直接丢弃）
    }
  }

  _broadcastPeers() {
    const list = this.peers();
    for (const m of this._members.values()) {
      this._writeMember(m, { t: 'peers', peers: list });
    }
    this._emitStateAndPeers();
  }

  /** 意外断开：resume-capable 成员保留席位 90s 并标注 away:true；旧端直接移除。 */
  _memberAway(member) {
    if (this._members.get(member.id) !== member) return;
    if (!member.caps || !member.caps.includes('resume') || this.role !== 'host') {
      this._removeMember(member, true, 'disconnected');
      return;
    }
    this._clearDelayQueue(member);
    member.socket = null;
    member.away = true;
    member.awaySince = Date.now();
    member.resumeExpiresAt = member.awaySince + this.opts.resumeSeatMs;
    if (member.awayTimer) clearTimeout(member.awayTimer);
    member.awayTimer = setTimeout(() => {
      this._removeMember(member, true, 'resume_expired');
    }, this.opts.resumeSeatMs);
    if (member.awayTimer.unref) member.awayTimer.unref();
    this._broadcastPeers();
    this.emit('sync', {
      kind: 'peer-away',
      peer: { id: member.id, name: member.name, host: false, away: true },
      peers: this.peers(),
    });
  }

  _removeMember(member, broadcast, reason) {
    if (this._members.get(member.id) !== member) return; // 已被替换/移除
    if (member.awayTimer) { clearTimeout(member.awayTimer); member.awayTimer = null; }
    this._clearDelayQueue(member);
    this._members.delete(member.id);
    this._replayLog.forget(member.id); // 离开/被踢后历史受众资格作废
    if (broadcast && this.role === 'host') {
      this._broadcastPeers();
      this.emit('sync', {
        kind: 'peer-left',
        peer: { id: member.id, name: member.name, host: false, away: false, role: member.role },
        reason: reason || 'left',
        peers: this.peers(),
      });
    }
  }

  /* ---------- 加入者 ---------- */

  /**
   * 加入房间（手动 IP:端口兜底，不依赖 mDNS）。
   * join({ host, port, code, secret, timeoutMs })；host 必须是私网/回环/.local，
   * 否则 throw 且 err.reason='not_lan'。被拒 err.reason 为
   * bad_code / rate_limited / bad_version / room_full / bad_hello /
   * enc_required（房主仅加密）/ bad_enc / enc_failed（扫码秘密不符或降级）。
   * 带 secret（二维码 s 参数，base64url 16B）→ auth=qr 已验证加密；
   * 只带 code → auth=code 加密未验证；旧房主无 enc → 明文（state.encMode='plain'）。
   * 加入成功后意外断线自动重连（退避 1/2/4/8/15s，总窗口 120s，resume 免码恢复，
   * hello 带 lastSeq 补发缺口）。
   */
  async join({ host, port, code, secret, timeoutMs, role, approve, deviceKey } = {}) {
    if (this.role !== 'none' || this._joining || this._hosting) throw new Error('already connected; call leave() first');
    if (!host || !port) throw new Error('join requires {host, port, code}');
    if (!isPrivateLanAddress(host)) {
      const err = new Error('join rejected: not_lan');
      err.reason = 'not_lan';
      this._emitError('not_lan', { host: String(host) });
      throw err;
    }
    const secretBuf = normalizeSecret(secret);
    if (secret !== undefined && secret !== null && secret !== '' && !secretBuf) {
      const err = new Error('join rejected: bad_enc');
      err.reason = 'bad_enc';
      throw err;
    }
    this._leaving = false;
    this._hostByeReason = null;
    if (deviceKey) this._identity = makeDeviceIdentity(deviceKey);
    this._selfRole = normalizeRole(role);
    this._joinTarget = {
      host, port, code: String(code == null ? '' : code),
      role: this._selfRole, approve: approve === true,
      deviceKey: deviceKey || this._deviceKey || this.deviceId,
      secret: secretBuf, // 仅内存，重连复用；auth 由此决定
    };
    this._resumeToken = null;
    this._sendQueue = [];
    this._lastSeq = 0; // 新会话重置 seq 基线（welcome.seq 对齐）
    this._encSession = null;
    this._hostCaps = [];
    this._joining = true;
    this._emitStateAndPeers();
    try {
      const st = await this._connectOnce(timeoutMs ||
        (approve ? this.opts.approveTimeoutMs + this.opts.joinTimeoutMs
          : this.opts.joinTimeoutMs));
      this._joining = false;
      this._emitStateAndPeers();
      return st;
    } catch (e) {
      this._joining = false;
      this.role = 'none';
      this.room = null;
      this._peers = [];
      this._joinTarget = null;
      this._encSession = null;
      this._hostCaps = [];
      this._emitError(e.reason || 'connect_error', { message: e.message });
      this._emitStateAndPeers();
      throw e;
    }
  }

  /** 单次连接尝试（首次加入与每次重连共用）；welcome 后 resolve state()。 */
  _connectOnce(timeoutMs) {
    const { host, port, code, secret } = this._joinTarget;
    const auth = secret ? 'qr' : (code ? 'code' : 'none');
    return new Promise((resolve, rejectPromise) => {
      const socket = net.createConnection({ host, port });
      socket.setNoDelay(true);
      this._attemptSocket = socket;
      let welcomed = false;
      let settled = false;
      let badJson = 0;
      const bucket = makeTokenBucket(this.opts.maxMsgsPerSecond, this.opts.msgBurst);
      // v2：每次连接全新临时密钥；enc-hello 到达后 conn.encSession 建立，
      // welcome 必须以 enc 帧到达（auth=qr 时明文 welcome = 未验证，直接失败）
      const clientEph = generateEph();
      const clientNonce = crypto.randomBytes(16);
      const conn = {
        encSession: null,
        reassembler: makeChunkReassembler(this.opts, this._chunkBudget),
        markVerified: null,
      };
      let qrResolve = null; // QR 加入等房主晋升确认（peers 帧）后再 resolve
      const fail = (reason, message) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        const err = new Error(message || ('join rejected: ' + reason));
        err.reason = reason;
        rejectPromise(err);
      };
      const timer = setTimeout(() => {
        socket.destroy();
        fail('timeout', 'join timeout');
      }, timeoutMs);
      if (timer.unref) timer.unref();

      socket.once('error', (e) => {
        if (!welcomed) fail('connect_error', e.message);
      });
      socket.once('connect', () => {
        const hello = {
          t: 'hello', v: PROTOCOL_VERSION, code,
          name: this.deviceName, id: this.deviceId,
          caps: CAPS.slice(),
          app: { platform: this.platform, version: this.appVersion },
          enc: encHelloField(clientEph.pub, clientNonce, auth),
          role: this._joinTarget.role || 'player',
        };
        // 只带设备公钥（指纹源），私钥种子绝不发送；持有证明走 enc-ack deviceProof
        hello.devicePub = this._identity.pub.toString('base64');
        if (this._joinTarget.approve) hello.approve = true;
        if (this._resumeToken) hello.resumeToken = this._resumeToken;
        if (this._lastSeq > 0) hello.lastSeq = this._lastSeq; // replay-log 补发基线
        this._write(socket, hello);
      });

      const handleWelcome = (msg) => {
        if (this._leaving) { fail('closed', 'left during join'); socket.destroy(); return; }
        if (msg.v !== undefined && msg.v !== PROTOCOL_VERSION) {
          fail('bad_version');
          socket.destroy();
          return;
        }
        welcomed = true;
        clearTimeout(timer);
        this._socket = socket;
        this._attemptSocket = null;
        this._encSession = conn.encSession; // 明文会话为 null（UI 标注 plain）
        this._hostCaps = Array.isArray(msg.caps)
          ? CAPS.filter((c) => msg.caps.includes(c)) : [];
        const wasReconnecting = this._reconnecting;
        this._reconnecting = false;
        this.role = 'peer';
        this.room = typeof msg.room === 'string' ? msg.room : this.room;
        if (ROLES.includes(msg.role)) this._selfRole = msg.role;
        this._template = typeof msg.template === 'string' ? msg.template : null;
        this._peers = sanitizePeers(msg.peers, this.opts.maxPeers + this.opts.maxSpectators);
        if (typeof msg.resumeToken === 'string' && msg.resumeToken) {
          this._resumeToken = msg.resumeToken;
        }
        // seq 基线：首次加入对齐 welcome.seq（不补历史）；重连保留 _lastSeq 等补发；
        // 房主 seq 小于本地基线（房主重启）则重置，后续 need_snapshot 再对齐
        if (Number.isSafeInteger(msg.seq) && msg.seq >= 0) {
          if (!wasReconnecting || msg.seq < this._lastSeq) this._lastSeq = msg.seq;
        }
        this._startHeartbeat();
        // enc 会话立即发一帧 ping：房主据此完成 qr 验证（证明持有二维码秘密）
        if (this._encSession) this._writeHost({ t: 'ping', ts: Date.now() });
        this._emitStateAndPeers();
        if (wasReconnecting) {
          this.emit('sync', { kind: 'reconnected', peers: this.peers() });
        }
        this._flushSendQueue();
        if (auth === 'qr') {
          // 房主在证明前只给临时席位：等晋升后的 peers 广播确认正式入席
          // 再 resolve，避免调用方立刻发消息/房主立刻广播时落在窗口期。
          // 旧房主不广播则超时兜底 resolve（不挂死加入）。
          const fallback = setTimeout(() => {
            if (qrResolve) { const r = qrResolve; qrResolve = null; settled = true; r(this.state()); }
          }, 3000);
          if (fallback.unref) fallback.unref();
          qrResolve = (st) => { clearTimeout(fallback); resolve(st); };
        } else {
          settled = true;
          resolve(this.state());
        }
      };

      attachLineReader(socket, this.opts,
        (text) => {
          let msg;
          try { msg = JSON.parse(text); } catch (_) {
            if (++badJson >= this.opts.maxBadJsonLines) socket.destroy();
            return;
          }
          badJson = 0;
          if (!msg || typeof msg !== 'object' || typeof msg.t !== 'string') return;

          if (!welcomed) {
            if (msg.t === 'enc-hello') {
              const parsed = parseEncField(msg.enc);
              if (parsed.invalid || parsed.unsupported || conn.encSession) {
                fail('bad_enc');
                socket.destroy();
                return;
              }
              try {
                const keys = deriveEncKeys(clientEph.ecdh, parsed.eph,
                  auth === 'qr' ? secret : null, clientNonce, parsed.nonce);
                conn.encSession = makeEncSession(keys.c2h, keys.h2c, auth);
                const hostCaps = Array.isArray(msg.caps) ? msg.caps : [];
                if (hostCaps.includes('device-proof')) {
                  // device-proof 房主扣留 welcome：立即密封 enc-ack
                  // 带 deviceProof 证明设备私钥持有（兼 QR 秘密证明）
                  const sig = signDeviceProof(this._identity,
                    this.deviceId, clientNonce.toString('base64'),
                    parsed.nonce.toString('base64'));
                  this._writeFrame(socket, {
                    t: 'enc-ack', deviceProof: sig.toString('base64'),
                  }, { encSession: conn.encSession, chunkCap: false });
                } else if (auth === 'qr') {
                  // 旧房主：立即发证明帧，房主据此晋升临时席位
                  this._writeFrame(socket, { t: 'ping', ts: Date.now() },
                    { encSession: conn.encSession, chunkCap: false });
                }
              } catch (_) {
                fail('bad_enc');
                socket.destroy();
              }
              return;
            }
            if (msg.t === 'pending') {
              this.emit('join-pending', { reason: msg.reason || 'awaiting_approval' });
              return;
            }
            if (msg.t === 'reject') {
              fail(typeof msg.reason === 'string' ? msg.reason : 'bad_hello');
              socket.destroy();
              return;
            }
            if (msg.t === 'enc') {
              // 加密 welcome：解不开 = 秘密不符/伪房主，join 失败不降明文
              const inner = conn.encSession ? this._unwrapFrame(msg, conn) : null;
              if (inner && (inner.t === 'pong' || inner.t === 'peers')) return;
              if (!inner || inner.t !== 'welcome') {
                fail('enc_failed');
                socket.destroy();
                return;
              }
              if (auth === 'qr') conn.encSession.verified = true; // 房主证明持有秘密
              handleWelcome(inner);
              return;
            }
            if (msg.t === 'welcome') {
              // 明文 welcome：旧房主（无 enc）或降级。扫码加入必须验证，拒绝明文；
              // 手动码加入允许明文 v1（state.encMode='plain'，UI 标注）
              if (auth === 'qr' || conn.encSession) {
                fail('enc_failed');
                socket.destroy();
                return;
              }
              handleWelcome(msg);
              return;
            }
            return; // 握手前其它帧忽略
          }
          if (this._socket !== socket) return;

          const inner = this._unwrapFrame(msg, conn);
          if (!inner) return;
          if (inner.fatal) { socket.destroy(); return; }
          msg = inner;
          this._lastInboundAt = Date.now(); // 仅合法解包帧计入心跳存活
          switch (msg.t) {
            case 'msg': {
              if (!bucket.take()) return; // 入站应用消息同样 300/s 令牌桶
              // v2 replay-log 去重：seq 不大于已收基线的是补发重复，丢弃
              if (Number.isSafeInteger(msg.seq)) {
                if (msg.seq <= this._lastSeq) return;
                this._lastSeq = msg.seq;
              }
              const payload = {
                data: msg.data === undefined ? null : msg.data,
                from: msg.from,
                fromName: typeof msg.fromName === 'string'
                  ? msg.fromName : this._peerName(msg.from),
              };
              if (typeof msg.to === 'string') payload.to = msg.to;
              if (Number.isSafeInteger(msg.seq)) payload.seq = msg.seq;
              if (msg.replay === true) payload.replay = true;
              this.emit('message', payload);
              break;
            }
            case 'peers':
              if (Array.isArray(msg.peers)) {
                this._peers = sanitizePeers(msg.peers, this.opts.maxPeers + this.opts.maxSpectators);
                this._emitStateAndPeers();
                if (qrResolve && this._peers.some((x) => x.id === this.deviceId)) {
                  const r = qrResolve; qrResolve = null; settled = true;
                  r(this.state());
                }
              }
              break;
            case 'role': // 房主调整我的角色
              if (ROLES.includes(msg.role)) {
                this._selfRole = msg.role;
                this._emitStateAndPeers();
              }
              break;
            case 'error':
              this._emitError(typeof msg.reason === 'string' ? msg.reason : 'host_error');
              break;
            case 'need_snapshot': // 缺口超出房主日志：对齐 seq 基线，触发 sync 钩子
              if (Number.isSafeInteger(msg.seq) && msg.seq >= 0) {
                this._lastSeq = msg.seq;
              }
              this.emit('sync', { kind: 'need-snapshot', peers: this.peers() });
              break;
            case 'ping': {
              const pong = { t: 'pong' };
              if (typeof msg.ts === 'number') pong.ts = msg.ts;
              this._writeHost(pong);
              break;
            }
            case 'pong':
              this.emit('pong', typeof msg.ts === 'number'
                ? { ts: msg.ts, rttMs: Math.max(0, Date.now() - msg.ts) } : {});
              break;
            case 'bye': // 主机解散/被移除：不自动重连
              this._hostByeReason = typeof msg.reason === 'string' ? msg.reason : 'host_left';
              socket.end();
              break;
            default:
              break; // 未知 t 忽略
          }
        },
        () => {});

      socket.on('close', () => {
        clearTimeout(timer);
        conn.reassembler.clear();
        if (this._attemptSocket === socket) this._attemptSocket = null;
        if (qrResolve) { qrResolve = null; fail('closed', 'connection closed before qr promotion'); }
        if (!welcomed) {
          // enc-hello 后被关 = 证明/秘密验不过（房主扣留 welcome）
          fail(conn.encSession ? 'enc_failed' : 'closed',
            'connection closed before welcome');
          return;
        }
        if (this._socket === socket) {
          this._socket = null;
          this._encSession = null;
          this._stopHeartbeat();
          this._onPeerDisconnected();
        }
      });
    });
  }

  /** peer 意外断开：进入 reconnecting 并退避重连；bye/主动离开/窗口耗尽则回 idle。 */
  _onPeerDisconnected() {
    if (this._leaving) return; // leave() 已处理状态
    if (this._hostByeReason) {
      const reason = this._hostByeReason;
      this._hostByeReason = null;
      this._finishPeerSession(reason);
      return;
    }
    if (!this._joinTarget) {
      this._finishPeerSession('disconnected');
      return;
    }
    this._reconnecting = true;
    this._reconnectAttempt = 0;
    this._reconnectDeadline = Date.now() + this.opts.reconnectWindowMs;
    this._emitError('reconnecting');
    this._emitStateAndPeers();
    this._scheduleReconnect();
  }

  _scheduleReconnect() {
    if (!this._reconnecting || this._leaving) return;
    const delays = this.opts.reconnectDelaysMs && this.opts.reconnectDelaysMs.length
      ? this.opts.reconnectDelaysMs : DEFAULTS.reconnectDelaysMs;
    const delay = delays[Math.min(this._reconnectAttempt, delays.length - 1)];
    if (Date.now() + delay > this._reconnectDeadline) {
      this._finishPeerSession('disconnected');
      return;
    }
    this._reconnectTimer = setTimeout(async () => {
      this._reconnectTimer = null;
      if (!this._reconnecting || this._leaving) return;
      this._reconnectAttempt += 1;
      try {
        await this._connectOnce(this.opts.joinTimeoutMs);
        // welcome 处理里已清 reconnecting 并 flush 队列
      } catch (e) {
        if (this._leaving) return;
        // 明确拒绝（码错/版本/房满/加密要求）不再重试；限流与网络错误继续退避
        if (['bad_code', 'bad_version', 'room_full', 'bad_hello', 'not_lan',
             'enc_required', 'enc_failed', 'bad_enc', 'approval_denied',
             'approval_timeout', 'approve_disabled', 'blocked']
          .includes(e.reason)) {
          this._finishPeerSession(e.reason);
          return;
        }
        if (Date.now() >= this._reconnectDeadline) {
          this._finishPeerSession('disconnected');
          return;
        }
        this._scheduleReconnect();
      }
    }, delay);
    if (this._reconnectTimer.unref) this._reconnectTimer.unref();
  }

  _finishPeerSession(reason) {
    this._reconnecting = false;
    if (this._reconnectTimer) { clearTimeout(this._reconnectTimer); this._reconnectTimer = null; }
    this._sendQueue = [];
    this._joinTarget = null;
    this._resumeToken = null;
    this._encSession = null;
    this._hostCaps = [];
    this.role = 'none';
    this.room = null;
    this._peers = [];
    this._stopHeartbeat();
    if (reason) this._emitError(reason);
    this._emitStateAndPeers();
  }

  _flushSendQueue() {
    const queued = this._sendQueue;
    this._sendQueue = [];
    for (const item of queued) this.send(item.data, item.to);
  }

  /* ---------- 发送 ---------- */

  /**
   * send(data, to?)：省略 to 等同广播；to 为 peerId 时定向。
   * - 定向给自己：本地回送（emit message，from/to 均为自己），返回 true。
   * - 房主发送分配 seq 并入 replay 日志；定向给 away 成员靠其恢复时补发，返回 true；
   *   定向目标不存在返回 false。广播对无 chunk 能力的成员超限时该成员收不到、
   *   整体返回 false 并派发 error/message_too_large（其余成员照常收到）。
   * - 大帧（>256KB 行限、≤8MB）对协商 chunk 的对端自动分片（snapshot 场景）。
   * - reconnecting 期间：有界排队（≤100），恢复后按序发出，返回 true；
   *   队列满返回 false 并派发 error/send_queue_full。
   * - 未连接/超限/不可序列化：返回 false 并派发 error 事件，不静默丢弃。
   * 广播发送者本地不回显（§5.1）。
   */
  send(data, to) {
    if (this.role === 'peer' && READONLY_ROLES.includes(this._selfRole)) {
      this._emitError('role_readonly');
      return false;
    }
    if (this.role === 'none') {
      this._emitError('not_connected');
      return false;
    }
    const payload = data === undefined ? null : data;
    let probe;
    try {
      probe = JSON.stringify({
        t: 'msg', data: payload, to: to || undefined,
        from: this.deviceId, fromName: this.deviceName,
        seq: 0, // 预留 seq 字段长度，实际帧只会更长几字节
      });
    } catch (_) {
      this._emitError('not_serializable');
      return false;
    }
    if (probe === undefined) {
      this._emitError('not_serializable');
      return false;
    }
    const probeBytes = Buffer.byteLength(probe, 'utf8');
    if (probeBytes > this.opts.maxChunkedBytes) {
      this._emitError('message_too_large');
      return false;
    }

    if (to !== undefined && to === this.deviceId) {
      this.emit('message', {
        data: payload, from: this.deviceId, fromName: this.deviceName, to,
      });
      return true;
    }

    if (this.role === 'host') {
      const base = { t: 'msg', data: payload, from: this.deviceId, fromName: this.deviceName };
      if (to !== undefined) {
        const target = this._members.get(to);
        if (!target) return false;
        base.to = to;
        const entry = this._replayLog.append(base, [to]);
        this._recordEvent(this.deviceId, to, payload, entry.seq);
        if (target.away || !target.socket) return true; // 已入日志，恢复时补发
        const ok = this._deliverMember(target, entry.frame);
        if (!ok) this._emitError('message_too_large');
        return ok;
      }
      const entry = this._replayLog.append(base, [...this._members.keys()]);
      this._recordEvent(this.deviceId, undefined, payload, entry.seq);
      let ok = true;
      for (const m of this._members.values()) {
        if (m.socket && !m.away) ok = this._deliverMember(m, entry.frame) && ok;
      }
      if (!ok) this._emitError('message_too_large');
      return ok;
    }

    // peer：交给主机中继，from/fromName/seq 由主机覆盖补全
    if (probeBytes > MAX_LINE_BYTES && !this._hostCaps.includes('chunk') &&
        !this._reconnecting) {
      this._emitError('message_too_large');
      return false;
    }
    if (this._reconnecting || !this._socket) {
      if (this._sendQueue.length >= this.opts.sendQueueMax) {
        this._emitError('send_queue_full');
        return false;
      }
      this._sendQueue.push({ data: payload, to });
      return true;
    }
    const msg = { t: 'msg', data: payload };
    if (to !== undefined) msg.to = to;
    const ok = this._writeHost(msg);
    if (!ok) this._emitError('message_too_large');
    return ok;
  }

  broadcast(data) {
    return this.send(data);
  }

  /** 主动探活：ping 带 ts，对方 pong 回显 ts；peer 侧收到 pong 派发 'pong' {ts,rttMs}。 */
  ping() {
    const msg = { t: 'ping', ts: Date.now() };
    if (this.role === 'host') {
      for (const m of this._members.values()) this._writeMember(m, msg);
      return true;
    }
    if (this.role === 'peer' && this._socket) return this._writeHost(msg);
    return false;
  }

  /* ---------- 离开 ---------- */

  async leave() {
    if (this._leavePromise) return this._leavePromise;
    const p = this._leaveImpl();
    this._leavePromise = p;
    try { return await p; } finally { if (this._leavePromise === p) this._leavePromise = null; }
  }

  async _leaveImpl() {
    // host() 在途时等它完成再拆，避免 role=none 直接返回后房间「复活」
    if (this._hosting && this._hostPromise) {
      try { await this._hostPromise; } catch (_) {}
    }
    if (this.role === 'none' && !this._joining && !this._reconnecting) return;
    this._leaving = true;
    this._stopHeartbeat();
    if (this._reconnectTimer) { clearTimeout(this._reconnectTimer); this._reconnectTimer = null; }
    this._reconnecting = false;
    this._joining = false;
    this._sendQueue = [];

    if (this.role === 'host') {
      for (const rid of [...this._pendingApprovals.keys()]) this.denyJoin(rid);
      for (const t of this._delayTimers) clearTimeout(t);
      this._delayTimers.clear();
      this._delayBytes = 0;
      for (const m of [...this._provisional]) {
        this._dropProvisional(m);
        try { m.socket.destroy(); } catch (_) {}
      }
      this._recording = null;
      for (const m of this._members.values()) {
        if (m.awayTimer) clearTimeout(m.awayTimer);
        if (m.socket && !m.away) {
          this._writeMember(m, { t: 'bye', reason: 'host_left' });
          m.socket.end();
        }
      }
      this._members.clear();
      this._failures.clear();
      this._replayLog.clear();
      await this._stopAnnounce();
      const server = this._server;
      this._server = null;
      this.role = 'none';
      this.room = null;
      this._code = null;
      this._roomSecret = null;
      this._port = null;
      if (server) {
        await Promise.race([
          new Promise((r) => server.close(() => r())),
          new Promise((r) => setTimeout(r, 500)),
        ]);
      }
    } else {
      const socket = this._socket || this._attemptSocket;
      this._socket = null;
      this._attemptSocket = null;
      this.role = 'none';
      this.room = null;
      this._peers = [];
      this._joinTarget = null;
      this._resumeToken = null;
      this._hostCaps = [];
      if (socket && !socket.destroyed) {
        // 已加密会话 bye 加密发出；握手未完成（attempt）则明文 bye 对端忽略即可
        if (this._encSession && socket === this._socket) this._writeHost({ t: 'bye', reason: 'left' });
        else if (this._encSession) {
          this._writeFrame(socket, { t: 'bye', reason: 'left' },
            { encSession: this._encSession, chunkCap: false });
        } else this._write(socket, { t: 'bye', reason: 'left' });
        socket.end();
        setTimeout(() => { try { socket.destroy(); } catch (_) {} }, 200).unref();
      }
      this._encSession = null;
    }
    this._emitStateAndPeers();
  }

  /* ---------- 心跳 ---------- */

  _startHeartbeat() {
    this._stopHeartbeat();
    this._lastInboundAt = Date.now();
    const timer = setInterval(() => {
      const now = Date.now();
      if (this.role === 'host') {
        for (const m of [...this._members.values()]) {
          if (m.away || !m.socket) continue;
          if (now - m.lastSeenAt > this.opts.heartbeatTimeoutMs) {
            m.socket.destroy(); // close 处理里转 away 保留席位 / 移除
          } else {
            this._writeMember(m, { t: 'ping', ts: now });
          }
        }
      } else if (this.role === 'peer' && this._socket && !this._reconnecting) {
        if (now - this._lastInboundAt > this.opts.heartbeatTimeoutMs) {
          this._emitError('host_timeout');
          this._socket.destroy(); // close 处理里进入 reconnecting
        } else {
          this._writeHost({ t: 'ping', ts: now });
        }
      }
    }, this.opts.heartbeatMs);
    if (timer.unref) timer.unref();
    this._heartbeatTimer = timer;
  }

  _stopHeartbeat() {
    if (this._heartbeatTimer) clearInterval(this._heartbeatTimer);
    this._heartbeatTimer = null;
  }

  /* ---------- mDNS 宣告 ---------- */

  _announceRecords(ttl) {
    const { instance, hostname } = this._mdns;
    const srvRdata = Buffer.alloc(6);
    srvRdata.writeUInt16BE(0, 0); // priority
    srvRdata.writeUInt16BE(0, 2); // weight
    srvRdata.writeUInt16BE(this._port, 4);
    const answers = [
      { name: SERVICE_TYPE, type: DNS_TYPE.PTR, ttl, rdata: encodeName(instance) },
    ];
    const additionals = [
      {
        name: instance, type: DNS_TYPE.SRV, class: DNS_CLASS_IN | CACHE_FLUSH, ttl,
        rdata: Buffer.concat([srvRdata, encodeName(hostname)]),
      },
      {
        name: instance, type: DNS_TYPE.TXT, class: DNS_CLASS_IN | CACHE_FLUSH, ttl,
        // TXT 只放展示/版本信息，绝不放配对码（§2）
        rdata: encodeTxt([
          'v=' + PROTOCOL_VERSION,
          'room=' + truncateUtf8(this.room || '', 180),
          'host=' + truncateUtf8(this.deviceName, 180),
          'caps=' + CAPS.join(','),
          ...(this._template ? ['tpl=' + truncateUtf8(this._template, 32)] : []),
          ...(this._allowApprove ? ['approve=1'] : []),
        ]),
      },
    ];
    for (const ip of localIPv4s().length ? localIPv4s() : ['127.0.0.1']) {
      additionals.push({
        name: hostname, type: DNS_TYPE.A, class: DNS_CLASS_IN | CACHE_FLUSH, ttl,
        rdata: Buffer.from(ip.split('.').map(Number)),
      });
    }
    return { answers, additionals };
  }

  _sendAnnounce(ttl) {
    if (!this._mdns) return;
    const { answers, additionals } = this._announceRecords(ttl);
    const packet = buildPacket({ flags: 0x8400, answers, additionals }); // QR+AA
    sendMulticast(this._mdns.socket, packet);
  }

  async _startAnnounce() {
    const sid = shortId(this.deviceId);
    const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    this._mdns = {
      socket,
      baseInstance: `StarDock-${sid}.${SERVICE_TYPE}`,
      instance: `StarDock-${sid}.${SERVICE_TYPE}`,
      hostname: `stardock-${sid}.local`,
      suffix: 1,
      timer: null,
    };
    socket.on('error', () => { /* mDNS 错误不影响 TCP 联机 */ });
    socket.on('message', (buf, rinfo) => this._onMdnsPacket(buf, rinfo));
    await new Promise((resolve, reject) => {
      socket.once('error', reject);
      socket.bind(MDNS_PORT, () => {
        socket.off('error', reject);
        resolve();
      });
    });
    joinMulticast(socket);
    this._sendAnnounce(120);
    // RFC 6762 建议间隔重复宣告一次
    const t = setTimeout(() => this._sendAnnounce(120), 1000);
    if (t.unref) t.unref();
    this._mdns.timer = setInterval(() => this._sendAnnounce(120), 60000);
    if (this._mdns.timer.unref) this._mdns.timer.unref();
  }

  async _stopAnnounce() {
    if (!this._mdns) return;
    const mdns = this._mdns;
    try { this._sendAnnounce(0); } catch (_) {} // goodbye：TTL=0 注销
    if (mdns.timer) clearInterval(mdns.timer);
    this._mdns = null;
    await new Promise((r) => {
      try { mdns.socket.close(() => r()); } catch (_) { r(); }
      setTimeout(r, 300).unref();
    });
  }

  _onMdnsPacket(buf, rinfo) {
    if (!this._mdns || this.role !== 'host') return;
    let pkt;
    try { pkt = parsePacket(buf); } catch (_) { return; }

    if (pkt.isResponse) {
      // 冲突检测：同实例名但 SRV 端口不同 -> 按 mDNS 规则改名重宣告
      for (const r of [...pkt.answers, ...pkt.additionals]) {
        if (r.type === DNS_TYPE.SRV && r.name === this._mdns.instance && r.port !== this._port) {
          this._mdns.suffix += 1;
          this._mdns.instance = this._mdns.baseInstance.replace(
            '.' + SERVICE_TYPE, `-${this._mdns.suffix}.${SERVICE_TYPE}`);
          this._sendAnnounce(120);
          break;
        }
      }
      return;
    }

    // 查询：按问题组装应答
    const answers = [];
    let wantUnicast = false;
    for (const q of pkt.questions) {
      if (q.class & 0x8000) wantUnicast = true; // QU 位：单播回应
      const qname = q.name.toLowerCase();
      if (qname === SERVICE_TYPE && (q.type === DNS_TYPE.PTR || q.type === DNS_TYPE.ANY)) {
        answers.push(...this._announceRecords(120).answers);
      } else if (qname === this._mdns.instance.toLowerCase() &&
                 (q.type === DNS_TYPE.SRV || q.type === DNS_TYPE.TXT || q.type === DNS_TYPE.ANY)) {
        answers.push(...this._announceRecords(120).additionals.filter(
          (r) => r.name === this._mdns.instance &&
                 (q.type === DNS_TYPE.ANY || r.type === q.type)));
      } else if (qname === this._mdns.hostname &&
                 (q.type === DNS_TYPE.A || q.type === DNS_TYPE.ANY)) {
        answers.push(...this._announceRecords(120).additionals.filter(
          (r) => r.name === this._mdns.hostname));
      }
    }
    if (!answers.length) return;
    const packet = buildPacket({
      flags: 0x8400,
      answers,
      additionals: this._announceRecords(120).additionals,
    });
    if (wantUnicast) {
      this._mdns.socket.send(packet, rinfo.port, rinfo.address, () => {});
    } else {
      sendMulticast(this._mdns.socket, packet);
    }
  }

  /* ---------- mDNS 浏览 ---------- */

  /**
   * discover(timeoutMs=3000) -> [{ room, host, address, addresses, port, instance, v,
   *   compatible, needsUpgrade, caps, txt, self }]
   * 版本不兼容房间不静默过滤：compatible=false / needsUpgrade=true，UI 显示「需升级」。
   * 浏览 _stardock._tcp 并解析 PTR/SRV/TXT/A；组播被拦截时返回空数组，
   * 调用方应提示排障并提供手动 IP:端口加入。
   */
  async discover(timeoutMs = 3000) {
    const found = new Map(); // instance -> entry
    const hostAddrs = new Map(); // hostname -> Set(ip)
    // 双 socket：临时端口 socket 发 QU 查询并收单播应答（避免与本机宣告器
    // 同绑 5353 时单播投递歧义）；5353 socket 收组播应答/宣告。
    const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    const listener = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    socket.on('error', () => {});
    listener.on('error', () => {});

    const ingest = (pkt, rinfo) => {
      for (const r of [...pkt.answers, ...pkt.additionals]) {
        if (r.ttl === 0) continue; // goodbye
        if (typeof r.name !== 'string' || r.name.length > 255) continue;
        // 发现表有界：伪造实例洪水不能撑大内存
        const roomFor = (map, key) => map.has(key) || map.size < 128;
        if (r.type === DNS_TYPE.PTR && r.name.toLowerCase() === SERVICE_TYPE && r.target) {
          if (typeof r.target !== 'string' || r.target.length > 255) continue;
          if (!found.has(r.target) && roomFor(found, r.target)) {
            found.set(r.target, { instance: r.target, addresses: new Set(), txt: {}, source: rinfo.address });
          }
        } else if (r.type === DNS_TYPE.SRV) {
          if (!roomFor(found, r.name)) continue;
          if (!Number.isInteger(r.port) || r.port < 1 || r.port > 65535) continue;
          const e = found.get(r.name) || { instance: r.name, addresses: new Set(), txt: {}, source: rinfo.address };
          e.port = r.port;
          e.target = typeof r.target === 'string' ? r.target.slice(0, 255) : '';
          found.set(r.name, e);
        } else if (r.type === DNS_TYPE.TXT && r.txt) {
          if (!roomFor(found, r.name)) continue;
          const e = found.get(r.name) || { instance: r.name, addresses: new Set(), txt: {}, source: rinfo.address };
          // TXT 只留协议展示键：伪造的 code/secret 等键不透传给 UI/页面
          const clean = {};
          for (const k of ['v', 'room', 'host', 'caps', 'tpl', 'approve']) {
            if (typeof r.txt[k] === 'string') clean[k] = r.txt[k].slice(0, 255);
          }
          e.txt = clean;
          found.set(r.name, e);
        } else if ((r.type === DNS_TYPE.A || r.type === DNS_TYPE.AAAA) && r.address) {
          if (!isPrivateLanAddress(r.address)) continue; // 公网地址不进发现表
          if (!hostAddrs.has(r.name) && !roomFor(hostAddrs, r.name)) continue;
          if (!hostAddrs.has(r.name)) hostAddrs.set(r.name, new Set());
          if (hostAddrs.get(r.name).size < 8) hostAddrs.get(r.name).add(r.address);
        }
      }
    };
    const onPacket = (buf, rinfo) => {
      try {
        const pkt = parsePacket(buf);
        if (pkt.isResponse) ingest(pkt, rinfo);
      } catch (_) {}
    };
    socket.on('message', onPacket);
    listener.on('message', onPacket);

    await new Promise((resolve) => {
      try { socket.bind(0, () => resolve()); } catch (_) { resolve(); }
    });
    try { socket.setMulticastTTL(255); } catch (_) {}
    try { socket.setMulticastLoopback(true); } catch (_) {}
    // 5353 监听组播应答（绑不上也不阻塞：QU 单播路径仍在）
    await new Promise((resolve) => {
      listener.once('error', () => resolve());
      try {
        listener.bind(MDNS_PORT, () => { joinMulticast(listener); resolve(); });
      } catch (_) { resolve(); }
    });

    const query = (questions) => {
      const packet = buildPacket({ flags: 0, questions });
      sendMulticast(socket, packet);
    };
    // QU 位（class 高位）请求单播回应，兼容绑不到 5353 的环境
    const ptrQuery = [{ name: SERVICE_TYPE, type: DNS_TYPE.PTR, class: DNS_CLASS_IN | 0x8000 }];
    query(ptrQuery);

    const deadline = Date.now() + timeoutMs;
    const followUpAt = Date.now() + Math.min(800, timeoutMs / 2);
    let followedUp = false;
    await new Promise((resolve) => {
      const tick = setInterval(() => {
        const now = Date.now();
        if (!followedUp && now >= followUpAt) {
          followedUp = true;
          query(ptrQuery); // 重发一次，防丢包
          // 对缺 SRV/TXT 的实例追问
          const qs = [];
          for (const e of found.values()) {
            if (!e.port) qs.push({ name: e.instance, type: DNS_TYPE.SRV, class: DNS_CLASS_IN | 0x8000 });
            if (!e.txt || !e.txt.room) qs.push({ name: e.instance, type: DNS_TYPE.TXT, class: DNS_CLASS_IN | 0x8000 });
          }
          if (qs.length) query(qs);
        }
        if (now >= deadline) {
          clearInterval(tick);
          resolve();
        }
      }, 50);
    });
    try { socket.close(); } catch (_) {}
    try { listener.close(); } catch (_) {}

    const rooms = [];
    for (const e of found.values()) {
      if (!e.port) continue; // 无 SRV 无法连接，不展示
      const addrs = new Set();
      if (e.target && hostAddrs.has(e.target)) {
        for (const a of hostAddrs.get(e.target)) addrs.add(a);
      }
      if (!addrs.size && e.source && isPrivateLanAddress(e.source)) addrs.add(e.source);
      const addresses = [...addrs];
      const v = e.txt && e.txt.v ? Number(e.txt.v) : null;
      rooms.push({
        room: (e.txt && e.txt.room) || e.instance.split('.')[0],
        host: (e.txt && e.txt.host) || '',
        v,
        ...roomCompatibility(v),
        caps: e.txt && e.txt.caps ? String(e.txt.caps).split(',').filter(Boolean) : [],
        template: (e.txt && e.txt.tpl) || null,
        allowApprove: !!(e.txt && e.txt.approve === '1'),
        address: addresses.find((a) => a !== '127.0.0.1') || addresses[0] || null,
        addresses,
        port: e.port,
        instance: e.instance,
        txt: e.txt || {},
        self: !!(this._mdns && this._mdns.instance === e.instance),
      });
    }
    rooms.sort((a, b) => String(a.room).localeCompare(String(b.room)));
    return rooms;
  }
}

/** 发现兼容标记：v 不兼容不静默过滤，UI 显示「需升级」（§2）。 */
function roomCompatibility(v) {
  const compatible = v === PROTOCOL_VERSION;
  return { compatible, needsUpgrade: !compatible };
}

function createLan(options) {
  return new Lan(options);
}

module.exports = {
  createLan,
  PROTOCOL_VERSION,
  MAX_LINE_BYTES,
  SERVICE_TYPE,
  CAPS,
  ROLES,
  READONLY_ROLES,
  normalizeRole,
  ENC_SUITE,
  DEFAULTS,
  isPrivateLanAddress,
  // 供向量认证测试的内部函数（非协议 API）
  _internals: {
    writeLine, makeTokenBucket, sanitizeName, sanitizePeers, timingSafeEqualStr,
    roomCompatibility, normalizeRole,
    // v2 向量：密钥派生 / enc 帧 / chunk 重组 / replay 日志 / 秘密归一化
    generateEph, encHelloField, parseEncField, deriveEncKeys, encSeal, encOpen,
    encNonce, makeEncSession, normalizeSecret, makeChunkReassembler, makeReplayLog,
    makeChunkBudget, makeDeviceIdentity, parseDevicePub, deviceFingerprint,
    deviceProofTranscript, signDeviceProof, verifyDeviceProof,
    clampSpectatorDelay,
  },
  // 供测试/调试的内部编解码（非协议 API）
  _dns: { buildPacket, parsePacket, encodeName, decodeName, encodeTxt, DNS_TYPE },
};
