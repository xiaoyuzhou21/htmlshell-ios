// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock v3.7 — DevPush receiver. See HSDevPush.h for the wire
// format. Implementation notes (mirrors HSLAN.m where sensible):
//  * BSD sockets + NSNetService (Foundation only, no extra framework
//    to link; the Linux cross-build stays reliable). SHA-256 via
//    CommonCrypto (libSystem).
//  * One transfer at a time; a second connection gets an immediate
//    {"type":"reject","reason":"busy"} instead of queueing silently.
//  * The connection thread owns its fd and closes it; cancellation
//    (backgrounding / service switched off) only shutdown()s the
//    socket and signals the waiters, so there is no fd-reuse race.
//  * Confirm-before-body is structural: the body is not read until
//    the shell's decision (or an authorised hot-sync match) accepts.
#import "HSDevPush.h"
#include <sys/socket.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <arpa/inet.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <unistd.h>
#include <errno.h>
#include <string.h>
#include <CommonCrypto/CommonDigest.h>

NSString * const HSDevPushStateChangedNotification = @"HSDevPushStateChanged";
const long long HSDevPushMaxBytes = 200LL * 1024 * 1024;

// Chinese-default bilingual policy, same rule as main.m HSAppLanguage:
// en* primary -> English, everything else -> Simplified Chinese.
static NSString *HSDevPushLocalized(NSString *key)
    __attribute__((format_arg(1)));
static NSString *HSDevPushLocalized(NSString *key) {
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
#define L(key) HSDevPushLocalized(key)

static NSString * const kDevPushEnabled = @"devpush.enabled";
static NSString * const kDevPushAutoSync = @"devpush.autoSync";
static NSString * const kDevPushAuthorized = @"devpush.authorized";
static const NSUInteger kDevPushMaxHeader = 256 * 1024;
static const NSTimeInterval kDevPushHeaderTimeout = 15;
static const NSTimeInterval kDevPushConfirmTimeout = 60;
static const NSTimeInterval kDevPushBodyIdleTimeout = 30;
static const NSTimeInterval kDevPushImportTimeout = 600;

static NSString *HSDevPushSanitized(NSString *s, NSUInteger maxLen) {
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
static BOOL HSDevPushIsPrivateIPv4(uint32_t hostOrder) {
    uint8_t a = (hostOrder >> 24) & 0xff;
    uint8_t b = (hostOrder >> 16) & 0xff;
    if (a == 10 || a == 127) return YES;                 // private / loopback
    if (a == 172 && b >= 16 && b <= 31) return YES;      // 172.16/12
    if (a == 192 && b == 168) return YES;                // 192.168/16
    if (a == 169 && b == 254) return YES;                // link-local
    return NO;
}
static NSString *HSDevPushByteString(unsigned long long bytes) {
    return [NSByteCountFormatter stringFromByteCount:(long long)bytes
                                          countStyle:NSByteCountFormatterCountStyleFile];
}
// Current LAN IPv4 (en0 preferred), or nil off Wi-Fi.
static NSString *HSDevPushLocalIP(void) {
    struct ifaddrs *list = NULL;
    if (getifaddrs(&list) != 0) return nil;
    NSString *fallback = nil;
    NSString *result = nil;
    for (struct ifaddrs *ifa = list; ifa; ifa = ifa->ifa_next) {
        if (!ifa->ifa_addr || ifa->ifa_addr->sa_family != AF_INET) continue;
        if (!(ifa->ifa_flags & IFF_UP) || (ifa->ifa_flags & IFF_LOOPBACK))
            continue;
        struct sockaddr_in *sin = (struct sockaddr_in *)ifa->ifa_addr;
        uint32_t host = ntohl(sin->sin_addr.s_addr);
        if (!HSDevPushIsPrivateIPv4(host)) continue;
        char buf[INET_ADDRSTRLEN] = {0};
        inet_ntop(AF_INET, &sin->sin_addr, buf, sizeof(buf));
        NSString *ip = [NSString stringWithUTF8String:buf];
        NSString *name = [NSString stringWithUTF8String:ifa->ifa_name ?: ""];
        if ([name isEqualToString:@"en0"]) { result = ip; break; }
        if (!fallback) fallback = ip;
    }
    freeifaddrs(list);
    return result ?: fallback;
}

#pragma mark - Connection context

@interface HSDevPushConnection : NSObject
@property (nonatomic, assign) int fd;
@property (nonatomic, copy) NSString *peerIP;
@property (nonatomic, strong) NSDictionary *header;
@property (nonatomic, assign) BOOL cancelled;
@property (nonatomic, assign) BOOL decisionAccept;
@property (nonatomic, assign) BOOL decisionRemember;
@property (nonatomic, assign) BOOL importOK;
@property (nonatomic, copy) NSString *importError;
@property (nonatomic, strong) dispatch_semaphore_t decisionSemaphore;
@property (nonatomic, strong) dispatch_semaphore_t importSemaphore;
- (BOOL)sendDictionary:(NSDictionary *)dict;
- (void)cancel; // shutdown only; the owning thread closes the fd
@end
@implementation HSDevPushConnection
- (instancetype)init {
    if ((self = [super init])) {
        _fd = -1;
        _decisionSemaphore = dispatch_semaphore_create(0);
        _importSemaphore = dispatch_semaphore_create(0);
    }
    return self;
}
- (BOOL)sendDictionary:(NSDictionary *)dict {
    if (self.fd < 0 || ![NSJSONSerialization isValidJSONObject:dict])
        return NO;
    NSData *data = [NSJSONSerialization dataWithJSONObject:dict
                                                   options:0 error:nil];
    if (!data) return NO;
    NSMutableData *line = [data mutableCopy];
    [line appendBytes:"\n" length:1];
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
- (void)cancel {
    self.cancelled = YES;
    if (self.fd >= 0) shutdown(self.fd, SHUT_RDWR);
    dispatch_semaphore_signal(self.decisionSemaphore);
    dispatch_semaphore_signal(self.importSemaphore);
}
@end

#pragma mark - Manager

@interface HSDevPushManager () <NSNetServiceDelegate>
@property (nonatomic, assign, readwrite) BOOL running;
@property (nonatomic, assign, readwrite) BOOL published;
@property (nonatomic, assign, readwrite) NSInteger port;
@property (nonatomic, copy, readwrite) NSString *deviceName;
@property (nonatomic, copy, readwrite) NSString *localIP;
@property (nonatomic, copy, readwrite) NSString *lastError;
@property (nonatomic, copy, readwrite) NSString *lastEvent;
@property (nonatomic, assign, readwrite) BOOL busy;
@property (nonatomic, copy, readwrite) NSString *receivingName;
@property (nonatomic, assign, readwrite) double receivingProgress;
@end

@implementation HSDevPushManager {
    int _listenFD;
    NSNetService *_publishedService;
    HSDevPushConnection *_activeConnection;
    NSLock *_lock;
}

+ (instancetype)sharedManager {
    static HSDevPushManager *manager;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ manager = [[HSDevPushManager alloc] init]; });
    return manager;
}
- (instancetype)init {
    if ((self = [super init])) {
        _listenFD = -1;
        _lock = [[NSLock alloc] init];
        [NSUserDefaults.standardUserDefaults registerDefaults:@{
            kDevPushEnabled: @YES,
            kDevPushAutoSync: @YES,
        }];
        NSString *device = UIDevice.currentDevice.name ?: @"StarDock";
        // iOS 16+ returns a generic model name without an entitlement;
        // append a short stable suffix so two phones differ on desktop.
        if ([device isEqualToString:@"iPhone"] ||
            [device isEqualToString:@"iPad"]) {
            NSString *storedID = [NSUserDefaults.standardUserDefaults
                stringForKey:@"lan.selfID"];
            if (storedID.length < 6) {
                storedID = [NSUserDefaults.standardUserDefaults
                    stringForKey:@"devpush.deviceID"];
                if (storedID.length < 6) {
                    storedID = NSUUID.UUID.UUIDString.lowercaseString;
                    [NSUserDefaults.standardUserDefaults
                        setObject:storedID forKey:@"devpush.deviceID"];
                }
            }
            NSString *compact = [storedID
                stringByReplacingOccurrencesOfString:@"-" withString:@""];
            device = [NSString stringWithFormat:@"%@-%@", device,
                      [compact substringToIndex:6]];
        }
        _deviceName = HSDevPushSanitized(device, 48);
        if (!_deviceName.length) _deviceName = @"StarDock";
        _localIP = HSDevPushLocalIP();
    }
    return self;
}

#pragma mark Settings

- (BOOL)enabled {
    return [NSUserDefaults.standardUserDefaults boolForKey:kDevPushEnabled];
}
- (void)setEnabled:(BOOL)enabled {
    [NSUserDefaults.standardUserDefaults setBool:enabled
                                          forKey:kDevPushEnabled];
    if (enabled) [self startIfEnabled];
    else [self stopAllWithCancelActive:YES];
    [self notifyState];
}
- (BOOL)autoSyncEnabled {
    return [NSUserDefaults.standardUserDefaults boolForKey:kDevPushAutoSync];
}
- (void)setAutoSyncEnabled:(BOOL)autoSyncEnabled {
    [NSUserDefaults.standardUserDefaults setBool:autoSyncEnabled
                                          forKey:kDevPushAutoSync];
    [self notifyState];
}
- (NSString *)manualAddress {
    if (!self.running || self.port <= 0) return nil;
    NSString *ip = self.localIP ?: HSDevPushLocalIP();
    return ip.length ? [NSString stringWithFormat:@"%@:%ld", ip,
                        (long)self.port] : nil;
}
- (void)notifyState {
    dispatch_async(dispatch_get_main_queue(), ^{
        [NSNotificationCenter.defaultCenter
            postNotificationName:HSDevPushStateChangedNotification
                          object:self];
    });
}
- (void)setEvent:(NSString *)event error:(NSString *)error {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (event) self.lastEvent = event;
        self.lastError = error;
        [self notifyState];
    });
}

