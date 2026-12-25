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
  cjs: 'text/javascript', css: 'text/css', json: 'application/json',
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
  ktx2: 'image/ktx2', m3u8: 'application/vnd.apple.mpegurl',
  ts: 'video/mp2t', docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  pptx: 'application/vnd.openxmlformats-officedocument.presentationml.presentation'
};
function mimeOf(name) {
  const ext = String(name).split('.').pop().toLowerCase();
  return MIME[ext] || 'application/octet-stream';
}
function sniffCharset(buf) {
  if (buf.length >= 3 && buf[0] === 0xef && buf[1] === 0xbb && buf[2] === 0xbf) return 'utf-8';
  const head = buf.subarray(0, Math.min(buf.length, 16384)).toString('latin1');
  const m = head.match(/<meta[^>]+charset\s*=\s*["']?\s*([\w-]+)/i)
    || head.match(/<\?xml[^>]+encoding\s*=\s*["']([\w-]+)["']/i);
  if (m) {
    const cs = m[1].toLowerCase();
    if (/^(utf-?8|gbk|gb18030|gb2312|big5|shift_jis|euc-kr|iso-8859-1|windows-1252)$/.test(cs)) {
      return cs === 'gb2312' || cs === 'gbk' ? 'gb18030' : cs;
    }
  }
  try {
    new TextDecoder('utf-8', { fatal: true }).decode(
      buf.subarray(0, Math.max(0, Math.min(buf.length, 8192) - 3)));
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
  let rel = decodeURIComponent(urlPath || '/').replace(/\\/g, '/');
  if (rel === '/' || rel === '') rel = '/' + (entry || 'index.html');
  let file = resolveInRoot(root, rel);
  if (file && fs.statSync(file).isDirectory()) {
    if (!rel.endsWith('/')) {
      return { status: 301, headers: { Location: rel + '/' }, body: Buffer.alloc(0) };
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
    }
  }
  if (!file || !fs.existsSync(file) || fs.statSync(file).isDirectory()) {
    return { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' },
      body: Buffer.from('404 — ' + rel) };
  }
  const stat = fs.statSync(file);
  const mime = mimeOf(file);
  const out = {
    'Content-Type': mime,
    'Cache-Control': 'no-cache',
    'Accept-Ranges': 'bytes'
  };
  const reqOrigin = headers.origin || headers.Origin;
  const allowedOrigin = options && options.allowedOrigin;
  if (allowedOrigin && reqOrigin === allowedOrigin) {
    out['Access-Control-Allow-Origin'] = allowedOrigin;
    out['Access-Control-Allow-Methods'] = 'GET, HEAD, OPTIONS';
    out['Vary'] = 'Origin';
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
  return { status: 200, headers: out, file, start: 0, end: stat.size - 1 };
}
module.exports = { MIME, mimeOf, sniffCharset, resolveInRoot, serveSiteFile };
