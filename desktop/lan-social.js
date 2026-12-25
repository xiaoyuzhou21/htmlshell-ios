// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/**
 * 星坞 StarDock 局域网联机社交层（纯逻辑，零依赖，Node/浏览器通用形状）。
 * wire 协议仍以 docs/lan-protocol.md + lan.js 为准；本模块只做：
 * 房间模板预设、邀请链接（fragment 口径）拼/解、NFC NDEF URI 记录、
 * 回放文件（.stardock-replay NDJSON）编解码与播放器、本机历史排行榜、
 * 手机手柄输入批处理。全部本地、无账号、无服务器。
 */

const ROLES = ['player', 'spectator', 'display', 'controller'];
const READONLY_ROLES = ['spectator', 'display'];

/** 房间模板：联机包 + 房间预设。字段只增不改，旧端忽略未知字段。 */
const TEMPLATES = {
  quiz: { id: 'quiz', name: '抢答', minPlayers: 2, maxPlayers: 16, roles: ['player', 'display'], spectator: true, spectatorDelayMs: 0, resumeSeatMs: 90000, allowApprove: true, encOnly: false, durationMin: 15, pkg: 'com.xiaoyuzhou21.lan-quiz' },
  draw: { id: 'draw', name: '你画我猜', minPlayers: 2, maxPlayers: 12, roles: ['player', 'controller', 'spectator'], spectator: true, spectatorDelayMs: 10000, resumeSeatMs: 180000, allowApprove: true, encOnly: false, durationMin: 20, pkg: 'com.xiaoyuzhou21.draw-guess' },
  board: { id: 'board', name: '桌游', minPlayers: 2, maxPlayers: 8, roles: ['player', 'controller', 'display', 'spectator'], spectator: true, spectatorDelayMs: 15000, resumeSeatMs: 600000, allowApprove: true, encOnly: false, durationMin: 45, pkg: 'com.xiaoyuzhou21.lan-board' },
  vote: { id: 'vote', name: '投票', minPlayers: 2, maxPlayers: 16, roles: ['player', 'controller', 'display'], spectator: true, spectatorDelayMs: 0, resumeSeatMs: 180000, allowApprove: true, encOnly: false, durationMin: 10, pkg: 'com.xiaoyuzhou21.lan-vote' },
  class: { id: 'class', name: '课堂', minPlayers: 2, maxPlayers: 16, roles: ['player', 'controller', 'display', 'spectator'], spectator: true, spectatorDelayMs: 0, resumeSeatMs: 600000, allowApprove: true, encOnly: false, durationMin: 45, pkg: 'com.xiaoyuzhou21.lan-class' },
  party: { id: 'party', name: '派对', minPlayers: 2, maxPlayers: 16, roles: ['player', 'controller', 'spectator'], spectator: true, spectatorDelayMs: 0, resumeSeatMs: 90000, allowApprove: true, encOnly: false, durationMin: 30, pkg: null },
};

function getTemplate(id) {
  return Object.prototype.hasOwnProperty.call(TEMPLATES, id) ? TEMPLATES[id] : null;
}

/** 模板 -> lan.host(room, opts) 预设（调用方显式 opts 优先）。 */
function templateHostOpts(id, overrides) {
  const t = getTemplate(id);
  if (!t) return { ...(overrides || {}) };
  return {
    template: t.id,
    maxPeers: t.maxPlayers,
    resumeSeatMs: t.resumeSeatMs,
    spectatorDelayMs: t.spectatorDelayMs,
    allowApprove: t.allowApprove,
    encOnly: t.encOnly,
    ...(overrides || {}),
  };
}

/* ---------------- 邀请链接（参数只进 fragment） ---------------- */

const INVITE_BASE = 'https://xiaoyuzhou21.github.io/htmlshell-ios/invite/';

function isPrivateHost(host) {
  if (typeof host !== 'string' || !host) return false;
  const h = host.trim().toLowerCase().replace(/^\[|\]$/g, '');
  if (h === 'localhost' || h.endsWith('.local')) return true;
  const m = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (m) {
    const [a, b] = [Number(m[1]), Number(m[2])];
    if ([a, b, Number(m[3]), Number(m[4])].some((n) => n > 255)) return false;
    return a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) || (a === 169 && b === 254);
  }
  return h.startsWith('fe8') || h.startsWith('fe9') || h.startsWith('fea') ||
    h.startsWith('feb') || h.startsWith('fc') || h.startsWith('fd');
}

