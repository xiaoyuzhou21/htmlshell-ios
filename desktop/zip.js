// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * zip.js — 零依赖 ZIP 解压（Node 内置 zlib）
 * 支持：store(0) / deflate(8)、UTF-8 文件名、目录条目、CRC32 校验。
 * 防护：路径穿越（../、绝对路径、盘符）、符号链接条目、加密条目、
 *       条目数/解压总量/单文件大小上限（zip bomb 基础防护）。
 * 不支持：ZIP64、bzip2/lzma 等压缩方法、加密 —— 明确抛错，不静默失败。
 */
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');
const { sanitizeEntryPath } = require('./shared.js');

const LIMITS = { maxEntries: 10000, maxTotalBytes: 512 * 1024 * 1024,
  maxFileBytes: 256 * 1024 * 1024,
  /* zip 炸弹压缩比上限（与 iOS/Android 同口径）：总量 >128MB 且
   * 压缩比 >100:1 拒绝；单条目 >16MB 且 >100:1 同样拒绝。 */
  bombMinTotalBytes: 128 * 1024 * 1024, bombMinFileBytes: 16 * 1024 * 1024,
  maxRatio: 100 };

/* CRC32（IEEE） */
const CRC_TABLE = (() => {
  const table = new Int32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c;
  }
  return table;
})();
/* ZIP filename decode: UTF-8 flag -> utf8; else valid-UTF8 sniff,
 * else GB18030 (Windows Chinese zips), mirroring iOS unzip_min. */
function decodeZipName(nameBuf, flags) {
  if (flags & 0x800) return nameBuf.toString('utf8');
  try { return new TextDecoder('utf-8', { fatal: true }).decode(nameBuf); }
  catch (e) {
    try { return new TextDecoder('gb18030').decode(nameBuf); }
    catch (e2) { return nameBuf.toString('latin1'); }
  }
}
/* Node ≥20.15 / Electron 内置 zlib.crc32（原生，实测 20MiB
 * 93ms→7ms）；增量语义与本模块一致（prev 传上次返回值）。
 * 老运行时无此函数时回退 JS 查表，结果逐位相同。 */
const nativeCrc32 = typeof zlib.crc32 === 'function' ? zlib.crc32 : null;
function crc32(buf, prev) {
  if (nativeCrc32) {
    return (prev == null ? nativeCrc32(buf) : nativeCrc32(buf, prev)) >>> 0;
  }
  // prev 为上一次 crc32 的返回值（已异或收尾），支持增量计算大文件
  let c = prev == null ? 0xffffffff : (prev ^ 0xffffffff) >>> 0;
  for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

/** 找 End Of Central Directory 记录（从尾部回扫，容忍注释）。 */
function findEOCD(buf) {
  const min = 22;
  if (buf.length < min) throw new Error('文件太小，不是 ZIP');
  const scan = Math.min(buf.length, min + 65536);
  for (let i = buf.length - min; i >= buf.length - scan; i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) {
      const commentLen = buf.readUInt16LE(i + 20);
      if (i + min + commentLen === buf.length) return i;
    }
  }
  throw new Error('找不到 ZIP 中央目录（EOCD），文件可能已损坏');
}

/**
 * 解析中央目录，返回条目清单（不解压）。
 * entry: {name, method, compressedSize, size, crc, localOffset, isDir, externalAttrs, flags}
 */
