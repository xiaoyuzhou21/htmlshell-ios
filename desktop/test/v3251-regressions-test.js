// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* v3.25.1 三轮复查回归：精选已导入假状态、更新竞速 partial、
 * ZIP CD/local 一致性与压缩比、权限损坏零回退、深链 scheme、
 * 目录 docScore 量纲、版本严格解析、stale 未来日期。 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const zlib = require('zlib');
const guards = require('../guards.js');
const updates = require('../updates.js');
const zip = require('../zip.js');
const permCore = require('../permission-core.js');

let passed = 0;
async function ok(name, fn) { await fn(); passed++; console.log('  ✓ ' + name); }
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-v3251-'));

/* 最小 ZIP 构建（store/deflate），可篡改 local 头做差分包 */
function buildZip(entries, mutateLocal) {
  const locals = [], centrals = [];
  let offset = 0;
  for (const e of entries) {
    const nameBuf = Buffer.from(e.name, 'utf8');
    const data = e.data || Buffer.alloc(0);
    const method = e.method || 0;
    const comp = method === 8 ? zlib.deflateRawSync(data) : data;
    const crc = zip.crc32(data);
    const lh = Buffer.alloc(30);
    lh.writeUInt32LE(0x04034b50, 0);
    lh.writeUInt16LE(0x800, 6);
    lh.writeUInt16LE(method, 8);
    lh.writeUInt32LE(crc, 14);
    lh.writeUInt32LE(comp.length, 18);
    lh.writeUInt32LE(data.length, 22);
    lh.writeUInt16LE(nameBuf.length, 26);
    if (mutateLocal) mutateLocal(lh, e);
    locals.push(lh, nameBuf, comp);
    const cd = Buffer.alloc(46);
    cd.writeUInt32LE(0x02014b50, 0);
    cd.writeUInt16LE(0x800, 8);
    cd.writeUInt16LE(method, 10);
    cd.writeUInt32LE(crc, 16);
    cd.writeUInt32LE(comp.length, 20);
    cd.writeUInt32LE(e.declaredSize == null ? data.length : e.declaredSize, 24);
    cd.writeUInt16LE(nameBuf.length, 28);
    cd.writeUInt32LE(offset, 42);
    centrals.push(cd, nameBuf);
    offset += 30 + nameBuf.length + comp.length;
  }
  const cdBuf = Buffer.concat(centrals);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(entries.length, 8);
  eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(cdBuf.length, 12);
  eocd.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, cdBuf, eocd]);
}

