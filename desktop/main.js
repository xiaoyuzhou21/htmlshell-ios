// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 星坞 StarDock 电脑版 — Electron 主进程
 * 安全基线：contextIsolation 开、nodeIntegration 关、sandbox 开、
 * IPC 通道白名单 + 校验发送者为本应用主窗口。
 * 数据布局（userData 下）：
 *   profiles.json            配置注册表
 *   settings.json            设置 + deviceId
 *   profiles/<id>/site/      该配置的站点文件（独立目录）
 *   会话存储：session partition `persist:stardock-<id>`（独立存储）
 */
const { app, BrowserWindow, ipcMain, dialog, shell, session, nativeTheme, globalShortcut, clipboard } = require('electron');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { extractZip } = require('./zip.js');
const shared = require('./shared.js');
const updates = require('./updates.js');
const devpush = require('./devpush.js');
const provenance = require('./provenance.js');
const skillCenter = require('./skill.js');

/* LAN 模块由另一条线实现；不存在时优雅降级（UI 明确提示，不静默失败） */
let createLan = null;
try {
  const lanMod = require('./lan.js');
  createLan = typeof lanMod === 'function' ? lanMod : lanMod.createLan;
  if (typeof createLan !== 'function') createLan = null;
} catch (e) {
  createLan = null;
}

const APP_NAME = '星坞 StarDock';
let mainWindow = null;
let lan = null;
let lanState = { connected: false, role: 'none', state: 'idle', reconnecting: false, room: '', selfId: '', peerCount: 0 };
let lanPeers = [];
let lanCode = '';

/* ---------------- 持久化 ---------------- */
function dataDir() { return app.getPath('userData'); }
function profilesFile() { return path.join(dataDir(), 'profiles.json'); }
function settingsFile() { return path.join(dataDir(), 'settings.json'); }
function profileDir(id) { return path.join(dataDir(), 'profiles', id); }
function siteDir(id) { return path.join(profileDir(id), 'site'); }

function readJson(file, fallback) {
  try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch (e) { return fallback; }
}
function writeJson(file, value) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const tmp = file + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(value, null, 2));
  fs.renameSync(tmp, file);
}

let profiles = [];
let settings = {
  language: 'auto', theme: 'dark', autoReload: true,
  deviceName: '', defaultDevice: 'iphone-17-pro-max', deviceId: '',
  updateCheck: true, dismissedUpdateVersion: '', lastPhone: null, lastProjectPath: '', devPushHot: false
};

function loadState() {
  profiles = readJson(profilesFile(), []);
  if (!Array.isArray(profiles)) profiles = [];
  const saved = readJson(settingsFile(), {});
  settings = Object.assign({}, settings, saved);
  if (!settings.deviceId) settings.deviceId = crypto.randomUUID();
  if (!settings.deviceName) {
    try { settings.deviceName = require('os').hostname().replace(/\.local$/, ''); } catch (e) { settings.deviceName = 'StarDock'; }
  }
  saveSettings();
}
function saveProfiles() { writeJson(profilesFile(), profiles); }
function saveSettings() { writeJson(settingsFile(), settings); }
function findProfile(id) { return profiles.find((p) => p.id === id) || null; }
function publicProfile(p) {
  return {
    id: p.id, name: p.name, entry: p.entry, source: p.source,
    createdAt: p.createdAt, updatedAt: p.updatedAt,
    partition: 'persist:stardock-' + p.id,
    entryUrl: 'file://' + path.join(siteDir(p.id), ...p.entry.split('/')).split(path.sep).join('/')
  };
}

/* ---------------- 导入 ---------------- */
function listSiteFiles(dir, base, out) {
  out = out || [];
  base = base || dir;
  for (const name of fs.readdirSync(dir)) {
    if (name === '.DS_Store') continue;
    const full = path.join(dir, name);
    const st = fs.lstatSync(full);
    if (st.isSymbolicLink()) continue;
    if (st.isDirectory()) listSiteFiles(full, base, out);
    else out.push(path.relative(base, full).split(path.sep).join('/'));
  }
  return out;
}

function copyDirRecursive(src, dest) {
  fs.mkdirSync(dest, { recursive: true });
  for (const name of fs.readdirSync(src)) {
    if (name === '.DS_Store' || name === '.git' || name === 'node_modules') continue;
    const s = path.join(src, name);
    const d = path.join(dest, name);
    const st = fs.lstatSync(s);
    if (st.isSymbolicLink()) continue;
    if (st.isDirectory()) copyDirRecursive(s, d);
    else fs.copyFileSync(s, d);
  }
}

