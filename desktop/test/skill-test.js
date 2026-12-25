// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* Skill 中心自测：内置列表/文案/深链/manifest/.stardock-skill 包解析。
 * 运行：node test/skill-test.js */
const assert = require('assert');
const zlib = require('zlib');
const skill = require('../skill.js');
const { crc32 } = require('../zip.js');

let passed = 0;
function ok(cond, name) {
  assert(cond, 'FAIL: ' + name);
  passed++;
  console.log('ok - ' + name);
}

/* 内置列表与文案 */
ok(skill.BUILTIN.length === 2, 'two builtin skills');
ok(skill.builtinById('stardock-mobile').platform === 'mobile', 'mobile builtin');
ok(skill.builtinById('stardock-desktop').platform === 'desktop', 'desktop builtin');
ok(skill.builtinById('nope') === null, 'unknown builtin null');
const zh = skill.installText(skill.builtinById('stardock-mobile'), 'zh');
ok(zh.includes('skills/stardock-mobile/SKILL.md') &&
   zh.includes('stardock://skill/stardock-mobile'), 'zh install text has url+deeplink');
const en = skill.installText(skill.builtinById('stardock-desktop'), 'en');
ok(en.startsWith('Please install') && en.includes('stardock-desktop'), 'en install text');
ok(skill.shareText(skill.builtinById('stardock-mobile'), 'zh')
  .includes('安装指令'), 'zh share text');
ok(skill.repoSkillUrl('stardock-mobile') ===
  'https://github.com/xiaoyuzhou21/htmlshell-ios/blob/main/skills/stardock-mobile/SKILL.md',
  'repo skill url');

/* 深链 */
ok(skill.parseSkillDeepLink('stardock://skill/stardock-mobile').id ===
  'stardock-mobile', 'deeplink path form');
ok(skill.parseSkillDeepLink('stardock://skill?id=stardock-desktop').id ===
  'stardock-desktop', 'deeplink query form');
ok(skill.parseSkillDeepLink('stardock://skill').id === '', 'deeplink bare skill');
ok(skill.parseSkillDeepLink('stardock://skill/unknown-x').id === 'unknown-x',
  'deeplink unknown id kept for list+notice');
ok(skill.parseSkillDeepLink('stardock://import?url=x') === null, 'import link not skill');
ok(skill.parseSkillDeepLink('https://example.com') === null, 'https not skill');
ok(skill.isSkillFileName('a/b/My.stardock-skill'), 'skill file name');
ok(!skill.isSkillFileName('x.stardock'), 'stardock pkg is not skill file');

/* manifest 归一化 */
const m = skill.normalizeManifest({
  format: 'stardock-skill', formatVersion: 1, id: 'x', name: ' X ',
  version: '1.0.0', platforms: ['mobile', 'desktop'], author: 'me'
});
ok(m.name === 'X' && m.platform === 'all', 'manifest normalize platforms[]');
assert.throws(() => skill.normalizeManifest({ format: 'other', formatVersion: 1, name: 'x' }),
  /stardock-skill/); passed++; console.log('ok - manifest wrong format rejected');
assert.throws(() => skill.normalizeManifest({ format: 'stardock-skill', formatVersion: 2, name: 'x' }),
  /formatVersion/); passed++; console.log('ok - manifest v2 rejected');
assert.throws(() => skill.normalizeManifest({ format: 'stardock-skill', formatVersion: 1 }),
  /name/); passed++; console.log('ok - manifest missing name rejected');

/* 构造最小 ZIP（store + deflate）验证包解析 */
function zipBuffer(files) {
  const locals = [];
  const centrals = [];
  let offset = 0;
  for (const [name, text, deflate] of files) {
    const data = Buffer.from(text, 'utf8');
    const stored = deflate ? zlib.deflateRawSync(data) : data;
    const method = deflate ? 8 : 0;
    const nameBuf = Buffer.from(name, 'utf8');
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x800, 6);
    local.writeUInt16LE(method, 8);
    local.writeUInt32LE(crc32(data), 14);
    local.writeUInt32LE(stored.length, 18);
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(nameBuf.length, 26);
    locals.push(local, nameBuf, stored);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x800, 8);
    central.writeUInt16LE(method, 10);
    central.writeUInt32LE(crc32(data), 16);
    central.writeUInt32LE(stored.length, 20);
    central.writeUInt32LE(data.length, 24);
    central.writeUInt16LE(nameBuf.length, 28);
    central.writeUInt32LE(offset, 42);
    centrals.push(central, nameBuf);
    offset += 30 + nameBuf.length + stored.length;
  }
  const cd = Buffer.concat(centrals);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(files.length, 8);
  eocd.writeUInt16LE(files.length, 10);
  eocd.writeUInt32LE(cd.length, 12);
  eocd.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, cd, eocd]);
}

const manifest = JSON.stringify({
  format: 'stardock-skill', formatVersion: 1, id: 'demo',
  name: '演示 Skill', version: '0.1.0', platform: 'mobile', author: 'tester'
});
const pkg = skill.parseSkillPackageBuffer(zipBuffer([
  ['manifest.json', manifest, false],
  ['SKILL.md', '# Demo\nhello\n', true]
]));
ok(pkg.manifest.name === '演示 Skill' && pkg.manifest.version === '0.1.0' &&
   pkg.manifest.platform === 'mobile', 'package manifest parsed');
ok(pkg.markdown.includes('# Demo'), 'package SKILL.md parsed (deflate)');

const nested = skill.parseSkillPackageBuffer(zipBuffer([
  ['demo/manifest.json', manifest, false],
  ['demo/SKILL.md', '# Nested\n', false]
]));
ok(nested.markdown.includes('Nested'), 'package single top folder ok');

assert.throws(() => skill.parseSkillPackageBuffer(zipBuffer([
  ['SKILL.md', '# x\n', false]
])), /manifest/); passed++; console.log('ok - package without manifest rejected');
assert.throws(() => skill.parseSkillPackageBuffer(zipBuffer([
  ['manifest.json', manifest, false]
])), /SKILL\.md/); passed++; console.log('ok - package without SKILL.md rejected');
assert.throws(() => skill.parseSkillPackageBuffer(zipBuffer([
  ['a/manifest.json', manifest, false],
  ['b/SKILL.md', '# x\n', false]
])), /同一目录/); passed++; console.log('ok - package split dirs rejected');

console.log('skill-test: ' + passed + ' passed');
