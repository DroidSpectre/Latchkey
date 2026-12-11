#!/bin/sh
# Read-only Gates 1-3 checker for github-guardrails. Prints findings; never pushes.
# Usage (inside repo): sh <skill>/scripts/pre-push-check.sh [remote] [branch]
set -u
REMOTE="${1:-origin}"
BRANCH="${2:-main}"
fail=0
say() { printf '%s\n' "$*"; }
block() { printf 'BLOCK: %s\n' "$*"; fail=1; }
warn() { printf 'WARN: %s\n' "$*"; }
# Cycle F tiers: BLOCK = stop before push · FIX-FIRST = fix before next release
# · NOTE = informational/count-only. Findings print grouped BLOCK → FIX-FIRST
# → NOTE via buffered sections (each line: file/class + one-line remedy).
SEC_BLOCK=""; SEC_FIX=""; SEC_NOTE=""
add_block() { SEC_BLOCK="${SEC_BLOCK}$1
"; fail=1; }
add_fix() { SEC_FIX="${SEC_FIX}$1
"; }
add_note() { SEC_NOTE="${SEC_NOTE}$1
"; }
# Relay/placeholder identities are public-by-design, never personal leaks.
is_relay() { printf '%s' "$1" | grep -qE '@([A-Za-z0-9-]+\.)*users\.noreply\.github\.com$|@[A-Za-z0-9-]+\.noreply\.github\.com$|@github\.com$|@local$'; }

say "== Gate 0: identity =="
gh auth status 2>&1 | head -n 6 || warn "gh not authed (SSH may still work)"
git remote -v | head -n 4
say "user: $(git config user.name) <$(git config user.email)>"

say "== Gate 1: fresh remote state =="
FETCH_OK=1
if git fetch "$REMOTE" 2>/tmp/fetch.err; then
  say "fetched $REMOTE"
else
  FETCH_OK=0
  add_block "git fetch $REMOTE failed: $(cat /tmp/fetch.err | head -n 3) -- remedy: fix network/auth, re-run Gate 1"
fi
REMOTE_SHA="$(git rev-parse "$REMOTE/$BRANCH" 2>/dev/null || echo MISSING)"
say "remote $REMOTE/$BRANCH = $REMOTE_SHA"
say "local HEAD = $(git rev-parse HEAD) $(git log -1 --format=%s)"
if [ "$FETCH_OK" = "1" ] && [ "$REMOTE_SHA" != "MISSING" ]; then
  RONLY="$(git log --oneline "HEAD..$REMOTE/$BRANCH" | wc -l | tr -d ' ')"
  LONLY="$(git log --oneline "$REMOTE/$BRANCH..HEAD" | wc -l | tr -d ' ')"
  say "remote-only commits: $RONLY | local-only commits: $LONLY"
  [ "$RONLY" != "0" ] && add_fix "FIX-FIRST: remote has commits not in HEAD -- remedy: Gate 4 must name them; rebase/merge, never overwrite silently"
fi
say "object format: $(git rev-parse --show-object-format 2>/dev/null || echo unknown)"
DIRTY="$(git status --porcelain | wc -l | tr -d ' ')"
say "dirty/untracked entries: $DIRTY"
[ "$DIRTY" != "0" ] && add_fix "FIX-FIRST: working tree not clean ($DIRTY entries) -- remedy: stage by path, review git diff --cached"

say "== Gate 2: secrets & artifacts (run TWICE per release: pre-finalization + pre-publication) =="
TRACKED_BAD="$(git ls-files | grep -E '\.(keystore|jks|pem|key)$|(^|/)credentials\.json$|(^|/)buildkey\.json$' || true)"
if [ -n "$TRACKED_BAD" ]; then add_block "tracked secret-like files: $TRACKED_BAD -- remedy: git rm --cached, add to .gitignore, rotate if real"; else say "no tracked keystore/credentials files"; fi
# Bare PRIVATE KEY headers (transcripts quote BEGIN without END) + gh token shapes.
# Never print matched values: report file:line + pattern + length only (use --count via -o).
HITS="$(grep -rInE 'BEGIN [A-Z ]*PRIVATE KEY|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_-]{8,}|latchkey://pair\?' \
  --exclude-dir=.git --exclude-dir=build --exclude-dir=.opencode --exclude-dir=__pycache__ . 2>/dev/null | head -n 10 || true)"
# Exclude the checker's own pattern strings and the skill text itself.
HITS="$(printf '%s\n' "$HITS" | grep -v 'pre-push-check' | grep -v 'SKILL.md' || true)"
if [ -n "$HITS" ]; then add_block "possible secrets (values redacted): $HITS -- remedy: remove/rotate, fix at generator"; else say "secret grep clean (pre-finalization + pre-publication both required)"; fi

# HARDLINE (Dec 2026): no personal email in bytes or NEW commit metadata.
# "Personal" = YOUR addresses: distinct non-relay author/committer emails in
# history (never a committed blocklist file — that would leak the address).
# Tier 1 BLOCK: own address appears in tracked bytes.
# Tier 3 BLOCK: new commits (remote..HEAD) carry non-relay identity.
# Tier 2 WARN: other email-shaped strings (third-party attribution in
# transcripts is legitimate content — triage manually, count only).
# Full-history non-relay identities: WARN (breaking rewrite = separate Gate 4).
OWN_ADDRS="$(git log --all --format='%ae|%ce' 2>/dev/null | tr '|' '\n' | sort -u \
  | grep -vE '@([A-Za-z0-9-]+\.)*users\.noreply\.github\.com$|@[A-Za-z0-9-]+\.noreply\.github\.com$|@github\.com$|@local$|^$' || true)"
TIER1_CLEAN=1
if [ -n "$OWN_ADDRS" ]; then
  for a in $OWN_ADDRS; do
    hits="$(grep -rIniF "$a" --exclude-dir=.git --exclude-dir=build --exclude-dir=.opencode --exclude-dir=__pycache__ . 2>/dev/null \
      | grep -v 'pre-push-check' | grep -v 'SKILL.md' | head -n 3 || true)"
    if [ -n "$hits" ]; then add_block "OWN email address in tracked bytes (hardline): $hits -- remedy: scrub at generator, never hand-edit artifacts"; TIER1_CLEAN=0; fi
  done
fi
[ "$TIER1_CLEAN" = "1" ] && say "no own-address bytes (own set derived from history: $(printf '%s' "$OWN_ADDRS" | grep -c . || true) addresses)"
OTHER_N="$(grep -rInE '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}' \
  --exclude-dir=.git --exclude-dir=build --exclude-dir=.opencode --exclude-dir=__pycache__ . 2>/dev/null \
  | grep -vE '@([A-Za-z0-9-]+\.)*users\.noreply\.github\.com\b|@[A-Za-z0-9-]+\.noreply\.github\.com\b|@github\.com\b' \
  | grep -v 'pre-push-check' | grep -v 'SKILL.md' | wc -l | tr -d ' ')"
[ "$OTHER_N" != "0" ] && add_note "NOTE: other email-shaped strings in bytes (count only — third-party attribution is legitimate, triage): $OTHER_N lines"
if [ "$FETCH_OK" = "1" ] && [ "$REMOTE_SHA" != "MISSING" ]; then
  NEW_BAD="$(git log --format='%ae|%ce' "$REMOTE/$BRANCH..HEAD" 2>/dev/null | sort -u \
    | grep -vE '@([A-Za-z0-9-]+\.)*users\.noreply\.github\.com$|@[A-Za-z0-9-]+\.noreply\.github\.com$|@github\.com$|@local$' || true)"
  if [ -n "$NEW_BAD" ]; then add_block "new commits carry non-relay identity -- remedy: switch to noreply relay, amend"; else say "new-commit identities relay-only"; fi
fi
if [ -n "$OWN_ADDRS" ]; then
  add_fix "FIX-FIRST: non-relay identities exist in full history (count: $(printf '%s' "$OWN_ADDRS" | grep -c .) -- remedy: accept-and-monitor or per-repo rewrite plan (toolkit 08), separate Gate 4"
fi
CUR_EMAIL="$(git config user.email || true)"
case "$CUR_EMAIL" in
  *users.noreply.github.com) say "current identity: relay ✓" ;;
  *@github.com|*@local) add_fix "FIX-FIRST: current identity placeholder ($CUR_EMAIL) -- remedy: set noreply relay globally" ;;
  "") add_fix "FIX-FIRST: git user.email unset -- remedy: set noreply relay globally before committing" ;;
  *) add_fix "FIX-FIRST: current identity uses personal email -- remedy: switch to noreply relay globally" ;;
