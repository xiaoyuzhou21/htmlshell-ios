// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * profile-snapshots.js — 每应用版本快照 / 回滚 / 数据导出（桌面端）
 *
 * 布局（profileDir 下，与 site/ 平级，互不干扰）：
 *   versions/<snapshotId>/site/...   快照站点副本
 *   versions/<snapshotId>/meta.json  {id, createdAt, label, entry, files, bytes}
 *
 * 可靠性口径（无聊地可靠）：
 * - 快照先写 .tmp-<id> 临时目录，校验入口存在后原子 rename 落位；
 *   中途崩溃只留临时目录，下次 list 时清理，绝不出现半个快照。
 * - 回滚是「交换」不是覆盖：当前 site 先挪到 .rollback-tmp，
 *   快照 site 换入，再把旧当前站存为新快照——回滚本身可再回滚。
 *   任一步失败尝试把原站挪回，不把用户留在无站状态。
 * - 保留上限 MAX_SNAPSHOTS（默认 5），超限删最旧；单快照文件数/
 *   总字节有上限，超限明确抛错而不是默默截断。
 * - 导出为标准 ZIP（store 方法，零依赖）：profile.json（元数据）+
 *   www/（当前站点）+ 可选 data/cookies.json（调用方传入的
 *   Cookie 导出）。Web 存储（localStorage/IndexedDB）本体在
 *   Electron partition 内，无可移植导出格式——不假装导出，
 *   profile.json 里如实标注 storageExported 字段。
 * - 符号链接一律跳过（不跟随），防快照/导出把站外文件带出去。
 */
const fs = require('fs');
const path = require('path');
const { crc32 } = require('./zip.js');

const MAX_SNAPSHOTS = 5;
const MAX_SNAPSHOT_FILES = 20000;
const MAX_SNAPSHOT_BYTES = 1024 * 1024 * 1024; // 1GiB
const SNAPSHOT_ID_RE = /^[0-9]{13}-[a-z0-9]{4,8}$/;

function versionsDir(profileDir) { return path.join(profileDir, 'versions'); }
function siteDirOf(profileDir) { return path.join(profileDir, 'site'); }

function newSnapshotId(now) {
  const rand = Math.random().toString(36).slice(2, 8);
  return String(now || Date.now()).padStart(13, '0') + '-' + rand;
}

/** 递归统计/复制站点树；跳过符号链接；超限抛错。返回 {files, bytes}。 */
function copyTree(src, dst, limits) {
  const lim = limits || {};
  const maxFiles = lim.maxFiles || MAX_SNAPSHOT_FILES;
  const maxBytes = lim.maxBytes || MAX_SNAPSHOT_BYTES;
  let files = 0, bytes = 0;
  const walk = (s, d) => {
    fs.mkdirSync(d, { recursive: true });
    for (const name of fs.readdirSync(s)) {
      const sp = path.join(s, name), dp = path.join(d, name);
      const st = fs.lstatSync(sp);
      if (st.isSymbolicLink()) continue;
      if (st.isDirectory()) { walk(sp, dp); continue; }
      if (!st.isFile()) continue;
      files++; bytes += st.size;
      if (files > maxFiles) throw new Error('站点文件数超过快照上限 ' + maxFiles);
      if (bytes > maxBytes) throw new Error('站点体积超过快照上限 ' + Math.round(maxBytes / 1048576) + 'MB');
      fs.copyFileSync(sp, dp);
    }
  };
  walk(src, dst);
  return { files, bytes };
}

function readMeta(dir) {
  try {
    const m = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'));
    if (m && typeof m.id === 'string' && SNAPSHOT_ID_RE.test(m.id)) return m;
  } catch (e) { /* 损坏 meta 按无此快照处理 */ }
  return null;
}

/**
 * 回滚 rename 窗口冷启恢复：restoreSnapshot 把 site 挪到
 * .rollback-* 后、staging 换入前被杀时 site 缺失、旧站只剩
 * .rollback-* 唯一副本——必须先恢复再清理，绝不无条件删。
 * site 在位时 .rollback-* 才是过期残留可删；site 是文件/链接
 * 等异常形态时保留不动。返回是否恢复了 site。
 */
