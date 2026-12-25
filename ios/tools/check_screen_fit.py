#!/usr/bin/env python3
"""v3.5 static checks: screen adaptation (no iOS SDK needed).

Verifies by source inspection that:
  * three display modes exist (safe / immersive / full+status) and
    drive status-bar + home-indicator visibility;
  * old status-bar/full-bleed switches migrate into the new mode;
  * fine-tune insets, dock edge distance and large-screen max width
    are stored sanitized, globally or per profile, and profile
    switching reapplies the incoming profile's setup;
  * the web frame, dock and chrome key off the safe area, rotation
    and size-class changes relayout, iPad width is capped/centred;
  * viewport-fit=cover is ensured and mode/insets reach the page as
    --stardock-* CSS variables + window.__stardockScreen + event;
  * settings UI wires mode/scope/six sliders/preview/reset.
"""
import plistlib
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
main = (ROOT / 'main.m').read_text(encoding='utf-8')
guide = (ROOT / 'www/index.html').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))
fails = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        fails.append(msg)


check(info['CFBundleShortVersionString'] == '3.10.1'
      and info['CFBundleVersion'] == '3101', 'version 3.10.1 (3101)')
check(info['CFBundleIdentifier'] == 'com.mystar.htmlshell',
      'Bundle ID unchanged')
for token, msg in [
    ('ScreenModeSafe = 0, ScreenModeImmersive = 1, ScreenModeFullStatus = 2',
     'three display modes defined'),
    ('prefersHomeIndicatorAutoHidden', 'home indicator auto-hide hook'),
    ('setNeedsUpdateOfHomeIndicatorAutoHidden', 'home indicator update requested'),
    ('HSScreenMigratedMode', 'old switches migrate to new mode'),
    ('screen.profiles', 'per-profile screen settings key'),
    ('HSScreenMigrateExistingProfiles', 'existing profiles seeded once at upgrade'),
    ('HSScreenEntrySanitized', 'settings sanitized/clamped on read+write'),
    ('allowIntrusion', 'advanced intrusion switch storage'),
    ('-32', 'top/bottom range floor -32'),
    ('-24', 'left/right range floor -24'),
    ('exitImmersive', 'immersive exit action'),
    ('shell.immersiveEdgeUp', 'immersive exit: bottom edge swipe'),
    ('exitImmersiveButton', 'immersive exit: dock button'),
    ('idleOpacity = 0.18', 'immersive dock fades to 18%'),
    ('dockAutoFade', 'immersive auto-fade setting'),
    ('statusScrim', 'full+status top scrim'),
    ('vsBlack >= vsWhite', 'status text contrast winner (>=4.5:1)'),
    ('screenSliderReleased:', 'magnetic snap on release'),
    ('screenSliderDoubleTapped:', 'double-tap slider to zero'),
    ('screenStepperTapped:', 'numeric steppers wired'),
    ('screenUndoTapped', 'reset undo wired'),
    ('HSScreenDeleteProfile', 'delete profile removes screen params'),
    ('HSScreenCopyProfile', 'duplicate profile copies screen params'),
    ('applyScreenSettings]; // per-profile screen setup',
     'profile switch reapplies screen setup'),
    ('webContentRect', 'web frame computed from mode + insets'),
    ('safeAreaLayoutGuide.layoutFrame', 'safe mode uses safe area frame'),
    ('UIUserInterfaceSizeClassRegular', 'regular size class (iPad) handled'),
    ('viewSafeAreaInsetsDidChange', 'safe-area changes relayout'),
    ('viewWillTransitionToSize', 'rotation relayouts alongside transition'),
    ('sizeClassChanged', 'size-class changes relayout'),
    ('dockEdge', 'dock edge distance tunable'),
    ('viewport-fit=cover', 'viewport-fit=cover ensured'),
    ('--stardock-safe-top', 'CSS var: safe top'),
    ('--stardock-mode', 'CSS var: mode'),
    ('__stardockScreen', 'window.__stardockScreen exposed'),
    ('stardock:screen', 'stardock:screen event dispatched'),
    ('pushScreenInfoToPage', 'native pushes mode/insets to page'),
    ('screenModeChanged:', 'settings: mode segmented wired'),
    ('screenOrientChanged:', 'settings: orientation segmented wired'),
    ('screenSliderChanged:', 'settings: fine-tune sliders wired'),
    ('screenResetTapped', 'settings: reset to defaults wired'),
    ('refreshScreenControls', 'settings: live preview refresh'),
    ('MIN(available, 760)', 'suspended bar capped on large screens'),
]:
    check(token in main, msg)
check(main.count('screenRows') >= 2 and '@-32, @96' in main and '@-24, @64' in main and '@4, @64' in main,
      'six fine-tune slider rows incl. max width 640-1600')
check('--stardock-safe-top' in guide and 'viewport-fit=cover' in guide,
      'guide page uses stardock vars + viewport-fit=cover')
# Regression guards: core wiring untouched by screen work.
for token, msg in [
    ('dockButtonTapped:', 'dock keys still wired'),
    ('presentImportSheet', 'import entry still wired'),
    ('_coldStartHomePending = YES', 'cold start lands on Home'),
    ('dataStoreForIdentifier', 'per-profile data isolation kept'),
    ('suspendedHeaderTapped:', 'suspended expand/collapse kept'),
]:
    check(token in main, msg)

print('FAILURES', len(fails)) if fails else print('ALL SCREEN-FIT CHECKS OK')
sys.exit(1 if fails else 0)
