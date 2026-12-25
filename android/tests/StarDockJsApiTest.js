/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 *
 * Contract tests for the injected window.StarDock capability API
 * and polyfill additions (canShare / wakeLock / vibrate fallback).
 * The block is extracted from MainActivity.java's INJECTED_JS
 * string literals so the test runs the shipped script.
 *
 * Run: node tests/StarDockJsApiTest.js   (from android/)
 */
'use strict';
const fs = require('fs');
const path = require('path');

let passed = 0;
function check(cond, name) {
  if (!cond) throw new Error('FAIL: ' + name);
  passed++;
  console.log('ok - ' + name);
}

const src = fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/java/com/mystar/htmlshell/MainActivity.java'),
  'utf8');
const start = src.indexOf('if(!window.StarDock&&window.StarDockAPI)');
const endMark = 'navigator.wakeLock=';
const end = src.indexOf('}}catch(e){}"', src.indexOf(endMark, start));
if (start < 0 || end < 0) throw new Error('StarDock block not found');
const block = src.slice(src.lastIndexOf('"try{', start),
  end + '}}catch(e){}"'.length);
const literals = block.match(/"(?:[^"\\]|\\.)*"/g) || [];
const js = literals.map((lit) => JSON.parse(lit)).join('');
check(js.includes('createStarDock'), 'extracted StarDock v2 adapter');

// Mock page environment.
const calls = [];
const vm = require('vm');
const sandbox = {
  console, Promise, Blob, URLSearchParams,
  document: { title: 'T' },
  location: { href: 'https://app.htmlshell.local/index.html' },
  navigator: {},
};
sandbox.window = sandbox;
sandbox.setTimeout = setTimeout;
sandbox.clearTimeout = clearTimeout;
sandbox.URL = URL;
sandbox.addEventListener = () => {};
sandbox.removeEventListener = () => {};
sandbox.shellBridge = {
  appVersion: () => '1.9.0',
  haptics: (s) => { calls.push(['haptics', s]); return true; },
  vibrate: (csv) => { calls.push(['vibrate', csv]); return true; },
  keepAwake: (on) => { calls.push(['keepAwake', on]); return on; },
  deviceInfo: () => JSON.stringify({ platform: 'android', model: 'X' }),
  share: (t, x, u) => { calls.push(['share', t, x, u]); },
  openExternal: (u) => { calls.push(['openExternal', u]); return true; },
  sdCall: (action, payloadJson, id) => {
    calls.push(['sdCall', action, payloadJson]);
    const payload = JSON.parse(payloadJson);
    const result = action === 'authorize' ? true
      : action === 'notify' ? true
      : action === 'secureGet' ? 'v1' : false;
    setImmediate(() => sandbox.__sdReply(id, JSON.stringify(result)));
  },
};
// The injected script resolves the bridge via bridge().
vm.createContext(sandbox);
vm.runInContext(fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/assets/stardock-api.js'), 'utf8'), sandbox);
vm.runInContext('function bridge(){return window.shellBridge;}\n' + js,
  sandbox);
const navigator = sandbox.navigator;
const sd = sandbox.StarDock;
check(sd && sd.available === true, 'StarDock.available');
check(sd.version === 2, 'StarDock API version 2');
check(sd.platform === 'android', 'StarDock.platform');
check(sd.appVersion === '1.9.0', 'StarDock.appVersion from bridge');
check(typeof sd.capabilities === 'function'
  && sd.capabilities().haptics === true
  && sd.capabilities().vibrate === true
  && sd.capabilities().keepAwake === true
  && sd.capabilities().share === true
  && sd.capabilities().openExternal === true
  && sd.capabilities().device === true
  && sd.capabilities().notifications === true
  && sd.capabilities().secureStore === true
  && sd.capabilities().widget === true
  && sd.capabilities().backgroundSync === true,
  'capabilities() v2 list, widget AppWidget host');
check(sd.haptics('heavy') === true
  && calls.some((c) => c[0] === 'haptics' && c[1] === 'heavy'),
  'haptics forwards style');
check(sd.vibrate(200) === true
  && calls.some((c) => c[0] === 'vibrate' && c[1] === '200'),
  'vibrate number -> csv');
check(sd.vibrate([100, 50, 100]) === true
  && calls.some((c) => c[0] === 'vibrate' && c[1] === '100,50,100'),
  'vibrate pattern -> csv');
let keepAwakeOk = false;
sd.keepAwake(true).then((v) => { keepAwakeOk = v; });
check(sd.device().model === 'X', 'device parsed');
let openOk = false;
sd.openExternal('https://example.com').then((v) => { openOk = v; });
sd._setPermissions(['network', 'storage', 'notifications',
  'secureStore']);
check(sd.capabilities().camera === false,
  'capabilities reflect revoked/undeclared');
let notifyOk = false;
sd.notify({ title: 'hi' }).then((v) => { notifyOk = v; });
let shareResolved = false;
sd.share({ title: 'A', text: 'B', url: 'https://example.com' })
  .then(() => { shareResolved = true; });


// Polyfills.
check(typeof navigator.canShare === 'function'
  && navigator.canShare({ url: 'https://example.com' }) === true
  && navigator.canShare({}) === false, 'canShare polyfill');
check(typeof navigator.vibrate === 'function'
  && navigator.vibrate(50) === true, 'vibrate fallback polyfill');
check(navigator.wakeLock
  && typeof navigator.wakeLock.request === 'function',
  'wakeLock polyfill present');

new Promise((r) => setTimeout(r, 50)).then(() =>
  navigator.wakeLock.request('screen')).then((sentinel) => {
  check(sentinel.released === false, 'wakeLock sentinel active');
  return sentinel.release().then(() => {
    check(sentinel.released === true, 'wakeLock sentinel released');
    check(calls.some((c) => c[0] === 'keepAwake' && c[1] === false),
      'wakeLock release clears keepAwake');
    check(shareResolved, 'share promise resolved');
    check(calls.some((c) => c[0] === 'share' && c[1] === 'A'),
      'share forwards');
    check(keepAwakeOk === true, 'keepAwake promise true');
    check(openOk === true, 'openExternal promise true');
    check(notifyOk === true, 'notify via sdCall host bridge');
    check(calls.some((c) => c[0] === 'sdCall' && c[1] === 'authorize'),
      'authorize gate before sensitive call');
    console.log(passed + ' checks passed');
    process.exit(0);
  });
}).catch((e) => { console.error(e); process.exit(1); });