/** 把来源（html 文件 / zip / 文件夹 / 粘贴代码）落进某配置的 site 目录，返回入口。 */
function materializeSite(id, source) {
  const dest = siteDir(id);
  fs.rmSync(dest, { recursive: true, force: true });
  fs.mkdirSync(dest, { recursive: true });
  if (source.kind === 'html') {
    fs.copyFileSync(source.path, path.join(dest, 'index.html'));
    return 'index.html';
  }
  if (source.kind === 'code') {
    fs.writeFileSync(path.join(dest, 'index.html'), source.code, 'utf8');
    return 'index.html';
  }
  if (source.kind === 'zip') {
    const buf = fs.readFileSync(source.path);
    const { files } = extractZip(buf, dest);
    const entry = shared.pickEntryFile(files);
    if (!entry) throw new Error('ZIP 里没有找到 HTML 入口文件');
    return entry;
  }
  if (source.kind === 'folder') {
    copyDirRecursive(source.path, dest);
    const entry = shared.pickEntryFile(listSiteFiles(dest));
    if (!entry) throw new Error('文件夹里没有找到 HTML 入口文件');
    return entry;
  }
  throw new Error('未知导入来源：' + source.kind);
}

function createProfile(name, source) {
  const id = crypto.randomUUID().slice(0, 8) + '-' + Date.now().toString(36);
  const entry = materializeSite(id, source);
  const now = Date.now();
  const profile = {
    id, name: String(name || shared.t('zh', 'newProfileName')).slice(0, 80),
    entry, source: source.kind, createdAt: now, updatedAt: now
  };
  profiles.unshift(profile);
  saveProfiles();
  startWatch(profile);
  return publicProfile(profile);
}

function guessNameFromPath(p) {
  return path.basename(p).replace(/\.(html?|zip|stardock)$/i, '') || shared.t('zh', 'newProfileName');
}

/* ---------------- 文件变化监听（自动刷新） ---------------- */
const watchers = new Map(); // id -> {watcher, timer}
function startWatch(profile) {
  stopWatch(profile.id);
  const dir = siteDir(profile.id);
  if (!fs.existsSync(dir)) return;
  let watcher;
  try {
    watcher = fs.watch(dir, { recursive: true }, () => {
      const rec = watchers.get(profile.id);
      if (!rec) return;
      clearTimeout(rec.timer);
      rec.timer = setTimeout(() => {
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.webContents.send('evt:files-changed', { profileId: profile.id });
        }
      }, 250);
    });
  } catch (e) {
    return; // 平台不支持 recursive watch 时静默降级（手动刷新仍可用）
  }
  watcher.on('error', () => stopWatch(profile.id));
  watchers.set(profile.id, { watcher, timer: null });
}
function stopWatch(id) {
  const rec = watchers.get(id);
  if (rec) { clearTimeout(rec.timer); try { rec.watcher.close(); } catch (e) {} watchers.delete(id); }
}

/* ---------------- LAN ---------------- */
function lanAvailable() { return !!createLan; }
function ensureLan() {
  if (!createLan) return null;
  if (lan) return lan;
  lan = createLan({ deviceName: settings.deviceName, deviceId: settings.deviceId, appVersion: app.getVersion(), platform: 'desktop' });
  const forward = (kind) => (payload) => {
    if (kind === 'peers') lanPeers = Array.isArray(payload) ? payload : (payload && payload.peers) || [];
    if (kind === 'state') {
      lanState = normalizeLanState(payload);
      if (!lanState.connected) { lanPeers = []; lanCode = ''; }
    }
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('evt:lan', { kind, payload, state: lanState, peers: lanPeers, code: lanCode });
    }
  };
  if (lan && typeof lan.on === 'function') {
    lan.on('message', forward('message'));
    lan.on('peers', forward('peers'));
    lan.on('state', forward('state'));
    lan.on('error', forward('error'));
    lan.on('sync', forward('sync'));
  }
  syncLanSnapshot();
  return lan;
}
function normalizeLanState(s) {
  s = s || {};
  return {
    connected: !!s.connected,
    role: s.role || (s.connected ? 'peer' : 'none'),
    state: s.state || (s.reconnecting ? 'reconnecting' : s.connected ? (s.role === 'host' ? 'hosting' : 'connected') : 'idle'),
    reconnecting: !!s.reconnecting,
    room: s.room || '',
    selfId: s.selfId || settings.deviceId,
    peerCount: typeof s.peerCount === 'number' ? s.peerCount : lanPeers.length
  };
}
function syncLanSnapshot() {
  if (!lan) return;
  try { if (typeof lan.peers === 'function') lanPeers = lan.peers() || []; } catch (e) {}
  try { if (typeof lan.state === 'function') lanState = normalizeLanState(lan.state()); } catch (e) {}
}
function lanSnapshot() {
  syncLanSnapshot();
  return { available: lanAvailable(), state: lanState, peers: lanPeers, code: lanCode };
}

