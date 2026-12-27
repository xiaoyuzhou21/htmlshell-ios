// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * guards.js — 主进程崩溃防护纯逻辑层（无 Electron 依赖，可单测）
 * 注册表/设置净化、JSON 原子落盘 + .bak 回退、站点导入
 * （临时目录校验 → 原子替换，失败保留旧站）与导入限额。
 */
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const zip = require('./zip.js');
const { extractZipFromFile, listEntriesFromFile, extractEntryFromFile } = zip;
const cryptoPkg = require('./crypto-package.js');
const shared = require('./shared.js');
const permCore = require('./permission-core.js');
const identity = require('./identity-core.js');

const IMPORT_LIMITS = {
  maxZipBytes: 200 * 1024 * 1024,      // ZIP/.stardock 压缩包文件本身（与 DevPush 200MB 口径对齐）
  maxHtmlBytes: 50 * 1024 * 1024,      // 单 HTML 文件
  maxCodeBytes: 10 * 1024 * 1024,      // 粘贴代码
  maxFolderBytes: 512 * 1024 * 1024,   // 文件夹导入总量（与 ZIP 解压总量上限对齐）
  maxFolderFileBytes: 256 * 1024 * 1024,
  maxFolderFiles: 10000,
  maxFolderDepth: 32
};

const PROFILE_ID_RE = /^[A-Za-z0-9_-]{1,64}$/;
const PROFILE_SOURCES = new Set(['html', 'zip', 'folder', 'code']);

/** 净化 profiles 注册表：坏条目丢弃计数，绝不整表陪葬。返回 {profiles, dropped}。 */
function sanitizeProfiles(raw) {
  const profiles = [];
  let dropped = 0;
  if (!Array.isArray(raw)) return { profiles, dropped: raw == null ? 0 : 1 };
  const seen = new Set();
  for (const p of raw) {
    if (!p || typeof p !== 'object' || Array.isArray(p)) { dropped++; continue; }
    if (typeof p.id !== 'string' || !PROFILE_ID_RE.test(p.id) || seen.has(p.id)) { dropped++; continue; }
    const entry = typeof p.entry === 'string' ? shared.sanitizeEntryPath(p.entry) : null;
    if (!entry || !/\.html?$/i.test(entry)) { dropped++; continue; }
    seen.add(p.id);
    const ts = (v) => (typeof v === 'number' && Number.isFinite(v) && v > 0 ? v : Date.now());
    profiles.push({
      id: p.id,
      name: (typeof p.name === 'string' && p.name.trim() ? p.name.trim() : '新配置').slice(0, 80),
      entry,
      source: PROFILE_SOURCES.has(p.source) ? p.source : 'html',
      // 权限集：.stardock 声明的原样保留（只留已知枚举）；无此字段的
      // 旧配置/未声明内容按未声明默认集处理（见 profileAllowsPermission），
      // 绝不因缺字段而获得更高权限。
      permissions: Array.isArray(p.permissions)
        ? KNOWN_PERMISSIONS.filter((perm) => p.permissions.includes(perm))
        : null,
      /* 细粒度权限（permission-audit.md）：declared 快照 / granted 开关 /
       * tiers 时效 / 域名白名单 / 访问日志，全部清洗后保留；旧配置缺失
       * 时由 permission-core 按迁移语义解释（granted=declared、always）。 */
      declared: permCore.normalizeList(p.declared),
      granted: sanitizeGranted(p.granted),
      tiers: sanitizeTiers(p.tiers),
      networkAllowlist: permCore.normalizeAllowlist(p.networkAllowlist),
      userAllowlist: permCore.normalizeAllowlist(p.userAllowlist) || [],
      permissionReasons: permCore.normalizeReasons(p.permissionReasons),
      manifestId: typeof p.manifestId === 'string' ? p.manifestId.slice(0, 128) : null,
      manifestVersion: typeof p.manifestVersion === 'string' ? p.manifestVersion.slice(0, 40) : null,
      accessLog: permCore.pruneLog(p.accessLog, Date.now()),
      syncTags: Array.isArray(p.syncTags)
        ? p.syncTags.filter((t) => typeof t === 'string').slice(0, 32) : [],
      /* 显式未声明标记才算未声明；permissions 缺失/损坏不得
       * 自动升级为未声明基线权限（零权限回退，见 permission-core） */
      undeclared: p.undeclared === true,
      // 官方精选加密包导入标记（密钥指纹只用于本机密钥库索引，非密钥本身）
      encrypted: p.encrypted === true,
      keyId: typeof p.keyId === 'string' && /^[0-9a-f]{16,32}$/.test(p.keyId) ? p.keyId : null,
      createdAt: ts(p.createdAt),
      updatedAt: ts(p.updatedAt)
    });
  }
  return { profiles, dropped };
}

const SETTINGS_SCHEMA = {
  language: { type: 'enum', values: ['auto', 'zh', 'en'] },
  theme: { type: 'enum', values: ['dark', 'light', 'auto'] },
  autoReload: { type: 'boolean' },
  deviceName: { type: 'string', max: 80 },
  defaultDevice: { type: 'string', max: 64 },
  deviceId: { type: 'string', max: 128 },
  updateCheck: { type: 'boolean' },
  perfMode: { type: 'enum', values: ['performance', 'balanced', 'energy'] },
  perfAutoThermal: { type: 'boolean' },
  dismissedUpdateVersion: { type: 'string', max: 32 },
  lastProjectPath: { type: 'string', max: 4096 },
  devPushHot: { type: 'boolean' },
  restoreWorkspace: { type: 'boolean' }
};

/** 净化 settings：只接受已知键且类型/长度合法，其余回退默认值。 */
function sanitizeSettings(raw, defaults) {
  const out = Object.assign({}, defaults);
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return out;
  for (const [key, rule] of Object.entries(SETTINGS_SCHEMA)) {
    if (!(key in raw)) continue;
    const v = raw[key];
    if (rule.type === 'boolean' && typeof v === 'boolean') out[key] = v;
    else if (rule.type === 'enum' && rule.values.includes(v)) out[key] = v;
    else if (rule.type === 'string' && typeof v === 'string') out[key] = v.slice(0, rule.max);
  }
  const lp = raw.lastPhone;
  if (lp && typeof lp === 'object' && !Array.isArray(lp) &&
      typeof lp.host === 'string' && lp.host.length <= 255 &&
      Number.isInteger(lp.port) && lp.port >= 1 && lp.port <= 65535) {
    out.lastPhone = { host: lp.host, port: lp.port };
    if (typeof lp.name === 'string') out.lastPhone.name = lp.name.slice(0, 80);
  } else if ('lastPhone' in raw) {
    out.lastPhone = null;
  }
  return out;
}

/* ---------------- JSON 落盘：唯一 tmp + fsync + .bak ---------------- */
function fsyncDir(dir) {
  try {
    const fd = fs.openSync(dir, 'r');
    try { fs.fsyncSync(fd); } finally { fs.closeSync(fd); }
  } catch (e) { /* Windows 等平台不支持目录 fsync，尽力而为 */ }
}
function writeFileSyncFsync(file, data) {
  const fd = fs.openSync(file, 'w');
  try {
    fs.writeFileSync(fd, data);
    fs.fsyncSync(fd);
  } finally { fs.closeSync(fd); }
}
function uniqueSuffix() {
  return process.pid + '-' + crypto.randomBytes(6).toString('hex');
}

/**
 * 原子写 JSON：tmp(唯一名)+fsync → rename → 同步刷新 .bak（同样 tmp+rename）。
 * .bak 始终是上一份完整可解析的版本；主文件损坏时可回退。
 */
function writeJsonAtomic(file, value) {
  const dir = path.dirname(file);
  fs.mkdirSync(dir, { recursive: true });
  const data = JSON.stringify(value, null, 2);
  const tmp = file + '.tmp-' + uniqueSuffix();
  try {
    writeFileSyncFsync(tmp, data);
    fs.renameSync(tmp, file);
    fsyncDir(dir);
  } catch (e) {
    try { fs.rmSync(tmp, { force: true }); } catch (_) {}
    throw e;
  }
  // 刷新 .bak 为当前版本；失败不影响主文件（.bak 仍是上一版）
  const bakTmp = file + '.bak.tmp-' + uniqueSuffix();
  try {
    writeFileSyncFsync(bakTmp, data);
    fs.renameSync(bakTmp, file + '.bak');
    fsyncDir(dir);
  } catch (e) {
    try { fs.rmSync(bakTmp, { force: true }); } catch (_) {}
  }
}


