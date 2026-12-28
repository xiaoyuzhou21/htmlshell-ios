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
const { app, BrowserWindow, ipcMain, dialog, shell, session, protocol, nativeTheme, globalShortcut, clipboard, safeStorage, powerSaveBlocker, Notification, Tray, Menu, powerMonitor, net, webContents } = require('electron');
const siteProtocol = require('./site-protocol.js');
/* 内核服务层/判定缓存：guards/perf 加载后初始化（见 perfCore 处），
 * 处理器只在 app ready 后触发，届时必已就绪；未就绪时回退现算。 */
let siteService = null;
let decisionCache = null;
let partitionCache = null;
const identity = require('./identity-core.js');
/* Virtual secure origin for imported sites (file:// breaks modules/
 * fetch/workers). sdock://p-<profileId>/... per partition session. */
// allowServiceWorkers: PWA-style sites precache JS/CSS via SW;
// without it registration silently fails on desktop only.
try { protocol.registerSchemesAsPrivileged([{ scheme: 'sdock', privileges: { standard: true, secure: true, supportFetchAPI: true, corsEnabled: true, stream: true, allowServiceWorkers: true } }]); } catch (e) {}
const sdockSessions = new Set();
function ensureSiteProtocol(partition) {
  if (!partition || sdockSessions.has(partition)) return;
  sdockSessions.add(partition);
  try {
    const ses = session.fromPartition(partition);
    /* 运行时权限闸门（每配置独立 partition）：按配置有效权限集放行，
     * 未声明内容只有 network+storage 基线，敏感能力默认拒绝；
     * 旧配置无权限字段同样按未声明默认集（guards.effectivePermissions）。
     * 闸门每次请求现读配置，更新站点换权限集后立即生效。 */
    const profileOfPartition = () =>
      findProfile(identity.profileIdOfPartition(partition));
    /* 身份绑定：请求方源必须恰为本配置 sdock 源（details.
     * requestingUrl/securityOrigin），远程页与跨源子框架借不到
     * 配置权限；身份成立后 tier 再下沉到此（once/session 须
     * 宿主确认，check handler 同步只认已批准）。 */
    ses.setPermissionRequestHandler((_wc, permission, callback, details) => {
      const profile = profileOfPartition();
      if (!guards.electronPermissionAllowed(profile, permission, details)) {
        callback(false);
        return;
      }
      const perms = electronPermToDeclared(permission, details);
      if (!perms.length) { callback(true); return; } // fullscreen 等基线
      (async () => {
        for (const perm of perms) {
          if (!(await ensureTierApproval(profile, perm))) return false;
        }
        return true;
      })().then((ok) => callback(!!ok)).catch(() => callback(false));
    });
    ses.setPermissionCheckHandler((_wc, permission, origin, details) => {
      const profile = profileOfPartition();
      const merged = Object.assign({}, details, {
        securityOrigin: (details && details.securityOrigin) || origin
      });
      if (!guards.electronPermissionAllowed(profile, permission, merged)) {
        return false;
      }
      const perms = electronPermToDeclared(permission, merged);
      if (!perms.length) return true;
      const approved = sessionApproved.get(profile.id) || new Set();
      return perms.every((perm) =>
        (decisionCache ? decisionCache.decide(profile, perm, approved)
          : guards.permCore.decide(profile, perm, approved)) === 'allow');
    });
    ses.on('will-download', (event, item, wc) => {
      const profile = profileOfPartition();
      const fromProfile = wc && identity.isProfileOriginUrl(
        wc.getURL(), profile && profile.id);
      if (!fromProfile ||
          !guards.profileAllowsPermission(profile, 'downloads')) {
        event.preventDefault();
      }
    });
    // network 未声明（含声明集不含 network 的包）：拦截该配置会话的
    // 全部 http/https/ws 请求（含子资源/fetch，比移动端导航级更严）。
    ses.webRequest.onBeforeRequest(
      { urls: ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*'] },
      (details, callback) => {
        const prof = profileOfPartition();
        const allowed = decisionCache
          ? decisionCache.networkAllowed(prof, details.url, prof && prof.userAllowlist)
          : guards.permCore.networkAllowed(
            prof, details.url, prof && prof.userAllowlist);
        if (!allowed && prof) {
          logAccess(prof, { type: 'network', result: 'deny',
            host: safeHost(details.url), detail: 'blocked' });
        }
        callback({ cancel: !allowed });
      });
    ses.protocol.handle('sdock', async (request) => {
      try {
        /* 协议相对 URL（//cdn.example.com/a.css）继承页面 scheme，
         * 在 sdock:// 页里解析成 sdock://cdn.example.com/...，
         * 旧版直接 403 静默无样式。带点主机永不是配置源
         * （p-<id>），302 到作者本意的 https；不服务本地文件。 */
        {
          const u0 = new URL(request.url);
          const host = u0.hostname.toLowerCase();
          const profileLike = host.startsWith('p-');
          const externalLike = host.includes('.') || host === 'localhost';
          if (!profileLike && externalLike &&
              (request.method === 'GET' || request.method === 'HEAD')) {
            const localDev = host === 'localhost' || host === '127.0.0.1';
            u0.protocol = localDev ? 'http:' : 'https:';
            // ACAO on the hop: CORS-mode requests (module/
            // fetch/SRI) check every redirect.
            return new Response(null, { status: 302, headers: {
              Location: u0.toString(),
              'Access-Control-Allow-Origin': '*',
              'Cache-Control': 'no-store'
            } });
          }
        }
        /* 跨配置隔离：本 session 只能读自己 partition 的配置源，
         * 知道他人 profileId 也读不到其站点文件。 */
        if (!identity.sdockRequestAllowed(partition, request.url)) {
          return new Response('forbidden', { status: 403 });
        }
        const u = new URL(request.url);
        const id = identity.parseSdockUrl(request.url).profileId;
        const prof = findProfile(id);
        if (!prof) return new Response('unknown profile', { status: 404 });
        const headers = { method: request.method, query: new URL(request.url).search }; request.headers.forEach((v, k) => { headers[k] = v; });
        if (u.pathname === '/__stardock__/backup.html') {
          // 完整备份采集/恢复专用空白页：同源但不运行站点代码
          return new Response('<!doctype html><title>StarDock backup</title>',
            { status: 200, headers: { 'content-type': 'text/html; charset=utf-8' } });
        }
        const r = siteService
          ? await siteService.serveAsync(siteDir(id), prof.entry, u.pathname, headers,
              { allowedOrigin: identity.profileOrigin(id) })
          : siteProtocol.serveSiteFile(siteDir(id), prof.entry, u.pathname, headers,
              { allowedOrigin: identity.profileOrigin(id) });
        // 204/304 must carry a null body: Response throws on a
        // body with a null-body status, which turned every
        // conditional revalidation into a 500 (repeat loads of
        // unchanged CSS/JS broke instead of using cache).
        const nullBody = r.status === 204 || r.status === 304;
        const body = nullBody ? null
          : r.body !== undefined ? r.body
          : fs.createReadStream(r.file, { start: r.start, end: r.end });
        return new Response(body, { status: r.status, headers: r.headers });
      } catch (e) { return new Response('500', { status: 500 }); }
    });
  } catch (e) { logCrash('siteProtocol', e); }
}
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const shared = require('./shared.js');
const guards = require('./guards.js');
const netCore = require('./net-core.js');
const cryptoPkg = require('./crypto-package.js');
const profileSnapshots = require('./profile-snapshots.js');
const fullBackup = require('./full-backup.js');
const bgSync = require('./background-sync.js');
const perfCore = require('./perf-core.js');
const permissionCache = require('./permission-cache.js');
const storageCore = require('./storage-core.js');
const workspaceCore = require('./workspace-core.js');
siteService = siteProtocol.createSiteService({});
decisionCache = permissionCache.createDecisionCache(guards.permCore, {});
partitionCache = storageCore.createPartitionCache({});
/* 性能档位启动开关：GPU 光栅化/光栅线程/磁盘缓存/堆上限只能在
 * app ready 前 appendSwitch。settings.json 在此只读窥视 perfMode
 * 一个枚举（限读 1MiB、解析失败回退均衡），不写盘、不替代
 * loadState 的完整净化与 degraded 保护；运行时改档的其余策略
 * 立即生效，这组开关重启后按新档生效（UI 明示）。 */
let bootPerfMode = perfCore.DEFAULT_MODE;
try {
  const setFile = path.join(app.getPath('userData'), 'settings.json');
  const st = fs.statSync(setFile);
  if (st.isFile() && st.size <= 1024 * 1024) {
    const raw = JSON.parse(fs.readFileSync(setFile, 'utf8'));
    bootPerfMode = perfCore.normalizeMode(raw && raw.perfMode);
  }
} catch (e) { /* 首次启动/文件损坏：均衡档启动，loadState 再正式处理 */ }
for (const [name, value] of perfCore.electronSwitches(bootPerfMode)) {
  try {
    if (value === null) app.commandLine.appendSwitch(name);
    else app.commandLine.appendSwitch(name, value);
  } catch (e) { /* 单个开关不被当前 Electron 接受不阻断启动 */ }
}
/* 非核心模块懒加载：启动只解析 shared/guards/crypto-package，
 * lan/devpush/skill/provenance/updates 首次用到才 require（冷启动
 * 少解析约 4000 行）；损坏时降级而不是主进程起不来（UI 经 IPC 报错明示）。 */
function lazyModule(loader, fallback) {
  let loaded = null;
  const ensure = () => {
    if (!loaded) {
      try { loaded = loader(); } catch (e) { loaded = fallback; }
    }
    return loaded;
  };
  return new Proxy({}, {
    get(_t, prop) { const m = ensure(); const v = m[prop]; return typeof v === 'function' ? v.bind(m) : v; },
    has(_t, prop) { return prop in ensure(); }
  });
}
const updates = lazyModule(() => require('./updates.js'), {
  LINKS: { repo: 'https://github.com/xiaoyuzhou21/htmlshell-ios',
    releases: 'https://github.com/xiaoyuzhou21/htmlshell-ios/releases',
    issues: 'https://github.com/xiaoyuzhou21/htmlshell-ios/issues',
    source: 'https://github.com/xiaoyuzhou21/htmlshell-ios/archive/refs/heads/main.zip',
    games: 'https://github.com/xiaoyuzhou21/stardock-games',
    install: 'https://xiaoyuzhou21.github.io/htmlshell-ios/',
    mirror: 'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/README.md' },
  checkForUpdate: async () => { throw new Error('更新模块不可用'); }
});
const devpush = lazyModule(() => require('./devpush.js'), (() => {
  const unavailable = () => { throw new Error('DevPush 模块不可用'); };
  return { packProject: unavailable, discoverPhones: async () => [],
    pushToPhone: async () => unavailable(), serveOnce: async () => unavailable(),
    qrSvg: unavailable, createPairTokenStore: null };
})());
const provenance = lazyModule(() => require('./provenance.js'), {
  SOURCE_DESKTOP: 'stardock-desktop',
  inspectPackageFile: () => ({ manifest: null, provenance: null, hashOk: null, legacy: true, error: '溯源模块不可用' }),
  formatProvenanceDetail: () => '来源：未知（溯源模块不可用）'
});
const skillCenter = lazyModule(() => require('./skill.js'), {
  builtinById: () => null,
  isSkillFileName: (f) => /\.stardock-skill$/i.test(String(f || '')),
  parseSkillDeepLink: () => null,
  parseSkillPackageBuffer: () => { throw new Error('Skill 模块不可用'); }
});

/* LAN 模块懒加载；不存在/损坏时优雅降级（UI 明确提示，不静默失败） */
let lanModuleLoaded = false;
let createLan = null;
let isPrivateLanAddress = null;
function loadLanModule() {
  if (lanModuleLoaded) return;
  lanModuleLoaded = true;
  try {
    const lanMod = require('./lan.js');
    createLan = typeof lanMod === 'function' ? lanMod : lanMod.createLan;
    if (typeof createLan !== 'function') createLan = null;
    if (typeof lanMod.isPrivateLanAddress === 'function') {
      isPrivateLanAddress = lanMod.isPrivateLanAddress;
    }
  } catch (e) {
    createLan = null;
  }
}

const APP_NAME = '星坞 StarDock';
let mainWindow = null;
let stateReady = false;
const pendingOpenActions = []; // whenReady/loadState 前的深链/打开文件先入队
const loadWarnings = [];
let crashHandling = false;

/* 主进程异常兜底：落盘日志留痕；uncaught 后有序退出（继续跑不安全），
 * unhandledRejection 只留痕不退出。日志轮转防无限增长。 */
function logCrash(kind, err) {
  try {
    const dir = path.join(app.getPath('userData'), 'logs');
    fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, 'crash.log');
    try {
      if (fs.statSync(file).size > 1024 * 1024) fs.renameSync(file, file + '.1');
    } catch (e) {}
    fs.appendFileSync(file,
      '[' + new Date().toISOString() + '] ' + kind + ': ' +
      String((err && err.stack) || err) + '\n');
  } catch (e) { /* 日志本身失败不能再抛 */ }
}
process.on('unhandledRejection', (err) => logCrash('unhandledRejection', err));
process.on('uncaughtException', (err) => {
  logCrash('uncaughtException', err);
  if (crashHandling) return;
  crashHandling = true;
  try {
    if (app.isReady()) {
      dialog.showErrorBox(APP_NAME + ' 遇到内部错误',
        '应用将退出以保护数据。日志已保存到 userData/logs/crash.log。\n' +
        String((err && err.message) || err));
    }
  } catch (e) {}
  // 给落盘/弹窗一点时间后有序退出；before-quit 清理仍会走
  setTimeout(() => { try { app.quit(); } catch (e) { process.exit(1); } }, 300);
});
/* 打开外部链接：失败必须让用户知道（渲染层 toast），不许静默
 * 吞掉；返回 Promise<boolean> 供调用方如实回执。sendToRenderer
 * 定义在下方，函数声明提升保证此处可引用（运行时才调用）。 */
async function safeOpenExternal(url) {
  try {
    await shell.openExternal(url);
    return true;
  } catch (e) {
    logCrash('openExternal', e);
    sendToRenderer('evt:open-external-failed',
      { url: String(url || '').slice(0, 300) });
    return false;
  }
}
function sendToRenderer(channel, payload) {
  try {
    if (mainWindow && !mainWindow.isDestroyed()) mainWindow.webContents.send(channel, payload);
  } catch (e) { logCrash('sendToRenderer:' + channel, e); }
}
function asObj(arg) { return arg && typeof arg === 'object' && !Array.isArray(arg) ? arg : {}; }
let lan = null;
let lanState = { connected: false, role: 'none', state: 'idle', reconnecting: false, room: '', selfId: '', peerCount: 0, encMode: null, encVerified: false, encOnly: false };
let lanPeers = [];
let lanCode = '';
let lanQrSvg = '';
let lanInviteLink = ''; // 邀请链接（fragment 口径，=房间钥匙） // 房主二维码（stardock://join?…&s=秘密，扫码加入=已验证加密）

/* ---------------- 持久化 ---------------- */
function dataDir() { return app.getPath('userData'); }
function profilesFile() { return path.join(dataDir(), 'profiles.json'); }
function settingsFile() { return path.join(dataDir(), 'settings.json'); }
function profileDir(id) { return path.join(dataDir(), 'profiles', id); }
function siteDir(id) { return path.join(profileDir(id), 'site'); }

let profiles = [];
/* 注册表主+备都不可读（fallback）或 loadState 整体失败时置位：
 * 本次运行禁止回写对应文件，退出清理也不得用空表/默认值覆盖原注册表与 .bak。 */
const stateDegraded = { profiles: false, settings: false };
let settings = {
  language: 'auto', theme: 'auto', autoReload: true, // 默认跟随系统（与移动端一致）；已存设置不受影响
  deviceName: '', defaultDevice: 'iphone-17-pro-max', deviceId: '',
  updateCheck: true, perfMode: 'balanced', perfAutoThermal: true,
  dismissedUpdateVersion: '', lastPhone: null, lastProjectPath: '', devPushHot: false,
  restoreWorkspace: false // 默认关：冷启动只进主界面，用户显式开启才恢复上次工作区
};

function loadState() {
  // profiles：损坏/超限回退 .bak，坏条目净化丢弃，不整表陪葬、不砖化启动；
  // 主+备都不可用（fallback）则 degraded：本次运行不回写，保住原文件待修复
  const profRead = guards.readJsonWithBak(profilesFile(), [], guards.MAX_PROFILES_BYTES);
  if (profRead.source === 'bak') {
    const bad = guards.preserveCorruptFile(profilesFile(), guards.MAX_PROFILES_BYTES);
    loadWarnings.push('配置注册表已损坏，已从备份恢复' + (bad ? '（损坏文件留存为 ' + path.basename(bad) + '）' : '') + '。');
  } else if (profRead.source === 'fallback') {
    stateDegraded.profiles = true;
    const bad = guards.preserveCorruptFile(profilesFile(), guards.MAX_PROFILES_BYTES);
    loadWarnings.push('配置注册表与备份都无法读取，已隔离' + (bad ? '（留存为 ' + path.basename(bad) + '）' : '') +
      '；本次运行不会覆盖原注册表，修复或删除 profiles.json 后重启可恢复。');
  }
  const clean = guards.sanitizeProfiles(profRead.value);
  profiles = clean.profiles;
  if (clean.dropped > 0) {
    // 净化丢弃的条目在下次保存时会被写没：先留存原文件供找回
    if (profRead.source === 'main') guards.preserveCorruptFile(profilesFile(), guards.MAX_PROFILES_BYTES);
    loadWarnings.push('已隔离 ' + clean.dropped + ' 条损坏的配置记录，其余配置不受影响。');
  }
  const setRead = guards.readJsonWithBak(settingsFile(), {}, guards.MAX_SETTINGS_BYTES);
  if (setRead.source === 'bak') {
    guards.preserveCorruptFile(settingsFile(), guards.MAX_SETTINGS_BYTES);
    loadWarnings.push('设置文件已损坏，已从备份恢复。');
  } else if (setRead.source === 'fallback') {
    stateDegraded.settings = true;
    guards.preserveCorruptFile(settingsFile(), guards.MAX_SETTINGS_BYTES);
    loadWarnings.push('设置文件与备份都无法读取，本次以默认值运行且不会覆盖原设置文件。');
  }
  settings = guards.sanitizeSettings(setRead.value, settings);
  if (!settings.deviceId) settings.deviceId = crypto.randomUUID();
  if (!settings.deviceName) {
    try { settings.deviceName = require('os').hostname().replace(/\.local$/, ''); } catch (e) { settings.deviceName = 'StarDock'; }
  }
  // 写盘失败（只读/磁盘满/degraded 禁回写）降级内存运行，不在建窗前抛错成无窗口僵尸
  try { saveSettings(); } catch (e) {
    if (!stateDegraded.settings) {
      logCrash('loadState:saveSettings', e);
      loadWarnings.push('设置无法写入磁盘（' + String(e.message || e) + '），本次以内存模式运行。');
    }
  }
  try {
    const res = guards.cleanupStaleStaging(path.join(dataDir(), 'profiles'),
      { dataRoot: dataDir() });
    let recovered = (res && res.restored) || 0;
    // 快照回滚 rename 窗口残留：site 缺失时先恢复 .rollback 唯一副本
    for (const profile of profiles) {
      try {
        if (profileSnapshots.recoverRollback(profileDir(profile.id))) recovered++;
      } catch (e) { logCrash('recoverRollback', e); }
    }
    if (recovered > 0) {
      loadWarnings.push('已从崩溃残留备份恢复 ' + recovered + ' 个配置的站点文件。');
    }
  } catch (e) {}
}
function saveProfiles() {
  // 权限/站点变更后主动失效（判定缓存另有哨兵兜底，见 permission-cache）
  if (decisionCache) decisionCache.invalidate();
  if (siteService) siteService.invalidate();
  if (stateDegraded.profiles) {
    throw new Error('配置注册表已隔离保护，本次运行不回写（修复 profiles.json 后重启）');
  }
  guards.writeJsonAtomic(profilesFile(), profiles);
}
function saveSettings() {
  if (stateDegraded.settings) {
    throw new Error('设置文件已隔离保护，本次运行不回写（修复 settings.json 后重启）');
  }
  guards.writeJsonAtomic(settingsFile(), settings);
}
function findProfile(id) { return profiles.find((p) => p.id === id) || null; }

