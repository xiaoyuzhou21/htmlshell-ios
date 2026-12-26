// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 桌面工作区自测（纯逻辑 + 接线静态断言，无 GUI）：
 * 配置库搜索/筛选/排序、批量归一、工作区净化、存储/指标汇总、
 * 快捷键匹配、原生菜单规格（系统 role 不丢），以及主进程/渲染层/
 * preload/package.json 的关键接线与安全口径（恢复默认关、诊断只
 * 计数不回显值、批量导出明示含登录数据）。
 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const W = require('../workspace-core.js');
const guards = require('../guards.js');

let passed = 0;
function ok(name, fn) { fn(); passed++; console.log('  ✓ ' + name); }
const read = (rel) => fs.readFileSync(path.join(__dirname, rel), 'utf8');

const P = [
  { id: 'a', name: '赛车游戏', entry: 'index.html', source: 'zip',
    permissions: ['network', 'lan'], createdAt: 100, updatedAt: 300 },
  { id: 'b', name: 'Notes 笔记', entry: 'app/main.html', source: 'html',
    permissions: ['storage'], createdAt: 200, updatedAt: 200 },
  { id: 'c', name: '画板', entry: 'index.html', source: 'folder',
    permissions: ['storage', 'camera'], encrypted: true,
    createdAt: 300, updatedAt: 100 }
];

console.log('配置库查询');
ok('搜索：名称/入口/权限/加密标记，空格 AND', () => {
  assert.deepStrictEqual(W.queryProfiles(P, { query: '游戏' }).map((p) => p.id), ['a']);
  assert.deepStrictEqual(W.queryProfiles(P, { query: 'main.html' }).map((p) => p.id), ['b']);
  assert.deepStrictEqual(W.queryProfiles(P, { query: 'lan' }).map((p) => p.id), ['a']);
  assert.deepStrictEqual(W.queryProfiles(P, { query: 'storage camera' }).map((p) => p.id), ['c']);
  assert.deepStrictEqual(W.queryProfiles(P, { query: '加密' }).map((p) => p.id), ['c']);
  assert.strictEqual(W.queryProfiles(P, { query: '不存在' }).length, 0);
  assert.strictEqual(W.queryProfiles(P, { query: '  ' }).length, 3);
});
ok('排序：recent/name/created/oldest 与非法回退', () => {
  assert.deepStrictEqual(W.queryProfiles(P, { sort: 'recent' }).map((p) => p.id), ['a', 'b', 'c']);
  assert.deepStrictEqual(W.queryProfiles(P, { sort: 'created' }).map((p) => p.id), ['c', 'b', 'a']);
  assert.deepStrictEqual(W.queryProfiles(P, { sort: 'oldest' }).map((p) => p.id), ['a', 'b', 'c']);
  assert.strictEqual(W.queryProfiles(P, { sort: 'name' })[0].id, 'b'); // Notes 在前
  assert.deepStrictEqual(W.queryProfiles(P, { sort: 'bogus' }).map((p) => p.id), ['a', 'b', 'c']);
  // 不改原数组
  assert.deepStrictEqual(P.map((p) => p.id), ['a', 'b', 'c']);
});
ok('状态筛选走 statusOf，非法状态回退全部', () => {
  const statusOf = (id) => (id === 'a' ? 'running' : id === 'b' ? 'suspended' : 'docked');
  assert.deepStrictEqual(
    W.queryProfiles(P, { status: 'running', statusOf }).map((p) => p.id), ['a']);
  assert.strictEqual(W.queryProfiles(P, { status: 'bogus', statusOf }).length, 3);
  assert.strictEqual(W.queryProfiles(null, {}).length, 0);
  assert.strictEqual(W.queryProfiles([{ name: '无 id' }], {}).length, 0);
});

console.log('批量归一');
ok('去重保序、丢未知、封顶、非法动作/空集返回 null', () => {
  const plan = W.normalizeBatch('delete', ['b', 'a', 'b', 'zzz', 42, ''], ['a', 'b', 'c']);
  assert.deepStrictEqual(plan.ids, ['b', 'a']);
  assert.strictEqual(plan.unknown, 1);
  assert.strictEqual(W.normalizeBatch('nuke', ['a'], ['a']), null);
  assert.strictEqual(W.normalizeBatch('delete', [], ['a']), null);
  assert.strictEqual(W.normalizeBatch('delete', ['zzz'], ['a']), null);
  const many = Array.from({ length: 150 }, (_, i) => 'p' + i);
  const capped = W.normalizeBatch('snapshot', many, many);
  assert.strictEqual(capped.ids.length, W.BATCH_CAP);
  assert.strictEqual(capped.truncated, 50);
});

