// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/**
 * 星坞 StarDock 局域网联机协议 v1（含 v1.1 caps/resume 向后兼容）—— Node 实现，零依赖。
 * 协议来源：htmlshell-repo/docs/lan-protocol.md
 *
 * - 发现：手写 mDNS/DNS-SD（224.0.0.251:5353，服务 _stardock._tcp，TXT v/room/host，
 *   绝不放配对码）。mDNS 失败不影响手动 IP:端口加入（join 兜底）。
 * - 传输：TCP 长连接，newline-delimited JSON，单行 ≤ 256KB。
 * - 拓扑：星型，主机中继广播/定向，转发时以真实连接 id 覆盖 from。
 *
 * 用法：
 *   const { createLan } = require('./lan');
 *   const lan = createLan({ deviceName: '我的电脑', deviceId: '<uuid>' });
 *   lan.on('message', ({ data, from, to }) => {});
 *   lan.on('peers', (peers) => {});
 *   lan.on('state', (state) => {});
 *   lan.on('error', ({ reason }) => {});
 *   lan.on('sync', ({ kind, peer }) => {}); // peer-joined/peer-resumed/peer-away/peer-left/reconnected
 *   const { code, port } = await lan.host('房间名');        // 主机
 *   const rooms = await lan.discover(3000);                  // 浏览房间
 *   await lan.join({ host: '192.168.1.5', port, code });     // 加入（手动 IP 兜底）
 *   lan.broadcast({ hello: 'world' });
 *   lan.send({ secret: 1 }, peerId);                         // 定向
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
const CAPS = ['resume', 'clock', 'sync-hook', 'bye-reason']; // v1.1 能力集（向后兼容）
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
    out.push({
      id,
      name: sanitizeName(item.name, '未知设备', 32),
      host: item.host === true,
      away: item.away === true,
    });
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
  }

  _write(socket, obj) {
    return writeLine(socket, obj, this.opts.backpressureBytes);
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
    };
    if (this.role === 'host') s.port = this._port;
    return s;
  }

  peers() {
    if (this.role === 'host') {
      const list = [{ id: this.deviceId, name: this.deviceName, host: true, away: false }];
      for (const m of this._members.values()) {
        list.push({ id: m.id, name: m.name, host: false, away: !!m.away });
      }
      return list;
    }
    if (this.role === 'peer') {
      // 入站已清洗，这里再过一遍：_peers 无论被谁写坏都不能让 peers() 抛错
      return sanitizePeers(this._peers, this.opts.maxPeers);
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
   * 建房。返回 { code, port, room, mdns }；code 为 4 位配对码（主机 UI 显示）。
   * opts: { port=0（系统分配）, bind='0.0.0.0', announce=true }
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
    return { code: this._code, port: this._port, room: this.room, mdns: mdnsOk };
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
    let member = null; // 握手成功后赋值
    let badJson = 0;
    const bucket = makeTokenBucket(this.opts.maxMsgsPerSecond, this.opts.msgBurst);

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
          // 握手前只能是 hello（§5.5）
          if (msg.t !== 'hello') { socket.destroy(); return; }
          member = this._handleHello(socket, remoteIp, msg, reject);
          if (member) { clearTimeout(helloTimer); settlePending(); }
          return;
        }
        if (member.socket !== socket) return; // 已被同 id 新连接替换的旧连接

        member.lastSeenAt = Date.now();
        switch (msg.t) {
          case 'msg':
            if (!bucket.take()) return; // 300/s 令牌桶（突发 600），超限丢弃不断线
            this._relayFromPeer(member, msg);
            break;
          case 'ping': {
            const pong = { t: 'pong' };
            if (typeof msg.ts === 'number') pong.ts = msg.ts; // ts 回显（时钟/RTT）
            this._write(socket, pong);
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
      this._connectionCount -= 1;
      if (member && !member.replaced && member.socket === socket) {
        if (member.explicitBye) this._removeMember(member, true, 'left');
        else this._memberAway(member); // 意外断开：保留席位 90s（resume-capable 时）
      }
    });
    socket.on('error', () => { /* close 随后触发，统一清理 */ });
  }

  /** 校验 hello；成功返回 member 并发 welcome+广播 peers，失败发 reject 返回 null。 */
  _handleHello(socket, remoteIp, msg, reject) {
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
    const existing = this._members.get(msg.id);
    const now = Date.now();

    // resume 免码恢复：token 与席位匹配且未过期（v1.1，旧端无 token 走配对码）
    let resumed = false;
    if (existing && typeof msg.resumeToken === 'string' && msg.resumeToken &&
        existing.resumeToken &&
        timingSafeEqualStr(msg.resumeToken, existing.resumeToken) &&
        (!existing.away || now - (existing.awaySince || 0) <= this.opts.resumeSeatMs)) {
      resumed = true;
    }

    if (!resumed) {
      if (typeof msg.code !== 'string') { reject('bad_hello'); return null; }
      // 配对码限流：同来源连续失败 5 次 → 冷却 30s，冷却期内 rate_limited（§2 MUST）
      let rec = this._failures.get(remoteIp);
      if (rec && rec.cooldownUntil > now) { reject('rate_limited'); return null; }
      if (rec && rec.cooldownUntil && rec.cooldownUntil <= now) {
        this._failures.delete(remoteIp);
        rec = null;
      }
      if (!timingSafeEqualStr(msg.code, this._code)) {
        rec = rec || { fails: 0, cooldownUntil: 0 };
        rec.fails += 1;
        if (rec.fails >= this.opts.rateLimitFails) {
          rec.cooldownUntil = now + this.opts.rateLimitCooldownMs;
          rec.fails = 0;
        }
        this._failures.set(remoteIp, rec);
        reject('bad_code');
        return null;
      }
      this._failures.delete(remoteIp);
    }

    // 人数上限含房主与 away 席位；已有席位（重连/恢复）不占新名额
    if (!existing && this._members.size + 1 >= this.opts.maxPeers) {
      reject('room_full');
      return null;
    }
    // 同 id 重连替换旧连接 / away 席位恢复（§4.2）
    let member = existing;
    if (member) {
      if (member.awayTimer) { clearTimeout(member.awayTimer); member.awayTimer = null; }
      if (member.socket && member.socket !== socket && !member.socket.destroyed) {
        // 通知旧连接已被同 id 新连接替换，避免旧端自动重连互相踢下线
        const old = member.socket;
        this._write(old, { t: 'bye', reason: 'replaced' });
        try { old.end(); } catch (_) {}
        setTimeout(() => { try { old.destroy(); } catch (_) {} }, 200).unref();
      }
      member.socket = socket;
      member.name = sanitizeName(msg.name, member.name || '未知设备');
      member.away = false;
      member.awaySince = 0;
      member.explicitBye = false;
      member.replaced = false;
      member.lastSeenAt = now;
      member.caps = caps;
    } else {
      member = {
        id: msg.id,
        name: sanitizeName(msg.name, '未知设备'), // 名字截断 32
        socket,
        lastSeenAt: now,
        replaced: false,
        away: false,
        awaySince: 0,
        awayTimer: null,
        explicitBye: false,
        caps,
        resumeToken: null,
      };
      this._members.set(member.id, member);
    }
    // resumeToken 仅在协商到 resume cap 时下发；每次 welcome 轮换新 token
    member.resumeToken = caps.includes('resume')
      ? crypto.randomBytes(24).toString('base64url') : null;
    const welcome = {
      t: 'welcome',
      v: PROTOCOL_VERSION, // P0-1：Android 加入端要求 welcome.v==1
      id: member.id,
      room: this.room,
      peers: this.peers(), // 每项含 id/name/host/away，恰一个 host:true
      host: { id: this.deviceId, name: this.deviceName },
      caps,
    };
    if (member.resumeToken) welcome.resumeToken = member.resumeToken;
    if (resumed) welcome.resumed = true;
    this._write(socket, welcome);
    this._broadcastPeers();
    // sync 钩子：房主页面据此向新成员/恢复成员定向发 snapshot（§7 模式二）
    this.emit('sync', {
      kind: resumed ? 'peer-resumed' : 'peer-joined',
      peer: { id: member.id, name: member.name, host: false, away: false },
      peers: this.peers(),
    });
    return member;
  }

  _relayFromPeer(sender, msg) {
    const data = msg.data === undefined ? null : msg.data;
    const to = typeof msg.to === 'string' ? msg.to : undefined;
    // from/fromName 一律以连接真实身份覆盖，防伪造（§5.1）
    const base = { t: 'msg', data, from: sender.id, fromName: sender.name };
    if (to === undefined) {
      this.emit('message', { data, from: sender.id, fromName: sender.name });
      for (const m of this._members.values()) {
        if (m.id !== sender.id && m.socket && !m.away) this._write(m.socket, base);
      }
    } else if (to === this.deviceId) {
      this.emit('message', { data, from: sender.id, fromName: sender.name, to });
    } else if (to === sender.id) {
      // 定向给自己：本地回送（经原连接回送一份，带 to/from/fromName）
      this._write(sender.socket, { ...base, to });
    } else {
      const target = this._members.get(to);
      if (target && target.socket && !target.away) {
        this._write(target.socket, { ...base, to });
      }
      // 目标不存在/away：丢弃，不报错不断线（§5.1）
    }
  }

  _broadcastPeers() {
    const list = this.peers();
    for (const m of this._members.values()) {
      if (m.socket && !m.away) this._write(m.socket, { t: 'peers', peers: list });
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
    member.socket = null;
    member.away = true;
    member.awaySince = Date.now();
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
    this._members.delete(member.id);
    if (broadcast && this.role === 'host') {
      this._broadcastPeers();
      this.emit('sync', {
        kind: 'peer-left',
        peer: { id: member.id, name: member.name, host: false, away: false },
        reason: reason || 'left',
        peers: this.peers(),
      });
    }
  }

  /* ---------- 加入者 ---------- */

  /**
   * 加入房间（手动 IP:端口兜底，不依赖 mDNS）。
   * join({ host, port, code, timeoutMs })；host 必须是私网/回环/.local，
   * 否则 throw 且 err.reason='not_lan'。被拒 err.reason 为
   * bad_code / rate_limited / bad_version / room_full / bad_hello。
   * 加入成功后意外断线自动重连（退避 1/2/4/8/15s，总窗口 120s，resume 免码恢复）。
   */
  async join({ host, port, code, timeoutMs } = {}) {
    if (this.role !== 'none' || this._joining || this._hosting) throw new Error('already connected; call leave() first');
    if (!host || !port) throw new Error('join requires {host, port, code}');
    if (!isPrivateLanAddress(host)) {
      const err = new Error('join rejected: not_lan');
      err.reason = 'not_lan';
      this._emitError('not_lan', { host: String(host) });
      throw err;
    }
    this._leaving = false;
    this._hostByeReason = null;
    this._joinTarget = { host, port, code: String(code == null ? '' : code) };
    this._resumeToken = null;
    this._sendQueue = [];
    this._joining = true;
    this._emitStateAndPeers();
    try {
      const st = await this._connectOnce(timeoutMs || this.opts.joinTimeoutMs);
      this._joining = false;
      this._emitStateAndPeers();
      return st;
    } catch (e) {
      this._joining = false;
      this.role = 'none';
      this.room = null;
      this._peers = [];
      this._joinTarget = null;
      this._emitError(e.reason || 'connect_error', { message: e.message });
      this._emitStateAndPeers();
      throw e;
    }
  }

  /** 单次连接尝试（首次加入与每次重连共用）；welcome 后 resolve state()。 */
  _connectOnce(timeoutMs) {
    const { host, port, code } = this._joinTarget;
    return new Promise((resolve, rejectPromise) => {
      const socket = net.createConnection({ host, port });
      socket.setNoDelay(true);
      this._attemptSocket = socket;
      let welcomed = false;
      let settled = false;
      let badJson = 0;
      const bucket = makeTokenBucket(this.opts.maxMsgsPerSecond, this.opts.msgBurst);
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
        };
        if (this._resumeToken) hello.resumeToken = this._resumeToken;
        this._write(socket, hello);
      });

      attachLineReader(socket, this.opts,
        (text) => {
          let msg;
          try { msg = JSON.parse(text); } catch (_) {
            if (++badJson >= this.opts.maxBadJsonLines) socket.destroy();
            return;
          }
          badJson = 0;
          if (!msg || typeof msg !== 'object' || typeof msg.t !== 'string') return;
          this._lastInboundAt = Date.now();

          if (!welcomed) {
            if (msg.t === 'welcome') {
              if (this._leaving) { fail('closed', 'left during join'); socket.destroy(); return; }
              if (msg.v !== undefined && msg.v !== PROTOCOL_VERSION) {
                fail('bad_version');
                socket.destroy();
                return;
              }
              welcomed = true;
              settled = true;
              clearTimeout(timer);
              this._socket = socket;
              this._attemptSocket = null;
              const wasReconnecting = this._reconnecting;
              this._reconnecting = false;
              this.role = 'peer';
              this.room = typeof msg.room === 'string' ? msg.room : this.room;
              this._peers = sanitizePeers(msg.peers, this.opts.maxPeers);
              if (typeof msg.resumeToken === 'string' && msg.resumeToken) {
                this._resumeToken = msg.resumeToken;
              }
              this._startHeartbeat();
              this._emitStateAndPeers();
              if (wasReconnecting) {
                this.emit('sync', { kind: 'reconnected', peers: this.peers() });
              }
              this._flushSendQueue();
              resolve(this.state());
            } else if (msg.t === 'reject') {
              fail(typeof msg.reason === 'string' ? msg.reason : 'bad_hello');
              socket.destroy();
            }
            return;
          }
          if (this._socket !== socket) return;

          switch (msg.t) {
            case 'msg': {
              if (!bucket.take()) return; // 入站应用消息同样 300/s 令牌桶
              const payload = {
                data: msg.data === undefined ? null : msg.data,
                from: msg.from,
                fromName: typeof msg.fromName === 'string'
                  ? msg.fromName : this._peerName(msg.from),
              };
              if (typeof msg.to === 'string') payload.to = msg.to;
              this.emit('message', payload);
              break;
            }
            case 'peers':
              if (Array.isArray(msg.peers)) {
                this._peers = sanitizePeers(msg.peers, this.opts.maxPeers);
                this._emitStateAndPeers();
              }
              break;
            case 'ping': {
              const pong = { t: 'pong' };
              if (typeof msg.ts === 'number') pong.ts = msg.ts;
              this._write(socket, pong);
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
        if (this._attemptSocket === socket) this._attemptSocket = null;
        if (!welcomed) {
          fail('closed', 'connection closed before welcome');
          return;
        }
        if (this._socket === socket) {
          this._socket = null;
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
        // 明确拒绝（码错/版本/房满）不再重试；限流与网络错误继续退避
        if (['bad_code', 'bad_version', 'room_full', 'bad_hello', 'not_lan']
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
   * - reconnecting 期间：有界排队（≤100），恢复后按序发出，返回 true；
   *   队列满返回 false 并派发 error/send_queue_full。
   * - 未连接/超限/不可序列化：返回 false 并派发 error 事件，不静默丢弃。
   * 广播发送者本地不回显（§5.1）。
   */
  send(data, to) {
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
      });
    } catch (_) {
      this._emitError('not_serializable');
      return false;
    }
    if (probe === undefined) {
      this._emitError('not_serializable');
      return false;
    }
    if (Buffer.byteLength(probe, 'utf8') > MAX_LINE_BYTES) {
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
      if (to === undefined) {
        let ok = true;
        for (const m of this._members.values()) {
          if (m.socket && !m.away) ok = this._write(m.socket, base) && ok;
        }
        return ok;
      }
      const target = this._members.get(to);
      if (!target || !target.socket || target.away) return false;
      return this._write(target.socket, { ...base, to });
    }

    // peer：交给主机中继，from/fromName 由主机覆盖补全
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
    return this._write(this._socket, msg);
  }

  broadcast(data) {
    return this.send(data);
  }

  /** 主动探活：ping 带 ts，对方 pong 回显 ts；peer 侧收到 pong 派发 'pong' {ts,rttMs}。 */
  ping() {
    const msg = { t: 'ping', ts: Date.now() };
    if (this.role === 'host') {
      for (const m of this._members.values()) {
        if (m.socket && !m.away) this._write(m.socket, msg);
      }
      return true;
    }
    if (this.role === 'peer' && this._socket) return this._write(this._socket, msg);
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
      for (const m of this._members.values()) {
        if (m.awayTimer) clearTimeout(m.awayTimer);
        if (m.socket && !m.away) {
          this._write(m.socket, { t: 'bye', reason: 'host_left' });
          m.socket.end();
        }
      }
      this._members.clear();
      this._failures.clear();
      await this._stopAnnounce();
      const server = this._server;
      this._server = null;
      this.role = 'none';
      this.room = null;
      this._code = null;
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
      if (socket && !socket.destroyed) {
        this._write(socket, { t: 'bye', reason: 'left' });
        socket.end();
        setTimeout(() => { try { socket.destroy(); } catch (_) {} }, 200).unref();
      }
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
            this._write(m.socket, { t: 'ping', ts: now });
          }
        }
      } else if (this.role === 'peer' && this._socket && !this._reconnecting) {
        if (now - this._lastInboundAt > this.opts.heartbeatTimeoutMs) {
          this._emitError('host_timeout');
          this._socket.destroy(); // close 处理里进入 reconnecting
        } else {
          this._write(this._socket, { t: 'ping', ts: now });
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
        if (r.type === DNS_TYPE.PTR && r.name.toLowerCase() === SERVICE_TYPE && r.target) {
          if (!found.has(r.target)) {
            found.set(r.target, { instance: r.target, addresses: new Set(), txt: {}, source: rinfo.address });
          }
        } else if (r.type === DNS_TYPE.SRV) {
          const e = found.get(r.name) || { instance: r.name, addresses: new Set(), txt: {}, source: rinfo.address };
          e.port = r.port;
          e.target = r.target;
          found.set(r.name, e);
        } else if (r.type === DNS_TYPE.TXT && r.txt) {
          const e = found.get(r.name) || { instance: r.name, addresses: new Set(), txt: {}, source: rinfo.address };
          e.txt = r.txt;
          found.set(r.name, e);
        } else if ((r.type === DNS_TYPE.A || r.type === DNS_TYPE.AAAA) && r.address) {
          if (!hostAddrs.has(r.name)) hostAddrs.set(r.name, new Set());
          hostAddrs.get(r.name).add(r.address);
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
      if (!addrs.size && e.source) addrs.add(e.source);
      const addresses = [...addrs];
      const v = e.txt && e.txt.v ? Number(e.txt.v) : null;
      rooms.push({
        room: (e.txt && e.txt.room) || e.instance.split('.')[0],
        host: (e.txt && e.txt.host) || '',
        v,
        ...roomCompatibility(v),
        caps: e.txt && e.txt.caps ? String(e.txt.caps).split(',').filter(Boolean) : [],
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
  DEFAULTS,
  isPrivateLanAddress,
  // 供向量认证测试的内部函数（非协议 API）
  _internals: { writeLine, makeTokenBucket, sanitizeName, sanitizePeers, timingSafeEqualStr, roomCompatibility },
  // 供测试/调试的内部编解码（非协议 API）
  _dns: { buildPacket, parsePacket, encodeName, decodeName, encodeTxt, DNS_TYPE },
};
