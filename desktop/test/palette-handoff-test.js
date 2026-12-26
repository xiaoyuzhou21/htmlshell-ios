// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 桌面便捷自测（纯逻辑 + 接线静态断言，无 GUI）：
 * 命令面板命令表/打分过滤/键盘选择/置灰原因、最近项目拼装、
 * 拖放分类、统一交接包构建/净化/匹配/指令/剪贴板裁剪，
 * 以及渲染层复用既有 IPC、不新增通道的接线口径。
 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const W = require('../workspace-core.js');

let passed = 0;
function ok(name, fn) { fn(); passed++; console.log('  ✓ ' + name); }
const read = (rel) => fs.readFileSync(path.join(__dirname, rel), 'utf8');

const P = [
  { id: 'a', name: '赛车游戏', entry: 'index.html', source: 'zip',
    createdAt: 100, updatedAt: 300 },
  { id: 'b', name: 'Notes 笔记', entry: 'app/main.html', source: 'html',
    createdAt: 200, updatedAt: 200 },
  { id: 'c', name: '画板', entry: 'index.html', source: 'folder',
    createdAt: 300, updatedAt: 100 }
];
const DP = { projectPath: '/Users/x/dev/my-game', hot: true,
  lastPhone: { name: 'iPhone', host: '192.168.1.9', port: 12345 } };

console.log('命令面板拼装');
ok('空查询序：重推/重开 → 最近配置 → 命令；提示只露项目名与手机名', () => {
  const items = W.buildPaletteItems({ profiles: P, activeId: 'a', devpush: DP });
  assert.strictEqual(items[0].action, 'repush-recent');
  assert.strictEqual(items[1].action, 'reopen-recent-project');
  assert.strictEqual(items[0].hintZh, 'my-game → iPhone');
  assert.ok(!JSON.stringify(items).includes('/Users/x'));
  assert.ok(!JSON.stringify(items).includes('192.168'));
  assert.deepStrictEqual(items.slice(2, 5).map((i) => i.profileId),
    ['a', 'b', 'c']);
  const actions = items.map((i) => i.action);
  for (const a of ['import-html', 'paste-code', 'send-to-phone',
    'package-share', 'dev-console', 'settings', 'handoff-copy-instruction',
    'handoff-export-state', 'handoff-import']) {
    assert.ok(actions.includes(a), '缺命令 ' + a);
  }
  assert.strictEqual(new Set(items.map((i) => i.id)).size, items.length);
});
ok('置灰：无项目/无手机/无当前配置时禁用并给原因', () => {
  const bare = W.buildPaletteItems({ profiles: [], activeId: null, devpush: {} });
  const by = Object.fromEntries(bare.map((i) => [i.action, i]));
  assert.strictEqual(by['repush-recent'].disabled, true);
  assert.ok(by['repush-recent'].reasonZh.includes('最近项目'));
  assert.strictEqual(by['package-share'].disabled, true);
  assert.strictEqual(by['devtools'].disabled, true);
  assert.strictEqual(by['import-html'].disabled, false);
  assert.strictEqual(by['handoff-import'].disabled, false);
  const noPhone = W.buildPaletteItems({ profiles: P, activeId: 'a',
    devpush: { projectPath: '/x/proj', lastPhone: null } });
  const repush = noPhone.find((i) => i.action === 'repush-recent');
  assert.strictEqual(repush.disabled, true);
  assert.ok(repush.reasonZh.includes('手机'));
});
ok('最近配置：去重、按 updatedAt、封顶、不改原数组', () => {
  const dup = P.concat([{ id: 'a', name: 'dup', updatedAt: 999 }]);
  assert.deepStrictEqual(W.recentProfiles(dup, 2).map((p) => p.id), ['a', 'b']);
  assert.strictEqual(W.recentProfiles(null).length, 0);
  assert.strictEqual(W.baseNameOf('/a/b/proj/'), 'proj');
  assert.strictEqual(W.baseNameOf('C:\\dev\\proj'), 'proj');
});

