// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * devpush.js — 电脑开发 → 手机直接导入一条龙（DevPush 协议 v1）
 * 打包 .stardock / mDNS 发现手机 / TCP 直推（确认后传）/ 扫码一次性 HTTP / 热同步。
 * 零第三方依赖。试验性：仅局域网、明文传输，勿在公共 Wi-Fi 传敏感数据。
 */
const fs = require('fs');
const path = require('path');
const net = require('net');
const dgram = require('dgram');
const http = require('http');
const os = require('os');
const crypto = require('crypto');
const zlib = require('zlib');
const { crc32, listEntries, extractEntry } = require('./zip.js');
const provenance = require('./provenance.js');

const SERVICE = '_stardock-dev._tcp.local';
const MAX_SIZE = 200 * 1024 * 1024;

/* ---------------- ZIP 写（.stardock 打包） ---------------- */
function zipStore(entries) { // entries: [{name, data:Buffer}]
  const chunks = [], central = [];
  let offset = 0;
  for (const e of entries) {
    const name = Buffer.from(e.name, 'utf8');
    const crc = crc32(e.data);
    let method = 8, body;
    try { body = zlib.deflateRawSync(e.data, { level: 6 }); } catch (_) { method = 0; body = e.data; }
    if (body.length >= e.data.length) { method = 0; body = e.data; }
    const head = Buffer.alloc(30);
    head.writeUInt32LE(0x04034b50, 0); head.writeUInt16LE(20, 4); head.writeUInt16LE(0x800, 6);
    head.writeUInt16LE(method, 8); head.writeUInt32LE(crc, 14);
    head.writeUInt32LE(body.length, 18); head.writeUInt32LE(e.data.length, 22);
    head.writeUInt16LE(name.length, 26);
    chunks.push(head, name, body);
    const cen = Buffer.alloc(46);
    cen.writeUInt32LE(0x02014b50, 0); cen.writeUInt16LE(20, 4); cen.writeUInt16LE(20, 6);
    cen.writeUInt16LE(0x800, 8); cen.writeUInt16LE(method, 10); cen.writeUInt32LE(crc, 16);
    cen.writeUInt32LE(body.length, 20); cen.writeUInt32LE(e.data.length, 24);
    cen.writeUInt16LE(name.length, 28); cen.writeUInt32LE(offset, 42);
    central.push(cen, name);
    offset += head.length + name.length + body.length;
  }
  const cenBuf = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 8); end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(cenBuf.length, 12); end.writeUInt32LE(offset, 16);
  return Buffer.concat([...chunks, cenBuf, end]);
}

function listFiles(dir, base, out) {
  out = out || []; base = base || dir;
  for (const name of fs.readdirSync(dir)) {
    if (name === '.DS_Store' || name === '.git' || name === 'node_modules') continue;
    const full = path.join(dir, name), st = fs.lstatSync(full);
    if (st.isSymbolicLink()) continue;
    if (st.isDirectory()) listFiles(full, base, out);
    else out.push({ rel: path.relative(base, full).split(path.sep).join('/'), full });
  }
  return out;
}
function pickEntry(names) {
  const htmls = names.filter((f) => /\.html?$/i.test(f));
  const idx = htmls.filter((f) => /(^|\/)index\.html?$/i.test(f));
  const pool = idx.length ? idx : htmls;
  pool.sort((a, b) => a.split('/').length - b.split('/').length || a.length - b.length);
  return pool[0] || null;
}
function titleOf(html, fallback) {
  const m = /<title[^>]*>([^<]{1,80})<\/title>/i.exec(html || '');
  return m ? m[1].trim() : fallback;
}

/**
 * 把 HTML/ZIP/文件夹/.stardock 打成 .stardock，返回 {buffer, manifest, name, projectId, sha256}。
 * 这是桌面端分享/导出/发送到手机（直推 + 扫码）的统一打包入口：
 * 默认注入 manifest.provenance 溯源信息（见 provenance.js，
 * source 固定 "stardock-desktop"）；opts.provenance === false 时跳过
 * （仅供内部/测试造旧包）。opts: {author, sharedBy, sharedAt, projectId}
 */