/* 待清理删除日志：删配置时存储/目录清理失败的 id 记账落盘，
 * 下次启动自动重试回收孤儿，绝不吞掉失败照报成功。 */
function pendingDeletesFile() { return path.join(dataDir(), 'pending-deletes.json'); }
function readPendingDeletes() {
  try {
    const raw = guards.readJsonWithBak(pendingDeletesFile(), [], 256 * 1024);
    return guards.sanitizePendingDeletes(raw.value);
  } catch (e) { return []; }
}
function writePendingDeletes(list) {
  guards.writeJsonAtomic(pendingDeletesFile(),
    guards.sanitizePendingDeletes(list));
}
function recordPendingDelete(id) {
  try {
    const list = readPendingDeletes().filter((e) => e.id !== id);
    list.push({ id, at: Date.now() });
    writePendingDeletes(list);
  } catch (e) { logCrash('recordPendingDelete', e); }
}
/* 清理一个已删配置的会话存储+缓存+目录；失败收集返回，不吞。 */
async function cleanupDeletedProfile(id) {
  const failures = [];
  const ses = session.fromPartition('persist:stardock-' + id);
  try { await ses.clearStorageData(); } catch (e) {
    failures.push('会话存储清理失败：' + String((e && e.message) || e));
  }
  try { await ses.clearCache(); } catch (e) {
    failures.push('缓存清理失败：' + String((e && e.message) || e));
  }
  try { fs.rmSync(profileDir(id), { recursive: true, force: true }); } catch (e) {
    failures.push('配置目录删除失败：' + String((e && e.message) || e));
  }
  return failures;
}
async function retryPendingDeletes() {
  const list = readPendingDeletes()
    .filter((e) => !profiles.some((prof) => prof.id === e.id));
  if (!list.length) return;
  const remaining = [];
  for (const entry of list) {
    const failures = await cleanupDeletedProfile(entry.id);
    if (failures.length) {
      remaining.push(entry);
      logCrash('retryPendingDelete:' + entry.id, new Error(failures.join('；')));
    }
  }
  try { writePendingDeletes(remaining); } catch (e) { logCrash('writePendingDeletes', e); }
}

/* ---------------- 性能模式 / 智能温控 ----------------
 * 用户档 settings.perfMode 是上限；调速器按系统温度（macOS
 * powerMonitor 热状态）+ 全应用 CPU 持续负载往下压档，冷却后
 * 迟滞恢复。生效策略驱动：后台节流（主窗/窗格/小窗）、后台同步
 * 间隔、文件监听防抖；渲染层经 evt:perf 拿生效档做外壳特效
 * 降级、运行上限与后台冻结。采样定时器本身按档位拉长间隔，
 * 关智能温控即停采样。 */
let perfGovernor = perfCore.governorInit();
let perfSampleTimer = null;
function perfResolved() {
  return perfCore.resolve(settings.perfMode, perfGovernor.level);
}
function perfStatePayload() {
  const r = perfResolved();
  return {
    userMode: r.userMode, effectiveMode: r.effectiveMode,
    level: r.level, reason: perfGovernor.reason,
    freezeBackground: r.freezeBackground,
    autoThermal: settings.perfAutoThermal !== false,
    bootMode: bootPerfMode,
    restartNeeded: bootPerfMode !== r.userMode
  };
}
function applyPerfRuntime() {
  const r = perfResolved();
  // 后台节流：性能档关（后台窗格全速），均衡/节能开（Chromium
  // 对隐藏页定时器/rAF 节流）。只动节流开关，不动安全偏好。
  try {
    for (const wc of webContents.getAllWebContents()) {
      try {
        if (!wc.isDestroyed() && wc.setBackgroundThrottling) {
          wc.setBackgroundThrottling(r.policy.backgroundThrottling);
        }
      } catch (e) {}
    }
  } catch (e) {}
  // 内核管线按生效档收放：服务层并发/缓存、判定缓存、分区缓存
  try {
    if (siteService) siteService.configure({
      concurrency: r.policy.serviceConcurrency,
      maxBytes: r.policy.serviceCacheBytes });
    if (decisionCache) decisionCache.configure({
      maxEntries: r.policy.decisionCacheEntries });
    if (partitionCache) partitionCache.configure({
      maxBytes: r.policy.partitionCacheBytes,
      perPartitionBytes: Math.floor(r.policy.partitionCacheBytes / 4) });
  } catch (e) {}
  restartBgTimer();
  restartPerfSampler();
  sendToRenderer('evt:perf', perfStatePayload());
}
function samplePerf() {
  let cpuPercent = null;
  try {
    cpuPercent = app.getAppMetrics().reduce(
      (sum, m) => sum + ((m.cpu && m.cpu.percentCPUUsage) || 0), 0);
  } catch (e) {}
  let thermal = 'unknown';
  try {
    if (powerMonitor.getCurrentThermalState) {
      thermal = powerMonitor.getCurrentThermalState() || 'unknown';
    }
  } catch (e) {}
  let onBattery = false;
  try { onBattery = !!powerMonitor.isOnBatteryPower(); } catch (e) {}
  const prevLevel = perfGovernor.level;
  perfGovernor = perfCore.governorStep(perfGovernor, {
    autoThermal: settings.perfAutoThermal !== false,
    thermal, cpuPercent, onBattery
  }, Date.now());
  if (perfGovernor.level !== prevLevel) applyPerfRuntime();
  else schedulePerfSample(); // 自适应间隔：凉爽拉长、降频中缩短
}
function schedulePerfSample() {
  if (perfSampleTimer) { clearTimeout(perfSampleTimer); perfSampleTimer = null; }
  if (settings.perfAutoThermal === false) return;
  perfSampleTimer = setTimeout(samplePerf,
    perfCore.nextSampleMs(perfGovernor, perfResolved().policy));
}
function restartPerfSampler() {
  if (perfSampleTimer) { clearTimeout(perfSampleTimer); perfSampleTimer = null; }
  if (settings.perfAutoThermal === false) {
    if (perfGovernor.level !== 0) {
      perfGovernor = perfCore.governorStep(
        perfGovernor, { autoThermal: false }, Date.now());
    }
    return;
  }
  // getAppMetrics 首次调用的 CPU% 是自进程启动的累计口径，
  // 先空采样一次，后续才是区间口径。
  try { app.getAppMetrics(); } catch (e) {}
  schedulePerfSample();
}
/* ---- 细粒度权限（permission-audit.md）：日志/会话授权/安全存储 ---- */
const sessionApproved = new Map(); // profileId -> Set<perm>（不落盘）
/* LAN 房间应用绑定：房间只属于一个 profile（建房/加入时由
 * 宿主 UI 指定当前应用，或首个声明 lan 的发送方认领），
 * 其它声明 lan 的配置收不到消息、也发不进房间。 */
let lanBoundProfileId = null;
function setLanBoundProfileId(id) {
  const next = id && findProfile(id) &&
    guards.profileAllowsPermission(findProfile(id), 'lan') ? id : null;
  if (lanBoundProfileId === next) return;
  lanBoundProfileId = next;
  sendToRenderer('evt:lan', { kind: 'bound', boundProfileId: next,
    state: lanState, peers: lanPeers });
}
/* Electron session 权限名 -> 声明权限（tier 裁决用）；基线返回 [] */
function electronPermToDeclared(permission, details) {
  switch (permission) {
    case 'media': {
      const types = details && Array.isArray(details.mediaTypes)
        ? details.mediaTypes : [];
      if (!types.length) return ['camera', 'microphone'];
      return types.map((t) => t === 'video' ? 'camera' : 'microphone');
    }
    case 'geolocation': return ['location'];
    case 'notifications': return ['notifications'];
    case 'sensors': return ['sensors'];
    case 'bluetooth': return ['bluetooth'];
    case 'clipboard-read':
    case 'clipboard-sanitized-write': return ['clipboard'];
    default: return [];
  }
}
/*
 * tier 下沉：能力真正执行前在主进程裁决，不信任页面先调
 * authorize。deny 直接拒；once 每次宿主确认；session 首次
 * 确认后本次运行放行；always 直接放行。确认弹窗与 authorize
 * 同形（仅本次/本次运行/始终允许/拒绝，默认拒绝）。
 */
async function ensureTierApproval(profile, perm, stillValid) {
  if (!profile || !guards.permCore.isKnown(perm)) return false;
  const approved = sessionApproved.get(profile.id) || new Set();
  const decision = guards.permCore.decide(profile, perm, approved);
  if (decision === 'allow') return true;
  if (decision === 'deny') {
    logAccess(profile, { type: 'deny', perm, result: 'deny' });
    return false;
  }
  const reason = profile.permissionReasons &&
    profile.permissionReasons[perm];
  const r = await showConfirm({
    type: 'question',
    buttons: ['仅本次', '本次运行', '始终允许', '拒绝'],
    defaultId: 3, cancelId: 3,
    message: '「' + profile.name + '」请求' +
      (guards.PERMISSION_LABELS[perm] || perm) + '权限',
    detail: reason || '作者未说明用途。拒绝不会影响已保存的数据，可随时在配置的权限区改判。'
  });
  if (r.response === 3) {
    logAccess(profile, { type: 'deny', perm, result: 'deny' });
    return false;
  }
  /* The guest navigated / its generation moved while the prompt
   * was up: the answer belonged to the old document, so record
   * no session/always grant and let nothing execute. */
  if (stillValid && !stillValid()) return false;
  if (r.response === 1) {
    approved.add(perm);
    sessionApproved.set(profile.id, approved);
  } else if (r.response === 2) {
    profile.tiers = Object.assign({}, profile.tiers, { [perm]: 'always' });
    try { saveProfiles(); } catch (e) {}
  }
  logAccess(profile, { type: 'grant', perm, result: 'allow',
    detail: ['once', 'session', 'always'][r.response] });
  return true;
}
/*
 * 桥调用方绑定校验：渲染层转发时带 guest webContentsId，
 * 主进程亲自核对该 guest 当前 URL 恰为该 profile 的 sdock
 * 源、且其 session partition 属于该 profile。guest 导航到
 * 远程页后 URL 不再匹配，桥立即失效；渲染层伪造 profileId
 * 也过不了 partition 核对。返回 true 才可执行能力。
 */
function guestBridgeVerified(profileId, guestContentsId) {
  const profile = findProfile(profileId);
  if (!profile || !Number.isInteger(guestContentsId)) return false;
  let contents = null;
  try { contents = webContents.fromId(guestContentsId); } catch (e) {}
  if (!contents || contents.isDestroyed() ||
      contents.getType() !== 'webview') return false;
  if (!identity.guestBridgeAllowed({
    url: contents.getURL(), profileId, isMainFrame: true
  })) return false;
  try {
    return contents.session ===
      session.fromPartition(identity.partitionOf(profileId));
  } catch (e) { return false; }
}
/* Capability generation per guest: bumps on every main-frame
 * navigation start (in-page navigation keeps the document).
 * Capability/LAN handlers capture it before any await and
 * re-verify it before executing, so a request whose document
 * navigated away during a tier prompt or file dialog never
 * executes for — or replies into — the next document. */
const guestGenerations = new Map();
function guestGenerationOf(guestContentsId) {
  return guestGenerations.get(guestContentsId) || 0;
}
function guestStillValid(profileId, guestContentsId, generation) {
  return guestGenerationOf(guestContentsId) === generation &&
    guestBridgeVerified(profileId, guestContentsId);
}
function safeHost(url) {
  try { return new URL(String(url)).hostname; } catch (e) { return ''; }
}
function logAccess(profile, entry) {
  if (!profile) return;
  profile.accessLog = guards.permCore.appendLog(
    profile.accessLog, entry, Date.now());
  try { saveProfiles(); } catch (e) { /* 日志落盘失败不阻断能力 */ }
}
function permissionDetail(p) {
  const core = guards.permCore;
  return {
    declared: core.declaredOf(p), granted: core.grantedOf(p),
    tiers: Object.fromEntries(core.declaredOf(p).map(
      (perm) => [perm, core.tierOf(p, perm)])),
    effective: core.effective(p),
    networkAllowlist: p.networkAllowlist || null,
    userAllowlist: p.userAllowlist || [],
    permissionReasons: p.permissionReasons || null,
    accessLog: (p.accessLog || []).slice(-200).reverse()
  };
}
function applyManifestPermissions(profile, manifest) {
  const core = guards.permCore;
  const declared = manifest
    ? manifest.permissions.slice()
    : guards.UNDECLARED_DEFAULT_PERMISSIONS.slice();
  const diff = core.diffPermissions(
    core.declaredOf(profile), declared,
    profile.networkAllowlist,
    manifest ? manifest.networkAllowlist : null);
  profile.permissions = declared.slice();
  profile.declared = declared;
  /* 更新保留用户既有开关（仍声明的项），新增项默认开（已在导入
   * 确认中逐项展示 diff）；移除项开关一并清掉。 */
  const prevGranted = core.grantedOf(profile);
  profile.granted = Object.fromEntries(declared.map(
    (perm) => [perm, prevGranted[perm] !== false]));
  profile.tiers = Object.assign(
    core.defaultTiersFor(declared),
    Object.fromEntries(Object.entries(profile.tiers || {})
      .filter(([perm]) => declared.includes(perm))));
  profile.networkAllowlist = manifest ? manifest.networkAllowlist : null;
  profile.permissionReasons = manifest ? manifest.permissionReasons : null;
  profile.manifestId = manifest ? manifest.id : null;
  profile.manifestVersion = manifest ? (manifest.version || null) : null;
  profile.undeclared = !manifest;
  logAccess(profile, { type: 'diff', detail:
    'added ' + diff.added.join(' ') + ' removed ' + diff.removed.join(' ') });
  return diff;
}
function publicProfile(p) {
  return {
    id: p.id, name: p.name, entry: p.entry, source: p.source,
    encrypted: p.encrypted === true, keyId: p.keyId || null,
    manifestId: p.manifestId || null,
    manifestVersion: p.manifestVersion || null,
    permissions: guards.effectivePermissions(p),
    permissionDetail: permissionDetail(p),
    undeclared: p.undeclared === true,
    createdAt: p.createdAt, updatedAt: p.updatedAt,
    partition: 'persist:stardock-' + p.id,
    entryUrl: 'sdock://p-' + p.id + '/' + p.entry.split('/').map(encodeURIComponent).join('/')
  };
}

/* ---------------- 导入 ----------------
 * materializeSite（guards.js）：临时目录构建+校验入口→原子替换，
 * 失败保留旧站；文件夹/ZIP/HTML/code 均有总量/数量/深度上限。 */
function materializeSite(id, source) {
  return guards.materializeSite(siteDir(id),
    Object.assign({ deviceFingerprint: deviceFingerprint() }, source));
}
/** 本机设备指纹（device 绑定签发用）：由 deviceId 派生的哈希，
 * 原始标识不进包；用户把此指纹转交作者，作者 --bind-device 签发。 */
function deviceFingerprint() {
  return crypto.createHash('sha256')
    .update('stardock-device-v1\0' + (settings.deviceId || ''), 'utf8')
    .digest('hex');
}

function createProfile(name, source) {
  /* 128bit 随机 id：旧式 8 位 UUID 前缀约 32bit 可枚举，
   * profileId 会出现在 sdock 源/partition 中，不可猜。 */
  const id = crypto.randomBytes(16).toString('hex');
  let entry;
  try {
    entry = materializeSite(id, source);
  } catch (e) {
    // 导入失败不留孤儿目录
    try { fs.rmSync(profileDir(id), { recursive: true, force: true }); } catch (_) {}
    throw e;
  }
  const now = Date.now();
  const enc = source.confirmedManifest && source.confirmedManifest.encryption;
  const profile = {
    id, name: String(name || shared.t('zh', 'newProfileName')).slice(0, 80),
    entry, source: source.kind, createdAt: now, updatedAt: now,
    encrypted: !!enc, keyId: enc ? cryptoPkg.vaultIdOf(enc) : null,
    // 权限集落盘：包=声明集；未声明内容=默认集并标记 undeclared，
    // 运行时闸门据此拒绝敏感能力（无 manifest 不获得更高权限）。
    permissions: source.confirmedManifest
      ? source.confirmedManifest.permissions.slice()
      : guards.UNDECLARED_DEFAULT_PERMISSIONS.slice(),
    undeclared: !source.confirmedManifest,
    accessLog: [], syncTags: []
  };
  applyManifestPermissions(profile, source.confirmedManifest || null);
  profiles.unshift(profile);
  try {
    saveProfiles();
  } catch (e) {
    profiles = profiles.filter((x) => x.id !== id);
    try { fs.rmSync(profileDir(id), { recursive: true, force: true }); } catch (_) {}
    throw e;
  }
  try { startWatch(profile); } catch (e) { logCrash('startWatch', e); }
  return publicProfile(profile);
}

function guessNameFromPath(p) {
  return path.basename(p).replace(/\.(html?|zip|stardock)$/i, '') || shared.t('zh', 'newProfileName');
}

/* 未声明权限确认（普通 ZIP/裸 HTML/文件夹/粘贴/分享/深链，三端统一文案）：
 * 无 manifest 即无权限声明，导入前必须明示默认限制并经用户确认，
 * 不静默导入；默认焦点落在「取消」。返回 true=确认导入。 */
