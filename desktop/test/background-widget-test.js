// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* background-widget-test.js — 桌面后台同步纯逻辑 + 小窗 HTML。
 * Run: node test/background-widget-test.js */
const bg = require('../background-sync.js');

let passed = 0, failed = 0;
function ok(cond, name) {
  if (cond) passed++;
  else { failed++; console.error('FAIL:', name); }
}

ok(bg.clampIntervalMinutes(1) === 15, 'interval floor');
ok(bg.clampIntervalMinutes(99999) === 1440, 'interval ceiling');
ok(bg.clampIntervalMinutes('x') === 60, 'interval default');
ok(bg.cleanTag('my tag!') === 'my-tag-', 'tag cleaned');

const reg = bg.sanitizeRegistration(
  { tag: 'daily', minIntervalMinutes: 30,
    url: 'https://api.example.com/sync' }, 'p1', 1000000);
ok(reg && reg.nextAt === 1000000 + 30 * 60000 &&
   reg.requiresNetwork === true && reg.profileId === 'p1',
  'registration normalized');
ok(bg.sanitizeRegistration({ tag: 'x', url: 'http://e.com/' },
  'p1', 0) === null, 'http url rejected');
ok(bg.sanitizeRegistration({ tag: 'x', url: 'javascript:1' },
  'p1', 0) === null, 'javascript url rejected');

const state = bg.sanitizeState({
  registrations: [reg, { bogus: true },
    { profileId: 'p2', tag: 'bad', url: 'http://e.com/' }],
  pending: [{ profileId: 'p1', tag: 'daily', firedAt: 5 },
    { nope: 1 }],
  widget: { profileId: 'p1', title: 'T', text: 'x',
    url: 'ftp://evil', x: 10, y: 20 }
});
ok(state.registrations.length === 1, 'state drops bad registrations');
ok(state.pending.length === 1, 'state drops bad pending');
ok(state.widget.url === '' && state.widget.x === 10,
  'widget state sanitized');
ok(bg.sanitizeState(null).registrations.length === 0,
  'null state empty');

const due = bg.dueRegistrations([
  { tag: 'a', nextAt: 100, requiresNetwork: true },
  { tag: 'b', nextAt: 100, requiresNetwork: false },
  { tag: 'c', nextAt: 9999, requiresNetwork: false }
], 500, false);
ok(due.length === 1 && due[0].tag === 'b',
  'due respects network constraint offline');
ok(bg.dueRegistrations([
  { tag: 'a', nextAt: 100, requiresNetwork: true }
], 500, true).length === 1, 'due online');

const advanced = bg.advance(
  { minIntervalMinutes: 60, nextAt: 0 }, 10000000, 'http-200');
ok(advanced.lastFiredAt === 10000000 &&
   advanced.nextAt === 10000000 + 3600000 &&
   advanced.lastStatus === 'http-200', 'advance from now');

const html = bg.widgetHtml({
  title: '<script>alert(1)</script>', text: 'a & "b"'
});
ok(!html.includes('<script>alert') &&
   html.includes('&lt;script&gt;') &&
   html.includes('a &amp; &quot;b&quot;'),
  'widget html escapes content');
ok(html.includes('stardock-widget://open') &&
   html.includes('stardock-widget://close'),
  'widget actions present');
ok(html.includes("default-src 'none'"), 'widget CSP no scripts');

console.log('background-widget-test: ' + passed + ' passed, ' +
  failed + ' failed');
process.exit(failed ? 1 : 0);
