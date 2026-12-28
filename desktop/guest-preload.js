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

/* 身份边界：桥只属于配置自己的 sdock:// 源。guest 导航到
 * 远程 https/file/data 后 preload 仍会注入，但不暴露任何
 * StarDock/StarDockLAN、不向宿主发消息——远程默认无桥；
 * 主进程还会按 guest 当前 URL + partition 再核对一次。 */
const BRIDGE_ALLOWED = (() => {
  try {
    return location.protocol === 'sdock:' && !location.port &&
      !location.username && !location.password &&
      /^p-[A-Za-z0-9_-]{1,64}$/.test(location.hostname);
  } catch (e) { return false; }
})();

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
  if (!BRIDGE_ALLOWED) return false;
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
if (BRIDGE_ALLOWED) {
  try { contextBridge.exposeInMainWorld('StarDockLAN', api); }
  catch (e) { try { window.StarDockLAN = api; } catch (e2) {} }
}

ipcRenderer.on('stardock-lan', (_event, detail) => {
  if (!BRIDGE_ALLOWED) return; // remote page: no LAN events, ever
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
if (BRIDGE_ALLOWED) ipcRenderer.sendToHost('stardock-lan-ready', {});

/* ------------------------------------------------------------------ *
 * window.StarDock — 内容能力 API v2（共享层 stardock-api.js，与
 * iOS/Android/PWA 同形；规范 docs/capability-api.md）。
 * 桌面宿主实现：keepAwake(powerSaveBlocker)/share(剪贴板降级)/
 * openExternal/notify(系统通知)/secureStore(safeStorage)/
 * addShortcut(桌面快捷方式)/files·photos(系统对话框)/clipboard/
 * lan(发现)/backgroundSync(主进程常驻调度+托盘)/widget(桌面小窗)/
 * permissionState；haptics/vibrate 无硬件如实 false；nfc 无宿主实现
 * false（Web NFC 视引擎）；
 * camera/microphone/location/sensors/bluetooth 走 Web 标准，
 * 主进程 session 权限闸按配置有效权限放行。
 * 通道：sendToHost('stardock-capability', {id,action,payload})，
 * 宿主回 {id, ok, result}；超时按失败。权限集由宿主在 dom-ready
 * 后经 _setPermissions 注入，撤销即时反映到 capabilities()。
 * ------------------------------------------------------------------ */
const { createStarDock } = require('./stardock-api.js');
let capSeq = 0;
const capPending = new Map();
/* Per-document nonce inside every capability id ("nonce:seq"):
 * a reply minted for a previous document can never resolve a
 * same-seq request in this one, because the pending map only
 * holds this document's nonce. The host echoes the id verbatim
 * and re-verifies generation+origin before sending the reply. */
const capNonce = (() => {
  try {
    const buf = new Uint8Array(16);
    const c = (typeof crypto !== 'undefined' && crypto) ||
      (window && window.crypto);
    if (c && c.getRandomValues) {
      c.getRandomValues(buf);
      return Array.from(buf, (b) => b.toString(16).padStart(2, '0')).join('');
    }
  } catch (e) { /* fall through to the weak nonce */ }
  return Math.random().toString(36).slice(2, 10) +
    Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
})();

function capRequest(action, payload) {
  return new Promise((resolve) => {
    if (!BRIDGE_ALLOWED) { resolve(false); return; }
    const id = capNonce + ':' + (++capSeq);
    const longWait = ['authorize', 'pickFile', 'pickMedia', 'saveFile']
      .includes(action);
    const timer = setTimeout(() => { capPending.delete(id); resolve(false); },
      longWait ? 300000 : 10000);
    capPending.set(id, (detail) => {
      clearTimeout(timer);
      resolve(detail && detail.result !== undefined ? detail.result
        : !!(detail && detail.ok));
    });
    try {
      ipcRenderer.sendToHost('stardock-capability', { id, action, payload: payload || {} });
    } catch (e) {
      capPending.delete(id); clearTimeout(timer); resolve(false);
    }
  });
}

const starDockApi = createStarDock({
  platform: 'desktop',
  env: window,
  permissions: null, // 宿主注入前未知；主进程对每个 action 再闸一次
  hostCaps: {
    keepAwake: true, share: true, openExternal: true,
    notifications: true, secureStore: true, shortcut: true,
    files: true, photos: true, clipboard: true, lan: true,
    backgroundSync: true, widget: true, permissionState: true
  },
  call: (action, payload) => capRequest(action, payload),
  authorize: async (perm) => !!(await capRequest('authorize', { perm })),
  syncHaptics: () => false,
  syncVibrate: () => false
});

if (BRIDGE_ALLOWED) {
  try { contextBridge.exposeInMainWorld('StarDock', starDockApi); }
  catch (e) { try { window.StarDock = starDockApi; } catch (e2) {} }
  // navigator.share polyfill (Electron has none; mobile ends
  // polyfill it): copy text/url to clipboard as the desktop
  // equivalent so share buttons do something instead of
  // throwing. Injected into the main world before page scripts.
  try {
    const { webFrame } = require('electron');
    webFrame.executeJavaScript(
      "try{if(!navigator.share){navigator.share=function(d){d=d||{};" +
      "var s=[d.title,d.text,d.url].filter(Boolean).join(' ');" +
      "if(navigator.clipboard&&navigator.clipboard.writeText)" +
      "return navigator.clipboard.writeText(s);" +
      "return Promise.resolve();};}" +
      "if(!navigator.canShare){navigator.canShare=function(d){" +
      "return !!(d&&(d.title||d.text||d.url));};}}catch(e){}");
  } catch (e) {}
}

/* 向宿主要 appVersion + 有效权限集（撤销后宿主亦会主动推送） */
if (BRIDGE_ALLOWED) capRequest('hostInfo', {}).then((info) => {
  if (info && typeof info === 'object') {
    if (info.appVersion) starDockApi.appVersion = String(info.appVersion);
    if (Array.isArray(info.permissions)) {
      starDockApi._setPermissions(info.permissions);
    }
  }
}).catch(() => {});

ipcRenderer.on('stardock-capability', (_event, detail) => {
  if (!BRIDGE_ALLOWED) return;
  if (!detail || typeof detail.id !== 'string') return;
  const done = capPending.get(detail.id);
  if (done) { capPending.delete(detail.id); done(detail); }
});
ipcRenderer.on('stardock-sync', (_event, detail) => {
  if (!BRIDGE_ALLOWED) return;
  try {
    window.dispatchEvent(new CustomEvent('stardock-sync', { detail }));
  } catch (e) { /* 页面环境异常时不拖垮注入层 */ }
});
ipcRenderer.on('stardock-permissions', (_event, detail) => {
  if (!BRIDGE_ALLOWED) return;
  if (detail && Array.isArray(detail.permissions)) {
    starDockApi._setPermissions(detail.permissions);
  }
});
