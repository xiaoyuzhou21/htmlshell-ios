// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * background-sync.js — 桌面后台同步与小组件小窗的纯逻辑
 * （主进程 main.js 持有定时器/托盘/窗口，本模块只做可测的
 * 归一化、到期判定与小窗 HTML 生成）。
 *
 * 桌面没有移动端那种系统级周期任务 API 给普通应用：真实现
 * 是主进程常驻调度（关主窗口后托盘常驻继续跑，powerMonitor
 * 唤醒/联网时补查），可选登录时隐藏启动（runAtLogin，用户
 * 在 register 时显式要求才设置）。用户从托盘退出后不再触发，
 * 下次启动时逾期任务立即补跑一次——如实写进
 * docs/capability-api.md，不假装装了 launchd/计划任务。
 */

const MIN_INTERVAL_MINUTES = 15;
const MAX_INTERVAL_MINUTES = 1440;

function clampIntervalMinutes(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 60;
  return Math.min(MAX_INTERVAL_MINUTES,
    Math.max(MIN_INTERVAL_MINUTES, Math.round(n)));
}

function cleanTag(tag) {
  return String(tag || 'stardock-sync').slice(0, 64)
    .replace(/[^\w-]/g, '-') || 'stardock-sync';
}

/* 归一化一条注册记录；url 非 https 返回 null（调用方拒绝）。 */
function sanitizeRegistration(input, profileId, now) {
  const o = input && typeof input === 'object' ? input : {};
  let url = '';
  if (o.url) {
    try {
      const u = new URL(String(o.url));
      if (u.protocol !== 'https:') return null;
      url = u.href.slice(0, 2048);
    } catch (e) { return null; }
  }
  const interval = clampIntervalMinutes(o.minIntervalMinutes);
  const at = Number(now) || Date.now();
  return {
    profileId: String(profileId || ''),
    tag: cleanTag(o.tag),
    url,
    minIntervalMinutes: interval,
    requiresNetwork: o.requiresNetwork !== false,
    requiresCharging: !!o.requiresCharging,
    runAtLogin: !!o.runAtLogin,
    registeredAt: at,
    lastFiredAt: 0,
    lastStatus: '',
    nextAt: at + interval * 60000
  };
}

/* 从落盘 JSON 恢复时逐条清洗，坏记录丢弃。 */
function sanitizeState(raw) {
  const state = { registrations: [], pending: [], widget: null };
  if (!raw || typeof raw !== 'object') return state;
  if (Array.isArray(raw.registrations)) {
    for (const item of raw.registrations.slice(0, 128)) {
      if (!item || typeof item !== 'object' || !item.profileId) continue;
      const reg = sanitizeRegistration(item, item.profileId,
        Number(item.registeredAt) || Date.now());
      if (!reg) continue;
      reg.lastFiredAt = Number(item.lastFiredAt) || 0;
      reg.lastStatus = String(item.lastStatus || '').slice(0, 64);
      reg.nextAt = Number(item.nextAt) ||
        reg.registeredAt + reg.minIntervalMinutes * 60000;
      state.registrations.push(reg);
    }
  }
  if (Array.isArray(raw.pending)) {
    for (const item of raw.pending.slice(-64)) {
      if (!item || typeof item !== 'object' || !item.tag) continue;
      state.pending.push({
        profileId: String(item.profileId || ''),
        tag: cleanTag(item.tag),
        firedAt: Number(item.firedAt) || 0,
        source: String(item.source || 'desktop').slice(0, 32),
        status: String(item.status || '').slice(0, 64)
      });
    }
  }
  if (raw.widget && typeof raw.widget === 'object') {
    state.widget = {
      profileId: String(raw.widget.profileId || ''),
      title: String(raw.widget.title || '').slice(0, 60),
      text: String(raw.widget.text || '').slice(0, 200),
      url: /^https?:\/\//i.test(String(raw.widget.url || ''))
        ? String(raw.widget.url).slice(0, 2048) : '',
      x: Number.isFinite(Number(raw.widget.x))
        ? Number(raw.widget.x) : null,
      y: Number.isFinite(Number(raw.widget.y))
        ? Number(raw.widget.y) : null,
      open: !!raw.widget.open
    };
  }
  return state;
}

function dueRegistrations(registrations, now, online) {
  return (registrations || []).filter((reg) =>
    reg.nextAt <= now && (!reg.requiresNetwork || online));
}

/* 触发后推进下一次：从 now 起算，避免长关机后连环补跑。 */
function advance(reg, now, status) {
  reg.lastFiredAt = now;
  reg.lastStatus = String(status || '').slice(0, 64);
  reg.nextAt = now + reg.minIntervalMinutes * 60000;
  return reg;
}

function escapeHtml(value) {
  return String(value == null ? '' : value)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/>/g, '&gt;').replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/* 小组件小窗页面：纯展示 + 两个动作链接（主进程拦截导航）。
 * 内容全部转义，CSP 禁脚本。 */
function widgetHtml(widget) {
  const title = escapeHtml(widget && widget.title || '星坞 StarDock');
  const text = escapeHtml(widget && widget.text || '');
  return '<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">'
    + '<meta http-equiv="Content-Security-Policy" '
    + 'content="default-src \'none\'; style-src \'unsafe-inline\'">'
    + '<style>'
    + 'html,body{margin:0;height:100%;font-family:-apple-system,'
    + '"PingFang SC","Microsoft YaHei",sans-serif;color:#eaf2ff;'
    + 'background:linear-gradient(135deg,#1d4e7e,#071a30);'
    + 'overflow:hidden;-webkit-app-region:drag;user-select:none}'
    + '.box{padding:16px 18px;height:100%;box-sizing:border-box;'
    + 'display:flex;flex-direction:column;gap:6px}'
    + 'h1{font-size:17px;margin:0;color:#ffe9a8;white-space:nowrap;'
    + 'overflow:hidden;text-overflow:ellipsis}'
    + 'p{font-size:13px;line-height:1.55;margin:0;color:#cfe2ff;'
    + 'display:-webkit-box;-webkit-line-clamp:3;'
    + '-webkit-box-orient:vertical;overflow:hidden}'
    + '.row{margin-top:auto;display:flex;gap:8px;'
    + '-webkit-app-region:no-drag}'
    + 'a{color:#0b2a4a;background:linear-gradient(135deg,#ffe9a8,'
    + '#7fe3c3);text-decoration:none;font-size:13px;font-weight:600;'
    + 'padding:6px 14px;border-radius:999px}'
    + 'a.close{background:rgba(255,255,255,.14);color:#eaf2ff;'
    + 'border:1px solid rgba(255,255,255,.35)}'
    + '</style></head><body><div class="box">'
    + '<h1>' + title + '</h1><p>' + text + '</p>'
    + '<div class="row"><a href="stardock-widget://open">打开</a>'
    + '<a class="close" href="stardock-widget://close">关闭小窗</a>'
    + '</div></div></body></html>';
}

module.exports = {
  MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES,
  clampIntervalMinutes, cleanTag, sanitizeRegistration,
  sanitizeState, dueRegistrations, advance, escapeHtml, widgetHtml
};
