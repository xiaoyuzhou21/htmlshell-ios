// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/*
 * 每应用版本快照 / 回滚 / 数据导出测试（profile-snapshots.js）
 * 真文件系统往返：快照原子落位、回滚交换可逆、保留上限 prune、
 * 符号链接不跟随、导出 ZIP 可被自家 zip.js 读回且内容一致、
 * 损坏/残留目录不陪葬、超限明确抛错。
 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const snaps = require('../profile-snapshots.js');
const zip = require('../zip.js');

let pass = 0, fail = 0;
async function test(name, fn) {
  try { await fn(); pass++; console.log('ok -', name); }
  catch (e) { fail++; console.log('FAIL -', name, '\n   ', e && e.message); }
}
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-snap-'));
const write = (p, c) => { fs.mkdirSync(path.dirname(p), { recursive: true }); fs.writeFileSync(p, c); };
const prof = path.join(tmp, 'profile-a');
const site = path.join(prof, 'site');
const readSite = (rel) => fs.readFileSync(path.join(site, rel), 'utf8');

async function main() {
  write(path.join(site, 'index.html'), '<h1>v1</h1>');
  write(path.join(site, 'assets/app.js'), 'console.log(1)');
  write(path.join(site, '中文 文件.txt'), '中文内容');

  let s1, s2;
  await test('createSnapshot: 原子落位 + meta 完整 + list 新→旧', () => {
    s1 = snaps.createSnapshot(prof, { entry: 'index.html', label: 'v1', now: 1700000000000 });
    assert.strictEqual(s1.files, 3);
    assert.ok(s1.bytes > 0);
    write(path.join(site, 'index.html'), '<h1>v2</h1>');
    s2 = snaps.createSnapshot(prof, { entry: 'index.html', label: 'v2', now: 1700000001000 });
    const list = snaps.listSnapshots(prof);
    assert.deepStrictEqual(list.map((s) => s.label), ['v2', 'v1']);
    // 快照内容与当时站点一致（v1 快照里仍是 v1）
    const snapIndex = fs.readFileSync(
      path.join(prof, 'versions', s1.id, 'site', 'index.html'), 'utf8');
    assert.strictEqual(snapIndex, '<h1>v1</h1>');
  });

  await test('restoreSnapshot: 回滚换入旧版且当前版自动存快照（可逆）', () => {
    write(path.join(site, 'index.html'), '<h1>v3-broken</h1>');
    const r = snaps.restoreSnapshot(prof, s1.id, { currentEntry: 'index.html', now: 1700000002000 });
    assert.strictEqual(readSite('index.html'), '<h1>v1</h1>');
    assert.ok(r.savedCurrent, '回滚前应自动快照当前版');
    const saved = fs.readFileSync(
      path.join(prof, 'versions', r.savedCurrent.id, 'site', 'index.html'), 'utf8');
    assert.strictEqual(saved, '<h1>v3-broken</h1>');
    // 再回滚到 v2 仍可（目标快照保留）
    snaps.restoreSnapshot(prof, s2.id, { currentEntry: 'index.html', now: 1700000003000 });
    assert.strictEqual(readSite('index.html'), '<h1>v2</h1>');
  });

  await test('restoreSnapshot: 无效 id / 不存在快照明确抛错且不动站点', () => {
    assert.throws(() => snaps.restoreSnapshot(prof, '../evil'), /无效/);
    assert.throws(() => snaps.restoreSnapshot(prof, '1700000000000-zzzz'), /不存在/);
    assert.strictEqual(readSite('index.html'), '<h1>v2</h1>');
  });

  await test('保留上限: 超过 MAX_SNAPSHOTS 删最旧', () => {
    for (let i = 0; i < 6; i++) {
      snaps.createSnapshot(prof, { entry: 'index.html', label: 'bulk' + i, now: 1700000010000 + i * 1000 });
    }
    const list = snaps.listSnapshots(prof);
    assert.strictEqual(list.length, snaps.MAX_SNAPSHOTS);
    assert.strictEqual(list[0].label, 'bulk5');
  });

  await test('崩溃残留临时目录: list 时清理，不陪葬好快照', () => {
    write(path.join(prof, 'versions', '.tmp-1700000099999-abcd', 'site', 'index.html'), 'half');
    write(path.join(prof, 'versions', '1700000099998-wxyz', 'meta.json'), '{broken');
    const before = snaps.listSnapshots(prof).length;
    assert.ok(before > 0);
    assert.ok(!fs.existsSync(path.join(prof, 'versions', '.tmp-1700000099999-abcd')));
  });

  await test('符号链接不跟随: 快照与导出都不带站外文件', () => {
    const outside = path.join(tmp, 'outside-secret.txt');
    write(outside, 'secret');
    try { fs.symlinkSync(outside, path.join(site, 'link.txt')); } catch (e) { return; }
    const s = snaps.createSnapshot(prof, { entry: 'index.html', label: 'link-test', now: 1700000020000 });
    assert.ok(!fs.existsSync(path.join(prof, 'versions', s.id, 'site', 'link.txt')));
    const buf = snaps.exportProfileZip(prof, { profile: { id: 'a', name: 'A', entry: 'index.html' } });
    const names = zip.listEntries(buf).map((e) => e.name);
    assert.ok(!names.some((n) => n.includes('link.txt')), names.join(','));
    fs.rmSync(path.join(site, 'link.txt'));
  });

  await test('exportProfileZip: 自家 zip.js 读回，profile.json/www/cookies 齐全', () => {
    const buf = snaps.exportProfileZip(prof, {
      profile: { id: 'a', name: '应用甲', entry: 'index.html', source: 'zip' },
      cookies: [{ name: 'sid', value: 'x', domain: 'p-a' }]
    });
    const entries = zip.listEntries(buf);
    const names = entries.map((e) => e.name);
    assert.ok(names.includes('profile.json'));
    assert.ok(names.includes('www/index.html'));
    assert.ok(names.includes('www/中文 文件.txt'), names.join(','));
    assert.ok(names.includes('data/cookies.json'));
    const meta = JSON.parse(zip.extractEntry(buf, entries.find((e) => e.name === 'profile.json')).toString('utf8'));
    assert.strictEqual(meta.format, 'stardock-profile-export-v1');
    assert.strictEqual(meta.storageExported.cookies, true);
    assert.strictEqual(meta.storageExported.localStorage, false); // 如实标注未导出
    assert.ok(Array.isArray(meta.snapshots) && meta.snapshots.length > 0);
    const idx = zip.extractEntry(buf, entries.find((e) => e.name === 'www/index.html')).toString('utf8');
    assert.strictEqual(idx, '<h1>v2</h1>');
  });

  await test('超限明确抛错且不留残目录', () => {
    assert.throws(
      () => snaps.createSnapshot(prof, { entry: 'index.html', limits: { maxFiles: 1 } }),
      /上限/);
    const leftovers = fs.readdirSync(path.join(prof, 'versions'))
      .filter((n) => n.startsWith('.tmp-'));
    assert.deepStrictEqual(leftovers, []);
  });

  await test('deleteSnapshot + 入口缺失快照校验失败', () => {
    const list = snaps.listSnapshots(prof);
    assert.strictEqual(snaps.deleteSnapshot(prof, list[0].id), true);
    assert.strictEqual(snaps.deleteSnapshot(prof, list[0].id), false);
    assert.throws(() => snaps.createSnapshot(prof, { entry: 'nope.html' }), /校验失败/);
  });

  await test('独立存储隔离: 两 profile 快照互不可见', () => {
    const profB = path.join(tmp, 'profile-b');
    write(path.join(profB, 'site', 'index.html'), '<h1>B</h1>');
    snaps.createSnapshot(profB, { entry: 'index.html', label: 'B-only', now: 1700000030000 });
    assert.ok(!snaps.listSnapshots(prof).some((s) => s.label === 'B-only'));
    assert.strictEqual(snaps.listSnapshots(profB).length, 1);
  });

  console.log(`\nprofile-snapshots: ${pass} pass, ${fail} fail`);
  fs.rmSync(tmp, { recursive: true, force: true });
  process.exit(fail ? 1 : 0);
}
main();
