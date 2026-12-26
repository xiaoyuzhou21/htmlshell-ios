#!/usr/bin/env python3
"""v3.6.1 GitHub links + update self-check static checks.

No iOS SDK needed. Verifies version bump, About-row wiring (real
selectors, system-browser open, pasteboard copy), the GitHub
latest-Release request shape (User-Agent, 8s timeout), asset-first
version comparison (StarDock-X.Y.Z-unsigned.ipa before tag_name
fallback, so a desktop-only Release cannot false-alarm iOS), the
ignored-tag persistence, and the delayed silent launch check.
A small Python mirror of the version/asset parsing pins the
comparison semantics the Objective-C helpers implement.
"""
import plistlib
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
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))
check(info.get('CFBundleShortVersionString') == '3.23.0'
      and info.get('CFBundleVersion') == '3230', 'version 3.23.0 (3230)')

URLS = [
    'https://github.com/xiaoyuzhou21/htmlshell-ios',
    'https://github.com/xiaoyuzhou21/htmlshell-ios/releases/latest',
    'https://github.com/xiaoyuzhou21/htmlshell-ios/issues',
    'https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json',
    'https://xiaoyuzhou21.github.io/htmlshell-ios/',
    'https://api.github.com/repos/xiaoyuzhou21/htmlshell-ios/releases/latest',
    'https://github.com/xiaoyuzhou21/stardock-games',
    'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/README.md',
]
for url in URLS:
    check(f'@"{url}"' in main, f'URL constant present: {url}')

# About rows: button titles + selector names wired, methods defined.
for title, selector in [
        ('检查更新', 'checkUpdateTapped'),
        ('主仓库 GitHub', 'githubRepoTapped'),
        ('精选仓库（星坞精选内容）', 'gamesRepoTapped'),
        ('国内镜像（打不开 GitHub 时）', 'mirrorRepoTapped'),
        ('最新 Release（下载）', 'latestReleaseTapped'),
        ('反馈问题（Issue）', 'githubIssuesTapped'),
        ('复制安装源地址', 'copyInstallSourceTapped'),
        ('安装页', 'installPageTapped')]:
    wired = f'@"{selector}"' in main or f'@selector({selector})' in main
    check(f'NSLocalizedString(@"{title}", nil)' in main and wired,
          f'About row wired: {title} -> {selector}')
    check(f'- (void){selector} ' in main or f'- (void){selector} {{' in main
          or f'- (void){selector}\n' in main,
          f'selector implemented: {selector}')
check('action:@selector(checkUpdateTapped)' in main,
      'check-update button addTarget checkUpdateTapped')
check('[b addTarget:self action:NSSelectorFromString(link[2])' in main,
      'link rows addTarget via selector table')
check('openURL:url options:@{}' in main,
      'links open via UIApplication openURL (system browser)')
check('UIPasteboard.generalPasteboard.string = kHSInstallSourceURL' in main,
      'install source copied to pasteboard')
check('NSLocalizedString(@"安装源地址已复制", nil)' in main,
      'copied prompt shown')

# Update request shape.
check('timeoutInterval:8' in main, 'update request timeout 8s')
check('forHTTPHeaderField:@"User-Agent"' in main
      and 'StarDock/%@ (iOS)' in main, 'update request User-Agent')
check('release[@"tag_name"]' in main and 'release[@"assets"]' in main
      and 'release[@"html_url"]' in main,
      'parses tag_name / assets / html_url')
check('@"StarDock-"' in main and '@"-unsigned.ipa"' in main,
      'iOS asset name pattern StarDock-X.Y.Z-unsigned.ipa')
finish = main[main.index('finishUpdateCheckWithData'):]
check(finish.index('HSIOSVersionFromReleaseAssets(release[@"assets"])')
      < finish.index('if (!candidate && tag)'),
      'asset version preferred, tag only as fallback')
check('HSCompareVersions(candidate, currentVersion)' in main
      and 'NSOrderedDescending' in main,
      'reminds only when candidate > current (numeric segments)')

# Reminder actions + ignored tag + manual/silent behaviour.
for key in ['发现新版本 %@', '去下载', '稍后', '不再提醒此版本',
            '已是最新版本（%@）', '检查更新失败，请检查网络后重试']:
    check(f'NSLocalizedString(@"{key}", nil)' in main,
          f'update UI string: {key}')
check('kUpdateIgnoredTag = @"update.ignoredTag"' in main
      and 'setObject:tag\n                                                forKey:kUpdateIgnoredTag' in main,
      'ignored tag persisted in NSUserDefaults')
check('if (!anyManual && [ignored isEqualToString:tag]) return;' in main,
      'ignored tag silences launch check, manual still shows')
check('[weakSelf checkForUpdateManual:NO completion:nil]' in main
      and 'dispatch_after(dispatch_time(DISPATCH_TIME_NOW,' in main,
      'delayed silent check after launch')
