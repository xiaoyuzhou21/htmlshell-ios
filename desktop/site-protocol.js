// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* site-protocol.js — desktop virtual-origin serving (compat P0).
 * file:// is an opaque origin: ES modules, fetch, workers, WASM
 * fetch-loading and absolute paths all break for modern build
 * output. Serve each profile under stardock://p-<id>/ instead,
 * mirroring the mobile scheme handlers: directory index, SPA
 * fallback for navigations, charset sniffing, Range, MIME table,
 * case/NFC-insensitive fallback lookup. */
const fs = require('fs');
const path = require('path');

const MIME = {
  html: 'text/html', htm: 'text/html', xhtml: 'application/xhtml+xml',
  shtml: 'text/html', js: 'text/javascript', mjs: 'text/javascript',
  cjs: 'text/javascript', jsx: 'text/javascript', tsx: 'text/javascript',
  mts: 'text/javascript', cts: 'text/javascript',
  css: 'text/css', scss: 'text/css', sass: 'text/css',
  less: 'text/css', styl: 'text/css', json: 'application/json',
  map: 'application/json', webmanifest: 'application/manifest+json',
  wasm: 'application/wasm', svg: 'image/svg+xml', png: 'image/png',
  jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif',
  webp: 'image/webp', avif: 'image/avif', ico: 'image/x-icon',
  bmp: 'image/bmp', heic: 'image/heic', heif: 'image/heif',
  tif: 'image/tiff', tiff: 'image/tiff', jfif: 'image/jpeg',
  mp4: 'video/mp4', webm: 'video/webm', mov: 'video/quicktime',
  mkv: 'video/x-matroska', ogv: 'video/ogg', '3gp': 'video/3gpp',
  mp3: 'audio/mpeg', m4a: 'audio/mp4', aac: 'audio/aac',
  wav: 'audio/wav', ogg: 'audio/ogg', oga: 'audio/ogg',
  opus: 'audio/opus', flac: 'audio/flac', mid: 'audio/midi',
  midi: 'audio/midi', aif: 'audio/aiff', caf: 'audio/x-caf',
  woff: 'font/woff', woff2: 'font/woff2', ttf: 'font/ttf',
  otf: 'font/otf', eot: 'application/vnd.ms-fontobject',
  pdf: 'application/pdf', txt: 'text/plain', md: 'text/markdown',
  csv: 'text/csv', xml: 'application/xml', yaml: 'application/yaml',
  yml: 'application/yaml', ics: 'text/calendar', vcf: 'text/vcard',
  epub: 'application/epub+zip', glb: 'model/gltf-binary',
  gltf: 'model/gltf+json', usdz: 'model/vnd.usdz+zip',
  ktx2: 'image/ktx2', cur: 'image/x-icon', svgz: 'image/svg+xml',
  m4v: 'video/x-m4v', avi: 'video/x-msvideo', vtt: 'text/vtt',
  srt: 'application/x-subrip', obj: 'model/obj', stl: 'model/stl',
  zip: 'application/zip', gz: 'application/gzip', tar: 'application/x-tar',
  m3u8: 'application/vnd.apple.mpegurl',
  ts: 'video/mp2t', docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  pptx: 'application/vnd.openxmlformats-officedocument.presentationml.presentation'
};
function mimeOf(name) {
  const ext = String(name).split('.').pop().toLowerCase();
  return MIME[ext] || 'application/octet-stream';
}
/* ETag: size+mtime collides after re-import (ZIP extraction
 * preserves archive mtime; same-length edited CSS kept the old
 * validator and the renderer served stale styles on 304).
 * Small files carry a content hash; large media keeps
 * size+mtime+inode. FNV-1a is a cache validator, not security. */
