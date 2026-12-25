// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/**
 * 星坞 StarDock 局域网联机协议 v1 —— Node (CommonJS) 实现，零依赖。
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

const DEFAULTS = {
  maxPeers: 16, // 房间成员上限（含主机）
  helloTimeoutMs: 5000, // 连接后首包 hello 时限
  heartbeatMs: 10000, // ping 间隔
  heartbeatTimeoutMs: 25000, // 无任何入站数据判定掉线
  rateLimitFails: 5, // 配对码连续失败阈值
  rateLimitCooldownMs: 30000, // 冷却时长
  maxOversizeLines: 3, // 连续超限行断开阈值
  maxBadJsonLines: 10, // 连续非法 JSON 行断开阈值
  maxMsgsPerSecond: 500, // 单连接 msg 频率上限（超限丢弃）
};

/* ---------------- 小工具 ---------------- */

function sanitizeName(name, fallback) {
  let s = typeof name === 'string' ? name : '';
  // 去掉控制字符与首尾空白，截断到 32 个字符（展示用，不作身份凭据）
  s = s.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, 32);
  return s || fallback || '未知设备';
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
      if (text.trim()) onLine(text);
    }
  });
}

function writeLine(socket, obj) {
  if (!socket || socket.destroyed || !socket.writable) return false;
  let line;
  try {
    line = JSON.stringify(obj);
  } catch (_) {
    return false;
  }
  if (Buffer.byteLength(line, 'utf8') > MAX_LINE_BYTES) return false;
  // 慢客户端保护：积压过大直接断开，避免拖垮房间
  if (socket.writableLength > 4 * 1024 * 1024) {
    socket.destroy();
    return false;
  }
  socket.write(line + '\n');
  return true;
}

/* ---------------- Lan 主类 ---------------- */

class Lan extends EventEmitter {
  constructor(options = {}) {
    super();
    this.deviceName = sanitizeName(options.deviceName || os.hostname(), '电脑');
    this.deviceId = String(options.deviceId || crypto.randomUUID());
    this.opts = { ...DEFAULTS };
    for (const k of Object.keys(DEFAULTS)) {
      if (options[k] != null) this.opts[k] = options[k];
    }
    this.role = 'none'; // 'host' | 'peer' | 'none'
    this.room = null;
    this._server = null;
    this._port = null;
    this._code = null; // 仅主机持有，绝不进 TXT/日志/广播
    this._members = new Map(); // host 侧：id -> member（不含主机本人）
    this._failures = new Map(); // host 侧：来源 IP -> {fails, cooldownUntil}
    this._socket = null; // peer 侧：到主机的连接
    this._peers = []; // peer 侧：主机广播的成员表
    this._lastInboundAt = 0;
    this._heartbeatTimer = null;
    this._mdns = null; // 宣告器 {socket, instance, hostname, timer}
    this._leaving = false;
  }

  _emitError(reason, extra) {
    // EventEmitter 的 'error' 无监听者会抛错；这里只在有监听者时派发
    if (this.listenerCount('error') > 0) {
      this.emit('error', { reason, ...(extra || {}) });
    }
  }

  state() {
    const connected = this.role !== 'none';
    const s = {
      connected,
      role: this.role,
      room: connected ? this.room : null,
      selfId: this.deviceId,
      peerCount: connected ? this.peers().length : 0,
    };
    if (this.role === 'host') s.port = this._port;
    return s;
  }

