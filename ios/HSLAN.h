// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock v3.6 — experimental LAN multiplayer (protocol v1).
// Discovery: Bonjour _stardock._tcp, TXT v=1/room/host,
// instance name StarDock-<shortid>. Transport: TCP, newline-delimited
// JSON (UTF-8, <=256KB per line). The host relays "msg" packets and
// stamps "from"; a 4-digit pairing code gates joining. LAN only:
// the listener binds the local network and discovery is mDNS, so
// nothing here is reachable from the internet.
#import <UIKit/UIKit.h>

extern NSString * const HSLANStateChangedNotification;

@interface HSLANManager : NSObject
+ (instancetype)sharedManager;
// idle | hosting | joining | connected
@property (nonatomic, copy, readonly) NSString *state;
@property (nonatomic, assign, readonly) BOOL isHost;
@property (nonatomic, copy, readonly) NSString *pairingCode; // host only
@property (nonatomic, copy, readonly) NSString *roomName;
@property (nonatomic, copy, readonly) NSString *selfID;
@property (nonatomic, copy, readonly) NSString *selfName;
@property (nonatomic, copy, readonly) NSString *lastError;
// [{id, name, host}] including self once in a room.
@property (nonatomic, copy, readonly) NSArray<NSDictionary *> *peers;
// [{name, room, host}] resolved Bonjour rooms (joinable).
@property (nonatomic, copy, readonly) NSArray<NSDictionary *> *discoveredRooms;
@property (nonatomic, assign, readonly) BOOL browsing;

// Page bridge callbacks (always invoked on the main queue).
@property (nonatomic, copy) void (^onMessage)(NSDictionary *detail);
@property (nonatomic, copy) void (^onState)(NSDictionary *state);

- (NSDictionary *)stateDictionary;
- (void)startHosting;
- (void)startBrowsing;
- (void)stopBrowsing;
- (void)joinRoomAtIndex:(NSInteger)index code:(NSString *)code;
- (void)disconnect;
// data: any JSON value. to: peer id, or nil to broadcast.
// Returns NO when not in a room or the packet exceeds the size cap.
- (BOOL)sendData:(id)data to:(NSString *)peerID;
@end

@interface HSLANViewController : UIViewController
// YES when presented as a sheet root (shows a Close button);
// NO when pushed from Settings (navigation back is enough).
@property (nonatomic, assign) BOOL showsCloseButton;
@end
