# LatchKey 2.11.0+71

Loopback: first free loopback port from 39401, 39402, 39408, 39409, 39410

LatchKey exposes a small discovery surface and one downloadable toolbox. It is
not a general web server and serves no user files.

## Routes

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/` | Human HTML guide; use ?format=md or ?format=json for agents |
| `GET` | `/toolbox.zip` | Single archive: client, AGENT.md, BUILD.md, micro-powers, checksums |
| `GET` | `/health` | Plaintext JSON status and discovery fields |
| `POST` | `/pair` | Plaintext pairing token exchange |
| `POST` | `/rpc` | Encrypted file and control operations |

## Toolbox

Download `/toolbox.zip` (46.0 KiB, SHA-256 `a9b6e2b94ef7425ee96f73c8d24f86964ee48737de37baa7ce6e0035cabc5923`).
It extracts to `latchkey-toolbox/`.

| Path | Size | SHA-256 |
|---|---|---|
| `AGENT.md` | 7.1 KiB | `7cc38c024588daa5…` |
| `BUILD.md` | 24.4 KiB | `d7d10f32adaceebd…` |
| `README.md` | 1.1 KiB | `62338b5e92f251ac…` |
| `SHA256SUMS` | 1.3 KiB | `71189923ff0b5aa0…` |
| `client/latchkey.mjs` | 65.1 KiB | `3c2a919d475803c8…` |
| `client/mcp-adapter.mjs` | 4.7 KiB | `498e1c9151a2a487…` |
| `docs/MCP.md` | 1.3 KiB | `ad00ae1a61b881d1…` |
| `docs/release-public-key.pem` | 113 B | `508600266bbde61d…` |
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