function listEntries(buf) {
  const eocd = findEOCD(buf);
  const total = buf.readUInt16LE(eocd + 10);
  const cdSize = buf.readUInt32LE(eocd + 12);
  const cdOffset = buf.readUInt32LE(eocd + 16);
  if (total === 0xffff || cdSize === 0xffffffff || cdOffset === 0xffffffff) {
    throw new Error('暂不支持 ZIP64 格式，请重新打包为普通 ZIP');
  }
  if (total > LIMITS.maxEntries) throw new Error('ZIP 条目过多（>' + LIMITS.maxEntries + '）');
  if (cdOffset + cdSize > buf.length) throw new Error('ZIP 中央目录越界，文件已损坏');

  const entries = [];
  let p = cdOffset;
  for (let i = 0; i < total; i++) {
    if (p + 46 > buf.length || buf.readUInt32LE(p) !== 0x02014b50) {
      throw new Error('ZIP 中央目录损坏（第 ' + i + ' 条）');
    }
    const flags = buf.readUInt16LE(p + 8);
    const method = buf.readUInt16LE(p + 10);
    const crc = buf.readUInt32LE(p + 16);
    const compressedSize = buf.readUInt32LE(p + 20);
    const size = buf.readUInt32LE(p + 24);
    const nameLen = buf.readUInt16LE(p + 28);
    const extraLen = buf.readUInt16LE(p + 30);
    const commentLen = buf.readUInt16LE(p + 32);
    const externalAttrs = buf.readUInt32LE(p + 38);
    const localOffset = buf.readUInt32LE(p + 42);
    if (nameLen === 0 || p + 46 + nameLen + extraLen + commentLen > cdOffset + cdSize ||
        p + 46 + nameLen + extraLen + commentLen > buf.length) {
      throw new Error('ZIP 中央目录条目越界（nameLen/extra/comment），文件已损坏');
    }
    const nameBuf = buf.subarray(p + 46, p + 46 + nameLen);
    const name = decodeZipName(nameBuf, flags);
    entries.push({
      name, method, flags, crc, compressedSize, size, externalAttrs, localOffset,
      nameBuf: Buffer.from(nameBuf),
      isDir: name.endsWith('/') || name.endsWith('\\')
    });
    p += 46 + nameLen + extraLen + commentLen;
  }
  return entries;
}

/** 解出单个条目内容 Buffer（含 CRC 校验）。 */
function extractEntry(buf, entry) {
  const p = entry.localOffset;
  if (p + 30 > buf.length || buf.readUInt32LE(p) !== 0x04034b50) {
    throw new Error('ZIP 本地文件头损坏：' + entry.name);
  }
  const nameLen = buf.readUInt16LE(p + 26);
  const extraLen = buf.readUInt16LE(p + 28);
  /* CD/local 头一致性：方法/标志/nameLen/名字节须与中央目录一致，
   * 否则确认的是一个条目、解出的是另一个（差分包）。数据描述符
   * 标志位 0x8 允许差异（流式打包）。 */
  const localMethod = buf.readUInt16LE(p + 8);
  const localFlags = buf.readUInt16LE(p + 6);
  if (localMethod !== entry.method ||
      (localFlags & ~0x8) !== (entry.flags & ~0x8) ||
      (entry.nameBuf && nameLen !== entry.nameBuf.length)) {
    throw new Error('ZIP 本地文件头与中央目录不一致，已拒绝：' + entry.name);
  }
  if (p + 30 + nameLen + extraLen > buf.length) {
    throw new Error('ZIP 本地文件头越界（nameLen/extra），已拒绝：' + entry.name);
  }
  if (entry.nameBuf &&
      !buf.subarray(p + 30, p + 30 + nameLen).equals(entry.nameBuf)) {
    throw new Error('ZIP 本地文件头与中央目录不一致，已拒绝：' + entry.name);
  }
  const dataStart = p + 30 + nameLen + extraLen;
  const dataEnd = dataStart + entry.compressedSize;
  if (dataEnd > buf.length) throw new Error('ZIP 数据越界：' + entry.name);
  const raw = buf.subarray(dataStart, dataEnd);
  let out;
  if (entry.method === 0) out = Buffer.from(raw);
  else if (entry.method === 8) out = zlib.inflateRawSync(raw, { maxOutputLength: Math.max(1, Math.min(LIMITS.maxFileBytes, entry.size)) });
  else throw new Error('不支持的 ZIP 压缩方法 ' + entry.method + '（仅 store/deflate）：' + entry.name);
  if (out.length !== entry.size) throw new Error('ZIP 解压大小不符：' + entry.name);
  if (crc32(out) !== entry.crc) throw new Error('ZIP CRC 校验失败：' + entry.name);
  return out;
}

/* 碰撞键：NFC + 小写。macOS/Windows 文件系统大小写不敏感且可能做
 * Unicode 规范化，'A.txt'/'a.txt'、NFC/NFD 同名在落盘时会互相覆盖，
 * 后写条目静默顶掉先写条目（内容不确定），整包拒绝。 */
