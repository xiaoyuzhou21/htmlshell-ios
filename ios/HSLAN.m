// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock — experimental LAN multiplayer (protocol v1, dialect
// convergence R-01…R-09). See HSLAN.h for the wire format.
// Implementation notes:
//  * BSD sockets + NSNetService/NSNetServiceBrowser for discovery;
//    v3.8 direct join (manual IP / QR / stardock://join) reuses the
//    same socket + hello path, with resolved dial targets filtered
//    to LAN ranges. QR scan uses AVFoundation and QR rendering
//    CoreImage (both linked in build.sh).
//  * State mutation happens on the main queue. Socket reader threads
//    split lines, parse JSON, enforce per-connection limits (bad-JSON
//    streak, oversize streak, 300 msg/s token bucket) and answer
//    ping/pong, then hop to main in per-connection order.
//  * Writes never block the main queue: every connection owns a
//    serial write queue; enqueueing is O(1) accounting and a backlog
//    over 4MB drops that one member instead of freezing the room.
//  * Standard parameters (docs/lan-protocol.md parameter table):
//    256KB/line, hello 5s absolute deadline, ping 10s / dead 30s,
//    room 16 including host, pairing-code 5 failures -> 30s cooldown
//    per source IP (constant-time compare), names truncated to 32.
//  * Reconnect/resume: welcome carries a resumeToken; a dropped
//    joiner retries with 1/2/4/8/15s backoff inside a 120s window,
//    the host keeps the seat for 90s marked away:true in peers, and
//    sends during reconnect queue up to 100 packets. A new member
//    triggers a {kind:"sync", peerJoined:{id,name,host}} event so
//    the host page can push a state snapshot to that peer.
//  * LAN only: discovery is mDNS and manual/direct joins are
//    restricted to private/loopback/link-local addresses.
#import "HSLAN.h"
#import <AVFoundation/AVFoundation.h>
#import <Security/Security.h>
#include <CommonCrypto/CommonCryptor.h>
#import "HSGCMCore.h"
#include <CommonCrypto/CommonDigest.h>
#include <CommonCrypto/CommonHMAC.h>
#import <CoreImage/CoreImage.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <arpa/inet.h>
#include <netdb.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <unistd.h>
#include <errno.h>
#include <string.h>
#include <fcntl.h>
#include <poll.h>

NSString * const HSLANStateChangedNotification = @"HSLANStateChanged";

// Chinese-default bilingual policy, same rule as main.m HSAppLanguage:
// en* primary -> English, everything else -> Simplified Chinese.
static NSString *HSLANLocalized(NSString *key)
    __attribute__((format_arg(1)));
static NSString *HSLANLocalized(NSString *key) {
    static NSBundle *bundle;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        NSString *primary =
            [NSLocale preferredLanguages].firstObject ?: @"";
        NSString *lang = [primary.lowercaseString hasPrefix:@"en"]
            ? @"en" : @"zh-Hans";
        NSString *path = [NSBundle.mainBundle
            pathForResource:lang ofType:@"lproj"];
        bundle = path ? [NSBundle bundleWithPath:path] : nil;
    });
    return bundle ? [bundle localizedStringForKey:key value:key table:nil]
                  : key;
}
#define L(key) HSLANLocalized(key)

static const NSUInteger kLANMaxLine = 256 * 1024;
static const NSUInteger kLANMaxUnboundedLine = 512 * 1024;
static const NSInteger kLANMaxRoomMembers = 16; // including the host
static const NSInteger kLANMaxConnections = 32; // incl. unauthenticated
static const NSTimeInterval kLANHelloTimeout = 5.0;
static const NSTimeInterval kLANPingInterval = 10.0;
static const NSTimeInterval kLANDeadAfter = 30.0;
static const NSInteger kLANCodeMaxFailures = 5;
static const NSTimeInterval kLANCodeCooldown = 30.0;
static const double kLANMsgRatePerSecond = 300.0;
static const double kLANMsgBurst = 600.0;
static const NSInteger kLANBadJSONLimit = 10;   // consecutive
static const NSInteger kLANOversizeLimit = 3;   // consecutive
static const NSUInteger kLANMaxWriteBacklog = 4 * 1024 * 1024;
static const NSTimeInterval kLANSeatRetention = 90.0;
static const NSTimeInterval kLANReconnectWindow = 120.0;
static const NSUInteger kLANMaxQueuedSends = 100;
static const NSUInteger kLANMaxNameLength = 32;
// LAN v2: caps advertised in hello / negotiated in welcome.
// "enc" = P256-AES256GCM session encryption, "replay-log" =
// host seq ring log + resume replay, "chunk" = oversize packet
// splitting for snapshots.
static NSArray<NSString *> *HSLANCaps(void) {
    return @[@"resume", @"sync-hook", @"bye-reason",
             @"enc", @"replay-log", @"chunk",
             @"approve", @"roles", @"device-proof"];
}
// Social caps: roles player/spectator/display/controller;
// spectator+display are read-only (enforced host-side) and use a
// separate quota. approve = nearby one-tap join, host-approved.
static NSString *HSLANNormalizeRole(id value) {
    if ([value isKindOfClass:NSString.class] &&
        [@[@"player", @"spectator", @"display", @"controller"]
            containsObject:value])
        return value;
    return @"player";
}
static BOOL HSLANReadonlyRole(NSString *role) {
    return [role isEqualToString:@"spectator"] ||
           [role isEqualToString:@"display"];
}
// Room-template role sets (mirrors desktop lan-social.js
// TEMPLATES). nil = no/unknown template: player + read-only
// roles may be requested, controller never self-assigned.
static NSArray<NSString *> *HSLANTemplateRoles(NSString *template) {
    if ([template isEqualToString:@"quiz"])
        return @[@"player", @"display"];
    if ([template isEqualToString:@"draw"])
        return @[@"player", @"controller", @"spectator"];
    if ([template isEqualToString:@"board"] ||
        [template isEqualToString:@"class"])
        return @[@"player", @"controller", @"display", @"spectator"];
    if ([template isEqualToString:@"vote"])
        return @[@"player", @"controller", @"display"];
    if ([template isEqualToString:@"party"])
        return @[@"player", @"controller", @"spectator"];
    return nil;
}
// The hello role is a REQUEST, never an assignment (sec2):
//  * a resumed/reclaimed seat keeps the role the host last
//    assigned it (seatRole), whatever the hello asks for;
//  * an explicit host approval grants the requested role as
//    shown in the join-request (the host is the assigner);
//  * otherwise controller (privileged input) is downgraded to
//    player, and a role outside the template set is downgraded
//    without ever upgrading a read-only request to a writer.
// The host can still reassign any member via setRole:forPeer:.
static NSString *HSLANAssignedRole(NSString *requested,
                                   NSString *template,
                                   BOOL hostApproved,
                                   NSString *seatRole) {
    if (seatRole.length) return HSLANNormalizeRole(seatRole);
    NSString *role = HSLANNormalizeRole(requested);
    if (hostApproved) return role;
    if ([role isEqualToString:@"controller"]) role = @"player";
    NSArray<NSString *> *allowed = HSLANTemplateRoles(template);
    if (!allowed || [allowed containsObject:role]) return role;
    if (HSLANReadonlyRole(role)) {
        if ([allowed containsObject:@"spectator"]) return @"spectator";
        if ([allowed containsObject:@"display"]) return @"display";
    }
    if ([allowed containsObject:@"player"]) return @"player";
    if ([allowed containsObject:@"spectator"]) return @"spectator";
    return @"display";
}
static NSString *HSLANDeviceFingerprint(NSString *deviceKey) {
    NSData *data = [(deviceKey ?: @"")
        dataUsingEncoding:NSUTF8StringEncoding];
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256(data.bytes, (CC_LONG)data.length, digest);
    NSMutableString *hex = [NSMutableString stringWithCapacity:32];
    for (int i = 0; i < 16; i++)
        [hex appendFormat:@"%02x", digest[i]];
    return hex;
}
static const NSUInteger kLANMaxSpectators = 32;
static const NSTimeInterval kLANApproveTimeout = 30.0;
// Sec2 admission bounds: an encrypted joiner is only admitted
// after its first valid sealed frame proves key/QR-secret
// possession, within this window; pending approvals are capped
// globally and per source IP; spectator anti-peek delay is
// clamped and its per-connection/global queues are byte-capped
// (drop-oldest + spectator_lag, never unbounded dispatch_after).
static const NSTimeInterval kLANProofTimeout = 10.0;
static const NSUInteger kLANMaxPendingApprovals = 8;
static const NSUInteger kLANMaxProofPendingPerIP = 4;
static const NSTimeInterval kLANMaxSpectatorDelay = 30.0;
static const NSUInteger kLANDelayedMaxEntries = 4096;
static const NSUInteger kLANDelayedMaxBytesPerConn = 4 * 1024 * 1024;
static const NSUInteger kLANDelayedMaxBytesTotal = 16 * 1024 * 1024;
static const NSUInteger kLANMaxTrustEntries = 256;
static const NSUInteger kLANReplayLogMaxEntries = 500;
static const NSUInteger kLANReplayLogMaxBytes = 2 * 1024 * 1024;
// Chunking: raw slice per chunk frame (96KB, matching the
// Android/desktop fragment size). Base64 in the chunk frame
// (4/3) plus base64 of the sealed chunk frame (another 4/3)
// keeps every wire line under the 256KB cap.
static const NSUInteger kLANChunkSliceBytes = 96 * 1024;
static const NSUInteger kLANChunkThreshold = 120 * 1024;
static const NSUInteger kLANMaxChunkedPacket = 8 * 1024 * 1024;
static const NSUInteger kLANMaxChunksPerPacket = 128;

// Wire values are untrusted: only NSNumber may answer boolValue /
// integerValue (NSDictionary/NSArray raise unrecognized-selector).
static BOOL HSLANBoolValue(id value) {
    return [value isKindOfClass:NSNumber.class] && [value boolValue];
}
static NSString *HSLANSanitized(NSString *s, NSUInteger maxLen) {
    if (![s isKindOfClass:NSString.class]) return @"";
    NSMutableString *out = [NSMutableString string];
    NSUInteger i = 0;
    while (i < s.length) {
        // Composed sequences: truncating by unichar could split a
        // surrogate pair and poison later UTF-8/JSON/TXT encoding.
        NSRange range = [s rangeOfComposedCharacterSequenceAtIndex:i];
        unichar c = [s characterAtIndex:i];
        i = NSMaxRange(range);
        if (c < 0x20 || c == 0x7f ||
            (c >= 0x202A && c <= 0x202E) ||   // bidi overrides
            (c >= 0x2066 && c <= 0x2069) || c == 0xFEFF)
            continue;
        if (out.length + range.length > maxLen) break;
        [out appendString:[s substringWithRange:range]];
    }
    return [out stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceCharacterSet];
}
// TXT-record values must never be nil (dictionary literal crash when
// UTF-8 encoding fails on a malformed string).
static NSData *HSLANTXTData(NSString *s) {
    return [s dataUsingEncoding:NSUTF8StringEncoding] ?: [NSData data];
}
// Linear bracket-depth pre-scan (strings/escapes honoured) so deeply
// nested JSON is rejected before NSJSONSerialization recurses.
static BOOL HSLANJSONDepthOK(NSData *data, NSUInteger maxDepth) {
    const uint8_t *bytes = data.bytes;
    NSUInteger depth = 0;
    BOOL inString = NO, escaped = NO;
    for (NSUInteger i = 0; i < data.length; i++) {
        uint8_t c = bytes[i];
        if (inString) {
            if (escaped) escaped = NO;
            else if (c == '\\') escaped = YES;
            else if (c == '"') inString = NO;
            continue;
        }
        if (c == '"') inString = YES;
        else if (c == '{' || c == '[') {
            if (++depth > maxDepth) return NO;
        } else if (c == '}' || c == ']') {
            if (depth > 0) depth--;
        }
    }
    return YES;
}
static NSData *HSLANJSONData(NSDictionary *dict, NSUInteger maxLen) {
    if (![NSJSONSerialization isValidJSONObject:dict]) return nil;
    NSData *data = [NSJSONSerialization dataWithJSONObject:dict
                                                   options:0 error:nil];
    if (!data || data.length > maxLen) return nil;
    return data;
}
static NSData *HSLANJSONLine(NSDictionary *dict) {
    NSData *data = HSLANJSONData(dict, kLANMaxLine);
    if (!data) return nil;
    NSMutableData *line = [data mutableCopy];
    [line appendBytes:"\n" length:1];
    return line;
}
// Constant-time equality for pairing codes and resume tokens: the
// loop always scans the longer input so timing leaks neither the
// matching prefix nor (beyond length) the expected value.
static BOOL HSLANConstantTimeEqual(NSString *a, NSString *b) {
    NSData *da = [a dataUsingEncoding:NSUTF8StringEncoding] ?: [NSData data];
    NSData *db = [b dataUsingEncoding:NSUTF8StringEncoding] ?: [NSData data];
    const uint8_t *pa = da.bytes;
    const uint8_t *pb = db.bytes;
    NSUInteger la = da.length, lb = db.length;
    NSUInteger n = MAX(la, lb);
    uint8_t diff = (la == lb) ? 0 : 1;
    for (NSUInteger i = 0; i < n; i++) {
        uint8_t ca = i < la ? pa[i] : 0;
        uint8_t cb = i < lb ? pb[i] : 0;
        diff |= (uint8_t)(ca ^ cb);
    }
    return diff == 0 && la > 0;
}
static NSString *HSLANNewResumeToken(void) {
    uint8_t bytes[16];
    arc4random_buf(bytes, sizeof(bytes));
    NSMutableString *token = [NSMutableString stringWithCapacity:32];
    for (NSUInteger i = 0; i < sizeof(bytes); i++)
        [token appendFormat:@"%02x", bytes[i]];
    return token;
}
#pragma mark - LAN v2 crypto core

// Pure-C core (HKDF-SHA256 + AES-256-GCM + P-256 point check)
// over CommonCrypto primitives only: SHA-256/HMAC from
// CommonDigest/CommonHMAC and the AES block cipher via CCCrypt
// ECB. GHASH, CTR keystream, HKDF and the curve check are
// hand-written here so the exact wire construction is auditable
// in one place. tools/check_lan.py extracts this marked region,
// shims the three CommonCrypto calls with OpenSSL and runs
// RFC 5869 / NIST GCM known-answer vectors against it.
// HSLAN-CRYPTO-BEGIN
static void hslan_hmac_sha256(const uint8_t *key, size_t keyLen,
                              const uint8_t *data, size_t dataLen,
                              uint8_t out[32]) {
    CCHmac(kCCHmacAlgSHA256, key, keyLen, data, dataLen, out);
}
// RFC 5869 HKDF-SHA256. salt may be NULL/0 (zeros per RFC).
static void hslan_hkdf_sha256(const uint8_t *ikm, size_t ikmLen,
                              const uint8_t *salt, size_t saltLen,
                              const uint8_t *info, size_t infoLen,
                              uint8_t *out, size_t outLen) {
    static const uint8_t zeros[32] = {0};
    if (!salt || saltLen == 0) { salt = zeros; saltLen = 32; }
    uint8_t prk[32];
    hslan_hmac_sha256(salt, saltLen, ikm, ikmLen, prk);
    uint8_t t[32];
    size_t done = 0;
    uint8_t counter = 1;
    while (done < outLen) {
        // T(i) = HMAC(PRK, T(i-1) || info || i)
        CCHmacContext ctx;
        CCHmacInit(&ctx, kCCHmacAlgSHA256, prk, 32);
        if (counter > 1) CCHmacUpdate(&ctx, t, 32);
        if (infoLen) CCHmacUpdate(&ctx, info, infoLen);
        CCHmacUpdate(&ctx, &counter, 1);
        CCHmacFinal(&ctx, t);
        size_t take = outLen - done < 32 ? outLen - done : 32;
        memcpy(out + done, t, take);
        done += take;
        counter++;
    }
    memset(prk, 0, sizeof(prk));
    memset(t, 0, sizeof(t));
}
// LAN v2 session keys: ikm = ECDH shared secret || psk (psk is
// the 16-byte QR secret for auth "qr", empty otherwise),
// salt = clientNonce || hostNonce, one HKDF per direction.
static void hslan_derive_keys(const uint8_t shared[32],
                              const uint8_t *psk, size_t pskLen,
                              const uint8_t clientNonce[16],
                              const uint8_t hostNonce[16],
                              uint8_t c2hKey[32], uint8_t h2cKey[32]) {
    uint8_t ikm[32 + 16];
    memcpy(ikm, shared, 32);
    if (pskLen > 16) pskLen = 16;
    if (pskLen) memcpy(ikm + 32, psk, pskLen);
    uint8_t salt[32];
    memcpy(salt, clientNonce, 16);
    memcpy(salt + 16, hostNonce, 16);
    static const char c2hInfo[] = "stardock-lan-v2/c2h";
    static const char h2cInfo[] = "stardock-lan-v2/h2c";
    hslan_hkdf_sha256(ikm, 32 + pskLen, salt, 32,
                      (const uint8_t *)c2hInfo, sizeof(c2hInfo) - 1,
                      c2hKey, 32);
    hslan_hkdf_sha256(ikm, 32 + pskLen, salt, 32,
                      (const uint8_t *)h2cInfo, sizeof(h2cInfo) - 1,
                      h2cKey, 32);
    memset(ikm, 0, sizeof(ikm));
}
// P-256 on-curve check for a peer ephemeral public key
// (invalid-curve defence; SecKey alone does not guarantee it).
// 8x32-bit limbs, schoolbook multiply + bit-wise reduction:
// slow but obviously correct, run once per handshake.
typedef struct { uint32_t w[8]; } hslan_bn;
static const hslan_bn hslan_p256_p = {{0xffffffff, 0xffffffff,
    0xffffffff, 0x00000000, 0x00000000, 0x00000000, 0x00000001,
    0xffffffff}};
static const hslan_bn hslan_p256_b = {{0x27d2604b, 0x3bce3c3e,
    0xcc53b0f6, 0x651d06b0, 0x769886bc, 0xb3ebbd55, 0xaa3a93e7,
    0x5ac635d8}};
static void hslan_bn_from_be(hslan_bn *r, const uint8_t in[32]) {
    for (int i = 0; i < 8; i++) {
        const uint8_t *b = in + (7 - i) * 4;
        r->w[i] = ((uint32_t)b[0] << 24) | ((uint32_t)b[1] << 16) |
                  ((uint32_t)b[2] << 8) | (uint32_t)b[3];
    }
}
static int hslan_bn_cmp(const hslan_bn *a, const hslan_bn *b) {
    for (int i = 7; i >= 0; i--) {
        if (a->w[i] != b->w[i]) return a->w[i] > b->w[i] ? 1 : -1;
    }
    return 0;
}
static void hslan_bn_mulmod(hslan_bn *r, const hslan_bn *a,
                            const hslan_bn *b) {
    uint32_t prod[16] = {0};
    for (int i = 0; i < 8; i++) {
        uint64_t carry = 0;
        for (int j = 0; j < 8; j++) {
            uint64_t cur = prod[i + j] + carry +
                (uint64_t)a->w[i] * b->w[j];
            prod[i + j] = (uint32_t)cur;
            carry = cur >> 32;
        }
        prod[i + 8] = (uint32_t)carry;
    }
    uint32_t rem[9] = {0};
    for (int bit = 511; bit >= 0; bit--) {
        uint32_t carry = (prod[bit / 32] >> (bit % 32)) & 1;
        for (int i = 0; i < 9; i++) {
            uint32_t next = rem[i] >> 31;
            rem[i] = (rem[i] << 1) | carry;
            carry = next;
        }
        int ge = rem[8] != 0;
        if (!ge) {
            ge = 1;
            for (int i = 7; i >= 0; i--) {
                if (rem[i] != hslan_p256_p.w[i]) {
                    ge = rem[i] > hslan_p256_p.w[i];
                    break;
                }
            }
        }
        if (ge) {
            uint64_t borrow = 0;
            for (int i = 0; i < 8; i++) {
                uint64_t cur = (uint64_t)rem[i] -
                    hslan_p256_p.w[i] - borrow;
                rem[i] = (uint32_t)cur;
                borrow = (cur >> 63) & 1;
            }
            rem[8] -= (uint32_t)borrow;
        }
    }
    memcpy(r->w, rem, sizeof(r->w));
}
static void hslan_bn_addmod(hslan_bn *r, const hslan_bn *a,
                            const hslan_bn *b) {
    uint64_t carry = 0;
    hslan_bn sum;
    for (int i = 0; i < 8; i++) {
        uint64_t cur = (uint64_t)a->w[i] + b->w[i] + carry;
        sum.w[i] = (uint32_t)cur;
        carry = cur >> 32;
    }
    if (carry || hslan_bn_cmp(&sum, &hslan_p256_p) >= 0) {
        uint64_t borrow = 0;
        for (int i = 0; i < 8; i++) {
            uint64_t cur = (uint64_t)sum.w[i] -
                hslan_p256_p.w[i] - borrow;
            sum.w[i] = (uint32_t)cur;
            borrow = (cur >> 63) & 1;
        }
    }
    *r = sum;
}
// 1 iff (x,y) is a non-identity point on P-256: x,y < p and
// y^2 == x^3 - 3x + b (mod p).
static int hslan_p256_point_valid(const uint8_t x[32],
                                  const uint8_t y[32]) {
    hslan_bn bx, by;
    hslan_bn_from_be(&bx, x);
    hslan_bn_from_be(&by, y);
    if (hslan_bn_cmp(&bx, &hslan_p256_p) >= 0 ||
        hslan_bn_cmp(&by, &hslan_p256_p) >= 0)
        return 0;
    hslan_bn lhs, x2, x3, threeX, negThreeX, rhs;
    hslan_bn_mulmod(&lhs, &by, &by);
    hslan_bn_mulmod(&x2, &bx, &bx);
    hslan_bn_mulmod(&x3, &x2, &bx);
    hslan_bn_addmod(&threeX, &bx, &bx);
    hslan_bn_addmod(&threeX, &threeX, &bx);
    // negThreeX = p - 3x (3x == 0 only when x == 0)
    uint64_t borrow = 0;
    for (int i = 0; i < 8; i++) {
        uint64_t cur = (uint64_t)hslan_p256_p.w[i] -
            threeX.w[i] - borrow;
        negThreeX.w[i] = (uint32_t)cur;
        borrow = (cur >> 63) & 1;
    }
    hslan_bn_addmod(&rhs, &x3, &negThreeX);
    hslan_bn_addmod(&rhs, &rhs, &hslan_p256_b);
    return hslan_bn_cmp(&lhs, &rhs) == 0;
}
// HSLAN-CRYPTO-END

