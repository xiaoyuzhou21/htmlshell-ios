#!/usr/bin/env python3
"""LAN multiplayer checks (no iOS SDK needed).

Static checks pin the protocol-v1 standard parameters, the
R-01…R-09 dialect-convergence contract (welcome shape, hello
validation, pairing-code rate limit, async write queue with 4MB
backpressure, heartbeat, message limits, reconnect/resume, manual
IP fallback) and the LAN v2 layer (caps enc/replay-log/chunk,
P256-AES256GCM hello/enc-hello, QR-secret auth labelling,
encryption-only host switch, host seq ring log + resume replay +
need_snapshot, chunk splitting/reassembly, enc-ack). The pure-C
crypto core is extracted from HSLAN.m, shimmed onto OpenSSL and
executed against RFC 5869 / NIST GCM known-answer vectors plus
the stardock-lan-v2 key-derivation and frame vectors. The JS
bridge injected by main.m is additionally
extracted and executed under Node (when available) to verify the
window.StarDockLAN contract from test-vectors.json `jsapi` group:
state() shape, peers() shape, onMessage payload + unsubscribe,
detail.kind events, send/broadcast boolean + error events.
Run from the source root:
    python3 tools/check_lan.py
"""
import plistlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


lan = (ROOT / 'HSLAN.m').read_text(encoding='utf-8')
header = (ROOT / 'HSLAN.h').read_text(encoding='utf-8')
main = (ROOT / 'main.m').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check(info['CFBundleShortVersionString'] == '3.19.0'
      and info['CFBundleVersion'] == '3190', 'version 3.19.0 (3190)')
check(info['CFBundleIdentifier'] == 'com.mystar.htmlshell',
      'Bundle ID unchanged (in-place upgrade keeps data)')
check('_stardock._tcp' in info.get('NSBonjourServices', []),
      'NSBonjourServices includes _stardock._tcp')
check('局域网联机' in info.get('NSLocalNetworkUsageDescription', ''),
      'local-network usage text mentions LAN multiplayer')

for needle, msg in [
    ('_stardock._tcp.', 'Bonjour type _stardock._tcp.'),
    ('StarDock-%@', 'instance name StarDock-<shortid>'),
    ('@"v": HSLANTXTData(@"1")', 'TXT v=1'),
    ('@"room":', 'TXT room'),
    ('@"host":', 'TXT host'),
    ('256 * 1024', '256KB per-line cap [framing.exactly-256kb-passes]'),
    ('arc4random_uniform(10000)', '4-digit pairing code'),
    ('@"hello"', 'hello packet'),
    ('@"welcome"', 'welcome packet'),
    ('@"reject"', 'reject packet'),
    ('bad_code', 'reject reason bad_code [handshake.bad-code]'),
    ('@"peers"', 'peers packet'),
    ('@"ping"', 'ping packet [relay.ping-pong]'),
    ('@"pong"', 'pong packet [relay.ping-pong]'),
    ('@"bye"', 'bye packet [relay.bye-updates-peers]'),
    ('@"from"', 'relay stamps from [relay.forged-from-overwritten]'),
    ('@"fromName"', 'relay stamps fromName'),
    ('searchForServicesOfType', 'Bonjour browsing'),
    ('resolveWithTimeout', 'service resolve before join'),
    ('HSLANStateChangedNotification', 'state change notification'),
    # Standard parameter table (R-03/R-09).
    ('kLANHelloTimeout = 5.0',
     'hello 5s absolute deadline [handshake.hello-timeout-absolute]'),
    ('kLANPingInterval = 10.0', 'ping every 10s'),
    ('kLANDeadAfter = 30.0', 'dead after 30s silence'),
    ('kLANMaxRoomMembers = 16',
     'room cap 16 including host [handshake.room-full]'),
    ('kLANMaxNameLength = 32',
     'names truncated to 32 [handshake.name-sanitized]'),
    ('kLANMsgRatePerSecond = 300.0',
     '300 msg/s per connection [relay.msg-rate-limit]'),
    ('kLANBadJSONLimit = 10',
     '10 consecutive bad-JSON lines disconnect [relay.bad-json-counted]'),
    ('kLANOversizeLimit = 3',
     '3 consecutive oversize lines disconnect [framing.one-byte-over]'),
    ('kLANMaxUnboundedLine = 512 * 1024',
     'unbounded line cut at 512KB [framing.unbounded-no-newline]'),
    # Pairing-code rate limit (R-02 / P0-3).
    ('kLANCodeMaxFailures = 5', 'code failures capped at 5'),
    ('kLANCodeCooldown = 30.0',
     'code cooldown 30s [handshake.code-rate-limit]'),
    ('HSLANConstantTimeEqual', 'constant-time code/token compare'),
    ('@"rate_limited"', 'rate_limited reject reason'),
    ('codeCooldownActiveForIP', 'per-source-IP cooldown tracking'),
    # Async write queue + backpressure (R-02 / P0-4).
    ('dispatch_queue_create(\n            "com.mystar.stardock.lan.write", '
     'DISPATCH_QUEUE_SERIAL)',
     'per-connection serial write queue exists'),
    ('kLANMaxWriteBacklog = 4 * 1024 * 1024',
     'write backlog cap 4MB [relay.slow-client-backpressure]'),
    ('enqueueDictionary', 'writes enqueue asynchronously'),
    ('closeAfterFlush', 'reject/bye flush before close'),
    # Heartbeat ts echo.
    ('@"ts": ts', 'ping carries ts'),
    ('pong[@"ts"] = packet[@"ts"]', 'pong echoes ts'),
    # Hello validation (R-03).
    ('[pid isEqualToString:self.selfID]',
     'hello.id == host id rejected [handshake.id-equals-host-rejected]'),
    ('rawID.length > 64', 'hello.id over 64 rejected'),
    ('@"bad_hello"', 'bad_hello reject reason'),
    ('@"bad_version"', 'bad_version reject reason [handshake.bad-version]'),
    ('@"room_full"', 'room_full reject reason'),
    # Reconnect / resume (R-05) and sync hook (R-06).
    ('@"resumeToken"', 'welcome carries resumeToken'),
    ('kLANSeatRetention = 90.0', 'resume seat retained 90s'),
    ('@"away": @YES', 'away seats marked in peers'),
    ('kLANReconnectWindow = 120.0', 'reconnect window 120s'),
    ('delays[] = {1, 2, 4, 8, 15}', 'reconnect backoff 1/2/4/8/15s'),
    ('kLANMaxQueuedSends = 100', 'reconnect send queue bounded at 100'),
    ('@"kind": @"sync"', 'sync hook event on member join'),
    ('@"peerJoined"', 'sync event carries peerJoined'),
    ('@"reason": @"host_left"', 'host bye carries reason'),
    ('@"reason": @"user_left"', 'peer bye carries reason'),
    # Manual IP fallback + local address (R-04).
    ('joinRoomAtHost:', 'manual IP join API'),
    ('HSLANIsPrivateIPv4', 'manual join restricted to LAN addresses'),
    ('localAddress', 'local address exposed for manual joins'),
    ('manualAddressField', 'panel manual IP:port input'),
    ('getifaddrs', 'local IP enumeration'),
]:
    check(needle in lan, f'HSLAN.m: {msg}')

