// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 打包清单静态守卫：electron-builder 只打 package.json build.files
 * 列出的文件，根目录 JS 顶层 require 到未列文件时，开发版正常、
 * 打包版启动即崩（如 net-core.js 曾漏列）。本测试扫描 desktop
 * 根目录全部 JS 的相对 require（及 path.join(__dirname, 'x.js')
 * 这类同等致命的运行时文件引用），断言每个被引用文件都命中
 * build.files 清单，防再漏。
 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const root = path.join(__dirname, '..');
const pkg = require('../package.json');
const patterns = [];
for (const entry of (pkg.build && pkg.build.files) || []) {
  if (typeof entry === 'string') patterns.push(entry);
  else if (entry && Array.isArray(entry.filter)) patterns.push(...entry.filter);
  else if (entry && typeof entry.from === 'string') patterns.push(entry.from);
}
assert.ok(patterns.length > 0, 'package.json build.files 为空');

/* build.files 是 glob 清单（可含 **、*、? 与 ! 排除）；按
 * electron-builder 语义做最小匹配：后出现的模式覆盖先前的。 */
function globToRegExp(glob) {
  let re = '';
  for (let i = 0; i < glob.length; i++) {
    const c = glob[i];
    if (c === '*') {
      if (glob[i + 1] === '*') {
        if (glob[i + 2] === '/') { re += '(?:.*/)?'; i += 2; }
        else { re += '.*'; i += 1; }
      } else re += '[^/]*';
    } else if (c === '?') re += '[^/]';
    else re += c.replace(/[.+^${}()|[\]\\]/g, '\\$&');
  }
  return new RegExp('^' + re + '$');
}
const compiled = patterns.map((p) => {
  const negated = p.startsWith('!');
  return { negated, re: globToRegExp(negated ? p.slice(1) : p) };
});
function inBuildFiles(relPosix) {
  let included = false;
  for (const { negated, re } of compiled) {
    if (re.test(relPosix)) included = !negated;
  }
  return included;
}

/* 相对 spec 解析成 desktop 内的 posix 相对路径；无扩展名按
 * Node 规则补 .js/.json/index.js。逃出 desktop 或文件不存在
 * 都算坏引用，一并报出。 */
function resolveSpec(spec) {
  const base = path.posix.normalize(spec.replace(/^\.\//, ''));
  if (base.startsWith('../') || base === '..') return { error: '引用逃出 desktop/：' + spec };
  const candidates = /\.(js|json|node)$/.test(base)
    ? [base]
    : [base + '.js', base + '.json', base + '/index.js'];
  const found = candidates.find((c) => fs.existsSync(path.join(root, c)));
  return found ? { rel: found } : { error: '被引用的文件不存在：' + spec };
}

const rootJs = fs.readdirSync(root).filter((f) => f.endsWith('.js')).sort();
assert.ok(rootJs.length > 0, 'desktop 根目录没有 JS 文件');
const problems = [];
let checked = 0;
for (const file of rootJs) {
  const src = fs.readFileSync(path.join(root, file), 'utf8');
  const specs = new Set();
  for (const m of src.matchAll(/require\(\s*(['"`])(\.\.?\/[^'"`]+)\1\s*\)/g)) specs.add(m[2]);
  for (const m of src.matchAll(/path\.join\(\s*__dirname\s*,\s*(['"])([^'"]+\.js)\1\s*\)/g)) {
    specs.add('./' + m[2]);
  }
  for (const spec of specs) {
    checked++;
    const { rel, error } = resolveSpec(spec);
    if (error) problems.push(file + ' → ' + error);
    else if (!inBuildFiles(rel)) {
      problems.push(file + ' → ' + rel + ' 不在 build.files 清单内（打包版将缺此文件）');
    }
  }
}
/* 入口本身漏列同样启动即崩，一并守住。 */
if (pkg.main && !inBuildFiles(pkg.main)) {
  problems.push('package.json main → ' + pkg.main + ' 不在 build.files 清单内');
}
assert.ok(checked > 0, '未扫描到任何相对 require，守卫失效');
assert.deepStrictEqual(problems, [], 'build.files 漏列：\n  ' + problems.join('\n  '));
console.log('  ✓ build.files 覆盖根目录 JS 全部 ' + checked + ' 处相对引用（含 main 入口）');
console.log('\nbuild-files-test: 1 passed');