// ObjC wrappers around the core + Security-framework ECDH.
static NSData *HSLANRandomData(NSUInteger length) {
    NSMutableData *data = [NSMutableData dataWithLength:length];
    arc4random_buf(data.mutableBytes, length);
    return data;
}
static NSString *HSLANBase64URL(NSData *data) {
    NSString *b64 = [data base64EncodedStringWithOptions:0];
    b64 = [b64 stringByReplacingOccurrencesOfString:@"+"
                                         withString:@"-"];
    b64 = [b64 stringByReplacingOccurrencesOfString:@"/"
                                         withString:@"_"];
    return [b64 stringByReplacingOccurrencesOfString:@"="
                                          withString:@""];
}
// Strict base64url (padding optional); nil on any bad character
// or impossible length — a malformed QR secret must not decode
// into a shorter/weaker one.
static NSData *HSLANDataFromBase64URL(NSString *string) {
    if (![string isKindOfClass:NSString.class] || !string.length ||
        string.length > 64)
        return nil;
    NSCharacterSet *bad = [[NSCharacterSet
        characterSetWithCharactersInString:
            @"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
            @"0123456789-_="] invertedSet];
    if ([string rangeOfCharacterFromSet:bad].location != NSNotFound)
        return nil;
    NSString *b64 = [string
        stringByReplacingOccurrencesOfString:@"-" withString:@"+"];
    b64 = [b64 stringByReplacingOccurrencesOfString:@"_"
                                         withString:@"/"];
    while (b64.length % 4) b64 = [b64 stringByAppendingString:@"="];
    return [[NSData alloc] initWithBase64EncodedString:b64 options:0];
}
// Ephemeral P-256 keypair via Security. On success *privOut is a
// retained SecKeyRef the caller owns; *pubOut is the 65-byte
// uncompressed point (0x04 || X || Y) for the wire.
static BOOL HSLANGenerateEphemeral(SecKeyRef *privOut,
                                   NSData **pubOut) {
    NSDictionary *attrs = @{
        (id)kSecAttrKeyType: (id)kSecAttrKeyTypeECSECPrimeRandom,
        (id)kSecAttrKeySizeInBits: @256,
        (id)kSecAttrIsPermanent: @NO,
    };
    CFErrorRef error = NULL;
    SecKeyRef priv = SecKeyCreateRandomKey(
        (__bridge CFDictionaryRef)attrs, &error);
    if (error) CFRelease(error);
    if (!priv) return NO;
    SecKeyRef pub = SecKeyCopyPublicKey(priv);
    CFDataRef pubData = pub
        ? SecKeyCopyExternalRepresentation(pub, &error) : NULL;
    if (error) CFRelease(error);
    if (pub) CFRelease(pub);
    NSData *pubBytes = CFBridgingRelease(pubData);
    if (pubBytes.length != 65 ||
        ((const uint8_t *)pubBytes.bytes)[0] != 0x04) {
        CFRelease(priv);
        return NO;
    }
    *privOut = priv;
    *pubOut = pubBytes;
    return YES;
}
// ECDH with a peer 65-byte uncompressed point. The point is
// curve-checked first; the shared secret is the 32-byte X
// coordinate (left-padded, as other platforms derive it).
static NSData *HSLANECDHSharedSecret(SecKeyRef priv, NSData *peerPub) {
    if (!priv || peerPub.length != 65) return nil;
    const uint8_t *bytes = peerPub.bytes;
    if (bytes[0] != 0x04 ||
        !hslan_p256_point_valid(bytes + 1, bytes + 33))
        return nil;
    NSDictionary *attrs = @{
        (id)kSecAttrKeyType: (id)kSecAttrKeyTypeECSECPrimeRandom,
        (id)kSecAttrKeyClass: (id)kSecAttrKeyClassPublic,
        (id)kSecAttrKeySizeInBits: @256,
    };
    CFErrorRef error = NULL;
    SecKeyRef peer = SecKeyCreateWithData(
        (__bridge CFDataRef)peerPub,
        (__bridge CFDictionaryRef)attrs, &error);
    if (error) CFRelease(error);
    if (!peer) return nil;
    NSDictionary *params = @{
        (id)kSecKeyKeyExchangeParameterRequestedSize: @32,
    };
    CFDataRef shared = SecKeyCopyKeyExchangeResult(priv,
        kSecKeyAlgorithmECDHKeyExchangeStandard, peer,
        (__bridge CFDictionaryRef)params, &error);
    if (error) CFRelease(error);
    CFRelease(peer);
    NSData *secret = CFBridgingRelease(shared);
    if (!secret.length || secret.length > 32) return nil;
    if (secret.length == 32) return secret;
    NSMutableData *padded = [NSMutableData dataWithLength:32];
    memcpy((uint8_t *)padded.mutableBytes + (32 - secret.length),
           secret.bytes, secret.length);
    return padded;
}
// Derive the two directional keys (see hslan_derive_keys).
static BOOL HSLANDeriveSessionKeys(NSData *shared, NSData *psk,
                                   NSData *clientNonce,
                                   NSData *hostNonce,
                                   NSData **c2hOut, NSData **h2cOut) {
    if (shared.length != 32 || clientNonce.length != 16 ||
        hostNonce.length != 16 || psk.length > 16)
        return NO;
    NSMutableData *c2h = [NSMutableData dataWithLength:32];
    NSMutableData *h2c = [NSMutableData dataWithLength:32];
    hslan_derive_keys(shared.bytes, psk.bytes, psk.length,
                      clientNonce.bytes, hostNonce.bytes,
                      c2h.mutableBytes, h2c.mutableBytes);
    *c2hOut = c2h;
    *h2cOut = h2c;
    return YES;
}
static NSString * const kLANEncAAD = @"stardock-lan-v2";
// Deterministic GCM nonce per docs/lan-protocol.md: 4 zero
// bytes || counter big-endian 8 bytes, counter from 1. The
// receiver re-derives and compares, which authenticates the
// counter (a renumbered replay frame fails before decrypt).
static void HSLANEncNonce(uint64_t counter, uint8_t nonce[12]) {
    memset(nonce, 0, 12);
    for (int i = 0; i < 8; i++)
        nonce[11 - i] = (uint8_t)(counter >> (8 * i));
}
// Seal one packet JSON into an enc frame dict, or nil.
static NSDictionary *HSLANSealFrame(NSData *key, uint64_t counter,
                                    NSData *plaintext) {
    if (key.length != 32 || !plaintext || counter == 0) return nil;
    uint8_t nonceBytes[12];
    HSLANEncNonce(counter, nonceBytes);
    NSData *nonce = [NSData dataWithBytes:nonceBytes length:12];
    NSMutableData *sealed = [NSMutableData
        dataWithLength:12 + plaintext.length + 16];
    uint8_t *out = sealed.mutableBytes;
    memcpy(out, nonce.bytes, 12);
    NSData *aad = [kLANEncAAD dataUsingEncoding:NSUTF8StringEncoding];
    if (!hs_gcm_aes256_gcm(key.bytes, nonce.bytes, plaintext.bytes,
                          plaintext.length, aad.bytes, aad.length,
                          out + 12, out + 12 + plaintext.length, 1))
        return nil;
    return @{@"t": @"enc", @"n": @(counter),
             @"d": [sealed base64EncodedStringWithOptions:0]};
}
// Open an enc frame's d payload; nil on any malformation or tag
// failure (caller treats nil as fatal for the connection).
static NSData *HSLANOpenFrame(NSData *key, uint64_t counter,
                              NSString *encoded) {
    if (key.length != 32 ||
        ![encoded isKindOfClass:NSString.class] ||
        encoded.length > 512 * 1024)
        return nil;
    NSData *sealed = [[NSData alloc]
        initWithBase64EncodedString:encoded options:0];
    if (sealed.length < 12 + 16 || counter == 0) return nil;
    uint8_t expectNonce[12];
    HSLANEncNonce(counter, expectNonce);
    if (memcmp(sealed.bytes, expectNonce, 12) != 0) return nil;
    NSUInteger plainLen = sealed.length - 12 - 16;
    NSMutableData *plain = [NSMutableData dataWithLength:plainLen];
    const uint8_t *bytes = sealed.bytes;
    NSData *aad = [kLANEncAAD dataUsingEncoding:NSUTF8StringEncoding];
    if (!hs_gcm_aes256_gcm(key.bytes, bytes, bytes + 12, plainLen,
                          aad.bytes, aad.length,
                          plain.mutableBytes,
                          (uint8_t *)bytes + 12 + plainLen, 0))
        return nil;
    return plain;
}
// Validate an enc hello block from the wire. Returns
// {eph (NSData 65B), nonce (NSData 16B), auth} or nil.
static NSDictionary *HSLANValidatedEncBlock(id raw) {
    if (![raw isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *enc = raw;
    id suites = enc[@"suites"];
    if (![suites isKindOfClass:NSArray.class] ||
        ![(NSArray *)suites containsObject:@"P256-AES256GCM"])
        return nil;
    NSString *ephText = [enc[@"eph"] isKindOfClass:NSString.class]
        ? enc[@"eph"] : nil;
    NSString *nonceText =
        [enc[@"nonce"] isKindOfClass:NSString.class]
            ? enc[@"nonce"] : nil;
    NSString *auth = [enc[@"auth"] isKindOfClass:NSString.class]
        ? enc[@"auth"] : nil;
    if (!ephText.length || ephText.length > 128 ||
        !nonceText.length || nonceText.length > 64 ||
        !([auth isEqualToString:@"qr"] ||
          [auth isEqualToString:@"code"] ||
          [auth isEqualToString:@"none"]))
        return nil;
    NSData *eph = [[NSData alloc]
        initWithBase64EncodedString:ephText options:0];
    NSData *nonce = [[NSData alloc]
        initWithBase64EncodedString:nonceText options:0];
    if (eph.length != 65 || nonce.length != 16 ||
        ((const uint8_t *)eph.bytes)[0] != 0x04 ||
        !hslan_p256_point_valid((const uint8_t *)eph.bytes + 1,
                                (const uint8_t *)eph.bytes + 33))
        return nil;
    return @{@"eph": eph, @"nonce": nonce, @"auth": auth};
}
static NSDictionary *HSLANEncBlock(NSData *eph, NSData *nonce,
                                   NSString *auth) {
    return @{@"suites": @[@"P256-AES256GCM"],
             @"eph": [eph base64EncodedStringWithOptions:0],
             @"nonce": [nonce base64EncodedStringWithOptions:0],
             @"auth": auth};
}
// --- Device identity: device-proof (three-platform unified) ---
// Trusted/blocked used to key on hash(deviceKey) where deviceKey
// was the PUBLIC selfID: anyone could claim a trusted device.
// Identity is a persistent P-256 keypair (Keychain, this-device
// only). Cap "device-proof": hello carries devicePub only; the
// host replies enc-hello only and withholds welcome/roster/
// resumeToken/replay until the sealed enc-ack carries
// deviceProof, an ECDSA-P256-SHA256 (DER) signature over
// "stardock-lan-device-proof/v1|<peerId>|<clientNonceB64>|
// <hostNonceB64>" (standard base64 nonces). Fingerprint is
// SHA-256(devicePub) first 32 hex. Peers without the cap are
// UNVERIFIED legacy: code/QR/manual approval only, never
// auto-trusted, trust never persisted for them. The legacy
// claimed fingerprint is kept only for pre-sec2 block matching.
static NSString *HSLANFingerprintForPublicKey(NSData *pub) {
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256(pub.bytes, (CC_LONG)pub.length, digest);
    NSMutableString *hex = [NSMutableString stringWithCapacity:32];
    for (int i = 0; i < 16; i++)
        [hex appendFormat:@"%02x", digest[i]];
    return hex;
}
static NSData *HSLANDeviceProofTranscript(NSString *pid,
                                          NSString *clientNonceB64,
                                          NSString *hostNonceB64) {
    NSString *text = [NSString stringWithFormat:
        @"stardock-lan-device-proof/v1|%@|%@|%@",
        pid ?: @"", clientNonceB64 ?: @"", hostNonceB64 ?: @""];
    return [text dataUsingEncoding:NSUTF8StringEncoding];
}
// Our device private key: Keychain-persistent when possible,
// else a per-launch ephemeral (identity then simply does not
// survive relaunch and the host prompts again — fail closed).
// Main-queue only; the returned ref is borrowed from the cache.
static SecKeyRef HSLANDevicePrivateKey(void) {
    static SecKeyRef cached;
    if (cached) return cached;
    NSData *tag = [@"com.mystar.stardock.lan.devicekey.v1"
        dataUsingEncoding:NSUTF8StringEncoding];
    NSDictionary *query = @{
        (id)kSecClass: (id)kSecClassKey,
        (id)kSecAttrApplicationTag: tag,
        (id)kSecAttrKeyType: (id)kSecAttrKeyTypeECSECPrimeRandom,
        (id)kSecAttrKeyClass: (id)kSecAttrKeyClassPrivate,
        (id)kSecReturnRef: @YES,
    };
    CFTypeRef found = NULL;
    if (SecItemCopyMatching((__bridge CFDictionaryRef)query,
                            &found) == errSecSuccess && found) {
        cached = (SecKeyRef)found;
        return cached;
    }
    NSDictionary *privAttrs = @{
        (id)kSecAttrIsPermanent: @YES,
        (id)kSecAttrApplicationTag: tag,
        (id)kSecAttrAccessible:
            (id)kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
    };
    NSDictionary *attrs = @{
        (id)kSecAttrKeyType: (id)kSecAttrKeyTypeECSECPrimeRandom,
        (id)kSecAttrKeySizeInBits: @256,
        (id)kSecPrivateKeyAttrs: privAttrs,
    };
    CFErrorRef error = NULL;
    SecKeyRef created = SecKeyCreateRandomKey(
        (__bridge CFDictionaryRef)attrs, &error);
    if (error) CFRelease(error);
    if (!created) {
        // Keychain unavailable (or a racing create): retry the
        // load once, then fall back to an ephemeral key.
        found = NULL;
        if (SecItemCopyMatching((__bridge CFDictionaryRef)query,
                                &found) == errSecSuccess && found) {
            cached = (SecKeyRef)found;
            return cached;
        }
        NSDictionary *ephAttrs = @{
            (id)kSecAttrKeyType: (id)kSecAttrKeyTypeECSECPrimeRandom,
            (id)kSecAttrKeySizeInBits: @256,
            (id)kSecAttrIsPermanent: @NO,
        };
        error = NULL;
        created = SecKeyCreateRandomKey(
            (__bridge CFDictionaryRef)ephAttrs, &error);
        if (error) CFRelease(error);
    }
    cached = created;
    return cached;
}
static NSData *HSLANDevicePublicKeyData(void) {
    static NSData *cached;
    if (cached) return cached;
    SecKeyRef priv = HSLANDevicePrivateKey();
    if (!priv) return nil;
    SecKeyRef pub = SecKeyCopyPublicKey(priv);
    CFErrorRef error = NULL;
    CFDataRef data = pub
        ? SecKeyCopyExternalRepresentation(pub, &error) : NULL;
    if (error) CFRelease(error);
    if (pub) CFRelease(pub);
    NSData *bytes = CFBridgingRelease(data);
    if (bytes.length == 65 &&
        ((const uint8_t *)bytes.bytes)[0] == 0x04)
        cached = bytes;
    return cached;
}
// Our devicePub hello field (b64 65B), or nil.
static NSString *HSLANDevicePublicKeyB64(void) {
    NSData *pub = HSLANDevicePublicKeyData();
    return pub ? [pub base64EncodedStringWithOptions:0] : nil;
}
// Sign the device-proof transcript with our device key; b64 DER.
static NSString *HSLANSignDeviceProof(NSString *pid,
                                       NSString *clientNonceB64,
                                       NSString *hostNonceB64) {
    SecKeyRef priv = HSLANDevicePrivateKey();
    if (!priv) return nil;
    NSData *transcript = HSLANDeviceProofTranscript(
        pid, clientNonceB64, hostNonceB64);
    if (!SecKeyIsAlgorithmSupported(priv, kSecKeyOperationTypeSign,
            kSecKeyAlgorithmECDSASignatureMessageX962SHA256))
        return nil;
    CFErrorRef error = NULL;
    CFDataRef sig = SecKeyCreateSignature(priv,
        kSecKeyAlgorithmECDSASignatureMessageX962SHA256,
        (__bridge CFDataRef)transcript, &error);
    if (error) CFRelease(error);
    NSData *sigData = CFBridgingRelease(sig);
    return sigData.length
        ? [sigData base64EncodedStringWithOptions:0] : nil;
}
// Validate a hello devicePub; returns fingerprint or nil when
// malformed/off-curve (caller hard-rejects a proofBound claim).
static NSString *HSLANDevicePubFingerprint(id rawPub) {
    NSString *pubText = [rawPub isKindOfClass:NSString.class]
        ? rawPub : nil;
    if (!pubText.length || pubText.length > 128) return nil;
    NSData *pub = [[NSData alloc]
        initWithBase64EncodedString:pubText options:0];
    if (pub.length != 65 ||
        ((const uint8_t *)pub.bytes)[0] != 0x04 ||
        !hslan_p256_point_valid((const uint8_t *)pub.bytes + 1,
                                (const uint8_t *)pub.bytes + 33))
        return nil;
    return HSLANFingerprintForPublicKey(pub);
}
// Verify an enc-ack deviceProof against hello devicePub.
static BOOL HSLANVerifyDeviceProof(NSString *pubText, NSString *pid,
                                   NSString *clientNonceB64,
                                   NSString *hostNonceB64,
                                   id rawProof) {
    NSString *sigText = [rawProof isKindOfClass:NSString.class]
        ? rawProof : nil;
    if (!pubText.length || pubText.length > 128 ||
        !sigText.length || sigText.length > 256)
        return NO;
    NSData *pub = [[NSData alloc]
        initWithBase64EncodedString:pubText options:0];
    NSData *sig = [[NSData alloc]
        initWithBase64EncodedString:sigText options:0];
    if (pub.length != 65 || sig.length < 64 || sig.length > 128 ||
        ((const uint8_t *)pub.bytes)[0] != 0x04 ||
        !hslan_p256_point_valid((const uint8_t *)pub.bytes + 1,
                                (const uint8_t *)pub.bytes + 33))
        return NO;
    NSDictionary *attrs = @{
        (id)kSecAttrKeyType: (id)kSecAttrKeyTypeECSECPrimeRandom,
        (id)kSecAttrKeyClass: (id)kSecAttrKeyClassPublic,
        (id)kSecAttrKeySizeInBits: @256,
    };
    CFErrorRef error = NULL;
    SecKeyRef key = SecKeyCreateWithData((__bridge CFDataRef)pub,
        (__bridge CFDictionaryRef)attrs, &error);
    if (error) CFRelease(error);
    if (!key) return NO;
    NSData *transcript = HSLANDeviceProofTranscript(
        pid, clientNonceB64, hostNonceB64);
    BOOL ok = SecKeyIsAlgorithmSupported(key,
            kSecKeyOperationTypeVerify,
            kSecKeyAlgorithmECDSASignatureMessageX962SHA256) &&
        SecKeyVerifySignature(key,
            kSecKeyAlgorithmECDSASignatureMessageX962SHA256,
            (__bridge CFDataRef)transcript,
            (__bridge CFDataRef)sig, &error);
    if (error) CFRelease(error);
    CFRelease(key);
    return ok;
}
// Negotiated caps: intersection, in our canonical order.
static NSArray<NSString *> *HSLANNegotiatedCaps(id rawCaps) {
    if (![rawCaps isKindOfClass:NSArray.class]) return @[];
    NSSet *theirs = [NSSet setWithArray:rawCaps];
    NSMutableArray *out = [NSMutableArray array];
    for (NSString *cap in HSLANCaps())
        if ([theirs containsObject:cap]) [out addObject:cap];
    return out;
}
static NSString *HSLANIPStringLen(const struct sockaddr *sa, NSUInteger len) {
    char buf[INET6_ADDRSTRLEN] = {0};
    if (!sa || len < sizeof(sa->sa_family)) return @"";
    if (sa->sa_family == AF_INET && len >= sizeof(struct sockaddr_in)) {
        const struct sockaddr_in *sin = (const struct sockaddr_in *)sa;
        if (inet_ntop(AF_INET, &sin->sin_addr, buf, sizeof(buf)))
            return [NSString stringWithUTF8String:buf];
    } else if (sa->sa_family == AF_INET6 &&
               len >= sizeof(struct sockaddr_in6)) {
        const struct sockaddr_in6 *sin6 = (const struct sockaddr_in6 *)sa;
        if (inet_ntop(AF_INET6, &sin6->sin6_addr, buf, sizeof(buf)))
            return [NSString stringWithUTF8String:buf];
    }
    return @"";
}
static NSString *HSLANIPString(const struct sockaddr *sa) {
    return HSLANIPStringLen(sa, sizeof(struct sockaddr_storage));
}
static NSString *HSLANAddressText(NSData *address) {
    if (!address.length) return @"";
    const struct sockaddr *sa = address.bytes;
    NSString *ip = HSLANIPStringLen(sa, address.length);
    if (!ip.length) return @"";
    if (sa->sa_family == AF_INET6) {
        int port = ntohs(((const struct sockaddr_in6 *)sa)->sin6_port);
        return [NSString stringWithFormat:@"[%@]:%d", ip, port];
    }
    int port = ntohs(((const struct sockaddr_in *)sa)->sin_port);
    return [NSString stringWithFormat:@"%@:%d", ip, port];
}
static BOOL HSLANIsPrivateIPv4(const struct in_addr *addr) {
    uint32_t ip = ntohl(addr->s_addr);
    uint8_t a = (ip >> 24) & 0xff, b = (ip >> 16) & 0xff;
    if (a == 10 || a == 127) return YES;              // private / loopback
    if (a == 172 && b >= 16 && b <= 31) return YES;   // 172.16/12
    if (a == 192 && b == 168) return YES;             // 192.168/16
    if (a == 169 && b == 254) return YES;             // link-local
    return NO;
}
static BOOL HSLANIsPrivateIPv6(const struct in6_addr *addr) {
    const uint8_t *b = addr->s6_addr;
    if (IN6_IS_ADDR_LOOPBACK(addr)) return YES;
    if ((b[0] & 0xfe) == 0xfc) return YES;            // fc00::/7 ULA
    if (b[0] == 0xfe && (b[1] & 0xc0) == 0x80) return YES; // fe80::/10
    return NO;
}

#pragma mark - Connection

// One TCP connection. Threading contract:
//  * enqueueDictionary:/close/closeAfterFlush/closed/fd/lastSeen are
//    safe from any thread (lock-guarded); the actual send() loop runs
//    on this connection's serial write queue, never on main.
//  * peerID/peerName are main-queue only; authed is atomic because
//    the reader thread consults it for the msg rate limiter.
//  * close() shutdown()s immediately (waking reader and writer) but
//    defers close(fd) to the write queue, so the fd number can never
//    be recycled while a queued write still references it.
@interface HSLANConnection : NSObject
@property (nonatomic, assign, readonly) int fd;
@property (nonatomic, assign, readonly) BOOL closed;
@property (nonatomic, copy, readonly) NSString *remoteAddress; // peer IP
@property (nonatomic, copy) NSString *peerID;
@property (nonatomic, copy) NSString *peerName;
@property (nonatomic, copy) NSString *role;
@property (nonatomic, copy) NSString *trust;
@property (nonatomic, copy) NSString *fingerprint;
// Sec2 admission state (main queue unless atomic): requestedRole
// is what the hello asked for, role is host-assigned;
// identityVerified means the enc-ack deviceProof checked out
// (fingerprint is then hash(devicePub), else the legacy claimed
// hash, which grants nothing); proofRequired marks a
// device-proof join whose welcome is withheld until that proof;
// approvalPending/proofPending keep the 5s
// hello deadline from killing a join governed by its own
// approval/proof timer; pendingAdmission holds the provisional
// seat claim until the first sealed frame admits the member.
@property (nonatomic, copy) NSString *requestedRole;
@property (nonatomic, copy) NSString *legacyFingerprint;
@property (nonatomic, assign) BOOL identityVerified;
@property (nonatomic, assign) BOOL proofRequired;
@property (nonatomic, assign) BOOL registerTrustAfterProof;
@property (nonatomic, copy) NSString *devicePub;
@property (nonatomic, copy) NSString *proofClientNonceB64;
@property (nonatomic, copy) NSString *proofHostNonceB64;
@property (nonatomic, assign) BOOL proofAckSent;
@property (nonatomic, assign) BOOL trustedAuto;
@property (atomic, assign) BOOL approvalPending;
@property (atomic, assign) BOOL proofPending;
@property (atomic, assign) BOOL proofDispatched;
@property (nonatomic, copy) NSDictionary *pendingAdmission;
// Bounded spectator-delay queue (main queue): entries
// {packet, deliverAt, bytes} in seq order.
@property (nonatomic, strong) NSMutableArray *delayedQueue;
@property (nonatomic, assign) NSUInteger delayedBytes;
@property (nonatomic, assign) BOOL delayedScheduled;
@property (nonatomic, assign) BOOL spectatorLagged;
@property (nonatomic, assign) BOOL approvedJoin;
@property (atomic, assign) BOOL authed;
@property (nonatomic, assign) NSTimeInterval lastSeen;
@property (nonatomic, assign) NSUInteger joinGeneration;
@property (atomic, copy) void (^onBackpressure)(HSLANConnection *conn);
@property (atomic, copy) void (^onWriteError)(HSLANConnection *conn);
// LAN v2 per-connection state. chunkEnabled/peerCaps are set on
// the main queue once caps are negotiated; enqueue paths read
// them from any thread. authLevel: qr/code/none/plain/nil.
@property (atomic, assign) BOOL chunkEnabled;
@property (nonatomic, copy) NSArray<NSString *> *peerCaps;
@property (nonatomic, copy, readonly) NSString *authLevel;
@property (nonatomic, assign, readonly) BOOL encActive;
// Client side: generate the ephemeral keypair + nonce for the
// hello enc block and stash the pending handshake (secret is
// the QR psk, only mixed when auth is "qr"). Returns the enc
// block to embed in hello, or nil if key generation failed.
- (NSDictionary *)prepareClientHandshakeWithSecret:(NSData *)secret
                                              auth:(NSString *)auth;
// Client side, reader thread: enc-hello arrived — derive and
// install session keys synchronously so the encrypted welcome
// right behind it can be opened. NO on any inconsistency.
- (BOOL)completeClientHandshakeWithEncBlock:(NSDictionary *)enc;
// Host side, main queue: install derived keys (send = h2c,
// recv = c2h) after enc-hello has been enqueued plaintext.
- (void)installEncryptionSendKey:(NSData *)sendKey
                         recvKey:(NSData *)recvKey
                            auth:(NSString *)auth;
- (void)markPlaintext;
// Reader thread: open one enc frame (counter must strictly
// increase). Returns the inner packet, nil = fatal.
- (NSDictionary *)decryptEncPacket:(NSDictionary *)packet;
// Reader thread: feed one chunk frame; returns the reassembled
// inner packet when complete, nil while pending, and sets
// *fatal on abuse (oversize/over-count/malformed).
- (NSDictionary *)reassembleChunkPacket:(NSDictionary *)packet
                                  fatal:(BOOL *)fatal;
- (instancetype)initWithFD:(int)fd remoteAddress:(NSString *)remoteAddress;
// Queues one JSON line for async sending. Returns NO when closed,
// oversize, or the 4MB backlog cap is hit (onBackpressure fires).
- (BOOL)enqueueDictionary:(NSDictionary *)dict;
// Enqueue an already-serialised line (broadcasts serialise once).
- (BOOL)enqueueLineData:(NSData *)line;
- (void)close;           // immediate (shutdown now, fd closed on queue)
- (void)closeAfterFlush; // flush queued lines, then close (2s cap)
// Reader-thread token buckets for inbound packets (msg/peers and
// ping are limited separately; both sides of the room).
- (BOOL)consumeMessageToken;
- (BOOL)consumePingToken;
@end

@implementation HSLANConnection {
    int _fd;
    BOOL _closed;
    NSString *_remoteAddress;
    NSString *_peerID;
    NSString *_peerName;
    BOOL _authed;
    NSTimeInterval _lastSeen;
    NSUInteger _joinGeneration;
    void (^_onBackpressure)(HSLANConnection *conn);
    void (^_onWriteError)(HSLANConnection *conn);
    dispatch_queue_t _writeQueue;
    NSLock *_lock;
    NSUInteger _queuedBytes;
    BOOL _closing;
    double _msgTokens;
    NSTimeInterval _msgLastRefill;
    double _pingTokens;
    NSTimeInterval _pingLastRefill;
    // LAN v2 (keys/counters guarded by _lock; chunk assemblies
    // are reader-thread only; pending handshake is written on
    // main before hello and consumed once by the reader).
    NSData *_sendKey;
    NSData *_recvKey;
    uint64_t _sendCounter;
    int64_t _recvCounter;
    BOOL _encActive;
    NSString *_authLevel;
    BOOL _chunkEnabled;
    NSArray<NSString *> *_peerCaps;
    SecKeyRef _pendingPriv;
    NSData *_pendingNonce;
    NSData *_pendingSecret;
    NSString *_pendingAuth;
    NSMutableDictionary<NSString *, NSMutableDictionary *>
        *_chunkAssemblies;
    uint64_t _chunkCounter;
}
@synthesize fd = _fd, closed = _closed, remoteAddress = _remoteAddress, peerID = _peerID, peerName = _peerName, authed = _authed, lastSeen = _lastSeen, joinGeneration = _joinGeneration, onBackpressure = _onBackpressure, onWriteError = _onWriteError, chunkEnabled = _chunkEnabled, peerCaps = _peerCaps;
- (instancetype)initWithFD:(int)fd remoteAddress:(NSString *)remoteAddress {
    if ((self = [super init])) {
        _fd = fd;
        _remoteAddress = [remoteAddress copy] ?: @"";
        _lastSeen = NSDate.date.timeIntervalSince1970;
        _lock = [[NSLock alloc] init];
        _writeQueue = dispatch_queue_create(
            "com.mystar.stardock.lan.write", DISPATCH_QUEUE_SERIAL);
        _msgTokens = kLANMsgBurst;
        _msgLastRefill = _lastSeen;
        _pingTokens = 4;
        _pingLastRefill = _lastSeen;
        _recvCounter = 0;
        _chunkAssemblies = [NSMutableDictionary dictionary];
        int one = 1;
        setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, sizeof(one));
        // A peer that never reads must not pin the write queue in
        // send() forever; close() shutdown is the other wake-up.
        struct timeval sndTimeout = {.tv_sec = 10, .tv_usec = 0};
        setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &sndTimeout,
                   sizeof(sndTimeout));
    }
    return self;
}
- (int)fd {
    [_lock lock];
    int fd = _fd;
    [_lock unlock];
    return fd;
}
- (BOOL)closed {
    [_lock lock];
    BOOL closed = _closed;
    [_lock unlock];
    return closed;
}
- (NSTimeInterval)lastSeen {
    [_lock lock];
    NSTimeInterval seen = _lastSeen;
    [_lock unlock];
    return seen;
}
- (void)setLastSeen:(NSTimeInterval)lastSeen {
    [_lock lock];
    _lastSeen = lastSeen;
    [_lock unlock];
}
- (NSString *)authLevel {
    [_lock lock];
    NSString *auth = _authLevel;
    [_lock unlock];
    return auth;
}
- (BOOL)encActive {
    [_lock lock];
    BOOL active = _encActive;
    [_lock unlock];
    return active;
}
- (NSDictionary *)prepareClientHandshakeWithSecret:(NSData *)secret
                                              auth:(NSString *)auth {
    SecKeyRef priv = NULL;
    NSData *pub = nil;
    if (!HSLANGenerateEphemeral(&priv, &pub)) return nil;
    [_lock lock];
    if (_pendingPriv) CFRelease(_pendingPriv);
    _pendingPriv = priv;
    _pendingNonce = HSLANRandomData(16);
    _pendingSecret = secret.length == 16 ? secret : nil;
    _pendingAuth = [auth copy] ?: @"none";
    NSData *nonce = _pendingNonce;
    [_lock unlock];
    self.proofClientNonceB64 =
        [nonce base64EncodedStringWithOptions:0];
    self.proofHostNonceB64 = nil;
    self.proofAckSent = NO;
    return HSLANEncBlock(pub, nonce, auth ?: @"none");
}
- (BOOL)completeClientHandshakeWithEncBlock:(NSDictionary *)enc {
    [_lock lock];
    SecKeyRef priv = _pendingPriv;
    _pendingPriv = NULL;
    NSData *clientNonce = _pendingNonce;
    NSData *secret = _pendingSecret;
    NSString *auth = _pendingAuth;
    _pendingNonce = nil;
    _pendingSecret = nil;
    _pendingAuth = nil;
    BOOL already = _encActive;
    [_lock unlock];
    if (!priv || already || !clientNonce) {
        if (priv) CFRelease(priv);
        return NO;
    }
    // The host must echo the auth level it actually used: a QR
    // join whose host answers "code" did not mix the secret
    // (downgrade / wrong room), and vice versa.
    if (![enc[@"auth"] isEqualToString:auth]) {
        CFRelease(priv);
        return NO;
    }
    NSData *shared = HSLANECDHSharedSecret(priv, enc[@"eph"]);
    CFRelease(priv);
    NSData *psk = [auth isEqualToString:@"qr"] ? secret : nil;
    NSData *c2h = nil, *h2c = nil;
    if (!shared ||
        !HSLANDeriveSessionKeys(shared, psk, clientNonce,
                                enc[@"nonce"], &c2h, &h2c))
        return NO;
    self.proofHostNonceB64 =
        [enc[@"nonce"] base64EncodedStringWithOptions:0];
    [self installEncryptionSendKey:c2h recvKey:h2c auth:auth];
    return YES;
}
- (void)installEncryptionSendKey:(NSData *)sendKey
                         recvKey:(NSData *)recvKey
                            auth:(NSString *)auth {
    [_lock lock];
    _sendKey = [sendKey copy];
    _recvKey = [recvKey copy];
    _sendCounter = 0;
    _recvCounter = 0;
    _encActive = YES;
    _authLevel = [auth copy];
    [_lock unlock];
}
- (void)markPlaintext {
    [_lock lock];
    if (!_encActive) _authLevel = @"plain";
    [_lock unlock];
}
- (NSDictionary *)decryptEncPacket:(NSDictionary *)packet {
    id nValue = packet[@"n"];
    if (![nValue isKindOfClass:NSNumber.class]) return nil;
    double nDouble = [nValue doubleValue];
    if (nDouble < 0 || nDouble > 9007199254740991.0 ||
        nDouble != floor(nDouble))
        return nil;
    uint64_t counter = [nValue unsignedLongLongValue];
    [_lock lock];
    NSData *key = _recvKey;
    BOOL active = _encActive;
    int64_t last = _recvCounter;
    [_lock unlock];
    if (!active || !key || (int64_t)counter <= last) return nil;
    NSData *plain = HSLANOpenFrame(key, counter, packet[@"d"]);
    if (!plain || !HSLANJSONDepthOK(plain, 100)) return nil;
    id inner = [NSJSONSerialization JSONObjectWithData:plain
                                               options:0 error:nil];
    if (![inner isKindOfClass:NSDictionary.class] ||
        ![inner[@"t"] isKindOfClass:NSString.class])
        return nil;
    [_lock lock];
    if ((int64_t)counter > _recvCounter)
        _recvCounter = (int64_t)counter;
    [_lock unlock];
    return inner;
}
- (NSDictionary *)reassembleChunkPacket:(NSDictionary *)packet
                                  fatal:(BOOL *)fatal {
    *fatal = NO;
    NSString *cid = [packet[@"id"] isKindOfClass:NSString.class]
        ? packet[@"id"] : nil;
    id idxValue = packet[@"idx"];
    id totalValue = packet[@"total"];
    NSString *dataText =
        [packet[@"data"] isKindOfClass:NSString.class]
            ? packet[@"data"] : nil;
    if (!cid.length || cid.length > 64 ||
        ![idxValue isKindOfClass:NSNumber.class] ||
        ![totalValue isKindOfClass:NSNumber.class] ||
        !dataText.length || dataText.length > 200 * 1024) {
        *fatal = YES;
        return nil;
    }
    NSInteger idx = [idxValue integerValue];
    NSInteger total = [totalValue integerValue];
    if (total < 1 || total > (NSInteger)kLANMaxChunksPerPacket ||
        idx < 0 || idx >= total) {
        *fatal = YES;
        return nil;
    }
    NSData *slice = [[NSData alloc]
        initWithBase64EncodedString:dataText options:0];
    if (!slice.length || slice.length > kLANChunkSliceBytes + 1024) {
        *fatal = YES;
        return nil;
    }
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    // Expire stale assemblies so abandoned chunks cannot pin
    // memory; cap concurrent assemblies per connection.
    NSMutableArray *stale = [NSMutableArray array];
    for (NSString *key in _chunkAssemblies) {
        if (now - [_chunkAssemblies[key][@"created"] doubleValue] > 30)
            [stale addObject:key];
    }
    [_chunkAssemblies removeObjectsForKeys:stale];
    NSMutableDictionary *assembly = _chunkAssemblies[cid];
    if (!assembly) {
        if (_chunkAssemblies.count >= 4) {
            *fatal = YES;
            return nil;
        }
        assembly = [@{@"total": @(total),
                      @"parts": [NSMutableDictionary dictionary],
                      @"bytes": @0,
                      @"created": @(now)} mutableCopy];
        _chunkAssemblies[cid] = assembly;
    }
    if ([assembly[@"total"] integerValue] != total) {
        *fatal = YES;
        return nil;
    }
    NSMutableDictionary *parts = assembly[@"parts"];
    if (!parts[@(idx)]) {
        NSUInteger bytes = [assembly[@"bytes"] unsignedIntegerValue] +
            slice.length;
        if (bytes > kLANMaxChunkedPacket) {
            [_chunkAssemblies removeObjectForKey:cid];
            *fatal = YES;
            return nil;
        }
        parts[@(idx)] = slice;
        assembly[@"bytes"] = @(bytes);
    }
    if ((NSInteger)parts.count < total) return nil;
    NSMutableData *whole = [NSMutableData data];
    for (NSInteger i = 0; i < total; i++) {
        NSData *part = parts[@(i)];
        if (!part) return nil; // cannot happen, count checked
        [whole appendData:part];
    }
    [_chunkAssemblies removeObjectForKey:cid];
    if (!HSLANJSONDepthOK(whole, 100)) {
        *fatal = YES;
        return nil;
    }
    id inner = [NSJSONSerialization JSONObjectWithData:whole
                                               options:0 error:nil];
    NSString *innerType = [inner isKindOfClass:NSDictionary.class]
        ? inner[@"t"] : nil;
    if (![innerType isKindOfClass:NSString.class] ||
        [innerType isEqualToString:@"chunk"] ||
        [innerType isEqualToString:@"enc"]) {
        *fatal = YES; // no nested chunk/enc wrapping
        return nil;
    }
    return inner;
}
// Enqueue one already-serialised packet JSON, applying chunk
// splitting (oversize + negotiated) and enc sealing. Counter
// assignment and write-queue order are atomic under _lock so
// frames can never reach the wire out of counter order.
- (BOOL)enqueuePacketData:(NSData *)json {
    if (!json.length || json.length > kLANMaxChunkedPacket)
        return NO;
    if (json.length > kLANChunkThreshold && self.chunkEnabled) {
        NSUInteger total = (json.length + kLANChunkSliceBytes - 1) /
            kLANChunkSliceBytes;
        if (total > kLANMaxChunksPerPacket) return NO;
        [_lock lock];
        uint64_t chunkID = ++_chunkCounter;
        [_lock unlock];
        NSString *cid = [NSString stringWithFormat:@"c%llu-%u",
            (unsigned long long)chunkID, arc4random()];
        BOOL ok = YES;
        for (NSUInteger i = 0; i < total; i++) {
            NSUInteger off = i * kLANChunkSliceBytes;
            NSUInteger len = MIN(kLANChunkSliceBytes,
                                 json.length - off);
            NSData *slice = [json subdataWithRange:
                NSMakeRange(off, len)];
            NSDictionary *chunk = @{
                @"t": @"chunk", @"id": cid,
                @"idx": @(i), @"total": @(total),
                @"data": [slice base64EncodedStringWithOptions:0],
            };
            NSData *chunkJSON = HSLANJSONData(chunk, kLANMaxLine);
            if (!chunkJSON ||
                ![self enqueueWirePacketData:chunkJSON])
                ok = NO;
        }
        return ok;
    }
    return [self enqueueWirePacketData:json];
}
- (BOOL)enqueueWirePacketData:(NSData *)json {
    [_lock lock];
    if (_encActive) {
        // Sealed frame must still fit one line; without the
        // chunk cap an oversize packet simply cannot go out.
        NSUInteger sealedLen = 12 + json.length + 16;
        NSUInteger frameLen = (sealedLen + 2) / 3 * 4 + 64;
        if (frameLen > kLANMaxLine) {
            [_lock unlock];
            return NO;
        }
        NSDictionary *frame = HSLANSealFrame(_sendKey,
                                             _sendCounter + 1, json);
        NSData *line = frame ? HSLANJSONLine(frame) : nil;
        if (!line) {
            [_lock unlock];
            return NO;
        }
        _sendCounter++;
        BOOL backpressure = NO;
        BOOL ok = [self enqueueRawLineLocked:line
                                backpressure:&backpressure];
        [_lock unlock];
        if (backpressure) [self fireBackpressure];
        return ok;
    }
    if (json.length > kLANMaxLine) {
        [_lock unlock];
        return NO;
    }
    NSMutableData *line = [json mutableCopy];
    [line appendBytes:"\n" length:1];
    BOOL backpressure = NO;
    BOOL ok = [self enqueueRawLineLocked:line
                            backpressure:&backpressure];
    [_lock unlock];
    if (backpressure) [self fireBackpressure];
    return ok;
}
- (void)fireBackpressure {
    void (^handler)(HSLANConnection *) = self.onBackpressure;
    if (handler) {
        dispatch_async(dispatch_get_main_queue(), ^{ handler(self); });
    }
}
// _lock must be held. Returns NO when closed/closing/backlog.
- (BOOL)enqueueRawLineLocked:(NSData *)line
                backpressure:(BOOL *)backpressure {
    *backpressure = NO;
    if (_closed || _closing || _fd < 0) return NO;
    if (_queuedBytes + line.length > kLANMaxWriteBacklog) {
        *backpressure = YES;
        return NO;
    }
    _queuedBytes += line.length;
    dispatch_async(_writeQueue, ^{ [self writeLine:line]; });
    return YES;
}
- (BOOL)enqueueDictionary:(NSDictionary *)dict {
    if (!dict) return NO;
    return [self enqueuePacketData:
        HSLANJSONData(dict, kLANMaxChunkedPacket)];
}
- (BOOL)enqueueLineData:(NSData *)line {
    if (!line.length) return NO;
    // Callers hand over a serialised JSON line; route it through
    // the same chunk/enc pipeline as enqueueDictionary: so a
    // broadcast serialised once still seals per connection.
    NSData *json = line;
    if (((const uint8_t *)line.bytes)[line.length - 1] == '\n')
        json = [line subdataWithRange:
            NSMakeRange(0, line.length - 1)];
    return [self enqueuePacketData:json];
}
- (void)writeLine:(NSData *)line {
    [_lock lock];
    BOOL closed = _closed;
    int fd = _fd;
    [_lock unlock];
    BOOL ok = !closed && fd >= 0;
    if (ok) {
        const uint8_t *bytes = line.bytes;
        NSUInteger left = line.length;
        while (left > 0) {
            ssize_t n = send(fd, bytes, left, 0);
            if (n <= 0) {
                if (errno == EINTR) continue;
                ok = NO;
                break;
            }
            bytes += n;
            left -= (NSUInteger)n;
        }
    }
    [_lock lock];
    _queuedBytes -= MIN(_queuedBytes, line.length);
    BOOL wasClosed = _closed;
    [_lock unlock];
    if (!ok && !wasClosed) {
        void (^handler)(HSLANConnection *) = self.onWriteError;
        if (handler) {
            dispatch_async(dispatch_get_main_queue(), ^{ handler(self); });
        }
    }
}
- (void)close {
    [_lock lock];
    if (_closed) {
        [_lock unlock];
        return;
    }
    _closed = YES;
    int fd = _fd;
    [_lock unlock];
    if (fd >= 0) {
        shutdown(fd, SHUT_RDWR); // wakes reader + blocked writer
        dispatch_async(_writeQueue, ^{
            [_lock lock];
            BOOL mine = (_fd == fd);
            if (mine) _fd = -1;
            [_lock unlock];
            if (mine) close(fd);
        });
    }
}
- (void)closeAfterFlush {
    [_lock lock];
    if (_closed || _closing) {
        [_lock unlock];
        return;
    }
    _closing = YES;
    [_lock unlock];
    dispatch_async(_writeQueue, ^{ [self close]; });
    // A peer that never reads must not pin the socket forever.
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(2 * NSEC_PER_SEC)),
                   dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        [self close];
    });
}
- (BOOL)consumeMessageToken {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    double elapsed = MAX(0, now - _msgLastRefill);
    _msgLastRefill = now;
    _msgTokens = MIN(kLANMsgBurst,
                     _msgTokens + elapsed * kLANMsgRatePerSecond);
    if (_msgTokens < 1.0) return NO;
    _msgTokens -= 1.0;
    return YES;
}
// Heartbeat is one ping per 10s; 2/s sustained (burst 4) is ample
// and stops ping->pong amplification floods.
- (BOOL)consumePingToken {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    double elapsed = MAX(0, now - _pingLastRefill);
    _pingLastRefill = now;
    _pingTokens = MIN(4.0, _pingTokens + elapsed * 2.0);
    if (_pingTokens < 1.0) return NO;
    _pingTokens -= 1.0;
    return YES;
}
- (void)dealloc {
    if (_pendingPriv) CFRelease(_pendingPriv);
    // Unified close: shutdown first so a reader still holding the
    // raw fd number wakes instead of reading a recycled socket.
    [_lock lock];
    int fd = _fd;
    _fd = -1;
    _closed = YES;
    [_lock unlock];
    if (fd >= 0) {
        shutdown(fd, SHUT_RDWR);
        close(fd);
    }
}
@end

