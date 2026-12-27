// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* 更新自检自测：镜像优先竞速（jsDelivr 三节点→Statically→raw→API）、
 * 宽限取最高版本、弱网重试、离线缓存。假 fetch，不联网。 */
const assert = require('assert');
const updates = require('../updates.js');

let passed = 0;
async function ok(name, fn) { await fn(); passed++; console.log('  ✓ ' + name); }

/* 按 URL 子串分发的假 fetch；handlers 的值是返回对象或 Error；记录调用顺序 */
function fakeFetch(handlers, calls) {
  return async (url) => {
    calls.push(url);
    for (const key of Object.keys(handlers)) {
      if (url.includes(key)) {
        const v = handlers[key];
        if (v instanceof Error) throw v;
        return v;
      }
    }
    throw new Error('unexpected url ' + url);
  };
}
const RELEASE = {
  tag_name: 'v3.9.4',
  html_url: 'https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.9.4',
  assets: [
    { name: 'StarDock-1.2.4-mac-arm64.dmg' },
    { name: 'StarDock-1.2.4-win-x64.exe' },
    { name: 'StarDock-1.2.4-linux-x86_64.AppImage' },
    { name: 'StarDock-1.2.4-linux-amd64.deb' },
    { name: 'htmlshell-ios-3.9.4.ipa' }
  ]
};
const MANIFEST = {
  tag: 'v3.9.4', ios: '3.9.4', android: '1.7.4', desktop: '1.2.4',
  releaseUrl: 'https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.9.4'
};

