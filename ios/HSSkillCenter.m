// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// HSSkillCenter — Skill 中心 implementation. See HSSkillCenter.h
// and docs/skill-center.md. Language policy matches main.m:
// English only when the primary preferred language is en*, Chinese
// otherwise (Chinese default).
#import "HSSkillCenter.h"
#import "unzip_min.h"

static BOOL HSSkillEnglish(void) {
    NSString *primary = [NSLocale preferredLanguages].firstObject ?: @"";
    return [primary.lowercaseString hasPrefix:@"en"];
}

static NSString *HSSkillLocalized(NSString *key)
    __attribute__((format_arg(1)));
static NSString *HSSkillLocalized(NSString *key) {
    static NSBundle *bundle;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        NSString *lang = HSSkillEnglish() ? @"en" : @"zh-Hans";
        NSString *path = [NSBundle.mainBundle pathForResource:lang
                                                       ofType:@"lproj"];
        bundle = path ? [NSBundle bundleWithPath:path] : nil;
    });
    return bundle ? [bundle localizedStringForKey:key value:key table:nil]
                  : key;
}
#undef NSLocalizedString
#define NSLocalizedString(key, comment) HSSkillLocalized(key)

static NSString * const kHSSkillRepo =
    @"https://github.com/xiaoyuzhou21/htmlshell-ios";

// Built-in skills: id / platform / zh+en name, description, trigger.
static NSArray<NSDictionary *> *HSSkillBuiltins(void) {
    return @[
        @{
            @"id": @"stardock-mobile", @"platform": @"mobile",
            @"nameZh": NSLocalizedString(@"星坞手机端 Skill", nil),
            @"nameEn": @"StarDock Mobile Skill",
            @"descZh": NSLocalizedString(@"在手机上跟 AI 说一句话，写好 HTML 并导入星坞验收（iOS / Android）。", nil),
            @"descEn": @"Write HTML with your AI on the phone and import it into StarDock (iOS / Android).",
            @"triggerZh": NSLocalizedString(@"星坞 / 在手机上写 HTML", nil),
            @"triggerEn": @"StarDock / writing HTML on my phone",
        },
        @{
            @"id": @"stardock-desktop", @"platform": @"desktop",
            @"nameZh": NSLocalizedString(@"星坞电脑端 Skill", nil),
            @"nameEn": @"StarDock Desktop Skill",
            @"descZh": NSLocalizedString(@"电脑版安装、开发预览、发送到手机与局域网联机（Mac / Windows）。", nil),
            @"descEn": @"Desktop install, dev preview, send-to-phone and LAN multiplayer (Mac / Windows).",
            @"triggerZh": NSLocalizedString(@"星坞电脑版 / 把页面推到手机", nil),
            @"triggerEn": @"StarDock desktop / pushing a page to my phone",
        },
    ];
}

static NSDictionary *HSSkillBuiltinByID(NSString *skillID) {
    for (NSDictionary *skill in HSSkillBuiltins()) {
        if ([skill[@"id"] isEqualToString:skillID]) return skill;
    }
    return nil;
}

static NSString *HSSkillName(NSDictionary *skill) {
    return HSSkillEnglish() ? skill[@"nameEn"] : skill[@"nameZh"];
}
static NSString *HSSkillDesc(NSDictionary *skill) {
    return HSSkillEnglish() ? skill[@"descEn"] : skill[@"descZh"];
}
static NSString *HSSkillRepoURL(NSString *skillID) {
    return [NSString stringWithFormat:@"%@/blob/main/skills/%@/SKILL.md",
            kHSSkillRepo, skillID];
}
static NSString *HSSkillDeepLink(NSString *skillID) {
    return [NSString stringWithFormat:@"stardock://skill/%@", skillID];
}
static NSString *HSSkillPlatformLabel(NSString *platform) {
    if ([platform isEqualToString:@"mobile"])
        return NSLocalizedString(@"手机（iOS / Android）", nil);
    if ([platform isEqualToString:@"desktop"])
        return NSLocalizedString(@"电脑（Mac / Windows）", nil);
    return NSLocalizedString(@"全平台", nil);
}