/* ---------------- 窗口 ---------------- */
function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1440, height: 920, minWidth: 980, minHeight: 640,
    title: APP_NAME,
    backgroundColor: '#0A0F24',
    icon: path.join(__dirname, 'assets', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webviewTag: true
    }
  });
  mainWindow.loadFile(path.join(__dirname, 'renderer', 'index.html'));
  mainWindow.on('closed', () => { mainWindow = null; });

  /* guest webview 安全：禁 node、注入 LAN preload、外链走系统浏览器 */
  mainWindow.webContents.on('will-attach-webview', (event, webPreferences, params) => {
    delete webPreferences.preload;
    webPreferences.nodeIntegration = false;
    webPreferences.contextIsolation = true;
    webPreferences.sandbox = true;
    webPreferences.preload = path.join(__dirname, 'guest-preload.js');
    if (!/^persist:stardock-/.test(params.partition || '')) {
      event.preventDefault();
    }
  });
}

app.on('web-contents-created', (event, contents) => {
  if (contents.getType() === 'webview') {
    contents.setWindowOpenHandler(({ url }) => {
      if (/^https?:\/\//i.test(url)) shell.openExternal(url);
      else if (/^file:\/\//i.test(url)) contents.loadURL(url);
      return { action: 'deny' };
    });
    contents.on('will-navigate', (e, url) => {
      if (!/^(file|https?|about|data|blob):/i.test(url)) e.preventDefault();
    });
  }
});

/* ---------------- DevPush 一条龙 ---------------- */
let dpProjectPath = '', dpQr = null, dpHotWatcher = null, dpHotTimer = null;
function dpEmit(payload) {
  if (mainWindow && !mainWindow.isDestroyed()) mainWindow.webContents.send('evt:devpush', payload);
}
async function dpSendTo(target, hot) {
  if (!dpProjectPath) throw new Error('先选择项目');
  const pkg = devpush.packProject(dpProjectPath, { author: settings.deviceName, sharedBy: settings.deviceName });
  dpEmit({ kind: 'sending', name: pkg.name, target });
  const result = await devpush.pushToPhone(target, pkg, {
    sender: settings.deviceName, hot: !!hot,
    onProgress: (sent, total) => dpEmit({ kind: 'progress', sent, total })
  });
  settings.lastPhone = target; settings.lastProjectPath = dpProjectPath; saveSettings();
  dpEmit({ kind: 'done', name: pkg.name });
  return { ok: true, name: pkg.name, result };
}
function dpSetHot(enabled) {
  settings.devPushHot = !!enabled; saveSettings();
  if (dpHotWatcher) { try { dpHotWatcher.close(); } catch (e) {} dpHotWatcher = null; }
  if (!enabled || !dpProjectPath || !settings.lastPhone) return false;
  try {
    dpHotWatcher = fs.watch(dpProjectPath, { recursive: true }, () => {
      clearTimeout(dpHotTimer);
      dpHotTimer = setTimeout(() => {
        dpSendTo(settings.lastPhone, true).catch((e) => dpEmit({ kind: 'error', error: String(e.message || e) }));
      }, 600);
    });
  } catch (e) { return false; }
  return true;
}


/* ---------------- IPC 白名单 ---------------- */
const handlers = {
  'app:info': () => ({
    version: app.getVersion(),
    platform: process.platform,
    systemLocale: app.getLocale(),
    systemDark: nativeTheme.shouldUseDarkColors,
    guestPreloadUrl: 'file://' + path.join(__dirname, 'guest-preload.js').split(path.sep).join('/'),
    lanAvailable: lanAvailable()
  }),
  'settings:get': () => Object.assign({}, settings),
  'settings:set': (patch) => {
    const allowed = ['language', 'theme', 'autoReload', 'deviceName', 'defaultDevice', 'updateCheck', 'dismissedUpdateVersion'];
    for (const k of allowed) if (k in (patch || {})) settings[k] = patch[k];
    saveSettings();
    return Object.assign({}, settings);
  },
  'update:check': async () => {
    try { return await updates.checkForUpdate(app.getVersion()); }
    catch (e) { return { current: app.getVersion(), latest: null, hasUpdate: false, error: String(e && e.message || e), url: updates.LINKS.releases }; }
  },
  'shell:open-github': (key) => {
    const url = updates.LINKS[String(key || '')];
    if (url) shell.openExternal(url);
    return !!url;
  },
  'shell:open-url': (url) => {
    const u = String(url || '');
    if (/^https:\/\/github\.com\/xiaoyuzhou21\/htmlshell-ios(\/|$)/.test(u)) { shell.openExternal(u); return true; }
    return false;
  },
  'profiles:list': () => profiles.map(publicProfile),
  'profiles:import-dialog': async (kind) => {
    const filters = kind === 'zip'
      ? [{ name: 'ZIP', extensions: ['zip'] }]
      : [{ name: 'HTML', extensions: ['html', 'htm'] }];
    const opts = kind === 'folder'
      ? { properties: ['openDirectory'] }
      : { properties: ['openFile'], filters };
    const res = await dialog.showOpenDialog(mainWindow, opts);
    if (res.canceled || !res.filePaths.length) return null;
    const p = res.filePaths[0];
    return createProfile(guessNameFromPath(p), { kind, path: p });
  },
  'profiles:import-path': async (arg) => {
    // arg: 路径字符串（渲染层拖放），或 {path, confirmed}（主进程已确认过）
    const filePath = typeof arg === 'string' ? arg : arg && arg.path;
    const confirmed = !!(arg && typeof arg === 'object' && arg.confirmed);
    if (typeof filePath !== 'string' || !fs.existsSync(filePath)) throw new Error('文件不存在');
    const st = fs.statSync(filePath);
    if (st.isDirectory()) return createProfile(guessNameFromPath(filePath), { kind: 'folder', path: filePath });
    if (/\.(zip|stardock)$/i.test(filePath)) {
      // 带溯源信息的包导入前确认并显示来源；哈希不一致警告；
      // 旧包（来源未知）照常导入，不额外拦截。取消返回 null。
      if (!confirmed) {
        const info = inspectImportProvenance(filePath);
        if (info && info.provenance && !(await confirmPackageImport(filePath, info))) return null;
      }
      return createProfile(guessNameFromPath(filePath), { kind: 'zip', path: filePath });
    }
    if (/\.html?$/i.test(filePath)) return createProfile(guessNameFromPath(filePath), { kind: 'html', path: filePath });
    throw new Error('只支持 HTML / ZIP / .stardock 文件或文件夹');
  },
  'profiles:import-code': ({ name, code }) => {
    if (!code || !String(code).trim()) throw new Error('代码为空');
    return createProfile(name || shared.t('zh', 'newProfileName'), { kind: 'code', code: String(code) });
  },
  'profiles:update-site': async (id) => {
    const profile = findProfile(id);
    if (!profile) throw new Error('配置不存在');
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: ['openFile'],
      filters: [{ name: 'HTML / ZIP', extensions: ['html', 'htm', 'zip'] }]
    });
    if (res.canceled || !res.filePaths.length) return null;
    const p = res.filePaths[0];
    const kind = /\.zip$/i.test(p) ? 'zip' : 'html';
    stopWatch(id);
    profile.entry = materializeSite(id, { kind, path: p });
    profile.source = kind;
    profile.updatedAt = Date.now();
    saveProfiles();
    startWatch(profile);
    return publicProfile(profile);
  },
  'profiles:rename': ({ id, name }) => {
    const profile = findProfile(id);
    if (!profile) throw new Error('配置不存在');
    profile.name = String(name || '').trim().slice(0, 80) || profile.name;
    profile.updatedAt = Date.now();
    saveProfiles();
    return publicProfile(profile);
  },
  'profiles:delete': async (id) => {
    const profile = findProfile(id);
    if (!profile) return false;
    stopWatch(id);
    profiles = profiles.filter((p) => p.id !== id);
    saveProfiles();
    try { await session.fromPartition('persist:stardock-' + id).clearStorageData(); } catch (e) {}
    fs.rmSync(profileDir(id), { recursive: true, force: true });
    return true;
  },
  'profiles:clear-data': async (id) => {
    const ses = session.fromPartition('persist:stardock-' + id);
    await ses.clearStorageData();
    await ses.clearCache();
    return true;
  },
  'profiles:open-folder': (id) => shell.openPath(siteDir(id)).then(() => true),
  'screenshot:save': async ({ dataUrl, suggestedName }) => {
    const m = /^data:image\/png;base64,(.+)$/.exec(dataUrl || '');
    if (!m) throw new Error('截图数据无效');
    const res = await dialog.showSaveDialog(mainWindow, {
      defaultPath: (suggestedName || 'stardock-screenshot') + '.png',
      filters: [{ name: 'PNG', extensions: ['png'] }]
    });
    if (res.canceled || !res.filePath) return null;
    fs.writeFileSync(res.filePath, Buffer.from(m[1], 'base64'));
    return res.filePath;
  },
  /* ---- LAN ---- */
  'lan:snapshot': () => lanSnapshot(),
  'lan:host': async ({ roomName }) => {
    const inst = ensureLan();
    if (!inst) return lanSnapshot();
    const result = await inst.host(String(roomName || settings.deviceName + ' 的星坞'));
    if (result && result.code) lanCode = String(result.code);
    else if (result && result.pairingCode) lanCode = String(result.pairingCode);
    syncLanSnapshot();
    return lanSnapshot();
  },
  'lan:discover': async () => {
    const inst = ensureLan();
    if (!inst) return [];
    const rooms = await inst.discover();
    return Array.isArray(rooms) ? rooms : [];
  },
  'lan:join': async ({ room, host, port, code }) => {
    const inst = ensureLan();
    if (!inst) return lanSnapshot();
    // 发现列表传 room 对象、手动加入传 host/port，统一解析（此前 room 对象未拆导致加入失败）
    const targetHost = host || (room && (room.address || room.host));
    const targetPort = port || (room && room.port);
    if (room && room.needsUpgrade) {
      const err = new Error('join rejected: bad_version');
      err.reason = 'bad_version';
      throw err;
    }
    await inst.join({ host: targetHost, port: targetPort, code: String(code || '') });
    syncLanSnapshot();
    return lanSnapshot();
  },
  'lan:leave': async () => {
    if (lan && typeof lan.leave === 'function') await lan.leave();
    lanState = { connected: false, role: 'none', state: 'idle', reconnecting: false, room: '', selfId: settings.deviceId, peerCount: 0 };
    lanPeers = []; lanCode = '';
    return lanSnapshot();
  },
  'lan:send': ({ data, to }) => {
    const inst = ensureLan();
    if (!inst) return false;
    if (typeof inst.send === 'function') return inst.send(data, to || undefined);
    if (typeof inst.broadcast === 'function') return inst.broadcast(data);
    return false;
  },
  /* ---- Skill 中心 ---- */
  'skill:copy': (text) => {
    const t = String(text || '');
    if (!t || t.length > 600 * 1024) throw new Error('复制内容为空或过长');
    clipboard.writeText(t);
    return true;
  },
  'skill:open-repo': (id) => {
    const sk = skillCenter.builtinById(String(id || ''));
    if (!sk) return false;
    shell.openExternal(skillCenter.repoSkillUrl(sk.id));
    return true;
  },
  'skill:import-dialog': async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: ['openFile'],
      filters: [{ name: 'StarDock Skill', extensions: ['stardock-skill'] }]
    });
    if (res.canceled || !res.filePaths.length) return null;
    return skillCenter.parseSkillPackageBuffer(
      fs.readFileSync(res.filePaths[0]));
  },
  'skill:import-path': (filePath) => {
    if (typeof filePath !== 'string' ||
        !skillCenter.isSkillFileName(filePath) ||
        !fs.existsSync(filePath)) throw new Error('不是 .stardock-skill 文件');
    return skillCenter.parseSkillPackageBuffer(fs.readFileSync(filePath));
  },
  'skill:pending': () => {
    const pending = pendingSkillEvent;
    pendingSkillEvent = null;
    return pending;
  },
  /* ---- DevPush 一条龙 ---- */
  'devpush:state': () => ({ projectPath: dpProjectPath || settings.lastProjectPath || '',
    lastPhone: settings.lastPhone, hot: !!settings.devPushHot }),
  'devpush:pick': async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: ['openFile', 'openDirectory'],
      filters: [{ name: 'HTML / ZIP / StarDock', extensions: ['html', 'htm', 'zip', 'stardock'] }]
    });
    if (res.canceled || !res.filePaths.length) return null;
    dpProjectPath = res.filePaths[0];
    settings.lastProjectPath = dpProjectPath; saveSettings();
    const pkg = devpush.packProject(dpProjectPath, { author: settings.deviceName, sharedBy: settings.deviceName });
    if (settings.devPushHot) dpSetHot(true);
    return { path: dpProjectPath, name: pkg.name, size: pkg.buffer.length, manifest: pkg.manifest };
  },
  'devpush:discover': async () => devpush.discoverPhones(2500),
  'devpush:send': async ({ host, port, path: projectPath }) => {
    if (projectPath) dpProjectPath = String(projectPath);
    if (!dpProjectPath && settings.lastProjectPath) dpProjectPath = settings.lastProjectPath;
    const target = host ? { host: String(host), port: Number(port) } : settings.lastPhone;
    if (!target || !target.host || !target.port) throw new Error('先搜索或手动输入手机 IP:端口');
    return dpSendTo(target, false);
  },
  'devpush:qr': async () => {
    if (!dpProjectPath && settings.lastProjectPath) dpProjectPath = settings.lastProjectPath;
    if (!dpProjectPath) throw new Error('先选择项目');
    if (dpQr) dpQr.close();
    const pkg = devpush.packProject(dpProjectPath, { author: settings.deviceName, sharedBy: settings.deviceName });
    dpQr = await devpush.serveOnce(pkg, 600000);
    return { qrSvg: devpush.qrSvg(dpQr.qrText, 5), expiresAt: dpQr.expiresAt, name: pkg.name };
  },
  'devpush:hot': ({ enabled }) => ({ hot: dpSetHot(enabled) })
};

