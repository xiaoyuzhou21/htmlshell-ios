#!/usr/bin/env python3
"""LAN multiplayer checks (no iOS SDK needed).

Static checks pin the protocol-v1 standard parameters and the
R-01…R-09 dialect-convergence contract (welcome shape, hello
validation, pairing-code rate limit, async write queue with 4MB
backpressure, heartbeat, message limits, reconnect/resume, manual
IP fallback). The JS bridge injected by main.m is additionally
extracted and executed under Node (when available) to verify the
window.StarDockLAN contract from test-vectors.json `jsapi` group:
state() shape, peers() shape, onMessage payload + unsubscribe,
detail.kind events, send/broadcast boolean + error events.
Run from the source root:
    python3 tools/check_lan.py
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


lan = (ROOT / 'HSLAN.m').read_text(encoding='utf-8')
header = (ROOT / 'HSLAN.h').read_text(encoding='utf-8')
main = (ROOT / 'main.m').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check(info['CFBundleShortVersionString'] == '3.9.5'
      and info['CFBundleVersion'] == '395', 'version 3.9.5 (395)')
check(info['CFBundleIdentifier'] == 'com.mystar.htmlshell',
      'Bundle ID unchanged (in-place upgrade keeps data)')
check('_stardock._tcp' in info.get('NSBonjourServices', []),
      'NSBonjourServices includes _stardock._tcp')
check('局域网联机' in info.get('NSLocalNetworkUsageDescription', ''),
      'local-network usage text mentions LAN multiplayer')

for needle, msg in [
    ('_stardock._tcp.', 'Bonjour type _stardock._tcp.'),
    ('StarDock-%@', 'instance name StarDock-<shortid>'),
    ('@"v": HSLANTXTData(@"1")', 'TXT v=1'),
    ('@"room":', 'TXT room'),
    ('@"host":', 'TXT host'),
    ('256 * 1024', '256KB per-line cap [framing.exactly-256kb-passes]'),
    ('arc4random_uniform(10000)', '4-digit pairing code'),
    ('@"hello"', 'hello packet'),
    ('@"welcome"', 'welcome packet'),
    ('@"reject"', 'reject packet'),
    ('bad_code', 'reject reason bad_code [handshake.bad-code]'),
    ('@"peers"', 'peers packet'),
    ('@"ping"', 'ping packet [relay.ping-pong]'),
    ('@"pong"', 'pong packet [relay.ping-pong]'),
    ('@"bye"', 'bye packet [relay.bye-updates-peers]'),
    ('@"from"', 'relay stamps from [relay.forged-from-overwritten]'),
    ('@"fromName"', 'relay stamps fromName'),
    ('searchForServicesOfType', 'Bonjour browsing'),
    ('resolveWithTimeout', 'service resolve before join'),
    ('HSLANStateChangedNotification', 'state change notification'),
    # Standard parameter table (R-03/R-09).
    ('kLANHelloTimeout = 5.0',
     'hello 5s absolute deadline [handshake.hello-timeout-absolute]'),
    ('kLANPingInterval = 10.0', 'ping every 10s'),
    ('kLANDeadAfter = 30.0', 'dead after 30s silence'),
    ('kLANMaxRoomMembers = 16',
     'room cap 16 including host [handshake.room-full]'),
    ('kLANMaxNameLength = 32',
     'names truncated to 32 [handshake.name-sanitized]'),
    ('kLANMsgRatePerSecond = 300.0',
     '300 msg/s per connection [relay.msg-rate-limit]'),
    ('kLANBadJSONLimit = 10',
     '10 consecutive bad-JSON lines disconnect [relay.bad-json-counted]'),
    ('kLANOversizeLimit = 3',
     '3 consecutive oversize lines disconnect [framing.one-byte-over]'),
    ('kLANMaxUnboundedLine = 512 * 1024',
     'unbounded line cut at 512KB [framing.unbounded-no-newline]'),
    # Pairing-code rate limit (R-02 / P0-3).
    ('kLANCodeMaxFailures = 5', 'code failures capped at 5'),
    ('kLANCodeCooldown = 30.0',
     'code cooldown 30s [handshake.code-rate-limit]'),
    ('HSLANConstantTimeEqual', 'constant-time code/token compare'),
    ('@"rate_limited"', 'rate_limited reject reason'),
    ('codeCooldownActiveForIP', 'per-source-IP cooldown tracking'),
    # Async write queue + backpressure (R-02 / P0-4).
    ('dispatch_queue_create(\n            "com.mystar.stardock.lan.write", '
     'DISPATCH_QUEUE_SERIAL)',
     'per-connection serial write queue exists'),
    ('kLANMaxWriteBacklog = 4 * 1024 * 1024',
     'write backlog cap 4MB [relay.slow-client-backpressure]'),
    ('enqueueDictionary', 'writes enqueue asynchronously'),
    ('closeAfterFlush', 'reject/bye flush before close'),
    # Heartbeat ts echo.
    ('@"ts": ts', 'ping carries ts'),
    ('pong[@"ts"] = packet[@"ts"]', 'pong echoes ts'),
    # Hello validation (R-03).
    ('[pid isEqualToString:self.selfID]',
     'hello.id == host id rejected [handshake.id-equals-host-rejected]'),
    ('rawID.length > 64', 'hello.id over 64 rejected'),
    ('@"bad_hello"', 'bad_hello reject reason'),
    ('@"bad_version"', 'bad_version reject reason [handshake.bad-version]'),
    ('@"room_full"', 'room_full reject reason'),
    # Reconnect / resume (R-05) and sync hook (R-06).
    ('@"resumeToken"', 'welcome carries resumeToken'),
    ('kLANSeatRetention = 90.0', 'resume seat retained 90s'),
    ('@"away": @YES', 'away seats marked in peers'),
    ('kLANReconnectWindow = 120.0', 'reconnect window 120s'),
    ('delays[] = {1, 2, 4, 8, 15}', 'reconnect backoff 1/2/4/8/15s'),
    ('kLANMaxQueuedSends = 100', 'reconnect send queue bounded at 100'),
    ('@"kind": @"sync"', 'sync hook event on member join'),
    ('@"peerJoined"', 'sync event carries peerJoined'),
    ('@"reason": @"host_left"', 'host bye carries reason'),
    ('@"reason": @"user_left"', 'peer bye carries reason'),
    # Manual IP fallback + local address (R-04).
    ('joinRoomAtHost:', 'manual IP join API'),
    ('HSLANIsPrivateIPv4', 'manual join restricted to LAN addresses'),
    ('localAddress', 'local address exposed for manual joins'),
    ('manualAddressField', 'panel manual IP:port input'),
    ('getifaddrs', 'local IP enumeration'),
]:
    check(needle in lan, f'HSLAN.m: {msg}')

check('sendDictionary' not in lan and 'Writes happen on main' not in lan,
      'HSLAN.m: no synchronous main-queue socket writes remain')

# Welcome must carry v/id/room/peers with host flags (P0-1 vector).
welcome = re.search(r'@"t": @"welcome".*?\}\];', lan, re.S)
check(bool(welcome)
      and '@"v": @1' in welcome.group(0)
      and '@"id": self.selfID' in welcome.group(0)
      and '@"room":' in welcome.group(0)
      and '@"peers": self.peers' in welcome.group(0)
      and '@"resumeToken":' in welcome.group(0),
      'HSLAN.m: welcome carries v=1/id/room/peers/resumeToken '
      '[handshake.welcome-must-carry-v]')
check('@"host": @YES' in lan and '@"host": @NO' in lan,
      'HSLAN.m: peers entries carry host flag [jsapi.peers-shape]')

# Canonical stateDictionary shape + legacy compatibility fields.
state_dict = re.search(r'- \(NSDictionary \*\)stateDictionary \{.*?\n\}',
                       lan, re.S)
check(bool(state_dict) and all(
    key in state_dict.group(0) for key in (
        '@"connected":', '@"role":', '@"room":', '@"selfId":',
        '@"peerCount":', '@"reconnecting":',
        '@"state":', '@"isHost":', '@"peers":')),
    'HSLAN.m: stateDictionary canonical shape + legacy fields '
    '[jsapi.state-shape]')
check('@"host"' in lan and '@"peer"' in lan and '@"none"' in lan,
      "HSLAN.m: role is host/peer/none")

for needle, msg in [
    ('window.StarDockLAN', 'JS bridge object injected'),
    ('available:true', 'StarDockLAN.available'),
    ('onMessage:function', 'StarDockLAN.onMessage'),
    ('peers:function', 'StarDockLAN.peers()'),
    ('state:function', 'StarDockLAN.state()'),
    ('broadcast:function', 'StarDockLAN.broadcast()'),
    ("CustomEvent('stardock-lan'", 'stardock-lan CustomEvent'),
    ("action:'lanSend'", 'lanSend via shellBridge'),
    ('"lanSend"', 'native lanSend handler'),
    ('"lanStateRequest"', 'native lanStateRequest handler'),
    ('presentLAN', 'LAN panel presentation'),
    ('lanPill', 'native LAN status pill'),
    ('HSLANViewController', 'settings entry pushes LAN panel'),
    ('pushLANEventToPage', 'native error/sync events pushed to page'),
    ('onEvent', 'manager onEvent wired in main.m'),
]:
    check(needle in main, f'main.m: {msg}')

for needle, msg in [
    ('joinRoomAtHost:', 'header declares manual join'),
    ('localAddress', 'header declares localAddress'),
    ('onEvent', 'header declares onEvent'),
    ('reconnecting', 'header declares reconnecting'),
]:
    check(needle in header, f'HSLAN.h: {msg}')

# --- JS bridge contract, executed for real under Node -------------
node = shutil.which('node')
segment_match = re.search(
    r'// LAN bridge: window\.StarDockLAN.*?// JS error reporting',
    main, re.S)
check(bool(segment_match), 'main.m: LAN bridge segment found')
if node and segment_match:
    literals = re.findall(r'^\s*"((?:\\.|[^"\\])*)"\s*$',
                          segment_match.group(0), re.M)
    bridge_js = ''.join(
        lit.replace('\\"', '"').replace('\\n', '\n').replace('\\\\', '\\')
        for lit in literals)
    harness = """
