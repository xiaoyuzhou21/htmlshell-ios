#!/usr/bin/env bash
# HTMLShell Android — command-line build without Android Studio / Gradle.
# Requirements: JDK 17 and Android SDK with platform android-34 +
# build-tools 34.0.0. Point ANDROID_HOME at the SDK (or ANDROID_SDK_ROOT).
#
#   export ANDROID_HOME=$HOME/Android/Sdk
#   ./build.sh            # -> build/StarDock-android-1.20.0-release.apk (formal key)
# Formal signing: set STARDOCK_KEYSTORE + STARDOCK_KS_PASS (+ STARDOCK_KEY_ALIAS,
# default stardock). CI injects them from GitHub Secrets. Without them the
# build falls back to a local DEBUG key for testing only (NOT a release signature).
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then echo "Set ANDROID_HOME to your Android SDK path."; exit 1; fi
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
for tool in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$PLATFORM"; do
  [ -e "$tool" ] || { echo "Missing: $tool (install via sdkmanager \"platforms;android-34\" \"build-tools;34.0.0\")"; exit 1; }
done
command -v javac >/dev/null || { echo "javac not found — install JDK 17."; exit 1; }

OUT=build
rm -rf "$OUT/gen" "$OUT/classes" "$OUT/compiled_res.zip"
mkdir -p "$OUT/gen" "$OUT/classes"

echo "== aapt2 compile/link resources =="
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/compiled_res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
  -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$OUT/gen" \
  --min-sdk-version 28 --target-sdk-version 34 \
  --version-code 43 --version-name 1.20.0 \
  "$OUT/compiled_res.zip"

echo "== javac =="
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac --release 8 -encoding UTF-8 -cp "$PLATFORM" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== r8 (shrink + dex) =="
# R8 ships inside d8.jar in build-tools. Keep rules protect the
# manifest entry points and the @JavascriptInterface bridge surface;
# the mapping file lands in build/ for crash-log deobfuscation and
# is not packaged into the APK.
java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release \
  --min-api 28 --lib "$PLATFORM" \
  --pg-conf proguard-rules.pro \
  --pg-map-output "$OUT/mapping.txt" \
  --output "$OUT" $(find "$OUT/classes" -name '*.class')

echo "== package =="
cp "$OUT/unsigned.apk" "$OUT/packaged.apk"
(cd "$OUT" && zip -q packaged.apk classes.dex)
(cd app/src/main && zip -q "$OLDPWD/$OUT/packaged.apk" assets/catalog.html assets/stardock-api.js assets/permission-core.js assets/backup-core.js)
"$BT/zipalign" -f 4 "$OUT/packaged.apk" "$OUT/aligned.apk"

if [ -n "${STARDOCK_KEYSTORE:-}" ] && [ -n "${STARDOCK_KS_PASS:-}" ]; then
  echo "== sign (formal release key) =="
  APK="$OUT/StarDock-android-1.20.0-release.apk"
  "$BT/apksigner" sign --ks "$STARDOCK_KEYSTORE" --ks-pass env:STARDOCK_KS_PASS \
    --key-pass env:STARDOCK_KS_PASS --ks-key-alias "${STARDOCK_KEY_ALIAS:-stardock}" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out "$APK" "$OUT/aligned.apk"
else
  echo "== sign (DEBUG key fallback — NOT for release) =="
  APK="$OUT/StarDock-android-1.20.0-debug.apk"
  if [ ! -f "$OUT/debug.keystore" ]; then
    keytool -genkeypair -keystore "$OUT/debug.keystore" -storepass android \
      -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 \
      -validity 10000 -dname "CN=Android Debug,O=HTMLShell,C=US" >/dev/null 2>&1
  fi
  "$BT/apksigner" sign --ks "$OUT/debug.keystore" --ks-pass pass:android \
    --key-pass pass:android --ks-key-alias androiddebugkey \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out "$APK" "$OUT/aligned.apk"
fi
"$BT/apksigner" verify --print-certs "$APK" | grep -i "SHA-256" || true
echo "Done: $APK"