(async () => {
  console.log('更新竞速 partial（P1-2）');
  await ok('封顶到点仍有源未落定 -> partial，不得假报已最新', async () => {
    const fetchJson = async (url) => {
      if (url.includes('cdn.jsdelivr.net')) {
        return { tag: 'v3.25.1', desktop: '1.17.1' };
      }
      await new Promise((r) => setTimeout(r, 5000));
      return { tag: 'v3.25.2', desktop: '1.17.2' };
    };
    const r = await updates.checkForUpdate('1.17.1', {
      fetchJson, staggerMs: 1, graceMs: 10, confirmMs: 60,
      rounds: 1, sleep: () => Promise.resolve(), rand: () => 0 });
    assert.strictEqual(r.hasUpdate, false);
    assert.strictEqual(r.partial, true);
  });
  await ok('全部源落定 -> partial=false', async () => {
    const fetchJson = async () => ({ tag: 'v3.25.1', desktop: '1.17.1' });
    const r = await updates.checkForUpdate('1.17.1', {
      fetchJson, staggerMs: 1, graceMs: 10, confirmMs: 2000,
      rounds: 1, sleep: () => Promise.resolve(), rand: () => 0 });
    assert.strictEqual(r.partial, false);
  });
  await ok('版本严格解析：尾随垃圾/四段拒绝', () => {
    assert.strictEqual(updates.parseVersion('1.17.1evil'), null);
    assert.strictEqual(updates.parseVersion('1.17.1.4'), null);
    assert.deepStrictEqual(updates.parseVersion('1.17'), [1, 17, 0]);
    assert.deepStrictEqual(updates.parseVersion('v1.17.1'), [1, 17, 1]);
  });
  await ok('stale 缓存未来日期不采信', async () => {
    const fetchJson = async () => { throw new Error('offline'); };
    await assert.rejects(updates.checkForUpdate('1.17.1', {
      fetchJson, staggerMs: 1, graceMs: 1, confirmMs: 10, rounds: 1,
      sleep: () => Promise.resolve(), rand: () => 0,
      now: 1000000,
      readCache: async () => ({ latest: '1.17.1', at: 1000000 + 86400000 }) }));
  });

  console.log('ZIP 一致性/压缩比/空包');
  await ok('空 ZIP 明确拒绝', () => {
    assert.throws(() => zip.extractZip(buildZip([]),
      path.join(tmp, 'empty')), /空/);
    assert.throws(() => zip.planExtraction([]), /空/);
  });
  await ok('CD/local 方法不一致拒绝', () => {
    const buf = buildZip([{ name: 'index.html', data: Buffer.from('<h1>x</h1>') }],
      (lh) => lh.writeUInt16LE(8, 8));
    assert.throws(() => zip.extractZip(buf, path.join(tmp, 'diff')),
      /不一致/);
  });
  await ok('CD nameLen 越界拒绝', () => {
    const buf = Buffer.from(buildZip(
      [{ name: 'index.html', data: Buffer.from('<h1>x</h1>') }]));
    const cdAt = buf.indexOf(Buffer.from([0x50, 0x4b, 0x01, 0x02]));
    buf.writeUInt16LE(60000, cdAt + 28);
    assert.throws(() => zip.listEntries(buf), /越界/);
  });
  await ok('单条目压缩比 >100:1 且 >16MB 拒绝', () => {
    const big = Buffer.alloc(17 * 1024 * 1024, 0);
    const buf = buildZip([{ name: 'index.html', data: big, method: 8 }]);
    assert.throws(() => zip.extractZip(buf, path.join(tmp, 'bomb')),
      /压缩比/);
  });
  await ok('正常包仍可解压', () => {
    const buf = buildZip([{ name: 'index.html', data: Buffer.from('<h1>ok</h1>') }]);
    const out = zip.extractZip(buf, path.join(tmp, 'good'));
    assert.deepStrictEqual(out.files, ['index.html']);
  });

  console.log('权限损坏零回退');
  await ok('缺失/损坏 -> 零权限；显式未声明 -> 基线', () => {
    assert.deepStrictEqual(permCore.effective({}), []);
    assert.deepStrictEqual(permCore.effective({ declared: 'junk' }), []);
    assert.deepStrictEqual(permCore.effective({ undeclared: true }),
      ['network', 'storage']);
    assert.deepStrictEqual(
      permCore.effective({ declared: ['camera'] }), ['camera']);
  });

  console.log('深链 scheme/http 明示字段');
  await ok('http 深链带 scheme/isHttp/isPrivate', () => {
    const plan = guards.parseDeepLinkImport(
      'stardock://import?url=' +
      encodeURIComponent('http://example.com/a.zip'));
    assert.strictEqual(plan.scheme, 'http');
    assert.strictEqual(plan.isHttp, true);
    assert.strictEqual(plan.isPrivate, false);
    const lan = guards.parseDeepLinkImport(
      'stardock://import?url=' +
      encodeURIComponent('http://192.168.1.2/a.zip'));
    assert.strictEqual(lan.isPrivate, true);
  });

  console.log('三端 catalog 副本');
  const catalogs = [
    '../../ios/www/catalog.html',
    '../../android/app/src/main/assets/catalog.html',
    '../renderer/catalog.html'].map((rel) =>
    fs.readFileSync(path.join(__dirname, rel), 'utf8'));
  await ok('对账禁止按名匹配、pending 不删、真实版本、origin 校验', () => {
    for (const c of catalogs) {
      assert.ok(!c.includes('names.has'), 'name match remains');
      assert.ok(!c.includes('d.name&&r.name'), 'result name match remains');
      assert.ok(c.includes("else if(r.state==='confirmed')delete importState[id]"));
      assert.ok(c.includes('r.version=byId.get(id)'));
      assert.ok(c.includes("typeof d.version==='string'"));
      assert.ok(c.includes('e.origin!==myOrigin'));
      assert.ok(c.includes('graceMs:6000'));
      assert.ok(!c.includes('graceMs:1500'));
    }
  });
  await ok('docScore 量纲统一：新 updatedAt 胜旧 serial', () => {
    const c = catalogs[0];
    const m = c.match(/function docScore\(v\)\{[\s\S]*?\n\}/);
    assert.ok(m, 'docScore not found');
    const docScore = eval('(' + m[0].replace('function docScore', 'function') + ')');
    const cmp = (a, b) => {
      for (let i = 0; i < 2; i++) if (a[i] !== b[i]) return a[i] - b[i];
      return 0;
    };
    const oldSerial = docScore({ serial: 2026122701, updatedAt: '2026-12-27T00:00:00Z' });
    const newUpdated = docScore({ updatedAt: '2026-12-28T00:00:00Z' });
    assert.ok(cmp(newUpdated, oldSerial) > 0);
    const serialOnly = docScore({ serial: 2026122802 });
    assert.ok(cmp(serialOnly, oldSerial) > 0);
  });

  fs.rmSync(tmp, { recursive: true, force: true });
  console.log('\nv3251-regressions-test: ' + passed + ' passed');
})().catch((e) => { console.error(e); process.exit(1); });
