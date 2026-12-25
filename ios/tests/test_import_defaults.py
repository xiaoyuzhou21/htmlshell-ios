#!/usr/bin/env python3
"""Import-default + WeChat-compatibility static checks.

Verifies, without an iOS SDK:
  * external sources (share sheet / open-in file, deep-link
    download, deep-link HTML) pre-select 新建配置导入
    (segment 1) unconditionally -- not only when a deep-link
    name= suggestion is present -- and pre-fill the new-profile
    name from the file name / deep-link name / HTML title;
  * in-app imports keep the 覆盖当前配置 (segment 0) default;
  * the target pill stops naming the current profile while
    新建 is selected;
  * content sniffing (ZIP magic PK, HTML markers) backs up the
    extension in the import pipeline, the document-picker gate
    and download naming, so WeChat-forwarded files that lost
    their extension (or gained file.html.1 / mmexport<ts>)
    still import, with .stardock manifest recognition intact;
  * the in-app import page carries WeChat guidance copy in
    both Localizable tables.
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
zh = (ROOT / 'zh-Hans.lproj/Localizable.strings').read_text(encoding='utf-8')
en = (ROOT / 'en.lproj/Localizable.strings').read_text(encoding='utf-8')

# --- External import defaults to a new profile -------------------
m = re.search(r'if \(hasExternalSource\) \{(.*?)\} else if '
              r'\(self\.initialAction\)', main, re.S)
check(m is not None, 'viewDidLoad: external-source branch found')
branch = m.group(1) if m else ''
check('self.targetModeSeg.selectedSegmentIndex = 1;' in branch,
      'external import: pre-selects 新建配置导入 (segment 1)')
check('if (self.deepLinkName.length)' not in branch,
      'external import: new-profile default is not gated on name=')
for needle, msg in [
    ('suggestedName = self.deepLinkName',
     'external import: deep-link name= pre-fills the name field'),
    ('HSSuggestedProfileNameForFileName(\n                '
     'self.externalURL.lastPathComponent)',
     'external import: shared file name pre-fills the name field'),
    ('self.deepLinkRemoteURL.lastPathComponent',
     'external import: deep-link URL file name pre-fills'),
    ('HSSuggestedProfileNameForHTMLText(self.deepLinkText)',
     'external import: deep-link HTML title pre-fills'),
    ('self.nameFieldForNew.text = suggestedName',
     'external import: suggested name written to the name field'),
    ('[self targetModeChanged];',
     'external import: target UI refreshed after pre-selection'),
]:
    check(needle in branch, msg)

# In-app import keeps the overwrite-current default.
check('self.targetModeSeg.selectedSegmentIndex = 0;' in main,
      'in-app import: segment still defaults to 覆盖当前配置 (0)')
check(main.count('selectedSegmentIndex = 1') >= 2,
      'segment 1 also reachable from overwrite-confirm dialog')

# Target pill must not keep naming the current profile under 新建.
check('目标：新建配置（不覆盖当前配置）' in main,
      'target pill: 新建 state says current profile is untouched')
check('"目标：新建配置（不覆盖当前配置）" = '
      '"Target: new profile (current profile untouched)";' in en,
      'target pill: en translation present')

# --- Content sniffing (WeChat extension loss) --------------------
for needle, msg in [
    ('static NSString *HSImportSniffedKindAtPath',
     'sniffing: helper exists'),
    ("b[0] == 'P' && b[1] == 'K'", 'sniffing: ZIP magic PK checked'),
    ('0x03 && b[3] == 0x04', 'sniffing: PK\\x03\\x04 local header'),
    ('0x05 && b[3] == 0x06', 'sniffing: PK\\x05\\x06 empty archive'),
    ('@"<!doctype html"', 'sniffing: HTML doctype marker'),
    ('@"<html"', 'sniffing: <html marker'),
    ('hasPrefix:@"mmexport"',
     'name suggestion: mmexport temp names dropped'),
]:
    check(needle in main, msg)

# Pipeline: sniffed kind decides the branch, manifest still read.
for needle, msg in [
    ('NSString *sniffedKind = (exists && !isDir)',
     'pipeline: sniffs the source file'),
    ('BOOL isHTMLImport = !isDir && (sniffedHTML ||',
     'pipeline: HTML content imports as HTML regardless of name'),
    ('BOOL isArchiveImport = isDir || sniffedZip ||',
     'pipeline: ZIP content imports as archive regardless of name'),
    ('} else if (isHTMLImport) {', 'pipeline: HTML branch uses sniff'),
    ('} else if (isArchiveImport) {',
     'pipeline: archive branch uses sniff'),
    ('HSPackageManifestAtStaging(',
     'pipeline: .stardock manifest recognized after extraction'),
]:
    check(needle in main, msg)

# Picker gate + download naming use the same fallback.
check(main.count('HSImportSniffedKindAtPath(') >= 4,
      'sniffing wired into pipeline + picker + download naming')
check('[sniffedKind isEqualToString:@"html"]' in main
      and '[sniffedKind isEqualToString:@"zip"]' in main,
      'picker gate: sniffed HTML/ZIP pass the extension gate')
check('HSImportSniffedKindAtPath(location.path)' in main,
      'download naming: sniffs downloaded bytes')

# --- WeChat guidance copy ----------------------------------------
guide_key = ('从微信导入：微信里点开文件 → 右上角 … → 用其他应用打开 → '
             '选星坞。分享/打开方式进来的文件默认新建配置导入，'
             '不会覆盖当前配置（也可在上方改选覆盖）。'
             '文件名丢了扩展名也没关系，星坞会按内容识别 '
             'HTML / ZIP / 星坞包。')
check(guide_key in main, 'import page: WeChat guidance shown')
check(f'"{guide_key}" = "{guide_key}";' in zh,
      'import page: WeChat guidance zh entry')
check(f'"{guide_key}" = "Importing from WeChat:' in en,
      'import page: WeChat guidance en entry')

print('\nALL IMPORT-DEFAULT TESTS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