  peers() {
    if (this.role === 'host') {
      const list = [{ id: this.deviceId, name: this.deviceName, host: true }];
      for (const m of this._members.values()) list.push({ id: m.id, name: m.name, host: false });
      return list;
    }
    if (this.role === 'peer') return this._peers.map((p) => ({ ...p }));
    return [];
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
    if (this.role !== 'none') throw new Error('already connected; call leave() first');
    this.room = sanitizeName(roomName, '星坞房间').slice(0, 64) || '星坞房间';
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
    socket.setNoDelay(true);
    const remoteIp = socket.remoteAddress || 'unknown';
    let member = null; // 握手成功后赋值
    let badJson = 0;
    let msgWindowStart = Date.now();
    let msgWindowCount = 0;

    const helloTimer = setTimeout(() => {
      if (!member) socket.destroy(); // 5 秒内未发 hello
    }, this.opts.helloTimeoutMs);
    if (helloTimer.unref) helloTimer.unref();

    const reject = (reason) => {
      clearTimeout(helloTimer);
      try { socket.end(JSON.stringify({ t: 'reject', reason }) + '\n'); } catch (_) { socket.destroy(); }
    };

    attachLineReader(socket, this.opts,
      (text) => {
        let msg;
        try {
          msg = JSON.parse(text);
        } catch (_) {
          if (++badJson >= this.opts.maxBadJsonLines) socket.destroy();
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
          if (member) clearTimeout(helloTimer);
          return;
        }

        member.lastSeenAt = Date.now();
        switch (msg.t) {
          case 'msg': {
            const now = Date.now();
            if (now - msgWindowStart >= 1000) { msgWindowStart = now; msgWindowCount = 0; }
            if (++msgWindowCount > this.opts.maxMsgsPerSecond) return; // 超限丢弃
            this._relayFromPeer(member, msg);
            break;
          }
          case 'ping':
            writeLine(socket, { t: 'pong' });
            break;
          case 'pong':
            break; // lastSeenAt 已更新
          case 'bye':
            this._removeMember(member, true);
            socket.end();
            break;
          default:
            break; // 未知 t 忽略（§5.5）
        }
      },
      () => { /* 超限行已丢弃/断开由 line reader 处理 */ });

    socket.on('close', () => {
      clearTimeout(helloTimer);
      if (member && !member.replaced) this._removeMember(member, true);
    });
    socket.on('error', () => { /* close 随后触发，统一清理 */ });
  }

