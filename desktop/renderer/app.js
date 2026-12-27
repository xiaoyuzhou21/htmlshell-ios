// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* 星坞 StarDock 电脑版 — 渲染层（vanilla JS，无构建步骤） */
(function () {
  const S = window.StarDockShared;
  const PC = window.StarDockPerfCore;
  const W = window.StarDockWorkspace;
  const api = window.stardock;
  const $ = (id) => document.getElementById(id);
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));

  const state = {
    info: null, settings: null, lang: 'zh',
    profiles: [], activeId: null,
    running: new Map(),   // id -> {container, panes:[pane]}
    suspended: new Map(), // id -> {snapshot(dataURL|null), at}
    dockCollapsed: false,
    perf: { userMode: 'balanced', effectiveMode: 'balanced', level: 0,
      reason: 'ok', freezeBackground: false, restartNeeded: false },
    library: { query: '', sort: 'recent', status: 'all' },
    selected: new Set(), devTab: 'console', diag: null,
    lan: { available: false, state: { connected: false, role: 'none', room: '', selfId: '', peerCount: 0 }, peers: [], code: '', qrSvg: '', boundProfileId: null },
    rooms: []
  };
  const t = (key) => S.t(state.lang, key);
  const profileById = (id) => state.profiles.find((p) => p.id === id) || null;
  const statusOf = (id) => state.running.has(id) ? 'running' : state.suspended.has(id) ? 'suspended' : 'docked';

  let toastTimer = null;
  function toast(msg) {
    const el = $('toast');
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { el.hidden = true; }, 3200);
  }
  const L = (zh, en) => (state.lang === 'en' ? en : zh);
  /* 剥 Electron IPC 英文包装（Error invoking remote method 'x':
   * Error: 人话），只留主进程给的人话错误。 */
  function cleanError(err) {
    let m = String((err && err.message) || err || '');
    m = m.replace(/^Error invoking remote method '[^']+':\s*/, '');
    m = m.replace(/^Error:\s*/, '');
    return m;
  }
  /* 按场景报错：删除/导出/截图等失败绝不误报「导入失败」。 */
  const FAIL_SCENES = {
    import: ['导入失败', 'Import failed'],
    delete: ['删除失败', 'Delete failed'],
    clear: ['清除数据失败', 'Clear data failed'],
    export: ['导出失败', 'Export failed'],
    screenshot: ['截图保存失败', 'Screenshot failed'],
    rename: ['重命名失败', 'Rename failed'],
    snapshot: ['快照失败', 'Snapshot failed'],
    rollback: ['回滚失败', 'Rollback failed'],
    batch: ['批量操作失败', 'Batch operation failed'],
    copy: ['复制失败', 'Copy failed'],
    openLink: ['打开链接失败', 'Could not open link'],
    lan: ['局域网操作失败', 'LAN operation failed'],
    skill: ['Skill 操作失败', 'Skill operation failed'],
    diagnostics: ['诊断读取失败', 'Diagnostics failed'],
    share: ['分享失败', 'Share failed'],
    update: ['更新站点失败', 'Site update failed'],
    generic: ['操作失败', 'Operation failed']
  };
  function fail(err, scene) {
    const label = FAIL_SCENES[scene] || FAIL_SCENES.generic;
    toast(L(label[0], label[1]) + '：' + cleanError(err));
  }

  /* ---------------- i18n / 主题 ---------------- */
  function applyI18n() {
    document.documentElement.lang = state.lang === 'en' ? 'en' : 'zh-CN';
    document.querySelectorAll('[data-i18n]').forEach((el) => { el.textContent = t(el.dataset.i18n); });
    document.querySelectorAll('[data-i18n-title]').forEach((el) => { el.title = t(el.dataset.i18nTitle); el.setAttribute('aria-label', t(el.dataset.i18nTitle)); });
    cardHeights.clear(); // 语言切换后卡片高度变化，虚拟列表重新实测
    $('paste-code').placeholder = t('pastePlaceholder');
    $('profile-search').placeholder = t('searchProfiles');
    renderBatchBar();
    renderConvenienceI18n();
    $('btn-dock-toggle').textContent = state.dockCollapsed ? t('expand') : t('collapse');
    renderProfiles(); renderSuspended(); renderLan(); updateToolbar(); renderPerfStatus();
  }
  function applyTheme() {
    const theme = state.settings.theme;
    const dark = theme === 'dark' || (theme === 'auto' && (!state.info || state.info.systemDark));
    document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  }
  /* ---------------- 性能模式 ----------------
   * 生效档由主进程裁决（用户档 + 温控降频），渲染层只执行：
   * dataset.perf 驱动外壳模糊/动画降级（styles.css），策略表
   * 驱动运行上限、虚拟列表预渲染、控制台上限与后台冻结。
   * 内容页不注入任何降级代码（安全边界不变）。 */
  const perfPolicy = () => PC.policyFor(state.perf.effectiveMode);
  const frameCoalescer = PC.createRenderPipeline({
    requestFrame: (cb) => requestAnimationFrame(cb),
    now: () => (typeof performance !== 'undefined' ? performance.now() : Date.now()),
    budgetMs: 8 });
  const lastActiveAt = new Map(); // profileId -> 最后激活时间（冻结判定）
  let perfAppliedOnce = false;
  function perfModeLabel(mode) {
    return t(mode === 'performance' ? 'perfPerformance'
      : mode === 'energy' ? 'perfEnergy' : 'perfBalanced');
  }
  function renderPerfStatus() {
    const el = $('perf-status');
    if (!el) return;
    let text = t('perfEffective') + '：' + perfModeLabel(state.perf.effectiveMode);
    if (state.perf.level > 0) text += '（' + t('perfDegraded') + '）';
    if (state.perf.restartNeeded) text += ' · ' + t('perfRestartHint');
    el.textContent = text;
  }
  function applyPerf(payload) {
    if (!payload) return;
    const prevLevel = state.perf.level;
    state.perf = Object.assign({}, state.perf, payload);
    document.documentElement.dataset.perf = state.perf.effectiveMode;
    frameCoalescer.setBudgetMs(perfPolicy().renderBudgetMs);
    renderPerfStatus();
    if (perfAppliedOnce && state.perf.level !== prevLevel) {
      toast(state.perf.level > prevLevel ? t('perfDegraded') : t('perfRecovered'));
    }
    perfAppliedOnce = true;
  }
  /* 后台冻结：节能档（或温控压满）下闲置超时的后台窗格自动挂起
   * 释放渲染进程；LAN 绑定窗格永不冻结。检查走单个 30s 定时器
   * 合并判定，不逐窗格设定时器。 */
  async function freezeIdleBackground() {
    const resolved = PC.resolve(state.perf.userMode, state.perf.level);
    if (!resolved.freezeBackground) return;
    const now = Date.now();
    let frozen = 0;
    for (const id of Array.from(state.running.keys())) {
      if (PC.shouldFreeze({
        freezeBackground: resolved.freezeBackground,
        freezeAfterMs: resolved.policy.freezeAfterMs,
        isActive: id === state.activeId,
        lanBound: state.lan.boundProfileId === id,
        lastActiveAt: lastActiveAt.get(id) || now, now
      })) {
        frameCoalescer.freezePane(id);
        await suspendProfile(id);
        frozen++;
      }
    }
    if (frozen) toast(t('perfFrozen') + '（' + frozen + '）');
  }
  setInterval(() => { freezeIdleBackground().catch(() => {}); }, 30000);

  /* 弹窗统一开关：焦点进弹窗、关闭还原、Esc 关闭、Tab 不逃逸 */
  const MODAL_IDS = ['settings-modal', 'paste-modal', 'lan-modal', 'devpush-modal', 'permission-modal', 'palette-modal', 'handoff-modal', 'catalog-modal', 'skill-modal'];
  let modalReturnFocus = null;
  function openModal(id) {
    modalReturnFocus = document.activeElement || null;
    $(id).hidden = false;
    const dlg = $(id).querySelector('.modal');
    const first = dlg ? dlg.querySelector('button, select, input, textarea') : null;
    const target = first || dlg;
    if (target && target.focus) target.focus();
  }
  function closeModal(id) {
    $(id).hidden = true;
    if (id === 'catalog-modal' && !perfPolicy().catalogKeepAlive) {
      $('catalog-frame').removeAttribute('src');
    }
    if (modalReturnFocus && modalReturnFocus.focus) modalReturnFocus.focus();
    modalReturnFocus = null;
  }
  function bindModalKeys() {
    window.addEventListener('keydown', (e) => {
      const openId = MODAL_IDS.find((id) => !$(id).hidden);
      if (!openId) return;
      if (e.key === 'Escape') { e.preventDefault(); closeModal(openId); return; }
      if (e.key !== 'Tab') return;
      const dlg = $(openId).querySelector('.modal');
      if (!dlg) return;
      const focusables = Array.from(dlg.querySelectorAll('button, select, input, textarea'))
        .filter((el) => !el.disabled && el.offsetParent !== null);
      if (!focusables.length) return;
      const first = focusables[0], last = focusables[focusables.length - 1];
      if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
      else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
    });
  }
  function fillDeviceSelect(select, value) {
    select.innerHTML = S.DEVICES.map((d) =>
      '<option value="' + d.id + '"' + (d.id === value ? ' selected' : '') + '>' + esc(d.name) +
      ' · ' + d.width + '×' + d.height + '</option>').join('');
  }

  /* ---------------- 配置列表（虚拟化 + 事件委托） ----------------
   * 配置少时全量渲染；超过阈值只渲染视口附近卡片（绝对定位 + 占位
   * 高度），滚动时 rAF 节流换窗。卡片高度实测缓存，估算值仅冷启动用。
   * 点击/键盘走列表级委托，不再每卡绑监听（千级配置也不卡）。 */
  const VIRTUAL_THRESHOLD = 36;
  const CARD_GAP = 10;
  const cardHeights = new Map(); // id -> 实测高度
  let virtualOffsets = null;
  let virtualWindow = { start: -1, end: -1 };
  let scrollRaf = 0;

  function profileCardHtml(p) {
    const st = statusOf(p.id);
    const actions = [];
    if (st === 'docked') actions.push('<button class="btn btn-glass btn-sm" data-act="open">' + t('open') + '</button>');
    if (st === 'running') {
      actions.push('<button class="btn btn-glass btn-sm" data-act="open">' + t('open') + '</button>');
      actions.push('<button class="btn btn-glass btn-sm" data-act="suspend">' + t('suspend') + '</button>');
      actions.push('<button class="btn btn-glass btn-sm" data-act="close">' + t('close') + '</button>');
    }
    if (st === 'suspended') {
      actions.push('<button class="btn btn-glass btn-sm" data-act="resume">' + t('resume') + '</button>');
      actions.push('<button class="btn btn-glass btn-sm" data-act="close">' + t('close') + '</button>');
    }
    actions.push('<button class="btn btn-glass btn-sm" data-act="share">' + t('shareLink') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="permissions">' +
      (state.lang === 'en' ? 'Permissions' : '权限') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="rename">' + t('rename') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="update">' + t('updateSite') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="folder">' + t('openFolder') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="snapshot">' + t('snapshot') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="rollback">' + t('rollback') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="export">' + t('exportProfile') + '</button>');
    actions.push('<button class="btn btn-glass btn-sm" data-act="clear">' + t('clearData') + '</button>');
    actions.push('<button class="btn btn-danger btn-sm" data-act="delete">' + t('delete') + '</button>');
    return '<article class="profile-card glass-soft' + (p.id === state.activeId ? ' active' : '') +
      (state.selected.has(p.id) ? ' selected' : '') + '" data-id="' + p.id + '"' +
      (st === 'running' ? ' tabindex="0"' : '') + ' aria-label="' + esc(p.name) + ' · ' + t(st) + '">' +
      '<div class="p-name"><input type="checkbox" class="p-select" data-select="' + p.id + '"' +
      (state.selected.has(p.id) ? ' checked' : '') + ' aria-label="' + esc(p.name) + '">' + esc(p.name) +
      '<span class="status-pill ' + st + '">' + t(st) + '</span>' +
      (p.encrypted ? '<span class="status-pill encrypted">' + t('encryptedBadge') + '</span>' : '') +
      '</div>' +
      '<div class="p-meta">' + t('entryFile') + '：' + esc(p.entry) + '<br>' +
      t('updatedAt') + ' ' + esc(S.formatTime(p.updatedAt, state.lang)) + '</div>' +
      '<div class="p-actions">' + actions.join('') + '</div></article>';
  }

  function visibleProfiles() {
    return W.queryProfiles(state.profiles, {
      query: state.library.query, sort: state.library.sort,
      status: state.library.status, statusOf
    });
  }

  function renderProfiles() {
    const list = $('profile-list');
    const visible = visibleProfiles();
    $('profile-count').textContent = visible.length === state.profiles.length
      ? state.profiles.length
      : visible.length + ' / ' + state.profiles.length;
    $('empty-state').hidden = state.profiles.length > 0;
    $('no-match').hidden = !(state.profiles.length > 0 && visible.length === 0);
    const virtual = visible.length > VIRTUAL_THRESHOLD;
    list.classList.toggle('virtual', virtual);
    if (!virtual) {
      virtualOffsets = null;
      virtualWindow = { start: -1, end: -1 };
      list.innerHTML = visible.map(profileCardHtml).join('');
      updateStageEmpty();
      return;
    }
    // 偏移表：实测高度优先，未测用估算（状态按钮行数不同取中位）
    virtualOffsets = [0];
    for (const p of visible) {
      const h = cardHeights.get(p.id) || 186;
      virtualOffsets.push(virtualOffsets[virtualOffsets.length - 1] + h + CARD_GAP);
    }
    if (cardHeights.size > state.profiles.length * 2) {
      const alive = new Set(state.profiles.map((p) => p.id));
      for (const id of Array.from(cardHeights.keys())) {
        if (!alive.has(id)) cardHeights.delete(id);
      }
    }
    const range = S.virtualRange(virtualOffsets, list.scrollTop,
      list.clientHeight || 600, perfPolicy().virtualOverscanPx);
    virtualWindow = range;
    const slice = visible.slice(range.start, range.end);
    list.innerHTML = '<div class="profile-list-spacer" style="height:' +
      range.totalHeight + 'px"></div>' + slice.map((p, i) =>
        profileCardHtml(p).replace('<article ',
          '<article style="top:' + virtualOffsets[range.start + i] + 'px" ')).join('');
    // 实测本窗卡片高度回填，下次偏移更准（不触发重渲染防抖动）
    list.querySelectorAll('.profile-card').forEach((card) => {
      if (card.offsetHeight > 0) cardHeights.set(card.dataset.id, card.offsetHeight);
    });
    updateStageEmpty();
  }

  function bindProfileList() {
    const list = $('profile-list');
    list.addEventListener('click', (e) => {
      const card = e.target.closest ? e.target.closest('.profile-card') : null;
      if (!card) return;
      const id = card.dataset.id;
      if (e.target.classList && e.target.classList.contains('p-select')) {
        if (e.target.checked) state.selected.add(id);
        else state.selected.delete(id);
        card.classList.toggle('selected', e.target.checked);
        renderBatchBar();
        return;
      }
      const btn = e.target.closest ? e.target.closest('button[data-act]') : null;
      if (btn) { profileAction(id, btn.dataset.act, card); return; }
      if (statusOf(id) === 'running') activate(id);
    });
    list.addEventListener('keydown', (e) => {
      const card = e.target.closest ? e.target.closest('.profile-card') : null;
      if (!card || e.target !== card) return;
      if ((e.key === 'Enter' || e.key === ' ') && statusOf(card.dataset.id) === 'running') {
        e.preventDefault(); activate(card.dataset.id);
      }
    });
    list.addEventListener('scroll', () => {
      if (!virtualOffsets || scrollRaf) return;
      scrollRaf = requestAnimationFrame(() => {
        scrollRaf = 0;
        if (!virtualOffsets) return;
        const range = S.virtualRange(virtualOffsets, list.scrollTop,
          list.clientHeight || 600, perfPolicy().virtualOverscanPx);
        if (range.start !== virtualWindow.start || range.end !== virtualWindow.end) {
          renderProfiles();
        }
      });
    }, { passive: true });
  }

  /* 细粒度权限区：逐项开关/时效/一键撤销/访问日志/域名放行。
   * 未声明项不可开（声明是作者意图，确认是用户同意，缺一不可）。 */
  const PERM_LABELS = {
    network: '联网', lan: '局域网联机', storage: '本地存储', camera: '相机',
    microphone: '麦克风', location: '定位', clipboard: '剪贴板',
    downloads: '下载文件', notifications: '通知', sensors: '传感器',
    bluetooth: '蓝牙', nfc: 'NFC', secureStore: '加密存储',
    backgroundSync: '后台同步', files: '文件', photos: '相册'
  };
  let permissionProfileId = null;
  async function openPermissions(id) {
    permissionProfileId = id;
    const detail = await api.invoke('permissions:get', id);
    renderPermissions(detail);
    openModal('permission-modal');
  }
  function renderPermissions(d) {
    const zh = state.lang !== 'en';
    const prof = profileById(permissionProfileId);
    $('permission-title').textContent =
      (zh ? '权限 · ' : 'Permissions · ') + (prof ? prof.name : '');
    const rows = d.declared.map((perm) => {
      const on = d.granted[perm] !== false;
      const reason = d.permissionReasons && d.permissionReasons[perm];
      return '<div class="field" style="display:flex;gap:8px;align-items:center">' +
        '<span style="flex:1">' + esc(PERM_LABELS[perm] || perm) +
        (reason ? '<br><small>' + esc(reason) + '</small>' : '') + '</span>' +
        '<select class="select" data-perm-tier="' + perm + '">' +
        ['always', 'session', 'once'].map((tier) =>
          '<option value="' + tier + '"' +
          (d.tiers[perm] === tier ? ' selected' : '') + '>' +
          (zh ? { always: '始终', session: '本次运行', once: '仅一次' }[tier]
              : tier) + '</option>').join('') + '</select>' +
        '<button class="btn btn-glass btn-sm" data-perm-toggle="' + perm + '">' +
        (on ? (zh ? '已授权 · 点击撤销' : 'Granted · revoke')
            : (zh ? '已撤销 · 点击恢复' : 'Revoked · restore')) +
        '</button></div>';
    }).join('');
    const logRows = d.accessLog.slice(0, 50).map((e) =>
      '<div><small>' + esc(new Date(e.t).toLocaleString()) + ' · ' +
      esc(e.type) + (e.perm ? ' · ' + esc(PERM_LABELS[e.perm] || e.perm) : '') +
      (e.host ? ' · ' + esc(e.host) : '') +
      (e.result ? ' · ' + esc(e.result) : '') + '</small></div>').join('');
    $('permission-body').innerHTML =
      (d.declared.length ? rows
        : '<p>' + (zh ? '未声明任何权限。' : 'No permissions declared.') + '</p>') +
      '<p><small>' + (zh
        ? '联网范围：' + (d.networkAllowlist
            ? '仅 ' + d.networkAllowlist.join('、') : '任意服务器（未声明白名单）') +
          (d.userAllowlist.length
            ? '；用户放行：' + d.userAllowlist.join('、') : '')
        : 'Network: ' + (d.networkAllowlist
            ? d.networkAllowlist.join(', ') : 'any host')) + '</small></p>' +
      '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
      '<button class="btn btn-danger btn-sm" data-perm-act="revoke-app">' +
      (zh ? '撤销全部权限' : 'Revoke all') + '</button>' +
      '<button class="btn btn-glass btn-sm" data-perm-act="restore">' +
      (zh ? '恢复到声明集' : 'Restore declared') + '</button>' +
      '<button class="btn btn-danger btn-sm" data-perm-act="global">' +
      (zh ? '撤销所有应用敏感权限' : 'Revoke sensitive everywhere') +
      '</button></div>' +
      '<h3>' + (zh ? '访问记录（本地，不上报）' : 'Access log (local only)') +
      '</h3>' + (logRows || '<p><small>' +
        (zh ? '暂无记录。' : 'No entries.') + '</small></p>') +
      '<button class="btn btn-glass btn-sm" data-perm-act="log-clear">' +
      (zh ? '清空记录' : 'Clear log') + '</button>';
    $('permission-body').querySelectorAll('[data-perm-toggle]')
      .forEach((btn) => btn.addEventListener('click', async () => {
        const perm = btn.dataset.permToggle;
        const detail = await api.invoke('permissions:set', {
          id: permissionProfileId, perm, granted: d.granted[perm] === false });
        await refreshProfiles(); renderPermissions(detail);
      }));
    $('permission-body').querySelectorAll('[data-perm-tier]')
      .forEach((sel) => sel.addEventListener('change', async () => {
        const detail = await api.invoke('permissions:set', {
          id: permissionProfileId, perm: sel.dataset.permTier,
          tier: sel.value });
        renderPermissions(detail);
      }));
    $('permission-body').querySelectorAll('[data-perm-act]')
      .forEach((btn) => btn.addEventListener('click', async () => {
        const act = btn.dataset.permAct;
        if (act === 'global') {
          if (!confirm(zh ? '撤销所有应用的敏感权限？基线联网/存储保留。'
              : 'Revoke sensitive permissions for all apps?')) return;
          await api.invoke('permissions:global-revoke-sensitive');
          await refreshProfiles();
          renderPermissions(await api.invoke(
            'permissions:get', permissionProfileId));
          return;
        }
        const detail = act === 'revoke-app'
          ? await api.invoke('permissions:revoke',
              { id: permissionProfileId, scope: 'app' })
          : act === 'restore'
            ? await api.invoke('permissions:restore', permissionProfileId)
            : await api.invoke('permissions:log-clear', permissionProfileId);
        await refreshProfiles(); renderPermissions(detail);
      }));
  }

  async function profileAction(id, act, card) {
    try {
      if (act === 'open') openProfile(id);
      else if (act === 'resume') { state.suspended.delete(id); openProfile(id); renderSuspended(); }
      else if (act === 'suspend') await suspendProfile(id);
      else if (act === 'close') closeProfile(id);
      else if (act === 'share') {
        const prof = profileById(id);
        await api.invoke('clipboard:write', S.buildShareUrl({ name: prof ? prof.name : '' }));
        toast(t('shareLinkCopied') + ' · ' + t('shareLocalNote'));
      } else if (act === 'rename') startRename(id, card);
      else if (act === 'folder') await api.invoke('profiles:open-folder', id);
      else if (act === 'clear') {
        if (!confirm(t('confirmClear'))) return;
        await api.invoke('profiles:clear-data', id);
        reloadProfile(id);
      } else if (act === 'delete') {
        if (!confirm(t('confirmDelete'))) return;
        closeProfile(id, true);
        state.suspended.delete(id);
        await api.invoke('profiles:delete', id);
        await refreshProfiles();
      } else if (act === 'snapshot') {
        await api.invoke('profiles:snapshot-create', { id });
        toast(t('snapshotDone'));
      } else if (act === 'rollback') {
        const snaps = await api.invoke('profiles:snapshots', id);
        if (!snaps.length) { toast(t('rollbackNone')); return; }
        const lines = snaps.map((s, i) => (i + 1) + '. ' +
          new Date(s.createdAt).toLocaleString() + ' ' + (s.label || '')).join('\n');
        const pick = prompt(t('rollbackPick') + '\n' + lines, '1');
        const idx = parseInt(pick, 10) - 1;
        if (!snaps[idx]) return;
        await api.invoke('profiles:snapshot-restore', { id, snapshotId: snaps[idx].id });
        await refreshProfiles(); reloadProfile(id, true);
        toast(t('rollbackDone'));
      } else if (act === 'export') {
        const out = await api.invoke('profiles:export', id);
        if (out) toast(t('exportDone') + ' ' + out.path +
          (out.warnings && out.warnings.length
            ? ' · ⚠️ ' + out.warnings.join('；') : ''));
      } else if (act === 'permissions') {
        await openPermissions(id);
      } else if (act === 'update') {
        const updated = await api.invoke('profiles:update-site', id);
        if (updated) { await refreshProfiles(); reloadProfile(id, true); }
      }
    } catch (err) {
      fail(err, { delete: 'delete', clear: 'clear', export: 'export',
        rename: 'rename', snapshot: 'snapshot', rollback: 'rollback',
        share: 'share', update: 'update' }[act] || 'generic');
      if (act === 'delete') await refreshProfiles().catch(() => {});
    }
  }

  function startRename(id, card) {
    const p = profileById(id);
    const nameEl = card.querySelector('.p-name');
    const input = document.createElement('input');
    input.className = 'input'; input.value = p.name; input.maxLength = 80;
    nameEl.replaceChildren(input);
    input.focus(); input.select();
    let cancelled = false, committed = false;
    const commit = async () => {
      if (cancelled || committed) return; // Escape 取消后 blur 不得再提交
      committed = true;
      const name = input.value.trim();
      if (name && name !== p.name) {
        try { await api.invoke('profiles:rename', { id, name }); await refreshProfiles(); }
        catch (err) { fail(err, 'rename'); renderProfiles(); }
      } else renderProfiles();
    };
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter') commit(); if (e.key === 'Escape') { cancelled = true; renderProfiles(); } });
    input.addEventListener('blur', commit);
  }

  async function refreshProfiles() {
    state.profiles = await api.invoke('profiles:list');
    const alive = new Set(state.profiles.map((p) => p.id));
    for (const id of Array.from(state.selected)) {
      if (!alive.has(id)) state.selected.delete(id);
    }
    renderProfiles(); renderSuspended(); updateToolbar(); renderBatchBar();
  }

  /* ---------------- 配置库工具 / 批量操作 ---------------- */
  function renderBatchBar() {
    const bar = $('batch-bar');
    if (!bar) return;
    bar.hidden = state.selected.size === 0;
    $('batch-count').textContent =
      t('selectedCount') + ' ' + state.selected.size;
  }
  async function runBatch(action) {
    const ids = Array.from(state.selected);
    if (!ids.length) return;
    if (action === 'delete' && !confirm(t('confirmBatchDelete') + '（' + ids.length + '）')) return;
    if (action === 'clear-data' && !confirm(t('confirmBatchClear') + '（' + ids.length + '）')) return;
    // 删除前先关窗格（与单项删除同序），避免 webview 占着 partition 删不净
    if (action === 'delete') {
      for (const id of ids) { closeProfile(id, true); state.suspended.delete(id); }
      renderProfiles(); renderSuspended(); updateToolbar();
    }
    try {
      const out = await api.invoke('profiles:batch', { action, ids });
      if (!out || out.canceled) return;
      if (action === 'delete' || action === 'clear-data') {
        for (const r of out.ok) {
          if (action === 'clear-data') reloadProfile(r.id, true);
          state.selected.delete(r.id);
        }
      }
      if (action === 'snapshot') state.selected.clear();
      const warnCount = out.ok.reduce(
        (n, r) => n + ((r.warnings && r.warnings.length) ? 1 : 0), 0);
      toast(t('batchDone') + '：' + out.ok.length +
        (warnCount ? ' · ⚠️ ' + warnCount + L(' 个备份不完整（缺 Cookie/IndexedDB 等）',
          ' backup(s) incomplete (missing cookies/IndexedDB etc.)') : '') +
        (out.failed.length ? ' · ' + t('batchFailed') + ' ' + out.failed.length +
          '（' + cleanError(out.failed[0].error) + '）' : ''));
      await refreshProfiles();
    } catch (err) { fail(err, 'batch'); }
  }
  function bindLibrary() {
    let searchTimer = null;
    $('profile-search').addEventListener('input', (e) => {
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        state.library.query = e.target.value;
        $('profile-list').scrollTop = 0;
        renderProfiles();
      }, 120);
    });
    $('profile-sort').addEventListener('change', (e) => {
      state.library.sort = e.target.value; renderProfiles();
    });
    $('profile-filter').addEventListener('change', (e) => {
      state.library.status = e.target.value; renderProfiles();
    });
    $('btn-select-visible').addEventListener('click', () => {
      for (const p of visibleProfiles()) state.selected.add(p.id);
      renderProfiles(); renderBatchBar();
    });
    $('btn-clear-selection').addEventListener('click', () => {
      state.selected.clear(); renderProfiles(); renderBatchBar();
    });
    document.querySelectorAll('[data-batch]').forEach((btn) =>
      btn.addEventListener('click', () => runBatch(btn.dataset.batch)));
  }

  /* ---------------- 运行 / 挂起 / 关闭 ---------------- */
  /* 运行上限按生效档：性能/均衡 8 配置 12 窗格，节能 4/6 */
  function totalPanes() {
    let n = 0;
    for (const rec of state.running.values()) n += rec.panes.length;
    return n;
  }
  /* 空状态遮罩的唯一同步点：有激活中的运行配置就必须隐藏，
   * 无激活配置（冷启动/全部关闭/挂起）才显示。所有状态迁移都走这里，
   * 避免某个分支漏写 hidden 导致遮罩盖在窗格上。 */
  function syncStageEmpty() {
    $('stage-empty').hidden = !!(state.activeId && state.running.has(state.activeId));
    updateStageEmpty();
  }
  /* 舞台空状态按状态二分：无配置→导入；有配置未打开→打开最近。
   * 单主按钮仲裁：舞台空状态可见时它的按钮是唯一奶油主按钮，
   * 侧栏「导入 HTML」降玻璃；有页面运行时反之。 */
  function updateStageEmpty() {
    const has = state.profiles.length > 0;
    $('stage-empty-title').textContent = t(has ? 'stageIdleTitle' : 'emptyTitle');
    $('stage-empty-body').textContent = t(has ? 'stageIdleBody' : 'emptyBody');
    $('btn-stage-empty').textContent = t(has ? 'openRecent' : 'importHtml');
    const stagePrimary = !$('stage-empty').hidden;
    $('btn-stage-empty').className = 'btn ' + (stagePrimary ? 'btn-primary' : 'btn-glass');
    $('btn-import-html').className = 'btn ' + (stagePrimary ? 'btn-glass' : 'btn-primary');
  }
  /* 工作区持久化：只存打开的配置+窗格布局，主进程净化落盘；
   * 是否在启动时恢复由设置决定（默认关）。保存防抖合并。 */
  let workspaceTimer = null;
  function saveWorkspace() {
    clearTimeout(workspaceTimer);
    workspaceTimer = setTimeout(() => {
      const open = Array.from(state.running.entries()).map(([id, rec]) => ({
        id,
        panes: rec.panes.map((pane) => ({
          deviceId: pane.deviceId, landscape: pane.landscape
        }))
      }));
      api.invoke('workspace:set', { version: 1, activeId: state.activeId, open })
        .catch(() => {});
    }, 400);
  }
  async function restoreWorkspace() {
    let ws = null;
    try { ws = await api.invoke('workspace:get'); } catch (e) { return; }
    if (!ws || !Array.isArray(ws.open) || !ws.open.length) return;
    for (const item of ws.open) {
      if (!profileById(item.id)) continue;
      state.suspended.delete(item.id);
      openProfile(item.id, item.panes[0]);
      for (const paneSpec of item.panes.slice(1)) {
        addPane(item.id, paneSpec.deviceId, paneSpec.landscape);
      }
    }
    if (ws.activeId && state.running.has(ws.activeId)) activate(ws.activeId);
    renderSuspended();
  }

  function openProfile(id, paneSpec) {
    if (!profileById(id)) return;
    if (!state.running.has(id)) {
      if (state.running.size >= perfPolicy().maxRunning) { toast('同时运行的配置已达上限（' + perfPolicy().maxRunning + '），先挂起或关闭一些'); return; }
      if (totalPanes() >= perfPolicy().maxPanes) { toast('窗格总数已达上限（' + perfPolicy().maxPanes + '），先关闭一些窗格'); return; }
      const container = document.createElement('div');
      container.className = 'profile-stage';
      container.style.display = 'contents';
      $('stage').appendChild(container);
      const rec = { container, panes: [] };
      state.running.set(id, rec);
      /* 先激活再建窗格：遮罩立即隐藏，且 addPane 内的 layoutPanes
       * 布局的是这个新配置（而不是上一个激活配置/空），首帧即缩放到位，
       * 不依赖 rAF 补布局。 */
      activate(id);
      addPane(id, (paneSpec && paneSpec.deviceId) || state.settings.defaultDevice,
        !!(paneSpec && paneSpec.landscape));
      saveWorkspace();
      renderProfiles(); updateToolbar();
      return;
    }
    activate(id);
  }
  function activate(id) {
    frameCoalescer.thawPane(id);
    state.activeId = id;
    lastActiveAt.set(id, Date.now());
    for (const [pid, rec] of state.running) {
      rec.container.style.display = pid === id ? 'contents' : 'none';
    }
    syncStageEmpty();
    saveWorkspace();
    const p = profileById(id);
    if (p) $('current-name').textContent = p.name;
    renderProfiles(); updateToolbar();
    /* 同步布局：切换/打开后立即按当前窗口尺寸缩放，不等 rAF
     * （窗口被遮挡时 rAF 可能迟迟不跑，窗格会停在旧尺寸偏移）。
     * rAF 再补一遍，吸收滚动条出现等引起的尺寸变化。 */
    layoutPanes();
    requestAnimationFrame(layoutPanes);
  }
  async function suspendProfile(id) {
    const rec = state.running.get(id);
    if (!rec) return;
    let snapshot = null;
    const pane = rec.panes[0];
    if (pane && pane.webview.capturePage) {
      try {
        const img = await pane.webview.capturePage();
        snapshot = img.resize({ width: 300 }).toDataURL();
      } catch (e) { snapshot = null; }
    }
    destroyRunning(id);
    state.suspended.set(id, { snapshot, at: Date.now() });
    if (state.activeId === id) {
      const next = state.running.keys().next();
      if (!next.done) activate(next.value);
      else { state.activeId = null; $('current-name').textContent = ''; }
    }
    syncStageEmpty();
    renderProfiles(); renderSuspended(); updateToolbar();
  }
  function closeProfile(id, silent) {
    destroyRunning(id);
    state.suspended.delete(id);
    if (state.activeId === id) {
      const next = state.running.keys().next();
      if (!next.done) activate(next.value);
      else { state.activeId = null; $('current-name').textContent = ''; }
    }
    syncStageEmpty();
    if (!silent) { renderProfiles(); renderSuspended(); updateToolbar(); }
  }
  function destroyRunning(id) {
    const rec = state.running.get(id);
    if (!rec) return;
    rec.panes.forEach((pane) => {
      api.invoke('capability:action', { action: 'keepAwake', key: pane.capKey, payload: { on: false } }).catch(() => {});
    });
    rec.container.remove();
    state.running.delete(id);
    lastActiveAt.delete(id);
    saveWorkspace();
  }
  function reloadProfile(id, hard) {
    const rec = state.running.get(id);
    const p = profileById(id);
    if (!rec || !p) return;
    rec.panes.forEach((pane) => {
      try { if (hard) pane.webview.loadURL(p.entryUrl); else pane.webview.reload(); } catch (e) {}
    });
  }

  function renderSuspended() {
    const dock = $('suspended-dock');
    const ids = Array.from(state.suspended.keys()).filter((id) => profileById(id));
    dock.hidden = ids.length === 0;
    dock.classList.toggle('collapsed', state.dockCollapsed);
    $('suspended-count').textContent = ids.length;
    $('btn-dock-toggle').textContent = state.dockCollapsed ? t('expand') : t('collapse');
    $('suspended-cards').innerHTML = ids.map((id) => {
      const p = profileById(id);
      const snap = state.suspended.get(id).snapshot;
      return '<div class="suspended-card glass-soft" data-id="' + id + '">' +
        (snap ? '<img src="' + snap + '" alt="" decoding="async" loading="lazy">' : '<img alt="" decoding="async">') +
        '<div class="s-name">' + esc(p.name) + '</div>' +
        '<div class="p-actions"><button class="btn btn-glass btn-sm" data-act="resume">' + t('resume') + '</button>' +
        '<button class="btn btn-glass btn-sm" data-act="close">' + t('close') + '</button></div></div>';
    }).join('');
    $('suspended-cards').querySelectorAll('.suspended-card').forEach((card) => {
      card.querySelectorAll('button').forEach((btn) =>
        btn.addEventListener('click', () => profileAction(card.dataset.id, btn.dataset.act, card)));
    });
  }

  /* ---------------- 设备窗格（模拟 / 对比） ---------------- */
  function addPane(profileId, deviceId, landscape) {
    const rec = state.running.get(profileId);
    const p = profileById(profileId);
    if (!rec || !p) return null;
    if (totalPanes() >= perfPolicy().maxPanes) { toast('窗格总数已达上限（' + perfPolicy().maxPanes + '）'); return null; }
    const paneEl = document.createElement('div');
    paneEl.className = 'device-pane';
    paneEl.innerHTML =
      '<div class="pane-head"><select class="select pane-device"></select>' +
      '<span class="pane-size"></span>' +
      '<button class="btn btn-glass btn-sm pane-rotate">' + t('rotate') + '</button>' +
      '<button class="btn btn-glass btn-sm pane-shot">' + t('screenshot') + '</button>' +
      '<button class="btn btn-glass btn-sm pane-remove">' + t('removePane') + '</button></div>' +
      '<div class="pane-scale"><div class="device-frame"><div class="device-screen"></div></div></div>';
    rec.container.appendChild(paneEl);

    const webview = document.createElement('webview');
    webview.setAttribute('partition', p.partition);
    webview.setAttribute('preload', state.info.guestPreloadUrl);
    webview.setAttribute('allowpopups', '');
    webview.src = p.entryUrl;
    paneEl.querySelector('.device-screen').appendChild(webview);

    const pane = {
      profileId, capKey: profileId + ':' + Math.random().toString(36).slice(2, 10),
      capGeneration: 0, // bumps on every main-frame navigation
      deviceId: deviceId || state.settings.defaultDevice,
      landscape: !!landscape, el: paneEl, webview,
      /* webview 方法在 dom-ready 前调用会同步抛错（Electron 规定），
       * 用此标志门控所有 guest 调用，见 injectSafeVars。 */
      domReady: false,
      head: paneEl.querySelector('.pane-head'),
      frame: paneEl.querySelector('.device-frame'),
      screen: paneEl.querySelector('.device-screen'),
      scaleBox: paneEl.querySelector('.pane-scale')
    };
    rec.panes.push(pane);

    const select = paneEl.querySelector('.pane-device');
    fillDeviceSelect(select, pane.deviceId);
    select.addEventListener('change', () => { pane.deviceId = select.value; layoutPane(pane); layoutPanes(); saveWorkspace(); });
    paneEl.querySelector('.pane-rotate').addEventListener('click', () => {
      pane.landscape = !pane.landscape; layoutPane(pane); layoutPanes(); saveWorkspace();
    });
    paneEl.querySelector('.pane-shot').addEventListener('click', () => screenshotPane(pane));
    paneEl.querySelector('.pane-remove').addEventListener('click', () => {
      if (rec.panes.length <= 1) return;
      rec.panes = rec.panes.filter((x) => x !== pane);
      api.invoke('capability:action', { action: 'keepAwake', key: pane.capKey, payload: { on: false } }).catch(() => {});
      paneEl.remove(); layoutPanes(); saveWorkspace();
    });
    wireWebview(pane);
    layoutPane(pane);
    layoutPanes();
    return pane;
  }

  function layoutPane(pane) {
    const device = S.deviceById(pane.deviceId);
    const geo = S.frameGeometry(device, pane.landscape);
    pane.geo = geo;
    const bezel = device.id === 'desktop' ? 0 : 10;
    pane.bezel = bezel;
    pane.frame.classList.toggle('no-bezel', bezel === 0);
    pane.frame.style.width = (geo.width + bezel * 2) + 'px';
    pane.frame.style.height = (geo.height + bezel * 2) + 'px';
    pane.frame.style.borderRadius = bezel === 0 ? '12px' : (geo.radius + bezel) + 'px';
    pane.screen.style.width = geo.width + 'px';
    pane.screen.style.height = geo.height + 'px';
    pane.screen.style.borderRadius = geo.radius + 'px';
    pane.el.querySelector('.pane-size').textContent =
      geo.width + '×' + geo.height + ' @' + device.dpr + 'x · ' +
      (pane.landscape ? t('orientationLandscape') : t('orientationPortrait'));
    renderOverlays(pane);
    injectSafeVars(pane);
  }

  function renderOverlays(pane) {
    pane.screen.querySelectorAll('.cutout,.status-bar,.home-indicator,.safe-overlay').forEach((n) => n.remove());
    const geo = pane.geo;
    if ($('opt-cutout').checked && geo.cutout) {
      const c = document.createElement('div');
      c.className = 'cutout';
      c.style.cssText = 'left:' + geo.cutout.x + 'px;top:' + geo.cutout.y + 'px;width:' +
        geo.cutout.w + 'px;height:' + geo.cutout.h + 'px;border-radius:' + geo.cutout.r + 'px';
      pane.screen.appendChild(c);
    }
    if ($('opt-statusbar').checked && pane.deviceId !== 'desktop') {
      const bar = document.createElement('div');
      bar.className = 'status-bar';
      const now = new Date();
      const hh = String(now.getHours()).padStart(2, '0');
      const mm = String(now.getMinutes()).padStart(2, '0');
      bar.innerHTML = '<span>' + hh + ':' + mm + '</span><span>5G ▰▰▰▱</span>';
      if (pane.landscape) bar.style.padding = '8px 34px 0';
      pane.screen.appendChild(bar);
      if (geo.safe.bottom > 0) {
        const home = document.createElement('div');
        home.className = 'home-indicator';
        pane.screen.appendChild(home);
      }
    }
    if ($('opt-safearea').checked) {
      const ov = document.createElement('div');
      ov.className = 'safe-overlay';
      const s = geo.safe;
      ov.innerHTML =
        '<div class="safe-box" style="left:' + s.left + 'px;right:' + s.right + 'px;top:' + s.top + 'px;bottom:' + s.bottom + 'px"></div>' +
        '<span class="safe-label" style="left:4px;top:4px">' + t('safeTop') + ' ' + s.top + '</span>' +
        '<span class="safe-label" style="left:4px;bottom:4px">' + t('safeBottom') + ' ' + s.bottom + '</span>' +
        '<span class="safe-label" style="left:4px;top:44%">' + t('safeLeft') + ' ' + s.left + '</span>' +
        '<span class="safe-label" style="right:4px;top:44%">' + t('safeRight') + ' ' + s.right + '</span>';
      pane.screen.appendChild(ov);
    }
  }

  /** 把安全区以 CSS 变量注入页面（env() 无法被宿主覆盖，变量供页面主动适配） */
  function injectSafeVars(pane) {
    /* 根因修复：新建窗格时 layoutPane 在 webview dom-ready 之前就调用这里，
     * Electron 的 webview 方法在 dom-ready 前不是返回 rejected Promise，
     * 而是同步抛错（"The WebView must be attached to the DOM and the
     * dom-ready event emitted before this method can be called"），
     * .catch() 兜不住。旧代码里这个异常一路冒泡中断 openProfile，
     * activate() 没机会执行 → 空状态遮罩不隐藏、layoutPanes 没跑 → 窗格未缩放偏移。
     * 现在：未就绪直接跳过（dom-ready 处理器会按最新 geo 补注入），
     * 且同步调用再包一层 try/catch，注入失败永不中断打开/布局流程。 */
    if (!pane.geo || !pane.domReady || !pane.webview.executeJavaScript) return;
    const s = pane.geo.safe;
    const css = ':root{--stardock-safe-top:' + s.top + 'px;--stardock-safe-bottom:' + s.bottom +
      'px;--stardock-safe-left:' + s.left + 'px;--stardock-safe-right:' + s.right + 'px;}';
    try {
      const prof = profileById(pane.profileId);
      const perms = prof && Array.isArray(prof.permissions) ? prof.permissions : [];
      const result = pane.webview.executeJavaScript(
        'if(window.StarDock&&window.StarDock._setPermissions)' +
        'window.StarDock._setPermissions(' + JSON.stringify(perms) + ');' +
        '(function(){var id="stardock-safe-vars";var el=document.getElementById(id);' +
        'if(!el){el=document.createElement("style");el.id=id;(document.head||document.documentElement).appendChild(el);}' +
        'el.textContent=' + JSON.stringify(css) + ';})()'
      );
      if (result && result.catch) result.catch(() => {});
    } catch (e) { /* guest 导航/销毁竞态：等下一次 dom-ready 再注入 */ }
  }

  /** 适应窗口：所有窗格统一缩放；或按 zoom-select 固定比例 */
  function layoutPanes() {
    const rec = state.running.get(state.activeId);
    if (!rec || !rec.panes.length) return;
    const wrap = $('stage-wrap');
    /* #stage 四周 padding 26px；窗格间 gap 28px（与 styles.css 一致） */
    const availW = Math.max(200, wrap.clientWidth - 52);
    const availH = Math.max(200, wrap.clientHeight - 52);
    const totalW = rec.panes.reduce((sum, pane) => sum + pane.geo.width + pane.bezel * 2, 0) +
      28 * Math.max(0, rec.panes.length - 1);
    const maxH = Math.max.apply(null, rec.panes.map((pane) => pane.geo.height + pane.bezel * 2));
    const zoomVal = $('zoom-select').value;
    const fit = zoomVal === 'fit';
    /* 先按窗格头单行高度（约 38px + 列内 gap 10px）估算，应用后再实测修正 */
    let scale = fit
      ? Math.min(1, availW / totalW, Math.max(0.05, (availH - 48) / maxH))
      : parseFloat(zoomVal);
    const applyScale = (s) => {
      rec.panes.forEach((pane) => {
        const w = pane.geo.width + pane.bezel * 2;
        const h = pane.geo.height + pane.bezel * 2;
        const scaledW = Math.round(w * s);
        pane.scaleBox.style.width = scaledW + 'px';
        pane.scaleBox.style.height = Math.round(h * s) + 'px';
        /* 窗格列宽锁定为缩放后的机身宽：窗格头（机型下拉+尺寸+按钮）
         * 自然宽度远大于缩放后的手机，旧布局让它撑宽整列，多窗格时
         * 实际总宽超过缩放计算的总宽，居中溢出把内容挤偏/裁掉左侧。
         * 现在窗格头在列宽内换行居中（styles.css .pane-head），
         * 列宽 == 机身宽，totalW 的数学才成立。 */
        pane.el.style.width = scaledW + 'px';
        pane.frame.style.transform = 'scale(' + s + ')';
        pane.frame.style.transformOrigin = 'top left';
      });
    };
    applyScale(scale);
    if (fit) {
      /* 窗格头换行后可能变高（两行），实测其高度再收一次缩放，
       * 保证机身+窗格头整体落在舞台高度内，不被顶偏/裁切。
       * 缩放只减不增，迭代至多 3 次必然收敛。 */
      for (let i = 0; i < 3; i++) {
        const headH = Math.max.apply(null, rec.panes.map((pane) =>
          (pane.head ? pane.head.offsetHeight : 0) + 10));
        const byHeight = (availH - headH) / maxH;
        if (byHeight >= scale - 0.001) break;
        scale = Math.max(0.05, byHeight);
        applyScale(scale);
      }
    }
  }

  function activePane() {
    const rec = state.running.get(state.activeId);
    return rec && rec.panes[0] ? rec.panes[0] : null;
  }
  function updateToolbar() {
    const has = !!activePane();
    ['btn-back', 'btn-forward', 'btn-reload', 'btn-rotate', 'btn-add-pane',
     'btn-screenshot', 'btn-devtools', 'btn-suspend'].forEach((id) => { $(id).disabled = !has; });
    const pane = activePane();
    if (pane) $('device-select').value = pane.deviceId;
  }

  async function screenshotPane(pane) {
    try {
      const img = await pane.webview.capturePage();
      const p = profileById(pane.profileId);
      const name = (p ? p.name : 'stardock') + '-' + S.deviceById(pane.deviceId).name.replace(/\s+/g, '') +
        '-' + pane.geo.width + 'x' + pane.geo.height;
      const saved = await api.invoke('screenshot:save', { dataUrl: img.toDataURL(), suggestedName: name });
      if (saved) toast(t('savedShot') + '：' + saved);
    } catch (err) { fail(err, 'screenshot'); }
  }

  /* ---------------- webview 事件：控制台 / LAN 桥 ---------------- */
  function showPaneError(pane, message, allowWait) {
    hidePaneError(pane);
    const overlay = document.createElement('div');
    overlay.className = 'pane-error';
    overlay.innerHTML = '<div class="pane-error-msg"></div>' +
      '<div class="pane-error-actions">' +
      '<button class="btn btn-primary btn-sm" data-act="reload">' + t('reload') + '</button>' +
      (allowWait ? '<button class="btn btn-glass btn-sm" data-act="wait">继续等待</button>' : '') +
      '<button class="btn btn-glass btn-sm" data-act="close">' + t('close') + '</button></div>';
    overlay.querySelector('.pane-error-msg').textContent = message;
    overlay.querySelector('[data-act="reload"]').addEventListener('click', () => {
      hidePaneError(pane);
      const prof = profileById(pane.profileId);
      try { if (prof) pane.webview.loadURL(prof.entryUrl); else pane.webview.reload(); } catch (e) {}
    });
    const waitBtn = overlay.querySelector('[data-act="wait"]');
    if (waitBtn) waitBtn.addEventListener('click', () => hidePaneError(pane));
    overlay.querySelector('[data-act="close"]').addEventListener('click', () => {
      const rec = state.running.get(pane.profileId);
      if (rec && rec.panes.length > 1) {
        rec.panes = rec.panes.filter((x) => x !== pane);
        pane.el.remove(); layoutPanes();
      } else closeProfile(pane.profileId);
    });
    pane.screen.appendChild(overlay);
    pane.errorOverlay = overlay;
  }
  function hidePaneError(pane) {
    if (pane.errorOverlay) { pane.errorOverlay.remove(); pane.errorOverlay = null; }
  }
  function wireWebview(pane) {
    const wv = pane.webview;
    pane.crashTimes = [];
    wv.addEventListener('did-fail-load', (e) => {
      if (!e.isMainFrame || e.errorCode === -3) return; // -3 = 主动中止
      const hint = e.errorCode === -6 || e.errorCode === -7
        ? '入口文件不存在，可能已被删除，请重新导入或更新站点文件。'
        : '页面加载失败（' + e.errorCode + ' ' + (e.errorDescription || '') + '）';
      logConsole('error', hint, '');
      showPaneError(pane, hint, false);
    });
    wv.addEventListener('render-process-gone', (e) => {
      pane.capGeneration++; // pending replies die with the document
      const now = Date.now();
      pane.crashTimes = pane.crashTimes.filter((ts) => now - ts < 60000);
      pane.crashTimes.push(now);
      logConsole('error', '页面进程崩溃（' + ((e.details && e.details.reason) || 'gone') + '）', '');
      if (pane.crashTimes.length <= 3) {
        showPaneError(pane, '页面进程崩溃，正在自动重载…', false);
        setTimeout(() => {
          const prof = profileById(pane.profileId);
          try { if (prof) wv.loadURL(prof.entryUrl); else wv.reload(); } catch (err) {}
        }, [500, 1500, 4000][pane.crashTimes.length - 1]);
      } else {
        showPaneError(pane, '页面反复崩溃，已停止自动重载。可以手动重载或关闭此窗格。', false);
      }
    });
    wv.addEventListener('unresponsive', () => {
      showPaneError(pane, '页面无响应（可能死循环或占用大量资源）。', true);
    });
    wv.addEventListener('responsive', () => hidePaneError(pane));
    wv.addEventListener('console-message', (e) => {
      const level = e.level === 3 ? 'error' : e.level === 2 ? 'warning' : 'log';
      logConsole(level, e.message, (e.sourceId || '').split('/').pop() + ':' + (e.line || ''));
    });
    /* domReady 只门控首次 dom-ready 之前的窗口期；之后导航/崩溃竞态下
     * executeJavaScript 的同步抛错由 injectSafeVars 的 try/catch 兜住，
     * 每次 dom-ready 都会按当前 geo 重新注入，不会漏。 */
    wv.addEventListener('did-start-navigation', (e) => {
      /* New main-frame document = new capability generation:
       * replies captured under the old generation are dropped
       * instead of landing in the new page. In-page (hash/SPA)
       * navigation keeps the document and the generation. */
      if (e.isMainFrame && !e.isInPlace) pane.capGeneration++;
    });
    wv.addEventListener('dom-ready', () => {
      pane.domReady = true;
      hidePaneError(pane);
      injectSafeVars(pane);
      pushLanToWebview(pane);
      updateToolbar();
    });
    wv.addEventListener('did-navigate', updateToolbar);
    wv.addEventListener('did-navigate-in-page', updateToolbar);
    wv.addEventListener('ipc-message', async (e) => {
      /* 身份边界：guest 已导航离开本配置源（远程页）时桥失效，
       * 不转发其任何消息；主进程按 webContentsId 再核对一次。 */
      if (!paneOnProfileOrigin(pane)) return;
      const generation = pane.capGeneration;
      const stillCurrent = () => generation === pane.capGeneration &&
        paneOnProfileOrigin(pane) &&
        (() => { const rec = state.running.get(pane.profileId);
          return !!rec && rec.panes.includes(pane); })();
      let guestContentsId = null;
      try { guestContentsId = wv.getWebContentsId(); } catch (err) {}
      if (e.channel === 'stardock-lan-send') {
        const { data, to } = e.args[0] || {};
        try { await api.invoke('lan:send', { data, to: to || null, profileId: pane.profileId, guestContentsId, generation }); }
        catch (err) {
          if (stillCurrent()) {
            sendLanDetail(wv, { kind: 'error', reason: String(err.message || err) });
          }
        }
      } else if (e.channel === 'stardock-lan-ready') {
        pushLanToWebview(pane);
      } else if (e.channel === 'stardock-capability') {
        const req = e.args[0] || {};
        /* id carries the guest document's nonce ("nonce:seq");
         * anything else is not a reply we may ever send back. */
        if (typeof req.id !== 'string' ||
            !/^[A-Za-z0-9_-]{8,64}:\d{1,10}$/.test(req.id) ||
            typeof req.action !== 'string') return;
        let ok = false; let result = false;
        try {
          const r = await api.invoke('capability:action',
            { action: req.action, key: pane.capKey, profileId: pane.profileId, guestContentsId, generation, nonce: req.id, payload: req.payload || {} });
          ok = !!(r && r.ok);
          result = r && r.result !== undefined ? r.result : ok;
          if (ok && req.action === 'share') toast(state.lang === 'en' ? 'Share text copied' : '分享文案已复制到剪贴板');
        } catch (err) { ok = false; result = false; }
        /* Reply re-verification: the guest navigated (or the pane
         * closed) while the host worked — drop the reply instead
         * of delivering picker/secure-store/clipboard data into
         * whatever document is current now. */
        if (!stillCurrent()) return;
        try { wv.send('stardock-capability', { id: req.id, ok, result }); } catch (err) {}
      }
    });
  }
  function sendLanDetail(wv, detail) {
    try { wv.send('stardock-lan', detail); } catch (e) {}
  }
  /* guest 当前是否停留在该配置自己的 sdock 源（桥的身份） */
  function paneOnProfileOrigin(pane) {
    try {
      const u = new URL(pane.webview.getURL());
      return u.protocol === 'sdock:' && !u.port &&
        !u.username && !u.password &&
        u.hostname === 'p-' + pane.profileId;
    } catch (err) { return false; }
  }
  /* LAN 消息/状态只推给房间绑定的那个应用：声明 lan 还不够，
   * 别的 lan 配置不能靠宿主广播白嫖联机数据（发送侧主进程
   * 再闸一次）。未绑定时不推任何人，认领后经 evt:lan bound
   * 补推快照。 */
  function profileAllowsLan(profileId) {
    const p = profileById(profileId);
    return !!(p && Array.isArray(p.permissions) && p.permissions.includes('lan'));
  }
  function lanBoundTo(profileId) {
    return !!state.lan.boundProfileId &&
      state.lan.boundProfileId === profileId &&
      profileAllowsLan(profileId);
  }
  function pushLanToWebview(pane) {
    /* Source check at the push itself, not only at call sites:
     * LAN state/peers only ever go to the bound profile's own
     * sdock origin — a pane that navigated to a remote page (or
     * another profile) receives nothing. */
    if (!pane || !lanBoundTo(pane.profileId) ||
        !paneOnProfileOrigin(pane)) return;
    sendLanDetail(pane.webview, { kind: 'state', state: state.lan.state });
    sendLanDetail(pane.webview, { kind: 'peers', peers: state.lan.peers });
  }
  function broadcastLanDetail(detail) {
    for (const rec of state.running.values()) {
      rec.panes.forEach((pane) => {
        if (lanBoundTo(pane.profileId) && paneOnProfileOrigin(pane)) {
          sendLanDetail(pane.webview, detail);
        }
      });
    }
  }

  /* ---------------- 控制台面板 ---------------- */
  const consoleQueue = [];
  function logConsole(level, message, source) {
    consoleQueue.push({ level, message, source });
    if (consoleQueue.length > perfPolicy().consoleMax) {
      consoleQueue.splice(0, consoleQueue.length - perfPolicy().consoleMax);
    }
    frameCoalescer.schedule('console', () => {
      const log = $('console-log');
      const frag = document.createDocumentFragment();
      for (const item of consoleQueue.splice(0)) {
        const line = document.createElement('div');
        line.className = 'log-line lvl-' + item.level;
        const time = new Date().toLocaleTimeString(
          state.lang === 'en' ? 'en-US' : 'zh-CN', { hour12: false });
        line.innerHTML = '<span class="log-src">[' + time + ' ' + item.level +
          ']</span> ' + esc(item.message) +
          (item.source ? ' <span class="log-src">' + esc(item.source) + '</span>' : '');
        frag.appendChild(line);
      }
      log.appendChild(frag);
      while (log.children.length > perfPolicy().consoleMax) log.firstChild.remove();
      if (!$('console-panel').hidden) log.scrollTop = log.scrollHeight;
    });
  }

  /* ---------------- 开发者面板页签：控制台/存储/性能/快捷键 ----------------
   * 存储与性能走主进程 diagnostics:get（只报计数与体积，不回显
   * Cookie/存储的值）；快捷键表来自 workspace-core，与原生菜单同源。 */
  function showDevPanel(tab) {
    state.devTab = tab || state.devTab || 'console';
    $('console-panel').hidden = false;
    document.querySelectorAll('[data-dev-tab]').forEach((btn) =>
      btn.classList.toggle('active', btn.dataset.devTab === state.devTab));
    const isConsole = state.devTab === 'console';
    $('console-log').hidden = !isConsole;
    $('dev-body').hidden = isConsole;
    $('btn-console-clear').hidden = !isConsole;
    $('btn-diag-refresh').hidden = !(state.devTab === 'storage' || state.devTab === 'perf');
    if (isConsole && !$('console-log').children.length) {
      logConsole('log', t('consoleEmpty'), '');
    }
    if (state.devTab === 'shortcuts') renderShortcuts();
    if ((state.devTab === 'storage' || state.devTab === 'perf') && !state.diag) {
      refreshDiagnostics();
    } else if (state.devTab === 'storage' || state.devTab === 'perf') {
      renderDiagnostics();
    }
    layoutPanes();
  }
  async function refreshDiagnostics() {
    $('dev-body').innerHTML = '<p class="muted">' + t('diagLoading') + '</p>';
    try {
      state.diag = await api.invoke('diagnostics:get', {});
    } catch (err) { fail(err, 'diagnostics'); return; }
    renderDiagnostics();
  }
  function renderDiagnostics() {
    const d = state.diag;
    const body = $('dev-body');
    if (!d) { body.innerHTML = '<p class="muted">' + t('diagEmpty') + '</p>'; return; }
    if (state.devTab === 'perf') {
      const m = d.metrics;
      const rows = m.byType.map((r) =>
        '<tr><td>' + esc(r.type) + '</td><td class="num">' + r.processes +
        '</td><td class="num">' + r.cpuPercent + '%</td><td class="num">' +
        W.formatBytes(r.memKB * 1024) + '</td></tr>').join('');
      body.innerHTML =
        '<p>' + t('perfEffective') + '：' + esc(perfModeLabel(d.perf.effectiveMode)) +
        ' · ' + t('diagProcesses') + ' ' + m.processes +
        ' · ' + t('diagCpu') + ' ' + m.cpuPercent + '%' +
        ' · ' + t('diagMemory') + ' ' + W.formatBytes(m.memKB * 1024) +
        ' · ' + t('diagUptime') + ' ' + Math.floor(d.uptimeSec / 60) + ' min</p>' +
        '<p class="muted">StarDock ' + esc(d.version) + ' · Electron ' +
        esc(d.electron) + ' · Chrome ' + esc(d.chrome) + ' · Node ' +
        esc(d.node) + ' · ' + esc(d.platform) + ' · ' + t('profiles') +
        ' ' + d.profileCount + '</p>' +
        '<table><tr><th></th><th class="num">' + t('diagProcesses') +
        '</th><th class="num">' + t('diagCpu') + '</th><th class="num">' +
        t('diagMemory') + '</th></tr>' + rows + '</table>';
      return;
    }
    let totalSite = 0, totalSnap = 0;
    const rows = d.storage.map((r) => {
      totalSite += r.site.bytes; totalSnap += r.snapshots.bytes;
      const largest = r.site.largest[0]
        ? esc(r.site.largest[0].path) + ' (' +
          W.formatBytes(r.site.largest[0].size) + ')'
        : '—';
      return '<tr><td>' + esc(r.name) +
        (r.truncated ? '<br><span class="muted">' + t('diagTruncated') + '</span>' : '') +
        '</td><td class="num">' + W.formatBytes(r.site.bytes) + '<br><span class="muted">' +
        r.site.files + ' ' + t('diagFiles') + '</span></td>' +
        '<td class="num">' + W.formatBytes(r.snapshots.bytes) + '</td>' +
        '<td class="num">' + r.cookieCount + '</td>' +
        '<td class="muted">' + largest + '</td></tr>';
    }).join('');
    body.innerHTML =
      '<p>' + t('diagTotal') + '：' + t('diagSite') + ' ' +
      W.formatBytes(totalSite) + ' · ' + t('diagSnapshots') + ' ' +
      W.formatBytes(totalSnap) + '</p>' +
      '<table><tr><th>' + t('profiles') + '</th><th class="num">' +
      t('diagSite') + '</th><th class="num">' + t('diagSnapshots') +
      '</th><th class="num">' + t('diagCookies') + '</th><th>' +
      t('diagLargest') + '</th></tr>' + rows + '</table>';
  }
  function renderShortcuts() {
    const platform = state.info ? state.info.platform : '';
    const rows = W.SHORTCUTS.map((s) =>
      '<tr><td><kbd>' + esc(W.shortcutLabel(s, platform)) + '</kbd></td><td>' +
      esc(s.action === 'search'
        ? (state.lang === 'en' ? 'Command palette / search profiles'
          : '命令面板 / 搜索配置')
        : t(s.labelKey)) + '</td></tr>').join('');
    const devKey = platform === 'darwin' ? '⌘⌥I' : 'F12';
    $('dev-body').innerHTML = '<table>' + rows +
      '<tr><td><kbd>' + devKey + '</kbd></td><td>' + t('devtools') + '</td></tr>' +
      '<tr><td><kbd>' + (platform === 'darwin' ? '⌘' : 'Ctrl+') +
      '1…9</kbd></td><td>' + t('scSwitch') + '</td></tr></table>';
  }
  function bindDevPanel() {
    document.querySelectorAll('[data-dev-tab]').forEach((btn) =>
      btn.addEventListener('click', () => showDevPanel(btn.dataset.devTab)));
    $('btn-diag-refresh').addEventListener('click', refreshDiagnostics);
  }

  /* 统一动作分发：原生菜单（evt:menu）与渲染层键盘共用一条路；
   * 菜单加速键与 keydown 可能双发，300ms 内同动作去重。弹窗打开时
   * 只放行设置/快捷键，避免在粘贴代码时误触发导入/刷新。 */
  let lastActionAt = 0, lastAction = '';
  function runAction(action) {
    const now = Date.now();
    if (action === lastAction && now - lastActionAt < 300) return;
    lastAction = action; lastActionAt = now;
    if (action === 'search' && !$('palette-modal').hidden) {
      closeModal('palette-modal'); return;
    }
    const modalOpen = MODAL_IDS.some((id) => !$(id).hidden) ||
      !$('skill-modal').hidden || !$('catalog-modal').hidden;
    if (modalOpen && action !== 'settings' && action !== 'shortcuts') return;
    if (action.startsWith('switch-')) {
      const target = visibleProfiles()[Number(action.slice(7)) - 1];
      if (target) { state.suspended.delete(target.id); openProfile(target.id); renderSuspended(); }
      return;
    }
    switch (action) {
      case 'search': openPalette(); break;
      case 'import-html': importViaDialog('html'); break;
      case 'paste-code': openModal('paste-modal'); break;
      case 'settings': $('btn-settings').click(); break;
      case 'reload-pane': if (state.activeId) reloadProfile(state.activeId); break;
      case 'rotate-pane': $('btn-rotate').click(); break;
      case 'add-pane': $('btn-add-pane').click(); break;
      case 'screenshot': $('btn-screenshot').click(); break;
      case 'suspend': if (state.activeId) suspendProfile(state.activeId); break;
      case 'console':
        if (!$('console-panel').hidden && state.devTab === 'console') {
          $('console-panel').hidden = true; layoutPanes();
        } else showDevPanel('console');
        break;
      case 'diagnostics': showDevPanel('storage'); refreshDiagnostics(); break;
      case 'devtools': $('btn-devtools').click(); break;
      case 'shortcuts': showDevPanel('shortcuts'); break;
      default: break;
    }
  }
  function bindShortcuts() {
    window.addEventListener('keydown', (e) => {
      const el = e.target;
      const typing = el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' ||
        el.tagName === 'SELECT' || el.isContentEditable);
      const action = W.matchShortcut(e, state.info ? state.info.platform : '');
      if (!action) return;
      if (typing && action !== 'search' && action !== 'settings' &&
          action !== 'shortcuts') return;
      e.preventDefault();
      runAction(action);
    });
    if (api.on) api.on('evt:menu', (action) => runAction(String(action || '')));
  }

  /* ---------------- 桌面便捷：命令面板 / 最近项目 / 统一交接 ----------------
   * Ctrl/Cmd+K 打开命令面板（原搜索快捷键扩展：面板内可搜配置
   * 并一键执行导入/粘贴导入/发送到手机/打包分享/开发者面板/
   * 设置/交接等动作）。执行全部复用既有按钮与 IPC，不新增通道；
   * 交接包只含名称级状态（见 workspace-core 交接节），导入先
   * 净化展示、用户确认才打开匹配到的配置。 */
  let devpushCache = { projectPath: '', lastPhone: null, hot: false };
  let repushInFlight = false;
  const palette = { items: [], visible: [], index: -1 };
  let loadedHandoff = null;

  function renderConvenienceI18n() {
    const mac = state.info && state.info.platform === 'darwin';
    $('btn-palette-label').textContent = L('命令', 'Commands');
    $('btn-palette-kbd').textContent = mac ? '⌘K' : 'Ctrl+K';
    $('btn-palette').title = L('命令面板 / 搜索配置', 'Command palette / search');
    $('palette-title').textContent = L('命令面板', 'Command palette');
    $('palette-input').placeholder = L(
      '搜索配置，或输入动作：导入 / 发送到手机 / 打包 / 交接…',
      'Search profiles, or type an action: import / send / package / handoff…');
    $('palette-foot-nav').textContent = L('选择', 'select');
    $('palette-foot-run').textContent = L('执行', 'run');
    $('palette-foot-close').textContent = L('关闭', 'close');
    $('palette-empty').textContent = L('没有匹配的命令或配置。',
      'No matching command or profile.');
    $('recent-strip-title').textContent = L('最近项目', 'Recent project');
    $('btn-recent-repush').textContent = L('一键重推到手机', 'Re-push to phone');
    $('btn-recent-reopen').textContent = L('重新打开', 'Reopen');
    $('btn-recent-package').textContent = L('打包分享', 'Package & share');
    $('handoff-title').textContent = L('工具交接', 'Handoff');
    $('handoff-hint').textContent = L(
      '把当前状态交接给 Skill / MCP / CLI / 手机 / PWA / 另一个 agent，或导入它们给的交接包接续。交接包不含文件路径、网络地址、存储数据或凭据。',
      'Hand the current state to a Skill / MCP / CLI / phone / PWA / another agent, or import their handoff package to continue. Packages contain no file paths, network addresses, storage, or credentials.');
    $('btn-handoff-copy').textContent = L('复制 agent 交接指令',
      'Copy agent handoff instruction');
    $('btn-handoff-export').textContent = L('导出状态交接包（复制 JSON）',
      'Export state package (copy JSON)');
    $('btn-handoff-file').textContent = L('选择交接包文件…',
      'Choose handoff file…');
    $('handoff-paste-label').textContent = L('或粘贴交接包 JSON',
      'Or paste handoff JSON');
    $('btn-handoff-import').textContent = L('导入并查看', 'Import & review');
    $('btn-handoff-close').textContent = L('关闭', 'Close');
    renderRecentStrip();
    if (!$('palette-modal').hidden) renderPalette(false);
  }

  async function refreshDevpushState() {
    try {
      const st = await api.invoke('devpush:state');
      if (st) devpushCache = st;
    } catch (e) { /* 主进程未就绪时保留缓存 */ }
    renderRecentStrip();
    return devpushCache;
  }
  function renderRecentStrip() {
    const strip = $('recent-strip');
    if (!strip) return;
    const hasProject = !!devpushCache.projectPath;
    strip.hidden = !hasProject;
    if (!hasProject) return;
    const name = W.baseNameOf(devpushCache.projectPath);
    const phone = devpushCache.lastPhone;
    $('recent-strip-name').textContent = name +
      (phone ? ' → ' + (phone.name || phone.host || '') : '');
    $('recent-strip-name').title = name;
    const repush = $('btn-recent-repush');
    repush.disabled = !phone || repushInFlight;
    repush.title = phone ? '' : L('还没有上次的手机，先在「发送到手机」里发一次',
      'No previous phone yet — send once via “Send to phone” first');
  }
  async function repushRecent() {
    if (repushInFlight) return;
    repushInFlight = true; renderRecentStrip();
    toast(t('devPushSending'));
    try {
      const r = await api.invoke('devpush:send', {});
      toast(t('devPushDone') + (r && r.name ? ' · ' + r.name : ''));
    } catch (err) {
      toast(t('devPushFailed') + '：' + cleanError(err));
    } finally {
      repushInFlight = false;
      refreshDevpushState();
    }
  }
  async function reopenRecentProject() {
    if (!devpushCache.projectPath) { $('btn-devpush').click(); return; }
    try {
      const created = await api.invoke('profiles:import-path',
        devpushCache.projectPath);
      if (!created) return; // 权限/溯源确认取消
      await refreshProfiles();
      toast(t('imported') + '：' + created.name);
      openProfile(created.id);
    } catch (err) { fail(err, 'import'); }
  }
  async function packageRecent() {
    try {
      // 与导出面板共用「加密分发」开关（默认关）：勾选过则快捷打包
      // 同样加密，不静默产出明文包；未勾选普通分享不变。
      const encEl = $('dp-encrypt');
      const r = await api.invoke('devpush:export', { encrypt: !!(encEl && encEl.checked) });
      if (!r) return; // 用户取消保存
      toast(t('devPushExported') + '：' + r.name +
        (r.encrypted ? ' · 🔒 ' + r.keyPath + ' · ' + t('devPushKeySeparate') : ''));
    } catch (err) {
      toast(t('devPushFailed') + '：' + cleanError(err));
    }
  }

  /* ---- 统一交接 ---- */
  function currentHandoffPackage() {
    return W.buildHandoffPackage({
      profiles: state.profiles, activeId: state.activeId,
      devpush: devpushCache, source: 'desktop'
    });
  }
  async function copyHandoffInstruction(pkg) {
    await refreshDevpushState();
    let fitted = W.fitHandoffPackage(pkg || currentHandoffPackage(), 6000);
    let text = W.buildHandoffInstruction(fitted, state.lang);
    while (text.length > 8000 && fitted.profiles.length > 1) {
      fitted = W.fitHandoffPackage(fitted,
        Math.floor(JSON.stringify(fitted).length / 2));
      text = W.buildHandoffInstruction(fitted, state.lang);
    }
    await api.invoke('clipboard:write', text);
    toast(L('交接指令已复制，粘贴给 agent / Skill / MCP / CLI 即可接续',
      'Handoff instruction copied — paste it to an agent / Skill / MCP / CLI'));
  }
  async function exportHandoffState() {
    await refreshDevpushState();
    const pkg = W.fitHandoffPackage(currentHandoffPackage(), 8000);
    await api.invoke('clipboard:write', JSON.stringify(pkg, null, 2));
    toast(L('状态交接包已复制（JSON），可粘贴到手机 / PWA / CLI 接续',
      'State handoff package copied (JSON) — paste it on phone / PWA / CLI'));
  }
  function renderHandoffSummary() {
    const box = $('handoff-summary');
    const pkg = loadedHandoff;
    if (!pkg) { box.innerHTML = ''; return; }
    const matched = W.matchHandoffProfiles(pkg, state.profiles);
    const parts = [];
    parts.push('<p class="hint">' + esc(L('来源', 'From')) + '：' +
      esc(pkg.source || '?') +
      (pkg.createdAt ? ' · ' + esc(new Date(pkg.createdAt).toLocaleString()) : '') +
      (pkg.recentProject ? ' · ' + esc(L('最近项目', 'Recent project')) +
        '：' + esc(pkg.recentProject.name) : '') + '</p>');
    if (pkg.task.title) parts.push('<h3>' + esc(pkg.task.title) + '</h3>');
    if (pkg.task.summary) parts.push('<p>' + esc(pkg.task.summary) + '</p>');
    if (pkg.task.nextSteps.length) {
      parts.push('<ol>' + pkg.task.nextSteps.map((s) =>
        '<li>' + esc(s) + '</li>').join('') + '</ol>');
    }
    if (matched.length) {
      parts.push('<div class="lan-rooms">' + matched.map((m, i) =>
        '<div class="lan-room glass-soft"><div><div>' + esc(m.handoff.name) +
        '</div><div class="r-meta">' + esc(m.handoff.entry || '') +
        (m.profileId ? '' : ' · ' + esc(L('本机无同名配置', 'not on this device'))) +
        '</div></div>' +
        (m.profileId
          ? '<button class="btn btn-primary btn-sm" data-handoff-open="' + i +
            '">' + esc(L('打开', 'Open')) + '</button>'
          : '') +
        '</div>').join('') + '</div>');
    }
    if (pkg.suggestedActions.length) {
      parts.push('<p class="hint">' + esc(L('建议动作', 'Suggested actions')) +
        '：' + pkg.suggestedActions.map((a) =>
          esc(a.type + (a.name ? ' · ' + a.name : ''))).join('；') + '</p>');
    }
    box.innerHTML = parts.join('');
    box.querySelectorAll('[data-handoff-open]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const m = matched[Number(btn.dataset.handoffOpen)];
        if (!m || !m.profileId) return;
        closeModal('handoff-modal');
        state.suspended.delete(m.profileId);
        openProfile(m.profileId);
        renderSuspended();
      });
    });
  }
  function importHandoffText(text) {
    const pkg = W.sanitizeHandoffPackage(String(text || ''));
    if (!pkg) {
      toast(L('不是有效的星坞交接包（kind/version 不符或内容过大）',
        'Not a valid StarDock handoff package'));
      return false;
    }
    loadedHandoff = pkg;
    renderHandoffSummary();
    toast(L('交接包已导入，确认后再打开匹配的配置',
      'Handoff imported — review before opening matched profiles'));
    return true;
  }
  function openHandoff() {
    renderHandoffSummary();
    openModal('handoff-modal');
  }

  /* ---- 命令面板 ---- */
  function paletteItemLabel(item) { return state.lang === 'en' ? item.en : item.zh; }
  function paletteItemHint(item) {
    if (item.disabled) return state.lang === 'en' ? item.reasonEn : item.reasonZh;
    let hint = state.lang === 'en' ? item.hintEn : item.hintZh;
    if (item.kind === 'profile') {
      const st = item.isActive ? L('打开中', 'active') : t(item.status || 'docked');
      hint = (hint ? hint + ' · ' : '') + st;
    }
    return hint || '';
  }
  function renderPalette(resetIndex) {
    palette.items = W.buildPaletteItems({
      profiles: state.profiles, activeId: state.activeId,
      statusOf, devpush: devpushCache
    });
    palette.visible = W.filterPaletteItems(palette.items,
      $('palette-input').value);
    if (resetIndex !== false ||
        palette.index >= palette.visible.length ||
        (palette.visible[palette.index] &&
          palette.visible[palette.index].disabled)) {
      palette.index = W.movePaletteSelection(palette.visible, -1, 1);
    }
    const list = $('palette-list');
    let html = '', lastGroup = '';
    palette.visible.forEach((item, i) => {
      if (item.group !== lastGroup) {
        lastGroup = item.group;
        const g = W.PALETTE_GROUPS[item.group] || { zh: item.group, en: item.group };
        html += '<div class="palette-group">' +
          esc(state.lang === 'en' ? g.en : g.zh) + '</div>';
      }
      html += '<div class="palette-item' + (i === palette.index ? ' active' : '') +
        (item.disabled ? ' disabled' : '') + '" role="option" id="palette-opt-' + i +
        '" data-palette-idx="' + i + '" aria-selected="' + (i === palette.index) +
        '" aria-disabled="' + !!item.disabled + '">' +
        '<span class="pi-label">' + esc(paletteItemLabel(item)) + '</span>' +
        '<span class="pi-hint">' + esc(paletteItemHint(item)) + '</span></div>';
    });
    list.innerHTML = html;
    $('palette-empty').hidden = palette.visible.length > 0;
    $('palette-input').setAttribute('aria-activedescendant',
      palette.index >= 0 ? 'palette-opt-' + palette.index : '');
    const active = list.querySelector('.palette-item.active');
    if (active) active.scrollIntoView({ block: 'nearest' });
  }
  function setPaletteIndex(i) {
    palette.index = i;
    renderPalette(false);
  }
  async function openPalette() {
    $('palette-input').value = '';
    renderPalette(true);
    openModal('palette-modal');
    $('palette-input').focus();
    /* 最近项目/手机状态以主进程为准，拉到后原地刷新（不丢输入） */
    const before = JSON.stringify(devpushCache);
    await refreshDevpushState();
    if (!$('palette-modal').hidden &&
        JSON.stringify(devpushCache) !== before) renderPalette(false);
  }
  function executePaletteItem(item) {
    if (!item) return;
    if (item.disabled) { toast(paletteItemHint(item)); return; }
    closeModal('palette-modal');
    switch (item.action) {
      case 'open-profile':
        state.suspended.delete(item.profileId);
        openProfile(item.profileId); renderSuspended(); break;
      case 'repush-recent': repushRecent(); break;
      case 'reopen-recent-project': reopenRecentProject(); break;
      case 'package-share': packageRecent(); break;
      case 'import-html': importViaDialog('html'); break;
      case 'import-zip': importViaDialog('zip'); break;
      case 'import-folder': importViaDialog('folder'); break;
      case 'import-backup': $('btn-import-backup').click(); break;
      case 'paste-code': openModal('paste-modal'); break;
      case 'send-to-phone': $('btn-devpush').click(); break;
      case 'qr-share':
        $('btn-devpush').click();
        setTimeout(() => $('btn-dp-qr').click(), 60); break;
      case 'dev-console': showDevPanel('console'); break;
      case 'dev-storage': showDevPanel('storage'); refreshDiagnostics(); break;
      case 'dev-perf': showDevPanel('perf'); refreshDiagnostics(); break;
      case 'devtools': $('btn-devtools').click(); break;
      case 'shortcuts': showDevPanel('shortcuts'); break;
      case 'catalog': $('btn-catalog').click(); break;
      case 'lan': $('btn-lan').click(); break;
      case 'skill-center': openSkillCenter('', false); break;
      case 'settings': $('btn-settings').click(); break;
      case 'handoff-copy-instruction':
        copyHandoffInstruction().catch((e) => fail(e, 'copy')); break;
      case 'handoff-export-state': exportHandoffState().catch((e) => fail(e, 'copy')); break;
      case 'handoff-import': openHandoff(); break;
      default: runAction(item.action); break;
    }
  }
  function bindPalette() {
    $('btn-palette').addEventListener('click', openPalette);
    $('btn-recent-repush').addEventListener('click', repushRecent);
    $('btn-recent-reopen').addEventListener('click', reopenRecentProject);
    $('btn-recent-package').addEventListener('click', packageRecent);
    const input = $('palette-input');
    input.addEventListener('input', () => renderPalette(true));
    input.addEventListener('keydown', (e) => {
      const move = (delta) => {
        e.preventDefault();
        setPaletteIndex(W.movePaletteSelection(palette.visible,
          palette.index, delta));
      };
      if (e.key === 'ArrowDown') move(1);
      else if (e.key === 'ArrowUp') move(-1);
      else if (e.key === 'PageDown') move(8);
      else if (e.key === 'PageUp') move(-8);
      else if (e.key === 'Home') { e.preventDefault(); setPaletteIndex(W.movePaletteSelection(palette.visible, -1, 1)); }
      else if (e.key === 'End') { e.preventDefault(); setPaletteIndex(W.movePaletteSelection(palette.visible, -1, -1)); }
      else if (e.key === 'Enter') {
        e.preventDefault();
        executePaletteItem(palette.visible[palette.index]);
      }
    });
    const list = $('palette-list');
    list.addEventListener('click', (e) => {
      const el = e.target.closest ? e.target.closest('[data-palette-idx]') : null;
      if (el) executePaletteItem(palette.visible[Number(el.dataset.paletteIdx)]);
    });
    list.addEventListener('mousemove', (e) => {
      const el = e.target.closest ? e.target.closest('[data-palette-idx]') : null;
      if (!el) return;
      const i = Number(el.dataset.paletteIdx);
      if (i !== palette.index && palette.visible[i] &&
          !palette.visible[i].disabled) setPaletteIndex(i);
    });
    $('palette-modal').addEventListener('click', (e) => {
      if (e.target === $('palette-modal')) closeModal('palette-modal');
    });
    /* 交接弹窗 */
    $('btn-handoff-close').addEventListener('click',
      () => closeModal('handoff-modal'));
    $('btn-handoff-copy').addEventListener('click', () =>
      copyHandoffInstruction(loadedHandoff || undefined).catch((e) => fail(e, 'copy')));
    $('btn-handoff-export').addEventListener('click', () =>
      exportHandoffState().catch((e) => fail(e, 'copy')));
    $('btn-handoff-import').addEventListener('click', () =>
      importHandoffText($('handoff-paste').value));
    $('btn-handoff-file').addEventListener('click', () =>
      $('handoff-file').click());
    $('handoff-file').addEventListener('change', async (e) => {
      const file = e.target.files && e.target.files[0];
      e.target.value = '';
      if (!file) return;
      if (file.size > 262144) {
        toast(L('交接包过大', 'Handoff package too large')); return;
      }
      importHandoffText(await file.text());
    });
  }

  /* ---------------- LAN UI ---------------- */
  function lanEncLabel(enc, verified) {
    if (enc === 'qr') return verified ? t('lanEncQr') : t('lanEncQrPending');
    if (enc === 'code') return t('lanEncCode');
    if (enc === 'none') return t('lanEncNone');
    if (enc === 'plain') return t('lanEncPlain');
    return '';
  }
  function renderLan() {
    frameCoalescer.schedule('lan', renderLanNow, 'normal');
  }
  function renderLanNow() {
    const lan = state.lan;
    const connected = lan.state.connected;
    $('lan-dot').classList.toggle('on', connected);
    $('lan-entry-state').textContent = !lan.available ? '' :
      connected ? (lan.state.room || t('lanConnectedPeer')) : t('lanNotConnected');
    $('lan-unavailable').hidden = lan.available;
    if (!lan.available) $('lan-unavailable').textContent = t('lanUnavailable');
    $('lan-status').textContent = !lan.available ? '' :
      lan.state.reconnecting ? t('lanReconnecting')
      : connected
        ? (lan.state.role === 'host' ? t('lanConnectedHost') : t('lanConnectedPeer')) +
          (lan.state.room ? ' · ' + lan.state.room : '')
        : t('lanNotConnected');
    const showCode = connected && lan.state.role === 'host' && lan.code;
    $('lan-code-box').hidden = !showCode;
    if (showCode) $('lan-code').textContent = lan.code;
    const showQr = !!(showCode && lan.qrSvg);
    $('lan-qr').hidden = !showQr;
    $('lan-qr-hint').hidden = !showQr;
    if (showQr && $('lan-qr').dataset.svg !== lan.qrSvg) {
      $('lan-qr').dataset.svg = lan.qrSvg;
      $('lan-qr').innerHTML = lan.qrSvg;
    }
    // 会话加密状态标识：加入端看 encMode；房主看仅加密设置 + 逐成员标识
    $('lan-enc-status').textContent = !connected ? ''
      : lan.state.role === 'host'
        ? (lan.state.encOnly ? t('lanEncOnly') : '')
        : lanEncLabel(lan.state.encMode, lan.state.encVerified);
    $('lan-enc-status').classList.toggle('lan-enc-plain',
      connected && lan.state.role !== 'host' && lan.state.encMode === 'plain');
    $('btn-lan-host').disabled = !lan.available || connected;
    $('btn-lan-rescan').disabled = !lan.available;
    $('btn-lan-manual-join').disabled = !lan.available || connected;
    $('btn-lan-leave').disabled = !connected;
    $('btn-lan-leave').textContent = lan.state.role === 'host' ? t('lanCloseRoom') : t('lanLeave');
    $('lan-peer-count').textContent = lan.peers.length;
    $('lan-members').innerHTML = lan.peers.map((peer) =>
      '<li>' + esc(peer.name || peer.id) +
      (peer.host ? ' · ' + t('lanHostTag') : '') +
      (peer.away ? ' · ' + t('lanAwayTag') : '') +
      (peer.id === lan.state.selfId ? ' · ' + t('lanSelfTag') : '') +
      (!peer.host && peer.enc ? ' · ' + esc(lanEncLabel(peer.enc, peer.encVerified)) : '') +
      (peer.role && peer.role !== 'player' ? ' · ' + esc(peer.role) : '') +
      (peer.trust === 'approve' ? ' · 房主批准' : peer.trust === 'trusted' ? ' · 熟设备' : '') +
      '</li>').join('');
    renderRooms();
  }
  function renderRooms() {
    const box = $('lan-rooms');
    if (!state.rooms.length) {
      box.innerHTML = '<p class="hint">' + t('lanNoRooms') + '</p>';
      return;
    }
    box.innerHTML = state.rooms.map((room, i) => {
      const upgrade = room.needsUpgrade || room.compatible === false;
      const encTag = Array.isArray(room.caps) && room.caps.includes('enc')
        ? t('lanEncCode') : t('lanEncPlain');
      return '<div class="lan-room glass-soft"><div><div>' + esc(room.room || room.name || room.host || ('Room ' + (i + 1))) +
      (upgrade ? ' · ' + esc(t('lanNeedsUpgrade')) : '') + '</div>' +
      '<div class="r-meta">' + esc(room.host || '') + (room.port ? ' :' + room.port : '') +
      ' · ' + esc(encTag) + '</div></div>' +
      '<input class="input input-code" maxlength="4" inputmode="numeric" placeholder="0000" data-room-code="' + i + '"' + (upgrade ? ' disabled' : '') + '>' +
      '<button class="btn btn-glass btn-sm" data-room-join="' + i + '"' + (upgrade ? ' disabled' : '') + '>' +
      esc(upgrade ? t('lanNeedsUpgrade') : t('lanJoin')) + '</button>' +
      (room.allowApprove && !upgrade
        ? '<button class="btn btn-glass btn-sm" data-room-approve="' + i + '">一键申请</button>' : '') +
      (room.template ? '<span class="r-meta"> · ' + esc(room.template) + '</span>' : '') +
      '</div>';
    }).join('');
    box.querySelectorAll('[data-room-approve]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const i = Number(btn.dataset.roomApprove);
        toast('已发送加入申请，等待房主批准…');
        await lanJoin({ room: state.rooms[i], approve: true });
      });
    });
    box.querySelectorAll('[data-room-join]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const i = Number(btn.dataset.roomJoin);
        const code = box.querySelector('[data-room-code="' + i + '"]').value.trim();
        await lanJoin({ room: state.rooms[i], code });
      });
    });
  }
  function lanErrorText(err) {
    const m = String((err && err.message) || err || '');
    if (m.includes('not_lan')) return t('lanNotLan');
    if (m.includes('rate_limited')) return t('lanRateLimited');
    if (m.includes('room_full')) return t('lanRoomFull');
    if (m.includes('bad_version')) return t('lanBadVersion');
    if (m.includes('host_left')) return t('lanHostLeft');
    if (m.includes('enc_required')) return t('lanEncRequired');
    if (m.includes('enc_failed') || m.includes('bad_enc')) return t('lanEncFailed');
    return t('lanBadCode');
  }
  async function lanJoin(payload) {
    try {
      state.lan = await api.invoke('lan:join',
        Object.assign({ profileId: state.activeId }, payload));
      renderLan();
      if (!state.lan.state.connected) toast(t('lanBadCode'));
    } catch (err) { toast(lanErrorText(err)); }
  }

  /* ---------------- 导入 ---------------- */
  async function importViaDialog(kind) {
    try {
      const created = await api.invoke('profiles:import-dialog', kind);
      if (created) { await refreshProfiles(); toast(t('imported') + '：' + created.name); openProfile(created.id); }
    } catch (err) { fail(err, 'import'); }
  }

  /* 管理工具折叠：排序/筛选/批量默认收起，展开状态只存本机
   * UI 偏好（localStorage），不碰配置数据；旧数据零迁移。 */
  function bindManageToggle() {
    const panel = $('manage-panel'), btn = $('btn-manage');
    if (!panel || !btn) return;
    let open = false;
    try { open = localStorage.getItem('sd-ui-manage') === '1'; } catch (e) {}
    const apply = () => {
      panel.hidden = !open;
      btn.setAttribute('aria-expanded', open ? 'true' : 'false');
      btn.classList.toggle('active', open);
    };
    apply();
    btn.addEventListener('click', () => {
      open = !open;
      try { localStorage.setItem('sd-ui-manage', open ? '1' : '0'); } catch (e) {}
      apply();
    });
  }
  /* 液态玻璃指针高光：光源跟随指针在玻璃表面移动（--mx/--my
   * 喂给 ::after 径向高光）。rAF 节流；减动效/节能档直接不绑，
   * 只改 CSS 变量不触发布局。 */
  function bindGlassSpecular() {
    if (!document.addEventListener) return;
    if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    let raf = 0, last = null;
    document.addEventListener('pointermove', (e) => {
      const el = e.target && e.target.closest
        ? e.target.closest('.glass-strong, .glass-soft, .btn-glass, .profile-card')
        : null;
      if (!el) return;
      last = { el, x: e.clientX, y: e.clientY };
      if (raf) return;
      raf = requestAnimationFrame(() => {
        raf = 0;
        if (!last) return;
        if (document.documentElement.dataset.perf === 'energy') return;
        const r = last.el.getBoundingClientRect();
        if (!r.width || !r.height) return;
        last.el.style.setProperty('--mx', ((last.x - r.left) / r.width * 100).toFixed(1) + '%');
        last.el.style.setProperty('--my', ((last.y - r.top) / r.height * 100).toFixed(1) + '%');
      });
    }, { passive: true });
  }
  /* ---------------- 事件绑定 ---------------- */
  function bind() {
    bindModalKeys();
    bindProfileList();
    bindLibrary();
    bindDevPanel();
    bindShortcuts();
    bindPalette();
    $('btn-stage-empty').addEventListener('click', () => {
      if (!state.profiles.length) { importViaDialog('html'); return; }
      const recent = state.profiles.slice()
        .sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0))[0];
      if (!recent) return;
      state.suspended.delete(recent.id);
      openProfile(recent.id);
      renderSuspended();
    });
    $('btn-stage-catalog').addEventListener('click', () => $('btn-catalog').click());
    $('btn-stage-paste').addEventListener('click', () => openModal('paste-modal'));
    bindManageToggle();
    bindGlassSpecular();
    $('btn-import-html').addEventListener('click', () => importViaDialog('html'));
    $('btn-import-zip').addEventListener('click', () => importViaDialog('zip'));
    $('btn-import-folder').addEventListener('click', () => importViaDialog('folder'));
    $('btn-import-backup').addEventListener('click', async () => {
      try {
        const out = await api.invoke('profiles:import-backup');
        if (out) {
          await refreshProfiles();
          // 恢复报告诚实展示：跳过 Cookie/存储失败/回滚结果不藏
          const rep = out.report || {};
          const st = rep.storage || {};
          let note = '';
          if (rep.error) note = ' · ⚠️ ' + cleanError(rep.error);
          else {
            const skipped = (rep.cookiesSkipped || 0) +
              (st.cookiesSkipped || st.skippedCookies || 0);
            if (skipped) note = ' · ⚠️ ' + L('跳过 Cookie ' + skipped + ' 个',
              skipped + ' cookie(s) skipped');
            if (st.rolledBack) note += ' · ' + L('已回滚', 'rolled back');
          }
          toast(t('imported') + '：' + out.profile.name + note);
          openProfile(out.profile.id);
        }
      } catch (err) { fail(err, 'import'); }
    });
    $('btn-paste').addEventListener('click', () => openModal('paste-modal'));
    $('btn-paste-cancel').addEventListener('click', () => closeModal('paste-modal'));
    $('btn-paste-ok').addEventListener('click', async () => {
      try {
        const created = await api.invoke('profiles:import-code', {
          name: $('paste-name').value.trim(), code: $('paste-code').value
        });
        if (!created) return; // 未声明权限确认取消：保留粘贴内容
        closeModal('paste-modal');
        $('paste-code').value = ''; $('paste-name').value = '';
        await refreshProfiles(); toast(t('imported') + '：' + created.name); openProfile(created.id);
      } catch (err) { fail(err, 'import'); }
    });

    $('btn-back').addEventListener('click', () => { const p = activePane(); try { if (p && p.webview.canGoBack()) p.webview.goBack(); } catch (e) {} });
    $('btn-forward').addEventListener('click', () => { const p = activePane(); try { if (p && p.webview.canGoForward()) p.webview.goForward(); } catch (e) {} });
    $('btn-reload').addEventListener('click', () => { if (state.activeId) reloadProfile(state.activeId); });
    $('device-select').addEventListener('change', (e) => {
      const pane = activePane();
      if (!pane) return;
      pane.deviceId = e.target.value;
      pane.el.querySelector('.pane-device').value = pane.deviceId;
      layoutPane(pane); layoutPanes(); saveWorkspace();
    });
    $('btn-rotate').addEventListener('click', () => {
      const pane = activePane();
      if (!pane) return;
      pane.landscape = !pane.landscape; layoutPane(pane); layoutPanes(); saveWorkspace();
    });
    $('btn-add-pane').addEventListener('click', () => {
      if (!state.activeId) return;
      const rec = state.running.get(state.activeId);
      const used = rec.panes.map((p) => p.deviceId);
      const next = S.DEVICES.find((d) => !used.includes(d.id)) || S.DEVICES[0];
      if (addPane(state.activeId, next.id, false)) saveWorkspace();
    });
    ['opt-cutout', 'opt-statusbar', 'opt-safearea'].forEach((id) =>
      $(id).addEventListener('change', () => {
        for (const rec of state.running.values()) rec.panes.forEach(renderOverlays);
      }));
    $('zoom-select').addEventListener('change', layoutPanes);
    $('btn-screenshot').addEventListener('click', () => { const p = activePane(); if (p) screenshotPane(p); });
    $('btn-devtools').addEventListener('click', () => { const p = activePane(); try { if (p) p.webview.openDevTools(); } catch (e) {} });
    $('btn-console').addEventListener('click', () => runAction('console'));
    $('btn-console-clear').addEventListener('click', () => { $('console-log').innerHTML = ''; });
    $('btn-suspend').addEventListener('click', () => { if (state.activeId) suspendProfile(state.activeId); });
    $('btn-dock-toggle').addEventListener('click', () => {
      state.dockCollapsed = !state.dockCollapsed; renderSuspended(); layoutPanes();
    });

    /* 设置 */
    $('btn-settings').addEventListener('click', () => {
      $('set-language').value = state.settings.language;
      $('set-theme').value = state.settings.theme;
      fillDeviceSelect($('set-device'), state.settings.defaultDevice);
      $('set-device-name').value = state.settings.deviceName;
      $('set-perf-mode').value = state.settings.perfMode || 'balanced';
      $('set-perf-thermal').checked = state.settings.perfAutoThermal !== false;
      renderPerfStatus();
      $('set-autoreload').checked = !!state.settings.autoReload;
      $('set-update-check').checked = state.settings.updateCheck !== false;
      $('set-restore-workspace').checked = state.settings.restoreWorkspace === true;
      $('glass-note').textContent = t('glassNote');
      $('about-line').textContent = t('about') + ' · ' + t('version') + ' ' + state.info.version +
        (state.info.deviceFingerprint ? ' · ' + t('deviceFingerprint') + '：' + state.info.deviceFingerprint : '');
      openModal('settings-modal');
    });
    const saveSettings = async () => {
      state.settings = await api.invoke('settings:set', {
        language: $('set-language').value,
        theme: $('set-theme').value,
        defaultDevice: $('set-device').value,
        deviceName: $('set-device-name').value.trim() || state.settings.deviceName,
        autoReload: $('set-autoreload').checked,
        perfMode: $('set-perf-mode').value,
        perfAutoThermal: $('set-perf-thermal').checked,
        updateCheck: $('set-update-check').checked,
        restoreWorkspace: $('set-restore-workspace').checked
      });
      applyPerf(await api.invoke('perf:state').catch(() => null));
      state.lang = S.resolveLang(state.settings.language, state.info.systemLocale);
      applyTheme(); applyI18n();
    };
    ['set-language', 'set-theme', 'set-device', 'set-autoreload', 'set-update-check', 'set-perf-mode', 'set-perf-thermal', 'set-restore-workspace'].forEach((id) =>
      $(id).addEventListener('change', saveSettings));
    $('set-device-name').addEventListener('change', saveSettings);
    $('btn-settings-close').addEventListener('click', () => closeModal('settings-modal'));
    $('permission-close').addEventListener('click', () => closeModal('permission-modal'));
    document.querySelectorAll('[data-github]').forEach((el) =>
      el.addEventListener('click', async () => {
        const ok = await api.invoke('shell:open-github', el.dataset.github)
          .catch(() => false);
        if (!ok) toast(L('打开链接失败，请检查默认浏览器设置',
          'Could not open link — check your default browser'));
      }));
    if (api.on) api.on('evt:open-external-failed', () =>
      toast(L('打开链接失败，请检查默认浏览器设置',
        'Could not open link — check your default browser')));
    let pendingUpdate = null;
    async function runUpdateCheck(manual) {
      if (manual) $('update-status').textContent = t('checkingUpdate');
      try {
        const r = await api.invoke('update:check');
        if (!r || r.error || !r.latest) {
          // 无电脑版版本信息绝不显示「已是最新版」假安慰
          if (manual) $('update-status').textContent =
            (r && r.friendly) || t('updateCheckFailed');
          return;
        }
        const staleNote = r.stale ? '（' + t('updateStale') + '）' : '';
        if (r.hasUpdate) {
          pendingUpdate = r;
          const msg = t('updateAvailable') + '：' + r.latest + '（' + t('version') + ' ' + r.current + '）' + staleNote;
          if (manual) $('update-status').textContent = msg;
          if (r.latest !== state.settings.dismissedUpdateVersion) {
            $('update-banner-text').textContent = msg;
            $('update-banner').hidden = false;
          }
        } else if (manual) {
          /* 部分线路未响应时不得假报已最新，文案如实降级 */
          $('update-status').textContent =
            (r.partial ? t('upToDatePartial') : t('upToDate')) +
            '（' + r.current + '）' + staleNote;
        }
      } catch (err) {
        if (manual) $('update-status').textContent = t('updateCheckFailed');
      }
    }
    $('btn-check-update').addEventListener('click', () => runUpdateCheck(true));
    $('btn-update-download').addEventListener('click', () => {
      if (pendingUpdate) api.invoke('shell:open-url', pendingUpdate.url);
      $('update-banner').hidden = true;
    });
    $('btn-update-later').addEventListener('click', () => {
      // 「稍后」只关横幅，不记忽略版本，下次检查仍会提醒
      $('update-banner').hidden = true;
    });
    $('btn-update-dismiss').addEventListener('click', async () => {
      if (pendingUpdate) {
        state.settings = await api.invoke('settings:set', { dismissedUpdateVersion: pendingUpdate.latest });
      }
      $('update-banner').hidden = true;
    });
    state.runUpdateCheck = runUpdateCheck;

    /* Curated catalog in-app */
    /* 精选目录懒加载：冷启动不加载 catalog.html 及其网络目录；
     * 首次打开才载入。节能档关闭即卸载释放内存，性能/均衡保留
     * 已载页面秒开（性能档另在空闲时预加载，见 init）。 */
    const loadCatalog = () => {
      const frame = $('catalog-frame');
      if (!frame.getAttribute('src')) frame.src = frame.dataset.src;
    };
    $('btn-catalog').addEventListener('click', () => {
      loadCatalog();
      openModal('catalog-modal');
    });
    $('btn-catalog-close').addEventListener('click', () =>
      closeModal('catalog-modal'));
    state.loadCatalog = loadCatalog;
    /* 目录页对账回执：只认 catalog iframe 来源。profiles 请求回
     * 真实配置列表（name + catalogId=manifestId）；导入完成/
     * 取消/失败发 import-result，目录页据此确认或回滚待确认标记。 */
    const catalogPost = (msg) => {
      const frame = $('catalog-frame');
      if (frame && frame.contentWindow) {
        frame.contentWindow.postMessage(msg, '*');
      }
    };
    const sendCatalogProfiles = async () => {
      await refreshProfiles().catch(() => {});
      catalogPost({ type: 'stardock-catalog-profiles',
        profiles: state.profiles.map((prof) => ({
          catalogId: prof.manifestId || null,
          version: prof.manifestVersion || '' })) });
    };
    window.addEventListener('message', async (e) => {
      const d = e.data || {};
      /* 只认精选目录 iframe 本身发来的消息：内容页/其他 frame 伪造
       * 同 type 的 postMessage 不得触发目录导入或对账（主进程另有
       * 来源校验 + sha256 必填，这里先把来源钉死）。 */
      const frame = $('catalog-frame');
      if (!frame || e.source !== frame.contentWindow) return;
      if (d.type === 'stardock-catalog-profiles-request') {
        await sendCatalogProfiles();
        return;
      }
      if (d.type !== 'stardock-catalog-import') return;
      $('catalog-modal').hidden = true;
      try {
        const prof = await api.invoke('catalog:import',
          { url: d.url, name: d.name, sha256: d.sha256, size: d.size });
        await refreshProfiles();
        catalogPost({ type: 'stardock-catalog-import-result',
          ok: !!(prof && prof.id),
          sha256: d.sha256 || '',
          version: (prof && prof.manifestVersion) || '',
          id: (prof && prof.manifestId) || '' });
        await sendCatalogProfiles();
        if (prof && prof.id) openProfile(prof.id);
      } catch (err) {
        catalogPost({ type: 'stardock-catalog-import-result',
          ok: false, sha256: d.sha256 || '', id: '' });
        fail(err, 'import');
      }
    });

    /* LAN */
    $('btn-lan').addEventListener('click', async () => {
      $('lan-room-name').value = state.settings.deviceName + (state.lang === 'en' ? "'s StarDock" : ' 的星坞');
      openModal('lan-modal');
      state.lan = await api.invoke('lan:snapshot');
      renderLan();
      if (state.lan.available && !state.lan.state.connected) discoverRooms();
    });
    $('btn-lan-close').addEventListener('click', () => closeModal('lan-modal'));
    $('btn-lan-host').addEventListener('click', async () => {
      try {
        state.lan = await api.invoke('lan:host', {
          roomName: $('lan-room-name').value.trim(),
          encOnly: $('lan-enc-only').checked,
          profileId: state.activeId,
        });
        renderLan();
      } catch (err) { fail(err, 'lan'); }
    });
    $('btn-lan-rescan').addEventListener('click', discoverRooms);
    $('btn-lan-manual-join').addEventListener('click', async () => {
      const text = $('lan-manual-addr').value.trim();
      const link = S.parseJoinLink(text); // 粘贴 stardock://join 链接（含扫码秘密 s）
      if (link) {
        await lanJoin({
          host: link.host, port: link.port,
          code: link.code || $('lan-manual-code').value.trim(),
          secret: link.secret || undefined,
        });
        return;
      }
      const parsed = S.parseHostPort(text);
      if (!parsed) { toast(t('lanManualHint')); return; }
      await lanJoin({ host: parsed.host, port: parsed.port, code: $('lan-manual-code').value.trim() });
    });
    $('btn-lan-leave').addEventListener('click', async () => {
      state.lan = await api.invoke('lan:leave');
      renderLan();
    });

    /* 拖放导入：窗口任意位置松手。拖动中按内容分类换提示
     * （文件数/文本/交接包），落下后未知类型预筛汇总、不逐个
     * 报错；文本拖入只预填粘贴弹窗，导入仍经用户确认与主进程
     * 权限门控；交接包拖入只净化展示，不自动打开任何配置。 */
    let dragDepth = 0;
    const dropOverlay = $('drop-overlay');
    function paintDropHint(cls) {
      let title, detail;
      if (cls.kind === 'text') {
        title = L('松手粘贴导入', 'Drop to paste-import');
        detail = L('代码会填入粘贴导入框，确认后才导入；交接包 JSON 会打开交接查看',
          'Code fills the paste box for your confirmation; handoff JSON opens the handoff review');
      } else if (cls.kind === 'files-handoff') {
        title = L('松手打开交接包', 'Drop to open handoff package');
        detail = L('只查看与匹配本机配置，不自动打开',
          'Review and match local profiles only — nothing opens automatically');
      } else if (cls.count > 1) {
        title = L('松手导入 ' + cls.count + ' 个文件',
          'Drop to import ' + cls.count + ' files');
        detail = L('HTML / ZIP / .stardock / 文件夹 / Skill / 交接包均可，逐个确认',
          'HTML / ZIP / .stardock / folders / Skill / handoff — confirmed one by one');
      } else {
        title = L('松手导入', 'Drop to import');
        detail = L('HTML / ZIP / .stardock / 文件夹均可，窗口任意位置松手',
          'HTML / ZIP / .stardock / folders — drop anywhere in the window');
      }
      $('drop-title').textContent = title;
      $('drop-detail').textContent = detail;
      dropOverlay.classList.toggle('drop-unknown', cls.kind === 'text');
    }
    function hideDrop() { dragDepth = 0; dropOverlay.hidden = true; }
    const dragClass = (e) => W.classifyDrop({
      items: e.dataTransfer ? Array.from(e.dataTransfer.items || [])
        .map((i) => ({ kind: i.kind, type: i.type })) : [],
      types: e.dataTransfer ? Array.from(e.dataTransfer.types || []) : []
    });
    window.addEventListener('dragenter', (e) => {
      e.preventDefault(); dragDepth++;
      dropOverlay.hidden = false; paintDropHint(dragClass(e));
    });
    window.addEventListener('dragleave', (e) => {
      e.preventDefault();
      if (--dragDepth <= 0) hideDrop();
    });
    window.addEventListener('dragover', (e) => {
      e.preventDefault();
      if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy';
      if (dropOverlay.hidden) { dropOverlay.hidden = false; paintDropHint(dragClass(e)); }
    });
    window.addEventListener('drop', async (e) => {
      e.preventDefault(); hideDrop();
      const files = Array.from(e.dataTransfer.files || []);
      if (!files.length) {
        const text = e.dataTransfer.getData('text/plain') || '';
        if (!text.trim()) return;
        if (W.sanitizeHandoffPackage(text.trim())) {
          openHandoff(); importHandoffText(text.trim()); return;
        }
        $('paste-code').value = text.slice(0, 512 * 1024);
        openModal('paste-modal');
        return;
      }
      let skippedNoPath = 0, skippedUnknown = 0;
      for (const file of files) {
        if (W.isHandoffFileName(file.name)) {
          if (file.size > 262144) { skippedUnknown++; continue; }
          openHandoff();
          importHandoffText(await file.text());
          continue;
        }
        const filePath = api.pathForFile(file);
        if (!filePath) { skippedNoPath++; continue; }
        const one = W.classifyDrop({ files: [{ name: file.name }] });
        if (one.unknown > 0) { skippedUnknown++; continue; }
        try {
          if (/\.stardock-skill$/i.test(filePath.trim())) {
            const pkg = await api.invoke('skill:import-path', filePath);
            if (pkg) confirmSkillPackage(pkg);
            continue;
          }
          const created = await api.invoke('profiles:import-path', filePath);
          if (!created) continue; // 用户在权限/溯源确认中取消
          await refreshProfiles(); toast(t('imported') + '：' + created.name); openProfile(created.id);
        } catch (err) { fail(err, 'import'); }
      }
      const skipped = [];
      if (skippedUnknown) skipped.push(skippedUnknown + ' ' +
        L('个不支持的文件已跳过（只支持 HTML / ZIP / .stardock / 文件夹 / Skill / 交接包）',
          'unsupported file(s) skipped'));
      if (skippedNoPath) skipped.push(skippedNoPath + ' ' +
        L('个文件无法导入（没有本地路径）', 'file(s) have no local path'));
      if (skipped.length) toast(skipped.join('；'));
    });
    window.addEventListener('dragend', hideDrop);
    window.addEventListener('blur', hideDrop);

    window.addEventListener('resize', () => frameCoalescer.schedule('layout', layoutPanes, 'critical'));

    /* 主进程事件 */
    api.on('evt:perf', (payload) => applyPerf(payload));
    api.on('evt:theme', ({ systemDark }) => {
      if (state.info) state.info.systemDark = !!systemDark;
      if (state.settings) applyTheme();
    });
    api.on('quick-imported', async (prof) => { await refreshProfiles(); if (prof && prof.id) openProfile(prof.id); });
    api.on('evt:open-profile', async ({ profileId }) => {
      if (!profileId) return;
      await refreshProfiles();
      if (profileById(profileId)) openProfile(profileId);
    });
    api.on('evt:sync', (detail) => {
      if (!detail || !detail.profileId) return;
      const rec = state.running.get(detail.profileId);
      if (!rec) return; // 页面没开：事件已排队，onSync 订阅时拉取
      rec.panes.forEach((pane) => {
        if (!paneOnProfileOrigin(pane)) return;
        try { pane.webview.send('stardock-sync', detail); } catch (e) {}
      });
    });
    api.on('quick-join', async (j) => { if (j && j.host) await lanJoin({ host: j.host, port: Number(j.port)||0, code: j.code||'' }); });
    api.on('evt:files-changed', ({ profileId }) => {
      if (state.settings.autoReload && state.running.has(profileId)) {
        reloadProfile(profileId);
        if (profileId === state.activeId) toast(t('filesChanged'));
      }
    });
    api.on('evt:lan', ({ kind, payload, state: lanState, peers, code, qrSvg, boundProfileId }) => {
      if (lanState) state.lan.state = lanState;
      if (peers) state.lan.peers = peers;
      if (code !== undefined) state.lan.code = code;
      if (qrSvg !== undefined) state.lan.qrSvg = qrSvg;
      if (boundProfileId !== undefined) state.lan.boundProfileId = boundProfileId;
      if (kind === 'bound' && state.lan.boundProfileId) {
        const rec = state.running.get(state.lan.boundProfileId);
        if (rec) rec.panes.forEach((pane) => {
          if (paneOnProfileOrigin(pane)) {
            pushLanToWebview(pane);
          }
        });
      }
      if (kind === 'message') {
        const msg = payload || {};
        broadcastLanDetail({
          kind: 'message', data: msg.data, from: msg.from, fromName: msg.fromName,
          to: msg.to, seq: msg.seq, replay: msg.replay,
        });
      } else if (kind === 'peers') {
        broadcastLanDetail({ kind: 'peers', peers: state.lan.peers });
      } else if (kind === 'state') {
        broadcastLanDetail({ kind: 'state', state: state.lan.state });
        broadcastLanDetail({ kind: 'peers', peers: state.lan.peers });
      } else if (kind === 'sync') {
        const sync = payload || {};
        broadcastLanDetail({ kind: 'sync', syncKind: sync.kind, peer: sync.peer, peers: sync.peers, reason: sync.reason });
      } else if (kind === 'join-request') {
        const req = payload || {};
        const okJoin = window.confirm(
          '「' + (req.name || req.id || '?') + '」想加入房间（' + (req.role || 'player') + '），批准吗？\n批准后将记住这台设备，下次免码直入。');
        api.invoke(okJoin ? 'lan:approve' : 'lan:deny', { requestId: req.requestId });
      } else if (kind === 'error') {
        const reason = (payload && (payload.reason || payload.message)) || String(payload || 'error');
        broadcastLanDetail({ kind: 'error', reason });
        toast(reason === 'reconnecting' ? t('lanReconnecting') : t('lanGenericError'));
      }
      renderLan();
    });
  }

  async function discoverRooms() {
    try {
      state.rooms = await api.invoke('lan:discover');
      renderRooms();
    } catch (err) { state.rooms = []; renderRooms(); }
  }


  /* ---------------- DevPush 一条龙 ---------------- */
  function bindDevPush() {
    const status = (txt) => { $('dp-status').textContent = txt || ''; };
    $('btn-devpush').addEventListener('click', async () => {
      openModal('devpush-modal');
      try {
        const st = await api.invoke('devpush:state');
        devpushCache = st; renderRecentStrip();
        if (st.projectPath) $('dp-project').textContent = st.projectPath;
        $('dp-hot').checked = !!st.hot;
        if (st.lastPhone) status(t('sendToPhone') + ' → ' + (st.lastPhone.name || st.lastPhone.host));
      } catch (e) {}
      discoverPhones();
    });
    $('btn-dp-close').addEventListener('click', () => closeModal('devpush-modal'));
    $('btn-dp-pick').addEventListener('click', async () => {
      try {
        const r = await api.invoke('devpush:pick');
        if (r) { $('dp-project').textContent = r.name + ' · ' + Math.round(r.size / 1024) + ' KB'; refreshDevpushState(); discoverPhones(); }
      } catch (e) { status(t('devPushFailed') + ': ' + e.message); }
    });
    async function sendTo(target) {
      status(t('devPushSending'));
      try { const r = await api.invoke('devpush:send', target || {}); status(t('devPushDone') + ' · ' + r.name); toast(t('devPushDone')); refreshDevpushState(); }
      catch (e) { status(t('devPushFailed') + ': ' + e.message); }
    }
    async function discoverPhones() {
      $('dp-phones').innerHTML = '';
      let phones = [];
      try { phones = await api.invoke('devpush:discover'); } catch (e) {}
      if (!phones.length) { $('dp-phones').innerHTML = '<p class="hint">' + t('devPushNoPhone') + '</p>'; return; }
      for (const ph of phones) {
        const b = document.createElement('button');
        b.className = 'btn btn-glass'; b.textContent = ph.name + ' (' + ph.host + ')';
        b.addEventListener('click', () => sendTo({ host: ph.host, port: ph.port }));
        $('dp-phones').appendChild(b);
      }
    }
    $('btn-dp-discover').addEventListener('click', discoverPhones);
    $('btn-dp-manual-send').addEventListener('click', () => {
      const m = /^(.+):(\d+)$/.exec($('dp-manual').value.trim());
      if (m) sendTo({ host: m[1], port: Number(m[2]) }); else status(t('lanManualHint'));
    });
    $('btn-dp-export').addEventListener('click', async () => {
      try {
        const r = await api.invoke('devpush:export', {
          encrypt: $('dp-encrypt').checked
        });
        if (!r) return; // 用户取消保存
        status(t('devPushExported') + '：' + r.path +
          (r.encrypted ? ' · 🔒 ' + r.keyId + ' · ' + r.keyPath +
            ' · ' + t('devPushKeySeparate') : ''));
        toast(t('devPushExported') + '：' + r.name);
      } catch (e) { status(t('devPushFailed') + ': ' + e.message); }
    });
    $('dp-hot').addEventListener('change', async (e) => {
      try { await api.invoke('devpush:hot', { enabled: e.target.checked }); } catch (err) { status(err.message); }
    });
    $('btn-dp-qr').addEventListener('click', async () => {
      try {
        const r = await api.invoke('devpush:qr');
        $('dp-qr').innerHTML = r.qrSvg;
        $('dp-qr-exp').textContent = new Date(r.expiresAt).toLocaleTimeString();
      } catch (e) { status(t('devPushFailed') + ': ' + e.message); }
    });
    if (api.on) api.on('evt:devpush', (ev) => {
      if (ev.kind === 'progress') status(t('devPushSending') + ' ' + Math.round(ev.sent / ev.total * 100) + '%');
      if (ev.kind === 'done') status(t('devPushDone') + ' · ' + ev.name);
      if (ev.kind === 'error') status(t('devPushFailed') + ': ' + ev.error);
    });
  }


  /* ---------------- Skill 中心 ---------------- */
  let SK = window.StarDockSkill || null;
  let skillLoad = null;
  function ensureSkill() {
    if (SK) return Promise.resolve(SK);
    if (!skillLoad) {
      skillLoad = new Promise((resolve, reject) => {
        const el = document.createElement('script');
        el.src = '../skill.js';
        el.onload = () => { SK = window.StarDockSkill; resolve(SK); };
        el.onerror = () => { skillLoad = null; reject(new Error('skill.js')); };
        document.head.appendChild(el);
      });
    }
    return skillLoad;
  }
  let skillHighlightId = '';
  let skillImported = null; // {manifest, markdown}
  function renderSkillList() {
    if (!SK) return;
    const list = $('skill-list');
    list.innerHTML = SK.BUILTIN.map((sk) => {
      const name = state.lang === 'en' ? sk.nameEn : sk.nameZh;
      const desc = state.lang === 'en' ? sk.descEn : sk.descZh;
      const hl = sk.id === skillHighlightId;
      return '<article class="profile-card glass-soft' + (hl ? ' active' : '') +
        '" data-skill="' + sk.id + '">' +
        '<div class="p-name">' + esc(name) +
        '<span class="status-pill docked">' + esc(SK.platformLabel(sk.platform, state.lang)) + '</span></div>' +
        '<div class="p-meta">' + esc(sk.id) + ' · ' + esc(desc) + '<br>' +
        esc(SK.deepLink(sk.id)) + '</div>' +
        '<div class="p-actions">' +
        '<button class="btn btn-primary btn-sm" data-skill-act="copy">' + t('skillCopyInstall') + '</button>' +
        '<button class="btn btn-glass btn-sm" data-skill-act="share">' + t('skillShare') + '</button>' +
        '<button class="btn btn-glass btn-sm" data-skill-act="repo">' + t('skillOpenRepo') + '</button>' +
        '</div></article>';
    }).join('');
    list.querySelectorAll('[data-skill]').forEach((card) => {
      const sk = SK.builtinById(card.dataset.skill);
      card.querySelectorAll('button[data-skill-act]').forEach((btn) => {
        btn.addEventListener('click', async () => {
          try {
            if (btn.dataset.skillAct === 'copy') {
              await api.invoke('skill:copy', SK.installText(sk, state.lang));
              toast(t('skillCopied'));
            } else if (btn.dataset.skillAct === 'share') {
              await api.invoke('skill:copy', SK.shareText(sk, state.lang));
              toast(t('skillShareCopied'));
            } else {
              const ok = await api.invoke('skill:open-repo', sk.id);
              if (!ok) toast(L('打开链接失败，请检查默认浏览器设置',
                'Could not open link — check your default browser'));
            }
          } catch (err) {
            fail(err, btn.dataset.skillAct === 'repo' ? 'openLink' : 'copy');
          }
        });
      });
    });
  }
  async function openSkillCenter(highlightId, confirm) {
    await ensureSkill().catch(() => null);
    if (!SK) return;
    skillHighlightId = highlightId || '';
    renderSkillList();
    const banner = $('skill-confirm');
    if (confirm && SK.builtinById(skillHighlightId)) {
      const sk = SK.builtinById(skillHighlightId);
      banner.textContent = (state.lang === 'en' ? sk.nameEn : sk.nameZh) +
        ' — ' + t('skillDeepConfirm');
      banner.hidden = false;
    } else if (confirm && skillHighlightId) {
      banner.textContent = t('skillUnknown');
      banner.hidden = false;
    } else {
      banner.hidden = true;
    }
    openModal('skill-modal');
  }
  function showImportedSkill(pkg) {
    skillImported = pkg;
    const m = pkg.manifest;
    $('skill-imported-title').textContent = t('skillImportedTitle') + '：' + m.name;
    $('skill-imported-meta').textContent =
      [m.id, m.version ? 'v' + m.version : '', SK.platformLabel(m.platform, state.lang),
       m.author, m.description].filter(Boolean).join(' · ');
    $('skill-imported-md').value = pkg.markdown;
    $('skill-imported').hidden = false;
    openSkillCenter('', false);
  }
  async function confirmSkillPackage(pkg) {
    await ensureSkill().catch(() => null);
    if (!SK) return;
    const m = pkg.manifest;
    const meta = [m.name, m.version ? 'v' + m.version : '',
      SK.platformLabel(m.platform, state.lang)].filter(Boolean).join(' · ');
    if (confirm(t('skillConfirmTitle') + '\n' + meta + '\n' + t('skillConfirmBody'))) {
      showImportedSkill(pkg);
    }
  }
  function bindSkillCenter() {
    $('btn-skill-center').addEventListener('click', () => {
      $('settings-modal').hidden = true;
      openSkillCenter('', false);
    });
    $('btn-skill-close').addEventListener('click', () =>
      closeModal('skill-modal'));
    $('btn-skill-import').addEventListener('click', async () => {
      try {
        const pkg = await api.invoke('skill:import-dialog');
        if (pkg) confirmSkillPackage(pkg);
      } catch (err) { fail(err, 'skill'); }
    });
    $('btn-skill-copy-md').addEventListener('click', async () => {
      if (!skillImported) return;
      try {
        await api.invoke('skill:copy', skillImported.markdown);
        toast(t('skillCopied'));
      } catch (err) { fail(err, 'copy'); }
    });
    $('btn-skill-share-md').addEventListener('click', async () => {
      if (!skillImported) return;
      const m = skillImported.manifest;
      try {
        await api.invoke('skill:copy',
          m.name + (m.version ? ' v' + m.version : '') + '\n\n' + skillImported.markdown);
        toast(t('skillShareCopied'));
      } catch (err) { fail(err, 'copy'); }
    });
    if (api.on) {
      api.on('evt:skill-open', (ev) => openSkillCenter(ev && ev.id, true));
      api.on('evt:skill-package', (pkg) => { if (pkg) confirmSkillPackage(pkg); });
    }
  }

  /* ---------------- 冷启动：默认主界面，不自动打开配置 ---------------- */
  async function init() {
    // 四路 IPC 并行拉取（互不依赖），只渲染一遍，不再串行等待+重复渲染
    const [info, settings, lan, profiles, perf] = await Promise.all([
      api.invoke('app:info'),
      api.invoke('settings:get'),
      api.invoke('lan:snapshot').catch(() => state.lan),
      api.invoke('profiles:list'),
      api.invoke('perf:state').catch(() => null)
    ]);
    applyPerf(perf);
    state.info = info;
    state.settings = settings;
    state.lan = lan;
    state.profiles = profiles;
    state.lang = S.resolveLang(state.settings.language, state.info.systemLocale);
    fillDeviceSelect($('device-select'), state.settings.defaultDevice);
    applyTheme();
    bind();
    bindDevPush();
    bindSkillCenter();
    applyI18n(); // 内含 renderProfiles/renderSuspended/renderLan/updateToolbar 各一遍
    refreshDevpushState(); // 最近项目条（重推/重开/打包）
    syncStageEmpty();
    // 工作区恢复默认关（冷启动只进主界面）；用户开启才重开上次布局
    if (state.settings.restoreWorkspace === true) {
      await restoreWorkspace().catch(() => {});
    }
    // 性能档：空闲预加载精选目录，打开秒开；均衡/节能不预付成本
    if (perfPolicy().preload === 'idle' && state.loadCatalog) {
      const idle = window.requestIdleCallback ||
        ((cb) => setTimeout(cb, 1500));
      idle(() => state.loadCatalog());
    }
    try {
      const pending = await api.invoke('skill:pending');
      if (pending && pending.kind === 'open') openSkillCenter(pending.id, true);
      else if (pending && pending.kind === 'package') confirmSkillPackage(pending.pkg);
    } catch (e) {}
    if (state.settings.updateCheck !== false && state.runUpdateCheck) state.runUpdateCheck(false).catch(() => {});
  }
  init().catch((err) => fail(err, 'generic'));
})();