(async () => {
  console.log('version.json 解析');
  await ok('desktop 字段提取与版本对比（有更新/已最新/本地更新）', () => {
    assert.strictEqual(updates.desktopVersionFromManifest(MANIFEST), '1.2.4');
    assert.strictEqual(updates.evaluateManifest('1.2.2', MANIFEST).hasUpdate, true);
    assert.strictEqual(updates.evaluateManifest('1.2.4', MANIFEST).hasUpdate, false);
    assert.strictEqual(updates.evaluateManifest('1.3.0', MANIFEST).hasUpdate, false);
    const r = updates.evaluateManifest('1.2.2', MANIFEST);
    assert.strictEqual(r.tag, 'v3.9.4');
    assert.strictEqual(r.url, MANIFEST.releaseUrl);
  });
  await ok('Linux AppImage/deb 资产名可提取桌面版本', () => {
    for (const name of ['StarDock-1.2.4-linux-x86_64.AppImage', 'StarDock-1.2.4-linux-amd64.deb']) {
      assert.strictEqual(updates.desktopVersionFromRelease({ assets: [{ name }] }), '1.2.4');
    }
  });
  await ok('desktop 缺失/不可解析返回 null，绝不误报', () => {
    for (const bad of [null, {}, { desktop: '' }, { desktop: 'latest' }, { desktop: 124 }, { ios: '3.9.4' }]) {
      assert.strictEqual(updates.desktopVersionFromManifest(bad), null);
      assert.strictEqual(updates.evaluateManifest('1.2.2', bad).hasUpdate, false);
    }
  });
  await ok('releaseUrl 非本仓库链接时回退 Releases 页', () => {
    const evil = Object.assign({}, MANIFEST, { releaseUrl: 'https://evil.example/x' });
    assert.strictEqual(updates.evaluateManifest('1.2.2', evil).url, updates.LINKS.releases);
    const noUrl = Object.assign({}, MANIFEST); delete noUrl.releaseUrl;
    assert.strictEqual(updates.evaluateManifest('1.2.2', noUrl).url, updates.LINKS.releases);
  });

  console.log('镜像优先竞速');
  const FAST = { staggerMs: 5, graceMs: 30, rounds: 1, sleep: () => Promise.resolve(), rand: () => 0 };
  await ok('七源顺序为镜像优先、GitHub API 殿后，地址精确', () => {
    assert.deepStrictEqual(updates.UPDATE_SOURCES.map((x) => x.id),
      ['jsdelivr', 'jsdelivr-fastly', 'jsdmirror', 'jsdelivr-gcore', 'statically', 'raw', 'github-api']);
    assert.strictEqual(updates.UPDATE_SOURCES[0].url,
      'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json');
    assert.strictEqual(updates.UPDATE_SOURCES[6].url,
      'https://api.github.com/repos/xiaoyuzhou21/htmlshell-ios/releases/latest');
  });
  await ok('① 首选镜像成功即胜（宽限内无更高版本）', async () => {
    const calls = [];
    const r = await updates.checkForUpdate('1.2.2',
      Object.assign({ fetchJson: fakeFetch({ 'cdn.jsdelivr.net': MANIFEST }, calls) }, FAST));
    assert.strictEqual(r.source, 'jsdelivr');
    assert.strictEqual(r.latest, '1.2.4');
    assert.strictEqual(r.hasUpdate, true);
    assert.strictEqual(r.stale, false);
  });
  await ok('② 镜像失败自动切换备用线路', async () => {
    const calls = [];
    const r = await updates.checkForUpdate('1.2.2', Object.assign({
      fetchJson: fakeFetch({
        'cdn.jsdelivr.net': new Error('down'),
        'fastly.jsdelivr.net': new Error('down'),
        'gcore.jsdelivr.net': MANIFEST
      }, calls)
    }, FAST));
    assert.strictEqual(r.source, 'jsdelivr-gcore');
    assert.strictEqual(r.latest, '1.2.4');
  });
  await ok('③ 镜像缓存滞后时宽限内取源站更高版本，不漏报', async () => {
    const staleManifest = Object.assign({}, MANIFEST, { desktop: '1.2.3' });
    const fetchJson = async (url) => {
      if (url.includes('cdn.jsdelivr.net')) return staleManifest;
      if (url.includes('raw.githubusercontent.com')) {
        await new Promise((res) => setTimeout(res, 10));
        return MANIFEST;
      }
      throw new Error('down');
    };
    const r = await updates.checkForUpdate('1.2.3',
      Object.assign({ fetchJson }, FAST, { graceMs: 80 }));
    assert.strictEqual(r.latest, '1.2.4');
    assert.strictEqual(r.hasUpdate, true);
  });
  await ok('③b 滞后镜像先答已最新时源站仍被问到（交错链不吞源站）', async () => {
    // 生产参数量级：stagger 远大于 grace，旧实现宽限先满、
    // raw 尚未发出就下「已最新」结论。修复后首答即补发全部源，
    // 且已最新结论等全源落定。
    const staleManifest = Object.assign({}, MANIFEST, { desktop: '1.2.3' });
    const asked = [];
    const fetchJson = async (url) => {
      asked.push(url);
      if (url.includes('cdn.jsdelivr.net')) return staleManifest;
      if (url.includes('raw.githubusercontent.com')) {
        await new Promise((res) => setTimeout(res, 30));
        return MANIFEST;
      }
      throw new Error('down');
    };
    const r = await updates.checkForUpdate('1.2.3',
      Object.assign({ fetchJson }, FAST, { staggerMs: 500, graceMs: 20, confirmMs: 2000 }));
    assert.strictEqual(r.latest, '1.2.4');
    assert.strictEqual(r.hasUpdate, true);
    assert.ok(asked.some((u) => u.includes('raw.githubusercontent.com')),
      'raw 源站必须被问到');
  });
  await ok('③c 全源一致已最新才报已最新', async () => {
    const fetchJson = async () => Object.assign({}, MANIFEST, { desktop: '1.2.3' });
    const r = await updates.checkForUpdate('1.2.3',
      Object.assign({ fetchJson }, FAST, { staggerMs: 500, graceMs: 20, confirmMs: 2000 }));
    assert.strictEqual(r.latest, '1.2.3');
    assert.strictEqual(r.hasUpdate, false);
  });
  await ok('镜像内容损坏（无 desktop）继续问其余线路，不误报', async () => {
    const r = await updates.checkForUpdate('1.2.2', Object.assign({
      fetchJson: fakeFetch({
        'cdn.jsdelivr.net': { tag: 'v3.9.4' },
        'fastly.jsdelivr.net': MANIFEST
      }, [])
    }, FAST));
    assert.strictEqual(r.latest, '1.2.4');
  });
  await ok('全部可达但无桌面版本 → 抛错，绝不回「已是最新版」假安慰', async () => {
    await assert.rejects(
      updates.checkForUpdate('1.2.2', Object.assign({
        fetchJson: async () => ({ tag: 'v3.9.4' })
      }, FAST)),
      (e) => e.noDesktopVersion === true &&
        /未提供电脑版版本信息/.test(e.friendly));
  });
  await ok('无桌面版本但有缓存 → 回 stale 缓存并标注，不冒充最新', async () => {
    const now = Date.now();
    const r = await updates.checkForUpdate('1.2.2', Object.assign({
      fetchJson: async () => ({ tag: 'v3.9.4' }),
      readCache: () => ({ latest: '1.2.4', tag: 'v3.9.4', at: now - 3600000 }),
      now
    }, FAST));
    assert.strictEqual(r.stale, true);
    assert.strictEqual(r.latest, '1.2.4');
    assert.ok(/可能已过期/.test(r.friendly));
  });
  await ok('弱网整轮失败退避重试一轮成功', async () => {
    let n = 0;
    const fetchJson = async (url) => {
      if (!url.includes('cdn.jsdelivr.net')) throw new Error('down');
      if (++n === 1) throw new Error('weak');
      return MANIFEST;
    };
    const r = await updates.checkForUpdate('1.2.2',
      Object.assign({ fetchJson }, FAST, { rounds: 2 }));
    assert.strictEqual(r.latest, '1.2.4');
  });
  await ok('全部失败且无缓存才抛错，带中文友好提示', async () => {
    await assert.rejects(
      updates.checkForUpdate('1.2.2',
        Object.assign({ fetchJson: async () => { throw new Error('ENOTFOUND'); } }, FAST)),
      (e) => /update check failed/.test(e.message) && e.friendly.includes('镜像线路'));
  });
  await ok('全部失败回离线缓存（stale 标注），成功写缓存与优选线路', async () => {
    const now = Date.now();
    const cache = { latest: '1.2.4', tag: 'v3.9.4', url: MANIFEST.releaseUrl,
      source: 'jsdelivr', at: now - 3600000, pref: { host: 'jsdelivr', ms: 120, at: now - 3600000 } };
    const r = await updates.checkForUpdate('1.2.2', Object.assign({
      fetchJson: async () => { throw new Error('offline'); },
      readCache: () => cache, now
    }, FAST));
    assert.strictEqual(r.stale, true);
    assert.strictEqual(r.latest, '1.2.4');
    assert.strictEqual(r.hasUpdate, true);
    let written = null;
    const r2 = await updates.checkForUpdate('1.2.2', Object.assign({
      fetchJson: fakeFetch({ 'cdn.jsdelivr.net': MANIFEST }, []),
      readCache: () => null, writeCache: (c) => { written = c; }
    }, FAST));
    assert.strictEqual(r2.stale, false);
    assert.strictEqual(written.latest, '1.2.4');
    assert.strictEqual(written.pref.host, 'jsdelivr');
  });
  await ok('过期缓存不回退（防陈旧误报）', async () => {
    const now = Date.now();
    await assert.rejects(updates.checkForUpdate('1.2.2', Object.assign({
      fetchJson: async () => { throw new Error('offline'); },
      readCache: () => ({ latest: '9.9.9', at: now - 8 * 24 * 3600000 }), now
    }, FAST)), /update check failed/);
  });

  console.log('\nupdates-test: ' + passed + ' passed');
})().catch((e) => { console.error(e); process.exit(1); });
