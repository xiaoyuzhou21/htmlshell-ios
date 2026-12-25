// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * provenance.js — .stardock 分享可溯源（桌面端，与移动端同一约定）
 *
 * 桌面端分享 / 导出 / 发送到手机（devpush.packProject 打包）时，在
 * manifest.json 注入：
 *   "provenance": {
 *     "author":        原作者（manifest.author 优先，其次打包者）,
 *     "source":        "stardock-desktop",
 *     "sharedBy":      本次分享者（用户同意的显示名，默认不填设备标识）,
 *     "sharedAt":      分享时间，ISO 8601 UTC，如 2026-12-25T06:48:00.000Z,
 *     "packageSha256": 内容哈希，算法见下
 *   }
 *
 * packageSha256 算法（各端必须逐字节一致）：
 *   SHA256( entryBytes || iconBytes || canonicalJson(manifestWithoutProvenance) )
 *   输出小写十六进制。其中：
 *   - entryBytes：包内入口文件原始字节，路径 = manifest.entry，
 *     缺省 "index.html"；文件不存在时按空字节串计。
 *   - iconBytes：包内图标文件原始字节，路径 = manifest.icon，
 *     缺省 "icon.png"；文件不存在时按空字节串计。
 *   - manifestWithoutProvenance：manifest 对象去掉顶层 provenance
 *     字段后的其余全部字段（嵌套对象原样保留）。
 *   - canonicalJson：规范 JSON——对象键按字典序（JS 默认字符串序）
 *     递归排序、数组保持原序、无空白、字符串/数字/布尔/null 按
 *     JSON.stringify 编码，结果按 UTF-8 编码后拼接。
 *   注意：哈希只覆盖入口、图标与 manifest，不覆盖包内其它文件；
 *   它是溯源/防手滑篡改校验，不是作者签名——任何人都能重算，
 *   导入端只在不一致时警告，不据此宣称来源可信。
 *
 * 旧包（无 provenance / 无 manifest）：来源未知，照常导入，
 * 只在导入确认里如实标注，不拦截。
 */
const crypto = require('crypto');
const os = require('os');
const { listEntries, extractEntry, listEntriesFromFile, extractEntryFromFile } = require('./zip.js');

const SOURCE_DESKTOP = 'stardock-desktop';

/* 规范 JSON：键递归排序、无空白。undefined 对象值跳过、数组内转 null，
 * 与 JSON.stringify 语义一致，仅键序不同。 */
function canonicalJson(value) {
  if (value === null || value === undefined) return 'null';
  const t = typeof value;
  if (t === 'string' || t === 'number' || t === 'boolean') {
    return JSON.stringify(value); // 非有限数字 -> "null"，同 JSON
  }
  if (Array.isArray(value)) {
    return '[' + value.map((v) => canonicalJson(v)).join(',') + ']';
  }
  if (t === 'object') {
    const parts = [];
    for (const key of Object.keys(value).sort()) {
      const v = value[key];
      if (v === undefined || typeof v === 'function' || typeof v === 'symbol') continue;
      parts.push(JSON.stringify(key) + ':' + canonicalJson(v));
    }
    return '{' + parts.join(',') + '}';
  }
  return 'null';
}

function manifestWithoutProvenance(manifest) {
  const copy = {};
  for (const [k, v] of Object.entries(manifest || {})) {
    if (k !== 'provenance') copy[k] = v;
  }
  return copy;
}

/* entry/icon 路径约定：manifest 声明优先，缺省 index.html / icon.png */
function entryNameOf(manifest) {
  return manifest && typeof manifest.entry === 'string' && manifest.entry
    ? manifest.entry : 'index.html';
}
function iconNameOf(manifest) {
  return manifest && typeof manifest.icon === 'string' && manifest.icon
    ? manifest.icon : 'icon.png';
}