const UNDECLARED_IMPORT_DETAIL =
  '此内容未按 .stardock 包声明权限（无 manifest，或未走包权限确认）。\n' +
  '默认限制：可访问网络，并使用本配置隔离的本地存储（localStorage/cookie 等）；' +
  '局域网联机、相机、麦克风、定位、剪贴板、下载、通知默认拒绝。\n' +
  '这不是完整沙箱：网页代码仍可联网请求、保存数据、消耗资源并展示任意界面，' +
  '权限确认不保证内容安全。只导入可信来源；需要敏感能力的内容应打包为 ' +
  '.stardock 并声明权限，导入时再逐项确认。';
async function confirmUndeclaredImport(label) {
  const r = await showConfirm({
    type: 'warning',
    buttons: ['仍要导入', '取消'],
    defaultId: 1,
    cancelId: 1,
    message: '导入未声明权限的内容？',
    detail: (label ? String(label) + '\n\n' : '') + UNDECLARED_IMPORT_DETAIL
  });
  return r.response === 0;
}

/* .stardock 包导入门控：根 manifest.json 存在即校验（ZIP 用
 * guards.peekStardockManifest、文件夹用 guards.peekFolderManifest，非法
 * 直接抛错拒绝）并弹权限确认，用户确认后才导入；无 manifest 的普通
 * ZIP/文件夹弹未声明权限确认。返回确认过的 manifest / null（已确认
 * 未声明，落盘时若冒出 manifest guards 会拒绝并要求重新确认）；
 * 用户取消返回 undefined。peeked 传入时以其为准（null=已窥视无 manifest）。 */
async function confirmPackageImport(filePath, peeked) {
  const manifest = peeked !== undefined ? peeked : guards.peekStardockManifest(filePath);
  if (!manifest) {
    return (await confirmUndeclaredImport(filePath)) ? null : undefined;
  }
  const lines = [];
  if (manifest.version) lines.push('版本：' + manifest.version);
  if (manifest.author) lines.push('作者：' + manifest.author);
  if (manifest.description) lines.push(manifest.description);
  if (manifest.entry) lines.push('入口：' + manifest.entry);
  if (manifest.permissions.length) {
    lines.push('声明权限：' + manifest.permissions
      .map((p) => guards.PERMISSION_LABELS[p] || p).join('、'));
  } else {
    lines.push('声明权限：无');
  }
  if (manifest.unknownPermissions.length) {
    lines.push('未知权限（不会授予）：' + manifest.unknownPermissions.join('、') +
      (manifest.unknownPermissionsOverflow
        ? ' 等另 ' + manifest.unknownPermissionsOverflow + ' 项' : ''));
  }
  if (manifest.encryption) {
    lines.push('🔒 加密包（AES-256-GCM），导入需授权密钥' +
      (manifest.encryption.distributionId
        ? '（分发指纹 ' + manifest.encryption.distributionId.slice(0, 12) + '…' +
          (manifest.encryption.bindingType === 'device' ? '，绑定设备' : '') + '）'
        : manifest.encryption.keyId ? '（指纹 ' + manifest.encryption.keyId + '）' : '') +
      '；密钥经系统钥匙串加密存本机，拷到其它电脑无密钥无法导入。');
  }
  if (manifest.networkAllowlist) {
    lines.push('联网范围：仅 ' + manifest.networkAllowlist.join('、'));
  } else if (manifest.permissions.includes('network')) {
    lines.push('联网范围：可连接任意服务器（未声明域名白名单）。');
  }
  if (manifest.permissionReasons) {
    for (const [perm, reason] of Object.entries(manifest.permissionReasons)) {
      lines.push('· ' + (guards.PERMISSION_LABELS[perm] || perm) + '：' + reason);
    }
  }
  /* 更新/重导入 diff：同 manifest.id 的旧配置逐项对比，新增敏感
   * 权限单独警示，不混在全量清单里。 */
  const prevProfile = manifest.id
    ? profiles.find((p) => p.manifestId === manifest.id) : null;
  if (prevProfile) {
    const diff = guards.permCore.diffPermissions(
      guards.permCore.declaredOf(prevProfile), manifest.permissions,
      prevProfile.networkAllowlist, manifest.networkAllowlist);
    const label = (perm) => guards.PERMISSION_LABELS[perm] || perm;
    if (diff.added.length) {
      lines.push('⚠️ 较已导入版本新增权限：' + diff.added.map(label).join('、') +
        (diff.addedSensitive.length ? '（含敏感权限，导入即授予，可在权限区随时撤销）' : ''));
    }
    if (diff.removed.length) {
      lines.push('较已导入版本移除权限：' + diff.removed.map(label).join('、'));
    }
    if (diff.allowlistChange === 'loosened') {
      lines.push('⚠️ 联网范围较旧版放宽。');
    } else if (diff.allowlistChange === 'tightened') {
      lines.push('联网范围较旧版收紧。');
    }
  }
  if (manifest.lanRequired) lines.push('此应用必须局域网联机才能使用。');
  else if (manifest.lanSupported) lines.push('支持局域网联机。');
  if (manifest.minAppVersion) {
    const cmp = guards.compareVersions(manifest.minAppVersion, app.getVersion());
    if (cmp !== null && cmp > 0) {
      lines.push('⚠️ 需要星坞 ' + manifest.minAppVersion + ' 或更高版本（当前 ' +
        app.getVersion() + '），可能无法正常运行。');
    }
  }
  // 溯源信息一并展示（旧包无溯源不拦截）；哈希不一致警告
  try {
    const info = /\.(zip|stardock)$/i.test(filePath) ? inspectImportProvenance(filePath) : null;
    if (info && info.provenance) lines.push(provenance.formatProvenanceDetail(info));
  } catch (e) {}
  lines.push('未声明的权限默认拒绝。权限确认不是完整沙箱：声明的网络/存储等能力仍可被页面使用，确认不保证内容安全，只导入可信来源。确认导入此应用包？');
  const hasPerms = manifest.permissions.length > 0 || manifest.unknownPermissions.length > 0;
  const r = await showConfirm({
    type: 'question',
    buttons: ['导入', '取消'],
    // 声明了权限的包默认落在「取消」，须主动点导入才授予
    defaultId: hasPerms ? 1 : 0,
    cancelId: 1,
    message: '导入应用包「' + manifest.name + '」？',
    detail: lines.join('\n')
  });
  return r.response === 0 ? manifest : undefined;
}

/* ---------------- 官方精选加密包：授权密钥 ----------------
 * 密钥经 Electron safeStorage（macOS Keychain / Windows DPAPI /
 * Linux libsecret）包裹后存 userData/package-keys.json，与本机绑定：
 * 拷包到另一台电脑没有密钥（包裹串也解不开）无法导入，须重新提供
 * .key/密钥码。safeStorage 不可用（或 Linux basic_text 明文后端）时
 * 绝不明文落盘，只在本次运行内存缓存。普通包不涉及密钥。 */
let keyVault = null;
const sessionKeys = new Map(); // keyId -> Buffer（本次运行）
function packageKeyVault() {
  if (!keyVault) {
    keyVault = cryptoPkg.createKeyVault(path.join(dataDir(), 'package-keys.json'), {
      isAvailable: () => {
        try {
          if (!safeStorage.isEncryptionAvailable()) return false;
          // Linux basic_text 是明文混淆而非本机绑定，按不可用处理
          if (typeof safeStorage.getSelectedStorageBackend === 'function' &&
              safeStorage.getSelectedStorageBackend() === 'basic_text') return false;
          return true;
        } catch (e) { return false; }
      },
      encrypt: (text) => safeStorage.encryptString(text),
      decrypt: (buf) => safeStorage.decryptString(buf)
    });
  }
  return keyVault;
}
function rememberDecryptionKey(key, manifest) {
  const vaultId = cryptoPkg.vaultIdOf(manifest && manifest.encryption) ||
    cryptoPkg.keyIdOf(key);
  sessionKeys.set(vaultId, key);
  try { return packageKeyVault().set(key, vaultId); } catch (e) { return false; }
}
/**
 * 取得加密包的解密密钥：本机密钥库/会话缓存命中直接用；否则弹窗让
 * 用户选 .key 文件或从剪贴板读密钥码（同目录有同名 .key 时可一键用，
 * 仍须用户点确认）。返回 {key, fromStore} / null（非加密包）/
 * undefined（用户取消）。指纹不匹配的密钥不接受，提示后重试（上限 3 次）。
 */
async function obtainDecryptionKey(manifest, filePath) {
  const enc = manifest && manifest.encryption;
  if (!enc) return null;
  // device 绑定先核对本机指纹：不符直接说明，不让用户白输密钥
  if (enc.bindingType === 'device' &&
      cryptoPkg.deviceFingerprintHash(deviceFingerprint()) !== enc.fingerprintHash) {
    await showConfirm({
      type: 'warning', buttons: ['知道了'], defaultId: 0,
      message: '此授权是发给另一台设备的',
      detail: '复制到本机无效，需作者按本机设备指纹重新签发。\n本机设备指纹：' +
        deviceFingerprint()
    });
    return undefined;
  }
  const vaultId = cryptoPkg.vaultIdOf(enc);
  if (vaultId) {
    const cached = sessionKeys.get(vaultId) || packageKeyVault().get(vaultId);
    if (cached) return { key: cached, fromStore: true };
  }
  const siblingKeys = [];
  if (filePath && typeof filePath === 'string') {
    for (const cand of [filePath.replace(/\.(stardock|zip)$/i, '.key'), filePath + '.key']) {
      try { if (fs.lstatSync(cand).isFile()) siblingKeys.push(cand); } catch (e) {}
    }
  }
  for (let attempt = 0; attempt < 3; attempt++) {
    const buttons = [];
    if (siblingKeys.length) buttons.push('使用同目录密钥文件');
    buttons.push('选择 .key 文件', '从剪贴板读取密钥码', '取消');
    const cancelId = buttons.length - 1;
    const r = await showConfirm({
      type: 'question', buttons, defaultId: 0, cancelId,
      message: '输入授权密钥导入「' + manifest.name + '」',
      detail: '这是加密包（AES-256-GCM' +
        (enc.distributionId ? '，分发指纹 ' + enc.distributionId.slice(0, 12) + '…'
          : enc.keyId ? '，密钥指纹 ' + enc.keyId : '') + '）。' +
        '请选择作者提供的 .key 文件，或先复制密钥码（SDKEY1-…）再点「从剪贴板读取密钥码」。' +
        (siblingKeys.length ? '\n检测到同目录密钥文件：' + siblingKeys[0] : '') +
        '\n密钥将经系统钥匙串加密保存在本机，下次导入同一包免再输入；' +
        '把包拷到其它电脑时没有密钥将无法导入。'
    });
    if (r.response === cancelId) return undefined;
    let parsed = null;
    try {
      const choice = buttons[r.response];
      if (choice === '使用同目录密钥文件') {
        parsed = cryptoPkg.readKeyFile(siblingKeys[0]);
      } else if (choice === '选择 .key 文件') {
        const res = await dialog.showOpenDialog(mainWindow, {
          properties: ['openFile'],
          filters: [{ name: '星坞密钥文件', extensions: ['key'] },
            { name: '所有文件', extensions: ['*'] }]
        });
        if (res.canceled || !res.filePaths.length) continue;
        parsed = cryptoPkg.readKeyFile(res.filePaths[0]);
      } else {
        parsed = cryptoPkg.parseKeyInput(clipboard.readText());
      }
    } catch (e) {
      await showConfirm({
        type: 'warning', buttons: ['重试', '取消'], defaultId: 0, cancelId: 1,
        message: '密钥无法识别', detail: String(e.message || e)
      }).then((rr) => { if (rr.response === 1) parsed = 'cancel'; });
      if (parsed === 'cancel') return undefined;
      continue;
    }
    const mismatch = (enc.format === 'enc' && enc.keyId && parsed.keyId !== enc.keyId) ||
      (enc.distributionId && parsed.distributionId &&
        parsed.distributionId !== enc.distributionId);
    if (mismatch) {
      const rr = await showConfirm({
        type: 'warning', buttons: ['重试', '取消'], defaultId: 0, cancelId: 1,
        message: '这把密钥不是这个包的',
        detail: '密钥与包的分发指纹不一致，请确认 .key/密钥码与这一份包配套' +
          '（每份分发包的钥匙不同）。'
      });
      if (rr.response === 1) return undefined;
      continue;
    }
    return { key: parsed.key, fromStore: false };
  }
  return undefined;
}
/**
 * 加密包导入包裹：先取得密钥再执行 fn(decryptionKey)，成功后才把
 * 新密钥存入本机密钥库（错钥匙/失败导入不落盘）。用户取消返回 null。
 */
async function withDecryptionKey(manifest, filePath, fn) {
  const got = await obtainDecryptionKey(manifest, filePath);
  if (got === undefined) return null;
  const result = await fn(got ? got.key : null);
  if (got && !got.fromStore && result) rememberDecryptionKey(got.key, manifest);
  return result;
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
        sendToRenderer('evt:files-changed', { profileId: profile.id });
      }, perfResolved().policy.watchDebounceMs);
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
function lanAvailable() {
  if (lanModuleLoaded) return !!createLan;
  try { return fs.existsSync(path.join(__dirname, 'lan.js')); } catch (e) { return false; }
}
function ensureLan() {
  loadLanModule();
  if (!createLan) return null;
  if (lan) return lan;
  lan = createLan({ deviceName: settings.deviceName, deviceId: settings.deviceId, appVersion: app.getVersion(), platform: 'desktop' });
  const forward = (kind) => (payload) => {
    // 监听侧抛错不能冒泡回 socket/timer 变成主进程未捕获
    try {
      if (kind === 'peers') lanPeers = Array.isArray(payload) ? payload.slice(0, 64) : ((payload && payload.peers) || []).slice(0, 64);
      if (kind === 'state') {
        lanState = normalizeLanState(payload);
        if (!lanState.connected) { lanPeers = []; lanCode = ''; lanQrSvg = ''; lanInviteLink = ''; lanBoundProfileId = null; }
      }
      sendToRenderer('evt:lan', { kind, payload, state: lanState, peers: lanPeers, code: lanCode, qrSvg: lanQrSvg, boundProfileId: lanBoundProfileId });
    } catch (e) { logCrash('lanForward:' + kind, e); }
  };
  if (lan && typeof lan.on === 'function') {
    lan.on('message', forward('message'));
    lan.on('peers', forward('peers'));
    lan.on('state', forward('state'));
    lan.on('error', forward('error'));
    lan.on('sync', forward('sync'));
    lan.on('join-request', forward('join-request'));
    lan.on('join-pending', forward('join-pending'));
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
    peerCount: typeof s.peerCount === 'number' ? s.peerCount : lanPeers.length,
    // v2 加密状态标识（UI 标注 qr 已验证 / code 未验证 / plain 明文）
    encMode: typeof s.encMode === 'string' ? s.encMode : null,
    encVerified: s.encVerified === true,
    encOnly: s.encOnly === true,
    selfRole: s.selfRole || 'player',
    template: s.template || null,
    allowApprove: s.allowApprove === true,
    recording: s.recording === true
  };
}
function syncLanSnapshot() {
  if (!lan) return;
  try { if (typeof lan.peers === 'function') lanPeers = lan.peers() || []; } catch (e) {}
  try { if (typeof lan.state === 'function') lanState = normalizeLanState(lan.state()); } catch (e) {}
}
function lanSnapshot() {
  syncLanSnapshot();
  return { available: lanAvailable(), state: lanState, peers: lanPeers, code: lanCode, qrSvg: lanQrSvg, inviteLink: lanInviteLink, boundProfileId: lanBoundProfileId };
}

/* ---------------- 窗口 ---------------- */
/* 主渲染进程崩溃/假死恢复：限次退避自动 reload，超限弹重启/退出。
 * 否则 macOS 下白屏窗口常驻、点 Dock 也救不回。 */
const rendererCrashTimes = [];
let unresponsiveDialogOpen = false;
function attachRendererRecovery(win) {
  win.webContents.on('render-process-gone', (_e, details) => {
    logCrash('render-process-gone', new Error(JSON.stringify(details || {})));
    if (details && details.reason === 'clean-exit') return;
    if (win.isDestroyed()) return;
    const now = Date.now();
    while (rendererCrashTimes.length && now - rendererCrashTimes[0] > 60000) rendererCrashTimes.shift();
    rendererCrashTimes.push(now);
    if (rendererCrashTimes.length > 3) {
      dialog.showMessageBox(win, {
        type: 'error', buttons: ['重启应用', '退出'], defaultId: 0, cancelId: 1,
        message: '界面进程反复崩溃',
        detail: '已自动恢复多次仍失败。重启应用通常可解决；配置与站点数据不会丢失。'
      }).then((r) => {
        if (r.response === 0) { app.relaunch(); app.exit(0); } else app.quit();
      }).catch(() => app.quit());
      return;
    }
    const delay = [500, 1500, 4000][rendererCrashTimes.length - 1] || 4000;
    setTimeout(() => {
      try { if (!win.isDestroyed()) win.webContents.reload(); } catch (e) { logCrash('rendererReload', e); }
    }, delay);
  });
  win.on('unresponsive', () => {
    if (unresponsiveDialogOpen || win.isDestroyed()) return;
    unresponsiveDialogOpen = true;
    dialog.showMessageBox(win, {
      type: 'warning', buttons: ['继续等待', '重载界面'], defaultId: 0, cancelId: 0,
      message: '界面无响应', detail: '可能是某个页面占用了大量资源。可以继续等待，或重载界面（运行中的页面会重新打开）。'
    }).then((r) => {
      unresponsiveDialogOpen = false;
      if (r.response === 1 && !win.isDestroyed()) {
        try { win.webContents.reload(); } catch (e) { logCrash('rendererReload', e); }
      }
    }).catch(() => { unresponsiveDialogOpen = false; });
  });
}
function createWindow() {
  mainWindow = new BrowserWindow({
    show: false, // ready-to-show 再显示，避免冷启动白闪/半成品帧
    width: 1440, height: 920, minWidth: 980, minHeight: 640,
    title: APP_NAME,
    backgroundColor: '#0A0F24',
    icon: path.join(__dirname, 'assets', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webviewTag: true,
      backgroundThrottling: perfResolved().policy.backgroundThrottling
    }
  });
  const win = mainWindow;
  win.once('ready-to-show', () => { if (!win.isDestroyed()) win.show(); });
  const rendererFile = path.join(__dirname, 'renderer', 'index.html');
  win.loadFile(rendererFile)
    .catch((e) => logCrash('loadFile', e));
  win.on('closed', () => { if (mainWindow === win) mainWindow = null; });
  attachRendererRecovery(win);

  /* 主窗口导航守卫：主窗口带 preload IPC 桥，只许停留在本机
   * renderer 文件；远程页一旦导航进来绝不能继承桥。外链走
   * 系统浏览器，弹窗一律拒绝（https 转系统浏览器）。 */
  const isRendererUrl = (url) => {
    try {
      const u = new URL(String(url || ''));
      return u.protocol === 'file:' &&
        decodeURIComponent(u.pathname) === rendererFile;
    } catch (e) { return false; }
  };
  win.webContents.on('will-navigate', (event, url) => {
    if (!isRendererUrl(url)) event.preventDefault();
  });
  win.webContents.on('will-redirect', (event, url) => {
    if (!isRendererUrl(url)) event.preventDefault();
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:\/\//i.test(url)) safeOpenExternal(url);
    return { action: 'deny' };
  });

  /* guest webview 安全：禁 node、注入桥 preload（桥内再按源
   * 自行决定是否暴露）；partition 必须对应真实存在的配置，
   * 且初始 src 恰为该配置源，防冒用他人 partition/身份。 */
  mainWindow.webContents.on('will-attach-webview', (event, webPreferences, params) => {
    delete webPreferences.preload;
    webPreferences.nodeIntegration = false;
    webPreferences.contextIsolation = true;
    webPreferences.sandbox = true;
    // Align with mobile: sdock:// is a secure scheme, so
    // Chromium mixed-content rules silently blocked http://
    // stylesheet/script subresources that load fine on
    // iOS/Android ("桌面独有 CSS 没生效"). The content is the
    // user's own imported site; network permission gates
    // still apply per profile.
    webPreferences.allowRunningInsecureContent = true;
    webPreferences.backgroundThrottling =
      perfResolved().policy.backgroundThrottling;
    webPreferences.preload = path.join(__dirname, 'guest-preload.js');
    const ownerId = identity.profileIdOfPartition(params.partition || '');
    if (!ownerId || !findProfile(ownerId) ||
        !identity.isProfileOriginUrl(params.src || '', ownerId)) {
      event.preventDefault();
    } else ensureSiteProtocol(params.partition);
  });
}

