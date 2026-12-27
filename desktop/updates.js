// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* updates.js — 更新自检（镜像优先 + 多源竞速 + 弱网重试 + 离线缓存）
 * 国内直连 api.github.com 常慢/不通：先发 jsDelivr 镜像 version.json，
 * 慢了自动叠加备用镜像/源站/API 竞速，首个可用结果后留短暂宽限
 * 收集其余线路、取最高版本（防 CDN 缓存滞后漏报）。整轮失败退避
 * 重试一轮；仍失败且有上次成功缓存（7 天内）时回缓存并标 stale，
 * 调用方据此中文提示「显示上次检查结果」。无缓存才抛错。
 * 只访问公开接口，不带任何令牌；hasUpdate 绝不凭空误报。 */
const https = require('https');
const netCore = require('./net-core.js');

const REPO = 'xiaoyuzhou21/htmlshell-ios';
const LINKS = {
  repo: 'https://github.com/' + REPO,
  releases: 'https://github.com/' + REPO + '/releases',
  issues: 'https://github.com/' + REPO + '/issues',
  source: 'https://github.com/' + REPO + '/archive/refs/heads/main.zip',
  games: 'https://github.com/xiaoyuzhou21/stardock-games',
  install: 'https://xiaoyuzhou21.github.io/htmlshell-ios/',
  mirror: 'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/README.md'
};
/* version.json 格式：{"tag":"v3.9.4","ios":"3.9.4","android":"1.7.4","desktop":"1.2.4","releaseUrl":"..."} */
const UPDATE_SOURCES = [
  { id: 'jsdelivr', url: 'https://cdn.jsdelivr.net/gh/' + REPO + '@main/version.json' },
  { id: 'jsdelivr-fastly', url: 'https://fastly.jsdelivr.net/gh/' + REPO + '@main/version.json' },
  { id: 'jsdmirror', url: 'https://cdn.jsdmirror.com/gh/' + REPO + '@main/version.json' },
  { id: 'jsdelivr-gcore', url: 'https://gcore.jsdelivr.net/gh/' + REPO + '@main/version.json' },
  { id: 'statically', url: 'https://cdn.statically.io/gh/' + REPO + '/main/version.json' },
  { id: 'raw', url: 'https://raw.githubusercontent.com/' + REPO + '/main/version.json' },
  { id: 'github-api', url: 'https://api.github.com/repos/' + REPO + '/releases/latest' }
];

