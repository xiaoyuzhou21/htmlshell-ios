// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * permission-cache.js — 权限判定缓存（UMD，桌面与 PWA 同文件两份，
 * 改一处须同步另一处，kernel-test 断言逐字一致）。
 *
 * 为什么不改 permission-core.js：它是 api/ 真源的四端同步副本，
 * 本模块是其外层包装，语义完全委托真源（decide/networkAllowed）。
 *
 * 安全边界（不得回退）：
 * - 按 profile 对象身份（WeakMap）分区；每分区存判定相关字段的
 *   哨兵快照（declared/permissions/granted/tiers/networkAllowlist
 *   的引用+长度+逐项值副本），每次调用先逐项比对哨兵：任一字段
 *   被替换、原地改值、增删元素，哨兵即失配、整分区缓存作废重算。
 *   宿主忘记 invalidate 也不会放行已撤销的权限。
 * - granted/tiers 只比对已声明权限的值（未声明项不影响裁决，
 *   真源 effective 只取 declared∩granted）；declared 本身逐项比对，
 *   故新增声明必然触发失配。
 * - decide 的 session 批准只把「该 perm 是否已批准」布尔入键；
 *   once 档结果恒为 prompt，缓存 prompt 不产生放行。
 * - 未知 perm / URL 解析失败一律走真源现算，不缓存异常路径。
 * - invalidate(profileId?) 供宿主主动清（纵深防御，非正确性依赖；
 *   按 id 清需遍历已登记分区，登记表只存 WeakRef 式弱引用计数，
 *   实际以 id 索引到分区对象，profile 被回收后条目随 WeakMap 消失，
 *   id 索引在 invalidate 时顺带清理失效项）。
 * 收益：networkAllowed 原先每次请求对白名单逐条跑正则净化、
 * decide 每次重算 declared∩granted；哨兵比对是少量 === 比较。
 */
