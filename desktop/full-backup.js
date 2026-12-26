// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * full-backup.js — 星坞完整备份包（桌面端打包/解包，规范见
 * docs/full-backup.md）。包 = ZIP：
 *   backup.json          清单（backup-core buildManifest）
 *   www/...              站点文件
 *   data/storage.json    localStorage + IndexedDB 转储（backup-core）
 *   data/cookies.json    Cookie 全量（含 HttpOnly，原生层采集）
 * 存储采集/恢复在页面源内用 backup-core.js 完成（main.js 隐藏窗口），
 * 本模块只管文件层：打包、校验、解包到暂存目录，纯 Node 可测。
 */
const fs = require('fs');
const path = require('path');
const { zipStore } = require('./profile-snapshots.js');
const zip = require('./zip.js');
const backupCore = require('./backup-core.js');
const { sanitizeEntryPath } = require('./shared.js');

const MAX_FILES = 9000; // zip.js 解包上限 10000 条目，留清单余量
const MAX_BYTES = 1024 * 1024 * 1024;
const MAX_MANIFEST_BYTES = 1024 * 1024;

/* 备份 entry 校验（R1）：profile.entry 必须是 www/ 内的安全相对
 * 路径。缺省/空 -> null（调用方用默认 index.html）；非法（穿越/
 * 绝对路径/盘符/反斜杠逃逸/非字符串）-> 抛错，绝不把原样 entry
 * 交给下游 path.join 拼路径。返回规范化后的相对路径。 */
function safeBackupEntry(raw) {
  if (raw == null || raw === '') return null;
  const entry = typeof raw === 'string' ? sanitizeEntryPath(raw) : null;
  if (!entry) throw new Error('完整备份包的入口页路径不安全，已拒绝：' + String(raw).slice(0, 120));
  return entry;
}

/* 读普通文件且不跟随末级链接、拒绝硬链接：硬链接（st_nlink>1）
 * 可能指向站外文件，把站外内容带进备份包。lstat 后再 open 仍有
 * 换入竞态，故 O_NOFOLLOW 打开后 fstat 复核类型与链接数。 */
function readSiteFile(full, rel) {
  const flags = fs.constants.O_RDONLY | (fs.constants.O_NOFOLLOW || 0);
  const fd = fs.openSync(full, flags);
  try {
    const st = fs.fstatSync(fd);
    if (!st.isFile()) throw new Error('站点含非普通文件，拒绝备份：' + rel);
    if (st.nlink > 1) {
      throw new Error('站点含硬链接文件，拒绝备份（防带出站外文件）：' + rel);
    }
    return fs.readFileSync(fd);
  } finally { fs.closeSync(fd); }
}

function collectSite(siteDir) {
  const out = [];
  const seenKeys = new Set();
  let bytes = 0;
  const walk = (dir, rel) => {
    for (const name of fs.readdirSync(dir)) {
      const full = path.join(dir, name);
      const st = fs.lstatSync(full);
      if (st.isSymbolicLink()) continue; // 不跟随，防带出站外文件
      const r = rel ? rel + '/' + name : name;
      // 打包前验名：反斜杠/尾点/冒号/大小写·NFC 碰撞的站点打出的
      // 包恢复端必然整包拒绝，与其产出不可恢复的备份不如打包时报错。
      if (sanitizeEntryPath(r) !== r) {
        throw new Error('站点含不可跨端落盘的文件名，拒绝备份：' + r);
      }
      const key = r.normalize('NFC').toLowerCase();
      if (seenKeys.has(key)) {
        throw new Error('站点含大小写/Unicode 规范化碰撞文件名，拒绝备份：' + r);
      }
      seenKeys.add(key);
      if (st.isDirectory()) { walk(full, r); continue; }
      if (!st.isFile()) continue;
      if (st.nlink > 1) {
        throw new Error('站点含硬链接文件，拒绝备份（防带出站外文件）：' + r);
      }
      bytes += st.size;
      if (out.length + 1 > MAX_FILES) throw new Error('站点文件数超过备份上限 ' + MAX_FILES);
      if (bytes > MAX_BYTES) throw new Error('站点体积超过备份上限 1024MB');
      out.push({ name: 'www/' + r, data: readSiteFile(full, r) });
    }
  };
  walk(siteDir, '');
  return { entries: out, bytes };
}

