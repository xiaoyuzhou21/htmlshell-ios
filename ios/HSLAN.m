// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock v3.6 — experimental LAN multiplayer (protocol v1).
// See HSLAN.h for the wire format. Implementation notes:
//  * BSD sockets + NSNetService/NSNetServiceBrowser (Foundation only,
//    no extra framework to link; theos/Linux build stays reliable).
//  * All state mutation happens on the main queue. Socket reader
//    threads only split lines and hop to main, preserving per-
//    connection order. Writes happen on main only.
//  * Safety: 4-digit pairing code checked on the first packet
//    (10s hello deadline), 256KB per-line cap (oversize closes the
//    connection), max 16 peers, names/ids sanitised and truncated,
//    heartbeat ping/pong with stale-peer eviction, bye + full
//    cleanup on disconnect. No data leaves the local network.
#import "HSLAN.h"
#include <sys/socket.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <arpa/inet.h>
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
static const NSInteger kLANMaxPeers = 16;

static NSString *HSLANSanitized(NSString *s, NSUInteger maxLen) {
    if (![s isKindOfClass:NSString.class]) return @"";
    NSMutableString *out = [NSMutableString string];
    for (NSUInteger i = 0; i < s.length && out.length < maxLen; i++) {
        unichar c = [s characterAtIndex:i];
        if (c < 0x20 || c == 0x7f) continue;
        [out appendFormat:@"%C", c];
    }
    return [out stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceCharacterSet];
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

#pragma mark - Connection

@interface HSLANConnection : NSObject
@property (nonatomic, assign) int fd;
@property (nonatomic, copy) NSString *peerID;
@property (nonatomic, copy) NSString *peerName;
@property (nonatomic, assign) BOOL authed;
@property (nonatomic, assign) BOOL closed;
@property (nonatomic, assign) NSTimeInterval lastSeen;
- (instancetype)initWithFD:(int)fd;
- (BOOL)sendDictionary:(NSDictionary *)dict;
- (void)close;
@end
@implementation HSLANConnection
- (instancetype)initWithFD:(int)fd {
    if ((self = [super init])) {
        _fd = fd;
        _lastSeen = NSDate.date.timeIntervalSince1970;
        int one = 1;
        setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, sizeof(one));
    }
    return self;
}
- (BOOL)sendDictionary:(NSDictionary *)dict {
    if (self.closed || self.fd < 0) return NO;
    NSData *line = HSLANJSONLine(dict);
    if (!line) return NO;
    const uint8_t *bytes = line.bytes;
    NSUInteger left = line.length;
    while (left > 0) {
        ssize_t n = send(self.fd, bytes, left, 0);
        if (n <= 0) {
            if (errno == EINTR) continue;
            return NO;
        }
        bytes += n;
        left -= (NSUInteger)n;
    }
    return YES;
}
- (void)close {
    if (self.closed) return;
    self.closed = YES;
    if (self.fd >= 0) {
        shutdown(self.fd, SHUT_RDWR); // wakes the reader thread
        close(self.fd);
        self.fd = -1;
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
@end

@implementation HSLANManager {
    int _listenFD;
    NSNetService *_publishedService;
    NSNetServiceBrowser *_browser;
    NSMutableDictionary<NSString *, NSNetService *> *_servicesByName;
    NSMutableArray<HSLANConnection *> *_clients; // host side
    HSLANConnection *_hostConnection;            // client side
    NSTimer *_heartbeat;
    NSString *_joinCode;
    NSString *_pendingRoomName;
}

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
            _selfName = HSLANSanitized(storedName, 40);
        } else {
            NSString *device = UIDevice.currentDevice.name ?: @"StarDock";
            // iOS 16+ returns a generic model name without an
            // entitlement; append the short id so peers differ.
            if ([device isEqualToString:@"iPhone"] ||
                [device isEqualToString:@"iPad"]) {
                device = [NSString stringWithFormat:@"%@-%@",
                    device, [self shortID]];
            }
            _selfName = HSLANSanitized(device, 40);
        }
        if (!_selfName.length) _selfName = @"StarDock";
    }
    return self;
}
- (NSString *)shortID {
    NSString *compact = [self.selfID
        stringByReplacingOccurrencesOfString:@"-" withString:@""];
    return compact.length >= 6 ? [compact substringToIndex:6] : compact;
}
- (NSDictionary *)stateDictionary {
    NSMutableDictionary *dict = [@{
        @"state": self.state ?: @"idle",
        @"isHost": @(self.isHost),
        @"selfId": self.selfID ?: @"",
        @"selfName": self.selfName ?: @"",
        @"room": self.roomName ?: @"",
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

#pragma mark Hosting

- (void)startHosting {
    if (![self.state isEqualToString:@"idle"]) return;
    [self stopBrowsing];
    self.lastError = nil;
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) { [self failWith:L(@"创建房间失败，请重试")]; return; }
    int one = 1;
    setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = 0; // ephemeral; Bonjour carries the real port
    if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0 ||
        listen(fd, 16) != 0) {
        close(fd);
        [self failWith:L(@"创建房间失败，请重试")];
        return;
    }
    socklen_t len = sizeof(addr);
    getsockname(fd, (struct sockaddr *)&addr, &len);
    int port = ntohs(addr.sin_port);
    _listenFD = fd;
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
        @"v": [@"1" dataUsingEncoding:NSUTF8StringEncoding],
        @"room": [HSLANSanitized(self.roomName, 48)
                     dataUsingEncoding:NSUTF8StringEncoding],
        @"host": [HSLANSanitized(self.selfName, 48)
                     dataUsingEncoding:NSUTF8StringEncoding],
    };
    [_publishedService setTXTRecordData:
        [NSNetService dataFromTXTRecordDictionary:txt]];
    [_publishedService publish];

    [self setStateAndNotify:@"hosting"];
    [self startHeartbeat];
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        while (YES) {
            int clientFD = accept(fd, NULL, NULL);
            if (clientFD < 0) break; // listener closed on disconnect
            dispatch_async(dispatch_get_main_queue(), ^{
                [weakSelf acceptClientFD:clientFD];
            });
        }
    });
}
- (void)acceptClientFD:(int)fd {
    if (!self.isHost || [self.state isEqualToString:@"idle"]) {
        close(fd);
        return;
    }
    if ((NSInteger)_clients.count >= kLANMaxPeers) { close(fd); return; }
    HSLANConnection *conn = [[HSLANConnection alloc] initWithFD:fd];
    [_clients addObject:conn];
    [self readLoopForConnection:conn];
    // Hello deadline: unauthenticated sockets do not linger.
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(10 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        if (!conn.authed && !conn.closed) [weakSelf dropClient:conn];
    });
}
- (void)refreshHostPeers {
    NSMutableArray *peers = [NSMutableArray arrayWithObject:@{
        @"id": self.selfID, @"name": self.selfName, @"host": @YES}];
    for (HSLANConnection *conn in _clients) {
        if (conn.authed && conn.peerID) {
            [peers addObject:@{@"id": conn.peerID,
                                @"name": conn.peerName ?: @"",
                                @"host": @NO}];
        }
    }
    self.peers = peers;
}
- (void)broadcastPeers {
    [self refreshHostPeers];
    NSDictionary *packet = @{@"t": @"peers", @"peers": self.peers};
    for (HSLANConnection *conn in [_clients copy]) {
        if (conn.authed) [conn sendDictionary:packet];
    }
    [self notifyState];
}
- (void)dropClient:(HSLANConnection *)conn {
    BOOL wasAuthed = conn.authed;
    [conn close];
    [_clients removeObject:conn];
    if (wasAuthed && self.isHost &&
        ![self.state isEqualToString:@"idle"]) {
        [self broadcastPeers];
    }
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
- (void)netServiceBrowser:(NSNetServiceBrowser *)browser
           didFindService:(NSNetService *)service
               moreComing:(BOOL)moreComing {
    _servicesByName[service.name] = service;
    service.delegate = self;
    [service resolveWithTimeout:5.0];
}
- (void)netServiceBrowser:(NSNetServiceBrowser *)browser
         didRemoveService:(NSNetService *)service
               moreComing:(BOOL)moreComing {
    [_servicesByName removeObjectForKey:service.name];
    [self refreshDiscoveredRooms];
}
- (void)netServiceDidResolveAddress:(NSNetService *)sender {
    [self refreshDiscoveredRooms];
}
- (void)netService:(NSNetService *)sender
     didNotResolve:(NSDictionary<NSString *, NSNumber *> *)errorDict {
    [self refreshDiscoveredRooms];
}
- (void)netService:(NSNetService *)sender
     didNotPublish:(NSDictionary<NSString *, NSNumber *> *)errorDict {
    if (sender == _publishedService) {
        [self failWith:L(@"房间发布失败，请确认已允许本地网络权限")];
        [self disconnect];
    }
}

- (void)joinRoomAtIndex:(NSInteger)index code:(NSString *)code {
    if (![self.state isEqualToString:@"idle"]) return;
    if (index < 0 || index >= (NSInteger)self.discoveredRooms.count) return;
    NSString *name = self.discoveredRooms[index][@"name"];
    NSNetService *service = _servicesByName[name];
    if (!service || service.addresses.count == 0) {
        [self failWith:L(@"房间已消失，请重新搜索")];
        return;
    }
    self.lastError = nil;
    self.isHost = NO;
    self.roomName = self.discoveredRooms[index][@"room"];
    _pendingRoomName = name;
    _joinCode = HSLANSanitized(code, 8);
    [self setStateAndNotify:@"joining"];
    NSArray<NSData *> *addresses = [service.addresses copy];
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        int fd = -1;
        // Prefer IPv4 (most home routers / Android hosts), then IPv6.
        for (int pass = 0; pass < 2 && fd < 0; pass++) {
            for (NSData *data in addresses) {
                const struct sockaddr *sa = data.bytes;
                BOOL isV4 = sa->sa_family == AF_INET;
                if ((pass == 0) != isV4) continue;
                fd = [weakSelf connectToAddress:data timeout:5.0];
                if (fd >= 0) break;
            }
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            [weakSelf finishJoinWithFD:fd];
        });
    });
}
- (int)connectToAddress:(NSData *)address timeout:(NSTimeInterval)timeout {
    const struct sockaddr *sa = address.bytes;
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
- (void)finishJoinWithFD:(int)fd {
    if (![self.state isEqualToString:@"joining"]) {
        if (fd >= 0) close(fd);
        return;
    }
    if (fd < 0) {
        [self failWith:L(@"连接房间失败，请确认在同一 Wi-Fi 下")];
        self.state = @"idle";
        [self notifyState];
        return;
    }
    _hostConnection = [[HSLANConnection alloc] initWithFD:fd];
    [self readLoopForConnection:_hostConnection];
    [_hostConnection sendDictionary:@{
        @"t": @"hello", @"v": @1,
        @"code": _joinCode ?: @"",
        @"name": self.selfName,
        @"id": self.selfID,
    }];
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(10 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        if ([weakSelf.state isEqualToString:@"joining"]) {
            [weakSelf failWith:L(@"连接房间超时，请重试")];
            [weakSelf disconnect];
        }
    });
}

