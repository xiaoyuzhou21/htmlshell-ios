// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/**
 * 星坞 StarDock LAN v2 向量与集成测试（桌面）：
 * 密钥派生固定向量 / 加密帧往返 / 重放拒绝 / seq 补发·去重·need_snapshot /
 * chunk 重组 / encOnly / 明文旧端 / DevPush 已收分片位图续传 + HTTP Range。
 * 运行：node test/lan-v2-test.js（全部通过退出码 0）
 *
 * 固定向量（三端对齐基准，见文件头 VECTOR 常量）：
 *   clientPriv=0x01×32 hostPriv=0x02×32（P-256）
 *   psk=101112…1f（16B）clientNonce=000102…0f hostNonce=f0e1d2…0f
 *   HKDF-SHA256(ikm=shared||psk, salt=clientNonce||hostNonce,
 *               info="stardock-lan-v2/c2h"|"/h2c", L=32)
 */
const net = require('net');
const http = require('http');
const crypto = require('crypto');
const { createLan, CAPS, _internals } = require('../lan');
const dp = require('../devpush.js');
const shared = require('../shared.js');
const {
  deriveEncKeys, encSeal, encOpen, encHelloField, parseEncField,
  makeChunkReassembler, makeReplayLog, normalizeSecret,
} = _internals;

