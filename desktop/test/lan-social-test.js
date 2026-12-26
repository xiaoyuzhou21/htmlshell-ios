// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/** 局域网社交化测试：approve 附近批准/熟设备/拉黑、roles 观战大屏手柄、
 *  观战延迟与只读强制、模板、邀请链接 fragment 口径、NFC、回放、排行榜、手柄批处理。 */
const assert = require('assert');
const { createLan } = require('../lan');
const social = require('../lan-social');

let passed = 0;
function ok(cond, name) { assert(cond, name); passed++; console.log('ok -', name); }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
function once(emitter, event, timeoutMs = 4000) {
  return new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error('timeout ' + event)), timeoutMs);
    emitter.once(event, (v) => { clearTimeout(t); resolve(v); });
  });
}

async function main() {
  /* ---- 纯逻辑：模板/邀请/NFC/回放/排行榜/批处理 ---- */
  ok(Object.keys(social.TEMPLATES).length === 6, 'six room templates');
  const opts = social.templateHostOpts('class');
  ok(opts.resumeSeatMs === 600000 && opts.allowApprove === true, 'class template preset');
  const link = social.buildInviteLink({
    host: '192.168.1.5', port: 4321, code: '1234', room: '周五局',
    secret: 'AAAAAAAAAAAAAAAAAAAAAA', template: 'quiz', role: 'spectator', now: 1000000,
  });
  ok(link.includes('#v=1') && !link.split('#')[0].includes('code='), 'invite params only in fragment');
  const parsed = social.parseInviteLink(link, 1000000);
  ok(parsed.ok && parsed.verified && parsed.role === 'spectator' && parsed.template === 'quiz', 'invite round-trip');
  ok(social.parseInviteLink('https://x/invite/?host=192.168.1.5&code=1234#v=1').reason === 'secret_in_query',
    'invite rejects secret in query');
  ok(social.parseInviteLink(link, 1000000 + 3 * 3600 * 1000).reason === 'expired', 'invite expiry');
  ok(social.buildJoinDeepLink(parsed).startsWith('stardock://join?host=192.168.1.5'), 'deep link rebuild');
  const ndef = social.nfcNdefUriRecord(link);
  ok(social.parseNfcNdefUriRecord(ndef) === link, 'NFC NDEF URI round-trip');

  const mem = new Map();
  const lb = social.createLeaderboard({ get: (k) => mem.get(k) || null, set: (k, v) => mem.set(k, v) });
  lb.addResult('quiz', [{ id: 'a', name: '甲', score: 10 }, { id: 'b', name: '乙', score: 7 }]);
  const top = lb.addResult('quiz', [{ id: 'a', name: '甲改名', score: 5 }, { id: 'b', name: '乙', score: 20 }]);
  ok(top[0].id === 'b' && top[0].total === 27 && top[1].games === 2, 'leaderboard cumulative by device id');

  const batches = [];
  const batcher = social.createInputBatcher((f) => { batches.push(f); return true; }, { intervalMs: 20 });
  batcher.push({ k: 'up' }); batcher.push({ k: 'left' });
  await sleep(50);
  ok(batches.length === 1 && batches[0].inputs.length === 2, 'controller input batching');

  /* ---- 协议：approve + roles + 观战延迟/只读 + 回放 ---- */
  const host = createLan({ deviceName: '房主', deviceId: 'host-1' });
  const { code, port } = await host.host('社交测试房', {
    announce: false, allowApprove: true, spectatorDelayMs: 300, template: 'party',
    blockIpMs: 0, // 本测试全部同 loopback IP，关 IP 临时封禁（另有安全测试覆盖）
  });
  ok(code.length === 4 && port > 0, 'host with approve enabled');

  // 附近一键：无码申请 -> 房主批准 -> 入房（加密会话，trust=approve）
  const guest = createLan({ deviceName: '客人', deviceId: 'guest-1', deviceKey: 'guest-key-1' });
  const reqP = once(host, 'join-request');
  const joinP = guest.join({ host: '127.0.0.1', port, approve: true, role: 'controller' });
  const req = await reqP;
  ok(req.name === '客人' && req.role === 'controller' && req.fingerprint.length === 32, 'join-request event');
  ok(host.approveJoin(req.requestId), 'host approves');
  const gst = await joinP;
  ok(gst.selfRole === 'controller' && gst.template === 'party', 'guest joined as controller');
  ok(host.peers().find((p) => p.id === 'guest-1').trust === 'approve', 'trust=approve labelled');
  ok(host.peers().find((p) => p.id === 'guest-1').enc !== 'plain', 'approve join still encrypted');

  // 手柄可发，房主收到
  const msgP = once(host, 'message');
  ok(guest.broadcast({ kind: 'input-batch', inputs: [{ k: 'a' }] }), 'controller can send');
  ok((await msgP).data.kind === 'input-batch', 'host received controller input');

  // 观战：扫码级入房、只读强制、延迟投递
  const spec = createLan({ deviceName: '观战', deviceId: 'spec-1' });
  const sst = await spec.join({ host: '127.0.0.1', port, code, role: 'spectator' });
  ok(sst.selfRole === 'spectator', 'spectator role assigned');
  ok(spec.broadcast({ hack: 1 }) === false, 'spectator send blocked locally');
  host.startRecording();
  const specMsgs = [];
  spec.on('message', (m) => specMsgs.push(m));
  const guestMsgs = [];
  guest.on('message', (m) => guestMsgs.push(m));
  const t0 = Date.now();
  host.broadcast({ kind: 'round', n: 1 });
  await sleep(120);
  ok(guestMsgs.some((m) => m.data.kind === 'round'), 'player receives immediately');
  ok(!specMsgs.some((m) => m.data.kind === 'round'), 'spectator delayed');
  await sleep(400);
  const delayed = specMsgs.find((m) => m.data.kind === 'round');
  ok(delayed && Date.now() - t0 >= 300, 'spectator receives after delay');

  // 房主改角色：观战 -> 玩家后可发
  ok(host.setRole('spec-1', 'player'), 'host setRole');
  await sleep(80);
  ok(spec.state().selfRole === 'player', 'role change pushed to member');
  ok(spec.broadcast({ kind: 'now-player' }), 'ex-spectator can send');

  // 回放导出/解码/播放
  const rec = host.stopRecording();
  ok(rec && rec.events.length >= 2, 'recording captured events');
  const text = host.exportReplay(rec);
  const decoded = social.decodeReplay(text);
  ok(decoded.ok && decoded.header.template === 'party' && decoded.events.length === rec.events.length,
    'replay NDJSON round-trip');
  const played = [];
  const player = social.createReplayPlayer(
    { events: decoded.events.map((e, i) => ({ ...e, ts: i * 10 })) },
    { onMessage: (m) => played.push(m), speed: 100 });
  player.play();
  await sleep(150);
  ok(played.length === decoded.events.length && played[0].replay === true, 'replay player plays stream');

  // 拒绝 + 拉黑 + 熟设备免码
  const stranger = createLan({ deviceName: '陌生人', deviceId: 'stranger-1', deviceKey: 'bad-key' });
  const req2P = once(host, 'join-request');
  const join2P = stranger.join({ host: '127.0.0.1', port, approve: true })
    .then(() => 'joined', (e) => e.reason);
  const req2 = await req2P;
  host.blockDevice(req2.fingerprint);
  ok((await join2P) === 'approval_denied', 'blocked device denied');
  const stranger2 = createLan({ deviceName: '陌生人2', deviceId: 'stranger-2', deviceKey: 'bad-key' });
  const reason = await stranger2.join({ host: '127.0.0.1', port, approve: true })
    .then(() => 'joined', (e) => e.reason);
  ok(reason === 'blocked', 'blocklist persists by fingerprint');

  await guest.leave();
  await sleep(60);
  const guestAgain = createLan({ deviceName: '客人', deviceId: 'guest-1', deviceKey: 'guest-key-1' });
  const gst2 = await guestAgain.join({ host: '127.0.0.1', port, approve: true });
  ok(gst2.connected, 'trusted device rejoins without approval prompt');
  ok(host.peers().find((p) => p.id === 'guest-1').trust === 'trusted', 'trust=trusted labelled');

  // 默认关：未开启 approve 的房拒绝无码申请（不静默降级）
  const host2 = createLan({ deviceName: '房主2', deviceId: 'host-2' });
  const h2 = await host2.host('默认房', { announce: false });
  const late = createLan({ deviceName: '迟到', deviceId: 'late-1' });
  const r2 = await late.join({ host: '127.0.0.1', port: h2.port, approve: true })
    .then(() => 'joined', (e) => e.reason);
  ok(r2 === 'approve_disabled', 'approve off by default');
  // 旧端兼容：只带 code 的普通加入不受影响
  const old = createLan({ deviceName: '旧端', deviceId: 'old-1' });
  ok((await old.join({ host: '127.0.0.1', port: h2.port, code: h2.code })).connected,
    'plain code join unchanged');

  await Promise.allSettled([guestAgain.leave(), spec.leave(), old.leave(), host.leave(), host2.leave()]);
  console.log(`\nlan-social-test: ${passed} passed`);
}

main().then(() => process.exit(0), (e) => { console.error(e); process.exit(1); });
