'use strict';
/**
 * 星坞 StarDock LAN 向量认证（桌面）：跑 docs/lan-test-vectors.json 关键向量。
 * 运行：node test/lan-vectors-test.js（全部通过退出码 0）
 * 覆盖 framing / handshake / relay / jsapi，含 welcome-v、state-shape、
 * bad_code、rate-limit、广播/定向、from 防伪、ping ts、bye reason、resume/重连。
 */
const fs = require('fs');
const net = require('net');
const path = require('path');
const vm = require('vm');
const { createLan, isPrivateLanAddress, _internals } = require('../lan');

const vectors = JSON.parse(fs.readFileSync(
  path.join(__dirname, '..', '..', 'docs', 'lan-test-vectors.json'), 'utf8'));
const vectorIds = new Set();
for (const group of Object.values(vectors.groups)) {
  for (const v of group) vectorIds.add(v.id);
}

let passed = 0;
let failed = 0;
function check(id, cond, extra) {
  if (!vectorIds.has(id)) {
    failed++;
    console.log('  FAIL ' + id + ' -- 向量文件缺少此 id');
    return;
  }
  if (cond) { passed++; console.log('  PASS ' + id); }
  else { failed++; console.log('  FAIL ' + id + (extra ? ' -- ' + extra : '')); }
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function waitFor(fn, label, timeoutMs = 4000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const v = fn();
    if (v) return v;
    await sleep(15);
  }
  throw new Error('waitFor timeout: ' + label);
}
function rawClient(port) {
  const socket = net.createConnection({ host: '127.0.0.1', port });
  socket.setEncoding('utf8');
  const lines = [];
  let buf = '';
  let closed = false;
  socket.on('data', (chunk) => {
    buf += chunk;
    let i;
    while ((i = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, i);
      buf = buf.slice(i + 1);
      if (line.trim()) {
        try { lines.push(JSON.parse(line)); } catch (_) { lines.push({ _raw: line }); }
      }
    }
  });
  socket.on('close', () => { closed = true; });
  socket.on('error', () => {});
  return {
    socket, lines,
    get closed() { return closed; },
    send(obj) { socket.write((typeof obj === 'string' ? obj : JSON.stringify(obj)) + '\n'); },
    write(s) { socket.write(s); },
    async waitLine(pred, label) { return waitFor(() => lines.find(pred), label || 'raw line'); },
    close() { try { socket.destroy(); } catch (_) {} },
  };
}
function collect(lan) {
  const box = { messages: [], errors: [], peersEvents: [], states: [], syncs: [] };
  lan.on('message', (m) => box.messages.push(m));
  lan.on('error', (e) => box.errors.push(e));
  lan.on('peers', (p) => box.peersEvents.push(p));
  lan.on('state', (s) => box.states.push(s));
  lan.on('sync', (s) => box.syncs.push(s));
  return box;
}
const findMsg = (box, tag) => box.messages.find((m) => m.data && m.data.tag === tag);
async function helloRaw(port, code, id, extra) {
  const raw = rawClient(port);
  raw.send({ t: 'hello', v: 1, code, name: '原始', id, ...(extra || {}) });
  const welcome = await raw.waitLine((l) => l.t === 'welcome' || l.t === 'reject', 'hello reply');
  return { raw, welcome };
}

