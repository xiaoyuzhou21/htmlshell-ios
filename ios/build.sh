#!/bin/bash
# Build one unsigned HTMLShell v3.1 IPA on Linux (no Xcode needed).
# Usage: SDK=/path/to/iPhoneOS16.5.sdk ./build.sh [out.ipa] [bundle-id] [display-name] [badge] [palette]
set -euo pipefail
cd "$(dirname "$0")"
SDK="${SDK:?set SDK to an iPhoneOS SDK path}"
OUT="${1:-HTMLShell-3.1-unsigned.ipa}"
BUNDLE_ID="${2:-com.mystar.htmlshell}"
DISPLAY_NAME="${3:-HTML空壳}"
BADGE="${4:-}"
PALETTE="${5:-0}"
CLANG="${CLANG:-clang}"
LD64="${LD64:-$(command -v ld64.lld || echo /usr/lib/llvm-23/bin/ld64.lld)}"
TARGET="arm64-apple-ios15.0"
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT
APP="$BUILD/Payload/HTMLShell.app"
mkdir -p "$APP/www"
echo "==> compile $BUNDLE_ID ($DISPLAY_NAME)"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -fobjc-arc -O2 \
    -Wall -Wextra -Wno-unused-parameter \
    -c main.m -o "$BUILD/main.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -O2 -Wall -Wextra \
    -c unzip_min.c -o "$BUILD/unzip_min.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -O2 -Wall -Wextra \
    -c zip_min.c -o "$BUILD/zip_min.o"
echo "==> link"
"$LD64" -dynamic -arch arm64 -platform_version ios 15.0 16.5 \
    -syslibroot "$SDK" \
    -o "$APP/HTMLShell" "$BUILD/main.o" "$BUILD/unzip_min.o" "$BUILD/zip_min.o" \
    -framework UIKit -framework WebKit -framework Foundation \
    -framework UniformTypeIdentifiers -framework CoreGraphics -framework QuartzCore \
    -framework AVFoundation -framework CoreLocation -framework Security \
    -lSystem -lobjc -lz -liconv
chmod +x "$APP/HTMLShell"
echo "==> assemble bundle"
BUNDLE_ID="$BUNDLE_ID" DISPLAY_NAME="$DISPLAY_NAME" APP="$APP" python3 - <<'PY'
import os, plistlib
d = plistlib.load(open('Info.plist','rb'))
d['CFBundleIdentifier'] = os.environ['BUNDLE_ID']
d['CFBundleDisplayName'] = os.environ['DISPLAY_NAME']
plistlib.dump(d, open(os.path.join(os.environ['APP'],'Info.plist'),'wb'))
PY
cp www/index.html "$APP/www/index.html"
cp PrivacyInfo.xcprivacy "$APP/PrivacyInfo.xcprivacy"
# Localization: bundle zh-Hans/en .lproj (Localizable.strings +
# InfoPlist.strings). Display-name placeholders are substituted so clone
# builds keep their own names in both languages (HTML空壳1 / HTML Shell 1).
cp -R zh-Hans.lproj en.lproj "$APP/"
DISPLAY_NAME="$DISPLAY_NAME" APP="$APP" python3 - <<'PYEOF'
import os
zh = os.environ['DISPLAY_NAME']
en = zh.replace('HTML空壳', 'HTML Shell ').strip() if 'HTML空壳' in zh else zh
for lang, name, token in (('zh-Hans', zh, '__DISPLAY_NAME_ZH__'),
                          ('en', en, '__DISPLAY_NAME_EN__')):
    path = os.path.join(os.environ['APP'], lang + '.lproj', 'InfoPlist.strings')
    text = open(path, encoding='utf-8').read()
    assert token in text, path
    open(path, 'w', encoding='utf-8').write(text.replace(token, name))
PYEOF
python3 make_icons.py "$APP" "$BADGE" "$PALETTE"
printf 'APPL????' > "$APP/PkgInfo"
echo "==> package IPA"
mkdir -p "$(dirname "$OUT")"
rm -f "$OUT"
(cd "$BUILD" && zip -qry - Payload) > "$OUT"
echo "done: $OUT"
