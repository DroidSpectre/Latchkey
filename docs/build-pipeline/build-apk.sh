#!/bin/sh
# Generic no-Gradle Android APK builder (project-agnostic).
#
# Reads <project>/build.json and runs the shared pipeline:
#   [pre_build hooks] -> aapt2 compile -> aapt2 link (+R.java, +assets)
#   -> javac -> D8 -> package -> zipalign -> apksigner
#   -> [post_build hooks] -> publish + SHA256SUMS (+ optional Ed25519 sign)
#
# Toolchain is NEVER bundled: point JAVA_HOME / ANDROID_HOME (or the
# AAPT2/R8JAR/ANDROID_JAR/ZIPALIGN/APKSIGNER overrides) at your SDK/JDK.
# See README.md "Fetching the tools" in this directory.
#
# Usage: build-apk.sh [--config <build.json>] [--dry-run] [--overwrite]
# Exit codes: 0 ok, 1 config/tool missing, 2 versionCode reuse refusal.
set -eu

CONFIG="build.json"
DRY_RUN=0
OVERWRITE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --config) CONFIG="$2"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --overwrite) OVERWRITE=1; shift ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) echo "unknown arg: $1" >&2; exit 1 ;;
  esac
done
[ -f "$CONFIG" ] || { echo "config not found: $CONFIG" >&2; exit 1; }

command -v python3 >/dev/null || { echo "python3 required (config parsing)" >&2; exit 1; }
command -v jq >/dev/null 2>&1 && HAVE_JQ=1 || HAVE_JQ=0

# --- config extraction (python3 always available; jq optional fast path) ---
cfg() { python3 - "$CONFIG" "$1" <<'PY'
import json, sys
cfg = json.load(open(sys.argv[1]))
key = sys.argv[2]
cur = cfg
for part in key.split("."):
    cur = cur.get(part, {}) if isinstance(cur, dict) else {}
if isinstance(cur, (dict, list)):
    print(json.dumps(cur))
else:
    print(cur if cur is not None else "")
PY
}

ROOT="$(python3 -c "import json,sys;print(json.load(open('$CONFIG')).get('root','.') )")"
# shellcheck disable=SC1003
NAME="$(cfg versionName)"; CODE="$(cfg versionCode)"
PKG_APP="$(cfg app.name)"; PACKAGE="$(cfg app.package)"
MIN_SDK="$(cfg app.minSdk)"; TARGET_SDK="$(cfg app.targetSdk)"
RES_DIR="$(cfg paths.res)"; MANIFEST="$(cfg paths.manifest)"
SRC_DIR="$(cfg paths.src)"; ASSETS_DIR="$(cfg paths.assets)"
OUT_DIR="$(cfg paths.out)"; RELEASE_DIR="$(cfg paths.releaseDir)"
DEST="$(cfg paths.publishDir)"
KEYSTORE="$(cfg signing.keystore)"; KS_ALIAS="$(cfg signing.alias)"
KS_PASS="$(cfg signing.storePass)"; KEY_PASS="$(cfg signing.keyPass)"
[ -n "$NAME" ] && [ -n "$CODE" ] || { echo "build.json: versionName/versionCode required" >&2; exit 1; }

# --- toolchain resolution (env overrides win; tools/ fallbacks last) ---
JAVA_HOME="${JAVA_HOME:-}"
[ -n "$JAVA_HOME" ] && export PATH="$JAVA_HOME/bin:$PATH"
ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
AAPT2="${AAPT2:-$ANDROID_HOME/build-tools/36.0.0/aapt2}"
[ -x "$AAPT2" ] || AAPT2="${AAPT2:-$ROOT/tools/aapt2}"
R8JAR="${R8JAR:-$ANDROID_HOME/build-tools/36.0.0/lib/d8.jar}"
[ -f "$R8JAR" ] || R8JAR="${R8JAR:-$ROOT/tools/r8.jar}"
ZIPALIGN="${ZIPALIGN:-}"
[ -n "$ZIPALIGN" ] || ZIPALIGN="$(command -v zipalign || true)"
[ -n "$ZIPALIGN" ] || ZIPALIGN="$ANDROID_HOME/build-tools/36.0.0/zipalign"
APKSIGNER="${APKSIGNER:-}"
[ -n "$APKSIGNER" ] || APKSIGNER="$(command -v apksigner || true)"
[ -n "$APKSIGNER" ] || APKSIGNER="$ANDROID_HOME/build-tools/36.0.0/apksigner"
ANDROID_JAR="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}"
[ -f "$ANDROID_JAR" ] || ANDROID_JAR="$ANDROID_HOME/platforms/android-36/android.jar"
ECJ_JAR="${ECJ_JAR:-}"   # optional: set to use ECJ instead of javac (BionicShell-style)

