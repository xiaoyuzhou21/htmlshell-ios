// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Noncommercial license.
// .stardock encrypted package support (opt-in content protection;
// plain packages are never gated).
// Format: docs/package-encryption.md (AES-256-GCM chunked, HKDF wrap).
#import <Foundation/Foundation.h>
NS_ASSUME_NONNULL_BEGIN
// Error codes in domain StarDockPackageCrypto. The import UI
// offers a .key picker (and auto-retry) for MissingKey /
// KeyMismatch instead of a dead-end alert.
typedef NS_ENUM(NSInteger, HSPackageCryptoErrorCode) {
    HSPackageCryptoErrorGeneric = 1,
    HSPackageCryptoErrorMissingKey = 2,
    HSPackageCryptoErrorKeyMismatch = 3,
};
@interface HSPackageCrypto : NSObject
// YES when staging manifest declares encryption.
+ (BOOL)stagingIsEncrypted:(NSString *)staging;
// Decrypt encrypted files in staging in place using the license
// secret previously imported into Keychain for this distribution.
// On success manifest.json is rewritten as formatVersion=1 without
// the encryption block so the normal import pipeline proceeds.
// Plain (unencrypted) staging returns YES untouched.
+ (BOOL)decryptStagingIfNeeded:(NSString *)staging
                         error:(NSError *_Nullable *_Nullable)errorOut;
// Import a .key authorization file into Keychain (device-bound
// storage, this-device-only). Returns distributionId or nil.
+ (nullable NSString *)importKeyFileAtURL:(NSURL *)url
                                    error:(NSError *_Nullable *_Nullable)errorOut;
+ (BOOL)isKeyFileURL:(NSURL *)url;
// Stable device fingerprint handed to the author for device-bound
// issuance (hash of identifierForVendor, never the raw value).
+ (NSString *)deviceFingerprint;
// In-app share packaging: pack a profile www/ tree into a
// .stardock package at packagePath. Plain by default; encrypt=YES
// is the creator's explicit opt-in and also writes the licence
// file to keyPath (required then) — package and key must be
// delivered through different channels, never bundled. base is
// the declared manifest metadata (name/version/author/entry/
// permissions/lan/...); user state is never packed. A root
// manifest.json in www/ is replaced by the rebuilt manifest.
// On failure both outputs are removed.
+ (BOOL)packWWWDirectory:(NSString *)www
                    base:(nullable NSDictionary *)base
                 encrypt:(BOOL)encrypt
             packagePath:(NSString *)packagePath
                 keyPath:(nullable NSString *)keyPath
                   error:(NSError *_Nullable *_Nullable)errorOut;
@end
NS_ASSUME_NONNULL_END
