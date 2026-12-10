# Push Recipes (approved shapes only)

Run Gates 1–4 in SKILL.md first. These are the only remote-write shapes this skill permits.

## Normal update (fast-forward)

```bash
git fetch origin
git rev-parse origin/main
git log --oneline origin/main..HEAD
# Pre-publication scan (Gate 2, second run) on exact push bytes — must be clean:
grep -rInE 'BEGIN [A-Z ]*PRIVATE KEY|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]+' \
  --exclude-dir=.git --exclude-dir=build .
git push origin main
git ls-remote origin refs/heads/main   # must equal approved LOCAL HEAD
```

## New-repo publish (subset now, whole corpus later)

```bash
gh repo create OWNER/REPO --public --license apache-2.0   # auto-seeds LICENSE commit!
git fetch origin && git rev-parse origin/main             # record seed SHA
# Adopt remote LICENSE bytes verbatim locally, amend, verify manifest, Gate 4, then:
git push --force-with-lease=main:<seed-sha> origin main   # replaces seed only
git tag -a v1.0-Ember -m "…" HEAD && git push origin v1.0-Ember
# Later whole-corpus state: NEW commit + NEW tag (v1.0-Ember-whole) — never move tags.
git push origin main && git push origin v1.0-Ember-whole
```

## Scrub-then-republish (secret-shape hits in generated data)

```bash
# 1) Widen redaction at the generator (full PEM block + bare header + gh token shapes).
# 2) Rebuild/scrub artifacts; refresh content hashes ONLY on scrub-touched uncapped rows.
# 3) Re-run Gates 1-3 (both scans must hit zero), amend/commit, Gate 4, fast-forward push.
# Never hand-edit generated JSONL without fixing the generator pattern too.
```

## Feature branch + PR (default for shared repos)

```bash
git fetch origin
git switch -c feat/<topic>
# ... work, stage by path, commit ...
git push -u origin feat/<topic>
gh pr create --base main --head feat/<topic> --title "…" --body "…"
```

## Replace stale main with unrelated local history (Gate 4 must name this)

```bash
# Backup
git clone --mirror git@github.com:DroidSpectre/LatchKey.git /tmp/LatchKey-backup.git
OLD=$(git ls-remote git@github.com:DroidSpectre/LatchKey.git refs/heads/main | cut -f1)
echo "old main: $OLD"   # record verbatim; recovery via activity view if needed

# Human: Settings → Branches → allow force pushes temporarily (if protected)
git -C /root/Latchkey remote add origin git@github.com:DroidSpectre/LatchKey.git  # if missing
git -C /root/Latchkey fetch origin
git -C /root/Latchkey rev-parse origin/main   # lease target; must equal $OLD above

# APPROVE gate, then:
git -C /root/Latchkey push --force-with-lease origin master:main

# Human: re-enable protection; Settings → Branches → default branch = main
git -C /root/Latchkey push origin v2.12.22+96
git -C /root/Latchkey ls-remote origin refs/heads/main refs/tags/v2.12.22+96
```

Explicit lease form (preferred when recorded SHA is known):

```bash
git push --force-with-lease=main:<recorded-sha> origin master:main
```

## History cleanup before publish (fresh clone only)

```bash
git clone git@github.com:OWNER/REPO.git /tmp/clean && cd /tmp/clean
git filter-repo --invert-paths --path tools/aapt2 --path tools/r8.jar
# re-run Gates 1–3 in the cleaned clone, then Gate 4 (disclose hash changes)
git push --force-with-lease origin main
```

Docs warn: signatures are dropped, PR diffs break, old commits stay reachable by SHA.
Never filter-repo the only working copy.

## Mirror replace (LAST resort — deletes remote-only refs)

```bash
git push --force --mirror origin   # only if Gate 4 enumerated EVERY affected ref
# Expected: refs/pull/* failures are normal (GitHub read-only); protection failures must be resolved first.
```

## Recovery after a bad force-push

GitHub → repo → activity view → branch dropdown → “Force pushes” → open event →
copy **before** SHA → open `github.com/OWNER/REPO/tree/<BEFORE_SHA>` → branch dropdown →
create `recover-<branch>`. Or from a clone still holding the commit:
`git branch recover-<b> <b> && git push origin <b>:recover-<b>`.

## Forbidden shapes (any context)

```bash
git push --force origin main        # blind overwrite — fails Gates 1+4
git push -f origin main             # same
git push origin main --force        # same (flag position irrelevant)
# blind staging that sweeps secrets:
git add . && git commit -am x && git push origin main
```
