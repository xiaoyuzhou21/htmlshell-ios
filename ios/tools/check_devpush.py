#!/usr/bin/env python3
"""v3.9 DevPush receiver static checks (no iOS SDK needed).

Verifies the DevPush protocol v1 contract (电脑→手机一条龙) stays
wired on iOS: Bonjour _stardock-dev._tcp + TXT, dev-push header
validation, confirm-before-body, accept/reject/done replies,
SHA-256 + 200MB cap + timeouts, hot-sync authorisation, the
stardock://import QR channel, foreground re-broadcast / background
stop, manual IP:port fallback and permission/AP-isolation guidance.
Run from the source root:
    python3 tools/check_devpush.py
"""
import plistlib
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


dev = (ROOT / 'HSDevPush.m').read_text(encoding='utf-8')
devh = (ROOT / 'HSDevPush.h').read_text(encoding='utf-8')
main = (ROOT / 'main.m').read_text(encoding='utf-8')
build = (ROOT / 'build.sh').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check(info['CFBundleShortVersionString'] == '3.18.0'
      and info['CFBundleVersion'] == '3180', 'version 3.18.0 (3180)')
check(info['CFBundleIdentifier'] == 'com.mystar.htmlshell',
      'Bundle ID unchanged (in-place upgrade keeps data)')
check('_stardock-dev._tcp' in info.get('NSBonjourServices', []),
      'NSBonjourServices includes _stardock-dev._tcp')
url_types = info.get('CFBundleURLTypes', [])
check(any('stardock' in t.get('CFBundleURLSchemes', [])
          for t in url_types),
      'CFBundleURLTypes registers the stardock scheme')
check('电脑推送接收' in info.get('NSLocalNetworkUsageDescription', ''),
      'local-network usage text mentions computer push receiving')
check('HSDevPush.m' in build and 'HSDevPush.o' in build,
      'build.sh compiles and links HSDevPush.m')

for needle, msg in [
    ('_stardock-dev._tcp.', 'Bonjour type _stardock-dev._tcp.'),
    ('@"platform": HSDevPushTXTData(@"ios")', 'TXT platform=ios'),
    ('@"app": HSDevPushTXTData(@"StarDock")', 'TXT app=StarDock'),
    ('@"v": HSDevPushTXTData(@"1")', 'TXT v=1'),
    ('@"name": HSDevPushTXTData(self.deviceName)', 'TXT name=<device>'),
    ('addr.sin_port = 0', 'system-assigned TCP port'),
    ('"dev-push"', 'dev-push header type checked'),
    ('200LL * 1024 * 1024', '200MB size cap'),
    ('too_large', 'reject reason too_large'),
    ('unsupported_type', 'reject reason unsupported_type'),
    ('@"reason": @"busy"', 'one transfer at a time (busy reject)'),
    ('not_lan', 'non-LAN peers rejected'),
    ('HSDevPushIsPrivateIPv4', 'private-LAN peer check'),
    ('lastPathComponent', 'fileName basename only (no traversal)'),
    ('kDevPushConfirmTimeout = 60', '60s confirm timeout'),
    ('kDevPushHeaderTimeout = 15', '15s header timeout'),
    ('kDevPushBodyIdleTimeout = 30', '30s body stall timeout'),
    ('256 * 1024', '256KB header cap'),
    ('CC_SHA256_Init', 'SHA-256 streaming verify'),
    ('sha256_mismatch', 'done error sha256_mismatch'),
    ('@"type": @"accept"', 'accept reply'),
    ('@"type": @"reject"', 'reject reply'),
    ('@"type": @"done"', 'done reply'),
    ('user_rejected', 'reject reason user_rejected'),
    ('pairAuthTokenHashForHeader', 'pair-auth-v2 authorisation gate'),
    ('auth-challenge', 'pair-auth-v2 challenge reply'),
    ('auth-proof', 'pair-auth-v2 proof reply'),
    ('HSDevPushPairAuthProof', 'pair-auth-v2 HMAC proof'),
    ('pairing_required', 'expired grant fails hot closed'),
    ('pairTokenExpiresAt', 'token expiry issued in done'),
    ('devpush.authorized', 'authorised pairs persisted'),
    ('revokeAuthorizedAtIndex', 'authorisation revocable'),
    ('refreshBroadcast', 'foreground re-broadcast'),
    ('stopForBackground', 'background stop + cancel'),
    ('manualAddress', 'manual IP:port fallback'),
    ('getifaddrs', 'local IP discovery'),
    ('AP 隔离', 'AP-isolation guidance'),
    ('本地网络', 'local-network permission guidance'),
    ('明文传输', 'plaintext-on-LAN warning'),
    ('isLANHost', 'QR download LAN-host check'),
    ('HSDevPushStateChangedNotification', 'state change notification'),
]:
    check(needle in dev or needle in devh, f'HSDevPush: {msg}')

