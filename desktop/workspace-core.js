// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * workspace-core.js — 桌面工作区纯逻辑（UMD：主进程 / 渲染层 / 自测共用）
 * 内容：配置库搜索·筛选·排序、批量操作归一、工作区（打开的配置+
 * 窗格布局）净化、存储/进程指标汇总、键盘快捷键表与原生菜单规格。
 * 不碰 Electron/DOM/磁盘：宿主负责采样、落盘与执行；本模块只做
 * 可复现的判定与汇总，输入一律按不可信数据净化（上限、去重、枚举）。
 */
(function (global, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockWorkspace = api;
})(typeof self !== 'undefined' ? self : this, function () {

  /* ---------------- 配置库查询：搜索 / 状态筛选 / 排序 ---------------- */
  const SORTS = ['recent', 'name', 'created', 'oldest'];
  const STATUS_FILTERS = ['all', 'running', 'suspended', 'docked'];

  function normalizeQuery(raw) {
    return String(raw == null ? '' : raw).trim().toLowerCase().slice(0, 120);
  }

  /* 搜索面：名称 / 入口 / 来源类型 / 已声明权限；空格分词 AND 匹配，
   * 让「游戏 lan」这类组合查询可用。 */
  function profileMatches(p, query) {
    const q = normalizeQuery(query);
    if (!q) return true;
    const hay = [
      p && p.name, p && p.entry, p && p.source,
      Array.isArray(p && p.permissions) ? p.permissions.join(' ') : '',
      p && p.encrypted ? 'encrypted 加密' : ''
    ].join(' ').toLowerCase();
    return q.split(/\s+/).every((tok) => hay.includes(tok));
  }

  function compareName(a, b) {
    const an = String((a && a.name) || ''), bn = String((b && b.name) || '');
    const c = an.localeCompare(bn, undefined, { numeric: true, sensitivity: 'base' });
    if (c) return c;
    return String((a && a.id) || '').localeCompare(String((b && b.id) || ''));
  }

  /**
   * queryProfiles(profiles, {query, sort, status, statusOf}) -> 新数组
   * statusOf(id) 由渲染层提供运行态；缺省全部视为 docked。
   * 排序稳定：主序相等时按名称→id，保证虚拟列表不跳动。
   */
  function queryProfiles(profiles, opts) {
    const o = opts || {};
    const sort = SORTS.includes(o.sort) ? o.sort : 'recent';
    const status = STATUS_FILTERS.includes(o.status) ? o.status : 'all';
    const statusOf = typeof o.statusOf === 'function' ? o.statusOf : () => 'docked';
    const out = (Array.isArray(profiles) ? profiles : []).filter((p) =>
      p && typeof p.id === 'string' &&
      profileMatches(p, o.query) &&
      (status === 'all' || statusOf(p.id) === status));
    const ts = (v) => (Number.isFinite(v) ? v : 0);
    out.sort((a, b) => {
      let c = 0;
      if (sort === 'recent') c = ts(b.updatedAt) - ts(a.updatedAt);
      else if (sort === 'created') c = ts(b.createdAt) - ts(a.createdAt);
      else if (sort === 'oldest') c = ts(a.createdAt) - ts(b.createdAt);
      else c = compareName(a, b);
      return c || compareName(a, b);
    });
    return out;
  }

  /* ---------------- 批量操作归一 ---------------- */
  const BATCH_ACTIONS = ['snapshot', 'export', 'clear-data', 'delete'];
  const BATCH_CAP = 100;

  /**
   * normalizeBatch(action, ids, knownIds) ->
   *   {action, ids, unknown, truncated} 或 null（动作非法/无有效 id）。
   * 去重保序、丢弃未知 id、封顶 BATCH_CAP，防渲染层传爆主进程。
   */
  function normalizeBatch(action, ids, knownIds) {
    if (!BATCH_ACTIONS.includes(action)) return null;
    const known = new Set(Array.isArray(knownIds) ? knownIds : []);
    const seen = new Set();
    const out = [];
    let unknown = 0, truncated = 0;
    for (const raw of Array.isArray(ids) ? ids : []) {
      const id = typeof raw === 'string' ? raw : '';
      if (!id || seen.has(id)) continue;
      seen.add(id);
      if (!known.has(id)) { unknown++; continue; }
      if (out.length >= BATCH_CAP) { truncated++; continue; }
      out.push(id);
    }
    if (!out.length) return null;
    return { action, ids: out, unknown, truncated };
  }

  /* ---------------- 工作区（会话恢复）净化 ----------------
   * 形状：{version:1, activeId, open:[{id, panes:[{deviceId, landscape}]}]}
   * 只存 id 与布局，不存页面状态/URL/存储内容；恢复时逐项对现存
   * 配置与机型表复验，已删配置/未知机型直接丢弃。 */
  const WORKSPACE_MAX_PROFILES = 8;
  const WORKSPACE_MAX_PANES = 12;

  function sanitizeWorkspace(raw, opts) {
    const o = opts || {};
    const profileIds = new Set(Array.isArray(o.profileIds) ? o.profileIds : []);
    const deviceIds = new Set(Array.isArray(o.deviceIds) ? o.deviceIds : []);
    const maxProfiles = Math.min(
      Number.isInteger(o.maxProfiles) && o.maxProfiles > 0
        ? o.maxProfiles : WORKSPACE_MAX_PROFILES, WORKSPACE_MAX_PROFILES);
    const maxPanes = Math.min(
      Number.isInteger(o.maxPanes) && o.maxPanes > 0
        ? o.maxPanes : WORKSPACE_MAX_PANES, WORKSPACE_MAX_PANES);
    const empty = { version: 1, activeId: null, open: [] };
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return empty;
    const open = [];
    const seen = new Set();
    let paneTotal = 0;
    for (const item of Array.isArray(raw.open) ? raw.open : []) {
      if (open.length >= maxProfiles || paneTotal >= maxPanes) break;
      const id = item && typeof item.id === 'string' ? item.id : '';
      if (!id || seen.has(id) || !profileIds.has(id)) continue;
      const panes = [];
      for (const pane of Array.isArray(item.panes) ? item.panes : []) {
        if (paneTotal + panes.length >= maxPanes) break;
        const deviceId = pane && typeof pane.deviceId === 'string' &&
          deviceIds.has(pane.deviceId) ? pane.deviceId : null;
        if (!deviceId) continue;
        panes.push({ deviceId, landscape: !!(pane && pane.landscape) });
      }
      if (!panes.length) continue;
      seen.add(id);
      paneTotal += panes.length;
      open.push({ id, panes });
    }
    const activeId = typeof raw.activeId === 'string' &&
      open.some((x) => x.id === raw.activeId)
      ? raw.activeId : (open.length ? open[0].id : null);
    return { version: 1, activeId, open };
  }

  /* ---------------- 存储汇总 ---------------- */
  function extOf(p) {
    const base = String(p || '').split('/').pop() || '';
    const dot = base.lastIndexOf('.');
    if (dot <= 0 || dot === base.length - 1) return '(无扩展名)';
    return base.slice(dot + 1).toLowerCase().slice(0, 16);
  }

  /**
   * summarizeStorage(entries[{path,size}]) ->
   *   {files, bytes, byExt:[{ext,files,bytes}] 前8, largest:[{path,size}] 前5}
   * 负数/非有限大小按 0 计；路径只保留相对形（宿主传入），不回显绝对路径。
   */
  function summarizeStorage(entries) {
    const list = Array.isArray(entries) ? entries : [];
    const byExt = new Map();
    let bytes = 0;
    const clean = [];
    for (const e of list) {
      if (!e || typeof e.path !== 'string') continue;
      const size = Number.isFinite(e.size) && e.size > 0 ? Math.floor(e.size) : 0;
      bytes += size;
      clean.push({ path: e.path.slice(0, 240), size });
      const ext = extOf(e.path);
      const row = byExt.get(ext) || { ext, files: 0, bytes: 0 };
      row.files++; row.bytes += size;
      byExt.set(ext, row);
    }
    return {
      files: clean.length,
      bytes,
      byExt: Array.from(byExt.values())
        .sort((a, b) => b.bytes - a.bytes || a.ext.localeCompare(b.ext))
        .slice(0, 8),
      largest: clean.slice()
        .sort((a, b) => b.size - a.size || a.path.localeCompare(b.path))
        .slice(0, 5)
    };
  }

  function formatBytes(n) {
    const v = Number.isFinite(n) && n > 0 ? n : 0;
    if (v < 1024) return v + ' B';
    const units = ['KB', 'MB', 'GB', 'TB'];
    let x = v / 1024, i = 0;
    while (x >= 1024 && i < units.length - 1) { x /= 1024; i++; }
    return (x >= 100 ? Math.round(x) : x.toFixed(1)) + ' ' + units[i];
  }

  /* ---------------- 进程指标汇总（app.getAppMetrics 形状） ---------------- */
  function summarizeMetrics(metrics) {
    const list = Array.isArray(metrics) ? metrics : [];
    const byType = new Map();
    let cpu = 0, memKB = 0;
    for (const m of list) {
      if (!m || typeof m !== 'object') continue;
      const type = typeof m.type === 'string' && m.type ? m.type.slice(0, 32) : 'Unknown';
      const c = m.cpu && Number.isFinite(m.cpu.percentCPUUsage)
        ? Math.max(0, m.cpu.percentCPUUsage) : 0;
      const mem = m.memory && Number.isFinite(m.memory.workingSetSize)
        ? Math.max(0, m.memory.workingSetSize) : 0;
      cpu += c; memKB += mem;
      const row = byType.get(type) || { type, processes: 0, cpuPercent: 0, memKB: 0 };
      row.processes++; row.cpuPercent += c; row.memKB += mem;
      byType.set(type, row);
    }
    const round1 = (v) => Math.round(v * 10) / 10;
    return {
      processes: Array.from(byType.values())
        .reduce((s, r) => s + r.processes, 0),
      cpuPercent: round1(cpu),
      memKB: Math.round(memKB),
      byType: Array.from(byType.values())
        .map((r) => ({ type: r.type, processes: r.processes,
          cpuPercent: round1(r.cpuPercent), memKB: Math.round(r.memKB) }))
        .sort((a, b) => b.memKB - a.memKB || a.type.localeCompare(b.type))
    };
  }

  /* ---------------- 快捷键表 ----------------
   * mod = Cmd（mac）/ Ctrl（win·linux）。与全局剪贴板导入
   * Cmd/Ctrl+Shift+I 不冲突；DevTools 在 mac 用 Cmd+Alt+I，
   * win/linux 用 F12。switch-N 为 Cmd/Ctrl+1..9 切可见配置。
   * labelKey 对应 shared.js i18n；accelerator 供 Electron 菜单。 */
  const SHORTCUTS = [
    { action: 'search', key: 'k', mod: true, labelKey: 'scSearch', accelerator: 'CommandOrControl+K' },
    { action: 'import-html', key: 'o', mod: true, labelKey: 'importHtml', accelerator: 'CommandOrControl+O' },
    { action: 'paste-code', key: 'p', mod: true, shift: true, labelKey: 'pasteCode', accelerator: 'CommandOrControl+Shift+P' },
    { action: 'settings', key: ',', mod: true, labelKey: 'settings', accelerator: 'CommandOrControl+,' },
    { action: 'reload-pane', key: 'r', mod: true, labelKey: 'reload', accelerator: 'CommandOrControl+R' },
    { action: 'rotate-pane', key: 'r', mod: true, shift: true, labelKey: 'rotate', accelerator: 'CommandOrControl+Shift+R' },
    { action: 'add-pane', key: 'd', mod: true, shift: true, labelKey: 'addPane', accelerator: 'CommandOrControl+Shift+D' },
    { action: 'screenshot', key: 's', mod: true, shift: true, labelKey: 'screenshot', accelerator: 'CommandOrControl+Shift+S' },
    { action: 'suspend', key: 'h', mod: true, shift: true, labelKey: 'suspend', accelerator: 'CommandOrControl+Shift+H' },
    { action: 'console', key: 'j', mod: true, labelKey: 'console', accelerator: 'CommandOrControl+J' },
    { action: 'diagnostics', key: 'j', mod: true, shift: true, labelKey: 'diagnostics', accelerator: 'CommandOrControl+Shift+J' },
    { action: 'shortcuts', key: '/', mod: true, labelKey: 'shortcuts', accelerator: 'CommandOrControl+/' }
  ];
  const DEVTOOLS_SHORTCUT = {
    action: 'devtools', labelKey: 'devtools',
    acceleratorMac: 'Command+Alt+I', acceleratorOther: 'F12'
  };

  /**
   * matchShortcut(ev, platform) -> action | 'switch-1'..'switch-9' | null
   * ev 为 KeyboardEvent 形状 {key, metaKey, ctrlKey, shiftKey, altKey}。
   * 带 Alt 的组合一律不匹配（mac DevTools 由菜单加速键承接，
   * 避免与系统/输入法组合键打架）；纯修饰键不匹配。
   */
  function matchShortcut(ev, platform) {
    if (!ev || typeof ev.key !== 'string') return null;
    const mac = platform === 'darwin';
    const mod = mac ? !!ev.metaKey : !!ev.ctrlKey;
    if (!mod || ev.altKey) return null;
    if (mac && ev.ctrlKey) return null;
    if (!mac && ev.metaKey) return null;
    const key = ev.key.toLowerCase();
    if (/^[1-9]$/.test(key) && !ev.shiftKey) return 'switch-' + key;
    for (const s of SHORTCUTS) {
      if (s.key === key && !!s.shift === !!ev.shiftKey) return s.action;
    }
    return null;
  }

  function shortcutLabel(s, platform) {
    const mod = platform === 'darwin' ? '⌘' : 'Ctrl+';
    const shift = s.shift ? (platform === 'darwin' ? '⇧' : 'Shift+') : '';
    const key = s.key.length === 1 ? s.key.toUpperCase() : s.key;
    return mod + shift + key;
  }

  /* ---------------- 原生菜单规格 ----------------
   * 纯数据：{label, submenu:[{label, action?, accelerator?, role?, type?}]}
   * 主进程把 action 映射为发给渲染层的 evt:menu，role 直通 Electron
   * （保留复制/粘贴/退出/全屏等系统行为，自定义菜单不许把它们弄丢）。
   * labels 由主进程按当前语言从 shared.js 取好传入。 */
  function menuSpec(labels, platform) {
    const L = labels || {};
    const mac = platform === 'darwin';
    const byAction = {};
    for (const s of SHORTCUTS) byAction[s.action] = s;
    const item = (action) => ({
      label: L[action] || action,
      action,
      accelerator: byAction[action] ? byAction[action].accelerator : undefined
    });
    const menus = [];
    if (mac) {
      menus.push({ label: L.appName || 'StarDock', submenu: [
        { role: 'about' },
        { type: 'separator' },
        item('settings'),
        { type: 'separator' },
        { role: 'hide' }, { role: 'hideOthers' }, { role: 'unhide' },
        { type: 'separator' },
        { role: 'quit' }
      ] });
    }
    menus.push({ label: L.menuFile || 'File', submenu: [
      item('import-html'),
      item('paste-code'),
      item('search'),
      { type: 'separator' },
      ...(mac ? [] : [item('settings'), { type: 'separator' }, { role: 'quit' }])
    ] });
    menus.push({ label: L.menuEdit || 'Edit', submenu: [
      { role: 'undo' }, { role: 'redo' }, { type: 'separator' },
      { role: 'cut' }, { role: 'copy' }, { role: 'paste' },
      { role: 'selectAll' }
    ] });
    menus.push({ label: L.menuView || 'View', submenu: [
      item('reload-pane'),
      item('rotate-pane'),
      item('add-pane'),
      item('screenshot'),
      item('suspend'),
      { type: 'separator' },
      item('console'),
      item('diagnostics'),
      { label: L.devtools || 'DevTools', action: 'devtools',
        accelerator: mac ? DEVTOOLS_SHORTCUT.acceleratorMac
          : DEVTOOLS_SHORTCUT.acceleratorOther },
      { type: 'separator' },
      { role: 'togglefullscreen' }
    ] });
    menus.push({ label: L.menuWindow || 'Window', submenu: [
      { role: 'minimize' }, { role: 'zoom' },
      ...(mac ? [{ type: 'separator' }, { role: 'front' }]
        : [{ role: 'close' }])
    ] });
    menus.push({ label: L.menuHelp || 'Help', submenu: [
      item('shortcuts')
    ] });
    return menus;
  }

  return {
    SORTS, STATUS_FILTERS, normalizeQuery, profileMatches, queryProfiles,
    BATCH_ACTIONS, BATCH_CAP, normalizeBatch,
    WORKSPACE_MAX_PROFILES, WORKSPACE_MAX_PANES, sanitizeWorkspace,
    summarizeStorage, formatBytes, summarizeMetrics,
    SHORTCUTS, DEVTOOLS_SHORTCUT, matchShortcut, shortcutLabel, menuSpec
  };
});
