// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Noncommercial license.
// See HSPackageCrypto.h. Honest boundary: HTML runs as plaintext in
// the WebView; encryption raises copying cost and enables tracing,
// it is not unbreakable. Only official curated packages encrypt;
// everyday packages stay plain and unrestricted.
#import "HSPackageCrypto.h"
#import <UIKit/UIKit.h>
#import <CommonCrypto/CommonCrypto.h>
#import <Security/Security.h>
#import <zlib.h>

static NSError *HSCryptoError(NSString *message) {
    return [NSError errorWithDomain:@"StarDockPackageCrypto" code:1
        userInfo:@{NSLocalizedDescriptionKey: message}];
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
// AES-256-GCM decrypt; ct includes trailing 16B tag.
// CommonCrypto exposes no public GCM API, so CTR+GHASH are built
// on single-block AES (ECB) -- hardware AES still does the work.
static BOOL HSAESBlock(NSData *key, const unsigned char in[16],
                       unsigned char out[16]) {
    size_t moved = 0;
    return CCCrypt(kCCEncrypt, kCCAlgorithmAES, kCCOptionECBMode,
                   key.bytes, key.length, NULL, in, 16, out, 16,
                   &moved) == kCCSuccess && moved == 16;
}
static void HSGHASHMul(unsigned char x[16], const unsigned char h[16]) {
    unsigned char z[16] = {0}, v[16];
    memcpy(v, h, 16);
    for (int i = 0; i < 16; i++) {
        for (int j = 7; j >= 0; j--) {
            if ((x[i] >> j) & 1)
                for (int k = 0; k < 16; k++) z[k] ^= v[k];
            unsigned char lsb = v[15] & 1;
            for (int k = 15; k > 0; k--)
                v[k] = (v[k] >> 1) | ((v[k-1] & 1) << 7);
            v[0] >>= 1;
            if (lsb) v[0] ^= 0xe1;
        }
    }
    memcpy(x, z, 16);
}
static void HSGHASHUpdate(unsigned char y[16], const unsigned char *data,
                          NSUInteger len, const unsigned char h[16]) {
    NSUInteger off = 0;
    while (off < len) {
        NSUInteger take = MIN((NSUInteger)16, len - off);
        for (NSUInteger i = 0; i < take; i++) y[i] ^= data[off + i];
        HSGHASHMul(y, h);
        off += take;
    }
}
static NSData *HSGCMDecrypt(NSData *key, NSData *nonce,
                            NSData *ctWithTag, NSData *aad) {
    if (key.length != 32 || nonce.length != 12 || ctWithTag.length < 16)
        return nil;
    NSUInteger ctLen = ctWithTag.length - 16;
    const unsigned char *ct = ctWithTag.bytes;
    unsigned char zero[16] = {0}, h[16], j0[16], s[16] = {0}, ej0[16];
    if (!HSAESBlock(key, zero, h)) return nil;
    memcpy(j0, nonce.bytes, 12);
    j0[12] = j0[13] = j0[14] = 0; j0[15] = 1;
    HSGHASHUpdate(s, aad.bytes, aad.length, h);
    HSGHASHUpdate(s, ct, ctLen, h);
    unsigned char lenBlock[16] = {0};
    uint64_t aadBits = (uint64_t)aad.length * 8;
    uint64_t ctBits = (uint64_t)ctLen * 8;
    for (int i = 0; i < 8; i++) {
        lenBlock[7 - i] = (unsigned char)(aadBits >> (8 * i));
        lenBlock[15 - i] = (unsigned char)(ctBits >> (8 * i));
    }
    HSGHASHUpdate(s, lenBlock, 16, h);
    if (!HSAESBlock(key, j0, ej0)) return nil;
    unsigned char diff = 0;
    for (int i = 0; i < 16; i++)
        diff |= (unsigned char)((s[i] ^ ej0[i]) ^ ct[ctLen + i]);
    if (diff) return nil;
    NSMutableData *out = [NSMutableData dataWithLength:ctLen];
    unsigned char *plain = out.mutableBytes;
    unsigned char counter[16], stream[16];
    memcpy(counter, j0, 16);
    for (NSUInteger off = 0; off < ctLen; off += 16) {
        uint32_t c = ((uint32_t)counter[12] << 24) |
            ((uint32_t)counter[13] << 16) | ((uint32_t)counter[14] << 8) |
            counter[15];
        c++;
        counter[12] = c >> 24; counter[13] = c >> 16;
        counter[14] = c >> 8; counter[15] = c;
        if (!HSAESBlock(key, counter, stream)) return nil;
        NSUInteger take = MIN((NSUInteger)16, ctLen - off);
        for (NSUInteger i = 0; i < take; i++)
            plain[off + i] = ct[off + i] ^ stream[i];
    }
    return out;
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
    NSString *distId = enc[@"watermark"][@"distributionId"];
    NSString *provId = raw[@"provenance"][@"distributionId"];
    NSArray *files = [enc[@"encryptedFiles"] isKindOfClass:NSArray.class]
        ? enc[@"encryptedFiles"] : nil;
    NSData *salt = HSB64(enc[@"kdf"][@"salt"]);
    NSData *wrapped = HSB64(enc[@"wrappedKey"]);
    NSData *baseNonce = HSB64(enc[@"baseNonce"]);
    NSUInteger chunkSize = [enc[@"chunkSize"] unsignedIntegerValue];
    NSString *bindingType = enc[@"binding"][@"type"] ?: @"key-file";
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
        if (errorOut) *errorOut = HSCryptoError(
            NSLocalizedString(@"这是官方精选加密包，需要先导入作者单独交付的 .key 授权文件，再导入这个包。复制到其他设备无授权无法打开。", nil));
        return NO;
    }
    NSMutableData *info = [NSMutableData dataWithData:
        [@"stardock-ak-v1" dataUsingEncoding:NSUTF8StringEncoding]];
    unsigned char zero = 0;
    [info appendBytes:&zero length:1];
    [info appendData:[bindingType dataUsingEncoding:NSUTF8StringEncoding]];
    NSString *fingerprintHash = enc[@"binding"][@"fingerprintHash"] ?: @"";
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
        if (errorOut) *errorOut = HSCryptoError(
            [bindingType isEqualToString:@"device"]
            ? NSLocalizedString(@"此授权是发给另一台设备的，在这台设备上无法打开。请联系作者按本机指纹重新签发。", nil)
            : NSLocalizedString(@"授权钥匙与这个包不匹配，已取消导入。", nil));
        return NO;
    }
    NSFileManager *fm = NSFileManager.defaultManager;
    NSArray<NSString *> *sorted = [files sortedArrayUsingSelector:
        @selector(compare:)];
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
@end
