// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* 完整备份往返测试：backup-core 值编解码 + 存储转储/恢复（内存
 * IndexedDB/localStorage 假实现）+ full-backup 打包/解包。 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const core = require('../backup-core.js');
const fullBackup = require('../full-backup.js');

/* ---- 内存 localStorage ---- */
function memLS() {
  const m = new Map();
  return {
    get length() { return m.size; },
    key: (i) => Array.from(m.keys())[i] ?? null,
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(String(k), String(v)),
    removeItem: (k) => m.delete(k),
    clear: () => m.clear(),
    _map: m
  };
}

/* ---- 内存 IndexedDB（只实现 backup-core 用到的面） ---- */
function memIDB() {
  const dbs = new Map(); // name -> {version, stores: Map}
  function req(result) {
    const r = { result, error: null };
    queueMicrotask(() => r.onsuccess && r.onsuccess());
    return r;
  }
  function storeApi(dbRec, storeName, tx) {
    const s = dbRec.stores.get(storeName);
    return {
      name: storeName, keyPath: s.keyPath, autoIncrement: s.autoIncrement,
      indexNames: Array.from(s.indexes.keys()),
      index: (n) => s.indexes.get(n),
      getAllKeys: () => req(Array.from(s.records.keys())),
      getAll: () => req(Array.from(s.records.values())),
      put: (value, key) => {
        const k = s.keyPath != null ? value[s.keyPath] : key;
        s.records.set(k, value);
        return req(k);
      }
    };
  }
  function dbApi(name, rec) {
    return {
      name, version: rec.version,
      objectStoreNames: Array.from(rec.stores.keys()),
      createObjectStore: (storeName, opts) => {
        const s = {
          keyPath: opts && opts.keyPath != null ? opts.keyPath : null,
          autoIncrement: !!(opts && opts.autoIncrement),
          indexes: new Map(), records: new Map()
        };
        rec.stores.set(storeName, s);
        return {
          createIndex: (idxName, keyPath, o) => {
            s.indexes.set(idxName, {
              name: idxName, keyPath,
              unique: !!(o && o.unique), multiEntry: !!(o && o.multiEntry)
            });
          }
        };
      },
      transaction: (storeName) => {
        const tx = { error: null, objectStore: (n) => storeApi(rec, n, tx) };
        queueMicrotask(() => queueMicrotask(() => tx.oncomplete && tx.oncomplete()));
        return tx;
      },
      close: () => {}
    };
  }
  return {
    databases: async () => Array.from(dbs.entries()).map(([name, r]) => ({ name, version: r.version })),
    open: (name, version) => {
      const r = { result: null, error: null };
      queueMicrotask(() => {
        let rec = dbs.get(name);
        const isNew = !rec;
        if (isNew) { rec = { version: version || 1, stores: new Map() }; dbs.set(name, rec); }
        if (version && version > rec.version) rec.version = version;
        r.result = dbApi(name, rec);
        if (isNew && r.onupgradeneeded) r.onupgradeneeded();
        if (r.onsuccess) r.onsuccess();
      });
      return r;
    },
    deleteDatabase: (name) => { dbs.delete(name); return req(undefined); },
    _dbs: dbs
  };
}

