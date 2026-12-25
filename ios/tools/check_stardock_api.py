#!/usr/bin/env python3
"""v3.12 share-card + window.StarDock capability API checks.

Static checks pin the API shape, native rate limits, keepAwake
reset points, share-card poster/QR/link rules and catalog/profile
entry points. The injected JS segment is extracted and executed
under Node (when available) to verify the window.StarDock contract.
Run from the source root:
    python3 tools/check_stardock_api.py
"""
import plistlib
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


main = (ROOT / 'main.m').read_text(encoding='utf-8')
catalog = (ROOT / 'www/catalog.html').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))
check(info['CFBundleShortVersionString'] == '3.14.0',
      'version 3.14.0')

for needle, msg in [
    ('window.StarDock={available:true', 'StarDock injected'),
    ("platform:'ios'", "platform 'ios'"),
    ('__SD_VERSION__', 'version placeholder filled native-side'),
    ('__SD_MODEL__', 'model-class placeholder filled native-side'),
    ('haptics:function', 'haptics()'),
    ('vibrate:function', 'vibrate()'),
    ('keepAwake:function', 'keepAwake()'),
    ('device:function', 'device()'),
    ('share:function', 'share()'),
    ('openExternal:function', 'openExternal()'),
    ('window.StarDockLAN={available:true', 'StarDockLAN coexists'),
    ('sdHaptics', 'native sdHaptics handler'),
    ('now - _sdLastHaptic < 0.06', 'haptics 60ms rate floor'),
    ('segments.count > 21', 'vibrate segment cap'),
    ('offset > 3.0', 'vibrate total cap 3s'),
    ('_sdVibrateGeneration', 'vibrate cancellable generation'),
    ('resetStarDockPageState', 'keepAwake reset helper'),
    ('boolForKey:kKeepAwake] ||', 'idle timer = setting OR page'),
    ('sdOpenExternal', 'native sdOpenExternal handler'),
    ('CIQRCodeGenerator', 'QR via CoreImage CIQRCodeGenerator'),
    ('HSShareCardImage', 'share-card poster renderer'),
    ('xiaoyuzhou21.github.io/htmlshell-ios/share/',
     'share landing URL'),
    ('?id=%@", kHSSharePageURL, cleanID', 'catalog card carries catalog id'),
    ('presentShareCardForProfile', 'profile share-card entry'),
    ('share-card', 'catalog share-card route'),
    ('exportProfile:p fromViewController:self',
     'existing share-packaging entry untouched'),
]:
    check(needle in main, msg)

check(main.count('[self resetStarDockPageState]') >= 3,
      'keepAwake reset on background/rebuild/exit')
check('stardock://share-card?' in catalog and "id=\"card\"" in catalog,
      'catalog detail has share-card button')
# External deep links must not mint share cards.
check('Share cards are generated in-app only' in main,
      'external share-card deep link rejected')

# --- JS contract, executed for real under Node --------------------
node = shutil.which('node')
segment = re.search(
    r'// v3\.12 capability API.*?// JS error reporting', main, re.S)
check(bool(segment), 'main.m: StarDock JS segment found')
if node and segment:
    literals = re.findall(r'^\s*"((?:\\.|[^"\\])*)"\s*$',
                          segment.group(0), re.M)
    bridge_js = ''.join(
        lit.replace('\\"', '"').replace('\\n', '\n')
           .replace('\\\\', '\\') for lit in literals)
    bridge_js = (bridge_js.replace('__SD_VERSION__', '3.14.0')
                          .replace('__SD_MODEL__', 'iPhone')
                          .replace('__SD_OS__', '18.0'))
    harness = """
var __posts = [];
function post(m) { __posts.push(m); }
globalThis.window = globalThis;
window.screen = {width: 402, height: 874};
window.devicePixelRatio = 3;
window.__stardockScreen = {safeTop: 59, safeBottom: 34,
                           safeLeft: 0, safeRight: 0};
window.matchMedia = function () { return {matches: true}; };
window.addEventListener = function () {};
Object.defineProperty(globalThis, 'navigator',
  {value: {language: 'zh-CN'}, configurable: true});
globalThis.document = {title: 'T', documentElement: {}};
globalThis.location = {href: 'app://p-x/index.html'};
globalThis.getComputedStyle = function () {
  return {getPropertyValue: function () { return '0px'; }};
};
""" + bridge_js + """
var failures = 0;
function assert(cond, msg) {
  if (!cond) { failures++; console.log('JS FAIL ' + msg); }
  else console.log('JS OK   ' + msg);
}
var SD = window.StarDock;
assert(SD && SD.available === true && SD.platform === 'ios' &&
       SD.version === 1 && SD.appVersion === '3.14.0' &&
       SD.capabilities().haptics === true &&
       SD.capabilities().device === true, 'available/platform/version/caps');
assert(SD.haptics('heavy') === true &&
       __posts[__posts.length-1].action === 'sdHaptics' &&
       __posts[__posts.length-1].style === 'heavy', 'haptics posts');
assert(SD.vibrate([100, 50, 100]) === true &&
       SD.vibrate('x') === false && SD.vibrate([1, 'x']) === false,
       'vibrate validates pattern');
var ka = SD.keepAwake(true);
assert(ka && typeof ka.then === 'function' &&
       __posts[__posts.length-1].on === true, 'keepAwake posts promise');
window.__sdDone(__posts[__posts.length-1].id, true);
var d = SD.device();
assert(d.platform === 'ios' && d.model === 'iPhone' &&
       d.screen.width === 402 && d.screen.scale === 3 &&
       d.safeArea.top === 59 && d.safeArea.bottom === 34 &&
       d.locale === 'zh-CN' && d.dark === true, 'device shape');
var p = SD.share({title: 'A', text: 'B', url: 'https://e.x/'});
assert(p && typeof p.then === 'function' &&
       __posts[__posts.length-1].action === 'sdShare', 'share posts');
var oe = SD.openExternal('https://example.com/');
assert(oe && typeof oe.then === 'function' &&
       __posts[__posts.length-1].action === 'sdOpenExternal',
       'openExternal posts promise');
SD.openExternal('javascript:alert(1)').then(function (v) {
  assert(v === false, 'openExternal rejects javascript:');
});
SD.openExternal('stardock://join').then(function (v) {
  assert(v === false, 'openExternal rejects custom scheme');
  process.exit(failures ? 1 : 0);
});
"""
    with tempfile.NamedTemporaryFile(
            'w', suffix='.js', delete=False) as f:
        f.write(harness)
        tmp_path = f.name
    result = subprocess.run([node, tmp_path],
                            capture_output=True, text=True, timeout=30)
    print(result.stdout, end='')
    if result.stderr:
        print(result.stderr, end='')
    check(result.returncode == 0,
          'JS StarDock contract executed under Node')
else:
    print('SKIP JS execution (node not available)')

print('\nALL STARDOCK-API CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
