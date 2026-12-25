#!/usr/bin/env python3
"""Localization self-check for HTML Shell (no Xcode needed).

Verifies, for zh-Hans + en:
  * every NSLocalizedString key in main.m exists in both
    Localizable.strings files, with no extra/stale entries;
  * format specifiers (%@, %ld, %lld, %lu, %d, %.1f, %%) match between
    each key and its translation;
  * no user-facing CJK string literal in main.m bypasses
    NSLocalizedString;
  * InfoPlist.strings in both languages cover the same keys, including
    every NS*UsageDescription declared in Info.plist;
  * the guide page (www/index.html) zh/en string tables have identical
    keys and cover every data-i18n* attribute used in the markup.
Exit code 0 = all good. Run from the source root:
    python3 tools/check_localizations.py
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


def decode(t):
    return t.replace('\\"', '"').replace('\\n', '\n').replace('\\\\', '\\')


def parse_strings(path):
    text = path.read_text(encoding='utf-8')
    text = re.sub(r'/\*.*?\*/', '', text, flags=re.S)
    pairs = re.findall(r'"((?:\\.|[^"\\])*)"\s*=\s*"((?:\\.|[^"\\])*)"\s*;', text)
    leftover = re.sub(r'"(?:\\.|[^"\\])*"\s*=\s*"(?:\\.|[^"\\])*"\s*;', '', text)
    check(leftover.strip() == '', f'{path.relative_to(ROOT)}: .strings syntax clean')
    return {decode(k): decode(v) for k, v in pairs}


def specs(s):
    return re.findall(r'%%|%(?:lld|ld|lu|d|@|\.1f)', s)


main = (ROOT / 'main.m').read_text(encoding='utf-8')
code_keys = [decode(m.group(1)) for m in
             re.finditer(r'NSLocalizedString\(@"((?:\\.|[^"\\])*)"', main)]
check(len(code_keys) > 0, f'main.m: {len(code_keys)} NSLocalizedString call sites, '
                          f'{len(set(code_keys))} unique keys')

stripped = re.sub(r'NSLocalizedString\(@"(?:\\.|[^"\\])*", nil\)', '', main)
stray = [m.group(1) for m in re.finditer(r'@"((?:\\.|[^"\\])*)"', stripped)
         if re.search(r'[\u4e00-\u9fff]', m.group(1))]
check(not stray, f'main.m: no CJK literal bypasses NSLocalizedString {stray[:3]}')

tables = {}
for lang in ('zh-Hans', 'en'):
    tables[lang] = parse_strings(ROOT / f'{lang}.lproj' / 'Localizable.strings')
    check(set(tables[lang]) == set(code_keys),
          f'{lang}.lproj/Localizable.strings: {len(tables[lang])} entries, '
          f'key set matches code '
          f'(missing={sorted(set(code_keys) - set(tables[lang]))[:3]} '
          f'extra={sorted(set(tables[lang]) - set(code_keys))[:3]})')
    bad = [k for k in tables[lang] if specs(k) != specs(tables[lang][k])]
    check(not bad, f'{lang}: format specifiers match keys {bad[:3]}')

info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))
check(info.get('CFBundleLocalizations') == ['zh-Hans', 'en'],
      'Info.plist: CFBundleLocalizations = [zh-Hans, en]')
check(info.get('CFBundleDevelopmentRegion') == 'en',
      'Info.plist: CFBundleDevelopmentRegion = en (fallback language)')
usage = sorted(k for k in info if k.endswith('UsageDescription'))
info_tables = {lang: parse_strings(ROOT / f'{lang}.lproj' / 'InfoPlist.strings')
               for lang in ('zh-Hans', 'en')}
check(set(info_tables['zh-Hans']) == set(info_tables['en']),
      'InfoPlist.strings: same keys in both languages')
for lang, table in info_tables.items():
    check(all(k in table for k in usage) and 'CFBundleDisplayName' in table,
          f'{lang} InfoPlist.strings: display name + all {len(usage)} usage descriptions')

guide = (ROOT / 'www' / 'index.html').read_text(encoding='utf-8')
used = set(re.findall(r'data-i18n(?:-html|-aria)?="(\w+)"', guide))
tables_js = {}
for lang in ('zh', 'en'):
    m = re.search(r'\b%s: \{(.*?)\n    \}' % lang, guide, re.S)
    tables_js[lang] = (set(re.findall(r'^\s+(\w+):', m.group(1), re.M))
                       if m else set())
check(tables_js['zh'] == tables_js['en'],
      f'guide page: zh/en tables identical keys ({len(tables_js["zh"])} strings)')
check(used <= tables_js['zh'],
      f'guide page: all {len(used)} data-i18n keys defined '
      f'(missing={sorted(used - tables_js["zh"])})')
check('{{SHELL_LANG}}' in guide and 'navigator.language' in guide,
      'guide page: native language injection + navigator.language fallback')

print('\nALL LOCALIZATION CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
