// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 性能实测（手动跑，不进 npm test，计时天然有噪声）：
 *   node test/perf-bench.js
 * 测：启动模块解析（懒加载前后）、大包 peek、打包加密开销、
 * 导入解密吞吐、千级配置列表渲染窗口 vs 全量。
 */
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { execFileSync } = require('child_process');
const guards = require('../guards.js');
const devpush = require('../devpush.js');
const cryptoPkg = require('../crypto-package.js');
const shared = require('../shared.js');

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'stardock-bench-'));
const median = (xs) => xs.slice().sort((a, b) => a - b)[Math.floor(xs.length / 2)];
function bench(name, fn, rounds) {
  const times = [];
  for (let i = 0; i < (rounds || 3); i++) {
    const t = process.hrtime.bigint();
    fn(i);
    times.push(Number(process.hrtime.bigint() - t) / 1e6);
  }
  console.log(name + ': ' + median(times).toFixed(1) + ' ms（中位，' +
    times.map((x) => x.toFixed(1)).join('/') + '）');
  return median(times);
}

/* 启动：子进程冷 require（主进程顶层只加载 shared/guards/crypto-package，
 * lan/devpush/skill/provenance/updates 懒加载） */
function requireMs(modules) {
  const code = modules.map((m) => "require('./" + m + "')").join(';');
  const out = execFileSync(process.execPath, ['-e',
    'const t=process.hrtime.bigint();' + code +
    ';console.log(Number(process.hrtime.bigint()-t)/1e6)'],
    { cwd: path.join(__dirname, '..'), encoding: 'utf8' });
  return parseFloat(out.trim());
}
const eager = [];
const lazy = [];
for (let i = 0; i < 5; i++) {
  eager.push(requireMs(['shared.js', 'guards.js', 'crypto-package.js',
    'lan.js', 'devpush.js', 'skill.js', 'provenance.js', 'updates.js']));
  lazy.push(requireMs(['shared.js', 'guards.js', 'crypto-package.js']));
}
console.log('启动模块解析 全量 require: ' + median(eager).toFixed(1) + ' ms');
console.log('启动模块解析 懒加载后:   ' + median(lazy).toFixed(1) + ' ms');

/* 大包：10MiB 文本（可压缩）+ 10MiB 随机（不可压缩） */
const proj = path.join(tmp, 'proj');
fs.mkdirSync(path.join(proj, 'assets'), { recursive: true });
fs.writeFileSync(path.join(proj, 'index.html'),
  '<title>bench</title>' + '<p>星坞性能测试文本。</p>'.repeat(200000));
fs.writeFileSync(path.join(proj, 'assets/blob.bin'), crypto.randomBytes(10 * 1024 * 1024));
fs.writeFileSync(path.join(proj, 'manifest.json'), JSON.stringify({
  formatVersion: 1, name: 'bench', entry: 'index.html', permissions: []
}));
const plainPkg = devpush.packProject(proj, {});
const plainFile = path.join(tmp, 'plain.stardock');
fs.writeFileSync(plainFile, plainPkg.buffer);
let encPkg = null;
bench('打包明文 20MiB', () => { devpush.packProject(proj, {}); });
bench('打包加密 20MiB（分块 zlib+AES-GCM）', () => {
  encPkg = devpush.packProject(proj, { encrypt: true });
});
const encFile = path.join(tmp, 'enc.stardock');
fs.writeFileSync(encFile, encPkg.buffer);
console.log('包体积 明文 ' + (plainPkg.buffer.length / 1048576).toFixed(2) +
  ' MiB / 加密 ' + (encPkg.buffer.length / 1048576).toFixed(2) + ' MiB');

bench('peek 明文大包（只读中央目录+manifest）', () => {
  guards.peekStardockManifest(plainFile);
}, 5);
bench('peek 加密大包', () => { guards.peekStardockManifest(encFile); }, 5);

const plainMan = guards.peekStardockManifest(plainFile);
bench('导入明文 20MiB（按条目解压落盘）', (i) => {
  guards.materializeSite(path.join(tmp, 'site-plain-' + i),
    { kind: 'zip', path: plainFile, confirmedManifest: plainMan });
});
const encMan = guards.peekStardockManifest(encFile);
const { key } = cryptoPkg.parseKeyInput(encPkg.encryption.keyFile);
const encMs = bench('导入解密 20MiB（逐块验签+解压落盘）', (i) => {
  guards.materializeSite(path.join(tmp, 'site-enc-' + i),
    { kind: 'zip', path: encFile, confirmedManifest: encMan, decryptionKey: key });
});
console.log('解密导入吞吐 ≈ ' + (20 / (encMs / 1000)).toFixed(0) + ' MiB/s（含落盘）');

/* 列表渲染：1000 配置全量拼卡片 vs 虚拟窗口（约 12 张） */
const card = (i) => '<article class="profile-card"><div class="p-name">配置' + i +
  '</div><div class="p-meta">index.html</div><div class="p-actions">' +
  '<button>打开</button>'.repeat(6) + '</div></article>';
bench('列表 1000 卡全量拼 HTML', () => {
  let html = '';
  for (let i = 0; i < 1000; i++) html += card(i);
  return html.length;
}, 5);
bench('列表虚拟窗口拼 HTML（12 卡）', () => {
  const offsets = [0];
  for (let i = 0; i < 1000; i++) offsets.push(offsets[i] + 196);
  const range = shared.virtualRange(offsets, 196 * 500, 800, 400);
  let html = '';
  for (let i = range.start; i < range.end; i++) html += card(i);
  return html.length;
}, 5);
console.log('bench tmp: ' + tmp);
