// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * preload.js — 主窗口预加载（contextIsolation 下唯一桥）
 * 只暴露白名单 IPC 的具名方法，渲染层拿不到 ipcRenderer 本体。
 */
const { contextBridge, ipcRenderer, webUtils } = require('electron');

const INVOKE_CHANNELS = new Set([
  'app:info', 'settings:get', 'settings:set', 'perf:state',
  'workspace:get', 'workspace:set', 'diagnostics:get', 'profiles:batch',
  'profiles:list', 'profiles:import-dialog', 'profiles:import-path',
  'profiles:import-code', 'profiles:update-site', 'profiles:rename',
  'profiles:delete', 'profiles:clear-data', 'profiles:open-folder',
  'profiles:snapshots', 'profiles:snapshot-create', 'profiles:snapshot-restore',
  'profiles:snapshot-delete', 'profiles:export', 'profiles:import-backup',
  'screenshot:save',
  'update:check', 'shell:open-github', 'shell:open-url',
  'lan:snapshot', 'lan:host', 'lan:discover', 'lan:join', 'lan:leave', 'lan:send',
  'devpush:pick', 'devpush:discover', 'devpush:send', 'devpush:qr', 'devpush:hot', 'devpush:state', 'devpush:export',
  'catalog:import', 'capability:action', 'permissions:get', 'permissions:set',
  'permissions:revoke', 'permissions:restore', 'permissions:log-clear',
  'permissions:global-revoke-sensitive', 'permissions:user-allow-host', 'clipboard:write', 'skill:copy', 'skill:open-repo', 'skill:import-dialog', 'skill:import-path', 'skill:pending'
]);
const EVENT_CHANNELS = new Set(['evt:files-changed', 'evt:perf', 'evt:lan', 'evt:devpush', 'evt:theme', 'quick-imported', 'quick-join', 'evt:skill-open', 'evt:skill-package', 'evt:sync', 'evt:open-profile', 'evt:menu', 'evt:open-external-failed']);

contextBridge.exposeInMainWorld('stardock', {
  invoke(channel, arg) {
    if (!INVOKE_CHANNELS.has(channel)) return Promise.reject(new Error('IPC channel not allowed: ' + channel));
    return ipcRenderer.invoke(channel, arg);
  },
  on(channel, cb) {
    if (!EVENT_CHANNELS.has(channel) || typeof cb !== 'function') return () => {};
    const listener = (_event, payload) => cb(payload);
    ipcRenderer.on(channel, listener);
    return () => ipcRenderer.removeListener(channel, listener);
  },
  /** 拖放文件取本地路径（Electron 32+ 用 webUtils，File.path 已移除） */
  pathForFile(file) {
    try { return webUtils.getPathForFile(file); } catch (e) { return ''; }
  }
});