let passed = 0;
let failed = 0;
function check(name, cond, extra) {
  if (cond) { passed++; console.log('  PASS ' + name); }
  else { failed++; console.log('  FAIL ' + name + (extra ? '  -- ' + extra : '')); }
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
function collect(lan) {
  const box = { messages: [], errors: [], syncs: [], states: [] };
  lan.on('message', (m) => box.messages.push(m));
  lan.on('error', (e) => box.errors.push(e));
  lan.on('sync', (s) => box.syncs.push(s));
  lan.on('state', (s) => box.states.push(s));
  return box;
}
const findMsg = (box, tag) => box.messages.find((m) => m.data && m.data.tag === tag);

/** 原始 TCP 客户端（可手动做 enc 握手、重放帧、抓包断言）。 */
function rawClient(port) {
  const socket = net.createConnection({ host: '127.0.0.1', port });
  socket.setEncoding('utf8');
  const lines = [];
  const rawLines = [];
  let buf = '';
  let closed = false;
  socket.on('data', (chunk) => {
    buf += chunk;
    let i;
    while ((i = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, i);
      buf = buf.slice(i + 1);
      if (line.trim()) {
        rawLines.push(line);
        try { lines.push(JSON.parse(line)); } catch (_) { lines.push({ _raw: line }); }
      }
    }
  });
  socket.on('close', () => { closed = true; });
  socket.on('error', () => {});
  return {
    socket, lines, rawLines,
    get closed() { return closed; },
    send(obj) { socket.write((typeof obj === 'string' ? obj : JSON.stringify(obj)) + '\n'); },
    async waitLine(pred, label) { return waitFor(() => lines.find(pred), label || 'raw line'); },
    close() { try { socket.destroy(); } catch (_) {} },
  };
}

/* ================= 固定向量 ================= */
const VECTOR = {
  clientPriv: '01'.repeat(32),
  hostPriv: '02'.repeat(32),
  clientPubB64: 'BG/wO5SSQc4drdQ1GeaWDgqFtBppoFwygQOqK84VlMoWPE91OlW/AdxT9sCwx+7ni0DG/30lqW4igrmJzvccFEo=',
  hostPubB64: 'BFUPRxAD89+Xw99QaseX9nIfsaH7e49vg9IkSYplyI4kE2CT1wEuUJpzcVy9CwCjzA/0tcAbP/oZarH7MnA2uOY=',
  sharedHex: 'eb459a6b30d70eb4c0ddcd34ea96ed59e8f8d1843c22dd895ab603aa13d9a81d',
  pskHex: '101112131415161718191a1b1c1d1e1f',
  pskB64url: 'EBESExQVFhcYGRobHB0eHw',
  clientNonceHex: '000102030405060708090a0b0c0d0e0f',
  hostNonceHex: 'f0e1d2c3b4a5968778695a4b3c2d1e0f',
  qrC2h: '8f191bd418f01352564cf3cd843fc5055fadf6726ff858627307b3d26a14fd3c',
  qrH2c: 'f82a3348de9eb9078da51066700cb5905203829ecdef792f58071662a5ea24d9',
  codeC2h: '5904d41d048c62183fee129a81a78d93aae836b20c0ecd1b72c05480a7379df2',
  codeH2c: '91a1f2294b1f1955b4bf5bad17dc36e35bf10ca2cd87ac205800b9418f7a9868',
  framePlaintext: '{"t":"msg","data":{"hello":"stardock"},"from":"client-1"}',
  frameCounter: 1,
  frameD: 'AAAAAAAAAAAAAAABGaaJE86mDcPwGsc40o486puzM6A2nBYUa29JisJSz7PjGKjG3Z4Im/b1tkggG6sWqlk19Wb8gw/uy+UXfFo+WfJqLi6Tc15RZw==',
};

function ephFromPriv(privHex) {
  const ecdh = crypto.createECDH('prime256v1');
  ecdh.setPrivateKey(Buffer.from(privHex, 'hex'));
  return ecdh;
}
/** 手写 HKDF-SHA256（独立于 crypto.hkdfSync，交叉验证派生）。 */
function hkdfManual(ikm, salt, info, length) {
  const prk = crypto.createHmac('sha256', salt).update(ikm).digest();
  const out = [];
  let t = Buffer.alloc(0);
  for (let i = 1; Buffer.concat(out).length < length; i++) {
    t = crypto.createHmac('sha256', prk)
      .update(Buffer.concat([t, Buffer.from(info, 'utf8'), Buffer.from([i])])).digest();
    out.push(t);
  }
  return Buffer.concat(out).subarray(0, length);
}

async function main() {
  console.log('== 星坞 StarDock LAN v2 测试 ==');
  check('caps 含 enc/replay-log/chunk',
    ['enc', 'replay-log', 'chunk'].every((c) => CAPS.includes(c)), CAPS.join(','));
  {
    const link = shared.parseJoinLink(
      'stardock://join?host=192.168.1.5&port=54321&code=1234&room=%E6%88%BF%E9%97%B4&s=' +
      VECTOR.pskB64url);
    check('parseJoinLink 解析 host/port/code/s',
      link && link.host === '192.168.1.5' && link.port === 54321 &&
      link.code === '1234' && link.secret === VECTOR.pskB64url);
    check('parseJoinLink 拒绝非 join 链接',
      shared.parseJoinLink('https://example.com') === null &&
      shared.parseJoinLink('stardock://join?code=1234') === null);
  }

  /* ---------- 固定向量：密钥派生 ---------- */
  {
    const client = ephFromPriv(VECTOR.clientPriv);
    const host = ephFromPriv(VECTOR.hostPriv);
    const clientPub = client.getPublicKey(null, 'uncompressed');
    const hostPub = host.getPublicKey(null, 'uncompressed');
    check('向量 clientPub（65B 未压缩）',
      clientPub.length === 65 && clientPub.toString('base64') === VECTOR.clientPubB64);
    check('向量 hostPub（65B 未压缩）', hostPub.toString('base64') === VECTOR.hostPubB64);
    const shared = client.computeSecret(hostPub);
    check('向量 ECDH shared（X 坐标 32B）',
      shared.toString('hex') === VECTOR.sharedHex &&
      host.computeSecret(clientPub).equals(shared));
    const psk = Buffer.from(VECTOR.pskHex, 'hex');
    const cNonce = Buffer.from(VECTOR.clientNonceHex, 'hex');
    const hNonce = Buffer.from(VECTOR.hostNonceHex, 'hex');
    check('向量 psk base64url', psk.toString('base64url') === VECTOR.pskB64url &&
      normalizeSecret(VECTOR.pskB64url).equals(psk));
    const qr = deriveEncKeys(client, hostPub, psk, cNonce, hNonce);
    check('向量 qr c2h', qr.c2h.toString('hex') === VECTOR.qrC2h, qr.c2h.toString('hex'));
    check('向量 qr h2c', qr.h2c.toString('hex') === VECTOR.qrH2c, qr.h2c.toString('hex'));
    const code = deriveEncKeys(host, clientPub, null, cNonce, hNonce);
    check('向量 code（无 psk）c2h', code.c2h.toString('hex') === VECTOR.codeC2h);
    check('向量 code（无 psk）h2c', code.h2c.toString('hex') === VECTOR.codeH2c);
    check('房主/加入端派生一致（qr 双向）',
      deriveEncKeys(host, clientPub, psk, cNonce, hNonce).c2h.equals(qr.c2h));
    // 手写 HKDF 交叉验证
    const manual = hkdfManual(Buffer.concat([shared, psk]),
      Buffer.concat([cNonce, hNonce]), 'stardock-lan-v2/c2h', 32);
    check('手写 HKDF 与派生一致', manual.equals(qr.c2h));
    // 加密帧固定向量 + 往返 + 篡改
    const frame = encSeal(qr.c2h, VECTOR.frameCounter, Buffer.from(VECTOR.framePlaintext, 'utf8'));
    check('向量 enc 帧 d（nonce=counter 大端填充）',
      frame.t === 'enc' && frame.n === 1 && frame.d === VECTOR.frameD, frame.d);
    check('enc 帧往返', encOpen(qr.c2h, frame).toString('utf8') === VECTOR.framePlaintext);
    const tampered = { ...frame, d: Buffer.from(frame.d, 'base64').map((b, i) => (i === 20 ? b ^ 1 : b)).toString('base64') };
    check('enc 帧篡改解密失败', encOpen(qr.c2h, tampered) === null);
    check('错 psk 密钥解不开（qr 验证原理）', encOpen(code.c2h, frame) === null);
    check('parseEncField 合法/不支持/畸形',
      !!parseEncField(encHelloField(clientPub, cNonce, 'qr')).eph &&
      parseEncField({ suites: ['X25519'], eph: 'AA==', nonce: 'AA==', auth: 'qr' }).unsupported === true &&
      parseEncField({ suites: ['P256-AES256GCM'], eph: 'AA==', nonce: 'AA==', auth: 'qr' }).invalid === true);
  }

  /* ---------- chunk 重组单元 ---------- */
  {
    const opts = { maxChunkTotal: 128, chunkFragmentBytes: 96 * 1024, maxChunkedBytes: 8 * 1024 * 1024, chunkReassemblyTimeoutMs: 5000 };
    const asm = makeChunkReassembler(opts);
    const payload = JSON.stringify({ t: 'msg', data: { blob: '星'.repeat(50000) } });
    const bytes = Buffer.from(payload, 'utf8');
    const frag = 40000;
    const parts = [];
    for (let i = 0; i * frag < bytes.length; i++) {
      parts.push({ t: 'chunk', id: 'abc', idx: i, total: Math.ceil(bytes.length / frag), data: bytes.subarray(i * frag, (i + 1) * frag).toString('base64') });
    }
    let joined = null;
    for (const p of [...parts].reverse()) { // 乱序到达
      const r = asm.add(p);
      if (r) joined = r;
      asm.add(p); // 重复分片忽略
    }
    check('chunk 乱序+重复重组完整', joined === payload);
    check('chunk 畸形丢弃（idx 越界/total 超限）',
      asm.add({ t: 'chunk', id: 'x', idx: 5, total: 2, data: 'AA==' }) === null &&
      asm.add({ t: 'chunk', id: 'x', idx: 0, total: 999, data: 'AA==' }) === null);
    asm.clear();
  }

  /* ---------- replay 日志单元 ---------- */
  {
    const log = makeReplayLog({ replayLogMaxEntries: 3, replayLogMaxBytes: 1024 * 1024 });
    for (let i = 1; i <= 5; i++) log.append({ t: 'msg', data: i }, ['a', 'b']);
    check('replay 日志环形淘汰（500 条上限同理）', log.size === 3 && log.lastSeq === 5);
    check('replay canReplay 缺口内/外',
      log.canReplay(2) === true && log.canReplay(1) === false &&
      log.canReplay(5) === true && log.canReplay(9) === false);
    check('replay since 按受众过滤',
      log.since(2, 'a').length === 3 && log.since(2, 'zzz').length === 0);
  }

  /* ---------- 集成：code/qr 加密加入 + 明文旧端 ---------- */
  const host = createLan({ deviceName: '房主', deviceId: 'v2-host' });
  const hostBox = collect(host);
  const { code, port, secret } = await host.host('v2 房间', { announce: false });
  check('host 返回二维码秘密（base64url 16B）',
    typeof secret === 'string' && Buffer.from(secret, 'base64url').length === 16);

  const peerCode = createLan({ deviceName: '码加入', deviceId: 'v2-peer-code' });
  const boxCode = collect(peerCode);
  await peerCode.join({ host: '127.0.0.1', port, code });
  check('code 加入 encMode=code 未验证',
    peerCode.state().encMode === 'code' && peerCode.state().encVerified === false);
  check('房主成员表标注 code 加密',
    host.peers().find((p) => p.id === 'v2-peer-code').enc === 'code');

  const peerQr = createLan({ deviceName: '扫码加入', deviceId: 'v2-peer-qr' });
  const boxQr = collect(peerQr);
  await peerQr.join({ host: '127.0.0.1', port, code, secret });
  check('qr 加入 encMode=qr 已验证',
    peerQr.state().encMode === 'qr' && peerQr.state().encVerified === true);
  await waitFor(() => {
    const p = host.peers().find((x) => x.id === 'v2-peer-qr');
    return p && p.enc === 'qr' && p.encVerified;
  }, 'host marks qr verified');
  check('房主侧 qr 成员验证完成（首个 enc 帧）', true);

  // 错秘密：解不开 welcome → enc_failed，不降明文
  const peerBad = createLan({ deviceName: '错秘密', deviceId: 'v2-peer-bad' });
  collect(peerBad);
  let badErr = null;
  try {
    await peerBad.join({
      host: '127.0.0.1', port, code,
      secret: Buffer.alloc(16, 7).toString('base64url'),
    });
  } catch (e) { badErr = e; }
  check('错二维码秘密 join 失败 enc_failed', !!badErr && badErr.reason === 'enc_failed',
    badErr && badErr.reason);

  // 明文旧端（无 caps/enc）：welcome 明文，房主标注 plain
  const rawOld = rawClient(port);
  rawOld.send({ t: 'hello', v: 1, code, name: '旧手机', id: 'v2-old' });
  const oldWelcome = await rawOld.waitLine((l) => l.t === 'welcome', 'old welcome');
  check('明文旧端可加入（v1 兼容）', oldWelcome.v === 1);
  await waitFor(() => host.peers().some((p) => p.id === 'v2-old' && p.enc === 'plain'),
    'plain member labelled');
  check('房主成员表标注 plain 明文', true);
  host.broadcast({ tag: 'mixed-bcast' });
  await waitFor(() => findMsg(boxCode, 'mixed-bcast') && findMsg(boxQr, 'mixed-bcast'),
    'encrypted peers receive broadcast');
  const oldMsg = await rawOld.waitLine(
    (l) => l.t === 'msg' && l.data && l.data.tag === 'mixed-bcast', 'old receives plaintext');
  check('混合房间广播：加密/明文各得其所 + seq', Number.isInteger(oldMsg.seq) &&
    findMsg(boxQr, 'mixed-bcast').seq === oldMsg.seq);
  rawOld.close();

  /* ---------- 原始 enc 客户端：抓包 / 重放拒绝 / 明文降级拒绝 ---------- */
  {
    const raw = rawClient(port);
    const eph = _internals.generateEph();
    const nonce = crypto.randomBytes(16);
    raw.send({
      t: 'hello', v: 1, code, name: '原始加密', id: 'v2-raw-enc',
      caps: CAPS.slice(), enc: encHelloField(eph.pub, nonce, 'code'),
    });
    const encHello = await raw.waitLine((l) => l.t === 'enc-hello', 'enc-hello');
    const parsed = parseEncField(encHello.enc);
    check('房主 welcome 前回 enc-hello 同结构',
      !!parsed.eph && encHello.enc.suites.includes('P256-AES256GCM') &&
      encHello.enc.auth === 'code');
    const keys = deriveEncKeys(eph.ecdh, parsed.eph, null, nonce, parsed.nonce);
    const welcomeFrame = await raw.waitLine((l) => l.t === 'enc', 'encrypted welcome');
    const welcome = JSON.parse(encOpen(keys.h2c, welcomeFrame).toString('utf8'));
    check('welcome 加密下发（含 caps 交集/seq/enc）',
      welcome.t === 'welcome' && welcome.caps.includes('enc') &&
      Number.isInteger(welcome.seq) && welcome.enc.auth === 'code');
    // 发一帧 enc msg，再原样重放，再发明文 msg（降级），再发 counter 跳跃帧
    const frame1 = encSeal(keys.c2h, 1,
      Buffer.from(JSON.stringify({ t: 'msg', data: { tag: 'raw-enc-1' } }), 'utf8'));
    raw.send(frame1);
    await waitFor(() => findMsg(hostBox, 'raw-enc-1'), 'raw enc msg relayed');
    raw.send(frame1); // 重放同一帧
    raw.send({ t: 'msg', data: { tag: 'raw-plain-inject' } }); // 明文注入
    const frame5 = encSeal(keys.c2h, 5,
      Buffer.from(JSON.stringify({ t: 'msg', data: { tag: 'raw-enc-5' } }), 'utf8'));
    raw.send(frame5); // counter 跳跃（>已收）应接受
    const frame3 = encSeal(keys.c2h, 3,
      Buffer.from(JSON.stringify({ t: 'msg', data: { tag: 'raw-enc-3-stale' } }), 'utf8'));
    raw.send(frame3); // 旧 counter 应拒绝
    await waitFor(() => findMsg(hostBox, 'raw-enc-5'), 'counter jump accepted');
    await sleep(250);
    check('重放帧被拒绝（只收到一次）',
      hostBox.messages.filter((m) => m.data && m.data.tag === 'raw-enc-1').length === 1);
    check('enc 会话明文注入被拒绝', !findMsg(hostBox, 'raw-plain-inject'));
    check('旧 counter 帧被拒绝（防重放）', !findMsg(hostBox, 'raw-enc-3-stale'));
    check('counter 跳跃帧被接受', !!findMsg(hostBox, 'raw-enc-5'));
    // 抓包：enc-hello 之后房主帧全为 enc，应用数据不出现在明文行里
    host.broadcast({ tag: 'wire-secret-tag' });
    await sleep(250);
    const afterEncHello = raw.lines.slice(raw.lines.indexOf(encHello) + 1);
    check('抓包：enc-hello 后全部为 enc 帧',
      afterEncHello.length > 0 && afterEncHello.every((l) => l.t === 'enc'),
      afterEncHello.map((l) => l.t).join(','));
    check('抓包：应用数据不明文出现',
      !raw.rawLines.some((l) => l.includes('wire-secret-tag')));
    raw.close();
  }

  /* ---------- chunk 集成：大 snapshot 定向 + 大广播中继 ---------- */
  {
    const big = '快'.repeat(400000); // 1.2MB UTF-8
    const okSend = host.send({ tag: 'snapshot', blob: big }, 'v2-peer-qr');
    await waitFor(() => findMsg(boxQr, 'snapshot'), 'chunked snapshot delivered', 8000);
    check('大 snapshot（1.2MB）chunk 分片送达完整',
      okSend === true && findMsg(boxQr, 'snapshot').data.blob === big);
    const big2 = 'y'.repeat(500 * 1024);
    peerCode.broadcast({ tag: 'big-bcast', blob: big2 });
    await waitFor(() => findMsg(boxQr, 'big-bcast'), 'chunked broadcast relayed', 8000);
    check('成员大广播经房主 chunk 中继完整',
      findMsg(boxQr, 'big-bcast').data.blob === big2 &&
      findMsg(hostBox, 'big-bcast').data.blob === big2);
  }

  /* ---------- seq 补发：断线 away → resume 带 lastSeq ---------- */
  {
    const peerA = createLan({
      deviceName: '断线者', deviceId: 'v2-peer-a',
      reconnectDelaysMs: [600, 600], // 留出窗口在 away 期间发消息
    });
    const boxA = collect(peerA);
    await peerA.join({ host: '127.0.0.1', port, code, secret });
    host.broadcast({ tag: 'before-drop' });
    await waitFor(() => findMsg(boxA, 'before-drop'), 'A receives before drop');
    const seqBefore = findMsg(boxA, 'before-drop').seq;
    peerA._socket.destroy(); // 模拟意外断线（席位 away 保留）
    await waitFor(() => host.peers().some((p) => p.id === 'v2-peer-a' && p.away), 'A away');
    host.broadcast({ tag: 'missed-1' });
    host.send({ tag: 'missed-dm' }, 'v2-peer-a'); // 定向 away 成员
    peerCode.broadcast({ tag: 'missed-2' });
    host.send({ tag: 'not-for-a' }, 'v2-peer-code'); // 受众不含 A，不应补发给 A
    // 自动重连 resume + lastSeq → 补发
    await waitFor(() => findMsg(boxA, 'missed-1') && findMsg(boxA, 'missed-dm') &&
      findMsg(boxA, 'missed-2'), 'replay after resume', 8000);
    const replayed = boxA.messages.filter((m) => m.replay);
    check('断线补发：缺口消息带 replay 标记按 seq 升序',
      replayed.length === 3 &&
      replayed.every((m, i) => i === 0 || m.seq > replayed[i - 1].seq) &&
      replayed[0].seq > seqBefore,
      JSON.stringify(replayed.map((m) => [m.data.tag, m.seq])));
    check('补发不含他人定向消息', !findMsg(boxA, 'not-for-a'));
    check('补发无重复（before-drop 只一次）',
      boxA.messages.filter((m) => m.data && m.data.tag === 'before-drop').length === 1);
    host.broadcast({ tag: 'after-resume' });
    await waitFor(() => findMsg(boxA, 'after-resume'), 'live after replay');
    check('补发后实时消息 seq 继续单调',
      findMsg(boxA, 'after-resume').seq > replayed[replayed.length - 1].seq);
    await peerA.leave();
  }

  await peerCode.leave();
  await peerQr.leave();
  await host.leave();

  /* ---------- encOnly 房主 ---------- */
  {
    const host2 = createLan({ deviceName: '仅加密房主', deviceId: 'v2-host2' });
    collect(host2);
    const r2 = await host2.host('仅加密', { announce: false, encOnly: true });
    check('encOnly 状态标识', host2.state().encOnly === true);
    const rawPlain = rawClient(r2.port);
    rawPlain.send({ t: 'hello', v: 1, code: r2.code, name: '旧端', id: 'v2-plain-x' });
    const rej = await rawPlain.waitLine((l) => l.t === 'reject', 'enc_required reject');
    check('encOnly 拒绝明文旧端 enc_required', rej.reason === 'enc_required');
    rawPlain.close();
    const peerEnc = createLan({ deviceName: '加密加入', deviceId: 'v2-peer-enc' });
    collect(peerEnc);
    await peerEnc.join({ host: '127.0.0.1', port: r2.port, code: r2.code });
    check('encOnly 房间加密加入正常', peerEnc.state().encMode === 'code');
    await peerEnc.leave();
    await host2.leave();
  }

  /* ---------- need_snapshot：缺口超出日志 ---------- */
  {
    const host3 = createLan({
      deviceName: '小日志房主', deviceId: 'v2-host3', replayLogMaxEntries: 3,
    });
    const host3Box = collect(host3);
    const r3 = await host3.host('小日志', { announce: false });
    const peerB = createLan({
      deviceName: '掉队者', deviceId: 'v2-peer-b', reconnectDelaysMs: [600, 600],
    });
    const boxB = collect(peerB);
    await peerB.join({ host: '127.0.0.1', port: r3.port, code: r3.code });
    host3.broadcast({ tag: 'b-first' });
    await waitFor(() => findMsg(boxB, 'b-first'), 'B first');
    peerB._socket.destroy();
    await waitFor(() => host3.peers().some((p) => p.id === 'v2-peer-b' && p.away), 'B away');
    for (let i = 0; i < 6; i++) host3.broadcast({ tag: 'b-missed-' + i }); // 超出 3 条日志
    await waitFor(() => boxB.syncs.some((s) => s.kind === 'need-snapshot'),
      'peer need-snapshot sync', 8000);
    check('缺口超出日志：加入端触发 need-snapshot sync 钩子', true);
    check('房主侧同步触发 need-snapshot（页面发 snapshot）',
      host3Box.syncs.some((s) => s.kind === 'need-snapshot' && s.peer.id === 'v2-peer-b'));
    host3.broadcast({ tag: 'b-after' });
    await waitFor(() => findMsg(boxB, 'b-after'), 'B receives after need_snapshot');
    check('need_snapshot 后 seq 基线对齐、实时消息不被去重误杀', true);
    await peerB.leave();
    await host3.leave();
  }

  /* ---------- 客户端 seq 去重（伪房主重复下发） ---------- */
  {
    const fake = net.createServer((sock) => {
      sock.setEncoding('utf8');
      let buf = '';
      sock.on('data', (chunk) => {
        buf += chunk;
        if (!buf.includes('\n')) return;
        const hello = JSON.parse(buf.split('\n')[0]);
        buf = '';
        const send = (o) => sock.write(JSON.stringify(o) + '\n');
        // 明文 welcome（伪装旧房主）+ 重复/乱序 seq
        send({
          t: 'welcome', v: 1, id: hello.id, room: '伪房间',
          peers: [
            { id: 'fake-host', name: '伪房主', host: true, away: false },
            { id: hello.id, name: '我', host: false, away: false },
          ],
          host: { id: 'fake-host', name: '伪房主' }, caps: [],
        });
        send({ t: 'msg', data: { tag: 'dup' }, from: 'fake-host', seq: 5 });
        send({ t: 'msg', data: { tag: 'dup' }, from: 'fake-host', seq: 5 }); // 重复
        send({ t: 'msg', data: { tag: 'stale' }, from: 'fake-host', seq: 4 }); // 旧 seq
        send({ t: 'msg', data: { tag: 'next' }, from: 'fake-host', seq: 6 });
      });
      sock.on('error', () => {});
    });
    await new Promise((r) => fake.listen(0, '127.0.0.1', r));
    const peerC = createLan({ deviceName: '去重者', deviceId: 'v2-peer-c' });
    const boxC = collect(peerC);
    await peerC.join({ host: '127.0.0.1', port: fake.address().port, code: '0000' });
    check('旧房主明文会话 encMode=plain 标注', peerC.state().encMode === 'plain');
    await waitFor(() => findMsg(boxC, 'next'), 'dedup next');
    await sleep(150);
    check('客户端按 seq 去重（重复/旧 seq 丢弃）',
      boxC.messages.filter((m) => m.data.tag === 'dup').length === 1 &&
      !findMsg(boxC, 'stale') && findMsg(boxC, 'next').seq === 6);
    await peerC.leave();
    fake.close();
  }

  /* ---------- DevPush 位图续传 ---------- */
  {
    check('位图编解码（LSB 优先）',
      dp.encodeChunkBitmap([0, 2, 9], 10) ===
        Buffer.from([0b00000101, 0b00000010]).toString('base64') &&
      [...dp.decodeChunkBitmap(dp.encodeChunkBitmap([0, 2, 9], 10), 10)].join() === '0,2,9' &&
      dp.missingChunkIndexes(dp.encodeChunkBitmap([0, 2], 5), 5).join() === '1,3,4');
    const chunkSize = 1024;
    const buffer = crypto.randomBytes(chunkSize * 5 - 100); // 5 片，末片不满
    const pkg = {
      projectId: 'p1', name: '续传测试', buffer,
      sha256: crypto.createHash('sha256').update(buffer).digest('hex'),
      manifest: {},
    };
    // 模拟手机：已有第 0、2 片，accept 回 have 位图，只收缺片帧
    const stored = new Map([[0, buffer.subarray(0, chunkSize)],
      [2, buffer.subarray(2 * chunkSize, 3 * chunkSize)]]);
    const receivedIdx = [];
    const server = net.createServer((sock) => {
      let buf = Buffer.alloc(0);
      let head = null;
      sock.on('data', (chunk) => {
        buf = Buffer.concat([buf, chunk]);
        if (!head) {
          const idx = buf.indexOf(10);
          if (idx < 0) return;
          head = JSON.parse(buf.slice(0, idx).toString());
          buf = buf.slice(idx + 1);
          sock.write(JSON.stringify({
            type: 'accept', chunkSize,
            have: dp.encodeChunkBitmap([...stored.keys()],
              Math.ceil(head.size / chunkSize)),
          }) + '\n');
        }
        for (;;) {
          if (buf.length < 8) return;
          const idx = buf.readUInt32BE(0);
          const len = buf.readUInt32BE(4);
          if (buf.length < 8 + len) return;
          const data = buf.subarray(8, 8 + len);
          buf = buf.subarray(8 + len);
          if (idx === 0xffffffff) {
            const whole = Buffer.concat(
              [...stored.keys()].sort((a, b) => a - b).map((i) => stored.get(i)));
            const sha = crypto.createHash('sha256').update(whole).digest('hex');
            sock.end(JSON.stringify({ type: 'done', ok: sha === head.sha256 }) + '\n');
            return;
          }
          receivedIdx.push(idx);
          stored.set(idx, Buffer.from(data));
        }
      });
      sock.on('error', () => {});
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    let progress = 0;
    const result = await dp.pushToPhone(
      { host: '127.0.0.1', port: server.address().port }, pkg,
      { chunkSize, onProgress: (s) => { progress = s; } });
    check('DevPush 位图续传只补缺片且整包校验通过',
      result.ok === true && receivedIdx.join() === '1,3,4', receivedIdx.join());
    check('DevPush 续传进度含已有字节', progress === buffer.length);
    server.close();

    // HTTP Range 断点下载
    const once = await dp.serveOnce(pkg, 60000);
    const portNum = new URL(once.url).port;
    const fetchRange = (range) => new Promise((resolve, reject) => {
      http.get({
        host: '127.0.0.1', port: portNum, path: new URL(once.url).pathname,
        headers: range ? { Range: range } : {},
      }, (res) => {
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => resolve({ status: res.statusCode, body: Buffer.concat(chunks), headers: res.headers }));
      }).on('error', reject);
    });
    const part1 = await fetchRange('bytes=0-999');
    check('serveOnce Range 首段 206', part1.status === 206 &&
      part1.body.equals(buffer.subarray(0, 1000)) &&
      part1.headers['content-range'] === `bytes 0-999/${buffer.length}`);
    const part2 = await fetchRange('bytes=1000-');
    check('serveOnce Range 续下剩余并拼完整', part2.status === 206 &&
      Buffer.concat([part1.body, part2.body]).equals(buffer));
    const gone = await fetchRange(null);
    check('serveOnce 下完后 token 作废 410', gone.status === 410);
    once.close();
  }

  console.log(`\n结果：${passed} passed, ${failed} failed`);
  process.exit(failed ? 1 : 0);
}

main().catch((e) => { console.error(e); process.exit(1); });
