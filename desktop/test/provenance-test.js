// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* 分享可溯源自测：规范 JSON / 哈希约定 / 打包注入 / 导入检视 / 旧包兼容。 */
const assert = require('assert');
const fs = require('fs'), os = require('os'), path = require('path'), crypto = require('crypto');
const prov = require('../provenance.js');
const dp = require('../devpush.js');
const { listEntries, extractEntry } = require('../zip.js');

let passed = 0;
function ok(name, fn) { fn(); passed++; console.log('  ✓ ' + name); }
function entriesOf(buffer) {
  return listEntries(buffer).filter((e) => !e.isDir)
    .map((e) => ({ name: e.name, data: extractEntry(buffer, e) }));
}
function manifestOf(buffer) {
  const hit = entriesOf(buffer).find((e) => e.name === 'manifest.json');
  return JSON.parse(hit.data.toString('utf8'));
}

console.log('规范 JSON 与哈希约定');
ok('键递归排序、无空白、数组保序', () => {
  assert.strictEqual(
    prov.canonicalJson({ b: 1, a: { d: [3, 2], c: '星' }, e: null }),
    '{"a":{"c":"星","d":[3,2]},"b":1,"e":null}');
  assert.strictEqual(prov.canonicalJson({ a: undefined, b: [undefined] }), '{"b":[null]}');
});
ok('packageSha256 = 规范全内容哈希（与 tools/pack-stardock 一致）', () => {
  const manifest = { name: 'x', entry: 'index.html', icon: 'icon.png',
    provenance: { packageSha256: 'ignored' } };
  const entries = [
    { name: 'index.html', data: Buffer.from('<h1>hi</h1>') },
    { name: 'icon.png', data: Buffer.from([1, 2, 3]) },
    { name: 'manifest.json', data: Buffer.from('{}') },
  ];
  const h = crypto.createHash('sha256');
  const items = [
    ['icon.png', Buffer.from([1, 2, 3])],
    ['index.html', Buffer.from('<h1>hi</h1>')],
    ['manifest.json', Buffer.from('{"entry":"index.html","icon":"icon.png","name":"x"}', 'utf8')],
  ];
  for (const [n, d] of items) { h.update(n); h.update(Buffer.from([0])); h.update(String(d.length)); h.update(Buffer.from([0])); h.update(d); h.update(Buffer.from([0])); }
  assert.strictEqual(prov.computePackageSha256(entries, manifest), h.digest('hex'));
});

console.log('打包注入（分享/导出/发送到手机统一入口）');
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-prov-'));
const proj = path.join(tmp, 'proj');
fs.mkdirSync(proj);
fs.writeFileSync(path.join(proj, 'index.html'), '<title>溯源测试</title><h1>hi</h1>');
fs.writeFileSync(path.join(proj, 'icon.png'), Buffer.from([0x89, 0x50, 0x4e, 0x47]));
fs.writeFileSync(path.join(proj, 'manifest.json'), JSON.stringify({
  formatVersion: 1, name: '溯源测试', version: '2.0.0', author: '原作者',
  entry: 'index.html', icon: 'icon.png', permissions: []
}));
const pkg = dp.packProject(proj, {
  author: '打包者', sharedBy: '我的电脑', sharedAt: '2026-12-25T06:48:00.000Z'
});
ok('provenance 五字段齐全且原作者不被覆盖', () => {
  const p = pkg.manifest.provenance;
  assert.strictEqual(p.author, '原作者');
  assert.strictEqual(p.source, 'stardock-desktop');
  assert.strictEqual(p.sharedBy, '我的电脑');
  assert.strictEqual(p.sharedAt, '2026-12-25T06:48:00.000Z');
  assert.match(p.packageSha256, /^[0-9a-f]{64}$/);
  assert.deepStrictEqual(manifestOf(pkg.buffer), pkg.manifest);
});
ok('导入检视：哈希校验一致，确认文案含溯源', () => {
  const info = prov.inspectPackageBuffer(pkg.buffer);
  assert.strictEqual(info.hashOk, true);
  assert.strictEqual(info.legacy, false);
  const text = prov.formatProvenanceDetail(info);
  for (const s of ['原作者', 'stardock-desktop', '我的电脑', '2026-12-25', '校验一致']) {
    assert.ok(text.includes(s), s);
  }
});
ok('入口被改 -> 哈希不一致警告', () => {
  const entries = entriesOf(pkg.buffer).map((e) =>
    e.name === 'index.html' ? { name: e.name, data: Buffer.from('<h1>tampered</h1>') } : e);
  const info = prov.inspectPackageBuffer(dp.zipStore(entries));
  assert.strictEqual(info.hashOk, false);
  assert.ok(prov.formatProvenanceDetail(info).includes('⚠ 警告：内容哈希不一致'));
});
ok('manifest 被改（改名冒充）-> 哈希不一致', () => {
  const entries = entriesOf(pkg.buffer).map((e) => {
    if (e.name !== 'manifest.json') return e;
    const m = JSON.parse(e.data.toString('utf8')); m.name = '冒充';
    return { name: e.name, data: Buffer.from(JSON.stringify(m)) };
  });
  assert.strictEqual(prov.inspectPackageBuffer(dp.zipStore(entries)).hashOk, false);
});
ok('转发已有 .stardock：重新注入本次分享者，作者保留', () => {
  const file = path.join(tmp, 'a.stardock');
  fs.writeFileSync(file, pkg.buffer);
  const again = dp.packProject(file, { sharedBy: '第二台电脑' });
  assert.strictEqual(again.manifest.provenance.author, '原作者');
  assert.strictEqual(again.manifest.provenance.sharedBy, '第二台电脑');
  assert.strictEqual(prov.inspectPackageBuffer(again.buffer).hashOk, true);
});
ok('单 HTML 打包：自动 manifest + 溯源（无图标）', () => {
  const html = path.join(tmp, 'solo.html');
  fs.writeFileSync(html, '<title>单文件</title><p>x</p>');
  const p2 = dp.packProject(html, { author: '我', sharedBy: '我的电脑' });
  assert.strictEqual(p2.manifest.provenance.author, '我');
  assert.strictEqual(prov.inspectPackageBuffer(p2.buffer).hashOk, true);
});

console.log('旧包兼容');
ok('无 provenance 旧包：来源未知、hashOk=null、照常', () => {
  const old = dp.packProject(proj, { provenance: false });
  assert.strictEqual(old.manifest.provenance, undefined);
  const info = prov.inspectPackageBuffer(old.buffer);
  assert.strictEqual(info.provenance, null);
  assert.strictEqual(info.hashOk, null);
  assert.strictEqual(info.legacy, true);
  assert.ok(prov.formatProvenanceDetail(info).includes('来源：未知（旧包'));
});
ok('无 manifest 的普通 ZIP：来源未知不抛错', () => {
  const buf = dp.zipStore([{ name: 'index.html', data: Buffer.from('<p>x</p>') }]);
  const info = prov.inspectPackageBuffer(buf);
  assert.strictEqual(info.manifest, null);
  assert.strictEqual(info.legacy, true);
  assert.ok(prov.formatProvenanceDetail(info).includes('来源：未知'));
});
ok('坏包检视不抛错', () => {
  const info = prov.inspectPackageBuffer(Buffer.from('not a zip........'));
  assert.ok(info.error);
  assert.strictEqual(info.hashOk, null);
});

fs.rmSync(tmp, { recursive: true, force: true });
console.log('\n全部通过：' + passed + ' 项');
