// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* stardock-api-v2-test.js — API v2 共享层 + 权限核心（api/ 单一真源）
 * 与四端副本哈希一致性。Run: node test/stardock-api-v2-test.js */
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const core = require('../../api/permission-core.js');
const api = require('../../api/stardock-api.js');

let passed = 0, failed = 0;
function ok(cond, name) {
  if (cond) passed++;
  else { failed++; console.error('FAIL:', name); }
}

/* ---- 权限核心 ---- */
const legacy = { permissions: ['network', 'storage', 'camera'] };
ok(core.effective(legacy).join() === 'network,storage,camera',
  'legacy declared migrates granted=all');
ok(core.tierOf(legacy, 'camera') === 'always', 'legacy tier always');
const prof = {
  declared: ['network', 'storage', 'camera', 'location'],
  granted: { camera: false },
  tiers: core.defaultTiersFor(['network', 'storage', 'camera', 'location'])
};
ok(core.effective(prof).join() === 'network,storage,location',
  'effective = declared ∩ granted');
ok(core.decide(prof, 'camera', new Set()) === 'deny', 'revoked denies');
ok(core.decide(prof, 'location', new Set()) === 'prompt',
  'once tier prompts every time');
ok(core.decide(prof, 'location', new Set(['location'])) === 'prompt',
  'once ignores session approval');
const sess = { declared: ['clipboard'], granted: {},
  tiers: { clipboard: 'session' } };
ok(core.decide(sess, 'clipboard', new Set()) === 'prompt',
  'session first prompts');
ok(core.decide(sess, 'clipboard', new Set(['clipboard'])) === 'allow',
  'session approved allows');
ok(core.effective({}).length === 0 && core.effective({ undeclared: true }).join() === 'network,storage',
  'undeclared baseline only');
ok(core.effective({ declared: [] }).length === 0,
  'declared empty means nothing');

ok(core.normalizeAllowlist(['API.Example.com', '*.cdn.example.com',
  'bad host!', 'localhost', 'a..b.com']).join() ===
  'api.example.com,*.cdn.example.com', 'allowlist normalize');
ok(core.hostMatchesAllowlist('x.cdn.example.com',
  ['*.cdn.example.com']), 'wildcard one level');
ok(!core.hostMatchesAllowlist('a.b.cdn.example.com',
  ['*.cdn.example.com']), 'wildcard not two levels');
ok(!core.hostMatchesAllowlist('cdn.example.com',
  ['*.cdn.example.com']), 'wildcard not apex');
const netProf = { declared: ['network'],
  networkAllowlist: ['api.example.com'] };
ok(core.networkAllowed(netProf, 'https://api.example.com/x'),
  'allowlisted host');
ok(!core.networkAllowed(netProf, 'https://evil.example.com/x'),
  'non-allowlisted blocked');
ok(core.networkAllowed(netProf, 'https://evil.example.com/x',
  ['evil.example.com']), 'user allowlist separate');
ok(core.networkAllowed({ declared: ['network'] },
  'https://anything.example.org/'), 'no allowlist = any host');
ok(!core.networkAllowed({ declared: [] },
  'https://api.example.com/'), 'no network perm blocked');

const diff = core.diffPermissions(['network', 'camera'],
  ['network', 'location'], null, ['api.example.com']);
ok(diff.added.join() === 'location' && diff.removed.join() === 'camera' &&
   diff.addedSensitive.join() === 'location' &&
   diff.allowlistChange === 'tightened', 'diff added/removed/tightened');
ok(core.diffPermissions(['network'], ['network'],
  ['api.example.com'], null).allowlistChange === 'loosened',
  'diff loosened');

let log = [];
log = core.appendLog(log, { type: 'use', perm: 'location',
  result: 'allow', detail: 'coords 31.2,121.5 SECRET' }, 1000000);
ok(log.length === 1 && !JSON.stringify(log).includes('31.2'),
  'log detail sanitized, no content');
log = core.appendLog(log, { type: 'bogus' }, 1000000);
ok(log.length === 1, 'log rejects unknown type');
const old = core.pruneLog([{ t: 1, type: 'grant', perm: 'camera' }],
  1 + core.LOG_RETENTION_MS + 1);