#pragma mark Read loop / packet handling

- (void)readLoopForConnection:(HSLANConnection *)conn {
    int fd = conn.fd;
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        NSMutableData *buffer = [NSMutableData data];
        uint8_t chunk[16384];
        BOOL oversize = NO;
        while (YES) {
            ssize_t n = recv(fd, chunk, sizeof(chunk), 0);
            if (n == 0) break;
            if (n < 0) {
                if (errno == EINTR) continue;
                break;
            }
            [buffer appendBytes:chunk length:(NSUInteger)n];
            while (YES) {
                const uint8_t *bytes = buffer.bytes;
                NSUInteger len = buffer.length;
                NSUInteger nl = NSNotFound;
                for (NSUInteger i = 0; i < len; i++) {
                    if (bytes[i] == '\n') { nl = i; break; }
                }
                if (nl == NSNotFound) {
                    if (len > kLANMaxLine) oversize = YES;
                    break;
                }
                if (nl > kLANMaxLine) { oversize = YES; break; }
                NSData *line = [buffer subdataWithRange:NSMakeRange(0, nl)];
                [buffer replaceBytesInRange:NSMakeRange(0, nl + 1)
                                  withBytes:NULL length:0];
                if (line.length == 0) continue;
                dispatch_async(dispatch_get_main_queue(), ^{
                    [weakSelf handleLine:line fromConnection:conn];
                });
            }
            if (oversize) break;
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            [weakSelf connectionClosed:conn oversize:oversize];
        });
    });
}
- (void)connectionClosed:(HSLANConnection *)conn oversize:(BOOL)oversize {
    if (conn == _hostConnection) {
        _hostConnection = nil;
        if (![self.state isEqualToString:@"idle"]) {
            if (oversize) {
                [self failWith:L(@"对方发来的消息过大，连接已断开")];
            } else if ([self.state isEqualToString:@"connected"] ||
                       [self.state isEqualToString:@"joining"]) {
                if (!self.lastError) {
                    [self failWith:L(@"与房间的连接已断开")];
                }
            }
            self.state = @"idle";
            self.peers = @[];
            self.roomName = nil;
            [self stopHeartbeat];
            [self notifyState];
        }
        [conn close];
        return;
    }
    [self dropClient:conn];
}
- (NSArray<NSDictionary *> *)sanitizedPeers:(id)raw {
    if (![raw isKindOfClass:NSArray.class]) return @[];
    NSMutableArray *peers = [NSMutableArray array];
    for (id item in (NSArray *)raw) {
        if (![item isKindOfClass:NSDictionary.class]) continue;
        NSString *pid = HSLANSanitized(item[@"id"], 64);
        if (!pid.length) continue;
        [peers addObject:@{
            @"id": pid,
            @"name": HSLANSanitized(item[@"name"], 40),
            @"host": @([item[@"host"] boolValue]),
        }];
        if (peers.count >= (NSUInteger)kLANMaxPeers + 1) break;
    }
    return peers;
}
- (void)handleLine:(NSData *)line fromConnection:(HSLANConnection *)conn {
    if (conn.closed) return;
    NSDictionary *packet = [NSJSONSerialization JSONObjectWithData:line
                                                           options:0
                                                             error:nil];
    if (![packet isKindOfClass:NSDictionary.class]) return;
    conn.lastSeen = NSDate.date.timeIntervalSince1970;
    NSString *type = packet[@"t"];
    if (![type isKindOfClass:NSString.class]) return;

    if (self.isHost && conn != _hostConnection) {
        [self handleHostPacket:packet fromClient:conn type:type];
        return;
    }
    // Client side: packets from the host.
    if ([type isEqualToString:@"welcome"]) {
        self.peers = [self sanitizedPeers:packet[@"peers"]];
        if ([packet[@"room"] isKindOfClass:NSString.class]) {
            self.roomName = HSLANSanitized(packet[@"room"], 48);
        }
        [self setStateAndNotify:@"connected"];
        [self startHeartbeat];
    } else if ([type isEqualToString:@"reject"]) {
        NSString *reason = packet[@"reason"];
        [self failWith:[reason isEqualToString:@"bad_code"]
            ? L(@"配对码不正确，请核对房主显示的 4 位数字")
            : L(@"加入房间被拒绝")];
        [self disconnect];
    } else if ([type isEqualToString:@"peers"]) {
        self.peers = [self sanitizedPeers:packet[@"peers"]];
        [self notifyState];
    } else if ([type isEqualToString:@"msg"]) {
        [self deliverMessage:packet];
    } else if ([type isEqualToString:@"ping"]) {
        [conn sendDictionary:@{@"t": @"pong"}];
    } else if ([type isEqualToString:@"bye"]) {
        [self failWith:L(@"房主已关闭房间")];
        [self disconnect];
    }
    // pong: lastSeen already updated.
}
- (void)handleHostPacket:(NSDictionary *)packet
              fromClient:(HSLANConnection *)conn
                    type:(NSString *)type {
    if (!conn.authed) {
        if (![type isEqualToString:@"hello"]) {
            [conn sendDictionary:@{@"t": @"reject",
                                    @"reason": @"bad_hello"}];
            [self dropClient:conn];
            return;
        }
        if ([packet[@"v"] integerValue] != 1) {
            [conn sendDictionary:@{@"t": @"reject",
                                    @"reason": @"bad_version"}];
            [self dropClient:conn];
            return;
        }
        NSString *code = [packet[@"code"] isKindOfClass:NSString.class]
            ? packet[@"code"] : @"";
        if (![code isEqualToString:self.pairingCode ?: @""]) {
            [conn sendDictionary:@{@"t": @"reject",
                                    @"reason": @"bad_code"}];
            [self dropClient:conn];
            return;
        }
        NSString *pid = HSLANSanitized(packet[@"id"], 64);
        if (!pid.length) pid = NSUUID.UUID.UUIDString.lowercaseString;
        // Duplicate ids (same device rejoining): evict the stale one.
        for (HSLANConnection *other in [_clients copy]) {
            if (other != conn && other.authed &&
                [other.peerID isEqualToString:pid]) {
                [self dropClient:other];
            }
        }
        conn.peerID = pid;
        conn.peerName = HSLANSanitized(packet[@"name"], 40);
        if (!conn.peerName.length) conn.peerName = @"StarDock";
        conn.authed = YES;
        [self refreshHostPeers];
        [conn sendDictionary:@{
            @"t": @"welcome", @"v": @1,
            @"id": self.selfID,
            @"host": @{@"id": self.selfID, @"name": self.selfName},
            @"room": self.roomName ?: @"",
            @"peers": self.peers,
        }];
        [self broadcastPeers];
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
        if (to.length && [to isEqualToString:self.selfID]) {
            [self deliverMessage:relay];
        } else if (to.length) {
            for (HSLANConnection *other in _clients) {
                if (other.authed && [other.peerID isEqualToString:to]) {
                    [other sendDictionary:relay];
                    break;
                }
            }
        } else {
            for (HSLANConnection *other in [_clients copy]) {
                if (other != conn && other.authed) {
                    [other sendDictionary:relay];
                }
            }
            [self deliverMessage:relay]; // host page sees broadcasts too
        }
    } else if ([type isEqualToString:@"ping"]) {
        [conn sendDictionary:@{@"t": @"pong"}];
    } else if ([type isEqualToString:@"bye"]) {
        [self dropClient:conn];
    }
    // pong: lastSeen already updated.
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
    if ([self.state isEqualToString:@"idle"] ||
        [self.state isEqualToString:@"joining"]) return NO;
    if (data == nil) data = NSNull.null;
    if (![NSJSONSerialization isValidJSONObject:@[data]]) return NO;
    NSMutableDictionary *packet = [@{@"t": @"msg", @"data": data}
        mutableCopy];
    if (peerID.length) packet[@"to"] = peerID;
    if (!HSLANJSONLine(packet)) return NO; // size cap
    if (self.isHost) {
        NSMutableDictionary *relay = [packet mutableCopy];
        relay[@"from"] = self.selfID;
        relay[@"fromName"] = self.selfName;
        BOOL sent = NO;
        for (HSLANConnection *conn in [_clients copy]) {
            if (!conn.authed) continue;
            if (peerID.length && ![conn.peerID isEqualToString:peerID])
                continue;
            sent = [conn sendDictionary:relay] || sent;
        }
        return sent || _clients.count == 0;
    }
    return [_hostConnection sendDictionary:packet];
}
- (void)startHeartbeat {
    if (_heartbeat) return;
    _heartbeat = [NSTimer scheduledTimerWithTimeInterval:15.0
        target:self selector:@selector(heartbeatTick)
        userInfo:nil repeats:YES];
}
- (void)stopHeartbeat {
    [_heartbeat invalidate];
    _heartbeat = nil;
}
- (void)heartbeatTick {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (self.isHost) {
        for (HSLANConnection *conn in [_clients copy]) {
            if (!conn.authed) continue;
            if (now - conn.lastSeen > 45) [self dropClient:conn];
            else [conn sendDictionary:@{@"t": @"ping"}];
        }
    } else if (_hostConnection) {
        if (now - _hostConnection.lastSeen > 45) {
            [self failWith:L(@"与房间的连接已断开")];
            [self disconnect];
        } else {
            [_hostConnection sendDictionary:@{@"t": @"ping"}];
        }
    }
}
- (void)failWith:(NSString *)message {
    self.lastError = message;
}
- (void)disconnect {
    BOOL wasActive = ![self.state isEqualToString:@"idle"];
    [self stopHeartbeat];
    if (self.isHost) {
        for (HSLANConnection *conn in [_clients copy]) {
            if (conn.authed) [conn sendDictionary:@{@"t": @"bye"}];
            [conn close];
        }
        [_clients removeAllObjects];
        [_publishedService stop];
        _publishedService = nil;
        if (_listenFD >= 0) {
            shutdown(_listenFD, SHUT_RDWR);
            close(_listenFD);
            _listenFD = -1;
        }
    } else if (_hostConnection) {
        [_hostConnection sendDictionary:@{@"t": @"bye"}];
        [_hostConnection close];
        _hostConnection = nil;
    }
    self.isHost = NO;
    self.pairingCode = nil;
    self.roomName = nil;
    self.peers = @[];
    _joinCode = nil;
    _pendingRoomName = nil;
    self.state = @"idle";
    if (wasActive) [self notifyState];
    else [self notifyState];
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

@interface HSLANViewController ()
@property (nonatomic, strong) UIScrollView *scrollView;
@property (nonatomic, strong) UIView *contentView;
@property (nonatomic, assign) CGFloat lastLayoutWidth;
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
    }
    if (manager.peers.count) {
        UILabel *peersTitle = HSLANLabel(L(@"成员"), 13,
            UIFontWeightSemibold, HSLANSecondary());
        peersTitle.frame = CGRectMake(16, cy, width - 32, 18);
        [statusCard addSubview:peersTitle];
        cy += 22;
        for (NSDictionary *peer in manager.peers) {
            BOOL isSelf = [peer[@"id"] isEqualToString:manager.selfID];
            NSString *line = [NSString stringWithFormat:@"%@%@%@",
                [peer[@"host"] boolValue] ? L(@"房主 · ") : @"",
                peer[@"name"] ?: @"",
                isSelf ? L(@"（本机）") : @""];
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
            (void)weakSelf;
            [HSLANManager.sharedManager joinRoomAtIndex:index code:code];
        }]];
    [self presentViewController:alert animated:YES completion:nil];
}
@end