function recoverRollback(profileDir) {
  const vd = versionsDir(profileDir);
  if (!fs.existsSync(vd)) return false;
  const site = siteDirOf(profileDir);
  let siteStat = null;
  try { siteStat = fs.lstatSync(site); } catch (e) { /* 缺失 */ }
  const rollbacks = fs.readdirSync(vd)
    .filter((n) => n.startsWith('.rollback-'));
  if (!rollbacks.length) return false;
  if (siteStat && siteStat.isDirectory()) {
    for (const name of rollbacks) {
      try { fs.rmSync(path.join(vd, name), { recursive: true, force: true }); } catch (e) {}
    }
    return false;
  }
  if (siteStat) return false; // 异常形态：唯一副本保留
  const candidates = [];
  for (const name of rollbacks) {
    try {
      const st = fs.lstatSync(path.join(vd, name));
      if (st.isDirectory()) candidates.push({ name, mtimeMs: st.mtimeMs });
    } catch (e) {}
  }
  candidates.sort((a, b) => b.mtimeMs - a.mtimeMs);
  let recovered = null;
  for (const cand of candidates) {
    try {
      fs.renameSync(path.join(vd, cand.name), site);
      recovered = cand.name;
      break;
    } catch (e) { /* 换下一份试 */ }
  }
  if (!recovered) return false; // 恢复失败：全部保留
  for (const name of rollbacks) {
    if (name === recovered) continue;
    try { fs.rmSync(path.join(vd, name), { recursive: true, force: true }); } catch (e) {}
  }
  return true;
}

/** 列出快照（新→旧）；先做回滚残留恢复，再清理临时目录。 */
function listSnapshots(profileDir) {
  const vd = versionsDir(profileDir);
  if (!fs.existsSync(vd)) return [];
  recoverRollback(profileDir);
  const out = [];
  for (const name of fs.readdirSync(vd)) {
    const full = path.join(vd, name);
    if (name.startsWith('.tmp-')) {
      try { fs.rmSync(full, { recursive: true, force: true }); } catch (e) {}
      continue;
    }
    if (name.startsWith('.rollback-')) continue; // recoverRollback 已处置/保留
    if (!SNAPSHOT_ID_RE.test(name)) continue;
    const meta = readMeta(full);
    if (meta && fs.existsSync(path.join(full, 'site'))) out.push(meta);
  }
  out.sort((a, b) => b.createdAt - a.createdAt);
  return out;
}

function pruneSnapshots(profileDir, keep) {
  const max = keep || MAX_SNAPSHOTS;
  const all = listSnapshots(profileDir);
  for (const meta of all.slice(max)) {
    try { fs.rmSync(path.join(versionsDir(profileDir), meta.id), { recursive: true, force: true }); } catch (e) {}
  }
}

/**
 * 给当前站点打快照。entry 用于校验快照完整（入口文件必须在副本里）。
 * 返回 meta；站点不存在/入口缺失/超限抛错且不留残目录。
 */
function createSnapshot(profileDir, opts) {
  const o = opts || {};
  const site = siteDirOf(profileDir);
  if (!fs.existsSync(site)) throw new Error('站点目录不存在，无法快照');
  const now = o.now || Date.now();
  const id = newSnapshotId(now);
  const vd = versionsDir(profileDir);
  fs.mkdirSync(vd, { recursive: true });
  const tmp = path.join(vd, '.tmp-' + id);
  try {
    const stats = copyTree(site, path.join(tmp, 'site'), o.limits);
    const entry = typeof o.entry === 'string' ? o.entry : 'index.html';
    if (!fs.existsSync(path.join(tmp, 'site', entry))) {
      throw new Error('快照校验失败：入口 ' + entry + ' 不在副本中');
    }
    const meta = {
      id, createdAt: now,
      label: String(o.label || '').slice(0, 80),
      entry, files: stats.files, bytes: stats.bytes
    };
    fs.writeFileSync(path.join(tmp, 'meta.json'), JSON.stringify(meta, null, 2));
    fs.renameSync(tmp, path.join(vd, id)); // 原子落位
    pruneSnapshots(profileDir, o.keep);
    return meta;
  } catch (e) {
    try { fs.rmSync(tmp, { recursive: true, force: true }); } catch (_) {}
    throw e;
  }
}