  /** 校验 hello；成功返回 member 并发 welcome+广播 peers，失败发 reject 返回 null。 */
  _handleHello(socket, remoteIp, msg, reject) {
    if (msg.v !== undefined && msg.v !== PROTOCOL_VERSION) { reject('bad_version'); return null; }
    if (msg.v === undefined || typeof msg.code !== 'string' ||
        typeof msg.id !== 'string' || !msg.id || msg.id.length > 128) {
      reject('bad_hello');
      return null;
    }
    // 配对码限流：同来源连续失败达阈值后冷却（§4.1）
    const now = Date.now();
    let rec = this._failures.get(remoteIp);
    if (rec && rec.cooldownUntil > now) { reject('bad_code'); return null; }
    if (rec && rec.cooldownUntil && rec.cooldownUntil <= now) {
      this._failures.delete(remoteIp);
      rec = null;
    }
    if (msg.code !== this._code) {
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

    const existing = this._members.get(msg.id);
    if (!existing && this._members.size + 1 >= this.opts.maxPeers) {
      reject('room_full');
      return null;
    }
    // 同 id 重连替换旧连接（§4.2）
    if (existing) {
      existing.replaced = true;
      this._members.delete(msg.id);
      try { existing.socket.destroy(); } catch (_) {}
    }
    const member = {
      id: msg.id,
      name: sanitizeName(msg.name, '未知设备'),
      socket,
      lastSeenAt: Date.now(),
      replaced: false,
    };
    this._members.set(member.id, member);
    writeLine(socket, { t: 'welcome', room: this.room, peers: this.peers() });
    this._broadcastPeers();
    return member;
  }

  _relayFromPeer(sender, msg) {
    const data = msg.data === undefined ? null : msg.data;
    const to = typeof msg.to === 'string' ? msg.to : undefined;
    // from 一律以连接真实 id 覆盖，防伪造（§5.1）
    if (to === undefined) {
      this.emit('message', { data, from: sender.id });
      for (const m of this._members.values()) {
        if (m.id !== sender.id) writeLine(m.socket, { t: 'msg', data, from: sender.id });
      }
    } else if (to === this.deviceId) {
      this.emit('message', { data, from: sender.id, to });
    } else if (to !== sender.id) {
      const target = this._members.get(to);
      if (target) writeLine(target.socket, { t: 'msg', data, to, from: sender.id });
      // 目标不存在：丢弃（§5.1）
    }
    // to === 发送者本人：不回显，丢弃
  }

  _broadcastPeers() {
    const list = this.peers();
    for (const m of this._members.values()) writeLine(m.socket, { t: 'peers', peers: list });
    this._emitStateAndPeers();
  }

  _removeMember(member, broadcast) {
    if (this._members.get(member.id) !== member) return; // 已被替换/移除
    this._members.delete(member.id);
    if (broadcast && this.role === 'host') this._broadcastPeers();
  }

  /* ---------- 加入者 ---------- */

  /**
   * 加入房间（手动 IP:端口兜底，不依赖 mDNS）。
   * join({ host, port, code, timeoutMs=5000 })
   * 成功 resolve state()；被拒 throw Error 且 err.reason 为
   * bad_code / bad_version / room_full / bad_hello。
   */
  async join({ host, port, code, timeoutMs = 5000 } = {}) {
    if (this.role !== 'none') throw new Error('already connected; call leave() first');
    if (!host || !port) throw new Error('join requires {host, port, code}');
    this._leaving = false;

    const socket = net.createConnection({ host, port });
    socket.setNoDelay(true);
    this._socket = socket;
    let welcomed = false;
    let badJson = 0;

    const result = new Promise((resolve, rejectPromise) => {
      const timer = setTimeout(() => {
        const err = new Error('join timeout');
        err.reason = 'timeout';
        socket.destroy();
        rejectPromise(err);
      }, timeoutMs);
      if (timer.unref) timer.unref();
      const fail = (reason, message) => {
        clearTimeout(timer);
        const err = new Error(message || ('join rejected: ' + reason));
        err.reason = reason;
        rejectPromise(err);
      };
      socket.once('error', (e) => {
        if (!welcomed) fail('connect_error', e.message);
      });
      socket.once('connect', () => {
        writeLine(socket, {
          t: 'hello', v: PROTOCOL_VERSION, code: String(code == null ? '' : code),
          name: this.deviceName, id: this.deviceId,
        });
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
              welcomed = true;
              clearTimeout(timer);
              this.role = 'peer';
              this.room = typeof msg.room === 'string' ? msg.room : null;
              this._peers = Array.isArray(msg.peers) ? msg.peers : [];
              this._startHeartbeat();
              this._emitStateAndPeers();
              resolve(this.state());
            } else if (msg.t === 'reject') {
              fail(typeof msg.reason === 'string' ? msg.reason : 'bad_hello');
              socket.destroy();
            }
            return;
          }

          switch (msg.t) {
            case 'msg': {
              const payload = { data: msg.data === undefined ? null : msg.data, from: msg.from };
              if (typeof msg.to === 'string') payload.to = msg.to;
              this.emit('message', payload);
              break;
            }
            case 'peers':
              if (Array.isArray(msg.peers)) {
                this._peers = msg.peers;
                this._emitStateAndPeers();
              }
              break;
            case 'ping':
              writeLine(socket, { t: 'pong' });
              break;
            case 'pong':
              this.emit('pong');
              break;
            case 'bye': // 主机解散房间
              this._emitError('host_left');
              socket.end();
              break;
            default:
              break; // 未知 t 忽略
          }
        },
        () => {});

      socket.on('close', () => {
        clearTimeout(timer);
        if (!welcomed) {
          if (this._socket === socket) this._socket = null;
          fail('closed', 'connection closed before welcome');
          return;
        }
        if (this._socket === socket) {
          this._socket = null;
          this.role = 'none';
          this.room = null;
          this._peers = [];
          this._stopHeartbeat();
          if (!this._leaving) this._emitError('disconnected');
          this._emitStateAndPeers();
        }
      });
    });

