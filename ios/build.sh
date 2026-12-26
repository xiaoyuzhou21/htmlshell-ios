#!/bin/bash
# Build one unsigned 星坞 StarDock v3.24.3 IPA on Linux (no Xcode needed).
# Usage: SDK=/path/to/iPhoneOS16.5.sdk ./build.sh [out.ipa] [bundle-id] [display-name] [badge] [palette]
set -euo pipefail
cd "$(dirname "$0")"
SDK="${SDK:?set SDK to an iPhoneOS SDK path}"
OUT="${1:-StarDock-3.24.3-unsigned.ipa}"
BUNDLE_ID="${2:-com.mystar.htmlshell}"
DISPLAY_NAME="${3:-星坞}"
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
# v3.4: -Os + function sections + dead-strip + strip for size;
# the app is UI-bound, -Os costs no perceptible speed here.
"$CLANG" -target "$TARGET" -isysroot "$SDK" -fobjc-arc -Os \
    -ffunction-sections -fdata-sections \
    -Wall -Wextra -Wno-unused-parameter \
    -c main.m -o "$BUILD/main.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -fobjc-arc -Os \
    -ffunction-sections -fdata-sections \
    -Wall -Wextra -Wno-unused-parameter \
    -c HSLAN.m -o "$BUILD/HSLAN.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -fobjc-arc -Os \
    -ffunction-sections -fdata-sections \
    -Wall -Wextra -Wno-unused-parameter \
    -c HSDevPush.m -o "$BUILD/HSDevPush.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -fobjc-arc -Os \
    -ffunction-sections -fdata-sections \
    -Wall -Wextra -Wno-unused-parameter \
    -c HSSkillCenter.m -o "$BUILD/HSSkillCenter.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -fobjc-arc -Os \
    -ffunction-sections -fdata-sections \
    -Wall -Wextra -Wno-unused-parameter \
    -c HSPackageCrypto.m -o "$BUILD/HSPackageCrypto.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -Os -Wall -Wextra \
    -ffunction-sections -fdata-sections \
    -c unzip_min.c -o "$BUILD/unzip_min.o"
"$CLANG" -target "$TARGET" -isysroot "$SDK" -Os -Wall -Wextra \
    -ffunction-sections -fdata-sections \
    -c zip_min.c -o "$BUILD/zip_min.o"
echo "==> link"
"$LD64" -dynamic -arch arm64 -dead_strip -platform_version ios 15.0 16.5 \
    -syslibroot "$SDK" \
    -o "$APP/HTMLShell" "$BUILD/main.o" "$BUILD/HSLAN.o" "$BUILD/HSDevPush.o" "$BUILD/HSSkillCenter.o" "$BUILD/HSPackageCrypto.o" "$BUILD/unzip_min.o" "$BUILD/zip_min.o" \
    -framework UIKit -framework WebKit -framework Foundation \
    -framework UniformTypeIdentifiers -framework CoreGraphics -framework QuartzCore \
    -framework AVFoundation -framework CoreLocation -framework Security \
    -framework UserNotifications -framework CoreBluetooth -framework PhotosUI \
    -framework CoreImage -framework ImageIO \
    -framework BackgroundTasks -framework CoreNFC -framework Intents \
    -lSystem -lobjc -lz -liconv
chmod +x "$APP/HTMLShell"
# Strip local symbols (crash backtraces lose local names; the in-app
# crash log keeps addresses + the last actions, acceptable trade).
STRIP="${STRIP:-$(command -v llvm-strip || echo /usr/lib/llvm-23/bin/llvm-strip)}"
if [ -x "$STRIP" ]; then "$STRIP" "$APP/HTMLShell"; else echo "warn: llvm-strip not found, binary unstripped"; fi
echo "==> assemble bundle"
BUNDLE_ID="$BUNDLE_ID" DISPLAY_NAME="$DISPLAY_NAME" APP="$APP" python3 - <<'PY'
import os, plistlib
d = plistlib.load(open('Info.plist','rb'))
d['CFBundleIdentifier'] = os.environ['BUNDLE_ID']
d['CFBundleDisplayName'] = os.environ['DISPLAY_NAME']
d['CFBundleName'] = os.environ['DISPLAY_NAME']
# Clone builds (com.mystar.htmlshell<N>) register stardock<N>:// so
# deep links / join QR codes open the same clone, not the main app.
suffix = os.environ['BUNDLE_ID'].removeprefix('com.mystar.htmlshell')
if suffix:
    d['CFBundleURLTypes'][0]['CFBundleURLSchemes'] = ['stardock' + suffix]
    d['CFBundleURLTypes'][0]['CFBundleURLName'] = \
        'com.mystar.htmlshell' + suffix + '.deeplink'
