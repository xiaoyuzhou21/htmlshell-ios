// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* net-core.js — 国内网络便利纯逻辑（零依赖，可单测）
 * 镜像优先 + 多源竞速（hedged：先发首选源，慢了再叠加备用源，
 * 首个成功胜出并取消其余）+ 失败自动切换/弱网重试 + 优选线路记忆。
 * 安全边界不变：镜像只负责「送达」，可信靠调用方的形状/签名/哈希
 * 校验——本模块不放行任何内容，只决定从哪条线路拿。 */
const GAMES_REPO = 'xiaoyuzhou21/stardock-games';
const APP_REPO = 'xiaoyuzhou21/htmlshell-ios';
/* jsDelivr 节点 + JSDMirror + Statically + GitHub 源站。
 * 顺序按实测健康度：gcore 节点偶发断连、Statically 响应慢，
 * 降为靠后兜底（仍参与竞速，不删除）；JSDMirror 提前。
 * 国内直连 raw/api 常慢或不通，CDN 节点互为备份。 */
const MIRROR_HOSTS = [
  { id: 'jsdelivr', label: '国内镜像', gh: (repo, path) => 'https://cdn.jsdelivr.net/gh/' + repo + '@main/' + path },
  { id: 'jsdelivr-fastly', label: '国内镜像·备1', gh: (repo, path) => 'https://fastly.jsdelivr.net/gh/' + repo + '@main/' + path },
  { id: 'jsdmirror', label: '国内镜像·备2', gh: (repo, path) => 'https://cdn.jsdmirror.com/gh/' + repo + '@main/' + path },
  { id: 'jsdelivr-gcore', label: '国内镜像·备3', gh: (repo, path) => 'https://gcore.jsdelivr.net/gh/' + repo + '@main/' + path },
  { id: 'statically', label: '国内镜像·备4', gh: (repo, path) => 'https://cdn.statically.io/gh/' + repo + '/main/' + path },
  { id: 'raw', label: 'GitHub 源站', gh: (repo, path) => 'https://raw.githubusercontent.com/' + repo + '/main/' + path }
];
const PREF_TTL_MS = 7 * 24 * 3600 * 1000;

/* 把官方仓库文件地址（raw/jsDelivr/Statically/jsdmirror 任一形态）
 * 展开成全部镜像候选；非官方地址返回 [原地址]，不替第三方造镜像。 */
function mirrorCandidates(url) {
  const u = String(url || '');
  let path = null;
  let m = u.match(/^https:\/\/raw\.githubusercontent\.com\/xiaoyuzhou21\/stardock-games\/main\/(.+)$/);
  if (m) path = m[1];
  if (!path) {
    m = u.match(/^https:\/\/(?:cdn|fastly|gcore)\.jsdelivr\.net\/gh\/xiaoyuzhou21\/stardock-games@main\/(.+)$/);
    if (m) path = m[1];
  }
  if (!path) {
    m = u.match(/^https:\/\/cdn\.statically\.io\/gh\/xiaoyuzhou21\/stardock-games\/main\/(.+)$/);
    if (m) path = m[1];
  }
  if (!path) {
    m = u.match(/^https:\/\/cdn\.jsdmirror\.com\/gh\/xiaoyuzhou21\/stardock-games@main\/(.+)$/);
    if (m) path = m[1];
  }
  if (!path) return [u];
  return MIRROR_HOSTS.map((h) => h.gh(GAMES_REPO, path));
}
function hostIdOf(url) {
  const u = String(url || '');
  if (u.includes('fastly.jsdelivr.net')) return 'jsdelivr-fastly';
  if (u.includes('gcore.jsdelivr.net')) return 'jsdelivr-gcore';
  if (u.includes('cdn.jsdelivr.net')) return 'jsdelivr';
  if (u.includes('cdn.statically.io')) return 'statically';
  if (u.includes('cdn.jsdmirror.com')) return 'jsdmirror';
  if (u.includes('raw.githubusercontent.com')) return 'raw';
  if (u.includes('api.github.com')) return 'github-api';
  return 'other';
}
function labelOf(id) {
  const h = MIRROR_HOSTS.find((x) => x.id === id);
  if (h) return h.label;
  return id === 'github-api' ? 'GitHub 源站' : '网络线路';
}
/* 优选线路排最前（7 天内测速结果有效）；其余保持镜像优先原序。 */
function orderByPref(urls, pref, now) {
  const list = [...new Set(urls || [])];
  const age = (now || Date.now()) - (pref && pref.at || 0);
  if (!pref || !pref.host || age < 0 || age > PREF_TTL_MS) return list;
  const i = list.findIndex((u) => hostIdOf(u) === pref.host);
  if (i <= 0) return list;
  return [list[i], ...list.slice(0, i), ...list.slice(i + 1)];
}
/* 是否值得更新优选线路：首次（首启检测）、过期、或明显更快。 */
function shouldRecordPref(pref, host, ms, now) {
  if (!host || host === 'other' || !Number.isFinite(ms)) return false;
  if (!pref || !pref.host) return true;
  const age = (now || Date.now()) - (pref.at || 0);
  if (age < 0 || age > PREF_TTL_MS) return true;
  if (pref.host === host) return ms < (pref.ms || Infinity);
  return ms < (pref.ms || Infinity) * 0.7;
}
/* 弱网重试间隔：指数退避封顶，带少量确定性抖动由调用方注入随机。 */
function retryDelayMs(attempt, rand) {
  const base = Math.min(8000, 600 * Math.pow(2, Math.max(0, attempt)));
  return Math.round(base * (0.8 + 0.4 * (typeof rand === 'function' ? rand() : Math.random())));
}
/* Hedged 竞速：attempt(url, signal) 返回真值即胜出（返回假值/抛错
 * 视为该源不可用）；首源发出 staggerMs 后仍未胜出就叠加下一源，
 * 某源失败立即补发下一源。全部失败抛聚合错误（errors 数组）。
 * opts: {staggerMs, timeoutMs（单源）, sleep, now} 供测试注入。 */
