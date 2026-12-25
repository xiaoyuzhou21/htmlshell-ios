#!/bin/bash
# Build main IPA + 5 clone IPAs (星坞1..5) into an output directory.
# Usage: SDK=/path/to/iPhoneOS16.5.sdk ./build_all.sh [outdir]
set -euo pipefail
cd "$(dirname "$0")"
OUTDIR="${1:-out}"
mkdir -p "$OUTDIR"
./build.sh "$OUTDIR/StarDock-3.4.1-unsigned.ipa" com.mystar.htmlshell "星坞" "" 0
for i in 1 2 3 4 5; do
  ./build.sh "$OUTDIR/StarDock$i-3.4.1-unsigned.ipa" \
    "com.mystar.htmlshell$i" "星坞$i" "$i" "$i"
done
echo "all done in $OUTDIR"