console.log('面板过滤与键盘');
ok('打分：标签前缀 > 包含 > 关键词；空格 AND；无匹配 -1', () => {
  const items = W.buildPaletteItems({ profiles: P, activeId: 'a', devpush: DP });
  assert.strictEqual(W.filterPaletteItems(items, '导入')[0].action, 'import-html');
  assert.strictEqual(W.filterPaletteItems(items, '重推')[0].action, 'repush-recent');
  assert.strictEqual(W.filterPaletteItems(items, '赛车')[0].profileId, 'a');
  assert.strictEqual(W.filterPaletteItems(items, 'notes')[0].profileId, 'b');
  assert.ok(W.filterPaletteItems(items, '打包 分享')
    .some((i) => i.action === 'package-share'));
  assert.strictEqual(W.filterPaletteItems(items, '不存在的词xyz').length, 0);
  assert.strictEqual(W.filterPaletteItems(items, '').length,
    Math.min(items.length, W.PALETTE_LIMIT));
});
ok('键盘选择：循环、跳过禁用、Page 步进、全禁用 -1', () => {
  const items = [{ disabled: false }, { disabled: true },
    { disabled: false }, { disabled: false }];
  assert.strictEqual(W.movePaletteSelection(items, -1, 1), 0);
  assert.strictEqual(W.movePaletteSelection(items, 0, 1), 2);
  assert.strictEqual(W.movePaletteSelection(items, 3, 1), 0);
  assert.strictEqual(W.movePaletteSelection(items, 0, -1), 3);
  assert.strictEqual(W.movePaletteSelection(items, 0, 8), 3);
  assert.strictEqual(W.movePaletteSelection([{ disabled: true }], -1, 1), -1);
  assert.strictEqual(W.movePaletteSelection([], -1, 1), -1);
  assert.strictEqual(W.movePaletteSelection(items, 99, 1), 0);
});

console.log('拖放分类');
ok('文件：可导入/Skill/交接/未知/混合/无扩展名（文件夹）', () => {
  assert.strictEqual(W.classifyDrop({ files: [{ name: 'a.html' }] }).kind,
    'files-importable');
  assert.strictEqual(W.classifyDrop({ files: [{ name: 'a.stardock-skill' }] }).kind,
    'files-skill');
  assert.strictEqual(W.classifyDrop({ files: [{ name: 'x.handoff.json' }] }).kind,
    'files-handoff');
  assert.strictEqual(W.classifyDrop({ files: [{ name: 'x.stardock-handoff' }] }).handoff, 1);
  assert.strictEqual(W.classifyDrop({ files: [{ name: 'a.exe' }] }).kind,
    'files-unknown');
  const mixed = W.classifyDrop({ files: [{ name: 'a.zip' }, { name: 'b.exe' }] });
  assert.strictEqual(mixed.kind, 'files-mixed');
  assert.strictEqual(mixed.unknown, 1);
  assert.strictEqual(W.classifyDrop({ files: [{ name: 'myfolder' }] }).maybeFolder, 1);
});
ok('拖动中：items/types 判文件或文本', () => {
  assert.strictEqual(W.classifyDrop({
    items: [{ kind: 'file', type: 'text/html' }], types: ['Files'] }).kind,
    'files-pending');
  assert.strictEqual(W.classifyDrop({ types: ['text/plain'] }).kind, 'text');
  assert.strictEqual(W.classifyDrop({}).kind, 'none');
});

