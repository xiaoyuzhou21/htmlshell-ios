'use strict';
/**
 * 星坞 StarDock LAN 协议 v1 自测：本机回环 host + 2 peer + 原始 socket。
 * 运行：node test.js（全部通过退出码 0）
 */
const net = require('net');
const dgram = require('dgram');
const { createLan, _dns } = require('../lan');

let passed = 0;
let failed = 0;
let warned = 0;
function check(name, cond, extra) {
  if (cond) {
    passed++;
    console.log('  PASS ' + name);
  } else {
    failed++;
    console.log('  FAIL ' + name + (extra ? '  -- ' + extra : ''));
  }
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function waitFor(fn, label, timeoutMs = 3000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const v = fn();
    if (v) return v;
    await sleep(20);
  }
  throw new Error('waitFor timeout: ' + label);
}

/** 原始 TCP 客户端：绕过 API 直接发协议行（测伪造 from / 超限 / 非法行等）。 */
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
    socket,
    lines,
    get closed() { return closed; },
    send(obj) { socket.write((typeof obj === 'string' ? obj : JSON.stringify(obj)) + '\n'); },
    async waitLine(pred, label) {
      return waitFor(() => lines.find(pred), label || 'raw line');
    },
    close() { try { socket.destroy(); } catch (_) {} },
  };
}

function collect(lan) {
  const box = { messages: [], errors: [], peersEvents: [], states: [] };
  lan.on('message', (m) => box.messages.push(m));
  lan.on('error', (e) => box.errors.push(e));
  lan.on('peers', (p) => box.peersEvents.push(p));
  lan.on('state', (s) => box.states.push(s));
  return box;
}
const findMsg = (box, tag) => box.messages.find((m) => m.data && m.data.tag === tag);

