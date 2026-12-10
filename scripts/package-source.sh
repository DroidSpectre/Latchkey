#!/bin/sh
# Package the exact source tree for a release. Excludes build output, the
# debug keystore, and the bundled Android tools (aapt2/r8 are environment
# dependencies, not source).
set -e
ROOT="$1"
TAG="$2"
NAME="$3"
CODE="$4"
OUT="$5"
[ -n "$ROOT" ] && [ -n "$TAG" ] && [ -n "$NAME" ] && [ -n "$CODE" ] && [ -n "$OUT" ] || {
  echo "usage: package-source.sh <root> <tag> <versionName> <versionCode> <out.tar.gz>" >&2
  exit 2
}
[ -d "$ROOT/android/app/src/main" ] || { echo "missing Android source: $ROOT/android/app/src/main" >&2; exit 1; }
mkdir -p "$(dirname "$OUT")"
STAGE_ROOT="$ROOT/build/nogradle/source-stage"
STAGE="$STAGE_ROOT/Latchkey-$TAG"
rm -rf "$STAGE"
mkdir -p "$STAGE/android/app/src"
cp -a "$ROOT/android/app/src/main" "$STAGE/android/app/src/"
for dir in client scripts tests docs bin libs; do
  [ -d "$ROOT/$dir" ] && cp -a "$ROOT/$dir" "$STAGE/"
done
for file in README.md LICENSE NOTICE PLAN.md SECURITY.md VERSIONS.md SECURITY_REPORT.md \
            FULL_ACCESS_PROBE_REPORT.md next-version.properties; do
  [ -f "$ROOT/$file" ] && cp -a "$ROOT/$file" "$STAGE/"
done
cat > "$STAGE/SOURCE.txt" <<EOF
Latchkey source archive
=======================
Tag:          $TAG
versionName:  $NAME
versionCode:  $CODE
Packaged:     $(date -u '+%Y-%m-%dT%H:%M:%SZ')

This is the source used to build the APK in this release directory. It is
complete except for the excluded items below.

Included:
  android/app/src/main/   Android app, manifest, Java, resources
  client/                 dependency-free Node client
  libs/                   vendored zxing core-3.5.3.jar (Apache-2.0)
  scripts/                Gradle-free build and packaging scripts
  tests/                  self-test and crypto interop harness
  docs/                   protocol and transport plans
  bin/                    latchkey launcher
  README.md LICENSE NOTICE PLAN.md SECURITY.md VERSIONS.md SECURITY_REPORT.md
  FULL_ACCESS_PROBE_REPORT.md
  next-version.properties

Excluded:
  debug.keystore          local debug signing key (never publish)
  tools/aapt2             Android build tool (install/build from SDK)
  tools/r8.jar            D8/R8 jar (install from Android SDK)
  build/                  build output
  release APK/source copies

Build requirements:
  JDK 17, Android SDK platform android-35/android.jar, aapt2, D8 (R8),
  zipalign, apksigner, Node.js 18+, zip, and libs/core-3.5.3.jar (vendored,
  SHA-256 pinned). The build script's defaults assume this project path;
  override AAPT2, R8JAR, ANDROID_JAR, and JAVA_HOME as needed.

Source is provided as a snapshot, not a git repository. Preserve SHA-256
hashes in the release SHA256SUMS file when sharing.
EOF
tar --sort=name --owner=0 --group=0 --numeric-owner \
    -czf "$OUT" -C "$STAGE_ROOT" "Latchkey-$TAG"
sha256sum "$OUT"
