// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * kernel-test.js — 桌面/PWA 内核模块化自测（纯逻辑 + 接线静态断言）：
 * 渲染管线（合并/优先级/预算切片/窗格冻结）、分区缓存/快照、
 * 权限判定缓存（哨兵失配不回退安全边界）、sdock:// 服务层
 * （解析缓存/负缓存/ETag/并发/合并/分区隔离）、温控自适应采样、
 * 冷启动懒加载接线、三份 UMD 副本逐字一致。
 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const perf = require('../perf-core.js');
const perm = require('../permission-core.js');
const permCache = require('../permission-cache.js');
const storage = require('../storage-core.js');
const sp = require('../site-protocol.js');

let passed = 0;
function ok(name, fn) {
  const r = fn();
  if (r && r.then) return r.then(() => { passed++; console.log('  ✓ ' + name); });
  passed++; console.log('  ✓ ' + name);
  return Promise.resolve();
}
const read = (rel) => fs.readFileSync(path.join(__dirname, rel), 'utf8');

(async () => {
  console.log('渲染管线');
  await ok('合并：同 key 只跑最后一次，优先级 critical 先行', () => {
    const frames = [];
    const rp = perf.createRenderPipeline({ requestFrame: (cb) => frames.push(cb), budgetMs: 1000 });
    const ran = [];
    rp.schedule('a', () => ran.push('a-old'), 'low');
    rp.schedule('a', () => ran.push('a-new'), 'low');
    rp.schedule('b', () => ran.push('b'), 'critical');
    rp.schedule('c', () => ran.push('c'), 'normal');
    assert.strictEqual(frames.length, 1);
    frames[0]();
    assert.deepStrictEqual(ran, ['b', 'c', 'a-new']);
    assert.strictEqual(rp.stats().coalesced, 1);
  });
  await ok('预算切片：超预算顺延下一帧，critical 不受预算限制', () => {
    let t = 0;
    const frames = [];
    const rp = perf.createRenderPipeline({
      requestFrame: (cb) => frames.push(cb), now: () => t, budgetMs: 8 });
    const ran = [];
    rp.schedule('n1', () => { ran.push('n1'); t += 20; }, 'normal');
    rp.schedule('n2', () => ran.push('n2'), 'normal');
    rp.schedule('crit', () => ran.push('crit'), 'critical');
    frames.shift()();
    assert.deepStrictEqual(ran, ['crit', 'n1']);
    assert.strictEqual(rp.pendingCount(), 1);
    frames.shift()();
    assert.deepStrictEqual(ran, ['crit', 'n1', 'n2']);
  });
  await ok('窗格冻结：normal/low 只排队，critical 照跑，thaw 合并跑一次', () => {
    const frames = [];
    const rp = perf.createRenderPipeline({ requestFrame: (cb) => frames.push(cb), budgetMs: 1000 });
    const ran = [];
    rp.freezePane('p1');
    rp.schedule('p1:list', () => ran.push('old'), 'normal', 'p1');
    rp.schedule('p1:list', () => ran.push('new'), 'normal', 'p1');
    rp.schedule('p1:close', () => ran.push('close'), 'critical', 'p1');
    rp.schedule('other', () => ran.push('other'), 'normal', 'p2');
    frames.shift()();
    assert.deepStrictEqual(ran, ['close', 'other']);
    assert.strictEqual(frames.length, 0, '冻结任务不空转排帧');
    rp.thawPane('p1');
    assert.strictEqual(frames.length, 1);
    frames.shift()();
    assert.deepStrictEqual(ran, ['close', 'other', 'new']);
  });
  await ok('paneThrottle：活跃/LAN 不节流，后台按策略', () => {
    assert.strictEqual(perf.paneThrottle({ isActive: true, paneThrottleMs: 5000 }).throttled, false);
    assert.strictEqual(perf.paneThrottle({ lanBound: true, paneThrottleMs: 5000 }).throttled, false);
    assert.deepStrictEqual(perf.paneThrottle({ paneThrottleMs: 5000 }),
      { throttled: true, intervalMs: 5000 });
    assert.strictEqual(perf.paneThrottle({ paneThrottleMs: 0 }).throttled, false);
    assert.ok(perf.policyFor('energy').paneThrottleMs >
      perf.policyFor('balanced').paneThrottleMs);
    assert.strictEqual(perf.policyFor('performance').paneThrottleMs, 0);
  });
  await ok('合并器 cancel/clear/stats', () => {
    const c = perf.createCoalescer(() => {});
    c.schedule('a', () => {}); c.schedule('a', () => {}); c.schedule('b', () => {});
    c.cancel('b');
    assert.strictEqual(c.pendingCount(), 1);
    assert.strictEqual(c.stats().coalesced, 1);
    c.clear();
    assert.strictEqual(c.pendingCount(), 0);
  });

  console.log('温控再提升');
  await ok('nextSampleMs：凉爽拉长、降频缩短、上下限钳制', () => {
    const pol = perf.policyFor('balanced');
    assert.strictEqual(perf.nextSampleMs({ level: 0, coolStreak: 9 }, pol), pol.sampleMs * 2);
    assert.strictEqual(perf.nextSampleMs({ level: 1, coolStreak: 0 }, pol), pol.sampleMs / 2);
    assert.strictEqual(perf.nextSampleMs({ level: 0, coolStreak: 0 }, pol), pol.sampleMs);
    assert.ok(perf.nextSampleMs({ level: 2 }, perf.policyFor('performance')) >= 5000);
    assert.ok(perf.nextSampleMs({ level: 0, coolStreak: 99 }, perf.policyFor('energy')) <= 60000);
  });
  await ok('长任务/内存压力代理信号降一档，缺失时旧语义不变', () => {
    let g = perf.governorStep(perf.governorInit(),
      { autoThermal: true, thermal: 'unknown', longTaskMs: 3000 }, 0);
    assert.strictEqual(g.level, 1);
    g = perf.governorStep(perf.governorInit(),
      { autoThermal: true, thermal: 'unknown', memoryPressure: 'critical' }, 0);
    assert.strictEqual(g.level, 1);
    g = perf.governorStep(perf.governorInit(),
      { autoThermal: true, thermal: 'unknown', cpuPercent: 10 }, 0);
    assert.strictEqual(g.level, 0);
    assert.strictEqual(typeof g.cpuEwma, 'number');
  });
  await ok('策略表内核字段三档单调', () => {
    const p = perf.policyFor('performance'), b = perf.policyFor('balanced'),
      e = perf.policyFor('energy');
    assert.ok(p.renderBudgetMs > b.renderBudgetMs && b.renderBudgetMs > e.renderBudgetMs);
    assert.ok(p.serviceConcurrency > b.serviceConcurrency &&
      b.serviceConcurrency > e.serviceConcurrency);
    assert.ok(p.serviceCacheBytes > b.serviceCacheBytes &&
      b.serviceCacheBytes > e.serviceCacheBytes);
    assert.ok(p.decisionCacheEntries > e.decisionCacheEntries);
  });

  console.log('分区缓存 / 快照');
  await ok('分区隔离：单分区刷爆只淘汰自己', () => {
    const pc = storage.createPartitionCache({
      maxBytes: 100000, maxEntries: 1000, perPartitionBytes: 2000 });
    pc.set('victim', 'keep', 'x'.repeat(100));
    for (let i = 0; i < 50; i++) pc.set('hog', 'k' + i, 'y'.repeat(200));
    assert.strictEqual(pc.get('victim', 'keep'), 'x'.repeat(100));
    assert.ok(pc.stats().bytes <= 100000);
    assert.ok(pc.stats().evictions > 0);
  });
  await ok('超单条上限拒绝、clearPartition、configure 收紧', () => {
    const pc = storage.createPartitionCache({
      maxBytes: 10000, perPartitionBytes: 1000 });
    assert.strictEqual(pc.set('a', 'big', 'x'.repeat(5000)), false);
    pc.set('a', 'k', 'v'); pc.set('b', 'k', 'v');
    pc.clearPartition('a');
    assert.strictEqual(pc.get('a', 'k'), undefined);
    assert.strictEqual(pc.get('b', 'k'), 'v');
    pc.configure({ maxBytes: 1024, perPartitionBytes: 1024 });
    assert.ok(pc.stats().bytes <= 1024);
  });
  await ok('快照/恢复：JSON 条目往返，二进制跳过计数', () => {
    const pc = storage.createPartitionCache({});
    pc.set('p1', 'meta', { title: '星坞', n: 3 });
    pc.set('p1', 'blob', Buffer.from([1, 2, 3]));
    const snap = pc.snapshot();
    assert.strictEqual(snap.skipped, 1);
    const pc2 = storage.createPartitionCache({});
    const r = pc2.restore(JSON.parse(JSON.stringify(snap)));
    assert.strictEqual(r.restored, 1);
    assert.deepStrictEqual(pc2.get('p1', 'meta'), { title: '星坞', n: 3 });
  });

  console.log('权限判定缓存（安全边界不回退）');
  await ok('与真源一致：decide/networkAllowed 全矩阵抽样', () => {
    const cache = permCache.createDecisionCache(perm, {});
    const profiles = [
      null, {},
      { declared: ['network', 'camera'], granted: { network: true, camera: true },
        tiers: { camera: 'once' }, networkAllowlist: ['*.example.com'] },
      { declared: ['storage'], granted: { storage: false }, tiers: {} },
      { permissions: ['lan', 'clipboard'], granted: {}, tiers: { clipboard: 'session' } }
    ];
    for (const prof of profiles) {
      for (const p of perm.PERMISSIONS.concat(['bogus'])) {
        for (const approved of [new Set(), new Set([p])]) {
          assert.strictEqual(cache.decide(prof, p, approved),
            perm.decide(prof, p, approved), p);
          // 二次调用走缓存仍一致
          assert.strictEqual(cache.decide(prof, p, approved),
            perm.decide(prof, p, approved), p + ' cached');
        }
      }
      for (const url of ['https://a.example.com/x', 'https://example.com/',
        'https://evil.org/', 'not a url', 'https://a.b.example.com/']) {
        assert.strictEqual(cache.networkAllowed(prof, url, null),
          perm.networkAllowed(prof, url, null), url);
        assert.strictEqual(cache.networkAllowed(prof, url, ['evil.org']),
          perm.networkAllowed(prof, url, ['evil.org']), url + ' user');
      }
    }
  });
  await ok('哨兵失配：撤销/改档/改白名单/新增声明立即生效（不靠 invalidate）', () => {
    const cache = permCache.createDecisionCache(perm, {});
    const prof = { id: 'x1', declared: ['network', 'camera'],
      granted: { network: true, camera: true },
      tiers: { network: 'always', camera: 'always' },
      networkAllowlist: ['api.foo.org'] };
    assert.strictEqual(cache.decide(prof, 'camera', new Set()), 'allow');
    prof.granted.camera = false; // 原地撤销
    assert.strictEqual(cache.decide(prof, 'camera', new Set()), 'deny');
    prof.granted.camera = true;
    prof.tiers = { network: 'always', camera: 'once' }; // 换对象改档
    assert.strictEqual(cache.decide(prof, 'camera', new Set()), 'prompt');
    assert.strictEqual(cache.networkAllowed(prof, 'https://api.foo.org/', null), true);
    prof.networkAllowlist[0] = 'other.org'; // 原地改白名单元素
    assert.strictEqual(cache.networkAllowed(prof, 'https://api.foo.org/', null), false);
    prof.declared.push('microphone'); // 新增声明
    prof.granted.microphone = true;
    prof.tiers.microphone = 'always';
    assert.strictEqual(cache.decide(prof, 'microphone', new Set()), 'allow');
    // 基线集（未声明）撤销 network 同样失配
    const base = { undeclared: true, granted: { network: true, storage: true } };
    assert.strictEqual(cache.decide(base, 'network', new Set()), 'allow');
    base.granted.network = false;
    assert.strictEqual(cache.decide(base, 'network', new Set()), 'deny');
  });
  await ok('session 批准不串话、once 恒 prompt、invalidate 按 id', () => {
    const cache = permCache.createDecisionCache(perm, {});
    const prof = { id: 'x2', declared: ['clipboard', 'camera'],
      granted: { clipboard: true, camera: true },
      tiers: { clipboard: 'session', camera: 'once' } };
    assert.strictEqual(cache.decide(prof, 'clipboard', new Set()), 'prompt');
    assert.strictEqual(cache.decide(prof, 'clipboard', new Set(['clipboard'])), 'allow');
    assert.strictEqual(cache.decide(prof, 'clipboard', new Set()), 'prompt');
    assert.strictEqual(cache.decide(prof, 'camera', new Set(['camera'])), 'prompt');
    cache.invalidate('x2');
    assert.strictEqual(cache.stats().entries, 0);
  });

  console.log('sdock:// 服务层');
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-kernel-'));
  fs.mkdirSync(path.join(root, 'assets'));
  fs.writeFileSync(path.join(root, 'index.html'), '<html><meta charset=utf-8>hi');
  fs.writeFileSync(path.join(root, 'assets', 'App.JS'), 'x'.repeat(500));
  await ok('解析缓存命中 + 文件变更失效 + 大小写路径', () => {
    const svc = sp.createSiteService({});
    const a = svc.serve(root, 'index.html', '/assets/app.js', {});
    assert.strictEqual(a.status, 200);
    const b = svc.serve(root, 'index.html', '/assets/app.js', {});
    assert.strictEqual(b.status, 200);
    assert.ok(svc.stats().hits >= 1);
    fs.writeFileSync(path.join(root, 'assets', 'App.JS'), 'y'.repeat(900));
    const c = svc.serve(root, 'index.html', '/assets/app.js', {});
    assert.strictEqual(c.headers['Content-Length'], '900');
  });
  await ok('ETag/304 与 Range 在缓存路径仍正确', () => {
    const svc = sp.createSiteService({});
    const a = svc.serve(root, 'index.html', '/index.html', {});
    assert.ok(a.etag);
    const b = svc.serve(root, 'index.html', '/index.html',
      { 'if-none-match': a.etag });
    assert.strictEqual(b.status, 304);
    const r = svc.serve(root, 'index.html', '/index.html',
      { range: 'bytes=0-3' });
    assert.strictEqual(r.status, 206);
    assert.strictEqual(r.end - r.start + 1, 4);
    // 旧 ETag 不命中
    const stale = svc.serve(root, 'index.html', '/index.html',
      { 'if-none-match': '"0-0"' });
    assert.strictEqual(stale.status, 200);
  });
  await ok('负缓存短 TTL + invalidate 立即失效 + SPA 导航不串', () => {
    const svc = sp.createSiteService({ negativeTtlMs: 60000 });
    assert.strictEqual(svc.serve(root, 'index.html', '/nope.js', {}).status, 404);
    fs.writeFileSync(path.join(root, 'nope.js'), 'x');
    assert.strictEqual(svc.serve(root, 'index.html', '/nope.js', {}).status, 404);
    assert.ok(svc.stats().negativeHits >= 1);
    svc.invalidate(root);
    assert.strictEqual(svc.serve(root, 'index.html', '/nope.js', {}).status, 200);
    // 同路径导航请求走 SPA 回退，不被非导航 404 负缓存污染
    const svc2 = sp.createSiteService({ negativeTtlMs: 60000 });
    assert.strictEqual(svc2.serve(root, 'index.html', '/dash/board', {}).status, 404);
    assert.strictEqual(svc2.serve(root, 'index.html', '/dash/board',
      { accept: 'text/html' }).status, 200);
  });
  await ok('分区隔离：两 root 同路径不串、CORS 只回显本源', () => {
    const root2 = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-kernel2-'));
    fs.writeFileSync(path.join(root2, 'index.html'), 'other');
    const svc = sp.createSiteService({});
    const a = svc.serve(root, 'index.html', '/index.html',
      { origin: 'sdock://p-a' }, { allowedOrigin: 'sdock://p-a' });
    assert.strictEqual(a.headers['Access-Control-Allow-Origin'], 'sdock://p-a');
    const b = svc.serve(root2, 'index.html', '/index.html',
      { origin: 'sdock://p-a' }, { allowedOrigin: 'sdock://p-b' });
    assert.strictEqual(b.headers['Access-Control-Allow-Origin'], undefined);
    assert.notStrictEqual(a.file, b.file);
    const trav = svc.serve(root, 'index.html', '/../etc/passwd', {});
    assert.strictEqual(trav.status, 404);
  });
  await ok('serveAsync 并发上限 + 同请求合并', async () => {
    const svc = sp.createSiteService({ concurrency: 2 });
    const jobs = [];
    for (let i = 0; i < 20; i++) {
      jobs.push(svc.serveAsync(root, 'index.html', '/index.html', {}));
    }
    const results = await Promise.all(jobs);
    assert.ok(results.every((r) => r.status === 200));
    assert.ok(svc.stats().coalesced >= 1, 'identical in-flight coalesced');
    const many = await Promise.all(Array.from({ length: 30 }, (_, i) =>
      svc.serveAsync(root, 'index.html', '/assets/app.js?x=' + i, {})));
    assert.ok(many.every((r) => r.status === 200 || r.status === 404));
    assert.strictEqual(svc.stats().running, 0);
  });

  console.log('接线静态断言');
  await ok('三份 UMD 副本桌面/PWA 逐字一致', () => {
    for (const f of ['perf-core.js', 'permission-cache.js', 'storage-core.js']) {
      assert.strictEqual(read('../' + f), read('../../docs/pwa/' + f), f);
    }
  });
  await ok('主进程：服务层/判定缓存/分区缓存/自适应采样接线，安全门禁未动', () => {
    const main = read('../main.js');
    assert.ok(main.includes("require('./permission-cache.js')"));
    assert.ok(main.includes("require('./storage-core.js')"));
    assert.ok(main.includes('siteService.serveAsync'));
    assert.ok(main.includes('decisionCache.networkAllowed'));
    assert.ok(main.includes('nextSampleMs'));
    assert.ok(main.includes('webPreferences.sandbox = true'));
    assert.ok(main.includes('webPreferences.contextIsolation = true'));
    assert.ok(main.includes('sdockRequestAllowed'));
  });
  await ok('渲染层：管线/冻结/skill 懒加载；index 无 eager skill', () => {
    const app = read('../renderer/app.js');
    assert.ok(app.includes('createRenderPipeline'));
    assert.ok(app.includes('freezePane'));
    assert.ok(app.includes('thawPane'));
    assert.ok(app.includes('ensureSkill'));
    const html = read('../renderer/index.html');
    assert.ok(!html.includes('<script src="../skill.js"></script>'));
  });
  await ok('PWA 冷启动：权限/身份懒加载、SW 核心预缓存+暖缓存、沙箱不变', () => {
    const html = read('../../docs/pwa/index.html');
    assert.ok(!html.includes('<script src="permission-core.js"></script>'));
    assert.ok(!html.includes('<script src="identity-core.js"></script>'));
    assert.ok(html.includes('ensurePerm'));
    assert.ok(html.includes('sandbox="allow-scripts allow-modals allow-forms"'));
    const sw = read('../../docs/pwa/sw.js');
    assert.ok(sw.includes('CORE_ASSETS'));
    assert.ok(sw.includes('WARM_ASSETS'));
    assert.ok(sw.includes('sdWarm'));
    assert.ok(sw.includes("'./perf-core.js'"));
    const share = read('../../docs/share/index.html');
    assert.ok(!share.includes('<script src="../stardock-play.js"></script>'));
    assert.ok(share.includes('ensurePlay'));
    assert.ok(share.includes('sandbox="allow-scripts allow-modals allow-forms"'));
  });
  await ok('package.json 打包清单含内核模块与 site-protocol', () => {
    const pkg = JSON.parse(read('../package.json'));
    for (const f of ['site-protocol.js', 'permission-cache.js', 'storage-core.js']) {
      assert.ok(pkg.build.files.includes(f), f);
    }
  });

  console.log('\nkernel-test: ' + passed + ' passed');
})().catch((e) => { console.error(e); process.exit(1); });
