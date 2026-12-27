// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/* permissions-test.js — 未声明权限默认模型（桌面，与移动端统一）：
 * 普通 ZIP/裸 HTML/粘贴无 manifest 时只有 network+storage 基线，
 * 敏感能力默认拒绝；旧配置（无 permissions 字段）同样收紧；
 * Electron session 权限名映射；sanitizeProfiles 权限集净化；
 * main.js 导入确认/运行时闸门静态接线检查。 */
const fs = require('fs');
const path = require('path');
const guards = require('../guards.js');

let passed = 0, failed = 0;
function ok(cond, name) {
  if (cond) { passed++; } else { failed++; console.error('FAIL:', name); }
}

const SENSITIVE = ['lan', 'camera', 'microphone', 'location',
  'clipboard', 'downloads', 'notifications', 'sensors', 'bluetooth',
  'nfc', 'secureStore', 'backgroundSync', 'files', 'photos'];

/* ---- 默认集 ---- */
ok(JSON.stringify(guards.UNDECLARED_DEFAULT_PERMISSIONS) ===
  JSON.stringify(['network', 'storage']), 'undeclared defaults = network+storage');
ok(JSON.stringify(guards.SENSITIVE_PERMISSIONS.slice().sort()) ===
  JSON.stringify(SENSITIVE.slice().sort()), 'sensitive set = non-baseline');

/* ---- effectivePermissions / profileAllowsPermission ---- */
for (const corrupt of [null, undefined, {}, { permissions: null },
    { permissions: 'network' }, { declared: 'network' }]) {
  ok(!guards.profileAllowsPermission(corrupt, 'network'),
    'missing/corrupt permission record denies network (no silent baseline)');
  ok(!guards.profileAllowsPermission(corrupt, 'storage'),
    'missing/corrupt permission record denies storage (no silent baseline)');
  for (const perm of SENSITIVE) {
    ok(!guards.profileAllowsPermission(corrupt, perm),
      'missing/corrupt permission record denies ' + perm);
  }
}
for (const undeclared of [{ undeclared: true },
    { undeclared: true, permissions: ['network', 'storage'] }]) {
  ok(guards.profileAllowsPermission(undeclared, 'network'),
    'explicit undeclared network allowed');
  ok(guards.profileAllowsPermission(undeclared, 'storage'),
    'explicit undeclared storage allowed');
  for (const perm of SENSITIVE) {
    ok(!guards.profileAllowsPermission(undeclared, perm),
      'explicit undeclared denies ' + perm);
  }
}
const declared = { permissions: ['lan', 'clipboard'], undeclared: false };
ok(guards.profileAllowsPermission(declared, 'lan'), 'declared lan allowed');
ok(guards.profileAllowsPermission(declared, 'clipboard'), 'declared clipboard allowed');
ok(!guards.profileAllowsPermission(declared, 'network'),
  'declared set without network denies network (no baseline bonus)');
ok(!guards.profileAllowsPermission(declared, 'camera'), 'undeclared-in-package camera denied');
ok(!guards.profileAllowsPermission({ permissions: [] }, 'network'),
  'empty declared set denies everything');
ok(!guards.profileAllowsPermission(declared, 'bogus'), 'unknown permission denied');

/* ---- Electron 权限名映射 ---- */
const plain = { id: 'plain1', undeclared: true, permissions: ['network', 'storage'] };
const ownUrl = 'sdock://p-plain1/index.html';
ok(!guards.electronPermissionAllowed(plain, 'media', { mediaTypes: ['video'] }),
  'plain camera denied');
ok(!guards.electronPermissionAllowed(plain, 'media', { mediaTypes: ['audio'] }),
  'plain microphone denied');
ok(!guards.electronPermissionAllowed(plain, 'geolocation'), 'plain geolocation denied');
ok(!guards.electronPermissionAllowed(plain, 'notifications'), 'plain notifications denied');
ok(!guards.electronPermissionAllowed(plain, 'clipboard-read'), 'plain clipboard-read denied');
ok(!guards.electronPermissionAllowed(plain, 'clipboard-sanitized-write'),
  'plain clipboard-write denied');