/**
 * 原子写任意文件：同目录唯一 tmp + fsync + rename + 目录 fsync。
 * 用户选定的目标文件（备份/截图/分享包/密钥）绝不直写截断——
 * 崩溃/断电时旧文件原样保留，不留半截文件。opts.mode 给密钥
 * 文件等敏感落盘（tmp 创建即该权限，rename 前再 chmod 复核）。
 */
function writeFileAtomic(file, data, opts) {
  const o = opts || {};
  const dir = path.dirname(file);
  fs.mkdirSync(dir, { recursive: true });
  const tmp = file + '.tmp-' + uniqueSuffix();
  try {
    const fd = fs.openSync(tmp, 'wx', o.mode || 0o666);
    try {
      fs.writeFileSync(fd, data);
      fs.fsyncSync(fd);
    } finally { fs.closeSync(fd); }
    if (o.mode) { try { fs.chmodSync(tmp, o.mode); } catch (e) {} }
    fs.renameSync(tmp, file);
    fsyncDir(dir);
  } catch (e) {
    try { fs.rmSync(tmp, { force: true }); } catch (_) {}
    throw e;
  }
  return file;
}

/** 私有/回环/链路本地主机判定（字面 IP + localhost 类域名）。 */
function isPrivateHost(host) {
  if (typeof host !== 'string') return false;
  let h = host.trim().toLowerCase().replace(/^\[|\]$/g, '').replace(/\.$/, '');
  if (!h) return false;
  if (h === 'localhost' || h.endsWith('.localhost') || h.endsWith('.local') ||
      h.endsWith('.internal') || h.endsWith('.home.arpa')) return true;
  if (h.startsWith('::ffff:')) h = h.slice(7);
  const v4 = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (v4) {
    const o = v4.slice(1).map(Number);
    if (o.some((n) => n > 255)) return true; // 畸形字面 IP 按不可信处理
    return o[0] === 0 || o[0] === 10 || o[0] === 127 ||
      (o[0] === 172 && o[1] >= 16 && o[1] <= 31) ||
      (o[0] === 192 && o[1] === 168) ||
      (o[0] === 169 && o[1] === 254) ||
      (o[0] === 100 && o[1] >= 64 && o[1] <= 127);
  }
  if (h.includes(':')) {
    if (h === '::1' || h === '::') return true;
    const first = parseInt(h.split(':')[0] || '0', 16);
    if (Number.isNaN(first)) return true;
    return (first & 0xfe00) === 0xfc00 || (first & 0xffc0) === 0xfe80;
  }
  return false;
}

const CATALOG_MAX_BYTES = 64 * 1024 * 1024;
function isOfficialCatalogUrl(u) {
  return ((['cdn.jsdelivr.net', 'fastly.jsdelivr.net',
        'gcore.jsdelivr.net', 'cdn.jsdmirror.com'].includes(u.hostname) &&
      u.pathname.startsWith('/gh/xiaoyuzhou21/stardock-games@')) ||
    (u.hostname === 'cdn.statically.io' &&
      u.pathname.startsWith('/gh/xiaoyuzhou21/stardock-games/')) ||
    (u.hostname === 'raw.githubusercontent.com' &&
      u.pathname.startsWith('/xiaoyuzhou21/stardock-games/')));
}
/**
 * 精选导入计划（官方 + 第三方源统一校验）：
 * - 官方：白名单主机+仓库路径（镜像竞速在 main.js）。
 * - 第三方：用户订阅源的包放行走完整确认流，但只接受公网
 *   https（无账号/非标端口/私有主机/编码穿越），sha256 必填
 *   且下载后强制比对，权限确认仍由 profiles:import-path 弹。
 * 返回 {official, url, host, name, sha256, size}；非法抛人话错误。
 */
function catalogImportPlan(arg) {
  const a = arg && typeof arg === 'object' ? arg : {};
  let u;
  try { u = new URL(String(a.url || '')); } catch (e) {
    throw new Error('精选下载地址不合法，已拒绝导入');
  }
  let decodedPath = '';
  try { decodedPath = decodeURIComponent(u.pathname); } catch (e) {}
  const pathOk = decodedPath && !decodedPath.includes('\\') &&
    !decodedPath.split('/').includes('..');
  if (u.protocol !== 'https:' || !pathOk || u.username || u.password ||
      (u.port && u.port !== '443')) {
    throw new Error('精选下载地址不合法（须为公网 https 直链），已拒绝导入');
  }
  const official = isOfficialCatalogUrl(u);
  if (!official && isPrivateHost(u.hostname)) {
    throw new Error('第三方精选包地址指向本机/局域网，已拒绝导入');
  }
  const sha = String(a.sha256 || '').trim().toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(sha)) {
    throw new Error((official ? '官方' : '第三方') +
      '精选缺 sha256（必填），已拒绝导入');
  }
  const size = a.size;
  if (size !== undefined && size !== null &&
      (!Number.isSafeInteger(size) || size <= 0 || size > CATALOG_MAX_BYTES)) {
    throw new Error('精选 size 不合法，已拒绝导入');
  }
  return {
    official, url: u.href, host: u.hostname,
    name: String(a.name || '星坞精选').slice(0, 80),
    sha256: sha, size: size == null ? null : size
  };
}

/**
 * 深链导入解析（与 iOS 口径对齐）：sha256=/size= 是完整性钉扎，
 * 畸形整链拒绝，绝不静默丢弃降级为无钉扎导入；带钉扎只接受
 * url= 公网下载（text= 内嵌/局域网链接带钉扎一律拒绝）。
 * 非 import 深链返回 null；import 但不合法抛人话错误（调用方弹窗）。
 */
function parseDeepLinkImport(raw) {
  let u;
  try { u = new URL(String(raw || '')); } catch (e) { return null; }
  if (u.protocol !== 'stardock:' || u.hostname !== 'import') return null;
  const shaParam = (u.searchParams.get('sha256') || '').trim().toLowerCase();
  let sha256 = null;
  if (shaParam) {
    if (!/^[0-9a-f]{64}$/.test(shaParam)) {
      throw new Error('stardock://import 的 sha256= 必须是 64 位十六进制哈希。链接可能被改过，已拒绝导入。');
    }
    sha256 = shaParam;
  }
  const sizeParam = (u.searchParams.get('size') || '').trim();
  let size = null;
  if (sizeParam) {
    if (!/^\d+$/.test(sizeParam)) {
      throw new Error('stardock://import 的 size= 必须是正整数字节数。链接可能被改过，已拒绝导入。');
    }
    size = Number(sizeParam);
    if (!Number.isSafeInteger(size) || size <= 0) {
      throw new Error('stardock://import 的 size= 必须是正整数字节数。链接可能被改过，已拒绝导入。');
    }
    if (size > CATALOG_MAX_BYTES) {
      throw new Error('深链文件过大（上限 64MB），已拒绝导入。');
    }
  }
  const name = (u.searchParams.get('name') || '').slice(0, 80);
  const remote = (u.searchParams.get('url') || '').trim();
  const text = u.searchParams.get('text') || u.searchParams.get('html');
  if (remote) {
    let target = null;
    try { target = remote.length <= 4096 ? new URL(remote) : null; } catch (e) {}
    const ext = target
      ? (target.pathname.match(/\.(html?|zip|stardock)$/i) || [])[1] : null;
    if (!target || !/^https?:$/.test(target.protocol) || !target.host || !ext) {
      throw new Error('stardock://import?url= 后面要跟 http/https 开头的 .zip、.stardock 或 .html 下载链接（记得对链接做 URL 编码）。');
    }
    if ((sha256 || size) && isPrivateHost(target.hostname)) {
      throw new Error('带 sha256= 的深链只接受公网下载链接，不接受局域网链接。已拒绝导入。');
    }
    return { kind: 'url', url: target.href, ext: ext.toLowerCase(),
      name, sha256, size, host: target.hostname,
      scheme: target.protocol.replace(':', ''),
      isHttp: target.protocol === 'http:',
      isPrivate: isPrivateHost(target.hostname) };
  }
  if (text) {
    if (sha256 || size) {
      throw new Error('带 sha256= 的深链必须用 url= 下载链接，不能用 text= 内嵌代码。已拒绝导入。');
    }
    return { kind: 'text', text, name: name || '快捷导入' };
  }
  throw new Error('用法：stardock://import?url=下载链接，或 stardock://import?text=HTML代码（参数值要做 URL 编码）。');
}

/**
 * 流式封顶下载：边下边计数，超 cap 立即中止（不先 arrayBuffer
 * 整包驻留再查大小）；重定向逐跳 validateUrl 复验（防跳到
 * 私有主机/降级协议）；sha256/size 钉扎下载后强制比对。
 * fetchImpl 注入便于单测；validateUrl(url)->bool 或抛错。
 */
