// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Noncommercial license.
// See HSPackageCrypto.h. Honest boundary: HTML runs as plaintext in
// the WebView; encryption raises copying cost and enables tracing,
// it is not unbreakable. Encryption is opt-in content protection
// (curated listings, or a creator explicitly enabling it when
// packing a share package — default off); everyday packages stay
// plain and unrestricted.
#import "HSPackageCrypto.h"
#import <UIKit/UIKit.h>
#import <CommonCrypto/CommonCrypto.h>
#import "HSGCMCore.h"
#import "zip_min.h"
#import <Security/Security.h>
#import <zlib.h>

static NSError *HSCryptoErrorCode(NSString *message,
                                  HSPackageCryptoErrorCode code) {
    return [NSError errorWithDomain:@"StarDockPackageCrypto"
                               code:code
        userInfo:@{NSLocalizedDescriptionKey: message}];
}
static NSError *HSCryptoError(NSString *message) {
    return HSCryptoErrorCode(message, HSPackageCryptoErrorGeneric);
}
static NSData *HSB64(id value) {
    if (![value isKindOfClass:NSString.class]) return nil;
    return [[NSData alloc] initWithBase64EncodedString:value options:0];
}
static NSData *HSHMAC(NSData *key, NSData *data) {
    unsigned char out[CC_SHA256_DIGEST_LENGTH];
    CCHmac(kCCHmacAlgSHA256, key.bytes, key.length,
           data.bytes, data.length, out);
    return [NSData dataWithBytes:out length:sizeof(out)];
}
// HKDF-SHA256, L=32 (single expand block).
static NSData *HSHKDF(NSData *ikm, NSData *salt, NSData *info) {
    NSData *prk = HSHMAC(salt.length ? salt
        : [NSMutableData dataWithLength:CC_SHA256_DIGEST_LENGTH], ikm);
    NSMutableData *t = [NSMutableData dataWithData:info];
    unsigned char one = 1;
    [t appendBytes:&one length:1];
    return HSHMAC(prk, t);
}
// AES-256-GCM decrypt; ct includes trailing 16B tag. Uses the
// shared hand-written core in HSGCMCore.h (same code as LAN v2,
// NIST-vector pinned in CI) — no second GHASH copy here.
static NSData *HSGCMDecrypt(NSData *key, NSData *nonce,
                            NSData *ctWithTag, NSData *aad) {
    if (key.length != 32 || nonce.length != 12 || ctWithTag.length < 16)
        return nil;
    NSUInteger ctLen = ctWithTag.length - 16;
    const unsigned char *ct = ctWithTag.bytes;
    NSMutableData *out = [NSMutableData dataWithLength:ctLen];
    if (!hs_gcm_aes256_gcm(key.bytes, nonce.bytes, ct, ctLen,
                           aad.bytes, aad.length,
                           out.mutableBytes,
                           (uint8_t *)ct + ctLen, 0))
        return nil;
    return out;
}
// AES-256-GCM encrypt; returns ct || 16B tag (packaging side).
static NSData *HSGCMEncrypt(NSData *key, NSData *nonce,
                            NSData *plain, NSData *aad) {
    if (key.length != 32 || nonce.length != 12) return nil;
    NSMutableData *out = [NSMutableData dataWithLength:plain.length + 16];
    if (!hs_gcm_aes256_gcm(key.bytes, nonce.bytes, plain.bytes,
                           plain.length, aad.bytes, aad.length,
                           out.mutableBytes,
                           (uint8_t *)out.mutableBytes + plain.length,
                           1))
        return nil;
    return out;
}
static NSData *HSRandomBytes(NSUInteger count) {
    NSMutableData *data = [NSMutableData dataWithLength:count];
    if (SecRandomCopyBytes(kSecRandomDefault, count,
                           data.mutableBytes) != errSecSuccess)
        return nil;
    return data;
}
static NSString *HSHexString(NSData *data) {
    NSMutableString *hex = [NSMutableString string];
    const unsigned char *bytes = data.bytes;
    for (NSUInteger i = 0; i < data.length; i++)
        [hex appendFormat:@"%02x", bytes[i]];
    return hex;
}
static NSData *HSJoinAAD(NSArray<NSString *> *parts) {
    NSMutableData *data = [NSMutableData data];
    for (NSUInteger i = 0; i < parts.count; i++) {
        if (i) { unsigned char z = 0; [data appendBytes:&z length:1]; }
        [data appendData:[parts[i] dataUsingEncoding:NSUTF8StringEncoding]];
    }
    return data;
}
static NSString * const kHSKeyService = @"com.mystar.htmlshell.pkgkey";
static BOOL HSKeychainStore(NSString *account, NSData *secret) {
    NSDictionary *query = @{
        (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
        (__bridge id)kSecAttrService: kHSKeyService,
        (__bridge id)kSecAttrAccount: account,
    };
    SecItemDelete((__bridge CFDictionaryRef)query);
    NSMutableDictionary *add = query.mutableCopy;
    add[(__bridge id)kSecValueData] = secret;
    add[(__bridge id)kSecAttrAccessible] =
        (__bridge id)kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly;
    return SecItemAdd((__bridge CFDictionaryRef)add, NULL) == errSecSuccess;
}
static NSData *HSKeychainLoad(NSString *account) {
    NSDictionary *query = @{
        (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
        (__bridge id)kSecAttrService: kHSKeyService,
        (__bridge id)kSecAttrAccount: account,
        (__bridge id)kSecReturnData: @YES,
        (__bridge id)kSecMatchLimit: (__bridge id)kSecMatchLimitOne,
    };
    CFTypeRef out = NULL;
    if (SecItemCopyMatching((__bridge CFDictionaryRef)query, &out)
            != errSecSuccess) return nil;
    return (__bridge_transfer NSData *)out;
}

@implementation HSPackageCrypto
+ (NSString *)deviceFingerprint {
    NSString *idfv = UIDevice.currentDevice.identifierForVendor.UUIDString ?: @"";
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    NSData *data = [idfv dataUsingEncoding:NSUTF8StringEncoding];
    CC_SHA256(data.bytes, (CC_LONG)data.length, digest);
    NSMutableString *hex = [NSMutableString string];
    for (int i = 0; i < CC_SHA256_DIGEST_LENGTH; i++)
        [hex appendFormat:@"%02x", digest[i]];
    return hex;
}
+ (BOOL)isKeyFileURL:(NSURL *)url {
    return [url.pathExtension.lowercaseString isEqualToString:@"key"];
}
+ (NSString *)importKeyFileAtURL:(NSURL *)url error:(NSError **)errorOut {
    BOOL scoped = [url startAccessingSecurityScopedResource];
    NSData *data = [NSData dataWithContentsOfURL:url];
    if (scoped) [url stopAccessingSecurityScopedResource];
    id parsed = data.length && data.length <= 64 * 1024
        ? [NSJSONSerialization JSONObjectWithData:data options:0 error:nil]
        : nil;
    if (![parsed isKindOfClass:NSDictionary.class] ||
        ![parsed[@"format"] isEqual:@"stardock-key"]) {
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"这不是有效的星坞授权钥匙文件（.key）。", nil));
        return nil;
    }
    NSString *distId = parsed[@"distributionId"];
    NSData *secret = HSB64(parsed[@"licenseSecret"]);
    if (![distId isKindOfClass:NSString.class] || distId.length != 32 ||
        secret.length != 32) {
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"授权钥匙文件内容不完整。", nil));
        return nil;
    }
    if (!HSKeychainStore(distId, secret)) {
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"钥匙存入钥匙串失败。", nil));
        return nil;
    }
    return distId;
}
+ (NSDictionary *)rawManifest:(NSString *)staging {
    NSData *data = [NSData dataWithContentsOfFile:
        [staging stringByAppendingPathComponent:@"manifest.json"]];
    if (!data.length || data.length > 1024 * 1024) return nil;
    id parsed = [NSJSONSerialization JSONObjectWithData:data
                                                options:0 error:nil];
    return [parsed isKindOfClass:NSDictionary.class] ? parsed : nil;
}
+ (BOOL)stagingIsEncrypted:(NSString *)staging {
    return [[self rawManifest:staging][@"encryption"]
        isKindOfClass:NSDictionary.class];
}
+ (BOOL)decryptStagingIfNeeded:(NSString *)staging error:(NSError **)errorOut {
    NSDictionary *raw = [self rawManifest:staging];
    NSDictionary *enc = [raw[@"encryption"] isKindOfClass:NSDictionary.class]
        ? raw[@"encryption"] : nil;
    if (!enc) return YES; // plain package: unrestricted, untouched
    // Type-check every nested field: a malformed manifest must
    // fail cleanly, never crash on subscripting a non-dict.
    NSDictionary *watermark =
        [enc[@"watermark"] isKindOfClass:NSDictionary.class]
            ? enc[@"watermark"] : nil;
    NSDictionary *provenance =
        [raw[@"provenance"] isKindOfClass:NSDictionary.class]
            ? raw[@"provenance"] : nil;
    NSDictionary *kdf = [enc[@"kdf"] isKindOfClass:NSDictionary.class]
        ? enc[@"kdf"] : nil;
    NSDictionary *binding =
        [enc[@"binding"] isKindOfClass:NSDictionary.class]
            ? enc[@"binding"] : nil;
    NSString *distId = watermark[@"distributionId"];
    NSString *provId = provenance[@"distributionId"];
    NSArray *files = [enc[@"encryptedFiles"] isKindOfClass:NSArray.class]
        ? enc[@"encryptedFiles"] : nil;
    NSData *salt = HSB64(kdf[@"salt"]);
    NSData *wrapped = HSB64(enc[@"wrappedKey"]);
    NSData *baseNonce = HSB64(enc[@"baseNonce"]);
    NSUInteger chunkSize = [enc[@"chunkSize"] unsignedIntegerValue];
    NSString *bindingType =
        [binding[@"type"] isKindOfClass:NSString.class]
            ? binding[@"type"] : @"key-file";
    if (![distId isKindOfClass:NSString.class] || distId.length != 32 ||
        (provId && ![provId isEqual:distId]) || !files ||
        salt.length != 16 || wrapped.length != 60 ||
        baseNonce.length != 12 || !chunkSize || chunkSize > 4 * 1024 * 1024) {
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"加密包结构不完整或已被篡改，已取消导入。", nil));
        return NO;
    }
    NSData *secret = HSKeychainLoad(distId);
    if (secret.length != 32) {
        if (errorOut) *errorOut = HSCryptoErrorCode(
            NSLocalizedString(@"这是加密保护包，本机还没有它的授权钥匙。请选择作者单独交付的 .key 授权文件，导入后会自动重试这个包。", nil),
            HSPackageCryptoErrorMissingKey);
        return NO;
    }
    NSMutableData *info = [NSMutableData dataWithData:
        [@"stardock-ak-v1" dataUsingEncoding:NSUTF8StringEncoding]];
    unsigned char zero = 0;
    [info appendBytes:&zero length:1];
    [info appendData:[bindingType dataUsingEncoding:NSUTF8StringEncoding]];
    NSString *fingerprintHash =
        [binding[@"fingerprintHash"] isKindOfClass:NSString.class]
            ? binding[@"fingerprintHash"] : @"";
    if ([bindingType isEqualToString:@"device"]) {
        [info appendBytes:&zero length:1];
        [info appendData:[[self deviceFingerprint]
            dataUsingEncoding:NSUTF8StringEncoding]];
    }
    NSData *ak = HSHKDF(secret, salt, info);
    NSData *wrapAAD = HSJoinAAD(@[@"stardock-wrap-v1", distId,
        [raw[@"id"] isKindOfClass:NSString.class] ? raw[@"id"] : @"",
        bindingType, fingerprintHash ?: @""]);
    NSData *cek = HSGCMDecrypt(ak,
        [wrapped subdataWithRange:NSMakeRange(0, 12)],
        [wrapped subdataWithRange:NSMakeRange(12, wrapped.length - 12)],
        wrapAAD);
    if (cek.length != 32) {
        if (errorOut) *errorOut = HSCryptoErrorCode(
            [bindingType isEqualToString:@"device"]
            ? NSLocalizedString(@"此授权是发给另一台设备的，在这台设备上无法打开。请联系作者按本机指纹重新签发。", nil)
            : NSLocalizedString(@"本机保存的授权钥匙与这个包不匹配。可以选择正确的 .key 授权文件后自动重试。", nil),
            HSPackageCryptoErrorKeyMismatch);
        return NO;
    }
    // All entries must be unique strings before sorting/use:
    // duplicates would half-decrypt a path then fail on retry.
    if ([NSSet setWithArray:files].count != files.count) {
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"加密包结构不完整或已被篡改，已取消导入。", nil));
        return NO;
    }
    for (id entry in files) {
        if (![entry isKindOfClass:NSString.class]) {
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"加密包结构不完整或已被篡改，已取消导入。", nil));
            return NO;
        }
    }
    NSFileManager *fm = NSFileManager.defaultManager;
    NSArray<NSString *> *sorted = [files
        sortedArrayUsingComparator:^NSComparisonResult(
            NSString *a, NSString *b) {
            return [a compare:b options:NSLiteralSearch];
        }];
    for (NSUInteger fileIndex = 0; fileIndex < sorted.count; fileIndex++) {
        NSString *rel = sorted[fileIndex];
        if (![rel isKindOfClass:NSString.class] ||
            [rel hasPrefix:@"/"] || [rel containsString:@".."]) {
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"加密包文件路径不安全，已取消导入。", nil));
            return NO;
        }
        NSString *path = [staging stringByAppendingPathComponent:rel];
        NSData *blob = [NSData dataWithContentsOfFile:path];
        if (!blob) {
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"加密包缺少文件，已取消导入。", nil));
            return NO;
        }
        NSMutableData *plain = [NSMutableData data];
        NSUInteger offset = 0, chunkIndex = 0;
        BOOL ok = YES;
        while (offset < blob.length || (blob.length == 0 && chunkIndex == 0)) {
            if (offset + 5 > blob.length) { ok = NO; break; }
            const unsigned char *bytes = blob.bytes;
            uint32_t ctLen = ((uint32_t)bytes[offset] << 24) |
                ((uint32_t)bytes[offset+1] << 16) |
                ((uint32_t)bytes[offset+2] << 8) | bytes[offset+3];
            unsigned char flags = bytes[offset+4];
            offset += 5;
            if (ctLen < 16 || ctLen > chunkSize + 16 ||
                offset + ctLen > blob.length) { ok = NO; break; }
            BOOL last = (offset + ctLen == blob.length);
            NSMutableData *nonce = baseNonce.mutableCopy;
            unsigned char *nb = nonce.mutableBytes;
            uint64_t counter = ((uint64_t)fileIndex << 32) | chunkIndex;
            for (int i = 0; i < 8; i++)
                nb[11 - i] ^= (unsigned char)(counter >> (8 * i));
            NSData *aad = HSJoinAAD(@[@"stardock-enc-v1", distId, rel,
                [NSString stringWithFormat:@"%lu", (unsigned long)fileIndex],
                [NSString stringWithFormat:@"%lu", (unsigned long)chunkIndex],
                [NSString stringWithFormat:@"%u", flags],
                last ? @"1" : @"0"]);
            NSData *chunk = HSGCMDecrypt(cek, nonce,
                [blob subdataWithRange:NSMakeRange(offset, ctLen)], aad);
            if (!chunk) { ok = NO; break; }
            offset += ctLen;
            chunkIndex++;
            if (flags & 1) {
                NSMutableData *inflated =
                    [NSMutableData dataWithLength:chunkSize];
                uLongf outLen = chunkSize;
                if (uncompress(inflated.mutableBytes, &outLen,
                               chunk.bytes, chunk.length) != Z_OK) {
                    ok = NO; break;
                }
                inflated.length = outLen;
                [plain appendData:inflated];
            } else {
                [plain appendData:chunk];
            }
            if (last) break;
        }
        if (!ok || offset != blob.length) {
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"加密包校验失败（可能已被篡改），已取消导入，原内容未动。", nil));
            return NO;
        }
        NSString *tmp = [path stringByAppendingString:@".dec-tmp"];
        if (![plain writeToFile:tmp atomically:NO] ||
            ![fm removeItemAtPath:path error:nil] ||
            ![fm moveItemAtPath:tmp toPath:path error:nil]) {
            [fm removeItemAtPath:tmp error:nil];
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"解密写入失败，已取消导入。", nil));
            return NO;
        }
    }
    NSMutableDictionary *manifest = raw.mutableCopy;
    manifest[@"formatVersion"] = @1;
    [manifest removeObjectForKey:@"encryption"];
    NSData *json = [NSJSONSerialization dataWithJSONObject:manifest
                                                   options:0 error:nil];
    return [json writeToFile:
        [staging stringByAppendingPathComponent:@"manifest.json"]
        atomically:YES];
}

