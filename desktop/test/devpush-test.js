// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
const fs = require('fs'), os = require('os'), path = require('path'), net = require('net'), crypto = require('crypto');
const dp = require('../devpush.js');
let pass = 0, fail = 0;
const ok = (c, name) => { if (c) { pass++; console.log('ok -', name); } else { fail++; console.log('FAIL -', name); } };

async function main() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-'));
  fs.writeFileSync(path.join(dir, 'index.html'), '<title>测试项目</title><script>StarDockLAN.send(1)</script>');
  const pkg = dp.packProject(dir, {});
  ok(pkg.manifest.name === '测试项目', 'manifest 自动生成名称');
  ok(pkg.manifest.lan.supported === true, '联机标记检测');
  ok(pkg.buffer.slice(0, 2).toString() === 'PK', '打包为 ZIP');

  // 模拟手机接收端
  let rejectNext = false, received = null;
  const server = net.createServer((sock) => {
    let buf = Buffer.alloc(0), head = null;
    sock.on('data', (chunk) => {
      buf = Buffer.concat([buf, chunk]);
      if (!head) {
        const idx = buf.indexOf(10);
        if (idx < 0) return;
        head = JSON.parse(buf.slice(0, idx).toString());
        buf = buf.slice(idx + 1);
        if (rejectNext) { rejectNext = false; sock.end(JSON.stringify({ type: 'reject' }) + '\n'); return; }
        sock.write(JSON.stringify({ type: 'accept' }) + '\n');
      }
      if (head && buf.length >= head.size) {
        received = buf.slice(0, head.size);
        const sha = crypto.createHash('sha256').update(received).digest('hex');
        sock.end(JSON.stringify({ type: 'done', ok: sha === head.sha256 }) + '\n');
      }
    });
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  let progress = 0;
  await dp.pushToPhone({ host: '127.0.0.1', port }, pkg, { onProgress: (s) => { progress = s; } });
  ok(received && received.equals(pkg.buffer), '直推文件体完整');
  ok(progress === pkg.buffer.length, '进度回调');
  rejectNext = true;
  let rejected = false;
  try { await dp.pushToPhone({ host: '127.0.0.1', port }, pkg, {}); } catch (e) { rejected = !!e.rejected; }
  ok(rejected, '手机拒绝不重试');
  server.close();

  const once = await dp.serveOnce(pkg, 60000);
  const body = await new Promise((resolve, reject) => {
    require('http').get(once.url.replace(/http:\/\/[^/]+/, 'http://127.0.0.1:' + new URL(once.url).port), (res) => {
      const chunks = []; res.on('data', (c) => chunks.push(c)); res.on('end', () => resolve(Buffer.concat(chunks)));
    }).on('error', reject);
  });
  ok(body.equals(pkg.buffer), '扫码 HTTP 一次性下载');
  ok(once.qrText.startsWith('stardock://import?url='), '二维码深链格式');
  const m = dp.qrMatrix(once.qrText);
  ok(m.length >= 25 && m[0][0] === 1 && m[0][6] === 1, 'QR 矩阵生成 V' + ((m.length - 17) / 4));
  fs.writeFileSync(path.join(dir, 'qr.svg'), dp.qrSvg(once.qrText));
  console.log('QR_TEXT=' + once.qrText);
  console.log('QR_SVG=' + path.join(dir, 'qr.svg'));
  console.log(`\n${pass} passed, ${fail} failed`);
  process.exit(fail ? 1 : 0);
}
main().catch((e) => { console.error(e); process.exit(1); });
