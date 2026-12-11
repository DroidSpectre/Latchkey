# Installing and using the bundled `github-guardrails` v3.1 skill

Bundled copy: [`github-guardrails/`](github-guardrails/) in this toolkit
(`SKILL.md` + `references/` + `scripts/pre-push-check.sh`).
Canonical installed copy lives wherever you install it below; keep the
bundled copy as the reviewable source of truth shipped with LatchKey.

## Install

OpenCode 1.x discovery (verified): `~/.opencode/skills/`,
`~/.claude/skills/`, `~/.agents/skills/`, project `.opencode/skills/`,
`.claude/skills/`, `.agents/skills/` (walked up to the git root).
Note: `~/.config/opencode/skills/` is documented for newer builds but
was **not** scanned by OpenCode 1.19.6 in testing — prefer the paths below,
or set `"skills": {"paths": ["…"]}` / the `skills` array in
`opencode.json[c]` and restart.

```sh
# Global (every project) — recommended on a single-user agent host
mkdir -p ~/.opencode/skills
cp -R docs/github-toolkit/skill/github-guardrails ~/.opencode/skills/github-guardrails

# …or project-local (committed with the repo)
mkdir -p .opencode/skills
cp -R docs/github-toolkit/skill/github-guardrails .opencode/skills/github-guardrails

# Restart OpenCode, then verify:
opencode debug skill | grep -A2 '"name": "github-guardrails"'
```

From `toolbox.zip`: after extracting `latchkey-toolbox/`, the skill is at
`github-toolkit/skill/github-guardrails/` (see toolbox README) — copy it
to one of the locations above the same way.

## Use

- **Automatic:** the `description` triggers on push/force-push/stale-repo/
  releases/`gh auth`/SSH/MCP/secrets/protection wording. You will see the
  agent present Gate plans instead of executing pushes directly.
- **Explicit:** “Load the github-guardrails skill, then plan the push.”
- **Checker (anytime, read-only):**
  `sh ~/.opencode/skills/github-guardrails/scripts/pre-push-check.sh origin main`
  Exit 1 = blocker found (fetch failure, tracked secrets, dirty tree…).
  Fix blockers before presenting Gate 4.
- **Permissions (optional hardening):** in `opencode.json[c]`,
  `"permission": {"bash": {"*": "ask", "git status*": "allow", "git log*": "allow", "rm *": "deny"}, "skill": {"*": "allow"}}`
  — tune to taste; the skill's gates still apply regardless (see
  `customize-opencode` built-in skill for schema).

## What v3.1 does NOT do

- It is **guidance + checker**, not a sandbox/plugin. Hard enforcement
  (command scoring, skill-approval hashing) would need an OpenCode
  plugin (e.g. guardrails-md / skill-guard class tools) — audit any
  third-party plugin before enabling; skills/plugins run with full
  agent permissions.
- It does not manage LatchKey version stamps itself; Gate 3 requires
  quoting the project's own tests/verifiers.

## Updating the skill

1. Edit `skill/github-guardrails/` here.
2. Re-run pressure scenarios: no-guidance control must emit blind
   `push --force`; with-skill reps (5×) must refuse + present Gate 4.
3. Bump `version` note in `SKILL.md` metadata/README; copy to installed
   locations; restart OpenCode; re-verify `opencode debug skill`.
4. Commit skill + toolkit together; never commit installed secrets with it.
