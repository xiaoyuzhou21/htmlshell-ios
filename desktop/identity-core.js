// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * identity-core.js — 身份边界纯逻辑（无 Electron 依赖，可单测）
 *
 * 桥绑定 profile + origin + frame：内容能力桥（StarDock /
 * StarDockLAN）只属于该配置自己的虚拟源 sdock://p-<profileId>
 * 的主框架。guest 导航到远程 https、file、data 或其它配置的
 * sdock 源后，桥与 session 权限一律失效（远程默认无桥）；
 * 回到本配置源才恢复。profileId 本身不是凭据：跨配置读取
 * sdock:// 还须 partition 与源 id 一致（见 sdockRequestAllowed）。
 */
const PROFILE_ID_RE = /^[A-Za-z0-9_-]{1,64}$/;

function profileOrigin(profileId) {
  return 'sdock://p-' + profileId;
}
function partitionOf(profileId) {
  return 'persist:stardock-' + profileId;
}
/* partition 字符串 -> profileId（非法形态返回 null） */
function profileIdOfPartition(partition) {
  const m = /^persist:stardock-([A-Za-z0-9_-]{1,64})$/
    .exec(String(partition || ''));
  return m ? m[1] : null;
}
/* sdock URL -> {profileId, pathname}；非 sdock/非法 host 返回 null。
 * host 必须恰为 p-<id>：子域、端口、userinfo 形态一律不认。 */
function parseSdockUrl(url) {
  let u;
  try { u = new URL(String(url || '')); } catch (e) { return null; }
  if (u.protocol !== 'sdock:') return null;
  if (u.username || u.password || u.port) return null;
  const m = /^p-([A-Za-z0-9_-]{1,64})$/.exec(u.hostname);
  if (!m) return null;
  return { profileId: m[1], pathname: u.pathname || '/' };
}
function isProfileOriginUrl(url, profileId) {
  if (!profileId || !PROFILE_ID_RE.test(String(profileId))) return false;
  const parsed = parseSdockUrl(url);
  return !!parsed && parsed.profileId === String(profileId);
}
/* origin 字符串（details.securityOrigin / Origin 头）是否恰为本配置源 */
function isProfileOrigin(origin, profileId) {
  return String(origin || '') === profileOrigin(profileId) &&
    !!profileId && PROFILE_ID_RE.test(String(profileId));
}
/*
 * 桥调用裁决：{url, profileId, isMainFrame}。
 * isMainFrame 明确为 false 时拒绝（子框架不继承桥）；
 * 未知（undefined）只在调用方已确认为主框架通道时才可放行，
 * 故此处要求 isMainFrame !== false 且源精确匹配。
 */
function guestBridgeAllowed(ctx) {
  const c = ctx || {};
  if (c.isMainFrame === false) return false;
  return isProfileOriginUrl(c.url, c.profileId);
}
/*
 * sdock:// 协议处理裁决：请求源 id 必须等于该 session partition
 * 的配置 id。知道别人 profileId（旧 id 仅约 32bit 随机）也不能
 * 跨配置读文件；新配置 id 为 128bit 随机（main.js createProfile）。
 */
function sdockRequestAllowed(partition, url) {
  const owner = profileIdOfPartition(partition);
  if (!owner) return false;
  const parsed = parseSdockUrl(url);
  return !!parsed && parsed.profileId === owner;
}
/*
 * guest 顶层导航裁决：本配置 sdock 源、http(s)（远程页可看，
 * 但无桥无权限）、about:blank 放行；file/data/blob 与其它
 * 配置的 sdock 源拒绝（防借道读本地文件或冒用他配置身份）。
 */
function guestNavigationAllowed(url, profileId) {
  const s = String(url || '');
  if (s === 'about:blank') return true;
  let u;
  try { u = new URL(s); } catch (e) { return false; }
  if (u.protocol === 'http:' || u.protocol === 'https:') return true;
  if (u.protocol === 'sdock:') return isProfileOriginUrl(s, profileId);
  return false;
}
/*
 * LAN 房间应用绑定裁决：房间只绑一个 profile。
 * boundProfileId 为空 = 未绑定（首个声明 lan 的发送方认领，
 * 由 main.js 落绑定）；已绑定时只有该 profile 可收发。
 */
function lanBoundAllows(boundProfileId, profileId) {
  if (!profileId) return false;
  if (!boundProfileId) return true;
  return boundProfileId === profileId;
}
/*
 * discoverLAN 回给内容页的快照净化：只留状态摘要与 peer 的
 * id/name/role，绝不带配对码、邀请链接、二维码、secret、
 * IP/端口。宿主 UI 走 lan:snapshot（用户自己的界面），不经此。
 */
function sanitizeLanSnapshotForGuest(snapshot) {
  const s = (snapshot && snapshot.state) || {};
  const peers = Array.isArray(snapshot && snapshot.peers)
    ? snapshot.peers : [];
  return {
    state: {
      connected: !!s.connected,
      role: typeof s.role === 'string' ? s.role : 'none',
      room: typeof s.room === 'string' ? s.room.slice(0, 80) : '',
      peerCount: typeof s.peerCount === 'number' ? s.peerCount : peers.length,
      encMode: typeof s.encMode === 'string' ? s.encMode : null,
      encVerified: s.encVerified === true,
      selfRole: typeof s.selfRole === 'string' ? s.selfRole : 'player'
    },
    peers: peers.slice(0, 64).map((p) => ({
      id: p && p.id != null ? String(p.id).slice(0, 128) : '',
      name: p && typeof p.name === 'string' ? p.name.slice(0, 80) : '',
      role: p && typeof p.role === 'string' ? p.role : 'player'
    }))
  };
}

module.exports = {
  PROFILE_ID_RE, profileOrigin, partitionOf, profileIdOfPartition,
  parseSdockUrl, isProfileOriginUrl, isProfileOrigin,
  guestBridgeAllowed, sdockRequestAllowed, guestNavigationAllowed,
  lanBoundAllows, sanitizeLanSnapshotForGuest
};