function collisionKey(rel) {
  return rel.normalize('NFC').toLowerCase();
}

/** 全量校验条目清单并生成落盘计划（穿越/符号链接/加密条目/限额/
 * 重复与 NFC·小写碰撞/文件-目录同名冲突）。 */
function planExtraction(entries) {
  if (!Array.isArray(entries) || entries.length === 0) {
    throw new Error('ZIP 是空的（没有文件），已拒绝导入');
  }
  const plan = [];
  let totalBytes = 0;
  let totalCompressed = 0;
  const fileKeys = new Map(); // collisionKey -> rel（文件）
  const dirKeys = new Map();  // collisionKey -> rel（显式目录条目 + 隐式父级）
  const claimDirs = (rel, isSelfDir) => {
    const parts = rel.split('/');
    const upto = isSelfDir ? parts.length : parts.length - 1;
    for (let i = 1; i <= upto; i++) {
      const dirRel = parts.slice(0, i).join('/');
      const key = collisionKey(dirRel);
      if (fileKeys.has(key)) {
        throw new Error('ZIP 路径冲突（文件与目录同名），已拒绝：' + rel);
      }
      const prev = dirKeys.get(key);
      if (prev !== undefined && prev !== dirRel) {
        throw new Error('ZIP 含大小写/Unicode 规范化碰撞的目录，已拒绝：' +
          prev + ' 与 ' + dirRel);
      }
      dirKeys.set(key, dirRel);
    }
  };
  for (const e of entries) {
    if (e.flags & 0x1) throw new Error('ZIP 含加密条目，无法导入：' + e.name);
    // Unix 符号链接：externalAttrs 高 16 位为 mode，文件类型 0o120000
    const mode = (e.externalAttrs >>> 16) & 0xffff;
    if ((mode & 0o170000) === 0o120000) throw new Error('ZIP 含符号链接条目，已拒绝：' + e.name);
    if ((mode & 0o170000) !== 0 && (mode & 0o170000) !== 0o100000 &&
        (mode & 0o170000) !== 0o040000) {
      throw new Error('ZIP 含特殊文件条目，已拒绝：' + e.name);
    }
    if (e.isDir) {
      const dirRel = sanitizeEntryPath(e.name);
      if (dirRel === null && e.name.replace(/[/\\]/g, '') !== '') {
        throw new Error('ZIP 含非法目录路径，已拒绝：' + e.name);
      }
      if (dirRel !== null) claimDirs(dirRel, true);
      continue;
    }
    const rel = sanitizeEntryPath(e.name);
    if (rel === null) throw new Error('ZIP 含路径穿越/非法路径条目，已拒绝：' + e.name);
    const key = collisionKey(rel);
    if (fileKeys.has(key)) {
      throw new Error('ZIP 含重复/大小写·Unicode 规范化碰撞条目，已拒绝：' +
        fileKeys.get(key) + ' 与 ' + rel);
    }
    if (dirKeys.has(key)) {
      throw new Error('ZIP 路径冲突（文件与目录同名），已拒绝：' + rel);
    }
    claimDirs(rel, false);
    fileKeys.set(key, rel);
    if (e.size > LIMITS.maxFileBytes) throw new Error('ZIP 单文件过大：' + e.name);
    if (e.size > LIMITS.bombMinFileBytes &&
        (e.compressedSize === 0 || e.size / e.compressedSize > LIMITS.maxRatio)) {
      throw new Error('ZIP 压缩比异常（疑似 zip 炸弹），已拒绝：' + e.name);
    }
    totalBytes += e.size;
    totalCompressed += e.compressedSize;
    if (totalBytes > LIMITS.maxTotalBytes) throw new Error('ZIP 解压总量过大（>' + (LIMITS.maxTotalBytes / 1048576) + 'MB）');
    plan.push({ entry: e, rel });
  }
  if (plan.length === 0) {
    throw new Error('ZIP 里没有可导入的文件（只有目录/空条目），已拒绝导入');
  }
  if (totalBytes > LIMITS.bombMinTotalBytes &&
      (totalCompressed === 0 || totalBytes / totalCompressed > LIMITS.maxRatio)) {
    throw new Error('ZIP 压缩比异常（疑似 zip 炸弹），已拒绝');
  }
  return { plan, totalBytes };
}