# Confirm-before-body is structural: the accept reply is sent only
# after the decision wait, and the body reader runs after accept.
check(dev.index('dispatch_semaphore_wait(\n            conn.decisionSemaphore')
      < dev.index('@"type": @"accept"')
      < dev.index('[self receiveBody:conn'),
      'confirm decision precedes accept precedes body receive')
check('permissions within approved set' in dev,
      'auto-sync blocked when permissions grow')
# Pairing token (round-2 R2-P1-1): issued in done reply, hash-only
# storage, required for auto-accept, stripped before shell.
for needle, msg in [
    ('HSDevPushNewPairToken', 'pairing token generated (256-bit)'),
    ('done[@"pairToken"] = issuedToken',
     'pairing token issued in done reply'),
    ('@"tokenHash": HSDevPushSHA256Hex(token)',
     'only token hash persisted'),
    ('pairAuthClientNonce', 'pair-auth nonce parsed + stripped'),
    ('removeObjectForKey:@"pairToken"',
     'token stripped before shell/UI/logs'),
    ('arc4random_buf', 'token from CSPRNG'),
]:
    check(needle in dev, f'HSDevPush: {msg}')
check('pair-auth-v2' in devh, 'pair-auth-v2 documented in HSDevPush.h')

# Resume （断点续传）: header resume/offset hint, authoritative
# accept offset, partial cache keyed by sha256 (24h, bounded),
# held-prefix hashing, keep-on-interrupt / discard-on-mismatch.
for needle, msg in [
    ('@"resume": HSDevPushTXTData(@"1")', 'TXT resume=1'),
    ('HSDevPushBoolValue(raw[@"resume"])', 'header resume flag'),
    ('@"bad_offset"', 'malformed offset hint rejected'),
    ('partialPathForSHA256', 'partial keyed by sha256'),
    ('devpush-partial-%@', 'partial file naming'),
    ('kDevPushPartialTTL = 24 * 60 * 60', 'partial kept 24h'),
    ('kDevPushPartialMaxFiles = 8', 'partial count bounded'),
    ('validPartialLengthAtPath', 'authoritative held length'),
    ('@"offset": @(offset)', 'accept carries resume offset'),
    ('seekToEndOfFile', 'append from held offset'),
    ('received = offset', 'body resumes at offset'),
    ('@"resumedFrom"', 'done reports resumedFrom'),
    ('断点续传', 'interrupt message mentions resume'),
]:
    check(needle in dev, f'DevPush resume: {msg}')
check('断点续传' in devh, 'resume documented in HSDevPush.h')
check(dev.index('dispatch_semaphore_wait(\n            conn.decisionSemaphore')
      < dev.index('@"offset": @(offset)')
      < dev.index('[self receiveBody:conn'),
      'confirm precedes accept-with-offset precedes body')

for needle, msg in [
    ('setupDevPush', 'receiver wired at launch'),
    ('startIfEnabled', 'foreground service start'),
    ('refreshBroadcast', 'foreground restore re-broadcast'),
    ('stopForBackground', 'background stop'),
    ('devPushConfirmRequest', 'push confirmation dialog'),
    ('manifestPermissions', 'manifest permissions shown in confirm'),
    ('接收，今后自动同步', 'remember-auto-sync choice'),
    ('devProjectId', 'same projectId overwrites same profile'),
    ('skipPackageConfirmation', 'no double package confirmation'),
    ('handleDevPushImportURL', 'stardock://import QR handler'),
    ('downloadDevPushURL', 'QR download with caps'),
    ('HSDevPushMaxBytes', 'QR 200MB cap shared'),
    ('isLANHost:downloadURL.host', 'QR host must be LAN'),
    ('presentDevPush', 'receiver panel presentation'),
    ('devPushEnabledChanged', 'settings receiver switch'),
    ('devPushAutoSyncChanged', 'settings auto-sync switch'),
    ('refreshDevPushStatus', 'settings status + manual address'),
    ('HSDevPushViewController', 'settings pushes receiver panel'),
    ('@"stardock"', 'AppDelegate routes stardock scheme'),
]:
    check(needle in main, f'main.m: {msg}')

print('\nALL DEVPUSH CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