async function downloadCapped(fetchImpl, url, opts) {
  const o = opts || {};
  const cap = o.cap || CATALOG_MAX_BYTES;
  const validate = o.validateUrl || (() => true);
  let current = String(url);
  for (let hop = 0; hop <= 5; hop++) {
    if (validate(current) === false) {
      throw new Error('下载地址未通过安全校验，已拒绝：' + current.slice(0, 200));
    }
    const res = await fetchImpl(current,
      { redirect: 'manual', signal: o.signal });
    if ([301, 302, 303, 307, 308].includes(res.status)) {
      const loc = res.headers && typeof res.headers.get === 'function'
        ? res.headers.get('location') : null;
      if (!loc) throw new Error('下载失败 ' + res.status);
      if (hop === 5) throw new Error('下载重定向过多，已拒绝导入');
      current = new URL(loc, current).href;
      continue;
    }
    if (!res.ok) throw new Error('下载失败 ' + res.status);
    const len = res.headers && typeof res.headers.get === 'function'
      ? Number(res.headers.get('content-length')) : NaN;
    if (Number.isFinite(len) && len > cap) {
      throw new Error('文件过大（上限 ' + Math.round(cap / 1048576) + 'MB）');
    }
    const chunks = [];
    let received = 0;
    if (res.body && typeof res.body[Symbol.asyncIterator] === 'function') {
      for await (const chunk of res.body) {
        received += chunk.length;
        if (received > cap) {
          throw new Error('文件过大（上限 ' + Math.round(cap / 1048576) + 'MB）');
        }
        chunks.push(Buffer.from(chunk));
      }
    } else {
      const buf = Buffer.from(await res.arrayBuffer());
      if (buf.length > cap) {
        throw new Error('文件过大（上限 ' + Math.round(cap / 1048576) + 'MB）');
      }
      chunks.push(buf);
      received = buf.length;
    }
    const buf = Buffer.concat(chunks);
    if (o.size != null && buf.length !== o.size) {
      throw new Error('大小校验失败，已取消导入（下载到的包与登记大小不一致）');
    }
    if (o.sha256) {
      const got = crypto.createHash('sha256').update(buf).digest('hex');
      if (got !== String(o.sha256).toLowerCase()) {
        throw new Error('SHA256 校验失败，已取消导入（下载到的包与登记哈希不一致，可能被换过）');
      }
    }
    return buf;
  }
  throw new Error('下载重定向过多，已拒绝导入');
}

/** 待清理删除日志净化：[{id, at}]，id 须合规、去重、限量。 */
function sanitizePendingDeletes(raw) {
  const out = [];
  const seen = new Set();
  if (!Array.isArray(raw)) return out;
  for (const e of raw) {
    const id = e && typeof e === 'object' ? e.id : e;
    if (typeof id !== 'string' || !PROFILE_ID_RE.test(id) || seen.has(id)) continue;
    seen.add(id);
    out.push({ id, at: (e && typeof e.at === 'number' && e.at > 0) ? e.at : Date.now() });
    if (out.length >= 500) break;
  }
  return out;
}

/* 注册表读取上限（与 iOS profiles.json 限读 4MiB 对齐）：userData 外部可写，
 * 超大文件不得在启动时整份读入内存；超限按损坏处理走 .bak/fallback。 */
const MAX_PROFILES_BYTES = 4 * 1024 * 1024;
const MAX_SETTINGS_BYTES = 1024 * 1024;

/**
 * 限读普通文件：fstat 先行拒绝非普通文件（FIFO 打开会永久阻塞）与超限，
 * 再按上限+1 分块读，stat 后文件长大也读不爆内存。超限抛 code=ETOOBIG。
 */
function readFileCapped(file, maxBytes) {
  // O_NONBLOCK：路径被换成 FIFO 时 open 本身不阻塞，随后 fstat 拒绝
  const fd = fs.openSync(file, fs.constants.O_RDONLY | (fs.constants.O_NONBLOCK || 0));
  try {
    const st = fs.fstatSync(fd);
    if (!st.isFile()) {
      const e = new Error('不是普通文件：' + file);
      e.code = 'ENOTFILE';
      throw e;
    }
    if (st.size > maxBytes) {
      const e = new Error('文件过大（' + st.size + ' 字节，上限 ' + maxBytes + '）：' + file);
      e.code = 'ETOOBIG';
      throw e;
    }
    const chunks = [];
    let total = 0;
    const buf = Buffer.alloc(Math.min(64 * 1024, maxBytes + 1));
    for (;;) {
      const n = fs.readSync(fd, buf, 0, buf.length, null);
      if (n === 0) break;
      total += n;
      if (total > maxBytes) {
        const e = new Error('文件过大（上限 ' + maxBytes + ' 字节）：' + file);
        e.code = 'ETOOBIG';
        throw e;
      }
      chunks.push(Buffer.from(buf.subarray(0, n)));
    }
    return Buffer.concat(chunks, total);
  } finally { fs.closeSync(fd); }
}

/**
 * 读 JSON：主文件损坏/超限 → 回退 .bak → 回退 fallback。
 * 返回 {value, source: 'main'|'bak'|'fallback'|'missing', error}
 * source='fallback' 表示主+备都不可用，调用方必须 degraded 禁止回写覆盖。
 */
function readJsonWithBak(file, fallback, maxBytes) {
  const cap = maxBytes || MAX_PROFILES_BYTES;
  let mainError = null;
  try {
    return { value: JSON.parse(readFileCapped(file, cap).toString('utf8')), source: 'main', error: null };
  } catch (e) {
    if (e && e.code === 'ENOENT') {
      // 主文件不存在但 .bak 在（例如 rename 中途断电）：仍尝试备份
      try {
        return { value: JSON.parse(readFileCapped(file + '.bak', cap).toString('utf8')), source: 'bak', error: e };
      } catch (_) {
        return { value: fallback, source: 'missing', error: null };
      }
    }
    mainError = e;
  }
  try {
    return { value: JSON.parse(readFileCapped(file + '.bak', cap).toString('utf8')), source: 'bak', error: mainError };
  } catch (_) {
    return { value: fallback, source: 'fallback', error: mainError };
  }
}

/**
 * 把损坏的主文件留一份 .bad 副本（不覆盖已有），供用户/排查找回。
 * 超限/非普通文件不整份拷贝（防内存与磁盘峰值），返回 null。
 */
function preserveCorruptFile(file, maxBytes) {
  try {
    const st = fs.lstatSync(file);
    if (!st.isFile() || st.size > (maxBytes || MAX_PROFILES_BYTES)) return null;
    const bad = file + '.bad-' + new Date().toISOString().replace(/[:.]/g, '-');
    fs.copyFileSync(file, bad, fs.constants.COPYFILE_EXCL);
    return bad;
  } catch (e) { return null; }
}

/* ---------------- 文件夹扫描/拷贝（限额 + 迭代防爆栈） ---------------- */
function isInsideOrEqual(child, parent) {
  const c = path.resolve(child);
  const p = path.resolve(parent);
  return c === p || c.startsWith(p + path.sep);
}
const SKIP_NAMES = new Set(['.DS_Store', '.git', 'node_modules']);

/**
 * 预扫描文件夹：迭代遍历（深度上限），只收普通文件，
 * 跳过符号链接与 FIFO/设备等非普通文件（打开 FIFO 会永久阻塞）。
 * 超限直接抛错，此时尚未拷贝任何文件。
 */
function scanFolder(src, limits) {
  const entries = [];
  let totalBytes = 0;
  const stack = [{ dir: src, rel: '', depth: 0 }];
  while (stack.length) {
    const { dir, rel, depth } = stack.pop();
    if (depth > limits.maxFolderDepth) throw new Error('文件夹嵌套太深（>' + limits.maxFolderDepth + ' 层）');
    for (const name of fs.readdirSync(dir)) {
      if (SKIP_NAMES.has(name)) continue;
      const full = path.join(dir, name);
      const childRel = rel ? rel + '/' + name : name;
      const st = fs.lstatSync(full);
      if (st.isSymbolicLink()) continue;
      if (st.isDirectory()) {
        stack.push({ dir: full, rel: childRel, depth: depth + 1 });
      } else if (st.isFile()) {
        if (st.size > limits.maxFolderFileBytes) throw new Error('文件过大：' + childRel);
        totalBytes += st.size;
        if (totalBytes > limits.maxFolderBytes) {
          throw new Error('文件夹总量过大（>' + Math.round(limits.maxFolderBytes / 1048576) + 'MB）');
        }
        entries.push({ rel: childRel, full, size: st.size });
        if (entries.length > limits.maxFolderFiles) {
          throw new Error('文件数量过多（>' + limits.maxFolderFiles + '）');
        }
      }
      // 非普通文件（FIFO/socket/设备）跳过，绝不打开
    }
  }
  return { entries, totalBytes };
}