/**
 * 打包完整备份。opts: {profile, storage(dump), cookies, appVersion,
 * sourcePlatform, completeness, notes}
 * 返回 {buf, manifest}
 */
function packFullBackup(siteDir, opts) {
  const o = opts || {};
  if (!fs.existsSync(siteDir)) throw new Error('站点目录不存在，无法备份');
  const site = collectSite(siteDir);
  // entry 打包前校验并规范化：非法 entry 不进包，免得恢复端踩穿越；
  // entry 指向的文件必须真的在站点里。
  const profile = Object.assign({}, o.profile || {});
  const entry = safeBackupEntry(profile.entry);
  if (entry) {
    if (!site.entries.some((e) => e.name === 'www/' + entry)) {
      throw new Error('备份入口文件不存在于站点：' + entry);
    }
    profile.entry = entry;
  } else {
    delete profile.entry;
  }
  const storage = o.storage || { localStorage: [], indexedDB: [], cookies: [], enumeration: 'unavailable' };
  if (Array.isArray(storage.cookies)) {
    storage.cookies = backupCore.normalizeCookies(storage.cookies);
  }
  // Cookie 过期统一 expires 毫秒（桌面 session 的 expirationDate 秒在此转掉）
  const cookies = backupCore.normalizeCookies(
    Array.isArray(o.cookies) ? o.cookies : (storage.cookies || []));
  const manifest = backupCore.buildManifest({
    profile,
    storage, cookies,
    appVersion: o.appVersion || null,
    sourcePlatform: o.sourcePlatform || 'desktop',
    siteFiles: site.entries.length,
    siteBytes: site.bytes,
    completeness: o.completeness,
    // 只有调用方明示原生层全量采集成功才算 Cookie 完整；读失败
    // 传 cookiesComplete:false，清单与导出结果都如实标注缺失。
    cookiesComplete: o.cookiesComplete === true,
    notes: o.notes
  });
  const entries = [
    { name: 'backup.json', data: Buffer.from(JSON.stringify(manifest, null, 2), 'utf8') },
    { name: 'data/storage.json', data: Buffer.from(JSON.stringify(storage), 'utf8') },
    { name: 'data/cookies.json', data: Buffer.from(JSON.stringify(cookies, null, 2), 'utf8') },
    ...site.entries
  ];
  const warnings = [];
  if (!manifest.completeness.cookies) warnings.push('Cookie 未全量采集（登录状态可能不完整）');
  if (!manifest.completeness.indexedDB) warnings.push('IndexedDB 未完整导出（数据库枚举不可用或仅已知名单）');
  if (!manifest.completeness.localStorage) warnings.push('localStorage 未完整导出');
  if (!manifest.completeness.site) warnings.push('站点文件未完整导出');
  return { buf: zipStore(entries), manifest, warnings };
}

/** 是否完整备份包（ZIP 内含 backup.json 且清单合法）。
 * 同时全量校验条目计划（穿越/符号链接/重复·碰撞/限额）与
 * profile.entry（安全相对路径 + www/ 内真实存在），确认弹窗
 * 看到的清单与最终解包口径一致，不出现「确认时合法、解包时
 * 另一套」的落差。entry 规范化后写回 manifest 供下游使用。 */
