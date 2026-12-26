// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* 审计修复回归：第三方精选放行校验、深链钉扎、流式封顶下载、
 * 空 HTML 拒绝、原子写、快照回滚冷启恢复、备份完整性/回滚、
 * cookie 过期统一、staging/backup-restore 残留清理。 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const guards = require('../guards.js');
const snaps = require('../profile-snapshots.js');
const core = require('../backup-core.js');
const fullBackup = require('../full-backup.js');

let passed = 0;
async function ok(name, fn) { await fn(); passed++; console.log('  ✓ ' + name); }
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-audit-'));
const SHA = 'a'.repeat(64);

(async () => {
  console.log('精选导入计划（官方/第三方）');
  await ok('官方白名单识别 + sha 必填', () => {
    const plan = guards.catalogImportPlan({
      url: 'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/pkg/a.stardock',
      name: 'A', sha256: SHA, size: 10 });
    assert.strictEqual(plan.official, true);
    assert.throws(() => guards.catalogImportPlan({
      url: plan.url, name: 'A' }), /缺 sha256/);
  });
  await ok('第三方公网 https 放行；私有主机/http/账号/非标端口拒绝', () => {
    const plan = guards.catalogImportPlan({
      url: 'https://example.com/pkg/a.stardock', name: 'B', sha256: SHA });
    assert.strictEqual(plan.official, false);
    assert.strictEqual(plan.host, 'example.com');
    for (const bad of [
      'https://127.0.0.1/a.stardock', 'https://192.168.1.2/a.stardock',
      'https://localhost/a.stardock', 'http://example.com/a.stardock',
      'https://user:pw@example.com/a.stardock',
      'https://example.com:8443/a.stardock',
      'https://example.com/%2e%2e%2fetc']) {
      assert.throws(() => guards.catalogImportPlan(
        { url: bad, sha256: SHA }), /拒绝导入/, bad);
    }
  });

  console.log('深链钉扎（与 iOS 对齐）');
  await ok('合法钉扎解析；畸形 sha/size 整链拒绝', () => {
    const link = 'stardock://import?url=' +
      encodeURIComponent('https://example.com/a.zip') +
      '&sha256=' + SHA + '&size=123&name=X';
    const plan = guards.parseDeepLinkImport(link);
    assert.strictEqual(plan.sha256, SHA);
    assert.strictEqual(plan.size, 123);
    assert.throws(() => guards.parseDeepLinkImport(
      link.replace(SHA, 'xyz')), /64 位/);
    assert.throws(() => guards.parseDeepLinkImport(
      link.replace('size=123', 'size=12a')), /正整数/);
    assert.throws(() => guards.parseDeepLinkImport(
      'stardock://import?text=' + encodeURIComponent('<h1>x</h1>') +
      '&sha256=' + SHA), /不能用 text=/);
    assert.throws(() => guards.parseDeepLinkImport(
      'stardock://import?url=' +
      encodeURIComponent('http://192.168.1.2/a.zip') + '&sha256=' + SHA),
      /局域网/);
    assert.strictEqual(guards.parseDeepLinkImport('stardock://join?x=1'), null);
  });

  console.log('流式封顶下载');
  const fakeRes = (chunks, opts) => {
    const o = opts || {};
    return {
      ok: o.ok !== false, status: o.status || 200,
      headers: { get: (k) => (o.headers || {})[k.toLowerCase()] || null },
      body: (async function* () { for (const c of chunks) yield c; })(),
      arrayBuffer: async () => Buffer.concat(chunks)
    };
  };
  await ok('超 cap 流式中止；sha/size 钉扎比对；重定向逐跳校验', async () => {
    await assert.rejects(guards.downloadCapped(
      async () => fakeRes([Buffer.alloc(10), Buffer.alloc(10)]),
      'https://example.com/a', { cap: 15 }), /过大/);
    const data = Buffer.from('hello');
    const sha = crypto.createHash('sha256').update(data).digest('hex');
    const buf = await guards.downloadCapped(
      async () => fakeRes([data]), 'https://example.com/a',
      { cap: 100, sha256: sha, size: 5 });
    assert.strictEqual(buf.toString(), 'hello');
    await assert.rejects(guards.downloadCapped(
      async () => fakeRes([data]), 'https://example.com/a',
      { cap: 100, sha256: SHA }), /SHA256 校验失败/);
    await assert.rejects(guards.downloadCapped(
      async () => fakeRes([data]), 'https://example.com/a',
      { cap: 100, size: 6 }), /大小校验失败/);
    let calls = 0;
    await assert.rejects(guards.downloadCapped(async () => {
      calls++;
      return fakeRes([], { status: 302, ok: false,
        headers: { location: 'https://127.0.0.1/evil' } });
    }, 'https://example.com/a', {
      cap: 100,
      validateUrl: (u) => {
        if (guards.isPrivateHost(new URL(u).hostname)) {
          throw new Error('私有主机拒绝');
        }
        return true;
      }
    }), /私有主机/);
    assert.strictEqual(calls, 1);
  });

  console.log('空 HTML / 原子写');
  await ok('空文件与纯空白 code 拒绝导入', () => {
    const empty = path.join(tmp, 'empty.html');
    fs.writeFileSync(empty, '   \n');
    assert.throws(() => guards.materializeSite(path.join(tmp, 'site1'),
      { kind: 'html', path: empty }), /为空/);
    assert.throws(() => guards.materializeSite(path.join(tmp, 'site2'),
      { kind: 'code', code: '  ' }), /为空/);
    const good = path.join(tmp, 'good.html');
    fs.writeFileSync(good, '<h1>hi</h1>');
    assert.strictEqual(guards.materializeSite(path.join(tmp, 'site3'),
      { kind: 'html', path: good }), 'index.html');
  });
  await ok('writeFileAtomic 落盘 + mode + 无 tmp 残留', () => {
    const f = path.join(tmp, 'sub', 'key.key');
    guards.writeFileAtomic(f, 'secret', { mode: 0o600 });
    assert.strictEqual(fs.readFileSync(f, 'utf8'), 'secret');
    if (process.platform !== 'win32') {
      assert.strictEqual(fs.statSync(f).mode & 0o777, 0o600);
    }
    assert.deepStrictEqual(
      fs.readdirSync(path.dirname(f)).filter((n) => n.includes('.tmp-')), []);
    guards.writeFileAtomic(f, 'v2');
    assert.strictEqual(fs.readFileSync(f, 'utf8'), 'v2');
  });

  console.log('快照回滚冷启恢复 + staging 清理');
  await ok('site 缺失时 listSnapshots 先恢复 .rollback 唯一副本', () => {
    const prof = path.join(tmp, 'prof1');
    // restoreSnapshot 的 tmpOld 是 site 目录本身改名而来
    fs.mkdirSync(path.join(prof, 'versions', '.rollback-1'),
      { recursive: true });
    fs.writeFileSync(path.join(prof, 'versions', '.rollback-1',
      'index.html'), '<h1>old</h1>');
    snaps.listSnapshots(prof);
    assert.strictEqual(fs.readFileSync(
      path.join(prof, 'site', 'index.html'), 'utf8'), '<h1>old</h1>');
    assert.ok(!fs.existsSync(path.join(prof, 'versions', '.rollback-1')));
  });
  await ok('cleanupStaleStaging 覆盖 backup-restore-* 残留', () => {
    const dataRoot = path.join(tmp, 'data');
    fs.mkdirSync(path.join(dataRoot, 'backup-restore-abc'), { recursive: true });
    fs.mkdirSync(path.join(dataRoot, 'profiles'), { recursive: true });
    const res = guards.cleanupStaleStaging(
      path.join(dataRoot, 'profiles'), { dataRoot });
    assert.ok(res.cleaned >= 1);
    assert.ok(!fs.existsSync(path.join(dataRoot, 'backup-restore-abc')));
  });

  console.log('备份完整性 / cookie 归一 / 恢复回滚');
  await ok('enumeration unavailable 不造假完整', () => {
    const m = core.buildManifest({
      profile: { name: 'x' }, siteFiles: 1,
      storage: { localStorage: [], indexedDB: [], cookies: [],
        enumeration: 'unavailable', missing: ['indexedDB-enumeration'] },
      completeness: { site: true, localStorage: true, indexedDB: true,
        cookies: true, config: true } });
    assert.strictEqual(m.completeness.indexedDB, false);
    assert.strictEqual(m.completeness.cookies, false);
    assert.ok(m.notes.some((n) => n.includes('IndexedDB')));
  });
  await ok('cookie expirationDate 秒统一转 expires 毫秒', () => {
    const c = core.normalizeCookie({ name: 'a', expirationDate: 1893456000 });
    assert.strictEqual(c.expires, 1893456000000);
    assert.ok(!('expirationDate' in c));
    assert.ok(core.cookieSetString(
      { name: 'a', value: '1', expirationDate: 1893456000 })
      .includes('2030'));
  });
  await ok('packFullBackup cookie 读失败如实 warnings', () => {
    const site = path.join(tmp, 'bksite');
    fs.mkdirSync(site, { recursive: true });
    fs.writeFileSync(path.join(site, 'index.html'), '<h1>x</h1>');
    const { manifest, warnings } = fullBackup.packFullBackup(site, {
      profile: { name: 'x', entry: 'index.html' },
      storage: { localStorage: [], indexedDB: [], cookies: [],
        enumeration: 'unavailable' },
      cookies: [], cookiesComplete: false });
    assert.strictEqual(manifest.completeness.cookies, false);
    assert.strictEqual(manifest.completeness.indexedDB, false);
    assert.ok(warnings.length >= 2);
  });
  await ok('restoreStorage 失败回滚到恢复前数据', async () => {
    const map = new Map([['keep', 'old']]);
    let failSet = false;
    const ls = {
      get length() { return map.size; },
      key: (i) => Array.from(map.keys())[i] ?? null,
      getItem: (k) => (map.has(k) ? map.get(k) : null),
      setItem: (k, v) => {
        if (failSet && k === 'boom') throw new Error('quota');
        map.set(String(k), String(v));
      },
      clear: () => map.clear()
    };
    failSet = true;
    await assert.rejects(core.restoreStorage(
      { localStorage: [['boom', 'x']], indexedDB: [], cookies: [] },
      { localStorage: ls, indexedDB: null, document: null }),
      (e) => e.report && e.report.rolledBack === true &&
        /已回滚/.test(e.message));
    assert.strictEqual(map.get('keep'), 'old');
    assert.ok(!map.has('boom'));
  });
  await ok('restoreStorage 坏包预检拒绝且不动数据', async () => {
    const map = new Map([['keep', 'old']]);
    const ls = {
      get length() { return map.size; },
      key: (i) => Array.from(map.keys())[i] ?? null,
      getItem: (k) => map.get(k) ?? null,
      setItem: (k, v) => map.set(k, v), clear: () => map.clear()
    };
    await assert.rejects(core.restoreStorage(
      { localStorage: [[42, 'x']], indexedDB: [], cookies: [] },
      { localStorage: ls }),
      /未改动现有数据/);
    assert.strictEqual(map.get('keep'), 'old');
  });

  fs.rmSync(tmp, { recursive: true, force: true });
  console.log('\naudit-regressions-test: ' + passed + ' passed');
})().catch((e) => { console.error(e); process.exit(1); });