function copyScannedFolder(entries, dest) {
  fs.mkdirSync(dest, { recursive: true });
  for (const e of entries) {
    // 拷贝前复查：扫描后被换成符号链接/FIFO 的不跟随、不打开
    const st = fs.lstatSync(e.full);
    if (!st.isFile()) continue;
    const target = path.join(dest, ...e.rel.split('/'));
    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.copyFileSync(e.full, target);
  }
}

/** 列出站点相对文件清单（迭代 + 上限），供挑入口。 */
function listSiteFiles(dir, limits) {
  const lim = limits || IMPORT_LIMITS;
  const out = [];
  const stack = [{ dir, rel: '', depth: 0 }];
  while (stack.length) {
    const { dir: cur, rel, depth } = stack.pop();
    if (depth > lim.maxFolderDepth) continue;
    let names;
    try { names = fs.readdirSync(cur); } catch (e) { continue; }
    for (const name of names) {
      if (name === '.DS_Store') continue;
      const full = path.join(cur, name);
      const childRel = rel ? rel + '/' + name : name;
      let st;
      try { st = fs.lstatSync(full); } catch (e) { continue; }
      if (st.isSymbolicLink()) continue;
      if (st.isDirectory()) stack.push({ dir: full, rel: childRel, depth: depth + 1 });
      else if (st.isFile()) {
        out.push(childRel);
        if (out.length > lim.maxFolderFiles) return out;
      }
    }
  }
  return out;
}

function statRegularFile(file, maxBytes, label) {
  const st = fs.statSync(file);
  if (!st.isFile()) throw new Error(label + '不是普通文件');
  if (st.size > maxBytes) {
    throw new Error(label + '过大（' + Math.round(st.size / 1048576) + 'MB，上限 ' +
      Math.round(maxBytes / 1048576) + 'MB）');
  }
  return st;
}

/* ---------------- .stardock manifest 校验（docs/stardock-package.md） ----------------
 * 口径对齐移动端：根 manifest.json 存在即按包处理——formatVersion 严格整数 1、
 * name 必填字符串、permissions 须为数组、未知权限标注不静默丢弃、entry 穿越
 * 整包拒绝；无 manifest 的普通 ZIP/文件夹 peek 返回 null，由 main.js
 * 弹未声明权限确认（默认集 network+storage，敏感能力默认拒绝）。
 * 权限确认弹窗在 main.js，导入落盘时 buildSiteIn 复验实际落盘的 manifest，
 * 并与用户确认过的那份比对（防确认期间文件被替换）；落盘有 manifest 而
 * confirmed 为 null/undefined（peek 时无 manifest、落盘前被换包，或根本
 * 未走确认）一律拒绝，须重新导入走权限确认，绝不静默放行。 */
const SUPPORTED_FORMAT_VERSION = 2; // 1=普通/.enc，2=tools 分块加密
const MAX_MANIFEST_BYTES = 256 * 1024; // 与 Android peek 上限对齐
const KNOWN_PERMISSIONS = permCore.PERMISSIONS.slice();
const PERMISSION_LABELS = {
  network: '联网', lan: '局域网联机', storage: '本地存储', camera: '相机',
  microphone: '麦克风', location: '定位', clipboard: '剪贴板',
  downloads: '下载文件', notifications: '通知', sensors: '传感器',
  bluetooth: '蓝牙', nfc: 'NFC', secureStore: '加密存储',
  backgroundSync: '后台同步', files: '文件', photos: '相册'
};
function sanitizeGranted(raw) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const out = {};
  for (const perm of KNOWN_PERMISSIONS) {
    if (typeof raw[perm] === 'boolean') out[perm] = raw[perm];
  }
  return out;
}
function sanitizeTiers(raw) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const out = {};
  for (const perm of KNOWN_PERMISSIONS) {
    if (permCore.TIERS.includes(raw[perm])) out[perm] = raw[perm];
  }
  return Object.keys(out).length ? out : null;
}
const MAX_UNKNOWN_PERMISSIONS = 32;
const MAX_UNKNOWN_PERMISSION_CHARS = 48;

/* 未声明权限（普通 ZIP/裸 HTML/粘贴/分享，无 manifest）的默认集，
 * 三端统一：只保留网页基线 network + storage（配置隔离的本地存储），
 * 敏感能力 lan/camera/microphone/location/clipboard/downloads/
 * notifications 一律默认拒绝，与 .stardock 未声明一致——无 manifest
 * 绝不比声明了权限的包权限更高。注意这不是完整沙箱：network/storage
 * 本身仍可联网请求、存数据，导入确认须如实告知（见 SECURITY.md）。 */
const UNDECLARED_DEFAULT_PERMISSIONS = ['network', 'storage'];
const SENSITIVE_PERMISSIONS = KNOWN_PERMISSIONS.filter(
  (p) => !UNDECLARED_DEFAULT_PERMISSIONS.includes(p));

/** 配置的有效权限集：已存声明集优先；缺失（旧配置/未声明）用默认集。 */
function effectivePermissions(profile) {
  return permCore.effective(profile);
}
function profileAllowsPermission(profile, perm) {
  return effectivePermissions(profile).includes(perm);
}
/**
 * 请求方身份是否恰为本配置源（纯逻辑，可单测）。
 * details.requestingUrl（request handler）/ details.securityOrigin
 * 或 details.origin（check handler）任一给出时必须精确等于
 * sdock://p-<profile.id>；远程 https、file、其它配置源、跨源
 * 子框架一律不算本配置身份。身份信息全缺失时拒绝敏感能力
 * （旧调用方须补传身份，不再默认信任 partition）。
 */
function requesterIsProfile(profile, details) {
  if (!profile || !profile.id) return false;
  const d = details || {};
  if (typeof d.requestingUrl === 'string' && d.requestingUrl) {
    return identity.isProfileOriginUrl(d.requestingUrl, profile.id);
  }
  const origin = d.securityOrigin || d.origin;
  if (typeof origin === 'string' && origin) {
    return identity.isProfileOrigin(origin, profile.id);
  }
  return false;
}

/**
 * Electron session 权限名 -> 是否放行（纯逻辑，可单测）。
 * 先绑身份：请求方不是本配置源（远程页/跨源子框架/身份缺失）
 * 时敏感能力全拒，fullscreen/pointerLock 交互基线也不给远程页
 * 借配置权限；身份成立后再按声明集裁决。media 按
 * details.mediaTypes 拆 camera/microphone；未映射的敏感类
 * （display-capture/midi/idle-detection 等）默认拒绝。
 * clipboard 两向都归 clipboard 声明。tier（once/session 宿主
 * 确认）由 main.js 在此之上再闸（decide），本函数只判身份+声明。
 */
function electronPermissionAllowed(profile, permission, details) {
  if (!requesterIsProfile(profile, details)) return false;
  const allows = (perm) => profileAllowsPermission(profile, perm);
  switch (permission) {
    case 'media': {
      const types = details && Array.isArray(details.mediaTypes)
        ? details.mediaTypes : [];
      if (!types.length) return allows('camera') && allows('microphone');
      return types.every((t) => t === 'video' ? allows('camera')
        : t === 'audio' ? allows('microphone') : false);
    }
    case 'geolocation': return allows('location');
    case 'notifications': return allows('notifications');
    case 'sensors': return allows('sensors');
    case 'bluetooth': return allows('bluetooth');
    case 'clipboard-read':
    case 'clipboard-sanitized-write': return allows('clipboard');
    case 'fullscreen':
    case 'pointerLock': return true;
    default: return false;
  }
}

/** 清洗展示文本：去控制符/双向覆盖符防确认弹窗伪装，截断不切代理对。 */
function cleanManifestText(value, maxChars) {
  if (typeof value !== 'string') return null;
  const s = value
    .replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069\ufeff]/g, '')
    .trim();
  if (!s) return null;
  let out = s.slice(0, maxChars);
  if (out.length && /[\ud800-\udbff]/.test(out[out.length - 1])) out = out.slice(0, -1);
  return out || null;
}

/** JSON 深度预扫描（字符串感知）：深嵌套在 JSON.parse 前拒绝，防爆栈。 */
function jsonDepthExceeds(text, maxDepth) {
  let depth = 0, inStr = false, esc = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (inStr) {
      if (esc) esc = false;
      else if (c === '\\') esc = true;
      else if (c === '"') inStr = false;
      continue;
    }
    if (c === '"') inStr = true;
    else if (c === '{' || c === '[') { if (++depth > maxDepth) return true; }
    else if (c === '}' || c === ']') depth--;
  }
  return false;
}

