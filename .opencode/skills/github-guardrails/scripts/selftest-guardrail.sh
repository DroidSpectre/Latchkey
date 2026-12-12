#!/bin/sh
# Self-test for pre-push-check.sh (github-guardrails v3.2).
# Builds throwaway fixture repos under mktemp, runs the checker against each,
# and asserts BLOCK/FIX-FIRST/NOTE placement. Never touches the network except
# localhost-free local git ops (no fetch: fixtures have no remote, so the
# checker's Gate 1 fetch fails by design -> we assert on Gate 2/2b lines only,
# plus exit code where deterministic). Usage: sh selftest-guardrail.sh
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
CHECKER="$HERE/pre-push-check.sh"
[ -f "$CHECKER" ] || { echo "FAIL setup: checker not found at $CHECKER" >&2; exit 2; }
PASS=0; FAILN=0
TMPROOT="$(mktemp -d)"
trap 'rm -rf "$TMPROOT"' EXIT INT TERM

mkfx() { # $1=name $2=remote-url-or-empty
  d="$TMPROOT/$1"; mkdir -p "$d"; cd "$d" || exit 2
  git init -q -b main . 2>/dev/null
  git config user.name "Guardrail Selftest"
  git config user.email "selftest@users.noreply.github.com"
  printf 'build/\n*.keystore\n' > .gitignore
  if [ -n "${2:-}" ]; then git remote add origin "$2"; fi
}

commit_all() { git add -A >/dev/null 2>&1; git commit -qm "fixture" >/dev/null 2>&1; }

run_checker() { # echoes output; sets RC
  OUT="$(sh "$CHECKER" origin main 2>&1)"; RC=$?
}

expect_contains() { # $1=label $2=needle ; uses $OUT
  case "$OUT" in
    *"$2"*) PASS=$((PASS+1)); printf 'ok   %s\n' "$1" ;;
    *) FAILN=$((FAILN+1)); printf 'FAIL %s (missing: %s)\n' "$1" "$2" ;;
  esac
}
expect_absent() { # $1=label $2=needle
  case "$OUT" in
    *"$2"*) FAILN=$((FAILN+1)); printf 'FAIL %s (unexpected: %s)\n' "$1" "$2" ;;
    *) PASS=$((PASS+1)); printf 'ok   %s\n' "$1" ;;
  esac
}
expect_rc() { # $1=label $2=want
  if [ "$RC" = "$2" ]; then PASS=$((PASS+1)); printf 'ok   %s (rc=%s)\n' "$1" "$RC";
  else FAILN=$((FAILN+1)); printf 'FAIL %s (rc=%s want %s)\n' "$1" "$RC" "$2"; fi
}

echo "== fixture 1: public-key pem allowed, private-key pem BLOCKs =="
mkfx pemtest
printf -- '-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAxxx\n-----END PUBLIC KEY-----\n' > docs-pub.pem
mkdir -p docs; printf -- '-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAxxx\n-----END PUBLIC KEY-----\n' > docs/release-public-key.pem
PKBEGIN='-----BEGIN '; PKEND=' KEY-----'; printf -- '%sPRIVATE%s\nMC4CAQAwBQYDK2VwBCIEIxxx\n%sPRIVATE%s\n' "$PKBEGIN" "$PKEND" "$PKBEGIN" "$PKEND" > evil.pem
commit_all; run_checker
expect_contains "pem: private-key tracked file BLOCKs" "evil.pem(private-key)"
expect_absent "pem: public-key pem does NOT block" "docs/release-public-key.pem"

echo "== fixture 2: latchkey pair placeholders are NOTE, real pair link BLOCKs =="
mkfx pairtest
printf 'see latchkey://pair?tok=SECRET&x=1 for docs\n' > README.md
PAIRQ='latchkey:'; printf 'real? %s//pair?scope=loopback&v=1&id=deadbeefcafe1234&tok=AbCdEfGhIjKlMnOpQrStUvWx\n' "$PAIRQ" > REAL.md
commit_all; run_checker
expect_contains "pair: placeholder classified NOTE" "placeholders only"
expect_contains "pair: non-placeholder pair link BLOCKs" "possible pair-link secrets"

echo "== fixture 3: bad workflow BLOCKs (injection + privileged + write-all) =="
mkfx badwf
mkdir -p .github/workflows
cat > .github/workflows/bad.yml <<'YAML'
name: Bad
on:
  pull_request_target:
permissions: write-all
jobs:
  evil:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: echo "${{ github.event.pull_request.title }}"
YAML
commit_all; run_checker
expect_contains "wf-bad: injection BLOCK" "workflow script injection (BLOCK)"
expect_contains "wf-bad: privileged+checkout BLOCK" "privileged trigger + checkout (BLOCK)"
expect_contains "wf-bad: write-all FIX-FIRST" "permissions write-all"

echo "== fixture 4: clean workflow passes Gate 2b, relay identity ok =="
mkfx goodwf
mkdir -p .github/workflows
cat > .github/workflows/ci.yml <<'YAML'
name: CI
on: [push]
permissions: {}
jobs:
  test:
    runs-on: ubuntu-latest
    permissions:
      contents: read
    steps:
      - uses: actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683 # v4.2.2
        with:
          persist-credentials: false
      - run: echo "hello"
YAML
commit_all; run_checker
expect_contains "wf-clean: Gate 2b audited clean (no BLOCK wf lines)" "Gate 2b done"
expect_absent "wf-clean: no injection BLOCK" "workflow script injection (BLOCK)"
expect_contains "identity: relay current identity ok" "current identity: relay"

echo "== fixture 5: bare PRIVATE KEY header in docs BLOCKs (SpectreGen lesson) =="
mkfx baretest
printf 'transcript quote: -----BEGIN RSA %s----- (truncated, no END)\n' 'PRIVATE KEY' > notes.txt
commit_all; run_checker
expect_contains "bare-header: PRIVATE KEY mention BLOCKs" "possible secrets"

echo "== fixture 6: personal-email identity FIX-FIRST (never relay) =="
mkfx identtest
printf 'hello\n' > a.txt
commit_all
git config user.email "someone.personal@gmail.com"
run_checker
expect_contains "identity: personal current email FIX-FIRST" "current identity uses personal email"

echo "== summary =="
echo "pass=$PASS fail=$FAILN"
[ "$FAILN" = "0" ] && echo "selftest-guardrail ok" || echo "selftest-guardrail FAILED"
[ "$FAILN" = "0" ]
