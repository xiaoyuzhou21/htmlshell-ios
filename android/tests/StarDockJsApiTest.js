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
const start = src.indexOf('if(!window.StarDock)');
const endMark = 'navigator.wakeLock=';
const end = src.indexOf('}}catch(e){}"', src.indexOf(endMark, start));
if (start < 0 || end < 0) throw new Error('StarDock block not found');
const block = src.slice(src.lastIndexOf('"try{', start),
  end + '}}catch(e){}"'.length);
const literals = block.match(/"(?:[^"\\]|\\.)*"/g) || [];
const js = literals.map((lit) => JSON.parse(lit)).join('');
check(js.includes('window.StarDock={'), 'extracted StarDock script');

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
sandbox.shellBridge = {
  appVersion: () => '1.9.0',
  haptics: (s) => { calls.push(['haptics', s]); return true; },
  vibrate: (csv) => { calls.push(['vibrate', csv]); return true; },
  keepAwake: (on) => { calls.push(['keepAwake', on]); return on; },
  deviceInfo: () => JSON.stringify({ platform: 'android', model: 'X' }),
  share: (t, x, u) => { calls.push(['share', t, x, u]); },
  openExternal: (u) => { calls.push(['openExternal', u]); return true; },
};
// The injected script resolves the bridge via bridge().
vm.createContext(sandbox);
vm.runInContext('function bridge(){return window.shellBridge;}\n' + js,
  sandbox);
const navigator = sandbox.navigator;
const sd = sandbox.StarDock;
check(sd && sd.available === true, 'StarDock.available');
check(sd.version === '1.9.0', 'StarDock.version from bridge');
check(sd.platform === 'android', 'StarDock.platform');
check(sd.appVersion === '1.9.0', 'StarDock.appVersion from bridge');
check(typeof sd.capabilities === 'function'
  && sd.capabilities().haptics === true
  && sd.capabilities().vibrate === true
  && sd.capabilities().keepAwake === true
  && sd.capabilities().share === true
  && sd.capabilities().openExternal === true
  && sd.capabilities().device === true,
  'capabilities() aligns with capability-api.md v1 list');
check(sd.haptics('heavy') === true
  && calls.some((c) => c[0] === 'haptics' && c[1] === 'heavy'),
  'haptics forwards style');
check(sd.vibrate(200) === true
  && calls.some((c) => c[0] === 'vibrate' && c[1] === '200'),
  'vibrate number -> csv');
check(sd.vibrate([100, 50, 100]) === true
  && calls.some((c) => c[0] === 'vibrate' && c[1] === '100,50,100'),
  'vibrate pattern -> csv');
check(sd.keepAwake(true) === true, 'keepAwake on');
check(sd.device().model === 'X', 'device parsed');
check(sd.openExternal('https://example.com') === true,
  'openExternal forwards');
let shareResolved = false;
sd.share({ title: 'A', text: 'B', url: 'https://example.com' })
  .then(() => { shareResolved = true; });
check(calls.some((c) => c[0] === 'share' && c[1] === 'A'),
  'share forwards');

// Polyfills.
check(typeof navigator.canShare === 'function'
  && navigator.canShare({ url: 'https://example.com' }) === true
  && navigator.canShare({}) === false, 'canShare polyfill');
check(typeof navigator.vibrate === 'function'
  && navigator.vibrate(50) === true, 'vibrate fallback polyfill');
check(navigator.wakeLock
  && typeof navigator.wakeLock.request === 'function',
  'wakeLock polyfill present');

navigator.wakeLock.request('screen').then((sentinel) => {
  check(sentinel.released === false, 'wakeLock sentinel active');
  return sentinel.release().then(() => {
    check(sentinel.released === true, 'wakeLock sentinel released');
    check(calls.some((c) => c[0] === 'keepAwake' && c[1] === false),
      'wakeLock release clears keepAwake');
    check(shareResolved, 'share promise resolved');
    console.log(passed + ' checks passed');
  });
}).catch((e) => { console.error(e); process.exit(1); });