/** 点分数字版本比较；任一不可解析返回 null（不猜）。 */
function compareVersions(a, b) {
  const parse = (v) => {
    if (typeof v !== 'string' || !/^\d+(\.\d+){0,3}$/.test(v.trim())) return null;
    return v.trim().split('.').map(Number);
  };
  const pa = parse(a), pb = parse(b);
  if (!pa || !pb) return null;
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const d = (pa[i] || 0) - (pb[i] || 0);
    if (d) return d > 0 ? 1 : -1;
  }
  return 0;
}

/**
 * 解析+校验 manifest.json 文本，返回净化后的 manifest。
 * 非法一律抛错（绝不半信任导入）；错误信息面向用户。
 */
function parsePackageManifest(text) {
  if (typeof text !== 'string' || Buffer.byteLength(text, 'utf8') > MAX_MANIFEST_BYTES) {
    throw new Error('.stardock 包的 manifest.json 过大或无效，已拒绝导入');
  }
  if (jsonDepthExceeds(text, 100)) {
    throw new Error('.stardock 包的 manifest.json 嵌套过深，已拒绝导入');
  }
  let raw;
  try { raw = JSON.parse(text); } catch (e) {
    throw new Error('.stardock 包的 manifest.json 不是合法 JSON，已拒绝导入');
  }
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    throw new Error('.stardock 包的 manifest.json 格式无效，已拒绝导入');
  }
  const fv = raw.formatVersion;
  if (typeof fv !== 'number' || !Number.isInteger(fv)) {
    throw new Error('.stardock 包的 manifest 缺少合法 formatVersion，已拒绝导入');
  }
  // formatVersion=1 普通/.enc 加密包；=2 仅 tools 分块加密包
  if (fv > 2) {
    throw new Error('.stardock 包格式版本 ' + fv + ' 高于本机支持的 2，请升级星坞后再导入');
  }
  if (fv < 1) {
    throw new Error('.stardock 包的 formatVersion 无效（' + fv + '），已拒绝导入');
  }
  const name = cleanManifestText(raw.name, 80);
  if (!name) {
    throw new Error('.stardock 包的 manifest 缺少应用名称 name，已拒绝导入');
  }
  const manifest = {
    formatVersion: fv,
    id: cleanManifestText(raw.id, 128),
    name,
    version: cleanManifestText(raw.version, 40),
    author: cleanManifestText(raw.author, 80),
    description: cleanManifestText(raw.description, 500),
    entry: null,
    icon: null,
    permissions: [],
    unknownPermissions: [],
    unknownPermissionsOverflow: 0,
    lanSupported: false,
    lanRequired: false,
    networkAllowlist: permCore.normalizeAllowlist(raw.networkAllowlist),
    permissionReasons: permCore.normalizeReasons(raw.permissionReasons),
    encryption: null,
    minAppVersion: cleanManifestText(raw.minAppVersion, 40)
  };
  if (raw.entry != null) {
    const entry = typeof raw.entry === 'string' ? shared.sanitizeEntryPath(raw.entry) : null;
    if (!entry || !/\.html?$/i.test(entry)) {
      throw new Error('.stardock 包的 manifest.entry 无效（须为包内 HTML 路径），已拒绝导入');
    }
    manifest.entry = entry;
  }
  if (typeof raw.icon === 'string') manifest.icon = shared.sanitizeEntryPath(raw.icon);
  if (raw.permissions != null) {
    if (!Array.isArray(raw.permissions)) {
      throw new Error('.stardock 包的 manifest.permissions 须为字符串数组，已拒绝导入');
    }
    const known = new Set();
    const unknownSeen = new Set();
    for (const item of raw.permissions) {
      if (typeof item !== 'string') continue;
      const rawPerm = item.trim();
      const perm = KNOWN_PERMISSIONS.find(
        (k) => k.toLowerCase() === rawPerm.toLowerCase()) || rawPerm.toLowerCase();
      if (!perm) continue;
      if (KNOWN_PERMISSIONS.includes(perm)) { known.add(perm); continue; }
      if (unknownSeen.has(perm)) continue;
      unknownSeen.add(perm);
      if (manifest.unknownPermissions.length < MAX_UNKNOWN_PERMISSIONS) {
        manifest.unknownPermissions.push(perm.slice(0, MAX_UNKNOWN_PERMISSION_CHARS));
      } else {
        manifest.unknownPermissionsOverflow++;
      }
    }
    manifest.permissions = KNOWN_PERMISSIONS.filter((p) => known.has(p));
  }
  if (raw.lan && typeof raw.lan === 'object' && !Array.isArray(raw.lan)) {
    manifest.lanSupported = raw.lan.supported === true;
    manifest.lanRequired = raw.lan.required === true;
    if (manifest.lanRequired) manifest.lanSupported = true;
  }
  // 加密声明（仅官方精选包）：算法/版本非法整包拒绝，绝不降级明文导入
  manifest.encryption = cryptoPkg.parseEncryption(raw.encryption, raw);
  if (manifest.encryption && manifest.encryption.format === 'chunked' && fv !== 2) {
    throw new Error('分块加密包的 formatVersion 必须为 2，已拒绝导入');
  }
  if (manifest.encryption && manifest.encryption.format === 'enc' && fv !== 1) {
    throw new Error('.enc 加密包的 formatVersion 必须为 1，已拒绝导入');
  }
  if (!manifest.encryption && fv === 2) {
    throw new Error('formatVersion=2 仅用于加密包，此包缺少 encryption 字段，已拒绝导入');
  }
  // lan 块本身即联机声明，与 permissions 合并展示/确认
  if (manifest.lanSupported && !manifest.permissions.includes('lan')) {
    manifest.permissions = KNOWN_PERMISSIONS.filter(
      (p) => p === 'lan' || manifest.permissions.includes(p));
  }
  return manifest;
}

/**
 * 导入前窥视压缩包：根 manifest.json 存在则校验并返回 manifest，
 * 不存在返回 null（普通 ZIP）。manifest 非法/entry 不存在直接抛错拒绝。
 * 不解压整包，只读中央目录与 manifest 条目本身（限 256KiB）。
 */
function peekStardockManifest(filePath, limitsOverride) {
  const limits = Object.assign({}, IMPORT_LIMITS, limitsOverride || {});
  statRegularFile(filePath, limits.maxZipBytes, 'ZIP 文件');
  // 只读中央目录 + manifest 条目本身，大包窥视不整包驻留内存
  const { entries } = listEntriesFromFile(filePath);
  const names = new Set();
  const manifestEntries = [];
  for (const e of entries) {
    if (e.isDir) continue;
    const rel = shared.sanitizeEntryPath(e.name);
    if (rel) names.add(rel);
    if (rel === 'manifest.json') manifestEntries.push(e);
  }
  if (!manifestEntries.length) return null;
  if (manifestEntries.length > 1) {
    throw new Error('.stardock 包含重复的 manifest.json，已拒绝导入');
  }
  const manEntry = manifestEntries[0];
  if (manEntry.size > MAX_MANIFEST_BYTES) {
    throw new Error('.stardock 包的 manifest.json 过大，已拒绝导入');
  }
  const manifest = parsePackageManifest(
    extractEntryFromFile(filePath, manEntry).toString('utf8'));
  if (manifest.encryption) {
    const checked = entries.filter((e) => !e.isDir).map((e) => {
      const rel = shared.sanitizeEntryPath(e.name);
      if (!rel) throw new Error('加密包含非法路径条目，已拒绝导入：' + e.name.slice(0, 80));
      return { name: rel, size: e.size };
    });
    if (manifest.encryption.format === 'chunked') {
      // tools 分块格式：路径不变，文件须全部分类（加密/明文清单）
      cryptoPkg.validateChunkedEntries(manifest.encryption,
        checked.map((c) => c.name));
      if (manifest.entry && !names.has(manifest.entry)) {
        throw new Error('.stardock 包的入口文件不存在：' + manifest.entry + '，已拒绝导入');
      }
      return manifest;
    }
    // .enc 格式：内容条目须全部 .enc，入口按逻辑路径判定存在
    const logical = cryptoPkg.validateEncryptedEntries(checked);
    if (manifest.entry && !logical.includes(manifest.entry)) {
      throw new Error('.stardock 包的入口文件不存在：' + manifest.entry + '，已拒绝导入');
    }
    return manifest;
  }
  if (manifest.entry && !names.has(manifest.entry)) {
    throw new Error('.stardock 包的入口文件不存在：' + manifest.entry + '，已拒绝导入');
  }
  return manifest;
}

/**
 * 导入前窥视文件夹：根 manifest.json（普通文件）存在则校验并返回 manifest，
 * 不存在返回 null（普通文件夹）。符号链接/FIFO/目录形态的 manifest.json
 * 与 scanFolder/copyScannedFolder 口径一致——不跟随、不落盘，按无 manifest
 * 处理；落盘时 buildSiteIn 以 staging 实际文件为准复验，peek 后换包拦得住。
 * manifest 非法/entry 不存在（或为符号链接、落盘不会带入）直接抛错拒绝。
 */