async function main() {
  console.log('== 星坞 StarDock LAN v1 自测 ==');

  /* ---------- 主房间：host + 2 peer ---------- */
  const host = createLan({ deviceName: '主机电脑', deviceId: 'host-0000-0000-0000-000000000001' });
  const hostBox = collect(host);
  const { code, port, mdns } = await host.host('测试房间');
  console.log(`host: port=${port} code=${code} mdns=${mdns}`);
  check('host 返回 4 位配对码（保留前导零格式）', /^\d{4}$/.test(code), code);
  check('host 返回监听端口', Number.isInteger(port) && port > 0);
  check('host state', host.state().connected && host.state().role === 'host' && host.state().room === '测试房间');
  check('host peers 含自己且 host:true', host.peers().length === 1 && host.peers()[0].host === true);

  // bad_code
  const wrongCode = code === '0000' ? '0001' : '0000';
  const badPeer = createLan({ deviceName: '输错码的', deviceId: 'peer-bad' });
  collect(badPeer);
  let badErr = null;
  try {
    await badPeer.join({ host: '127.0.0.1', port, code: wrongCode });
  } catch (e) { badErr = e; }
  check('bad_code 被拒且 reason=bad_code', !!badErr && badErr.reason === 'bad_code', badErr && badErr.message);
  check('bad_code 后状态回 none / peers 空', badPeer.state().role === 'none' && badPeer.peers().length === 0);

  // 两个 peer 正常加入（手动 IP:端口，不依赖 mDNS）
  const peer1 = createLan({ deviceName: '手机一', deviceId: 'peer-1111' });
  const peer2 = createLan({ deviceName: '手机二', deviceId: 'peer-2222' });
  const box1 = collect(peer1);
  const box2 = collect(peer2);
  const st1 = await peer1.join({ host: '127.0.0.1', port, code });
  check('peer1 welcome 加入', st1.connected && st1.role === 'peer' && st1.room === '测试房间');
  await peer2.join({ host: '127.0.0.1', port, code });
  await waitFor(() => host.peers().length === 3, 'host sees 3 peers');
  await waitFor(() => peer1.peers().length === 3 && peer2.peers().length === 3, 'peers broadcast');
  check('peers 全量广播：三方均见 3 人', true);
  check('peers 中恰一个 host:true',
    peer1.peers().filter((p) => p.host).length === 1 &&
    peer1.peers().find((p) => p.host).id === host.deviceId);
  check('peers 事件已派发', box1.peersEvents.length > 0 && hostBox.peersEvents.length > 0);

  // 广播：peer1 -> 主机 + peer2，发送者不回显
  peer1.broadcast({ tag: 'bcast1', text: '大家好' });
  await waitFor(() => findMsg(hostBox, 'bcast1') && findMsg(box2, 'bcast1'), 'broadcast relay');
  await sleep(150);
  check('广播经主机中继到主机与 peer2', true);
  check('广播 from 为发送者真实 id', findMsg(box2, 'bcast1').from === 'peer-1111');
  check('发送者本地不回显', !findMsg(box1, 'bcast1'));

  // 主机广播 -> 全部 peer
  host.broadcast({ tag: 'host-bcast' });
  await waitFor(() => findMsg(box1, 'host-bcast') && findMsg(box2, 'host-bcast'), 'host broadcast');
  check('主机广播到达全部 peer 且 from=主机 id',
    findMsg(box1, 'host-bcast').from === host.deviceId);

  // 定向：peer1 -> peer2（主机不收到应用消息）
  const hostMsgCount = hostBox.messages.length;
  peer1.send({ tag: 'dm1' }, 'peer-2222');
  await waitFor(() => findMsg(box2, 'dm1'), 'directed peer->peer');
  await sleep(150);
  check('定向 peer->peer 到达且带 to/from',
    findMsg(box2, 'dm1').to === 'peer-2222' && findMsg(box2, 'dm1').from === 'peer-1111');
  check('定向消息主机不收、发送者不回显',
    hostBox.messages.length === hostMsgCount && !findMsg(box1, 'dm1'));

  // 定向：peer2 -> 主机；主机 -> peer1
  peer2.send({ tag: 'dm-host' }, host.deviceId);
  await waitFor(() => findMsg(hostBox, 'dm-host'), 'directed peer->host');
  check('定向 peer->主机 到达', findMsg(hostBox, 'dm-host').from === 'peer-2222');
  const box2Count = box2.messages.length;
  host.send({ tag: 'dm-p1' }, 'peer-1111');
  await waitFor(() => findMsg(box1, 'dm-p1'), 'directed host->peer');
  await sleep(150);
  check('定向 主机->peer1 到达、peer2 不收',
    findMsg(box1, 'dm-p1').from === host.deviceId && box2.messages.length === box2Count);

  // 定向到不存在的 peer：丢弃不崩
  peer1.send({ tag: 'dm-ghost' }, 'no-such-peer');
  await sleep(150);
  check('定向到不存在成员被丢弃', !findMsg(box2, 'dm-ghost') && peer1.state().connected);

  /* ---------- 原始 socket：from 覆盖 / ping / 超限 / 非法行 / bye ---------- */
  const raw = rawClient(port);
  raw.send({ t: 'hello', v: 1, code, name: '原始客户端', id: 'raw-3333' });
  const welcome = await raw.waitLine((l) => l.t === 'welcome', 'raw welcome');
  check('raw hello 收到 welcome（v=1/id/room/peers/host，P0-1）',
    welcome.v === 1 && welcome.id === 'raw-3333' && welcome.room === '测试房间' &&
    Array.isArray(welcome.peers) && welcome.peers.length === 4 &&
    welcome.peers.every((x) => x.id && x.name && typeof x.host === 'boolean') &&
    welcome.host && welcome.host.id === host.deviceId);

  raw.send({ t: 'msg', data: { tag: 'spoof' }, from: 'peer-2222' }); // 伪造 from
  await waitFor(() => findMsg(box1, 'spoof'), 'spoof relay');
  check('from 伪造被主机覆盖为真实 id', findMsg(box1, 'spoof').from === 'raw-3333',
    'got from=' + findMsg(box1, 'spoof').from);

  raw.send({ t: 'ping' });
  await raw.waitLine((l) => l.t === 'pong', 'raw pong');
  check('ping -> pong', true);

  // 超限行丢弃：300KB 单行后连接仍可用，后续正常消息照常转发
  raw.send('x'.repeat(300 * 1024));
  raw.send({ t: 'msg', data: { tag: 'after-oversize' } });
  await waitFor(() => findMsg(box1, 'after-oversize'), 'msg after oversize line');
  check('超限行（>256KB）被丢弃且连接不断、后续消息正常', !raw.closed);

  // 非法 JSON 行 + 未知 t：忽略不断线
  raw.send('this is not json{{{');
  raw.send({ t: 'future-unknown-type', data: 1 });
  raw.send({ t: 'ping' });
  await waitFor(() => raw.lines.filter((l) => l.t === 'pong').length >= 2, 'pong after bad json');
  check('非法 JSON / 未知 t 被忽略不断线', !raw.closed);

  // API 侧大帧发送：v2 chunk 分片送达（300KB）；超 chunk 上限（8MB）拒绝 + error
  const errBefore = box1.errors.length;
  const sentChunked = peer1.broadcast({ tag: 'chunked-big', blob: 'y'.repeat(300 * 1024) });
  await waitFor(() => findMsg(box2, 'chunked-big'), 'chunked big delivered');
  check('API 大帧（300KB）chunk 分片送达且内容完整',
    sentChunked === true && findMsg(box2, 'chunked-big').data.blob.length === 300 * 1024);
  const sentOversize = peer1.broadcast({ tag: 'too-big', blob: 'y'.repeat(9 * 1024 * 1024) });
  await sleep(150);
  check('API 超限发送（>8MB）返回 false 并派发 message_too_large',
    sentOversize === false &&
    box1.errors.slice(errBefore).some((e) => e.reason === 'message_too_large'));
  check('超限消息未到达其他成员', !findMsg(box2, 'too-big'));

  // raw bye -> 主机移除并广播 peers
  raw.send({ t: 'bye' });
  await waitFor(() => host.peers().length === 3, 'host removes raw after bye');
  await waitFor(() => peer1.peers().length === 3, 'peers broadcast after bye');
  check('bye 后成员移除并广播 peers', true);
  raw.close();

  // API ping/pong
  let gotPong = false;
  peer1.once('pong', () => { gotPong = true; });
  peer1.ping();
  await waitFor(() => gotPong, 'peer ping pong');
  check('peer ping() 收到 pong', true);

  /* ---------- mDNS：应答组装（白盒）+ 编解码 + 发现 ---------- */
  // 白盒：直接把 PTR 查询喂给主机宣告器，捕获其单播应答并解析校验。
  // （本沙箱禁 UDP 发送 EPERM，线缆级组播无法在此验证，见下方 discover 探测。）
  check('mDNS 宣告器已启动', !!host._mdns);
  if (host._mdns) {
    let captured = null;
    const sock = host._mdns.socket;
    const origSend = sock.send.bind(sock);
    sock.send = (buf, p, addr, cb) => {
      captured = { buf, port: p, address: addr };
      if (cb) cb();
    };
    const query = _dns.buildPacket({
      flags: 0,
      questions: [{ name: '_stardock._tcp.local', type: _dns.DNS_TYPE.PTR, class: 0x8001 }],
    });
    host._onMdnsPacket(query, { address: '192.168.1.9', port: 40000 });
    sock.send = origSend;
    check('mDNS 查询得到应答（QU 单播回查询者）',
      !!captured && captured.address === '192.168.1.9' && captured.port === 40000);
    if (captured) {
      const pkt = _dns.parsePacket(captured.buf);
      const ptr = pkt.answers.find((r) => r.type === _dns.DNS_TYPE.PTR);
      const srv = pkt.additionals.find((r) => r.type === _dns.DNS_TYPE.SRV);
      const txt = pkt.additionals.find((r) => r.type === _dns.DNS_TYPE.TXT);
      const a = pkt.additionals.find((r) => r.type === _dns.DNS_TYPE.A);
      check('mDNS 应答 PTR 指向实例名', !!ptr && /^StarDock-/.test(ptr.target || ''),
        ptr && ptr.target);
      check('mDNS 应答 SRV 端口=TCP 监听端口', !!srv && srv.port === port,
        srv && String(srv.port));
      check('mDNS TXT 含 v=1/room/host 且不含配对码',
        !!txt && txt.txt.v === '1' && txt.txt.room === '测试房间' &&
        txt.txt.host === '主机电脑' && !JSON.stringify(txt.txt).includes(code));
      check('mDNS 应答含 A 记录', !!a && !!a.address);
    }
  }

  // DNS 编解码：含压缩指针的报文解析（真实 Bonjour/Avahi 应答常用压缩）
  {
    const header = Buffer.alloc(12);
    header.writeUInt16BE(0x8400, 2);
    header.writeUInt16BE(1, 4); // qd
    header.writeUInt16BE(1, 6); // an
    const qTail = Buffer.alloc(4);
    qTail.writeUInt16BE(_dns.DNS_TYPE.PTR, 0);
    qTail.writeUInt16BE(1, 2);
    const instance = _dns.encodeName('StarDock-abc123._stardock._tcp.local');
    const aTail = Buffer.alloc(10);
    aTail.writeUInt16BE(_dns.DNS_TYPE.PTR, 0);
    aTail.writeUInt16BE(1, 2);
    aTail.writeUInt32BE(120, 4);
    aTail.writeUInt16BE(instance.length, 8);
    const packet = Buffer.concat([
      header, _dns.encodeName('_stardock._tcp.local'), qTail,
      Buffer.from([0xc0, 0x0c]), aTail, instance, // 名字压缩指针 -> 问题区
    ]);
    const parsed = _dns.parsePacket(packet);
    check('DNS 解析支持名字压缩指针',
      parsed.answers.length === 1 &&
      parsed.answers[0].name === '_stardock._tcp.local' &&
      parsed.answers[0].target === 'StarDock-abc123._stardock._tcp.local');
  }

  // discover 端到端：先探测本机 UDP 发送是否被沙箱禁止。
  // 被禁（EPERM）时记 WARN 跳过；真机/正常网络下必须找到房间（硬断言）。
  const udpBlocked = await new Promise((resolve) => {
    const s = dgram.createSocket('udp4');
    s.on('error', () => { try { s.close(); } catch (_) {} resolve(true); });
    s.bind(0, () => {
      s.send(Buffer.from('probe'), 5353, '224.0.0.251', (err) => {
        try { s.close(); } catch (_) {}
        resolve(!!err);
      });
    });
  });
  const browser = createLan({ deviceName: '浏览者', deviceId: 'browser-1' });
  collect(browser);
  const rooms = await browser.discover(2500);
  console.log('discover:', JSON.stringify(rooms.map((r) => ({
    room: r.room, host: r.host, address: r.address, port: r.port, v: r.v,
  }))));
  const foundRoom = rooms.find((r) => r.port === port);
  if (!foundRoom && udpBlocked) {
    warned++;
    console.log('  WARN mDNS discover 端到端跳过：本机 UDP 发送被禁（EPERM，沙箱限制），' +
      '需在真机局域网验证；手动 IP 加入已验证可用');
  } else {
    check('mDNS discover 找到房间（SRV 端口正确）', !!foundRoom, 'rooms=' + rooms.length);
    if (foundRoom) {
      check('mDNS discover 解析出地址/房间/主机名',
        !!foundRoom.address && foundRoom.room === '测试房间' && foundRoom.host === '主机电脑');
    }
  }

  /* ---------- 同 id 重连替换 ---------- */
  const peer1b = createLan({ deviceName: '手机一（重连）', deviceId: 'peer-1111' });
  const box1b = collect(peer1b);
  await peer1b.join({ host: '127.0.0.1', port, code });
  await waitFor(() => host.peers().length === 3, 'replace keeps count');
  await waitFor(() => peer1.state().role === 'none', 'old connection closed');
  check('同 id 重连替换旧连接，成员不重复', host.peers().filter((p) => p.id === 'peer-1111').length === 1);
  host.broadcast({ tag: 'after-replace' });
  await waitFor(() => findMsg(box1b, 'after-replace'), 'new conn receives');
  check('重连后的新连接可收消息', true);

  /* ---------- 离开 / 解散 ---------- */
  await peer2.leave();
  await waitFor(() => host.peers().length === 2, 'host sees peer2 leave');
  await waitFor(() => peer1b.peers().length === 2, 'peer1b sees peer2 leave');
  check('peer leave 后主机与剩余成员更新 peers', true);
  check('leave 后 state=none / peers 空', peer2.state().role === 'none' && peer2.peers().length === 0);

  await host.leave();
  await waitFor(() => peer1b.state().role === 'none', 'peer sees host leave');
  check('主机 leave（bye 解散）后 peer 回到未连接',
    peer1b.state().connected === false && peer1b.peers().length === 0);
  check('主机 leave 后 state=none', host.state().role === 'none');

  /* ---------- 第二房间：reject 变体 / room_full / 配对码限流 ---------- */
  const host2 = createLan({
    deviceName: '主机二', deviceId: 'host2-0001', maxPeers: 2,
  });
  collect(host2);
  const h2 = await host2.host('小房间', { announce: false });

  const rawV = rawClient(h2.port);
  rawV.send({ t: 'hello', v: 2, code: h2.code, name: '旧版本', id: 'raw-v2' });
  const rejV = await rawV.waitLine((l) => l.t === 'reject', 'bad_version reject');
  check('reject bad_version', rejV.reason === 'bad_version');
  rawV.close();

  const rawH = rawClient(h2.port);
  rawH.send({ t: 'hello', v: 1, code: h2.code, name: '缺 id' });
  const rejH = await rawH.waitLine((l) => l.t === 'reject', 'bad_hello reject');
  check('reject bad_hello（缺 id）', rejH.reason === 'bad_hello');
  rawH.close();

  const rawN = rawClient(h2.port);
  rawN.send({ t: 'msg', data: { tag: 'pre-hello' } });
  await waitFor(() => rawN.closed, 'pre-hello disconnect');
  check('握手前非 hello 直接断开', rawN.closed && !rawN.lines.some((l) => l.t === 'welcome'));
  rawN.close();

  const peerA = createLan({ deviceName: 'A', deviceId: 'peer-a' });
  collect(peerA);
  await peerA.join({ host: '127.0.0.1', port: h2.port, code: h2.code });
  const peerB = createLan({ deviceName: 'B', deviceId: 'peer-b' });
  collect(peerB);
  let fullErr = null;
  try {
    await peerB.join({ host: '127.0.0.1', port: h2.port, code: h2.code });
  } catch (e) { fullErr = e; }
  check('reject room_full（上限含主机）', !!fullErr && fullErr.reason === 'room_full',
    fullErr && fullErr.message);
  await peerA.leave();
  await waitFor(() => host2.peers().length === 1, 'host2 empty again');

  // 配对码限流：连续 5 次失败后冷却，冷却期内正确码也拒
  const wrong2 = h2.code === '0000' ? '0001' : '0000';
  let badCount = 0;
  for (let i = 0; i < 5; i++) {
    const p = createLan({ deviceName: '爆破' + i, deviceId: 'brute-' + i });
    collect(p);
    try {
      await p.join({ host: '127.0.0.1', port: h2.port, code: wrong2 });
    } catch (e) {
      if (e.reason === 'bad_code') badCount++;
    }
  }
  check('连续 5 次错误配对码均 bad_code', badCount === 5, 'badCount=' + badCount);
  const peerC = createLan({ deviceName: 'C', deviceId: 'peer-c' });
  collect(peerC);
  let coolErr = null;
  try {
    await peerC.join({ host: '127.0.0.1', port: h2.port, code: h2.code });
  } catch (e) { coolErr = e; }
  check('限流冷却期内正确码也被拒 rate_limited（30s 冷却）', !!coolErr && coolErr.reason === 'rate_limited');
  await host2.leave();

  /* ---------- 第三房间：hello 超时 / 无换行超限断开 ---------- */
  const host3 = createLan({
    deviceName: '主机三', deviceId: 'host3-0001', helloTimeoutMs: 300,
  });
  collect(host3);
  const h3 = await host3.host('超时房间', { announce: false });

  const rawT = rawClient(h3.port); // 连上但不发 hello
  await waitFor(() => rawT.closed, 'hello timeout close', 2000);
  check('hello 超时（测试配置 300ms，协议默认 5s）被断开', rawT.closed);
  rawT.close();

  const rawBig = rawClient(h3.port);
  rawBig.send({ t: 'hello', v: 1, code: h3.code, name: '大包', id: 'raw-big' });
  await rawBig.waitLine((l) => l.t === 'welcome', 'rawBig welcome');
  rawBig.socket.write('z'.repeat(600 * 1024)); // 无换行持续增长超 2×上限
  await waitFor(() => rawBig.closed, 'oversize buffer disconnect', 2000);
  check('缓冲无换行持续增长超限（>512KB）被断开', rawBig.closed);
  rawBig.close();
  await host3.leave();

  console.log(`\n结果：${passed} passed, ${failed} failed, ${warned} warned`);
  process.exit(failed ? 1 : 0);
}

main().catch((e) => {
  console.error('测试异常：', e);
  process.exit(1);
});
