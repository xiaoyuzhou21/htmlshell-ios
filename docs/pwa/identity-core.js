// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * identity-core.js — PWA 身份边界纯逻辑（UMD，可单测）
 *
 * 权限记录的键必须是内容身份（SHA-256 哈希），不能是
 * manifest.id 或标题：那两者都是内容自报的，任何页面写上
 * 别人的 id 就能继承其已授权权限。manifest.id/标题只作
 * 展示标签。内容或声明权限变化 = 新身份，不继承旧授权。
 *
 * 新增/首次声明的敏感权限默认不授予（granted=false），
 * 须用户在授权弹窗或权限面板主动开启；基线 network/storage
 * 与未声明默认集一致。旧版以 manifest.id/标题为键的记录
 * 不再被读取（不继承，宁可重新授权）。
 */
(function (global, factory) {
  var api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockIdentityCore = api;
})(typeof self !== 'undefined' ? self : this, function () {
  function appKeyForHash(hex) {
    var h = String(hex || '').toLowerCase();
    if (!/^[0-9a-f]{64}$/.test(h)) return null;
    return 'app:sha256:' + h;
  }
  /* 首次记录的 granted：基线开、敏感关（待用户主动授权） */
  function initialGranted(declared, baseline) {
    var out = {};
    (declared || []).forEach(function (p) {
      out[p] = (baseline || []).indexOf(p) >= 0;
    });
    return out;
  }
  /*
   * 声明集变化时合并 granted/tiers：保留项维持用户开关，
   * 新增项一律 granted=false（不自动授予，哪怕是更新包），
   * 移除项丢弃。返回 {granted, tiers, added, removed}。
   */
  function mergeDeclaredGrants(oldDeclared, newDeclared,
      oldGranted, oldTiers, defaultTiers) {
    var granted = {}, tiers = {}, added = [], removed = [];
    (newDeclared || []).forEach(function (p) {
      if ((oldDeclared || []).indexOf(p) < 0) {
        added.push(p);
        granted[p] = false;
      } else {
        granted[p] = !(oldGranted && oldGranted[p] === false);
      }
      tiers[p] = (oldTiers && oldTiers[p]) ||
        (defaultTiers && defaultTiers[p]) || 'session';
    });
    (oldDeclared || []).forEach(function (p) {
      if ((newDeclared || []).indexOf(p) < 0) removed.push(p);
    });
    return { granted: granted, tiers: tiers, added: added, removed: removed };
  }
  /*
   * 内容页 postMessage 可信裁决：沙箱 srcdoc iframe 是不透明
   * 源（origin 序列化为 'null'），无法用 origin 区分是哪一页；
   * 故外壳每次打开生成随机 token 注入引导脚本，消息必须带
   * 对 token，且调用方另行核对 e.source === iframe.contentWindow。
   * 回复只能发给该 contentWindow 并带 token（targetOrigin 因
   * 不透明源只能用 '*'，靠 window 引用 + token 绑定收件人）。
   */
  function isTrustedMessage(msg) {
    var m = msg || {};
    return m.origin === 'null' &&
      typeof m.token === 'string' && m.token.length >= 32 &&
      typeof m.expectedToken === 'string' &&
      m.token === m.expectedToken;
  }
  return {
    appKeyForHash: appKeyForHash,
    initialGranted: initialGranted,
    mergeDeclaredGrants: mergeDeclaredGrants,
    isTrustedMessage: isTrustedMessage
  };
});