function registerIpc() {
  for (const [channel, fn] of Object.entries(handlers)) {
    ipcMain.handle(channel, async (event, arg) => {
      if (!mainWindow || event.sender !== mainWindow.webContents) {
        throw new Error('IPC sender not allowed');
      }
      return fn(arg);
    });
  }
}


/* Skill 中心事件：窗口未就绪（冷启动深链/打开方式）时先排队，
 * 渲染层 init 后用 skill:pending 拉取。 */
let pendingSkillEvent = null;
function emitSkillEvent(channel, payload) {
  // Always queue as pending too: if the renderer has not finished
  // init (listener not yet bound) it pulls this via skill:pending;
  // after init nothing pulls again, so no replay within a session.
  pendingSkillEvent = channel === 'evt:skill-open'
    ? { kind: 'open', id: payload.id }
    : { kind: 'package', pkg: payload };
  if (mainWindow && !mainWindow.isDestroyed() &&
      !mainWindow.webContents.isLoading()) {
    mainWindow.webContents.send(channel, payload);
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.focus();
  }
}
function handleSkillFile(filePath) {
  try {
    const pkg = skillCenter.parseSkillPackageBuffer(
      fs.readFileSync(filePath));
    emitSkillEvent('evt:skill-package', pkg);
  } catch (e) {
    dialog.showErrorBox('Skill 包无法导入', String(e.message || e));
  }
}

