'use strict';
/*
 * 纯函数自测（无 GUI）：node test/selftest.js [外部zip路径]
 * 覆盖：i18n 字典完整性/语言解析、机型预设/几何、ZIP 路径校验、
 *       ZIP 解压（store+deflate、CRC、路径穿越拒绝、符号链接拒绝）。
 * 外部 zip 可用 python3 zipfile 造（验证与真实打包工具的兼容）。
 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const zlib = require('zlib');
const S = require('../shared.js');
const { extractZip, listEntries, crc32 } = require('../zip.js');

let passed = 0;
function ok(name, fn) { fn(); passed++; console.log('  ✓ ' + name); }

console.log('i18n');
ok('zh/en 字典键完全一致', () => {
  assert.deepStrictEqual(Object.keys(S.STRINGS.zh).sort(), Object.keys(S.STRINGS.en).sort());
});
ok('中文默认 + 跟随系统', () => {
  assert.strictEqual(S.resolveLang('auto', 'zh-CN'), 'zh');
  assert.strictEqual(S.resolveLang('auto', 'en-US'), 'en');
  assert.strictEqual(S.resolveLang('auto', ''), 'zh');
  assert.strictEqual(S.resolveLang('en', 'zh-CN'), 'en');
  assert.strictEqual(S.t('en', '不存在的键'), '不存在的键');
});

console.log('机型预设');
ok('含 iPhone 17 Pro Max 灵动岛', () => {
  const d = S.deviceById('iphone-17-pro-max');
  assert.strictEqual(d.cutout, 'island');
  const g = S.frameGeometry(d, false);
  assert.strictEqual(g.width, 440); assert.strictEqual(g.height, 956);
  assert.ok(g.cutout && g.cutout.w === 126 && g.safe.top === 59 && g.safe.bottom === 34);
});
ok('横屏交换宽高、安全区转侧边', () => {
  const g = S.frameGeometry(S.deviceById('iphone-17-pro-max'), true);
  assert.strictEqual(g.width, 956); assert.strictEqual(g.height, 440);
  assert.ok(g.safe.left >= 44 && g.safe.right >= 44 && g.safe.top === 0);
  assert.ok(g.cutout.x < 20);
});
ok('刘海/挖孔/无挖孔齐全', () => {
  const kinds = new Set(S.DEVICES.map((d) => d.cutout));
  ['island', 'notch', 'punch', 'none'].forEach((k) => assert.ok(kinds.has(k), k));
  assert.strictEqual(S.frameGeometry(S.deviceById('desktop'), false).cutout, null);
});
ok('手动 IP:端口解析', () => {
  assert.deepStrictEqual(S.parseHostPort('192.168.1.10:12345'), { host: '192.168.1.10', port: 12345 });
  assert.deepStrictEqual(S.parseHostPort('192.168.1.10'), { host: '192.168.1.10', port: null });
  assert.strictEqual(S.parseHostPort('bad addr!!'), null);
  assert.strictEqual(S.parseHostPort('1.2.3.4:99999'), null);
});

console.log('ZIP 路径校验');
ok('合法路径规范化', () => {
  assert.strictEqual(S.sanitizeEntryPath('a/b/index.html'), 'a/b/index.html');
  assert.strictEqual(S.sanitizeEntryPath('./a//b.css'), 'a/b.css');
  assert.strictEqual(S.sanitizeEntryPath('a\\b\\c.js'), 'a/b/c.js');
});
ok('穿越/绝对/盘符拒绝', () => {
  ['../evil.html', 'a/../../evil', '/etc/passwd', 'C:\\evil', 'C:/evil', '', 'a\0b',
   '.. /evil.html', 'a/.. ./evil', 'index.html:ads', 'a/C:evil', 'CON.html', 'nul', 'file. ']
    .forEach((p) =>
    assert.strictEqual(S.sanitizeEntryPath(p), null, p));
});
ok('入口挑选', () => {
  assert.strictEqual(S.pickEntryFile(['site/index.html', 'site/a.html']), 'site/index.html');
  assert.strictEqual(S.pickEntryFile(['index.html', 'sub/index.html']), 'index.html');
  assert.strictEqual(S.pickEntryFile(['a/b/page.html', 'x.html']), 'x.html');
  assert.strictEqual(S.pickEntryFile(['a.css']), null);
});

/* 用手写最小 ZIP 构造器造包（store + deflate + 穿越 + 符号链接） */
function buildZip(entries) {
  const locals = [], centrals = [];
  let offset = 0;
  for (const e of entries) {
    const nameBuf = Buffer.from(e.name, 'utf8');
    const data = Buffer.isBuffer(e.data) ? e.data : Buffer.from(e.data || '', 'utf8');
    const method = e.method || 0;
    const comp = method === 8 ? zlib.deflateRawSync(data) : data;
    const crc = crc32(data);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0); local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x800, 6); local.writeUInt16LE(method, 8);
    local.writeUInt32LE(crc, 14); local.writeUInt32LE(comp.length, 18);
    local.writeUInt32LE(data.length, 22); local.writeUInt16LE(nameBuf.length, 26);
    locals.push(local, nameBuf, comp);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0); central.writeUInt16LE(20, 4); central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x800, 8); central.writeUInt16LE(method, 10);
    central.writeUInt32LE(crc, 16); central.writeUInt32LE(comp.length, 20);
    central.writeUInt32LE(data.length, 24); central.writeUInt16LE(nameBuf.length, 28);
    central.writeUInt32LE(e.externalAttrs || 0, 38);
    central.writeUInt32LE(offset, 42);
    centrals.push(central, nameBuf);
    offset += 30 + nameBuf.length + comp.length;
  }
  const cd = Buffer.concat(centrals);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(entries.length, 8); eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(cd.length, 12); eocd.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, cd, eocd]);
}