/**
 * 回滚到指定快照（交换语义）：当前站先存为新快照（label 标注），
 * 再把目标快照换入 site/；目标快照本身保留，可反复回滚。
 * 返回 {restored: meta, savedCurrent: meta|null}。
 */
function restoreSnapshot(profileDir, snapshotId, opts) {
  const o = opts || {};
  if (!SNAPSHOT_ID_RE.test(String(snapshotId || ''))) throw new Error('快照 id 无效');
  const vd = versionsDir(profileDir);
  const snapDir = path.join(vd, snapshotId);
  const meta = readMeta(snapDir);
  if (!meta || !fs.existsSync(path.join(snapDir, 'site'))) throw new Error('快照不存在');
  const site = siteDirOf(profileDir);
  // 1) 当前站先快照（回滚可逆）；无当前站则跳过
  let savedCurrent = null;
  if (fs.existsSync(site)) {
    savedCurrent = createSnapshot(profileDir, {
      entry: o.currentEntry || meta.entry,
      label: o.savedLabel || '回滚前自动快照',
      keep: (o.keep || MAX_SNAPSHOTS) + 1, // 先别把目标快照 prune 掉
      now: o.now
    });
  }
  // 2) 交换：site -> .rollback-tmp，副本 -> site，删 tmp
  const tmpOld = path.join(vd, '.rollback-' + newSnapshotId(o.now));
  const staging = path.join(vd, '.tmp-restore-' + newSnapshotId(o.now));
  try {
    copyTree(path.join(snapDir, 'site'), staging, o.limits);
    if (!fs.existsSync(path.join(staging, meta.entry))) {
      throw new Error('快照入口缺失，已取消回滚');
    }
    if (fs.existsSync(site)) fs.renameSync(site, tmpOld);
    try {
      fs.renameSync(staging, site);
    } catch (e) {
      if (fs.existsSync(tmpOld) && !fs.existsSync(site)) fs.renameSync(tmpOld, site);
      throw e;
    }
    try { fs.rmSync(tmpOld, { recursive: true, force: true }); } catch (e) {}
  } catch (e) {
    try { fs.rmSync(staging, { recursive: true, force: true }); } catch (_) {}
    throw e;
  }
  pruneSnapshots(profileDir, o.keep);
  return { restored: meta, savedCurrent };
}

function deleteSnapshot(profileDir, snapshotId) {
  if (!SNAPSHOT_ID_RE.test(String(snapshotId || ''))) throw new Error('快照 id 无效');
  const dir = path.join(versionsDir(profileDir), snapshotId);
  if (!fs.existsSync(dir)) return false;
  fs.rmSync(dir, { recursive: true, force: true });
  return true;
}

/* ---------------- ZIP 导出（store 方法，零依赖） ---------------- */