(async () => {
  /* 值编解码往返 */
  const samples = [
    null, '文本', 42, true, NaN, Infinity, undefined, 123n,
    new Date(1700000000000), /ab+c/gi,
    new Uint8Array([1, 2, 250]), new Float64Array([1.5, -2]),
    new Map([['k', { nested: [1, { $sd: 'literal' }] }]]),
    new Set([1, '二']),
    { a: [1, undefined, { b: new Date(0) }], $sd: 'keep-me' },
    new Blob(['hello'], { type: 'text/plain' })
  ];
  for (const s of samples) {
    const enc = JSON.parse(JSON.stringify(await core.encodeValue(s)));
    const dec = core.decodeValue(enc);
    if (s instanceof Blob) {
      assert.strictEqual(await dec.text(), 'hello');
      assert.strictEqual(dec.type, 'text/plain');
    } else if (typeof s === 'number' && Number.isNaN(s)) {
      assert.ok(Number.isNaN(dec));
    } else {
      assert.deepStrictEqual(dec, s);
    }
  }
  console.log('OK value codec round-trip');

  /* 存储转储/恢复往返 */
  const env1 = { localStorage: memLS(), indexedDB: memIDB(), document: { cookie: 'a=1; b=two' }, origin: 'sdock://p-x' };
  env1.localStorage.setItem('save', '{"level":7}');
  env1.localStorage.setItem('名字', '星坞');
  // 建库塞数据
  await new Promise((resolve, reject) => {
    const r = env1.indexedDB.open('game-db', 3);
    r.onupgradeneeded = () => {
      const store = r.result.createObjectStore('saves', { keyPath: 'id' });
      store.createIndex('byScore', 'score', { unique: false });
      r.result.createObjectStore('kv', {});
    };
    r.onsuccess = () => {
      const db = r.result;
      db.transaction('saves').objectStore('saves')
        .put({ id: 1, score: 99, when: new Date(1700000000000), blob: new Uint8Array([9, 8]) });
      db.transaction('kv').objectStore('kv').put({ deep: [true, null] }, 'cfg');
      resolve();
    };
    r.onerror = () => reject(r.error);
  });
  const dump = await core.dumpStorage(env1);
  assert.strictEqual(dump.localStorage.length, 2);
  assert.strictEqual(dump.indexedDB.length, 1);
  assert.strictEqual(dump.indexedDB[0].version, 3);
  assert.strictEqual(dump.cookies.length, 2);
  assert.strictEqual(dump.enumeration, 'databases()');

  const env2 = { localStorage: memLS(), indexedDB: memIDB(), document: { cookie: '' }, origin: 'app://p-y' };
  env2.localStorage.setItem('stale', 'should-be-cleared');
  const report = await core.restoreStorage(
    JSON.parse(JSON.stringify(dump)), env2);
  assert.strictEqual(report.localStorage, 2);
  assert.strictEqual(report.databases, 1);
  assert.strictEqual(report.records, 2);
  assert.strictEqual(env2.localStorage.getItem('save'), '{"level":7}');
  assert.strictEqual(env2.localStorage.getItem('stale'), null);
  const dump2 = await core.dumpStorage(env2);
  assert.deepStrictEqual(dump2.localStorage.sort(), dump.localStorage.sort());
  assert.deepStrictEqual(
    JSON.parse(JSON.stringify(dump2.indexedDB)),
    JSON.parse(JSON.stringify(dump.indexedDB)));
  console.log('OK storage dump/restore round-trip');

  /* 打包/解包往返 */
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-backup-test-'));
  try {
    const site = path.join(tmp, 'site');
    fs.mkdirSync(path.join(site, 'assets'), { recursive: true });
    fs.writeFileSync(path.join(site, 'index.html'), '<h1>星坞</h1>');
    fs.writeFileSync(path.join(site, 'assets', 'a.txt'), 'asset');
    const cookies = [{ name: 'sid', value: 'secret', domain: 'p-x', path: '/', httpOnly: true, secure: true, expires: 1893456000000 }];
    const { buf, manifest } = fullBackup.packFullBackup(site, {
      profile: { id: 'p1', name: '测试应用', entry: 'index.html' },
      storage: dump, cookies, appVersion: '1.9.0', sourcePlatform: 'desktop'
    });
    assert.strictEqual(manifest.format, 'stardock-full-backup');
    assert.strictEqual(manifest.contents.siteFiles, 2);
    assert.strictEqual(manifest.contents.localStorageEntries, 2);
    assert.strictEqual(manifest.contents.indexedDBRecords, 2);
    assert.strictEqual(manifest.contents.cookies, 1);
    assert.deepStrictEqual(fullBackup.inspectFullBackup(buf).profile.name, '测试应用');
    const dest = path.join(tmp, 'restored-site');
    const out = fullBackup.unpackFullBackup(buf, dest);
    assert.strictEqual(fs.readFileSync(path.join(dest, 'index.html'), 'utf8'), '<h1>星坞</h1>');
    assert.strictEqual(fs.readFileSync(path.join(dest, 'assets', 'a.txt'), 'utf8'), 'asset');
    assert.deepStrictEqual(out.storage.localStorage.sort(), dump.localStorage.sort());
    assert.strictEqual(out.cookies[0].httpOnly, true);
    // 非备份包拒绝
    assert.strictEqual(fullBackup.inspectFullBackup(Buffer.from('not a zip')), null);
    assert.throws(() => fullBackup.unpackFullBackup(Buffer.from('nope'), path.join(tmp, 'x')));
    console.log('OK pack/unpack round-trip');

    /* R1/R2 路径穿越修复：entry 校验 + 打包拒硬链接 */
    assert.strictEqual(fullBackup.safeBackupEntry('a/./b.html'), 'a/b.html');
    assert.strictEqual(fullBackup.safeBackupEntry(''), null);
    assert.throws(() => fullBackup.safeBackupEntry('../../etc/passwd'), /不安全/);
    assert.throws(() => fullBackup.safeBackupEntry('/etc/passwd'), /不安全/);
    assert.throws(() => fullBackup.safeBackupEntry('a\\..\\b.html'), /不安全/);
    assert.throws(() => fullBackup.safeBackupEntry(42), /不安全/);
    // 打包时 entry 穿越直接拒绝，不进包
    assert.throws(() => fullBackup.packFullBackup(site, {
      profile: { name: 'x', entry: '../../etc/passwd' }, storage: dump, cookies
    }), /不安全/);
    // 伪造备份包：entry 穿越 -> inspect 判非法、unpack 拒绝
    const { zipStore } = require('../profile-snapshots.js');
    const evilManifest = {
      format: 'stardock-full-backup', formatVersion: 1,
      profile: { name: 'evil', entry: '../../outside.html' },
      contents: {}, completeness: {}, notes: []
    };
    const evilBuf = zipStore([
      { name: 'backup.json', data: Buffer.from(JSON.stringify(evilManifest)) },
      { name: 'www/index.html', data: Buffer.from('<h1>x</h1>') },
      { name: 'data/storage.json', data: Buffer.from('{}') },
      { name: 'data/cookies.json', data: Buffer.from('[]') }
    ]);
    assert.strictEqual(fullBackup.inspectFullBackup(evilBuf), null);
    assert.throws(() => fullBackup.unpackFullBackup(evilBuf, path.join(tmp, 'evil-out')));
    assert.ok(!fs.existsSync(path.join(tmp, 'evil-out')));
    // entry 指向包内不存在文件 -> inspect 判非法
    const missingEntryBuf = zipStore([
      { name: 'backup.json', data: Buffer.from(JSON.stringify({
        ...evilManifest, profile: { name: 'x', entry: 'nope.html' } })) },
      { name: 'www/index.html', data: Buffer.from('<h1>x</h1>') },
      { name: 'data/storage.json', data: Buffer.from('{}') },
      { name: 'data/cookies.json', data: Buffer.from('[]') }
    ]);
    assert.strictEqual(fullBackup.inspectFullBackup(missingEntryBuf), null);
    // 站点含硬链接（指向站外）-> 打包拒绝，站外内容不进包
    const outside = path.join(tmp, 'outside-secret.txt');
    fs.writeFileSync(outside, 'secret');
    const site2 = path.join(tmp, 'site2');
    fs.mkdirSync(site2);
    fs.writeFileSync(path.join(site2, 'index.html'), '<h1>x</h1>');
    let linked = true;
    try { fs.linkSync(outside, path.join(site2, 'leak.txt')); }
    catch (e) { linked = false; }
    if (linked) {
      assert.throws(() => fullBackup.packFullBackup(site2, {
        profile: { name: 'x', entry: 'index.html' }, storage: dump, cookies
      }), /硬链接/);
    }
    console.log('OK backup entry validation + hardlink pack rejection');
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
  console.log('ALL FULL-BACKUP TESTS OK');
})().catch((e) => { console.error(e); process.exit(1); });
