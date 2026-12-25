// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// HSSkillCenter — Skill 中心 (docs/skill-center.md).
// Built-in stardock-mobile / stardock-desktop skills with one-tap
// copy of the install instruction, share, and the repo Skill page;
// stardock://skill/<id> deep links land here with a confirmation;
// .stardock-skill files (ZIP: manifest.json + SKILL.md) are parsed,
// confirmed by name/version/platform, then shown for copy/share.
// Nothing is executed and nothing installs silently.
#import <UIKit/UIKit.h>

@interface HSSkillCenterViewController : UIViewController
/// Built-in skill id to highlight (from a deep link), or nil.
@property (nonatomic, copy) NSString *highlightSkillID;
/// Imported .stardock-skill manifest + SKILL.md to show, or nil.
@property (nonatomic, copy) NSDictionary *importedManifest;
@property (nonatomic, copy) NSString *importedMarkdown;
@end

@interface HSSkillCenter : NSObject
/// Present the Skill 中心 list (highlightSkillID may be nil).
+ (void)presentFromViewController:(UIViewController *)presenter
               highlightSkillID:(NSString *)highlightSkillID;
/// stardock://skill/<id> (or ?id=): present the center at that item
/// and ask copy/share. Returns YES when the URL was a skill link.
+ (BOOL)handleSkillDeepLinkURL:(NSURL *)url
          fromViewController:(UIViewController *)presenter;
/// YES for *.stardock-skill file URLs.
+ (BOOL)isSkillPackageURL:(NSURL *)url;
/// Parse + confirm + show a .stardock-skill file. Never executes it.
+ (void)presentSkillPackageAtURL:(NSURL *)url
            fromViewController:(UIViewController *)presenter;
@end
