// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* identity-boundary-test.js — 桌面/PWA 身份边界（安全审计第一批）：
 * 桥绑定 profile+origin+frame、远程默认无桥、session 权限闸
 * 认 requestingUrl/securityOrigin、sdock 跨配置不可读、CORS
 * 不通配、LAN 绑房间应用、discoverLAN 不泄配对码/邀请/secret、
 * 主窗口导航守卫、profileId 128bit、PWA 内容哈希身份与
 * postMessage 来源/token、新增权限不自动授予。 */
const fs = require('fs');
const os = require('os');
const path = require('path');
const identity = require('../identity-core.js');
const guards = require('../guards.js');
const siteProtocol = require('../site-protocol.js');
const pwaIdentity = require('../../docs/pwa/identity-core.js');

let passed = 0, failed = 0;
function ok(cond, name) {
  if (cond) { passed++; } else { failed++; console.error('FAIL:', name); }
}

const A = 'a'.repeat(32);
const B = 'b'.repeat(32);

/* ---- 桥绑定 profile+origin+frame ---- */
ok(identity.guestBridgeAllowed(
  { url: 'sdock://p-' + A + '/index.html', profileId: A, isMainFrame: true }),
  'own sdock main frame bridge allowed');
ok(!identity.guestBridgeAllowed(
  { url: 'https://evil.example/', profileId: A, isMainFrame: true }),
  'remote https bridge denied');
ok(!identity.guestBridgeAllowed(
  { url: 'sdock://p-' + B + '/index.html', profileId: A, isMainFrame: true }),
  'other profile origin bridge denied');
ok(!identity.guestBridgeAllowed(
  { url: 'sdock://p-' + A + '/index.html', profileId: A, isMainFrame: false }),
  'subframe bridge denied');
ok(!identity.guestBridgeAllowed(
  { url: 'file:///etc/passwd', profileId: A, isMainFrame: true }),
  'file bridge denied');
ok(!identity.isProfileOriginUrl('sdock://p-' + A + '.evil.example/', A),
  'subdomain spoof denied');
ok(!identity.isProfileOriginUrl('sdock://user@p-' + A + '/', A),
  'userinfo spoof denied');
ok(identity.guestNavigationAllowed('https://example.com/', A),
  'remote navigation viewable (no bridge)');
ok(!identity.guestNavigationAllowed('sdock://p-' + B + '/', A),
  'navigation to other profile denied');
ok(!identity.guestNavigationAllowed('file:///tmp/x.html', A),
  'file navigation denied');
ok(!identity.guestNavigationAllowed('data:text/html,hi', A),
  'data navigation denied');

/* ---- sdock 跨配置读取 ---- */
ok(identity.sdockRequestAllowed(
  'persist:stardock-' + A, 'sdock://p-' + A + '/index.html'),
  'own partition reads own site');
ok(!identity.sdockRequestAllowed(
  'persist:stardock-' + A, 'sdock://p-' + B + '/index.html'),
  'cross-profile sdock read denied');
ok(!identity.sdockRequestAllowed(
  'persist:other', 'sdock://p-' + A + '/index.html'),
  'foreign partition denied');

/* ---- session 权限闸认 requestingUrl / securityOrigin ---- */
const full = { id: A, permissions: guards.KNOWN_PERMISSIONS.slice() };
ok(guards.electronPermissionAllowed(full, 'media',
  { mediaTypes: ['video'], requestingUrl: 'sdock://p-' + A + '/index.html' }),
  'own origin camera allowed');
ok(!guards.electronPermissionAllowed(full, 'media',
  { mediaTypes: ['video'], requestingUrl: 'https://evil.example/' }),
  'remote requestingUrl camera denied despite declaration');
ok(!guards.electronPermissionAllowed(full, 'geolocation',
  { requestingUrl: 'sdock://p-' + B + '/index.html' }),
  'other profile requestingUrl denied');
ok(!guards.electronPermissionAllowed(full, 'notifications', {}),
  'missing requester identity denied');
ok(guards.electronPermissionAllowed(full, 'clipboard-read',
  { securityOrigin: 'sdock://p-' + A }),
  'check handler securityOrigin own allowed');
ok(!guards.electronPermissionAllowed(full, 'clipboard-read',
  { securityOrigin: 'https://evil.example' }),
  'check handler securityOrigin remote denied');
ok(!guards.electronPermissionAllowed(full, 'fullscreen',
  { requestingUrl: 'https://evil.example/' }),
  'remote fullscreen baseline not inherited');

/* ---- CORS 收紧 ---- */
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sdock-cors-'));
try {
  fs.writeFileSync(path.join(tmp, 'index.html'), '<h1>hi</h1>');
  const own = siteProtocol.serveSiteFile(tmp, 'index.html', '/index.html',
    { origin: 'sdock://p-' + A }, { allowedOrigin: 'sdock://p-' + A });
  ok(own.headers['Access-Control-Allow-Origin'] === 'sdock://p-' + A,
    'CORS echoes own origin only');
  const cross = siteProtocol.serveSiteFile(tmp, 'index.html', '/index.html',
    { origin: 'sdock://p-' + B }, { allowedOrigin: 'sdock://p-' + A });
  ok(!('Access-Control-Allow-Origin' in cross.headers),
    'CORS withheld from other profile origin');
  const remote = siteProtocol.serveSiteFile(tmp, 'index.html', '/index.html',
    { origin: 'https://evil.example' }, { allowedOrigin: 'sdock://p-' + A });
  ok(!('Access-Control-Allow-Origin' in remote.headers),
    'CORS withheld from remote origin');
  const none = siteProtocol.serveSiteFile(tmp, 'index.html', '/index.html',
    { origin: 'https://evil.example' });
  ok(!('Access-Control-Allow-Origin' in none.headers),
    'CORS withheld when no allowedOrigin given');
} finally { fs.rmSync(tmp, { recursive: true, force: true }); }