function zipStore(entries) {
  // entries: [{name, data:Buffer}]；UTF-8 文件名 flag 置位
  const chunks = [], central = [];
  let offset = 0;
  for (const e of entries) {
    const nameBuf = Buffer.from(e.name, 'utf8');
    const crc = crc32(e.data);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);            // version needed
    local.writeUInt16LE(0x800, 6);         // UTF-8 flag
    local.writeUInt16LE(0, 8);             // store
    local.writeUInt16LE(0, 10);            // mod time
    local.writeUInt16LE(0x21, 12);         // mod date 1980-01-01
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(e.data.length, 18);
    local.writeUInt32LE(e.data.length, 22);
    local.writeUInt16LE(nameBuf.length, 26);
    local.writeUInt16LE(0, 28);
    chunks.push(local, nameBuf, e.data);
    const cen = Buffer.alloc(46);
    cen.writeUInt32LE(0x02014b50, 0);
    cen.writeUInt16LE(20, 4); cen.writeUInt16LE(20, 6);
    cen.writeUInt16LE(0x800, 8);
    cen.writeUInt16LE(0, 10);
    cen.writeUInt16LE(0, 12); cen.writeUInt16LE(0x21, 14);
    cen.writeUInt32LE(crc, 16);
    cen.writeUInt32LE(e.data.length, 20);
    cen.writeUInt32LE(e.data.length, 24);
    cen.writeUInt16LE(nameBuf.length, 28);
    cen.writeUInt32LE(offset, 42);
    central.push(cen, nameBuf);
    offset += 30 + nameBuf.length + e.data.length;
  }
  const centralBuf = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 8);
  end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(centralBuf.length, 12);
  end.writeUInt32LE(offset, 16);
  return Buffer.concat([...chunks, centralBuf, end]);
}

function collectFiles(root, prefix, limits) {
  const lim = limits || {};
  const maxFiles = lim.maxFiles || MAX_SNAPSHOT_FILES;
  const maxBytes = lim.maxBytes || MAX_SNAPSHOT_BYTES;
  const out = [];
  let bytes = 0;
  const walk = (dir, rel) => {
    for (const name of fs.readdirSync(dir)) {
      const full = path.join(dir, name);
      const st = fs.lstatSync(full);
      if (st.isSymbolicLink()) continue;
      const r = rel ? rel + '/' + name : name;
      if (st.isDirectory()) { walk(full, r); continue; }
      if (!st.isFile()) continue;
      bytes += st.size;
      if (out.length + 1 > maxFiles) throw new Error('文件数超过导出上限 ' + maxFiles);
      if (bytes > maxBytes) throw new Error('体积超过导出上限 ' + Math.round(maxBytes / 1048576) + 'MB');
      out.push({ name: prefix + r, data: fs.readFileSync(full) });
    }
  };
  walk(root, '');
  return out;
}

/**
 * 导出一个应用为 ZIP Buffer：
 *   profile.json  元数据 + 快照清单 + storageExported 如实标注
 *   www/...       当前站点
 *   data/cookies.json（可选，调用方传入 cookies 数组时）
 * opts: {profile:{id,name,entry,...}, cookies?:Array, limits?}
 */
function exportProfileZip(profileDir, opts) {
  const o = opts || {};
  const site = siteDirOf(profileDir);
  if (!fs.existsSync(site)) throw new Error('站点目录不存在，无法导出');
  const p = o.profile || {};
  const cookies = Array.isArray(o.cookies) ? o.cookies : null;
  const meta = {
    format: 'stardock-profile-export-v1',
    id: p.id || null, name: p.name || '', entry: p.entry || 'index.html',
    source: p.source || null,
    createdAt: p.createdAt || null, updatedAt: p.updatedAt || null,
    exportedAt: Date.now(),
    snapshots: listSnapshots(profileDir).map((s) => ({
      id: s.id, createdAt: s.createdAt, label: s.label, files: s.files, bytes: s.bytes
    })),
    // 如实标注：Cookie 可导出；localStorage/IndexedDB/OPFS 本体在
    // Electron partition 内无可移植格式，未包含在本包内。
    storageExported: { cookies: !!cookies, localStorage: false, indexedDB: false, opfs: false }
  };
  const entries = [{ name: 'profile.json', data: Buffer.from(JSON.stringify(meta, null, 2), 'utf8') }];
  entries.push(...collectFiles(site, 'www/', o.limits));
  if (cookies) {
    entries.push({ name: 'data/cookies.json', data: Buffer.from(JSON.stringify(cookies, null, 2), 'utf8') });
  }
  return zipStore(entries);
}

module.exports = {
  MAX_SNAPSHOTS, SNAPSHOT_ID_RE,
  listSnapshots, createSnapshot, restoreSnapshot, deleteSnapshot,
  recoverRollback,
  exportProfileZip, zipStore
};
