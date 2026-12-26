// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * storage-core.js — 分区缓存 / 快照纯逻辑（UMD，桌面与 PWA 同文件两份，
 * 改一处须同步另一处，kernel-test 断言逐字一致）。
 * - 分区隔离：每 partition（配置）有独立字节上限，单配置刷爆
 *   只淘汰自己，不挤掉其它配置；全局上限再兜底 LRU。
 * - 字节计量：字符串按 UTF-8 近似（length*? 见 byteSize），
 *   Buffer/Uint8Array 按 byteLength，其余按 JSON 长度估算。
 *   估算只用于淘汰决策，不作配额安全边界。
 * - snapshot()/restore()：只序列化可 JSON 化条目（字符串/数字/
 *   布尔/null/普通对象/数组）；Buffer 等二进制跳过并计数，
 *   恢复时逐条走 set 的上限校验，超限条目丢弃不抛错。
 * - 本模块不碰磁盘/DOM：宿主决定快照落哪、缓存什么。
 */
(function (global, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockStorageCore = api;
})(typeof self !== 'undefined' ? self : this, function () {
  function byteSize(v) {
    if (v == null) return 0;
    if (typeof v === 'string') {
      // UTF-8 上界近似：纯 ASCII 按长度，含非 ASCII 按 3 倍上界，
      // 宁可早淘汰不超配额；正则扫描走引擎快路径
      return /[^\x00-\x7f]/.test(v) ? v.length * 3 : v.length;
    }
    if (typeof v === 'number' || typeof v === 'boolean') return 8;
    if (typeof ArrayBuffer !== 'undefined' && v instanceof ArrayBuffer) return v.byteLength;
    if (typeof ArrayBuffer !== 'undefined' && ArrayBuffer.isView && ArrayBuffer.isView(v)) return v.byteLength;
    try { return byteSize(JSON.stringify(v) || ''); } catch (e) { return 1024; }
  }
  function jsonSafe(v) {
    if (v == null || typeof v === 'string' || typeof v === 'number' ||
        typeof v === 'boolean') return true;
    if (Array.isArray(v)) return v.every(jsonSafe);
    if (typeof v === 'object') {
      const proto = Object.getPrototypeOf(v);
      if (proto !== Object.prototype && proto !== null) return false;
      return Object.keys(v).every((k) => jsonSafe(v[k]));
    }
    return false;
  }

  function createPartitionCache(opts) {
    const o = opts || {};
    let maxBytes = Math.max(1024, o.maxBytes || 8 * 1024 * 1024);
    let maxEntries = Math.max(1, o.maxEntries || 1024);
    let perPartitionBytes = Math.max(1024,
      o.perPartitionBytes || Math.floor(maxBytes / 4));
    // key: partition + '\0' + name；Map 插入序 = LRU 序（get 时刷新）
    const map = new Map();
    const partBytes = new Map();
    let totalBytes = 0;
    const st = { hits: 0, misses: 0, sets: 0, evictions: 0, rejected: 0 };

    function drop(fullKey) {
      const e = map.get(fullKey);
      if (!e) return;
      map.delete(fullKey);
      totalBytes -= e.bytes;
      partBytes.set(e.partition, (partBytes.get(e.partition) || 0) - e.bytes);
    }
    function evictUntil(partition, incoming) {
      // 先在本分区内淘汰（隔离），再全局淘汰
      if (partition !== null) {
        while ((partBytes.get(partition) || 0) + incoming > perPartitionBytes) {
          let victim = null;
          for (const [k, e] of map) if (e.partition === partition) { victim = k; break; }
          if (!victim) break;
          drop(victim); st.evictions++;
        }
      }
      while ((totalBytes + incoming > maxBytes || map.size + 1 > maxEntries) && map.size) {
        drop(map.keys().next().value); st.evictions++;
      }
    }
    function set(partition, name, value) {
      const p = String(partition), k = p + '\0' + String(name);
      const bytes = byteSize(value) + byteSize(String(name)) + 32;
      if (bytes > perPartitionBytes || bytes > maxBytes) { st.rejected++; return false; }
      if (map.has(k)) drop(k);
      evictUntil(p, bytes);
      map.set(k, { partition: p, name: String(name), value, bytes, at: Date.now() });
      totalBytes += bytes;
      partBytes.set(p, (partBytes.get(p) || 0) + bytes);
      st.sets++;
      return true;
    }
    function get(partition, name) {
      const k = String(partition) + '\0' + String(name);
      const e = map.get(k);
      if (!e) { st.misses++; return undefined; }
      map.delete(k); map.set(k, e); // LRU 刷新
      st.hits++;
      return e.value;
    }
    function has(partition, name) { return map.has(String(partition) + '\0' + String(name)); }
    function del(partition, name) { drop(String(partition) + '\0' + String(name)); }
    function clearPartition(partition) {
      const p = String(partition);
      for (const [k, e] of Array.from(map)) if (e.partition === p) drop(k);
    }
    function clear() { map.clear(); partBytes.clear(); totalBytes = 0; }
    function configure(next) {
      const n = next || {};
      if (n.maxBytes) maxBytes = Math.max(1024, n.maxBytes);
      if (n.maxEntries) maxEntries = Math.max(1, n.maxEntries);
      if (n.perPartitionBytes) perPartitionBytes = Math.max(1024, n.perPartitionBytes);
      evictUntil(null, 0);
      // 分区上限收紧时逐分区淘汰
      for (const p of Array.from(partBytes.keys())) evictUntil(p, 0);
    }
    function snapshot() {
      const entries = [];
      let skipped = 0;
      for (const e of map.values()) {
        if (!jsonSafe(e.value)) { skipped++; continue; }
        entries.push({ p: e.partition, k: e.name, v: e.value, at: e.at });
      }
      return { version: 1, at: Date.now(), entries, skipped };
    }
    function restore(snap) {
      let restored = 0, dropped = 0;
      const list = snap && Array.isArray(snap.entries) ? snap.entries : [];
      for (const e of list) {
        if (!e || typeof e.p !== 'string' || typeof e.k !== 'string') { dropped++; continue; }
        if (set(e.p, e.k, e.v)) restored++; else dropped++;
      }
      return { restored, dropped };
    }
    function stats() {
      return Object.assign({}, st, {
        entries: map.size, bytes: totalBytes, maxBytes, maxEntries,
        perPartitionBytes, partitions: partBytes.size,
        hitRate: st.hits + st.misses ? st.hits / (st.hits + st.misses) : 0
      });
    }
    return { get, set, has, delete: del, clearPartition, clear,
             configure, snapshot, restore, stats };
  }

  return { createPartitionCache, byteSize };
});