#pragma mark Authorised hot-sync pairs

- (NSArray<NSDictionary *> *)authorizedRecords {
    id raw = [NSUserDefaults.standardUserDefaults
        arrayForKey:kDevPushAuthorized];
    if (![raw isKindOfClass:NSArray.class]) return @[];
    NSMutableArray *out = [NSMutableArray array];
    for (id item in (NSArray *)raw) {
        if ([item isKindOfClass:NSDictionary.class] &&
            [item[@"sender"] isKindOfClass:NSString.class] &&
            [item[@"projectId"] isKindOfClass:NSString.class])
            [out addObject:item];
    }
    return out;
}
- (void)saveAuthorizedRecords:(NSArray<NSDictionary *> *)records {
    [NSUserDefaults.standardUserDefaults setObject:records
                                            forKey:kDevPushAuthorized];
    [self notifyState];
}
- (void)authorizeSender:(NSString *)sender
              projectId:(NSString *)projectId
                   name:(NSString *)name
            permissions:(NSArray<NSString *> *)permissions {
    NSMutableArray *records = [[self authorizedRecords] mutableCopy];
    [records removeObjectsAtIndexes:
        [records indexesOfObjectsPassingTest:
            ^BOOL(NSDictionary *r, NSUInteger i, BOOL *stop) {
                return [r[@"sender"] isEqualToString:sender] &&
                       [r[@"projectId"] isEqualToString:projectId];
            }]];
    [records addObject:@{
        @"sender": sender ?: @"", @"projectId": projectId ?: @"",
        @"name": name ?: @"", @"permissions": permissions ?: @[],
    }];
    [self saveAuthorizedRecords:records];
}
- (void)revokeAuthorizedAtIndex:(NSInteger)index {
    NSMutableArray *records = [[self authorizedRecords] mutableCopy];
    if (index < 0 || index >= (NSInteger)records.count) return;
    [records removeObjectAtIndex:(NSUInteger)index];
    [self saveAuthorizedRecords:records];
}
- (void)revokeAllAuthorized {
    [self saveAuthorizedRecords:@[]];
}
// Auto-accept only an authorised sender+project whose declared
// permissions have not grown beyond what the user approved.
- (BOOL)isAutoSyncAuthorizedForHeader:(NSDictionary *)header {
    if (!self.autoSyncEnabled || ![header[@"hot"] boolValue]) return NO;
    NSArray<NSString *> *permissions = header[@"manifestPermissions"] ?: @[];
    for (NSDictionary *record in [self authorizedRecords]) {
        if (![record[@"sender"] isEqualToString:header[@"sender"]] ||
            ![record[@"projectId"] isEqualToString:header[@"projectId"]])
            continue;
        NSSet *approved = [NSSet setWithArray:
            [record[@"permissions"] isKindOfClass:NSArray.class]
                ? record[@"permissions"] : @[]];
        for (NSString *perm in permissions) {
            if (![approved containsObject:perm]) return NO;
        }
        return YES;
    }
    return NO;
}

