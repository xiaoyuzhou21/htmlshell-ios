/* 星坞零门槛试玩核心：分享页/PWA 共用。
 * 没装星坞也能先玩：下载 .stardock/.zip/.html → 浏览器内解包 →
 * 沙箱 iframe 运行。零依赖；ZIP 解析只支持 stored/deflate，
 * 带限额与路径穿越防护；加密包不在浏览器解密，引导装 App。 */
(function (global) {
  'use strict';
  var MAX_PACKAGE = 20 * 1024 * 1024;
  var MAX_ENTRIES = 500;
  var MAX_TOTAL = 50 * 1024 * 1024;

  function fail(code, msg) { var e = new Error(msg || code); e.code = code; return e; }

  /* CRC32（IEEE）：与桌面 zip.js 同口径，解包后逐条校验，
   * 中央目录登记的 CRC 对不上即整包拒绝，不运行损坏内容。 */
  var CRC_TABLE = null;
  function crc32(bytes) {
    if (!CRC_TABLE) {
      CRC_TABLE = [];
      for (var n = 0; n < 256; n++) {
        var c = n;
        for (var k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
        CRC_TABLE[n] = c >>> 0;
      }
    }
    var crc = 0xffffffff;
    for (var i = 0; i < bytes.length; i++) {
      crc = CRC_TABLE[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8);
    }
    return (crc ^ 0xffffffff) >>> 0;
  }

  /* ZIP 条目路径校验（与桌面 shared.js sanitizeEntryPath 同口径）：
   * 拒绝绝对路径/盘符/.. 段/NUL/控制符/冒号（NTFS ADS）/
   * 分段尾随点空格（Windows 剥掉后可变穿越）/保留设备名。
   * 合法返回相对 POSIX 路径，非法返回 null。 */
  function sanitizeEntryPath(name) {
    if (typeof name !== 'string' || !name) return null;
    if (name.indexOf('\0') !== -1) return null;
    var p = name.replace(/\\/g, '/');
    if (p.charAt(0) === '/') return null;
    if (/^[a-zA-Z]:/.test(p)) return null;
    var parts = p.split('/');
    var out = [];
    for (var i = 0; i < parts.length; i++) {
      var seg = parts[i];
      if (seg === '' || seg === '.') continue;
      if (seg === '..') return null;
      if (/[\x00-\x1f\x7f:]/.test(seg) || /[. ]$/.test(seg)) return null;
      if (/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\.|$)/i.test(seg)) return null;
      out.push(seg);
    }
    if (!out.length) return null;
    return out.join('/');
  }

  /* 碰撞键：NFC + 小写（与桌面 zip.js collisionKey 同口径）。
   * 'A.txt'/'a.txt'、NFC/NFD 双胞胎在大小写不敏感/规范化文件
   * 系统上落盘互相覆盖，整包拒绝，不让后写条目静默顶掉先写。 */
  function collisionKey(rel) { return rel.normalize('NFC').toLowerCase(); }

  /* HTML 内容校验：空文件/纯空白拒绝；含 NUL 的二进制垃圾拒绝；
   * 无任何标签形态的纯文本拒绝（不当 HTML 存入/运行）。
   * 合法片段（<div>…）与完整文档都放行。 */
  function validateHTML(html) {
    var text = String(html == null ? '' : html).replace(/^\uFEFF/, '');
    if (!text.trim()) throw fail('empty', '文件是空的，没有可运行的 HTML 内容');
    if (text.indexOf('\0') !== -1) throw fail('not-html', '文件含二进制数据，不是 HTML');
    if (!/<(!doctype\s+html|html[\s>]|head[\s>]|body[\s>]|[a-z][a-z0-9-]*(\s[^>]*)?\/?>)/i.test(text)) {
      throw fail('not-html', '文件内容不像 HTML（没有标签），已拒绝');
    }
    return text;
  }

  async function inflateRaw(bytes, expected) {
    if (typeof DecompressionStream === 'undefined') throw fail('no-inflate', '浏览器不支持解压');
    var stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
    var reader = stream.getReader();
    var chunks = [], total = 0;
    for (;;) {
      var part = await reader.read();
      if (part.done) break;
      total += part.value.byteLength;
      if (total > MAX_TOTAL || (expected != null && total > expected)) {
        try { await reader.cancel(); } catch (e) {}
        throw fail('too-large', '解压超出限额');
      }
      chunks.push(part.value);
    }
    var out = new Uint8Array(total), off = 0;
    chunks.forEach(function (c) { out.set(c, off); off += c.byteLength; });
    return out;
  }

  function findEOCD(view) {
    var min = Math.max(0, view.byteLength - 22 - 65536);
    for (var i = view.byteLength - 22; i >= min; i--) {
      if (view.getUint32(i, true) !== 0x06054b50) continue;
      /* 注释长度必须与文件尾精确吻合，防尾部拼接伪造 EOCD；
       * 多卷（分卷）包直接拒绝，不猜测解析。 */
      if (i + 22 + view.getUint16(i + 20, true) !== view.byteLength) continue;
      if (view.getUint16(i + 4, true) !== 0 || view.getUint16(i + 6, true) !== 0 ||
          view.getUint16(i + 8, true) !== view.getUint16(i + 10, true)) {
        throw fail('bad-zip', '分卷 ZIP 浏览器试玩不支持');
      }
      return i;
    }
    throw fail('bad-zip', '不是有效的 ZIP/.stardock 包');
  }

  /* 解析 ZIP → Map<path, Uint8Array>。拒绝加密条目/穿越路径/超限。 */
  async function unzip(buffer) {
    if (buffer.byteLength > MAX_PACKAGE) throw fail('too-large', '包超过 20MB，浏览器试玩上限');
    var view = new DataView(buffer);
    var eocd = findEOCD(view);
    var count = view.getUint16(eocd + 10, true);
    var cdSize = view.getUint32(eocd + 12, true);
    var cdOffset = view.getUint32(eocd + 16, true);
    if (count > MAX_ENTRIES) throw fail('too-many', '包内文件过多');
    /* ZIP64 哨兵值与越界中央目录一律拒绝，不猜测解析 */
    if (count === 0xffff || cdSize === 0xffffffff || cdOffset === 0xffffffff ||
        cdOffset > eocd || cdOffset + cdSize > buffer.byteLength) {
      throw fail('bad-zip', '中央目录越界或为 ZIP64，浏览器试玩不支持');
    }
    var dec = new TextDecoder('utf-8');
    var files = new Map();
    var fileKeys = new Map(); /* collisionKey -> rel（文件） */
    var dirKeys = new Map();  /* collisionKey -> rel（显式目录 + 隐式父级） */
    function claimDirs(rel, isSelfDir) {
      var parts = rel.split('/');
      var upto = isSelfDir ? parts.length : parts.length - 1;
      for (var i = 1; i <= upto; i++) {
        var dirRel = parts.slice(0, i).join('/');
        var key = collisionKey(dirRel);
        if (fileKeys.has(key)) {
          throw fail('bad-zip', '包内路径冲突（文件与目录同名），拒绝试玩：' + rel);
        }
        var prev = dirKeys.get(key);
        if (prev !== undefined && prev !== dirRel) {
          throw fail('bad-zip', '包内含大小写/Unicode 规范化碰撞的目录，拒绝试玩：' +
            prev + ' 与 ' + dirRel);
        }
        dirKeys.set(key, dirRel);
      }
    }
    var total = 0;
    var p = cdOffset;
    for (var n = 0; n < count; n++) {
      if (p + 46 > buffer.byteLength || view.getUint32(p, true) !== 0x02014b50) throw fail('bad-zip', '中央目录损坏');
      var flags = view.getUint16(p + 8, true);
      var method = view.getUint16(p + 10, true);
      var crc = view.getUint32(p + 16, true);
      var compSize = view.getUint32(p + 20, true);
      var rawSize = view.getUint32(p + 24, true);
      var nameLen = view.getUint16(p + 28, true);
      var extraLen = view.getUint16(p + 30, true);
      var commentLen = view.getUint16(p + 32, true);
      var extAttrs = view.getUint32(p + 38, true);
      var localOffset = view.getUint32(p + 42, true);
      if (p + 46 + nameLen + extraLen + commentLen > buffer.byteLength) throw fail('bad-zip', '中央目录条目越界');
      if (compSize === 0xffffffff || rawSize === 0xffffffff || localOffset === 0xffffffff) {
        throw fail('bad-zip', 'ZIP64 条目，浏览器试玩不支持');
      }
      var nameBytes = new Uint8Array(buffer, p + 46, nameLen);
      var name = dec.decode(nameBytes);
      p += 46 + nameLen + extraLen + commentLen;
      /* Unix 符号链接/特殊文件条目拒绝（与桌面 zip.js 同口径） */
      var mode = (extAttrs >>> 16) & 0xffff;
      if ((mode & 0o170000) === 0o120000) throw fail('bad-zip', '包内含符号链接条目，拒绝试玩：' + name);
      if ((mode & 0o170000) !== 0 && (mode & 0o170000) !== 0o100000 &&
          (mode & 0o170000) !== 0o040000) {
        throw fail('bad-zip', '包内含特殊文件条目，拒绝试玩：' + name);
      }
      if (name.endsWith('/') || name.endsWith('\\')) {
        var dirRel = sanitizeEntryPath(name);
        if (dirRel === null && name.replace(/[/\\]/g, '') !== '') {
          throw fail('traversal', '包内含非法目录路径，拒绝试玩：' + name);
        }
        if (dirRel !== null) claimDirs(dirRel, true);
        continue;
      }
      var norm = sanitizeEntryPath(name);
      if (norm === null) throw fail('traversal', '包内路径不安全：' + name);
      var key = collisionKey(norm);
      if (fileKeys.has(key)) {
        throw fail('bad-zip', '包内含重复/大小写·Unicode 规范化碰撞条目，拒绝试玩：' +
          fileKeys.get(key) + ' 与 ' + norm);
      }
      if (dirKeys.has(key)) {
        throw fail('bad-zip', '包内路径冲突（文件与目录同名），拒绝试玩：' + norm);
      }
      claimDirs(norm, false);
      fileKeys.set(key, norm);
      if (flags & 1) throw fail('encrypted', '加密包需在星坞 App 内打开');
      total += rawSize;
      if (rawSize > MAX_TOTAL || total > MAX_TOTAL) throw fail('too-large', '解包后超过 50MB');
      if (localOffset + 30 > buffer.byteLength || view.getUint32(localOffset, true) !== 0x04034b50) throw fail('bad-zip', '本地头损坏');
      var lNameLen = view.getUint16(localOffset + 26, true);
      var lExtraLen = view.getUint16(localOffset + 28, true);
      /* 本地头文件名必须与中央目录逐字节一致，防双解析器看不同路径 */
      if (lNameLen !== nameLen || localOffset + 30 + lNameLen > buffer.byteLength) {
        throw fail('bad-zip', '本地头与中央目录文件名不一致：' + name);
      }
      var lNameBytes = new Uint8Array(buffer, localOffset + 30, lNameLen);
      for (var bi = 0; bi < nameLen; bi++) {
        if (lNameBytes[bi] !== nameBytes[bi]) {
          throw fail('bad-zip', '本地头与中央目录文件名不一致：' + name);
        }
      }
      var dataStart = localOffset + 30 + lNameLen + lExtraLen;
      if (dataStart < 0 || dataStart + compSize > buffer.byteLength) throw fail('bad-zip', '条目越界');
      var comp = new Uint8Array(buffer, dataStart, compSize);
      var raw;
      if (method === 0) raw = comp.slice();
      else if (method === 8) raw = await inflateRaw(comp, rawSize);
      else throw fail('bad-method', '不支持的压缩方式 ' + method);
      if (raw.byteLength !== rawSize) throw fail('bad-zip', '解包大小不符');
      if (crc32(raw) !== crc) throw fail('bad-zip', 'CRC 校验失败，包已损坏：' + name);
      files.set(norm, raw);
    }
    return files;
  }

  function mime(path) {
    var ext = (path.split('.').pop() || '').toLowerCase();
    return {
      html: 'text/html', htm: 'text/html', js: 'text/javascript', mjs: 'text/javascript',
      css: 'text/css', json: 'application/json', svg: 'image/svg+xml', png: 'image/png',
      jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp',
      mp3: 'audio/mpeg', wav: 'audio/wav', mp4: 'video/mp4', wasm: 'application/wasm',
      txt: 'text/plain', md: 'text/plain'
    }[ext] || 'application/octet-stream';
  }

  /* 包文件 → 可运行入口 HTML：manifest.entry 优先，其次 index.html；
   * 相对资源引用改写为 blob URL（单文件包零改写）。 */
  function entryHTML(files) {
    var dec = new TextDecoder('utf-8');
    var entry = null, manifestOut = null;
    if (files.has('manifest.json')) {
      try {
        var manifest = JSON.parse(dec.decode(files.get('manifest.json')));
        manifestOut = {
          id: typeof manifest.id === 'string' ? manifest.id : null,
          name: typeof manifest.name === 'string' ? manifest.name : null,
          permissions: Array.isArray(manifest.permissions)
            ? manifest.permissions.filter(function (x) {
                return typeof x === 'string'; }) : null,
          networkAllowlist: Array.isArray(manifest.networkAllowlist)
            ? manifest.networkAllowlist.filter(function (x) {
                return typeof x === 'string'; }) : null,
          permissionReasons: manifest.permissionReasons &&
            typeof manifest.permissionReasons === 'object'
            ? manifest.permissionReasons : null
        };
        if (manifest.encrypted || manifest.encryption) throw fail('encrypted', '加密精选包需在星坞 App 内打开');
        if (manifest.entry && !String(manifest.entry).split('/').includes('..') && files.has(manifest.entry)) entry = manifest.entry;
      } catch (e) { if (e.code) throw e; /* manifest 坏则按普通包找入口 */ }
    }
    if (!entry) {
      var candidates = ['index.html', 'index.htm', 'main.html', 'home.html'];
      for (var i = 0; i < candidates.length; i++) if (files.has(candidates[i])) { entry = candidates[i]; break; }
    }
    if (!entry) {
      var htmls = Array.from(files.keys()).filter(function (k) { return /\.html?$/i.test(k); });
      if (htmls.length === 1) entry = htmls[0];
      else if (htmls.length > 1) entry = htmls.sort(function (a, b) { return a.length - b.length; })[0];
    }
    if (!entry) throw fail('no-entry', '包里没有可运行的 HTML 入口');
    var baseDir = entry.includes('/') ? entry.slice(0, entry.lastIndexOf('/') + 1) : '';
    var html = validateHTML(dec.decode(files.get(entry)));
    var blobURLs = [];
    html = html.replace(/<(script|link|img|audio|video|source|track)([^>]*?)\b(src|href)\s*=\s*(["'])([^"']+)\4/gi, function (m, tag, pre, attr, q, ref) {
      if (/^(https?:|data:|blob:|#|mailto:|javascript:)/i.test(ref)) return m;
      var clean = ref.split(/[?#]/)[0].replace(/^\.\//, '').replace(/^\//, '');
      var key = files.has(baseDir + clean) ? baseDir + clean : (files.has(clean) ? clean : null);
      if (!key) return m;
      var url = URL.createObjectURL(new Blob([files.get(key)], { type: mime(key) }));
      blobURLs.push(url);
      return '<' + tag + pre + attr + '=' + q + url + q;
    });
    return { html: html, entry: entry, blobURLs: blobURLs, manifest: manifestOut };
  }

  async function fetchFirst(urls) {
    var lastErr = null;
    for (var i = 0; i < urls.length; i++) {
      try {
        var r = await fetch(urls[i], { cache: 'no-store' });
        if (!r.ok) { lastErr = fail('http-' + r.status, '下载失败 ' + r.status); continue; }
        var len = Number(r.headers.get('content-length') || 0);
        if (len > MAX_PACKAGE) throw fail('too-large', '包超过 20MB，浏览器试玩上限');
        /* 流式读取并在超限时立即中断：无 content-length 或谎报长度
         * 的响应也不能把整包灌进内存后才被发现。 */
        if (r.body && r.body.getReader) {
          var reader = r.body.getReader(), chunks = [], got = 0;
          for (;;) {
            var part = await reader.read();
            if (part.done) break;
            got += part.value.byteLength;
            if (got > MAX_PACKAGE) {
              try { await reader.cancel(); } catch (e) {}
              throw fail('too-large', '包超过 20MB，浏览器试玩上限');
            }
            chunks.push(part.value);
          }
          var buf = new Uint8Array(got), off = 0;
          chunks.forEach(function (c) { buf.set(c, off); off += c.byteLength; });
          return buf.buffer;
        }
        var buf2 = await r.arrayBuffer();
        if (buf2.byteLength > MAX_PACKAGE) throw fail('too-large', '包超过 20MB，浏览器试玩上限');
        return buf2;
      } catch (e) { lastErr = e; }
    }
    throw lastErr || fail('fetch-failed', '下载失败');
  }

  /* 下载并准备试玩：url 为 .html 直链或 .zip/.stardock 包。
   * 返回 {html, entry}；调用方塞进沙箱 iframe srcdoc。 */
  async function preparePlay(urls, kindHint) {
    var buffer = await fetchFirst(urls);
    var isZip = buffer.byteLength >= 4 &&
      new DataView(buffer).getUint32(0, true) === 0x04034b50;
    if (isZip || kindHint === 'package') {
      return entryHTML(await unzip(buffer));
    }
    return { html: validateHTML(new TextDecoder('utf-8').decode(buffer)),
      entry: 'index.html', blobURLs: [] };
  }

  /* 本地文件（PWA 导入 .stardock/.zip/.html）走同一套限额与解包。 */
  async function prepareBuffer(buffer) {
    if (buffer.byteLength > MAX_PACKAGE) throw fail('too-large', '文件超过 20MB，浏览器试玩上限');
    var isZip = buffer.byteLength >= 4 &&
      new DataView(buffer).getUint32(0, true) === 0x04034b50;
    if (isZip) return entryHTML(await unzip(buffer));
    return { html: validateHTML(new TextDecoder('utf-8').decode(buffer)),
      entry: 'index.html', blobURLs: [] };
  }

  function revoke(prepared) {
    (prepared && prepared.blobURLs || []).forEach(function (u) {
      try { URL.revokeObjectURL(u); } catch (e) {}
    });
  }

  global.StarDockPlay = {
    unzip: unzip, entryHTML: entryHTML, preparePlay: preparePlay,
    prepareBuffer: prepareBuffer, fetchFirst: fetchFirst, revoke: revoke,
    validateHTML: validateHTML, sanitizeEntryPath: sanitizeEntryPath,
    limits: { maxPackage: MAX_PACKAGE, maxEntries: MAX_ENTRIES, maxTotal: MAX_TOTAL }
  };
})(typeof window !== 'undefined' ? window : globalThis);
