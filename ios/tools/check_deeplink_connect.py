#!/usr/bin/env python3
"""v3.9 deep-link import + LAN connection-method static checks.

Verifies: stardock:// URL scheme registration, document types for
.stardock/.html/.zip open-in import, confirm-first deep-link handling
(import url=/text=/html=/name=, join, no local-file parameter), and
the five LAN connection methods (mDNS / QR scan / manual IP+code /
hotspot guide / USB fallback) with last-method memory and
next-method recommendation. Run from the source root:
    python3 tools/check_deeplink_connect.py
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
lan = (ROOT / 'HSLAN.m').read_text(encoding='utf-8')
build = (ROOT / 'build.sh').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check(info['CFBundleShortVersionString'] == '3.15.0'
      and info['CFBundleVersion'] == '3150', 'version 3.15.0 (3150)')

url_types = info.get('CFBundleURLTypes', [])
schemes = [s for t in url_types for s in t.get('CFBundleURLSchemes', [])]
check('stardock' in schemes, 'Info.plist: stardock:// URL scheme')
check(any(t.get('CFBundleURLName') == 'com.mystar.htmlshell.deeplink'
          for t in url_types), 'Info.plist: deep-link URL name')

doc_utis = [u for t in info.get('CFBundleDocumentTypes', [])
            for u in t.get('LSItemContentTypes', [])]
for uti, msg in [
    ('com.mystar.htmlshell.stardock', '.stardock document type'),
    ('public.html', '.html document type'),
    ('public.zip-archive', '.zip document type'),
    ('com.mystar.htmlshell.backup', '.htmlshell backup document type'),
    ('public.folder', 'folder document type'),
]:
    check(uti in doc_utis, f'Info.plist: {msg}')
exported = {t.get('UTTypeIdentifier'): t
            for t in info.get('UTExportedTypeDeclarations', [])}
stardock_uti = exported.get('com.mystar.htmlshell.stardock', {})
exts = stardock_uti.get('UTTypeTagSpecification', {}) \
    .get('public.filename-extension', [])
check('stardock' in exts, 'Info.plist: .stardock filename extension')

for needle, msg in [
    ('handleDeepLinkURL', 'deep-link entry point'),
    ('handleIncomingURL', 'file + deep-link routing'),
    ('UIApplicationLaunchOptionsURLKey', 'cold-start URL handling'),
    ('deepLinkRemoteURL', 'import?url= source'),
    ('deepLinkText', 'import?text=/html= source'),
    ('deepLinkName', 'import name= suggestion'),
    ('params[@"file"]', 'deep link cannot name local files'),
    ('presentImportSheetWithExternalURL', 'open-in confirm sheet'),
    ('confirmExternalTapped', 'confirm-first import tap'),
    ('askPackageImportConfirmation',
     '.stardock permission dialog stays in pipeline'),
    ('joinParametersFromURLString', 'join deep-link parsing'),
    ('handleOpenProfileDeepLinkURL', 'open?profile= home-screen direct link'),
    ('presentHomeScreenShortcutGuideForProfile', 'add-to-home-screen guide'),
    ('homeScreenShortcutURLStringForProfileID', 'shortcut link builder'),
]:
    check(needle in main, f'main.m: {msg}')

for needle, msg in [
    ('joinHost:', 'direct join by IP:port + code'),
    ('joinURLString', 'host join invite link'),
    ('joinParametersFromURLString', 'join link parser'),
    ('hostAddress', 'host LAN IP display'),
    ('getifaddrs', 'LAN interface enumeration'),
    ('AVCaptureMetadataOutput', 'AVFoundation QR scanner'),
    ('AVMetadataObjectTypeQRCode', 'QR metadata type'),
    ('CIQRCodeGenerator', 'CoreImage QR rendering'),
    ('lan.connectMethod', 'last connection method remembered'),
    ('nextConnectMethodTitle', 'failure recommends next method'),
    ('presentManualJoin', 'manual IP + code entry'),
    ('presentHotspotGuide', 'hotspot direct guide'),
    ('presentUSBGuide', 'USB file-transfer fallback guide'),
    ('@"mdns"', 'method: auto-discovery'),
    ('@"qr"', 'method: QR scan'),
    ('@"manual"', 'method: manual'),
    ('@"hotspot"', 'method: hotspot'),
    ('@"usb"', 'method: USB fallback'),
]:
    check(needle in lan, f'HSLAN.m: {msg}')

check('-framework CoreImage' in build, 'build.sh: CoreImage linked')
check('-framework AVFoundation' in build, 'build.sh: AVFoundation linked')
check("'stardock' + suffix" in build,
      'build.sh: clone builds get stardock<N>:// scheme')

print('\nALL DEEP-LINK/CONNECT CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