app.on('child-process-gone', (_e, details) => {
  logCrash('child-process-gone', new Error(JSON.stringify(details || {})));
});
app.on('web-contents-created', (event, contents) => {
  if (contents.getType() === 'webview') {
    /* guest 所属配置由其 session partition 决定（创建后不变）；
     * 导航/弹窗只许本配置源与 http(s)（远程页无桥），file/data
     * 与其它配置 sdock 源一律拒绝。 */
    const ownerProfileId = () => {
      for (const p of profiles) {
        try {
          if (contents.session ===
              session.fromPartition(identity.partitionOf(p.id))) return p.id;
        } catch (e) {}
      }
      return null;
    };
    contents.setWindowOpenHandler(({ url }) => {
      if (/^https?:\/\//i.test(url)) safeOpenExternal(url);
      else if (identity.isProfileOriginUrl(url, ownerProfileId())) {
        try {
          const r = contents.loadURL(url);
          if (r && r.catch) r.catch((e) => logCrash('guestLoadURL', e));
        } catch (e) { logCrash('guestLoadURL', e); }
      }
      return { action: 'deny' };
    });
    guestGenerations.set(contents.id, 0);
    contents.on('did-start-navigation', (e, url, isInPlace, isMainFrame) => {
      if (isMainFrame && !isInPlace) {
        guestGenerations.set(contents.id,
          guestGenerationOf(contents.id) + 1);
      }
    });
    contents.on('destroyed', () => guestGenerations.delete(contents.id));
    contents.on('will-navigate', (e, url) => {
      if (!identity.guestNavigationAllowed(url, ownerProfileId())) {
        e.preventDefault();
      }
    });
    contents.on('will-redirect', (e, url) => {
      if (!identity.guestNavigationAllowed(url, ownerProfileId())) {
        e.preventDefault();
      }
    });
    // guest 崩溃留痕（渲染层窗格内另有错误态+一键重载）
    contents.on('render-process-gone', (_e, details) => {
      logCrash('guest-render-process-gone', new Error(JSON.stringify(details || {})));
    });
    contents.on('unresponsive', () => logCrash('guest-unresponsive', new Error('webview unresponsive')));
  }
});

/* ---------------- DevPush 一条龙 ---------------- */
let dpProjectPath = '', dpQr = null, dpHotWatcher = null, dpHotTimer = null;
let dpHotInFlight = false, dpHotDirty = false;
let dpPairTokenStore = null;
/* 配对令牌存储（手机授权热同步后发放，文件权限 600，见 devpush.js）：
 * 按 sender+projectId 存 userData/devpush-tokens.json，热推送回传免确认；
 * 无令牌/存储不可用时手机降级手动确认。令牌不进日志与渲染层。 */
function dpTokenStore() {
  if (dpPairTokenStore) return dpPairTokenStore;
  if (typeof devpush.createPairTokenStore !== 'function') return null;
  try {
    dpPairTokenStore = devpush.createPairTokenStore(
      path.join(dataDir(), 'devpush-tokens.json'));
  } catch (e) {
    logCrash('dpTokenStore', e);
    return null;
  }
  return dpPairTokenStore;
}
function dpEmit(payload) { sendToRenderer('evt:devpush', payload); }
async function dpSendTo(target, hot) {
  if (!dpProjectPath) throw new Error('先选择项目');
  const pkg = devpush.packProject(dpProjectPath, { author: settings.deviceName, sharedBy: settings.deviceName });
  dpEmit({ kind: 'sending', name: pkg.name, target });
  const result = await devpush.pushToPhone(target, pkg, {
    sender: settings.deviceName, hot: !!hot,
    pairTokenStore: dpTokenStore(),
    // 手动推送是用户显式重新配对：手机轮换的新令牌可覆盖旧令牌；
    // 热推 done 轮换则必须先过 pair-auth-v2 双向证明才落盘。
    allowPairTokenOverwrite: !hot,
    onProgress: (sent, total) => dpEmit({ kind: 'progress', sent, total })
  });
  const prevPhone = settings.lastPhone, prevPath = settings.lastProjectPath;
  settings.lastPhone = target; settings.lastProjectPath = dpProjectPath;
  try { saveSettings(); } catch (e) {
    settings.lastPhone = prevPhone; settings.lastProjectPath = prevPath;
    logCrash('dpSendTo:saveSettings', e);
  }
  dpEmit({ kind: 'done', name: pkg.name });
  return { ok: true, name: pkg.name, result };
}
/* 热同步单飞+合并：在途推送期间文件再变只记 dirty，完成后补推最新，
 * 不并行多推导致手机确认弹窗叠加/新旧包乱序。 */
async function dpHotPush() {
  if (dpHotInFlight) { dpHotDirty = true; return; }
  dpHotInFlight = true;
  try {
    do {
      dpHotDirty = false;
      await dpSendTo(settings.lastPhone, true);
    } while (dpHotDirty && dpHotWatcher);
  } catch (e) {
    dpEmit({ kind: 'error', error: String(e.message || e) });
  } finally {
    dpHotInFlight = false;
  }
}
function dpStopHotWatcher() {
  clearTimeout(dpHotTimer);
  if (dpHotWatcher) { try { dpHotWatcher.close(); } catch (e) {} dpHotWatcher = null; }
}
function dpSetHot(enabled) {
  const prev = settings.devPushHot;
  settings.devPushHot = !!enabled;
  try { saveSettings(); } catch (e) { settings.devPushHot = prev; throw e; }
  dpStopHotWatcher();
  if (!enabled || !dpProjectPath || !settings.lastPhone) return false;
  try {
    dpHotWatcher = fs.watch(dpProjectPath, { recursive: true }, () => {
      clearTimeout(dpHotTimer);
      dpHotTimer = setTimeout(() => { dpHotPush(); }, 600);
    });
    // 删除/重命名被监听目录会发 error；无监听会抛成主进程未捕获
    dpHotWatcher.on('error', (e) => {
      logCrash('dpHotWatcher', e);
      dpStopHotWatcher();
      settings.devPushHot = false;
      try { saveSettings(); } catch (_) {}
      dpEmit({ kind: 'error', error: '热同步已停止：项目目录不可用（' + String(e.message || e) + '）' });
    });
  } catch (e) { return false; }
  return true;
}



/* ---- 完整备份（docs/full-backup.md）：隐藏窗口同 partition 同源
 * 空白页里跑 backup-core 采集/恢复 localStorage+IndexedDB；
 * Cookie（含 HttpOnly）走 session 原生接口。 ---- */
let backupCoreSource = null;
function runInProfileOrigin(profile, script) {
  if (!backupCoreSource) {
    backupCoreSource = fs.readFileSync(path.join(__dirname, 'backup-core.js'), 'utf8');
  }
  ensureSiteProtocol('persist:stardock-' + profile.id);
  return new Promise((resolve, reject) => {
    const win = new BrowserWindow({
      show: false, width: 400, height: 300,
      webPreferences: {
        partition: 'persist:stardock-' + profile.id,
        sandbox: true, contextIsolation: true, nodeIntegration: false
      }
    });
    const timer = setTimeout(() => {
      try { win.destroy(); } catch (e) {}
      reject(new Error('完整备份存储采集超时'));
    }, 120000);
    win.webContents.once('did-finish-load', async () => {
      try {
        const out = await win.webContents.executeJavaScript(
          backupCoreSource + '\n;' + script, true);
        clearTimeout(timer);
        try { win.destroy(); } catch (e) {}
        resolve(out);
      } catch (e) {
        clearTimeout(timer);
        try { win.destroy(); } catch (_) {}
        reject(e);
      }
    });
    win.webContents.once('did-fail-load', (_e, code, desc) => {
      clearTimeout(timer);
      try { win.destroy(); } catch (_) {}
      reject(new Error('完整备份空白页加载失败 ' + code + ' ' + desc));
    });
    win.loadURL('sdock://p-' + profile.id + '/__stardock__/backup.html');
  });
}
async function dumpProfileStorage(profile) {
  return runInProfileOrigin(profile,
    'window.StarDockBackup.dumpStorage({localStorage: window.localStorage,' +
    ' indexedDB: window.indexedDB, document: document, origin: location.origin})');
}
async function restoreProfileStorage(profile, storage, cookies) {
  const report = await runInProfileOrigin(profile,
    'window.StarDockBackup.restoreStorage(' +
    JSON.stringify(storage || {}) +
    ', {localStorage: window.localStorage, indexedDB: window.indexedDB,' +
    ' document: document, origin: location.origin})');
  // Cookie 全量（含 HttpOnly）原生恢复；域不匹配的如实计数跳过
  const ses = session.fromPartition('persist:stardock-' + profile.id);
  let set = 0, skipped = 0;
  for (const c of cookies || []) {
    try {
      const host = (c.domain || ('p-' + profile.id)).replace(/^\./, '');
      const scheme = c.secure ? 'https' : 'http';
      await ses.cookies.set({
        url: scheme + '://' + host + (c.path || '/'),
        name: c.name, value: c.value == null ? '' : String(c.value),
        domain: c.domain || undefined, path: c.path || '/',
        secure: !!c.secure, httpOnly: !!c.httpOnly,
        expirationDate: c.expires ? Math.floor(c.expires / 1000)
          : (c.expirationDate || undefined),
        sameSite: c.sameSite || undefined
      });
      set++;
    } catch (e) { skipped++; }
  }
  return { storage: report, cookiesSet: set, cookiesSkipped: skipped };
}

/* ---------------- 工作区 / 批量 / 诊断 / 原生菜单 ----------------
 * 工作区只存打开的配置 id + 窗格布局（workspace.json，原子写）；
 * 恢复与否由 settings.restoreWorkspace 决定（默认关）。批量与诊断
 * 都走既有单项处理器/只读统计，不新开权限面：批量导出仍逐包明示
 * 含登录数据，诊断只报计数与体积、绝不回显 Cookie/存储的值。 */
function workspaceFile() { return path.join(dataDir(), 'workspace.json'); }
function workspaceOpts() {
  return {
    profileIds: profiles.map((p) => p.id),
    deviceIds: shared.DEVICES.map((d) => d.id)
  };
}
function readWorkspace() {
  try {
    const raw = guards.readJsonWithBak(workspaceFile(), null, 256 * 1024);
    return workspaceCore.sanitizeWorkspace(raw.value, workspaceOpts());
  } catch (e) {
    return workspaceCore.sanitizeWorkspace(null, workspaceOpts());
  }
}
function writeWorkspace(raw) {
  const clean = workspaceCore.sanitizeWorkspace(raw, workspaceOpts());
  guards.writeJsonAtomic(workspaceFile(), clean);
  return clean;
}

/* 递归统计目录文件（相对路径+大小）：跳符号链接、不跟随；
 * 文件数封顶防超大站点把诊断拖死，超限如实标 truncated。 */
const DIAG_MAX_FILES = 20000;
async function scanDirEntries(root) {
  const entries = [];
  let truncated = false;
  const walk = async (dir, rel) => {
    if (truncated) return;
    let names;
    try { names = await fs.promises.readdir(dir); } catch (e) { return; }
    for (const name of names) {
      if (entries.length >= DIAG_MAX_FILES) { truncated = true; return; }
      const full = path.join(dir, name);
      const childRel = rel ? rel + '/' + name : name;
      let st;
      try { st = await fs.promises.lstat(full); } catch (e) { continue; }
      if (st.isSymbolicLink()) continue;
      if (st.isDirectory()) await walk(full, childRel);
      else if (st.isFile()) entries.push({ path: childRel, size: st.size });
    }
  };
  await walk(root, '');
  return { entries, truncated };
}

async function profileStorageReport(profile) {
  const site = await scanDirEntries(siteDir(profile.id));
  const snaps = await scanDirEntries(path.join(profileDir(profile.id), 'versions'));
  let cookieCount = 0;
  try {
    const cookies = await session
      .fromPartition('persist:stardock-' + profile.id).cookies.get({});
    cookieCount = cookies.length; // 只计数，不回显名称/值
  } catch (e) { /* 会话未建/读取失败按 0，明示不了也不编造 */ }
  return {
    id: profile.id, name: profile.name,
    site: workspaceCore.summarizeStorage(site.entries),
    snapshots: workspaceCore.summarizeStorage(snaps.entries),
    cookieCount,
    truncated: site.truncated || snaps.truncated
  };
}

/* 单配置完整备份落盘（profiles:export 与批量导出共用同一条路） */
async function exportProfileBackupTo(profile, filePath) {
  const storage = await dumpProfileStorage(profile);
  let cookies = [];
  let cookiesComplete = true;
  try {
    cookies = await session
      .fromPartition('persist:stardock-' + profile.id).cookies.get({});
  } catch (e) {
    // Cookie 读失败绝不照标完整：清单 completeness.cookies=false，
    // 导出结果 warnings 明示用户缺了登录状态。
    cookiesComplete = false;
    logCrash('export-cookies', e);
  }
  const { buf, manifest, warnings } = fullBackup.packFullBackup(siteDir(profile.id), {
    profile: {
      id: profile.id, name: profile.name, entry: profile.entry,
      source: profile.source, createdAt: profile.createdAt,
      updatedAt: profile.updatedAt,
      permissions: profile.permissions || null,
      declared: profile.declared || null,
      granted: profile.granted || null,
      undeclared: profile.undeclared === true,
      manifestId: profile.manifestId || null,
      manifestVersion: profile.manifestVersion || null
    },
    storage, cookies, cookiesComplete, appVersion: app.getVersion(),
    sourcePlatform: 'desktop'
  });
  guards.writeFileAtomic(filePath, buf);
  return { path: filePath, bytes: buf.length, contents: manifest.contents,
    completeness: manifest.completeness, warnings };
}
function backupFileName(profile, taken) {
  const base = String(profile.name || 'stardock')
    .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '-').slice(0, 80) || 'stardock';
  let name = base + '.sdbackup.zip';
  for (let i = 2; taken.has(name.toLowerCase()); i++) {
    name = base + ' (' + i + ').sdbackup.zip';
  }
  taken.add(name.toLowerCase());
  return name;
}

/* 原生应用菜单：规格来自 workspace-core（纯数据），action 发给
 * 渲染层统一分发，role 直通 Electron 保系统行为（复制/退出等）。
 * 语言随 settings 变化重建。 */
function buildAppMenu() {
  const lang = shared.resolveLang(settings.language,
    (() => { try { return app.getLocale(); } catch (e) { return ''; } })());
  const labelOf = (key) => shared.t(lang, key);
  const labels = {
    appName: APP_NAME,
    menuFile: labelOf('menuFile'), menuEdit: labelOf('menuEdit'),
    menuView: labelOf('menuView'), menuWindow: labelOf('menuWindow'),
    menuHelp: labelOf('menuHelp'),
    'import-html': labelOf('importHtml'), 'paste-code': labelOf('pasteCode'),
    search: lang === 'en' ? 'Command palette / Search profiles'
      : '命令面板 / 搜索配置',
    settings: labelOf('settings'),
    'reload-pane': labelOf('reload'), 'rotate-pane': labelOf('rotate'),
    'add-pane': labelOf('addPane'), screenshot: labelOf('screenshot'),
    suspend: labelOf('suspend'), console: labelOf('console'),
    diagnostics: labelOf('diagnostics'), devtools: labelOf('devtools'),
    shortcuts: labelOf('shortcuts')
  };
  const toItem = (spec) => {
    if (spec.type === 'separator') return { type: 'separator' };
    if (spec.role) return { role: spec.role };
    return {
      label: spec.label,
      accelerator: spec.accelerator,
      click: () => {
        if (mainWindow && !mainWindow.isDestroyed()) {
          if (mainWindow.isMinimized()) mainWindow.restore();
          mainWindow.focus();
        }
        sendToRenderer('evt:menu', spec.action);
      }
    };
  };
  const template = workspaceCore.menuSpec(labels, process.platform)
    .map((menu) => ({ label: menu.label, submenu: menu.submenu.map(toItem) }));
  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}