static NSString *HSSkillInstallText(NSDictionary *skill) {
    NSString *url = HSSkillRepoURL(skill[@"id"]);
    if (HSSkillEnglish()) {
        return [NSString stringWithFormat:
            @"Please install the %@ (%@) for me: open %@ , save its "
            @"contents as a skill named %@ (SKILL.md), and follow it "
            @"whenever I mention %@. Deep link: %@",
            skill[@"nameEn"], skill[@"id"], url, skill[@"id"],
            skill[@"triggerEn"], HSSkillDeepLink(skill[@"id"])];
    }
    return [NSString stringWithFormat:
        NSLocalizedString(@"请帮我安装%@（%@）：打开 %@ ，把内容保存为名为 %@ 的 Skill（SKILL.md），之后我提到%@时按它执行。深链：%@", nil),
        skill[@"nameZh"], skill[@"id"], url, skill[@"id"],
        skill[@"triggerZh"], HSSkillDeepLink(skill[@"id"])];
}

static NSString *HSSkillShareText(NSDictionary *skill) {
    if (HSSkillEnglish()) {
        return [NSString stringWithFormat:
            @"%@ (%@): %@\nSkill page: %@\nOpen in StarDock: %@\nInstall: %@",
            skill[@"nameEn"], skill[@"id"], skill[@"descEn"],
            HSSkillRepoURL(skill[@"id"]), HSSkillDeepLink(skill[@"id"]),
            HSSkillInstallText(skill)];
    }
    return [NSString stringWithFormat:
        NSLocalizedString(@"%@（%@）：%@\nSkill 页：%@\n在星坞中打开：%@\n安装指令：%@", nil),
        skill[@"nameZh"], skill[@"id"], skill[@"descZh"],
        HSSkillRepoURL(skill[@"id"]), HSSkillDeepLink(skill[@"id"]),
        HSSkillInstallText(skill)];
}

static UIViewController *HSSkillTopmost(UIViewController *vc) {
    while (vc.presentedViewController) vc = vc.presentedViewController;
    return vc;
}

static void HSSkillCopyText(UIViewController *presenter, NSString *text) {
    UIPasteboard.generalPasteboard.string = text;
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"安装指令已复制", nil)
        message:NSLocalizedString(@"粘贴给你的 AI 助手即可。", nil)
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"好", nil)
                  style:UIAlertActionStyleDefault handler:nil]];
    [HSSkillTopmost(presenter) presentViewController:alert
                                            animated:YES completion:nil];
}

static void HSSkillShareTextFrom(UIViewController *presenter,
                                 NSString *text, UIView *source) {
    UIActivityViewController *share = [[UIActivityViewController alloc]
        initWithActivityItems:@[text] applicationActivities:nil];
    share.popoverPresentationController.sourceView = source ?: presenter.view;
    share.popoverPresentationController.sourceRect =
        source ? source.bounds : presenter.view.bounds;
    [HSSkillTopmost(presenter) presentViewController:share
                                            animated:YES completion:nil];
}

#pragma mark - Skill 中心 view controller

@interface HSSkillCenterViewController ()
@property (nonatomic, strong) UIScrollView *scrollView;
@end

@implementation HSSkillCenterViewController

- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = NSLocalizedString(@"Skill 中心", nil);
    self.view.backgroundColor = UIColor.systemBackgroundColor;
    self.navigationItem.rightBarButtonItem = [[UIBarButtonItem alloc]
        initWithTitle:NSLocalizedString(@"关闭", nil)
                style:UIBarButtonItemStylePlain
               target:self action:@selector(closeTapped)];
    self.scrollView = [[UIScrollView alloc] initWithFrame:self.view.bounds];
    self.scrollView.autoresizingMask =
        UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    [self.view addSubview:self.scrollView];
    [self buildContent];
}

- (void)closeTapped {
    [self dismissViewControllerAnimated:YES completion:nil];
}

- (UILabel *)labelWithText:(NSString *)text size:(CGFloat)size
                    weight:(UIFontWeight)weight color:(UIColor *)color {
    UILabel *label = [[UILabel alloc] init];
    label.text = text;
    label.font = [UIFont systemFontOfSize:size weight:weight];
    label.textColor = color;
    label.numberOfLines = 0;
    return label;
}

