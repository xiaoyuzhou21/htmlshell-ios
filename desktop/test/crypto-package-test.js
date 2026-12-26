// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * 官方精选加密包自测：node test/crypto-package-test.js
 * 覆盖 AES-256-GCM 格式（nonce12+密文+tag16 / .enc 条目 / manifest.encryption）、
 * .key/密钥码解析、safeStorage 本机密钥库（假实现）、打包加密（默认关）与
 * 导入解密（无密钥/错密钥/篡改拒绝、旧站保留）、普通包照常、虚拟列表窗口。
 */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { Readable } = require('stream');
const cryptoPkg = require('../crypto-package.js');
const guards = require('../guards.js');
const devpush = require('../devpush.js');
const provenance = require('../provenance.js');
const shared = require('../shared.js');
const { listEntries } = require('../zip.js');

let passed = 0;
function ok(name, fn) {
  const r = fn();
  if (r && r.then) return r.then(() => { passed++; console.log('  ✓ ' + name); });
  passed++; console.log('  ✓ ' + name);
  return Promise.resolve();
}
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'stardock-crypto-'));
function write(file, data) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, data);
  return file;
}
function makeProject(dir) {
  write(path.join(dir, 'index.html'), '<title>精选应用</title><h1>hi</h1><script src="assets/app.js"></script>');
  write(path.join(dir, 'assets/app.js'), 'console.log("app");'.repeat(200));
  write(path.join(dir, 'manifest.json'), JSON.stringify({
    formatVersion: 1, name: '精选应用', version: '2.0.0', author: '官方',
    entry: 'index.html', permissions: ['storage']
  }));
  return dir;
}

