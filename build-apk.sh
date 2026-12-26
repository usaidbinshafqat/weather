#!/usr/bin/env bash
# Build a standalone installable LeapWeather APK using only the Android SDK (zero Gradle/Maven needed).
# Output: build/LeapWeather-1.0.0.apk
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}
BUILD_TOOLS=$(ls -1d "$SDK"/build-tools/* | sort -V | tail -1)
PLATFORM=$(ls -1d "$SDK"/platforms/android-* | sort -V | tail -1)
ANDROID_JAR="$PLATFORM/android.jar"

OUT="$HERE/build"
rm -rf "$OUT"
mkdir -p "$OUT/compiled-res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "Using $BUILD_TOOLS and $PLATFORM"

# 1. Compile XML resources
"$BUILD_TOOLS/aapt2" compile --dir "$HERE/res" -o "$OUT/compiled-res/res.zip"

# 2. Link manifest + resources and generate R.java
"$BUILD_TOOLS/aapt2" link \
  -o "$OUT/unaligned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$HERE/AndroidManifest.xml" \
  --java "$OUT/gen" \
  "$OUT/compiled-res/res.zip"

# 3. Compile Java sources (targeting Java 17 bytecode compatible with d8)
find "$HERE/src" "$OUT/gen" -name "*.java" > "$OUT/sources.txt"
javac --release 17 -cp "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

# 4. Dex classes
find "$OUT/classes" -name "*.class" > "$OUT/classes.txt"
"$BUILD_TOOLS/d8" --min-api 33 --lib "$ANDROID_JAR" --output "$OUT/dex" @"$OUT/classes.txt"

# 5. Package classes.dex into APK
(cd "$OUT/dex" && zip -q "$OUT/unaligned.apk" classes*.dex)

# 6. Zipalign
"$BUILD_TOOLS/zipalign" -f 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"

# 7. Sign with a reusable debug keystore so subsequent installs upgrade cleanly
KEYSTORE="${LEAPWEATHER_KEYSTORE:-$HOME/.android/leapweather-debug.keystore}"
mkdir -p "$(dirname "$KEYSTORE")"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android -alias androiddebugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=LeapWeather Debug,O=OpenSource,C=US" >/dev/null 2>&1
fi

APK="$OUT/LeapWeather-1.1.2.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --key-pass pass:android --out "$APK" "$OUT/aligned.apk"

"$BUILD_TOOLS/apksigner" verify "$APK"
echo "Built standalone APK: $APK ($(du -h "$APK" | cut -f1))"
