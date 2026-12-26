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
  /* Cookie 过期字段统一口径：expires = 毫秒 epoch（移动端/PWA）。
   * 桌面 Electron session.cookies 给的是 expirationDate（秒），
   * 入包前一律经 normalizeCookie 转 expires 毫秒并删 expirationDate，
   * 免得跨端恢复把秒当毫秒（1970 年过期）或反之。旧包只有
   * expirationDate 时按秒识别（>1e11 视为已是毫秒，防误转）。 */
  function normalizeCookie(c) {
    if (!c || typeof c !== 'object') return c;
    const out = Object.assign({}, c);
    let exp = (typeof out.expires === 'number' && isFinite(out.expires)
      && out.expires > 0) ? out.expires : null;
    if (exp == null && typeof out.expirationDate === 'number'
        && isFinite(out.expirationDate) && out.expirationDate > 0) {
      exp = out.expirationDate > 1e11
        ? out.expirationDate : Math.round(out.expirationDate * 1000);
    }
    out.expires = exp;
    delete out.expirationDate;
    return out;
  }
  function normalizeCookies(list) {
    return (Array.isArray(list) ? list : []).map(normalizeCookie);
  }
  function cookieSetString(raw) {
    const c = normalizeCookie(raw) || {};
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
    /* 缺了什么如实记账：无 localStorage 环境 / IndexedDB 枚举不可用
     * 或只能按已知名单导出 / 无 document（Cookie 须原生层另采）都进
     * missing，buildManifest 据此把 completeness 对应项压成 false，
     * 不许「枚举不可用仍全 true」造假。 */
    const missing = [];
    if (!ls) missing.push('localStorage');
    if (!idb) missing.push('indexedDB');
    else if (enumeration !== 'databases()') missing.push('indexedDB-enumeration');
    if (!env.document) missing.push('cookies');
    const dump = {
      origin: env.origin || null,
      localStorage: local,
      indexedDB: databases,
      cookies,
      enumeration,
      missing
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

  /* 恢复前预检：条目形状/记录可解码先全验一遍，坏包在动现有
   * 数据之前就拒绝，不许清到一半才发现。 */
  function validateDump(dump) {
    const errors = [];
    if (!dump || typeof dump !== 'object') return ['存储转储不是对象'];
    if (dump.localStorage != null) {
      if (!Array.isArray(dump.localStorage)) errors.push('localStorage 不是数组');
      else for (const e of dump.localStorage) {
        if (!Array.isArray(e) || typeof e[0] !== 'string') {
          errors.push('localStorage 条目形状非法'); break;
        }
      }
    }
    if (dump.indexedDB != null) {
      if (!Array.isArray(dump.indexedDB)) errors.push('indexedDB 不是数组');
      else for (const d of dump.indexedDB) {
        if (!d || typeof d.name !== 'string' || !d.name) {
          errors.push('IndexedDB 库缺名称'); continue;
        }
        for (const st of d.stores || []) {
          if (!st || typeof st.name !== 'string') {
            errors.push('IndexedDB 对象仓缺名称: ' + d.name); continue;
          }
          for (const rec of st.records || []) {
            try { decodeValue(rec && rec.key); decodeValue(rec && rec.value); }
            catch (e) { errors.push('IndexedDB 记录不可解码: ' + d.name + '/' + st.name); }
          }
        }
      }
    }
    return errors;
  }

  /* 真正落盘（无回滚逻辑）：restoreStorage 与回滚共用。 */
  async function applyStorage(dump, env, clear) {
    const report = { localStorage: 0, databases: 0, records: 0,
      cookies: 0, skippedCookies: 0, cookiesSkipped: 0 };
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
        for (const st of dbDump.stores || []) {
          report.records += (st.records || []).length;
        }
      }
    }
    if (env.document && Array.isArray(dump.cookies)) {
      for (const c of dump.cookies) {
        // HttpOnly 只能由原生层恢复；document.cookie 写不了，如实计数
        if (c.httpOnly) { report.skippedCookies++; continue; }
        try { env.document.cookie = cookieSetString(c); report.cookies++; }
        catch (e) { report.skippedCookies++; }
      }
      report.cookiesSkipped = report.skippedCookies;
    }
    return report;
  }

  function deleteDatabaseQuiet(idb, name) {
    return new Promise((resolve) => {
      try {
        const req = idb.deleteDatabase(name);
        req.onsuccess = () => resolve(true);
        req.onerror = () => resolve(false);
        req.onblocked = () => resolve(false);
      } catch (e) { resolve(false); }
    });
  }

  /* 恢复：先预检、再留现有数据副本、后落盘；任一步失败尝试用
   * 副本回滚（并删掉恢复新建、副本里没有的库），结果如实进
   * report（errors/rolledBack/rollbackAvailable）并抛错带 report，
   * 绝不半恢复静默。opts.allowNoRollback=true 时副本采集失败仍
   * 继续（调用方明示承担）；默认副本失败即取消且未改动数据。 */
  async function restoreStorage(dump, env, opts) {
    env = env || {};
    const clear = !opts || opts.clear !== false;
    const problems = validateDump(dump);
    if (problems.length) {
      const err = new Error('备份存储数据不合法，未改动现有数据：' +
        problems.join('；'));
      err.report = { localStorage: 0, databases: 0, records: 0, cookies: 0,
        skippedCookies: 0, cookiesSkipped: 0, errors: problems,
        rolledBack: false, rollbackAvailable: false };
      throw err;
    }
    let snapshot = null;
    try {
      snapshot = await dumpStorage({
        localStorage: env.localStorage, indexedDB: env.indexedDB,
        document: env.document, origin: env.origin,
        knownDatabases: (dump.indexedDB || []).map((d) => d.name)
      });
    } catch (e) {
      if (!opts || !opts.allowNoRollback) {
        const err = new Error('恢复前副本采集失败，已取消恢复（未改动现有数据）：' +
          String((e && e.message) || e));
        err.report = { localStorage: 0, databases: 0, records: 0, cookies: 0,
          skippedCookies: 0, cookiesSkipped: 0,
          errors: [String((e && e.message) || e)],
          rolledBack: false, rollbackAvailable: false };
        throw err;
      }
    }
    try {
      const report = await applyStorage(dump, env, clear);
      report.errors = [];
      report.rolledBack = false;
      report.rollbackAvailable = !!snapshot;
      return report;
    } catch (e) {
      const report = { localStorage: 0, databases: 0, records: 0, cookies: 0,
        skippedCookies: 0, cookiesSkipped: 0,
        errors: [String((e && e.message) || e)],
        rolledBack: false, rollbackAvailable: !!snapshot };
      if (snapshot) {
        try {
          await applyStorage(snapshot, env, clear);
          // 恢复新建、原副本里没有的库删掉，回到恢复前集合
          if (env.indexedDB) {
            const before = new Set((snapshot.indexedDB || []).map((d) => d.name));
            for (const d of dump.indexedDB || []) {
              if (!before.has(d.name)) {
                await deleteDatabaseQuiet(env.indexedDB, d.name);
              }
            }
          }
          report.rolledBack = true;
        } catch (rbErr) {
          report.errors.push('回滚失败：' + String((rbErr && rbErr.message) || rbErr));
        }
      }
      const err = new Error('存储恢复失败' +
        (report.rolledBack ? '，已回滚到恢复前数据'
          : snapshot ? '，且回滚未成功，数据可能不完整'
            : '（无回滚副本），数据可能不完整') +
        '：' + report.errors.join('；'));
      err.report = report;
      throw err;
    }
  }

  /* ---------- 清单 ---------- */
  /* completeness 如实推导并封顶：调用方声称 true 也压不过实况——
   * IndexedDB 枚举不可用/仅已知名单、Cookie 未由原生层全量采集
   * （o.cookiesComplete!==true）、站点文件数未知时对应项必为
   * false，并自动补 notes 说明缺了什么。调用方显式 false 保留。 */
  function deriveCompleteness(o, dump) {
    const missing = Array.isArray(dump.missing) ? dump.missing : [];
    const derived = {
      site: o.siteFiles != null,
      localStorage: Array.isArray(dump.localStorage) &&
        !missing.includes('localStorage'),
      indexedDB: dump.enumeration === 'databases()' &&
        !missing.includes('indexedDB'),
      cookies: o.cookiesComplete === true,
      config: !!(o.profile && typeof o.profile === 'object' &&
        Object.keys(o.profile).length)
    };
    const claimed = o.completeness || {};
    const out = {};
    for (const k of Object.keys(derived)) {
      out[k] = derived[k] && claimed[k] !== false;
    }
    return out;
  }

  function buildManifest(opts) {
    const o = opts || {};
    const dump = o.storage || {};
    const completeness = deriveCompleteness(o, dump);
    const notes = (o.notes || []).slice();
    const addNote = (n) => { if (!notes.includes(n)) notes.push(n); };
    if (!completeness.indexedDB) {
      addNote(dump.enumeration === 'known-list'
        ? 'IndexedDB 只能按已知名单导出，可能缺未登记的库'
        : 'IndexedDB 数据库枚举不可用，IndexedDB 可能未完整导出');
    }
    if (!completeness.cookies) {
      addNote('Cookie 未全量采集（HttpOnly 等可能缺失）');
    }
    if (!completeness.localStorage) addNote('localStorage 未完整导出');
    if (!completeness.site) addNote('站点文件未完整导出');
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
      completeness: completeness,
      notes: notes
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
    normalizeCookie, normalizeCookies,
    dumpStorage, restoreStorage, validateDump, deriveCompleteness,
    buildManifest, validateManifest
  };
});
