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

## Can the phone app itself be the GitHub portal? (LatchKey idea, assessed)

Short answer: **a sign-in *button* yes; an embedded password page no.**
GitHub's own guidance (OAuth best practices + RFC 8252) is unambiguous:

- **Never** collect GitHub passwords inside an app-owned `WebView` — the
  host app can read every keystroke/cookie, there is no address bar to
  verify the origin, SSO breaks, and Google flags WebView OAuth outright.
  GitHub docs likewise warn that device-flow codes can be phished, so
  authorization must happen on the real `github.com` origin.
- **Safe pattern:** the app opens the *system browser* (or a Chrome Custom
  Tab / Auth Tab) to `github.com/login/device` (device flow) or the OAuth
  authorize URL **with PKCE + `state`**, receives only a token on return,
  stores it in Android Keystore, and shows status. No client secret ships
  in the APK (device flow needs only the public `client_id`; enable
  “Device flow” on your OAuth App in Developer settings). Treat the
  returned token as a *public-client* token: spoofable client_id, so scope
  it minimally (`repo` only if pushes via HTTPS are truly needed).
- **SSH from the app:** there is no JGit/SSH transport in LatchKey today,
  and adding one means shipping an SSH stack + key management that
  duplicates what the agent host already does far better (`ssh` binary +
  `~/.ssh/id_*`). Recommendation: keep git-over-SSH on the agent host;
  if a portal is ever built, limit it to *read/status + browser authorize*
  (repo lists, release checks) and hand pushes to the guarded agent flow.
  This toolkit deliberately does **not** recommend embedding credentials
  in LatchKey.
