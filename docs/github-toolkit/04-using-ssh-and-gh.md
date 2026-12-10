# 04 — Using SSH and `gh` as an agent

Daily operations after setup (03). Every remote *write* still goes
through the skill's Gates 1–4; this page is the command reference.

## SSH git (push/pull)

```bash
ssh -T git@github.com                 # auth proof (exit 1 normal)
git remote -v                         # expect git@github.com:... remotes
git fetch origin                      # ALWAYS before push decisions
git rev-parse origin/main             # recorded lease SHA
git push origin main                  # normal fast-forward
git push origin feat/topic            # feature branch
git ls-remote origin refs/heads/main refs/tags/<tag>   # post-push proof
```

- Prefer `git@github.com:owner/repo.git` URLs (config in 03 pins the key).
- `Permission denied (publickey)` → key not registered, wrong
  `IdentityFile`, or an HTTPS rewrite is intercepting (07).
- Multiple keys/hosts: `IdentitiesOnly yes` + per-host `IdentityFile`
  prevents the agent from offering the wrong key ("Too many
  authentication failures" is the classic symptom).

## `gh` CLI (API operations)

```bash
gh auth status                        # who/what scopes (token masked)
gh auth login -h github.com -p https -w   # device flow: prints XXXX-XXXX code
gh auth setup-git                     # let git use gh credentials over HTTPS (optional)
gh repo view <owner>/<repo>           # metadata + README
gh pr list / gh pr create …           # pull requests
gh release create <tag> <assets…>     # only after checksum proof (skill Gate 6)
gh api repos/<owner>/<repo>/branches/main --jq .protected   # protection state
```

**Authenticating without giving the agent private info (verified flow):**

1. Agent runs `gh auth login -h github.com -p https -w` and shows you the
   one-time code (e.g. `0B70-9ACA`) + `https://github.com/login/device`.
2. **Split-screen tip (works on phones):** open OpenCode and your browser
   side-by-side, enter the code, sign in, and click **Authorize** while the
   agent's `gh` process is still polling. Codes live ~15 minutes; a detached
   background `gh` dies when its launching shell exits, so authorize promptly
   and watch for “Authentication complete.”
3. Agent verifies with `gh auth status` (token stays masked as `gho_****`).
   Tokens land in `~/.config/gh/hosts.yml` (or OS keyring) — never in chat,
   repos, or `opencode.json`.

Headless alternative (you generate it, you supply it): fine-grained PAT via
`GH_TOKEN` env or `{file:...}` interpolation — agent never types it.
Scopes: classic PAT minimum `repo, read:org, gist` (+`workflow` to push
`.github/workflows/*`); fine-grained PATs preferred — scope to the single
repo, Contents/Pull requests/Issues as needed, short expiry. Headless:
`GH_TOKEN=<pat> gh …` with the token supplied by *your* shell env, never
typed by the agent. Refresh missing scopes:
`gh auth refresh --scopes repo,workflow`. Prefer `--expiring` credentials
where offered (auto-refreshing; reduces leak window) — `gh auth login --expiring`.

## Git identity

```bash
git config user.name "Your Name"
git config user.email "you@users.noreply.github.com"  # privacy email from GitHub profile
git log -1 --format="%an <%ae>"
```

Attribution is public. Use your GitHub noreply address unless you
deliberately want a personal email in history (it cannot be scrubbed
later without a rewrite).

## Config files the agent touches (and must not)

| File | Agent may | Agent must not |
|---|---|---|
| `~/.ssh/config`, `~/.ssh/*.pub` | write/read | print private keys |
| `~/.ssh/id_*` (private) | use via ssh/git only | cat, copy into repo/chat, chmod 644 |
| `~/.config/opencode/opencode.json*` | MCP blocks with `{env:…}` refs | literal PATs/passwords |
| Repo `.gitignore`, skills, docs | edit + review diff | commit `.env`, keystores, credentials |
| `~/.config/gh/hosts.yml` | read `gh auth status` | paste token values |

## Quick health check (run before first push of a session)

```bash
gh auth status; ssh -T git@github.com 2>&1 | head -1
git remote -v; git status --porcelain; git fetch origin
sh ~/.opencode/skills/github-guardrails/scripts/pre-push-check.sh origin main
```