- (UIButton *)buttonWithTitle:(NSString *)title primary:(BOOL)primary
                       action:(SEL)action tag:(NSInteger)tag {
    UIButtonConfiguration *cfg = primary
        ? UIButtonConfiguration.filledButtonConfiguration
        : UIButtonConfiguration.grayButtonConfiguration;
    cfg.title = title;
    cfg.cornerStyle = UIButtonConfigurationCornerStyleLarge;
    UIButton *button = [UIButton buttonWithConfiguration:cfg
                                           primaryAction:nil];
    button.tag = tag;
    [button addTarget:self action:action
        forControlEvents:UIControlEventTouchUpInside];
    return button;
}

- (void)buildContent {
    CGFloat w = MIN(self.view.bounds.size.width - 40, 560);
    CGFloat x = (self.view.bounds.size.width - w) / 2;
    UIView *content = [[UIView alloc]
        initWithFrame:CGRectMake(x, 0, w, 10)];
    [self.scrollView addSubview:content];
    CGFloat y = 16;

    UILabel *hint = [self labelWithText:
        NSLocalizedString(@"一键复制安装指令，粘贴给你的 AI 助手即可；也可以分享或打开仓库 Skill 页。不会静默安装。", nil)
        size:13 weight:UIFontWeightRegular
        color:UIColor.secondaryLabelColor];
    CGSize hintSize = [hint sizeThatFits:CGSizeMake(w, CGFLOAT_MAX)];
    hint.frame = CGRectMake(0, y, w, hintSize.height);
    [content addSubview:hint];
    y += hintSize.height + 20;

    NSArray<NSDictionary *> *skills = HSSkillBuiltins();
    for (NSUInteger i = 0; i < skills.count; i++) {
        NSDictionary *skill = skills[i];
        BOOL highlighted =
            [skill[@"id"] isEqualToString:self.highlightSkillID];
        NSString *title = [NSString stringWithFormat:@"%@%@ · %@",
            highlighted ? @"★ " : @"", HSSkillName(skill),
            HSSkillPlatformLabel(skill[@"platform"])];
        UILabel *name = [self labelWithText:title size:17
            weight:UIFontWeightSemibold color:UIColor.labelColor];
        CGSize nameSize = [name sizeThatFits:CGSizeMake(w, CGFLOAT_MAX)];
        name.frame = CGRectMake(0, y, w, nameSize.height);
        [content addSubview:name];
        y += nameSize.height + 4;
        UILabel *desc = [self labelWithText:
            [NSString stringWithFormat:@"%@ · %@\n%@",
                skill[@"id"], HSSkillDesc(skill),
                HSSkillDeepLink(skill[@"id"])]
            size:13 weight:UIFontWeightRegular
            color:UIColor.secondaryLabelColor];
        CGSize descSize = [desc sizeThatFits:CGSizeMake(w, CGFLOAT_MAX)];
        desc.frame = CGRectMake(0, y, w, descSize.height);
        [content addSubview:desc];
        y += descSize.height + 10;
        NSArray<NSArray *> *buttons = @[
            @[NSLocalizedString(@"复制安装指令", nil), @YES,
              @"copyInstallTapped:"],
            @[NSLocalizedString(@"分享", nil), @NO, @"shareTapped:"],
            @[NSLocalizedString(@"打开仓库 Skill 页", nil), @NO,
              @"openRepoTapped:"],
        ];
        for (NSArray *spec in buttons) {
            UIButton *button = [self buttonWithTitle:spec[0]
                primary:[spec[1] boolValue] && highlighted
                 action:NSSelectorFromString(spec[2]) tag:(NSInteger)i];
            button.frame = CGRectMake(0, y, w, 46);
            [content addSubview:button];
            y += 46 + 8;
        }
        y += 14;
    }

    if (self.importedManifest) {
        NSDictionary *m = self.importedManifest;
        UILabel *title = [self labelWithText:
            [NSString stringWithFormat:
                NSLocalizedString(@"导入的 Skill：%@", nil), m[@"name"]]
            size:17 weight:UIFontWeightSemibold
            color:UIColor.labelColor];
        CGSize titleSize = [title sizeThatFits:CGSizeMake(w, CGFLOAT_MAX)];
        title.frame = CGRectMake(0, y, w, titleSize.height);
        [content addSubview:title];
        y += titleSize.height + 4;
        NSMutableArray<NSString *> *meta = [NSMutableArray array];
        if ([m[@"id"] length]) [meta addObject:m[@"id"]];
        if ([m[@"version"] length])
            [meta addObject:[@"v" stringByAppendingString:m[@"version"]]];
        [meta addObject:HSSkillPlatformLabel(m[@"platform"])];
        if ([m[@"author"] length]) [meta addObject:m[@"author"]];
        if ([m[@"description"] length]) [meta addObject:m[@"description"]];
        UILabel *metaLabel = [self labelWithText:
            [meta componentsJoinedByString:@" · "]
            size:13 weight:UIFontWeightRegular
            color:UIColor.secondaryLabelColor];
        CGSize metaSize = [metaLabel sizeThatFits:
            CGSizeMake(w, CGFLOAT_MAX)];
        metaLabel.frame = CGRectMake(0, y, w, metaSize.height);
        [content addSubview:metaLabel];
        y += metaSize.height + 10;
        UITextView *textView = [[UITextView alloc]
            initWithFrame:CGRectMake(0, y, w, 320)];
        textView.text = self.importedMarkdown;
        textView.editable = NO;
        textView.font = [UIFont monospacedSystemFontOfSize:13
                                                    weight:UIFontWeightRegular];
        textView.backgroundColor = UIColor.secondarySystemBackgroundColor;
        textView.layer.cornerRadius = 12;
        [content addSubview:textView];
        y += 320 + 10;
        UIButton *copy = [self buttonWithTitle:
            NSLocalizedString(@"复制 SKILL.md", nil)
            primary:YES action:@selector(copyImportedTapped:) tag:-1];
        copy.frame = CGRectMake(0, y, w, 46);
        [content addSubview:copy];
        y += 46 + 8;
        UIButton *share = [self buttonWithTitle:
            NSLocalizedString(@"分享", nil)
            primary:NO action:@selector(shareImportedTapped:) tag:-1];
        share.frame = CGRectMake(0, y, w, 46);
        [content addSubview:share];
        y += 46 + 8;
    }

    content.frame = CGRectMake(x, 0, w, y + 24);
    self.scrollView.contentSize =
        CGSizeMake(self.view.bounds.size.width, y + 24);
}

