// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock — experimental LAN multiplayer (protocol v1,
// dialect convergence R-01…R-09; LAN v2 encryption / replay /
// chunk layer below). v3.8 adds direct join (manual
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
// LAN v2 (caps "enc","replay-log","chunk" on top of the v1
// framing; hello/welcome keep v=1 so old hosts still accept us):
// hello carries caps + enc:{suites:["P256-AES256GCM"],
// eph:<base64 65B uncompressed P-256 public key>,
// nonce:<base64 16B>, auth:"qr"|"code"|"none"} and the host
// answers enc-hello with the same enc structure before welcome.
// Keys: ECDH + HKDF-SHA256(ikm=shared||psk, salt=
// clientNonce||hostNonce, info="stardock-lan-v2/c2h" | "/h2c"),
// psk = the 128-bit secret in the QR/deep-link s= parameter
// (auth "qr", host authenticated); manual-code joins mix no psk
// (auth "code", encrypted but unauthenticated — UI says so) and
// old plaintext peers stay usable unless the host enables
// encryptionOnly (reject reason "enc_required"), labelled plain
// in the UI. After enc-hello every packet travels as
// {"t":"enc","n":counter,"d":"<base64 nonce12||ct+tag>"}
// AES-256-GCM, AAD "stardock-lan-v2", counter strictly
// increasing per direction (replay/reorder drops the link).
// Replay: the host stamps a monotonic seq on every relayed msg,
// keeps a ring log (500 entries / 2MB) and, on a resume hello
// carrying lastSeq, replays the missed entries relevant to that
// peer; beyond the log it sends {"t":"need_snapshot"} and fires
// the sync hook so the host page pushes a snapshot. Clients
// dedupe by seq; JS onMessage detail carries seq. Chunk: a
// packet too large for one line (snapshot) is split into
// {"t":"chunk","id","idx","total","data":<base64 slice>} frames
// and reassembled by the receiver (<=4MB packet) when both
// sides negotiated the chunk cap.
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
// LAN v2 security state for UI labelling. encAuth is the weakest
// link of the current session: "qr" (encrypted, QR-secret
// authenticated), "code" (encrypted, manual code — host identity
// unverified), "none" (encrypted, no auth material), "plain"
// (legacy plaintext peer/host) or nil when idle. As host it is
// the weakest authed member (nil while the room is empty).
@property (nonatomic, copy, readonly) NSString *encAuth;
@property (nonatomic, assign, readonly) BOOL encrypted;
// Host setting (persisted): refuse plaintext (pre-v2) joiners
// with reject reason "enc_required" instead of labelling them.
@property (nonatomic, assign) BOOL encryptionOnly;
// Social caps (approve/roles, additive; wire v stays 1).
// allowApprove: nearby one-tap join with host approval (default
// OFF, anti-harassment). Requests arrive via onEvent
// {kind:"join-request", requestId, id, name, role, fingerprint,
// verified/proofBound}; answer with approveJoinRequest:trust: /
// denyJoinRequest:. Device identity is a Keychain P-256 keypair
// under the unified "device-proof" cap: hello carries devicePub,
// the host withholds welcome until the sealed enc-ack deviceProof
// (ECDSA over peerId + both handshake nonces) verifies, and the
// fingerprint is hash(devicePub). Only a proven identity can be
// auto-trusted or persisted as trusted; legacy peers without the
// cap join by code/QR or one-off approval only.
// Blocked fingerprints are refused on every join path (code,
// QR, approve, resume). Admission of an encrypted joiner waits
// for its first valid sealed frame (enc-ack/ping/msg), proving
// key and, for auth "qr", QR-secret possession; until then it
// is not in peers and receives no relay or replay. Resume
// tokens rotate on every admission and are bound to the seat's
// verified device/auth level; replay history is resume-only.
// The hello role is a request: controller is host-assigned
// (explicit approval or setRole:forPeer:), template role sets
// are enforced, and a resumed seat keeps its assigned role.
// Spectator anti-peek delay (draw/board) covers relay, host,
// directed and replay msgs through a bounded queue.
@property (nonatomic, assign) BOOL allowApprove;
@property (nonatomic, copy, readonly) NSString *selfRole;
@property (nonatomic, copy) NSString *roomTemplate;
- (BOOL)approveJoinRequest:(NSString *)requestId trust:(BOOL)trust;
- (BOOL)denyJoinRequest:(NSString *)requestId;
- (BOOL)blockDeviceFingerprint:(NSString *)fingerprint;
- (BOOL)setRole:(NSString *)role forPeer:(NSString *)peerID;
// Nearby one-tap join without a code (host must allowApprove).
// role is a request; the host assigns the effective role.
- (void)joinHostApprove:(NSString *)host
                   port:(NSInteger)port
               roomName:(NSString *)roomName
                   role:(NSString *)role;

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
// LAN v2: secret is the 16-byte QR/deep-link secret (s= param);
// with it the session is auth "qr" (host authenticated), without
// it auth "code" (encrypted, unverified). nil/invalid secret
// behaves exactly like joinHost:port:code:roomName:.
- (void)joinHost:(NSString *)host
            port:(NSInteger)port
            code:(NSString *)code
        roomName:(NSString *)roomName
          secret:(NSData *)secret;
// Host only: stardock://join?host=..&port=..&code=..&room=..&s=..
// (s = base64url 128-bit LAN v2 secret) for the QR code /
// copyable invite link; nil unless hosting with a LAN IP.
- (NSString *)joinURLString;
// Parse a scanned / deep-linked join string. Accepts the
// stardock://join?... form above. Returns
// {host, port (NSNumber), code, room, secret? (NSData 16B)} or
// nil when malformed (a malformed s= is malformed, never a
// silent downgrade to unverified).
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
