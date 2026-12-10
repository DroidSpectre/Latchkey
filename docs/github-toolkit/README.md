# GitHub Toolkit for Agents

How an AI agent (OpenCode or similar) works with *your* GitHub safely:
what the agent does, what only you can do, how SSH keys are generated and
registered, how the agent then uses SSH/`gh`/MCP to push and release, and
what to do when something goes wrong.

This toolkit ships with LatchKey (`docs/github-toolkit/` in source,
`github-toolkit/` in `toolbox.zip`). It contains **no keys, tokens, or
credentials** — only procedures, templates, and the bundled
`github-guardrails` v1 skill.

> Companion docs: [`01-agent-model.md`](01-agent-model.md) ·
> [`02-what-you-provide.md`](02-what-you-provide.md) ·
> [`03-ssh-keys.md`](03-ssh-keys.md) · [`04-using-ssh-and-gh.md`](04-using-ssh-and-gh.md) ·
> [`05-daily-workflows.md`](05-daily-workflows.md) ·
> [`06-security-and-emergencies.md`](06-security-and-emergencies.md) ·
> [`07-troubleshooting.md`](07-troubleshooting.md) ·
> [`skill/`](skill/) (bundled skill v1)

## TL;DR

1. **Agent generates** an SSH keypair on the agent host. **You register only
   the public key** on github.com. The private key never leaves the host.
2. **You never paste passwords or tokens into chat.** Auth is via
   `gh auth login` (browser/device flow you approve) or a fine-grained PAT
   you place in an environment variable / secret file *before* launching
   the agent.
3. Before **every** push the agent must fetch fresh, record the remote
   SHA, scan for secrets, re-run tests *in that session*, and show you a
   Gate 4 approval plan. No approval, no push — however urgent it feels.
4. The bundled skill [`skill/github-guardrails/`](skill/github-guardrails/SKILL.md)
   encodes those gates. Install it once (see its guide below); the agent
   loads it automatically on any GitHub task.

## Contents

| Guide | Who reads it | What it covers |
|---|---|---|
| [01-agent-model.md](01-agent-model.md) | Human + agent | The three GitHub surfaces (git-over-SSH, `gh` CLI/API, MCP/Actions), what “acting as you” means, trust boundaries |
| [02-what-you-provide.md](02-what-you-provide.md) | Human | Exact checklist of what you must supply (public-key registration, approvals, PAT env) and what you must never supply |
| [03-ssh-keys.md](03-ssh-keys.md) | Human + agent | Key generation, registration walkthrough, fingerprint verification, rotation/revocation |
| [04-using-ssh-and-gh.md](04-using-ssh-and-gh.md) | Agent | Daily SSH/`gh` recipes, config files, remotes, auth scopes |
| [05-daily-workflows.md](05-daily-workflows.md) | Human + agent | Branch/PR flow, stale-repo refresh, tagging & releases, MCP + Actions setup |
| [06-security-and-emergencies.md](06-security-and-emergencies.md) | Both | Secret hygiene, push protection, branch rules, leaked-key/token response, recovery |
| [07-troubleshooting.md](07-troubleshooting.md) | Both | Symptom → cause → fix table (auth, non-fast-forward, protection, MCP 422…) |

## Bundled skill: `github-guardrails` v1

Location: [`skill/github-guardrails/`](skill/github-guardrails/) —
`SKILL.md` (the gates), `references/` (push recipes + settings checklist),
`scripts/pre-push-check.sh` (read-only preflight).

**Install (pick one, then restart OpenCode):**

```sh
# Global (all projects) — OpenCode 1.x scans ~/.opencode/skills/ and ~/.claude/skills/
cp -R skill/github-guardrails ~/.opencode/skills/github-guardrails

# Project-local (this repo only)
mkdir -p .opencode/skills
cp -R skill/github-guardrails .opencode/skills/github-guardrails

# Verify discovery
opencode debug skill | grep -A2 '"name": "github-guardrails"'
```

**Use:** it triggers automatically on push/PR/tag/auth/MCP/release wording
(“Use when working with GitHub remotes…”). You can also force it:
“Load the github-guardrails skill before pushing.” Run the checker before
any push plan:

```sh
sh ~/.opencode/skills/github-guardrails/scripts/pre-push-check.sh origin main
```

Full walkthrough: [`skill/INSTALL-AND-USE.md`](skill/INSTALL-AND-USE.md).

## Licensing & provenance

LatchKey is Apache-2.0 (see repo `LICENSE`/`NOTICE` once added). This
toolkit's procedures summarize official GitHub Docs, OpenCode docs, and
the GitHub MCP Server guide; follow the upstream docs if they conflict.
AI assistance in drafting should be disclosed per project policy
(e.g. `Assisted-by:` commit trailers).

## Version

Toolkit v1 — bundled with LatchKey `v2.12.22+96`. Skill: `github-guardrails` v1.
If you change procedures, bump the skill version and re-run its
pressure scenarios (see `skill/INSTALL-AND-USE.md` → “Updating the skill”).