check('sendDictionary' not in lan and 'Writes happen on main' not in lan,
      'HSLAN.m: no synchronous main-queue socket writes remain')

# Welcome must carry v/id/room/peers with host flags (P0-1 vector).
welcome = re.search(
    r'welcomePacketForConn:.*?\n\}', lan, re.S)
check(bool(welcome)
      and '@"t": @"welcome"' in welcome.group(0)
      and '@"v": @1' in welcome.group(0)
      and '@"id": self.selfID' in welcome.group(0)
      and '@"room":' in welcome.group(0)
      and '@"peers": peers' in welcome.group(0)
      and '@"resumeToken":' in welcome.group(0),
      'HSLAN.m: welcome carries v=1/id/room/peers/resumeToken '
      '[handshake.welcome-must-carry-v]')
check('@"host": @YES' in lan and '@"host": @NO' in lan,
      'HSLAN.m: peers entries carry host flag [jsapi.peers-shape]')

# Canonical stateDictionary shape + legacy compatibility fields.
state_dict = re.search(r'- \(NSDictionary \*\)stateDictionary \{.*?\n\}',
                       lan, re.S)
check(bool(state_dict) and all(
    key in state_dict.group(0) for key in (
        '@"connected":', '@"role":', '@"room":', '@"selfId":',
        '@"peerCount":', '@"reconnecting":',
        '@"state":', '@"isHost":', '@"peers":')),
    'HSLAN.m: stateDictionary canonical shape + legacy fields '
    '[jsapi.state-shape]')
check('@"host"' in lan and '@"peer"' in lan and '@"none"' in lan,
      "HSLAN.m: role is host/peer/none")

for needle, msg in [
    ('window.StarDockLAN', 'JS bridge object injected'),
    ('available:true', 'StarDockLAN.available'),
    ('onMessage:function', 'StarDockLAN.onMessage'),
    ('peers:function', 'StarDockLAN.peers()'),
    ('state:function', 'StarDockLAN.state()'),
    ('broadcast:function', 'StarDockLAN.broadcast()'),
    ("CustomEvent('stardock-lan'", 'stardock-lan CustomEvent'),
    ("action:'lanSend'", 'lanSend via shellBridge'),
    ('"lanSend"', 'native lanSend handler'),
    ('"lanStateRequest"', 'native lanStateRequest handler'),
    ('presentLAN', 'LAN panel presentation'),
    ('lanPill', 'native LAN status pill'),
    ('HSLANViewController', 'settings entry pushes LAN panel'),
    ('pushLANEventToPage', 'native error/sync events pushed to page'),
    ('onEvent', 'manager onEvent wired in main.m'),
]:
    check(needle in main, f'main.m: {msg}')

