#!/usr/bin/env python3
"""CSS-compat regression checks ("CSS 没生效"专项).

Root causes under test (static, no iOS SDK needed):
  * protocol-relative URLs (//cdn.example.com/a.css) inherit
    the app:// scheme and used to die as a silent 403 in the
    scheme handler; dotted hosts must 302 to https instead,
    profile hosts (p-<8hex>) must never redirect;
  * ETag was size+mtime only: re-import preserves archive
    mtime, so a same-length edited stylesheet kept the old
    validator and WebKit served stale CSS on 304; small files
    must carry a content hash in the ETag;
  * case-mismatched filenames (Style.css vs style.css) must
    resolve case-insensitively per path segment, mirroring
    Android/desktop;
  * stylesheet/script load failures must be diagnosed
    (documentStart error probe + native toast/log), never
    silent;
  * .css MIME is text/css and SPA fallback must not swallow
    asset-like paths (missing .css stays 404).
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

# --- protocol-relative redirect -----------------------------------
check('Protocol-relative URLs' in main,
      'scheme handler documents protocol-relative handling')
check('externalLike' in main and 'profileLike' in main,
      'dotted-host detection with profile-host exemption')
check(re.search(r'target\.scheme = localDev \? @"http" : @"https"',
                main) is not None,
      'redirect target is https (http for localhost dev)')
check('status:302' in main, 'protocol-relative answer is a 302')

# --- content-hash ETag ---------------------------------------------
check('1469598103934665603ULL' in main,
      'small-file ETag carries FNV-1a content hash')
check('2 * 1024 * 1024' in main,
      'content-hash ETag bounded to small files')
check('NSFileSystemFileNumber' in main,
      'large-file ETag includes inode')

# --- case-insensitive fallback --------------------------------------
check('Case-insensitive filename fallback' in main,
      'case-insensitive fallback present')
check('caseInsensitiveCompare:seg' in main,
      'fallback matches per path segment')

# --- resource-failure diagnostics -----------------------------------
check('sdResourceError' in main,
      'resource error bridge action present')
check('WKUserScriptInjectionTimeAtDocumentStart' in main,
      'error probe injected at documentStart')
check('_lastResourceErrorToast' in main,
      'resource error toast throttled')
check('外链需联网' in main and '包内可能缺这个文件' in main,
      'toast names likely cause (external vs missing local)')

# --- MIME / SPA fallback ---------------------------------------------
check('@"css": @"text/css"' in main, '.css MIME is text/css')
check('relativePath.pathExtension.length == 0' in main,
      'SPA fallback only for extensionless paths')

if failures:
    print(f'\n{len(failures)} FAILURES')
    sys.exit(1)
print('\nALL CSS-COMPAT CHECKS OK')