/* 落盘前全量预检 + 逐级建目录：dest 内预置的符号链接父级会把写入
 * 带出 destRoot（词法 containment 拦不住），预置的末级文件/链接/
 * 硬链接会被覆盖截断。预检先于任何写入；末级用 wx（O_EXCL）创建，
 * 已存在即失败，绝不跟随链接、绝不截断硬链接指向的外部文件。 */
function checkParentComponents(destRoot, rel, verified) {
  const parts = rel.split('/').slice(0, -1);
  let cur = destRoot;
  for (const part of parts) {
    cur = path.join(cur, part);
    // 预检阶段尚未写任何文件，同一父级验过一次即可复用结论
    // （千文件包省掉逐文件重复 lstat）；写盘阶段 ensureParentDirs
    // 仍逐级复验，预检缓存不构成安全边界的放松。
    if (verified && verified.has(cur)) continue;
    let st;
    try { st = fs.lstatSync(cur); } catch (err) {
      if (err.code === 'ENOENT') return; // 更深层级必然也不存在
      throw err;
    }
    if (st.isSymbolicLink() || !st.isDirectory()) {
      throw new Error('ZIP 解压路径父级是符号链接/非目录，已拒绝：' + rel);
    }
    if (verified) verified.add(cur);
  }
}
function ensureParentDirs(destRoot, rel, madeDirs) {
  const parts = rel.split('/').slice(0, -1);
  let cur = destRoot;
  for (const part of parts) {
    cur = path.join(cur, part);
    // 本轮已建/已验的目录跳过 mkdir（免 EEXIST 异常开销），
    // 但 lstat 复验不省：防预检后父级被换成符号链接。
    if (!madeDirs || !madeDirs.has(cur)) {
      try {
        fs.mkdirSync(cur);
      } catch (err) {
        if (err.code !== 'EEXIST') throw err;
      }
      if (madeDirs) madeDirs.add(cur);
    }
    const st = fs.lstatSync(cur);
    if (st.isSymbolicLink() || !st.isDirectory()) {
      throw new Error('ZIP 解压路径父级是符号链接/非目录，已拒绝：' + rel);
    }
  }
}
function writePlan(plan, destDir, readEntry) {
  const destRoot = path.resolve(destDir);
  const verifiedParents = new Set();
  const madeDirs = new Set();
  // 预检：任一末级已存在（文件/链接/硬链接/目录）或父级异常，
  // 在写任何文件之前整包拒绝，不留半成品。
  for (const { entry, rel } of plan) {
    const target = path.resolve(destRoot, ...rel.split('/'));
    if (target !== destRoot && !target.startsWith(destRoot + path.sep)) {
      throw new Error('ZIP 路径穿越已拦截：' + entry.name);
    }
    checkParentComponents(destRoot, rel, verifiedParents);
    let exists = true;
    try { fs.lstatSync(target); } catch (err) {
      if (err.code === 'ENOENT') exists = false; else throw err;
    }
    if (exists) {
      throw new Error('ZIP 解压目标已存在，拒绝覆盖：' + rel);
    }
  }
  let rootStat = null;
  try { rootStat = fs.lstatSync(destRoot); } catch (err) {
    if (err.code !== 'ENOENT') throw err;
  }
  if (rootStat && (rootStat.isSymbolicLink() || !rootStat.isDirectory())) {
    throw new Error('ZIP 解压目标是符号链接/非目录，已拒绝');
  }
  fs.mkdirSync(destRoot, { recursive: true });
  const files = [];
  for (const { entry, rel } of plan) {
    const target = path.resolve(destRoot, ...rel.split('/'));
    const data = readEntry(entry);
    ensureParentDirs(destRoot, rel, madeDirs);
    // wx = O_CREAT|O_EXCL：预检后被换入的链接/硬链接也写不穿。
    fs.writeFileSync(target, data, { flag: 'wx' });
    files.push(rel);
  }
  return files;
}

/**
 * 把 ZIP Buffer 解压到 destDir。
 * 返回 {files: [相对POSIX路径...], totalBytes}
 * 任一路径穿越/符号链接/加密条目直接抛错（整包拒绝，不部分落盘后装没事）。
 * 先全量校验再写盘，避免写一半。
 */
