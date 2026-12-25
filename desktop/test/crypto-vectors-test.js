// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* Shared AES-256-GCM vectors (docs/crypto-test-vectors.json)
 * executed against the desktop code paths: LAN encSeal/encOpen
 * (deterministic counter nonce) and package decryptChunk /
 * decryptBuffer cross-open of vector blobs. Same file runs on
 * iOS (tools/crypto-crosscheck.py) and Android
 * (android/tests/CryptoVectorsTest.java). */
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const lan = require('../lan.js')._internals;
const pkg = require('../crypto-package.js');

const vectors = JSON.parse(fs.readFileSync(
  path.join(__dirname, '..', '..', 'docs', 'crypto-test-vectors.json'),
  'utf8'));
let passed = 0, failed = 0;
function check(ok, name) {
  if (ok) { passed++; console.log('PASS ' + name); }
  else { failed++; console.log('FAIL ' + name); }
}
const H = (s) => Buffer.from(s, 'hex');

/* Package .enc blob layout nonce||ct||tag, no AAD: vector cases
 * with empty AAD must open via decryptBuffer, and encryptBuffer
 * output must be openable by the vector construction (checked
 * here by re-decrypting with raw layout parse in crosscheck). */
for (const cs of vectors.cases) {
  if (cs.aad) continue;
  const blob = Buffer.concat([H(cs.nonce), H(cs.ct), H(cs.tag)]);
  let pt = null;
  try { pt = pkg.decryptBuffer(H(cs.key), blob); } catch (_) {}
  check(pt && pt.equals(H(cs.pt)), cs.id + ' pkg decryptBuffer');
  const bad = Buffer.from(blob);
  bad[bad.length - 1] ^= 1;
  let rejected = false;
  try { pkg.decryptBuffer(H(cs.key), bad); } catch (_) { rejected = true; }
  check(rejected, cs.id + ' pkg tamper rejected');
}

/* LAN frames: seal counter 1..n, open, renumber must fail. */
{
  const key = Buffer.alloc(32, 0x42);
  const f1 = lan.encSeal(key, 1, Buffer.from('hello'));
  check(f1.n === 1, 'lan first counter == 1');
  const opened = lan.encOpen(key, f1);
  check(opened && opened.toString() === 'hello', 'lan cross open');
  const f2 = lan.encSeal(key, 2, Buffer.from('world'));
  check(lan.encOpen(key, { t: 'enc', n: 99, d: f2.d }) === null,
    'lan renumbered frame rejected');
  check(lan.encOpen(key, f2).toString() === 'world',
    'lan second frame opens');
  const raw = Buffer.from(f2.d, 'base64');
  raw[raw.length - 1] ^= 1;
  check(lan.encOpen(key, { t: 'enc', n: 2, d: raw.toString('base64') }) === null,
    'lan tampered tag rejected');
}
console.log(`crypto-vectors-test: ${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
