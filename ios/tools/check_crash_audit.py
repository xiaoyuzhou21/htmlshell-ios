#!/usr/bin/env python3
"""Crash-audit regression checks (2026-12-25, P0x9/P1x18/P2x14).

Static guards for the type-validation / size-cap / backpressure
fixes that host C tests cannot cover (ObjC UI code). Each check
pins a specific audit finding so a future refactor cannot silently
reintroduce it. Run from the source root:
    python3 tools/check_crash_audit.py
"""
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
dev = (ROOT / 'HSDevPush.m').read_text(encoding='utf-8')
unzip = (ROOT / 'unzip_min.c').read_text(encoding='utf-8')

# P0-1/P0-2/P1-1 zip parser
check('size_t q' in unzip, 'ZIP64 extra loop uses size_t cursor (P0-2)')
check('O_NOFOLLOW' in unzip, 'extraction opens O_EXCL|O_NOFOLLOW')
check('crc != 0' not in unzip and 'crc!=0' not in unzip,
      'CRC always verified, no crc==0 bypass')

# P0-3 manifest size before read; P0-4/P0-5 profile.json typed
check('HSLimitedFileData' in main, 'size-capped file reads exist (P0-3)')
check('HSSanitizedProfile' in main, 'profile whitelist sanitizer (P1-2)')
check('.bad-%ld' in main, 'corrupt profile meta quarantined (P0-5)')

# P0-6 web bridge field types
check('HSStringValue(body[@"action"], 64)' in main,
      'script bridge action type-checked (P0-6)')
check('[body[@"on"] boolValue]' not in main and
      '[body[@"playing"] boolValue]' not in main,
      'fullscreen/video booleans type-checked (P0-6)')

# P0-7/P0-8 LAN unauthenticated fields
check('HSLANBoolValue' in lan, 'LAN bool fields type-checked (P0-8)')
check('[packet[@"v"] integerValue]' not in lan,
      'LAN hello v not read unchecked (P0-7)')
check('consumePingToken' in lan, 'LAN ping rate limited (P1-15)')
check('kLANMaxConnections' in lan and 'pendingAccept' in lan or
      'listenGeneration' in lan, 'LAN accept backpressure/generation (P1-13)')

# P0-9 DevPush header types; P1-16/17
check('HSDevPushBoolValue' in dev, 'DevPush hot type-checked (P0-9)')
check('[raw[@"type"] isKindOfClass:NSString.class]' in dev,
      'DevPush header type checked before compare (P0-9)')
check('rememberAfterImport' in dev,
      'DevPush authorization saved only after import (P1-17)')
check('HSPermissionsSubsetOfDeclared' in main,
      'actual package permissions subset of declared (P1-17)')

# P1-5 confirmation waits bounded
check('DISPATCH_TIME_FOREVER' not in main,
      'no forever semaphore waits in import confirmations (P1-5)')

# P1-8/P1-9 atomic import + streaming download caps
check('commitStagedIndex' in main, 'single-file import staged commit (P1-8)')
check('.www-old-' in main and 'www/index.html' in main,
      'www crash-window recovery present (P1-8)')
check('512LL * 1024 * 1024' in main,
      'generic download streaming cap (P1-9)')
check('countOfBytesReceived > HSDevPushMaxBytes' in main,
      'QR download streaming cap (P1-9)')

# P1-10/P1-11 queues, popups, content-process circuit
check('_toastQueue.count >= 8' in main, 'toast queue bounded (P1-10)')
check('_modalQueue.count >= 16' in main, 'modal queue bounded (P1-10)')
check('_openPopupCount >= 3' in main, 'popup concurrency bounded (P1-10)')
check('_terminateCircuitOpen' in main,
      'content-process circuit stays open (P1-11)')

# P2 misc
check('HSMainKVOContext' in main and 'HSPopupKVOContext' in main,
      'KVO contexts set (P2-4)')
check('sigaltstack' in main, 'crash handler alternate stack (P2-6)')
check('HSTruncateComposed' in main,
      'composed-sequence truncation (P2-7)')
check('NSMapTable' in main, 'WKDownload identity keys (P2-11)')
check('HSJSONDepthOK' in main and 'HSLANJSONDepthOK' in lan and
      'HSDevPushJSONDepthOK' in dev, 'JSON depth pre-scan (P2-14)')
check('imageWithContentsOfFile' not in main,
      'no uncapped image decode from files (P1-4)')
check('dataWithContentsOfFile' not in main,
      'no whole-file reads of untrusted files in main')

# Round-2 residuals (R2-P0-1 / R2-P1-1 / R2-P1-2 / R2-P1-3)
check(unzip.count('diskNo = rd16(eocd + 4)') == 2
      and unzip.count('entriesThisDisk = rd16(eocd + 8)') == 2
      and 'rd16(eocd + 4) != 0' not in unzip
      and 'rd16(eocd + 6) != 0' not in unzip
      and 'rd16(eocd + 8) !=' not in unzip,
      'EOCD disk fields read into locals before free(tail) (R2-P0-1)')
check('pairToken' in dev and 'tokenHash' in dev
      and 'HSDevPushConstantTimeEqual' in dev
      and 'removeObjectForKey:@"pairToken"' in dev,
      'DevPush auto-sync requires pairing token, hash-only storage, '
      'token stripped before shell (R2-P1-1)')
check('shedModalQueueForMemoryWarning' in main
      and 'cancel:^{ finish(NO); }' in main
      and 'cancel:^{ decision(NO, NO); }' in main
      and 'onCancel:^{ answer(NO); }' in main
      and ('while (_modalQueue.count > 4)\n'
           '        [_modalQueue removeLastObject];') not in main,
      'memory-warning modal shed completes critical entries with '
      'cancel semantics (R2-P1-2)')
check('if (!_terminateCircuitOpen) _contentTerminateCount = 0'
      not in main,
      'didFinishNavigation does not zero terminate count (R2-P1-3)')

print()
if failures:
    print(f'{len(failures)} FAILURES')
    sys.exit(1)
print('CRASH AUDIT CHECKS OK')
