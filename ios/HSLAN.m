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
static NSData *HSLANJSONLine(NSDictionary *dict) {
    if (![NSJSONSerialization isValidJSONObject:dict]) return nil;
    NSData *data = [NSJSONSerialization dataWithJSONObject:dict
                                                   options:0 error:nil];
    if (!data || data.length > kLANMaxLine) return nil;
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
@property (atomic, assign) BOOL authed;
@property (nonatomic, assign) NSTimeInterval lastSeen;
@property (nonatomic, assign) NSUInteger joinGeneration;
@property (atomic, copy) void (^onBackpressure)(HSLANConnection *conn);
@property (atomic, copy) void (^onWriteError)(HSLANConnection *conn);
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
}
@synthesize fd = _fd, closed = _closed, remoteAddress = _remoteAddress, peerID = _peerID, peerName = _peerName, authed = _authed, lastSeen = _lastSeen, joinGeneration = _joinGeneration, onBackpressure = _onBackpressure, onWriteError = _onWriteError;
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
- (BOOL)enqueueDictionary:(NSDictionary *)dict {
    if (!dict) return NO;
    return [self enqueueLineData:HSLANJSONLine(dict)];
}
- (BOOL)enqueueLineData:(NSData *)line {
    if (!line) return NO;
    [_lock lock];
    if (_closed || _closing || _fd < 0) {
        [_lock unlock];
        return NO;
    }
    if (_queuedBytes + line.length > kLANMaxWriteBacklog) {
        [_lock unlock];
        void (^handler)(HSLANConnection *) = self.onBackpressure;
        if (handler) {
            dispatch_async(dispatch_get_main_queue(), ^{ handler(self); });
        }
        return NO;
    }
    _queuedBytes += line.length;
    [_lock unlock];
    dispatch_async(_writeQueue, ^{ [self writeLine:line]; });
    return YES;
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
    [_pendingSends removeAllObjects];
    _joinAddress = nil;
    _resumeToken = nil;
    _joinCode = nil;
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
    };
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
        if (strongSelf && !conn.authed && !conn.closed &&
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
        @"id": self.selfID, @"name": self.selfName, @"host": @YES}];
    NSMutableSet *present = [NSMutableSet setWithObject:self.selfID];
    for (HSLANConnection *conn in _clients) {
        if (conn.authed && conn.peerID &&
            ![present containsObject:conn.peerID]) {
            [present addObject:conn.peerID];
            [peers addObject:@{@"id": conn.peerID,
                                @"name": conn.peerName ?: @"",
                                @"host": @NO}];
        }
    }
    // Retained resume seats stay visible, marked away, for 90s.
    for (NSString *pid in [_seats.allKeys
             sortedArrayUsingSelector:@selector(compare:)]) {
        if ([present containsObject:pid]) continue;
        if ([_seats[pid][@"awaySince"] doubleValue] <= 0) continue;
        [peers addObject:@{@"id": pid,
                            @"name": _seats[pid][@"name"] ?: @"",
                            @"host": @NO, @"away": @YES}];
    }
    self.peers = peers;
}
- (void)broadcastPeers {
    [self refreshHostPeers];
    NSDictionary *packet = @{@"t": @"peers", @"peers": self.peers};
    NSData *line = HSLANJSONLine(packet); // serialise once for all
    for (HSLANConnection *conn in [_clients copy]) {
        if (conn.authed) [conn enqueueLineData:line];
    }
    [self notifyState];
}
- (void)dropClient:(HSLANConnection *)conn keepSeat:(BOOL)keepSeat {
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
        if (version.length && ![version isEqualToString:@"1"]) continue;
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
    return [NSString stringWithFormat:
        @"%@://join?host=%@&port=%ld&code=%@&room=%@",
        scheme, ip, (long)self.hostPort, self.pairingCode, room ?: @""];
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
    return @{@"host": host, @"port": @(port), @"code": code,
             @"room": HSLANSanitized(params[@"room"], 48)};
}
- (void)joinHost:(NSString *)host
            port:(NSInteger)port
            code:(NSString *)code
        roomName:(NSString *)roomName {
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
    _hasConnected = NO;
    _intentionalDisconnect = NO;
    _awaitingWelcome = NO;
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
    } mutableCopy];
    if (_resumeToken.length) {
        // Canonical field is resumeToken; token rides along as an
        // alias other implementations may read.
        hello[@"resumeToken"] = _resumeToken;
        hello[@"token"] = _resumeToken;
    }
    _awaitingWelcome = YES;
    [conn enqueueDictionary:hello];
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(kLANHelloTimeout * NSEC_PER_SEC)),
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
                        @"bye", nil];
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
        [peers addObject:peer];
        if (peers.count >= (NSUInteger)kLANMaxRoomMembers) break;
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
        self.peers = [self sanitizedPeers:packet[@"peers"]];
        if ([packet[@"room"] isKindOfClass:NSString.class]) {
            self.roomName = HSLANSanitized(packet[@"room"], 48);
        }
        self.lastError = nil;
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
- (void)handleHostPacket:(NSDictionary *)packet
              fromClient:(HSLANConnection *)conn
                    type:(NSString *)type {
    if (!conn.authed) {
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
        NSString *token = [packet[@"resumeToken"]
            isKindOfClass:NSString.class] ? packet[@"resumeToken"]
            : ([packet[@"token"] isKindOfClass:NSString.class]
                   ? packet[@"token"] : nil);
        NSMutableDictionary *seat = _seats[pid];
        BOOL tokenOK = token.length && seat &&
            HSLANConstantTimeEqual(token, seat[@"token"] ?: @"");
        if (!tokenOK) {
            // Pairing-code gate: 5 consecutive failures from one IP
            // cool that IP down for 30s; during cooldown even the
            // right code is refused as rate_limited. A valid resume
            // token above bypasses the code (and the cooldown).
            if ([self codeCooldownActiveForIP:conn.remoteAddress]) {
                [self rejectClient:conn reason:@"rate_limited"];
                return;
            }
            NSString *code = [packet[@"code"]
                isKindOfClass:NSString.class] ? packet[@"code"] : @"";
            if (!HSLANConstantTimeEqual(code, self.pairingCode ?: @"")) {
                [self recordCodeFailureForIP:conn.remoteAddress];
                [self rejectClient:conn reason:@"bad_code"];
                return;
            }
            [_codeFailures removeObjectForKey:conn.remoteAddress ?: @""];
        }
        // Room capacity counts the host and retained away seats;
        // the same id resuming/replacing itself does not double.
        [self purgeExpiredSeats];
        NSMutableSet *members = [NSMutableSet setWithObject:self.selfID];
        for (HSLANConnection *other in _clients) {
            if (other.authed && other.peerID)
                [members addObject:other.peerID];
        }
        for (NSString *seatID in _seats) {
            if ([_seats[seatID][@"awaySince"] doubleValue] > 0)
                [members addObject:seatID];
        }
        if (![members containsObject:pid] &&
            (NSInteger)members.count >= kLANMaxRoomMembers) {
            [self rejectClient:conn reason:@"room_full"];
            return;
        }
        // Duplicate ids (same device rejoining): evict the stale
        // connection without touching its seat.
        for (HSLANConnection *other in [_clients copy]) {
            if (other != conn && other.authed &&
                [other.peerID isEqualToString:pid]) {
                other.authed = NO;
                [self dropClient:other keepSeat:NO];
            }
        }
        if (!seat) {
            seat = [NSMutableDictionary dictionary];
            _seats[pid] = seat;
        }
        if (!tokenOK) seat[@"token"] = HSLANNewResumeToken();
        seat[@"name"] = name;
        seat[@"awaySince"] = @0;
        conn.peerID = pid;
        conn.peerName = name;
        conn.authed = YES;
        [self refreshHostPeers];
        [conn enqueueDictionary:@{
            @"t": @"welcome", @"v": @1,
            @"id": self.selfID,
            @"hostId": self.selfID,
            @"yourId": pid,
            @"host": @{@"id": self.selfID, @"name": self.selfName},
            @"room": self.roomName ?: @"",
            @"peers": self.peers,
            @"resumeToken": seat[@"token"],
            @"token": seat[@"token"],
        }];
        [self broadcastPeers];
        // State-sync hook: the host page should answer by sending a
        // snapshot directed to peerJoined.id (see HSLAN.h).
        [self emitEvent:@{
            @"kind": @"sync",
            @"peerJoined": @{@"id": pid, @"name": name, @"host": @NO},
            @"peers": self.peers,
            @"room": self.roomName ?: @"",
        }];
        return;
    }
    if ([type isEqualToString:@"msg"]) {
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
        NSData *relayLine = HSLANJSONLine(relay);
        if (!relayLine) return; // relay would exceed cap
        if (to.length && [to isEqualToString:self.selfID]) {
            [self deliverMessage:relay];
        } else if (to.length && [to isEqualToString:conn.peerID]) {
            [conn enqueueLineData:relayLine]; // directed to self: echo
        } else if (to.length) {
            for (HSLANConnection *other in _clients) {
                if (other.authed && [other.peerID isEqualToString:to]) {
                    [other enqueueLineData:relayLine];
                    break;
                }
            }
            // Unknown/away target: dropped silently by design.
        } else {
            for (HSLANConnection *other in [_clients copy]) {
                if (other != conn && other.authed) {
                    [other enqueueLineData:relayLine];
                }
            }
            [self deliverMessage:relay]; // host page sees broadcasts
        }
    } else if ([type isEqualToString:@"bye"]) {
        [self dropClient:conn keepSeat:NO];
    }
    // A second hello from an authed member is ignored.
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
    self.onMessage(detail);
}