#pragma mark Listen / publish lifecycle

- (void)startIfEnabled {
    if (!self.enabled || self.running) return;
    [self startListening];
}
- (void)refreshBroadcast {
    // Foreground restore: sockets and Bonjour registrations from
    // before backgrounding are stale (Wi-Fi may have changed), so
    // re-listen and re-publish from scratch. An in-flight transfer
    // keeps its own connection.
    if (!self.enabled) return;
    [self stopListeningOnly];
    self.localIP = HSDevPushLocalIP();
    [self startListening];
}
- (void)stopForBackground {
    [self stopAllWithCancelActive:YES];
}
- (void)stopListeningOnly {
    if (_publishedService) {
        [_publishedService stop];
        _publishedService.delegate = nil;
        _publishedService = nil;
    }
    if (_listenFD >= 0) {
        shutdown(_listenFD, SHUT_RDWR); // wakes accept()
        close(_listenFD);
        _listenFD = -1;
    }
    self.running = NO;
    self.published = NO;
    self.port = 0;
    [self notifyState];
}
- (void)stopAllWithCancelActive:(BOOL)cancelActive {
    [self stopListeningOnly];
    if (cancelActive) {
        [_lock lock];
        HSDevPushConnection *active = _activeConnection;
        [_lock unlock];
        [active cancel];
    }
}
- (void)startListening {
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) {
        [self setEvent:nil error:L(@"推送接收服务启动失败，请重试")];
        return;
    }
    int one = 1;
    setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = 0; // system-assigned; Bonjour carries the real port
    if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0 ||
        listen(fd, 4) != 0) {
        close(fd);
        [self setEvent:nil error:L(@"推送接收服务启动失败，请重试")];
        return;
    }
    socklen_t len = sizeof(addr);
    getsockname(fd, (struct sockaddr *)&addr, &len);
    _listenFD = fd;
    self.port = ntohs(addr.sin_port);
    self.localIP = HSDevPushLocalIP();
    self.running = YES;
    self.lastError = nil;

    _publishedService = [[NSNetService alloc]
        initWithDomain:@"local." type:@"_stardock-dev._tcp."
                  name:self.deviceName port:(int)self.port];
    _publishedService.delegate = self;
    NSDictionary *txt = @{
        @"name": [self.deviceName dataUsingEncoding:NSUTF8StringEncoding],
        @"platform": [@"ios" dataUsingEncoding:NSUTF8StringEncoding],
        @"app": [@"StarDock" dataUsingEncoding:NSUTF8StringEncoding],
        @"v": [@"1" dataUsingEncoding:NSUTF8StringEncoding],
    };
    [_publishedService setTXTRecordData:
        [NSNetService dataFromTXTRecordDictionary:txt]];
    [_publishedService publish];
    [self setEvent:[NSString stringWithFormat:
                        L(@"正在等待电脑推送（%@）"),
                        self.manualAddress ?: L(@"本机地址未知")]
             error:nil];
    [self notifyState];

    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        while (YES) {
            struct sockaddr_in peer;
            socklen_t peerLen = sizeof(peer);
            int clientFD = accept(fd, (struct sockaddr *)&peer, &peerLen);
            if (clientFD < 0) break; // listener closed (stop/refresh)
            char buf[INET_ADDRSTRLEN] = {0};
            inet_ntop(AF_INET, &peer.sin_addr, buf, sizeof(buf));
            NSString *peerIP = [NSString stringWithUTF8String:buf];
            BOOL lan = HSDevPushIsPrivateIPv4(ntohl(peer.sin_addr.s_addr));
            [weakSelf handleClientFD:clientFD peerIP:peerIP isLAN:lan];
        }
    });
}
- (void)netServiceDidPublish:(NSNetService *)sender {
    if (sender != _publishedService) return;
    self.published = YES;
    [self notifyState];
}
- (void)netService:(NSNetService *)sender
     didNotPublish:(NSDictionary<NSString *, NSNumber *> *)errorDict {
    if (sender != _publishedService) return;
    // TCP manual address still works; the usual cause is the local
    // network permission being off, so point at the fix.
    self.published = NO;
    [self setEvent:nil error:L(@"Bonjour 广播失败：请确认已在系统设置中允许星坞使用本地网络；也可让电脑用本机 IP:端口手动连接")];
}

#pragma mark Connection handling (one transfer at a time)

