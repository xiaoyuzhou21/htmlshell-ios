/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 *
 * Contract tests for the injected window.StarDockLAN dialect
 * (standard shape shared with iOS/desktop). The LAN block is
 * extracted from MainActivity.java's INJECTED_JS string literals
 * so the test always runs the shipped script, never a copy.
 *
 * Run: node tests/LanJsApiTest.js   (from android/)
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

// Extract the LAN block string literals from MainActivity.java.
const src = fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/java/com/mystar/htmlshell/MainActivity.java'),
  'utf8');
const start = src.indexOf('var lanCbs=window.__sdLanCbs');
const endMark = '"};}}catch(e){}"';
const end = src.indexOf(endMark, start);
if (start < 0 || end < 0) throw new Error('LAN block not found');
const block = src.slice(src.lastIndexOf('"try{', start),
  end + endMark.length);
const literals = block.match(/"(?:[^"\\]|\\.)*"/g) || [];
const lanJs = literals.map((lit) => JSON.parse(lit)).join('');
check(lanJs.includes('window.StarDockLAN'), 'extracted LAN script');

// Native stateJson shape is pinned by source inspection here
// (org.json is unavailable on the desktop JVM); the JS layer is
// exercised for real below with a bridge returning that shape.
const mgr = fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/java/com/mystar/htmlshell/LanManager.java'), 'utf8');
for (const field of ['"connected"', '"role"', '"room"',
    '"selfId"', '"peerCount"', '"state"', '"id"', '"peers"']) {
  check(mgr.includes('o.put(' + field), 'stateJson has ' + field);
}
check(mgr.includes('? "host"') && mgr.includes(': "peer"')
  && mgr.includes('"none"'), 'stateJson role host/peer/none');

// Mock page environment.
const events = [];
global.window = {
  dispatchEvent(ev) { events.push(ev); return true; },
};
global.CustomEvent = class {
  constructor(type, init) { this.type = type; this.detail = init.detail; }
};
let sendResult = true;
let sendError = '';
const sent = [];
// Bridge methods are token-first (per-navigation capability token
// lives in the injected closure as __sdTok); the harness provides
// it and asserts every call presents it.
global.__sdTok = 'test-token';
const bridgeObj = {
  lanSend(tok, data, to) {
    if (tok !== 'test-token') throw new Error('lanSend token');
    sent.push([data, to]); return sendResult;
  },
  lanSendError(tok) {
    if (tok !== 'test-token') throw new Error('lanSendError token');
    return sendError;
  },
  lanState(tok) {
    if (tok !== 'test-token') throw new Error('lanState token');
    return JSON.stringify({
      connected: true, role: 'peer', room: 'r', selfId: 'me',
      peerCount: 2, state: 'connected', id: 'me', name: 'Me',
      isHost: false, peers: 2, v: 1,
    });
  },
  lanPeers(tok) {
    if (tok !== 'test-token') throw new Error('lanPeers token');
    return JSON.stringify([
      { id: 'host1', name: 'Host', host: true, self: false, away: false },
      { id: 'me', name: 'Me', host: false, self: true, away: false },
    ]);
  },
};
global.bridge = () => bridgeObj;

eval(lanJs);
const LAN = global.window.StarDockLAN;
check(LAN && LAN.available === true, 'StarDockLAN available');

const st = LAN.state();
check(st.connected === true && st.role === 'peer'
  && st.room === 'r' && st.selfId === 'me' && st.peerCount === 2,
  'state() standard shape');
check(st.state === 'connected' && st.id === 'me' && st.peers === 2,
  'state() legacy fields kept');
const peers = LAN.peers();
check(peers.length === 2 && peers[0].host === true
  && peers[1].id === 'me' && peers[1].name === 'Me',
  'peers() id/name/host');

// onMessage: application messages only, standard payload.
const received = [];
const unsub = LAN.onMessage((m) => received.push(m));
check(typeof unsub === 'function', 'onMessage returns unsubscribe');
window.__sdLanDispatch(JSON.stringify(
  { t: 'msg', data: { x: 1 }, from: 'host1', fromName: 'Host',
    seq: 42 }));
