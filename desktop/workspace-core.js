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

  /* ---------------- 命令面板（Ctrl/Cmd+K） ----------------
   * 纯逻辑：命令表、打分过滤、键盘选择、最近项目拼装。执行在
   * 渲染层复用既有按钮/IPC，本模块不新增任何能力面：needs 只是
   * 前置条件标注（无当前配置/无最近项目/无上次手机时置灰并说明
   * 原因），真正校验仍在主进程既有处理器里。标签双语内嵌于此，
   * 不进 shared.js（跨端逐字副本不在桌面改动范围内）。 */
  const PALETTE_GROUPS = {
    recent: { zh: '最近项目', en: 'Recent' },
    import: { zh: '导入', en: 'Import' },
    share: { zh: '发送与分享', en: 'Send & share' },
    dev: { zh: '开发者', en: 'Developer' },
    app: { zh: '应用', en: 'App' },
    pane: { zh: '当前窗格', en: 'Current pane' },
    profile: { zh: '配置', en: 'Profiles' },
    handoff: { zh: '工具交接', en: 'Handoff' }
  };
  const PALETTE_COMMANDS = [
    { id: 'repush-recent', group: 'recent', needs: 'project+phone',
      zh: '一键重推最近项目到手机', en: 'Re-push recent project to phone',
      keywords: 'repush resend devpush phone 重推 重新发送 手机 热同步' },
    { id: 'reopen-recent-project', group: 'recent', needs: 'project',
      zh: '重新打开最近项目（重新导入）', en: 'Reopen recent project (re-import)',
      keywords: 'reopen recent project reimport 重新打开 最近项目 重新导入' },
    { id: 'import-html', group: 'import',
      zh: '导入 HTML', en: 'Import HTML',
      keywords: 'import html open file 导入 打开 文件' },
    { id: 'import-zip', group: 'import',
      zh: '导入 ZIP 整站 / .stardock 包', en: 'Import ZIP site / .stardock package',
      keywords: 'import zip stardock package 导入 整站 包' },
    { id: 'import-folder', group: 'import',
      zh: '导入文件夹', en: 'Import folder',
      keywords: 'import folder directory 导入 文件夹 目录' },
    { id: 'paste-code', group: 'import',
      zh: '粘贴代码导入', en: 'Paste code to import',
      keywords: 'paste code clipboard import 粘贴 代码 剪贴板 导入' },
    { id: 'import-backup', group: 'import',
      zh: '恢复完整备份', en: 'Restore full backup',
      keywords: 'restore backup import 恢复 备份 导入' },
    { id: 'send-to-phone', group: 'share',
      zh: '发送到手机', en: 'Send to phone',
      keywords: 'send phone devpush push 发送 手机 推送' },
    { id: 'package-share', group: 'share', needs: 'project',
      zh: '打包分享（导出 .stardock 包）', en: 'Package & share (export .stardock)',
      keywords: 'package export share stardock 打包 分享 导出' },
    { id: 'qr-share', group: 'share', needs: 'project',
      zh: '生成扫码导入二维码', en: 'QR code for phone import',
      keywords: 'qr scan share 二维码 扫码 分享' },
    { id: 'dev-console', group: 'dev',
      zh: '开发者面板 · 控制台', en: 'Developer panel · Console',
      keywords: 'developer console log panel 开发者 控制台 日志 面板' },
    { id: 'dev-storage', group: 'dev',
      zh: '开发者面板 · 存储诊断', en: 'Developer panel · Storage',
      keywords: 'developer storage diagnostics 开发者 存储 诊断' },
    { id: 'dev-perf', group: 'dev',
      zh: '开发者面板 · 性能', en: 'Developer panel · Performance',
      keywords: 'developer performance metrics 开发者 性能 指标' },
    { id: 'devtools', group: 'dev', needs: 'active',
      zh: '开发者工具 DevTools', en: 'DevTools',
      keywords: 'devtools inspect element 开发者工具 检查' },
    { id: 'shortcuts', group: 'dev',
      zh: '快捷键表', en: 'Keyboard shortcuts',
      keywords: 'shortcuts keys hotkey 快捷键 按键' },
    { id: 'catalog', group: 'app',
      zh: '星坞精选', en: 'StarDock Picks',
      keywords: 'catalog picks store 精选 目录' },
    { id: 'lan', group: 'app',
      zh: '局域网联机', en: 'LAN multiplayer',
      keywords: 'lan multiplayer room 局域网 联机 房间' },
    { id: 'skill-center', group: 'app',
      zh: 'Skill 中心', en: 'Skill Center',
      keywords: 'skill ai assistant 技能 助手' },
    { id: 'settings', group: 'app',
      zh: '设置', en: 'Settings',
      keywords: 'settings preferences options 设置 偏好' },
    { id: 'reload-pane', group: 'pane', needs: 'active',
      zh: '刷新当前窗格', en: 'Reload current pane',
      keywords: 'reload refresh 刷新 重载' },
    { id: 'rotate-pane', group: 'pane', needs: 'active',
      zh: '横竖屏切换', en: 'Rotate pane',
      keywords: 'rotate landscape portrait 横竖屏 旋转' },
    { id: 'add-pane', group: 'pane', needs: 'active',
      zh: '加一屏', en: 'Add a pane',
      keywords: 'add pane screen split 加一屏 分屏 多屏' },
    { id: 'screenshot', group: 'pane', needs: 'active',
      zh: '截图 PNG', en: 'Screenshot PNG',
      keywords: 'screenshot capture png 截图' },
    { id: 'suspend', group: 'pane', needs: 'active',
      zh: '挂起当前配置', en: 'Suspend current profile',
      keywords: 'suspend freeze 挂起 冻结' },
    { id: 'handoff-copy-instruction', group: 'handoff',
      zh: '复制 agent 交接指令', en: 'Copy agent handoff instruction',
      keywords: 'handoff agent instruction copy mcp cli skill 交接 指令 复制 工具 接续' },
    { id: 'handoff-export-state', group: 'handoff',
      zh: '导出状态交接包（复制 JSON）', en: 'Export state handoff package (copy JSON)',
      keywords: 'handoff export state json mcp cli pwa phone 交接 导出 状态 接续' },
    { id: 'handoff-import', group: 'handoff',
      zh: '打开 / 导入交接包', en: 'Open / import handoff package',
      keywords: 'handoff import open package json 交接 导入 打开 接续' }
  ];
  const PALETTE_LIMIT = 30;
  const PALETTE_RECENT_PROFILES = 5;

  function baseNameOf(p) {
    const s = String(p == null ? '' : p).replace(/[\\/]+$/, '');
    const cut = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
    return (cut >= 0 ? s.slice(cut + 1) : s).slice(0, 80);
  }

  /** 最近更新的配置（去重、封顶、不改原数组）。 */
  function recentProfiles(profiles, limit) {
    const cap = Number.isInteger(limit) && limit > 0
      ? Math.min(limit, 200) : PALETTE_RECENT_PROFILES;
    const seen = new Set();
    return (Array.isArray(profiles) ? profiles : [])
      .filter((p) => p && typeof p.id === 'string' && p.id &&
        !seen.has(p.id) && seen.add(p.id))
      .sort((a, b) => (Number.isFinite(b.updatedAt) ? b.updatedAt : 0) -
        (Number.isFinite(a.updatedAt) ? a.updatedAt : 0) ||
        compareName(a, b))
      .slice(0, cap);
  }

  function paletteDisabled(cmd, ctx) {
    const needs = cmd.needs || '';
    if (needs.includes('active') && !ctx.hasActive) {
      return { zh: '先打开一个配置', en: 'Open a profile first' };
    }
    if (needs.includes('project') && !ctx.hasProject) {
      return { zh: '还没有最近项目，先在「发送到手机」里选一次',
        en: 'No recent project yet — pick one in “Send to phone” first' };
    }
    if (needs.includes('phone') && !ctx.hasPhone) {
      return { zh: '还没有上次的手机，先在「发送到手机」里发一次',
        en: 'No previous phone yet — send once via “Send to phone” first' };
    }
    return null;
  }

  /**
   * buildPaletteItems({profiles, activeId, statusOf, devpush}) -> items
   * devpush 为主进程 devpush:state 形状 {projectPath, lastPhone}；
   * 只取项目 basename 与手机名/地址做提示，不回显完整路径。
   * 空查询时渲染层按此序展示：最近项目动作 → 最近配置 → 全部命令。
   */
  function buildPaletteItems(ctx) {
    const c = ctx || {};
    const dp = c.devpush && typeof c.devpush === 'object' ? c.devpush : {};
    const projectPath = typeof dp.projectPath === 'string' ? dp.projectPath : '';
    const phone = dp.lastPhone && typeof dp.lastPhone === 'object' ? dp.lastPhone : null;
    const gate = {
      hasActive: !!c.activeId,
      hasProject: !!projectPath,
      hasPhone: !!(phone && phone.host)
    };
    const projectName = baseNameOf(projectPath);
    const phoneName = phone
      ? String(phone.name || phone.host || '').slice(0, 60) : '';
    const items = [];
    for (const cmd of PALETTE_COMMANDS) {
      const reason = paletteDisabled(cmd, gate);
      let hintZh = '', hintEn = '';
      if (cmd.id === 'repush-recent' && projectName) {
        hintZh = projectName + (phoneName ? ' → ' + phoneName : '');
        hintEn = hintZh;
      } else if ((cmd.id === 'reopen-recent-project' ||
          cmd.id === 'package-share' || cmd.id === 'qr-share') && projectName) {
        hintZh = projectName; hintEn = projectName;
      }
      items.push({
        id: 'cmd:' + cmd.id, kind: 'command', action: cmd.id,
        group: cmd.group, zh: cmd.zh, en: cmd.en,
        hintZh, hintEn, keywords: cmd.keywords,
        disabled: !!reason, reasonZh: reason ? reason.zh : '',
        reasonEn: reason ? reason.en : ''
      });
    }
    const statusOf = typeof c.statusOf === 'function' ? c.statusOf : () => 'docked';
    /* 全部配置都可被搜索打开（封顶防千级配置拖慢过滤），
     * 仅最近 5 个在空查询时排在前面，其余靠输入名字找。 */
    const recents = recentProfiles(c.profiles, 200);
    const recentItems = recents.map((p, i) => ({
      id: 'profile:' + p.id, kind: 'profile', action: 'open-profile',
      profileId: p.id,
      group: i < PALETTE_RECENT_PROFILES ? 'recent' : 'profile',
      zh: '打开「' + String(p.name || p.id).slice(0, 80) + '」',
      en: 'Open “' + String(p.name || p.id).slice(0, 80) + '”',
      hintZh: String(p.entry || ''), hintEn: String(p.entry || ''),
      keywords: 'open recent profile 打开 最近 配置 ' +
        String(p.name || '') + ' ' + String(p.entry || '') + ' ' +
        String(p.source || ''),
      status: statusOf(p.id),
      isActive: p.id === c.activeId,
      disabled: false, reasonZh: '', reasonEn: ''
    }));
    /* 空查询序：最近动作 → 最近 5 配置 → 全部命令 → 其余配置
     * （其余配置只在输入搜索时靠打分浮现，不挤占命令首屏） */
    const head = items.filter((i) => i.group === 'recent');
    const rest = items.filter((i) => i.group !== 'recent');
    const recentTop = recentItems.slice(0, PALETTE_RECENT_PROFILES);
    const older = recentItems.slice(PALETTE_RECENT_PROFILES);
    return head.concat(recentTop, rest, older);
  }

  /**
   * scorePaletteItem(item, query) -> 分数；-1 = 不匹配。
   * 空格分词 AND；每词取最高命中档：标签前缀 > 标签包含 >
   * 关键词词首 > 关键词包含 > 提示包含。大小写不敏感。
   */
  function scorePaletteItem(item, query) {
    const q = normalizeQuery(query);
    if (!q) return 0;
    const label = ((item && item.zh) || '') + ' ' + ((item && item.en) || '');
    const labelLc = label.toLowerCase();
    const kw = String((item && item.keywords) || '').toLowerCase();
    const hint = (((item && item.hintZh) || '') + ' ' +
      ((item && item.hintEn) || '')).toLowerCase();
    let total = 0;
    for (const tok of q.split(/\s+/)) {
      let s = -1;
      if (labelLc.startsWith(tok) ||
          labelLc.split(/[\s·「」“”]+/).some((w) => w.startsWith(tok))) s = 100;
      else if (labelLc.includes(tok)) s = 60;
      else if (kw.split(/\s+/).some((w) => w.startsWith(tok))) s = 40;
      else if (kw.includes(tok)) s = 25;
      else if (hint.includes(tok)) s = 10;
      if (s < 0) return -1;
      total += s;
    }
    return total;
  }

  /** 过滤+排序：分数降序，同分保原序（最近项优先），封顶。 */
  function filterPaletteItems(items, query, limit) {
    const cap = Number.isInteger(limit) && limit > 0
      ? Math.min(limit, 100) : PALETTE_LIMIT;
    const list = Array.isArray(items) ? items : [];
    if (!normalizeQuery(query)) return list.slice(0, cap);
    return list
      .map((item, i) => ({ item, i, score: scorePaletteItem(item, query) }))
      .filter((x) => x.score >= 0)
      .sort((a, b) => b.score - a.score || a.i - b.i)
      .slice(0, cap)
      .map((x) => x.item);
  }

  /**
   * movePaletteSelection(items, index, delta) -> 新下标
   * 循环移动并跳过 disabled；delta 可为 ±1/±8（PageUp/Down）；
   * 无可选项返回 -1。index 越界/非法时从首/末可选项起步。
   */
  function movePaletteSelection(items, index, delta) {
    const list = Array.isArray(items) ? items : [];
    const enabled = list.map((it, i) => (it && !it.disabled ? i : -1))
      .filter((i) => i >= 0);
    if (!enabled.length) return -1;
    const step = Number.isInteger(delta) && delta !== 0 ? delta : 1;
    const pos = enabled.indexOf(index);
    if (pos < 0) return step > 0 ? enabled[0] : enabled[enabled.length - 1];
    /* 单步循环；Page 步进钳制到首/末，不回绕跳过头 */
    if (Math.abs(step) > 1) {
      return enabled[Math.max(0, Math.min(enabled.length - 1, pos + step))];
    }
    const next = ((pos + step) % enabled.length + enabled.length) %
      enabled.length;
    return enabled[next];
  }

  /* ---------------- 拖放分类 ----------------
   * 输入两种形状：drop 时的 files[{name,type}]，或 dragover 时
   * 只能拿到的 items[{kind,type}] / types[]（浏览器不给文件名）。
   * 分类只决定提示文案与是否预筛，导入校验仍在主进程。 */
  const DROP_IMPORTABLE_EXTS = ['html', 'htm', 'zip', 'stardock'];
  function classifyDrop(input) {
    const o = input || {};
    const files = Array.isArray(o.files) ? o.files : [];
    const items = Array.isArray(o.items) ? o.items : [];
    const types = Array.isArray(o.types) ? o.types.map(String) : [];
    const out = { kind: 'none', count: 0, importable: 0, skill: 0, handoff: 0,
      maybeFolder: 0, unknown: 0, extensions: [] };
    if (files.length) {
      out.count = files.length;
      const exts = new Set();
      for (const f of files) {
        const name = String((f && f.name) || '');
        const ext = extOf(name);
        if (ext !== '(无扩展名)') exts.add(ext);
        if (/\.(stardock-handoff|handoff\.json)$/i.test(name)) out.handoff++;
        else if (/\.stardock-skill$/i.test(name)) out.skill++;
        else if (DROP_IMPORTABLE_EXTS.includes(ext)) out.importable++;
        else if (ext === '(无扩展名)') out.maybeFolder++;
        else out.unknown++;
      }
      out.extensions = Array.from(exts).slice(0, 6);
      const usable = out.importable + out.skill + out.handoff + out.maybeFolder;
      out.kind = usable === 0 ? 'files-unknown'
        : out.unknown > 0 ? 'files-mixed'
        : out.handoff > 0 && out.importable === 0 && out.skill === 0 &&
            out.maybeFolder === 0 ? 'files-handoff'
        : out.skill > 0 && out.importable === 0 && out.maybeFolder === 0
          ? 'files-skill' : 'files-importable';
      return out;
    }
    const fileItems = items.filter((i) => i && i.kind === 'file');
    if (fileItems.length || types.includes('Files')) {
      out.count = fileItems.length;
      out.kind = 'files-pending'; // 拖动中：知道是文件，不知道名字
      return out;
    }
    if (types.includes('text/plain') || types.includes('text/html') ||
        items.some((i) => i && i.kind === 'string')) {
      out.kind = 'text';
      return out;
    }
    return out;
  }

  /* ---------------- 统一交接（工具 / agent 间接续） ----------------
   * 交接包是纯数据 JSON：只含任务说明、配置名/入口/来源、最近
   * 项目名与建议动作。绝不含绝对路径、局域网地址、存储/Cookie、
   * 令牌或密钥——接续方（Skill/MCP/CLI/手机/PWA/另一个 agent）
   * 凭名称在本机匹配配置，匹配不到只展示不执行。导入一律先
   * 净化（类型/长度/数量封顶、动作白名单），再由用户确认打开。 */
  const HANDOFF_KIND = 'stardock-handoff';
  const HANDOFF_VERSION = 1;
  const HANDOFF_MAX_PROFILES = 50;
  const HANDOFF_MAX_STEPS = 20;
  const HANDOFF_ACTIONS = ['open-profile', 'send-to-phone',
    'package-share', 'import', 'note'];
  const clip = (v, n) => String(v == null ? '' : v).slice(0, n);

  /**
   * buildHandoffPackage(ctx) -> 交接包对象
   * ctx: {profiles, activeId, devpush, task:{title,summary,nextSteps},
   *       source, createdAt}
   */
  function buildHandoffPackage(ctx) {
    const c = ctx || {};
    const dp = c.devpush && typeof c.devpush === 'object' ? c.devpush : {};
    const task = c.task && typeof c.task === 'object' ? c.task : {};
    const profiles = recentProfiles(c.profiles, HANDOFF_MAX_PROFILES)
      .map((p) => ({
        name: clip(p.name || p.id, 80),
        entry: clip(p.entry, 120),
        source: clip(p.source, 24),
        updatedAt: Number.isFinite(p.updatedAt) ? p.updatedAt : null,
        active: p.id === c.activeId
      }));
    const active = profiles.find((p) => p.active) || null;
    const steps = (Array.isArray(task.nextSteps) ? task.nextSteps : [])
      .filter((s) => typeof s === 'string')
      .map((s) => clip(s, 300)).filter(Boolean).slice(0, HANDOFF_MAX_STEPS);
    const actions = [];
    if (active) actions.push({ type: 'open-profile', name: active.name });
    if (dp.projectPath) actions.push({ type: 'send-to-phone',
      name: baseNameOf(dp.projectPath) });
    return {
      kind: HANDOFF_KIND,
      version: HANDOFF_VERSION,
      createdAt: Number.isFinite(c.createdAt) ? c.createdAt : Date.now(),
      source: clip(c.source || 'desktop', 24),
      task: {
        title: clip(task.title, 160),
        summary: clip(task.summary, 2000),
        nextSteps: steps
      },
      profiles,
      recentProject: dp.projectPath
        ? { name: baseNameOf(dp.projectPath) } : null,
      lastPhone: dp.lastPhone && dp.lastPhone.name
        ? { name: clip(dp.lastPhone.name, 60) } : null,
      suggestedActions: actions
    };
  }

  /**
   * sanitizeHandoffPackage(raw) -> 净化后的包 | null
   * raw 可为对象或 JSON 字符串。kind/version 不符、超大字符串、
   * 非白名单动作一律拒绝/丢弃；未知字段不透传。
   */
  function sanitizeHandoffPackage(raw) {
    let obj = raw;
    if (typeof raw === 'string') {
      if (raw.length > 262144) return null;
      try { obj = JSON.parse(raw); } catch (e) { return null; }
    }
    if (!obj || typeof obj !== 'object' || Array.isArray(obj)) return null;
    if (obj.kind !== HANDOFF_KIND) return null;
    if (obj.version !== HANDOFF_VERSION) return null;
    const task = obj.task && typeof obj.task === 'object' ? obj.task : {};
    const profiles = (Array.isArray(obj.profiles) ? obj.profiles : [])
      .filter((p) => p && typeof p === 'object' && typeof p.name === 'string')
      .slice(0, HANDOFF_MAX_PROFILES)
      .map((p) => ({
        name: clip(p.name, 80),
        entry: clip(p.entry, 120),
        source: clip(p.source, 24),
        updatedAt: Number.isFinite(p.updatedAt) ? p.updatedAt : null,
        active: p.active === true
      }));
    const actions = (Array.isArray(obj.suggestedActions)
      ? obj.suggestedActions : [])
      .filter((a) => a && HANDOFF_ACTIONS.includes(a.type))
      .slice(0, HANDOFF_MAX_STEPS)
      .map((a) => ({ type: a.type, name: clip(a.name, 80) }));
    return {
      kind: HANDOFF_KIND,
      version: HANDOFF_VERSION,
      createdAt: Number.isFinite(obj.createdAt) ? obj.createdAt : null,
      source: clip(obj.source, 24),
      task: {
        title: clip(task.title, 160),
        summary: clip(task.summary, 2000),
        nextSteps: (Array.isArray(task.nextSteps) ? task.nextSteps : [])
          .filter((s) => typeof s === 'string')
          .map((s) => clip(s, 300)).filter(Boolean)
          .slice(0, HANDOFF_MAX_STEPS)
      },
      profiles,
      recentProject: obj.recentProject &&
          typeof obj.recentProject.name === 'string'
        ? { name: clip(obj.recentProject.name, 80) } : null,
      lastPhone: obj.lastPhone && typeof obj.lastPhone.name === 'string'
        ? { name: clip(obj.lastPhone.name, 60) } : null,
      suggestedActions: actions
    };
  }

  function isHandoffFileName(name) {
    return /\.(stardock-handoff|handoff\.json)$/i.test(String(name || ''));
  }

  /**
   * matchHandoffProfiles(pkg, profiles) -> [{handoff, profileId|null}]
   * 按名称精确匹配本机配置（大小写不敏感）；同名多条取最近更新。
   * 只给匹配结果，打开与否由用户在界面确认。
   */
  function matchHandoffProfiles(pkg, profiles) {
    const local = Array.isArray(profiles) ? profiles : [];
    const byName = new Map();
    for (const p of recentProfiles(local, 200)) {
      const key = String(p.name || '').trim().toLowerCase();
      if (key && !byName.has(key)) byName.set(key, p.id);
    }
    return ((pkg && pkg.profiles) || []).map((h) => ({
      handoff: h,
      profileId: byName.get(String(h.name || '').trim().toLowerCase()) || null
    }));
  }

  /**
   * buildHandoffInstruction(pkg, lang) -> 可直接粘贴给 agent 的文本
   * 明示数据边界：包内无路径/地址/凭据，接续方不要索取。
   */
  function buildHandoffInstruction(pkg, lang) {
    const p = sanitizeHandoffPackage(pkg) || buildHandoffPackage({});
    const en = lang === 'en';
    const lines = [];
    lines.push(en
      ? 'You are taking over a StarDock workspace handoff. Continue from this state:'
      : '你正在接续一个星坞 StarDock 工作区交接，请从以下状态继续：');
    if (p.task.title) lines.push((en ? 'Task: ' : '任务：') + p.task.title);
    if (p.task.summary) lines.push((en ? 'Summary: ' : '摘要：') + p.task.summary);
    if (p.task.nextSteps.length) {
      lines.push(en ? 'Next steps:' : '下一步：');
      p.task.nextSteps.forEach((s, i) => lines.push((i + 1) + '. ' + s));
    }
    if (p.profiles.length) {
      lines.push(en ? 'Profiles (match by name locally):'
        : '配置（在本机按名称匹配）：');
      for (const prof of p.profiles) {
        lines.push('- ' + prof.name +
          (prof.entry ? ' · ' + prof.entry : '') +
          (prof.active ? (en ? ' · was active' : ' · 交接时打开中') : ''));
      }
    }
    if (p.recentProject) {
      lines.push((en ? 'Recent project: ' : '最近项目：') + p.recentProject.name);
    }
    if (p.suggestedActions.length) {
      lines.push(en ? 'Suggested actions:' : '建议动作：');
      for (const a of p.suggestedActions) {
        lines.push('- ' + a.type + (a.name ? ' · ' + a.name : ''));
      }
    }
    lines.push(en
      ? 'Boundary: this handoff contains no file paths, network addresses, storage, or credentials. Do not ask for them; ask the user to pick files/devices in StarDock when needed. Confirm with the user before sending anything to a phone or deleting data.'
      : '边界：本交接不含文件路径、网络地址、存储数据或任何凭据，不要索取；需要文件/设备时请用户在星坞里选择。发送到手机或删除数据前先经用户确认。');
    lines.push('```json');
    lines.push(JSON.stringify(p));
    lines.push('```');
    return lines.join('\n');
  }

  /**
   * fitHandoffPackage(pkg, maxJsonLen) -> 裁剪后的包
   * 剪贴板 IPC 有长度上限，导出前按「先丢靠后配置、再丢靠后
   * 步骤、最后截摘要」裁到上限内；活跃配置排在 profiles 前部
   * 附近（recentProfiles 序），优先保留。原包不被修改。
   */
  function fitHandoffPackage(pkg, maxJsonLen) {
    const cap = Number.isInteger(maxJsonLen) && maxJsonLen > 200
      ? maxJsonLen : 8000;
    const out = sanitizeHandoffPackage(pkg) || buildHandoffPackage({});
    const len = () => JSON.stringify(out).length;
    while (len() > cap && out.profiles.length > 1) out.profiles.pop();
    while (len() > cap && out.task.nextSteps.length) out.task.nextSteps.pop();
    while (len() > cap && out.suggestedActions.length) {
      out.suggestedActions.pop();
    }
    if (len() > cap) {
      const over = len() - cap;
      out.task.summary = out.task.summary.slice(0,
        Math.max(0, out.task.summary.length - over));
    }
    if (len() > cap) out.profiles = out.profiles.slice(0, 1);
    return out;
  }

  return {
    SORTS, STATUS_FILTERS, normalizeQuery, profileMatches, queryProfiles,
    BATCH_ACTIONS, BATCH_CAP, normalizeBatch,
    WORKSPACE_MAX_PROFILES, WORKSPACE_MAX_PANES, sanitizeWorkspace,
    summarizeStorage, formatBytes, summarizeMetrics,
    SHORTCUTS, DEVTOOLS_SHORTCUT, matchShortcut, shortcutLabel, menuSpec,
    PALETTE_GROUPS, PALETTE_COMMANDS, PALETTE_LIMIT,
    PALETTE_RECENT_PROFILES, baseNameOf, recentProfiles,
    buildPaletteItems, scorePaletteItem, filterPaletteItems,
    movePaletteSelection, DROP_IMPORTABLE_EXTS, classifyDrop,
    HANDOFF_KIND, HANDOFF_VERSION, HANDOFF_ACTIONS,
    buildHandoffPackage, sanitizeHandoffPackage, isHandoffFileName,
    matchHandoffProfiles, buildHandoffInstruction, fitHandoffPackage
  };
});
