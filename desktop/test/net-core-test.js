// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* 国内便利自测：镜像展开/优选线路/竞速切换/弱网重试/缓存淘汰，
 * 以及三端 catalog.html 竞速与离线缓存标记一致。假 attempt，不联网。 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const net = require('../net-core.js');

let passed = 0;
async function ok(name, fn) { await fn(); passed++; console.log('  ✓ ' + name); }
const delay = (ms, v) => new Promise((r) => setTimeout(() => r(v), ms));

(async () => {
  console.log('镜像展开与优选线路');
  await ok('官方 raw 包地址展开为 6 条镜像候选，镜像优先源站殿后', () => {
    const c = net.mirrorCandidates(
      'https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/packages/a.stardock');
    assert.strictEqual(c.length, 6);
    assert.ok(c[0].startsWith('https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/packages/'));
    assert.ok(c[2].startsWith('https://cdn.jsdmirror.com/gh/xiaoyuzhou21/stardock-games@main/packages/'));
    assert.ok(c[5].startsWith('https://raw.githubusercontent.com/'));
    // 任一镜像形态展开结果一致（含 cdn.jsdmirror.com 形态）；第三方地址不造镜像
    assert.deepStrictEqual(net.mirrorCandidates(c[1]), c);
    assert.deepStrictEqual(net.mirrorCandidates(c[2]), c);
    assert.deepStrictEqual(net.mirrorCandidates(
      'https://cdn.jsdmirror.com/gh/xiaoyuzhou21/stardock-games@main/packages/a.stardock'), c);
    assert.deepStrictEqual(net.mirrorCandidates('https://example.com/a.stardock'),
      ['https://example.com/a.stardock']);
  });
  await ok('精选导入白名单含 cdn.jsdmirror.com（guards.catalogImportPlan）', () => {
    const guardsSrc = fs.readFileSync(path.join(__dirname, '..', 'guards.js'), 'utf8');
    const main = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
    assert.ok(guardsSrc.includes("'cdn.jsdmirror.com'"),
      'guards.js 官方精选白名单缺 cdn.jsdmirror.com');
    assert.ok(main.includes('guards.catalogImportPlan'),
      'main.js 精选导入须走 guards.catalogImportPlan 校验');
  });
  await ok('优选线路排最前，过期优选失效', () => {
    const urls = net.mirrorCandidates(
      'https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/catalog.json');
    const now = Date.now();
    const ordered = net.orderByPref(urls, { host: 'statically', ms: 100, at: now }, now);
    assert.ok(ordered[0].includes('cdn.statically.io'));
    assert.deepStrictEqual(
      net.orderByPref(urls, { host: 'statically', ms: 100, at: now - net.PREF_TTL_MS - 1 }, now),
      urls);
  });
  await ok('首启记录优选，明显更快才换线', () => {
    const now = Date.now();
    assert.strictEqual(net.shouldRecordPref(null, 'jsdelivr', 300, now), true);
    assert.strictEqual(net.shouldRecordPref({ host: 'jsdelivr', ms: 300, at: now }, 'raw', 250, now), false);
    assert.strictEqual(net.shouldRecordPref({ host: 'jsdelivr', ms: 300, at: now }, 'raw', 100, now), true);
  });

  console.log('多源竞速与失败切换');
  await ok('首源慢时叠加备用源，先到者胜', async () => {
    const r = await net.raceSources(['https://cdn.jsdelivr.net/a', 'https://raw.githubusercontent.com/a'],
      (url) => url.includes('jsdelivr') ? delay(120, 'slow') : delay(10, 'fast'),
      { staggerMs: 20, timeoutMs: 1000 });
    assert.strictEqual(r.value, 'fast');
  });
  await ok('首源失败立即切换下一条', async () => {
    const r = await net.raceSources(['https://cdn.jsdelivr.net/a', 'https://cdn.statically.io/a'],
      (url) => url.includes('jsdelivr') ? Promise.reject(new Error('down')) : delay(5, 'ok'),
      { staggerMs: 10000, timeoutMs: 1000 });
    assert.strictEqual(r.value, 'ok');
  });
  await ok('全部失败聚合错误且中文友好提示', async () => {
    await assert.rejects(net.raceSources(['https://cdn.jsdelivr.net/a'],
      () => Promise.reject(new Error('ENOTFOUND')), { timeoutMs: 1000 }),
      /全部线路失败/);
    assert.ok(net.friendlyNetError('catalog').includes('镜像线路'));
    assert.ok(!net.friendlyNetError('package').includes('ENOTFOUND'));
  });
  await ok('弱网整轮失败后退避重试成功', async () => {
    let round = 0;
    const r = await net.raceWithRetry(['https://cdn.jsdelivr.net/a'],
      () => (++round === 1 ? Promise.reject(new Error('weak')) : delay(1, 'ok')),
      { timeoutMs: 1000, sleep: () => Promise.resolve(), rand: () => 0 });
    assert.strictEqual(r.value, 'ok');
    assert.strictEqual(r.round, 1);
    assert.ok(net.retryDelayMs(3, () => 0) > net.retryDelayMs(0, () => 0));
  });
  await ok('包缓存淘汰：超条数/超总量删最旧', () => {
    const entries = [
      { key: 'a', size: 100, at: 3 }, { key: 'b', size: 100, at: 2 },
      { key: 'c', size: 100, at: 1 }];
    assert.deepStrictEqual(net.cacheEvictions(entries, 2, 10000), ['c']);
    assert.deepStrictEqual(net.cacheEvictions(entries, 20, 150), ['b', 'c']);
  });

  console.log('三端 catalog.html 一致性');
  const root = path.join(__dirname, '..', '..');
  const htmls = ['ios/www/catalog.html', 'android/app/src/main/assets/catalog.html',
    'desktop/renderer/catalog.html'].map((f) => fs.readFileSync(path.join(root, f), 'utf8'));
  await ok('三端均含竞速/优选线路/离线缓存/包缓存/中文友好提示', () => {
    for (const marker of ['raceWithRetry', 'sd-net-pref', 'renderFromCache',
      'sd-pkg-cache', 'pkgCacheGet', '首次启动已自动选择较快线路',
      '暂时连不上精选目录（已自动尝试多条镜像线路）',
      'fastly.jsdelivr.net', 'gcore.jsdelivr.net', 'cdn.statically.io', '旗舰 flagship']) {
      assert.ok(htmls.every((h) => h.includes(marker)), marker);
    }
  });
  await ok('目录页竞速逻辑实跑：慢镜像被快备用源超越，拦截文档不胜出', async () => {
    const seg = htmls[0].slice(htmls[0].indexOf('function mirrorURLs'),
      htmls[0].indexOf('function canonical'));
    const store = {};
    const factory = new Function('localStorage', 'navigator',
      "const GAMES_MIRRORS=[['jsdelivr','国内镜像','https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/'],['raw','GitHub 源站','https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/']];\n"
      + seg + '\nreturn {raceSources, mirrorURLs, orderByPref};');
    const logic = factory(
      { getItem: (k) => store[k] || null, setItem: (k, v) => { store[k] = v; } },
      { onLine: true });
    const urls = logic.mirrorURLs(
      'https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/catalog.json');
    assert.strictEqual(urls.length, 2);
    const won = await logic.raceSources(urls,
      (u) => u.includes('jsdelivr') ? delay(100, { bad: true }) : delay(5, { good: true }), 15);
    assert.strictEqual(won.value.good, true);
    // attempt 抛错（拦截）不胜出，另一条胜出
    const won2 = await logic.raceSources(urls,
      (u) => u.includes('jsdelivr') ? Promise.reject(new Error('blocked')) : delay(5, { good: true }), 10000);
    assert.strictEqual(won2.value.good, true);
  });

  await ok('三端仓库链接入口齐全（主仓库/精选仓库/安装页/国内镜像）', () => {
    const updates = require('../updates.js');
    assert.strictEqual(updates.LINKS.repo, 'https://github.com/xiaoyuzhou21/htmlshell-ios');
    assert.strictEqual(updates.LINKS.games, 'https://github.com/xiaoyuzhou21/stardock-games');
    assert.strictEqual(updates.LINKS.install, 'https://xiaoyuzhou21.github.io/htmlshell-ios/');
    assert.ok(updates.LINKS.mirror.startsWith('https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/'));
    const index = fs.readFileSync(path.join(root, 'desktop/renderer/index.html'), 'utf8');
    for (const key of ['repo', 'games', 'install', 'mirror']) {
      assert.ok(index.includes('data-github="' + key + '"'), key);
    }
    assert.ok(htmls.every((h) => h.includes('repo-links')
      && h.includes('https://github.com/xiaoyuzhou21/stardock-games')));
    const guide = fs.readFileSync(path.join(root, 'ios/www/index.html'), 'utf8');
    assert.ok(guide.includes('https://github.com/xiaoyuzhou21/stardock-games'));
    const androidMain = fs.readFileSync(path.join(root,
      'android/app/src/main/java/com/mystar/htmlshell/MainActivity.java'), 'utf8');
    assert.ok(androidMain.includes('link_games_repo')
      && androidMain.includes('repo_links_title'));
  });

  console.log('\nnet-core-test: ' + passed + ' passed');
})().catch((e) => { console.error(e); process.exit(1); });
