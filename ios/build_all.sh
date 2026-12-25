#!/bin/bash
# Build main IPA + 5 clone IPAs (HTML空壳1..5) into an output directory.
# Usage: SDK=/path/to/iPhoneOS16.5.sdk ./build_all.sh [outdir]
set -euo pipefail
cd "$(dirname "$0")"
OUTDIR="${1:-out}"
mkdir -p "$OUTDIR"
./build.sh "$OUTDIR/HTMLShell-3.1-unsigned.ipa" com.mystar.htmlshell "HTML空壳" "" 0
for i in 1 2 3 4 5; do
  ./build.sh "$OUTDIR/HTMLShell$i-3.1-unsigned.ipa" \
    "com.mystar.htmlshell$i" "HTML空壳$i" "$i" "$i"
done
echo "all done in $OUTDIR"