(function (global, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockPermissionCache = api;
})(typeof self !== 'undefined' ? self : this, function () {
  function snapshotOf(profile) {
    const declared = Array.isArray(profile.declared) ? profile.declared : null;
    const legacy = Array.isArray(profile.permissions) ? profile.permissions : null;
    const allow = Array.isArray(profile.networkAllowlist)
      ? profile.networkAllowlist : null;
    const granted = profile.granted && typeof profile.granted === 'object'
      ? profile.granted : null;
    const tiers = profile.tiers && typeof profile.tiers === 'object'
      ? profile.tiers : null;
    // 判定相关权限集 = declared ∪ legacy（真源 declaredOf 二选一，
    // 两者都比对更严）；granted/tiers 值只存这批键
    const perms = ['network', 'storage']; // 基线集恒入哨兵（未声明时真源取基线）
    for (const src of [declared, legacy]) {
      if (src) for (const p of src) if (!perms.includes(p)) perms.push(p);
    }
    return {
      declared, declaredCopy: declared ? declared.slice() : null,
      legacy, legacyCopy: legacy ? legacy.slice() : null,
      allow, allowCopy: allow ? allow.slice() : null,
      granted, tiers, perms,
      grantedVals: perms.map((p) => granted ? granted[p] : undefined),
      tierVals: perms.map((p) => tiers ? tiers[p] : undefined),
      decideCache: Object.create(null), networkCache: new Map(), entries: 0
    };
  }
  function sameList(ref, copy, cur) {
    if (ref === null) return !Array.isArray(cur);
    if (cur !== ref || cur.length !== copy.length) return false;
    for (let i = 0; i < copy.length; i++) if (cur[i] !== copy[i]) return false;
    return true;
  }
  function sentinelOk(snap, profile) {
    if (!sameList(snap.declared, snap.declaredCopy, profile.declared)) return false;
    if (!sameList(snap.legacy, snap.legacyCopy, profile.permissions)) return false;
    if (!sameList(snap.allow, snap.allowCopy, profile.networkAllowlist)) return false;
    const granted = profile.granted && typeof profile.granted === 'object'
      ? profile.granted : null;
    const tiers = profile.tiers && typeof profile.tiers === 'object'
      ? profile.tiers : null;
    if (granted !== snap.granted || tiers !== snap.tiers) return false;
    for (let i = 0; i < snap.perms.length; i++) {
      const p = snap.perms[i];
      if ((granted ? granted[p] : undefined) !== snap.grantedVals[i]) return false;
      if ((tiers ? tiers[p] : undefined) !== snap.tierVals[i]) return false;
    }
    return true;
  }

  function createDecisionCache(core, opts) {
    if (!core || typeof core.decide !== 'function') {
      throw new Error('permission-cache: core required');
    }
    let maxEntries = Math.max(16, (opts && opts.maxEntries) || 512);
    const byProfile = new WeakMap();
    const byId = new Map(); // id -> snap（invalidate 用；弱一致，见头注）
    let totalEntries = 0;
    const st = { hits: 0, misses: 0, evictions: 0, invalidations: 0 };
    function snapFor(profile) {
      if (!profile || typeof profile !== 'object') return null;
      let snap = byProfile.get(profile);
      if (snap && sentinelOk(snap, profile)) return snap;
      if (snap) { totalEntries -= snap.entries; st.invalidations++; }
      snap = snapshotOf(profile);
      byProfile.set(profile, snap);
      if (profile.id != null) byId.set(String(profile.id), snap);
      return snap;
    }
    function noteEntry(snap) {
      snap.entries++; totalEntries++;
      if (totalEntries > maxEntries) {
        // 全局上限：整分区清空（罕见路径，换取命中路径零 LRU 维护）
        totalEntries -= snap.entries;
        snap.decideCache = Object.create(null);
        snap.networkCache.clear();
        snap.entries = 0; st.evictions++;
      }
    }
    function decide(profile, perm, sessionApproved) {
      if (!core.isKnown || !core.isKnown(perm)) {
        return core.decide(profile, perm, sessionApproved);
      }
      const snap = snapFor(profile);
      if (!snap) return core.decide(profile, perm, sessionApproved);
      const approved = !!(sessionApproved &&
        (sessionApproved.has ? sessionApproved.has(perm) : sessionApproved[perm]));
      const slot = snap.decideCache[perm];
      if (slot && slot[approved ? 1 : 0] !== undefined) {
        st.hits++;
        return slot[approved ? 1 : 0];
      }
      st.misses++;
      const value = core.decide(profile, perm, sessionApproved);
      if (slot) slot[approved ? 1 : 0] = value;
      else {
        const fresh = [undefined, undefined];
        fresh[approved ? 1 : 0] = value;
        snap.decideCache[perm] = fresh;
      }
      noteEntry(snap);
      return value;
    }
    function networkAllowed(profile, url, userAllowlist) {
      let host;
      try { host = new URL(String(url)).hostname.toLowerCase(); }
      catch (e) { return core.networkAllowed(profile, url, userAllowlist); }
      if (!host) return core.networkAllowed(profile, url, userAllowlist);
      const snap = snapFor(profile);
      if (!snap) return core.networkAllowed(profile, url, userAllowlist);
      const user = Array.isArray(userAllowlist) ? userAllowlist.join(',')
        : (userAllowlist == null ? '-' : '?');
      const hit = snap.networkCache.get(host);
      if (hit && hit.user === user) { st.hits++; return hit.value; }
      st.misses++;
      const value = core.networkAllowed(profile, url, userAllowlist);
      if (!hit) noteEntry(snap);
      snap.networkCache.set(host, { user: user, value: value });
      return value;
    }
    function invalidate(profileId) {
      st.invalidations++;
      if (profileId == null) {
        for (const snap of byId.values()) {
          snap.decideCache = Object.create(null);
          snap.networkCache.clear(); snap.entries = 0;
        }
        byId.clear(); totalEntries = 0; return;
      }
      const snap = byId.get(String(profileId));
      if (snap) {
        totalEntries -= snap.entries;
        snap.decideCache = Object.create(null);
        snap.networkCache.clear(); snap.entries = 0;
      }
    }
    function configure(next) {
      if (next && next.maxEntries) maxEntries = Math.max(16, next.maxEntries);
    }
    function stats() {
      return Object.assign({}, st, {
        entries: totalEntries, maxEntries,
        hitRate: st.hits + st.misses ? st.hits / (st.hits + st.misses) : 0
      });
    }
    return { decide, networkAllowed, invalidate, configure, stats };
  }

  return { createDecisionCache };
});