function raceSources(urls, attempt, opts) {
  const o = opts || {};
  const staggerMs = o.staggerMs == null ? 900 : o.staggerMs;
  const timeoutMs = o.timeoutMs == null ? 8000 : o.timeoutMs;
  const list = [...new Set(urls || [])];
  return new Promise((resolve, reject) => {
    if (!list.length) return reject(new Error('没有可用线路'));
    let next = 0, settled = false, inFlight = 0;
    const errors = [];
    const controllers = new Set();
    let staggerTimer = null;
    const finish = (fn, v) => {
      if (settled) return;
      settled = true;
      if (staggerTimer) clearTimeout(staggerTimer);
      for (const c of controllers) { try { c.abort(); } catch (e) {} }
      fn(v);
    };
    const launch = () => {
      if (settled || next >= list.length) return;
      const url = list[next++];
      inFlight++;
      const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
      if (ctrl) controllers.add(ctrl);
      const started = Date.now();
      let timer = null;
      const attemptPromise = Promise.resolve()
        .then(() => attempt(url, ctrl ? ctrl.signal : undefined))
        .then((value) => {
          if (value) return { url, value, ms: Date.now() - started };
          throw new Error('该线路返回内容不可用');
        });
      const timed = timeoutMs > 0
        ? Promise.race([attemptPromise, new Promise((_, rej) => {
            timer = setTimeout(() => {
              if (ctrl) { try { ctrl.abort(); } catch (e) {} }
              rej(new Error('超时'));
            }, timeoutMs);
            if (timer.unref) timer.unref();
          })])
        : attemptPromise;
      timed.then((r) => finish(resolve, r), (e) => {
        if (timer) clearTimeout(timer);
        if (ctrl) controllers.delete(ctrl);
        inFlight--;
        errors.push(hostIdOf(url) + ': ' + String((e && e.message) || e));
        if (settled) return;
        if (next < list.length) launch(); // 失败自动切换下一条
        else if (inFlight === 0) {
          const err = new Error('全部线路失败（' + errors.join('；') + '）');
          err.errors = errors;
          finish(reject, err);
        }
      });
      if (staggerTimer) clearTimeout(staggerTimer);
      if (next < list.length && staggerMs > 0) {
        staggerTimer = setTimeout(launch, staggerMs);
        if (staggerTimer.unref) staggerTimer.unref();
      }
    };
    launch();
  });
}
/* 带弱网重试的竞速：整轮失败后退避再来一轮（默认共 2 轮）。 */
async function raceWithRetry(urls, attempt, opts) {
  const o = opts || {};
  const rounds = o.rounds == null ? 2 : o.rounds;
  const sleep = o.sleep || ((ms) => new Promise((r) => setTimeout(r, ms)));
  let lastErr = null;
  for (let round = 0; round < rounds; round++) {
    try {
      const r = await raceSources(urls, attempt, o);
      r.round = round;
      return r;
    } catch (e) {
      lastErr = e;
      if (round + 1 < rounds) await sleep(retryDelayMs(round, o.rand));
    }
  }
  throw lastErr;
}
/* 包缓存淘汰计划：按最近使用排序，超条数/超总量淘汰最旧。
 * entries: [{key,size,at}] → 返回应删除的 key 数组（纯函数）。 */
function cacheEvictions(entries, maxCount, maxBytes) {
  const sorted = [...(entries || [])].sort((a, b) => (b.at || 0) - (a.at || 0));
  const drop = [];
  let total = 0;
  sorted.forEach((e, i) => {
    total += e.size || 0;
    if (i >= maxCount || total > maxBytes) drop.push(e.key);
  });
  return drop;
}
/* 中文友好失败提示：不暴露英文网络错误原文。 */
function friendlyNetError(kind) {
  if (kind === 'update') return '暂时连不上更新服务器（已自动尝试多条镜像线路）。请检查网络后稍后再试，已导入的内容不受影响。';
  if (kind === 'catalog') return '暂时连不上精选目录（已自动尝试多条镜像线路）。请检查网络，或稍后点「刷新」重试；已导入的内容可离线使用。';
  if (kind === 'package') return '下载暂时失败（已自动切换镜像线路重试）。请检查网络后重试；已缓存的包可离线重装。';
  return '网络暂时不通（已自动尝试多条镜像线路），请稍后重试。';
}
module.exports = {
  GAMES_REPO, APP_REPO, MIRROR_HOSTS, PREF_TTL_MS,
  mirrorCandidates, hostIdOf, labelOf, orderByPref,
  shouldRecordPref, retryDelayMs, raceSources, raceWithRetry,
  cacheEvictions, friendlyNetError
};