#pragma mark - Manager

@interface HSLANManager () <NSNetServiceDelegate, NSNetServiceBrowserDelegate>
@property (nonatomic, copy, readwrite) NSString *state;
@property (nonatomic, assign, readwrite) BOOL isHost;
@property (nonatomic, copy, readwrite) NSString *pairingCode;
@property (nonatomic, copy, readwrite) NSString *roomName;
@property (nonatomic, copy, readwrite) NSString *selfID;
@property (nonatomic, copy, readwrite) NSString *selfName;
@property (nonatomic, copy, readwrite) NSString *lastError;
@property (nonatomic, copy, readwrite) NSArray<NSDictionary *> *peers;
@property (nonatomic, copy, readwrite) NSArray<NSDictionary *> *discoveredRooms;
@property (nonatomic, assign, readwrite) BOOL browsing;
@property (nonatomic, assign, readwrite) NSInteger hostPort;
- (NSString *)shortID;
- (int)connectToAddress:(NSData *)address timeout:(NSTimeInterval)timeout;
- (void)handleHostPacket:(NSDictionary *)packet
              fromClient:(HSLANConnection *)conn
                    type:(NSString *)type;
- (void)rejectClient:(HSLANConnection *)conn reason:(NSString *)reason;
- (void)dropClient:(HSLANConnection *)conn keepSeat:(BOOL)keepSeat;
- (void)broadcastPeers;
// Admit a proof-pending member (first valid sealed frame; for
// device-proof joins that frame must be enc-ack+deviceProof)
// and the bounded spectator-delay delivery path for host msgs.
- (void)admitPendingClient:(HSLANConnection *)conn
               proofPacket:(NSDictionary *)proofPacket;
- (BOOL)enqueueMsg:(NSDictionary *)packet
          toClient:(HSLANConnection *)conn
          loggedAt:(NSTimeInterval)loggedAt;
- (void)clearDelayedQueue:(HSLANConnection *)conn;
- (void)recordCodeFailureForIP:(NSString *)ip;
- (BOOL)denyJoinRequest:(NSString *)requestId
          recordFailure:(BOOL)recordFailure;
@end

@implementation HSLANManager {
    NSString *_state;
    BOOL _isHost;
    NSString *_pairingCode;
    NSString *_roomName;
    NSString *_selfID;
    NSString *_selfName;
    NSString *_lastError;
    NSArray<NSDictionary *> *_peers;
    NSArray<NSDictionary *> *_discoveredRooms;
    BOOL _browsing;
    void (^_onMessage)(NSDictionary *detail);
    void (^_onState)(NSDictionary *state);
    void (^_onEvent)(NSDictionary *event);
    int _listenFD;
    NSInteger _listenPort;
    NSNetService *_publishedService;
    NSNetServiceBrowser *_browser;
    NSMutableDictionary<NSString *, NSNetService *> *_servicesByName;
    NSMutableArray<HSLANConnection *> *_clients; // host side
    HSLANConnection *_hostConnection;            // client side
    NSTimer *_heartbeat;
    NSString *_joinCode;
    NSString *_pendingRoomName;
    BOOL _joinViaDirect; // v3.8: manual/QR/deep-link dial, for errors
    // Host side: peerID -> {token, name, awaySince} resume seats.
    NSMutableDictionary<NSString *, NSMutableDictionary *> *_seats;
    // Host side: source IP -> {count, cooldownUntil} code failures.
    NSMutableDictionary<NSString *, NSMutableDictionary *> *_codeFailures;
    // Client side reconnect session (saved at join, cleared on
    // intentional disconnect / host_left / give-up).
    NSData *_joinAddress;
    NSString *_resumeToken;
    NSMutableArray<NSDictionary *> *_pendingSends;
    BOOL _intentionalDisconnect;
    BOOL _hasConnected;
    BOOL _awaitingWelcome;
    NSInteger _reconnectAttempt;
    NSTimeInterval _reconnectDeadline;
    NSUInteger _reconnectGeneration;
    NSUInteger _listenGeneration;   // invalidates stale accept loops
    NSInteger _pendingAccepts;      // atomic; bounds main-queue pile-up
    BOOL _roomsRefreshScheduled;
    NSTimeInterval _backgroundedAt;
    // LAN v2 session state.
    NSData *_hostSecret;   // host: 128-bit QR secret, per room
    NSData *_joinSecret;   // client: secret from QR/deep link
    NSString *_joinAuth;   // client: qr / code / none
    NSArray<NSString *> *_hostCaps; // client: negotiated caps
    uint64_t _hostSeq;     // host: last assigned msg seq
    NSMutableArray<NSDictionary *> *_replayLog; // {seq,packet,bytes}
    NSUInteger _replayLogBytes;
    uint64_t _lastSeq;     // client: highest host seq delivered
    // Social caps state.
    BOOL _allowApprove;
    NSString *_selfRole;
    NSString *_roomTemplate;
    BOOL _joinApprove;
    NSString *_joinRole;
    NSMutableDictionary<NSString *, NSDictionary *>
        *_pendingApprovals; // requestId -> {conn, packet, fingerprint}
    NSMutableSet<NSString *> *_trustedDevices;
    NSMutableSet<NSString *> *_blockedDevices;
    NSUInteger _delayedTotalBytes; // spectator-delay global budget
}

@synthesize state = _state, isHost = _isHost, pairingCode = _pairingCode, roomName = _roomName, selfID = _selfID, selfName = _selfName, lastError = _lastError, peers = _peers, discoveredRooms = _discoveredRooms, browsing = _browsing, onMessage = _onMessage, onState = _onState, onEvent = _onEvent;
+ (instancetype)sharedManager {
    static HSLANManager *manager;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ manager = [[HSLANManager alloc] init]; });
    return manager;
}
- (instancetype)init {
    if ((self = [super init])) {
        _state = @"idle";
        _listenFD = -1;
        _clients = [NSMutableArray array];
        _servicesByName = [NSMutableDictionary dictionary];
        _seats = [NSMutableDictionary dictionary];
        _codeFailures = [NSMutableDictionary dictionary];
        _replayLog = [NSMutableArray array];
        _pendingSends = [NSMutableArray array];
        _peers = @[];
        _discoveredRooms = @[];
        NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
        NSString *storedID = [defaults stringForKey:@"lan.selfID"];
        if (storedID.length < 8) {
            storedID = NSUUID.UUID.UUIDString.lowercaseString;
            [defaults setObject:storedID forKey:@"lan.selfID"];
        }
        _selfID = storedID;
        NSString *storedName = [defaults stringForKey:@"lan.name"];
        if (storedName.length) {
            _selfName = HSLANSanitized(storedName, kLANMaxNameLength);
        } else {
            NSString *device = UIDevice.currentDevice.name ?: @"StarDock";
            // iOS 16+ returns a generic model name without an
            // entitlement; append the short id so peers differ.
            if ([device isEqualToString:@"iPhone"] ||
                [device isEqualToString:@"iPad"]) {
                device = [NSString stringWithFormat:@"%@-%@",
                    device, [self shortID]];
            }
            _selfName = HSLANSanitized(device, kLANMaxNameLength);
        }
        if (!_selfName.length) _selfName = @"StarDock";
        NSNotificationCenter *nc = NSNotificationCenter.defaultCenter;
        [nc addObserver:self selector:@selector(appDidEnterBackground)
                   name:UIApplicationDidEnterBackgroundNotification
                 object:nil];
        [nc addObserver:self selector:@selector(appWillEnterForeground)
                   name:UIApplicationWillEnterForegroundNotification
                 object:nil];
    }
    return self;
}
// Backgrounding suspends sockets/timers; without rebasing, every
// member looks dead (>30s) the moment the app returns and gets
// batch-kicked. Pause the heartbeat in background and refresh the
// lastSeen baseline (and seat away clocks) on return.
- (void)appDidEnterBackground {
    _backgroundedAt = NSDate.date.timeIntervalSince1970;
    [self stopHeartbeat];
}
- (void)appWillEnterForeground {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    NSTimeInterval away = _backgroundedAt > 0 ? now - _backgroundedAt : 0;
    _backgroundedAt = 0;
    for (HSLANConnection *conn in [_clients copy])
        if (!conn.closed) conn.lastSeen = now;
    if (_hostConnection && !_hostConnection.closed)
        _hostConnection.lastSeen = now;
    if (away > 0) {
        for (NSString *pid in _seats) {
            NSTimeInterval since =
                [_seats[pid][@"awaySince"] doubleValue];
            if (since > 0) _seats[pid][@"awaySince"] = @(since + away);
        }
    }
    if ([self.state isEqualToString:@"hosting"] ||
        [self.state isEqualToString:@"connected"])
        [self startHeartbeat];
    if (_browser) { // discovery registrations go stale in background
        [self stopBrowsing];
        [self startBrowsing];
    }
}
- (NSString *)shortID {
    NSString *compact = [self.selfID
        stringByReplacingOccurrencesOfString:@"-" withString:@""];
    return compact.length >= 6 ? [compact substringToIndex:6] : compact;
}
- (BOOL)reconnecting {
    return [self.state isEqualToString:@"reconnecting"];
}
- (NSInteger)listenPort {
    return _listenPort;
}
// hostPort (v3.8 name) and listenPort are the same listener port;
// one storage so the two APIs can never disagree.
- (NSInteger)hostPort {
    return _listenPort;
}
- (void)setHostPort:(NSInteger)hostPort {
    _listenPort = hostPort;
}
// JS API contract (protocol section 6): the canonical shape is
// {connected, role:'host'|'peer'|'none', room, selfId, peerCount,
// reconnecting}; the legacy fields (state/isHost/selfName/peers/
// code/error) ride along for one compatibility cycle.
- (BOOL)encryptionOnly {
    return [NSUserDefaults.standardUserDefaults
        boolForKey:@"lan.encryptionOnly"];
}
- (void)setEncryptionOnly:(BOOL)encryptionOnly {
    [NSUserDefaults.standardUserDefaults setBool:encryptionOnly
                                          forKey:@"lan.encryptionOnly"];
    [self notifyState];
}
- (BOOL)allowApprove {
    return [NSUserDefaults.standardUserDefaults
        boolForKey:@"lan.allowApprove"];
}
- (void)setAllowApprove:(BOOL)allowApprove {
    _allowApprove = allowApprove;
    [NSUserDefaults.standardUserDefaults setBool:allowApprove
                                          forKey:@"lan.allowApprove"];
    if (!allowApprove) {
        for (NSString *rid in [_pendingApprovals.allKeys copy])
            [self denyJoinRequest:rid recordFailure:NO];
    }
    [self notifyState];
}
- (NSString *)selfRole {
    return self.isHost ? @"player" : (_selfRole ?: @"player");
}
- (NSString *)roomTemplate { return _roomTemplate; }
- (void)setRoomTemplate:(NSString *)roomTemplate {
    _roomTemplate = [roomTemplate copy];
}
- (NSMutableSet<NSString *> *)sanitizedTrustSet:(NSString *)key {
    NSArray *saved = [NSUserDefaults.standardUserDefaults
        arrayForKey:key];
    NSMutableSet *set = [NSMutableSet set];
    for (id entry in saved ?: @[]) {
        if ([entry isKindOfClass:NSString.class] &&
            [entry length] && [entry length] <= 64 &&
            set.count < kLANMaxTrustEntries)
            [set addObject:entry];
    }
    return set;
}
- (NSMutableSet<NSString *> *)trustedSet {
    if (!_trustedDevices)
        _trustedDevices =
            [self sanitizedTrustSet:@"lan.trustedDevices"];
    return _trustedDevices;
}
- (NSMutableSet<NSString *> *)blockedSet {
    if (!_blockedDevices)
        _blockedDevices =
            [self sanitizedTrustSet:@"lan.blockedDevices"];
    return _blockedDevices;
}
- (void)persistTrustSets {
    [NSUserDefaults.standardUserDefaults
        setObject:self.trustedSet.allObjects
           forKey:@"lan.trustedDevices"];
    [NSUserDefaults.standardUserDefaults
        setObject:self.blockedSet.allObjects
           forKey:@"lan.blockedDevices"];
}
- (BOOL)approveJoinRequest:(NSString *)requestId trust:(BOOL)trust {
    NSDictionary *pend = _pendingApprovals[requestId];
    if (!pend || !self.isHost) return NO;
    HSLANConnection *conn = pend[@"conn"];
    // Re-check at decision time: the device may have been
    // blocked, approval switched off, or the socket may have
    // died while the request sat in front of the host.
    if (!self.allowApprove || conn.closed ||
        ![_clients containsObject:conn] ||
        [self.blockedSet containsObject:pend[@"fingerprint"]] ||
        [self.blockedSet containsObject:pend[@"legacyFingerprint"]]) {
        [self denyJoinRequest:requestId recordFailure:NO];
        return NO;
    }
    [_pendingApprovals removeObjectForKey:requestId];
    conn.approvalPending = NO;
    // "Trust this device" persists only after the enc-ack
    // deviceProof verifies (admitPendingClient:); trusting a
    // merely claimed fingerprint would re-open impersonation.
    // Legacy unverified peers are admitted once, never trusted.
    conn.registerTrustAfterProof =
        trust && HSLANBoolValue(pend[@"proofRequired"]);
    [_codeFailures removeObjectForKey:conn.remoteAddress ?: @""];
    conn.approvedJoin = YES;
    conn.trust = @"approve";
    [self handleHostPacket:pend[@"packet"] fromClient:conn
                      type:@"hello"];
    return YES;
}
- (BOOL)denyJoinRequest:(NSString *)requestId {
    return [self denyJoinRequest:requestId recordFailure:YES];
}
- (BOOL)denyJoinRequest:(NSString *)requestId
          recordFailure:(BOOL)recordFailure {
    NSDictionary *pend = _pendingApprovals[requestId];
    if (!pend) return NO;
    [_pendingApprovals removeObjectForKey:requestId];
    HSLANConnection *conn = pend[@"conn"];
    conn.approvalPending = NO;
    // Denied/timed-out approval requests count toward the same
    // per-IP limiter as bad codes: prompt-spam cannot bypass
    // the pairing-code rate limit by switching to approve.
    if (recordFailure)
        [self recordCodeFailureForIP:conn.remoteAddress];
    [self rejectClient:conn reason:@"approval_denied"];
    return YES;
}
- (BOOL)blockDeviceFingerprint:(NSString *)fingerprint {
    if (!fingerprint.length || fingerprint.length > 64) return NO;
    if (self.blockedSet.count >= kLANMaxTrustEntries &&
        ![self.blockedSet containsObject:fingerprint])
        return NO;
    [self.blockedSet addObject:fingerprint];
    [self.trustedSet removeObject:fingerprint];
    [self persistTrustSets];
    for (NSString *rid in [_pendingApprovals.allKeys copy]) {
        NSDictionary *pend = _pendingApprovals[rid];
        if ([pend[@"fingerprint"] isEqualToString:fingerprint] ||
            [pend[@"legacyFingerprint"]
                isEqualToString:fingerprint])
            [self denyJoinRequest:rid recordFailure:NO];
    }
    // Drop live and proof-pending connections, and erase any
    // retained resume seat bound to this device so a blocked
    // device cannot walk back in on its old token.
    for (HSLANConnection *conn in [_clients copy]) {
        if ([conn.fingerprint isEqualToString:fingerprint] ||
            [conn.legacyFingerprint isEqualToString:fingerprint])
            [self dropClient:conn keepSeat:NO];
    }
    NSMutableArray *seats = [NSMutableArray array];
    for (NSString *pid in _seats) {
        if ([_seats[pid][@"fingerprint"]
                isEqualToString:fingerprint])
            [seats addObject:pid];
    }
    if (seats.count) {
        [_seats removeObjectsForKeys:seats];
        if (self.isHost) [self broadcastPeers];
    }
    return YES;
}
- (BOOL)setRole:(NSString *)role forPeer:(NSString *)peerID {
    if (!self.isHost) return NO;
    for (HSLANConnection *conn in _clients) {
        if (conn.authed && [conn.peerID isEqualToString:peerID]) {
            conn.role = HSLANNormalizeRole(role);
            // The seat remembers the host-assigned role so a
            // resume cannot re-select a different one.
            if (_seats[peerID]) _seats[peerID][@"role"] = conn.role;
            [conn enqueueDictionary:@{@"t": @"role",
                                      @"role": conn.role}];
            [self broadcastPeers];
            return YES;
        }
    }
    return NO;
}
- (void)joinHostApprove:(NSString *)host
                   port:(NSInteger)port
               roomName:(NSString *)roomName
                   role:(NSString *)role {
    NSString *requested = HSLANNormalizeRole(role);
    _selfRole = requested;
    [self joinHost:host port:port code:@"0000" roomName:roomName
           secret:nil];
    // Armed after joinHost: prepareJoin resets stale approve/
    // role state from any previous join, and the hello is only
    // built once the async connect lands.
    if ([self.state isEqualToString:@"joining"]) {
        _joinApprove = YES;
        _joinRole = requested;
    }
}
// Weakest-link auth level of the live session (see HSLAN.h).
- (NSString *)encAuth {
    if (self.isHost) {
        NSString *weakest = nil;
        for (HSLANConnection *conn in _clients) {
            if (!conn.authed) continue;
            NSString *auth = conn.authLevel ?: @"plain";
            if ([auth isEqualToString:@"plain"]) return @"plain";
            if ([auth isEqualToString:@"code"] ||
                [auth isEqualToString:@"none"])
                weakest = auth;
            else if (!weakest)
                weakest = auth;
        }
        return weakest;
    }
    if (_hostConnection &&
        ([self.state isEqualToString:@"connected"] ||
         [self.state isEqualToString:@"joining"] ||
         self.reconnecting))
        return _hostConnection.authLevel;
    return nil;
}
- (BOOL)encrypted {
    NSString *auth = self.encAuth;
    return auth && ![auth isEqualToString:@"plain"];
}
- (NSDictionary *)stateDictionary {
    BOOL hosting = [self.state isEqualToString:@"hosting"];
    BOOL connected = hosting ||
        [self.state isEqualToString:@"connected"];
    NSString *role = hosting ? @"host"
        : (connected || [self.state isEqualToString:@"joining"] ||
           self.reconnecting) ? @"peer" : @"none";
    NSMutableDictionary *dict = [@{
        @"connected": @(connected),
        @"role": role,
        @"room": self.roomName ?: @"",
        @"selfId": self.selfID ?: @"",
        @"peerCount": @(self.peers.count),
        @"reconnecting": @(self.reconnecting),
        @"state": self.state ?: @"idle",
        @"isHost": @(self.isHost),
        @"selfName": self.selfName ?: @"",
        @"peers": self.peers ?: @[],
    } mutableCopy];
    if (self.isHost && self.pairingCode) dict[@"code"] = self.pairingCode;
    if (self.lastError) dict[@"error"] = self.lastError;
    // LAN v2: pages can label the session exactly like the
    // native panel (qr verified / code unverified / plain).
    dict[@"encrypted"] = @(self.encrypted);
    dict[@"encAuth"] = self.encAuth ?: [NSNull null];
    dict[@"encMode"] = self.encAuth ?: [NSNull null];
    dict[@"auth"] = self.encAuth ?: [NSNull null];
    dict[@"encOnly"] = @(self.encryptionOnly);
    dict[@"caps"] = HSLANCaps();
    dict[@"selfRole"] = self.selfRole;
    dict[@"template"] = _roomTemplate ?: [NSNull null];
    dict[@"allowApprove"] = @(self.allowApprove);
    return dict;
}
- (void)notifyState {
    [NSNotificationCenter.defaultCenter
        postNotificationName:HSLANStateChangedNotification object:self];
    if (self.onState) self.onState([self stateDictionary]);
}
- (void)setStateAndNotify:(NSString *)state {
    self.state = state;
    [self notifyState];
}
- (void)emitEvent:(NSDictionary *)event {
    if (self.onEvent) self.onEvent(event);
}
- (void)emitErrorCode:(NSString *)code message:(NSString *)message {
    [self emitEvent:@{@"kind": @"error", @"code": code,
                      @"error": code, @"message": message ?: code}];
}
- (void)failWith:(NSString *)message {
    self.lastError = message;
}
- (void)wireConnection:(HSLANConnection *)conn {
    __weak typeof(self) weakSelf = self;
    conn.onBackpressure = ^(HSLANConnection *c) {
        [weakSelf handleBackpressure:c];
    };
    conn.onWriteError = ^(HSLANConnection *c) {
        [weakSelf handleWriteError:c];
    };
}
- (void)handleBackpressure:(HSLANConnection *)conn {
    // One slow/dead member must not stall the room: drop only it.
    if (conn == _hostConnection) {
        [self connectionClosed:conn reason:@"write_error"];
    } else if ([_clients containsObject:conn]) {
        [self dropClient:conn keepSeat:YES];
    }
}
- (void)handleWriteError:(HSLANConnection *)conn {
    if (conn == _hostConnection) {
        [self connectionClosed:conn reason:@"write_error"];
    } else if ([_clients containsObject:conn]) {
        [self dropClient:conn keepSeat:YES];
    }
}

#pragma mark Local address (manual-join fallback)

- (NSString *)localIPAddress {
    struct ifaddrs *interfaces = NULL;
    if (getifaddrs(&interfaces) != 0) return nil;
    NSString *fallback = nil;
    NSString *result = nil;
    for (struct ifaddrs *ifa = interfaces; ifa; ifa = ifa->ifa_next) {
        if (!ifa->ifa_addr || ifa->ifa_addr->sa_family != AF_INET)
            continue;
        if (!(ifa->ifa_flags & IFF_UP) ||
            !(ifa->ifa_flags & IFF_RUNNING) ||
            (ifa->ifa_flags & IFF_LOOPBACK))
            continue;
        const struct sockaddr_in *sin =
            (const struct sockaddr_in *)ifa->ifa_addr;
        if (!HSLANIsPrivateIPv4(&sin->sin_addr)) continue;
        NSString *ip = HSLANIPString(ifa->ifa_addr);
        if (!ip.length) continue;
        NSString *name = ifa->ifa_name
            ? [NSString stringWithUTF8String:ifa->ifa_name] : @"";
        if ([name isEqualToString:@"en0"]) { result = ip; break; }
        if (!fallback) fallback = ip;
    }
    freeifaddrs(interfaces);
    return result ?: fallback;
}
- (NSString *)localAddress {
    NSString *ip = [self localIPAddress];
    if (!ip) return nil;
    if (self.isHost && _listenPort > 0)
        return [NSString stringWithFormat:@"%@:%ld", ip, (long)_listenPort];
    return ip;
}

#pragma mark Hosting