check(received.length === 1 && received[0].data.x === 1
  && received[0].from === 'host1'
  && received[0].fromName === 'Host'
  && received[0].seq === 42
  && !('t' in received[0]) && !('kind' in received[0]),
  'onMessage payload {data,from,fromName,seq}');
let ev = events[events.length - 1];
check(ev.type === 'stardock-lan' && ev.detail.kind === 'message'
  && ev.detail.t === 'msg' && ev.detail.from === 'host1'
  && ev.detail.seq === 42,
  'event kind=message with legacy t and seq');

window.__sdLanDispatch(JSON.stringify(
  { t: 'peers', peers: [{ id: 'a', name: 'A', host: true }] }));
check(received.length === 1, 'peers envelope not in onMessage');
ev = events[events.length - 1];
check(ev.detail.kind === 'peers' && ev.detail.peers[0].host === true,
  'event kind=peers');

window.__sdLanDispatch(JSON.stringify(
  { t: 'state', connected: false, role: 'peer',
    state: 'reconnecting', peerCount: 2 }));
check(received.length === 1, 'state envelope not in onMessage');
ev = events[events.length - 1];
check(ev.detail.kind === 'state'
  && ev.detail.state === 'reconnecting'
  && ev.detail.connected === false, 'event kind=state reconnecting');

unsub();
window.__sdLanDispatch(JSON.stringify(
  { t: 'msg', data: 2, from: 'host1', to: 'me' }));
check(received.length === 1, 'unsubscribed callback not called');
ev = events[events.length - 1];
check(ev.detail.kind === 'message' && ev.detail.to === 'me',
  'directed message event carries to');

// Sync hook.
const syncs = [];
const unsubSync = LAN.onSync((d) => syncs.push(d));
window.__sdLanDispatch(JSON.stringify(
  { t: 'sync', peer: { id: 'n1', name: 'New', host: false },
    peers: [], resumed: true }));
check(syncs.length === 1 && syncs[0].peer.id === 'n1'
  && syncs[0].resumed === true, 'onSync hook fires');
ev = events[events.length - 1];
check(ev.detail.kind === 'sync', 'event kind=sync');
unsubSync();

// send: bool + error event on every refusal path.
check(LAN.send({ a: 1 }) === true
  && sent[sent.length - 1][1] === '', 'send broadcast ok');
check(LAN.send('hi', 'host1') === true
  && sent[sent.length - 1][1] === 'host1', 'send directed ok');
check(LAN.broadcast([1, 2]) === true, 'broadcast ok');

sendResult = false; sendError = 'not_connected';
check(LAN.send({}) === false, 'send refusal returns false');
ev = events[events.length - 1];
check(ev.detail.kind === 'error' && ev.detail.code === 'not_connected',
  'send refusal fires kind=error with native code');
sendResult = true;

const circular = {}; circular.self = circular;
check(LAN.send(circular) === false, 'circular send returns false');
ev = events[events.length - 1];
check(ev.detail.kind === 'error'
  && ev.detail.code === 'not_serializable',
  'circular send error event');

check(LAN.send('x'.repeat(300 * 1024)) === true,
  'large snapshot send allowed (chunked natively)');
check(LAN.send('x'.repeat(3 * 1024 * 1024)) === false,
  'oversize send returns false');
ev = events[events.length - 1];
check(ev.detail.code === 'message_too_large',
  'oversize send error event');

// Native error envelope.
window.__sdLanDispatch(JSON.stringify(
  { t: 'error', code: 'host_left' }));
ev = events[events.length - 1];
check(ev.detail.kind === 'error' && ev.detail.code === 'host_left',
  'native error envelope kind=error');

// need_snapshot: replay gap signal reaches the page.
window.__sdLanDispatch(JSON.stringify(
  { t: 'need_snapshot', seq: 99 }));
ev = events[events.length - 1];
check(ev.detail.kind === 'need_snapshot' && ev.detail.seq === 99,
  'event kind=need_snapshot with seq');

console.log('LanJsApiTest: ' + passed + ' passed');
