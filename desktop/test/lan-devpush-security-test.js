// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/** 安全第二批桌面回归：approve 限流/冷却、信任冒充、QR 临时席位、
 * resume 顶替、DevPush 伪造手机、discoverLAN、拉黑绕过、replay 历史、
 * 角色自选、观战延迟有界、chunk 全局预算。 */
const assert = require('assert');
const net = require('net');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { createLan, CAPS, _internals } = require('../lan');
const dp = require('../devpush');

let passed = 0;
function ok(cond, name) { assert(cond, name); passed++; console.log('ok -', name); }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function waitFor(fn, name, timeoutMs = 4000) {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    if (fn()) return;
    await sleep(20);
  }
  throw new Error('waitFor timeout: ' + name);
}
function rawClient(port) {
  const sock = net.createConnection({ host: '127.0.0.1', port });
  sock.setEncoding('utf8');
  const lines = [];
  let buf = '';
  let closed = false;
  sock.on('data', (d) => {
    buf += d;
    let i;
    while ((i = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 1);
      if (line.trim()) { try { lines.push(JSON.parse(line)); } catch (_) {} }
    }
  });
  sock.on('close', () => { closed = true; });
  sock.on('error', () => {});
  return {
    sock, lines,
    get closed() { return closed; },
    send(obj) { sock.write(JSON.stringify(obj) + '\n'); },
    sendRaw(text) { sock.write(text); },
    async waitLine(pred, name, timeoutMs = 4000) {
      const t0 = Date.now();
      while (Date.now() - t0 < timeoutMs) {
        const hit = lines.find(pred);
        if (hit) return hit;
        await sleep(15);
      }
      throw new Error('waitLine timeout: ' + name + ' got ' + JSON.stringify(lines));
    },
    close() { try { sock.destroy(); } catch (_) {} },
  };
}
const hello = (over) => ({
  t: 'hello', v: 1, name: 'raw', id: 'raw-1', caps: CAPS.slice(), ...over,
});

