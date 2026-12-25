// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* updates.js — 更新自检（零依赖，带镜像兜底）
 * 兜底链依次尝试，任一拿到可用的电脑版版本号即停：
 *   ① GitHub API 最新 Release，从桌面安装包资产名提取版本号
 *   ② jsDelivr 镜像仓库根 version.json，解析 desktop 字段
 *   ③ raw.githubusercontent.com 同路径 version.json
 * 全部失败才抛错（调用方据此提示检查失败）；无网时 hasUpdate 恒为
 * false，绝不误报有更新。只访问公开接口，不带任何令牌。 */
const https = require('https');

const REPO = 'xiaoyuzhou21/htmlshell-ios';
const LINKS = {
  repo: 'https://github.com/' + REPO,
  releases: 'https://github.com/' + REPO + '/releases',
  issues: 'https://github.com/' + REPO + '/issues',
  source: 'https://github.com/' + REPO + '/archive/refs/heads/main.zip'
};
/* version.json 格式：{"tag":"v3.9.4","ios":"3.9.4","android":"1.7.4","desktop":"1.2.4","releaseUrl":"..."} */
const UPDATE_SOURCES = [
  { id: 'github-api', url: 'https://api.github.com/repos/' + REPO + '/releases/latest' },
  { id: 'jsdelivr', url: 'https://cdn.jsdelivr.net/gh/' + REPO + '@main/version.json' },
  { id: 'raw', url: 'https://raw.githubusercontent.com/' + REPO + '/main/version.json' }
];

function parseVersion(v) {
  const m = String(v || '').trim().replace(/^v/i, '').match(/^(\d+)\.(\d+)(?:\.(\d+))?/);
  return m ? [Number(m[1]), Number(m[2]), Number(m[3] || 0)] : null;
}
function compareVersions(a, b) {
  const pa = parseVersion(a), pb = parseVersion(b);
  if (!pa || !pb) return 0;
  for (let i = 0; i < 3; i++) if (pa[i] !== pb[i]) return pa[i] > pb[i] ? 1 : -1;
  return 0;
}
/* 从 Release JSON 提取电脑版版本：优先桌面资产名 StarDock-X.Y.Z-...，无桌面资产返回 null */
function desktopVersionFromRelease(release) {
  const assets = (release && release.assets) || [];
  for (const a of assets) {
    const m = String(a.name || '').match(/^StarDock-(\d+\.\d+\.\d+)-.*\.(dmg|exe)$/i);
    if (m) return m[1];
  }
  return null;
}
function evaluateUpdate(currentVersion, release) {
  const latest = desktopVersionFromRelease(release);
  return {
    current: currentVersion,
    latest: latest,
    tag: (release && release.tag_name) || '',
    url: (release && release.html_url) || LINKS.releases,
    hasUpdate: !!latest && compareVersions(latest, currentVersion) > 0
  };
}
/* 从 version.json 提取电脑版版本：desktop 字段须可解析，否则返回 null（视为该源不可用） */
function desktopVersionFromManifest(manifest) {
  const v = manifest && typeof manifest.desktop === 'string' ? manifest.desktop.trim().replace(/^v/i, '') : '';
  return parseVersion(v) ? v : null;
}
function evaluateManifest(currentVersion, manifest) {
  const latest = desktopVersionFromManifest(manifest);
  /* releaseUrl 只接受本仓库的 https 链接，其余回退到 Releases 页（与主进程 open-url 白名单一致） */
  const releaseUrl = manifest && typeof manifest.releaseUrl === 'string' ? manifest.releaseUrl : '';
  const url = new RegExp('^https://github\\.com/' + REPO.replace('/', '\\/') + '(/|$)').test(releaseUrl)
    ? releaseUrl : LINKS.releases;
  return {
    current: currentVersion,
    latest: latest,
    tag: (manifest && typeof manifest.tag === 'string' && manifest.tag) || '',
    url: url,
    hasUpdate: !!latest && compareVersions(latest, currentVersion) > 0
  };
}
function fetchJson(url, timeoutMs, redirectsLeft) {
  return new Promise((resolve, reject) => {
    const req = https.get(url, {
      headers: { 'User-Agent': 'StarDock-Desktop', Accept: 'application/json' },
      timeout: timeoutMs || 6000
    }, (res) => {
      if ([301, 302, 307, 308].includes(res.statusCode) && res.headers.location) {
        res.resume();
        if ((redirectsLeft == null ? 3 : redirectsLeft) <= 0) return reject(new Error('too many redirects'));
        let next;
        try { next = new URL(res.headers.location, url); } catch (e) { return reject(e); }
        if (next.protocol !== 'https:') return reject(new Error('redirect to non-https'));
        return resolve(fetchJson(next.href, timeoutMs, (redirectsLeft == null ? 3 : redirectsLeft) - 1));
      }
      let body = '';
      res.on('data', (c) => { body += c; if (body.length > 1048576) req.destroy(new Error('response too large')); });
      res.on('end', () => {
        if (res.statusCode !== 200) return reject(new Error('HTTP ' + res.statusCode + ' from ' + new URL(url).host));
        try { resolve(JSON.parse(body)); } catch (e) { reject(e); }
      });
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}
/* 依次尝试兜底链：拿到可用桌面版本号即返回；某源可达但无桌面版本信息
 * （如纯移动端 Release 无桌面资产）则继续问下一源，全都问不到时回退到
 * 该可达结果（latest=null、不误报）；全部不可达/不可用才抛错。
 * opts.fetchJson / opts.timeoutMs 仅供测试注入。 */
async function checkForUpdateOnce(currentVersion, opts) {
  const fetch = (opts && opts.fetchJson) || ((url) => fetchJson(url, opts && opts.timeoutMs));
  const errors = [];
  let reachableFallback = null;
  for (const source of UPDATE_SOURCES) {
    let result;
    try {
      const data = await fetch(source.url);
      result = source.id === 'github-api'
        ? evaluateUpdate(currentVersion, data)
        : evaluateManifest(currentVersion, data);
    } catch (e) {
      errors.push(source.id + ': ' + String((e && e.message) || e));
      continue;
    }
    result.source = source.id;
    if (result.latest) return result;
    if (!reachableFallback) reachableFallback = result;
    errors.push(source.id + ': no desktop version');
  }
  if (reachableFallback) return reachableFallback;
  throw new Error('update check failed (' + errors.join('; ') + ')');
}
/* 单飞：并发检查共用在途请求，避免重复打限额（轮审修复保留）。 */
let inFlight = null;
function checkForUpdate(currentVersion, opts) {
  if (inFlight) return inFlight;
  inFlight = checkForUpdateOnce(currentVersion, opts).finally(() => { inFlight = null; });
  return inFlight;
}
module.exports = {
  LINKS, REPO, UPDATE_SOURCES,
  parseVersion, compareVersions,
  desktopVersionFromRelease, evaluateUpdate,
  desktopVersionFromManifest, evaluateManifest,
  checkForUpdate
};
