#!/bin/sh
# Gradle-free APK build for Latchkey.
# Pipeline: aapt2 compile/link (+R.java) -> javac -> D8 -> zip dex ->
#           zipalign -> apksigner -> publish to /sdcard/Download/Latchkey.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APP="$ROOT/android/app/src/main"
OUT="$ROOT/build/nogradle"
JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-arm64}"
export PATH="$JAVA_HOME/bin:$PATH"
AAPT2="${AAPT2:-$ROOT/tools/aapt2}"
R8JAR="${R8JAR:-$ROOT/tools/r8.jar}"
ANDROID_JAR="${ANDROID_JAR:-/opt/android-sdk/platforms/android-35/android.jar}"
ZXING_JAR="${ZXING_JAR:-$ROOT/libs/core-3.5.3.jar}"
# Signing identity (Dec 2026 hardening): RELEASE builds MUST use the real
# release keystore. Plain `sh build...` = dev build (local debug key, never
# published). Publish with: RELEASE_BUILD=1 sh build... (fails closed if the
# release keystore/password files are missing).
KS="${KS:-$ROOT/debug.keystore}"
KS_ALIAS="${KS_ALIAS:-latchkey}"
# Never commit a shared password: set KS_PASS/KS_ALIAS in your shell.
# The maintainer default below exists only so the shipped debug key
# (gitignored, local-only) builds without env setup.
KS_PASS="${KS_PASS:-latchkey}"
RELEASE_KS="${RELEASE_KS:-$HOME/.config/latchkey/release.keystore}"
RELEASE_KS_PASS_FILE="${RELEASE_KS_PASS_FILE:-$HOME/.config/latchkey/release-keystore.password}"
RELEASE_KS_ALIAS="${RELEASE_KS_ALIAS:-latchkey-release}"
if [ "${RELEASE_BUILD:-0}" = "1" ]; then
  [ -f "$RELEASE_KS" ] || { echo "REFUSING release build: keystore missing: $RELEASE_KS" >&2; exit 1; }
  [ -f "$RELEASE_KS_PASS_FILE" ] || { echo "REFUSING release build: password file missing: $RELEASE_KS_PASS_FILE" >&2; exit 1; }
  KS="$RELEASE_KS"
  KS_ALIAS="$RELEASE_KS_ALIAS"
  KS_PASS="$(cat "$RELEASE_KS_PASS_FILE")"
  echo "RELEASE BUILD: signer=$KS_ALIAS ($KS)"
fi
# ZIPALIGN: SDK build-tools >=35 zipalign (supports -P 16). Defaults to PATH;
# overridden when native libs appear (see [6/7] guard). Set explicitly when
# the PATH zipalign is the Debian 0.9 build (no -P support).
ZIPALIGN="${ZIPALIGN:-zipalign}"

[ -x "$AAPT2" ] || chmod +x "$AAPT2" 2>/dev/null || true
[ -x "$AAPT2" ] || { echo "aapt2 not executable: $AAPT2" >&2; exit 1; }
[ -f "$R8JAR" ] || { echo "r8.jar missing: $R8JAR" >&2; exit 1; }
[ -f "$ANDROID_JAR" ] || { echo "android.jar missing: $ANDROID_JAR" >&2; exit 1; }
[ -f "$ZXING_JAR" ] || { echo "zxing jar missing: $ZXING_JAR" >&2; exit 1; }

node "$ROOT/scripts/build-sbom.mjs" "$ROOT"

