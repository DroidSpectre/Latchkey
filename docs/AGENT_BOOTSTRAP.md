# Agent discovery and asset serving (2.4.2)

## Problem

A fresh agent, with a fresh LatchKey install, has no copy of the client. Without
it the agent cannot pair. Earlier builds served one endpoint per document. That
worked, but the surface grew with every guide and forced each new client to
learn another URL.

Build 34 replaces the document endpoints with one static website and one
downloadable toolbox:

- `GET /` — a human guide as HTML
- `GET /?format=md` — the same guide as Markdown
- `GET /?format=json` — a machine-readable manifest
- `GET /toolbox.zip` — one archive with the client, guides, micro-powers, and
  checksums

Pairing and encrypted operations remain `POST /pair` and `POST /rpc`.

## Design

### Assets shipped in the APK

| Asset | Purpose |
|---|---|
| `assets/agent/AGENT.md` | Canonical handoff guide: discovery, pairing, commands, transports, limits |
| `assets/site/index.html` | Generated human guide (HTML) |
| `assets/site/info.md` | Generated agent guide (Markdown) |
| `assets/site/info.json` | Generated JSON manifest: routes, docs, module index, per-file hashes |
| `assets/site/toolbox.zip` | Generated single archive; deterministic ZIP with fixed timestamps |
| `pairing.json` (published) | Static metadata written at publish time: app, version, loopback URL, `website`/`info`/`toolbox`; no token or key |

`scripts/build-discovery.mjs` reads the canonical sources and writes all four
`assets/site/` files. The toolbox extracts to `latchkey-toolbox/` and contains:

```
AGENT.md
BUILD.md
README.md
client/latchkey.mjs
micro-powers/SKILL.md
micro-powers/modules/{micro-debug,micro-tdd,micro-review,micro-deliver,micro-skill}/SKILL.md
micro-powers.json
SHA256SUMS
```

`tests/selftest.mjs` checks the five routes, manifest version, toolbox size and
hash, every `SHA256SUMS` entry, and byte-for-byte equality with the canonical
AGENT, build guide, client, and micro-powers files.

### Discovery routes

| Route | Response |
|---|---|
| `GET /` | `text/html; charset=utf-8` — human guide |
| `GET /?format=md` | `text/markdown; charset=utf-8` — agent guide |
| `GET /?format=json` | `application/json; charset=utf-8` — manifest |
| `GET /toolbox.zip` | `application/zip` — single toolbox |
| `GET /health` | `application/json; charset=utf-8` — status and discovery fields |
| `POST /pair` | Pairing token exchange |
| `POST /rpc` | Encrypted file and control operations |

Properties:

- Loopback only. `RpcServer` binds `127.0.0.1` and rejects non-loopback
  `Host` headers.
- The `GET` routes are unauthenticated by design and expose only public
  documentation and client code from the signed APK.
- They never read credentials, pairing tokens, keys, logs, or file contents.
- `GET /` defaults to HTML; `?format=md` and `?format=json` are explicit. An
  agent may also send a matching `Accept` header.
- `/health` advertises `website` (`/`), `info` (`/?format=json`), and
  `toolbox` (`/toolbox.zip`); the old `readme`, `client`, `build`, and
  `microPowers` fields are gone.
- Responses use `Cache-Control: no-store` and
  `X-Content-Type-Options: nosniff`, like the rest of the server.

### Shared-storage publication

`AgentAssets.publish(context)` writes `index.html`, `info.md`, `info.json`,
`toolbox.zip`, and a generated `pairing.json` to
`/sdcard/Download/Latchkey/` when the server starts. This gives agents that can
read shared storage a zero-HTTP path to the full toolkit. Publication is
best-effort: a missing All-files grant logs `agent/publish-failed` and does not
stop the server. `pairing.json` carries static metadata only and must be treated
as untrusted; it never contains a token or key.

### Fresh-agent sequence

```
fresh agent                  LatchKey app (127.0.0.1:39401)        user
    |                                  |                             |
    |  GET /?format=json               |                             |
    |--------------------------------->|                             |
    | {version, website, toolbox, ...} |                             |
    |<---------------------------------|                             |
    |  GET /toolbox.zip                |                             |
    |--------------------------------->|                             |
    |  200 application/zip             |                             |
    |<---------------------------------|                             |
    |  unzip -> latchkey-toolbox/      |                             |
    |                                  |     tap "Pair assistant"    |
    |                                  |<----------------------------|
    |                                  |  latchkey://pair?...        |
    |                                  |     (clipboard only)        |
    |  pair --clipboard                |                             |
    |--------------------------------->|  POST /pair                 |
    |  per-client key (AES-256-GCM)    |                             |
    |<---------------------------------|                             |
    |  POST /rpc (X-Latchkey-Client)   |                             |
    |--------------------------------->|                             |
```

No token is ever served over HTTP. The clipboard remains the only pairing
token channel, and links stay 120-second single-use.

## Threat model

- **Unauthenticated routes:** only static, public content. The client, build
  guide, and micro-powers tree are already public in the source tree. No state
  is mutated by a `GET`.
- **Secret leakage:** the handlers never touch `PairStore`, `KeyStoreManager`,
  `PairingManager`, `BtPeerStore`, or `LanStore`. Logging records method,
  target, status, and byte counts only.