- (NSDictionary *)skillForSender:(UIButton *)sender {
    NSArray<NSDictionary *> *skills = HSSkillBuiltins();
    return sender.tag >= 0 && sender.tag < (NSInteger)skills.count
        ? skills[sender.tag] : nil;
}
- (void)copyInstallTapped:(UIButton *)sender {
    NSDictionary *skill = [self skillForSender:sender];
    if (skill) HSSkillCopyText(self, HSSkillInstallText(skill));
}
- (void)shareTapped:(UIButton *)sender {
    NSDictionary *skill = [self skillForSender:sender];
    if (skill) HSSkillShareTextFrom(self, HSSkillShareText(skill), sender);
}
- (void)openRepoTapped:(UIButton *)sender {
    NSDictionary *skill = [self skillForSender:sender];
    if (!skill) return;
    NSURL *url = [NSURL URLWithString:HSSkillRepoURL(skill[@"id"])];
    [UIApplication.sharedApplication openURL:url options:@{}
                           completionHandler:nil];
}
- (void)copyImportedTapped:(UIButton *)sender {
    HSSkillCopyText(self, self.importedMarkdown ?: @"");
}
- (void)shareImportedTapped:(UIButton *)sender {
    NSDictionary *m = self.importedManifest;
    NSString *text = [NSString stringWithFormat:@"%@%@\n\n%@",
        m[@"name"],
        [m[@"version"] length]
            ? [@" v" stringByAppendingString:m[@"version"]] : @"",
        self.importedMarkdown ?: @""];
    HSSkillShareTextFrom(self, text, sender);
}

@end

#pragma mark - Entry points

@implementation HSSkillCenter

+ (void)presentFromViewController:(UIViewController *)presenter
               highlightSkillID:(NSString *)highlightSkillID {
    HSSkillCenterViewController *vc =
        [[HSSkillCenterViewController alloc] init];
    vc.highlightSkillID = highlightSkillID;
    UINavigationController *nav = [[UINavigationController alloc]
        initWithRootViewController:vc];
    nav.modalPresentationStyle = UIModalPresentationPageSheet;
    [HSSkillTopmost(presenter) presentViewController:nav
                                            animated:YES completion:nil];
}