console.log('工作区净化');
ok('丢已删配置/未知机型/重复，activeId 复验，封顶', () => {
  const opts = { profileIds: ['a', 'b'], deviceIds: ['iphone', 'pixel'] };
  const ws = W.sanitizeWorkspace({
    version: 1, activeId: 'gone',
    open: [
      { id: 'a', panes: [{ deviceId: 'iphone', landscape: true },
        { deviceId: 'unknown' }, { deviceId: 'pixel' }] },
      { id: 'a', panes: [{ deviceId: 'iphone' }] },
      { id: 'gone', panes: [{ deviceId: 'iphone' }] },
      { id: 'b', panes: [] }
    ]
  }, opts);
  assert.deepStrictEqual(ws.open, [{ id: 'a', panes: [
    { deviceId: 'iphone', landscape: true }, { deviceId: 'pixel', landscape: false }] }]);
  assert.strictEqual(ws.activeId, 'a');
  assert.deepStrictEqual(W.sanitizeWorkspace(null, opts),
    { version: 1, activeId: null, open: [] });
  assert.deepStrictEqual(W.sanitizeWorkspace('x', opts).open, []);
  const ids = Array.from({ length: 20 }, (_, i) => 'p' + i);
  const big = W.sanitizeWorkspace(
    { open: ids.map((id) => ({ id, panes: [{ deviceId: 'iphone' },
      { deviceId: 'iphone' }] })) },
    { profileIds: ids, deviceIds: ['iphone'] });
  assert.ok(big.open.length <= W.WORKSPACE_MAX_PROFILES);
  assert.ok(big.open.reduce((s, x) => s + x.panes.length, 0) <= W.WORKSPACE_MAX_PANES);
});

console.log('存储 / 指标汇总');
ok('summarizeStorage：总量/扩展名/最大文件/脏数据', () => {
  const r = W.summarizeStorage([
    { path: 'index.html', size: 100 }, { path: 'js/app.js', size: 300 },
    { path: 'js/lib.JS', size: 200 }, { path: 'README', size: 50 },
    { path: 'bad', size: -5 }, { path: 42, size: 999 }, null
  ]);
  assert.strictEqual(r.files, 5);
  assert.strictEqual(r.bytes, 650);
  assert.strictEqual(r.byExt[0].ext, 'js');
  assert.strictEqual(r.byExt[0].bytes, 500);
  assert.strictEqual(r.largest[0].path, 'js/app.js');
  assert.strictEqual(W.formatBytes(512), '512 B');
  assert.strictEqual(W.formatBytes(1536), '1.5 KB');
  assert.strictEqual(W.formatBytes(5 * 1024 * 1024), '5.0 MB');
  assert.strictEqual(W.formatBytes(-1), '0 B');
});
ok('summarizeMetrics：按类型汇总 CPU/内存，脏数据跳过', () => {
  const r = W.summarizeMetrics([
    { type: 'Browser', cpu: { percentCPUUsage: 5.04 },
      memory: { workingSetSize: 100000 } },
    { type: 'Tab', cpu: { percentCPUUsage: 10 },
      memory: { workingSetSize: 200000 } },
    { type: 'Tab', cpu: { percentCPUUsage: 2.5 },
      memory: { workingSetSize: 50000 } },
    null, { type: 'GPU' }
  ]);
  assert.strictEqual(r.processes, 4);
  assert.strictEqual(r.cpuPercent, 17.5);
  assert.strictEqual(r.memKB, 350000);
  assert.strictEqual(r.byType[0].type, 'Tab');
  assert.strictEqual(r.byType[0].processes, 2);
});

