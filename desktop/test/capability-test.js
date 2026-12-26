// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* capability-test.js — window.StarDock 内容能力 API（桌面）+ 分享链接
 * guest-preload 用 vm + 假 electron 加载，验证降级口径与通道协议；
 * buildShareUrl 纯函数直测；落地页 XSS 静态检查（无 innerHTML）。 */
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const shared = require('../shared.js');

let passed = 0, failed = 0;
function ok(cond, name) {
  if (cond) { passed++; } else { failed++; console.error('FAIL:', name); }
}

/* ---- buildShareUrl ---- */
ok(shared.buildShareUrl({ id: 'neon-racer' }) ===
  'https://xiaoyuzhou21.github.io/htmlshell-ios/share/?id=neon-racer', 'share url id');
ok(shared.buildShareUrl({ name: '我的 游戏', author: '阿星', desc: 'a&b=c' }) ===
  'https://xiaoyuzhou21.github.io/htmlshell-ios/share/?name=' +
  encodeURIComponent('我的 游戏') + '&author=' + encodeURIComponent('阿星') +
  '&desc=' + encodeURIComponent('a&b=c'), 'share url local encoded');
ok(shared.buildShareUrl({ id: 'x', name: 'ignored' }).includes('id=x') &&
  !shared.buildShareUrl({ id: 'x', name: 'ignored' }).includes('name='),
  'share url id wins over name');
ok(shared.buildShareUrl({}) === shared.SHARE_BASE, 'share url empty');
ok(shared.buildShareUrl({ name: 'n'.repeat(200) }).length <
  shared.SHARE_BASE.length + 100, 'share url name clipped');

/* ---- guest-preload 注入 ---- */
const sent = [];
const listeners = {};
const fakeWindow = {
  navigator: { userAgent: 'TestUA', language: 'zh-CN', maxTouchPoints: 0 },
  screen: { width: 1512, height: 982 },
  devicePixelRatio: 2,
  dispatchEvent() {},
  CustomEvent: class { constructor(type, init) { this.type = type; this.detail = init && init.detail; } }
};
const sandbox = {
  window: fakeWindow,
  // 桥只在配置 sdock 源暴露（身份边界），沙箱模拟该源
  location: { protocol: 'sdock:', hostname: 'p-testprofile' },
  console, setTimeout, clearTimeout, TextEncoder, URL, Promise, Map, Set,
  require(name) {
    if (name === './stardock-api.js') return require('../stardock-api.js');
    if (name !== 'electron') throw new Error('unexpected require ' + name);
    return {
      ipcRenderer: {
        sendToHost(channel, payload) { sent.push({ channel, payload }); },
        on(channel, cb) { listeners[channel] = cb; }
      }
    };
  }
};
vm.createContext(sandbox);
vm.runInContext(
  fs.readFileSync(path.join(__dirname, '..', 'guest-preload.js'), 'utf8'), sandbox);

const sd = fakeWindow.StarDock;
ok(!!sd && sd.available === true && sd.platform === 'desktop' && sd.version === 2,
  'StarDock injected');
ok(!!fakeWindow.StarDockLAN, 'StarDockLAN still injected');
const caps = sd.capabilities();
ok(caps.haptics === false && caps.vibrate === false && caps.keepAwake === true &&
  caps.share === true && caps.openExternal === true && caps.device === true &&
  caps.notifications === true && caps.secureStore === true &&
  caps.widget === true && caps.nfc === false && caps.files === true &&
  caps.photos === true && caps.shortcut === true,
  'capabilities desktop v2 (widget small window host)');
ok(sd.haptics('success') === false, 'haptics no-op false');
ok(sd.vibrate([100, 50]) === false, 'vibrate no-op false');
const dev = sd.device();
ok(dev.platform === 'desktop' && dev.screen.width === 1512 &&
  dev.screen.devicePixelRatio === 2 && dev.touch === false, 'device snapshot');

(async () => {
  /* keepAwake 走通道并等回执 */
  const p1 = sd.keepAwake(true);
  await new Promise((r) => setImmediate(r));
  const req1 = sent[sent.length - 1];
  ok(req1.channel === 'stardock-capability' && req1.payload.action === 'keepAwake' &&
    req1.payload.payload.on === true, 'keepAwake request sent');
  listeners['stardock-capability'](null, { id: req1.payload.id, ok: true, result: true });
  ok(await p1 === true, 'keepAwake resolves host ok');

  /* openExternal 只放行 http/https，非法不发通道 */
  const before = sent.length;
  ok(await sd.openExternal('javascript:alert(1)') === false, 'openExternal rejects javascript:');
  ok(await sd.openExternal('file:///etc/passwd') === false, 'openExternal rejects file:');
  ok(sent.length === before, 'rejected openExternal sends nothing');
  const p2 = sd.openExternal('https://example.com/x');
  await new Promise((r) => setImmediate(r));
  const req2 = sent[sent.length - 1];
  ok(req2.payload.action === 'openExternal', 'openExternal https sent');
  listeners['stardock-capability'](null, { id: req2.payload.id, ok: false, result: false });
  ok(await p2 === false, 'openExternal host refusal propagates');

  /* share 校验 */
  ok(await sd.share({}) === false, 'share empty false');
  ok(await sd.share({ title: 't', url: 'ftp://x' }) === false, 'share rejects non-http url');
  const p3 = sd.share({ title: '标题', url: 'https://example.com' });
  await new Promise((r) => setImmediate(r));
  const req3 = sent[sent.length - 1];
  ok(req3.payload.action === 'share' && req3.payload.payload.title === '标题', 'share sent');
  listeners['stardock-capability'](null, { id: req3.payload.id, ok: true, result: true });
  ok(await p3 === true, 'share resolves true');

  /* ---- 静态接线检查 ---- */
  const main = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
  ok(main.includes('powerSaveBlocker') && main.includes("'capability:action'"),
    'main capability handler + powerSaveBlocker');
  ok(main.includes("u.hostname === 'import'") &&
    main.includes('guards.parseDeepLinkImport') &&
    main.includes('guards.downloadCapped'),
    'desktop deep link import?url handled (pins + streaming cap)');
  const preload = fs.readFileSync(path.join(__dirname, '..', 'preload.js'), 'utf8');
  ok(preload.includes("'capability:action'") && preload.includes("'clipboard:write'"),
    'preload whitelist');
  const sharePage = fs.readFileSync(
    path.join(__dirname, '..', '..', 'docs', 'share', 'index.html'), 'utf8');
  ok(!/\.innerHTML\s*=/.test(sharePage), 'share page never assigns innerHTML (XSS)');
  ok(sharePage.includes('textContent') && sharePage.includes('stardock://import?url='),
    'share page textContent + deep link');

  console.log('capability-test: ' + passed + ' passed, ' + failed + ' failed');
  process.exit(failed ? 1 : 0);
})();
