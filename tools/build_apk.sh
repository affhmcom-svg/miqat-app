#!/usr/bin/env bash
# Assembles and signs the Miqat phase-1 APK without Gradle.
# Requires: JDK 11+, curl, unzip, zip. Downloads Android build-tools and platform on first run.
# Secrets: api_id / api_hash are read from files given by API_ID_FILE and API_HASH_FILE.
# They are written only into a generated class under build/, which is deleted after compilation,
# and they are never printed by this script.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
BUILD="$ROOT/build"
SDK="${ANDROID_SDK:-$BUILD/sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
TDZIP="${TD_ZIP:-$BUILD/tdlib.zip}"
ZXING="${ZXING_JAR:-$BUILD/core-3.5.3.jar}"
KEYS="${KEYS_DIR:-/workspace/miqat-keys}"
OUT="${OUT_DIR:-$ROOT/out}"

API_ID_FILE="${API_ID_FILE:-}"
API_HASH_FILE="${API_HASH_FILE:-}"

die() { echo "ERROR: $*" >&2; exit 1; }

[ -n "$API_ID_FILE" ] && [ -s "$API_ID_FILE" ] || die "API_ID_FILE missing or empty"
[ -n "$API_HASH_FILE" ] && [ -s "$API_HASH_FILE" ] || die "API_HASH_FILE missing or empty"
[ -s "$TDZIP" ] || die "TDLib zip not found at $TDZIP"

mkdir -p "$BUILD" "$OUT"

# ---------------------------------------------------------------- Android SDK
if [ ! -x "$BT/aapt2" ]; then
  echo "== fetching Android build-tools 34"
  mkdir -p "$SDK/build-tools" "$SDK/platforms"
  curl -fsSL -o "$BUILD/bt.zip" https://dl.google.com/android/repository/build-tools_r34-linux.zip
  rm -rf "$BUILD/bt" && mkdir -p "$BUILD/bt"
  unzip -q -o "$BUILD/bt.zip" -d "$BUILD/bt"
  top=$(find "$BUILD/bt" -maxdepth 1 -mindepth 1 -type d | head -1)
  [ -n "$top" ] || die "build-tools zip layout unexpected"
  mv "$top" "$BT"

  echo "== fetching Android platform 34"
  curl -fsSL -o "$BUILD/pf.zip" https://dl.google.com/android/repository/platform-34-ext7_r03.zip
  rm -rf "$BUILD/pf" && mkdir -p "$BUILD/pf"
  unzip -q -o "$BUILD/pf.zip" -d "$BUILD/pf"
  top=$(find "$BUILD/pf" -maxdepth 1 -mindepth 1 -type d | head -1)
  [ -n "$top" ] || die "platform zip layout unexpected"
  mv "$top" "$SDK/platforms/android-34"
fi
[ -f "$PLATFORM" ] || die "android.jar not found at $PLATFORM"

# ---------------------------------------------------------------- zxing (QR encoder)
if [ ! -s "$ZXING" ]; then
  echo "== fetching zxing core"
  curl -fsSL -o "$ZXING" https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar
fi

# ---------------------------------------------------------------- TDLib payload
echo "== unpacking TDLib"
rm -rf "$BUILD/td" && mkdir -p "$BUILD/td"
unzip -q -o "$TDZIP" -d "$BUILD/td"
TD_JAVA=$(find "$BUILD/td" -type d -path '*/tdlib/java' | head -1)
[ -n "$TD_JAVA" ] || die "TDLib java sources not found in zip"
TD_SO=$(find "$BUILD/td" -type d -path '*/tdlib/libs/arm64-v8a' | head -1)
[ -n "$TD_SO" ] || die "TDLib arm64-v8a libs not found in zip"

# ---------------------------------------------------------------- generated secrets
echo "== generating build constants"
SECRETS_DIR="$BUILD/gen-secrets"
rm -rf "$SECRETS_DIR"
mkdir -p "$SECRETS_DIR/com/miqat/scheduler"
normalize() { # $1 = input file, $2 = output file
  python3 - "$1" "$2" <<'PY'
import sys
raw = open(sys.argv[1], encoding='utf-8', errors='replace').read()
table = {ord('\u0660') + i: ord('0') + i for i in range(10)}
table.update({ord('\u06F0') + i: ord('0') + i for i in range(10)})
raw = raw.translate(table)
raw = ''.join(ch for ch in raw if ch.isascii() and ch.isalnum())
open(sys.argv[2], 'w', encoding='utf-8').write(raw)
PY
}
normalize "$API_ID_FILE" "$BUILD/.id.tmp"
normalize "$API_HASH_FILE" "$BUILD/.hash.tmp"
API_ID=$(cat "$BUILD/.id.tmp")
API_HASH=$(cat "$BUILD/.hash.tmp")
rm -f "$BUILD/.id.tmp" "$BUILD/.hash.tmp"
case "$API_ID" in
  ''|*[!0-9]*) die "api_id is not numeric after normalisation";;
