#!/usr/bin/env node
// 联邦签名分级自测：三端 catalog.html 的 OFFICIAL_PUBLIC_KEY 一致、
// 验签分级逻辑（强制拦截/警告放行）在临时密钥下行为正确。
// 临时密钥仅测试用，不是官方密钥；官方私钥由作者保管，绝不入仓。
'use strict';
const fs = require('fs');
const path = require('path');
const {generateKeyPairSync, sign} = require('crypto');

const root = path.join(__dirname, '..', '..');
const files = ['ios/www/catalog.html', 'android/app/src/main/assets/catalog.html',
               'desktop/renderer/catalog.html'];
const htmls = files.map(f => fs.readFileSync(path.join(root, f), 'utf8'));
let failures = 0;
const check = (name, ok) => { console.log((ok ? '✓ ' : '✗ ') + name); if (!ok) failures++; };

// 三端信任锚一致 + 分级标记齐全
const anchors = htmls.map(h => (h.match(/const OFFICIAL_PUBLIC_KEY='([^']*)'/) || [])[1]);
check('三端 OFFICIAL_PUBLIC_KEY 一致', anchors.every(a => a === anchors[0]));
for (const marker of ['officialSigStatus', 'officialBlocked', 'unsigned-enforced',
                      'unsigned-transition', 'verified-unpinned', '_officialBlocked',
                      '安全标记校验失败，未采信']) {
  check('三端含分级标记 ' + marker, htmls.every(h => h.includes(marker)));
}

// 抽取纯逻辑段（canonical/verifySignature/officialSigStatus）实跑
const seg = htmls[0].slice(htmls[0].indexOf('function canonical'),
                           htmls[0].indexOf('function markFor'));
function buildLogic(anchor) {
  const factory = new Function(
    "const OFFICIAL_PUBLIC_KEY='" + anchor + "';\n" + seg +
    '\nreturn {canonical, verifySignature, officialSigStatus, officialBlocked};');
  return factory();
}
function signedDoc(privateKey, publicKey) {
  const doc = {formatVersion: 1, name: '测试目录', apps: []};
  const logic = buildLogic('');
  const value = sign(null, Buffer.from(logic.canonical(doc), 'utf8'), privateKey)
    .toString('base64');
  doc.signature = {alg: 'Ed25519',
    publicKey: publicKey.export({type: 'spki', format: 'der'}).toString('base64'),
    value, signedAt: '2026-12-26T00:00:00Z'};
  return doc;
}

(async () => {
  const {privateKey, publicKey} = generateKeyPairSync('ed25519');
  const pub = publicKey.export({type: 'spki', format: 'der'}).toString('base64');
  const other = generateKeyPairSync('ed25519');
  const otherPub = other.publicKey.export({type: 'spki', format: 'der'}).toString('base64');
  const doc = signedDoc(privateKey, publicKey);
  const tampered = JSON.parse(JSON.stringify(doc));
  tampered.name = '篡改后的目录';
  const unsigned = {formatVersion: 1, name: '未签名目录', apps: []};

  const pinned = buildLogic(pub);
  check('钉扎公钥+签名有效 → verified 不拦截',
    await pinned.officialSigStatus(doc) === 'verified' &&
    !pinned.officialBlocked('verified'));
  check('钉扎公钥+内容篡改 → invalid 拦截',
    await pinned.officialSigStatus(tampered) === 'invalid' &&
    pinned.officialBlocked('invalid'));
  check('钉扎公钥+未签名 → unsigned-enforced 拦截（防降级）',
    await pinned.officialSigStatus(unsigned) === 'unsigned-enforced' &&
    pinned.officialBlocked('unsigned-enforced'));
  const wrongPin = buildLogic(otherPub);
  check('公钥不一致 → mismatch 拦截',
    await wrongPin.officialSigStatus(doc) === 'mismatch' &&
    wrongPin.officialBlocked('mismatch'));

  const transition = buildLogic('');
  check('过渡期未签名 → unsigned-transition 警告放行',
    await transition.officialSigStatus(unsigned) === 'unsigned-transition' &&
    !transition.officialBlocked('unsigned-transition'));
  check('过渡期签名有效 → verified-unpinned 警告放行',
    await transition.officialSigStatus(doc) === 'verified-unpinned' &&
    !transition.officialBlocked('verified-unpinned'));
  check('过渡期签名篡改 → invalid 仍拦截',
    await transition.officialSigStatus(tampered) === 'invalid');

  console.log(failures ? `失败 ${failures} 项` : '全部通过');
  process.exit(failures ? 1 : 0);
})();