var __posts = [];
function post(m) { __posts.push(m); }
var __events = [];
globalThis.window = globalThis;
window.dispatchEvent = function (e) { __events.push(e); return true; };
function CustomEvent(type, opts) {
  this.type = type; this.detail = opts && opts.detail;
}
""" + bridge_js + """
var failures = 0;
function assert(cond, msg) {
  if (!cond) { failures++; console.log('JS FAIL ' + msg); }
  else console.log('JS OK   ' + msg);
}
function lanEvents() {
  return __events.filter(function (e) { return e.type === 'stardock-lan'; })
                 .map(function (e) { return e.detail; });
}
var LAN = window.StarDockLAN;
assert(LAN && LAN.available === true, 'available');
// jsapi.state-shape: initial state
var s0 = LAN.state();
assert(s0.connected === false && s0.role === 'none' &&
       s0.room === '' && s0.selfId === '' && s0.peerCount === 0 &&
       s0.reconnecting === false, 'initial state shape');
assert(Array.isArray(LAN.peers()) && LAN.peers().length === 0,
       'peers empty when not connected');
// jsapi.send-returns-bool-and-error-event: not connected
assert(LAN.send({x: 1}) === false, 'send not-connected returns false');
assert(LAN.broadcast({x: 1}) === false,
       'broadcast not-connected returns false');
