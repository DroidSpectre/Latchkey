# LatchKey 2.12.47+121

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

Download `/client-kit.zip` (25.4 KiB, SHA-256 `4c5af29bbcf4afd450c88d903cfc107dba804c1f930398c79a8c7599091ebb5c`).
It extracts to `latchkey-client-kit/` and contains the client, adapter,
agent guide, and a short README.

| Path | Size | SHA-256 |
|---|---|---|
| `AGENT.md` | 10.2 KiB | `8cdabe10eb6945c2…` |
| `README-front.md` | 806 B | `07b06a32a816b4b7…` |
| `SHA256SUMS` | 332 B | `623174b3f82db5cf…` |
| `client/latchkey.mjs` | 71.3 KiB | `eba33ee1f7c673f7…` |
| `client/mcp-adapter.mjs` | 4.7 KiB | `498e1c9151a2a487…` | 

## Full toolbox (paired only)

After pairing, fetch it over the encrypted channel: `node client/latchkey.mjs toolbox`.
(`/toolbox.zip` direct GET is refused without pairing.)
Full archive: 106.7 KiB, SHA-256 `04b7cc5e18d1c33b4a123356b3eaad0cbbf732a702f17b31a97c82598a1fcfe4`, extracts to `latchkey-toolbox/`.
Its file inventory is intentionally NOT listed here — it is served
post-pairing (the info RPC) so unauthenticated probes learn existence +
integrity only, never contents.

## Quick start

1. Install LatchKey, grant All files access, and start the server.
2. Open `/` in a browser, or fetch `/?format=md` for this guide.
3. Download `/client-kit.zip` and extract it.
4. Pair with `node client/latchkey.mjs pair --clipboard`.
5. Run `node client/latchkey.mjs ls /sdcard`; fetch the full toolkit with
   `node client/latchkey.mjs toolbox` when needed.

The clipboard is the only pairing-token channel. Public routes expose no
token, key, credential, or file content.