for needle, msg in [
    ('joinRoomAtHost:', 'header declares manual join'),
    ('localAddress', 'header declares localAddress'),
    ('onEvent', 'header declares onEvent'),
    ('reconnecting', 'header declares reconnecting'),
]:
    check(needle in header, f'HSLAN.h: {msg}')


# --- LAN v2: caps / enc / replay-log / chunk -------------------
for needle, msg in [
    ('@"enc", @"replay-log", @"chunk"',
     'caps add enc/replay-log/chunk'),
    ('@"caps": HSLANCaps()', 'hello carries caps'),
    ('hello[@"enc"] = encBlock', 'hello carries enc block'),
    ('P256-AES256GCM', 'enc suite P256-AES256GCM'),
    ('prepareClientHandshakeWithSecret', 'client ephemeral handshake'),
    ('completeClientHandshakeWithEncBlock',
     'enc-hello completes handshake in reader'),
    ('@"t": @"enc-hello"', 'host answers enc-hello'),
    ('installEncryptionSendKey', 'session keys installed per conn'),
    ('stardock-lan-v2/c2h', 'HKDF info c2h'),
    ('stardock-lan-v2/h2c', 'HKDF info h2c'),
    ('kLANEncAAD = @"stardock-lan-v2"', 'GCM AAD stardock-lan-v2'),
    ('hslan_p256_point_valid', 'peer point on-curve check'),
    ('SecKeyCreateRandomKey', 'SecKey P-256 ephemeral'),
    ('kSecKeyAlgorithmECDHKeyExchangeStandard', 'SecKey ECDH'),
    ('@"t": @"enc"', 'enc frame type'),
    ('decryptEncPacket', 'enc frame opening with counter check'),
    ('enc_failed', 'tamper/replay/downgrade drops link'),
    ('markPlaintext', 'legacy plaintext labelled'),
    ('encryptionOnly', 'host encryption-only switch'),
    ('@"enc_required"', 'enc_required reject reason'),
    ('@"bad_enc"', 'bad_enc reject reason'),
    ('lan.encryptionOnly', 'encryption-only persisted'),
    ('HSLANRandomData(16)', '128-bit QR secret generated'),
    ('&s=%@', 'join URL carries s= secret'),
    ('HSLANDataFromBase64URL', 'QR secret base64url parsing'),
    ('secret.length != 16', 'malformed s= invalidates link'),
    ('@"qr"', 'auth qr (verified)'),
    ('加密未验证', 'UI labels code auth unverified'),
    ('明文连接', 'UI labels plaintext legacy'),
    ('encAuth', 'stateDictionary encAuth'),
    ('kLANReplayLogMaxEntries = 500', 'replay log 500 entries'),
    ('kLANReplayLogMaxBytes = 2 * 1024 * 1024', 'replay log 2MB'),
    ('stampSeqAndLogRelay', 'host seq stamp + ring log'),
    ('hello[@"lastSeq"]', 'resume hello carries lastSeq'),
    ('@"need_snapshot"', 'need_snapshot beyond log'),
    ('replay[@"replay"] = @YES', 'replayed frames marked'),
    ('seq <= _lastSeq', 'client seq dedupe'),
    ('detail[@"seq"]', 'JS onMessage carries seq'),
    ('@"t": @"chunk"', 'chunk frame type'),
    ('reassembleChunkPacket', 'chunk reassembly'),
    ('kLANChunkSliceBytes = 96 * 1024', 'chunk slice 96KB'),
    ('kLANMaxChunkedPacket = 8 * 1024 * 1024', 'chunked cap 8MB'),
    ('kLANMaxChunksPerPacket = 128', 'chunk total cap 128'),
    ('@"t": @"enc-ack"', 'enc-ack key proof after welcome'),
    ('joinHost:params[@"host"]', 'scan join passes secret'),
]:
    check(needle in lan or needle in main or needle in header,
          f'LAN v2: {msg}')
check('secret:(NSData *)secret' in header,
      'HSLAN.h: joinHost secret variant declared')
check('encryptionOnly' in header and 'encAuth' in header,
      'HSLAN.h: encryptionOnly + encAuth declared')
check('params[@"secret"]' in main,
      'main.m: deep link passes QR secret to join')
check('⚠明文' in main, 'main.m: pill labels plaintext sessions')

# --- Sec2 LAN admission hardening ------------------------------
# approve rate-limit / trusted impersonation / QR proof /
# resume hijack / block bypass / replay history / role
# self-select / bounded spectator delay. Structural checks pin
# the ordering that makes each fix real (gate before admission,
# proof before authed, replay only on a resumed seat).
def _slice(start, end):
    i = lan.find(start)
    j = lan.find(end, i + 1) if i >= 0 else -1
    return lan[i:j] if 0 <= i < j else ''


hello_gate = _slice(
    '- (void)handleHostPacket:(NSDictionary *)packet\n'
    '              fromClient:(HSLANConnection *)conn\n'
    '                    type:(NSString *)type {',
    '- (void)deliverMessage:')