/* ---------------- IPC 白名单 ---------------- */
const handlers = {
  'app:info': () => ({
    version: app.getVersion(),
    platform: process.platform,
    systemLocale: app.getLocale(),
    systemDark: nativeTheme.shouldUseDarkColors,
    guestPreloadUrl: require('url').pathToFileURL(path.join(__dirname, 'guest-preload.js')).href,
    deviceFingerprint: deviceFingerprint(),
    lanAvailable: lanAvailable()
  }),
  'settings:get': () => Object.assign({}, settings),
  'settings:set': (patch) => {
    const allowed = ['language', 'theme', 'autoReload', 'deviceName', 'defaultDevice', 'updateCheck', 'perfMode', 'perfAutoThermal', 'dismissedUpdateVersion', 'restoreWorkspace'];
    const clean = {};
    for (const k of allowed) if (k in asObj(patch)) clean[k] = patch[k];
    const prev = settings;
    settings = guards.sanitizeSettings(Object.assign({}, settings, clean), settings);
    try { saveSettings(); } catch (e) { settings = prev; throw e; }
    if (prev.language !== settings.language) {
      try { buildAppMenu(); } catch (e) { logCrash('buildAppMenu', e); }
    }
    if (prev.perfMode !== settings.perfMode ||
        prev.perfAutoThermal !== settings.perfAutoThermal) {
      // 关智能温控立即回用户档；改档立即应用运行时策略
      // （启动开关组除外，重启生效，perf:state 明示）。
      if (settings.perfAutoThermal === false) {
        perfGovernor = perfCore.governorStep(
          perfGovernor, { autoThermal: false }, Date.now());
      }
      applyPerfRuntime();
    }
    return Object.assign({}, settings);
  },
  'perf:state': () => perfStatePayload(),
  'workspace:get': () => readWorkspace(),
  'workspace:set': (raw) => writeWorkspace(raw),
  'diagnostics:get': async (arg) => {
    const id = asObj(arg).id;
    const targets = id
      ? profiles.filter((p) => p.id === id)
      : profiles.slice(0, 200);
    const storage = [];
    for (const profile of targets) {
      storage.push(await profileStorageReport(profile));
    }
    storage.sort((a, b) =>
      (b.site.bytes + b.snapshots.bytes) - (a.site.bytes + a.snapshots.bytes));
    let metrics = [];
    try { metrics = app.getAppMetrics(); } catch (e) {}
    return {
      version: app.getVersion(),
      electron: process.versions.electron || '',
      chrome: process.versions.chrome || '',
      node: process.versions.node || '',
      platform: process.platform,
      uptimeSec: Math.round(process.uptime()),
      profileCount: profiles.length,
      perf: perfStatePayload(),
      metrics: workspaceCore.summarizeMetrics(metrics),
      storage
    };
  },
  'update:check': async () => {
    // 离线缓存 + 优选线路记忆落 userData/update-cache.json：
    // 首次启动竞速测出的较快镜像下次优先；断网回上次结果。
    const cacheFile = path.join(dataDir(), 'update-cache.json');
    try {
      return await updates.checkForUpdate(app.getVersion(), {
        readCache: () => { try { return JSON.parse(fs.readFileSync(cacheFile, 'utf8')); } catch (e) { return null; } },
        writeCache: (c) => { try { guards.writeJsonAtomic(cacheFile, c); } catch (e) {} }
      });
    } catch (e) {
      return { current: app.getVersion(), latest: null, hasUpdate: false,
        error: String(e && e.message || e),
        friendly: (e && e.friendly) || netCore.friendlyNetError('update'),
        url: updates.LINKS.releases };
    }
  },
  'shell:open-github': async (key) => {
    const k = String(key || '');
    const url = Object.prototype.hasOwnProperty.call(updates.LINKS, k) ? updates.LINKS[k] : null;
    if (typeof url === 'string') return safeOpenExternal(url);
    return false;
  },
  'shell:open-url': async (url) => {
    const u = String(url || '');
    if (/^https:\/\/github\.com\/xiaoyuzhou21\/(htmlshell-ios|stardock-games)(\/|$)/.test(u)
        || /^https:\/\/xiaoyuzhou21\.github\.io\/htmlshell-ios(\/|$)/.test(u)
        || /^https:\/\/cdn\.jsdelivr\.net\/gh\/xiaoyuzhou21\/(htmlshell-ios|stardock-games)@/.test(u)) {
      return safeOpenExternal(u);
    }
    return false;
  },
  'profiles:list': () => profiles.map(publicProfile),
  'profiles:import-dialog': async (kind) => {
    if (!['zip', 'folder', 'html'].includes(kind)) throw new Error('未知导入类型');
    /* 首屏主入口「导入 HTML」的文件过滤器须含 ZIP/.stardock：
     * 用户在主入口选包时不能被过滤器挡住看不见文件。选到包走
     * 包导入管线（manifest 校验+权限确认），选 HTML 走未声明确认。 */
    const filters = kind === 'zip'
      ? [{ name: 'ZIP / StarDock 应用包', extensions: ['zip', 'stardock'] }]
      : [{ name: 'HTML / ZIP / StarDock 应用包',
           extensions: ['html', 'htm', 'zip', 'stardock'] }];
    const opts = kind === 'folder'
      ? { properties: ['openDirectory'] }
      : { properties: ['openFile'], filters };
    const res = await dialog.showOpenDialog(mainWindow, opts);
    if (res.canceled || !res.filePaths.length) return null;
    const p = res.filePaths[0];
    if (kind === 'html' && /\.(zip|stardock)$/i.test(p)) {
      const manifest = await confirmPackageImport(p);
      if (manifest === undefined) return null;
      return withDecryptionKey(manifest, p, (decryptionKey) =>
        createProfile(manifest ? manifest.name : guessNameFromPath(p),
          { kind: 'zip', path: p, confirmedManifest: manifest, decryptionKey }));
    }
    if (kind === 'zip' || kind === 'folder') {
      // 文件夹根 manifest.json 同样校验+权限确认，不因来源是目录而豁免
      const manifest = await confirmPackageImport(p,
        kind === 'folder' ? guards.peekFolderManifest(p) : undefined);
      if (manifest === undefined) return null; // 用户在权限确认取消
      return withDecryptionKey(manifest, p, (decryptionKey) =>
        createProfile(manifest ? manifest.name : guessNameFromPath(p),
          { kind, path: p, confirmedManifest: manifest, decryptionKey }));
    }
    // 裸 HTML 无 manifest：未声明权限确认后才导入
    if (!(await confirmUndeclaredImport(p))) return null;
    return createProfile(guessNameFromPath(p), { kind, path: p });
  },
  'profiles:import-path': async (arg) => {
    // arg: 路径字符串（渲染层拖放），或 {path, confirmed}（主进程已做
    // 通用/溯源确认；manifest 权限门控仍在此执行，不因 confirmed 豁免）
    const filePath = typeof arg === 'string' ? arg : arg && arg.path;
    const confirmed = !!(arg && typeof arg === 'object' && arg.confirmed);
    if (typeof filePath !== 'string' || !fs.existsSync(filePath)) throw new Error('文件不存在');
    const st = fs.statSync(filePath);
    if (st.isDirectory()) {
      // 拖放/深链的目录路径同样走根 manifest 校验+权限确认
      const manifest = await confirmPackageImport(filePath, guards.peekFolderManifest(filePath));
      if (manifest === undefined) return null; // 用户在权限确认取消
      return withDecryptionKey(manifest, filePath, (decryptionKey) =>
        createProfile(manifest ? manifest.name : guessNameFromPath(filePath),
          { kind: 'folder', path: filePath, confirmedManifest: manifest, decryptionKey }));
    }
    if (/\.(zip|stardock)$/i.test(filePath)) {
      // 带溯源信息的包先确认并显示来源；哈希不一致警告；旧包照常。
      if (!confirmed) {
        const info = inspectImportProvenance(filePath);
        if (info && info.provenance && !(await confirmProvenanceImport(filePath, info))) return null;
      }
      const manifest = await confirmPackageImport(filePath);
      if (manifest === undefined) return null; // 用户在权限确认取消
      return withDecryptionKey(manifest, filePath, (decryptionKey) =>
        createProfile(manifest ? manifest.name : guessNameFromPath(filePath),
          { kind: 'zip', path: filePath, confirmedManifest: manifest, decryptionKey }));
    }
    if (/\.html?$/i.test(filePath)) {
      if (!(await confirmUndeclaredImport(filePath))) return null;
      return createProfile(guessNameFromPath(filePath), { kind: 'html', path: filePath });
    }
    throw new Error('只支持 HTML / ZIP / .stardock 文件或文件夹');
  },
  'profiles:import-code': async (arg) => {
    const { name, code } = asObj(arg);
    if (typeof code !== 'string' || !code.trim()) throw new Error('代码为空');
    // 粘贴/剪贴板/深链 HTML 同样未声明权限：确认后才导入
    if (!(await confirmUndeclaredImport(
      name ? '粘贴内容「' + String(name).slice(0, 80) + '」' : '粘贴的 HTML 代码'))) {
      return null;
    }
    return createProfile(name || shared.t('zh', 'newProfileName'), { kind: 'code', code });
  },
  'profiles:update-site': async (id) => {
    const profile = findProfile(id);
    if (!profile) throw new Error('配置不存在');
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: ['openFile'],
      filters: [{ name: 'HTML / ZIP', extensions: ['html', 'htm', 'zip', 'stardock'] }]
    });
    if (res.canceled || !res.filePaths.length) return null;
    const p = res.filePaths[0];
    const kind = /\.(zip|stardock)$/i.test(p) ? 'zip' : 'html';
    // .stardock 包更新同样先校验 manifest+权限确认；普通 ZIP/裸 HTML
    // 更新弹未声明权限确认。取消不动旧站、旧权限集。
    let confirmedManifest = null;
    if (kind === 'zip') {
      confirmedManifest = await confirmPackageImport(p);
      if (confirmedManifest === undefined) return null;
    } else if (!(await confirmUndeclaredImport(p))) {
      return null;
    }
    // 加密包更新同样先取得授权密钥，用户取消不动旧站
    const gotKey = await obtainDecryptionKey(confirmedManifest, p);
    if (gotKey === undefined) return null;
    stopWatch(id);
    try {
      // 更新前自动快照当前版（版本回滚点）；快照失败不阻断更新，
      // 但要留日志——没有回滚点时用户应能从日志看到原因。
      try {
        profileSnapshots.createSnapshot(profileDir(id),
          { entry: profile.entry, label: '更新站点前自动快照' });
      } catch (e) { logCrash('pre-update-snapshot', e); }
      // 临时目录校验+原子替换：失败时旧站原样保留，profile 字段不动
      const entry = materializeSite(id, {
        kind, path: p, confirmedManifest,
        decryptionKey: gotKey ? gotKey.key : null
      });
      profile.entry = entry;
      profile.source = kind;
      profile.encrypted = !!(confirmedManifest && confirmedManifest.encryption);
      profile.keyId = profile.encrypted ? cryptoPkg.vaultIdOf(confirmedManifest.encryption) : null;
      applyManifestPermissions(profile, confirmedManifest);
      profile.updatedAt = Date.now();
      if (gotKey && !gotKey.fromStore) rememberDecryptionKey(gotKey.key, confirmedManifest);
      try { saveProfiles(); } catch (e) {
        // 站点已换入新版，内存与磁盘站点一致；注册表落盘失败明确报错
        throw new Error('站点已更新，但注册表保存失败：' + String(e.message || e));
      }
    } finally {
      try { startWatch(profile); } catch (e) { logCrash('startWatch', e); }
    }
    return publicProfile(profile);
  },
  'profiles:rename': (arg) => {
    const { id, name } = asObj(arg);
    const profile = findProfile(id);
    if (!profile) throw new Error('配置不存在');
    const prevName = profile.name, prevUpdated = profile.updatedAt;
    profile.name = String(name || '').trim().slice(0, 80) || profile.name;
    profile.updatedAt = Date.now();
    try { saveProfiles(); } catch (e) {
      profile.name = prevName; profile.updatedAt = prevUpdated; throw e;
    }
    return publicProfile(profile);
  },
  'profiles:delete': async (id) => {
    const profile = findProfile(id);
    if (!profile || !guards.PROFILE_ID_RE.test(id)) return false;
    stopWatch(id);
    const prev = profiles;
    profiles = profiles.filter((p) => p.id !== id);
    try { saveProfiles(); } catch (e) {
      profiles = prev;
      try { startWatch(profile); } catch (_) {}
      throw e;
    }
    const failures = await cleanupDeletedProfile(id);
    if (failures.length) {
      recordPendingDelete(id);
      throw new Error('配置已从列表移除，但数据清理未完成（' +
        failures.join('；') + '）。已记录，下次启动会自动重试清理。');
    }
    return true;
  },
  'profiles:clear-data': async (id) => {
    if (!findProfile(id) || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    const ses = session.fromPartition('persist:stardock-' + id);
    await ses.clearStorageData();
    await ses.clearCache();
    return true;
  },
  /* 版本快照 / 回滚 / 数据导出（每应用独立，见 profile-snapshots.js） */
  'profiles:snapshots': (id) => {
    if (!findProfile(id) || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    return profileSnapshots.listSnapshots(profileDir(id));
  },
  'profiles:snapshot-create': (arg) => {
    const { id, label } = asObj(arg);
    const profile = findProfile(id);
    if (!profile || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    return profileSnapshots.createSnapshot(profileDir(id),
      { entry: profile.entry, label: String(label || '手动快照').slice(0, 80) });
  },
  'profiles:snapshot-restore': (arg) => {
    const { id, snapshotId } = asObj(arg);
    const profile = findProfile(id);
    if (!profile || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    stopWatch(id);
    try {
      const r = profileSnapshots.restoreSnapshot(profileDir(id), snapshotId,
        { currentEntry: profile.entry });
      profile.entry = r.restored.entry;
      profile.updatedAt = Date.now();
      saveProfiles();
      return { restored: r.restored, savedCurrent: r.savedCurrent, profile: publicProfile(profile) };
    } finally {
      try { startWatch(profile); } catch (e) { logCrash('startWatch', e); }
    }
  },
  'profiles:snapshot-delete': (arg) => {
    const { id, snapshotId } = asObj(arg);
    if (!findProfile(id) || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    return profileSnapshots.deleteSnapshot(profileDir(id), snapshotId);
  },
  'profiles:export': async (id) => {
    // 完整备份：站点文件 + localStorage + IndexedDB + Cookie（含
    // HttpOnly）+ 配置元数据，格式见 docs/full-backup.md。
    // 包内含登录数据，导出前明示。
    const profile = findProfile(id);
    if (!profile || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    const warn = await showConfirm({
      type: 'warning', buttons: ['导出完整备份', '取消'],
      defaultId: 1, cancelId: 1,
      message: '导出「' + profile.name + '」的完整备份？',
      detail: '备份包包含站点文件、localStorage、IndexedDB、Cookie（含登录状态）' +
        '与配置元数据。拿到备份包的人可恢复你的登录状态，请妥善保管，不要随意分享。'
    });
    if (warn.response !== 0) return null;
    const res = await dialog.showSaveDialog(mainWindow, {
      defaultPath: profile.name.replace(/[\\/:*?"<>|]/g, '-') + '.sdbackup.zip',
      filters: [{ name: 'StarDock 完整备份', extensions: ['zip'] }]
    });
    if (res.canceled || !res.filePath) return null;
    return exportProfileBackupTo(profile, res.filePath);
  },
  'profiles:batch': async (arg) => {
    const { action, ids } = asObj(arg);
    const plan = workspaceCore.normalizeBatch(
      action, ids, profiles.map((p) => p.id));
    if (!plan) throw new Error('批量操作无效（动作未知或没有有效配置）');
    const ok = [], failed = [];
    if (plan.action === 'export') {
      // 与单项导出同一口径：先明示含登录数据，再选目录逐包落盘
      const warn = await showConfirm({
        type: 'warning', buttons: ['导出完整备份', '取消'],
        defaultId: 1, cancelId: 1,
        message: '导出选中 ' + plan.ids.length + ' 个配置的完整备份？',
        detail: '每个备份包都包含站点文件、localStorage、IndexedDB、' +
          'Cookie（含登录状态）与配置元数据。拿到备份包的人可恢复你的' +
          '登录状态，请妥善保管，不要随意分享。'
      });
      if (warn.response !== 0) return { action: plan.action, canceled: true, ok, failed };
      const res = await dialog.showOpenDialog(mainWindow, {
        properties: ['openDirectory', 'createDirectory']
      });
      if (res.canceled || !res.filePaths.length) {
        return { action: plan.action, canceled: true, ok, failed };
      }
      const taken = new Set(
        fs.readdirSync(res.filePaths[0]).map((n) => n.toLowerCase()));
      for (const id of plan.ids) {
        const profile = findProfile(id);
        try {
          const out = await exportProfileBackupTo(profile,
            path.join(res.filePaths[0], backupFileName(profile, taken)));
          ok.push({ id, path: out.path, bytes: out.bytes,
            warnings: out.warnings || [] });
        } catch (e) {
          failed.push({ id, error: String(e && e.message || e) });
        }
      }
      return { action: plan.action, ok, failed,
        unknown: plan.unknown, truncated: plan.truncated };
    }
    // snapshot / clear-data / delete 复用单项处理器（同一校验与清理路）
    const single = {
      snapshot: (id) => handlers['profiles:snapshot-create']({ id, label: '批量快照' }),
      'clear-data': (id) => handlers['profiles:clear-data'](id),
      delete: (id) => handlers['profiles:delete'](id)
    }[plan.action];
    for (const id of plan.ids) {
      try {
        const r = await single(id);
        if (r === false) throw new Error('配置不存在');
        ok.push({ id });
      } catch (e) {
        failed.push({ id, error: String(e && e.message || e) });
      }
    }
    return { action: plan.action, ok, failed,
      unknown: plan.unknown, truncated: plan.truncated };
  },
  'profiles:import-backup': async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: ['openFile'],
      filters: [{ name: 'StarDock 完整备份', extensions: ['zip'] }]
    });
    if (res.canceled || !res.filePaths.length) return null;
    const buf = fs.readFileSync(res.filePaths[0]);
    const manifest = fullBackup.inspectFullBackup(buf);
    if (!manifest) throw new Error('不是星坞完整备份包（backup.json 缺失或不合法）');
    const c = manifest.contents || {};
    const confirm = await showConfirm({
      type: 'warning', buttons: ['恢复为新配置', '取消'],
      defaultId: 1, cancelId: 1,
      message: '从完整备份恢复「' + (manifest.profile.name || '未命名') + '」？',
      detail: '来源平台 ' + manifest.sourcePlatform + '，导出于 ' +
        new Date(manifest.exportedAt).toLocaleString() + '。\n' +
        '站点文件 ' + c.siteFiles + ' 个，localStorage ' +
        c.localStorageEntries + ' 条，IndexedDB ' + c.indexedDBDatabases +
        ' 库/' + c.indexedDBRecords + ' 条，Cookie ' + c.cookies + ' 个（含登录状态）。\n' +
        '将新建配置恢复，不覆盖现有配置；只恢复你自己导出的可信备份。'
    });
    if (confirm.response !== 0) return null;
    const staging = path.join(dataDir(), 'backup-restore-' + Date.now().toString(36));
    try {
      const { storage, cookies } = fullBackup.unpackFullBackup(buf, staging);
      const created = createProfile(manifest.profile.name || '恢复的备份',
        { kind: 'folder', path: staging });
      const profile = findProfile(created.id);
      if (manifest.profile.entry &&
          fs.existsSync(path.join(siteDir(profile.id), manifest.profile.entry))) {
        profile.entry = manifest.profile.entry;
      }
      if (Array.isArray(manifest.profile.permissions)) {
        profile.permissions = manifest.profile.permissions.slice();
        profile.declared = manifest.profile.declared || null;
        profile.granted = manifest.profile.granted || null;
        profile.undeclared = manifest.profile.undeclared === true;
        profile.manifestId = manifest.profile.manifestId || null;
        profile.manifestVersion = manifest.profile.manifestVersion || null;
      }
      saveProfiles();
      let report;
      try {
        report = await restoreProfileStorage(profile, storage, cookies);
      } catch (e) {
        // 站点已恢复为新配置；存储恢复失败如实回报告（含回滚结果），
        // 不假装全量恢复成功，也不删掉已恢复的站点。
        report = { error: String((e && e.message) || e),
          storage: (e && e.report) || null,
          cookiesSet: 0, cookiesSkipped: (cookies || []).length };
      }
      return { profile: publicProfile(profile), report };
    } finally {
      try { fs.rmSync(staging, { recursive: true, force: true }); } catch (e) {}
    }
  },
  'profiles:open-folder': async (id) => {
    if (!findProfile(id) || !guards.PROFILE_ID_RE.test(String(id || ''))) throw new Error('配置不存在');
    await shell.openPath(siteDir(id));
    return true;
  },
  'screenshot:save': async (arg) => {
    const { dataUrl, suggestedName } = asObj(arg);
    if (typeof dataUrl !== 'string' || dataUrl.length > 40 * 1024 * 1024) throw new Error('截图数据无效');
    const m = /^data:image\/png;base64,(.+)$/.exec(dataUrl);
    if (!m) throw new Error('截图数据无效');
    const safeName = path.basename(String(suggestedName || 'stardock-screenshot'))
      .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '_').slice(0, 80) || 'stardock-screenshot';
    const res = await dialog.showSaveDialog(mainWindow, {
      defaultPath: safeName + '.png',
      filters: [{ name: 'PNG', extensions: ['png'] }]
    });
    if (res.canceled || !res.filePath) return null;
    guards.writeFileAtomic(res.filePath, Buffer.from(m[1], 'base64'));
    return res.filePath;
  },
  /* ---- LAN ---- */
  'lan:snapshot': () => lanSnapshot(),
  'lan:host': async (arg) => {
    const { roomName, encOnly, template, allowApprove, profileId } = asObj(arg);
    const inst = ensureLan();
    if (!inst) return lanSnapshot();
    const room = String(roomName || settings.deviceName + ' 的星坞');
    const social = require('./lan-social');
    const hostOpts = template
      ? social.templateHostOpts(String(template), { encOnly: encOnly === true })
      : { encOnly: encOnly === true };
    if (allowApprove !== undefined) hostOpts.allowApprove = allowApprove === true;
    const result = await inst.host(room, hostOpts);
    if (result) {
      try {
        const ip = typeof devpush.lanIp === 'function' ? devpush.lanIp() : '127.0.0.1';
        result.inviteLink = social.buildInviteLink({
          host: ip, port: result.port, code: result.code, room,
          secret: result.secret, template: result.template || undefined,
        });
        lanInviteLink = result.inviteLink;
      } catch (e) { lanInviteLink = ''; }
    }
    if (result && result.code) lanCode = String(result.code);
    else if (result && result.pairingCode) lanCode = String(result.pairingCode);
    // 房主二维码：stardock://join?host&port&code&room&s=<128-bit 秘密>（扫码=已验证加密）
    lanQrSvg = '';
    if (result && result.secret && result.port && typeof devpush.qrSvg === 'function') {
      try {
        const ip = typeof devpush.lanIp === 'function' ? devpush.lanIp() : '127.0.0.1';
        const joinUrl = 'stardock://join?host=' + encodeURIComponent(ip) +
          '&port=' + result.port +
          '&code=' + encodeURIComponent(lanCode) +
          '&room=' + encodeURIComponent(room) +
          '&s=' + encodeURIComponent(String(result.secret));
        lanQrSvg = devpush.qrSvg(joinUrl, 5);
      } catch (e) { lanQrSvg = ''; } // 二维码生成失败不阻塞建房（配对码兜底）
    }
    syncLanSnapshot();
    /* 房间绑建房时宿主指定的应用（当前打开的 lan 配置）；
     * 未指定则留待首个声明 lan 的发送方认领。 */
    if (lanState.connected) setLanBoundProfileId(profileId || null);
    return lanSnapshot();
  },
  'lan:discover': async () => {
    const inst = ensureLan();
    if (!inst) return [];
    const rooms = await inst.discover();
    return Array.isArray(rooms) ? rooms : [];
  },
  'lan:join': async (arg) => {
    const { room, host, port, code, secret, role, approve, profileId } = asObj(arg);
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
    await inst.join({
      host: targetHost, port: targetPort, code: String(code || ''),
      role: role || undefined, approve: approve === true,
      secret: typeof secret === 'string' && secret ? secret : undefined,
    });
    syncLanSnapshot();
    if (lanState.connected) setLanBoundProfileId(profileId || null);
    return lanSnapshot();
  },
  'lan:approve': (arg) => {
    const { requestId, trust } = asObj(arg);
    return !!(lan && lan.approveJoin(String(requestId || ''), { trust: trust !== false }));
  },
  'lan:deny': (arg) => {
    const { requestId } = asObj(arg);
    return !!(lan && lan.denyJoin(String(requestId || '')));
  },
  'lan:set-role': (arg) => {
    const { peerId, role } = asObj(arg);
    return !!(lan && lan.setRole(String(peerId || ''), String(role || 'player')));
  },
  'lan:set-approve': (arg) => {
    const { on } = asObj(arg);
    return !!(lan && lan.setAllowApprove(on === true));
  },
  'lan:record': (arg) => {
    const { on } = asObj(arg);
    if (!lan) return null;
    if (on) return lan.startRecording();
    const rec = lan.stopRecording();
    return rec ? lan.exportReplay(rec) : null;
  },
  'lan:leave': async () => {
    if (lan && typeof lan.leave === 'function') await lan.leave();
    lanState = { connected: false, role: 'none', state: 'idle', reconnecting: false, room: '', selfId: settings.deviceId, peerCount: 0, encMode: null, encVerified: false, encOnly: false };
    lanPeers = []; lanCode = ''; lanQrSvg = ''; lanInviteLink = ''; lanBoundProfileId = null;
    return lanSnapshot();
  },
  'lan:send': async (arg) => {
    const { data, to, profileId, guestContentsId } = asObj(arg);
    // 页面发 LAN 须该配置声明 lan；未声明内容默认拒绝（宿主 UI 建房/
    // 加入是用户操作，不受此限，但页面收发消息受限）。
    if (!guards.profileAllowsPermission(findProfile(profileId), 'lan')) {
      throw new Error('未声明局域网联机权限，已拒绝发送');
    }
    /* 身份绑定：发送方 guest 必须仍停留在该配置源（导航到
     * 远程页后桥失效），且必须是房间绑定的那个应用；未绑定
     * 时首个合格发送方认领房间。tier 同步下沉到此。 */
    if (!guestBridgeVerified(profileId, guestContentsId)) {
      throw new Error('页面已离开本应用源，局域网桥已失效');
    }
    if (!identity.lanBoundAllows(lanBoundProfileId, profileId)) {
      throw new Error('局域网房间已绑定其它应用，已拒绝发送');
    }
    const generation = guestGenerationOf(guestContentsId);
    const stillValid = () =>
      guestStillValid(profileId, guestContentsId, generation);
    if (!(await ensureTierApproval(findProfile(profileId), 'lan',
        stillValid)) || !stillValid() ||
        !identity.lanBoundAllows(lanBoundProfileId, profileId)) {
      throw new Error('局域网联机权限未获批准');
    }
    if (!lanBoundProfileId) setLanBoundProfileId(profileId);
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
  'skill:open-repo': async (id) => {
    const sk = skillCenter.builtinById(String(id || ''));
    if (!sk) return false;
    return safeOpenExternal(skillCenter.repoSkillUrl(sk.id));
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
    settings.lastProjectPath = dpProjectPath;
    try { saveSettings(); } catch (e) { logCrash('devpushPick:saveSettings', e); }
    const pkg = devpush.packProject(dpProjectPath, { author: settings.deviceName, sharedBy: settings.deviceName });
    if (settings.devPushHot) dpSetHot(true);
    return { path: dpProjectPath, name: pkg.name, size: pkg.buffer.length, manifest: pkg.manifest };
  },
  'devpush:discover': async () => devpush.discoverPhones(2500),
  'devpush:send': async (arg) => {
    const { host, port, path: projectPath } = asObj(arg);
    if (projectPath) {
      const pp = String(projectPath);
      if (!fs.existsSync(pp)) throw new Error('项目路径不存在');
      dpProjectPath = pp;
    }
    if (!dpProjectPath && settings.lastProjectPath) dpProjectPath = settings.lastProjectPath;
    const target = host ? { host: String(host), port: Number(port) } : settings.lastPhone;
    if (!target || !target.host || !Number.isInteger(target.port) ||
        target.port < 1 || target.port > 65535) {
      throw new Error('先搜索或手动输入手机 IP:端口');
    }
    loadLanModule();
    if (isPrivateLanAddress && !isPrivateLanAddress(target.host)) {
      throw new Error('只能发送到局域网地址');
    }
    return dpSendTo(target, false);
  },
  'devpush:qr': async () => {
    if (!dpProjectPath && settings.lastProjectPath) dpProjectPath = settings.lastProjectPath;
    if (!dpProjectPath) throw new Error('先选择项目');
    if (dpQr) { try { dpQr.close(); } catch (e) {} dpQr = null; }
    const pkg = devpush.packProject(dpProjectPath, { author: settings.deviceName, sharedBy: settings.deviceName });
    dpQr = await devpush.serveOnce(pkg, 600000);
    try {
      return { qrSvg: devpush.qrSvg(dpQr.qrText, 5), expiresAt: dpQr.expiresAt, name: pkg.name };
    } catch (e) {
      try { dpQr.close(); } catch (_) {}
      dpQr = null;
      throw e;
    }
  },
  'devpush:hot': (arg) => ({ hot: dpSetHot(asObj(arg).enabled) }),
  /* 导出 .stardock 包文件。加密分发为作者自愿选项、默认关（普通
   * 分享不变）：勾选时生成 AES-256-GCM 加密包 + .key 密钥文件
   * （0600，单独选保存位置并提示与包分开发送），两者都选好才
   * 写盘，取消任一不留半成品。密钥码不回传渲染层。 */
  'devpush:export': async (arg) => {
    const encrypt = asObj(arg).encrypt === true;
    if (!dpProjectPath && settings.lastProjectPath) dpProjectPath = settings.lastProjectPath;
    if (!dpProjectPath) throw new Error('先选择项目');
    const pkg = devpush.packProject(dpProjectPath, {
      author: settings.deviceName, sharedBy: settings.deviceName,
      encrypt: encrypt ? true : false
    });
    const safeName = String(pkg.name || 'stardock')
      .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '_').slice(0, 80) || 'stardock';
    const res = await dialog.showSaveDialog(mainWindow, {
      title: encrypt ? '保存加密包' : '保存应用包',
      defaultPath: safeName + '.stardock',
      filters: [{ name: 'StarDock 应用包', extensions: ['stardock'] }]
    });
    if (res.canceled || !res.filePath) return null;
    let keyPath = null;
    if (encrypt) {
      const keyRes = await dialog.showSaveDialog(mainWindow, {
        title: '单独保存密钥文件 .key',
        message: '密钥文件请单独保存、与包分开发送；同发等于没加密，丢失无法恢复。',
        defaultPath: res.filePath.replace(/\.stardock$/i, '') + '.key',
        filters: [{ name: '星坞密钥文件', extensions: ['key'] }]
      });
      if (keyRes.canceled || !keyRes.filePath) return null;
      if (path.resolve(keyRes.filePath) === path.resolve(res.filePath)) {
        throw new Error('密钥文件不能与包文件保存在同一路径，请另选位置单独保存 .key');
      }
      keyPath = keyRes.filePath;
      // 先写密钥（0600 原子写）再写包：包写失败时删掉孤儿密钥，
      // 不留半成品，也不截断用户原有文件
      guards.writeFileAtomic(keyPath, pkg.encryption.keyFile, { mode: 0o600 });
    }
    try {
      guards.writeFileAtomic(res.filePath, pkg.buffer);
    } catch (e) {
      if (keyPath) { try { fs.rmSync(keyPath, { force: true }); } catch (_) {} }
      throw e;
    }
    return {
      path: res.filePath, keyPath, encrypted: encrypt,
      keyId: encrypt ? pkg.encryption.keyId : null,
      distributionId: encrypt ? pkg.encryption.distributionId : null,
      name: pkg.name
    };
  }
};

handlers['catalog:import'] = async (arg) => {
  /* 官方精选走白名单+镜像竞速；第三方订阅源放行完整确认流：
   * 公网 https + sha256 必填强制比对 + 确认框明示非官方来源
   * 主机 + 导入前权限确认（profiles:import-path），安全校验
   * 不因放行而降级（guards.catalogImportPlan）。 */
  const plan = guards.catalogImportPlan(arg);
  const { official, sha256: sha, size, name } = plan;
  const u = new URL(plan.url);
  const r = await showConfirm({ type: official ? 'question' : 'warning',
    buttons: ['导入并打开', '取消'],
    defaultId: 0, cancelId: 1,
    message: '导入' + (official ? '精选' : '第三方精选') + '「' + name + '」？',
    detail: official
      ? '将下载 .stardock 包并校验 SHA256，导入前仍会确认权限。'
      : '来源主机：' + plan.host + '（第三方源，未经官方审核）。' +
        '将下载 .stardock 包并校验 SHA256，导入前仍会确认权限；' +
        '哈希只证明包与该源目录登记一致，不证明内容安全。' });
  if (r.response !== 0) return null;
  /* 已下载包离线缓存：按 sha256 存 userData/catalog-cache/，
   * 命中先复验大小+哈希再用（缓存被改过就删掉重下），断网可重装。
   * 淘汰：最多 20 件 / 256MB，最久未用先删。 */
  const cacheDir = path.join(dataDir(), 'catalog-cache');
  const cacheFile = path.join(cacheDir, sha + '.stardock');
  const verifyBuf = (buf) => {
    if (size != null && buf.length !== size) return 'size';
    return crypto.createHash('sha256').update(buf).digest('hex') === sha ? 'ok' : 'hash';
  };
  let buf = null;
  try {
    const cached = fs.readFileSync(cacheFile);
    if (verifyBuf(cached) === 'ok') {
      buf = cached;
      try { const now = new Date(); fs.utimesSync(cacheFile, now, now); } catch (e) {}
    } else { try { fs.rmSync(cacheFile, { force: true }); } catch (e) {} }
  } catch (e) {}
  if (!buf) {
    /* 多源竞速下载：镜像优先 hedged 发出，慢/失败自动切换备用
     * 线路，首个大小+SHA256 双校验通过的胜出；整轮失败退避重试。
     * 流式封顶防超大响应撑爆内存（每条线路各自封顶）。 */
    const cap = Math.min(guards.CATALOG_MAX_BYTES,
      size != null ? size : guards.CATALOG_MAX_BYTES);
    const prefFile = path.join(dataDir(), 'update-cache.json');
    let pref = null;
    try { pref = (JSON.parse(fs.readFileSync(prefFile, 'utf8')) || {}).pref || null; } catch (e) {}
    const candidates = official
      ? netCore.orderByPref(netCore.mirrorCandidates(u.href), pref)
      : [u.href];
    let sawHashMismatch = false;
    try {
      const won = await netCore.raceWithRetry(candidates, async (cand, signal) => {
        try {
          return await guards.downloadCapped(fetch, cand, {
            cap, sha256: sha, size, signal,
            validateUrl: (next) => {
              const nu = new URL(next);
              if (nu.protocol !== 'https:' || nu.username || nu.password ||
                  guards.isPrivateHost(nu.hostname)) {
                throw new Error('下载重定向到不安全地址，已拒绝导入');
              }
              return true;
            }
          });
        } catch (e) {
          if (/SHA256|大小校验/.test(String(e && e.message || e))) {
            sawHashMismatch = true;
          }
          throw e;
        }
      }, { staggerMs: 2500, timeoutMs: 60000, rounds: 2 });
      buf = won.value;
    } catch (e) {
      throw new Error(sawHashMismatch
        ? 'SHA256 校验失败，已取消导入（下载到的包与目录登记不一致，可能被换过，请稍后从精选重新导入）'
        : netCore.friendlyNetError('package'));
    }
    try {
      guards.writeFileAtomic(cacheFile, buf, { mode: 0o600 });
      const entries = fs.readdirSync(cacheDir)
        .filter((f) => /^[0-9a-f]{64}\.stardock$/.test(f))
        .map((f) => { const st = fs.statSync(path.join(cacheDir, f));
          return { key: f, size: st.size, at: st.mtimeMs }; });
      for (const f of netCore.cacheEvictions(entries, 20, 256 * 1024 * 1024)) {
        try { fs.rmSync(path.join(cacheDir, f), { force: true }); } catch (e) {}
      }
    } catch (e) {}
  }
  // 随机临时目录 + wx 创建：可预测路径会被预置符号链接写穿。
  const tmpDir = fs.mkdtempSync(path.join(app.getPath('temp'),
    'stardock-catalog-'));
  const tmp = path.join(tmpDir, 'package.stardock');
  try {
    fs.writeFileSync(tmp, buf, { flag: 'wx' });
    return await handlers['profiles:import-path'](tmp);
  } finally {
    try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch (e) {}
  }
};

/* 内容能力 API（window.StarDock，guest-preload 注入）：宿主渲染层转发，
 * 此处做最终校验。keepAwake 按窗格 key 记账，关窗格时渲染层发 off 释放；
 * share 桌面降级为复制文案；openExternal 只放行 http/https。 */
const keepAwakeBlockers = new Map(); // key -> powerSaveBlocker id
const CAP_ACTION_PERM = {
  notify: 'notifications', secureGet: 'secureStore',
  secureSet: 'secureStore', secureRemove: 'secureStore',
  pickFile: 'files', saveFile: 'files', pickMedia: 'photos',
  clipboardRead: 'clipboard', clipboardWrite: 'clipboard',
  discoverLAN: 'lan', backgroundSyncRegister: 'backgroundSync',
  backgroundSyncUnregister: 'backgroundSync',
  backgroundSyncList: 'backgroundSync',
  backgroundSyncPending: 'backgroundSync'
};
function secureStoreFile() {
  return path.join(dataDir(), 'secure-store.json');
}
function readSecureStore() {
  try {
    const raw = JSON.parse(fs.readFileSync(secureStoreFile(), 'utf8'));
    return raw && typeof raw === 'object' ? raw : {};
  } catch (e) { return {}; }
}
function writeSecureStore(store) {
  guards.writeJsonAtomic(secureStoreFile(), store);
}
function safeStorageUsable() {
  try {
    if (!safeStorage.isEncryptionAvailable()) return false;
    if (typeof safeStorage.getSelectedStorageBackend === 'function' &&
        safeStorage.getSelectedStorageBackend() === 'basic_text') return false;
    return true;
  } catch (e) { return false; }
}

/* ---- 后台同步（主进程常驻调度）+ 小组件小窗 ----
 * 桌面无系统级周期任务 API 给普通应用：调度在主进程跑，
 * 关主窗口后托盘常驻继续触发；可选登录时隐藏启动
 * （register 的 runAtLogin，用户显式要求才设置）。从托盘
 * 退出后不再触发，下次启动逾期补跑一次。状态落
 * userData/background-sync.json。 */
let bgState = { registrations: [], pending: [], widget: null };
let bgTimer = null;
let tray = null;
let widgetWindow = null;
let quitting = false;
function bgStateFile() {
  return path.join(dataDir(), 'background-sync.json');
}
function loadBgState() {
  try {
    bgState = bgSync.sanitizeState(
      JSON.parse(fs.readFileSync(bgStateFile(), 'utf8')));
  } catch (e) {
    bgState = { registrations: [], pending: [], widget: null };
  }
}
function saveBgState() {
  try { guards.writeJsonAtomic(bgStateFile(), bgState); }
  catch (e) { logCrash('saveBgState', e); }
}
function backgroundActive() {
  return bgState.registrations.length > 0 ||
    !!(bgState.widget && bgState.widget.open);
}
function ensureTray() {
  if (tray || !backgroundActive()) return;
  try {
    tray = new Tray(path.join(__dirname, 'assets', 'icon.png'));
    tray.setToolTip(APP_NAME);
    tray.setContextMenu(Menu.buildFromTemplate([
      { label: '打开星坞', click: () => openMainWindow(null) },
      { label: '关闭小组件小窗', click: () => closeWidgetWindow() },
      { type: 'separator' },
      { label: '退出星坞（后台同步随之停止）',
        click: () => { quitting = true; app.quit(); } }
    ]));
    tray.on('click', () => openMainWindow(null));
  } catch (e) { logCrash('tray', e); tray = null; }
}
function maybeDestroyTray() {
  if (tray && !backgroundActive()) {
    try { tray.destroy(); } catch (e) {}
    tray = null;
  }
}
function openMainWindow(profileId) {
  if (!mainWindow || mainWindow.isDestroyed()) {
    createWindow();
    if (profileId) {
      mainWindow.webContents.once('did-finish-load', () => {
        sendToRenderer('evt:open-profile', { profileId });
      });
    }
    return;
  }
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.show();
  mainWindow.focus();
  if (profileId) sendToRenderer('evt:open-profile', { profileId });
}
async function fireSyncRegistration(reg, now) {
  let status = 'fired';
  if (reg.url) {
    const profile = findProfile(reg.profileId);
    const allowed = profile && (decisionCache ? decisionCache.networkAllowed : guards.permCore.networkAllowed)(
      profile, reg.url, profile.userAllowlist);
    if (!allowed) {
      status = 'denied';
    } else {
      const ctrl = new AbortController();
      const timer = setTimeout(() => ctrl.abort(), 10000);
      try {
        const res = await fetch(reg.url, {
          method: 'GET', redirect: 'manual', signal: ctrl.signal,
          headers: { 'User-Agent': 'StarDock-Sync' }
        });
        status = 'http-' + res.status;
        try { await res.arrayBuffer(); } catch (e) {}
      } catch (e) { status = 'error'; }
      finally { clearTimeout(timer); }
    }
  }
  bgSync.advance(reg, now, status);
  const event = { profileId: reg.profileId, tag: reg.tag,
    firedAt: now, source: 'desktop', status };
  bgState.pending.push(event);
  if (bgState.pending.length > 64) {
    bgState.pending = bgState.pending.slice(-64);
  }
  saveBgState();
  sendToRenderer('evt:sync', event);
}
let bgFiring = false;
async function checkDueSync() {
  if (bgFiring) return;
  const online = (() => {
    try { return net.isOnline(); } catch (e) { return true; }
  })();
  const due = bgSync.dueRegistrations(
    bgState.registrations, Date.now(), online);
  if (!due.length) return;
  bgFiring = true;
  try {
    for (const reg of due) await fireSyncRegistration(reg, Date.now());
  } finally { bgFiring = false; }
}
let bgSyncStarted = false;
function restartBgTimer() {
  if (!bgSyncStarted) return; // startBackgroundSync 前改档不提前起调度
  if (bgTimer) { clearInterval(bgTimer); bgTimer = null; }
  // 间隔按生效档：性能 15s / 均衡 30s / 节能 120s（节能档后台
  // 同步最迟约 2 分钟触发，resume 时仍立即补查）。
  bgTimer = setInterval(() => {
    checkDueSync().catch((e) => logCrash('checkDueSync', e));
  }, perfResolved().policy.bgSyncIntervalMs);
}
function startBackgroundSync() {
  bgSyncStarted = true;
  loadBgState();
  // 旧版 profile.syncTags（登记派发）迁移为常驻调度注册。
  let migrated = false;
  for (const profile of profiles) {
    for (const tag of profile.syncTags || []) {
      const exists = bgState.registrations.some((r) =>
        r.profileId === profile.id && r.tag === tag);
      if (!exists) {
        const reg = bgSync.sanitizeRegistration(
          { tag }, profile.id, Date.now());
        if (reg) { bgState.registrations.push(reg); migrated = true; }
      }
    }
    if (profile.syncTags && profile.syncTags.length) {
      profile.syncTags = [];
      migrated = true;
    }
  }
  if (migrated) {
    saveBgState();
    try { saveProfiles(); } catch (e) {}
  }
  ensureTray();
  if (bgState.widget && bgState.widget.open) showWidgetWindow();
  restartBgTimer();
  try {
    powerMonitor.on('resume', () => {
      checkDueSync().catch((e) => logCrash('checkDueSync', e));
    });
  } catch (e) {}
  // 启动即补查逾期任务（关机/退出期间错过的只补跑一次）。
  checkDueSync().catch((e) => logCrash('checkDueSync', e));
}
function showWidgetWindow() {
  const widget = bgState.widget;
  if (!widget) return false;
  const html = bgSync.widgetHtml(widget);
  if (widgetWindow && !widgetWindow.isDestroyed()) {
    widgetWindow.loadURL('data:text/html;charset=utf-8,' +
      encodeURIComponent(html)).catch(() => {});
    widgetWindow.show();
    return true;
  }
  widgetWindow = new BrowserWindow({
    width: 320, height: 150, frame: false, resizable: false,
    alwaysOnTop: true, skipTaskbar: true, title: '星坞小组件',
    x: widget.x == null ? undefined : widget.x,
    y: widget.y == null ? undefined : widget.y,
    backgroundColor: '#0A0F24',
    icon: path.join(__dirname, 'assets', 'icon.png'),
    webPreferences: {
      contextIsolation: true, nodeIntegration: false, sandbox: true,
      backgroundThrottling: perfResolved().policy.backgroundThrottling
    }
  });
  const win = widgetWindow;
  win.setAlwaysOnTop(true, 'floating');
  win.loadURL('data:text/html;charset=utf-8,' +
    encodeURIComponent(html)).catch(() => {});
  win.webContents.on('will-navigate', (event, url) => {
    event.preventDefault();
    if (url.startsWith('stardock-widget://close')) {
      closeWidgetWindow();
    } else if (url.startsWith('stardock-widget://open')) {
      const w = bgState.widget;
      if (w && /^https?:\/\//i.test(w.url || '')) {
        safeOpenExternal(w.url);
      } else if (w) {
        openMainWindow(w.profileId || null);
      }
    }
  });
  win.on('moved', () => {
    if (win.isDestroyed() || !bgState.widget) return;
    const [x, y] = win.getPosition();
    bgState.widget.x = x;
    bgState.widget.y = y;
    saveBgState();
  });
  win.on('closed', () => {
    if (widgetWindow === win) widgetWindow = null;
  });
  ensureTray();
  return true;
}
function closeWidgetWindow() {
  if (bgState.widget) {
    bgState.widget.open = false;
    saveBgState();
  }
  if (widgetWindow && !widgetWindow.isDestroyed()) {
    widgetWindow.close();
  }
  widgetWindow = null;
  maybeDestroyTray();
}

handlers['capability:action'] = async (arg) => {
  const a = asObj(arg);
  const payload = asObj(a.payload);
  const profile = findProfile(a.profileId);
  const fail = { ok: false, result: false };
  const done = (result) => ({ ok: result !== false, result });
  /* 身份绑定（profile+origin+frame）：除释放 keepAwake 外，
   * 所有能力都要求发送方 guest 仍停留在该配置的 sdock 源主
   * 框架；导航到远程页后桥失效，远程默认无桥。 */
  const releasingKeepAwake = a.action === 'keepAwake' && !payload.on;
  if (!releasingKeepAwake &&
      !guestBridgeVerified(a.profileId, a.guestContentsId)) {
    return fail;
  }
  /* Generation + nonce binding: capture the guest's navigation
   * generation now; every await below (tier prompt, file dialog)
   * re-verifies it before executing, and the renderer re-verifies
   * generation+origin before sending the nonce-bearing reply. */
  const generation = guestGenerationOf(a.guestContentsId);
  const stillValid = () => releasingKeepAwake ||
    guestStillValid(a.profileId, a.guestContentsId, generation);
  if (a.action === 'hostInfo') {
    return done({ appVersion: app.getVersion(),
      permissions: profile ? guards.effectivePermissions(profile) : [] });
  }
  if (a.action === 'permissionState') {
    if (!profile) return fail;
    const core = guards.permCore;
    const out = {};
    for (const perm of core.PERMISSIONS) {
      out[perm] = !core.declaredOf(profile).includes(perm) ? 'undeclared'
        : core.allows(profile, perm) ? 'granted' : 'denied';
    }
    return done(out);
  }
  if (a.action === 'authorize') {
    const perm = String(payload.perm || '');
    if (!profile || !guards.permCore.isKnown(perm)) return fail;
    return (await ensureTierApproval(profile, perm, stillValid)) &&
      stillValid() ? done(true) : fail;
  }
  const perm = CAP_ACTION_PERM[a.action];
  if (perm) {
    /* tier 下沉：不信任页面先调 authorize，执行前主进程裁决
     * （once/session 宿主确认）；未声明/已撤销直接拒绝。 */
    if (!profile ||
        !(await ensureTierApproval(profile, perm, stillValid)) ||
        !stillValid()) {
      return fail;
    }
    logAccess(profile, { type: 'use', perm, result: 'allow' });
  }
  if (a.action === 'keepAwake') {
    const key = String(a.key || 'default').slice(0, 120);
    if (payload.on) {
      if (!keepAwakeBlockers.has(key)) {
        keepAwakeBlockers.set(key, powerSaveBlocker.start('prevent-display-sleep'));
      }
      return done(powerSaveBlocker.isStarted(keepAwakeBlockers.get(key)));
    }
    const id = keepAwakeBlockers.get(key);
    if (id !== undefined) {
      keepAwakeBlockers.delete(key);
      if (powerSaveBlocker.isStarted(id)) powerSaveBlocker.stop(id);
    }
    return done(true);
  }
  if (a.action === 'share') {
    // 桌面 share 降级为写剪贴板，归 clipboard 权限（同旧口径），
    // tier 同样下沉裁决。
    if (!profile ||
        !(await ensureTierApproval(profile, 'clipboard', stillValid)) ||
        !stillValid()) {
      return fail;
    }
    const parts = [payload.title, payload.text, payload.url]
      .map((v) => String(v || '').trim()).filter(Boolean);
    if (!parts.length) return fail;
    if (payload.url && !/^https?:\/\//i.test(String(payload.url))) return fail;
    clipboard.writeText(parts.join('\n').slice(0, 4000));
    return done(true);
  }
  if (a.action === 'openExternal') {
    const u = String(payload.url || '');
    if (!/^https?:\/\//i.test(u) || u.length > 2048) return fail;
    return done(await safeOpenExternal(u));
  }
  if (a.action === 'notify') {
    const title = String(payload.title || '').slice(0, 120);
    if (!title || !Notification.isSupported()) return fail;
    new Notification({ title,
      body: String(payload.body || '').slice(0, 500) }).show();
    return done(true);
  }
  if (a.action === 'secureGet' || a.action === 'secureSet' ||
      a.action === 'secureRemove') {
    /* safeStorage 不可用（Linux basic_text 等）时如实拒绝，绝不明文落盘 */
    if (!safeStorageUsable()) return fail;
    const key = profile.id + '\u0000' + String(payload.key || '').slice(0, 128);
    const store = readSecureStore();
    if (a.action === 'secureGet') {
      if (!store[key]) return done(null);
      try {
        return done(safeStorage.decryptString(
          Buffer.from(store[key], 'base64')));
      } catch (e) { return fail; }
    }
    if (a.action === 'secureSet') {
      store[key] = safeStorage.encryptString(
        String(payload.value || '').slice(0, 8192)).toString('base64');
    } else {
      delete store[key];
    }
    try { writeSecureStore(store); } catch (e) { return fail; }
    return done(true);
  }
  if (a.action === 'pickFile' || a.action === 'pickMedia') {
    const isMedia = a.action === 'pickMedia';
    const filters = isMedia
      ? [{ name: '图片/视频', extensions: payload.kind === 'video'
          ? ['mp4', 'mov', 'webm', 'mkv']
          : payload.kind === 'image'
            ? ['png', 'jpg', 'jpeg', 'gif', 'webp', 'heic']
            : ['png', 'jpg', 'jpeg', 'gif', 'webp', 'heic', 'mp4', 'mov', 'webm'] }]
      : [{ name: '全部文件', extensions: ['*'] }];
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: payload.multiple
        ? ['openFile', 'multiSelections'] : ['openFile'],
      filters
    });
    if (res.canceled || !res.filePaths.length) return fail;
    if (!stillValid()) return fail; // navigated during the dialog
    const out = [];
    for (const filePath of res.filePaths.slice(0, 16)) {
      const st = fs.statSync(filePath);
      if (st.size > 10 * 1024 * 1024) return fail; // 桥内回传上限
      const mime = isMedia && /\.(mp4|mov|webm|mkv)$/i.test(filePath)
        ? 'video/mp4' : isMedia ? 'image/*' : 'application/octet-stream';
      out.push({ name: path.basename(filePath), size: st.size,
        type: mime, lastModified: st.mtimeMs,
        dataUrl: 'data:' + mime + ';base64,' +
          fs.readFileSync(filePath).toString('base64') });
    }
    return done(out);
  }
  if (a.action === 'saveFile') {
    const name = String(payload.name || 'download').slice(0, 200)
      .replace(/[\\/:*?"<>|]/g, '_');
    const m = /^data:[^;,]*;base64,([A-Za-z0-9+/=]+)$/
      .exec(String(payload.dataUrl || ''));
    if (!m) return fail;
    const data = Buffer.from(m[1], 'base64');
    if (data.length > 50 * 1024 * 1024) return fail;
    const res = await dialog.showSaveDialog(mainWindow,
      { defaultPath: name });
    if (res.canceled || !res.filePath) return fail;
    if (!stillValid()) return fail; // navigated during the dialog
    guards.writeFileAtomic(res.filePath, data);
    return done(true);
  }
  if (a.action === 'clipboardRead') return done(clipboard.readText());
  if (a.action === 'clipboardWrite') {
    clipboard.writeText(String(payload.text || '').slice(0, 8192));
    return done(true);
  }
  if (a.action === 'addShortcut') {
    const title = String(payload.title || '').slice(0, 60)
      .replace(/[\\/:*?"<>|]/g, '_');
    const url = /^https?:\/\//i.test(String(payload.url || ''))
      ? String(payload.url).slice(0, 2048)
      : 'stardock://open?profile=' + encodeURIComponent(profile ? profile.id : '');
    if (!title) return fail;
    const desktopDir = app.getPath('desktop');
    try {
      if (process.platform === 'win32') {
        return done(shell.writeShortcutLink(
          path.join(desktopDir, title + '.lnk'), 'create',
          { target: process.execPath, args: url, description: title }));
      }
      if (process.platform === 'darwin') {
        guards.writeFileAtomic(path.join(desktopDir, title + '.webloc'),
          '<?xml version="1.0" encoding="UTF-8"?>\n' +
          '<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" ' +
          '"http://www.apple.com/DTDs/PropertyList-1.0.dtd">\n' +
          '<plist version="1.0"><dict><key>URL</key><string>' +
          url.replace(/&/g, '&amp;').replace(/</g, '&lt;') +
          '</string></dict></plist>\n');
        return done(true);
      }
      guards.writeFileAtomic(path.join(desktopDir, title + '.desktop'),
        '[Desktop Entry]\nType=Link\nName=' + title + '\nURL=' + url + '\n');
      return done(true);
    } catch (e) { return fail; }
  }
  if (a.action === 'discoverLAN') {
    /* 页面只见净化后的 peers/state 摘要：配对码、邀请链接、
     * 二维码、secret、peer 地址绝不进内容页。只有房间已绑定且
     * 正是本应用时才披露房间名/成员；未绑定或绑定他应用一律回
     * 空摘要（与无房间不可区分，不做存在性 oracle，也不让首个
     * 探测的应用认领/探知房间）。 */
    try {
      const snap = lanSnapshot();
      const bound = !!(profile && lanBoundProfileId &&
        lanBoundProfileId === profile.id);
      if (!bound || !snap.state || !snap.state.connected) {
        return done(identity.sanitizeLanSnapshotForGuest(
          { state: { connected: false }, peers: [] }));
      }
      // 先剥离敏感字段再净化：双保险，净化口径将来漂移也不泄码/secret
      return done(identity.sanitizeLanSnapshotForGuest(
        { state: snap.state, peers: snap.peers }));
    } catch (e) { return fail; }
  }
  if (a.action === 'updateWidget') {
    /* 桌面小组件 = 置顶小窗：内容页推送标题/文字，点「打开」
     * 直达推送配置（或推送的 http(s) 链接），位置记住。 */
    if (!profile) return fail;
    const title = String(payload.title || '').slice(0, 60);
    const text = String(payload.text || '').slice(0, 200);
    if (!title && !text) return fail;
    const url = String(payload.url || '');
    if (url && !/^https?:\/\//i.test(url)) return fail;
    const prev = bgState.widget || {};
    bgState.widget = { profileId: profile.id, title, text,
      url: url.slice(0, 2048),
      x: prev.x == null ? null : prev.x,
      y: prev.y == null ? null : prev.y, open: true };
    saveBgState();
    return done(showWidgetWindow());
  }
  if (a.action === 'backgroundSyncRegister') {
    if (!profile) return fail;
    const reg = bgSync.sanitizeRegistration(payload, profile.id,
      Date.now());
    if (!reg) return fail;
    if (reg.url && !(decisionCache ? decisionCache.networkAllowed : guards.permCore.networkAllowed)(
        profile, reg.url, profile.userAllowlist)) return fail;
    bgState.registrations = bgState.registrations.filter((r) =>
      !(r.profileId === reg.profileId && r.tag === reg.tag));
    bgState.registrations.push(reg);
    saveBgState();
    if (reg.runAtLogin &&
        (process.platform === 'darwin' ||
         process.platform === 'win32')) {
      try {
        app.setLoginItemSettings(
          { openAtLogin: true, openAsHidden: true });
      } catch (e) { logCrash('setLoginItemSettings', e); }
    }
    ensureTray();
    if (!bgTimer) startBackgroundSync();
    return done(true);
  }
  if (a.action === 'backgroundSyncUnregister') {
    if (!profile) return fail;
    const tag = bgSync.cleanTag(payload.tag);
    const before = bgState.registrations.length;
    bgState.registrations = bgState.registrations.filter((r) =>
      !(r.profileId === profile.id && r.tag === tag));
    if (bgState.registrations.length === before) return fail;
    saveBgState();
    maybeDestroyTray();
    return done(true);
  }
  if (a.action === 'backgroundSyncList') {
    if (!profile) return fail;
    return done(bgState.registrations
      .filter((r) => r.profileId === profile.id)
      .map((r) => Object.assign({}, r, {
        runAtLoginEffective: !!r.runAtLogin &&
          (process.platform === 'darwin' ||
           process.platform === 'win32')
      })));
  }
  if (a.action === 'backgroundSyncPending') {
    if (!profile) return fail;
    const mine = bgState.pending.filter(
      (e) => e.profileId === profile.id);
    bgState.pending = bgState.pending.filter(
      (e) => e.profileId !== profile.id);
    saveBgState();
    return done(mine.map((e) => {
      const copy = Object.assign({}, e);
      delete copy.profileId;
      return copy;
    }));
  }
  return fail;
};
/* 细粒度权限管理（渲染层权限区）：开关/时效/撤销/日志/域名放行 */
handlers['permissions:get'] = (id) => {
  const profile = findProfile(id);
  if (!profile) throw new Error('配置不存在');
  return permissionDetail(profile);
};
handlers['permissions:set'] = (arg) => {
  const { id, perm, granted, tier } = asObj(arg);
  const profile = findProfile(id);
  const core = guards.permCore;
  if (!profile || !core.isKnown(perm)) throw new Error('参数无效');
  if (!core.declaredOf(profile).includes(perm)) {
    throw new Error('未声明的权限不可开启');
  }
  if (typeof granted === 'boolean') {
    profile.granted = Object.assign({}, core.grantedOf(profile),
      { [perm]: granted });
    logAccess(profile, { type: granted ? 'grant' : 'revoke', perm,
      result: granted ? 'allow' : 'deny' });
  }
  if (core.TIERS.includes(tier)) {
    profile.tiers = Object.assign({}, profile.tiers, { [perm]: tier });
    const approved = sessionApproved.get(profile.id);
    if (approved) approved.delete(perm);
  }
  saveProfiles();
  return permissionDetail(profile);
};
handlers['permissions:revoke'] = (arg) => {
  const { id, scope, perm } = asObj(arg);
  const profile = findProfile(id);
  if (!profile) throw new Error('配置不存在');
  profile.granted = guards.permCore.revoke(profile, scope, perm);
  sessionApproved.delete(profile.id);
  logAccess(profile, { type: 'revoke', perm: perm || undefined,
    detail: String(scope || 'app') });
  saveProfiles();
  return permissionDetail(profile);
};
handlers['permissions:restore'] = (id) => {
  const profile = findProfile(id);
  if (!profile) throw new Error('配置不存在');
  profile.granted = guards.permCore.restoreGranted(profile);
  logAccess(profile, { type: 'grant', detail: 'restore' });
  saveProfiles();
  return permissionDetail(profile);
};
handlers['permissions:log-clear'] = (id) => {
  const profile = findProfile(id);
  if (!profile) throw new Error('配置不存在');
  profile.accessLog = [];
  logAccess(profile, { type: 'revoke', detail: 'log cleared' });
  saveProfiles();
  return permissionDetail(profile);
};
handlers['permissions:global-revoke-sensitive'] = () => {
  let count = 0;
  for (const profile of profiles) {
    profile.granted = guards.permCore.revoke(profile, 'sensitive');
    sessionApproved.delete(profile.id);
    logAccess(profile, { type: 'revoke', detail: 'global sensitive' });
    count++;
  }
  saveProfiles();
  return count;
};
handlers['permissions:user-allow-host'] = (arg) => {
  const { id, host } = asObj(arg);
  const profile = findProfile(id);
  const list = guards.permCore.normalizeAllowlist([host]);
  if (!profile || !list) throw new Error('域名无效');
  profile.userAllowlist = Array.from(new Set(
    (profile.userAllowlist || []).concat(list))).slice(0, 64);
  logAccess(profile, { type: 'grant', perm: 'network', host: list[0] });
  saveProfiles();
  return permissionDetail(profile);
};
handlers['clipboard:write'] = (text) => {
  const t = String(text || '');
  if (!t || t.length > 8192) throw new Error('复制内容为空或过长');
  clipboard.writeText(t);
  return true;
};

function registerIpc() {
  for (const [channel, fn] of Object.entries(handlers)) {
    ipcMain.handle(channel, async (event, arg) => {
      if (!mainWindow || event.sender !== mainWindow.webContents) {
        throw new Error('IPC sender not allowed');
      }
      /* 发送者 frame 必须是主窗口本机 renderer 文件：远程页
       * 即使 somehow 进了主窗口也拿不到 IPC。 */
      const frameUrl = event.senderFrame && event.senderFrame.url;
      let frameOk = false;
      try {
        const u = new URL(String(frameUrl || ''));
        frameOk = u.protocol === 'file:' &&
          decodeURIComponent(u.pathname) ===
            path.join(__dirname, 'renderer', 'index.html');
      } catch (e) {}
      if (!frameOk) throw new Error('IPC sender frame not allowed');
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
    // 按条目读取算哈希，大包不整包驻留内存；加密包对密文校验完整性
    return provenance.inspectPackageFile(filePath);
  }catch(e){ return null; }
}
async function confirmProvenanceImport(filePath, info){
  const r=await dialog.showMessageBox(mainWindow,{
    type:info.hashOk===false?'warning':'question',
    buttons:['导入并打开','取消'],defaultId:0,cancelId:1,
    message:'导入到星坞？',
    detail:String(filePath)+'\n\n'+provenance.formatProvenanceDetail(info)});
  return r.response===0;
}

/* 快捷导入：深链/打开方式/全局快捷键，导入前确认，不静默安装。
 * whenReady/loadState 之前触发的先入队，建窗后再处理，避免注册表被覆盖/事件丢失。 */
function showConfirm(opts) {
  if (mainWindow && !mainWindow.isDestroyed()) return dialog.showMessageBox(mainWindow, opts);
  return dialog.showMessageBox(opts);
}
async function confirmImportPath(filePath) {
  if (skillCenter.isSkillFileName(filePath)) { handleSkillFile(filePath); return; }
  if (!stateReady) { pendingOpenActions.push(() => confirmImportPath(filePath)); return; }
  if (!filePath || !fs.existsSync(filePath)) return;
  try {
    // 应用包（根 manifest.json）以权限确认弹窗为确认，不再叠加通用确认；
    // manifest 非法在此直接报错拒绝。普通文件/文件夹由 import-path 弹
    // 未声明权限确认（其内再窥视一次，确认期间被换成带 manifest 的包/
    // 文件夹时仍会补弹权限确认，落盘复验兜底拒绝未确认的 manifest）。
    const st = fs.statSync(filePath);
    if (st.isDirectory()) {
      const peeked = guards.peekFolderManifest(filePath);
      if (peeked) {
        const manifest = await confirmPackageImport(filePath, peeked);
        if (manifest === undefined) return;
        const prof = await withDecryptionKey(manifest, filePath, (decryptionKey) =>
          createProfile(manifest.name,
            { kind: 'folder', path: filePath, confirmedManifest: manifest, decryptionKey }));
        if (prof) sendToRenderer('quick-imported', prof);
        return;
      }
    } else if (/\.(zip|stardock)$/i.test(filePath) && st.isFile()) {
      const peeked = guards.peekStardockManifest(filePath);
      if (peeked) {
        const manifest = await confirmPackageImport(filePath, peeked);
        if (manifest === undefined) return;
        const prof = await withDecryptionKey(manifest, filePath, (decryptionKey) =>
          createProfile(manifest.name,
            { kind: 'zip', path: filePath, confirmedManifest: manifest, decryptionKey }));
        if (prof) sendToRenderer('quick-imported', prof);
        return;
      }
    }
    const prof = await handlers['profiles:import-path'](filePath);
    if (prof) sendToRenderer('quick-imported', prof);
  } catch (e) { dialog.showErrorBox('导入失败', String(e.message || e)); }
}
async function handleDeepLink(raw) {
  if (!stateReady) { pendingOpenActions.push(() => handleDeepLink(raw)); return; }
  try {
    const u = new URL(String(raw));
    if (u.protocol !== 'stardock:') return;
    const sk = skillCenter.parseSkillDeepLink(String(raw));
    if (sk) { emitSkillEvent('evt:skill-open', { id: sk.id }); return; }
    if (u.hostname === 'import') {
      /* 与 iOS 同口径：sha256=/size= 钉扎畸形整链拒绝并弹窗说明，
       * 不静默丢弃；下载流式封顶 64MB 并强制比对钉扎，确认弹窗
       * 明示来源，下载后仍走 profiles:import-path 权限确认。 */
      const plan = guards.parseDeepLinkImport(String(raw));
      if (!plan) return;
      if (plan.kind === 'text') {
        const prof = await handlers['profiles:import-code'](
          { name: plan.name, code: plan.text });
        if (prof) sendToRenderer('quick-imported', prof);
        return;
      }
      const target = new URL(plan.url);
      const r = await showConfirm({ type: 'question', buttons: ['下载并导入', '取消'],
        defaultId: 0, cancelId: 1,
        message: '从深链导入' + (plan.name ? '「' + plan.name + '」' : '') + '？',
        detail: '来源（' + target.protocol.replace(':', '').toUpperCase() +
          '）：' + target.origin + '\n' + plan.url.slice(0, 300) +
          (target.protocol === 'http:'
            ? '\n⚠️ 这是明文 HTTP 链接（非 HTTPS 加密传输），内容可能被途中篡改；只导入可信来源。'
            : '') +
          (plan.sha256 ? '\n带 SHA256 完整性钉扎，下载后强制比对。' : '') +
          '\n下载重定向会逐跳复核：跳入本机/局域网或由 HTTPS 降级 HTTP 一律拒绝。' +
          '\n下载后仍会确认包权限，不会静默安装。' });
      if (r.response !== 0) return;
      const buf = await guards.downloadCapped(fetch, plan.url, {
        cap: guards.CATALOG_MAX_BYTES,
        sha256: plan.sha256, size: plan.size,
        validateUrl: (next) => {
          const nu = new URL(next);
          if (!/^https?:$/.test(nu.protocol) || nu.username || nu.password) {
            throw new Error('下载重定向到不安全地址，已拒绝导入');
          }
          /* 重定向目标逐跳复核：初始为公网时禁跳入本机/局域网
           * （初始即局域网的扫码链只许留在同一主机）；HTTPS
           * 降级 HTTP 一律拒绝并明示，不静默跟随。 */
          const initialPrivate = guards.isPrivateHost(target.hostname);
          if (guards.isPrivateHost(nu.hostname) &&
              (!initialPrivate || nu.hostname !== target.hostname)) {
            throw new Error('下载重定向跳入本机/局域网地址，已拒绝导入');
          }
          if (target.protocol === 'https:' && nu.protocol === 'http:') {
            throw new Error('下载重定向由 HTTPS 降级为明文 HTTP，已拒绝导入');
          }
          return true;
        }
      });
      const tmpDir = fs.mkdtempSync(path.join(app.getPath('temp'),
        'stardock-deeplink-'));
      const tmp = path.join(tmpDir, 'package.' + plan.ext);
      try {
        fs.writeFileSync(tmp, buf, { flag: 'wx' });
        const prof = await handlers['profiles:import-path'](tmp);
        if (prof) sendToRenderer('quick-imported', prof);
      } finally {
        try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch (e) {}
      }
      return;
    }
    if (u.hostname === 'join') {
      sendToRenderer('quick-join', { host: u.searchParams.get('host') || '', port: u.searchParams.get('port') || '', code: u.searchParams.get('code') || '', room: u.searchParams.get('room') || '' });
    }
  } catch (e) {
    logCrash('handleDeepLink', e);
    // 畸形深链/下载校验失败要让用户看见原因，不只进日志
    try { dialog.showErrorBox('深链导入失败', String((e && e.message) || e)); } catch (_) {}
  }
}
function scanArgv(argv) {
  for (const a of argv || []) {
    if (/^stardock:\/\//i.test(a)) handleDeepLink(a).catch((e) => logCrash('scanArgv', e));
    else if (/\.(stardock-skill|stardock|zip|html?)$/i.test(a) && fs.existsSync(a)) {
      confirmImportPath(a).catch((e) => logCrash('scanArgv', e));
    }
  }
}

/* ---------------- 生命周期 ---------------- */
let quitCleanupDone = false;
let quitCleanupPromise = null;
/* 退出落盘：等 LAN bye/mDNS goodbye、关 QR/热同步、flush 各 partition 存储、
 * 注册表/设置 fsync 落盘；整体 3s 超时兜底，绝不无限挂住退出。 */
function runQuitCleanup() {
  if (quitCleanupPromise) return quitCleanupPromise;
  const work = (async () => {
    for (const id of Array.from(watchers.keys())) stopWatch(id);
    dpStopHotWatcher();
    if (dpQr) { try { dpQr.close(); } catch (e) {} dpQr = null; }
    if (lan && typeof lan.leave === 'function') {
      try { await lan.leave(); } catch (e) { logCrash('quit:lanLeave', e); }
    }
    const flushes = [];
    try { flushes.push(Promise.resolve(session.defaultSession.flushStorageData())); } catch (e) {}
    for (const profile of profiles) {
      try {
        flushes.push(Promise.resolve(
          session.fromPartition('persist:stardock-' + profile.id).flushStorageData()));
      } catch (e) {}
    }
    await Promise.allSettled(flushes);
    try { saveProfiles(); } catch (e) { logCrash('quit:saveProfiles', e); }
    try { saveSettings(); } catch (e) { logCrash('quit:saveSettings', e); }
  })();
  quitCleanupPromise = Promise.race([
    work,
    new Promise((r) => setTimeout(r, 3000))
  ]).catch((e) => logCrash('quitCleanup', e));
  return quitCleanupPromise;
}

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', (_e, argv) => {
    scanArgv(argv);
    if (mainWindow && !mainWindow.isDestroyed()) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
    }
  });
  app.on('open-file', (e, p) => { e.preventDefault(); confirmImportPath(p).catch((err) => logCrash('open-file', err)); });
  app.on('open-url', (e, u) => { e.preventDefault(); handleDeepLink(u).catch((err) => logCrash('open-url', err)); });
  if (process.defaultApp) {
    if (process.argv.length >= 2) app.setAsDefaultProtocolClient('stardock', process.execPath, [path.resolve(process.argv[1])]);
  } else app.setAsDefaultProtocolClient('stardock');
  app.whenReady().then(async () => {
    try { loadState(); } catch (e) {
      // loadState 内部已降级；走到这里说明更深层故障，留痕后继续建窗。
      // 内存状态不可信：degraded 禁回写，退出时绝不用空表覆盖原注册表。
      logCrash('loadState', e);
      stateDegraded.profiles = true;
      stateDegraded.settings = true;
      loadWarnings.push('启动数据加载异常（' + String(e.message || e) + '），已以空配置继续且不会覆盖原数据文件。');
      profiles = [];
    }
    registerIpc();
    try { buildAppMenu(); } catch (e) { logCrash('buildAppMenu', e); }
    createWindow();
    retryPendingDeletes().catch((e) => logCrash('retryPendingDeletes', e));
    // 生效档运行时策略（后台节流/采样器/同步间隔）+ 系统热状态
    // 与电源变化即时采样，不等下一个采样周期。
    try { applyPerfRuntime(); } catch (e) { logCrash('applyPerfRuntime', e); }
    try {
      powerMonitor.on('thermal-state-change', () => samplePerf());
      powerMonitor.on('on-battery', () => samplePerf());
      powerMonitor.on('on-ac', () => samplePerf());
    } catch (e) {}
    // 性能档空闲预热 LAN 模块（129KB 解析移出首次打开联机面板的
    // 关键路径）；均衡/节能保持懒加载，冷启动不付这个成本。
    if (perfResolved().effectiveMode === 'performance') {
      setImmediate(() => { try { loadLanModule(); } catch (e) {} });
    }
    try { startBackgroundSync(); }
    catch (e) { logCrash('startBackgroundSync', e); }
    // auto 主题跟随系统变化（日落切换等），推给渲染层即时重绘
    nativeTheme.on('updated', () => {
      sendToRenderer('evt:theme', { systemDark: nativeTheme.shouldUseDarkColors });
    });
    // 文件监听延后到首帧之后分批建立（每 tick 4 个），配置再多
    // 也不在冷启动一次性递归 watch 全部目录堵住主进程。
    const watchQueue = profiles.slice();
    const startWatchBatch = () => {
      for (const profile of watchQueue.splice(0, 4)) {
        try { startWatch(profile); } catch (e) { logCrash('startWatch', e); }
      }
      if (watchQueue.length) setImmediate(startWatchBatch);
    };
    setImmediate(startWatchBatch);
    try {
      globalShortcut.register('CommandOrControl+Shift+I', async () => {
        try {
          const t = clipboard.readText().trim();
          if (!t) return;
          if (fs.existsSync(t)) return confirmImportPath(t);
          // import-code 内弹未声明权限确认
          const prof = await handlers['profiles:import-code']({ name: '剪贴板导入', code: t });
          if (prof) sendToRenderer('quick-imported', prof);
        } catch (e) {
          logCrash('globalShortcut', e);
          dialog.showErrorBox('导入失败', String(e.message || e));
        }
      });
    } catch (e) { logCrash('globalShortcutRegister', e); }
    stateReady = true;
    scanArgv(process.argv.slice(1));
    while (pendingOpenActions.length) {
      const action = pendingOpenActions.shift();
      try { await action(); } catch (e) { logCrash('pendingOpenAction', e); }
    }
    if (loadWarnings.length) {
      showConfirm({
        type: 'warning', buttons: ['知道了'], defaultId: 0,
        message: '数据已自动恢复', detail: loadWarnings.join('\n')
      }).catch(() => {});
      loadWarnings.length = 0;
    }
    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
      else if (mainWindow && !mainWindow.isDestroyed()) mainWindow.focus();
    });
  }).catch((e) => {
    logCrash('whenReady', e);
    try { dialog.showErrorBox(APP_NAME + ' 启动失败', String(e.message || e)); } catch (_) {}
    app.quit();
  });
  app.on('window-all-closed', () => {
    // 后台同步/小窗活跃时托盘常驻，不随主窗口关闭退出；
    // 从托盘「退出」或无后台任务时才真正退出。
    if (process.platform !== 'darwin' &&
        (quitting || !backgroundActive())) app.quit();
  });
  app.on('will-quit', () => { try { globalShortcut.unregisterAll(); } catch (e) {} });
  app.on('before-quit', (event) => {
    quitting = true;
    if (quitCleanupDone) return;
    event.preventDefault();
    runQuitCleanup().finally(() => {
      quitCleanupDone = true;
      app.quit();
    });
  });
}