+ (BOOL)handleSkillDeepLinkURL:(NSURL *)url
          fromViewController:(UIViewController *)presenter {
    NSString *host = url.host.lowercaseString ?: @"";
    if (![host isEqualToString:@"skill"]) return NO;
    NSString *skillID = url.path.lastPathComponent.lowercaseString;
    if ([skillID isEqualToString:@"/"] || !skillID.length) {
        NSURLComponents *components =
            [NSURLComponents componentsWithURL:url
                       resolvingAgainstBaseURL:NO];
        for (NSURLQueryItem *item in components.queryItems) {
            if ([item.name.lowercaseString isEqualToString:@"id"]) {
                skillID = item.value.lowercaseString;
                break;
            }
        }
    }
    NSDictionary *skill = HSSkillBuiltinByID(skillID);
    [self presentFromViewController:presenter
                 highlightSkillID:skill ? skillID : nil];
    // Confirm after the sheet is up: copy / share / cancel.
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,
                                 (int64_t)(0.45 * NSEC_PER_SEC)),
                   dispatch_get_main_queue(), ^{
        UIViewController *top = HSSkillTopmost(presenter);
        if (!skill) {
            UIAlertController *alert = [UIAlertController
                alertControllerWithTitle:
                    NSLocalizedString(@"Skill 中心", nil)
                message:NSLocalizedString(@"深链里的 Skill 不认识，已打开 Skill 中心列表。", nil)
                preferredStyle:UIAlertControllerStyleAlert];
            [alert addAction:[UIAlertAction
                actionWithTitle:NSLocalizedString(@"好", nil)
                          style:UIAlertActionStyleDefault handler:nil]];
            [top presentViewController:alert animated:YES completion:nil];
            return;
        }
        UIAlertController *alert = [UIAlertController
            alertControllerWithTitle:HSSkillName(skill)
            message:NSLocalizedString(@"要复制它的安装指令，还是分享？不会静默安装。", nil)
            preferredStyle:UIAlertControllerStyleAlert];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"取消", nil)
                      style:UIAlertActionStyleCancel handler:nil]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"复制安装指令", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *action) {
            HSSkillCopyText(top, HSSkillInstallText(skill));
        }]];
        [alert addAction:[UIAlertAction
            actionWithTitle:NSLocalizedString(@"分享", nil)
                      style:UIAlertActionStyleDefault
                    handler:^(UIAlertAction *action) {
            HSSkillShareTextFrom(top, HSSkillShareText(skill), nil);
        }]];
        [top presentViewController:alert animated:YES completion:nil];
    });
    return YES;
}

+ (BOOL)isSkillPackageURL:(NSURL *)url {
    return url.isFileURL &&
        [url.lastPathComponent.lowercaseString
            hasSuffix:@".stardock-skill"];
}

+ (void)showSkillError:(NSString *)message
  fromViewController:(UIViewController *)presenter {
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:
            NSLocalizedString(@"Skill 包无法导入", nil)
        message:message
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"好", nil)
                  style:UIAlertActionStyleDefault handler:nil]];
    [HSSkillTopmost(presenter) presentViewController:alert
                                            animated:YES completion:nil];
}