async function main() {
  console.log('== 星坞 StarDock LAN 向量认证（桌面）==');
  console.log('vectors: ' + vectors.name + ' ' + vectors.version + ' 共 ' + vectorIds.size + ' 条');

  const host = createLan({ deviceName: '向量主机', deviceId: 'vec-host' });
  const hostBox = collect(host);
  const { code, port } = await host.host('向量房间', { announce: false });

  /* ---- handshake ---- */
  const peer1 = createLan({
    deviceName: '成员一', deviceId: 'vec-peer-1',
    reconnectDelaysMs: [60, 120, 240], reconnectWindowMs: 5000,
  });
  const box1 = collect(peer1);
  await peer1.join({ host: '127.0.0.1', port, code });
  const peer2 = createLan({ deviceName: '成员二', deviceId: 'vec-peer-2' });
  const box2 = collect(peer2);
  await peer2.join({ host: '127.0.0.1', port, code });
  await waitFor(() => host.peers().length === 3, '3 peers');

  const { raw: rawA, welcome } = await helloRaw(port, code, 'vec-raw-a', {
    caps: ['resume', 'clock', 'sync-hook', 'bye-reason', 'future-cap'],
  });
  check('handshake.ok', welcome.t === 'welcome' && welcome.room === '向量房间');
  check('handshake.welcome-must-carry-v',
    welcome.v === 1 && welcome.id === 'vec-raw-a' && Array.isArray(welcome.peers) &&
    welcome.peers.every((p) => p.id && p.name && typeof p.host === 'boolean') &&
    welcome.peers.filter((p) => p.host).length === 1);
  check('handshake.welcome-caps-resume',
    Array.isArray(welcome.caps) && welcome.caps.includes('resume') &&
    !welcome.caps.includes('future-cap') &&
    typeof welcome.resumeToken === 'string' && welcome.resumeToken.length >= 16 &&
    welcome.host && welcome.host.id === 'vec-host');
  const resumeToken = welcome.resumeToken;

  // bad_code / bad_version / bad_hello 变体
  {
    const wrong = code === '0000' ? '0001' : '0000';
    const { raw, welcome: rej } = await helloRaw(port, wrong, 'vec-bad-code');
    check('handshake.bad-code', rej.t === 'reject' && rej.reason === 'bad_code');
    raw.close();
    const rv = rawClient(port);
    rv.send({ t: 'hello', v: 99, code, name: 'x', id: 'vec-v99' });
    const rejV = await rv.waitLine((l) => l.t === 'reject', 'bad_version');
    check('handshake.bad-version', rejV.reason === 'bad_version');
    rv.close();
    const rn = rawClient(port);
    rn.send({ t: 'msg', data: 1 });
    await waitFor(() => rn.closed, 'pre-hello close');
    check('handshake.bad-hello-nonhello-first', rn.closed);
    rn.close();
    const { raw: rh, welcome: rejH } = await helloRaw(port, code, 'vec-host');
    check('handshake.id-equals-host-rejected', rejH.t === 'reject' && rejH.reason === 'bad_hello');
    rh.close();
    let idOk = true;
    for (const badId of ['', 'x'.repeat(65)]) {
      const { raw: ri, welcome: rejI } = await helloRaw(port, code, badId);
      idOk = idOk && rejI.t === 'reject' && rejI.reason === 'bad_hello';
      ri.close();
    }
    check('handshake.id-empty-or-long', idOk);
    const longName = '名'.repeat(40) + '\u0001\u0002';
    const { raw: rname, welcome: wname } = await helloRaw(port, code, 'vec-name', { name: longName });
    const me = (wname.peers || []).find((p) => p.id === 'vec-name');
    check('handshake.name-sanitized', !!me && me.name.length === 32 && !/[\u0000-\u001f]/.test(me.name),
      me && me.name);
    rname.send({ t: 'bye', reason: 'left' });
    await waitFor(() => !host.peers().some((p) => p.id === 'vec-name'), 'name peer bye');
    rname.close();
  }

  // not_lan
  {
    let reason = null;
    const p = createLan({ deviceName: '公网', deviceId: 'vec-public' });
    collect(p);
    try { await p.join({ host: '8.8.8.8', port, code }); } catch (e) { reason = e.reason; }
    check('handshake.not-lan',
      reason === 'not_lan' && !isPrivateLanAddress('example.com') &&
      isPrivateLanAddress('192.168.1.5') && isPrivateLanAddress('10.0.0.2') &&
      isPrivateLanAddress('172.16.0.9') && !isPrivateLanAddress('172.32.0.9') &&
      isPrivateLanAddress('127.0.0.1') && isPrivateLanAddress('fe80::1') &&
      !isPrivateLanAddress('2001:db8::1'));
  }

  /* ---- framing（经 rawA 连接） ---- */
  rawA.write('{"t":"ping","ts":1}\n{"t":"ping","ts":2}\n');
  await waitFor(() => rawA.lines.filter((l) => l.t === 'pong').length >= 2, 'two lines');
  check('framing.two-lines-one-chunk', true);
  rawA.write('{"t":"pi');
  await sleep(30);
  rawA.write('ng","ts":3}\n{"t":');
  await sleep(30);
  rawA.write('"ping","ts":4}\n');
  await waitFor(() => rawA.lines.some((l) => l.t === 'pong' && l.ts === 4), 'split chunks');
  check('framing.split-across-chunks', true);
  rawA.write('\n{"t":"ping","ts":5}\r\n\n');
  await waitFor(() => rawA.lines.some((l) => l.t === 'pong' && l.ts === 5), 'crlf');
  check('framing.crlf-stripped', true);
  check('framing.empty-line-ignored', !rawA.closed);
  // 恰好 256KB 的合法 msg 行应交付
  {
    const skeleton = JSON.stringify({ t: 'msg', data: { tag: 'exact-256k', blob: '' } });
    const pad = 262144 - Buffer.byteLength(skeleton, 'utf8');
    const line = JSON.stringify({ t: 'msg', data: { tag: 'exact-256k', blob: 'a'.repeat(pad) } });
    console.assert(Buffer.byteLength(line, 'utf8') === 262144);
    rawA.write(line + '\n');
    await waitFor(() => findMsg(hostBox, 'exact-256k'), 'exact 256k delivered to host'); // 中继加 from 后超限不转发属预期
    check('framing.exactly-256kb-passes', true);
  }
  // UTF-8 多字节按字节计：字符数 <256K 但字节数 >256K 的行被丢弃，连接不断
  {
    rawA.write('星'.repeat(100000) + '\n'); // 300KB 字节
    rawA.send({ t: 'ping', ts: 6 });
    await waitFor(() => rawA.lines.some((l) => l.t === 'pong' && l.ts === 6), 'utf8 oversize discard');
    check('framing.utf8-byte-count', !rawA.closed);
  }

  /* ---- relay ---- */
  peer1.broadcast({ tag: 'vec-bcast' });
  await waitFor(() => findMsg(hostBox, 'vec-bcast') && findMsg(box2, 'vec-bcast'), 'broadcast');
  await sleep(120);
  check('relay.broadcast-excludes-sender',
    !findMsg(box1, 'vec-bcast') && findMsg(box2, 'vec-bcast').from === 'vec-peer-1');
  check('relay.from-name', findMsg(box2, 'vec-bcast').fromName === '成员一');
  peer1.send({ tag: 'vec-dm' }, 'vec-peer-2');
  await waitFor(() => findMsg(box2, 'vec-dm'), 'directed');
  check('relay.directed',
    findMsg(box2, 'vec-dm').to === 'vec-peer-2' && findMsg(box2, 'vec-dm').from === 'vec-peer-1');
  peer2.send({ tag: 'vec-dm-host' }, 'vec-host');
  await waitFor(() => findMsg(hostBox, 'vec-dm-host'), 'directed host');
  check('relay.directed-to-host', findMsg(hostBox, 'vec-dm-host').from === 'vec-peer-2');
  peer1.send({ tag: 'vec-dm-ghost' }, 'no-such');
  await sleep(120);
  check('relay.directed-missing-target', !findMsg(box2, 'vec-dm-ghost') && peer1.state().connected);
  // 定向给自己：peer 本地回送 + raw 经主机回送
  peer1.send({ tag: 'vec-self' }, 'vec-peer-1');
  await waitFor(() => findMsg(box1, 'vec-self'), 'self directed local');
  rawA.send({ t: 'msg', data: { tag: 'vec-self-raw' }, to: 'vec-raw-a' });
  const selfRaw = await rawA.waitLine(
    (l) => l.t === 'msg' && l.data && l.data.tag === 'vec-self-raw', 'self directed raw');
  check('relay.directed-to-self',
    findMsg(box1, 'vec-self').from === 'vec-peer-1' &&
    selfRaw.to === 'vec-raw-a' && selfRaw.from === 'vec-raw-a' && !!selfRaw.fromName);
  rawA.send({ t: 'msg', data: { tag: 'vec-spoof' }, from: 'vec-host', fromName: '假房主' });
  await waitFor(() => findMsg(box1, 'vec-spoof'), 'spoof relay');
  check('relay.forged-from-overwritten',
    findMsg(box1, 'vec-spoof').from === 'vec-raw-a' &&
    findMsg(box1, 'vec-spoof').fromName !== '假房主');
  rawA.send({ t: 'future-thing', x: 1 });
  rawA.send({ t: 'ping', ts: 12345 });
  const pong = await rawA.waitLine((l) => l.t === 'pong' && l.ts === 12345, 'ping ts');
  check('relay.unknown-type-ignored', !rawA.closed);
  check('relay.ping-pong', pong.t === 'pong');
  check('relay.ping-ts-echo', pong.ts === 12345);

  // msg 限流：令牌桶 300/s 突发 600，700 条突发应丢弃一部分且不断线
  {
    const before = box2.messages.filter((m) => m.data && m.data.tag === 'vec-flood').length;
    for (let i = 0; i < 700; i++) rawA.send({ t: 'msg', data: { tag: 'vec-flood', i } });
    await sleep(700);
    const got = box2.messages.filter((m) => m.data && m.data.tag === 'vec-flood').length - before;
    check('relay.msg-rate-limit', got > 400 && got < 700 && !rawA.closed, 'got=' + got);
  }
  // 背压：假 socket 积压 >4MB 时 writeLine 断开
  {
    let destroyed = false;
    const fake = {
      destroyed: false, writable: true, writableLength: 5 * 1024 * 1024,
      write() {}, destroy() { destroyed = true; this.destroyed = true; },
    };
    const ok = _internals.writeLine(fake, { t: 'msg', data: 1 }, 4 * 1024 * 1024);
    check('relay.slow-client-backpressure', ok === false && destroyed);
  }

  /* ---- jsapi（lan 层形状 + guest-preload 桥） ---- */
  {
    const s = peer1.state();
    check('jsapi.state-shape',
      typeof s.connected === 'boolean' && s.connected &&
      ['host', 'peer', 'none'].includes(s.role) && s.role === 'peer' &&
      s.state === 'connected' && s.reconnecting === false &&
      s.room === '向量房间' && s.selfId === 'vec-peer-1' && s.peerCount === host.peers().length);
    const ps = peer1.peers();
    check('jsapi.peers-shape',
      ps.length > 0 && ps.every((p) => p.id && p.name && typeof p.host === 'boolean'));
    const idle = createLan({ deviceName: '空闲', deviceId: 'vec-idle' });
    check('jsapi.available-false-guidance',
      idle.state().connected === false && idle.peers().length === 0);
    // send 省略 to = 广播（已由 relay 广播覆盖，此处查返回值与 error 事件）
    const errBefore = box1.errors.length;
    const tooBig = peer1.broadcast({ blob: 'y'.repeat(9 * 1024 * 1024) }); // 超 v2 chunk 上限 8MB
    check('jsapi.send-returns-bool-and-error-event',
      tooBig === false &&
      box1.errors.slice(errBefore).some((e) => e.reason === 'message_too_large'));
    check('jsapi.send-to-omitted-is-broadcast', peer1.send({ tag: 'vec-send-bcast' }) === true);
    await waitFor(() => findMsg(box2, 'vec-send-bcast'), 'send broadcast');
    check('jsapi.sync-hook', hostBox.syncs.some((x) => x.kind === 'peer-joined'));
    const compat = _internals.roomCompatibility(2);
    check('jsapi.discover-needs-upgrade',
      compat.compatible === false && compat.needsUpgrade === true &&
      _internals.roomCompatibility(1).compatible === true);
  }
  {
    // guest-preload 桥：vm 中注入 mock electron/window，验证 onMessage/退订/事件 kind
    const listeners = {};
    const sentToHost = [];
    let ipcHandler = null;
    const windowMock = {
      dispatchEvent(ev) { (listeners[ev.type] || []).forEach((fn) => fn(ev)); return true; },
      addEventListener(type, fn) { (listeners[type] = listeners[type] || []).push(fn); },
    };
    class CustomEventMock { constructor(type, opts) { this.type = type; this.detail = opts && opts.detail; } }
    const sandbox = {
      window: windowMock,
      // 桥只在配置 sdock 源暴露（身份边界），沙箱模拟该源
      location: { protocol: 'sdock:', hostname: 'p-testprofile' },
      CustomEvent: CustomEventMock,
      TextEncoder,
      console,
      require: (name) => {
        if (name === 'electron') {
          return {
            ipcRenderer: {
              on: (ch, fn) => { if (ch === 'stardock-lan') ipcHandler = fn; },
              sendToHost: (ch, payload) => sentToHost.push({ ch, payload }),
            },
          };
        }
        if (name === './stardock-api.js') {
          return require('../stardock-api.js');
        }
        throw new Error('unexpected require ' + name);
      },
    };
    vm.createContext(sandbox);
    vm.runInContext(fs.readFileSync(path.join(__dirname, '..', 'guest-preload.js'), 'utf8'), sandbox);
    const api = windowMock.StarDockLAN;
    const received = [];
    const kinds = [];
    windowMock.addEventListener('stardock-lan', (e) => kinds.push(e.detail.kind));
    const off = api.onMessage((m) => received.push(m));
    ipcHandler(null, { kind: 'message', data: { a: 1 }, from: 'p1', fromName: '甲' });
    ipcHandler(null, { kind: 'peers', peers: [{ id: 'p1', name: '甲', host: true, away: false }] });
    ipcHandler(null, { kind: 'state', state: { connected: true, role: 'peer', state: 'connected', reconnecting: false, room: 'r', selfId: 'me', peerCount: 2 } });
    check('jsapi.onmessage-only-app-messages',
      received.length === 1 && received[0].data.a === 1 && received[0].fromName === '甲' &&
      api.peers().length === 1 && api.state().connected === true);
    off();
    ipcHandler(null, { kind: 'message', data: { a: 2 }, from: 'p1' });
    check('jsapi.onmessage-unsubscribe', received.length === 1);
    check('jsapi.event-kind',
      kinds.includes('message') && kinds.includes('peers') && kinds.includes('state'));
    const sentBefore = sentToHost.length;
    const okSend = api.send({ blob: '星'.repeat(3000000) }); // 9MB 字节超 v2 chunk 上限
    check('jsapi.send-returns-bool-and-error-event',
      okSend === false && sentToHost.length === sentBefore && kinds.includes('error'));
  }

  /* ---- resume / away / 自动重连 + send 排队 ---- */
  {
    // rawA 意外断开 -> away 席位；用 token 免码恢复
    rawA.close();
    await waitFor(() => host.peers().some((p) => p.id === 'vec-raw-a' && p.away), 'away seat');
    check('relay.away-seat', true);
    const rawB = rawClient(port);
    rawB.send({ t: 'hello', v: 1, code: '', name: '原始', id: 'vec-raw-a', caps: ['resume'], resumeToken });
    const w2 = await rawB.waitLine((l) => l.t === 'welcome' || l.t === 'reject', 'resume welcome');
    check('handshake.resume-token-no-code',
      w2.t === 'welcome' && w2.resumed === true &&
      host.peers().filter((p) => p.id === 'vec-raw-a').length === 1 &&
      hostBox.syncs.some((x) => x.kind === 'peer-resumed'));
    rawB.send({ t: 'bye', reason: 'left' });
    await waitFor(() => !host.peers().some((p) => p.id === 'vec-raw-a'), 'bye removes seat');
    check('relay.bye-updates-peers', true);
    rawB.close();
  }
  {
    // peer1 socket 被掐断 -> reconnecting 状态 + 排队消息恢复后送达
    peer1._socket.destroy();
    await waitFor(() => peer1.state().state === 'reconnecting', 'reconnecting state', 2000);
    const s = peer1.state();
    const queued = peer1.broadcast({ tag: 'vec-queued' });
    check('jsapi.state-reconnecting',
      s.connected === true && s.role === 'peer' && s.reconnecting === true && queued === true);
    await waitFor(() => peer1.state().state === 'connected', 'reconnected', 5000);
    await waitFor(() => findMsg(hostBox, 'vec-queued'), 'queued flushed');
    check('handshake.same-id-reconnect-replaces',
      host.peers().filter((p) => p.id === 'vec-peer-1').length === 1);
  }

  /* ---- 独立小房间：room_full / 限流冷却 / hello 时限 / 超限行 / 非法 JSON ---- */
  {
    const h2 = createLan({
      deviceName: '小主机', deviceId: 'vec-host-2', maxPeers: 2,
      rateLimitCooldownMs: 600, helloTimeoutMs: 450,
    });
    collect(h2);
    const r2 = await h2.host('小房间', { announce: false });
    const pa = createLan({ deviceName: 'A', deviceId: 'vec-a' });
    collect(pa);
    await pa.join({ host: '127.0.0.1', port: r2.port, code: r2.code });
    const { raw: rf, welcome: rejF } = await helloRaw(r2.port, r2.code, 'vec-full');
    check('handshake.room-full', rejF.t === 'reject' && rejF.reason === 'room_full');
    rf.close();
    await pa.leave();
    await waitFor(() => h2.peers().length === 1, 'h2 empty');

    const wrong = r2.code === '0000' ? '0001' : '0000';
    let badCount = 0;
    for (let i = 0; i < 5; i++) {
      const { raw, welcome: rej } = await helloRaw(r2.port, wrong, 'vec-brute-' + i);
      if (rej.reason === 'bad_code') badCount++;
      raw.close();
    }
    const { raw: rc, welcome: rejC } = await helloRaw(r2.port, r2.code, 'vec-cool');
    check('handshake.code-rate-limit', badCount === 5 && rejC.t === 'reject');
    check('handshake.rate-limited-reason', rejC.reason === 'rate_limited');
    rc.close();
    await sleep(700); // 冷却结束恢复
    const { raw: rok, welcome: wok } = await helloRaw(r2.port, r2.code, 'vec-after-cool');
    check('handshake.ok', wok.t === 'welcome');
    // 非法 JSON 连续 10 行断开
    for (let i = 0; i < 10; i++) rok.send('not json{{{');
    await waitFor(() => rok.closed, 'bad json disconnect');
    check('relay.bad-json-counted', rok.closed);
    rok.close();
    await waitFor(() => h2.peers().length === 1, 'h2 empty again');

    // hello 绝对时限：滴漏字节不重置
    const drip = rawClient(r2.port);
    const dripTimer = setInterval(() => { try { drip.write('{'); } catch (_) {} }, 100);
    const t0 = Date.now();
    await waitFor(() => drip.closed, 'hello drip timeout', 3000);
    clearInterval(dripTimer);
    check('handshake.hello-timeout-absolute', drip.closed && Date.now() - t0 < 1500,
      'elapsed=' + (Date.now() - t0));
    drip.close();

    // 超限行连续 3 行断开 / 无换行无界增长断开 / EOF 残行
    const { raw: rbig } = await helloRaw(r2.port, r2.code, 'vec-big');
    for (let i = 0; i < 3; i++) rbig.send('x'.repeat(262145));
    await waitFor(() => rbig.closed, 'oversize x3 disconnect');
    check('framing.one-byte-over', rbig.closed);
    rbig.close();
    await waitFor(() => h2.peers().length === 1, 'h2 empty 3');
    const { raw: runb } = await helloRaw(r2.port, r2.code, 'vec-unbounded');
    runb.write('z'.repeat(600 * 1024));
    await waitFor(() => runb.closed, 'unbounded disconnect');
    check('framing.unbounded-no-newline', runb.closed);
    runb.close();
    const partial = rawClient(r2.port);
    partial.write('{"t":"hello","v":1'); // 残行后 EOF
    partial.close();
    await sleep(150);
    check('framing.partial-line-at-eof', h2.peers().length === 1);
    await h2.leave();
  }

  /* ---- bye reason / 房主解散不重连 ---- */
  {
    const errBefore = box2.errors.length;
    await host.leave();
    await waitFor(() => peer2.state().role === 'none', 'peer2 host bye');
    await sleep(300);
    check('relay.host-bye-dissolves',
      peer2.state().connected === false && peer2.peers().length === 0);
    check('relay.bye-reason',
      box2.errors.slice(errBefore).some((e) => e.reason === 'host_left') &&
      peer1.state().role === 'none'); // peer1 同样收到 host_left 且未自动重连
  }

  console.log('\n结果：' + passed + ' passed, ' + failed + ' failed（向量共 ' + vectorIds.size + ' 条）');
  process.exit(failed ? 1 : 0);
}

main().catch((e) => {
  console.error('向量认证异常：', e);
  process.exit(1);
});