for t in "$AAPT2" "$ZIPALIGN" "$APKSIGNER"; do
  [ -x "$t" ] || { echo "tool missing/not executable: $t (fetch per README)" >&2; exit 1; }
done
[ -f "$ANDROID_JAR" ] || { echo "android.jar missing: $ANDROID_JAR" >&2; exit 1; }
command -v javac >/dev/null || { echo "javac missing: set JAVA_HOME to JDK 17" >&2; exit 1; }

run_hook() { # run_hook <kind> ; kinds: pre_build post_build
  python3 - "$CONFIG" "$1" <<'PY'
import json, subprocess, sys
cfg = json.load(open(sys.argv[1]))
hooks = cfg.get("hooks", {}).get(sys.argv[2], []) or []
for h in hooks:
    print("+ hook:", h, flush=True)
    r = subprocess.run(h, shell=True)
    sys.exit(r.returncode)
PY
}

TAG="v${NAME}+${CODE}"
APK_NAME="${PKG_APP}-${TAG}.apk"
echo "build-pipeline: $PKG_APP $TAG (package=$PACKAGE min=$MIN_SDK target=$TARGET_SDK)"

if [ "$DRY_RUN" = "1" ]; then
  echo "dry-run: toolchain OK (aapt2=$AAPT2)"
  echo "dry-run: would build $APK_NAME -> $OUT_DIR, publish -> $DEST/releases/$TAG"
  echo "dry-run: manifest=$MANIFEST res=$RES_DIR src=$SRC_DIR assets=$ASSETS_DIR"
  exit 0
fi

