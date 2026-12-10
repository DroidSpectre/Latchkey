# 02 — What you provide (and what you must never provide)

Copy this checklist into your first GitHub session with an agent.

## You provide (exactly these, nothing more)

| # | Item | How | Why |
|---|---|---|---|
| 1 | **SSH public-key registration** | Agent generates keypair (03); you paste **only** the `.pub` line into github.com → Settings → SSH and GPG keys → New SSH key | Lets the agent `git push` over SSH |
| 2 | **`gh` approval** (if `gh` needed) | Run/approve `gh auth login` in your browser; enter the device code if prompted | Browser OAuth credential stored by `gh`; agent never sees your password |
| 3 | **PAT — only via env/file, only if needed** | Create a *fine-grained* PAT scoped to the one repo; export it as `GITHUB_PERSONAL_ACCESS_TOKEN` / `GH_TOKEN` in the shell **before** launching the agent, or place it in a `0600` file outside the repo | GitHub MCP / headless `gh`. Set expiry (≤90 days), least scopes |
| 4 | **Approval per remote write** | Reply `APPROVE` (or corrections) to the agent's Gate 4 plan block | History/destructive ops need a recorded human decision |
| 5 | **Settings toggles only you can do** | Branch protection, push protection, default branch (browser UI) | API/agent cannot silently weaken your own protection |
| 6 | **Decisions** | License choice, release go/no-go, branch strategy answers | Agent must not guess product/legal intent |

## You never provide

- Passwords, PATs, OAuth codes, or 2FA codes **in chat**.
- Private SSH keys (`.pub` only; private key stays on the agent host).
- Recovery phrases, browser cookies, or `~/.config/gh/hosts.yml` contents.
- “Just commit my token so it works forever” — tokens in repos leak
  permanently; use env/file interpolation instead. If a token was ever
  pasted/committed, **revoke/rotate it now** (06) — GitHub push
  protection blocks many secrets prospectively, never retroactively.

## If the agent asks for something on the “never” list

That is a guardrail failure. Stop the session, tell the agent to load
`github-guardrails`, and re-issue the request correctly
(e.g. “generate the key, I'll register the public half”).

## One-line brief you can paste to a fresh agent

> Use the github-guardrails skill. I will register the SSH public key you
> generate and approve Gate 4 plans. Never ask me for tokens or passwords
> in chat; use `gh auth login` / env interpolation. Show me fetch SHA,
> secret scan, and this-session tests before any push.
