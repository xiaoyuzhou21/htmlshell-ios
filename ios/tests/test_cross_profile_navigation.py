#!/usr/bin/env python3
"""Cross-profile navigation alignment regression checks.

Bug: opening your own HTML could land on a bare
"403 已拒绝：跨配置访问" dead page when the page URL's app://
host belonged to another profile (copied app:// link, restored
history from before a switch, shortcut landing mid-switch).
The dead URL was then saved as the current profile's restore
point, so every reopen restored straight back into the 403.

Fix under test (static, no iOS SDK needed):
  * decidePolicyForNavigationAction intercepts main-frame
    app:// navigations to another existing profile and aligns
    by switching to that profile (own root/host/data store),
    preserving path/query/fragment and stripping any port;
  * unknown/deleted profile hosts get a native alert with a
    way back, never a dead page;
  * subframe cross-profile navigation is cancelled
    (isolation unchanged);
  * the scheme handler serves a friendly HTML page (with
    __sd_home/__sd_site way-back buttons) for document-like
    cross-profile requests, plain 403 for subresources;
  * saveInteractionState never saves another profile's
    app:// URL as this profile's restore point;
  * loadCurrentProfilePage discards a saved interaction
    state that points at another profile's origin.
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

# --- profileIDForHost reverse lookup -------------------------------
m = re.search(r'- \(NSString \*\)profileIDForHost:.*?\n\}\n', main, re.S)
check(m is not None, 'profileIDForHost: exists')
body = m.group(0) if m else ''
check('hostForProfileID:pid' in body,
      'profileIDForHost: matches against hostForProfileID')
check('lowercaseString' in body,
      'profileIDForHost: host compared case-insensitively')

# --- Navigation-policy alignment -----------------------------------
nav = re.search(
    r'decidePolicyForNavigationAction:.*?'
    r'decidePolicyForNavigationResponse:', main, re.S)
check(nav is not None, 'decidePolicyForNavigationAction: found')
nav = nav.group(0) if nav else ''
for needle, msg in [
    ('profileIDForHost:url.host',
     'nav: resolves target profile from URL host'),
    ('switchToProfileID:targetID completion:',
     'nav: aligns by switching to the target profile'),
    ('components.port = nil',
     'nav: explicit port normalized away'),
    ('__sd_home=1', 'nav: friendly-page home marker intercepted'),
    ('__sd_site=1', 'nav: friendly-page site marker intercepted'),
    ('loadGuideHomePage', 'nav: home marker loads guide home'),
    ('[self goHome]', 'nav: site marker goes to site home'),
    ('importInProgress',
     'nav: switch refused while an import is in progress'),
]:
    check(needle in nav, msg)
check(re.search(r'if \(!mainFrame\) \{\s*'
                r'decisionHandler\(WKNavigationActionPolicyCancel\)',
                nav) is not None,
      'nav: subframe cross-profile navigation cancelled')
check('这个页面属于另一个配置' in nav,
      'nav: unknown profile host explains itself (alert)')

# --- Scheme-handler friendly page ----------------------------------
serve = re.search(r'- \(void\)serveTask:.*?'
                  r'// CORS / cross-site', main, re.S)
check(serve is not None, 'serveTask: host-check branch found')
serve = serve.group(0) if serve else ''
for needle, msg in [
    ('Sec-Fetch-Dest', 'handler: document detection via Sec-Fetch-Dest'),
    ('text/html', 'handler: document detection via Accept'),
    ('__sd_home=1', 'handler: friendly page links back home'),
    ('__sd_site=1', 'handler: friendly page links to site home'),
    ('403 已拒绝：跨配置访问',
     'handler: subresource cross-profile reads still plain 403'),
]:
    check(needle in serve, msg)

# --- Restore-point poisoning guards --------------------------------
save = re.search(r'- \(void\)saveInteractionState \{.*?\n\}\n', main, re.S)
check(save is not None, 'saveInteractionState: found')
save = save.group(0) if save else ''
check('hostForProfileID:self.currentProfileID' in save,
      'save: app:// restore point only for own profile host')

load = re.search(r'- \(void\)loadCurrentProfilePage \{.*?'
                 r'- \(void\)dockScheduleAfterLoad', main, re.S)
check(load is not None, 'loadCurrentProfilePage: found')
load = load.group(0) if load else ''
check('页面恢复状态指向其他配置' in load,
      'load: cross-profile interaction state discarded')
check('clearSavedPageStateForProfileID' in load,
      'load: poisoned saved state cleared from disk')

if failures:
    print(f'{len(failures)} FAILURE(S)')
    sys.exit(1)
print('ALL CROSS-PROFILE NAVIGATION CHECKS OK')
