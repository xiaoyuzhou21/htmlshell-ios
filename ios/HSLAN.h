// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock — experimental LAN multiplayer (protocol v1,
// dialect convergence R-01…R-09). v3.8 adds direct join (manual
// IP:port + code, QR scan and the stardock://join deep link) for
// networks where mDNS discovery is blocked (AP isolation, personal
// hotspot, ...). All join paths end in the same TCP hello +
// 4-digit pairing-code gate, and every dial target is restricted
// to private/loopback/link-local addresses.
// Discovery: Bonjour _stardock._tcp, TXT v=1/room/host,
// instance name StarDock-<shortid>; manual IP:port join is the
// fallback when mDNS is filtered. Transport: TCP, newline-delimited
// JSON (UTF-8, <=256KB per line). The host relays "msg" packets and
// stamps "from"/"fromName"; a 4-digit pairing code gates joining
// (5 failures per source IP -> 30s cooldown). Standard parameters:
// hello 5s absolute deadline, ping 10s / dead 30s (ping carries ts,
// pong echoes it), room 16 including host, 300 msg/s per connection,
// write backlog over 4MB drops that member only.
// Reconnect: welcome carries resumeToken; hello may present it to
// resume a seat the host retains for 90s (peers mark it away:true).
// A dropped joiner auto-reconnects (1/2/4/8/15s backoff, 120s
// window, sends queue up to 100) unless the user disconnected or
// the host left. When a member joins, the host page receives a
// {kind:"sync", peerJoined:{id,name,host}, peers, room} event and
// should answer with a state snapshot directed to peerJoined.id.
// LAN only: manual joins accept private/loopback/link-local
// addresses only, so nothing here is reachable from the internet.
#import <UIKit/UIKit.h>

extern NSString * const HSLANStateChangedNotification;

@interface HSLANManager : NSObject
+ (instancetype)sharedManager;
// idle | hosting | joining | connected | reconnecting
@property (nonatomic, copy, readonly) NSString *state;
@property (nonatomic, assign, readonly) BOOL isHost;
@property (nonatomic, assign, readonly) BOOL reconnecting;
@property (nonatomic, copy, readonly) NSString *pairingCode; // host only
@property (nonatomic, copy, readonly) NSString *roomName;
@property (nonatomic, copy, readonly) NSString *selfID;
@property (nonatomic, copy, readonly) NSString *selfName;
@property (nonatomic, copy, readonly) NSString *lastError;
// [{id, name, host, away?}] including self once in a room.
@property (nonatomic, copy, readonly) NSArray<NSDictionary *> *peers;
// [{name, room, host}] resolved Bonjour rooms (joinable).
@property (nonatomic, copy, readonly) NSArray<NSDictionary *> *discoveredRooms;
@property (nonatomic, assign, readonly) BOOL browsing;
// Host address, two shapes of the same listener:
// hostAddress/hostPort (v3.8) — plain LAN IPv4 peers can dial
// directly (en0, then hotspot bridge, then other private IPv4;
// nil when no LAN interface is up) and the bound TCP port
// (0 unless hosting; identical to listenPort).
@property (nonatomic, copy, readonly) NSString *hostAddress;
@property (nonatomic, assign, readonly) NSInteger hostPort;
// Best local IPv4 for manual joins; "IP:port" while hosting,
// plain IP otherwise, nil when no LAN address is available.
@property (nonatomic, copy, readonly) NSString *localAddress;
@property (nonatomic, assign, readonly) NSInteger listenPort;

// Page bridge callbacks (always invoked on the main queue).
// onMessage: application messages only, {data, from, fromName?, to?}.
// onState: canonical {connected, role, room, selfId, peerCount,
// reconnecting} plus legacy fields. onEvent: {kind:"error"|"sync", …}.
@property (nonatomic, copy) void (^onMessage)(NSDictionary *detail);
@property (nonatomic, copy) void (^onState)(NSDictionary *state);
@property (nonatomic, copy) void (^onEvent)(NSDictionary *event);

- (NSDictionary *)stateDictionary;
- (void)startHosting;
- (void)startBrowsing;
- (void)stopBrowsing;
- (void)joinRoomAtIndex:(NSInteger)index code:(NSString *)code;
// v3.8 direct join without mDNS: dial host:port (IP literal or
// hostname; resolved addresses are filtered to LAN ranges before
// dialling) and present the same pairing code in the hello
// packet. Used by manual entry, QR scan and stardock://join deep
// links. Invalid input / unreachable host lands in lastError,
// state idle.
- (void)joinHost:(NSString *)host
            port:(NSInteger)port
            code:(NSString *)code
        roomName:(NSString *)roomName;
// Host only: stardock://join?host=..&port=..&code=..&room=.. for the
// QR code / copyable invite link; nil unless hosting with a LAN IP.
- (NSString *)joinURLString;
// Parse a scanned / deep-linked join string. Accepts the
// stardock://join?... form above. Returns
// {host, port (NSNumber), code, room} or nil when malformed.
+ (NSDictionary *)joinParametersFromURLString:(NSString *)string;
// Manual fallback: host is an IP literal (v4 or v6, optional %zone).
// Returns NO and sets lastError for malformed/non-LAN addresses.
- (BOOL)joinRoomAtHost:(NSString *)host
                  port:(NSInteger)port
                  code:(NSString *)code;
- (void)disconnect;
// data: any JSON value. to: peer id, or nil to broadcast. Directed
// to self delivers locally. Returns NO (and fires an error event)
// when not in a room, oversize, unserializable, the directed peer
// is absent, or the reconnect queue is full.
- (BOOL)sendData:(id)data to:(NSString *)peerID;
@end

@interface HSLANViewController : UIViewController
// YES when presented as a sheet root (shows a Close button);
// NO when pushed from Settings (navigation back is enough).
@property (nonatomic, assign) BOOL showsCloseButton;
@end
