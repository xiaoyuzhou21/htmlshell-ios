// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 性能模式自测（纯逻辑 + 接线静态断言，无 GUI）：
 * 三档策略/启动开关、温控调速器迟滞、后台冻结判定、渲染合并器、
 * settings 净化、桌面与 PWA 两份 perf-core 一致、关键接线存在
 * （启动开关在 whenReady 前、IPC 白名单、目录懒加载、PWA 懒脚本）。
 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const perf = require('../perf-core.js');
const guards = require('../guards.js');

let passed = 0;
function ok(name, fn) { fn(); passed++; console.log('  ✓ ' + name); }
const read = (rel) => fs.readFileSync(path.join(__dirname, rel), 'utf8');

console.log('三档策略');
ok('档位归一化：非法回退均衡', () => {
  assert.strictEqual(perf.normalizeMode('performance'), 'performance');
  assert.strictEqual(perf.normalizeMode('energy'), 'energy');
  assert.strictEqual(perf.normalizeMode('turbo'), 'balanced');
  assert.strictEqual(perf.normalizeMode(undefined), 'balanced');
  assert.strictEqual(perf.normalizeMode(null), 'balanced');
});
ok('性能档后台不节流、节能档节流+冻结+降特效', () => {
  const p = perf.policyFor('performance');
  const b = perf.policyFor('balanced');
  const e = perf.policyFor('energy');
  assert.strictEqual(p.backgroundThrottling, false);
  assert.strictEqual(b.backgroundThrottling, true);
  assert.strictEqual(e.backgroundThrottling, true);
  assert.strictEqual(p.freezeAfterMs, 0);
  assert.strictEqual(b.freezeAfterMs, 0);
  assert.ok(e.freezeAfterMs > 0);
  assert.strictEqual(e.blurPx, 0);
  assert.strictEqual(e.animations, false);
  assert.ok(b.blurPx < p.blurPx);
  assert.ok(e.bgSyncIntervalMs > b.bgSyncIntervalMs);
  assert.ok(b.bgSyncIntervalMs > p.bgSyncIntervalMs);
  assert.ok(e.maxRunning < b.maxRunning && e.maxPanes < b.maxPanes);
  assert.ok(e.diskCacheBytes < b.diskCacheBytes);
  assert.ok(b.diskCacheBytes < p.diskCacheBytes);
});
ok('policyFor 返回拷贝，改不污染策略表', () => {
  const p = perf.policyFor('energy');
  p.maxRunning = 999;
  assert.notStrictEqual(perf.policyFor('energy').maxRunning, 999);
});
ok('启动开关按档：GPU 光栅化全开、线程/缓存分档、节能封堆', () => {
  const names = (m) => perf.electronSwitches(m).map(([n]) => n);
  for (const m of perf.MODES) {
    assert.ok(names(m).includes('enable-gpu-rasterization'), m);
    assert.ok(!names(m).includes('ignore-gpu-blocklist'), m);
  }
  const sw = (m, n) => {
    const hit = perf.electronSwitches(m).find(([name]) => name === n);
    return hit ? hit[1] : undefined;
  };
  assert.strictEqual(sw('performance', 'num-raster-threads'), '4');
  assert.strictEqual(sw('balanced', 'num-raster-threads'), '2');
  assert.strictEqual(sw('energy', 'num-raster-threads'), '1');
  assert.ok(names('performance').includes('enable-zero-copy'));
  assert.ok(!names('energy').includes('enable-zero-copy'));
  assert.strictEqual(sw('performance', 'js-flags'), undefined);
  assert.ok(String(sw('energy', 'js-flags')).includes('max-old-space-size'));
});

