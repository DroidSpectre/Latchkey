# LatchKey 2.12.39+113

Loopback: first free loopback port from 39401, 39402, 39408, 39409, 39410

LatchKey exposes a small discovery surface, one public starter kit, and a
paired full toolbox. It is not a general web server and serves no user files.

## Routes

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/` | Human HTML guide; use ?format=md or ?format=json for agents |
| `GET` | `/client-kit.zip` | Public starter kit: client, adapter, AGENT.md, short README (no pairing needed) |
| `GET` | `/health` | Plaintext JSON status and discovery fields |
| `POST` | `/pair` | Plaintext pairing token exchange |
| `POST` | `/rpc` | Encrypted file and control operations (full toolbox via op "toolbox" after pairing) |

## Client kit (public — no pairing needed)

Download `/client-kit.zip` (23.6 KiB, SHA-256 `b7495c784b08d6d0eecec57f60c7467e22ceca10bf05079dad80dec6d2aa3e73`).
It extracts to `latchkey-client-kit/` and contains the client, adapter,
agent guide, and a short README.

| Path | Size | SHA-256 |
|---|---|---|
| `AGENT.md` | 8.7 KiB | `89efe37c60a5f8d6…` |
| `README-front.md` | 806 B | `8476560c6e27ec5e…` |
| `SHA256SUMS` | 332 B | `169ae1d7cc138815…` |
| `client/latchkey.mjs` | 68.3 KiB | `6649a1edeca3f1b2…` |
| `client/mcp-adapter.mjs` | 4.7 KiB | `498e1c9151a2a487…` | 

## Full toolbox (paired only)

After pairing, fetch it over the encrypted channel: `node client/latchkey.mjs toolbox`.
(`/toolbox.zip` direct GET is refused without pairing.)
Full archive: 104.9 KiB, SHA-256 `5fdad8c81a87146749479d13f4bf722e8bf0c35359ac29fbe75e412d589a2da4`, extracts to `latchkey-toolbox/`.

| Path | Size | SHA-256 |
|---|---|---|
| `AGENT.md` | 8.7 KiB | `89efe37c60a5f8d6…` |
| `BUILD.md` | 24.4 KiB | `d7d10f32adaceebd…` |
| `README.md` | 1.5 KiB | `273b9368733cb037…` |
| `SHA256SUMS` | 3.8 KiB | `980e86488f4a5080…` |
| `build-pipeline/README.md` | 4.8 KiB | `5c0cdbe0fec45e0e…` |
| `build-pipeline/build-apk.sh` | 9.3 KiB | `de03ad1aca02ef2d…` |
| `build-pipeline/build.json.example` | 955 B | `2cdeb522be26bd01…` |
| `build-pipeline/examples/bionicshell.build.json` | 1.1 KiB | `42e8ecc34750005b…` |
| `build-pipeline/examples/latchkey.build.json` | 1.0 KiB | `551827fcfa9365b0…` |
| `build-pipeline/examples/sojourner.build.json` | 894 B | `9180ca169ba793eb…` |
| `build-pipeline/fetch-tools.sh` | 1.7 KiB | `c9ad4117561e56fc…` |
| `client/latchkey.mjs` | 68.3 KiB | `6649a1edeca3f1b2…` |
| `client/mcp-adapter.mjs` | 4.7 KiB | `498e1c9151a2a487…` |
| `diagnostics/README.md` | 1.5 KiB | `93709f4a5bf1f6f0…` |
| `diagnostics/full-diagnostic.mjs` | 7.1 KiB | `85c21b6e07f6b0c3…` |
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

## Quick start

1. Install LatchKey, grant All files access, and start the server.
2. Open `/` in a browser, or fetch `/?format=md` for this guide.
3. Download `/client-kit.zip` and extract it.
4. Pair with `node client/latchkey.mjs pair --clipboard`.
5. Run `node client/latchkey.mjs ls /sdcard`; fetch the full toolkit with
   `node client/latchkey.mjs toolbox` when needed.

The clipboard is the only pairing-token channel. Public routes expose no
token, key, credential, or file content.
