// 星坞 StarDock v3.8 — HTML runner shell
// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// v3.8 快捷导入 + 多种连接方式：stardock:// 深链（import?url= /
// import?text= / import?html=，可带 name= 预选新建配置；join?host=&
// port=&code= 联机邀请）一键进导入/加入确认页，绝不静默安装——
// .stardock 包的权限确认弹窗照常在导入管线内弹出；文档类型关联
// .stardock/.html/.zip/.htmlshell/文件夹「用星坞打开」走同一确认页。
// LAN 界面新增连接方式选择（自动发现/扫码/手动 IP+配对码/热点
// 直连引导/USB 传文件兜底），记住上次方式、失败推荐下一种；房主
// 显示 IP:端口 + 联机二维码。实现见 HSLAN.h/.m 与 handleDeepLinkURL。
// v3.7 DevPush 电脑推送接收（试验性）：前台 Bonjour
// _stardock-dev._tcp 广播 + TCP 监听，dev-push 头弹窗确认
// （名称/来源/大小/manifest 权限）后才收文件体，SHA-256 校验后
// 导入 .stardock/ZIP 并立即打开，同 projectId 覆盖保数据；
// 已授权 sender+project 的 hot 热同步自动接收刷新；扫码
// stardock://import?url= 确认后下载导入。实现见 HSDevPush.h/.m。
// v3.7 .stardock 包格式：ZIP + 根目录 manifest.json（formatVersion=1，
// name/version/author/description/icon/entry/permissions/lan/
// minAppVersion/themeColor）；导入前弹窗确认（图标/名称/版本/作者/
// 权限清单/联机标记），未声明权限默认拒绝并在运行时拦截（定位/
// 相机麦克风/剪贴板桥/LAN 建房加入/下载/网络导航）；无 manifest 的
// 普通 ZIP 照常导入不弹窗。配置/主页列表显示包图标与联机徽标。
// v3.6.1 GitHub 链接 + 更新自检：设置「关于」区仓库/Release/Issue/
// 安装源（复制）/安装页链接（系统浏览器打开）+「检查更新」；启动后
// 延迟静默查 GitHub 最新 Release，优先按 StarDock-X.Y.Z-unsigned.ipa
// 资产名里的 iOS 版本比较（防电脑版发版误报），取不到退回 tag 比较；
// 有新版弹窗（去下载/稍后/不再提醒此版本，忽略 tag 持久化）。
// v3.6 试验性局域网组网联机：Bonjour _stardock._tcp 发现 + TCP
// newline-JSON 协议 v1（与 Android 互通），4 位配对码建房/加入、
// 主机中继广播、window.StarDockLAN JS 桥 + stardock-lan 事件、
// 设置入口与联机状态胶囊。实现见 HSLAN.h/.m；仅局域网。
// v3.5 屏幕适配：安全区/沉浸全屏/全屏+状态栏三模式（旧状态栏+全屏铺满
// 双开关自动迁移）、四边边距/顶部底部避让/悬浮坞距边缘/大屏最大宽度
// 微调（滑杆+数值+实时预览+恢复默认）、全局或按配置独立保存、灵动岛/
// 刘海/Home 指示条避让、横竖屏与 iPad 尺寸类布局、viewport-fit=cover 与
// --stardock-* CSS 变量/事件把模式与四边 inset 传给网页。
// v3.4.1 小版：主界面挂起预览区可展开/收起（状态持久化，默认展开）
// v3.4 性能+兼容+交互精修：玻璃按设备/发热/低电量/降低透明度自动分档
// （设置可手动覆盖）、阴影路径与图层瘦身、符号/颜色缓存、共享
// WKProcessPool、冷启动延后非必需初始化、ZIP 中央目录流式解析；
// 挂起页面快照预览（主界面玻璃卡片列表，可恢复/关闭，快照仅本地
// 压缩存储，关闭/直接退出/恢复后清理）；悬浮坞手势阈值与触感、
// 页面/导入/配置切换转场（transform/opacity，尊重降低动态效果）；
// 修复 watchPosition 恒返回 0 与 clipboard writeText 无回执。
// 铁律不变：按键接线、导入选择器、冷启动主界面、挂起/直接退出、
// 数据不丢失、多开隔离、中文默认双语、Bundle ID 不变。
// v3.3 精致化升级：设计系统落地（深蓝/雾蓝白渐变、奶油黄 #FFE9A8、
// 薄荷 #7FE7C4、卡片24/按键18/胶囊全圆、8pt 网格）+ 液态玻璃攻坚
// （渐变高光描边、镜面光泽、内阴影、色彩透出、弹性形变、受压反馈，
// iOS 15 公开 API 实现，无私有滤镜）。功能逻辑（按键接线/导入选择器/
// 多开存储/flush 恢复/语言策略）与 v3.2.3 完全一致，未改动。
// WKWebView shell that runs your own HTML on iOS.
// (Internal executable/bundle name stays HTMLShell; Bundle ID unchanged for in-place upgrade.)
// v3.2 fixes: explicit Back + Exit-to-Home keys in the StarDock
// (7 keys; Back = web history, Home = guide/profile home, never kills
// the process or clears data), and data-loss hardening: page data is
// flushed (save hook + localStorage write/read-back verify + form
// snapshot + cookie-store touch) before exit / profile switch /
// backgrounding, interactionState is persisted to disk, and relaunch
// restores the last profile and last page.
// v3.1 fixes: permissive document picker (UTTypeData + asCopy), dock
// capsule tap no longer cancels button touches, faded handle expands
// on first tap, paste-HTML import, in-app operation log (Settings).
//
// 空壳默认是空的，不用预先打包。App 内导入 HTML / ZIP / 文件夹 / 链接 /
// 剪贴板，整站全解析（app://p-<profile>/ 独立 origin，相对路径、fetch、
// Range 视频、localStorage 全可用）；App 内多开多配置，每配置独立目录 +
// 独立 WKWebsiteDataStore（iOS 17+）单独存储，互不串数据。
//
// v3 重点（用户反馈「页面设计布局按键显示与隐藏」最不完善）：
//   * 星坞按键系统：48pt 星标把手停靠侧边，展开七键胶囊
//     （返回/前进/刷新停止/主页/导入/多开角标/设置），自动隐藏状态机、
//     边缘唤出、拖动换边、常显/自动隐藏/完全隐藏三模式、
//     大小/透明度/位置可调持久化、横屏避灵动岛、全屏视频自动隐藏。
//   * 引导/配置列表/导入 Sheet/设置页深色品牌重做；状态栏默认显示。
//   * 审计必修：JS 弹窗队列不挂死、分享打开先确认+上一版回滚、
//     脚本桥校验来源、WKDownload 下载、权限声明+delegate、
//     WebContent 进程终止自动重载。
//   * 保留 v2 做对的：staging 原子替换回滚、解压安全、独立 dataStore
//     隔离、Range 流式、入口自动定位、中文具体反馈文案。
//
// 开源借鉴（只借思路/许可证兼容零件，出处见 README 与
// THIRD_PARTY_NOTICES.md）：WebSpace (MIT) 的容器生命周期经验、
// flutter_inappwebview fork (Apache-2.0) 的 dataStore 工程细节等。
//
// Localization (v3.2.1: Chinese is the default language): every
// user-facing string goes through NSLocalizedString with the Simplified
// Chinese source text as the key; zh-Hans.lproj and en.lproj
// Localizable.strings carry both languages. Language policy follows the
// system primary language: en* -> English, everything else (zh*, ja,
// fr, ...) -> Simplified Chinese. CFBundleDevelopmentRegion=zh-Hans
// makes Chinese the bundle fallback, and HSAppLanguage() below enforces
// the same rule in code so a non-zh/en primary language never falls
// through to a secondary English preference. Existing profile names are
// stored data and are never renamed; only newly created default names
// follow the current language.

#import <UIKit/UIKit.h>
#import <WebKit/WebKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
#import <AVFoundation/AVFoundation.h>
#import <CoreLocation/CoreLocation.h>
#import <UserNotifications/UserNotifications.h>
#import <CoreBluetooth/CoreBluetooth.h>
#import <BackgroundTasks/BackgroundTasks.h>
#import <CoreNFC/CoreNFC.h>
#import <Intents/Intents.h>
#import <PhotosUI/PhotosUI.h>
#import <Security/Security.h>
#import <CommonCrypto/CommonDigest.h>
#import <objc/runtime.h>
#import <objc/message.h>
#import <signal.h>
#import <math.h>
#import <execinfo.h>
#import <fcntl.h>
#import <sys/stat.h>
#import <limits.h>
#import <unistd.h>
#import <string.h>
#import <sys/utsname.h>
#import <stdlib.h>
#import "unzip_min.h"
#import "HSLAN.h"
#import "HSDevPush.h"
#import "HSSkillCenter.h"
#import "HSPackageCrypto.h"
#import "HSDevConvenienceCore.h"
#import "zip_min.h"
#import "HSPerformanceCore.h"
#import "HSPermissionCore.h"
#import <ImageIO/ImageIO.h>
#import <CoreImage/CoreImage.h>

#pragma mark - Untrusted input helpers (crash audit 2026-12-25)

// Every value arriving from a web page, the LAN, an imported package
// or a persisted file is untrusted: containers were checked, fields
// often were not, and NSDictionary/NSArray raise on boolValue /
// integerValue / isEqualToString:. Route field access through these.
static NSString *HSTruncateComposed(NSString *text, NSUInteger maxLength) {
    if (![text isKindOfClass:NSString.class]) return @"";
    if (text.length <= maxLength) return text;
    NSUInteger end = 0;
    while (end < text.length) {
        NSRange range = [text rangeOfComposedCharacterSequenceAtIndex:end];
        if (NSMaxRange(range) > maxLength) break;
        end = NSMaxRange(range);
    }
    return [text substringToIndex:end];
}
static NSString *HSStringValue(id value, NSUInteger maxLength) {
    if (![value isKindOfClass:NSString.class]) return nil;
    return HSTruncateComposed((NSString *)value, maxLength);
}
static BOOL HSBoolValue(id value, BOOL fallback) {
    return [value isKindOfClass:NSNumber.class]
        ? [value boolValue] : fallback;
}
static double HSDoubleValue(id value, double fallback) {
    if (![value isKindOfClass:NSNumber.class]) return fallback;
    double v = [value doubleValue];
    return isfinite(v) ? v : fallback;
}
static NSInteger HSIntegerValue(id value, NSInteger fallback) {
    return [value isKindOfClass:NSNumber.class]
        ? [value integerValue] : fallback;
}
// Display strings from packages/peers: strip controls and bidi
// overrides so a confirm dialog cannot be visually spoofed.
static NSString *HSSanitizedDisplayString(id value, NSUInteger maxLength) {
    NSString *text = HSStringValue(value, maxLength * 2);
    if (!text) return @"";
    NSMutableString *out = [NSMutableString string];
    NSUInteger i = 0;
    while (i < text.length) {
        NSRange range = [text rangeOfComposedCharacterSequenceAtIndex:i];
        unichar c = [text characterAtIndex:i];
        i = NSMaxRange(range);
        if (c < 0x20 || c == 0x7f ||
            (c >= 0x202A && c <= 0x202E) ||
            (c >= 0x2066 && c <= 0x2069) || c == 0xFEFF)
            continue;
        if (out.length + range.length > maxLength) break;
        [out appendString:[text substringWithRange:range]];
    }
    return [out stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceAndNewlineCharacterSet];
}
// Linear bracket-depth pre-scan so deeply nested JSON is rejected
// before NSJSONSerialization recurses on it.
static BOOL HSJSONDepthOK(NSData *data, NSUInteger maxDepth) {
    const uint8_t *bytes = data.bytes;
    NSUInteger depth = 0;
    BOOL inString = NO, escaped = NO;
    for (NSUInteger i = 0; i < data.length; i++) {
        uint8_t c = bytes[i];
        if (inString) {
            if (escaped) escaped = NO;
            else if (c == 0x5C) escaped = YES;
            else if (c == '"') inString = NO;
            continue;
        }
        if (c == '"') inString = YES;
        else if (c == '{' || c == '[') {
            if (++depth > maxDepth) return NO;
        } else if (c == '}' || c == ']') {
            if (depth > 0) depth--;
        }
    }
    return YES;
}
static id HSParseJSONData(NSData *data) {
    if (!data.length || !HSJSONDepthOK(data, 100)) return nil;
    return [NSJSONSerialization JSONObjectWithData:data options:0 error:nil];
}
// Read a file only when its on-disk size is within the cap (stat
// first, never "read 2GiB then check"). nil when missing/oversize;
// *oversizeOut distinguishes the two when non-NULL.
static NSData *HSLimitedFileData(NSString *path,
                                 unsigned long long maxBytes,
                                 BOOL *oversizeOut) {
    if (oversizeOut) *oversizeOut = NO;
    if (!path.length) return nil;
    NSDictionary *attrs = [NSFileManager.defaultManager
        attributesOfItemAtPath:path error:nil];
    if (!attrs) return nil;
    unsigned long long size = [attrs[NSFileSize] unsignedLongLongValue];
    if (size > maxBytes) {
        if (oversizeOut) *oversizeOut = YES;
        return nil;
    }
    NSFileHandle *handle = [NSFileHandle fileHandleForReadingAtPath:path];
    if (!handle) return nil;
    NSData *data = [handle readDataOfLength:(NSUInteger)maxBytes + 1];
    [handle closeFile];
    if (data.length > maxBytes) { // grew between stat and read
        if (oversizeOut) *oversizeOut = YES;
        return nil;
    }
    return data;
}
// Decode an image with a pixel cap via ImageIO thumbnails: a small
// file with huge pixel dimensions must not OOM on decode.
static UIImage *HSSafeImageAtPath(NSString *path, CGFloat maxPixel) {
    if (!path.length) return nil;
    NSDictionary *attrs = [NSFileManager.defaultManager
        attributesOfItemAtPath:path error:nil];
    unsigned long long size = [attrs[NSFileSize] unsignedLongLongValue];
    if (size == 0 || size > 32ULL * 1024 * 1024) return nil;
    NSURL *url = [NSURL fileURLWithPath:path];
    CGImageSourceRef source =
        CGImageSourceCreateWithURL((__bridge CFURLRef)url, NULL);
    if (!source) return nil;
    NSDictionary *options = @{
        (NSString *)kCGImageSourceCreateThumbnailFromImageAlways: @YES,
        (NSString *)kCGImageSourceThumbnailMaxPixelSize: @(maxPixel),
        (NSString *)kCGImageSourceCreateThumbnailWithTransform: @YES,
    };
    CGImageRef image = CGImageSourceCreateThumbnailAtIndex(
        source, 0, (__bridge CFDictionaryRef)options);
    CFRelease(source);
    if (!image) return nil;
    UIImage *result = [UIImage imageWithCGImage:image];
    CGImageRelease(image);
    return result;
}

#pragma mark - Language policy (Chinese default, v3.2.1)

// The app follows the system primary language, with Simplified Chinese
// as the default: English only when the primary preferred language is
// en*; Chinese for zh* and for every other language (ja, fr, ...).
// This is enforced in code instead of relying on
// NSBundle.preferredLocalizations alone: with e.g. Japanese primary and
// English secondary, preferredLocalizations would pick en.lproj, but
// the required fallback is Chinese. CFBundleDevelopmentRegion=zh-Hans
// covers the system-resolved resources (InfoPlist.strings) the same way.
static NSString *HSAppLanguage(void) {
    static NSString *language;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        NSString *primary =
            [NSLocale preferredLanguages].firstObject ?: @"";
        language = [primary.lowercaseString hasPrefix:@"en"]
            ? @"en" : @"zh-Hans";
    });
    return language;
}

// format_arg: the returned string is a format string derived from the
// (literal) key, so -Wformat-security stays silent like the system macro.
static NSString *HSLocalizedString(NSString *key)
    __attribute__((format_arg(1)));
static NSString *HSLocalizedString(NSString *key) {
    static NSBundle *bundle;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        NSString *path = [NSBundle.mainBundle
            pathForResource:HSAppLanguage() ofType:@"lproj"];
        bundle = path ? [NSBundle bundleWithPath:path] : nil;
    });
    // Missing entry -> the key itself, which is the Chinese source text.
    return bundle ? [bundle localizedStringForKey:key value:key table:nil]
                  : key;
}

// Route every existing NSLocalizedString call site through the policy
// above; call sites and .strings tables are unchanged.
#undef NSLocalizedString
#define NSLocalizedString(key, comment) HSLocalizedString(key)

// iOS 17+ per-profile data stores (declared here; SDK may be older).
@interface WKWebsiteDataStore (HTMLShellProfileStores)
+ (instancetype)dataStoreForIdentifier:(NSUUID *)identifier;
+ (void)removeDataStoreForIdentifier:(NSUUID *)identifier
                   completionHandler:(void (^)(void))completionHandler;
+ (void)fetchAllDataStoreIdentifiersWithCompletionHandler:
    (void (^)(NSArray<NSUUID *> *))completionHandler;
@end

// Geolocation permission delegate: public on newer iOS, SPI before that.
// Both selectors are implemented; whichever WebKit calls gets an answer.
@interface NSObject (HTMLShellGeolocationDecl)
- (void)webView:(WKWebView *)webView
    requestGeolocationPermissionForOrigin:(WKSecurityOrigin *)origin
                        initiatedByFrame:(WKFrameInfo *)frame
                         decisionHandler:(void (^)(WKPermissionDecision))decisionHandler;
@end

#pragma mark - Theme tokens (UI 设计规格 §1.2)

static UIColor *HSColor(NSString *hex) {
    // Page theme colours reach here: nil/non-string must not become
    // a dictionary key, and the cache is bounded (theme floods).
    if (![hex isKindOfClass:NSString.class] || hex.length != 6 ||
        [hex rangeOfCharacterFromSet:
            [[NSCharacterSet characterSetWithCharactersInString:
                @"0123456789abcdefABCDEF"] invertedSet]].location
            != NSNotFound)
        return UIColor.blackColor;
    // v3.4: token colours are requested on every glass refresh/layout;
    // cache parsed colours instead of re-scanning hex each time.
    static NSMutableDictionary<NSString *, UIColor *> *cache;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ cache = [NSMutableDictionary dictionary]; });
    @synchronized (cache) {
        UIColor *hit = cache[hex];
        if (hit) return hit;
        if (cache.count > 256) [cache removeAllObjects];
    }
    unsigned v = 0;
    [[NSScanner scannerWithString:[hex stringByReplacingOccurrencesOfString:@"#"
                                                                 withString:@""]]
        scanHexInt:&v];
    UIColor *color = [UIColor colorWithRed:((v >> 16) & 0xFF) / 255.0
                                     green:((v >> 8) & 0xFF) / 255.0
                                      blue:(v & 0xFF) / 255.0 alpha:1.0];
    @synchronized (cache) { cache[hex] = color; }
    return color;
}
// v3.1 Liquid Glass: semantic dynamic colors (iOS 13+ dynamic provider,
// safe on the iOS 15 floor). Materials below adapt via traitCollection;
// text/accent tokens adapt with them so contrast holds in both modes.
static UIColor *HSDynamic(UIColor *light, UIColor *dark) {
    return [UIColor colorWithDynamicProvider:^UIColor *(UITraitCollection *trait) {
        return trait.userInterfaceStyle == UIUserInterfaceStyleDark ? dark : light;
    }];
}
// v3.3 design system: deep-navy gradient #0A0F24 -> #16204A (dark),
// mist blue-white #F4F7FF -> #E8EEFC (light). HSBgBase is the gradient
// start, HSBgElevated the end; HSGradientBackgroundView renders both.
static UIColor *HSBgBase(void) {
    return HSDynamic(HSColor(@"F4F7FF"), HSColor(@"0A0F24"));
}
static UIColor *HSBgElevated(void) {
    return HSDynamic(HSColor(@"E8EEFC"), HSColor(@"16204A"));
}
static UIColor *HSCard(void) {
    return HSDynamic([UIColor colorWithWhite:1 alpha:0.50],
                     [UIColor colorWithWhite:1 alpha:0.07]);
}
static UIColor *HSCardStrong(void) {
    return HSDynamic([UIColor colorWithWhite:1 alpha:0.65],
                     [UIColor colorWithWhite:1 alpha:0.14]);
}
static UIColor *HSHairline(void) {
    return HSDynamic([UIColor colorWithWhite:0 alpha:0.10],
                     [UIColor colorWithWhite:1 alpha:0.14]);
}
static UIColor *HSTextPrimary(void) { // spec §1.1
    return HSDynamic(HSColor(@"1B2447"), HSColor(@"F5F7FF"));
}
static UIColor *HSTextSecondary(void) {
    // Light mode MUST be solid #5A6585 (5.39:1 AA); the .62-alpha
    // version only reaches 4.32:1 (spec §7).
    return HSDynamic(HSColor(@"5A6585"),
                     [HSColor(@"F5F7FF") colorWithAlphaComponent:0.62]);
}
static UIColor *HSTextTertiary(void) {
    return HSDynamic([HSColor(@"1B2447") colorWithAlphaComponent:0.40],
                     [HSColor(@"F5F7FF") colorWithAlphaComponent:0.40]);
}
static UIColor *HSCream(void)       { return HSColor(@"FFE9A8"); } // v3.3 primary accent
static UIColor *HSCreamDeep(void)   { return HSColor(@"FFD873"); } // spec accentCreamDeep
static UIColor *HSCreamInk(void)    { return HSColor(@"4A3503"); }
static UIColor *HSAccentText(void) { // cream, darkened for light-mode text
    return HSDynamic(HSColor(@"8A6D00"), HSColor(@"FFE9A8"));
}
static UIColor *HSMint(void) {
    return HSDynamic(HSColor(@"0B7A5C"), HSColor(@"7FE7C4")); // v3.3 secondary accent
}
static UIColor *HSMintDeep(void) {
    return HSDynamic(HSColor(@"0E8A68"), HSColor(@"4FD8AE"));
}
static UIColor *HSDanger(void) {
    return HSDynamic(HSColor(@"D92D20"), HSColor(@"FF6B6B"));
}
static UIColor *HSGlassBorder(void) { // bright top-edge / hairline rim
    return HSDynamic([UIColor colorWithWhite:1 alpha:0.65],
                     [UIColor colorWithWhite:1 alpha:0.28]);
}

static NSString *DocumentsDirectory(void) {
    return NSSearchPathForDirectoriesInDomains(NSDocumentDirectory,
                                               NSUserDomainMask, YES).firstObject;
}
static NSError *ShellError(NSString *message) {
    return [NSError errorWithDomain:@"HTMLShell" code:1
                           userInfo:@{NSLocalizedDescriptionKey: message ?: NSLocalizedString(@"未知错误", nil)}];
}
static NSString *HSByteString(unsigned long long bytes) {
    return [NSByteCountFormatter stringFromByteCount:(long long)bytes
                                          countStyle:NSByteCountFormatterCountStyleFile];
}
static NSString *HSRelativeTime(NSTimeInterval t) {
    if (t <= 0) return @"";
    NSTimeInterval diff = NSDate.date.timeIntervalSince1970 - t;
    if (diff < 60) return NSLocalizedString(@"刚刚", nil);
    if (diff < 3600) return [NSString stringWithFormat:NSLocalizedString(@"%ld分钟前", nil), (long)(diff / 60)];
    if (diff < 86400) return [NSString stringWithFormat:NSLocalizedString(@"%ld小时前", nil), (long)(diff / 3600)];
    if (diff < 86400 * 30) return [NSString stringWithFormat:NSLocalizedString(@"%ld天前", nil), (long)(diff / 86400)];
    NSDateFormatter *f = [[NSDateFormatter alloc] init];
    f.dateFormat = @"yyyy-MM-dd";
    return [f stringFromDate:[NSDate dateWithTimeIntervalSince1970:t]];
}
// Recent operation log (in-memory ring, shown in Settings > 操作日志).
// Every HSLog line lands here too, so button taps / picker / import
// outcomes are visible in-app and one-tap copyable for feedback.
static NSMutableArray<NSString *> *HSRecentLogLines(void) {
    static NSMutableArray<NSString *> *lines;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ lines = [NSMutableArray array]; });
    return lines;
}
static NSString *HSCrashLogPath(void) {
    return [DocumentsDirectory()
        stringByAppendingPathComponent:@"HTMLShell-crash.log"];
}
static NSString *HSPreviousCrashText(void) {
    // v3.4: read only the tail (was whole-file on the launch path;
    // the log had no rotation cap).
    NSFileHandle *h = [NSFileHandle fileHandleForReadingAtPath:HSCrashLogPath()];
    if (!h) return nil;
    unsigned long long size = [h seekToEndOfFile];
    unsigned long long tail = MIN(size, 16384ULL);
    [h seekToFileOffset:size - tail];
    NSData *data = [h readDataOfLength:(NSUInteger)tail];
    [h closeFile];
    if (!data.length) return nil;
    NSString *text = [[NSString alloc] initWithData:data
                                           encoding:NSUTF8StringEncoding];
    if (!text) { // tail may split a UTF-8 sequence; drop first line
        text = [[NSString alloc] initWithData:data
                                     encoding:NSISOLatin1StringEncoding];
        NSRange nl = [text rangeOfString:@"\n"];
        if (nl.location != NSNotFound)
            text = [text substringFromIndex:nl.location + 1];
    }
    return text.length ? text : nil;
}
static NSString *HSRecentLogText(void) {
    NSMutableArray<NSString *> *lines = HSRecentLogLines();
    NSString *recent = nil;
    @synchronized (lines) {
        if (lines.count) recent = [lines componentsJoinedByString:@"\n"];
    }
    if (recent) {
        // v3.2: a previous crash/exception record always shows on top
        // of the log page after relaunch, not buried under new lines.
        NSString *crash = HSPreviousCrashText();
        if (crash.length) {
            return [NSString stringWithFormat:
                NSLocalizedString(@"【上次崩溃/异常记录】\n%@\n【本次操作日志】\n%@", nil),
                crash, recent];
        }
        return recent;
    }
    NSString *path = [DocumentsDirectory()
        stringByAppendingPathComponent:@"HTMLShell-diagnostics.log"];
    // Tail only: the log file is externally writable (file sharing)
    // and must not be read whole into memory.
    NSString *file = nil;
    {
        NSFileHandle *h = [NSFileHandle fileHandleForReadingAtPath:path];
        if (h) {
            unsigned long long size = [h seekToEndOfFile];
            unsigned long long tail = MIN(size, 65536ULL);
            [h seekToFileOffset:size - tail];
            NSData *data = [h readDataOfLength:(NSUInteger)tail];
            [h closeFile];
            file = [[NSString alloc] initWithData:data
                                         encoding:NSUTF8StringEncoding]
                ?: [[NSString alloc] initWithData:data
                                         encoding:NSISOLatin1StringEncoding];
        }
    }
    if (file.length) {
        NSArray<NSString *> *all = [file componentsSeparatedByString:@"\n"];
        NSUInteger from = all.count > 200 ? all.count - 200 : 0;
        return [[all subarrayWithRange:NSMakeRange(from, all.count - from)]
            componentsJoinedByString:@"\n"];
    }
    return NSLocalizedString(@"（暂无操作日志。点星坞按键、打开导入、选择文件后，这里会记录每一步。）", nil);
}
static void HSLog(NSString *format, ...) NS_FORMAT_FUNCTION(1, 2);
static void HSLog(NSString *format, ...) {
    va_list ap; va_start(ap, format);
    NSString *msg = [[NSString alloc] initWithFormat:format arguments:ap];
    va_end(ap);
    NSLog(@"[HTMLShell] %@", msg);
    {
        static NSDateFormatter *f;
        static dispatch_once_t once;
        dispatch_once(&once, ^{
            f = [[NSDateFormatter alloc] init];
            f.dateFormat = @"MM-dd HH:mm:ss";
        });
        NSString *line = [NSString stringWithFormat:@"%@ %@",
                          [f stringFromDate:NSDate.date], msg];
        NSMutableArray<NSString *> *lines = HSRecentLogLines();
        @synchronized (lines) {
            [lines addObject:line];
            while (lines.count > 300) [lines removeObjectAtIndex:0];
        }
    }
    static dispatch_queue_t q;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ q = dispatch_queue_create("shell.log", DISPATCH_QUEUE_SERIAL); });
    dispatch_async(q, ^{
        NSString *path = [DocumentsDirectory()
            stringByAppendingPathComponent:@"HTMLShell-diagnostics.log"];
        NSFileManager *fm = NSFileManager.defaultManager;
        NSDictionary *attrs = [fm attributesOfItemAtPath:path error:nil];
        if ([attrs[NSFileSize] unsignedLongLongValue] > 512 * 1024) {
            [fm removeItemAtPath:path error:nil];
        }
        static NSDateFormatter *f;
        static dispatch_once_t once;
        dispatch_once(&once, ^{
            f = [[NSDateFormatter alloc] init];
            f.dateFormat = @"yyyy-MM-dd HH:mm:ss";
        });
        NSString *line = [NSString stringWithFormat:@"%@ %@\n",
                          [f stringFromDate:NSDate.date], msg];
        NSFileHandle *h = [NSFileHandle fileHandleForWritingAtPath:path];
        if (!h) {
            [line writeToFile:path atomically:YES encoding:NSUTF8StringEncoding error:nil];
            return;
        }
        [h seekToEndOfFile];
        [h writeData:[line dataUsingEncoding:NSUTF8StringEncoding]];
        [h closeFile];
    });
}

// ------------------------------------------------ developer convenience
// Clipboard one-tap hint, recent imports, and the standardised
// dev-log / handoff report (handoff v1, same format as Android
// DevConvenience) so any agent/tool can parse the block and
// continue. Nothing here imports or grants a permission: hints
// only open the normal confirmed import flow.

static NSString * const kHSRecentImports = @"shell.recentImports";
static NSString * const kHSClipPromptedChangeCount =
    @"shell.clipHintPromptedChangeCount";

static NSString *HSDevSanitizeSource(NSString *source) {
    NSString *token = [[source componentsSeparatedByCharactersInSet:
        NSCharacterSet.whitespaceAndNewlineCharacterSet]
        firstObject].lowercaseString ?: @"";
    NSMutableString *clean = [NSMutableString string];
    for (NSUInteger i = 0; i < token.length && clean.length < 24; i++) {
        unichar c = [token characterAtIndex:i];
        if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
            || c == '_' || c == '-') {
            [clean appendFormat:@"%C", c];
        }
    }
    return clean;
}

static NSString *HSDevSourceLabel(NSString *source) {
    NSString *s = HSDevSanitizeSource(source);
    if ([s isEqualToString:@"clipboard"])
        return NSLocalizedString(@"剪贴板", nil);
    if ([s isEqualToString:@"paste"])
        return NSLocalizedString(@"粘贴", nil);
    if ([s isEqualToString:@"url"] || [s isEqualToString:@"deeplink-url"])
        return NSLocalizedString(@"链接", nil);
    if ([s isEqualToString:@"folder"])
        return NSLocalizedString(@"文件夹", nil);
    if ([s isEqualToString:@"file"] || [s isEqualToString:@"single"]
        || [s isEqualToString:@"external"])
        return NSLocalizedString(@"文件", nil);
    return NSLocalizedString(@"导入", nil);
}

/** Stored recent imports, newest first: {id,name,source,at}. */
static NSArray<NSDictionary *> *HSRecentImports(void) {
    id raw = [NSUserDefaults.standardUserDefaults
        arrayForKey:kHSRecentImports];
    if (![raw isKindOfClass:NSArray.class]) return @[];
    NSMutableArray *out = [NSMutableArray array];
    for (id item in raw) {
        if (![item isKindOfClass:NSDictionary.class]) continue;
        if (![item[@"id"] isKindOfClass:NSString.class]
            || ![item[@"id"] length]) continue;
        [out addObject:item];
        if (out.count >= HS_RECENT_MAX) break;
    }
    return out;
}

static void HSRecordRecentImport(NSString *profileID, NSString *name,
                                 NSString *source) {
    if (!profileID.length) return;
    @try {
        NSArray<NSDictionary *> *existing = HSRecentImports();
        const char **cids = malloc(sizeof(char *) *
                                   MAX(existing.count, 1));
        for (NSUInteger i = 0; i < existing.count; i++)
            cids[i] = [existing[i][@"id"] UTF8String] ?: "";
        int order[HS_RECENT_MAX];
        int count = hs_recent_push_order(
            cids, (int)existing.count, profileID.UTF8String,
            order, HS_RECENT_MAX);
        free(cids);
        NSDictionary *fresh = @{
            @"id": profileID,
            @"name": name.length > 60
                ? [name substringToIndex:60] : (name ?: @""),
            @"source": HSDevSanitizeSource(source),
            @"at": @(NSDate.date.timeIntervalSince1970),
        };
        NSMutableArray *out = [NSMutableArray array];
        for (int i = 0; i < count; i++) {
            [out addObject:order[i] < 0 ? fresh
                                        : existing[order[i]]];
        }
        [NSUserDefaults.standardUserDefaults setObject:out
                                                forKey:kHSRecentImports];
    } @catch (NSException *ignored) {
        // Convenience only: never fail an import over this.
    }
}

static NSString *HSHTMLEscape(NSString *s) {
    NSString *out = s ?: @"";
    out = [out stringByReplacingOccurrencesOfString:@"&"
                                         withString:@"&amp;"];
    out = [out stringByReplacingOccurrencesOfString:@"<"
                                         withString:@"&lt;"];
    out = [out stringByReplacingOccurrencesOfString:@">"
                                         withString:@"&gt;"];
    out = [out stringByReplacingOccurrencesOfString:@"\""
                                         withString:@"&quot;"];
    out = [out stringByReplacingOccurrencesOfString:@"'"
                                         withString:@"&#39;"];
    return out;
}

/** Guide-page recent-import rows (empty string hides the section). */
static NSString *HSRecentImportsGuideHTML(void) {
    NSArray<NSDictionary *> *recent = HSRecentImports();
    if (!recent.count) return @"";
    NSMutableString *html = [NSMutableString string];
    NSUInteger shown = 0;
    for (NSDictionary *item in recent) {
        NSString *pid = item[@"id"];
        // Profile ids are app-generated; still whitelist the
        // charset before embedding in an onclick attribute.
        if ([pid rangeOfCharacterFromSet:
                [NSCharacterSet characterSetWithCharactersInString:
                    @"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-"]
                    .invertedSet].location != NSNotFound) {
            continue;
        }
        NSString *name = [item[@"name"] isKindOfClass:NSString.class]
            && [item[@"name"] length] ? item[@"name"]
            : NSLocalizedString(@"导入", nil);
        NSString *label = [NSString stringWithFormat:
            NSLocalizedString(@"↺ %@ · %@", nil),
            HSHTMLEscape(name),
            HSHTMLEscape(HSDevSourceLabel(item[@"source"]))];
        [html appendFormat:
            @"<button class=\"ghost recent\" "
            @"onclick=\"shell('openRecent','%@')\">%@</button>",
            pid, label];
        if (++shown >= 3) break;
    }
    return html;
}

static NSString *HSJSONEscape(NSString *s) {
    if (!s) return @"";
    NSMutableString *out = [NSMutableString string];
    for (NSUInteger i = 0; i < s.length; i++) {
        unichar c = [s characterAtIndex:i];
        switch (c) {
            case '"': [out appendString:@"\\\""]; break;
            case '\\': [out appendString:@"\\\\"]; break;
            case '\n': [out appendString:@"\\n"]; break;
            case '\r': [out appendString:@"\\r"]; break;
            case '\t': [out appendString:@"\\t"]; break;
            default:
                if (c < 0x20) [out appendFormat:@"\\u%04x", c];
                else [out appendFormat:@"%C", c];
        }
    }
    return out;
}

/** Machine-readable handoff block (fenced ```stardock-handoff):
 *  one JSON object an agent on any tool can parse to continue.
 *  No log body, no URLs, no device ids. */
static NSString *HSHandoffBlock(NSString *kind, NSString *profileName,
                                NSString *entry) {
    NSString *version = NSBundle.mainBundle
        .infoDictionary[@"CFBundleShortVersionString"] ?: @"";
    NSMutableString *recent = [NSMutableString string];
    NSUInteger shown = 0;
    for (NSDictionary *item in HSRecentImports()) {
        if (shown) [recent appendString:@","];
        [recent appendFormat:
            @"{\"name\":\"%@\",\"source\":\"%@\",\"at\":%lld}",
            HSJSONEscape(item[@"name"]),
            HSJSONEscape(HSDevSanitizeSource(item[@"source"])),
            (long long)([item[@"at"] doubleValue] * 1000)];
        if (++shown >= 3) break;
    }
    return [NSString stringWithFormat:
        @"```stardock-handoff\n"
        @"{\"format\":\"stardock-handoff\",\"version\":1,"
        @"\"kind\":\"%@\",\"platform\":\"iOS\","
        @"\"appVersion\":\"%@\",\"profile\":\"%@\","
        @"\"entry\":\"%@\",\"recentImports\":[%@],"
        @"\"nextAction\":\"fix-and-redeliver\","
        @"\"deliver\":\"stardock-package\"}\n```",
        HSJSONEscape(kind), HSJSONEscape(version),
        HSJSONEscape(profileName), HSJSONEscape(entry), recent];
}

static NSString *HSRecentImportsSummary(void) {
    NSMutableArray *parts = [NSMutableArray array];
    for (NSDictionary *item in HSRecentImports()) {
        NSString *name = [item[@"name"] length]
            ? item[@"name"] : NSLocalizedString(@"导入", nil);
        [parts addObject:[NSString stringWithFormat:@"%@（%@）",
            name, HSDevSourceLabel(item[@"source"])]];
        if (parts.count >= 3) break;
    }
    return [parts componentsJoinedByString:@"；"];
}

/** Standardised dev-log report: handoff block + framing + tail. */
static NSString *HSDevReportText(NSString *profileName,
                                 NSString *entry) {
    NSString *version = NSBundle.mainBundle
        .infoDictionary[@"CFBundleShortVersionString"] ?: @"?";
    NSString *log = HSRecentLogText();
    NSArray<NSString *> *lines =
        [log componentsSeparatedByString:@"\n"];
    if (lines.count > 120) {
        log = [[lines subarrayWithRange:
            NSMakeRange(lines.count - 120, 120)]
            componentsJoinedByString:@"\n"];
    }
    NSMutableString *report = [NSMutableString string];
    [report appendString:NSLocalizedString(@"【星坞 StarDock 开发日志回传 · handoff v1】", nil)];
    [report appendFormat:@"\n%@\n",
        HSHandoffBlock(@"dev-log", profileName, entry)];
    [report appendString:NSLocalizedString(@"请根据下面的日志定位问题，直接给出修复后的完整新版（.stardock 包或单文件 HTML），并说明改了什么；不要让我改代码或配环境。", nil)];
    [report appendFormat:@"\n%@\n",
        [NSString stringWithFormat:NSLocalizedString(@"平台：iOS · 星坞版本：%@\n当前配置：%@ · 入口：%@", nil),
            version,
            profileName.length ? profileName
                : NSLocalizedString(@"(未知)", nil),
            entry.length ? entry
                : NSLocalizedString(@"(未知)", nil)]];
    NSString *summary = HSRecentImportsSummary();
    if (summary.length) {
        [report appendFormat:@"%@\n",
            [NSString stringWithFormat:
                NSLocalizedString(@"最近导入：%@", nil), summary]];
    }
    [report appendString:NSLocalizedString(@"我遇到的问题：（在这里补一句现象，例如点了没反应/白屏）", nil)];
    [report appendFormat:@"\n%@\n%@",
        NSLocalizedString(@"---- 日志（最近在最下面）----", nil), log];
    if (report.length > 24000) {
        report = [[report substringToIndex:1200]
            stringByAppendingFormat:@"\n…\n%@",
            [report substringFromIndex:report.length - 22800]]
            .mutableCopy;
    }
    return report;
}

/** One-tap copyable instruction handing context to the next tool. */
static NSString *HSHandoffInstructionText(NSString *profileName,
                                          NSString *entry) {
    return [NSString stringWithFormat:@"%@\n%@\n%@\n%@",
        NSLocalizedString(@"【星坞 StarDock 交接指令 · handoff v1】", nil),
        HSHandoffBlock(@"handoff", profileName, entry),
        NSLocalizedString(@"请接续上面的星坞应用继续开发：先按交接块确认平台/版本/配置/入口与最近导入，不要让我重复交代环境。我要做的事：（在这里补一句需求）", nil),
        NSLocalizedString(@"交付要求：默认给 .stardock 包（单文件 HTML 也打包，我明确要 HTML 时给 HTML）；版本号递增；只声明真用到的权限，导入确认不绕过；改完说明改了什么，并附新的交接块方便下个工具接续。", nil)];
}

// v3.2 global crash/exception capture. Uncaught ObjC exceptions and
// fatal signals append synchronously to Documents/HTMLShell-crash.log
// (HSLog's async file write could lose the last lines in a crash);
// the log page shows that record on top after relaunch. Limits:
// watchdog/OOM/jetsam kills and force-quit cannot be caught by any
// in-process handler -- the session-running flag (viewDidLoad) at
// least marks "previous session did not end cleanly" for those.
static char HSCrashPathC[1024];
static NSUncaughtExceptionHandler *HSPreviousExceptionHandler;
static void HSAppendCrashText(NSString *text) {
    // Rotate: keep the crash log bounded (~256KB) so tail reads and
    // the log page stay cheap forever.
    NSDictionary *attrs = [NSFileManager.defaultManager
        attributesOfItemAtPath:HSCrashLogPath() error:nil];
    if ([attrs[NSFileSize] unsignedLongLongValue] > 256 * 1024) {
        NSString *tailText = HSPreviousCrashText() ?: @"";
        [tailText writeToFile:HSCrashLogPath() atomically:YES
                     encoding:NSUTF8StringEncoding error:nil];
    }
    NSFileHandle *h = [NSFileHandle fileHandleForWritingAtPath:HSCrashLogPath()];
    if (!h) {
        [text writeToFile:HSCrashLogPath() atomically:YES
                 encoding:NSUTF8StringEncoding error:nil];
        return;
    }
    [h seekToEndOfFile];
    [h writeData:[text dataUsingEncoding:NSUTF8StringEncoding]];
    [h synchronizeFile];
    [h closeFile];
}
static void HSUncaughtExceptionHandler(NSException *exception) {
    @try {
        NSDateFormatter *f = [[NSDateFormatter alloc] init];
        f.dateFormat = @"yyyy-MM-dd HH:mm:ss";
        NSMutableString *text = [NSMutableString stringWithFormat:
            @"=== uncaught exception %@ ===\nname: %@\nreason: %@\nuserInfo: %@\nstack:\n%@\n",
            [f stringFromDate:NSDate.date], exception.name,
            exception.reason ?: @"", exception.userInfo ?: @{},
            [exception.callStackSymbols componentsJoinedByString:@"\n"]];
        HSAppendCrashText(text);
    } @catch (NSException *ignored) {}
    if (HSPreviousExceptionHandler) HSPreviousExceptionHandler(exception);
}
static void HSSignalHandler(int sig) {
    // Async-signal-safe-ish: raw write(2) + backtrace_symbols_fd only.
    int fd = open(HSCrashPathC, O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (fd >= 0) {
        char header[64];
        const char *prefix = "=== fatal signal ";
        size_t len = strlen(prefix);
        memcpy(header, prefix, len);
        int n = sig;
        char digits[8];
        int d = 0;
        if (n == 0) digits[d++] = '0';
        while (n > 0 && d < 7) { digits[d++] = (char)('0' + n % 10); n /= 10; }
        while (d > 0) header[len++] = digits[--d];
        memcpy(header + len, " ===\n", 5);
        len += 5;
        (void)write(fd, header, len);
        void *frames[64];
        int count = backtrace(frames, 64);
        if (count > 0) backtrace_symbols_fd(frames, count, fd);
        close(fd);
    }
    signal(sig, SIG_DFL);
    raise(sig);
    _exit(128 + sig);
}
static void HSInstallCrashHandlers(void) {
    NSString *path = HSCrashLogPath();
    const char *utf8 = path.UTF8String;
    if (utf8) {
        strncpy(HSCrashPathC, utf8, sizeof(HSCrashPathC) - 1);
        HSCrashPathC[sizeof(HSCrashPathC) - 1] = 0;
    }
    HSPreviousExceptionHandler = NSGetUncaughtExceptionHandler();
    NSSetUncaughtExceptionHandler(HSUncaughtExceptionHandler);
    // Alternate stack so the handler still runs after a stack
    // overflow (SIGSEGV on the exhausted main stack otherwise
    // faults again inside the handler).
    static char altStack[65536];
    stack_t ss = {.ss_sp = altStack, .ss_size = sizeof(altStack),
                  .ss_flags = 0};
    sigaltstack(&ss, NULL);
    struct sigaction action;
    memset(&action, 0, sizeof(action));
    action.sa_handler = HSSignalHandler;
    action.sa_flags = SA_ONSTACK;
    sigemptyset(&action.sa_mask);
    sigaction(SIGABRT, &action, NULL);
    sigaction(SIGSEGV, &action, NULL);
    sigaction(SIGBUS, &action, NULL);
    sigaction(SIGILL, &action, NULL);
    sigaction(SIGFPE, &action, NULL);
}

// Directory stats: file count + total bytes (recursive, follows no symlinks
// beyond the root itself).
static void HSDirectoryStats(NSString *dir, long long *countOut,
                             unsigned long long *bytesOut) {
    long long count = 0;
    unsigned long long bytes = 0;
    NSDirectoryEnumerator *en = [NSFileManager.defaultManager enumeratorAtPath:dir];
    NSString *rel;
    long long scanned = 0;
    while ((rel = [en nextObject])) {
        if (++scanned > 200000) break;
        NSDictionary *attrs = en.fileAttributes;
        if ([attrs[NSFileType] isEqualToString:NSFileTypeRegular]) {
            count++;
            unsigned long long size =
                [attrs[NSFileSize] unsignedLongLongValue];
            bytes = size > ULLONG_MAX - bytes ? ULLONG_MAX : bytes + size;
        }
    }
    if (countOut) *countOut = count;
    if (bytesOut) *bytesOut = bytes;
}
// Recursive signature (count + size + newest mtime with sub-second) to
// detect Files-app edits while in background.
static NSString *DirectorySignature(NSString *dir) {
    long long count = 0;
    unsigned long long total = 0;
    NSTimeInterval newest = 0;
    NSDirectoryEnumerator *en = [NSFileManager.defaultManager enumeratorAtPath:dir];
    if (!en) return nil;
    NSString *rel;
    long long scanned = 0;
    while ((rel = [en nextObject])) {
        if (++scanned > 200000) break;
        NSDictionary *attrs = en.fileAttributes;
        if ([attrs[NSFileType] isEqualToString:NSFileTypeRegular]) {
            count++;
            unsigned long long size =
                [attrs[NSFileSize] unsignedLongLongValue];
            total = size > ULLONG_MAX - total ? ULLONG_MAX : total + size;
            id modified = attrs[NSFileModificationDate];
            NSTimeInterval t = [modified isKindOfClass:NSDate.class]
                ? [modified timeIntervalSince1970] : 0;
            if (t > newest) newest = t;
        }
    }
    if (count == 0) return nil;
    return [NSString stringWithFormat:@"%lld-%llu-%.3f", count, total, newest];
}
static unsigned long long HSFreeDiskBytes(void) {
    NSDictionary *attrs = [NSFileManager.defaultManager
        attributesOfFileSystemForPath:DocumentsDirectory() error:nil];
    return [attrs[NSFileSystemFreeSize] unsignedLongLongValue];
}
static NSCache<NSString *, UIImage *> *HSSymbolCache(void) {
    static NSCache<NSString *, UIImage *> *cache;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        cache = [[NSCache alloc] init];
        cache.countLimit = 128; // perf: bounded symbol cache
        cache.countLimit = 96; // dock/settings symbols only, tiny
    });
    return cache;
}
static UIImage *HSSymbol(NSString *name, CGFloat size, UIColor *color) {
    // v3.4: symbol rendering + tinting is not free and layoutSubviews
    // used to re-render on every pass. Cache by name/size/colour;
    // dynamic colours resolve per appearance, so key on the resolved
    // components when possible and fall back to the description.
    CGFloat r = 0, g = 0, b = 0, a = 0;
    NSString *colorKey = color && [color getRed:&r green:&g blue:&b alpha:&a]
        ? [NSString stringWithFormat:@"%.3f,%.3f,%.3f,%.3f", r, g, b, a]
        : (color.description ?: @"none");
    NSString *key = [NSString stringWithFormat:@"%@|%.1f|%@", name, size, colorKey];
    UIImage *hit = [HSSymbolCache() objectForKey:key];
    if (hit) return hit;
    UIImageSymbolConfiguration *cfg = [UIImageSymbolConfiguration
        configurationWithPointSize:size weight:UIImageSymbolWeightMedium];
    UIImage *img = [UIImage systemImageNamed:name withConfiguration:cfg];
    if (color) img = [img imageWithTintColor:color
                               renderingMode:UIImageRenderingModeAlwaysOriginal];
    if (img) [HSSymbolCache() setObject:img forKey:key];
    return img;
}
static UIImage *HSStarImage(void) {
    static UIImage *img;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        img = [UIImage imageNamed:@"star"];
        if (!img) img = HSSymbol(@"star.fill", 30, HSCream());
    });
    return img;
}
static UILabel *HSLabel(NSString *text, CGFloat size, UIFontWeight weight, UIColor *color) {
    UILabel *l = [[UILabel alloc] init];
    l.text = text;
    // v3.4 Dynamic Type: scale with the user's text size (capped by
    // HSApplyMaxContentSize on sheet roots so fixed rows survive).
    UIFont *base = [UIFont systemFontOfSize:size weight:weight];
    l.font = [[UIFontMetrics defaultMetrics] scaledFontForFont:base];
    l.adjustsFontForContentSizeCategory = YES;
    l.textColor = color;
    l.numberOfLines = 0;
    return l;
}
// Runtime OS check (theos SDK has no compiler-rt for @available).
static BOOL HSOSAtLeast(NSInteger major, NSInteger minor) {
    NSOperatingSystemVersion v = NSProcessInfo.processInfo.operatingSystemVersion;
    if (v.majorVersion != major) return v.majorVersion > major;
    return v.minorVersion >= minor;
}
static void HSApplyMaxContentSize(UIView *view) {
    if ([view respondsToSelector:@selector(setMaximumContentSizeCategory:)]) {
        view.maximumContentSizeCategory = UIContentSizeCategoryExtraExtraLarge;
    }
}

// MARK: performance modes + smart thermal control
// Three user-selectable modes (Settings > 性能与温控): performance /
// balanced (default) / saver, globally or per profile (profile
// dict key "perfMode", absent = follow global). The effective mode
// is the selected mode raised to a floor from ProcessInfo thermal
// state + Low Power Mode (fair/low-power -> at least balanced,
// serious/critical -> saver); downgrades are immediate, recovery
// is stepwise after a dwell so the UI does not flap on a thermal
// boundary. Pure rules + per-mode cost budget: HSPerformanceCore.h
// (host-tested in tests/test_performance.c). The selected mode is
// never rewritten by thermal control.
// Glass quality (v3.4) is one lever of the budget: tier 0 full /
// 1 balanced / 2 lite. Balanced keeps the device-model+RAM tier
// exactly, performance lifts one tier, saver is lite. Reduce
// Transparency always wins (accessibility): no live blur at all.
// Settings override: ui.glassQuality 0 auto / 1 full / 2 balanced /
// 3 lite. The override can raise quality on an old device, but it
// cannot re-enable blur under Reduce Transparency, and thermal /
// low-power caps still apply on top of it.
static NSString * const kGlassQuality = @"ui.glassQuality";
static NSString * const HSGlassQualityChangedNotification =
    @"HSGlassQualityChanged";
static NSString * const kPerfMode = @"perf.mode"; // global 0/1/2
static NSString * const HSPerfModeChangedNotification =
    @"HSPerfModeChanged";
// HSPerfModeChangedNotification userInfo keys.
static NSString * const HSPerfModeKey = @"mode";
static NSString * const HSPerfPreviousModeKey = @"previousMode";
static NSString * const HSPerfReasonKey = @"reason";
static NSString * const HSPerfChangedKey = @"changed";
static NSInteger HSDeviceAutoTier(void) {
    static NSInteger tier = -1;
    if (tier >= 0) return tier;
    tier = 0;
    struct utsname u;
    if (uname(&u) == 0) {
        NSString *machine = [NSString stringWithUTF8String:u.machine] ?: @"";
        // iPhone9/10 = 7/8/X (A10/A11, 2-3GB), iPhone11 = XR/XS (A12).
        // iPad5/6/7 = A9/A10, iPad8 = A12. Unknown/newer stays full.
        NSScanner *scan = nil;
        NSInteger major = 0;
        if ([machine hasPrefix:@"iPhone"]) {
            scan = [NSScanner scannerWithString:
                        [machine substringFromIndex:6]];
            if ([scan scanInteger:&major]) {
                if (major <= 9) tier = 2;
                else if (major == 10) tier = 1;
            }
        } else if ([machine hasPrefix:@"iPad"]) {
            scan = [NSScanner scannerWithString:
                        [machine substringFromIndex:4]];
            if ([scan scanInteger:&major]) {
                if (major <= 7) tier = 2;
                else if (major == 8) tier = 1;
            }
        }
    }
    unsigned long long ram = NSProcessInfo.processInfo.physicalMemory;
    if (ram > 0 && ram < 2700ULL * 1024 * 1024) tier = MAX(tier, 2);
    else if (ram > 0 && ram < 3700ULL * 1024 * 1024) tier = MAX(tier, 1);
    return tier;
}
// --- Thermal governor state (main thread only, except the cached
// effective mode which any thread may read) ---
static NSInteger HSPerfProfileOverride = -1; // -1 = follow global
static HSPerfGovernor HSPerfGov;
static NSInteger HSPerfLastEffective = -1;
static dispatch_block_t HSPerfRecoveryBlock = nil;

static NSInteger HSPerfGlobalMode(void) {
    NSNumber *saved = [NSUserDefaults.standardUserDefaults
        objectForKey:kPerfMode];
    // Absent key (defaults not registered yet / first run) is
    // balanced, never performance.
    return saved ? hs_perf_clamp_mode((int)saved.integerValue)
                 : HSPerfModeBalanced;
}
static NSInteger HSPerfSelectedMode(void) {
    return HSPerfProfileOverride >= 0
        ? hs_perf_clamp_mode((int)HSPerfProfileOverride)
        : HSPerfGlobalMode();
}
static NSInteger HSPerfThermalLevel(void) {
    return hs_perf_clamp_thermal(
        (int)NSProcessInfo.processInfo.thermalState);
}
// Effective mode right now. Before HSPerfStart runs (early glass
// surfaces) this is the pure target; afterwards it is the
// governor's hysteresis-filtered value.
static NSInteger HSPerfEffectiveMode(void) {
    if (HSPerfLastEffective >= 0) return HSPerfLastEffective;
    return hs_perf_target((int)HSPerfSelectedMode(),
                          (int)HSPerfThermalLevel(),
                          NSProcessInfo.processInfo
                              .isLowPowerModeEnabled ? 1 : 0);
}
static HSPerfParams HSPerfCurrentParams(void) {
    return hs_perf_params((int)HSPerfEffectiveMode());
}
static NSString *HSPerfModeName(NSInteger mode) {
    switch (hs_perf_clamp_mode((int)mode)) {
        case HSPerfModePerformance:
            return NSLocalizedString(@"性能模式", nil);
        case HSPerfModeSaver:
            return NSLocalizedString(@"节能模式", nil);
        default:
            return NSLocalizedString(@"均衡模式", nil);
    }
}
static NSString *HSPerfThermalName(void) {
    switch (HSPerfThermalLevel()) {
        case HSThermalFair: return NSLocalizedString(@"偏热", nil);
        case HSThermalSerious: return NSLocalizedString(@"较热", nil);
        case HSThermalCritical: return NSLocalizedString(@"过热", nil);
        default: return NSLocalizedString(@"正常", nil);
    }
}
// Native URL cache budget per mode (update check, sync, catalog
// and other URLSession traffic; WKWebView keeps its own cache in
// the per-profile data store).
static void HSPerfApplyURLCacheBudget(void) {
    HSPerfParams p = HSPerfCurrentParams();
    NSURLCache *cache = NSURLCache.sharedURLCache;
    cache.memoryCapacity =
        (NSUInteger)p.url_cache_memory_mb * 1024 * 1024;
    cache.diskCapacity =
        (NSUInteger)p.url_cache_disk_mb * 1024 * 1024;
}
static void HSPerfReevaluate(NSString *reason) {
    if (!NSThread.isMainThread) {
        dispatch_async(dispatch_get_main_queue(), ^{
            HSPerfReevaluate(reason);
        });
        return;
    }
    NSInteger previous = HSPerfLastEffective;
    int changed = 0;
    double now = NSDate.date.timeIntervalSinceReferenceDate;
    hs_perf_governor_update(&HSPerfGov, (int)HSPerfSelectedMode(),
                            (int)HSPerfThermalLevel(),
                            NSProcessInfo.processInfo
                                .isLowPowerModeEnabled ? 1 : 0,
                            now, HS_PERF_RECOVERY_DWELL_SECONDS,
                            &changed);
    HSPerfLastEffective = HSPerfGov.effective;
    // Recovery is dwell-gated; wake up to take the next step even
    // if no further thermal notification arrives.
    if (HSPerfRecoveryBlock) {
        dispatch_block_cancel(HSPerfRecoveryBlock);
        HSPerfRecoveryBlock = nil;
    }
    if (HSPerfGov.pending_target >= 0) {
        HSPerfRecoveryBlock = dispatch_block_create(0, ^{
            HSPerfRecoveryBlock = nil;
            HSPerfReevaluate(@"recovery");
        });
        // Wake when this step's (asymmetric) dwell actually
        // elapses, not on the base dwell.
        double dwell = hs_perf_governor_pending_dwell(
            &HSPerfGov, HS_PERF_RECOVERY_DWELL_SECONDS);
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
            (int64_t)((dwell + 0.5) * NSEC_PER_SEC)),
            dispatch_get_main_queue(), HSPerfRecoveryBlock);
    }
    BOOL modeChanged = previous >= 0 &&
        HSPerfLastEffective != previous;
    if (previous < 0 || modeChanged) HSPerfApplyURLCacheBudget();
    if (modeChanged) {
        HSLog(NSLocalizedString(@"性能模式：%@ → %@（%@，温度%@）", nil),
              HSPerfModeName(previous),
              HSPerfModeName(HSPerfLastEffective), reason,
              HSPerfThermalName());
        // Glass surfaces key off the effective mode; refresh them
        // through the existing channel.
        [NSNotificationCenter.defaultCenter
            postNotificationName:HSGlassQualityChangedNotification
                          object:nil];
    }
    // Posted on every re-evaluation (thermal/low-power edges
    // included) so status UI stays live; observers that toast or
    // purge must check HSPerfChangedKey / compare modes.
    [NSNotificationCenter.defaultCenter
        postNotificationName:HSPerfModeChangedNotification
                      object:nil
                    userInfo:@{
                        HSPerfModeKey: @(HSPerfLastEffective),
                        HSPerfPreviousModeKey:
                            @(previous >= 0 ? previous
                                            : HSPerfLastEffective),
                        HSPerfReasonKey: reason ?: @"",
                        HSPerfChangedKey: @(modeChanged),
                    }];
}
// Explicit selection change (Settings switch or profile switch):
// apply immediately, still under the thermal/low-power floor.
static void HSPerfSelectionDidChange(NSString *reason) {
    hs_perf_governor_reset(&HSPerfGov);
    HSPerfReevaluate(reason);
}
static void HSPerfSetProfileOverride(NSInteger mode) {
    NSInteger clamped = mode < 0 ? -1 : hs_perf_clamp_mode((int)mode);
    if (clamped == HSPerfProfileOverride && HSPerfLastEffective >= 0)
        return;
    HSPerfProfileOverride = clamped;
    HSPerfSelectionDidChange(@"profile");
}
// Start listening to thermal + low-power changes. Idempotent;
// called from the shell's viewDidLoad.
static void HSPerfStart(void) {
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        hs_perf_governor_init(&HSPerfGov);
        NSNotificationCenter *nc = NSNotificationCenter.defaultCenter;
        [nc addObserverForName:
                NSProcessInfoThermalStateDidChangeNotification
                        object:nil
                         queue:NSOperationQueue.mainQueue
                    usingBlock:^(NSNotification *note) {
            HSPerfReevaluate(@"thermal");
        }];
        [nc addObserverForName:NSProcessInfoPowerStateDidChangeNotification
                        object:nil
                         queue:NSOperationQueue.mainQueue
                    usingBlock:^(NSNotification *note) {
            HSPerfReevaluate(@"lowPower");
        }];
    });
    if (HSPerfLastEffective < 0) HSPerfReevaluate(@"launch");
}
// Cap a native CAAnimation's frame rate per effective mode
// (performance = display maximum incl. ProMotion, balanced 60,
// saver 30). Web-content rAF is governed by WebKit plus the
// system thermal/low-power display throttling, not by this.
static void HSApplyAnimationFrameRate(CAAnimation *animation) {
    if (![animation respondsToSelector:
            @selector(setPreferredFrameRateRange:)])
        return;
    // Cap from the core policy against the real display maximum
    // (a 60Hz phone no longer gets a 120 preferred rate it can
    // never meet; ProMotion keeps the full range in performance).
    float displayMax = (float)UIScreen.mainScreen
        .maximumFramesPerSecond;
    HSFrameRateRange r = hs_perf_frame_rate_range(
        (int)HSPerfEffectiveMode(), displayMax);
    CAFrameRateRange range = CAFrameRateRangeMake(
        r.min_fps, r.max_fps, r.preferred_fps);
    ((void (*)(id, SEL, CAFrameRateRange))objc_msgSend)(
        animation, @selector(setPreferredFrameRateRange:), range);
}

// One shared process pool so profile switches / popups reuse a
// warm WebContent process instead of cold-spawning one. Storage
// isolation is governed by websiteDataStore (per-profile on
// iOS 17+), not by the pool.
static WKProcessPool *HSSharedProcessPool(void) {
    static WKProcessPool *pool;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ pool = [[WKProcessPool alloc] init]; });
    return pool;
}

static NSInteger HSGlassTier(void) {
    if (UIAccessibilityIsReduceTransparencyEnabled()) return 2;
    NSInteger manual = [NSUserDefaults.standardUserDefaults
        integerForKey:kGlassQuality];
    if (manual >= 1 && manual <= 3) {
        // Manual glass override: pre-existing behaviour, with
        // low-power/thermal caps still applied on top.
        NSInteger tier = manual - 1;
        if (NSProcessInfo.processInfo.isLowPowerModeEnabled)
            tier = MAX(tier, 1);
        NSProcessInfoThermalState thermal =
            NSProcessInfo.processInfo.thermalState;
        if (thermal == NSProcessInfoThermalStateCritical) tier = 2;
        else if (thermal == NSProcessInfoThermalStateSerious)
            tier = MAX(tier, 1);
        return tier;
    }
    NSInteger tier = hs_perf_glass_tier((int)HSPerfEffectiveMode(),
                                        (int)HSDeviceAutoTier());
    // Low Power Mode also caps glass one tier (pre-existing
    // behaviour; the mode floor alone would leave balanced-mode
    // glass full on a modern device).
    if (NSProcessInfo.processInfo.isLowPowerModeEnabled)
        tier = MAX(tier, 1);
    return tier;
}

// MARK: v3.4 haptics (light, prepared generators reused)
// System Haptics setting still governs whether anything is felt;
// these are no-ops on devices without a Taptic Engine.
static void HSFeedbackSelection(void) {
    static UISelectionFeedbackGenerator *gen;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ gen = [[UISelectionFeedbackGenerator alloc] init]; });
    [gen prepare];
    [gen selectionChanged];
}
static void HSFeedbackImpact(UIImpactFeedbackStyle style) {
    static NSMutableDictionary<NSNumber *, UIImpactFeedbackGenerator *> *gens;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ gens = [NSMutableDictionary dictionary]; });
    UIImpactFeedbackGenerator *gen = gens[@(style)];
    if (!gen) {
        gen = [[UIImpactFeedbackGenerator alloc] initWithStyle:style];
        gens[@(style)] = gen;
    }
    [gen prepare];
    [gen impactOccurred];
}
static void HSFeedbackNotification(UINotificationFeedbackType type) {
    static UINotificationFeedbackGenerator *gen;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        gen = [[UINotificationFeedbackGenerator alloc] init];
    });
    [gen prepare];
    [gen notificationOccurred:type];
}

// MARK: v3.12 share card (poster + QR, CoreImage system only)
// Catalog content links to the share landing page with its catalog
// id; local content links only to the install/share page and the
// poster says so plainly (never implies the local app is online).
static NSString * const kHSSharePageURL =
    @"https://xiaoyuzhou21.github.io/htmlshell-ios/share/";
static UIImage *HSQRCodeImage(NSString *text, CGFloat side) {
    NSData *data = [text dataUsingEncoding:NSUTF8StringEncoding];
    CIFilter *filter = [CIFilter filterWithName:@"CIQRCodeGenerator"];
    if (!filter || !data.length) return nil;
    [filter setValue:data forKey:@"inputMessage"];
    [filter setValue:@"M" forKey:@"inputCorrectionLevel"];
    CIImage *image = filter.outputImage;
    if (!image || image.extent.size.width <= 0) return nil;
    CGFloat scale = side / image.extent.size.width;
    CIImage *scaled = [image imageByApplyingTransform:
        CGAffineTransformMakeScale(scale, scale)];
    CIContext *context = [CIContext contextWithOptions:nil];
    CGImageRef cg = [context createCGImage:scaled fromRect:scaled.extent];
    if (!cg) return nil;
    UIImage *result = [UIImage imageWithCGImage:cg];
    CGImageRelease(cg);
    return result;
}
// Decode downloaded icon data with a pixel cap (same ImageIO
// thumbnail route as HSSafeImageAtPath, for in-memory data).
static UIImage *HSSafeImageWithData(NSData *data, CGFloat maxPixel) {
    if (!data.length || data.length > 2 * 1024 * 1024) return nil;
    CGImageSourceRef source = CGImageSourceCreateWithData(
        (__bridge CFDataRef)data, NULL);
    if (!source) return nil;
    NSDictionary *options = @{
        (NSString *)kCGImageSourceCreateThumbnailFromImageAlways: @YES,
        (NSString *)kCGImageSourceThumbnailMaxPixelSize: @(maxPixel),
        (NSString *)kCGImageSourceCreateThumbnailWithTransform: @YES,
    };
    CGImageRef image = CGImageSourceCreateThumbnailAtIndex(
        source, 0, (__bridge CFDictionaryRef)options);
    CFRelease(source);
    if (!image) return nil;
    UIImage *result = [UIImage imageWithCGImage:image];
    CGImageRelease(image);
    return result;
}
static void HSDrawCenteredText(NSString *text, CGRect rect, UIFont *font,
                               UIColor *color, NSInteger maxLines) {
    if (!text.length) return;
    NSMutableParagraphStyle *style = [[NSMutableParagraphStyle alloc] init];
    style.alignment = NSTextAlignmentCenter;
    style.lineBreakMode = NSLineBreakByTruncatingTail;
    NSDictionary *attrs = @{NSFontAttributeName: font,
                            NSForegroundColorAttributeName: color,
                            NSParagraphStyleAttributeName: style};
    CGFloat lineH = font.lineHeight;
    CGRect r = rect;
    if (maxLines > 0) r.size.height = MIN(rect.size.height, lineH * maxLines);
    [text drawInRect:r withAttributes:attrs];
}
// 1080x1350 (4:5) poster: icon / name / author / one-liner / QR.
static UIImage *HSShareCardImage(NSString *name, NSString *author,
                                 NSString *desc, UIImage *icon,
                                 NSString *link, BOOL isCatalog) {
    CGSize size = CGSizeMake(1080, 1350);
    UIGraphicsImageRendererFormat *format =
        [[UIGraphicsImageRendererFormat alloc] init];
    format.scale = 1;
    format.opaque = YES;
    UIGraphicsImageRenderer *renderer =
        [[UIGraphicsImageRenderer alloc] initWithSize:size format:format];
    return [renderer imageWithActions:^(UIGraphicsImageRendererContext *ctx) {
        CGContextRef cg = ctx.CGContext;
        // Deep-navy brand gradient + soft cream/mint glows.
        CGColorSpaceRef space = CGColorSpaceCreateDeviceRGB();
        NSArray *colors = @[(id)HSColor(@"0B1E3A").CGColor,
                            (id)HSColor(@"123A5E").CGColor,
                            (id)HSColor(@"0D2B45").CGColor];
        CGGradientRef grad = CGGradientCreateWithColors(
            space, (__bridge CFArrayRef)colors, NULL);
        CGContextDrawLinearGradient(cg, grad, CGPointMake(0, 0),
            CGPointMake(size.width, size.height), 0);
        CGGradientRelease(grad);
        CGColorSpaceRelease(space);
        [[HSColor(@"FFE9A8") colorWithAlphaComponent:0.16] setFill];
        CGContextFillEllipseInRect(cg, CGRectMake(-260, -300, 640, 640));
        [[HSColor(@"7FE7C4") colorWithAlphaComponent:0.13] setFill];
        CGContextFillEllipseInRect(cg,
            CGRectMake(size.width - 380, size.height - 420, 640, 640));
        // Header: star + wordmark.
        UIImage *star = HSStarImage();
        if (star) [star drawInRect:CGRectMake(84, 72, 64, 64)];
        NSDictionary *brandAttrs = @{
            NSFontAttributeName: [UIFont systemFontOfSize:44
                                                   weight:UIFontWeightBold],
            NSForegroundColorAttributeName: UIColor.whiteColor};
        [NSLocalizedString(@"星坞 StarDock", nil)
            drawAtPoint:CGPointMake(168, 82) withAttributes:brandAttrs];
        // Icon (rounded, aspect-fill) or the star fallback.
        CGRect iconRect = CGRectMake((size.width - 240) / 2, 210, 240, 240);
        UIBezierPath *iconPath = [UIBezierPath
            bezierPathWithRoundedRect:iconRect cornerRadius:56];
        CGContextSaveGState(cg);
        [iconPath addClip];
        [[UIColor colorWithWhite:1 alpha:0.14] setFill];
        CGContextFillRect(cg, iconRect);
        UIImage *art = icon ?: star;
        if (art && art.size.width > 0 && art.size.height > 0) {
            CGFloat scale = MAX(iconRect.size.width / art.size.width,
                                iconRect.size.height / art.size.height);
            CGSize draw = CGSizeMake(art.size.width * scale,
                                     art.size.height * scale);
            [art drawInRect:CGRectMake(
                CGRectGetMidX(iconRect) - draw.width / 2,
                CGRectGetMidY(iconRect) - draw.height / 2,
                draw.width, draw.height)];
        }
        CGContextRestoreGState(cg);
        [[UIColor colorWithWhite:1 alpha:0.45] setStroke];
        iconPath.lineWidth = 2;
        [iconPath stroke];
        // Name / author / one-liner.
        HSDrawCenteredText(name, CGRectMake(90, 492, size.width - 180, 170),
            [UIFont systemFontOfSize:66 weight:UIFontWeightBold],
            UIColor.whiteColor, 2);
        NSString *authorLine = author.length
            ? [NSString stringWithFormat:
                NSLocalizedString(@"作者：%@", nil), author]
            : (isCatalog ? NSLocalizedString(@"星坞精选", nil)
                         : NSLocalizedString(@"本地内容", nil));
        HSDrawCenteredText(authorLine,
            CGRectMake(90, 668, size.width - 180, 52),
            [UIFont systemFontOfSize:36 weight:UIFontWeightMedium],
            [UIColor colorWithWhite:1 alpha:0.78], 1);
        HSDrawCenteredText(desc, CGRectMake(130, 736, size.width - 260, 132),
            [UIFont systemFontOfSize:37 weight:UIFontWeightRegular],
            [UIColor colorWithWhite:1 alpha:0.92], 3);
        // QR on a white card + honest caption.
        CGRect card = CGRectMake((size.width - 372) / 2, 892, 372, 372);
        UIBezierPath *cardPath = [UIBezierPath
            bezierPathWithRoundedRect:card cornerRadius:36];
        [UIColor.whiteColor setFill];
        [cardPath fill];
        UIImage *qr = HSQRCodeImage(link, 316);
        if (qr) {
            CGContextSaveGState(cg);
            CGContextSetInterpolationQuality(cg, kCGInterpolationNone);
            [qr drawInRect:CGRectInset(card, 28, 28)];
            CGContextRestoreGState(cg);
        }
        HSDrawCenteredText(isCatalog
                ? NSLocalizedString(@"扫码查看这个精选内容", nil)
                : NSLocalizedString(@"本地内容 · 扫码安装星坞", nil),
            CGRectMake(90, 1280, size.width - 180, 48),
            [UIFont systemFontOfSize:34 weight:UIFontWeightSemibold],
            HSColor(@"FFE9A8"), 1);
    }];
}

// MARK: Liquid Glass material (v3.3 攻坚, v3.25 系统玻璃)
// iOS 26+ 运行时启用系统 UIGlassEffect（真折射/色散/自适应色调，
// NSClassFromString 探测，旧 SDK 编译、旧系统自动回退）；iOS 15-25
// 用下列公开 API 近似，逐项模拟可感知的光学特征：
//  1) 半透明材质底：UIVisualEffectView systemMaterial/ultraThinMaterial
//     + UIVibrancyEffect（背景透出、随深浅色自适应）；
//  2) 背景色彩透出与饱和感：vibrancy 之上叠奶油黄->薄荷低透明对角
//     色晕，模拟玻璃对背景色彩的增饱和透射（不用私有 CAFilter）；
//  3) 镜面反射/光泽：左上强、向右下衰减的白色对角渐变光泽层 +
//     顶部内高光，模拟曲面镜面反射；
//  4) 边缘高光描边：渐变描边（左上最亮、右下最暗）+ 内侧 1pt
//     次级折射边，模拟厚玻璃边缘的折光亮边；
//  5) 内阴影/厚度感：底部内阴影渐变 + 顶部内阴影细线，模拟玻璃
//     厚度与曲面下沉；
//  6) 圆润连续曲面：kCACornerCurveContinuous 全程连续圆角；
//  7) 交互形变：按下时光泽增强+描边增亮（受压感），配合控件
//     0.96 缩放与弹簧回弹（见 DockButton / HSPrimaryButton 等）；
//  8) 深浅色自适应：所有层色按 trait 解析，深浅切换自动刷新。
// 玻璃永远是非交互背景层（userInteractionEnabled=NO），装在内容
// 之下，绝不拦触摸；文字/图标在玻璃之上，对比度不被光泽稀释。
@interface HSGlassSurfaceView : UIView
@property (nonatomic, assign) CGFloat glassRadius;
@property (nonatomic, assign) BOOL pressed;
- (instancetype)initWithRadius:(CGFloat)radius style:(UIBlurEffectStyle)style;
- (void)refreshGlassColors;
@end
@implementation HSGlassSurfaceView {
    UIVisualEffectView *_blurView;
    UIVisualEffectView *_vibrantView;
    NSInteger _tier;
    CGRect _lastLayoutBounds;
    CGFloat _lastLayoutRadius;
    CAGradientLayer *_tintLayer;    // colour-bleed / saturation halo
    CAGradientLayer *_glossLayer;   // specular sheen, top-left strong
    CAGradientLayer *_shadeLayer;   // bottom inner shadow (thickness)
    CAGradientLayer *_borderLayer;  // gradient rim, masked by stroke
    CAShapeLayer *_borderMask;
    CAShapeLayer *_innerEdge;       // secondary refraction edge
    UIBlurEffectStyle _style;
    UIVisualEffect *_fallbackEffect; // pre-iOS26 material
    BOOL _realGlass;                 // system UIGlassEffect active
}
- (instancetype)initWithRadius:(CGFloat)radius style:(UIBlurEffectStyle)style {
    if ((self = [super initWithFrame:CGRectZero])) {
        _glassRadius = radius;
        _style = style;
        self.userInteractionEnabled = NO;
        self.backgroundColor = UIColor.clearColor;
        self.layer.cornerRadius = radius;
        self.layer.cornerCurve = kCACornerCurveContinuous;
        self.layer.masksToBounds = YES;
        UIBlurEffect *blur = [UIBlurEffect effectWithStyle:style];
        _fallbackEffect = blur;
        _blurView = [[UIVisualEffectView alloc] initWithEffect:blur];
        // iOS 26 system Liquid Glass: real refraction/dispersion
        // and content-adaptive tint from the OS. Runtime-detected
        // so this still builds with older SDKs and falls back to
        // the approximation below on iOS 15-25. Style 0 = regular.
        Class glassCls = NSClassFromString(@"UIGlassEffect");
        if (glassCls && [glassCls instancesRespondToSelector:
                @selector(initWithStyle:)]) {
            id effect = ((id (*)(id, SEL, NSInteger))objc_msgSend)(
                [glassCls alloc], @selector(initWithStyle:), 0);
            if (effect) {
                if ([effect respondsToSelector:@selector(setIsInteractive:)])
                    [effect setValue:@NO forKey:@"isInteractive"];
                _blurView.effect = effect;
                _realGlass = YES;
            }
        }
        _blurView.userInteractionEnabled = NO;
        _blurView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                     UIViewAutoresizingFlexibleHeight;
        // Vibrancy sheen riding the material (background colour bleed).
        UIVibrancyEffect *vibrancy =
            [UIVibrancyEffect effectForBlurEffect:blur
                                            style:UIVibrancyEffectStyleFill];
        UIVisualEffectView *vibrant =
            [[UIVisualEffectView alloc] initWithEffect:vibrancy];
        vibrant.userInteractionEnabled = NO;
        vibrant.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                   UIViewAutoresizingFlexibleHeight;
        UIView *sheen = [[UIView alloc] init];
        sheen.backgroundColor = [UIColor colorWithWhite:1 alpha:0.08];
        sheen.userInteractionEnabled = NO;
        sheen.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                 UIViewAutoresizingFlexibleHeight;
        [vibrant.contentView addSubview:sheen];
        _vibrantView = vibrant;
        [_blurView.contentView addSubview:vibrant];
        [self addSubview:_blurView];
        _tintLayer = [CAGradientLayer layer];
        _tintLayer.startPoint = CGPointMake(0, 0); // 135deg fill (spec 3.2)
        _tintLayer.endPoint = CGPointMake(1, 1);
        _tintLayer.locations = @[@0, @0.38, @0.72, @1];
        [self.layer addSublayer:_tintLayer];
        _glossLayer = [CAGradientLayer layer];
        _glossLayer.startPoint = CGPointMake(0.08, 0); // ~115deg sheen (spec 3.4)
        _glossLayer.endPoint = CGPointMake(0.55, 1);
        _glossLayer.locations = @[@0, @0.26, @0.46];
        [self.layer addSublayer:_glossLayer];
        _shadeLayer = [CAGradientLayer layer];
        _shadeLayer.startPoint = CGPointMake(0.5, 0.55);
        _shadeLayer.endPoint = CGPointMake(0.5, 1);
        [self.layer addSublayer:_shadeLayer];
        _innerEdge = [CAShapeLayer layer];
        _innerEdge.fillColor = UIColor.clearColor.CGColor;
        _innerEdge.lineWidth = 1;
        [self.layer addSublayer:_innerEdge];
        _borderLayer = [CAGradientLayer layer];
        _borderLayer.startPoint = CGPointMake(0, 0); // 140deg rim (spec 3.3)
        _borderLayer.endPoint = CGPointMake(1, 1);
        _borderLayer.locations = @[@0, @0.28, @0.52, @0.78, @1];
        _borderMask = [CAShapeLayer layer];
        _borderMask.fillColor = UIColor.clearColor.CGColor;
        _borderMask.strokeColor = UIColor.whiteColor.CGColor;
        _borderMask.lineWidth = 1.0; // spec 3.3: 1pt, never hairline
        _borderLayer.mask = _borderMask;
        [self.layer addSublayer:_borderLayer];
        _lastLayoutBounds = CGRectNull;
        _lastLayoutRadius = -1;
        [self applyGlassTier];
        [self refreshGlassColors];
        NSNotificationCenter *nc = NSNotificationCenter.defaultCenter;
        [nc addObserver:self selector:@selector(glassTierMayHaveChanged)
                   name:HSGlassQualityChangedNotification object:nil];
        [nc addObserver:self selector:@selector(glassTierMayHaveChanged)
                   name:NSProcessInfoThermalStateDidChangeNotification
                 object:nil];
        [nc addObserver:self selector:@selector(glassTierMayHaveChanged)
                   name:NSProcessInfoPowerStateDidChangeNotification
                 object:nil];
        [nc addObserver:self selector:@selector(glassTierMayHaveChanged)
                   name:HSPerfModeChangedNotification object:nil];
        [nc addObserver:self selector:@selector(glassTierMayHaveChanged)
                   name:UIAccessibilityReduceTransparencyStatusDidChangeNotification
                 object:nil];
    }
    return self;
}
- (void)dealloc {
    [NSNotificationCenter.defaultCenter removeObserver:self];
}
// v3.4 tiering: the live backdrop blur is by far the most expensive
// part (offscreen pass per surface), vibrancy adds a second one.
// Balanced keeps blur+gloss+rim; lite drops blur entirely for a
// solid translucent fill + rim (also the Reduce Transparency look).
- (void)applyGlassTier {
    _tier = HSGlassTier();
    HSGlassParams g = hs_perf_glass_params((int)_tier);
    if (_realGlass && _tier < 2) {
        if (_blurView.effect == _fallbackEffect) {
            Class glassCls = NSClassFromString(@"UIGlassEffect");
            id effect = glassCls ? ((id (*)(id, SEL, NSInteger))
                objc_msgSend)([glassCls alloc],
                    @selector(initWithStyle:), 0) : nil;
            if (effect) _blurView.effect = effect;
        }
        // System glass supplies refraction/specular/rim itself;
        // our approximation layers would double up and muddy it.
        _blurView.hidden = NO;
        _vibrantView.hidden = YES;
        _tintLayer.hidden = YES;
        _shadeLayer.hidden = YES;
        _glossLayer.hidden = YES;
        _borderLayer.hidden = YES;
        _innerEdge.hidden = YES;
        self.backgroundColor = UIColor.clearColor;
        _lastLayoutBounds = CGRectNull;
        [self setNeedsLayout];
        return;
    }
    if (_realGlass && _tier >= 2) {
        // Lite tier / Reduce Transparency: solid readable fill,
        // no live refraction (accessibility + thermal budget).
        _blurView.effect = _fallbackEffect;
    }
    _blurView.hidden = !g.blur;
    _vibrantView.hidden = !g.vibrancy;
    _tintLayer.hidden = !g.tint;
    _shadeLayer.hidden = !g.shade;
    _glossLayer.hidden = !g.gloss;
    _innerEdge.hidden = !g.inner_edge;
    _lastLayoutBounds = CGRectNull; // force rim/shadow-path refresh
    [self setNeedsLayout];
}
- (void)glassTierMayHaveChanged {
    // Every surface observes five notifications and the perf-mode
    // one fires on every re-evaluation (changed or not); without
    // this gate each event forced a full relayout + colour rebuild
    // (~14 UIColor/gradient allocations) on every glass surface.
    // Tier unchanged => nothing visual can differ; appearance
    // changes arrive via traitCollectionDidChange instead.
    if (HSGlassTier() == _tier) return;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (HSGlassTier() == _tier) return;
        [self applyGlassTier];
        [self refreshGlassColors];
    });
}
- (void)setGlassRadius:(CGFloat)radius {
    _glassRadius = radius;
    self.layer.cornerRadius = radius;
    [self setNeedsLayout];
}
- (void)setPressed:(BOOL)pressed {
    if (_pressed == pressed) return;
    _pressed = pressed;
    if (_realGlass && _tier < 2) {
        // System glass interactive bloom under touch.
        id effect = _blurView.effect;
        if ([effect respondsToSelector:@selector(setIsInteractive:)])
            [effect setValue:@(pressed) forKey:@"isInteractive"];
        return;
    }
    // Glass under pressure: specular sheen blooms, rim brightens.
    [CATransaction begin];
    [CATransaction setAnimationDuration:UIAccessibilityIsReduceMotionEnabled() ? 0 : 0.16];
    // Opacity headroom reserved at rest (gloss .74 / tint .8, with
    // gradient alphas scaled up in refreshGlassColors so the resting
    // look is unchanged); pressed rises to 1.0 for a real bloom —
    // CALayer opacity >1 would just clamp (spec 3.5 gloss +.18).
    _glossLayer.opacity = pressed ? 1.0 : 0.74;
    _borderLayer.opacity = pressed ? 1.0 : 0.92;
    _tintLayer.opacity = pressed ? 1.0 : 0.8;
    [CATransaction commit];
}
- (void)refreshGlassColors {
    BOOL dark = self.traitCollection.userInterfaceStyle == UIUserInterfaceStyleDark;
    CGFloat boost = _pressed ? 1.0 : 0.92;
    _borderLayer.opacity = boost;
    _glossLayer.opacity = _pressed ? 1.0 : 0.74;
    _tintLayer.opacity = _pressed ? 1.0 : 0.8;
    // Host shadow follows spec 3.4/3.6 (dark black .22-.28, light
    // blue-grey, never pure black in light mode).
    // Lite tier: no blur, so the surface itself carries a solid
    // translucent fill (readable over any page, no offscreen pass).
    self.backgroundColor = _tier >= 2
        ? (dark ? [HSColor(@"16204A") colorWithAlphaComponent:0.92]
                : [UIColor colorWithWhite:1 alpha:0.88])
        : UIColor.clearColor;
    if (self.superview && _glassRadius > 0) {
        self.superview.layer.shadowColor = dark
            ? [UIColor colorWithWhite:0 alpha:(_glassRadius > 26 ? 0.28 : 0.22)].CGColor
            : [HSColor(@"26346E") colorWithAlphaComponent:0.16].CGColor;
        self.superview.layer.shadowOpacity = 1;
        // Smaller blur radius on lower tiers = cheaper shadow pass;
        // shadowPath (set in layoutSubviews) avoids alpha-mask
        // recomputation while scrolling/animating.
        self.superview.layer.shadowRadius =
            hs_perf_glass_params((int)_tier).shadow_radius;
    }
    if (dark) {
        // Spec 3.2 fill: white .20 -> .09 -> mint .07 -> cream .10,
        // plus a whisper of navy scrim so glass over a pure-white web
        // page keeps text readable (spec 3.6 fallback, G10).
        // Alphas pre-scaled by 1/0.8 (tint) and 1/0.74 (gloss) for
        // the pressed-bloom headroom; resting product = spec values
        // (fill .20/.09/.07/.10, gloss peak .34).
        _tintLayer.colors = @[(id)[UIColor colorWithWhite:1 alpha:0.25].CGColor,
                              (id)[UIColor colorWithWhite:1 alpha:0.11].CGColor,
                              (id)[HSColor(@"7FE7C4") colorWithAlphaComponent:0.09].CGColor,
                              (id)[HSColor(@"FFE9A8") colorWithAlphaComponent:0.125].CGColor];
        _glossLayer.colors = @[(id)[UIColor colorWithWhite:1 alpha:0.46].CGColor,
                               (id)[UIColor colorWithWhite:1 alpha:0.135].CGColor,
                               (id)[UIColor colorWithWhite:1 alpha:0].CGColor];
        _shadeLayer.colors = @[(id)[HSColor(@"0A0F24") colorWithAlphaComponent:0].CGColor,
                               (id)[HSColor(@"0A0F24") colorWithAlphaComponent:0.34].CGColor];
        // Spec 3.3 five-stop specular rim.
        _borderLayer.colors = @[(id)[UIColor colorWithWhite:1 alpha:0.95].CGColor,
                                (id)[UIColor colorWithWhite:1 alpha:0.38].CGColor,
                                (id)[UIColor colorWithWhite:1 alpha:0.08].CGColor,
                                (id)[HSColor(@"7FE7C4") colorWithAlphaComponent:0.45].CGColor,
                                (id)[HSColor(@"FFE9A8") colorWithAlphaComponent:0.75].CGColor];
        _innerEdge.strokeColor = [UIColor colorWithWhite:1 alpha:0.28].CGColor;
    } else {
        // Spec 3.6 light fill + rim alphas x0.8.
        // Same headroom scaling; resting product = spec 3.6 light
        // fill .72/.42/.20/.20, gloss peak .50.
        _tintLayer.colors = @[(id)[UIColor colorWithWhite:1 alpha:0.90].CGColor,
                              (id)[UIColor colorWithWhite:1 alpha:0.525].CGColor,
                              (id)[HSColor(@"7FE7C4") colorWithAlphaComponent:0.25].CGColor,
                              (id)[HSColor(@"FFE9A8") colorWithAlphaComponent:0.25].CGColor];
        _glossLayer.colors = @[(id)[UIColor colorWithWhite:1 alpha:0.68].CGColor,
                               (id)[UIColor colorWithWhite:1 alpha:0.19].CGColor,
                               (id)[UIColor colorWithWhite:1 alpha:0].CGColor];
        _shadeLayer.colors = @[(id)[HSColor(@"1B2447") colorWithAlphaComponent:0].CGColor,
                               (id)[HSColor(@"1B2447") colorWithAlphaComponent:0.10].CGColor];
        _borderLayer.colors = @[(id)[UIColor colorWithWhite:1 alpha:0.76].CGColor,
                                (id)[UIColor colorWithWhite:1 alpha:0.30].CGColor,
                                (id)[UIColor colorWithWhite:1 alpha:0.06].CGColor,
                                (id)[HSColor(@"7FE7C4") colorWithAlphaComponent:0.36].CGColor,
                                (id)[HSColor(@"FFE9A8") colorWithAlphaComponent:0.60].CGColor];
        _innerEdge.strokeColor = [UIColor colorWithWhite:1 alpha:0.60].CGColor;
    }
}
- (void)traitCollectionDidChange:(UITraitCollection *)previous {
    [super traitCollectionDidChange:previous];
    if (previous.userInterfaceStyle != self.traitCollection.userInterfaceStyle) {
        [self refreshGlassColors];
    }
}
- (void)didMoveToSuperview {
    [super didMoveToSuperview];
    // Now the host exists: paint its shadow for the current appearance
    // (light = blue-grey, never pure black; spec 3.6).
    if (self.superview) [self refreshGlassColors];
}
- (void)layoutSubviews {
    [super layoutSubviews];
    CGRect b = self.bounds;
    // v3.4: layout passes are frequent (scroll, rotation, keyboard);
    // only rebuild rim paths / shadow path when geometry changed.
    BOOL geometryChanged = !CGRectEqualToRect(b, _lastLayoutBounds) ||
                           _glassRadius != _lastLayoutRadius;
    if (!geometryChanged) return;
    _lastLayoutBounds = b;
    _lastLayoutRadius = _glassRadius;
    _blurView.frame = b;
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    _tintLayer.frame = b;
    _glossLayer.frame = b;
    _shadeLayer.frame = b;
    _borderLayer.frame = b;
    CGFloat r = MIN(_glassRadius, MIN(b.size.width, b.size.height) / 2);
    if (b.size.width > 2 && b.size.height > 2 && _glassRadius > 0) {
        _borderMask.path = [UIBezierPath bezierPathWithRoundedRect:
            CGRectInset(b, 0.6, 0.6) cornerRadius:MAX(0, r - 0.6)].CGPath;
        _innerEdge.path = [UIBezierPath bezierPathWithRoundedRect:
            CGRectInset(b, 1.8, 1.8) cornerRadius:MAX(0, r - 1.8)].CGPath;
        _borderLayer.hidden = (_realGlass && _tier < 2);
        _innerEdge.hidden = (_realGlass && _tier < 2);
    } else {
        _borderLayer.hidden = YES; // full-bleed glass (log page): no rim
        _innerEdge.hidden = YES;
    }
    if (_tier >= 2) _innerEdge.hidden = YES;
    [CATransaction commit];
    // Explicit shadow path on the host: Core Animation can then
    // render the shadow without an offscreen alpha-mask pass over
    // the whole subtree on every frame.
    if (self.superview && _glassRadius > 0 &&
        b.size.width > 2 && b.size.height > 2) {
        self.superview.layer.shadowPath =
            [UIBezierPath bezierPathWithRoundedRect:b
                                       cornerRadius:r].CGPath;
    }
}
@end

// Install glass as host's background (below content added after this
// call). Host keeps its own interaction and gains a soft shadow; the
// glass surface clips itself, so the host must NOT mask to bounds
// (that would kill the shadow). Content frames are inset by design.
static void HSInstallGlassBackground(UIView *host, CGFloat radius,
                                     UIBlurEffectStyle style) {
    host.backgroundColor = UIColor.clearColor;
    host.layer.cornerRadius = radius;
    host.layer.cornerCurve = kCACornerCurveContinuous;
    host.layer.masksToBounds = NO;
    if (radius > 0) {
        host.layer.shadowColor =
            [UIColor colorWithWhite:0 alpha:0.22].CGColor;
        host.layer.shadowOpacity = 1;
        host.layer.shadowRadius =
            hs_perf_glass_params((int)HSGlassTier()).shadow_radius;
        host.layer.shadowOffset = CGSizeMake(0, 12);
    }
    HSGlassSurfaceView *glass =
        [[HSGlassSurfaceView alloc] initWithRadius:radius style:style];
    glass.frame = host.bounds;
    glass.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                             UIViewAutoresizingFlexibleHeight;
    glass.tag = 9101;
    [host insertSubview:glass atIndex:0];
    [glass refreshGlassColors]; // host shadow per appearance, not the black default above
}
// Press feedback for glass hosts that are controls (import option
// cards): bloom the glass + 0.96 squash, spring back on release.
static void HSGlassSetPressed(UIView *host, BOOL pressed) {
    HSGlassSurfaceView *glass = [host viewWithTag:9101];
    if ([glass isKindOfClass:HSGlassSurfaceView.class]) glass.pressed = pressed;
}

// v3.3 page background: design-system gradient (dark navy / mist
// blue-white), trait-aware. Non-interactive, always behind content.
@interface HSGradientBackgroundView : UIView
@end
@implementation HSGradientBackgroundView {
    CAGradientLayer *_gradient;
    CAGradientLayer *_glow;  // blue glow, top-right (spec 1.1)
    CAGradientLayer *_glow2; // mint glow, bottom-left
    CGRect _lastBounds;
}
- (instancetype)initWithFrame:(CGRect)frame {
    if ((self = [super initWithFrame:frame])) {
        self.userInteractionEnabled = NO;
        self.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                UIViewAutoresizingFlexibleHeight;
        _gradient = [CAGradientLayer layer];
        _gradient.startPoint = CGPointMake(0.18, 0); // ~165deg
        _gradient.endPoint = CGPointMake(0.82, 1);
        [self.layer addSublayer:_gradient];
        _glow = [CAGradientLayer layer];
        _glow.type = kCAGradientLayerRadial;
        _glow.startPoint = CGPointMake(0.92, 0.02);
        _glow.endPoint = CGPointMake(0.25, 0.55);
        [self.layer addSublayer:_glow];
        _glow2 = [CAGradientLayer layer];
        _glow2.type = kCAGradientLayerRadial;
        _glow2.startPoint = CGPointMake(0.05, 0.98);
        _glow2.endPoint = CGPointMake(0.72, 0.45);
        [self.layer addSublayer:_glow2];
        // v3.4: radial glows are full-screen gradient fills; drop
        // the second one on balanced, both on lite. Follows the
        // effective performance mode live (thermal downgrade /
        // recovery / Settings switch), not just at creation.
        [self applyGlowTier];
        _lastBounds = CGRectNull;
        [self refreshColors];
        NSNotificationCenter *nc = NSNotificationCenter.defaultCenter;
        [nc addObserver:self selector:@selector(applyGlowTier)
                   name:HSPerfModeChangedNotification object:nil];
        [nc addObserver:self selector:@selector(applyGlowTier)
                   name:HSGlassQualityChangedNotification object:nil];
    }
    return self;
}
- (void)dealloc {
    [NSNotificationCenter.defaultCenter removeObserver:self];
}
- (void)applyGlowTier {
    NSInteger tier = HSGlassTier();
    _glow.hidden = tier >= 2;
    _glow2.hidden = tier >= 1;
}
- (void)refreshColors {
    BOOL dark = self.traitCollection.userInterfaceStyle == UIUserInterfaceStyleDark;
    if (dark) {
        _gradient.colors = @[(id)HSColor(@"0A0F24").CGColor,
                             (id)HSColor(@"16204A").CGColor];
        _glow.colors = @[(id)[HSColor(@"2A3B8F") colorWithAlphaComponent:0.55].CGColor,
                         (id)[HSColor(@"2A3B8F") colorWithAlphaComponent:0].CGColor];
        _glow2.colors = @[(id)[HSColor(@"0E4D42") colorWithAlphaComponent:0.50].CGColor,
                          (id)[HSColor(@"0E4D42") colorWithAlphaComponent:0].CGColor];
    } else {
        _gradient.colors = @[(id)HSColor(@"F4F7FF").CGColor,
                             (id)HSColor(@"E8EEFC").CGColor];
        _glow.colors = @[(id)[HSColor(@"C9D8FF") colorWithAlphaComponent:0.65].CGColor,
                         (id)[HSColor(@"C9D8FF") colorWithAlphaComponent:0].CGColor];
        _glow2.colors = @[(id)[HSColor(@"BDEEDB") colorWithAlphaComponent:0.60].CGColor,
                          (id)[HSColor(@"BDEEDB") colorWithAlphaComponent:0].CGColor];
    }
}
- (void)traitCollectionDidChange:(UITraitCollection *)previous {
    [super traitCollectionDidChange:previous];
    if (previous.userInterfaceStyle != self.traitCollection.userInterfaceStyle) {
        [self refreshColors];
    }
}
- (void)layoutSubviews {
    [super layoutSubviews];
    if (CGRectEqualToRect(self.bounds, _lastBounds)) return;
    _lastBounds = self.bounds;
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    _gradient.frame = self.bounds;
    _glow.frame = self.bounds;
    _glow2.frame = self.bounds;
    [CATransaction commit];
}
@end
static void HSInstallGradientBackground(UIView *host) {
    HSGradientBackgroundView *bg =
        [[HSGradientBackgroundView alloc] initWithFrame:host.bounds];
    [host insertSubview:bg atIndex:0];
}
// Sheet entrance: fade + rise 12pt, spring-settled; respects the
// Reduce Motion setting (plain fade only).
static void HSAnimateEntrance(UIView *view) {
    if (UIAccessibilityIsReduceMotionEnabled()) {
        view.alpha = 0;
        [UIView animateWithDuration:0.18 animations:^{ view.alpha = 1; }];
        return;
    }
    view.alpha = 0;
    view.transform = CGAffineTransformMakeTranslation(0, 12);
    [UIView animateWithDuration:0.45 delay:0
         usingSpringWithDamping:0.82 initialSpringVelocity:0.4
                        options:UIViewAnimationOptionCurveEaseOut
                     animations:^{
        view.alpha = 1;
        view.transform = CGAffineTransformIdentity;
    } completion:nil];
}
// Star breathing: gentle scale + float loop for the dock handle star.
// No-op under Reduce Motion. Safe to call repeatedly (keyed anim).
static void HSStartStarBreathing(UIView *star) {
    if (UIAccessibilityIsReduceMotionEnabled()) return;
    // Saver (incl. thermal downgrade) and lite glass: no
    // perpetual animation at all.
    if (!HSPerfCurrentParams().perpetual_animations ||
        HSGlassTier() >= 2) {
        [star.layer removeAnimationForKey:@"hsBreath"];
        return;
    }
    if ([star.layer animationForKey:@"hsBreath"]) return;
    CABasicAnimation *scale = [CABasicAnimation animationWithKeyPath:@"transform.scale"];
    scale.fromValue = @1.0;
    scale.toValue = @1.03; // spec 3.5
    CABasicAnimation *floatY = [CABasicAnimation animationWithKeyPath:@"transform.translation.y"];
    floatY.fromValue = @(-2.0);
    floatY.toValue = @(2.0);
    CAAnimationGroup *group = [CAAnimationGroup animation];
    group.animations = @[scale, floatY];
    group.duration = 1.6; // one-way; autoreverse = spec 3.5 full 3.2s cycle
    group.autoreverses = YES;
    group.repeatCount = HUGE_VALF;
    group.timingFunction = [CAMediaTimingFunction
        functionWithName:kCAMediaTimingFunctionEaseInEaseOut];
    HSApplyAnimationFrameRate(group);
    [star.layer addAnimation:group forKey:@"hsBreath"];
}


#pragma mark - MIME + charset sniffing

static NSString *MIMETypeForPath(NSString *path) {
    NSString *ext = path.pathExtension.lowercaseString;
    static NSDictionary<NSString *, NSString *> *map;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        map = @{
            @"html": @"text/html", @"htm": @"text/html", @"xhtml": @"application/xhtml+xml",
            @"css": @"text/css", @"js": @"text/javascript", @"mjs": @"text/javascript",
            @"json": @"application/json", @"map": @"application/json",
            @"txt": @"text/plain", @"md": @"text/plain", @"csv": @"text/csv",
            @"xml": @"application/xml", @"svg": @"image/svg+xml",
            @"png": @"image/png", @"jpg": @"image/jpeg", @"jpeg": @"image/jpeg",
            @"gif": @"image/gif", @"webp": @"image/webp", @"avif": @"image/avif",
            @"ico": @"image/x-icon", @"bmp": @"image/bmp", @"heic": @"image/heic",
            @"heif": @"image/heif", @"cur": @"image/x-icon", @"tiff": @"image/tiff",
            @"mp4": @"video/mp4", @"m4v": @"video/x-m4v", @"mov": @"video/quicktime",
            @"webm": @"video/webm", @"mkv": @"video/x-matroska",
            @"m3u8": @"application/vnd.apple.mpegurl", @"ts": @"video/mp2t",
            @"mp3": @"audio/mpeg", @"m4a": @"audio/mp4", @"aac": @"audio/aac",
            @"wav": @"audio/wav", @"ogg": @"audio/ogg", @"opus": @"audio/opus",
            @"flac": @"audio/flac", @"vtt": @"text/vtt", @"srt": @"application/x-subrip",
            @"woff": @"font/woff", @"woff2": @"font/woff2",
            @"ttf": @"font/ttf", @"otf": @"font/otf",
            @"pdf": @"application/pdf", @"wasm": @"application/wasm",
            @"glb": @"model/gltf-binary", @"gltf": @"model/gltf+json",
            @"zip": @"application/zip", @"gz": @"application/gzip",
            @"webmanifest": @"application/manifest+json",
            @"cjs": @"text/javascript", @"jfif": @"image/jpeg",
            @"tif": @"image/tiff", @"ogv": @"video/ogg",
            @"oga": @"audio/ogg", @"mid": @"audio/midi",
            @"midi": @"audio/midi", @"aif": @"audio/aiff",
            @"caf": @"audio/x-caf", @"3gp": @"video/3gpp",
            @"yaml": @"application/yaml", @"yml": @"application/yaml",
            @"ics": @"text/calendar", @"vcf": @"text/vcard",
            @"epub": @"application/epub+zip",
            @"usdz": @"model/vnd.usdz+zip", @"shtml": @"text/html",
            @"ktx2": @"image/ktx2",
            @"docx": @"application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            @"xlsx": @"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            @"pptx": @"application/vnd.openxmlformats-officedocument.presentationml.presentation",
        };
    });
    return map[ext] ?: @"application/octet-stream";
}

// Decide charset for text files without forcing utf-8 over a GBK page:
// BOM > declared meta/@charset > valid-UTF8 sniff > gb18030 fallback.
static NSString *HSCharsetForFile(NSString *path, NSString *mime) {
    if (![mime hasPrefix:@"text/"] && ![mime isEqualToString:@"application/json"] &&
        ![mime isEqualToString:@"application/xml"] &&
        ![mime isEqualToString:@"image/svg+xml"]) return nil;
    NSFileHandle *h = [NSFileHandle fileHandleForReadingAtPath:path];
    if (!h) return nil;
    NSData *head = [h readDataOfLength:4096];
    [h closeFile];
    const unsigned char *b = head.bytes;
    if (head.length >= 3 && b[0] == 0xEF && b[1] == 0xBB && b[2] == 0xBF) return @"utf-8";
    if (head.length >= 2 && ((b[0] == 0xFF && b[1] == 0xFE) ||
                             (b[0] == 0xFE && b[1] == 0xFF))) return @"utf-16";
    NSString *latin = [[NSString alloc] initWithData:head
                                            encoding:NSISOLatin1StringEncoding];
    static NSRegularExpression *re;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        re = [NSRegularExpression
            regularExpressionWithPattern:@"charset\\s*=\\s*[\"']?([A-Za-z0-9._-]+)"
                                 options:NSRegularExpressionCaseInsensitive
                                   error:nil];
    });
    NSTextCheckingResult *m = [re firstMatchInString:latin options:0
                                               range:NSMakeRange(0, latin.length)];
    if (m && m.numberOfRanges > 1) {
        NSString *declared = [[latin substringWithRange:[m rangeAtIndex:1]] lowercaseString];
        if ([declared isEqualToString:@"gb2312"] || [declared isEqualToString:@"gbk"] ||
            [declared isEqualToString:@"gb18030"]) return @"gb18030";
        return declared;
    }
    if ([[NSString alloc] initWithData:head encoding:NSUTF8StringEncoding]) return @"utf-8";
    return @"gb18030";
}
// Charset sniffing re-reads the file head + runs a regex on every
// text response; cache by path+ETag (size+mtime from the attrs the
// caller already fetched). Bounded; nil charset cached as "".
static NSString *HSCharsetForFileCached(NSString *path, NSString *mime,
                                        NSString *etag) {
    static NSCache<NSString *, NSString *> *cache;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        cache = [[NSCache alloc] init];
        cache.countLimit = 256;
    });
    NSString *key = [NSString stringWithFormat:@"%@|%@", path, etag];
    NSString *hit = [cache objectForKey:key];
    if (hit) return hit.length ? hit : nil;
    NSString *charset = HSCharsetForFile(path, mime);
    [cache setObject:charset ?: @"" forKey:key];
    return charset;
}

// Import content sniffing (WeChat compatibility): files forwarded
// through WeChat/QQ "open in other app" often arrive with the
// extension lost, a temp name (mmexport<timestamp>), or a doubled
// extension (file.html.1), so the import pipeline must not rely on
// the extension alone. Returns @"zip" for ZIP magic (PK\x03\x04 /
// empty-archive PK\x05\x06 / spanned PK\x07\x08 -- a .stardock or
// .htmlshell package is a ZIP, and its root manifest.json is then
// recognized after extraction exactly as before), @"html" for
// HTML-looking content, or nil when neither matches.
// Streaming SHA-256 of a downloaded file (deep-link catalog imports
// carry &sha256=; the bytes are re-downloaded natively and must match
// before anything is imported -- the web page's own check does not
// count, the package could be swapped between the two downloads).
static NSString *HSFileSHA256Hex(NSString *path) {
    NSFileHandle *h = [NSFileHandle fileHandleForReadingAtPath:path];
    if (!h) return nil;
    CC_SHA256_CTX ctx;
    CC_SHA256_Init(&ctx);
    @try {
        for (;;) {
            @autoreleasepool {
                NSData *chunk = [h readDataOfLength:1024 * 1024];
                if (!chunk.length) break;
                CC_SHA256_Update(&ctx, chunk.bytes, (CC_LONG)chunk.length);
            }
        }
    } @catch (NSException *e) {
        [h closeFile];
        return nil;
    }
    [h closeFile];
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256_Final(digest, &ctx);
    NSMutableString *hex =
        [NSMutableString stringWithCapacity:CC_SHA256_DIGEST_LENGTH * 2];
    for (int i = 0; i < CC_SHA256_DIGEST_LENGTH; i++)
        [hex appendFormat:@"%02x", digest[i]];
    return hex;
}
static NSString *HSImportSniffedKindAtPath(NSString *path) {
    if (!path.length) return nil;
    NSFileHandle *h = [NSFileHandle fileHandleForReadingAtPath:path];
    if (!h) return nil;
    NSData *head = [h readDataOfLength:8192];
    [h closeFile];
    const unsigned char *b = head.bytes;
    if (head.length >= 4 && b[0] == 'P' && b[1] == 'K' &&
        ((b[2] == 0x03 && b[3] == 0x04) ||
         (b[2] == 0x05 && b[3] == 0x06) ||
         (b[2] == 0x07 && b[3] == 0x08)))
        return @"zip";
    NSString *text = nil;
    if (head.length >= 2 && b[0] == 0xFF && b[1] == 0xFE)
        text = [[NSString alloc] initWithData:head
                                     encoding:NSUTF16LittleEndianStringEncoding];
    else if (head.length >= 2 && b[0] == 0xFE && b[1] == 0xFF)
        text = [[NSString alloc] initWithData:head
                                     encoding:NSUTF16BigEndianStringEncoding];
    if (!text)
        text = [[NSString alloc] initWithData:head
                                     encoding:NSISOLatin1StringEncoding];
    if (!text.length) return nil;
    NSMutableCharacterSet *trimSet =
        [NSCharacterSet.whitespaceAndNewlineCharacterSet mutableCopy];
    [trimSet addCharactersInString:
        [NSString stringWithFormat:@"%C", (unichar)0xFEFF]];
    NSString *trimmed = [text stringByTrimmingCharactersInSet:trimSet];
    // A real page/fragment starts with a tag; plain text that merely
    // mentions markup later is not imported as HTML.
    if (![trimmed hasPrefix:@"<"]) return nil;
    NSString *lower = trimmed.lowercaseString;
    for (NSString *marker in @[@"<!doctype html", @"<html", @"<head",
             @"<body", @"<meta", @"<title", @"<script", @"<style",
             @"<link", @"<div", @"<main", @"<section", @"<article",
             @"<canvas", @"<svg", @"<form", @"<table", @"<ul", @"<ol",
             @"<p>", @"<p ", @"<a ", @"<h1", @"<button", @"<input",
             @"<!--"]) {
        if ([lower containsString:marker]) return @"html";
    }
    return nil;
}
// Suggested new-profile name from an import file name: strip the
// extension chain (site.stardock, page.html.1, pack.zip.tmp) and
// drop names that carry no meaning (index/download/mmexport<ts>/
// tmp...) so the field stays blank for auto-naming / package
// manifest name adoption instead of pre-filling junk.
static NSString *HSSuggestedProfileNameForFileName(NSString *fileName) {
    NSString *name = [fileName.lastPathComponent
        stringByRemovingPercentEncoding] ?: fileName.lastPathComponent;
    NSSet<NSString *> *stripExts = [NSSet setWithArray:
        @[@"html", @"htm", @"xhtml", @"zip", @"stardock", @"htmlshell",
          @"tmp", @"part", @"partial", @"download", @"crdownload",
          @"dat", @"bin", @"txt"]];
    while (name.pathExtension.length) {
        NSString *ext = name.pathExtension.lowercaseString;
        BOOL numeric = [ext rangeOfCharacterFromSet:
            NSCharacterSet.decimalDigitCharacterSet.invertedSet].location ==
            NSNotFound;
        if (!numeric && ![stripExts containsObject:ext]) break;
        name = name.stringByDeletingPathExtension;
    }
    name = [name stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceAndNewlineCharacterSet];
    NSString *lower = name.lowercaseString;
    if (!name.length || [lower isEqualToString:@"index"] ||
        [lower isEqualToString:@"main"] ||
        [lower isEqualToString:@"download"] ||
        [lower isEqualToString:@"file"] ||
        [lower hasPrefix:@"mmexport"] || [lower hasPrefix:@"tmp"] ||
        [lower hasPrefix:@"temp"])
        return @"";
    return HSSanitizedDisplayString(name, 60);
}
// Suggested new-profile name from inline deep-link HTML: its
// <title>, or @"" when there is none.
static NSString *HSSuggestedProfileNameForHTMLText(NSString *html) {
    if (!html.length) return @"";
    static NSRegularExpression *re;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        re = [NSRegularExpression
            regularExpressionWithPattern:@"<title[^>]*>([^<]{1,120})</title>"
                                 options:NSRegularExpressionCaseInsensitive
                                   error:nil];
    });
    NSString *head = html.length > 65536
        ? [html substringToIndex:65536] : html;
    NSTextCheckingResult *m = [re firstMatchInString:head options:0
                                               range:NSMakeRange(0, head.length)];
    if (!m || m.numberOfRanges < 2) return @"";
    return HSSanitizedDisplayString(
        [head substringWithRange:[m rangeAtIndex:1]], 60) ?: @"";
}

#pragma mark - Scheme handler (app://p-<profile>/)

@interface LocalSchemeHandler : NSObject <WKURLSchemeHandler>
@property (nonatomic, copy) NSString *rootDirectory;
@property (nonatomic, copy) NSString *expectedHost;
@property (nonatomic, copy) NSString *guideToken;     // non-nil => guide page mode
@property (nonatomic, copy) NSString *guideProfileName;
@property (nonatomic, assign) BOOL guideHasSite; // exited-to-home with a site
@property (nonatomic, assign) BOOL guideSuspended; // page suspended, one-tap resume
@property (nonatomic, assign) BOOL spaFallback;
@property (nonatomic, assign) BOOL crossOriginIsolation;
@end

@implementation LocalSchemeHandler {
    NSMutableSet<NSValue *> *_stoppedTasks;
    dispatch_queue_t _queue;
    NSCondition *_serveGate;
    NSInteger _inFlight;
    // Hot-path caches (all keyed/validated, security checks below
    // still run per request): resolved root directory, guide-page
    // template. Guarded by @synchronized(self).
    NSString *_cachedRoot;
    NSString *_cachedRootReal;
    NSString *_guideTemplateKey;
    NSString *_guideTemplate;
    // L1 body cache: small static assets (the bulk of app://
    // traffic) served from memory on repeat loads. Keyed by
    // resolved path + ETag (size+mtime), and only consulted after
    // the full per-request host/path/symlink checks + fresh stat
    // below, so a changed or swapped file can never be served
    // stale. Per-handler instance = per-profile isolation.
    // NSCache evicts under memory pressure; cost budget follows
    // the effective performance mode.
    NSCache<NSString *, NSData *> *_bodyCache;
}
- (instancetype)init {
    if ((self = [super init])) {
        _stoppedTasks = [NSMutableSet set];
        // User-initiated QoS: these bytes are what the page is
        // waiting on to render. Concurrency is capped by the
        // semaphore below so a page fetching hundreds of assets
        // cannot spawn unbounded threads / thrash flash IO.
        dispatch_queue_attr_t attr = dispatch_queue_attr_make_with_qos_class(
            DISPATCH_QUEUE_CONCURRENT, QOS_CLASS_USER_INITIATED, 0);
        _queue = dispatch_queue_create("shell.scheme", attr);
        _serveGate = [[NSCondition alloc] init];
        _bodyCache = [[NSCache alloc] init];
        _bodyCache.name = @"shell.scheme.body";
    }
    return self;
}
- (BOOL)isStopped:(id<WKURLSchemeTask>)task {
    @synchronized (_stoppedTasks) {
        return [_stoppedTasks containsObject:[NSValue valueWithNonretainedObject:task]];
    }
}
- (void)webView:(WKWebView *)webView stopURLSchemeTask:(id<WKURLSchemeTask>)task {
    @synchronized (_stoppedTasks) {
        [_stoppedTasks addObject:[NSValue valueWithNonretainedObject:task]];
    }
}
- (void)respond:(id<WKURLSchemeTask>)task url:(NSURL *)url status:(NSInteger)status
        headers:(NSDictionary *)headers body:(NSData *)body {
    if ([self isStopped:task]) return;
    NSMutableDictionary *h = [headers mutableCopy];
    if (!h[@"Content-Length"]) h[@"Content-Length"] = @(body.length).stringValue;
    NSHTTPURLResponse *response = [[NSHTTPURLResponse alloc]
        initWithURL:url statusCode:status HTTPVersion:@"HTTP/1.1" headerFields:h];
    @try {
        [task didReceiveResponse:response];
        if (body.length) [task didReceiveData:body];
        [task didFinish];
    } @catch (NSException *e) {
        HSLog(@"scheme respond exception: %@", e.reason);
    }
}
- (void)webView:(WKWebView *)webView startURLSchemeTask:(id<WKURLSchemeTask>)task {
    // Serve off the main thread; large files must not jank the UI.
    // In-flight serves are capped per performance mode (saver
    // trades a little parallelism for IO/thermal headroom);
    // excess tasks wait on the queue, never dropped.
    dispatch_async(_queue, ^{
        // Gate on the mode's in-flight cap; re-read per wakeup so
        // a thermal downgrade tightens the cap for queued tasks.
        [self->_serveGate lock];
        while (self->_inFlight >=
               HSPerfCurrentParams().scheme_max_concurrent)
            [self->_serveGate wait];
        self->_inFlight++;
        [self->_serveGate unlock];
        @autoreleasepool { [self serveTask:task]; }
        [self->_serveGate lock];
        self->_inFlight--;
        [self->_serveGate broadcast];
        [self->_serveGate unlock];
    });
}
- (void)serveTask:(id<WKURLSchemeTask>)task {
    NSURL *url = task.request.URL;
    NSString *method = task.request.HTTPMethod.uppercaseString ?: @"GET";
    // Host must be this profile's origin; cross-profile reads are refused.
    // An explicit port is a different origin (app://host:port), never
    // the profile origin: the port must be nil. Subresource reads stay
    // a plain 403 (isolation), but a document navigation that lands
    // here (restored history, a copied app:// link, a page linking to
    // another profile's origin) must never be a bare-text dead page:
    // serve a friendly page with a way back. Main-frame navigations
    // to another existing profile are normally intercepted earlier
    // in decidePolicyForNavigationAction and aligned by switching
    // profiles; this page is the safety net for every other path
    // (popups, back/forward restore, unknown/deleted profiles).
    if (url.port != nil ||
        (self.expectedHost.length &&
         ![url.host.lowercaseString isEqualToString:self.expectedHost.lowercaseString])) {
        NSString *dest = [task.request
            valueForHTTPHeaderField:@"Sec-Fetch-Dest"];
        NSString *accept = [task.request
            valueForHTTPHeaderField:@"Accept"] ?: @"";
        BOOL documentLike = [dest isEqualToString:@"document"] ||
            [dest isEqualToString:@"iframe"] ||
            [accept containsString:@"text/html"];
        if (documentLike && self.expectedHost.length) {
            NSString *home = [NSString stringWithFormat:
                @"app://%@/index.html?__sd_home=1",
                self.expectedHost.lowercaseString];
            NSString *site = [NSString stringWithFormat:
                @"app://%@/index.html?__sd_site=1",
                self.expectedHost.lowercaseString];
            NSString *html = [NSString stringWithFormat:
                NSLocalizedString(@"<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>这个页面属于另一个配置</title><style>body{font-family:-apple-system,sans-serif;background:#0b0d14;color:#f2ead2;display:flex;flex-direction:column;align-items:center;justify-content:center;min-height:100dvh;margin:0;padding:24px;text-align:center}h1{font-size:22px}p{color:#b9c0d8;font-size:14px;line-height:1.6;word-break:break-all}a{display:inline-block;margin:8px;padding:12px 22px;border-radius:14px;border:1px solid rgba(255,255,255,.2);background:rgba(255,255,255,.07);color:#f2ead2;font-size:15px;text-decoration:none}</style></head><body><h1>这个页面属于另一个配置</h1><p>它不在当前配置里（可能已被删除，或链接来自另一个配置）。你的站点和数据都还在，从下面回去即可。</p><div><a href=\"%@\" target=\"_top\">返回主界面</a><a href=\"%@\" target=\"_top\">回当前站点首页</a></div></body></html>", nil),
                home, site];
            [self respond:task url:url status:403
                  headers:@{@"Content-Type": @"text/html; charset=utf-8"}
                     body:[html dataUsingEncoding:NSUTF8StringEncoding]];
        } else {
            [self respond:task url:url status:403
                  headers:@{@"Content-Type": @"text/plain; charset=utf-8"}
                     body:[NSLocalizedString(@"403 已拒绝：跨配置访问", nil) dataUsingEncoding:NSUTF8StringEncoding]];
        }
        return;
    }
    // CORS / cross-site subresources: only this profile's own local
    // origin is ever reflected in Access-Control-Allow-Origin. A
    // non-local Origin, or a cross-site subresource/iframe fetch
    // (Sec-Fetch), is refused outright so a remote page cannot read
    // or embed profile files; a cross-site top-level document
    // navigation (the user opening the site) stays allowed.
    NSString *requestOrigin =
        [task.request valueForHTTPHeaderField:@"Origin"];
    NSString *localOrigin = self.expectedHost.length
        ? [NSString stringWithFormat:@"app://%@",
              self.expectedHost.lowercaseString] : nil;
    BOOL originIsLocal = localOrigin && requestOrigin &&
        [requestOrigin.lowercaseString isEqualToString:localOrigin];
    NSString *secFetchSite =
        [task.request valueForHTTPHeaderField:@"Sec-Fetch-Site"];
    NSString *secFetchDest =
        [task.request valueForHTTPHeaderField:@"Sec-Fetch-Dest"];
    BOOL crossSite = (requestOrigin.length &&
            ![requestOrigin isEqualToString:@"null"] && !originIsLocal) ||
        ([secFetchSite isEqualToString:@"cross-site"] &&
         ![secFetchDest isEqualToString:@"document"]);
    if (crossSite) {
        [self respond:task url:url status:403
              headers:@{@"Content-Type": @"text/plain; charset=utf-8"}
                 body:[NSLocalizedString(@"403 已拒绝：跨站访问", nil) dataUsingEncoding:NSUTF8StringEncoding]];
        return;
    }
    if ([method isEqualToString:@"OPTIONS"]) {
        NSMutableDictionary *cors = [NSMutableDictionary dictionary];
        if (originIsLocal) {
            cors[@"Access-Control-Allow-Origin"] = localOrigin;
            cors[@"Access-Control-Allow-Methods"] =
                @"GET, HEAD, POST, OPTIONS";
            cors[@"Access-Control-Allow-Headers"] = @"*";
            cors[@"Access-Control-Max-Age"] = @"86400";
            cors[@"Vary"] = @"Origin";
        }
        [self respond:task url:url status:204 headers:cors body:nil];
        return;
    }
    NSString *relativePath = url.path ?: @"/";
    relativePath = [relativePath stringByRemovingPercentEncoding] ?: relativePath;
    if (relativePath.length == 0) relativePath = @"/";

    NSString *root = [self.rootDirectory stringByStandardizingPath];
    // Resolving the root's symlinks is several syscalls and the
    // root only changes on profile switch; cache it. The per-file
    // symlink-escape check below still runs on every request.
    NSString *rootReal = nil;
    @synchronized (self) {
        if ([_cachedRoot isEqualToString:root])
            rootReal = _cachedRootReal;
    }
    if (!rootReal) {
        rootReal = [root stringByResolvingSymlinksInPath];
        @synchronized (self) {
            _cachedRoot = root;
            _cachedRootReal = rootReal;
        }
    }
    NSString *filePath = [[root stringByAppendingPathComponent:relativePath]
        stringByStandardizingPath];
    NSFileManager *fm = NSFileManager.defaultManager;
    BOOL isDirectory = NO;
    BOOL insideRoot = [filePath isEqualToString:root] ||
                      [filePath hasPrefix:[root stringByAppendingString:@"/"]];
    BOOL exists = insideRoot && [fm fileExistsAtPath:filePath isDirectory:&isDirectory];

    // Directory without trailing slash -> 301 so relative paths resolve.
    if (exists && isDirectory && ![relativePath hasSuffix:@"/"]) {
        NSString *location = [relativePath stringByAppendingString:@"/"];
        if (url.query.length) location = [location stringByAppendingFormat:@"?%@", url.query];
        NSString *encoded = [location stringByAddingPercentEncodingWithAllowedCharacters:
            [NSCharacterSet URLPathAllowedCharacterSet]];
        [self respond:task url:url status:301
              headers:@{@"Location": encoded ?: location,
                        @"Content-Type": @"text/plain; charset=utf-8"}
                 body:nil];
        return;
    }
    if (exists && isDirectory) {
        filePath = [filePath stringByAppendingPathComponent:@"index.html"];
        exists = [fm fileExistsAtPath:filePath isDirectory:&isDirectory] && !isDirectory;
    }
    if ([relativePath isEqualToString:@"/"]) {
        filePath = [root stringByAppendingPathComponent:@"index.html"];
        exists = [fm fileExistsAtPath:filePath isDirectory:&isDirectory] && !isDirectory;
    }
    // Symlink escape guard: resolved path must stay under resolved root.
    if (exists) {
        NSString *real = [filePath stringByResolvingSymlinksInPath];
        if (![real isEqualToString:rootReal] &&
            ![real hasPrefix:[rootReal stringByAppendingString:@"/"]]) {
            [self respond:task url:url status:403
                  headers:@{@"Content-Type": @"text/plain; charset=utf-8"}
                     body:[NSLocalizedString(@"403 已拒绝：路径超出站点目录", nil) dataUsingEncoding:NSUTF8StringEncoding]];
            return;
        }
        filePath = real;
    }
    if (!exists) {
        // SPA fallback: extensionless navigation -> index.html.
        NSString *accept = [task.request valueForHTTPHeaderField:@"Accept"] ?: @"";
        BOOL navigationLike = [accept containsString:@"text/html"];
        if (self.spaFallback && navigationLike &&
            relativePath.pathExtension.length == 0 &&
            ![relativePath hasPrefix:@"/api/"]) {
            NSString *indexPath = [root stringByAppendingPathComponent:@"index.html"];
            // Same symlink-escape check as the direct path: an
            // index.html symlink pointing outside the site must
            // not be served through the fallback either.
            NSString *real = [indexPath stringByResolvingSymlinksInPath];
            if ([fm fileExistsAtPath:indexPath] &&
                ([real isEqualToString:rootReal] ||
                 [real hasPrefix:[rootReal stringByAppendingString:@"/"]])) {
                filePath = real;
                exists = YES;
            }
        }
    }
    if (!exists) {
        NSString *accept = [task.request valueForHTTPHeaderField:@"Accept"] ?: @"";
        if ([accept containsString:@"text/html"]) {
            NSString *html = [NSString stringWithFormat:
                NSLocalizedString(@"<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>找不到页面</title><style>body{font-family:-apple-system,sans-serif;background:#0b0d14;color:#f2ead2;display:flex;flex-direction:column;align-items:center;justify-content:center;min-height:100dvh;margin:0;padding:24px;text-align:center}h1{font-size:22px}p{color:#b9c0d8;font-size:14px;word-break:break-all}button{margin:8px;padding:12px 22px;border-radius:14px;border:1px solid rgba(255,255,255,.2);background:rgba(255,255,255,.07);color:#f2ead2;font-size:15px}</style></head><body><h1>404 · 找不到这个页面</h1><p>%@</p><div><button onclick=\"history.back()\">返回上一页</button><button onclick=\"location.href='/index.html'\">回站点首页</button></div></body></html>", nil),
                [relativePath stringByReplacingOccurrencesOfString:@"<" withString:@"&lt;"]];
            [self respond:task url:url status:404
                  headers:@{@"Content-Type": @"text/html; charset=utf-8"}
                     body:[html dataUsingEncoding:NSUTF8StringEncoding]];
        } else {
            [self respond:task url:url status:404
                  headers:@{@"Content-Type": @"text/plain; charset=utf-8"}
                     body:[[NSString stringWithFormat:NSLocalizedString(@"404 Not Found: %@", nil), relativePath]
                              dataUsingEncoding:NSUTF8StringEncoding]];
        }
        return;
    }

    NSDictionary *attrs = [fm attributesOfItemAtPath:filePath error:nil];
    unsigned long long fileSize = [attrs[NSFileSize] unsignedLongLongValue];
    NSDate *modified = attrs[NSFileModificationDate];
    NSString *etag = [NSString stringWithFormat:@"\"%llu-%.0f\"",
                      fileSize, modified.timeIntervalSince1970 * 1000];
    NSString *mime = MIMETypeForPath(filePath);
    BOOL isHTML = [mime isEqualToString:@"text/html"];

    // Guide page: inject profile name + bridge token placeholders.
    if (self.guideToken.length && isHTML &&
        [filePath.lastPathComponent isEqualToString:@"index.html"]) {
        // Template cache: the guide HTML is re-read on every Home
        // load; cache the raw text keyed by path+ETag (size+mtime),
        // placeholder substitution still runs per request.
        NSString *templateKey =
            [NSString stringWithFormat:@"%@|%@", filePath, etag];
        NSString *html = nil;
        @synchronized (self) {
            if ([_guideTemplateKey isEqualToString:templateKey])
                html = _guideTemplate;
        }
        if (!html) {
            html = [NSString stringWithContentsOfFile:filePath
                                             encoding:NSUTF8StringEncoding
                                                error:nil];
            if (html) {
                @synchronized (self) {
                    _guideTemplateKey = templateKey;
                    _guideTemplate = html;
                }
            }
        }
        if (html) {
            NSString *name = self.guideProfileName ?: NSLocalizedString(@"默认", nil);
            name = [name stringByReplacingOccurrencesOfString:@"<" withString:@"&lt;"];
            html = [html stringByReplacingOccurrencesOfString:@"{{PROFILE_NAME}}"
                                                    withString:name];
            html = [html stringByReplacingOccurrencesOfString:@"{{SHELL_TOKEN}}"
                                                    withString:self.guideToken];
            // Guide page language: inject the policy language
            // (en only for an en* system, zh-Hans otherwise); the page
            // applies the same rule to navigator.language outside the app.
            NSString *guideLang = HSAppLanguage();
            html = [html stringByReplacingOccurrencesOfString:@"{{SHELL_LANG}}"
                                                    withString:guideLang];
            // v3.2: guide doubles as the exit-to-home page; tell it
            // whether a site exists so it can offer "open current site".
            html = [html stringByReplacingOccurrencesOfString:@"{{HAS_SITE}}"
                                                    withString:self.guideHasSite ? @"1" : @"0"];
            html = [html stringByReplacingOccurrencesOfString:@"{{SUSPENDED}}"
                                                    withString:self.guideSuspended ? @"1" : @"0"];
            // Developer convenience: recent imports one-tap reopen
            // rows (native-built, escaped; empty hides the section).
            html = [html stringByReplacingOccurrencesOfString:@"{{RECENT_IMPORTS}}"
                                                    withString:HSRecentImportsGuideHTML()];
            [self respond:task url:url status:200 headers:@{
                @"Content-Type": @"text/html; charset=utf-8",
                @"Cache-Control": @"no-store",
            } body:[html dataUsingEncoding:NSUTF8StringEncoding]];
            return;
        }
    }

    // Conditional requests.
    NSString *ifNoneMatch = [task.request valueForHTTPHeaderField:@"If-None-Match"];
    if (ifNoneMatch && [ifNoneMatch containsString:etag]) {
        [self respond:task url:url status:304
              headers:@{@"ETag": etag} body:nil];
        return;
    }

    // Range parsing (strict; malformed/unsatisfiable -> 416).
    NSString *rangeHeader = [task.request valueForHTTPHeaderField:@"Range"];
    unsigned long long start = 0;
    unsigned long long end = fileSize > 0 ? fileSize - 1 : 0;
    BOOL isRange = NO;
    if (rangeHeader.length > 0 && fileSize > 0 &&
        [rangeHeader hasPrefix:@"bytes="] &&
        ![rangeHeader containsString:@","]) {
        NSString *spec = [rangeHeader substringFromIndex:6];
        NSArray<NSString *> *parts = [spec componentsSeparatedByString:@"-"];
        BOOL valid = NO;
        if (parts.count == 2) {
            NSString *s = [parts[0] stringByTrimmingCharactersInSet:
                           NSCharacterSet.whitespaceCharacterSet];
            NSString *e = [parts[1] stringByTrimmingCharactersInSet:
                           NSCharacterSet.whitespaceCharacterSet];
            NSCharacterSet *digits = NSCharacterSet.decimalDigitCharacterSet;
            BOOL sOK = s.length == 0 ||
                [s rangeOfCharacterFromSet:digits.invertedSet].location == NSNotFound;
            BOOL eOK = e.length == 0 ||
                [e rangeOfCharacterFromSet:digits.invertedSet].location == NSNotFound;
            if (sOK && eOK && (s.length || e.length)) {
                if (s.length > 0) {
                    start = strtoull(s.UTF8String, NULL, 10);
                    end = e.length ? MIN(strtoull(e.UTF8String, NULL, 10), fileSize - 1)
                                   : fileSize - 1;
                    valid = start < fileSize && start <= end;
                } else {
                    unsigned long long suffix = strtoull(e.UTF8String, NULL, 10);
                    if (suffix > 0) {
                        start = fileSize > suffix ? fileSize - suffix : 0;
                        end = fileSize - 1;
                        valid = YES;
                    }
                }
            }
        }
        if (!valid) {
            [self respond:task url:url status:416 headers:@{
                @"Content-Range": [NSString stringWithFormat:@"bytes */%llu", fileSize],
                @"Content-Type": @"text/plain; charset=utf-8",
            } body:[NSLocalizedString(@"416 Range 不可满足", nil) dataUsingEncoding:NSUTF8StringEncoding]];
            return;
        }
        isRange = YES;
    }

    unsigned long long length = fileSize == 0 ? 0 : (end - start + 1);
    NSString *contentType = mime;
    NSString *charset = HSCharsetForFileCached(filePath, mime, etag);
    if (charset) contentType = [NSString stringWithFormat:@"%@; charset=%@", mime, charset];
    NSMutableDictionary *headers = [@{
        @"Content-Type": contentType,
        @"Content-Length": @(length).stringValue,
        @"Accept-Ranges": @"bytes",
        @"ETag": etag,
        @"Cache-Control": @"no-cache",
    } mutableCopy];
    if (originIsLocal) {
        headers[@"Access-Control-Allow-Origin"] = localOrigin;
        headers[@"Vary"] = @"Origin";
    }
    if (modified) {
        static NSDateFormatter *rfc;
        static dispatch_once_t once;
        dispatch_once(&once, ^{
            rfc = [[NSDateFormatter alloc] init];
            rfc.locale = [NSLocale localeWithLocaleIdentifier:@"en_US_POSIX"];
            rfc.timeZone = [NSTimeZone timeZoneWithAbbreviation:@"GMT"];
            rfc.dateFormat = @"EEE, dd MMM yyyy HH:mm:ss 'GMT'";
        });
        headers[@"Last-Modified"] = [rfc stringFromDate:modified];
    }
    if (self.crossOriginIsolation) {
        headers[@"Cross-Origin-Opener-Policy"] = @"same-origin";
        headers[@"Cross-Origin-Embedder-Policy"] = @"require-corp";
        headers[@"Cross-Origin-Resource-Policy"] = @"same-origin";
    }
    if ([url.query containsString:@"download=1"]) {
        headers[@"Content-Disposition"] = [NSString stringWithFormat:
            @"attachment; filename=\"%@\"", filePath.lastPathComponent];
    }
    NSInteger status = 200;
    if (isRange) {
        status = 206;
        headers[@"Content-Range"] = [NSString stringWithFormat:
            @"bytes %llu-%llu/%llu", start, end, fileSize];
    }
    if ([self isStopped:task]) return;
    // Small-file fast path: one mapped read + one didReceiveData
    // instead of the NSFileHandle chunk loop (most app assets are
    // well under the ceiling). Verified against the advertised
    // length before the response goes out; any mismatch (file
    // changed under us) falls back to streaming. Ceiling and
    // stream chunk scale with the effective performance mode:
    // performance favours fewer, larger transfers; saver bounds
    // transient memory.
    HSPerfParams perf = HSPerfCurrentParams();
    _bodyCache.totalCostLimit =
        (NSUInteger)perf.scheme_cache_mb * 1024 * 1024;
    NSData *fastBody = nil;
    if (length > 0 && !isRange && ![method isEqualToString:@"HEAD"] &&
        length <= (unsigned long long)perf.scheme_fast_path_kb * 1024) {
        // L1 hit: path+ETag were just revalidated by the checks
        // and stat above; skip open/read/close entirely.
        NSString *cacheKey =
            [NSString stringWithFormat:@"%@|%@", filePath, etag];
        fastBody = [_bodyCache objectForKey:cacheKey];
        if (fastBody.length != length) fastBody = nil;
        if (!fastBody) {
            // Bounded single read (never a whole-file read of an
            // untrusted file: length is capped above and verified).
            NSFileHandle *handle =
                [NSFileHandle fileHandleForReadingAtPath:filePath];
            NSData *data = [handle readDataOfLength:(NSUInteger)length];
            [handle closeFile];
            if (data.length == length) {
                fastBody = data;
                [_bodyCache setObject:data forKey:cacheKey
                                 cost:(NSUInteger)length];
            }
        }
    }
    NSHTTPURLResponse *response = [[NSHTTPURLResponse alloc]
        initWithURL:url statusCode:status HTTPVersion:@"HTTP/1.1" headerFields:headers];
    @try {
        [task didReceiveResponse:response];
        if (fastBody) {
            if (![self isStopped:task]) [task didReceiveData:fastBody];
        } else if (length > 0 && ![method isEqualToString:@"HEAD"]) {
            NSFileHandle *handle = [NSFileHandle fileHandleForReadingAtPath:filePath];
            if (handle) {
                [handle seekToFileOffset:start];
                unsigned long long remaining = length;
                const NSUInteger chunkSize =
                    (NSUInteger)perf.scheme_chunk_kb * 1024;
                while (remaining > 0) {
                    if ([self isStopped:task]) break;
                    @autoreleasepool {
                        NSUInteger toRead = (NSUInteger)MIN(remaining,
                                                            (unsigned long long)chunkSize);
                        NSData *chunk = [handle readDataOfLength:toRead];
                        if (chunk.length == 0) { remaining = 0; break; }
                        [task didReceiveData:chunk];
                        remaining -= chunk.length;
                    }
                }
                [handle closeFile];
            }
        }
        if (![self isStopped:task]) [task didFinish];
    } @catch (NSException *e) {
        HSLog(@"scheme serve exception: %@", e.reason);
    }
}
@end

// Weak proxy so script-message handlers don't retain the VC.
@interface WeakScriptHandler : NSObject <WKScriptMessageHandler>
@property (nonatomic, weak) id<WKScriptMessageHandler> target;
@end
@implementation WeakScriptHandler
- (void)userContentController:(WKUserContentController *)ucc
      didReceiveScriptMessage:(WKScriptMessage *)message {
    [self.target userContentController:ucc didReceiveScriptMessage:message];
}
@end

#pragma mark - Import job (progress / cancel)

@interface ImportJob : NSObject
@property (nonatomic, assign) BOOL cancelled;
@property (nonatomic, assign) NSTimeInterval lastProgressTime;
@property (nonatomic, strong) NSURLSessionDownloadTask *downloadTask;
@property (nonatomic, copy) void (^progress)(double fraction, NSString *detail);
@end
@implementation ImportJob
@end

static int HSUnzipProgress(void *ctx, int doneFiles, int totalFiles,
                           uint64_t doneBytes, uint64_t totalBytes,
                           const char *currentName) {
    ImportJob *job = (__bridge ImportJob *)ctx;
    if (job.cancelled) return 1;
    // v3.4: throttle UI progress to ~10/s (5,000 small files used
    // to dispatch 5,000 blocks to the main thread). Final update
    // always goes through.
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    BOOL isFinal = doneFiles >= totalFiles && doneBytes >= totalBytes;
    if (job.progress && (isFinal || now - job.lastProgressTime >= 0.1)) {
        job.lastProgressTime = now;
        double fraction = totalBytes > 0 ? (double)doneBytes / (double)totalBytes
                        : (totalFiles > 0 ? (double)doneFiles / totalFiles : 0);
        NSString *name = currentName ? [NSString stringWithUTF8String:currentName] : @"";
        NSString *detail = [NSString stringWithFormat:NSLocalizedString(@"已处理 %d / %d 个文件 · %@%@", nil),
            doneFiles, totalFiles, HSByteString(doneBytes),
            name.length ? [NSString stringWithFormat:@"\n%@", name.lastPathComponent] : @""];
        dispatch_async(dispatch_get_main_queue(), ^{
            if (job.progress) job.progress(MIN(fraction, 1.0), detail);
        });
    }
    return job.cancelled ? 1 : 0;
}

#pragma mark - Dock controls

@class ShellViewController;

// One key in the expanded capsule: icon over micro label, optional badge.
@interface DockButton : UIControl
@property (nonatomic, strong) UIImageView *iconView;
@property (nonatomic, strong) UILabel *label;
@property (nonatomic, strong) UILabel *badgeLabel;
@property (nonatomic, strong) UIView *highlightView;
@property (nonatomic, copy) NSString *symbolName;
@property (nonatomic, assign) BOOL dimmed; // no-history look, still tappable
- (void)setSymbol:(NSString *)name;
- (void)setBadgeCount:(NSInteger)count;
@end
@implementation DockButton {
    CGFloat _lastIconSize;
}
- (instancetype)initWithFrame:(CGRect)frame {
    if ((self = [super initWithFrame:frame])) {
        _highlightView = [[UIView alloc] init];
        _highlightView.backgroundColor = HSCardStrong();
        _highlightView.layer.cornerRadius = 18; // v3.3 key radius
        _highlightView.layer.cornerCurve = kCACornerCurveContinuous;
        _highlightView.layer.borderWidth = 0.5;
        _highlightView.layer.borderColor = HSGlassBorder().CGColor;
        _highlightView.alpha = 0;
        _highlightView.userInteractionEnabled = NO;
        [self addSubview:_highlightView];
        _iconView = [[UIImageView alloc] init];
        _iconView.contentMode = UIViewContentModeCenter;
        _iconView.userInteractionEnabled = NO;
        [self addSubview:_iconView];
        _label = HSLabel(@"", 11, UIFontWeightMedium, HSTextPrimary());
        _label.adjustsFontSizeToFitWidth = YES;
        _label.minimumScaleFactor = 0.8;
        _label.numberOfLines = 1;
        _label.textAlignment = NSTextAlignmentCenter;
        _label.layer.shadowColor = UIColor.blackColor.CGColor;
        _label.layer.shadowOpacity = HSGlassTier() >= 1 ? 0 : 0.35;
        _label.layer.shadowRadius = 4;
        _label.layer.shadowOffset = CGSizeMake(0, 1);
        _label.userInteractionEnabled = NO;
        [self addSubview:_label];
        _badgeLabel = HSLabel(@"", 10, UIFontWeightBold, HSCreamInk());
        _badgeLabel.textAlignment = NSTextAlignmentCenter;
        _badgeLabel.backgroundColor = HSCream();
        _badgeLabel.layer.cornerRadius = 8;
        _badgeLabel.layer.masksToBounds = YES;
        _badgeLabel.hidden = YES;
        _badgeLabel.userInteractionEnabled = NO;
        [self addSubview:_badgeLabel];
        self.isAccessibilityElement = YES;
        self.accessibilityTraits = UIAccessibilityTraitButton;
    }
    return self;
}
- (void)setSymbol:(NSString *)name {
    _symbolName = [name copy];
    _lastIconSize = 0; // force one re-render at current size
    CGFloat size = self.bounds.size.width >= 68 ? 24
                 : (self.bounds.size.width <= 54 ? 20 : 22);
    self.iconView.image = HSSymbol(name, size, HSTextPrimary());
}
- (void)setBadgeCount:(NSInteger)count {
    if (count <= 1) { self.badgeLabel.hidden = YES; return; }
    self.badgeLabel.hidden = NO;
    self.badgeLabel.text = count > 9 ? @"9+" : @(count).stringValue;
    [self setNeedsLayout];
}
- (void)layoutSubviews {
    [super layoutSubviews];
    CGFloat w = self.bounds.size.width, h = self.bounds.size.height;
    self.highlightView.frame = CGRectInset(self.bounds, 4, 2);
    CGFloat iconSize = w >= 68 ? 24 : (w <= 54 ? 20 : 22);
    self.iconView.frame = CGRectMake((w - 32) / 2, h / 2 - iconSize / 2 - 8, 32, 32);
    self.label.frame = CGRectMake(0, h / 2 + 8, w, 13);
    self.badgeLabel.frame = CGRectMake(w - 22, 3, 18, 16);
    // v3.4: layout runs constantly; only touch the symbol when the
    // size bucket actually changed (image itself is cached too).
    if (self.symbolName && iconSize != _lastIconSize) {
        _lastIconSize = iconSize;
        UIImage *img = HSSymbol(self.symbolName, iconSize, HSTextPrimary());
        if (img) self.iconView.image = img;
    }
}
- (void)setHighlighted:(BOOL)highlighted {
    [super setHighlighted:highlighted];
    // v3.4: tactile tick on press-down (the tap handler no longer
    // adds a second one on release).
    if (highlighted) HSFeedbackSelection();
    // v3.3 glass under pressure: whole key squashes to 0.96, the glass
    // highlight blooms; release springs back with a slight overshoot.
    // Transform-only, so the >=48pt hit area (pointInside) is unchanged
    // and taps are never swallowed by the animation.
    if (UIAccessibilityIsReduceMotionEnabled()) {
        self.highlightView.alpha = highlighted ? 1 : 0;
        return;
    }
    if (highlighted) {
        [UIView animateWithDuration:0.12 delay:0
                            options:UIViewAnimationOptionCurveEaseOut |
                                    UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            self.highlightView.alpha = 1;
            self.transform = CGAffineTransformMakeScale(0.96, 0.96);
        } completion:nil];
    } else {
        [UIView animateWithDuration:0.34 delay:0
             usingSpringWithDamping:0.82 initialSpringVelocity:0.6
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            self.highlightView.alpha = 0;
            self.transform = CGAffineTransformIdentity;
        } completion:nil];
    }
}
- (void)setEnabled:(BOOL)enabled {
    [super setEnabled:enabled];
    self.alpha = enabled ? (self.dimmed ? 0.45 : 1.0) : 0.3;
}
- (void)setDimmed:(BOOL)dimmed {
    _dimmed = dimmed;
    self.alpha = dimmed ? 0.45 : 1.0;
}
// Click area is always at least 48x48pt, even in small/landscape sizes.
- (BOOL)pointInside:(CGPoint)point withEvent:(UIEvent *)event {
    CGFloat dx = MAX(0, (48 - self.bounds.size.width) / 2);
    CGFloat dy = MAX(0, (48 - self.bounds.size.height) / 2);
    return CGRectContainsPoint(CGRectInset(self.bounds, -dx, -dy), point);
}
@end

@protocol DockHandleDelegate <NSObject>
- (void)dockHandleTapped;
- (void)dockHandleLongPressed;
- (void)dockHandleDragBegan;
- (void)dockHandleDragMovedToPoint:(CGPoint)pointInSuperview;
- (void)dockHandleDragEndedAtPoint:(CGPoint)pointInSuperview;
@end

// Collapsed star handle. Custom touch handling distinguishes tap (<=10pt,
// <1.2s), drag (>10pt) and long-press hide (1.2s still, >6pt cancels; was 0.5s and
// swallowed slow taps).
@interface DockHandleView : UIView
@property (nonatomic, weak) id<DockHandleDelegate> delegate;
@property (nonatomic, assign) BOOL longPressEnabled;
@property (nonatomic, strong) HSGlassSurfaceView *blurView;
@property (nonatomic, strong) UIImageView *starView;
@property (nonatomic, strong) UIView *dotView;
@end
@implementation DockHandleView {
    CGPoint _touchStart;
    NSTimeInterval _touchStartTime;
    BOOL _dragging;
    BOOL _longPressFired;
    NSTimer *_longPressTimer;
}
- (instancetype)initWithFrame:(CGRect)frame {
    if ((self = [super initWithFrame:frame])) {
        self.backgroundColor = UIColor.clearColor;
        self.layer.shadowColor = UIColor.blackColor.CGColor;
        self.layer.shadowOpacity = 0.45;
        self.layer.shadowRadius = 12;
        self.layer.shadowOffset = CGSizeMake(0, 4);
        // v3.3: full liquid-glass surface (gradient rim, specular
        // gloss, colour bleed), same material family as the capsule.
        _blurView = [[HSGlassSurfaceView alloc] initWithRadius:24
            style:UIBlurEffectStyleSystemMaterial];
        [self addSubview:_blurView];
        _starView = [[UIImageView alloc] initWithImage:HSStarImage()];
        _starView.contentMode = UIViewContentModeScaleAspectFit;
        _starView.userInteractionEnabled = NO;
        [self addSubview:_starView];
        _dotView = [[UIView alloc] init];
        _dotView.backgroundColor = HSMint();
        _dotView.layer.cornerRadius = 4;
        _dotView.userInteractionEnabled = NO;
        [self addSubview:_dotView];
        self.isAccessibilityElement = YES;
        self.accessibilityLabel = NSLocalizedString(@"星坞，点按展开按键，长按隐藏，可拖动", nil);
        self.accessibilityTraits = UIAccessibilityTraitButton;
        _longPressEnabled = YES;
    }
    return self;
}
- (void)layoutSubviews {
    [super layoutSubviews];
    CGFloat d = MIN(self.bounds.size.width, self.bounds.size.height);
    self.blurView.frame = self.bounds;
    self.blurView.glassRadius = d / 2;
    CGFloat star = d * 0.62;
    self.starView.frame = CGRectMake((self.bounds.size.width - star) / 2,
                                     (self.bounds.size.height - star) / 2, star, star);
    self.dotView.frame = CGRectMake(self.bounds.size.width - 13,
                                    self.bounds.size.height - 13, 8, 8);
}
// Hot zone = diameter + 6pt each side.
- (BOOL)pointInside:(CGPoint)point withEvent:(UIEvent *)event {
    return CGRectContainsPoint(CGRectInset(self.bounds, -6, -6), point);
}
- (void)didMoveToWindow {
    [super didMoveToWindow];
    if (self.window) HSStartStarBreathing(self.starView);
    else [self.starView.layer removeAnimationForKey:@"hsBreath"];
}
- (void)touchesBegan:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    // Glass press feedback (visual only; tap/drag/long-press logic
    // below is untouched).
    self.blurView.pressed = YES;
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.12 animations:^{
            self.transform = CGAffineTransformMakeScale(0.94, 0.94);
        }];
    }
    _touchStart = [touches.anyObject locationInView:self.superview];
    _touchStartTime = NSDate.date.timeIntervalSince1970;
    _dragging = NO;
    _longPressFired = NO;
    [_longPressTimer invalidate];
    if (self.longPressEnabled) {
        __weak typeof(self) weakSelf = self;
        _longPressTimer = [NSTimer scheduledTimerWithTimeInterval:1.2 repeats:NO
            block:^(NSTimer *t) {
                __strong typeof(weakSelf) self2 = weakSelf;
                if (!self2 || self2->_dragging) return;
                self2->_longPressFired = YES;
                [self2.delegate dockHandleLongPressed];
            }];
    }
}
- (void)touchesMoved:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    CGPoint p = [touches.anyObject locationInView:self.superview];
    CGFloat dist = hypot(p.x - _touchStart.x, p.y - _touchStart.y);
    // v3.4 mis-touch guard: >6pt of movement means "not a still
    // long-press" (cancel hide timer), >10pt means drag. Previously
    // a slow 12pt drift could still fire long-press hide, and drag
    // needed 14pt before the handle followed the finger.
    if (dist > 6) [_longPressTimer invalidate];
    if (!_dragging && dist > 10) {
        _dragging = YES;
        [self.delegate dockHandleDragBegan];
    }
    if (_dragging) [self.delegate dockHandleDragMovedToPoint:p];
}
- (void)resetPressFeedback {
    self.blurView.pressed = NO;
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.38 delay:0
             usingSpringWithDamping:0.5 initialSpringVelocity:0.9
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            self.transform = CGAffineTransformIdentity;
        } completion:nil];
    } else {
        self.transform = CGAffineTransformIdentity;
    }
}
- (void)touchesEnded:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    [self resetPressFeedback];
    [_longPressTimer invalidate];
    CGPoint p = [touches.anyObject locationInView:self.superview];
    NSTimeInterval dt = NSDate.date.timeIntervalSince1970 - _touchStartTime;
    if (_dragging) {
        [self.delegate dockHandleDragEndedAtPoint:p];
    } else if (!_longPressFired && dt < 1.2) {
        [self.delegate dockHandleTapped];
    }
    _dragging = NO;
}
- (void)touchesCancelled:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    [self resetPressFeedback];
    [_longPressTimer invalidate];
    if (_dragging) {
        CGPoint p = [touches.anyObject locationInView:self.superview];
        [self.delegate dockHandleDragEndedAtPoint:p];
    }
    _dragging = NO;
}
- (BOOL)accessibilityActivate {
    [self.delegate dockHandleTapped];
    return YES;
}
@end

@protocol DockEdgeDelegate <NSObject>
- (void)dockEdgeTapped;
- (void)dockEdgeSwipedIn;
@end

// Transparent edge wake zone (20pt wide, handle Y ± 90pt). Only intercepts
// touches while active (faded / fully hidden); otherwise passes through.
@interface DockEdgeView : UIView
@property (nonatomic, weak) id<DockEdgeDelegate> delegate;
@property (nonatomic, assign) BOOL active;
@property (nonatomic, assign) BOOL onLeftSide;
@property (nonatomic, assign) BOOL tapWakeEnabled;
@end
@implementation DockEdgeView {
    CGPoint _start;
    NSTimeInterval _startTime;
    BOOL _swipeFired;
}
- (instancetype)initWithFrame:(CGRect)frame {
    if ((self = [super initWithFrame:frame])) {
        self.backgroundColor = UIColor.clearColor;
        self.isAccessibilityElement = NO;
    }
    return self;
}
- (BOOL)pointInside:(CGPoint)point withEvent:(UIEvent *)event {
    if (!self.active) return NO;
    return [super pointInside:point withEvent:event];
}
- (void)touchesBegan:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    _start = [touches.anyObject locationInView:self.superview];
    _startTime = NSDate.date.timeIntervalSince1970;
    _swipeFired = NO;
}
- (void)touchesMoved:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    if (_swipeFired) return;
    CGPoint p = [touches.anyObject locationInView:self.superview];
    CGFloat dx = p.x - _start.x, dy = p.y - _start.y;
    CGFloat inward = self.onLeftSide ? dx : -dx;
    // v3.4: 18pt inward (was 24) with a 1.2:1 direction ratio (was
    // 1.5:1) — wakes reliably without stealing vertical page scrolls,
    // which are dy-dominant and still rejected.
    if (inward >= 18 && fabs(dx) > fabs(dy) * 1.2) {
        _swipeFired = YES;
        [self.delegate dockEdgeSwipedIn];
    }
}
- (void)touchesEnded:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    if (_swipeFired || !self.tapWakeEnabled) return;
    CGPoint p = [touches.anyObject locationInView:self.superview];
    CGFloat dist = hypot(p.x - _start.x, p.y - _start.y);
    NSTimeInterval dt = NSDate.date.timeIntervalSince1970 - _startTime;
    if (dist < 12 && dt < 0.35) [self.delegate dockEdgeTapped];
}
@end

#pragma mark - Forward declarations

@class ShellViewController;
@interface ProfileListViewController : UIViewController
@property (nonatomic, weak) ShellViewController *shell;
@end
@interface ImportViewController : UIViewController
@property (nonatomic, weak) ShellViewController *shell;
@property (nonatomic, copy) NSString *initialAction;
@property (nonatomic, strong) NSURL *externalURL;
// v3.8 deep-link sources (stardock://import?...). Exactly one of
// externalURL / deepLinkRemoteURL / deepLinkText is set; all three
// land on the same confirm-first sheet, never a silent install.
@property (nonatomic, strong) NSURL *deepLinkRemoteURL; // http(s) download
@property (nonatomic, copy) NSString *deepLinkSHA256;   // sha256= (optional, enforced)
@property (nonatomic, strong) NSNumber *deepLinkSize;   // size= (optional, enforced)
@property (nonatomic, copy) NSString *deepLinkText;     // inline HTML
@property (nonatomic, copy) NSString *deepLinkName;     // name= suggestion
@end
@interface SettingsViewController : UIViewController
@property (nonatomic, weak) ShellViewController *shell;
@end
@interface ToolsViewController : UIViewController
@property (nonatomic, weak) ShellViewController *shell;
@end
@interface LogViewController : UIViewController
@property (nonatomic, weak) ShellViewController *shell;
@end
@interface PasteImportViewController : UIViewController
@property (nonatomic, copy) void (^onImport)(NSString *html);
@end
@interface PopupWebViewController : UIViewController
@property (nonatomic, strong) WKWebView *webView;
@property (nonatomic, weak) ShellViewController *shell;
@property (nonatomic, copy) void (^onClose)(void);
- (instancetype)initWithConfiguration:(WKWebViewConfiguration *)configuration
                                shell:(ShellViewController *)shell;
@end

typedef NS_ENUM(NSInteger, DockMode) {
    DockModeAlways = 0, DockModeAuto = 1, DockModeHidden = 2,
};
typedef NS_ENUM(NSInteger, DockState) {
    DockStateExpanded, DockStateBright, DockStateFaded, DockStateAllHidden,
};
// v3.5 display modes. Safe: web frame = safe area (avoids Dynamic
// Island / notch / home indicator). Immersive: full bounds, status
// bar hidden + home indicator auto-hides. FullStatus: full bounds
// with the status bar kept.
typedef NS_ENUM(NSInteger, ScreenMode) {
    ScreenModeSafe = 0, ScreenModeImmersive = 1, ScreenModeFullStatus = 2,
};

@interface ShellViewController : UIViewController <
    WKNavigationDelegate, WKUIDelegate, WKDownloadDelegate,
    UIDocumentPickerDelegate, WKScriptMessageHandler,
    DockHandleDelegate, DockEdgeDelegate, CLLocationManagerDelegate,
    CBCentralManagerDelegate, NFCNDEFReaderSessionDelegate,
    UIImagePickerControllerDelegate,
    UINavigationControllerDelegate, PHPickerViewControllerDelegate,
    UIGestureRecognizerDelegate>
@property (nonatomic, strong) WKWebView *webView;
@property (nonatomic, strong) LocalSchemeHandler *schemeHandler;
// 完整备份采集用离屏 WebView（docs/full-backup.md）
@property (nonatomic, strong) WKWebView *backupWebView;
@property (nonatomic, strong) LocalSchemeHandler *backupSchemeHandler;
@property (nonatomic, assign) BOOL pendingRestoreApplying;
@property (nonatomic, strong) NSMutableArray<NSMutableDictionary *> *profiles;
@property (nonatomic, copy) NSString *currentProfileID;
@property (nonatomic, copy) NSString *previousProfileID;
@property (nonatomic, copy) NSString *guideToken;
@property (nonatomic, assign) BOOL guideShowing;
@property (nonatomic, assign) BOOL importInProgress;
// Clipboard hint: pasteboard changeCount when we last resigned
// active (-1 = not yet), so "copied in another app, came back to
// StarDock Home" can offer one-tap import without ever reading
// the clipboard content to decide.
@property (nonatomic, assign) NSInteger clipChangeCountAtResign;
// Dock
@property (nonatomic, strong) DockHandleView *dockHandle;
@property (nonatomic, strong) UIView *dockCapsule;
@property (nonatomic, strong) UIScrollView *dockScroll;
@property (nonatomic, strong) DockEdgeView *dockEdge;
@property (nonatomic, strong) UIView *dockTeachLight;
@property (nonatomic, strong) NSArray<DockButton *> *dockButtons;
@property (nonatomic, assign) DockState dockState;
@property (nonatomic, assign) BOOL dockTempHidden;
@property (nonatomic, assign) BOOL dockDragging;
// QA P1: a fired long-press on 多开/设置 must swallow the TouchUpInside
// that follows finger-lift, or tap+long-press both run (double trigger).
@property (nonatomic, assign) BOOL dockLongPressSuppressTap;
@property (nonatomic, assign) NSInteger dockLongPressGeneration;
@property (nonatomic, assign) BOOL videoFullscreen;
@property (nonatomic, assign) BOOL videoPlaying;
// Chrome bits
@property (nonatomic, strong) UIProgressView *progressBar;
@property (nonatomic, strong) UIView *toastView;
@property (nonatomic, strong) UILabel *toastLabel;
@property (nonatomic, strong) UIImageView *toastIcon;
@property (nonatomic, strong) UIView *errorCard;
@property (nonatomic, strong) UIView *findBar;
@property (nonatomic, strong) UITextField *findField;
@property (nonatomic, strong) UILabel *domainPill;
@property (nonatomic, strong) UIButton *exitImmersiveButton;
@property (nonatomic, strong) UIButton *lanPill; // v3.6 LAN status
@property (nonatomic, strong) UIView *statusScrim;
@property (nonatomic, strong) UIView *suspendedBar;
@property (nonatomic, strong) UIScrollView *suspendedScroll;
@property (nonatomic, strong) UILabel *suspendedTitleLabel;
// v3.4.1 expand/collapse: whole 44pt header row is the button; the
// glass capsule on the right is its visual affordance only.
@property (nonatomic, strong) UIButton *suspendedHeaderButton;
@property (nonatomic, strong) UIView *suspendedToggleCapsule;
@property (nonatomic, strong) UILabel *suspendedToggleLabel;
@property (nonatomic, strong) UIImageView *suspendedToggleChevron;
@property (nonatomic, assign) BOOL suspendedExpanded;

// Profiles / import API used by child VCs
- (NSDictionary *)currentProfile;
- (NSDictionary *)profileWithID:(NSString *)pid;
// Per-profile performance mode override: -1 follow global, else
// 0 performance / 1 balanced / 2 saver (persisted in the profile).
- (NSInteger)perfModeOverrideForCurrentProfile;
- (void)setPerfModeOverrideForCurrentProfile:(NSInteger)mode;
- (NSString *)wwwDirectoryForProfileID:(NSString *)pid;
- (NSString *)profileDirectoryForID:(NSString *)pid;
- (BOOL)profileHasSite:(NSString *)pid;
- (void)saveProfiles;
- (BOOL)saveProfilesNow;
- (NSMutableDictionary *)createProfileWithName:(NSString *)name;
- (void)switchToProfileID:(NSString *)pid;
- (void)switchToProfileID:(NSString *)pid completion:(void (^)(void))completion;
- (void)exitToHome;
- (void)exitToHomeWithMessage:(NSString *)message;
- (void)presentExitChoice;
- (void)loadGuideHomePage;
- (void)clearSavedPageStateForProfileID:(NSString *)pid;
- (void)resumeCurrentSite;
// v3.4 suspended-page previews (snapshot cards on Home)
- (void)refreshSuspendedPreviews;
// v3.4.1 suspended section expand/collapse (persisted, default on)
- (void)layoutSuspendedBar;
- (void)updateSuspendedHeaderAnimated:(BOOL)animated;
- (void)suspendedHeaderTapped:(UIButton *)sender;
- (void)clearSuspendedStateForProfileID:(NSString *)pid;
- (NSString *)suspendedPreviewPathForProfileID:(NSString *)pid;
- (void)flushPageDataWithReason:(NSString *)reason
            blurActiveElement:(BOOL)blur
                   completion:(void (^)(void))completion;
- (void)deleteProfile:(NSDictionary *)profile;
- (void)deleteProfile:(NSDictionary *)profile
           completion:(void (^)(void))completion;
- (void)renameProfile:(NSDictionary *)profile toName:(NSString *)name;
- (void)duplicateProfile:(NSDictionary *)profile completion:(void (^)(BOOL ok))completion;
- (void)exportProfile:(NSDictionary *)profile fromViewController:(UIViewController *)presenter;
// Share packaging: plain .stardock by default; encryption is an
// explicit opt-in that also produces a separate .key file.
- (void)packShareProfile:(NSDictionary *)profile fromViewController:(UIViewController *)presenter;
- (void)presentLANJoinRequest:(NSDictionary *)event;
- (void)presentSnapshotsForProfile:(NSDictionary *)profile
                fromViewController:(UIViewController *)presenter;
- (void)clearCacheForProfile:(NSDictionary *)profile allData:(BOOL)allData
                  completion:(void (^)(void))completion;
- (BOOL)profileHasBackup:(NSString *)pid;
- (void)restoreBackupForProfile:(NSDictionary *)profile;
- (void)presentImportSheet;
- (void)presentImportSheetWithInitialAction:(NSString *)action;
- (void)presentImportSheetWithExternalURL:(NSURL *)url;
// v3.8 stardock:// deep links (import / join / open). Returns YES
// when the link was recognised (including a shown error); NO else.
- (BOOL)handleDeepLinkURL:(NSURL *)url;
// Home-screen shortcut: stardock://open?profile=<id> direct link
// (clone builds use their own stardock<N>:// scheme) plus the
// Shortcuts guide alert (iOS gives apps no way to pin icons).
- (NSString *)homeScreenShortcutURLStringForProfileID:(NSString *)pid;
- (void)presentHomeScreenShortcutGuideForProfile:(NSDictionary *)profile
                              fromViewController:(UIViewController *)presenter;
// Quick-action / donated-activity target (addShortcut).
- (BOOL)handleShortcutUserInfo:(NSDictionary *)userInfo;
// v3.12 share card + window.StarDock capability API support.
- (void)presentShareCardForProfile:(NSDictionary *)profile
                fromViewController:(UIViewController *)presenter;
- (void)presentShareCardWithName:(NSString *)name author:(NSString *)author
                     description:(NSString *)desc catalogID:(NSString *)cid
                         iconURL:(NSString *)iconURL
              fromViewController:(UIViewController *)presenter;
- (void)applyIdleTimerState;
- (void)resetStarDockPageState; // keepAwake/vibrate off (page exit/bg)
- (void)presentProfileManager;
- (void)presentSettings;
- (void)presentTools;
- (void)presentLAN; // v3.6 experimental LAN panel
- (void)presentDevPush; // v3.7 DevPush receiver panel
// stardock://import?url=<http://LAN-IP:port/d/token> (QR channel)
- (void)handleDevPushImportURL:(NSURL *)url;
// .stardock package permissions: undeclared = denied. Plain
// (non-package) profiles get only the undeclared defaults
// (network+storage); sensitive permissions are denied the same
// way. check* also tells the user.
- (BOOL)packageAllowsPermission:(NSString *)permission;
- (void)presentPermissionPanelForProfile:(NSDictionary *)profile
                     fromViewController:(UIViewController *)presenter;
- (BOOL)checkPackagePermission:(NSString *)permission;
- (BOOL)checkPackagePermissionWithAlert:(NSString *)permission;
// Bridge identity: profile + app:// origin + main web view/frame +
// navigation generation. Remote pages, popups and the catalog have
// no native bridge by default.
- (BOOL)isLocalProfileURL:(NSURL *)url;
- (BOOL)isBridgeIdentityValidForWebView:(WKWebView *)webView
                                  frame:(WKFrameInfo *)frame
                            mainFrame:(BOOL)mainFrame;
// Native tier state machine (once/session/always). forUse=NO is an
// authorize() pre-flight: a "once" answer mints a short-lived,
// generation-bound grant the following real uses share, so the
// JS authorize-then-call pair prompts once, while a direct native
// call without authorize() prompts at the use itself.
- (void)authorizePermission:(NSString *)perm forUse:(BOOL)forUse
                 completion:(void (^)(BOOL granted))completion;
- (NSString *)sessionApprovalKeyForProfileID:(NSString *)pid
                                         perm:(NSString *)perm;
- (void)clearSessionApprovalsForProfileID:(NSString *)pid;
- (void)pushLANStateToPage;
- (void)pushLANMessageToPage:(NSDictionary *)detail;
- (void)pushLANEventToPage:(NSDictionary *)event;
- (void)updateLANPill;
- (void)showToast:(NSString *)text;
- (void)showToast:(NSString *)text success:(BOOL)success;
- (void)showAlertWithTitle:(NSString *)title message:(NSString *)message;
// v3.6.1 update self-check (manual=NO is the silent launch check)
- (void)checkForUpdateManual:(BOOL)manual
                  completion:(void (^)(void))completion;
// Mirror-first race: sources launch staggered, results collect
// in finishUpdateCheckWithData:, highest version in the grace
// window wins in finishUpdateRaceStale:.
- (void)fetchUpdateCheckSource:(NSUInteger)sourceIndex
                currentVersion:(NSString *)currentVersion;
- (void)finishUpdateCheckWithData:(NSData *)data
                         response:(NSURLResponse *)response
                            error:(NSError *)error
                      sourceIndex:(NSUInteger)sourceIndex
                   currentVersion:(NSString *)currentVersion;
- (void)startUpdateRaceRound:(NSUInteger)round
              currentVersion:(NSString *)currentVersion;
- (void)finishUpdateRaceStale:(BOOL)stale;
- (void)settleUpdateRace;
- (void)applyDockSettings;
// v3.5 screen adaptation: per profile x orientation (spec §4).
// Flat dict: mode/allowIntrusion/dockAutoFade (per profile) +
// insetTop/Bottom/Left/Right/dockEdge/maxWidth (per orientation).
- (NSDictionary *)effectiveScreenSettings;
- (NSDictionary *)effectiveScreenSettingsForLandscape:(BOOL)landscape;
- (void)saveScreenSettings:(NSDictionary *)settings forLandscape:(BOOL)landscape;
- (void)applyScreenSettingsToAllProfiles;
- (void)applyScreenSettings;
- (void)applyScreenSettingsAnimated:(BOOL)animated;
- (void)exitImmersive;
- (void)markPendingTeachLight;
- (void)applyDesktopUA;
- (void)applySchemeSettings;
- (void)resetPermissionMemory;
- (void)dockWakeBright;
- (void)reloadCurrentPage;
- (void)goHome;
- (void)shareCurrentPageFrom:(UIViewController *)presenter;
- (void)printCurrentPage;
- (void)exportCurrentPagePDFFrom:(UIViewController *)presenter;
- (void)showFindBar;
- (void)applyPageZoom:(CGFloat)zoom;
- (void)applyOrientationLock;
- (NSDictionary *)directoryStatsForProfileID:(NSString *)pid; // sync, call off-main
@end

#pragma mark - Settings keys

static NSString * const kDockMode = @"dock.mode";
static NSString * const kDockSize = @"dock.size";
static NSString * const kDockIdleOpacity = @"dock.idleOpacity";
static NSString * const kDockSide = @"dock.side";
static NSString * const kDockYRatio = @"dock.yRatio";
static NSString * const kDockEdgeTap = @"dock.edgeTapWake";
static NSString * const kDockTwoFinger = @"dock.twoFingerWake";
static NSString * const kDockLongPress = @"dock.longPressHide";
static NSString * const kDockDidTeach = @"dock.didTeach";
static NSString * const kDockDidTeachHide = @"dock.didTeachHide";
static NSString * const kStatusBarVisible = @"ui.statusBarVisible";
static NSString * const kOrientationMode = @"ui.orientationMode"; // 0 free 1 portrait 2 landscape
static NSString * const kFullBleed = @"ui.fullBleed";
static NSString * const kPageZoom = @"ui.pageZoom";
static NSString * const kDesktopUA = @"ui.desktopUA";
static NSString * const kKeepAwake = @"ui.keepAwake";
static NSString * const kAllowHTTP = @"ui.allowHTTP";
static NSString * const kSPAFallback = @"ui.spaFallback";
static NSString * const kCrossOriginIsolation = @"ui.crossOriginIsolation";
static NSString * const kPermissionMemory = @"perm.memory";
static NSString * const kSuspendedExpanded = @"ui.suspendedExpanded";
// v3.4.1 suspended-section geometry (see installSuspendedBar).
static const CGFloat kSuspendedHeaderHeight = 44; // >=44pt touch row
static const CGFloat kSuspendedCardsHeight = 142; // 136pt card + margins

// v3.5 screen adaptation storage (spec §3/§4). Per profile:
//   screen.profiles[pid] = {mode, allowIntrusion, dockAutoFade,
//     portrait:{insetTop,insetBottom,insetLeft,insetRight,dockEdge,maxWidth},
//     landscape:{...}}
// Mode is shared across orientations; fine-tuning is separate.
// A profile with no entry (newly created/imported) gets the global
// default: safe mode + zero insets -- it never inherits another
// profile's immersive mode. Existing profiles are seeded once at
// upgrade from the legacy status-bar/full-bleed switches so their
// display does not change. Ranges: top/bottom -32..+96,
// left/right -24..+64 (negatives only with allowIntrusion),
// dockEdge 4..64 (default 12 from the safe-area edge).
static NSString * const kScreenProfiles = @"screen.profiles";
static NSString * const kScreenMigrated = @"screen.migratedV35";
static NSString * const kScreenImmersiveHintShown = @"screen.immersiveHintShown";
// Interim v3.5 keys (pre-spec build); read once during migration.
static NSString * const kScreenGlobal = @"screen.global";
static NSString * const kScreenPerProfile = @"screen.perProfile";
static CGFloat HSClamp(CGFloat v, CGFloat lo, CGFloat hi) {
    return MAX(lo, MIN(hi, v));
}
static NSNumber *HSNum(id v, double fallback) {
    return [v isKindOfClass:NSNumber.class] ? v : @(fallback);
}
static NSDictionary *HSScreenOrientationSanitized(NSDictionary *raw, BOOL allowIntrusion) {
    if (![raw isKindOfClass:NSDictionary.class]) raw = @{};
    CGFloat minTB = allowIntrusion ? -32 : 0;
    CGFloat minLR = allowIntrusion ? -24 : 0;
    return @{
        @"insetTop": @(HSClamp(HSNum(raw[@"insetTop"], 0).doubleValue, minTB, 96)),
        @"insetBottom": @(HSClamp(HSNum(raw[@"insetBottom"], 0).doubleValue, minTB, 96)),
        @"insetLeft": @(HSClamp(HSNum(raw[@"insetLeft"], 0).doubleValue, minLR, 64)),
        @"insetRight": @(HSClamp(HSNum(raw[@"insetRight"], 0).doubleValue, minLR, 64)),
        @"dockEdge": @(HSClamp(HSNum(raw[@"dockEdge"], 12).doubleValue, 4, 64)),
        @"maxWidth": @(HSClamp(HSNum(raw[@"maxWidth"], 1100).doubleValue, 640, 1600)),
    };
}
static NSDictionary *HSScreenEntrySanitized(NSDictionary *raw) {
    if (![raw isKindOfClass:NSDictionary.class]) raw = @{};
    BOOL allow = HSBoolValue(raw[@"allowIntrusion"], NO);
    return @{
        @"mode": @(MAX(0, MIN(2, HSNum(raw[@"mode"], 0).integerValue))),
        @"allowIntrusion": @(allow),
        @"dockAutoFade": @(HSBoolValue(raw[@"dockAutoFade"], YES)),
        @"portrait": HSScreenOrientationSanitized(raw[@"portrait"], allow),
        @"landscape": HSScreenOrientationSanitized(raw[@"landscape"], allow),
    };
}
static NSInteger HSScreenMigratedMode(void) {
    NSUserDefaults *d = NSUserDefaults.standardUserDefaults;
    BOOL full = [d boolForKey:kFullBleed];
    BOOL status = [d boolForKey:kStatusBarVisible];
    if (full) return status ? ScreenModeFullStatus : ScreenModeImmersive;
    return status ? ScreenModeSafe : ScreenModeImmersive;
}
// Seed every pre-existing profile once (upgrade), from interim
// per-profile/global dicts if present, else the legacy switches.
static void HSScreenMigrateExistingProfiles(NSArray<NSString *> *profileIDs) {
    NSUserDefaults *d = NSUserDefaults.standardUserDefaults;
    if ([d boolForKey:kScreenMigrated]) return;
    NSMutableDictionary *all = [[d dictionaryForKey:kScreenProfiles] mutableCopy]
        ?: [NSMutableDictionary dictionary];
    NSDictionary *interimPer = [d dictionaryForKey:kScreenPerProfile];
    NSDictionary *interimGlobal = [d dictionaryForKey:kScreenGlobal];
    for (NSString *pid in profileIDs) {
        if (!pid.length || all[pid]) continue;
        NSDictionary *flat = [interimPer[pid] isKindOfClass:NSDictionary.class]
            ? interimPer[pid] : interimGlobal;
        NSMutableDictionary *entry = [NSMutableDictionary dictionary];
        if ([flat isKindOfClass:NSDictionary.class]) {
            entry[@"mode"] = HSNum(flat[@"mode"], HSScreenMigratedMode());
            NSDictionary *orient = @{
                @"insetTop": HSNum(flat[@"insetTop"], 0),
                @"insetBottom": HSNum(flat[@"insetBottom"], 0),
                @"insetLeft": HSNum(flat[@"insetLeft"], 0),
                @"insetRight": HSNum(flat[@"insetRight"], 0),
                @"dockEdge": HSNum(flat[@"dockEdge"], 12),
                @"maxWidth": HSNum(flat[@"maxWidth"], 1100)};
            entry[@"portrait"] = orient;
            entry[@"landscape"] = orient;
        } else {
            entry[@"mode"] = @(HSScreenMigratedMode());
        }
        all[pid] = HSScreenEntrySanitized(entry);
    }
    [d setObject:all forKey:kScreenProfiles];
    [d setBool:YES forKey:kScreenMigrated];
}
static NSDictionary *HSScreenEntryForProfile(NSString *pid) {
    NSDictionary *all = [NSUserDefaults.standardUserDefaults
        dictionaryForKey:kScreenProfiles];
    NSDictionary *raw = pid.length && [all[pid] isKindOfClass:NSDictionary.class]
        ? all[pid] : nil;
    return HSScreenEntrySanitized(raw); // no entry -> safe + zeros
}
static NSDictionary *HSScreenEffectiveSettings(NSString *pid, BOOL landscape) {
    NSDictionary *entry = HSScreenEntryForProfile(pid);
    NSMutableDictionary *flat = [entry[landscape ? @"landscape" : @"portrait"]
        mutableCopy];
    flat[@"mode"] = entry[@"mode"];
    flat[@"allowIntrusion"] = entry[@"allowIntrusion"];
    flat[@"dockAutoFade"] = entry[@"dockAutoFade"];
    return flat;
}
static void HSScreenSaveSettings(NSDictionary *flat, NSString *pid, BOOL landscape) {
    if (!pid.length) return;
    NSUserDefaults *d = NSUserDefaults.standardUserDefaults;
    NSMutableDictionary *all = [[d dictionaryForKey:kScreenProfiles] mutableCopy]
        ?: [NSMutableDictionary dictionary];
    NSMutableDictionary *entry = [HSScreenEntryForProfile(pid) mutableCopy];
    entry[@"mode"] = HSNum(flat[@"mode"], 0);
    entry[@"allowIntrusion"] = @(HSBoolValue(flat[@"allowIntrusion"], NO));
    entry[@"dockAutoFade"] = @(HSBoolValue(flat[@"dockAutoFade"], YES));
    entry[landscape ? @"landscape" : @"portrait"] = @{
        @"insetTop": HSNum(flat[@"insetTop"], 0),
        @"insetBottom": HSNum(flat[@"insetBottom"], 0),
        @"insetLeft": HSNum(flat[@"insetLeft"], 0),
        @"insetRight": HSNum(flat[@"insetRight"], 0),
        @"dockEdge": HSNum(flat[@"dockEdge"], 12),
        @"maxWidth": HSNum(flat[@"maxWidth"], 1100)};
    all[pid] = HSScreenEntrySanitized(entry);
    [d setObject:all forKey:kScreenProfiles];
    // Keep legacy switches in sync for a possible downgrade.
    NSInteger mode = [entry[@"mode"] integerValue];
    [d setBool:mode != ScreenModeSafe forKey:kFullBleed];
    [d setBool:mode != ScreenModeImmersive forKey:kStatusBarVisible];
}
static void HSScreenDeleteProfile(NSString *pid) {
    if (!pid.length) return;
    NSUserDefaults *d = NSUserDefaults.standardUserDefaults;
    NSMutableDictionary *all = [[d dictionaryForKey:kScreenProfiles] mutableCopy];
    if (!all) return;
    [all removeObjectForKey:pid];
    [d setObject:all forKey:kScreenProfiles];
}
static void HSScreenCopyProfile(NSString *src, NSString *dst) {
    if (!src.length || !dst.length) return;
    NSUserDefaults *d = NSUserDefaults.standardUserDefaults;
    NSMutableDictionary *all = [[d dictionaryForKey:kScreenProfiles] mutableCopy]
        ?: [NSMutableDictionary dictionary];
    all[dst] = HSScreenEntryForProfile(src);
    [d setObject:all forKey:kScreenProfiles];
}

static void HSRegisterDefaults(void) {
    [NSUserDefaults.standardUserDefaults registerDefaults:@{
        kDockMode: @(DockModeAuto),
        kDockSize: @1, // M
        kDockIdleOpacity: @0.35,
        kDockSide: @"right",
        kDockYRatio: @0.72,
        kDockEdgeTap: @YES,
        kDockTwoFinger: @NO,
        kDockLongPress: @YES,
        kStatusBarVisible: @YES,
        kOrientationMode: @0,
        kFullBleed: @NO,
        kPageZoom: @1.0,
        kDesktopUA: @NO,
        kKeepAwake: @NO,
        kAllowHTTP: @YES,
        kSPAFallback: @YES,
        kCrossOriginIsolation: @NO,
        kGlassQuality: @0, // auto
        kPerfMode: @(HSPerfModeBalanced), // global performance mode
        kSuspendedExpanded: @YES, // v3.4.1: previews expanded by default
    }];
}


#pragma mark - GitHub links + update self-check (v3.6.1)

// Canonical project links, shared by Settings > About rows and the
// update reminder. All open in the system browser (never in-app),
// except the install-source URL which is copied to the pasteboard.
static NSString * const kHSGitHubRepoURL =
    @"https://github.com/xiaoyuzhou21/htmlshell-ios";
static NSString * const kHSGitHubLatestReleaseURL =
    @"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/latest";
static NSString * const kHSGitHubIssuesURL =
    @"https://github.com/xiaoyuzhou21/htmlshell-ios/issues";
static NSString * const kHSInstallSourceURL =
    @"https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json";
static NSString * const kHSGamesRepoURL =
    @"https://github.com/xiaoyuzhou21/stardock-games";
static NSString * const kHSMirrorReadmeURL =
    @"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/README.md";
static NSString * const kHSInstallPageURL =
    @"https://xiaoyuzhou21.github.io/htmlshell-ios/";
static NSString * const kHSGitHubLatestReleaseAPIURL =
    @"https://api.github.com/repos/xiaoyuzhou21/htmlshell-ios/releases/latest";
// Mirror copies of the repo-root version.json ({"tag","ios",
// "android","desktop","releaseUrl",...}). 国内便利：镜像优先竞速
// (jsDelivr 三节点 + Statically), raw 与 GitHub API 殿后；
// api.github.com 在国内常慢/不通，不再让用户先等它超时。
static NSString * const kHSVersionJSONJSDelivrURL =
    @"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json";
static NSString * const kHSVersionJSONFastlyURL =
    @"https://fastly.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json";
static NSString * const kHSVersionJSONGcoreURL =
    @"https://gcore.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json";
static NSString * const kHSVersionJSONStaticallyURL =
    @"https://cdn.statically.io/gh/xiaoyuzhou21/htmlshell-ios/main/version.json";
static NSString * const kHSVersionJSONJSDMirrorURL =
    @"https://cdn.jsdmirror.com/gh/xiaoyuzhou21/htmlshell-ios@main/version.json";
static NSString * const kHSVersionJSONRawURL =
    @"https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/version.json";
// 优选线路 + 更新离线缓存（首启竞速测速，7 天有效）
static NSString * const kHSNetPrefHost = @"net.prefHost";
static NSString * const kHSNetPrefMs = @"net.prefMs";
static NSString * const kHSNetPrefAt = @"net.prefAt";
static NSString * const kHSUpdateCacheCandidate = @"update.cacheCandidate";
static NSString * const kHSUpdateCacheTag = @"update.cacheTag";
static NSString * const kHSUpdateCacheURL = @"update.cacheURL";
static NSString * const kHSUpdateCacheAt = @"update.cacheAt";
static NSString *HSRouteIDForURLString(NSString *url) {
    if ([url containsString:@"fastly.jsdelivr.net"]) return @"jsdelivr-fastly";
    if ([url containsString:@"gcore.jsdelivr.net"]) return @"jsdelivr-gcore";
    if ([url containsString:@"cdn.jsdelivr.net"]) return @"jsdelivr";
    if ([url containsString:@"cdn.statically.io"]) return @"statically";
    if ([url containsString:@"cdn.jsdmirror.com"]) return @"jsdmirror";
    if ([url containsString:@"raw.githubusercontent.com"]) return @"raw";
    if ([url containsString:@"api.github.com"]) return @"github-api";
    return @"other";
}
// 官方精选包镜像候选（任一镜像形态进、镜像优先出）；非官方原样。
static NSArray<NSURL *> *HSMirrorCandidateURLs(NSURL *url) {
    NSString *u = url.absoluteString ?: @"";
    NSArray<NSString *> *prefixes = @[
        @"https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/",
        @"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/",
        @"https://fastly.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/",
        @"https://gcore.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/",
        @"https://cdn.statically.io/gh/xiaoyuzhou21/stardock-games/main/",
        @"https://cdn.jsdmirror.com/gh/xiaoyuzhou21/stardock-games@main/",
    ];
    for (NSString *prefix in prefixes) {
        if ([u hasPrefix:prefix]) {
            NSString *path = [u substringFromIndex:prefix.length];
            NSMutableArray<NSURL *> *out = [NSMutableArray array];
            for (NSString *base in @[
                    @"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/",
                    @"https://fastly.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/",
                    @"https://cdn.jsdmirror.com/gh/xiaoyuzhou21/stardock-games@main/",
                    @"https://gcore.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/",
                    @"https://cdn.statically.io/gh/xiaoyuzhou21/stardock-games/main/",
                    @"https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/"]) {
                NSURL *cand = [NSURL URLWithString:
                    [base stringByAppendingString:path]];
                if (cand) [out addObject:cand];
            }
            // 优选线路排最前（7 天内测速结果）
            NSUserDefaults *defs = NSUserDefaults.standardUserDefaults;
            NSString *pref = [defs stringForKey:kHSNetPrefHost];
            NSTimeInterval prefAt = [defs doubleForKey:kHSNetPrefAt];
            NSTimeInterval prefAge =
                NSDate.date.timeIntervalSince1970 - prefAt;
            if (pref.length && prefAge >= 0
                    && prefAge <= 7 * 24 * 3600) {
                for (NSUInteger i = 1; i < out.count; i++) {
                    if ([HSRouteIDForURLString(out[i].absoluteString)
                            isEqualToString:pref]) {
                        NSURL *hit = out[i];
                        [out removeObjectAtIndex:i];
                        [out insertObject:hit atIndex:0];
                        break;
                    }
                }
            }
            return out;
        }
    }
    return url ? @[url] : @[];
}
// Tag the user chose "don't remind me about this version" for; the
// silent launch check stays quiet for exactly that tag (a manual
// check still shows it, and a newer tag reminds again).
static NSString * const kUpdateIgnoredTag = @"update.ignoredTag";
static NSString * const kUpdateSnoozedTag = @"update.snoozedTag";
static NSString * const kUpdateSnoozedDay = @"update.snoozedDay";

// Update-check race order: mirrors first, GitHub API last.
// Mirrors can lag (CDN cache on @main), so the race keeps a
// grace window after the first answer and the highest version
// wins -- a stale mirror cannot hide a live update, and a dead
// api.github.com no longer blocks mainland users up front.
// The remembered fastest route (first-launch probe) goes first.
static NSArray<NSDictionary *> *HSUpdateCheckSources(void) {
    NSMutableArray<NSDictionary *> *sources = [@[
        @{@"name": @"jsdelivr",
          @"url": kHSVersionJSONJSDelivrURL, @"kind": @"version"},
        @{@"name": @"jsdelivr-fastly",
          @"url": kHSVersionJSONFastlyURL, @"kind": @"version"},
        @{@"name": @"jsdmirror",
          @"url": kHSVersionJSONJSDMirrorURL, @"kind": @"version"},
        @{@"name": @"jsdelivr-gcore",
          @"url": kHSVersionJSONGcoreURL, @"kind": @"version"},
        @{@"name": @"statically",
          @"url": kHSVersionJSONStaticallyURL, @"kind": @"version"},
        @{@"name": @"raw",
          @"url": kHSVersionJSONRawURL, @"kind": @"version"},
        @{@"name": @"github-api",
          @"url": kHSGitHubLatestReleaseAPIURL, @"kind": @"github"},
    ] mutableCopy];
    NSUserDefaults *defs = NSUserDefaults.standardUserDefaults;
    NSString *pref = [defs stringForKey:kHSNetPrefHost];
    NSTimeInterval prefAt = [defs doubleForKey:kHSNetPrefAt];
    NSTimeInterval prefAge = NSDate.date.timeIntervalSince1970 - prefAt;
    if (pref.length && prefAge >= 0 && prefAge <= 7 * 24 * 3600) {
        for (NSUInteger i = 1; i < sources.count; i++) {
            if ([sources[i][@"name"] isEqualToString:pref]) {
                NSDictionary *hit = sources[i];
                [sources removeObjectAtIndex:i];
                [sources insertObject:hit atIndex:0];
                break;
            }
        }
    }
    return sources;
}

static void HSOpenExternalURLString(NSString *urlString,
                                    void (^completion)(BOOL ok)) {
    NSURL *url = [NSURL URLWithString:urlString ?: @""];
    if (!url || ![url.scheme isEqualToString:@"https"]) {
        if (completion) completion(NO);
        return;
    }
    [UIApplication.sharedApplication openURL:url options:@{}
        completionHandler:^(BOOL ok) {
            if (completion) completion(ok);
        }];
}

// Leading numeric version -> components ("v3.6.1" -> [3,6,1],
// "3.7.0-beta" -> [3,7,0]); nil when there is no leading number.
static NSArray<NSNumber *> *HSVersionComponents(NSString *version) {
    if (![version isKindOfClass:NSString.class]) return nil;
    NSString *v = [version stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if ([v hasPrefix:@"v"] || [v hasPrefix:@"V"])
        v = [v substringFromIndex:1];
    NSMutableArray<NSNumber *> *parts = [NSMutableArray array];
    NSUInteger i = 0;
    while (i < v.length) {
        NSUInteger start = i;
        while (i < v.length) {
            unichar c = [v characterAtIndex:i];
            if (c < '0' || c > '9') break;
            i++;
        }
        if (start == i) return nil; // empty segment ("3..1", "abc")
        [parts addObject:@([[v substringWithRange:
            NSMakeRange(start, i - start)] integerValue])];
        if (i < v.length && [v characterAtIndex:i] == '.') {
            i++;
            if (i >= v.length) return nil; // trailing dot
            continue;
        }
        // Strict: any suffix ("-beta", "beta", ".4" handled above
        // as a 4th component) rejects the whole string; garbage
        // must not truncate into a comparable version.
        if (i < v.length) return nil;
        break;
    }
    return (parts.count >= 2 && parts.count <= 3) ? parts : nil;
}

// Numeric-segment compare, missing segments count as 0
// ("3.6" == "3.6.0" < "3.6.1" < "3.7" < "3.10").
static NSComparisonResult HSCompareVersions(NSString *a, NSString *b) {
    NSArray<NSNumber *> *ca = HSVersionComponents(a);
    NSArray<NSNumber *> *cb = HSVersionComponents(b);
    if (!ca || !cb) return NSOrderedSame;
    NSUInteger n = MAX(ca.count, cb.count);
    for (NSUInteger i = 0; i < n; i++) {
        NSInteger va = i < ca.count ? ca[i].integerValue : 0;
        NSInteger vb = i < cb.count ? cb[i].integerValue : 0;
        if (va != vb)
            return va > vb ? NSOrderedDescending : NSOrderedAscending;
    }
    return NSOrderedSame;
}

#pragma mark - .stardock package format (v3.7)

// A .stardock package is a ZIP whose root carries manifest.json with
// formatVersion=1. Fields: name, version, author, description, icon
// (in-package relative path), entry (default index.html), permissions
// (subset of the enum below; undeclared = denied at runtime), lan
// {supported, required, protocol}, minAppVersion, themeColor.
// A plain ZIP/folder/HTML without such a manifest is undeclared
// content: import requires the undeclared-permission confirmation
// and runs with HSUndeclaredDefaultPermissions only (network +
// storage; sensitive permissions denied, same as undeclared in a
// package). In particular a PWA manifest.json (no formatVersion)
// is NOT treated as a package manifest. Permission confirmation
// is not a complete sandbox (see SECURITY.md).
static NSArray<NSString *> *HSPackagePermissionNames(void) {
    // Canonical list: HSPermissionCore.h hs_perm_names (keep in
    // sync with api/permission-core.js PERMISSIONS). Built once:
    // this used to allocate a fresh 16-element array per call,
    // and permission checks call it on every gate.
    static NSArray<NSString *> *names;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        NSMutableArray<NSString *> *built =
            [NSMutableArray arrayWithCapacity:HS_PERM_COUNT];
        for (int i = 0; i < HS_PERM_COUNT; i++)
            [built addObject:
                [NSString stringWithUTF8String:hs_perm_names[i]]];
        names = [built copy];
    });
    return names;
}
static NSString *HSCanonicalPermission(NSString *raw) {
    if (![raw isKindOfClass:NSString.class]) return nil;
    NSString *trimmed = [raw stringByTrimmingCharactersInSet:
        NSCharacterSet.whitespaceAndNewlineCharacterSet];
    for (NSString *perm in HSPackagePermissionNames()) {
        if ([perm caseInsensitiveCompare:trimmed] == NSOrderedSame)
            return perm;
    }
    return nil;
}
static BOOL HSPermissionIsSensitive(NSString *perm) {
    return hs_perm_is_sensitive(
        hs_perm_index(perm.UTF8String)) ? YES : NO;
}
static NSString *HSDefaultTier(NSString *perm) {
    switch (hs_perm_default_tier(hs_perm_index(perm.UTF8String))) {
        case HS_PERM_TIER_ONCE: return @"once";
        case HS_PERM_TIER_SESSION: return @"session";
        default: return @"always";
    }
}
static NSDictionary *HSDefaultTiers(NSArray *declared) {
    NSMutableDictionary *out = [NSMutableDictionary dictionary];
    for (NSString *perm in declared) out[perm] = HSDefaultTier(perm);
    return out;
}
static NSArray<NSString *> *HSNormalizeAllowlist(id raw) {
    if (![raw isKindOfClass:NSArray.class]) return nil;
    NSMutableArray<NSString *> *out = [NSMutableArray array];
    NSRegularExpression *re = [NSRegularExpression
        regularExpressionWithPattern:
            @"^(\\*\\.)?[a-z0-9]([a-z0-9-]*[a-z0-9])?"
            @"(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$"
        options:0 error:nil];
    for (id item in (NSArray *)raw) {
        if (![item isKindOfClass:NSString.class]) continue;
        NSString *host = [[(NSString *)item
            stringByTrimmingCharactersInSet:
                NSCharacterSet.whitespaceCharacterSet] lowercaseString];
        if ([host hasSuffix:@"."])
            host = [host substringToIndex:host.length - 1];
        if (![re firstMatchInString:host options:0
                              range:NSMakeRange(0, host.length)])
            continue;
        if (![out containsObject:host]) [out addObject:host];
        if (out.count >= 64) break;
    }
    return out;
}
static BOOL HSHostMatchesAllowlist(NSString *host, NSArray *allowlist) {
    if (!allowlist) return YES;
    NSString *h = host.lowercaseString ?: @"";
    if ([h hasSuffix:@"."]) h = [h substringToIndex:h.length - 1];
    if (!h.length) return NO;
    for (NSString *rule in allowlist) {
        if ([rule hasPrefix:@"*."]) {
            if ([h hasSuffix:[rule substringFromIndex:1]] &&
                [h componentsSeparatedByString:@"."].count ==
                    [rule componentsSeparatedByString:@"."].count)
                return YES;
        } else if ([h isEqualToString:rule]) return YES;
    }
    return NO;
}
// Access log: metadata-only encoded entries "t|type|perm|host|result|detail"
static NSString *HSEncodeLogEntry(NSString *type, NSString *perm,
                                  NSString *host, NSString *result,
                                  NSString *detail) {
    NSMutableString *cleanDetail = [NSMutableString string];
    for (NSUInteger i = 0; i < detail.length && cleanDetail.length < 80;
         i++) {
        unichar c = [detail characterAtIndex:i];
        if ((c >= 'a' && c <= 'z') || c == ' ' || c == '_' || c == '-')
            [cleanDetail appendFormat:@"%C", c];
    }
    NSString *cleanHost = @"";
    if (host.length && host.length <= 253) {
        NSMutableCharacterSet *allowed =
            [NSCharacterSet alphanumericCharacterSet].mutableCopy;
        [allowed addCharactersInString:@".-"];
        if ([host rangeOfCharacterFromSet:allowed.invertedSet].location
                == NSNotFound)
            cleanHost = host.lowercaseString;
    }
    return [NSString stringWithFormat:@"%lld|%@|%@|%@|%@|%@",
        (long long)NSDate.date.timeIntervalSince1970, type ?: @"",
        [HSPackagePermissionNames() containsObject:perm] ? perm : @"",
        cleanHost,
        [@[@"allow", @"deny"] containsObject:result] ? result : @"",
        cleanDetail];
}
static NSArray *HSPruneLog(NSArray *log) {
    NSMutableArray *out = [NSMutableArray array];
    NSTimeInterval cutoff = NSDate.date.timeIntervalSince1970 -
        90.0 * 24 * 3600;
    for (id item in log ?: @[]) {
        if (![item isKindOfClass:NSString.class]) continue;
        double t = [(NSString *)item doubleValue];
        if (t >= cutoff) [out addObject:item];
    }
    if (out.count > 1000)
        return [out subarrayWithRange:
            NSMakeRange(out.count - 1000, 1000)];
    return out;
}
// Baseline for content with no manifest declaration (three
// platforms agree): network + profile-isolated storage only.
// lan/camera/microphone/location/clipboard/downloads/notifications
// are denied by default, exactly as when a .stardock package does
// not declare them — no manifest never grants more than declaring.
static NSArray<NSString *> *HSUndeclaredDefaultPermissions(void) {
    return @[@"network", @"storage"];
}
// Effective permission set for a profile: the stored declared set
// when present. A present-but-corrupt pkgPermissions record, or a
// package identity (pkgId) whose permission record is missing,
// falls back to ZERO permissions -- never silently re-granted the
// undeclared baseline. Only explicit undeclared content and legacy
// plain profiles (no package identity) get the defaults.
static NSArray<NSString *> *HSProfileDeclaredPermissions(
        NSDictionary *profile) {
    id declared = profile[@"pkgPermissions"];
    if ([declared isKindOfClass:NSArray.class]) return declared;
    if (declared != nil) return @[]; // corrupt record: zero
    if ([profile[@"pkgId"] isKindOfClass:NSString.class] &&
        [profile[@"pkgId"] length] &&
        ![profile[@"pkgUndeclared"] boolValue])
        return @[]; // package permissions lost: zero
    return HSUndeclaredDefaultPermissions();
}
// Effective = declared ∩ granted (granted missing = on, legacy
// migration; explicit NO = revoked). See docs/permission-audit.md.
// Computed as a bitmask (HSPermissionCore.h); the array form is
// derived from the mask so both consumers share one semantics.
static HSPermMask HSProfileEffectivePermissionMask(
        NSDictionary *profile) {
    NSArray *declared = HSProfileDeclaredPermissions(profile);
    NSDictionary *granted =
        [profile[@"pkgGranted"] isKindOfClass:NSDictionary.class]
            ? profile[@"pkgGranted"] : nil;
    HSPermMask declaredMask = 0;
    HSPermMask revokedMask = 0;
    for (id item in declared) {
        if (![item isKindOfClass:NSString.class]) continue;
        declaredMask |= hs_perm_bit(
            hs_perm_index([(NSString *)item UTF8String]));
    }
    for (NSString *perm in HSPackagePermissionNames()) {
        if (granted && [granted[perm] isKindOfClass:NSNumber.class] &&
            ![(NSNumber *)granted[perm] boolValue])
            revokedMask |= hs_perm_bit(hs_perm_index(perm.UTF8String));
    }
    return hs_perm_effective_mask(declaredMask, revokedMask);
}
static NSArray<NSString *> *HSProfileEffectivePermissions(
        NSDictionary *profile) {
    HSPermMask mask = HSProfileEffectivePermissionMask(profile);
    NSMutableArray *out = [NSMutableArray array];
    for (NSString *perm in HSPackagePermissionNames())
        if (hs_perm_mask_allows(mask, hs_perm_index(perm.UTF8String)))
            [out addObject:perm];
    return out;
}

// ---- StarDock API v2: widget / NFC / background sync host ----
// Entitlements are read from the embedded provisioning profile
// (the unsigned IPA carries none; the user's signing profile
// decides). capabilities() therefore reports widget/NFC true
// only when the signed build can actually do them — never
// optimistically.
static NSDictionary *HSEntitlements(void) {
    static NSDictionary *cached;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        cached = @{};
        NSString *path = [NSBundle.mainBundle.bundlePath
            stringByAppendingPathComponent:
                @"embedded.mobileprovision"];
        NSData *data = HSLimitedFileData(path, 4 * 1024 * 1024, NULL);
        if (!data.length) return;
        // The profile is a CMS blob wrapping an XML plist.
        NSString *text = [[NSString alloc] initWithData:data
            encoding:NSISOLatin1StringEncoding];
        NSRange start = [text rangeOfString:@"<?xml"];
        NSRange end = [text rangeOfString:@"</plist>"];
        if (start.location == NSNotFound ||
            end.location == NSNotFound ||
            end.location <= start.location) return;
        NSString *xml = [text substringWithRange:NSMakeRange(
            start.location,
            end.location + end.length - start.location)];
        id plist = [NSPropertyListSerialization
            propertyListWithData:
                [xml dataUsingEncoding:NSUTF8StringEncoding]
            options:0 format:nil error:nil];
        id ent = [plist isKindOfClass:NSDictionary.class]
            ? plist[@"Entitlements"] : nil;
        if ([ent isKindOfClass:NSDictionary.class]) cached = ent;
    });
    return cached;
}
static NSString *HSAppGroupID(void) {
    NSString *bundleID = NSBundle.mainBundle.bundleIdentifier
        ?: @"com.mystar.htmlshell";
    return [@"group." stringByAppendingString:bundleID];
}
static BOOL HSHasAppGroup(void) {
    id groups = HSEntitlements()
        [@"com.apple.security.application-groups"];
    return [groups isKindOfClass:NSArray.class] &&
        [groups containsObject:HSAppGroupID()];
}
static BOOL HSWidgetExtensionPresent(void) {
    NSString *plugIns = [NSBundle.mainBundle.bundlePath
        stringByAppendingPathComponent:@"PlugIns"];
    NSArray *items = [NSFileManager.defaultManager
        contentsOfDirectoryAtPath:plugIns error:nil];
    for (NSString *item in items) {
        if ([item hasSuffix:@".appex"]) return YES;
    }
    return NO;
}
// WidgetKit needs both the Swift extension (only the macOS/
// Xcode build path embeds it; the Linux ObjC chain cannot
// compile SwiftUI) and an App Group to share pushed data.
static BOOL HSWidgetAvailable(void) {
    return HSWidgetExtensionPresent() && HSHasAppGroup();
}
static BOOL HSNFCEntitled(void) {
    id formats = HSEntitlements()
        [@"com.apple.developer.nfc.readersession.formats"];
    return [formats isKindOfClass:NSArray.class] &&
        [formats containsObject:@"NDEF"];
}
static BOOL HSNFCavailable(void) {
    return NFCNDEFReaderSession.readingAvailable && HSNFCEntitled();
}

// Background sync registrations: defaults dict keyed
// "profileID:tag" -> {profileId, tag, url, minIntervalMinutes,
// requiresNetwork, requiresCharging, registeredAt, nextAt,
// lastFiredAt, lastStatus}. Pending fired events queue under
// shell.syncPending for backgroundSync.onSync() to pull.
static NSString * const kHSSyncRefreshTaskID =
    @"com.mystar.htmlshell.sync.refresh";
static NSString * const kHSSyncProcessingTaskID =
    @"com.mystar.htmlshell.sync.processing";
static NSMutableDictionary *HSSyncRegistrations(void) {
    NSDictionary *stored = [NSUserDefaults.standardUserDefaults
        dictionaryForKey:@"shell.syncRegistrations"];
    NSMutableDictionary *out = [NSMutableDictionary dictionary];
    for (NSString *key in stored) {
        id reg = stored[key];
        if ([reg isKindOfClass:NSDictionary.class]) {
            out[key] = [reg mutableCopy];
        }
    }
    return out;
}
static void HSSaveSyncRegistrations(NSDictionary *regs) {
    [NSUserDefaults.standardUserDefaults
        setObject:regs forKey:@"shell.syncRegistrations"];
}
static void HSRecordSyncFired(NSString *profileID, NSString *tag,
                              NSString *status) {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    NSMutableArray *pending = [[defaults
        arrayForKey:@"shell.syncPending"] mutableCopy]
        ?: [NSMutableArray array];
    [pending addObject:@{
        @"profileId": profileID ?: @"?",
        @"tag": tag ?: @"",
        @"firedAt": @(NSDate.date.timeIntervalSince1970 * 1000),
        @"source": @"bg-task-scheduler",
        @"status": status ?: @"fired",
    }];
    while (pending.count > 64) [pending removeObjectAtIndex:0];
    [defaults setObject:pending forKey:@"shell.syncPending"];
}
// Hand the schedule to the OS. BGAppRefreshTask for plain
// periodic wake-ups, BGProcessingTask when charging/network
// constraints are asked for. The system decides the actual
// moment (earliestBeginDate is a floor, not a promise).
static BOOL HSSubmitSyncTasks(void) {
    NSDictionary *regs = HSSyncRegistrations();
    if (!regs.count) {
        [BGTaskScheduler.sharedScheduler
            cancelTaskRequestWithIdentifier:kHSSyncRefreshTaskID];
        [BGTaskScheduler.sharedScheduler
            cancelTaskRequestWithIdentifier:kHSSyncProcessingTaskID];
        return YES;
    }
    NSTimeInterval earliest = 0;
    BOOL needsProcessing = NO;
    BOOL needsNetwork = NO;
    BOOL needsCharging = NO;
    for (NSString *key in regs) {
        NSDictionary *reg = regs[key];
        NSTimeInterval nextAt = [reg[@"nextAt"] doubleValue];
        if (nextAt > 0 && (earliest == 0 || nextAt < earliest)) {
            earliest = nextAt;
        }
        if ([reg[@"requiresCharging"] boolValue]) {
            needsProcessing = YES;
            needsCharging = YES;
        }
        if ([reg[@"requiresNetwork"] boolValue]) needsNetwork = YES;
    }
    NSDate *begin = earliest > 0
        ? [NSDate dateWithTimeIntervalSince1970:earliest]
        : [NSDate dateWithTimeIntervalSinceNow:15 * 60];
    if ([begin timeIntervalSinceNow] < 60) {
        begin = [NSDate dateWithTimeIntervalSinceNow:60];
    }
    // Performance mode / thermal deferral: saver and serious or
    // critical heat postpone background sync (never drop it; the
    // registration and its nextAt are untouched, only the OS
    // wake-up floor moves).
    int deferMinutes = hs_perf_background_defer_minutes(
        (int)HSPerfEffectiveMode(), (int)HSPerfThermalLevel());
    if (deferMinutes > 0) {
        NSDate *deferred = [NSDate dateWithTimeIntervalSinceNow:
            deferMinutes * 60];
        if ([deferred compare:begin] == NSOrderedDescending)
            begin = deferred;
    }
    NSError *error = nil;
    if (needsProcessing) {
        BGProcessingTaskRequest *request =
            [[BGProcessingTaskRequest alloc]
                initWithIdentifier:kHSSyncProcessingTaskID];
        request.earliestBeginDate = begin;
        request.requiresNetworkConnectivity = needsNetwork;
        request.requiresExternalPower = needsCharging;
        return [BGTaskScheduler.sharedScheduler
            submitTaskRequest:request error:&error];
    }
    BGAppRefreshTaskRequest *request =
        [[BGAppRefreshTaskRequest alloc]
            initWithIdentifier:kHSSyncRefreshTaskID];
    request.earliestBeginDate = begin;
    return [BGTaskScheduler.sharedScheduler
        submitTaskRequest:request error:&error];
}
// Re-check network permission + allowlist at fire time from
// profiles.json, so a revocation after registration stops
// the host-side GET even though the page is not running.
static BOOL HSSyncNetworkAllowed(NSString *profileID, NSURL *url) {
    NSString *path = [[DocumentsDirectory()
        stringByAppendingPathComponent:@"Profiles"]
        stringByAppendingPathComponent:@"profiles.json"];
    NSData *data = HSLimitedFileData(path, 4 * 1024 * 1024, NULL);
    id parsed = data ? [NSJSONSerialization
        JSONObjectWithData:data options:0 error:nil] : nil;
    NSArray *profiles = [parsed isKindOfClass:NSArray.class]
        ? parsed : parsed[@"profiles"];
    if (![profiles isKindOfClass:NSArray.class]) return NO;
    for (NSDictionary *profile in profiles) {
        if (![profile isKindOfClass:NSDictionary.class] ||
            ![profile[@"id"] isEqual:profileID]) continue;
        NSArray *effective = HSProfileEffectivePermissions(profile);
        if (![effective containsObject:@"network"] ||
            ![effective containsObject:@"backgroundSync"]) {
            return NO;
        }
        NSArray *allowlist =
            [profile[@"pkgNetworkAllowlist"]
                isKindOfClass:NSArray.class]
                ? profile[@"pkgNetworkAllowlist"] : nil;
        if (!allowlist) return YES;
        if (HSHostMatchesAllowlist(url.host, allowlist)) return YES;
        NSArray *userAllow =
            [profile[@"pkgUserAllowlist"]
                isKindOfClass:NSArray.class]
                ? profile[@"pkgUserAllowlist"] : nil;
        return userAllow &&
            HSHostMatchesAllowlist(url.host, userAllow);
    }
    return NO;
}
// System wake-up handler: fetch due registrations' https
// endpoints host-side, queue fired events, reschedule.
// Page JS never runs here.
static void HSHandleSyncTask(BGTask *task) {
    HSSubmitSyncTasks(); // schedule the next wake-up first
    NSMutableDictionary *regs = HSSyncRegistrations();
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    NSMutableArray *due = [NSMutableArray array];
    for (NSString *key in regs) {
        NSDictionary *reg = regs[key];
        if ([reg[@"nextAt"] doubleValue] <= now + 60) {
            [due addObject:key];
        }
    }
    if (!due.count) {
        [task setTaskCompletedWithSuccess:YES];
        return;
    }
    __block NSInteger remaining = due.count;
    __block BOOL completed = NO;
    NSLock *lock = [[NSLock alloc] init];
    void (^complete)(BOOL) = ^(BOOL success) {
        [lock lock];
        BOOL first = !completed;
        completed = YES;
        [lock unlock];
        if (first) [task setTaskCompletedWithSuccess:success];
    };
    void (^finishOne)(void) = ^{
        [lock lock];
        BOOL last = --remaining <= 0;
        [lock unlock];
        if (last) complete(YES);
    };
    __weak BGTask *weakTask = task;
    task.expirationHandler = ^{
        (void)weakTask;
        complete(NO);
    };
    for (NSString *key in due) {
        NSMutableDictionary *reg = regs[key];
        NSString *profileID = reg[@"profileId"] ?: @"?";
        NSString *tag = reg[@"tag"] ?: @"";
        NSInteger interval = MAX(15, MIN(1440,
            [reg[@"minIntervalMinutes"] integerValue] ?: 60));
        reg[@"nextAt"] = @(now + interval * 60);
        reg[@"lastFiredAt"] = @(now * 1000);
        NSString *urlString = reg[@"url"];
        NSURL *url = urlString.length
            ? [NSURL URLWithString:urlString] : nil;
        if (!url) {
            reg[@"lastStatus"] = @"fired";
            HSRecordSyncFired(profileID, tag, @"fired");
            finishOne();
            continue;
        }
        if (![url.scheme.lowercaseString isEqualToString:@"https"] ||
            !HSSyncNetworkAllowed(profileID, url)) {
            reg[@"lastStatus"] = @"denied";
            HSRecordSyncFired(profileID, tag, @"denied");
            finishOne();
            continue;
        }
        NSMutableURLRequest *request =
            [NSMutableURLRequest requestWithURL:url];
        request.timeoutInterval = 20;
        [request setValue:@"StarDock-Sync"
            forHTTPHeaderField:@"User-Agent"];
        NSURLSessionDataTask *dataTask =
            [NSURLSession.sharedSession
                dataTaskWithRequest:request
                completionHandler:^(NSData *data,
                                    NSURLResponse *response,
                                    NSError *error) {
            NSString *status = error ? @"error"
                : [NSString stringWithFormat:@"http-%ld",
                    (long)[(NSHTTPURLResponse *)response
                        statusCode]];
            NSMutableDictionary *latest = HSSyncRegistrations();
            NSMutableDictionary *entry = latest[key];
            if (entry) {
                entry[@"lastStatus"] = status;
                HSSaveSyncRegistrations(latest);
            }
            HSRecordSyncFired(profileID, tag, status);
            finishOne();
        }];
        [dataTask resume];
    }
    HSSaveSyncRegistrations(regs);
}

static NSString *HSProfileTier(NSDictionary *profile, NSString *perm) {
    NSDictionary *tiers =
        [profile[@"pkgTiers"] isKindOfClass:NSDictionary.class]
            ? profile[@"pkgTiers"] : nil;
    if (!tiers) return @"always"; // legacy migration
    NSString *tier = tiers[perm];
    if ([@[@"always", @"session", @"once"] containsObject:tier])
        return tier;
    return HSDefaultTier(perm);
}
static NSString *HSPackagePermissionDisplayName(NSString *permission) {
    if ([permission isEqualToString:@"network"])
        return NSLocalizedString(@"网络", nil);
    if ([permission isEqualToString:@"lan"])
        return NSLocalizedString(@"局域网联机", nil);
    if ([permission isEqualToString:@"storage"])
        return NSLocalizedString(@"本地存储", nil);
    if ([permission isEqualToString:@"camera"])
        return NSLocalizedString(@"摄像头", nil);
    if ([permission isEqualToString:@"microphone"])
        return NSLocalizedString(@"麦克风", nil);
    if ([permission isEqualToString:@"location"])
        return NSLocalizedString(@"定位", nil);
    if ([permission isEqualToString:@"clipboard"])
        return NSLocalizedString(@"剪贴板", nil);
    if ([permission isEqualToString:@"downloads"])
        return NSLocalizedString(@"下载", nil);
    if ([permission isEqualToString:@"notifications"])
        return NSLocalizedString(@"通知", nil);
    if ([permission isEqualToString:@"sensors"])
        return NSLocalizedString(@"传感器", nil);
    if ([permission isEqualToString:@"bluetooth"])
        return NSLocalizedString(@"蓝牙", nil);
    if ([permission isEqualToString:@"nfc"])
        return NSLocalizedString(@"NFC", nil);
    if ([permission isEqualToString:@"secureStore"])
        return NSLocalizedString(@"加密存储", nil);
    if ([permission isEqualToString:@"backgroundSync"])
        return NSLocalizedString(@"后台同步", nil);
    if ([permission isEqualToString:@"files"])
        return NSLocalizedString(@"文件", nil);
    if ([permission isEqualToString:@"photos"])
        return NSLocalizedString(@"相册", nil);
    return permission ?: @"";
}
// Relative in-package path, or nil when unsafe (absolute, "..", "\").
static NSString *HSPackageSafeRelativePath(id value) {
    // Aligned with desktop shared.js sanitizeEntryPath: no
    // absolute/drive/backslash paths, no "..", no colon (ADS),
    // no control chars, no trailing dot/space segments, no
    // Windows reserved device names.
    if (![value isKindOfClass:NSString.class]) return nil;
    NSString *path = [(NSString *)value
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!path.length || [path hasPrefix:@"/"] ||
        [path containsString:@"\\"] || [path isEqualToString:@"."])
        return nil;
    if (path.length >= 2 &&
        [path characterAtIndex:1] == ':')
        return nil;
    BOOL anySegment = NO;
    for (NSString *part in [path componentsSeparatedByString:@"/"]) {
        if (!part.length || [part isEqualToString:@"."]) continue;
        anySegment = YES;
        if ([part isEqualToString:@".."] ||
            [part hasSuffix:@"."] || [part hasSuffix:@" "])
            return nil;
        for (NSUInteger i = 0; i < part.length; i++) {
            unichar c = [part characterAtIndex:i];
            if (c < 0x20 || c == 0x7f || c == ':') return nil;
        }
        NSString *base = [[part componentsSeparatedByString:@"."]
            .firstObject lowercaseString];
        static NSSet<NSString *> *reserved;
        static dispatch_once_t once;
        dispatch_once(&once, ^{
            reserved = [NSSet setWithArray:@[
                @"con", @"prn", @"aux", @"nul",
                @"com1", @"com2", @"com3", @"com4", @"com5",
                @"com6", @"com7", @"com8", @"com9",
                @"lpt1", @"lpt2", @"lpt3", @"lpt4", @"lpt5",
                @"lpt6", @"lpt7", @"lpt8", @"lpt9"]];
        });
        if ([reserved containsObject:base]) return nil;
    }
    return anySegment ? path : nil;
}
static NSString *HSPackageString(id value, NSUInteger maxLength) {
    return HSSanitizedDisplayString(value, maxLength);
}
// Normalized manifest from <staging>/manifest.json, or nil when the
// staging tree is not a .stardock package. When required (.stardock
// extension) a missing/invalid manifest sets *errorOut instead of
// silently importing; an unsupported formatVersion always errors.
static NSDictionary *HSPackageManifestAtStaging(NSString *staging,
                                                BOOL required,
                                                NSError **errorOut) {
    NSString *path = [staging
        stringByAppendingPathComponent:@"manifest.json"];
    // Stat first: a near-2GiB manifest.json must be rejected by
    // size, not read whole into memory and checked afterwards.
    BOOL oversize = NO;
    NSData *data = HSLimitedFileData(path, 1024 * 1024, &oversize);
    if (oversize) {
        if (errorOut) *errorOut = ShellError(
            NSLocalizedString(@"这个 .stardock 包的 manifest.json 太大，已取消导入，原内容未动。", nil));
        return nil;
    }
    if (!data.length) {
        if (required && errorOut) *errorOut = ShellError(
            NSLocalizedString(@"这个 .stardock 包里没有 manifest.json，已取消导入，原内容未动。", nil));
        return nil;
    }
    id parsed = HSParseJSONData(data);
    if (![parsed isKindOfClass:NSDictionary.class]) {
        if (required && errorOut) *errorOut = ShellError(
            NSLocalizedString(@"这个 .stardock 包的 manifest.json 不是有效的 JSON，已取消导入，原内容未动。", nil));
        return nil;
    }
    NSDictionary *raw = parsed;
    id formatVersion = raw[@"formatVersion"];
    if (!formatVersion) {
        // e.g. a PWA manifest.json inside a plain site ZIP: not ours.
        if (required && errorOut) *errorOut = ShellError(
            NSLocalizedString(@"这个 .stardock 包的 manifest.json 缺少 formatVersion，已取消导入，原内容未动。", nil));
        return nil;
    }
    // Encrypted curated package (formatVersion=2): decrypt in
    // staging with the Keychain-held license secret, then re-read
    // as a plain v1 package. Plain packages never enter here.
    if ([raw[@"encryption"] isKindOfClass:NSDictionary.class]) {
        NSError *decError = nil;
        if (![HSPackageCrypto decryptStagingIfNeeded:staging
                                               error:&decError]) {
            if (errorOut) *errorOut = decError;
            return nil;
        }
        return HSPackageManifestAtStaging(staging, required, errorOut);
    }
    // Strict: the integer 1 only. "1abc", 1.9 and true were all
    // previously accepted as version 1.
    BOOL versionIsBool = [formatVersion isKindOfClass:NSNumber.class] &&
        strcmp([formatVersion objCType], @encode(BOOL)) == 0;
    NSInteger version = [formatVersion isKindOfClass:NSNumber.class] &&
            !versionIsBool &&
            [formatVersion doubleValue] == 1.0
        ? 1 : 0;
    if (version != 1) {
        if (errorOut) *errorOut = ShellError([NSString stringWithFormat:
            NSLocalizedString(@"不支持的 .stardock 包格式版本（formatVersion=%ld），请升级星坞后重试。已取消导入，原内容未动。", nil),
            (long)version]);
        return nil;
    }
    NSMutableArray<NSString *> *permissions = [NSMutableArray array];
    NSMutableArray<NSString *> *unknownPermissions = [NSMutableArray array];
    id rawPermissions = raw[@"permissions"];
    if ([rawPermissions isKindOfClass:NSArray.class]) {
        for (id item in (NSArray *)rawPermissions) {
            if (![item isKindOfClass:NSString.class]) continue;
            NSString *canonical = HSCanonicalPermission(item);
            NSString *perm = canonical ?: [[(NSString *)item
                stringByTrimmingCharactersInSet:
                    NSCharacterSet.whitespaceAndNewlineCharacterSet]
                lowercaseString];
            if (canonical) {
                if (![permissions containsObject:perm])
                    [permissions addObject:perm];
            } else if (perm.length && unknownPermissions.count < 32) {
                // Surfaced in the confirm dialog (spec), never
                // silently dropped and never granted.
                NSString *clean = HSSanitizedDisplayString(perm, 48);
                if (clean.length &&
                    ![unknownPermissions containsObject:clean])
                    [unknownPermissions addObject:clean];
            }
        }
    }
    NSDictionary *rawLAN = [raw[@"lan"] isKindOfClass:NSDictionary.class]
        ? raw[@"lan"] : @{};
    NSDictionary *lan = @{
        @"supported": @(HSBoolValue(rawLAN[@"supported"], NO)),
        @"required": @(HSBoolValue(rawLAN[@"required"], NO)),
        @"protocol": HSPackageString(rawLAN[@"protocol"], 64),
    };
    NSString *entry = HSPackageSafeRelativePath(raw[@"entry"]);
    if (required && [raw[@"entry"] isKindOfClass:NSString.class] &&
        [raw[@"entry"] length] && !entry) {
        if (errorOut) *errorOut = ShellError(
            NSLocalizedString(@"这个 .stardock 包的入口页路径不安全，已取消导入，原内容未动。", nil));
        return nil;
    }
    if (required && !HSPackageString(raw[@"name"], 80).length) {
        if (errorOut) *errorOut = ShellError(
            NSLocalizedString(@"这个 .stardock 包的 manifest.json 缺少名称，已取消导入，原内容未动。", nil));
        return nil;
    }
    NSMutableDictionary *reasons = [NSMutableDictionary dictionary];
    if ([raw[@"permissionReasons"] isKindOfClass:NSDictionary.class]) {
        for (id key in (NSDictionary *)raw[@"permissionReasons"]) {
            NSString *perm = HSCanonicalPermission(key);
            NSString *reason = HSPackageString(
                raw[@"permissionReasons"][key], 200);
            if (perm && reason.length) reasons[perm] = reason;
        }
    }
    return @{
        @"formatVersion": @1,
        @"id": HSPackageString(raw[@"id"], 128),
        @"networkAllowlist":
            HSNormalizeAllowlist(raw[@"networkAllowlist"]) ?: [NSNull null],
        @"permissionReasons": reasons,
        @"name": HSPackageString(raw[@"name"], 80),
        @"version": HSPackageString(raw[@"version"], 40),
        @"author": HSPackageString(raw[@"author"], 80),
        @"description": HSPackageString(raw[@"description"], 500),
        @"icon": HSPackageSafeRelativePath(raw[@"icon"]) ?: @"",
        @"entry": entry.length ? entry : @"index.html",
        @"permissions": permissions,
        @"unknownPermissions": unknownPermissions,
        @"lan": lan,
        @"minAppVersion": HSPackageString(raw[@"minAppVersion"], 40),
        @"themeColor": HSPackageString(raw[@"themeColor"], 32),
    };
}
static BOOL HSProfileIsPackage(NSDictionary *profile) {
    return [profile[@"pkgPermissions"] isKindOfClass:NSArray.class] ||
           [profile[@"pkgName"] isKindOfClass:NSString.class];
}
// DevPush skip-confirmation guard: the actual package permissions
// must be a subset of what the sender declared (and the user saw)
// before the body was received.
static BOOL HSPermissionsSubsetOfDeclared(id actual, id declared) {
    if (![actual isKindOfClass:NSArray.class] ||
        ![declared isKindOfClass:NSArray.class]) return NO;
    NSMutableSet<NSString *> *declaredSet = [NSMutableSet set];
    for (id perm in (NSArray *)declared) {
        if (![perm isKindOfClass:NSString.class]) return NO;
        [declaredSet addObject:[(NSString *)perm lowercaseString]];
    }
    for (id perm in (NSArray *)actual) {
        if (![perm isKindOfClass:NSString.class]) return NO;
        if (![declaredSet containsObject:[(NSString *)perm lowercaseString]])
            return NO;
    }
    return YES;
}
static BOOL HSProfileLANSupported(NSDictionary *profile) {
    id lan = profile[@"pkgLan"];
    return [lan isKindOfClass:NSDictionary.class] &&
           HSBoolValue(lan[@"supported"], NO);
}
// Package icon copied next to the profile (pkgIconPath is relative to
// the profile directory, so it survives www swaps / backup restores).
static UIImage *HSProfilePackageIcon(NSDictionary *profile,
                                     NSString *profileDir) {
    NSString *relative = HSPackageSafeRelativePath(profile[@"pkgIconPath"]);
    if (!relative.length || !profileDir.length) return nil;
    return HSSafeImageAtPath(
        [profileDir stringByAppendingPathComponent:relative], 256);
}

// iOS version from the Release assets: the X.Y.Z in
// "StarDock-X.Y.Z-unsigned.ipa" (highest if several). This is the
// primary comparison source so a desktop/Android-only Release with
// a higher repo tag never false-alarms an iOS update; callers fall
// back to tag_name only when no such asset exists.
static NSString *HSIOSVersionFromReleaseAssets(id assets) {
    if (![assets isKindOfClass:NSArray.class]) return nil;
    NSString *prefix = @"StarDock-";
    NSString *suffix = @"-unsigned.ipa";
    NSCharacterSet *notVersion = [[NSCharacterSet
        characterSetWithCharactersInString:@"0123456789."] invertedSet];
    NSString *best = nil;
    for (id item in (NSArray *)assets) {
        if (![item isKindOfClass:NSDictionary.class]) continue;
        id name = ((NSDictionary *)item)[@"name"];
        if (![name isKindOfClass:NSString.class]) continue;
        NSString *file = (NSString *)name;
        if (![file hasPrefix:prefix] || ![file hasSuffix:suffix] ||
            file.length <= prefix.length + suffix.length) continue;
        NSString *candidate = [file substringWithRange:NSMakeRange(
            prefix.length,
            file.length - prefix.length - suffix.length)];
        if ([candidate rangeOfCharacterFromSet:notVersion].location
                != NSNotFound ||
            !HSVersionComponents(candidate)) continue;
        if (!best || HSCompareVersions(candidate, best)
                == NSOrderedDescending)
            best = candidate;
    }
    return best;
}

// One sanitisation boundary for every persisted profile, whether it
// came from profiles.json, a rebuilt profile.json, or a backup pack:
// all fields type-checked, length-capped and defaulted here so the
// rest of the app can trust the dictionary it is holding.
static NSMutableDictionary *HSSanitizedProfile(NSDictionary *raw,
                                               NSString *profileID) {
    if (![raw isKindOfClass:NSDictionary.class]) raw = @{};
    NSMutableDictionary *p = [NSMutableDictionary dictionary];
    p[@"id"] = profileID;
    NSString *name = HSSanitizedDisplayString(raw[@"name"], 120);
    p[@"name"] = name.length ? name : NSLocalizedString(@"配置", nil);
    p[@"created"] = @(MAX(0, HSDoubleValue(raw[@"created"], 0)));
    struct { NSString *key; NSUInteger max; } stringFields[] = {
        {@"siteTitle", 200}, {@"suspendedTitle", 200},
        {@"pkgName", 80}, {@"pkgVersion", 40}, {@"pkgAuthor", 80},
        {@"pkgDescription", 500}, {@"pkgMinAppVersion", 40},
        {@"pkgThemeColor", 32}, {@"devProjectId", 128},
        {@"devProjectName", 120}, {@"devSender", 80},
    };
    for (NSUInteger i = 0;
         i < sizeof(stringFields) / sizeof(stringFields[0]); i++) {
        NSString *value = HSSanitizedDisplayString(
            raw[stringFields[i].key], stringFields[i].max);
        if (value.length) p[stringFields[i].key] = value;
    }
    NSString *lastURL = HSStringValue(raw[@"lastURL"], 4096);
    if (lastURL.length) p[@"lastURL"] = lastURL;
    if ([raw[@"importedAt"] isKindOfClass:NSNumber.class])
        p[@"importedAt"] = @(MAX(0, HSDoubleValue(raw[@"importedAt"], 0)));
    if ([raw[@"lastUsed"] isKindOfClass:NSNumber.class])
        p[@"lastUsed"] = @(MAX(0, HSDoubleValue(raw[@"lastUsed"], 0)));
    if ([raw[@"fileCount"] isKindOfClass:NSNumber.class])
        p[@"fileCount"] = @(MAX(0, HSIntegerValue(raw[@"fileCount"], 0)));
    if ([raw[@"siteBytes"] isKindOfClass:NSNumber.class])
        p[@"siteBytes"] = @(MAX(0.0, HSDoubleValue(raw[@"siteBytes"], 0)));
    if (HSBoolValue(raw[@"suspended"], NO)) {
        p[@"suspended"] = @YES;
        p[@"suspendedAt"] = @(MAX(0, HSDoubleValue(raw[@"suspendedAt"], 0)));
    }
    if ([raw[@"pkgFormatVersion"] isKindOfClass:NSNumber.class])
        p[@"pkgFormatVersion"] =
            @(HSIntegerValue(raw[@"pkgFormatVersion"], 0));
    // Per-profile performance mode override (0/1/2); absent or
    // out of range = follow the global mode.
    if ([raw[@"perfMode"] isKindOfClass:NSNumber.class]) {
        NSInteger perfMode = HSIntegerValue(raw[@"perfMode"], -1);
        if (perfMode >= 0 && perfMode <= 2)
            p[@"perfMode"] = @(perfMode);
    }
    NSString *pkgEntry = HSPackageSafeRelativePath(raw[@"pkgEntry"]);
    if (pkgEntry.length) p[@"pkgEntry"] = pkgEntry;
    NSString *pkgIcon = HSPackageSafeRelativePath(raw[@"pkgIconPath"]);
    if (pkgIcon.length) p[@"pkgIconPath"] = pkgIcon;
    if ([raw[@"pkgPermissions"] isKindOfClass:NSArray.class]) {
        NSMutableArray<NSString *> *permissions = [NSMutableArray array];
        for (id item in (NSArray *)raw[@"pkgPermissions"]) {
            if ([item isKindOfClass:NSString.class] &&
                [HSPackagePermissionNames() containsObject:item] &&
                ![permissions containsObject:item])
                [permissions addObject:item];
        }
        p[@"pkgPermissions"] = permissions;
    }
    if (HSBoolValue(raw[@"pkgUndeclared"], NO))
        p[@"pkgUndeclared"] = @YES;
    NSString *pkgId = HSSanitizedDisplayString(raw[@"pkgId"], 128);
    if (pkgId.length) p[@"pkgId"] = pkgId;
    if ([raw[@"pkgGranted"] isKindOfClass:NSDictionary.class]) {
        NSMutableDictionary *granted = [NSMutableDictionary dictionary];
        for (id key in (NSDictionary *)raw[@"pkgGranted"]) {
            NSString *perm = HSCanonicalPermission(key);
            id value = raw[@"pkgGranted"][key];
            if (perm && [value isKindOfClass:NSNumber.class])
                granted[perm] = @([(NSNumber *)value boolValue]);
        }
        p[@"pkgGranted"] = granted;
    }
    if ([raw[@"pkgTiers"] isKindOfClass:NSDictionary.class]) {
        NSMutableDictionary *tiers = [NSMutableDictionary dictionary];
        for (id key in (NSDictionary *)raw[@"pkgTiers"]) {
            NSString *perm = HSCanonicalPermission(key);
            id value = raw[@"pkgTiers"][key];
            if (perm && [@[@"always", @"session", @"once"]
                    containsObject:value])
                tiers[perm] = value;
        }
        if (tiers.count) p[@"pkgTiers"] = tiers;
    }
    NSArray *allowlist = HSNormalizeAllowlist(raw[@"pkgNetworkAllowlist"]);
    if (allowlist) p[@"pkgNetworkAllowlist"] = allowlist;
    NSArray *userAllow = HSNormalizeAllowlist(raw[@"pkgUserAllowlist"]);
    if (userAllow.count) p[@"pkgUserAllowlist"] = userAllow;
    if ([raw[@"pkgPermissionReasons"] isKindOfClass:NSDictionary.class]) {
        NSMutableDictionary *reasons = [NSMutableDictionary dictionary];
        for (id key in (NSDictionary *)raw[@"pkgPermissionReasons"]) {
            NSString *perm = HSCanonicalPermission(key);
            NSString *reason = HSSanitizedDisplayString(
                raw[@"pkgPermissionReasons"][key], 200);
            if (perm && reason.length) reasons[perm] = reason;
        }
        if (reasons.count) p[@"pkgPermissionReasons"] = reasons;
    }
    if ([raw[@"pkgAccessLog"] isKindOfClass:NSArray.class])
        p[@"pkgAccessLog"] = HSPruneLog(raw[@"pkgAccessLog"]);
    if ([raw[@"pkgLan"] isKindOfClass:NSDictionary.class]) {
        NSDictionary *lan = raw[@"pkgLan"];
        p[@"pkgLan"] = @{
            @"supported": @(HSBoolValue(lan[@"supported"], NO)),
            @"required": @(HSBoolValue(lan[@"required"], NO)),
            @"protocol": HSPackageString(lan[@"protocol"], 64),
        };
    }
    if ([raw[@"interactionState"] isKindOfClass:NSData.class] &&
        [(NSData *)raw[@"interactionState"] length] <= 4 * 1024 * 1024)
        p[@"interactionState"] = raw[@"interactionState"];
    return p;
}

static char HSMainKVOContext;
static char HSPopupKVOContext;

// Strict parse of a mirror version.json payload into
// {tag, candidate, releaseURL}, or nil when anything required is
// missing / mistyped / malformed (caller then tries the next
// source; a captive-portal HTML page or truncated JSON landing
// here must never become a version). Only "ios" (the version
// compared against current) and "tag" (reminder identity /
// ignore key) are required; android/desktop/mirrors are other
// platforms' business and are not validated. "releaseUrl" is
// honoured only under this repo's own Releases prefix -- a
// mirror payload must never steer the download button to an
// arbitrary URL; anything else falls back to the canonical
// latest-Release page.
static NSDictionary *HSUpdateInfoFromVersionJSONData(NSData *data) {
    if (!data.length || data.length > 64 * 1024) return nil;
    id json = [NSJSONSerialization JSONObjectWithData:data
                                              options:0 error:nil];
    if (![json isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *raw = (NSDictionary *)json;
    id tagValue = raw[@"tag"];
    id iosValue = raw[@"ios"];
    if (![tagValue isKindOfClass:NSString.class] ||
        ![iosValue isKindOfClass:NSString.class]) return nil;
    NSString *tag = (NSString *)tagValue;
    NSString *ios = (NSString *)iosValue;
    // ios: bare numeric version only ("3.9.4"; no v prefix, no
    // suffix, no whitespace, no empty segment).
    NSCharacterSet *notVersion = [[NSCharacterSet
        characterSetWithCharactersInString:@"0123456789."] invertedSet];
    if (!ios.length || ios.length > 32 ||
        [ios rangeOfCharacterFromSet:notVersion].location != NSNotFound ||
        !HSVersionComponents(ios)) return nil;
    // tag: "v3.9.4" form -- bounded, no whitespace/control
    // characters, numeric core parseable. Not required to equal
    // the ios version (a desktop/Android-only release bumps the
    // repo tag while ios stays put; candidate above decides).
    if (!tag.length || tag.length > 64) return nil;
    NSMutableCharacterSet *badTagChars = [NSCharacterSet
        whitespaceAndNewlineCharacterSet].mutableCopy;
    [badTagChars formUnionWithCharacterSet:
        NSCharacterSet.controlCharacterSet];
    if ([tag rangeOfCharacterFromSet:badTagChars].location
            != NSNotFound) return nil;
    NSString *stripped = ([tag hasPrefix:@"v"] || [tag hasPrefix:@"V"])
        ? [tag substringFromIndex:1] : tag;
    if (!HSVersionComponents(stripped)) return nil;
    NSString *releaseURL = kHSGitHubLatestReleaseURL;
    id urlValue = raw[@"releaseUrl"];
    if ([urlValue isKindOfClass:NSString.class] &&
        [(NSString *)urlValue hasPrefix:
            @"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/"])
        releaseURL = (NSString *)urlValue;
    return @{@"tag": tag, @"candidate": ios,
             @"releaseURL": releaseURL};
}

@implementation ShellViewController {
    NSString *_v1SyncSignature;
    NSString *_wwwSignature;
    NSTimer *_dockTimer;
    NSMutableArray<NSDictionary *> *_toastQueue;
    BOOL _toastShowing;
    NSMutableArray *_modalQueue;
    BOOL _modalBusy;
    CGFloat _keyboardHeight;
    CLLocationManager *_locationManager;
    NSMutableArray<void (^)(BOOL)> *_geoWaiters;
    NSMapTable<WKDownload *, WKDownload *> *_downloads;
    NSMapTable<WKDownload *, NSURL *> *_downloadDestinations;
    NSInteger _contentTerminateCount;
    NSTimeInterval _lastTerminateTime;
    BOOL _terminateCircuitOpen;
    NSInteger _openPopupCount;
    NSTimeInterval _lastPopupTime;
    NSTimeInterval _lastShareTime;
    NSTimeInterval _lastPrintTime;
    BOOL _pendingTeachLight;
    BOOL _statusBarDarkContent;
    ImportJob *_activeImportJob;
    void (^_pickerCompletion)(NSURL *);
    NSString *_pickerPurpose;
    UIScrollView *_observedScrollView;
    BOOL _scrollFadeArmed;
    BOOL _exitInProgress;
    BOOL _coldStartHomePending; // cold start lands on Home, not last page
    BOOL _flushInProgress;
    NSMutableArray<void (^)(void)> *_flushWaiters;
    NSTimeInterval _lastBackgroundFlushTime;
    NSString *_suspendedSignature;
    NSCache<NSString *, UIImage *> *_suspendedThumbCache;
    NSUInteger _suspendedCount; // for header title / a11y label
    BOOL _suspendedToggleAnimating; // refresh must not snap mid-spring
    NSInteger _suspendedToggleGeneration; // stale spring completions
    NSString *_lastScreenSignature; // dedupe CSS-var pushes to page
    BOOL _updateCheckInProgress; // v3.6.1 shared update request
    NSMutableArray<NSDictionary *> *_updateCheckWaiters;
    // 国内便利更新竞速状态（镜像优先/宽限取最高/弱网重试）
    NSMutableArray<NSDictionary *> *_updateRaceResults;
    NSUInteger _updateRacePending;
    NSUInteger _updateRaceRound;
    NSUInteger _updateRaceGeneration;
    NSString *_updateRaceCurrent;
    BOOL _updateRaceGraceArmed;
    NSTimeInterval _updateRaceStartedAt;
    NSTimeInterval _lastPackageDenyToast; // v3.7 deny-toast throttle
    BOOL _sdKeepAwake;              // v3.12 window.StarDock.keepAwake
    NSTimeInterval _sdLastHaptic;   // haptics/vibrate rate limits
    NSTimeInterval _sdLastVibrate;
    NSUInteger _sdVibrateGeneration; // cancels scheduled vibrate pulses
    NSTimeInterval _sdLastOpenExternal;
    NSTimeInterval _lastShareCardTime;
    NSString *_lastPackageDenyPermission;
    // Permission-gate fast path: cached effective mask for
    // (_permCacheProfileID, _permGeneration). Generation bumps on
    // every saveProfiles (all permission mutations save), so a
    // revocation is never served from a stale mask.
    NSUInteger _permGeneration;
    NSUInteger _permCacheGeneration;
    NSString *_permCacheProfileID;
    HSPermMask _permCacheMask;
    // Profile-store write coalescing (see saveProfiles).
    dispatch_block_t _saveProfilesBlock;
    NSTimeInterval _saveFirstDirtyAt;
    // loadProfiles 净化丢弃/截断计数：>0 时本轮跳过孤儿数据
    // 存储 GC（被丢配置的存储不在 live 集，删它就是误删）。
    NSUInteger _profilesLoadDropped;
    NSData *_lastSavedProfilesData;
    NSMutableSet<NSString *> *_sdSessionApproved; // profile|origin|perm keys
    NSMutableDictionary<NSString *, NSDictionary *> *_sdOnceGrants;
    NSMutableDictionary<NSString *, NSDictionary *> *_sdReplyContexts; // "generation:id" keys
    NSUInteger _bridgeGeneration; // bumps on main-frame navigation
    NSHashTable<WKWebView *> *_popupWebViews; // weak: popup identity
    __weak WKWebView *_catalogWebView; // catalog identity
    NSNumber *_sdPendingPickID;
    NSString *_sdPendingSaveDataUrl;
    CBCentralManager *_sdCentral;
    NSNumber *_sdBluetoothID;
    NSNumber *_sdLocationID;
    NSNumber *_sdNFCID;
    NFCNDEFReaderSession *_sdNFCSession;
    NSArray *_sdNFCWriteRecords;
    NSTimeInterval _sdLastShortcutGuide;
    NSUserActivity *_sdDonatedActivity;
    NSString *_sdPendingKind;
}

#pragma mark Status bar / orientation

- (BOOL)isLandscapeNow {
    return self.view.bounds.size.width > self.view.bounds.size.height;
}
- (NSDictionary *)effectiveScreenSettings {
    return HSScreenEffectiveSettings(self.currentProfileID, [self isLandscapeNow]);
}
- (NSDictionary *)effectiveScreenSettingsForLandscape:(BOOL)landscape {
    return HSScreenEffectiveSettings(self.currentProfileID, landscape);
}
- (void)saveScreenSettings:(NSDictionary *)settings forLandscape:(BOOL)landscape {
    HSScreenSaveSettings(settings, self.currentProfileID, landscape);
}
- (void)applyScreenSettingsToAllProfiles {
    NSDictionary *entry = HSScreenEntryForProfile(self.currentProfileID);
    for (NSDictionary *p in self.profiles) {
        if ([p[@"id"] isKindOfClass:NSString.class]) {
            HSScreenCopyProfile(self.currentProfileID, p[@"id"]);
        }
    }
    (void)entry;
    [self applyScreenSettings];
}
- (ScreenMode)screenMode {
    return (ScreenMode)[[self effectiveScreenSettings][@"mode"] integerValue];
}
- (void)applyScreenSettings { [self applyScreenSettingsAnimated:NO]; }
- (void)applyScreenSettingsAnimated:(BOOL)animated {
    [self setNeedsStatusBarAppearanceUpdate];
    if ([self respondsToSelector:@selector(setNeedsUpdateOfHomeIndicatorAutoHidden)]) {
        [self setNeedsUpdateOfHomeIndicatorAutoHidden];
    }
    [self.view setNeedsLayout];
    void (^layout)(void) = ^{
        [self layoutWebView];
        [self layoutDockAnimated:NO];
        [self layoutChrome];
    };
    if (animated && !UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.25 animations:layout]; // spec: <=300ms
    } else {
        layout();
    }
    _lastScreenSignature = nil; // force a fresh CSS-var push
    [self pushScreenInfoToPage];
    [self scheduleDockTimer];
}
- (void)exitImmersive {
    if ([self screenMode] != ScreenModeImmersive) return;
    NSMutableDictionary *cfg = [[self effectiveScreenSettings] mutableCopy];
    cfg[@"mode"] = @(ScreenModeSafe);
    [self saveScreenSettings:cfg forLandscape:[self isLandscapeNow]];
    [self applyScreenSettingsAnimated:YES];
    [self dockWakeBright];
    [self showToast:NSLocalizedString(@"已退出沉浸，回到安全区", nil) success:YES];
}
- (BOOL)prefersStatusBarHidden {
    // Keyboard up in immersive: status bar returns temporarily so
    // the user is not lost (spec §2.6).
    return [self screenMode] == ScreenModeImmersive && _keyboardHeight <= 0;
}
- (BOOL)prefersHomeIndicatorAutoHidden {
    return [self screenMode] == ScreenModeImmersive;
}
- (UIStatusBarAnimation)preferredStatusBarUpdateAnimation {
    return UIStatusBarAnimationFade;
}
- (UIStatusBarStyle)preferredStatusBarStyle {
    return _statusBarDarkContent ? UIStatusBarStyleDarkContent
                                 : UIStatusBarStyleLightContent;
}
- (UIInterfaceOrientationMask)supportedInterfaceOrientations {
    NSInteger mode = [NSUserDefaults.standardUserDefaults integerForKey:kOrientationMode];
    if (mode == 1) return UIInterfaceOrientationMaskPortrait;
    if (mode == 2) return UIInterfaceOrientationMaskLandscape;
    return UIInterfaceOrientationMaskAllButUpsideDown;
}
- (void)applyOrientationLock {
    if ([self respondsToSelector:@selector(setNeedsUpdateOfSupportedInterfaceOrientations)]) {
        [self performSelector:@selector(setNeedsUpdateOfSupportedInterfaceOrientations)];
    }
    NSInteger mode = [NSUserDefaults.standardUserDefaults integerForKey:kOrientationMode];
    if (HSOSAtLeast(16, 0)) {
        UIWindowScene *scene = self.view.window.windowScene;
        Class prefsClass = NSClassFromString(@"UIWindowSceneGeometryPreferencesIOS");
        if (scene && prefsClass &&
            [scene respondsToSelector:@selector(requestGeometryUpdateWithPreferences:errorHandler:)]) {
            UIInterfaceOrientationMask mask = [self supportedInterfaceOrientations];
            id prefs = [[prefsClass alloc] initWithInterfaceOrientations:mask];
            void (*request)(id, SEL, id, id) =
                (void (*)(id, SEL, id, id))(void *)objc_msgSend;
            request(scene,
                    @selector(requestGeometryUpdateWithPreferences:errorHandler:),
                    prefs, nil);
        }
    }
    if (mode == 1) [self showToast:NSLocalizedString(@"已锁定竖屏", nil)];
    else if (mode == 2) [self showToast:NSLocalizedString(@"已锁定横屏", nil)];
}

#pragma mark Profiles storage

- (NSString *)profilesDirectory {
    return [DocumentsDirectory() stringByAppendingPathComponent:@"Profiles"];
}
- (NSString *)profilesFilePath {
    return [[self profilesDirectory] stringByAppendingPathComponent:@"profiles.json"];
}
- (NSString *)profileDirectoryForID:(NSString *)pid {
    // Guard: appending a nil component raises NSInvalidArgumentException.
    if (![pid isKindOfClass:NSString.class] || pid.length == 0) {
        return [[self profilesDirectory]
            stringByAppendingPathComponent:@".invalid-profile"];
    }
    return [[self profilesDirectory] stringByAppendingPathComponent:pid];
}
- (NSString *)wwwDirectoryForProfileID:(NSString *)pid {
    return [[self profileDirectoryForID:pid] stringByAppendingPathComponent:@"www"];
}
- (NSDictionary *)profileWithID:(NSString *)pid {
    for (NSDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:pid]) return p;
    }
    return nil;
}
- (NSDictionary *)currentProfile {
    return [self profileWithID:self.currentProfileID] ?: self.profiles.firstObject;
}
- (NSInteger)perfModeOverrideForCurrentProfile {
    id value = self.currentProfile[@"perfMode"];
    if (![value isKindOfClass:NSNumber.class]) return -1;
    NSInteger mode = [value integerValue];
    return (mode >= 0 && mode <= 2) ? mode : -1;
}
- (void)applyPerfOverrideForCurrentProfile {
    HSPerfSetProfileOverride([self perfModeOverrideForCurrentProfile]);
}
- (void)setPerfModeOverrideForCurrentProfile:(NSInteger)mode {
    NSMutableDictionary *profile = nil;
    for (NSMutableDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:self.currentProfileID])
            profile = p;
    }
    if (!profile) return;
    if (mode < 0) [profile removeObjectForKey:@"perfMode"];
    else profile[@"perfMode"] = @(hs_perf_clamp_mode((int)mode));
    [self saveProfiles];
    [self applyPerfOverrideForCurrentProfile];
}
// Effective-mode side effects that need the shell: suspended
// preview cache budget, perpetual animation, cache purge on
// thermal saver, background-sync deferral, and a user-visible
// note when thermal control (not the user) moved the mode.
- (void)perfModeChanged:(NSNotification *)note {
    if (![note.userInfo[HSPerfChangedKey] boolValue]) return;
    NSInteger mode = [note.userInfo[HSPerfModeKey] integerValue];
    NSInteger previous =
        [note.userInfo[HSPerfPreviousModeKey] integerValue];
    NSString *reason = note.userInfo[HSPerfReasonKey] ?: @"";
    HSPerfParams params = hs_perf_params((int)mode);
    if (_suspendedThumbCache) {
        _suspendedThumbCache.countLimit =
            (NSUInteger)params.thumb_cache_count;
        _suspendedThumbCache.totalCostLimit =
            (NSUInteger)params.thumb_cache_cost_mb * 1024 * 1024;
    }
    if (self.dockHandle.starView)
        HSStartStarBreathing(self.dockHandle.starView);
    // Entering saver under serious/critical heat: shed recreatable
    // caches now instead of waiting for a memory warning.
    if (mode == HSPerfModeSaver &&
        HSPerfThermalLevel() >= HSThermalSerious) {
        [_suspendedThumbCache removeAllObjects];
        [HSSymbolCache() removeAllObjects];
        [NSURLCache.sharedURLCache removeAllCachedResponses];
    }
    // Re-submit background sync so the deferral for the new mode /
    // thermal state takes effect (postponed, never dropped).
    HSSubmitSyncTasks();
    BOOL thermalDriven = [reason isEqualToString:@"thermal"] ||
                         [reason isEqualToString:@"lowPower"] ||
                         [reason isEqualToString:@"recovery"];
    if (thermalDriven &&
        UIApplication.sharedApplication.applicationState ==
            UIApplicationStateActive) {
        if (mode > previous) {
            [self showToast:[NSString stringWithFormat:
                NSLocalizedString(@"设备%@，已自动降到%@，降温后自动恢复", nil),
                HSPerfThermalName(), HSPerfModeName(mode)]];
        } else if (mode < previous) {
            [self showToast:[NSString stringWithFormat:
                NSLocalizedString(@"设备已降温，恢复%@", nil),
                HSPerfModeName(mode)] success:YES];
        }
    }
}
- (BOOL)profileHasSite:(NSString *)pid {
    NSString *index = [[self wwwDirectoryForProfileID:pid]
        stringByAppendingPathComponent:@"index.html"];
    return [NSFileManager.defaultManager fileExistsAtPath:index];
}
// Origin host: p-<first 8 hex of UUID>. Kept from v2 on purpose so an
// overwrite upgrade preserves each profile's origin (and its localStorage).
- (NSString *)hostForProfileID:(NSString *)profileID {
    NSString *compact = [profileID stringByReplacingOccurrencesOfString:@"-"
                                                             withString:@""];
    NSString *shortID = [compact substringToIndex:MIN((NSUInteger)8, compact.length)];
    return [NSString stringWithFormat:@"p-%@", shortID.lowercaseString];
}
// Reverse of hostForProfileID: which existing profile owns this
// app:// host, or nil (deleted profile / foreign link). Used to
// align a top-level navigation that points at another profile by
// switching to it instead of serving a cross-profile 403 dead page.
- (NSString *)profileIDForHost:(NSString *)host {
    NSString *needle = host.lowercaseString;
    if (!needle.length) return nil;
    for (NSDictionary *p in self.profiles) {
        NSString *pid = p[@"id"];
        if ([pid isKindOfClass:NSString.class] &&
            [[self hostForProfileID:pid] isEqualToString:needle])
            return pid;
    }
    return nil;
}
- (BOOL)isValidProfileID:(NSString *)pid {
    return pid.length == 36 &&
           [[NSUUID alloc] initWithUUIDString:pid] != nil;
}
- (void)writeProfileMeta:(NSDictionary *)profile {
    if (![profile[@"id"] isKindOfClass:NSString.class]) return;
    NSString *path = [[self profileDirectoryForID:profile[@"id"]]
        stringByAppendingPathComponent:@"profile.json"];
    NSMutableDictionary *meta = [NSMutableDictionary dictionary];
    for (NSString *key in @[@"id", @"name", @"created", @"importedAt",
                            @"siteTitle", @"fileCount", @"siteBytes",
                            @"pkgFormatVersion", @"pkgName", @"pkgVersion", @"pkgAuthor",
                            @"pkgDescription", @"pkgEntry",
                            @"pkgPermissions", @"pkgUndeclared", @"pkgLan",
                            @"pkgId", @"pkgGranted", @"pkgTiers",
                            @"pkgNetworkAllowlist", @"pkgUserAllowlist",
                            @"pkgPermissionReasons", @"pkgAccessLog",
                            @"pkgMinAppVersion", @"pkgThemeColor",
                            @"pkgIconPath", @"devProjectId",
                            @"devProjectName", @"devSender"]) {
        if (profile[key]) meta[key] = profile[key];
    }
    NSData *data = [NSJSONSerialization dataWithJSONObject:meta
                                                   options:NSJSONWritingPrettyPrinted
                                                     error:nil];
    // v3.4 cold start: identical meta is not rewritten (was one
    // atomic write per profile on every launch). The comparison
    // read is size-capped: an externally planted huge profile.json
    // is replaced, never read whole.
    NSData *existing = HSLimitedFileData(path, 1024 * 1024, NULL);
    if (data && ![existing isEqualToData:data])
        [data writeToFile:path atomically:YES];
}
- (void)loadProfiles {
    NSFileManager *fm = NSFileManager.defaultManager;
    [fm createDirectoryAtPath:[self profilesDirectory]
        withIntermediateDirectories:YES attributes:nil error:nil];
    // Size-capped read: profiles.json is externally writable (file
    // sharing) and must not OOM the launch path.
    BOOL oversize = NO;
    NSData *data = HSLimitedFileData([self profilesFilePath],
                                     4 * 1024 * 1024, &oversize);
    id parsed = data ? HSParseJSONData(data) : nil;
    NSDictionary *root = [parsed isKindOfClass:NSDictionary.class]
        ? parsed : nil;
    self.profiles = [NSMutableArray array];
    if (oversize || (data && !root)) {
        // Corrupt/oversize index: move it aside (never copy a huge
        // file), rebuild from profile directories below.
        NSString *backup = [[self profilesDirectory] stringByAppendingPathComponent:
            [NSString stringWithFormat:@"profiles-corrupt-%ld.json",
             (long)NSDate.date.timeIntervalSince1970]];
        [fm moveItemAtPath:[self profilesFilePath] toPath:backup error:nil];
        HSLog(NSLocalizedString(@"profiles.json 损坏，已备份到 %@，按目录重建索引", nil), backup.lastPathComponent);
        root = nil;
    }
    _profilesLoadDropped = 0;
    NSArray *saved = root ? root[@"profiles"] : nil;
    if ([saved isKindOfClass:NSArray.class]) {
        NSMutableSet<NSString *> *seenIDs = [NSMutableSet set];
        NSUInteger index = 0;
        for (id item in (NSArray *)saved) {
            index++;
            if (self.profiles.count >= 512) {
                // 截断：剩余条目计入 dropped，触发 GC 守卫。
                _profilesLoadDropped +=
                    ((NSArray *)saved).count - index + 1;
                break;
            }
            if (![item isKindOfClass:NSDictionary.class]) {
                _profilesLoadDropped++;
                continue;
            }
            NSString *pid = ((NSDictionary *)item)[@"id"];
            if (![pid isKindOfClass:NSString.class] ||
                ![self isValidProfileID:pid] ||
                [seenIDs containsObject:pid]) {
                // duplicate/invalid ids corrupt delete/switch/
                // store; dropping makes this a subset registry.
                _profilesLoadDropped++;
                continue;
            }
            [seenIDs addObject:pid];
            [self.profiles addObject:HSSanitizedProfile(item, pid)];
        }
        if (_profilesLoadDropped > 0) {
            HSLog(NSLocalizedString(@"配置索引净化丢弃 %lu 条，本轮跳过孤儿数据存储清理，避免误删被丢配置的数据", nil),
                  (unsigned long)_profilesLoadDropped);
        }
    }
    if (self.profiles.count == 0) {
        // Rebuild index from on-disk profile directories (meta files).
        NSArray<NSString *> *dirs = [fm contentsOfDirectoryAtPath:[self profilesDirectory]
                                                            error:nil] ?: @[];
        for (NSString *dir in dirs) {
            if (self.profiles.count >= 512) {
                _profilesLoadDropped++;
                break;
            }
            if (![self isValidProfileID:dir]) continue;
            NSString *metaPath = [[[self profilesDirectory]
                stringByAppendingPathComponent:dir]
                stringByAppendingPathComponent:@"profile.json"];
            BOOL metaOversize = NO;
            NSData *metaData = HSLimitedFileData(metaPath,
                                                 256 * 1024, &metaOversize);
            id metaParsed = metaData ? HSParseJSONData(metaData) : nil;
            NSDictionary *meta =
                [metaParsed isKindOfClass:NSDictionary.class]
                    ? metaParsed : nil;
            if ((metaData || metaOversize) && !meta) {
                // A non-dictionary/oversize profile.json used to
                // crash every launch (meta[@"name"] on an NSArray).
                // Quarantine it and rebuild with defaults instead.
                NSString *quarantine = [metaPath stringByAppendingFormat:
                    @".bad-%ld", (long)NSDate.date.timeIntervalSince1970];
                [fm moveItemAtPath:metaPath toPath:quarantine error:nil];
                HSLog(NSLocalizedString(@"profile.json 损坏，已隔离 %@ 并按默认重建", nil),
                      quarantine.lastPathComponent);
            }
            [self.profiles addObject:HSSanitizedProfile(meta, dir)];
        }
    }
    self.currentProfileID =
        [root[@"current"] isKindOfClass:NSString.class]
            ? root[@"current"] : nil;
    _v1SyncSignature =
        [root[@"v1Sync"] isKindOfClass:NSString.class]
            ? root[@"v1Sync"] : nil;
    if (self.profiles.count == 0) {
        NSMutableDictionary *def = [self createProfileWithName:NSLocalizedString(@"默认", nil)];
        self.currentProfileID = def[@"id"];
        if (!def) {
            // Directory creation failed (e.g. disk full): keep an
            // in-memory profile so launch cannot crash on nil ids;
            // guide page still loads from the bundle.
            HSLog(NSLocalizedString(@"默认配置目录创建失败，使用内存配置启动", nil));
            NSMutableDictionary *fallback = [@{@"id": NSUUID.UUID.UUIDString,
                @"name": NSLocalizedString(@"默认", nil),
                @"created": @(NSDate.date.timeIntervalSince1970)} mutableCopy];
            [self.profiles addObject:fallback];
            self.currentProfileID = fallback[@"id"];
        }
    }
    BOOL currentExists = NO;
    for (NSDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:self.currentProfileID]) currentExists = YES;
        NSString *profileDir = [self profileDirectoryForID:p[@"id"]];
        NSString *www = [self wwwDirectoryForProfileID:p[@"id"]];
        // Crash-window recovery: an import killed between moving
        // www aside and moving staging in leaves www missing with
        // the only copy in .www-old-*. Restore it BEFORE the orphan
        // cleanup below can delete it.
        if (![fm fileExistsAtPath:
                [www stringByAppendingPathComponent:@"index.html"]]) {
            NSString *bestOld = nil;
            NSDate *bestDate = nil;
            for (NSString *entry in
                 [fm contentsOfDirectoryAtPath:profileDir error:nil] ?: @[]) {
                if (![entry hasPrefix:@".www-old-"] &&
                    ![entry isEqualToString:@".restore-tmp"] &&
                    ![entry isEqualToString:@".rollback-old"] &&
                    ![entry isEqualToString:@".backup-restore-old"])
                    continue;
                NSString *candidate =
                    [profileDir stringByAppendingPathComponent:entry];
                if (![fm fileExistsAtPath:
                        [candidate stringByAppendingPathComponent:@"index.html"]])
                    continue;
                NSDate *modified = [fm attributesOfItemAtPath:candidate
                                                        error:nil]
                    [NSFileModificationDate];
                if (!bestOld || [modified compare:bestDate] ==
                        NSOrderedDescending) {
                    bestOld = candidate;
                    bestDate = modified;
                }
            }
            if (bestOld) {
                [fm removeItemAtPath:www error:nil];
                if ([fm moveItemAtPath:bestOld toPath:www error:nil])
                    HSLog(NSLocalizedString(@"已恢复中断导入前的站点（%@）", nil),
                          bestOld.lastPathComponent);
            }
            // www 缺失且无 rename 窗口候选时如实缺失：不用陈旧
            // backup-www 伪装回填（那是上一版，用户会以为站点
            // 还在；恢复上一版是显式菜单动作，见
            // restoreBackupForProfile）。
        }
        if (![fm fileExistsAtPath:www])
            [fm createDirectoryAtPath:www
                withIntermediateDirectories:YES attributes:nil error:nil];
        [self writeProfileMeta:p];
    }
    // v3.4: orphan staging cleanup off the launch path (directory
    // scan + recursive delete per profile used to block first frame).
    {
        NSMutableArray<NSString *> *dirs = [NSMutableArray array];
        for (NSDictionary *p in self.profiles)
            [dirs addObject:[self profileDirectoryForID:p[@"id"]]];
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
            NSFileManager *bg = NSFileManager.defaultManager;
            for (NSString *profileDir in dirs) {
                BOOL wwwOK = [bg fileExistsAtPath:
                    [[profileDir stringByAppendingPathComponent:@"www"]
                        stringByAppendingPathComponent:@"index.html"]];
                for (NSString *entry in
                     [bg contentsOfDirectoryAtPath:profileDir error:nil] ?: @[]) {
                    if ([entry hasPrefix:@".staging-"] ||
                        [entry hasPrefix:@".sync-tmp"] ||
                        [entry isEqualToString:@".rollback-staging"] ||
                        [entry isEqualToString:@".backup-restore-staging"] ||
                        // .www-old/.rollback-old/.restore-tmp are
                        // recovery copies until www is verified
                        // present; only then are they orphans.
                        (wwwOK && ([entry hasPrefix:@".www-old-"] ||
                                   [entry isEqualToString:@".rollback-old"] ||
                                   [entry isEqualToString:@".backup-restore-old"] ||
                                   [entry isEqualToString:@".restore-tmp"]))) {
                        [bg removeItemAtPath:
                            [profileDir stringByAppendingPathComponent:entry]
                                       error:nil];
                    }
                }
            }
        });
    }
    if (!currentExists) self.currentProfileID = self.profiles.firstObject[@"id"];
    [self saveProfiles];
    // Orphan data-store GC is not needed for first frame; defer it.
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(1.5 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        [self cleanupOrphanDataStores];
    });
}
// Borrowed from WebSpace's container GC idea (MIT): reconcile persisted
// data stores against live profiles, delete orphans. Best-effort, iOS 17+.
- (void)cleanupOrphanDataStores {
    if (_profilesLoadDropped > 0) {
        HSLog(NSLocalizedString(@"配置索引为子集（丢弃 %lu 条），跳过孤儿数据存储清理", nil),
              (unsigned long)_profilesLoadDropped);
        return;
    }
    if (NSProcessInfo.processInfo.operatingSystemVersion.majorVersion < 17) return;
    if (![WKWebsiteDataStore respondsToSelector:
            @selector(fetchAllDataStoreIdentifiersWithCompletionHandler:)]) return;
    NSMutableSet<NSString *> *live = [NSMutableSet set];
    for (NSDictionary *p in self.profiles) [live addObject:[p[@"id"] uppercaseString]];
    [WKWebsiteDataStore fetchAllDataStoreIdentifiersWithCompletionHandler:
        ^(NSArray<NSUUID *> *identifiers) {
            for (NSUUID *uuid in identifiers) {
                if (![live containsObject:uuid.UUIDString.uppercaseString]) {
                    [WKWebsiteDataStore removeDataStoreForIdentifier:uuid
                                                   completionHandler:^{}];
                    HSLog(NSLocalizedString(@"清理孤儿网站数据存储 %@", nil), uuid.UUIDString);
                }
            }
        }];
}
// Returns nil (and adds nothing) if the profile directory cannot be
// created; callers must handle nil. Order matters (v3.2 audit):
// directory on disk first, then index entry, then persist -- a
// half-created profile in the list with no directory is how
// switch/import later fail confusingly.
- (NSMutableDictionary *)createProfileWithName:(NSString *)name {
    if (!self.profiles) self.profiles = [NSMutableArray array];
    NSString *pid = NSUUID.UUID.UUIDString;
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSError *dirError = nil;
    BOOL created = [NSFileManager.defaultManager
        createDirectoryAtPath:www
        withIntermediateDirectories:YES attributes:nil error:&dirError];
    BOOL isDir = NO;
    if (!created || ![NSFileManager.defaultManager fileExistsAtPath:www
                                                         isDirectory:&isDir] || !isDir) {
        HSLog(NSLocalizedString(@"新建配置失败：目录创建失败 %@ (%@)", nil),
              www, dirError.localizedDescription ?: NSLocalizedString(@"未知错误", nil));
        return nil;
    }
    NSMutableDictionary *p = [@{@"id": pid,
        @"name": name.length ? name : NSLocalizedString(@"配置", nil),
        @"created": @(NSDate.date.timeIntervalSince1970)} mutableCopy];
    [self.profiles addObject:p];
    [self writeProfileMeta:p];
    // 新配置同步落盘：防抖窗口内崩溃会让它成孤儿目录。
    if (![self saveProfilesNow]) {
        HSLog(NSLocalizedString(@"新建配置落盘失败 %@", nil), pid);
    }
    [self updateDockBadge];
    HSLog(NSLocalizedString(@"新建配置「%@」(%@)，共 %lu 个", nil),
          p[@"name"], pid, (unsigned long)self.profiles.count);
    return p;
}
// Profile-store writes are coalesced: bursts (access-log entries,
// permission toggles, dock/layout saves) used to each pay a full
// pretty-printed JSON serialize + read-back compare + atomic
// write on the calling thread. saveProfiles now marks dirty and
// flushes after a short debounce (per-mode window), capped by a
// hard max delay so a continuous burst still lands. Durability
// points (flushPageData on exit/switch/background, terminate)
// call saveProfilesNow and stay fully synchronous; worst case a
// crash inside the window loses only the last metadata change,
// never site data (www/ + website data store are separate).
- (void)saveProfiles {
    if (!self.profiles) return;
    // Every permission mutation funnels through here; bump the
    // gate generation synchronously so no check can observe a
    // pre-mutation mask, even while the write is coalesced.
    @synchronized (self) { _permGeneration++; }
    if (!NSThread.isMainThread) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [self saveProfiles];
        });
        return;
    }
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (_saveFirstDirtyAt <= 0) _saveFirstDirtyAt = now;
    HSPerfParams perf = HSPerfCurrentParams();
    NSTimeInterval deadline = MIN(_saveFirstDirtyAt +
                                      perf.save_max_delay_s,
                                  now + perf.save_coalesce_s);
    if (_saveProfilesBlock) dispatch_block_cancel(_saveProfilesBlock);
    __weak typeof(self) weakSelf = self;
    _saveProfilesBlock = dispatch_block_create(0, ^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        self2->_saveProfilesBlock = nil;
        [self2 saveProfilesNow];
    });
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
        (int64_t)(MAX(0.0, deadline - now) * NSEC_PER_SEC)),
        dispatch_get_main_queue(), _saveProfilesBlock);
}
- (BOOL)saveProfilesNow {
    if (!self.profiles) return NO;
    @synchronized (self) { _permGeneration++; }
    if (_saveProfilesBlock) {
        dispatch_block_cancel(_saveProfilesBlock);
        _saveProfilesBlock = nil;
    }
    _saveFirstDirtyAt = 0;
    NSMutableDictionary *root = [@{@"profiles": self.profiles,
        @"current": self.currentProfileID ?: @""} mutableCopy];
    if (_v1SyncSignature) root[@"v1Sync"] = _v1SyncSignature;
    // interactionState is not JSON-safe; strip before serializing.
    NSMutableArray *clean = [NSMutableArray array];
    for (NSDictionary *p in self.profiles) {
        NSMutableDictionary *c = [p mutableCopy];
        [c removeObjectForKey:@"interactionState"];
        [clean addObject:c];
    }
    root[@"profiles"] = clean;
    // Compact JSON: the file is machine-read only (backup/restore
    // go through the same parser); pretty-printing inflated both
    // serialize time and bytes written on every save.
    NSData *data = [NSJSONSerialization dataWithJSONObject:root
                                                   options:0
                                                     error:nil];
    if (!data) return NO;
    // Compare against the last bytes we wrote (seeded from disk
    // once) instead of re-reading up to 4MB per save.
    if (!_lastSavedProfilesData)
        _lastSavedProfilesData = HSLimitedFileData(
            [self profilesFilePath], 4 * 1024 * 1024, NULL);
    if ([_lastSavedProfilesData isEqualToData:data]) return YES;
    BOOL written = [data writeToFile:[self profilesFilePath]
                          atomically:YES];
    if (written) _lastSavedProfilesData = data;
    return written;
}
- (void)renameProfile:(NSDictionary *)profile toName:(NSString *)name {
    if (name.length == 0) return;
    for (NSMutableDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:profile[@"id"]]) {
            p[@"name"] = name;
            [self writeProfileMeta:p];
        }
    }
    [self saveProfiles];
    _suspendedSignature = nil;
    [self refreshSuspendedPreviews];
    if ([profile[@"id"] isEqualToString:self.currentProfileID] && self.guideShowing) {
        [self loadCurrentProfilePage];
    }
}
- (void)deleteProfile:(NSDictionary *)profile {
    [self deleteProfile:profile completion:nil];
}
- (void)deleteProfile:(NSDictionary *)profile
           completion:(void (^)(void))completion {
    NSString *pid = profile[@"id"];
    if (!pid || ![self profileWithID:pid]) {
        if (completion) completion();
        return;
    }
    if (self.profiles.count <= 1) {
        [self showAlertWithTitle:NSLocalizedString(@"不能删除最后一个配置", nil) message:NSLocalizedString(@"星坞需要至少保留一个配置才能运行（桌面/安卓可删空进空状态，iOS 暂不支持删空）。想清空内容可先新建一个空配置再删这个，或在设置里清除本配置的网页数据。", nil)];
        if (completion) completion();
        return;
    }
    BOOL wasCurrent = [pid isEqualToString:self.currentProfileID];
    if (wasCurrent) {
        // Switch away first (flushes page data, async) so the live
        // WebView never points at a deleted store; delete afterwards.
        for (NSDictionary *p in self.profiles) {
            if (![p[@"id"] isEqualToString:pid]) {
                NSString *targetID = p[@"id"];
                [self switchToProfileID:targetID completion:^{
                    [self deleteProfile:profile completion:completion];
                }];
                return;
            }
        }
    }
    NSMutableDictionary *toRemove = nil;
    for (NSMutableDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:pid]) toRemove = p;
    }
    if (toRemove) [self.profiles removeObject:toRemove];
    HSScreenDeleteProfile(pid); // spec §4.3: params die with profile
    // 同步落盘（防抖窗口内崩溃会让已删配置复活，审计 P1），
    // 验目录真删，等数据存储删除回调后才报完成/成功。
    BOOL saved = [self saveProfilesNow];
    NSString *profileDir = [self profileDirectoryForID:pid];
    NSError *removeError = nil;
    BOOL dirGone = ![NSFileManager.defaultManager
                        fileExistsAtPath:profileDir] ||
        [NSFileManager.defaultManager removeItemAtPath:profileDir
                                                 error:&removeError];
    dirGone = dirGone && ![NSFileManager.defaultManager
                              fileExistsAtPath:profileDir];
    [self updateDockBadge];
    [_suspendedThumbCache removeObjectForKey:pid];
    _suspendedSignature = nil;
    [self refreshSuspendedPreviews];
    void (^finish)(BOOL storeRemoved) = ^(BOOL storeRemoved) {
        if (!saved || !dirGone || !storeRemoved) {
            HSLog(NSLocalizedString(@"删除配置未完全成功 %@ saved=%d dirGone=%d store=%d", nil),
                  pid, saved, dirGone, storeRemoved);
            [self showAlertWithTitle:NSLocalizedString(@"删除未完全成功", nil)
                             message:NSLocalizedString(@"配置已从列表移除，但部分数据可能残留（落盘/目录/网站数据存储删除未确认）。重启 App 后孤儿清理会再处理；如仍残留，请在系统设置中清除 App 数据。", nil)];
        } else {
            HSLog(NSLocalizedString(@"删除配置 %@", nil), pid);
        }
        if (completion) completion();
    };
    if (NSProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 17) {
        NSUUID *uuid = [[NSUUID alloc] initWithUUIDString:pid];
        if (uuid && [WKWebsiteDataStore respondsToSelector:
                        @selector(removeDataStoreForIdentifier:completionHandler:)]) {
            // remove(forIdentifier:) silently no-ops while a
            // WebView holds the store, so we already switched
            // away above. Wait for the callback and verify the
            // identifier is really gone before reporting.
            [WKWebsiteDataStore removeDataStoreForIdentifier:uuid
                completionHandler:^{
                if ([WKWebsiteDataStore respondsToSelector:
                        @selector(fetchAllDataStoreIdentifiersWithCompletionHandler:)]) {
                    [WKWebsiteDataStore
                        fetchAllDataStoreIdentifiersWithCompletionHandler:
                        ^(NSArray<NSUUID *> *identifiers) {
                        BOOL stillThere = NO;
                        for (NSUUID *other in identifiers) {
                            if ([other.UUIDString.uppercaseString
                                    isEqualToString:
                                        uuid.UUIDString.uppercaseString])
                                stillThere = YES;
                        }
                        dispatch_async(dispatch_get_main_queue(), ^{
                            finish(!stillThere);
                        });
                    }];
                } else {
                    dispatch_async(dispatch_get_main_queue(), ^{
                        finish(YES);
                    });
                }
            }];
            return;
        }
    }
    // iOS <17: shared default store cannot be deleted per
    // profile; confirm dialog already disclosed this.
    finish(YES);
}
- (NSDictionary *)directoryStatsForProfileID:(NSString *)pid {
    long long count = 0;
    unsigned long long bytes = 0;
    HSDirectoryStats([self wwwDirectoryForProfileID:pid], &count, &bytes);
    return @{@"count": @(count), @"bytes": @(bytes),
             @"hasSite": @([self profileHasSite:pid])};
}
- (BOOL)profileHasBackup:(NSString *)pid {
    NSString *backup = [[self profileDirectoryForID:pid]
        stringByAppendingPathComponent:@"backup-www/index.html"];
    NSString *backupIndex = [[self profileDirectoryForID:pid]
        stringByAppendingPathComponent:@"backup-index.html"];
    NSFileManager *fm = NSFileManager.defaultManager;
    return [fm fileExistsAtPath:backup] || [fm fileExistsAtPath:backupIndex];
}
- (void)restoreBackupForProfile:(NSDictionary *)profile {
    NSString *pid = profile[@"id"];
    NSString *profileDir = [self profileDirectoryForID:pid];
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSString *backupWWW = [profileDir stringByAppendingPathComponent:@"backup-www"];
    NSString *backupIndex = [profileDir stringByAppendingPathComponent:@"backup-index.html"];
    NSFileManager *fm = NSFileManager.defaultManager;
    BOOL ok = NO;
    if ([fm fileExistsAtPath:[backupWWW stringByAppendingPathComponent:@"index.html"]]) {
        // Swap www <-> backup-www so restore itself is reversible.
        // Every step is checked: if www cannot be moved aside, the
        // backup is left untouched instead of colliding with it.
        NSString *tmp = [profileDir stringByAppendingPathComponent:@".restore-tmp"];
        [fm removeItemAtPath:tmp error:nil];
        BOOL hadWWW = [fm fileExistsAtPath:www];
        if (hadWWW && ![fm moveItemAtPath:www toPath:tmp error:nil]) {
            ok = NO;
        } else {
            ok = [fm moveItemAtPath:backupWWW toPath:www error:nil];
            if (ok && hadWWW)
                [fm moveItemAtPath:tmp toPath:backupWWW error:nil];
            if (!ok && hadWWW &&
                [fm fileExistsAtPath:tmp] &&
                ![fm fileExistsAtPath:www])
                [fm moveItemAtPath:tmp toPath:www error:nil];
        }
    } else if ([fm fileExistsAtPath:backupIndex]) {
        NSString *dest = [www stringByAppendingPathComponent:@"index.html"];
        NSString *tmp = [profileDir stringByAppendingPathComponent:@".restore-index-tmp"];
        NSString *staged = [profileDir stringByAppendingPathComponent:@".restore-index-new"];
        [fm removeItemAtPath:tmp error:nil];
        [fm removeItemAtPath:staged error:nil];
        BOOL hadDest = [fm fileExistsAtPath:dest];
        // Stage the restored index first; the live index is only
        // replaced once the replacement is known-good on disk.
        ok = [fm copyItemAtPath:backupIndex toPath:staged error:nil];
        if (ok && hadDest)
            ok = [fm copyItemAtPath:dest toPath:tmp error:nil];
        if (ok) {
            [fm removeItemAtPath:dest error:nil];
            ok = [fm moveItemAtPath:staged toPath:dest error:nil];
            if (!ok && hadDest && [fm fileExistsAtPath:tmp])
                [fm copyItemAtPath:tmp toPath:dest error:nil];
        }
        if (ok && hadDest && [fm fileExistsAtPath:tmp]) {
            [fm removeItemAtPath:backupIndex error:nil];
            [fm moveItemAtPath:tmp toPath:backupIndex error:nil];
        }
        [fm removeItemAtPath:staged error:nil];
    }
    if (ok) {
        for (NSMutableDictionary *p in self.profiles) {
            if ([p[@"id"] isEqualToString:pid]) {
                [p removeObjectForKey:@"interactionState"];
                [p removeObjectForKey:@"lastURL"];
            }
        }
        [self clearSuspendedStateForProfileID:pid];
        [self clearSavedPageStateForProfileID:pid];
        [self saveProfiles];
        [self showToast:NSLocalizedString(@"已恢复上一版站点（再恢复一次可换回）", nil) success:YES];
        if ([pid isEqualToString:self.currentProfileID]) [self loadCurrentProfilePage];
    } else {
        [self showAlertWithTitle:NSLocalizedString(@"恢复失败", nil) message:NSLocalizedString(@"没有找到可恢复的上一版站点。", nil)];
    }
}

// 房主批准弹窗（原生 UI）：附近一键申请，无配对码。超时由
// HSLANManager 侧兜底拒绝；点拒绝/信任与 Android 同语义。
- (void)presentLANJoinRequest:(NSDictionary *)event {
    NSString *requestId = event[@"requestId"];
    if (!requestId.length) return;
    NSString *name = event[@"name"];
    NSString *role = event[@"role"];
    NSString *roleLabel = [role isEqualToString:@"spectator"]
        ? NSLocalizedString(@"观战", nil)
        : [role isEqualToString:@"display"]
        ? NSLocalizedString(@"大屏", nil)
        : [role isEqualToString:@"gamepad"]
        ? NSLocalizedString(@"手柄", nil)
        : NSLocalizedString(@"玩家", nil);
    NSString *fingerprint = event[@"fingerprint"] ?: @"";
    if (fingerprint.length > 12)
        fingerprint = [fingerprint substringToIndex:12];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"附近设备申请加入", nil)
        message:[NSString stringWithFormat:
            NSLocalizedString(@"%@ 想以「%@」身份加入你的房间。\n设备指纹：%@…\n不认识就拒绝；信任后该设备下次免批准。", nil),
            name.length ? name : NSLocalizedString(@"未命名设备", nil),
            roleLabel, fingerprint]
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"批准", nil)
        style:UIAlertActionStyleDefault
        handler:^(__kindof UIAlertAction *a) {
            [HSLANManager.sharedManager approveJoinRequest:requestId
                                                     trust:NO];
        }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"批准并信任", nil)
        style:UIAlertActionStyleDefault
        handler:^(__kindof UIAlertAction *a) {
            [HSLANManager.sharedManager approveJoinRequest:requestId
                                                     trust:YES];
        }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"拒绝", nil)
        style:UIAlertActionStyleCancel
        handler:^(__kindof UIAlertAction *a) {
            [HSLANManager.sharedManager denyJoinRequest:requestId];
        }]];
    [[self topmostViewController] presentViewController:alert
                                               animated:YES
                                             completion:nil];
}

// 多版本快照（与 Android/桌面同语义）：versions/<id>/www +
// meta.json；先写 .tmp-<id> 再 rename 落位；回滚是交换（当前
// 先存新快照），保留上限 5。Web 存储（WKWebsiteDataStore）
// 不在快照内，面板文案如实标注。
- (NSString *)snapshotsDirectoryForProfileID:(NSString *)pid {
    return [[self profileDirectoryForID:pid]
        stringByAppendingPathComponent:@"versions"];
}
- (NSArray<NSDictionary *> *)snapshotsForProfileID:(NSString *)pid {
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *dir = [self snapshotsDirectoryForProfileID:pid];
    NSMutableArray *out = [NSMutableArray array];
    for (NSString *name in [fm contentsOfDirectoryAtPath:dir
                                                   error:nil]) {
        NSString *full = [dir stringByAppendingPathComponent:name];
        if ([name hasPrefix:@".tmp-"] ||
            [name hasPrefix:@".rollback-"]) {
            [fm removeItemAtPath:full error:nil];
            continue;
        }
        NSString *metaPath =
            [full stringByAppendingPathComponent:@"meta.json"];
        NSDictionary *attrs = [fm attributesOfItemAtPath:metaPath
                                                   error:nil];
        NSData *data = attrs.fileSize <= 65536
            ? [NSData dataWithContentsOfMappedFile:metaPath] : nil;
        NSDictionary *meta = data
            ? [NSJSONSerialization JSONObjectWithData:data
                                              options:0 error:nil]
            : nil;
        if ([meta isKindOfClass:NSDictionary.class] &&
            [fm fileExistsAtPath:
                [full stringByAppendingPathComponent:@"www"]]) {
            [out addObject:meta];
        }
    }
    [out sortUsingComparator:^NSComparisonResult(NSDictionary *a,
                                                 NSDictionary *b) {
        return [b[@"createdAt"] compare:a[@"createdAt"]];
    }];
    return out;
}
- (BOOL)createSnapshotForProfile:(NSDictionary *)profile
                           label:(NSString *)label {
    return [self createSnapshotForProfile:profile label:label
                                     keep:5 protectID:nil];
}
- (BOOL)createSnapshotForProfile:(NSDictionary *)profile
                           label:(NSString *)label
                            keep:(NSUInteger)keep
                       protectID:(NSString *)protectID {
    NSString *pid = profile[@"id"];
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSFileManager *fm = NSFileManager.defaultManager;
    if (![fm fileExistsAtPath:www]) return NO;
    long long nowMs = (long long)(NSDate.date.timeIntervalSince1970
                                  * 1000);
    NSString *sid = [NSString stringWithFormat:@"%013lld-%@",
        nowMs, [NSUUID.UUID.UUIDString.lowercaseString
                    substringToIndex:6]];
    NSString *dir = [self snapshotsDirectoryForProfileID:pid];
    [fm createDirectoryAtPath:dir withIntermediateDirectories:YES
                   attributes:nil error:nil];
    NSString *tmp = [dir stringByAppendingPathComponent:
        [@".tmp-" stringByAppendingString:sid]];
    [fm removeItemAtPath:tmp error:nil];
    [fm createDirectoryAtPath:tmp withIntermediateDirectories:YES
                   attributes:nil error:nil];
    if (![fm copyItemAtPath:www
                     toPath:[tmp stringByAppendingPathComponent:@"www"]
                      error:nil]) {
        [fm removeItemAtPath:tmp error:nil];
        return NO;
    }
    NSDictionary *meta = @{@"id": sid, @"createdAt": @(nowMs),
                           @"label": label ?: @""};
    NSData *data = [NSJSONSerialization dataWithJSONObject:meta
                                                   options:0
                                                     error:nil];
    [data writeToFile:[tmp stringByAppendingPathComponent:@"meta.json"]
           atomically:YES];
    if (![fm moveItemAtPath:tmp
                     toPath:[dir stringByAppendingPathComponent:sid]
                      error:nil]) {
        [fm removeItemAtPath:tmp error:nil];
        return NO;
    }
    // Prune to keep, never deleting protectID (rollback target:
    // keep+1 + explicit protection, same as desktop/Android).
    NSArray *all = [self snapshotsForProfileID:pid];
    NSUInteger kept = 0;
    for (NSDictionary *meta in all) {
        if (protectID && [meta[@"id"] isEqualToString:protectID]) {
            kept++;
            continue;
        }
        if (kept < keep) {
            kept++;
            continue;
        }
        NSString *doomed = [dir stringByAppendingPathComponent:
                                 meta[@"id"]];
        if (![fm removeItemAtPath:doomed error:nil] &&
            [fm fileExistsAtPath:doomed]) {
            HSLog(NSLocalizedString(@"快照 prune 删除失败 %@", nil),
                  meta[@"id"]);
        }
    }
    return YES;
}
- (void)pruneSnapshotsForProfileID:(NSString *)pid
                              keep:(NSUInteger)keep {
    NSString *dir = [self snapshotsDirectoryForProfileID:pid];
    NSArray *all = [self snapshotsForProfileID:pid];
    NSFileManager *fm = NSFileManager.defaultManager;
    for (NSUInteger i = keep; i < all.count; i++) {
        [fm removeItemAtPath:[dir stringByAppendingPathComponent:
                                  all[i][@"id"]]
                       error:nil];
    }
}
- (BOOL)rollbackProfile:(NSDictionary *)profile
           toSnapshotID:(NSString *)sid {
    NSString *pid = profile[@"id"];
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *snapWWW = [[[self snapshotsDirectoryForProfileID:pid]
        stringByAppendingPathComponent:sid]
        stringByAppendingPathComponent:@"www"];
    if (![fm fileExistsAtPath:snapWWW]) return NO;
    // keep+1 且保护目标：目标是最旧时自动快照的 prune 曾把
    // 它删掉，随后复制失败/空站（审计 P1）。
    if (![self createSnapshotForProfile:profile
                                   label:NSLocalizedString(@"回滚前自动快照", nil)
                                    keep:6 protectID:sid])
        return NO;
    if (![fm fileExistsAtPath:snapWWW]) return NO;
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSString *profileDir = [self profileDirectoryForID:pid];
    NSString *staging = [profileDir stringByAppendingPathComponent:
                             @".rollback-staging"];
    NSString *old = [profileDir stringByAppendingPathComponent:
                         @".rollback-old"];
    [fm removeItemAtPath:staging error:nil];
    [fm removeItemAtPath:old error:nil];
    if (![fm copyItemAtPath:snapWWW toPath:staging error:nil])
        return NO;
    BOOL hadWWW = [fm fileExistsAtPath:www];
    if (hadWWW && ![fm moveItemAtPath:www toPath:old error:nil]) {
        [fm removeItemAtPath:staging error:nil];
        return NO;
    }
    if (![fm moveItemAtPath:staging toPath:www error:nil]) {
        if (hadWWW) [fm moveItemAtPath:old toPath:www error:nil];
        return NO;
    }
    [fm removeItemAtPath:old error:nil];
    [self pruneSnapshotsForProfileID:pid keep:5];
    if ([pid isEqualToString:self.currentProfileID])
        [self loadCurrentProfilePage];
    return YES;
}
- (void)presentSnapshotsForProfile:(NSDictionary *)profile
                fromViewController:(UIViewController *)presenter {
    NSString *pid = profile[@"id"];
    NSArray<NSDictionary *> *snaps = [self snapshotsForProfileID:pid];
    UIAlertController *sheet = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"版本快照 · %@", nil),
            profile[@"name"] ?: @""]
        message:NSLocalizedString(@"站点文件快照（最多 5 个）；登录数据/localStorage 不在快照内。点快照回滚，回滚前自动存当前版。", nil)
        preferredStyle:UIAlertControllerStyleActionSheet];
    __weak typeof(self) weakSelf = self;
    [sheet addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"保存当前版本快照", nil)
        style:UIAlertActionStyleDefault
        handler:^(__kindof UIAlertAction *a) {
            dispatch_async(dispatch_get_global_queue(
                               QOS_CLASS_USER_INITIATED, 0), ^{
                BOOL ok = [weakSelf createSnapshotForProfile:profile
                    label:NSLocalizedString(@"手动快照", nil)];
                dispatch_async(dispatch_get_main_queue(), ^{
                    [weakSelf showToast:ok
                        ? NSLocalizedString(@"快照已保存", nil)
                        : NSLocalizedString(@"快照失败", nil)
                                success:ok];
                });
            });
        }]];
    NSDateFormatter *fmt = [[NSDateFormatter alloc] init];
    fmt.dateFormat = @"MM-dd HH:mm";
    for (NSDictionary *meta in snaps) {
        NSDate *date = [NSDate dateWithTimeIntervalSince1970:
            [meta[@"createdAt"] doubleValue] / 1000.0];
        NSString *title = [NSString stringWithFormat:@"%@ · %@",
            [fmt stringFromDate:date], meta[@"label"] ?: @""];
        [sheet addAction:[UIAlertAction
            actionWithTitle:title
            style:UIAlertActionStyleDefault
            handler:^(__kindof UIAlertAction *a) {
                dispatch_async(dispatch_get_global_queue(
                                   QOS_CLASS_USER_INITIATED, 0), ^{
                    BOOL ok = [weakSelf rollbackProfile:profile
                                         toSnapshotID:meta[@"id"]];
                    dispatch_async(dispatch_get_main_queue(), ^{
                        [weakSelf showToast:ok
                            ? NSLocalizedString(@"已回滚", nil)
                            : NSLocalizedString(@"回滚失败", nil)
                                    success:ok];
                    });
                });
            }]];
    }
    [sheet addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
        style:UIAlertActionStyleCancel handler:nil]];
    sheet.popoverPresentationController.sourceView = presenter.view;
    sheet.popoverPresentationController.sourceRect =
        CGRectMake(presenter.view.bounds.size.width / 2,
                   presenter.view.bounds.size.height / 2, 1, 1);
    [presenter presentViewController:sheet animated:YES completion:nil];
}


- (void)duplicateProfile:(NSDictionary *)profile completion:(void (^)(BOOL))completion {
    NSString *srcWWW = [self wwwDirectoryForProfileID:profile[@"id"]];
    NSString *name = [NSString stringWithFormat:NSLocalizedString(@"%@ 副本", nil), profile[@"name"] ?: NSLocalizedString(@"配置", nil)];
    NSMutableDictionary *copy = [self createProfileWithName:name];
    if (copy) HSScreenCopyProfile(profile[@"id"], copy[@"id"]); // spec §4.3
    if (!copy) {
        [self showAlertWithTitle:NSLocalizedString(@"复制失败", nil)
                         message:NSLocalizedString(@"新建配置目录失败，请检查剩余空间后重试。", nil)];
        if (completion) completion(NO);
        return;
    }
    NSString *dstWWW = [self wwwDirectoryForProfileID:copy[@"id"]];
    // Snapshot everything the background copy needs on the main
    // thread; profiles are main-thread-owned and the copy dict is
    // already in the profiles array, so background mutation races
    // with switch/delete/save.
    NSMutableDictionary *pkgSnapshot = [NSMutableDictionary dictionary];
    if (HSProfileIsPackage(profile)) {
        for (NSString *key in @[@"pkgFormatVersion", @"pkgName",
                 @"pkgVersion", @"pkgAuthor", @"pkgDescription",
                 @"pkgEntry", @"pkgPermissions", @"pkgUndeclared", @"pkgLan",
                 @"pkgId", @"pkgGranted", @"pkgTiers",
                 @"pkgNetworkAllowlist", @"pkgUserAllowlist",
                 @"pkgPermissionReasons", @"pkgAccessLog",
                 @"pkgMinAppVersion", @"pkgThemeColor", @"pkgIconPath"]) {
            if (profile[key]) pkgSnapshot[key] = profile[key];
        }
    }
    NSString *iconName = HSPackageSafeRelativePath(profile[@"pkgIconPath"]);
    NSString *iconSource = iconName.length
        ? [[self profileDirectoryForID:profile[@"id"]]
              stringByAppendingPathComponent:iconName] : nil;
    NSString *iconDest = iconName.length
        ? [[self profileDirectoryForID:copy[@"id"]]
              stringByAppendingPathComponent:iconName] : nil;
    NSString *copyID = copy[@"id"];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        NSFileManager *fm = NSFileManager.defaultManager;
        NSError *error = nil;
        [fm removeItemAtPath:dstWWW error:nil];
        BOOL ok = [fm copyItemAtPath:srcWWW toPath:dstWWW error:&error];
        if (ok && iconSource) {
            [fm copyItemAtPath:iconSource toPath:iconDest error:nil];
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            if (ok) {
                // Apply the snapshot only if the copy still exists.
                NSMutableDictionary *live = nil;
                for (NSMutableDictionary *p in self.profiles)
                    if ([p[@"id"] isEqualToString:copyID]) live = p;
                if (live) {
                    for (NSString *key in pkgSnapshot)
                        live[key] = pkgSnapshot[key];
                }
                copy[@"importedAt"] = @(NSDate.date.timeIntervalSince1970);
                [self writeProfileMeta:copy];
                [self saveProfiles];
                [self showToast:[NSString stringWithFormat:
                    NSLocalizedString(@"已复制为「%@」（站点文件已复制，登录数据不复制）", nil), name] success:YES];
            } else {
                [self deleteProfile:copy];
                [self showAlertWithTitle:NSLocalizedString(@"复制失败", nil)
                                 message:error.localizedDescription ?: NSLocalizedString(@"未知错误", nil)];
            }
            if (completion) completion(ok);
        });
    });
}
- (void)clearCacheForProfile:(NSDictionary *)profile allData:(BOOL)allData
                  completion:(void (^)(void))completion {
    NSString *pid = profile[@"id"];
    WKWebsiteDataStore *store = nil;
    if ([pid isEqualToString:self.currentProfileID] && self.webView) {
        store = self.webView.configuration.websiteDataStore;
    } else if (NSProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 17) {
        NSUUID *uuid = [[NSUUID alloc] initWithUUIDString:pid];
        if (uuid && [WKWebsiteDataStore respondsToSelector:@selector(dataStoreForIdentifier:)]) {
            store = [WKWebsiteDataStore dataStoreForIdentifier:uuid];
        }
    }
    if (!store) {
        if (![pid isEqualToString:self.currentProfileID]) {
            [self showToast:NSLocalizedString(@"此系统版本无法单独清非当前配置的数据，请切换到该配置再清", nil)];
            if (completion) completion();
            return;
        }
        store = WKWebsiteDataStore.defaultDataStore;
    }
    NSSet<NSString *> *types;
    if (allData) {
        types = WKWebsiteDataStore.allWebsiteDataTypes;
    } else {
        types = [NSSet setWithObjects:WKWebsiteDataTypeDiskCache,
                 WKWebsiteDataTypeMemoryCache, WKWebsiteDataTypeOfflineWebApplicationCache,
                 WKWebsiteDataTypeFetchCache, WKWebsiteDataTypeServiceWorkerRegistrations, nil];
    }
    // iOS <17 无 per-profile 数据存储：当前配置用的是共享
    // default store，清它实际清全部配置，文案如实明说。
    BOOL sharedStore =
        NSProcessInfo.processInfo.operatingSystemVersion.majorVersion < 17;
    [store removeDataOfTypes:types modifiedSince:NSDate.distantPast completionHandler:^{
        dispatch_async(dispatch_get_main_queue(), ^{
            if (allData) {
                [self clearSuspendedStateForProfileID:pid];
                [self saveProfiles];
                [self refreshSuspendedPreviews];
            }
            NSString *doneText;
            if (sharedStore && allData) {
                doneText = NSLocalizedString(@"已清除全部配置的网站数据（此系统版本各配置共享存储，登录状态已退出）", nil);
            } else if (sharedStore) {
                doneText = NSLocalizedString(@"已清除全部配置的缓存（此系统版本各配置共享存储，登录状态保留）", nil);
            } else {
                doneText = allData
                    ? NSLocalizedString(@"已清除该配置全部网站数据（登录状态已退出）", nil)
                    : NSLocalizedString(@"已清除该配置缓存（登录状态保留）", nil);
            }
            [self showToast:doneText success:YES];
            if (allData && [pid isEqualToString:self.currentProfileID]) {
                [self reloadCurrentPage];
            }
            if (completion) completion();
        });
    }];
}

#pragma mark v1 Documents compatibility

// Files dropped into Documents/www or Documents/index.html (v1 habit) are
// synced into the first profile when they change (kept from v2).
- (BOOL)syncV1DocumentsIfNeededForDefaultID:(NSString *)defaultID
                                  currentID:(NSString *)currentID
                             knownSignature:(NSString *)knownSignature
                              signatureOut:(NSString **)signatureOut {
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *docs = DocumentsDirectory();
    NSString *docsWWW = [docs stringByAppendingPathComponent:@"www"];
    NSString *docsIndex = [docs stringByAppendingPathComponent:@"index.html"];
    NSString *signature = nil;
    NSString *sourceDir = nil;
    NSString *sourceIndex = nil;
    if ([fm fileExistsAtPath:[docsWWW stringByAppendingPathComponent:@"index.html"]]) {
        signature = [@"www:" stringByAppendingString:DirectorySignature(docsWWW) ?: @""];
        sourceDir = docsWWW;
    } else if ([fm fileExistsAtPath:docsIndex]) {
        NSDictionary *attrs = [fm attributesOfItemAtPath:docsIndex error:nil];
        signature = [NSString stringWithFormat:@"index:%llu-%.3f",
                     [attrs[NSFileSize] unsignedLongLongValue],
                     [attrs[NSFileModificationDate] timeIntervalSince1970]];
        sourceIndex = docsIndex;
    }
    if (!signature || [signature isEqualToString:knownSignature]) return NO;
    if (!defaultID.length) return NO;
    NSString *destWWW = [self wwwDirectoryForProfileID:defaultID];
    NSError *error = nil;
    if (sourceDir) {
        NSString *tmp = [destWWW stringByAppendingString:@".sync-tmp"];
        NSString *old = [destWWW stringByAppendingString:@".sync-old"];
        [fm removeItemAtPath:tmp error:nil];
        [fm removeItemAtPath:old error:nil];
        if (![fm copyItemAtPath:sourceDir toPath:tmp error:&error]) return NO;
        BOOL hadDest = [fm fileExistsAtPath:destWWW];
        if (hadDest && ![fm moveItemAtPath:destWWW toPath:old error:&error]) {
            [fm removeItemAtPath:tmp error:nil];
            return NO;
        }
        if (![fm moveItemAtPath:tmp toPath:destWWW error:&error]) {
            if (hadDest) [fm moveItemAtPath:old toPath:destWWW error:nil];
            return NO;
        }
        [fm removeItemAtPath:old error:nil];
    } else if (sourceIndex) {
        [fm createDirectoryAtPath:destWWW withIntermediateDirectories:YES
                       attributes:nil error:nil];
        NSString *dest = [destWWW stringByAppendingPathComponent:@"index.html"];
        NSString *tmp = [dest stringByAppendingString:@".sync-tmp"];
        [fm removeItemAtPath:tmp error:nil];
        if (![fm copyItemAtPath:sourceIndex toPath:tmp error:&error]) return NO;
        [fm removeItemAtPath:dest error:nil];
        if (![fm moveItemAtPath:tmp toPath:dest error:&error]) return NO;
    }
    if (signatureOut) *signatureOut = signature;
    return [currentID isEqualToString:defaultID];
}

#pragma mark Lifecycle

- (void)viewDidLoad {
    [super viewDidLoad];
    HSRegisterDefaults();
    {
        NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
        if ([defaults boolForKey:@"shell.sessionRunning"]) {
            HSLog(NSLocalizedString(@"上次会话未正常结束（可能崩溃或被系统终止）；如有崩溃记录已置于日志顶部，请一键复制反馈", nil));
        }
        if (HSPreviousCrashText().length) {
            HSLog(NSLocalizedString(@"检测到上次崩溃/异常记录，见「设置 → 操作日志」顶部", nil));
        }
        [defaults setBool:YES forKey:@"shell.sessionRunning"];
        // No synchronize on the launch path (v3.4); backgrounding
        // still synchronizes, and defaults flush periodically.
    }
    self.view.backgroundColor = HSBgBase();
    HSApplyMaxContentSize(self.view);
    _toastQueue = [NSMutableArray array];
    _modalQueue = [NSMutableArray array];
    _geoWaiters = [NSMutableArray array];
    _downloads = [NSMapTable weakToStrongObjectsMapTable];
    _downloadDestinations = [NSMapTable weakToStrongObjectsMapTable];
    self.guideToken = [NSUUID.UUID.UUIDString stringByReplacingOccurrencesOfString:@"-"
                                                                        withString:@""];
    [self loadProfiles];
    // Performance mode + thermal governor: start before chrome is
    // built so the first frame already uses the right glass tier.
    HSPerfStart();
    [self applyPerfOverrideForCurrentProfile];
    [NSNotificationCenter.defaultCenter
        addObserver:self selector:@selector(perfModeChanged:)
               name:HSPerfModeChangedNotification object:nil];
    {
        NSMutableArray<NSString *> *ids = [NSMutableArray array];
        for (NSDictionary *p in self.profiles) {
            if ([p[@"id"] isKindOfClass:NSString.class]) [ids addObject:p[@"id"]];
        }
        HSScreenMigrateExistingProfiles(ids);
    }
    // v3.4: v1 Documents sync (recursive signature scan + possible
    // whole-tree copy) no longer blocks first frame on the main
    // thread. appDidBecomeActive runs it on a utility queue right
    // after launch and refreshes Home when it lands.
    [self installChrome];
    [self installDock];
    // v3.6 experimental LAN: manager callbacks push into the page
    // (window.StarDockLAN) and refresh the native status pill, so
    // basic state is visible even for pages with zero LAN code.
    {
        __weak typeof(self) weakSelf = self;
        HSLANManager.sharedManager.onMessage =
            ^(NSDictionary *detail) {
                [weakSelf pushLANMessageToPage:detail];
            };
        HSLANManager.sharedManager.onState =
            ^(NSDictionary *state) {
                [weakSelf pushLANStateToPage];
                [weakSelf updateLANPill];
            };
        HSLANManager.sharedManager.onEvent =
            ^(NSDictionary *event) {
                [weakSelf pushLANEventToPage:event];
                if ([event[@"kind"] isEqualToString:@"join-request"]) {
                    [weakSelf presentLANJoinRequest:event];
                }
            };
        [self updateLANPill];
    }
    // v3.7 DevPush receiver: foreground Bonjour + TCP push import.
    [self setupDevPush];
    [self installSuspendedBar];
    // Cold start (process was killed / first launch): land on the
    // guide/profile Home page, never auto-jump back into the last
    // HTML page. Data stays; Home offers continue-last-page.
    // Hot resume never re-runs viewDidLoad, so it keeps the page.
    _coldStartHomePending = YES;
    self.clipChangeCountAtResign = -1;
    [self rebuildWebViewAndLoad];
    [self applyDockSettings];
    [self applyScreenSettings];
    NSNotificationCenter *nc = NSNotificationCenter.defaultCenter;
    [nc addObserver:self selector:@selector(appDidBecomeActive)
               name:UIApplicationDidBecomeActiveNotification object:nil];
    [nc addObserver:self selector:@selector(appWillResignActive)
               name:UIApplicationWillResignActiveNotification object:nil];
    [nc addObserver:self selector:@selector(appDidEnterBackground)
               name:UIApplicationDidEnterBackgroundNotification object:nil];
    [nc addObserver:self selector:@selector(appWillTerminate)
               name:UIApplicationWillTerminateNotification object:nil];
    [nc addObserver:self selector:@selector(keyboardWillChangeFrame:)
               name:UIKeyboardWillChangeFrameNotification object:nil];
    [nc addObserver:self selector:@selector(keyboardWillHide:)
               name:UIKeyboardWillHideNotification object:nil];
    [nc addObserver:self selector:@selector(windowDidBecomeVisible:)
               name:UIWindowDidBecomeVisibleNotification object:nil];
    // Background audio session so web music keeps playing when
    // locked; category setup deferred past first frame (v3.4).
    dispatch_async(dispatch_get_main_queue(), ^{
        [AVAudioSession.sharedInstance
            setCategory:AVAudioSessionCategoryPlayback
            withOptions:AVAudioSessionCategoryOptionMixWithOthers
                  error:nil];
    });
    [self applyIdleTimerState];
    HSLog(NSLocalizedString(@"v3 启动，配置 %lu 个，当前 %@", nil), (unsigned long)self.profiles.count,
          self.currentProfile[@"name"]);
    // v3.6.1: delayed silent update check (never blocks launch;
    // no network / no update / ignored tag all stay quiet).
    // Delay scales with the performance mode, and the silent
    // check is skipped entirely while the device is seriously
    // hot (manual check in Settings always runs).
    {
        __weak typeof(self) weakSelf = self;
        int delay = HSPerfCurrentParams().update_check_delay_s;
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                     (int64_t)(delay * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            if (!hs_perf_silent_update_allowed(
                    (int)HSPerfThermalLevel()))
                return;
            [weakSelf checkForUpdateManual:NO completion:nil];
        });
    }
    // Preload/warm-up after first frame, per mode budget:
    // performance warms the shared process pool + default data
    // store so the first profile switch/popup reuses a warm
    // WebContent process; balanced warms the pool only; saver
    // warms nothing.
    {
        int preload = HSPerfCurrentParams().preload_level;
        if (preload > 0) {
            dispatch_async(dispatch_get_main_queue(), ^{
                (void)HSSharedProcessPool();
                if (preload >= 2)
                    (void)WKWebsiteDataStore.defaultDataStore;
            });
        }
    }
}
- (void)dealloc {
    [NSNotificationCenter.defaultCenter removeObserver:self];
    @try {
        [self.webView removeObserver:self forKeyPath:@"estimatedProgress"];
        [self.webView removeObserver:self forKeyPath:@"canGoBack"];
        [self.webView removeObserver:self forKeyPath:@"canGoForward"];
        [self.webView removeObserver:self forKeyPath:@"loading"];
        [self.webView.scrollView removeObserver:self
                                     forKeyPath:@"contentOffset"];
    } @catch (NSException *e) {}
    [_dockTimer invalidate];
}
- (void)appWillResignActive {
    self.clipChangeCountAtResign =
        UIPasteboard.generalPasteboard.changeCount;
    // v3.2 data safety: flush page data (save hook + localStorage
    // verify + form snapshot) whenever we might lose the foreground.
    // No blur here: resign-active also fires for Control Center etc.
    [self flushPageDataWithReason:NSLocalizedString(@"切到后台", nil)
              blurActiveElement:NO completion:nil];
    [_dockTimer invalidate];
}
- (void)applyIdleTimerState {
    // User setting OR page-requested keepAwake; either keeps the
    // screen on, neither can force the other's choice off.
    UIApplication.sharedApplication.idleTimerDisabled =
        [NSUserDefaults.standardUserDefaults boolForKey:kKeepAwake] ||
        _sdKeepAwake;
}

#pragma mark Bridge identity + native tier gate

// The only origin that may use the native bridge: the current
// profile's own app:// host, while profile content (not the guide
// home page) is showing. A local page that navigates to a remote
// https origin leaves the bridge behind: the remote main frame,
// popups and the catalog all fail this check.
- (BOOL)isLocalProfileURL:(NSURL *)url {
    if (self.guideShowing || !url) return NO;
    return [url.scheme.lowercaseString isEqualToString:@"app"] &&
        url.port == nil &&
        [url.host.lowercaseString isEqualToString:
            [self hostForProfileID:self.currentProfileID]];
}
- (BOOL)isBridgeIdentityValidForWebView:(WKWebView *)webView
                                  frame:(WKFrameInfo *)frame
                            mainFrame:(BOOL)mainFrame {
    if (webView != self.webView || !frame) return NO;
    if (mainFrame && !frame.isMainFrame) return NO;
    // Sender frame and the currently committed main-frame document
    // must both be the profile origin, so a message queued by a
    // local page cannot land after navigation to a remote page.
    return [self isLocalProfileURL:frame.request.URL] &&
           [self isLocalProfileURL:self.webView.URL];
}
- (NSString *)sessionApprovalKeyForProfileID:(NSString *)pid
                                         perm:(NSString *)perm {
    // Session approvals are bound to profile + origin + permission;
    // approving in one profile never authorizes another.
    return [NSString stringWithFormat:@"%@|app://%@|%@",
        pid ?: @"?", [self hostForProfileID:pid ?: @""], perm ?: @""];
}
- (void)clearSessionApprovalsForProfileID:(NSString *)pid {
    if (!pid) { // nil = every profile (global revoke)
        [_sdSessionApproved removeAllObjects];
        [_sdOnceGrants removeAllObjects];
        return;
    }
    NSString *prefix = [pid stringByAppendingString:@"|"];
    for (NSString *key in [_sdSessionApproved.allObjects copy])
        if ([key hasPrefix:prefix])
            [_sdSessionApproved removeObject:key];
    for (NSString *key in [_sdOnceGrants.allKeys copy])
        if ([key hasPrefix:prefix])
            [_sdOnceGrants removeObjectForKey:key];
}
// Tier state machine, enforced natively at every sensitive use
// (sdCall, clipboard/geo/download/LAN bridge actions, media/motion/
// geolocation delegates, navigation downloads). The JS layer's
// authorize() is only a pre-flight; skipping it changes nothing.
- (void)authorizePermission:(NSString *)perm forUse:(BOOL)forUse
                 completion:(void (^)(BOOL granted))completion {
    if (!completion) return;
    NSDictionary *profile = self.currentProfile;
    NSString *pid = self.currentProfileID;
    NSUInteger generation = _bridgeGeneration;
    if (!perm || ![HSPackagePermissionNames() containsObject:perm] ||
        ![self checkPackagePermission:perm]) {
        [self logAccessType:@"deny" perm:perm host:nil
                     result:@"deny" detail:nil];
        completion(NO);
        return;
    }
    NSString *tier = HSProfileTier(profile, perm);
    NSString *key = [self sessionApprovalKeyForProfileID:pid perm:perm];
    if ([tier isEqualToString:@"always"] ||
        ([tier isEqualToString:@"session"] &&
         [_sdSessionApproved containsObject:key])) {
        completion(YES);
        return;
    }
    // A "once" approval is a 60s, generation-bound window: the
    // authorize()-then-call pair and short polling loops (location
    // watch) prompt once, navigation or expiry prompts again.
    NSDictionary *once = _sdOnceGrants[key];
    if (once &&
        [once[@"generation"] unsignedIntegerValue] == generation &&
        [once[@"expiry"] doubleValue] >
            NSDate.date.timeIntervalSince1970) {
        completion(YES);
        return;
    }
    if (once) [_sdOnceGrants removeObjectForKey:key];
    NSString *reason = profile[@"pkgPermissionReasons"][perm];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"「%@」请求%@权限", nil),
            profile[@"name"] ?: @"", HSPackagePermissionDisplayName(perm)]
                         message:reason.length ? reason
            : NSLocalizedString(@"作者未说明用途。拒绝不会影响已保存的数据，可随时在配置的权限区改判。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    __block BOOL answered = NO;
    void (^finish)(NSInteger) = ^(NSInteger choice) {
        if (answered) return;
        answered = YES;
        // Navigation / profile switch while the prompt was up: the
        // answer belonged to the old document, grant nothing.
        if (generation != _bridgeGeneration ||
            ![pid isEqualToString:self.currentProfileID]) {
            completion(NO);
            return;
        }
        if (choice < 0 || choice > 2) {
            [self logAccessType:@"deny" perm:perm host:nil
                         result:@"deny" detail:nil];
            completion(NO);
            return;
        }
        if (choice == 0) {
            if (!_sdOnceGrants)
                _sdOnceGrants = [NSMutableDictionary dictionary];
            _sdOnceGrants[key] = @{
                @"generation": @(generation),
                @"expiry": @(NSDate.date.timeIntervalSince1970 + 60),
            };
        } else if (choice == 1) {
            if (!_sdSessionApproved)
                _sdSessionApproved = [NSMutableSet set];
            [_sdSessionApproved addObject:key];
        } else if (choice == 2) {
            for (NSMutableDictionary *prof in self.profiles) {
                if ([prof[@"id"] isEqualToString:pid]) {
                    NSMutableDictionary *tiers =
                        [prof[@"pkgTiers"]
                            isKindOfClass:NSDictionary.class]
                            ? [prof[@"pkgTiers"] mutableCopy]
                            : [NSMutableDictionary dictionary];
                    tiers[perm] = @"always";
                    prof[@"pkgTiers"] = tiers;
                }
            }
            [self saveProfiles];
        }
        [self logAccessType:@"grant" perm:perm host:nil
                     result:@"allow"
                     detail:@[@"once", @"session", @"always"][choice]];
        completion(YES);
    };
    NSArray *choices = @[NSLocalizedString(@"仅本次", nil),
        NSLocalizedString(@"本次运行", nil),
        NSLocalizedString(@"始终允许", nil),
        NSLocalizedString(@"拒绝", nil)];
    for (NSInteger i = 0; i < (NSInteger)choices.count; i++) {
        [alert addAction:[UIAlertAction
            actionWithTitle:choices[i]
                      style:i == 3 ? UIAlertActionStyleCancel
                                   : UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
            finish(i == 3 ? -1 : i);
        }]];
    }
    [self presentAlertQueued:alert onCancel:^{ finish(-1); }];
}
// Register one StarDock reply context under the key
// "generation:pageID" and return an opaque native ID encoding
// (generation << 32 | pageID) for every downstream async closure
// to carry. A second request reusing the same page ID in the same
// generation is rejected (nil) instead of overwriting the first
// request's context, and a reply minted in an older generation
// can never be mistaken for a same-ID request in the new document.
- (NSNumber *)registerSdReplyPageID:(NSNumber *)pageID {
    if (![pageID isKindOfClass:NSNumber.class]) return nil;
    long long pid = pageID.longLongValue;
    if (pid <= 0 || pid > 0x7fffffff ||
        pageID.doubleValue != (double)pid ||
        _bridgeGeneration > 0x7fffffff)
        return nil;
    if (!_sdReplyContexts)
        _sdReplyContexts = [NSMutableDictionary dictionary];
    if (_sdReplyContexts.count > 256) {
        // Prune dead generations only; never wipe live contexts
        // (a wiped context must not turn into an unbound reply).
        NSString *livePrefix = [NSString stringWithFormat:@"%lu:",
            (unsigned long)_bridgeGeneration];
        for (NSString *key in [_sdReplyContexts.allKeys copy])
            if (![key hasPrefix:livePrefix])
                [_sdReplyContexts removeObjectForKey:key];
        if (_sdReplyContexts.count > 256) return nil;
    }
    NSString *key = [NSString stringWithFormat:@"%lu:%lld",
        (unsigned long)_bridgeGeneration, pid];
    if (_sdReplyContexts[key]) return nil; // reject overwrite
    _sdReplyContexts[key] = @{
        @"profileID": self.currentProfileID ?: @"?",
        @"generation": @(_bridgeGeneration),
        @"pageID": @(pid),
    };
    return @(((unsigned long long)_bridgeGeneration << 32) |
             (unsigned long long)pid);
}
- (void)replyStarDockID:(NSNumber *)sdID ok:(BOOL)ok {
    [self replyStarDockID:sdID result:ok ? @YES : @NO];
}
- (void)replyStarDockID:(NSNumber *)sdID result:(id)result {
    if (![sdID isKindOfClass:NSNumber.class]) return;
    unsigned long long raw = sdID.unsignedLongLongValue;
    if (raw == 0 || sdID.doubleValue != (double)raw) return;
    NSUInteger generation = (NSUInteger)(raw >> 32);
    long long pageID = (long long)(raw & 0xffffffffULL);
    if (pageID <= 0 || pageID > 0x7fffffff) return;
    // Replies (picker file data, secure-store values, clipboard)
    // only ever evaluate into the same profile document that asked:
    // a navigation to a remote page or another profile drops them,
    // even if that page defines its own window.__sdDone. An
    // unregistered ID has no context and is dropped, never
    // delivered unbound into the current page.
    NSString *key = [NSString stringWithFormat:@"%lu:%lld",
        (unsigned long)generation, pageID];
    NSDictionary *context = _sdReplyContexts[key];
    [_sdReplyContexts removeObjectForKey:key];
    if (!context ||
        ![context[@"profileID"] isEqualToString:self.currentProfileID] ||
        [context[@"generation"] unsignedIntegerValue] !=
            _bridgeGeneration ||
        generation != _bridgeGeneration)
        return;
    if (![self isLocalProfileURL:self.webView.URL]) return;
    NSData *json = [NSJSONSerialization
        dataWithJSONObject:@[result ?: [NSNull null]]
                   options:0 error:nil];
    NSString *jsonString = json
        ? [[NSString alloc] initWithData:json
                                encoding:NSUTF8StringEncoding]
        : @"[false]";
    NSString *js = [NSString stringWithFormat:
        @"if(window.__sdDone)window.__sdDone(%lld,%@[0]);",
        pageID, jsonString];
    [self.webView evaluateJavaScript:js completionHandler:nil];
}
- (void)pushStarDockPermissions {
    if (![self isLocalProfileURL:self.webView.URL]) return;
    NSData *json = [NSJSONSerialization
        dataWithJSONObject:
            HSProfileEffectivePermissions(self.currentProfile)
                   options:0 error:nil];
    if (!json) return;
    NSString *jsonString = [[NSString alloc] initWithData:json
        encoding:NSUTF8StringEncoding];
    NSString *js = [NSString stringWithFormat:
        @"if(window.StarDock&&window.StarDock._setPermissions)"
        @"window.StarDock._setPermissions(%@);", jsonString];
    [self.webView evaluateJavaScript:js completionHandler:nil];
}
- (void)resetStarDockPageState {
    [_sdOnceGrants removeAllObjects]; // once tokens die with the page
    _sdKeepAwake = NO;
    _sdVibrateGeneration++; // drop any scheduled vibrate pulses
    [self applyIdleTimerState];
}
- (void)appDidEnterBackground {
    [self resetStarDockPageState]; // v3.12: keepAwake never survives bg
    // DevPush listens in the foreground only: stop broadcasting and
    // cancel any pending confirm/transfer cleanly.
    [HSDevPushManager.sharedManager stopForBackground];
    // Clean backgrounding: a later system kill is normal, not a crash.
    [NSUserDefaults.standardUserDefaults setBool:NO
                                          forKey:@"shell.sessionRunning"];
    [NSUserDefaults.standardUserDefaults synchronize];
    // Buy a little background time so the async JS flush can finish.
    __block UIBackgroundTaskIdentifier bgTask =
        [UIApplication.sharedApplication beginBackgroundTaskWithExpirationHandler:^{
            if (bgTask != UIBackgroundTaskInvalid) {
                [UIApplication.sharedApplication endBackgroundTask:bgTask];
                bgTask = UIBackgroundTaskInvalid;
            }
        }];
    [self flushPageDataWithReason:NSLocalizedString(@"切到后台", nil)
              blurActiveElement:NO completion:^{
        HSLog(NSLocalizedString(@"应用进后台：已保存当前配置、页面与表单快照", nil));
        if (bgTask != UIBackgroundTaskInvalid) {
            [UIApplication.sharedApplication endBackgroundTask:bgTask];
            bgTask = UIBackgroundTaskInvalid;
        }
    }];
}
- (void)appWillTerminate {
    // Best effort only: iOS often kills suspended apps without this
    // notification, which is why every exit/switch/background flushes.
    [self saveInteractionState];
    [self saveProfilesNow];
    [HSLANManager.sharedManager disconnect]; // v3.6: say bye, clean up
    [HSDevPushManager.sharedManager stopForBackground];
    [NSUserDefaults.standardUserDefaults setBool:NO
                                          forKey:@"shell.sessionRunning"];
    [NSUserDefaults.standardUserDefaults synchronize];
    HSLog(NSLocalizedString(@"应用即将终止：已保存当前配置与页面", nil));
}
/**
 * Clipboard one-tap import hint. Privacy rule: deciding to hint
 * never reads clipboard content — only changeCount (copied while
 * we were away), hasStrings, and the system pattern detector for
 * a probable web URL. Content is read only after the user taps
 * 一键导入, inside the existing clipboard import flow with its
 * overwrite + permission confirmations. Each changeCount prompts
 * at most once (忽略 sticks).
 */
- (void)maybeShowClipboardHint {
    if (!self.guideShowing || self.importInProgress
        || self.presentedViewController || !self.view.window) {
        return;
    }
    UIPasteboard *pasteboard = UIPasteboard.generalPasteboard;
    NSInteger changeCount = pasteboard.changeCount;
    NSInteger prompted = [NSUserDefaults.standardUserDefaults
        integerForKey:kHSClipPromptedChangeCount];
    if (changeCount == prompted || !pasteboard.hasStrings) return;
    BOOL copiedWhileAway = self.clipChangeCountAtResign >= 0
        && changeCount != self.clipChangeCountAtResign;
    __weak typeof(self) weakSelf = self;
    void (^present)(BOOL isLink) = ^(BOOL isLink) {
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2 || !self2.guideShowing
            || self2.presentedViewController
            || self2.importInProgress) {
            return;
        }
        [NSUserDefaults.standardUserDefaults
            setInteger:changeCount
                forKey:kHSClipPromptedChangeCount];
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:isLink
                ? NSLocalizedString(@"剪贴板里好像有一个链接", nil)
                : NSLocalizedString(@"剪贴板有新内容", nil)
            message:isLink
                ? NSLocalizedString(@"如果它是 .zip / .stardock / .html 的导入链接，可以一键导入到当前配置。导入前仍会确认，不会静默覆盖。", nil)
                : NSLocalizedString(@"你刚复制的内容如果是 HTML 代码或导入链接，可以一键导入到当前配置。点「一键导入」后星坞才会读取剪贴板，导入前仍会确认，不会静默覆盖。", nil)
            preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"忽略", nil)
                      style:UIAlertActionStyleCancel handler:nil]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"一键导入", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
            HSLog(NSLocalizedString(@"剪贴板提示一键导入", nil));
            [self2 presentImportSheetWithInitialAction:
                @"importClipboard"];
        }]];
        [self2 presentViewController:alert animated:YES
                          completion:nil];
    };
    if (copiedWhileAway) {
        // Strong intent signal: copied elsewhere, returned Home.
        present(NO);
        return;
    }
    // Cold start / copied inside StarDock: only hint for a
    // probable import link, detected without reading content.
    [pasteboard detectPatternsForPatterns:
        [NSSet setWithObject:
            UIPasteboardDetectionPatternProbableWebURL]
        completionHandler:^(
            NSSet<UIPasteboardDetectionPattern> *detected,
            NSError *error) {
            if (detected.count) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    present(YES);
                });
            }
        }];
}
- (void)appDidBecomeActive {
    [NSUserDefaults.standardUserDefaults setBool:YES
                                          forKey:@"shell.sessionRunning"];
    // App Intents (Xcode/Swift builds) park the target profile
    // here; consume once. Absent in the ObjC build, no-op.
    {
        NSUserDefaults *defaults =
            NSUserDefaults.standardUserDefaults;
        NSString *intentProfile =
            [defaults stringForKey:@"shell.intentOpenProfile"];
        if (intentProfile.length) {
            [defaults removeObjectForKey:@"shell.intentOpenProfile"];
            [self handleShortcutUserInfo:
                @{@"profileId": intentProfile, @"url": @""}];
        }
    }
    // Foreground restore: re-broadcast DevPush (Wi-Fi/address may
    // have changed while backgrounded) before anything can early-out.
    [HSDevPushManager.sharedManager refreshBroadcast];
    [self dockWakeBright];
    [self maybeShowClipboardHint];
    if (self.importInProgress) return;
    // Snapshot profile state on the main thread; the utility queue
    // must not read profiles/currentProfileID while main mutates it.
    NSString *defaultID = self.profiles.firstObject[@"id"];
    NSString *currentID = self.currentProfileID;
    NSString *knownSignature = _v1SyncSignature;
    NSString *currentWWW = [self wwwDirectoryForProfileID:currentID];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        NSString *newSignature = nil;
        BOOL v1Changed = [self syncV1DocumentsIfNeededForDefaultID:defaultID
                                                         currentID:currentID
                                                    knownSignature:knownSignature
                                                     signatureOut:&newSignature];
        NSString *sig = DirectorySignature(currentWWW);
        dispatch_async(dispatch_get_main_queue(), ^{
            if (newSignature) {
                _v1SyncSignature = newSignature;
                [self saveProfiles];
            }
            if (v1Changed) {
                // Cold start must stay on Home (v3.4 async sync):
                // refresh the guide so resume/suspended cards appear
                // instead of jumping straight into the site.
                if (self.guideShowing) [self loadGuideHomePage];
                else [self loadCurrentProfilePage];
                [self showToast:NSLocalizedString(@"已同步「文件」App 里更新的站点", nil) success:YES];
                _wwwSignature = sig;
                return;
            }
            if (sig && _wwwSignature && ![sig isEqualToString:_wwwSignature] &&
                !self.guideShowing &&
                [self.webView.URL.scheme isEqualToString:@"app"]) {
                [self loadCurrentProfilePage];
                [self showToast:NSLocalizedString(@"站点文件已在外部更新，已重新加载", nil) success:YES];
            }
            if (sig) _wwwSignature = sig;
        });
    });
}
- (void)didReceiveMemoryWarning {
    [super didReceiveMemoryWarning];
    [NSURLCache.sharedURLCache removeAllCachedResponses];
    [HSSymbolCache() removeAllObjects];
    [_suspendedThumbCache removeAllObjects];
    // Shed everything non-essential a page could have piled up:
    // queued toasts beyond the first, finished download
    // bookkeeping. Queued modals go through the cancel-aware shed:
    // entries waiting on a completion (JS dialogs, permissions,
    // DevPush decisions, auth challenges) are completed with
    // cancel semantics, never silently dropped (round-2 R2-P1-2:
    // dropping them hung the page / stalled DevPush for 60s).
    while (_toastQueue.count > 1)
        [_toastQueue removeLastObject];
    [self shedModalQueueForMemoryWarning];
    HSLog(NSLocalizedString(@"内存警告：已清 URL 缓存", nil));
}
- (void)keyboardWillChangeFrame:(NSNotification *)note {
    CGRect frame = [note.userInfo[UIKeyboardFrameEndUserInfoKey] CGRectValue];
    CGRect inView = [self.view convertRect:frame fromView:nil];
    _keyboardHeight = MAX(0, self.view.bounds.size.height - inView.origin.y);
    [self setNeedsStatusBarAppearanceUpdate];
    [self layoutDockAnimated:YES];
    [self layoutToast];
}
- (void)keyboardWillHide:(NSNotification *)note {
    _keyboardHeight = 0;
    [self setNeedsStatusBarAppearanceUpdate];
    [self layoutDockAnimated:YES];
    [self layoutToast];
}
- (void)windowDidBecomeVisible:(NSNotification *)note {
    UIWindow *window = note.object;
    if (window == self.view.window) return;
    NSString *cls = NSStringFromClass(window.class);
    if ([cls containsString:@"AVFullScreen"] || [cls containsString:@"Video"]) {
        [self setVideoFullscreen:YES];
    }
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    [self layoutWebView];
    [self layoutDockAnimated:NO];
    [self layoutChrome];
}
- (void)viewSafeAreaInsetsDidChange {
    [super viewSafeAreaInsetsDidChange];
    // Rotation / island / home-indicator changes land here; relayout
    // everything that keys off the safe area in one pass.
    [self layoutWebView];
    [self layoutDockAnimated:NO];
    [self layoutChrome];
}
- (void)viewWillTransitionToSize:(CGSize)size
       withTransitionCoordinator:(id<UIViewControllerTransitionCoordinator>)coordinator {
    [super viewWillTransitionToSize:size withTransitionCoordinator:coordinator];
    [coordinator animateAlongsideTransition:^(id<UIViewControllerTransitionCoordinatorContext> ctx) {
        [self layoutWebView];
        [self layoutDockAnimated:NO];
        [self layoutChrome];
    } completion:nil];
}
// The web frame for the current mode + fine-tune insets. Safe mode
// starts from the safe area; both full modes start from the whole
// screen. Extra insets then shrink it; on regular-width (iPad /
// large) size classes the width is capped and centred so content
// does not stretch edge to edge unless the user set width to max.
- (CGRect)webContentRect {
    NSDictionary *cfg = [self effectiveScreenSettings];
    ScreenMode mode = (ScreenMode)[cfg[@"mode"] integerValue];
    CGRect rect = mode == ScreenModeSafe
        ? self.view.safeAreaLayoutGuide.layoutFrame : self.view.bounds;
    if (CGRectIsEmpty(rect)) rect = self.view.bounds;
    CGFloat top = [cfg[@"insetTop"] doubleValue];
    CGFloat bottom = [cfg[@"insetBottom"] doubleValue];
    CGFloat left = [cfg[@"insetLeft"] doubleValue];
    CGFloat right = [cfg[@"insetRight"] doubleValue];
    // Spec §3.5: content floor 240x320; negative insets (advanced
    // intrusion) expand the rect back into the safe area.
    CGFloat maxInsetH = MAX(0, rect.size.height - 320);
    CGFloat maxInsetW = MAX(0, rect.size.width - 240);
    if (top + bottom > maxInsetH) {
        CGFloat excess = top + bottom - maxInsetH;
        bottom = MAX(-32, bottom - excess);
        top = MIN(top, maxInsetH - bottom);
    }
    if (left + right > maxInsetW) {
        CGFloat excess = left + right - maxInsetW;
        right = MAX(-24, right - excess);
        left = MIN(left, maxInsetW - right);
    }
    rect = UIEdgeInsetsInsetRect(rect, UIEdgeInsetsMake(top, left, bottom, right));
    rect = CGRectIntersection(rect, self.view.bounds);
    // Spec §7 breakpoints by width: <600 compact (no cap),
    // 600-839 cap 720 centred, >=840 cap at user maxWidth.
    CGFloat maxWidth = [cfg[@"maxWidth"] doubleValue];
    CGFloat viewW = self.view.bounds.size.width;
    CGFloat cap = viewW < 600 ? 0 : (viewW < 840 ? MIN(maxWidth, 720) : maxWidth);
    if (cap > 0 && cap < 1600 && rect.size.width > cap) {
        rect.origin.x += (rect.size.width - cap) / 2;
        rect.size.width = cap;
    }
    return CGRectIntegral(rect);
}
- (void)layoutWebView {
    if (!self.webView) return;
    self.webView.frame = [self webContentRect];
    [self pushScreenInfoToPage];
}
// Tell the page the current mode and how much of each edge sits
// under the island/notch/home indicator (safe overlap, px), plus
// the frame's distance from each screen edge. Pages can use the
// --stardock-* CSS variables, window.__stardockScreen, or listen
// for the 'stardock:screen' CustomEvent. env(safe-area-inset-*)
// keeps working natively via viewport-fit=cover.
- (void)pushScreenInfoToPage {
    // Screen geometry only: profile pages and the bundled guide
    // (same app:// host) may receive it; remote pages may not.
    NSURL *current = self.webView.URL;
    if (!self.webView ||
        ![current.scheme.lowercaseString isEqualToString:@"app"] ||
        ![current.host.lowercaseString isEqualToString:
            [self hostForProfileID:self.currentProfileID]]) return;
    NSDictionary *cfg = [self effectiveScreenSettings];
    ScreenMode mode = (ScreenMode)[cfg[@"mode"] integerValue];
    NSString *modeName = mode == ScreenModeImmersive ? @"immersive"
                       : mode == ScreenModeFullStatus ? @"fullscreen-status" : @"safe";
    CGRect frame = self.webView.frame;
    CGRect bounds = self.view.bounds;
    UIEdgeInsets safe = self.view.safeAreaInsets;
    CGFloat overlapTop = MAX(0, safe.top - frame.origin.y);
    CGFloat overlapBottom = MAX(0, safe.bottom - (bounds.size.height - CGRectGetMaxY(frame)));
    CGFloat overlapLeft = MAX(0, safe.left - frame.origin.x);
    CGFloat overlapRight = MAX(0, safe.right - (bounds.size.width - CGRectGetMaxX(frame)));
    NSString *sig = [NSString stringWithFormat:@"%@|%.0f|%.0f|%.0f|%.0f|%.0f|%.0f|%.0f|%.0f",
        modeName, overlapTop, overlapBottom, overlapLeft, overlapRight,
        frame.origin.y, bounds.size.height - CGRectGetMaxY(frame),
        frame.origin.x, bounds.size.width - CGRectGetMaxX(frame)];
    if ([sig isEqualToString:_lastScreenSignature]) return;
    _lastScreenSignature = sig;
    NSString *js = [NSString stringWithFormat:
        @"(function(){try{var s={mode:'%@',safeTop:%.1f,safeBottom:%.1f,"
        @"safeLeft:%.1f,safeRight:%.1f,frameTop:%.1f,frameBottom:%.1f,"
        @"frameLeft:%.1f,frameRight:%.1f};window.__stardockScreen=s;"
        @"var r=document.documentElement;if(r){r.dataset.stardockMode=s.mode;"
        @"var st=r.style;st.setProperty('--stardock-mode',s.mode);"
        @"st.setProperty('--stardock-safe-top',s.safeTop+'px');"
        @"st.setProperty('--stardock-safe-bottom',s.safeBottom+'px');"
        @"st.setProperty('--stardock-safe-left',s.safeLeft+'px');"
        @"st.setProperty('--stardock-safe-right',s.safeRight+'px');"
        @"st.setProperty('--stardock-frame-top',s.frameTop+'px');"
        @"st.setProperty('--stardock-frame-bottom',s.frameBottom+'px');"
        @"st.setProperty('--stardock-frame-left',s.frameLeft+'px');"
        @"st.setProperty('--stardock-frame-right',s.frameRight+'px');"
        @"st.setProperty('--shell-safe-top',s.safeTop+'px');"
        @"st.setProperty('--shell-safe-bottom',s.safeBottom+'px');"
        @"st.setProperty('--shell-safe-left',s.safeLeft+'px');"
        @"st.setProperty('--shell-safe-right',s.safeRight+'px');}"
        @"window.dispatchEvent(new CustomEvent('stardock:screen',{detail:s}));"
        @"}catch(e){}})()",
        modeName, overlapTop, overlapBottom, overlapLeft, overlapRight,
        frame.origin.y, bounds.size.height - CGRectGetMaxY(frame),
        frame.origin.x, bounds.size.width - CGRectGetMaxX(frame)];
    [self.webView evaluateJavaScript:js completionHandler:nil];
}

#pragma mark WebView construction

- (NSString *)injectedScript {
    // Bridge polyfills + fullscreen/video/theme reporting + geolocation
    // gating. Defensive: every block is try/caught so a hostile or odd
    // page cannot break injection for the rest.
    // Origin gate inside the injected script itself: remote pages
    // (and other profiles' origins) never even see the bridge
    // polyfills / window.StarDock, so their standard web APIs
    // (clipboard, share, geolocation) stay the browser's own.
    // Native re-checks identity on every message regardless.
    NSString *script = @"(function(){"
    "if(location.protocol!=='app:'||"
    "location.hostname!=='__SD_HOST__')return;"
    "if(window.__shellInjected)return;window.__shellInjected=true;"
    "function post(m){try{window.webkit.messageHandlers.shellBridge.postMessage(m);}catch(e){}}"
    // viewport: ensure viewport-fit=cover so env(safe-area-inset-*)
    // reports the real island/notch/home-indicator insets (v3.5:
    // also patch a page's own viewport meta that lacks it).
    "try{var vm=document.querySelector('meta[name=\"viewport\"]');"
    "if(!vm){vm=document.createElement('meta');vm.name='viewport';"
    "vm.content='width=device-width, initial-scale=1, viewport-fit=cover';"
    "(document.head||document.documentElement).appendChild(vm);}"
    "else if(!/viewport-fit/.test(vm.content||'')){"
    "vm.content=(vm.content?vm.content+', ':'')+'viewport-fit=cover';}}catch(e){}"
    // safe-area CSS variables for pages that want them; native code
    // then overwrites --shell-safe-*/--stardock-* with exact px for
    // the current display mode (pushScreenInfoToPage).
    "try{var st=document.createElement('style');st.textContent="
    "':root{--shell-safe-top:env(safe-area-inset-top);--shell-safe-bottom:env(safe-area-inset-bottom);"
    "--shell-safe-left:env(safe-area-inset-left);--shell-safe-right:env(safe-area-inset-right);"
    "--stardock-safe-top:env(safe-area-inset-top);--stardock-safe-bottom:env(safe-area-inset-bottom);"
    "--stardock-safe-left:env(safe-area-inset-left);--stardock-safe-right:env(safe-area-inset-right);}';"
    "(document.head||document.documentElement).appendChild(st);}catch(e){}"
    // navigator.share polyfill
    "try{if(!navigator.share){navigator.share=function(d){d=d||{};"
    "post({action:'share',title:d.title||document.title,text:d.text||'',"
    "url:d.url||location.href});return Promise.resolve();};}}catch(e){}"
    "try{if(!navigator.canShare){navigator.canShare=function(d){"
    "return !!(d&&(d.title||d.text||d.url||d.files));};}}catch(e){}"
    // Notification/vibrate/SW guards: silent degradation, no crash
    "try{if(!('Notification' in window)){window.Notification={"
    "permission:'denied',requestPermission:function(){"
    "return Promise.resolve('denied');}};}}catch(e){}"
    "try{if(!navigator.vibrate){navigator.vibrate=function(p){"
    "post({action:'sdVibrate',pattern:p});return true;};}}catch(e){}"
    "try{if('serviceWorker' in navigator){"
    "var __sdReg=navigator.serviceWorker.register.bind(navigator.serviceWorker);"
    "navigator.serviceWorker.register=function(){"
    "return __sdReg.apply(null,arguments).catch(function(){return{"
    "scope:location.href,update:function(){return Promise.resolve();},"
    "unregister:function(){return Promise.resolve(true);},"
    "addEventListener:function(){},removeEventListener:function(){}};});};}}catch(e){}"
    // window.open/_blank: external http(s) via native, local in-page
    "try{window.open=function(u){try{var url=u?new URL(u,location.href):null;"
    "if(url&&/^https?:$/.test(url.protocol)){post({action:'sdOpenExternal',url:url.href});return null;}"
    "if(url){location.href=url.href;return window;}}catch(e){}return null;};}catch(e){}"
    // clipboard polyfill (custom scheme may not be a secure context)
    "try{if(true){/* bridge clipboard always */"
    // v3.4: writeText/readText wait for the native receipt (by id,
    // so concurrent calls do not clobber each other); a failed or
    // unanswered write now rejects instead of silently resolving.
    "window.__shellClipPending={};window.__shellClipSeq=0;"
    "window.__shellClipDone=function(id,ok,value){"
    "var p=window.__shellClipPending[id];if(!p)return;"
    "delete window.__shellClipPending[id];"
    "if(ok)p.res(value);else p.rej(new Error(value||'clipboard denied'));};"
    "function clipCall(action,extra,timeout){return new Promise(function(res,rej){"
    "var id=++window.__shellClipSeq;"
    "window.__shellClipPending[id]={res:res,rej:rej};"
    "var m={action:action,id:id};for(var k in extra)m[k]=extra[k];post(m);"
    "setTimeout(function(){window.__shellClipDone(id,false,'clipboard timeout');},timeout);});}"
    "var clip={writeText:function(t){"
    "return clipCall('clipboardWrite',{text:String(t)},5000).then(function(){return undefined;});},"
    "readText:function(){return clipCall('clipboardRead',{},15000);}};"
    "try{Object.defineProperty(navigator,'clipboard',{value:clip,configurable:true});}"
    "catch(e){navigator.clipboard=clip;}}}catch(e){}"
    // window.print bridge
    "try{window.print=function(){post({action:'print'});};}catch(e){}"
    // fullscreen + video state
    "try{document.addEventListener('fullscreenchange',function(){"
    "post({action:'fullscreen',on:!!document.fullscreenElement});},true);"
    "document.addEventListener('webkitfullscreenchange',function(){"
    "post({action:'fullscreen',on:!!document.webkitFullscreenElement});},true);"
    "document.addEventListener('webkitbeginfullscreen',function(){"
    "post({action:'fullscreen',on:true});},true);"
    "document.addEventListener('webkitendfullscreen',function(){"
    "post({action:'fullscreen',on:false});},true);"
    "document.addEventListener('play',function(e){"
    "if(e.target&&e.target.tagName==='VIDEO')post({action:'video',playing:true});},true);"
    "document.addEventListener('pause',function(e){"
    "if(e.target&&e.target.tagName==='VIDEO')post({action:'video',playing:false});},true);"
    "}catch(e){}"
    // theme-color / background reporting for status bar + shell backdrop
    "function theme(){try{var meta=document.querySelector('meta[name=\"theme-color\"]');"
    "var bg='';try{bg=getComputedStyle(document.body).backgroundColor;}catch(e){}"
    "post({action:'theme',color:meta?meta.content:'',bg:bg,title:document.title});}catch(e){}}"
    "try{if(document.readyState==='complete')theme();"
    "else window.addEventListener('load',function(){theme();setTimeout(theme,800);});}catch(e){}"
    // geolocation gating: ask native first (CLLocationManager), then call through
    "try{if(navigator.geolocation&&navigator.geolocation.getCurrentPosition){"
    "var origGet=navigator.geolocation.getCurrentPosition.bind(navigator.geolocation);"
    "var origWatch=navigator.geolocation.watchPosition.bind(navigator.geolocation);"
    "window.__shellGeoPending=[];"
    "function gate(cb){window.__shellGeoPending.push(cb);post({action:'geoRequest'});"
    "setTimeout(function(){var i=window.__shellGeoPending.indexOf(cb);"
    "if(i>=0){window.__shellGeoPending.splice(i,1);cb();}},12000);}"
    "navigator.geolocation.getCurrentPosition=function(ok,err,opts){"
    "gate(function(){origGet(ok,err,opts);});};"
    // v3.4: return a real placeholder id immediately; map it to the
    // engine id once the permission gate opens, and forward
    // clearWatch (previously watchPosition always returned 0 and
    // clearWatch could never stop the watch).
    "var origClear=navigator.geolocation.clearWatch"
    "?navigator.geolocation.clearWatch.bind(navigator.geolocation):function(){};"
    "window.__shellWatches={};window.__shellWatchSeq=0;"
    "navigator.geolocation.watchPosition=function(ok,err,opts){"
    "var pid=1000000000+(++window.__shellWatchSeq);"
    "var entry={real:null,cancelled:false};"
    "window.__shellWatches[pid]=entry;"
    "gate(function(){var rid=origWatch(ok,err,opts);entry.real=rid;"
    "if(entry.cancelled){try{origClear(rid);}catch(e){}"
    "delete window.__shellWatches[pid];}});"
    "return pid;};"
    "navigator.geolocation.clearWatch=function(id){"
    "var entry=window.__shellWatches[id];"
    "if(!entry){try{origClear(id);}catch(e){}return;}"
    "entry.cancelled=true;"
    "if(entry.real!=null){try{origClear(entry.real);}catch(e){}"
    "delete window.__shellWatches[id];}};"
    "}}catch(e){}"
    // blob/data download links -> native save
    "try{document.addEventListener('click',function(e){"
    "var a=e.target&&e.target.closest?e.target.closest('a[download]'):null;"
    "if(!a||!a.href)return;"
    "if(a.href.indexOf('blob:')===0||a.href.indexOf('data:')===0){"
    "e.preventDefault();"
    "fetch(a.href).then(function(r){return r.blob();}).then(function(b){"
    "if(b.size>50*1024*1024){post({action:'downloadTooBig'});return;}"
    "var reader=new FileReader();"
    "reader.onload=function(){var s=String(reader.result);"
    "post({action:'downloadBlob',name:a.download||'download',"
    "mime:b.type||'application/octet-stream',"
    "data:s.substring(s.indexOf(',')+1)});};"
    "reader.readAsDataURL(b);}).catch(function(){});"
    "}},true);}catch(e){}"
    // LAN bridge: window.StarDockLAN (protocol section 6 shape).
    // state() -> {connected, role:'host'|'peer'|'none', room,
    // selfId, peerCount, reconnecting, ...legacy fields};
    // peers() -> [{id,name,host,away?}]; onMessage(cb) receives
    // application messages only {data,from,fromName?,to?} and
    // returns an unsubscribe function. send/broadcast return a
    // boolean synchronously: oversize, unserializable or
    // not-connected sends return false and dispatch a
    // stardock-lan {kind:'error',code} event instead of vanishing.
    // All stardock-lan events carry detail.kind:
    // 'message' | 'peers' | 'state' | 'error' | 'sync' (sync =
    // new member joined; host page should push a snapshot to
    // detail.peerJoined.id) | 'need_snapshot' (resume gap
    // beyond the host replay log). LAN v2: message detail and
    // onMessage payloads carry the host seq when present, and
    // state() carries encrypted/encAuth ('qr' verified /
    // 'code' unverified / 'plain' legacy). Oversize packets up
    // to 8MB ride the chunk cap when negotiated; native still
    // errors per-peer when the other side lacks it. Legacy:
    // message detail still has data/from/fromName/to, and
    // 'stardock-lan-state' still fires.
    "try{var lanCbs=[];"
    "var lanState={connected:false,role:'none',room:'',selfId:'',"
    "peerCount:0,reconnecting:false,state:'idle',isHost:false,peers:[],"
    "encrypted:false,encAuth:null,encOnly:false,caps:[]};"
    "var lanQueued=0;"
    "function lanEmit(d){try{window.dispatchEvent("
    "new CustomEvent('stardock-lan',{detail:d}));}catch(e){}}"
    "function lanError(code,msg){lanEmit({kind:'error',code:code,"
    "error:code,message:msg||code});}"
    "function lanSend(data,to){"
    "if(data===undefined||typeof data==='function'||"
    "typeof data==='symbol'){"
    "lanError('invalid_data','data is not JSON-serializable');return false;}"
    "if(to!=null&&typeof to!=='string'){"
    "lanError('invalid_data','to must be a peer id string');return false;}"
    "var packet={t:'msg',data:data};if(to)packet.to=to;"
    "var text;try{text=JSON.stringify(packet);}catch(e){"
    "lanError('invalid_data','data is not JSON-serializable');return false;}"
    "if(text===undefined){"
    "lanError('invalid_data','data is not JSON-serializable');return false;}"
    "var bytes=window.TextEncoder?"
    "new TextEncoder().encode(text).length:text.length;"
    "if(bytes>8*1024*1024){"
    "lanError('message_too_large','message exceeds the 8MB chunked cap');"
    "return false;}"
    "if(lanState.reconnecting){"
    "if(lanQueued>=100){lanError('queue_full',"
    "'reconnect send queue is full');return false;}"
    "lanQueued++;}"
    "else if(!lanState.connected){"
    "lanError('not_connected','not in a LAN room');return false;}"
    "post({action:'lanSend',data:data,to:to||null});return true;}"
    "window.StarDockLAN={available:true,"
    "send:function(data,to){return lanSend(data,to||null);},"
    "broadcast:function(data){return lanSend(data,null);},"
    "onMessage:function(cb){if(typeof cb==='function')lanCbs.push(cb);"
    "return function(){var i=lanCbs.indexOf(cb);"
    "if(i>=0)lanCbs.splice(i,1);};},"
    "peers:function(){return (lanState.peers||[]).map("
    "function(p){return Object.assign({},p);});},"
    "state:function(){return JSON.parse(JSON.stringify(lanState));},"
    "_recv:function(d){d=d||{};"
    "var msg={data:d.data,from:d.from};"
    "if(d.fromName!=null)msg.fromName=d.fromName;"
    "if(d.to!=null)msg.to=d.to;"
    "if(d.seq!=null)msg.seq=d.seq;"
    "var detail={kind:'message',data:msg.data,from:msg.from};"
    "if(msg.fromName!=null)detail.fromName=msg.fromName;"
    "if(msg.to!=null)detail.to=msg.to;"
    "if(msg.seq!=null)detail.seq=msg.seq;"
    "lanEmit(detail);"
    "lanCbs.slice().forEach(function(cb){try{cb(msg);}catch(e){}});},"
    "_event:function(d){if(d&&d.kind)lanEmit(d);},"
    "_setState:function(s){lanState=s||lanState;"
    "if(!lanState.reconnecting)lanQueued=0;"
    "try{window.dispatchEvent(new CustomEvent("
    "'stardock-lan-state',{detail:lanState}));}catch(e){}"
    "lanEmit({kind:'state',state:lanState,"
    "connected:!!lanState.connected,role:lanState.role||'none',"
    "room:lanState.room||'',selfId:lanState.selfId||'',"
    "peerCount:lanState.peerCount||0,"
    "reconnecting:!!lanState.reconnecting});"
    "lanEmit({kind:'peers',peers:(lanState.peers||[]).slice()});}};"
    "post({action:'lanStateRequest'});}catch(e){}"
    // StarDock API v2: shared layer (www/stardock-api.js, same
    // file on Android/desktop/PWA) + this host adapter. Native
    // actions post {action:'sdCall', sdAction, payload, id} and
    // reply via __sdDone(id, result). shortcut is implemented
    // (dynamic quick action + NSUserActivity donation + guide);
    // widget/NFC report true only when this signed build
    // actually carries the extension/App Group or the NFC
    // entitlement (see HSWidgetAvailable/HSNFCavailable).
    "try{if(!window.StarDock&&window.StarDockAPI){"
    "window.__sdPending={};window.__sdSeq=0;"
    "window.__sdDone=function(id,result){var p=window.__sdPending[id];"
    "if(!p)return;delete window.__sdPending[id];p(result);};"
    "function sdCall(action,payload){return new Promise(function(res){"
    "var id=++window.__sdSeq;window.__sdPending[id]=res;"
    "post({action:'sdCall',sdAction:action,payload:payload||{},id:id});"
    "setTimeout(function(){window.__sdDone(id,false);},300000);});}"
    "window.StarDock=window.StarDockAPI.createStarDock({"
    "platform:'ios',appVersion:'__SD_VERSION__',env:window,"
    "permissions:null,"
    "hostCaps:{haptics:true,vibrate:true,keepAwake:true,share:true,"
    "openExternal:true,notifications:true,secureStore:true,files:true,"
    "photos:true,camera:true,location:true,clipboard:true,shortcut:true,"
    "widget:__SD_WIDGET__,nfc:__SD_NFC__,"
    "bluetooth:true,lan:true,backgroundSync:true,permissionState:true},"
    "call:function(action,payload){"
    "if(action==='keepAwake')return sdCall('keepAwake',payload);"
    "if(action==='share')return sdCall('share',payload);"
    "if(action==='openExternal')return sdCall('openExternal',payload);"
    "return sdCall(action,payload);},"
    "authorize:function(perm){return sdCall('authorize',{perm:perm})"
    ".then(function(r){return !!r;});},"
    "syncHaptics:function(style){post({action:'sdHaptics',"
    "style:String(style||'light')});return true;},"
    "syncVibrate:function(p){var ok=typeof p==='number'&&isFinite(p)||"
    "Array.isArray(p)&&p.every(function(x){return typeof x==='number'"
    "&&isFinite(x);});if(!ok)return false;"
    "post({action:'sdVibrate',pattern:p});return true;},"
    "deviceInfo:function(){var s=window.__stardockScreen||{};"
    "return{model:'__SD_MODEL__',os:'__SD_OS__',"
    "safeArea:{top:s.safeTop||0,bottom:s.safeBottom||0,"
    "left:s.safeLeft||0,right:s.safeRight||0},"
    "locale:navigator.language||'',"
    "dark:!!(window.matchMedia&&"
    "window.matchMedia('(prefers-color-scheme: dark)').matches)};}"
    "});"
    "window.addEventListener('pagehide',function(){"
    "post({action:'sdKeepAwake',on:false});});}}catch(e){}"
    // JS error reporting (throttled native-side)
    "try{window.addEventListener('error',function(e){"
    "post({action:'jsError',message:String(e.message||'').slice(0,300)});});}catch(e){}"
    "})();";
    // Fill device()/version placeholders with sanitized literals
    // (digits/dots/letters only, safe inside the JS string).
    NSCharacterSet *keep = [NSCharacterSet characterSetWithCharactersInString:
        @"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789. "];
    NSString *(^clean)(NSString *) = ^NSString *(NSString *v) {
        return [[v componentsSeparatedByCharactersInSet:
            keep.invertedSet] componentsJoinedByString:@""];
    };
    NSString *version = clean(NSBundle.mainBundle
        .infoDictionary[@"CFBundleShortVersionString"] ?: @"");
    NSString *model = clean(UIDevice.currentDevice.model ?: @"iPhone");
    NSString *os = clean(UIDevice.currentDevice.systemVersion ?: @"");
    script = [script stringByReplacingOccurrencesOfString:@"__SD_HOST__"
        withString:[self hostForProfileID:self.currentProfileID]];
    script = [script stringByReplacingOccurrencesOfString:@"__SD_VERSION__"
                                               withString:version];
    script = [script stringByReplacingOccurrencesOfString:@"__SD_MODEL__"
                                               withString:model];
    script = [script stringByReplacingOccurrencesOfString:@"__SD_OS__"
                                               withString:os];
    script = [script stringByReplacingOccurrencesOfString:@"__SD_WIDGET__"
        withString:HSWidgetAvailable() ? @"true" : @"false"];
    script = [script stringByReplacingOccurrencesOfString:@"__SD_NFC__"
        withString:HSNFCavailable() ? @"true" : @"false"];
    // Shared StarDock API v2 layer (bundled www/stardock-api.js,
    // byte-identical across platforms; tools/sync-stardock-api.py).
    static NSString *apiJs;
    static dispatch_once_t apiOnce;
    dispatch_once(&apiOnce, ^{
        NSString *path = [NSBundle.mainBundle.bundlePath
            stringByAppendingPathComponent:@"www/stardock-api.js"];
        apiJs = [NSString stringWithContentsOfFile:path
            encoding:NSUTF8StringEncoding error:nil] ?: @"";
    });
    return [apiJs stringByAppendingString:script];
}
- (void)rebuildWebViewAndLoad {
    // Profile switches land here: apply the incoming profile's
    // performance-mode override before building its WebView.
    [self applyPerfOverrideForCurrentProfile];
    _bridgeGeneration++;
    [self resetStarDockPageState]; // v3.12: page exit resets keepAwake
    if (self.webView) {
        [self saveInteractionState];
        @try {
            [self.webView removeObserver:self forKeyPath:@"estimatedProgress"];
            [self.webView removeObserver:self forKeyPath:@"canGoBack"];
            [self.webView removeObserver:self forKeyPath:@"canGoForward"];
            [self.webView removeObserver:self forKeyPath:@"loading"];
            [self.webView.scrollView removeObserver:self forKeyPath:@"contentOffset"];
        } @catch (NSException *e) {}
        [self.webView removeFromSuperview];
        self.webView = nil;
    }
    self.schemeHandler = [[LocalSchemeHandler alloc] init];
    self.schemeHandler.expectedHost = [self hostForProfileID:self.currentProfileID];
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    self.schemeHandler.spaFallback = [defaults boolForKey:kSPAFallback];
    self.schemeHandler.crossOriginIsolation = [defaults boolForKey:kCrossOriginIsolation];

    WKWebViewConfiguration *config = [[WKWebViewConfiguration alloc] init];
    config.processPool = HSSharedProcessPool();
    [config setURLSchemeHandler:self.schemeHandler forURLScheme:@"app"];
    config.suppressesIncrementalRendering = NO; // first paint ASAP
    config.allowsInlineMediaPlayback = YES;
    config.allowsAirPlayForMediaPlayback = YES;
    if ([config respondsToSelector:@selector(setUpgradeKnownHostsToHTTPS:)])
        config.upgradeKnownHostsToHTTPS = YES;
    config.mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone;
    if ([config respondsToSelector:@selector(setAllowsPictureInPictureMediaPlayback:)]) {
        config.allowsPictureInPictureMediaPlayback = YES;
    }
    config.defaultWebpagePreferences.allowsContentJavaScript = YES;
    if ([defaults boolForKey:kDesktopUA]) {
        config.defaultWebpagePreferences.preferredContentMode =
            WKContentModeDesktop;
    }
    config.preferences.javaScriptCanOpenWindowsAutomatically = YES;
    if ([config.preferences respondsToSelector:@selector(setElementFullscreenEnabled:)]) {
        [config.preferences setValue:@YES forKey:@"elementFullscreenEnabled"];
    }
    // Data detectors scan the whole page; scale with the
    // effective performance mode (applies on WebView rebuild,
    // i.e. profile switch / reload-from-home, not mid-page).
    NSInteger detectors = HSPerfCurrentParams().data_detector_level;
    config.dataDetectorTypes = detectors <= 0 ? WKDataDetectorTypeNone
        : (detectors == 1
               ? (WKDataDetectorTypePhoneNumber | WKDataDetectorTypeLink)
               : WKDataDetectorTypeAll);
    if ([config.preferences respondsToSelector:
            @selector(setFraudulentWebsiteWarningEnabled:)])
        config.preferences.fraudulentWebsiteWarningEnabled = YES;
    // Separate storage per profile. Warm the default store first: WebKit
    // can crash on cold-start identifier stores (WebSpace container note).
    (void)WKWebsiteDataStore.defaultDataStore;
    if (NSProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 17) {
        NSUUID *uuid = [[NSUUID alloc] initWithUUIDString:self.currentProfileID];
        if (uuid && [WKWebsiteDataStore respondsToSelector:@selector(dataStoreForIdentifier:)]) {
            // New-profile cold store: never let store creation take
            // the app down; fall back to the default persistent
            // store and log it (data still persists, isolation is
            // degraded for this session only).
            @try {
                WKWebsiteDataStore *store =
                    [WKWebsiteDataStore dataStoreForIdentifier:uuid];
                if (store) config.websiteDataStore = store;
            } @catch (NSException *e) {
                HSLog(NSLocalizedString(@"配置数据存储创建异常，已回退默认存储：%@", nil),
                      e.reason ?: e.name);
            }
        }
    }
    WeakScriptHandler *guideProxy = [[WeakScriptHandler alloc] init];
    guideProxy.target = self;
    [config.userContentController addScriptMessageHandler:guideProxy name:@"shell"];
    WeakScriptHandler *bridgeProxy = [[WeakScriptHandler alloc] init];
    bridgeProxy.target = self;
    [config.userContentController addScriptMessageHandler:bridgeProxy name:@"shellBridge"];
    [config.userContentController addUserScript:[[WKUserScript alloc]
        initWithSource:[self injectedScript]
         injectionTime:WKUserScriptInjectionTimeAtDocumentEnd
      forMainFrameOnly:NO]];

    self.webView = [[WKWebView alloc] initWithFrame:self.view.bounds
                                      configuration:config];
    self.webView.navigationDelegate = self;
    self.webView.UIDelegate = self;
    // Dock owns edge gestures; WebView back/forward edge swipes would fight it.
    self.webView.allowsBackForwardNavigationGestures = NO;
    self.webView.backgroundColor = HSBgBase();
    self.webView.scrollView.backgroundColor = HSBgBase();
    self.webView.scrollView.contentInsetAdjustmentBehavior =
        UIScrollViewContentInsetAdjustmentNever;
    self.webView.scrollView.keyboardDismissMode =
        UIScrollViewKeyboardDismissModeInteractive;
    if (HSOSAtLeast(16, 0) &&
        [self.webView respondsToSelector:@selector(setFindInteractionEnabled:)]) {
        [self.webView setValue:@YES forKey:@"findInteractionEnabled"];
    }
    if ([defaults boolForKey:kDesktopUA]) {
        self.webView.customUserAgent =
            @"Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
            @"(KHTML, like Gecko) Version/17.4 Safari/605.1.15";
    }
    CGFloat zoom = [defaults doubleForKey:kPageZoom];
    if (zoom > 0) self.webView.pageZoom = zoom;
    [self.view insertSubview:self.webView atIndex:0];
    [self layoutWebView];
    [self bringChromeToFront];

    [self.webView addObserver:self forKeyPath:@"estimatedProgress"
                      options:NSKeyValueObservingOptionNew context:&HSMainKVOContext];
    [self.webView addObserver:self forKeyPath:@"canGoBack"
                      options:NSKeyValueObservingOptionNew context:&HSMainKVOContext];
    [self.webView addObserver:self forKeyPath:@"canGoForward"
                      options:NSKeyValueObservingOptionNew context:&HSMainKVOContext];
    [self.webView addObserver:self forKeyPath:@"loading"
                      options:NSKeyValueObservingOptionNew context:&HSMainKVOContext];
    [self.webView.scrollView addObserver:self forKeyPath:@"contentOffset"
                                 options:NSKeyValueObservingOptionNew context:&HSMainKVOContext];
    _observedScrollView = self.webView.scrollView;
    // Tap on page collapses expanded dock (does not consume the touch).
    UITapGestureRecognizer *tap = [[UITapGestureRecognizer alloc]
        initWithTarget:self action:@selector(webViewTapped:)];
    tap.cancelsTouchesInView = NO;
    tap.delegate = self;
    [self.webView addGestureRecognizer:tap];
    // Optional two-finger wake.
    UITapGestureRecognizer *twoFinger = [[UITapGestureRecognizer alloc]
        initWithTarget:self action:@selector(twoFingerTapped:)];
    twoFinger.numberOfTouchesRequired = 2;
    twoFinger.cancelsTouchesInView = NO;
    twoFinger.delegate = self;
    twoFinger.enabled = [defaults boolForKey:kDockTwoFinger];
    twoFinger.name = @"shell.twoFingerWake";
    [self.view addGestureRecognizer:twoFinger];

    [self loadCurrentProfilePage];
    [self updateDockButtons];
    [self updateDockBadge];
}
- (NSString *)interactionStatePathForProfileID:(NSString *)pid {
    return [[self profileDirectoryForID:pid]
        stringByAppendingPathComponent:@"interaction-state.data"];
}
- (NSString *)formSnapshotPathForProfileID:(NSString *)pid {
    return [[self profileDirectoryForID:pid]
        stringByAppendingPathComponent:@"form-snapshot.json"];
}
// Drop persisted page state (history/scroll/form snapshot). Only for
// explicit site replacement / restore / site-home reset -- never on
// exit-to-home, profile switch or backgrounding (v3.2 data safety).
- (void)clearSavedPageStateForProfileID:(NSString *)pid {
    NSFileManager *fm = NSFileManager.defaultManager;
    [fm removeItemAtPath:[self interactionStatePathForProfileID:pid] error:nil];
    [fm removeItemAtPath:[self formSnapshotPathForProfileID:pid] error:nil];
}
- (void)saveInteractionState {
    if (!self.webView) return;
    NSMutableDictionary *profile = nil;
    for (NSMutableDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:self.currentProfileID]) profile = p;
    }
    if (!profile) return;
    NSURL *url = self.webView.URL;
    // An app:// URL is only this profile's restore point when its
    // host is this profile's origin. Saving another profile's URL
    // (or a cross-profile error page) here poisoned the next open:
    // history restored straight back into the 403 dead page.
    if (url && ([url.scheme isEqualToString:@"http"] ||
                [url.scheme isEqualToString:@"https"] ||
                ([url.scheme isEqualToString:@"app"] && !self.guideShowing &&
                 url.port == nil &&
                 [url.host.lowercaseString isEqualToString:
                     [self hostForProfileID:self.currentProfileID]]))) {
        profile[@"lastURL"] = url.absoluteString;
        NSData *state = self.webView.interactionState;
        if (state && state.length <= 4 * 1024 * 1024) {
            profile[@"interactionState"] = state;
            // v3.2: persist to disk too (was memory-only, so a kill
            // lost history/scroll). Atomic write, per profile.
            [state writeToFile:[self interactionStatePathForProfileID:
                                    self.currentProfileID]
                    atomically:YES];
        }
    }
    profile[@"lastUsed"] = @(NSDate.date.timeIntervalSince1970);
    [self saveProfiles];
}
// v3.2 data-loss hardening. Before exit-to-home / profile switch /
// backgrounding, make the page persist what it holds:
//   1. dispatch an "htmlshell:save" hook (pages may listen; harmless
//      if they do not) and optionally blur the focused field so
//      change/input save handlers run;
//   2. synchronously write + read back + remove a localStorage marker
//      (proves the storage engine accepted a write; WebKit then owns
//      the actual disk commit timing -- no public fsync exists);
//   3. snapshot form fields (never password/hidden/file) to a native
//      per-profile file for restore on return;
//   4. touch the cookie store (getAllCookies) so pending cookie
//      writes are handed to WebKit's persistent store.
// The website data store is always persistent (per-profile
// dataStoreForIdentifier on iOS 17+, default store below); nothing
// here clears website data. Completion always runs (2s timeout
// guard) so exit/switch can never hang on a stuck page.
- (void)flushPageDataWithReason:(NSString *)reason
            blurActiveElement:(BOOL)blur
                   completion:(void (^)(void))completion {
    [self saveInteractionState];
    [self saveProfilesNow]; // exit/switch/background: synchronous
    // v3.4: resign-active and enter-background fire back-to-back
    // with the same reason; the second JS flush within 2s is pure
    // duplicate work (save hook + form snapshot + cookie enum).
    // Interaction state/profiles above are still saved, and every
    // other reason (exit/switch/back/...) always flushes fully.
    BOOL backgroundReason = [reason isEqualToString:
        NSLocalizedString(@"切到后台", nil)];
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (backgroundReason && _lastBackgroundFlushTime > 0 &&
        now - _lastBackgroundFlushTime < 2.0) {
        if (completion) completion();
        return;
    }
    if (backgroundReason) _lastBackgroundFlushTime = now;
    [NSUserDefaults.standardUserDefaults synchronize];
    if (!self.webView || self.guideShowing) {
        if (completion) completion();
        return;
    }
    if (_flushInProgress) {
        if (completion) [_flushWaiters addObject:[completion copy]];
        return;
    }
    _flushInProgress = YES;
    _flushWaiters = [NSMutableArray array];
    if (completion) [_flushWaiters addObject:[completion copy]];
    __block BOOL finished = NO;
    __weak typeof(self) weakSelf = self;
    void (^finish)(void) = ^{
        dispatch_async(dispatch_get_main_queue(), ^{
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2 || finished) return;
            finished = YES;
            self2->_flushInProgress = NO;
            [self2 saveInteractionState];
            NSArray<void (^)(void)> *waiters = [self2->_flushWaiters copy];
            [self2->_flushWaiters removeAllObjects];
            for (void (^waiter)(void) in waiters) waiter();
        });
    };
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(2.0 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        if (!finished) {
            HSLog(NSLocalizedString(@"数据落盘（%@）：页面未及时响应，已按超时继续（数据存储本身为持久化）", nil),
                  reason ?: @"");
        }
        finish();
    });
    NSString *js = [NSString stringWithFormat:
        @"(function(){var r={ls:0,fields:[],url:location.href};"
        @"try{window.dispatchEvent(new CustomEvent('htmlshell:save'));}catch(e){}"
        @"try{document.dispatchEvent(new CustomEvent('htmlshell:save'));}catch(e){}"
        @"%@"
        @"try{var k='__htmlshell_flush__';var v=String(Date.now());"
        @"localStorage.setItem(k,v);r.ls=(localStorage.getItem(k)===v)?1:0;"
        @"localStorage.removeItem(k);}catch(e){}"
        @"try{var els=document.querySelectorAll('input,textarea,select');var seen={};"
        @"for(var i=0;i<els.length&&r.fields.length<200;i++){var el=els[i];"
        @"var t=(el.type||'').toLowerCase();"
        @"if(t==='password'||t==='hidden'||t==='file'||t==='submit'||"
        @"t==='button'||t==='reset'||t==='image')continue;"
        @"var key=el.name||el.id;if(!key)continue;"
        @"seen[key]=(seen[key]||0)+1;if(seen[key]>1)key=key+'#'+seen[key];"
        @"var val=(t==='checkbox'||t==='radio')?(el.checked?'1':'0')"
        @":String(el.value==null?'':el.value);"
        @"if(val.length>20000)val=val.slice(0,20000);"
        @"r.fields.push({k:key,t:t,v:val});}}catch(e){}"
        @"return JSON.stringify(r);})()",
        blur ? @"try{var ae=document.activeElement;"
               @"if(ae&&ae.blur&&/INPUT|TEXTAREA|SELECT/.test(ae.tagName))ae.blur();}catch(e){}"
             : @""];
    NSString *pid = self.currentProfileID;
    [self.webView evaluateJavaScript:js
                   completionHandler:^(id result, NSError *error) {
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) { finish(); return; }
        NSInteger fieldCount = 0;
        BOOL lsVerified = NO;
        if ([result isKindOfClass:NSString.class]) {
            NSDictionary *parsed = HSParseJSONData(
                [result dataUsingEncoding:NSUTF8StringEncoding]);
            if ([parsed isKindOfClass:NSDictionary.class]) {
                lsVerified = HSBoolValue(parsed[@"ls"], NO);
                NSArray *fields = parsed[@"fields"];
                if ([fields isKindOfClass:NSArray.class]) {
                    fieldCount = (NSInteger)fields.count;
                    NSDictionary *snapshot = @{
                        @"url": HSStringValue(parsed[@"url"], 4096) ?: @"",
                        @"savedAt": @(NSDate.date.timeIntervalSince1970),
                        @"fields": fields.count > 200
                            ? [fields subarrayWithRange:NSMakeRange(0, 200)]
                            : fields,
                    };
                    NSData *data = [NSJSONSerialization
                        dataWithJSONObject:snapshot options:0 error:nil];
                    if (data.length && data.length < 1024 * 1024) {
                        [data writeToFile:[self2 formSnapshotPathForProfileID:pid]
                               atomically:YES];
                    }
                }
            }
        }
        WKHTTPCookieStore *cookieStore =
            self2.webView.configuration.websiteDataStore.httpCookieStore;
        [cookieStore getAllCookies:^(NSArray<NSHTTPCookie *> *cookies) {
            HSLog(NSLocalizedString(@"数据落盘（%@）：localStorage 写入验证 %@，表单快照 %ld 项，cookie %ld 个", nil),
                  reason ?: @"",
                  lsVerified ? NSLocalizedString(@"通过", nil)
                             : NSLocalizedString(@"未通过（页面可能禁用了存储）", nil),
                  (long)fieldCount, (long)cookies.count);
            finish();
        }];
    }];
}
// Restore a form snapshot taken by flushPageData, only onto the exact
// same URL, only into still-empty text fields (never overwrite what
// the site itself restored), never password/hidden/file fields.
- (void)restoreFormSnapshotIfNeeded {
    if (!self.webView || self.guideShowing) return;
    NSData *data = HSLimitedFileData(
        [self formSnapshotPathForProfileID:self.currentProfileID],
        1024 * 1024, NULL);
    if (!data.length) return;
    NSDictionary *snapshot = HSParseJSONData(data);
    if (![snapshot isKindOfClass:NSDictionary.class]) return;
    NSString *snapshotURL = HSStringValue(snapshot[@"url"], 4096);
    if (![snapshotURL isEqualToString:self.webView.URL.absoluteString]) return;
    NSTimeInterval savedAt = HSDoubleValue(snapshot[@"savedAt"], 0);
    if (savedAt > 0 && NSDate.date.timeIntervalSince1970 - savedAt > 7 * 24 * 3600) return;
    NSArray *fields = snapshot[@"fields"];
    if (![fields isKindOfClass:NSArray.class] || fields.count == 0) return;
    NSData *fieldsData = [NSJSONSerialization dataWithJSONObject:fields
                                                         options:0 error:nil];
    NSString *fieldsJSON = [[NSString alloc] initWithData:fieldsData
                                                 encoding:NSUTF8StringEncoding];
    if (!fieldsJSON.length) return;
    NSString *js = [NSString stringWithFormat:
        @"(function(){try{var F=%@;var els=document.querySelectorAll('input,textarea,select');"
        @"var seen={};var byKey={};"
        @"for(var i=0;i<els.length;i++){var el=els[i];var key=el.name||el.id;if(!key)continue;"
        @"seen[key]=(seen[key]||0)+1;if(seen[key]>1)key=key+'#'+seen[key];byKey[key]=el;}"
        @"var n=0;for(var j=0;j<F.length;j++){var f=F[j];var e=byKey[f.k];if(!e)continue;"
        @"var t=(e.type||'').toLowerCase();"
        @"if(t==='password'||t==='hidden'||t==='file')continue;"
        @"if(t==='checkbox'||t==='radio'){if(f.v==='1'&&!e.checked){e.checked=true;n++;}continue;}"
        @"if(String(e.value==null?'':e.value)!=='')continue;"
        @"e.value=f.v;n++;"
        @"try{e.dispatchEvent(new Event('input',{bubbles:true}));"
        @"e.dispatchEvent(new Event('change',{bubbles:true}));}catch(err){}}"
        @"return n;}catch(e){return 0;}})()", fieldsJSON];
    [self.webView evaluateJavaScript:js completionHandler:^(id result, NSError *error) {
        if ([result isKindOfClass:NSNumber.class] && [result integerValue] > 0) {
            HSLog(NSLocalizedString(@"已恢复表单快照 %ld 项", nil),
                  (long)[result integerValue]);
        }
    }];
}
- (void)loadCurrentProfilePage {
    _bridgeGeneration++;
    if (_coldStartHomePending) {
        _coldStartHomePending = NO;
        if ([self profileHasSite:self.currentProfileID]) {
            HSLog(NSLocalizedString(@"冷启动：默认进入主界面，上次页面保留待继续", nil));
            [self loadGuideHomePage];
            return;
        }
    }
    NSString *www = [self wwwDirectoryForProfileID:self.currentProfileID];
    BOOL hasSite = [self profileHasSite:self.currentProfileID];
    self.guideShowing = !hasSite;
    self.schemeHandler.rootDirectory = hasSite
        ? www
        : [NSBundle.mainBundle.bundlePath stringByAppendingPathComponent:@"www"];
    self.schemeHandler.guideToken = hasSite ? nil : self.guideToken;
    self.schemeHandler.guideProfileName = self.currentProfile[@"name"];
    self.schemeHandler.guideHasSite = hasSite;
    self.schemeHandler.guideSuspended = HSBoolValue(self.currentProfile[@"suspended"], NO);
    self.schemeHandler.expectedHost = [self hostForProfileID:self.currentProfileID];
    // v3.4: recursive signature scan off the main thread.
    {
        NSString *pid = self.currentProfileID;
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
            NSString *sig = DirectorySignature(www);
            dispatch_async(dispatch_get_main_queue(), ^{
                if ([pid isEqualToString:self.currentProfileID])
                    _wwwSignature = sig;
            });
        });
    }
    NSDictionary *profile = self.currentProfile;
    NSData *state = profile[@"interactionState"];
    if (![state isKindOfClass:NSData.class] ||
        state.length > 4 * 1024 * 1024) {
        // v3.2: relaunch restore from the persisted copy (size-capped:
        // the file is externally writable).
        state = HSLimitedFileData(
            [self interactionStatePathForProfileID:self.currentProfileID],
            4 * 1024 * 1024, NULL);
    }
    if (hasSite && state && [state isKindOfClass:NSData.class]) {
        @try {
            self.webView.interactionState = state;
        } @catch (NSException *e) {
            // Corrupt persisted state: drop it and fall through to a
            // normal load instead of crashing on every launch.
            HSLog(NSLocalizedString(@"页面恢复状态损坏，已清除并重新加载", nil));
            [NSFileManager.defaultManager removeItemAtPath:
                [self interactionStatePathForProfileID:self.currentProfileID]
                                                    error:nil];
            state = nil;
        }
        if (state && self.webView.URL) {
            NSURL *restored = self.webView.URL;
            // A restore point saved by an older build may point at
            // another profile's origin (the cross-profile 403 dead
            // page). Never restore into it: drop the saved state
            // and fall through to the site index / lastURL below.
            if ([restored.scheme isEqualToString:@"app"] &&
                (restored.port != nil ||
                 ![restored.host.lowercaseString isEqualToString:
                      [self hostForProfileID:self.currentProfileID]])) {
                HSLog(NSLocalizedString(@"页面恢复状态指向其他配置，已清除并重新加载", nil));
                [self clearSavedPageStateForProfileID:
                    self.currentProfileID];
                for (NSMutableDictionary *p in self.profiles) {
                    if ([p[@"id"] isEqualToString:self.currentProfileID]) {
                        [p removeObjectForKey:@"interactionState"];
                        NSString *saved = p[@"lastURL"];
                        NSURL *savedURL = saved.length
                            ? [NSURL URLWithString:saved] : nil;
                        if ([savedURL.scheme isEqualToString:@"app"] &&
                            ![savedURL.host.lowercaseString
                                isEqualToString:[self
                                    hostForProfileID:
                                        self.currentProfileID]])
                            [p removeObjectForKey:@"lastURL"];
                    }
                }
                [self saveProfiles];
            } else {
                [self dockScheduleAfterLoad];
                return;
            }
        }
    }
    NSString *lastURL = profile[@"lastURL"];
    NSURL *restore = (hasSite && lastURL.length) ? [NSURL URLWithString:lastURL] : nil;
    if (restore && ([restore.scheme isEqualToString:@"http"] ||
                    [restore.scheme isEqualToString:@"https"] ||
                    ([restore.scheme isEqualToString:@"app"] &&
                     [restore.host isEqualToString:
                         [self hostForProfileID:self.currentProfileID]]))) {
        [self.webView loadRequest:[NSURLRequest requestWithURL:restore]];
    } else {
        NSString *urlString = [NSString stringWithFormat:@"app://%@/index.html",
                               [self hostForProfileID:self.currentProfileID]];
        [self.webView loadRequest:[NSURLRequest
            requestWithURL:[NSURL URLWithString:urlString]
               cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
           timeoutInterval:30]];
    }
    [self refreshSuspendedPreviews];
    [self dockScheduleAfterLoad];
}
- (void)dockScheduleAfterLoad {
    if (self.guideShowing) {
        // Guide page: handle stays bright so new users see the entry.
        [self setDockState:DockStateBright animated:YES];
        [_dockTimer invalidate];
    } else {
        [self dockWakeBright];
    }
}
// v3.2 exit semantics: leave the site for the App guide/profile home
// page. Not a process kill, clears nothing: page data is flushed
// first, lastURL + interactionState + form snapshot are kept, and
// "open current site" (or Back on the home page) returns to the exact
// page left. Imported site files are untouched.
- (void)loadGuideHomePage {
    _bridgeGeneration++;
    BOOL hasSite = [self profileHasSite:self.currentProfileID];
    self.guideShowing = YES;
    self.schemeHandler.rootDirectory =
        [NSBundle.mainBundle.bundlePath stringByAppendingPathComponent:@"www"];
    self.schemeHandler.guideToken = self.guideToken;
    self.schemeHandler.guideProfileName = self.currentProfile[@"name"];
    self.schemeHandler.guideHasSite = hasSite;
    self.schemeHandler.guideSuspended =
        HSBoolValue(self.currentProfile[@"suspended"], NO);
    self.schemeHandler.expectedHost =
        [self hostForProfileID:self.currentProfileID];
    NSString *urlString = [NSString stringWithFormat:@"app://%@/index.html",
                           [self hostForProfileID:self.currentProfileID]];
    [self.webView loadRequest:[NSURLRequest
        requestWithURL:[NSURL URLWithString:urlString]
           cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
       timeoutInterval:30]];
    [self setDockState:DockStateBright animated:YES];
    [_dockTimer invalidate];
    [self updateDockButtons];
    [self refreshSuspendedPreviews];
}
// Exit choice (v3.3.1): Suspend keeps the exact page state for
// one-tap resume from Home; Direct exit closes the page (restore
// point cleared) after flushing, website data/config untouched.
// Cancel stays on the page. Never a dead key.
- (void)presentExitChoice {
    if (self.guideShowing) {
        [self showToast:NSLocalizedString(@"已在主页，先导入站点即可开始", nil)];
        [self updateDockButtons];
        return;
    }
    if (_exitInProgress) return;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"退出当前页面？", nil)
        message:NSLocalizedString(@"挂起（推荐）：保留当前页面状态，回主界面看预览卡片一键恢复。\n直接退出：关闭当前页面，数据落盘保留，下次从配置重新打开。", nil)
        preferredStyle:UIAlertControllerStyleActionSheet];
    __weak typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"挂起（推荐）", nil)
        style:UIAlertActionStyleDefault handler:^(UIAlertAction *a) {
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2) return;
            NSTimeInterval suspendedAt = NSDate.date.timeIntervalSince1970;
            NSString *title = self2.webView.title;
            if (!title.length) title = self2.webView.URL.host;
            if (!title.length) title = self2.currentProfile[@"name"];
            for (NSMutableDictionary *p in self2.profiles) {
                if ([p[@"id"] isEqualToString:self2.currentProfileID]) {
                    p[@"suspended"] = @YES;
                    p[@"suspendedAt"] = @(suspendedAt);
                    if (title.length) p[@"suspendedTitle"] = title;
                }
            }
            [self2 saveProfiles];
            // Async snapshot for the Home preview card; suspending
            // itself does not wait for it.
            [self2 captureSuspendedSnapshotForProfileID:self2.currentProfileID
                                           suspendedAt:suspendedAt];
            HSFeedbackImpact(UIImpactFeedbackStyleSoft);
            HSLog(NSLocalizedString(@"挂起当前页面并回主界面", nil));
            [self2 exitToHomeWithMessage:
                NSLocalizedString(@"已挂起，主界面可一键恢复继续", nil)];
        }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"直接退出", nil)
        style:UIAlertActionStyleDefault handler:^(UIAlertAction *a) {
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2 || self2->_exitInProgress) return;
            self2->_exitInProgress = YES;
            HSLog(NSLocalizedString(@"直接退出：先落盘再关闭当前页面", nil));
            [self2 flushPageDataWithReason:NSLocalizedString(@"直接退出", nil)
                          blurActiveElement:YES completion:^{
                __strong typeof(weakSelf) self3 = weakSelf;
                if (!self3) return;
                self3->_exitInProgress = NO;
                for (NSMutableDictionary *p in self3.profiles) {
                    if ([p[@"id"] isEqualToString:self3.currentProfileID]) {
                        [p removeObjectForKey:@"interactionState"];
                        [p removeObjectForKey:@"lastURL"];
                    }
                }
                [self3 clearSuspendedStateForProfileID:self3.currentProfileID];
                [self3 clearSavedPageStateForProfileID:self3.currentProfileID];
                [self3 saveProfiles];
                [self3 loadGuideHomePage];
                [self3 showToast:NSLocalizedString(@"已退出，数据已落盘保留", nil) success:YES];
            }];
        }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
        style:UIAlertActionStyleCancel handler:nil]];
    // iPad popover anchors to the dock handle (the trigger).
    alert.popoverPresentationController.sourceView = self.view;
    alert.popoverPresentationController.sourceRect =
        self.dockHandle ? self.dockHandle.frame
        : CGRectMake(CGRectGetMidX(self.view.bounds),
                     CGRectGetMaxY(self.view.bounds) - 1, 1, 1);
    [self presentAlertQueued:alert];
}
- (void)exitToHome {
    [self presentExitChoice];
}
- (void)exitToHomeWithMessage:(NSString *)message {
    if (_exitInProgress) return;
    if (self.guideShowing) {
        [self showToast:NSLocalizedString(@"已在主页，先导入站点即可开始", nil)];
        [self updateDockButtons];
        return;
    }
    _exitInProgress = YES;
    [self resetStarDockPageState]; // v3.12: leaving the page
    HSLog(NSLocalizedString(@"退出到主页：先落盘再离开站点", nil));
    __weak typeof(self) weakSelf = self;
    [self flushPageDataWithReason:NSLocalizedString(@"退出到主页", nil)
              blurActiveElement:YES completion:^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        self2->_exitInProgress = NO;
        // Record last page BEFORE the guide flag flips, so the guide
        // URL can never overwrite lastURL/interactionState.
        [self2 saveInteractionState];
        [self2 loadGuideHomePage];
        [self2 showToast:message success:YES];
    }];
}
- (void)resumeCurrentSite {
    if (![self profileHasSite:self.currentProfileID]) {
        [self showToast:NSLocalizedString(@"还没有站点，先导入即可开始", nil)];
        return;
    }
    HSLog(NSLocalizedString(@"从主页打开当前站点（恢复上次页面）", nil));
    if (HSBoolValue(self.currentProfile[@"suspended"], NO)) {
        [self clearSuspendedStateForProfileID:self.currentProfileID];
        [self saveProfiles];
    }
    self.suspendedBar.hidden = YES;
    [self animateWebTransitionFromRight:NO];
    [self loadCurrentProfilePage];
    [self showToast:NSLocalizedString(@"已回到上次页面", nil) success:YES];
}
#pragma mark Suspended-page previews (v3.4)
// On suspend, the current page is snapshotted asynchronously
// (WKWebView takeSnapshot) and stored as a capped-size JPEG inside
// the profile directory: local only, excluded from backup, never
// exported (profile export packs www/ only) and never uploaded.
// Home shows one liquid-glass card per suspended profile (thumb,
// page title, profile name, suspended time); tap resumes, the
// close button discards that suspended page. Snapshot + suspended
// state are cleaned on resume, close, direct exit, site reset /
// restore / overwrite import, clear-all-data and profile deletion.
- (NSString *)suspendedPreviewPathForProfileID:(NSString *)pid {
    return [[self profileDirectoryForID:pid]
        stringByAppendingPathComponent:@"suspended-preview.jpg"];
}
- (void)clearSuspendedStateForProfileID:(NSString *)pid {
    if (!pid.length) return;
    for (NSMutableDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:pid]) {
            [p removeObjectForKey:@"suspended"];
            [p removeObjectForKey:@"suspendedAt"];
            [p removeObjectForKey:@"suspendedTitle"];
        }
    }
    [NSFileManager.defaultManager
        removeItemAtPath:[self suspendedPreviewPathForProfileID:pid]
                   error:nil];
    [_suspendedThumbCache removeObjectForKey:pid];
    _suspendedSignature = nil;
}
- (void)captureSuspendedSnapshotForProfileID:(NSString *)pid
                                 suspendedAt:(NSTimeInterval)suspendedAt {
    if (!self.webView || self.guideShowing) return;
    // Critical heat: skip the snapshot render entirely; the card
    // falls back to the star placeholder and the page state is
    // unaffected.
    if (HSPerfThermalLevel() >= HSThermalCritical) return;
    HSPerfParams perf = HSPerfCurrentParams();
    WKSnapshotConfiguration *cfg = [[WKSnapshotConfiguration alloc] init];
    cfg.rect = self.webView.bounds;
    // Cap the render width per mode; the card is ~152pt wide, so
    // even saver's 240pt stays sharp enough.
    cfg.snapshotWidth = @(MIN((CGFloat)perf.snapshot_width,
                              MAX(1.0, self.webView.bounds.size.width)));
    cfg.afterScreenUpdates = NO;
    NSString *path = [self suspendedPreviewPathForProfileID:pid];
    __weak typeof(self) weakSelf = self;
    // Async by design: suspending never waits for the snapshot.
    [self.webView takeSnapshotWithConfiguration:cfg
        completionHandler:^(UIImage *image, NSError *error) {
        if (!image) {
            HSLog(NSLocalizedString(@"挂起预览快照失败：%@", nil),
                  error.localizedDescription ?: NSLocalizedString(@"未知错误", nil));
            return;
        }
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
            // Downscale to the mode's snapshot width (top crop),
            // JPEG with a size ceiling; re-encode smaller if needed.
            CGFloat targetW = perf.snapshot_width;
            CGFloat scale = MIN(1.0, targetW / MAX(1.0, image.size.width));
            CGSize size = CGSizeMake(image.size.width * scale,
                                     MIN(targetW * 1.5,
                                         image.size.height * scale));
            UIGraphicsImageRendererFormat *format =
                [[UIGraphicsImageRendererFormat alloc] init];
            format.scale = 1;
            format.opaque = YES;
            UIGraphicsImageRenderer *renderer =
                [[UIGraphicsImageRenderer alloc] initWithSize:size
                                                       format:format];
            UIImage *thumb = [renderer imageWithActions:
                ^(UIGraphicsImageRendererContext *ctx) {
                [image drawInRect:CGRectMake(0, 0,
                    image.size.width * scale, image.size.height * scale)];
            }];
            NSData *jpeg = UIImageJPEGRepresentation(
                thumb, perf.snapshot_jpeg_percent / 100.0);
            if (jpeg.length > 160 * 1024)
                jpeg = UIImageJPEGRepresentation(thumb, 0.52);
            if (!jpeg.length) return;
            dispatch_async(dispatch_get_main_queue(), ^{
                __strong typeof(weakSelf) self2 = weakSelf;
                if (!self2) return;
                // Discard if the page was resumed/closed/re-suspended
                // while the snapshot was in flight.
                NSDictionary *profile = [self2 profileWithID:pid];
                if (!HSBoolValue(profile[@"suspended"], NO) ||
                    fabs(HSDoubleValue(profile[@"suspendedAt"], 0) - suspendedAt) > 0.01)
                    return;
                if ([jpeg writeToFile:path atomically:YES]) {
                    [NSFileManager.defaultManager
                        setAttributes:@{NSFileProtectionKey:
                            NSFileProtectionCompleteUntilFirstUserAuthentication}
                        ofItemAtPath:path error:nil];
                    NSURL *url = [NSURL fileURLWithPath:path];
                    [url setResourceValue:@YES
                                   forKey:NSURLIsExcludedFromBackupKey
                                    error:nil];
                    [self2->_suspendedThumbCache removeObjectForKey:pid];
                    self2->_suspendedSignature = nil;
                    [self2 refreshSuspendedPreviews];
                    HSLog(NSLocalizedString(@"挂起预览已保存（%@）", nil),
                          HSByteString(jpeg.length));
                }
            });
        });
    }];
}
// v3.4.1: the suspended section can collapse to just its header
// row (title + count + expand capsule) so Home stays uncluttered;
// the choice persists in NSUserDefaults and cold start restores it
// (default expanded). Collapsed height is the 44pt header only, so
// it takes no card space; with nothing suspended the whole bar
// stays hidden exactly as before.
- (void)installSuspendedBar {
    self.suspendedBar = [[UIView alloc] init];
    self.suspendedBar.hidden = YES;
    // Restore last expand/collapse state; absent key = first run =
    // expanded (also registered in HSRegisterDefaults).
    NSNumber *savedExpanded = [NSUserDefaults.standardUserDefaults
        objectForKey:kSuspendedExpanded];
    self.suspendedExpanded = savedExpanded ? savedExpanded.boolValue : YES;
    // Whole header row is one button (44pt tall); title + glass
    // capsule are non-interactive subviews inside it.
    self.suspendedHeaderButton =
        [UIButton buttonWithType:UIButtonTypeCustom];
    self.suspendedHeaderButton.accessibilityTraits =
        UIAccessibilityTraitButton;
    [self.suspendedHeaderButton addTarget:self
        action:@selector(suspendedHeaderTapped:)
        forControlEvents:UIControlEventTouchUpInside];
    [self.suspendedHeaderButton addTarget:self
        action:@selector(suspendedHeaderPressDown:)
        forControlEvents:UIControlEventTouchDown];
    [self.suspendedHeaderButton addTarget:self
        action:@selector(suspendedHeaderPressUp:)
        forControlEvents:UIControlEventTouchUpInside |
                         UIControlEventTouchUpOutside |
                         UIControlEventTouchCancel];
    [self.suspendedBar addSubview:self.suspendedHeaderButton];
    self.suspendedTitleLabel = HSLabel(
        NSLocalizedString(@"挂起的页面", nil), 13, UIFontWeightSemibold,
        HSTextPrimary());
    self.suspendedTitleLabel.numberOfLines = 1;
    self.suspendedTitleLabel.userInteractionEnabled = NO;
    self.suspendedTitleLabel.isAccessibilityElement = NO;
    [self.suspendedHeaderButton addSubview:self.suspendedTitleLabel];
    self.suspendedToggleCapsule = [[UIView alloc] init];
    self.suspendedToggleCapsule.userInteractionEnabled = NO;
    self.suspendedToggleCapsule.isAccessibilityElement = NO;
    HSInstallGlassBackground(self.suspendedToggleCapsule, 16,
                             UIBlurEffectStyleSystemThinMaterial);
    // Softer shadow than a full card: this is a small pill.
    self.suspendedToggleCapsule.layer.shadowRadius = 12;
    self.suspendedToggleCapsule.layer.shadowOffset = CGSizeMake(0, 4);
    [self.suspendedHeaderButton addSubview:self.suspendedToggleCapsule];
    self.suspendedToggleLabel = HSLabel(@"", 13, UIFontWeightSemibold,
                                        HSTextPrimary());
    self.suspendedToggleLabel.numberOfLines = 1;
    self.suspendedToggleLabel.userInteractionEnabled = NO;
    self.suspendedToggleLabel.isAccessibilityElement = NO;
    [self.suspendedToggleCapsule addSubview:self.suspendedToggleLabel];
    // One chevron.up, rotated: pointing up = tap to expand (the
    // section grows upward from the bottom edge), rotated to point
    // down when expanded = tap to collapse back down.
    self.suspendedToggleChevron = [[UIImageView alloc] initWithImage:
        HSSymbol(@"chevron.up", 13, HSTextPrimary())];
    self.suspendedToggleChevron.contentMode = UIViewContentModeCenter;
    self.suspendedToggleChevron.userInteractionEnabled = NO;
    self.suspendedToggleChevron.isAccessibilityElement = NO;
    [self.suspendedToggleCapsule addSubview:self.suspendedToggleChevron];
    self.suspendedScroll = [[UIScrollView alloc] init];
    self.suspendedScroll.showsHorizontalScrollIndicator = NO;
    self.suspendedScroll.alwaysBounceHorizontal = YES;
    self.suspendedScroll.hidden = !self.suspendedExpanded;
    [self.suspendedBar addSubview:self.suspendedScroll];
    [self.view addSubview:self.suspendedBar];
    [self updateSuspendedHeaderAnimated:NO];
}
- (void)layoutSuspendedBar {
    if (!self.suspendedBar || self.suspendedBar.hidden) return;
    CGRect safe = [self dockSafeRect];
    CGFloat height = kSuspendedHeaderHeight +
        (self.suspendedExpanded ? kSuspendedCardsHeight : 0);
    CGFloat leftInset = [self dockOnLeft] ? 76 : 16;
    CGFloat rightInset = [self dockOnLeft] ? 16 : 76;
    CGFloat available = MAX(0, self.view.bounds.size.width - leftInset - rightInset);
    CGFloat width = MIN(available, 760); // iPad: don't stretch full width
    CGFloat barX = leftInset + (available - width) / 2;
    self.suspendedBar.frame = CGRectMake(
        barX, safe.origin.y + safe.size.height - height - 8,
        width, height);
    self.suspendedHeaderButton.frame =
        CGRectMake(0, 0, width, kSuspendedHeaderHeight);
    // Capsule hugs its label (展开/收起, Expand/Collapse) + chevron.
    CGFloat labelW = ceil([self.suspendedToggleLabel
        sizeThatFits:CGSizeMake(CGFLOAT_MAX, 20)].width);
    CGFloat capsuleW = MAX(72, labelW + 46);
    CGFloat capsuleH = 32;
    self.suspendedToggleCapsule.frame = CGRectMake(
        width - capsuleW, (kSuspendedHeaderHeight - capsuleH) / 2,
        capsuleW, capsuleH);
    self.suspendedToggleLabel.frame =
        CGRectMake(12, 0, labelW, capsuleH);
    self.suspendedToggleChevron.frame =
        CGRectMake(capsuleW - 28, 0, 16, capsuleH);
    self.suspendedTitleLabel.frame = CGRectMake(
        4, 0, MAX(0, width - capsuleW - 12), kSuspendedHeaderHeight);
    // Collapsed: zero-height scroll (cards clipped away, and hidden
    // once the spring settles) so the bar occupies header height
    // only. Frames only here; hidden/alpha are owned by refresh and
    // the toggle animation so layout passes never snap a spring.
    self.suspendedScroll.frame = CGRectMake(
        0, kSuspendedHeaderHeight, width,
        self.suspendedExpanded ? kSuspendedCardsHeight : 0);
}
// Header text + capsule + chevron + a11y for the current state.
// Title always carries the count, collapsed or expanded.
- (void)updateSuspendedHeaderAnimated:(BOOL)animated {
    self.suspendedTitleLabel.text = [NSString stringWithFormat:
        NSLocalizedString(@"挂起的页面（%lu）", nil),
        (unsigned long)_suspendedCount];
    self.suspendedToggleLabel.text = self.suspendedExpanded
        ? NSLocalizedString(@"收起", nil)
        : NSLocalizedString(@"展开", nil);
    self.suspendedHeaderButton.accessibilityLabel =
        [NSString stringWithFormat:self.suspendedExpanded
            ? NSLocalizedString(@"收起挂起的页面（%lu）", nil)
            : NSLocalizedString(@"展开挂起的页面（%lu）", nil),
            (unsigned long)_suspendedCount];
    self.suspendedToggleChevron.image =
        HSSymbol(@"chevron.up", 13, HSTextPrimary());
    CGAffineTransform chevron = self.suspendedExpanded
        ? CGAffineTransformMakeRotation(M_PI) : CGAffineTransformIdentity;
    if (!animated) {
        if (!_suspendedToggleAnimating)
            self.suspendedToggleChevron.transform = chevron;
        [self layoutSuspendedBar];
    }
    // Animated: the toggle spring sets the chevron transform inside
    // its animation block (rotation must ride the same spring).
}
- (void)suspendedHeaderPressDown:(UIButton *)sender {
    (void)sender;
    HSGlassSetPressed(self.suspendedToggleCapsule, YES);
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.12 animations:^{
            self.suspendedToggleCapsule.transform =
                CGAffineTransformMakeScale(0.94, 0.94);
        }];
    }
}
- (void)suspendedHeaderPressUp:(UIButton *)sender {
    (void)sender;
    HSGlassSetPressed(self.suspendedToggleCapsule, NO);
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.36 delay:0
             usingSpringWithDamping:0.82 initialSpringVelocity:0.6
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            self.suspendedToggleCapsule.transform =
                CGAffineTransformIdentity;
        } completion:nil];
    } else {
        self.suspendedToggleCapsule.transform = CGAffineTransformIdentity;
    }
}
- (void)suspendedHeaderTapped:(UIButton *)sender {
    (void)sender;
    if (!self.suspendedBar || self.suspendedBar.hidden) return;
    HSFeedbackSelection();
    self.suspendedExpanded = !self.suspendedExpanded;
    [NSUserDefaults.standardUserDefaults
        setBool:self.suspendedExpanded forKey:kSuspendedExpanded];
    [self updateSuspendedHeaderAnimated:YES];
    BOOL expanding = self.suspendedExpanded;
    if (expanding) {
        self.suspendedScroll.hidden = NO;
        self.suspendedScroll.alpha = 0;
        self.suspendedScroll.transform =
            CGAffineTransformMakeTranslation(0, -8);
    }
    CGAffineTransform chevron = expanding
        ? CGAffineTransformMakeRotation(M_PI) : CGAffineTransformIdentity;
    if (UIAccessibilityIsReduceMotionEnabled()) {
        _suspendedToggleGeneration++;
        _suspendedToggleAnimating = NO;
        self.suspendedToggleChevron.transform = chevron;
        self.suspendedScroll.alpha = expanding ? 1 : 0;
        self.suspendedScroll.transform = CGAffineTransformIdentity;
        self.suspendedScroll.hidden = !expanding;
        [self layoutSuspendedBar];
        [self layoutToast];
        return;
    }
    _suspendedToggleAnimating = YES;
    NSInteger generation = ++_suspendedToggleGeneration;
    [UIView animateWithDuration:0.45 delay:0
         usingSpringWithDamping:0.84 initialSpringVelocity:0.55
                        options:UIViewAnimationOptionBeginFromCurrentState |
                                UIViewAnimationOptionAllowUserInteraction
                     animations:^{
        self.suspendedToggleChevron.transform = chevron;
        self.suspendedScroll.alpha = expanding ? 1 : 0;
        self.suspendedScroll.transform = expanding
            ? CGAffineTransformIdentity
            : CGAffineTransformMakeTranslation(0, -8);
        [self layoutSuspendedBar];
        [self layoutToast]; // toast rides the bar's top edge
    } completion:^(BOOL finished) {
        (void)finished;
        if (generation != _suspendedToggleGeneration) return; // superseded
        _suspendedToggleAnimating = NO;
        // Settle hidden/alpha for whichever state won (rapid taps).
        self.suspendedScroll.hidden = !self.suspendedExpanded;
        if (self.suspendedExpanded) {
            self.suspendedScroll.alpha = 1;
            self.suspendedScroll.transform = CGAffineTransformIdentity;
        }
    }];
}
- (NSArray<NSDictionary *> *)suspendedProfiles {
    NSMutableArray<NSDictionary *> *list = [NSMutableArray array];
    for (NSDictionary *p in self.profiles)
        if (HSBoolValue(p[@"suspended"], NO)) [list addObject:p];
    [list sortUsingComparator:^NSComparisonResult(NSDictionary *a,
                                                   NSDictionary *b) {
        NSTimeInterval ta = HSDoubleValue(a[@"suspendedAt"], 0);
        NSTimeInterval tb = HSDoubleValue(b[@"suspendedAt"], 0);
        return ta < tb ? NSOrderedDescending
             : (ta > tb ? NSOrderedAscending : NSOrderedSame);
    }];
    return list;
}
- (void)refreshSuspendedPreviews {
    if (!self.suspendedBar) return;
    NSArray<NSDictionary *> *list = self.guideShowing
        ? [self suspendedProfiles] : @[];
    if (list.count == 0) {
        self.suspendedBar.hidden = YES;
        _suspendedSignature = nil;
        _suspendedCount = 0;
        return;
    }
    _suspendedCount = list.count;
    NSMutableString *sig = [NSMutableString string];
    for (NSDictionary *p in list) {
        NSString *path = [self suspendedPreviewPathForProfileID:p[@"id"]];
        BOOL hasThumb = [NSFileManager.defaultManager fileExistsAtPath:path];
        [sig appendFormat:@"%@|%.0f|%@|%@|%d|%@|%d;", p[@"id"],
         HSDoubleValue(p[@"suspendedAt"], 0),
         HSStringValue(p[@"suspendedTitle"], 200) ?: @"",
         HSStringValue(p[@"name"], 120) ?: @"", hasThumb,
         HSStringValue(p[@"pkgIconPath"], 256) ?: @"",
         HSProfileLANSupported(p)];
    }
    [sig appendFormat:@"dark=%d",
     self.traitCollection.userInterfaceStyle == UIUserInterfaceStyleDark];
    BOOL wasHidden = self.suspendedBar.hidden;
    self.suspendedBar.hidden = NO;
    if ([sig isEqualToString:_suspendedSignature]) {
        [self updateSuspendedHeaderAnimated:NO];
        if (!_suspendedToggleAnimating) {
            self.suspendedScroll.hidden = !self.suspendedExpanded;
            self.suspendedScroll.alpha = 1;
            self.suspendedScroll.transform = CGAffineTransformIdentity;
        }
        [self layoutSuspendedBar];
        return;
    }
    _suspendedSignature = [sig copy];
    if (!_suspendedThumbCache) {
        _suspendedThumbCache = [[NSCache alloc] init];
        HSPerfParams perf = HSPerfCurrentParams();
        _suspendedThumbCache.countLimit =
            (NSUInteger)perf.thumb_cache_count;
        _suspendedThumbCache.totalCostLimit =
            (NSUInteger)perf.thumb_cache_cost_mb * 1024 * 1024;
    }
    for (UIView *sub in [self.suspendedScroll.subviews copy])
        [sub removeFromSuperview];
    // Title (with count) + capsule + a11y; cards rebuild even while
    // collapsed so expanding shows them immediately.
    [self updateSuspendedHeaderAnimated:NO];
    if (!_suspendedToggleAnimating) {
        self.suspendedScroll.hidden = !self.suspendedExpanded;
        self.suspendedScroll.alpha = 1;
        self.suspendedScroll.transform = CGAffineTransformIdentity;
    }
    // v3.4 card hierarchy (design panel + user snapshot request):
    // thumbnail left; right column = 已挂起·相对时间 micro label,
    // title, config, 继续 primary + 放弃 text button. Whole card tap
    // also resumes. Buttons are 44pt tall.
    CGFloat cardW = 304, cardH = 136, gap = 12;
    CGFloat x = 2;
    for (NSDictionary *p in list) {
        NSString *pid = p[@"id"];
        UIView *card = [[UIView alloc] initWithFrame:
            CGRectMake(x, 2, cardW, cardH)];
        HSInstallGlassBackground(card, 24,
                                 UIBlurEffectStyleSystemMaterial);
        NSString *title = HSStringValue(p[@"suspendedTitle"], 200).length
            ? HSStringValue(p[@"suspendedTitle"], 200)
            : (HSStringValue(p[@"name"], 120) ?: @"");
        NSString *when = HSRelativeTime(HSDoubleValue(p[@"suspendedAt"], 0));
        card.isAccessibilityElement = NO;
        objc_setAssociatedObject(card, "suspendedProfileID", pid,
                                 OBJC_ASSOCIATION_COPY_NONATOMIC);
        UITapGestureRecognizer *tap = [[UITapGestureRecognizer alloc]
            initWithTarget:self action:@selector(suspendedCardTapped:)];
        [card addGestureRecognizer:tap];
        UIImageView *thumbView = [[UIImageView alloc]
            initWithFrame:CGRectMake(8, 8, 84, cardH - 16)];
        thumbView.contentMode = UIViewContentModeScaleAspectFill;
        thumbView.clipsToBounds = YES;
        thumbView.layer.cornerRadius = 16;
        thumbView.layer.cornerCurve = kCACornerCurveContinuous;
        thumbView.backgroundColor = HSCardStrong();
        thumbView.isAccessibilityElement = NO;
        UIImage *thumb = [_suspendedThumbCache objectForKey:pid];
        if (!thumb) {
            thumb = HSSafeImageAtPath(
                [self suspendedPreviewPathForProfileID:pid], 512);
            if (thumb) [_suspendedThumbCache setObject:thumb forKey:pid];
        }
        thumbView.image = thumb ?: HSStarImage();
        if (!thumb) thumbView.contentMode = UIViewContentModeScaleAspectFit;
        [card addSubview:thumbView];
        UIImage *pkgIcon = HSProfilePackageIcon(
            p, [self profileDirectoryForID:pid]);
        if (pkgIcon) {
            UIImageView *pkgIconView = [[UIImageView alloc]
                initWithImage:pkgIcon];
            pkgIconView.frame = CGRectMake(14, cardH - 42, 28, 28);
            pkgIconView.contentMode = UIViewContentModeScaleAspectFill;
            pkgIconView.clipsToBounds = YES;
            pkgIconView.layer.cornerRadius = 8;
            pkgIconView.layer.cornerCurve = kCACornerCurveContinuous;
            pkgIconView.layer.borderWidth = 1;
            pkgIconView.layer.borderColor =
                [UIColor.whiteColor colorWithAlphaComponent:0.8].CGColor;
            pkgIconView.isAccessibilityElement = NO;
            [card addSubview:pkgIconView];
        }
        if (HSProfileLANSupported(p)) {
            UILabel *lanPill = HSLabel(NSLocalizedString(@"联机", nil),
                11, UIFontWeightBold, HSCreamInk());
            lanPill.textAlignment = NSTextAlignmentCenter;
            lanPill.backgroundColor = HSMint();
            lanPill.layer.cornerRadius = 10;
            lanPill.layer.cornerCurve = kCACornerCurveContinuous;
            lanPill.layer.masksToBounds = YES;
            lanPill.frame = CGRectMake(cardW - 56, 8, 44, 20);
            [card addSubview:lanPill];
        }
        CGFloat tx = 104, tw = cardW - tx - 12;
        UILabel *micro = HSLabel([NSString stringWithFormat:
            NSLocalizedString(@"已挂起 · %@", nil), when],
            11, UIFontWeightBold, HSMintDeep());
        micro.numberOfLines = 1;
        micro.frame = CGRectMake(tx, 10, tw, 16);
        [card addSubview:micro];
        UILabel *titleLabel = HSLabel(title, 16, UIFontWeightSemibold,
                                      HSTextPrimary());
        titleLabel.numberOfLines = 2;
        titleLabel.frame = CGRectMake(tx, 28, tw, 40);
        [card addSubview:titleLabel];
        UILabel *meta = HSLabel(p[@"name"] ?: @"",
                                13, UIFontWeightRegular, HSTextSecondary());
        meta.numberOfLines = 1;
        meta.frame = CGRectMake(tx, 70, tw, 18);
        [card addSubview:meta];
        UIButton *resume = [UIButton buttonWithType:UIButtonTypeSystem];
        [resume setTitle:NSLocalizedString(@"继续", nil)
                forState:UIControlStateNormal];
        [resume setTitleColor:HSCreamInk() forState:UIControlStateNormal];
        resume.titleLabel.font = [UIFont systemFontOfSize:15
                                                   weight:UIFontWeightBold];
        resume.backgroundColor = HSCream();
        resume.layer.cornerRadius = 22;
        resume.layer.cornerCurve = kCACornerCurveContinuous;
        resume.frame = CGRectMake(tx, cardH - 52, 84, 44);
        resume.accessibilityLabel = [NSString stringWithFormat:
            NSLocalizedString(@"已挂起，%@，%@，%@，点按继续", nil),
            title, p[@"name"] ?: @"", when];
        objc_setAssociatedObject(resume, "suspendedProfileID", pid,
                                 OBJC_ASSOCIATION_COPY_NONATOMIC);
        [resume addTarget:self action:@selector(suspendedResumeTapped:)
            forControlEvents:UIControlEventTouchUpInside];
        [card addSubview:resume];
        UIButton *abandon = [UIButton buttonWithType:UIButtonTypeSystem];
        [abandon setTitle:NSLocalizedString(@"放弃挂起", nil)
                 forState:UIControlStateNormal];
        [abandon setTitleColor:HSTextSecondary()
                      forState:UIControlStateNormal];
        abandon.titleLabel.font = [UIFont systemFontOfSize:14
                                                    weight:UIFontWeightMedium];
        abandon.frame = CGRectMake(tx + 92, cardH - 52, 76, 44);
        abandon.accessibilityLabel = NSLocalizedString(@"放弃这个挂起页面（站点与数据保留）", nil);
        objc_setAssociatedObject(abandon, "suspendedProfileID", pid,
                                 OBJC_ASSOCIATION_COPY_NONATOMIC);
        [abandon addTarget:self action:@selector(suspendedCloseTapped:)
            forControlEvents:UIControlEventTouchUpInside];
        [card addSubview:abandon];
        [self.suspendedScroll addSubview:card];
        x += cardW + gap;
    }
    self.suspendedScroll.contentSize = CGSizeMake(MAX(x - gap + 2, 0), cardH + 4);
    [self layoutSuspendedBar];
    [self bringChromeToFront];
    if (wasHidden && !UIAccessibilityIsReduceMotionEnabled()) {
        self.suspendedBar.alpha = 0;
        self.suspendedBar.transform = CGAffineTransformMakeTranslation(0, 16);
        [UIView animateWithDuration:0.38 delay:0
             usingSpringWithDamping:0.82 initialSpringVelocity:0.5
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            self.suspendedBar.alpha = 1;
            self.suspendedBar.transform = CGAffineTransformIdentity;
        } completion:nil];
    } else {
        self.suspendedBar.alpha = 1;
        self.suspendedBar.transform = CGAffineTransformIdentity;
    }
}
- (void)suspendedCardTapped:(UITapGestureRecognizer *)gesture {
    NSString *pid = objc_getAssociatedObject(gesture.view,
                                             "suspendedProfileID");
    if (!pid || ![self profileWithID:pid]) return;
    HSFeedbackImpact(UIImpactFeedbackStyleSoft);
    [self resumeSuspendedProfileID:pid];
}
- (void)suspendedResumeTapped:(UIButton *)sender {
    NSString *pid = objc_getAssociatedObject(sender, "suspendedProfileID");
    if (!pid || ![self profileWithID:pid]) return;
    HSFeedbackImpact(UIImpactFeedbackStyleSoft);
    [self resumeSuspendedProfileID:pid];
}
- (void)suspendedCloseTapped:(UIButton *)sender {
    NSString *pid = objc_getAssociatedObject(sender, "suspendedProfileID");
    if (!pid || ![self profileWithID:pid]) return;
    HSFeedbackImpact(UIImpactFeedbackStyleLight);
    // Closing discards the suspended restore point + snapshot;
    // site files and website data are kept.
    [self clearSuspendedStateForProfileID:pid];
    for (NSMutableDictionary *p in self.profiles) {
        if ([p[@"id"] isEqualToString:pid]) {
            [p removeObjectForKey:@"interactionState"];
            [p removeObjectForKey:@"lastURL"];
        }
    }
    [self clearSavedPageStateForProfileID:pid];
    [self saveProfiles];
    HSLog(NSLocalizedString(@"关闭挂起页面（配置 %@）", nil), pid);
    if ([pid isEqualToString:self.currentProfileID] && self.guideShowing)
        [self loadGuideHomePage];
    else
        [self refreshSuspendedPreviews];
    [self showToast:NSLocalizedString(@"已关闭挂起页面，站点与数据保留", nil)
            success:YES];
}
- (void)resumeSuspendedProfileID:(NSString *)pid {
    [self clearSuspendedStateForProfileID:pid];
    [self saveProfiles];
    self.suspendedBar.hidden = YES;
    if ([pid isEqualToString:self.currentProfileID]) {
        [self animateWebTransitionFromRight:NO];
        [self loadCurrentProfilePage];
        [self showToast:NSLocalizedString(@"已回到挂起的页面", nil) success:YES];
    } else {
        __weak typeof(self) weakSelf = self;
        [self switchToProfileID:pid completion:^{
            [weakSelf animateWebTransitionFromRight:YES];
            [weakSelf showToast:NSLocalizedString(@"已回到挂起的页面", nil)
                        success:YES];
        }];
    }
}
// v3.4 page transition: transform/opacity only, never layout.
- (void)animateWebTransitionFromRight:(BOOL)fromRight {
    if (!self.webView || UIAccessibilityIsReduceMotionEnabled() ||
        HSGlassTier() >= 2) return;
    self.webView.alpha = 0.35;
    self.webView.transform = CGAffineTransformMakeTranslation(
        fromRight ? 18 : -18, 0);
    [UIView animateWithDuration:0.36 delay:0
         usingSpringWithDamping:0.86 initialSpringVelocity:0.4
                        options:UIViewAnimationOptionBeginFromCurrentState |
                                UIViewAnimationOptionAllowUserInteraction
                     animations:^{
        self.webView.alpha = 1;
        self.webView.transform = CGAffineTransformIdentity;
    } completion:nil];
}
- (void)switchToProfileID:(NSString *)profileID {
    [self switchToProfileID:profileID completion:nil];
}
- (void)switchToProfileID:(NSString *)profileID
               completion:(void (^)(void))completion {
    if (![self profileWithID:profileID]) {
        if (completion) completion();
        return;
    }
    if ([profileID isEqualToString:self.currentProfileID]) {
        [self loadCurrentProfilePage];
        if (completion) completion();
        return;
    }
    // v3.2: flush the outgoing profile's page data before rebuilding
    // the WebView on the incoming profile's persistent data store.
    __weak typeof(self) weakSelf = self;
    [self flushPageDataWithReason:NSLocalizedString(@"切换配置", nil)
              blurActiveElement:YES completion:^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) {
            if (completion) completion();
            return;
        }
        [self2 saveInteractionState];
        HSLog(NSLocalizedString(@"切换到配置「%@」(%@)，%@，重建 WebView", nil),
              [self2 profileWithID:profileID][@"name"] ?: @"", profileID,
              [self2 profileHasSite:profileID]
                  ? NSLocalizedString(@"已有站点", nil)
                  : NSLocalizedString(@"空配置，加载引导页", nil));
        self2.previousProfileID = self2.currentProfileID;
        self2.currentProfileID = profileID;
        [self2 saveProfiles];
        [self2 applyScreenSettings]; // per-profile screen setup, if on
        HSFeedbackSelection();
        [self2 rebuildWebViewAndLoad];
        [self2 animateWebTransitionFromRight:YES];
        [self2 showToast:[NSString stringWithFormat:NSLocalizedString(@"已切换到「%@」· 单独存储", nil),
                         self2.currentProfile[@"name"]] success:YES];
        if (completion) completion();
    }];
}
- (void)reloadCurrentPage {
    if (!self.webView.URL) {
        [self loadCurrentProfilePage];
        return;
    }
    if (self.guideShowing) {
        [self.webView reload];
        return;
    }
    __weak typeof(self) weakSelf = self;
    [self flushPageDataWithReason:NSLocalizedString(@"刷新", nil)
              blurActiveElement:YES completion:^{
        [weakSelf.webView reload];
    }];
}
// Site home (tools / error card): flush first, then reset the restore
// point to the site index. Website data (localStorage/cookie/IDB) and
// site files are NOT cleared.
- (void)goHome {
    __weak typeof(self) weakSelf = self;
    [self flushPageDataWithReason:NSLocalizedString(@"回站点首页", nil)
              blurActiveElement:YES completion:^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        for (NSMutableDictionary *p in self2.profiles) {
            if ([p[@"id"] isEqualToString:self2.currentProfileID]) {
                [p removeObjectForKey:@"interactionState"];
                [p removeObjectForKey:@"lastURL"];
            }
        }
        [self2 clearSuspendedStateForProfileID:self2.currentProfileID];
        [self2 clearSavedPageStateForProfileID:self2.currentProfileID];
        [self2 saveProfiles];
        [self2 loadCurrentProfilePage];
    }];
}
- (void)applyPageZoom:(CGFloat)zoom {
    zoom = MAX(0.5, MIN(2.0, zoom));
    [NSUserDefaults.standardUserDefaults setDouble:zoom forKey:kPageZoom];
    self.webView.pageZoom = zoom;
}

#pragma mark Dock （星坞）

- (DockMode)dockMode {
    return (DockMode)[NSUserDefaults.standardUserDefaults integerForKey:kDockMode];
}
- (CGFloat)dockHandleDiameter {
    NSInteger size = [NSUserDefaults.standardUserDefaults integerForKey:kDockSize];
    return size == 0 ? 44 : (size == 2 ? 60 : 52);
}
- (CGFloat)dockCapsuleWidth {
    NSInteger size = [NSUserDefaults.standardUserDefaults integerForKey:kDockSize];
    return size == 0 ? 58 : (size == 2 ? 72 : 64);
}
- (CGFloat)dockKeyHeight {
    BOOL landscape = self.view.bounds.size.width > self.view.bounds.size.height;
    if (landscape) return 48;
    NSInteger size = [NSUserDefaults.standardUserDefaults integerForKey:kDockSize];
    return size == 0 ? 48 : (size == 2 ? 56 : 52);
}
- (BOOL)dockOnLeft {
    return [[NSUserDefaults.standardUserDefaults stringForKey:kDockSide]
        isEqualToString:@"left"];
}
- (void)installDock {
    // Edge wake zone (below handle, above webview).
    self.dockEdge = [[DockEdgeView alloc] init];
    self.dockEdge.delegate = self;
    [self.view addSubview:self.dockEdge];
    // Teach light (mint edge line for fully-hidden mode).
    self.dockTeachLight = [[UIView alloc] init];
    self.dockTeachLight.backgroundColor = HSMint();
    self.dockTeachLight.layer.cornerRadius = 1.5;
    self.dockTeachLight.alpha = 0;
    self.dockTeachLight.userInteractionEnabled = NO;
    [self.view addSubview:self.dockTeachLight];
    // v3.4: expanded capsule (glass + 7 keys) is built lazily on
    // first expand / idle prewarm, not on the launch path.
    self.dockHandle = [[DockHandleView alloc] init];
    self.dockHandle.delegate = self;
    [self.view addSubview:self.dockHandle];
    self.dockState = DockStateBright;
    dispatch_async(dispatch_get_main_queue(), ^{
        [self ensureDockCapsule]; // idle prewarm after first frame
    });
}
- (void)ensureDockCapsule {
    if (self.dockCapsule) return;
    self.dockCapsule = [[UIView alloc] init];
    self.dockCapsule.backgroundColor = UIColor.clearColor;
    self.dockCapsule.layer.shadowColor = UIColor.blackColor.CGColor;
    self.dockCapsule.layer.shadowOpacity = 0.38;
    self.dockCapsule.layer.shadowRadius = 18;
    self.dockCapsule.layer.shadowOffset = CGSizeMake(0, 4);
    // v3.3 liquid-glass capsule: gradient rim + specular gloss +
    // colour bleed over systemMaterial; still userInteractionEnabled
    // = NO so it can never intercept a key tap.
    HSGlassSurfaceView *blur = [[HSGlassSurfaceView alloc]
        initWithRadius:30 style:UIBlurEffectStyleSystemMaterial];
    blur.tag = 100;
    [self.dockCapsule addSubview:blur];
    self.dockScroll = [[UIScrollView alloc] init];
    self.dockScroll.showsVerticalScrollIndicator = NO;
    self.dockScroll.alwaysBounceVertical = NO;
    [self.dockCapsule addSubview:self.dockScroll];
    // v3.2 seven keys. Navigation group (return / forward / reload /
    // exit-to-home), separator, app group (import / profiles /
    // settings). Return = web history back; Home = guide/profile
    // home page. The old six had no home exit at all, and "back" was
    // labelled with a less obvious word.
    NSArray<NSArray<NSString *> *> *keys = @[
        @[@"chevron.left", NSLocalizedString(@"返回", nil)], @[@"chevron.right", NSLocalizedString(@"前进", nil)],
        @[@"arrow.clockwise", NSLocalizedString(@"刷新", nil)], @[@"house.fill", NSLocalizedString(@"主页", nil)],
        @[@"square.and.arrow.down", NSLocalizedString(@"导入", nil)],
        @[@"square.on.square", NSLocalizedString(@"多开", nil)], @[@"gearshape.fill", NSLocalizedString(@"设置", nil)],
    ];
    NSMutableArray<DockButton *> *buttons = [NSMutableArray array];
    for (NSInteger i = 0; i < (NSInteger)keys.count; i++) {
        DockButton *b = [[DockButton alloc] init];
        b.tag = i;
        [b setSymbol:keys[i][0]];
        b.label.text = keys[i][1];
        b.accessibilityLabel = i == 0 ? NSLocalizedString(@"返回上一页", nil)
                             : i == 3 ? NSLocalizedString(@"退出到主页", nil)
                             : i == 5 ? NSLocalizedString(@"多开配置", nil)
                             : keys[i][1];
        [b addTarget:self action:@selector(dockButtonTapped:)
            forControlEvents:UIControlEventTouchUpInside];
        if (i == 5 || i == 6) {
            UILongPressGestureRecognizer *lp = [[UILongPressGestureRecognizer alloc]
                initWithTarget:self action:@selector(dockButtonLongPressed:)];
            lp.minimumPressDuration = 0.45;
            lp.allowableMovement = 12; // finger jitter must not cancel it
            lp.cancelsTouchesInView = NO; // never swallow the tap (v3.1)
            [b addGestureRecognizer:lp];
        }
        [self.dockScroll addSubview:b];
        [buttons addObject:b];
    }
    self.dockButtons = buttons;
    UIView *separator = [[UIView alloc] init];
    separator.tag = 101;
    separator.backgroundColor = HSHairline();
    [self.dockScroll addSubview:separator];
    UITapGestureRecognizer *capsuleTap = [[UITapGestureRecognizer alloc]
        initWithTarget:self action:@selector(capsuleBackgroundTapped:)];
    // v3.1 root-cause fix: cancelsTouchesInView defaults to YES, which
    // cancelled every DockButton touch on recognition, so
    // TouchUpInside never fired and all six keys were dead. Turn it
    // off, and (double insurance) shouldReceiveTouch excludes buttons.
    capsuleTap.cancelsTouchesInView = NO;
    capsuleTap.delegate = self;
    [self.dockCapsule addGestureRecognizer:capsuleTap];
    for (DockButton *b in buttons) [self.dockScroll bringSubviewToFront:b];
    self.dockCapsule.hidden = self.dockState != DockStateExpanded;
    [self.view addSubview:self.dockCapsule];
    [self updateDockButtons];
    [self updateDockBadge];
    [self layoutDockAnimated:NO];
    [self bringChromeToFront];
}
- (void)traitCollectionDidChange:(UITraitCollection *)previous {
    [super traitCollectionDidChange:previous];
    BOOL sizeClassChanged =
        previous.horizontalSizeClass != self.traitCollection.horizontalSizeClass ||
        previous.verticalSizeClass != self.traitCollection.verticalSizeClass;
    if (previous.userInterfaceStyle == self.traitCollection.userInterfaceStyle &&
        !sizeClassChanged) return;
    // Semantic materials adapt automatically; re-tint icons/labels and
    // CGColor rims (which do not auto-update) for the new appearance.
    for (DockButton *b in self.dockButtons) {
        b.label.textColor = HSTextPrimary();
        if (b.symbolName) [b setSymbol:b.symbolName];
        b.highlightView.layer.borderColor = HSGlassBorder().CGColor;
    }
    [self.dockHandle.blurView refreshGlassColors];
    HSGlassSurfaceView *blur = [self.dockCapsule viewWithTag:100];
    [blur refreshGlassColors];
    _suspendedSignature = nil;
    [self refreshSuspendedPreviews];
    self.view.backgroundColor = HSBgBase();
    self.webView.backgroundColor = HSBgBase();
    [self layoutWebView];
    [self layoutDockAnimated:NO];
    [self layoutChrome];
}
- (void)bringChromeToFront {
    if (self.statusScrim) [self.view bringSubviewToFront:self.statusScrim];
    if (self.suspendedBar) [self.view bringSubviewToFront:self.suspendedBar];
    if (self.dockEdge) [self.view bringSubviewToFront:self.dockEdge];
    if (self.dockTeachLight) [self.view bringSubviewToFront:self.dockTeachLight];
    if (self.dockHandle) [self.view bringSubviewToFront:self.dockHandle];
    if (self.dockCapsule) [self.view bringSubviewToFront:self.dockCapsule];
    if (self.progressBar) [self.view bringSubviewToFront:self.progressBar];
    if (self.domainPill) [self.view bringSubviewToFront:self.domainPill];
    if (self.findBar) [self.view bringSubviewToFront:self.findBar];
    if (self.errorCard) [self.view bringSubviewToFront:self.errorCard];
    if (self.toastView) [self.view bringSubviewToFront:self.toastView];
    if (self.exitImmersiveButton)
        [self.view bringSubviewToFront:self.exitImmersiveButton];
    if (self.lanPill) [self.view bringSubviewToFront:self.lanPill];
}
- (CGRect)dockSafeRect {
    CGRect safe = self.view.safeAreaLayoutGuide.layoutFrame;
    if (CGRectIsEmpty(safe)) safe = self.view.bounds;
    return safe;
}
- (CGFloat)dockCenterY {
    CGRect safe = [self dockSafeRect];
    CGFloat ratio = [NSUserDefaults.standardUserDefaults doubleForKey:kDockYRatio];
    ratio = MAX(0.0, MIN(1.0, ratio));
    CGFloat y = safe.origin.y + ratio * safe.size.height;
    CGFloat d = [self dockHandleDiameter];
    y = MAX(safe.origin.y + d / 2 + 12, MIN(safe.origin.y + safe.size.height - d / 2 - 12, y));
    if (_keyboardHeight > 0) {
        CGFloat keyboardTop = self.view.bounds.size.height - _keyboardHeight;
        y = MIN(y, keyboardTop - 12 - d / 2);
        y = MAX(safe.origin.y + d / 2 + 12, y);
    }
    return y;
}
- (void)layoutDockAnimated:(BOOL)animated {
    if (!self.dockHandle) return;
    CGRect safe = [self dockSafeRect];
    BOOL left = [self dockOnLeft];
    CGFloat d = [self dockHandleDiameter];
    CGFloat centerY = [self dockCenterY];
    // v3.5: dock distance from the safe-area edge is user-tunable;
    // the safe rect itself already avoids island/notch/corners/home.
    CGFloat edgeGap = [[self effectiveScreenSettings][@"dockEdge"] doubleValue];
    CGFloat idleOpacity = [NSUserDefaults.standardUserDefaults
        doubleForKey:kDockIdleOpacity];
    if ([self screenMode] == ScreenModeImmersive) {
        // Spec §5.3: immersive dock fades to 18%, never disappears.
        idleOpacity = 0.18;
    }
    if (self.videoPlaying &&
        self.view.bounds.size.width > self.view.bounds.size.height) {
        idleOpacity = MIN(idleOpacity, 0.25);
    }
    // Handle frame per state.
    CGFloat handleX;
    CGFloat handleAlpha = 1;
    switch (self.dockState) {
        case DockStateExpanded:
            handleX = left ? safe.origin.x + edgeGap
                           : safe.origin.x + safe.size.width - edgeGap - d;
            handleAlpha = 0;
            break;
        case DockStateBright:
            handleX = left ? safe.origin.x + edgeGap
                           : safe.origin.x + safe.size.width - edgeGap - d;
            handleAlpha = 1;
            break;
        case DockStateFaded:
            handleX = left ? safe.origin.x + edgeGap - 16
                           : safe.origin.x + safe.size.width - edgeGap - d + 16;
            handleAlpha = idleOpacity;
            break;
        case DockStateAllHidden:
            handleX = left ? safe.origin.x + edgeGap - 20
                           : safe.origin.x + safe.size.width - edgeGap - d + 20;
            handleAlpha = 0;
            break;
    }
    if (self.videoFullscreen) handleAlpha = 0;
    CGRect handleFrame = CGRectMake(handleX, centerY - d / 2, d, d);
    // Capsule frame.
    CGFloat capsuleW = [self dockCapsuleWidth];
    CGFloat keyH = [self dockKeyHeight];
    // Seven keys must fit short screens / landscape: shrink key
    // height (floor 40pt, pointInside still expands the hit area)
    // rather than letting the capsule overflow the safe area.
    CGFloat maxKeyH = (safe.size.height - 24 - 17) / 7.0;
    // v3.4: key height floor 44pt; if 7 keys cannot fit (landscape
    // small height), the capsule scrolls instead of shrinking keys.
    keyH = MIN(keyH, MAX(44.0, maxKeyH));
    CGFloat capsuleContentH = 7 * keyH + 17;
    CGFloat capsuleH = MIN(capsuleContentH, safe.size.height - 24);
    CGFloat capsuleX = left ? safe.origin.x + edgeGap
                            : safe.origin.x + safe.size.width - edgeGap - capsuleW;
    CGFloat capsuleY = centerY - capsuleH / 2;
    capsuleY = MAX(safe.origin.y + 12,
                   MIN(safe.origin.y + safe.size.height - 12 - capsuleH, capsuleY));
    if (_keyboardHeight > 0) {
        CGFloat keyboardTop = self.view.bounds.size.height - _keyboardHeight;
        capsuleY = MIN(capsuleY, keyboardTop - 12 - capsuleH);
        capsuleY = MAX(safe.origin.y + 12, capsuleY);
    }
    CGRect capsuleFrame = CGRectMake(capsuleX, capsuleY, capsuleW, capsuleH);
    // Edge zone: 16pt wide at the docked edge, handle Y ± 90, outside
    // top safe area and bottom 34pt home-indicator zone.
    CGFloat edgeX = left ? 0 : self.view.bounds.size.width - 20;
    CGFloat edgeTop = MAX(safe.origin.y, centerY - 90);
    CGFloat edgeBottom = MIN(safe.origin.y + safe.size.height, centerY + 90);
    CGRect edgeFrame = CGRectMake(edgeX, edgeTop, 20, MAX(0, edgeBottom - edgeTop));
    self.dockEdge.frame = edgeFrame;
    self.dockEdge.onLeftSide = left;
    self.dockEdge.tapWakeEnabled =
        [NSUserDefaults.standardUserDefaults boolForKey:kDockEdgeTap];
    self.dockEdge.active = !self.videoFullscreen &&
        (self.dockState == DockStateFaded || self.dockState == DockStateAllHidden);
    // Teach light frame.
    CGFloat lightH = d * 2.4;
    CGFloat lightY = HSClamp(centerY - lightH / 2, safe.origin.y,
                             MAX(safe.origin.y, safe.origin.y + safe.size.height - lightH));
    self.dockTeachLight.frame = CGRectMake(left ? 0 : self.view.bounds.size.width - 3,
                                           lightY, 3, lightH);
    // Capsule internals.
    HSGlassSurfaceView *blur = [self.dockCapsule viewWithTag:100];
    blur.frame = CGRectMake(0, 0, capsuleW, capsuleH);
    blur.glassRadius = capsuleW / 2;
    self.dockScroll.frame = CGRectMake(0, 0, capsuleW, capsuleH);
    self.dockScroll.contentSize = CGSizeMake(capsuleW, capsuleContentH);
    self.dockScroll.scrollEnabled = capsuleContentH > capsuleH + 0.5;
    UIView *separator = [self.dockScroll viewWithTag:101];
    CGFloat y = 4;
    for (NSInteger i = 0; i < (NSInteger)self.dockButtons.count; i++) {
        if (i == 4) {
            separator.frame = CGRectMake(14, y + 4, capsuleW - 28, 1);
            y += 9;
        }
        self.dockButtons[i].frame = CGRectMake(0, y, capsuleW, keyH);
        y += keyH;
    }
    BOOL reduceMotion = UIAccessibilityIsReduceMotionEnabled();
    void (^apply)(void) = ^{
        // Auto-hide only changes alpha/position; a visible handle or
        // capsule must always stay tappable (v3.1). QA P2: conversely an
        // invisible handle (expanded / all-hidden / video fullscreen,
        // alpha 0) must never intercept web-page touches -- all-hidden
        // wake-up is the edge zone's job (dockEdge), not the handle's.
        BOOL handleInvisible = (self.dockState == DockStateExpanded) ||
            (self.dockState == DockStateAllHidden) || self.videoFullscreen;
        self.dockHandle.userInteractionEnabled = !handleInvisible;
        self.dockCapsule.userInteractionEnabled = YES;
        for (DockButton *b in self.dockButtons) b.userInteractionEnabled = YES;
        if (!self.dockDragging) self.dockHandle.frame = handleFrame;
        self.dockHandle.alpha = handleAlpha;
        self.dockHandle.hidden = handleInvisible;
        self.dockCapsule.frame = capsuleFrame;
        self.dockCapsule.alpha = self.videoFullscreen ? 0 : 1;
        self.dockCapsule.hidden = self.dockState != DockStateExpanded || self.videoFullscreen;
        if (self.exitImmersiveButton) [self layoutChrome];
    };
    if (animated && !reduceMotion) {
        [UIView animateWithDuration:0.32 delay:0
             usingSpringWithDamping:0.82 initialSpringVelocity:0.6
                            options:UIViewAnimationOptionCurveEaseOut |
                                    UIViewAnimationOptionBeginFromCurrentState
                         animations:apply completion:nil];
    } else if (animated) {
        [UIView animateWithDuration:0.15 animations:apply];
    } else {
        apply();
    }
}
- (void)setDockState:(DockState)state animated:(BOOL)animated {
    if (state == DockStateAllHidden &&
        [self screenMode] == ScreenModeImmersive) {
        state = DockStateFaded; // 18% floor in immersive (spec §5.3)
    }
    DockState old = self.dockState;
    self.dockState = state;
    if (state != DockStateAllHidden) self.dockTempHidden = NO;
    [self layoutDockAnimated:animated];
    if (state == DockStateExpanded && old != DockStateExpanded &&
        !UIAccessibilityIsReduceMotionEnabled()) {
        // v3.3 liquid morph: capsule stretches out of the handle
        // (scaleY 0.55 + slight scaleX swell) and springs back with
        // overshoot, like glass being pulled then settling. Pure
        // transform: frames/hit areas from layoutDockAnimated are
        // untouched, keys stay tappable throughout.
        self.dockCapsule.transform =
            CGAffineTransformMakeScale(0.86, 0.60);
        // Overshoot through scale(1.02, .94) then settle (spec 3.5),
        // generic spring damping .82 / response .45.
        [UIView animateKeyframesWithDuration:0.45 delay:0
            options:UIViewKeyframeAnimationOptionCalculationModeCubic
            animations:^{
            [UIView addKeyframeWithRelativeStartTime:0 relativeDuration:0.55
                animations:^{
                self.dockCapsule.transform =
                    CGAffineTransformMakeScale(1.02, 0.94);
            }];
            [UIView addKeyframeWithRelativeStartTime:0.55 relativeDuration:0.45
                animations:^{
                self.dockCapsule.transform = CGAffineTransformIdentity;
            }];
        } completion:nil];
        // Stagger keys in.
        for (NSInteger i = 0; i < (NSInteger)self.dockButtons.count; i++) {
            DockButton *b = self.dockButtons[i];
            // v3.1: entrance is transform-only. Alpha must never hit 0
            // (a key at alpha ~0 cannot be tapped during the stagger).
            // Stagger 18ms, translateY 8->0 (spec 3.5). Alpha starts
            // at 0.35, not 0: a key at alpha ~0 cannot be tapped
            // during the stagger (v3.1 tap-safety rule wins here).
            b.alpha = b.dimmed ? 0.45 : 0.35;
            b.transform = CGAffineTransformMakeTranslation(0, 8);
            [self.dockScroll bringSubviewToFront:b];
            [UIView animateWithDuration:0.26 delay:0.018 * i
                 usingSpringWithDamping:0.82 initialSpringVelocity:0.4
                                options:0 animations:^{
                b.alpha = b.dimmed ? 0.45 : 1;
                b.transform = CGAffineTransformIdentity;
            } completion:nil];
        }
    }
    if (old == DockStateExpanded && state != DockStateExpanded &&
        state != DockStateAllHidden &&
        !UIAccessibilityIsReduceMotionEnabled()) {
        // Collapse morph: the handle pops back with a jelly overshoot
        // (scale 0.7 -> spring), mirroring the capsule stretch.
        self.dockHandle.transform = CGAffineTransformMakeScale(0.7, 0.7);
        [UIView animateWithDuration:0.46 delay:0
             usingSpringWithDamping:0.52 initialSpringVelocity:0.8
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            self.dockHandle.transform = CGAffineTransformIdentity;
        } completion:nil];
    }
    [self scheduleDockTimer];
}
- (void)scheduleDockTimer {
    [_dockTimer invalidate];
    _dockTimer = nil;
    if (self.videoFullscreen || self.presentedViewController) return;
    DockMode mode = [self dockMode];
    BOOL immersive = [self screenMode] == ScreenModeImmersive;
    BOOL autoFade = [[self effectiveScreenSettings][@"dockAutoFade"] boolValue];
    if (immersive && !autoFade &&
        self.dockState != DockStateExpanded) return; // stays visible
    NSTimeInterval interval = 0;
    void (^action)(void) = nil;
    __weak typeof(self) weakSelf = self;
    if (self.dockState == DockStateExpanded) {
        if (mode == DockModeAlways) return;
        interval = 4.0;
        action = ^{ [weakSelf setDockState:DockStateBright animated:YES]; };
    } else if (self.dockState == DockStateBright) {
        if (self.guideShowing) return;
        if (mode == DockModeAlways) return;
        if (mode == DockModeHidden && !immersive) {
            interval = 2.5;
            action = ^{ [weakSelf setDockState:DockStateAllHidden animated:YES]; };
        } else {
            BOOL landscapeVideo = self.videoPlaying &&
                self.view.bounds.size.width > self.view.bounds.size.height;
            interval = landscapeVideo ? 1.5 : 3.0;
            action = ^{ [weakSelf setDockState:DockStateFaded animated:YES]; };
        }
    } else {
        return;
    }
    _dockTimer = [NSTimer scheduledTimerWithTimeInterval:interval repeats:NO
        block:^(NSTimer *t) { if (action) action(); }];
    // Auto-hide timing is not user-critical: let the system
    // coalesce the wake-up with other timers per mode budget.
    _dockTimer.tolerance = HSPerfCurrentParams().timer_tolerance_s;
}
- (void)dockWakeBright {
    if (self.videoFullscreen) return;
    if (self.dockState == DockStateExpanded) {
        [self scheduleDockTimer];
        return;
    }
    [self setDockState:DockStateBright animated:YES];
}
- (void)dockExpand {
    [self ensureDockCapsule];
    [self hapticLight];
    [self setDockState:DockStateExpanded animated:YES];
    [self updateDockButtons];
}
- (void)dockCollapse {
    [self setDockState:DockStateBright animated:YES];
}
- (void)hapticLight { HSFeedbackImpact(UIImpactFeedbackStyleLight); }
- (void)hapticSoft { HSFeedbackImpact(UIImpactFeedbackStyleSoft); }
- (void)updateDockButtons {
    if (self.dockButtons.count < 7) return;
    // Always enabled: no key is ever a dead key. Back with no web
    // history exits to Home; Back on Home resumes the site; Home on
    // Home explains itself. Dimmed is only the look.
    self.dockButtons[0].enabled = YES;
    self.dockButtons[1].enabled = YES;
    self.dockButtons[3].enabled = YES;
    BOOL backUseful = self.webView.canGoBack || !self.guideShowing ||
                      [self profileHasSite:self.currentProfileID];
    self.dockButtons[0].dimmed = !backUseful;
    self.dockButtons[1].dimmed = !self.webView.canGoForward;
    self.dockButtons[3].dimmed = self.guideShowing;
    BOOL loading = self.webView.isLoading;
    [self.dockButtons[2] setSymbol:loading ? @"xmark" : @"arrow.clockwise"];
    self.dockButtons[2].label.text = loading ? NSLocalizedString(@"停止", nil) : NSLocalizedString(@"刷新", nil);
    self.dockButtons[2].accessibilityLabel = loading ? NSLocalizedString(@"停止加载", nil) : NSLocalizedString(@"刷新", nil);
}
- (void)updateDockBadge {
    if (self.dockButtons.count >= 6) {
        [self.dockButtons[5] setBadgeCount:(NSInteger)self.profiles.count];
    }
}
- (void)applyDockSettings {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    self.dockHandle.longPressEnabled = [defaults boolForKey:kDockLongPress];
    for (UIGestureRecognizer *g in self.view.gestureRecognizers) {
        if ([g.name isEqualToString:@"shell.twoFingerWake"]) {
            g.enabled = [defaults boolForKey:kDockTwoFinger];
        }
    }
    [self setNeedsStatusBarAppearanceUpdate];
    [self layoutWebView];
    if ([self dockMode] == DockModeAlways &&
        (self.dockState == DockStateFaded || self.dockState == DockStateAllHidden)) {
        [self setDockState:DockStateBright animated:YES];
    } else {
        [self layoutDockAnimated:YES];
        [self scheduleDockTimer];
    }
}
- (void)markPendingTeachLight { _pendingTeachLight = YES; }
- (void)applyDesktopUA {
    __weak typeof(self) weakSelf = self;
    [self flushPageDataWithReason:NSLocalizedString(@"切换网页身份", nil)
              blurActiveElement:YES completion:^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        [self2 rebuildWebViewAndLoad];
        [self2 showToast:NSLocalizedString(@"已切换网页身份并重新加载", nil) success:YES];
    }];
}
- (void)applySchemeSettings {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    self.schemeHandler.spaFallback = [defaults boolForKey:kSPAFallback];
    self.schemeHandler.crossOriginIsolation =
        [defaults boolForKey:kCrossOriginIsolation];
}
- (void)resetPermissionMemory {
    [NSUserDefaults.standardUserDefaults removeObjectForKey:kPermissionMemory];
    [self showToast:NSLocalizedString(@"网页权限记忆已重置，下次请求会重新询问", nil) success:YES];
}
- (void)flashTeachLight {
    [self layoutDockAnimated:NO];
    self.dockTeachLight.alpha = 0;
    [UIView animateKeyframesWithDuration:1.2 delay:0 options:0 animations:^{
        [UIView addKeyframeWithRelativeStartTime:0 relativeDuration:0.25 animations:^{
            self.dockTeachLight.alpha = 1;
        }];
        [UIView addKeyframeWithRelativeStartTime:0.25 relativeDuration:0.25 animations:^{
            self.dockTeachLight.alpha = 0.15;
        }];
        [UIView addKeyframeWithRelativeStartTime:0.5 relativeDuration:0.25 animations:^{
            self.dockTeachLight.alpha = 1;
        }];
        [UIView addKeyframeWithRelativeStartTime:0.75 relativeDuration:0.25 animations:^{
            self.dockTeachLight.alpha = 0;
        }];
    } completion:nil];
}
- (void)setVideoFullscreen:(BOOL)fullscreen {
    if (_videoFullscreen == fullscreen) return;
    _videoFullscreen = fullscreen;
    [self updateLANPill]; // v3.6: pill hides during video fullscreen
    [_dockTimer invalidate];
    [self layoutDockAnimated:YES];
    if (!fullscreen) {
        // Restore bright for 3s after exiting fullscreen.
        [self setDockState:DockStateBright animated:YES];
    }
}
- (void)teachDockIfNeeded {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    if ([defaults boolForKey:kDockDidTeach]) return;
    [defaults setBool:YES forKey:kDockDidTeach];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(0.6 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        [self dockExpand];
        [self showToast:NSLocalizedString(@"点星星展开「返回 / 主页」等按键，静置会自动淡出贴边", nil) success:YES];
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(1.2 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            if (self.dockState == DockStateExpanded) [self dockCollapse];
        });
    });
}

#pragma mark Dock actions / gestures

- (void)dockButtonTapped:(DockButton *)button {
    if (self.dockLongPressSuppressTap) {
        // QA P1: this TouchUpInside is the tail of a long-press that
        // already ran its action; swallow it so only one action fires.
        self.dockLongPressSuppressTap = NO;
        HSLog(NSLocalizedString(@"星坞按键长按已触发，吞掉随后的点按", nil));
        return;
    }
    // Press-down already gave the selection tick (DockButton).
    [self scheduleDockTimer]; // reset auto-collapse
    NSArray<NSString *> *names = @[NSLocalizedString(@"返回", nil), NSLocalizedString(@"前进", nil), NSLocalizedString(@"刷新/停止", nil),
                                   NSLocalizedString(@"主页", nil), NSLocalizedString(@"导入", nil),
                                   NSLocalizedString(@"多开", nil), NSLocalizedString(@"设置", nil)];
    HSLog(NSLocalizedString(@"星坞按键：%@ (tag=%ld)", nil), names[MIN(button.tag, 6L)], (long)button.tag);
    switch (button.tag) {
        case 0:
            // Return = web history back. No history on a site: exit
            // to Home (chosen over a dead-end toast, v3.2). On Home
            // with a site: resume the exact page left.
            if (self.guideShowing) {
                if ([self profileHasSite:self.currentProfileID]) {
                    HSLog(NSLocalizedString(@"返回键：主页上继续打开站点", nil));
                    [self dockCollapse];
                    [self resumeCurrentSite];
                } else {
                    [self showToast:NSLocalizedString(@"已在主页，先导入站点即可开始", nil)];
                }
            } else if (self.webView.canGoBack) {
                HSLog(NSLocalizedString(@"返回键：网页历史后退", nil));
                __weak typeof(self) weakSelf = self;
                [self flushPageDataWithReason:NSLocalizedString(@"返回", nil)
                          blurActiveElement:YES completion:^{
                    if (weakSelf.webView.canGoBack) [weakSelf.webView goBack];
                }];
            } else {
                HSLog(NSLocalizedString(@"返回键：没有上一页，弹出退出选择", nil));
                [self dockCollapse];
                [self presentExitChoice];
            }
            break;
        case 1:
            if (self.webView.canGoForward) {
                __weak typeof(self) weakSelf = self;
                [self flushPageDataWithReason:NSLocalizedString(@"前进", nil)
                          blurActiveElement:YES completion:^{
                    if (weakSelf.webView.canGoForward) [weakSelf.webView goForward];
                }];
            } else {
                [self showToast:NSLocalizedString(@"没有可前进的页面", nil)];
            }
            break;
        case 2:
            if (self.webView.isLoading) {
                [self.webView stopLoading];
            } else {
                if (!UIAccessibilityIsReduceMotionEnabled()) {
                    [UIView animateWithDuration:0.9 animations:^{
                        button.iconView.transform =
                            CGAffineTransformMakeRotation(M_PI * 2 - 0.001);
                    } completion:^(BOOL finished) {
                        button.iconView.transform = CGAffineTransformIdentity;
                    }];
                }
                [self reloadCurrentPage]; // reloads, or loads home if blank
            }
            break;
        case 3:
            // Exit to guide/profile home: flush + keep everything.
            [self dockCollapse];
            [self exitToHome];
            break;
        case 4:
            [self dockCollapse];
            [self presentImportSheet];
            break;
        case 5:
            [self dockCollapse];
            [self presentProfileManager];
            break;
        case 6:
            [self dockCollapse];
            [self presentSettings];
            break;
    }
    [self updateDockButtons];
}
- (void)dockButtonLongPressed:(UILongPressGestureRecognizer *)gesture {
    if (gesture.state == UIGestureRecognizerStateEnded ||
        gesture.state == UIGestureRecognizerStateCancelled ||
        gesture.state == UIGestureRecognizerStateFailed) {
        // QA P1: keep suppressing briefly after lift (TouchUpInside may
        // arrive after the gesture ends), then auto-clear so a stale
        // flag can never eat a later genuine tap.
        NSInteger generation = self.dockLongPressGeneration;
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                     (int64_t)(0.35 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            if (self.dockLongPressGeneration == generation)
                self.dockLongPressSuppressTap = NO;
        });
        return;
    }
    if (gesture.state != UIGestureRecognizerStateBegan) return;
    self.dockLongPressSuppressTap = YES;
    self.dockLongPressGeneration++;
    HSLog(NSLocalizedString(@"星坞按键长按 tag=%ld", nil), (long)gesture.view.tag);
    DockButton *button = (DockButton *)gesture.view;
    if (button.tag == 5) {
        // Quick-switch to previous profile.
        if (self.previousProfileID &&
            [self profileWithID:self.previousProfileID]) {
            [self dockCollapse];
            [self switchToProfileID:self.previousProfileID];
        } else {
            [self showToast:NSLocalizedString(@"还没有上一个配置可切换", nil)];
        }
    } else if (button.tag == 6) {
        [self dockCollapse];
        [self presentTools];
    }
}
- (void)capsuleBackgroundTapped:(UITapGestureRecognizer *)gesture {
    CGPoint p = [gesture locationInView:self.dockCapsule];
    for (DockButton *b in self.dockButtons) {
        if (CGRectContainsPoint(b.frame, p)) return; // button handles it
    }
    HSLog(NSLocalizedString(@"星坞：点胶囊背景，收起", nil));
    [self dockCollapse];
}
// Double insurance with cancelsTouchesInView=NO: the capsule tap must
// never even receive a touch that lands on a DockButton.
- (BOOL)gestureRecognizer:(UIGestureRecognizer *)gestureRecognizer
       shouldReceiveTouch:(UITouch *)touch {
    if (gestureRecognizer.view == self.dockCapsule) {
        UIView *hit = touch.view;
        while (hit && hit != self.dockCapsule) {
            if ([hit isKindOfClass:DockButton.class]) return NO;
            hit = hit.superview;
        }
        CGPoint p = [touch locationInView:self.dockCapsule];
        for (DockButton *b in self.dockButtons) {
            if (CGRectContainsPoint(b.frame, p)) return NO;
        }
    }
    return YES;
}
- (void)webViewTapped:(UITapGestureRecognizer *)gesture {
    if (self.dockState == DockStateExpanded) [self dockCollapse];
}
- (void)twoFingerTapped:(UITapGestureRecognizer *)gesture {
    if (self.presentedViewController || self.videoFullscreen) return;
    if (self.dockState == DockStateExpanded) [self dockCollapse];
    else [self dockExpand];
}
- (BOOL)gestureRecognizer:(UIGestureRecognizer *)gestureRecognizer
    shouldRecognizeSimultaneouslyWithGestureRecognizer:(UIGestureRecognizer *)other {
    return YES;
}
// DockHandleDelegate
- (void)dockHandleTapped {
    HSLog(NSLocalizedString(@"星坞把手点按 state=%ld", nil), (long)self.dockState);
    // v3.1: faded handle expands on the FIRST tap (was wake-only,
    // which read as "the handle does nothing").
    if (self.dockState == DockStateFaded ||
        self.dockState == DockStateBright ||
        self.dockState == DockStateAllHidden) {
        [self dockExpand];
    } else if (self.dockState == DockStateExpanded) {
        [self dockCollapse];
    }
}
- (void)dockHandleLongPressed {
    HSLog(NSLocalizedString(@"星坞把手长按（1.2秒）隐藏", nil));
    if (![NSUserDefaults.standardUserDefaults boolForKey:kDockLongPress]) return;
    self.dockTempHidden = YES;
    [self hapticLight];
    [self setDockState:DockStateAllHidden animated:YES];
    self.dockTempHidden = YES; // setDockState clears it; restore
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    if (![defaults boolForKey:kDockDidTeachHide]) {
        [defaults setBool:YES forKey:kDockDidTeachHide];
        [self showToast:NSLocalizedString(@"已隐藏，从停靠侧边缘向内滑唤出", nil) success:YES];
    }
}
- (void)dockHandleDragBegan {
    [self hapticSoft];
    self.dockDragging = YES;
    [_dockTimer invalidate];
    [UIView animateWithDuration:0.15 animations:^{
        self.dockHandle.transform = CGAffineTransformMakeScale(1.08, 1.08);
        self.dockHandle.alpha = 1;
        self.dockHandle.layer.shadowOpacity = 0.6;
    }];
}
- (void)dockHandleDragMovedToPoint:(CGPoint)point {
    CGFloat d = [self dockHandleDiameter];
    self.dockHandle.frame = CGRectMake(point.x - d / 2, point.y - d / 2, d, d);
}
- (void)dockHandleDragEndedAtPoint:(CGPoint)point {
    self.dockDragging = NO;
    CGRect safe = [self dockSafeRect];
    BOOL left = point.x < self.view.bounds.size.width / 2;
    CGFloat ratio = (point.y - safe.origin.y) / MAX(1, safe.size.height);
    ratio = MAX(0.0, MIN(1.0, ratio));
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    [defaults setObject:left ? @"left" : @"right" forKey:kDockSide];
    [defaults setDouble:ratio forKey:kDockYRatio];
    [self hapticLight];
    [UIView animateWithDuration:0.38 delay:0
         usingSpringWithDamping:0.78 initialSpringVelocity:0.4 options:0
                     animations:^{
        self.dockHandle.transform = CGAffineTransformIdentity;
        self.dockHandle.layer.shadowOpacity = 0.45;
    } completion:nil];
    [self setDockState:DockStateBright animated:YES];
}
// DockEdgeDelegate
- (void)dockEdgeTapped {
    if (self.presentedViewController || self.videoFullscreen) return;
    HSLog(NSLocalizedString(@"星坞边缘点按 state=%ld", nil), (long)self.dockState);
    if (self.dockState == DockStateAllHidden ||
        self.dockState == DockStateFaded) [self dockExpand];
}
- (void)dockEdgeSwipedIn {
    if (self.presentedViewController || self.videoFullscreen) return;
    [self dockExpand];
}

#pragma mark Chrome (progress / toast / error / find / domain pill)

- (void)installChrome {
    self.progressBar = [[UIProgressView alloc]
        initWithProgressViewStyle:UIProgressViewStyleBar];
    self.progressBar.progressTintColor = HSCream();
    self.progressBar.trackTintColor = UIColor.clearColor;
    self.progressBar.alpha = 0;
    [self.view addSubview:self.progressBar];
    // v3.4: toast + find-bar glass are built on first use, not at
    // launch (two fewer UIVisualEffectViews before first frame).
    self.domainPill = HSLabel(@"", 12, UIFontWeightMedium, HSTextSecondary());
    self.domainPill.textAlignment = NSTextAlignmentCenter;
    self.domainPill.backgroundColor = [HSBgElevated() colorWithAlphaComponent:0.72];
    self.domainPill.layer.cornerRadius = 12;
    self.domainPill.layer.cornerCurve = kCACornerCurveContinuous;
    self.domainPill.layer.borderWidth = 0.5;
    self.domainPill.layer.borderColor = HSGlassBorder().CGColor;
    self.domainPill.layer.masksToBounds = YES;
    self.domainPill.alpha = 0;
    [self.view addSubview:self.domainPill];
    // v3.5 status-bar scrim (full+status mode, light text): top
    // gradient darkening so white status text stays >=4.5:1.
    self.statusScrim = [[UIView alloc] init];
    self.statusScrim.userInteractionEnabled = NO;
    self.statusScrim.hidden = YES;
    CAGradientLayer *scrimGradient = [CAGradientLayer layer];
    scrimGradient.colors = @[(id)[UIColor.blackColor colorWithAlphaComponent:0.45].CGColor,
                             (id)UIColor.clearColor.CGColor];
    scrimGradient.startPoint = CGPointMake(0.5, 0);
    scrimGradient.endPoint = CGPointMake(0.5, 1);
    [self.statusScrim.layer addSublayer:scrimGradient];
    [self.view addSubview:self.statusScrim];
    // v3.5 immersive exit, path 3 of 3: a labelled button shown
    // beside the expanded dock (never gesture-only, spec §2.3/§8.7).
    self.exitImmersiveButton = [UIButton buttonWithType:UIButtonTypeSystem];
    [self.exitImmersiveButton setTitle:NSLocalizedString(@"退出沉浸", nil)
                              forState:UIControlStateNormal];
    self.exitImmersiveButton.titleLabel.font =
        [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold];
    [self.exitImmersiveButton setTitleColor:HSCreamInk()
                                   forState:UIControlStateNormal];
    self.exitImmersiveButton.backgroundColor = HSCream();
    self.exitImmersiveButton.layer.cornerRadius = 22;
    self.exitImmersiveButton.layer.shadowColor = UIColor.blackColor.CGColor;
    self.exitImmersiveButton.layer.shadowOpacity = 0.35;
    self.exitImmersiveButton.layer.shadowRadius = 12;
    self.exitImmersiveButton.layer.shadowOffset = CGSizeMake(0, 3);
    self.exitImmersiveButton.accessibilityLabel =
        NSLocalizedString(@"退出沉浸", nil);
    self.exitImmersiveButton.hidden = YES;
    [self.exitImmersiveButton addTarget:self action:@selector(exitImmersive)
                       forControlEvents:UIControlEventTouchUpInside];
    [self.view addSubview:self.exitImmersiveButton];
    // v3.6 LAN status pill: visible over any page while hosting /
    // joining / connected (zero page changes needed); tap opens
    // the experimental LAN panel. Hidden when idle.
    self.lanPill = [UIButton buttonWithType:UIButtonTypeSystem];
    self.lanPill.titleLabel.font =
        [UIFont systemFontOfSize:13 weight:UIFontWeightSemibold];
    [self.lanPill setTitleColor:HSTextPrimary()
                       forState:UIControlStateNormal];
    self.lanPill.backgroundColor =
        [HSBgElevated() colorWithAlphaComponent:0.82];
    self.lanPill.layer.cornerRadius = 17;
    self.lanPill.layer.cornerCurve = kCACornerCurveContinuous;
    self.lanPill.layer.borderWidth = 0.8;
    self.lanPill.layer.borderColor = HSMint().CGColor;
    self.lanPill.layer.shadowColor = UIColor.blackColor.CGColor;
    self.lanPill.layer.shadowOpacity = 0.25;
    self.lanPill.layer.shadowRadius = 10;
    self.lanPill.layer.shadowOffset = CGSizeMake(0, 3);
    self.lanPill.hidden = YES;
    [self.lanPill addTarget:self action:@selector(presentLAN)
           forControlEvents:UIControlEventTouchUpInside];
    [self.view addSubview:self.lanPill];
    // Immersive exit, path 1 of 3: swipe up from the bottom edge.
    // (Path 2 is the system home gesture / app switcher, which iOS
    // owns; the home indicator auto-hides but stays reachable.)
    UIScreenEdgePanGestureRecognizer *edgeUp =
        [[UIScreenEdgePanGestureRecognizer alloc]
            initWithTarget:self action:@selector(immersiveEdgeSwipe:)];
    edgeUp.edges = UIRectEdgeBottom;
    edgeUp.name = @"shell.immersiveEdgeUp";
    [self.view addGestureRecognizer:edgeUp];
}
- (void)immersiveEdgeSwipe:(UIScreenEdgePanGestureRecognizer *)g {
    if ([self screenMode] != ScreenModeImmersive) return;
    if (g.state == UIGestureRecognizerStateChanged ||
        g.state == UIGestureRecognizerStateEnded) {
        if ([g translationInView:self.view].y < -48) {
            g.enabled = NO;
            g.enabled = YES; // cancel this gesture after firing once
            [self exitImmersive];
        }
    }
}
- (void)ensureToast {
    if (self.toastView) return;
    self.toastView = [[UIView alloc] init];
    HSInstallGlassBackground(self.toastView, 24,
                             UIBlurEffectStyleSystemMaterial);
    self.toastView.alpha = 0;
    self.toastView.userInteractionEnabled = NO;
    self.toastIcon = [[UIImageView alloc] init];
    self.toastIcon.contentMode = UIViewContentModeCenter;
    [self.toastView addSubview:self.toastIcon];
    self.toastLabel = HSLabel(@"", 14, UIFontWeightMedium, HSTextPrimary());
    self.toastLabel.textAlignment = NSTextAlignmentCenter;
    [self.toastView addSubview:self.toastLabel];
    [self.view addSubview:self.toastView];
}
- (void)ensureFindBar {
    if (self.findBar) return;
    self.findBar = [[UIView alloc] init];
    HSInstallGlassBackground(self.findBar, 24,
                             UIBlurEffectStyleSystemMaterial);
    self.findBar.hidden = YES;
    self.findField = [[UITextField alloc] init];
    self.findField.placeholder = NSLocalizedString(@"查找页内文字", nil);
    self.findField.textColor = HSTextPrimary();
    self.findField.tintColor = HSMint();
    self.findField.returnKeyType = UIReturnKeySearch;
    self.findField.clearButtonMode = UITextFieldViewModeWhileEditing;
    self.findField.font = [UIFont systemFontOfSize:15];
    [self.findField addTarget:self action:@selector(findNext)
             forControlEvents:UIControlEventEditingDidEndOnExit];
    [self.findBar addSubview:self.findField];
    NSArray<NSArray<NSString *> *> *findButtons = @[
        @[@"chevron.up", @"findPrev"], @[@"chevron.down", @"findNext"],
        @[@"xmark", @"hideFindBar"],
    ];
    for (NSInteger i = 0; i < (NSInteger)findButtons.count; i++) {
        UIButton *b = [UIButton buttonWithType:UIButtonTypeSystem];
        [b setImage:HSSymbol(findButtons[i][0], 16, HSTextPrimary())
           forState:UIControlStateNormal];
        b.tag = 200 + i;
        [b addTarget:self action:NSSelectorFromString(findButtons[i][1])
            forControlEvents:UIControlEventTouchUpInside];
        [self.findBar addSubview:b];
    }
    [self.view addSubview:self.findBar];
}
- (void)layoutChrome {
    [self layoutSuspendedBar];
    CGRect safe = [self dockSafeRect];
    self.progressBar.frame = CGRectMake(0, safe.origin.y,
                                        self.view.bounds.size.width, 3);
    [self layoutToast];
    CGFloat pillW = MIN(self.view.bounds.size.width * 0.7, 320);
    self.domainPill.frame = CGRectMake((self.view.bounds.size.width - pillW) / 2,
                                       safe.origin.y + 10, pillW, 24);
    if (self.lanPill && !self.lanPill.hidden) {
        CGSize fit = [self.lanPill sizeThatFits:
            CGSizeMake(self.view.bounds.size.width - 32, 34)];
        CGFloat lanW = MIN(fit.width + 28,
                           self.view.bounds.size.width - 32);
        self.lanPill.frame = CGRectMake(
            self.view.bounds.size.width - 16 - lanW,
            safe.origin.y + safe.size.height - 34 - 16, lanW, 34);
    }
    CGFloat findW = MIN(self.view.bounds.size.width - 32, 520);
    self.findBar.frame = CGRectMake((self.view.bounds.size.width - findW) / 2,
                                    safe.origin.y + 10, findW, 48);
    self.findField.frame = CGRectMake(14, 6, findW - 14 - 44 * 3, 36);
    for (NSInteger i = 0; i < 3; i++) {
        UIView *b = [self.findBar viewWithTag:200 + i];
        b.frame = CGRectMake(findW - 44 * (3 - i), 2, 44, 44);
    }
    if (self.errorCard) {
        CGFloat w = MIN(self.view.bounds.size.width - 48, 360);
        CGSize fit = [self.errorCard sizeThatFits:CGSizeMake(w, CGFLOAT_MAX)];
        self.errorCard.frame = CGRectMake((self.view.bounds.size.width - w) / 2,
            (self.view.bounds.size.height - fit.height) / 2, w, fit.height);
    }
    // Scrim only when white status text sits over full-screen content.
    BOOL showScrim = [self screenMode] == ScreenModeFullStatus &&
                     !_statusBarDarkContent;
    self.statusScrim.hidden = !showScrim;
    if (showScrim) {
        CGFloat scrimH = self.view.safeAreaInsets.top + 28;
        self.statusScrim.frame = CGRectMake(0, 0,
            self.view.bounds.size.width, scrimH);
        self.statusScrim.layer.sublayers.firstObject.frame =
            self.statusScrim.bounds;
    }
    // Exit-immersive button beside the expanded capsule.
    BOOL showExit = [self screenMode] == ScreenModeImmersive &&
                    self.dockState == DockStateExpanded && !self.videoFullscreen;
    self.exitImmersiveButton.hidden = !showExit;
    if (showExit && self.dockCapsule) {
        CGFloat bw = 104, bh = 44;
        CGRect capsule = self.dockCapsule.frame;
        CGFloat bx = [self dockOnLeft]
            ? CGRectGetMaxX(capsule) + 12
            : CGRectGetMinX(capsule) - 12 - bw;
        CGFloat by = HSClamp(CGRectGetMidY(capsule) - bh / 2,
                             safe.origin.y + 8,
                             safe.origin.y + safe.size.height - bh - 8);
        self.exitImmersiveButton.frame = CGRectMake(bx, by, bw, bh);
    }
}
- (void)layoutToast {
    if (!self.toastView) return;
    CGFloat maxW = MIN(self.view.bounds.size.width * 0.86, 560);
    CGSize textSize = [self.toastLabel sizeThatFits:CGSizeMake(maxW - 64, CGFLOAT_MAX)];
    CGFloat w = MIN(maxW, textSize.width + 64);
    CGFloat h = MAX(44, textSize.height + 24);
    CGRect safe = [self dockSafeRect];
    CGFloat bottom = safe.origin.y + safe.size.height - 24;
    if (self.suspendedBar && !self.suspendedBar.hidden)
        bottom = MIN(bottom, CGRectGetMinY(self.suspendedBar.frame) - 12);
    if (_keyboardHeight > 0) {
        bottom = MIN(bottom, self.view.bounds.size.height - _keyboardHeight - 16);
    }
    self.toastView.frame = CGRectMake((self.view.bounds.size.width - w) / 2,
                                      bottom - h, w, h);
    self.toastIcon.frame = CGRectMake(12, (h - 20) / 2, 20, 20);
    self.toastLabel.frame = CGRectMake(38, 6, w - 50, h - 12);
}
- (void)showToast:(NSString *)text { [self showToast:text success:NO]; }
- (void)showToast:(NSString *)text success:(BOOL)success {
    NSString *capped = HSTruncateComposed(text ?: @"", 500);
    dispatch_async(dispatch_get_main_queue(), ^{
        // Bounded queue: a page spamming toasts drops the oldest
        // pending ones instead of piling up UIAlert-scale work.
        while (_toastQueue.count >= 8) [_toastQueue removeObjectAtIndex:0];
        [_toastQueue addObject:@{@"text": capped, @"success": @(success)}];
        if (!_toastShowing) [self showNextToast];
    });
}
- (void)showNextToast {
    if (_toastQueue.count == 0) { _toastShowing = NO; return; }
    [self ensureToast];
    _toastShowing = YES;
    NSDictionary *item = _toastQueue.firstObject;
    [_toastQueue removeObjectAtIndex:0];
    BOOL success = [item[@"success"] boolValue];
    self.toastLabel.text = item[@"text"];
    UIAccessibilityPostNotification(
        UIAccessibilityAnnouncementNotification, item[@"text"]);
    self.toastIcon.image = HSSymbol(success ? @"checkmark.circle.fill" : @"info.circle",
                                    18, success ? HSMint() : HSCream());
    [self layoutToast];
    [self.view bringSubviewToFront:self.toastView];
    UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, item[@"text"]);
    CGAffineTransform slide = UIAccessibilityIsReduceMotionEnabled()
        ? CGAffineTransformIdentity : CGAffineTransformMakeTranslation(0, 12);
    self.toastView.transform = slide;
    [UIView animateWithDuration:0.25 animations:^{
        self.toastView.alpha = 1;
        self.toastView.transform = CGAffineTransformIdentity;
    } completion:^(BOOL finished) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(2.2 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            [UIView animateWithDuration:0.4 animations:^{
                self.toastView.alpha = 0;
            } completion:^(BOOL done) {
                [self showNextToast];
            }];
        });
    }];
}
- (void)showDomainPill:(NSString *)text {
    self.domainPill.text = text;
    [self layoutChrome];
    [self.view bringSubviewToFront:self.domainPill];
    [UIView animateWithDuration:0.25 animations:^{ self.domainPill.alpha = 1; }];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(2.4 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        [UIView animateWithDuration:0.4 animations:^{ self.domainPill.alpha = 0; }];
    });
}
- (void)showErrorCardWithTitle:(NSString *)title message:(NSString *)message {
    [self hideErrorCard];
    UIView *card = [[UIView alloc] init];
    HSInstallGlassBackground(card, 24, UIBlurEffectStyleSystemMaterial);
    card.layer.borderWidth = 1;
    card.layer.borderColor = [HSDanger() colorWithAlphaComponent:0.5].CGColor;
    UILabel *titleLabel = HSLabel(title, 17, UIFontWeightSemibold, HSTextPrimary());
    titleLabel.frame = CGRectMake(20, 18, 320, 24);
    titleLabel.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [card addSubview:titleLabel];
    UILabel *msg = HSLabel(message, 14, UIFontWeightRegular, HSTextSecondary());
    msg.frame = CGRectMake(20, 48, 320, 66);
    msg.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [card addSubview:msg];
    NSArray<NSArray<NSString *> *> *actions = @[
        @[NSLocalizedString(@"重试", nil), @"errorRetry"], @[NSLocalizedString(@"回站点首页", nil), @"errorHome"], @[NSLocalizedString(@"关闭", nil), @"hideErrorCard"],
    ];
    for (NSInteger i = 0; i < (NSInteger)actions.count; i++) {
        UIButton *b = [UIButton buttonWithType:UIButtonTypeSystem];
        [b setTitle:actions[i][0] forState:UIControlStateNormal];
        [b setTitleColor:i == 0 ? HSCreamInk() : HSTextPrimary()
                forState:UIControlStateNormal];
        b.titleLabel.font = [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold];
        b.backgroundColor = i == 0 ? HSCream() : HSCard();
        b.layer.cornerRadius = 18;
        b.frame = CGRectMake(20 + i * 108, 124, 100, 44);
        b.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                             UIViewAutoresizingFlexibleLeftMargin;
        [b addTarget:self action:NSSelectorFromString(actions[i][1])
            forControlEvents:UIControlEventTouchUpInside];
        [card addSubview:b];
    }
    card.frame = CGRectMake(0, 0, 360, 188);
    self.errorCard = card;
    [self.view addSubview:card];
    [self layoutChrome];
    [self bringChromeToFront];
}
- (void)hideErrorCard {
    [self.errorCard removeFromSuperview];
    self.errorCard = nil;
}
- (void)errorRetry {
    _contentTerminateCount = 0;
    _terminateCircuitOpen = NO;
    [self hideErrorCard];
    [self reloadCurrentPage];
}
- (void)errorHome {
    _contentTerminateCount = 0;
    _terminateCircuitOpen = NO;
    [self hideErrorCard];
    [self goHome];
}
- (void)showFindBar {
    if (HSOSAtLeast(16, 0)) {
        id interaction = [self.webView valueForKey:@"findInteraction"];
        if (interaction) {
            void (*present)(id, SEL, BOOL) = (void (*)(id, SEL, BOOL))(void *)objc_msgSend;
            present(interaction,
                    @selector(presentFindNavigatorShowingReplace:), NO);
            return;
        }
    }
    [self ensureFindBar];
    self.findBar.hidden = NO;
    [self layoutChrome];
    [self bringChromeToFront];
    [self.findField becomeFirstResponder];
}
- (void)hideFindBar {
    self.findBar.hidden = YES;
    [self.findField resignFirstResponder];
    [self.webView evaluateJavaScript:
        @"window.getSelection&&window.getSelection().removeAllRanges();"
                   completionHandler:nil];
}
- (void)findInPage:(BOOL)forward {
    NSString *text = self.findField.text ?: @"";
    if (text.length == 0) return;
    NSString *escaped = [text stringByReplacingOccurrencesOfString:@"\\" withString:@"\\\\"];
    escaped = [escaped stringByReplacingOccurrencesOfString:@"'" withString:@"\\'"];
    NSString *js = [NSString stringWithFormat:
        @"window.find('%@',false,%@,true,false,true,false)",
        escaped, forward ? @"false" : @"true"];
    [self.webView evaluateJavaScript:js completionHandler:^(id result, NSError *error) {
        if ([result isKindOfClass:NSNumber.class] && ![result boolValue]) {
            [self showToast:NSLocalizedString(@"没找到", nil)];
        }
    }];
}
- (void)findNext { [self findInPage:YES]; }
- (void)findPrev { [self findInPage:NO]; }

#pragma mark Modal queue (JS dialogs never hang)

- (UIViewController *)topmostViewController {
    UIViewController *top = self;
    while (top.presentedViewController) top = top.presentedViewController;
    return top;
}
// Enqueue a presentation; the block receives a "done" callback it must
// invoke when its UI is dismissed, so queued dialogs run one at a time
// and every JS completion handler is eventually called.
//
// Entries are {present, cancel}: `cancel` (may be nil for pure
// informational alerts) completes whatever waits on this modal with
// cancel semantics if the entry is shed before presentation (memory
// warning). A nil cancel marks the entry droppable; a non-nil cancel
// marks it critical — shedding drops droppable entries first and
// only then cancels critical ones, newest first. Cancel must be
// idempotent-safe via the caller's own answered/finish guard, and
// must not present UI.
- (BOOL)enqueueModal:(void (^)(void (^done)(void)))present {
    return [self enqueueModal:present cancel:nil];
}
- (BOOL)enqueueModal:(void (^)(void (^done)(void)))present
              cancel:(void (^)(void))cancel {
    if (_modalQueue.count >= 16) return NO; // flood cap
    [_modalQueue addObject:@{
        @"present": [present copy],
        @"cancel": cancel ? (id)[cancel copy] : (id)NSNull.null,
    }];
    [self pumpModalQueue];
    return YES;
}
// Memory-warning shed: keep at most 4 queued modals. Droppable
// (informational) entries go first; critical entries are removed
// only if still over the cap, and each removed critical entry's
// cancel block runs exactly once after the queue mutation, so
// JS/permission/DevPush/auth completions always fire.
- (void)shedModalQueueForMemoryWarning {
    if (_modalQueue.count <= 4) return;
    for (NSInteger i = (NSInteger)_modalQueue.count - 1;
         i >= 0 && _modalQueue.count > 4; i--) {
        if ([_modalQueue[(NSUInteger)i][@"cancel"]
                isKindOfClass:NSNull.class])
            [_modalQueue removeObjectAtIndex:(NSUInteger)i];
    }
    NSMutableArray<void (^)(void)> *cancels = [NSMutableArray array];
    while (_modalQueue.count > 4) {
        NSDictionary *entry = _modalQueue.lastObject;
        [_modalQueue removeLastObject];
        id cancel = entry[@"cancel"];
        if (cancel && cancel != NSNull.null) [cancels addObject:cancel];
    }
    for (void (^cancel)(void) in cancels) cancel();
}
- (void)pumpModalQueue {
    if (_modalBusy || _modalQueue.count == 0) return;
    UIViewController *top = [self topmostViewController];
    if ([top isKindOfClass:UIAlertController.class] || top.isBeingPresented ||
        top.isBeingDismissed) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(0.3 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{ [self pumpModalQueue]; });
        return;
    }
    _modalBusy = YES;
    NSDictionary *entry = _modalQueue.firstObject;
    void (^present)(void (^)(void)) =
        (void (^)(void (^)(void)))entry[@"present"];
    [_modalQueue removeObjectAtIndex:0];
    __weak typeof(self) weakSelf = self;
    __block BOOL doneCalled = NO;
    present(^{
        if (doneCalled) return;
        doneCalled = YES;
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        self2->_modalBusy = NO;
        [self2 pumpModalQueue];
    });
}
- (void)presentAlertQueued:(UIAlertController *)alert {
    [self presentAlertQueued:alert onCancel:nil];
}
// onCancel (guarded/idempotent at the caller) completes whatever
// waits on this alert — auth challenge, clipboard JS callback —
// when the alert never gets answered: queue full, memory-warning
// shed, no window, or dismissal without an action. Pure
// informational alerts pass nil and stay droppable.
- (void)presentAlertQueued:(UIAlertController *)alert
                  onCancel:(void (^)(void))onCancel {
    // Truncate runaway titles/messages from any caller.
    if (alert.title.length > 200)
        alert.title = HSTruncateComposed(alert.title, 200);
    if (alert.message.length > 4000)
        alert.message = HSTruncateComposed(alert.message, 4000);
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        UIViewController *top = [self topmostViewController];
        if (!top.view.window) {
            if (onCancel) onCancel();
            done();
            return;
        }
        [top presentViewController:alert animated:YES completion:nil];
        // Poll for dismissal as a safety net, capped so a stuck
        // alert cannot wedge the modal queue forever.
        __block NSInteger ticks = 0;
        __block NSTimer *timer = [NSTimer scheduledTimerWithTimeInterval:0.3
            repeats:YES block:^(NSTimer *t) {
                ticks++;
                if ((!alert.presentingViewController &&
                     !alert.isBeingPresented) || ticks > 600) {
                    [t invalidate];
                    if (ticks > 600)
                        [alert dismissViewControllerAnimated:YES
                                                  completion:nil];
                    // No-op if an action already answered (caller
                    // guard); otherwise this is the cancel path.
                    if (onCancel) onCancel();
                    done();
                }
            }];
        (void)timer;
    } cancel:onCancel];
    if (!queued && onCancel) onCancel(); // flood cap: never hang
}
// Import confirmation modals (permission / undeclared / entry /
// backup-restore) go through the modal queue like every other
// alert: presenting directly while another modal is up fails
// silently in UIKit and the import thread then wedged on its
// 180s semaphore. Queued presentation waits its turn; cancel
// fires exactly the caller's semaphore release when the modal
// can never be shown (no window / background / queue flood /
// dismissed without an action), so the wait always ends.
- (void)presentImportModalQueued:(UIViewController *)modal
                       presenter:(UIViewController *)presenter
                          cancel:(void (^)(void))cancel {
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        UIViewController *top = presenter.view.window
            ? presenter : [self topmostViewController];
        if (!top.view.window ||
            UIApplication.sharedApplication.applicationState !=
                UIApplicationStateActive) {
            if (cancel) cancel();
            done();
            return;
        }
        if ([modal isKindOfClass:UIAlertController.class] &&
            ((UIAlertController *)modal).preferredStyle ==
                UIAlertControllerStyleActionSheet) {
            modal.popoverPresentationController.sourceView = top.view;
            modal.popoverPresentationController.sourceRect =
                CGRectMake(top.view.bounds.size.width / 2,
                           top.view.bounds.size.height / 2, 1, 1);
        }
        [top presentViewController:modal animated:YES completion:nil];
        __block NSInteger ticks = 0;
        __block NSTimer *timer = [NSTimer
            scheduledTimerWithTimeInterval:0.3 repeats:YES
            block:^(NSTimer *tm) {
                ticks++;
                if ((!modal.presentingViewController &&
                     !modal.isBeingPresented) || ticks > 600) {
                    [tm invalidate];
                    if (ticks > 600)
                        [modal dismissViewControllerAnimated:YES
                                                  completion:nil];
                    if (cancel) cancel();
                    done();
                }
            }];
        (void)timer;
    } cancel:cancel];
    if (!queued && cancel) cancel();
}
- (void)showAlertWithTitle:(NSString *)title message:(NSString *)message {
    title = HSTruncateComposed(title ?: @"", 200);
    message = HSTruncateComposed(message ?: @"", 4000);
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:title
                                                                   message:message
                                                            preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"好", nil)
                                              style:UIAlertActionStyleDefault handler:nil]];
    [self presentAlertQueued:alert];
}

#pragma mark Update self-check (v3.6.1)

// 国内便利更新竞速：镜像优先交错启动（0.3s 间隔叠加），失败的
// 线路不阻塞其余线路；首个有效答案后宽限收集慢线路取最高版本
// （防 CDN 缓存滞后漏报；旧参数交错链 4.2s > 宽限 1.2s，滞后
// 镜像先答「已最新」时源站尚未发出）。「已最新」结论须等全部
// 线路落定（6s 封顶）。整轮全失败弱网退避重试
// 一轮；仍失败回 7 天内离线缓存（标 stale，中文说明）。首启
// 竞速即测速：最快线路记为优选，下次优先。Silent 只弹新版
// 提醒；Manual 如实报最新/失败/上次结果。Waiters 共用一轮竞速。
- (void)startUpdateRaceRound:(NSUInteger)round
              currentVersion:(NSString *)currentVersion {
    _updateRaceRound = round;
    _updateRaceCurrent = currentVersion;
    _updateRaceResults = [NSMutableArray array];
    _updateRaceGraceArmed = NO;
    _updateRaceStartedAt = NSDate.date.timeIntervalSince1970;
    NSArray<NSDictionary *> *sources = HSUpdateCheckSources();
    _updateRacePending = sources.count;
    NSUInteger generation = ++_updateRaceGeneration;
    for (NSUInteger i = 0; i < sources.count; i++) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                (int64_t)(i * 0.3 * NSEC_PER_SEC)),
                dispatch_get_main_queue(), ^{
            if (generation != _updateRaceGeneration
                    || !_updateCheckInProgress) return;
            // 全部线路都发出：宽限收集最高版本，已最新结论
            // 等全落定，滞后镜像藏不住源站的新版。
            [self fetchUpdateCheckSource:i
                          currentVersion:currentVersion];
        });
    }
    // 硬截止：竞速不无限拖（单源 8s 超时 + 交错 + 宽限）
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
            (int64_t)(20 * NSEC_PER_SEC)),
            dispatch_get_main_queue(), ^{
        if (generation == _updateRaceGeneration
                && _updateCheckInProgress) {
            [self settleUpdateRace];
        }
    });
}

- (void)settleUpdateRace {
    if (_updateRaceResults.count) {
        [self finishUpdateRaceStale:NO];
        return;
    }
    if (_updateRaceRound == 0) {
        // 弱网重试：退避后整轮再来一次
        NSString *current = _updateRaceCurrent;
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                (int64_t)(0.7 * NSEC_PER_SEC)),
                dispatch_get_main_queue(), ^{
            if (_updateCheckInProgress) {
                [self startUpdateRaceRound:1
                            currentVersion:current];
            }
        });
        return;
    }
    // 离线缓存回退（7 天内）：断网也能提醒已知新版
    NSUserDefaults *defs = NSUserDefaults.standardUserDefaults;
    NSString *cached = [defs stringForKey:kHSUpdateCacheCandidate];
    NSTimeInterval at = [defs doubleForKey:kHSUpdateCacheAt];
    NSTimeInterval cacheAge = NSDate.date.timeIntervalSince1970 - at;
    if (cached.length && HSVersionComponents(cached)
            && cacheAge >= 0 && cacheAge <= 7 * 24 * 3600) {
        _updateRaceResults = [NSMutableArray arrayWithObject:@{
            @"candidate": cached,
            @"tag": [defs stringForKey:kHSUpdateCacheTag] ?: @"",
            @"releaseURL": [defs stringForKey:kHSUpdateCacheURL]
                ?: kHSGitHubLatestReleaseURL,
            @"name": @"cache", @"ms": @0,
        }];
        [self finishUpdateRaceStale:YES];
        return;
    }
    [self finishUpdateRaceStale:NO];
}

- (void)finishUpdateCheckWithData:(NSData *)data
                         response:(NSURLResponse *)response
                            error:(NSError *)error
                      sourceIndex:(NSUInteger)sourceIndex
                   currentVersion:(NSString *)currentVersion {
    NSArray<NSDictionary *> *sources = HSUpdateCheckSources();
    NSDictionary *source = sourceIndex < sources.count
        ? sources[sourceIndex] : nil;
    NSString *tag = nil;
    NSString *candidate = nil;
    NSString *releaseURL = kHSGitHubLatestReleaseURL;
    BOOL parsed = NO;
    NSInteger status = [response isKindOfClass:NSHTTPURLResponse.class]
        ? ((NSHTTPURLResponse *)response).statusCode : 0;
    if (!error && data.length && data.length <= 1024 * 1024 && status >= 200 && status < 300) {
        if ([source[@"kind"] isEqualToString:@"version"]) {
            NSDictionary *info = HSUpdateInfoFromVersionJSONData(data);
            if (info) {
                tag = info[@"tag"];
                candidate = info[@"candidate"];
                releaseURL = info[@"releaseURL"];
                parsed = YES;
            }
        } else {
            id json = HSParseJSONData(data);
            if ([json isKindOfClass:NSDictionary.class]) {
                NSDictionary *release = (NSDictionary *)json;
                tag = HSStringValue(release[@"tag_name"], 64);
                candidate = HSIOSVersionFromReleaseAssets(release[@"assets"]);
                if (!candidate && tag) {
                    NSString *stripped = ([tag hasPrefix:@"v"] ||
                                          [tag hasPrefix:@"V"])
                        ? [tag substringFromIndex:1] : tag;
                    if (HSVersionComponents(stripped)) candidate = stripped;
                }
                NSString *htmlURL = HSStringValue(release[@"html_url"], 512);
                if ([htmlURL hasPrefix:@"https://github.com/"])
                    releaseURL = htmlURL;
                parsed = tag.length > 0 && candidate.length > 0;
            }
        }
    }
    if (_updateRacePending > 0) _updateRacePending--;
    if (parsed && candidate.length) {
        [_updateRaceResults addObject:@{
            @"candidate": candidate, @"tag": tag ?: @"",
            @"releaseURL": releaseURL ?: kHSGitHubLatestReleaseURL,
            @"name": source[@"name"] ?: @"?",
            @"ms": @((long long)(NSDate.date.timeIntervalSince1970
                    * 1000)),
        }];
        if (!_updateRaceGraceArmed) {
            _updateRaceGraceArmed = YES;
            NSUInteger generation = _updateRaceGeneration;
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                    (int64_t)(2.8 * NSEC_PER_SEC)),
                    dispatch_get_main_queue(), ^{
                if (generation != _updateRaceGeneration
                        || !_updateCheckInProgress) return;
                // 最高版本仍不高于当前 = 「已最新」结论：等全部
                // 线路落定再下结论，6s 封顶防慢源无限拖。
                NSDictionary *best = nil;
                for (NSDictionary *r in _updateRaceResults) {
                    if (!best || HSCompareVersions(r[@"candidate"],
                            best[@"candidate"]) == NSOrderedDescending)
                        best = r;
                }
                BOOL hasUpdate = best && HSCompareVersions(
                    best[@"candidate"], _updateRaceCurrent ?: @"")
                    == NSOrderedDescending;
                NSTimeInterval elapsed =
                    NSDate.date.timeIntervalSince1970
                    - _updateRaceStartedAt;
                if (!hasUpdate && _updateRacePending > 0
                        && elapsed < 6) {
                    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                            (int64_t)((6 - elapsed) * NSEC_PER_SEC)),
                            dispatch_get_main_queue(), ^{
                        if (generation == _updateRaceGeneration
                                && _updateCheckInProgress) {
                            [self settleUpdateRace];
                        }
                    });
                    return;
                }
                [self settleUpdateRace];
            });
        }
    } else {
        HSLog(@"update check route %@ failed (status %ld, error %@), "
              @"other routes continue",
              source[@"name"] ?: @"?", (long)status,
              error.localizedDescription ?: @"parse");
    }
    if (_updateRacePending == 0) [self settleUpdateRace];
}

- (void)finishUpdateRaceStale:(BOOL)stale {
    if (!_updateCheckInProgress) return;
    // Cap hit with routes still outstanding: the verdict is
    // partial and must not claim "up to date" (a lagging mirror
    // could be hiding the update a slow route would show).
    BOOL partial = !stale && _updateRacePending > 0;
    _updateRaceGeneration++; // 作废在途竞速回调
    NSArray<NSDictionary *> *waiters = [_updateCheckWaiters copy];
    [_updateCheckWaiters removeAllObjects];
    _updateCheckInProgress = NO;
    BOOL anyManual = NO;
    for (NSDictionary *waiter in waiters) {
        if ([waiter[@"manual"] boolValue]) anyManual = YES;
        id completion = waiter[@"completion"];
        if (completion && completion != NSNull.null)
            ((void (^)(void))completion)();
    }
    NSString *currentVersion = _updateRaceCurrent ?: @"";
    NSDictionary *best = nil;
    for (NSDictionary *r in _updateRaceResults) {
        if (!best || HSCompareVersions(r[@"candidate"],
                best[@"candidate"]) == NSOrderedDescending) {
            best = r;
        }
    }
    BOOL ok = best && HSVersionComponents(currentVersion) != nil;
    if (!ok) {
        HSLog(@"update check failed on all routes (round %lu)",
              (unsigned long)_updateRaceRound);
        if (anyManual) {
            UIAlertController *alert = [UIAlertController
                alertControllerWithTitle:NSLocalizedString(@"检查更新", nil)
                                 message:NSLocalizedString(@"检查更新失败，请检查网络后重试", nil)
                          preferredStyle:UIAlertControllerStyleAlert];
            [alert addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"好", nil)
                          style:UIAlertActionStyleDefault handler:nil]];
            [self presentAlertQueued:alert];
        }
        return;
    }
    NSString *candidate = best[@"candidate"];
    NSString *tag = best[@"tag"];
    NSString *releaseURL = best[@"releaseURL"];
    if (!stale && !partial) {
        // 成功落盘：离线缓存 + 优选线路（首启测速记忆）；
        // partial 结论不落盘冒充已确认的最新版本
        NSUserDefaults *defs = NSUserDefaults.standardUserDefaults;
        NSTimeInterval now = NSDate.date.timeIntervalSince1970;
        [defs setObject:candidate forKey:kHSUpdateCacheCandidate];
        [defs setObject:tag ?: @"" forKey:kHSUpdateCacheTag];
        [defs setObject:releaseURL ?: kHSGitHubLatestReleaseURL
                 forKey:kHSUpdateCacheURL];
        [defs setDouble:now forKey:kHSUpdateCacheAt];
        // 优选线路 = 最快到达的有效线路（首个结果），非最高版本者
        NSString *route = _updateRaceResults.firstObject[@"name"];
        if (route.length && ![route isEqualToString:@"cache"]
                && ![route isEqualToString:@"other"]) {
            NSString *pref = [defs stringForKey:kHSNetPrefHost];
            NSTimeInterval prefAt = [defs doubleForKey:kHSNetPrefAt];
            if (!pref.length || now - prefAt < 0
                    || now - prefAt > 7 * 24 * 3600
                    || [pref isEqualToString:route]) {
                [defs setObject:route forKey:kHSNetPrefHost];
                [defs setDouble:now forKey:kHSNetPrefAt];
            }
        }
    }
    BOOL hasUpdate = HSCompareVersions(candidate, currentVersion)
        == NSOrderedDescending;
    HSLog(@"update check: current %@, latest %@ (tag %@, via %@%@)%@",
          currentVersion, candidate, tag, best[@"name"] ?: @"?",
          stale ? @", stale cache" : @"",
          hasUpdate ? @" -- update available" : @"");
    if (!hasUpdate) {
        if (anyManual) {
            UIAlertController *alert = [UIAlertController
                alertControllerWithTitle:NSLocalizedString(@"检查更新", nil)
                                 message:[NSString stringWithFormat:
                    stale ? NSLocalizedString(@"网络暂时不通，按上次检查结果：已是最新版本（%@）", nil)
                          : partial
                          ? NSLocalizedString(@"暂未发现更新（部分线路未响应，当前 %@）", nil)
                          : NSLocalizedString(@"已是最新版本（%@）", nil),
                    currentVersion]
                          preferredStyle:UIAlertControllerStyleAlert];
            [alert addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"好", nil)
                          style:UIAlertActionStyleDefault handler:nil]];
            [self presentAlertQueued:alert];
        }
        return;
    }
    NSString *ignored = [NSUserDefaults.standardUserDefaults
        stringForKey:kUpdateIgnoredTag];
    if (!anyManual && [ignored isEqualToString:tag]) return;
    // 「稍后」snooze：同一版本当日不再弹（手动检查不受限）。
    if (!anyManual) {
        NSUserDefaults *defs = NSUserDefaults.standardUserDefaults;
        NSString *snoozedTag = [defs stringForKey:kUpdateSnoozedTag];
        NSString *snoozedDay = [defs stringForKey:kUpdateSnoozedDay];
        NSDateFormatter *dayFmt = [[NSDateFormatter alloc] init];
        dayFmt.dateFormat = @"yyyy-MM-dd";
        NSString *today = [dayFmt stringFromDate:NSDate.date];
        if ([snoozedTag isEqualToString:tag] &&
            [snoozedDay isEqualToString:today])
            return;
    }
    if (!anyManual && UIApplication.sharedApplication.applicationState
            != UIApplicationStateActive) return;
    if (!anyManual && [[self topmostViewController]
            isKindOfClass:UIDocumentPickerViewController.class]) return;
    NSString *updateMessage = [NSString stringWithFormat:
        NSLocalizedString(@"当前版本 %@，新版本 %@ 已发布。去 GitHub Release 页下载最新安装包，覆盖安装即可升级（数据保留）。", nil),
        currentVersion, candidate];
    if (stale) {
        // 离线缓存结果如实标注，不冒充实时检查。
        updateMessage = [updateMessage stringByAppendingString:
            NSLocalizedString(@"\n（网络暂时不通，以上为上次检查结果，可能不是最新。）", nil)];
    }
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
                NSLocalizedString(@"发现新版本 %@", nil), candidate]
                         message:updateMessage
                  preferredStyle:UIAlertControllerStyleAlert];
    __weak typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"去下载", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *action) {
        HSOpenExternalURLString(releaseURL, ^(BOOL ok) {
            if (!ok) {
                [weakSelf showAlertWithTitle:
                    NSLocalizedString(@"打开下载页失败", nil)
                    message:[NSString stringWithFormat:
                        NSLocalizedString(@"没能打开下载链接，请手动访问：%@", nil),
                        releaseURL ?: @""]];
            }
        });
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"不再提醒此版本", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *action) {
        [NSUserDefaults.standardUserDefaults setObject:tag
                                                forKey:kUpdateIgnoredTag];
        HSLog(@"update reminder ignored for tag %@", tag);
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"稍后", nil)
                  style:UIAlertActionStyleCancel
                handler:^(UIAlertAction *action) {
        NSUserDefaults *defs = NSUserDefaults.standardUserDefaults;
        NSDateFormatter *dayFmt = [[NSDateFormatter alloc] init];
        dayFmt.dateFormat = @"yyyy-MM-dd";
        [defs setObject:tag ?: @"" forKey:kUpdateSnoozedTag];
        [defs setObject:[dayFmt stringFromDate:NSDate.date]
                 forKey:kUpdateSnoozedDay];
        HSLog(@"update reminder snoozed for tag %@ (today)", tag);
    }]];
    [self presentAlertQueued:alert];
}

// Fetch one race source (8s timeout each; routes run in
// parallel staggered, so a dead route no longer serializes
// the whole check). Collection lives in
// finishUpdateCheckWithData:.
- (void)fetchUpdateCheckSource:(NSUInteger)sourceIndex
                currentVersion:(NSString *)currentVersion {
    NSArray<NSDictionary *> *sources = HSUpdateCheckSources();
    if (sourceIndex >= sources.count) return;
    NSDictionary *source = sources[sourceIndex];
    NSMutableURLRequest *request = [NSMutableURLRequest
        requestWithURL:[NSURL URLWithString:source[@"url"]]
           cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
       timeoutInterval:8];
    [request setValue:[NSString stringWithFormat:@"StarDock/%@ (iOS)",
                        currentVersion.length ? currentVersion : @"?"]
        forHTTPHeaderField:@"User-Agent"];
    [request setValue:[source[@"kind"] isEqualToString:@"github"]
            ? @"application/vnd.github+json" : @"application/json"
        forHTTPHeaderField:@"Accept"];
    NSUInteger generation = _updateRaceGeneration;
    __weak typeof(self) weakSelf = self;
    NSURLSessionDataTask *task = [NSURLSession.sharedSession
        dataTaskWithRequest:request
          completionHandler:^(NSData *data, NSURLResponse *response,
                              NSError *error) {
        dispatch_async(dispatch_get_main_queue(), ^{
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2 || generation != self2->_updateRaceGeneration
                    || !self2->_updateCheckInProgress) return;
            [self2 finishUpdateCheckWithData:data response:response
                                       error:error
                                 sourceIndex:sourceIndex
                              currentVersion:currentVersion];
        });
    }];
    [task resume];
}

// One shared in-flight race: concurrent callers (silent launch
// check + manual tap) join as waiters instead of double-fetching
// or double-alerting; completions fire once, when the race
// settles. Failure on every route is quiet for the silent path.
- (void)checkForUpdateManual:(BOOL)manual
                  completion:(void (^)(void))completion {
    if (!_updateCheckWaiters) _updateCheckWaiters = [NSMutableArray array];
    [_updateCheckWaiters addObject:@{
        @"manual": @(manual),
        @"completion": completion ? (id)[completion copy] : (id)NSNull.null,
    }];
    if (_updateCheckInProgress) return;
    _updateCheckInProgress = YES;
    NSString *current = NSBundle.mainBundle
        .infoDictionary[@"CFBundleShortVersionString"] ?: @"";
    [self startUpdateRaceRound:0 currentVersion:current];
}

#pragma mark KVO

- (void)observeValueForKeyPath:(NSString *)keyPath ofObject:(id)object
                        change:(NSDictionary *)change context:(void *)context {
    if (context != &HSMainKVOContext) {
        [super observeValueForKeyPath:keyPath ofObject:object
                               change:change context:context];
        return;
    }
    if ([keyPath isEqualToString:@"estimatedProgress"]) {
        double progress = self.webView.estimatedProgress;
        self.progressBar.progress = (float)progress;
        BOOL show = progress > 0.01 && progress < 0.999;
        // v3.4: KVO fires per progress tick; only animate alpha when
        // visibility actually flips.
        CGFloat target = show ? 1 : 0;
        if (fabs(self.progressBar.alpha - target) > 0.01 &&
            !self.progressBar.layer.animationKeys.count) {
            [UIView animateWithDuration:0.2 animations:^{
                self.progressBar.alpha = target;
            }];
        }
    } else if ([keyPath isEqualToString:@"canGoBack"] ||
               [keyPath isEqualToString:@"canGoForward"] ||
               [keyPath isEqualToString:@"loading"]) {
        [self updateDockButtons];
    } else if ([keyPath isEqualToString:@"contentOffset"]) {
        // Scrolling fades the dock immediately (auto mode) / collapses it.
        if (self.dockDragging || self.videoFullscreen) return;
        DockMode mode = [self dockMode];
        if (mode == DockModeAlways || self.guideShowing) return;
        if (self.dockState == DockStateExpanded) {
            [self dockCollapse];
        } else if (self.dockState == DockStateBright) {
            if (mode == DockModeHidden) {
                [self setDockState:DockStateAllHidden animated:YES];
            } else {
                [self setDockState:DockStateFaded animated:YES];
            }
        }
    }
}

#pragma mark Import engine （全解析）

- (NSString *)extractSiteTitle:(NSString *)indexPath {
    // v3.4: read at most 256KB (a multi-MB single-file app used to
    // be loaded whole just to find <title>).
    NSFileHandle *handle = [NSFileHandle fileHandleForReadingAtPath:indexPath];
    if (!handle) return nil;
    NSData *data = [handle readDataOfLength:256 * 1024];
    [handle closeFile];
    if (!data.length) return nil;
    NSString *html = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
    if (!html) html = [[NSString alloc] initWithData:data
                                           encoding:NSISOLatin1StringEncoding];
    if (!html) return nil;
    static NSRegularExpression *re;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        re = [NSRegularExpression
            regularExpressionWithPattern:@"<title[^>]*>([^<]{1,120})</title>"
                                 options:NSRegularExpressionCaseInsensitive
                                   error:nil];
    });
    NSTextCheckingResult *m = [re firstMatchInString:html options:0
                                               range:NSMakeRange(0, html.length)];
    if (!m || m.numberOfRanges < 2) return nil;
    NSString *title = [[html substringWithRange:[m rangeAtIndex:1]]
        stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    title = HSSanitizedDisplayString(title, 120);
    return title.length ? title : nil;
}
// Locate site root in staging. On multiple candidates, returns nil and
// fills candidatesOut with relative entry paths for the user to pick.
- (NSString *)locateSiteRootInStaging:(NSString *)staging
                           candidates:(NSArray<NSString *> **)candidatesOut
                                error:(NSError **)error {
    NSFileManager *fm = NSFileManager.defaultManager;
    // Backup package layout: profile.json + www/index.html
    NSString *backupWWW = [staging stringByAppendingPathComponent:@"www"];
    if ([fm fileExistsAtPath:[staging stringByAppendingPathComponent:@"profile.json"]] &&
        [fm fileExistsAtPath:[backupWWW stringByAppendingPathComponent:@"index.html"]]) {
        return backupWWW;
    }
    for (NSString *name in @[@"index.html", @"index.htm", @"Index.html", @"INDEX.HTML"]) {
        NSString *p = [staging stringByAppendingPathComponent:name];
        if ([fm fileExistsAtPath:p]) {
            if (![name isEqualToString:@"index.html"]) {
                [fm copyItemAtPath:p
                            toPath:[staging stringByAppendingPathComponent:@"index.html"]
                             error:nil];
            }
            return staging;
        }
    }
    // Common entry names at root.
    for (NSString *name in @[@"main.html", @"home.html", @"default.html", @"app.html"]) {
        NSString *p = [staging stringByAppendingPathComponent:name];
        if ([fm fileExistsAtPath:p]) {
            [fm copyItemAtPath:p
                        toPath:[staging stringByAppendingPathComponent:@"index.html"]
                         error:nil];
            return staging;
        }
    }
    // Subfolders containing index.html (any depth up to 3, shallowest wins).
    NSMutableArray<NSString *> *indexDirs = [NSMutableArray array];
    NSMutableArray<NSString *> *htmlFiles = [NSMutableArray array];
    NSDirectoryEnumerator *en = [fm enumeratorAtPath:staging];
    NSString *rel;
    long long scanned = 0;
    while ((rel = [en nextObject])) {
        if (++scanned > 60000) break;
        if ([rel hasPrefix:@"__MACOSX"] || [rel containsString:@"/.git/"] ||
            [rel hasPrefix:@".git/"]) {
            continue;
        }
        NSString *ext = rel.pathExtension.lowercaseString;
        if (![ext isEqualToString:@"html"] && ![ext isEqualToString:@"htm"]) continue;
        // Symlinks never become the site entry (extraction already
        // rejects them; this covers folder-import leftovers).
        struct stat st;
        NSString *full = [staging stringByAppendingPathComponent:rel];
        if (lstat(full.fileSystemRepresentation, &st) != 0 ||
            !S_ISREG(st.st_mode)) continue;
        if (htmlFiles.count < 1000) [htmlFiles addObject:rel];
        if ([rel.lastPathComponent.lowercaseString isEqualToString:@"index.html"] ||
            [rel.lastPathComponent.lowercaseString isEqualToString:@"index.htm"]) {
            if (indexDirs.count < 1000)
                [indexDirs addObject:rel.stringByDeletingLastPathComponent];
        }
    }
    if (indexDirs.count > 0) {
        // Shallowest directory depth.
        NSInteger minDepth = NSIntegerMax;
        for (NSString *dir in indexDirs) {
            NSInteger depth = dir.length ? (NSInteger)[dir componentsSeparatedByString:@"/"].count : 0;
            minDepth = MIN(minDepth, depth);
        }
        NSMutableArray<NSString *> *shallow = [NSMutableArray array];
        for (NSString *dir in indexDirs) {
            NSInteger depth = dir.length ? (NSInteger)[dir componentsSeparatedByString:@"/"].count : 0;
            if (depth == minDepth && ![shallow containsObject:dir]) [shallow addObject:dir];
        }
        if (shallow.count == 1) {
            NSString *root = shallow.firstObject.length
                ? [staging stringByAppendingPathComponent:shallow.firstObject] : staging;
            NSString *htm = [root stringByAppendingPathComponent:@"index.htm"];
            NSString *html = [root stringByAppendingPathComponent:@"index.html"];
            if (![fm fileExistsAtPath:html] && [fm fileExistsAtPath:htm]) {
                [fm copyItemAtPath:htm toPath:html error:nil];
            }
            return root;
        }
        if (candidatesOut) {
            NSMutableArray<NSString *> *cands = [NSMutableArray array];
            for (NSString *dir in shallow) {
                [cands addObject:[dir stringByAppendingPathComponent:@"index.html"]];
            }
            *candidatesOut = cands;
        }
        if (error) *error = ShellError(NSLocalizedString(@"包里有多个入口页，请选择一个作为站点入口。", nil));
        return nil;
    }
    if (htmlFiles.count == 1) {
        NSString *relPath = htmlFiles.firstObject;
        NSString *dir = [staging stringByAppendingPathComponent:
                         relPath.stringByDeletingLastPathComponent];
        NSString *src = [staging stringByAppendingPathComponent:relPath];
        NSString *dest = [dir stringByAppendingPathComponent:@"index.html"];
        if (![src isEqualToString:dest]) {
            [fm removeItemAtPath:dest error:nil];
            [fm copyItemAtPath:src toPath:dest error:nil];
        }
        return dir;
    }
    if (htmlFiles.count > 1) {
        if (candidatesOut) *candidatesOut = [htmlFiles copy];
        if (error) *error = ShellError(NSLocalizedString(@"包里没有 index.html，且有多个 .html 文件，请选择入口页。", nil));
        return nil;
    }
    if (error) *error = ShellError(
        NSLocalizedString(@"包里没有找到 index.html（也没有任何 .html 文件），导入已取消，原内容未动。", nil));
    return nil;
}
- (BOOL)copyDirectoryContents:(NSString *)src to:(NSString *)dst
                          job:(ImportJob *)job
                    totalFiles:(long long)totalFiles
                    totalBytes:(unsigned long long)totalBytes
                         done:(long long *)doneFiles
                    doneBytes:(unsigned long long *)doneBytes
                      skipped:(long long *)skipped
                        error:(NSError **)error {
    NSString *rootReal = [src stringByResolvingSymlinksInPath];
    return [self copyDirectoryContents:src to:dst job:job
                            totalFiles:totalFiles totalBytes:totalBytes
                                  done:doneFiles doneBytes:doneBytes
                               skipped:skipped rootReal:rootReal
                               visited:[NSMutableSet set] depth:0
                                 error:error];
}
// Folder import hardening: lstat (never follows links implicitly),
// symlink targets must stay inside the source root with a path-
// separator boundary ("/site" must not bless "/site-secret"),
// directory symlinks are never recursed into (ancestor loops),
// visited directory inodes and hard file/byte caps bound the copy
// even when the pre-scan stats were fooled.
- (BOOL)copyDirectoryContents:(NSString *)src to:(NSString *)dst
                          job:(ImportJob *)job
                    totalFiles:(long long)totalFiles
                    totalBytes:(unsigned long long)totalBytes
                         done:(long long *)doneFiles
                    doneBytes:(unsigned long long *)doneBytes
                      skipped:(long long *)skipped
                     rootReal:(NSString *)rootReal
                      visited:(NSMutableSet<NSString *> *)visited
                        depth:(NSInteger)depth
                        error:(NSError **)error {
    NSFileManager *fm = NSFileManager.defaultManager;
    if (depth > 32) {
        if (error) *error = ShellError(NSLocalizedString(@"文件夹层级太深，已取消导入。", nil));
        return NO;
    }
    struct stat srcStat;
    if (lstat(src.fileSystemRepresentation, &srcStat) == 0 &&
        S_ISDIR(srcStat.st_mode)) {
        NSString *inodeKey = [NSString stringWithFormat:@"%llu-%llu",
            (unsigned long long)srcStat.st_dev,
            (unsigned long long)srcStat.st_ino];
        if ([visited containsObject:inodeKey]) {
            if (skipped) (*skipped)++;
            return YES; // already copied through another path
        }
        [visited addObject:inodeKey];
    }
    [fm createDirectoryAtPath:dst withIntermediateDirectories:YES
                   attributes:nil error:nil];
    NSArray<NSString *> *entries = [fm contentsOfDirectoryAtPath:src error:error];
    if (!entries) return NO;
    for (NSString *entry in entries) {
        if (job.cancelled) {
            if (error) *error = ShellError(NSLocalizedString(@"已取消导入", nil));
            return NO;
        }
        if ((doneFiles && *doneFiles > 50000) ||
            (doneBytes && *doneBytes > 512ULL * 1024 * 1024)) {
            if (error) *error = ShellError(NSLocalizedString(@"文件夹文件太多或太大（上限 50000 个 / 512MB），已取消导入。", nil));
            return NO;
        }
        if (!HSPackageSafeRelativePath(entry)) {
            if (error) *error = ShellError([NSString stringWithFormat:
                NSLocalizedString(@"文件夹内有不安全文件名（%@），已取消导入。", nil), entry]);
            return NO;
        }
        if ([entry isEqualToString:@"__MACOSX"] || [entry isEqualToString:@".DS_Store"] ||
            [entry isEqualToString:@".git"]) {
            if (skipped) (*skipped)++;
            continue;
        }
        NSString *s = [src stringByAppendingPathComponent:entry];
        NSString *d = [dst stringByAppendingPathComponent:entry];
        struct stat st;
        if (lstat(s.fileSystemRepresentation, &st) != 0) {
            if (skipped) (*skipped)++;
            continue;
        }
        if (S_ISLNK(st.st_mode)) {
            NSString *resolved = [s stringByResolvingSymlinksInPath];
            BOOL inside = [resolved isEqualToString:rootReal] ||
                [resolved hasPrefix:[rootReal stringByAppendingString:@"/"]];
            struct stat targetStat;
            BOOL targetIsDir =
                stat(s.fileSystemRepresentation, &targetStat) == 0 &&
                S_ISDIR(targetStat.st_mode);
            if (!inside || targetIsDir) {
                // Escaping links and directory links (loop risk)
                // are skipped, never followed.
                if (skipped) (*skipped)++;
                continue;
            }
            st = targetStat; // in-tree file link: copy the content
            if (!S_ISREG(st.st_mode)) {
                if (skipped) (*skipped)++;
                continue;
            }
        }
        if (S_ISDIR(st.st_mode)) {
            if (![self copyDirectoryContents:s to:d job:job
                                  totalFiles:totalFiles totalBytes:totalBytes
                                        done:doneFiles doneBytes:doneBytes
                                     skipped:skipped rootReal:rootReal
                                     visited:visited depth:depth + 1
                                       error:error]) {
                return NO;
            }
        } else if (S_ISREG(st.st_mode)) {
            unsigned long long fileBytes = (unsigned long long)st.st_size;
            if (fileBytes > 256ULL * 1024 * 1024 ||
                (doneBytes &&
                 fileBytes > 512ULL * 1024 * 1024 - *doneBytes)) {
                if (error) *error = ShellError(NSLocalizedString(@"文件夹文件太多或太大（上限 50000 个 / 512MB，单文件 256MB），已取消导入。", nil));
                return NO;
            }
            [fm removeItemAtPath:d error:nil];
            if (![fm copyItemAtPath:s toPath:d error:error]) return NO;
            if (doneFiles) (*doneFiles)++;
            if (doneBytes) *doneBytes += fileBytes;
            if (job.progress && totalFiles > 0 && doneFiles && doneBytes) {
                double fraction = totalBytes > 0
                    ? (double)*doneBytes / (double)totalBytes
                    : (double)*doneFiles / (double)totalFiles;
                NSString *detail = [NSString stringWithFormat:
                    NSLocalizedString(@"已复制 %lld / %lld 个文件 · %@\n%@", nil),
                    *doneFiles, totalFiles, HSByteString(*doneBytes), entry];
                void (^progress)(double, NSString *) = job.progress;
                dispatch_async(dispatch_get_main_queue(), ^{
                    progress(MIN(fraction, 1.0), detail);
                });
            }
        } else {
            if (skipped) (*skipped)++; // FIFO/device/socket: never copy
        }
    }
    return YES;
}
// Ask user to pick an entry candidate; blocks the import thread on a
// semaphore while the alert is up. Returns chosen relative path or nil.
- (NSString *)askEntryCandidate:(NSArray<NSString *> *)candidates
                     presenter:(UIViewController *)presenter {
    __block NSString *chosen = nil;
    __block UIAlertController *shownAlert = nil;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);
    dispatch_async(dispatch_get_main_queue(), ^{
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"选择站点入口页", nil)
                             message:NSLocalizedString(@"包里有多个候选入口，选一个作为 index.html", nil)
                      preferredStyle:UIAlertControllerStyleActionSheet];
        NSArray<NSString *> *shown = candidates.count > 20
            ? [candidates subarrayWithRange:NSMakeRange(0, 20)] : candidates;
        for (NSString *cand in shown) {
            [alert addAction:[UIAlertAction actionWithTitle:cand
                                                      style:UIAlertActionStyleDefault
                                                    handler:^(UIAlertAction *a) {
                chosen = cand;
                dispatch_semaphore_signal(sem);
            }]];
        }
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消导入", nil)
                                                  style:UIAlertActionStyleCancel
                                                handler:^(UIAlertAction *a) {
            dispatch_semaphore_signal(sem);
        }]];
        shownAlert = alert;
        [self presentImportModalQueued:alert presenter:presenter
            cancel:^{ dispatch_semaphore_signal(sem); }];
    });
    // Bounded wait: a presentation that never lands (dismissed
    // presenter, backgrounding) must not wedge the import thread
    // and importInProgress forever.
    long wait = dispatch_semaphore_wait(
        sem, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(180 * NSEC_PER_SEC)));
    if (wait != 0) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [shownAlert dismissViewControllerAnimated:YES completion:nil];
        });
        return nil;
    }
    return chosen;
}
static UIButton *HSPrimaryButton(NSString *title, NSString *symbol);
static UIButton *HSGhostButton(NSString *title, NSString *symbol);
// Undeclared-permission confirmation for plain ZIP / bare HTML /
// folder / paste / share imports: states the default limits and
// that this is not a complete sandbox; nothing is swapped in
// until the user confirms. Blocks the import thread on a
// semaphore like askEntryCandidate; cannot-present = cancel.
- (BOOL)askUndeclaredImportConfirmation:(UIViewController *)presenter {
    __block BOOL confirmed = NO;
    __block UIAlertController *shownAlert = nil;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);
    dispatch_async(dispatch_get_main_queue(), ^{
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:
                NSLocalizedString(@"导入未声明权限的内容？", nil)
                             message:NSLocalizedString(@"此内容未按 .stardock 包声明权限（无 manifest，或未走包权限确认）。\n默认限制：可访问网络，并使用本配置隔离的本地存储（localStorage/cookie 等）；局域网联机、相机、麦克风、定位、剪贴板、下载、通知默认拒绝。\n这不是完整沙箱：网页代码仍可联网请求、保存数据、消耗资源并展示任意界面，权限确认不保证内容安全。只导入可信来源；需要敏感能力的内容应打包为 .stardock 并声明权限，导入时再逐项确认。", nil)
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"取消", nil)
                      style:UIAlertActionStyleCancel
                    handler:^(UIAlertAction *a) {
                        dispatch_semaphore_signal(sem);
                    }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"仍要导入", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
                        confirmed = YES;
                        dispatch_semaphore_signal(sem);
                    }]];
        shownAlert = alert;
        [self presentImportModalQueued:alert presenter:presenter
            cancel:^{ dispatch_semaphore_signal(sem); }];
    });
    long wait = dispatch_semaphore_wait(
        sem, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(180 * NSEC_PER_SEC)));
    if (wait != 0) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [shownAlert dismissViewControllerAnimated:YES completion:nil];
        });
        return NO;
    }
    return confirmed;
}
// .stardock import confirmation (v3.7): icon, name, version, author,
// declared permissions and the LAN badge, before anything is swapped
// in. Blocks the import thread on a semaphore like askEntryCandidate;
// returns YES only when the user taps 导入.
- (BOOL)askPackageImportConfirmation:(NSDictionary *)manifest
                             staging:(NSString *)staging
                           presenter:(UIViewController *)presenter {
    __block BOOL confirmed = NO;
    __block UIViewController *shownDialog = nil;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);
    dispatch_async(dispatch_get_main_queue(), ^{
        NSString *name = [manifest[@"name"] length]
            ? manifest[@"name"]
            : NSLocalizedString(@"未命名星坞包", nil);
        NSMutableArray<NSString *> *lines = [NSMutableArray array];
        if ([manifest[@"description"] length])
            [lines addObject:manifest[@"description"]];
        NSArray<NSString *> *permissions = manifest[@"permissions"] ?: @[];
        if (permissions.count) {
            NSMutableArray<NSString *> *names = [NSMutableArray array];
            for (NSString *perm in permissions)
                [names addObject:HSPackagePermissionDisplayName(perm)];
            [lines addObject:[NSString stringWithFormat:
                NSLocalizedString(@"申请权限：%@", nil),
                [names componentsJoinedByString:
                    NSLocalizedString(@"、", nil)]]];
        } else {
            [lines addObject:
                NSLocalizedString(@"申请权限：无", nil)];
        }
        NSArray<NSString *> *unknown =
            [manifest[@"unknownPermissions"] isKindOfClass:NSArray.class]
                ? manifest[@"unknownPermissions"] : @[];
        if (unknown.count) {
            NSMutableArray<NSString *> *safeUnknown = [NSMutableArray array];
            for (id perm in unknown) {
                NSString *clean = HSSanitizedDisplayString(perm, 48);
                if (clean.length) [safeUnknown addObject:clean];
            }
            if (safeUnknown.count)
                [lines addObject:[NSString stringWithFormat:
                    NSLocalizedString(@"未知权限（不会授予）：%@", nil),
                    [safeUnknown componentsJoinedByString:
                        NSLocalizedString(@"、", nil)]]];
        }
        id allowlistValue = manifest[@"networkAllowlist"];
        if ([allowlistValue isKindOfClass:NSArray.class]) {
            [lines addObject:[NSString stringWithFormat:
                NSLocalizedString(@"联网范围：仅 %@", nil),
                [(NSArray *)allowlistValue
                    componentsJoinedByString:@"、"]]];
        } else if ([permissions containsObject:@"network"]) {
            [lines addObject:NSLocalizedString(@"联网范围：可连接任意服务器（未声明域名白名单）。", nil)];
        }
        NSDictionary *reasons =
            [manifest[@"permissionReasons"]
                isKindOfClass:NSDictionary.class]
                ? manifest[@"permissionReasons"] : nil;
        for (NSString *perm in HSPackagePermissionNames()) {
            if ([reasons[perm] length])
                [lines addObject:[NSString stringWithFormat:@"· %@：%@",
                    HSPackagePermissionDisplayName(perm), reasons[perm]]];
        }
        // Update/re-import diff vs same manifest id (added
        // sensitive permissions are called out, not buried).
        if ([manifest[@"id"] length]) {
            for (NSDictionary *old in self.profiles) {
                if (![old[@"pkgId"] isEqualToString:manifest[@"id"]])
                    continue;
                NSArray *oldDeclared =
                    HSProfileDeclaredPermissions(old);
                NSMutableArray *added = [NSMutableArray array];
                NSMutableArray *removed = [NSMutableArray array];
                BOOL addedSensitive = NO;
                for (NSString *perm in HSPackagePermissionNames()) {
                    if ([permissions containsObject:perm] &&
                        ![oldDeclared containsObject:perm]) {
                        [added addObject:
                            HSPackagePermissionDisplayName(perm)];
                        if (HSPermissionIsSensitive(perm))
                            addedSensitive = YES;
                    }
                    if ([oldDeclared containsObject:perm] &&
                        ![permissions containsObject:perm])
                        [removed addObject:
                            HSPackagePermissionDisplayName(perm)];
                }
                if (added.count)
                    [lines addObject:[NSString stringWithFormat:
                        NSLocalizedString(@"⚠️ 较已导入版本新增权限：%@%@", nil),
                        [added componentsJoinedByString:@"、"],
                        addedSensitive
                            ? NSLocalizedString(@"（含敏感权限，导入即授予，可在权限区随时撤销）", nil)
                            : @""]];
                if (removed.count)
                    [lines addObject:[NSString stringWithFormat:
                        NSLocalizedString(@"较已导入版本移除权限：%@", nil),
                        [removed componentsJoinedByString:@"、"]]];
                break;
            }
        }
        NSDictionary *lan = manifest[@"lan"] ?: @{};
        if ([lan[@"supported"] boolValue]) {
            NSString *lanLine = [lan[@"required"] boolValue]
                ? NSLocalizedString(@"支持局域网联机（必需）", nil)
                : NSLocalizedString(@"支持局域网联机", nil);
            if ([lan[@"protocol"] length])
                lanLine = [lanLine stringByAppendingFormat:
                    NSLocalizedString(@" · 协议 %@", nil), lan[@"protocol"]];
            [lines addObject:lanLine];
        }
        if ([manifest[@"minAppVersion"] length])
            [lines addObject:[NSString stringWithFormat:
                NSLocalizedString(@"需要星坞 %@ 或更高版本", nil),
                manifest[@"minAppVersion"]]];
        NSDictionary *prov = [manifest[@"provenance"] isKindOfClass:[NSDictionary class]] ? manifest[@"provenance"] : nil;
        if (prov) {
            NSString *hash = prov[@"packageSha256"] ?: @"";
            if (hash.length > 12) hash = [hash substringToIndex:12];
            [lines addObject:[NSString stringWithFormat:NSLocalizedString(@"来源：%@ · 分享者：%@ · %@ · 哈希 %@", nil), prov[@"source"] ?: @"-", prov[@"sharedBy"] ?: @"-", prov[@"sharedAt"] ?: @"-", hash.length ? hash : @"-"]];
        } else {
            [lines addObject:NSLocalizedString(@"来源：未知（旧包，无溯源信息）", nil)];
        }
        [lines addObject:NSLocalizedString(@"未声明的权限默认拒绝。权限确认不是完整沙箱：声明的网络/存储等能力仍可被页面使用，确认不保证内容安全，只导入可信来源。导入会整包替换目标配置的站点（保留上一版可恢复）。", nil)];

        UIViewController *dialog = [[UIViewController alloc] init];
        dialog.modalPresentationStyle = UIModalPresentationOverFullScreen;
        dialog.modalTransitionStyle = UIModalTransitionStyleCrossDissolve;
        dialog.view.backgroundColor =
            [UIColor.blackColor colorWithAlphaComponent:0.45];
        UIView *card = [[UIView alloc] init];
        card.backgroundColor = UIColor.systemBackgroundColor;
        card.layer.cornerRadius = 24;
        card.layer.cornerCurve = kCACornerCurveContinuous;
        card.translatesAutoresizingMaskIntoConstraints = NO;
        [dialog.view addSubview:card];
        UIImage *icon = nil;
        NSString *iconRelative =
            HSPackageSafeRelativePath(manifest[@"icon"]);
        if (iconRelative.length)
            icon = HSSafeImageAtPath(
                [staging stringByAppendingPathComponent:iconRelative], 256);
        UIImageView *iconView = [[UIImageView alloc]
            initWithImage:icon ?: HSStarImage()];
        iconView.contentMode = UIViewContentModeScaleAspectFill;
        iconView.clipsToBounds = YES;
        iconView.layer.cornerRadius = 16;
        iconView.layer.cornerCurve = kCACornerCurveContinuous;
        iconView.isAccessibilityElement = NO;
        iconView.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:iconView];
        UILabel *title = HSLabel(name, 20, UIFontWeightBold,
                                 HSTextPrimary());
        title.textAlignment = NSTextAlignmentCenter;
        title.numberOfLines = 2;
        title.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:title];
        NSMutableArray<NSString *> *subtitleParts =
            [NSMutableArray array];
        if ([manifest[@"version"] length])
            [subtitleParts addObject:[NSString stringWithFormat:
                NSLocalizedString(@"版本 %@", nil), manifest[@"version"]]];
        if ([manifest[@"author"] length])
            [subtitleParts addObject:[NSString stringWithFormat:
                NSLocalizedString(@"作者：%@", nil), manifest[@"author"]]];
        UILabel *subtitle = HSLabel(
            [subtitleParts componentsJoinedByString:@" · "],
            13, UIFontWeightRegular, HSTextSecondary());
        subtitle.textAlignment = NSTextAlignmentCenter;
        subtitle.numberOfLines = 2;
        subtitle.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:subtitle];
        UITextView *body = [[UITextView alloc] init];
        body.text = [lines componentsJoinedByString:@"\n\n"];
        body.font = [UIFont systemFontOfSize:14];
        body.textColor = HSTextPrimary();
        body.backgroundColor = UIColor.clearColor;
        body.editable = NO;
        body.selectable = NO;
        body.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:body];
        UIButton *cancel = HSGhostButton(
            NSLocalizedString(@"取消", nil), nil);
        UIButton *confirm = HSPrimaryButton(
            NSLocalizedString(@"导入", nil), @"square.and.arrow.down");
        for (UIButton *button in @[cancel, confirm]) {
            button.translatesAutoresizingMaskIntoConstraints = NO;
            [card addSubview:button];
        }
        __weak UIViewController *weakDialog = dialog;
        void (^finish)(BOOL) = ^(BOOL ok) {
            confirmed = ok;
            [weakDialog dismissViewControllerAnimated:YES completion:nil];
            dispatch_semaphore_signal(sem);
        };
        [cancel addAction:[UIAction actionWithHandler:
            ^(__kindof UIAction *action) { finish(NO); }]
            forControlEvents:UIControlEventTouchUpInside];
        [confirm addAction:[UIAction actionWithHandler:
            ^(__kindof UIAction *action) { finish(YES); }]
            forControlEvents:UIControlEventTouchUpInside];
        UILayoutGuide *safe = dialog.view.safeAreaLayoutGuide;
        [NSLayoutConstraint activateConstraints:@[
            [card.centerXAnchor constraintEqualToAnchor:safe.centerXAnchor],
            [card.centerYAnchor constraintEqualToAnchor:safe.centerYAnchor],
            [card.widthAnchor constraintLessThanOrEqualToAnchor:safe.widthAnchor
                                                       constant:-40],
            [card.widthAnchor constraintLessThanOrEqualToConstant:420],
            [card.topAnchor constraintGreaterThanOrEqualToAnchor:safe.topAnchor
                                                         constant:20],
            [card.bottomAnchor constraintLessThanOrEqualToAnchor:safe.bottomAnchor
                                                         constant:-20],
            [iconView.topAnchor constraintEqualToAnchor:card.topAnchor
                                               constant:20],
            [iconView.centerXAnchor constraintEqualToAnchor:card.centerXAnchor],
            [iconView.widthAnchor constraintEqualToConstant:64],
            [iconView.heightAnchor constraintEqualToConstant:64],
            [title.topAnchor constraintEqualToAnchor:iconView.bottomAnchor
                                            constant:12],
            [title.leadingAnchor constraintEqualToAnchor:card.leadingAnchor
                                                constant:20],
            [title.trailingAnchor constraintEqualToAnchor:card.trailingAnchor
                                                 constant:-20],
            [subtitle.topAnchor constraintEqualToAnchor:title.bottomAnchor
                                               constant:4],
            [subtitle.leadingAnchor constraintEqualToAnchor:card.leadingAnchor
                                                   constant:20],
            [subtitle.trailingAnchor constraintEqualToAnchor:card.trailingAnchor
                                                    constant:-20],
            [body.topAnchor constraintEqualToAnchor:subtitle.bottomAnchor
                                           constant:12],
            [body.leadingAnchor constraintEqualToAnchor:card.leadingAnchor
                                               constant:16],
            [body.trailingAnchor constraintEqualToAnchor:card.trailingAnchor
                                                constant:-16],
            [body.heightAnchor constraintLessThanOrEqualToConstant:220],
            [cancel.topAnchor constraintEqualToAnchor:body.bottomAnchor
                                             constant:12],
            [cancel.leadingAnchor constraintEqualToAnchor:card.leadingAnchor
                                                 constant:20],
            [cancel.heightAnchor constraintEqualToConstant:50],
            [confirm.topAnchor constraintEqualToAnchor:cancel.topAnchor],
            [confirm.leadingAnchor constraintEqualToAnchor:cancel.trailingAnchor
                                                  constant:12],
            [confirm.trailingAnchor constraintEqualToAnchor:card.trailingAnchor
                                                   constant:-20],
            [confirm.widthAnchor constraintEqualToAnchor:cancel.widthAnchor],
            [confirm.heightAnchor constraintEqualToConstant:50],
            [card.bottomAnchor constraintEqualToAnchor:confirm.bottomAnchor
                                              constant:20],
        ]];
        shownDialog = dialog;
        [self presentImportModalQueued:dialog presenter:presenter
            cancel:^{ dispatch_semaphore_signal(sem); }];
    });
    long wait = dispatch_semaphore_wait(
        sem, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(180 * NSEC_PER_SEC)));
    if (wait != 0) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [shownDialog dismissViewControllerAnimated:YES completion:nil];
        });
        return NO;
    }
    return confirmed;
}
// Commit a staged single-file index.html without destroying the
// current site first: clean-assets swaps whole directories with
// the old tree retained as backup-www; otherwise the index is
// replaced via a temp file with backup-index.html as the fallback.
- (BOOL)commitStagedIndex:(NSString *)stagedIndex
               profileDir:(NSString *)profileDir
                      www:(NSString *)www
              cleanAssets:(BOOL)cleanAssets
                hasBackup:(BOOL *)hasBackup
                    error:(NSError **)error {
    NSFileManager *fm = NSFileManager.defaultManager;
    [self backupIndexForProfileDir:profileDir www:www];
    NSString *dest = [www stringByAppendingPathComponent:@"index.html"];
    if (!cleanAssets) {
        [fm createDirectoryAtPath:www withIntermediateDirectories:YES
                       attributes:nil error:nil];
        NSString *tmp = [www stringByAppendingPathComponent:
            [NSString stringWithFormat:@".index-tmp-%@",
             [NSUUID.UUID.UUIDString substringToIndex:8]]];
        if (![fm copyItemAtPath:stagedIndex toPath:tmp error:error])
            return NO;
        [fm removeItemAtPath:dest error:nil];
        if (![fm moveItemAtPath:tmp toPath:dest error:error]) {
            NSString *backup = [profileDir
                stringByAppendingPathComponent:@"backup-index.html"];
            if ([fm fileExistsAtPath:backup])
                [fm copyItemAtPath:backup toPath:dest error:nil];
            return NO;
        }
        return YES;
    }
    NSString *oldWWW = [profileDir stringByAppendingPathComponent:
        [NSString stringWithFormat:@".www-old-%@",
         [NSUUID.UUID.UUIDString substringToIndex:8]]];
    BOOL hadWWW = [fm fileExistsAtPath:www];
    BOOL hadSite = [fm fileExistsAtPath:dest];
    if (hadWWW && ![fm moveItemAtPath:www toPath:oldWWW error:error])
        return NO;
    BOOL ok = [fm createDirectoryAtPath:www withIntermediateDirectories:YES
                             attributes:nil error:error] &&
              [fm moveItemAtPath:stagedIndex toPath:dest error:error];
    if (!ok) {
        [fm removeItemAtPath:www error:nil];
        if (hadWWW) [fm moveItemAtPath:oldWWW toPath:www error:nil];
        return NO;
    }
    if (hadSite && [fm fileExistsAtPath:oldWWW]) {
        NSString *backupWWW = [profileDir
            stringByAppendingPathComponent:@"backup-www"];
        [fm removeItemAtPath:backupWWW error:nil];
        if ([fm moveItemAtPath:oldWWW toPath:backupWWW error:nil] &&
            hasBackup)
            *hasBackup = YES;
    } else {
        [fm removeItemAtPath:oldWWW error:nil];
    }
    return YES;
}
// Core import. Runs on a background queue; progress/completion on main.
// options: targetID (existing) or newProfileName; cleanAssets (single HTML);
// sourceName for reporting.
- (void)runImportWithSourceURL:(NSURL *)url
                       options:(NSDictionary *)options
                           job:(ImportJob *)job
                     presenter:(UIViewController *)presenter
                    completion:(void (^)(BOOL ok, NSDictionary *report,
                                         NSError *error))completion {
    if (!NSThread.isMainThread) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [self runImportWithSourceURL:url options:options job:job
                               presenter:presenter completion:completion];
        });
        return;
    }
    if (self.importInProgress) {
        completion(NO, nil, ShellError(NSLocalizedString(@"已有导入正在进行，请等它完成或取消。", nil)));
        return;
    }
    self.importInProgress = YES;
    _activeImportJob = job;
    // Snapshot the target profile on the main thread; the import
    // thread must not read self.profiles while main mutates it.
    NSString *snapshotTargetID = HSStringValue(options[@"targetID"], 64);
    NSString *snapshotTargetName = nil;
    if (snapshotTargetID.length) {
        for (NSDictionary *profile in self.profiles)
            if ([profile[@"id"] isEqualToString:snapshotTargetID])
                snapshotTargetName = HSStringValue(profile[@"name"], 120);
    }
    NSString *snapshotNewName =
        HSSanitizedDisplayString(options[@"newProfileName"], 120);
    __block UIBackgroundTaskIdentifier bgTask = UIBackgroundTaskInvalid;
    __block BOOL bgTaskEnded = NO;
    void (^endBgTask)(void) = ^{
        @synchronized (job) {
            if (!bgTaskEnded && bgTask != UIBackgroundTaskInvalid) {
                bgTaskEnded = YES;
                [UIApplication.sharedApplication endBackgroundTask:bgTask];
                bgTask = UIBackgroundTaskInvalid;
            }
        }
    };
    bgTask = [UIApplication.sharedApplication
        beginBackgroundTaskWithName:@"htmlshell.import" expirationHandler:^{
            // Expiring: cancel the work AND end the task (failing
            // to end it gets the app killed by the watchdog).
            job.cancelled = YES;
            endBgTask();
        }];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        NSDate *started = NSDate.date;
        BOOL scoped = url ? [url startAccessingSecurityScopedResource] : NO;
        NSFileManager *fm = NSFileManager.defaultManager;
        NSError *error = nil;
        BOOL ok = NO;
        NSMutableDictionary *report = [NSMutableDictionary dictionary];

        // Resolve target profile (create if requested).
        __block NSString *profileID = snapshotTargetID;
        __block NSString *profileName = nil;
        __block BOOL createdNewProfile = NO;
        if (!profileID.length || !snapshotTargetName) {
            createdNewProfile = YES;
            NSString *newName = snapshotNewName;
            dispatch_sync(dispatch_get_main_queue(), ^{
                NSMutableDictionary *p = [self createProfileWithName:
                    newName.length ? newName : NSLocalizedString(@"新配置", nil)];
                profileID = p[@"id"];
                profileName = p[@"name"];
            });
            if (!profileID) {
                // Directory creation failed: fail the import cleanly
                // instead of writing into a nil/invalid profile dir.
                error = ShellError(NSLocalizedString(@"新建配置目录失败，请检查剩余空间后重试。", nil));
                report[@"profileID"] = @"";
                report[@"profileName"] = @"";
                dispatch_async(dispatch_get_main_queue(), ^{
                    self.importInProgress = NO;
                    _activeImportJob = nil;
                    endBgTask();
                    if (completion) completion(NO, report, error);
                });
                if (scoped) [url stopAccessingSecurityScopedResource];
                return;
            }
        } else {
            profileName = snapshotTargetName;
        }
        report[@"profileID"] = profileID ?: @"";
        report[@"profileName"] = profileName ?: @"";
        NSString *www = [self wwwDirectoryForProfileID:profileID];
        NSString *profileDir = [self profileDirectoryForID:profileID];
        NSString *staging = [profileDir stringByAppendingPathComponent:
            [NSString stringWithFormat:@".staging-%@",
             [NSUUID.UUID.UUIDString substringToIndex:8]]];
        BOOL isDir = NO;
        BOOL exists = url && [fm fileExistsAtPath:url.path isDirectory:&isDir];
        NSString *ext = url.pathExtension.lowercaseString;
        // Content sniffing fallback (WeChat etc. lose/double the
        // extension): ZIP magic or HTML content decides the branch
        // when it disagrees with the name; a .stardock manifest
        // inside a sniffed ZIP is still recognized below. Only
        // when sniffing is inconclusive does the extension rule.
        NSString *sniffedKind = (exists && !isDir)
            ? HSImportSniffedKindAtPath(url.path) : nil;
        BOOL sniffedZip = [sniffedKind isEqualToString:@"zip"];
        BOOL sniffedHTML = [sniffedKind isEqualToString:@"html"];
        BOOL isHTMLImport = !isDir && (sniffedHTML ||
            (!sniffedZip && ([ext isEqualToString:@"html"] ||
                             [ext isEqualToString:@"htm"] ||
                             [ext isEqualToString:@"xhtml"])));
        BOOL isArchiveImport = isDir || sniffedZip ||
            (!sniffedHTML && ([ext isEqualToString:@"zip"] ||
                              [ext isEqualToString:@"htmlshell"] ||
                              [ext isEqualToString:@"stardock"]));
        NSData *inlineData = [options[@"inlineData"] isKindOfClass:NSData.class] ? options[@"inlineData"] : nil; // clipboard HTML
        long long fileCount = 0;
        unsigned long long totalBytes = 0;
        long long skipped = 0;
        NSString *entryRel = @"index.html";
        NSDictionary *pkgManifest = nil; // v3.7 .stardock manifest
        NSDictionary *fullBackupManifest = nil; // 完整备份 backup.json
        NSString *pkgIconFileName = nil; // copied next to the profile
        // DevPush already confirmed with the user (or token-authorized
        // auto-sync); every other plain import confirms here.
        BOOL undeclaredConfirmed =
            HSBoolValue(options[@"undeclaredConfirmed"], NO);

        if (inlineData) {
            // Clipboard single-page import. Stage first, commit
            // after: the current site (and its assets) survive a
            // failed write.
            if (inlineData.length == 0) {
                error = ShellError(NSLocalizedString(@"粘贴的代码是空的，已拒绝导入，原内容未动。", nil));
            } else if (inlineData.length > 50 * 1024 * 1024) {
                error = ShellError(NSLocalizedString(@"粘贴的代码太大了（上限 50MB）。", nil));
            } else if (!undeclaredConfirmed &&
                       ![self askUndeclaredImportConfirmation:presenter]) {
                error = ShellError(NSLocalizedString(@"已取消导入", nil));
            } else {
                NSString *stageDir = [profileDir stringByAppendingPathComponent:
                    [NSString stringWithFormat:@".staging-%@",
                     [NSUUID.UUID.UUIDString substringToIndex:8]]];
                [fm createDirectoryAtPath:stageDir
              withIntermediateDirectories:YES attributes:nil error:nil];
                NSString *staged = [stageDir
                    stringByAppendingPathComponent:@"index.html"];
                BOOL hasBackup = NO;
                ok = [inlineData writeToFile:staged atomically:YES] &&
                    [self commitStagedIndex:staged profileDir:profileDir
                                        www:www
                                cleanAssets:HSBoolValue(options[@"cleanAssets"], NO)
                                  hasBackup:&hasBackup error:&error];
                if (hasBackup) report[@"hasBackup"] = @YES;
                [fm removeItemAtPath:stageDir error:nil];
                if (!ok && !error)
                    error = ShellError(NSLocalizedString(@"写入剪贴板内容失败。", nil));
                fileCount = 1;
                totalBytes = inlineData.length;
            }
        } else if (!exists) {
            error = ShellError(NSLocalizedString(@"选中的文件不存在或无法访问。", nil));
        } else if (isHTMLImport) {
            NSDictionary *attrs = [fm attributesOfItemAtPath:url.path error:nil];
            totalBytes = [attrs[NSFileSize] unsignedLongLongValue];
            if (totalBytes == 0) {
                error = ShellError(NSLocalizedString(@"这个 HTML 文件是空的，已拒绝导入，原内容未动。", nil));
            } else if (totalBytes > 50ULL * 1024 * 1024) {
                error = ShellError(NSLocalizedString(@"这个 HTML 文件太大了（上限 50MB）。", nil));
            } else if (!undeclaredConfirmed &&
                       ![self askUndeclaredImportConfirmation:presenter]) {
                error = ShellError(NSLocalizedString(@"已取消导入", nil));
            } else {
                NSString *stageDir = [profileDir stringByAppendingPathComponent:
                    [NSString stringWithFormat:@".staging-%@",
                     [NSUUID.UUID.UUIDString substringToIndex:8]]];
                [fm createDirectoryAtPath:stageDir
              withIntermediateDirectories:YES attributes:nil error:nil];
                NSString *staged = [stageDir
                    stringByAppendingPathComponent:@"index.html"];
                BOOL hasBackup = NO;
                ok = [fm copyItemAtPath:url.path toPath:staged error:&error] &&
                    [self commitStagedIndex:staged profileDir:profileDir
                                        www:www
                                cleanAssets:HSBoolValue(options[@"cleanAssets"], NO)
                                  hasBackup:&hasBackup error:&error];
                if (hasBackup) report[@"hasBackup"] = @YES;
                [fm removeItemAtPath:stageDir error:nil];
                if (!ok && !error)
                    error = ShellError(NSLocalizedString(@"导入单个 HTML 失败。", nil));
                fileCount = 1;
            }
        } else if (isArchiveImport) {
            [fm removeItemAtPath:staging error:nil];
            [fm createDirectoryAtPath:staging withIntermediateDirectories:YES
                           attributes:nil error:nil];
            if (isDir) {
                long long totalFiles = 0;
                unsigned long long srcBytes = 0;
                HSDirectoryStats(url.path, &totalFiles, &srcBytes);
                unsigned long long freeBytes = HSFreeDiskBytes();
                if (srcBytes > 512ULL * 1024 * 1024) {
                    error = ShellError(NSLocalizedString(@"文件夹超过 512MB，已拒绝导入。", nil));
                    ok = NO;
                } else if (freeBytes > 0 &&
                           srcBytes > freeBytes - MIN(freeBytes, 64ULL * 1024 * 1024)) {
                    error = ShellError([NSString stringWithFormat:
                        NSLocalizedString(@"文件夹大小 %@ 超过手机剩余空间 %@，已取消。", nil),
                        HSByteString(srcBytes), HSByteString(HSFreeDiskBytes())]);
                    ok = NO;
                } else {
                    long long doneFiles = 0;
                    unsigned long long doneBytes = 0;
                    ok = [self copyDirectoryContents:url.path to:staging job:job
                                          totalFiles:totalFiles totalBytes:srcBytes
                                                done:&doneFiles doneBytes:&doneBytes
                                             skipped:&skipped error:&error];
                    fileCount = doneFiles;
                    totalBytes = doneBytes;
                }
            } else {
                // Preflight: entries/size + free space.
                char errBuf[1024] = {0};
                int entries = 0;
                uint64_t declared = 0;
                int infoRc = hs_unzip_info(url.path.UTF8String, errBuf,
                                           sizeof(errBuf), &entries, &declared);
                if (infoRc != 0) {
                    error = ShellError([NSString stringWithUTF8String:errBuf] ?:
                                       NSLocalizedString(@"ZIP 读取失败。", nil));
                    ok = NO;
                } else if (declared > 512ULL * 1024 * 1024) {
                    error = ShellError(NSLocalizedString(@"解压后超过 512MB，已拒绝导入。", nil));
                    ok = NO;
                } else if (HSFreeDiskBytes() > 0 &&
                           declared > HSFreeDiskBytes() -
                               MIN(HSFreeDiskBytes(), 64ULL * 1024 * 1024)) {
                    error = ShellError([NSString stringWithFormat:
                        NSLocalizedString(@"ZIP 解压后约 %@，超过手机剩余空间 %@，已取消。", nil),
                        HSByteString(declared), HSByteString(HSFreeDiskBytes())]);
                    ok = NO;
                } else {
                    hs_unzip_result result;
                    memset(&result, 0, sizeof(result));
                    int rc = hs_unzip2(url.path.UTF8String, staging.UTF8String,
                                       errBuf, sizeof(errBuf),
                                       HSUnzipProgress, (__bridge void *)job,
                                       &result);
                    ok = (rc == 0);
                    fileCount = result.extracted;
                    skipped = result.skipped;
                    totalBytes = result.totalBytes;
                    if (!ok) {
                        error = ShellError([NSString stringWithUTF8String:errBuf] ?:
                                           NSLocalizedString(@"ZIP 解压失败。", nil));
                    }
                }
            }
            // A root manifest.json with formatVersion=1 makes this
            // a .stardock package (any archive extension, folder
            // included): confirm declared permissions before
            // swapping, clean staging on refusal. No manifest ->
            // undeclared confirmation (default limits, not a
            // complete sandbox); plain ZIP/folder is not a silent
            // bypass of the package permission dialog.
            if (ok && !job.cancelled) {
                // 完整备份包优先识别（backup.json）：确认后恢复
                // www/ + 存储，不走包权限/未声明管线
                NSData *backupData = HSLimitedFileData(
                    [staging stringByAppendingPathComponent:@"backup.json"],
                    1024 * 1024, NULL);
                id backupParsed = backupData
                    ? HSParseJSONData(backupData) : nil;
                if ([backupParsed isKindOfClass:NSDictionary.class] &&
                    [backupParsed[@"format"]
                        isEqualToString:@"stardock-full-backup"] &&
                    [backupParsed[@"formatVersion"] intValue] == 1) {
                    fullBackupManifest = backupParsed;
                    if (![self askFullBackupRestoreConfirmation:
                            fullBackupManifest presenter:presenter]) {
                        ok = NO;
                        error = ShellError(
                            NSLocalizedString(@"已取消导入", nil));
                    }
                }
            }
            if (ok && !job.cancelled && !fullBackupManifest) {
                NSError *pkgError = nil;
                pkgManifest = HSPackageManifestAtStaging(
                    staging, [ext isEqualToString:@"stardock"], &pkgError);
                if (pkgError) {
                    ok = NO;
                    error = pkgError;
                } else if (pkgManifest) {
                    NSString *minVersion = pkgManifest[@"minAppVersion"];
                    NSString *appVersion = NSBundle.mainBundle
                        .infoDictionary[@"CFBundleShortVersionString"] ?: @"";
                    if (minVersion.length &&
                        HSCompareVersions(appVersion, minVersion) ==
                            NSOrderedAscending) {
                        ok = NO;
                        error = ShellError([NSString stringWithFormat:
                            NSLocalizedString(@"这个星坞包需要星坞 %@ 或更高版本（当前 %@），已取消导入，原内容未动。", nil),
                            minVersion, appVersion]);
                    } else if (HSBoolValue(options[@"skipPackageConfirmation"], NO) &&
                               HSPermissionsSubsetOfDeclared(
                                   pkgManifest[@"permissions"],
                                   options[@"declaredPermissions"])) {
                        // DevPush confirm already showed name/source/
                        // size and the declared permissions; the
                        // actual package asks for nothing beyond
                        // what was declared, so no second dialog.
                        // A mismatch falls through to confirmation.
                    } else if (![self askPackageImportConfirmation:pkgManifest
                                                           staging:staging
                                                         presenter:presenter]) {
                        ok = NO;
                        error = ShellError(
                            NSLocalizedString(@"已取消导入", nil));
                    }
                } else if (!undeclaredConfirmed &&
                           ![self askUndeclaredImportConfirmation:presenter]) {
                    ok = NO;
                    error = ShellError(
                        NSLocalizedString(@"已取消导入", nil));
                }
            }
            NSString *siteRoot = nil;
            if (ok && !job.cancelled && fullBackupManifest) {
                NSString *backupWWW = [staging
                    stringByAppendingPathComponent:@"www"];
                // 备份 entry 与 .stardock 包 entry 同口径校验：
                // 复用 HSPackageSafeRelativePath 拒绝对路径/.. /
                // 反斜杠，再 realpath containment 兜住 www 内
                // 符号链接指向包外。旧实现原样拼路径，entry=
                // ../../x 可把包外文件读进站点并存为入口。
                NSDictionary *backupProfile =
                    [fullBackupManifest[@"profile"]
                        isKindOfClass:NSDictionary.class]
                        ? fullBackupManifest[@"profile"] : nil;
                id rawBackupEntry = backupProfile[@"entry"];
                NSString *backupEntry =
                    HSPackageSafeRelativePath(rawBackupEntry);
                BOOL backupEntryUnsafe =
                    rawBackupEntry != nil &&
                    ![rawBackupEntry isKindOfClass:NSNull.class] &&
                    !backupEntry.length &&
                    (![rawBackupEntry isKindOfClass:NSString.class] ||
                     [(NSString *)rawBackupEntry
                         stringByTrimmingCharactersInSet:
                             NSCharacterSet
                                 .whitespaceAndNewlineCharacterSet]
                         .length > 0);
                if (!backupEntry.length) backupEntry = @"index.html";
                NSString *backupEntryPath = [backupWWW
                    stringByAppendingPathComponent:backupEntry];
                char wwwReal[PATH_MAX] = {0};
                char entryReal[PATH_MAX] = {0};
                BOOL entryContained =
                    realpath(backupWWW.fileSystemRepresentation,
                             wwwReal) != NULL &&
                    realpath(backupEntryPath.fileSystemRepresentation,
                             entryReal) != NULL &&
                    strncmp(entryReal, wwwReal, strlen(wwwReal)) == 0 &&
                    entryReal[strlen(wwwReal)] == '/';
                struct stat entryStat;
                BOOL entryIsRegularFile = entryContained &&
                    stat(entryReal, &entryStat) == 0 &&
                    S_ISREG(entryStat.st_mode);
                if (backupEntryUnsafe) {
                    ok = NO;
                    error = ShellError(NSLocalizedString(@"完整备份包的入口页路径不安全，已取消导入，原内容未动。", nil));
                } else if (entryIsRegularFile) {
                    siteRoot = backupWWW;
                    entryRel = backupEntry;
                    if (![backupEntry.lastPathComponent
                            isEqualToString:@"index.html"]) {
                        NSString *indexPath = [backupWWW
                            stringByAppendingPathComponent:@"index.html"];
                        struct stat indexStat;
                        BOOL indexExists =
                            lstat(indexPath.fileSystemRepresentation,
                                  &indexStat) == 0;
                        if (indexExists && S_ISLNK(indexStat.st_mode)) {
                            // 悬空/外指链接占位：先摘掉再拷贝，
                            // 绝不 copy 穿过链接写到包外。
                            [fm removeItemAtPath:indexPath error:nil];
                            indexExists = NO;
                        }
                        if (!indexExists &&
                            ![fm copyItemAtPath:
                                    [NSString stringWithUTF8String:
                                                  entryReal]
                                         toPath:indexPath
                                          error:&error]) {
                            ok = NO;
                            siteRoot = nil;
                            if (!error) error = ShellError(
                                NSLocalizedString(@"完整备份包入口文件拷贝失败，已取消导入，原内容未动。", nil));
                        }
                    }
                } else {
                    ok = NO;
                    error = ShellError(NSLocalizedString(@"完整备份包缺入口文件，已取消导入，原内容未动。", nil));
                }
            } else if (ok && !job.cancelled && pkgManifest) {
                NSString *entry = pkgManifest[@"entry"];
                NSString *entryPath = [staging
                    stringByAppendingPathComponent:entry];
                BOOL entryIsDir = NO;
                if (![fm fileExistsAtPath:entryPath
                              isDirectory:&entryIsDir] || entryIsDir) {
                    ok = NO;
                    error = ShellError([NSString stringWithFormat:
                        NSLocalizedString(@"这个星坞包的入口页 %@ 不存在，已取消导入，原内容未动。", nil),
                        entry]);
                } else {
                    siteRoot = entry.stringByDeletingLastPathComponent.length
                        ? [staging stringByAppendingPathComponent:
                               entry.stringByDeletingLastPathComponent]
                        : staging;
                    if (![entry.lastPathComponent
                            isEqualToString:@"index.html"]) {
                        NSString *indexPath = [siteRoot
                            stringByAppendingPathComponent:@"index.html"];
                        NSString *tmpIndex = [indexPath
                            stringByAppendingString:@".entry-tmp"];
                        [fm removeItemAtPath:tmpIndex error:nil];
                        if (![fm copyItemAtPath:entryPath toPath:tmpIndex
                                          error:&error]) {
                            ok = NO;
                            siteRoot = nil;
                        } else {
                            [fm removeItemAtPath:indexPath error:nil];
                            if (![fm moveItemAtPath:tmpIndex
                                             toPath:indexPath error:&error]) {
                                ok = NO;
                                siteRoot = nil;
                            }
                        }
                    }
                    entryRel = entry;
                }
            } else if (ok && !job.cancelled) {
                NSArray<NSString *> *candidates = nil;
                siteRoot = [self locateSiteRootInStaging:staging
                                              candidates:&candidates
                                                   error:&error];
                if (!siteRoot && candidates.count > 0) {
                    NSString *chosen = [self askEntryCandidate:candidates
                                                     presenter:presenter];
                    if (chosen) {
                        NSString *chosenDir = [staging stringByAppendingPathComponent:
                            chosen.stringByDeletingLastPathComponent];
                        NSString *src = [staging stringByAppendingPathComponent:chosen];
                        NSString *dest = [chosenDir
                            stringByAppendingPathComponent:@"index.html"];
                        if (![src isEqualToString:dest]) {
                            NSString *tmpDest = [dest
                                stringByAppendingString:@".entry-tmp"];
                            [fm removeItemAtPath:tmpDest error:nil];
                            if ([fm copyItemAtPath:src toPath:tmpDest
                                             error:&error]) {
                                [fm removeItemAtPath:dest error:nil];
                                [fm moveItemAtPath:tmpDest toPath:dest
                                             error:&error];
                            }
                        }
                        siteRoot = chosenDir;
                        entryRel = chosen;
                        error = nil;
                    } else {
                        error = ShellError(NSLocalizedString(@"已取消导入", nil));
                    }
                }
                ok = (siteRoot != nil);
            }
            if (ok && job.cancelled) {
                ok = NO;
                error = ShellError(NSLocalizedString(@"已取消导入", nil));
            }
            if (ok && siteRoot) {
                NSString *stagedIndex = [siteRoot
                    stringByAppendingPathComponent:@"index.html"];
                NSDictionary *indexAttrs = [fm
                    attributesOfItemAtPath:stagedIndex error:nil];
                if (indexAttrs &&
                    [indexAttrs[NSFileSize] unsignedLongLongValue] == 0) {
                    ok = NO;
                    error = ShellError(NSLocalizedString(@"入口页是空文件，已拒绝导入，原内容未动。", nil));
                }
            }
            NSString *pendingRestorePath = [profileDir
                stringByAppendingPathComponent:@"pending-restore.json"];
            BOOL pendingWritten = NO;
            if (ok && fullBackupManifest) {
                // 待恢复存储先于站点 swap 校验+原子落盘（审计
                // P1）：旧实现 swap 后解析失败顶替空值、write
                // 不查结果，站点已换还报导入成功。数据文件
                // 存在却损坏/超限时整包拒绝，原站未动。
                NSString *storagePath = [staging
                    stringByAppendingPathComponent:@"data/storage.json"];
                NSString *cookiesPath = [staging
                    stringByAppendingPathComponent:@"data/cookies.json"];
                BOOL storageOversize = NO, cookiesOversize = NO;
                NSData *storageData = HSLimitedFileData(
                    storagePath, 256 * 1024 * 1024, &storageOversize);
                NSData *cookiesData = HSLimitedFileData(
                    cookiesPath, 16 * 1024 * 1024, &cookiesOversize);
                id storageParsed = storageData
                    ? HSParseJSONData(storageData) : nil;
                id cookiesParsed = cookiesData
                    ? HSParseJSONData(cookiesData) : nil;
                BOOL storageBad = storageOversize ||
                    ([fm fileExistsAtPath:storagePath] &&
                     ![storageParsed isKindOfClass:NSDictionary.class]);
                BOOL cookiesBad = cookiesOversize ||
                    ([fm fileExistsAtPath:cookiesPath] &&
                     ![cookiesParsed isKindOfClass:NSArray.class]);
                if (storageBad || cookiesBad) {
                    ok = NO;
                    error = ShellError(NSLocalizedString(@"完整备份包的存储数据损坏，已取消导入，原内容未动。", nil));
                } else {
                    NSDictionary *pending = @{
                        @"storage": storageParsed ?: @{},
                        @"cookies": cookiesParsed ?: @[]};
                    NSData *pendingData = [NSJSONSerialization
                        dataWithJSONObject:pending options:0
                                     error:nil];
                    pendingWritten = pendingData &&
                        [pendingData writeToFile:pendingRestorePath
                                      atomically:YES];
                    if (!pendingWritten) {
                        ok = NO;
                        error = ShellError(NSLocalizedString(@"完整备份待恢复数据落盘失败，已取消导入，原内容未动。", nil));
                    }
                }
            }
            if (ok) {
                // Atomic-ish swap with previous-version backup retained.
                NSString *backupWWW = [profileDir
                    stringByAppendingPathComponent:@"backup-www"];
                NSString *oldWWW = [profileDir stringByAppendingPathComponent:
                    [NSString stringWithFormat:@".www-old-%@",
                     [NSUUID.UUID.UUIDString substringToIndex:8]]];
                BOOL hadOld = [fm fileExistsAtPath:
                    [www stringByAppendingPathComponent:@"index.html"]];
                NSError *moveError = nil;
                if ([fm fileExistsAtPath:www] &&
                    ![fm moveItemAtPath:www toPath:oldWWW error:&moveError]) {
                    ok = NO;
                    error = ShellError(NSLocalizedString(@"无法替换现有站点，已取消导入，原内容未动。", nil));
                }
                if (ok) ok = [fm moveItemAtPath:siteRoot toPath:www
                                           error:&moveError];
                if (!ok) {
                    // swap 没成：pending 不能留给旧站误用。
                    if (pendingWritten)
                        [fm removeItemAtPath:pendingRestorePath
                                       error:nil];
                    if ([fm fileExistsAtPath:oldWWW] &&
                        ![fm fileExistsAtPath:www]) {
                        [fm moveItemAtPath:oldWWW toPath:www error:nil];
                    }
                    if (!error) error = ShellError([NSString stringWithFormat:
                        NSLocalizedString(@"替换站点目录失败：%@（原站点已恢复）", nil),
                        moveError.localizedDescription ?: NSLocalizedString(@"未知错误", nil)]);
                } else {
                    if (hadOld && [fm fileExistsAtPath:oldWWW]) {
                        [fm removeItemAtPath:backupWWW error:nil];
                        [fm moveItemAtPath:oldWWW toPath:backupWWW error:nil];
                        report[@"hasBackup"] = @YES;
                    } else {
                        [fm removeItemAtPath:oldWWW error:nil];
                    }
                    long long count = 0;
                    unsigned long long bytes = 0;
                    HSDirectoryStats(www, &count, &bytes);
                    fileCount = count;
                    totalBytes = bytes;
                }
            }
            if (ok && !fullBackupManifest) {
                // 新站导入成功：旧备份的待恢复存储不得再应用
                // 到新站（审计 P1）。
                [fm removeItemAtPath:[profileDir
                    stringByAppendingPathComponent:
                        @"pending-restore.json"] error:nil];
            }
            if (ok && fullBackupManifest) {
                NSString *backupName = HSSanitizedDisplayString(
                    fullBackupManifest[@"profile"][@"name"], 120);
                if (createdNewProfile && backupName.length &&
                    snapshotNewName.length == 0) {
                    dispatch_sync(dispatch_get_main_queue(), ^{
                        [self renameProfile:[self profileWithID:profileID]
                                     toName:backupName];
                        profileName = backupName;
                        report[@"profileName"] = backupName;
                    });
                }
            }
            if (ok && createdNewProfile) {
                // Adopt backup package's profile name when user left it blank.
                NSString *metaPath = [staging
                    stringByAppendingPathComponent:@"profile.json"];
                NSData *metaData = HSLimitedFileData(metaPath, 256 * 1024, NULL);
                id metaParsed = metaData ? HSParseJSONData(metaData) : nil;
                NSDictionary *meta =
                    [metaParsed isKindOfClass:NSDictionary.class]
                        ? metaParsed : nil;
                NSString *backupName =
                    HSSanitizedDisplayString(meta[@"name"], 120);
                if (backupName.length && snapshotNewName.length == 0) {
                    dispatch_sync(dispatch_get_main_queue(), ^{
                        [self renameProfile:[self profileWithID:profileID]
                                     toName:backupName];
                        profileName = backupName;
                        report[@"profileName"] = backupName;
                    });
                }
            }
            if (ok && createdNewProfile && pkgManifest &&
                [pkgManifest[@"name"] length] &&
                snapshotNewName.length == 0) {
                NSString *pkgName = pkgManifest[@"name"];
                dispatch_sync(dispatch_get_main_queue(), ^{
                    [self renameProfile:[self profileWithID:profileID]
                                 toName:pkgName];
                    profileName = pkgName;
                    report[@"profileName"] = pkgName;
                });
            }
            if (ok && pkgManifest) {
                // Keep the package icon beside the profile (not in
                // www) so list/home badges survive site swaps.
                NSString *iconRelative =
                    HSPackageSafeRelativePath(pkgManifest[@"icon"]);
                NSString *iconExt =
                    iconRelative.pathExtension.lowercaseString;
                NSSet<NSString *> *iconExts = [NSSet setWithArray:
                    @[@"png", @"jpg", @"jpeg", @"gif", @"webp"]];
                NSString *iconSource = iconRelative.length
                    ? [staging stringByAppendingPathComponent:iconRelative]
                    : nil;
                NSDictionary *iconAttrs = iconSource
                    ? [fm attributesOfItemAtPath:iconSource error:nil] : nil;
                if ([iconExts containsObject:iconExt] &&
                    [iconAttrs[NSFileSize] unsignedLongLongValue] > 0 &&
                    [iconAttrs[NSFileSize] unsignedLongLongValue] <=
                        5 * 1024 * 1024 &&
                    HSSafeImageAtPath(iconSource, 256)) {
                    NSString *fileName = [@"pkg-icon."
                        stringByAppendingString:iconExt];
                    NSString *stagedIcon = [profileDir
                        stringByAppendingPathComponent:@".pkg-icon-tmp"];
                    [fm removeItemAtPath:stagedIcon error:nil];
                    if ([fm copyItemAtPath:iconSource toPath:stagedIcon
                                     error:nil]) {
                        // Only now retire the previous icon files.
                        for (NSString *old in
                             [fm contentsOfDirectoryAtPath:profileDir error:nil] ?: @[]) {
                            if ([old hasPrefix:@"pkg-icon."])
                                [fm removeItemAtPath:[profileDir
                                    stringByAppendingPathComponent:old] error:nil];
                        }
                        if ([fm moveItemAtPath:stagedIcon
                                        toPath:[profileDir
                                            stringByAppendingPathComponent:fileName]
                                         error:nil])
                            pkgIconFileName = fileName;
                    }
                    [fm removeItemAtPath:stagedIcon error:nil];
                }
            }
            [fm removeItemAtPath:staging error:nil];
        } else {
            error = ShellError([NSString stringWithFormat:
                NSLocalizedString(@"不支持的文件类型（.%@）。请选择 .html、.zip 整站包、.stardock 星坞包、配置备份包，或整个文件夹。", nil),
                ext.length ? ext : @"?"]);
        }

        if (scoped) [url stopAccessingSecurityScopedResource];
        if (ok && !fullBackupManifest) {
            // 单 HTML/粘贴导入同样清旧 pending（归档分支已清，
            // 重复删除无害）。
            [fm removeItemAtPath:[profileDir
                stringByAppendingPathComponent:
                    @"pending-restore.json"] error:nil];
        }
        report[@"fileCount"] = @(fileCount);
        report[@"totalBytes"] = @(totalBytes);
        report[@"skipped"] = @(skipped);
        report[@"entry"] = entryRel;
        if (ok && pkgManifest) {
            report[@"pkgName"] = pkgManifest[@"name"] ?: @"";
            report[@"pkgVersion"] = pkgManifest[@"version"] ?: @"";
        }
        report[@"duration"] = @(-started.timeIntervalSinceNow);
        if (ok) {
            NSString *title = [self extractSiteTitle:
                [www stringByAppendingPathComponent:@"index.html"]];
            if (title) report[@"siteTitle"] = title;
            // Backup-package name adoption for brand-new profiles.
            dispatch_sync(dispatch_get_main_queue(), ^{
                for (NSMutableDictionary *p in self.profiles) {
                    if ([p[@"id"] isEqualToString:profileID]) {
                        p[@"importedAt"] = @(NSDate.date.timeIntervalSince1970);
                        p[@"fileCount"] = @(fileCount);
                        p[@"siteBytes"] = @(totalBytes);
                        if (title) p[@"siteTitle"] = title;
                        if (pkgManifest) {
                            p[@"pkgFormatVersion"] = @1;
                            p[@"pkgName"] = pkgManifest[@"name"] ?: @"";
                            p[@"pkgVersion"] = pkgManifest[@"version"] ?: @"";
                            p[@"pkgAuthor"] = pkgManifest[@"author"] ?: @"";
                            p[@"pkgDescription"] =
                                pkgManifest[@"description"] ?: @"";
                            p[@"pkgEntry"] = pkgManifest[@"entry"] ?: @"index.html";
                            p[@"pkgPermissions"] =
                                pkgManifest[@"permissions"] ?: @[];
                            [p removeObjectForKey:@"pkgUndeclared"];
                            if ([pkgManifest[@"id"] length])
                                p[@"pkgId"] = pkgManifest[@"id"];
                            else
                                [p removeObjectForKey:@"pkgId"];
                            // Keep user toggles for still-declared
                            // permissions; new ones default on
                            // (shown in the import diff).
                            NSDictionary *prevGranted =
                                [p[@"pkgGranted"]
                                    isKindOfClass:NSDictionary.class]
                                    ? p[@"pkgGranted"] : nil;
                            NSMutableDictionary *granted =
                                [NSMutableDictionary dictionary];
                            for (NSString *perm in
                                    p[@"pkgPermissions"])
                                granted[perm] =
                                    prevGranted[perm] ?: @YES;
                            p[@"pkgGranted"] = granted;
                            NSMutableDictionary *tiers =
                                [HSDefaultTiers(
                                    p[@"pkgPermissions"])
                                    mutableCopy];
                            NSDictionary *prevTiers =
                                [p[@"pkgTiers"]
                                    isKindOfClass:NSDictionary.class]
                                    ? p[@"pkgTiers"] : nil;
                            for (NSString *perm in prevTiers)
                                if ([p[@"pkgPermissions"]
                                        containsObject:perm])
                                    tiers[perm] = prevTiers[perm];
                            p[@"pkgTiers"] = tiers;
                            if ([pkgManifest[@"networkAllowlist"]
                                    isKindOfClass:NSArray.class])
                                p[@"pkgNetworkAllowlist"] =
                                    pkgManifest[@"networkAllowlist"];
                            else
                                [p removeObjectForKey:
                                    @"pkgNetworkAllowlist"];
                            if ([pkgManifest[@"permissionReasons"]
                                    isKindOfClass:NSDictionary.class])
                                p[@"pkgPermissionReasons"] =
                                    pkgManifest[@"permissionReasons"];
                            NSMutableArray *log =
                                [HSPruneLog(p[@"pkgAccessLog"])
                                    mutableCopy];
                            [log addObject:HSEncodeLogEntry(
                                @"diff", nil, nil, nil, @"import")];
                            p[@"pkgAccessLog"] = HSPruneLog(log);
                            p[@"pkgLan"] = pkgManifest[@"lan"] ?: @{};
                            p[@"pkgMinAppVersion"] =
                                pkgManifest[@"minAppVersion"] ?: @"";
                            p[@"pkgThemeColor"] =
                                pkgManifest[@"themeColor"] ?: @"";
                            if (pkgIconFileName)
                                p[@"pkgIconPath"] = pkgIconFileName;
                            else
                                [p removeObjectForKey:@"pkgIconPath"];
                        } else if (inlineData || url) {
                            // A plain (non-package) import replaces any
                            // previous package identity, and records
                            // the undeclared defaults as its effective
                            // permission set (not unrestricted).
                            for (NSString *key in @[@"pkgFormatVersion",
                                     @"pkgName", @"pkgVersion", @"pkgAuthor",
                                     @"pkgDescription", @"pkgEntry",
                                     @"pkgLan",
                                     @"pkgMinAppVersion", @"pkgThemeColor",
                                     @"pkgIconPath"])
                                [p removeObjectForKey:key];
                            p[@"pkgPermissions"] =
                                HSUndeclaredDefaultPermissions();
                            p[@"pkgUndeclared"] = @YES;
                            for (NSString *key in @[@"pkgId",
                                     @"pkgGranted", @"pkgTiers",
                                     @"pkgNetworkAllowlist",
                                     @"pkgPermissionReasons"])
                                [p removeObjectForKey:key];
                        }
                        [p removeObjectForKey:@"interactionState"];
                        [p removeObjectForKey:@"lastURL"];
                        [self clearSuspendedStateForProfileID:profileID];
                        [self clearSavedPageStateForProfileID:profileID];
                        [self writeProfileMeta:p];
                    }
                }
                // 导入成功关键路径同步落盘（防抖窗口崩溃会让
                // 新配置成孤儿/入口回退，审计 P1）；失败明确
                // 报错，不报导入成功。
                if (![self saveProfilesNow])
                    report[@"saveFailed"] = @YES;
            });
            if (report[@"saveFailed"]) {
                ok = NO;
                error = ShellError(NSLocalizedString(@"站点已写入，但配置落盘失败，请重试导入。", nil));
            }
        }
        HSLog(NSLocalizedString(@"导入%@ 来源=%@ 目标=%@ 文件=%lld 大小=%@ 跳过=%lld %@", nil),
              ok ? NSLocalizedString(@"成功", nil) : NSLocalizedString(@"失败", nil),
              inlineData ? NSLocalizedString(@"粘贴/剪贴板HTML", nil) : (url.lastPathComponent ?: NSLocalizedString(@"(无)", nil)),
              profileName, fileCount,
              HSByteString(totalBytes), skipped,
              ok ? @"" : (error.localizedDescription ?: @""));
        dispatch_async(dispatch_get_main_queue(), ^{
            if (!ok && createdNewProfile && profileID &&
                ![self profileHasSite:profileID] && self.profiles.count > 1 &&
                ![profileID isEqualToString:self.currentProfileID]) {
                [self deleteProfile:[self profileWithID:profileID]];
            }
            self.importInProgress = NO;
            _activeImportJob = nil;
            endBgTask();
            if (ok) {
                if ([profileID isEqualToString:self.currentProfileID]) {
                    [self loadCurrentProfilePage];
                }
                [self teachDockIfNeeded];
            }
            if (completion) completion(ok, report, error);
        });
    });
}
- (void)backupIndexForProfileDir:(NSString *)profileDir www:(NSString *)www {
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *index = [www stringByAppendingPathComponent:@"index.html"];
    if (![fm fileExistsAtPath:index]) return;
    NSString *backup = [profileDir stringByAppendingPathComponent:@"backup-index.html"];
    [fm removeItemAtPath:backup error:nil];
    [fm copyItemAtPath:index toPath:backup error:nil];
}
- (void)cleanWWW:(NSString *)www keepingIndex:(BOOL)keepIndex {
    NSFileManager *fm = NSFileManager.defaultManager;
    for (NSString *entry in [fm contentsOfDirectoryAtPath:www error:nil] ?: @[]) {
        if (keepIndex && [entry isEqualToString:@"index.html"]) continue;
        [fm removeItemAtPath:[www stringByAppendingPathComponent:entry] error:nil];
    }
}
// 国内便利包下载入口：已下载包按 sha256 离线缓存（命中复验
// 大小+哈希，断网可重装）；未命中镜像优先候选逐条下载（目录页
// 已多源竞速，原生二次下载失败自动切换备用镜像），整轮失败
// 弱网退避重试一轮。哈希/大小不符换下一条镜像，全部不符才
// 按校验失败拒绝——镜像只送达，可信靠深链 pin，不回退。
- (NSString *)catalogCachePathForSHA256:(NSString *)sha {
    if (sha.length != 64) return nil;
    NSCharacterSet *hex = [NSCharacterSet
        characterSetWithCharactersInString:@"0123456789abcdefABCDEF"];
    if ([sha rangeOfCharacterFromSet:hex.invertedSet].location
            != NSNotFound) return nil;
    NSString *caches = NSSearchPathForDirectoriesInDomains(
        NSCachesDirectory, NSUserDomainMask, YES).firstObject;
    NSString *dir = [caches stringByAppendingPathComponent:
        @"catalog-cache"];
    [NSFileManager.defaultManager createDirectoryAtPath:dir
        withIntermediateDirectories:YES attributes:nil error:nil];
    return [dir stringByAppendingPathComponent:
        [sha.lowercaseString stringByAppendingString:@".stardock"]];
}
- (void)storeCatalogCacheFromPath:(NSString *)path
                           sha256:(NSString *)sha {
    NSString *cachePath = [self catalogCachePathForSHA256:sha];
    if (!cachePath || !path) return;
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *tmp = [cachePath stringByAppendingString:@".tmp"];
    [fm removeItemAtPath:tmp error:nil];
    if (![fm copyItemAtPath:path toPath:tmp error:nil]) return;
    [fm removeItemAtPath:cachePath error:nil];
    if (![fm moveItemAtPath:tmp toPath:cachePath error:nil]) {
        [fm removeItemAtPath:tmp error:nil];
        return;
    }
    // 淘汰：最多 20 件 / 256MB，最久未用先删
    NSString *dir = cachePath.stringByDeletingLastPathComponent;
    NSArray<NSString *> *files = [fm contentsOfDirectoryAtPath:dir
                                                         error:nil];
    NSMutableArray<NSDictionary *> *entries = [NSMutableArray array];
    for (NSString *f in files) {
        if (![f hasSuffix:@".stardock"] || f.length != 74) continue;
        NSString *full = [dir stringByAppendingPathComponent:f];
        NSDictionary *attrs = [fm attributesOfItemAtPath:full
                                                   error:nil];
        [entries addObject:@{@"path": full,
            @"size": attrs[NSFileSize] ?: @0,
            @"at": attrs[NSFileModificationDate] ?: NSDate.distantPast}];
    }
    [entries sortUsingComparator:^NSComparisonResult(
            NSDictionary *a, NSDictionary *b) {
        return [b[@"at"] compare:a[@"at"]];
    }];
    unsigned long long total = 0;
    for (NSUInteger i = 0; i < entries.count; i++) {
        total += [entries[i][@"size"] unsignedLongLongValue];
        if (i >= 20 || total > 256ULL * 1024 * 1024) {
            [fm removeItemAtPath:entries[i][@"path"] error:nil];
        }
    }
}
- (void)downloadAndImportURL:(NSURL *)remoteURL
                     options:(NSDictionary *)options
                         job:(ImportJob *)job
                   presenter:(UIViewController *)presenter
                  completion:(void (^)(BOOL, NSDictionary *, NSError *))completion {
    NSString *expectedSHA256 = options[@"expectedSHA256"];
    NSNumber *expectedSize = options[@"expectedSize"];
    if ([expectedSHA256 isKindOfClass:NSString.class]
            && expectedSHA256.length == 64) {
        NSString *cachePath =
            [self catalogCachePathForSHA256:expectedSHA256];
        NSFileManager *fm = NSFileManager.defaultManager;
        if (cachePath && [fm fileExistsAtPath:cachePath]) {
            unsigned long long size = [[fm
                attributesOfItemAtPath:cachePath error:nil]
                [NSFileSize] unsignedLongLongValue];
            BOOL ok = (![expectedSize isKindOfClass:NSNumber.class]
                    || size == expectedSize.unsignedLongLongValue)
                && [HSFileSHA256Hex(cachePath) isEqualToString:
                        expectedSHA256.lowercaseString];
            if (ok) {
                [fm setAttributes:@{NSFileModificationDate: NSDate.date}
                     ofItemAtPath:cachePath error:nil];
                NSString *name = remoteURL.lastPathComponent;
                if (!name.length) name = @"package.stardock";
                NSString *tmp = [NSTemporaryDirectory()
                    stringByAppendingPathComponent:
                        [NSString stringWithFormat:@"shell-import-%@-%@",
                         [NSUUID.UUID.UUIDString substringToIndex:8],
                         name]];
                [fm removeItemAtPath:tmp error:nil];
                if ([fm copyItemAtPath:cachePath toPath:tmp
                                 error:nil]) {
                    HSLog(@"catalog package cache hit (offline)");
                    __weak typeof(self) weakSelf = self;
                    [self runImportWithSourceURL:
                            [NSURL fileURLWithPath:tmp]
                        options:options job:job presenter:presenter
                        completion:^(BOOL ok2, NSDictionary *report,
                                     NSError *err) {
                        [NSFileManager.defaultManager
                            removeItemAtPath:tmp error:nil];
                        (void)weakSelf;
                        completion(ok2, report, err);
                    }];
                    return;
                }
            } else {
                [fm removeItemAtPath:cachePath error:nil];
            }
        }
    }
    NSArray<NSURL *> *candidates = HSMirrorCandidateURLs(remoteURL);
    [self downloadAndImportCandidates:candidates index:0 round:0
        options:options job:job presenter:presenter
        completion:completion];
}
- (void)downloadAndImportCandidates:(NSArray<NSURL *> *)candidates
                              index:(NSUInteger)index
                              round:(NSUInteger)round
                            options:(NSDictionary *)options
                                job:(ImportJob *)job
                          presenter:(UIViewController *)presenter
                         completion:(void (^)(BOOL, NSDictionary *, NSError *))completion {
    if (index >= candidates.count) {
        if (round == 0 && candidates.count && !job.cancelled) {
            __weak typeof(self) weakSelf = self;
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                    (int64_t)(0.7 * NSEC_PER_SEC)),
                    dispatch_get_main_queue(), ^{
                [weakSelf downloadAndImportCandidates:candidates
                    index:0 round:1 options:options job:job
                    presenter:presenter completion:completion];
            });
            return;
        }
        completion(NO, nil, ShellError(NSLocalizedString(@"下载暂时失败（已自动切换镜像线路重试），请检查网络后重试；已缓存的包可离线重装。", nil)));
        return;
    }
    __weak typeof(self) weakSelf = self;
    [self downloadAndImportOnceURL:candidates[index] options:options
        job:job presenter:presenter
        completion:^(BOOL ok, NSDictionary *report, NSError *error) {
        if (ok || job.cancelled
                || [error.userInfo[@"hsImportStage"] boolValue]) {
            if (error && [error.userInfo[@"hsImportStage"] boolValue]) {
                error = ShellError(error.localizedDescription);
            }
            completion(ok, report, error);
            return;
        }
        HSLog(@"package download route %@ failed, switching",
              HSRouteIDForURLString(candidates[index].absoluteString));
        // 校验失败也换下一条镜像（防单镜像投毒），全失败才拒绝；
        // 最终错误由 downloadAndImportCandidates 统一中文提示，
        // 但校验类错误保留原文以便用户知晓包可能被换过。
        BOOL isVerifyError = [error.localizedDescription
                containsString:@"SHA256"]
            || [error.localizedDescription containsString:@"\u5927\u5c0f\u6821\u9a8c"]
            || [error.localizedDescription
                    containsString:@"\u5927\u5c0f\u4e0e\u6df1\u94fe"];
        if (index + 1 < candidates.count || round == 0) {
            [weakSelf downloadAndImportCandidates:candidates
                index:index + 1 round:round options:options job:job
                presenter:presenter completion:completion];
        } else if (isVerifyError) {
            completion(NO, nil, error);
        } else {
            [weakSelf downloadAndImportCandidates:candidates
                index:index + 1 round:round options:options job:job
                presenter:presenter completion:completion];
        }
    }];
}
// Download a URL to a temp file with progress, then hand to the engine.
- (void)downloadAndImportOnceURL:(NSURL *)remoteURL
                     options:(NSDictionary *)options
                         job:(ImportJob *)job
                   presenter:(UIViewController *)presenter
                  completion:(void (^)(BOOL, NSDictionary *, NSError *))completion {
    NSURLSessionConfiguration *cfg =
        [NSURLSessionConfiguration defaultSessionConfiguration];
    // Import downloads are one-shot: never serve a stale cached ZIP,
    // and do not park a large download in the shared URL cache.
    cfg.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData;
    cfg.URLCache = nil;
    cfg.timeoutIntervalForRequest = 60;
    cfg.timeoutIntervalForResource = 3600;
    cfg.HTTPMaximumConnectionsPerHost = 4;
    NSURLSession *session = [NSURLSession sessionWithConfiguration:cfg];
    __weak typeof(self) weakSelf = self;
    __block BOOL oversize = NO;
    NSURLSessionDownloadTask *task = [session downloadTaskWithURL:remoteURL
        completionHandler:^(NSURL *location, NSURLResponse *response, NSError *error) {
            [session finishTasksAndInvalidate];
            if (oversize) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    completion(NO, nil, ShellError(NSLocalizedString(@"下载文件超过 512MB 上限，已取消导入。", nil)));
                });
                return;
            }
            if (error || !location) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    completion(NO, nil, ShellError([NSString stringWithFormat:
                        NSLocalizedString(@"下载失败：%@", nil), error.localizedDescription ?: NSLocalizedString(@"未知错误", nil)]));
                });
                return;
            }
            NSHTTPURLResponse *http =
                [response isKindOfClass:NSHTTPURLResponse.class]
                    ? (NSHTTPURLResponse *)response : nil;
            // Redirect target re-check (NSURLSession follows
            // redirects itself): the final URL must not have
            // bounced a public link into loopback/LAN, nor
            // downgraded HTTPS to plaintext HTTP. Checked before
            // anything is imported.
            NSURL *finalURL = response.URL;
            if (finalURL && ![finalURL isEqual:remoteURL]) {
                BOOL initialPrivate =
                    [HSDevPushManager isPrivateHost:remoteURL.host];
                BOOL finalPrivate =
                    [HSDevPushManager isPrivateHost:finalURL.host];
                BOOL downgrade =
                    [remoteURL.scheme.lowercaseString
                        isEqualToString:@"https"] &&
                    ![finalURL.scheme.lowercaseString
                        isEqualToString:@"https"];
                BOOL privateJump = finalPrivate &&
                    (!initialPrivate ||
                     ![finalURL.host.lowercaseString
                         isEqualToString:
                             remoteURL.host.lowercaseString]);
                if (downgrade || privateJump) {
                    HSLog(@"download redirect refused %@ -> %@",
                          remoteURL.host, finalURL.host);
                    dispatch_async(dispatch_get_main_queue(), ^{
                        completion(NO, nil, ShellError(
                            NSLocalizedString(@"下载重定向跳入本机/局域网或由 HTTPS 降级为明文 HTTP，已拒绝导入。", nil)));
                    });
                    return;
                }
            }
            if (http && (http.statusCode < 200 || http.statusCode >= 300)) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    completion(NO, nil, ShellError([NSString stringWithFormat:
                        NSLocalizedString(@"下载失败：服务器返回 %ld", nil), (long)http.statusCode]));
                });
                return;
            }
            unsigned long long downloadedSize =
                [[NSFileManager.defaultManager
                    attributesOfItemAtPath:location.path error:nil]
                    [NSFileSize] unsignedLongLongValue];
            if (downloadedSize > 512ULL * 1024 * 1024) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    completion(NO, nil, ShellError(NSLocalizedString(@"下载文件超过 512MB 上限，已取消导入。", nil)));
                });
                return;
            }
            // Deep-link integrity pins (catalog/share &sha256=&size=):
            // the natively re-downloaded bytes must match exactly, or
            // nothing is imported. Checked here, before the temp file
            // is handed to the import engine.
            NSNumber *expectedSize = options[@"expectedSize"];
            if ([expectedSize isKindOfClass:NSNumber.class] &&
                downloadedSize != expectedSize.unsignedLongLongValue) {
                HSLog(NSLocalizedString(@"深链导入大小校验失败 期望=%@ 实际=%llu", nil),
                      expectedSize, downloadedSize);
                dispatch_async(dispatch_get_main_queue(), ^{
                    completion(NO, nil, ShellError(NSLocalizedString(@"下载文件大小与深链登记不一致，已取消导入。包可能被换过，请从星坞精选重新导入。", nil)));
                });
                return;
            }
            NSString *expectedSHA256 = options[@"expectedSHA256"];
            if ([expectedSHA256 isKindOfClass:NSString.class] &&
                expectedSHA256.length) {
                NSString *gotSHA256 = HSFileSHA256Hex(location.path);
                if (![gotSHA256 isEqualToString:
                        expectedSHA256.lowercaseString]) {
                    HSLog(NSLocalizedString(@"深链导入 SHA256 校验失败", nil));
                    dispatch_async(dispatch_get_main_queue(), ^{
                        completion(NO, nil, ShellError(NSLocalizedString(@"SHA256 校验失败，已取消导入。下载到的包与深链登记不一致，可能被换过，请从星坞精选重新导入。", nil)));
                    });
                    return;
                }
                HSLog(NSLocalizedString(@"深链导入 SHA256 校验通过", nil));
            }
            // 校验通过入离线缓存（按 pin 的 sha256），断网可重装
            if ([expectedSHA256 isKindOfClass:NSString.class]
                    && expectedSHA256.length == 64) {
                [weakSelf storeCatalogCacheFromPath:location.path
                                             sha256:expectedSHA256];
            }
            // Suggested filenames are server-controlled: strip any
            // path components, cap the length, whitelist the type.
            NSString *name = response.suggestedFilename.lastPathComponent;
            if (!name.length) name = remoteURL.lastPathComponent;
            name = HSSanitizedDisplayString(name, 120);
            if (!name.length) name = @"download";
            NSSet<NSString *> *allowedExts = [NSSet setWithArray:
                @[@"zip", @"stardock", @"htmlshell", @"html", @"htm",
                  @"xhtml"]];
            if (![allowedExts containsObject:name.pathExtension.lowercaseString]) {
                // Extension lost/doubled (file.html.1, mmexport<ts>):
                // sniff the downloaded bytes before guessing from
                // MIME, and rebuild a clean base name.
                NSString *sniffedKind =
                    HSImportSniffedKindAtPath(location.path);
                NSString *mime = response.MIMEType ?: @"";
                NSString *base =
                    HSSuggestedProfileNameForFileName(name);
                if (!base.length) base = @"download";
                BOOL asZip = [sniffedKind isEqualToString:@"zip"] ||
                    (!sniffedKind && [mime containsString:@"zip"]);
                name = [base stringByAppendingPathExtension:
                    asZip ? @"zip" : @"html"];
            }
            NSString *tmp = [NSTemporaryDirectory()
                stringByAppendingPathComponent:
                    [NSString stringWithFormat:@"shell-import-%@-%@",
                     [NSUUID.UUID.UUIDString substringToIndex:8], name]];
            [NSFileManager.defaultManager removeItemAtPath:tmp error:nil];
            NSError *moveError = nil;
            if (![NSFileManager.defaultManager moveItemAtPath:location.path
                                                      toPath:tmp error:&moveError]) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    completion(NO, nil, ShellError(NSLocalizedString(@"保存下载文件失败。", nil)));
                });
                return;
            }
            dispatch_async(dispatch_get_main_queue(), ^{
                [weakSelf runImportWithSourceURL:[NSURL fileURLWithPath:tmp]
                                         options:options job:job
                                       presenter:presenter
                                      completion:^(BOOL ok, NSDictionary *report,
                                                   NSError *err) {
                    [NSFileManager.defaultManager removeItemAtPath:tmp error:nil];
                    // 标记导入阶段错误：包装层不得换镜像重试
                    // （用户取消确认等绝不能重弹确认框）
                    if (!ok && err) {
                        err = [NSError errorWithDomain:@"HTMLShell"
                            code:2 userInfo:@{
                            NSLocalizedDescriptionKey:
                                err.localizedDescription ?: @"",
                            @"hsImportStage": @YES}];
                    }
                    completion(ok, report, err);
                }];
            });
        }];
    job.downloadTask = task;
    [task resume];
    // Poll progress (downloadTask.progress KVO alternative).
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        while (task.state == NSURLSessionTaskStateRunning && !job.cancelled) {
            // Streaming cap: stop the transfer as soon as it
            // passes 512MB instead of filling the disk first.
            if (task.countOfBytesReceived > 512LL * 1024 * 1024 ||
                task.countOfBytesExpectedToReceive > 512LL * 1024 * 1024) {
                oversize = YES;
                [task cancel];
                break;
            }
            if (job.progress) {
                double fraction = task.progress.fractionCompleted;
                NSString *detail = [NSString stringWithFormat:NSLocalizedString(@"正在下载… %@ / %@", nil),
                    HSByteString((unsigned long long)task.countOfBytesReceived),
                    task.countOfBytesExpectedToReceive > 0
                        ? HSByteString((unsigned long long)
                                       task.countOfBytesExpectedToReceive) : NSLocalizedString(@"未知大小", nil)];
                void (^progress)(double, NSString *) = job.progress;
                dispatch_async(dispatch_get_main_queue(), ^{
                    progress(fraction * 0.5, detail);
                });
            }
            [NSThread sleepForTimeInterval:0.25];
        }
        if (job.cancelled) [task cancel];
    });
}
/* ---------------- 完整备份（docs/full-backup.md） ----------------
 * 导出：离屏 WKWebView（该配置独立 WKWebsiteDataStore + app://
 * 同源）跑 backup-core.js 采集 localStorage/IndexedDB，Cookie
 * （含 HttpOnly）走 WKHTTPCookieStore 全量枚举，打包 ZIP：
 * backup.json + www/ + data/storage.json + data/cookies.json。
 * 恢复：导入识别 backup.json 后落 pending-restore.json，页面
 * 加载完成在源内应用。包内含登录数据，导出/恢复前均明示确认。 */
- (BOOL)askFullBackupRestoreConfirmation:(NSDictionary *)manifest
                               presenter:(UIViewController *)presenter {
    __block BOOL confirmed = NO;
    __block UIAlertController *shownAlert = nil;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);
    NSDictionary *contents = [manifest[@"contents"]
        isKindOfClass:NSDictionary.class] ? manifest[@"contents"] : @{};
    NSString *name = HSSanitizedDisplayString(
        manifest[@"profile"][@"name"], 120);
    NSString *message = [NSString stringWithFormat:
        NSLocalizedString(@"来源平台 %@，localStorage %@ 条，IndexedDB %@ 条，Cookie %@ 个（含登录状态）。将恢复站点与存储到导入目标配置。只恢复你自己导出的可信备份。", nil),
        HSStringValue(manifest[@"sourcePlatform"], 32) ?: @"?",
        contents[@"localStorageEntries"] ?: @0,
        contents[@"indexedDBRecords"] ?: @0,
        contents[@"cookies"] ?: @0];
    dispatch_async(dispatch_get_main_queue(), ^{
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:[NSString stringWithFormat:
                NSLocalizedString(@"从完整备份恢复「%@」？", nil),
                name.length ? name : NSLocalizedString(@"未命名", nil)]
            message:message
            preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"取消", nil)
            style:UIAlertActionStyleCancel
            handler:^(UIAlertAction *a) {
                dispatch_semaphore_signal(sem);
            }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"恢复", nil)
            style:UIAlertActionStyleDefault
            handler:^(UIAlertAction *a) {
                confirmed = YES;
                dispatch_semaphore_signal(sem);
            }]];
        shownAlert = alert;
        [self presentImportModalQueued:alert presenter:presenter
            cancel:^{ dispatch_semaphore_signal(sem); }];
    });
    long wait = dispatch_semaphore_wait(
        sem, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(180 * NSEC_PER_SEC)));
    if (wait != 0) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [shownAlert dismissViewControllerAnimated:YES completion:nil];
        });
        return NO;
    }
    return confirmed;
}

- (NSString *)backupCoreSource {
    NSString *path = [NSBundle.mainBundle.bundlePath
        stringByAppendingPathComponent:@"www/backup-core.js"];
    return [NSString stringWithContentsOfFile:path
        encoding:NSUTF8StringEncoding error:nil] ?: @"";
}

- (WKWebsiteDataStore *)dataStoreForProfileID:(NSString *)pid {
    (void)WKWebsiteDataStore.defaultDataStore;
    if (NSProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 17) {
        NSUUID *uuid = [[NSUUID alloc] initWithUUIDString:pid];
        if (uuid && [WKWebsiteDataStore
                respondsToSelector:@selector(dataStoreForIdentifier:)]) {
            @try {
                WKWebsiteDataStore *store =
                    [WKWebsiteDataStore dataStoreForIdentifier:uuid];
                if (store) return store;
            } @catch (NSException *e) {
                HSLog(@"backup data store exception: %@", e.reason ?: e.name);
            }
        }
    }
    if ([pid isEqualToString:self.currentProfileID] && self.webView) {
        return self.webView.configuration.websiteDataStore;
    }
    return nil; // 旧系统非当前配置无法单独采集，如实失败
}

- (void)applyPendingRestoreIfNeeded {
    if (self.pendingRestoreApplying || !self.webView) return;
    NSURL *url = self.webView.URL;
    if (![url.scheme isEqualToString:@"app"] ||
        ![url.host isEqualToString:
            [self hostForProfileID:self.currentProfileID]]) return;
    NSString *pendingPath = [[self profileDirectoryForID:
        self.currentProfileID]
        stringByAppendingPathComponent:@"pending-restore.json"];
    BOOL pendingOversize = NO;
    NSData *pendingData = HSLimitedFileData(
        pendingPath, 256 * 1024 * 1024, &pendingOversize);
    if (!pendingData && !pendingOversize &&
        ![NSFileManager.defaultManager fileExistsAtPath:pendingPath])
        return;
    id parsed = pendingData ? HSParseJSONData(pendingData) : nil;
    if (![parsed isKindOfClass:NSDictionary.class]) {
        // pending 损坏/超限：隔离 + 明确提示，不每次进站
        // 静默重试（审计 P1）。
        NSString *quarantine = [pendingPath stringByAppendingFormat:
            @".bad-%ld", (long)NSDate.date.timeIntervalSince1970];
        BOOL moved = [NSFileManager.defaultManager
            moveItemAtPath:pendingPath toPath:quarantine error:nil];
        HSLog(NSLocalizedString(@"完整备份待恢复数据损坏，已隔离 %@ moved=%d", nil),
              quarantine.lastPathComponent, moved);
        [self showAlertWithTitle:NSLocalizedString(@"完整备份存储未恢复", nil)
                         message:NSLocalizedString(@"待恢复数据已损坏并隔离，站点文件不受影响；如需恢复存储，请重新导入完整备份包。", nil)];
        return;
    }
    self.pendingRestoreApplying = YES;
    NSDictionary *pending = parsed;
    // Cookie 全量（含 HttpOnly）原生恢复
    WKHTTPCookieStore *cookieStore =
        self.webView.configuration.websiteDataStore.httpCookieStore;
    dispatch_group_t group = dispatch_group_create();
    for (id item in pending[@"cookies"]) {
        if (![item isKindOfClass:NSDictionary.class]) continue;
        NSMutableDictionary *props = [NSMutableDictionary dictionary];
        props[NSHTTPCookieName] = HSStringValue(item[@"name"], 512) ?: @"";
        props[NSHTTPCookieValue] =
            HSStringValue(item[@"value"], 8192) ?: @"";
        props[NSHTTPCookieDomain] = HSStringValue(item[@"domain"], 512)
            ?: [self hostForProfileID:self.currentProfileID];
        props[NSHTTPCookiePath] = HSStringValue(item[@"path"], 512) ?: @"/";
        // expires 为毫秒（iOS/Android 口径）；兼容桌面
        // expirationDate（秒），秒级误写也兼容。
        double expires = HSDoubleValue(item[@"expires"], 0);
        if (expires <= 0) {
            double expSec = HSDoubleValue(
                item[@"expirationDate"], 0);
            if (expSec > 0) expires = expSec * 1000.0;
        } else if (expires < 100000000000.0) {
            expires *= 1000.0;
        }
        if (expires > 0) {
            props[NSHTTPCookieExpires] =
                [NSDate dateWithTimeIntervalSince1970:expires / 1000.0];
        }
        if (HSBoolValue(item[@"secure"], NO)) {
            props[NSHTTPCookieSecure] = @"TRUE";
        }
        NSHTTPCookie *cookie = [NSHTTPCookie cookieWithProperties:props];
        if (!cookie) continue;
        dispatch_group_enter(group);
        [cookieStore setCookie:cookie completionHandler:^{
            dispatch_group_leave(group);
        }];
    }
    dispatch_group_notify(group, dispatch_get_main_queue(), ^{
        NSDictionary *storage = [pending[@"storage"]
            isKindOfClass:NSDictionary.class] ? pending[@"storage"] : @{};
        NSData *storageData = [NSJSONSerialization
            dataWithJSONObject:storage options:0 error:nil];
        NSString *storageJSON = storageData
            ? [[NSString alloc] initWithData:storageData
                encoding:NSUTF8StringEncoding] : @"{}";
        NSString *script = [NSString stringWithFormat:
            @"%@\nreturn await window.StarDockBackup.restoreStorage(%@,"
            @"{localStorage:window.localStorage,"
            @"indexedDB:window.indexedDB,document:document,"
            @"origin:location.origin});",
            [self backupCoreSource], storageJSON];
        __weak __typeof(self) weakSelf = self;
        [self.webView callAsyncJavaScript:script arguments:@{}
            inFrame:nil inContentWorld:WKContentWorld.pageWorld
            completionHandler:^(id result, NSError *error) {
                __strong __typeof(weakSelf) self2 = weakSelf;
                self2.pendingRestoreApplying = NO;
                if (error) {
                    [self2 showAlertWithTitle:
                        NSLocalizedString(@"完整备份存储恢复失败", nil)
                        message:error.localizedDescription ?: @""];
                    return;
                }
                [NSFileManager.defaultManager removeItemAtPath:pendingPath
                                                         error:nil];
                [self2 showToast:NSLocalizedString(@"完整备份存储已恢复", nil) success:YES];
                [self2.webView reload];
            }];
    });
}

- (void)exportProfile:(NSDictionary *)profile
    fromViewController:(UIViewController *)presenter {
    NSString *pid = HSStringValue(profile[@"id"], 64);
    if (!pid.length) return;
    NSString *name = HSSanitizedDisplayString(profile[@"name"], 120);
    if (!name.length) name = NSLocalizedString(@"配置", nil);
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"导出「%@」的完整备份？", nil), name]
        message:NSLocalizedString(@"备份包包含站点文件、localStorage、IndexedDB、Cookie（含登录状态）与配置元数据。拿到备份包的人可恢复你的登录状态，请妥善保管，不要随意分享。", nil)
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
        style:UIAlertActionStyleCancel handler:nil]];
    __weak __typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"导出完整备份", nil)
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *a) {
            [weakSelf performFullBackupExport:profile
                                presenter:presenter];
        }]];
    UIViewController *top = presenter ?: [self topmostViewController];
    [top presentViewController:alert animated:YES completion:nil];
}

// Share packaging (.stardock): plain by default. Encryption
// protection is an explicit second choice (never the default)
// and produces a separate .key licence file; package and key are
// shared in two separate sends, never bundled.
- (void)packShareProfile:(NSDictionary *)profile
      fromViewController:(UIViewController *)presenter {
    NSString *pid = HSStringValue(profile[@"id"], 64);
    if (!pid.length) return;
    NSString *name = HSSanitizedDisplayString(profile[@"name"], 120);
    if (!name.length) name = NSLocalizedString(@"配置", nil);
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSString *entry = HSStringValue(profile[@"pkgEntry"], 256);
    if (!entry.length ||
        ![NSFileManager.defaultManager fileExistsAtPath:
            [www stringByAppendingPathComponent:entry]])
        entry = @"index.html";
    if (![NSFileManager.defaultManager fileExistsAtPath:
            [www stringByAppendingPathComponent:entry]]) {
        [self showAlertWithTitle:NSLocalizedString(@"打包分享", nil)
            message:NSLocalizedString(@"这个配置还没有站点内容，先导入站点再打包分享。", nil)];
        return;
    }
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"打包分享「%@」", nil), name]
        message:NSLocalizedString(@"把站点文件打成 .stardock 包分享。不含 localStorage/Cookie 等登录数据；对方导入时会看到包声明的权限并确认。", nil)
        preferredStyle:UIAlertControllerStyleAlert];
    __weak __typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"普通打包分享（默认不加密）", nil)
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *a) {
            [weakSelf performPackShare:profile encrypt:NO
                             presenter:presenter];
        }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"加密保护打包（另生成 .key 钥匙）", nil)
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *a) {
            [weakSelf performPackShare:profile encrypt:YES
                             presenter:presenter];
        }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
        style:UIAlertActionStyleCancel handler:nil]];
    UIViewController *top = presenter ?: [self topmostViewController];
    [top presentViewController:alert animated:YES completion:nil];
}
- (void)performPackShare:(NSDictionary *)profile
                 encrypt:(BOOL)encrypt
               presenter:(UIViewController *)presenter {
    NSString *pid = HSStringValue(profile[@"id"], 64);
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSString *name = HSSanitizedDisplayString(profile[@"name"], 120);
    if (!name.length) name = NSLocalizedString(@"配置", nil);
    NSString *safeName = [[name componentsSeparatedByCharactersInSet:
        [NSCharacterSet characterSetWithCharactersInString:@"/\\:*?\"<>|"]]
        componentsJoinedByString:@"-"];
    if (safeName.length > 40)
        safeName = [safeName substringToIndex:40];
    NSString *stamp = [NSString stringWithFormat:@"%lld",
        (long long)(NSDate.date.timeIntervalSince1970 * 1000) %
            100000000LL];
    NSString *pkgPath = [NSTemporaryDirectory()
        stringByAppendingPathComponent:[NSString stringWithFormat:
            @"%@-%@.stardock", safeName, stamp]];
    NSString *keyPath = encrypt ? [NSTemporaryDirectory()
        stringByAppendingPathComponent:[NSString stringWithFormat:
            @"%@-%@.key", safeName, stamp]] : nil;
    NSMutableDictionary *base = [NSMutableDictionary dictionary];
    base[@"name"] = [profile[@"pkgName"] length]
        ? profile[@"pkgName"] : name;
    for (NSString *pair in @[@"pkgId:id", @"pkgVersion:version",
                             @"pkgAuthor:author",
                             @"pkgDescription:description",
                             @"pkgThemeColor:themeColor"]) {
        NSArray<NSString *> *parts =
            [pair componentsSeparatedByString:@":"];
        if ([profile[parts[0]] isKindOfClass:NSString.class] &&
            [profile[parts[0]] length])
            base[parts[1]] = profile[parts[0]];
    }
    base[@"entry"] = [profile[@"pkgEntry"] length]
        ? profile[@"pkgEntry"] : @"index.html";
    // Plain (undeclared) profiles run on network+storage; declare
    // exactly that so the packed site keeps working for recipients.
    base[@"permissions"] =
        [profile[@"pkgPermissions"] isKindOfClass:NSArray.class]
            ? profile[@"pkgPermissions"]
            : @[@"network", @"storage"];
    if ([profile[@"pkgLan"] isKindOfClass:NSDictionary.class])
        base[@"lan"] = profile[@"pkgLan"];
    if ([profile[@"pkgNetworkAllowlist"] isKindOfClass:NSArray.class])
        base[@"networkAllowlist"] = profile[@"pkgNetworkAllowlist"];
    if ([profile[@"pkgPermissionReasons"]
            isKindOfClass:NSDictionary.class])
        base[@"permissionReasons"] = profile[@"pkgPermissionReasons"];
    [self showToast:NSLocalizedString(@"正在打包…", nil)];
    dispatch_async(dispatch_get_global_queue(
            QOS_CLASS_USER_INITIATED, 0), ^{
        NSError *packError = nil;
        BOOL ok = [HSPackageCrypto packWWWDirectory:www base:base
            encrypt:encrypt packagePath:pkgPath keyPath:keyPath
            error:&packError];
        dispatch_async(dispatch_get_main_queue(), ^{
            if (!ok) {
                [self showAlertWithTitle:
                    NSLocalizedString(@"打包分享", nil)
                    message:packError.localizedDescription ?:
                        NSLocalizedString(@"打包失败，原站点未受影响。", nil)];
                return;
            }
            if (!encrypt) {
                [self sharePackFileAtPath:pkgPath presenter:presenter];
                return;
            }
            // Package and key go out separately: one dialog, two
            // explicit sends, plain warning in between.
            UIAlertController *done = [UIAlertController
                alertControllerWithTitle:
                    NSLocalizedString(@"加密包已生成", nil)
                message:NSLocalizedString(@"包和钥匙请分开渠道交付，不要同发；没有钥匙打不开，钥匙丢失无法恢复。先分享包，再单独分享钥匙。", nil)
                preferredStyle:UIAlertControllerStyleAlert];
            [done addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"分享包", nil)
                style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *a) {
                    [self sharePackFileAtPath:pkgPath
                                    presenter:presenter];
                }]];
            [done addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"分享钥匙", nil)
                style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *a) {
                    [self sharePackFileAtPath:keyPath
                                    presenter:presenter];
                }]];
            [done addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"完成", nil)
                style:UIAlertActionStyleCancel handler:nil]];
            UIViewController *top = presenter ?:
                [self topmostViewController];
            [top presentViewController:done animated:YES
                            completion:nil];
        });
    });
}
- (void)sharePackFileAtPath:(NSString *)path
                  presenter:(UIViewController *)presenter {
    if (!presenter) presenter = [self topmostViewController];
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:@[[NSURL fileURLWithPath:path]]
        applicationActivities:nil];
    share.popoverPresentationController.sourceView = presenter.view;
    share.popoverPresentationController.sourceRect = CGRectMake(
        presenter.view.bounds.size.width / 2,
        presenter.view.bounds.size.height / 2, 1, 1);
    [presenter presentViewController:share animated:YES completion:nil];
}
- (void)performFullBackupExport:(NSDictionary *)profile
                      presenter:(UIViewController *)presenter {
    NSString *pid = HSStringValue(profile[@"id"], 64);
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSString *name = HSSanitizedDisplayString(profile[@"name"], 120);
    if (!name.length) name = NSLocalizedString(@"配置", nil);
    WKWebsiteDataStore *store = [self dataStoreForProfileID:pid];
    if (!store) {
        [self showAlertWithTitle:NSLocalizedString(@"导出失败", nil)
            message:NSLocalizedString(@"此系统版本无法单独采集非当前配置的存储，请切换到该配置再导出完整备份。", nil)];
        return;
    }
    [self showToast:NSLocalizedString(@"正在采集存储并打包完整备份…", nil)];
    // 离屏 WebView：同配置数据存储 + app:// 同源，加载站点入口
    WKWebViewConfiguration *config =
        [[WKWebViewConfiguration alloc] init];
    config.websiteDataStore = store;
    LocalSchemeHandler *handler = [[LocalSchemeHandler alloc] init];
    handler.rootDirectory = www;
    handler.expectedHost = [self hostForProfileID:pid];
    [config setURLSchemeHandler:handler forURLScheme:@"app"];
    self.backupSchemeHandler = handler;
    WKWebView *backupView = [[WKWebView alloc]
        initWithFrame:CGRectMake(0, 0, 400, 300) configuration:config];
    self.backupWebView = backupView;
    NSString *urlString = [NSString stringWithFormat:
        @"app://%@/index.html", [self hostForProfileID:pid]];
    [backupView loadRequest:[NSURLRequest
        requestWithURL:[NSURL URLWithString:urlString]
        cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
        timeoutInterval:30]];
    __weak __typeof(self) weakSelf = self;
    // 等加载完成（轮询，30s 超时）后在源内采集
    __block NSInteger attempts = 0;
    __block void (^poll)(void);
    poll = ^{
        __strong __typeof(weakSelf) self2 = weakSelf;
        if (!self2 || self2.backupWebView != backupView) return;
        if (backupView.loading && attempts++ < 60) {
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                (int64_t)(0.5 * NSEC_PER_SEC)),
                dispatch_get_main_queue(), poll);
            return;
        }
        NSString *script = [NSString stringWithFormat:
            @"%@\nreturn await window.StarDockBackup.dumpStorage("
            @"{localStorage:window.localStorage,"
            @"indexedDB:window.indexedDB,document:document,"
            @"origin:location.origin});",
            [self2 backupCoreSource]];
        [backupView callAsyncJavaScript:script arguments:@{}
            inFrame:nil inContentWorld:WKContentWorld.pageWorld
            completionHandler:^(id result, NSError *error) {
                __strong __typeof(weakSelf) self3 = weakSelf;
                if (!self3) return;
                self3.backupWebView = nil;
                self3.backupSchemeHandler = nil;
                if (error || ![result isKindOfClass:NSDictionary.class]) {
                    [self3 showAlertWithTitle:
                        NSLocalizedString(@"导出失败", nil)
                        message:error.localizedDescription ?:
                            NSLocalizedString(@"存储采集失败。", nil)];
                    return;
                }
                [store.httpCookieStore getAllCookies:
                    ^(NSArray<NSHTTPCookie *> *cookies) {
                    NSMutableArray *cookieList = [NSMutableArray array];
                    for (NSHTTPCookie *c in cookies) {
                        NSMutableDictionary *item =
                            [NSMutableDictionary dictionary];
                        item[@"name"] = c.name ?: @"";
                        item[@"value"] = c.value ?: @"";
                        item[@"domain"] = c.domain ?: @"";
                        item[@"path"] = c.path ?: @"/";
                        item[@"secure"] = @(c.secure);
                        item[@"httpOnly"] = @(c.HTTPOnly);
                        if (c.expiresDate) {
                            item[@"expires"] = @((long long)
                                (c.expiresDate.timeIntervalSince1970
                                    * 1000));
                        }
                        [cookieList addObject:item];
                    }
                    [self3 finishFullBackupExport:profile
                        storage:result cookies:cookieList
                        presenter:presenter];
                }];
            }];
    };
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
        (int64_t)(0.5 * NSEC_PER_SEC)), dispatch_get_main_queue(), poll);
}

- (void)finishFullBackupExport:(NSDictionary *)profile
                       storage:(NSDictionary *)storage
                       cookies:(NSArray *)cookies
                     presenter:(UIViewController *)presenter {
    NSString *pid = HSStringValue(profile[@"id"], 64);
    NSString *www = [self wwwDirectoryForProfileID:pid];
    NSString *name = HSSanitizedDisplayString(profile[@"name"], 120);
    if (!name.length) name = NSLocalizedString(@"配置", nil);
    NSString *safeName = [[name componentsSeparatedByCharactersInSet:
        [NSCharacterSet characterSetWithCharactersInString:@"/\\:*?\"<>|"]]
        componentsJoinedByString:@"-"];
    NSString *outPath = [NSTemporaryDirectory()
        stringByAppendingPathComponent:
            [NSString stringWithFormat:@"%@.sdbackup.zip", safeName]];
    dispatch_async(dispatch_get_global_queue(
            QOS_CLASS_USER_INITIATED, 0), ^{
        NSFileManager *fm = NSFileManager.defaultManager;
        [fm removeItemAtPath:outPath error:nil];
        // 统计站点文件
        long long siteFiles = 0;
        unsigned long long siteBytes = 0;
        NSDirectoryEnumerator *counter = [fm enumeratorAtPath:www];
        NSString *rel;
        while ((rel = [counter nextObject])) {
            NSDictionary *attrs = counter.fileAttributes;
            if (![attrs[NSFileType]
                    isEqualToString:NSFileTypeRegular]) continue;
            siteFiles++;
            siteBytes += [attrs[NSFileSize] unsignedLongLongValue];
        }
        NSInteger idbRecords = 0;
        for (id db in storage[@"indexedDB"]) {
            if (![db isKindOfClass:NSDictionary.class]) continue;
            for (id storeItem in db[@"stores"]) {
                if ([storeItem isKindOfClass:NSDictionary.class]) {
                    idbRecords += [storeItem[@"records"] count];
                }
            }
        }
        NSString *appVersion = NSBundle.mainBundle
            .infoDictionary[@"CFBundleShortVersionString"] ?: @"";
        NSDictionary *manifest = @{
            @"format": @"stardock-full-backup",
            @"formatVersion": @1,
            @"exportedAt": @((long long)
                (NSDate.date.timeIntervalSince1970 * 1000)),
            @"sourcePlatform": @"ios",
            @"appVersion": appVersion,
            @"profile": @{
                @"id": pid, @"name": name, @"entry": @"index.html",
                @"created": @(HSDoubleValue(profile[@"created"], 0)),
                @"importedAt": @(HSDoubleValue(
                    profile[@"importedAt"], 0)),
                @"siteTitle": HSSanitizedDisplayString(
                    profile[@"siteTitle"], 120) ?: @""},
            @"contents": @{
                @"siteFiles": @(siteFiles),
                @"siteBytes": @(siteBytes),
                @"localStorageEntries":
                    @([storage[@"localStorage"] count]),
                @"indexedDBDatabases":
                    @([storage[@"indexedDB"] count]),
                @"indexedDBRecords": @(idbRecords),
                @"cookies": @(cookies.count),
                @"indexedDBEnumeration":
                    HSStringValue(storage[@"enumeration"], 64)
                        ?: @"unavailable"},
            // completeness 按实际采集如实标注（审计 P1）：
            // IndexedDB 枚举不可用时库清单未知；localStorage
            // 以转储确有数组为准；Cookie 经 httpCookieStore
            // 全量采集（含 HttpOnly）才报完整。
            @"completeness": @{
                @"site": @(siteFiles > 0),
                @"localStorage":
                    @([storage[@"localStorage"]
                        isKindOfClass:NSArray.class]),
                @"indexedDB":
                    @(![HSStringValue(storage[@"enumeration"], 64)
                        isEqualToString:@"unavailable"] &&
                      [storage[@"indexedDB"]
                          isKindOfClass:NSArray.class]),
                @"cookies": @YES,
                @"config": @YES},
            @"notes": @[NSLocalizedString(@"包内含登录数据，妥善保管", nil)]};
        NSData *manifestData = [NSJSONSerialization
            dataWithJSONObject:manifest options:0 error:nil];
        NSData *storageData = [NSJSONSerialization
            dataWithJSONObject:storage options:0 error:nil];
        NSData *cookiesData = [NSJSONSerialization
            dataWithJSONObject:cookies options:0 error:nil];
        hs_zip_writer *writer = hs_zip_create(outPath.UTF8String);
        BOOL ok = writer != NULL && manifestData && storageData
            && cookiesData;
        if (ok) {
            ok = hs_zip_add_data(writer, "backup.json",
                    manifestData.bytes, manifestData.length) == 0
                && hs_zip_add_data(writer, "data/storage.json",
                    storageData.bytes, storageData.length) == 0
                && hs_zip_add_data(writer, "data/cookies.json",
                    cookiesData.bytes, cookiesData.length) == 0;
        }
        if (ok) {
            NSDirectoryEnumerator *en = [fm enumeratorAtPath:www];
            long long exportedFiles = 0;
            unsigned long long exportedBytes = 0;
            while (ok && (rel = [en nextObject])) {
                NSDictionary *attrs = en.fileAttributes;
                if (![attrs[NSFileType]
                        isEqualToString:NSFileTypeRegular]) continue;
                exportedFiles++;
                exportedBytes +=
                    [attrs[NSFileSize] unsignedLongLongValue];
                if (exportedFiles > 50000 ||
                    exportedBytes > 2ULL * 1024 * 1024 * 1024) {
                    ok = NO;
                    break;
                }
                NSString *arc = [@"www/" stringByAppendingString:rel];
                ok = hs_zip_add_file(writer, arc.UTF8String,
                    [www stringByAppendingPathComponent:rel].UTF8String)
                    == 0;
            }
        }
        if (writer) {
            if (ok) ok = hs_zip_finish(writer) == 0;
            else hs_zip_abort(writer);
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            if (!ok) {
                [self showAlertWithTitle:
                    NSLocalizedString(@"导出失败", nil)
                    message:NSLocalizedString(@"打包完整备份时出错。", nil)];
                return;
            }
            UIActivityViewController *share =
                [[UIActivityViewController alloc]
                    initWithActivityItems:@[[NSURL
                        fileURLWithPath:outPath]]
                    applicationActivities:nil];
            share.popoverPresentationController.sourceView =
                presenter.view;
            share.popoverPresentationController.sourceRect =
                CGRectMake(presenter.view.bounds.size.width / 2,
                    presenter.view.bounds.size.height / 2, 1, 1);
            [presenter presentViewController:share animated:YES
                                  completion:nil];
            [self showToast:NSLocalizedString(@"完整备份已生成，可保存到「文件」或分享", nil)
                success:YES];
        });
    });
}

#pragma mark Navigation / UI delegate

- (void)confirmExternalAppURL:(NSURL *)url {
    // External app link: confirm with the full target shown.
    NSString *target = url.absoluteString;
    if (target.length > 160) target = [[target substringToIndex:160]
        stringByAppendingString:@"…"];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"打开外部 App？", nil)
                         message:[NSString stringWithFormat:
                             NSLocalizedString(@"网页想打开：\n%@", nil), target]
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"打开", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        [UIApplication.sharedApplication openURL:url options:@{}
                               completionHandler:^(BOOL success) {
            if (!success) {
                [self showToast:NSLocalizedString(@"没有能打开这个链接的 App", nil)];
            }
        }];
    }]];
    [self presentAlertQueued:alert];
}
- (void)webView:(WKWebView *)webView
    decidePolicyForNavigationAction:(WKNavigationAction *)navigationAction
                    decisionHandler:(void (^)(WKNavigationActionPolicy))decisionHandler {
    NSURL *url = navigationAction.request.URL;
    NSString *scheme = url.scheme.lowercaseString ?: @"";
    // Three distinct identities, never one bucket: the catalog
    // sheet, popups, and the profile's main web view. Anything
    // else (off-screen/backup web views) gets no navigation here.
    if (webView == _catalogWebView) {
        // Catalog: bundled file page only. Import/share taps route
        // into the confirm-first deep-link flow; remote links leave
        // through the external-app confirmation, never in-sheet,
        // and catalog content inherits no profile permissions.
        if ([scheme isEqualToString:@"stardock"]) {
            decisionHandler(WKNavigationActionPolicyCancel);
            if ([url.host.lowercaseString isEqualToString:@"share-card"]) {
                NSMutableDictionary<NSString *, NSString *> *params =
                    [NSMutableDictionary dictionary];
                NSURLComponents *components = [NSURLComponents
                    componentsWithURL:url resolvingAgainstBaseURL:NO];
                for (NSURLQueryItem *item in components.queryItems) {
                    if (item.name.length && item.value &&
                        params.count < 8)
                        params[item.name] = item.value;
                }
                [self presentShareCardWithName:params[@"name"]
                                        author:params[@"author"]
                                   description:params[@"desc"]
                                     catalogID:params[@"id"]
                                       iconURL:params[@"icon"]
                            fromViewController:
                                [self topmostViewController]];
                return;
            }
            [[self topmostViewController]
                dismissViewControllerAnimated:YES completion:^{
                    [self handleDeepLinkURL:url];
                }];
            return;
        }
        if ([scheme isEqualToString:@"file"]) {
            NSString *www = [[NSBundle.mainBundle.bundlePath
                stringByAppendingPathComponent:@"www"]
                stringByStandardizingPath];
            NSString *path = url.path.stringByStandardizingPath ?: @"";
            decisionHandler([path hasPrefix:
                [www stringByAppendingString:@"/"]]
                ? WKNavigationActionPolicyAllow
                : WKNavigationActionPolicyCancel);
            return;
        }
        decisionHandler(WKNavigationActionPolicyCancel);
        if (([scheme isEqualToString:@"https"] ||
             [scheme isEqualToString:@"http"]) && url.host.length)
            [self confirmExternalAppURL:url];
        return;
    }
    BOOL isPopup = [_popupWebViews containsObject:webView];
    if (webView != self.webView && !isPopup) {
        decisionHandler(WKNavigationActionPolicyCancel);
        return;
    }
    // Cross-profile app:// navigation alignment (main web view).
    // A top-level navigation to another profile's origin -- a page
    // linking to a copied app:// URL, restored history from before
    // a switch, a shortcut/deep link landing mid-switch -- used to
    // be allowed here and then die as a bare "403 跨配置访问" page
    // in the scheme handler, and the dead URL was even saved as
    // this profile's restore point. Now: another existing profile
    // means switch to it (its own root/host/data store, so
    // localStorage never crosses) and open the requested page
    // there; an unknown/deleted profile explains itself with a
    // way back; a subframe may never navigate into another
    // profile (isolation unchanged). The __sd_home/__sd_site
    // markers are the friendly error page's way-back buttons.
    if (webView == self.webView && [scheme isEqualToString:@"app"]) {
        NSString *currentHost =
            [self hostForProfileID:self.currentProfileID];
        BOOL mainFrame = !navigationAction.targetFrame ||
            navigationAction.targetFrame.isMainFrame;
        if (mainFrame && url.port == nil &&
            [url.host.lowercaseString isEqualToString:currentHost] &&
            ([url.query isEqualToString:@"__sd_home=1"] ||
             [url.query isEqualToString:@"__sd_site=1"])) {
            decisionHandler(WKNavigationActionPolicyCancel);
            if ([url.query isEqualToString:@"__sd_home=1"])
                [self loadGuideHomePage];
            else
                [self goHome];
            return;
        }
        if (![url.host.lowercaseString isEqualToString:currentHost] ||
            url.port != nil) {
            if (!mainFrame) {
                decisionHandler(WKNavigationActionPolicyCancel);
                return;
            }
            NSString *targetID = [self profileIDForHost:url.host];
            decisionHandler(WKNavigationActionPolicyCancel);
            if (!targetID) {
                UIAlertController *alert = [UIAlertController
                    alertControllerWithTitle:
                        NSLocalizedString(@"这个页面属于另一个配置", nil)
                    message:NSLocalizedString(@"它不在当前配置里（可能已被删除，或链接来自另一个星坞）。你的站点和数据都还在，从下面回去即可。", nil)
                    preferredStyle:UIAlertControllerStyleAlert];
                __weak typeof(self) weakSelf = self;
                [alert addAction:[UIAlertAction
                    actionWithTitle:NSLocalizedString(@"返回主界面", nil)
                    style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
                        [weakSelf loadGuideHomePage];
                    }]];
                [alert addAction:[UIAlertAction
                    actionWithTitle:NSLocalizedString(@"回当前站点首页", nil)
                    style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
                        [weakSelf goHome];
                    }]];
                [alert addAction:[UIAlertAction
                    actionWithTitle:NSLocalizedString(@"取消", nil)
                    style:UIAlertActionStyleCancel handler:nil]];
                [[self topmostViewController]
                    presentViewController:alert animated:YES
                               completion:nil];
                return;
            }
            if (self.importInProgress) {
                [self showToast:NSLocalizedString(@"导入正在进行，等完成后再打开那个配置的页面", nil)
                        success:NO];
                return;
            }
            // Normalize away any explicit port; keep path/query/
            // fragment so the user lands on the page they asked for.
            NSURLComponents *components =
                [NSURLComponents componentsWithURL:url
                           resolvingAgainstBaseURL:NO];
            components.port = nil;
            NSURL *targetURL = components.URL;
            if ([targetID isEqualToString:self.currentProfileID]) {
                [self.webView loadRequest:
                    [NSURLRequest requestWithURL:targetURL]];
                return;
            }
            __weak typeof(self) weakSelf = self;
            [self switchToProfileID:targetID completion:^{
                __strong typeof(weakSelf) self2 = weakSelf;
                if (!self2 ||
                    ![targetID isEqualToString:self2.currentProfileID])
                    return;
                [self2.webView loadRequest:
                    [NSURLRequest requestWithURL:targetURL]];
            }];
            return;
        }
    }
    // Main web view and popups share the profile's navigation
    // policy (network permission + allowlist, http setting,
    // external-app confirmation, downloads tier). Popups differ
    // only in having no native bridge (stripped at creation).
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    if (navigationAction.shouldPerformDownload) {
        [self authorizePermission:@"downloads" forUse:YES
                       completion:^(BOOL granted) {
            decisionHandler(granted
                ? WKNavigationActionPolicyDownload
                : WKNavigationActionPolicyCancel);
        }];
        return;
    }
    // v3.7: package without network may not navigate to http/https
    // in any frame (subresource fetch/XHR cannot be intercepted in
    // WKWebView; navigation is the part native code controls).
    if (([scheme isEqualToString:@"http"] ||
         [scheme isEqualToString:@"https"]) &&
        ![self networkHostAllowed:url.host]) {
        decisionHandler(WKNavigationActionPolicyCancel);
        return;
    }
    if ([scheme isEqualToString:@"http"] && ![defaults boolForKey:kAllowHTTP] &&
        navigationAction.navigationType == WKNavigationTypeLinkActivated) {
        decisionHandler(WKNavigationActionPolicyCancel);
        [self showAlertWithTitle:NSLocalizedString(@"已拦截 http 链接", nil)
                         message:NSLocalizedString(@"设置里关闭了「允许 http 网站」。如需打开，请先在设置中开启。", nil)];
        return;
    }
    NSSet *webSchemes = [NSSet setWithObjects:@"app", @"http", @"https",
                         @"about", @"data", @"blob", nil];
    if (scheme.length > 0 && ![webSchemes containsObject:scheme]) {
        decisionHandler(WKNavigationActionPolicyCancel);
        // Only a main-frame (or new-window) navigation may ask to
        // open an external app; subframes are cancelled silently.
        if (!navigationAction.targetFrame ||
            navigationAction.targetFrame.isMainFrame)
            [self confirmExternalAppURL:url];
        return;
    }
    decisionHandler(WKNavigationActionPolicyAllow);
}
- (void)webView:(WKWebView *)webView
    decidePolicyForNavigationResponse:(WKNavigationResponse *)navigationResponse
                    decisionHandler:(void (^)(WKNavigationResponsePolicy))decisionHandler {
    NSHTTPURLResponse *http = (NSHTTPURLResponse *)navigationResponse.response;
    NSString *disposition = nil;
    if ([http isKindOfClass:NSHTTPURLResponse.class]) {
        disposition = http.allHeaderFields[@"Content-Disposition"] ?:
                      http.allHeaderFields[@"content-disposition"];
    }
    BOOL attachment = disposition &&
        [disposition.lowercaseString containsString:@"attachment"];
    if (attachment || !navigationResponse.canShowMIMEType) {
        // Catalog/unknown web views never download under the
        // current profile's downloads permission.
        if (webView != self.webView &&
            ![_popupWebViews containsObject:webView]) {
            decisionHandler(WKNavigationResponsePolicyCancel);
            return;
        }
        [self authorizePermission:@"downloads" forUse:YES
                       completion:^(BOOL granted) {
            decisionHandler(granted
                ? WKNavigationResponsePolicyDownload
                : WKNavigationResponsePolicyCancel);
        }];
        return;
    }
    decisionHandler(WKNavigationResponsePolicyAllow);
}
- (void)webView:(WKWebView *)webView
    navigationAction:(WKNavigationAction *)navigationAction
    didBecomeDownload:(WKDownload *)download {
    download.delegate = self;
    [self showToast:NSLocalizedString(@"开始下载…", nil)];
}
- (void)webView:(WKWebView *)webView
    navigationResponse:(WKNavigationResponse *)navigationResponse
    didBecomeDownload:(WKDownload *)download {
    download.delegate = self;
    [self showToast:NSLocalizedString(@"开始下载…", nil)];
}
- (void)webView:(WKWebView *)webView didStartProvisionalNavigation:(WKNavigation *)navigation {
    if (webView == self.webView) _bridgeGeneration++;
    [self hideErrorCard];
    [self updateDockButtons];
}
- (void)webView:(WKWebView *)webView didCommitNavigation:(WKNavigation *)navigation {
    // Record the new URL early: a kill mid-load still restores here.
    if (webView == self.webView) [self saveInteractionState];
}
- (void)webView:(WKWebView *)webView didFinishNavigation:(WKNavigation *)navigation {
    if (webView == self.webView) {
        // Deliberately do NOT zero _contentTerminateCount here
        // (round-2 R2-P1-3): finish -> OOM-terminate -> reload ->
        // finish loops would never reach 3-in-60s and the circuit
        // would never open. The count decays only via the 60s
        // window in webViewWebContentProcessDidTerminate:, or an
        // explicit user retry/home.
        _lastScreenSignature = nil;
        [self pushScreenInfoToPage];
        [self pushLANStateToPage]; // v3.6
        [self pushStarDockPermissions]; // API v2 effective set
    }
    [self updateDockButtons];
    self.progressBar.alpha = 0;
    NSURL *url = webView.URL;
    if (webView == self.webView && url.host.length &&
        ([url.scheme isEqualToString:@"http"] || [url.scheme isEqualToString:@"https"])) {
        [self showDomainPill:[NSString stringWithFormat:@"%@://%@",
                              url.scheme, url.host]];
    }
    if (webView == self.webView) {
        [self saveInteractionState];
        [self restoreFormSnapshotIfNeeded];
        [self updateDockButtons];
        [self applyPendingRestoreIfNeeded];
    }
}
- (void)handleNavigationError:(NSError *)error webView:(WKWebView *)webView {
    if (error.code == NSURLErrorCancelled) return;
    if ([error.domain isEqualToString:@"WebKitErrorDomain"] && error.code == 102) return;
    HSLog(NSLocalizedString(@"导航失败 %ld %@", nil), (long)error.code, error.localizedDescription);
    if (webView != self.webView) return;
    NSString *message = error.localizedDescription ?: NSLocalizedString(@"未知错误", nil);
    if (error.code == NSURLErrorNotConnectedToInternet) {
        message = NSLocalizedString(@"没有网络连接。本地导入的站点不受影响，可回站点首页继续用。", nil);
    } else if (error.code == NSURLErrorCannotFindHost ||
               error.code == NSURLErrorDNSLookupFailed) {
        message = NSLocalizedString(@"找不到这个网站（域名解析失败），请检查链接或网络。", nil);
    } else if (error.code == NSURLErrorTimedOut) {
        message = NSLocalizedString(@"连接超时，服务器可能太慢或不可达。", nil);
    } else if (error.code == NSURLErrorSecureConnectionFailed ||
               error.code == NSURLErrorServerCertificateUntrusted) {
        message = NSLocalizedString(@"安全连接失败，网站证书可能有问题。", nil);
    }
    [self showErrorCardWithTitle:NSLocalizedString(@"页面加载失败", nil) message:message];
}
- (void)webView:(WKWebView *)webView didFailNavigation:(WKNavigation *)navigation
      withError:(NSError *)error {
    [self handleNavigationError:error webView:webView];
}
- (void)webView:(WKWebView *)webView
    didFailProvisionalNavigation:(WKNavigation *)navigation withError:(NSError *)error {
    [self handleNavigationError:error webView:webView];
}
- (void)webViewWebContentProcessDidTerminate:(WKWebView *)webView {
    HSLog(NSLocalizedString(@"WebContent 进程终止，自动重载", nil));
    if (webView != self.webView) {
        // Popup crash: close the popup, never reload-loop it and
        // never let it trip (or hide behind) the main error card.
        UIViewController *top = [self topmostViewController];
        if ([top isKindOfClass:PopupWebViewController.class] ||
            [top.navigationController.viewControllers.firstObject
                isKindOfClass:PopupWebViewController.class]) {
            [top dismissViewControllerAnimated:YES completion:nil];
        }
        [self showToast:NSLocalizedString(@"弹窗页面已崩溃，已关闭", nil)];
        return;
    }
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (now - _lastTerminateTime < 60) _contentTerminateCount++;
    else _contentTerminateCount = 1;
    _lastTerminateTime = now;
    if (_contentTerminateCount >= 3) {
        // Circuit stays open until the user explicitly retries or
        // goes home (errorRetry/errorHome reset it); the counter
        // is not silently zeroed into another crash loop.
        _terminateCircuitOpen = YES;
        [self showErrorCardWithTitle:NSLocalizedString(@"页面反复崩溃", nil)
                             message:NSLocalizedString(@"网页渲染进程连续终止。可能是页面太重或有缺陷，可重试、回站点首页，或在设置里清缓存后再试。", nil)];
        return;
    }
    if (_terminateCircuitOpen) return;
    [self showToast:NSLocalizedString(@"页面进程已重启，正在恢复…", nil)];
    [webView reload];
}
- (void)webView:(WKWebView *)webView
    didReceiveAuthenticationChallenge:(NSURLAuthenticationChallenge *)challenge
                    completionHandler:(void (^)(NSURLSessionAuthChallengeDisposition,
                                                NSURLCredential *))completionHandler {
    NSString *method = challenge.protectionSpace.authenticationMethod;
    if ([method isEqualToString:NSURLAuthenticationMethodServerTrust]) {
        SecTrustRef trust = challenge.protectionSpace.serverTrust;
        CFErrorRef trustError = NULL;
        BOOL valid = trust && SecTrustEvaluateWithError(trust, &trustError);
        if (trustError) CFRelease(trustError);
        if (valid) {
            completionHandler(NSURLSessionAuthChallengeUseCredential,
                              [NSURLCredential credentialForTrust:trust]);
            return;
        }
        // Invalid certificate: explicit user decision, never silent.
        NSString *host = challenge.protectionSpace.host;
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"证书不受信任", nil)
                             message:[NSString stringWithFormat:
                                 NSLocalizedString(@"%@ 的安全证书验证失败，可能被冒充或配置错误。仍要继续访问吗？", nil), host]
                      preferredStyle:UIAlertControllerStyleAlert];
        __block BOOL answered = NO;
        void (^answer)(BOOL) = ^(BOOL proceed) {
            if (answered) return;
            answered = YES;
            if (proceed && trust) {
                completionHandler(NSURLSessionAuthChallengeUseCredential,
                                  [NSURLCredential credentialForTrust:trust]);
            } else {
                completionHandler(NSURLSessionAuthChallengeCancelAuthenticationChallenge, nil);
            }
        };
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消访问", nil)
                                                  style:UIAlertActionStyleCancel
                                                handler:^(UIAlertAction *a) { answer(NO); }]];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"仍要继续", nil)
                                                  style:UIAlertActionStyleDestructive
                                                handler:^(UIAlertAction *a) { answer(YES); }]];
        [self presentAlertQueued:alert onCancel:^{ answer(NO); }];
        return;
    }
    if ([method isEqualToString:NSURLAuthenticationMethodHTTPBasic] ||
        [method isEqualToString:NSURLAuthenticationMethodHTTPDigest] ||
        [method isEqualToString:NSURLAuthenticationMethodNTLM]) {
        if (challenge.previousFailureCount > 2) {
            completionHandler(NSURLSessionAuthChallengeCancelAuthenticationChallenge, nil);
            return;
        }
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"需要登录", nil)
                             message:challenge.protectionSpace.host
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
            tf.placeholder = NSLocalizedString(@"用户名", nil);
        }];
        [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
            tf.placeholder = NSLocalizedString(@"密码", nil);
            tf.secureTextEntry = YES;
        }];
        __weak UIAlertController *weakAlert = alert;
        __block BOOL answered = NO;
        void (^answer)(NSURLCredential *) = ^(NSURLCredential *cred) {
            if (answered) return;
            answered = YES;
            if (cred) completionHandler(NSURLSessionAuthChallengeUseCredential, cred);
            else completionHandler(NSURLSessionAuthChallengeCancelAuthenticationChallenge, nil);
        };
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                                  style:UIAlertActionStyleCancel
                                                handler:^(UIAlertAction *a) { answer(nil); }]];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"登录", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:^(UIAlertAction *a) {
            NSString *user = weakAlert.textFields[0].text ?: @"";
            NSString *pass = weakAlert.textFields[1].text ?: @"";
            answer([NSURLCredential credentialWithUser:user password:pass
                                           persistence:NSURLCredentialPersistenceForSession]);
        }]];
        [self presentAlertQueued:alert onCancel:^{ answer(nil); }];
        return;
    }
    completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, nil);
}
- (WKWebView *)webView:(WKWebView *)webView
    createWebViewWithConfiguration:(WKWebViewConfiguration *)configuration
               forNavigationAction:(WKNavigationAction *)navigationAction
                    windowFeatures:(WKWindowFeatures *)windowFeatures {
    // window.open / target=_blank: modal popup preserving opener.
    // Bounded: at most 3 concurrent popups, at most 2 per second,
    // so a page cannot stack unbounded WebViews.
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (_openPopupCount >= 3 || now - _lastPopupTime < 0.5) {
        HSLog(NSLocalizedString(@"已拦截过多的弹窗请求", nil));
        return nil;
    }
    if (webView != self.webView &&
        ![_popupWebViews containsObject:webView])
        return nil; // catalog/unknown web views open no popups
    _lastPopupTime = now;
    _openPopupCount++;
    // Popups get no native bridge by default: strip the inherited
    // script-message handlers and injected scripts from the copied
    // configuration. Storage/opener are preserved; navigation
    // policy still applies via the shell delegate.
    // Replace (never mutate) the controller: the copied
    // configuration may share it with the opener web view.
    configuration.userContentController =
        [[WKUserContentController alloc] init];
    PopupWebViewController *popup = [[PopupWebViewController alloc]
        initWithConfiguration:configuration shell:self];
    if (!_popupWebViews)
        _popupWebViews = [NSHashTable weakObjectsHashTable];
    [_popupWebViews addObject:popup.webView];
    __weak typeof(self) weakSelf = self;
    popup.onClose = ^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (self2 && self2->_openPopupCount > 0) self2->_openPopupCount--;
    };
    UINavigationController *nav = [[UINavigationController alloc]
        initWithRootViewController:popup];
    nav.modalPresentationStyle = UIModalPresentationPageSheet;
    [[self topmostViewController] presentViewController:nav animated:YES completion:nil];
    if (navigationAction.request.URL) {
        [popup.webView loadRequest:navigationAction.request];
    }
    return popup.webView;
}
- (void)webViewDidClose:(WKWebView *)webView {
    UIViewController *top = [self topmostViewController];
    if ([top isKindOfClass:PopupWebViewController.class] ||
        [top.navigationController.viewControllers.firstObject
            isKindOfClass:PopupWebViewController.class]) {
        [top dismissViewControllerAnimated:YES completion:nil];
    }
}
- (void)webView:(WKWebView *)webView
    contextMenuConfigurationForElement:(WKContextMenuElementInfo *)elementInfo
                    completionHandler:(void (^)(UIContextMenuConfiguration *))completionHandler {
    NSURL *link = elementInfo.linkURL;
    if (!link) { completionHandler(nil); return; }
    UIContextMenuConfiguration *config = [UIContextMenuConfiguration
        configurationWithIdentifier:nil previewProvider:nil
        actionProvider:^UIMenu *(NSArray<UIMenuElement *> *suggested) {
            NSMutableArray<UIMenuElement *> *actions = [NSMutableArray array];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"复制链接", nil)
                image:HSSymbol(@"doc.on.doc", 16, nil) identifier:nil
                handler:^(__kindof UIAction *action) {
                    UIPasteboard.generalPasteboard.URL = link;
                    [self showToast:NSLocalizedString(@"链接已复制", nil) success:YES];
                }]];
            if ([link.scheme isEqualToString:@"http"] ||
                [link.scheme isEqualToString:@"https"]) {
                [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"在 Safari 打开", nil)
                    image:HSSymbol(@"safari", 16, nil) identifier:nil
                    handler:^(__kindof UIAction *action) {
                        [UIApplication.sharedApplication openURL:link options:@{}
                                               completionHandler:nil];
                    }]];
                [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"分享链接", nil)
                    image:HSSymbol(@"square.and.arrow.up", 16, nil) identifier:nil
                    handler:^(__kindof UIAction *action) {
                        UIActivityViewController *share = [[UIActivityViewController alloc]
                            initWithActivityItems:@[link] applicationActivities:nil];
                        share.popoverPresentationController.sourceView = self.view;
                        share.popoverPresentationController.sourceRect =
                            CGRectMake(self.view.bounds.size.width / 2,
                                       self.view.bounds.size.height / 2, 1, 1);
                        [[self topmostViewController] presentViewController:share
                                                                   animated:YES
                                                                 completion:nil];
                    }]];
            }
            return [UIMenu menuWithTitle:link.absoluteString children:actions];
        }];
    completionHandler(config);
}

#pragma mark JS dialogs (queued, site name in title, completion always called)

- (NSString *)dialogTitleForFrame:(WKFrameInfo *)frame {
    NSURL *url = frame.request.URL;
    if ([url.scheme isEqualToString:@"app"]) {
        return self.currentProfile[@"name"] ?: NSLocalizedString(@"星坞", nil);
    }
    return url.host ?: NSLocalizedString(@"网页", nil);
}
- (void)webView:(WKWebView *)webView
    runJavaScriptAlertPanelWithMessage:(NSString *)message
                      initiatedByFrame:(WKFrameInfo *)frame
                     completionHandler:(void (^)(void))completionHandler {
    __block BOOL called = NO;
    void (^finish)(void) = ^{ if (!called) { called = YES; completionHandler(); } };
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[self dialogTitleForFrame:frame]
                         message:HSTruncateComposed(message ?: @"", 2000)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"好", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) { finish(); }]];
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        UIViewController *top = [self topmostViewController];
        if (!top.view.window) { finish(); done(); return; }
        [top presentViewController:alert animated:YES completion:nil];
        __block NSTimer *timer = [NSTimer scheduledTimerWithTimeInterval:0.3
            repeats:YES block:^(NSTimer *t) {
                if (!alert.presentingViewController && !alert.isBeingPresented) {
                    [t invalidate];
                    finish();
                    done();
                }
            }];
        (void)timer;
    } cancel:^{ finish(); }];
    if (!queued) finish(); // queue full: never hang the page
}
- (void)webView:(WKWebView *)webView
    runJavaScriptConfirmPanelWithMessage:(NSString *)message
                        initiatedByFrame:(WKFrameInfo *)frame
                       completionHandler:(void (^)(BOOL))completionHandler {
    __block BOOL called = NO;
    void (^finish)(BOOL) = ^(BOOL r) {
        if (!called) { called = YES; completionHandler(r); }
    };
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[self dialogTitleForFrame:frame]
                         message:HSTruncateComposed(message ?: @"", 2000)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel
                                            handler:^(UIAlertAction *a) { finish(NO); }]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"确定", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) { finish(YES); }]];
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        UIViewController *top = [self topmostViewController];
        if (!top.view.window) { finish(NO); done(); return; }
        [top presentViewController:alert animated:YES completion:nil];
        __block NSTimer *timer = [NSTimer scheduledTimerWithTimeInterval:0.3
            repeats:YES block:^(NSTimer *t) {
                if (!alert.presentingViewController && !alert.isBeingPresented) {
                    [t invalidate];
                    finish(NO);
                    done();
                }
            }];
        (void)timer;
    } cancel:^{ finish(NO); }];
    if (!queued) finish(NO);
}
- (void)webView:(WKWebView *)webView
    runJavaScriptTextInputPanelWithPrompt:(NSString *)prompt
                              defaultText:(NSString *)defaultText
                         initiatedByFrame:(WKFrameInfo *)frame
                        completionHandler:(void (^)(NSString *))completionHandler {
    __block BOOL called = NO;
    void (^finish)(NSString *) = ^(NSString *r) {
        if (!called) { called = YES; completionHandler(r); }
    };
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[self dialogTitleForFrame:frame]
                         message:HSTruncateComposed(prompt ?: @"", 2000)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.text = defaultText;
    }];
    __weak UIAlertController *weakAlert = alert;
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel
                                            handler:^(UIAlertAction *a) { finish(nil); }]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"确定", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        finish(weakAlert.textFields.firstObject.text);
    }]];
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        UIViewController *top = [self topmostViewController];
        if (!top.view.window) { finish(nil); done(); return; }
        [top presentViewController:alert animated:YES completion:nil];
        __block NSTimer *timer = [NSTimer scheduledTimerWithTimeInterval:0.3
            repeats:YES block:^(NSTimer *t) {
                if (!alert.presentingViewController && !alert.isBeingPresented) {
                    [t invalidate];
                    finish(nil);
                    done();
                }
            }];
        (void)timer;
    } cancel:^{ finish(nil); }];
    if (!queued) finish(nil);
}

#pragma mark Permissions (media / motion / geolocation)

- (NSNumber *)rememberedPermission:(NSString *)key {
    if (!key.length) return nil;
    NSDictionary *memory = [NSUserDefaults.standardUserDefaults
        dictionaryForKey:kPermissionMemory];
    id value = memory[key];
    return [value isKindOfClass:NSNumber.class] ? value : nil;
}
- (void)rememberPermission:(NSString *)key granted:(BOOL)granted {
    if (!key.length) return;
    NSMutableDictionary *memory = [[NSUserDefaults.standardUserDefaults
        dictionaryForKey:kPermissionMemory] mutableCopy] ?: [NSMutableDictionary dictionary];
    // Keep only well-typed entries and bound the table size.
    for (id existingKey in [memory.allKeys copy]) {
        if (![existingKey isKindOfClass:NSString.class] ||
            ![memory[existingKey] isKindOfClass:NSNumber.class])
            [memory removeObjectForKey:existingKey];
    }
    while (memory.count >= 256) {
        id oldest = memory.allKeys.firstObject;
        if (!oldest) break;
        [memory removeObjectForKey:oldest];
    }
    memory[key] = @(granted);
    [NSUserDefaults.standardUserDefaults setObject:memory forKey:kPermissionMemory];
}
- (void)askPermissionWithTitle:(NSString *)title message:(NSString *)message
                           key:(NSString *)key
                    completion:(void (^)(BOOL granted))completion {
    if (!completion) return;
    NSNumber *remembered = [self rememberedPermission:key];
    if (remembered) { completion(remembered.boolValue); return; }
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:title
                                                                   message:message
                                                            preferredStyle:UIAlertControllerStyleAlert];
    __block BOOL answered = NO;
    // remember=NO for system-initiated denial (memory-warning shed,
    // queue full, no window): the user never decided, so nothing
    // is persisted as their refusal; they are asked again next time.
    void (^answer)(BOOL, BOOL) = ^(BOOL granted, BOOL remember) {
        if (answered) return;
        answered = YES;
        if (remember) [self rememberPermission:key granted:granted];
        completion(granted);
    };
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"不允许", nil)
                                              style:UIAlertActionStyleCancel
                                            handler:^(UIAlertAction *a) { answer(NO, YES); }]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"允许", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) { answer(YES, YES); }]];
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        UIViewController *top = [self topmostViewController];
        if (!top.view.window) { answer(NO, NO); done(); return; }
        [top presentViewController:alert animated:YES completion:nil];
        __block NSTimer *timer = [NSTimer scheduledTimerWithTimeInterval:0.3
            repeats:YES block:^(NSTimer *t) {
                if (!alert.presentingViewController && !alert.isBeingPresented) {
                    [t invalidate];
                    answer(NO, NO);
                    done();
                }
            }];
        (void)timer;
    } cancel:^{ answer(NO, NO); }];
    if (!queued) answer(NO, NO);
}
- (NSString *)originKey:(WKSecurityOrigin *)origin {
    return [NSString stringWithFormat:@"%@://%@:%ld",
            origin.protocol, origin.host, (long)origin.port];
}
// Web-platform permission delegates (media/motion/geolocation)
// share the bridge identity: main web view, main frame, current
// profile app:// origin. Remote pages, popups and the catalog are
// denied here regardless of remembered grants.
- (BOOL)isWebPermissionIdentityValidForWebView:(WKWebView *)webView
                                         frame:(WKFrameInfo *)frame
                                        origin:(WKSecurityOrigin *)origin {
    return [self isBridgeIdentityValidForWebView:webView
                                           frame:frame mainFrame:YES] &&
        [origin.protocol.lowercaseString isEqualToString:@"app"] &&
        origin.port == 0 &&
        [origin.host.lowercaseString isEqualToString:
            [self hostForProfileID:self.currentProfileID]];
}
// Gate a list of permissions through the tier machine in order.
- (void)authorizePermissions:(NSArray<NSString *> *)perms
                  completion:(void (^)(BOOL granted))completion {
    if (!perms.count) { completion(YES); return; }
    [self authorizePermission:perms.firstObject forUse:YES
                   completion:^(BOOL granted) {
        if (!granted) { completion(NO); return; }
        [self authorizePermissions:
            [perms subarrayWithRange:NSMakeRange(1, perms.count - 1)]
                        completion:completion];
    }];
}
- (void)webView:(WKWebView *)webView
    requestMediaCapturePermissionForOrigin:(WKSecurityOrigin *)origin
                          initiatedByFrame:(WKFrameInfo *)frame
                                      type:(WKMediaCaptureType)type
                           decisionHandler:(void (^)(WKPermissionDecision))decisionHandler {
    if (![self isWebPermissionIdentityValidForWebView:webView
                                                 frame:frame
                                                origin:origin]) {
        decisionHandler(WKPermissionDecisionDeny);
        return;
    }
    NSMutableArray<NSString *> *perms = [NSMutableArray array];
    if (type == WKMediaCaptureTypeCamera ||
        type == WKMediaCaptureTypeCameraAndMicrophone)
        [perms addObject:@"camera"];
    if (type == WKMediaCaptureTypeMicrophone ||
        type == WKMediaCaptureTypeCameraAndMicrophone)
        [perms addObject:@"microphone"];
    NSString *what = type == WKMediaCaptureTypeCamera ? NSLocalizedString(@"摄像头", nil)
                   : type == WKMediaCaptureTypeMicrophone ? NSLocalizedString(@"麦克风", nil)
                   : NSLocalizedString(@"摄像头和麦克风", nil);
    // Tier first (once prompts every capture), then the remembered
    // web-permission grant. Memory key includes the profile ID, so
    // a grant in one profile never carries into another.
    [self authorizePermissions:perms completion:^(BOOL tierGranted) {
        if (!tierGranted) {
            decisionHandler(WKPermissionDecisionDeny);
            return;
        }
        NSString *key = [NSString stringWithFormat:@"media.%@.%ld.%@",
                         self.currentProfileID ?: @"?", (long)type,
                         [self originKey:origin]];
        [self askPermissionWithTitle:[NSString stringWithFormat:NSLocalizedString(@"允许使用%@？", nil), what]
                             message:[NSString stringWithFormat:
                                 NSLocalizedString(@"%@ 请求使用%@。选择会被记住，可在系统设置里改 App 权限。", nil),
                                 origin.host, what]
                                 key:key
                          completion:^(BOOL granted) {
            decisionHandler(granted ? WKPermissionDecisionGrant : WKPermissionDecisionDeny);
        }];
    }];
}
- (void)webView:(WKWebView *)webView
    requestDeviceOrientationAndMotionPermissionForOrigin:(WKSecurityOrigin *)origin
                                        initiatedByFrame:(WKFrameInfo *)frame
                                         decisionHandler:(void (^)(WKPermissionDecision))decisionHandler {
    if (![self isWebPermissionIdentityValidForWebView:webView
                                                 frame:frame
                                                origin:origin]) {
        decisionHandler(WKPermissionDecisionDeny);
        return;
    }
    [self authorizePermission:@"sensors" forUse:YES
                   completion:^(BOOL tierGranted) {
        if (!tierGranted) {
            decisionHandler(WKPermissionDecisionDeny);
            return;
        }
        NSString *key = [NSString stringWithFormat:@"motion.%@.%@",
                         self.currentProfileID ?: @"?",
                         [self originKey:origin]];
        [self askPermissionWithTitle:NSLocalizedString(@"允许使用动作传感器？", nil)
                             message:[NSString stringWithFormat:
                                 NSLocalizedString(@"%@ 请求动作与方向传感器数据。", nil), origin.host]
                                 key:key
                          completion:^(BOOL granted) {
            decisionHandler(granted ? WKPermissionDecisionGrant : WKPermissionDecisionDeny);
        }];
    }];
}
- (void)handleGeolocationRequest:(void (^)(WKPermissionDecision))decisionHandler {
    // v3.7: package must declare location. Resume gated JS so the
    // page gets the denial through its error callback, not a hang.
    if (![self checkPackagePermission:@"location"]) {
        decisionHandler(WKPermissionDecisionDeny);
        [self.webView evaluateJavaScript:
            @"(function(){var p=window.__shellGeoPending||[];"
            "window.__shellGeoPending=[];p.forEach(function(cb){try{cb();}catch(e){}});})();"
                       completionHandler:nil];
        return;
    }
    if (!_locationManager) {
        _locationManager = [[CLLocationManager alloc] init];
        _locationManager.delegate = self;
    }
    CLAuthorizationStatus status = _locationManager.authorizationStatus;
    if (status == kCLAuthorizationStatusAuthorizedWhenInUse ||
        status == kCLAuthorizationStatusAuthorizedAlways) {
        decisionHandler(WKPermissionDecisionGrant);
        return;
    }
    if (status == kCLAuthorizationStatusDenied ||
        status == kCLAuthorizationStatusRestricted) {
        decisionHandler(WKPermissionDecisionDeny);
        [self showToast:NSLocalizedString(@"定位已被系统拒绝，可在系统设置里为 星坞 开启", nil)];
        return;
    }
    // Not determined: ask the system, answer when it responds.
    if (_geoWaiters.count >= 16) {
        decisionHandler(WKPermissionDecisionDeny);
        return;
    }
    void (^waiter)(BOOL) = [^(BOOL granted) {
        decisionHandler(granted ? WKPermissionDecisionGrant : WKPermissionDecisionDeny);
    } copy];
    [_geoWaiters addObject:waiter];
    // Never leave a decision handler unanswered: 30s timeout.
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(30 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        if ([_geoWaiters containsObject:waiter]) {
            [_geoWaiters removeObject:waiter];
            waiter(NO);
        }
    });
    [_locationManager requestWhenInUseAuthorization];
}
- (void)requestGeolocationForWebView:(WKWebView *)webView
                               frame:(WKFrameInfo *)frame
                              origin:(WKSecurityOrigin *)origin
                     decisionHandler:(void (^)(WKPermissionDecision))decisionHandler {
    if (![self isWebPermissionIdentityValidForWebView:webView
                                                 frame:frame
                                                origin:origin]) {
        decisionHandler(WKPermissionDecisionDeny);
        return;
    }
    // Shares the once grant the JS geo gate minted (or prompts
    // here when the page reached WebKit geolocation directly).
    [self authorizePermission:@"location" forUse:YES
                   completion:^(BOOL granted) {
        if (!granted) {
            decisionHandler(WKPermissionDecisionDeny);
            return;
        }
        [self handleGeolocationRequest:decisionHandler];
    }];
}
- (void)webView:(WKWebView *)webView
    requestGeolocationPermissionForOrigin:(WKSecurityOrigin *)origin
                        initiatedByFrame:(WKFrameInfo *)frame
                         decisionHandler:(void (^)(WKPermissionDecision))decisionHandler {
    [self requestGeolocationForWebView:webView frame:frame
                                origin:origin
                       decisionHandler:decisionHandler];
}
// SPI variant used by older WebKit.
- (void)_webView:(WKWebView *)webView
    requestGeolocationPermissionForOrigin:(WKSecurityOrigin *)origin
                        initiatedByFrame:(WKFrameInfo *)frame
                         decisionHandler:(void (^)(WKPermissionDecision))decisionHandler {
    [self requestGeolocationForWebView:webView frame:frame
                                origin:origin
                       decisionHandler:decisionHandler];
}
- (void)locationManagerDidChangeAuthorization:(CLLocationManager *)manager {
    CLAuthorizationStatus status = manager.authorizationStatus;
    if (status == kCLAuthorizationStatusNotDetermined) return;
    BOOL granted = status == kCLAuthorizationStatusAuthorizedWhenInUse ||
                   status == kCLAuthorizationStatusAuthorizedAlways;
    NSArray *waiters = [_geoWaiters copy];
    [_geoWaiters removeAllObjects];
    for (void (^waiter)(BOOL) in waiters) waiter(granted);
    // Resume gated JS geolocation calls.
    [self.webView evaluateJavaScript:
        @"(function(){var p=window.__shellGeoPending||[];"
        "window.__shellGeoPending=[];p.forEach(function(cb){try{cb();}catch(e){}});})();"
                   completionHandler:nil];
}

#pragma mark Downloads

- (NSString *)downloadsDirectory {
    NSString *dir = [DocumentsDirectory() stringByAppendingPathComponent:@"Downloads"];
    [NSFileManager.defaultManager createDirectoryAtPath:dir
                            withIntermediateDirectories:YES attributes:nil error:nil];
    return dir;
}
- (NSURL *)uniqueDownloadURLForFilename:(NSString *)filename {
    NSString *safe = [filename isKindOfClass:NSString.class] &&
        filename.length ? filename.lastPathComponent : @"download";
    safe = HSSanitizedDisplayString(safe, 200);
    if (!safe.length || [safe isEqualToString:@"."] ||
        [safe isEqualToString:@".."]) safe = @"download";
    NSString *dir = [self downloadsDirectory];
    NSString *path = [dir stringByAppendingPathComponent:safe];
    NSFileManager *fm = NSFileManager.defaultManager;
    if (![fm fileExistsAtPath:path]) return [NSURL fileURLWithPath:path];
    NSString *base = safe.stringByDeletingPathExtension;
    NSString *ext = safe.pathExtension;
    for (NSInteger i = 1; i < 1000; i++) {
        NSString *candidate = ext.length
            ? [NSString stringWithFormat:@"%@-%ld.%@", base, (long)i, ext]
            : [NSString stringWithFormat:@"%@-%ld", base, (long)i];
        path = [dir stringByAppendingPathComponent:candidate];
        if (![fm fileExistsAtPath:path]) return [NSURL fileURLWithPath:path];
    }
    return [NSURL fileURLWithPath:path];
}
- (void)download:(WKDownload *)download
    decideDestinationUsingResponse:(NSURLResponse *)response
                 suggestedFilename:(NSString *)suggestedFilename
                 completionHandler:(void (^)(NSURL *))completionHandler {
    if (![self checkPackagePermission:@"downloads"]) {
        completionHandler(nil); // nil destination cancels the download
        return;
    }
    NSURL *dest = [self uniqueDownloadURLForFilename:suggestedFilename];
    [_downloads setObject:download forKey:download];
    [_downloadDestinations setObject:dest forKey:download];
    completionHandler(dest);
}
- (void)downloadDidFinish:(WKDownload *)download {
    NSURL *dest = [_downloadDestinations objectForKey:download];
    [_downloads removeObjectForKey:download];
    [_downloadDestinations removeObjectForKey:download];
    if (!dest) return;
    [self showToast:[NSString stringWithFormat:NSLocalizedString(@"已下载 %@（在 Documents/Downloads）", nil),
                     dest.lastPathComponent] success:YES];
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:@[dest] applicationActivities:nil];
    share.popoverPresentationController.sourceView = self.view;
    share.popoverPresentationController.sourceRect =
        CGRectMake(self.view.bounds.size.width / 2,
                   self.view.bounds.size.height / 2, 1, 1);
    [[self topmostViewController] presentViewController:share animated:YES completion:nil];
}
- (void)download:(WKDownload *)download didFailWithError:(NSError *)error
      resumeData:(NSData *)resumeData {
    [_downloads removeObjectForKey:download];
    [_downloadDestinations removeObjectForKey:download];
    [self showAlertWithTitle:NSLocalizedString(@"下载失败", nil)
                     message:error.localizedDescription ?: NSLocalizedString(@"未知错误", nil)];
}
- (void)saveDownloadedData:(NSData *)data filename:(NSString *)filename {
    if (![data isKindOfClass:NSData.class]) return;
    NSURL *dest = [self uniqueDownloadURLForFilename:filename];
    // Large blob writes happen off the main thread; only the
    // toast/share presentation returns to main.
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        BOOL written = [data writeToURL:dest atomically:YES];
        dispatch_async(dispatch_get_main_queue(), ^{
            [self finishSaveDownloadedData:data dest:dest written:written];
        });
    });
}
- (void)finishSaveDownloadedData:(NSData *)data dest:(NSURL *)dest
                         written:(BOOL)written {
    if (written) {
        [self showToast:[NSString stringWithFormat:NSLocalizedString(@"已保存 %@（%@）", nil),
                         dest.lastPathComponent, HSByteString(data.length)] success:YES];
        UIActivityViewController *share = [[UIActivityViewController alloc]
            initWithActivityItems:@[dest] applicationActivities:nil];
        share.popoverPresentationController.sourceView = self.view;
        share.popoverPresentationController.sourceRect =
            CGRectMake(self.view.bounds.size.width / 2,
                       self.view.bounds.size.height / 2, 1, 1);
        [[self topmostViewController] presentViewController:share
                                                   animated:YES completion:nil];
    } else {
        [self showAlertWithTitle:NSLocalizedString(@"保存失败", nil) message:NSLocalizedString(@"写入下载文件失败。", nil)];
    }
}

#pragma mark Share / print / PDF

- (void)shareCurrentPageFrom:(UIViewController *)presenter {
    NSURL *url = self.webView.URL;
    NSMutableArray *items = [NSMutableArray array];
    if (self.webView.title.length) [items addObject:self.webView.title];
    if (url && ([url.scheme isEqualToString:@"http"] ||
                [url.scheme isEqualToString:@"https"])) {
        [items addObject:url];
    } else {
        NSString *www = [self wwwDirectoryForProfileID:self.currentProfileID];
        NSString *index = [www stringByAppendingPathComponent:@"index.html"];
        if ([NSFileManager.defaultManager fileExistsAtPath:index]) {
            [items addObject:[NSURL fileURLWithPath:index]];
        }
    }
    if (items.count == 0) {
        [self showToast:NSLocalizedString(@"当前没有可分享的页面", nil)];
        return;
    }
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:items applicationActivities:nil];
    share.popoverPresentationController.sourceView = presenter.view;
    share.popoverPresentationController.sourceRect =
        CGRectMake(presenter.view.bounds.size.width / 2,
                   presenter.view.bounds.size.height / 2, 1, 1);
    [presenter presentViewController:share animated:YES completion:nil];
}
// v3.12 share card: poster image + link text via the system sheet.
// Existing share-packaging entry (exportProfile) is untouched.
- (void)presentShareCardImage:(UIImage *)image text:(NSString *)text
                   link:(NSString *)link
       fromViewController:(UIViewController *)presenter {
    if (!image) {
        [self showToast:NSLocalizedString(@"分享卡生成失败", nil)];
        return;
    }
    NSMutableArray *items = [NSMutableArray arrayWithObject:image];
    if (text.length) [items addObject:text];
    NSURL *url = [NSURL URLWithString:link];
    if (url) [items addObject:url];
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:items applicationActivities:nil];
    UIViewController *host = (presenter && presenter.view.window)
        ? presenter : [self topmostViewController];
    share.popoverPresentationController.sourceView = host.view;
    share.popoverPresentationController.sourceRect =
        CGRectMake(host.view.bounds.size.width / 2,
                   host.view.bounds.size.height / 2, 1, 1);
    [host presentViewController:share animated:YES completion:nil];
}
- (BOOL)shareCardThrottled {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (now - _lastShareCardTime < 1.0) return YES;
    _lastShareCardTime = now;
    return NO;
}
- (void)presentShareCardForProfile:(NSDictionary *)profile
                fromViewController:(UIViewController *)presenter {
    if (!profile || [self shareCardThrottled]) return;
    NSString *name = HSSanitizedDisplayString(
        profile[@"pkgName"], 80);
    if (!name.length)
        name = HSSanitizedDisplayString(profile[@"name"], 80);
    NSString *author = HSSanitizedDisplayString(profile[@"pkgAuthor"], 80);
    NSString *desc = HSSanitizedDisplayString(
        profile[@"pkgDescription"], 200);
    UIImage *icon = HSProfilePackageIcon(profile,
        [self profileDirectoryForID:profile[@"id"]]);
    // Local content: install-page link only, labelled as local.
    NSString *link = kHSSharePageURL;
    UIImage *poster = HSShareCardImage(name, author, desc, icon, link, NO);
    NSString *text = [NSString stringWithFormat:
        NSLocalizedString(@"「%@」在星坞里运行（本地内容，链接为星坞安装页）", nil),
        name];
    [self presentShareCardImage:poster text:text link:link
             fromViewController:presenter];
}
- (void)presentShareCardWithName:(NSString *)name author:(NSString *)author
                     description:(NSString *)desc catalogID:(NSString *)cid
                         iconURL:(NSString *)iconURL
              fromViewController:(UIViewController *)presenter {
    if ([self shareCardThrottled]) return;
    name = HSSanitizedDisplayString(name, 80);
    author = HSSanitizedDisplayString(author, 80);
    desc = HSSanitizedDisplayString(desc, 200);
    // Catalog id: strict charset, else fall back to install page.
    NSString *cleanID = @"";
    if (cid.length && cid.length <= 80) {
        NSCharacterSet *bad = [[NSCharacterSet characterSetWithCharactersInString:
            @"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-"]
            invertedSet];
        if ([cid rangeOfCharacterFromSet:bad].location == NSNotFound)
            cleanID = cid;
    }
    BOOL isCatalog = cleanID.length > 0;
    NSString *link = isCatalog
        ? [NSString stringWithFormat:@"%@?id=%@", kHSSharePageURL, cleanID]
        : kHSSharePageURL;
    NSString *text = isCatalog
        ? [NSString stringWithFormat:
            NSLocalizedString(@"「%@」· 星坞精选，扫码或点链接查看", nil), name]
        : [NSString stringWithFormat:
            NSLocalizedString(@"「%@」在星坞里运行（本地内容，链接为星坞安装页）", nil),
            name];
    void (^finish)(UIImage *) = ^(UIImage *icon) {
        UIImage *poster = HSShareCardImage(name, author, desc, icon,
                                           link, isCatalog);
        [self presentShareCardImage:poster text:text link:link
                 fromViewController:presenter];
    };
    NSURL *iconTarget = iconURL.length
        ? [NSURL URLWithString:iconURL] : nil;
    if (![iconTarget.scheme.lowercaseString isEqualToString:@"https"]) {
        finish(nil);
        return;
    }
    // Catalog icon: https only, 8s timeout, 2MB + pixel caps;
    // any failure still produces the card with the star fallback.
    NSURLSessionConfiguration *cfg =
        [NSURLSessionConfiguration ephemeralSessionConfiguration];
    cfg.timeoutIntervalForRequest = 8;
    NSURLSession *session = [NSURLSession sessionWithConfiguration:cfg];
    [[session dataTaskWithURL:iconTarget
            completionHandler:^(NSData *data, NSURLResponse *resp,
                                NSError *error) {
        UIImage *icon = (!error && data.length <= 2 * 1024 * 1024)
            ? HSSafeImageWithData(data, 512) : nil;
        dispatch_async(dispatch_get_main_queue(), ^{ finish(icon); });
    }] resume];
    [session finishTasksAndInvalidate];
}
- (void)printCurrentPage {
    UIPrintInteractionController *printer =
        UIPrintInteractionController.sharedPrintController;
    UIPrintInfo *info = [UIPrintInfo printInfo];
    info.outputType = UIPrintInfoOutputGeneral;
    info.jobName = self.webView.title.length ? self.webView.title : NSLocalizedString(@"星坞", nil);
    printer.printInfo = info;
    printer.printFormatter = [self.webView viewPrintFormatter];
    [printer presentAnimated:YES completionHandler:nil];
}
- (void)exportCurrentPagePDFFrom:(UIViewController *)presenter {
    {
        [self showToast:NSLocalizedString(@"正在生成 PDF…", nil)];
        [self.webView createPDFWithConfiguration:nil
                               completionHandler:^(NSData *data, NSError *error) {
            if (!data) {
                [self showAlertWithTitle:NSLocalizedString(@"PDF 生成失败", nil)
                                 message:error.localizedDescription ?: NSLocalizedString(@"未知错误", nil)];
                return;
            }
            NSString *name = self.webView.title.length ? self.webView.title : @"page";
            name = [[name componentsSeparatedByCharactersInSet:
                [NSCharacterSet characterSetWithCharactersInString:@"/\\:*?\"<>|"]]
                componentsJoinedByString:@"-"];
            [self saveDownloadedData:data
                            filename:[name stringByAppendingPathExtension:@"pdf"]];
        }];
    }
}

#pragma mark Script messages

- (void)userContentController:(WKUserContentController *)ucc
      didReceiveScriptMessage:(WKScriptMessage *)message {
    NSDictionary *body = [message.body isKindOfClass:NSDictionary.class]
        ? message.body : nil;
    // Every field below is page-controlled: types are validated
    // before use, never assumed. A non-string action ends here.
    NSString *action = HSStringValue(body[@"action"], 64);
    if (!action && [message.body isKindOfClass:NSString.class]) {
        action = HSStringValue(message.body, 64); // legacy guide messages are rejected below (no token)
    }
    if (!action) return;
    NSURL *frameURL = message.frameInfo.request.URL;
    if ([message.name isEqualToString:@"shell"]) {
        // Guide-page bridge: only the bundled guide (main frame, app scheme,
        // current profile host, guide showing, correct token) may drive UI.
        BOOL valid = self.guideShowing &&
            message.webView == self.webView &&
            message.frameInfo.isMainFrame &&
            [frameURL.scheme isEqualToString:@"app"] &&
            [frameURL.host.lowercaseString isEqualToString:
                [self hostForProfileID:self.currentProfileID]] &&
            [body[@"token"] isKindOfClass:NSString.class] &&
            [body[@"token"] isEqualToString:self.guideToken];
        if (!valid) {
            HSLog(NSLocalizedString(@"拒绝脚本桥消息 action=%@ frame=%@", nil), action, frameURL.absoluteString);
            return;
        }
        HSLog(NSLocalizedString(@"引导页按钮：%@", nil), action ?: NSLocalizedString(@"(空)", nil));
        if ([action isEqualToString:@"import"] ||
            [action isEqualToString:@"importFile"] ||
            [action isEqualToString:@"importFolder"] ||
            [action isEqualToString:@"importURL"] ||
            [action isEqualToString:@"importPaste"] ||
            [action isEqualToString:@"importClipboard"]) {
            [self presentImportSheetWithInitialAction:action];
        } else if ([action isEqualToString:@"resume"]) {
            [self resumeCurrentSite];
        } else if ([action isEqualToString:@"openRecent"]) {
            // Recent-import one-tap reopen: arg is a profile id,
            // re-validated against the live profile list.
            NSString *pid = HSStringValue(body[@"arg"], 128);
            NSDictionary *target = pid.length
                ? [self profileWithID:pid] : nil;
            if (target && [self profileHasSite:pid]) {
                HSLog(NSLocalizedString(@"最近导入一键重开", nil));
                if ([pid isEqualToString:self.currentProfileID]) {
                    [self resumeCurrentSite];
                } else {
                    [self switchToProfileID:pid];
                }
            }
        } else if ([action isEqualToString:@"copyDevLog"]
                   || [action isEqualToString:@"copyHandoff"]) {
            NSDictionary *profile = self.currentProfile;
            NSString *entry = profile[@"pkgEntry"]
                ?: profile[@"entry"] ?: @"index.html";
            BOOL isLog = [action isEqualToString:@"copyDevLog"];
            UIPasteboard.generalPasteboard.string = isLog
                ? HSDevReportText(profile[@"name"], entry)
                : HSHandoffInstructionText(profile[@"name"], entry);
            HSLog(isLog ? NSLocalizedString(@"开发日志已一键复制回传", nil)
                        : NSLocalizedString(@"交接指令已一键复制", nil));
            [self showToast:isLog
                ? NSLocalizedString(@"开发日志已复制，粘贴给 AI 就能接续定位。", nil)
                : NSLocalizedString(@"交接指令已复制，粘贴到任意 AI/CLI 就能接续。", nil)
                    success:YES];
        } else if ([action isEqualToString:@"profiles"]) {
            [self presentProfileManager];
        } else if ([action isEqualToString:@"catalog"]) {
            [self presentCatalog];
        } else if ([action isEqualToString:@"settings"]) {
            [self presentSettings];
        }
        return;
    }
    // shellBridge identity: current profile + app:// origin +
    // main web view. Remote main frames, popups, the catalog and
    // the guide page have no bridge at all; sensitive actions
    // additionally require the main frame. Non-sensitive playback
    // reporting (fullscreen/video) may come from a local subframe.
    BOOL localIdentity = [self isBridgeIdentityValidForWebView:message.webView
                                                          frame:message.frameInfo
                                                    mainFrame:NO];
    if (!localIdentity) {
        static NSTimeInterval lastBridgeDenyLog = 0;
        NSTimeInterval denyNow = NSDate.date.timeIntervalSince1970;
        if (denyNow - lastBridgeDenyLog > 5) {
            lastBridgeDenyLog = denyNow;
            HSLog(NSLocalizedString(@"拒绝非本地源脚本桥消息 action=%@ frame=%@", nil),
                  action, frameURL.absoluteString);
        }
        return;
    }
    BOOL mainFrame = message.frameInfo.isMainFrame;
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if ([action isEqualToString:@"sdCall"] && mainFrame) {
        [self handleSdCall:body];
    } else if ([action isEqualToString:@"fullscreen"]) {
        [self setVideoFullscreen:HSBoolValue(body[@"on"], NO)];
    } else if ([action isEqualToString:@"video"]) {
        self.videoPlaying = HSBoolValue(body[@"playing"], NO);
        if (self.videoPlaying) {
            [AVAudioSession.sharedInstance setActive:YES error:nil];
        }
        if (self.dockState == DockStateBright) [self scheduleDockTimer];
    } else if ([action isEqualToString:@"theme"] && mainFrame) {
        static NSTimeInterval lastTheme = 0;
        if (now - lastTheme < 0.1) return;
        lastTheme = now;
        [self applyThemeColor:HSStringValue(body[@"color"], 64)
                   background:HSStringValue(body[@"bg"], 64)];
    } else if (([action isEqualToString:@"share"] ||
                [action isEqualToString:@"sdShare"]) && mainFrame) {
        // navigator.share polyfill + StarDock.share: system sheet,
        // 1s throttle, never stacked over a presented sheet.
        NSNumber *pageID = [body[@"id"] isKindOfClass:NSNumber.class]
            ? body[@"id"] : nil;
        NSNumber *sdID = nil;
        if (pageID) {
            sdID = [self registerSdReplyPageID:pageID];
            if (!sdID) return; // duplicate ID: reject, never overwrite
        }
        if (now - _lastShareTime < 1.0 || self.presentedViewController) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _lastShareTime = now;
        NSMutableArray *items = [NSMutableArray array];
        NSString *text = HSStringValue(body[@"text"], 100000);
        NSString *title = HSStringValue(body[@"title"], 500);
        NSString *urlString = HSStringValue(body[@"url"], 4096);
        if (title.length) [items addObject:title];
        if (text.length) [items addObject:text];
        NSURL *shareURL = urlString.length ? [NSURL URLWithString:urlString] : nil;
        if (shareURL && ([shareURL.scheme isEqualToString:@"http"] ||
                         [shareURL.scheme isEqualToString:@"https"])) {
            [items addObject:shareURL];
        }
        if (items.count == 0) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        UIActivityViewController *share = [[UIActivityViewController alloc]
            initWithActivityItems:items applicationActivities:nil];
        share.completionWithItemsHandler =
            ^(UIActivityType type, BOOL completed, NSArray *returned,
              NSError *error) {
                [self replyStarDockID:sdID ok:completed];
            };
        share.popoverPresentationController.sourceView = self.view;
        share.popoverPresentationController.sourceRect =
            CGRectMake(self.view.bounds.size.width / 2,
                       self.view.bounds.size.height / 2, 1, 1);
        [[self topmostViewController] presentViewController:share
                                                   animated:YES completion:nil];
    } else if ([action isEqualToString:@"print"] && mainFrame) {
        if (now - _lastPrintTime < 1.0) return;
        _lastPrintTime = now;
        [self printCurrentPage];
    } else if ([action isEqualToString:@"clipboardWrite"] && mainFrame) {
        // One clipboard path: polyfill and StarDock API both go
        // through the native tier gate (session by default).
        NSNumber *clipID = [body[@"id"] isKindOfClass:NSNumber.class]
            ? body[@"id"] : nil;
        NSString *text = HSStringValue(body[@"text"], 2 * 1024 * 1024);
        [self authorizePermission:@"clipboard" forUse:YES
                       completion:^(BOOL granted) {
            BOOL ok = NO;
            if (granted && text.length) {
                UIPasteboard.generalPasteboard.string = text;
                ok = [UIPasteboard.generalPasteboard.string
                    isEqualToString:text];
            }
            if (clipID && [self isLocalProfileURL:self.webView.URL]) {
                NSString *js = [NSString stringWithFormat:
                    @"if(window.__shellClipDone)window.__shellClipDone(%lld,%@,%@);",
                    clipID.longLongValue, ok ? @"true" : @"false",
                    ok ? @"undefined" : @"'clipboard denied'"];
                [self.webView evaluateJavaScript:js completionHandler:nil];
            }
        }];
    } else if ([action isEqualToString:@"clipboardRead"] && mainFrame) {
        NSNumber *clipID = [body[@"id"] isKindOfClass:NSNumber.class]
            ? body[@"id"] : nil;
        if (!clipID) return;
        [self authorizePermission:@"clipboard" forUse:YES
                       completion:^(BOOL granted) {
            if (![self isLocalProfileURL:self.webView.URL]) return;
            if (!granted) {
                NSString *js = [NSString stringWithFormat:
                    @"if(window.__shellClipDone)window.__shellClipDone(%lld,false,'denied');",
                    clipID.longLongValue];
                [self.webView evaluateJavaScript:js completionHandler:nil];
                return;
            }
            [self logAccessType:@"use" perm:@"clipboard" host:nil
                         result:@"allow" detail:nil];
            NSString *text = HSTruncateComposed(
                UIPasteboard.generalPasteboard.string ?: @"", 1000000);
            NSData *json = [NSJSONSerialization dataWithJSONObject:@[text]
                                                           options:0 error:nil];
            NSString *jsonString = [[NSString alloc] initWithData:json
                                                         encoding:NSUTF8StringEncoding];
            NSString *js = [NSString stringWithFormat:
                @"if(window.__shellClipDone)window.__shellClipDone(%lld,true,%@[0]);",
                clipID.longLongValue, jsonString ?: @"[\"\"]"];
            [self.webView evaluateJavaScript:js completionHandler:nil];
        }];
    } else if ([action isEqualToString:@"geoRequest"] && mainFrame) {
        [self authorizePermission:@"location" forUse:NO
                       completion:^(BOOL granted) {
        if (!granted) {
            // Resume gated JS so it gets the denial, not a hang.
            if ([self isLocalProfileURL:self.webView.URL])
                [self.webView evaluateJavaScript:
                    @"(function(){var p=window.__shellGeoPending||[];"
                    "window.__shellGeoPending=[];"
                    "p.forEach(function(cb){try{cb();}catch(e){}});})();"
                               completionHandler:nil];
            return;
        }
        [self handleGeolocationRequest:^(WKPermissionDecision decision) {
            // JS gate resumes via locationManagerDidChangeAuthorization;
            // if already authorized, resume immediately.
            if (decision == WKPermissionDecisionGrant) {
                [self.webView evaluateJavaScript:
                    @"(function(){var p=window.__shellGeoPending||[];"
                    "window.__shellGeoPending=[];"
                    "p.forEach(function(cb){try{cb();}catch(e){}});})();"
                               completionHandler:nil];
            }
        }];
        }];
    } else if ([action isEqualToString:@"downloadBlob"] && mainFrame) {
        NSString *base64 = HSStringValue(body[@"data"], 70 * 1024 * 1024);
        NSString *name = HSStringValue(body[@"name"], 200) ?: @"download";
        [self authorizePermission:@"downloads" forUse:YES
                       completion:^(BOOL granted) {
            if (!granted) return;
            if (!base64.length) {
                [self showToast:NSLocalizedString(@"下载文件太大，已取消", nil)];
                return;
            }
            // Base64 decode of up to ~50MB happens off the main thread.
            dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
                NSData *data = [[NSData alloc]
                    initWithBase64EncodedString:base64 options:0];
                if (!data) return;
                dispatch_async(dispatch_get_main_queue(), ^{
                    [self saveDownloadedData:data filename:name];
                });
            });
        }];
    } else if ([action isEqualToString:@"downloadTooBig"] && mainFrame) {
        [self showToast:NSLocalizedString(@"下载文件超过 50MB，暂不支持网页内保存", nil)];
    } else if ([action isEqualToString:@"lanSend"] && mainFrame) {
        id data = body[@"data"];
        NSString *to = HSStringValue(body[@"to"], 128);
        if (data == nil) data = NSNull.null;
        [self authorizePermission:@"lan" forUse:YES
                       completion:^(BOOL granted) {
            if (!granted) {
                [self pushLANEventToPage:@{
                    @"kind": @"error", @"code": @"not_connected",
                    @"error": @"not_connected",
                    @"message": @"LAN permission is not declared"}];
                return;
            }
            // Page -> LAN. Main frame only; size/JSON caps are
            // enforced again inside HSLANManager (256KB line cap),
            // which fires a kind:'error' event on failure.
            if (![HSLANManager.sharedManager sendData:data to:to]) {
                HSLog(NSLocalizedString(@"局域网消息未发送（未联机或消息过大）", nil));
            }
        }];
    } else if ([action isEqualToString:@"lanStateRequest"] && mainFrame) {
        // Silent for state probes (every page load asks); sending and
        // the host/join UI are the gated, user-visible actions.
        if ([self packageAllowsPermission:@"lan"])
            [self pushLANStateToPage];
    } else if ([action isEqualToString:@"sdHaptics"] && mainFrame) {
        // No permission needed; 60ms floor stops buzz-spam loops.
        if (now - _sdLastHaptic < 0.06) return;
        _sdLastHaptic = now;
        NSString *style = HSStringValue(body[@"style"], 24) ?: @"light";
        if ([style isEqualToString:@"selection"]) HSFeedbackSelection();
        else if ([style isEqualToString:@"success"])
            HSFeedbackNotification(UINotificationFeedbackTypeSuccess);
        else if ([style isEqualToString:@"warning"])
            HSFeedbackNotification(UINotificationFeedbackTypeWarning);
        else if ([style isEqualToString:@"error"])
            HSFeedbackNotification(UINotificationFeedbackTypeError);
        else if ([style isEqualToString:@"medium"])
            HSFeedbackImpact(UIImpactFeedbackStyleMedium);
        else if ([style isEqualToString:@"heavy"])
            HSFeedbackImpact(UIImpactFeedbackStyleHeavy);
        else if ([style isEqualToString:@"soft"])
            HSFeedbackImpact(UIImpactFeedbackStyleSoft);
        else if ([style isEqualToString:@"rigid"])
            HSFeedbackImpact(UIImpactFeedbackStyleRigid);
        else HSFeedbackImpact(UIImpactFeedbackStyleLight);
    } else if ([action isEqualToString:@"sdVibrate"] && mainFrame) {
        // Pattern: ms number or [on,off,on...]; capped segments /
        // per-segment / total, one pattern per 400ms, cancellable
        // via generation (new pattern, background, page exit).
        if (now - _sdLastVibrate < 0.4) return;
        id raw = body[@"pattern"];
        NSArray *segments = [raw isKindOfClass:NSArray.class] ? raw
            : ([raw isKindOfClass:NSNumber.class] ? @[raw] : nil);
        if (!segments.count || segments.count > 21) return;
        _sdLastVibrate = now;
        NSUInteger generation = ++_sdVibrateGeneration;
        NSTimeInterval offset = 0;
        for (NSUInteger i = 0; i < segments.count; i++) {
            double ms = HSDoubleValue(segments[i], 0);
            ms = MIN(MAX(ms, 0), 1000);
            if (offset > 3.0) break; // total cap 3s
            if (i % 2 == 0 && ms > 0) {
                UIImpactFeedbackStyle style = ms >= 300
                    ? UIImpactFeedbackStyleHeavy
                    : UIImpactFeedbackStyleMedium;
                dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                    (int64_t)(offset * NSEC_PER_SEC)),
                    dispatch_get_main_queue(), ^{
                    if (generation == _sdVibrateGeneration)
                        HSFeedbackImpact(style);
                });
            }
            offset += ms / 1000.0;
        }
    } else if ([action isEqualToString:@"sdKeepAwake"] && mainFrame) {
        // Apply first (releasing keepAwake must never be blocked
        // by reply bookkeeping), then register+reply if the
        // page sent an id — a raw pageID has no reply context
        // and would be dropped (or consume another request's).
        _sdKeepAwake = HSBoolValue(body[@"on"], NO);
        [self applyIdleTimerState];
        NSNumber *pageID = [body[@"id"]
            isKindOfClass:NSNumber.class] ? body[@"id"] : nil;
        if (pageID) {
            NSNumber *sdID = [self registerSdReplyPageID:pageID];
            if (sdID) [self replyStarDockID:sdID ok:YES];
        }
    } else if ([action isEqualToString:@"sdOpenExternal"] && mainFrame) {
        // http/https only, 1s throttle, system confirm shows the
        // full target before Safari opens (no silent yank-out).
        NSNumber *pageID = [body[@"id"] isKindOfClass:NSNumber.class]
            ? body[@"id"] : nil;
        NSNumber *sdID = nil;
        if (pageID) {
            sdID = [self registerSdReplyPageID:pageID];
            if (!sdID) return; // duplicate ID: reject, never overwrite
        }
        if (now - _sdLastOpenExternal < 1.0) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        NSString *urlString = HSStringValue(body[@"url"], 4096);
        NSURL *target = urlString.length
            ? [NSURL URLWithString:urlString] : nil;
        NSString *scheme = target.scheme.lowercaseString ?: @"";
        if (!target.host.length ||
            (![scheme isEqualToString:@"http"] &&
             ![scheme isEqualToString:@"https"])) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdLastOpenExternal = now;
        NSString *shown = target.absoluteString;
        if (shown.length > 160) shown = [[shown substringToIndex:160]
            stringByAppendingString:@"…"];
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"在浏览器打开？", nil)
                             message:[NSString stringWithFormat:
                NSLocalizedString(@"网页想打开：\n%@", nil), shown]
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"取消", nil)
                      style:UIAlertActionStyleCancel
                    handler:^(UIAlertAction *a) {
            [self replyStarDockID:sdID ok:NO];
        }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"打开", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
            [UIApplication.sharedApplication openURL:target options:@{}
                completionHandler:^(BOOL success) {
                [self replyStarDockID:sdID ok:success];
                if (!success) [self showToast:
                    NSLocalizedString(@"没有能打开这个链接的 App", nil)];
            }];
        }]];
        [self presentAlertQueued:alert];
    } else if ([action isEqualToString:@"jsError"] && mainFrame) {
        static NSTimeInterval lastLog = 0;
        if (now - lastLog > 5) {
            lastLog = now;
            HSLog(NSLocalizedString(@"JS 错误 %@ %@", nil), frameURL.host ?: @"",
                  HSSanitizedDisplayString(body[@"message"], 500));
        }
    }
}
- (void)applyThemeColor:(NSString *)color background:(NSString *)background {
    UIColor *parsed = [self parseCSSColor:color] ?: [self parseCSSColor:background];
    if (!parsed) return;
    self.view.backgroundColor = parsed;
    self.webView.backgroundColor = parsed;
    self.webView.scrollView.backgroundColor = parsed;
    CGFloat r, g, b, a;
    if ([parsed getRed:&r green:&g blue:&b alpha:&a]) {
        // WCAG relative luminance; choose black or white status text,
        // whichever contrasts more. The better of the two is always
        // >= sqrt(21) ~= 4.58:1, satisfying the >=4.5:1 spec line.
        CGFloat (^lin)(CGFloat) = ^CGFloat(CGFloat c) {
            return c <= 0.03928 ? c / 12.92
                                : pow((c + 0.055) / 1.055, 2.4);
        };
        CGFloat lum = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
        CGFloat vsWhite = 1.05 / (lum + 0.05);
        CGFloat vsBlack = (lum + 0.05) / 0.05;
        BOOL darkContent = vsBlack >= vsWhite;
        if (darkContent != _statusBarDarkContent) {
            _statusBarDarkContent = darkContent;
            [self setNeedsStatusBarAppearanceUpdate];
            [self layoutChrome]; // scrim follows text colour
        }
    }
}
- (UIColor *)parseCSSColor:(NSString *)css {
    if (![css isKindOfClass:NSString.class] || css.length == 0 ||
        css.length > 64) return nil;
    NSString *s = [css stringByTrimmingCharactersInSet:
                   NSCharacterSet.whitespaceCharacterSet].lowercaseString;
    if ([s hasPrefix:@"#"] && (s.length == 7 || s.length == 4)) {
        if (s.length == 4) {
            s = [NSString stringWithFormat:@"#%c%c%c%c%c%c",
                 [s characterAtIndex:1], [s characterAtIndex:1],
                 [s characterAtIndex:2], [s characterAtIndex:2],
                 [s characterAtIndex:3], [s characterAtIndex:3]];
        }
        return HSColor([s substringFromIndex:1]);
    }
    if ([s hasPrefix:@"rgb"]) {
        NSRegularExpression *re = [NSRegularExpression
            regularExpressionWithPattern:@"([0-9.]+)" options:0 error:nil];
        NSArray<NSTextCheckingResult *> *matches =
            [re matchesInString:s options:0 range:NSMakeRange(0, s.length)];
        if (matches.count >= 3) {
            CGFloat r = [[s substringWithRange:matches[0].range] floatValue] / 255.0;
            CGFloat g = [[s substringWithRange:matches[1].range] floatValue] / 255.0;
            CGFloat b = [[s substringWithRange:matches[2].range] floatValue] / 255.0;
            CGFloat a = 1;
            if (matches.count >= 4) {
                a = [[s substringWithRange:matches[3].range] floatValue];
                if (a <= 0.05) return nil; // transparent
            }
            return [UIColor colorWithRed:r green:g blue:b alpha:1];
        }
    }
    return nil;
}

#pragma mark DevPush receiver (v3.7, experimental)

- (void)setupDevPush {
    HSDevPushManager *manager = HSDevPushManager.sharedManager;
    __weak typeof(self) weakSelf = self;
    manager.onConfirmRequest = ^(NSDictionary *header, NSString *peerIP,
                                 void (^decision)(BOOL, BOOL)) {
        [weakSelf devPushConfirmRequest:header peerIP:peerIP
                               decision:decision];
    };
    manager.onFileReady = ^(NSString *filePath, NSDictionary *header,
                            void (^completion)(BOOL, NSString *)) {
        [weakSelf devPushFileReady:filePath header:header
                        completion:completion];
    };
    manager.onNotice = ^(NSString *text, BOOL success) {
        [weakSelf showToast:text success:success];
        HSLog(@"DevPush: %@", text);
    };
    manager.onErrorAlert = ^(NSString *title, NSString *message) {
        HSLog(@"DevPush error: %@ %@", title, message);
        [weakSelf showAlertWithTitle:title message:message];
    };
    [manager startIfEnabled];
    HSLog(NSLocalizedString(@"DevPush 接收服务%@，手动地址 %@",
                            nil),
          manager.enabled ? NSLocalizedString(@"已开启", nil)
                          : NSLocalizedString(@"已关闭", nil),
          manager.manualAddress ?: NSLocalizedString(@"(无)", nil));
}
- (NSDictionary *)profileForDevProjectId:(NSString *)projectId {
    if (!projectId.length) return nil;
    for (NSDictionary *p in self.profiles) {
        if ([p[@"devProjectId"] isEqualToString:projectId]) return p;
    }
    return nil;
}
// Push confirmation: name / source / size / manifest permissions are
// shown before a single body byte is received (manager enforces the
// ordering and the 60s confirm timeout).
- (void)devPushConfirmRequest:(NSDictionary *)header
                       peerIP:(NSString *)peerIP
                     decision:(void (^)(BOOL accept, BOOL remember))decision {
    if (self.importInProgress) {
        [self showToast:NSLocalizedString(@"已有导入正在进行，已拒绝这次推送", nil)];
        decision(NO, NO);
        return;
    }
    NSString *name = HSSanitizedDisplayString(header[@"name"], 120);
    NSString *sender = HSSanitizedDisplayString(header[@"sender"], 80);
    if (!sender.length) sender = NSLocalizedString(@"未知电脑", nil);
    NSMutableArray<NSString *> *lines = [NSMutableArray array];
    [lines addObject:[NSString stringWithFormat:
        NSLocalizedString(@"来源：%@（%@）", nil), sender, peerIP ?: @""]];
    [lines addObject:[NSString stringWithFormat:
        NSLocalizedString(@"文件：%@ · %@", nil),
        HSSanitizedDisplayString(header[@"fileName"], 120),
        HSByteString((unsigned long long)MAX(0LL,
            HSIntegerValue(header[@"size"], 0)))]];
    NSDictionary *manifest = [header[@"manifest"]
        isKindOfClass:NSDictionary.class] ? header[@"manifest"] : nil;
    if (manifest) {
        NSArray *rawPermissions =
            [header[@"manifestPermissions"] isKindOfClass:NSArray.class]
                ? header[@"manifestPermissions"] : @[];
        NSMutableArray<NSString *> *permissions = [NSMutableArray array];
        for (id perm in rawPermissions) {
            NSString *clean = HSStringValue(perm, 48);
            if (clean.length && ![permissions containsObject:clean])
                [permissions addObject:clean];
            if (permissions.count >= 32) break;
        }
        if (permissions.count) {
            NSMutableArray<NSString *> *names = [NSMutableArray array];
            for (NSString *perm in permissions)
                [names addObject:HSPackagePermissionDisplayName(perm)];
            [lines addObject:[NSString stringWithFormat:
                NSLocalizedString(@"申请权限：%@", nil),
                [names componentsJoinedByString:
                    NSLocalizedString(@"、", nil)]]];
        } else {
            [lines addObject:NSLocalizedString(@"申请权限：无", nil)];
        }
        NSString *version =
            HSSanitizedDisplayString(manifest[@"version"], 40);
        if (version.length)
            [lines addObject:[NSString stringWithFormat:
                NSLocalizedString(@"版本 %@", nil), version]];
    } else {
        [lines addObject:NSLocalizedString(@"未声明权限（无 manifest）：默认只允许网络与本配置隔离的本地存储，局域网联机/相机/麦克风/定位/剪贴板/下载/通知默认拒绝；这不是完整沙箱，页面仍可联网与存数据。", nil)];
    }
    if ([self profileForDevProjectId:HSStringValue(header[@"projectId"], 128)]) {
        [lines addObject:NSLocalizedString(@"这是已导入项目的更新：覆盖站点文件，配置与网页数据保留。", nil)];
    }
    if (HSBoolValue(header[@"hot"], NO)) {
        [lines addObject:NSLocalizedString(@"电脑请求热同步：授权后将向该电脑发放配对令牌，今后凭令牌自动接收并刷新；无令牌的推送仍需你确认。", nil)];
    }
    [lines addObject:NSLocalizedString(@"⚠️ 试验性功能：局域网明文传输，勿在公共 Wi-Fi 接收敏感内容。", nil)];
    HSLog(NSLocalizedString(@"DevPush 收到推送请求「%@」来自 %@ (%@) %@",
                            nil),
          name, sender, peerIP ?: @"",
          HSByteString((unsigned long long)MAX(0LL,
              HSIntegerValue(header[@"size"], 0))));
    BOOL queued = [self enqueueModal:^(void (^done)(void)) {
        __block BOOL decided = NO;
        void (^finish)(BOOL, BOOL) = ^(BOOL accept, BOOL remember) {
            if (decided) return;
            decided = YES;
            decision(accept, remember);
            done();
        };
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:[NSString stringWithFormat:
                NSLocalizedString(@"电脑推送「%@」", nil), name]
                             message:[lines componentsJoinedByString:@"\n"]
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"拒绝", nil)
                      style:UIAlertActionStyleCancel
                    handler:^(UIAlertAction *a) { finish(NO, NO); }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"接收，今后自动同步", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) { finish(YES, YES); }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"接收并打开", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) { finish(YES, NO); }]];
        UIViewController *top = [self topmostViewController];
        [top presentViewController:alert animated:YES completion:nil];
        // Match the manager's 60s confirm timeout so a stale dialog
        // never outlives the connection it belongs to.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                     (int64_t)(58 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            if (decided) return;
            [alert dismissViewControllerAnimated:YES completion:nil];
            finish(NO, NO);
        });
    } cancel:^{ decision(NO, NO); }];
    if (!queued) decision(NO, NO); // modal flood: refuse, never hang
}
// A SHA-256-verified push file: import into the same profile for a
// known projectId (overwrite keeps config + website data), else a
// new profile; then open it (hot auto-sync of a background profile
// only toasts, never yanks the user away from what they are viewing).
- (void)devPushFileReady:(NSString *)filePath
                  header:(NSDictionary *)header
              completion:(void (^)(BOOL, NSString *))completion {
    NSString *projectId = HSStringValue(header[@"projectId"], 128);
    NSString *pushName = HSSanitizedDisplayString(header[@"name"], 120);
    NSString *pushSender = HSSanitizedDisplayString(header[@"sender"], 80);
    NSDictionary *existing = [self profileForDevProjectId:projectId];
    NSMutableDictionary *options = [NSMutableDictionary dictionary];
    if (existing) options[@"targetID"] = existing[@"id"];
    else options[@"newProfileName"] = pushName;
    options[@"sourceName"] =
        HSSanitizedDisplayString(header[@"fileName"], 120);
    // Permissions were already shown in the push confirmation when
    // the header carried a manifest. The import engine only skips
    // its own confirmation when the actual package permissions are
    // a subset of these declared ones; a sender that declares
    // nothing but ships a permission-hungry package gets the full
    // package confirmation instead.
    NSArray *declared =
        [header[@"manifestPermissions"] isKindOfClass:NSArray.class]
            ? header[@"manifestPermissions"] : nil;
    options[@"skipPackageConfirmation"] =
        @([header[@"manifest"] isKindOfClass:NSDictionary.class] &&
          declared != nil);
    if (declared) options[@"declaredPermissions"] = declared;
    // The push confirmation above already disclosed declared or
    // undeclared-default permissions (token auto-sync was
    // authorized the same way); do not prompt a second time.
    // A package asking beyond its declaration still gets the
    // full package confirmation in the import engine.
    options[@"undeclaredConfirmed"] = @YES;
    BOOL hot = HSBoolValue(header[@"hot"], NO);
    BOOL autoSync = HSBoolValue(header[@"autoSync"], NO);
    NSString *currentBefore = self.currentProfileID;
    ImportJob *job = [[ImportJob alloc] init];
    __weak typeof(self) weakSelf = self;
    [self runImportWithSourceURL:[NSURL fileURLWithPath:filePath]
                         options:options job:job presenter:nil
                      completion:^(BOOL ok, NSDictionary *report,
                                   NSError *error) {
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) { completion(ok, error.localizedDescription); return; }
        if (!ok) {
            NSString *message = error.localizedDescription
                ?: NSLocalizedString(@"导入失败，原站点未动。", nil);
            HSLog(NSLocalizedString(@"DevPush 导入失败：%@", nil), message);
            [self2 showAlertWithTitle:NSLocalizedString(@"推送导入失败", nil)
                              message:[NSString stringWithFormat:
                NSLocalizedString(@"%@\n\n原站点没有被改动。请在电脑上重新推送。", nil),
                message]];
            completion(NO, message);
            return;
        }
        NSString *profileID = HSStringValue(report[@"profileID"], 64);
        for (NSMutableDictionary *p in self2.profiles) {
            if ([p[@"id"] isEqualToString:profileID]) {
                p[@"devProjectId"] = projectId ?: @"";
                p[@"devProjectName"] = pushName;
                p[@"devSender"] = pushSender;
                if (pushName.length &&
                    ![p[@"name"] isEqualToString:pushName])
                    p[@"name"] = pushName;
                [self2 writeProfileMeta:p];
            }
        }
        [self2 saveProfiles];
        HSLog(NSLocalizedString(@"DevPush 已导入「%@」到配置 %@（hot=%@ auto=%@）",
                                nil),
              header[@"name"], profileID,
              hot ? @"YES" : @"NO", autoSync ? @"YES" : @"NO");
        completion(YES, nil);
        if ([profileID isEqualToString:currentBefore]) {
            // runImport already reloaded the current profile page.
            [self2 showToast:[NSString stringWithFormat:
                NSLocalizedString(@"已同步「%@」并刷新", nil),
                pushName] success:YES];
        } else if (hot && autoSync) {
            [self2 showToast:[NSString stringWithFormat:
                NSLocalizedString(@"已自动同步「%@」", nil),
                pushName] success:YES];
        } else {
            [self2 showToast:[NSString stringWithFormat:
                NSLocalizedString(@"已接收「%@」，正在打开", nil),
                pushName] success:YES];
            void (^open)(void) = ^{ [self2 switchToProfileID:profileID]; };
            if (self2.presentedViewController) {
                [self2 dismissViewControllerAnimated:YES completion:open];
            } else {
                open();
            }
        }
    }];
}
- (void)presentDevPush {
    HSLog(NSLocalizedString(@"打开电脑推送接收（试验性）", nil));
    HSDevPushViewController *panel = [[HSDevPushViewController alloc] init];
    panel.showsCloseButton = YES;
    [self presentSheet:panel];
}

#pragma mark DevPush QR import (stardock://import?url=, v3.7)

// System-camera scan of the desktop's one-time LAN link. Confirm the
// source first, then download (200MB cap, LAN hosts only), then run
// the normal import engine (package confirmation included) and open.
- (void)handleDevPushImportURL:(NSURL *)url {
    NSURLComponents *components =
        [NSURLComponents componentsWithURL:url resolvingAgainstBaseURL:NO];
    NSString *inner = nil;
    for (NSURLQueryItem *item in components.queryItems) {
        if ([item.name isEqualToString:@"url"]) inner = item.value;
    }
    NSURL *downloadURL = (inner.length && inner.length <= 4096)
        ? [NSURL URLWithString:inner] : nil;
    BOOL schemeOK = [downloadURL.scheme isEqualToString:@"http"] ||
                    [downloadURL.scheme isEqualToString:@"https"];
    if (![url.host isEqualToString:@"import"] || !downloadURL || !schemeOK ||
        ![HSDevPushManager isLANHost:downloadURL.host]) {
        [self showAlertWithTitle:NSLocalizedString(@"扫码导入链接无效", nil)
                         message:NSLocalizedString(@"只接受同一局域网电脑生成的 stardock://import 链接。请确认手机与电脑在同一 Wi-Fi，在电脑上重新生成二维码再扫。", nil)];
        return;
    }
    if (self.importInProgress) {
        [self showToast:NSLocalizedString(@"已有导入正在进行，请等它完成后再扫码", nil)];
        return;
    }
    NSString *source = downloadURL.port
        ? [NSString stringWithFormat:@"%@:%@", downloadURL.host,
                                     downloadURL.port]
        : downloadURL.host;
    HSLog(NSLocalizedString(@"DevPush 扫码导入请求，来源 %@", nil), source);
    [self enqueueModal:^(void (^done)(void)) {
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"扫码导入", nil)
                             message:[NSString stringWithFormat:
                NSLocalizedString(@"来源：%@\n下载后校验并导入，导入前会再显示权限确认（包声明或未声明默认限制）。链接一次性、10 分钟过期。\n⚠️ 试验性功能：局域网明文传输，勿在公共 Wi-Fi 使用。", nil),
                source]
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"取消", nil)
                      style:UIAlertActionStyleCancel
                    handler:^(UIAlertAction *a) { done(); }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"下载并导入", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
                        done();
                        [self downloadDevPushURL:downloadURL];
                    }]];
        [[self topmostViewController] presentViewController:alert
                                                   animated:YES
                                                 completion:nil];
    }];
}
- (void)downloadDevPushURL:(NSURL *)downloadURL {
    [self showToast:NSLocalizedString(@"正在下载扫码导入文件…", nil)];
    NSURLSessionConfiguration *cfg =
        [NSURLSessionConfiguration defaultSessionConfiguration];
    cfg.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData;
    cfg.URLCache = nil;
    cfg.timeoutIntervalForRequest = 60;
    cfg.timeoutIntervalForResource = 300;
    NSURLSession *session = [NSURLSession sessionWithConfiguration:cfg];
    __weak typeof(self) weakSelf = self;
    __block BOOL oversize = NO;
    NSURLSessionDownloadTask *task = [session
        downloadTaskWithURL:downloadURL
          completionHandler:^(NSURL *location, NSURLResponse *response,
                              NSError *error) {
        [session finishTasksAndInvalidate];
        dispatch_async(dispatch_get_main_queue(), ^{
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2) return;
            NSString *fail = nil;
            NSHTTPURLResponse *http =
                [response isKindOfClass:NSHTTPURLResponse.class]
                    ? (NSHTTPURLResponse *)response : nil;
            if (oversize) {
                fail = NSLocalizedString(@"文件超过 200MB 上限，已取消导入。", nil);
            } else if (error || !location) {
                fail = [NSString stringWithFormat:
                    NSLocalizedString(@"下载失败：%@", nil),
                    error.localizedDescription
                        ?: NSLocalizedString(@"未知错误", nil)];
            } else if (http && (http.statusCode < 200 ||
                                http.statusCode >= 300)) {
                fail = [NSString stringWithFormat:
                    NSLocalizedString(@"下载失败：服务器返回 %ld（链接可能已过期或已被下载）", nil),
                    (long)http.statusCode];
            } else if (response.expectedContentLength > HSDevPushMaxBytes) {
                fail = NSLocalizedString(@"文件超过 200MB 上限，已取消导入。", nil);
            }
            if (fail) {
                HSLog(NSLocalizedString(@"DevPush 扫码下载失败：%@", nil), fail);
                [self2 showAlertWithTitle:NSLocalizedString(@"扫码导入失败", nil)
                                  message:[NSString stringWithFormat:
                    NSLocalizedString(@"%@\n\n请确认手机与电脑在同一 Wi-Fi、路由器未开 AP 隔离，在电脑上重新生成二维码再扫。", nil),
                    fail]];
                return;
            }
            NSString *name = response.suggestedFilename.lastPathComponent;
            if (!name.length) name = downloadURL.lastPathComponent;
            name = HSSanitizedDisplayString(name, 120);
            NSString *ext = name.pathExtension.lowercaseString;
            if (![@[@"stardock", @"zip", @"html", @"htm"]
                    containsObject:ext]) {
                ext = @"stardock";
                name = [name stringByAppendingPathExtension:ext];
            }
            NSString *tmp = [NSTemporaryDirectory()
                stringByAppendingPathComponent:
                    [NSString stringWithFormat:@"devpush-qr-%@.%@",
                     [NSUUID.UUID.UUIDString substringToIndex:8], ext]];
            NSFileManager *fm = NSFileManager.defaultManager;
            [fm removeItemAtPath:tmp error:nil];
            if (![fm moveItemAtPath:location.path toPath:tmp error:nil]) {
                [self2 showAlertWithTitle:NSLocalizedString(@"扫码导入失败", nil)
                                  message:NSLocalizedString(@"保存下载文件失败，请重新生成二维码再扫。", nil)];
                return;
            }
            unsigned long long size = [[fm attributesOfItemAtPath:tmp
                                                            error:nil]
                [NSFileSize] unsignedLongLongValue];
            if (size == 0 || size > (unsigned long long)HSDevPushMaxBytes) {
                [fm removeItemAtPath:tmp error:nil];
                [self2 showAlertWithTitle:NSLocalizedString(@"扫码导入失败", nil)
                                  message:NSLocalizedString(@"下载文件为空或超过 200MB 上限，已取消导入。", nil)];
                return;
            }
            HSLog(NSLocalizedString(@"DevPush 扫码下载完成 %@ %@，开始导入", nil),
                  name, HSByteString(size));
            ImportJob *job = [[ImportJob alloc] init];
            [self2 runImportWithSourceURL:[NSURL fileURLWithPath:tmp]
                                  options:@{@"newProfileName": @""}
                                      job:job presenter:nil
                               completion:^(BOOL ok, NSDictionary *report,
                                            NSError *importError) {
                [fm removeItemAtPath:tmp error:nil];
                if (!ok) {
                    [self2 showAlertWithTitle:
                        NSLocalizedString(@"扫码导入失败", nil)
                                      message:[NSString stringWithFormat:
                        NSLocalizedString(@"%@\n\n原站点没有被改动。请在电脑上重新生成二维码再扫。", nil),
                        importError.localizedDescription
                            ?: NSLocalizedString(@"导入失败", nil)]];
                    return;
                }
                NSString *profileID = report[@"profileID"];
                [self2 showToast:[NSString stringWithFormat:
                    NSLocalizedString(@"已导入「%@」，正在打开", nil),
                    report[@"profileName"] ?: @""] success:YES];
                void (^open)(void) = ^{
                    [self2 switchToProfileID:profileID];
                };
                if (self2.presentedViewController) {
                    [self2 dismissViewControllerAnimated:YES
                                              completion:open];
                } else {
                    open();
                }
            }];
        });
    }];
    [task resume];
    // Streaming cap: cancel as soon as the body passes 200MB
    // instead of checking only after the download completes.
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        while (task.state == NSURLSessionTaskStateRunning) {
            if (task.countOfBytesReceived > HSDevPushMaxBytes ||
                task.countOfBytesExpectedToReceive > HSDevPushMaxBytes) {
                oversize = YES;
                [task cancel];
                break;
            }
            [NSThread sleepForTimeInterval:0.25];
        }
    });
}

#pragma mark Presentation

- (void)presentSheet:(UIViewController *)vc {
    UINavigationController *nav = [[UINavigationController alloc]
        initWithRootViewController:vc];
    nav.modalPresentationStyle = UIModalPresentationPageSheet;
    nav.navigationBar.prefersLargeTitles = NO;
    UINavigationBarAppearance *appearance = [[UINavigationBarAppearance alloc] init];
    [appearance configureWithDefaultBackground]; // system material glass
    appearance.shadowColor = HSHairline();
    appearance.titleTextAttributes = @{NSForegroundColorAttributeName: HSTextPrimary()};
    appearance.largeTitleTextAttributes = @{NSForegroundColorAttributeName: HSTextPrimary()};
    nav.navigationBar.standardAppearance = appearance;
    nav.navigationBar.scrollEdgeAppearance = appearance;
    nav.navigationBar.tintColor = HSAccentText();
    {
        UISheetPresentationController *sheet = nav.sheetPresentationController;
        sheet.detents = @[UISheetPresentationControllerDetent.largeDetent];
        sheet.prefersGrabberVisible = YES;
        sheet.preferredCornerRadius = 28;
    }
    [self presentSheetNav:nav attempt:0];
    [_dockTimer invalidate];
}
- (void)presentSheetNav:(UINavigationController *)nav
                attempt:(NSInteger)attempt {
    UIViewController *top = [self topmostViewController];
    BOOL busy = !top.view.window ||
        [top isKindOfClass:UIAlertController.class] ||
        top.isBeingPresented || top.isBeingDismissed ||
        top.presentedViewController.isBeingDismissed;
    if (busy && attempt < 12) {
        // Another modal (alert/picker/transition) is in the way;
        // retry briefly instead of UIKit silently dropping this.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                     (int64_t)(0.3 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            [self presentSheetNav:nav attempt:attempt + 1];
        });
        return;
    }
    if (!top.view.window) {
        HSLog(NSLocalizedString(@"界面未就绪，已放弃打开面板", nil));
        return;
    }
    [top presentViewController:nav animated:YES completion:nil];
}
- (void)presentProfileManager {
    HSLog(NSLocalizedString(@"打开多开配置列表", nil));
    ProfileListViewController *list = [[ProfileListViewController alloc] init];
    list.shell = self;
    [self presentSheet:list];
}
- (void)presentSettings {
    HSLog(NSLocalizedString(@"打开设置", nil));
    SettingsViewController *settings = [[SettingsViewController alloc] init];
    settings.shell = self;
    [self presentSheet:settings];
}
- (void)presentTools {
    ToolsViewController *tools = [[ToolsViewController alloc] init];
    tools.shell = self;
    [self presentSheet:tools];
}

#pragma mark StarDock API v2 host bridge

- (NSString *)sdActionPerm:(NSString *)action {
    NSDictionary *map = @{
        @"notify": @"notifications",
        @"secureGet": @"secureStore", @"secureSet": @"secureStore",
        @"secureRemove": @"secureStore",
        @"pickFile": @"files", @"saveFile": @"files",
        @"pickMedia": @"photos", @"takePhoto": @"camera",
        @"getLocation": @"location",
        @"clipboardRead": @"clipboard",
        @"clipboardWrite": @"clipboard",
        @"requestBluetooth": @"bluetooth",
        @"discoverLAN": @"lan",
        @"backgroundSyncRegister": @"backgroundSync",
        @"backgroundSyncUnregister": @"backgroundSync",
        @"backgroundSyncList": @"backgroundSync",
        @"backgroundSyncPending": @"backgroundSync",
        @"nfcRead": @"nfc", @"nfcWrite": @"nfc",
    };
    return map[action];
}

- (void)handleSdCall:(NSDictionary *)body {
    // Identity was verified by the script-message handler
    // (profile + app:// origin + main frame + main web view).
    NSString *sdAction = HSStringValue(body[@"sdAction"], 64);
    NSNumber *pageID = [body[@"id"] isKindOfClass:NSNumber.class]
        ? body[@"id"] : nil;
    if (!sdAction || !pageID) return;
    // Duplicate page ID in this generation: reject the new call
    // outright; the in-flight request keeps its reply context.
    NSNumber *sdID = [self registerSdReplyPageID:pageID];
    if (!sdID) return;
    NSMutableDictionary *augmented = [body mutableCopy];
    augmented[@"id"] = sdID; // generation-bound native ID
    body = augmented;
    NSString *perm = [self sdActionPerm:sdAction];
    if (perm) {
        // Native tier enforcement at the use itself: a direct
        // sdCall that skips JS authorize() prompts here.
        [self authorizePermission:perm forUse:YES
                       completion:^(BOOL granted) {
            if (!granted) {
                [self replyStarDockID:sdID ok:NO];
                return;
            }
            [self logAccessType:@"use" perm:perm host:nil
                         result:@"allow" detail:nil];
            [self handleSdCallAuthorized:body];
        }];
        return;
    }
    [self handleSdCallAuthorized:body];
}
- (void)handleSdCallAuthorized:(NSDictionary *)body {
    NSString *sdAction = HSStringValue(body[@"sdAction"], 64);
    NSDictionary *payload =
        [body[@"payload"] isKindOfClass:NSDictionary.class]
            ? body[@"payload"] : @{};
    NSNumber *sdID = [body[@"id"] isKindOfClass:NSNumber.class]
        ? body[@"id"] : nil;
    if (!sdAction || !sdID) return;
    NSDictionary *profile = self.currentProfile;
    if ([sdAction isEqualToString:@"hostInfo"]) {
        [self replyStarDockID:sdID result:@{
            @"appVersion": NSBundle.mainBundle
                .infoDictionary[@"CFBundleShortVersionString"] ?: @"",
            @"permissions":
                HSProfileEffectivePermissions(profile),
        }];
        return;
    }
    if ([sdAction isEqualToString:@"permissionState"]) {
        NSMutableDictionary *out = [NSMutableDictionary dictionary];
        NSArray *declared = HSProfileDeclaredPermissions(profile);
        for (NSString *perm in HSPackagePermissionNames()) {
            out[perm] = ![declared containsObject:perm]
                ? @"undeclared"
                : [self packageAllowsPermission:perm]
                    ? @"granted" : @"denied";
        }
        [self replyStarDockID:sdID result:out];
        return;
    }
    if ([sdAction isEqualToString:@"authorize"]) {
        [self sdAuthorize:HSStringValue(payload[@"perm"], 64) id:sdID];
        return;
    }
    // keepAwake/share/openExternal reuse the v1 native paths.
    if ([sdAction isEqualToString:@"keepAwake"]) {
        _sdKeepAwake = HSBoolValue(payload[@"on"], NO);
        [self applyIdleTimerState];
        [self replyStarDockID:sdID ok:YES];
        return;
    }
    if ([sdAction isEqualToString:@"share"] ||
        [sdAction isEqualToString:@"openExternal"]) {
        NSMutableDictionary *rewritten = [payload mutableCopy];
        rewritten[@"id"] = sdID;
        rewritten[@"action"] = [sdAction isEqualToString:@"share"]
            ? @"sdShare" : @"sdOpenExternal";
        // Re-dispatch through the script-message handler logic by
        // posting to self via a synthetic message is not possible;
        // handle inline below.
        if ([sdAction isEqualToString:@"share"]) {
            [self sdSharePayload:payload id:sdID];
        } else {
            [self sdOpenExternalPayload:payload id:sdID];
        }
        return;
    }
    if ([sdAction isEqualToString:@"notify"]) {
        NSString *title = HSStringValue(payload[@"title"], 120);
        if (!title.length) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        UNUserNotificationCenter *center =
            UNUserNotificationCenter.currentNotificationCenter;
        [center requestAuthorizationWithOptions:
            UNAuthorizationOptionAlert | UNAuthorizationOptionSound
            completionHandler:^(BOOL granted, NSError *error) {
            dispatch_async(dispatch_get_main_queue(), ^{
                if (!granted) {
                    [self replyStarDockID:sdID ok:NO];
                    return;
                }
                UNMutableNotificationContent *content =
                    [[UNMutableNotificationContent alloc] init];
                content.title = title;
                content.body = HSStringValue(payload[@"body"], 500)
                    ?: @"";
                content.sound = UNNotificationSound.defaultSound;
                UNNotificationRequest *request =
                    [UNNotificationRequest
                        requestWithIdentifier:
                            NSUUID.UUID.UUIDString
                        content:content trigger:nil];
                [center addNotificationRequest:request
                    withCompletionHandler:^(NSError *err) {
                    dispatch_async(dispatch_get_main_queue(), ^{
                        [self replyStarDockID:sdID ok:!err];
                    });
                }];
            });
        }];
    } else if ([sdAction isEqualToString:@"secureGet"] ||
               [sdAction isEqualToString:@"secureSet"] ||
               [sdAction isEqualToString:@"secureRemove"]) {
        NSString *key = [NSString stringWithFormat:@"%@\x1f%@",
            self.currentProfileID ?: @"?",
            HSStringValue(payload[@"key"], 128) ?: @""];
        if ([sdAction isEqualToString:@"secureGet"]) {
            NSString *value = [self keychainValueForKey:key];
            [self replyStarDockID:sdID
                           result:value ?: [NSNull null]];
        } else if ([sdAction isEqualToString:@"secureSet"]) {
            BOOL ok = [self setKeychainValue:
                HSStringValue(payload[@"value"], 8192) ?: @""
                                       forKey:key];
            [self replyStarDockID:sdID ok:ok];
        } else {
            [self replyStarDockID:sdID
                ok:[self setKeychainValue:nil forKey:key]];
        }
    } else if ([sdAction isEqualToString:@"discoverLAN"]) {
        [self replyStarDockID:sdID result:@{
            @"state": HSLANManager.sharedManager.stateDictionary ?: @{},
            @"peers": HSLANManager.sharedManager.peers ?: @[],
        }];
    } else if ([sdAction isEqualToString:@"backgroundSyncRegister"]) {
        // System-scheduled wake-up via BGTaskScheduler (no
        // entitlement needed; identifiers declared in
        // Info.plist). The OS picks the actual moment.
        NSString *tag = HSStringValue(payload[@"tag"], 64);
        if (!tag.length) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        NSString *urlString = HSStringValue(payload[@"url"], 2048);
        if (urlString.length) {
            NSURL *url = [NSURL URLWithString:urlString];
            if (![url.scheme.lowercaseString
                    isEqualToString:@"https"] ||
                ![self networkHostAllowed:url.host]) {
                [self replyStarDockID:sdID ok:NO];
                return;
            }
        }
        NSInteger interval = [payload[@"minIntervalMinutes"]
            isKindOfClass:NSNumber.class]
            ? [payload[@"minIntervalMinutes"] integerValue] : 60;
        interval = MAX(15, MIN(1440, interval));
        NSString *profileID = self.currentProfileID ?: @"?";
        NSMutableDictionary *regs = HSSyncRegistrations();
        regs[[NSString stringWithFormat:@"%@:%@", profileID, tag]] = [@{
            @"profileId": profileID,
            @"tag": tag,
            @"url": urlString ?: @"",
            @"minIntervalMinutes": @(interval),
            @"requiresNetwork":
                @(![payload[@"requiresNetwork"]
                    isKindOfClass:NSNumber.class] ||
                  [payload[@"requiresNetwork"] boolValue]),
            @"requiresCharging":
                @([payload[@"requiresCharging"] boolValue]),
            @"registeredAt": @(NSDate.date.timeIntervalSince1970),
            @"nextAt": @(NSDate.date.timeIntervalSince1970 +
                         interval * 60),
            @"lastFiredAt": @0,
            @"lastStatus": @"",
        } mutableCopy];
        HSSaveSyncRegistrations(regs);
        [self replyStarDockID:sdID ok:HSSubmitSyncTasks()];
    } else if ([sdAction isEqualToString:@"backgroundSyncUnregister"]) {
        NSString *tag = HSStringValue(payload[@"tag"], 64);
        NSString *key = [NSString stringWithFormat:@"%@:%@",
            self.currentProfileID ?: @"?", tag ?: @""];
        NSMutableDictionary *regs = HSSyncRegistrations();
        BOOL existed = regs[key] != nil;
        [regs removeObjectForKey:key];
        HSSaveSyncRegistrations(regs);
        HSSubmitSyncTasks();
        [self replyStarDockID:sdID ok:existed];
    } else if ([sdAction isEqualToString:@"backgroundSyncList"]) {
        NSMutableArray *out = [NSMutableArray array];
        NSDictionary *regs = HSSyncRegistrations();
        for (NSString *key in regs) {
            NSDictionary *reg = regs[key];
            if ([reg[@"profileId"]
                    isEqual:self.currentProfileID ?: @"?"]) {
                [out addObject:reg];
            }
        }
        [self replyStarDockID:sdID result:out];
    } else if ([sdAction isEqualToString:@"backgroundSyncPending"]) {
        NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
        NSArray *pending = [defaults arrayForKey:@"shell.syncPending"]
            ?: @[];
        NSMutableArray *mine = [NSMutableArray array];
        NSMutableArray *keep = [NSMutableArray array];
        for (NSDictionary *event in pending) {
            if (![event isKindOfClass:NSDictionary.class]) continue;
            if ([event[@"profileId"]
                    isEqual:self.currentProfileID ?: @"?"]) {
                NSMutableDictionary *copy = [event mutableCopy];
                [copy removeObjectForKey:@"profileId"];
                [mine addObject:copy];
            } else {
                [keep addObject:event];
            }
        }
        [defaults setObject:keep forKey:@"shell.syncPending"];
        [self replyStarDockID:sdID result:mine];
    } else if ([sdAction isEqualToString:@"updateWidget"]) {
        // Real only with the WidgetKit extension + App Group
        // (macOS/Xcode build); the Linux-built IPA honestly
        // reports widget:false and this resolves false.
        if (!HSWidgetAvailable()) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        NSString *title = HSStringValue(payload[@"title"], 60);
        NSString *text = HSStringValue(payload[@"text"], 200);
        if (!title.length && !text.length) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        NSUserDefaults *shared = [[NSUserDefaults alloc]
            initWithSuiteName:HSAppGroupID()];
        [shared setObject:title ?: @"" forKey:@"widget.title"];
        [shared setObject:text ?: @"" forKey:@"widget.text"];
        [shared setObject:HSStringValue(payload[@"url"], 2048) ?: @""
                   forKey:@"widget.url"];
        [shared setObject:self.currentProfileID ?: @""
                   forKey:@"widget.profileId"];
        [shared setDouble:NSDate.date.timeIntervalSince1970
                   forKey:@"widget.updatedAt"];
        [shared synchronize];
        // WidgetCenter is Swift-only; the timeline refreshes
        // on its policy (<=15 min) — documented, not hidden.
        [self replyStarDockID:sdID ok:YES];
    } else if ([sdAction isEqualToString:@"addShortcut"]) {
        [self sdAddShortcutPayload:payload id:sdID];
    } else if ([sdAction isEqualToString:@"nfcRead"] ||
               [sdAction isEqualToString:@"nfcWrite"]) {
        [self sdNFCPayload:payload
                     write:[sdAction isEqualToString:@"nfcWrite"]
                        id:sdID];
    } else if ([sdAction isEqualToString:@"clipboardRead"]) {
        [self replyStarDockID:sdID
            result:UIPasteboard.generalPasteboard.string ?: @""];
    } else if ([sdAction isEqualToString:@"clipboardWrite"]) {
        UIPasteboard.generalPasteboard.string =
            HSStringValue(payload[@"text"], 8192) ?: @"";
        [self replyStarDockID:sdID ok:YES];
    } else if ([sdAction isEqualToString:@"getLocation"]) {
        if (!_locationManager) {
            _locationManager = [[CLLocationManager alloc] init];
            _locationManager.delegate = self;
        }
        CLAuthorizationStatus status =
            _locationManager.authorizationStatus;
        if (status == kCLAuthorizationStatusNotDetermined) {
            [_locationManager requestWhenInUseAuthorization];
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        if (status == kCLAuthorizationStatusDenied ||
            status == kCLAuthorizationStatusRestricted) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        CLLocation *loc = _locationManager.location;
        if (loc) {
            [self replyStarDockID:sdID result:@{
                @"latitude": @(loc.coordinate.latitude),
                @"longitude": @(loc.coordinate.longitude),
                @"accuracy": @(loc.horizontalAccuracy),
                @"timestamp":
                    @(loc.timestamp.timeIntervalSince1970 * 1000),
            }];
        } else {
            _sdLocationID = sdID;
            [_locationManager requestLocation];
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                (int64_t)(10 * NSEC_PER_SEC)),
                dispatch_get_main_queue(), ^{
                if ([_sdLocationID isEqualToNumber:sdID]) {
                    _sdLocationID = nil;
                    [self replyStarDockID:sdID ok:NO];
                }
            });
        }
    } else if ([sdAction isEqualToString:@"pickFile"]) {
        if (_sdPendingPickID) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdPendingPickID = sdID;
        _sdPendingKind = @"sdPick";
        UIDocumentPickerViewController *picker =
            [[UIDocumentPickerViewController alloc]
                initForOpeningContentTypes:@[UTTypeData] asCopy:YES];
        picker.delegate = self;
        picker.allowsMultipleSelection =
            HSBoolValue(payload[@"multiple"], NO);
        [[self topmostViewController] presentViewController:picker
            animated:YES completion:nil];
    } else if ([sdAction isEqualToString:@"saveFile"]) {
        NSString *dataUrl = HSStringValue(payload[@"dataUrl"],
            70 * 1024 * 1024);
        if (_sdPendingPickID || ![dataUrl hasPrefix:@"data:"]) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        // Basename only: a page-supplied name must never traverse
        // out of the temp directory ("../../x", "/abs/path").
        NSString *rawName = HSStringValue(payload[@"name"], 200)
            ?: @"download";
        NSString *name = HSSanitizedDisplayString(
            rawName.lastPathComponent, 200);
        name = [[name componentsSeparatedByCharactersInSet:
            [NSCharacterSet characterSetWithCharactersInString:@"/\\:"]]
            componentsJoinedByString:@"-"];
        if (!name.length || [name isEqualToString:@"."] ||
            [name isEqualToString:@".."])
            name = @"download";
        NSString *tmp = [[NSTemporaryDirectory()
            stringByAppendingPathComponent:name]
            stringByStandardizingPath];
        if (![tmp hasPrefix:[NSTemporaryDirectory()
                stringByStandardizingPath]]) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        NSString *b64 = [dataUrl componentsSeparatedByString:@","]
            .lastObject;
        NSData *data = [[NSData alloc]
            initWithBase64EncodedString:b64 options:0];
        if (!data || ![data writeToFile:tmp atomically:YES]) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdPendingPickID = sdID;
        _sdPendingSaveDataUrl = dataUrl;
        _sdPendingKind = @"sdSave";
        UIDocumentPickerViewController *picker =
            [[UIDocumentPickerViewController alloc]
                initForExportingURLs:@[[NSURL fileURLWithPath:tmp]]
                              asCopy:YES];
        picker.delegate = self;
        [[self topmostViewController] presentViewController:picker
            animated:YES completion:nil];
    } else if ([sdAction isEqualToString:@"pickMedia"]) {
        if (_sdPendingPickID) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdPendingPickID = sdID;
        PHPickerConfiguration *config =
            [[PHPickerConfiguration alloc] init];
        config.selectionLimit =
            HSBoolValue(payload[@"multiple"], NO) ? 16 : 1;
        NSString *kind = HSStringValue(payload[@"kind"], 16);
        config.filter = [kind isEqualToString:@"video"]
            ? PHPickerFilter.videosFilter
            : [kind isEqualToString:@"image"]
                ? PHPickerFilter.imagesFilter
                : [PHPickerFilter anyFilterMatchingSubfilters:@[
                    PHPickerFilter.imagesFilter,
                    PHPickerFilter.videosFilter]];
        PHPickerViewController *picker =
            [[PHPickerViewController alloc] initWithConfiguration:config];
        picker.delegate = self;
        [[self topmostViewController] presentViewController:picker
            animated:YES completion:nil];
    } else if ([sdAction isEqualToString:@"takePhoto"]) {
        if (_sdPendingPickID ||
            ![UIImagePickerController isSourceTypeAvailable:
                UIImagePickerControllerSourceTypeCamera]) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdPendingPickID = sdID;
        UIImagePickerController *picker =
            [[UIImagePickerController alloc] init];
        picker.sourceType = UIImagePickerControllerSourceTypeCamera;
        picker.delegate = self;
        [[self topmostViewController] presentViewController:picker
            animated:YES completion:nil];
    } else if ([sdAction isEqualToString:@"requestBluetooth"]) {
        if (_sdBluetoothID) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdBluetoothID = sdID;
        if (!_sdCentral) {
            _sdCentral = [[CBCentralManager alloc] initWithDelegate:self
                queue:dispatch_get_main_queue()];
        } else if (_sdCentral.state == CBManagerStatePoweredOn) {
            [_sdCentral scanForPeripheralsWithServices:nil options:nil];
            [self sdBluetoothTimeout:sdID];
        }
        // poweredOn arrives via centralManagerDidUpdateState
    } else {
        [self replyStarDockID:sdID ok:NO];
    }
}

- (void)sdBluetoothTimeout:(NSNumber *)sdID {
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
        (int64_t)(8 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{
        if ([_sdBluetoothID isEqualToNumber:sdID]) {
            _sdBluetoothID = nil;
            [_sdCentral stopScan];
            [self replyStarDockID:sdID ok:NO];
        }
    });
}
- (void)centralManagerDidUpdateState:(CBCentralManager *)central {
    if (!_sdBluetoothID) return;
    if (central.state == CBManagerStatePoweredOn) {
        [central scanForPeripheralsWithServices:nil options:nil];
        [self sdBluetoothTimeout:_sdBluetoothID];
    } else if (central.state == CBManagerStateUnsupported ||
               central.state == CBManagerStateUnauthorized ||
               central.state == CBManagerStatePoweredOff) {
        NSNumber *sdID = _sdBluetoothID;
        _sdBluetoothID = nil;
        [self replyStarDockID:sdID ok:NO];
    }
}
- (void)centralManager:(CBCentralManager *)central
    didDiscoverPeripheral:(CBPeripheral *)peripheral
        advertisementData:(NSDictionary *)advertisementData
                     RSSI:(NSNumber *)RSSI {
    if (!_sdBluetoothID || !peripheral.name.length) return;
    NSNumber *sdID = _sdBluetoothID;
    _sdBluetoothID = nil;
    [central stopScan];
    [self replyStarDockID:sdID result:@{
        @"id": peripheral.identifier.UUIDString ?: @"",
        @"name": peripheral.name ?: @"",
        @"rssi": RSSI ?: @0,
    }];
}

// addShortcut on iOS: no API pins a home-screen icon, so do
// everything the system does allow — dynamic quick action
// (long-press the app icon), NSUserActivity donation (Siri /
// Shortcuts suggestion the user can add), and the existing
// Shortcuts guide for a real home-screen icon. True means
// registered + guide shown, not "icon placed".
- (void)sdAddShortcutPayload:(NSDictionary *)payload
                          id:(NSNumber *)sdID {
    NSString *title = HSStringValue(payload[@"title"], 60);
    if (!title.length) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    NSString *urlString = HSStringValue(payload[@"url"], 2048);
    NSURL *url = urlString.length
        ? [NSURL URLWithString:urlString] : nil;
    if (url && ![url.scheme.lowercaseString isEqualToString:@"http"] &&
        ![url.scheme.lowercaseString isEqualToString:@"https"]) {
        url = nil;
    }
    NSString *profileID = self.currentProfileID ?: @"";
    NSDictionary *userInfo = @{
        @"profileId": profileID,
        @"url": url.absoluteString ?: @"",
        @"title": title,
    };
    NSString *type = [NSString stringWithFormat:@"%@.open-profile",
        NSBundle.mainBundle.bundleIdentifier
            ?: @"com.mystar.htmlshell"];
    UIApplicationShortcutItem *item =
        [[UIApplicationShortcutItem alloc]
            initWithType:type
            localizedTitle:title
            localizedSubtitle:nil
            icon:[UIApplicationShortcutIcon
                iconWithType:UIApplicationShortcutIconTypeFavorite]
            userInfo:userInfo];
    NSMutableArray *items = [NSMutableArray arrayWithObject:item];
    for (UIApplicationShortcutItem *existing in
         UIApplication.sharedApplication.shortcutItems) {
        if (![(id)existing.userInfo[@"profileId"] isEqual:profileID] &&
            items.count < 4) {
            [items addObject:existing];
        }
    }
    UIApplication.sharedApplication.shortcutItems = items;
    NSUserActivity *activity = [[NSUserActivity alloc]
        initWithActivityType:@"com.mystar.htmlshell.open-profile"];
    activity.title = title;
    activity.userInfo = userInfo;
    activity.eligibleForSearch = YES;
    activity.eligibleForPrediction = YES;
    activity.suggestedInvocationPhrase = title;
    activity.keywords = [NSSet setWithObjects:title, @"StarDock", nil];
    _sdDonatedActivity = activity;
    [activity becomeCurrent];
    BOOL guide = ![payload[@"guide"] isKindOfClass:NSNumber.class] ||
        [payload[@"guide"] boolValue];
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (guide && now - _sdLastShortcutGuide >= 30 &&
        self.currentProfile) {
        _sdLastShortcutGuide = now;
        [self presentHomeScreenShortcutGuideForProfile:
            self.currentProfile fromViewController:self];
    }
    [self replyStarDockID:sdID ok:YES];
}
- (BOOL)handleShortcutUserInfo:(NSDictionary *)userInfo {
    NSString *urlString = [userInfo[@"url"]
        isKindOfClass:NSString.class] ? userInfo[@"url"] : @"";
    NSURL *url = urlString.length
        ? [NSURL URLWithString:urlString] : nil;
    if (url && ([url.scheme.lowercaseString
                    isEqualToString:@"http"] ||
                [url.scheme.lowercaseString
                    isEqualToString:@"https"])) {
        [UIApplication.sharedApplication openURL:url options:@{}
            completionHandler:nil];
        return YES;
    }
    NSString *profileID = [userInfo[@"profileId"]
        isKindOfClass:NSString.class] ? userInfo[@"profileId"] : @"";
    if (!profileID.length) return NO;
    NSString *link = [self homeScreenShortcutURLStringForProfileID:
        profileID];
    return [self handleDeepLinkURL:[NSURL URLWithString:link]];
}

// CoreNFC NDEF read/write. Requires the
// com.apple.developer.nfc.readersession.formats entitlement
// in the signing profile; without it HSNFCavailable() is NO,
// capabilities().nfc is false and this resolves false.
- (void)sdNFCPayload:(NSDictionary *)payload
               write:(BOOL)write
                  id:(NSNumber *)sdID {
    if (!HSNFCavailable() || _sdNFCID) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    if (write) {
        NSArray *records = [payload[@"records"]
            isKindOfClass:NSArray.class] ? payload[@"records"] : nil;
        NSMutableArray *payloads = [NSMutableArray array];
        for (NSDictionary *record in records) {
            if (![record isKindOfClass:NSDictionary.class]) continue;
            NSString *type = HSStringValue(record[@"recordType"], 32);
            NSString *data = HSStringValue(record[@"data"], 1024);
            if (!data.length) continue;
            NFCNDEFPayload *ndef = nil;
            if ([type isEqualToString:@"uri"] ||
                [type isEqualToString:@"url"]) {
                ndef = [NFCNDEFPayload
                    wellKnownTypeURIPayloadWithString:data];
            } else {
                ndef = [NFCNDEFPayload
                    wellKnownTypeTextPayloadWithString:data
                    locale:NSLocale.currentLocale];
            }
            if (ndef) [payloads addObject:ndef];
            if (payloads.count >= 16) break;
        }
        if (!payloads.count) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        _sdNFCWriteRecords = payloads;
    } else {
        _sdNFCWriteRecords = nil;
    }
    _sdNFCID = sdID;
    _sdNFCSession = [[NFCNDEFReaderSession alloc]
        initWithDelegate:self
        queue:dispatch_get_main_queue()
        invalidateAfterFirstRead:NO];
    _sdNFCSession.alertMessage = NSLocalizedString(@"把 iPhone 靠近 NFC 标签", nil);
    [_sdNFCSession beginSession];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
        (int64_t)(90 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{
        if ([_sdNFCID isEqualToNumber:sdID]) {
            [_sdNFCSession invalidateSession];
        }
    });
}
- (void)sdNFCFinishWithResult:(id)result {
    NSNumber *sdID = _sdNFCID;
    _sdNFCID = nil;
    _sdNFCWriteRecords = nil;
    NFCNDEFReaderSession *session = _sdNFCSession;
    _sdNFCSession = nil;
    [session invalidateSession];
    if (sdID) [self replyStarDockID:sdID result:result ?: @NO];
}
- (void)readerSession:(NFCNDEFReaderSession *)session
        didDetectTags:(NSArray<__kindof id<NFCNDEFTag>> *)tags {
    id<NFCNDEFTag> tag = tags.firstObject;
    if (!tag) {
        [self sdNFCFinishWithResult:@NO];
        return;
    }
    if (_sdNFCWriteRecords.count) {
        NFCNDEFMessage *message = [[NFCNDEFMessage alloc]
            initWithNDEFRecords:_sdNFCWriteRecords];
        [tag queryNDEFStatusWithCompletionHandler:^(
                NFCNDEFStatus status, NSUInteger capacity,
                NSError *error) {
            dispatch_async(dispatch_get_main_queue(), ^{
                if (error || status != NFCNDEFStatusReadWrite) {
                    [self sdNFCFinishWithResult:@NO];
                    return;
                }
                [tag writeNDEF:message completionHandler:^(
                        NSError *writeError) {
                    dispatch_async(dispatch_get_main_queue(), ^{
                        [self sdNFCFinishWithResult:
                            writeError ? @NO : @YES];
                    });
                }];
            });
        }];
        return;
    }
    [tag readNDEFWithCompletionHandler:^(
            NFCNDEFMessage *message, NSError *error) {
        dispatch_async(dispatch_get_main_queue(), ^{
            if (error || !message) {
                [self sdNFCFinishWithResult:@NO];
                return;
            }
            NSMutableArray *records = [NSMutableArray array];
            for (NFCNDEFPayload *record in message.records) {
                NSString *type = [[NSString alloc]
                    initWithData:record.type
                    encoding:NSUTF8StringEncoding] ?: @"";
                NSString *recordType = type;
                if (record.typeNameFormat ==
                        NFCTypeNameFormatNFCWellKnown) {
                    if ([type isEqualToString:@"T"]) {
                        recordType = @"text";
                    } else if ([type isEqualToString:@"U"]) {
                        recordType = @"uri";
                    }
                }
                NSMutableArray *bytes = [NSMutableArray array];
                const unsigned char *raw = record.payload.bytes;
                for (NSUInteger i = 0; i < record.payload.length;
                     i++) {
                    [bytes addObject:@(raw[i])];
                }
                [records addObject:@{
                    @"recordType": recordType,
                    @"mediaType": @"",
                    @"data": bytes,
                }];
            }
            [self sdNFCFinishWithResult:@{
                @"serialNumber": @"",
                @"records": records,
            }];
        });
    }];
}
- (void)readerSession:(NFCNDEFReaderSession *)session
    didInvalidateWithError:(NSError *)error {
    // Includes missing-entitlement (SecurityViolation) and
    // user cancel: pending call resolves false, honestly.
    if (_sdNFCID) {
        NSNumber *sdID = _sdNFCID;
        _sdNFCID = nil;
        _sdNFCWriteRecords = nil;
        _sdNFCSession = nil;
        [self replyStarDockID:sdID ok:NO];
    }
}
- (void)readerSessionDidBecomeActive:
    (NFCNDEFReaderSession *)session {
}
- (void)readerSession:(NFCNDEFReaderSession *)session
        didDetectNDEFs:(NSArray<NFCNDEFMessage *> *)messages {
    // Read-write sessions deliver via didDetectTags; this
    // required method covers a plain read delivery.
    NSMutableArray *records = [NSMutableArray array];
    for (NFCNDEFMessage *message in messages) {
        for (NFCNDEFPayload *record in message.records) {
            NSString *type = [[NSString alloc]
                initWithData:record.type
                encoding:NSUTF8StringEncoding] ?: @"";
            NSMutableArray *bytes = [NSMutableArray array];
            const unsigned char *raw = record.payload.bytes;
            for (NSUInteger i = 0; i < record.payload.length; i++) {
                [bytes addObject:@(raw[i])];
            }
            [records addObject:@{@"recordType": type,
                @"mediaType": @"", @"data": bytes}];
        }
    }
    [self sdNFCFinishWithResult:@{@"serialNumber": @"",
        @"records": records}];
}

- (void)locationManager:(CLLocationManager *)manager
     didUpdateLocations:(NSArray<CLLocation *> *)locations {
    if (!_sdLocationID) return;
    NSNumber *sdID = _sdLocationID;
    _sdLocationID = nil;
    CLLocation *loc = locations.lastObject;
    if (!loc) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    [self replyStarDockID:sdID result:@{
        @"latitude": @(loc.coordinate.latitude),
        @"longitude": @(loc.coordinate.longitude),
        @"accuracy": @(loc.horizontalAccuracy),
        @"timestamp": @(loc.timestamp.timeIntervalSince1970 * 1000),
    }];
}
- (void)locationManager:(CLLocationManager *)manager
       didFailWithError:(NSError *)error {
    if (!_sdLocationID) return;
    NSNumber *sdID = _sdLocationID;
    _sdLocationID = nil;
    [self replyStarDockID:sdID ok:NO];
}
- (void)picker:(PHPickerViewController *)picker
    didFinishPicking:(NSArray<PHPickerResult *> *)results {
    [picker dismissViewControllerAnimated:YES completion:nil];
    NSNumber *sdID = _sdPendingPickID;
    _sdPendingPickID = nil;
    if (!results.count) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    NSMutableArray *out = [NSMutableArray array];
    __block NSInteger remaining = results.count;
    for (PHPickerResult *result in results) {
        [result.itemProvider loadDataRepresentationForTypeIdentifier:
            UTTypeData.identifier
            completionHandler:^(NSData *data, NSError *error) {
            dispatch_async(dispatch_get_main_queue(), ^{
                if (data && data.length <= 10 * 1024 * 1024) {
                    [out addObject:@{
                        @"name": result.itemProvider.suggestedName
                            ?: @"media",
                        @"size": @(data.length),
                        @"type": @"application/octet-stream",
                        @"dataUrl": [NSString stringWithFormat:
                            @"data:application/octet-stream;base64,%@",
                            [data base64EncodedStringWithOptions:0]],
                    }];
                }
                if (--remaining == 0) {
                    [self replyStarDockID:sdID
                                   result:out.count ? out : @NO];
                }
            });
        }];
    }
}
- (void)imagePickerController:(UIImagePickerController *)picker
    didFinishPickingMediaWithInfo:(NSDictionary *)info {
    [picker dismissViewControllerAnimated:YES completion:nil];
    NSNumber *sdID = _sdPendingPickID;
    _sdPendingPickID = nil;
    UIImage *image = info[UIImagePickerControllerOriginalImage];
    NSData *data = image ? UIImageJPEGRepresentation(image, 0.9) : nil;
    if (!data) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    [self replyStarDockID:sdID result:@{
        @"name": @"photo.jpg", @"size": @(data.length),
        @"type": @"image/jpeg",
        @"dataUrl": [NSString stringWithFormat:
            @"data:image/jpeg;base64,%@",
            [data base64EncodedStringWithOptions:0]],
    }];
}
- (void)imagePickerControllerDidCancel:(UIImagePickerController *)picker {
    [picker dismissViewControllerAnimated:YES completion:nil];
    [self replyStarDockID:_sdPendingPickID ok:NO];
    _sdPendingPickID = nil;
}

- (void)sdSharePayload:(NSDictionary *)payload id:(NSNumber *)sdID {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (now - _lastShareTime < 1.0 || self.presentedViewController) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    _lastShareTime = now;
    NSMutableArray *items = [NSMutableArray array];
    NSString *title = HSStringValue(payload[@"title"], 500);
    NSString *text = HSStringValue(payload[@"text"], 100000);
    NSString *urlString = HSStringValue(payload[@"url"], 4096);
    if (title.length) [items addObject:title];
    if (text.length) [items addObject:text];
    NSURL *shareURL = urlString.length
        ? [NSURL URLWithString:urlString] : nil;
    if (shareURL && ([shareURL.scheme isEqualToString:@"http"] ||
                     [shareURL.scheme isEqualToString:@"https"]))
        [items addObject:shareURL];
    if (!items.count) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:items applicationActivities:nil];
    share.completionWithItemsHandler =
        ^(UIActivityType type, BOOL completed, NSArray *returned,
          NSError *error) {
            [self replyStarDockID:sdID ok:completed];
        };
    share.popoverPresentationController.sourceView = self.view;
    share.popoverPresentationController.sourceRect =
        CGRectMake(self.view.bounds.size.width / 2,
                   self.view.bounds.size.height / 2, 1, 1);
    [[self topmostViewController] presentViewController:share
        animated:YES completion:nil];
}
- (void)sdOpenExternalPayload:(NSDictionary *)payload
                           id:(NSNumber *)sdID {
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (now - _sdLastOpenExternal < 1.0) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    NSString *urlString = HSStringValue(payload[@"url"], 4096);
    NSURL *target = urlString.length
        ? [NSURL URLWithString:urlString] : nil;
    NSString *scheme = target.scheme.lowercaseString ?: @"";
    if (!target.host.length ||
        (![scheme isEqualToString:@"http"] &&
         ![scheme isEqualToString:@"https"])) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    _sdLastOpenExternal = now;
    NSString *shown = target.absoluteString;
    if (shown.length > 160)
        shown = [[shown substringToIndex:160]
            stringByAppendingString:@"…"];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"在浏览器打开？", nil)
                         message:[NSString stringWithFormat:
            NSLocalizedString(@"网页想打开：\n%@", nil), shown]
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
                  style:UIAlertActionStyleCancel
                handler:^(UIAlertAction *a) {
        [self replyStarDockID:sdID ok:NO];
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"打开", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *a) {
        [UIApplication.sharedApplication openURL:target options:@{}
            completionHandler:^(BOOL success) {
            [self replyStarDockID:sdID ok:success];
        }];
    }]];
    [self presentAlertQueued:alert];
}


- (void)documentPicker:(UIDocumentPickerViewController *)controller
    didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
    NSNumber *sdID = _sdPendingPickID;
    _sdPendingPickID = nil;
    NSString *kind = _sdPendingKind;
    _sdPendingKind = nil;
    if ([kind isEqualToString:@"sdSave"]) {
        _sdPendingSaveDataUrl = nil;
        // Export picker already copied the temp file to the
        // user-chosen destination; reaching here means success.
        [self replyStarDockID:sdID ok:urls.count > 0];
        return;
    }
    NSMutableArray *out = [NSMutableArray array];
    for (NSURL *picked in urls) {
        BOOL scoped = [picked startAccessingSecurityScopedResource];
        NSData *data = [NSData dataWithContentsOfURL:picked];
        if (scoped) [picked stopAccessingSecurityScopedResource];
        if (!data || data.length > 10 * 1024 * 1024) {
            [self replyStarDockID:sdID ok:NO];
            return;
        }
        NSString *mime = [UTType typeWithFilenameExtension:
            picked.pathExtension].preferredMIMEType
            ?: @"application/octet-stream";
        [out addObject:@{
            @"name": picked.lastPathComponent ?: @"file",
            @"size": @(data.length), @"type": mime,
            @"dataUrl": [NSString stringWithFormat:
                @"data:%@;base64,%@", mime,
                [data base64EncodedStringWithOptions:0]],
        }];
        if (out.count >= 16) break;
    }
    [self replyStarDockID:sdID result:out.count ? out : @NO];
}
- (void)documentPickerWasCancelled:
    (UIDocumentPickerViewController *)controller {
    [self replyStarDockID:_sdPendingPickID ok:NO];
    _sdPendingPickID = nil;
    _sdPendingSaveDataUrl = nil;
    _sdPendingKind = nil;
}

- (void)sdAuthorize:(NSString *)perm id:(NSNumber *)sdID {
    // Pre-flight only: mints the once grant / session approval the
    // following real uses share. Enforcement lives in
    // authorizePermission:forUse:completion:, not in JS.
    if (!perm || ![HSPackagePermissionNames() containsObject:perm]) {
        [self replyStarDockID:sdID ok:NO];
        return;
    }
    [self authorizePermission:perm forUse:NO
                   completion:^(BOOL granted) {
        [self replyStarDockID:sdID ok:granted];
    }];
}

// Keychain-backed encrypted store (per profile namespace).
- (NSString *)keychainValueForKey:(NSString *)key {
    NSDictionary *query = @{
        (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
        (__bridge id)kSecAttrService: @"com.mystar.stardock.secure",
        (__bridge id)kSecAttrAccount: key,
        (__bridge id)kSecReturnData: @YES,
    };
    CFTypeRef result = NULL;
    OSStatus status = SecItemCopyMatching(
        (__bridge CFDictionaryRef)query, &result);
    if (status != errSecSuccess || !result) return nil;
    NSData *data = (__bridge_transfer NSData *)result;
    return [[NSString alloc] initWithData:data
                                 encoding:NSUTF8StringEncoding];
}
- (BOOL)setKeychainValue:(NSString *)value forKey:(NSString *)key {
    NSDictionary *query = @{
        (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
        (__bridge id)kSecAttrService: @"com.mystar.stardock.secure",
        (__bridge id)kSecAttrAccount: key,
    };
    SecItemDelete((__bridge CFDictionaryRef)query);
    if (!value) return YES;
    NSMutableDictionary *item = [query mutableCopy];
    item[(__bridge id)kSecValueData] =
        [value dataUsingEncoding:NSUTF8StringEncoding];
    item[(__bridge id)kSecAttrAccessible] =
        (__bridge id)kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly;
    return SecItemAdd((__bridge CFDictionaryRef)item, NULL)
        == errSecSuccess;
}


// Fine-grained permission panel: per-permission toggle/tier,
// one-tap revoke (single/app/global sensitive), access log.
// Undeclared permissions cannot be turned on.
- (void)presentPermissionPanelForProfile:(NSDictionary *)profile
                     fromViewController:(UIViewController *)presenter {
    NSMutableDictionary *live = nil;
    for (NSMutableDictionary *p in self.profiles)
        if ([p[@"id"] isEqualToString:profile[@"id"]]) live = p;
    if (!live) return;
    NSArray *declared = HSProfileDeclaredPermissions(live);
    NSDictionary *granted =
        [live[@"pkgGranted"] isKindOfClass:NSDictionary.class]
            ? live[@"pkgGranted"] : nil;
    NSMutableArray *lines = [NSMutableArray array];
    NSArray *allowlist =
        [live[@"pkgNetworkAllowlist"] isKindOfClass:NSArray.class]
            ? live[@"pkgNetworkAllowlist"] : nil;
    [lines addObject:allowlist
        ? [NSString stringWithFormat:NSLocalizedString(@"联网范围：仅 %@", nil),
              [allowlist componentsJoinedByString:@"、"]]
        : NSLocalizedString(@"联网范围：任意服务器（未声明域名白名单）", nil)];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"权限 · %@", nil), live[@"name"] ?: @""]
                         message:[lines componentsJoinedByString:@"\n"]
                  preferredStyle:UIAlertControllerStyleActionSheet];
    for (NSString *perm in HSPackagePermissionNames()) {
        if (![declared containsObject:perm]) continue;
        BOOL on = !(granted &&
            [granted[perm] isKindOfClass:NSNumber.class] &&
            ![(NSNumber *)granted[perm] boolValue]);
        NSString *tier = HSProfileTier(live, perm);
        NSString *tierLabel = [tier isEqualToString:@"once"]
            ? NSLocalizedString(@"仅一次", nil)
            : [tier isEqualToString:@"session"]
                ? NSLocalizedString(@"本次运行", nil)
                : NSLocalizedString(@"始终", nil);
        NSString *title = [NSString stringWithFormat:@"%@：%@（%@）",
            HSPackagePermissionDisplayName(perm),
            on ? NSLocalizedString(@"已授权", nil)
               : NSLocalizedString(@"已撤销", nil), tierLabel];
        [alert addAction:[UIAlertAction actionWithTitle:title
            style:UIAlertActionStyleDefault
            handler:^(UIAlertAction *a) {
            [self presentPermissionChoicesForProfile:live
                                                perm:perm
                                                on:on
                                         presenter:presenter];
        }]];
    }
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"撤销全部权限（不删数据）", nil)
                  style:UIAlertActionStyleDestructive
                handler:^(UIAlertAction *a) {
        NSMutableDictionary *g = [NSMutableDictionary dictionary];
        for (NSString *perm in declared) g[perm] = @NO;
        live[@"pkgGranted"] = g;
        [self clearSessionApprovalsForProfileID:live[@"id"]];
        [self appendLogToProfile:live type:@"revoke" perm:nil
                          result:@"deny" detail:@"app"];
        [self saveProfiles];
        [self pushStarDockPermissions];
        [self presentPermissionPanelForProfile:live
                            fromViewController:presenter];
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"恢复到声明集", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *a) {
        NSMutableDictionary *g = [NSMutableDictionary dictionary];
        for (NSString *perm in declared) g[perm] = @YES;
        live[@"pkgGranted"] = g;
        [self appendLogToProfile:live type:@"grant" perm:nil
                          result:@"allow" detail:@"restore"];
        [self saveProfiles];
        [self pushStarDockPermissions];
        [self presentPermissionPanelForProfile:live
                            fromViewController:presenter];
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"撤销所有应用的敏感权限", nil)
                  style:UIAlertActionStyleDestructive
                handler:^(UIAlertAction *a) {
        for (NSMutableDictionary *p in self.profiles) {
            NSMutableDictionary *g =
                [p[@"pkgGranted"] isKindOfClass:NSDictionary.class]
                    ? [p[@"pkgGranted"] mutableCopy]
                    : [NSMutableDictionary dictionary];
            for (NSString *perm in
                    HSProfileDeclaredPermissions(p))
                if (HSPermissionIsSensitive(perm)) g[perm] = @NO;
            p[@"pkgGranted"] = g;
            [self appendLogToProfile:p type:@"revoke" perm:nil
                              result:@"deny"
                              detail:@"global sensitive"];
        }
        [self clearSessionApprovalsForProfileID:nil];
        [self saveProfiles];
        [self pushStarDockPermissions];
        [self presentPermissionPanelForProfile:live
                            fromViewController:presenter];
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"查看访问记录", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *a) {
        NSMutableArray *rows = [NSMutableArray array];
        NSArray *log = HSPruneLog(live[@"pkgAccessLog"]);
        NSDateFormatter *fmt = [[NSDateFormatter alloc] init];
        fmt.dateFormat = @"MM-dd HH:mm";
        for (NSString *entry in log.reverseObjectEnumerator) {
            NSArray *parts = [entry componentsSeparatedByString:@"|"];
            if (parts.count < 5) continue;
            NSMutableString *row = [NSMutableString stringWithFormat:
                @"%@ · %@", [fmt stringFromDate:
                    [NSDate dateWithTimeIntervalSince1970:
                        [parts[0] doubleValue]]], parts[1]];
            if ([parts[2] length])
                [row appendFormat:@" · %@",
                    HSPackagePermissionDisplayName(parts[2])];
            if ([parts[3] length])
                [row appendFormat:@" · %@", parts[3]];
            if ([parts[4] length])
                [row appendFormat:@" · %@", parts[4]];
            [rows addObject:row];
            if (rows.count >= 50) break;
        }
        UIAlertController *logAlert = [UIAlertController
            alertControllerWithTitle:
                NSLocalizedString(@"访问记录（本地，不上报）", nil)
                             message:rows.count
                ? [rows componentsJoinedByString:@"\n"]
                : NSLocalizedString(@"暂无记录。", nil)
                      preferredStyle:UIAlertControllerStyleAlert];
        [logAlert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"清空记录", nil)
                      style:UIAlertActionStyleDestructive
                    handler:^(UIAlertAction *x) {
            live[@"pkgAccessLog"] = @[HSEncodeLogEntry(
                @"revoke", nil, nil, nil, @"log cleared")];
            [self saveProfiles];
        }]];
        [logAlert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"好", nil)
                      style:UIAlertActionStyleDefault handler:nil]];
        [(presenter ?: [self topmostViewController])
            presentViewController:logAlert animated:YES
                       completion:nil];
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
                  style:UIAlertActionStyleCancel handler:nil]];
    alert.popoverPresentationController.sourceView =
        (presenter ?: self).view;
    alert.popoverPresentationController.sourceRect =
        CGRectMake((presenter ?: self).view.bounds.size.width / 2,
                   (presenter ?: self).view.bounds.size.height / 2,
                   1, 1);
    [(presenter ?: [self topmostViewController])
        presentViewController:alert animated:YES completion:nil];
}
- (void)appendLogToProfile:(NSMutableDictionary *)profile
                      type:(NSString *)type perm:(NSString *)perm
                    result:(NSString *)result
                    detail:(NSString *)detail {
    NSMutableArray *log = [HSPruneLog(profile[@"pkgAccessLog"])
        mutableCopy];
    [log addObject:HSEncodeLogEntry(type, perm, nil, result, detail)];
    profile[@"pkgAccessLog"] = HSPruneLog(log);
}
- (void)presentPermissionChoicesForProfile:(NSMutableDictionary *)live
                                      perm:(NSString *)perm
                                        on:(BOOL)on
                                 presenter:(UIViewController *)presenter {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:HSPackagePermissionDisplayName(perm)
                         message:live[@"pkgPermissionReasons"][perm]
                  preferredStyle:UIAlertControllerStyleActionSheet];
    NSArray *choices = on
        ? @[NSLocalizedString(@"撤销此权限", nil), NSLocalizedString(@"改为仅一次", nil), NSLocalizedString(@"改为本次运行", nil), NSLocalizedString(@"改为始终", nil)]
        : @[NSLocalizedString(@"恢复此权限", nil)];
    for (NSInteger i = 0; i < choices.count; i++) {
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(choices[i], nil)
                      style:i == 0 && on
                          ? UIAlertActionStyleDestructive
                          : UIAlertActionStyleDefault
                    handler:^(UIAlertAction *a) {
            NSMutableDictionary *granted =
                [live[@"pkgGranted"] isKindOfClass:NSDictionary.class]
                    ? [live[@"pkgGranted"] mutableCopy]
                    : [NSMutableDictionary dictionary];
            if (!on) {
                granted[perm] = @YES;
                live[@"pkgGranted"] = granted;
                [self appendLogToProfile:live type:@"grant" perm:perm
                                  result:@"allow" detail:nil];
            } else if (i == 0) {
                granted[perm] = @NO;
                live[@"pkgGranted"] = granted;
                [_sdSessionApproved removeObject:
                    [self sessionApprovalKeyForProfileID:live[@"id"]
                                                    perm:perm]];
                [self appendLogToProfile:live type:@"revoke" perm:perm
                                  result:@"deny" detail:nil];
            } else {
                NSMutableDictionary *tiers =
                    [live[@"pkgTiers"] isKindOfClass:NSDictionary.class]
                        ? [live[@"pkgTiers"] mutableCopy]
                        : [NSMutableDictionary dictionary];
                tiers[perm] = @[@"once", @"session", @"always"][i - 1];
                live[@"pkgTiers"] = tiers;
                [_sdSessionApproved removeObject:
                    [self sessionApprovalKeyForProfileID:live[@"id"]
                                                    perm:perm]];
            }
            [self saveProfiles];
            [self pushStarDockPermissions];
            [self presentPermissionPanelForProfile:live
                                fromViewController:presenter];
        }]];
    }
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
                  style:UIAlertActionStyleCancel handler:nil]];
    alert.popoverPresentationController.sourceView =
        (presenter ?: self).view;
    alert.popoverPresentationController.sourceRect =
        CGRectMake((presenter ?: self).view.bounds.size.width / 2,
                   (presenter ?: self).view.bounds.size.height / 2,
                   1, 1);
    [(presenter ?: [self topmostViewController])
        presentViewController:alert animated:YES completion:nil];
}

#pragma mark .stardock package permissions (v3.7)

// Undeclared permission = denied for every profile: packages use
// their declared set; plain HTML/ZIP/paste/share (and legacy
// profiles with no stored set) get only network+storage defaults,
// so having no manifest never grants more than declaring.
- (BOOL)packageAllowsPermission:(NSString *)permission {
    int index = hs_perm_index(permission.UTF8String);
    if (index < 0) return NO; // unknown permission = denied
    NSString *pid = self.currentProfileID;
    if (pid.length) {
        @synchronized (self) {
            if (_permCacheGeneration == _permGeneration &&
                [_permCacheProfileID isEqualToString:pid])
                return hs_perm_mask_allows(_permCacheMask, index)
                    ? YES : NO;
        }
    }
    // Cache miss (first check, profile switch, or any profile
    // mutation since): rebuild from HSProfileEffectivePermissions
    // exactly as before, then serve hits from the mask.
    NSDictionary *profile = self.currentProfile;
    HSPermMask mask = 0;
    for (NSString *perm in HSProfileEffectivePermissions(profile))
        mask |= hs_perm_bit(hs_perm_index(perm.UTF8String));
    if (pid.length && [profile[@"id"] isEqualToString:pid]) {
        @synchronized (self) {
            _permCacheProfileID = [pid copy];
            _permCacheGeneration = _permGeneration;
            _permCacheMask = mask;
        }
    }
    return hs_perm_mask_allows(mask, index) ? YES : NO;
}
- (BOOL)networkHostAllowed:(NSString *)host {
    if (![self packageAllowsPermission:@"network"]) return NO;
    NSDictionary *profile = self.currentProfile;
    NSArray *allowlist =
        [profile[@"pkgNetworkAllowlist"] isKindOfClass:NSArray.class]
            ? profile[@"pkgNetworkAllowlist"] : nil;
    if (!allowlist) return YES;
    if (HSHostMatchesAllowlist(host, allowlist)) return YES;
    NSArray *userAllow =
        [profile[@"pkgUserAllowlist"] isKindOfClass:NSArray.class]
            ? profile[@"pkgUserAllowlist"] : nil;
    if (userAllow && HSHostMatchesAllowlist(host, userAllow))
        return YES;
    [self logAccessType:@"network" perm:@"network" host:host
                 result:@"deny" detail:@"blocked"];
    return NO;
}
- (void)logAccessType:(NSString *)type perm:(NSString *)perm
                 host:(NSString *)host result:(NSString *)result
               detail:(NSString *)detail {
    NSMutableDictionary *profile = nil;
    for (NSMutableDictionary *p in self.profiles)
        if ([p[@"id"] isEqualToString:self.currentProfileID])
            profile = p;
    if (!profile) return;
    NSMutableArray *log = [HSPruneLog(profile[@"pkgAccessLog"])
        mutableCopy];
    [log addObject:HSEncodeLogEntry(type, perm, host, result, detail)];
    while (log.count > 1000) [log removeObjectAtIndex:0];
    profile[@"pkgAccessLog"] = log;
    [self saveProfiles]; // coalesced: deny bursts = one write
}
- (NSString *)packagePermissionDeniedText:(NSString *)permission {
    return [NSString stringWithFormat:
        NSLocalizedString(@"未声明%@权限，已拦截。需要此能力请用声明了该权限的 .stardock 包导入", nil),
        HSPackagePermissionDisplayName(permission)];
}
- (BOOL)checkPackagePermission:(NSString *)permission {
    if ([self packageAllowsPermission:permission]) return YES;
    HSLog(NSLocalizedString(@"星坞包权限拦截：%@ 未声明", nil), permission);
    NSTimeInterval now = NSDate.date.timeIntervalSince1970;
    if (now - _lastPackageDenyToast >= 3 ||
        ![_lastPackageDenyPermission isEqualToString:permission]) {
        _lastPackageDenyToast = now;
        _lastPackageDenyPermission = [permission copy];
        [self showToast:[self packagePermissionDeniedText:permission]];
    }
    return NO;
}
- (BOOL)checkPackagePermissionWithAlert:(NSString *)permission {
    if ([self packageAllowsPermission:permission]) return YES;
    HSLog(NSLocalizedString(@"星坞包权限拦截：%@ 未声明", nil), permission);
    [self showAlertWithTitle:NSLocalizedString(@"权限未声明", nil)
                     message:[self packagePermissionDeniedText:permission]];
    return NO;
}
- (void)presentLAN {
    // LAN host/join entry (dock pill): package must declare lan.
    if (![self checkPackagePermissionWithAlert:@"lan"]) return;
    HSLog(NSLocalizedString(@"打开局域网联机（试验性）", nil));
    HSLANViewController *lan = [[HSLANViewController alloc] init];
    lan.showsCloseButton = YES;
    [self presentSheet:lan];
}
// v3.6: native -> page LAN pushes. JSON is embedded as an array
// literal ([0] unwraps) so arbitrary strings stay safely escaped.
- (void)pushLANJSON:(NSDictionary *)dict
           toFunction:(NSString *)function {
    if (!self.webView || !dict ||
        ![self isLocalProfileURL:self.webView.URL]) return;
    NSData *json = [NSJSONSerialization dataWithJSONObject:@[dict]
                                                   options:0 error:nil];
    if (!json) return;
    NSString *jsonString = [[NSString alloc] initWithData:json
                                                 encoding:NSUTF8StringEncoding];
    if (!jsonString) return;
    NSString *js = [NSString stringWithFormat:
        @"if(window.StarDockLAN&&window.StarDockLAN.%@)"
        @"window.StarDockLAN.%@(%@[0]);",
        function, function, jsonString];
    [self.webView evaluateJavaScript:js completionHandler:nil];
}
- (void)pushLANStateToPage {
    // LAN data only reaches pages whose profile declared lan;
    // undeclared content cannot receive room traffic by default.
    if (![self packageAllowsPermission:@"lan"]) return;
    [self pushLANJSON:HSLANManager.sharedManager.stateDictionary
           toFunction:@"_setState"];
}
- (void)pushLANMessageToPage:(NSDictionary *)detail {
    if (![self packageAllowsPermission:@"lan"]) return;
    [self pushLANJSON:detail toFunction:@"_recv"];
}
- (void)pushLANEventToPage:(NSDictionary *)event {
    // Error events still surface (e.g. send denied); room events
    // (peer joined/sync) require the lan declaration.
    if (![self packageAllowsPermission:@"lan"] &&
        ![event[@"kind"] isEqualToString:@"error"]) return;
    [self pushLANJSON:event toFunction:@"_event"];
}
- (void)updateLANPill {
    if (!self.lanPill) return;
    HSLANManager *manager = HSLANManager.sharedManager;
    BOOL active = ![manager.state isEqualToString:@"idle"];
    self.lanPill.hidden = !active || self.videoFullscreen;
    if (!active) return;
    NSString *title;
    if ([manager.state isEqualToString:@"hosting"]) {
        title = [NSString stringWithFormat:
            NSLocalizedString(@"联机 · 房主 %@ · %lu 人", nil),
            manager.pairingCode ?: @"",
            (unsigned long)manager.peers.count];
    } else if ([manager.state isEqualToString:@"joining"]) {
        title = NSLocalizedString(@"联机 · 加入中…", nil);
    } else if (manager.reconnecting) {
        title = NSLocalizedString(@"联机 · 重连中…", nil);
    } else {
        title = [NSString stringWithFormat:
            NSLocalizedString(@"联机 · %lu 人", nil),
            (unsigned long)manager.peers.count];
    }
    // LAN v2: the pill must not make plaintext look encrypted.
    if ([manager.state isEqualToString:@"hosting"] ||
        [manager.state isEqualToString:@"connected"]) {
        NSString *auth = manager.encAuth;
        if ([auth isEqualToString:@"plain"]) {
            title = [title stringByAppendingString:
                NSLocalizedString(@" · ⚠明文", nil)];
        } else if (auth) {
            title = [title stringByAppendingString:@" 🔒"];
        }
    }
    [self.lanPill setTitle:title forState:UIControlStateNormal];
    self.lanPill.accessibilityLabel = [NSString stringWithFormat:
        NSLocalizedString(@"%@，点按打开局域网联机面板", nil), title];
    [self layoutChrome];
    [self bringChromeToFront];
}
- (void)presentCatalog {
    // In-app curated catalog (bundled catalog.html): mirror-first
    // catalog fetch, offline cache, search/filter/detail in page;
    // import taps navigate to stardock://import which is routed
    // back into the confirm-first deep-link import flow.
    UIViewController *vc = [[UIViewController alloc] init];
    vc.title = NSLocalizedString(@"星坞精选", nil);
    WKWebViewConfiguration *cfg = [[WKWebViewConfiguration alloc] init];
    WKWebView *wv = [[WKWebView alloc] initWithFrame:vc.view.bounds
                                       configuration:cfg];
    _catalogWebView = wv; // catalog identity, no bridge handlers
    wv.autoresizingMask = UIViewAutoresizingFlexibleWidth |
        UIViewAutoresizingFlexibleHeight;
    wv.navigationDelegate = (id<WKNavigationDelegate>)self;
    [vc.view addSubview:wv];
    vc.navigationItem.rightBarButtonItem =
        [[UIBarButtonItem alloc] initWithBarButtonSystemItem:
            UIBarButtonSystemItemDone target:self
            action:@selector(catalogDoneTapped)];
    UINavigationController *nav =
        [[UINavigationController alloc] initWithRootViewController:vc];
    [[self topmostViewController] presentViewController:nav
                                               animated:YES completion:nil];
    NSString *path = [NSBundle.mainBundle pathForResource:@"catalog"
                                                   ofType:@"html"
                                              inDirectory:@"www"];
    if (path) [wv loadFileURL:[NSURL fileURLWithPath:path]
        allowingReadAccessToURL:[NSURL fileURLWithPath:
            path.stringByDeletingLastPathComponent]];
}
- (void)catalogDoneTapped {
    [[self topmostViewController] dismissViewControllerAnimated:YES
                                                     completion:nil];
}
- (void)presentImportSheet {
    [self presentImportSheetWithInitialAction:nil];
}
- (void)presentImportSheetWithInitialAction:(NSString *)action {
    [self flushPageDataWithReason:NSLocalizedString(@"导入", nil)
              blurActiveElement:NO completion:nil];
    HSLog(NSLocalizedString(@"打开导入页 initialAction=%@", nil), action ?: NSLocalizedString(@"(无)", nil));
    ImportViewController *importVC = [[ImportViewController alloc] init];
    importVC.shell = self;
    importVC.initialAction = action;
    [self presentSheet:importVC];
}
- (void)presentImportSheetWithExternalURL:(NSURL *)url {
    if ([HSPackageCrypto isKeyFileURL:url]) {
        NSError *keyError = nil;
        NSString *distId = [HSPackageCrypto importKeyFileAtURL:url
                                                          error:&keyError];
        [self showAlertWithTitle:distId
            ? NSLocalizedString(@"授权钥匙已导入", nil)
            : NSLocalizedString(@"授权钥匙导入失败", nil)
            message:distId
            ? NSLocalizedString(@"钥匙已存入本机钥匙串。现在导入对应的加密包即可打开；复制到其他设备无授权无法打开。", nil)
            : (keyError.localizedDescription ?: @"")];
        return;
    }
    if ([HSSkillCenter isSkillPackageURL:url]) {
        [HSSkillCenter presentSkillPackageAtURL:url
                           fromViewController:self];
        return;
    }
    ImportViewController *importVC = [[ImportViewController alloc] init];
    importVC.shell = self;
    importVC.externalURL = url;
    [self presentSheet:importVC];
}
#pragma mark Deep links (v3.8, stardock://)

// Supported forms (import/join are confirm-first, nothing installs
// or joins silently; open only switches to an existing profile):
//   stardock://open?profile=<profile id>  (home-screen shortcut)
//   stardock://import?url=<https://.../site.zip|.stardock|.html>
//   stardock://import?text=<HTML code or an http(s) link>
//   stardock://import?html=<HTML code>        (alias of text=)
//   ...&name=<suggested new-profile name>     (optional, import only)
//   ...&sha256=<64 hex>&size=<bytes>          (optional; when present
//     the re-downloaded bytes must match exactly or import is refused.
//     Catalog/share pages always send both for official picks.)
//   stardock://join?host=<ip>&port=<n>&code=<4 digits>&room=<name>
// A deep link can never name a local file path: files arrive via
// 打开方式 / share sheet (document types), not via URL parameters.
- (BOOL)handleDeepLinkURL:(NSURL *)url {
    // stardock:// (main app) or stardock<N>:// (clone builds).
    NSString *scheme = url.scheme.lowercaseString ?: @"";
    // Strict scheme: "stardock" or clone "stardock<N>" with N a
    // plain positive integer (no "stardock1x" / "stardock01").
    BOOL schemeOK = [scheme isEqualToString:@"stardock"];
    if (!schemeOK && [scheme hasPrefix:@"stardock"] &&
        scheme.length > 8) {
        NSString *suffix = [scheme substringFromIndex:8];
        NSCharacterSet *digits =
            [NSCharacterSet decimalDigitCharacterSet];
        schemeOK = [suffix rangeOfCharacterFromSet:
                        digits.invertedSet].location == NSNotFound &&
            ![suffix hasPrefix:@"0"];
    }
    if (!schemeOK) return NO;
    NSString *host = url.host.lowercaseString ?: @"";
    // Log the action only: query values may carry tokens or code.
    HSLog(NSLocalizedString(@"收到深链 stardock://%@", nil), host);
    if ([host isEqualToString:@"skill"]) {
        return [HSSkillCenter handleSkillDeepLinkURL:url
                                fromViewController:self];
    }
    if ([host isEqualToString:@"join"]) {
        [self handleJoinDeepLinkURL:url];
        return YES;
    }
    if ([host isEqualToString:@"open"]) {
        [self handleOpenProfileDeepLinkURL:url];
        return YES;
    }
    if ([host isEqualToString:@"share-card"]) {
        // Share cards are generated in-app only (catalog/profile);
        // an external link must not mint a poster with fake fields.
        [self showAlertWithTitle:NSLocalizedString(@"这个深链不支持", nil)
            message:NSLocalizedString(@"分享卡只能在星坞精选或配置菜单里生成。", nil)];
        return YES;
    }
    if (![host isEqualToString:@"import"]) {
        [self showAlertWithTitle:NSLocalizedString(@"这个深链不支持", nil)
            message:NSLocalizedString(@"星坞深链有四种：stardock://open?profile=配置ID 直达打开配置（主屏幕快捷方式用），stardock://import?url=下载链接（或 text=HTML代码）导入站点，stardock://join?... 加入联机房间，stardock://skill/stardock-mobile 打开 Skill 中心。", nil)];
        return YES;
    }
    NSURLComponents *components =
        [NSURLComponents componentsWithURL:url resolvingAgainstBaseURL:NO];
    NSMutableDictionary<NSString *, NSString *> *params =
        [NSMutableDictionary dictionary];
    for (NSURLQueryItem *item in components.queryItems) {
        if (item.name.length && item.value && !params[item.name])
            params[item.name] = item.value;
    }
    if (params[@"file"] || params[@"path"]) {
        [self showAlertWithTitle:NSLocalizedString(@"深链不能指定本机文件", nil)
            message:NSLocalizedString(@"出于安全，深链不读取本机文件路径。请在文件 App 里对 .stardock / .zip / .html 文件选「用星坞打开」，或用 stardock://import?url=下载链接。", nil)];
        return YES;
    }
    ImportViewController *importVC = [[ImportViewController alloc] init];
    importVC.shell = self;
    NSString *name = [params[@"name"]
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet];
    name = HSSanitizedDisplayString(name, 40);
    importVC.deepLinkName = name.length ? name : nil;
    // sha256=/size= are integrity pins, never decoration: a malformed
    // pin refuses the whole link instead of being silently dropped
    // (dropping it would downgrade a pinned import to an unpinned one).
    NSString *shaParam = [params[@"sha256"]
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet].lowercaseString;
    if (shaParam.length) {
        NSCharacterSet *hexSet = [NSCharacterSet
            characterSetWithCharactersInString:@"0123456789abcdef"];
        BOOL shaOK = shaParam.length == 64 &&
            [shaParam rangeOfCharacterFromSet:hexSet.invertedSet].location ==
                NSNotFound;
        if (!shaOK) {
            [self showAlertWithTitle:NSLocalizedString(@"深链链接无效", nil)
                message:NSLocalizedString(@"stardock://import 的 sha256= 必须是 64 位十六进制哈希。链接可能被改过，已拒绝导入。", nil)];
            return YES;
        }
        importVC.deepLinkSHA256 = shaParam;
    }
    NSString *sizeParam = [params[@"size"]
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (sizeParam.length) {
        NSCharacterSet *digitSet =
            NSCharacterSet.decimalDigitCharacterSet;
        long long sizeValue = sizeParam.longLongValue;
        BOOL sizeOK = [sizeParam rangeOfCharacterFromSet:
                           digitSet.invertedSet].location == NSNotFound &&
            sizeValue > 0 && sizeValue <= 512LL * 1024 * 1024;
        if (!sizeOK) {
            [self showAlertWithTitle:NSLocalizedString(@"深链链接无效", nil)
                message:NSLocalizedString(@"stardock://import 的 size= 必须是正整数字节数。链接可能被改过，已拒绝导入。", nil)];
            return YES;
        }
        importVC.deepLinkSize = @(sizeValue);
    }
    NSString *urlParam = [params[@"url"]
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet];
    NSString *textParam = params[@"text"] ?: params[@"html"];
    if (urlParam.length) {
        NSURL *remote = urlParam.length <= 4096
            ? [NSURL URLWithString:urlParam] : nil;
        BOOL okScheme = [remote.scheme.lowercaseString
                             isEqualToString:@"http"] ||
                        [remote.scheme.lowercaseString
                             isEqualToString:@"https"];
        if (!remote || !okScheme || !remote.host.length) {
            [self showAlertWithTitle:NSLocalizedString(@"深链链接无效", nil)
                message:NSLocalizedString(@"stardock://import?url= 后面要跟 http/https 开头的 .zip、.stardock 或 .html 下载链接（记得对链接做 URL 编码）。", nil)];
            return YES;
        }
        if ([HSDevPushManager isLANHost:remote.host]) {
            if (importVC.deepLinkSHA256 || importVC.deepLinkSize) {
                // DevPush has its own manifest hash; a catalog pin on a
                // LAN link would be silently ignored there, so refuse
                // instead of pretending it was enforced.
                [self showAlertWithTitle:NSLocalizedString(@"深链链接无效", nil)
                    message:NSLocalizedString(@"带 sha256= 的深链只接受公网 https 下载链接，不接受局域网链接。已拒绝导入。", nil)];
                return YES;
            }
            // Desktop QR one-time link (also the cold-start scan
            // path): confirm source, 200MB streaming cap, import.
            [self handleDevPushImportURL:url];
            return YES;
        }
        importVC.deepLinkRemoteURL = remote;
    } else if (textParam.length) {
        NSString *trimmed = [textParam
            stringByTrimmingCharactersInSet:
                NSCharacterSet.whitespaceAndNewlineCharacterSet];
        if (([trimmed hasPrefix:@"http://"] ||
             [trimmed hasPrefix:@"https://"]) &&
            ![trimmed containsString:@" "] &&
            ![trimmed containsString:@"\n"]) {
            NSURL *remote = [NSURL URLWithString:trimmed];
            if (!remote.host.length) {
                [self showAlertWithTitle:NSLocalizedString(@"深链链接无效", nil)
                    message:NSLocalizedString(@"text= 里的链接打不开，请检查后重试，或改用 url= 参数。", nil)];
                return YES;
            }
            importVC.deepLinkRemoteURL = remote;
        } else if (trimmed.length > 2000000) {
            [self showAlertWithTitle:NSLocalizedString(@"深链内容太长", nil)
                message:NSLocalizedString(@"text= 里的 HTML 超过 200 万字符，深链装不下。请把站点打成 .zip / .stardock 后用 url= 下载链接导入。", nil)];
            return YES;
        } else if (![trimmed containsString:@"<"]) {
            [self showAlertWithTitle:NSLocalizedString(@"深链内容看不懂", nil)
                message:NSLocalizedString(@"text= 里既不是 http/https 链接，也不像 HTML 代码。请检查深链，或在星坞里点导入手动粘贴。", nil)];
            return YES;
        } else if (importVC.deepLinkSHA256 || importVC.deepLinkSize) {
            [self showAlertWithTitle:NSLocalizedString(@"深链链接无效", nil)
                message:NSLocalizedString(@"带 sha256= 的深链必须用 url= 下载链接，不能用 text= 内嵌代码。已拒绝导入。", nil)];
            return YES;
        } else {
            importVC.deepLinkText = trimmed;
        }
    } else {
        [self showAlertWithTitle:NSLocalizedString(@"深链缺少内容", nil)
            message:NSLocalizedString(@"用法：stardock://import?url=下载链接，或 stardock://import?text=HTML代码（参数值要做 URL 编码）。", nil)];
        return YES;
    }
    [self flushPageDataWithReason:NSLocalizedString(@"导入", nil)
              blurActiveElement:NO completion:nil];
    [self presentSheet:importVC];
    return YES;
}
// stardock://open?profile=<id> -- the home-screen shortcut target.
// Goes straight to that profile's site (its own directory and
// website data store, so isolation is unchanged); an unknown id
// (deleted profile, or a shortcut made in another StarDock/clone)
// explains itself instead of silently landing somewhere else.
- (void)handleOpenProfileDeepLinkURL:(NSURL *)url {
    NSURLComponents *components =
        [NSURLComponents componentsWithURL:url resolvingAgainstBaseURL:NO];
    NSString *pid = nil;
    for (NSURLQueryItem *item in components.queryItems) {
        if ([item.name isEqualToString:@"profile"] && item.value.length) {
            pid = [item.value stringByTrimmingCharactersInSet:
                NSCharacterSet.whitespaceAndNewlineCharacterSet];
            break;
        }
    }
    if (!pid.length) {
        [self showAlertWithTitle:NSLocalizedString(@"直达链接无效", nil)
            message:NSLocalizedString(@"用法：stardock://open?profile=配置ID。配置ID不用手填，在配置列表长按某个配置，选「添加到主屏幕」即可复制现成的直达链接。", nil)];
        return;
    }
    // Exact id first; a case-insensitive pass forgives a shortcut
    // whose UUID was lower-cased while being typed/copied around.
    NSDictionary *profile = [self profileWithID:pid];
    if (!profile) {
        for (NSDictionary *p in self.profiles) {
            if ([p[@"id"] isKindOfClass:NSString.class] &&
                [p[@"id"] caseInsensitiveCompare:pid] == NSOrderedSame) {
                profile = p;
                break;
            }
        }
    }
    if (!profile) {
        [self showAlertWithTitle:NSLocalizedString(@"配置已删除", nil)
            message:NSLocalizedString(@"这个主屏幕快捷方式指向的配置已删除（或不在这个星坞里）。请在配置列表长按其他配置，选「添加到主屏幕」重新做一个图标。", nil)];
        return;
    }
    if (self.importInProgress) {
        [self showAlertWithTitle:NSLocalizedString(@"导入正在进行", nil)
            message:NSLocalizedString(@"等这次导入完成后再点主屏幕图标打开配置，以免切换打断导入。", nil)];
        return;
    }
    NSString *targetID = profile[@"id"];
    // A shortcut tap is an explicit "open this site": it overrides
    // the cold-start land-on-Home rule, or a cold launch would stop
    // at the guide page instead of going straight to the HTML.
    _coldStartHomePending = NO;
    __weak typeof(self) weakSelf = self;
    void (^open)(void) = ^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        if ([targetID isEqualToString:self2.currentProfileID]) {
            // Already current: from Home/guide go straight into the
            // site (restoring the last page); already on the site,
            // leave the page exactly as it is (no reload).
            if (self2.guideShowing) {
                if ([self2 profileHasSite:targetID])
                    [self2 resumeCurrentSite];
                else
                    [self2 loadCurrentProfilePage];
            }
        } else {
            // Flushes the outgoing profile, then rebuilds the
            // WebView on the target's own data store and loads it.
            [self2 switchToProfileID:targetID];
        }
    };
    if (self.presentedViewController) {
        // Whatever sheet/popup/alert is up would cover the site the
        // shortcut asked for; dismiss the stack first, then open.
        [self dismissViewControllerAnimated:YES completion:^{
            open();
            [weakSelf sheetDidDismiss];
        }];
    } else {
        open();
    }
}
- (NSString *)homeScreenShortcutURLStringForProfileID:(NSString *)pid {
    // Main app: stardock://open?profile=<id>. Clone builds register
    // stardock<N>:// (build.sh rewrites CFBundleURLTypes) and their
    // profiles live in the clone, so copy that build's own scheme.
    NSString *scheme = @"stardock";
    NSArray *urlTypes =
        NSBundle.mainBundle.infoDictionary[@"CFBundleURLTypes"];
    if ([urlTypes isKindOfClass:NSArray.class]) {
        for (NSDictionary *type in urlTypes) {
            if (![type isKindOfClass:NSDictionary.class]) continue;
            NSArray *schemes = type[@"CFBundleURLSchemes"];
            if ([schemes isKindOfClass:NSArray.class] &&
                [schemes.firstObject isKindOfClass:NSString.class] &&
                [schemes.firstObject hasPrefix:@"stardock"]) {
                scheme = schemes.firstObject;
                break;
            }
        }
    }
    NSCharacterSet *keep = [NSCharacterSet characterSetWithCharactersInString:
        @"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"];
    NSString *encoded = [pid stringByAddingPercentEncodingWithAllowedCharacters:
        keep] ?: @"";
    return [NSString stringWithFormat:@"%@://open?profile=%@",
            scheme, encoded];
}
// 「添加到主屏幕」guide: iOS gives apps no API to pin a home-screen
// icon, so walk the user through a Shortcuts "Open URLs" shortcut
// holding this profile's direct link instead.
- (void)presentHomeScreenShortcutGuideForProfile:(NSDictionary *)profile
                              fromViewController:(UIViewController *)presenter {
    NSString *pid = profile[@"id"];
    if (![pid isKindOfClass:NSString.class] || !pid.length) return;
    NSString *link = [self homeScreenShortcutURLStringForProfileID:pid];
    NSString *name = [profile[@"name"] isKindOfClass:NSString.class] &&
            [profile[@"name"] length]
        ? profile[@"name"] : NSLocalizedString(@"配置", nil);
    __weak typeof(self) weakSelf = self;
    __weak UIViewController *weakPresenter = presenter;
    // Follow-up alerts present from the profile list (still on
    // screen under the guide alert); a shell toast would hide
    // underneath that sheet.
    UIViewController *(^host)(void) = ^{
        UIViewController *p = weakPresenter;
        if (p && p.view.window) return p;
        return [weakSelf topmostViewController];
    };
    void (^openShortcuts)(void) = ^{
        // Copy first so the link is ready to paste either way.
        UIPasteboard.generalPasteboard.string = link;
        [UIApplication.sharedApplication
            openURL:[NSURL URLWithString:@"shortcuts://"] options:@{}
            completionHandler:^(BOOL success) {
            if (success) return;
            dispatch_async(dispatch_get_main_queue(), ^{
                UIAlertController *alert = [UIAlertController
                    alertControllerWithTitle:NSLocalizedString(@"打不开「快捷指令」App", nil)
                    message:NSLocalizedString(@"请手动打开主屏幕上的「快捷指令」App。直达链接已复制，粘贴到「打开 URL」操作里即可。", nil)
                    preferredStyle:UIAlertControllerStyleAlert];
                [alert addAction:[UIAlertAction
                    actionWithTitle:NSLocalizedString(@"好", nil)
                    style:UIAlertActionStyleDefault handler:nil]];
                // Let the guide alert finish dismissing first.
                dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                    (int64_t)(0.35 * NSEC_PER_SEC)),
                    dispatch_get_main_queue(), ^{
                    [host() presentViewController:alert animated:YES
                                       completion:nil];
                });
            });
        }];
    };
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"添加到主屏幕", nil)
        message:[NSString stringWithFormat:
            NSLocalizedString(@"iOS 不允许 App 直接往主屏幕放图标，要借「快捷指令」做一个直达图标：点开直接进「%@」，站点和数据仍单独存储。\n\n1. 点「复制直达链接」\n2. 打开「快捷指令」App，点右上角 + 新建快捷指令\n3. 添加「打开 URL」操作，把链接粘贴进去\n4. 点顶部名称旁的下拉箭头，选「添加到主屏幕」，命名并选图标\n\n点「打开快捷指令 App」会先自动复制链接。\n直达链接：%@", nil), name, link]
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"复制直达链接", nil)
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) {
        UIPasteboard.generalPasteboard.string = link;
        UIAlertController *copied = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"直达链接已复制", nil)
            message:[NSString stringWithFormat:
                NSLocalizedString(@"去「快捷指令」新建快捷指令，添加「打开 URL」并粘贴链接，再添加到主屏幕，命名并选图标。\n\n%@", nil), link]
            preferredStyle:UIAlertControllerStyleAlert];
        [copied addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"打开快捷指令 App", nil)
            style:UIAlertActionStyleDefault
            handler:^(UIAlertAction *a) { openShortcuts(); }]];
        [copied addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"好", nil)
            style:UIAlertActionStyleCancel handler:nil]];
        // Let the guide alert finish dismissing first.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
            (int64_t)(0.35 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{
            [host() presentViewController:copied animated:YES
                               completion:nil];
        });
    }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"打开快捷指令 App", nil)
        style:UIAlertActionStyleDefault
        handler:^(UIAlertAction *action) { openShortcuts(); }]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
        style:UIAlertActionStyleCancel handler:nil]];
    [host() presentViewController:alert animated:YES completion:nil];
}
- (void)handleJoinDeepLinkURL:(NSURL *)url {
    NSDictionary *params =
        [HSLANManager joinParametersFromURLString:url.absoluteString];
    if (!params) {
        [self showAlertWithTitle:NSLocalizedString(@"联机深链无效", nil)
            message:NSLocalizedString(@"stardock://join 需要 host、port 和 code 三个参数（房主联机页的二维码/加入链接里都有）。也可以打开局域网联机，扫码或手动输入。", nil)];
        return;
    }
    if (![self checkPackagePermissionWithAlert:@"lan"]) return;
    HSLANManager *manager = HSLANManager.sharedManager;
    if (![manager.state isEqualToString:@"idle"]) {
        [self showAlertWithTitle:NSLocalizedString(@"已经在联机中", nil)
            message:NSLocalizedString(@"先在局域网联机页断开当前房间，再点加入链接加入别的房间。", nil)];
        return;
    }
    NSString *room = HSSanitizedDisplayString(params[@"room"], 80);
    if (!room.length) room = HSSanitizedDisplayString(params[@"host"], 80);
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"加入「%@」？", nil), room]
        message:[NSString stringWithFormat:
            params[@"secret"]
                ? NSLocalizedString(@"地址 %@:%ld，配对码已自动填好，将以已验证加密加入。确认是房主发给你的链接再加入。", nil)
                : NSLocalizedString(@"地址 %@:%ld，配对码已自动填好，将以加密未验证加入（旧版链接）。确认是房主发给你的链接再加入。", nil),
            HSSanitizedDisplayString(params[@"host"], 80),
            (long)HSIntegerValue(params[@"port"], 0)]
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
                  style:UIAlertActionStyleCancel handler:nil]];
    __weak typeof(self) weakSelf = self;
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"加入", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *action) {
        [NSUserDefaults.standardUserDefaults
            setObject:@"qr" forKey:@"lan.connectMethod"];
        [HSLANManager.sharedManager joinHost:HSStringValue(params[@"host"], 80)
                                        port:HSIntegerValue(params[@"port"], 0)
                                        code:HSStringValue(params[@"code"], 64)
                                    roomName:HSSanitizedDisplayString(params[@"room"], 80)
                                      secret:params[@"secret"]];
        // Let the alert finish dismissing before presenting the
        // LAN sheet, or UIKit drops the presentation.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                     (int64_t)(0.35 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            [weakSelf presentLAN];
        });
    }]];
    [[self topmostViewController] presentViewController:alert
                                               animated:YES
                                             completion:nil];
}
- (void)sheetDidDismiss {
    if (_pendingTeachLight) {
        _pendingTeachLight = NO;
        [self flashTeachLight];
    }
    [self dockWakeBright];
}
@end

#pragma mark - Popup web view (window.open)

@implementation PopupWebViewController
- (instancetype)initWithConfiguration:(WKWebViewConfiguration *)configuration
                                shell:(ShellViewController *)shell {
    if ((self = [super init])) {
        _shell = shell;
        _webView = [[WKWebView alloc] initWithFrame:CGRectZero
                                      configuration:configuration];
        _webView.navigationDelegate = shell;
        _webView.UIDelegate = shell;
        _webView.allowsBackForwardNavigationGestures = YES;
    }
    return self;
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    self.title = NSLocalizedString(@"网页", nil);
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"关闭", nil) style:UIBarButtonItemStylePlain
               target:self action:@selector(closeTapped)];
    UIBarButtonItem *back = [[UIBarButtonItem alloc]
        initWithImage:HSSymbol(@"chevron.left", 16, nil)
                style:UIBarButtonItemStylePlain target:self action:@selector(backTapped)];
    UIBarButtonItem *forward = [[UIBarButtonItem alloc]
        initWithImage:HSSymbol(@"chevron.right", 16, nil)
                style:UIBarButtonItemStylePlain target:self action:@selector(forwardTapped)];
    UIBarButtonItem *reload = [[UIBarButtonItem alloc]
        initWithBarButtonSystemItem:UIBarButtonSystemItemRefresh
                             target:self action:@selector(reloadTapped)];
    UIBarButtonItem *share = [[UIBarButtonItem alloc]
        initWithBarButtonSystemItem:UIBarButtonSystemItemAction
                             target:self action:@selector(shareTapped)];
    self.navigationItem.rightBarButtonItems = @[share, reload, forward, back];
    [self.view addSubview:self.webView];
    [self.webView addObserver:self forKeyPath:@"title"
                      options:NSKeyValueObservingOptionNew context:&HSPopupKVOContext];
    [self.webView addObserver:self forKeyPath:@"URL"
                      options:NSKeyValueObservingOptionNew context:&HSPopupKVOContext];
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    CGRect rect = self.view.safeAreaLayoutGuide.layoutFrame;
    if (self.traitCollection.horizontalSizeClass == UIUserInterfaceSizeClassRegular &&
        rect.size.width > 1100) {
        rect.origin.x += (rect.size.width - 1100) / 2;
        rect.size.width = 1100;
    }
    self.webView.frame = rect;
}
- (void)dealloc {
    @try {
        [self.webView removeObserver:self forKeyPath:@"title"];
        [self.webView removeObserver:self forKeyPath:@"URL"];
    } @catch (NSException *e) {}
    if (_onClose) _onClose();
}
- (void)observeValueForKeyPath:(NSString *)keyPath ofObject:(id)object
                        change:(NSDictionary *)change context:(void *)context {
    if (context != &HSPopupKVOContext) {
        [super observeValueForKeyPath:keyPath ofObject:object
                               change:change context:context];
        return;
    }
    NSString *title = self.webView.title;
    NSString *host = self.webView.URL.host;
    self.title = title.length ? title : (host ?: NSLocalizedString(@"网页", nil));
}
- (void)closeTapped {
    // Flush the popup page (save hook + localStorage marker) before
    // dismissing; its data store is the profile's persistent store.
    NSString *js = @"(function(){try{window.dispatchEvent("
        @"new CustomEvent('htmlshell:save'));}catch(e){}"
        @"try{var ae=document.activeElement;if(ae&&ae.blur)ae.blur();}catch(e){}"
        @"try{var k='__htmlshell_flush__';localStorage.setItem(k,String(Date.now()));"
        @"localStorage.removeItem(k);}catch(e){}return 1;})()";
    __weak typeof(self) weakSelf = self;
    __block BOOL dismissed = NO;
    void (^dismiss)(void) = ^{
        if (dismissed) return;
        dismissed = YES;
        [weakSelf dismissViewControllerAnimated:YES completion:^{
            [weakSelf.shell sheetDidDismiss];
        }];
    };
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(1.5 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), dismiss);
    [self.webView evaluateJavaScript:js
                   completionHandler:^(id result, NSError *error) { dismiss(); }];
}
- (void)backTapped {
    if (self.webView.canGoBack) [self.webView goBack];
    else [self closeTapped]; // no history: Back exits the popup
}
- (void)forwardTapped {
    if (self.webView.canGoForward) {
        [self.webView goForward];
    } else {
        self.navigationItem.prompt = NSLocalizedString(@"没有可前进的页面", nil);
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(1.5 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            self.navigationItem.prompt = nil;
        });
    }
}
- (void)reloadTapped { [self.webView reload]; }
- (void)shareTapped {
    NSURL *url = self.webView.URL;
    if (!url) return;
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:@[url] applicationActivities:nil];
    share.popoverPresentationController.barButtonItem =
        self.navigationItem.rightBarButtonItems.firstObject;
    [self presentViewController:share animated:YES completion:nil];
}
@end

#pragma mark - Shared sheet UI helpers

static UIView *HSCardView(void) {
    // Liquid Glass card: semantic material + highlight rim, installed
    // as a non-interactive background below whatever content is added.
    UIView *card = [[UIView alloc] init];
    HSInstallGlassBackground(card, 24, UIBlurEffectStyleSystemMaterial); // v3.3 card radius
    return card;
}
// v3.3 press feedback for configuration buttons: 0.96 squash with
// spring release, driven by the configuration update handler so it
// tracks highlighted state exactly (no target/action rewiring).
static void HSInstallPressFeedback(UIButton *b) {
    b.configurationUpdateHandler = ^(UIButton *button) {
        if (UIAccessibilityIsReduceMotionEnabled()) return;
        BOOL down = (button.state & UIControlStateHighlighted) != 0;
        if (down) {
            [UIView animateWithDuration:0.12 animations:^{
                button.transform = CGAffineTransformMakeScale(0.96, 0.96);
            }];
        } else {
            [UIView animateWithDuration:0.36 delay:0
                 usingSpringWithDamping:0.82 initialSpringVelocity:0.6
                                options:UIViewAnimationOptionBeginFromCurrentState
                             animations:^{
                button.transform = CGAffineTransformIdentity;
            } completion:nil];
        }
    };
}
static UIButton *HSPrimaryButton(NSString *title, NSString *symbol) {
    UIButton *b = [UIButton buttonWithType:UIButtonTypeSystem];
    UIButtonConfiguration *cfg = [UIButtonConfiguration filledButtonConfiguration];
    cfg.title = title;
    cfg.baseBackgroundColor = HSCream();
    cfg.baseForegroundColor = HSCreamInk();
    cfg.background.cornerRadius = 18; // v3.3 key radius
    cfg.background.strokeColor = [UIColor colorWithWhite:1 alpha:0.75];
    cfg.background.strokeWidth = 0.8;
    if (symbol) {
        cfg.image = HSSymbol(symbol, 17, HSCreamInk());
        cfg.imagePadding = 8;
    }
    b.configuration = cfg;
    b.titleLabel.font = [UIFont systemFontOfSize:16 weight:UIFontWeightBold];
    b.layer.shadowColor = HSCreamDeep().CGColor;
    b.layer.shadowOpacity = 0.35;
    b.layer.shadowRadius = 14;
    b.layer.shadowOffset = CGSizeMake(0, 6);
    HSInstallPressFeedback(b);
    return b;
}
static UIButton *HSGhostButton(NSString *title, NSString *symbol) {
    UIButton *b = [UIButton buttonWithType:UIButtonTypeSystem];
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.title = title;
    cfg.baseForegroundColor = HSTextPrimary();
    cfg.background.backgroundColor = HSCardStrong();
    cfg.background.cornerRadius = 18; // v3.3 key radius
    cfg.background.strokeColor = HSGlassBorder();
    cfg.background.strokeWidth = 0.8;
    if (symbol) {
        cfg.image = HSSymbol(symbol, 15, HSAccentText());
        cfg.imagePadding = 7;
    }
    b.configuration = cfg;
    b.titleLabel.font = [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold];
    HSInstallPressFeedback(b);
    return b;
}
static UISegmentedControl *HSSegmented(NSArray<NSString *> *titles) {
    UISegmentedControl *seg = [[UISegmentedControl alloc] initWithItems:titles];
    seg.backgroundColor = HSCard();
    seg.selectedSegmentTintColor = HSCream();
    [seg setTitleTextAttributes:@{NSForegroundColorAttributeName: HSTextSecondary(),
                                  NSFontAttributeName: [UIFont systemFontOfSize:14
                                                                        weight:UIFontWeightMedium]}
                       forState:UIControlStateNormal];
    [seg setTitleTextAttributes:@{NSForegroundColorAttributeName: HSCreamInk(),
                                  NSFontAttributeName: [UIFont systemFontOfSize:14
                                                                        weight:UIFontWeightSemibold]}
                       forState:UIControlStateSelected];
    return seg;
}
static UISwitch *HSSwitch(BOOL on) {
    UISwitch *sw = [[UISwitch alloc] init];
    sw.on = on;
    sw.onTintColor = HSMintDeep();
    return sw;
}
// Labeled row: title left, control right. Height 52.
static UIView *HSRow(NSString *title, NSString *subtitle, UIView *control) {
    UIView *row = [[UIView alloc] init];
    UILabel *label = HSLabel(title, 15, UIFontWeightMedium, HSTextPrimary());
    label.frame = CGRectMake(16, subtitle ? 8 : 15, 220, 22);
    label.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [row addSubview:label];
    if (subtitle) {
        UILabel *sub = HSLabel(subtitle, 13, UIFontWeightRegular, HSTextSecondary());
        sub.numberOfLines = 2;
        sub.frame = CGRectMake(16, 28, 260, 22);
        sub.autoresizingMask = UIViewAutoresizingFlexibleWidth;
        [row addSubview:sub];
    }
    if (control) {
        // VoiceOver: switches/sliders/segmented get the row's name.
        if (!control.accessibilityLabel.length)
            control.accessibilityLabel = subtitle
                ? [NSString stringWithFormat:@"%@，%@", title, subtitle]
                : title;
        CGSize size = control.bounds.size;
        if (CGSizeEqualToSize(size, CGSizeZero)) {
            size = [control sizeThatFits:CGSizeMake(200, 44)];
        }
        control.frame = CGRectMake(0, (52 - size.height) / 2, size.width, size.height);
        control.autoresizingMask = UIViewAutoresizingFlexibleLeftMargin;
        [row addSubview:control];
        row.tag = 777;
    }
    return row;
}
static void HSLayoutRowControl(UIView *row, CGFloat width) {
    for (UIView *sub in row.subviews) {
        if ([sub isKindOfClass:UILabel.class]) continue;
        CGRect f = sub.frame;
        f.origin.x = width - f.size.width - 16;
        sub.frame = f;
    }
    for (UIView *sub in row.subviews) {
        if ([sub isKindOfClass:UILabel.class]) {
            CGRect f = sub.frame;
            f.size.width = width - 32 - 120;
            sub.frame = f;
        }
    }
}
static UILabel *HSSectionTitle(NSString *title) {
    UILabel *l = HSLabel(title, 13, UIFontWeightSemibold, HSTextSecondary());
    return l;
}

#pragma mark - Profile list

@interface ProfileCell : UITableViewCell
@property (nonatomic, strong) UIView *card;
@property (nonatomic, strong) UIView *avatar;
@property (nonatomic, strong) UILabel *avatarLabel;
@property (nonatomic, strong) UILabel *nameLabel;
@property (nonatomic, strong) UILabel *detailLabel;
@property (nonatomic, strong) UILabel *currentPill;
@property (nonatomic, strong) UIImageView *chevron;
@property (nonatomic, strong) UIImageView *pkgIconView; // v3.7
@property (nonatomic, strong) UILabel *lanPill; // v3.7
@property (nonatomic, assign) BOOL lanBadgeVisible;
@end
@implementation ProfileCell
- (instancetype)initWithStyle:(UITableViewCellStyle)style
              reuseIdentifier:(NSString *)reuseIdentifier {
    if ((self = [super initWithStyle:style reuseIdentifier:reuseIdentifier])) {
        self.backgroundColor = UIColor.clearColor;
        self.selectionStyle = UITableViewCellSelectionStyleNone;
        _card = [[UIView alloc] init];
        HSInstallGlassBackground(_card, 24, UIBlurEffectStyleSystemThinMaterial); // v3.3
        [self.contentView addSubview:_card];
        _avatar = [[UIView alloc] init];
        _avatar.layer.cornerRadius = 14;
        _avatar.layer.cornerCurve = kCACornerCurveContinuous;
        [_card addSubview:_avatar];
        _avatarLabel = HSLabel(@"", 18, UIFontWeightBold, UIColor.whiteColor);
        _avatarLabel.textAlignment = NSTextAlignmentCenter;
        [_avatar addSubview:_avatarLabel];
        _avatar.clipsToBounds = YES;
        _pkgIconView = [[UIImageView alloc] init];
        _pkgIconView.contentMode = UIViewContentModeScaleAspectFill;
        _pkgIconView.hidden = YES;
        _pkgIconView.isAccessibilityElement = NO;
        [_avatar addSubview:_pkgIconView];
        _nameLabel = HSLabel(@"", 17, UIFontWeightSemibold, HSTextPrimary());
        _nameLabel.numberOfLines = 1;
        [_card addSubview:_nameLabel];
        _detailLabel = HSLabel(@"", 13, UIFontWeightRegular, HSTextSecondary());
        _detailLabel.numberOfLines = 1;
        [_card addSubview:_detailLabel];
        // v3.3: current profile wears the cream primary accent.
        _currentPill = HSLabel(NSLocalizedString(@"当前", nil), 12, UIFontWeightBold, HSCreamInk());
        _currentPill.textAlignment = NSTextAlignmentCenter;
        _currentPill.backgroundColor = HSCream();
        _currentPill.layer.cornerRadius = 11;
        _currentPill.layer.cornerCurve = kCACornerCurveContinuous;
        _currentPill.layer.borderWidth = 0.8;
        _currentPill.layer.borderColor = [UIColor colorWithWhite:1 alpha:0.8].CGColor;
        _currentPill.layer.masksToBounds = YES;
        [_card addSubview:_currentPill];
        _chevron = [[UIImageView alloc] initWithImage:
            HSSymbol(@"chevron.right", 14, HSTextTertiary())];
        _chevron.contentMode = UIViewContentModeCenter;
        [_card addSubview:_chevron];
        _lanPill = HSLabel(NSLocalizedString(@"联机", nil), 12,
                           UIFontWeightBold, HSCreamInk());
        _lanPill.textAlignment = NSTextAlignmentCenter;
        _lanPill.backgroundColor = HSMint();
        _lanPill.layer.cornerRadius = 11;
        _lanPill.layer.cornerCurve = kCACornerCurveContinuous;
        _lanPill.layer.masksToBounds = YES;
        _lanPill.hidden = YES;
        [_card addSubview:_lanPill];
    }
    return self;
}
- (void)layoutSubviews {
    [super layoutSubviews];
    CGFloat w = self.contentView.bounds.size.width;
    CGFloat cardW = MIN(w - 40, 560);
    CGFloat x = (w - cardW) / 2;
    self.card.frame = CGRectMake(x, 5, cardW, 72);
    self.avatar.frame = CGRectMake(14, 14, 44, 44);
    self.avatarLabel.frame = self.avatar.bounds;
    self.pkgIconView.frame = self.avatar.bounds;
    CGFloat textX = 70;
    CGFloat textW = cardW - textX - 76 - (self.lanBadgeVisible ? 50 : 0);
    self.lanPill.frame = CGRectMake(cardW - 116, 25, 44, 22);
    self.nameLabel.frame = CGRectMake(textX, 14, textW, 22);
    self.detailLabel.frame = CGRectMake(textX, 40, textW, 18);
    self.currentPill.frame = CGRectMake(cardW - 62, 25, 48, 22);
    self.chevron.frame = CGRectMake(cardW - 36, 22, 24, 28);
}
@end

@interface ProfileListViewController () <
    UITableViewDataSource, UITableViewDelegate, UISearchBarDelegate>
@property (nonatomic, strong) UITableView *tableView;
@property (nonatomic, strong) NSMutableDictionary<NSString *, NSDictionary *> *stats;
@property (nonatomic, copy) NSString *searchText;
@end
@implementation ProfileListViewController
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    HSInstallGradientBackground(self.view); // v3.3 design gradient
    HSApplyMaxContentSize(self.view);
    self.title = NSLocalizedString(@"多开配置", nil);
    self.navigationController.navigationBar.prefersLargeTitles = YES;
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"关闭", nil) style:UIBarButtonItemStylePlain
               target:self action:@selector(closeTapped)];
    UIButton *plus = [UIButton buttonWithType:UIButtonTypeSystem];
    [plus setImage:HSSymbol(@"plus", 16, HSCream()) forState:UIControlStateNormal];
    plus.backgroundColor = HSCardStrong();
    plus.layer.cornerRadius = 24;
    plus.layer.cornerCurve = kCACornerCurveContinuous;
    plus.layer.borderWidth = 0.8;
    plus.layer.borderColor = HSGlassBorder().CGColor;
    plus.frame = CGRectMake(0, 0, 48, 48); // >=48pt hit area
    [plus addTarget:self action:@selector(addTapped)
        forControlEvents:UIControlEventTouchUpInside];
    self.navigationItem.rightBarButtonItem =
        [[UIBarButtonItem alloc] initWithCustomView:plus];
    UILabel *subtitle = HSLabel(NSLocalizedString(@"点选切换 · 每个配置单独存储，互不影响", nil),
                                13, UIFontWeightRegular, HSTextSecondary());
    subtitle.tag = 501;
    subtitle.frame = CGRectMake(20, 4, self.view.bounds.size.width - 40, 20);
    subtitle.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [self.view addSubview:subtitle];
    CGFloat top = 32;
    if (self.shell.profiles.count > 8) {
        UISearchBar *search = [[UISearchBar alloc] init];
        search.tag = 502;
        search.placeholder = NSLocalizedString(@"搜索配置", nil);
        search.delegate = self;
        search.searchBarStyle = UISearchBarStyleMinimal;
        search.tintColor = HSMint();
        search.frame = CGRectMake(12, top, self.view.bounds.size.width - 24, 44);
        search.autoresizingMask = UIViewAutoresizingFlexibleWidth;
        [self.view addSubview:search];
        top += 48;
    }
    self.tableView = [[UITableView alloc] initWithFrame:CGRectZero
                                                  style:UITableViewStylePlain];
    self.tableView.backgroundColor = UIColor.clearColor;
    self.tableView.separatorStyle = UITableViewCellSeparatorStyleNone;
    self.tableView.dataSource = self;
    self.tableView.delegate = self;
    self.tableView.rowHeight = 82;
    self.tableView.frame = CGRectMake(0, top, self.view.bounds.size.width,
                                      self.view.bounds.size.height - top - 40);
    self.tableView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                      UIViewAutoresizingFlexibleHeight;
    [self.view addSubview:self.tableView];
    UILabel *footer = HSLabel(
        NSLocalizedString(@"iOS 17+ 每配置独立网站数据存储；更低版本按独立 origin 隔离。", nil),
        11, UIFontWeightRegular, HSTextSecondary());
    footer.tag = 503;
    footer.textAlignment = NSTextAlignmentCenter;
    footer.frame = CGRectMake(20, self.view.bounds.size.height - 36,
                              self.view.bounds.size.width - 40, 28);
    footer.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                              UIViewAutoresizingFlexibleTopMargin;
    [self.view addSubview:footer];
    // v3.3 empty state: origami star + copy (search with no match).
    UIView *empty = [[UIView alloc] init];
    empty.tag = 504;
    empty.hidden = YES;
    UIImageView *emptyStar = [[UIImageView alloc] initWithImage:HSStarImage()];
    emptyStar.contentMode = UIViewContentModeScaleAspectFit;
    emptyStar.frame = CGRectMake(0, 0, 72, 72);
    emptyStar.center = CGPointMake(140, 40);
    emptyStar.isAccessibilityElement = NO;
    [empty addSubview:emptyStar];
    HSStartStarBreathing(emptyStar);
    UILabel *emptyTitle = HSLabel(NSLocalizedString(@"没有匹配的配置", nil),
                                  20, UIFontWeightSemibold, HSTextPrimary());
    emptyTitle.textAlignment = NSTextAlignmentCenter;
    emptyTitle.frame = CGRectMake(0, 88, 280, 26);
    [empty addSubview:emptyTitle];
    UILabel *emptySub = HSLabel(NSLocalizedString(@"换个关键词试试，或点右上角新建配置。", nil),
                                13, UIFontWeightRegular, HSTextSecondary());
    emptySub.textAlignment = NSTextAlignmentCenter;
    emptySub.frame = CGRectMake(0, 118, 280, 20);
    [empty addSubview:emptySub];
    UIButton *clearSearch = HSGhostButton(
        NSLocalizedString(@"清除搜索", nil), nil);
    clearSearch.frame = CGRectMake(60, 148, 160, 44);
    [clearSearch addTarget:self action:@selector(clearSearchTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [empty addSubview:clearSearch];
    [self.view addSubview:empty];
    self.stats = [NSMutableDictionary dictionary];
    [self refreshStats];
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    HSAnimateEntrance(self.view);
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    // Keep content within safe area under the nav bar.
    CGFloat top = self.view.safeAreaInsets.top + 6;
    UIView *subtitle = [self.view viewWithTag:501];
    subtitle.frame = CGRectMake(20, top, self.view.bounds.size.width - 40, 20);
    top += 26;
    UIView *search = [self.view viewWithTag:502];
    if (search) {
        search.frame = CGRectMake(12, top, self.view.bounds.size.width - 24, 44);
        top += 48;
    }
    self.tableView.frame = CGRectMake(0, top, self.view.bounds.size.width,
        self.view.bounds.size.height - top - 40);
    UIView *footer = [self.view viewWithTag:503];
    footer.frame = CGRectMake(20, self.view.bounds.size.height -
        self.view.safeAreaInsets.bottom - 32,
        self.view.bounds.size.width - 40, 28);
    UIView *empty = [self.view viewWithTag:504];
    CGFloat emptyW = MIN(280.0, self.view.bounds.size.width - 40);
    empty.frame = CGRectMake((self.view.bounds.size.width - emptyW) / 2,
                             top + 72, emptyW, 200);
    BOOL showEmpty = [self visibleProfiles].count == 0;
    if (showEmpty && empty.hidden)
        UIAccessibilityPostNotification(
            UIAccessibilityAnnouncementNotification,
            NSLocalizedString(@"没有匹配的配置", nil));
    empty.hidden = !showEmpty;
}
- (void)refreshStats {
    NSArray *profiles = [self.shell.profiles copy];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        NSMutableDictionary *stats = [NSMutableDictionary dictionary];
        for (NSDictionary *p in profiles) {
            if (![p[@"id"] isKindOfClass:NSString.class]) continue;
            stats[p[@"id"]] = [self.shell directoryStatsForProfileID:p[@"id"]];
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            self.stats = stats;
            [self.tableView reloadData];
        });
    });
}
- (NSArray<NSDictionary *> *)visibleProfiles {
    if (self.searchText.length == 0) return self.shell.profiles;
    NSMutableArray *out = [NSMutableArray array];
    for (NSDictionary *p in self.shell.profiles) {
        if ([p[@"name"] localizedCaseInsensitiveContainsString:self.searchText] ||
            [p[@"siteTitle"] localizedCaseInsensitiveContainsString:self.searchText]) {
            [out addObject:p];
        }
    }
    return out;
}
- (void)clearSearchTapped {
    UISearchBar *search = [self.view viewWithTag:502];
    search.text = @"";
    self.searchText = @"";
    [self.tableView reloadData];
    [self.view setNeedsLayout];
}
- (void)searchBar:(UISearchBar *)searchBar textDidChange:(NSString *)searchText {
    self.searchText = searchText;
    [self.tableView reloadData];
    [self.view setNeedsLayout]; // refresh empty-state visibility
}
- (void)closeTapped {
    [self dismissViewControllerAnimated:YES completion:^{
        [self.shell sheetDidDismiss];
    }];
}
- (void)addTapped {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"新建配置", nil)
                         message:NSLocalizedString(@"每个配置单独存储：独立目录、独立 localStorage/cookie/缓存。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    NSString *suggested = [NSString stringWithFormat:NSLocalizedString(@"配置%lu", nil),
                           (unsigned long)self.shell.profiles.count + 1];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.text = suggested;
        tf.clearButtonMode = UITextFieldViewModeWhileEditing;
    }];
    __weak UIAlertController *weakAlert = alert;
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"创建并切换", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        NSString *name = [weakAlert.textFields.firstObject.text
            stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceCharacterSet];
        NSMutableDictionary *p = [self.shell createProfileWithName:
                                  name.length ? name : suggested];
        if (!p) {
            [self.shell showAlertWithTitle:NSLocalizedString(@"新建配置失败", nil)
                                   message:NSLocalizedString(@"配置目录创建失败，请检查剩余空间后重试。原有配置与数据未受影响。", nil)];
            [self.tableView reloadData];
            return;
        }
        [self dismissViewControllerAnimated:YES completion:^{
            [self.shell switchToProfileID:p[@"id"]];
            [self.shell sheetDidDismiss];
        }];
    }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (NSDictionary *)profileAtIndexPath:(NSIndexPath *)indexPath {
    NSArray<NSDictionary *> *visible = [self visibleProfiles];
    if (indexPath.row < 0 || indexPath.row >= (NSInteger)visible.count) {
        HSLog(NSLocalizedString(@"配置列表行索引越界 row=%ld count=%lu，已忽略", nil),
              (long)indexPath.row, (unsigned long)visible.count);
        return nil;
    }
    return visible[indexPath.row];
}
- (NSInteger)tableView:(UITableView *)tableView
    numberOfRowsInSection:(NSInteger)section {
    return (NSInteger)[self visibleProfiles].count;
}
- (UITableViewCell *)tableView:(UITableView *)tableView
         cellForRowAtIndexPath:(NSIndexPath *)indexPath {
    static NSString *reuse = @"profile";
    ProfileCell *cell = [tableView dequeueReusableCellWithIdentifier:reuse];
    if (!cell) {
        cell = [[ProfileCell alloc] initWithStyle:UITableViewCellStyleDefault
                                  reuseIdentifier:reuse];
    }
    NSDictionary *p = [self profileAtIndexPath:indexPath];
    if (!p) return cell;
    BOOL isCurrent = [p[@"id"] isEqualToString:self.shell.currentProfileID];
    static NSArray<UIColor *> *palette;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        palette = @[HSColor(@"FFE9A8"), HSColor(@"7FE7C4"), HSColor(@"FFB7D5"),
                    HSColor(@"A0D8FF"), HSColor(@"FFCDA5"), HSColor(@"B8C6FF")];
    });
    NSInteger index = (NSInteger)[self.shell.profiles indexOfObject:(NSMutableDictionary *)p];
    if (index == NSNotFound || index < 0) index = indexPath.row;
    cell.avatar.backgroundColor = palette[index % (NSInteger)palette.count];
    NSString *name = p[@"name"] ?: NSLocalizedString(@"配置", nil);
    cell.avatarLabel.text = name.length ? [name substringToIndex:1] : NSLocalizedString(@"配", nil);
    cell.avatarLabel.textColor = HSCreamInk();
    UIImage *pkgIcon = HSProfilePackageIcon(
        p, [self.shell profileDirectoryForID:p[@"id"]]);
    cell.pkgIconView.image = pkgIcon;
    cell.pkgIconView.hidden = !pkgIcon;
    cell.avatarLabel.hidden = pkgIcon != nil;
    if (pkgIcon) cell.avatar.backgroundColor = UIColor.clearColor;
    cell.lanBadgeVisible = HSProfileLANSupported(p);
    cell.lanPill.hidden = !cell.lanBadgeVisible;
    [cell setNeedsLayout];
    cell.nameLabel.text = name;
    NSDictionary *stats = self.stats[p[@"id"]];
    BOOL hasSite = stats ? [stats[@"hasSite"] boolValue]
                         : [self.shell profileHasSite:p[@"id"]];
    if (hasSite) {
        NSMutableString *detail = [NSMutableString string];
        if ([p[@"pkgVersion"] length])
            [detail appendFormat:NSLocalizedString(@"包版本 %@ · ", nil),
             p[@"pkgVersion"]];
        if ([p[@"siteTitle"] length]) [detail appendFormat:@"%@ · ", p[@"siteTitle"]];
        else [detail appendString:NSLocalizedString(@"已导入站点 · ", nil)];
        if (stats) {
            [detail appendFormat:NSLocalizedString(@"%@ · %lld 个文件", nil),
             HSByteString([stats[@"bytes"] unsignedLongLongValue]),
             [stats[@"count"] longLongValue]];
        }
        NSTimeInterval importedAt = [p[@"importedAt"] doubleValue];
        if (importedAt > 0) {
            [detail appendFormat:NSLocalizedString(@" · %@导入", nil), HSRelativeTime(importedAt)];
        }
        cell.detailLabel.text = detail;
    } else {
        cell.detailLabel.text = NSLocalizedString(@"空配置 · 切换后点导入", nil);
    }
    cell.currentPill.hidden = !isCurrent;
    cell.chevron.hidden = isCurrent;
    // Cream halo marks the current profile (glass rim stays beneath).
    cell.card.layer.borderColor = isCurrent ? HSCream().CGColor
                                            : UIColor.clearColor.CGColor;
    cell.card.layer.borderWidth = isCurrent ? 1.5 : 0;
    cell.card.backgroundColor = UIColor.clearColor;
    cell.accessibilityLabel = [NSString stringWithFormat:@"%@%@%@，%@",
        name, isCurrent ? NSLocalizedString(@"，当前配置", nil) : @"",
        cell.lanBadgeVisible
            ? NSLocalizedString(@"，支持局域网联机", nil) : @"",
        cell.detailLabel.text];
    return cell;
}
- (void)tableView:(UITableView *)tableView
    didSelectRowAtIndexPath:(NSIndexPath *)indexPath {
    NSDictionary *p = [self profileAtIndexPath:indexPath];
    if (!p) return;
    HSFeedbackSelection();
    [self dismissViewControllerAnimated:YES completion:^{
        [self.shell switchToProfileID:p[@"id"]];
        [self.shell sheetDidDismiss];
    }];
}
- (UISwipeActionsConfiguration *)tableView:(UITableView *)tableView
    trailingSwipeActionsConfigurationForRowAtIndexPath:(NSIndexPath *)indexPath {
    NSDictionary *p = [self profileAtIndexPath:indexPath];
    if (!p) return nil;
    UIContextualAction *rename = [UIContextualAction
        contextualActionWithStyle:UIContextualActionStyleNormal title:NSLocalizedString(@"重命名", nil)
        handler:^(UIContextualAction *action, UIView *sourceView,
                  void (^completion)(BOOL)) {
            [self renameProfile:p];
            completion(YES);
        }];
    rename.backgroundColor = HSMintDeep();
    NSMutableArray *actions = [NSMutableArray arrayWithObject:rename];
    if (self.shell.profiles.count > 1) {
        UIContextualAction *del = [UIContextualAction
            contextualActionWithStyle:UIContextualActionStyleDestructive title:NSLocalizedString(@"删除", nil)
            handler:^(UIContextualAction *action, UIView *sourceView,
                      void (^completion)(BOOL)) {
                [self confirmDeleteProfile:p];
                completion(YES);
            }];
        del.backgroundColor = HSDanger();
        [actions addObject:del];
    }
    return [UISwipeActionsConfiguration configurationWithActions:actions];
}
- (UIContextMenuConfiguration *)tableView:(UITableView *)tableView
    contextMenuConfigurationForRowAtIndexPath:(NSIndexPath *)indexPath
                                        point:(CGPoint)point {
    NSDictionary *p = [self profileAtIndexPath:indexPath];
    if (!p) return nil;
    return [UIContextMenuConfiguration configurationWithIdentifier:nil
        previewProvider:nil
        actionProvider:^UIMenu *(NSArray<UIMenuElement *> *suggested) {
            NSMutableArray<UIMenuElement *> *actions = [NSMutableArray array];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"重命名", nil)
                image:HSSymbol(@"pencil", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) { [self renameProfile:p]; }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"权限", nil)
                image:HSSymbol(@"lock.shield", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell presentPermissionPanelForProfile:p
                                              fromViewController:self];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"复制配置", nil)
                image:HSSymbol(@"doc.on.doc", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell duplicateProfile:p completion:^(BOOL ok) {
                        [self refreshStats];
                        [self.tableView reloadData];
                    }];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"版本快照 / 回滚", nil)
                image:HSSymbol(@"clock.arrow.circlepath", 16, nil)
                identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell presentSnapshotsForProfile:p
                                        fromViewController:self];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"导出完整备份", nil)
                image:HSSymbol(@"square.and.arrow.up", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell exportProfile:p fromViewController:self];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"打包分享", nil)
                image:HSSymbol(@"shippingbox", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell packShareProfile:p fromViewController:self];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"分享卡", nil)
                image:HSSymbol(@"photo.on.rectangle.angled", 16, nil)
                identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell presentShareCardForProfile:p
                                        fromViewController:self];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"添加到主屏幕", nil)
                image:HSSymbol(@"house", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell presentHomeScreenShortcutGuideForProfile:p
                                              fromViewController:self];
                }]];
            if ([self.shell profileHasBackup:p[@"id"]]) {
                [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"恢复上一版站点", nil)
                    image:HSSymbol(@"arrow.uturn.backward", 16, nil) identifier:nil
                    handler:^(__kindof UIAction *a) {
                        [self.shell restoreBackupForProfile:p];
                        [self refreshStats];
                    }]];
            }
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"清缓存（保留登录）", nil)
                image:HSSymbol(@"trash", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self.shell clearCacheForProfile:p allData:NO completion:nil];
                }]];
            [actions addObject:[UIAction actionWithTitle:NSLocalizedString(@"清全部网站数据", nil)
                image:HSSymbol(@"exclamationmark.triangle", 16, nil) identifier:nil
                handler:^(__kindof UIAction *a) {
                    [self confirmClearAllData:p];
                }]];
            if (self.shell.profiles.count > 1) {
                UIAction *del = [UIAction actionWithTitle:NSLocalizedString(@"删除配置", nil)
                    image:HSSymbol(@"trash.fill", 16, nil) identifier:nil
                    handler:^(__kindof UIAction *a) { [self confirmDeleteProfile:p]; }];
                del.attributes = UIMenuElementAttributesDestructive;
                [actions addObject:del];
            }
            return [UIMenu menuWithTitle:p[@"name"] children:actions];
        }];
}
- (void)renameProfile:(NSDictionary *)profile {
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:NSLocalizedString(@"重命名配置", nil)
                                                                   message:nil
                                                            preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.text = profile[@"name"];
        tf.clearButtonMode = UITextFieldViewModeWhileEditing;
    }];
    __weak UIAlertController *weakAlert = alert;
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"保存", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        NSString *name = [weakAlert.textFields.firstObject.text
            stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceCharacterSet];
        if (name.length == 0) return;
        [self.shell renameProfile:profile toName:name];
        [self.tableView reloadData];
    }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)confirmDeleteProfile:(NSDictionary *)profile {
    BOOL sharedStore =
        NSProcessInfo.processInfo.operatingSystemVersion.majorVersion < 17;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:NSLocalizedString(@"删除「%@」？", nil), profile[@"name"]]
                         message:sharedStore
        ? NSLocalizedString(@"该配置的站点文件会被删掉，无法恢复。此系统版本各配置共享网站存储（localStorage/cookie/缓存），删除配置不会单独清掉它的网页数据，会残留到清除全部网站数据或卸载为止。建议先导出备份包。", nil)
        : NSLocalizedString(@"该配置的站点文件和单独存储（localStorage/cookie/缓存）都会被清掉，无法恢复。建议先导出备份包。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"导出备份", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        [self.shell exportProfile:profile fromViewController:self];
    }]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"删除", nil)
                                              style:UIAlertActionStyleDestructive
                                            handler:^(UIAlertAction *a) {
        [self.shell deleteProfile:profile completion:^{
            [self refreshStats];
            [self.tableView reloadData];
        }];
        [self.tableView reloadData];
    }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)confirmClearAllData:(NSDictionary *)profile {
    BOOL sharedStore =
        NSProcessInfo.processInfo.operatingSystemVersion.majorVersion < 17;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"清除「%@」全部网站数据？", nil), profile[@"name"]]
                         message:sharedStore
        ? NSLocalizedString(@"此系统版本各配置共享网站存储：清除会清掉全部配置的 localStorage、cookie、缓存、IndexedDB，登录状态会退出。站点文件保留。", nil)
        : NSLocalizedString(@"localStorage、cookie、缓存、IndexedDB 都会清掉，登录状态会退出。站点文件保留。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"清除", nil)
                                              style:UIAlertActionStyleDestructive
                                            handler:^(UIAlertAction *a) {
        [self.shell clearCacheForProfile:profile allData:YES completion:nil];
    }]];
    [self presentViewController:alert animated:YES completion:nil];
}
@end

#pragma mark - Import sheet

@interface ImportViewController () <UIDocumentPickerDelegate>
@property (nonatomic, strong) UIScrollView *scrollView;
@property (nonatomic, strong) UIView *optionsView;
@property (nonatomic, strong) UIView *progressView;
@property (nonatomic, strong) UIView *resultView;
@property (nonatomic, strong) UILabel *targetLabel;
@property (nonatomic, strong) UISegmentedControl *targetModeSeg; // 0 current 1 new
@property (nonatomic, strong) UITextField *nameFieldForNew;
@property (nonatomic, strong) UISwitch *cleanAssetsSwitch;
@property (nonatomic, strong) UIProgressView *importProgress;
@property (nonatomic, strong) UILabel *progressTitle;
@property (nonatomic, strong) UILabel *progressDetail;
@property (nonatomic, strong) UILabel *resultLabel;
@property (nonatomic, strong) ImportJob *job;
@property (nonatomic, copy) NSString *pendingKind; // file/folder/url/clipboard/external/key
@property (nonatomic, strong) NSURL *pendingURL;
// Last package import source, kept so a missing/wrong licence
// key can be fixed in-flow: pick the .key, then auto-retry.
@property (nonatomic, assign) BOOL pendingIsDownload;
@end
@implementation ImportViewController
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    HSInstallGradientBackground(self.view); // v3.3 design gradient
    HSApplyMaxContentSize(self.view);
    BOOL hasExternalSource = self.externalURL || self.deepLinkRemoteURL ||
                             self.deepLinkText.length;
    self.title = hasExternalSource ? NSLocalizedString(@"确认导入", nil) : NSLocalizedString(@"导入到当前配置", nil);
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"关闭", nil) style:UIBarButtonItemStylePlain
               target:self action:@selector(closeTapped)];
    self.scrollView = [[UIScrollView alloc] initWithFrame:self.view.bounds];
    self.scrollView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                       UIViewAutoresizingFlexibleHeight;
    [self.view addSubview:self.scrollView];
    [self buildOptionsView];
    [self buildProgressView];
    [self buildResultView];
    [self showState:self.optionsView];
    if (hasExternalSource) {
        // External sources (share sheet / 打开方式 file, deep-link
        // download, deep-link HTML) default to 新建配置导入 so a
        // shared file never silently overwrites the current
        // profile; the user can still switch back to 覆盖当前配置
        // (which then asks for overwrite confirmation as before).
        // In-app imports keep the overwrite-current default.
        NSString *suggestedName = self.deepLinkName;
        if (!suggestedName.length && self.externalURL)
            suggestedName = HSSuggestedProfileNameForFileName(
                self.externalURL.lastPathComponent);
        if (!suggestedName.length && self.deepLinkRemoteURL)
            suggestedName = HSSuggestedProfileNameForFileName(
                self.deepLinkRemoteURL.lastPathComponent);
        if (!suggestedName.length && self.deepLinkText.length)
            suggestedName =
                HSSuggestedProfileNameForHTMLText(self.deepLinkText);
        self.nameFieldForNew.text = suggestedName ?: @"";
        self.targetModeSeg.selectedSegmentIndex = 1;
        [self targetModeChanged];
    } else if (self.initialAction) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                     (int64_t)(0.5 * NSEC_PER_SEC)),
                       dispatch_get_main_queue(), ^{
            if ([self.initialAction isEqualToString:@"importFolder"]) {
                [self optionTappedKind:@"folder"];
            } else if ([self.initialAction isEqualToString:@"importURL"]) {
                [self optionTappedKind:@"url"];
            } else if ([self.initialAction isEqualToString:@"importClipboard"]) {
                [self optionTappedKind:@"clipboard"];
            } else if ([self.initialAction isEqualToString:@"importPaste"]) {
                [self optionTappedKind:@"paste"];
            } else if ([self.initialAction isEqualToString:@"importFile"]) {
                [self optionTappedKind:@"file"];
            }
        });
    }
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    HSAnimateEntrance(self.scrollView);
}
- (CGFloat)contentWidth {
    return MIN(self.view.bounds.size.width - 40, 560);
}
- (CGFloat)contentX {
    return (self.view.bounds.size.width - [self contentWidth]) / 2;
}
- (void)buildOptionsView {
    self.optionsView = [[UIView alloc] init];
    CGFloat w = [self contentWidth];
    CGFloat y = 16;
    // Target profile pill (must be prominent).
    UIView *targetCard = HSCardView();
    targetCard.frame = CGRectMake(0, y, w, 108);
    UILabel *targetTitle = HSLabel(NSLocalizedString(@"导入目标", nil), 13, UIFontWeightSemibold, HSTextSecondary());
    targetTitle.frame = CGRectMake(16, 12, w - 32, 18);
    [targetCard addSubview:targetTitle];
    self.targetLabel = HSLabel(@"", 20, UIFontWeightSemibold, HSMint()); // v3.3 title size
    self.targetLabel.frame = CGRectMake(16, 30, w - 32, 26);
    [targetCard addSubview:self.targetLabel];
    self.targetModeSeg = HSSegmented(@[NSLocalizedString(@"覆盖当前配置", nil), NSLocalizedString(@"新建配置导入", nil)]);
    self.targetModeSeg.frame = CGRectMake(16, 56, w - 32, 44);
    self.targetModeSeg.selectedSegmentIndex = 0;
    [self.targetModeSeg addTarget:self action:@selector(targetModeChanged)
                 forControlEvents:UIControlEventValueChanged];
    [targetCard addSubview:self.targetModeSeg];
    [self.optionsView addSubview:targetCard];
    y += 108 + 12;
    self.nameFieldForNew = [[UITextField alloc] init];
    self.nameFieldForNew.placeholder = NSLocalizedString(@"新配置名称（留空自动命名）", nil);
    self.nameFieldForNew.textColor = HSTextPrimary();
    self.nameFieldForNew.tintColor = HSMint();
    self.nameFieldForNew.backgroundColor = HSCardStrong();
    self.nameFieldForNew.layer.cornerRadius = 18; // v3.3 key radius
    self.nameFieldForNew.layer.cornerCurve = kCACornerCurveContinuous;
    self.nameFieldForNew.layer.borderWidth = 0.8;
    self.nameFieldForNew.layer.borderColor = HSGlassBorder().CGColor;
    self.nameFieldForNew.leftView = [[UIView alloc] initWithFrame:CGRectMake(0, 0, 14, 1)];
    self.nameFieldForNew.leftViewMode = UITextFieldViewModeAlways;
    self.nameFieldForNew.frame = CGRectMake(0, y, w, 46);
    self.nameFieldForNew.hidden = YES;
    [self.optionsView addSubview:self.nameFieldForNew];
    y += 0; // height added when shown via relayout
    if (self.externalURL || self.deepLinkRemoteURL ||
        self.deepLinkText.length) {
        // Confirm-first source card for 打开方式 files and for
        // stardock://import deep links alike: nothing downloads or
        // installs until 确认导入 is tapped, and a .stardock package
        // still gets its permission dialog inside the pipeline.
        UIView *fileCard = HSCardView();
        fileCard.frame = CGRectMake(0, y + 12, w, 76);
        NSString *sourceTitle;
        NSString *sourceDetail;
        if (self.externalURL) {
            sourceTitle = self.externalURL.lastPathComponent;
            BOOL scoped = [self.externalURL
                startAccessingSecurityScopedResource];
            NSDictionary *attrs = [NSFileManager.defaultManager
                attributesOfItemAtPath:self.externalURL.path error:nil];
            if (scoped)
                [self.externalURL stopAccessingSecurityScopedResource];
            sourceDetail = [NSString stringWithFormat:
                NSLocalizedString(@"%@ · 导入会整包替换目标配置的站点（保留上一版可恢复）", nil),
                HSByteString([attrs[NSFileSize] unsignedLongLongValue])];
        } else if (self.deepLinkRemoteURL) {
            sourceTitle = self.deepLinkRemoteURL.lastPathComponent.length
                ? self.deepLinkRemoteURL.lastPathComponent
                : self.deepLinkRemoteURL.host;
            NSString *schemeLabel =
                [self.deepLinkRemoteURL.scheme.lowercaseString
                    isEqualToString:@"http"]
                ? NSLocalizedString(@"明文 HTTP（非加密传输，可能被途中篡改，只导入可信来源）", nil)
                : NSLocalizedString(@"HTTPS", nil);
            sourceDetail = [NSString stringWithFormat:
                self.deepLinkSHA256
                    ? NSLocalizedString(@"来自深链（%@）：%@ · 点确认后下载并强制校验 SHA256，哈希不对拒绝导入；.stardock 包会先弹权限确认；重定向跳入本机/局域网或降级 HTTP 会被拒绝", nil)
                    : NSLocalizedString(@"来自深链（%@）：%@ · 点确认后才下载导入；.stardock 包会先弹权限确认，不会静默安装；重定向跳入本机/局域网或降级 HTTP 会被拒绝", nil),
                schemeLabel, self.deepLinkRemoteURL.host ?: @""];
        } else {
            sourceTitle = NSLocalizedString(@"深链里的 HTML 代码", nil);
            sourceDetail = [NSString stringWithFormat:
                NSLocalizedString(@"共 %lu 个字符 · 点确认后存为目标配置的 index.html 并可打开", nil),
                (unsigned long)self.deepLinkText.length];
        }
        UILabel *fileName = HSLabel(sourceTitle,
                                    16, UIFontWeightSemibold, HSTextPrimary());
        fileName.numberOfLines = 1;
        fileName.frame = CGRectMake(16, 12, w - 32, 22);
        [fileCard addSubview:fileName];
        UILabel *fileDetail = HSLabel(sourceDetail,
            13, UIFontWeightRegular, HSTextSecondary());
        fileDetail.frame = CGRectMake(16, 38, w - 32, 32);
        [fileCard addSubview:fileDetail];
        [self.optionsView addSubview:fileCard];
        y += 12 + 76 + 16;
        UIButton *confirm = HSPrimaryButton(NSLocalizedString(@"确认导入", nil), @"square.and.arrow.down");
        confirm.frame = CGRectMake(0, y, w, 54);
        [confirm addTarget:self action:@selector(confirmExternalTapped)
            forControlEvents:UIControlEventTouchUpInside];
        [self.optionsView addSubview:confirm];
        y += 54 + 16;
    } else {
        NSArray<NSArray<NSString *> *> *options = @[
            @[@"archivebox", NSLocalizedString(@"ZIP / 星坞包（推荐）", nil),
              NSLocalizedString(@"原生解压全部文件，自动定位 index.html；.stardock 包会先显示权限确认", nil), @"file"],
            @[@"folder", NSLocalizedString(@"整个文件夹", nil), NSLocalizedString(@"只能选文件夹（文件在此不可选），整包复制", nil), @"folder"],
            @[@"doc", NSLocalizedString(@"单个 HTML", nil), NSLocalizedString(@"替换当前配置入口页，其他资源保留", nil), @"single"],
            @[@"link", NSLocalizedString(@"从链接导入", nil), NSLocalizedString(@"粘贴 .zip / .html 的下载链接", nil), @"url"],
            @[@"doc.on.clipboard", NSLocalizedString(@"从剪贴板导入", nil),
              NSLocalizedString(@"剪贴板里的链接或 HTML 代码", nil), @"clipboard"],
            @[@"text.badge.plus", NSLocalizedString(@"粘贴 HTML 代码", nil),
              NSLocalizedString(@"把代码粘进来，存为当前配置 index.html 并打开", nil), @"paste"],
            @[@"shippingbox", NSLocalizedString(@"导入配置备份包", nil),
              NSLocalizedString(@"之前导出的 .htmlshell 备份（新建配置）", nil), @"backup"],
            @[@"key", NSLocalizedString(@"导入授权钥匙", nil),
              NSLocalizedString(@"加密包的 .key 钥匙文件，先存钥匙再导入包也可以", nil), @"key"],
        ];
        NSArray<UIColor *> *iconColors = @[HSCream(), HSMint(), HSColor(@"A0D8FF"),
                                           HSColor(@"FFB7D5"), HSColor(@"FFCDA5"),
                                           HSColor(@"C3B2FF"), HSMintDeep(),
                                           HSColor(@"FFD166")];
        for (NSInteger i = 0; i < (NSInteger)options.count; i++) {
            UIButton *card = [UIButton buttonWithType:UIButtonTypeSystem];
            card.frame = CGRectMake(0, y, w, 76);
            HSInstallGlassBackground(card, 24, // v3.3 card radius
                                     UIBlurEffectStyleSystemThinMaterial);
            // Glass press feedback on the option card itself.
            [card addTarget:self action:@selector(optionCardPressDown:)
                forControlEvents:UIControlEventTouchDown];
            [card addTarget:self action:@selector(optionCardPressUp:)
                forControlEvents:UIControlEventTouchUpInside |
                                 UIControlEventTouchUpOutside |
                                 UIControlEventTouchCancel];
            card.tag = i;
            UIView *iconBox = [[UIView alloc] initWithFrame:CGRectMake(14, 14, 48, 48)];
            iconBox.backgroundColor = [iconColors[i] colorWithAlphaComponent:0.18];
            iconBox.layer.cornerRadius = 16;
            iconBox.layer.cornerCurve = kCACornerCurveContinuous;
            iconBox.layer.borderWidth = 0.8;
            iconBox.layer.borderColor =
                [iconColors[i] colorWithAlphaComponent:0.35].CGColor;
            iconBox.userInteractionEnabled = NO;
            UIImageView *icon = [[UIImageView alloc] initWithImage:
                HSSymbol(options[i][0], 22, iconColors[i])];
            icon.frame = iconBox.bounds;
            icon.contentMode = UIViewContentModeCenter;
            [iconBox addSubview:icon];
            [card addSubview:iconBox];
            UILabel *title = HSLabel(options[i][1], 17, UIFontWeightSemibold,
                                     HSTextPrimary());
            title.frame = CGRectMake(76, 16, w - 92, 22);
            title.userInteractionEnabled = NO;
            [card addSubview:title];
            UILabel *sub = HSLabel(options[i][2], 13, UIFontWeightRegular,
                                   HSTextSecondary());
            sub.numberOfLines = 2;
            sub.frame = CGRectMake(76, 40, w - 92, 32);
            card.accessibilityLabel = [NSString stringWithFormat:@"%@，%@",
                                       options[i][1], options[i][2]];
            iconBox.isAccessibilityElement = NO;
            sub.userInteractionEnabled = NO;
            [card addSubview:sub];
            [card addTarget:self action:@selector(optionCardTapped:)
                forControlEvents:UIControlEventTouchUpInside];
            [self.optionsView addSubview:card];
            y += 76 + 12;
        }
        // Single-file clean-assets toggle.
        UIView *cleanRow = HSRow(NSLocalizedString(@"单文件导入时清理旧资源", nil),
                                 NSLocalizedString(@"开：只留新入口页；关：保留原 css/js/图片", nil),
                                 (self.cleanAssetsSwitch = HSSwitch(NO)));
        cleanRow.frame = CGRectMake(0, y, w, 52);
        HSLayoutRowControl(cleanRow, w);
        [self.optionsView addSubview:cleanRow];
        y += 52 + 8;
        // WeChat import guidance: the share/open-in path is the one
        // users actually take for forwarded files, and it defaults
        // to a new profile (never overwrites the current one).
        UILabel *wechatGuide = HSLabel(
            NSLocalizedString(@"从微信导入：微信里点开文件 → 右上角 … → 用其他应用打开 → 选星坞。分享/打开方式进来的文件默认新建配置导入，不会覆盖当前配置（也可在上方改选覆盖）。文件名丢了扩展名也没关系，星坞会按内容识别 HTML / ZIP / 星坞包。", nil),
            13, UIFontWeightRegular, HSTextSecondary());
        wechatGuide.frame = CGRectMake(0, y, w, 78);
        [self.optionsView addSubview:wechatGuide];
        y += 78 + 8;
    }
    UILabel *footnote = HSLabel(
        NSLocalizedString(@"ZIP/.stardock/文件夹会整包替换目标配置的站点；导入失败不会动原站点，成功后保留上一版，可在配置列表长按「恢复上一版站点」。也可从其他 App 用星坞打开 .html/.zip/.stardock，或点 stardock://import 深链进来（都会先确认，不静默安装）。", nil),
        12, UIFontWeightRegular, HSTextSecondary());
    footnote.frame = CGRectMake(0, y, w, 54);
    [self.optionsView addSubview:footnote];
    y += 54 + 24;
    self.optionsView.frame = CGRectMake([self contentX], 0, w, y);
    [self.scrollView addSubview:self.optionsView];
    [self updateTargetLabel];
}
- (void)buildProgressView {
    self.progressView = [[UIView alloc] init];
    CGFloat w = [self contentWidth];
    UIImageView *star = [[UIImageView alloc] initWithImage:HSStarImage()];
    star.tag = 310;
    star.frame = CGRectMake((w - 64) / 2, 40, 64, 64);
    star.contentMode = UIViewContentModeScaleAspectFit;
    [self.progressView addSubview:star];
    self.progressTitle = HSLabel(NSLocalizedString(@"正在导入…", nil), 20, UIFontWeightSemibold, HSTextPrimary());
    self.progressTitle.textAlignment = NSTextAlignmentCenter;
    self.progressTitle.frame = CGRectMake(0, 118, w, 24);
    [self.progressView addSubview:self.progressTitle];
    self.importProgress = [[UIProgressView alloc]
        initWithProgressViewStyle:UIProgressViewStyleBar];
    self.importProgress.progressTintColor = HSCream();
    self.importProgress.trackTintColor = HSCardStrong();
    self.importProgress.frame = CGRectMake(0, 158, w, 6);
    self.importProgress.layer.cornerRadius = 3;
    self.importProgress.clipsToBounds = YES;
    [self.progressView addSubview:self.importProgress];
    self.progressDetail = HSLabel(@"", 13, UIFontWeightRegular, HSTextSecondary());
    self.progressDetail.textAlignment = NSTextAlignmentCenter;
    self.progressDetail.frame = CGRectMake(0, 176, w, 44);
    [self.progressView addSubview:self.progressDetail];
    UIButton *cancel = HSGhostButton(NSLocalizedString(@"取消导入", nil), @"xmark");
    cancel.frame = CGRectMake((w - 160) / 2, 236, 160, 48);
    [cancel addTarget:self action:@selector(cancelImportTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [self.progressView addSubview:cancel];
    self.progressView.frame = CGRectMake([self contentX], 0, w, 320);
    self.progressView.hidden = YES;
    [self.scrollView addSubview:self.progressView];
}
- (void)buildResultView {
    self.resultView = [[UIView alloc] init];
    CGFloat w = [self contentWidth];
    self.resultLabel = HSLabel(@"", 15, UIFontWeightRegular, HSTextPrimary());
    self.resultLabel.frame = CGRectMake(0, 24, w, 160);
    [self.resultView addSubview:self.resultLabel];
    UIButton *open = HSPrimaryButton(NSLocalizedString(@"打开站点", nil), @"arrow.up.forward.app");
    open.tag = 300;
    open.frame = CGRectMake(0, 196, w, 54);
    [open addTarget:self action:@selector(openSiteTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [self.resultView addSubview:open];
    UIButton *done = HSGhostButton(NSLocalizedString(@"完成", nil), nil);
    done.frame = CGRectMake(0, 262, w, 50);
    [done addTarget:self action:@selector(closeTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [self.resultView addSubview:done];
    self.resultView.frame = CGRectMake([self contentX], 0, w, 340);
    self.resultView.hidden = YES;
    [self.scrollView addSubview:self.resultView];
}
- (void)showState:(UIView *)state {
    self.optionsView.hidden = state != self.optionsView;
    self.progressView.hidden = state != self.progressView;
    self.resultView.hidden = state != self.resultView;
    // v3.4: state change entrance (transform/opacity only).
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        state.alpha = 0;
        state.transform = CGAffineTransformMakeTranslation(0, 10);
        [UIView animateWithDuration:0.32 delay:0
             usingSpringWithDamping:0.86 initialSpringVelocity:0.4
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            state.alpha = 1;
            state.transform = CGAffineTransformIdentity;
        } completion:nil];
    } else {
        state.alpha = 1;
        state.transform = CGAffineTransformIdentity;
    }
    self.scrollView.contentSize = CGSizeMake(self.view.bounds.size.width,
                                             state.frame.size.height + 24);
    self.navigationItem.leftBarButtonItem.enabled = state != self.progressView;
    {
        self.modalInPresentation = state == self.progressView;
        self.navigationController.modalInPresentation = state == self.progressView;
    }
}
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    self.scrollView.frame = self.view.bounds;
    CGFloat x = [self contentX];
    for (UIView *v in @[self.optionsView, self.progressView, self.resultView]) {
        CGRect f = v.frame;
        f.origin.x = x;
        v.frame = f;
    }
}
- (void)updateTargetLabel {
    if (self.targetModeSeg.selectedSegmentIndex == 1) {
        // Say so plainly: the prominent target pill must not keep
        // naming the current profile while 新建 is selected.
        self.targetLabel.text =
            NSLocalizedString(@"目标：新建配置（不覆盖当前配置）", nil);
        return;
    }
    NSDictionary *current = self.shell.currentProfile;
    BOOL hasSite = [self.shell profileHasSite:current[@"id"]];
    self.targetLabel.text = [NSString stringWithFormat:NSLocalizedString(@"目标：%@ · 单独存储%@", nil),
        current[@"name"], hasSite ? NSLocalizedString(@"（已有站点，覆盖会保留上一版）", nil) : NSLocalizedString(@"（空配置）", nil)];
}
- (void)targetModeChanged {
    BOOL newProfile = self.targetModeSeg.selectedSegmentIndex == 1;
    self.nameFieldForNew.hidden = !newProfile;
    // Shift content below the name field.
    CGFloat shift = newProfile ? 58 : 0;
    for (UIView *sub in self.optionsView.subviews) {
        if (sub == self.nameFieldForNew) continue;
        if (sub.frame.origin.y >= 120) {
            CGRect f = sub.frame;
            // Base positions were laid out without the field; recompute by
            // tagging original Y on first use.
            NSNumber *baseY = objc_getAssociatedObject(sub, "baseY");
            if (!baseY) {
                baseY = @(f.origin.y);
                objc_setAssociatedObject(sub, "baseY", baseY,
                                         OBJC_ASSOCIATION_RETAIN_NONATOMIC);
            }
            f.origin.y = baseY.doubleValue + shift;
            sub.frame = f;
        }
    }
    CGRect f = self.optionsView.frame;
    f.size.height += newProfile ? 58 : -58;
    self.optionsView.frame = f;
    self.scrollView.contentSize = CGSizeMake(self.view.bounds.size.width,
                                             f.size.height + 24);
    [self updateTargetLabel];
    // Only grab focus on a user tap (view on screen); the external
    // pre-selection runs in viewDidLoad and must not pop the
    // keyboard over the confirmation sheet.
    if (newProfile && self.view.window)
        [self.nameFieldForNew becomeFirstResponder];
}
- (void)closeTapped {
    [self dismissViewControllerAnimated:YES completion:^{
        [self.shell sheetDidDismiss];
    }];
}
- (void)optionCardPressDown:(UIButton *)sender {
    HSGlassSetPressed(sender, YES);
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.12 animations:^{
            sender.transform = CGAffineTransformMakeScale(0.96, 0.96);
        }];
    }
}
- (void)optionCardPressUp:(UIButton *)sender {
    HSGlassSetPressed(sender, NO);
    if (!UIAccessibilityIsReduceMotionEnabled()) {
        [UIView animateWithDuration:0.36 delay:0
             usingSpringWithDamping:0.82 initialSpringVelocity:0.6
                            options:UIViewAnimationOptionBeginFromCurrentState
                         animations:^{
            sender.transform = CGAffineTransformIdentity;
        } completion:nil];
    } else {
        sender.transform = CGAffineTransformIdentity;
    }
}
- (void)optionCardTapped:(UIButton *)sender {
    NSArray<NSString *> *kinds = @[@"file", @"folder", @"single",
                                   @"url", @"clipboard", @"paste", @"backup",
                                   @"key"];
    [self optionTappedKind:kinds[sender.tag]];
}
- (NSDictionary *)importOptions {
    NSMutableDictionary *options = [NSMutableDictionary dictionary];
    if (self.targetModeSeg.selectedSegmentIndex == 1 ||
        [self.pendingKind isEqualToString:@"backup"]) {
        NSString *name = [self.nameFieldForNew.text
            stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceCharacterSet];
        options[@"newProfileName"] = name.length ? name : @"";
    } else {
        options[@"targetID"] = self.shell.currentProfileID;
    }
    options[@"cleanAssets"] = @(self.cleanAssetsSwitch.on);
    return options;
}
- (void)confirmOverwriteIfNeeded:(void (^)(void))proceed {
    if (self.targetModeSeg.selectedSegmentIndex == 1 ||
        [self.pendingKind isEqualToString:@"backup"]) {
        proceed();
        return;
    }
    NSDictionary *current = self.shell.currentProfile;
    if (![self.shell profileHasSite:current[@"id"]]) {
        proceed();
        return;
    }
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:[NSString stringWithFormat:
            NSLocalizedString(@"覆盖「%@」的站点？", nil), current[@"name"]]
                         message:NSLocalizedString(@"新站点会整包替换当前站点。上一版会保留，可在配置列表长按恢复。也可以改选「新建配置导入」。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"新建配置导入", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        self.targetModeSeg.selectedSegmentIndex = 1;
        [self targetModeChanged];
        proceed();
    }]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"覆盖导入", nil)
                                              style:UIAlertActionStyleDestructive
                                            handler:^(UIAlertAction *a) { proceed(); }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)optionTappedKind:(NSString *)kind {
    self.pendingKind = kind;
    HSLog(NSLocalizedString(@"导入入口点按 kind=%@", nil), kind);
    if ([kind isEqualToString:@"paste"]) {
        [self pasteHTMLImport];
        return;
    }
    if ([kind isEqualToString:@"url"]) {
        [self promptURLImport];
        return;
    }
    if ([kind isEqualToString:@"clipboard"]) {
        [self clipboardImport];
        return;
    }
    if ([kind isEqualToString:@"key"]) {
        // Licence key only: nothing is overwritten.
        self.pendingURL = nil;
        [self presentPickerForKind:kind];
        return;
    }
    [self confirmOverwriteIfNeeded:^{
        [self presentPickerForKind:kind];
    }];
}
- (void)presentPickerForKind:(NSString *)kind {
    // v3.1 root-cause fix: file entries use UTTypeData (public.data),
    // the common ancestor of html/zip/backup AND of the dynamic UTIs
    // third-party file providers (WeChat/QQ/cloud drives) stamp on
    // .html files. The old narrow list (@[UTTypeHTML] etc.) greyed
    // those files out because the picker filters by provider UTI,
    // not by extension. Wrong picks are rejected by extension in
    // documentPicker:didPickDocumentsAtURLs: with a clear alert.
    // asCopy:YES matches "import = copy into sandbox" semantics.
    // Folder entry stays UTTypeFolder + asCopy:NO (in-place, scoped).
    BOOL isFolder = [kind isEqualToString:@"folder"];
    NSArray<UTType *> *types = isFolder ? @[UTTypeFolder] : @[UTTypeData];
    UIDocumentPickerViewController *picker =
        [[UIDocumentPickerViewController alloc]
            initForOpeningContentTypes:types asCopy:!isFolder];
    picker.delegate = self;
    picker.allowsMultipleSelection = NO;
    HSLog(NSLocalizedString(@"打开文件选择器 kind=%@ types=%@ asCopy=%@", nil),
          kind, isFolder ? @"public.folder" : @"public.data",
          isFolder ? @"NO" : @"YES");
    [self presentViewController:picker animated:YES completion:nil];
}
- (void)documentPicker:(UIDocumentPickerViewController *)controller
    didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
    NSURL *url = urls.firstObject;
    if (!url) {
        HSLog(NSLocalizedString(@"文件选择器：未选中文件", nil));
        return;
    }
    NSString *ext = url.pathExtension.lowercaseString;
    HSLog(NSLocalizedString(@"文件选择器选中 kind=%@ 文件=%@ 扩展名=.%@", nil),
          self.pendingKind ?: @"file", url.lastPathComponent, ext);
    if ([HSPackageCrypto isKeyFileURL:url] &&
        ![self.pendingKind isEqualToString:@"folder"]) {
        // Key-first (or fixing a missing/wrong key mid-import):
        // store the licence in Keychain; when a package import is
        // waiting on it, retry that import automatically.
        BOOL retry = [self.pendingKind isEqualToString:@"key"] &&
                     self.pendingURL != nil;
        NSError *keyError = nil;
        NSString *distId = [HSPackageCrypto importKeyFileAtURL:url
                                                          error:&keyError];
        if (distId && retry) {
            [self.shell showToast:NSLocalizedString(@"钥匙已导入，正在重新导入加密包…", nil)
                          success:YES];
            if (self.pendingIsDownload)
                [self startDownloadImport:self.pendingURL];
            else
                [self startImportWithURL:self.pendingURL];
            return;
        }
        UIAlertController *keyAlert = [UIAlertController
            alertControllerWithTitle:distId
                ? NSLocalizedString(@"授权钥匙已导入", nil)
                : NSLocalizedString(@"授权钥匙导入失败", nil)
            message:distId
                ? NSLocalizedString(@"钥匙已存入本机钥匙串。现在导入对应的加密包即可打开；复制到其他设备无授权无法打开。", nil)
                : (keyError.localizedDescription ?: @"")
            preferredStyle:UIAlertControllerStyleAlert];
        [keyAlert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"知道了", nil)
            style:UIAlertActionStyleDefault handler:nil]];
        [self presentViewController:keyAlert animated:YES
                         completion:nil];
        return;
    }
    if ([HSSkillCenter isSkillPackageURL:url]) {
        [HSSkillCenter presentSkillPackageAtURL:url
                           fromViewController:self];
        return;
    }
    if ([self.pendingKind isEqualToString:@"folder"]) {
        [self startImportWithURL:url];
        return;
    }
    // Extension gate (picker is intentionally permissive), with a
    // content-sniffing fallback: WeChat-forwarded files often lose
    // the extension or gain a doubled one (file.html.1,
    // mmexport<timestamp>), so ZIP magic / HTML content also pass.
    NSString *sniffedKind = HSImportSniffedKindAtPath(url.path);
    NSSet<NSString *> *htmlExts = [NSSet setWithArray:@[@"html", @"htm", @"xhtml"]];
    NSSet<NSString *> *packExts = [NSSet setWithArray:@[@"zip", @"htmlshell", @"stardock"]];
    BOOL ok = NO;
    NSString *want = nil;
    if ([self.pendingKind isEqualToString:@"single"]) {
        ok = [htmlExts containsObject:ext] ||
             [sniffedKind isEqualToString:@"html"];
        want = NSLocalizedString(@".html / .htm / .xhtml 单个文件", nil);
    } else if ([self.pendingKind isEqualToString:@"backup"]) {
        ok = [packExts containsObject:ext] ||
             [sniffedKind isEqualToString:@"zip"];
        want = NSLocalizedString(@".htmlshell 配置备份包（或 .zip / .stardock）", nil);
    } else {
        ok = [htmlExts containsObject:ext] || [packExts containsObject:ext] ||
             sniffedKind.length > 0;
        want = NSLocalizedString(@".html / .htm / .xhtml 文件，或 .zip 整站包 / .stardock 星坞包 / .htmlshell 备份包", nil);
    }
    if (!ok) {
        HSLog(NSLocalizedString(@"导入选错类型：.%@，已弹窗说明，原站点未动", nil), ext.length ? ext : NSLocalizedString(@"(无扩展名)", nil));
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"这个文件不能导入", nil)
                             message:[NSString stringWithFormat:
                NSLocalizedString(@"你选的是「%@」%@，这里需要 %@，且内容也识别不出是 HTML / ZIP / 星坞包。\n\n微信转发的文件常丢扩展名，星坞已按内容识别；识别不了的请确认原文件是 .html 单页，或先把整站打成 .zip / .stardock 再选。原站点没有被改动。", nil),
                url.lastPathComponent,
                ext.length ? [NSString stringWithFormat:@"（.%@）", ext] : @"",
                want]
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"知道了", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:nil]];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"重新选择", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:^(UIAlertAction *a) {
            [self presentPickerForKind:self.pendingKind ?: @"file"];
        }]];
        [self presentViewController:alert animated:YES completion:nil];
        return;
    }
    // New-profile import with a blank name field: suggest the
    // picked file's name (extension chain stripped).
    if (self.targetModeSeg.selectedSegmentIndex == 1 &&
        !self.nameFieldForNew.text.length)
        self.nameFieldForNew.text =
            HSSuggestedProfileNameForFileName(url.lastPathComponent);
    [self startImportWithURL:url];
}
- (void)documentPickerWasCancelled:(UIDocumentPickerViewController *)controller {
    HSLog(NSLocalizedString(@"文件选择器：用户取消 kind=%@", nil), self.pendingKind ?: @"file");
}
// Paste-HTML fallback import: no file picker involved at all.
- (void)pasteHTMLImport {
    HSLog(NSLocalizedString(@"打开粘贴 HTML 代码导入", nil));
    PasteImportViewController *paste = [[PasteImportViewController alloc] init];
    __weak typeof(self) weakSelf = self;
    paste.onImport = ^(NSString *html) {
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        HSLog(NSLocalizedString(@"粘贴 HTML 导入：%lu 字符，存为目标配置 index.html", nil),
              (unsigned long)html.length);
        [self2 confirmOverwriteIfNeeded:^{
            [self2 startInlineImport:[html dataUsingEncoding:NSUTF8StringEncoding]];
        }];
    };
    UINavigationController *nav = [[UINavigationController alloc]
        initWithRootViewController:paste];
    nav.modalPresentationStyle = UIModalPresentationPageSheet;
    [self presentViewController:nav animated:YES completion:nil];
}
- (void)confirmExternalTapped {
    // The tap on 确认导入 is the consent step for files and deep
    // links alike; package permissions are confirmed again inside
    // the import pipeline before anything is swapped in.
    if (self.deepLinkRemoteURL) {
        self.pendingKind = @"deeplink-url";
        [self startDownloadImport:self.deepLinkRemoteURL];
    } else if (self.deepLinkText.length) {
        self.pendingKind = @"deeplink-text";
        [self startInlineImport:
            [self.deepLinkText dataUsingEncoding:NSUTF8StringEncoding]];
    } else {
        self.pendingKind = @"external";
        [self startImportWithURL:self.externalURL];
    }
}
- (void)promptURLImport {
    NSString *clip = UIPasteboard.generalPasteboard.string ?: @"";
    BOOL clipIsURL = clip.length <= 4096 &&
        ([clip hasPrefix:@"http://"] || [clip hasPrefix:@"https://"]);
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"从链接导入", nil)
                         message:NSLocalizedString(@"粘贴 .zip 整站包、.stardock 星坞包或 .html 文件的下载链接", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *tf) {
        tf.placeholder = @"https://example.com/site.zip";
        tf.keyboardType = UIKeyboardTypeURL;
        tf.autocapitalizationType = UITextAutocapitalizationTypeNone;
        if (clipIsURL) tf.text = clip;
    }];
    __weak UIAlertController *weakAlert = alert;
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"下载并导入", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:^(UIAlertAction *a) {
        NSString *text = [weakAlert.textFields.firstObject.text
            stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
        NSURL *url = [NSURL URLWithString:text];
        if (!url || (![url.scheme isEqualToString:@"http"] &&
                     ![url.scheme isEqualToString:@"https"])) {
            [self showResultError:NSLocalizedString(@"链接无效，请粘贴 http/https 开头的 .zip、.stardock 或 .html 链接。", nil)];
            return;
        }
        [self confirmOverwriteIfNeeded:^{
            [self startDownloadImport:url];
        }];
    }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)clipboardImport {
    NSString *clip = UIPasteboard.generalPasteboard.string;
    HSLog(NSLocalizedString(@"剪贴板导入：%lu 字符", nil), (unsigned long)clip.length);
    if (clip.length > 2000000) {
        [self showResultError:NSLocalizedString(@"剪贴板内容太长了（超过 200 万字符）。请把站点打成 .zip / .stardock 文件再导入。", nil)];
        return;
    }
    if (!clip.length) {
        [self showResultError:NSLocalizedString(@"剪贴板是空的。先复制一个 .zip/.stardock/.html 链接，或一段 HTML 代码，再回来导入。", nil)];
        return;
    }
    NSString *trimmed = [clip stringByTrimmingCharactersInSet:
                         NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (trimmed.length <= 4096 &&
        ([trimmed hasPrefix:@"http://"] || [trimmed hasPrefix:@"https://"])) {
        NSURL *url = [NSURL URLWithString:trimmed];
        if (url) {
            [self confirmOverwriteIfNeeded:^{
                [self startDownloadImport:url];
            }];
            return;
        }
    }
    NSString *lower = trimmed.lowercaseString;
    BOOL looksHTML = [lower containsString:@"<html"] || [lower containsString:@"<!doctype"] ||
                     [lower containsString:@"<div"] || [lower containsString:@"<body"] ||
                     [lower containsString:@"<head"];
    if (!looksHTML) {
        [self showResultError:NSLocalizedString(@"剪贴板里既不是链接，也不像 HTML 代码。请复制 .zip/.stardock/.html 链接或完整的 HTML 代码再试。", nil)];
        return;
    }
    [self confirmOverwriteIfNeeded:^{
        [self startInlineImport:[trimmed dataUsingEncoding:NSUTF8StringEncoding]];
    }];
}
- (ImportJob *)makeJob {
    ImportJob *job = [[ImportJob alloc] init];
    __weak typeof(self) weakSelf = self;
    job.progress = ^(double fraction, NSString *detail) {
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        [self2.importProgress setProgress:(float)fraction animated:YES];
        if (![self2.progressDetail.text isEqualToString:detail])
            self2.progressDetail.text = detail;
    };
    self.job = job;
    return job;
}
- (void)beginProgressWithTitle:(NSString *)title {
    HSStartStarBreathing([self.progressView viewWithTag:310]);
    self.progressTitle.text = title;
    self.importProgress.progress = 0;
    self.progressDetail.text = NSLocalizedString(@"准备中…", nil);
    [self showState:self.progressView];
}
- (void)startImportWithURL:(NSURL *)url {
    self.pendingURL = url;
    self.pendingIsDownload = NO;
    HSLog(NSLocalizedString(@"开始导入文件 %@", nil), url.lastPathComponent ?: NSLocalizedString(@"(无)", nil));
    [self beginProgressWithTitle:NSLocalizedString(@"正在导入…", nil)];
    ImportJob *job = [self makeJob];
    [self.shell runImportWithSourceURL:url options:[self importOptions]
                                   job:job presenter:self
                            completion:^(BOOL ok, NSDictionary *report, NSError *error) {
        [self finishImportOk:ok report:report error:error];
    }];
}
- (void)startDownloadImport:(NSURL *)url {
    self.pendingURL = url;
    self.pendingIsDownload = YES;
    HSLog(NSLocalizedString(@"开始链接导入 %@", nil), url.absoluteString ?: NSLocalizedString(@"(无)", nil));
    [self beginProgressWithTitle:NSLocalizedString(@"正在下载并导入…", nil)];
    ImportJob *job = [self makeJob];
    NSMutableDictionary *options = [[self importOptions] mutableCopy];
    // Deep-link integrity pins ride along only for the deep-link URL
    // itself (paste/clipboard imports on this sheet carry no pin).
    if (self.deepLinkRemoteURL &&
        [url isEqual:self.deepLinkRemoteURL]) {
        if (self.deepLinkSHA256)
            options[@"expectedSHA256"] = self.deepLinkSHA256;
        if (self.deepLinkSize)
            options[@"expectedSize"] = self.deepLinkSize;
    }
    [self.shell downloadAndImportURL:url options:options
                                 job:job presenter:self
                          completion:^(BOOL ok, NSDictionary *report, NSError *error) {
        [self finishImportOk:ok report:report error:error];
    }];
}
- (void)startInlineImport:(NSData *)data {
    [self beginProgressWithTitle:NSLocalizedString(@"正在导入…", nil)];
    ImportJob *job = [self makeJob];
    NSMutableDictionary *options = [[self importOptions] mutableCopy];
    options[@"inlineData"] = data;
    [self.shell runImportWithSourceURL:nil options:options
                                   job:job presenter:self
                            completion:^(BOOL ok, NSDictionary *report, NSError *error) {
        [self finishImportOk:ok report:report error:error];
    }];
}
- (void)cancelImportTapped {
    HSLog(NSLocalizedString(@"用户取消导入", nil));
    self.job.cancelled = YES;
    [self.job.downloadTask cancel];
    self.progressDetail.text = NSLocalizedString(@"正在取消…", nil);
}
- (void)finishImportOk:(BOOL)ok report:(NSDictionary *)report error:(NSError *)error {
    HSLog(NSLocalizedString(@"导入结果 ok=%@ %@", nil), ok ? @"YES" : @"NO",
          ok ? (report[@"profileName"] ?: @"")
             : (error.localizedDescription ?: NSLocalizedString(@"未知错误", nil)));
    if (ok) {
        HSFeedbackNotification(UINotificationFeedbackTypeSuccess);
        [self.importProgress setProgress:1 animated:YES];
        NSMutableString *text = [NSMutableString stringWithFormat:
            NSLocalizedString(@"已导入到「%@」\n", nil), report[@"profileName"] ?: @""];
        if ([report[@"pkgName"] length]) {
            [text appendFormat:NSLocalizedString(@"星坞包：%@%@\n", nil),
             report[@"pkgName"],
             [report[@"pkgVersion"] length]
                 ? [NSString stringWithFormat:@" %@", report[@"pkgVersion"]]
                 : @""];
        }
        if ([report[@"siteTitle"] length]) {
            [text appendFormat:NSLocalizedString(@"站点：%@\n", nil), report[@"siteTitle"]];
        }
        [text appendFormat:NSLocalizedString(@"文件 %lld 个 · %@ · 入口 %@\n", nil),
         [report[@"fileCount"] longLongValue],
         HSByteString([report[@"totalBytes"] unsignedLongLongValue]),
         report[@"entry"] ?: @"index.html"];
        if ([report[@"skipped"] longLongValue] > 0) {
            [text appendFormat:NSLocalizedString(@"跳过 %lld 个条目（符号链接/系统元数据等）\n", nil),
             [report[@"skipped"] longLongValue]];
        }
        if ([report[@"hasBackup"] boolValue]) {
            [text appendString:NSLocalizedString(@"上一版已保留，可在配置列表长按恢复。\n", nil)];
        }
        [text appendFormat:NSLocalizedString(@"用时 %.1f 秒", nil), [report[@"duration"] doubleValue]];
        self.resultLabel.text = text;
        self.resultLabel.textColor = HSTextPrimary();
        [self.resultView viewWithTag:300].hidden = NO;
        self.pendingURL = nil;
        // Remember target for 打开站点.
        objc_setAssociatedObject(self, "importedProfileID", report[@"profileID"],
                                 OBJC_ASSOCIATION_RETAIN_NONATOMIC);
        // Recent imports: one-tap reopen from Home.
        HSRecordRecentImport(report[@"profileID"],
            [report[@"pkgName"] length] ? report[@"pkgName"]
                : ([report[@"siteTitle"] length]
                    ? report[@"siteTitle"] : report[@"profileName"]),
            self.pendingKind ?: @"file");
        [self showState:self.resultView];
        [self.shell showToast:[NSString stringWithFormat:NSLocalizedString(@"已导入「%@」· %lld 个文件", nil),
                               report[@"profileName"], [report[@"fileCount"] longLongValue]]
                      success:YES];
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"导入成功", nil)
                             message:text
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"打开站点", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:^(UIAlertAction *a) {
            [self openSiteTapped];
        }]];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"留在导入页", nil)
                                                  style:UIAlertActionStyleCancel
                                                handler:nil]];
        [self presentViewController:alert animated:YES completion:nil];
    } else {
        HSFeedbackNotification(UINotificationFeedbackTypeError);
        NSString *message = error.localizedDescription ?: NSLocalizedString(@"导入失败，原站点未动。", nil);
        [self showResultError:message];
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"导入失败", nil)
                             message:[NSString stringWithFormat:
                                 NSLocalizedString(@"%@\n\n原站点没有被改动。可到 设置 → 操作日志 查看记录。", nil),
                                 message]
                      preferredStyle:UIAlertControllerStyleAlert];
        BOOL keyProblem =
            [error.domain isEqualToString:@"StarDockPackageCrypto"] &&
            (error.code == HSPackageCryptoErrorMissingKey ||
             error.code == HSPackageCryptoErrorKeyMismatch) &&
            self.pendingURL != nil;
        if (keyProblem) {
            [alert addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"选择 .key 授权文件", nil)
                style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *a) {
                    self.pendingKind = @"key";
                    [self presentPickerForKind:@"key"];
                }]];
        }
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"知道了", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:nil]];
        [self presentViewController:alert animated:YES completion:nil];
    }
}
- (void)showResultError:(NSString *)message {
    self.resultLabel.text = [NSString stringWithFormat:NSLocalizedString(@"导入失败\n\n%@\n\n原站点没有被改动。", nil),
                             message];
    self.resultLabel.textColor = HSDanger();
    [self.resultView viewWithTag:300].hidden = YES;
    [self showState:self.resultView];
}
- (void)openSiteTapped {
    NSString *pid = objc_getAssociatedObject(self, "importedProfileID");
    [self dismissViewControllerAnimated:YES completion:^{
        if (pid && ![pid isEqualToString:self.shell.currentProfileID]) {
            [self.shell switchToProfileID:pid];
        } else {
            [self.shell reloadCurrentPage];
        }
        [self.shell sheetDidDismiss];
    }];
}
@end

#pragma mark - Settings

@interface SettingsViewController ()
@property (nonatomic, strong) UIScrollView *scrollView;
@property (nonatomic, strong) UIView *previewFrame;
@property (nonatomic, strong) UIView *previewHandle;
@property (nonatomic, strong) UIView *previewCapsule;
@property (nonatomic, strong) UILabel *modeCaption;
@property (nonatomic, strong) UILabel *opacityValue;
@property (nonatomic, strong) UILabel *positionLabel;
@property (nonatomic, strong) UILabel *zoomValue;
@property (nonatomic, strong) UILabel *storageLabel;
@property (nonatomic, strong) UIButton *updateCheckButton; // v3.6.1
@property (nonatomic, strong) UILabel *devPushStatusLabel; // v3.7
@property (nonatomic, strong) UISwitch *devPushEnabledSwitch;
@property (nonatomic, strong) UISwitch *devPushAutoSyncSwitch;
// Performance mode / thermal status (live)
@property (nonatomic, strong) UISegmentedControl *perfGlobalSeg;
@property (nonatomic, strong) UISegmentedControl *perfProfileSeg;
@property (nonatomic, strong) UILabel *perfStatusLabel;
@property (nonatomic, assign) BOOL previewExpanded;
// v3.5 screen adaptation controls
@property (nonatomic, strong) UISegmentedControl *screenModeSeg;
@property (nonatomic, strong) UISegmentedControl *screenOrientSeg;
@property (nonatomic, strong) UILabel *screenCaption;
@property (nonatomic, strong) UILabel *screenOrientCaption;
@property (nonatomic, strong) UISwitch *screenIntrusionSwitch;
@property (nonatomic, strong) UILabel *screenWarningLabel;
@property (nonatomic, strong) UISwitch *screenAutoFadeSwitch;
@property (nonatomic, strong) UIButton *screenUndoButton;
@property (nonatomic, strong) NSDictionary *screenUndoConfig;
@property (nonatomic, assign) BOOL screenEditingLandscape;
@property (nonatomic, strong) UIView *screenPreviewPhone;
@property (nonatomic, strong) UIView *screenPreviewWeb;
@property (nonatomic, strong) UIView *screenPreviewIsland;
@property (nonatomic, strong) UIView *screenPreviewHome;
@property (nonatomic, strong) UIView *screenPreviewDock;
@property (nonatomic, strong) UILabel *screenPreviewCaption;
@property (nonatomic, strong) NSMutableArray<UISlider *> *screenSliders;
@property (nonatomic, strong) NSMutableArray<UILabel *> *screenSliderValues;
@end
@implementation SettingsViewController
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    HSInstallGradientBackground(self.view); // v3.3 design gradient
    HSApplyMaxContentSize(self.view);
    self.title = NSLocalizedString(@"设置", nil);
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"关闭", nil) style:UIBarButtonItemStylePlain
               target:self action:@selector(closeTapped)];
    self.scrollView = [[UIScrollView alloc] initWithFrame:self.view.bounds];
    self.scrollView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                       UIViewAutoresizingFlexibleHeight;
    [self.view addSubview:self.scrollView];
    [self buildContent];
    // DevPush status/address stay live while Settings is open.
    [NSNotificationCenter.defaultCenter
        addObserver:self selector:@selector(refreshDevPushStatus)
               name:HSDevPushStateChangedNotification object:nil];
    // Thermal/low-power status stays live while Settings is open.
    [NSNotificationCenter.defaultCenter
        addObserver:self selector:@selector(refreshPerfStatus)
               name:HSPerfModeChangedNotification object:nil];
}
- (void)dealloc {
    [NSNotificationCenter.defaultCenter removeObserver:self];
}
- (void)closeTapped {
    [self dismissViewControllerAnimated:YES completion:^{
        [self.shell sheetDidDismiss];
    }];
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    HSAnimateEntrance(self.scrollView);
    [self refreshDevPushStatus];
    [self refreshPerfStatus];
}
- (CGFloat)contentWidth { return MIN(self.view.bounds.size.width - 40, 560); }
- (void)buildContent {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    CGFloat w = [self contentWidth];
    CGFloat x = (self.view.bounds.size.width - w) / 2;
    UIView *content = [[UIView alloc] initWithFrame:CGRectMake(x, 0, w, 10)];
    [self.scrollView addSubview:content];
    CGFloat y = 16;

    // --- 按键显隐 (core group, with live preview) ---
    UILabel *title1 = HSSectionTitle(NSLocalizedString(@"按键显隐", nil));
    title1.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:title1];
    y += 24;
    UIView *card1 = HSCardView();
    [content addSubview:card1];
    CGFloat cy = 14;
    // Preview: mini web frame with real handle/capsule replica.
    self.previewFrame = [[UIView alloc] initWithFrame:CGRectMake(14, cy, w - 28, 120)];
    HSInstallGlassBackground(self.previewFrame, 24,
                             UIBlurEffectStyleSystemThinMaterial);
    self.previewFrame.layer.cornerRadius = 24; // v3.3 card radius
    self.previewFrame.layer.borderWidth = 1;
    self.previewFrame.layer.borderColor = HSHairline().CGColor;
    self.previewFrame.clipsToBounds = YES;
    for (NSInteger i = 0; i < 4; i++) {
        UIView *line = [[UIView alloc] initWithFrame:
            CGRectMake(16, 18 + i * 24, (w - 28) * (0.72 - i * 0.1), 8)];
        line.backgroundColor = [HSTextSecondary() colorWithAlphaComponent:0.20];
        line.layer.cornerRadius = 4;
        [self.previewFrame addSubview:line];
    }
    UILabel *previewHint = HSLabel(NSLocalizedString(@"预览 · 点星星试展开", nil), 11,
                                   UIFontWeightRegular, HSTextSecondary());
    previewHint.frame = CGRectMake(16, 96, 160, 16);
    [self.previewFrame addSubview:previewHint];
    self.previewCapsule = [[UIView alloc] init];
    HSInstallGlassBackground(self.previewCapsule, 30,
                             UIBlurEffectStyleSystemMaterial);
    NSArray<NSString *> *previewIcons = @[@"chevron.left", @"chevron.right",
        @"arrow.clockwise", @"house.fill", @"square.and.arrow.down",
        @"square.on.square", @"gearshape.fill"];
    for (NSInteger i = 0; i < 7; i++) {
        UIImageView *icon = [[UIImageView alloc] initWithImage:
            HSSymbol(previewIcons[i], 13, HSTextPrimary())];
        icon.tag = 400 + i;
        icon.contentMode = UIViewContentModeCenter;
        [self.previewCapsule addSubview:icon];
    }
    self.previewCapsule.hidden = YES;
    [self.previewFrame addSubview:self.previewCapsule];
    self.previewHandle = [[UIView alloc] init];
    HSInstallGlassBackground(self.previewHandle, 30,
                             UIBlurEffectStyleSystemMaterial);
    UIImageView *star = [[UIImageView alloc] initWithImage:HSStarImage()];
    star.contentMode = UIViewContentModeScaleAspectFit;
    star.tag = 399;
    [self.previewHandle addSubview:star];
    [self.previewFrame addSubview:self.previewHandle];
    UITapGestureRecognizer *previewTap = [[UITapGestureRecognizer alloc]
        initWithTarget:self action:@selector(previewTapped)];
    previewTap.cancelsTouchesInView = NO;
    [self.previewFrame addGestureRecognizer:previewTap];
    [card1 addSubview:self.previewFrame];
    cy += 120 + 16;
    // Mode segmented + caption
    UISegmentedControl *modeSeg = HSSegmented(@[NSLocalizedString(@"常显", nil), NSLocalizedString(@"自动隐藏", nil), NSLocalizedString(@"完全隐藏", nil)]);
    modeSeg.frame = CGRectMake(14, cy, w - 28, 40);
    modeSeg.selectedSegmentIndex = [defaults integerForKey:kDockMode];
    [modeSeg addTarget:self action:@selector(modeChanged:)
        forControlEvents:UIControlEventValueChanged];
    [card1 addSubview:modeSeg];
    cy += 40 + 8;
    self.modeCaption = HSLabel(@"", 13, UIFontWeightRegular, HSTextSecondary());
    self.modeCaption.frame = CGRectMake(16, cy, w - 32, 18);
    [card1 addSubview:self.modeCaption];
    cy += 18 + 14;
    // Size segmented
    UIView *sizeRow = HSRow(NSLocalizedString(@"按键大小", nil), nil, nil);
    sizeRow.frame = CGRectMake(0, cy, w, 52);
    UISegmentedControl *sizeSeg = HSSegmented(@[NSLocalizedString(@"小", nil), NSLocalizedString(@"中", nil), NSLocalizedString(@"大", nil)]);
    sizeSeg.frame = CGRectMake(w - 16 - 168, 6, 168, 40);
    sizeSeg.selectedSegmentIndex = [defaults integerForKey:kDockSize];
    [sizeSeg addTarget:self action:@selector(sizeChanged:)
        forControlEvents:UIControlEventValueChanged];
    [sizeRow addSubview:sizeSeg];
    [card1 addSubview:sizeRow];
    cy += 52;
    // Idle opacity slider
    UIView *opacityRow = [[UIView alloc] initWithFrame:CGRectMake(0, cy, w, 52)];
    UILabel *opacityLabel = HSLabel(NSLocalizedString(@"淡出透明度", nil), 15, UIFontWeightMedium, HSTextPrimary());
    opacityLabel.frame = CGRectMake(16, 15, 100, 22);
    [opacityRow addSubview:opacityLabel];
    UISlider *opacitySlider = [[UISlider alloc] init];
    opacitySlider.minimumValue = 0.20;
    opacitySlider.maximumValue = 0.80;
    opacitySlider.value = [defaults doubleForKey:kDockIdleOpacity];
    opacitySlider.minimumTrackTintColor = HSMintDeep();
    opacitySlider.accessibilityLabel =
        NSLocalizedString(@"闲置透明度", nil);
    opacitySlider.frame = CGRectMake(120, 8, w - 120 - 70, 36);
    [opacitySlider addTarget:self action:@selector(opacityChanged:)
            forControlEvents:UIControlEventValueChanged];
    [opacityRow addSubview:opacitySlider];
    self.opacityValue = HSLabel(@"", 14, UIFontWeightMedium, HSTextSecondary());
    self.opacityValue.textAlignment = NSTextAlignmentRight;
    self.opacityValue.frame = CGRectMake(w - 64, 15, 48, 22);
    [opacityRow addSubview:self.opacityValue];
    [card1 addSubview:opacityRow];
    cy += 52;
    // Dock position + reset
    UIView *posRow = [[UIView alloc] initWithFrame:CGRectMake(0, cy, w, 52)];
    UILabel *posTitle = HSLabel(NSLocalizedString(@"停靠位置", nil), 15, UIFontWeightMedium, HSTextPrimary());
    posTitle.frame = CGRectMake(16, 8, 100, 22);
    [posRow addSubview:posTitle];
    self.positionLabel = HSLabel(@"", 13, UIFontWeightRegular, HSTextSecondary());
    self.positionLabel.frame = CGRectMake(16, 30, 180, 18);
    [posRow addSubview:self.positionLabel];
    UIButton *reset = HSGhostButton(NSLocalizedString(@"重置位置", nil), nil);
    reset.frame = CGRectMake(w - 16 - 104, 4, 104, 44);
    [reset addTarget:self action:@selector(resetPositionTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [posRow addSubview:reset];
    [card1 addSubview:posRow];
    cy += 52 + 10;
    card1.frame = CGRectMake(0, y, w, cy);
    y += cy + 22;

    // --- 显示 ---
    UILabel *title2 = HSSectionTitle(NSLocalizedString(@"显示", nil));
    title2.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:title2];
    y += 24;
    UIView *card2 = HSCardView();
    [content addSubview:card2];
    cy = 6;
    struct { NSString *title; NSString *sub; NSString *key; SEL action; } switches2[] = {
        {NSLocalizedString(@"桌面版网站（桌面 UA）", nil), NSLocalizedString(@"以桌面 Safari 身份打开网页", nil), kDesktopUA,
         @selector(desktopUAChanged:)},
        {NSLocalizedString(@"保持亮屏", nil), NSLocalizedString(@"看视频/演示时不自动锁屏", nil), kKeepAwake,
         @selector(keepAwakeChanged:)},
        {NSLocalizedString(@"允许 http 网站", nil), NSLocalizedString(@"关：拦截 http 外链（本地站点不受影响）", nil), kAllowHTTP,
         @selector(allowHTTPChanged:)},
        {NSLocalizedString(@"单页应用路由回退", nil), NSLocalizedString(@"无扩展名路径找不到时回 index.html", nil), kSPAFallback,
         @selector(spaChanged:)},
        {NSLocalizedString(@"跨源隔离（WASM 线程）", nil), NSLocalizedString(@"下发 COOP/COEP 头，可能影响外链资源", nil), kCrossOriginIsolation,
         @selector(coiChanged:)},
    };
    for (NSInteger i = 0; i < 5; i++) {
        UISwitch *sw = HSSwitch([defaults boolForKey:switches2[i].key]);
        [sw addTarget:self action:switches2[i].action
            forControlEvents:UIControlEventValueChanged];
        UIView *row = HSRow(switches2[i].title, switches2[i].sub, sw);
        row.frame = CGRectMake(0, cy, w, 52);
        HSLayoutRowControl(row, w);
        [card2 addSubview:row];
        cy += 52;
    }
    // Orientation lock segmented
    UIView *orientRow = HSRow(NSLocalizedString(@"屏幕方向", nil), nil, nil);
    orientRow.frame = CGRectMake(0, cy, w, 52);
    UISegmentedControl *orientSeg = HSSegmented(@[NSLocalizedString(@"自由", nil), NSLocalizedString(@"锁竖屏", nil), NSLocalizedString(@"锁横屏", nil)]);
    orientSeg.frame = CGRectMake(w - 16 - 196, 6, 196, 40);
    orientSeg.selectedSegmentIndex = [defaults integerForKey:kOrientationMode];
    [orientSeg addTarget:self action:@selector(orientationChanged:)
        forControlEvents:UIControlEventValueChanged];
    [orientRow addSubview:orientSeg];
    [card2 addSubview:orientRow];
    cy += 52;
    // Page zoom slider
    UIView *zoomRow = [[UIView alloc] initWithFrame:CGRectMake(0, cy, w, 52)];
    UILabel *zoomLabel = HSLabel(NSLocalizedString(@"网页缩放", nil), 15, UIFontWeightMedium, HSTextPrimary());
    zoomLabel.frame = CGRectMake(16, 15, 100, 22);
    [zoomRow addSubview:zoomLabel];
    UISlider *zoomSlider = [[UISlider alloc] init];
    zoomSlider.minimumValue = 0.8;
    zoomSlider.maximumValue = 1.3;
    zoomSlider.value = [defaults doubleForKey:kPageZoom];
    zoomSlider.minimumTrackTintColor = HSMintDeep();
    zoomSlider.frame = CGRectMake(120, 11, w - 120 - 70, 30);
    [zoomSlider addTarget:self action:@selector(zoomChanged:)
         forControlEvents:UIControlEventValueChanged];
    [zoomRow addSubview:zoomSlider];
    self.zoomValue = HSLabel(@"", 14, UIFontWeightMedium, HSTextSecondary());
    self.zoomValue.textAlignment = NSTextAlignmentRight;
    self.zoomValue.frame = CGRectMake(w - 64, 15, 48, 22);
    [zoomRow addSubview:self.zoomValue];
    [card2 addSubview:zoomRow];
    cy += 52;
    // v3.4 glass quality: auto tiers by device/thermal/low-power;
    // manual override for users who prefer looks or smoothness.
    UIView *glassRow = HSRow(NSLocalizedString(@"玻璃效果", nil),
        NSLocalizedString(@"自动按机型与发热调整；轻量更省电流畅", nil), nil);
    glassRow.frame = CGRectMake(0, cy, w, 52);
    UISegmentedControl *glassSeg = HSSegmented(@[
        NSLocalizedString(@"自动", nil), NSLocalizedString(@"完整", nil),
        NSLocalizedString(@"均衡", nil), NSLocalizedString(@"轻量", nil)]);
    glassSeg.frame = CGRectMake(w - 16 - 208, 6, 208, 40);
    glassSeg.selectedSegmentIndex = [defaults integerForKey:kGlassQuality];
    [glassSeg addTarget:self action:@selector(glassQualityChanged:)
        forControlEvents:UIControlEventValueChanged];
    [glassRow addSubview:glassSeg];
    [card2 addSubview:glassRow];
    cy += 52 + 8;
    card2.frame = CGRectMake(0, y, w, cy);
    y += cy + 22;

    // --- 性能与温控 (performance / balanced / saver + smart
    // thermal control; per-profile override follows global) ---
    UILabel *titlePerf = HSSectionTitle(
        NSLocalizedString(@"性能与温控", nil));
    titlePerf.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:titlePerf];
    y += 24;
    UIView *cardPerf = HSCardView();
    [content addSubview:cardPerf];
    cy = 6;
    UIView *perfGlobalRow = HSRow(
        NSLocalizedString(@"全局模式", nil),
        NSLocalizedString(@"发热或低电量时自动降档，恢复后自动升回", nil),
        nil);
    perfGlobalRow.frame = CGRectMake(0, cy, w, 52);
    [cardPerf addSubview:perfGlobalRow];
    cy += 52;
    self.perfGlobalSeg = HSSegmented(@[
        NSLocalizedString(@"性能", nil),
        NSLocalizedString(@"均衡", nil),
        NSLocalizedString(@"节能", nil)]);
    self.perfGlobalSeg.frame = CGRectMake(14, cy, w - 28, 40);
    self.perfGlobalSeg.accessibilityLabel =
        NSLocalizedString(@"全局模式", nil);
    self.perfGlobalSeg.selectedSegmentIndex = HSPerfGlobalMode();
    [self.perfGlobalSeg addTarget:self
                           action:@selector(perfGlobalChanged:)
                 forControlEvents:UIControlEventValueChanged];
    [cardPerf addSubview:self.perfGlobalSeg];
    cy += 40 + 8;
    NSString *profileName = self.shell.currentProfile[@"name"] ?: @"";
    UIView *perfProfileRow = HSRow(
        NSLocalizedString(@"当前配置", nil),
        [NSString stringWithFormat:
            NSLocalizedString(@"只对「%@」生效，切换配置自动应用", nil),
            profileName],
        nil);
    perfProfileRow.frame = CGRectMake(0, cy, w, 52);
    [cardPerf addSubview:perfProfileRow];
    cy += 52;
    self.perfProfileSeg = HSSegmented(@[
        NSLocalizedString(@"跟随全局", nil),
        NSLocalizedString(@"性能", nil),
        NSLocalizedString(@"均衡", nil),
        NSLocalizedString(@"节能", nil)]);
    self.perfProfileSeg.frame = CGRectMake(14, cy, w - 28, 40);
    self.perfProfileSeg.accessibilityLabel =
        NSLocalizedString(@"当前配置", nil);
    NSInteger override = [self.shell perfModeOverrideForCurrentProfile];
    self.perfProfileSeg.selectedSegmentIndex =
        override < 0 ? 0 : override + 1;
    [self.perfProfileSeg addTarget:self
                            action:@selector(perfProfileChanged:)
                  forControlEvents:UIControlEventValueChanged];
    [cardPerf addSubview:self.perfProfileSeg];
    cy += 40 + 8;
    self.perfStatusLabel = HSLabel(@"", 13, UIFontWeightRegular,
                                   HSTextSecondary());
    self.perfStatusLabel.numberOfLines = 3;
    self.perfStatusLabel.frame = CGRectMake(16, cy, w - 32, 54);
    [cardPerf addSubview:self.perfStatusLabel];
    cy += 54 + 10;
    cardPerf.frame = CGRectMake(0, y, w, cy);
    y += cy + 22;
    [self refreshPerfStatus];

    // --- 显示适配 (v3.5, spec §2-§4) ---
    self.screenEditingLandscape =
        self.shell.view.bounds.size.width > self.shell.view.bounds.size.height;
    UILabel *titleScreen = HSSectionTitle(NSLocalizedString(@"显示适配", nil));
    titleScreen.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:titleScreen];
    y += 24;
    UIView *cardScreen = HSCardView();
    [content addSubview:cardScreen];
    cy = 14;
    // Live preview: phone outline + island + home bar + web frame +
    // dock dot, redrawn on every change; the real page behind this
    // sheet relayouts at the same time (applyScreenSettings).
    CGFloat phoneH = 168, phoneW = 84;
    self.screenPreviewPhone = [[UIView alloc] initWithFrame:
        CGRectMake((w - phoneW) / 2, cy, phoneW, phoneH)];
    self.screenPreviewPhone.layer.cornerRadius = 18;
    self.screenPreviewPhone.layer.borderWidth = 1.5;
    self.screenPreviewPhone.layer.borderColor = HSHairline().CGColor;
    self.screenPreviewPhone.backgroundColor =
        [HSTextSecondary() colorWithAlphaComponent:0.10];
    self.screenPreviewPhone.clipsToBounds = YES;
    [cardScreen addSubview:self.screenPreviewPhone];
    self.screenPreviewWeb = [[UIView alloc] init];
    self.screenPreviewWeb.backgroundColor =
        [HSMint() colorWithAlphaComponent:0.35];
    self.screenPreviewWeb.layer.cornerRadius = 6;
    [self.screenPreviewPhone addSubview:self.screenPreviewWeb];
    self.screenPreviewIsland = [[UIView alloc] initWithFrame:
        CGRectMake((phoneW - 30) / 2, 5, 30, 9)];
    self.screenPreviewIsland.backgroundColor = UIColor.blackColor;
    self.screenPreviewIsland.layer.cornerRadius = 4.5;
    [self.screenPreviewPhone addSubview:self.screenPreviewIsland];
    self.screenPreviewHome = [[UIView alloc] initWithFrame:
        CGRectMake((phoneW - 34) / 2, phoneH - 8, 34, 4)];
    self.screenPreviewHome.backgroundColor =
        [HSTextPrimary() colorWithAlphaComponent:0.7];
    self.screenPreviewHome.layer.cornerRadius = 2;
    [self.screenPreviewPhone addSubview:self.screenPreviewHome];
    self.screenPreviewDock = [[UIView alloc] init];
    self.screenPreviewDock.backgroundColor = HSCream();
    self.screenPreviewDock.layer.cornerRadius = 7;
    [self.screenPreviewPhone addSubview:self.screenPreviewDock];
    cy += phoneH + 8;
    self.screenPreviewCaption = HSLabel(@"", 12, UIFontWeightRegular, HSTextSecondary());
    self.screenPreviewCaption.textAlignment = NSTextAlignmentCenter;
    self.screenPreviewCaption.frame = CGRectMake(14, cy, w - 28, 18);
    [cardScreen addSubview:self.screenPreviewCaption];
    cy += 18 + 10;
    // Display mode: safe (default) / immersive / full+status
    self.screenModeSeg = HSSegmented(@[NSLocalizedString(@"安全区", nil),
        NSLocalizedString(@"全屏沉浸", nil), NSLocalizedString(@"全屏+状态栏", nil)]);
    self.screenModeSeg.frame = CGRectMake(14, cy, w - 28, 40);
    self.screenModeSeg.accessibilityLabel = NSLocalizedString(@"显示适配", nil);
    [self.screenModeSeg addTarget:self action:@selector(screenModeChanged:)
        forControlEvents:UIControlEventValueChanged];
    [cardScreen addSubview:self.screenModeSeg];
    cy += 40 + 8;
    self.screenCaption = HSLabel(@"", 13, UIFontWeightRegular, HSTextSecondary());
    self.screenCaption.numberOfLines = 2;
    self.screenCaption.frame = CGRectMake(16, cy, w - 32, 34);
    [cardScreen addSubview:self.screenCaption];
    cy += 34 + 6;
    // Editing target: this profile, portrait/landscape separately.
    UIView *screenOrientRow = HSRow(NSLocalizedString(@"微调方向", nil), nil, nil);
    screenOrientRow.frame = CGRectMake(0, cy, w, 52);
    self.screenOrientSeg = HSSegmented(@[NSLocalizedString(@"竖屏", nil),
        NSLocalizedString(@"横屏", nil)]);
    self.screenOrientSeg.frame = CGRectMake(w - 16 - 168, 6, 168, 40);
    [self.screenOrientSeg addTarget:self action:@selector(screenOrientChanged:)
        forControlEvents:UIControlEventValueChanged];
    [screenOrientRow addSubview:self.screenOrientSeg];
    [cardScreen addSubview:screenOrientRow];
    cy += 52;
    self.screenOrientCaption = HSLabel(@"", 13, UIFontWeightRegular, HSTextSecondary());
    self.screenOrientCaption.frame = CGRectMake(16, cy, w - 32, 18);
    [cardScreen addSubview:self.screenOrientCaption];
    cy += 18 + 8;
    // Fine-tune sliders. Four edges: two-line rows with steppers,
    // magnetic snap on release, double-tap to zero (spec §3.3).
    self.screenSliders = [NSMutableArray array];
    self.screenSliderValues = [NSMutableArray array];
    NSArray<NSArray *> *screenRows = @[
        @[NSLocalizedString(@"上边距", nil), @-32, @96],
        @[NSLocalizedString(@"下边距", nil), @-32, @96],
        @[NSLocalizedString(@"左边距", nil), @-24, @64],
        @[NSLocalizedString(@"右边距", nil), @-24, @64],
        @[NSLocalizedString(@"悬浮坞距边缘", nil), @4, @64],
        @[NSLocalizedString(@"大屏最大宽度", nil), @640, @1600],
    ];
    for (NSInteger i = 0; i < (NSInteger)screenRows.count; i++) {
        BOOL edgeRow = i < 4;
        CGFloat rowH = edgeRow ? 76 : 52;
        UIView *row = [[UIView alloc] initWithFrame:CGRectMake(0, cy, w, rowH)];
        UILabel *label = HSLabel(screenRows[i][0], 15, UIFontWeightMedium, HSTextPrimary());
        label.frame = CGRectMake(16, edgeRow ? 8 : 15, 104, 22);
        [row addSubview:label];
        UISlider *slider = [[UISlider alloc] init];
        slider.minimumValue = [screenRows[i][1] floatValue];
        slider.maximumValue = [screenRows[i][2] floatValue];
        slider.minimumTrackTintColor = HSMintDeep();
        slider.accessibilityLabel = screenRows[i][0];
        slider.tag = i;
        slider.frame = edgeRow ? CGRectMake(16, 36, w - 32, 36)
                               : CGRectMake(124, 8, w - 124 - 76, 36);
        [slider addTarget:self action:@selector(screenSliderChanged:)
            forControlEvents:UIControlEventValueChanged];
        [slider addTarget:self action:@selector(screenSliderReleased:)
            forControlEvents:UIControlEventTouchUpInside |
                            UIControlEventTouchUpOutside];
        UITapGestureRecognizer *doubleTap = [[UITapGestureRecognizer alloc]
            initWithTarget:self action:@selector(screenSliderDoubleTapped:)];
        doubleTap.numberOfTapsRequired = 2;
        doubleTap.cancelsTouchesInView = NO;
        [slider addGestureRecognizer:doubleTap];
        [row addSubview:slider];
        [self.screenSliders addObject:slider];
        UILabel *value = HSLabel(@"", 14, UIFontWeightMedium, HSTextSecondary());
        value.textAlignment = NSTextAlignmentRight;
        value.frame = edgeRow ? CGRectMake(w - 16 - 132, 8, 56, 22)
                              : CGRectMake(w - 70, 15, 54, 22);
        [row addSubview:value];
        [self.screenSliderValues addObject:value];
        if (edgeRow) {
            for (NSInteger b = 0; b < 2; b++) {
                UIButton *step = HSGhostButton(b == 0 ? @"−" : @"+", nil);
                step.tag = i * 2 + b;
                step.frame = CGRectMake(w - 16 - 68 + b * 36, 2, 32, 32);
                step.accessibilityLabel = [NSString stringWithFormat:
                    b == 0 ? NSLocalizedString(@"%@ 减少", nil)
                           : NSLocalizedString(@"%@ 增加", nil),
                    screenRows[i][0]];
                [step addTarget:self action:@selector(screenStepperTapped:)
                    forControlEvents:UIControlEventTouchUpInside];
                [row addSubview:step];
            }
        }
        [cardScreen addSubview:row];
        cy += rowH;
    }
    // Advanced intrusion switch + warning (spec §3.1/§3.2)
    self.screenIntrusionSwitch = HSSwitch(NO);
    [self.screenIntrusionSwitch addTarget:self
        action:@selector(screenIntrusionChanged:)
        forControlEvents:UIControlEventValueChanged];
    UIView *intrusionRow = HSRow(NSLocalizedString(@"侵入安全区（高级）", nil),
        NSLocalizedString(@"允许边距为负，内容伸进灵动岛/挖孔区域", nil),
        self.screenIntrusionSwitch);
    intrusionRow.frame = CGRectMake(0, cy, w, 52);
    HSLayoutRowControl(intrusionRow, w);
    [cardScreen addSubview:intrusionRow];
    cy += 52;
    self.screenWarningLabel = HSLabel(
        [NSString stringWithFormat:@"⚠ %@",
            NSLocalizedString(@"内容可能被灵动岛/挖孔遮挡", nil)],
        13, UIFontWeightSemibold, UIColor.systemOrangeColor);
    self.screenWarningLabel.numberOfLines = 2;
    self.screenWarningLabel.frame = CGRectMake(16, cy, w - 32, 34);
    self.screenWarningLabel.hidden = YES;
    [cardScreen addSubview:self.screenWarningLabel];
    cy += 34 + 2;
    // Immersive dock auto-fade switch (spec §5.3)
    self.screenAutoFadeSwitch = HSSwitch(YES);
    [self.screenAutoFadeSwitch addTarget:self
        action:@selector(screenAutoFadeChanged:)
        forControlEvents:UIControlEventValueChanged];
    UIView *fadeRow = HSRow(NSLocalizedString(@"沉浸时悬浮坞自动淡出", nil),
        NSLocalizedString(@"3 秒无操作淡至 18%，不完全消失", nil),
        self.screenAutoFadeSwitch);
    fadeRow.frame = CGRectMake(0, cy, w, 52);
    HSLayoutRowControl(fadeRow, w);
    [cardScreen addSubview:fadeRow];
    cy += 52 + 6;
    UIButton *screenReset = HSGhostButton(NSLocalizedString(@"恢复默认", nil),
                                          @"arrow.counterclockwise");
    screenReset.frame = CGRectMake(14, cy, w - 28, 46);
    [screenReset addTarget:self action:@selector(screenResetTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [cardScreen addSubview:screenReset];
    cy += 46 + 10;
    self.screenUndoButton = HSGhostButton(NSLocalizedString(@"撤销恢复", nil),
                                          @"arrow.uturn.backward");
    self.screenUndoButton.frame = CGRectMake(14, cy, w - 28, 46);
    self.screenUndoButton.hidden = YES;
    [self.screenUndoButton addTarget:self action:@selector(screenUndoTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [cardScreen addSubview:self.screenUndoButton];
    cy += 46 + 10;
    UIButton *applyAll = HSGhostButton(NSLocalizedString(@"应用到全部配置", nil),
                                       @"square.on.square");
    applyAll.frame = CGRectMake(14, cy, w - 28, 46);
    [applyAll addTarget:self action:@selector(screenApplyAllTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [cardScreen addSubview:applyAll];
    cy += 46 + 12;
    cardScreen.frame = CGRectMake(0, y, w, cy);
    y += cy + 22;

    // --- 手势 ---
    UILabel *title3 = HSSectionTitle(NSLocalizedString(@"手势", nil));
    title3.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:title3];
    y += 24;
    UIView *card3 = HSCardView();
    [content addSubview:card3];
    cy = 6;
    struct { NSString *title; NSString *sub; NSString *key; } switches3[] = {
        {NSLocalizedString(@"边缘轻点唤出", nil), NSLocalizedString(@"淡出/全隐时轻点停靠侧边缘", nil), kDockEdgeTap},
        {NSLocalizedString(@"双指轻点唤出", nil), NSLocalizedString(@"双指轻点任意处展开按键", nil), kDockTwoFinger},
        {NSLocalizedString(@"长按把手隐藏", nil), NSLocalizedString(@"长按星星 1.2 秒临时隐藏，边缘滑入唤回", nil), kDockLongPress},
    };
    for (NSInteger i = 0; i < 3; i++) {
        UISwitch *sw = HSSwitch([defaults boolForKey:switches3[i].key]);
        sw.tag = i;
        [sw addTarget:self action:@selector(gestureSwitchChanged:)
            forControlEvents:UIControlEventValueChanged];
        UIView *row = HSRow(switches3[i].title, switches3[i].sub, sw);
        row.frame = CGRectMake(0, cy, w, 52);
        HSLayoutRowControl(row, w);
        [card3 addSubview:row];
        cy += 52;
    }
    UIButton *permReset = HSGhostButton(NSLocalizedString(@"重置网页权限记忆", nil), @"lock.open");
    permReset.frame = CGRectMake(14, cy + 6, w - 28, 46);
    [permReset addTarget:self action:@selector(permissionResetTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [card3 addSubview:permReset];
    cy += 6 + 46 + 12;
    card3.frame = CGRectMake(0, y, w, cy);
    y += cy + 22;

    // --- 存储（当前配置） ---
    UILabel *title4 = HSSectionTitle(NSLocalizedString(@"存储 · 当前配置", nil));
    title4.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:title4];
    y += 24;
    UIView *card4 = HSCardView();
    [content addSubview:card4];
    cy = 12;
    self.storageLabel = HSLabel(NSLocalizedString(@"正在统计…", nil), 14, UIFontWeightRegular, HSTextSecondary());
    self.storageLabel.frame = CGRectMake(16, cy, w - 32, 40);
    [card4 addSubview:self.storageLabel];
    cy += 48;
    NSArray<NSArray<NSString *> *> *storageButtons = @[
        @[NSLocalizedString(@"清缓存（保留登录）", nil), @"clearCacheTapped"],
        @[NSLocalizedString(@"清全部网站数据", nil), @"clearAllTapped"],
        @[NSLocalizedString(@"导出配置备份包", nil), @"exportTapped"],
        @[NSLocalizedString(@"恢复上一版站点", nil), @"restoreTapped"],
    ];
    for (NSInteger i = 0; i < (NSInteger)storageButtons.count; i++) {
        UIButton *b = HSGhostButton(storageButtons[i][0], nil);
        b.frame = CGRectMake(14, cy, w - 28, 46);
        [b addTarget:self action:NSSelectorFromString(storageButtons[i][1])
            forControlEvents:UIControlEventTouchUpInside];
        [card4 addSubview:b];
        cy += 46 + 10;
    }
    cy += 2;
    card4.frame = CGRectMake(0, y, w, cy);
    y += cy + 22;

    // --- 局域网联机（试验性，v3.6） ---
    UILabel *titleLAN = HSSectionTitle(
        NSLocalizedString(@"局域网联机（试验性）", nil));
    titleLAN.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:titleLAN];
    y += 24;
    UIView *cardLAN = HSCardView();
    [content addSubview:cardLAN];
    {
        HSLANManager *lan = HSLANManager.sharedManager;
        NSString *lanStatus;
        if ([lan.state isEqualToString:@"hosting"]) {
            lanStatus = [NSString stringWithFormat:
                NSLocalizedString(@"已创建房间 · 配对码 %@ · 共 %lu 人", nil),
                lan.pairingCode ?: @"",
                (unsigned long)lan.peers.count];
        } else if ([lan.state isEqualToString:@"connected"]) {
            lanStatus = [NSString stringWithFormat:
                NSLocalizedString(@"已加入「%@」· 共 %lu 人", nil),
                lan.roomName ?: @"",
                (unsigned long)lan.peers.count];
        } else if ([lan.state isEqualToString:@"joining"]) {
            lanStatus = NSLocalizedString(@"正在加入房间…", nil);
        } else if (lan.reconnecting) {
            lanStatus = [NSString stringWithFormat:
                NSLocalizedString(@"与「%@」的连接已断开，正在自动重连…", nil),
                lan.roomName ?: @""];
        } else {
            lanStatus = NSLocalizedString(@"同一 Wi-Fi 多设备互联，网页可用 window.StarDockLAN 收发消息。", nil);
        }
        UILabel *lanHint = HSLabel(lanStatus, 13, UIFontWeightRegular,
                                   HSTextSecondary());
        lanHint.frame = CGRectMake(16, 12, w - 32, 40);
        [cardLAN addSubview:lanHint];
        UIButton *lanButton = HSPrimaryButton(
            NSLocalizedString(@"打开局域网联机（试验性）", nil),
            @"person.2.wave.2");
        lanButton.frame = CGRectMake(14, 58, w - 28, 50);
        [lanButton addTarget:self action:@selector(lanTapped)
            forControlEvents:UIControlEventTouchUpInside];
        [cardLAN addSubview:lanButton];
        cardLAN.frame = CGRectMake(0, y, w, 58 + 50 + 14);
        y += 58 + 50 + 14 + 22;
    }


    // --- 电脑推送接收（试验性，v3.7 DevPush） ---
    UILabel *titleDevPush = HSSectionTitle(
        NSLocalizedString(@"电脑推送接收（试验性）", nil));
    titleDevPush.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:titleDevPush];
    y += 24;
    UIView *cardDevPush = HSCardView();
    [content addSubview:cardDevPush];
    {
        self.devPushStatusLabel = HSLabel(@"", 13, UIFontWeightRegular,
                                          HSTextSecondary());
        self.devPushStatusLabel.frame = CGRectMake(16, 12, w - 32, 40);
        [cardDevPush addSubview:self.devPushStatusLabel];
        CGFloat dcy = 56;
        self.devPushEnabledSwitch =
            HSSwitch(HSDevPushManager.sharedManager.enabled);
        [self.devPushEnabledSwitch addTarget:self
            action:@selector(devPushEnabledChanged:)
            forControlEvents:UIControlEventValueChanged];
        UIView *enabledRow = HSRow(
            NSLocalizedString(@"接收服务", nil),
            NSLocalizedString(@"前台广播，电脑同 Wi-Fi 直接推送导入", nil),
            self.devPushEnabledSwitch);
        enabledRow.frame = CGRectMake(0, dcy, w, 52);
        HSLayoutRowControl(enabledRow, w);
        [cardDevPush addSubview:enabledRow];
        dcy += 52;
        self.devPushAutoSyncSwitch =
            HSSwitch(HSDevPushManager.sharedManager.autoSyncEnabled);
        [self.devPushAutoSyncSwitch addTarget:self
            action:@selector(devPushAutoSyncChanged:)
            forControlEvents:UIControlEventValueChanged];
        UIView *autoRow = HSRow(
            NSLocalizedString(@"热同步自动接收", nil),
            NSLocalizedString(@"已授权电脑+项目更新不再弹窗，自动刷新", nil),
            self.devPushAutoSyncSwitch);
        autoRow.frame = CGRectMake(0, dcy, w, 52);
        HSLayoutRowControl(autoRow, w);
        [cardDevPush addSubview:autoRow];
        dcy += 52 + 8;
        UIButton *devPushButton = HSPrimaryButton(
            NSLocalizedString(@"打开推送接收面板", nil),
            @"laptopcomputer.and.iphone");
        devPushButton.frame = CGRectMake(14, dcy, w - 28, 50);
        [devPushButton addTarget:self action:@selector(devPushTapped)
            forControlEvents:UIControlEventTouchUpInside];
        [cardDevPush addSubview:devPushButton];
        dcy += 50 + 14;
        cardDevPush.frame = CGRectMake(0, y, w, dcy);
        y += dcy + 22;
        [self refreshDevPushStatus];
    }

    // --- 操作日志 (v3.1 self-check) ---
    UILabel *titleLog = HSSectionTitle(NSLocalizedString(@"自检 · 操作日志", nil));
    titleLog.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:titleLog];
    y += 24;
    UIView *cardLog = HSCardView();
    [content addSubview:cardLog];
    UILabel *logHint = HSLabel(
        NSLocalizedString(@"记录最近操作：点了哪个按键、选择器选中/取消、导入成功或失败原因。出问题时打开这里截图，或一键复制发回来定位。", nil),
        13, UIFontWeightRegular, HSTextSecondary());
    logHint.frame = CGRectMake(16, 12, w - 32, 40);
    [cardLog addSubview:logHint];
    UIButton *logButton = HSPrimaryButton(NSLocalizedString(@"查看操作日志", nil), @"doc.text.magnifyingglass");
    logButton.frame = CGRectMake(14, 58, w - 28, 50);
    [logButton addTarget:self action:@selector(operationLogTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [cardLog addSubview:logButton];
    cardLog.frame = CGRectMake(0, y, w, 58 + 50 + 14);
    y += 58 + 50 + 14 + 22;

    // --- 关于 ---
    UILabel *title5 = HSSectionTitle(NSLocalizedString(@"关于", nil));
    title5.frame = CGRectMake(4, y, w - 8, 18);
    [content addSubview:title5];
    y += 24;
    UIView *card5 = HSCardView();
    [content addSubview:card5];
    NSString *version = NSBundle.mainBundle.infoDictionary[@"CFBundleShortVersionString"];
    UILabel *about = HSLabel([NSString stringWithFormat:
        NSLocalizedString(@"星坞 %@ · HTML 运行空壳\n当前配置「%@」\n星坞不预打包，导入即全解析；多开配置单独存储。\n液态玻璃说明：iOS 26+ 使用系统 UIGlassEffect 真折射材质；更旧系统为近似实现（模糊 + 高光），非系统真折射。\n开源借鉴：WebSpace（MIT）容器隔离经验、flutter_inappwebview fork（Apache-2.0）dataStore 工程细节，只借思路与兼容零件，出处见随包 README。\n也可试装 WebSpace 官方未签名 IPA 对照（在线站点多开隔离，但不能导入 ZIP 整站）：github.com/theoden8/webspace_app", nil),
        version, self.shell.currentProfile[@"name"]],
        13, UIFontWeightRegular, HSTextSecondary());
    CGSize aboutSize = [about sizeThatFits:CGSizeMake(w - 32, CGFLOAT_MAX)];
    about.frame = CGRectMake(16, 14, w - 32, aboutSize.height);
    [card5 addSubview:about];
    cy = 14 + aboutSize.height + 8;
    // Copyright + license notice: always visible, no hide toggle.
    UILabel *copyright = HSLabel([NSString stringWithFormat:@"%@\n%@",
        NSLocalizedString(@"Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock", nil),
        NSLocalizedString(@"个人自用免费（PolyForm Noncommercial）；商业使用需联系作者 xiaoyuzhou21 取得书面授权。", nil)],
        12, UIFontWeightRegular, HSTextSecondary());
    CGSize copyrightSize = [copyright sizeThatFits:
        CGSizeMake(w - 32, CGFLOAT_MAX)];
    copyright.frame = CGRectMake(16, cy, w - 32, copyrightSize.height);
    [card5 addSubview:copyright];
    cy += copyrightSize.height + 14;
    // v3.6.1: update check + GitHub links (native rows, real wiring;
    // links open in the system browser, install source is copied).
    self.updateCheckButton = HSPrimaryButton(
        NSLocalizedString(@"检查更新", nil), @"arrow.clockwise");
    self.updateCheckButton.frame = CGRectMake(14, cy, w - 28, 46);
    [self.updateCheckButton addTarget:self
        action:@selector(checkUpdateTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [card5 addSubview:self.updateCheckButton];
    cy += 46 + 10;
    NSArray<NSArray<NSString *> *> *linkButtons = @[
        @[NSLocalizedString(@"主仓库 GitHub", nil),
          @"chevron.left.forwardslash.chevron.right", @"githubRepoTapped"],
        @[NSLocalizedString(@"精选仓库（星坞精选内容）", nil),
          @"star.circle", @"gamesRepoTapped"],
        @[NSLocalizedString(@"国内镜像（打不开 GitHub 时）", nil),
          @"globe.asia.australia", @"mirrorRepoTapped"],
        @[NSLocalizedString(@"最新 Release（下载）", nil),
          @"arrow.down.circle", @"latestReleaseTapped"],
        @[NSLocalizedString(@"反馈问题（Issue）", nil),
          @"exclamationmark.bubble", @"githubIssuesTapped"],
        @[NSLocalizedString(@"复制安装源地址", nil),
          @"doc.on.doc", @"copyInstallSourceTapped"],
        @[NSLocalizedString(@"安装页", nil),
          @"safari", @"installPageTapped"],
        @[NSLocalizedString(@"Skill 中心", nil),
          @"sparkles", @"skillCenterTapped"],
        @[NSLocalizedString(@"星坞精选", nil),
          @"star.fill", @"catalogTapped"],
    ];
    for (NSArray<NSString *> *link in linkButtons) {
        UIButton *b = HSGhostButton(link[0], link[1]);
        b.frame = CGRectMake(14, cy, w - 28, 46);
        b.contentHorizontalAlignment =
            UIControlContentHorizontalAlignmentLeft;
        UIButtonConfiguration *linkCfg = b.configuration;
        linkCfg.contentInsets =
            NSDirectionalEdgeInsetsMake(0, 18, 0, 18);
        b.configuration = linkCfg;
        [b addTarget:self action:NSSelectorFromString(link[2])
            forControlEvents:UIControlEventTouchUpInside];
        [card5 addSubview:b];
        cy += 46 + 10;
    }
    UIButton *diag = HSGhostButton(NSLocalizedString(@"导出诊断日志", nil), @"doc.text");
    diag.frame = CGRectMake(14, cy, w - 28, 46);
    [diag addTarget:self action:@selector(diagnosticsTapped)
        forControlEvents:UIControlEventTouchUpInside];
    [card5 addSubview:diag];
    cy += 46 + 14;
    card5.frame = CGRectMake(0, y, w, cy);
    y += cy + 32;

    content.frame = CGRectMake(x, 0, w, y);
    self.scrollView.contentSize = CGSizeMake(self.view.bounds.size.width, y);
    [self refreshScreenControls];
    [self refreshPreview];
    [self refreshStorageLabel];
}
- (void)refreshPreview {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    NSInteger mode = [defaults integerForKey:kDockMode];
    self.modeCaption.text = mode == 0 ? NSLocalizedString(@"按键一直显示，不自动隐藏", nil)
                          : mode == 1 ? NSLocalizedString(@"静置后淡出贴边，轻点边缘唤出", nil)
                                      : NSLocalizedString(@"按键完全隐藏，从停靠侧边缘向内滑唤出", nil);
    self.opacityValue.text = [NSString stringWithFormat:@"%ld%%",
        (long)lround([defaults doubleForKey:kDockIdleOpacity] * 100)];
    self.zoomValue.text = [NSString stringWithFormat:@"%ld%%",
        (long)lround([defaults doubleForKey:kPageZoom] * 100)];
    BOOL left = [[defaults stringForKey:kDockSide] isEqualToString:@"left"];
    self.positionLabel.text = [NSString stringWithFormat:NSLocalizedString(@"%@ · %ld%% 高度", nil),
        left ? NSLocalizedString(@"左侧", nil) : NSLocalizedString(@"右侧", nil),
        (long)lround([defaults doubleForKey:kDockYRatio] * 100)];
    // Preview geometry.
    NSInteger size = [defaults integerForKey:kDockSize];
    CGFloat d = size == 0 ? 34 : (size == 2 ? 46 : 40);
    CGFloat frameW = self.previewFrame.bounds.size.width;
    CGFloat frameH = self.previewFrame.bounds.size.height;
    CGFloat ratio = [defaults doubleForKey:kDockYRatio];
    CGFloat centerY = MAX(d / 2 + 6, MIN(frameH - d / 2 - 6, ratio * frameH));
    CGFloat handleX = left ? 8 : frameW - 8 - d;
    self.previewHandle.frame = CGRectMake(handleX, centerY - d / 2, d, d);
    self.previewHandle.layer.cornerRadius = d / 2;
    HSGlassSurfaceView *previewGlass = [self.previewHandle viewWithTag:9101];
    if ([previewGlass isKindOfClass:HSGlassSurfaceView.class]) {
        previewGlass.glassRadius = d / 2;
    }
    UIImageView *star = [self.previewHandle viewWithTag:399];
    CGFloat starSize = d * 0.62;
    star.frame = CGRectMake((d - starSize) / 2, (d - starSize) / 2, starSize, starSize);
    self.previewHandle.alpha = self.previewExpanded ? 0
        : (mode == 2 ? 0.18 : (mode == 1 ? [defaults doubleForKey:kDockIdleOpacity] : 1));
    self.previewHandle.hidden = self.previewExpanded;
    CGFloat capsuleW = size == 0 ? 38 : (size == 2 ? 48 : 43);
    CGFloat capsuleH = 112;
    CGFloat capsuleX = left ? 8 : frameW - 8 - capsuleW;
    CGFloat capsuleY = MAX(6, MIN(frameH - 6 - capsuleH, centerY - capsuleH / 2));
    self.previewCapsule.frame = CGRectMake(capsuleX, capsuleY, capsuleW, capsuleH);
    self.previewCapsule.layer.cornerRadius = capsuleW / 2;
    self.previewCapsule.hidden = !self.previewExpanded;
    for (NSInteger i = 0; i < 7; i++) {
        UIView *icon = [self.previewCapsule viewWithTag:400 + i];
        icon.frame = CGRectMake(0, 3 + i * 15, capsuleW, 15);
    }
}
- (void)previewTapped {
    self.previewExpanded = !self.previewExpanded;
    [UIView animateWithDuration:0.25 animations:^{ [self refreshPreview]; }];
}
- (void)refreshStorageLabel {
    NSDictionary *current = self.shell.currentProfile;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        NSDictionary *stats = [self.shell directoryStatsForProfileID:current[@"id"]];
        dispatch_async(dispatch_get_main_queue(), ^{
            self.storageLabel.text = [NSString stringWithFormat:
                NSLocalizedString(@"「%@」站点文件 %@ · %lld 个文件\n手机剩余空间 %@", nil),
                current[@"name"],
                HSByteString([stats[@"bytes"] unsignedLongLongValue]),
                [stats[@"count"] longLongValue],
                HSByteString(HSFreeDiskBytes())];
        });
    });
}
- (void)modeChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    [NSUserDefaults.standardUserDefaults setInteger:seg.selectedSegmentIndex
                                             forKey:kDockMode];
    [self.shell applyDockSettings];
    [self refreshPreview];
    if (seg.selectedSegmentIndex == DockModeHidden) {
        // Teach: flash edge light when settings closes.
        [self.shell markPendingTeachLight];
        [self.shell showToast:NSLocalizedString(@"完全隐藏：关闭设置后看边缘薄荷光线，从该侧向内滑唤出", nil)];
    }
}
- (void)sizeChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    [NSUserDefaults.standardUserDefaults setInteger:seg.selectedSegmentIndex
                                             forKey:kDockSize];
    [self.shell applyDockSettings];
    [self refreshPreview];
}
- (void)opacityChanged:(UISlider *)slider {
    [NSUserDefaults.standardUserDefaults setDouble:slider.value
                                            forKey:kDockIdleOpacity];
    [self.shell applyDockSettings];
    [self refreshPreview];
}
- (void)resetPositionTapped {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    [defaults setObject:@"right" forKey:kDockSide];
    [defaults setDouble:0.72 forKey:kDockYRatio];
    [self.shell applyDockSettings];
    [self refreshPreview];
    [self.shell showToast:NSLocalizedString(@"按键位置已重置到右侧 72% 高度", nil) success:YES];
}
#pragma mark Screen adaptation (v3.5)
- (NSArray<NSString *> *)screenSliderKeys {
    return @[@"insetTop", @"insetBottom", @"insetLeft", @"insetRight",
             @"dockEdge", @"maxWidth"];
}
- (NSDictionary *)editingScreenConfig {
    return [self.shell effectiveScreenSettingsForLandscape:
        self.screenEditingLandscape];
}
- (void)refreshScreenControls {
    NSDictionary *cfg = [self editingScreenConfig];
    NSInteger mode = [cfg[@"mode"] integerValue];
    BOOL allow = [cfg[@"allowIntrusion"] boolValue];
    self.screenModeSeg.selectedSegmentIndex = mode;
    self.screenCaption.text = mode == ScreenModeImmersive
        ? NSLocalizedString(@"全屏沉浸：铺满整屏，状态栏与底部横条自动隐藏", nil)
        : mode == ScreenModeFullStatus
        ? NSLocalizedString(@"全屏+状态栏：铺满整屏，保留时间电量", nil)
        : NSLocalizedString(@"安全区：网页避开灵动岛、刘海与底部横条", nil);
    self.screenOrientSeg.selectedSegmentIndex =
        self.screenEditingLandscape ? 1 : 0;
    self.screenOrientCaption.text = [NSString stringWithFormat:
        NSLocalizedString(@"「%@」· %@ · 每个配置独立保存", nil),
        self.shell.currentProfile[@"name"] ?: @"",
        self.screenEditingLandscape ? NSLocalizedString(@"横屏", nil)
                                     : NSLocalizedString(@"竖屏", nil)];
    self.screenIntrusionSwitch.on = allow;
    self.screenAutoFadeSwitch.on = [cfg[@"dockAutoFade"] boolValue];
    NSArray<NSString *> *keys = [self screenSliderKeys];
    BOOL anyNegative = NO;
    for (NSInteger i = 0; i < (NSInteger)keys.count; i++) {
        CGFloat v = [cfg[keys[i]] doubleValue];
        UISlider *slider = self.screenSliders[i];
        if (i < 4) slider.minimumValue = allow ? (i < 2 ? -32 : -24) : 0;
        slider.value = v;
        BOOL negative = i < 4 && v < 0;
        anyNegative = anyNegative || negative;
        slider.minimumTrackTintColor = negative
            ? UIColor.systemOrangeColor : HSMintDeep();
        self.screenSliderValues[i].text = (i == 5 && v >= 1600)
            ? NSLocalizedString(@"不限", nil)
            : [NSString stringWithFormat:@"%ld", (long)lround(v)];
        self.screenSliderValues[i].textColor = negative
            ? UIColor.systemOrangeColor : HSTextSecondary();
        slider.accessibilityValue = [NSString stringWithFormat:
            NSLocalizedString(@"%ld 点", nil), (long)lround(v)];
    }
    self.screenWarningLabel.hidden = !anyNegative;
    // Preview geometry, scaled from the real screen (portrait phone
    // outline; landscape values still preview proportionally).
    CGRect phone = self.screenPreviewPhone.bounds;
    CGSize screen = self.shell.view.bounds.size;
    CGFloat sx = screen.width > 0 ? phone.size.width / screen.width : 0.2;
    CGFloat sy = screen.height > 0 ? phone.size.height / screen.height : 0.2;
    UIEdgeInsets safe = self.shell.view.safeAreaInsets;
    CGFloat baseTop = mode == ScreenModeSafe ? safe.top : 0;
    CGFloat baseBottom = mode == ScreenModeSafe ? safe.bottom : 0;
    CGFloat baseLeft = mode == ScreenModeSafe ? safe.left : 0;
    CGFloat baseRight = mode == ScreenModeSafe ? safe.right : 0;
    CGFloat webX = (baseLeft + [cfg[@"insetLeft"] doubleValue]) * sx;
    CGFloat webY = (baseTop + [cfg[@"insetTop"] doubleValue]) * sy;
    CGFloat webW = phone.size.width - webX -
        (baseRight + [cfg[@"insetRight"] doubleValue]) * sx;
    CGFloat webH = phone.size.height - webY -
        (baseBottom + [cfg[@"insetBottom"] doubleValue]) * sy;
    self.screenPreviewWeb.frame = CGRectMake(webX, webY,
                                             MAX(8, webW), MAX(8, webH));
    self.screenPreviewHome.alpha = mode == ScreenModeImmersive ? 0.25 : 1;
    BOOL dockLeft = [[NSUserDefaults.standardUserDefaults stringForKey:kDockSide]
        isEqualToString:@"left"];
    CGFloat dockGap = [cfg[@"dockEdge"] doubleValue] * sx;
    CGFloat dockD = 14;
    self.screenPreviewDock.frame = CGRectMake(
        dockLeft ? baseLeft * sx + dockGap
                 : phone.size.width - baseRight * sx - dockGap - dockD,
        phone.size.height * 0.66, dockD, dockD);
    NSString *modeName = mode == ScreenModeImmersive
        ? NSLocalizedString(@"全屏沉浸", nil)
        : mode == ScreenModeFullStatus
        ? NSLocalizedString(@"全屏+状态栏", nil)
        : NSLocalizedString(@"安全区", nil);
    self.screenPreviewCaption.text = [NSString stringWithFormat:
        NSLocalizedString(@"当前：%@ · 上 %ld · 下 %ld · 左 %ld · 右 %ld", nil),
        modeName, (long)lround([cfg[@"insetTop"] doubleValue]),
        (long)lround([cfg[@"insetBottom"] doubleValue]),
        (long)lround([cfg[@"insetLeft"] doubleValue]),
        (long)lround([cfg[@"insetRight"] doubleValue])];
}
- (void)saveScreenConfig:(NSDictionary *)cfg animated:(BOOL)animated {
    [self.shell saveScreenSettings:cfg
                      forLandscape:self.screenEditingLandscape];
    [self.shell applyScreenSettingsAnimated:animated];
    [self refreshScreenControls];
}
- (void)screenModeChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    NSMutableDictionary *cfg = [[self editingScreenConfig] mutableCopy];
    cfg[@"mode"] = @(seg.selectedSegmentIndex);
    [self saveScreenConfig:cfg animated:YES];
    if (seg.selectedSegmentIndex == ScreenModeImmersive &&
        ![NSUserDefaults.standardUserDefaults
            boolForKey:kScreenImmersiveHintShown]) {
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"全屏沉浸", nil)
            message:NSLocalizedString(@"顶部内容可能被灵动岛遮挡。退出沉浸：从底部边缘上滑、系统手势，或展开悬浮坞点「退出沉浸」按钮。", nil)
            preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"知道了", nil)
            style:UIAlertActionStyleDefault handler:nil]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"不再提示", nil)
            style:UIAlertActionStyleDefault handler:^(UIAlertAction *a) {
                [NSUserDefaults.standardUserDefaults
                    setBool:YES forKey:kScreenImmersiveHintShown];
            }]];
        [self presentViewController:alert animated:YES completion:nil];
    }
}
- (void)screenOrientChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    self.screenEditingLandscape = seg.selectedSegmentIndex == 1;
    [self refreshScreenControls];
}
- (void)screenSliderChanged:(UISlider *)slider {
    CGFloat step = slider.tag == 5 ? 20 : 1;
    CGFloat v = lround(slider.value / step) * step;
    slider.value = v;
    NSMutableDictionary *cfg = [[self editingScreenConfig] mutableCopy];
    cfg[[self screenSliderKeys][slider.tag]] = @(v);
    [self saveScreenConfig:cfg animated:NO]; // live, no reload
}
- (void)screenSliderReleased:(UISlider *)slider {
    if (slider.tag >= 4) return;
    // Magnetic snap on release (threshold 3): 0/±8/±16 (+32 top/bottom).
    NSArray<NSNumber *> *points = slider.tag < 2
        ? @[@-16, @-8, @0, @8, @16, @32] : @[@-16, @-8, @0, @8, @16];
    for (NSNumber *point in points) {
        if (fabs(slider.value - point.doubleValue) <= 3 &&
            slider.value != point.doubleValue) {
            slider.value = point.floatValue;
            [self screenSliderChanged:slider];
            break;
        }
    }
}
- (void)screenSliderDoubleTapped:(UITapGestureRecognizer *)g {
    UISlider *slider = (UISlider *)g.view;
    if (slider.tag >= 4) return;
    slider.value = 0;
    [self screenSliderChanged:slider];
}
- (void)screenStepperTapped:(UIButton *)button {
    NSInteger index = button.tag / 2;
    CGFloat delta = button.tag % 2 == 0 ? -1 : 1;
    NSMutableDictionary *cfg = [[self editingScreenConfig] mutableCopy];
    NSString *key = [self screenSliderKeys][index];
    cfg[key] = @([cfg[key] doubleValue] + delta);
    [self saveScreenConfig:cfg animated:NO];
}
- (void)screenIntrusionChanged:(UISwitch *)sw {
    NSMutableDictionary *cfg = [[self editingScreenConfig] mutableCopy];
    cfg[@"allowIntrusion"] = @(sw.on);
    [self saveScreenConfig:cfg animated:NO];
    if (!sw.on) {
        // Sanitizer clamped negatives back to 0 (spec §3.1).
        [self.shell showToast:
            NSLocalizedString(@"已关闭侵入安全区，负边距已回到 0", nil)];
    }
}
- (void)screenAutoFadeChanged:(UISwitch *)sw {
    NSMutableDictionary *cfg = [[self editingScreenConfig] mutableCopy];
    cfg[@"dockAutoFade"] = @(sw.on);
    [self saveScreenConfig:cfg animated:NO];
}
- (void)screenResetTapped {
    self.screenUndoConfig = [self editingScreenConfig];
    NSMutableDictionary *cfg = [@{@"mode": @0, @"allowIntrusion": @NO,
        @"dockAutoFade": @YES, @"insetTop": @0, @"insetBottom": @0,
        @"insetLeft": @0, @"insetRight": @0, @"dockEdge": @12,
        @"maxWidth": @1100} mutableCopy];
    [self saveScreenConfig:cfg animated:YES];
    self.screenUndoButton.hidden = NO;
    [self.shell showToast:NSLocalizedString(@"已恢复默认屏幕适配", nil)
                  success:YES];
    __weak typeof(self) weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(5 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        weakSelf.screenUndoButton.hidden = YES;
        weakSelf.screenUndoConfig = nil;
    });
}
- (void)screenUndoTapped {
    if (!self.screenUndoConfig) return;
    [self saveScreenConfig:self.screenUndoConfig animated:YES];
    self.screenUndoButton.hidden = YES;
    self.screenUndoConfig = nil;
}
- (void)screenApplyAllTapped {
    [self.shell applyScreenSettingsToAllProfiles];
    [self refreshScreenControls];
    [self.shell showToast:NSLocalizedString(@"已应用到全部配置", nil)
                  success:YES];
}
- (void)desktopUAChanged:(UISwitch *)sw {
    [NSUserDefaults.standardUserDefaults setBool:sw.on forKey:kDesktopUA];
    [self.shell applyDesktopUA];
}
- (void)keepAwakeChanged:(UISwitch *)sw {
    [NSUserDefaults.standardUserDefaults setBool:sw.on forKey:kKeepAwake];
    [self.shell applyIdleTimerState]; // ORs page keepAwake (v3.12)
}
- (void)allowHTTPChanged:(UISwitch *)sw {
    [NSUserDefaults.standardUserDefaults setBool:sw.on forKey:kAllowHTTP];
}
- (void)spaChanged:(UISwitch *)sw {
    [NSUserDefaults.standardUserDefaults setBool:sw.on forKey:kSPAFallback];
    [self.shell applySchemeSettings];
    [self.shell showToast:NSLocalizedString(@"路由回退设置已生效", nil) success:YES];
}
- (void)coiChanged:(UISwitch *)sw {
    [NSUserDefaults.standardUserDefaults setBool:sw.on forKey:kCrossOriginIsolation];
    [self.shell applySchemeSettings];
    [self.shell showToast:NSLocalizedString(@"跨源隔离设置已生效，刷新页面后应用", nil) success:YES];
}
- (void)orientationChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    [NSUserDefaults.standardUserDefaults setInteger:seg.selectedSegmentIndex
                                             forKey:kOrientationMode];
    [self.shell applyOrientationLock];
}
- (void)zoomChanged:(UISlider *)slider {
    [self.shell applyPageZoom:slider.value];
    [self refreshPreview];
}
- (void)glassQualityChanged:(UISegmentedControl *)seg {
    [NSUserDefaults.standardUserDefaults setInteger:seg.selectedSegmentIndex
                                             forKey:kGlassQuality];
    HSFeedbackSelection();
    // Live-apply to every glass surface (dock, cards, sheets).
    [NSNotificationCenter.defaultCenter
        postNotificationName:HSGlassQualityChangedNotification object:nil];
    [self.shell showToast:NSLocalizedString(@"玻璃效果已更新", nil) success:YES];
}
- (void)perfGlobalChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    [NSUserDefaults.standardUserDefaults
        setInteger:seg.selectedSegmentIndex forKey:kPerfMode];
    // Explicit switch applies immediately (thermal floor aside).
    HSPerfSelectionDidChange(@"user");
    [self refreshPerfStatus];
    [self.shell showToast:[NSString stringWithFormat:
        NSLocalizedString(@"已切换到%@", nil),
        HSPerfModeName(seg.selectedSegmentIndex)] success:YES];
}
- (void)perfProfileChanged:(UISegmentedControl *)seg {
    HSFeedbackSelection();
    NSInteger mode = seg.selectedSegmentIndex == 0
        ? -1 : seg.selectedSegmentIndex - 1;
    [self.shell setPerfModeOverrideForCurrentProfile:mode];
    [self refreshPerfStatus];
    [self.shell showToast:mode < 0
        ? NSLocalizedString(@"当前配置跟随全局模式", nil)
        : [NSString stringWithFormat:
              NSLocalizedString(@"当前配置已切换到%@", nil),
              HSPerfModeName(mode)] success:YES];
}
- (void)refreshPerfStatus {
    if (!self.perfStatusLabel) return;
    if (self.perfGlobalSeg)
        self.perfGlobalSeg.selectedSegmentIndex = HSPerfGlobalMode();
    if (self.perfProfileSeg) {
        NSInteger override =
            [self.shell perfModeOverrideForCurrentProfile];
        self.perfProfileSeg.selectedSegmentIndex =
            override < 0 ? 0 : override + 1;
    }
    NSInteger selected = HSPerfSelectedMode();
    NSInteger effective = HSPerfEffectiveMode();
    NSString *text;
    if (effective == selected) {
        text = [NSString stringWithFormat:
            NSLocalizedString(@"当前生效：%@ · 设备温度%@", nil),
            HSPerfModeName(effective), HSPerfThermalName()];
    } else if (NSProcessInfo.processInfo.isLowPowerModeEnabled &&
               HSPerfThermalLevel() < HSThermalSerious) {
        text = [NSString stringWithFormat:
            NSLocalizedString(@"当前生效：%@（所选%@，低电量模式限制中，关闭后自动恢复）· 设备温度%@", nil),
            HSPerfModeName(effective), HSPerfModeName(selected),
            HSPerfThermalName()];
    } else {
        text = [NSString stringWithFormat:
            NSLocalizedString(@"当前生效：%@（所选%@，智能温控降档中，降温后自动恢复）· 设备温度%@", nil),
            HSPerfModeName(effective), HSPerfModeName(selected),
            HSPerfThermalName()];
    }
    self.perfStatusLabel.text = text;
    self.perfStatusLabel.accessibilityLabel = text;
}
- (void)gestureSwitchChanged:(UISwitch *)sw {
    NSArray<NSString *> *keys = @[kDockEdgeTap, kDockTwoFinger, kDockLongPress];
    [NSUserDefaults.standardUserDefaults setBool:sw.on forKey:keys[sw.tag]];
    [self.shell applyDockSettings];
}
- (void)permissionResetTapped { [self.shell resetPermissionMemory]; }
- (void)clearCacheTapped {
    [self.shell clearCacheForProfile:self.shell.currentProfile allData:NO
                          completion:nil];
}
- (void)clearAllTapped {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"清除全部网站数据？", nil)
                         message:NSLocalizedString(@"当前配置的 localStorage、cookie、缓存都会清掉，登录状态会退出。站点文件保留。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"取消", nil)
                                              style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"清除", nil)
                                              style:UIAlertActionStyleDestructive
                                            handler:^(UIAlertAction *a) {
        [self.shell clearCacheForProfile:self.shell.currentProfile allData:YES
                              completion:nil];
    }]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)exportTapped {
    [self.shell exportProfile:self.shell.currentProfile fromViewController:self];
}
- (void)restoreTapped {
    if (![self.shell profileHasBackup:self.shell.currentProfileID]) {
        [self.shell showToast:NSLocalizedString(@"还没有上一版可恢复（覆盖导入后会自动保留）", nil)];
        return;
    }
    [self.shell restoreBackupForProfile:self.shell.currentProfile];
    [self refreshStorageLabel];
}
- (void)refreshDevPushStatus {
    if (!self.devPushStatusLabel) return;
    HSDevPushManager *manager = HSDevPushManager.sharedManager;
    self.devPushEnabledSwitch.on = manager.enabled;
    self.devPushAutoSyncSwitch.on = manager.autoSyncEnabled;
    if (!manager.enabled) {
        self.devPushStatusLabel.text = NSLocalizedString(@"接收服务已关闭。打开后电脑可在同一 Wi-Fi 推送，或扫码导入。", nil);
    } else if (manager.running) {
        self.devPushStatusLabel.text = [NSString stringWithFormat:
            NSLocalizedString(@"正在等待电脑推送 · 本机 %@\n搜不到时在电脑填手动地址 %@", nil),
            manager.deviceName,
            manager.manualAddress
                ?: NSLocalizedString(@"（未连 Wi-Fi）", nil)];
    } else {
        self.devPushStatusLabel.text = manager.lastError.length
            ? manager.lastError
            : NSLocalizedString(@"接收服务未运行，请检查本地网络权限与 Wi-Fi。", nil);
    }
}
- (void)devPushEnabledChanged:(UISwitch *)sender {
    HSDevPushManager.sharedManager.enabled = sender.on;
    HSLog(NSLocalizedString(@"DevPush 接收服务%@", nil),
          sender.on ? NSLocalizedString(@"已开启", nil)
                    : NSLocalizedString(@"已关闭", nil));
    [self refreshDevPushStatus];
}
- (void)devPushAutoSyncChanged:(UISwitch *)sender {
    HSDevPushManager.sharedManager.autoSyncEnabled = sender.on;
    [self refreshDevPushStatus];
}
- (void)devPushTapped {
    HSDevPushViewController *panel = [[HSDevPushViewController alloc] init];
    panel.showsCloseButton = NO;
    [self.navigationController pushViewController:panel animated:YES];
}
- (void)lanTapped {
    if (![self.shell checkPackagePermissionWithAlert:@"lan"]) return;
    HSLANViewController *lan = [[HSLANViewController alloc] init];
    lan.showsCloseButton = NO;
    [self.navigationController pushViewController:lan animated:YES];
}
- (void)operationLogTapped {
    HSLog(NSLocalizedString(@"打开操作日志页", nil));
    LogViewController *log = [[LogViewController alloc] init];
    log.shell = self.shell;
    [self.navigationController pushViewController:log animated:YES];
}
- (void)diagnosticsTapped {
    NSString *path = [DocumentsDirectory()
        stringByAppendingPathComponent:@"HTMLShell-diagnostics.log"];
    if (![NSFileManager.defaultManager fileExistsAtPath:path]) {
        [NSLocalizedString(@"(暂无日志)\n", nil) writeToFile:path atomically:YES
                           encoding:NSUTF8StringEncoding error:nil];
    }
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:@[[NSURL fileURLWithPath:path]]
        applicationActivities:nil];
    share.popoverPresentationController.sourceView = self.view;
    share.popoverPresentationController.sourceRect =
        CGRectMake(self.view.bounds.size.width / 2, self.view.bounds.size.height / 2, 1, 1);
    [self presentViewController:share animated:YES completion:nil];
}

#pragma mark GitHub links + update check (v3.6.1)

- (void)openSettingsLink:(NSString *)urlString {
    HSLog(@"open link %@", urlString);
    __weak typeof(self) weakSelf = self;
    HSOpenExternalURLString(urlString, ^(BOOL ok) {
        if (ok) return;
        dispatch_async(dispatch_get_main_queue(), ^{
            __strong typeof(weakSelf) self2 = weakSelf;
            if (!self2 || !self2.view.window) return;
            UIAlertController *alert = [UIAlertController
                alertControllerWithTitle:NSLocalizedString(@"没有能打开这个链接的 App", nil)
                                 message:urlString
                          preferredStyle:UIAlertControllerStyleAlert];
            [alert addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"好", nil)
                          style:UIAlertActionStyleDefault handler:nil]];
            [self2 presentViewController:alert animated:YES completion:nil];
        });
    });
}
- (void)githubRepoTapped { [self openSettingsLink:kHSGitHubRepoURL]; }
- (void)gamesRepoTapped { [self openSettingsLink:kHSGamesRepoURL]; }
- (void)mirrorRepoTapped { [self openSettingsLink:kHSMirrorReadmeURL]; }
- (void)latestReleaseTapped {
    [self openSettingsLink:kHSGitHubLatestReleaseURL];
}
- (void)githubIssuesTapped { [self openSettingsLink:kHSGitHubIssuesURL]; }
- (void)installPageTapped { [self openSettingsLink:kHSInstallPageURL]; }
- (void)skillCenterTapped {
    [HSSkillCenter presentFromViewController:self highlightSkillID:nil];
}
- (void)catalogTapped { [self.shell presentCatalog]; }
- (void)copyInstallSourceTapped {
    UIPasteboard.generalPasteboard.string = kHSInstallSourceURL;
    HSLog(@"install source URL copied");
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"安装源地址已复制", nil)
                         message:kHSInstallSourceURL
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"好", nil)
                  style:UIAlertActionStyleDefault handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)checkUpdateTapped {
    UIButton *button = self.updateCheckButton;
    button.enabled = NO;
    UIButtonConfiguration *cfg = button.configuration;
    cfg.title = NSLocalizedString(@"正在检查更新…", nil);
    button.configuration = cfg;
    __weak typeof(self) weakSelf = self;
    void (^restore)(void) = ^{
        __strong typeof(weakSelf) self2 = weakSelf;
        if (!self2) return;
        UIButtonConfiguration *done = self2.updateCheckButton.configuration;
        done.title = NSLocalizedString(@"检查更新", nil);
        self2.updateCheckButton.configuration = done;
        self2.updateCheckButton.enabled = YES;
    };
    if (!self.shell) { restore(); return; }
    [self.shell checkForUpdateManual:YES completion:restore];
}
@end

#pragma mark - Operation log / paste import (v3.1)

@implementation LogViewController {
    UITextView *_textView;
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    HSInstallGradientBackground(self.view); // v3.3 design gradient
    self.title = NSLocalizedString(@"操作日志", nil);
    // One-tap copy/share back to an AI: standardised handoff
    // report (machine-readable block + log tail), not raw text.
    self.navigationItem.rightBarButtonItems = @[
        [[UIBarButtonItem alloc]
            initWithTitle:NSLocalizedString(@"复制回传AI", nil)
                    style:UIBarButtonItemStyleDone
                   target:self action:@selector(copyTapped)],
        [[UIBarButtonItem alloc]
            initWithTitle:NSLocalizedString(@"分享日志", nil)
                    style:UIBarButtonItemStylePlain
                   target:self action:@selector(shareTapped)],
    ];
    UIView *logGlass = [[UIView alloc] initWithFrame:self.view.bounds];
    logGlass.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                UIViewAutoresizingFlexibleHeight;
    logGlass.userInteractionEnabled = NO;
    HSInstallGlassBackground(logGlass, 0, UIBlurEffectStyleSystemMaterial);
    [self.view addSubview:logGlass];
    _textView = [[UITextView alloc] initWithFrame:self.view.bounds];
    _textView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                 UIViewAutoresizingFlexibleHeight;
    _textView.editable = NO;
    _textView.backgroundColor = UIColor.clearColor;
    _textView.textColor = HSTextPrimary();
    _textView.font = [UIFont monospacedSystemFontOfSize:13
                                                weight:UIFontWeightRegular];
    _textView.textContainerInset = UIEdgeInsetsMake(20, 20, 40, 20); // v3.3 margins
    [self.view addSubview:_textView];
    [self refresh];
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    [self refresh];
}
- (void)refresh {
    NSString *version = NSBundle.mainBundle.infoDictionary[@"CFBundleShortVersionString"];
    _textView.text = [NSString stringWithFormat:
        NSLocalizedString(@"星坞 %@ 操作日志（最近在最下面）\n%@", nil),
        version ?: @"?", HSRecentLogText()];
    [_textView scrollRangeToVisible:NSMakeRange(_textView.text.length, 0)];
}
- (NSString *)devReportText {
    NSDictionary *profile = self.shell.currentProfile;
    NSString *entry = profile[@"pkgEntry"] ?: profile[@"entry"]
        ?: @"index.html";
    return HSDevReportText(profile[@"name"], entry);
}
- (void)copyTapped {
    UIPasteboard.generalPasteboard.string = [self devReportText];
    HSLog(NSLocalizedString(@"操作日志已一键复制", nil));
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"已复制", nil)
                         message:NSLocalizedString(@"开发日志已复制，粘贴给 AI 就能接续定位。", nil)
                  preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"好", nil)
                                              style:UIAlertActionStyleDefault
                                            handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}
- (void)shareTapped {
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:@[[self devReportText]]
        applicationActivities:nil];
    share.popoverPresentationController.sourceView = self.view;
    share.popoverPresentationController.sourceRect =
        CGRectMake(self.view.bounds.size.width / 2,
                   self.view.bounds.size.height / 2, 1, 1);
    HSLog(NSLocalizedString(@"开发日志已分享回传", nil));
    [self presentViewController:share animated:YES completion:nil];
}
@end

@implementation PasteImportViewController {
    UITextView *_textView;
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    HSInstallGradientBackground(self.view); // v3.3 design gradient
    self.title = NSLocalizedString(@"粘贴 HTML 代码", nil);
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"取消", nil) style:UIBarButtonItemStylePlain
               target:self action:@selector(cancelTapped)];
    self.navigationItem.rightBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"存为 index.html 并打开", nil) style:UIBarButtonItemStyleDone
               target:self action:@selector(importTapped)];
    UILabel *hint = HSLabel(
        NSLocalizedString(@"把完整 HTML 代码粘贴到下面，导入后存为目标配置的 index.html 并立即加载。这是不用文件选择器的兜底入口。", nil),
        13, UIFontWeightRegular, HSTextSecondary());
    hint.frame = CGRectMake(20, 16, self.view.bounds.size.width - 40, 40);
    hint.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [self.view addSubview:hint];
    _textView = [[UITextView alloc] initWithFrame:
        CGRectMake(16, 64, self.view.bounds.size.width - 32,
                   self.view.bounds.size.height - 96)];
    _textView.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                                 UIViewAutoresizingFlexibleHeight;
    _textView.backgroundColor = HSCardStrong();
    _textView.textColor = HSTextPrimary();
    _textView.tintColor = HSMint();
    _textView.layer.cornerCurve = kCACornerCurveContinuous;
    _textView.font = [UIFont monospacedSystemFontOfSize:13
                                                weight:UIFontWeightRegular];
    _textView.layer.cornerRadius = 18; // v3.3 key radius
    _textView.layer.borderWidth = 0.8;
    _textView.layer.borderColor = HSGlassBorder().CGColor;
    _textView.autocapitalizationType = UITextAutocapitalizationTypeNone;
    _textView.autocorrectionType = UITextAutocorrectionTypeNo;
    NSString *clip = UIPasteboard.generalPasteboard.string ?: @"";
    if (clip.length <= 2000000) {
        NSString *lower = clip.lowercaseString;
        if ([lower containsString:@"<html"] || [lower containsString:@"<!doctype"] ||
            [lower containsString:@"<body"] || [lower containsString:@"<div"]) {
            _textView.text = clip;
        }
    }
    [self.view addSubview:_textView];
}
- (void)viewDidAppear:(BOOL)animated {
    [super viewDidAppear:animated];
    if (!_textView.text.length) [_textView becomeFirstResponder];
}
- (void)cancelTapped {
    HSLog(NSLocalizedString(@"粘贴 HTML 导入：用户取消", nil));
    [self dismissViewControllerAnimated:YES completion:nil];
}
- (void)importTapped {
    if (_textView.text.length > 2000000) {
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"代码太长了", nil)
                             message:NSLocalizedString(@"粘贴的 HTML 超过 200 万字符。请把站点打成 .zip / .stardock 文件再导入。", nil)
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"好", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:nil]];
        [self presentViewController:alert animated:YES completion:nil];
        return;
    }
    NSString *html = [_textView.text
        stringByTrimmingCharactersInSet:
            NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!html.length) {
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:NSLocalizedString(@"还没有代码", nil)
                             message:NSLocalizedString(@"先把 HTML 代码粘贴进来，再点导入。", nil)
                      preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction actionWithTitle:NSLocalizedString(@"好", nil)
                                                  style:UIAlertActionStyleDefault
                                                handler:nil]];
        [self presentViewController:alert animated:YES completion:nil];
        return;
    }
    void (^onImport)(NSString *) = self.onImport;
    [self dismissViewControllerAnimated:YES completion:^{
        if (onImport) onImport(html);
    }];
}
@end

#pragma mark - Tools

@implementation ToolsViewController
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor = HSBgBase();
    HSInstallGradientBackground(self.view); // v3.3 design gradient
    HSApplyMaxContentSize(self.view);
    self.title = NSLocalizedString(@"工具", nil);
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"关闭", nil) style:UIBarButtonItemStylePlain
               target:self action:@selector(closeTapped)];
    UIScrollView *scroll = [[UIScrollView alloc] initWithFrame:self.view.bounds];
    scroll.autoresizingMask = UIViewAutoresizingFlexibleWidth |
                              UIViewAutoresizingFlexibleHeight;
    [self.view addSubview:scroll];
    CGFloat w = MIN(self.view.bounds.size.width - 40, 560);
    CGFloat x = (self.view.bounds.size.width - w) / 2;
    CGFloat y = 16;
    NSURL *url = self.shell.webView.URL;
    UILabel *info = HSLabel([NSString stringWithFormat:@"%@\n%@",
        self.shell.webView.title.length ? self.shell.webView.title : NSLocalizedString(@"（无标题）", nil),
        url.absoluteString ?: @""],
        13, UIFontWeightRegular, HSTextSecondary());
    info.frame = CGRectMake(x + 4, y, w - 8, 44);
    [scroll addSubview:info];
    y += 52;
    NSArray<NSArray<NSString *> *> *tools = @[
        @[@"house", NSLocalizedString(@"回站点首页", nil), @"homeTapped"],
        @[@"magnifyingglass", NSLocalizedString(@"查找页内文字", nil), @"findTapped"],
        @[@"square.and.arrow.up", NSLocalizedString(@"分享当前页", nil), @"shareTapped"],
        @[@"doc.richtext", NSLocalizedString(@"导出为 PDF", nil), @"pdfTapped"],
        @[@"printer", NSLocalizedString(@"打印", nil), @"printTapped"],
        @[@"doc.on.doc", NSLocalizedString(@"复制当前链接", nil), @"copyLinkTapped"],
        @[@"safari", NSLocalizedString(@"在 Safari 打开", nil), @"safariTapped"],
        @[@"plus.magnifyingglass", NSLocalizedString(@"放大网页", nil), @"zoomInTapped"],
        @[@"minus.magnifyingglass", NSLocalizedString(@"缩小网页", nil), @"zoomOutTapped"],
        @[@"arrow.counterclockwise", NSLocalizedString(@"缩放复位 100%", nil), @"zoomResetTapped"],
        @[@"square.and.arrow.down", NSLocalizedString(@"导入站点", nil), @"importTapped"],
        @[@"square.on.square", NSLocalizedString(@"多开配置", nil), @"profilesTapped"],
        @[@"gearshape.fill", NSLocalizedString(@"设置", nil), @"settingsTapped"],
    ];
    for (NSArray<NSString *> *tool in tools) {
        UIButton *b = HSGhostButton(tool[1], tool[0]);
        b.frame = CGRectMake(x, y, w, 52);
        b.contentHorizontalAlignment = UIControlContentHorizontalAlignmentLeft;
        UIButtonConfiguration *cfg = b.configuration;
        cfg.contentInsets = NSDirectionalEdgeInsetsMake(0, 18, 0, 18);
        b.configuration = cfg;
        [b addTarget:self action:NSSelectorFromString(tool[2])
            forControlEvents:UIControlEventTouchUpInside];
        [scroll addSubview:b];
        y += 52 + 10;
    }
    scroll.contentSize = CGSizeMake(self.view.bounds.size.width, y + 24);
}
- (void)closeTapped {
    [self dismissViewControllerAnimated:YES completion:^{
        [self.shell sheetDidDismiss];
    }];
}
- (void)dismissThen:(void (^)(void))action {
    [self dismissViewControllerAnimated:YES completion:^{
        action();
        [self.shell sheetDidDismiss];
    }];
}
- (void)homeTapped { [self dismissThen:^{ [self.shell goHome]; }]; }
- (void)findTapped { [self dismissThen:^{ [self.shell showFindBar]; }]; }
- (void)shareTapped { [self.shell shareCurrentPageFrom:self]; }
- (void)pdfTapped { [self dismissThen:^{ [self.shell exportCurrentPagePDFFrom:self.shell]; }]; }
- (void)printTapped { [self dismissThen:^{ [self.shell printCurrentPage]; }]; }
- (void)copyLinkTapped {
    NSURL *url = self.shell.webView.URL;
    if (url) {
        UIPasteboard.generalPasteboard.URL = url;
        [self.shell showToast:NSLocalizedString(@"链接已复制", nil) success:YES];
    }
    [self closeTapped];
}
- (void)safariTapped {
    NSURL *url = self.shell.webView.URL;
    if (url && ([url.scheme isEqualToString:@"http"] ||
                [url.scheme isEqualToString:@"https"])) {
        [UIApplication.sharedApplication openURL:url options:@{} completionHandler:nil];
    } else {
        [self.shell showToast:NSLocalizedString(@"本地站点没有可在 Safari 打开的链接", nil)];
    }
    [self closeTapped];
}
- (void)zoomInTapped {
    CGFloat zoom = [NSUserDefaults.standardUserDefaults doubleForKey:kPageZoom];
    [self.shell applyPageZoom:zoom + 0.1];
    [self.shell showToast:[NSString stringWithFormat:NSLocalizedString(@"缩放 %ld%%", nil),
        (long)lround([NSUserDefaults.standardUserDefaults doubleForKey:kPageZoom] * 100)]];
}
- (void)zoomOutTapped {
    CGFloat zoom = [NSUserDefaults.standardUserDefaults doubleForKey:kPageZoom];
    [self.shell applyPageZoom:zoom - 0.1];
    [self.shell showToast:[NSString stringWithFormat:NSLocalizedString(@"缩放 %ld%%", nil),
        (long)lround([NSUserDefaults.standardUserDefaults doubleForKey:kPageZoom] * 100)]];
}
- (void)zoomResetTapped {
    [self.shell applyPageZoom:1.0];
    [self.shell showToast:NSLocalizedString(@"缩放已复位 100%", nil) success:YES];
}
- (void)importTapped { [self dismissThen:^{ [self.shell presentImportSheet]; }]; }
- (void)profilesTapped { [self dismissThen:^{ [self.shell presentProfileManager]; }]; }
- (void)settingsTapped { [self dismissThen:^{ [self.shell presentSettings]; }]; }
@end

#pragma mark - App delegate

@interface AppDelegate : UIResponder <UIApplicationDelegate>
@property (nonatomic, strong) UIWindow *window;
@property (nonatomic, strong) ShellViewController *rootViewController;
@end
@implementation AppDelegate
- (BOOL)application:(UIApplication *)application
    didFinishLaunchingWithOptions:(NSDictionary *)launchOptions {
    // BGTaskScheduler handlers must register before launch
    // finishes, including background launches by the system.
    [BGTaskScheduler.sharedScheduler
        registerForTaskWithIdentifier:kHSSyncRefreshTaskID
        usingQueue:nil
        launchHandler:^(__kindof BGTask *task) {
            HSHandleSyncTask(task);
        }];
    [BGTaskScheduler.sharedScheduler
        registerForTaskWithIdentifier:kHSSyncProcessingTaskID
        usingQueue:nil
        launchHandler:^(__kindof BGTask *task) {
            HSHandleSyncTask(task);
        }];
    // Legacy register-and-dispatch tags become real
    // system-scheduled registrations once.
    {
        NSUserDefaults *defaults =
            NSUserDefaults.standardUserDefaults;
        NSArray *legacy = [defaults arrayForKey:@"shell.syncTags"];
        if (legacy.count) {
            NSMutableDictionary *regs = HSSyncRegistrations();
            for (NSString *entry in legacy) {
                NSRange colon = [entry rangeOfString:@":"];
                if (colon.location == NSNotFound) continue;
                NSString *profileID =
                    [entry substringToIndex:colon.location];
                NSString *tag =
                    [entry substringFromIndex:colon.location + 1];
                NSString *key = [NSString stringWithFormat:
                    @"%@:%@", profileID, tag];
                if (!regs[key]) {
                    regs[key] = [@{
                        @"profileId": profileID, @"tag": tag,
                        @"url": @"", @"minIntervalMinutes": @60,
                        @"requiresNetwork": @YES,
                        @"requiresCharging": @NO,
                        @"registeredAt":
                            @(NSDate.date.timeIntervalSince1970),
                        @"nextAt": @(NSDate.date
                            .timeIntervalSince1970 + 3600),
                        @"lastFiredAt": @0, @"lastStatus": @"",
                    } mutableCopy];
                }
            }
            HSSaveSyncRegistrations(regs);
            [defaults removeObjectForKey:@"shell.syncTags"];
        }
        HSSubmitSyncTasks();
    }
    self.window = [[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
    self.rootViewController = [[ShellViewController alloc] init];
    self.window.rootViewController = self.rootViewController;
    [self.window makeKeyAndVisible];
    UIApplicationShortcutItem *shortcut =
        launchOptions[UIApplicationLaunchOptionsShortcutItemKey];
    if (shortcut) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [self.rootViewController
                handleShortcutUserInfo:shortcut.userInfo];
        });
        return NO; // handled; skip performActionForShortcutItem
    }
    NSURL *url = launchOptions[UIApplicationLaunchOptionsURLKey];
    if (url) {
        // Cold start from 打开方式 (file) or a stardock:// deep
        // link: both land on a confirmation sheet, never a silent
        // install/join. Deferred so the window is on screen first.
        dispatch_async(dispatch_get_main_queue(), ^{
            [self handleIncomingURL:url];
        });
    }
    return YES;
}
- (BOOL)handleIncomingURL:(NSURL *)url {
    if (url.isFileURL) {
        // Never silently overwrite: always confirm target first.
        // Covers .stardock / .html / .zip / .htmlshell / folders
        // via the document types declared in Info.plist.
        [self.rootViewController presentImportSheetWithExternalURL:url];
        return YES;
    }
    return [self.rootViewController handleDeepLinkURL:url];
}
- (BOOL)application:(UIApplication *)app
            openURL:(NSURL *)url
            options:(NSDictionary<UIApplicationOpenURLOptionsKey, id> *)options {
    return [self handleIncomingURL:url];
}
- (void)application:(UIApplication *)application
    performActionForShortcutItem:(UIApplicationShortcutItem *)item
    completionHandler:(void (^)(BOOL))completionHandler {
    BOOL ok = [self.rootViewController
        handleShortcutUserInfo:item.userInfo];
    if (completionHandler) completionHandler(ok);
}
- (BOOL)application:(UIApplication *)application
    continueUserActivity:(NSUserActivity *)activity
    restorationHandler:(void (^)(NSArray<id<UIUserActivityRestoring>> *))
        restorationHandler {
    if ([activity.activityType
            isEqualToString:@"com.mystar.htmlshell.open-profile"]) {
        return [self.rootViewController
            handleShortcutUserInfo:activity.userInfo];
    }
    return NO;
}
- (UIInterfaceOrientationMask)application:(UIApplication *)application
    supportedInterfaceOrientationsForWindow:(UIWindow *)window {
    NSInteger mode = [NSUserDefaults.standardUserDefaults integerForKey:kOrientationMode];
    if (mode == 1) return UIInterfaceOrientationMaskPortrait;
    if (mode == 2) return UIInterfaceOrientationMaskLandscape;
    return UIInterfaceOrientationMaskAllButUpsideDown;
}
@end

int main(int argc, char *argv[]) {
    HSInstallCrashHandlers();
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass(AppDelegate.class));
    }
}
