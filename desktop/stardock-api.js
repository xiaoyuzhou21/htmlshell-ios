// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * stardock-api.js — window.StarDock 内容能力 API v2（单一真源，UMD）
 * 规范：docs/capability-api.md。四端（iOS/Android/桌面/PWA）共用本文件
 * （tools/sync-stardock-api.py 同步副本，测试校验哈希一致），差异只在
 * 宿主适配器 host：
 *   host = {
 *     platform: 'ios'|'android'|'desktop'|'pwa',
 *     appVersion: string,
 *     permissions: string[]|null,   // 有效权限集；null=未知（PWA，浏览器管）
 *     hostCaps: {cap: bool},        // 宿主原生实现的能力（true 时不走 Web 回退，
 *                                   // 宿主拒绝即拒绝，防回退绕过权限闸）
 *     call(action, payload) -> Promise<any|false>,  // 原生桥；false=拒绝/失败
 *     syncHaptics(style)->bool, syncVibrate(pattern)->bool,
 *     deviceInfo() -> object|null,  // 宿主补充字段
 *     authorize(perm) -> Promise<bool>, // once/session 宿主确认；缺省=已授权
 *     env: window  // 测试注入；缺省全局
 *   }
 * 约定：永不抛错；不支持/未授权/失败 = false（异步 Promise<false>）；
 * 调用前先 capabilities() 探测。订阅型返回 unsubscribe 函数。
 */