/* 导入确认的溯源检视：只读包内 manifest，不导入、不执行包内代码。
 * 读不了/旧包都返回可展示的信息，照常走原导入流程。 */
function inspectImportProvenance(filePath){
  try{
    if(fs.statSync(filePath).size>256*1024*1024) return null;
    return provenance.inspectPackageBuffer(fs.readFileSync(filePath));
  }catch(e){ return null; }
}
async function confirmPackageImport(filePath, info){
  const r=await dialog.showMessageBox(mainWindow,{
    type:info.hashOk===false?'warning':'question',
    buttons:['导入并打开','取消'],defaultId:0,cancelId:1,
    message:'导入到星坞？',
    detail:String(filePath)+'\n\n'+provenance.formatProvenanceDetail(info)});
  return r.response===0;
}

/* 快捷导入：深链/打开方式/全局快捷键，导入前确认，不静默安装 */
async function confirmImportPath(filePath){
  if(!filePath||!fs.existsSync(filePath)) return;
  if(skillCenter.isSkillFileName(filePath)){ handleSkillFile(filePath); return; }
  let detail=String(filePath), type='question';
  if(/\.(zip|stardock)$/i.test(filePath)){
    const info=inspectImportProvenance(filePath);
    if(info){ detail+='\n\n'+provenance.formatProvenanceDetail(info); if(info.hashOk===false) type='warning'; }
  }
  const r=await dialog.showMessageBox(mainWindow,{type,buttons:['导入并打开','取消'],defaultId:0,cancelId:1,message:'导入到星坞？',detail});
  if(r.response!==0) return;
  try{ const prof=await handlers['profiles:import-path']({path:filePath,confirmed:true}); if(prof&&mainWindow) mainWindow.webContents.send('quick-imported',prof); }catch(e){ dialog.showErrorBox('导入失败',String(e.message||e)); }
}
async function handleDeepLink(raw){
  try{ const u=new URL(String(raw)); if(u.protocol!=='stardock:') return;
    const sk=skillCenter.parseSkillDeepLink(String(raw));
    if(sk){ emitSkillEvent('evt:skill-open',{id:sk.id}); return; }
    const text=u.searchParams.get('text')||u.searchParams.get('html');
    if(u.hostname==='import'&&text){ const r=await dialog.showMessageBox(mainWindow,{type:'question',buttons:['导入并打开','取消'],defaultId:0,cancelId:1,message:'导入深链中的 HTML？'}); if(r.response===0){ const prof=handlers['profiles:import-code']({name:u.searchParams.get('name')||'快捷导入',code:text}); if(mainWindow) mainWindow.webContents.send('quick-imported',prof);} return; }
    if(u.hostname==='join'&&mainWindow) mainWindow.webContents.send('quick-join',{host:u.searchParams.get('host')||'',port:u.searchParams.get('port')||'',code:u.searchParams.get('code')||'',room:u.searchParams.get('room')||''});
  }catch(e){}
}
function scanArgv(argv){ for(const a of argv||[]){ if(/^stardock:\/\//i.test(a)) handleDeepLink(a); else if(/\.(stardock-skill|stardock|zip|html?)$/i.test(a)&&fs.existsSync(a)) confirmImportPath(a); } }

/* ---------------- 生命周期 ---------------- */
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', (_e, argv) => { scanArgv(argv);
    if (mainWindow) { if (mainWindow.isMinimized()) mainWindow.restore(); mainWindow.focus(); }
  });
  app.on('open-file',(e,p)=>{e.preventDefault();confirmImportPath(p);});
  app.on('open-url',(e,u)=>{e.preventDefault();handleDeepLink(u);});
  if(process.defaultApp){ if(process.argv.length>=2) app.setAsDefaultProtocolClient('stardock',process.execPath,[path.resolve(process.argv[1])]); } else app.setAsDefaultProtocolClient('stardock');
  app.whenReady().then(() => {
    loadState();
    try{ globalShortcut.register('CommandOrControl+Shift+I', async()=>{ const t=clipboard.readText().trim(); if(!t) return; if(fs.existsSync(t)) return confirmImportPath(t); const r=await dialog.showMessageBox(mainWindow,{type:'question',buttons:['导入剪贴板 HTML','取消'],defaultId:0,cancelId:1,message:'导入剪贴板内容？'}); if(r.response===0){ const prof=handlers['profiles:import-code']({name:'剪贴板导入',code:t}); if(mainWindow) mainWindow.webContents.send('quick-imported',prof);} }); }catch(e){}
    scanArgv(process.argv.slice(1));
    registerIpc();
    createWindow();
    profiles.forEach(startWatch);
    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
    });
  });
  app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') app.quit();
  });
  app.on('will-quit',()=>{ try{globalShortcut.unregisterAll();}catch(e){} });
  app.on('before-quit', () => {
    for (const id of Array.from(watchers.keys())) stopWatch(id);
    if (lan && typeof lan.leave === 'function') { try { lan.leave(); } catch (e) {} }
  });
}