- (void)startHosting {
    if (![self.state isEqualToString:@"idle"]) return;
    [self stopBrowsing];
    self.lastError = nil;
    _intentionalDisconnect = NO;
    _hasConnected = NO;
    _awaitingWelcome = NO;
    _reconnectGeneration++;
    [_seats removeAllObjects];
    [_codeFailures removeAllObjects];
    [_pendingApprovals removeAllObjects];
    _delayedTotalBytes = 0;
    [_pendingSends removeAllObjects];
    _joinAddress = nil;
    _resumeToken = nil;
    _joinCode = nil;
    _joinSecret = nil;
    _joinAuth = nil;
    _joinApprove = NO;
    _joinRole = nil;
    _hostCaps = nil;
    _lastSeq = 0;
    _hostSeq = 0;
    [_replayLog removeAllObjects];
    _replayLogBytes = 0;
    _hostSecret = HSLANRandomData(16);
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) {
        [self failWith:L(@"创建房间失败，请重试")];
        [self notifyState];
        return;
    }
    int one = 1;
    setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = 0; // ephemeral; Bonjour + panel carry the port
    if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0 ||
        listen(fd, 16) != 0) {
        close(fd);
        [self failWith:L(@"创建房间失败，请重试")];
        [self notifyState];
        return;
    }
    socklen_t len = sizeof(addr);
    getsockname(fd, (struct sockaddr *)&addr, &len);
    int port = ntohs(addr.sin_port);
    _listenFD = fd;
    self.hostPort = port; // v3.8: shown for manual/QR direct join
    _listenPort = port;  // same listener, theirs name (kept in sync)
    self.isHost = YES;
    self.pairingCode = [NSString stringWithFormat:@"%04u",
        (unsigned)arc4random_uniform(10000)];
    self.roomName = self.selfName;
    [self refreshHostPeers];

    NSString *instance = [NSString stringWithFormat:@"StarDock-%@",
        [self shortID]];
    _publishedService = [[NSNetService alloc]
        initWithDomain:@"local." type:@"_stardock._tcp."
                  name:instance port:port];
    _publishedService.delegate = self;
    NSDictionary *txt = @{
        @"v": HSLANTXTData(@"1"),
        @"room": HSLANTXTData(HSLANSanitized(self.roomName, 48)),
        @"host": HSLANTXTData(HSLANSanitized(self.selfName, 48)),
        @"caps": HSLANTXTData([HSLANCaps()
            componentsJoinedByString:@","]),
    };
    NSMutableDictionary *txtMut = [txt mutableCopy];
    if (_roomTemplate.length)
        txtMut[@"tpl"] = HSLANTXTData(_roomTemplate);
    if (self.allowApprove) txtMut[@"approve"] = HSLANTXTData(@"1");
    txt = txtMut;
    [_publishedService setTXTRecordData:
        [NSNetService dataFromTXTRecordDictionary:txt]];
    [_publishedService publish];

    [self setStateAndNotify:@"hosting"];
    [self startHeartbeat];
    NSUInteger generation = ++_listenGeneration;
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        while (YES) {
            struct sockaddr_storage peer;
            socklen_t peerLen = sizeof(peer);
            int clientFD = accept(fd, (struct sockaddr *)&peer, &peerLen);
            HSLANManager *strongSelf = weakSelf;
            if (!strongSelf ||
                generation != strongSelf->_listenGeneration) {
                // Listener was torn down (fd may already be recycled
                // by a new room/DevPush): never hand this socket to
                // the manager.
                if (clientFD >= 0) close(clientFD);
                break;
            }
            if (clientFD < 0) {
                // Transient errors (interrupted, aborted connection,
                // fd exhaustion) must not silently kill hosting
                // while the UI still says "hosting".
                if (errno == EINTR || errno == ECONNABORTED) continue;
                if (errno == EMFILE || errno == ENFILE) {
                    [NSThread sleepForTimeInterval:0.2];
                    continue;
                }
                break; // listener closed on disconnect
            }
            // Bound pending accepts here, not on the main queue: a
            // connect flood cannot pile unbounded fds into main.
            NSInteger pending =
                __sync_add_and_fetch(&strongSelf->_pendingAccepts, 1);
            if (pending > kLANMaxConnections) {
                __sync_sub_and_fetch(&strongSelf->_pendingAccepts, 1);
                close(clientFD);
                continue;
            }
            NSString *remote = HSLANIPStringLen(
                (struct sockaddr *)&peer, peerLen);
            dispatch_async(dispatch_get_main_queue(), ^{
                __sync_sub_and_fetch(&strongSelf->_pendingAccepts, 1);
                if (generation != strongSelf->_listenGeneration) {
                    close(clientFD);
                    return;
                }
                [strongSelf acceptClientFD:clientFD remoteAddress:remote];
            });
        }
    });
}
- (void)acceptClientFD:(int)fd remoteAddress:(NSString *)remoteAddress {
    if (!self.isHost || [self.state isEqualToString:@"idle"]) {
        close(fd);
        return;
    }
    if ((NSInteger)_clients.count >= kLANMaxConnections) {
        close(fd);
        return;
    }
    HSLANConnection *conn = [[HSLANConnection alloc]
        initWithFD:fd remoteAddress:remoteAddress];
    [self wireConnection:conn];
    [_clients addObject:conn];
    [self readLoopForConnection:conn isHostSide:YES];
    // Absolute hello deadline: dripping bytes never resets it,
    // because nothing before a valid hello extends the timer.
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(kLANHelloTimeout * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        HSLANManager *strongSelf = weakSelf;
        // Approval-pending and proof-pending joins are governed
        // by their own 30s/10s timers, not the hello deadline.
        if (strongSelf && !conn.authed && !conn.closed &&
            !conn.approvalPending && !conn.proofPending &&
            [strongSelf->_clients containsObject:conn]) {
            [strongSelf dropClient:conn keepSeat:NO];
        }
    });
}
- (void)purgeExpiredSeats {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    NSMutableArray *expired = [NSMutableArray array];
    for (NSString *pid in _seats) {
        NSTimeInterval awaySince = [_seats[pid][@"awaySince"] doubleValue];
        if (awaySince > 0 && now - awaySince > kLANSeatRetention)
            [expired addObject:pid];
    }
    [_seats removeObjectsForKeys:expired];
}
- (void)refreshHostPeers {
    [self purgeExpiredSeats];
    NSMutableArray *peers = [NSMutableArray arrayWithObject:@{
        @"id": self.selfID, @"name": self.selfName, @"host": @YES,
        @"role": @"player", @"proofRequired": @NO,
        @"proofBound": @NO}];
    NSMutableSet *present = [NSMutableSet setWithObject:self.selfID];
    for (HSLANConnection *conn in _clients) {
        if (conn.authed && conn.peerID &&
            ![present containsObject:conn.peerID]) {
            [present addObject:conn.peerID];
            [peers addObject:@{@"id": conn.peerID,
                                @"name": conn.peerName ?: @"",
                                @"host": @NO,
                                @"auth": conn.authLevel ?: @"plain",
            @"role": conn.role ?: @"player",
            @"trust": conn.trust ?: @"code",
            @"template": _roomTemplate ?: [NSNull null],
                                @"enc": conn.authLevel ?: @"plain",
                                @"role": conn.role ?: @"player",
                                @"trust": conn.trust ?: @"code",
                                @"fingerprint": conn.fingerprint ?: @"",
                                @"proofRequired": @(conn.proofRequired),
                        @"proofBound": @(conn.proofRequired)}];
        }
    }
    // Retained resume seats stay visible, marked away, for 90s.
    for (NSString *pid in [_seats.allKeys
             sortedArrayUsingSelector:@selector(compare:)]) {
        if ([present containsObject:pid]) continue;
        if ([_seats[pid][@"awaySince"] doubleValue] <= 0) continue;
        NSMutableDictionary *away = [@{
            @"id": pid,
            @"name": _seats[pid][@"name"] ?: @"",
            @"host": @NO, @"away": @YES,
            @"role": _seats[pid][@"role"] ?: @"player",
            @"proofRequired": @NO, @"proofBound": @NO,
        } mutableCopy];
        if (_seats[pid][@"fingerprint"])
            away[@"fingerprint"] = _seats[pid][@"fingerprint"];
        [peers addObject:away];
    }
    self.peers = peers;
}
- (void)broadcastPeers {
    [self refreshHostPeers];
    NSDictionary *packet = @{@"t": @"peers", @"peers": self.peers};
    // Per-connection enqueue: each member may need its own enc
    // sealing (and chunking) of the same packet.
    for (HSLANConnection *conn in [_clients copy]) {
        if (conn.authed) [conn enqueueDictionary:packet];
    }
    [self notifyState];
}
- (void)dropClient:(HSLANConnection *)conn keepSeat:(BOOL)keepSeat {
    [self clearDelayedQueue:conn];
    conn.proofPending = NO;
    conn.approvalPending = NO;
    conn.pendingAdmission = nil;
    for (NSString *rid in [_pendingApprovals.allKeys copy]) {
        if (_pendingApprovals[rid][@"conn"] == conn)
            [_pendingApprovals removeObjectForKey:rid];
    }
    BOOL existed = [_clients containsObject:conn];
    BOOL wasAuthed = conn.authed;
    NSString *pid = conn.peerID;
    if (existed) [_clients removeObject:conn];
    [conn close];
    if (wasAuthed && pid && self.isHost &&
        [self.state isEqualToString:@"hosting"]) {
        NSMutableDictionary *seat = _seats[pid];
        if (seat) {
            if (keepSeat) {
                seat[@"awaySince"] =
                    @(NSDate.date.timeIntervalSince1970);
            } else {
                [_seats removeObjectForKey:pid];
            }
        }
        if (existed) [self broadcastPeers];
    }
}
- (void)dropClientAfterFlush:(HSLANConnection *)conn
                    keepSeat:(BOOL)keepSeat {
    [self clearDelayedQueue:conn];
    conn.proofPending = NO;
    conn.approvalPending = NO;
    conn.pendingAdmission = nil;
    for (NSString *rid in [_pendingApprovals.allKeys copy]) {
        if (_pendingApprovals[rid][@"conn"] == conn)
            [_pendingApprovals removeObjectForKey:rid];
    }
    BOOL existed = [_clients containsObject:conn];
    BOOL wasAuthed = conn.authed;
    NSString *pid = conn.peerID;
    if (existed) [_clients removeObject:conn];
    [conn closeAfterFlush];
    if (wasAuthed && pid && self.isHost &&
        [self.state isEqualToString:@"hosting"]) {
        NSMutableDictionary *seat = _seats[pid];
        if (seat) {
            if (keepSeat) {
                seat[@"awaySince"] =
                    @(NSDate.date.timeIntervalSince1970);
            } else {
                [_seats removeObjectForKey:pid];
            }
        }
        if (existed) [self broadcastPeers];
    }
}
- (void)rejectClient:(HSLANConnection *)conn reason:(NSString *)reason {
    [conn enqueueDictionary:@{@"t": @"reject", @"reason": reason}];
    [self dropClientAfterFlush:conn keepSeat:NO];
}

#pragma mark Browsing / joining

- (void)startBrowsing {
    if (_browser) return;
    self.browsing = YES;
    _browser = [[NSNetServiceBrowser alloc] init];
    _browser.delegate = self;
    [_browser searchForServicesOfType:@"_stardock._tcp."
                             inDomain:@"local."];
    [self notifyState];
}
- (void)stopBrowsing {
    if (!_browser) return;
    [_browser stop];
    _browser = nil;
    self.browsing = NO;
    [_servicesByName removeAllObjects];
    self.discoveredRooms = @[];
    [self notifyState];
}
- (void)refreshDiscoveredRooms {
    NSMutableArray *rooms = [NSMutableArray array];
    NSString *ownInstance = [NSString stringWithFormat:@"StarDock-%@",
        [self shortID]];
    for (NSNetService *service in _servicesByName.allValues) {
        if ([service.name isEqualToString:ownInstance]) continue;
        if (service.addresses.count == 0) continue; // not resolved yet
        NSDictionary *txt = [NSNetService
            dictionaryFromTXTRecordData:service.TXTRecordData ?: [NSData data]];
        NSString *room = [[NSString alloc]
            initWithData:txt[@"room"] ?: [NSData data]
                encoding:NSUTF8StringEncoding];
        NSString *host = [[NSString alloc]
            initWithData:txt[@"host"] ?: [NSData data]
                encoding:NSUTF8StringEncoding];
        NSString *version = [[NSString alloc]
            initWithData:txt[@"v"] ?: [NSData data]
                encoding:NSUTF8StringEncoding];
        if (version.length && ![version isEqualToString:@"1"] &&
            ![version isEqualToString:@"2"]) continue;
        [rooms addObject:@{
            @"name": service.name ?: @"",
            @"room": HSLANSanitized(room, 48).length
                ? HSLANSanitized(room, 48) : (service.name ?: @""),
            @"host": HSLANSanitized(host, 48),
        }];
    }
    [rooms sortUsingComparator:^NSComparisonResult(NSDictionary *a,
                                                    NSDictionary *b) {
        return [a[@"room"] compare:b[@"room"]];
    }];
    self.discoveredRooms = rooms;
    [self notifyState];
}
// mDNS flood guard: cap tracked services and coalesce refreshes
// (each refresh rebuilds the room list and notifies the UI).
- (void)scheduleRoomsRefresh {
    if (_roomsRefreshScheduled) return;
    _roomsRefreshScheduled = YES;
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(0.25 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        HSLANManager *strongSelf = weakSelf;
        if (!strongSelf) return;
        strongSelf->_roomsRefreshScheduled = NO;
        [strongSelf refreshDiscoveredRooms];
    });
}
- (void)netServiceBrowser:(NSNetServiceBrowser *)browser
           didFindService:(NSNetService *)service
               moreComing:(BOOL)moreComing {
    if (!service.name.length) return;
    if (!_servicesByName[service.name] &&
        _servicesByName.count >= 64)
        return; // flood cap: ignore new services beyond 64
    _servicesByName[service.name] = service;
    service.delegate = self;
    [service resolveWithTimeout:5.0];
    if (!moreComing) [self scheduleRoomsRefresh];
}
- (void)netServiceBrowser:(NSNetServiceBrowser *)browser
         didRemoveService:(NSNetService *)service
               moreComing:(BOOL)moreComing {
    [_servicesByName removeObjectForKey:service.name];
    if (moreComing) [self scheduleRoomsRefresh];
    else [self refreshDiscoveredRooms];
}
- (void)netServiceDidResolveAddress:(NSNetService *)sender {
    [self scheduleRoomsRefresh];
}
- (void)netService:(NSNetService *)sender
     didNotResolve:(NSDictionary<NSString *, NSNumber *> *)errorDict {
    [self scheduleRoomsRefresh];
}
- (void)netService:(NSNetService *)sender
     didNotPublish:(NSDictionary<NSString *, NSNumber *> *)errorDict {
    if (sender == _publishedService) {
        [self failWith:L(@"房间发布失败，请确认已允许本地网络权限")];
        [self disconnect];
    }
}

#pragma mark Direct join (v3.8: manual IP / QR / deep link)

// Best LAN IPv4 for peers to dial: Wi-Fi (en0) first, then the
// personal-hotspot bridge (bridge100), then any other non-loopback
// IPv4. nil when no LAN interface is up (e.g. Wi-Fi off).
- (NSString *)hostAddress {
    struct ifaddrs *list = NULL;
    if (getifaddrs(&list) != 0) return nil;
    NSString *wifi = nil, *hotspot = nil, *other = nil;
    for (struct ifaddrs *ifa = list; ifa; ifa = ifa->ifa_next) {
        if (!ifa->ifa_addr || ifa->ifa_addr->sa_family != AF_INET)
            continue;
        if (!(ifa->ifa_flags & IFF_UP) || (ifa->ifa_flags & IFF_LOOPBACK))
            continue;
        struct sockaddr_in *sin = (struct sockaddr_in *)ifa->ifa_addr;
        if (!HSLANIsPrivateIPv4(&sin->sin_addr)) continue;
        char buf[INET_ADDRSTRLEN] = {0};
        if (!inet_ntop(AF_INET, &sin->sin_addr, buf, sizeof(buf)))
            continue;
        NSString *ip = [NSString stringWithUTF8String:buf];
        NSString *name = [NSString stringWithUTF8String:ifa->ifa_name];
        if ([name isEqualToString:@"en0"] && !wifi) wifi = ip;
        else if ([name hasPrefix:@"bridge"] && !hotspot) hotspot = ip;
        else if (!other) other = ip;
    }
    freeifaddrs(list);
    return wifi ?: (hotspot ?: other);
}
- (NSString *)joinURLString {
    if (!self.isHost || self.hostPort <= 0 || !self.pairingCode)
        return nil;
    NSString *ip = self.hostAddress;
    if (!ip.length) return nil;
    NSMutableCharacterSet *allowed =
        [NSCharacterSet.URLQueryAllowedCharacterSet mutableCopy];
    [allowed removeCharactersInString:@"&=+"];
    NSString *room = [HSLANSanitized(self.roomName, 48)
        stringByAddingPercentEncodingWithAllowedCharacters:allowed];
    // Clone builds register stardock<N>:// so the invite opens the
    // same clone that hosts the room (see build.sh).
    NSString *scheme = @"stardock";
    id urlTypes = NSBundle.mainBundle.infoDictionary[@"CFBundleURLTypes"];
    NSDictionary *firstType =
        [urlTypes isKindOfClass:NSArray.class] &&
        [((NSArray *)urlTypes).firstObject isKindOfClass:NSDictionary.class]
            ? ((NSArray *)urlTypes).firstObject : nil;
    id schemes = firstType[@"CFBundleURLSchemes"];
    NSString *declared =
        [schemes isKindOfClass:NSArray.class] &&
        [((NSArray *)schemes).firstObject isKindOfClass:NSString.class]
            ? ((NSArray *)schemes).firstObject : nil;
    if (declared.length) scheme = declared;
    // s= carries the 128-bit LAN v2 secret: whoever scans this
    // code can authenticate the host (auth "qr"). Treat the
    // link like the pairing code — never post it publicly.
    return [NSString stringWithFormat:
        @"%@://join?host=%@&port=%ld&code=%@&room=%@&s=%@",
        scheme, ip, (long)self.hostPort, self.pairingCode,
        room ?: @"", HSLANBase64URL(_hostSecret ?: [NSData data])];
}
+ (NSDictionary *)joinParametersFromURLString:(NSString *)string {
    NSString *trimmed = [string
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!trimmed.length || trimmed.length > 2048) return nil;
    NSURLComponents *components =
        [NSURLComponents componentsWithString:trimmed];
    // stardock:// for the main app, stardock<N>:// for clones; the
    // in-app scanner accepts either so codes cross between builds.
    NSString *scheme = components.scheme.lowercaseString ?: @"";
    BOOL schemeOK = [scheme isEqualToString:@"stardock"] ||
        ([scheme hasPrefix:@"stardock"] && scheme.length > 8 &&
         [scheme substringFromIndex:8].integerValue > 0);
    if (!schemeOK ||
        ![components.host.lowercaseString isEqualToString:@"join"])
        return nil;
    NSMutableDictionary *params = [NSMutableDictionary dictionary];
    for (NSURLQueryItem *item in components.queryItems) {
        if (item.name.length && item.value && !params[item.name])
            params[item.name] = item.value;
    }
    NSString *host = HSLANSanitized(params[@"host"], 253);
    NSString *portText = HSLANSanitized(params[@"port"], 8);
    NSInteger port = portText.length &&
        [portText rangeOfCharacterFromSet:
            NSCharacterSet.decimalDigitCharacterSet.invertedSet].location
            == NSNotFound
        ? portText.integerValue : 0;
    NSString *code = HSLANSanitized(params[@"code"], 8);
    if (!host.length || port < 1 || port > 65535 || !code.length)
        return nil;
    // Host must look like an IP literal or a plain hostname; reject
    // anything carrying path/credential characters.
    NSCharacterSet *bad = [NSCharacterSet
        characterSetWithCharactersInString:@"/\\@:?#[]% \t"];
    if ([host rangeOfCharacterFromSet:bad].location != NSNotFound)
        return nil;
    NSMutableDictionary *result = [@{
        @"host": host, @"port": @(port), @"code": code,
        @"room": HSLANSanitized(params[@"room"], 48)} mutableCopy];
    if (params[@"s"]) {
        // A present-but-malformed secret invalidates the link:
        // silently dropping it would downgrade a QR join from
        // verified to unverified without telling anyone.
        NSData *secret = HSLANDataFromBase64URL(params[@"s"]);
        if (secret.length != 16) return nil;
        result[@"secret"] = secret;
    }
    return result;
}
- (void)joinHost:(NSString *)host
            port:(NSInteger)port
            code:(NSString *)code
        roomName:(NSString *)roomName {
    [self joinHost:host port:port code:code roomName:roomName
            secret:nil];
}
- (void)joinHost:(NSString *)host
            port:(NSInteger)port
            code:(NSString *)code
        roomName:(NSString *)roomName
          secret:(NSData *)secret {
    if (![self.state isEqualToString:@"idle"]) return;
    NSString *cleanHost = HSLANSanitized(host, 253);
    NSString *cleanCode = HSLANSanitized(code, 8);
    NSCharacterSet *bad = [NSCharacterSet
        characterSetWithCharactersInString:@"/\\@:?#[]% \t"];
    if (!cleanHost.length || port < 1 || port > 65535 ||
        !cleanCode.length ||
        [cleanHost rangeOfCharacterFromSet:bad].location != NSNotFound) {
        [self failWith:L(@"地址或配对码无效，请核对房主显示的 IP、端口和 4 位配对码")];
        [self notifyState];
        return;
    }
    // Same session machinery as Bonjour/manual joins (generation,
    // resume token, reconnect queue); only the dial target differs.
    NSString *room = HSLANSanitized(roomName, 48).length
        ? HSLANSanitized(roomName, 48) : cleanHost;
    NSUInteger generation = [self prepareJoinWithCode:cleanCode
                                             roomName:room];
    if (secret.length == 16) {
        _joinSecret = secret;
        _joinAuth = @"qr";
    }
    _joinViaDirect = YES;
    NSString *portString = [NSString stringWithFormat:@"%ld", (long)port];
    // getaddrinfo has no timeout; bound concurrent resolutions so
    // repeated joins cannot pile up blocked threads.
    static NSInteger resolving = 0;
    if (__sync_add_and_fetch(&resolving, 1) > 4) {
        __sync_sub_and_fetch(&resolving, 1);
        [self failWith:L(@"正在解析地址，请稍后再试")];
        [self finishClientSession];
        return;
    }
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        NSMutableArray<NSData *> *addresses = [NSMutableArray array];
        struct addrinfo hints;
        memset(&hints, 0, sizeof(hints));
        hints.ai_family = AF_UNSPEC;
        hints.ai_socktype = SOCK_STREAM;
        struct addrinfo *results = NULL;
        if (getaddrinfo(cleanHost.UTF8String, portString.UTF8String,
                        &hints, &results) == 0) {
            for (struct addrinfo *ai = results; ai; ai = ai->ai_next) {
                // LAN only, same gate as joinRoomAtHost: a hostname
                // (or QR/deep link) must never dial the internet.
                BOOL lan = NO;
                if (ai->ai_family == AF_INET) {
                    lan = HSLANIsPrivateIPv4(
                        &((struct sockaddr_in *)ai->ai_addr)->sin_addr);
                } else if (ai->ai_family == AF_INET6) {
                    lan = HSLANIsPrivateIPv6(
                        &((struct sockaddr_in6 *)ai->ai_addr)->sin6_addr);
                }
                if (lan && addresses.count < 16) {
                    [addresses addObject:
                        [NSData dataWithBytes:ai->ai_addr
                                       length:ai->ai_addrlen]];
                }
            }
            freeaddrinfo(results);
        }
        __sync_sub_and_fetch(&resolving, 1);
        dispatch_async(dispatch_get_main_queue(), ^{
            HSLANManager *strongSelf = weakSelf;
            if (!strongSelf ||
                generation != strongSelf->_reconnectGeneration ||
                ![strongSelf.state isEqualToString:@"joining"])
                return;
            if (!addresses.count) {
                [strongSelf failWith:L(@"直连失败：请核对 IP、端口和配对码，并确认两台设备在同一 Wi-Fi / 热点下、房主房间还开着")];
                [strongSelf finishClientSession];
                return;
            }
            [strongSelf connectToAddresses:addresses
                                generation:generation
                               isReconnect:NO];
        });
    });
}
- (int)connectToAddress:(NSData *)address timeout:(NSTimeInterval)timeout {
    if (address.length < sizeof(sa_family_t)) return -1;
    const struct sockaddr *sa = address.bytes;
    // Every dial path (Bonjour addresses included) is LAN-only and
    // length-checked before the sockaddr is trusted.
    if (sa->sa_family == AF_INET) {
        if (address.length < sizeof(struct sockaddr_in)) return -1;
        if (!HSLANIsPrivateIPv4(
                &((const struct sockaddr_in *)sa)->sin_addr))
            return -1;
    } else if (sa->sa_family == AF_INET6) {
        if (address.length < sizeof(struct sockaddr_in6)) return -1;
        if (!HSLANIsPrivateIPv6(
                &((const struct sockaddr_in6 *)sa)->sin6_addr))
            return -1;
    } else {
        return -1;
    }
    int fd = socket(sa->sa_family, SOCK_STREAM, 0);
    if (fd < 0) return -1;
    int flags = fcntl(fd, F_GETFL, 0);
    fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    int rc = connect(fd, sa, (socklen_t)address.length);
    if (rc != 0 && errno == EINPROGRESS) {
        struct pollfd pfd = {.fd = fd, .events = POLLOUT};
        rc = poll(&pfd, 1, (int)(timeout * 1000));
        int err = 0;
        socklen_t errLen = sizeof(err);
        if (rc <= 0 ||
            getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &errLen) != 0 ||
            err != 0) {
            close(fd);
            return -1;
        }
    } else if (rc != 0) {
        close(fd);
        return -1;
    }
    fcntl(fd, F_SETFL, flags);
    return fd;
}
// Shared join preparation; returns the session generation that
// invalidates any stale connect/welcome callbacks.
- (NSUInteger)prepareJoinWithCode:(NSString *)code
                         roomName:(NSString *)roomName {
    self.lastError = nil;
    self.isHost = NO;
    self.roomName = roomName;
    _pendingRoomName = roomName;
    _joinCode = HSLANSanitized(code, 8);
    _resumeToken = nil;
    _joinAddress = nil;
    _joinSecret = nil;
    _joinAuth = _joinCode.length ? @"code" : @"none";
    _hostCaps = nil;
    _lastSeq = 0;
    _hasConnected = NO;
    _intentionalDisconnect = NO;
    _awaitingWelcome = NO;
    // No stale approve/role request leaks into a code join.
    _joinApprove = NO;
    _joinRole = nil;
    _joinViaDirect = NO; // direct callers opt in after preparing
    [_pendingSends removeAllObjects];
    [self setStateAndNotify:@"joining"];
    return ++_reconnectGeneration;
}
- (void)connectToAddresses:(NSArray<NSData *> *)addresses
                generation:(NSUInteger)generation
               isReconnect:(BOOL)isReconnect {
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        int fd = -1;
        NSData *usedAddress = nil;
        // Prefer IPv4 (most home routers / Android hosts), then IPv6.
        for (int pass = 0; pass < 2 && fd < 0; pass++) {
            for (NSData *data in addresses) {
                if (data.length < sizeof(sa_family_t)) continue;
                const struct sockaddr *sa = data.bytes;
                BOOL isV4 = sa->sa_family == AF_INET;
                if ((pass == 0) != isV4) continue;
                fd = [weakSelf connectToAddress:data timeout:5.0];
                if (fd >= 0) { usedAddress = data; break; }
            }
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            [weakSelf finishConnectWithFD:fd
                                  address:usedAddress
                               generation:generation
                              isReconnect:isReconnect];
        });
    });
}
- (void)joinRoomAtIndex:(NSInteger)index code:(NSString *)code {
    if (![self.state isEqualToString:@"idle"]) return;
    if (index < 0 || index >= (NSInteger)self.discoveredRooms.count) return;
    NSString *name = self.discoveredRooms[index][@"name"];
    NSNetService *service = _servicesByName[name];
    if (!service || service.addresses.count == 0) {
        [self failWith:L(@"房间已消失，请重新搜索")];
        [self notifyState];
        return;
    }
    NSUInteger generation = [self prepareJoinWithCode:code
                                             roomName:self.discoveredRooms[index][@"room"]];
    _pendingRoomName = name;
    [self connectToAddresses:[service.addresses copy]
                  generation:generation
                 isReconnect:NO];
}
// Manual IP fallback for networks where mDNS discovery is filtered
// (AP isolation / guest Wi-Fi). Private, loopback and link-local
// addresses only — this never dials the public internet.
- (BOOL)joinRoomAtHost:(NSString *)host
                  port:(NSInteger)port
                  code:(NSString *)code {
    if (![self.state isEqualToString:@"idle"]) return NO;
    NSString *trimmed = [host stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceCharacterSet];
    if (!trimmed.length || port < 1 || port > 65535) {
        [self failWith:L(@"地址格式不对，请填写房主 IP:端口")];
        [self notifyState];
        return NO;
    }
    NSData *address = nil;
    struct in_addr addr4;
    if (inet_pton(AF_INET, trimmed.UTF8String, &addr4) == 1) {
        if (!HSLANIsPrivateIPv4(&addr4)) {
            [self failWith:L(@"只能加入同一局域网的房间")];
            [self notifyState];
            return NO;
        }
        struct sockaddr_in sin;
        memset(&sin, 0, sizeof(sin));
        sin.sin_family = AF_INET;
        sin.sin_port = htons((uint16_t)port);
        sin.sin_addr = addr4;
        address = [NSData dataWithBytes:&sin length:sizeof(sin)];
    } else {
        NSString *literal = trimmed;
        unsigned int scope = 0;
        NSRange zone = [trimmed rangeOfString:@"%" options:NSBackwardsSearch];
        if (zone.location != NSNotFound) {
            literal = [trimmed substringToIndex:zone.location];
            NSString *iface = [trimmed substringFromIndex:zone.location + 1];
            scope = if_nametoindex(iface.UTF8String);
        }
        struct in6_addr addr6;
        if (inet_pton(AF_INET6, literal.UTF8String, &addr6) != 1) {
            [self failWith:L(@"地址格式不对，请填写房主 IP:端口")];
            [self notifyState];
            return NO;
        }
        if (!HSLANIsPrivateIPv6(&addr6)) {
            [self failWith:L(@"只能加入同一局域网的房间")];
            [self notifyState];
            return NO;
        }
        struct sockaddr_in6 sin6;
        memset(&sin6, 0, sizeof(sin6));
        sin6.sin6_family = AF_INET6;
        sin6.sin6_port = htons((uint16_t)port);
        sin6.sin6_addr = addr6;
        sin6.sin6_scope_id = scope;
        address = [NSData dataWithBytes:&sin6 length:sizeof(sin6)];
    }
    NSUInteger generation = [self prepareJoinWithCode:code
                                             roomName:HSLANAddressText(address)];
    _joinViaDirect = YES; // manual IP: direct-join error checklist
    [self connectToAddresses:@[address]
                  generation:generation
                 isReconnect:NO];
    return YES;
}
- (void)finishConnectWithFD:(int)fd
                    address:(NSData *)address
                 generation:(NSUInteger)generation
                isReconnect:(BOOL)isReconnect {
    BOOL stateOK = isReconnect ? self.reconnecting
        : [self.state isEqualToString:@"joining"];
    if (generation != _reconnectGeneration || !stateOK) {
        if (fd >= 0) close(fd);
        return;
    }
    if (fd < 0) {
        if (isReconnect) {
            [self scheduleNextReconnect];
        } else {
            // Direct joins get the specific checklist; both paths
            // end through finishClientSession so generation, queue
            // and resume state are cleaned up identically.
            [self failWith:_joinViaDirect
                ? L(@"直连失败：请核对 IP、端口和配对码，并确认两台设备在同一 Wi-Fi / 热点下、房主房间还开着")
                : L(@"连接房间失败，请确认在同一 Wi-Fi 下")];
            [self finishClientSession];
        }
        return;
    }
    if (address) _joinAddress = address;
    NSString *remote = address
        ? HSLANIPStringLen((const struct sockaddr *)address.bytes,
                           address.length) : @"";
    HSLANConnection *conn = [[HSLANConnection alloc]
        initWithFD:fd remoteAddress:remote];
    conn.joinGeneration = generation;
    [self wireConnection:conn];
    _hostConnection = conn;
    [self readLoopForConnection:conn isHostSide:NO];
    NSMutableDictionary *hello = [@{
        @"t": @"hello", @"v": @1,
        @"code": _joinCode ?: @"",
        @"name": self.selfName,
        @"id": self.selfID,
        @"caps": HSLANCaps(),
    } mutableCopy];
    // LAN v2: fresh ephemeral per (re)connect attempt. If key
    // generation somehow fails we still send a v1 hello (the
    // session will be labelled plain, or refused by an
    // encryption-only host) instead of not joining at all.
    NSDictionary *encBlock = [conn
        prepareClientHandshakeWithSecret:_joinSecret
                                    auth:_joinAuth ?: @"none"];
    if (encBlock) hello[@"enc"] = encBlock;
    hello[@"role"] = _joinRole ?: @"player";
    // device-proof identity on every encrypted hello: devicePub
    // only; possession is proven in the sealed enc-ack after
    // enc-hello. deviceKey rides along only so pre-sec2 hosts
    // keep their legacy fingerprint (grants nothing there).
    hello[@"deviceKey"] = self.selfID ?: @"";
    if (encBlock) {
        NSString *devicePub = HSLANDevicePublicKeyB64();
        if (devicePub) hello[@"devicePub"] = devicePub;
    }
    if (_joinApprove) hello[@"approve"] = @YES;
    if (_resumeToken.length) {
        // Canonical field is resumeToken; token rides along as an
        // alias other implementations may read.
        hello[@"resumeToken"] = _resumeToken;
        hello[@"token"] = _resumeToken;
        // Replay-log resume: host replays seq > lastSeq.
        hello[@"lastSeq"] = @(_lastSeq);
    }
    _awaitingWelcome = YES;
    [conn enqueueDictionary:hello];
    __weak typeof(self) weakSelf = self;
    // An approve join legitimately waits for the host's decision
    // (30s window) before welcome; don't time it out at 5s.
    NSTimeInterval welcomeWait = kLANHelloTimeout +
        (_joinApprove ? kLANApproveTimeout : 0);
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(welcomeWait * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        HSLANManager *strongSelf = weakSelf;
        if (!strongSelf || generation != strongSelf->_reconnectGeneration ||
            conn != strongSelf->_hostConnection ||
            !strongSelf->_awaitingWelcome)
            return;
        if (isReconnect) {
            [conn close]; // reader EOF schedules the next attempt
        } else {
            [strongSelf failWith:L(@"连接房间超时，请重试")];
            [strongSelf finishClientSession];
        }
    });
}