esac

for f in .gitignore; do
  [ -f "$f" ] || add_block "no .gitignore -- remedy: add one before first push"
done
# Cycle A: exact-commit CI verdict hint (read-only; full verdict in SKILL Gate 3).
# Derives owner/repo from the push remote; no-CI = CONDITIONAL GO + note.
CI_VERDICT="CONDITIONAL GO"
_remote_url="$(git remote get-url "$REMOTE" 2>/dev/null || true)"
OWNER_REPO="$(printf '%s' "$_remote_url" | sed -n 's#.*github\.com[:/]\([A-Za-z0-9_.-]*\)/\([A-Za-z0-9_.-]*\)\.git.*#\1/\2#p')"
if [ -z "$OWNER_REPO" ]; then OWNER_REPO="$(printf '%s' "$_remote_url" | sed -n 's#.*github\.com[:/]\([A-Za-z0-9_.-]*\)/\([A-Za-z0-9_.-]*\)$#\1/\2#p')"; fi
HEAD_SHA="$(git rev-parse HEAD 2>/dev/null || true)"
if [ -n "$OWNER_REPO" ] && [ -n "$HEAD_SHA" ]; then
  CR_JSON="$(gh api "repos/$OWNER_REPO/commits/$HEAD_SHA/check-runs?per_page=100" 2>/dev/null || true)"
  CR_N="$(printf '%s' "$CR_JSON" | python3 -c "import sys,json; d=json.load(sys.stdin); print(len(d.get('check_runs',[])))" 2>/dev/null || echo ERR)"
  if [ "$CR_N" = "ERR" ]; then CI_VERDICT="NO-GO (evidence unfetchable)"; add_block "CI evidence unfetchable -- remedy: check auth/network, re-run Gate 3 recipe"
  elif [ "$CR_N" = "0" ]; then add_note "NOTE: no CI runs on HEAD (no workflows?) -- verdict CONDITIONAL GO, local Gate 3 tests are the evidence"
  else CI_VERDICT="runs present -- apply Gate 3 verdict recipe"; add_note "NOTE: $CR_N check run(s) on HEAD -- apply Cycle A verdict recipe in SKILL.md Gate 3"
  fi
else
  add_note "NOTE: CI verdict skipped (cannot resolve owner/repo) -- apply Gate 3 recipe manually"
fi
say "CI verdict hint: $CI_VERDICT"
# Grouped output: BLOCK -> FIX-FIRST -> NOTE (Cycle F ordering).
if [ -n "$SEC_BLOCK" ]; then printf '== BLOCK (fix before push) ==\n%s' "$SEC_BLOCK"; fi
if [ -n "$SEC_FIX" ]; then printf '== FIX-FIRST (fix before next release) ==\n%s' "$SEC_FIX"; fi
if [ -n "$SEC_NOTE" ]; then printf '== NOTE (informational) ==\n%s' "$SEC_NOTE"; fi
say "NOTE: this checker covers Gates 0-2 only. Gate 3 (tests) + Gate 4 (approval) still required before any push."
say "== done (fail=$fail) =="
exit "$fail"