CODE="$(grep '^versionCode=' "$ROOT/next-version.properties" | cut -d= -f2)"
NAME="$(grep '^versionName=' "$ROOT/next-version.properties" | cut -d= -f2)"
MF_CODE="$(grep -o 'android:versionCode="[0-9]*"' "$APP/AndroidManifest.xml" | head -n 1 | cut -d'"' -f2)"
MF_NAME="$(grep -o 'android:versionName="[^"]*"' "$APP/AndroidManifest.xml" | head -n 1 | cut -d'"' -f2)"
[ "$MF_CODE" = "$CODE" ] && [ "$MF_NAME" = "$NAME" ] || {
  echo "VERSION MISMATCH: manifest $MF_NAME/$MF_CODE, properties $NAME/$CODE" >&2
  exit 1
}
SRC_NAME="$(grep -o 'VERSION = "[^"]*"' "$APP/java/io/latchkey/bridge/ServerRuntime.java" | head -n 1 | cut -d'"' -f2)"
[ "$SRC_NAME" = "$NAME" ] || {
  echo "VERSION MISMATCH: ServerRuntime.VERSION=$SRC_NAME, properties $NAME" >&2
  exit 1
}

# versionCode must never be reused: it is the only identity Android compares.
DEST="/sdcard/Download/Latchkey"
if [ -d /sdcard/Download ]; then
  mkdir -p "$DEST/releases"
  for existing in "$DEST"/releases/*; do
    [ -e "$existing" ] || continue
    base="$(basename "$existing")"
    case "$base" in
      *"+$CODE"|*"+$CODE"-r*)
        echo "REFUSING TO PUBLISH: versionCode $CODE already exists ($base)." >&2
        echo "Bump versionCode and versionName in next-version.properties and AndroidManifest.xml." >&2
        exit 1
        ;;
    esac
  done
fi

TAG="v${NAME}+${CODE}"
APK="$ROOT/build/nogradle/Latchkey-${TAG}.apk"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/7] aapt2 compile resources"
"$AAPT2" compile --dir "$APP/res" -o "$OUT/res"

# Generate the five-route discovery site and the single toolbox archive from
# the canonical docs, client, and micro-powers tree. A fresh agent can fetch
# everything from /toolbox.zip without any pre-installed files.
node "$ROOT/scripts/build-discovery.mjs" "$ROOT" "$NAME" "$CODE"

echo "[2/7] aapt2 link + R.java"
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --java "$OUT/gen" \
  -A "$APP/assets" \
  -R "$OUT/res"/*.flat

echo "[3/7] javac"
find "$APP/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options \
  -cp "$ANDROID_JAR:$ZXING_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

echo "[4/7] D8 dex"
java -cp "$R8JAR" com.android.tools.r8.D8 \
  --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$ZXING_JAR"

echo "[5/7] package + keystore"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -Xqj unsigned.apk dex/classes.dex) # -X: no UT/ux extras (reproducibility, Dec 2026)
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias "$KS_ALIAS" \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=Latchkey Debug,O=Latchkey,C=US"
fi

echo "[6/7] zipalign"
# 16 KB guard (Dec 2026): if the APK ever ships native libs, they must be
# 16 KiB-aligned (Play targetSdk 35+ requirement). Pure-Java APKs are
# unaffected. Debian zipalign 0.9 lacks -P; fetch SDK zipalign >=35 then.
if unzip -l "$OUT/unsigned.apk" 2>/dev/null | grep -qE '^\s*[0-9]+ .*lib/.*\.so$'; then
  echo "native libs detected: requiring zipalign -P 16 (SDK build-tools >=35)" >&2
  if "$ZIPALIGN" -P 16 -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk" 2>/dev/null && \
     "$ZIPALIGN" -c -P 16 4 "$OUT/aligned.apk"; then
    echo "16 KB alignment OK"
  else
    echo "REFUSING: native libs present but 16 KB alignment unavailable/failed." >&2
    echo "Fetch SDK zipalign (>=35) via docs/build-pipeline/fetch-tools.sh, set ZIPALIGN, retry." >&2
    exit 1
  fi
else
  zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
  zipalign -c 4 "$OUT/aligned.apk"
fi

echo "[7/7] sign + verify"
apksigner sign --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$APK" "$OUT/aligned.apk"
apksigner verify --print-certs "$APK"

echo
echo "APK: $APK"
sha256sum "$APK"

SOURCE="$OUT/Latchkey-${TAG}-source.tar.gz"
echo "Source: $SOURCE"
sh "$ROOT/scripts/package-source.sh" "$ROOT" "$TAG" "$NAME" "$CODE" "$SOURCE"

DEST="/sdcard/Download/Latchkey"
if [ -d /sdcard/Download ]; then
  RELEASE="$DEST/releases/$TAG"
  mkdir -p "$RELEASE"
  cp "$APK" "$RELEASE/"
  cp "$SOURCE" "$RELEASE/"
  cat > "$RELEASE/INSTALL.txt" <<EOF
Latchkey $TAG
==============

Version: $NAME (versionCode $CODE)

1. Tap the APK and allow install from this source if prompted.
2. Open Latchkey.
3. Tap Grant and enable "Allow access to manage all files".
4. Tap Start server.
5. Optional LAN: open LAN, tap Enable LAN, then Show QR.
   On the other phone, open Latchkey, tap Scan, and scan that QR.
6. Optional Bluetooth: on both phones open Bluetooth, grant Nearby devices,
   enable sharing on the host, bond the phones, and approve the pairing.
7. Tap Pair assistant (this copies a 2-minute, single-use link).
8. Fresh agent bootstrap: fetch the website and single toolbox:
     curl -fsS 'http://127.0.0.1:39401/?format=json'
     curl -fsS http://127.0.0.1:39401/toolbox.zip -o toolbox.zip
     unzip toolbox.zip
   Read latchkey-toolbox/AGENT.md, BUILD.md, and micro-powers/SKILL.md.
   The app also publishes index.html, info.md, info.json, and toolbox.zip to
   /sdcard/Download/Latchkey/.
9. Pair once, using the client from the extracted toolbox:
     node latchkey-toolbox/client/latchkey.mjs pair --clipboard
10. Then use the client without a key:
     node latchkey-toolbox/client/latchkey.mjs ls /sdcard

Source archive: $(basename "$SOURCE")
The legacy key is still available for older clients.
Loopback listens on 127.0.0.1:39401; the optional LAN bridge uses TLS on
port 39403. LAN peers have full file access in this build. Bluetooth uses
secure RFCOMM and Latchkey-to-Latchkey pairing.

If the phone reboots, open Latchkey and start the server again.
EOF
  (cd "$RELEASE" && sha256sum "$(basename "$APK")" "$(basename "$SOURCE")" > SHA256SUMS)
  node "$ROOT/scripts/sign-release.mjs" "$RELEASE"
  # Keep a copy at the top level for easy tapping/sharing.
  cp "$APK" "$DEST/"
  cp "$SOURCE" "$DEST/"
  echo "published: $RELEASE"
else
  echo "WARNING: /sdcard/Download not available; APK left in $APK" >&2
fi
