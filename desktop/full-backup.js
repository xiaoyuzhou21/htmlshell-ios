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

const MAX_FILES = 9000; // zip.js 解包上限 10000 条目，留清单余量
const MAX_BYTES = 1024 * 1024 * 1024;

function collectSite(siteDir) {
  const out = [];
  let bytes = 0;
  const walk = (dir, rel) => {
    for (const name of fs.readdirSync(dir)) {
      const full = path.join(dir, name);
      const st = fs.lstatSync(full);
      if (st.isSymbolicLink()) continue; // 不跟随，防带出站外文件
      const r = rel ? rel + '/' + name : name;
      if (st.isDirectory()) { walk(full, r); continue; }
      if (!st.isFile()) continue;
      bytes += st.size;
      if (out.length + 1 > MAX_FILES) throw new Error('站点文件数超过备份上限 ' + MAX_FILES);
      if (bytes > MAX_BYTES) throw new Error('站点体积超过备份上限 1024MB');
      out.push({ name: 'www/' + r, data: fs.readFileSync(full) });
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
  const storage = o.storage || { localStorage: [], indexedDB: [], cookies: [], enumeration: 'unavailable' };
  const cookies = Array.isArray(o.cookies) ? o.cookies : (storage.cookies || []);
  const manifest = backupCore.buildManifest({
    profile: o.profile || {},
    storage, cookies,
    appVersion: o.appVersion || null,
    sourcePlatform: o.sourcePlatform || 'desktop',
    siteFiles: site.entries.length,
    siteBytes: site.bytes,
    completeness: o.completeness,
    notes: o.notes
  });
  const entries = [
    { name: 'backup.json', data: Buffer.from(JSON.stringify(manifest, null, 2), 'utf8') },
    { name: 'data/storage.json', data: Buffer.from(JSON.stringify(storage), 'utf8') },
    { name: 'data/cookies.json', data: Buffer.from(JSON.stringify(cookies, null, 2), 'utf8') },
    ...site.entries
  ];
  return { buf: zipStore(entries), manifest };
}

/** 是否完整备份包（ZIP 内含 backup.json 且清单合法）。 */
function inspectFullBackup(buf) {
  let entries;
  try { entries = zip.listEntries(buf); } catch (e) { return null; }
  const list = Array.isArray(entries) ? entries : entries.entries;
  const manifestEntry = (list || []).find((e) => e.name === 'backup.json');
  if (!manifestEntry) return null;
  try {
    const manifest = JSON.parse(zip.extractEntry(buf, manifestEntry).toString('utf8'));
    if (backupCore.validateManifest(manifest).length) return null;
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
    if (!fs.existsSync(www)) throw new Error('备份包缺 www/ 站点文件');
    const readJson = (rel, fallback) => {
      const p = path.join(staging, rel);
      if (!fs.existsSync(p)) return fallback;
      return JSON.parse(fs.readFileSync(p, 'utf8'));
    };
    const storage = readJson('data/storage.json',
      { localStorage: [], indexedDB: [], cookies: [], enumeration: 'unavailable' });
    const cookies = readJson('data/cookies.json', storage.cookies || []);
    fs.rmSync(destDir, { recursive: true, force: true });
    fs.renameSync(www, destDir);
    return { manifest, storage, cookies };
  } finally {
    fs.rmSync(staging, { recursive: true, force: true });
  }
}

module.exports = { packFullBackup, inspectFullBackup, unpackFullBackup };
