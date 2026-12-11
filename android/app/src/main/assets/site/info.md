# LatchKey 2.12.33+107

Loopback: first free loopback port from 39401, 39402, 39408, 39409, 39410

LatchKey exposes a small discovery surface and one downloadable toolbox. It is
not a general web server and serves no user files.

## Routes

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/` | Human HTML guide; use ?format=md or ?format=json for agents |
| `GET` | `/toolbox.zip` | Single archive: client, AGENT.md, BUILD.md, micro-powers, GitHub toolkit, build pipeline, checksums |
| `GET` | `/health` | Plaintext JSON status and discovery fields |
| `POST` | `/pair` | Plaintext pairing token exchange |
| `POST` | `/rpc` | Encrypted file and control operations |

## Toolbox

Download `/toolbox.zip` (103.9 KiB, SHA-256 `2d0508816fc8d8c7d66e2a19b91d4e210d1a13fcbfc75d0cd8516a7c245b4617`).
It extracts to `latchkey-toolbox/`.

| Path | Size | SHA-256 |
|---|---|---|
| `AGENT.md` | 7.8 KiB | `988f0be71e72ca17…` |
| `BUILD.md` | 24.4 KiB | `d7d10f32adaceebd…` |
| `README.md` | 1.4 KiB | `26611043f0680388…` |
| `SHA256SUMS` | 3.8 KiB | `a743828450be9f18…` |
| `build-pipeline/README.md` | 4.8 KiB | `5c0cdbe0fec45e0e…` |
| `build-pipeline/build-apk.sh` | 9.3 KiB | `de03ad1aca02ef2d…` |
| `build-pipeline/build.json.example` | 955 B | `2cdeb522be26bd01…` |
| `build-pipeline/examples/bionicshell.build.json` | 1.1 KiB | `42e8ecc34750005b…` |
| `build-pipeline/examples/latchkey.build.json` | 1.0 KiB | `551827fcfa9365b0…` |
| `build-pipeline/examples/sojourner.build.json` | 894 B | `9180ca169ba793eb…` |
| `build-pipeline/fetch-tools.sh` | 1.7 KiB | `c9ad4117561e56fc…` |
| `client/latchkey.mjs` | 66.5 KiB | `ae2e3ef0ab240e3e…` |
| `client/mcp-adapter.mjs` | 4.7 KiB | `498e1c9151a2a487…` |
| `diagnostics/README.md` | 1.5 KiB | `93709f4a5bf1f6f0…` |
| `diagnostics/full-diagnostic.mjs` | 6.9 KiB | `c6120fd5aeace886…` |
| `diagnostics/report-schema.md` | 1.5 KiB | `eb8c077d00009608…` |
| `docs/MCP.md` | 1.3 KiB | `ad00ae1a61b881d1…` |
| `docs/release-public-key.pem` | 113 B | `508600266bbde61d…` |
| `github-toolkit/01-agent-model.md` | 4.9 KiB | `dcbcbaf9e252a8bc…` |
| `github-toolkit/02-what-you-provide.md` | 3.4 KiB | `d9b7fd6be52f5a7c…` |
| `github-toolkit/03-ssh-keys.md` | 3.4 KiB | `1b9fa51b5c70a4d6…` |
| `github-toolkit/04-using-ssh-and-gh.md` | 4.1 KiB | `8258dec7dc9e5b30…` |
| `github-toolkit/05-daily-workflows.md` | 4.0 KiB | `0158af0bd13c4b16…` |
| `github-toolkit/06-security-and-emergencies.md` | 3.2 KiB | `e5e41f3fc0e15c1b…` |
| `github-toolkit/07-troubleshooting.md` | 3.4 KiB | `5736eb8265f1ad4a…` |
| `github-toolkit/08-email-history-scrub-plan.md` | 4.3 KiB | `713cb097204498a3…` |
| `github-toolkit/README.md` | 4.4 KiB | `c4f57481d3f228b1…` |
| `github-toolkit/skill/INSTALL-AND-USE.md` | 3.1 KiB | `0319ba6ea94090cb…` |
| `github-toolkit/skill/github-guardrails/SKILL.md` | 26.1 KiB | `488dbe2d8e4f4fff…` |
| `github-toolkit/skill/github-guardrails/references/github-settings-checklist.md` | 2.1 KiB | `df727d31ddda8c77…` |
| `github-toolkit/skill/github-guardrails/references/push-recipes.md` | 4.2 KiB | `f91236b485fcdcd3…` |
| `github-toolkit/skill/github-guardrails/scripts/pre-push-check.sh` | 13.7 KiB | `081d20227487542c…` |
| `micro-powers.json` | 2.1 KiB | `482c137c2d0acfe7…` |
| `micro-powers/SKILL.md` | 7.7 KiB | `af21fe1414d9e2f3…` |
| `micro-powers/modules/micro-debug/SKILL.md` | 2.9 KiB | `085aef3685841994…` |
| `micro-powers/modules/micro-deliver/SKILL.md` | 2.0 KiB | `1e45883227f13730…` |
| `micro-powers/modules/micro-review/SKILL.md` | 2.6 KiB | `bf8737936add3d43…` |
| `micro-powers/modules/micro-skill/SKILL.md` | 2.3 KiB | `8b0c2dd4c90c5f61…` |
| `micro-powers/modules/micro-tdd/SKILL.md` | 2.2 KiB | `1f2e7998c3ba4a79…` |
| `scripts/verify-release.mjs` | 3.4 KiB | `ffdb87f1af3806a2…` | 

## Micro-powers

Core: `micro-powers/SKILL.md` (~1978 tokens). No subagents.
Load one module only when its trigger applies.

| Module | Path | Tokens | Use |
|---|---|---|---|
| `micro-debug` | `micro-powers/modules/micro-debug/SKILL.md` | ~735 | Systematic single-agent debugging. Use for any bug, failing test, build failure, or unexpected behavior before proposing a fix. Root cause first, then one minimal fix, then proof. |
| `micro-tdd` | `micro-powers/modules/micro-tdd/SKILL.md` | ~568 | Test-driven development for a single agent. Use before implementing any feature, bug fix, refactor, or behavior change. Failing test first, minimal code, refactor only while green. |
| `micro-review` | `micro-powers/modules/micro-review/SKILL.md` | ~656 | Single-agent code review and review reception. Use before declaring a task complete, before merging, or when receiving review feedback. No subagents: review your own diff and verify feedback before implementing it. |
| `micro-deliver` | `micro-powers/modules/micro-deliver/SKILL.md` | ~500 | Finish and deliver a single-agent change. Use when implementation is complete, tests pass, and you need to decide how to integrate, publish, or hand off the work. |
| `micro-skill` | `micro-powers/modules/micro-skill/SKILL.md` | ~602 | Optional guide for writing or editing an agent skill. Use when creating reusable process documentation, not for normal feature work. Single agent: test the skill manually with pressure prompts; do not require subagents. | 

## Quick start

1. Install LatchKey, grant All files access, and start the server.
2. Open `/` in a browser, or fetch `/?format=md` for this guide.
3. Download `/toolbox.zip` and extract it.
4. Pair with `node client/latchkey.mjs pair --clipboard`.
5. Run `node client/latchkey.mjs ls /sdcard`.

The clipboard is the only pairing-token channel. These routes expose no token,
key, credential, or file content.