plistlib.dump(d, open(os.path.join(os.environ['APP'],'Info.plist'),'wb'))
PY
cp www/index.html "$APP/www/index.html"
cp www/catalog.html "$APP/www/catalog.html"
cp www/stardock-api.js "$APP/www/stardock-api.js"
cp www/permission-core.js "$APP/www/permission-core.js"
cp www/backup-core.js "$APP/www/backup-core.js"
cp PrivacyInfo.xcprivacy "$APP/PrivacyInfo.xcprivacy"
# Localization: bundle zh-Hans/en .lproj (Localizable.strings +
# InfoPlist.strings). Source tables carry the real names (zh 星坞 /
# en StarDock for both CFBundleDisplayName and CFBundleName); clone
# builds substitute their numbered names (星坞1 / StarDock 1).
cp -R zh-Hans.lproj en.lproj "$APP/"
DISPLAY_NAME="$DISPLAY_NAME" APP="$APP" python3 - <<'PYEOF'
import os
zh = os.environ['DISPLAY_NAME']
en = zh.replace('星坞', 'StarDock ').strip() if '星坞' in zh else zh
for lang, name, base in (('zh-Hans', zh, '星坞'), ('en', en, 'StarDock')):
    path = os.path.join(os.environ['APP'], lang + '.lproj', 'InfoPlist.strings')
    text = open(path, encoding='utf-8').read()
    assert f'"CFBundleDisplayName" = "{base}";' in text, path
    assert f'"CFBundleName" = "{base}";' in text, path
    if name != base:
        # Only the two name entries; other strings keep the base name
        # so their keys still match Info.plist document-type names.
        text = text.replace(f'"CFBundleDisplayName" = "{base}";',
                            f'"CFBundleDisplayName" = "{name}";')
        text = text.replace(f'"CFBundleName" = "{base}";',
                            f'"CFBundleName" = "{name}";')
    open(path, 'w', encoding='utf-8').write(text)
PYEOF
python3 make_icons.py "$APP" "$BADGE" "$PALETTE"
# WidgetKit extension (SwiftUI): only the macOS/Xcode Swift
# toolchain can build it. BUILD_WIDGET=1 forces it (fails
# without swiftc), =0 skips, unset builds it when swiftc +
# xcrun are present and skips with a note otherwise (Linux
# CI). Without the extension capabilities().widget is false.
BUILD_WIDGET="${BUILD_WIDGET:-auto}"
if [ "$BUILD_WIDGET" = "auto" ]; then
  if command -v xcrun >/dev/null 2>&1 && xcrun --find swiftc >/dev/null 2>&1; then
    BUILD_WIDGET=1
  else
    BUILD_WIDGET=0
    echo "note: no Xcode Swift toolchain; skipping WidgetKit extension (widget capability will report false)"
  fi
fi
if [ "$BUILD_WIDGET" = "1" ]; then
  echo "==> build WidgetKit extension"
  WIDGET_SDK="$(xcrun --sdk iphoneos --show-sdk-path)"
  APPEX="$APP/PlugIns/StarDockWidget.appex"
  mkdir -p "$APPEX"
  xcrun swiftc -target arm64-apple-ios15.0 -sdk "$WIDGET_SDK" \
      -parse-as-library -O \
      -o "$APPEX/StarDockWidget" Widget/StarDockWidget.swift \
      -framework WidgetKit -framework SwiftUI
  chmod +x "$APPEX/StarDockWidget"
  BUNDLE_ID="$BUNDLE_ID" APPEX="$APPEX" python3 - <<'PYEOF'
import os, plistlib
bundle_id = os.environ['BUNDLE_ID']
info = {
    'CFBundleDevelopmentRegion': 'zh-Hans',
    'CFBundleDisplayName': '星坞小组件',
    'CFBundleExecutable': 'StarDockWidget',
    'CFBundleIdentifier': bundle_id + '.widget',
    'CFBundleInfoDictionaryVersion': '6.0',
    'CFBundleName': 'StarDockWidget',
    'CFBundlePackageType': 'XPC!',
    'CFBundleShortVersionString': '3.24.3',
    'CFBundleVersion': '3242',
    'MinimumOSVersion': '15.0',
    'NSExtension': {
        'NSExtensionPointIdentifier':
            'com.apple.widgetkit-extension',
    },
}
plistlib.dump(info, open(os.path.join(
    os.environ['APPEX'], 'Info.plist'), 'wb'))
PYEOF
fi
printf 'APPL????' > "$APP/PkgInfo"
echo "==> package IPA"
mkdir -p "$(dirname "$OUT")"
rm -f "$OUT"
(cd "$BUILD" && zip -qry - Payload) > "$OUT"
echo "done: $OUT"
