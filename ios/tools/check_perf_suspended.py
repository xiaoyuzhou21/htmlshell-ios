#!/usr/bin/env python3
"""v3.4 static checks: perf tiers, suspended preview, compat fixes."""
import plistlib, sys
from pathlib import Path
ROOT = Path(__file__).resolve().parent.parent
main = (ROOT/'main.m').read_text(encoding='utf-8')
unz = (ROOT/'unzip_min.c').read_text(encoding='utf-8')
build = (ROOT/'build.sh').read_text(encoding='utf-8')
icons = (ROOT/'make_icons.py').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT/'Info.plist','rb'))
fails=[]
def check(cond,msg):
    print(('OK   ' if cond else 'FAIL ')+msg)
    if not cond: fails.append(msg)
check(info['CFBundleShortVersionString']=='3.4' and info['CFBundleVersion']=='340','version 3.4 (340)')
check(info['CFBundleIdentifier']=='com.mystar.htmlshell','Bundle ID unchanged')
for token,msg in [
 ('takeSnapshotWithConfiguration','suspended snapshot via takeSnapshot'),
 ('suspended-preview.jpg','snapshot stored per profile'),
 ('snapshotWidth','snapshot width capped'),
 ('UIImageJPEGRepresentation','snapshot JPEG compressed'),
 ('NSURLIsExcludedFromBackupKey','snapshot excluded from backup'),
 ('clearSuspendedStateForProfileID','snapshot cleanup wiring'),
 ('suspendedTitle','suspended title persisted'),
 ('ui.glassQuality','glass quality setting key'),
 ('shadowPath','glass shadowPath'),
 ('ensureDockCapsule','dock capsule lazy build'),
 ('ensureToast','toast lazy build'),
 ('ensureFindBar','find bar lazy build'),
 ('WKProcessPool','shared process pool'),
 ('__shellWatches','watchPosition placeholder ids'),
 ('__shellClipDone','clipboard receipt callback'),
 ('dataDetectorTypes','data detectors tiered'),
]:
    check(token in main,msg)
check('nonPersistent' not in main,'no non-persistent data store')
check('malloc(cdSize' not in unz and 'free(cd)' not in unz,'unzip streams central directory')
check('llvm-strip' in build and '-Os' in build,'build -Os + strip')
check('INCLUDE_1024' in icons and 'quantize' in icons,'icons quantized, 1024 opt-in')
print('FAILURES',len(fails)) if fails else print('ALL PERF/SUSPENDED CHECKS OK')
sys.exit(1 if fails else 0)