ok(old.length === 0, 'log 90d retention');
let big = [];
for (let i = 0; i < core.LOG_MAX_ENTRIES + 50; i++) {
  big = core.appendLog(big, { type: 'use', perm: 'camera' }, 2000000 + i);
}
ok(big.length === core.LOG_MAX_ENTRIES, 'log capped');

ok(core.revoke(prof, 'app').location === false, 'revoke app');
ok(core.revoke(prof, 'sensitive').network === true &&
   core.revoke(prof, 'sensitive').location === false,
  'revoke sensitive keeps baseline');
ok(core.restoreGranted(prof).camera === true, 'restore to declared');
ok(core.normalizeReasons({ camera: ' 扫码 ', bogus: 'x' }).camera === '扫码',
  'permissionReasons normalize');

/* ---- API v2 共享层 ---- */
function fakeEnv(extra) {
  return Object.assign({
    navigator: { userAgent: 'UA', language: 'zh-CN', maxTouchPoints: 0 },
    screen: { width: 400, height: 800 }, devicePixelRatio: 2,
    addEventListener() {}, removeEventListener() {}
  }, extra || {});
}
(async () => {
  /* PWA 形态：无宿主、无权限集，Web 探测决定能力 */
  const pwa = api.createStarDock({ platform: 'pwa', env: fakeEnv() });
  ok(pwa.version === 2 && pwa.available === true, 'v2 version');
  const caps = pwa.capabilities();
  ok(Object.keys(caps).length === api.CAPABILITIES.length &&
     caps.haptics === false && caps.widget === false &&
     caps.shortcut === false && caps.bluetooth === false &&
     caps.nfc === false && caps.device === true,
    'pwa honest downgrade');
  ok(await pwa.notify({ title: 'x' }) === false, 'notify unsupported false');
  ok(await pwa.updateWidget({ title: 'x' }) === false, 'widget false');
  ok(await pwa.openExternal('javascript:alert(1)') === false,
    'openExternal scheme gate');
  ok(pwa.haptics('success') === false, 'haptics no host false');

  /* 宿主形态：权限闸 + authorize + 宿主拒绝不回退 Web */
  const calls = [];
  let authResult = true;
  const host = api.createStarDock({
    platform: 'android', appVersion: '9.9',
    permissions: ['network', 'storage', 'notifications', 'secureStore'],
    hostCaps: { notifications: true, secureStore: true, share: true },
    env: fakeEnv({ Notification: { permission: 'granted' } }),
    authorize: async (perm) => { calls.push(['auth', perm]); return authResult; },
    call: async (action, payload) => {
      calls.push([action, payload]);
      if (action === 'notify') return false; // 宿主拒绝
      if (action === 'secureGet') return 's3cret';
      return true;
    }
  });
  const hc = host.capabilities();
  ok(hc.notifications === true && hc.camera === false &&
     hc.location === false && hc.secureStore === true,
    'capabilities reflect permissions');
  ok(await host.notify({ title: 'hi' }) === false &&
     calls.some((c) => c[0] === 'auth' && c[1] === 'notifications'),
    'host refusal not bypassed by web fallback');
  ok(await host.secureStore.get('k') === 's3cret', 'secureStore host');
  ok(await host.getLocation() === false, 'undeclared location false');
  authResult = false;
  ok(await host.secureStore.get('k') === false,
    'authorize deny blocks call');
  host._setPermissions(['network', 'storage']);
  ok(host.capabilities().notifications === false,
    'revoke reflected in capabilities');
  const state = await host.permissionState();
  ok(state.notifications === 'denied' && state.storage === 'granted',
    'permissionState from effective set');

  /* Web 回退：定位/剪贴板/分享 */
  const web = api.createStarDock({
    platform: 'pwa', permissions: null,
    env: fakeEnv({
      navigator: {
        userAgent: 'UA', language: 'en', maxTouchPoints: 1,
        geolocation: { getCurrentPosition: (okCb) => okCb({
          coords: { latitude: 1, longitude: 2, accuracy: 3 },
          timestamp: 42 }) },
        clipboard: { writeText: async () => {} },
        share: async () => {}
      }
    })
  });
  const loc = await web.getLocation();
  ok(loc.latitude === 1 && loc.timestamp === 42, 'web location shape');
  ok(await web.clipboard.writeText('x') === true, 'web clipboard');
  ok(await web.share({ title: 't', url: 'https://example.com' }) === true,
    'web share');
  ok(await web.share({ url: 'ftp://x' }) === false, 'share scheme gate');


  /* 小组件/后台同步宿主形态：payload 归一化与校验 */
  const sdCalls = [];
  const listeners = {};
  const sdHost = api.createStarDock({
    platform: 'android', appVersion: '9.9',
    permissions: ['network', 'storage', 'backgroundSync'],
    hostCaps: { widget: true, shortcut: true, backgroundSync: true },
    env: fakeEnv({
      addEventListener(name, fn) { listeners[name] = fn; },
      removeEventListener(name) { delete listeners[name]; }
    }),
    authorize: async () => true,
    call: async (action, payload) => {
      sdCalls.push([action, payload]);
      if (action === 'backgroundSyncList') return [{ tag: 'a' }];
      if (action === 'backgroundSyncPending') {
        return [{ tag: 'a', firedAt: 1, source: 'test' }];
      }
      return true;
    }
  });
  ok(sdHost.capabilities().widget === true &&
     sdHost.capabilities().backgroundSync === true,
    'widget/backgroundSync host caps');
  ok(await sdHost.updateWidget({ title: 'T', text: 'x',
       url: 'https://example.com', pin: true }) === true &&
     sdCalls.some((c) => c[0] === 'updateWidget' && c[1].pin === true &&
       c[1].url === 'https://example.com'),
    'updateWidget payload');
  ok(await sdHost.updateWidget({}) === false, 'updateWidget empty false');
  ok(await sdHost.updateWidget({ title: 'T', url: 'ftp://x' }) === false,
    'updateWidget url scheme gate');
  ok(await sdHost.backgroundSync.register('my tag!',
       { minIntervalMinutes: 5, url: 'https://api.example.com/sync' })
       === true &&
     sdCalls.some((c) => c[0] === 'backgroundSyncRegister' &&
       c[1].tag === 'my-tag-' && c[1].minIntervalMinutes === 15 &&
       c[1].requiresNetwork === true),
    'backgroundSync register opts clamped');
  ok(await sdHost.backgroundSync.register({ tag: 'b',
       minIntervalMinutes: 99999, requiresCharging: true }) === true &&
     sdCalls.some((c) => c[0] === 'backgroundSyncRegister' &&
       c[1].tag === 'b' && c[1].minIntervalMinutes === 1440 &&
       c[1].requiresCharging === true),
    'backgroundSync register object form');
  ok(await sdHost.backgroundSync.register('c',
       { url: 'http://api.example.com/' }) === false,
    'backgroundSync url https only');
  ok(await sdHost.backgroundSync.unregister('a') === true &&
     sdCalls.some((c) => c[0] === 'backgroundSyncUnregister'),
    'backgroundSync unregister');
  const listed = await sdHost.backgroundSync.list();
  ok(Array.isArray(listed) && listed[0].tag === 'a',
    'backgroundSync list');
  const syncEvents = [];
  const offSync = sdHost.backgroundSync.onSync(
    (d) => syncEvents.push(d));
  await new Promise((r) => setImmediate(r));
  ok(syncEvents.length === 1 && syncEvents[0].tag === 'a',
    'onSync pulls pending');
  listeners['stardock-sync']({ detail: { tag: 'live' } });
  ok(syncEvents.length === 2 && syncEvents[1].tag === 'live',
    'onSync live event');
  offSync();
  ok(!listeners['stardock-sync'], 'onSync unsubscribe');

  /* 四端副本与真源哈希一致（sync-stardock-api.py 维护） */
  const root = path.join(__dirname, '..', '..');
  const hash = (p) => crypto.createHash('sha256')
    .update(fs.readFileSync(p)).digest('hex');
  for (const name of ['stardock-api.js', 'permission-core.js']) {
    const src = hash(path.join(root, 'api', name));
    for (const copy of [
      path.join(root, 'desktop', name),
      path.join(root, 'docs', 'pwa', name),
      path.join(root, 'android', 'app', 'src', 'main', 'assets', name),
      path.join(root, 'ios', 'www', name)
    ]) {
      ok(fs.existsSync(copy) && hash(copy) === src,
        'copy in sync: ' + path.relative(root, copy));
    }
  }

  console.log('stardock-api-v2-test: ' + passed + ' passed, ' +
    failed + ' failed');
  process.exit(failed ? 1 : 0);
})();