console.log('快捷键与菜单');
ok('matchShortcut：mac Cmd / win Ctrl、shift 区分、Alt 不匹配、数字切换', () => {
  assert.strictEqual(W.matchShortcut({ key: 'k', metaKey: true }, 'darwin'), 'search');
  assert.strictEqual(W.matchShortcut({ key: 'k', ctrlKey: true }, 'darwin'), null);
  assert.strictEqual(W.matchShortcut({ key: 'K', ctrlKey: true }, 'win32'), 'search');
  assert.strictEqual(W.matchShortcut({ key: 'R', metaKey: true, shiftKey: true }, 'darwin'), 'rotate-pane');
  assert.strictEqual(W.matchShortcut({ key: 'r', metaKey: true }, 'darwin'), 'reload-pane');
  assert.strictEqual(W.matchShortcut({ key: 'i', metaKey: true, altKey: true }, 'darwin'), null);
  assert.strictEqual(W.matchShortcut({ key: '3', metaKey: true }, 'darwin'), 'switch-3');
  assert.strictEqual(W.matchShortcut({ key: '3', metaKey: true, shiftKey: true }, 'darwin'), null);
  assert.strictEqual(W.matchShortcut({ key: 'k' }, 'darwin'), null);
  // 与全局剪贴板导入 Cmd/Ctrl+Shift+I 不冲突
  assert.strictEqual(W.matchShortcut({ key: 'I', metaKey: true, shiftKey: true }, 'darwin'), null);
});
ok('menuSpec：系统 role 保留、动作加速键与快捷键表同源', () => {
  for (const platform of ['darwin', 'win32']) {
    const menus = W.menuSpec({ appName: '星坞' }, platform);
    const items = menus.flatMap((m) => m.submenu);
    const roles = items.filter((i) => i.role).map((i) => i.role);
    for (const role of ['quit', 'copy', 'paste', 'selectAll', 'togglefullscreen']) {
      assert.ok(roles.includes(role), platform + ' 缺 role ' + role);
    }
    for (const s of W.SHORTCUTS) {
      const item = items.find((i) => i.action === s.action);
      assert.ok(item, platform + ' 菜单缺动作 ' + s.action);
      assert.strictEqual(item.accelerator, s.accelerator);
    }
    const dev = items.find((i) => i.action === 'devtools');
    assert.strictEqual(dev.accelerator,
      platform === 'darwin' ? 'Command+Alt+I' : 'F12');
  }
});

console.log('接线静态断言');
ok('settings：restoreWorkspace 净化且默认关', () => {
  assert.strictEqual(guards.sanitizeSettings(
    { restoreWorkspace: true }, { restoreWorkspace: false }).restoreWorkspace, true);
  assert.strictEqual(guards.sanitizeSettings(
    { restoreWorkspace: 'yes' }, { restoreWorkspace: false }).restoreWorkspace, false);
  const main = read('../main.js');
  assert.ok(main.includes('restoreWorkspace: false'));
  assert.ok(main.includes("'restoreWorkspace'"));
});
ok('主进程：工作区/批量/诊断/菜单接线，安全口径不回退', () => {
  const main = read('../main.js');
  for (const ch of ['workspace:get', 'workspace:set', 'profiles:batch',
    'diagnostics:get']) {
    assert.ok(main.includes("'" + ch + "':"), '缺 IPC ' + ch);
  }
  assert.ok(main.includes("require('./workspace-core.js')"));
  assert.ok(main.includes('Menu.setApplicationMenu'));
  assert.ok(main.includes('buildAppMenu()'));
  // 诊断只计数：cookieCount 存在且不回显 cookies 数组
  assert.ok(main.includes('cookieCount = cookies.length'));
  // 批量导出与单项同口径明示含登录数据、共用落盘函数
  assert.ok(main.includes('exportProfileBackupTo(profile, res.filePath)'));
  assert.ok(main.includes('导出选中'));
  // 批量复用单项处理器，不新开删除/清存储路径
  assert.ok(main.includes("handlers['profiles:delete'](id)"));
  assert.ok(main.includes("handlers['profiles:clear-data'](id)"));
});
ok('preload 白名单与渲染层接线', () => {
  const preload = read('../preload.js');
  for (const ch of ['workspace:get', 'workspace:set', 'diagnostics:get',
    'profiles:batch', 'evt:menu']) {
    assert.ok(preload.includes("'" + ch + "'"), 'preload 缺 ' + ch);
  }
  const html = read('../renderer/index.html');
  assert.ok(html.includes('../workspace-core.js'));
  for (const id of ['profile-search', 'profile-sort', 'profile-filter',
    'batch-bar', 'dev-body', 'set-restore-workspace']) {
    assert.ok(html.includes('id="' + id + '"'), 'index 缺 #' + id);
  }
  const app = read('../renderer/app.js');
  assert.ok(app.includes('W.queryProfiles'));
  assert.ok(app.includes("api.invoke('profiles:batch'"));
  assert.ok(app.includes("api.invoke('diagnostics:get'"));
  assert.ok(app.includes('restoreWorkspace === true'));
  assert.ok(app.includes("api.on('evt:menu'"));
});
ok('package.json 打包清单含 workspace-core 且测试串联本文件', () => {
  const pkg = JSON.parse(read('../package.json'));
  assert.ok(pkg.build.files.includes('workspace-core.js'));
  assert.ok(pkg.scripts.test.includes('node test/workspace-test.js'));
});

console.log('\nworkspace-test: ' + passed + ' passed');
