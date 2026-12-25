// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
'use strict';
const fs = require('fs'), os = require('os'), path = require('path');
const sp = require('../site-protocol.js');
const root = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-compat-'));
fs.mkdirSync(path.join(root, 'assets'));
fs.writeFileSync(path.join(root, 'index.html'), '<html>hi');
fs.writeFileSync(path.join(root, 'assets', 'App.JS'), 'x'.repeat(100));
let fail = 0;
function check(name, cond) { console.log((cond ? 'ok ' : 'FAIL ') + name); if (!cond) fail++; }
check('case-insensitive asset', sp.serveSiteFile(root, 'index.html', '/assets/app.js', {}).status === 200);
check('SPA nav fallback', sp.serveSiteFile(root, 'index.html', '/dashboard/settings', { accept: 'text/html' }).status === 200);
check('api no fallback', sp.serveSiteFile(root, 'index.html', '/api/users', { accept: 'text/html' }).status === 404);
check('traversal blocked', sp.serveSiteFile(root, 'index.html', '/../etc/passwd', {}).status === 404);
check('range', sp.serveSiteFile(root, 'index.html', '/assets/App.JS', { range: 'bytes=0-9' }).status === 206);
check('mime wasm', sp.mimeOf('a.wasm') === 'application/wasm');
check('gbk sniff', sp.sniffCharset(Buffer.from([0xd6, 0xd0, 0xce, 0xc4])) === 'gb18030');
process.exit(fail ? 1 : 0);
