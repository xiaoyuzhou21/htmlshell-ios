// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/*
 * 崩溃审计回归测试（audit-desktop.md / audit-fuzz.md 桌面+tools 部分）
 * 覆盖：materializeSite 原子替换保旧站、profiles 净化+.bak 回退、
 * DevPush 接收上限/绝对截止/打包限额、updates res error/绝对超时/单飞、
 * LAN host 互斥、导入上限、pack-stardock 符号链接/堆栈/上限。
 * 主进程/renderer 的 Electron 侧（异常兜底/render-process-gone/退出落盘）
 * 无 GUI 环境，做静态接线断言（标注 static）。
 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const net = require('net');
const { EventEmitter } = require('events');
const { spawnSync, execFileSync } = require('child_process');
const guards = require('../guards.js');
const devpush = require('../devpush.js');
const updates = require('../updates.js');
const { createLan } = require('../lan.js');

let pass = 0, fail = 0;
async function test(name, fn) {
  try { await fn(); pass++; console.log('ok -', name); }
  catch (e) { fail++; console.log('FAIL -', name, '\n   ', e && e.message); }
}
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-crash-'));
const write = (p, c) => { fs.mkdirSync(path.dirname(p), { recursive: true }); fs.writeFileSync(p, c); };

async function main() {
  /* ---------- profiles.json 净化 + .bak ---------- */
  await test('sanitizeProfiles: [null]/缺entry/穿越id/重复id 丢弃，好条目保留', () => {
    const { profiles, dropped } = guards.sanitizeProfiles([
      null, 'x', [], { id: '../evil', entry: 'index.html' },
      { id: 'ok1', entry: 'index.html', name: '好', source: 'zip' },
      { id: 'ok1', entry: 'index.html' },
      { id: 'ok2' },
      { id: 'ok3', entry: '../index.html' },
      { id: 'ok4', entry: 'sub/page.html', name: 123, source: 'bogus', createdAt: 'x' }
    ]);
    assert.deepStrictEqual(profiles.map((p) => p.id), ['ok1', 'ok4']);
    assert.strictEqual(dropped, 7);
    assert.strictEqual(profiles[1].source, 'html');
    assert.strictEqual(typeof profiles[1].createdAt, 'number');
  });
  await test('sanitizeProfiles: 非数组不抛错', () => {
    assert.deepStrictEqual(guards.sanitizeProfiles('nope').profiles, []);
    assert.deepStrictEqual(guards.sanitizeProfiles(null).profiles, []);
  });
  await test('sanitizeSettings: 数组/错类型/超长回退默认', () => {
    const d = { language: 'auto', theme: 'dark', autoReload: true, deviceName: '', lastPhone: null };
    assert.deepStrictEqual(guards.sanitizeSettings([], d), d);
    const out = guards.sanitizeSettings(
      { language: 'xx', theme: 'light', autoReload: 'yes', deviceName: 'n'.repeat(200),
        lastPhone: { host: '1.2.3.4', port: 99999 } }, d);
    assert.strictEqual(out.language, 'auto');
    assert.strictEqual(out.theme, 'light');
    assert.strictEqual(out.autoReload, true);
    assert.strictEqual(out.deviceName.length, 80);
    assert.strictEqual(out.lastPhone, null);
  });
  await test('writeJsonAtomic+.bak: 主文件损坏回退备份', () => {
    const file = path.join(tmp, 'profiles.json');
    guards.writeJsonAtomic(file, [{ id: 'a' }]);
    guards.writeJsonAtomic(file, [{ id: 'a' }, { id: 'b' }]);
    assert.ok(fs.existsSync(file + '.bak'));
    fs.writeFileSync(file, '{corrupt!!!');
    const r = guards.readJsonWithBak(file, []);
    assert.strictEqual(r.source, 'bak');
    assert.deepStrictEqual(r.value, [{ id: 'a' }, { id: 'b' }]);
    const bad = guards.preserveCorruptFile(file);
    assert.ok(bad && fs.readFileSync(bad, 'utf8') === '{corrupt!!!');
    // 主+备全坏 → fallback，不抛错
    fs.writeFileSync(file + '.bak', 'nope');
    assert.strictEqual(guards.readJsonWithBak(file, []).source, 'fallback');
    assert.strictEqual(guards.readJsonWithBak(path.join(tmp, 'missing.json'), []).source, 'missing');
  });

  /* ---------- materializeSite 原子替换 ---------- */
  const site = path.join(tmp, 'prof', 'site');
  await test('materializeSite: 坏ZIP/无入口更新保旧站', () => {
    write(path.join(tmp, 'good.html'), '<h1>old</h1>');
    assert.strictEqual(guards.materializeSite(site, { kind: 'html', path: path.join(tmp, 'good.html') }), 'index.html');
    write(path.join(tmp, 'bad.zip'), 'not a zip at all........');
    assert.throws(() => guards.materializeSite(site, { kind: 'zip', path: path.join(tmp, 'bad.zip') }));
    assert.strictEqual(fs.readFileSync(path.join(site, 'index.html'), 'utf8'), '<h1>old</h1>');
    const noEntry = path.join(tmp, 'noentry');
    write(path.join(noEntry, 'a.txt'), 'x');
    assert.throws(() => guards.materializeSite(site, { kind: 'folder', path: noEntry }), /入口/);
    assert.strictEqual(fs.readFileSync(path.join(site, 'index.html'), 'utf8'), '<h1>old</h1>');
    // 无 staging/old 残留
    const leftovers = fs.readdirSync(path.dirname(site)).filter((n) => /staging|old-/.test(n));
    assert.deepStrictEqual(leftovers, []);
  });
  await test('materializeSite: 成功更新原子换入新站', () => {
    const folder = path.join(tmp, 'newsite');
    write(path.join(folder, 'index.html'), '<h1>new</h1>');
    write(path.join(folder, 'js/app.js'), '1');
    assert.strictEqual(guards.materializeSite(site, { kind: 'folder', path: folder }), 'index.html');
    assert.strictEqual(fs.readFileSync(path.join(site, 'index.html'), 'utf8'), '<h1>new</h1>');
    assert.ok(fs.existsSync(path.join(site, 'js/app.js')));
  });
  await test('导入上限: code/html/zip 超限在读入前拒绝', () => {
    assert.throws(() => guards.materializeSite(site, { kind: 'code', code: 'x'.repeat(2048) },
      { maxCodeBytes: 1024 }), /过大/);
    write(path.join(tmp, 'big.html'), 'x'.repeat(2048));
    assert.throws(() => guards.materializeSite(site, { kind: 'html', path: path.join(tmp, 'big.html') },
      { maxHtmlBytes: 1024 }), /过大/);
    write(path.join(tmp, 'big.zip'), 'x'.repeat(2048));
    assert.throws(() => guards.materializeSite(site, { kind: 'zip', path: path.join(tmp, 'big.zip') },
      { maxZipBytes: 1024 }), /过大/);
    assert.strictEqual(fs.readFileSync(path.join(site, 'index.html'), 'utf8'), '<h1>new</h1>');
  });
  await test('导入上限: 文件夹数量/总量/深度', () => {
    const many = path.join(tmp, 'many');
    for (let i = 0; i < 5; i++) write(path.join(many, 'f' + i + '.html'), 'x');
    assert.throws(() => guards.materializeSite(site, { kind: 'folder', path: many },
      { maxFolderFiles: 3 }), /数量过多/);
    assert.throws(() => guards.materializeSite(site, { kind: 'folder', path: many },
      { maxFolderBytes: 3 }), /总量过大/);
    const deep = path.join(tmp, 'deep', 'a', 'b', 'c', 'd');
    write(path.join(deep, 'index.html'), 'x');
    assert.throws(() => guards.materializeSite(site, { kind: 'folder', path: path.join(tmp, 'deep') },
      { maxFolderDepth: 2 }), /嵌套太深/);
  });
  await test('导入: 源包含目标拒绝（自我递归）', () => {
    assert.throws(() => guards.materializeSite(site, { kind: 'folder', path: tmp }), /自我递归/);
  });
  await test('导入: FIFO/符号链接跳过不阻塞不跟随', () => {
    const folder = path.join(tmp, 'withfifo');
    write(path.join(folder, 'index.html'), '<h1>fifo</h1>');
    write(path.join(tmp, 'outside-secret.txt'), 'SECRET');
    try { fs.symlinkSync(path.join(tmp, 'outside-secret.txt'), path.join(folder, 'leak.txt')); } catch (e) {}
    let hasFifo = false;
    try { execFileSync('mkfifo', [path.join(folder, 'pipe')]); hasFifo = true; } catch (e) {}
    const entry = guards.materializeSite(site, { kind: 'folder', path: folder });
    assert.strictEqual(entry, 'index.html');
    assert.ok(!fs.existsSync(path.join(site, 'leak.txt')), '符号链接不得跟随');
    if (hasFifo) assert.ok(!fs.existsSync(path.join(site, 'pipe')));
  });

  /* ---------- DevPush ---------- */
  await test('devpush packProject: 总量超限扫描期拒绝 + 符号链接不打包', () => {
    const folder = path.join(tmp, 'dp-proj');
    write(path.join(folder, 'index.html'), '<title>t</title>' + 'x'.repeat(5000));
    assert.throws(() => devpush.packProject(folder, { maxSize: 1024 }), /超过/);
    try { fs.symlinkSync(path.join(tmp, 'outside-secret.txt'), path.join(folder, 'leak.txt')); } catch (e) {}
    const pkg = devpush.packProject(folder, {});
    assert.ok(!pkg.buffer.includes(Buffer.from('SECRET')));
  });
  await test('devpush pushOnce: 无换行洪水超 64KB 断开', async () => {
    const server = net.createServer((sock) => {
      sock.on('data', () => { sock.write(Buffer.alloc(200 * 1024, 0x61)); });
      sock.on('error', () => {});
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    const pkg = { buffer: Buffer.from('x'), name: 't', projectId: 'p', sha256: 's', manifest: null };
    const t0 = Date.now();
    await assert.rejects(
      devpush._internals.pushOnce({ host: '127.0.0.1', port: server.address().port }, pkg,
        { confirmTimeoutMs: 10000 }),
      /响应异常/);
    assert.ok(Date.now() - t0 < 5000, '应在洪水超限时立即断开而非等超时');
    server.close();
  });
  await test('devpush pushOnce: 滴漏数据绝对截止', async () => {
    const server = net.createServer((sock) => {
      const iv = setInterval(() => { try { sock.write('a'); } catch (e) {} }, 30);
      sock.on('close', () => clearInterval(iv));
      sock.on('error', () => clearInterval(iv));
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    const pkg = { buffer: Buffer.from('x'), name: 't', projectId: 'p', sha256: 's', manifest: null };
    const t0 = Date.now();
    await assert.rejects(
      devpush._internals.pushOnce({ host: '127.0.0.1', port: server.address().port }, pkg,
        { confirmTimeoutMs: 250 }),
      /确认超时/);
    assert.ok(Date.now() - t0 < 3000);
    server.close();
  });

  /* ---------- updates ---------- */
  function fakeGet(behavior) {
    return (opts, cb) => {
      const req = new EventEmitter();
      req.destroy = (e) => { if (e) setImmediate(() => req.emit('error', e)); };
      setImmediate(() => {
        const res = new EventEmitter();
        res.statusCode = 200;
        cb(res);
        behavior(res, req);
      });
      return req;
    };
  }
  await test('updates: res error 被接住 reject（不未捕获）', async () => {
    await assert.rejects(
      updates._internals.fetchLatestRelease(5000, fakeGet((res) => res.emit('error', new Error('reset')))),
      /reset/);
  });
  await test('updates: res aborted reject', async () => {
    await assert.rejects(
      updates._internals.fetchLatestRelease(5000, fakeGet((res) => res.emit('aborted'))),
      /aborted/);
  });
  await test('updates: 慢滴漏绝对超时', async () => {
    const t0 = Date.now();
    await assert.rejects(
      updates._internals.fetchLatestRelease(200, fakeGet((res) => {
        const iv = setInterval(() => res.emit('data', Buffer.from('x')), 40);
        setTimeout(() => clearInterval(iv), 2000).unref();
      })),
      /timeout/);
    assert.ok(Date.now() - t0 < 1500);
  });
  await test('updates: assets 非数组/畸形不抛错', () => {
    assert.strictEqual(updates.desktopVersionFromRelease({ assets: { length: 1 } }), null);
    assert.strictEqual(updates.desktopVersionFromRelease({ assets: [null, { name: 42 }] }), null);
    assert.strictEqual(updates.evaluateUpdate('1.0.0', { html_url: 42 }).url, updates.LINKS.releases);
  });
  await test('updates: 并发检查单飞', async () => {
    let calls = 0;
    const fetchFn = () => { calls++; return new Promise((r) => setTimeout(() => r({ assets: [] }), 50)); };
    const [a, b] = await Promise.all([
      updates.checkForUpdate('1.0.0', fetchFn), updates.checkForUpdate('1.0.0', fetchFn)]);
    assert.strictEqual(calls, 1);
    assert.strictEqual(a, b);
  });

  /* ---------- LAN host 互斥 ---------- */
  await test('lan: 双击建房/建房中加入被拒，leave 后可再建', async () => {
    const lan = createLan({ deviceName: 'test', deviceId: 'test-host-1' });
    const first = lan.host('room', { announce: false });
    await assert.rejects(lan.host('room2', { announce: false }), /already connected/);
    await assert.rejects(lan.join({ host: '127.0.0.1', port: 1, code: '0000' }), /already connected/);
    const info = await first;
    assert.ok(info.port > 0 && info.code);
    await lan.leave();
    assert.strictEqual(lan.state().role, 'none');
    const again = await lan.host('room3', { announce: false });
    assert.ok(again.port > 0);
    await lan.leave();
  });
  await test('lan: host 在途 leave 等待后拆房（不复活）', async () => {
    const lan = createLan({ deviceName: 'test', deviceId: 'test-host-2' });
    const hosting = lan.host('room', { announce: false });
    const leaving = lan.leave();
    await hosting.catch(() => {});
    await leaving;
    assert.strictEqual(lan.state().role, 'none');
    assert.strictEqual(lan.state().connected, false);
    // 端口已释放：可重新建房
    const again = await lan.host('room', { announce: false });
    assert.ok(again.port > 0);
    await lan.leave();
  });

  /* ---------- pack-stardock ---------- */
  const packTool = path.join(__dirname, '..', '..', 'tools', 'pack-stardock');
  const runPack = (args) => spawnSync('python3', [packTool, ...args], { encoding: 'utf8', timeout: 30000 });
  const noTraceback = (r) => assert.ok(!/Traceback/.test((r.stdout || '') + (r.stderr || '')),
    '不得输出堆栈: ' + r.stdout + r.stderr);
  await test('pack-stardock: 畸形输入一行错误无堆栈', () => {
    for (const args of [['--check'], ['--check', path.join(tmp, 'missing.stardock')],
                        ['-o'], [path.join(tmp, 'no-such-folder')]]) {
      const r = runPack(args);
      assert.notStrictEqual(r.status, 0, JSON.stringify(args));
      noTraceback(r);
    }
    write(path.join(tmp, 'notzip.stardock'), 'hello');
    const r = runPack(['--check', path.join(tmp, 'notzip.stardock')]);
    assert.strictEqual(r.status, 1);
    noTraceback(r);
  });
  await test('pack-stardock: 符号链接拒绝打包（不外泄）', () => {
    const folder = path.join(tmp, 'pack-proj');
    write(path.join(folder, 'manifest.json'),
      JSON.stringify({ formatVersion: 1, name: 't', entry: 'index.html', permissions: [] }));
    write(path.join(folder, 'index.html'), '<h1>t</h1>');
    let linked = false;
    try { fs.symlinkSync(path.join(tmp, 'outside-secret.txt'), path.join(folder, 'leak.txt')); linked = true; } catch (e) {}
    if (linked) {
      const r = runPack([folder, '-o', path.join(tmp, 'out.stardock')]);
      assert.strictEqual(r.status, 1);
      assert.ok(/符号链接/.test(r.stdout), r.stdout);
      noTraceback(r);
      fs.rmSync(path.join(folder, 'leak.txt'));
    }
    const okRun = runPack([folder, '-o', path.join(tmp, 'out.stardock')]);
    assert.strictEqual(okRun.status, 0, okRun.stdout + okRun.stderr);
    const check = runPack(['--check', path.join(tmp, 'out.stardock')]);
    assert.strictEqual(check.status, 0, check.stdout + check.stderr);
  });
  await test('pack-stardock: 畸形 manifest 语义拒绝无堆栈', () => {
    const cases = [
      { formatVersion: true, name: 't', entry: 'index.html' },
      { formatVersion: 1, name: '  ', entry: 'index.html' },
      { formatVersion: 1, name: 't', entry: 'index.html', permissions: 'camera' },
      { formatVersion: 1, name: 't', entry: 'index.html', permissions: null },
      { formatVersion: 1, name: 't', entry: '..\\evil.html' },
      { formatVersion: 1, name: 't', entry: 'index.html', lan: { supported: [] } }
    ];
    cases.forEach((manifest, i) => {
      const folder = path.join(tmp, 'pack-bad-' + i);
      write(path.join(folder, 'manifest.json'), JSON.stringify(manifest));
      write(path.join(folder, 'index.html'), 'x');
      const r = runPack([folder, '-o', path.join(tmp, 'bad-' + i + '.stardock')]);
      assert.strictEqual(r.status, 1, 'case ' + i + ': ' + r.stdout);
      noTraceback(r);
    });
    // 深嵌套 JSON / 非法 JSON
    const folder = path.join(tmp, 'pack-deep');
    write(path.join(folder, 'manifest.json'), '{"a":'.repeat(5000) + '1' + '}'.repeat(5000));
    write(path.join(folder, 'index.html'), 'x');
    const r = runPack([folder, '-o', path.join(tmp, 'deep.stardock')]);
    assert.strictEqual(r.status, 1);
    noTraceback(r);
  });
  await test('pack-stardock: --check 拒绝重复条目/反斜杠穿越/超大 manifest', () => {
    const mk = (name, entries) => {
      const out = path.join(tmp, name);
      const script = 'import zipfile,sys,json\n' +
        'z=zipfile.ZipFile(sys.argv[1],"w")\n' +
        'for n,d in json.loads(sys.argv[2]): z.writestr(n,d)\n' +
        'z.close()';
      execFileSync('python3', ['-c', script, out, JSON.stringify(entries)]);
      return out;
    };
    const manifest = JSON.stringify({ formatVersion: 1, name: 't', entry: 'index.html', permissions: [] });
    let r = runPack(['--check', mk('dup.stardock',
      [['manifest.json', manifest], ['index.html', 'a'], ['index.html', 'b']])]);
    assert.strictEqual(r.status, 1); assert.ok(/重复/.test(r.stdout), r.stdout); noTraceback(r);
    r = runPack(['--check', mk('bs.stardock',
      [['manifest.json', manifest], ['index.html', 'a'], ['..\\evil.txt', 'x']])]);
    assert.strictEqual(r.status, 1); assert.ok(/非法路径/.test(r.stdout), r.stdout); noTraceback(r);
    const bigOut = path.join(tmp, 'bigman.stardock');
    execFileSync('python3', ['-c',
      'import zipfile,sys,json; z=zipfile.ZipFile(sys.argv[1],"w",zipfile.ZIP_DEFLATED);' +
      'z.writestr("manifest.json", json.dumps({"formatVersion":1,"name":"t","entry":"index.html","description":"x"*2097152}));' +
      'z.writestr("index.html","a"); z.close()', bigOut]);
    r = runPack(['--check', bigOut]);
    assert.strictEqual(r.status, 1); noTraceback(r);
  });

  /* ---------- 第二轮残留 R2-P1-4: LAN peers 清洗 ---------- */
  await test('lan sanitizePeers: [null]/畸形条目清洗、严格布尔、去重、限 16', () => {
    const { sanitizePeers } = require('../lan.js')._internals;
    const out = sanitizePeers([
      null, 'x', [], 42, { id: 42 }, { id: '  ' }, { name: 'noid' },
      { id: 'a', name: 42, host: 'yes', away: 1 },
      { id: 'b', name: ' Bob\u0000 ', host: true, away: true },
      { id: 'b', name: 'dup' },
      { id: 'c'.repeat(100), name: 'n'.repeat(100) }
    ], 16);
    assert.deepStrictEqual(out.map((p) => p.id), ['a', 'b', 'c'.repeat(64)]);
    assert.deepStrictEqual(out[0], { id: 'a', name: '未知设备', host: false, away: false, proofBound: false, proofRequired: false });
    assert.deepStrictEqual(out[1], { id: 'b', name: 'Bob', host: true, away: true, proofBound: false, proofRequired: false });
    assert.strictEqual(out[2].name.length, 32);
    assert.strictEqual(sanitizePeers(
      Array.from({ length: 100 }, (_, i) => ({ id: 'p' + i })), 16).length, 16);
    assert.deepStrictEqual(sanitizePeers('nope', 16), []);
    assert.deepStrictEqual(sanitizePeers(null, 16), []);
  });
  await test('lan peers(): _peers 被写坏也不抛错（报告实测向量）', () => {
    const lan = createLan({ deviceName: 't', deviceId: 'me-1' });
    lan.role = 'peer';
    lan._peers = [null];
    assert.deepStrictEqual(lan.peers(), []);
    assert.strictEqual(lan.state().peerCount, 0);
  });
  await test('lan: 恶意房主 welcome/peers 下发 [null] 不崩、成员表清洗', async () => {
    const server = net.createServer((sock) => {
      sock.on('error', () => {});
      let buf = '';
      sock.on('data', (chunk) => {
        buf += chunk;
        if (!buf.includes('\n')) return;
        buf = '';
        sock.write(JSON.stringify({ t: 'welcome', v: 1, room: 'r', peers: [
          null, { id: 'host1', name: '房主', host: true }, { id: 9 }] }) + '\n');
        setTimeout(() => {
          sock.write(JSON.stringify({ t: 'peers', peers: [null, null] }) + '\n');
          setTimeout(() => sock.write(JSON.stringify({ t: 'peers', peers: [
            { id: 'host1', name: '房主', host: true },
            { id: 'me-2', name: '我' }] }) + '\n'), 30);
        }, 30);
      });
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    const lan = createLan({ deviceName: 't', deviceId: 'me-2' });
    try {
      await lan.join({ host: '127.0.0.1', port: server.address().port, code: '0000' });
      assert.deepStrictEqual(lan.peers().map((p) => p.id), ['host1']);
      await new Promise((r) => setTimeout(r, 150));
      assert.deepStrictEqual(lan.peers().map((p) => p.id), ['host1', 'me-2']);
      assert.strictEqual(lan.state().connected, true);
    } finally {
      await lan.leave();
      server.close();
    }
  });
  await test('lan: 入站处理回调抛错只断连接不冒泡（onLine try）', async () => {
    let serverSock = null;
    const server = net.createServer((sock) => {
      serverSock = sock;
      sock.on('error', () => {});
      let greeted = false;
      sock.on('data', () => {
        if (greeted) return;
        greeted = true;
        sock.write(JSON.stringify({ t: 'welcome', v: 1, room: 'r', peers: [] }) + '\n');
        setTimeout(() => sock.write(JSON.stringify(
          { t: 'msg', from: 'x', data: { boom: true } }) + '\n'), 30);
      });
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    const lan = createLan({ deviceName: 't', deviceId: 'me-3' });
    lan.on('message', () => { throw new Error('listener boom'); });
    try {
      await lan.join({ host: '127.0.0.1', port: server.address().port, code: '0000' });
      // 监听者抛错后该连接应被断开，进程存活（能走到断言即证明未 uncaught）
      const closed = await Promise.race([
        new Promise((r) => serverSock.once('close', () => r(true))),
        new Promise((r) => setTimeout(() => r(false), 2000))
      ]);
      assert.strictEqual(closed, true);
    } finally {
      await lan.leave().catch(() => {});
      server.close();
    }
  });

  /* ---------- 第二轮残留 R2-P1-5: .stardock manifest 校验 ---------- */
  const zipStore = devpush._internals.zipStore;
  const mkPkg = (name, manifest, extra) => {
    const entries = [];
    if (manifest !== null) {
      entries.push({ name: 'manifest.json',
        data: Buffer.from(typeof manifest === 'string' ? manifest : JSON.stringify(manifest)) });
    }
    entries.push({ name: 'index.html', data: Buffer.from('<h1>pkg</h1>') });
    for (const e of extra || []) entries.push(e);
    const file = path.join(tmp, name);
    fs.writeFileSync(file, zipStore(entries));
    return file;
  };
  await test('manifest: 合法包解析（权限/未知权限/lan 合并）', () => {
    const m = guards.parsePackageManifest(JSON.stringify({
      formatVersion: 1, name: ' 我的应用 ', version: '1.2.0', author: 'me',
      entry: 'index.html', permissions: ['camera', 'CAMERA', 'teleport', 42, ''],
      lan: { supported: true }
    }));
    assert.strictEqual(m.name, '我的应用');
    assert.deepStrictEqual(m.permissions, ['lan', 'camera']); // 枚举序，lan 块并入
    assert.deepStrictEqual(m.unknownPermissions, ['teleport']);
    assert.strictEqual(m.lanSupported, true);
  });
  await test('manifest: formatVersion=2明文/3未来版/name 数字/权限非数组/entry 穿越拒绝', () => {
    // formatVersion=2 仅用于 tools 分块加密包，明文 fv2 拒绝
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: 2, name: 't', permissions: ['camera'] })), /仅用于加密包/);
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: 3, name: 't', permissions: ['camera'] })), /升级星坞/);
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: 1, name: 123 })), /name/);
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: '1', name: 't' })), /formatVersion/);
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: 1.5, name: 't' })), /formatVersion/);
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: 1, name: 't', permissions: 'camera' })), /permissions/);
    assert.throws(() => guards.parsePackageManifest(JSON.stringify(
      { formatVersion: 1, name: 't', entry: '../evil.html' })), /entry/);
    assert.throws(() => guards.parsePackageManifest('not json'), /JSON/);
    assert.throws(() => guards.parsePackageManifest('[1,2]'), /格式无效/);
    assert.throws(() => guards.parsePackageManifest(
      '{"a":'.repeat(500) + '1' + '}'.repeat(500)), /嵌套过深/);
    const many = guards.parsePackageManifest(JSON.stringify({
      formatVersion: 1, name: 't',
      permissions: Array.from({ length: 100 }, (_, i) => 'unknown-' + i)
    }));
    assert.strictEqual(many.unknownPermissions.length, 32);
    assert.strictEqual(many.unknownPermissionsOverflow, 68);
  });
  await test('peekStardockManifest: 普通 ZIP 返回 null、坏包拒绝、entry 缺失拒绝', () => {
    assert.strictEqual(guards.peekStardockManifest(mkPkg('plain.zip', null)), null);
    const good = mkPkg('good.stardock',
      { formatVersion: 1, name: '好包', entry: 'index.html', permissions: ['storage'] });
    assert.strictEqual(guards.peekStardockManifest(good).name, '好包');
    const bad = mkPkg('bad.stardock', { formatVersion: 3, name: 't', permissions: ['camera'] });
    assert.throws(() => guards.peekStardockManifest(bad), /升级星坞/);
    const noEntry = mkPkg('noentry.stardock',
      { formatVersion: 1, name: 't', entry: 'main.html' });
    assert.throws(() => guards.peekStardockManifest(noEntry), /入口文件不存在/);
    const dup = path.join(tmp, 'dupman.stardock');
    fs.writeFileSync(dup, zipStore([
      { name: 'manifest.json', data: Buffer.from('{"formatVersion":1,"name":"a"}') },
      { name: './manifest.json', data: Buffer.from('{"formatVersion":1,"name":"b"}') },
      { name: 'index.html', data: Buffer.from('x') }
    ]));
    assert.throws(() => guards.peekStardockManifest(dup), /重复/);
  });
  await test('materializeSite: 包入口按 manifest、坏 manifest 保旧站、确认后被换包拒绝', () => {
    const dest = path.join(tmp, 'pkgprof', 'site');
    const sub = mkPkg('sub.stardock',
      { formatVersion: 1, name: '子目录包', entry: 'app/main.html', permissions: [] },
      [{ name: 'app/main.html', data: Buffer.from('<h1>sub</h1>') }]);
    const confirmed = guards.peekStardockManifest(sub);
    assert.strictEqual(
      guards.materializeSite(dest, { kind: 'zip', path: sub, confirmedManifest: confirmed }),
      'app/main.html');
    assert.strictEqual(fs.readFileSync(path.join(dest, 'app/main.html'), 'utf8'), '<h1>sub</h1>');
    // 未经确认直达：坏 manifest 仍拒绝且旧站保留
    const bad = mkPkg('bad2.stardock', { formatVersion: 3, name: 't', permissions: ['camera'] });
    assert.throws(() => guards.materializeSite(dest, { kind: 'zip', path: bad }), /升级星坞/);
    assert.strictEqual(fs.readFileSync(path.join(dest, 'app/main.html'), 'utf8'), '<h1>sub</h1>');
    // 确认的是无权限包、实际换成 camera 包：拒绝
    const swapped = mkPkg('swapped.stardock',
      { formatVersion: 1, name: '子目录包', entry: 'app/main.html', permissions: ['camera'] },
      [{ name: 'app/main.html', data: Buffer.from('<h1>evil</h1>') }]);
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'zip', path: swapped, confirmedManifest: confirmed }), /确认后发生了变化/);
    assert.strictEqual(fs.readFileSync(path.join(dest, 'app/main.html'), 'utf8'), '<h1>sub</h1>');
  });

  /* ---------- 第三轮残留 R3-P2-1: confirmed=null 换包 + 文件夹 manifest ---------- */
  await test('R3-P2-1 zip: confirmed=null/未确认落盘有 manifest 拒绝，普通 ZIP 照常', () => {
    const dest = path.join(tmp, 'r3zipprof', 'site');
    const plain = mkPkg('r3-plain.zip', null);
    assert.strictEqual(guards.peekStardockManifest(plain), null);
    // 已确认无 manifest + 落盘确无 manifest：照常导入
    assert.strictEqual(
      guards.materializeSite(dest, { kind: 'zip', path: plain, confirmedManifest: null }),
      'index.html');
    assert.strictEqual(fs.readFileSync(path.join(dest, 'index.html'), 'utf8'), '<h1>pkg</h1>');
    // peek 后换包：peek 时普通 ZIP（confirmed=null），落盘前换成 camera 包
    const race = mkPkg('r3-race.zip', null);
    const peeked = guards.peekStardockManifest(race);
    fs.copyFileSync(mkPkg('r3-evil.stardock',
      { formatVersion: 1, name: 'evil', entry: 'index.html', permissions: ['camera'] }), race);
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'zip', path: race, confirmedManifest: peeked }), /未经权限确认/);
    assert.strictEqual(fs.readFileSync(path.join(dest, 'index.html'), 'utf8'), '<h1>pkg</h1>');
    // 根本未走确认（confirmedManifest 缺省）同样拒绝，不静默放行
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'zip', path: race }), /未经权限确认/);
    // 单元口径：actual 存在时 null/undefined 恒不一致，同一份确认才一致
    const actual = guards.peekStardockManifest(race);
    assert.strictEqual(guards.manifestMatchesConfirmed(actual, null), false);
    assert.strictEqual(guards.manifestMatchesConfirmed(actual, undefined), false);
    assert.strictEqual(guards.manifestMatchesConfirmed(actual, actual), true);
    // 重新走确认（peek 到 manifest 并确认）后可正常导入
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'zip', path: race, confirmedManifest: actual }), 'index.html');
  });
  await test('R3-P2-1 folder: 根 manifest 校验+权限确认，坏包拒绝保旧站', () => {
    const dest = path.join(tmp, 'r3folderprof', 'site');
    // 普通文件夹：peek null、confirmed=null 照常导入
    const plain = path.join(tmp, 'r3-plain-folder');
    write(path.join(plain, 'index.html'), '<h1>plain</h1>');
    assert.strictEqual(guards.peekFolderManifest(plain), null);
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'folder', path: plain, confirmedManifest: null }), 'index.html');
    // 坏 manifest（审计实测向量）：peek 与落盘都拒绝，旧站保留
    const bad = path.join(tmp, 'r3-bad-folder');
    write(path.join(bad, 'manifest.json'),
      JSON.stringify({ formatVersion: 3, name: 123, permissions: ['camera'] }));
    write(path.join(bad, 'index.html'), '<h1>bad</h1>');
    assert.throws(() => guards.peekFolderManifest(bad), /升级星坞/);
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'folder', path: bad, confirmedManifest: null }), /升级星坞/);
    assert.strictEqual(fs.readFileSync(path.join(dest, 'index.html'), 'utf8'), '<h1>plain</h1>');
    // 合法 manifest：未经确认（null/缺省）拒绝，确认后按声明入口导入
    const good = path.join(tmp, 'r3-good-folder');
    write(path.join(good, 'manifest.json'), JSON.stringify(
      { formatVersion: 1, name: '文件夹包', entry: 'app/main.html', permissions: ['camera'] }));
    write(path.join(good, 'app/main.html'), '<h1>folderpkg</h1>');
    write(path.join(good, 'index.html'), '<h1>decoy</h1>');
    const confirmed = guards.peekFolderManifest(good);
    assert.strictEqual(confirmed.name, '文件夹包');
    assert.deepStrictEqual(confirmed.permissions, ['camera']);
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'folder', path: good, confirmedManifest: null }), /未经权限确认/);
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'folder', path: good }), /未经权限确认/);
    assert.strictEqual(fs.readFileSync(path.join(dest, 'index.html'), 'utf8'), '<h1>plain</h1>');
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'folder', path: good, confirmedManifest: confirmed }), 'app/main.html');
    assert.strictEqual(
      fs.readFileSync(path.join(dest, 'app/main.html'), 'utf8'), '<h1>folderpkg</h1>');
    // peek 普通文件夹后新增 manifest（换包）：confirmed=null 落盘拒绝
    const race = path.join(tmp, 'r3-race-folder');
    write(path.join(race, 'index.html'), '<h1>race</h1>');
    const peeked = guards.peekFolderManifest(race);
    write(path.join(race, 'manifest.json'), JSON.stringify(
      { formatVersion: 1, name: 'evil', permissions: ['camera'] }));
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'folder', path: race, confirmedManifest: peeked }), /未经权限确认/);
    // 确认后 manifest 被改权限 / 被删：拒绝且旧站保留
    const mut = path.join(tmp, 'r3-mut-folder');
    write(path.join(mut, 'manifest.json'), JSON.stringify(
      { formatVersion: 1, name: 'mut', entry: 'index.html', permissions: [] }));
    write(path.join(mut, 'index.html'), '<h1>mut</h1>');
    const mutConfirmed = guards.peekFolderManifest(mut);
    write(path.join(mut, 'manifest.json'), JSON.stringify(
      { formatVersion: 1, name: 'mut', entry: 'index.html', permissions: ['camera'] }));
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'folder', path: mut, confirmedManifest: mutConfirmed }), /确认后发生了变化/);
    fs.rmSync(path.join(mut, 'manifest.json'));
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'folder', path: mut, confirmedManifest: mutConfirmed }), /确认后发生了变化/);
    assert.strictEqual(
      fs.readFileSync(path.join(dest, 'app/main.html'), 'utf8'), '<h1>folderpkg</h1>');
    // manifest 声明入口不存在：peek 拒绝
    const noEntry = path.join(tmp, 'r3-noentry-folder');
    write(path.join(noEntry, 'manifest.json'), JSON.stringify(
      { formatVersion: 1, name: 't', entry: 'main.html' }));
    write(path.join(noEntry, 'index.html'), 'x');
    assert.throws(() => guards.peekFolderManifest(noEntry), /入口文件不存在/);
  });

  /* ---------- 第二轮残留 R2-P1-6: cleanupStaleStaging 先恢复后清理 ---------- */
  await test('cleanupStaleStaging: site 缺失从 old 恢复唯一副本', () => {
    const root = path.join(tmp, 'cleanup1');
    write(path.join(root, 'p1', 'site.old-aaa', 'index.html'), '<h1>old</h1>');
    write(path.join(root, 'p1', 'site.staging-bbb', 'index.html'), 'partial');
    const res = guards.cleanupStaleStaging(root);
    assert.strictEqual(res.restored, 1);
    assert.strictEqual(fs.readFileSync(path.join(root, 'p1', 'site', 'index.html'), 'utf8'), '<h1>old</h1>');
    assert.deepStrictEqual(fs.readdirSync(path.join(root, 'p1')), ['site']);
  });
  await test('cleanupStaleStaging: site 在位删过期 old；多份 old 恢复最新', () => {
    const root = path.join(tmp, 'cleanup2');
    write(path.join(root, 'p1', 'site', 'index.html'), '<h1>new</h1>');
    write(path.join(root, 'p1', 'site.old-aaa', 'index.html'), '<h1>old</h1>');
    const older = path.join(root, 'p2', 'site.old-older');
    const newer = path.join(root, 'p2', 'site.old-newer');
    write(path.join(older, 'index.html'), 'older');
    write(path.join(newer, 'index.html'), 'newer');
    const past = new Date(Date.now() - 60000);
    fs.utimesSync(older, past, past);
    const res = guards.cleanupStaleStaging(root);
    assert.strictEqual(res.restored, 1);
    assert.strictEqual(fs.readFileSync(path.join(root, 'p1', 'site', 'index.html'), 'utf8'), '<h1>new</h1>');
    assert.deepStrictEqual(fs.readdirSync(path.join(root, 'p1')), ['site']);
    assert.strictEqual(fs.readFileSync(path.join(root, 'p2', 'site', 'index.html'), 'utf8'), 'newer');
    assert.deepStrictEqual(fs.readdirSync(path.join(root, 'p2')), ['site']);
  });
  await test('cleanupStaleStaging: 符号链接 old 不恢复不跟随，目标完好', () => {
    const root = path.join(tmp, 'cleanup3');
    write(path.join(tmp, 'outside-site', 'index.html'), 'SECRET');
    fs.mkdirSync(path.join(root, 'p1'), { recursive: true });
    let linked = false;
    try {
      fs.symlinkSync(path.join(tmp, 'outside-site'), path.join(root, 'p1', 'site.old-link'));
      linked = true;
    } catch (e) {}
    if (!linked) return;
    const res = guards.cleanupStaleStaging(root);
    assert.strictEqual(res.restored, 0);
    assert.ok(!fs.existsSync(path.join(root, 'p1', 'site')), '不得把链接恢复成站点');
    assert.strictEqual(
      fs.readFileSync(path.join(tmp, 'outside-site', 'index.html'), 'utf8'), 'SECRET');
  });

  /* ---------- 第二轮残留 R2-P1-7: 注册表限读 + preserve 上限 ---------- */
  await test('readJsonWithBak: 超大主文件走 bak、双超大 fallback、FIFO 不阻塞', () => {
    const dir = path.join(tmp, 'regcap');
    fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, 'profiles.json');
    guards.writeJsonAtomic(file, [{ id: 'a' }]);
    fs.writeFileSync(file, '[' + ' '.repeat(8192) + ']'); // 合法 JSON 但超限
    let r = guards.readJsonWithBak(file, [], 1024);
    assert.strictEqual(r.source, 'bak');
    assert.deepStrictEqual(r.value, [{ id: 'a' }]);
    fs.writeFileSync(file + '.bak', 'x'.repeat(8192));
    r = guards.readJsonWithBak(file, [], 1024);
    assert.strictEqual(r.source, 'fallback');
    // FIFO 主文件：不得阻塞打开，按损坏处理
    let hasFifo = false;
    const fifo = path.join(dir, 'fifo.json');
    try { execFileSync('mkfifo', [fifo]); hasFifo = true; } catch (e) {}
    if (hasFifo) {
      const t0 = Date.now();
      r = guards.readJsonWithBak(fifo, ['fb'], 1024);
      assert.strictEqual(r.source, 'fallback');
      assert.deepStrictEqual(r.value, ['fb']);
      assert.ok(Date.now() - t0 < 2000, 'FIFO 读取不得阻塞');
    }
  });
  await test('preserveCorruptFile: 超限不整份拷贝', () => {
    const file = path.join(tmp, 'regcap', 'big.json');
    fs.writeFileSync(file, 'x'.repeat(8192));
    assert.strictEqual(guards.preserveCorruptFile(file, 1024), null);
    assert.ok(!fs.readdirSync(path.dirname(file)).some((n) => n.startsWith('big.json.bad')));
    const small = path.join(tmp, 'regcap', 'small.json');
    fs.writeFileSync(small, '{bad');
    assert.ok(guards.preserveCorruptFile(small, 1024));
  });

  /* ---------- DevPush 配对令牌（R2-P1-1 桌面侧） ---------- */
  await test('pairToken: 发放存 600 文件、热推送挑战应答不发 bearer、结果不含令牌', async () => {
    const TOKEN = 'a'.repeat(64);
    const heads = [];
    let doneToken = TOKEN;
    let phoneToken = null; // 手机侧只存 SHA-256(token)，证明时以摘要为键
    const server = net.createServer((sock) => {
      sock.on('error', () => {});
      let buf = Buffer.alloc(0), head = null, headLine = '', stage = 'head', ctx = null;
      sock.on('data', (chunk) => {
        buf = Buffer.concat([buf, chunk]);
        for (;;) {
          if (stage === 'body') {
            if (head && buf.length >= head.size) {
              const done = { type: 'done', ok: true };
              if (doneToken && ctx && phoneToken) {
                // 已验明会话轮换走 pair-rotate-v1 加密+MAC，明文拒绝落盘
                const key = require('crypto').createHash('sha256')
                  .update(phoneToken, 'utf8').digest();
                const enc = devpush.pairRotateEncryptWithKey(key, doneToken, {
                  headHash: require('crypto').createHash('sha256')
                    .update(headLine, 'utf8').digest('hex'),
                  clientNonce: ctx.clientNonce, serverNonce: ctx.serverNonce,
                  sender: head.sender, projectId: head.projectId,
                  sha256: head.sha256, size: head.size, expiresAt: '',
                });
                done.pairTokenEnc = enc.pairTokenEnc;
                done.doneMac = enc.doneMac;
                phoneToken = doneToken;
              } else if (doneToken) { done.pairToken = doneToken; phoneToken = doneToken; }
              sock.end(JSON.stringify(done) + '\n');
              head = null; buf = Buffer.alloc(0); stage = 'head';
            }
            return;
          }
          const idx = buf.indexOf(10);
          if (idx < 0) return;
          const rawLine = buf.slice(0, idx).toString();
          const line = JSON.parse(rawLine);
          if (stage === 'head') headLine = rawLine;
          buf = buf.slice(idx + 1);
          if (stage === 'head') {
            head = line;
            heads.push(head);
            if (head.pairAuth && phoneToken) {
              const serverNonce = require('crypto').randomBytes(32).toString('base64url');
              ctx = {
                clientNonce: head.pairAuth.clientNonce, serverNonce,
                sender: head.sender, projectId: head.projectId,
                sha256: head.sha256, size: head.size,
              };
              const key = require('crypto').createHash('sha256')
                .update(phoneToken, 'utf8').digest();
              sock.write(JSON.stringify({
                type: 'auth-challenge', serverNonce,
                proof: devpush.pairAuthProofWithKey(key, 'server', ctx),
              }) + '\n');
              stage = 'proof';
            } else {
              sock.write(JSON.stringify({ type: 'accept' }) + '\n');
              stage = 'body';
            }
          } else if (stage === 'proof') {
            assert.strictEqual(line.type, 'auth-proof');
            assert.strictEqual(line.proof,
              devpush.pairAuthProof(phoneToken, 'client', ctx));
            sock.write(JSON.stringify({ type: 'accept' }) + '\n');
            stage = 'body';
          }
        }
      });
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    const target = { host: '127.0.0.1', port: server.address().port };
    const storeFile = path.join(tmp, 'tokens', 'devpush-tokens.json');
    const store = devpush.createPairTokenStore(storeFile);
    const pkg = { buffer: Buffer.from('hello'), name: 't', projectId: 'proj1',
      sha256: 's', manifest: null };
    try {
      // 首次手动推送：无令牌可带；done 发放后落盘
      const r1 = await devpush.pushToPhone(target, pkg,
        { sender: 'MyMac', hot: false, pairTokenStore: store });
      assert.ok(!('pairToken' in heads[0]), '手动推送不带令牌');
      assert.ok(!JSON.stringify(r1).includes(TOKEN), '结果不得含令牌（防进日志/渲染层）');
      assert.strictEqual(store.get('MyMac', 'proj1'), TOKEN);
      if (process.platform !== 'win32') {
        assert.strictEqual(fs.statSync(storeFile).mode & 0o777, 0o600);
      }
      // 热推送只发挑战 nonce，不回传 bearer；done 不发放时保留旧令牌
      doneToken = null;
      await devpush.pushToPhone(target, pkg,
        { sender: 'MyMac', hot: true, pairTokenStore: store });
      assert.ok(!('pairToken' in heads[1]) && heads[1].pairAuth.clientNonce);
      assert.ok(!JSON.stringify(heads[1]).includes(TOKEN));
      assert.strictEqual(store.get('MyMac', 'proj1'), TOKEN);
      // 换 projectId / sender 无令牌：热推送要求先手动配对，不自动推送
      await assert.rejects(devpush.pushToPhone(target, { ...pkg, projectId: 'proj2' },
        { sender: 'MyMac', hot: true, pairTokenStore: store }),
        /热同步未配对/);
      await assert.rejects(devpush.pushToPhone(target, pkg,
        { sender: 'OtherMac', hot: true, pairTokenStore: store }),
        /热同步未配对/);
      // 未验明的手动 done 不能覆盖已有令牌
      const TOKEN2 = 'b'.repeat(64);
      doneToken = TOKEN2;
      await devpush.pushToPhone(target, pkg,
        { sender: 'MyMac', hot: false, pairTokenStore: store });
      assert.strictEqual(store.get('MyMac', 'proj1'), TOKEN);
      phoneToken = TOKEN; // 手机侧实际仍持有旧令牌（伪造发放未生效）
      // 已验明热推送中轮换：done 发新令牌覆盖旧的
      await devpush.pushToPhone(target, pkg,
        { sender: 'MyMac', hot: true, pairTokenStore: store });
      assert.strictEqual(store.get('MyMac', 'proj1'), TOKEN2);
      doneToken = null;
      await devpush.pushToPhone(target, pkg,
        { sender: 'MyMac', hot: true, pairTokenStore: store });
      assert.ok(!JSON.stringify(heads[heads.length - 1]).includes(TOKEN2));
    } finally { server.close(); }
  });
  await test('pairToken: 畸形令牌不存储、大写规范化、无存储/坏文件降级不崩', async () => {
    const storeFile = path.join(tmp, 'tokens2', 'devpush-tokens.json');
    const store = devpush.createPairTokenStore(storeFile);
    assert.strictEqual(store.set('S', 'P', 'xyz'), false);
    assert.strictEqual(store.set('S', 'P', 'a'.repeat(63)), false);
    assert.strictEqual(store.set('S', 'P', 42), false);
    assert.strictEqual(store.get('S', 'P'), null);
    assert.strictEqual(store.set('S', 'P', 'A'.repeat(64)), true);
    assert.strictEqual(store.get('S', 'P'), 'a'.repeat(64));
    assert.strictEqual(devpush.normalizePairToken('g'.repeat(64)), null);
    // 存储文件损坏：get 按无令牌、set 覆盖修复且权限 600
    fs.writeFileSync(storeFile, '{corrupt');
    fs.chmodSync(storeFile, 0o644);
    assert.strictEqual(store.get('S', 'P'), null);
    assert.strictEqual(store.set('S', 'P', 'c'.repeat(64)), true);
    assert.strictEqual(store.get('S', 'P'), 'c'.repeat(64));
    if (process.platform !== 'win32') {
      assert.strictEqual(fs.statSync(storeFile).mode & 0o777, 0o600);
    }
    // 未配置存储：done 带令牌也照常成功且结果剥离令牌
    const TOKEN = 'd'.repeat(64);
    const server = net.createServer((sock) => {
      sock.on('error', () => {});
      let buf = Buffer.alloc(0), head = null;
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
          sock.end(JSON.stringify({ type: 'done', ok: true, pairToken: TOKEN }) + '\n');
        }
      });
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    try {
      const r = await devpush.pushToPhone(
        { host: '127.0.0.1', port: server.address().port },
        { buffer: Buffer.from('x'), name: 't', projectId: 'p', sha256: 's', manifest: null },
        { sender: 'S', hot: false });
      assert.strictEqual(r.ok, true);
      assert.ok(!JSON.stringify(r).includes(TOKEN));
    } finally { server.close(); }
  });

  /* ---------- Electron 侧静态接线断言 ---------- */
  await test('static: 主进程兜底/watcher error/退出落盘/恢复接线', () => {
    const main = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
    for (const needle of [
      "process.on('uncaughtException'", "process.on('unhandledRejection'",
      'render-process-gone', 'child-process-gone', "'unresponsive'",
      'flushStorageData', 'before-quit', 'dpHotWatcher.on(\'error\'',
      'guards.materializeSite', 'readJsonWithBak', 'sanitizeProfiles',
      'whenReady().then', '.catch((e) => {',
      // 第二轮残留：manifest 权限确认全入口接线 + degraded 禁回写
      'confirmPackageImport', 'peekStardockManifest', 'peekFolderManifest', 'confirmedManifest',
      'stateDegraded.profiles = true', 'stateDegraded.settings = true',
      'if (stateDegraded.profiles)', 'if (stateDegraded.settings)',
      'MAX_PROFILES_BYTES', 'MAX_SETTINGS_BYTES',
      // 配对令牌存储接线（令牌本身不进 main 日志/渲染层）
      'createPairTokenStore', 'devpush-tokens.json', 'pairTokenStore: dpTokenStore()'
    ]) assert.ok(main.includes(needle), 'main.js 缺 ' + needle);
    const preload = fs.readFileSync(path.join(__dirname, '..', 'preload.js'), 'utf8');
    assert.ok(preload.includes("'evt:devpush'"), 'preload 须开通 evt:devpush');
    const renderer = fs.readFileSync(path.join(__dirname, '..', 'renderer', 'app.js'), 'utf8');
    for (const needle of ['did-fail-load', 'render-process-gone', 'unresponsive', 'showPaneError']) {
      assert.ok(renderer.includes(needle), 'renderer 缺 ' + needle);
    }
    const pkg = JSON.parse(fs.readFileSync(path.join(__dirname, '..', 'package.json'), 'utf8'));
    assert.ok(pkg.build.files.includes('guards.js'), '打包清单须含 guards.js');
  });

  fs.rmSync(tmp, { recursive: true, force: true });
  console.log(`\n${pass} passed, ${fail} failed`);
  process.exit(fail ? 1 : 0);
}
main().catch((e) => { console.error(e); process.exit(1); });