# Immutability refusal (universal rule; set --overwrite only for dev rebuilds)
if [ -n "$DEST" ] && [ -d "$DEST/releases" ] && [ "$OVERWRITE" != "1" ]; then
  for existing in "$DEST"/releases/*; do
    [ -e "$existing" ] || continue
    case "$(basename "$existing")" in
      *"+$CODE"|*"+$CODE"-r*)
        echo "REFUSING TO PUBLISH: versionCode $CODE already exists ($existing)." >&2
        echo "Bump versionCode, or pass --overwrite for a development rebuild." >&2
        exit 2 ;;
    esac
  done
fi

mkdir -p "$OUT_DIR/res" "$OUT_DIR/gen" "$OUT_DIR/classes" "$OUT_DIR/dex"
run_hook pre_build

echo "[1/6] aapt2 compile resources"
"$AAPT2" compile --dir "$RES_DIR" -o "$OUT_DIR/res"
echo "[2/6] aapt2 link + R.java"
LINK_ARGS="--min-sdk-version $MIN_SDK --target-sdk-version $TARGET_SDK --java $OUT_DIR/gen -I $ANDROID_JAR --manifest $MANIFEST"
[ -n "$ASSETS_DIR" ] && [ -d "$ASSETS_DIR" ] && LINK_ARGS="$LINK_ARGS -A $ASSETS_DIR"
# shellcheck disable=SC2086
"$AAPT2" link -o "$OUT_DIR/base.apk" $LINK_ARGS "$OUT_DIR/res"/*.flat

echo "[3/6] compile (javac or ECJ)"
find "$SRC_DIR" "$OUT_DIR/gen" -name '*.java' > "$OUT_DIR/sources.txt" 2>/dev/null || true
LIBS_CP="$(find "$ROOT/libs" -name '*.jar' 2>/dev/null | tr '\n' ':' || true)"
if [ -n "$ECJ_JAR" ] && [ -f "$ECJ_JAR" ]; then
  java -jar "$ECJ_JAR" -encoding UTF-8 -source 8 -target 8 -proc:none \
    -bootclasspath "$ANDROID_JAR" -d "$OUT_DIR/classes" @"$OUT_DIR/sources.txt"
else
  # shellcheck disable=SC2086
  javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options \
    -cp "$ANDROID_JAR:$LIBS_CP" -d "$OUT_DIR/classes" @"$OUT_DIR/sources.txt"
fi

echo "[4/6] D8 dex"
# shellcheck disable=SC2046,SC2086
java -cp "$R8JAR" com.android.tools.r8.D8 --lib "$ANDROID_JAR" \
  --min-api "$MIN_SDK" --output "$OUT_DIR/dex" \
  $(find "$OUT_DIR/classes" -name '*.class') $(find "$ROOT/libs" -name '*.jar' 2>/dev/null || true)
# merge dex into linked apk (absolute paths; run from OUT_DIR like the reference scripts)
cp "$OUT_DIR/base.apk" "$OUT_DIR/unsigned.apk"
(cd "$OUT_DIR" && zip -Xqj unsigned.apk dex/classes.dex) # -X: no UT/ux extras (reproducibility, Dec 2026)

echo "[5/6] zipalign"
# 16 KB guard (Dec 2026): native libs => align .so to 16 KiB (Play targetSdk
# 35+ requirement). Pure-Java APKs unaffected. Requires zipalign with -P
# (SDK build-tools >=35); Debian zipalign 0.9 lacks -P -> fail closed.
# PIPELINE NOTE: ZIPALIGN resolution prefers PATH zipalign — if that is the
# 0.9 build, set ZIPALIGN=$ANDROID_HOME/build-tools/36.0.0/zipalign (a real
# binary, not a symlink) or fetch build-tools via fetch-tools.sh.
if unzip -l "$OUT_DIR/unsigned.apk" 2>/dev/null | grep -qE '^\s*[0-9]+ .*lib/.*\.so$'; then
  echo "native libs detected: requiring 16 KB alignment (-P 16)" >&2
  if "$ZIPALIGN" -P 16 -f 4 "$OUT_DIR/unsigned.apk" "$OUT_DIR/aligned.apk" 2>/dev/null && \
     "$ZIPALIGN" -c -P 16 4 "$OUT_DIR/aligned.apk"; then
    echo "16 KB alignment OK"
  else
    echo "REFUSING: native libs present but 16 KB alignment unavailable/failed." >&2
    echo "Set ZIPALIGN to SDK build-tools >=35 zipalign (see fetch-tools.sh), retry." >&2
    exit 1
  fi
else
  "$ZIPALIGN" -f 4 "$OUT_DIR/unsigned.apk" "$OUT_DIR/aligned.apk"
  "$ZIPALIGN" -c 4 "$OUT_DIR/aligned.apk"
fi

echo "[6/6] sign + verify"
[ -n "$KS_PASS" ] || { echo "signing.storePass empty: set it in build.json (local only, never commit) or KS_PASS env" >&2; exit 1; }
[ -n "$KEYSTORE" ] && [ -f "$KEYSTORE" ] || {
  echo "signing.keystore missing: $KEYSTORE (create with keytool; never commit)" >&2; exit 1; }
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:${KEY_PASS:-$KS_PASS}" \
  --out "$OUT_DIR/$APK_NAME" "$OUT_DIR/aligned.apk"
"$APKSIGNER" verify --print-certs "$OUT_DIR/$APK_NAME" >/dev/null

run_hook post_build

echo
echo "APK: $OUT_DIR/$APK_NAME"
sha256sum "$OUT_DIR/$APK_NAME" || python3 -c "import hashlib,sys;print(hashlib.sha256(open(sys.argv[1],'rb').read()).hexdigest(), sys.argv[1])" "$OUT_DIR/$APK_NAME"

# Optional source archive + publish (project hook decides contents via post_build;
# default: whole-tree tarball excluding build output + keystores + SDK tools)
SRC_TAR="$OUT_DIR/${PKG_APP}-${TAG}-source.tar.gz"
if [ "$(cfg publish.sourceArchive)" = "True" ] || [ "$(cfg publish.sourceArchive)" = "true" ]; then
  tar -czf "$SRC_TAR" --exclude='./build' --exclude='./dist' --exclude='./releases' \
    --exclude='./.git' --exclude='./.superpowers' --exclude='*.apk' \
    --exclude='*.keystore' --exclude='./tools' -C "$ROOT" .
  echo "Source: $SRC_TAR"; sha256sum "$SRC_TAR" || true
fi

if [ -n "$DEST" ]; then
  RELEASE="$DEST/releases/$TAG"; mkdir -p "$RELEASE"
  cp "$OUT_DIR/$APK_NAME" "$RELEASE/"
  [ -f "$SRC_TAR" ] && cp "$SRC_TAR" "$RELEASE/"
  printf '%s %s\n' "$(sha256sum "$RELEASE/$APK_NAME" | cut -d' ' -f1)" "$(basename "$APK_NAME")" > "$RELEASE/SHA256SUMS"
  # shellcheck disable=SC2001
  [ -f "$SRC_TAR" ] && sha256sum "$RELEASE/$(basename "$SRC_TAR")" | sed "s| .*/|  |" \
    | awk '{print $1"  "$2}' >> "$RELEASE/SHA256SUMS" || true
  echo "published: $RELEASE"
fi