var errs = lanEvents().filter(function (d) { return d.kind === 'error'; });
assert(errs.length >= 2 && errs[0].code === 'not_connected',
       'not_connected error event dispatched');
// enter a room as host
__events.length = 0;
LAN._setState({connected: true, role: 'host', room: 'Room',
  selfId: 'me', peerCount: 2, reconnecting: false, state: 'hosting',
  isHost: true, selfName: 'Me',
  peers: [{id: 'me', name: 'Me', host: true},
          {id: 'p2', name: 'Two', host: false}]});
var s1 = LAN.state();
assert(s1.connected === true && s1.role === 'host' &&
       s1.room === 'Room' && s1.selfId === 'me' && s1.peerCount === 2,
       'host state shape');
var kinds = lanEvents().map(function (d) { return d.kind; });
assert(kinds.indexOf('state') >= 0 && kinds.indexOf('peers') >= 0,
       'state + peers kind events [jsapi.event-kind]');
assert(__events.some(function (e) {
  return e.type === 'stardock-lan-state'; }),
  'legacy stardock-lan-state event preserved');
var peers = LAN.peers();
assert(peers.length === 2 && peers[0].host === true &&
       peers[1].id === 'p2' && peers[1].name === 'Two',
       'peers shape [jsapi.peers-shape]');
peers[0].name = 'mutated';
assert(LAN.peers()[0].name === 'Me', 'peers() returns copies');
// onMessage: only application messages, unsubscribe works
var received = [];
var off = LAN.onMessage(function (m) { received.push(m); });
assert(typeof off === 'function', 'onMessage returns unsubscribe');
__events.length = 0;
LAN._recv({data: {hi: 1}, from: 'p2', fromName: 'Two', to: 'me'});
assert(received.length === 1 && received[0].data.hi === 1 &&
       received[0].from === 'p2' && received[0].fromName === 'Two' &&
       received[0].to === 'me' && !('kind' in received[0]),
       'onMessage payload {data,from,fromName,to} '
       + '[jsapi.onmessage-only-app-messages]');