function extractZip(buf, destDir) {
  const { plan, totalBytes } = planExtraction(listEntries(buf));
  const files = writePlan(plan, destDir, (entry) => extractEntry(buf, entry));
  return { files, totalBytes };
}

/**
 * 同 extractZip，但从文件按条目读取（不整包驻留内存，大包导入内存恒定
 * 于最大单文件）。校验口径与 extractZip 完全一致（共用 planExtraction）。
 */
function extractZipFromFile(filePath, destDir) {
  const { entries, fileSize } = listEntriesFromFile(filePath);
  const { plan, totalBytes } = planExtraction(entries);
  // 全程单 fd：原实现逐条目 open/fstat/close，千文件包多出
  // 数千次系统调用；校验口径不变（同一 extractEntryFromFd）。
  const fd = fs.openSync(filePath, fs.constants.O_RDONLY | (fs.constants.O_NONBLOCK || 0));
  try {
    const st = fs.fstatSync(fd);
    if (!st.isFile()) throw new Error('不是普通文件：' + filePath);
    const files = writePlan(plan, destDir,
      (entry) => extractEntryFromFd(fd, entry, fileSize));
    return { files, totalBytes };
  } finally { fs.closeSync(fd); }
}

/* ---------------- 按文件描述符读 ZIP（不整包驻留内存） ----------------
 * peek/加密导入走这里：只读尾部 EOCD + 中央目录 + 需要的那几个条目，
 * 200MB 包窥视 manifest 时内存占用与包大小无关。 */
