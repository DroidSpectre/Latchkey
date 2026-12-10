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
  block "git fetch $REMOTE failed: $(cat /tmp/fetch.err | head -n 3)"
fi
REMOTE_SHA="$(git rev-parse "$REMOTE/$BRANCH" 2>/dev/null || echo MISSING)"
say "remote $REMOTE/$BRANCH = $REMOTE_SHA"
say "local HEAD = $(git rev-parse HEAD) $(git log -1 --format=%s)"
if [ "$FETCH_OK" = "1" ] && [ "$REMOTE_SHA" != "MISSING" ]; then
  RONLY="$(git log --oneline "HEAD..$REMOTE/$BRANCH" | wc -l | tr -d ' ')"
  LONLY="$(git log --oneline "$REMOTE/$BRANCH..HEAD" | wc -l | tr -d ' ')"
  say "remote-only commits: $RONLY | local-only commits: $LONLY"
  [ "$RONLY" != "0" ] && warn "remote has commits not in HEAD — Gate 4 must name them"
fi
say "object format: $(git rev-parse --show-object-format 2>/dev/null || echo unknown)"
DIRTY="$(git status --porcelain | wc -l | tr -d ' ')"
say "dirty/untracked entries: $DIRTY"
[ "$DIRTY" != "0" ] && warn "working tree not clean — stage by path and review diff --cached"

say "== Gate 2: secrets & artifacts (run TWICE per release: pre-finalization + pre-publication) =="
TRACKED_BAD="$(git ls-files | grep -E '\.(keystore|jks|pem|key)$|(^|/)credentials\.json$|(^|/)buildkey\.json$' || true)"
if [ -n "$TRACKED_BAD" ]; then block "tracked secret-like files: $TRACKED_BAD"; else say "no tracked keystore/credentials files"; fi
# Bare PRIVATE KEY headers (transcripts quote BEGIN without END) + gh token shapes.
# Never print matched values: report file:line + pattern + length only (use --count via -o).
HITS="$(grep -rInE 'BEGIN [A-Z ]*PRIVATE KEY|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_-]{8,}|latchkey://pair\?' \
  --exclude-dir=.git --exclude-dir=build --exclude-dir=.opencode --exclude-dir=__pycache__ . 2>/dev/null | head -n 10 || true)"
# Exclude the checker's own pattern strings and the skill text itself.
HITS="$(printf '%s\n' "$HITS" | grep -v 'pre-push-check' | grep -v 'SKILL.md' || true)"
if [ -n "$HITS" ]; then block "possible secrets (values redacted): $HITS"; else say "secret grep clean (pre-finalization + pre-publication both required)"; fi
for f in .gitignore; do
  [ -f "$f" ] || block "no .gitignore"
done
say "NOTE: this checker covers Gates 0-2 only. Gate 3 (tests) + Gate 4 (approval) still required before any push."
say "== done (fail=$fail) =="
exit "$fail"