function inspectFullBackup(buf) {
  let entries;
  try { entries = zip.listEntries(buf); } catch (e) { return null; }
  const list = Array.isArray(entries) ? entries : entries.entries;
  const manifestEntry = (list || []).find((e) => e.name === 'backup.json');
  if (!manifestEntry) return null;
  if (manifestEntry.size > MAX_MANIFEST_BYTES) return null;
  try {
    zip.planExtraction(list);
    const manifest = JSON.parse(zip.extractEntry(buf, manifestEntry).toString('utf8'));
    if (backupCore.validateManifest(manifest).length) return null;
    const entry = safeBackupEntry(manifest.profile.entry);
    const names = new Set(list.filter((e) => !e.isDir)
      .map((e) => sanitizeEntryPath(e.name)));
    // 目录真实性：www/ 须有真实文件，且生效入口（声明 entry 或
    // 默认 index.html）须在包内——缺入口的包确认时就拒绝，不等
    // 恢复落盘后才发现是空站（与 tools verify 同口径）。
    if (![...names].some((n) => n && n.startsWith('www/'))) return null;
    if (!names.has('www/' + (entry || 'index.html'))) return null;
    if (entry) manifest.profile.entry = entry;
    else delete manifest.profile.entry;
    // 确认弹窗计数不信清单自报：站点文件数/字节按包内实际条目
    // 回填，伪造 contents 不能把大包说成小包。
    const wwwEntries = list.filter((e) => !e.isDir &&
      (sanitizeEntryPath(e.name) || '').startsWith('www/'));
    manifest.contents = Object.assign({}, manifest.contents, {
      siteFiles: wwwEntries.length,
      siteBytes: wwwEntries.reduce((n, e) => n + e.size, 0)
    });
    return manifest;
  } catch (e) { return null; }
}

/**
 * 解包到 destDir（暂存）：www/ 站点 + 返回 {manifest, storage, cookies}。
 * 路径穿越/符号链接/限额由 zip.planExtraction 统一拦截。
 */
function unpackFullBackup(buf, destDir) {
  const manifest = inspectFullBackup(buf);
  if (!manifest) throw new Error('不是星坞完整备份包（backup.json 缺失或不合法）');
  const staging = destDir + '.unpack-tmp';
  fs.rmSync(staging, { recursive: true, force: true });
  fs.mkdirSync(staging, { recursive: true });
  try {
    zip.extractZip(buf, staging);
    const www = path.join(staging, 'www');
    if (!fs.existsSync(www) || !fs.lstatSync(www).isDirectory()) {
      throw new Error('备份包缺 www/ 站点目录');
    }
    // entry 落盘后 realpath containment 复核（inspect 已校验相对
    // 路径与包内存在；这里兜住 www 内链接等落盘层逃逸）。
    const entry = safeBackupEntry(manifest.profile.entry);
    if (entry) {
      const wwwReal = fs.realpathSync(www);
      const entryReal = fs.realpathSync(path.join(www, ...entry.split('/')));
      if (entryReal !== wwwReal &&
          !entryReal.startsWith(wwwReal + path.sep)) {
        throw new Error('完整备份包入口逃逸 www/，已拒绝恢复');
      }
      if (!fs.statSync(entryReal).isFile()) {
        throw new Error('完整备份包入口不是文件，已拒绝恢复');
      }
    }
    const readJson = (rel, fallback) => {
      const p = path.join(staging, rel);
      if (!fs.existsSync(p)) return fallback;
      return JSON.parse(fs.readFileSync(p, 'utf8'));
    };
    const storage = readJson('data/storage.json',
      { localStorage: [], indexedDB: [], cookies: [], enumeration: 'unavailable' });
    const cookies = backupCore.normalizeCookies(
      readJson('data/cookies.json', storage.cookies || []));
    fs.rmSync(destDir, { recursive: true, force: true });
    fs.renameSync(www, destDir);
    return { manifest, storage, cookies };
  } finally {
    fs.rmSync(staging, { recursive: true, force: true });
  }
}

module.exports = { packFullBackup, inspectFullBackup, unpackFullBackup, safeBackupEntry };