#pragma mark Share packaging (plain by default, opt-in encryption)

// Declared-metadata manifest for a share package. base carries
// name/version/author/description/icon/entry/permissions/lan/
// themeColor/networkAllowlist/permissionReasons/id as available;
// anything else in base (user state) is dropped here.
+ (NSMutableDictionary *)shareManifestWithBase:(NSDictionary *)base
                                         entry:(NSString *)entry
                                       encrypt:(BOOL)encrypt {
    NSMutableDictionary *manifest = [NSMutableDictionary dictionary];
    manifest[@"formatVersion"] = encrypt ? @2 : @1;
    for (NSString *field in @[@"id", @"name", @"version", @"author",
                              @"description", @"icon", @"themeColor"]) {
        if ([base[field] isKindOfClass:NSString.class] &&
            [base[field] length])
            manifest[field] = base[field];
    }
    if (![manifest[@"name"] length]) manifest[@"name"] = @"StarDock";
    manifest[@"entry"] = entry ?: @"index.html";
    manifest[@"permissions"] =
        [base[@"permissions"] isKindOfClass:NSArray.class]
            ? base[@"permissions"] : @[];
    if ([base[@"lan"] isKindOfClass:NSDictionary.class])
        manifest[@"lan"] = base[@"lan"];
    if ([base[@"networkAllowlist"] isKindOfClass:NSArray.class])
        manifest[@"networkAllowlist"] = base[@"networkAllowlist"];
    if ([base[@"permissionReasons"] isKindOfClass:NSDictionary.class])
        manifest[@"permissionReasons"] = base[@"permissionReasons"];
    return manifest;
}