(function (global, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockAPI = api;
})(typeof self !== 'undefined' ? self : this, function () {
  const API_VERSION = 2;
  /* 能力 -> 所需权限（null = 无需 manifest 权限，宿主限频/系统确认代偿） */
  const CAPABILITY_PERMISSION = {
    files: 'files', photos: 'photos', camera: 'camera',
    microphone: 'microphone', location: 'location', sensors: 'sensors',
    vibrate: null, haptics: null, keepAwake: null,
    notifications: 'notifications', shortcut: null, widget: null,
    share: null, bluetooth: 'bluetooth', nfc: 'nfc', lan: 'lan',
    database: 'storage', secureStore: 'secureStore',
    backgroundSync: 'backgroundSync', openExternal: null, device: null,
    clipboard: 'clipboard'
  };
  const CAPABILITIES = Object.keys(CAPABILITY_PERMISSION);

  function isHttpUrl(u) {
    try {
      const p = new URL(String(u || ''));
      return p.protocol === 'http:' || p.protocol === 'https:';
    } catch (e) { return false; }
  }
  function clip(s, n) { return String(s == null ? '' : s).slice(0, n); }

  function createStarDock(host) {
    host = host || {};
    const env = host.env || (typeof window !== 'undefined' ? window : {});
    const nav = env.navigator || {};
    const doc = env.document || null;
    const platform = host.platform || 'pwa';
    const hostCaps = host.hostCaps || {};
    let permissions = Array.isArray(host.permissions)
      ? host.permissions.slice() : null;

    function permOk(cap) {
      const perm = CAPABILITY_PERMISSION[cap];
      if (!perm || permissions === null) return true;
      return permissions.includes(perm);
    }
    /* Web 标准可用性探测（宿主未实现时的回退面） */
    function webOk(cap) {
      switch (cap) {
        case 'files': case 'photos': case 'camera':
          return !!(doc && doc.createElement);
        case 'microphone':
          return !!(nav.mediaDevices && nav.mediaDevices.getUserMedia &&
                    typeof env.MediaRecorder !== 'undefined');
        case 'location': return !!nav.geolocation;
        case 'sensors':
          return typeof env.DeviceMotionEvent !== 'undefined' ||
                 typeof env.DeviceOrientationEvent !== 'undefined';
        case 'vibrate': return typeof nav.vibrate === 'function';
        case 'haptics': return false;
        case 'keepAwake': return !!(nav.wakeLock && nav.wakeLock.request);
        case 'notifications': return typeof env.Notification !== 'undefined';
        case 'shortcut': case 'widget': return false;
        case 'share': return typeof nav.share === 'function';
        case 'bluetooth': return !!(nav.bluetooth && nav.bluetooth.requestDevice);
        case 'nfc': return typeof env.NDEFReader !== 'undefined';
        case 'lan': return !!(env.StarDockLAN && env.StarDockLAN.available);
        case 'database': return typeof env.indexedDB !== 'undefined';
        case 'secureStore':
          return !!(env.crypto && env.crypto.subtle &&
                    typeof env.indexedDB !== 'undefined');
        case 'backgroundSync':
          return !!(nav.serviceWorker &&
                    typeof env.SyncManager !== 'undefined');
        case 'openExternal': return true;
        case 'device': return true;
        case 'clipboard':
          return !!(nav.clipboard && nav.clipboard.writeText);
        default: return false;
      }
    }
    function capabilities() {
      const out = {};
      for (const cap of CAPABILITIES) {
        out[cap] = permOk(cap) && (hostCaps[cap] === true || webOk(cap));
      }
      return out;
    }
    /* 宿主可在权限变更后推送新有效集（撤销即时生效于探测与调用） */
    function setPermissions(list) {
      permissions = Array.isArray(list) ? list.slice() : null;
    }
    async function authorize(cap) {
      const perm = CAPABILITY_PERMISSION[cap];
      if (!perm) return true;
      if (permissions !== null && !permissions.includes(perm)) return false;
      if (typeof host.authorize === 'function') {
        try { return !!(await host.authorize(perm)); } catch (e) { return false; }
      }
      return true;
    }
    /* 原生桥调用：宿主声明实现该能力时结果为准（含拒绝）；否则返回
     * undefined 表示走 Web 回退。 */
    async function hostCall(cap, action, payload) {
      if (hostCaps[cap] !== true || typeof host.call !== 'function') {
        return undefined;
      }
      try {
        const r = await host.call(action, payload || {});
        return r === undefined ? false : r;
      } catch (e) { return false; }
    }
    function guard(cap, fn) {
      return async (...args) => {
        try {
          if (!capabilities()[cap]) return false;
          if (!(await authorize(cap))) return false;
          const r = await fn(...args);
          return r === undefined ? false : r;
        } catch (e) { return false; }
      };
    }

    /* ---------- 文件/相册/相机（系统选取器即授权边界） ---------- */
    function pickViaInput(opts) {
      return new Promise((resolve) => {
        if (!doc || !doc.createElement) return resolve(false);
        const input = doc.createElement('input');
        input.type = 'file';
        if (opts.accept) input.accept = opts.accept;
        if (opts.multiple) input.multiple = true;
        if (opts.capture) input.setAttribute('capture', opts.capture);
        input.style.display = 'none';
        let done = false;
        const finish = (v) => {
          if (done) return; done = true;
          try { input.remove(); } catch (e) {}
          resolve(v);
        };
        input.addEventListener('change', () => {
          const files = Array.from(input.files || []);
          finish(files.length ? files.map((f) => ({
            name: f.name, size: f.size, type: f.type,
            lastModified: f.lastModified, file: f
          })) : false);
        });
        input.addEventListener('cancel', () => finish(false));
        (doc.body || doc.documentElement).appendChild(input);
        input.click();
        /* cancel 事件老引擎不发：窗口重新聚焦后仍无文件按取消处理 */
        if (env.addEventListener) {
          const onFocus = () => setTimeout(() => {
            if (!input.files || !input.files.length) finish(false);
          }, 600);
          env.addEventListener('focus', onFocus, { once: true });
        }
      });
    }
    const pickFile = guard('files', async (opts) => {
      opts = opts || {};
      const viaHost = await hostCall('files', 'pickFile', {
        accept: clip(opts.accept, 200), multiple: !!opts.multiple });
      if (viaHost !== undefined) return viaHost;
      return pickViaInput({ accept: opts.accept, multiple: opts.multiple });
    });
    const pickMedia = guard('photos', async (opts) => {
      opts = opts || {};
      const kind = ['image', 'video'].includes(opts.kind) ? opts.kind : 'any';
      const viaHost = await hostCall('photos', 'pickMedia', {
        kind, multiple: !!opts.multiple });
      if (viaHost !== undefined) return viaHost;
      const accept = kind === 'image' ? 'image/*'
        : kind === 'video' ? 'video/*' : 'image/*,video/*';
      return pickViaInput({ accept, multiple: opts.multiple });
    });
    const takePhoto = guard('camera', async () => {
      const viaHost = await hostCall('camera', 'takePhoto', {});
      if (viaHost !== undefined) return viaHost;
      const picked = await pickViaInput(
        { accept: 'image/*', capture: 'environment' });
      return picked && picked[0] ? picked[0] : false;
    });
    const saveFile = guard('files', async (opts) => {
      opts = opts || {};
      const name = clip(opts.name || 'download', 200)
        .replace(/[\\/:*?"<>|]/g, '_') || 'download';
      let blob = null;
      if (opts.blob && typeof env.Blob !== 'undefined' &&
          opts.blob instanceof env.Blob) blob = opts.blob;
      else if (typeof opts.text === 'string') {
        blob = new env.Blob([opts.text],
          { type: clip(opts.type, 100) || 'text/plain' });
      } else if (typeof opts.dataUrl === 'string' &&
                 /^data:[^;,]*;base64,/.test(opts.dataUrl)) {
        const bin = env.atob(opts.dataUrl.split(',')[1]);
        const bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
        blob = new env.Blob([bytes],
          { type: clip(opts.type, 100) || 'application/octet-stream' });
      }
      if (!blob || blob.size > 50 * 1024 * 1024) return false;
      if (hostCaps.files === true && typeof host.call === 'function') {
        const buf = new Uint8Array(await blob.arrayBuffer());
        let bin = '';
        for (let i = 0; i < buf.length; i += 32768) {
          bin += String.fromCharCode.apply(null, buf.subarray(i, i + 32768));
        }
        const r = await host.call('saveFile', {
          name, type: blob.type, dataUrl: 'data:' + (blob.type || 'application/octet-stream') +
            ';base64,' + env.btoa(bin) });
        return !!r;
      }
      if (!doc || !env.URL || !env.URL.createObjectURL) return false;
      const url = env.URL.createObjectURL(blob);
      const a = doc.createElement('a');
      a.href = url; a.download = name;
      (doc.body || doc.documentElement).appendChild(a);
      a.click();
      setTimeout(() => { try { a.remove(); env.URL.revokeObjectURL(url); } catch (e) {} }, 4000);
      return true;
    });

    /* ---------- 麦克风：定长录音（上限 60s） ---------- */
    const recordAudio = guard('microphone', async (opts) => {
      const viaHost = await hostCall('microphone', 'recordAudio', opts || {});
      if (viaHost !== undefined) return viaHost;
      const durationMs = Math.min(60000,
        Math.max(200, Number((opts || {}).durationMs) || 3000));
      const stream = await nav.mediaDevices.getUserMedia({ audio: true });
      try {
        const rec = new env.MediaRecorder(stream);
        const chunks = [];
        rec.addEventListener('dataavailable', (e) => {
          if (e.data && e.data.size) chunks.push(e.data);
        });
        const stopped = new Promise((res) =>
          rec.addEventListener('stop', res, { once: true }));
        const started = Date.now();
        rec.start();
        await new Promise((res) => setTimeout(res, durationMs));
        rec.stop();
        await stopped;
        const blob = new env.Blob(chunks,
          { type: rec.mimeType || 'audio/webm' });
        return { blob, type: blob.type, size: blob.size,
                 durationMs: Date.now() - started };
      } finally {
        stream.getTracks().forEach((t) => t.stop());
      }
    });

    /* ---------- 定位 ---------- */
    function posShape(pos) {
      const c = pos && pos.coords;
      if (!c) return false;
      return { latitude: c.latitude, longitude: c.longitude,
               accuracy: c.accuracy, altitude: c.altitude,
               heading: c.heading, speed: c.speed,
               timestamp: pos.timestamp || Date.now() };
    }
    const getLocation = guard('location', async (opts) => {
      opts = opts || {};
      const viaHost = await hostCall('location', 'getLocation', {
        highAccuracy: !!opts.highAccuracy });
      if (viaHost !== undefined) return viaHost;
      return new Promise((resolve) => {
        nav.geolocation.getCurrentPosition(
          (p) => resolve(posShape(p)), () => resolve(false),
          { enableHighAccuracy: !!opts.highAccuracy,
            timeout: Math.min(30000, Math.max(1000,
              Number(opts.timeoutMs) || 10000)),
            maximumAge: Math.max(0, Number(opts.maximumAgeMs) || 0) });
      });
    });
    function watchLocation(cb, opts) {
      if (typeof cb !== 'function' || !capabilities().location) {
        return () => {};
      }
      let stopped = false;
      let watchId = null;
      authorize('location').then((ok) => {
        if (!ok || stopped) return;
        if (hostCaps.location === true) {
          /* 宿主无推送通道时以轮询实现，间隔下限 2s 防耗电 */
          const tick = async () => {
            if (stopped) return;
            const r = await hostCall('location', 'getLocation', opts || {});
            if (r && !stopped) { try { cb(r); } catch (e) {} }
            if (!stopped) watchId = setTimeout(tick, 5000);
          };
          tick();
        } else if (nav.geolocation) {
          watchId = nav.geolocation.watchPosition(
            (p) => { const s = posShape(p); if (s) { try { cb(s); } catch (e) {} } },
            () => {}, { enableHighAccuracy: !!(opts && opts.highAccuracy) });
        }
      });
      return () => {
        stopped = true;
        if (watchId !== null && nav.geolocation &&
            nav.geolocation.clearWatch) {
          try { nav.geolocation.clearWatch(watchId); } catch (e) {}
        }
        if (watchId !== null) clearTimeout(watchId);
      };
    }

    /* ---------- 传感器 ---------- */
    function subscribeSensor(cap, eventName, shape, cb) {
      if (typeof cb !== 'function' || !capabilities()[cap]) return () => {};
      let stopped = false;
      const handler = (e) => { if (!stopped) { try { cb(shape(e)); } catch (err) {} } };
      authorize(cap).then(async (ok) => {
        if (!ok || stopped) return;
        /* iOS Safari/WKWebView 需手势内 requestPermission */
        const ctor = eventName === 'devicemotion'
          ? env.DeviceMotionEvent : env.DeviceOrientationEvent;
        if (ctor && typeof ctor.requestPermission === 'function') {
          try {
            if ((await ctor.requestPermission()) !== 'granted') return;
          } catch (e) { return; }
        }
        if (!stopped && env.addEventListener) {
          env.addEventListener(eventName, handler);
        }
      });
      return () => {
        stopped = true;
        if (env.removeEventListener) env.removeEventListener(eventName, handler);
      };
    }
    const onMotion = (cb) => subscribeSensor('sensors', 'devicemotion',
      (e) => ({
        acceleration: e.acceleration, accelerationIncludingGravity:
          e.accelerationIncludingGravity, rotationRate: e.rotationRate,
        interval: e.interval }), cb);
    const onOrientation = (cb) => subscribeSensor('sensors',
      'deviceorientation',
      (e) => ({ alpha: e.alpha, beta: e.beta, gamma: e.gamma,
                absolute: !!e.absolute }), cb);

    /* ---------- 震动/触觉/常亮（v1 同形） ---------- */
    function haptics(style) {
      try {
        if (typeof host.syncHaptics === 'function') {
          return !!host.syncHaptics(clip(style || 'light', 24));
        }
        return false; // 无宿主触觉：如实 false，不用 vibrate 冒充
      } catch (e) { return false; }
    }
    function vibrate(pattern) {
      try {
        if (typeof host.syncVibrate === 'function') {
          return !!host.syncVibrate(pattern);
        }
        if (typeof nav.vibrate === 'function') return !!nav.vibrate(pattern);
        return false;
      } catch (e) { return false; }
    }
    let wakeLockSentinel = null;
    const keepAwake = guard('keepAwake', async (on) => {
      const viaHost = await hostCall('keepAwake', 'keepAwake', { on: !!on });
      if (viaHost !== undefined) return !!viaHost;
      if (on) {
        wakeLockSentinel = await nav.wakeLock.request('screen');
        return !!wakeLockSentinel;
      }
      if (wakeLockSentinel) {
        await wakeLockSentinel.release();
        wakeLockSentinel = null;
      }
      return true;
    });

    /* ---------- 通知/快捷指令/小组件 ---------- */
    const notify = guard('notifications', async (opts) => {
      opts = opts || {};
      const title = clip(opts.title, 120);
      if (!title) return false;
      const payload = { title, body: clip(opts.body, 500),
                        tag: clip(opts.tag, 64) };
      const viaHost = await hostCall('notifications', 'notify', payload);
      if (viaHost !== undefined) return !!viaHost;
      if (env.Notification.permission === 'default') {
        await env.Notification.requestPermission();
      }
      if (env.Notification.permission !== 'granted') return false;
      const reg = nav.serviceWorker && nav.serviceWorker.ready
        ? await nav.serviceWorker.ready.catch(() => null) : null;
      if (reg && reg.showNotification) {
        await reg.showNotification(title,
          { body: payload.body, tag: payload.tag || undefined });
      } else {
        new env.Notification(title, { body: payload.body });
      }
      return true;
    });
    const addShortcut = guard('shortcut', async (opts) => {
      opts = opts || {};
      const title = clip(opts.title, 60);
      if (!title) return false;
      const viaHost = await hostCall('shortcut', 'addShortcut',
        { title, url: isHttpUrl(opts.url) ? clip(opts.url, 2048) : '',
          guide: opts.guide !== false });
      return viaHost === undefined ? false : !!viaHost;
    });
    /* 小组件：宿主真实现才为 true（Android AppWidget / 桌面小窗 /
     * PWA widgets / 带 WidgetKit 扩展与 App Group 的 iOS 构建）；
     * url 为点击落点（http(s)，空=打开当前配置），pin=true 时
     * Android 另请求系统把小组件钉到主屏幕（系统弹窗，用户决定）。 */
    const updateWidget = guard('widget', async (opts) => {
      opts = opts || {};
      const title = clip(opts.title, 60);
      const text = clip(opts.text, 200);
      if (!title && !text) return false;
      if (opts.url && !isHttpUrl(opts.url)) return false;
      const viaHost = await hostCall('widget', 'updateWidget',
        { title, text,
          url: opts.url ? clip(opts.url, 2048) : '',
          pin: !!opts.pin });
      return viaHost === undefined ? false : !!viaHost;
    });

    /* ---------- 分享/外链/剪贴板 ---------- */
    const share = guard('share', async (opts) => {
      opts = opts || {};
      const title = clip(opts.title, 200);
      const text = clip(opts.text, 1000);
      const url = opts.url ? clip(opts.url, 2048) : '';
      if (url && !isHttpUrl(url)) return false;
      if (!title && !text && !url) return false;
      const viaHost = await hostCall('share', 'share', { title, text, url });
      if (viaHost !== undefined) return !!viaHost;
      await nav.share({ title: title || undefined,
                        text: text || undefined, url: url || undefined });
      return true;
    });
    const openExternal = guard('openExternal', async (url) => {
      if (!isHttpUrl(url)) return false;
      const viaHost = await hostCall('openExternal', 'openExternal',
        { url: clip(url, 2048) });
      if (viaHost !== undefined) return !!viaHost;
      return !!env.open(clip(url, 2048), '_blank', 'noopener');
    });
    const clipboard = {
      readText: guard('clipboard', async () => {
        const viaHost = await hostCall('clipboard', 'clipboardRead', {});
        if (viaHost !== undefined) {
          return typeof viaHost === 'string' ? viaHost : false;
        }
        if (!nav.clipboard || !nav.clipboard.readText) return false;
        return nav.clipboard.readText();
      }),
      writeText: guard('clipboard', async (text) => {
        const viaHost = await hostCall('clipboard', 'clipboardWrite',
          { text: clip(text, 8192) });
        if (viaHost !== undefined) return !!viaHost;
        await nav.clipboard.writeText(clip(text, 8192));
        return true;
      })
    };

    /* ---------- 蓝牙/NFC ---------- */
    const requestBluetooth = guard('bluetooth', async (opts) => {
      opts = opts || {};
      const viaHost = await hostCall('bluetooth', 'requestBluetooth', opts);
      if (viaHost !== undefined) return viaHost;
      const filters = Array.isArray(opts.services) && opts.services.length
        ? [{ services: opts.services.slice(0, 8) }]
        : null;
      const device = await nav.bluetooth.requestDevice(
        filters ? { filters } : { acceptAllDevices: true });
      return device ? { id: device.id, name: device.name || '' } : false;
    });
    const readNFC = guard('nfc', async (opts) => {
      const viaHost = await hostCall('nfc', 'nfcRead', opts || {});
      if (viaHost !== undefined) return viaHost;
      const reader = new env.NDEFReader();
      const ctrl = typeof env.AbortController !== 'undefined'
        ? new env.AbortController() : null;
      const timeout = Math.min(120000, Math.max(1000,
        Number((opts || {}).timeoutMs) || 30000));
      const timer = ctrl ? setTimeout(() => ctrl.abort(), timeout) : null;
      try {
        return await new Promise((resolve) => {
          reader.addEventListener('reading', (e) => {
            const records = Array.from(
              (e.message && e.message.records) || []).map((r) => ({
              recordType: r.recordType, mediaType: r.mediaType || '',
              data: r.data ? Array.from(new Uint8Array(
                r.data.buffer, r.data.byteOffset, r.data.byteLength)) : []
            }));
            resolve({ serialNumber: e.serialNumber || '', records });
          }, { once: true });
          reader.addEventListener('readingerror',
            () => resolve(false), { once: true });
          reader.scan(ctrl ? { signal: ctrl.signal } : undefined)
            .catch(() => resolve(false));
        });
      } finally { if (timer) clearTimeout(timer); }
    });
    const writeNFC = guard('nfc', async (opts) => {
      const records = opts && Array.isArray(opts.records)
        ? opts.records.slice(0, 16) : null;
      if (!records || !records.length) return false;
      const viaHost = await hostCall('nfc', 'nfcWrite', { records });
      if (viaHost !== undefined) return !!viaHost;
      const writer = new env.NDEFReader();
      await writer.write({ records: records.map((r) => ({
        recordType: clip(r.recordType || 'text', 32),
        data: typeof r.data === 'string' ? clip(r.data, 1024) : r.data
      })) });
      return true;
    });

    /* ---------- 局域网发现（联机消息仍走 StarDockLAN） ---------- */
    const discoverLAN = guard('lan', async () => {
      const viaHost = await hostCall('lan', 'discoverLAN', {});
      if (viaHost !== undefined) return viaHost;
      const lan = env.StarDockLAN;
      if (!lan) return false;
      return { state: lan.state ? lan.state() : null,
               peers: lan.peers ? lan.peers() : [] };
    });

    /* ---------- 本地数据库（IndexedDB，按配置 origin 隔离） ---------- */
    function idb() {
      return new Promise((resolve, reject) => {
        const req = env.indexedDB.open('stardock-db', 1);
        req.onupgradeneeded = () => {
          req.result.createObjectStore('kv');
        };
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => reject(req.error);
      });
    }
    function idbTx(mode, fn) {
      return idb().then((db) => new Promise((resolve, reject) => {
        const tx = db.transaction('kv', mode);
        const store = tx.objectStore('kv');
        const req = fn(store);
        tx.oncomplete = () => { db.close(); resolve(req && req.result); };
        tx.onerror = () => { db.close(); reject(tx.error); };
      }));
    }
    const dbKey = (store, key) =>
      clip(store || 'default', 64) + '\u0000' + clip(key, 256);
    const db = {
      put: guard('database', async (store, key, value) => {
        if (key == null || value === undefined) return false;
        const json = JSON.stringify(value);
        if (json === undefined || json.length > 4 * 1024 * 1024) return false;
        await idbTx('readwrite',
          (s) => s.put(JSON.parse(json), dbKey(store, key)));
        return true;
      }),
      get: guard('database', async (store, key) => {
        const v = await idbTx('readonly', (s) => s.get(dbKey(store, key)));
        return v === undefined ? null : v;
      }),
      delete: guard('database', async (store, key) => {
        await idbTx('readwrite', (s) => s.delete(dbKey(store, key)));
        return true;
      }),
      list: guard('database', async (store) => {
        const prefix = clip(store || 'default', 64) + '\u0000';
        const keys = await idbTx('readonly', (s) => s.getAllKeys());
        return (keys || []).filter((k) => String(k).startsWith(prefix))
          .map((k) => String(k).slice(prefix.length));
      }),
      clear: guard('database', async (store) => {
        const keys = await db.list(store);
        if (!keys) return false;
        for (const k of keys) await db.delete(store, k);
        return true;
      })
    };

    /* ---------- 加密存储：宿主 Keychain/Keystore/safeStorage 优先；
     * Web 回退 AES-GCM + 不可导出密钥存 IndexedDB（同 origin 代码
     * 仍可解密——防的是落盘明文，不是同源脚本，如实标注 backing）。 */
    async function webSecureKey() {
      const existing = await idbTx('readonly',
        (s) => s.get('\u0000secure-key'));
      if (existing) return existing;
      const key = await env.crypto.subtle.generateKey(
        { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
      await idbTx('readwrite', (s) => s.put(key, '\u0000secure-key'));
      return key;
    }
    const b64 = (buf) => env.btoa(String.fromCharCode.apply(null,
      Array.from(new Uint8Array(buf))));
    const unb64 = (s) => Uint8Array.from(env.atob(s),
      (c) => c.charCodeAt(0));
    const secureStore = {
      backing: hostCaps.secureStore === true ? 'host' : 'webcrypto',
      get: guard('secureStore', async (key) => {
        const viaHost = await hostCall('secureStore', 'secureGet',
          { key: clip(key, 128) });
        if (viaHost !== undefined) {
          return typeof viaHost === 'string' ? viaHost : null;
        }
        const rec = await idbTx('readonly',
          (s) => s.get('\u0000secure:' + clip(key, 128)));
        if (!rec) return null;
        const plain = await env.crypto.subtle.decrypt(
          { name: 'AES-GCM', iv: unb64(rec.iv) },
          await webSecureKey(), unb64(rec.data));
        return new env.TextDecoder().decode(plain);
      }),
      set: guard('secureStore', async (key, value) => {
        const text = clip(value, 8192);
        const viaHost = await hostCall('secureStore', 'secureSet',
          { key: clip(key, 128), value: text });
        if (viaHost !== undefined) return !!viaHost;
        const iv = env.crypto.getRandomValues(new Uint8Array(12));
        const cipher = await env.crypto.subtle.encrypt(
          { name: 'AES-GCM', iv }, await webSecureKey(),
          new env.TextEncoder().encode(text));
        await idbTx('readwrite', (s) => s.put(
          { iv: b64(iv), data: b64(cipher) },
          '\u0000secure:' + clip(key, 128)));
        return true;
      }),
      remove: guard('secureStore', async (key) => {
        const viaHost = await hostCall('secureStore', 'secureRemove',
          { key: clip(key, 128) });
        if (viaHost !== undefined) return !!viaHost;
        await idbTx('readwrite',
          (s) => s.delete('\u0000secure:' + clip(key, 128)));
        return true;
      })
    };

    /* ---------- 后台同步 ----------
     * register(tag, opts) / register({tag, ...opts})：
     *   minIntervalMinutes  期望周期（15–1440，默认 60；系统只保证
     *                       不早于它、且可能晚很多，iOS 尤其如此）
     *   requiresNetwork     默认 true
     *   requiresCharging    默认 false
     *   url                 可选 https 端点：系统唤醒宿主时由宿主
     *                       发 GET（页面 JS 不在后台运行）；须过
     *                       配置的 network 权限与域名白名单
     *   runAtLogin          仅桌面：同时设为登录时隐藏启动
     * 唤醒后宿主把 {tag, firedAt, source, status} 排队，页面
     * onSync(cb) 订阅时先拉取排队事件、之后收实时事件（窗口
     * 'stardock-sync' CustomEvent 同形）。 */
    function cleanSyncTag(tag) {
      return clip(tag || 'stardock-sync', 64)
        .replace(/[^\w-]/g, '-') || 'stardock-sync';
    }
    function syncOpts(tag, opts) {
      const o = (tag && typeof tag === 'object') ? tag : (opts || {});
      const clean = cleanSyncTag(
        (tag && typeof tag === 'object') ? tag.tag : tag);
      let url = '';
      if (o.url) {
        try {
          const u = new URL(String(o.url));
          if (u.protocol !== 'https:') return null;
          url = clip(u.href, 2048);
        } catch (e) { return null; }
      }
      const mins = Number(o.minIntervalMinutes);
      return {
        tag: clean, url,
        minIntervalMinutes: Number.isFinite(mins)
          ? Math.min(1440, Math.max(15, Math.round(mins))) : 60,
        requiresNetwork: o.requiresNetwork !== false,
        requiresCharging: !!o.requiresCharging,
        runAtLogin: !!o.runAtLogin
      };
    }
    const backgroundSync = {
      register: guard('backgroundSync', async (tag, opts) => {
        const payload = syncOpts(tag, opts);
        if (!payload) return false;
        const viaHost = await hostCall('backgroundSync',
          'backgroundSyncRegister', payload);
        if (viaHost !== undefined) return !!viaHost;
        const reg = await nav.serviceWorker.ready;
        if (reg.periodicSync && reg.periodicSync.register) {
          try {
            await reg.periodicSync.register(payload.tag,
              { minInterval: payload.minIntervalMinutes * 60000 });
            return true;
          } catch (e) { /* 未授权周期同步：退回一次性 sync */ }
        }
        if (!reg.sync) return false;
        await reg.sync.register(payload.tag);
        return true;
      }),
      unregister: guard('backgroundSync', async (tag) => {
        const clean = cleanSyncTag(tag);
        const viaHost = await hostCall('backgroundSync',
          'backgroundSyncUnregister', { tag: clean });
        if (viaHost !== undefined) return !!viaHost;
        /* 一次性 SyncManager 没有注销 API；只有周期同步能注销，
         * 两者都没有时如实 false，不假装已取消。 */
        const reg = await nav.serviceWorker.ready;
        if (reg.periodicSync && reg.periodicSync.unregister) {
          await reg.periodicSync.unregister(clean);
          return true;
        }
        return false;
      }),
      list: guard('backgroundSync', async () => {
        const viaHost = await hostCall('backgroundSync',
          'backgroundSyncList', {});
        if (viaHost !== undefined) {
          return Array.isArray(viaHost) ? viaHost : false;
        }
        const reg = await nav.serviceWorker.ready;
        const tags = new Set();
        if (reg.sync && reg.sync.getTags) {
          for (const t of await reg.sync.getTags()) tags.add(t);
        }
        if (reg.periodicSync && reg.periodicSync.getTags) {
          for (const t of await reg.periodicSync.getTags()) tags.add(t);
        }
        return Array.from(tags).map((tag) => ({ tag }));
      }),
      onSync(cb) {
        if (typeof cb !== 'function' || !capabilities().backgroundSync) {
          return () => {};
        }
        let stopped = false;
        const handler = (e) => {
          if (!stopped && e && e.detail) {
            try { cb(e.detail); } catch (err) {}
          }
        };
        if (env.addEventListener) {
          env.addEventListener('stardock-sync', handler);
        }
        /* 拉取系统唤醒时排队的事件（页面当时没在运行）。 */
        authorize('backgroundSync').then(async (ok) => {
          if (!ok || stopped) return;
          const pending = await hostCall('backgroundSync',
            'backgroundSyncPending', {});
          if (Array.isArray(pending)) {
            for (const item of pending) {
              if (stopped) break;
              try { cb(item); } catch (err) {}
            }
          }
        }).catch(() => {});
        return () => {
          stopped = true;
          if (env.removeEventListener) {
            env.removeEventListener('stardock-sync', handler);
          }
        };
      }
    };

    /* ---------- 权限状态/申请 ---------- */
    async function permissionState() {
      try {
        if (typeof host.call === 'function' &&
            hostCaps.permissionState === true) {
          const r = await host.call('permissionState', {});
          if (r && typeof r === 'object') return r;
          return false;
        }
        if (permissions !== null) {
          const out = {};
          for (const perm of new Set(Object.values(CAPABILITY_PERMISSION))) {
            if (perm) out[perm] = permissions.includes(perm)
              ? 'granted' : 'denied';
          }
          return out;
        }
        /* PWA：浏览器 Permissions API 能查多少报多少，查不到 unknown */
        const out = {};
        const names = { camera: 'camera', microphone: 'microphone',
          location: 'geolocation', notifications: 'notifications',
          clipboard: 'clipboard-read', sensors: 'accelerometer' };
        for (const [perm, name] of Object.entries(names)) {
          out[perm] = 'unknown';
          if (nav.permissions && nav.permissions.query) {
            try {
              out[perm] = (await nav.permissions.query({ name })).state;
            } catch (e) { /* 引擎不支持该名，保持 unknown */ }
          }
        }
        return out;
      } catch (e) { return false; }
    }
    async function requestPermission(perm) {
      try {
        const cap = CAPABILITIES.find(
          (c) => CAPABILITY_PERMISSION[c] === perm);
        if (!cap) return false;
        if (!capabilities()[cap]) return false;
        return authorize(cap);
      } catch (e) { return false; }
    }

    function device() {
      const scr = env.screen || {};
      const base = {
        platform,
        userAgent: String(nav.userAgent || ''),
        language: String(nav.language || ''),
        screen: { width: scr.width || 0, height: scr.height || 0,
                  devicePixelRatio: env.devicePixelRatio || 1 },
        touch: (nav.maxTouchPoints || 0) > 0,
        maxTouchPoints: nav.maxTouchPoints || 0
      };
      if (typeof host.deviceInfo === 'function') {
        try {
          const extra = host.deviceInfo();
          if (extra && typeof extra === 'object') {
            return Object.assign(base, extra, { platform });
          }
        } catch (e) { /* 宿主字段失败不拖垮快照 */ }
      }
      return base;
    }

    return {
      available: true,
      version: API_VERSION,
      apiVersion: API_VERSION,
      appVersion: String(host.appVersion || ''),
      platform,
      capabilities, permissionState, requestPermission,
      _setPermissions: setPermissions,
      haptics, vibrate, keepAwake, device, share, openExternal,
      pickFile, saveFile, pickMedia, takePhoto, recordAudio,
      getLocation, watchLocation, onMotion, onOrientation,
      notify, addShortcut, updateWidget, clipboard,
      requestBluetooth, readNFC, writeNFC, discoverLAN,
      db, secureStore, backgroundSync
    };
  }

  return { API_VERSION, CAPABILITY_PERMISSION, CAPABILITIES,
           createStarDock, isHttpUrl };
});