admit = _slice('- (void)admitPendingClient:(HSLANConnection *)conn\n'
               '               proofPacket:(NSDictionary *)proofPacket {',
               '- (void)handleHostPacket:(NSDictionary *)packet')
assigned = _slice('static NSString *HSLANAssignedRole',
                  'static NSString *HSLANDeviceFingerprint')
for needle, msg in [
    # Device identity: signed, Keychain-held, session-bound.
    ('devicePub', 'hello carries devicePub'),
    ('@"device-proof"', 'device-proof cap advertised'),
    ('deviceProof', 'enc-ack carries deviceProof'),
    ('HSLANVerifyDeviceProof', 'host verifies deviceProof'),
    ('HSLANSignDeviceProof', 'client signs deviceProof'),
    ('conn.proofRequired', 'welcome withheld for device-proof'),
    ('registerTrustAfterProof', 'trust registration deferred to proof'),
    ('SecKeyVerifySignature', 'ECDSA verify for device identity'),
    ('kSecKeyAlgorithmECDSASignatureMessageX962SHA256',
     'device identity P-256 ECDSA-SHA256'),
    ('kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly',
     'device private key this-device-only in Keychain'),
    ('stardock-lan-device-proof/v1|', 'device-proof transcript domain'),
    ('conn.proofRequired &&\n                    [self.trustedSet',
     'trusted auto-join requires proof-bound identity'),
    ('conn.registerTrustAfterProof =',
     'trust persists only after deviceProof verifies'),
    # Approve cannot bypass the pairing-code limiter.
    ('kLANMaxPendingApprovals = 8', 'pending approvals capped'),
    ('denyJoinRequest:requestId recordFailure:YES',
     'denied approvals count toward limiter'),
    ('approval_timeout', 'approval timeout reason kept'),
    # Proof before admission.
    ('kLANProofTimeout = 10.0', 'proof window bounded 10s'),
    ('conn.proofPending = YES', 'enc join starts proof-pending'),
    ('admitPendingClient:conn', 'first sealed frame admits'),
    ('kLANMaxProofPendingPerIP = 4', 'proof-pending per-IP cap'),
    # Resume binding + rotation, block on every path.
    ('identityMatch', 'resume bound to seat device identity'),
    ('seat[@"token"] = pending[@"reservedToken"]',
     'resume token rotates on admission'),
    ('@"id_in_use"', 'live/away seat claim refused id_in_use'),
    # Role assignment + bounded spectator delay.
    ('HSLANAssignedRole', 'host assigns role'),
    ('kLANMaxSpectatorDelay = 30.0', 'spectator delay clamped'),
    ('kLANDelayedMaxBytesPerConn = 4 * 1024 * 1024',
     'spectator queue per-conn byte cap'),
    ('kLANDelayedMaxBytesTotal = 16 * 1024 * 1024',
     'spectator queue global byte cap'),
    ('spectator_lag', 'spectator overflow signals lag'),
    ('enqueueMsg:relay toClient:', 'relay/host msgs use delay path'),
]:
    check(needle in lan, f'sec2: {msg}')

check(hello_gate.find('reason:@"blocked"') >= 0 and
      hello_gate.find('reason:@"blocked"') <
      hello_gate.find('if (!tokenOK && !conn.approvedJoin)'),
      'sec2: blocked refused before code/approve/resume gate')
check(hello_gate.find('codeCooldownActiveForIP') >= 0 and
      hello_gate.find('codeCooldownActiveForIP') <
      hello_gate.find('_pendingApprovals[requestId] ='),
      'sec2: cooldown checked before approval prompt (no bypass)')
check('duplicate' in hello_gate and
      'other.remoteAddress' in hello_gate,
      'sec2: one pending approval per IP/device')
check(lan.count('conn.authed = YES') == 1 and
      'conn.authed = YES' in admit,
      'sec2: authed set exactly once, inside admission')
check(admit.find('conn.authed = YES') <
      admit.find('[self broadcastPeers]'),
      'sec2: peers broadcast only after admission')
check('if (tokenOK && [caps containsObject:@"replay-log"]' in admit,
      'sec2: replay history is resume-only')
check('loggedAt' in admit and 'enqueueMsg:replay' in admit,
      'sec2: replay honours spectator delay from loggedAt')
check(hello_gate.find('conn.proofPending = YES') <
      hello_gate.find('welcomePacketForConn:conn'),
      'sec2: proof-pending set before provisional welcome')
check('seatBound' in hello_gate and 'authOK' in hello_gate,
      'sec2: resume token bound to seat device + auth level')
check('[role isEqualToString:@"controller"]) role = @"player"'
      in assigned and 'seatRole' in assigned and
      'hostApproved' in assigned,
      'sec2: controller downgraded, seat/host role wins')
check('specDelay' not in lan,
      'sec2: unbounded per-msg dispatch_after delay removed')
check(lan.count('enqueueMsg:') >= 5,
      'sec2: relay/directed/host/replay share delay path')