function peekFolderManifest(dirPath) {
  const st = fs.statSync(dirPath);
  if (!st.isDirectory()) throw new Error('来源不是文件夹');
  const manPath = path.join(dirPath, 'manifest.json');
  let lst;
  try { lst = fs.lstatSync(manPath); } catch (e) {
    if (e && e.code === 'ENOENT') return null;
    throw e;
  }
  if (!lst.isFile()) return null;
  if (lst.size > MAX_MANIFEST_BYTES) {
    throw new Error('.stardock 包的 manifest.json 过大，已拒绝导入');
  }
  const manifest = parsePackageManifest(
    readFileCapped(manPath, MAX_MANIFEST_BYTES).toString('utf8'));
  if (manifest.entry) {
    // 加密包入口以 .enc 形态存在，逻辑路径判定
    const entryRel = manifest.encryption && manifest.encryption.format === 'enc'
      ? manifest.entry + cryptoPkg.ENC_SUFFIX : manifest.entry;
    const entryAbs = path.join(dirPath, ...entryRel.split('/'));
    let entryOk = false;
    try { entryOk = fs.lstatSync(entryAbs).isFile(); } catch (e) { /* 缺失 */ }
    if (!entryOk) {
      throw new Error('.stardock 包的入口文件不存在：' + manifest.entry + '，已拒绝导入');
    }
  }
  return manifest;
}

/**
 * 确认过的 manifest 与落盘实际 manifest 是否一致（权限/名称/入口任一变化
 * 即拒绝）。actual 存在而 confirmed 为 null/undefined 表示未经权限确认
 * （含 peek 为普通包、落盘前被换成带 manifest 的包），恒不一致——
 * 调用方据此拒绝导入并要求重新确认，绝不把「未确认」当「已确认无权限」。
 */
function manifestMatchesConfirmed(actual, confirmed) {
  if (!actual || !confirmed) return false;
  const key = (m) => JSON.stringify([
    m.formatVersion, m.name, m.entry,
    m.permissions, m.unknownPermissions, m.unknownPermissionsOverflow,
    m.lanSupported, m.lanRequired, m.networkAllowlist, m.permissionReasons,
    m.encryption ? [m.encryption.algorithm, m.encryption.version,
      m.encryption.format, m.encryption.keyId, m.encryption.distributionId,
      m.encryption.bindingType, m.encryption.fingerprintHash] : null
  ]);
  return key(actual) === key(confirmed);
}

/**
 * 落盘复验（zip 解压后 / 文件夹拷贝后共用）：以 staging 实际文件清单为准。
 * 无 manifest：confirmed 非空说明确认后被换包，拒绝；返回 null。
 * 有 manifest：先校验合法性，再要求 confirmed 与之完全一致——confirmed
 * 为 null/undefined（未经确认）或内容变化都拒绝，旧站不动。
 * 返回校验通过的 manifest（调用方取其 entry 优先于自动挑选）。
 */
function checkLandedManifest(staging, files, confirmed) {
  if (!files.includes('manifest.json')) {
    if (confirmed) {
      throw new Error('包内容在权限确认后发生了变化，已取消导入');
    }
    return null;
  }
  const manifest = parsePackageManifest(
    readFileCapped(path.join(staging, 'manifest.json'), MAX_MANIFEST_BYTES).toString('utf8'));
  if (!confirmed) {
    throw new Error('导入内容包含 manifest.json 声明权限，但未经权限确认，已取消导入；请重新导入并确认权限');
  }
  if (!manifestMatchesConfirmed(manifest, confirmed)) {
    throw new Error('包内容在权限确认后发生了变化，已取消导入');
  }
  if (manifest.entry && !files.includes(manifest.entry)) {
    throw new Error('.stardock 包的入口文件不存在：' + manifest.entry + '，已拒绝导入');
  }
  return manifest;
}

/* ---------------- 加密包导入解密（仅官方精选包） ----------------
 * 解密只写 staging：逐文件分块解密（store 条目直接从文件区间流式读，
 * deflate 条目先解压该条目再分块解密），AES-GCM 验签在每文件末尾；
 * 任一文件验签失败整包抛错，staging 被 materializeSite 清掉，旧站不动。
 * 无密钥抛 STARDOCK_KEY_REQUIRED（带 keyId），上层据此索要 .key/密钥码。 */
function requireDecryptionKey(manifest, source) {
  const enc = manifest && manifest.encryption;
  if (!enc) return null;
  const key = source && source.decryptionKey;
  if (!key) throw cryptoPkg.keyRequiredError(cryptoPkg.vaultIdOf(enc));
  cryptoPkg.assertKey(key);
  if (enc.format === 'enc' && enc.keyId && cryptoPkg.keyIdOf(key) !== enc.keyId) {
    throw cryptoPkg.wrongKeyError();
  }
  return key;
}

function writeDecryptedChunks(key, chunks, target) {
  const dec = cryptoPkg.createSyncDecryptor(key);
  fs.mkdirSync(path.dirname(target), { recursive: true });
  const outFd = fs.openSync(target, 'w');
  let written = 0;
  try {
    for (const chunk of chunks) {
      const out = dec.update(chunk);
      if (out.length) { fs.writeSync(outFd, out); written += out.length; }
    }
    const tail = dec.final();
    if (tail.length) { fs.writeSync(outFd, tail); written += tail.length; }
  } finally { fs.closeSync(outFd); }
  return written;
}

/** 分块记录流式解密：从 fd 的 [start,start+length) 逐记录读、验签、写盘。
 * 返回 {written, crc}（crc 为密文字节 CRC，供 ZIP 条目校验）。 */
function writeChunkedDecrypted(fd, start, length, cek, enc, rel, fileIndex, target) {
  const baseNonce = Buffer.from(enc.baseNonce, 'base64');
  fs.mkdirSync(path.dirname(target), { recursive: true });
  const outFd = fs.openSync(target, 'w');
  let written = 0;
  let crc = null;
  try {
    let pos = start;
    const end = start + length;
    let chunkIndex = 0;
    let sawRecord = false;
    while (pos < end) {
      if (end - pos < 5) throw cryptoPkg.wrongKeyError();
      const head = zip.readExactAt(fd, 5, pos);
      crc = zip.crc32(head, crc);
      const recLen = head.readUInt32BE(0);
      const flags = head[4];
      pos += 5;
      if (recLen < cryptoPkg.TAG_BYTES ||
          recLen > enc.chunkSize + cryptoPkg.TAG_BYTES || pos + recLen > end) {
        throw cryptoPkg.wrongKeyError();
      }
      const blob = zip.readExactAt(fd, recLen, pos);
      crc = zip.crc32(blob, crc);
      pos += recLen;
      const plain = cryptoPkg.decryptChunk(cek, baseNonce, enc, rel,
        fileIndex, chunkIndex, flags, blob, pos === end);
      if (plain.length) { fs.writeSync(outFd, plain); written += plain.length; }
      chunkIndex++;
      sawRecord = true;
    }
    if (!sawRecord) throw cryptoPkg.wrongKeyError();
  } finally { fs.closeSync(outFd); }
  return { written, crc };
}

function extractChunkedZip(filePath, staging, secret, manifest, source) {
  const enc = manifest.encryption;
  const { entries, fileSize } = listEntriesFromFile(filePath);
  const { plan } = zip.planExtraction(entries);
  cryptoPkg.validateChunkedEntries(enc, plan.map(({ rel }) => rel));
  const cek = cryptoPkg.unwrapContentKey(enc, manifest.id, secret,
    source && source.deviceFingerprint);
  const files = [];
  let plainTotal = 0;
  for (const { entry, rel } of plan) {
    const target = path.join(staging, ...rel.split('/'));
    if (rel === 'manifest.json' || enc.plainFiles.includes(rel)) {
      fs.mkdirSync(path.dirname(target), { recursive: true });
      fs.writeFileSync(target, extractEntryFromFile(filePath, entry));
      files.push(rel);
      continue;
    }
    const fileIndex = enc.encryptedFiles.indexOf(rel);
    let written;
    if (entry.method === 0) {
      const fd = fs.openSync(filePath, 'r');
      try {
        const start = zip.entryDataRangeFromFile(fd, entry, fileSize);
        const res = writeChunkedDecrypted(fd, start, entry.compressedSize,
          cek, enc, rel, fileIndex, target);
        written = res.written;
        if (res.crc !== entry.crc) throw new Error('ZIP CRC 校验失败：' + entry.name);
      } finally { fs.closeSync(fd); }
    } else {
      const blob = extractEntryFromFile(filePath, entry);
      const plain = cryptoPkg.decryptChunkedFile(cek, enc, rel, fileIndex, blob);
      fs.mkdirSync(path.dirname(target), { recursive: true });
      fs.writeFileSync(target, plain);
      written = plain.length;
    }
    plainTotal += written;
    if (plainTotal > zip.LIMITS.maxTotalBytes) {
      throw new Error('ZIP 解压总量过大（>' + (zip.LIMITS.maxTotalBytes / 1048576) + 'MB）');
    }
    files.push(rel);
  }
  return files;
}