function readExactAt(fd, length, position) {
  const buf = Buffer.alloc(length);
  let got = 0;
  while (got < length) {
    const n = fs.readSync(fd, buf, got, length - got, position + got);
    if (n === 0) throw new Error('ZIP 文件被截断，文件已损坏');
    got += n;
  }
  return buf;
}
function listEntriesFromFile(filePath) {
  const fd = fs.openSync(filePath, fs.constants.O_RDONLY | (fs.constants.O_NONBLOCK || 0));
  try {
    const st = fs.fstatSync(fd);
    if (!st.isFile()) throw new Error('不是普通文件：' + filePath);
    const size = st.size;
    if (size < 22) throw new Error('文件太小，不是 ZIP');
    const tailLen = Math.min(size, 22 + 65536);
    const tail = readExactAt(fd, tailLen, size - tailLen);
    let eocd = -1;
    for (let i = tail.length - 22; i >= 0; i--) {
      if (tail.readUInt32LE(i) === 0x06054b50 &&
          i + 22 + tail.readUInt16LE(i + 20) === tail.length) { eocd = i; break; }
    }
    if (eocd < 0) throw new Error('找不到 ZIP 中央目录（EOCD），文件可能已损坏');
    const total = tail.readUInt16LE(eocd + 10);
    const cdSize = tail.readUInt32LE(eocd + 12);
    const cdOffset = tail.readUInt32LE(eocd + 16);
    if (total === 0xffff || cdSize === 0xffffffff || cdOffset === 0xffffffff) {
      throw new Error('暂不支持 ZIP64 格式，请重新打包为普通 ZIP');
    }
    if (total > LIMITS.maxEntries) throw new Error('ZIP 条目过多（>' + LIMITS.maxEntries + '）');
    if (cdOffset + cdSize > size) throw new Error('ZIP 中央目录越界，文件已损坏');
    // 中央目录本身也限大小：条目数已限，单条名长有界，防伪造 cdSize 撑内存
    if (cdSize > 32 * 1024 * 1024) throw new Error('ZIP 中央目录过大，文件已损坏');
    const cd = readExactAt(fd, cdSize, cdOffset);
    const entries = [];
    let p = 0;
    for (let i = 0; i < total; i++) {
      if (p + 46 > cd.length || cd.readUInt32LE(p) !== 0x02014b50) {
        throw new Error('ZIP 中央目录损坏（第 ' + i + ' 条）');
      }
      const flags = cd.readUInt16LE(p + 8);
      const method = cd.readUInt16LE(p + 10);
      const crc = cd.readUInt32LE(p + 16);
      const compressedSize = cd.readUInt32LE(p + 20);
      const entrySize = cd.readUInt32LE(p + 24);
      const nameLen = cd.readUInt16LE(p + 28);
      const extraLen = cd.readUInt16LE(p + 30);
      const commentLen = cd.readUInt16LE(p + 32);
      const externalAttrs = cd.readUInt32LE(p + 38);
      const localOffset = cd.readUInt32LE(p + 42);
      if (nameLen === 0 || p + 46 + nameLen + extraLen + commentLen > cd.length) {
        throw new Error('ZIP 中央目录条目越界（nameLen/extra/comment，第 ' + i + ' 条）');
      }
      const nameBuf = cd.subarray(p + 46, p + 46 + nameLen);
      const name = decodeZipName(nameBuf, flags);
      entries.push({
        name, method, flags, crc, compressedSize, size: entrySize,
        externalAttrs, localOffset, nameBuf: Buffer.from(nameBuf),
        isDir: name.endsWith('/') || name.endsWith('\\')
      });
      p += 46 + nameLen + extraLen + commentLen;
    }
    return { entries, fileSize: size };
  } finally { fs.closeSync(fd); }
}
/** 条目压缩数据在文件中的 [start, start+compressedSize) 区间。 */
function entryDataRangeFromFile(fd, entry, fileSize) {
  const head = readExactAt(fd, 30, entry.localOffset);
  if (head.readUInt32LE(0) !== 0x04034b50) {
    throw new Error('ZIP 本地文件头损坏：' + entry.name);
  }
  const localNameLen = head.readUInt16LE(26);
  const localExtraLen = head.readUInt16LE(28);
  if (head.readUInt16LE(8) !== entry.method ||
      (head.readUInt16LE(6) & ~0x8) !== (entry.flags & ~0x8) ||
      (entry.nameBuf && localNameLen !== entry.nameBuf.length)) {
    throw new Error('ZIP 本地文件头与中央目录不一致，已拒绝：' + entry.name);
  }
  if (entry.nameBuf) {
    const localName = readExactAt(fd, localNameLen, entry.localOffset + 30);
    if (!localName.equals(entry.nameBuf)) {
      throw new Error('ZIP 本地文件头与中央目录不一致，已拒绝：' + entry.name);
    }
  }
  const start = entry.localOffset + 30 + localNameLen + localExtraLen;
  if (start > fileSize || start + entry.compressedSize > fileSize) {
    throw new Error('ZIP 数据越界：' + entry.name);
  }
  return start;
}
/** 从已打开的 fd 读单个条目并解压（只驻留该条目，含 CRC 校验）。 */
function extractEntryFromFd(fd, entry, fileSize) {
  const start = entryDataRangeFromFile(fd, entry, fileSize);
  if (entry.compressedSize > LIMITS.maxFileBytes + 1024 * 1024) {
    throw new Error('ZIP 单文件过大：' + entry.name);
  }
  const raw = readExactAt(fd, entry.compressedSize, start);
  let out;
  if (entry.method === 0) out = raw;
  else if (entry.method === 8) out = zlib.inflateRawSync(raw, { maxOutputLength: Math.max(1, Math.min(LIMITS.maxFileBytes, entry.size)) });
  else throw new Error('不支持的 ZIP 压缩方法 ' + entry.method + '（仅 store/deflate）：' + entry.name);
  if (out.length !== entry.size) throw new Error('ZIP 解压大小不符：' + entry.name);
  if (crc32(out) !== entry.crc) throw new Error('ZIP CRC 校验失败：' + entry.name);
  return out;
}
/** 从文件读单个条目并解压（只驻留该条目，含 CRC 校验）。 */
function extractEntryFromFile(filePath, entry) {
  const fd = fs.openSync(filePath, fs.constants.O_RDONLY | (fs.constants.O_NONBLOCK || 0));
  try {
    const st = fs.fstatSync(fd);
    return extractEntryFromFd(fd, entry, st.size);
  } finally { fs.closeSync(fd); }
}

module.exports = {
  listEntries, extractEntry, extractZip, extractZipFromFile, planExtraction, crc32, LIMITS,
  listEntriesFromFile, extractEntryFromFile, entryDataRangeFromFile, readExactAt
};