#pragma mark Reconnect (joiner side)

// Exponential backoff 1/2/4/8/15s inside a 120s total window.
// Only an established session reconnects: intentional disconnects,
// host_left, rejects and protocol-fatal drops never enter here.
- (void)beginReconnect {
    [self stopHeartbeat];
    _awaitingWelcome = NO;
    _reconnectAttempt = 0;
    _reconnectDeadline =
        NSDate.date.timeIntervalSince1970 + kLANReconnectWindow;
    self.lastError = nil;
    [self setStateAndNotify:@"reconnecting"];
    [self scheduleNextReconnect];
}
- (void)scheduleNextReconnect {
    if (!self.reconnecting) return;
    static const NSTimeInterval delays[] = {1, 2, 4, 8, 15};
    NSInteger step = MIN(_reconnectAttempt, 4);
    NSTimeInterval delay = delays[step];
    _reconnectAttempt++;
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (now + delay > _reconnectDeadline || !_joinAddress) {
        [self giveUpReconnect];
        return;
    }
    NSUInteger generation = ++_reconnectGeneration;
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(delay * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        HSLANManager *strongSelf = weakSelf;
        if (!strongSelf || generation != strongSelf->_reconnectGeneration ||
            !strongSelf.reconnecting)
            return;
        [strongSelf connectToAddresses:@[strongSelf->_joinAddress]
                            generation:generation
                           isReconnect:YES];
    });
}
- (void)giveUpReconnect {
    _reconnectGeneration++;
    [self failWith:L(@"与房间的连接已断开")];
    [self emitErrorCode:@"host_timeout"
                message:@"Connection to the host was lost"];
    [self finishClientSession];
}
- (void)flushPendingSends {
    if (!_pendingSends.count || !_hostConnection) return;
    NSArray *queued = [_pendingSends copy];
    [_pendingSends removeAllObjects];
    for (NSDictionary *packet in queued) {
        if (![_hostConnection enqueueDictionary:packet]) {
            [self emitErrorCode:@"send_failed"
                        message:@"Queued message could not be sent"];
        }
    }
}

#pragma mark Read loop / packet handling

// Reader thread: framing, JSON parsing and abuse limits live here so
// a flooding peer cannot pile unbounded work onto the main queue.
// Only well-formed, in-budget application packets hop to main.
- (void)readLoopForConnection:(HSLANConnection *)conn
                   isHostSide:(BOOL)isHostSide {
    int fd = conn.fd;
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        NSMutableData *buffer = [NSMutableData data];
        uint8_t chunk[16384];
        BOOL discarding = NO;
        NSUInteger discardBytes = 0;
        NSInteger oversizeStreak = 0;
        NSInteger badJSONStreak = 0;
        NSInteger emptyStreak = 0;
        BOOL helloDispatched = NO; // one hello per connection, ever
        NSString *fatalReason = nil;
        // Scan offset + single compaction per recv: the old loop
        // rescanned from byte 0 and memmoved per line, so a 1-byte
        // drip toward a 256KiB line (or many tiny lines) was O(n^2).
        NSUInteger scanOffset = 0;
        while (!fatalReason) {
            ssize_t n = recv(fd, chunk, sizeof(chunk), 0);
            if (n == 0) break;
            if (n < 0) {
                if (errno == EINTR) continue;
                break;
            }
            [buffer appendBytes:chunk length:(NSUInteger)n];
            NSUInteger offset = 0; // consumed prefix, compacted once
            while (!fatalReason) {
                const uint8_t *bytes = buffer.bytes;
                NSUInteger len = buffer.length;
                NSUInteger nl = NSNotFound;
                for (NSUInteger i = MAX(scanOffset, offset); i < len; i++) {
                    if (bytes[i] == '\n') { nl = i; break; }
                }
                if (discarding) {
                    if (nl == NSNotFound) {
                        discardBytes += len - offset;
                        offset = len;
                        scanOffset = len;
                        if (discardBytes > kLANMaxUnboundedLine)
                            fatalReason = @"oversize";
                        break;
                    }
                    discardBytes += nl - offset;
                    offset = nl + 1;
                    scanOffset = offset;
                    discarding = NO;
                    discardBytes = 0;
                    if (++oversizeStreak >= kLANOversizeLimit)
                        fatalReason = @"oversize";
                    continue;
                }
                if (nl == NSNotFound) {
                    scanOffset = len;
                    // +1 tolerates a split CRLF at the exact cap.
                    if (len - offset > kLANMaxLine + 1) {
                        discarding = YES;
                        discardBytes = len - offset;
                        offset = len;
                        if (discardBytes > kLANMaxUnboundedLine)
                            fatalReason = @"oversize";
                    }
                    break;
                }
                NSUInteger payload = nl - offset;
                if (payload > 0 && bytes[nl - 1] == '\r') payload--;
                NSData *line = [buffer subdataWithRange:
                    NSMakeRange(offset, payload)];
                offset = nl + 1;
                scanOffset = offset;
                if (payload > kLANMaxLine) {
                    if (++oversizeStreak >= kLANOversizeLimit)
                        fatalReason = @"oversize";
                    continue;
                }
                oversizeStreak = 0;
                if (line.length == 0) {
                    // Empty-line floods are still work per line.
                    if (++emptyStreak > 10000) fatalReason = @"bad_json";
                    continue;
                }
                emptyStreak = 0;
                NSDictionary *packet = HSLANJSONDepthOK(line, 100)
                    ? [NSJSONSerialization JSONObjectWithData:line
                                                      options:0 error:nil]
                    : nil;
                NSString *type = [packet isKindOfClass:NSDictionary.class]
                    ? packet[@"t"] : nil;
                if (![type isKindOfClass:NSString.class]) {
                    if (++badJSONStreak >= kLANBadJSONLimit)
                        fatalReason = @"bad_json";
                    continue;
                }
                conn.lastSeen = NSDate.date.timeIntervalSince1970;
                // LAN v2 unwrapping, in wire order on this
                // reader thread: enc frame -> inner packet,
                // chunk frames -> reassembled packet. Doing it
                // here (not on main) means the encrypted
                // welcome queued right behind enc-hello is
                // opened with keys installed moments earlier,
                // and ping/rate-limit logic sees inner types.
                BOOL viaEnc = NO;
                BOOL chunkPending = NO;
                while (!fatalReason && !chunkPending) {
                    if ([type isEqualToString:@"enc-hello"]) {
                        // Plaintext by design, exactly once,
                        // client side only, before keys exist.
                        if (isHostSide || conn.encActive) {
                            fatalReason = @"enc_failed";
                            break;
                        }
                        NSDictionary *encBlock =
                            HSLANValidatedEncBlock(packet[@"enc"]) ?:
                            HSLANValidatedEncBlock(packet);
                        if (!encBlock ||
                            ![conn completeClientHandshakeWithEncBlock:
                                encBlock]) {
                            fatalReason = @"enc_failed";
                            break;
                        }
                        badJSONStreak = 0;
                        dispatch_async(dispatch_get_main_queue(), ^{
                            [weakSelf handlePacket:packet
                                    fromConnection:conn
                                              type:@"enc-hello"];
                        });
                        chunkPending = YES; // consumed, no dispatch
                        break;
                    }
                    if ([type isEqualToString:@"enc"]) {
                        if (viaEnc) { // nested enc is never valid
                            fatalReason = @"enc_failed";
                            break;
                        }
                        NSDictionary *inner =
                            [conn decryptEncPacket:packet];
                        if (!inner) {
                            fatalReason = @"enc_failed";
                            break;
                        }
                        packet = inner;
                        type = inner[@"t"];
                        viaEnc = YES;
                        // Sec2 proof-before-admission: the first
                        // valid sealed frame (enc-ack, ping, msg,
                        // chunk…) proves ephemeral-key possession
                        // and, for auth=qr, QR-secret possession.
                        // Admission is dispatched ahead of this
                        // packet on the main queue, so the member
                        // is in the room before its msg is relayed
                        // — and never before it proves itself.
                        if (isHostSide && conn.proofPending &&
                            !conn.proofDispatched &&
                            ![type isEqualToString:@"bye"]) {
                            conn.proofDispatched = YES;
                            NSDictionary *proofPacket = packet;
                            dispatch_async(
                                dispatch_get_main_queue(), ^{
                                [weakSelf admitPendingClient:conn
                                                 proofPacket:proofPacket];
                            });
                        }
                        continue;
                    }
                    // Once encryption is up, plaintext is a
                    // downgrade/tamper signal: drop the link.
                    if (conn.encActive && !viaEnc) {
                        fatalReason = @"enc_failed";
                        break;
                    }
                    if ([type isEqualToString:@"chunk"]) {
                        if ((isHostSide ? conn.authed : YES) &&
                            ![conn consumeMessageToken]) {
                            chunkPending = YES; // over rate: drop
                            break;
                        }
                        BOOL chunkFatal = NO;
                        NSDictionary *inner = [conn
                            reassembleChunkPacket:packet
                                            fatal:&chunkFatal];
                        if (chunkFatal) {
                            fatalReason = @"bad_json";
                            break;
                        }
                        badJSONStreak = 0;
                        if (!inner) {
                            chunkPending = YES; // awaiting parts
                            break;
                        }
                        packet = inner;
                        type = inner[@"t"];
                        continue;
                    }
                    break;
                }
                if (fatalReason || chunkPending) continue;
                if ([type isEqualToString:@"ping"]) {
                    badJSONStreak = 0;
                    if (![conn consumePingToken]) continue;
                    NSMutableDictionary *pong =
                        [@{@"t": @"pong"} mutableCopy];
                    if ([packet[@"ts"] isKindOfClass:NSNumber.class])
                        pong[@"ts"] = packet[@"ts"];
                    [conn enqueueDictionary:pong];
                    continue;
                }
                if ([type isEqualToString:@"pong"]) {
                    badJSONStreak = 0;
                    continue;
                }
                // Rate-limit application traffic on BOTH sides: a
                // malicious host flooding a joiner with msg/peers
                // used to pile unbounded work onto the main queue
                // and into the page (only host-side msg was limited).
                if (([type isEqualToString:@"msg"] ||
                     [type isEqualToString:@"peers"]) &&
                    (isHostSide ? conn.authed : YES) &&
                    ![conn consumeMessageToken]) {
                    continue; // over 300/s: excess dropped, room safe
                }
                static NSSet *knownTypes;
                static dispatch_once_t once;
                dispatch_once(&once, ^{
                    knownTypes = [NSSet setWithObjects:@"hello",
                        @"welcome", @"reject", @"peers", @"msg",
                        @"bye", @"need_snapshot", @"enc-ack",
                        @"pending", @"role", @"error", nil];
                });
                if (![knownTypes containsObject:type]) {
                    // Unknown-type floods still cost a JSON parse;
                    // count them against the bad-JSON budget.
                    if (++badJSONStreak >= kLANBadJSONLimit * 10)
                        fatalReason = @"bad_json";
                    continue;
                }
                badJSONStreak = 0; // known type: streak resets here,
                // not before the unknown-type check above
                if (isHostSide && !conn.authed &&
                    [type isEqualToString:@"hello"]) {
                    if (helloDispatched) continue;
                    helloDispatched = YES;
                }
                dispatch_async(dispatch_get_main_queue(), ^{
                    [weakSelf handlePacket:packet
                            fromConnection:conn
                                      type:type];
                });
            }
            if (offset > 0) {
                [buffer replaceBytesInRange:NSMakeRange(0, offset)
                                  withBytes:NULL length:0];
                scanOffset = scanOffset > offset
                    ? scanOffset - offset : 0;
            }
        }
        NSString *reason = fatalReason ?: @"eof";
        dispatch_async(dispatch_get_main_queue(), ^{
            [weakSelf connectionClosed:conn reason:reason];
        });
    });
}
- (void)connectionClosed:(HSLANConnection *)conn reason:(NSString *)reason {
    if (conn == _hostConnection) {
        _hostConnection = nil;
        _awaitingWelcome = NO;
        [conn close];
        if (_intentionalDisconnect ||
            [self.state isEqualToString:@"idle"]) {
            return;
        }
        BOOL protocolFatal = [reason isEqualToString:@"oversize"] ||
            [reason isEqualToString:@"bad_json"];
        if ([reason isEqualToString:@"enc_failed"]) {
            // Wrong QR secret, tampered frame, replayed counter
            // or a plaintext downgrade attempt. Never fall back
            // to plaintext silently; a fresh join is required.
            [self failWith:L(@"加密连接校验失败（二维码可能已过期或连接被篡改），请重新扫码加入")];
            [self emitErrorCode:@"enc_failed"
                        message:@"Encrypted session verification failed"];
            [self finishClientSession];
            return;
        }
        if (protocolFatal) {
            [self failWith:L(@"对方发来的消息过大，连接已断开")];
            [self emitErrorCode:@"message_too_large"
                        message:@"Peer sent an oversized or invalid line"];
            [self finishClientSession];
            return;
        }
        if ([self.state isEqualToString:@"connected"] && _hasConnected &&
            _joinAddress) {
            [self beginReconnect];
            return;
        }
        if (self.reconnecting) {
            [self scheduleNextReconnect];
            return;
        }
        if ([self.state isEqualToString:@"joining"]) {
            if (!self.lastError)
                [self failWith:L(@"连接房间失败，请确认在同一 Wi-Fi 下")];
            [self finishClientSession];
        }
        return;
    }
    if ([_clients containsObject:conn]) {
        [self dropClient:conn keepSeat:conn.authed];
    }
}
- (NSArray<NSDictionary *> *)sanitizedPeers:(id)raw {
    if (![raw isKindOfClass:NSArray.class]) return @[];
    NSMutableArray *peers = [NSMutableArray array];
    for (id item in (NSArray *)raw) {
        if (![item isKindOfClass:NSDictionary.class]) continue;
        NSString *pid = HSLANSanitized(item[@"id"], 64);
        if (!pid.length) continue;
        NSMutableDictionary *peer = [@{
            @"id": pid,
            @"name": HSLANSanitized(item[@"name"], kLANMaxNameLength),
            @"host": @(HSLANBoolValue(item[@"host"])),
        } mutableCopy];
        if (HSLANBoolValue(item[@"away"])) peer[@"away"] = @YES;
        NSString *auth = [item[@"auth"] isKindOfClass:NSString.class]
            ? item[@"auth"]
            : ([item[@"enc"] isKindOfClass:NSString.class]
                   ? item[@"enc"] : nil);
        if ([auth isEqualToString:@"qr"] ||
            [auth isEqualToString:@"code"] ||
            [auth isEqualToString:@"none"] ||
            [auth isEqualToString:@"plain"]) {
            peer[@"auth"] = auth;
            peer[@"enc"] = auth;
        }
        [peers addObject:peer];
        peer[@"role"] = HSLANNormalizeRole(item[@"role"]);
        if ([item[@"trust"] isKindOfClass:NSString.class])
            peer[@"trust"] = HSLANSanitized(item[@"trust"], 16);
        if ([item[@"fingerprint"] isKindOfClass:NSString.class])
            peer[@"fingerprint"] =
                HSLANSanitized(item[@"fingerprint"], 64);
        // proofRequired is the current name and wins when
        // present; legacy hosts sent the same value as
        // "verified"/"proofBound". Always emit the field
        // (false included), matching Android/desktop.
        peer[@"proofRequired"] = @(item[@"proofRequired"]
            ? HSLANBoolValue(item[@"proofRequired"])
            : (HSLANBoolValue(item[@"proofBound"]) ||
               HSLANBoolValue(item[@"verified"])));
        if (peers.count >= (NSUInteger)kLANMaxRoomMembers +
                kLANMaxSpectators) break;
    }
    return peers;
}
- (void)handlePacket:(NSDictionary *)packet
      fromConnection:(HSLANConnection *)conn
                type:(NSString *)type {
    if (conn == _hostConnection) {
        [self handleClientPacket:packet fromHost:conn type:type];
    } else if (self.isHost && [_clients containsObject:conn]) {
        [self handleHostPacket:packet fromClient:conn type:type];
    }
    // Stale connections (replaced, rejected, torn down) are ignored.
}
- (void)handleClientPacket:(NSDictionary *)packet
                  fromHost:(HSLANConnection *)conn
                      type:(NSString *)type {
    if ([type isEqualToString:@"enc-hello"]) {
        // Keys were installed by the reader thread. A
        // device-proof host withholds welcome until our sealed
        // enc-ack deviceProof verifies: send it now. Legacy
        // hosts (no caps in enc-hello) get the ack after welcome.
        NSArray *hostCaps = [packet[@"caps"]
            isKindOfClass:NSArray.class] ? packet[@"caps"] : @[];
        if ([hostCaps containsObject:@"device-proof"] &&
            conn.encActive && !conn.proofAckSent) {
            NSString *proof = HSLANSignDeviceProof(
                self.selfID, conn.proofClientNonceB64,
                conn.proofHostNonceB64);
            NSMutableDictionary *ack =
                [@{@"t": @"enc-ack"} mutableCopy];
            if (proof) ack[@"deviceProof"] = proof;
            if ([conn enqueueDictionary:ack])
                conn.proofAckSent = YES;
        }
        [self notifyState];
        return;
    }
    if ([type isEqualToString:@"need_snapshot"]) {
        // Resume gap beyond the host replay log: the host page
        // has been asked (sync hook) to push a fresh snapshot,
        // which will arrive as a normal msg with a newer seq.
        id seqValue = packet[@"seq"];
        if ([seqValue isKindOfClass:NSNumber.class] &&
            [seqValue unsignedLongLongValue] > _lastSeq)
            _lastSeq = [seqValue unsignedLongLongValue];
        [self emitEvent:@{@"kind": @"need_snapshot",
                          @"seq": @(_lastSeq)}];
        return;
    }
    if ([type isEqualToString:@"pending"]) {
        [self emitEvent:@{@"kind": @"join-pending",
            @"reason": packet[@"reason"] ?: @"awaiting_approval"}];
        return;
    }
    if ([type isEqualToString:@"role"]) {
        _selfRole = HSLANNormalizeRole(packet[@"role"]);
        [self notifyState];
        return;
    }
    if ([type isEqualToString:@"error"]) {
        [self emitErrorCode:packet[@"reason"] ?: @"host_error"
                    message:@"Host rejected the message"];
        return;
    }
    if ([type isEqualToString:@"welcome"]) {
        if (!_awaitingWelcome) return; // duplicate welcome: ignore
        id version = packet[@"v"];
        if (version && (![version isKindOfClass:NSNumber.class] ||
                        [version integerValue] != 1)) {
            [self failWith:L(@"对方版本不兼容，请升级星坞")];
            [self emitErrorCode:@"bad_version"
                        message:@"Host protocol version is not supported"];
            [self finishClientSession];
            return;
        }
        _awaitingWelcome = NO;
        _hasConnected = YES;
        _reconnectAttempt = 0;
        NSString *token = [packet[@"resumeToken"]
            isKindOfClass:NSString.class] ? packet[@"resumeToken"]
            : ([packet[@"token"] isKindOfClass:NSString.class]
                   ? packet[@"token"] : nil);
        if (token.length) _resumeToken = HSLANSanitized(token, 128);
        // LAN v2 negotiation result. No enc-hello before this
        // welcome means a legacy plaintext host: usable, but
        // labelled plain everywhere (never silently "secure").
        if (!conn.encActive) [conn markPlaintext];
        _hostCaps = HSLANNegotiatedCaps(packet[@"caps"]);
        conn.peerCaps = _hostCaps;
        conn.chunkEnabled = [_hostCaps containsObject:@"chunk"];
        id welcomeSeq = packet[@"seq"];
        if ([welcomeSeq isKindOfClass:NSNumber.class] &&
            !HSLANBoolValue(packet[@"resumed"])) {
            // Fresh join: skip room history. On a resumed join
            // the replay that follows must not be deduped away,
            // so _lastSeq only advances as entries arrive.
            _lastSeq = [welcomeSeq unsignedLongLongValue];
        }
        self.peers = [self sanitizedPeers:packet[@"peers"]];
        _selfRole = HSLANNormalizeRole(packet[@"role"]);
        if ([packet[@"template"] isKindOfClass:NSString.class])
            _roomTemplate = HSLANSanitized(packet[@"template"], 32);
        if ([packet[@"room"] isKindOfClass:NSString.class]) {
            self.roomName = HSLANSanitized(packet[@"room"], 48);
        }
        self.lastError = nil;
        if (conn.encActive && !conn.proofAckSent) {
            // Sealed proof of key (and QR secret) possession for
            // legacy hosts; deviceProof rides along harmlessly.
            NSMutableDictionary *ack = [@{
                @"t": @"enc-ack", @"lastSeq": @(_lastSeq),
            } mutableCopy];
            NSString *proof = HSLANSignDeviceProof(
                self.selfID, conn.proofClientNonceB64,
                conn.proofHostNonceB64);
            if (proof) ack[@"deviceProof"] = proof;
            if ([conn enqueueDictionary:ack])
                conn.proofAckSent = YES;
        }
        [self setStateAndNotify:@"connected"];
        [self startHeartbeat];
        [self flushPendingSends];
    } else if ([type isEqualToString:@"reject"]) {
        NSString *reason = [packet[@"reason"]
            isKindOfClass:NSString.class] ? packet[@"reason"]
                                          : @"bad_hello";
        NSString *message = L(@"加入房间被拒绝");
        if ([reason isEqualToString:@"bad_code"]) {
            message = L(@"配对码不正确，请核对房主显示的 4 位数字");
        } else if ([reason isEqualToString:@"rate_limited"]) {
            message = L(@"尝试次数太多，请稍等半分钟再加入");
        } else if ([reason isEqualToString:@"room_full"]) {
            message = L(@"房间已满（最多 16 人）");
        } else if ([reason isEqualToString:@"bad_version"]) {
            message = L(@"对方版本不兼容，请升级星坞");
        } else if ([reason isEqualToString:@"enc_required"]) {
            message = L(@"房主只允许加密连接，请升级星坞后再加入");
        } else if ([reason isEqualToString:@"bad_enc"]) {
            message = L(@"加密协商失败，请升级星坞后重新加入");
        } else if ([reason isEqualToString:@"blocked"] ||
                   [reason isEqualToString:@"id_in_use"] ||
                   [reason isEqualToString:@"approval_denied"] ||
                   [reason isEqualToString:@"approval_timeout"] ||
                   [reason isEqualToString:@"approve_disabled"]) {
            message = L(@"加入房间被拒绝");
        }
        [self failWith:message];
        [self emitErrorCode:reason message:message];
        [self finishClientSession];
    } else if ([type isEqualToString:@"peers"]) {
        if (![self.state isEqualToString:@"connected"]) return;
        self.peers = [self sanitizedPeers:packet[@"peers"]];
        [self notifyState];
    } else if ([type isEqualToString:@"msg"]) {
        if (![self.state isEqualToString:@"connected"]) return;
        // Replay-log dedupe: host seq is monotonic and packets
        // arrive in seq order on this connection, so anything
        // at or below _lastSeq is a replay duplicate.
        id seqValue = packet[@"seq"];
        if ([seqValue isKindOfClass:NSNumber.class]) {
            uint64_t seq = [seqValue unsignedLongLongValue];
            if (seq <= _lastSeq) return;
            _lastSeq = seq;
        }
        [self deliverMessage:packet];
    } else if ([type isEqualToString:@"bye"]) {
        // Host dissolved the room: never auto-reconnect into it.
        NSString *reason = [packet[@"reason"]
            isKindOfClass:NSString.class] ? packet[@"reason"]
                                          : @"host_left";
        [self failWith:L(@"房主已关闭房间")];
        [self emitErrorCode:reason message:L(@"房主已关闭房间")];
        [self finishClientSession];
    }
}