function extractEncryptedZip(filePath, staging, key, manifest, source) {
  if (manifest && manifest.encryption && manifest.encryption.format === 'chunked') {
    return extractChunkedZip(filePath, staging, key, manifest, source);
  }
  const { entries, fileSize } = listEntriesFromFile(filePath);
  const { plan } = zip.planExtraction(entries);
  cryptoPkg.validateEncryptedEntries(
    plan.map(({ entry, rel }) => ({ name: rel, size: entry.size })));
  const files = [];
  let plainTotal = 0;
  for (const { entry, rel } of plan) {
    if (rel === 'manifest.json') {
      const target = path.join(staging, 'manifest.json');
      fs.mkdirSync(staging, { recursive: true });
      fs.writeFileSync(target, extractEntryFromFile(filePath, entry));
      files.push(rel);
      continue;
    }
    const logical = cryptoPkg.logicalEntryName(rel);
    const target = path.join(staging, ...logical.split('/'));
    let written;
    if (entry.method === 0) {
      // store：密文即文件区间，64KiB 分块流式读+解密+CRC 校验，内存恒定
      const fd = fs.openSync(filePath, 'r');
      try {
        const start = zip.entryDataRangeFromFile(fd, entry, fileSize);
        let crc = null;
        const chunks = (function* () {
          let pos = start;
          let remain = entry.compressedSize;
          const buf = Buffer.alloc(64 * 1024);
          while (remain > 0) {
            const n = fs.readSync(fd, buf, 0, Math.min(buf.length, remain), pos);
            if (n === 0) throw new Error('ZIP 数据被截断：' + entry.name);
            pos += n; remain -= n;
            const slice = Buffer.from(buf.subarray(0, n));
            crc = zip.crc32(slice, crc);
            yield slice;
          }
        })();
        written = writeDecryptedChunks(key, chunks, target);
        if (crc !== entry.crc) throw new Error('ZIP CRC 校验失败：' + entry.name);
      } finally { fs.closeSync(fd); }
    } else {
      // deflate：只驻留该条目密文，分块喂解密器
      const sealed = extractEntryFromFile(filePath, entry);
      const chunks = [];
      for (let i = 0; i < sealed.length; i += 64 * 1024) {
        chunks.push(sealed.subarray(i, i + 64 * 1024));
      }
      written = writeDecryptedChunks(key, chunks, target);
    }
    plainTotal += written;
    if (plainTotal > zip.LIMITS.maxTotalBytes) {
      throw new Error('ZIP 解压总量过大（>' + (zip.LIMITS.maxTotalBytes / 1048576) + 'MB）');
    }
    files.push(logical);
  }
  return files;
}

function copyEncryptedFolder(scanned, staging, key, limits, manifest, source) {
  if (manifest && manifest.encryption && manifest.encryption.format === 'chunked') {
    const enc = manifest.encryption;
    cryptoPkg.validateChunkedEntries(enc, scanned.map((e) => e.rel));
    const cek = cryptoPkg.unwrapContentKey(enc, manifest.id, key,
      source && source.deviceFingerprint);
    let plainTotal = 0;
    for (const e of scanned) {
      if (!fs.lstatSync(e.full).isFile()) continue;
      const target = path.join(staging, ...e.rel.split('/'));
      if (e.rel === 'manifest.json' || enc.plainFiles.includes(e.rel)) {
        fs.mkdirSync(path.dirname(target), { recursive: true });
        fs.copyFileSync(e.full, target);
        continue;
      }
      const fd = fs.openSync(e.full, 'r');
      try {
        const size = fs.fstatSync(fd).size;
        const res = writeChunkedDecrypted(fd, 0, size, cek, enc, e.rel,
          enc.encryptedFiles.indexOf(e.rel), target);
        plainTotal += res.written;
      } finally { fs.closeSync(fd); }
      if (plainTotal > limits.maxFolderBytes) {
        throw new Error('文件夹总量过大（>' + Math.round(limits.maxFolderBytes / 1048576) + 'MB）');
      }
    }
    return;
  }
  cryptoPkg.validateEncryptedEntries(
    scanned.map((e) => ({ name: e.rel, size: e.size })));
  let plainTotal = 0;
  for (const e of scanned) {
    // 拷贝前复查形态（与 copyScannedFolder 同口径，不跟随符号链接）
    if (!fs.lstatSync(e.full).isFile()) continue;
    if (e.rel === 'manifest.json') {
      fs.mkdirSync(staging, { recursive: true });
      fs.copyFileSync(e.full, path.join(staging, 'manifest.json'));
      continue;
    }
    const logical = cryptoPkg.logicalEntryName(e.rel);
    const target = path.join(staging, ...logical.split('/'));
    plainTotal += cryptoPkg.decryptFileSync(key, e.full, target);
    if (plainTotal > limits.maxFolderBytes) {
      throw new Error('文件夹总量过大（>' + Math.round(limits.maxFolderBytes / 1048576) + 'MB）');
    }
  }
}

/** 文件是否为空/纯空白（分块扫到首个非空白字节即停，大文件不整读）。 */
function fileIsBlank(file) {
  const fd = fs.openSync(file, 'r');
  try {
    const buf = Buffer.alloc(64 * 1024);
    for (;;) {
      const n = fs.readSync(fd, buf, 0, buf.length, null);
      if (n === 0) return true;
      for (let i = 0; i < n; i++) {
        const b = buf[i];
        if (b !== 0x20 && b !== 0x09 && b !== 0x0a && b !== 0x0d &&
            b !== 0x0b && b !== 0x0c) return false;
      }
    }
  } finally { fs.closeSync(fd); }
}