/**
 * 生成邀请链接。邀请链接 = 房间钥匙：只发给要邀请的人。
 * exp 默认 2 小时；secret 带上即扫码级已验证加密。
 */
function buildInviteLink({ host, port, code, room, secret, template, role, pkg, exp, now } = {}) {
  if (!isPrivateHost(host)) throw new Error('invite host must be a LAN address');
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('invite port invalid');
  if (!/^\d{4}$/.test(String(code || ''))) throw new Error('invite code must be 4 digits');
  const p = new URLSearchParams();
  p.set('v', '1'); p.set('host', host); p.set('port', String(port)); p.set('code', String(code));
  if (room) p.set('room', String(room).slice(0, 48));
  if (secret) {
    if (!/^[A-Za-z0-9_-]{22,24}$/.test(String(secret))) throw new Error('invite secret invalid');
    p.set('s', String(secret));
  }
  if (template && getTemplate(template)) p.set('tpl', template);
  if (role && ROLES.includes(role)) p.set('role', role);
  if (pkg && /^[a-zA-Z0-9._-]{1,128}$/.test(String(pkg))) p.set('pkg', String(pkg));
  const expSec = Number.isInteger(exp) ? exp
    : Math.floor(((now || Date.now())) / 1000) + 2 * 3600;
  p.set('exp', String(expSec));
  return INVITE_BASE + '#' + p.toString();
}