// Normalize + validate a parsed manifest; nil + *error on failure.
+ (NSDictionary *)normalizeManifest:(id)parsed error:(NSString **)error {
    if (![parsed isKindOfClass:NSDictionary.class]) {
        *error = NSLocalizedString(@"manifest.json 不是 JSON 对象。", nil);
        return nil;
    }
    NSDictionary *obj = parsed;
    if (![obj[@"format"] isEqualToString:@"stardock-skill"]) {
        *error = NSLocalizedString(@"不是 .stardock-skill 包（manifest.format 应为 stardock-skill）。", nil);
        return nil;
    }
    if (![obj[@"formatVersion"] isKindOfClass:NSNumber.class] ||
        [obj[@"formatVersion"] integerValue] != 1) {
        *error = [NSString stringWithFormat:
            NSLocalizedString(@"不支持的 Skill 包格式版本（formatVersion=%@），请升级星坞后重试。", nil),
            obj[@"formatVersion"]];
        return nil;
    }
    NSString *name = [obj[@"name"] isKindOfClass:NSString.class]
        ? [obj[@"name"] stringByTrimmingCharactersInSet:
              NSCharacterSet.whitespaceAndNewlineCharacterSet] : @"";
    if (!name.length) {
        *error = NSLocalizedString(@"manifest.json 缺少 name。", nil);
        return nil;
    }
    NSString *platform = [obj[@"platform"] isKindOfClass:NSString.class]
        ? [obj[@"platform"] lowercaseString] : @"";
    if (!platform.length &&
        [obj[@"platforms"] isKindOfClass:NSArray.class]) {
        NSArray *platforms = obj[@"platforms"];
        BOOL mobile = [platforms containsObject:@"mobile"];
        BOOL desktop = [platforms containsObject:@"desktop"];
        platform = mobile && desktop ? @"all"
            : platforms.firstObject ?: @"all";
        platform = [platform lowercaseString];
    }
    if (!platform.length) platform = @"all";
    if (![@[@"mobile", @"desktop", @"all"] containsObject:platform]) {
        *error = [NSString stringWithFormat:
            NSLocalizedString(@"manifest.json 的 platform 不认识：%@。", nil),
            platform];
        return nil;
    }
    NSString *(^str)(NSString *, NSUInteger) =
        ^NSString *(NSString *key, NSUInteger max) {
        NSString *value = [obj[key] isKindOfClass:NSString.class]
            ? [obj[key] stringByTrimmingCharactersInSet:
                  NSCharacterSet.whitespaceAndNewlineCharacterSet] : @"";
        return value.length > max
            ? [value substringToIndex:max] : value;
    };
    return @{
        @"id": str(@"id", 80),
        @"name": name.length > 80 ? [name substringToIndex:80] : name,
        @"version": str(@"version", 40),
        @"platform": platform,
        @"author": str(@"author", 80),
        @"description": str(@"description", 300),
    };
}