esac
[ ${#API_HASH} -ge 16 ] || die "api_hash looks too short"
umask 077
cat > "$SECRETS_DIR/com/miqat/scheduler/BuildSecrets.java" <<EOF
package com.miqat.scheduler;
final class BuildSecrets {
    static final int API_ID = $API_ID;
    static final String API_HASH = "$API_HASH";
}
EOF

# ---------------------------------------------------------------- resources + manifest
echo "== aapt2 compile"
rm -rf "$BUILD/res.zip" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"
"$BT/aapt2" compile --dir "$ROOT/app/res" -o "$BUILD/res.zip"
echo "== aapt2 link"
"$BT/aapt2" link -o "$BUILD/base.apk" \
  -I "$PLATFORM" \
  --manifest "$ROOT/app/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  --java "$BUILD/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 1 --version-name 0.1 \
  --auto-add-overlay

# ---------------------------------------------------------------- compile
echo "== javac"
mkdir -p "$BUILD/classes"
find "$ROOT/app/src" "$TD_JAVA" "$BUILD/gen" "$SECRETS_DIR" -name '*.java' > "$BUILD/sources.txt"
javac -nowarn -encoding UTF-8 --release 8 -classpath "$PLATFORM:$ZXING" \
  -d "$BUILD/classes" @"$BUILD/sources.txt" 2>&1 | grep -v "^Note:" || true
[ -f "$BUILD/classes/com/miqat/scheduler/MainActivity.class" ] || die "javac failed"

# secrets no longer needed on disk
shred -u "$SECRETS_DIR/com/miqat/scheduler/BuildSecrets.java" 2>/dev/null || rm -f "$SECRETS_DIR/com/miqat/scheduler/BuildSecrets.java"
rm -rf "$SECRETS_DIR"

# ---------------------------------------------------------------- dex
echo "== d8"
mkdir -p "$BUILD/dex"
CLASSES=$(find "$BUILD/classes" -name '*.class' -print)
"$BT/d8" --release --min-api 24 --lib "$PLATFORM" --output "$BUILD/dex" $CLASSES "$ZXING"

# ---------------------------------------------------------------- package
echo "== packaging"
cp -f "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD" && zip -q -j unsigned.apk dex/classes.dex)
rm -rf "$BUILD/lib" && mkdir -p "$BUILD/lib/arm64-v8a"
cp "$TD_SO"/*.so "$BUILD/lib/arm64-v8a/"
(cd "$BUILD" && zip -q -r unsigned.apk lib)

echo "== zipalign"
"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

# ---------------------------------------------------------------- signing
mkdir -p "$KEYS"
chmod 700 "$KEYS"
if [ ! -f "$KEYS/miqat.jks" ]; then
  echo "== creating signing key"
  head -c 24 /dev/urandom | base64 | tr -d '\n' > "$KEYS/pass.txt"
  chmod 600 "$KEYS/pass.txt"
  keytool -genkeypair -v -keystore "$KEYS/miqat.jks" -alias miqat \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass:file "$KEYS/pass.txt" -keypass:file "$KEYS/pass.txt" \
    -dname "CN=Miqat, OU=Miqat, O=Miqat, L=Cairo, C=EG" >/dev/null 2>&1
fi

VERSION="${VERSION:-0.1}"
OUTAPK="$OUT/miqat-$VERSION.apk"
echo "== signing"
"$BT/apksigner" sign --ks "$KEYS/miqat.jks" --ks-key-alias miqat \
  --ks-pass "file:$KEYS/pass.txt" \
  --out "$OUTAPK" "$BUILD/aligned.apk"
"$BT/apksigner" verify --print-certs "$OUTAPK" | head -3

echo "== done"
ls -la "$OUTAPK"
sha256sum "$OUTAPK" | tee "$OUTAPK.sha256"
