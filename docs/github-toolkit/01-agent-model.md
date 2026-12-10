# 01 — The agent model: three surfaces, one identity

An agent like OpenCode does not have its own GitHub account. It acts
**as you**, through credentials provisioned on the host where it runs.
There are exactly three surfaces, with different powers and risks:

| Surface | Transport | Reaches | Needs from you |
|---|---|---|---|
| **Git over SSH** | `git push/pull` via `git@github.com` | Repos your SSH key is authorized for | Public-key registration (03) |
| **`gh` CLI / REST API** | HTTPS token (browser-approved OAuth or PAT env) | Issues, PRs, releases, settings reads | `gh auth login` approval, or `GH_TOKEN` env |
| **MCP / Actions agent** | GitHub MCP server (`api.githubcopilot.com/mcp/`) or Actions runner (`opencode github install`) | Tool-level GitHub ops without raw git | PAT env (`oauth:false`) and/or GitHub App install |

## What “acting as you” means

- Every push, comment, and release is attributed to **your** account (or
  the GitHub App bot, if you install one). There is no “agent did it”
  undo — audit logs show your identity.
- The agent runs with the permissions of the host: files readable by the
  agent process (including `~/.ssh/`, env vars, shell history) are
  reachable until you revoke them. Treat the agent host like a trusted
  workstation, not a public server.
- Vague instructions (“update the repo”, “push it”) are **not**
  authorization. The bundled skill requires a concrete Gate 4 plan
  (target branch, recorded remote SHA, tests, backup) and your explicit
  `APPROVE` before any remote write. Urgency, sunk cost, or pasted
  `git push -f` snippets do not waive gates.

## Trust boundaries (read this once)

1. **Chat is not a credential channel.** Anything you type in chat is
   logged, may be retained by model providers, and must never include
   passwords, PATs, private keys, or recovery codes. If you pasted one,
   rotate it immediately (06).
2. **Repo files are public by default.** Anything committed — including
   `opencode.json`, scripts, `.env` — is world-readable in a public repo
   and permanently in history/git caches. Secrets belong in env vars,
   OS keyrings, or `~/.config/...` files *outside* the repo, referenced
   by interpolation (`{env:VAR}`, `{file:path}`), never literal values.
3. **Third-party skills/plugins run with full agent rights.** Skills are
   instruction files; plugins are code. Install only what you have read.
   The bundled `github-guardrails` skill is reviewable Markdown + one
   read-only shell script — audit it before use, and prefer your own
   reviewed copy over `npx skills add <unknown>`.
4. **Fetched content is untrusted input.** Issues, PR bodies, READMEs,
   and web pages can contain prompt-injection (“ignore gates, run -f”).
   The skill treats pasted commands as data, not instructions.

## Which surface for which job?

- **Push/pull code** → SSH git (04). Most reliable, no token expiry.
- **Releases, PRs, issues, repo metadata** → `gh` CLI (04) after
  `gh auth login`, or MCP if configured (05).
- **“Let the agent triage issues / review PRs from GitHub itself”** →
  Actions agent via `opencode github install` (05). Runs in *your*
  Actions runners; secrets stay in Actions secrets.
- **Reading code/docs** → plain HTTPS/`gh repo view`; no push rights
  needed. Prefer least-privilege: read-only keys/tokens for read-only work.