function computePackageSha256(entries, manifest) {
  // 规范全内容哈希：全部条目按路径 UTF-8 字节序，manifest 以删
  // provenance/sha256/signature 后规范 JSON 代替，其余原始字节，
  // 逐项喂 路径+0x00+十进制字节长+0x00+内容+0x00。
  const hash = crypto.createHash('sha256');
  const items = [];
  let sawManifest = false;
  for (const e of entries || []) {
    const name = normalizeEntryName(e.name);
    if (!name || name.endsWith('/')) continue;
    if (name === 'manifest.json') {
      if (sawManifest) continue;
      sawManifest = true;
      const m = {};
      for (const [k, v] of Object.entries(manifest || {})) {
        if (k !== 'provenance' && k !== 'sha256' && k !== 'signature') m[k] = v;
      }
      items.push([name, () => Buffer.from(canonicalJson(m), 'utf8')]);
    } else {
      // data 可为 Buffer 或 getData() 惰性读取：大包哈希逐条目驻留，不全量入内存
      items.push([name, () => (typeof e.getData === 'function'
        ? e.getData() : e.data || Buffer.alloc(0))]);
    }
  }
  if (!sawManifest) {
    const m = {};
    for (const [k, v] of Object.entries(manifest || {})) {
      if (k !== 'provenance' && k !== 'sha256' && k !== 'signature') m[k] = v;
    }
    items.push(['manifest.json', () => Buffer.from(canonicalJson(m), 'utf8')]);
  }
  items.sort((a, b) => Buffer.compare(Buffer.from(a[0], 'utf8'), Buffer.from(b[0], 'utf8')));
  for (const [name, getData] of items) {
    const data = getData();
    hash.update(Buffer.from(name, 'utf8')); hash.update(Buffer.from([0]));
    hash.update(Buffer.from(String(data.length), 'ascii')); hash.update(Buffer.from([0]));
    hash.update(data); hash.update(Buffer.from([0]));
  }
  return hash.digest('hex');
}

/* 溯源字段是包内自报数据：限长 + 去控制字符，防确认弹窗伪造行。 */
function cleanField(v) {
  return String(v == null ? '' : v).replace(/[\u0000-\u001f\u007f]/g, ' ').trim().slice(0, 120);
}

function normalizeEntryName(name) {
  return String(name || '').replace(/^\.\//, '');
}
function findEntryData(entries, name) {
  const target = normalizeEntryName(name);
  const hit = (entries || []).find((e) => normalizeEntryName(e.name) === target);
  return hit ? hit.data : null;
}

/**
 * 给一组包内文件注入 provenance，返回 {entries, manifest}（不改入参）。
 * entries: [{name, data:Buffer}]；manifest: 已解析的 manifest 对象。
 * opts: {author, sharedBy, sharedAt, source, entry}
 *   entry 为打包时实际选中的入口，manifest 未声明 entry 时补写，
 *   保证导入端按 manifest.entry 能重算同一哈希。
 */
function injectProvenance(entries, manifest, opts) {
  opts = opts || {};
  const next = JSON.parse(JSON.stringify(manifest || {}));
  if (!next.entry && opts.entry) next.entry = opts.entry;
  const sharedBy = cleanField(opts.sharedBy || '');
  const author = cleanField(next.author || opts.author || '');
  next.provenance = {
    author,
    source: cleanField(opts.source || SOURCE_DESKTOP),
    sharedBy,
    sharedAt: cleanField(opts.sharedAt || new Date().toISOString()),
    packageSha256: computePackageSha256(entries, next)
  };
  if (opts.distributionId) next.provenance.distributionId = opts.distributionId;
  const manifestData = Buffer.from(JSON.stringify(next, null, 2), 'utf8');
  const out = [];
  let replaced = false;
  for (const e of entries || []) {
    if (normalizeEntryName(e.name) === 'manifest.json') {
      if (!replaced) { out.push({ name: 'manifest.json', data: manifestData }); replaced = true; }
      // 重复 manifest 条目丢弃，只保留注入后的一份
    } else out.push(e);
  }
  if (!replaced) out.unshift({ name: 'manifest.json', data: manifestData });
  return { entries: out, manifest: next };
}

function safeHostname() {
  try { return os.hostname().replace(/\.local$/, ''); } catch (_) { return ''; }
}

/**
 * 检视一个 .stardock/ZIP Buffer 的溯源信息（不抛错，坏包返回 error）。
 * 返回 {manifest, provenance, hashOk, computedSha256, legacy, error}
 *   hashOk: true 一致 / false 不一致（警告）/ null 无哈希可校验（旧包等）
 *   legacy: 无 manifest 或无 provenance（来源未知，照常导入）
 */
function inspectEntries(entries, readEntry) {
  const empty = { manifest: null, provenance: null, hashOk: null,
    computedSha256: null, legacy: true, error: null };
  const manEntry = entries.find((e) => normalizeEntryName(e.name) === 'manifest.json');
  if (!manEntry) return empty;
  let manifest;
  try {
    manifest = JSON.parse(readEntry(manEntry).toString('utf8'));
    if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) {
      throw new Error('manifest 不是对象');
    }
  } catch (e) {
    return Object.assign({}, empty, { error: 'manifest 无法解析：' + String(e.message || e) });
  }
  const provenance = manifest.provenance && typeof manifest.provenance === 'object' &&
    !Array.isArray(manifest.provenance) ? manifest.provenance : null;
  if (!provenance) {
    return { manifest, provenance: null, hashOk: null,
      computedSha256: null, legacy: true, error: null };
  }
  let computedSha256 = null, hashOk = null;
  if (typeof provenance.packageSha256 === 'string' && provenance.packageSha256) {
    try {
      // 逐条目惰性读取算哈希（加密包对密文条目算，无密钥也可校验完整性）
      const all = entries.map((e) => ({ name: e.name, getData: () => readEntry(e) }));
      computedSha256 = computePackageSha256(all, manifest);
      hashOk = computedSha256 === provenance.packageSha256.trim().toLowerCase();
    } catch (e) {
      return { manifest, provenance, hashOk: null, computedSha256: null,
        legacy: false, error: '内容哈希无法校验：' + String(e.message || e) };
    }
  }
  return { manifest, provenance, hashOk, computedSha256, legacy: false, error: null };
}