    try {
      return await result;
    } catch (e) {
      if (this._socket === socket) this._socket = null;
      this.role = 'none';
      this.room = null;
      this._peers = [];
      throw e;
    }
  }

  /* ---------- 发送 ---------- */

  /**
   * send(data, to?)：省略 to 等同广播；to 为 peerId 时定向。
   * 返回是否已发出；未连接/超限/不可序列化时派发 error 事件并返回 false。
   * 发送者本地不回显（§5.1）。
   */
  send(data, to) {
    if (this.role === 'none') {
      this._emitError('not_connected');
      return false;
    }
    const payload = data === undefined ? null : data;
    // 先序列化校验单行上限（含协议字段余量按最终报文算）
    let probe;
    try {
      probe = JSON.stringify({ t: 'msg', data: payload, to: to || undefined, from: this.deviceId });
    } catch (_) {
      this._emitError('not_serializable');
      return false;
    }
    if (Buffer.byteLength(probe, 'utf8') > MAX_LINE_BYTES) {
      this._emitError('message_too_large');
      return false;
    }

    if (this.role === 'host') {
      if (to === undefined) {
        let ok = true;
        for (const m of this._members.values()) {
          ok = writeLine(m.socket, { t: 'msg', data: payload, from: this.deviceId }) && ok;
        }
        return ok;
      }
      if (to === this.deviceId) return false; // 不回显
      const target = this._members.get(to);
      if (!target) return false;
      return writeLine(target.socket, { t: 'msg', data: payload, to, from: this.deviceId });
    }

    // peer：交给主机中继，from 由主机覆盖补全
    if (to === this.deviceId) return false;
    const msg = { t: 'msg', data: payload };
    if (to !== undefined) msg.to = to;
    return writeLine(this._socket, msg);
  }

  broadcast(data) {
    return this.send(data);
  }

  /** 主动探活：peer 向主机、host 向全部成员发 ping；收到 pong 派发 'pong'（仅 peer 侧）。 */
  ping() {
    if (this.role === 'host') {
      for (const m of this._members.values()) writeLine(m.socket, { t: 'ping' });
      return true;
    }
    if (this.role === 'peer') return writeLine(this._socket, { t: 'ping' });
    return false;
  }

  /* ---------- 离开 ---------- */

  async leave() {
    if (this.role === 'none') return;
    this._leaving = true;
    this._stopHeartbeat();

    if (this.role === 'host') {
      for (const m of this._members.values()) {
        writeLine(m.socket, { t: 'bye' });
        m.socket.end();
      }
      this._members.clear();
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
      const socket = this._socket;
      this._socket = null;
      this.role = 'none';
      this.room = null;
      this._peers = [];
      if (socket && !socket.destroyed) {
        writeLine(socket, { t: 'bye' });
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
          if (now - m.lastSeenAt > this.opts.heartbeatTimeoutMs) {
            this._removeMember(m, true); // 判定掉线，广播 peers
            m.socket.destroy();
          } else {
            writeLine(m.socket, { t: 'ping' });
          }
        }
      } else if (this.role === 'peer' && this._socket) {
        if (now - this._lastInboundAt > this.opts.heartbeatTimeoutMs) {
          this._emitError('host_timeout');
          this._socket.destroy(); // close 处理里回到未连接状态
        } else {
          writeLine(this._socket, { t: 'ping' });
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
   * discover(timeoutMs=3000) -> [{ room, host, address, addresses, port, instance, v, txt, self }]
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
      rooms.push({
        room: (e.txt && e.txt.room) || e.instance.split('.')[0],
        host: (e.txt && e.txt.host) || '',
        v: e.txt && e.txt.v ? Number(e.txt.v) : null,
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

function createLan(options) {
  return new Lan(options);
}

module.exports = {
  createLan,
  PROTOCOL_VERSION,
  MAX_LINE_BYTES,
  SERVICE_TYPE,
  // 供测试/调试的内部编解码（非协议 API）
  _dns: { buildPacket, parsePacket, encodeName, decodeName, encodeTxt, DNS_TYPE },
};