console.log('统一交接');
ok('构建：只含名称级状态，无路径/地址/存储字段', () => {
  const pkg = W.buildHandoffPackage({ profiles: P, activeId: 'a',
    devpush: DP, createdAt: 42,
    task: { title: '调关卡', summary: '第三关太难', nextSteps: ['改数值'] } });
  assert.strictEqual(pkg.kind, 'stardock-handoff');
  assert.strictEqual(pkg.recentProject.name, 'my-game');
  assert.strictEqual(pkg.lastPhone.name, 'iPhone');
  const json = JSON.stringify(pkg);
  assert.ok(!json.includes('/Users/x') && !json.includes('192.168'));
  assert.ok(!json.includes('port') && !json.includes('cookie'));
  assert.strictEqual(pkg.profiles[0].active, true);
  assert.deepStrictEqual(pkg.suggestedActions.map((a) => a.type),
    ['open-profile', 'send-to-phone']);
});
ok('净化：拒绝错 kind/version/超大/坏 JSON，丢未知字段与非白名单动作', () => {
  assert.strictEqual(W.sanitizeHandoffPackage('not json'), null);
  assert.strictEqual(W.sanitizeHandoffPackage({ kind: 'x', version: 1 }), null);
  assert.strictEqual(W.sanitizeHandoffPackage(
    { kind: 'stardock-handoff', version: 99 }), null);
  assert.strictEqual(W.sanitizeHandoffPackage('x'.repeat(300000)), null);
  const pkg = W.sanitizeHandoffPackage(JSON.stringify({
    kind: 'stardock-handoff', version: 1, evil: 'drop-me',
    task: { title: 't'.repeat(500), nextSteps: ['a', 42, 'b'] },
    profiles: [{ name: '赛车游戏', entry: 'index.html', path: '/etc/passwd' },
      { name: 42 }, null],
    suggestedActions: [{ type: 'delete-all', name: 'x' },
      { type: 'open-profile', name: '赛车游戏' }]
  }));
  assert.strictEqual(pkg.evil, undefined);
  assert.strictEqual(pkg.task.title.length, 160);
  assert.deepStrictEqual(pkg.task.nextSteps, ['a', 'b']);
  assert.strictEqual(pkg.profiles.length, 1);
  assert.strictEqual(pkg.profiles[0].path, undefined);
  assert.deepStrictEqual(pkg.suggestedActions.map((a) => a.type),
    ['open-profile']);
});
ok('匹配：按名称找本机配置，无同名给 null 不臆测', () => {
  const pkg = W.buildHandoffPackage({ profiles: P, activeId: 'a', devpush: DP });
  pkg.profiles.push({ name: '不存在的', entry: '', source: '',
    updatedAt: null, active: false });
  const matched = W.matchHandoffProfiles(pkg, P);
  assert.strictEqual(matched[0].profileId, 'a');
  assert.strictEqual(matched[matched.length - 1].profileId, null);
  assert.strictEqual(W.isHandoffFileName('a.HANDOFF.JSON'), true);
  assert.strictEqual(W.isHandoffFileName('a.json'), false);
});
ok('指令与裁剪：含边界声明与 JSON 块，裁到剪贴板上限内', () => {
  const many = Array.from({ length: 50 }, (_, i) => ({
    id: 'p' + i, name: '配置' + i + 'x'.repeat(60),
    entry: 'index.html', source: 'zip', updatedAt: i }));
  const pkg = W.buildHandoffPackage({ profiles: many, activeId: 'p49',
    devpush: DP, task: { summary: 's'.repeat(2000),
      nextSteps: Array.from({ length: 20 }, () => 'step'.repeat(60)) } });
  const fitted = W.fitHandoffPackage(pkg, 8000);
  assert.ok(JSON.stringify(fitted).length <= 8000);
  assert.strictEqual(pkg.profiles.length, 50); // 原包不被改
  const text = W.buildHandoffInstruction(fitted, 'zh');
  assert.ok(text.includes('不含文件路径'));
  assert.ok(text.includes('```json'));
  assert.ok(W.buildHandoffInstruction(fitted, 'en')
    .includes('no file paths'));
});

console.log('接线静态断言');
ok('渲染层：面板/最近条/交接复用既有 IPC，preload 无新通道', () => {
  const app = read('../renderer/app.js');
  for (const needle of ['W.buildPaletteItems', 'W.filterPaletteItems',
    'W.movePaletteSelection', 'W.classifyDrop', 'W.buildHandoffPackage',
    'W.sanitizeHandoffPackage', "api.invoke('devpush:send', {})",
    "api.invoke('devpush:export', { encrypt: !!(encEl && encEl.checked) })",
    "api.invoke('profiles:import-path'", "api.invoke('clipboard:write'",
    "case 'search': openPalette()"]) {
    assert.ok(app.includes(needle), 'app.js 缺 ' + needle);
  }
  const html = read('../renderer/index.html');
  for (const id of ['palette-modal', 'palette-input', 'palette-list',
    'recent-strip', 'btn-recent-repush', 'btn-palette', 'handoff-modal',
    'handoff-paste', 'drop-title']) {
    assert.ok(html.includes('id="' + id + '"'), 'index 缺 #' + id);
  }
  const preload = read('../preload.js');
  assert.ok(!preload.includes('handoff:'), '不应新增交接 IPC 通道');
  const pkg = JSON.parse(read('../package.json'));
  assert.ok(pkg.scripts.test.includes('node test/palette-handoff-test.js'));
});

console.log('\npalette-handoff-test: ' + passed + ' passed');