check('[self.shell checkForUpdateManual:YES completion:restore]' in main,
      'manual check from Settings About')

# Localization: new keys in both tables (set equality itself is
# covered by check_localizations.py).
for lang in ('zh-Hans', 'en'):
    table = (ROOT / f'{lang}.lproj' / 'Localizable.strings').read_text(
        encoding='utf-8')
    missing = [k for k in ['检查更新', '主仓库 GitHub', '精选仓库（星坞精选内容）',
                           '国内镜像（打不开 GitHub 时）', '最新 Release（下载）',
                           '反馈问题（Issue）', '复制安装源地址', '安装页',
                           '正在检查更新…', '已是最新版本（%@）',
                           '检查更新失败，请检查网络后重试',
                           '安装源地址已复制', '发现新版本 %@', '去下载',
                           '稍后', '不再提醒此版本']
               if f'"{k}" =' not in table]
    check(not missing, f'{lang}: v3.6.1 keys present (missing={missing})')

# Python mirror of HSVersionComponents / HSCompareVersions /
# HSIOSVersionFromReleaseAssets semantics.
def components(v):
    if not isinstance(v, str):
        return None
    v = v.strip()
    if v[:1] in ('v', 'V'):
        v = v[1:]
    m = re.match(r'\d+(?:\.\d+)*', v)
    if not m or (len(v) > m.end() and v[m.end()] == '.'):
        return None
    return [int(x) for x in m.group(0).split('.')]


def compare(a, b):
    ca, cb = components(a), components(b)
    if not ca or not cb:
        return 0
    n = max(len(ca), len(cb))
    ca += [0] * (n - len(ca))
    cb += [0] * (n - len(cb))
    return (ca > cb) - (ca < cb)


def ios_asset_version(assets):
    best = None
    for item in assets or []:
        name = item.get('name') if isinstance(item, dict) else None
        if not isinstance(name, str):
            continue
        if not (name.startswith('StarDock-')
                and name.endswith('-unsigned.ipa')):
            continue
        cand = name[len('StarDock-'):-len('-unsigned.ipa')]
        if not re.fullmatch(r'[0-9.]+', cand) or not components(cand):
            continue
        if best is None or compare(cand, best) > 0:
            best = cand
    return best


check(compare('3.6.1', '3.6.1') == 0, 'mirror: equal versions')
check(compare('3.6', '3.6.0') == 0, 'mirror: missing segment = 0')
check(compare('3.6.1', '3.6') > 0, 'mirror: 3.6.1 > 3.6')
check(compare('3.23.0', '3.9.9') > 0, 'mirror: numeric, not lexical')
check(compare('v3.7.0', '3.6.1') > 0, 'mirror: tag v-prefix stripped')
check(components('abc') is None and components('3..1') is None,
      'mirror: unparseable versions rejected')
check(ios_asset_version([
        {'name': 'StarDock-3.7.0-unsigned.ipa'},
        {'name': 'StarDock-3.7.0.dmg'},
        {'name': 'stardock-3.7.0.apk'}]) == '3.7.0',
      'mirror: iOS asset version extracted')
check(ios_asset_version([{'name': 'StarDock-9.9.9.dmg'}]) is None,
      'mirror: desktop-only release has no iOS asset (tag fallback)')
check(ios_asset_version([
        {'name': 'StarDock1-3.7.0-unsigned.ipa'}]) is None,
      'mirror: clone IPA does not count as main iOS asset')

# 国内便利：镜像优先竞速 + 离线缓存 + 优选线路 + 包缓存
for marker in ['fastly.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json',
               'gcore.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json',
               'cdn.statically.io/gh/xiaoyuzhou21/htmlshell-ios/main/version.json',
               'startUpdateRaceRound', 'finishUpdateRaceStale',
               'kHSNetPrefHost', 'kHSUpdateCacheCandidate',
               'HSMirrorCandidateURLs', 'catalogCachePathForSHA256',
               'storeCatalogCacheFromPath', 'hsImportStage']:
    check(marker in main, f'net-convenience marker: {marker}')
sources_seg = main[main.index('HSUpdateCheckSources(void) {'):]
check(sources_seg.index('jsdelivr-fastly')
      < sources_seg.index('github-api'),
      'mirror-first: jsdelivr nodes before github-api')
check(main.index('@"name": @"jsdelivr"')
      < main.index('@"name": @"github-api"'),
      'mirror-first race order in source table')

guide = (ROOT / 'www/index.html').read_text(encoding='utf-8')
catalog = (ROOT / 'www/catalog.html').read_text(encoding='utf-8')
for name, text in [('guide home', guide), ('catalog', catalog)]:
    for url in ['https://github.com/xiaoyuzhou21/htmlshell-ios',
                'https://github.com/xiaoyuzhou21/stardock-games',
                'https://xiaoyuzhou21.github.io/htmlshell-ios/',
                'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/README.md']:
        check(url in text, f'{name} visible link: {url}')

print('\nALL UPDATE/LINK CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