async function main() {
  console.log('密钥格式');
  await ok('.key 文件 / 密钥码 / hex / base64 解析一致', () => {
    for (let i = 0; i < 50; i++) {
      const key = cryptoPkg.generateKey();
      assert.ok(cryptoPkg.parseKeyInput(cryptoPkg.formatKeyFile(key)).key.equals(key));
      assert.ok(cryptoPkg.parseKeyInput(cryptoPkg.formatKeyCode(key)).key.equals(key));
      assert.ok(cryptoPkg.parseKeyInput(key.toString('hex')).key.equals(key));
      assert.ok(cryptoPkg.parseKeyInput(key.toString('base64')).key.equals(key));
      assert.strictEqual(cryptoPkg.parseKeyInput(cryptoPkg.formatKeyCode(key)).keyId,
        cryptoPkg.keyIdOf(key));
    }
    assert.throws(() => cryptoPkg.parseKeyInput('SDKEY1-AAAA'), /密钥码/);
    assert.throws(() => cryptoPkg.parseKeyInput('不是密钥'), /无法识别/);
    const key = cryptoPkg.generateKey();
    const tampered = JSON.parse(cryptoPkg.formatKeyFile(key));
    tampered.keyId = '0000000000000000';
    assert.throws(() => cryptoPkg.parseKeyInput(JSON.stringify(tampered)), /指纹/);
  });

  console.log('AES-256-GCM 单文件');
  await ok('nonce12+密文+tag16 布局、空文件、篡改拒绝', () => {
    const key = cryptoPkg.generateKey();
    const plain = Buffer.from('hello 星坞');
    const sealed = cryptoPkg.encryptBuffer(key, plain);
    assert.strictEqual(sealed.length, 12 + plain.length + 16);
    assert.ok(cryptoPkg.decryptBuffer(key, sealed).equals(plain));
    assert.strictEqual(cryptoPkg.decryptBuffer(key,
      cryptoPkg.encryptBuffer(key, Buffer.alloc(0))).length, 0);
    const bad = Buffer.from(sealed); bad[15] ^= 1;
    assert.throws(() => cryptoPkg.decryptBuffer(key, bad),
      (e) => e.code === 'STARDOCK_KEY_INVALID');
    assert.throws(() => cryptoPkg.decryptBuffer(cryptoPkg.generateKey(), sealed),
      (e) => e.code === 'STARDOCK_KEY_INVALID');
    // 同明文两次加密 nonce 不同
    assert.ok(!cryptoPkg.encryptBuffer(key, plain)
      .equals(cryptoPkg.encryptBuffer(key, plain)));
  });
  await ok('流式解密任意分块 + 篡改在 final 报错', async () => {
    const key = cryptoPkg.generateKey();
    const plain = Buffer.alloc(200000, 7);
    const sealed = cryptoPkg.encryptBuffer(key, plain);
    const chunks = [];
    const src = Readable.from([
      sealed.subarray(0, 5), sealed.subarray(5, 12), sealed.subarray(12, 100000),
      sealed.subarray(100000, sealed.length - 3), sealed.subarray(sealed.length - 3)
    ]);
    for await (const c of src.pipe(cryptoPkg.createDecryptStream(key))) chunks.push(c);
    assert.ok(Buffer.concat(chunks).equals(plain));
    const bad = Buffer.from(sealed); bad[50000] ^= 1;
    await assert.rejects(async () => {
      for await (const c of Readable.from([bad]).pipe(cryptoPkg.createDecryptStream(key))) {
        void c;
      }
    }, (e) => e.code === 'STARDOCK_KEY_INVALID');
  });

  console.log('safeStorage 本机密钥库');
  await ok('包裹存取、换机解不开按无密钥、不可用不落盘', () => {
    const file = path.join(tmp, 'vault/package-keys.json');
    // 假 safeStorage：XOR 混淆模拟本机绑定（另一台机器密钥不同解不开）
    const machine = (secret) => ({
      isAvailable: () => true,
      encrypt: (t) => Buffer.from([...Buffer.from(t)].map((b) => b ^ secret)),
      decrypt: (b) => Buffer.from([...b].map((x) => x ^ secret)).toString('utf8')
    });
    const vault = cryptoPkg.createKeyVault(file, machine(0x5a));
    const key = cryptoPkg.generateKey();
    assert.strictEqual(vault.set(key), true);
    assert.ok(vault.get(cryptoPkg.keyIdOf(key)).equals(key));
    assert.ok(!fs.readFileSync(file, 'utf8').includes(key.toString('base64')));
    if (process.platform !== 'win32') {
      assert.strictEqual(fs.statSync(file).mode & 0o777, 0o600);
    }
    // 拷到另一台机器：包裹串解不开/指纹不符 -> null，须重新提供密钥
    const other = cryptoPkg.createKeyVault(file, machine(0x11));
    assert.strictEqual(other.get(cryptoPkg.keyIdOf(key)), null);
    // safeStorage 不可用：拒绝落盘（绝不明文存）
    const file2 = path.join(tmp, 'vault2/keys.json');
    const dead = cryptoPkg.createKeyVault(file2, {
      isAvailable: () => false,
      encrypt: () => { throw new Error('no'); },
      decrypt: () => { throw new Error('no'); }
    });
    assert.strictEqual(dead.set(key), false);
    assert.ok(!fs.existsSync(file2));
    assert.strictEqual(dead.get(cryptoPkg.keyIdOf(key)), null);
  });

  console.log('打包加密（官方选项，默认关）');
  const proj = makeProject(path.join(tmp, 'proj'));
  await ok('默认打包不加密不设限（普通自用/分享）', () => {
    const pkg = devpush.packProject(proj, { author: '我' });
    assert.strictEqual(pkg.manifest.encryption, undefined);
    assert.strictEqual(pkg.encryption, undefined);
    const names = listEntries(pkg.buffer).map((e) => e.name);
    assert.ok(names.includes('index.html') && !names.some((n) => n.endsWith('.enc')));
  });
  const encPkg = devpush.packProject(proj, { author: '官方', encrypt: true });
  const encFile = write(path.join(tmp, 'curated.stardock'), encPkg.buffer);
  await ok('encrypt:true 产 tools 分块格式（fv2/wrappedKey/水印）+ .key', () => {
    assert.strictEqual(encPkg.manifest.formatVersion, 2);
    assert.strictEqual(encPkg.manifest.encryption.algorithm, 'AES-256-GCM');
    assert.strictEqual(encPkg.manifest.encryption.version, 1);
    assert.strictEqual(encPkg.manifest.encryption.watermark.distributionId,
      encPkg.encryption.distributionId);
    assert.strictEqual(encPkg.manifest.provenance.distributionId,
      encPkg.encryption.distributionId);
    assert.strictEqual(encPkg.manifest.entry, 'index.html');
    const names = listEntries(encPkg.buffer).map((e) => e.name).sort();
    assert.deepStrictEqual(names, ['assets/app.js', 'index.html', 'manifest.json']);
    assert.deepStrictEqual(encPkg.manifest.encryption.encryptedFiles,
      ['assets/app.js', 'index.html']);
    const parsed = cryptoPkg.parseKeyInput(encPkg.encryption.keyFile);
    assert.strictEqual(parsed.distributionId, encPkg.encryption.distributionId);
    assert.ok(cryptoPkg.parseKeyInput(encPkg.encryption.keyCode).key.equals(parsed.key));
    // provenance 哈希覆盖密文：无密钥也可校验完整性
    const info = provenance.inspectPackageFile(encFile);
    assert.strictEqual(info.hashOk, true);
  });

  console.log('导入解密');
  const peeked = guards.peekStardockManifest(encFile);
  await ok('peek 识别加密包（入口逻辑路径、权限照常）', () => {
    assert.strictEqual(peeked.encryption.algorithm, 'AES-256-GCM');
    assert.strictEqual(peeked.encryption.format, 'chunked');
    assert.deepStrictEqual(peeked.permissions, ['storage']);
    assert.strictEqual(peeked.entry, 'index.html');
  });
  await ok('无密钥拒绝（STARDOCK_KEY_REQUIRED 带 keyId）', () => {
    assert.throws(() => guards.materializeSite(path.join(tmp, 'site1'),
      { kind: 'zip', path: encFile, confirmedManifest: peeked }),
    (e) => e.code === 'STARDOCK_KEY_REQUIRED' && e.keyId === peeked.encryption.distributionId);
  });
  await ok('错密钥拒绝且旧站保留', () => {
    const dest = path.join(tmp, 'site2');
    write(path.join(dest, 'index.html'), '旧站');
    assert.throws(() => guards.materializeSite(dest,
      { kind: 'zip', path: encFile, confirmedManifest: peeked,
        decryptionKey: cryptoPkg.generateKey() }),
    (e) => e.code === 'STARDOCK_KEY_INVALID');
    assert.strictEqual(fs.readFileSync(path.join(dest, 'index.html'), 'utf8'), '旧站');
  });
  await ok('正确密钥（.key 解析）解密导入，站点为明文逻辑文件', () => {
    const dest = path.join(tmp, 'site3');
    const { key } = cryptoPkg.parseKeyInput(encPkg.encryption.keyFile);
    const entry = guards.materializeSite(dest,
      { kind: 'zip', path: encFile, confirmedManifest: peeked, decryptionKey: key });
    assert.strictEqual(entry, 'index.html');
    const html = fs.readFileSync(path.join(dest, 'index.html'), 'utf8');
    assert.ok(html.includes('精选应用'));
    // 分发水印保留（泄露溯源）
    assert.ok(html.includes('stardock-wm:' + encPkg.encryption.distributionId));
    assert.ok(fs.readFileSync(path.join(dest, 'assets/app.js'), 'utf8').includes('console.log'));
  });
  await ok('未确认权限时不解密（confirmed=null 拒绝）', () => {
    const { key } = cryptoPkg.parseKeyInput(encPkg.encryption.keyCode);
    assert.throws(() => guards.materializeSite(path.join(tmp, 'site4'),
      { kind: 'zip', path: encFile, confirmedManifest: null, decryptionKey: key }),
    /未经权限确认/);
  });
  await ok('加密包混入明文文件 / 算法造假拒绝', () => {
    const key = cryptoPkg.generateKey();
    const manifest = {
      formatVersion: 1, name: 'x', entry: 'index.html', permissions: [],
      encryption: cryptoPkg.encryptionField(key)
    };
    const mixed = write(path.join(tmp, 'mixed.stardock'), devpush.zipStore([
      { name: 'manifest.json', data: Buffer.from(JSON.stringify(manifest)) },
      { name: 'index.html.enc', data: cryptoPkg.encryptBuffer(key, Buffer.from('<h1>x</h1>')) },
      { name: 'evil.js', data: Buffer.from('alert(1)') }
    ]));
    assert.throws(() => guards.peekStardockManifest(mixed), /未加密文件/);
    // 分块格式未分类文件拒绝
    const chunked = devpush.packProject(proj, { encrypt: true });
    const { extractEntry } = require('../zip.js');
    const entries = listEntries(chunked.buffer).map((e) => ({
      name: e.name, data: extractEntry(chunked.buffer, e)
    }));
    entries.push({ name: 'evil.js', data: Buffer.from('alert(1)') });
    const unclassified = write(path.join(tmp, 'unclassified.stardock'),
      devpush.zipStore(entries));
    assert.throws(() => guards.peekStardockManifest(unclassified), /未分类/);
    const bogus = write(path.join(tmp, 'bogus.stardock'), devpush.zipStore([
      { name: 'manifest.json', data: Buffer.from(JSON.stringify(Object.assign({}, manifest, {
        encryption: { algorithm: 'ROT13', version: 1 }
      }))) },
      { name: 'index.html', data: Buffer.from('<h1>x</h1>') }
    ]));
    assert.throws(() => guards.peekStardockManifest(bogus), /加密算法不受支持/);
  });
  await ok('普通包照常导入（无密钥流程）', () => {
    const plain = devpush.packProject(proj, { author: '我' });
    const file = write(path.join(tmp, 'plain.stardock'), plain.buffer);
    const man = guards.peekStardockManifest(file);
    assert.strictEqual(man.encryption, null);
    const dest = path.join(tmp, 'site5');
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'zip', path: file, confirmedManifest: man }), 'index.html');
  });
  await ok('加密文件夹导入解密', () => {
    const key = cryptoPkg.generateKey();
    const dir = path.join(tmp, 'enc-folder');
    write(path.join(dir, 'manifest.json'), JSON.stringify({
      formatVersion: 1, name: '文件夹精选', entry: 'index.html', permissions: [],
      encryption: cryptoPkg.encryptionField(key)
    }));
    write(path.join(dir, 'index.html.enc'),
      cryptoPkg.encryptBuffer(key, Buffer.from('<h1>folder</h1>')));
    const man = guards.peekFolderManifest(dir);
    assert.ok(man.encryption);
    const dest = path.join(tmp, 'site6');
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'folder', path: dir, confirmedManifest: man, decryptionKey: key }),
    'index.html');
    assert.ok(fs.readFileSync(path.join(dest, 'index.html'), 'utf8').includes('folder'));
  });
  await ok('加密包重打包：无密钥拒绝，有密钥可转明文/换钥重加密', () => {
    assert.throws(() => devpush.packProject(encFile, {}),
      (e) => e.code === 'STARDOCK_KEY_REQUIRED');
    const { key } = cryptoPkg.parseKeyInput(encPkg.encryption.keyFile);
    const plain = devpush.packProject(encFile, { decryptionKey: key });
    assert.strictEqual(plain.manifest.encryption, undefined);
    assert.ok(listEntries(plain.buffer).some((e) => e.name === 'index.html'));
    const reEnc = devpush.packProject(encFile, { decryptionKey: key, encrypt: true });
    assert.notStrictEqual(reEnc.encryption.distributionId, encPkg.encryption.distributionId);
  });
  await ok('manifestMatchesConfirmed 含加密声明（确认后换包拦截）', () => {
    const a = guards.parsePackageManifest(JSON.stringify({
      formatVersion: 1, name: 'x', entry: 'index.html',
      encryption: cryptoPkg.encryptionField(cryptoPkg.generateKey())
    }));
    const b = guards.parsePackageManifest(JSON.stringify({
      formatVersion: 1, name: 'x', entry: 'index.html'
    }));
    assert.strictEqual(guards.manifestMatchesConfirmed(a, a), true);
    assert.strictEqual(guards.manifestMatchesConfirmed(a, b), false);
    assert.strictEqual(guards.manifestMatchesConfirmed(b, a), false);
  });

  console.log('.enc 格式兼容 + 设备绑定');
  await ok("encryptFormat:'enc' 打包与导入（nonce+密文+tag）", () => {
    const pkg = devpush.packProject(proj, { encrypt: true, encryptFormat: 'enc' });
    assert.strictEqual(pkg.manifest.formatVersion, 1);
    const file = write(path.join(tmp, 'enc-format.stardock'), pkg.buffer);
    const man = guards.peekStardockManifest(file);
    assert.strictEqual(man.encryption.format, 'enc');
    assert.strictEqual(man.encryption.keyId, pkg.encryption.keyId);
    const { key } = cryptoPkg.parseKeyInput(pkg.encryption.keyCode);
    const dest = path.join(tmp, 'site-enc');
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'zip', path: file, confirmedManifest: man, decryptionKey: key }),
    'index.html');
    assert.ok(fs.readFileSync(path.join(dest, 'index.html'), 'utf8').includes('精选应用'));
  });
  await ok('device 绑定：指纹不符拒绝、相符导入', () => {
    const pkg = devpush.packProject(proj, {
      encrypt: true, bindDevice: 'device-fingerprint-A'
    });
    const file = write(path.join(tmp, 'device.stardock'), pkg.buffer);
    const man = guards.peekStardockManifest(file);
    assert.strictEqual(man.encryption.bindingType, 'device');
    const { key } = cryptoPkg.parseKeyInput(pkg.encryption.keyFile);
    assert.throws(() => guards.materializeSite(path.join(tmp, 'site-dev1'),
      { kind: 'zip', path: file, confirmedManifest: man, decryptionKey: key,
        deviceFingerprint: 'device-fingerprint-B' }),
    (e) => e.code === 'STARDOCK_DEVICE_MISMATCH');
    const dest = path.join(tmp, 'site-dev2');
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'zip', path: file, confirmedManifest: man, decryptionKey: key,
        deviceFingerprint: 'device-fingerprint-A' }), 'index.html');
  });

  console.log('与 tools/pack-stardock 互通');
  await ok('tools 打加密包 -> 桌面导入；桌面打包 -> tools --check --key', () => {
    const { spawnSync } = require('child_process');
    const packTool = path.join(__dirname, '..', '..', 'tools', 'pack-stardock');
    if (!fs.existsSync(packTool)) return; // tools 不在时跳过（单独拷贝 desktop）
    const out = path.join(tmp, 'tools-curated.stardock');
    const keyOut = path.join(tmp, 'tools-curated.key');
    let r = spawnSync(packTool, [proj, '-o', out, '--encrypt',
      '--key-out', keyOut, '--provenance', 'author=官方'],
      { encoding: 'utf8', timeout: 60000 });
    assert.strictEqual(r.status, 0, r.stdout + r.stderr);
    const man = guards.peekStardockManifest(out);
    assert.strictEqual(man.encryption.format, 'chunked');
    const { key, distributionId } = cryptoPkg.readKeyFile(keyOut);
    assert.strictEqual(distributionId, man.encryption.distributionId);
    const dest = path.join(tmp, 'site-tools');
    assert.strictEqual(guards.materializeSite(dest,
      { kind: 'zip', path: out, confirmedManifest: man, decryptionKey: key }),
    'index.html');
    assert.ok(fs.readFileSync(path.join(dest, 'index.html'), 'utf8').includes('精选应用'));
    // 反向：桌面打包，tools 校验
    const deskFile = write(path.join(tmp, 'desk-curated.stardock'), encPkg.buffer);
    const deskKey = write(path.join(tmp, 'desk-curated.key'), encPkg.encryption.keyFile);
    r = spawnSync(packTool, ['--check', deskFile, '--key', deskKey],
      { encoding: 'utf8', timeout: 60000 });
    assert.strictEqual(r.status, 0, r.stdout + r.stderr);
  });

  console.log('加密分发开关（作者自愿、默认关、文案中性）');
  await ok('开关默认关、快捷打包共用开关、.key 单独保存提示', () => {
    const html = fs.readFileSync(path.join(__dirname, '../renderer/index.html'), 'utf8');
    const app = fs.readFileSync(path.join(__dirname, '../renderer/app.js'), 'utf8');
    const main = fs.readFileSync(path.join(__dirname, '../main.js'), 'utf8');
    assert.ok(html.includes('id="dp-encrypt">'), '加密开关存在');
    assert.ok(!/id="dp-encrypt"[^>]*checked/.test(html), '默认不勾选');
    assert.ok(app.includes("{ encrypt: !!(encEl && encEl.checked) }"),
      '打包分享共用开关，不写死明文');
    assert.ok(main.includes('单独保存密钥文件 .key') &&
      main.includes('与包分开发送'), '.key 单独保存提示');
    assert.ok(main.includes('密钥文件不能与包文件保存在同一路径'));
    for (const lang of ['zh', 'en']) {
      const s = shared.STRINGS[lang];
      assert.ok(!/官方|official/i.test(s.devPushEncrypt + s.devPushEncryptHint +
        s.encryptedBadge), lang + ' 文案中性');
      assert.ok(s.devPushKeySeparate.length > 0);
    }
  });

  console.log('性能相关纯逻辑');
  await ok('virtualRange 窗口计算', () => {
    const offsets = [0];
    for (let i = 0; i < 1000; i++) offsets.push(offsets[i] + 196);
    const mid = shared.virtualRange(offsets, 196 * 500, 800, 400);
    assert.ok(mid.start <= 500 && mid.end >= 505 && mid.end - mid.start < 20);
    assert.strictEqual(mid.totalHeight, 196000);
    const top = shared.virtualRange(offsets, 0, 800, 400);
    assert.strictEqual(top.start, 0);
    assert.deepStrictEqual(shared.virtualRange([0], 0, 800, 0),
      { start: 0, end: 0, totalHeight: 0 });
  });

  console.log('\n全部通过：' + passed + ' 项');
}

main().catch((err) => {
  console.error('\nFAIL:', err && err.stack || err);
  process.exit(1);
});