- (void)handleClientFD:(int)fd peerIP:(NSString *)peerIP isLAN:(BOOL)isLAN {
    int one = 1;
    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));
    setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, sizeof(one));
    HSDevPushConnection *conn = [[HSDevPushConnection alloc] init];
    conn.fd = fd;
    conn.peerIP = peerIP;
    if (!isLAN || !self.enabled) {
        [conn sendDictionary:@{@"type": @"reject",
                               @"reason": isLAN ? @"disabled" : @"not_lan"}];
        close(fd);
        return;
    }
    [_lock lock];
    BOOL busy = _activeConnection != nil;
    if (!busy) _activeConnection = conn;
    [_lock unlock];
    if (busy) {
        [conn sendDictionary:@{@"type": @"reject", @"reason": @"busy"}];
        close(fd);
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        self.busy = YES;
        [self notifyState];
    });
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        [weakSelf runConnection:conn];
        close(fd);
        conn.fd = -1;
        [_lock lock];
        if (_activeConnection == conn) _activeConnection = nil;
        [_lock unlock];
        dispatch_async(dispatch_get_main_queue(), ^{
            weakSelf.busy = NO;
            weakSelf.receivingName = nil;
            weakSelf.receivingProgress = 0;
            [weakSelf notifyState];
        });
    });
}
- (void)setReceiveTimeout:(NSTimeInterval)seconds fd:(int)fd {
    struct timeval tv;
    tv.tv_sec = (time_t)seconds;
    tv.tv_usec = 0;
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));
}
// Read one newline-terminated header line; bytes past the newline
// (a pipelining sender) are returned as the body prefix.
- (NSData *)readHeaderLine:(HSDevPushConnection *)conn
                    prefix:(NSData **)prefixOut {
    [self setReceiveTimeout:kDevPushHeaderTimeout fd:conn.fd];
    NSMutableData *buffer = [NSMutableData data];
    uint8_t chunk[8192];
    while (buffer.length <= kDevPushMaxHeader) {
        ssize_t n = recv(conn.fd, chunk, sizeof(chunk), 0);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            return nil; // closed, timed out or cancelled
        }
        [buffer appendBytes:chunk length:(NSUInteger)n];
        const uint8_t *bytes = buffer.bytes;
        for (NSUInteger i = 0; i < buffer.length; i++) {
            if (bytes[i] != '\n') continue;
            if (prefixOut) {
                *prefixOut = i + 1 < buffer.length
                    ? [buffer subdataWithRange:
                           NSMakeRange(i + 1, buffer.length - i - 1)]
                    : [NSData data];
            }
            return [buffer subdataWithRange:NSMakeRange(0, i)];
        }
    }
    return nil; // oversize header
}
// Validate + normalise a dev-push header. Returns nil and sets
// *reasonOut to a wire reject reason when invalid.
- (NSDictionary *)validatedHeader:(NSData *)line
                           reason:(NSString **)reasonOut {
    id parsed = line.length
        ? [NSJSONSerialization JSONObjectWithData:line options:0 error:nil]
        : nil;
    if (![parsed isKindOfClass:NSDictionary.class]) {
        *reasonOut = @"bad_header";
        return nil;
    }
    NSDictionary *raw = parsed;
    if (![raw[@"type"] isEqualToString:@"dev-push"] ||
        [raw[@"v"] integerValue] != 1) {
        *reasonOut = @"bad_header";
        return nil;
    }
    NSString *projectId = HSDevPushSanitized(raw[@"projectId"], 128);
    NSCharacterSet *badID = [[NSCharacterSet characterSetWithCharactersInString:
        @"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-"]
        invertedSet];
    if (!projectId.length ||
        [projectId rangeOfCharacterFromSet:badID].location != NSNotFound) {
        *reasonOut = @"bad_header";
        return nil;
    }
    long long size = [raw[@"size"] isKindOfClass:NSNumber.class]
        ? [raw[@"size"] longLongValue] : 0;
    if (size <= 0) { *reasonOut = @"bad_header"; return nil; }
    if (size > HSDevPushMaxBytes) { *reasonOut = @"too_large"; return nil; }
    NSString *sha = [raw[@"sha256"] isKindOfClass:NSString.class]
        ? [raw[@"sha256"] lowercaseString] : @"";
    NSCharacterSet *badHex = [[NSCharacterSet characterSetWithCharactersInString:
        @"0123456789abcdef"] invertedSet];
    if (sha.length != 64 ||
        [sha rangeOfCharacterFromSet:badHex].location != NSNotFound) {
        *reasonOut = @"bad_header";
        return nil;
    }
    // fileName is display + extension only; the temp file name is
    // generated locally, so no path from the wire is ever trusted.
    NSString *fileName = HSDevPushSanitized(
        [raw[@"fileName"] isKindOfClass:NSString.class]
            ? [raw[@"fileName"] lastPathComponent] : @"", 120);
    NSString *ext = fileName.pathExtension.lowercaseString;
    if (![@[@"stardock", @"zip", @"html", @"htm"] containsObject:ext]) {
        *reasonOut = @"unsupported_type";
        return nil;
    }
    NSDictionary *manifest = [raw[@"manifest"]
        isKindOfClass:NSDictionary.class] ? raw[@"manifest"] : nil;
    NSMutableArray<NSString *> *permissions = [NSMutableArray array];
    if ([manifest[@"permissions"] isKindOfClass:NSArray.class]) {
        for (id item in (NSArray *)manifest[@"permissions"]) {
            NSString *perm = HSDevPushSanitized(
                [item isKindOfClass:NSString.class]
                    ? [item lowercaseString] : @"", 40);
            if (perm.length && ![permissions containsObject:perm])
                [permissions addObject:perm];
        }
    }
    NSString *name = HSDevPushSanitized(raw[@"name"], 120);
    if (!name.length)
        name = HSDevPushSanitized(manifest[@"name"], 120);
    if (!name.length) name = fileName.stringByDeletingPathExtension;
    return @{
        @"projectId": projectId,
        @"name": name,
        @"fileName": fileName,
        @"size": @(size),
        @"sha256": sha,
        @"sender": HSDevPushSanitized(raw[@"sender"], 80),
        @"hot": @([raw[@"hot"] boolValue]),
        @"manifest": manifest ?: [NSNull null],
        @"manifestPermissions": permissions,
    };
}
- (void)runConnection:(HSDevPushConnection *)conn {
    NSData *prefix = nil;
    NSData *line = [self readHeaderLine:conn prefix:&prefix];
    if (!line) return; // silent drop: timeout / garbage / cancelled
    NSString *reason = nil;
    NSDictionary *header = [self validatedHeader:line reason:&reason];
    if (!header) {
        [conn sendDictionary:@{@"type": @"reject",
                               @"reason": reason ?: @"bad_header"}];
        if ([reason isEqualToString:@"too_large"]) {
            [self setEvent:nil error:[NSString stringWithFormat:
                L(@"已拒绝超过 200MB 的推送（上限 %@）"),
                HSDevPushByteString((unsigned long long)HSDevPushMaxBytes)]];
        }
        return;
    }
    conn.header = header;
    BOOL autoSync = [self isAutoSyncAuthorizedForHeader:header];
    if (!autoSync) {
        // Confirm before a single body byte is read.
        __weak typeof(self) weakSelf = self;
        dispatch_async(dispatch_get_main_queue(), ^{
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2 || !self2.onConfirmRequest) {
                dispatch_semaphore_signal(conn.decisionSemaphore);
                return;
            }
            self2.onConfirmRequest(header, conn.peerIP,
                ^(BOOL accept, BOOL remember) {
                    conn.decisionAccept = accept;
                    conn.decisionRemember = remember;
                    dispatch_semaphore_signal(conn.decisionSemaphore);
                });
        });
        long wait = dispatch_semaphore_wait(
            conn.decisionSemaphore,
            dispatch_time(DISPATCH_TIME_NOW,
                          (int64_t)(kDevPushConfirmTimeout * NSEC_PER_SEC)));
        if (wait != 0 || conn.cancelled || !conn.decisionAccept) {
            [conn sendDictionary:@{@"type": @"reject",
                @"reason": wait != 0 ? @"timeout" : @"user_rejected"}];
            [self setEvent:[NSString stringWithFormat:
                                L(@"已拒绝「%@」的推送"), header[@"name"]]
                     error:nil];
            return;
        }
        if (conn.decisionRemember) {
            [self authorizeSender:header[@"sender"]
                        projectId:header[@"projectId"]
                             name:header[@"name"]
                      permissions:header[@"manifestPermissions"]];
        }
    }
    if (![conn sendDictionary:@{@"type": @"accept"}]) return;
    NSMutableDictionary *fullHeader = [header mutableCopy];
    fullHeader[@"autoSync"] = @(autoSync);
    [self receiveBody:conn header:fullHeader prefix:prefix autoSync:autoSync];
}
- (void)receiveBody:(HSDevPushConnection *)conn
             header:(NSDictionary *)header
             prefix:(NSData *)prefix
           autoSync:(BOOL)autoSync {
    long long size = [header[@"size"] longLongValue];
    NSString *ext = [header[@"fileName"] pathExtension].lowercaseString;
    NSString *path = [NSTemporaryDirectory() stringByAppendingPathComponent:
        [NSString stringWithFormat:@"devpush-%@.%@",
         [NSUUID.UUID.UUIDString substringToIndex:8], ext]];
    NSFileManager *fm = NSFileManager.defaultManager;
    [fm createFileAtPath:path contents:nil attributes:nil];
    NSFileHandle *handle = [NSFileHandle fileHandleForWritingAtPath:path];
    if (!handle) {
        [conn sendDictionary:@{@"type": @"done", @"ok": @NO,
                               @"error": @"receive_failed"}];
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        self.receivingName = header[@"name"];
        self.receivingProgress = 0;
        [self notifyState];
        if (autoSync && self.onNotice) {
            self.onNotice([NSString stringWithFormat:
                               L(@"正在自动同步「%@」…"), header[@"name"]],
                          NO);
        }
    });
    [self setReceiveTimeout:kDevPushBodyIdleTimeout fd:conn.fd];
    CC_SHA256_CTX shaCtx;
    CC_SHA256_Init(&shaCtx);
    long long received = 0;
    BOOL failed = NO;
    NSData *pending = prefix;
    uint8_t chunk[65536];
    NSTimeInterval lastProgress = 0;
    while (received < size && !failed) {
        const uint8_t *bytes;
        NSUInteger count;
        if (pending.length) {
            count = MIN(pending.length, (NSUInteger)(size - received));
            bytes = pending.bytes;
            pending = nil;
        } else {
            ssize_t n = recv(conn.fd, chunk,
                             MIN(sizeof(chunk), (size_t)(size - received)),
                             0);
            if (n <= 0) {
                if (n < 0 && errno == EINTR) continue;
                failed = YES; // stall timeout / disconnect / cancelled
                break;
            }
            bytes = chunk;
            count = (NSUInteger)n;
        }
        @try {
            [handle writeData:[NSData dataWithBytes:bytes length:count]];
        } @catch (NSException *e) {
            failed = YES;
            break;
        }
        CC_SHA256_Update(&shaCtx, bytes, (CC_LONG)count);
        received += (long long)count;
        NSTimeInterval now = NSDate.date.timeIntervalSince1970;
        if (now - lastProgress > 0.25) {
            lastProgress = now;
            double progress = size > 0 ? (double)received / (double)size : 0;
            dispatch_async(dispatch_get_main_queue(), ^{
                self.receivingProgress = progress;
                [self notifyState];
            });
        }
    }
    [handle closeFile];
    if (failed || received != size) {
        [fm removeItemAtPath:path error:nil];
        [conn sendDictionary:@{@"type": @"done", @"ok": @NO,
                               @"error": @"receive_failed"}];
        if (!conn.cancelled) {
            NSString *message = [NSString stringWithFormat:
                L(@"「%@」接收中断（已收 %@ / %@），原站点未动。请确认手机与电脑在同一 Wi-Fi、路由器未开 AP 隔离，然后在电脑上重新推送。"),
                header[@"name"],
                HSDevPushByteString((unsigned long long)received),
                HSDevPushByteString((unsigned long long)size)];
            [self setEvent:nil error:message];
            dispatch_async(dispatch_get_main_queue(), ^{
                if (self.onErrorAlert)
                    self.onErrorAlert(L(@"推送接收失败"), message);
            });
        }
        return;
    }
    uint8_t digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256_Final(digest, &shaCtx);
    NSMutableString *hex = [NSMutableString string];
    for (int i = 0; i < CC_SHA256_DIGEST_LENGTH; i++)
        [hex appendFormat:@"%02x", digest[i]];
    if (![hex isEqualToString:header[@"sha256"]]) {
        [fm removeItemAtPath:path error:nil];
        [conn sendDictionary:@{@"type": @"done", @"ok": @NO,
                               @"error": @"sha256_mismatch"}];
        NSString *message = [NSString stringWithFormat:
            L(@"「%@」校验失败（SHA-256 不一致），文件已丢弃，原站点未动。请在电脑上重新推送；若反复失败，换一个 Wi-Fi 或关闭路由器 AP 隔离再试。"),
            header[@"name"]];
        [self setEvent:nil error:message];
        dispatch_async(dispatch_get_main_queue(), ^{
            if (self.onErrorAlert)
                self.onErrorAlert(L(@"推送校验失败"), message);
        });
        return;
    }
    // Verified. Hand to the shell for import; its result becomes the
    // {"type":"done"} reply so the desktop knows the real outcome.
    __weak typeof(self) weakSelf = self;
    dispatch_async(dispatch_get_main_queue(), ^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2 || !self2.onFileReady) {
            conn.importOK = NO;
            conn.importError = @"import_unavailable";
            dispatch_semaphore_signal(conn.importSemaphore);
            return;
        }
        self2.onFileReady(path, header, ^(BOOL ok, NSString *error) {
            conn.importOK = ok;
            conn.importError = error;
            dispatch_semaphore_signal(conn.importSemaphore);
        });
    });
    long wait = dispatch_semaphore_wait(
        conn.importSemaphore,
        dispatch_time(DISPATCH_TIME_NOW,
                      (int64_t)(kDevPushImportTimeout * NSEC_PER_SEC)));
    // Only delete once the shell says the import finished; on
    // timeout/cancel the import may still be reading the file, and
    // a leaked temp file is cleaned up by the system.
    if (wait == 0 && !conn.cancelled)
        [fm removeItemAtPath:path error:nil];
    if (wait != 0 || conn.cancelled) {
        [conn sendDictionary:@{@"type": @"done", @"ok": @NO,
                               @"error": @"import_timeout"}];
        return;
    }
    if (conn.importOK) {
        [conn sendDictionary:@{@"type": @"done", @"ok": @YES}];
        [self setEvent:[NSString stringWithFormat:
                            L(@"已接收并导入「%@」（%@）"),
                            header[@"name"],
                            HSDevPushByteString((unsigned long long)size)]
                 error:nil];
    } else {
        [conn sendDictionary:@{@"type": @"done", @"ok": @NO,
            @"error": conn.importError.length
                ? conn.importError : @"import_failed"}];
        [self setEvent:nil error:[NSString stringWithFormat:
            L(@"「%@」导入失败：%@"), header[@"name"],
            conn.importError ?: L(@"未知错误")]];
    }
}

