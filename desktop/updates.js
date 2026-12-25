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
const MAX_RESPONSE_BYTES = 1048576;
const DEFAULT_TIMEOUT_MS = 15000; // 绝对截止：慢滴漏也不能挂死检查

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
  const assets = release && Array.isArray(release.assets) ? release.assets : [];
  for (const a of assets) {
    if (!a || typeof a !== 'object') continue;
    const m = String(a.name || '').match(/^StarDock-(\d+\.\d+\.\d+)-.*\.(dmg|exe)$/i);
    if (m) return m[1];
  }
  return null;
}
function evaluateUpdate(currentVersion, release) {
  const latest = desktopVersionFromRelease(release);
  const htmlUrl = release && typeof release.html_url === 'string' ? release.html_url : '';
  return {
    current: currentVersion,
    latest: latest,
    tag: (release && typeof release.tag_name === 'string' && release.tag_name) || '',
    url: htmlUrl || LINKS.releases,
    hasUpdate: !!latest && compareVersions(latest, currentVersion) > 0
  };
}
/* getFn 仅供单测注入（默认 https.get）。 */
function fetchLatestRelease(timeoutMs, getFn) {
  const limit = timeoutMs || DEFAULT_TIMEOUT_MS;
  const doGet = getFn || https.get;
  return new Promise((resolve, reject) => {
    let settled = false;
    const done = (fn, v) => { if (!settled) { settled = true; clearTimeout(deadline); fn(v); } };
    const deadline = setTimeout(() => {
      try { req.destroy(new Error('timeout')); } catch (_) {}
      done(reject, new Error('timeout'));
    }, limit);
    if (deadline.unref) deadline.unref();
    let req;
    try {
      req = doGet({
        host: 'api.github.com',
        path: '/repos/' + REPO + '/releases/latest',
        headers: { 'User-Agent': 'StarDock-Desktop', Accept: 'application/vnd.github+json' },
        timeout: limit
      }, (res) => {
        const chunks = [];
        let received = 0;
        res.on('data', (c) => {
          received += c.length;
          if (received > MAX_RESPONSE_BYTES) {
            try { req.destroy(new Error('response too large')); } catch (_) {}
            done(reject, new Error('response too large'));
            return;
          }
          chunks.push(Buffer.isBuffer(c) ? c : Buffer.from(c));
        });
        // 响应流 error/aborted 必须接住，否则主进程未捕获异常
        res.on('error', (e) => done(reject, e));
        res.on('aborted', () => done(reject, new Error('response aborted')));
        res.on('end', () => {
          if (res.statusCode !== 200) return done(reject, new Error('GitHub API ' + res.statusCode));
          try { done(resolve, JSON.parse(Buffer.concat(chunks).toString('utf8'))); }
          catch (e) { done(reject, e); }
        });
      });
    } catch (e) {
      return done(reject, e);
    }
    req.on('timeout', () => {
      try { req.destroy(new Error('timeout')); } catch (_) {}
      done(reject, new Error('timeout'));
    });
    req.on('error', (e) => done(reject, e));
  });
}

/* 单飞：并发检查共用同一个在途请求，避免重复打 GitHub 限额。 */
let inFlight = null;
function checkForUpdate(currentVersion, fetchFn) {
  if (inFlight) return inFlight;
  const fetchRelease = fetchFn || fetchLatestRelease;
  inFlight = Promise.resolve()
    .then(() => fetchRelease())
    .then((release) => evaluateUpdate(currentVersion, release))
    .finally(() => { inFlight = null; });
  return inFlight;
}
module.exports = { LINKS, REPO, parseVersion, compareVersions, desktopVersionFromRelease, evaluateUpdate, checkForUpdate,
  _internals: { fetchLatestRelease, MAX_RESPONSE_BYTES } };
