#!/bin/bash
# Host-side unit tests for the unzip/zip core + localization
# self-check (no iOS SDK needed).
set -euo pipefail
cd "$(dirname "$0")/.."
CC="${CC:-clang}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
"$CC" -O2 -Wall -Wextra -Werror -o "$WORK/test_zip" \
    tests/test_zip.c unzip_min.c zip_min.c -lz
"$CC" -O2 -Wall -Wextra -Werror -o "$WORK/test_unzip" \
    tests/test_unzip.c unzip_min.c zip_min.c -lz
"$CC" -O2 -Wall -Wextra -Werror -o "$WORK/test_unzip_regressions" \
    tests/test_unzip_regressions.c unzip_min.c zip_min.c -lz
"$CC" -O2 -Wall -Wextra -Werror -o "$WORK/test_performance" \
    tests/test_performance.c
"$WORK/test_performance"
"$CC" -O2 -Wall -Wextra -Werror -o "$WORK/test_permissions_core" \
    tests/test_permissions_core.c
"$WORK/test_permissions_core"
"$CC" -O2 -Wall -Wextra -Werror -o "$WORK/test_dev_convenience" \
    tests/test_dev_convenience.c
"$WORK/test_dev_convenience"
mkdir -p "$WORK/ziptest"
"$WORK/test_zip" "$WORK/ziptest"
mkdir -p "$WORK/regressions"
"$WORK/test_unzip_regressions" "$WORK/regressions"
# ASan+UBSan build of the regression suite (round-2 review R2-P0-1:
# a heap-use-after-free in the EOCD check passed the plain build
# because freed bytes usually survive). Probe for a compiler whose
# sanitizer runtime actually links+runs; skip loudly if none does
# (e.g. clang without compiler-rt), never silently.
ASAN_CC=""
for cand in "$CC" gcc clang cc; do
  command -v "$cand" >/dev/null 2>&1 || continue
  if printf 'int main(void){return 0;}\n' | \
      "$cand" -fsanitize=address,undefined -x c - -o "$WORK/asan-probe" \
      2>/dev/null && "$WORK/asan-probe" 2>/dev/null; then
    ASAN_CC="$cand"
    break
  fi
done
if [ -n "$ASAN_CC" ]; then
  echo "ASan+UBSan regression build via $ASAN_CC"
  "$ASAN_CC" -g -O1 -Wall -Wextra -Werror \
      -fsanitize=address,undefined -fno-sanitize-recover=all \
      -o "$WORK/test_unzip_regressions_asan" \
      tests/test_unzip_regressions.c unzip_min.c zip_min.c -lz
  mkdir -p "$WORK/regressions-asan"
  ASAN_OPTIONS=detect_leaks=1 "$WORK/test_unzip_regressions_asan" \
      "$WORK/regressions-asan"
else
  echo "WARNING: no ASan-capable compiler found; sanitizer run SKIPPED"
fi
# v2 fixtures if present alongside (site/stored/gbk/evil).
FIXTURES="${FIXTURES:-}"
if [ -n "$FIXTURES" ] && [ -d "$FIXTURES" ]; then
  for z in site stored gbk; do
    rm -rf "$WORK/out-$z"
    "$WORK/test_unzip" "$FIXTURES/$z.zip" "$WORK/out-$z"
  done
  rm -rf "$WORK/out-evil"
  if "$WORK/test_unzip" "$FIXTURES/evil.zip" "$WORK/out-evil"; then
    echo "FAIL: evil.zip (path traversal) was not rejected"
    exit 1
  else
    echo "evil.zip correctly rejected"
  fi
fi
python3 tools/check_localizations.py
python3 tests/test_language_policy.py
python3 tools/check_dock_and_data.py
python3 tools/check_perf_suspended.py
python3 tools/check_screen_fit.py
python3 tools/check_lan.py
python3 tools/check_update_links.py
python3 tools/check_stardock_package.py
python3 tools/check_deeplink_connect.py
python3 tools/check_devpush.py
python3 tools/check_crash_audit.py
python3 tools/check_skill_center.py
python3 tests/test_import_defaults.py
python3 tests/test_cross_profile_navigation.py
python3 tests/test_css_compat.py
python3 tests/test_permissions.py
python3 tools/check_bridge_identity.py
echo "ALL TESTS OK"
