// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * backup-core.js — 星坞完整备份共享核心（三端 + PWA 同一份，见
 * docs/full-backup.md）。纯逻辑 + 注入式环境：
 *   dumpStorage(env)    localStorage + IndexedDB + document.cookie
 *   restoreStorage(dump, env)
 *   encodeValue/decodeValue  IndexedDB 结构化克隆值的可移植 JSON 编码
 *   buildManifest/validateManifest  backup.json 清单
 * env: {localStorage, indexedDB, document?, origin?, knownDatabases?}
 * 浏览器里传 window 即可；Node 测试注入内存实现做往返验证。
 * 诚实边界：HttpOnly cookie 读不到（document.cookie），由原生层
 * （桌面 session / iOS WKHTTPCookieStore / Android CookieManager）
 * 另行采集并入包；IndexedDB 数据库枚举依赖 indexedDB.databases()，
 * 不支持时只能导出 knownDatabases 明示的库，清单如实标注。
 */
(function (root, factory) {
  const api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  if (root) root.StarDockBackup = api;
})(typeof globalThis !== 'undefined' ? globalThis : null, function () {
  const FORMAT = 'stardock-full-backup';
  const FORMAT_VERSION = 1;
  const LIMITS = {
    maxLocalStorageEntries: 100000,
    maxDatabases: 256,
    maxStoresPerDb: 1024,
    maxRecordsPerStore: 1000000,
    maxEncodedBytes: 256 * 1024 * 1024
  };

  /* ---------- 值编解码（结构化克隆子集） ---------- */
  function b64encode(buf) {
    const bytes = new Uint8Array(buf);
    if (typeof Buffer !== 'undefined') return Buffer.from(bytes).toString('base64');
    let s = '';
    for (let i = 0; i < bytes.length; i += 0x8000) {
      s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    }
    return btoa(s);
  }
  function b64decode(b64) {
    if (typeof Buffer !== 'undefined') return new Uint8Array(Buffer.from(b64, 'base64'));
    const s = atob(b64);
    const out = new Uint8Array(s.length);
    for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
    return out;
  }
  const TYPED = {
    Int8Array, Uint8Array, Uint8ClampedArray, Int16Array, Uint16Array,
    Int32Array, Uint32Array, Float32Array, Float64Array
  };

  async function encodeValue(v, seen) {
    if (v === null || typeof v === 'string' || typeof v === 'boolean') return v;
    if (typeof v === 'number') {
      if (Number.isNaN(v)) return { $sd: 'NaN' };
      if (v === Infinity) return { $sd: 'Infinity' };
      if (v === -Infinity) return { $sd: '-Infinity' };
      return v;
    }
    if (v === undefined) return { $sd: 'undefined' };
    if (typeof v === 'bigint') return { $sd: 'bigint', v: String(v) };
    if (typeof v !== 'object') return { $sd: 'unsupported', v: typeof v };
    seen = seen || new Set();
    if (seen.has(v)) return { $sd: 'circular' };
    seen.add(v);
    try {
      if (v instanceof Date) return { $sd: 'Date', v: v.getTime() };
      if (v instanceof RegExp) return { $sd: 'RegExp', source: v.source, flags: v.flags };
      if (typeof ArrayBuffer !== 'undefined' && v instanceof ArrayBuffer) {
        return { $sd: 'ArrayBuffer', b64: b64encode(v) };
      }
      for (const name of Object.keys(TYPED)) {
        if (v instanceof TYPED[name]) {
          return { $sd: name, b64: b64encode(v.buffer.slice(v.byteOffset, v.byteOffset + v.byteLength)) };
        }
      }
      if (typeof Blob !== 'undefined' && v instanceof Blob) {
        const buf = await v.arrayBuffer();
        return { $sd: 'Blob', type: v.type || '', b64: b64encode(buf) };
      }
      if (v instanceof Map) {
        const entries = [];
        for (const [k, val] of v) entries.push([await encodeValue(k, seen), await encodeValue(val, seen)]);
        return { $sd: 'Map', entries };
      }
      if (v instanceof Set) {
        const values = [];
        for (const val of v) values.push(await encodeValue(val, seen));
        return { $sd: 'Set', values };
      }
      if (Array.isArray(v)) {
        const out = [];
        for (const item of v) out.push(await encodeValue(item, seen));
        return out;
      }
      const out = {};
      for (const k of Object.keys(v)) out[k] = await encodeValue(v[k], seen);
      // 普通对象若自带 $sd 键会与标记混淆，转义保存
      if (Object.prototype.hasOwnProperty.call(v, '$sd')) return { $sd: 'object', v: out };
      return out;
    } finally {
      seen.delete(v);
    }
  }

  function decodeValue(v) {
    if (v === null || typeof v !== 'object') return v;
    if (Array.isArray(v)) return v.map(decodeValue);
    if (typeof v.$sd === 'string') {
      switch (v.$sd) {
        case 'NaN': return NaN;
        case 'Infinity': return Infinity;
        case '-Infinity': return -Infinity;
        case 'undefined': return undefined;
        case 'bigint': return BigInt(v.v);
        case 'Date': return new Date(v.v);
        case 'RegExp': return new RegExp(v.source, v.flags);
        case 'ArrayBuffer': return b64decode(v.b64).buffer;
        case 'Blob': return new Blob([b64decode(v.b64)], { type: v.type || '' });
        case 'Map': return new Map(v.entries.map(([k, val]) => [decodeValue(k), decodeValue(val)]));
        case 'Set': return new Set(v.values.map(decodeValue));
        case 'object': {
          const out = {};
          for (const k of Object.keys(v.v)) out[k] = decodeValue(v.v[k]);
          return out;
        }
        case 'circular':
        case 'unsupported': return undefined;
        default:
          if (TYPED[v.$sd]) {
            const bytes = b64decode(v.b64);
            return new TYPED[v.$sd](bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
          }
          return undefined;
      }
    }
    const out = {};
    for (const k of Object.keys(v)) out[k] = decodeValue(v[k]);
    return out;
  }

  /* ---------- Cookie（document.cookie 可见部分） ---------- */
  function parseCookieHeader(header, origin) {
    const out = [];
    if (!header) return out;
    for (const part of String(header).split(';')) {
      const eq = part.indexOf('=');
      if (eq <= 0) continue;
      const name = part.slice(0, eq).trim();
      if (!name) continue;
      out.push({
        name, value: part.slice(eq + 1).trim(),
        domain: null, path: '/', secure: false, httpOnly: false,
        expires: null, origin: origin || null, source: 'document'
      });
    }
    return out;
  }
  function cookieSetString(c) {
    let s = c.name + '=' + (c.value == null ? '' : c.value);
    s += '; Path=' + (c.path || '/');
    if (c.expires) s += '; Expires=' + new Date(c.expires).toUTCString();
    if (c.secure) s += '; Secure';
    if (c.sameSite) s += '; SameSite=' + c.sameSite;
    return s;
  }

  /* ---------- IndexedDB 帮助 ---------- */
  function reqPromise(req) {
    return new Promise((resolve, reject) => {
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error || new Error('IndexedDB 请求失败'));
    });
  }
  function txDone(tx) {
    return new Promise((resolve, reject) => {
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error || new Error('IndexedDB 事务失败'));
      tx.onabort = () => reject(tx.error || new Error('IndexedDB 事务中止'));
    });
  }

  async function dumpDatabase(idb, name, versionHint) {
    const db = await new Promise((resolve, reject) => {
      const req = versionHint ? idb.open(name, versionHint) : idb.open(name);
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
      req.onblocked = () => reject(new Error('IndexedDB 打开被阻塞: ' + name));
    });
    try {
      const storeNames = Array.from(db.objectStoreNames || []);
      if (storeNames.length > LIMITS.maxStoresPerDb) throw new Error('对象仓过多: ' + name);
      const stores = [];
      for (const storeName of storeNames) {
        const tx = db.transaction(storeName, 'readonly');
        const store = tx.objectStore(storeName);
        const indexes = Array.from(store.indexNames || []).map((idxName) => {
          const idx = store.index(idxName);
          return { name: idxName, keyPath: idx.keyPath, unique: !!idx.unique, multiEntry: !!idx.multiEntry };
        });
        const keys = await reqPromise(store.getAllKeys());
        const values = await reqPromise(store.getAll());
        if (keys.length > LIMITS.maxRecordsPerStore) throw new Error('记录过多: ' + name + '/' + storeName);
        const records = [];
        for (let i = 0; i < keys.length; i++) {
          records.push({ key: await encodeValue(keys[i]), value: await encodeValue(values[i]) });
        }
        stores.push({
          name: storeName, keyPath: store.keyPath,
          autoIncrement: !!store.autoIncrement, indexes, records
        });
      }
      return { name: db.name, version: db.version, stores };
    } finally {
      try { db.close(); } catch (e) { /* ignore */ }
    }
  }

  async function dumpStorage(env) {
    env = env || {};
    const ls = env.localStorage || null;
    const local = [];
    if (ls) {
      if (ls.length > LIMITS.maxLocalStorageEntries) throw new Error('localStorage 条目过多');
      for (let i = 0; i < ls.length; i++) {
        const k = ls.key(i);
        if (k != null) local.push([k, ls.getItem(k)]);
      }
    }
    const idb = env.indexedDB || null;
    let databases = [];
    let enumeration = 'unavailable';
    if (idb) {
      let infos = null;
      if (typeof idb.databases === 'function') {
        try { infos = await idb.databases(); enumeration = 'databases()'; } catch (e) { infos = null; }
      }
      if (!infos) {
        infos = (env.knownDatabases || []).map((n) => ({ name: n }));
        enumeration = infos.length ? 'known-list' : 'unavailable';
      }
      const named = infos.filter((d) => d && d.name);
      if (named.length > LIMITS.maxDatabases) throw new Error('IndexedDB 数据库过多');
      for (const info of named) databases.push(await dumpDatabase(idb, info.name, info.version));
    }
    const cookies = env.document
      ? parseCookieHeader(env.document.cookie || '', env.origin || null) : [];
    const dump = {
      origin: env.origin || null,
      localStorage: local,
      indexedDB: databases,
      cookies,
      enumeration
    };
    const bytes = JSON.stringify(dump).length;
    if (bytes > LIMITS.maxEncodedBytes) throw new Error('存储转储超过上限 256MB');
    return dump;
  }

  async function restoreDatabase(idb, dumpDb) {
    await new Promise((resolve, reject) => {
      const req = idb.deleteDatabase(dumpDb.name);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error);
      req.onblocked = () => reject(new Error('IndexedDB 删除被阻塞: ' + dumpDb.name));
    });
    const db = await new Promise((resolve, reject) => {
      const req = idb.open(dumpDb.name, dumpDb.version || 1);
      req.onupgradeneeded = () => {
        const d = req.result;
        for (const s of dumpDb.stores || []) {
          const opts = {};
          if (s.keyPath != null) opts.keyPath = s.keyPath;
          if (s.autoIncrement) opts.autoIncrement = true;
          const store = d.createObjectStore(s.name, opts);
          for (const idx of s.indexes || []) {
            store.createIndex(idx.name, idx.keyPath,
              { unique: !!idx.unique, multiEntry: !!idx.multiEntry });
          }
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
      req.onblocked = () => reject(new Error('IndexedDB 打开被阻塞: ' + dumpDb.name));
    });
    try {
      for (const s of dumpDb.stores || []) {
        if (!s.records || !s.records.length) continue;
        const tx = db.transaction(s.name, 'readwrite');
        const store = tx.objectStore(s.name);
        for (const rec of s.records) {
          const value = decodeValue(rec.value);
          if (s.keyPath != null) store.put(value);
          else store.put(value, decodeValue(rec.key));
        }
        await txDone(tx);
      }
    } finally {
      try { db.close(); } catch (e) { /* ignore */ }
    }
  }

  async function restoreStorage(dump, env, opts) {
    env = env || {};
    const clear = !opts || opts.clear !== false;
    const report = { localStorage: 0, databases: 0, records: 0, cookies: 0, skippedCookies: 0 };
    if (env.localStorage && Array.isArray(dump.localStorage)) {
      if (clear) env.localStorage.clear();
      for (const [k, v] of dump.localStorage) {
        env.localStorage.setItem(k, v == null ? '' : String(v));
        report.localStorage++;
      }
    }
    if (env.indexedDB && Array.isArray(dump.indexedDB)) {
      for (const dbDump of dump.indexedDB) {
        await restoreDatabase(env.indexedDB, dbDump);
        report.databases++;
        for (const s of dbDump.stores || []) report.records += (s.records || []).length;
      }
    }
    if (env.document && Array.isArray(dump.cookies)) {
      for (const c of dump.cookies) {
        // HttpOnly 只能由原生层恢复；document.cookie 写不了，如实计数
        if (c.httpOnly) { report.skippedCookies++; continue; }
        try { env.document.cookie = cookieSetString(c); report.cookies++; }
        catch (e) { report.skippedCookies++; }
      }
    }
    return report;
  }

  /* ---------- 清单 ---------- */
  function buildManifest(opts) {
    const o = opts || {};
    const dump = o.storage || {};
    return {
      format: FORMAT,
      formatVersion: FORMAT_VERSION,
      exportedAt: o.exportedAt || Date.now(),
      sourcePlatform: o.sourcePlatform || 'unknown',
      appVersion: o.appVersion || null,
      profile: o.profile || {},
      contents: {
        siteFiles: o.siteFiles == null ? null : o.siteFiles,
        siteBytes: o.siteBytes == null ? null : o.siteBytes,
        localStorageEntries: Array.isArray(dump.localStorage) ? dump.localStorage.length : 0,
        indexedDBDatabases: Array.isArray(dump.indexedDB) ? dump.indexedDB.length : 0,
        indexedDBRecords: (dump.indexedDB || []).reduce(
          (n, d) => n + (d.stores || []).reduce((m, s) => m + (s.records || []).length, 0), 0),
        cookies: Array.isArray(o.cookies) ? o.cookies.length
          : (Array.isArray(dump.cookies) ? dump.cookies.length : 0),
        indexedDBEnumeration: dump.enumeration || 'unavailable'
      },
      completeness: o.completeness || {
        site: true, localStorage: true, indexedDB: true,
        cookies: true, config: true
      },
      notes: o.notes || []
    };
  }

  function validateManifest(m) {
    const errors = [];
    if (!m || typeof m !== 'object') return ['backup.json 不是对象'];
    if (m.format !== FORMAT) errors.push('format 不是 ' + FORMAT);
    if (m.formatVersion !== FORMAT_VERSION) {
      errors.push('formatVersion 不支持: ' + m.formatVersion);
    }
    if (!m.profile || typeof m.profile !== 'object') errors.push('profile 缺失');
    return errors;
  }

  return {
    FORMAT, FORMAT_VERSION, LIMITS,
    encodeValue, decodeValue,
    parseCookieHeader, cookieSetString,
    dumpStorage, restoreStorage,
    buildManifest, validateManifest
  };
});