/* ---- LAN 绑房间应用 + discoverLAN 净化 ---- */
ok(identity.lanBoundAllows(null, A), 'unbound room claimable');
ok(identity.lanBoundAllows(A, A), 'bound app allowed');
ok(!identity.lanBoundAllows(A, B), 'other lan app denied');
const snap = identity.sanitizeLanSnapshotForGuest({
  state: { connected: true, role: 'host', room: 'r', peerCount: 2,
    encMode: 'qr', encVerified: true, selfId: 'dev-1' },
  peers: [{ id: 'p1', name: 'n', role: 'player', address: '192.168.1.9', port: 9 }],
  code: '1234', qrSvg: '<svg/>', inviteLink: 'stardock://join?s=secret',
  secret: 'shh'
});
const snapJson = JSON.stringify(snap);
ok(!snapJson.includes('1234') && !snapJson.includes('secret') &&
   !snapJson.includes('192.168') && !snapJson.includes('svg') &&
   !snapJson.includes('dev-1'),
  'discoverLAN snapshot leaks no code/invite/secret/address');
ok(snap.state.connected && snap.peers[0].id === 'p1',
  'discoverLAN snapshot keeps state/peers summary');

/* ---- PWA 身份 ---- */
ok(pwaIdentity.appKeyForHash('a'.repeat(64)) ===
   'app:sha256:' + 'a'.repeat(64), 'pwa app key from content hash');
ok(pwaIdentity.appKeyForHash('com.evil.app') === null,
  'manifest.id is not an identity key');
const granted0 = pwaIdentity.initialGranted(
  ['network', 'storage', 'camera', 'lan'], ['network', 'storage']);
ok(granted0.network && granted0.storage &&
   !granted0.camera && !granted0.lan,
  'first-seen sensitive permissions not auto-granted');
const merged = pwaIdentity.mergeDeclaredGrants(
  ['network', 'camera'], ['network', 'camera', 'microphone'],
  { network: true, camera: true }, { camera: 'once' },
  { microphone: 'once' });
ok(merged.granted.camera === true && merged.granted.microphone === false &&
   merged.added.includes('microphone'),
  'added permission not auto-granted, kept grant preserved');
ok(pwaIdentity.isTrustedMessage(
  { origin: 'null', token: 't'.repeat(48), expectedToken: 't'.repeat(48) }),
  'pwa trusted message: opaque origin + token');
ok(!pwaIdentity.isTrustedMessage(
  { origin: 'https://evil.example', token: 't'.repeat(48),
    expectedToken: 't'.repeat(48) }),
  'pwa message from web origin rejected');
ok(!pwaIdentity.isTrustedMessage(
  { origin: 'null', token: 'x'.repeat(48), expectedToken: 't'.repeat(48) }),
  'pwa message with wrong token rejected');

/* ---- 静态接线 ---- */
const main = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
const renderer = fs.readFileSync(
  path.join(__dirname, '..', 'renderer', 'app.js'), 'utf8');
const preload = fs.readFileSync(
  path.join(__dirname, '..', 'guest-preload.js'), 'utf8');
const pwa = fs.readFileSync(
  path.join(__dirname, '..', '..', 'docs', 'pwa', 'index.html'), 'utf8');
for (const [src, needle, name] of [
  [main, 'guestBridgeVerified', 'main verifies guest binding'],
  [main, 'ensureTierApproval', 'tier decided in main process'],
  [main, 'identity.sdockRequestAllowed(partition, request.url)',
    'sdock partition check'],
  [main, 'crypto.randomBytes(16)', 'profile id 128-bit'],
  [main, "win.webContents.on('will-navigate'", 'main window nav guard'],
  [main, 'setWindowOpenHandler', 'window open guard'],
  [main, 'event.senderFrame', 'IPC sender frame check'],
  [main, 'sanitizeLanSnapshotForGuest', 'discoverLAN sanitized'],
  [main, 'lanBoundProfileId', 'LAN room app binding'],
  [renderer, 'paneOnProfileOrigin', 'renderer checks guest origin'],
  [renderer, 'guestContentsId', 'renderer passes guest id'],
  [renderer, 'lanBoundTo', 'LAN delivered only to bound app'],
  [preload, 'BRIDGE_ALLOWED', 'guest preload origin-gated bridge'],
  [pwa, 'appKeyFor(html,manifest)', 'pwa identity from content hash'],
  [pwa, 'isTrustedMessage', 'pwa message source/token check'],
  [pwa, 'e.source!==frame.contentWindow', 'pwa source window check'],
]) {
  ok(src.includes(needle), 'wiring: ' + name);
}
ok(!main.includes("return done(snap || { state: null, peers: [] })"),
  'discoverLAN no longer returns raw snapshot');
ok(!pwa.includes("currentAppKey=(manifest&&manifest.id)"),
  'pwa identity no longer manifest.id');
ok(!pwa.includes('StarDockPermissions'),
  'pwa permission API unified to permission-core');

console.log('identity-boundary-test: ' + passed + ' passed, ' +
  failed + ' failed');
process.exit(failed ? 1 : 0);