console.log('温控降频');
ok('生效档只往下压、永不越过用户档', () => {
  assert.strictEqual(perf.effectiveMode('performance', 0), 'performance');
  assert.strictEqual(perf.effectiveMode('performance', 1), 'balanced');
  assert.strictEqual(perf.effectiveMode('performance', 2), 'energy');
  assert.strictEqual(perf.effectiveMode('balanced', 1), 'energy');
  assert.strictEqual(perf.effectiveMode('balanced', 2), 'energy');
  assert.strictEqual(perf.effectiveMode('energy', 0), 'energy');
  assert.strictEqual(perf.effectiveMode('energy', 99), 'energy');
});
ok('冻结只在自选节能或温控压满时允许', () => {
  assert.strictEqual(perf.resolve('energy', 0).freezeBackground, true);
  assert.strictEqual(perf.resolve('balanced', 1).freezeBackground, false);
  assert.strictEqual(perf.resolve('performance', 2).freezeBackground, true);
  assert.strictEqual(perf.resolve('performance', 1).freezeBackground, false);
});
ok('系统温度 serious/critical 立即降档', () => {
  let g = perf.governorInit();
  g = perf.governorStep(g, { autoThermal: true, thermal: 'serious', cpuPercent: 10 }, 1000);
  assert.strictEqual(g.level, 1);
  g = perf.governorStep(g, { autoThermal: true, thermal: 'critical', cpuPercent: 10 }, 2000);
  assert.strictEqual(g.level, 2);
});
ok('CPU 持续高才降（单样本尖峰不降），电池阈值更低', () => {
  let g = perf.governorInit();
  const hot = { autoThermal: true, thermal: 'unknown', cpuPercent: 200 };
  g = perf.governorStep(g, hot, 0);
  assert.strictEqual(g.level, 0);
  g = perf.governorStep(g, hot, 10000);
  assert.strictEqual(g.level, 0);
  g = perf.governorStep(g, hot, 20000);
  assert.strictEqual(g.level, 1);
  // 150% 接电不算热、电池供电算热
  let g2 = perf.governorInit();
  for (let i = 0; i < 3; i++) {
    g2 = perf.governorStep(g2,
      { autoThermal: true, thermal: 'unknown', cpuPercent: 150 }, i * 10000);
  }
  assert.strictEqual(g2.level, 0);
  let g3 = perf.governorInit();
  for (let i = 0; i < 3; i++) {
    g3 = perf.governorStep(g3,
      { autoThermal: true, thermal: 'unknown', cpuPercent: 150, onBattery: true },
      i * 10000);
  }
  assert.strictEqual(g3.level, 1);
});
ok('恢复迟滞：冷却持续 + 最小驻留后逐级回升', () => {
  let g = perf.governorStep(perf.governorInit(),
    { autoThermal: true, thermal: 'critical', cpuPercent: 300 }, 0);
  assert.strictEqual(g.level, 2);
  const cool = { autoThermal: true, thermal: 'nominal', cpuPercent: 20 };
  // 驻留期内不恢复
  for (let i = 1; i <= 4; i++) g = perf.governorStep(g, cool, i * 10000);
  assert.strictEqual(g.level, 2);
  // 驻留期满 + 冷却样本够：回退一级（不直接跳回 0）
  g = perf.governorStep(g, cool, 70000);
  assert.strictEqual(g.level, 1);
  for (let i = 1; i <= 4; i++) g = perf.governorStep(g, cool, 70000 + i * 10000);
  g = perf.governorStep(g, cool, 140000);
  assert.strictEqual(g.level, 0);
});
ok('关智能温控立即回用户档；样本缺失不误降', () => {
  let g = perf.governorStep(perf.governorInit(),
    { autoThermal: true, thermal: 'critical', cpuPercent: 300 }, 0);
  g = perf.governorStep(g, { autoThermal: false }, 1000);
  assert.strictEqual(g.level, 0);
  let g2 = perf.governorInit();
  for (let i = 0; i < 5; i++) {
    g2 = perf.governorStep(g2, { autoThermal: true, thermal: 'unknown' }, i * 10000);
  }
  assert.strictEqual(g2.level, 0);
});

console.log('冻结判定 / 合并器 / 增量列表');
ok('shouldFreeze：活跃/LAN 绑定/未超时不冻结', () => {
  const base = { freezeBackground: true, freezeAfterMs: 300000, now: 1000000, lastActiveAt: 0 };
  assert.strictEqual(perf.shouldFreeze(base), true);
  assert.strictEqual(perf.shouldFreeze(Object.assign({}, base, { isActive: true })), false);
  assert.strictEqual(perf.shouldFreeze(Object.assign({}, base, { lanBound: true })), false);
  assert.strictEqual(perf.shouldFreeze(Object.assign({}, base, { lastActiveAt: 900000 })), false);
  assert.strictEqual(perf.shouldFreeze(Object.assign({}, base, { freezeBackground: false })), false);
  assert.strictEqual(perf.shouldFreeze(Object.assign({}, base, { freezeAfterMs: 0 })), false);
});
ok('合并器：同 key 一帧只跑最后一次，多 key 同帧', () => {
  const frames = [];
  const c = perf.createCoalescer((cb) => frames.push(cb));
  const ran = [];
  c.schedule('lan', () => ran.push('old'));
  c.schedule('lan', () => ran.push('new'));
  c.schedule('console', () => ran.push('console'));
  assert.strictEqual(frames.length, 1);
  assert.strictEqual(c.pendingCount(), 2);
  frames[0]();
  assert.deepStrictEqual(ran, ['new', 'console']);
  assert.strictEqual(c.pendingCount(), 0);
});
ok('listWindow 增量窗口', () => {
  assert.deepStrictEqual(perf.listWindow(0, 0, 25),
    { renderCount: 0, hasMore: false, nextShown: 0 });
  const w = perf.listWindow(100, 0, 25);
  assert.strictEqual(w.renderCount, 25);
  assert.strictEqual(w.hasMore, true);
  assert.strictEqual(w.nextShown, 50);
  assert.strictEqual(perf.listWindow(100, 90, 25).renderCount, 90);
  assert.strictEqual(perf.listWindow(30, 90, 25).hasMore, false);
});