ok(!guards.electronPermissionAllowed(plain, 'display-capture'),
  'unmapped sensitive permission denied by default');
ok(guards.electronPermissionAllowed(plain, 'fullscreen', { requestingUrl: ownUrl }), 'fullscreen baseline allowed for own origin');
const full = { id: 'full1', permissions: guards.KNOWN_PERMISSIONS.slice() };
ok(guards.electronPermissionAllowed(full, 'media',
  { mediaTypes: ['video', 'audio'], requestingUrl: 'sdock://p-full1/index.html' }),
  'declared camera+mic allowed');
ok(!guards.electronPermissionAllowed(
  { permissions: ['camera'] }, 'media', { mediaTypes: ['video', 'audio'] }),
  'camera-only declaration denies camera+mic request');
ok(guards.electronPermissionAllowed(full, 'clipboard-read',
  { requestingUrl: 'sdock://p-full1/index.html' }),
  'declared clipboard-read allowed');

/* ---- sanitizeProfiles 权限集净化 ---- */
const clean = guards.sanitizeProfiles([
  { id: 'a1', name: 'plain', entry: 'index.html', source: 'zip' },
  { id: 'b2', name: 'pkg', entry: 'index.html', source: 'zip',
    permissions: ['lan', 'bogus', 'lan', 42], undeclared: false },
  { id: 'c3', name: 'undeclared', entry: 'index.html', source: 'html',
    permissions: ['network', 'storage'], undeclared: true },
]);
ok(clean.profiles.length === 3, 'sanitize keeps all three profiles');
ok(clean.profiles[0].permissions === null && clean.profiles[0].undeclared === false,
  'missing permission record sanitizes to zero permissions, not undeclared');
ok(JSON.stringify(clean.profiles[1].permissions) === JSON.stringify(['lan']),
  'declared set filtered to known permissions');
ok(clean.profiles[1].undeclared === false, 'declared profile not marked undeclared');
ok(clean.profiles[2].undeclared === true, 'undeclared flag preserved');

/* ---- main.js / renderer 接线（静态） ---- */
const main = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
const renderer = fs.readFileSync(
  path.join(__dirname, '..', 'renderer', 'app.js'), 'utf8');
for (const [needle, name] of [
  ['confirmUndeclaredImport', 'undeclared import confirmation exists'],
  ['这不是完整沙箱', 'confirmation states not a complete sandbox'],
  ['setPermissionRequestHandler', 'session permission request gate installed'],
  ['setPermissionCheckHandler', 'session permission check gate installed'],
  ["'will-download'", 'download gate installed'],
  ['onBeforeRequest', 'network gate installed'],
  ['UNDECLARED_DEFAULT_PERMISSIONS.slice()', 'default set persisted on import'],
  ["profileAllowsPermission(findProfile(profileId), 'lan')", 'LAN send gated'],
  ["ensureTierApproval(profile, 'clipboard', stillValid)", 'share-to-clipboard gated'],
  ["handlers['permissions:revoke']", 'one-tap revoke handler'],
  ["handlers['permissions:global-revoke-sensitive']", 'global revoke handler'],
  ['diffPermissions', 'update permission diff'],
  ['networkAllowed', 'per-host network gate'],
  ['logAccess', 'access log wired'],
]) {
  ok(main.includes(needle), 'main.js: ' + name);
}
ok(!main.includes('无 manifest 的普通\n * ZIP/文件夹返回 null 照常导入'),
  'main.js: stale no-confirmation comment removed');
ok(renderer.includes('profileAllowsLan'), 'renderer: LAN broadcast gated by profile');
ok(renderer.includes('openPermissions'), 'renderer: permission panel');
ok(renderer.includes('profileId: pane.profileId'),
  'renderer: profileId forwarded for LAN/capability gates');

console.log('permissions-test: ' + passed + ' passed, ' + failed + ' failed');
process.exit(failed ? 1 : 0);