/** 解析邀请链接；query 里出现 host/code/s 一律拒绝（防钥匙进服务器日志）。 */
function parseInviteLink(url, now) {
  let u;
  try { u = new URL(String(url)); } catch (_) { return { ok: false, reason: 'bad_url' }; }
  for (const k of ['host', 'code', 's']) {
    if (u.searchParams.has(k)) return { ok: false, reason: 'secret_in_query' };
  }
  const p = new URLSearchParams(u.hash.replace(/^#/, ''));
  if (p.get('v') !== '1') return { ok: false, reason: 'bad_version' };
  const host = p.get('host') || '';
  const port = Number(p.get('port'));
  const code = p.get('code') || '';
  if (!isPrivateHost(host)) return { ok: false, reason: 'not_lan' };
  if (!Number.isInteger(port) || port < 1 || port > 65535) return { ok: false, reason: 'bad_port' };
  if (!/^\d{4}$/.test(code)) return { ok: false, reason: 'bad_code' };
  const secret = p.get('s') || null;
  if (secret && !/^[A-Za-z0-9_-]{22,24}$/.test(secret)) return { ok: false, reason: 'bad_secret' };
  const exp = p.get('exp') ? Number(p.get('exp')) : null;
  if (exp !== null && (!Number.isFinite(exp) || exp * 1000 < (now || Date.now()))) {
    return { ok: false, reason: 'expired' };
  }
  const role = ROLES.includes(p.get('role')) ? p.get('role') : null;
  const tpl = getTemplate(p.get('tpl')) ? p.get('tpl') : null;
  return {
    ok: true, host, port, code, secret,
    room: (p.get('room') || '').slice(0, 48) || null,
    template: tpl, role,
    pkg: /^[a-zA-Z0-9._-]{1,128}$/.test(p.get('pkg') || '') ? p.get('pkg') : null,
    exp, verified: !!secret,
  };
}

function buildJoinDeepLink(inv) {
  const p = new URLSearchParams();
  p.set('host', inv.host); p.set('port', String(inv.port)); p.set('code', inv.code);
  if (inv.room) p.set('room', inv.room);
  if (inv.secret) p.set('s', inv.secret);
  if (inv.role) p.set('role', inv.role);
  if (inv.template) p.set('tpl', inv.template);
  return 'stardock://join?' + p.toString();
}

/* ---------------- NFC：NDEF URI 记录（碰一碰 = 打开邀请链接） ---------------- */

const NDEF_URI_PREFIXES = ['https://www.', 'http://www.', 'https://', 'http://'];

/** 把邀请链接编码为单条 NDEF URI 记录字节（可直接写 NFC 贴纸）。 */
function nfcNdefUriRecord(url) {
  const s = String(url);
  let prefix = 0x00; let rest = s;
  const codes = [0x02, 0x01, 0x04, 0x03]; // NFC Forum URI RTD 前缀码
  for (let i = 0; i < NDEF_URI_PREFIXES.length; i++) {
    if (s.startsWith(NDEF_URI_PREFIXES[i])) {
      prefix = codes[i]; rest = s.slice(NDEF_URI_PREFIXES[i].length); break;
    }
  }
  const payload = Buffer.concat([Buffer.from([prefix]), Buffer.from(rest, 'utf8')]);
  const short = payload.length < 256;
  const header = Buffer.from([0xd1, 0x01, ...(short ? [payload.length] : [
    (payload.length >>> 24) & 255, (payload.length >>> 16) & 255,
    (payload.length >>> 8) & 255, payload.length & 255]), 0x55]); // MB|ME|SR?, TNF=1, type 'U'
  if (!short) header[0] = 0xc1;
  return Buffer.concat([header, payload]);
}

function parseNfcNdefUriRecord(buf) {
  const b = Buffer.isBuffer(buf) ? buf : Buffer.from(buf || []);
  if (b.length < 4 || (b[0] & 0x07) !== 0x01 || b[1] !== 0x01) return null;
  const short = !!(b[0] & 0x10);
  const len = short ? b[2] : b.readUInt32BE(2);
  const typeAt = short ? 3 : 6;
  if (b[typeAt] !== 0x55 || b.length < typeAt + 1 + len || len < 1) return null;
  const payload = b.subarray(typeAt + 1, typeAt + 1 + len);
  const prefixMap = { 0x00: '', 0x01: 'http://www.', 0x02: 'https://www.', 0x03: 'http://', 0x04: 'https://' };
  if (!(payload[0] in prefixMap)) return null;
  return prefixMap[payload[0]] + payload.subarray(1).toString('utf8');
}

/* ---------------- 回放：.stardock-replay（NDJSON） ---------------- */

/**
 * 回放 = 消息流不是录像：首行清单，其后每行 {ts,from,to?,data,seq?}。
 * 页面以只读模式收到历史消息重建画面（官方模板示范）。
 */
function encodeReplay(replay) {
  const head = {
    format: 'stardock-replay', version: 1,
    room: replay.room || null, template: replay.template || null,
    startedAt: replay.startedAt || null, host: replay.host || null,
    peers: Array.isArray(replay.peers) ? replay.peers : [],
    note: 'message-stream replay, not video; recorded with host opt-in',
  };
  const lines = [JSON.stringify(head)];
  for (const e of replay.events || []) {
    lines.push(JSON.stringify({
      ts: e.ts, from: e.from,
      ...(e.to ? { to: e.to } : {}),
      ...(Number.isSafeInteger(e.seq) ? { seq: e.seq } : {}),
      data: e.data === undefined ? null : e.data,
    }));
  }
  return lines.join('\n') + '\n';
}

function decodeReplay(text, maxEvents) {
  const lines = String(text || '').split('\n').filter((l) => l.trim());
  if (!lines.length) return { ok: false, reason: 'empty' };
  let head;
  try { head = JSON.parse(lines[0]); } catch (_) { return { ok: false, reason: 'bad_header' }; }
  if (!head || head.format !== 'stardock-replay' || head.version !== 1) {
    return { ok: false, reason: 'bad_header' };
  }
  const cap = Number.isInteger(maxEvents) && maxEvents > 0 ? maxEvents : 100000;
  const events = [];
  for (let i = 1; i < lines.length && events.length < cap; i++) {
    let e;
    try { e = JSON.parse(lines[i]); } catch (_) { return { ok: false, reason: 'bad_event', line: i + 1 }; }
    if (!e || typeof e.ts !== 'number' || typeof e.from !== 'string') {
      return { ok: false, reason: 'bad_event', line: i + 1 };
    }
    events.push(e);
  }
  events.sort((a, b) => a.ts - b.ts);
  return { ok: true, header: head, events, truncated: lines.length - 1 > cap };
}

/** 回放播放器：play/pause/seek/setSpeed，onMessage({data,from,to,ts,replay:true})。 */
function createReplayPlayer(replay, { onMessage, onEnd, speed = 1 } = {}) {
  const events = (replay.events || []).slice();
  const t0 = events.length ? events[0].ts : 0;
  let idx = 0; let timer = null; let playing = false; let curSpeed = speed > 0 ? speed : 1;
  let anchorWall = 0; let anchorTs = t0;
  const clear = () => { if (timer) { clearTimeout(timer); timer = null; } };
  function schedule() {
    clear();
    if (!playing) return;
    if (idx >= events.length) { playing = false; if (onEnd) onEnd(); return; }
    const targetTs = events[idx].ts;
    const delay = Math.max(0, (targetTs - anchorTs) / curSpeed - (Date.now() - anchorWall));
    timer = setTimeout(() => {
      const nowTs = anchorTs + (Date.now() - anchorWall) * curSpeed;
      while (idx < events.length && events[idx].ts <= nowTs + 1) {
        const e = events[idx++];
        if (onMessage) onMessage({ data: e.data, from: e.from, to: e.to, seq: e.seq, ts: e.ts, replay: true });
      }
      schedule();
    }, Math.min(delay, 1000));
    if (timer.unref) timer.unref();
  }
  return {
    play() {
      if (playing) return;
      if (idx >= events.length) idx = 0;
      playing = true; anchorWall = Date.now();
      anchorTs = idx < events.length ? events[idx].ts : t0;
      schedule();
    },
    pause() { playing = false; clear(); },
    seek(ts) {
      idx = events.findIndex((e) => e.ts >= ts);
      if (idx < 0) idx = events.length;
      anchorWall = Date.now(); anchorTs = ts;
      if (playing) schedule();
    },
    setSpeed(s) { if (s > 0) { curSpeed = s; anchorWall = Date.now(); anchorTs = idx < events.length ? events[idx].ts : t0; if (playing) schedule(); } },
    get playing() { return playing; },
    get position() { return idx; },
    get total() { return events.length; },
  };
}

/* ---------------- 本机历史排行榜（本地、房主权威计分） ---------------- */

/**
 * storage: {get(key)->string|null, set(key,string)}（localStorage 形状）。
 * 身份以设备 id 为准、显示名仅展示；不联网、不做全球榜。
 */
function createLeaderboard(storage, key) {
  const storeKey = key || 'stardock-lan-leaderboard-v1';
  let db = {};
  try { db = JSON.parse((storage && storage.get(storeKey)) || '{}') || {}; } catch (_) { db = {}; }
  const save = () => { try { if (storage) storage.set(storeKey, JSON.stringify(db)); } catch (_) {} };
  return {
    /** 一局结束时由房主调用：entries=[{id,name,score}]，跨局累计。 */
    addResult(template, entries, at) {
      const tpl = getTemplate(template) ? template : 'party';
      db[tpl] = db[tpl] || {};
      for (const e of entries || []) {
        if (!e || typeof e.id !== 'string' || !e.id || typeof e.score !== 'number') continue;
        const cur = db[tpl][e.id] || { id: e.id, name: '', total: 0, games: 0, best: null, lastAt: null };
        cur.name = String(e.name || cur.name || '').slice(0, 32);
        cur.total += e.score; cur.games += 1;
        cur.best = cur.best === null ? e.score : Math.max(cur.best, e.score);
        cur.lastAt = at || Date.now();
        db[tpl][e.id] = cur;
      }
      save();
      return this.top(tpl);
    },
    top(template, n) {
      const rows = Object.values(db[template] || {});
      rows.sort((a, b) => b.total - a.total || b.games - a.games);
      return rows.slice(0, Number.isInteger(n) && n > 0 ? n : 20);
    },
    reset(template) {
      if (template) delete db[template]; else db = {};
      save();
    },
  };
}

/* ---------------- 手机手柄输入批处理（≤40ms 打包） ---------------- */

/** 高频小包输入合并：push(input) 后每 intervalMs 发一帧 {kind:'input-batch',inputs:[...]}。 */
function createInputBatcher(send, { intervalMs = 40, maxBatch = 64 } = {}) {
  let queue = []; let timer = null;
  const flush = () => {
    if (timer) { clearTimeout(timer); timer = null; }
    if (!queue.length) return true;
    const inputs = queue; queue = [];
    return send({ kind: 'input-batch', inputs });
  };
  return {
    push(input) {
      queue.push(input);
      if (queue.length >= maxBatch) return flush();
      if (!timer) {
        timer = setTimeout(flush, intervalMs);
        if (timer.unref) timer.unref();
      }
      return true;
    },
    flush,
    get pending() { return queue.length; },
  };
}

module.exports = {
  ROLES, READONLY_ROLES, TEMPLATES, getTemplate, templateHostOpts,
  INVITE_BASE, isPrivateHost, buildInviteLink, parseInviteLink, buildJoinDeepLink,
  nfcNdefUriRecord, parseNfcNdefUriRecord,
  encodeReplay, decodeReplay, createReplayPlayer,
  createLeaderboard, createInputBatcher,
};