console.log('持久化净化');
ok('sanitizeSettings 接受三档、拒绝非法档位', () => {
  const d = { perfMode: 'balanced', perfAutoThermal: true };
  assert.strictEqual(
    guards.sanitizeSettings({ perfMode: 'energy' }, d).perfMode, 'energy');
  assert.strictEqual(
    guards.sanitizeSettings({ perfMode: 'turbo' }, d).perfMode, 'balanced');
  assert.strictEqual(
    guards.sanitizeSettings({ perfAutoThermal: false }, d).perfAutoThermal, false);
  assert.strictEqual(
    guards.sanitizeSettings({ perfAutoThermal: 'yes' }, d).perfAutoThermal, true);
});

console.log('接线静态断言');
ok('桌面与 PWA 两份 perf-core 逐字一致', () => {
  assert.strictEqual(read('../perf-core.js'), read('../../docs/pwa/perf-core.js'));
});
ok('启动开关在 whenReady 之前 appendSwitch', () => {
  const main = read('../main.js');
  const swIdx = main.indexOf('app.commandLine.appendSwitch');
  const readyIdx = main.indexOf('app.whenReady()');
  assert.ok(swIdx > 0 && readyIdx > swIdx);
  assert.ok(main.includes("require('./perf-core.js')"));
  assert.ok(main.includes('setBackgroundThrottling'));
  assert.ok(main.includes("'perf:state'"));
  assert.ok(main.includes('getCurrentThermalState'));
  // 安全门禁未被性能改动触碰：guest 仍 sandbox+contextIsolation
  assert.ok(main.includes('webPreferences.sandbox = true'));
  assert.ok(main.includes('webPreferences.contextIsolation = true'));
});
ok('preload 白名单含 perf:state 与 evt:perf', () => {
  const pre = read('../preload.js');
  assert.ok(pre.includes("'perf:state'"));
  assert.ok(pre.includes("'evt:perf'"));
});
ok('渲染层：设置三档、目录懒加载、冻结与合并渲染', () => {
  const html = read('../renderer/index.html');
  assert.ok(html.includes('id="set-perf-mode"'));
  assert.ok(html.includes('id="set-perf-thermal"'));
  assert.ok(html.includes('data-src="catalog.html"'));
  assert.ok(!html.includes('<iframe id="catalog-frame" src='));
  assert.ok(html.includes('../perf-core.js'));
  const app = read('../renderer/app.js');
  assert.ok(app.includes('freezeIdleBackground'));
  assert.ok(app.includes('frameCoalescer'));
  assert.ok(app.includes("api.on('evt:perf'"));
  const css = read('../renderer/styles.css');
  assert.ok(css.includes('html[data-perf="energy"]'));
  assert.ok(css.includes('backdrop-filter: none'));
});
ok('PWA：三档持久化、脚本懒加载、增量列表、SW 预缓存 perf-core', () => {
  const html = read('../../docs/pwa/index.html');
  assert.ok(html.includes('id="perfMode"'));
  assert.ok(html.includes('stardock-pwa-perf'));
  assert.ok(html.includes('loadScriptOnce'));
  assert.ok(!html.includes('<script src="stardock-api.js"></script>'));
  assert.ok(!html.includes('<script src="backup-core.js"></script>'));
  assert.ok(!html.includes('<script src="../stardock-play.js"></script>'));
  assert.ok(html.includes('listWindow'));
  // 沙箱边界不变
  assert.ok(html.includes('sandbox="allow-scripts allow-modals allow-forms"'));
  const sw = read('../../docs/pwa/sw.js');
  assert.ok(sw.includes("'./perf-core.js'"));
});
ok('package.json 打包清单含 perf-core 且版本号为桌面 1.12.0', () => {
  const pkg = JSON.parse(read('../package.json'));
  assert.ok(pkg.build.files.includes('perf-core.js'));
  assert.strictEqual(pkg.version, '1.12.0');
});

console.log('\nperf-test: ' + passed + ' passed');
