#!/usr/bin/env node
'use strict';
/** tools/lan-conformance.js 自测：正常仓通过、篡改向量被抓、--json 形状。
 *  运行：node tools/test-lan-conformance.js（全过退出码 0） */
const fs = require('fs');
const os = require('os');
const path = require('path');
const { execFileSync } = require('child_process');

const TOOL = path.join(__dirname, 'lan-conformance.js');
const ROOT = path.join(__dirname, '..');
let passed = 0; let failed = 0;
function check(name, cond, extra) {
  if (cond) { passed += 1; console.log('  PASS ' + name); }
  else { failed += 1; console.log('  FAIL ' + name + (extra ? ' -- ' + extra : '')); }
}
function run(args) {
  try {
    const out = execFileSync(process.execPath, [TOOL].concat(args),
      { encoding: 'utf8' });
    return { code: 0, out };
  } catch (e) {
    return { code: e.status, out: String(e.stdout || '') };
  }
}

// 1. 本仓应通过（WARN 仅限已登记差异）
const r1 = run([]);
check('repo-passes', r1.code === 0, r1.out);
check('repo-report-counts', /PASS \d+ · WARN \d+ · FAIL 0/.test(r1.out));

// 2. --json 形状
const r2 = run(['--json']);
let parsed = null;
try { parsed = JSON.parse(r2.out); } catch (_) { /* below */ }
check('json-shape', r2.code === 0 && parsed && parsed.counts.FAIL === 0 &&
  Array.isArray(parsed.results) && parsed.results.length > 50);

// 3. 篡改 crypto 向量必须被抓（临时根目录，只放向量文件）
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'lan-conf-'));
try {
  fs.mkdirSync(path.join(tmp, 'docs'));
  const vectors = JSON.parse(fs.readFileSync(
    path.join(ROOT, 'docs', 'lan-test-vectors.json'), 'utf8'));
  const seal = vectors.groups.v2.find((v) => v.id === 'v2.enc.frame-seal');
  seal.expect.d = seal.expect.d.replace(/.$/, 'A');
  fs.writeFileSync(path.join(tmp, 'docs', 'lan-test-vectors.json'),
    JSON.stringify(vectors));
  const r3 = run(['--root', tmp]);
  check('tampered-vector-caught', r3.code === 1 &&
    r3.out.includes('FAIL crypto.v2.enc.frame-seal'), r3.out);
} finally {
  fs.rmSync(tmp, { recursive: true, force: true });
}

console.log(passed + ' passed, ' + failed + ' failed');
process.exit(failed ? 1 : 0);
