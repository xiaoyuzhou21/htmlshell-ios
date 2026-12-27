// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * permission-core.js — 细粒度权限纯逻辑（单一真源，UMD）
 * 语义规范：docs/permission-audit.md。Android PermissionCore.java /
 * iOS main.m 内 HS* 函数为同语义移植，改一处须同步三处并跑各自测试。
 *
 * 模型：declared（manifest 声明快照，不可变）∩ granted（用户开关）
 *       = effective；tier（always/session/once）决定每次调用是否
 *       还要宿主确认；networkAllowlist 收窄 network 到域名；
 *       accessLog 只记元数据（时间/类型/权限或域名/结果），
 *       90 天滚动 + 条数封顶，页面 JS 无读取接口（宿主侧存储）。
 */
(function (global, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockPermissionCore = api;
})(typeof self !== 'undefined' ? self : this, function () {
  const PERMISSIONS = [
    'network', 'lan', 'storage', 'camera', 'microphone', 'location',
    'clipboard', 'downloads', 'notifications', 'sensors', 'bluetooth',
    'nfc', 'secureStore', 'backgroundSync', 'files', 'photos'
  ];
  const BASELINE = ['network', 'storage'];
  const SENSITIVE = PERMISSIONS.filter((p) => !BASELINE.includes(p));
  const TIERS = ['always', 'session', 'once'];
  /* 新授权默认时效（permission-audit.md §2）；旧配置迁移一律 always，
   * 不追溯收紧已确认的授权，用户可在权限区改严。 */
  const DEFAULT_TIERS = {
    network: 'always', storage: 'always', lan: 'always',
    downloads: 'always', backgroundSync: 'always',
    clipboard: 'session', notifications: 'session', sensors: 'session',
    files: 'session', photos: 'session', secureStore: 'session',
    camera: 'once', microphone: 'once', location: 'once',
    bluetooth: 'once', nfc: 'once'
  };
  const LOG_TYPES = ['grant', 'deny', 'use', 'network', 'diff', 'revoke'];
  const LOG_MAX_ENTRIES = 1000;
  const LOG_RETENTION_MS = 90 * 24 * 3600 * 1000;

  function isKnown(p) { return PERMISSIONS.includes(p); }
  function normalizeList(raw) {
    if (!Array.isArray(raw)) return null;
    return PERMISSIONS.filter((p) => raw.includes(p));
  }
  /* declared：数组 = 声明集（可为空）；仅当导入时经未声明确认
   * 显式标记 undeclared=true 才给基线集。权限记录缺失/损坏
   * （declared 与 permissions 都不是数组、又无显式未声明标记）
   * 回退零权限，绝不静默扩权到基线集；重新导入可恢复声明。 */
  function declaredOf(profile) {
    const d = profile && normalizeList(profile.declared);
    if (d) return d;
    const legacy = profile && normalizeList(profile.permissions);
    if (legacy) return legacy;
    if (profile && profile.undeclared === true) return BASELINE.slice();
    return [];
  }
  /* granted：缺失（旧配置）= 迁移为 declared 全开；对象 = 逐项开关，
   * 未写明的已声明项默认开（与导入确认一致），显式 false 才关。 */
  function grantedOf(profile) {
    const declared = declaredOf(profile);
    const g = profile && profile.granted;
    const out = {};
    for (const p of declared) out[p] = !(g && g[p] === false);
    return out;
  }
  function effective(profile) {
    const granted = grantedOf(profile);
    return declaredOf(profile).filter((p) => granted[p]);
  }
  function allows(profile, perm) {
    return isKnown(perm) && effective(profile).includes(perm);
  }
  function tierOf(profile, perm) {
    const t = profile && profile.tiers && profile.tiers[perm];
    if (TIERS.includes(t)) return t;
    /* 旧配置（无 tiers 字段）迁移 always；新配置导入时宿主写入
     * DEFAULT_TIERS，故走到这里的缺失项按默认档。 */
    if (!profile || !profile.tiers) return 'always';
    return DEFAULT_TIERS[perm] || 'always';
  }
  function defaultTiersFor(declared) {
    const out = {};
    for (const p of declared || []) if (isKnown(p)) out[p] = DEFAULT_TIERS[p];
    return out;
  }
  /*
   * 一次调用的裁决：'allow' | 'prompt' | 'deny'。
   * sessionApproved：本次运行已确认集（宿主内存，不落盘）。
   * once 永远 prompt（宿主确认后只放行这一次）；session 首次 prompt。
   */
  function decide(profile, perm, sessionApproved) {
    if (!allows(profile, perm)) return 'deny';
    const tier = tierOf(profile, perm);
    if (tier === 'always') return 'allow';
    if (tier === 'session' && sessionApproved &&
        (sessionApproved.has ? sessionApproved.has(perm)
                             : sessionApproved[perm])) return 'allow';
    return 'prompt';
  }

  /* ---- 每域名：networkAllowlist（精确或 *.单层通配） ---- */
  function normalizeAllowlist(raw) {
    if (!Array.isArray(raw)) return null;
    const out = [];
    for (const item of raw) {
      if (typeof item !== 'string') continue;
      const host = item.trim().toLowerCase().replace(/\.$/, '');
      if (!/^(?:\*\.)?[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$/.test(host)) continue;
      if (!out.includes(host)) out.push(host);
      if (out.length >= 64) break;
    }
    return out;
  }
  function hostMatchesAllowlist(host, allowlist) {
    if (!allowlist) return true; // 未声明白名单 = 任意域名（确认文案须明示）
    const h = String(host || '').toLowerCase().replace(/\.$/, '');
    if (!h) return false;
    return allowlist.some((rule) => rule.startsWith('*.')
      ? h.endsWith(rule.slice(1)) && h.split('.').length ===
          rule.split('.').length
      : h === rule);
  }
  /* url 是否可连：network 有效 +（无白名单或域名命中或用户放行）。 */
  function networkAllowed(profile, url, userAllowlist) {
    if (!allows(profile, 'network')) return false;
    let host;
    try { host = new URL(String(url)).hostname; } catch (e) { return false; }
    const declared = profile && normalizeAllowlist(profile.networkAllowlist);
    if (!declared) return true;
    if (hostMatchesAllowlist(host, declared)) return true;
    const user = normalizeAllowlist(userAllowlist);
    return !!user && hostMatchesAllowlist(host, user);
  }

  /* ---- 权限变更对比（更新/重导入 diff） ---- */
  function diffPermissions(oldDeclared, newDeclared, oldAllow, newAllow) {
    const oldSet = new Set(normalizeList(oldDeclared) || []);
    const newSet = new Set(normalizeList(newDeclared) || []);
    const added = PERMISSIONS.filter((p) => newSet.has(p) && !oldSet.has(p));
    const removed = PERMISSIONS.filter((p) => oldSet.has(p) && !newSet.has(p));
    const unchanged = PERMISSIONS.filter((p) => newSet.has(p) && oldSet.has(p));
    const oA = normalizeAllowlist(oldAllow);
    const nA = normalizeAllowlist(newAllow);
    let allowlistChange = 'unchanged';
    if (!oA && nA) allowlistChange = 'tightened';
    else if (oA && !nA) allowlistChange = 'loosened';
    else if (oA && nA) {
      const addedHosts = nA.filter((h) => !oA.includes(h));
      const removedHosts = oA.filter((h) => !nA.includes(h));
      if (addedHosts.length && removedHosts.length) allowlistChange = 'changed';
      else if (addedHosts.length) allowlistChange = 'loosened';
      else if (removedHosts.length) allowlistChange = 'tightened';
      return { added, removed, unchanged, allowlistChange,
               addedHosts, removedHosts,
               addedSensitive: added.filter((p) => SENSITIVE.includes(p)) };
    }
    return { added, removed, unchanged, allowlistChange,
             addedHosts: [], removedHosts: [],
             addedSensitive: added.filter((p) => SENSITIVE.includes(p)) };
  }

  /* ---- 访问日志（元数据 only） ---- */
  function sanitizeLogEntry(entry, now) {
    if (!entry || !LOG_TYPES.includes(entry.type)) return null;
    const out = {
      t: typeof entry.t === 'number' && entry.t > 0 ? entry.t : now,
      type: entry.type,
      result: entry.result === 'allow' || entry.result === 'deny'
        ? entry.result : undefined
    };
    if (isKnown(entry.perm)) out.perm = entry.perm;
    if (typeof entry.host === 'string' &&
        /^[a-z0-9.-]{1,253}$/i.test(entry.host)) {
      out.host = entry.host.toLowerCase();
    }
    if (typeof entry.detail === 'string') {
      /* detail 只许宿主生成的短标签，截断防内容混入 */
      out.detail = entry.detail.toLowerCase()
        .replace(/[^a-z _-]/g, '').trim().slice(0, 80);
    }
    return out;
  }
  function appendLog(log, entry, now) {
    const clean = sanitizeLogEntry(entry, now || Date.now());
    const list = Array.isArray(log) ? log.slice() : [];
    if (clean) list.push(clean);
    return pruneLog(list, now || Date.now());
  }
  function pruneLog(log, now) {
    const cutoff = (now || Date.now()) - LOG_RETENTION_MS;
    const list = (Array.isArray(log) ? log : [])
      .map((e) => sanitizeLogEntry(e, now || Date.now()))
      .filter((e) => e && e.t >= cutoff);
    return list.slice(-LOG_MAX_ENTRIES);
  }

  /* ---- 一键撤销：返回新的 granted（不改 declared、不删数据） ---- */
  function revoke(profile, scope, perm) {
    const granted = grantedOf(profile);
    if (scope === 'one' && isKnown(perm)) granted[perm] = false;
    else if (scope === 'app') for (const p of Object.keys(granted)) granted[p] = false;
    else if (scope === 'sensitive') {
      for (const p of Object.keys(granted)) {
        if (SENSITIVE.includes(p)) granted[p] = false;
      }
    }
    return granted;
  }
  function restoreGranted(profile) {
    const out = {};
    for (const p of declaredOf(profile)) out[p] = true;
    return out;
  }

  /* manifest 可选字段清洗：permissionReasons / networkAllowlist */
  function normalizeReasons(raw) {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
    const out = {};
    for (const p of PERMISSIONS) {
      if (typeof raw[p] === 'string' && raw[p].trim()) {
        out[p] = raw[p].replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, 200);
      }
    }
    return Object.keys(out).length ? out : null;
  }

  return {
    PERMISSIONS, BASELINE, SENSITIVE, TIERS, DEFAULT_TIERS,
    LOG_TYPES, LOG_MAX_ENTRIES, LOG_RETENTION_MS,
    isKnown, normalizeList, declaredOf, grantedOf, effective, allows,
    tierOf, defaultTiersFor, decide, normalizeAllowlist,
    hostMatchesAllowlist, networkAllowed, diffPermissions,
    sanitizeLogEntry, appendLog, pruneLog, revoke, restoreGranted,
    normalizeReasons
  };
});
