// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* UI 结构回归（布局重构防回退）：
 * - index.html id 唯一；app.js 里 $('...') 引用的 id 全部存在
 *   （改版挪动 DOM 时漏删/重名会在这里红，而不是真机点不动）；
 * - 每个静态按钮都有绑定（addEventListener / data 属性委托 /
 *   表单语义），无摆设按钮；
 * - 液态玻璃与无障碍令牌齐全（折射滤镜、指针高光变量、
 *   减动效/降低透明度/高对比、焦点环）；
 * - 精选页三端副本关键结构一致（粘性工具栏、搜索、分类、页脚链接）。
 * 纯静态断言，不启动 Electron。 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const root = path.join(__dirname, '..', '..');
const read = (p) => fs.readFileSync(path.join(root, p), 'utf8');
let passed = 0;
function ok(name, fn) { fn(); passed++; console.log('  ✓ ' + name); }

const index = read('desktop/renderer/index.html');
const app = read('desktop/renderer/app.js');
const css = read('desktop/renderer/styles.css');

ok('index.html id 唯一', () => {
  const ids = [...index.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]);
  const dup = ids.filter((v, i) => ids.indexOf(v) !== i);
  assert.deepStrictEqual(dup, [], '重复 id: ' + dup.join(','));
});
ok('app.js 引用的 $() id 全部存在于 index.html', () => {
  const ids = new Set([...index.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]));
  const refs = new Set([...app.matchAll(/\$\('([a-z0-9-]+)'\)/g)].map((m) => m[1]));
  const missing = [...refs].filter((r) => !ids.has(r));
  assert.deepStrictEqual(missing, [], '缺失 id: ' + missing.join(','));
});
ok('静态按钮都有绑定或委托属性（无摆设）', () => {
  const buttons = [...index.matchAll(/<button([^>]*)>/g)].map((m) => m[1]);
  assert.ok(buttons.length > 40, '按钮数异常: ' + buttons.length);
  const unbound = [];
  for (const attrs of buttons) {
    const id = (attrs.match(/id="([^"]+)"/) || [])[1];
    if (/data-(github|batch|dev-tab)=/.test(attrs)) continue; // 事件委托
    if (id && (app.includes("$('" + id + "')") ||
        app.includes('getElementById(\'' + id + '\')'))) continue;
    unbound.push(id || attrs.slice(0, 60));
  }
  assert.deepStrictEqual(unbound, [], '无绑定按钮: ' + unbound.join(','));
});
ok('任务分层结构齐全（双主入口/管理折叠/连接区/空状态三路）', () => {
  for (const marker of ['primary-actions', 'btn-manage', 'manage-panel',
      'connect-zone', 'btn-stage-catalog', 'btn-stage-paste',
      'aria-expanded', 'aria-controls="manage-panel"']) {
    assert.ok(index.includes(marker), '缺 ' + marker);
  }
  assert.ok(app.includes('bindManageToggle'), '管理折叠未绑定');
  assert.ok(app.includes('sd-ui-manage'), '展开状态未持久化');
});
ok('液态玻璃令牌齐全（折射/指针高光/色散/降档）', () => {
  for (const marker of ['sd-refract', 'backdrop-filter: url("#sd-refract")',
      '--mx', 'prefers-reduced-transparency', 'prefers-contrast',
      'prefers-reduced-motion', ':focus-visible']) {
    assert.ok(index.includes(marker) || css.includes(marker),
      '缺 ' + marker);
  }
  assert.ok(app.includes('bindGlassSpecular'), '指针高光未绑定');
  assert.ok(css.includes('html[data-perf="energy"]'),
    '节能档玻璃降级缺失');
});
ok('精选页三端副本结构一致', () => {
  for (const p of ['desktop/renderer/catalog.html',
      'ios/www/catalog.html',
      'android/app/src/main/assets/catalog.html']) {
    const h = read(p);
    for (const marker of ['class="toolbar"', 'id="q"', 'data-f="all"',
        'class="repo-links"', 'sd-refract', 'prefers-reduced-transparency',
        'docScore', 'raceWithRetry']) {
      assert.ok(h.includes(marker), p + ' 缺 ' + marker);
    }
    const ids = [...h.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]);
    const dup = ids.filter((v, i) => ids.indexOf(v) !== i);
    assert.deepStrictEqual(dup, [], p + ' 重复 id: ' + dup.join(','));
  }
});
ok('PWA 底部导航与玻璃齐全', () => {
  const h = read('docs/pwa/index.html');
  for (const marker of ['class="tabbar"', 'data-go="card-import"',
      'data-go="card-saved"', 'id="card-backup"',
      'prefers-reduced-transparency']) {
    assert.ok(h.includes(marker), 'PWA 缺 ' + marker);
  }
});
console.log('\nui-structure-test: ' + passed + ' passed');
