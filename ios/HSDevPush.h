// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// 星坞 StarDock v3.7 — DevPush receiver (电脑开发 → 手机导入一条龙).
//
// Channel A (LAN direct push, protocol v1): while the app is in the
// foreground the phone publishes Bonjour `_stardock-dev._tcp`
// (TXT name=<device>&platform=ios&app=StarDock&v=1) and listens on a
// system-assigned TCP port. The desktop sends one newline-terminated
// JSON header {"type":"dev-push",...}; nothing of the file body is
// received before the user confirms (or a previously authorised
// hot-sync pair auto-accepts). After {"type":"accept"} the body is
// streamed to a temp file, SHA-256 verified, handed to the shell for
// import, and the result is reported back as {"type":"done",...}.
//
// Resume （断点续传）: a sender that understands resume sends
// header {"resume":true,"offset":<hint>}; the accept reply
// carries the authoritative {"offset":M} = bytes of this exact
// sha256 already held in the partial cache (keyed by sha256,
// 24h, bounded count), and the sender streams only size-M
// bytes. Interrupted transfers keep the partial; a sha256
// mismatch discards it. Senders without "resume" get offset 0
// behaviour exactly as before (their partial is still kept, so
// a later resume-capable retry can continue).
//
// Pairing token + pair-auth-v2: when the user authorises hot
// auto-sync and the import succeeds, done carries "pairToken"
// (64 hex, 256-bit random; phone stores only its SHA-256) and
// "pairTokenExpiresAt" (90 days). The token is never sent
// again: a hot header carries pairAuth{v:2,clientNonce}, the
// phone replies auth-challenge {serverNonce,proof}, the
// desktop answers auth-proof — mutual HMAC-SHA256 proofs keyed
// by SHA-256(pairToken) before accept/body. Every authorised
// success rotates the token. Expired/legacy grants fail hot
// closed (manual re-pair); a legacy bearer pairToken header is
// ignored and downgraded to manual confirmation. Revoking in
// Settings deletes the stored hash and invalidates the token.
//
// Channel B (QR import) is the `stardock://import?url=` URL scheme,
// handled by the shell (see main.m); this manager only exposes the
// LAN-host check it shares with the TCP path.
//
// Safety: private-LAN peers only, 200MB cap, header/body/confirm
// timeouts, sanitised names, generated temp file names (no path
// traversal from fileName), one transfer at a time, plaintext-on-LAN
// warning in the UI. Experimental feature.
#import <UIKit/UIKit.h>

extern NSString * const HSDevPushStateChangedNotification;

// 200MB hard cap shared by the TCP push and QR download paths.
extern const long long HSDevPushMaxBytes;

@interface HSDevPushManager : NSObject
+ (instancetype)sharedManager;

// Settings (persisted; both default ON — auto-sync only ever applies
// to sender+project pairs the user explicitly authorised AND that
// pass the pair-auth-v2 mutual HMAC proof).
@property (nonatomic, assign) BOOL enabled;
@property (nonatomic, assign) BOOL autoSyncEnabled;

// Live state for Settings / the receiver panel.
@property (nonatomic, assign, readonly) BOOL running;   // TCP listening
@property (nonatomic, assign, readonly) BOOL published; // Bonjour ok
@property (nonatomic, assign, readonly) NSInteger port;
@property (nonatomic, copy, readonly) NSString *deviceName;
@property (nonatomic, copy, readonly) NSString *localIP;
// "192.168.1.8:54321" manual fallback address, or nil when not running.
@property (nonatomic, copy, readonly) NSString *manualAddress;
@property (nonatomic, copy, readonly) NSString *lastError;
@property (nonatomic, copy, readonly) NSString *lastEvent;
@property (nonatomic, assign, readonly) BOOL busy; // confirming/receiving
@property (nonatomic, copy, readonly) NSString *receivingName;
@property (nonatomic, assign, readonly) double receivingProgress; // 0..1

// Shell callbacks (always invoked on the main queue).
// Confirm a push header; call decision exactly once (accept, and
// whether to remember this sender+project for hot auto-sync).
@property (nonatomic, copy) void (^onConfirmRequest)(
    NSDictionary *header, NSString *peerIP,
    void (^decision)(BOOL accept, BOOL rememberAutoSync));
// A verified file is ready to import; call completion with the
// import result so the desktop gets its {"type":"done"} reply.
// The temp file is deleted by the manager after completion.
@property (nonatomic, copy) void (^onFileReady)(
    NSString *filePath, NSDictionary *header,
    void (^completion)(BOOL ok, NSString *error));
// Toast-worthy notices (auto-sync received, import done, ...).
@property (nonatomic, copy) void (^onNotice)(NSString *text, BOOL success);
// Failures the user should see and act on (checksum mismatch etc.).
@property (nonatomic, copy) void (^onErrorAlert)(NSString *title,
                                                 NSString *message);

// Foreground lifecycle: start on launch / return to foreground
// (re-broadcasts Bonjour and refreshes the LAN address), stop when
// backgrounded so nothing listens while the app is away.
- (void)startIfEnabled;
- (void)refreshBroadcast; // foreground restore: re-publish + re-listen
- (void)stopForBackground;

// Authorised hot-sync pairs: [{sender, projectId, name,
// permissions, tokenHash}] (hash only; the token itself is never
// stored or exposed).
- (NSArray<NSDictionary *> *)authorizedRecords;
- (void)revokeAuthorizedAtIndex:(NSInteger)index;
- (void)revokeAllAuthorized;

// YES for private / loopback / link-local IPv4 hosts and *.local
// names (the QR download channel must stay on the LAN too).
+ (BOOL)isLANHost:(NSString *)host;
// Broader private-host check for download redirect policy: also
// covers 0.0.0.0/8, CGNAT 100.64/10, *.localhost/*.internal/
// *.home.arpa and IPv6 loopback/ULA/link-local (incl. v4-mapped).
+ (BOOL)isPrivateHost:(NSString *)host;
@end

@interface HSDevPushViewController : UIViewController
// YES when presented as a sheet root (shows a Close button);
// NO when pushed from Settings (navigation back is enough).
@property (nonatomic, assign) BOOL showsCloseButton;
@end