+ (void)presentSkillPackageAtURL:(NSURL *)url
            fromViewController:(UIViewController *)presenter {
    BOOL scoped = [url startAccessingSecurityScopedResource];
    // Preflight caps before extracting anything.
    char errBuf[256] = {0};
    int entries = 0;
    uint64_t totalBytes = 0;
    int infoRc = hs_unzip_info(url.path.fileSystemRepresentation,
                               errBuf, sizeof(errBuf),
                               &entries, &totalBytes);
    if (infoRc != 0 || entries > 200 ||
        totalBytes > 10 * 1024 * 1024) {
        if (scoped) [url stopAccessingSecurityScopedResource];
        [self showSkillError:infoRc != 0
                ? [NSString stringWithUTF8String:errBuf]
                : NSLocalizedString(@"Skill 包太大（条目或解压总量超限）。", nil)
            fromViewController:presenter];
        return;
    }
    NSString *staging = [NSTemporaryDirectory()
        stringByAppendingPathComponent:
            [@"stardock-skill-" stringByAppendingString:
                NSUUID.UUID.UUIDString]];
    int rc = hs_unzip2(url.path.fileSystemRepresentation,
                       staging.fileSystemRepresentation,
                       errBuf, sizeof(errBuf), NULL, NULL, NULL);
    if (scoped) [url stopAccessingSecurityScopedResource];
    if (rc != 0) {
        [NSFileManager.defaultManager removeItemAtPath:staging error:nil];
        [self showSkillError:[NSString stringWithUTF8String:errBuf]
            fromViewController:presenter];
        return;
    }
    // manifest.json + SKILL.md at root or in one top-level folder.
    NSFileManager *fm = NSFileManager.defaultManager;
    NSString *manifestPath = nil;
    NSString *markdownPath = nil;
    NSMutableArray<NSString *> *dirs =
        [NSMutableArray arrayWithObject:staging];
    for (NSString *child in [fm contentsOfDirectoryAtPath:staging
                                                     error:nil]) {
        NSString *full = [staging stringByAppendingPathComponent:child];
        BOOL isDir = NO;
        if ([fm fileExistsAtPath:full isDirectory:&isDir] && isDir)
            [dirs addObject:full];
    }
    for (NSString *dir in dirs) {
        NSString *m = [dir stringByAppendingPathComponent:@"manifest.json"];
        NSString *md = [dir stringByAppendingPathComponent:@"SKILL.md"];
        if (!manifestPath && [fm fileExistsAtPath:m]) manifestPath = m;
        if (!markdownPath && [fm fileExistsAtPath:md] &&
            [dir isEqualToString:[manifestPath stringByDeletingLastPathComponent]])
            markdownPath = md;
    }
    NSString *error = nil;
    NSDictionary *manifest = nil;
    NSString *markdown = nil;
    if (!manifestPath) {
        error = NSLocalizedString(@"Skill 包里没有 manifest.json。", nil);
    } else if (!markdownPath) {
        error = NSLocalizedString(@"Skill 包里没有 SKILL.md。", nil);
    } else {
        NSData *manifestData = [NSData dataWithContentsOfFile:manifestPath];
        NSData *markdownData = [NSData dataWithContentsOfFile:markdownPath];
        if (manifestData.length > 64 * 1024) {
            error = NSLocalizedString(@"manifest.json 太大（>64KB）。", nil);
        } else if (markdownData.length > 512 * 1024) {
            error = NSLocalizedString(@"SKILL.md 太大（>512KB）。", nil);
        } else {
            id parsed = [NSJSONSerialization
                JSONObjectWithData:manifestData options:0 error:nil];
            if (!parsed) {
                error = NSLocalizedString(@"manifest.json 不是有效的 JSON。", nil);
            } else {
                manifest = [self normalizeManifest:parsed error:&error];
                markdown = [[NSString alloc] initWithData:markdownData
                    encoding:NSUTF8StringEncoding];
                if (manifest && ![markdown stringByTrimmingCharactersInSet:
                        NSCharacterSet.whitespaceAndNewlineCharacterSet].length) {
                    error = NSLocalizedString(@"SKILL.md 是空的。", nil);
                    manifest = nil;
                }
            }
        }
    }
    [fm removeItemAtPath:staging error:nil];
    if (!manifest) {
        [self showSkillError:error
            ?: NSLocalizedString(@"Skill 包无法导入。", nil)
            fromViewController:presenter];
        return;
    }
    // Confirm by name / version / platform before showing content.
    NSMutableArray<NSString *> *meta = [NSMutableArray array];
    [meta addObject:manifest[@"name"]];
    if ([manifest[@"version"] length])
        [meta addObject:[@"v" stringByAppendingString:manifest[@"version"]]];
    [meta addObject:HSSkillPlatformLabel(manifest[@"platform"])];
    if ([manifest[@"author"] length]) [meta addObject:manifest[@"author"]];
    NSString *message = [meta componentsJoinedByString:@" · "];
    if ([manifest[@"description"] length])
        message = [message stringByAppendingFormat:@"\n%@",
                   manifest[@"description"]];
    message = [message stringByAppendingString:@"\n"];
    message = [message stringByAppendingString:
        NSLocalizedString(@"只展示 SKILL.md 内容供复制/分享，不执行包内代码，也不自动安装。", nil)];
    UIAlertController *alert = [UIAlertController
        alertControllerWithTitle:NSLocalizedString(@"确认这个 Skill？", nil)
        message:message
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"取消", nil)
                  style:UIAlertActionStyleCancel handler:nil]];
    [alert addAction:[UIAlertAction
        actionWithTitle:NSLocalizedString(@"查看内容", nil)
                  style:UIAlertActionStyleDefault
                handler:^(UIAlertAction *action) {
        HSSkillCenterViewController *vc =
            [[HSSkillCenterViewController alloc] init];
        vc.importedManifest = manifest;
        vc.importedMarkdown = markdown;
        UINavigationController *nav = [[UINavigationController alloc]
            initWithRootViewController:vc];
        nav.modalPresentationStyle = UIModalPresentationPageSheet;
        [HSSkillTopmost(presenter) presentViewController:nav
                                                animated:YES
                                              completion:nil];
    }]];
    [HSSkillTopmost(presenter) presentViewController:alert
                                            animated:YES completion:nil];
}

@end