- (BOOL)codeCooldownActiveForIP:(NSString *)ip {
    NSMutableDictionary *record = _codeFailures[ip ?: @""];
    if (!record) return NO;
    NSTimeInterval until = [record[@"cooldownUntil"] doubleValue];
    if (until <= 0) return NO;
    if (NSDate.date.timeIntervalSince1970 < until) return YES;
    [_codeFailures removeObjectForKey:ip ?: @""];
    return NO;
}
- (void)recordCodeFailureForIP:(NSString *)ip {
    NSString *key = ip ?: @"";
    NSMutableDictionary *record = _codeFailures[key];
    if (!record) {
        if (_codeFailures.count >= 256) {
            // Bound the table: expired cooldowns go first.
            NSTimeInterval now = NSDate.date.timeIntervalSince1970;
            NSMutableArray *stale = [NSMutableArray array];
            for (NSString *k in _codeFailures) {
                if ([_codeFailures[k][@"cooldownUntil"] doubleValue] < now)
                    [stale addObject:k];
            }
            [_codeFailures removeObjectsForKeys:stale];
        }
        record = [NSMutableDictionary dictionary];
        _codeFailures[key] = record;
    }
    NSInteger count = [record[@"count"] integerValue] + 1;
    record[@"count"] = @(count);
    if (count >= kLANCodeMaxFailures) {
        record[@"cooldownUntil"] =
            @(NSDate.date.timeIntervalSince1970 + kLANCodeCooldown);
        record[@"count"] = @0;
    }
}
// Stamp the next host seq on a relay packet and append it to
// the replay ring log (500 entries / 2MB, oldest evicted). A
// single packet larger than the whole log budget is sequenced
// but not retained; a resuming peer then gets need_snapshot.
// loggedAt lets spectator-delay replay honour the original
// anti-peek delay instead of delivering history instantly.
- (void)stampSeqAndLogRelay:(NSMutableDictionary *)relay {
    relay[@"seq"] = @(++_hostSeq);
    NSData *json = HSLANJSONData(relay, kLANMaxChunkedPacket);
    if (!json || json.length > kLANReplayLogMaxBytes) return;
    [_replayLog addObject:@{@"seq": @(_hostSeq),
                            @"packet": [relay copy],
                            @"bytes": @(json.length),
                            @"loggedAt":
                                @(NSDate.date.timeIntervalSince1970)}];
    _replayLogBytes += json.length;
    while (_replayLog.count > kLANReplayLogMaxEntries ||
           _replayLogBytes > kLANReplayLogMaxBytes) {
        _replayLogBytes -=
            [_replayLog.firstObject[@"bytes"] unsignedIntegerValue];
        [_replayLog removeObjectAtIndex:0];
    }
}
#pragma mark Spectator delay (bounded, sec2)
// Anti-peek delay for spectator-role members in draw/board
// rooms. Every host->member msg (client relay, host-originated,
// directed, replay) funnels through enqueueMsg:toClient: so a
// spectator cannot get an undelayed copy via another path, and
// seq order per connection is preserved (a later undelayed msg
// would advance the client's dedupe cursor past queued ones).
// The queue is bounded per connection and globally; overflow
// drops the oldest entries and flags spectator_lag instead of
// piling up unbounded dispatch_after blocks.
- (NSTimeInterval)spectatorDelay {
    NSTimeInterval delay =
        [_roomTemplate isEqualToString:@"draw"] ? 10.0
        : [_roomTemplate isEqualToString:@"board"] ? 15.0
        : 0;
    return MIN(delay, kLANMaxSpectatorDelay);
}
- (void)clearDelayedQueue:(HSLANConnection *)conn {
    _delayedTotalBytes -= MIN(_delayedTotalBytes, conn.delayedBytes);
    conn.delayedQueue = nil;
    conn.delayedBytes = 0;
    conn.delayedScheduled = NO;
    conn.spectatorLagged = NO;
}
- (void)scheduleDelayedFlush:(HSLANConnection *)conn {
    if (conn.delayedScheduled || !conn.delayedQueue.count) return;
    conn.delayedScheduled = YES;
    NSTimeInterval deliverAt =
        [conn.delayedQueue.firstObject[@"deliverAt"] doubleValue];
    NSTimeInterval wait = MAX(0, deliverAt -
        NSDate.date.timeIntervalSince1970);
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(wait * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        conn.delayedScheduled = NO;
        [weakSelf flushDelayedQueue:conn];
    });
}
- (void)flushDelayedQueue:(HSLANConnection *)conn {
    if (conn.closed || !conn.authed ||
        ![_clients containsObject:conn]) {
        [self clearDelayedQueue:conn];
        return;
    }
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    while (conn.delayedQueue.count &&
           [conn.delayedQueue.firstObject[@"deliverAt"]
               doubleValue] <= now) {
        NSDictionary *entry = conn.delayedQueue.firstObject;
        [conn.delayedQueue removeObjectAtIndex:0];
        NSUInteger bytes = [entry[@"bytes"] unsignedIntegerValue];
        conn.delayedBytes -= MIN(conn.delayedBytes, bytes);
        _delayedTotalBytes -= MIN(_delayedTotalBytes, bytes);
        if (conn.spectatorLagged) {
            conn.spectatorLagged = NO;
            [conn enqueueDictionary:@{@"t": @"error",
                @"reason": @"spectator_lag"}];
        }
        [conn enqueueDictionary:entry[@"packet"]];
    }
    [self scheduleDelayedFlush:conn];
}
- (BOOL)enqueueMsg:(NSDictionary *)packet
          toClient:(HSLANConnection *)conn
          loggedAt:(NSTimeInterval)loggedAt {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    NSTimeInterval delay = [conn.role isEqualToString:@"spectator"]
        ? [self spectatorDelay] : 0;
    if (delay <= 0 && !conn.delayedQueue.count)
        return [conn enqueueDictionary:packet];
    NSTimeInterval deliverAt = (loggedAt > 0 ? loggedAt : now) + delay;
    // Replay already older than the delay goes straight out,
    // unless earlier entries are still queued ahead of it.
    if (deliverAt <= now && !conn.delayedQueue.count)
        return [conn enqueueDictionary:packet];
    NSData *json = HSLANJSONData(packet, kLANMaxChunkedPacket);
    if (!json) return NO;
    if (!conn.delayedQueue)
        conn.delayedQueue = [NSMutableArray array];
    NSDictionary *entry = @{@"packet": [packet copy],
                            @"deliverAt": @(deliverAt),
                            @"bytes": @(json.length)};
    [conn.delayedQueue addObject:entry];
    conn.delayedBytes += json.length;
    _delayedTotalBytes += json.length;
    while (conn.delayedQueue.count > 1 &&
           (conn.delayedQueue.count > kLANDelayedMaxEntries ||
            conn.delayedBytes > kLANDelayedMaxBytesPerConn ||
            _delayedTotalBytes > kLANDelayedMaxBytesTotal)) {
        NSDictionary *oldest = conn.delayedQueue.firstObject;
        NSUInteger bytes = [oldest[@"bytes"] unsignedIntegerValue];
        [conn.delayedQueue removeObjectAtIndex:0];
        conn.delayedBytes -= MIN(conn.delayedBytes, bytes);
        _delayedTotalBytes -= MIN(_delayedTotalBytes, bytes);
        conn.spectatorLagged = YES;
    }
    if (_delayedTotalBytes > kLANDelayedMaxBytesTotal &&
        [conn.delayedQueue containsObject:entry]) {
        // One oversize packet cannot blow the global budget.
        [conn.delayedQueue removeObject:entry];
        conn.delayedBytes -= MIN(conn.delayedBytes, json.length);
        _delayedTotalBytes -= MIN(_delayedTotalBytes, json.length);
        if (!conn.delayedQueue.count) {
            [conn enqueueDictionary:@{@"t": @"error",
                @"reason": @"spectator_lag"}];
        } else {
            conn.spectatorLagged = YES;
        }
        return YES;
    }
    [self scheduleDelayedFlush:conn];
    return YES;
}
#pragma mark Admission (proof-before-admission, sec2)
- (NSDictionary *)welcomePacketForConn:(HSLANConnection *)conn
                                 peers:(NSArray *)peers
                               pending:(NSDictionary *)pending {
    return @{
        @"t": @"welcome", @"v": @1,
        @"id": self.selfID,
        @"hostId": self.selfID,
        @"yourId": conn.peerID ?: @"",
        @"host": @{@"id": self.selfID, @"name": self.selfName},
        @"room": self.roomName ?: @"",
        @"peers": peers ?: @[],
        @"resumeToken": pending[@"reservedToken"],
        @"token": pending[@"reservedToken"],
        @"caps": pending[@"caps"],
        @"seq": @(_hostSeq),
        @"resumed": pending[@"tokenOK"],
        @"auth": conn.authLevel ?: @"plain",
        @"role": conn.role ?: @"player",
        @"requestedRole": conn.requestedRole ?: @"player",
        @"trust": conn.trust ?: @"code",
        @"verified": @(conn.identityVerified),
        @"template": _roomTemplate ?: [NSNull null],
        @"enc": @{@"suite": @"P256-AES256GCM",
                  @"auth": conn.authLevel ?: @"plain"},
    };
}
// Move a provisional join into the room. For encrypted joins
// this runs only after the first valid sealed frame (reader
// dispatch); plaintext legacy joins admit immediately. Until
// here the joiner is not in peers, receives no relay/replay,
// cannot evict a live member and does not mutate any seat —
// an unproven QR claim therefore occupies nothing but its own
// socket, bounded by the proof timeout.
- (void)admitPendingClient:(HSLANConnection *)conn
               proofPacket:(NSDictionary *)proofPacket {
    NSDictionary *pending = conn.pendingAdmission;
    if (!pending || conn.authed || conn.closed || !self.isHost ||
        ![self.state isEqualToString:@"hosting"] ||
        ![_clients containsObject:conn])
        return;
    if (conn.proofRequired && !conn.identityVerified) {
        // device-proof gate: only a sealed enc-ack carrying a
        // valid deviceProof over this session's nonces admits.
        BOOL ok = [proofPacket[@"t"] isEqualToString:@"enc-ack"] &&
            HSLANVerifyDeviceProof(conn.devicePub, conn.peerID,
                conn.proofClientNonceB64, conn.proofHostNonceB64,
                proofPacket[@"deviceProof"]);
        if (!ok) {
            [self rejectClient:conn reason:@"bad_hello"];
            return;
        }
        conn.identityVerified = YES;
        if (conn.registerTrustAfterProof &&
            self.trustedSet.count < kLANMaxTrustEntries) {
            [self.trustedSet addObject:conn.fingerprint];
            [self persistTrustSets];
        }
        conn.registerTrustAfterProof = NO;
    }
    NSString *pid = pending[@"pid"];
    BOOL tokenOK = HSLANBoolValue(pending[@"tokenOK"]);
    BOOL identityMatch = HSLANBoolValue(pending[@"identityMatch"]);
    if ([self.blockedSet containsObject:conn.fingerprint] ||
        [self.blockedSet containsObject:conn.legacyFingerprint]) {
        [self rejectClient:conn reason:@"blocked"];
        return;
    }
    HSLANConnection *liveOther = nil;
    NSMutableSet *members = [NSMutableSet setWithObject:self.selfID];
    NSInteger spectators = 0;
    for (HSLANConnection *other in _clients) {
        if (other == conn || !other.peerID) continue;
        if (other.authed && [other.peerID isEqualToString:pid])
            liveOther = other;
        if (other.authed || other.proofPending) {
            [members addObject:other.peerID];
            if (HSLANReadonlyRole(other.role ?: @"player"))
                spectators++;
        }
    }
    [self purgeExpiredSeats];
    for (NSString *seatID in _seats) {
        if ([_seats[seatID][@"awaySince"] doubleValue] > 0)
            [members addObject:seatID];
    }
    if (liveOther && !tokenOK && !identityMatch) {
        [self rejectClient:conn reason:@"id_in_use"];
        return;
    }
    if (![members containsObject:pid]) {
        BOOL full = HSLANReadonlyRole(conn.role ?: @"player")
            ? spectators >= (NSInteger)kLANMaxSpectators
            : (NSInteger)members.count >= kLANMaxRoomMembers;
        if (full) {
            [self rejectClient:conn reason:@"room_full"];
            return;
        }
    }
    NSMutableDictionary *seat = _seats[pid];
    if (liveOther) {
        // Same device resuming/reclaiming: evict the stale socket
        // only now, after proof, never on an unproven hello.
        liveOther.authed = NO;
        [self dropClient:liveOther keepSeat:NO];
    }
    if (!seat) {
        seat = [NSMutableDictionary dictionary];
        _seats[pid] = seat;
    }
    // Replay floor: room seq at first admission, preserved
    // only across a token-verified resume of this seat. A
    // fresh/reclaimed seat starts at the current seq, so a
    // later resume can never replay history from before this
    // member first joined (mirrors Android replayFromSeq).
    uint64_t joinSeq = (tokenOK &&
            [seat[@"joinSeq"] isKindOfClass:NSNumber.class])
        ? [seat[@"joinSeq"] unsignedLongLongValue] : _hostSeq;
    seat[@"joinSeq"] = @(joinSeq);
    // Resume tokens rotate on every admission: a captured token
    // dies the moment the real member rejoins.
    seat[@"token"] = pending[@"reservedToken"];
    seat[@"name"] = conn.peerName ?: @"";
    seat[@"awaySince"] = @0;
    seat[@"role"] = conn.role ?: @"player";
    seat[@"auth"] = conn.authLevel ?: @"plain";
    if (conn.identityVerified)
        seat[@"fingerprint"] = conn.fingerprint;
    else if (!identityMatch)
        [seat removeObjectForKey:@"fingerprint"];
    conn.pendingAdmission = nil;
    conn.proofPending = NO;
    conn.authed = YES;
    [self refreshHostPeers];
    if (!HSLANBoolValue(pending[@"welcomeSent"]))
        [conn enqueueDictionary:[self welcomePacketForConn:conn
                                                     peers:self.peers
                                                   pending:pending]];
    // Replay is resume-only (sec2): a fresh joiner presenting
    // lastSeq=0 gets no room history, only the welcome seq
    // baseline and whatever the host page snapshots to it.
    BOOL needSnapshot = NO;
    uint64_t replayedThrough = 0;
    NSArray<NSString *> *caps = pending[@"caps"];
    if (tokenOK && [caps containsObject:@"replay-log"] &&
        HSLANBoolValue(pending[@"hasLastSeq"])) {
        uint64_t lastSeq =
            [pending[@"lastSeq"] unsignedLongLongValue];
        // Never replay at or below the seat's first-join seq,
        // however small a lastSeq the resuming peer claims.
        uint64_t floor = MAX(lastSeq, joinSeq);
        uint64_t oldest = _replayLog.count
            ? [_replayLog.firstObject[@"seq"] unsignedLongLongValue]
            : _hostSeq + 1;
        if (lastSeq > _hostSeq ||
            (floor < _hostSeq && oldest > floor + 1)) {
            needSnapshot = YES;
            [conn enqueueDictionary:@{
                @"t": @"need_snapshot", @"seq": @(_hostSeq)}];
        } else {
            for (NSDictionary *entry in [_replayLog copy]) {
                NSDictionary *logged = entry[@"packet"];
                if ([entry[@"seq"] unsignedLongLongValue] <= floor)
                    continue;
                NSString *loggedTo = logged[@"to"];
                if (loggedTo.length &&
                    ![loggedTo isEqualToString:pid])
                    continue;
                NSMutableDictionary *replay = [logged mutableCopy];
                replay[@"replay"] = @YES;
                [self enqueueMsg:replay toClient:conn
                        loggedAt:[entry[@"loggedAt"] doubleValue]];
                replayedThrough =
                    [entry[@"seq"] unsignedLongLongValue];
            }
        }
    }
    [self broadcastPeers];
    // State-sync hook: the host page should answer by sending a
    // snapshot directed to peerJoined.id (see HSLAN.h). On a
    // replayed resume it may skip the snapshot unless
    // needSnapshot is set.
    [self emitEvent:@{
        @"kind": @"sync",
        @"peerJoined": @{@"id": pid,
                         @"name": conn.peerName ?: @"",
                         @"host": @NO,
                         @"role": conn.role ?: @"player",
                         @"requestedRole":
                             conn.requestedRole ?: @"player",
                         @"trust": conn.trust ?: @"code",
                         @"fingerprint": conn.fingerprint ?: @"",
                         @"verified": @(conn.identityVerified)},
        @"peers": self.peers,
        @"room": self.roomName ?: @"",
        @"resumed": @(tokenOK),
        @"needSnapshot": @(needSnapshot),
        @"replayedThrough": @(replayedThrough),
    }];
}
- (void)handleHostPacket:(NSDictionary *)packet
              fromClient:(HSLANConnection *)conn
                    type:(NSString *)type {
    if (!conn.authed) {
        if ([type isEqualToString:@"enc-ack"]) {
            // The reader normally admits on this sealed frame
            // before dispatch; a plaintext enc-ack proves
            // nothing and is refused.
            if (conn.proofPending && conn.encActive)
                [self admitPendingClient:conn proofPacket:packet];
            else
                [self rejectClient:conn reason:@"bad_hello"];
            return;
        }
        if (![type isEqualToString:@"hello"]) {
            [self rejectClient:conn reason:@"bad_hello"];
            return;
        }
        id helloVersion = packet[@"v"];
        if (![helloVersion isKindOfClass:NSNumber.class] ||
            [helloVersion integerValue] != 1) {
            [self rejectClient:conn reason:@"bad_version"];
            return;
        }
        // Identity validation: empty, over-long, control-bearing or
        // host-impersonating ids are refused, never silently fixed.
        NSString *rawID = [packet[@"id"] isKindOfClass:NSString.class]
            ? packet[@"id"] : nil;
        NSString *pid = HSLANSanitized(rawID, 64);
        if (!rawID.length || rawID.length > 64 || !pid.length ||
            ![pid isEqualToString:rawID] ||
            [pid isEqualToString:self.selfID]) {
            [self rejectClient:conn reason:@"bad_hello"];
            return;
        }
        NSString *name = HSLANSanitized(packet[@"name"],
                                        kLANMaxNameLength);
        if (!name.length) name = @"StarDock";
        // LAN v2 negotiation. A malformed enc block is refused,
        // never silently downgraded to plaintext; a plaintext
        // (pre-v2) hello is refused only when the host enabled
        // encryptionOnly, otherwise labelled plain in the UI.
        NSArray<NSString *> *caps =
            HSLANNegotiatedCaps(packet[@"caps"]);
        NSDictionary *encBlock = nil;
        if (packet[@"enc"]) {
            encBlock = HSLANValidatedEncBlock(packet[@"enc"]);
            if (!encBlock) {
                [self rejectClient:conn reason:@"bad_enc"];
                return;
            }
        } else if (self.encryptionOnly) {
            [self rejectClient:conn reason:@"enc_required"];
            return;
        }
        [self purgeExpiredSeats];
        NSString *requestedRole = HSLANNormalizeRole(packet[@"role"]);
        // Device identity (device-proof unified): cap+devicePub
        // is proofBound — fingerprint is hash(devicePub) but
        // identityVerified stays NO until the enc-ack proof.
        // No cap = legacy unverified (devicePub ignored for
        // trust; its fingerprint still matches blocks). A
        // malformed proofBound key is a hard failure.
        BOOL proofBound = [caps containsObject:@"device-proof"] &&
            packet[@"devicePub"] != nil;
        NSString *pubFingerprint =
            HSLANDevicePubFingerprint(packet[@"devicePub"]);
        if (proofBound && !pubFingerprint) {
            [self rejectClient:conn reason:@"bad_hello"];
            return;
        }
        if (proofBound && !encBlock) {
            [self rejectClient:conn reason:@"enc_required"];
            return;
        }
        NSString *deviceKey =
            [packet[@"deviceKey"] isKindOfClass:NSString.class]
                ? packet[@"deviceKey"] : pid;
        conn.peerID = pid;
        conn.peerName = name;
        if (![caps containsObject:@"roles"])
            requestedRole = @"player";
        conn.requestedRole = requestedRole;
        conn.role = requestedRole;
        conn.identityVerified = NO;
        conn.proofRequired = proofBound;
        conn.devicePub = proofBound ? packet[@"devicePub"] : nil;
        conn.proofClientNonceB64 = encBlock
            ? [encBlock[@"nonce"] base64EncodedStringWithOptions:0]
            : nil;
        conn.legacyFingerprint = HSLANDeviceFingerprint(deviceKey);
        conn.fingerprint = proofBound ? pubFingerprint
            : conn.legacyFingerprint;
        // Blocked applies on EVERY join path (code, QR, approve,
        // resume), matched on proven/legacy/pub fingerprints.
        if ([self.blockedSet containsObject:conn.fingerprint] ||
            [self.blockedSet containsObject:conn.legacyFingerprint] ||
            (pubFingerprint &&
             [self.blockedSet containsObject:pubFingerprint])) {
            [self rejectClient:conn reason:@"blocked"];
            return;
        }
        NSString *token = [packet[@"resumeToken"]
            isKindOfClass:NSString.class] ? packet[@"resumeToken"]
            : ([packet[@"token"] isKindOfClass:NSString.class]
                   ? packet[@"token"] : nil);
        NSMutableDictionary *seat = _seats[pid];
        BOOL tokenMatches = token.length && seat &&
            HSLANConstantTimeEqual(token, seat[@"token"] ?: @"");
        // Resume is bound to the seat's device and auth level: a
        // stolen token alone cannot reclaim a seat that was
        // established by a verified device or via QR secret.
        // Provisional match only: admission still requires the
        // enc-ack deviceProof before the seat is mutated.
        BOOL identityMatch = conn.proofRequired && seat &&
            [seat[@"fingerprint"] isEqualToString:conn.fingerprint];
        BOOL seatBound = seat[@"fingerprint"] != nil;
        BOOL authOK = ![seat[@"auth"] isEqualToString:@"qr"] ||
            [encBlock[@"auth"] isEqualToString:@"qr"];
        BOOL tokenOK = tokenMatches && authOK &&
            (!seatBound || identityMatch);
        if (token.length && seat && !tokenMatches && !identityMatch) {
            // Token guessing / seat probing feeds the same
            // per-IP limiter as bad pairing codes.
            [self recordCodeFailureForIP:conn.remoteAddress];
        }
        // A live member or retained seat cannot be claimed by a
        // fresh joiner who merely knows the room code: reclaim
        // needs the resume token or the seat's verified device.
        BOOL liveOther = NO, pendingOther = NO;
        for (HSLANConnection *other in _clients) {
            if (other == conn ||
                ![other.peerID isEqualToString:pid])
                continue;
            if (other.authed) liveOther = YES;
            if (other.proofPending) pendingOther = YES;
        }
        BOOL awaySeat = seat &&
            [seat[@"awaySince"] doubleValue] > 0;
        if ((liveOther || pendingOther || awaySeat) &&
            !tokenOK && !identityMatch) {
            [self rejectClient:conn reason:@"id_in_use"];
            return;
        }
        if (!tokenOK && !conn.approvedJoin) {
            // A presented code is always judged as a code: a
            // non-empty wrong code records a pairing-code
            // failure and is refused, even with approve=true
            // (and even for a trusted fingerprint) — otherwise
            // the approve flag turns code guessing into an
            // uncounted oracle. Only a code-less hello may take
            // the approve path. Mirrors desktop/Android.
            id codeValue = packet[@"code"];
            if (codeValue && codeValue != NSNull.null &&
                ![codeValue isKindOfClass:NSString.class]) {
                [self rejectClient:conn reason:@"bad_hello"];
                return;
            }
            NSString *code0 = [codeValue
                isKindOfClass:NSString.class] ? codeValue : @"";
            BOOL hasCode = code0.length > 0;
            BOOL codeOK = hasCode && self.pairingCode.length &&
                HSLANConstantTimeEqual(code0, self.pairingCode);
            BOOL approveReq = !hasCode &&
                HSLANBoolValue(packet[@"approve"]) &&
                [caps containsObject:@"approve"];
            // The cooldown binds every credential-less path:
            // switching to approve/trusted cannot bypass the
            // pairing-code rate limit. (A valid resume token and
            // an explicit host approval are separate credentials
            // and are handled above/outside this branch.)
            if ([self codeCooldownActiveForIP:conn.remoteAddress]) {
                [self rejectClient:conn reason:@"rate_limited"];
                return;
            }
            if (hasCode && !codeOK) {
                [self recordCodeFailureForIP:conn.remoteAddress];
                [self rejectClient:conn reason:@"bad_code"];
                return;
            }
            if (approveReq) {
                if (!self.allowApprove) {
                    [self recordCodeFailureForIP:conn.remoteAddress];
                    [self rejectClient:conn
                                reason:@"approve_disabled"];
                    return;
                }
                if (conn.proofRequired &&
                    [self.trustedSet
                        containsObject:conn.fingerprint]) {
                    conn.trustedAuto = YES;
                    conn.trust = @"trusted";
                } else {
                    if (!_pendingApprovals)
                        _pendingApprovals =
                            [NSMutableDictionary dictionary];
                    // One pending request per source IP, per
                    // device and per peerId, plus the global
                    // cap: prompt-spam cannot fill the host's
                    // approval queue, and a claimant who merely
                    // copies a peerId cannot stack a second
                    // prompt for the same id (mirrors
                    // desktop/Android approval_pending).
                    BOOL duplicate = NO;
                    BOOL duplicatePeer = NO;
                    for (NSDictionary *pend in
                         _pendingApprovals.allValues) {
                        HSLANConnection *other = pend[@"conn"];
                        if ([other.peerID isEqualToString:pid])
                            duplicatePeer = YES;
                        if ([other.remoteAddress
                                isEqualToString:conn.remoteAddress] ||
                            [pend[@"fingerprint"]
                                isEqualToString:conn.fingerprint])
                            duplicate = YES;
                    }
                    if (duplicatePeer) {
                        [self recordCodeFailureForIP:
                            conn.remoteAddress];
                        [self rejectClient:conn
                                    reason:@"approval_pending"];
                        return;
                    }
                    if (duplicate ||
                        _pendingApprovals.count >=
                            kLANMaxPendingApprovals) {
                        [self recordCodeFailureForIP:
                            conn.remoteAddress];
                        [self rejectClient:conn
                                    reason:@"rate_limited"];
                        return;
                    }
                    NSString *requestId =
                        NSUUID.UUID.UUIDString;
                    _pendingApprovals[requestId] = @{
                        @"conn": conn, @"packet": packet,
                        @"fingerprint": conn.fingerprint,
                        @"legacyFingerprint":
                            conn.legacyFingerprint,
                        @"proofRequired": @(conn.proofRequired),
                        @"proofBound": @(conn.proofRequired)};
                    conn.approvalPending = YES;
                    [conn enqueueDictionary:@{
                        @"t": @"pending",
                        @"reason": @"awaiting_approval"}];
                    [self emitEvent:@{
                        @"kind": @"join-request",
                        @"requestId": requestId,
                        @"id": pid, @"name": name,
                        @"role": requestedRole,
                        @"fingerprint": conn.fingerprint,
                        @"proofRequired": @(conn.proofRequired),
                        @"proofBound": @(conn.proofRequired)}];
                    __weak typeof(self) weakSelf = self;
                    dispatch_after(dispatch_time(
                        DISPATCH_TIME_NOW,
                        (int64_t)(kLANApproveTimeout *
                                  NSEC_PER_SEC)),
                        dispatch_get_main_queue(), ^{
                        HSLANManager *strongSelf = weakSelf;
                        if (strongSelf &&
                            strongSelf->_pendingApprovals[requestId]) {
                            [strongSelf->_pendingApprovals
                                removeObjectForKey:requestId];
                            conn.approvalPending = NO;
                            [strongSelf recordCodeFailureForIP:
                                conn.remoteAddress];
                            [strongSelf rejectClient:conn
                                reason:@"approval_timeout"];
                        }
                    });
                    return;
                }
            } else if (!codeOK) {
                [self recordCodeFailureForIP:conn.remoteAddress];
                [self rejectClient:conn reason:@"bad_code"];
                return;
            } else {
                [_codeFailures
                    removeObjectForKey:conn.remoteAddress ?: @""];
            }
        }
        if (!conn.trust)
            conn.trust = tokenOK ? @"resume" : @"code";
        // Role is host-assigned (see HSLANAssignedRole): seat
        // role on resume/reclaim, requested role only when the
        // host explicitly approved it, downgraded otherwise.
        NSString *seatRole = (tokenOK || identityMatch)
            ? seat[@"role"] : nil;
        conn.role = HSLANAssignedRole(requestedRole, _roomTemplate,
                                      conn.approvedJoin, seatRole);
        // Room capacity counts the host, live members,
        // proof-pending reservations and retained away seats;
        // the same id resuming/replacing itself does not double.
        NSMutableSet *members = [NSMutableSet setWithObject:self.selfID];
        NSInteger spectators = 0;
        NSInteger proofPendingFromIP = 0;
        for (HSLANConnection *other in _clients) {
            if (other == conn || !other.peerID) continue;
            if (other.authed || other.proofPending) {
                [members addObject:other.peerID];
                if (HSLANReadonlyRole(other.role ?: @"player"))
                    spectators++;
            }
            if (other.proofPending &&
                [other.remoteAddress
                    isEqualToString:conn.remoteAddress])
                proofPendingFromIP++;
        }
        for (NSString *seatID in _seats) {
            if ([_seats[seatID][@"awaySince"] doubleValue] > 0)
                [members addObject:seatID];
        }
        if (![members containsObject:pid]) {
            BOOL full = HSLANReadonlyRole(conn.role ?: @"player")
                ? spectators >= (NSInteger)kLANMaxSpectators
                : (NSInteger)members.count >= kLANMaxRoomMembers;
            if (full) {
                [self rejectClient:conn reason:@"room_full"];
                return;
            }
        }
        if (encBlock &&
            proofPendingFromIP >= (NSInteger)kLANMaxProofPendingPerIP) {
            [self rejectClient:conn reason:@"rate_limited"];
            return;
        }
        conn.peerCaps = caps;
        conn.chunkEnabled = [caps containsObject:@"chunk"];
        NSString *reservedToken = HSLANNewResumeToken();
        id lastSeqValue = packet[@"lastSeq"];
        NSMutableDictionary *pending = [@{
            @"pid": pid,
            @"caps": caps,
            @"tokenOK": @(tokenOK),
            @"identityMatch": @(identityMatch),
            @"reservedToken": reservedToken,
            @"hasLastSeq":
                @([lastSeqValue isKindOfClass:NSNumber.class]),
            @"lastSeq": [lastSeqValue isKindOfClass:NSNumber.class]
                ? lastSeqValue : @0,
            @"welcomeSent": @NO,
        } mutableCopy];
        conn.pendingAdmission = pending;
        if (encBlock) {
            // Derive before any admission state changes: failure
            // here is a plain reject, no half-joined member.
            SecKeyRef priv = NULL;
            NSData *pub = nil;
            NSString *auth = encBlock[@"auth"];
            NSData *hostNonce = HSLANRandomData(16);
            NSData *shared = nil;
            if (HSLANGenerateEphemeral(&priv, &pub)) {
                shared = HSLANECDHSharedSecret(priv, encBlock[@"eph"]);
                CFRelease(priv);
            }
            NSData *psk = [auth isEqualToString:@"qr"]
                ? _hostSecret : nil;
            NSData *c2h = nil, *h2c = nil;
            if (!shared ||
                !HSLANDeriveSessionKeys(shared, psk,
                                        encBlock[@"nonce"],
                                        hostNonce, &c2h, &h2c)) {
                conn.pendingAdmission = nil;
                [self rejectClient:conn reason:@"bad_enc"];
                return;
            }
            NSDictionary *hostEnc =
                HSLANEncBlock(pub, hostNonce, auth);
            // enc-hello goes out plaintext (keys install right
            // after; enqueue serialises synchronously), then the
            // provisional welcome is sealed. The member is NOT
            // admitted yet: no peers broadcast, no sync hook, no
            // replay, no seat mutation and no eviction until its
            // first valid sealed frame proves key/secret
            // possession (admitPendingClient:).
            conn.proofHostNonceB64 =
                [hostNonce base64EncodedStringWithOptions:0];
            NSMutableDictionary *encHello = [@{
                @"t": @"enc-hello", @"enc": hostEnc,
                @"caps": HSLANCaps(),
            } mutableCopy];
            [encHello addEntriesFromDictionary:hostEnc];
            [conn enqueueDictionary:encHello];
            [conn installEncryptionSendKey:h2c recvKey:c2h
                                      auth:auth];
            if (![caps containsObject:@"enc"])
                caps = [caps arrayByAddingObject:@"enc"];
            conn.peerCaps = caps;
            pending[@"caps"] = caps;
            conn.proofPending = YES;
            conn.proofDispatched = NO;
            [self refreshHostPeers];
            if (!conn.proofRequired) {
                // Legacy enc peer: provisional welcome sealed now
                // (existing dialect); admission on first sealed
                // frame. device-proof peers get enc-hello only —
                // welcome/roster/resumeToken/replay are withheld
                // until the enc-ack deviceProof verifies.
                NSMutableArray *welcomePeers =
                    [self.peers mutableCopy];
                BOOL listed = NO;
                for (NSDictionary *peer in welcomePeers)
                    if ([peer[@"id"] isEqualToString:pid])
                        listed = YES;
                if (!listed) {
                    [welcomePeers addObject:@{
                        @"id": pid, @"name": name, @"host": @NO,
                        @"auth": auth, @"enc": auth,
                        @"role": conn.role, @"trust": conn.trust,
                        @"fingerprint": conn.fingerprint ?: @"",
                        @"verified": @NO}];
                }
                pending[@"welcomeSent"] = @YES;
                [conn enqueueDictionary:
                    [self welcomePacketForConn:conn
                                         peers:welcomePeers
                                       pending:pending]];
            }
            __weak typeof(self) weakSelf = self;
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                (int64_t)(kLANProofTimeout * NSEC_PER_SEC)),
                dispatch_get_main_queue(), ^{
                HSLANManager *strongSelf = weakSelf;
                if (strongSelf && conn.proofPending &&
                    [conn.pendingAdmission[@"reservedToken"]
                        isEqualToString:reservedToken] &&
                    [strongSelf->_clients containsObject:conn]) {
                    [strongSelf recordCodeFailureForIP:
                        conn.remoteAddress];
                    [strongSelf dropClient:conn keepSeat:NO];
                }
            });
            return;
        }
        [conn markPlaintext];
        // Plaintext legacy joins cannot prove anything; they are
        // admitted immediately and labelled plain (or refused
        // above when encryptionOnly is on).
        [self admitPendingClient:conn proofPacket:nil];
        return;
    }
    if ([type isEqualToString:@"msg"]) {
        if (HSLANReadonlyRole(conn.role ?: @"player")) {
            [conn enqueueDictionary:@{@"t": @"error",
                @"reason": @"role_readonly"}];
            return;
        }
        id data = packet[@"data"];
        if (data == nil) return;
        NSString *to = [packet[@"to"] isKindOfClass:NSString.class]
            ? HSLANSanitized(packet[@"to"], 64) : nil;
        NSMutableDictionary *relay = [@{
            @"t": @"msg", @"data": data,
            @"from": conn.peerID ?: @"",
            @"fromName": conn.peerName ?: @"",
        } mutableCopy];
        if (to.length) relay[@"to"] = to;
        if (!HSLANJSONData(relay, kLANMaxChunkedPacket)) return;
        [self stampSeqAndLogRelay:relay];
        NSTimeInterval now = NSDate.date.timeIntervalSince1970;
        if (to.length && [to isEqualToString:self.selfID]) {
            [self deliverMessage:relay];
        } else if (to.length && [to isEqualToString:conn.peerID]) {
            [conn enqueueDictionary:relay]; // directed to self: echo
        } else if (to.length) {
            for (HSLANConnection *other in _clients) {
                if (other.authed && [other.peerID isEqualToString:to]) {
                    [self enqueueMsg:relay toClient:other
                            loggedAt:now];
                    break;
                }
            }
            // Away target: retained in the replay log and
            // delivered on resume; unknown target: logged but
            // never claimed (ring eviction bounds it).
        } else {
            for (HSLANConnection *other in [_clients copy]) {
                if (other != conn && other.authed)
                    [self enqueueMsg:relay toClient:other
                            loggedAt:now];
            }
            [self deliverMessage:relay]; // host page sees broadcasts
        }
    } else if ([type isEqualToString:@"bye"]) {
        [self dropClient:conn keepSeat:NO];
    }
    // A second hello / stray enc-ack from an authed member is
    // ignored.
}
- (void)deliverMessage:(NSDictionary *)packet {
    if (!self.onMessage) return;
    NSMutableDictionary *detail = [NSMutableDictionary dictionary];
    if (packet[@"data"] != nil) detail[@"data"] = packet[@"data"];
    if ([packet[@"from"] isKindOfClass:NSString.class])
        detail[@"from"] = packet[@"from"];
    if ([packet[@"fromName"] isKindOfClass:NSString.class])
        detail[@"fromName"] = packet[@"fromName"];
    if ([packet[@"to"] isKindOfClass:NSString.class])
        detail[@"to"] = packet[@"to"];
    if ([packet[@"seq"] isKindOfClass:NSNumber.class])
        detail[@"seq"] = packet[@"seq"];
    self.onMessage(detail);
}

