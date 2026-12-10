# 07 — Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| `ssh: Permission denied (publickey)` | Key not registered; wrong `IdentityFile`; HTTPS rewrite intercepting | `ssh-keygen -lf ~/.ssh/*.pub` vs GitHub fingerprint; check `~/.ssh/config`, `git config --list \| grep insteadof`; re-register `.pub` only |
| `Hi <user>! … no shell access` + exit 1 | **Normal** — GitHub rejects shell, auth succeeded | Ignore exit code; confirm with `git ls-remote` |
| `non-fast-forward … rejected` | Remote moved since fetch | Gate 1: `git fetch`, inspect `HEAD..origin/<b>`; integrate via rebase/merge/PR — never blind `-f` |
| Push rejected: branch protection / force-push | Protected branch, force-push blocked (default) | Human toggles *Allow force pushes* in Settings→Branches for the approved window; re-enable after. Agent never assumes protection state |
| Push blocked by push protection | Supported secret in commit | Remove secret, rewrite commit (`git commit --amend`), rotate if real credential; bypass URL only with recorded reason |
| `gh auth status`: not logged in | No browser approval yet, or code expired (~15 min) / poller died with its shell | Agent runs `gh auth login -h github.com -p https -w`; **split-screen:** OpenCode + browser side-by-side, enter code at github.com/login/device and Authorize while poller runs (04). Headless: `GH_TOKEN=…` from your shell env |
| `opencode mcp list`: HTTP 422 / DCR failed | OAuth auto-flow against `api.githubcopilot.com/mcp/` | Set `"oauth": false` + PAT `Authorization` header (05 §D) |
| `opencode mcp list`: No MCP servers | Config not saved / OpenCode not restarted | Edit `opencode.json[c]`, restart, `opencode mcp list` |
| Skill not discovered | Wrong scan dir (1.x: `~/.opencode/skills`, `.opencode/skills`, `~/.claude/skills`…) or server not restarted | Copy per `skill/INSTALL-AND-USE.md`; verify `opencode debug skill \| grep github-guardrails` |
| `pack exceeds maximum allowed size` / hung up | >2 GiB push or >100 MiB file | Split history, remove binaries via filter-repo / LFS; never commit SDK tools/archives as blobs |
| Hash-algorithm mismatch (`sha1` vs `sha256`) | Local/remote object formats differ | Recreate repo with matching `--object-format`; copy files to a fresh clone (hashes change) |
| `fatal: 'origin' does not appear…` in pre-push-check | Remote not configured yet | `git remote add origin git@github.com:<owner>/<repo>.git` (Gate 4 covers first push) |
| Agent offers wrong SSH key / “Too many failures” | Many keys, no `IdentitiesOnly` | Pin `IdentityFile` + `IdentitiesOnly yes` in `~/.ssh/config` (03) |
| Release asset upload fails / tag exists | Tag reused for different bytes | Immutable rule: bump version/tag; verify `sha256sum -c` before attaching |

## Diagnostic commands (safe, read-only)

```bash
gh auth status
ssh -vT git@github.com 2>&1 | grep -E 'Offering|Accepted|Hi '
ssh-keygen -lf ~/.ssh/id_ed25519_github.pub
git remote -v; git config --list | grep -E 'insteadof|user\.'
git fetch origin && git rev-parse origin/main
git ls-remote git@github.com:<owner>/<repo>.git HEAD
opencode mcp list; opencode mcp debug github
opencode debug skill | grep -A2 github-guardrails
sh ~/.opencode/skills/github-guardrails/scripts/pre-push-check.sh origin main
```

Still stuck? Capture the exact error + `git status` + remote SHA and
ask in a fresh session with the skill loaded — do not paste credentials.