function packProject(sourcePath, opts) {
  opts = opts || {};
  const st = fs.statSync(sourcePath);
  let entries = [], manifest = null, baseName = path.basename(sourcePath).replace(/\.(html?|zip|stardock)$/i, '');
  if (st.isDirectory()) {
    entries = listFiles(sourcePath).map((f) => ({ name: f.rel, data: fs.readFileSync(f.full) }));
  } else if (/\.(zip|stardock)$/i.test(sourcePath)) {
    // .stardock 转发/再分享也要重新打包注入本次溯源，不原样透传旧包
    const buf = fs.readFileSync(sourcePath);
    entries = listEntries(buf).filter((e) => !e.name.endsWith('/'))
      .map((e) => ({ name: e.name, data: extractEntry(buf, e) }));
  } else if (/\.html?$/i.test(sourcePath)) {
    entries = [{ name: 'index.html', data: fs.readFileSync(sourcePath) }];
  } else throw new Error('只支持 HTML / ZIP / 文件夹 / .stardock');
  const names = entries.map((e) => e.name);
  const entry = pickEntry(names);
  if (!entry) throw new Error('没有找到 HTML 入口文件');
  const existing = entries.find((e) => e.name.replace(/^\.\//, '') === 'manifest.json');
  if (existing) { try { manifest = JSON.parse(existing.data.toString('utf8')); } catch (_) {} }
  if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) {
    const entryData = entries.find((e) => e.name === entry).data.toString('utf8');
    manifest = {
      formatVersion: 1,
      name: titleOf(entryData, baseName) || baseName,
      version: '1.0.0', author: opts.author || '',
      entry,
      permissions: [],
      lan: { supported: /StarDockLAN/.test(entryData), protocol: 1 }
    };
  }
  if (opts.provenance === false) {
    if (!existing) {
      entries.unshift({ name: 'manifest.json', data: Buffer.from(JSON.stringify(manifest, null, 2)) });
    }
  } else {
    const injected = provenance.injectProvenance(entries, manifest, {
      author: opts.author, sharedBy: opts.sharedBy,
      sharedAt: opts.sharedAt, source: provenance.SOURCE_DESKTOP, entry
    });
    entries = injected.entries;
    manifest = injected.manifest;
  }
  return finish(zipStore(entries), manifest, manifest.name || baseName, sourcePath, opts);
}
function finish(buffer, manifest, name, sourcePath, opts) {
  if (buffer.length > MAX_SIZE) throw new Error('包超过 200MB 上限');
  const projectId = opts.projectId ||
    crypto.createHash('sha256').update(path.resolve(sourcePath)).digest('hex').slice(0, 16);
  return { buffer, manifest, name, projectId,
    sha256: crypto.createHash('sha256').update(buffer).digest('hex') };
}

/* ---------------- mDNS 发现手机 ---------------- */
function encodeName(name) {
  const parts = [];
  for (const label of name.split('.')) {
    if (!label) continue;
    parts.push(Buffer.from([Buffer.byteLength(label)]), Buffer.from(label));
  }
  parts.push(Buffer.from([0]));
  return Buffer.concat(parts);
}
function readName(buf, off) {
  const labels = []; let jumped = false, end = off, guard = 0;
  while (off < buf.length && guard++ < 64) {
    const len = buf[off];
    if (len === 0) { if (!jumped) end = off + 1; break; }
    if ((len & 0xc0) === 0xc0) {
      if (!jumped) end = off + 2;
      off = ((len & 0x3f) << 8) | buf[off + 1]; jumped = true; continue;
    }
    labels.push(buf.toString('utf8', off + 1, off + 1 + len));
    off += 1 + len;
  }
  return { name: labels.join('.'), end };
}
function parseDns(buf) {
  if (buf.length < 12) return [];
  const qd = buf.readUInt16BE(4), an = buf.readUInt16BE(6), ns = buf.readUInt16BE(8), ar = buf.readUInt16BE(10);
  let off = 12; const records = [];
  for (let i = 0; i < qd; i++) { off = readName(buf, off).end + 4; }
  for (let i = 0; i < an + ns + ar && off + 10 <= buf.length; i++) {
    const r = readName(buf, off); off = r.end;
    const type = buf.readUInt16BE(off), rdlen = buf.readUInt16BE(off + 8);
    const rdata = off + 10;
    const rec = { name: r.name, type };
    if (type === 33 && rdlen >= 7) { rec.port = buf.readUInt16BE(rdata + 4); rec.target = readName(buf, rdata + 6).name; }
    if (type === 1 && rdlen === 4) rec.address = [...buf.slice(rdata, rdata + 4)].join('.');
    if (type === 16) {
      rec.txt = {}; let p = rdata;
      while (p < rdata + rdlen) { const l = buf[p]; const s = buf.toString('utf8', p + 1, p + 1 + l); const eq = s.indexOf('='); if (eq > 0) rec.txt[s.slice(0, eq)] = s.slice(eq + 1); p += 1 + l; }
    }
    if (type === 12) rec.ptr = readName(buf, rdata).name;
    records.push(rec);
    off = rdata + rdlen;
  }
  return records;
}
/** 浏览 _stardock-dev._tcp，timeoutMs 内收集，返回 [{name,host,port,platform}] */
function discoverPhones(timeoutMs) {
  return new Promise((resolve) => {
    const found = new Map(), addrs = new Map(), txts = new Map(), srvs = new Map();
    const sock = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    let done = false;
    const finish = () => {
      if (done) return; done = true;
      try { sock.close(); } catch (_) {}
      for (const [inst, srv] of srvs) {
        const host = addrs.get(srv.target) || srv.from;
        if (!host || !srv.port) continue;
        const txt = txts.get(inst) || {};
        found.set(host + ':' + srv.port, {
          name: txt.name || inst.split('.')[0], host, port: srv.port,
          platform: txt.platform || '', id: host + ':' + srv.port
        });
      }
      resolve([...found.values()]);
    };
    sock.on('error', finish);
    sock.on('message', (msg, rinfo) => {
      let recs; try { recs = parseDns(msg); } catch (_) { return; }
      for (const r of recs) {
        if (r.type === 33) srvs.set(r.name, { port: r.port, target: r.target, from: rinfo.address });
        if (r.type === 1) addrs.set(r.name, r.address);
        if (r.type === 16) txts.set(r.name, r.txt);
      }
    });
    sock.bind(0, () => {
      try { sock.addMembership('224.0.0.251'); } catch (_) {}
      const q = Buffer.concat([
        Buffer.from([0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0]),
        encodeName(SERVICE), Buffer.from([0, 12, 0, 1])
      ]);
      sock.send(q, 5353, '224.0.0.251');
      setTimeout(() => { try { sock.send(q, 5353, '224.0.0.251'); } catch (_) {} }, 700);
    });
    setTimeout(finish, timeoutMs || 2500);
  });
}

/* ---------------- TCP 直推（确认后传 + 重试） ---------------- */
function pushOnce(target, pkg, opts) {
  return new Promise((resolve, reject) => {
    const sock = net.connect(target.port, target.host);
    let buf = '', phase = 'wait-accept', settled = false;
    const fail = (e) => { if (!settled) { settled = true; try { sock.destroy(); } catch (_) {} reject(e); } };
    const ok = (v) => { if (!settled) { settled = true; try { sock.end(); } catch (_) {} resolve(v); } };
    sock.setTimeout(opts.confirmTimeoutMs || 60000, () => fail(new Error('等待手机确认超时')));
    sock.on('error', fail);
    sock.on('connect', () => {
      const head = {
        type: 'dev-push', v: 1, projectId: pkg.projectId, name: pkg.name,
        fileName: pkg.name + '.stardock', size: pkg.buffer.length, sha256: pkg.sha256,
        manifest: pkg.manifest, sender: opts.sender || os.hostname(), hot: !!opts.hot
      };
      sock.write(JSON.stringify(head) + '\n');
    });
    sock.on('data', (chunk) => {
      buf += chunk.toString('utf8');
      let idx;
      while ((idx = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, idx); buf = buf.slice(idx + 1);
        let msg; try { msg = JSON.parse(line); } catch (_) { continue; }
        if (phase === 'wait-accept') {
          if (msg.type === 'reject') return fail(Object.assign(new Error('手机拒绝了导入'), { rejected: true }));
          if (msg.type !== 'accept') continue;
          phase = 'sending'; sock.setTimeout(120000);
          let sent = 0; const total = pkg.buffer.length;
          const step = () => {
            while (sent < total) {
              const slice = pkg.buffer.slice(sent, sent + 65536);
              sent += slice.length;
              if (opts.onProgress) opts.onProgress(sent, total);
              if (!sock.write(slice)) { sock.once('drain', step); return; }
            }
          };
          step();
        } else if (phase === 'sending') {
          if (msg.type === 'done') return msg.ok ? ok(msg) : fail(new Error(msg.error || '手机导入失败'));
        }
      }
    });
    sock.on('close', () => { if (!settled) fail(new Error('连接中断')); });
  });
}
async function pushToPhone(target, pkg, opts) {
  opts = opts || {};
  let lastErr;
  for (let attempt = 0; attempt < 3; attempt++) {
    try { return await pushOnce(target, pkg, opts); }
    catch (e) {
      lastErr = e;
      if (e.rejected) throw e; // 用户拒绝不重试
      if (attempt < 2) await new Promise((r) => setTimeout(r, 800 * Math.pow(2, attempt)));
    }
  }
  throw lastErr;
}

/* ---------------- 扫码一次性 HTTP ---------------- */
function lanIp() {
  for (const list of Object.values(os.networkInterfaces())) {
    for (const n of list || []) {
      if (n.family === 'IPv4' && !n.internal) return n.address;
    }
  }
  return '127.0.0.1';
}
function serveOnce(pkg, ttlMs) {
  return new Promise((resolve, reject) => {
    const token = crypto.randomBytes(12).toString('hex');
    let used = false;
    const server = http.createServer((req, res) => {
      if (used || req.url !== '/d/' + token) { res.writeHead(410); return res.end('gone'); }
      used = true;
      res.writeHead(200, { 'Content-Type': 'application/octet-stream',
        'Content-Length': pkg.buffer.length, 'X-StarDock-Sha256': pkg.sha256,
        'X-StarDock-Name': encodeURIComponent(pkg.name) });
      res.end(pkg.buffer, () => { server.close(); });
    });
    server.on('error', reject);
    server.listen(0, '0.0.0.0', () => {
      const port = server.address().port;
      const url = 'http://' + lanIp() + ':' + port + '/d/' + token;
      const timer = setTimeout(() => { try { server.close(); } catch (_) {} }, ttlMs || 600000);
      if (timer.unref) timer.unref();
      resolve({ url, qrText: 'stardock://import?url=' + encodeURIComponent(url),
        expiresAt: Date.now() + (ttlMs || 600000), close: () => { clearTimeout(timer); try { server.close(); } catch (_) {} } });
    });
  });
}

/* ---------------- QR 编码（字节模式 / ECC M / V1-6，零依赖） ---------------- */
const QR_TABLE = { // version: [totalCodewords, ecPerBlock, blocks, alignCenters, remainderBits]
  1: [26, 10, 1, [], 0], 2: [44, 16, 1, [6, 18], 7], 3: [70, 26, 1, [6, 22], 7],
  4: [100, 18, 2, [6, 26], 7], 5: [134, 24, 2, [6, 30], 7], 6: [172, 16, 4, [6, 34], 7]
};
const GF_EXP = [], GF_LOG = new Array(256);
{ let x = 1; for (let i = 0; i < 255; i++) { GF_EXP[i] = x; GF_LOG[x] = i; x <<= 1; if (x & 0x100) x ^= 0x11d; } }
function gfMul(a, b) { return a && b ? GF_EXP[(GF_LOG[a] + GF_LOG[b]) % 255] : 0; }
function rsGenerator(deg) {
  let poly = [1];
  for (let i = 0; i < deg; i++) {
    const next = new Array(poly.length + 1).fill(0);
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= gfMul(poly[j], GF_EXP[i]);
      next[j + 1] ^= poly[j];
    }
    poly = next;
  }
  return poly.reverse(); // 高次在前
}
function rsEc(data, deg) {
  const gen = rsGenerator(deg);
  const res = new Array(deg).fill(0);
  for (const b of data) {
    const factor = b ^ res.shift(); res.push(0);
    for (let i = 0; i < deg; i++) res[i] ^= gfMul(gen[i + 1] || 0, factor);
  }
  return res;
}
function qrMatrix(text) {
  const bytes = Buffer.from(text, 'utf8');
  let version = 0, dataCw = 0;
  for (let v = 1; v <= 6; v++) {
    const [total, ec, blocks] = QR_TABLE[v];
    dataCw = total - ec * blocks;
    if (bytes.length <= dataCw - 2) { version = v; break; }
  }
  if (!version) throw new Error('二维码内容太长');
  const [, ecPer, blocks, aligns, remainder] = QR_TABLE[version];
  // 数据码字
  const bits = [];
  const push = (val, len) => { for (let i = len - 1; i >= 0; i--) bits.push((val >> i) & 1); };
  push(0b0100, 4); push(bytes.length, 8);
  for (const b of bytes) push(b, 8);
  push(0, Math.min(4, dataCw * 8 - bits.length));
  while (bits.length % 8) bits.push(0);
  const data = [];
  for (let i = 0; i < bits.length; i += 8) data.push(parseInt(bits.slice(i, i + 8).join(''), 2));
  for (let pad = 0xec; data.length < dataCw; pad ^= 0xec ^ 0x11) data.push(pad);
  // 分块 + 交织
  const per = dataCw / blocks, blockData = [], blockEc = [];
  for (let i = 0; i < blocks; i++) {
    const blk = data.slice(i * per, (i + 1) * per);
    blockData.push(blk); blockEc.push(rsEc(blk, ecPer));
  }
  const finalBits = [];
  for (let i = 0; i < per; i++) for (const blk of blockData) push2(finalBits, blk[i]);
  for (let i = 0; i < ecPer; i++) for (const blk of blockEc) push2(finalBits, blk[i]);
  for (let i = 0; i < remainder; i++) finalBits.push(0);
  function push2(arr, byte) { for (let i = 7; i >= 0; i--) arr.push((byte >> i) & 1); }

  const size = version * 4 + 17;
  const m = Array.from({ length: size }, () => new Array(size).fill(null));
  const set = (x, y, v) => { if (x >= 0 && x < size && y >= 0 && y < size) m[y][x] = v; };
  const finder = (x0, y0) => {
    for (let dy = -1; dy < 8; dy++) for (let dx = -1; dx < 8; dx++) {
      const x = x0 + dx, y = y0 + dy;
      if (x < 0 || y < 0 || x >= size || y >= size) continue;
      const edge = dx === 0 || dx === 6 || dy === 0 || dy === 6;
      const core = dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4;
      set(x, y, (dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6 && (edge || core)) ? 1 : 0);
    }
  };
  finder(0, 0); finder(size - 7, 0); finder(0, size - 7);
  for (let i = 8; i < size - 8; i++) { set(i, 6, i % 2 === 0 ? 1 : 0); set(6, i, i % 2 === 0 ? 1 : 0); }
  for (const cy of aligns) for (const cx of aligns) {
    if ((cx === 6 && cy === 6) || (cx === 6 && cy === size - 7) || (cx === size - 7 && cy === 6)) continue;
    for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++)
      set(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1 ? 1 : 0);
  }
  set(8, size - 8, 1); // dark module
  // 预留格式信息区
  for (let i = 0; i < 9; i++) { if (m[8][i] === null) m[8][i] = 0; if (m[i][8] === null) m[i][8] = 0; }
  for (let i = 0; i < 8; i++) { m[8][size - 1 - i] = 0; m[size - 1 - i][8] = 0; }
  set(8, size - 8, 1);
  // 填数据（之字形，掩码 0: (x+y)%2==0 翻转）
  let bitIdx = 0, upward = true;
  for (let col = size - 1; col > 0; col -= 2) {
    if (col === 6) col = 5;
    for (let i = 0; i < size; i++) {
      const y = upward ? size - 1 - i : i;
      for (const x of [col, col - 1]) {
        if (m[y][x] !== null) continue;
        let bit = bitIdx < finalBits.length ? finalBits[bitIdx++] : 0;
        if ((x + y) % 2 === 0) bit ^= 1;
        m[y][x] = bit;
      }
    }
    upward = !upward;
  }
  // 格式信息：ECC M = 00，掩码 000 → 数据 00000，BCH(15,5) 生成多项式 0x537，掩码 0x5412
  let fmt = 0; const fmtData = 0b00000;
  let rem = fmtData;
  for (let i = 0; i < 10; i++) rem = (rem << 1) ^ (((rem >> 9) & 1) ? 0x537 : 0);
  fmt = ((fmtData << 10) | (rem & 0x3ff)) ^ 0x5412;
  const fmtBit = (i) => (fmt >> i) & 1;
  const pos1 = [[0,8],[1,8],[2,8],[3,8],[4,8],[5,8],[7,8],[8,8],[8,7],[8,5],[8,4],[8,3],[8,2],[8,1],[8,0]];
  pos1.forEach(([x, y], i) => set(x, y, fmtBit(14 - i)));
  for (let i = 0; i < 7; i++) set(size - 1 - i, 8, fmtBit(14 - i));
  for (let i = 0; i < 7; i++) set(8, size - 7 + i, fmtBit(6 - i));
  set(8, size - 8, 1);
  return m;
}
function qrSvg(text, scale) {
  const m = qrMatrix(text), size = m.length, quiet = 4, s = scale || 6;
  const dim = (size + quiet * 2) * s;
  let d = '';
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++)
    if (m[y][x]) d += `M${(x + quiet) * s} ${(y + quiet) * s}h${s}v${s}h-${s}z`;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${dim}" height="${dim}" viewBox="0 0 ${dim} ${dim}"><rect width="${dim}" height="${dim}" fill="#fff"/><path d="${d}" fill="#000"/></svg>`;
}

module.exports = { packProject, discoverPhones, pushToPhone, serveOnce, qrMatrix, qrSvg, lanIp, zipStore, SERVICE, MAX_SIZE };