#pragma mark Sending / heartbeat / teardown

- (BOOL)sendData:(id)data to:(NSString *)peerID {
    if (!self.isHost && HSLANReadonlyRole(self.selfRole)) {
        [self emitErrorCode:@"role_readonly"
                    message:@"Spectator/display roles are read-only"];
        return NO;
    }
    if (data == nil) data = NSNull.null;
    if (![NSJSONSerialization isValidJSONObject:@[data]]) {
        [self emitErrorCode:@"invalid_data"
                    message:@"Data is not JSON-serializable"];
        return NO;
    }
    NSMutableDictionary *packet = [@{@"t": @"msg", @"data": data}
        mutableCopy];
    if (peerID.length) packet[@"to"] = peerID;
    NSData *packetJSON = HSLANJSONData(packet, kLANMaxChunkedPacket);
    if (!packetJSON) {
        [self emitErrorCode:@"message_too_large"
                    message:@"Message exceeds the 8MB chunked cap"];
        return NO;
    }
    BOOL oversize = packetJSON.length > kLANChunkThreshold;
    BOOL directedToSelf = peerID.length &&
        [peerID isEqualToString:self.selfID];
    if ([self.state isEqualToString:@"hosting"]) {
        NSMutableDictionary *relay = [packet mutableCopy];
        relay[@"from"] = self.selfID;
        relay[@"fromName"] = self.selfName;
        if (directedToSelf) {
            [self stampSeqAndLogRelay:relay];
            [self deliverMessage:relay];
            return YES;
        }
        NSMutableArray<HSLANConnection *> *targets =
            [NSMutableArray array];
        for (HSLANConnection *conn in [_clients copy]) {
            if (!conn.authed) continue;
            if (peerID.length && ![conn.peerID isEqualToString:peerID])
                continue;
            [targets addObject:conn];
        }
        // Directed to an away seat: accept into the replay log;
        // it is delivered when that peer resumes.
        BOOL awayTarget = peerID.length && !targets.count &&
            _seats[peerID] &&
            [_seats[peerID][@"awaySince"] doubleValue] > 0;
        if (peerID.length && !targets.count && !awayTarget) {
            [self emitErrorCode:@"peer_not_found"
                        message:@"Directed peer is not in the room"];
            return NO;
        }
        if (oversize) {
            for (HSLANConnection *conn in targets) {
                if (!conn.chunkEnabled) {
                    [self emitErrorCode:@"message_too_large"
                        message:@"Peer does not support chunked "
                                 "messages over 120KB"];
                    return NO;
                }
            }
        }
        [self stampSeqAndLogRelay:relay];
        BOOL sent = awayTarget;
        // Host-originated msgs take the same spectator-delay
        // path as relays (sec2): no undelayed copy for watchers.
        NSTimeInterval now = NSDate.date.timeIntervalSince1970;
        for (HSLANConnection *conn in targets)
            sent = [self enqueueMsg:relay toClient:conn
                           loggedAt:now] || sent;
        if (targets.count && !sent) {
            [self emitErrorCode:@"send_failed"
                        message:@"Message could not be queued"];
            return NO;
        }
        return YES; // broadcast to an empty room succeeds vacuously
    }
    if ([self.state isEqualToString:@"connected"] && _hostConnection) {
        if (directedToSelf) {
            NSMutableDictionary *local = [packet mutableCopy];
            local[@"from"] = self.selfID;
            local[@"fromName"] = self.selfName;
            [self deliverMessage:local];
            return YES;
        }
        if (oversize &&
            ![_hostCaps containsObject:@"chunk"]) {
            [self emitErrorCode:@"message_too_large"
                message:@"Host does not support chunked messages "
                         "over 120KB"];
            return NO;
        }
        BOOL sent = [_hostConnection enqueueDictionary:packet];
        if (!sent) {
            [self emitErrorCode:@"send_failed"
                        message:@"Message could not be queued"];
        }
        return sent;
    }
    if (self.reconnecting) {
        if (directedToSelf) {
            NSMutableDictionary *local = [packet mutableCopy];
            local[@"from"] = self.selfID;
            local[@"fromName"] = self.selfName;
            [self deliverMessage:local];
            return YES;
        }
        if (_pendingSends.count >= kLANMaxQueuedSends) {
            [self emitErrorCode:@"queue_full"
                        message:@"Reconnect send queue is full"];
            return NO;
        }
        [_pendingSends addObject:[packet copy]];
        return YES;
    }
    [self emitErrorCode:@"not_connected"
                message:@"Not in a LAN room"];
    return NO;
}
- (void)startHeartbeat {
    if (_heartbeat) return;
    _heartbeat = [NSTimer scheduledTimerWithTimeInterval:kLANPingInterval
        target:self selector:@selector(heartbeatTick)
        userInfo:nil repeats:YES];
}
- (void)stopHeartbeat {
    [_heartbeat invalidate];
    _heartbeat = nil;
}
- (void)heartbeatTick {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    NSNumber *ts = @((long long)(now * 1000.0));
    if (self.isHost) {
        NSUInteger seatsBefore = _seats.count;
        [self purgeExpiredSeats];
        if (_seats.count != seatsBefore) [self broadcastPeers];
        for (HSLANConnection *conn in [_clients copy]) {
            if (!conn.authed) continue;
            if (now - conn.lastSeen > kLANDeadAfter) {
                [self dropClient:conn keepSeat:YES];
            } else {
                [conn enqueueDictionary:@{@"t": @"ping", @"ts": ts}];
            }
        }
    } else if (_hostConnection &&
               [self.state isEqualToString:@"connected"]) {
        if (now - _hostConnection.lastSeen > kLANDeadAfter) {
            // Closing wakes the reader; connectionClosed enters the
            // reconnect path (host_timeout only if it gives up).
            [_hostConnection close];
        } else {
            [_hostConnection enqueueDictionary:
                @{@"t": @"ping", @"ts": ts}];
        }
    }
}
// Ends a joiner session without sending bye (reject / host_left /
// protocol-fatal / give-up). lastError is preserved for the panel.
- (void)finishClientSession {
    _intentionalDisconnect = YES;
    _reconnectGeneration++;
    _awaitingWelcome = NO;
    _hasConnected = NO;
    [self stopHeartbeat];
    if (_hostConnection) {
        [_hostConnection close];
        _hostConnection = nil;
    }
    [_pendingSends removeAllObjects];
    _joinAddress = nil;
    _resumeToken = nil;
    _joinCode = nil;
    _pendingRoomName = nil;
    _joinSecret = nil;
    _joinAuth = nil;
    _joinApprove = NO;
    _joinRole = nil;
    _hostCaps = nil;
    _lastSeq = 0;
    self.isHost = NO;
    self.roomName = nil;
    self.peers = @[];
    [self setStateAndNotify:@"idle"];
}
- (void)disconnect {
    BOOL wasHosting = self.isHost;
    _intentionalDisconnect = YES;
    _reconnectGeneration++;
    _awaitingWelcome = NO;
    _hasConnected = NO;
    [self stopHeartbeat];
    if (wasHosting) {
        NSArray *clients = [_clients copy];
        [_clients removeAllObjects];
        [_pendingApprovals removeAllObjects];
        for (HSLANConnection *conn in clients)
            [self clearDelayedQueue:conn];
        for (HSLANConnection *conn in clients) {
            if (conn.authed) {
                [conn enqueueDictionary:
                    @{@"t": @"bye", @"reason": @"host_left"}];
                [conn closeAfterFlush];
            } else {
                [conn close];
            }
        }
        [_seats removeAllObjects];
        [_codeFailures removeAllObjects];
        [_publishedService stop];
        _publishedService = nil;
        _listenGeneration++; // stale accept loop must not reuse the fd
        if (_listenFD >= 0) {
            shutdown(_listenFD, SHUT_RDWR);
            close(_listenFD);
            _listenFD = -1;
        }
        _listenPort = 0;
    } else if (_hostConnection) {
        [_hostConnection enqueueDictionary:
            @{@"t": @"bye", @"reason": @"user_left"}];
        [_hostConnection closeAfterFlush];
        _hostConnection = nil;
    }
    [_pendingSends removeAllObjects];
    _joinAddress = nil;
    _resumeToken = nil;
    _joinCode = nil;
    _pendingRoomName = nil;
    _joinSecret = nil;
    _joinAuth = nil;
    _joinApprove = NO;
    _joinRole = nil;
    _hostCaps = nil;
    _lastSeq = 0;
    _hostSecret = nil;
    _hostSeq = 0;
    [_replayLog removeAllObjects];
    _replayLogBytes = 0;
    self.isHost = NO;
    self.hostPort = 0;
    _joinViaDirect = NO;
    self.pairingCode = nil;
    self.roomName = nil;
    self.peers = @[];
    [self setStateAndNotify:@"idle"];
}
@end

#pragma mark - Panel UI (liquid glass, bilingual, experimental)

static UIColor *HSLANDynamic(UIColor *light, UIColor *dark) {
    return [UIColor colorWithDynamicProvider:
        ^UIColor *(UITraitCollection *trait) {
            return trait.userInterfaceStyle == UIUserInterfaceStyleDark
                ? dark : light;
        }];
}
static UIColor *HSLANText(void) {
    return HSLANDynamic([UIColor colorWithRed:0.11 green:0.14 blue:0.28 alpha:1],
                        [UIColor colorWithRed:0.96 green:0.97 blue:1 alpha:1]);
}
static UIColor *HSLANSecondary(void) {
    return HSLANDynamic([UIColor colorWithRed:0.35 green:0.40 blue:0.52 alpha:1],
                        [UIColor colorWithWhite:1 alpha:0.62]);
}
static UILabel *HSLANLabel(NSString *text, CGFloat size,
                           UIFontWeight weight, UIColor *color) {
    UILabel *label = [[UILabel alloc] init];
    label.text = text;
    label.font = [[UIFontMetrics defaultMetrics]
        scaledFontForFont:[UIFont systemFontOfSize:size weight:weight]];
    label.adjustsFontForContentSizeCategory = YES;
    label.textColor = color;
    label.numberOfLines = 0;
    return label;
}
static UIView *HSLANCard(void) {
    UIView *card = [[UIView alloc] init];
    UIVisualEffectView *glass = [[UIVisualEffectView alloc]
        initWithEffect:[UIBlurEffect
            effectWithStyle:UIBlurEffectStyleSystemMaterial]];
    glass.frame = card.bounds;
    glass.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                             UIViewAutoresizingFlexibleHeight;
    glass.userInteractionEnabled = NO;
    glass.layer.cornerRadius = 24;
    glass.layer.cornerCurve = kCACornerCurveContinuous;
    glass.clipsToBounds = YES;
    [card addSubview:glass];
    card.layer.cornerRadius = 24;
    card.layer.cornerCurve = kCACornerCurveContinuous;
    card.layer.borderWidth = 0.8;
    card.layer.borderColor = HSLANDynamic(
        [UIColor colorWithWhite:1 alpha:0.65],
        [UIColor colorWithWhite:1 alpha:0.28]).CGColor;
    card.layer.shadowColor = UIColor.blackColor.CGColor;
    card.layer.shadowOpacity = 0.12;
    card.layer.shadowRadius = 16;
    card.layer.shadowOffset = CGSizeMake(0, 6);
    return card;
}
static UIButton *HSLANButton(NSString *title, NSString *symbol,
                             BOOL primary) {
    UIButton *button = [UIButton buttonWithType:UIButtonTypeSystem];
    UIButtonConfiguration *cfg = primary
        ? [UIButtonConfiguration filledButtonConfiguration]
        : [UIButtonConfiguration plainButtonConfiguration];
    cfg.title = title;
    cfg.cornerStyle = UIButtonConfigurationCornerStyleLarge;
    if (primary) {
        cfg.baseBackgroundColor =
            [UIColor colorWithRed:1 green:0.91 blue:0.66 alpha:1];
        cfg.baseForegroundColor =
            [UIColor colorWithRed:0.29 green:0.21 blue:0.01 alpha:1];
    } else {
        cfg.baseForegroundColor = HSLANText();
        cfg.background.backgroundColor = HSLANDynamic(
            [UIColor colorWithWhite:1 alpha:0.65],
            [UIColor colorWithWhite:1 alpha:0.14]);
        cfg.background.strokeColor = HSLANDynamic(
            [UIColor colorWithWhite:1 alpha:0.65],
            [UIColor colorWithWhite:1 alpha:0.28]);
        cfg.background.strokeWidth = 0.8;
    }
    cfg.background.cornerRadius = 18;
    if (symbol) {
        UIImageSymbolConfiguration *symCfg = [UIImageSymbolConfiguration
            configurationWithPointSize:15 weight:UIImageSymbolWeightMedium];
        cfg.image = [UIImage systemImageNamed:symbol
                            withConfiguration:symCfg];
        cfg.imagePadding = 7;
    }
    button.configuration = cfg;
    button.titleLabel.font =
        [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold];
    button.titleLabel.adjustsFontForContentSizeCategory = YES;
    return button;
}

// QR rendering for the host invite link (CoreImage, system only).
static UIImage *HSLANQRImage(NSString *text, CGFloat side) {
    NSData *data = [text dataUsingEncoding:NSUTF8StringEncoding];
    CIFilter *filter = [CIFilter filterWithName:@"CIQRCodeGenerator"];
    if (!filter || !data) return nil;
    [filter setValue:data forKey:@"inputMessage"];
    [filter setValue:@"M" forKey:@"inputCorrectionLevel"];
    CIImage *image = filter.outputImage;
    if (!image) return nil;
    CGFloat scale = side / image.extent.size.width;
    CIImage *scaled = [image imageByApplyingTransform:
        CGAffineTransformMakeScale(scale, scale)];
    CIContext *context = [CIContext contextWithOptions:nil];
    CGImageRef cg = [context createCGImage:scaled fromRect:scaled.extent];
    if (!cg) return nil;
    UIImage *result = [UIImage imageWithCGImage:cg];
    CGImageRelease(cg);
    return result;
}

#pragma mark QR scanner (v3.8, AVFoundation, no third-party library)

// Basic QR scanner for the host's stardock://join invite code.
// Reports the first decoded string once, then dismisses itself;
// the caller validates + confirms before joining anything.
@interface HSLANQRScannerViewController : UIViewController
    <AVCaptureMetadataOutputObjectsDelegate>
@property (nonatomic, copy) void (^onScanned)(NSString *text);
@end
@implementation HSLANQRScannerViewController {
    AVCaptureSession *_session;
    BOOL _reported;
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = L(@"扫码加入");
    self.view.backgroundColor = UIColor.blackColor;
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:L(@"取消") style:UIBarButtonItemStylePlain
               target:self action:@selector(cancelTapped)];
    UILabel *hint = HSLANLabel(
        L(@"把房主屏幕上的联机二维码放进框里"), 15,
        UIFontWeightSemibold, UIColor.whiteColor);
    hint.textAlignment = NSTextAlignmentCenter;
    hint.frame = CGRectMake(24, 24, self.view.bounds.size.width - 48, 44);
    hint.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [self.view addSubview:hint];
    AVAuthorizationStatus status =
        [AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeVideo];
    if (status == AVAuthorizationStatusNotDetermined) {
        __weak typeof(self) weakSelf = self;
        [AVCaptureDevice requestAccessForMediaType:AVMediaTypeVideo
                                 completionHandler:^(BOOL granted) {
            dispatch_async(dispatch_get_main_queue(), ^{
                if (granted) [weakSelf startSession];
                else [weakSelf showCameraDenied];
            });
        }];
    } else if (status == AVAuthorizationStatusAuthorized) {
        [self startSession];
    } else {
        [self showCameraDenied];
    }
}
- (void)startSession {
    AVCaptureDevice *device = [AVCaptureDevice
        defaultDeviceWithMediaType:AVMediaTypeVideo];
    NSError *error = nil;
    AVCaptureDeviceInput *input = device
        ? [AVCaptureDeviceInput deviceInputWithDevice:device error:&error]
        : nil;
    if (!input) {
        [self showMessage:L(@"打不开摄像头，请改用手动输入 IP 和配对码。")];
        return;
    }
    _session = [[AVCaptureSession alloc] init];
    if ([_session canAddInput:input]) [_session addInput:input];
    AVCaptureMetadataOutput *output = [[AVCaptureMetadataOutput alloc] init];
    if ([_session canAddOutput:output]) {
        [_session addOutput:output];
        [output setMetadataObjectsDelegate:self
                                     queue:dispatch_get_main_queue()];
        if ([output.availableMetadataObjectTypes
                containsObject:AVMetadataObjectTypeQRCode]) {
            output.metadataObjectTypes = @[AVMetadataObjectTypeQRCode];
        }
    }
    AVCaptureVideoPreviewLayer *preview =
        [AVCaptureVideoPreviewLayer layerWithSession:_session];
    preview.frame = self.view.bounds;
    preview.videoGravity = AVLayerVideoGravityResizeAspectFill;
    [self.view.layer insertSublayer:preview atIndex:0];
    // Centre scan frame (visual guide only; decoding is full-frame).
    CGFloat side = MIN(self.view.bounds.size.width,
                       self.view.bounds.size.height) * 0.62;
    UIView *frame = [[UIView alloc] initWithFrame:CGRectMake(
        (self.view.bounds.size.width - side) / 2,
        (self.view.bounds.size.height - side) / 2, side, side)];
    frame.layer.borderColor = UIColor.whiteColor.CGColor;
    frame.layer.borderWidth = 2;
    frame.layer.cornerRadius = 18;
    frame.userInteractionEnabled = NO;
    [self.view addSubview:frame];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        [self->_session startRunning];
    });
}
- (void)showCameraDenied {
    [self showMessage:L(@"没有摄像头权限，扫不了码。可到系统设置里允许星坞使用摄像头，或改用手动输入 IP 和配对码。")];
}
- (void)showMessage:(NSString *)message {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:L(@"扫码加入") message:message
                  preferredStyle:UIAlertControllerStyleAlert];
    __weak typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction actionWithTitle:L(@"知道了")
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) { [weakSelf cancelTapped]; }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)captureOutput:(AVCaptureOutput *)output
    didOutputMetadataObjects:(NSArray<__kindof AVMetadataObject *> *)objects
              fromConnection:(AVCaptureConnection *)connection {
    if (_reported) return;
    for (AVMetadataObject *object in objects) {
        if (![object isKindOfClass:AVMetadataMachineReadableCodeObject.class])
            continue;
        NSString *text =
            [(AVMetadataMachineReadableCodeObject *)object stringValue];
        if (!text.length) continue;
        _reported = YES;
        [_session stopRunning];
        void (^callback)(NSString *) = self.onScanned;
        [self dismissViewControllerAnimated:YES completion:^{
            if (callback) callback(text);
        }];
        return;
    }
}
- (void)cancelTapped {
    [_session stopRunning];
    [self dismissViewControllerAnimated:YES completion:nil];
}
- (void)viewWillDisappear:(BOOL)animated {
    [super viewWillDisappear:animated];
    [_session stopRunning];
}
@end

@interface HSLANViewController () <UITextFieldDelegate>
@property (nonatomic, strong) UIScrollView *scrollView;
@property (nonatomic, strong) UIView *contentView;
@property (nonatomic, assign) CGFloat lastLayoutWidth;
// Manual-join fields live across rebuilds: text is preserved and
// discovery-driven rebuilds defer while the user is typing.
@property (nonatomic, weak) UITextField *manualAddressField;
@property (nonatomic, weak) UITextField *manualCodeField;
@property (nonatomic, copy) NSString *manualAddressText;
@property (nonatomic, copy) NSString *manualCodeText;
@property (nonatomic, assign) BOOL rebuildDeferred;
@end

