// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/* 更新自检兜底链自测：GitHub API → jsDelivr version.json → raw version.json。
 * 全部用注入的假 fetch，不访问真实网络。 */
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
    { name: 'htmlshell-ios-3.9.4.ipa' }
  ]
};
const MANIFEST = {
  tag: 'v3.9.4', ios: '3.9.4', android: '1.7.4', desktop: '1.2.4',
  releaseUrl: 'https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/v3.9.4'
};

(async () => {
  console.log('兜底链顺序与地址');
  await ok('三源顺序为 GitHub API → jsDelivr → raw，地址精确', () => {
    assert.deepStrictEqual(updates.UPDATE_SOURCES, [
      { id: 'github-api', url: 'https://api.github.com/repos/xiaoyuzhou21/htmlshell-ios/releases/latest' },
      { id: 'jsdelivr', url: 'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json' },
      { id: 'raw', url: 'https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/version.json' }
    ]);
  });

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

  console.log('兜底行为');
  await ok('① GitHub API 成功即停，不请求镜像', async () => {
    const calls = [];
    const r = await updates.checkForUpdate('1.2.2', { fetchJson: fakeFetch({ 'api.github.com': RELEASE }, calls) });
    assert.strictEqual(calls.length, 1);
    assert.strictEqual(r.source, 'github-api');
    assert.strictEqual(r.latest, '1.2.4');
    assert.strictEqual(r.hasUpdate, true);
  });
  await ok('② API 失败（限流/无网）→ jsDelivr version.json 兜底', async () => {
    const calls = [];
    const r = await updates.checkForUpdate('1.2.2', {
      fetchJson: fakeFetch({ 'api.github.com': new Error('HTTP 403'), 'cdn.jsdelivr.net': MANIFEST }, calls)
    });
    assert.strictEqual(calls.length, 2);
    assert.strictEqual(r.source, 'jsdelivr');
    assert.strictEqual(r.latest, '1.2.4');
    assert.strictEqual(r.hasUpdate, true);
  });
  await ok('③ API 与 jsDelivr 都失败 → raw 兜底', async () => {
    const calls = [];
    const r = await updates.checkForUpdate('1.2.4', {
      fetchJson: fakeFetch({
        'api.github.com': new Error('timeout'),
        'cdn.jsdelivr.net': new Error('HTTP 404'),
        'raw.githubusercontent.com': MANIFEST
      }, calls)
    });
    assert.strictEqual(calls.length, 3);
    assert.strictEqual(r.source, 'raw');
    assert.strictEqual(r.hasUpdate, false);
  });
  await ok('镜像内容损坏（无 desktop）继续往下问，不误报', async () => {
    const calls = [];
    const r = await updates.checkForUpdate('1.2.2', {
      fetchJson: fakeFetch({
        'api.github.com': new Error('HTTP 403'),
        'cdn.jsdelivr.net': { tag: 'v3.9.4' },
        'raw.githubusercontent.com': MANIFEST
      }, calls)
    });
    assert.strictEqual(calls.length, 3);
    assert.strictEqual(r.source, 'raw');
    assert.strictEqual(r.latest, '1.2.4');
  });
  await ok('API 可达但无桌面资产（纯移动端 Release）→ 问镜像拿桌面版本', async () => {
    const calls = [];
    const mobileOnly = { tag_name: 'v3.9.4', html_url: RELEASE.html_url, assets: [{ name: 'htmlshell-ios-3.9.4.ipa' }] };
    const r = await updates.checkForUpdate('1.2.2', {
      fetchJson: fakeFetch({ 'api.github.com': mobileOnly, 'cdn.jsdelivr.net': MANIFEST }, calls)
    });
    assert.strictEqual(r.source, 'jsdelivr');
    assert.strictEqual(r.latest, '1.2.4');
  });
  await ok('API 可达无桌面资产且镜像全挂 → 回退可达结果，不抛错不误报', async () => {
    const mobileOnly = { tag_name: 'v3.9.4', html_url: RELEASE.html_url, assets: [] };
    const r = await updates.checkForUpdate('1.2.2', {
      fetchJson: fakeFetch({
        'api.github.com': mobileOnly,
        'cdn.jsdelivr.net': new Error('HTTP 404'),
        'raw.githubusercontent.com': new Error('timeout')
      }, [])
    });
    assert.strictEqual(r.source, 'github-api');
    assert.strictEqual(r.latest, null);
    assert.strictEqual(r.hasUpdate, false);
  });
  await ok('全部失败才抛错，错误信息含三源原因', async () => {
    await assert.rejects(
      updates.checkForUpdate('1.2.2', {
        fetchJson: fakeFetch({
          'api.github.com': new Error('HTTP 403'),
          'cdn.jsdelivr.net': new Error('HTTP 404'),
          'raw.githubusercontent.com': new Error('getaddrinfo ENOTFOUND')
        }, [])
      }),
      /github-api: HTTP 403; jsdelivr: HTTP 404; raw: getaddrinfo ENOTFOUND/
    );
  });

  console.log('\nupdates-test: ' + passed + ' passed');
})().catch((e) => { console.error(e); process.exit(1); });
