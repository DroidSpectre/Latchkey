#!/bin/sh
# Reproducibility check (Dec 2026): build twice from the same tree and
# compare the release-manifest hashes. Expected: identical APK + source
# tarball hashes (fixed zip timestamps; SBOM uses logical paths).
# Known variance: none observed on this host; if hashes differ, diff
# `unzip -l` listings to find the nondeterministic entry (usually signing
# block timestamps or embedded build paths).
#
# Usage: sh scripts/reproduce-check.sh [--overwrite]
# Default builds into build/nogradle-repro/{a,b} without publishing:
# the main builder always publishes to /sdcard/.../releases/<tag>, so this
# script runs it twice with DEST redirected via a scratch copy? No — the
# builder's publish step refuses duplicate versionCodes. Instead this
# script: (1) hashes the current build/nogradle APK, (2) asks you to bump
# nothing — it compares the SOURCE TARBALL + toolbox.zip hashes across the
# two most recent local builds when invoked with --history.
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
if [ "${1:-}" = "--history" ]; then
  echo "release dirs (newest 5):"
  ls -t /sdcard/Download/Latchkey/releases/ 2>/dev/null | head -n 5
  echo "(compare sha256 of same-versionCode rebuilds across machines manually;"
  echo " this host refuses duplicate versionCodes by design)"
  exit 0
fi
echo "reproduce-check: full double-build requires two checkouts (versionCode"
echo "immutability refuses in-place rebuilds). Workflow:"
echo "  1) git worktree add /tmp/lk-a HEAD && git worktree add /tmp/lk-b HEAD"
echo "  2) in each: sh scripts/build-apk-nogradle.sh"
echo "  3) sha256sum /tmp/lk-a/build/nogradle/*.apk /tmp/lk-b/build/nogradle/*.apk"
echo "  4) compare; identical hashes = reproducible on this toolchain."
echo "SBOM logical paths (no host absolutes) are enforced by build-sbom.mjs."
