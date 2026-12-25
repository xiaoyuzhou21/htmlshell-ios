// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* 星坞 StarDock 电脑版 — 渲染层（vanilla JS，无构建步骤） */
(function () {
  const S = window.StarDockShared;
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
    lan: { available: false, state: { connected: false, role: 'none', room: '', selfId: '', peerCount: 0 }, peers: [], code: '' },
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
  function fail(err) { toast(t('importFailed') + '：' + (err && err.message ? err.message : err)); }

  /* ---------------- i18n / 主题 ---------------- */
  function applyI18n() {
    document.documentElement.lang = state.lang === 'en' ? 'en' : 'zh-CN';
    document.querySelectorAll('[data-i18n]').forEach((el) => { el.textContent = t(el.dataset.i18n); });
    document.querySelectorAll('[data-i18n-title]').forEach((el) => { el.title = t(el.dataset.i18nTitle); });
    $('paste-code').placeholder = t('pastePlaceholder');
    $('btn-dock-toggle').textContent = state.dockCollapsed ? t('expand') : t('collapse');
    renderProfiles(); renderSuspended(); renderLan(); updateToolbar();
  }
  function applyTheme() {
    const theme = state.settings.theme;
    const dark = theme === 'dark' || (theme === 'auto' && (!state.info || state.info.systemDark));
    document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  }
  function fillDeviceSelect(select, value) {
    select.innerHTML = S.DEVICES.map((d) =>
      '<option value="' + d.id + '"' + (d.id === value ? ' selected' : '') + '>' + esc(d.name) +
      ' · ' + d.width + '×' + d.height + '</option>').join('');
  }

  /* ---------------- 配置列表 ---------------- */
  function renderProfiles() {
    const list = $('profile-list');
    $('profile-count').textContent = state.profiles.length;
    $('empty-state').hidden = state.profiles.length > 0;
    list.innerHTML = state.profiles.map((p) => {
      const st = statusOf(p.id);
      const actions = [];
      if (st === 'docked') actions.push('<button class="btn btn-primary btn-sm" data-act="open">' + t('open') + '</button>');
      if (st === 'running') {
        actions.push('<button class="btn btn-glass btn-sm" data-act="open">' + t('open') + '</button>');
        actions.push('<button class="btn btn-glass btn-sm" data-act="suspend">' + t('suspend') + '</button>');
        actions.push('<button class="btn btn-glass btn-sm" data-act="close">' + t('close') + '</button>');
      }
      if (st === 'suspended') {
        actions.push('<button class="btn btn-primary btn-sm" data-act="resume">' + t('resume') + '</button>');
        actions.push('<button class="btn btn-glass btn-sm" data-act="close">' + t('close') + '</button>');
      }
      actions.push('<button class="btn btn-glass btn-sm" data-act="rename">' + t('rename') + '</button>');
      actions.push('<button class="btn btn-glass btn-sm" data-act="update">' + t('updateSite') + '</button>');
      actions.push('<button class="btn btn-glass btn-sm" data-act="folder">' + t('openFolder') + '</button>');
      actions.push('<button class="btn btn-glass btn-sm" data-act="clear">' + t('clearData') + '</button>');
      actions.push('<button class="btn btn-danger btn-sm" data-act="delete">' + t('delete') + '</button>');
      return '<article class="profile-card glass-soft' + (p.id === state.activeId ? ' active' : '') + '" data-id="' + p.id + '">' +
        '<div class="p-name">' + esc(p.name) +
        '<span class="status-pill ' + st + '">' + t(st) + '</span></div>' +
        '<div class="p-meta">' + t('entryFile') + '：' + esc(p.entry) + '<br>' +
        t('updatedAt') + ' ' + esc(S.formatTime(p.updatedAt, state.lang)) + '</div>' +
        '<div class="p-actions">' + actions.join('') + '</div></article>';
    }).join('');
    list.querySelectorAll('.profile-card').forEach((card) => {
      const id = card.dataset.id;
      card.addEventListener('click', (e) => {
        if (e.target.closest('button')) return;
        if (statusOf(id) === 'running') activate(id);
      });
      card.querySelectorAll('button[data-act]').forEach((btn) => {
        btn.addEventListener('click', () => profileAction(id, btn.dataset.act, card));
      });
    });
  }

  async function profileAction(id, act, card) {
    try {
      if (act === 'open') openProfile(id);
      else if (act === 'resume') { state.suspended.delete(id); openProfile(id); }
      else if (act === 'suspend') await suspendProfile(id);
      else if (act === 'close') closeProfile(id);
      else if (act === 'rename') startRename(id, card);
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
      } else if (act === 'update') {
        const updated = await api.invoke('profiles:update-site', id);
        if (updated) { await refreshProfiles(); reloadProfile(id, true); }
      }
    } catch (err) { fail(err); }
  }

  function startRename(id, card) {
    const p = profileById(id);
    const nameEl = card.querySelector('.p-name');
    const input = document.createElement('input');
    input.className = 'input'; input.value = p.name; input.maxLength = 80;
    nameEl.replaceChildren(input);
    input.focus(); input.select();
    const commit = async () => {
      const name = input.value.trim();
      if (name && name !== p.name) {
        try { await api.invoke('profiles:rename', { id, name }); await refreshProfiles(); }
        catch (err) { fail(err); renderProfiles(); }
      } else renderProfiles();
    };
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter') commit(); if (e.key === 'Escape') renderProfiles(); });
    input.addEventListener('blur', commit);
  }

  async function refreshProfiles() {
    state.profiles = await api.invoke('profiles:list');
    renderProfiles(); renderSuspended(); updateToolbar();
  }

  /* ---------------- 运行 / 挂起 / 关闭 ---------------- */
  function openProfile(id) {
    if (!state.running.has(id)) {
      const container = document.createElement('div');
      container.className = 'profile-stage';
      container.style.display = 'contents';
      $('stage').appendChild(container);
      const rec = { container, panes: [] };
      state.running.set(id, rec);
      addPane(id, state.settings.defaultDevice, false);
    }
    activate(id);
  }
  function activate(id) {
    state.activeId = id;
    for (const [pid, rec] of state.running) {
      rec.container.style.display = pid === id ? 'contents' : 'none';
    }
    $('stage-empty').hidden = state.running.has(id);
    const p = profileById(id);
    if (p) $('current-name').textContent = p.name;
    renderProfiles(); updateToolbar();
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
      else { state.activeId = null; $('stage-empty').hidden = false;
    if (state.settings.updateCheck !== false && state.runUpdateCheck) state.runUpdateCheck(false).catch(() => {}); $('current-name').textContent = ''; }
    }
    renderProfiles(); renderSuspended(); updateToolbar();
  }
  function closeProfile(id, silent) {
    destroyRunning(id);
    state.suspended.delete(id);
    if (state.activeId === id) {
      const next = state.running.keys().next();
      if (!next.done) activate(next.value);
      else { state.activeId = null; $('stage-empty').hidden = false;
    if (state.settings.updateCheck !== false && state.runUpdateCheck) state.runUpdateCheck(false).catch(() => {}); $('current-name').textContent = ''; }
    }
    if (!silent) { renderProfiles(); renderSuspended(); updateToolbar(); }
  }
  function destroyRunning(id) {
    const rec = state.running.get(id);
    if (!rec) return;
    rec.container.remove();
    state.running.delete(id);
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
        (snap ? '<img src="' + snap + '" alt="">' : '<img alt="">') +
        '<div class="s-name">' + esc(p.name) + '</div>' +
        '<div class="p-actions"><button class="btn btn-primary btn-sm" data-act="resume">' + t('resume') + '</button>' +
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
      profileId, deviceId: deviceId || state.settings.defaultDevice,
      landscape: !!landscape, el: paneEl, webview,
      frame: paneEl.querySelector('.device-frame'),
      screen: paneEl.querySelector('.device-screen'),
      scaleBox: paneEl.querySelector('.pane-scale')
    };
    rec.panes.push(pane);

    const select = paneEl.querySelector('.pane-device');
    fillDeviceSelect(select, pane.deviceId);
    select.addEventListener('change', () => { pane.deviceId = select.value; layoutPane(pane); layoutPanes(); });
    paneEl.querySelector('.pane-rotate').addEventListener('click', () => {
      pane.landscape = !pane.landscape; layoutPane(pane); layoutPanes();
    });
    paneEl.querySelector('.pane-shot').addEventListener('click', () => screenshotPane(pane));
    paneEl.querySelector('.pane-remove').addEventListener('click', () => {
      if (rec.panes.length <= 1) return;
      rec.panes = rec.panes.filter((x) => x !== pane);
      paneEl.remove(); layoutPanes();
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
    if (!pane.geo || !pane.webview.executeJavaScript) return;
    const s = pane.geo.safe;
    const css = ':root{--stardock-safe-top:' + s.top + 'px;--stardock-safe-bottom:' + s.bottom +
      'px;--stardock-safe-left:' + s.left + 'px;--stardock-safe-right:' + s.right + 'px;}';
    pane.webview.executeJavaScript(
      '(function(){var id="stardock-safe-vars";var el=document.getElementById(id);' +
      'if(!el){el=document.createElement("style");el.id=id;(document.head||document.documentElement).appendChild(el);}' +
      'el.textContent=' + JSON.stringify(css) + ';})()'
    ).catch(() => {});
  }

  /** 适应窗口：所有窗格统一缩放；或按 zoom-select 固定比例 */
  function layoutPanes() {
    const rec = state.running.get(state.activeId);
    if (!rec) return;
    const wrap = $('stage-wrap');
    const availW = Math.max(200, wrap.clientWidth - 52);
    const availH = Math.max(200, wrap.clientHeight - 90);
    const totalW = rec.panes.reduce((sum, pane) => sum + pane.geo.width + pane.bezel * 2, 0) +
      28 * Math.max(0, rec.panes.length - 1);
    const maxH = Math.max.apply(null, rec.panes.map((pane) => pane.geo.height + pane.bezel * 2));
    const zoomVal = $('zoom-select').value;
    const scale = zoomVal === 'fit'
      ? Math.min(1, availW / totalW, availH / maxH)
      : parseFloat(zoomVal);
    rec.panes.forEach((pane) => {
      const w = pane.geo.width + pane.bezel * 2;
      const h = pane.geo.height + pane.bezel * 2;
      pane.scaleBox.style.width = Math.round(w * scale) + 'px';
      pane.scaleBox.style.height = Math.round(h * scale) + 'px';
      pane.frame.style.transform = 'scale(' + scale + ')';
      pane.frame.style.transformOrigin = 'top left';
    });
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
    } catch (err) { fail(err); }
  }

  /* ---------------- webview 事件：控制台 / LAN 桥 ---------------- */
  function wireWebview(pane) {
    const wv = pane.webview;
    wv.addEventListener('console-message', (e) => {
      const level = e.level === 3 ? 'error' : e.level === 2 ? 'warning' : 'log';
      logConsole(level, e.message, (e.sourceId || '').split('/').pop() + ':' + (e.line || ''));
    });
    wv.addEventListener('dom-ready', () => {
      injectSafeVars(pane);
      pushLanToWebview(wv);
      updateToolbar();
    });
    wv.addEventListener('did-navigate', updateToolbar);
    wv.addEventListener('did-navigate-in-page', updateToolbar);
    wv.addEventListener('ipc-message', async (e) => {
      if (e.channel === 'stardock-lan-send') {
        const { data, to } = e.args[0] || {};
        try { await api.invoke('lan:send', { data, to: to || null }); }
        catch (err) { sendLanDetail(wv, { kind: 'error', reason: String(err.message || err) }); }
      } else if (e.channel === 'stardock-lan-ready') {
        pushLanToWebview(wv);
      }
    });
  }
  function sendLanDetail(wv, detail) {
    try { wv.send('stardock-lan', detail); } catch (e) {}
  }
  function pushLanToWebview(wv) {
    sendLanDetail(wv, { kind: 'state', state: state.lan.state });
    sendLanDetail(wv, { kind: 'peers', peers: state.lan.peers });
  }
  function broadcastLanDetail(detail) {
    for (const rec of state.running.values()) {
      rec.panes.forEach((pane) => sendLanDetail(pane.webview, detail));
    }
  }

  /* ---------------- 控制台面板 ---------------- */
  function logConsole(level, message, source) {
    const log = $('console-log');
    const line = document.createElement('div');
    line.className = 'log-line lvl-' + level;
    const time = new Date().toLocaleTimeString(state.lang === 'en' ? 'en-US' : 'zh-CN', { hour12: false });
    line.innerHTML = '<span class="log-src">[' + time + ' ' + level + ']</span> ' + esc(message) +
      (source ? ' <span class="log-src">' + esc(source) + '</span>' : '');
    log.appendChild(line);
    while (log.children.length > 500) log.firstChild.remove();
    log.scrollTop = log.scrollHeight;
  }

  /* ---------------- LAN UI ---------------- */
  function renderLan() {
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
      (peer.id === lan.state.selfId ? ' · ' + t('lanSelfTag') : '') + '</li>').join('');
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
      return '<div class="lan-room glass-soft"><div><div>' + esc(room.room || room.name || room.host || ('Room ' + (i + 1))) +
      (upgrade ? ' · ' + esc(t('lanNeedsUpgrade')) : '') + '</div>' +
      '<div class="r-meta">' + esc(room.host || '') + (room.port ? ' :' + room.port : '') + '</div></div>' +
      '<input class="input input-code" maxlength="4" inputmode="numeric" placeholder="0000" data-room-code="' + i + '"' + (upgrade ? ' disabled' : '') + '>' +
      '<button class="btn btn-primary btn-sm" data-room-join="' + i + '"' + (upgrade ? ' disabled' : '') + '>' +
      esc(upgrade ? t('lanNeedsUpgrade') : t('lanJoin')) + '</button></div>';
    }).join('');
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
    return t('lanBadCode');
  }
  async function lanJoin(payload) {
    try {
      state.lan = await api.invoke('lan:join', payload);
      renderLan();
      if (!state.lan.state.connected) toast(t('lanBadCode'));
    } catch (err) { toast(lanErrorText(err)); }
  }

  /* ---------------- 导入 ---------------- */
  async function importViaDialog(kind) {
    try {
      const created = await api.invoke('profiles:import-dialog', kind);
      if (created) { await refreshProfiles(); toast(t('imported') + '：' + created.name); openProfile(created.id); }
    } catch (err) { fail(err); }
  }

  /* ---------------- 事件绑定 ---------------- */
  function bind() {
    $('btn-import-html').addEventListener('click', () => importViaDialog('html'));
    $('btn-import-zip').addEventListener('click', () => importViaDialog('zip'));
    $('btn-import-folder').addEventListener('click', () => importViaDialog('folder'));
    $('btn-paste').addEventListener('click', () => { $('paste-modal').hidden = false; });
    $('btn-paste-cancel').addEventListener('click', () => { $('paste-modal').hidden = true; });
    $('btn-paste-ok').addEventListener('click', async () => {
      try {
        const created = await api.invoke('profiles:import-code', {
          name: $('paste-name').value.trim(), code: $('paste-code').value
        });
        $('paste-modal').hidden = true;
        $('paste-code').value = ''; $('paste-name').value = '';
        await refreshProfiles(); toast(t('imported') + '：' + created.name); openProfile(created.id);
      } catch (err) { fail(err); }
    });

    $('btn-back').addEventListener('click', () => { const p = activePane(); if (p && p.webview.canGoBack()) p.webview.goBack(); });
    $('btn-forward').addEventListener('click', () => { const p = activePane(); if (p && p.webview.canGoForward()) p.webview.goForward(); });
    $('btn-reload').addEventListener('click', () => { if (state.activeId) reloadProfile(state.activeId); });
    $('device-select').addEventListener('change', (e) => {
      const pane = activePane();
      if (!pane) return;
      pane.deviceId = e.target.value;
      pane.el.querySelector('.pane-device').value = pane.deviceId;
      layoutPane(pane); layoutPanes();
    });
    $('btn-rotate').addEventListener('click', () => {
      const pane = activePane();
      if (!pane) return;
      pane.landscape = !pane.landscape; layoutPane(pane); layoutPanes();
    });
    $('btn-add-pane').addEventListener('click', () => {
      if (!state.activeId) return;
      const rec = state.running.get(state.activeId);
      const used = rec.panes.map((p) => p.deviceId);
      const next = S.DEVICES.find((d) => !used.includes(d.id)) || S.DEVICES[0];
      addPane(state.activeId, next.id, false);
    });
    ['opt-cutout', 'opt-statusbar', 'opt-safearea'].forEach((id) =>
      $(id).addEventListener('change', () => {
        for (const rec of state.running.values()) rec.panes.forEach(renderOverlays);
      }));
    $('zoom-select').addEventListener('change', layoutPanes);
    $('btn-screenshot').addEventListener('click', () => { const p = activePane(); if (p) screenshotPane(p); });
    $('btn-devtools').addEventListener('click', () => { const p = activePane(); if (p) p.webview.openDevTools(); });
    $('btn-console').addEventListener('click', () => {
      const panel = $('console-panel');
      panel.hidden = !panel.hidden;
      if (!panel.hidden && !$('console-log').children.length) logConsole('log', t('consoleEmpty'), '');
      layoutPanes();
    });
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
      $('set-autoreload').checked = !!state.settings.autoReload;
      $('set-update-check').checked = state.settings.updateCheck !== false;
      $('about-line').textContent = t('about') + ' · ' + t('version') + ' ' + state.info.version;
      $('settings-modal').hidden = false;
    });
    const saveSettings = async () => {
      state.settings = await api.invoke('settings:set', {
        language: $('set-language').value,
        theme: $('set-theme').value,
        defaultDevice: $('set-device').value,
        deviceName: $('set-device-name').value.trim() || state.settings.deviceName,
        autoReload: $('set-autoreload').checked,
        updateCheck: $('set-update-check').checked
      });
      state.lang = S.resolveLang(state.settings.language, state.info.systemLocale);
      applyTheme(); applyI18n();
    };
    ['set-language', 'set-theme', 'set-device', 'set-autoreload', 'set-update-check'].forEach((id) =>
      $(id).addEventListener('change', saveSettings));
    $('set-device-name').addEventListener('change', saveSettings);
    $('btn-settings-close').addEventListener('click', () => { $('settings-modal').hidden = true; });
    document.querySelectorAll('[data-github]').forEach((el) =>
      el.addEventListener('click', () => api.invoke('shell:open-github', el.dataset.github)));
    let pendingUpdate = null;
    async function runUpdateCheck(manual) {
      if (manual) $('update-status').textContent = t('checkingUpdate');
      const r = await api.invoke('update:check');
      if (r.error) { if (manual) $('update-status').textContent = t('updateCheckFailed'); return; }
      if (r.hasUpdate) {
        pendingUpdate = r;
        const msg = t('updateAvailable') + '：' + r.latest + '（' + t('version') + ' ' + r.current + '）';
        if (manual) $('update-status').textContent = msg;
        if (r.latest !== state.settings.dismissedUpdateVersion) {
          $('update-banner-text').textContent = msg;
          $('update-banner').hidden = false;
        }
      } else if (manual) {
        $('update-status').textContent = t('upToDate') + '（' + r.current + '）';
      }
    }
    $('btn-check-update').addEventListener('click', () => runUpdateCheck(true));
    $('btn-update-download').addEventListener('click', () => {
      if (pendingUpdate) api.invoke('shell:open-url', pendingUpdate.url);
      $('update-banner').hidden = true;
    });
    $('btn-update-dismiss').addEventListener('click', async () => {
      if (pendingUpdate) {
        state.settings = await api.invoke('settings:set', { dismissedUpdateVersion: pendingUpdate.latest });
      }
      $('update-banner').hidden = true;
    });
    state.runUpdateCheck = runUpdateCheck;

    /* LAN */
    $('btn-lan').addEventListener('click', async () => {
      $('lan-room-name').value = state.settings.deviceName + (state.lang === 'en' ? "'s StarDock" : ' 的星坞');
      $('lan-modal').hidden = false;
      state.lan = await api.invoke('lan:snapshot');
      renderLan();
      if (state.lan.available && !state.lan.state.connected) discoverRooms();
    });
    $('btn-lan-close').addEventListener('click', () => { $('lan-modal').hidden = true; });
    $('btn-lan-host').addEventListener('click', async () => {
      try {
        state.lan = await api.invoke('lan:host', { roomName: $('lan-room-name').value.trim() });
        renderLan();
      } catch (err) { fail(err); }
    });
    $('btn-lan-rescan').addEventListener('click', discoverRooms);
    $('btn-lan-manual-join').addEventListener('click', async () => {
      const parsed = S.parseHostPort($('lan-manual-addr').value);
      if (!parsed) { toast(t('lanManualHint')); return; }
      await lanJoin({ host: parsed.host, port: parsed.port, code: $('lan-manual-code').value.trim() });
    });
    $('btn-lan-leave').addEventListener('click', async () => {
      state.lan = await api.invoke('lan:leave');
      renderLan();
    });

    /* 拖放导入 */
    let dragDepth = 0;
    window.addEventListener('dragenter', (e) => { e.preventDefault(); dragDepth++; $('drop-overlay').hidden = false; });
    window.addEventListener('dragleave', (e) => { e.preventDefault(); if (--dragDepth <= 0) { dragDepth = 0; $('drop-overlay').hidden = true; } });
    window.addEventListener('dragover', (e) => e.preventDefault());
    window.addEventListener('drop', async (e) => {
      e.preventDefault(); dragDepth = 0; $('drop-overlay').hidden = true;
      for (const file of e.dataTransfer.files) {
        const filePath = api.pathForFile(file);
        if (!filePath) continue;
        try {
          if (window.StarDockSkill && window.StarDockSkill.isSkillFileName(filePath)) {
            const pkg = await api.invoke('skill:import-path', filePath);
            if (pkg) confirmSkillPackage(pkg);
            continue;
          }
          const created = await api.invoke('profiles:import-path', filePath);
          if (!created) continue; // 溯源确认里取消导入
          await refreshProfiles(); toast(t('imported') + '：' + created.name); openProfile(created.id);
        } catch (err) { fail(err); }
      }
    });

    window.addEventListener('resize', layoutPanes);

    /* 主进程事件 */
    api.on('quick-imported', async (prof) => { await refreshProfiles(); if (prof && prof.id) openProfile(prof.id); });
    api.on('quick-join', async (j) => { if (j && j.host) await lanJoin({ host: j.host, port: Number(j.port)||0, code: j.code||'' }); });
    api.on('evt:files-changed', ({ profileId }) => {
      if (state.settings.autoReload && state.running.has(profileId)) {
        reloadProfile(profileId);
        if (profileId === state.activeId) toast(t('filesChanged'));
      }
    });
    api.on('evt:lan', ({ kind, payload, state: lanState, peers, code }) => {
      if (lanState) state.lan.state = lanState;
      if (peers) state.lan.peers = peers;
      if (code !== undefined) state.lan.code = code;
      if (kind === 'message') {
        const msg = payload || {};
        broadcastLanDetail({ kind: 'message', data: msg.data, from: msg.from, fromName: msg.fromName, to: msg.to });
      } else if (kind === 'peers') {
        broadcastLanDetail({ kind: 'peers', peers: state.lan.peers });
      } else if (kind === 'state') {
        broadcastLanDetail({ kind: 'state', state: state.lan.state });
        broadcastLanDetail({ kind: 'peers', peers: state.lan.peers });
      } else if (kind === 'sync') {
        const sync = payload || {};
        broadcastLanDetail({ kind: 'sync', syncKind: sync.kind, peer: sync.peer, peers: sync.peers, reason: sync.reason });
      } else if (kind === 'error') {
        const reason = (payload && (payload.reason || payload.message)) || String(payload || 'error');
        broadcastLanDetail({ kind: 'error', reason });
        toast(reason === 'reconnecting' ? t('lanReconnecting') : 'LAN: ' + reason);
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
      $('devpush-modal').hidden = false;
      try {
        const st = await api.invoke('devpush:state');
        if (st.projectPath) $('dp-project').textContent = st.projectPath;
        $('dp-hot').checked = !!st.hot;
        if (st.lastPhone) status(t('sendToPhone') + ' → ' + (st.lastPhone.name || st.lastPhone.host));
      } catch (e) {}
      discoverPhones();
    });
    $('btn-dp-close').addEventListener('click', () => { $('devpush-modal').hidden = true; });
    $('btn-dp-pick').addEventListener('click', async () => {
      try {
        const r = await api.invoke('devpush:pick');
        if (r) { $('dp-project').textContent = r.name + ' · ' + Math.round(r.size / 1024) + ' KB'; discoverPhones(); }
      } catch (e) { status(t('devPushFailed') + ': ' + e.message); }
    });
    async function sendTo(target) {
      status(t('devPushSending'));
      try { const r = await api.invoke('devpush:send', target || {}); status(t('devPushDone') + ' · ' + r.name); toast(t('devPushDone')); }
      catch (e) { status(t('devPushFailed') + ': ' + e.message); }
    }
    async function discoverPhones() {
      $('dp-phones').innerHTML = '';
      let phones = [];
      try { phones = await api.invoke('devpush:discover'); } catch (e) {}
      if (!phones.length) { $('dp-phones').innerHTML = '<p class="hint">' + t('devPushNoPhone') + '</p>'; return; }
      for (const ph of phones) {
        const b = document.createElement('button');
        b.className = 'btn btn-primary'; b.textContent = '📱 ' + ph.name + ' (' + ph.host + ')';
        b.addEventListener('click', () => sendTo({ host: ph.host, port: ph.port }));
        $('dp-phones').appendChild(b);
      }
    }
    $('btn-dp-discover').addEventListener('click', discoverPhones);
    $('btn-dp-manual-send').addEventListener('click', () => {
      const m = /^(.+):(\d+)$/.exec($('dp-manual').value.trim());
      if (m) sendTo({ host: m[1], port: Number(m[2]) }); else status('IP:端口');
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
  const SK = window.StarDockSkill;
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
              await api.invoke('skill:open-repo', sk.id);
            }
          } catch (err) { fail(err); }
        });
      });
    });
  }
  function openSkillCenter(highlightId, confirm) {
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
    $('skill-modal').hidden = false;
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
  function confirmSkillPackage(pkg) {
    const m = pkg.manifest;
    const meta = [m.name, m.version ? 'v' + m.version : '',
      SK.platformLabel(m.platform, state.lang)].filter(Boolean).join(' · ');
    if (confirm(t('skillConfirmTitle') + '\n' + meta + '\n' + t('skillConfirmBody'))) {
      showImportedSkill(pkg);
    }
  }
  function bindSkillCenter() {
    if (!SK) return;
    $('btn-skill-center').addEventListener('click', () => {
      $('settings-modal').hidden = true;
      openSkillCenter('', false);
    });
    $('btn-skill-close').addEventListener('click', () => {
      $('skill-modal').hidden = true;
    });
    $('btn-skill-import').addEventListener('click', async () => {
      try {
        const pkg = await api.invoke('skill:import-dialog');
        if (pkg) confirmSkillPackage(pkg);
      } catch (err) { fail(err); }
    });
    $('btn-skill-copy-md').addEventListener('click', async () => {
      if (!skillImported) return;
      await api.invoke('skill:copy', skillImported.markdown);
      toast(t('skillCopied'));
    });
    $('btn-skill-share-md').addEventListener('click', async () => {
      if (!skillImported) return;
      const m = skillImported.manifest;
      await api.invoke('skill:copy',
        m.name + (m.version ? ' v' + m.version : '') + '\n\n' + skillImported.markdown);
      toast(t('skillShareCopied'));
    });
    if (api.on) {
      api.on('evt:skill-open', (ev) => openSkillCenter(ev && ev.id, true));
      api.on('evt:skill-package', (pkg) => { if (pkg) confirmSkillPackage(pkg); });
    }
  }

  /* ---------------- 冷启动：默认主界面，不自动打开配置 ---------------- */
  async function init() {
    state.info = await api.invoke('app:info');
    state.settings = await api.invoke('settings:get');
    state.lang = S.resolveLang(state.settings.language, state.info.systemLocale);
    fillDeviceSelect($('device-select'), state.settings.defaultDevice);
    applyTheme();
    bind();
    bindDevPush();
    bindSkillCenter();
    state.lan = await api.invoke('lan:snapshot');
    await refreshProfiles();
    applyI18n();
    $('stage-empty').hidden = false;
    try {
      const pending = await api.invoke('skill:pending');
      if (pending && pending.kind === 'open') openSkillCenter(pending.id, true);
      else if (pending && pending.kind === 'package') confirmSkillPackage(pending.pkg);
    } catch (e) {}
    if (state.settings.updateCheck !== false && state.runUpdateCheck) state.runUpdateCheck(false).catch(() => {});
  }
  init().catch(fail);
})();
