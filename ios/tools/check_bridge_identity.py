#!/usr/bin/env python3
"""Bridge identity boundary static checks (no iOS SDK needed).

Pins the security-audit fixes for the iOS native bridge:
  * shellBridge/sdCall require profile + app:// origin + main web
    view + main frame; remote pages, popups and the catalog have
    no bridge (injected script also refuses non-app origins);
  * popup and catalog are distinct navigation identities, popups
    strip inherited handlers/scripts and share the profile
    navigation policy, catalog only loads bundled files;
  * once/session/always tiers are enforced natively at the use
    (direct sdCall, clipboard, geo, downloads, LAN, media/motion/
    geolocation delegates), not only in the JS authorize() layer;
  * clipboard read/write share one confirmation gate on both the
    polyfill and StarDock API paths (no silent sdCall read);
  * session approvals and web-permission memory keys include the
    profile ID (no cross-profile carry-over);
  * sdCall replies are generation/profile-bound and never evaluate
    into a remote page;
  * saveFile basenames the page-supplied filename.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


main = (ROOT / 'main.m').read_text(encoding='utf-8')


def body_of(pattern, span=6000):
    # Last match = the implementation (the interface declaration
    # of the same selector appears earlier in the file).
    hits = list(re.finditer(pattern, main))
    if not hits:
        return ''
    return main[hits[-1].start():hits[-1].start() + span]


# --- identity core -------------------------------------------------
ident = body_of(r'- \(BOOL\)isBridgeIdentityValidForWebView:\(WKWebView \*\)webView')
check('webView != self.webView' in ident, 'bridge bound to main web view')
check('frame.isMainFrame' in ident, 'bridge bound to main frame')
check('isLocalProfileURL:frame.request.URL' in ident
      and 'isLocalProfileURL:self.webView.URL' in ident,
      'bridge bound to sender + committed profile origin')
local = body_of(r'- \(BOOL\)isLocalProfileURL:\(NSURL \*\)url')
check('self.guideShowing' in local and '@"app"' in local
      and 'hostForProfileID:self.currentProfileID' in local,
      'only current profile app:// origin, never the guide page')
check("location.protocol!=='app:'" in main
      and "location.hostname!=='__SD_HOST__'" in main,
      'injected script refuses remote/other-profile origins')
check('__SD_HOST__' in main and 'hostForProfileID:self.currentProfileID' in main,
      'injected host placeholder filled native-side')

handler = main[main.index('didReceiveScriptMessage'):]
handler = handler[:handler.index('#pragma mark DevPush')]
check('isBridgeIdentityValidForWebView:message.webView' in handler,
      'script-message handler verifies identity before dispatch')
check('message.webView == self.webView' in handler,
      'guide bridge bound to main web view')

# --- popup / catalog identities ------------------------------------
check('configuration.userContentController =' in main
      and '[[WKUserContentController alloc] init]' in main,
      'popup replaces inherited handlers/scripts with a fresh controller')
check('_popupWebViews' in main and '_catalogWebView' in main,
      'popup and catalog tracked as distinct identities')
check('webView == _catalogWebView' in main,
      'catalog navigation handled separately')
check('if (webView != self.webView) {\n        // Catalog' not in main,
      'no popup/catalog catch-all allow branch')
nav = main[main.index('decidePolicyForNavigationAction'):]
nav = nav[:nav.index('didBecomeDownload')]
check('networkHostAllowed:url.host' in nav
      and 'targetFrame.isMainFrame) &&\n        ![self networkHostAllowed' not in nav,
      'network allowlist applies to popup and subframe navigation')
check('confirmExternalAppURL' in nav,
      'external-app confirmation applies beyond the main web view')
check('authorizePermission:@"downloads" forUse:YES' in nav,
      'navigation downloads go through the native tier gate')
check('stringByAppendingPathComponent:@"www"' in nav,
      'catalog file navigation confined to bundled www')

# --- native tier state machine -------------------------------------
gate = body_of(r'- \(void\)authorizePermission:\(NSString \*\)perm forUse:\(BOOL\)forUse')
check('HSProfileTier' in gate and '_sdSessionApproved containsObject:key' in gate,
      'tier gate reads profile tier + session approvals')
check('_sdOnceGrants' in gate and '@"generation"' in gate
      and '@"expiry"' in gate,
      'once grant is generation-bound and expiring')
check('generation != _bridgeGeneration' in gate
      and 'self.currentProfileID' in gate,
      'prompt answer after navigation/profile switch grants nothing')
check('presentAlertQueued:alert onCancel:' in gate,
      'tier prompt always completes (queue shed = deny)')
check('sessionApprovalKeyForProfileID' in gate,
      'session key includes profile + origin + permission')

sdcall = main[main.index('- (void)handleSdCall:(NSDictionary *)body'):]
sdcall = sdcall[:sdcall.index('- (void)handleSdCallAuthorized')]
check('authorizePermission:perm forUse:YES' in sdcall,
      'direct sdCall enforces tier at the use (no JS authorize needed)')
register = body_of(r'- \(NSNumber \*\)registerSdReplyPageID:\(NSNumber \*\)pageID')
check('registerSdReplyPageID' in sdcall
      and '_sdReplyContexts[key]' in register
      and '@"generation": @(_bridgeGeneration)' in register
      and '@"profileID": self.currentProfileID' in register,
      'sdCall reply bound to profile + navigation generation')
reply = body_of(r'- \(void\)replyStarDockID:\(NSNumber \*\)sdID result:\(id\)result')
check('_sdReplyContexts' in reply
      and 'isLocalProfileURL:self.webView.URL' in reply,
      'replies never evaluate into remote/other-profile pages')

for needle, msg in [
    ('authorizePermission:@"clipboard" forUse:YES',
     'clipboard polyfill gated natively'),
    ('authorizePermission:@"location" forUse:NO',
     'geo gate mints once grant for the delegate'),
    ('authorizePermission:@"downloads" forUse:YES',
     'blob downloads gated natively'),
    ('authorizePermission:@"lan" forUse:YES',
     'LAN send gated natively'),
    ('authorizePermission:@"sensors" forUse:YES',
     'motion delegate gated by sensors permission + tier'),
    ('isWebPermissionIdentityValidForWebView',
     'media/motion/geolocation delegates verify identity'),
]:
    check(needle in main, msg)

# Clipboard: no silent sdCall read, no separate per-read alert path.
check('允许读取剪贴板？' not in main,
      'clipboard read has one unified confirmation path')
sdclip = main[main.index('isEqualToString:@"clipboardRead"]) {',
                         main.index('handleSdCallAuthorized')):]
check('UIPasteboard.generalPasteboard.string' in sdclip[:400],
      'sdCall clipboardRead only reachable after the tier gate')

# --- cross-profile keys ---------------------------------------------
check('@"media.%@.%ld.%@"' in main and 'self.currentProfileID' in main,
      'media permission memory key includes profile ID')
check('@"motion.%@.%@"' in main,
      'motion permission memory key includes profile ID')
check('@"%@|app://%@|%@"' in main,
      'session approval key is profile|origin|perm')
check('[_sdSessionApproved addObject:perm]' not in main
      and '[_sdSessionApproved containsObject:perm]' not in main
      and '[_sdSessionApproved removeObject:perm]' not in main,
      'no bare-permission session approval keys remain')

# --- saveFile traversal ---------------------------------------------
save = main[main.index('isEqualToString:@"saveFile"])'):]
save = save[:save.index('isEqualToString:@"pickMedia"])')]
check('rawName.lastPathComponent' in save,
      'saveFile basenames the page-supplied filename')
check('stringByStandardizingPath' in save and 'hasPrefix:' in save,
      'saveFile temp path verified inside temp directory')

# --- generation bumps ------------------------------------------------
check(main.count('_bridgeGeneration++') >= 4,
      'navigation generation bumps on load/guide/rebuild/provisional')

print()
if failures:
    print(f'{len(failures)} FAILURES')
    sys.exit(1)
print('ALL BRIDGE IDENTITY CHECKS OK')