function parseVersion(v) {
  /* 严格解析：整串须为 v?X.Y(.Z)?，尾随垃圾/四段版本一律拒绝，
   * 不得把 "1.2.3evil" / "1.2.3.4" 截断成合法版本比较。 */
  const m = String(v || '').trim().match(/^v?(\d+)\.(\d+)(?:\.(\d+))?$/i);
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
  const assets = release && Array.isArray(release.assets)
    ? release.assets : [];
  for (const a of assets) {
    const m = String((a && a.name) || '').match(/^StarDock-(\d+\.\d+\.\d+)-.*\.(dmg|exe|AppImage|deb)$/i);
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
    url: (release && typeof release.html_url === 'string'
      && release.html_url) || LINKS.releases,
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
function fetchJson(url, timeoutMs, redirectsLeft, getImpl) {
  return new Promise((resolve, reject) => {
    let settled = false;
    const done = (fn, v) => { if (!settled) { settled = true; clearTimeout(deadline); fn(v); } };
    // 绝对截止：慢滴漏数据也不能无限拖（socket timeout 只管空闲）。
    const deadline = setTimeout(() => {
      try { req.destroy(new Error('timeout')); } catch (e) {}
      done(reject, new Error('timeout'));
    }, timeoutMs || 6000);
    if (deadline.unref) deadline.unref();
    const get = getImpl || https.get;
    const req = get(url, {
      headers: { 'User-Agent': 'StarDock-Desktop', Accept: 'application/json' },
      timeout: timeoutMs || 6000
    }, (res) => {
      res.on('error', (e) => done(reject, e));
      res.on('aborted', () => done(reject, new Error('aborted')));
      if ([301, 302, 307, 308].includes(res.statusCode) && res.headers.location) {
        res.resume();
        if ((redirectsLeft == null ? 3 : redirectsLeft) <= 0) return done(reject, new Error('too many redirects'));
        let next;
        try { next = new URL(res.headers.location, url); } catch (e) { return done(reject, e); }
        if (next.protocol !== 'https:') return done(reject, new Error('redirect to non-https'));
        return done(resolve, fetchJson(next.href, timeoutMs, (redirectsLeft == null ? 3 : redirectsLeft) - 1, getImpl));
      }
      let body = '';
      res.on('data', (c) => { body += c; if (body.length > 1048576) req.destroy(new Error('response too large')); });
      res.on('end', () => {
        if (res.statusCode !== 200) return done(reject, new Error('HTTP ' + res.statusCode + ' from ' + new URL(url).host));
        try { done(resolve, JSON.parse(body)); } catch (e) { done(reject, e); }
      });
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', (e) => done(reject, e));
  });
}
/* 兼容旧测试/调用面：只问 GitHub API 最新 Release。 */
function fetchLatestRelease(timeoutMs, getImpl) {
  return fetchJson(UPDATE_SOURCES[UPDATE_SOURCES.length - 1].url, timeoutMs, 3,
    getImpl ? (url, opts, cb) => getImpl(opts, cb) : null);
}
/* 竞速一轮：镜像优先 hedged 发出（staggerMs 间隔叠加），某源失败
 * 立即补发下一源；首个拿到桌面版本后立即补发其余全部源，graceMs
 * 内继续收集取最高版本（镜像 CDN 缓存可能滞后数小时，源站/API 的
 * 更新答案不能被漏掉——旧实现宽限 1.2s 小于交错链 4.2s，滞后镜像
 * 先答「已最新」时源站根本没机会开口）。若最高版本仍不高于当前
 * 版本（「已是最新版」结论），必须等全部源落定才下结论；
 * confirmMs 封顶到点仍有源未落定时结果标 partial=true，
 * 调用方文案降级为「暂未发现更新（部分线路未响应）」，
 * 绝不凭单个滞后镜像假报已最新。
 * 源可达但无桌面版本字段 ≠ 已是最新版：绝不拿它当成功结果回
 * upToDate，只记入错误聚合，整轮无版本时抛错（上层可回 stale
 * 缓存并标注），避免「假安慰」。 */
function raceUpdateRound(currentVersion, fetch, opts) {
  const staggerMs = opts.staggerMs == null ? 700 : opts.staggerMs;
  const graceMs = opts.graceMs == null ? 1200 : opts.graceMs;
  const confirmMs = opts.confirmMs == null ? 6000 : opts.confirmMs;
  const pref = opts.pref || null;
  const ordered = netCore.orderByPref(UPDATE_SOURCES.map((x) => x.url), pref, opts.now)
    .map((url) => UPDATE_SOURCES.find((x) => x.url === url));
  return new Promise((resolve, reject) => {
    let next = 0, settled = false, inFlight = 0;
    let best = null, reachableFallback = null, graceTimer = null, staggerTimer = null, confirmTimer = null;
    const errors = [];
    const finish = () => {
      if (settled) return;
      settled = true;
      /* 封顶/宽限到点仍有源在途或未发出 = 结论不完整，如实标注 */
      if (best) best.partial = inFlight > 0 || next < ordered.length;
      if (graceTimer) clearTimeout(graceTimer);
      if (confirmTimer) clearTimeout(confirmTimer);
      if (staggerTimer) clearTimeout(staggerTimer);
      if (best) return resolve(best);
      const err = new Error('update check failed (' + errors.join('; ') + ')');
      err.errors = errors;
      err.noDesktopVersion = !!reachableFallback;
      err.friendly = reachableFallback
        ? '更新源可达，但未提供电脑版版本信息，无法确认是否已是最新版，请稍后再试。'
        : netCore.friendlyNetError('update');
      reject(err);
    };
    const maybeFinish = () => {
      if (settled) return;
      if (best && best.hasUpdate && graceMs === 0) return finish();
      if (best && next >= ordered.length && inFlight === 0) return finish();
      if (!best && next >= ordered.length && inFlight === 0) return finish();
    };
    const launch = () => {
      if (settled || next >= ordered.length) return;
      const source = ordered[next++];
      inFlight++;
      const started = Date.now();
      Promise.resolve().then(() => fetch(source.url)).then((data) => {
        inFlight--;
        const result = source.id === 'github-api'
          ? evaluateUpdate(currentVersion, data)
          : evaluateManifest(currentVersion, data);
        result.source = source.id;
        result.ms = Date.now() - started;
        if (result.latest) {
          if (!best || compareVersions(result.latest, best.latest) > 0) best = result;
          // 首个有效答案后立即补发其余源：交错只为省请求，
          // 不能让慢发出的源站/API 错过宽限窗口。
          while (next < ordered.length) launch();
          if (best.hasUpdate) {
            if (!graceTimer && graceMs > 0) {
              graceTimer = setTimeout(finish, graceMs);
            }
          } else if (!confirmTimer) {
            // 「已最新」须全源确认；confirmMs 封顶防慢源无限拖。
            confirmTimer = setTimeout(finish, confirmMs);
          }
        } else {
          if (!reachableFallback) reachableFallback = result;
          errors.push(source.id + ': no desktop version');
          if (!best && next < ordered.length) launch();
        }
        maybeFinish();
      }, (e) => {
        inFlight--;
        errors.push(source.id + ': ' + String((e && e.message) || e));
        if (!best && next < ordered.length) launch(); // 失败自动切换
        maybeFinish();
      });
      if (staggerTimer) clearTimeout(staggerTimer);
      if (next < ordered.length && staggerMs > 0) {
        staggerTimer = setTimeout(launch, staggerMs);
      }
    };
    launch();
  });
}
/* opts: {fetchJson, timeoutMs, staggerMs, graceMs, rounds, sleep,
 * pref（优选线路）, readCache/writeCache（离线缓存与线路记忆落盘）}。
 * 成功写缓存 {latest,tag,url,source,at,pref}；失败回 7 天内缓存
 * （stale:true），无缓存抛错（err.friendly 为中文友好提示）。 */
async function checkForUpdateOnce(currentVersion, opts) {
  if (typeof opts === 'function') {
    return evaluateUpdate(currentVersion, await opts());
  }
  const o = opts || {};
  const fetch = o.fetchJson || ((url) => fetchJson(url, o.timeoutMs));
  let cache = null;
  try { cache = o.readCache ? await o.readCache() : null; } catch (e) {}
  const raceOpts = Object.assign({}, o, { pref: o.pref || (cache && cache.pref) || null });
  const rounds = o.rounds == null ? 2 : o.rounds;
  const sleep = o.sleep || ((ms) => new Promise((r) => setTimeout(r, ms)));
  let lastErr = null;
  for (let round = 0; round < rounds; round++) {
    try {
      const result = await raceUpdateRound(currentVersion, fetch, raceOpts);
      result.checkedAt = (o.now || Date.now());
      result.stale = false;
      if (result.latest && o.writeCache) {
        const pref = netCore.shouldRecordPref(raceOpts.pref, result.source, result.ms, result.checkedAt)
          ? { host: result.source, ms: result.ms, at: result.checkedAt }
          : raceOpts.pref;
        try {
          await o.writeCache({
            latest: result.latest, tag: result.tag, url: result.url,
            source: result.source, at: result.checkedAt, pref: pref || null
          });
        } catch (e) {}
      }
      return result;
    } catch (e) {
      lastErr = e;
      if (round + 1 < rounds) await sleep(netCore.retryDelayMs(round, o.rand));
    }
  }
  const cacheAge = (o.now || Date.now()) - (cache && cache.at || 0);
  if (cache && cache.latest && parseVersion(cache.latest)
      && cacheAge >= 0 && cacheAge <= netCore.PREF_TTL_MS) {
    return {
      current: currentVersion, latest: cache.latest, tag: cache.tag || '',
      url: /^https:\/\/github\.com\/xiaoyuzhou21\/htmlshell-ios(\/|$)/.test(cache.url || '')
        ? cache.url : LINKS.releases,
      hasUpdate: compareVersions(cache.latest, currentVersion) > 0,
      source: cache.source || 'cache', stale: true, checkedAt: cache.at,
      friendly: lastErr && lastErr.noDesktopVersion
        ? '更新源未提供电脑版版本信息，显示上次检查结果（可能已过期）。'
        : '网络暂时不通，显示上次检查结果（已自动尝试多条镜像线路）。'
    };
  }
  throw lastErr;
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
  checkForUpdate,
  _internals: { fetchJson, fetchLatestRelease }
};