check('verified' in header and
      'first valid sealed frame' in header,
      'sec2: header documents verified identity + proof')

# --- LAN v2 crypto known-answer vectors, executed --------------
# Extract the marked pure-C core, shim CommonCrypto onto
# OpenSSL, compile and run. Vectors: RFC 5869 HKDF case 1,
# NIST/McGrew AES-256-GCM (zero + AAD cases), the
# stardock-lan-v2 derivation (cross-checked with hashlib/hmac)
# and one sealed enc frame payload (cross-checked with OpenSSL
# EVP), P-256 generator/invalid point checks.
core_match = re.search(
    r'// HSLAN-CRYPTO-BEGIN(.*?)// HSLAN-CRYPTO-END', lan, re.S)
check(bool(core_match), 'crypto core markers present')
cc = shutil.which('clang') or shutil.which('cc')
openssl_h = Path('/usr/include/openssl/evp.h').exists()
if core_match and cc and openssl_h:
    shim = r"""
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <openssl/evp.h>
#include <openssl/hmac.h>
typedef int CCCryptorStatus; enum { kCCSuccess = 0 };
enum { kCCEncrypt = 0, kCCAlgorithmAES = 0,
       kCCOptionECBMode = 2, kCCHmacAlgSHA256 = 3 };
typedef struct { HMAC_CTX *ctx; } CCHmacContext;
static void CCHmac(int alg, const void *k, size_t kl,
                   const void *d, size_t dl, void *out) {
    unsigned int l = 32;
    (void)alg;
    HMAC(EVP_sha256(), k, (int)kl, d, dl, out, &l);
}
static void CCHmacInit(CCHmacContext *c, int alg,
                       const void *k, size_t kl) {
    (void)alg;
    c->ctx = HMAC_CTX_new();
    HMAC_Init_ex(c->ctx, k, (int)kl, EVP_sha256(), NULL);
}
static void CCHmacUpdate(CCHmacContext *c, const void *d,
                         size_t dl) {
    HMAC_Update(c->ctx, d, dl);
}
static void CCHmacFinal(CCHmacContext *c, void *out) {
    unsigned int l = 32;
    HMAC_Final(c->ctx, out, &l);
    HMAC_CTX_free(c->ctx);
}
static CCCryptorStatus CCCrypt(int op, int alg, int opts,
    const void *key, size_t kl, const void *iv, const void *in,
    size_t inlen, void *out, size_t outcap, size_t *moved) {
    (void)op; (void)alg; (void)opts; (void)kl; (void)iv;
    (void)outcap;
    EVP_CIPHER_CTX *ctx = EVP_CIPHER_CTX_new();
    int l1 = 0, l2 = 0;
    EVP_EncryptInit_ex(ctx, EVP_aes_256_ecb(), NULL, key, NULL);
    EVP_CIPHER_CTX_set_padding(ctx, 0);
    EVP_EncryptUpdate(ctx, out, &l1, in, (int)inlen);
    EVP_EncryptFinal_ex(ctx, (uint8_t *)out + l1, &l2);
    EVP_CIPHER_CTX_free(ctx);
    *moved = (size_t)(l1 + l2);
    return 0;
}
"""
    kat_main = r"""
static int unhex(const char *s, uint8_t *out) {
    int n = 0;
    while (s[2 * n]) {
        unsigned v;
        sscanf(s + 2 * n, "%2x", &v);
        out[n++] = (uint8_t)v;
    }
    return n;
}
static void phex(const char *label, const uint8_t *b, size_t n) {
    printf("%s=", label);
    for (size_t i = 0; i < n; i++) printf("%02x", b[i]);
    printf("\n");
}
int main(void) {
    uint8_t ikm[22]; memset(ikm, 0x0b, 22);
    uint8_t salt[13], info[10], okm[42];
    unhex("000102030405060708090a0b0c", salt);
    unhex("f0f1f2f3f4f5f6f7f8f9", info);
    hslan_hkdf_sha256(ikm, 22, salt, 13, info, 10, okm, 42);
    phex("hkdf1", okm, 42);
    uint8_t key[32] = {0}, nonce[12] = {0}, pt[16] = {0};
    uint8_t ct[16], tag[16], back[16];
    int ok = hs_gcm_aes256_gcm(key, nonce, pt, 16, NULL, 0,
                              ct, tag, 1);
    printf("gcm0ok=%d\n", ok);
    phex("gcm0ct", ct, 16);
    phex("gcm0tag", tag, 16);
    ok = hs_gcm_aes256_gcm(key, nonce, ct, 16, NULL, 0,
                          back, tag, 0);
    printf("gcm0open=%d zero=%d\n", ok,
           memcmp(back, pt, 16) == 0);
    tag[0] ^= 1;
    ok = hs_gcm_aes256_gcm(key, nonce, ct, 16, NULL, 0,
                          back, tag, 0);
    printf("gcm0tamper_rejected=%d\n", !ok);
    uint8_t k2[32], n2[12], p2[64], aad[20], c2[64], t2[16];
    unhex("feffe9928665731c6d6a8f9467308308"
          "feffe9928665731c6d6a8f9467308308", k2);
    unhex("cafebabefacedbaddecaf888", n2);
    int plen = unhex("d9313225f88406e5a55909c5aff5269a86a7a9531"
                     "534f7da2e4c303d8a318a721c3c0c95956809532"
                     "fcf0e2449a6b525b16aedf5aa0de657ba637b39", p2);
    unhex("feedfacedeadbeeffeedfacedeadbeefabaddad2", aad);
    ok = hs_gcm_aes256_gcm(k2, n2, p2, plen, aad, 20, c2, t2, 1);
    printf("gcmAADok=%d plen=%d\n", ok, plen);
    phex("gcmAADct", c2, plen);
    phex("gcmAADtag", t2, 16);
    uint8_t shared[32], psk[16], cn[16], hn[16], c2h[32], h2c[32];
    for (int i = 0; i < 32; i++) shared[i] = (uint8_t)i;
    for (int i = 0; i < 16; i++) {
        psk[i] = (uint8_t)(0xa0 + i);
        cn[i] = (uint8_t)i;
        hn[i] = (uint8_t)(0x50 + i);
    }
    hslan_derive_keys(shared, psk, 16, cn, hn, c2h, h2c);
    phex("c2h", c2h, 32);
    phex("h2c", h2c, 32);
    hslan_derive_keys(shared, NULL, 0, cn, hn, c2h, h2c);
    phex("c2h_nopsk", c2h, 32);
    // One sealed enc frame payload: key=c2h(qr) above, nonce
    // 00..0b, AAD stardock-lan-v2, pt a msg packet.
    hslan_derive_keys(shared, psk, 16, cn, hn, c2h, h2c);
    uint8_t fnonce[12];
    for (int i = 0; i < 12; i++) fnonce[i] = (uint8_t)i;
    const char *fpt = "{\"t\":\"msg\",\"data\":\"hi\"}";
    uint8_t fct[64], ftag[16];
    ok = hs_gcm_aes256_gcm(c2h, fnonce, (const uint8_t *)fpt,
                          strlen(fpt),
                          (const uint8_t *)"stardock-lan-v2", 15,
                          fct, ftag, 1);
    printf("frameok=%d\n", ok);
    phex("framect", fct, strlen(fpt));
    phex("frametag", ftag, 16);
    uint8_t gx[32], gy[32];
    unhex("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4"
          "a13945d898c296", gx);
    unhex("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececb"
          "b6406837bf51f5", gy);
    printf("pointG=%d\n", hslan_p256_point_valid(gx, gy));
    gy[31] ^= 1;
    printf("pointBad=%d\n", hslan_p256_point_valid(gx, gy));
    uint8_t zero[32] = {0};
    printf("pointZero=%d\n", hslan_p256_point_valid(zero, zero));
    return 0;
}
"""
    expected = {
        'hkdf1': '3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5'
                 'db02d56ecc4c5bf34007208d5b887185865',
        'gcm0ok': '1',
        'gcm0ct': 'cea7403d4d606b6e074ec5d3baf39d18',
        'gcm0tag': 'd0d1c8a799996bf0265b98b5d48ab919',
        'gcm0open': '1 zero=1',
        'gcm0tamper_rejected': '1',
        'gcmAADok': '1 plen=60',
        'gcmAADct': '522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0'
                    'c97598a2bd2555d1aa8cb08e48590dbb3da7b08b10568'
                    '28838c5f61e6393ba7a0abcc9f662',
        'gcmAADtag': '76fc6ece0f4e1768cddf8853bb2d551b',
        'c2h': '191f329025fbc3876a1717c0f1e3556b91463aaeedbb17f1e'
               '706d8a11ff2dfe9',
        'h2c': '5af465d443f66a85c1b627f01bfbefb7b552cf64a5a88132b'
               'fd75b42c19a712d',
        'c2h_nopsk': 'a8a66dee09142a6a970c25e8983cb9f97925fbbe4c7'
                     'c32e135cf06c22b8cc913',
        'frameok': '1',
        'framect': '0dff70fbe23820b09394fd65d44a22a79176798ea4fc8c',
        'frametag': 'c8c4190470af2d9b3f0b1f511390304b',
        'pointG': '1',
        'pointBad': '0',
        'pointZero': '0',
    }
    with tempfile.TemporaryDirectory() as tmp:
        src_path = Path(tmp) / 'kat.c'
        bin_path = Path(tmp) / 'kat'
        gcm_h = (Path(__file__).resolve().parent.parent
                 / 'HSGCMCore.h').read_text(encoding='utf-8')
        gcm_match = re.search(
            r'// HSGCM-CORE-BEGIN(.*?)// HSGCM-CORE-END', gcm_h, re.S)
        check(bool(gcm_match), 'HSGCMCore.h markers present')
        src_path.write_text(shim + core_match.group(1)
                            + (gcm_match.group(1) if gcm_match else '')
                            + kat_main)
        build = subprocess.run(
            [cc, '-O2', '-w', '-o', str(bin_path), str(src_path),
             '-lcrypto'], capture_output=True, text=True, timeout=60)
        check(build.returncode == 0,
              'crypto core compiles against OpenSSL shim')
        if build.returncode == 0:
            run = subprocess.run([str(bin_path)],
                                 capture_output=True, text=True,
                                 timeout=30)
            got = dict(line.split('=', 1) for line in
                       run.stdout.splitlines() if '=' in line)
            for key_name, want in expected.items():
                check(got.get(key_name) == want,
                      f'crypto KAT {key_name}')
