// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* updates.js — GitHub Release 更新自检（零依赖）
 * 查仓库最新 Release，从桌面安装包资产名提取电脑版版本号与当前版本对比。
 * 只访问 api.github.com 公开接口，不带任何令牌。 */
const https = require('https');

const REPO = 'xiaoyuzhou21/htmlshell-ios';
const LINKS = {
  repo: 'https://github.com/' + REPO,
  releases: 'https://github.com/' + REPO + '/releases',
  issues: 'https://github.com/' + REPO + '/issues',
  source: 'https://github.com/' + REPO + '/archive/refs/heads/main.zip'
};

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
function fetchLatestRelease(timeoutMs) {
  return new Promise((resolve, reject) => {
    const req = https.get({
      host: 'api.github.com',
      path: '/repos/' + REPO + '/releases/latest',
      headers: { 'User-Agent': 'StarDock-Desktop', Accept: 'application/vnd.github+json' },
      timeout: timeoutMs || 8000
    }, (res) => {
      let body = '';
      res.on('data', (c) => { body += c; if (body.length > 1048576) req.destroy(new Error('response too large')); });
      res.on('end', () => {
        if (res.statusCode !== 200) return reject(new Error('GitHub API ' + res.statusCode));
        try { resolve(JSON.parse(body)); } catch (e) { reject(e); }
      });
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}
async function checkForUpdate(currentVersion) {
  const release = await fetchLatestRelease();
  return evaluateUpdate(currentVersion, release);
}
module.exports = { LINKS, REPO, parseVersion, compareVersions, desktopVersionFromRelease, evaluateUpdate, checkForUpdate };
