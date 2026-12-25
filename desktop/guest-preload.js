// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * guest-preload.js — 注入每个打开的 HTML 页面（webview guest）
 * 按 docs/lan-protocol.md §6 注入 window.StarDockLAN：
 *   available / send(data,to) / broadcast(data) / onMessage(cb) / peers() / state()
 * 并派发 DOM 事件 'stardock-lan'（detail.kind: message|peers|state|error|sync）。
 * 页面不接触 socket / IP / 配对码 / 文件系统。
 * 通道：sendToHost('stardock-lan-send') → 宿主渲染层 → 主进程 lan.js；
 *       宿主 webview.send('stardock-lan', detail) → 本脚本转发给页面。
 */
const { ipcRenderer, contextBridge } = require('electron');

let peersCache = [];
let stateCache = { connected: false, role: 'none', state: 'idle', reconnecting: false, room: null, selfId: '', peerCount: 0 };
const messageCallbacks = new Set();

function dispatch(detail) {
  try {
    window.dispatchEvent(new CustomEvent('stardock-lan', { detail }));
  } catch (e) { /* 页面环境异常时不拖垮注入层 */ }
}

function checkSerializable(data) {
  let json;
  try { json = JSON.stringify(data); } catch (e) { return 'not_serializable'; }
  if (json === undefined) return 'not_serializable';
  const bytes = typeof TextEncoder !== 'undefined' ? new TextEncoder().encode(json).length : json.length;
  if (bytes > 8 * 1024 * 1024) return 'message_too_large'; // v2 chunk 上限 8MB（单行 256KB 由传输层分片）
  return null;
}

function sendInternal(data, to) {
  const problem = checkSerializable(data);
  if (problem) {
    dispatch({ kind: 'error', reason: problem });
    return false;
  }
  ipcRenderer.sendToHost('stardock-lan-send', { data, to: to || null });
  return true;
}

const api = {
  available: true,
  send(data, to) { return sendInternal(data, to); },
  broadcast(data) { return sendInternal(data, null); },
  onMessage(cb) {
    if (typeof cb !== 'function') return () => {};
    messageCallbacks.add(cb);
    return () => messageCallbacks.delete(cb);
  },
  peers() { return peersCache.slice(); },
  state() { return Object.assign({}, stateCache); }
};

/* contextIsolation: direct window assignment is invisible to the
 * page main world — must go through contextBridge. */
try { contextBridge.exposeInMainWorld('StarDockLAN', api); }
catch (e) { try { window.StarDockLAN = api; } catch (e2) {} }

ipcRenderer.on('stardock-lan', (_event, detail) => {
  if (!detail || typeof detail !== 'object') return;
  if (detail.kind === 'message') {
    const msg = { data: detail.data, from: detail.from, fromName: detail.fromName };
    if (detail.to) msg.to = detail.to;
    if (typeof detail.seq === 'number') msg.seq = detail.seq; // v2 replay-log 序号（已去重）
    if (detail.replay) msg.replay = true; // 断线补发的消息
    messageCallbacks.forEach((cb) => { try { cb(msg); } catch (e) {} });
    dispatch(Object.assign({ kind: 'message' }, msg));
  } else if (detail.kind === 'peers') {
    peersCache = Array.isArray(detail.peers) ? detail.peers : [];
    dispatch({ kind: 'peers', peers: peersCache.slice() });
  } else if (detail.kind === 'state') {
    stateCache = Object.assign({}, stateCache, detail.state || {});
    dispatch({ kind: 'state', state: api.state() });
  } else if (detail.kind === 'error') {
    dispatch({ kind: 'error', reason: detail.reason || 'unknown' });
  } else if (detail.kind === 'sync') {
    // sync 钩子：peer-joined/peer-resumed 时房主页面应定向发 snapshot；reconnected 时可请求补发
    dispatch({ kind: 'sync', syncKind: detail.syncKind, peer: detail.peer, peers: detail.peers, reason: detail.reason });
  }
});

/* 页面就绪后向宿主索要当前快照（peers/state），避免错过建房后的状态 */
ipcRenderer.sendToHost('stardock-lan-ready', {});

/* ------------------------------------------------------------------ *
 * window.StarDock — 内容能力 API（规范 docs/capability-api.md，与移动同形）
 * 桌面降级口径：haptics/vibrate 无硬件 → no-op 返回 false；
 * keepAwake 经宿主→主进程 powerSaveBlocker 真实现；
 * share 复制分享文案到剪贴板（桌面无系统分享面板的可靠入口）；
 * openExternal 只放行 http/https，经主进程 shell.openExternal。
 * 通道：sendToHost('stardock-capability', {id,action,payload})，
 * 宿主以 webview.send('stardock-capability', {id,ok}) 回执；
 * 3 秒无回执按失败 resolve(false)，永不抛错拖垮页面。
 * ------------------------------------------------------------------ */
let capSeq = 0;
const capPending = new Map();

function capRequest(action, payload) {
  return new Promise((resolve) => {
    const id = ++capSeq;
    const timer = setTimeout(() => { capPending.delete(id); resolve(false); }, 3000);
    capPending.set(id, (ok) => { clearTimeout(timer); resolve(!!ok); });
    try {
      ipcRenderer.sendToHost('stardock-capability', { id, action, payload: payload || {} });
    } catch (e) {
      capPending.delete(id); clearTimeout(timer); resolve(false);
    }
  });
}

function isHttpUrl(u) {
  try {
    const parsed = new URL(String(u || ''));
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch (e) { return false; }
}

const starDockApi = {
  available: true,
  version: 1,
  platform: 'desktop',
  capabilities() {
    return { haptics: false, vibrate: false, keepAwake: true, share: true, openExternal: true, device: true };
  },
  /* 桌面无振动硬件：如实降级，返回 false 表示未执行 */
  haptics() { return false; },
  vibrate() { return false; },
  keepAwake(on) { return capRequest('keepAwake', { on: !!on }); },
  device() {
    const nav = window.navigator || {};
    const scr = window.screen || {};
    return {
      platform: 'desktop',
      userAgent: String(nav.userAgent || ''),
      language: String(nav.language || ''),
      screen: {
        width: scr.width || 0, height: scr.height || 0,
        devicePixelRatio: window.devicePixelRatio || 1
      },
      touch: (nav.maxTouchPoints || 0) > 0,
      maxTouchPoints: nav.maxTouchPoints || 0
    };
  },
  share(opts) {
    const o = opts && typeof opts === 'object' ? opts : {};
    const title = String(o.title || '').slice(0, 200);
    const text = String(o.text || '').slice(0, 1000);
    const url = o.url ? String(o.url).slice(0, 2048) : '';
    if (url && !isHttpUrl(url)) return Promise.resolve(false);
    if (!title && !text && !url) return Promise.resolve(false);
    return capRequest('share', { title, text, url });
  },
  openExternal(url) {
    if (!isHttpUrl(url)) return Promise.resolve(false);
    return capRequest('openExternal', { url: String(url).slice(0, 2048) });
  }
};

try { contextBridge.exposeInMainWorld('StarDock', starDockApi); }
catch (e) { try { window.StarDock = starDockApi; } catch (e2) {} }

ipcRenderer.on('stardock-capability', (_event, detail) => {
  if (!detail || typeof detail.id !== 'number') return;
  const done = capPending.get(detail.id);
  if (done) { capPending.delete(detail.id); done(detail.ok); }
});