@implementation HSLANViewController
- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = L(@"局域网联机（试验性）");
    self.view.backgroundColor = HSLANDynamic(
        [UIColor colorWithRed:0.96 green:0.97 blue:1 alpha:1],
        [UIColor colorWithRed:0.04 green:0.06 blue:0.14 alpha:1]);
    if ([self.view respondsToSelector:
            @selector(setMaximumContentSizeCategory:)]) {
        self.view.maximumContentSizeCategory =
            UIContentSizeCategoryExtraExtraLarge;
    }
    if (self.showsCloseButton) {
        self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
            initWithTitle:L(@"关闭") style:UIBarButtonItemStylePlain
                   target:self action:@selector(closeTapped)];
    }
    self.scrollView = [[UIScrollView alloc] initWithFrame:self.view.bounds];
    self.scrollView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                       UIViewAutoresizingFlexibleHeight;
    [self.view addSubview:self.scrollView];
    [NSNotificationCenter.defaultCenter
        addObserver:self selector:@selector(rebuild)
               name:HSLANStateChangedNotification object:nil];
    [self rebuild];
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    if ([HSLANManager.sharedManager.state isEqualToString:@"idle"]) {
        [HSLANManager.sharedManager startBrowsing];
    }
    [self rebuild];
}
- (void)viewWillDisappear:(BOOL)animated {
    [super viewWillDisappear:animated];
    // Discovery only runs while the panel is open; an active room
    // (hosting/connected) keeps running in the background.
    [HSLANManager.sharedManager stopBrowsing];
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    CGFloat width = self.view.bounds.size.width;
    if (width > 0 && fabs(width - self.lastLayoutWidth) > 1) {
        self.lastLayoutWidth = width;
        [self rebuild]; // rotation / iPad resize
    }
}
- (void)dealloc {
    [NSNotificationCenter.defaultCenter removeObserver:self];
}
- (void)closeTapped {
    [self dismissViewControllerAnimated:YES completion:nil];
}
- (NSString *)statusText:(HSLANManager *)manager {
    if ([manager.state isEqualToString:@"hosting"]) {
        return [NSString stringWithFormat:
            L(@"已创建房间，等待其他设备加入（共 %lu 人）"),
            (unsigned long)manager.peers.count];
    }
    if ([manager.state isEqualToString:@"joining"]) {
        return L(@"正在加入房间…");
    }
    if (manager.reconnecting) {
        return [NSString stringWithFormat:
            L(@"与「%@」的连接已断开，正在自动重连…"),
            manager.roomName ?: @""];
    }
    if ([manager.state isEqualToString:@"connected"]) {
        return [NSString stringWithFormat:
            L(@"已加入「%@」（共 %lu 人）"),
            manager.roomName ?: @"",
            (unsigned long)manager.peers.count];
    }
    return L(@"未联机");
}
// LAN v2 security labelling: never let an unverified or
// plaintext session look like a verified encrypted one.
- (NSString *)securityText:(HSLANManager *)manager {
    NSString *auth = manager.encAuth;
    if ([manager.state isEqualToString:@"hosting"]) {
        if (manager.peers.count <= 1) {
            return manager.encryptionOnly
                ? L(@"🔒 仅允许加密连接：扫码加入已验证加密，手动配对码为加密未验证")
                : L(@"扫码加入为已验证加密，手动配对码为加密未验证，旧版本明文加入会被标注");
        }
        if ([auth isEqualToString:@"plain"])
            return L(@"⚠ 有成员使用明文连接（旧版本），消息未加密");
        if ([auth isEqualToString:@"qr"])
            return L(@"🔒 已验证加密（成员扫码加入）");
        return L(@"🔒 加密未验证（有成员用配对码加入）");
    }
    if ([auth isEqualToString:@"plain"])
        return L(@"⚠ 明文连接（房主为旧版本），消息未加密");
    if ([auth isEqualToString:@"qr"])
        return L(@"🔒 已验证加密（扫码加入）");
    if ([auth isEqualToString:@"code"] ||
        [auth isEqualToString:@"none"])
        return L(@"🔒 加密未验证（配对码加入，未验证房主身份）");
    return L(@"正在协商加密连接…");
}
- (void)rebuild {
    if (!self.scrollView) return;
    // Never yank the manual-join fields away mid-typing when a
    // discovery update lands; rebuild once editing ends instead.
    if ((self.manualAddressField.isFirstResponder ||
         self.manualCodeField.isFirstResponder) &&
        [HSLANManager.sharedManager.state isEqualToString:@"idle"]) {
        self.rebuildDeferred = YES;
        return;
    }
    self.rebuildDeferred = NO;
    [self.contentView removeFromSuperview];
    HSLANManager *manager = HSLANManager.sharedManager;
    CGFloat width = MIN(self.view.bounds.size.width - 40, 560);
    if (width <= 0) width = 320;
    CGFloat x = (self.view.bounds.size.width - width) / 2;
    UIView *content = [[UIView alloc]
        initWithFrame:CGRectMake(x, 0, width, 10)];
    self.contentView = content;
    [self.scrollView addSubview:content];
    CGFloat y = 16;

    // Experimental banner: loud on purpose.
    UIView *banner = HSLANCard();
    UILabel *bannerText = HSLANLabel(
        L(@"⚠ 试验性功能：同一 Wi-Fi 下多台设备互联，网页通过 window.StarDockLAN 收发消息。仅局域网、配对码确认；不稳定时断开重连即可，不影响导入与多开数据。"),
        13, UIFontWeightSemibold, UIColor.systemOrangeColor);
    CGSize bannerSize = [bannerText sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    bannerText.frame = CGRectMake(16, 12, width - 32, bannerSize.height);
    [banner addSubview:bannerText];
    banner.frame = CGRectMake(0, y, width, bannerSize.height + 24);
    [content addSubview:banner];
    y += bannerSize.height + 24 + 18;

    // Status card.
    UILabel *statusTitle = HSLANLabel(L(@"状态"), 13,
        UIFontWeightSemibold, HSLANSecondary());
    statusTitle.frame = CGRectMake(4, y, width - 8, 18);
    [content addSubview:statusTitle];
    y += 24;
    UIView *statusCard = HSLANCard();
    [content addSubview:statusCard];
    CGFloat cy = 14;
    UILabel *status = HSLANLabel([self statusText:manager], 16,
        UIFontWeightSemibold, HSLANText());
    CGSize statusSize = [status sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    status.frame = CGRectMake(16, cy, width - 32, statusSize.height);
    [statusCard addSubview:status];
    cy += statusSize.height + 8;
    if (![manager.state isEqualToString:@"idle"]) {
        NSString *security = [self securityText:manager];
        BOOL plainWarning =
            [manager.encAuth isEqualToString:@"plain"];
        UILabel *securityLabel = HSLANLabel(security, 13,
            UIFontWeightSemibold,
            plainWarning ? UIColor.systemOrangeColor
                         : HSLANSecondary());
        CGSize securitySize = [securityLabel sizeThatFits:
            CGSizeMake(width - 32, CGFLOAT_MAX)];
        securityLabel.frame = CGRectMake(16, cy, width - 32,
                                         securitySize.height);
        [statusCard addSubview:securityLabel];
        cy += securitySize.height + 10;
    }
    if (manager.isHost && manager.pairingCode) {
        UILabel *codeLabel = HSLANLabel(
            [NSString stringWithFormat:L(@"配对码：%@"),
                manager.pairingCode],
            34, UIFontWeightBold, HSLANText());
        codeLabel.textAlignment = NSTextAlignmentCenter;
        codeLabel.frame = CGRectMake(16, cy, width - 32, 44);
        codeLabel.accessibilityLabel = [NSString stringWithFormat:
            L(@"配对码 %@"), manager.pairingCode];
        [statusCard addSubview:codeLabel];
        cy += 44 + 4;
        UILabel *codeHint = HSLANLabel(
            L(@"把这 4 位数字告诉要加入的人，在对方设备上选本房间并输入。"),
            13, UIFontWeightRegular, HSLANSecondary());
        codeHint.textAlignment = NSTextAlignmentCenter;
        CGSize hintSize = [codeHint sizeThatFits:
            CGSizeMake(width - 32, CGFLOAT_MAX)];
        codeHint.frame = CGRectMake(16, cy, width - 32, hintSize.height);
        [statusCard addSubview:codeHint];
        cy += hintSize.height + 10;
        // v3.8 direct-join invite: IP:port for manual entry plus a
        // QR code (stardock://join?...) the other device can scan
        // in-app or with the system camera.
        NSString *joinURL = manager.joinURLString;
        if (joinURL) {
            UILabel *addrLabel = HSLANLabel(
                [NSString stringWithFormat:L(@"本机地址：%@:%ld"),
                    manager.hostAddress, (long)manager.hostPort],
                15, UIFontWeightSemibold, HSLANText());
            addrLabel.textAlignment = NSTextAlignmentCenter;
            addrLabel.frame = CGRectMake(16, cy, width - 32, 22);
            [statusCard addSubview:addrLabel];
            cy += 22 + 8;
            UILabel *addressHint = HSLANLabel(
                L(@"搜不到房间时，让对方手动输入上面的地址和配对码。"),
                13, UIFontWeightRegular, HSLANSecondary());
            addressHint.textAlignment = NSTextAlignmentCenter;
            CGSize addressHintSize = [addressHint sizeThatFits:
                CGSizeMake(width - 32, CGFLOAT_MAX)];
            addressHint.frame = CGRectMake(16, cy, width - 32,
                                           addressHintSize.height);
            [statusCard addSubview:addressHint];
            cy += addressHintSize.height + 8;
            UIImage *qr = HSLANQRImage(joinURL, 176);
            if (qr) {
                UIImageView *qrView = [[UIImageView alloc] initWithImage:qr];
                qrView.frame = CGRectMake((width - 176) / 2, cy, 176, 176);
                qrView.backgroundColor = UIColor.whiteColor;
                qrView.layer.cornerRadius = 12;
                qrView.clipsToBounds = YES;
                qrView.isAccessibilityElement = YES;
                qrView.accessibilityLabel =
                    L(@"联机二维码，对方扫码后确认即可加入");
                [statusCard addSubview:qrView];
                cy += 176 + 8;
            }
            UILabel *qrHint = HSLANLabel(
                L(@"对方在星坞「局域网联机 → 扫码加入」扫这个码，或用系统相机扫码打开星坞；确认后自动填好地址和配对码。"),
                13, UIFontWeightRegular, HSLANSecondary());
            qrHint.textAlignment = NSTextAlignmentCenter;
            CGSize qrHintSize = [qrHint sizeThatFits:
                CGSizeMake(width - 32, CGFLOAT_MAX)];
            qrHint.frame = CGRectMake(16, cy, width - 32, qrHintSize.height);
            [statusCard addSubview:qrHint];
            cy += qrHintSize.height + 10;
            UIButton *copyButton = HSLANButton(L(@"复制加入链接"),
                @"doc.on.doc", NO);
            copyButton.frame = CGRectMake(14, cy, width - 28, 46);
            [copyButton addTarget:self action:@selector(copyJoinLinkTapped)
                forControlEvents:UIControlEventTouchUpInside];
            [statusCard addSubview:copyButton];
            cy += 46 + 10;
        } else {
            UILabel *noIP = HSLANLabel(
                L(@"还没检测到局域网 IP（Wi-Fi 可能没连上）：扫码/手动直连暂时用不了，先连上同一 Wi-Fi 或开个人热点再试。"),
                13, UIFontWeightRegular, UIColor.systemOrangeColor);
            CGSize noIPSize = [noIP sizeThatFits:
                CGSizeMake(width - 32, CGFLOAT_MAX)];
            noIP.frame = CGRectMake(16, cy, width - 32, noIPSize.height);
            [statusCard addSubview:noIP];
            cy += noIPSize.height + 10;
        }
    }
    if (manager.peers.count) {
        UILabel *peersTitle = HSLANLabel(L(@"成员"), 13,
            UIFontWeightSemibold, HSLANSecondary());
        peersTitle.frame = CGRectMake(16, cy, width - 32, 18);
        [statusCard addSubview:peersTitle];
        cy += 22;
        for (NSDictionary *peer in manager.peers) {
            BOOL isSelf = [peer[@"id"] isKindOfClass:NSString.class] &&
                [peer[@"id"] isEqualToString:manager.selfID];
            NSString *authLabel = @"";
            if (!isSelf) {
                NSString *peerAuth = peer[@"auth"];
                if ([peerAuth isEqualToString:@"plain"])
                    authLabel = L(@"（明文）");
                else if ([peerAuth isEqualToString:@"qr"])
                    authLabel = L(@"（已验证加密）");
                else if ([peerAuth isEqualToString:@"code"] ||
                         [peerAuth isEqualToString:@"none"])
                    authLabel = L(@"（加密未验证）");
            }
            NSString *line = [NSString stringWithFormat:@"%@%@%@%@%@",
                HSLANBoolValue(peer[@"host"]) ? L(@"房主 · ") : @"",
                peer[@"name"] ?: @"",
                isSelf ? L(@"（本机）") : @"",
                HSLANBoolValue(peer[@"away"]) ? L(@"（暂时离开）") : @"",
                authLabel];
            UILabel *row = HSLANLabel(line, 15, UIFontWeightMedium,
                                      HSLANText());
            row.numberOfLines = 1;
            row.frame = CGRectMake(16, cy, width - 32, 24);
            [statusCard addSubview:row];
            cy += 26;
        }
        cy += 4;
    }
    if (manager.lastError.length &&
        [manager.state isEqualToString:@"idle"]) {
        UILabel *error = HSLANLabel(manager.lastError, 13,
            UIFontWeightMedium, UIColor.systemRedColor);
        CGSize errorSize = [error sizeThatFits:
            CGSizeMake(width - 32, CGFLOAT_MAX)];
        error.frame = CGRectMake(16, cy, width - 32, errorSize.height);
        [statusCard addSubview:error];
        cy += errorSize.height + 10;
    }
    if (![manager.state isEqualToString:@"idle"]) {
        UIButton *disconnect = HSLANButton(L(@"断开联机"),
            @"xmark.circle", NO);
        disconnect.frame = CGRectMake(14, cy, width - 28, 48);
        [disconnect addTarget:self action:@selector(disconnectTapped)
            forControlEvents:UIControlEventTouchUpInside];
        [statusCard addSubview:disconnect];
        cy += 48 + 14;
    } else {
        cy += 6;
    }
    statusCard.frame = CGRectMake(0, y, width, cy);
    y += cy + 22;

    // Connect-method picker (v3.8): one place to choose how to join.
    // Order is the fallback ladder: mDNS -> QR -> manual -> hotspot
    // -> USB file transfer. The last-used method is remembered and
    // marked; after a failure the next rung is recommended.
    UILabel *methodTitle = HSLANLabel(L(@"连接方式"), 13,
        UIFontWeightSemibold, HSLANSecondary());
    methodTitle.frame = CGRectMake(4, y, width - 8, 18);
    [content addSubview:methodTitle];
    y += 24;
    UIView *methodCard = HSLANCard();
    [content addSubview:methodCard];
    cy = 12;
    UILabel *methodHint = HSLANLabel(
        L(@"加入房间有五种办法，从上往下试；上次用的会记住。创建房间在下面，建好后把二维码或地址给对方。"),
        13, UIFontWeightRegular, HSLANSecondary());
    CGSize methodHintSize = [methodHint sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    methodHint.frame = CGRectMake(16, cy, width - 32, methodHintSize.height);
    [methodCard addSubview:methodHint];
    cy += methodHintSize.height + 12;
    if (manager.lastError.length &&
        [manager.state isEqualToString:@"idle"]) {
        UILabel *recommend = HSLANLabel(
            [NSString stringWithFormat:
                L(@"上次连接没成功，建议换下一种：%@"),
                [self nextConnectMethodTitle]],
            13, UIFontWeightSemibold, UIColor.systemOrangeColor);
        CGSize recommendSize = [recommend sizeThatFits:
            CGSizeMake(width - 32, CGFLOAT_MAX)];
        recommend.frame = CGRectMake(16, cy, width - 32,
                                     recommendSize.height);
        [methodCard addSubview:recommend];
        cy += recommendSize.height + 12;
    }
    NSArray<NSDictionary *> *methods = [self connectMethods];
    NSString *lastMethod = [self lastConnectMethod];
    for (NSInteger i = 0; i < (NSInteger)methods.count; i++) {
        NSDictionary *method = methods[i];
        UIButton *row = [UIButton buttonWithType:UIButtonTypeSystem];
        row.frame = CGRectMake(14, cy, width - 28, 66);
        row.backgroundColor = HSLANDynamic(
            [UIColor colorWithWhite:1 alpha:0.65],
            [UIColor colorWithWhite:1 alpha:0.14]);
        row.layer.cornerRadius = 18;
        row.layer.cornerCurve = kCACornerCurveContinuous;
        row.tag = i;
        BOOL isLast = [method[@"id"] isEqualToString:lastMethod];
        if (isLast) {
            row.layer.borderWidth = 1.5;
            row.layer.borderColor = UIColor.systemOrangeColor.CGColor;
        }
        UIImageView *icon = [[UIImageView alloc] initWithImage:
            [UIImage systemImageNamed:method[@"symbol"]
                withConfiguration:[UIImageSymbolConfiguration
                    configurationWithPointSize:20
                                        weight:UIImageSymbolWeightMedium]]];
        icon.tintColor = HSLANText();
        icon.contentMode = UIViewContentModeCenter;
        icon.frame = CGRectMake(10, 13, 40, 40);
        icon.userInteractionEnabled = NO;
        [row addSubview:icon];
        UILabel *title = HSLANLabel(method[@"title"], 16,
            UIFontWeightSemibold, HSLANText());
        title.numberOfLines = 1;
        title.frame = CGRectMake(58, 10, width - 28 - 58 - 76, 22);
        title.userInteractionEnabled = NO;
        [row addSubview:title];
        UILabel *sub = HSLANLabel(method[@"sub"], 12,
            UIFontWeightRegular, HSLANSecondary());
        sub.numberOfLines = 2;
        sub.frame = CGRectMake(58, 34, width - 28 - 58 - 16, 28);
        sub.userInteractionEnabled = NO;
        [row addSubview:sub];
        if (isLast) {
            UILabel *badge = HSLANLabel(L(@"上次使用"), 11,
                UIFontWeightSemibold, UIColor.systemOrangeColor);
            badge.textAlignment = NSTextAlignmentRight;
            badge.numberOfLines = 1;
            badge.frame = CGRectMake(width - 28 - 76, 10, 62, 18);
            badge.userInteractionEnabled = NO;
            [row addSubview:badge];
        }
        row.accessibilityLabel = [NSString stringWithFormat:@"%@，%@%@",
            method[@"title"], method[@"sub"],
            isLast ? L(@"，上次使用") : @""];
        [row addTarget:self action:@selector(connectMethodTapped:)
            forControlEvents:UIControlEventTouchUpInside];
        [methodCard addSubview:row];
        cy += 66 + 10;
    }
    cy += 4;
    methodCard.frame = CGRectMake(0, y, width, cy);
    y += cy + 22;

    // Host card.
    UILabel *hostTitle = HSLANLabel(L(@"创建房间"), 13,
        UIFontWeightSemibold, HSLANSecondary());
    hostTitle.frame = CGRectMake(4, y, width - 8, 18);
    [content addSubview:hostTitle];
    y += 24;
    UIView *hostCard = HSLANCard();
    [content addSubview:hostCard];
    UILabel *hostHint = HSLANLabel(
        L(@"本机做房主，生成 4 位配对码；其他设备在同一 Wi-Fi 下搜索到本房间后输码加入。"),
        13, UIFontWeightRegular, HSLANSecondary());
    CGSize hostHintSize = [hostHint sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    hostHint.frame = CGRectMake(16, 12, width - 32, hostHintSize.height);
    [hostCard addSubview:hostHint];
    UIButton *hostButton = HSLANButton(L(@"创建房间并显示配对码"),
        @"wifi.router", YES);
    hostButton.frame = CGRectMake(14, 12 + hostHintSize.height + 12,
                                  width - 28, 50);
    hostButton.enabled = [manager.state isEqualToString:@"idle"];
    hostButton.alpha = hostButton.enabled ? 1 : 0.45;
    [hostButton addTarget:self action:@selector(hostTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [hostCard addSubview:hostButton];
    CGFloat switchY = 12 + hostHintSize.height + 12 + 50 + 12;
    UILabel *encOnlyLabel = HSLANLabel(L(@"仅允许加密连接"), 15,
        UIFontWeightSemibold, HSLANText());
    encOnlyLabel.frame = CGRectMake(16, switchY, width - 100, 28);
    [hostCard addSubview:encOnlyLabel];
    UISwitch *encOnlySwitch = [[UISwitch alloc] init];
    encOnlySwitch.on = manager.encryptionOnly;
    encOnlySwitch.frame = CGRectMake(width - 16 - 52, switchY - 2,
                                     52, 32);
    encOnlySwitch.accessibilityLabel = L(@"仅允许加密连接");
    [encOnlySwitch addTarget:self
                      action:@selector(encryptionOnlyChanged:)
            forControlEvents:UIControlEventValueChanged];
    [hostCard addSubview:encOnlySwitch];
    UILabel *encOnlyHint = HSLANLabel(
        L(@"打开后，旧版本（明文）设备将无法加入；扫码为已验证加密，手动配对码为加密未验证。"),
        13, UIFontWeightRegular, HSLANSecondary());
    CGSize encOnlyHintSize = [encOnlyHint sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    encOnlyHint.frame = CGRectMake(16, switchY + 32, width - 32,
                                   encOnlyHintSize.height);
    [hostCard addSubview:encOnlyHint];
    CGFloat approveY = switchY + 32 + encOnlyHintSize.height + 12;
    UILabel *approveLabel = HSLANLabel(
        L(@"允许附近一键申请（弹窗批准）"), 15,
        UIFontWeightSemibold, HSLANText());
    approveLabel.frame = CGRectMake(16, approveY, width - 100, 28);
    [hostCard addSubview:approveLabel];
    UISwitch *approveSwitch = [[UISwitch alloc] init];
    approveSwitch.on = manager.allowApprove;
    approveSwitch.frame = CGRectMake(width - 16 - 52, approveY - 2,
                                     52, 32);
    approveSwitch.accessibilityLabel =
        L(@"允许附近一键申请（弹窗批准）");
    [approveSwitch addTarget:self
                      action:@selector(allowApproveChanged:)
            forControlEvents:UIControlEventValueChanged];
    [hostCard addSubview:approveSwitch];
    UILabel *approveHint = HSLANLabel(
        L(@"打开后，附近设备可免配对码申请加入，你在弹窗里批准或拒绝；默认关，防骚扰。"),
        13, UIFontWeightRegular, HSLANSecondary());
    CGSize approveHintSize = [approveHint sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    approveHint.frame = CGRectMake(16, approveY + 32, width - 32,
                                   approveHintSize.height);
    [hostCard addSubview:approveHint];
    CGFloat hostCardHeight = approveY + 32 + approveHintSize.height + 14;
    hostCard.frame = CGRectMake(0, y, width, hostCardHeight);
    y += hostCardHeight + 22;

    // Join card.
    UILabel *joinTitle = HSLANLabel(L(@"加入房间"), 13,
        UIFontWeightSemibold, HSLANSecondary());
    joinTitle.frame = CGRectMake(4, y, width - 8, 18);
    [content addSubview:joinTitle];
    y += 24;
    UIView *joinCard = HSLANCard();
    [content addSubview:joinCard];
    cy = 12;
    UILabel *joinHint = HSLANLabel(
        manager.browsing
            ? L(@"正在搜索同一 Wi-Fi 下的星坞房间…点房间后输入房主的 4 位配对码。")
            : L(@"点「搜索房间」发现同一 Wi-Fi 下的星坞房间，再输配对码加入。"),
        13, UIFontWeightRegular, HSLANSecondary());
    CGSize joinHintSize = [joinHint sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    joinHint.frame = CGRectMake(16, cy, width - 32, joinHintSize.height);
    [joinCard addSubview:joinHint];
    cy += joinHintSize.height + 12;
    NSArray<NSDictionary *> *rooms = manager.discoveredRooms;
    if (rooms.count == 0) {
        UILabel *empty = HSLANLabel(L(@"暂未发现房间"),
            14, UIFontWeightRegular, HSLANSecondary());
        empty.textAlignment = NSTextAlignmentCenter;
        empty.frame = CGRectMake(16, cy, width - 32, 24);
        [joinCard addSubview:empty];
        cy += 24 + 12;
    }
    for (NSInteger i = 0; i < (NSInteger)rooms.count; i++) {
        NSDictionary *room = rooms[i];
        NSString *title = [room[@"host"] length] &&
                ![room[@"host"] isEqualToString:room[@"room"]]
            ? [NSString stringWithFormat:L(@"%@（%@）"),
                  room[@"room"], room[@"host"]]
            : room[@"room"];
        UIButton *roomButton = HSLANButton(title, @"person.2.wave.2", NO);
        roomButton.frame = CGRectMake(14, cy, width - 28, 50);
        roomButton.tag = i;
        roomButton.enabled = [manager.state isEqualToString:@"idle"];
        roomButton.alpha = roomButton.enabled ? 1 : 0.45;
        [roomButton addTarget:self action:@selector(roomTapped:)
            forControlEvents:UIControlEventTouchUpInside];
        [joinCard addSubview:roomButton];
        cy += 50 + 10;
    }
    UIButton *searchButton = HSLANButton(
        manager.browsing ? L(@"停止搜索") : L(@"搜索房间"),
        @"magnifyingglass", NO);
    searchButton.frame = CGRectMake(14, cy, width - 28, 48);
    [searchButton addTarget:self action:@selector(searchTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [joinCard addSubview:searchButton];
    cy += 48 + 18;
    // Manual IP:port fallback (mDNS filtered by AP isolation etc).
    UILabel *manualTitle = HSLANLabel(L(@"手动加入（搜不到房间时）"),
        13, UIFontWeightSemibold, HSLANSecondary());
    manualTitle.frame = CGRectMake(16, cy, width - 32, 18);
    [joinCard addSubview:manualTitle];
    cy += 22;
    NSString *ownAddress = manager.localAddress;
    UILabel *ownLabel = HSLANLabel(
        [NSString stringWithFormat:L(@"本机地址：%@"),
            ownAddress ?: L(@"暂无（请确认已连接 Wi-Fi）")],
        13, UIFontWeightRegular, HSLANSecondary());
    ownLabel.frame = CGRectMake(16, cy, width - 32, 18);
    [joinCard addSubview:ownLabel];
    cy += 18 + 10;
    BOOL canJoin = [manager.state isEqualToString:@"idle"];
    UITextField *addressField = [[UITextField alloc]
        initWithFrame:CGRectMake(14, cy, width - 28, 48)];
    addressField.placeholder = L(@"房主 IP:端口，如 192.168.1.10:12345");
    addressField.text = self.manualAddressText;
    addressField.keyboardType = UIKeyboardTypeNumbersAndPunctuation;
    addressField.autocorrectionType = UITextAutocorrectionTypeNo;
    addressField.autocapitalizationType = UITextAutocapitalizationTypeNone;
    addressField.borderStyle = UITextBorderStyleRoundedRect;
    addressField.font = [UIFont systemFontOfSize:16
                                          weight:UIFontWeightMedium];
    addressField.textColor = HSLANText();
    addressField.enabled = canJoin;
    addressField.alpha = canJoin ? 1 : 0.45;
    addressField.delegate = self;
    [addressField addTarget:self action:@selector(manualFieldChanged:)
        forControlEvents:UIControlEventEditingChanged];
    [joinCard addSubview:addressField];
    self.manualAddressField = addressField;
    cy += 48 + 10;
    UITextField *codeField = [[UITextField alloc]
        initWithFrame:CGRectMake(14, cy, width - 28, 48)];
    codeField.placeholder = L(@"4 位配对码");
    codeField.text = self.manualCodeText;
    codeField.keyboardType = UIKeyboardTypeNumberPad;
    codeField.borderStyle = UITextBorderStyleRoundedRect;
    codeField.font = [UIFont systemFontOfSize:16
                                       weight:UIFontWeightMedium];
    codeField.textColor = HSLANText();
    codeField.enabled = canJoin;
    codeField.alpha = canJoin ? 1 : 0.45;
    codeField.delegate = self;
    [codeField addTarget:self action:@selector(manualFieldChanged:)
        forControlEvents:UIControlEventEditingChanged];
    [joinCard addSubview:codeField];
    self.manualCodeField = codeField;
    cy += 48 + 10;
    UIButton *manualButton = HSLANButton(L(@"手动加入"),
        @"keyboard", NO);
    manualButton.frame = CGRectMake(14, cy, width - 28, 48);
    manualButton.enabled = canJoin;
    manualButton.alpha = canJoin ? 1 : 0.45;
    [manualButton addTarget:self action:@selector(manualJoinTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [joinCard addSubview:manualButton];
    cy += 48 + 14;
    joinCard.frame = CGRectMake(0, y, width, cy);
    y += cy + 32;

    content.frame = CGRectMake(x, 0, width, y);
    self.scrollView.contentSize =
        CGSizeMake(self.view.bounds.size.width, y);
}
- (void)hostTapped {
    [HSLANManager.sharedManager startHosting];
}
- (void)encryptionOnlyChanged:(UISwitch *)sender {
    HSLANManager.sharedManager.encryptionOnly = sender.on;
}
- (void)allowApproveChanged:(UISwitch *)sender {
    HSLANManager.sharedManager.allowApprove = sender.on;
}
- (void)disconnectTapped {
    [HSLANManager.sharedManager disconnect];
    [HSLANManager.sharedManager startBrowsing];
}
- (void)searchTapped {
    HSLANManager *manager = HSLANManager.sharedManager;
    if (manager.browsing) [manager stopBrowsing];
    else [manager startBrowsing];
}
- (void)roomTapped:(UIButton *)button {
    NSInteger index = button.tag;
    NSArray<NSDictionary *> *rooms =
        HSLANManager.sharedManager.discoveredRooms;
    if (index < 0 || index >= (NSInteger)rooms.count) return;
    NSString *room = rooms[index][@"room"];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            L(@"加入「%@」"), room]
        message:L(@"输入房主显示的 4 位配对码")
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:
        ^(UITextField *textField) {
            textField.placeholder = L(@"4 位配对码");
            textField.keyboardType = UIKeyboardTypeNumberPad;
            textField.textAlignment = NSTextAlignmentCenter;
            textField.font = [UIFont systemFontOfSize:22
                                               weight:UIFontWeightBold];
        }];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"取消")
        style:UIAlertActionStyleCancel handler:nil]];
    __weak typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction actionWithTitle:L(@"加入")
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) {
            NSString *code = alert.textFields.firstObject.text ?: @"";
            [weakSelf rememberConnectMethod:@"mdns"];
            [HSLANManager.sharedManager joinRoomAtIndex:index code:code];
        }]];
    [self presentViewController:alert animated:YES completion:nil];
}

#pragma mark Connect methods (v3.8)

- (NSArray<NSDictionary *> *)connectMethods {
    return @[
        @{@"id": @"mdns", @"symbol": @"wifi",
          @"title": L(@"自动发现（同一 Wi-Fi）"),
          @"sub": L(@"自动搜索同一 Wi-Fi 下的房间，点房间输配对码")},
        @{@"id": @"qr", @"symbol": @"qrcode.viewfinder",
          @"title": L(@"扫码加入"),
          @"sub": L(@"扫房主屏幕上的联机二维码，地址和配对码自动填好")},
        @{@"id": @"manual", @"symbol": @"keyboard",
          @"title": L(@"手动输入 IP + 配对码"),
          @"sub": L(@"自动发现不到时用：填房主显示的 IP、端口和配对码")},
        @{@"id": @"hotspot", @"symbol": @"personalhotspot",
          @"title": L(@"热点直连（无 Wi-Fi 时）"),
          @"sub": L(@"一台开个人热点，另一台连上后扫码或手动直连")},
        @{@"id": @"usb", @"symbol": @"cable.connector",
          @"title": L(@"USB 传文件兜底"),
          @"sub": L(@"网络全不通时，用数据线把站点包传进星坞再导入")},
    ];
}
- (NSString *)lastConnectMethod {
    NSString *stored = [NSUserDefaults.standardUserDefaults
        stringForKey:@"lan.connectMethod"];
    for (NSDictionary *method in [self connectMethods]) {
        if ([method[@"id"] isEqualToString:stored]) return stored;
    }
    return @"mdns";
}
- (void)rememberConnectMethod:(NSString *)methodID {
    [NSUserDefaults.standardUserDefaults setObject:methodID
                                            forKey:@"lan.connectMethod"];
}
- (NSString *)nextConnectMethodTitle {
    NSArray<NSDictionary *> *methods = [self connectMethods];
    NSString *last = [self lastConnectMethod];
    for (NSInteger i = 0; i < (NSInteger)methods.count; i++) {
        if ([methods[i][@"id"] isEqualToString:last]) {
            return methods[(i + 1) % (NSInteger)methods.count][@"title"];
        }
    }
    return methods.firstObject[@"title"];
}
- (void)connectMethodTapped:(UIButton *)button {
    NSArray<NSDictionary *> *methods = [self connectMethods];
    if (button.tag < 0 || button.tag >= (NSInteger)methods.count) return;
    NSString *methodID = methods[button.tag][@"id"];
    [self rememberConnectMethod:methodID];
    if ([methodID isEqualToString:@"mdns"]) {
        [HSLANManager.sharedManager startBrowsing];
        [self rebuild];
        // Rooms list is the join card below; scroll it into view.
        dispatch_async(dispatch_get_main_queue(), ^{
            CGFloat maxY = MAX(0, self.scrollView.contentSize.height -
                               self.scrollView.bounds.size.height);
            [self.scrollView setContentOffset:CGPointMake(0, maxY)
                                     animated:YES];
        });
    } else if ([methodID isEqualToString:@"qr"]) {
        [self presentQRScanner];
    } else if ([methodID isEqualToString:@"manual"]) {
        [self presentManualJoin];
    } else if ([methodID isEqualToString:@"hotspot"]) {
        [self presentHotspotGuide];
    } else if ([methodID isEqualToString:@"usb"]) {
        [self presentUSBGuide];
    }
}
- (void)copyJoinLinkTapped {
    NSString *joinURL = HSLANManager.sharedManager.joinURLString;
    if (!joinURL) return;
    UIPasteboard.generalPasteboard.string = joinURL;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:L(@"加入链接已复制")
        message:L(@"把链接发给对方，对方点开就会打开星坞并弹出加入确认（链接里含配对码和加密秘密，别发到公开场合）。")
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"知道了")
        style:UIAlertActionStyleDefault handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)presentQRScanner {
    if (![HSLANManager.sharedManager.state isEqualToString:@"idle"]) {
        [self showGuideAlertWithTitle:L(@"扫码加入")
            message:L(@"已经在房间里了，先断开联机再扫码加入别的房间。")];
        return;
    }
    HSLANQRScannerViewController *scanner =
        [[HSLANQRScannerViewController alloc] init];
    __weak typeof(self) weakSelf = self;
    scanner.onScanned = ^(NSString *text) {
        [weakSelf handleScannedJoinText:text];
    };
    UINavigationController *nav = [[UINavigationController alloc]
        initWithRootViewController:scanner];
    nav.modalPresentationStyle = UIModalPresentationFullScreen;
    [self presentViewController:nav animated:YES completion:nil];
}
- (void)handleScannedJoinText:(NSString *)text {
    NSDictionary *params =
        [HSLANManager joinParametersFromURLString:text];
    if (!params) {
        // Failure ladder: scanning produced something unusable, so
        // point at the next method instead of dead-ending.
        [self showGuideAlertWithTitle:L(@"这个码不是星坞联机码")
            message:L(@"请扫房主在星坞联机页显示的二维码。扫不出来也可以改用「手动输入 IP + 配对码」。")];
        return;
    }
    [self confirmJoinWithParameters:params];
}
- (void)confirmJoinWithParameters:(NSDictionary *)params {
    NSString *room = [params[@"room"] length]
        ? params[@"room"] : params[@"host"];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            L(@"加入「%@」？"), room]
        message:[NSString stringWithFormat:
            params[@"secret"]
                ? L(@"地址 %@:%ld，配对码已自动填好，将以已验证加密加入。确认是房主给你的码再加入。")
                : L(@"地址 %@:%ld，配对码已自动填好，将以加密未验证加入（旧版二维码）。确认是房主给你的码再加入。"),
            params[@"host"], (long)[params[@"port"] integerValue]]
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"取消")
        style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"加入")
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) {
            [HSLANManager.sharedManager
                joinHost:params[@"host"]
                    port:[params[@"port"] integerValue]
                    code:params[@"code"]
                roomName:params[@"room"]
                  secret:params[@"secret"]];
        }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)presentManualJoin {
    if (![HSLANManager.sharedManager.state isEqualToString:@"idle"]) {
        [self showGuideAlertWithTitle:L(@"手动输入 IP + 配对码")
            message:L(@"已经在房间里了，先断开联机再加入别的房间。")];
        return;
    }
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:L(@"手动输入 IP + 配对码")
        message:L(@"填房主联机页显示的本机地址、端口和 4 位配对码（例如 192.168.1.8 和 52341）。")
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.placeholder = L(@"房主 IP，如 192.168.1.8");
        tf.keyboardType = UIKeyboardTypeDecimalPad;
        tf.autocapitalizationType = UITextAutocapitalizationTypeNone;
        tf.text = [defaults stringForKey:@"lan.manualHost"];
    }];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.placeholder = L(@"端口，如 52341");
        tf.keyboardType = UIKeyboardTypeNumberPad;
        tf.text = [defaults stringForKey:@"lan.manualPort"];
    }];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.placeholder = L(@"4 位配对码");
        tf.keyboardType = UIKeyboardTypeNumberPad;
    }];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"取消")
        style:UIAlertActionStyleCancel handler:nil]];
    __weak UIAlertController *weakAlert = alert;
    [alert addAction:[UIAlertAction actionWithTitle:L(@"加入")
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) {
            NSString *host = [weakAlert.textFields[0].text
                stringByTrimmingCharactersInSet:
                    NSCharacterSet.whitespaceCharacterSet];
            NSString *port = [weakAlert.textFields[1].text
                stringByTrimmingCharactersInSet:
                    NSCharacterSet.whitespaceCharacterSet];
            NSString *code = [weakAlert.textFields[2].text
                stringByTrimmingCharactersInSet:
                    NSCharacterSet.whitespaceCharacterSet];
            [defaults setObject:host ?: @"" forKey:@"lan.manualHost"];
            [defaults setObject:port ?: @"" forKey:@"lan.manualPort"];
            [HSLANManager.sharedManager joinHost:host
                                            port:port.integerValue
                                            code:code
                                        roomName:nil];
        }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)presentHotspotGuide {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:L(@"热点直连（无 Wi-Fi 时）")
        message:L(@"1. 房主：系统设置 → 个人热点 → 打开「允许其他人加入」。\n2. 加入方：连上房主的热点 Wi-Fi。\n3. 房主在星坞创建房间；加入方回来用「扫码加入」或「手动输入 IP + 配对码」（热点下房主地址常是 172.20.10.1，以房主屏幕显示为准）。\n\n热点下自动发现常常搜不到房间，扫码/手动才是正路。")
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"知道了")
        style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"打开系统设置")
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) {
            NSURL *url = [NSURL URLWithString:
                UIApplicationOpenSettingsURLString];
            [UIApplication.sharedApplication openURL:url options:@{}
                                   completionHandler:nil];
        }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)presentUSBGuide {
    [self showGuideAlertWithTitle:L(@"USB 传文件兜底")
        message:L(@"iOS 不给 App 开 USB 联机通道，数据线只能传文件、不能直接联机。网络全不通时这样兜底：\n\n1. 数据线连电脑，访达（Finder）/ iTunes → 选中这台 iPhone → 文件共享 → 星坞。\n2. 把 .stardock / .zip 站点包拖进星坞的文件夹。\n3. 回星坞点导入 → ZIP / 星坞包，在文件选择器里选刚传进来的包（会先弹权限确认）。\n\n也可以用隔空投送把包发到这台手机，选「用星坞打开」。")];
}
- (void)showGuideAlertWithTitle:(NSString *)title
                        message:(NSString *)message {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:title message:message
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"知道了")
        style:UIAlertActionStyleDefault handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)manualFieldChanged:(UITextField *)field {
    if (field == self.manualAddressField)
        self.manualAddressText = field.text;
    else if (field == self.manualCodeField)
        self.manualCodeText = field.text;
}
- (void)textFieldDidBeginEditing:(UITextField *)textField {
    // Keep the field clear of the keyboard.
    CGRect frame = [textField convertRect:textField.bounds
                                   toView:self.contentView];
    frame.origin.x += self.contentView.frame.origin.x;
    frame.origin.y += self.contentView.frame.origin.y;
    [self.scrollView scrollRectToVisible:
        CGRectInset(frame, 0, -24) animated:YES];
}
- (void)textFieldDidEndEditing:(UITextField *)textField {
    [self manualFieldChanged:textField];
    if (self.rebuildDeferred) [self rebuild];
}
- (BOOL)textFieldShouldReturn:(UITextField *)textField {
    [textField resignFirstResponder];
    return YES;
}
- (void)manualJoinTapped {
    [self.manualAddressField resignFirstResponder];
    [self.manualCodeField resignFirstResponder];
    NSString *input = [self.manualAddressText
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceCharacterSet] ?: @"";
    NSString *host = nil;
    NSInteger port = 0;
    if ([input hasPrefix:@"["]) {
        NSRange close = [input rangeOfString:@"]:"];
        if (close.location != NSNotFound) {
            host = [input substringWithRange:
                NSMakeRange(1, close.location - 1)];
            port = [input substringFromIndex:
                close.location + close.length].integerValue;
        }
    } else {
        NSRange colon = [input rangeOfString:@":"
                                     options:NSBackwardsSearch];
        if (colon.location != NSNotFound) {
            host = [input substringToIndex:colon.location];
            port = [input substringFromIndex:colon.location + 1]
                .integerValue;
        }
    }
    if (!host.length || port < 1 || port > 65535) {
        // Route the error through the manager so the status card
        // shows it in the current language.
        [HSLANManager.sharedManager joinRoomAtHost:@"" port:0
                                              code:@""];
        return;
    }
    [HSLANManager.sharedManager joinRoomAtHost:host
                                          port:port
                                          code:self.manualCodeText ?: @""];
}
@end
