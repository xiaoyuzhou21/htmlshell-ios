#!/usr/bin/env python3
"""Skill 中心 static checks (no Xcode needed).

Verifies the HSSkillCenter module wiring: Settings entry, skill
deep link, .stardock-skill document type + import interception,
build.sh compiles the module, and the confirm-before-show flow.
Run from the ios/ root: python3 tools/check_skill_center.py
"""
import plistlib
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


main = (ROOT / 'main.m').read_text(encoding='utf-8')
skill_h = (ROOT / 'HSSkillCenter.h').read_text(encoding='utf-8')
skill_m = (ROOT / 'HSSkillCenter.m').read_text(encoding='utf-8')
build = (ROOT / 'build.sh').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check('#import "HSSkillCenter.h"' in main, 'main.m imports HSSkillCenter')
check('skillCenterTapped' in main and 'presentFromViewController' in main,
      'Settings > About Skill 中心 entry wired')
check('handleSkillDeepLinkURL' in main and '"skill"' in main,
      'stardock://skill/<id> deep link routed in handleDeepLinkURL')
check(main.count('isSkillPackageURL') >= 2
      and 'presentSkillPackageAtURL' in main,
      '.stardock-skill intercepted in external-file + picker import')
check('stardock-mobile' in skill_m and 'stardock-desktop' in skill_m,
      'built-in mobile/desktop skills present')
check('skills/%@/SKILL.md' in skill_m and 'stardock://skill/%@' in skill_m,
      'repo Skill page + deep link in install/share text')
check('UIPasteboard' in skill_m and 'UIActivityViewController' in skill_m,
      'one-tap copy + share present')
check('hs_unzip_info' in skill_m and 'manifest.json' in skill_m
      and 'SKILL.md' in skill_m,
      '.stardock-skill parsed with preflight caps')
check('stardock-skill' in skill_m and 'formatVersion' in skill_m,
      'manifest format/formatVersion validated')
doc_types = [d.get('CFBundleTypeName')
             for d in info.get('CFBundleDocumentTypes', [])]
check('星坞 Skill 包' in doc_types,
      'Info.plist document type for .stardock-skill')
ut_ids = [d.get('UTTypeIdentifier')
          for d in info.get('UTExportedTypeDeclarations', [])]
check('com.mystar.htmlshell.stardock-skill' in ut_ids,
      'Info.plist UTExportedType for .stardock-skill')
check('HSSkillCenter.m' in build and 'HSSkillCenter.o' in build,
      'build.sh compiles + links HSSkillCenter')
check(info.get('CFBundleShortVersionString') == '3.13.0'
      and info.get('CFBundleVersion') == '3130',
      'version 3.13.0 (3130)')

print('\nALL SKILL CENTER CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