// Encrypt one file chunk-by-chunk (256KiB) into a temp file.
// HTML gets the distribution watermark before </body> (tail when
// absent or the file is too large to read whole). Returns the
// temp path or nil; plaintext/ciphertext totals accumulate.
+ (NSString *)encryptFileAtPath:(NSString *)path
                            rel:(NSString *)rel
                      fileIndex:(NSUInteger)fileIndex
                            cek:(NSData *)cek
                      baseNonce:(NSData *)baseNonce
                         distId:(NSString *)distId
                   plainBytes:(unsigned long long *)plainBytes
                  cipherBytes:(unsigned long long *)cipherBytes {
    const NSUInteger chunkSize = 256 * 1024;
    NSString *lower = rel.lowercaseString;
    BOOL isHTML = [lower hasSuffix:@".html"] ||
                  [lower hasSuffix:@".htm"];
    NSData *mark = [[NSString stringWithFormat:
        @"<!--stardock-wm:%@-->", distId]
        dataUsingEncoding:NSUTF8StringEncoding];
    // Byte source: whole (watermarked) data for ordinary HTML,
    // otherwise a file handle plus an optional tail watermark.
    NSData *whole = nil;
    NSFileHandle *input = nil;
    NSData *tail = nil;
    NSDictionary *attrs = [NSFileManager.defaultManager
        attributesOfItemAtPath:path error:nil];
    unsigned long long size = [attrs[NSFileSize] unsignedLongLongValue];
    if (isHTML && size <= 64ULL * 1024 * 1024) {
        NSData *html = [NSData dataWithContentsOfFile:path];
        if (!html) return nil;
        NSString *text = [[NSString alloc] initWithData:html
            encoding:NSISOLatin1StringEncoding];
        NSRange body = [text rangeOfString:@"</body>"
            options:NSCaseInsensitiveSearch | NSBackwardsSearch];
        NSMutableData *marked = [NSMutableData data];
        if (body.location == NSNotFound) {
            [marked appendData:html];
            [marked appendData:mark];
        } else {
            [marked appendData:
                [html subdataWithRange:NSMakeRange(0, body.location)]];
            [marked appendData:mark];
            [marked appendData:[html subdataWithRange:
                NSMakeRange(body.location,
                            html.length - body.location)]];
        }
        whole = marked;
    } else {
        input = [NSFileHandle fileHandleForReadingAtPath:path];
        if (!input) return nil;
        if (isHTML) tail = mark;
    }
    NSString *tmp = [NSTemporaryDirectory()
        stringByAppendingPathComponent:
            [NSString stringWithFormat:@"sdpack-%@.enc",
                NSUUID.UUID.UUIDString]];
    [NSFileManager.defaultManager createFileAtPath:tmp
                                         contents:nil attributes:nil];
    NSFileHandle *output = [NSFileHandle fileHandleForWritingAtPath:tmp];
    if (!output) {
        [input closeFile];
        return nil;
    }
    // Pull-based chunking with one-chunk lookahead for the
    // last-chunk AAD flag. Buffer holds at most two chunks.
    NSMutableData *buffer = [NSMutableData data];
    NSUInteger wholeOffset = 0;
    BOOL sourceDone = NO;
    BOOL tailFed = tail == nil;
    NSUInteger chunkIndex = 0;
    BOOL ok = YES;
    while (ok) {
        while (buffer.length <= chunkSize && !sourceDone) {
            NSData *piece = nil;
            if (whole) {
                NSUInteger n = MIN(chunkSize,
                                   whole.length - wholeOffset);
                piece = [whole subdataWithRange:
                    NSMakeRange(wholeOffset, n)];
                wholeOffset += n;
                if (wholeOffset >= whole.length) sourceDone = YES;
            } else {
                @try {
                    piece = [input readDataOfLength:chunkSize];
                } @catch (NSException *e) {
                    ok = NO;
                    break;
                }
                if (!piece.length) {
                    if (!tailFed) {
                        piece = tail;
                        tailFed = YES;
                    } else {
                        sourceDone = YES;
                    }
                }
            }
            if (piece.length) [buffer appendData:piece];
            else if (sourceDone) break;
        }
        if (!ok) break;
        BOOL last = sourceDone && buffer.length <= chunkSize;
        NSUInteger take = last ? buffer.length : chunkSize;
        NSData *plain = [buffer subdataWithRange:NSMakeRange(0, take)];
        [buffer replaceBytesInRange:NSMakeRange(0, take)
                          withBytes:NULL length:0];
        unsigned char flags = 0;
        NSData *payload = plain;
        if (plain.length) {
            uLongf bound = compressBound((uLong)plain.length);
            NSMutableData *compressed =
                [NSMutableData dataWithLength:bound];
            if (compress2(compressed.mutableBytes, &bound,
                          plain.bytes, (uLong)plain.length,
                          Z_BEST_COMPRESSION) == Z_OK &&
                bound < plain.length) {
                compressed.length = bound;
                payload = compressed;
                flags = 1;
            }
        }
        NSMutableData *nonce = baseNonce.mutableCopy;
        unsigned char *nb = nonce.mutableBytes;
        uint64_t counter = ((uint64_t)fileIndex << 32) | chunkIndex;
        for (int i = 0; i < 8; i++)
            nb[11 - i] ^= (unsigned char)(counter >> (8 * i));
        NSData *aad = HSJoinAAD(@[@"stardock-enc-v1", distId, rel,
            [NSString stringWithFormat:@"%lu", (unsigned long)fileIndex],
            [NSString stringWithFormat:@"%lu", (unsigned long)chunkIndex],
            [NSString stringWithFormat:@"%u", flags],
            last ? @"1" : @"0"]);
        NSData *sealed = HSGCMEncrypt(cek, nonce, payload, aad);
        if (!sealed) { ok = NO; break; }
        uint32_t ctLen = (uint32_t)sealed.length;
        unsigned char header[5] = {
            (unsigned char)(ctLen >> 24), (unsigned char)(ctLen >> 16),
            (unsigned char)(ctLen >> 8), (unsigned char)ctLen, flags};
        @try {
            [output writeData:[NSData dataWithBytes:header length:5]];
            [output writeData:sealed];
        } @catch (NSException *e) {
            ok = NO;
            break;
        }
        if (plainBytes) *plainBytes += plain.length;
        if (cipherBytes) *cipherBytes += 5 + sealed.length;
        chunkIndex++;
        if (last) break;
    }
    [input closeFile];
    [output closeFile];
    if (!ok) {
        [NSFileManager.defaultManager removeItemAtPath:tmp error:nil];
        return nil;
    }
    return tmp;
}