var msgEvent = lanEvents()[0];
assert(msgEvent.kind === 'message' && msgEvent.data.hi === 1 &&
       msgEvent.from === 'p2', 'message kind event with legacy fields');
off();
LAN._recv({data: 2, from: 'p2'});
assert(received.length === 1,
       'unsubscribe stops delivery [jsapi.onmessage-unsubscribe]');
// send/broadcast boolean + routing
__posts.length = 0;
assert(LAN.send({a: 1}) === true, 'send broadcast-form returns true');
assert(LAN.broadcast({a: 2}) === true, 'broadcast returns true');
assert(LAN.send({a: 3}, 'p2') === true, 'directed send returns true');
assert(__posts.length === 3 && __posts[0].to === null &&
       __posts[2].to === 'p2',
       'send(data) is broadcast, send(data,to) directed '
       + '[jsapi.send-to-omitted-is-broadcast]');
// oversize / unserializable
__events.length = 0;
assert(LAN.send('x'.repeat(300000)) === false,
       'oversize send returns false');
var circ = {}; circ.self = circ;
assert(LAN.send(circ) === false, 'circular send returns false');
assert(LAN.send(undefined) === false, 'undefined send returns false');
var codes = lanEvents().filter(function (d) { return d.kind === 'error'; })
                       .map(function (d) { return d.code; });
assert(codes[0] === 'message_too_large' &&
       codes.indexOf('invalid_data') >= 0,
       'oversize/invalid error events');
// exactly at the 256KB line cap passes, one byte over fails
var overhead = JSON.stringify({t: 'msg', data: ''}).length;
assert(LAN.send('y'.repeat(256 * 1024 - overhead)) === true,
       'exactly 256KB packet passes [framing.exactly-256kb-passes]');
assert(LAN.send('y'.repeat(256 * 1024 - overhead + 1)) === false,
       '256KB+1 packet rejected');
// native error/sync events pass through with kind
__events.length = 0;
LAN._event({kind: 'sync', peerJoined: {id: 'p3', name: 'Tre', host: false}});
LAN._event({kind: 'error', code: 'host_timeout'});
var passthrough = lanEvents().map(function (d) { return d.kind; });
assert(passthrough[0] === 'sync' && passthrough[1] === 'error',
       'sync/error events dispatched');
// reconnecting: state shape + bounded queue
LAN._setState({connected: false, role: 'peer', room: 'Room',
  selfId: 'me', peerCount: 2, reconnecting: true,
  state: 'reconnecting', isHost: false, peers: []});
var s2 = LAN.state();
assert(s2.connected === false && s2.role === 'peer' &&
       s2.reconnecting === true, 'reconnecting state shape');
var queuedOk = true;
for (var i = 0; i < 100; i++) queuedOk = LAN.send(i) && queuedOk;
assert(queuedOk, '100 sends queue during reconnect');
__events.length = 0;
assert(LAN.send('overflow') === false, '101st queued send rejected');
assert(lanEvents().some(function (d) {
  return d.kind === 'error' && d.code === 'queue_full'; }),
  'queue_full error event');
LAN._setState({connected: true, role: 'peer', room: 'Room',
  selfId: 'me', peerCount: 2, reconnecting: false,
  state: 'connected', isHost: false, peers: []});
assert(LAN.send('back') === true, 'send works after reconnect');
console.log(failures ? failures + ' JS FAILURE(S)' : 'ALL JS CHECKS OK');
process.exit(failures ? 1 : 0);
"""
    with tempfile.NamedTemporaryFile(
            'w', suffix='.js', delete=False, encoding='utf-8') as tmp:
        tmp.write(harness)
        tmp_path = tmp.name
    result = subprocess.run([node, tmp_path],
                            capture_output=True, text=True, timeout=30)
    for line in result.stdout.splitlines():
        print(('OK   ' if 'FAIL' not in line else 'FAIL ') + line)
    if result.stderr.strip():
        print(result.stderr.strip())
    check(result.returncode == 0,
          'JS bridge contract executed under Node')
else:
    print('SKIP JS bridge execution (node not available)')

print('\nALL LAN CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
