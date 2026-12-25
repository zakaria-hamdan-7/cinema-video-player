#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_DIR/build-tools/35.0.0"
PLATFORM_JAR="$SDK_DIR/platforms/android-34/android.jar"

BUILD_DIR="$PROJECT_DIR/build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
DEX_DIR="$BUILD_DIR/dex"
RES_ZIP="$BUILD_DIR/res.zip"
KEYSTORE="$BUILD_DIR/cinema-player.keystore"

rm -rf "$GEN_DIR" "$OBJ_DIR" "$DEX_DIR" "$RES_ZIP" "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk" "$BUILD_DIR/CinemaPlayer.apk"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$DEX_DIR"

echo "[1/6] Compiling resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile \
    --dir "$PROJECT_DIR/app/src/main/res" \
    -o "$RES_ZIP"

echo "[2/6] Linking resources and generating R.java..."
"$BUILD_TOOLS/aapt2" link \
    -o "$BUILD_DIR/unaligned.apk" \
    -I "$PLATFORM_JAR" \
    --manifest "$PROJECT_DIR/app/src/main/AndroidManifest.xml" \
    --java "$GEN_DIR" \
    --min-sdk-version 24 \
    --target-sdk-version 34 \
    --version-code 4 \
    --version-name "2.1.0" \
    "$RES_ZIP"

echo "[3/6] Compiling Java sources..."
mapfile -t JAVA_FILES < <(find "$PROJECT_DIR/app/src/main/java" "$GEN_DIR" -name "*.java")
javac --release 11 \
    -Xlint:unchecked \
    -classpath "$PLATFORM_JAR" \
    -d "$OBJ_DIR" \
    "${JAVA_FILES[@]}"

echo "[4/6] Dexing bytecode with d8..."
mapfile -t CLASS_FILES < <(find "$OBJ_DIR" -name "*.class")
"$BUILD_TOOLS/d8" \
    --min-api 24 \
    --lib "$PLATFORM_JAR" \
    --output "$DEX_DIR" \
    "${CLASS_FILES[@]}"

echo "[5/6] Packaging classes.dex and aligning APK..."
(cd "$DEX_DIR" && zip -q -u "$BUILD_DIR/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[6/6] Signing APK (v1 + v2 + v3)..."
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -v \
        -keystore "$KEYSTORE" \
        -alias cinemaplayer \
        -keyalg RSA \
        -keysize 2048 \
        -validity 10000 \
        -storepass cinemaplayer \
        -keypass cinemaplayer \
        -dname "CN=Cinema Player, OU=Android, O=CinemaPlayer" >/dev/null 2>&1
fi

"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias cinemaplayer \
    --ks-pass pass:cinemaplayer \
    --key-pass pass:cinemaplayer \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$BUILD_DIR/CinemaPlayer.apk" \
    "$BUILD_DIR/aligned.apk"

echo "Verifying APK signature..."
"$BUILD_TOOLS/apksigner" verify --verbose "$BUILD_DIR/CinemaPlayer.apk"
ls -lh "$BUILD_DIR/CinemaPlayer.apk"