+ (BOOL)packWWWDirectory:(NSString *)www
                    base:(NSDictionary *)base
                 encrypt:(BOOL)encrypt
             packagePath:(NSString *)packagePath
                 keyPath:(NSString *)keyPath
                   error:(NSError **)errorOut {
    NSFileManager *fm = NSFileManager.defaultManager;
    NSMutableArray<NSString *> *files = [NSMutableArray array];
    NSDirectoryEnumerator *en = [fm enumeratorAtPath:www];
    NSString *rel;
    while ((rel = [en nextObject])) {
        NSDictionary *attrs = en.fileAttributes;
        if (![attrs[NSFileType] isEqualToString:NSFileTypeRegular])
            continue; // skips dirs and symlinks alike
        if ([rel isEqualToString:@"manifest.json"]) continue;
        [files addObject:rel];
        if (files.count > 10000) break;
    }
    [files sortUsingComparator:^NSComparisonResult(
        NSString *a, NSString *b) {
        return [a compare:b options:NSLiteralSearch];
    }];
    NSString *entry = [base[@"entry"] isKindOfClass:NSString.class]
        ? base[@"entry"] : nil;
    if (!entry.length || ![files containsObject:entry])
        entry = [files containsObject:@"index.html"]
            ? @"index.html" : files.firstObject;
    if (!files.count || files.count > 10000 ||
        (encrypt && !keyPath.length)) {
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"没有可打包的站点文件。", nil));
        return NO;
    }
    NSMutableDictionary *manifest =
        [self shareManifestWithBase:base entry:entry encrypt:encrypt];
    NSData *cek = nil, *secret = nil;
    NSString *distId = nil;
    NSData *baseNonce = nil;
    if (encrypt) {
        cek = HSRandomBytes(32);
        secret = HSRandomBytes(32);
        NSData *salt = HSRandomBytes(16);
        baseNonce = HSRandomBytes(12);
        NSData *wrapNonce = HSRandomBytes(12);
        distId = HSHexString(HSRandomBytes(16) ?: [NSData data]);
        if (!cek || !secret || !salt || !baseNonce || !wrapNonce ||
            distId.length != 32) {
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"生成加密钥匙失败，已取消打包。", nil));
            return NO;
        }
        NSMutableData *info = [NSMutableData dataWithData:
            [@"stardock-ak-v1" dataUsingEncoding:NSUTF8StringEncoding]];
        unsigned char zero = 0;
        [info appendBytes:&zero length:1];
        [info appendData:[@"key-file"
            dataUsingEncoding:NSUTF8StringEncoding]];
        NSData *ak = HSHKDF(secret, salt, info);
        NSData *wrapAAD = HSJoinAAD(@[@"stardock-wrap-v1", distId,
            [manifest[@"id"] isKindOfClass:NSString.class]
                ? manifest[@"id"] : @"",
            @"key-file", @""]);
        NSData *sealedCEK = HSGCMEncrypt(ak, wrapNonce, cek, wrapAAD);
        if (!sealedCEK) {
            if (errorOut) *errorOut = HSCryptoError(
                NSLocalizedString(@"生成加密钥匙失败，已取消打包。", nil));
            return NO;
        }
        NSMutableData *wrapped = wrapNonce.mutableCopy;
        [wrapped appendData:sealedCEK];
        NSMutableArray<NSString *> *watermarked = [NSMutableArray array];
        for (NSString *file in files) {
            NSString *lower = file.lowercaseString;
            if ([lower hasSuffix:@".html"] ||
                [lower hasSuffix:@".htm"])
                [watermarked addObject:file];
        }
        manifest[@"encryption"] = @{
            @"version": @1,
            @"algorithm": @"AES-256-GCM",
            @"kdf": @{@"name": @"HKDF-SHA256",
                      @"salt": [salt base64EncodedStringWithOptions:0]},
            @"wrappedKey": [wrapped base64EncodedStringWithOptions:0],
            @"baseNonce": [baseNonce base64EncodedStringWithOptions:0],
            @"chunkSize": @(256 * 1024),
            @"binding": @{@"type": @"key-file"},
            @"watermark": @{@"distributionId": distId,
                            @"locations": watermarked},
            @"encryptedFiles": files,
            @"plainFiles": @[],
        };
        NSDateFormatter *iso = [[NSDateFormatter alloc] init];
        iso.locale = [NSLocale localeWithLocaleIdentifier:@"en_US_POSIX"];
        iso.timeZone = [NSTimeZone timeZoneWithAbbreviation:@"UTC"];
        iso.dateFormat = @"yyyy-MM-dd'T'HH:mm:ss'Z'";
        manifest[@"provenance"] = @{
            @"distributionId": distId,
            @"sharedAt": [iso stringFromDate:NSDate.date],
        };
    }
    [fm removeItemAtPath:packagePath error:nil];
    hs_zip_writer *writer = hs_zip_create(packagePath.UTF8String);
    BOOL ok = writer != NULL;
    unsigned long long plainBytes = 0, cipherBytes = 0;
    for (NSUInteger i = 0; ok && i < files.count; i++) {
        NSString *file = files[i];
        NSString *path = [www stringByAppendingPathComponent:file];
        if (!encrypt) {
            ok = hs_zip_add_file(writer, file.UTF8String,
                                 path.UTF8String) == 0;
        } else {
            NSString *tmp = [self encryptFileAtPath:path rel:file
                fileIndex:i cek:cek baseNonce:baseNonce distId:distId
                plainBytes:&plainBytes cipherBytes:&cipherBytes];
            ok = tmp != nil &&
                hs_zip_add_file(writer, file.UTF8String,
                                tmp.UTF8String) == 0;
            if (tmp) [fm removeItemAtPath:tmp error:nil];
        }
    }
    if (ok && encrypt) {
        NSMutableDictionary *enc =
            [manifest[@"encryption"] mutableCopy];
        enc[@"plaintextBytes"] = @(plainBytes);
        enc[@"ciphertextBytes"] = @(cipherBytes);
        manifest[@"encryption"] = enc;
    }
    if (ok) {
        NSData *json = [NSJSONSerialization
            dataWithJSONObject:manifest options:0 error:nil];
        ok = json != nil &&
            hs_zip_add_data(writer, "manifest.json",
                            json.bytes, json.length) == 0;
    }
    if (writer) {
        if (ok) ok = hs_zip_finish(writer) == 0;
        else hs_zip_abort(writer);
    }
    if (ok && encrypt) {
        NSDateFormatter *iso = [[NSDateFormatter alloc] init];
        iso.locale = [NSLocale localeWithLocaleIdentifier:@"en_US_POSIX"];
        iso.timeZone = [NSTimeZone timeZoneWithAbbreviation:@"UTC"];
        iso.dateFormat = @"yyyy-MM-dd'T'HH:mm:ss'Z'";
        NSDictionary *key = @{
            @"format": @"stardock-key",
            @"version": @1,
            @"packageId": [manifest[@"id"] isKindOfClass:NSString.class]
                ? manifest[@"id"] : @"",
            @"distributionId": distId,
            @"licenseSecret":
                [secret base64EncodedStringWithOptions:0],
            @"binding": @{@"type": @"key-file"},
            @"createdAt": [iso stringFromDate:NSDate.date],
        };
        NSData *json = [NSJSONSerialization dataWithJSONObject:key
                                                       options:0
                                                         error:nil];
        ok = json != nil && [json writeToFile:keyPath atomically:YES];
    }
    if (!ok) {
        [fm removeItemAtPath:packagePath error:nil];
        if (encrypt) [fm removeItemAtPath:keyPath error:nil];
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"打包失败，原站点未受影响。", nil));
    }
    return ok;
}
@end