- **Drive-by local apps:** any app on the device can reach loopback. Serving the
  toolbox is equivalent to serving public documentation; the authenticated
  surface remains `/rpc`.
- **Write to shared storage:** publication uses the app's All-files access. If
  the grant is absent, publication fails closed and only the HTTP path remains.
- **Untrusted metadata:** `pairing.json` is written to shared storage from
  static values and package metadata. Another app or the user can modify it; an
  agent must not use it as a credential or trust anchor. It contains no token,
  key, credential, log, or file content.
- **Content injection:** site and toolbox assets are read from the APK at
  runtime; they are part of the signed APK and covered by the APK signature and
  release SHA-256.

## Build and release

1. Bump `next-version.properties`, `AndroidManifest.xml`, and
   `ServerRuntime.VERSION` together (the build refuses a mismatch).
2. Update `assets/agent/AGENT.md`, `docs/BUILD_PIPELINE.md`,
   `docs/MICRO_POWERS.md`, and `docs/micro-powers/` as needed.
3. Run `bash scripts/build-apk-nogradle.sh`; it invokes
   `scripts/build-discovery.mjs` before `aapt2 link`.
4. Verify the APK contains the assets:

   ```sh
   unzip -l build/nogradle/Latchkey-v2.4.2+36.apk | grep -E 'assets/(agent|site)/'
   ```

5. After install, verify the five routes:

   ```sh
   curl -fsS http://127.0.0.1:39401/ | head
   curl -fsS 'http://127.0.0.1:39401/?format=md' | head
   curl -fsS 'http://127.0.0.1:39401/?format=json' | python3 -m json.tool
   curl -fsS http://127.0.0.1:39401/toolbox.zip -o /tmp/toolbox.zip
   unzip -t /tmp/toolbox.zip
   cat /sdcard/Download/Latchkey/pairing.json
   ```

   The manifest `toolbox.sha256` and the published `toolbox.zip` must match.
   `pairing.json` must contain no token, key, or file path from shared storage
   beyond the documented discovery names.

## Bluetooth file transfer verification

The Bluetooth transport uses length-prefixed RFCOMM frames (`BtFrames`) with
an 8 MiB cap. File reads and writes are chunked by the client:

- default `--chunk-size` = 1 MiB; clamp = 64 KiB .. 4 MiB.
- a 4 MiB raw chunk becomes about 5.33 MiB of base64, plus a small JSON
  envelope, still below the 8 MiB frame limit.
- the Node client uses a 110 s timeout for Bluetooth RPCs; the host waits up
  to 120 s per peer RPC and the loopback proxy connection has a 115 s absolute
  deadline. A 4 MiB chunk took about 36 s on the tested RFCOMM link and fits;
  1 MiB remains the default for finer progress and retry granularity. Use
  `hash` to verify the result.

Regression coverage added in this version:

- `tests/BtFramesTest.java` — compiles the real `BtFrames` class and verifies:
  - a 4 MiB payload and an `MAX_FRAME - 1` payload round-trip byte-for-byte;
  - a payload larger than `MAX_FRAME` is rejected with `frame_too_large`;
  - an oversized length header and an unknown frame kind are rejected.
- `tests/btproxy.mjs` — simulates the host `bt-rpc` proxy and verifies chunked
  write/read of multi-MiB files through the Node client's Bluetooth path,
  including the CLI `put`/`get` commands and the `nextOffset`/`eof` read
  contract.

On-device verification completed on 2026-11-18: fresh 2.4.0+34 on SM-G781V
paired to SM-S166V over RFCOMM; random 2 MiB and 5 MiB files were pushed and
pulled with default 1 MiB chunks and with 2 MiB chunks, and `hash`/SHA-256
matched. A 4 MiB chunk exceeded build 34's 30 s client budget; build 35 raises
that budget to 110 s, and build 36 adds crash capture without changing the
transports. The earlier 394-byte push only proved pairing and framing. Install
36 on the controlling phone and retest 4 MiB chunks.

## Compatibility

- `2.2.0` (`versionCode` 31) introduced the bootstrap endpoints and asset
  packaging.
- `2.2.1` (`versionCode` 32) added generated `pairing.json` metadata and the
  corrected `AGENT.md`; build 31 was superseded before install.
- `2.3.0` (`versionCode` 33) added `/build.md`, `/micro-powers.md`, the
  corresponding assets and shared-storage copies, and the `build`/
  `microPowers` health fields. Build 33 was published but not installed before
  34.
- `2.4.0` (`versionCode` 34) replaces the document endpoints with the five-route
  site/toolbox design, removes the legacy asset copies, and advertises
  `website`/`info`/`toolbox` in `/health` and `pairing.json`.
- `2.4.1` (`versionCode` 35) raises the Bluetooth client RPC budget to 110 s
  and the loopback deadline to 115 s; the discovery/toolbox assets and routes
  are otherwise unchanged.
- `2.4.2` (`versionCode` 36) adds process-wide crash capture and keeps the
  discovery/toolbox surface unchanged.
- Older clients that only use `/health`, `/pair`, and `/rpc` are unaffected.
- Clients that fetched `/agent.md`, `/client/latchkey.mjs`, `/build.md`, or
  `/micro-powers.md` must switch to `/?format=json` plus `/toolbox.zip`; there
  are no compatibility redirects in build 34.