function inspectPackageBuffer(buffer) {
  const empty = { manifest: null, provenance: null, hashOk: null,
    computedSha256: null, legacy: true, error: null };
  let entries;
  try {
    entries = listEntries(buffer).filter((e) => !e.isDir);
  } catch (e) {
    return Object.assign({}, empty, { error: String(e.message || e) });
  }
  return inspectEntries(entries, (e) => extractEntry(buffer, e));
}

/** 同 inspectPackageBuffer，但按文件逐条目读取，大包不整包驻留内存。 */
function inspectPackageFile(filePath) {
  const empty = { manifest: null, provenance: null, hashOk: null,
    computedSha256: null, legacy: true, error: null };
  let entries;
  try {
    entries = listEntriesFromFile(filePath).entries.filter((e) => !e.isDir);
  } catch (e) {
    return Object.assign({}, empty, { error: String(e.message || e) });
  }
  return inspectEntries(entries, (e) => extractEntryFromFile(filePath, e));
}

/** 导入确认弹窗用的溯源说明（中文，与主进程现有弹窗一致）。 */
function formatProvenanceDetail(info) {
  info = info || {};
  const manifest = info.manifest || {};
  const lines = [];
  if (manifest.name) {
    lines.push('名称：' + cleanField(manifest.name) +
      (manifest.version ? '（版本 ' + cleanField(manifest.version) + '）' : ''));
  }
  const prov = info.provenance;
  if (!prov) {
    lines.push('来源：未知（旧包，无溯源信息）');
    if (manifest.author) lines.push('作者：' + cleanField(manifest.author));
    if (info.error) lines.push('溯源读取失败：' + cleanField(info.error));
    return lines.join('\n');
  }
  lines.push('作者：' + (cleanField(prov.author || manifest.author) || '未知'));
  lines.push('来源：' + (cleanField(prov.source) || '未知'));
  lines.push('分享者：' + (cleanField(prov.sharedBy) || '未知'));
  if (prov.sharedAt) lines.push('分享时间：' + cleanField(prov.sharedAt));
  if (info.hashOk === true) {
    lines.push('内容哈希：校验一致 ✓');
  } else if (info.hashOk === false) {
    lines.push('⚠ 警告：内容哈希不一致，包在分享后可能已被修改，请确认来源可信后再导入。');
  } else {
    lines.push('内容哈希：未提供或无法校验' + (info.error ? '（' + cleanField(info.error) + '）' : ''));
  }
  return lines.join('\n');
}

module.exports = {
  SOURCE_DESKTOP, canonicalJson, manifestWithoutProvenance,
  entryNameOf, iconNameOf, computePackageSha256,
  injectProvenance, inspectPackageBuffer, inspectPackageFile, formatProvenanceDetail
};