#pragma mark Sending / heartbeat / teardown

- (BOOL)sendData:(id)data to:(NSString *)peerID {
    if (data == nil) data = NSNull.null;
    if (![NSJSONSerialization isValidJSONObject:@[data]]) {
        [self emitErrorCode:@"invalid_data"
                    message:@"Data is not JSON-serializable"];
        return NO;
    }
    NSMutableDictionary *packet = [@{@"t": @"msg", @"data": data}
        mutableCopy];
    if (peerID.length) packet[@"to"] = peerID;
    if (!HSLANJSONLine(packet)) {
        [self emitErrorCode:@"message_too_large"
                    message:@"Message exceeds the 256KB line cap"];
        return NO;
    }
    BOOL directedToSelf = peerID.length &&
        [peerID isEqualToString:self.selfID];
    if ([self.state isEqualToString:@"hosting"]) {
        if (directedToSelf) {
            NSMutableDictionary *local = [packet mutableCopy];
            local[@"from"] = self.selfID;
            local[@"fromName"] = self.selfName;
            [self deliverMessage:local];
            return YES;
        }
        NSMutableDictionary *relay = [packet mutableCopy];
        relay[@"from"] = self.selfID;
        relay[@"fromName"] = self.selfName;
        NSData *relayLine = HSLANJSONLine(relay);
        if (!relayLine) {
            [self emitErrorCode:@"message_too_large"
                        message:@"Message exceeds the 256KB line cap"];
            return NO;
        }
        BOOL anyTarget = NO;
        BOOL sent = NO;
        for (HSLANConnection *conn in [_clients copy]) {
            if (!conn.authed) continue;
            if (peerID.length && ![conn.peerID isEqualToString:peerID])
                continue;
            anyTarget = YES;
            sent = [conn enqueueLineData:relayLine] || sent;
        }
        if (peerID.length && !anyTarget) {
            [self emitErrorCode:@"peer_not_found"
                        message:@"Directed peer is not in the room"];
            return NO;
        }
        if (anyTarget && !sent) {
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
            NSString *line = [NSString stringWithFormat:@"%@%@%@%@",
                HSLANBoolValue(peer[@"host"]) ? L(@"房主 · ") : @"",
                peer[@"name"] ?: @"",
                isSelf ? L(@"（本机）") : @"",
                HSLANBoolValue(peer[@"away"]) ? L(@"（暂时离开）") : @""];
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
    CGFloat hostCardHeight = 12 + hostHintSize.height + 12 + 50 + 14;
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
        message:L(@"把链接发给对方，对方点开就会打开星坞并弹出加入确认（链接里含配对码，别发到公开场合）。")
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
            L(@"地址 %@:%ld，配对码已自动填好。确认是房主给你的码再加入。"),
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
                roomName:params[@"room"]];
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