else:
    print('SKIP crypto KAT execution (no clang/OpenSSL headers)')
    if os.environ.get('CI'):
        check(False, 'crypto KAT must run in CI (install libssl-dev)')

# --- JS bridge contract, executed for real under Node -------------
node = shutil.which('node')
segment_match = re.search(
    r'// LAN bridge: window\.StarDockLAN.*?// JS error reporting',
    main, re.S)
check(bool(segment_match), 'main.m: LAN bridge segment found')
if node and segment_match:
    literals = re.findall(r'^\s*"((?:\\.|[^"\\])*)"\s*$',
                          segment_match.group(0), re.M)
    bridge_js = ''.join(
        lit.replace('\\"', '"').replace('\\n', '\n').replace('\\\\', '\\')
        for lit in literals)
    harness = """
var __posts = [];
function post(m) { __posts.push(m); }
var __events = [];
globalThis.window = globalThis;
window.dispatchEvent = function (e) { __events.push(e); return true; };
function CustomEvent(type, opts) {
  this.type = type; this.detail = opts && opts.detail;
}
""" + bridge_js + """
var failures = 0;
function assert(cond, msg) {
  if (!cond) { failures++; console.log('JS FAIL ' + msg); }
  else console.log('JS OK   ' + msg);
}
function lanEvents() {
  return __events.filter(function (e) { return e.type === 'stardock-lan'; })
                 .map(function (e) { return e.detail; });
}
var LAN = window.StarDockLAN;
assert(LAN && LAN.available === true, 'available');
// jsapi.state-shape: initial state
var s0 = LAN.state();
assert(s0.connected === false && s0.role === 'none' &&
       s0.room === '' && s0.selfId === '' && s0.peerCount === 0 &&
       s0.reconnecting === false, 'initial state shape');
assert(Array.isArray(LAN.peers()) && LAN.peers().length === 0,
       'peers empty when not connected');
// jsapi.send-returns-bool-and-error-event: not connected
assert(LAN.send({x: 1}) === false, 'send not-connected returns false');
assert(LAN.broadcast({x: 1}) === false,
       'broadcast not-connected returns false');
var errs = lanEvents().filter(function (d) { return d.kind === 'error'; });
assert(errs.length >= 2 && errs[0].code === 'not_connected',
       'not_connected error event dispatched');
// enter a room as host
__events.length = 0;
LAN._setState({connected: true, role: 'host', room: 'Room',
  selfId: 'me', peerCount: 2, reconnecting: false, state: 'hosting',
  isHost: true, selfName: 'Me', encrypted: true, encAuth: 'qr',
  encOnly: false, caps: ['enc', 'replay-log', 'chunk'],
  peers: [{id: 'me', name: 'Me', host: true},
          {id: 'p2', name: 'Two', host: false}]});
var s1 = LAN.state();
assert(s1.connected === true && s1.role === 'host' &&
       s1.room === 'Room' && s1.selfId === 'me' && s1.peerCount === 2,
       'host state shape');
assert(s1.encrypted === true && s1.encAuth === 'qr' &&
       s1.caps.indexOf('chunk') >= 0,
       'state carries LAN v2 encAuth/caps');
var kinds = lanEvents().map(function (d) { return d.kind; });
assert(kinds.indexOf('state') >= 0 && kinds.indexOf('peers') >= 0,
       'state + peers kind events [jsapi.event-kind]');
assert(__events.some(function (e) {
  return e.type === 'stardock-lan-state'; }),
  'legacy stardock-lan-state event preserved');
var peers = LAN.peers();
assert(peers.length === 2 && peers[0].host === true &&
       peers[1].id === 'p2' && peers[1].name === 'Two',
       'peers shape [jsapi.peers-shape]');
peers[0].name = 'mutated';
assert(LAN.peers()[0].name === 'Me', 'peers() returns copies');
// onMessage: only application messages, unsubscribe works
var received = [];
var off = LAN.onMessage(function (m) { received.push(m); });
assert(typeof off === 'function', 'onMessage returns unsubscribe');
__events.length = 0;
LAN._recv({data: {hi: 1}, from: 'p2', fromName: 'Two', to: 'me',
           seq: 42});
assert(received.length === 1 && received[0].data.hi === 1 &&
       received[0].from === 'p2' && received[0].fromName === 'Two' &&
       received[0].to === 'me' && received[0].seq === 42 &&
       !('kind' in received[0]),
       'onMessage payload {data,from,fromName,to,seq} '
       + '[jsapi.onmessage-only-app-messages]');
var msgEvent = lanEvents()[0];
assert(msgEvent.kind === 'message' && msgEvent.data.hi === 1 &&
       msgEvent.from === 'p2' && msgEvent.seq === 42,
       'message kind event with legacy fields + seq');
off();
LAN._recv({data: 2, from: 'p2'});
assert(received.length === 1,
       'unsubscribe stops delivery [jsapi.onmessage-unsubscribe]');
// send/broadcast boolean + routing
__posts.length = 0;
assert(LAN.send({a: 1}) === true, 'send broadcast-form returns true');
assert(LAN.broadcast({a: 2}) === true, 'broadcast returns true');
assert(LAN.send({a: 3}, 'p2') === true, 'directed send returns true');
assert(__posts.length === 3 && __posts[0].to === null &&
       __posts[2].to === 'p2',
       'send(data) is broadcast, send(data,to) directed '
       + '[jsapi.send-to-omitted-is-broadcast]');
// oversize / unserializable: chunk cap raises the JS limit
// to 8MB (native still gates per-peer chunk negotiation)
__events.length = 0;
assert(LAN.send('x'.repeat(300000)) === true,
       '300KB snapshot send passes via chunk cap');
assert(LAN.send('x'.repeat(8 * 1024 * 1024)) === false,
       'over 8MB send returns false');
var circ = {}; circ.self = circ;
assert(LAN.send(circ) === false, 'circular send returns false');
assert(LAN.send(undefined) === false, 'undefined send returns false');
var codes = lanEvents().filter(function (d) { return d.kind === 'error'; })
                       .map(function (d) { return d.code; });
assert(codes[0] === 'message_too_large' &&
       codes.indexOf('invalid_data') >= 0,
       'oversize/invalid error events');
// exactly at the 256KB line cap and beyond pass via chunking;
// the 8MB chunked cap is the JS ceiling
var overhead = JSON.stringify({t: 'msg', data: ''}).length;
assert(LAN.send('y'.repeat(256 * 1024 - overhead)) === true,
       'exactly 256KB packet passes [framing.exactly-256kb-passes]');
assert(LAN.send('y'.repeat(256 * 1024 - overhead + 1)) === true,
       '256KB+1 packet passes via chunk');
assert(LAN.send('y'.repeat(8 * 1024 * 1024 - overhead)) === true,
       'exactly 8MB packet passes');
assert(LAN.send('y'.repeat(8 * 1024 * 1024 - overhead + 1)) === false,
       '8MB+1 packet rejected');
// native error/sync events pass through with kind
__events.length = 0;
LAN._event({kind: 'sync', peerJoined: {id: 'p3', name: 'Tre', host: false}});
LAN._event({kind: 'error', code: 'host_timeout'});
LAN._event({kind: 'need_snapshot', seq: 99});
var passthrough = lanEvents().map(function (d) { return d.kind; });
assert(passthrough[0] === 'sync' && passthrough[1] === 'error' &&
       passthrough[2] === 'need_snapshot',
       'sync/error/need_snapshot events dispatched');
// reconnecting: state shape + bounded queue
LAN._setState({connected: false, role: 'peer', room: 'Room',
  selfId: 'me', peerCount: 2, reconnecting: true,
  state: 'reconnecting', isHost: false, peers: []});
var s2 = LAN.state();
assert(s2.connected === false && s2.role === 'peer' &&
       s2.reconnecting === true, 'reconnecting state shape');
var queuedOk = true;
for (var i = 0; i < 100; i++) queuedOk = LAN.send(i) && queuedOk;
assert(queuedOk, '100 sends queue during reconnect');
__events.length = 0;
assert(LAN.send('overflow') === false, '101st queued send rejected');
assert(lanEvents().some(function (d) {
  return d.kind === 'error' && d.code === 'queue_full'; }),
  'queue_full error event');
LAN._setState({connected: true, role: 'peer', room: 'Room',
  selfId: 'me', peerCount: 2, reconnecting: false,
  state: 'connected', isHost: false, peers: []});
assert(LAN.send('back') === true, 'send works after reconnect');
console.log(failures ? failures + ' JS FAILURE(S)' : 'ALL JS CHECKS OK');
process.exit(failures ? 1 : 0);
"""
    with tempfile.NamedTemporaryFile(
            'w', suffix='.js', delete=False, encoding='utf-8') as tmp:
        tmp.write(harness)
        tmp_path = tmp.name
    result = subprocess.run([node, tmp_path],
                            capture_output=True, text=True, timeout=30)
    for line in result.stdout.splitlines():
        print(('OK   ' if 'FAIL' not in line else 'FAIL ') + line)
    if result.stderr.strip():
        print(result.stderr.strip())
    check(result.returncode == 0,
          'JS bridge contract executed under Node')
else:
    print('SKIP JS bridge execution (node not available)')

print('\nALL LAN CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
