#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
""".stardock package format + copyright/license static checks (v3.7).

Verifies the manifest contract, import confirmation, runtime
permission gates, profile/home badges, and the PolyForm
Noncommercial copyright notices stay wired up. No iOS SDK needed.
Run from the source root:
    python3 tools/check_stardock_package.py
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
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check(info.get('CFBundleShortVersionString') == '3.17.0'
      and info.get('CFBundleVersion') == '3170', 'version 3.17.0 (3170)')
check('Copyright © 2026 xiaoyuzhou21' in
      info.get('NSHumanReadableCopyright', '')
      and 'PolyForm Noncommercial' in info.get('NSHumanReadableCopyright', ''),
      'Info.plist: NSHumanReadableCopyright with PolyForm notice')
doc_types = [t for d in info.get('CFBundleDocumentTypes', [])
             for t in d.get('LSItemContentTypes', [])]
check('com.mystar.htmlshell.stardock' in doc_types,
      'Info.plist: .stardock document type registered')
ut = {d.get('UTTypeIdentifier'): d
      for d in info.get('UTExportedTypeDeclarations', [])}
stardock_ut = ut.get('com.mystar.htmlshell.stardock', {})
exts = (stardock_ut.get('UTTypeTagSpecification', {})
        .get('public.filename-extension', []))
check(exts == ['stardock'], 'Info.plist: exported UT for .stardock')

for needle, msg in (
    ('HSPackageManifestAtStaging', 'manifest parser present'),
    ('@"formatVersion"', 'manifest formatVersion read'),
    ('askPackageImportConfirmation', 'import confirmation dialog'),
    ('@"stardock"', '.stardock extension recognised'),
    ('pkgPermissions', 'permissions stored on profile'),
    ('pkgName', 'package name stored on profile'),
    ('pkgVersion', 'package version stored on profile'),
    ('pkgIconPath', 'package icon path stored on profile'),
    ('pkgLan', 'package lan stored on profile'),
    ('HSProfilePackageIcon', 'package icon shown in lists'),
    ('HSProfileLANSupported', 'LAN badge shown in lists'),
    ('checkPackagePermission:@"location"', 'location gate'),
    ('@"camera"', 'camera gate (tier machine)'),
    ('@"microphone"', 'microphone gate (tier machine)'),
    ('authorizePermission:@"clipboard" forUse:YES',
     'clipboard bridge gate (tier machine)'),
    ('authorizePermission:@"downloads" forUse:YES',
     'downloads gate (tier machine)'),
    ('packageAllowsPermission:@"network"', 'network navigation gate'),
    ('authorizePermission:@"lan" forUse:YES',
     'LAN bridge gate (tier machine)'),
    ('checkPackagePermissionWithAlert:@"lan"', 'LAN host/join UI gate'),
    ('Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock',
     'copyright line in code/about'),
    ('PolyForm Noncommercial', 'PolyForm notice in code'),
):
    check(needle in main, f'main.m: {msg}')

for perm in ('network', 'lan', 'storage', 'camera', 'microphone',
             'location', 'clipboard', 'downloads', 'notifications'):
    check(f'@"{perm}"' in main, f'permission enum: {perm}')

for name in ('main.m', 'HSLAN.h', 'HSLAN.m', 'unzip_min.h', 'unzip_min.c',
             'zip_min.h', 'zip_min.c', 'make_icons.py'):
    head = '\n'.join((ROOT / name).read_text(encoding='utf-8')
                     .splitlines()[:3])
    check('Copyright © 2026 xiaoyuzhou21' in head
          and 'PolyForm Noncommercial' in head,
          f'{name}: copyright + PolyForm header')

license_text = (ROOT / 'LICENSE').read_text(encoding='utf-8')
check('PolyForm Noncommercial License 1.0.0' in license_text
      and 'Required Notice: Copyright © 2026 xiaoyuzhou21' in license_text
      and 'MIT License' not in license_text,
      'LICENSE: PolyForm Noncommercial, no MIT grant')

print('\nALL STARDOCK PACKAGE CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