/** 在 staging 目录里把来源落盘并校验入口，返回入口相对路径。失败抛错（不动旧站）。 */
function buildSiteIn(staging, source, limits) {
  fs.mkdirSync(staging, { recursive: true });
  let entry = null;
  if (source.kind === 'html') {
    statRegularFile(source.path, limits.maxHtmlBytes, 'HTML 文件');
    if (fileIsBlank(source.path)) throw new Error('HTML 文件为空，已拒绝导入');
    fs.copyFileSync(source.path, path.join(staging, 'index.html'));
    entry = 'index.html';
  } else if (source.kind === 'code') {
    const code = String(source.code == null ? '' : source.code);
    if (!code.trim()) throw new Error('代码为空，已拒绝导入');
    if (Buffer.byteLength(code, 'utf8') > limits.maxCodeBytes) {
      throw new Error('粘贴代码过大（上限 ' + Math.round(limits.maxCodeBytes / 1048576) + 'MB）');
    }
    fs.writeFileSync(path.join(staging, 'index.html'), code, 'utf8');
    entry = 'index.html';
  } else if (source.kind === 'zip') {
    statRegularFile(source.path, limits.maxZipBytes, 'ZIP 文件');
    // 先窥视 manifest 判定加密（只读中央目录）；加密包须已确认权限+有密钥
    // 才解密落盘，未确认/无密钥在写任何明文之前拒绝。
    const peeked = peekStardockManifest(source.path, { maxZipBytes: limits.maxZipBytes });
    let files;
    if (peeked && peeked.encryption) {
      if (!source.confirmedManifest) {
        throw new Error('导入内容包含 manifest.json 声明权限，但未经权限确认，已取消导入；请重新导入并确认权限');
      }
      files = extractEncryptedZip(source.path, staging,
        requireDecryptionKey(peeked, source), peeked, source);
    } else {
      // 按条目从文件读取解压，不整包驻留内存
      files = extractZipFromFile(source.path, staging).files;
    }
    // 根 manifest.json 存在即按 .stardock 包复验（peek 后换包、confirmed
    // 为 null 却落盘有 manifest、或绕过确认直达此处都拦得住）；
    // 声明入口优先于自动挑选。
    const manifest = checkLandedManifest(staging, files, source.confirmedManifest);
    entry = (manifest && manifest.entry) || shared.pickEntryFile(files);
    if (!entry) throw new Error('ZIP 里没有找到 HTML 入口文件');
  } else if (source.kind === 'folder') {
    const srcStat = fs.statSync(source.path);
    if (!srcStat.isDirectory()) throw new Error('来源不是文件夹');
    // 源包含目标（或反之）会自我递归拷贝：直接拒绝
    if (isInsideOrEqual(staging, source.path) || isInsideOrEqual(source.path, staging)) {
      throw new Error('不能导入包含星坞数据目录的文件夹（会自我递归拷贝）');
    }
    const { entries } = scanFolder(source.path, limits);
    // 根 manifest 超限在拷贝前拒绝，不先拷几百 MB 再校验
    const manEntry = entries.find((e) => e.rel === 'manifest.json');
    if (manEntry && manEntry.size > MAX_MANIFEST_BYTES) {
      throw new Error('.stardock 包的 manifest.json 过大，已拒绝导入');
    }
    // 根 manifest 声明加密时逐文件解密落盘（未确认/无密钥先拒绝）
    let folderManifest = null;
    if (manEntry) {
      folderManifest = parsePackageManifest(
        readFileCapped(manEntry.full, MAX_MANIFEST_BYTES).toString('utf8'));
    }
    if (folderManifest && folderManifest.encryption) {
      if (!source.confirmedManifest) {
        throw new Error('导入内容包含 manifest.json 声明权限，但未经权限确认，已取消导入；请重新导入并确认权限');
      }
      copyEncryptedFolder(entries, staging,
        requireDecryptionKey(folderManifest, source), limits,
        folderManifest, source);
    } else {
      copyScannedFolder(entries, staging);
    }
    // 与 zip 同口径：以实际落盘文件为准复验根 manifest（拷贝期被换成
    // 符号链接而未落盘、或 peek 后新增/替换 manifest 都按落盘实况判定），
    // 未经权限确认（confirmed 为 null/undefined）一律拒绝。
    const landed = listSiteFiles(staging, limits);
    const manifest = checkLandedManifest(staging, landed, source.confirmedManifest);
    entry = (manifest && manifest.entry) || shared.pickEntryFile(landed);
    if (!entry) throw new Error('文件夹里没有找到 HTML 入口文件');
  } else {
    throw new Error('未知导入来源：' + (source && source.kind));
  }
  // 入口校验：必须是 staging 内的真实普通文件，且非空（空入口
  // 导入成功只会得到白屏配置，ZIP/文件夹同口径拒绝）
  const entryAbs = path.join(staging, ...entry.split('/'));
  if (!isInsideOrEqual(entryAbs, staging) || !fs.existsSync(entryAbs) ||
      !fs.lstatSync(entryAbs).isFile()) {
    throw new Error('入口文件校验失败：' + entry);
  }
  if (fileIsBlank(entryAbs)) {
    throw new Error('入口文件为空，已拒绝导入：' + entry);
  }
  return entry;
}

/**
 * 把来源落进 dest 站点目录：先在同级临时目录构建+校验入口，
 * 成功后换名替换（旧站先改名备份、换入失败回滚），失败保留旧站原样。
 */
function materializeSite(dest, source, limitsOverride) {
  const limits = Object.assign({}, IMPORT_LIMITS, limitsOverride || {});
  const parent = path.dirname(dest);
  fs.mkdirSync(parent, { recursive: true });
  const staging = dest + '.staging-' + uniqueSuffix();
  const backup = dest + '.old-' + uniqueSuffix();
  try {
    const entry = buildSiteIn(staging, source, limits);
    let backedUp = false;
    try {
      if (fs.existsSync(dest)) { fs.renameSync(dest, backup); backedUp = true; }
      fs.renameSync(staging, dest);
    } catch (e) {
      // 换入失败：把旧站改回来
      if (backedUp && !fs.existsSync(dest)) {
        try { fs.renameSync(backup, dest); backedUp = false; } catch (_) {}
      }
      throw e;
    }
    // 备份清理失败不算导入失败（新站已换入）；残留 old 下次启动清理
    if (backedUp) { try { fs.rmSync(backup, { recursive: true, force: true }); } catch (e) {} }
    return entry;
  } finally {
    try { fs.rmSync(staging, { recursive: true, force: true }); } catch (_) {}
  }
}

/**
 * 清理上次崩溃残留的 staging/old 目录（只清 profiles 根下两层，限量）。
 * 关键顺序：materializeSite 换名窗口（dest→old 后、staging→dest 前）被杀时
 * site 缺失、旧站只剩 site.old-* 这唯一副本——必须先恢复再清理，
 * 绝不无条件删 old。site 在位时 old 才是可删的过期备份。
 * 返回 {cleaned, restored}。
 */
function cleanupStaleStaging(profilesRoot, opts) {
  let cleaned = 0, restored = 0;
  /* 完整备份恢复暂存（dataRoot/backup-restore-* 及 .unpack-tmp）
   * 崩溃残留同样回收：只在调用方明示 dataRoot（启动期、尚无
   * 恢复在跑）时清，不误删运行中恢复的暂存。 */
  const dataRoot = opts && opts.dataRoot;
  if (dataRoot) {
    let names = [];
    try { names = fs.readdirSync(dataRoot); } catch (e) {}
    for (const name of names) {
      if (/^backup-restore-/.test(name)) {
        try {
          fs.rmSync(path.join(dataRoot, name), { recursive: true, force: true });
          cleaned++;
        } catch (e) {}
      }
    }
  }
  let ids;
  try { ids = fs.readdirSync(profilesRoot); } catch (e) { return { cleaned, restored }; }
  for (const id of ids.slice(0, 1000)) {
    const dir = path.join(profilesRoot, id);
    let names;
    try {
      if (!fs.lstatSync(dir).isDirectory()) continue;
      names = fs.readdirSync(dir);
    } catch (e) { continue; }
    const staging = names.filter((n) => /^site\.staging-/.test(n));
    const olds = names.filter((n) => /^site\.old-/.test(n));
    for (const name of staging) {
      try { fs.rmSync(path.join(dir, name), { recursive: true, force: true }); cleaned++; } catch (e) {}
    }
    if (!olds.length) continue;
    const site = path.join(dir, 'site');
    let siteStat = null;
    try { siteStat = fs.lstatSync(site); } catch (e) { /* 缺失 */ }
    if (siteStat && siteStat.isDirectory()) {
      // 新站已换入，old 是过期备份，可删
      for (const name of olds) {
        try { fs.rmSync(path.join(dir, name), { recursive: true, force: true }); cleaned++; } catch (e) {}
      }
      continue;
    }
    if (siteStat) continue; // site 是文件/链接等异常形态：old 可能是唯一副本，保留不动
    // site 缺失：从真实目录的 old 里挑最新一份恢复，其余在恢复成功后才删
    const candidates = [];
    for (const name of olds) {
      try {
        const st = fs.lstatSync(path.join(dir, name));
        if (st.isDirectory()) candidates.push({ name, mtimeMs: st.mtimeMs });
      } catch (e) {}
    }
    candidates.sort((a, b) => b.mtimeMs - a.mtimeMs);
    let recoveredName = null;
    for (const cand of candidates) {
      try {
        fs.renameSync(path.join(dir, cand.name), site);
        recoveredName = cand.name;
        restored++;
        break;
      } catch (e) { /* 换下一份试 */ }
    }
    if (!recoveredName) continue; // 恢复失败：全部 old 保留，绝不删唯一副本
    for (const name of olds) {
      if (name === recoveredName) continue;
      // 符号链接 old 只删链接本身（rmSync 不跟随），真实目录删整份过期备份
      try { fs.rmSync(path.join(dir, name), { recursive: true, force: true }); cleaned++; } catch (e) {}
    }
  }
  return { cleaned, restored };
}

module.exports = {
  IMPORT_LIMITS, PROFILE_ID_RE,
  MAX_PROFILES_BYTES, MAX_SETTINGS_BYTES, MAX_MANIFEST_BYTES,
  KNOWN_PERMISSIONS, PERMISSION_LABELS, SUPPORTED_FORMAT_VERSION,
  UNDECLARED_DEFAULT_PERMISSIONS, SENSITIVE_PERMISSIONS,
  effectivePermissions, profileAllowsPermission, permCore, identity,
  electronPermissionAllowed, requesterIsProfile,
  sanitizeProfiles, sanitizeSettings,
  writeJsonAtomic, writeFileAtomic, readJsonWithBak, preserveCorruptFile, readFileCapped,
  isPrivateHost, catalogImportPlan, parseDeepLinkImport, downloadCapped,
  sanitizePendingDeletes, fileIsBlank, CATALOG_MAX_BYTES,
  parsePackageManifest, peekStardockManifest, peekFolderManifest,
  manifestMatchesConfirmed, compareVersions, requireDecryptionKey,
  scanFolder, listSiteFiles, materializeSite, cleanupStaleStaging,
  isInsideOrEqual
};