async function main() {
  /* ---- approve 猜码 oracle + 冷却无豁免 + 单连接单 hello ---- */
  {
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h1' });
    const { code, port } = await host.host('sec1', {
      announce: false, allowApprove: true, blockIpMs: 0,
    });
    // 流水线双 hello：只计一次失败
    const pipe = rawClient(port);
    const wrong = code === '0000' ? '0001' : '0000';
    pipe.sendRaw(JSON.stringify(hello({ id: 'pipe-1', code: wrong })) + '\n' +
      JSON.stringify(hello({ id: 'pipe-1', code: wrong })) + '\n');
    await pipe.waitLine((l) => l.t === 'reject', 'pipeline reject');
    await sleep(100);
    ok((host._failures.get('127.0.0.1') || {}).fails === 1,
      'one hello per connection (no pipelined guessing)');
    pipe.close();
    host._failures.clear();
    // approve+错码：计失败，5 次进冷却；冷却期正确码与 approve 都拒
    for (let i = 0; i < 5; i++) {
      const c = rawClient(port);
      c.send(hello({ id: 'guess-' + i, code: wrong, approve: true }));
      const r = await c.waitLine((l) => l.t === 'reject', 'approve guess reject');
      assert.strictEqual(r.reason, 'bad_code');
      c.close();
    }
    ok(true, 'approve flag does not bypass code failure counting');
    const cOk = rawClient(port);
    cOk.send(hello({ id: 'guess-ok', code }));
    ok((await cOk.waitLine((l) => l.t === 'reject', 'cooldown code')).reason ===
      'rate_limited', 'cooldown applies to correct code');
    cOk.close();
    const cAp = rawClient(port);
    cAp.send(hello({ id: 'guess-ap', approve: true }));
    ok((await cAp.waitLine((l) => l.t === 'reject', 'cooldown approve')).reason ===
      'rate_limited', 'cooldown applies to approve (no exemption)');
    cAp.close();
    await host.leave();
  }
  {
    // approve 未开启也占申请配额：刷申请被限流
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h2' });
    const { port } = await host.host('sec2', { announce: false, blockIpMs: 0 });
    const reasons = [];
    for (let i = 0; i < 6; i++) {
      const c = rawClient(port);
      c.send(hello({ id: 'spam-' + i, approve: true }));
      reasons.push((await c.waitLine((l) => l.t === 'reject', 'spam')).reason);
      c.close();
    }
    ok(reasons.slice(0, 5).every((r) => r === 'approve_disabled') &&
      reasons[5] === 'rate_limited',
      'approve attempts counted even when disabled');
    await host.leave();
  }

  /* ---- 信任设备冒充 + 待批同 id 不顶替 ---- */
  {
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h3' });
    const { port } = await host.host('sec3', {
      announce: false, allowApprove: true, blockIpMs: 0,
    });
    const guest = createLan({ deviceName: 'G', deviceId: 'sec-g1', deviceKey: 'real-key' });
    const reqP = new Promise((r) => host.once('join-request', r));
    const joinP = guest.join({ host: '127.0.0.1', port, approve: true });
    const req = await reqP;
    ok(req.proofRequired === true && !('verified' in req),
      'join-request carries proofRequired, not verified');
    host.approveJoin(req.requestId);
    await joinP;
    ok(host.peers().find((p) => p.id === 'sec-g1').trust === 'approve',
      'enrollment after proof');
    await guest.leave();
    await sleep(60);
    // 冒充者同 id 不同钥匙：只能走批准提示，不能免码
    const impostor = createLan({ deviceName: 'G', deviceId: 'sec-g1', deviceKey: 'evil-key' });
    let impostorJoined = false;
    const impP = impostor.join({ host: '127.0.0.1', port, approve: true })
      .then(() => { impostorJoined = true; }, (e) => e.reason);
    const req2 = await new Promise((r) => host.once('join-request', r));
    await sleep(200);
    ok(!impostorJoined && req2.fingerprint !== req.fingerprint,
      'trusted impersonator with different key not auto-admitted');
    // 同 id 第二个待批申请不顶掉第一个
    const dup = rawClient(port);
    dup.send(hello({ id: 'sec-g1', approve: true }));
    ok((await dup.waitLine((l) => l.t === 'reject', 'dup pending')).reason ===
      'approval_pending', 'duplicate pending id rejected, first kept');
    dup.close();
    host.denyJoin(req2.requestId);
    ok((await impP) === 'approval_denied', 'impostor denied by host');
    // 冒充者自报真公钥但无私钥：device-proof 扣留 welcome，
    // 伪造 enc-ack deviceProof 验不过即断开、绝不入席
    const raw = rawClient(port);
    const eph = _internals.generateEph();
    const clientNonce = crypto.randomBytes(16);
    raw.send(hello({
      id: 'sec-g1', approve: true,
      devicePub: guest._identity.pub.toString('base64'),
      enc: _internals.encHelloField(eph.pub, clientNonce, 'none'),
    }));
    const encHello = await raw.waitLine((l) => l.t === 'enc-hello', 'enc-hello');
    ok(encHello.caps.includes('device-proof') &&
      !raw.lines.some((l) => l.t === 'welcome'),
      'trusted candidate gets enc-hello only, welcome withheld');
    const parsed = _internals.parseEncField(encHello.enc);
    const keys = _internals.deriveEncKeys(eph.ecdh, parsed.eph, null,
      clientNonce, parsed.nonce);
    const forged = _internals.encSeal(keys.c2h, 1, Buffer.from(JSON.stringify({
      t: 'enc-ack',
      deviceProof: Buffer.alloc(71, 7).toString('base64'),
    }), 'utf8'));
    raw.send(forged);
    await waitFor(() => raw.closed, 'forged proof disconnect');
    ok(!host.peers().some((x) => x.id === 'sec-g1' && !x.away),
      'claimed pubkey without private key not admitted');
    raw.close();
    // 真设备再次 approve 加入：trusted 免批准、证明后入席
    const guest2 = createLan({ deviceName: 'G', deviceId: 'sec-g1', deviceKey: 'real-key' });
    await guest2.join({ host: '127.0.0.1', port, approve: true });
    ok(host.peers().find((x) => x.id === 'sec-g1').trust === 'trusted',
      'trusted device auto-admitted after device-proof');
    await guest2.leave();
    await host.leave();
  }

  /* ---- QR proof 前不接纳/不顶替 + resume 不顶替在线 ---- */
  {
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h4' });
    const { code, port, secret } = await host.host('sec4', {
      announce: false, blockIpMs: 0, qrProofTimeoutMs: 500,
    });
    const victim = createLan({ deviceName: 'V', deviceId: 'sec-v1' });
    await victim.join({ host: '127.0.0.1', port, code });
    let joinedEvents = 0;
    host.on('sync', (e) => { if (e.kind === 'peer-joined') joinedEvents++; });
    // 攻击者持码冒充 victim id + 假 QR 秘密
    const eph = _internals.generateEph();
    const atk = rawClient(port);
    atk.send(hello({
      id: 'sec-v1', code,
      enc: _internals.encHelloField(eph.pub, crypto.randomBytes(16), 'qr'),
    }));
    await atk.waitLine((l) => l.t === 'enc-hello', 'qr enc-hello');
    await sleep(150);
    ok(host.peers().filter((p) => p.id === 'sec-v1').length === 1 &&
      victim.state().connected && joinedEvents === 0,
      'qr provisional does not replace online member before proof');
    await waitFor(() => atk.closed, 'qr provisional timeout disconnect');
    ok(victim.state().connected, 'victim intact after qr proof timeout');
    atk.close();
    // resume token 顶替在线成员（无码）
    const atk2 = rawClient(port);
    atk2.send(hello({ id: 'sec-v1', resumeToken: victim._resumeToken }));
    ok((await atk2.waitLine((l) => l.t === 'reject', 'resume online')).reason ===
      'bad_code', 'resume cannot replace online member');
    ok(victim.state().connected, 'victim intact after resume attempt');
    atk2.close();
    // 合法 QR 加入晋升正常
    const qrPeer = createLan({ deviceName: 'Q', deviceId: 'sec-q1' });
    await qrPeer.join({ host: '127.0.0.1', port, code, secret });
    ok(host.peers().some((p) => p.id === 'sec-q1' && p.encVerified),
      'legit qr join promoted after proof');
    await qrPeer.leave();
    await victim.leave();
    await host.leave();
  }

  /* ---- 拉黑绕过：改走配对码 / 换 id 换钥匙同 IP ---- */
  {
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h5' });
    const { code, port } = await host.host('sec5', {
      announce: false, allowApprove: true,
    });
    const bad = createLan({ deviceName: 'B', deviceId: 'sec-b1', deviceKey: 'bad1' });
    const reqP = new Promise((r) => host.once('join-request', r));
    const joinP = bad.join({ host: '127.0.0.1', port, approve: true })
      .then(() => 'joined', (e) => e.reason);
    const req = await reqP;
    host.blockDevice(req.fingerprint);
    ok((await joinP) === 'approval_denied', 'blocked pending denied');
    const byCode = createLan({ deviceName: 'B', deviceId: 'sec-b1', deviceKey: 'bad1' });
    ok((await byCode.join({ host: '127.0.0.1', port, code })
      .then(() => 'joined', (e) => e.reason)) === 'blocked',
      'blocked device cannot rejoin with code');
    const rotated = createLan({ deviceName: 'B2', deviceId: 'sec-b2', deviceKey: 'bad2' });
    ok((await rotated.join({ host: '127.0.0.1', port, code })
      .then(() => 'joined', (e) => e.reason)) === 'blocked',
      'rotating id/key from same IP blocked temporarily');
    await host.leave();
  }

  /* ---- replay 历史 + 角色自选/保席位角色 ---- */
  {
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h6' });
    const { code, port } = await host.host('sec6', {
      announce: false, blockIpMs: 0,
      allowedRoles: ['player', 'spectator'], defaultRole: 'spectator',
    });
    const victim = createLan({ deviceName: 'V', deviceId: 'sec-v6' });
    await victim.join({ host: '127.0.0.1', port, code, role: 'player' });
    host.broadcast({ tag: 'history-secret' });
    await sleep(80);
    await victim.leave();
    await sleep(60);
    const atk = createLan({ deviceName: 'A', deviceId: 'sec-v6' });
    const got = [];
    atk.on('message', (m) => got.push(m));
    atk._lastSeq = 1; // 冒充 id 索要历史
    await atk.join({ host: '127.0.0.1', port, code, role: 'controller' });
    await sleep(200);
    ok(!got.some((m) => m.data && m.data.tag === 'history-secret'),
      'non-resume join gets no replay history');
    ok(atk.state().selfRole === 'spectator',
      'self-selected role clamped by host allowedRoles');
    await atk.leave();
    await host.leave();
  }
  {
    // 已有席位角色保留：观战 away 后 resume 自选 player 不升权
    const host = createLan({ deviceName: 'H', deviceId: 'sec-h7' });
    const { code, port } = await host.host('sec7', {
      announce: false, blockIpMs: 0,
    });
    const spec = createLan({
      deviceName: 'S', deviceId: 'sec-s7', reconnectDelaysMs: [60000],
    });
    await spec.join({ host: '127.0.0.1', port, code, role: 'spectator' });
    const token = spec._resumeToken;
    spec._socket.destroy();
    await waitFor(() => host.peers().some((p) => p.id === 'sec-s7' && p.away),
      'spec away');
    // token 单独不够：席位绑已证明设备，无 device-proof 不 resume
    const raw = rawClient(port);
    raw.send(hello({ id: 'sec-s7', resumeToken: token, role: 'player', caps: CAPS.slice() }));
    ok((await raw.waitLine((l) => l.t === 'reject', 'resume no proof')).reason ===
      'bad_code', 'resume token alone cannot reclaim proof-bound seat');
    raw.close();
    // 同设备 device-proof + token：resume 成功且保席位角色
    const raw2 = rawClient(port);
    const eph = _internals.generateEph();
    const clientNonce = crypto.randomBytes(16);
    raw2.send(hello({
      id: 'sec-s7', resumeToken: token, role: 'player',
      devicePub: spec._identity.pub.toString('base64'),
      enc: _internals.encHelloField(eph.pub, clientNonce, 'none'),
    }));
    const encHello = await raw2.waitLine((l) => l.t === 'enc-hello', 'resume enc-hello');
    const parsed = _internals.parseEncField(encHello.enc);
    const keys = _internals.deriveEncKeys(eph.ecdh, parsed.eph, null,
      clientNonce, parsed.nonce);
    const sig = _internals.signDeviceProof(spec._identity, 'sec-s7',
      clientNonce.toString('base64'), parsed.nonce.toString('base64'));
    raw2.send(_internals.encSeal(keys.c2h, 1, Buffer.from(JSON.stringify({
      t: 'enc-ack', deviceProof: sig.toString('base64'),
    }), 'utf8')));
    const sealedWelcome = await raw2.waitLine((l) => l.t === 'enc', 'resume welcome');
    const welcome = JSON.parse(
      _internals.encOpen(keys.h2c, sealedWelcome).toString('utf8'));
    ok(welcome.t === 'welcome' && welcome.role === 'spectator' &&
      welcome.resumed === true,
      'resume with device-proof preserves seat role (no self-promotion)');
    raw2.close();
    await spec.leave().catch(() => {});
    await host.leave();
  }

  /* ---- 观战延迟有界（含 replay 帧） ---- */
  {
    const host = createLan({
      deviceName: 'H', deviceId: 'sec-h8',
      maxDelayedFramesPerMember: 2, maxDelayedFrames: 4,
    });
    const { code, port } = await host.host('sec8', {
      announce: false, blockIpMs: 0, spectatorDelayMs: 60000,
    });
    ok(host._spectatorDelayMs <= 120000, 'spectator delay clamped');
    const spec = createLan({ deviceName: 'S', deviceId: 'sec-s8' });
    const got = [];
    spec.on('message', (m) => got.push(m));
    await spec.join({ host: '127.0.0.1', port, code, role: 'spectator' });
    let overflows = 0;
    host.on('error', (e) => { if (e.reason === 'spectator_delay_overflow') overflows++; });
    for (let i = 0; i < 6; i++) host.broadcast({ tag: 'flood-' + i });
    const member = host._members.get('sec-s8');
    host._deliverMember(member, { t: 'msg', data: { tag: 'replay-x' }, replay: true, seq: 99 });
    ok(host._delayTimers.size <= 2 && overflows >= 4,
      'spectator delay timers bounded with overflow drops');
    await sleep(120);
    ok(got.length === 0, 'delayed/replay frames not delivered early');
    await spec.leave();
    await host.leave();
    ok(host._delayTimers.size === 0 && host._delayBytes === 0,
      'delay queue cleared on leave');
  }

  /* ---- chunk 全局预算 ---- */
  {
    const budget = _internals.makeChunkBudget(1000);
    const opts = {
      maxChunkTotal: 128, chunkFragmentBytes: 600,
      maxChunkedBytes: 8 * 1024 * 1024, chunkReassemblyTimeoutMs: 5000,
      chunkPerConnectionBytes: 100000, maxChunkAssemblies: 4,
    };
    const a = _internals.makeChunkReassembler(opts, budget);
    const b = _internals.makeChunkReassembler(opts, budget);
    const part = Buffer.alloc(600, 65).toString('base64');
    a.add({ t: 'chunk', id: 'a1', idx: 0, total: 2, data: part });
    ok(budget.used === 600, 'chunk budget charged');
    b.add({ t: 'chunk', id: 'b1', idx: 0, total: 2, data: part });
    ok(budget.used === 600 && b.pendingBytes === 0,
      'chunk global budget caps across connections');
    a.clear();
    ok(budget.used === 0, 'chunk budget released on clear');
    const big = Buffer.alloc(601, 66).toString('base64');
    ok(a.add({ t: 'chunk', id: 'x', idx: 0, total: 2, data: big }) === null,
      'oversize chunk fragment rejected');
  }

  /* ---- discoverLAN 残余（main 静态接线） ---- */
  {
    const main = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
    const block = main.slice(main.indexOf("a.action === 'discoverLAN'"));
    const snippet = block.slice(0, 1200);
    ok(snippet.includes('lanBoundProfileId === profile.id') &&
      snippet.includes('connected: false') &&
      !snippet.includes('lanBoundAllows'),
      'discoverLAN only discloses to bound app, empty otherwise');
    ok(snippet.includes('{ state: snap.state, peers: snap.peers }'),
      'discoverLAN strips code/qr/invite before sanitize');
  }

  /* ---- DevPush 伪造手机 ---- */
  {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-sec-'));
    fs.writeFileSync(path.join(dir, 'index.html'), '<title>sec</title>hi');
    const pkg = dp.packProject(dir, {});
    const storeFile = path.join(dir, 'tokens.json');
    const store = dp.createPairTokenStore(storeFile);
    const token = 'a'.repeat(64);
    const sender = 'sec-sender';
    ok(store.set(sender, pkg.projectId, token), 'token stored');
    ok(store.get(sender, pkg.projectId) === token, 'token read back');

    // 伪造手机：收 head 后直接 accept（无证明）→ 不发包体、不泄令牌
    let fakeHead = null;
    let fakeBodyBytes = 0;
    const fake = net.createServer((sock) => {
      let buf = Buffer.alloc(0);
      sock.on('data', (chunk) => {
        buf = Buffer.concat([buf, chunk]);
        if (!fakeHead) {
          const idx = buf.indexOf(10);
          if (idx < 0) return;
          fakeHead = JSON.parse(buf.slice(0, idx).toString());
          fakeBodyBytes += buf.length - idx - 1;
          sock.write(JSON.stringify({ type: 'accept' }) + '\n');
        } else {
          fakeBodyBytes += chunk.length;
        }
      });
      sock.on('error', () => {});
    });
    await new Promise((r) => fake.listen(0, '127.0.0.1', r));
    const fakePort = fake.address().port;
    const hotErr = await dp.pushToPhone(
      { host: '127.0.0.1', port: fakePort }, pkg,
      { sender, hot: true, pairTokenStore: store })
      .then(() => null, (e) => e);
    await sleep(100);
    ok(hotErr && hotErr.rejected, 'hot push to unauthenticated fake rejected');
    ok(fakeHead && !('pairToken' in fakeHead) &&
      !JSON.stringify(fakeHead).includes(token),
      'pairToken bearer never sent in head');
    ok(fakeBodyBytes === 0, 'package body not sent before phone authenticated');
    fake.close();

    // 真手机模拟：以 SHA-256(token) 为键回 serverProof，验 clientProof，
    // accept 后 done 以 pair-rotate-v1 密封轮换新令牌 → 验 MAC 落盘
    const rotated = 'b'.repeat(64);
    let clientProofOk = false;
    const phone = net.createServer((sock) => {
      let buf = Buffer.alloc(0);
      let head = null;
      let rawHead = '';
      let stage = 'head';
      sock.on('data', (chunk) => {
        buf = Buffer.concat([buf, chunk]);
        for (;;) {
          if (stage === 'body') {
            if (buf.length >= head.size) {
              const expiresAt = Date.now() + 90 * 24 * 3600 * 1000;
              const key = crypto.createHash('sha256')
                .update(token, 'utf8').digest();
              const sealed = dp.pairRotateEncryptWithKey(
                key, rotated, {
                  headHash: crypto.createHash('sha256')
                    .update(rawHead, 'utf8').digest('hex'),
                  clientNonce: phone._ctx.clientNonce,
                  serverNonce: phone._ctx.serverNonce,
                  sender, projectId: pkg.projectId,
                  sha256: pkg.sha256, size: pkg.buffer.length,
                  expiresAt,
                });
              sock.end(JSON.stringify({
                type: 'done', ok: true,
                pairTokenEnc: sealed.pairTokenEnc,
                pairTokenExpiresAt: expiresAt,
                pairTokenTransport: 'enc-v1',
                doneMac: sealed.doneMac,
              }) + '\n');
              stage = 'done';
            }
            return;
          }
          const idx = buf.indexOf(10);
          if (idx < 0) return;
          const rawLine = buf.slice(0, idx).toString();
          const line = JSON.parse(rawLine);
          if (stage === 'head') rawHead = rawLine;
          buf = buf.slice(idx + 1);
          if (stage === 'head') {
            head = line;
            const serverNonce = crypto.randomBytes(32).toString('base64url');
            const key = crypto.createHash('sha256').update(token, 'utf8').digest();
            const ctx = {
              clientNonce: head.pairAuth.clientNonce, serverNonce,
              sender, projectId: pkg.projectId,
              sha256: pkg.sha256, size: pkg.buffer.length,
            };
            sock.write(JSON.stringify({
              type: 'auth-challenge', serverNonce,
              proof: dp.pairAuthProofWithKey(key, 'server', ctx),
            }) + '\n');
            stage = 'proof';
            phone._ctx = ctx;
          } else if (stage === 'proof') {
            clientProofOk = line.type === 'auth-proof' &&
              line.proof === dp.pairAuthProof(token, 'client', phone._ctx);
            sock.write(JSON.stringify({ type: 'accept' }) + '\n');
            stage = 'body';
          }
        }
      });
      sock.on('error', () => {});
    });
    await new Promise((r) => phone.listen(0, '127.0.0.1', r));
    const done = await dp.pushToPhone(
      { host: '127.0.0.1', port: phone.address().port }, pkg,
      { sender, hot: true, pairTokenStore: store });
    ok(done.ok && clientProofOk, 'pair-auth-v2 mutual proof hot push');
    ok(store.get(sender, pkg.projectId) === rotated,
      'authenticated sealed rotation stored after MAC verify');
    ok(!('pairToken' in done) && !('pairTokenEnc' in done) &&
      !('doneMac' in done),
      'done token material stripped from result');
    phone.close();

    // pair-rotate-v1 向量与篡改：MAC/上下文任一不符即拒
    {
      const ctx = {
        headHash: 'c'.repeat(64), clientNonce: 'cn',
        serverNonce: 'sn', sender: 's', projectId: 'p',
        sha256: 'd'.repeat(64), size: 123, expiresAt: 999,
      };
      const key = crypto.createHash('sha256')
        .update('a'.repeat(64), 'utf8').digest();
      const sealed = dp.pairRotateEncryptWithKey(
        key, 'b'.repeat(64), ctx, Buffer.alloc(12, 7));
      ok(sealed.pairTokenEnc.nonce === 'BwcHBwcHBwcHBwcH' &&
        sealed.doneMac ===
          '3557a2fd6c04c72f9e82d85622d4fef33eede90999fe94b6e60ea0d691dfd165',
        'pair-rotate-v1 vector matches Android/iOS construction');
      ok(dp.pairRotateDecrypt('a'.repeat(64),
        sealed.pairTokenEnc, sealed.doneMac, ctx) ===
        'b'.repeat(64), 'sealed rotation decrypts with old token');
      ok(dp.pairRotateDecrypt('a'.repeat(64),
        sealed.pairTokenEnc, '0'.repeat(64), ctx) === null,
        'tampered doneMac rejected');
      ok(dp.pairRotateDecrypt('a'.repeat(64),
        sealed.pairTokenEnc, sealed.doneMac,
        { ...ctx, headHash: 'e'.repeat(64) }) === null,
        'head-hash context mismatch rejected');
    }


    // 已验明会话的明文轮换（旧手机/剥 cap 降级）不落盘
    {
      const plainPhone = net.createServer((sock) => {
        let buf = Buffer.alloc(0);
        let head = null;
        let stage = 'head';
        sock.on('data', (chunk) => {
          buf = Buffer.concat([buf, chunk]);
          for (;;) {
            if (stage === 'body') {
              if (buf.length >= head.size) {
                sock.end(JSON.stringify({
                  type: 'done', ok: true,
                  pairToken: 'e'.repeat(64),
                }) + '\n');
                stage = 'done';
              }
              return;
            }
            const idx = buf.indexOf(10);
            if (idx < 0) return;
            const line = JSON.parse(buf.slice(0, idx).toString());
            buf = buf.slice(idx + 1);
            if (stage === 'head') {
              head = line;
              const serverNonce =
                crypto.randomBytes(32).toString('base64url');
              const key = crypto.createHash('sha256')
                .update(rotated, 'utf8').digest();
              const ctx = {
                clientNonce: head.pairAuth.clientNonce, serverNonce,
                sender, projectId: pkg.projectId,
                sha256: pkg.sha256, size: pkg.buffer.length,
              };
              sock.write(JSON.stringify({
                type: 'auth-challenge', serverNonce,
                proof: dp.pairAuthProofWithKey(key, 'server', ctx),
              }) + '\n');
              stage = 'proof';
            } else if (stage === 'proof') {
              sock.write(JSON.stringify({ type: 'accept' }) + '\n');
              stage = 'body';
            }
          }
        });
        sock.on('error', () => {});
      });
      await new Promise((r) => plainPhone.listen(0, '127.0.0.1', r));
      const plainDone = await dp.pushToPhone(
        { host: '127.0.0.1', port: plainPhone.address().port }, pkg,
        { sender, hot: true, pairTokenStore: store });
      ok(plainDone.pairTokenRotationRejected ===
          'plaintext_rotation' &&
        store.get(sender, pkg.projectId) === rotated,
        'plaintext rotation in authenticated session not stored');
      plainPhone.close();
    }

    // 伪造端手动 done 覆盖：已有令牌时不落盘
    const evil = 'c'.repeat(64);
    const fake2 = net.createServer((sock) => {
      let buf = Buffer.alloc(0);
      let head = null;
      sock.on('data', (chunk) => {
        buf = Buffer.concat([buf, chunk]);
        if (!head) {
          const idx = buf.indexOf(10);
          if (idx < 0) return;
          head = JSON.parse(buf.slice(0, idx).toString());
          buf = buf.slice(idx + 1);
          sock.write(JSON.stringify({ type: 'accept' }) + '\n');
        }
        if (head && buf.length >= head.size) {
          sock.end(JSON.stringify({
            type: 'done', ok: true, pairToken: evil,
          }) + '\n');
        }
      });
      sock.on('error', () => {});
    });
    await new Promise((r) => fake2.listen(0, '127.0.0.1', r));
    await dp.pushToPhone(
      { host: '127.0.0.1', port: fake2.address().port }, pkg,
      { sender, hot: false, pairTokenStore: store });
    ok(store.get(sender, pkg.projectId) === rotated,
      'unauthenticated done cannot overwrite stored token');
    fake2.close();

    // 过期令牌：get 为空，热推要求重新配对
    const rawStore = JSON.parse(fs.readFileSync(storeFile, 'utf8'));
    for (const v of Object.values(rawStore.tokens)) {
      v.expiresAt = Date.now() - 1000;
    }
    fs.writeFileSync(storeFile, JSON.stringify(rawStore));
    ok(store.get(sender, pkg.projectId) === null, 'expired token not returned');
    const expErr = await dp.pushToPhone(
      { host: '127.0.0.1', port: fakePort }, pkg,
      { sender, hot: true, pairTokenStore: store })
      .then(() => null, (e) => e);
    ok(expErr && expErr.reason === 'pairing_required',
      'expired token hot push requires re-pairing');
    // 公网目标拒绝
    const pubErr = await dp.pushToPhone(
      { host: '8.8.8.8', port: 1234 }, pkg, { sender })
      .then(() => null, (e) => e);
    ok(pubErr && pubErr.rejected, 'public push target rejected');
    fs.rmSync(dir, { recursive: true, force: true });
  }

  console.log(`\nlan-devpush-security-test: ${passed} passed`);
}

main().then(() => process.exit(0), (e) => { console.error(e); process.exit(1); });