+ (BOOL)isLANHost:(NSString *)host {
    if (!host.length) return NO;
    NSString *lower = host.lowercaseString;
    if ([lower isEqualToString:@"localhost"] ||
        [lower hasSuffix:@".local"])
        return YES;
    struct in_addr addr;
    if (inet_pton(AF_INET, host.UTF8String, &addr) != 1) return NO;
    return HSDevPushIsPrivateIPv4(ntohl(addr.s_addr));
}
@end

#pragma mark - Receiver panel UI (bilingual, experimental)

static UIColor *HSDevPushDynamic(UIColor *light, UIColor *dark) {
    return [UIColor colorWithDynamicProvider:
        ^UIColor *(UITraitCollection *trait) {
            return trait.userInterfaceStyle == UIUserInterfaceStyleDark
                ? dark : light;
        }];
}
static UIColor *HSDevPushText(void) {
    return HSDevPushDynamic(
        [UIColor colorWithRed:0.11 green:0.14 blue:0.28 alpha:1],
        [UIColor colorWithRed:0.96 green:0.97 blue:1 alpha:1]);
}
static UIColor *HSDevPushSecondary(void) {
    return HSDevPushDynamic(
        [UIColor colorWithRed:0.35 green:0.40 blue:0.52 alpha:1],
        [UIColor colorWithWhite:1 alpha:0.62]);
}
static UILabel *HSDevPushLabel(NSString *text, CGFloat size,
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
static UIView *HSDevPushCard(void) {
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
    card.layer.borderColor = HSDevPushDynamic(
        [UIColor colorWithWhite:1 alpha:0.65],
        [UIColor colorWithWhite:1 alpha:0.28]).CGColor;
    card.layer.shadowColor = UIColor.blackColor.CGColor;
    card.layer.shadowOpacity = 0.12;
    card.layer.shadowRadius = 16;
    card.layer.shadowOffset = CGSizeMake(0, 6);
    return card;
}
static UIButton *HSDevPushButton(NSString *title, NSString *symbol) {
    UIButton *button = [UIButton buttonWithType:UIButtonTypeSystem];
    UIButtonConfiguration *cfg =
        [UIButtonConfiguration plainButtonConfiguration];
    cfg.title = title;
    cfg.cornerStyle = UIButtonConfigurationCornerStyleLarge;
    cfg.baseForegroundColor = HSDevPushText();
    cfg.background.backgroundColor = HSDevPushDynamic(
        [UIColor colorWithWhite:1 alpha:0.65],
        [UIColor colorWithWhite:1 alpha:0.14]);
    cfg.background.strokeColor = HSDevPushDynamic(
        [UIColor colorWithWhite:1 alpha:0.65],
        [UIColor colorWithWhite:1 alpha:0.28]);
    cfg.background.strokeWidth = 0.8;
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

@interface HSDevPushViewController ()
@property (nonatomic, strong) UIScrollView *scrollView;
@property (nonatomic, strong) UIView *contentView;
@property (nonatomic, assign) CGFloat lastLayoutWidth;
@end

@implementation HSDevPushViewController
- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = L(@"电脑推送接收（试验性）");
    self.view.backgroundColor = HSDevPushDynamic(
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
               name:HSDevPushStateChangedNotification object:nil];
    [self rebuild];
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    [HSDevPushManager.sharedManager startIfEnabled];
    [self rebuild];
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
- (void)enabledChanged:(UISwitch *)sender {
    HSDevPushManager.sharedManager.enabled = sender.on;
}
- (void)autoSyncChanged:(UISwitch *)sender {
    HSDevPushManager.sharedManager.autoSyncEnabled = sender.on;
}
- (void)copyAddressTapped {
    NSString *address = HSDevPushManager.sharedManager.manualAddress;
    if (!address.length) return;
    UIPasteboard.generalPasteboard.string = address;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:L(@"本机地址已复制")
                         message:address
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:L(@"好")
                                              style:UIAlertActionStyleDefault
                                            handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)revokeTapped:(UIButton *)sender {
    [HSDevPushManager.sharedManager revokeAuthorizedAtIndex:sender.tag];
}
- (void)revokeAllTapped {
    [HSDevPushManager.sharedManager revokeAllAuthorized];
}
- (void)openSystemSettingsTapped {
    NSURL *url = [NSURL URLWithString:UIApplicationOpenSettingsURLString];
    [UIApplication.sharedApplication openURL:url options:@{}
                           completionHandler:nil];
}
// One labelled switch row inside a card; returns the row height used.
- (CGFloat)addSwitchRowTo:(UIView *)card y:(CGFloat)y width:(CGFloat)w
                    title:(NSString *)title subtitle:(NSString *)subtitle
                       on:(BOOL)on action:(SEL)action {
    UILabel *label = HSDevPushLabel(title, 15, UIFontWeightMedium,
                                    HSDevPushText());
    label.frame = CGRectMake(16, y + 8, w - 32 - 70, 22);
    [card addSubview:label];
    UILabel *sub = HSDevPushLabel(subtitle, 13, UIFontWeightRegular,
                                  HSDevPushSecondary());
    sub.frame = CGRectMake(16, y + 30, w - 32 - 70, 34);
    [card addSubview:sub];
    UISwitch *sw = [[UISwitch alloc] init];
    sw.on = on;
    sw.onTintColor = [UIColor colorWithRed:0.10 green:0.62 blue:0.48 alpha:1];
    sw.accessibilityLabel = title;
    [sw addTarget:self action:action
        forControlEvents:UIControlEventValueChanged];
    CGSize size = sw.bounds.size;
    sw.frame = CGRectMake(w - 16 - size.width, y + (64 - size.height) / 2,
                          size.width, size.height);
    [card addSubview:sw];
    return 64;
}
- (void)rebuild {
    if (!self.scrollView) return;
    [self.contentView removeFromSuperview];
    HSDevPushManager *manager = HSDevPushManager.sharedManager;
    CGFloat width = MIN(self.view.bounds.size.width - 40, 560);
    if (width <= 0) width = 320;
    CGFloat x = (self.view.bounds.size.width - width) / 2;
    UIView *content = [[UIView alloc]
        initWithFrame:CGRectMake(x, 0, width, 10)];
    self.contentView = content;
    [self.scrollView addSubview:content];
    CGFloat y = 16;

    // Status card: service state, manual address, last event/error.
    UIView *card = HSDevPushCard();
    [content addSubview:card];
    CGFloat cy = 16;
    NSString *status;
    if (!manager.enabled) {
        status = L(@"接收服务已关闭");
    } else if (manager.busy && manager.receivingName.length) {
        status = [NSString stringWithFormat:L(@"正在接收「%@」… %ld%%"),
                  manager.receivingName,
                  (long)(manager.receivingProgress * 100)];
    } else if (manager.running) {
        status = manager.published
            ? L(@"正在等待电脑推送（Bonjour 已广播）")
            : L(@"正在等待电脑推送（广播未成功，可用手动地址）");
    } else {
        status = L(@"接收服务未运行");
    }
    UILabel *statusLabel = HSDevPushLabel(status, 17, UIFontWeightBold,
                                          HSDevPushText());
    statusLabel.frame = CGRectMake(16, cy, width - 32, 48);
    [card addSubview:statusLabel];
    cy += 52;
    NSString *detail = [NSString stringWithFormat:
        L(@"本机：%@\n手动地址（电脑搜不到时填这个）：%@"),
        manager.deviceName,
        manager.manualAddress ?: L(@"未运行或未连 Wi-Fi")];
    UILabel *detailLabel = HSDevPushLabel(detail, 14, UIFontWeightRegular,
                                          HSDevPushSecondary());
    CGSize detailSize = [detailLabel sizeThatFits:
        CGSizeMake(width - 32, CGFLOAT_MAX)];
    detailLabel.frame = CGRectMake(16, cy, width - 32, detailSize.height);
    [card addSubview:detailLabel];
    cy += detailSize.height + 12;
    if (manager.manualAddress.length) {
        UIButton *copy = HSDevPushButton(L(@"复制本机 IP:端口"), @"doc.on.doc");
        copy.frame = CGRectMake(14, cy, width - 28, 46);
        [copy addTarget:self action:@selector(copyAddressTapped)
            forControlEvents:UIControlEventTouchUpInside];
        [card addSubview:copy];
        cy += 46 + 12;
    }
    NSString *event = manager.lastError.length
        ? manager.lastError : manager.lastEvent;
    if (event.length) {
        UILabel *eventLabel = HSDevPushLabel(
            event, 13, UIFontWeightRegular,
            manager.lastError.length
                ? [UIColor colorWithRed:0.85 green:0.30 blue:0.25 alpha:1]
                : HSDevPushSecondary());
        CGSize eventSize = [eventLabel sizeThatFits:
            CGSizeMake(width - 32, CGFLOAT_MAX)];
        eventLabel.frame = CGRectMake(16, cy, width - 32, eventSize.height);
        [card addSubview:eventLabel];
        cy += eventSize.height + 12;
    }
    cy += [self addSwitchRowTo:card y:cy width:width
                         title:L(@"接收服务")
                      subtitle:L(@"App 在前台时广播并监听，电脑可直接推送")
                            on:manager.enabled
                        action:@selector(enabledChanged:)];
    cy += [self addSwitchRowTo:card y:cy width:width
                         title:L(@"热同步自动接收")
                      subtitle:L(@"已授权的电脑+项目更新时不再弹窗，导入后自动刷新")
                            on:manager.autoSyncEnabled
                        action:@selector(autoSyncChanged:)];
    cy += 10;
    card.frame = CGRectMake(0, y, width, cy);
    y += cy + 22;

    // Authorised hot-sync pairs.
    UILabel *authTitle = HSDevPushLabel(L(@"已授权自动同步"), 13,
                                        UIFontWeightSemibold,
                                        HSDevPushSecondary());
    authTitle.frame = CGRectMake(4, y, width - 8, 18);
    [content addSubview:authTitle];
    y += 24;
    UIView *authCard = HSDevPushCard();
    [content addSubview:authCard];
    cy = 12;
    NSArray<NSDictionary *> *records = [manager authorizedRecords];
    if (records.count == 0) {
        UILabel *empty = HSDevPushLabel(
            L(@"还没有授权。电脑推送时选「接收，今后自动同步」后会出现在这里，可随时撤销。"),
            13, UIFontWeightRegular, HSDevPushSecondary());
        CGSize size = [empty sizeThatFits:CGSizeMake(width - 32, CGFLOAT_MAX)];
        empty.frame = CGRectMake(16, cy, width - 32, size.height);
        [authCard addSubview:empty];
        cy += size.height + 12;
    }
    for (NSInteger i = 0; i < (NSInteger)records.count; i++) {
        NSDictionary *record = records[i];
        NSString *text = [NSString stringWithFormat:L(@"%@ · 来自 %@"),
                          record[@"name"] ?: record[@"projectId"],
                          record[@"sender"] ?: @""];
        UILabel *label = HSDevPushLabel(text, 14, UIFontWeightMedium,
                                        HSDevPushText());
        label.frame = CGRectMake(16, cy + 10, width - 32 - 84, 24);
        [authCard addSubview:label];
        UIButton *revoke = HSDevPushButton(L(@"撤销"), nil);
        revoke.tag = i;
        revoke.frame = CGRectMake(width - 16 - 76, cy, 76, 44);
        [revoke addTarget:self action:@selector(revokeTapped:)
            forControlEvents:UIControlEventTouchUpInside];
        [authCard addSubview:revoke];
        cy += 48;
    }
    if (records.count > 0) {
        UIButton *all = HSDevPushButton(L(@"全部撤销"), nil);
        all.frame = CGRectMake(14, cy + 4, width - 28, 46);
        [all addTarget:self action:@selector(revokeAllTapped)
            forControlEvents:UIControlEventTouchUpInside];
        [authCard addSubview:all];
        cy += 46 + 16;
    }
    authCard.frame = CGRectMake(0, y, width, cy);
    y += cy + 22;

    // Guidance: permission / AP isolation / plaintext warning.
    UIView *guideCard = HSDevPushCard();
    [content addSubview:guideCard];
    UILabel *guide = HSDevPushLabel(
        L(@"搜不到手机时依次检查：\n1. 手机与电脑连同一个 Wi-Fi（不要用访客网络）；\n2. 系统设置 → 隐私与安全性 → 本地网络 → 允许星坞；\n3. 路由器关闭 AP 隔离 / 客户端隔离；\n4. 仍不行就在电脑上手动填上面的 IP:端口。\n\n⚠️ 试验性功能：局域网明文传输，勿在公共 Wi-Fi 推送敏感内容。每次推送都会先弹窗确认（已授权热同步除外），上限 200MB。"),
        13, UIFontWeightRegular, HSDevPushSecondary());
    CGSize guideSize = [guide sizeThatFits:CGSizeMake(width - 32, CGFLOAT_MAX)];
    guide.frame = CGRectMake(16, 14, width - 32, guideSize.height);
    [guideCard addSubview:guide];
    cy = 14 + guideSize.height + 12;
    UIButton *settings = HSDevPushButton(L(@"打开系统设置"), @"gearshape");
    settings.frame = CGRectMake(14, cy, width - 28, 46);
    [settings addTarget:self action:@selector(openSystemSettingsTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [guideCard addSubview:settings];
    cy += 46 + 14;
    guideCard.frame = CGRectMake(0, y, width, cy);
    y += cy + 28;

    content.frame = CGRectMake(x, 0, width, y);
    self.scrollView.contentSize = CGSizeMake(self.view.bounds.size.width, y);
}
@end
