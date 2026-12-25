#!/usr/bin/env python3
"""Undeclared-permission model static checks (no iOS SDK needed).

Verifies plain ZIP / bare HTML / paste / share imports no longer
bypass permission confirmation or gain unrestricted runtime
permissions:
  * undeclared defaults are exactly network+storage;
  * packageAllowsPermission gates every profile by its effective
    set (no non-package early YES);
  * the import engine asks the undeclared confirmation on the
    inline (paste/clipboard), bare-HTML and plain-archive paths,
    and records the defaults + pkgUndeclared on plain import;
  * confirmation copy states the default limits and that this is
    not a complete sandbox, in both Localizable tables;
  * DevPush confirmation discloses undeclared defaults and is the
    only pre-confirmed path (undeclaredConfirmed).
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

m = re.search(r'HSUndeclaredDefaultPermissions\(void\) \{\s*'
              r'return @\[(.*?)\];', main, re.S)
check(m is not None and m.group(1).strip() == '@"network", @"storage"',
      'undeclared defaults are exactly network+storage')

m = re.search(r'- \(BOOL\)packageAllowsPermission:\(NSString \*\)permission \{.*?^\}',
              main, re.S | re.M)
body = m.group(0) if m else ''
check('HSProfileEffectivePermissions' in body,
      'packageAllowsPermission uses the effective permission set')
check('return YES' not in body and 'HSProfileIsPackage' not in body,
      'no non-package unrestricted early return')

check(main.count('askUndeclaredImportConfirmation:presenter') >= 3,
      'import engine confirms undeclared on inline/HTML/archive paths')
check('options[@"undeclaredConfirmed"]' in main,
      'pre-confirmed path is explicit (DevPush only)')
check(main.count('options[@"undeclaredConfirmed"] = @YES') == 1,
      'only DevPush marks undeclared as pre-confirmed')

check('p[@"pkgPermissions"] =\n                                HSUndeclaredDefaultPermissions();'
      in main or 'HSUndeclaredDefaultPermissions();' in main,
      'plain import records undeclared defaults')
check('p[@"pkgUndeclared"] = @YES;' in main,
      'plain import records pkgUndeclared')
check('[p removeObjectForKey:@"pkgUndeclared"];' in main,
      'package import clears pkgUndeclared')

for needle, msg in [
    ('导入未声明权限的内容？', 'undeclared confirmation title'),
    ('这不是完整沙箱', 'confirmation states not a complete sandbox'),
    ('局域网联机、相机、麦克风、定位、剪贴板、下载、通知默认拒绝',
     'confirmation lists denied sensitive permissions'),
    ('可访问网络，并使用本配置隔离的本地存储',
     'confirmation discloses network+storage baseline'),
]:
    check(needle in main and needle in zh, 'zh copy: ' + msg)
check('Import content without declared permissions?' in en,
      'en copy: undeclared confirmation title')
check('This is not a complete sandbox' in en,
      'en copy: not-a-complete-sandbox boundary')

check('plain HTML/ZIP imports keep the pre-v3.7 behaviour' not in main,
      'stale unrestricted-behaviour comment removed')
check('No manifest -> plain import' not in main,
      'stale no-dialog comment removed')

print()
if failures:
    print(f'{len(failures)} FAILURE(S)')
    sys.exit(1)
print('ALL PERMISSION CHECKS OK')
