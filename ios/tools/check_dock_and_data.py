#!/usr/bin/env python3
"""v3.2 static audit: dock wiring + data-safety invariants (no iOS SDK).

Verifies by source inspection that:
  * the StarDock has 7 keys (Back/Forward/Reload/Home/Import/
    Profiles/Settings), each tag handled in dockButtonTapped, badge
    and long-press indices match the new order, capsule height fits;
  * Back semantics: history back, no-history -> exit to Home, Home
    page -> resume site; Home key -> exitToHome;
  * no nonPersistent website data store anywhere; removeData APIs
    only in explicit clear-cache / profile-delete / orphan-GC paths,
    never in exit/flush/switch/background code;
  * flush (save hook + localStorage marker + form snapshot + cookie
    store) is wired into exit, switch, background, back/forward,
    reload and import entry; interactionState persists to disk and
    relaunch restores last profile + last page.
Exit code 0 = all good. Run from the source root.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
main = (ROOT / 'main.m').read_text(encoding='utf-8')
guide = (ROOT / 'www/index.html').read_text(encoding='utf-8')
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


def body_of(sig):
    # Skip interface declarations: implementation has '{' before ';'.
    start = 0
    while True:
        i = main.index(sig, start)
        seg = main[i:i + 400]
        brace, semi = seg.find('{'), seg.find(';')
        if brace != -1 and (semi == -1 or brace < semi):
            break
        start = i + 1
    j = main.index('\n- (', i + 1) if '\n- (' in main[i + 1:] else len(main)
    return main[i:j]


# --- dock keys -------------------------------------------------------
keys_block = main[main.index('NSArray<NSArray<NSString *> *> *keys'):]
keys_block = keys_block[:keys_block.index('];')]
for symbol in ('chevron.left', 'chevron.right', 'arrow.clockwise',
               'house.fill', 'square.and.arrow.down', 'square.on.square',
               'gearshape.fill'):
    check(symbol in keys_block, f'dock key symbol present: {symbol}')
check(keys_block.count('@[@"') == 7, 'dock has exactly 7 keys')
tap = body_of('- (void)dockButtonTapped:')
for tag in range(7):
    check(f'case {tag}:' in tap, f'dockButtonTapped handles tag {tag}')
check('exitToHome' in tap, 'Home key (tag 3) wired to exitToHome')
check('resumeCurrentSite' in tap, 'Back on Home resumes the site')
check('返回键：没有上一页，弹出退出选择' in tap,
      'Back with no history shows exit choices (not a dead key)')
check('goBack' in tap and 'goForward' in tap, 'Back/Forward use web history')
check('presentImportSheet' in tap and 'presentProfileManager' in tap
      and 'presentSettings' in tap, 'Import/Profiles/Settings wired')
check('dockButtons[5] setBadgeCount' in main, 'profile badge on tag 5')
check('button.tag == 5' in main and 'button.tag == 6' in main,
      'long-press indices updated (profiles=5, settings/tools=6)')
check('7 * keyH + 17' in main and 'maxKeyH' in main,
      'capsule height = 7 keys, shrinks to fit safe area')
check('cancelsTouchesInView = NO' in main,
      'capsule tap still cannot swallow key touches')

# --- data safety -----------------------------------------------------
check('nonPersistent' not in main, 'no nonPersistent data store anywhere')
check('dataStoreForIdentifier' in main, 'per-profile persistent data store kept')
for sig in ('- (void)exitToHomeWithMessage:', '- (void)flushPageDataWithReason:',
            '- (void)appDidEnterBackground', '- (void)appWillTerminate'):
    b = body_of(sig)
    check('removeData' not in b and 'removeItemAtPath' not in b,
          f'{sig} clears no data')
flush = body_of('- (void)flushPageDataWithReason:')
for needle in ('htmlshell:save', '__htmlshell_flush__', 'localStorage.setItem',
               'localStorage.getItem', 'formSnapshotPathForProfileID',
               'getAllCookies', 'password'):
    check(needle in flush, f'flush contains {needle}')
check('interaction-state.data' in main and 'writeToFile' in body_of('- (void)saveInteractionState'),
      'interactionState persisted to disk')
check('interactionStatePathForProfileID' in body_of('- (void)loadCurrentProfilePage'),
      'relaunch restores interactionState from disk')
check('lastURL' in body_of('- (void)loadCurrentProfilePage'),
      'relaunch restores last URL')
for sig, why in (('- (void)exitToHomeWithMessage:', 'exit'),
                 ('- (void)switchToProfileID:(NSString *)profileID\n               completion:', 'switch'),
                 ('- (void)appWillResignActive', 'resign-active'),
                 ('- (void)appDidEnterBackground', 'background'),
                 ('- (void)reloadCurrentPage', 'reload'),
                 ('- (void)presentImportSheetWithInitialAction:', 'import entry')):
    check('flushPageDataWithReason' in body_of(sig), f'flush wired into {why}')
check(tap.count('flushPageDataWithReason') >= 2,
      'flush wired into Back and Forward')
check('guideHasSite' in main and '{{HAS_SITE}}' in guide
      and "shell('resume')" in guide,
      'guide/home page offers resume when a site exists')
check('resume' in body_of('didReceiveScriptMessage:(WKScriptMessage *)message {\n    NSDictionary'),
      'guide bridge handles resume action')

# --- P0 create-profile audit + crash capture -------------------------
create = body_of('- (NSMutableDictionary *)createProfileWithName:')
check('dirError' in create and 'return nil' in create,
      'create profile checks directory error, returns nil on failure')
check(create.index('createDirectoryAtPath') < create.index('addObject'),
      'profile directory created before index entry is added')
check('.invalid-profile' in main, 'nil profile id path guard present')
check('dataStoreForIdentifier' in main and '@catch' in body_of('- (void)rebuildWebViewAndLoad'),
      'per-profile data store creation wrapped in @try/@catch')
check('profileAtIndexPath' in main, 'profile list row access bounds-checked')
check('deleteProfile:profile completion:' in main,
      'profile list reloads after async deletion lands')
for needle in ('NSSetUncaughtExceptionHandler', 'HSSignalHandler',
               'HTMLShell-crash.log', 'backtrace_symbols_fd',
               'shell.sessionRunning', 'HSPreviousCrashText'):
    check(needle in main, f'crash capture present: {needle}')
check('HSInstallCrashHandlers();' in main.split('int main(')[1],
      'crash handlers installed in main() before UIApplicationMain')

print()
if failures:
    print(f'{len(failures)} FAILURES')
    sys.exit(1)
print('ALL DOCK/DATA CHECKS OK')
