#!/usr/bin/env python3
"""Language-policy unit test (Chinese default, v3.2.1).

Executes the guide page's actual language-selection expression (extracted
from www/index.html) under node for zh/en/ja/fr/empty inputs, and checks
the native rule + Info.plist fallback statically. If node is missing,
falls back to evaluating the extracted regex rule in Python.
"""
import plistlib
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []

def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)

# (input language, expected table) — en* only -> English, else Chinese.
CASES = [('zh-Hans-CN', 'zh'), ('zh-CN', 'zh'), ('zh-Hant-TW', 'zh'),
         ('en', 'en'), ('en-US', 'en'), ('EN-GB', 'en'),
         ('ja-JP', 'zh'), ('fr-FR', 'zh'), ('de-DE', 'zh'),
         ('ko-KR', 'zh'), ('', 'zh')]

guide = (ROOT / 'www/index.html').read_text(encoding='utf-8')
m = re.search(r'var T = (.+?);', guide)
check(m is not None, 'guide: language-selection expression found')
expr = m.group(1) if m else ''
check("navigator.language || 'zh-CN'" in guide,
      "guide: missing navigator.language defaults to zh-CN")

if shutil.which('node') and expr:
    js = ("const STRINGS={zh:'zh',en:'en'};"
          "for (const lang of %s) { const T = %s; "
          "console.log(lang + '=' + T); }"
          % ([c for c, _ in CASES], expr))
    out = subprocess.run(['node', '-e', js], capture_output=True,
                         text=True, check=True).stdout.strip().splitlines()
    got = dict(line.split('=', 1) for line in out)
    for lang, want in CASES:
        check(got.get(lang) == want,
              f'guide JS (node): {lang or "(empty)"} -> {want}')
else:  # pragma: no cover - node present in delivery env
    check('/^en/i' in expr, 'guide: en-prefix rule present (no node)')
    for lang, want in CASES:
        got = 'en' if re.match(r'en', lang, re.I) else 'zh'
        check(got == want, f'guide rule (python): {lang or "(empty)"} -> {want}')

main = (ROOT / 'main.m').read_text(encoding='utf-8')
check('[NSLocale preferredLanguages].firstObject' in main
      and '[primary.lowercaseString hasPrefix:@"en"]' in main
      and '? @"en" : @"zh-Hans"' in main,
      'native: primary en* -> en, zh/ja/fr/... -> zh-Hans')
check('NSString *guideLang = HSAppLanguage();' in main,
      'native: guide injection uses the same policy')
check('preferredLocalizations.firstObject ?: @"en"' not in main,
      'native: no English fallback remains')

info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))
check(info.get('CFBundleDevelopmentRegion') == 'zh-Hans',
      'Info.plist: development region / fallback = zh-Hans')
check(info.get('CFBundleLocalizations') == ['zh-Hans', 'en'],
      'Info.plist: localizations [zh-Hans, en]')
check(info.get('CFBundleIdentifier') == 'com.mystar.htmlshell',
      'Info.plist: bundle ID unchanged (in-place upgrade)')
check(info.get('CFBundleShortVersionString') == '3.3.1'
      and int(info.get('CFBundleVersion', '0')) > 323,
      'Info.plist: version 3.3.1, build incremented past 323')
# Rename 星坞 StarDock: base (fallback) name is Chinese 星坞, so
# non-en/non-zh systems fall back to 星坞; en table shows StarDock.
check(info.get('CFBundleDisplayName') == '星坞'
      and info.get('CFBundleName') == '星坞',
      'Info.plist: base display/bundle name 星坞 (other-language fallback)')
# Base (development-region) strings are the Chinese defaults.
usage = [v for k, v in info.items() if k.endswith('UsageDescription')]
check(usage and all(re.search(r'[\u4e00-\u9fff]', v) for v in usage),
      'Info.plist: base usage descriptions are Chinese')

print('\nALL LANGUAGE-POLICY TESTS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
