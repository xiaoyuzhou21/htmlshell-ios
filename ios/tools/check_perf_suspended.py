#!/usr/bin/env python3
"""v3.5 static checks: perf tiers, suspended preview + expand/collapse, compat fixes."""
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
check(info['CFBundleShortVersionString']=='3.24.2' and info['CFBundleVersion']=="3242",'version 3.24.2 (3242)')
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
 ('ui.suspendedExpanded','suspended expand/collapse persisted key'),
 ('kSuspendedExpanded: @YES','suspended section expanded by default'),
 ('suspendedHeaderButton','whole header row is the toggle button'),
 ('kSuspendedHeaderHeight = 44','header touch row >= 44pt'),
 ('suspendedHeaderTapped:','header tap toggles expand/collapse'),
 ('CGAffineTransformMakeRotation(M_PI)','chevron rotates on toggle'),
 ('展开挂起的页面（%lu）','expand a11y label with count'),
 ('收起挂起的页面（%lu）','collapse a11y label with count'),
]:
    check(token in main,msg)
for token,msg in [
 ('HSPerformanceCore.h','performance core header included'),
 ('perf.mode','global performance mode key'),
 ('perfMode','per-profile performance mode override'),
 ('NSProcessInfoThermalStateDidChangeNotification','thermal state listener'),
 ('NSProcessInfoPowerStateDidChangeNotification','low-power listener'),
 ('HSPerfModeChangedNotification','perf mode change notification'),
 ('hs_perf_governor_update','thermal governor with recovery dwell'),
 ('HSApplyAnimationFrameRate','native animation frame-rate cap'),
 ('HSPerfApplyURLCacheBudget','URL cache budget per mode'),
 ('hs_perf_background_defer_minutes','background sync thermal deferral'),
 ('HSCharsetForFileCached','charset sniff cache'),
 ('scheme_fast_path_kb','app:// small-file fast path'),
 ('CADisableMinimumFrameDurationOnPhone','ProMotion frame duration unlocked'),
]:
    check(token in main or token in open(ROOT/'Info.plist',encoding='utf-8').read(),msg)
core=(ROOT/'HSPerformanceCore.h').read_text(encoding='utf-8')
for token,msg in [
 ('HS_PERF_RECOVERY_DWELL_SECONDS','recovery dwell constant'),
 ('hs_perf_floor','thermal/low-power floor'),
 ('hs_perf_params','per-mode cost budget'),
 ('hs_perf_glass_tier','glass tier per mode'),
]:
    check(token in core,msg)
check('nonPersistent' not in main,'no non-persistent data store')
check('malloc(cdSize' not in unz and 'free(cd)' not in unz,'unzip streams central directory')
check('llvm-strip' in build and '-Os' in build,'build -Os + strip')
check('INCLUDE_1024' in icons and 'quantize' in icons,'icons quantized, 1024 opt-in')
print('FAILURES',len(fails)) if fails else print('ALL PERF/SUSPENDED CHECKS OK')
sys.exit(1 if fails else 0)