function etagOf(file, stat) {
  if (stat.size <= 2 * 1024 * 1024) {
    try {
      const buf = fs.readFileSync(file);
      if (buf.length === stat.size) {
        let hash = 0xcbf29ce484222325n;
        for (const b of buf) {
          hash ^= BigInt(b);
          hash = (hash * 0x100000001b3n) & 0xffffffffffffffffn;
        }
        return '"' + stat.size + '-' + hash.toString(16).padStart(16, '0') + '"';
      }
    } catch (e) { /* fall through to stat validator */ }
  }
  return '"' + stat.size + '-' + Math.floor(stat.mtimeMs) + '-' + (stat.ino || 0) + '"';
}
function sniffCharset(buf) {
  if (buf.length >= 3 && buf[0] === 0xef && buf[1] === 0xbb && buf[2] === 0xbf) return 'utf-8';
  // UTF-16 BOM (align iOS/Android): without this a UTF-16
  // HTML/JS file was misjudged gb18030 and garbled.
  if (buf.length >= 2 && ((buf[0] === 0xff && buf[1] === 0xfe)
      || (buf[0] === 0xfe && buf[1] === 0xff))) return 'utf-16';
  const head = buf.subarray(0, Math.min(buf.length, 16384)).toString('latin1');
  // Anchored declarations only: CSS @charset at file start or
  // HTML <meta charset>; a comment/string mentioning charset=
  // must not hijack transport decoding.
  const m = head.match(/^\s*@charset\s+["']([\w-]+)["']/i)
    || head.match(/<meta[^>]+charset\s*=\s*["']?\s*([\w-]+)/i)
    || head.match(/<\?xml[^>]+encoding\s*=\s*["']([\w-]+)["']/i);
  if (m) {
    const cs = m[1].toLowerCase();
    if (/^(utf-?8|gbk|gb18030|gb2312|big5|shift_jis|euc-jp|euc-kr|utf-16|iso-8859-1|windows-1252)$/.test(cs)) {
      return cs === 'gb2312' || cs === 'gbk' ? 'gb18030' : cs;
    }
  }
  try {
    // Tolerate a multi-byte character cut by the head boundary.
    new TextDecoder('utf-8', { fatal: true }).decode(
      buf.subarray(0, Math.max(0, Math.min(buf.length, 16384) - 3)));
    return 'utf-8';
  } catch (e) { return 'gb18030'; }
}
/* Resolve rel inside root; exact first, then case/NFC-insensitive
 * per-segment fallback (Windows/macOS-authored sites on any FS). */
function resolveInRoot(root, rel) {
  const clean = rel.replace(/\\/g, '/').replace(/^\/+/, '');
  const parts = clean.split('/').filter((s) => s && s !== '.');
  if (parts.some((s) => s === '..')) return null;
  let cur = root;
  for (const part of parts) {
    const exact = path.join(cur, part);
    if (fs.existsSync(exact)) { cur = exact; continue; }
    let entries;
    try { entries = fs.readdirSync(cur); } catch (e) { return null; }
    const want = part.normalize('NFC').toLowerCase();
    const hit = entries.find((e) => e.normalize('NFC').toLowerCase() === want);
    if (!hit) return null;
    cur = path.join(cur, hit);
  }
  const rootReal = fs.realpathSync(root);
  let real;
  try { real = fs.realpathSync(cur); } catch (e) { return null; }
  if (real !== rootReal && !real.startsWith(rootReal + path.sep)) return null;
  return cur;
}
/* options.allowedOrigin：唯一可回显 CORS 的源（本配置
 * sdock://p-<id>）。同源请求本不需要 CORS；跨源（远程页、
 * 其它配置源）一律不回 Access-Control-*，浏览器据此拦截
 * 读取——旧版通配 * 让任何源都能读本配置站点文件。 */
function serveSiteFile(root, entry, urlPath, headers, options) {
  headers = headers || {};
  // CORS preflight (align iOS): answer before file resolution.
  if (String(headers.method || '').toUpperCase() === 'OPTIONS') {
    const reqOrigin = headers.origin || headers.Origin;
    const allowedOrigin = options && options.allowedOrigin;
    if (!allowedOrigin || reqOrigin !== allowedOrigin) {
      return { status: 403, headers: { 'Content-Type': 'text/plain; charset=utf-8' },
        body: Buffer.from('403') };
    }
    return { status: 204, headers: {
      'Access-Control-Allow-Origin': allowedOrigin,
      'Access-Control-Allow-Methods': 'GET, HEAD, OPTIONS',
      'Access-Control-Allow-Headers': '*',
      'Access-Control-Max-Age': '86400', Vary: 'Origin',
      'Content-Length': '0' }, body: Buffer.alloc(0) };
  }
  let rel = decodeURIComponent(urlPath || '/').replace(/\\/g, '/');
  if (rel === '/' || rel === '') rel = '/' + (entry || 'index.html');
  let file = resolveInRoot(root, rel);
  let spaFallback = false;
  if (file && fs.statSync(file).isDirectory()) {
    if (!rel.endsWith('/')) {
      return { status: 301, headers: { Location: rel.split('/').map(encodeURIComponent).join('/') + '/' + (headers.query || ''), 'Cache-Control': 'no-cache' }, body: Buffer.alloc(0) };
    }
    file = resolveInRoot(root, rel + 'index.html')
      || resolveInRoot(root, rel + 'index.htm')
      || resolveInRoot(root, rel + 'index.xhtml');
  }
  if (!file || !fs.existsSync(file) || fs.statSync(file).isDirectory()) {
    const accept = String(headers.accept || headers.Accept || '');
    const last = rel.split('/').pop() || '';
    const isNav = accept.includes('text/html') && !rel.startsWith('/api/');
    if (isNav && entry && !/\.[a-z0-9]{1,8}$/i.test(last)) {
      file = resolveInRoot(root, '/' + entry);
      spaFallback = true;
    }
  }
  if ((!file || !fs.existsSync(file) || fs.statSync(file).isDirectory())
      && entry && entry.includes('/')) {
    // Entry in a subfolder (dist/index.html) + root-absolute
    // /assets/x.css: retry under the entry folder.
    const entryDir = entry.slice(0, entry.lastIndexOf('/'));
    const retry = resolveInRoot(root, '/' + entryDir + rel);
    if (retry && fs.existsSync(retry) && !fs.statSync(retry).isDirectory()) {
      file = retry;
    }
  }
  if (!file || !fs.existsSync(file) || fs.statSync(file).isDirectory()) {
    return { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8',
      'Cache-Control': 'no-store' },
      body: Buffer.from('404 — ' + rel) };
  }
  const stat = fs.statSync(file);
  const mime = mimeOf(file);
  // SPA deep-route fallback: relative asset refs would resolve
  // under the deep path and 404; inject <base> to the entry
  // directory (align iOS) when the page has none of its own.
  if (spaFallback && mime === 'text/html' && stat.size <= 2 * 1024 * 1024
      && rel !== '/' && rel !== '/' + entry) {
    try {
      let html = fs.readFileSync(file, 'utf8');
      if (!/<base[\s>]/i.test(html)) {
        const entryDir = entry.includes('/')
          ? '/' + entry.slice(0, entry.lastIndexOf('/')) + '/' : '/';
        const headEnd = html.search(/<head[^>]*>/i);
        if (headEnd >= 0) {
          const insertAt = html.indexOf('>', headEnd) + 1;
          html = html.slice(0, insertAt) + '<base href="' + entryDir + '">'
            + html.slice(insertAt);
          return { status: 200, headers: {
            'Content-Type': 'text/html; charset=utf-8',
            'Cache-Control': 'no-store' },
            body: Buffer.from(html) };
        }
      }
    } catch (e) { /* fall through to normal serve */ }
  }
  // ETag 再验证：no-cache 仍每次回源，但未改文件回 304 省正文
  // 流式传输（大资源/媒体显著）；ETag 只含 size+mtime，不泄路径。
  const etag = etagOf(file, stat);
  const out = {
    'Content-Type': mime,
    'Cache-Control': 'no-cache',
    'Accept-Ranges': 'bytes',
    'ETag': etag
  };
  const reqOrigin = headers.origin || headers.Origin;
  const allowedOrigin = options && options.allowedOrigin;
  if (allowedOrigin && reqOrigin === allowedOrigin) {
    out['Access-Control-Allow-Origin'] = allowedOrigin;
    out['Access-Control-Allow-Methods'] = 'GET, HEAD, OPTIONS';
    out['Vary'] = 'Origin';
  }
  const inm = headers['if-none-match'] || headers['If-None-Match'];
  if (inm && !headers.range && !headers.Range &&
      String(inm).split(',').map((x) => x.trim()).includes(etag)) {
    // 304 carries ACAO too: module scripts are CORS-mode and
    // a bare 304 can fail the CORS check on repeat loads.
    return { status: 304, headers: out, body: Buffer.alloc(0), etag };
  }
  if (/^(text\/|application\/(json|javascript|xml|xhtml))/.test(mime)
      || mime.includes('javascript')) {
    const fd = fs.openSync(file, 'r');
    const head = Buffer.alloc(Math.min(stat.size, 16384));
    fs.readSync(fd, head, 0, head.length, 0);
    fs.closeSync(fd);
    out['Content-Type'] = mime + '; charset=' + sniffCharset(head);
  }
  const range = headers.range || headers.Range;
  if (range && /^bytes=\d*-\d*$/.test(range)) {
    const m = range.match(/^bytes=(\d*)-(\d*)$/);
    let start = m[1] === '' ? Math.max(0, stat.size - Number(m[2] || 0)) : Number(m[1]);
    let end = m[1] === '' || m[2] === '' ? stat.size - 1 : Math.min(Number(m[2]), stat.size - 1);
    if (start > end || start >= stat.size) {
      out['Content-Range'] = 'bytes */' + stat.size;
      return { status: 416, headers: out, body: Buffer.alloc(0) };
    }
    out['Content-Range'] = 'bytes ' + start + '-' + end + '/' + stat.size;
    out['Content-Length'] = String(end - start + 1);
    return { status: 206, headers: out, file, start, end };
  }
  out['Content-Length'] = String(stat.size);
  return { status: 200, headers: out, file, start: 0, end: stat.size - 1, etag, size: stat.size, mtimeMs: stat.mtimeMs };
}

/*
 * 服务层（sdock://）：解析/元数据缓存 + 并发上限 + 同请求合并。
 * - 缓存键含 root（分区隔离：A 配置的解析结果永不服务 B）；
 *   命中仍 statSync 校验 size/mtime，文件被更新/删除立即失效，
 *   跳过的是 readdir 大小写回退、realpath 与 charset 嗅探开销。
 * - 负缓存（404）短 TTL，防 SPA 探测风暴反复扫目录；TTL 内
 *   新建文件最迟 TTL 后可见（默认 1s，宿主可 invalidate）。
 * - serveAsync：并发超限排队（背压，防单页千请求打爆主进程），
 *   相同在途请求合并为一次磁盘服务；结果对象不可变共享，
 *   body 流由调用方各自创建（见 main.js 按 file/start/end 开流）。
 * - 安全：缓存的 file 必须仍位于 root 前缀内才命中；allowedOrigin
 *   参与键，CORS 头不跨源串。Range/If-None-Match 不进解析缓存
 *   的响应缓存——只缓存解析结果，响应每次按请求头现算。
 */
function createSiteService(opts) {
  const o = opts || {};
  let maxEntries = Math.max(16, o.maxEntries || 512);
  let maxBytes = Math.max(65536, o.maxBytes || 16 * 1024 * 1024);
  let concurrency = Math.max(1, o.concurrency || 16);
  const negativeTtlMs = o.negativeTtlMs == null ? 1000 : o.negativeTtlMs;
  const cache = new Map(); // key -> {file,size,mtimeMs,charset,bytes,at,negative}
  let cacheBytes = 0;
  const inflight = new Map();
  let running = 0;
  const waiters = [];
  const st = { hits: 0, misses: 0, negativeHits: 0, evictions: 0,
               coalesced: 0, queued: 0, served: 0, notModified: 0 };

  function drop(key) {
    const e = cache.get(key);
    if (e) { cache.delete(key); cacheBytes -= e.bytes; }
  }
  function put(key, entry) {
    if (cache.has(key)) drop(key);
    entry.bytes = 256 + (entry.file ? entry.file.length * 2 : 0);
    cache.set(key, entry);
    cacheBytes += entry.bytes;
    while (cache.size > maxEntries || cacheBytes > maxBytes) {
      drop(cache.keys().next().value); st.evictions++;
    }
  }
  function serve(root, entry, urlPath, headers, options) {
    headers = headers || {};
    const allowedOrigin = (options && options.allowedOrigin) || '';
    const rel = String(urlPath || '/');
    // 只缓存无 Range 的普通 GET 解析；Range/条件请求走现算路径
    // 但仍可命中解析缓存（下方按校验结果重建响应）。
    const nav = String(headers.accept || headers.Accept || '').includes('text/html') ? '1' : '0';
    const key = root + '\0' + (entry || '') + '\0' + rel + '\0' + allowedOrigin + '\0' + nav;
    const hit = cache.get(key);
    if (hit) {
      if (hit.negative) {
        if (Date.now() - hit.at < negativeTtlMs) {
          st.negativeHits++;
          return { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' },
                   body: Buffer.from('404 — ' + rel) };
        }
        drop(key);
      } else {
        let stat = null;
        try { stat = fs.statSync(hit.file); } catch (e) { stat = null; }
        const rootPrefix = root.endsWith(path.sep) ? root : root + path.sep;
        if (stat && stat.isFile() && stat.size === hit.size &&
            Math.floor(stat.mtimeMs) === Math.floor(hit.mtimeMs) &&
            (!hit.etag || etagOf(hit.file, stat) === hit.etag) &&
            (hit.file === root || hit.file.startsWith(rootPrefix))) {
          cache.delete(key); cache.set(key, hit); // LRU 刷新
          st.hits++;
          return buildResponse(hit, stat, headers, allowedOrigin);
        }
        drop(key); // 已变更/删除：失效后现算
      }
    }
    st.misses++;
    const r = serveSiteFile(root, entry, urlPath, headers, options);
    st.served++;
    if (r.status === 304) st.notModified++;
    if (r.status === 200 && r.file) {
      put(key, { file: r.file, size: r.size, mtimeMs: r.mtimeMs, etag: r.etag,
                 contentType: r.headers['Content-Type'], at: Date.now() });
    } else if (r.status === 404 && negativeTtlMs > 0) {
      put(key, { negative: true, at: Date.now() });
    }
    return r;
  }
  function buildResponse(hit, stat, headers, allowedOrigin) {
    const etag = etagOf(hit.file, stat);
    const out = { 'Content-Type': hit.contentType, 'Cache-Control': 'no-cache',
                  'Accept-Ranges': 'bytes', 'ETag': etag };
    const reqOrigin = headers.origin || headers.Origin;
    if (allowedOrigin && reqOrigin === allowedOrigin) {
      out['Access-Control-Allow-Origin'] = allowedOrigin;
      out['Access-Control-Allow-Methods'] = 'GET, HEAD, OPTIONS';
      out['Vary'] = 'Origin';
    }
    const inm = headers['if-none-match'] || headers['If-None-Match'];
    const range = headers.range || headers.Range;
    if (inm && !range &&
        String(inm).split(',').map((x) => x.trim()).includes(etag)) {
      st.notModified++;
      return { status: 304, headers: out, body: Buffer.alloc(0), etag };
    }
    if (range && /^bytes=\d*-\d*$/.test(range)) {
      const m = range.match(/^bytes=(\d*)-(\d*)$/);
      let start = m[1] === '' ? Math.max(0, stat.size - Number(m[2] || 0)) : Number(m[1]);
      let end = m[1] === '' || m[2] === '' ? stat.size - 1 : Math.min(Number(m[2]), stat.size - 1);
      if (start > end || start >= stat.size) {
        out['Content-Range'] = 'bytes */' + stat.size;
        return { status: 416, headers: out, body: Buffer.alloc(0) };
      }
      out['Content-Range'] = 'bytes ' + start + '-' + end + '/' + stat.size;
      out['Content-Length'] = String(end - start + 1);
      return { status: 206, headers: out, file: hit.file, start, end, etag };
    }
    out['Content-Length'] = String(stat.size);
    return { status: 200, headers: out, file: hit.file, start: 0,
             end: stat.size - 1, etag, size: stat.size, mtimeMs: stat.mtimeMs };
  }
  function serveAsync(root, entry, urlPath, headers, options) {
    const h = headers || {};
    const key = root + '\0' + (entry || '') + '\0' + String(urlPath || '/') +
      '\0' + (h.range || h.Range || '') + '\0' +
      (h['if-none-match'] || h['If-None-Match'] || '') + '\0' +
      ((options && options.allowedOrigin) || '') + '\0' +
      (h.origin || h.Origin || '') + '\0' + (h.accept || h.Accept || '');
    const existing = inflight.get(key);
    if (existing) { st.coalesced++; return existing; }
    const task = (async () => {
      if (running >= concurrency) {
        st.queued++;
        // 唤醒时槽位已由唤醒方预留（running 已计入），防超发
        await new Promise((res) => waiters.push(res));
      } else {
        running++;
      }
      try { return serve(root, entry, urlPath, headers, options); }
      finally {
        const next = waiters.shift();
        if (next && running <= concurrency) next(); // 槽位转交等待者
        else running--;
      }
    })();
    inflight.set(key, task);
    task.then(() => inflight.delete(key), () => inflight.delete(key));
    return task;
  }
  function invalidate(rootPrefix) {
    if (!rootPrefix) { cache.clear(); cacheBytes = 0; return; }
    for (const k of Array.from(cache.keys())) {
      if (k.startsWith(rootPrefix + '\0')) drop(k);
    }
  }
  function configure(next) {
    const n = next || {};
    if (n.maxEntries) maxEntries = Math.max(16, n.maxEntries);
    if (n.maxBytes) maxBytes = Math.max(65536, n.maxBytes);
    if (n.concurrency) concurrency = Math.max(1, n.concurrency);
    while (cache.size > maxEntries || cacheBytes > maxBytes) {
      if (!cache.size) break;
      drop(cache.keys().next().value); st.evictions++;
    }
    while (waiters.length && running < concurrency) { running++; waiters.shift()(); }
  }
  function stats() {
    return Object.assign({}, st, { entries: cache.size, bytes: cacheBytes,
      maxEntries, maxBytes, concurrency, running, waiting: waiters.length,
      hitRate: st.hits + st.misses ? st.hits / (st.hits + st.misses) : 0 });
  }
  return { serve, serveAsync, invalidate, configure, stats };
}

module.exports = { MIME, mimeOf, sniffCharset, resolveInRoot, serveSiteFile, createSiteService, etagOf };
