#!/usr/bin/env bash
set -euo pipefail
# Use a downloaded JDK in ~/workspace/tools if java is not installed.
if ! command -v javac >/dev/null; then
  for d in "$HOME"/workspace/tools/jdk-17*/bin; do
    [ -x "$d/javac" ] && export PATH="$d:$PATH" && break
  done
fi
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$PWD/tools/android-sdk}}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
OUT="$PWD/build"
APK_UNSIGNED="$OUT/mdroid-ai-unsigned.apk"
APK_ALIGNED="$OUT/mdroid-ai-aligned.apk"
APK_FINAL="${APK_OUT:-$PWD/Mdroid-AI-v0.13.apk}"
KEYSTORE="${KEYSTORE:-$OUT/release.keystore}"
KS_PASS="${KEYSTORE_PASSWORD:-android}"

rm -rf "$OUT/classes" "$OUT/dex" "$OUT/res.zip" "$OUT/lib"
mkdir -p "$OUT/classes" "$OUT/dex" "$(dirname "$APK_FINAL")"

# --- Native binaries (shipped as lib*.so so Android extracts them to the
#     executable nativeLibraryDir) ---
# PTY helper: static, per ABI.
mkdir -p "$OUT/lib/arm64-v8a" "$OUT/lib/armeabi-v7a" "$OUT/lib/x86_64"
# PTY helper: compile if cross-compilers exist, else use the checked-in
# prebuilt binaries (identical source, native/pty.c).
if command -v aarch64-linux-gnu-gcc >/dev/null; then
  aarch64-linux-gnu-gcc -O2 -s -static -nostdlib -fno-stack-protector -fno-builtin -o "$OUT/lib/arm64-v8a/libpty.so" native/pty.c
else
  cp native-libs/pty-prebuilt/lib/arm64-v8a/libpty.so "$OUT/lib/arm64-v8a/libpty.so"
fi
if command -v arm-linux-gnueabihf-gcc >/dev/null; then
  arm-linux-gnueabihf-gcc -O2 -s -static -nostdlib -fno-stack-protector -fno-builtin -o "$OUT/lib/armeabi-v7a/libpty.so" native/pty.c
else
  cp native-libs/pty-prebuilt/lib/armeabi-v7a/libpty.so "$OUT/lib/armeabi-v7a/libpty.so"
fi
gcc -O2 -s -static -nostdlib -fno-stack-protector -fno-builtin -o "$OUT/lib/x86_64/libpty.so" native/pty.c
# Bundled proot + loader (arm64, GPL-2.0-or-later; see native-libs/).
cp native-libs/arm64-v8a/libproot.so native-libs/arm64-v8a/libproot-loader.so \
   "$OUT/lib/arm64-v8a/"
# Bundled bore tunnel client (arm64 static musl, MIT; see
# native-libs/BORE-LICENSE.txt) for Remote CLI sessions.
cp native-libs/arm64-v8a/libbore.so "$OUT/lib/arm64-v8a/"
# Bundled whisper.cpp engine (arm64 Android NDK bionic PIE,
# MIT; see native-libs/WHISPER-LICENSE.txt) for Local Voice
# offline
# speech-to-text. The Whisper Base model is downloaded
# in-app, never bundled.
cp native-libs/arm64-v8a/libwhisper.so "$OUT/lib/arm64-v8a/"
chmod 755 "$OUT"/lib/*/*.so

# Ubuntu rootfs is bundled inside the APK (assets/). Fetch it only if a
# fresh source checkout does not have it yet.
if [ ! -f assets/ubuntu-rootfs.tar.gz ]; then
  mkdir -p assets
  curl -fL -o assets/ubuntu-rootfs.tar.gz \
    https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz
fi
echo "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2  assets/ubuntu-rootfs.tar.gz" | sha256sum -c -

# Compile resources + manifest (targetSdk 28: see AndroidManifest.xml)
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$APK_UNSIGNED" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml -A assets "$OUT/res.zip" \
  --min-sdk-version 24 --target-sdk-version 28

# Compile Java
find src -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

# Dex
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

# Add dex + native libs to APK
(cd "$OUT/dex" && zip -q "$APK_UNSIGNED" classes.dex)
(cd "$OUT" && zip -q -r "$APK_UNSIGNED" lib)

# Align + sign (self-signed release key, generated once, kept across versions)
"$BT/zipalign" -f -p 4 "$APK_UNSIGNED" "$APK_ALIGNED"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias ubuntu-proot \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=Mdroid AI, O=Mdroid AI" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" --out "$APK_FINAL" "$APK_ALIGNED"

# Versioned delivery name: Mdroid-AI-v<version>.apk
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' \
  AndroidManifest.xml | head -1)
APK_VERSIONED="$(dirname "$APK_FINAL")/Mdroid-AI-v$VERSION.apk"
[ "$APK_FINAL" = "$APK_VERSIONED" ] || cp "$APK_FINAL" "$APK_VERSIONED"
echo "Versioned APK: $APK_VERSIONED"

"$BT/apksigner" verify --verbose "$APK_FINAL"
"$BT/aapt2" dump badging "$APK_FINAL" | head -20
ls -lh "$APK_FINAL"
sha256sum "$APK_FINAL"
unzip -l "$APK_FINAL"
