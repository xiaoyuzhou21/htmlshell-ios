// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Noncommercial license.
// .stardock encrypted package support (official curated only).
// Format: docs/package-encryption.md (AES-256-GCM chunked, HKDF wrap).
#import <Foundation/Foundation.h>
NS_ASSUME_NONNULL_BEGIN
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
@end
NS_ASSUME_NONNULL_END