console.log('ZIP 解压');
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'stardock-test-'));
ok('store + deflate + 中文名 + 目录条目', () => {
  const zip = buildZip([
    { name: 'site/', data: '' },
    { name: 'site/index.html', data: '<h1>星坞</h1>'.repeat(50), method: 8 },
    { name: 'site/样式.css', data: 'body{color:red}', method: 0 },
    { name: 'site/js/app.js', data: 'console.log(1)'.repeat(200), method: 8 }
  ]);
  const dest = path.join(tmp, 'a');
  const { files } = extractZip(zip, dest);
  assert.deepStrictEqual(files.sort(), ['site/index.html', 'site/js/app.js', 'site/样式.css']);
  assert.ok(fs.readFileSync(path.join(dest, 'site/index.html'), 'utf8').includes('星坞'));
  assert.strictEqual(S.pickEntryFile(files), 'site/index.html');
});
ok('路径穿越整包拒绝', () => {
  const zip = buildZip([{ name: 'index.html', data: 'x' }, { name: '../evil.html', data: 'x' }]);
  assert.throws(() => extractZip(zip, path.join(tmp, 'b')), /路径穿越|非法/);
  assert.ok(!fs.existsSync(path.join(tmp, 'evil.html')));
});
ok('符号链接条目拒绝', () => {
  const zip = buildZip([{ name: 'link', data: '/etc/passwd', externalAttrs: (0o120777 << 16) >>> 0 }]);
  assert.throws(() => extractZip(zip, path.join(tmp, 'c')), /符号链接/);
});
ok('重复条目拒绝', () => {
  const zip = buildZip([{ name: 'a.txt', data: '1' }, { name: 'a.txt', data: '2' }]);
  assert.throws(() => extractZip(zip, path.join(tmp, 'dup')), /重复|碰撞/);
});
ok('大小写碰撞拒绝（A.txt/a.txt）', () => {
  const zip = buildZip([{ name: 'A.txt', data: '1' }, { name: 'a.txt', data: '2' }]);
  assert.throws(() => extractZip(zip, path.join(tmp, 'case')), /碰撞/);
});
ok('NFC/NFD 碰撞拒绝', () => {
  const nfc = 'café.txt'.normalize('NFC');
  const nfd = 'café.txt'.normalize('NFD');
  assert.notStrictEqual(nfc, nfd);
  const zip = buildZip([{ name: nfc, data: '1' }, { name: nfd, data: '2' }]);
  assert.throws(() => extractZip(zip, path.join(tmp, 'nfc')), /碰撞/);
});
ok('文件/目录同名冲突拒绝', () => {
  const zip = buildZip([{ name: 'a', data: '1' }, { name: 'a/b.txt', data: '2' }]);
  assert.throws(() => extractZip(zip, path.join(tmp, 'conflict')), /冲突/);
  const zip2 = buildZip([{ name: 'A/x.txt', data: '1' }, { name: 'a/y.txt', data: '2' }]);
  assert.throws(() => extractZip(zip2, path.join(tmp, 'conflict2')), /碰撞/);
});
ok('末级 wx：预置文件/硬链接/符号链接不被覆盖截断', () => {
  const outside = path.join(tmp, 'outside-keep.txt');
  fs.writeFileSync(outside, 'keep-me');
  for (const [label, plant] of [
    ['plain', (dest) => fs.writeFileSync(path.join(dest, 'index.html'), 'old')],
    ['hardlink', (dest) => fs.linkSync(outside, path.join(dest, 'index.html'))],
    ['symlink', (dest) => fs.symlinkSync(outside, path.join(dest, 'index.html'))]
  ]) {
    const dest = path.join(tmp, 'wx-' + label);
    fs.mkdirSync(dest, { recursive: true });
    plant(dest);
    const zip = buildZip([
      { name: 'first.txt', data: 'first' },
      { name: 'index.html', data: 'evil-overwrite' }
    ]);
    assert.throws(() => extractZip(zip, dest), /已存在/, label);
    // 预检先于写入：first.txt 也不应落盘；外部文件原样
    assert.ok(!fs.existsSync(path.join(dest, 'first.txt')), label);
    assert.strictEqual(fs.readFileSync(outside, 'utf8'), 'keep-me', label);
  }
});
ok('父级预置符号链接拒绝且不写出 dest', () => {
  const outsideDir = path.join(tmp, 'outside-dir');
  fs.mkdirSync(outsideDir);
  const dest = path.join(tmp, 'parent-link');
  fs.mkdirSync(dest);
  fs.symlinkSync(outsideDir, path.join(dest, 'sub'));
  const zip = buildZip([{ name: 'sub/evil.txt', data: 'evil' }]);
  assert.throws(() => extractZip(zip, dest), /父级/);
  assert.ok(!fs.existsSync(path.join(outsideDir, 'evil.txt')));
});
ok('CRC 损坏拒绝', () => {
  const zip = buildZip([{ name: 'index.html', data: 'hello world hello', method: 0 }]);
  const bad = Buffer.from(zip);
  bad[30 + 'index.html'.length] ^= 0xff; // 改数据字节
  assert.throws(() => extractZip(bad, path.join(tmp, 'd')), /CRC/);
});
ok('非 ZIP 拒绝', () => {
  assert.throws(() => listEntries(Buffer.from('not a zip at all........')), /ZIP/);
});

const externalZip = process.argv[2];
if (externalZip) {
  console.log('外部 ZIP（python zipfile 造包）: ' + externalZip);
  ok('外部包解压 + 入口', () => {
    const dest = path.join(tmp, 'external');
    const { files } = extractZip(fs.readFileSync(externalZip), dest);
    console.log('    files:', files.join(', '));
    const entry = S.pickEntryFile(files);
    assert.ok(entry && entry.endsWith('.html'), 'entry=' + entry);
    assert.ok(fs.existsSync(path.join(dest, ...entry.split('/'))));
  });
}

fs.rmSync(tmp, { recursive: true, force: true });
console.log('\n全部通过：' + passed + ' 项');
