# 05 — Daily workflows: branches, releases, MCP, Actions

All workflows below assume the `github-guardrails` skill is loaded.
Recipes in full: [`skill/github-guardrails/references/push-recipes.md`](skill/github-guardrails/references/push-recipes.md);
settings you control in the browser:
[`skill/github-guardrails/references/github-settings-checklist.md`](skill/github-guardrails/references/github-settings-checklist.md).

## A. Normal change → PR (default for shared repos)

```bash
git fetch origin
git switch -c feat/<topic>
# …edit, stage BY PATH, review: git diff --cached …
node tests/selftest.mjs && node tests/btproxy.mjs     # this session
git push -u origin feat/<topic>                        # Gate 4 approved
gh pr create --base main --head feat/<topic> --title "…" --body "…"
```

Merge only via GitHub UI/PR (protection may require checks). Direct pushes
to `main` are for solo repos where you explicitly accept the risk — the
skill still requires Gates 1–4.

## B. Refreshing a stale repo (unrelated histories)

Path 1 (preserve local history) — see push-recipes.md. Essentials:
mirror-backup → human allows force-push → `git fetch` → record
`origin/main` SHA → Gate 4 (remote-only = whole old history) →
`git push --force-with-lease origin master:main` → push tag → human
re-enables protection + sets default branch. History cleanup (SDK
binaries in blobs) uses `git-filter-repo` in a **fresh clone** first;
disclose hash/signature churn in the plan.

## C. Tagging & GitHub Releases

```bash
git tag -a v<version>+<code> -m "…" <approved-sha>
git push origin v<version>+<code>
sha256sum -c SHA256SUMS
node scripts/verify-release.mjs <release-dir>     # or your project's verifier
gh release create v<version>+<code> \
  --title "…" --notes-file RELEASE_NOTES.md \
  <apk> <source.tar.gz> SHA256SUMS RELEASE.sig
git ls-remote origin refs/tags/v<version>+<code>
```

Rules: tags/releases are immutable — never reuse a tag/versionCode for
different bytes; bump instead. Attach only checksum-verified artifacts.

## D. GitHub MCP server (agent ↔ GitHub API tools)

Remote (recommended, per official install-opencode guide):

```jsonc
// ~/.config/opencode/opencode.jsonc  (restart OpenCode after editing)
{ "$schema": "https://opencode.ai/config.json",
  "mcp": { "github": {
    "type": "remote", "url": "https://api.githubcopilot.com/mcp/",
    "enabled": true, "oauth": false,
    "headers": { "Authorization": "Bearer {env:GITHUB_PERSONAL_ACCESS_TOKEN}" }
  }}}
```

- `oauth:false` is **required** with a PAT (GitHub has no dynamic client
  registration; without it `opencode mcp list` fails HTTP 422).
- Env syntax is `{env:VAR}` / `{file:path}` — **not** `${env:VAR}`.
- Export `GITHUB_PERSONAL_ACCESS_TOKEN` (fine-grained, repo-scoped) in
  your shell *before* launching OpenCode. Verify:
  `opencode mcp list`, `opencode mcp debug github`.
- The server registers many tools → context cost. Limit with the
  `X-MCP-Toolsets` header or disable `github_*` globally
  (`"tools": {"github_*": false}`) and enable per-agent.
- Local Docker variant: `"command": ["docker","run","-i","--rm",…,
  "ghcr.io/github/github-mcp-server"]` with `"environment"` (not `env`).

## E. Actions agent (`/oc` in issues/PRs)

```bash
opencode github install   # guided: GitHub App + workflow + secrets
```

Manual equivalent: install `github.com/apps/opencode-agent` on the repo,
add `.github/workflows/opencode.yml` (`anomalyco/opencode/github@latest`,
`model: provider/model` **required**, `ANTHROPIC_API_KEY` in Actions
secrets, `id-token: write`, `contents: read`), then comment
`/oc <task>` on issues/PRs. Alternative without the App:
`use_github_token: true` with `contents/pull-requests/issues: write`.
Secrets live in Actions secrets — never in the repo.

## F. Skills in this repo

Project skills live in `.opencode/skills/<name>/SKILL.md` (committed,
reviewable). Global skills in `~/.opencode/skills/`. This toolkit's
skill: copy `skill/github-guardrails/` per [`skill/INSTALL-AND-USE.md`](skill/INSTALL-AND-USE.md),
restart OpenCode, verify with `opencode debug skill`.
