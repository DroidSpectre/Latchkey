# Latchkey Security Report — v2.4.2+36 (build 36)

Device: Samsung SM-S166V, Android 16 (SDK 36), arm64.
APK SHA-256: `44476c56d575a8515b55a3e5bf6d4b24454026c59bab7c54dac6e780b4b27a3c`
(506,380 bytes). Source archive and its SHA-256 are in the release directory.

## Scope

Same-device loopback bridge plus optional **LAN TLS** and **Bluetooth RFCOMM**
transports:

- Loopback: `127.0.0.1:39401`, raw HTTP carrying an AES-256-GCM envelope.
- LAN: `0.0.0.0:39403`, TLS 1.2/1.3, QR pairing, per-peer keys, full file
  access for LAN peers by user decision.
- Bluetooth: opt-in secure RFCOMM, Latchkey-to-Latchkey pairing, per-peer keys.
- No ADB transport, no root, no Shizuku, no cloud service.

## What changed in 2.1.5 / 2.2.x

- **2.1.5 (`hash`):** `FileApi.hash` computes SHA-256 on the phone for a file
  or directory tree, with `maxFiles` (default 5000, max 50000), `maxBytes`
  (default 8 GiB, max 64 GiB), and `maxMs` (default 300 s, max 30 min) budgets.
  Hidden and VCS trees are skipped by default filters; `LanStore` requires
  `CAP_READ`. Only hashes and metadata leave the phone.
- **2.2.0 (agent bootstrap):** `AgentAssets` reads `agent/AGENT.md` and
  `agent/latchkey.mjs` from the signed APK; `RpcServer` serves them at
  loopback `GET /agent.md` and `GET /client/latchkey.mjs`; `/health`
  advertises `agent`, `readme`, and `client`; `LatchkeyService` publishes both
  files to `/sdcard/Download/Latchkey/` on server start. The build syncs the
  client asset from `client/latchkey.mjs` and links it with `aapt2 -A`.
- **2.2.1:** adds a generated `pairing.json` (app, version, versionCode,
  loopback URL, endpoint paths) to the shared-storage publication; it contains
  no token or key and is documented as untrusted metadata.
- **2.3.0 (build guide + micro-powers):** `AgentAssets` additionally reads
  `agent/BUILD.md` and `agent/MICRO_POWERS.md` from the signed APK; `RpcServer`
  serves them at loopback `GET /build.md` and `GET /micro-powers.md`;
  `/health` and `pairing.json` advertise `build` and `microPowers`;
  `LatchkeyService` publishes both files to `/sdcard/Download/Latchkey/`.
  The build script syncs both docs into assets, and `selftest.mjs` fails if
  any packaged asset differs from its repository source. The served content is
  static Markdown, with no code execution and no secret material.

## What changed in 2.4.2

- `LatchkeyApplication` installs `CrashLog` as the default uncaught-exception
  handler at process start, before activities or services initialize.
- Full redacted stack traces are appended to the app-private
  `files/crash.log` (256 KiB plus one backup), and a summary with the exception
  and top five frames is appended to the activity log.
- Redaction covers bearer authorizations and common key/value secret names
  (`apiKey`, `access_token`, `refresh_token`, `token`, `tok`, `secret`,
  `password`, `pairing`). The report is capped at 192 KiB before writing.
- `crash.log` is not served by the bridge and is outside shared storage;
  `FileApi` already rejects writes into the app data directory. No permissions,
  routes, or listeners were added.

## What changed in 2.4.1

- The Bluetooth client RPC budget is now 110 s (was 30 s), and the loopback
  HTTP connection deadline is 115 s (was 60 s). The Android peer RPC budget
  remains 120 s and the peer server timeout 130 s. This lets the maximum 4 MiB
  file chunk complete on ordinary RFCOMM links (~36 s measured) without
  changing the 8 MiB app frame cap or the default 1 MiB chunk.
- The longer deadline applies only to the loopback listener; LAN keeps its
  separate TLS/read deadlines. The loopback listener still rejects non-loopback
  `Host` headers and has no non-local exposure.
- The client's `--chunk-size` remains a raw byte count; 4 MiB is still the
  app-level maximum.

## What changed in 2.4.0

- Replaced the per-document endpoints with five routes: `GET /` (HTML,
  `?format=md`, `?format=json`), `GET /toolbox.zip`, `GET /health`, `POST /pair`,
  and `POST /rpc`. The old `/agent.md`, `/client/latchkey.mjs`, `/build.md`, and
  `/micro-powers.md` routes are absent.
- `scripts/build-discovery.mjs` generates the site and a deterministic
  `toolbox.zip` from one manifest. The ZIP contains `AGENT.md`, `BUILD.md`,
  `README.md`, the client, micro-powers core plus five modules,
  `micro-powers.json`, and per-file `SHA256SUMS`.
- `AgentAssets` reads `site/{index.html,info.md,info.json,toolbox.zip}` and
  publishes them with `pairing.json` to `/sdcard/Download/Latchkey/`. The
  legacy asset copies (`BUILD.md`, `MICRO_POWERS.md`, `latchkey.mjs`) were
  removed from `assets/agent/`.
- `/health` and `pairing.json` advertise `website`, `info`, and `toolbox`;
  the old `readme`, `client`, `build`, and `microPowers` fields are gone.
- The toolbox is static content from the signed APK, with no dynamic data and
  no secret material.

## Agent discovery security

- The discovery GET routes (`/`, `/toolbox.zip`, `/health`) are available only
  on the loopback listener, which already rejects non-loopback `Host` headers;
  they are `GET`-only and mutate no state.
- They are unauthenticated by design and expose only static public content
  that is already in the source tree and the signed APK. The handlers do not
  read or reference `PairStore`, `KeyStoreManager`, `PairingManager`,
  `LanStore`, or `BtPeerStore`, and cannot return a key, token, credential,
  log, or file content.
- Pairing still requires the 120-second, single-use clipboard link. A local
  app that fetches the client gains nothing it could not get from the public
  source and cannot pair without the user copying the link.
- Responses set `Cache-Control: no-store` and `X-Content-Type-Options:
  nosniff`, matching the rest of the server.
- Shared-storage publication is best-effort. It requires the app's All-files
  grant, fails closed if absent, and writes only `index.html`, `info.md`,
  `info.json`, `toolbox.zip`, and `pairing.json`.

## Bluetooth file-transfer verification

- Frames: 4-byte big-endian length, one kind byte, payload; maximum 8 MiB.
  RPC payloads carry a 2-byte client-id length, the client id, then the
  AES-256-GCM envelope.
- `tests/BtFramesTest.java` round-trips 4 MiB and `MAX_FRAME - 1` payloads with
  short reads and rejects oversized payloads, oversized length headers,
  unknown kinds, and truncated frames.
- `tests/btproxy.mjs` simulates the host `bt-rpc` proxy: 2,097,485 bytes with
  the default 1 MiB chunk and 5,243,657 bytes with the 4 MiB maximum chunk;
  both SHA-256 comparisons match. The largest inner request measured
  5,592,594 bytes, below the 8 MiB frame cap.
- The prior on-device verification was a 394-byte push. On 2026-11-18 a fresh
  2.4.0+34 install on SM-G781V was paired to SM-S166V and random 2 MiB and
  5 MiB files were pushed and pulled over RFCOMM with the default 1 MiB chunks
  and again with 2 MiB chunks; `hash` on the peer and local SHA-256 matched.
- The client's 30 s default per-call timeout is the tighter per-chunk budget.
  A 4 MiB chunk (about 5.59 MiB inner request) exceeded it on this link; 2 MiB
  chunks pass, so the 1 MiB default is the safe choice on ordinary RFCOMM.

## LAN security design

- **Pairing token:** 32 random bytes, 120 s TTL, single-use, offer only in
  memory; the QR carries the token and is shown under `FLAG_SECURE`; it is
  never copied to the clipboard or logged.
- **TLS:** EC P-256 self-signed certificate in AndroidKeyStore alias
  `latchkey_lan_tls_v1`; only TLS 1.2/1.3 enabled; client pins the SHA-256 of
  the certificate SPKI from the QR and disables hostname checks.
- **Key agreement:** ECDH P-256 with a software identity wrapped by
  Keystore AES-GCM (alias `latchkey_lan_ecdh_v1`, AAD
  `LATCHKEY/LAN/ECDH/1`), then HKDF-SHA256 salted with the token and bound to
  both device ids. Curve-point and on-curve validation are enforced.
- **Peer keys:** one 32-byte key per direction, wrapped by
  `latchkey_lan_peer_kek_v1` with AAD `LATCHKEY/LAN/KEY/1|<cid>`. The guest
  sends a stable device id; the host assigns a 32-hex client id (`cid`).
- **RPC:** AES-256-GCM with AAD `LATCHKEY/LAN/1|client:<cid>`; the
  `X-Latchkey-Peer` header selects the inbound record. LAN requests cannot
  call `lan-*` operations.
- **Limits:** 8 inbound + 8 outbound peers, 12 concurrent sockets, 4 workers,
  64 KiB claim body, 8 MiB RPC body, 15 s TLS/read deadlines, 30 s request
  deadline.
- **Network filter:** the accept loop rejects source addresses that are not
  RFC1918 private IPv4. `/health` is not exposed on LAN; unknown paths return
  404.
- **Revocation:** deleting a record makes subsequent requests fail with 401;
  disabling LAN or revoking peers invalidates pending QR offers.

## Bugs fixed before the 2.0.0 distribution

- `acceptClaim` generated a 64-hex `cid` from a 32-byte random key; it now
  generates 16 random bytes and emits 32 hex characters, matching validation.
- Inbound LAN records stored the local host id instead of the guest's
  device id; the guest now sends `id`, the host validates it, and stores it as
  the peer id (the assigned `cid` remains the authentication key id).
- `RpcHandler.process` unconditionally set `ok=true`, masking an inner
  `ok=false` returned by the LAN proxy; it now preserves an existing `ok`.
- Pending QR offers were not invalidated on LAN stop or peer revoke; both now
  clear them.
- The inbound peer-cap check rejected a re-pair from an existing client at
  the cap; it now relies on `issueInbound`'s replace-aware limit.
- `LanServer.start` leaked a bound socket when thread startup failed; it now
  closes the server socket on failure.
- The camera preview callback could throw after the camera was released; it now
  fails closed and clears the decode flag.
- `performRpc` adds `X-Latchkey-Peer` before serializing the inner request and
  also sends it as an HTTP header; the server uses the header.

## Verification (2.4.2+36)

- `tests/selftest.mjs`: passes, including checks that
  `LatchkeyApplication` installs crash capture, `CrashLog` uses app-private
  storage, and crash summaries are written through `EventLog`.
- `tests/btproxy.mjs`: passes; 20 bt-rpc calls, max inner request 5,592,594
  bytes, max outer 5,592,730 bytes.
- `aapt2 dump badging`: `versionCode=36`, `versionName=2.4.2`; minSdk 26,
  targetSdk 35. APK contains `assets/agent/AGENT.md` (7,311 bytes) and the
  41,234-byte toolbox (SHA-256
  `b050d5597eaefa18fafe72e0d47d98752f405199bea2fe8bd1e1209e7370f126`).
- `apksigner verify`: same debug certificate as builds 1-35, SHA-256
  `5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd`;
  `zipalign -c 4` passes. No telemetry; no listener beyond
  loopback/LAN/Bluetooth.
- On-device install of 36 and a deliberate crash-path smoke test are pending.

## Verification (2.4.1+35)

- `tests/selftest.mjs`: passes; the discovery/toolbox sync checks plus a new
  guard that the Bluetooth client budget is 100-120 s and below the loopback
  connection deadline.
- `tests/btproxy.mjs`: passes; 20 bt-rpc calls, max inner request 5,592,594
  bytes, max outer 5,592,730 bytes; default 1 MiB and 4 MiB chunk paths plus
  the CLI `put`/`get` path pass.
- `aapt2 dump badging`: `versionCode=35`, `versionName=2.4.1`; minSdk 26,
  targetSdk 35. APK contains the 41,129-byte toolbox (SHA-256
  `106ee7ec6dd93ed82cd586ec8703829377e2c4019850e20d5b6e4d5bdd320e58`).
- `apksigner verify`: same debug certificate as builds 1-34, SHA-256
  `5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd`;
  `zipalign -c 4` passes. No telemetry; no listener beyond
  loopback/LAN/Bluetooth.
- On-device install of 35 is pending. Device-B's 34 peer server already waits
  130 s, so only Device-A needs 35 for the 4 MiB chunk retest.

## Verification (2.4.0+34)

- `tests/selftest.mjs`: passes, including `discovery site + toolbox sync ok`
  (exactly five routes; JSON manifest version; toolbox size/SHA-256; every
  toolbox entry matches `SHA256SUMS` and its canonical AGENT/BUILD/client/
  micro-powers source; old routes absent from `RpcServer`).
- `tests/btproxy.mjs`: passes; 20 bt-rpc calls, max inner request 5,592,594
  bytes, max outer 5,592,730 bytes; default 1 MiB and 4 MiB chunk paths plus
  the CLI `put`/`get` path pass.
- `aapt2 dump badging`: `versionCode=34`, `versionName=2.4.0`; minSdk 26,
  targetSdk 35.
- APK contains `assets/agent/AGENT.md` (7,039 bytes) and
  `assets/site/index.html`, `info.md`, `info.json`, and `toolbox.zip`
  (41,073 bytes, SHA-256
  `5f30d30fba9ad25bbd163abcc38d4a67b0dea47eea3d3a1c34f14cfacd2b7028`).
- `apksigner verify`: same debug certificate as builds 1-33, SHA-256
  `5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd`;
  `zipalign -c 4` passes.
- No telemetry; no listener beyond loopback/LAN/Bluetooth; the site and
  toolbox contain no key, token, credential, log, or user file.
- On hardware (SM-S166V): installed 2.4.0+34, paired a client, and verified
  `ping`. `/health` reports `2.4.0`/34; `/`, `/?format=md`, `/?format=json`,
  and `/toolbox.zip` return HTTP 200 with the expected sizes; the four old
  document routes return 404.
- The served and shared-storage toolbox both hash to
  `5f30d30fba9ad25bbd163abcc38d4a67b0dea47eea3d3a1c34f14cfacd2b7028`;
  the archive's `SHA256SUMS` verifies. Published `index.html`, `info.md`, and
  `info.json` hashes match the served copies; `pairing.json` is 263 B and
  contains no token or key.
- Bluetooth: fresh 2.4.0+34 on SM-G781V (Android 13, all-files access) paired
  to the SM-S166V peer `bt-b4ce40781637`; 2 MiB and 5 MiB random-file
  push/pull round-trips passed with default 1 MiB and 2 MiB chunks. A 4 MiB
  chunk exceeded the client's 30 s per-call budget and timed out; no partial
  remote file was left behind.

## Verification (2.3.0+33)

- `tests/selftest.mjs`: passes, including `agent asset sync ok` (packaged
  `client/latchkey.mjs`, `BUILD.md`, and `MICRO_POWERS.md` match their
  repository sources) and `BtFramesTest` (4 MiB and `MAX_FRAME - 1` round
  trips with short reads; oversized payload, oversized length header, unknown
  kind, and truncated frame rejection).
- `tests/btproxy.mjs`: passes; 20 bt-rpc calls, max inner request 5,592,594
  bytes, max outer 5,592,730 bytes; default 1 MiB and 4 MiB chunk paths plus
  the CLI `put`/`get` path pass.
- `aapt2 dump badging`: `versionCode=33`, `versionName=2.3.0`; minSdk 26,
  targetSdk 35.
- APK contains `assets/agent/BUILD.md` (24,152 bytes) and
  `assets/agent/MICRO_POWERS.md` (6,673 bytes), each byte-identical to its
  `docs/` source; DEX contains `/build.md` and `/micro-powers.md`.
- `apksigner verify`: same debug certificate as builds 1-32, SHA-256
  `5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd`;
  `zipalign -c 4` passes.
- Analytics-free: the endpoints are static assets; no telemetry, no network
  listener beyond loopback/LAN/Bluetooth, no credential exposure.
- Not verified on hardware: install 2.3.0+33 and fetch `/build.md` and
  `/micro-powers.md`; a Bluetooth push/pull larger than 1 MiB remains pending.

## Verification (2.2.1+32)

- `tests/selftest.mjs`: passes, including `BtFramesTest` (4 MiB and
  `MAX_FRAME - 1` round trips with short reads; oversized payload, oversized
  length header, unknown kind, and truncated frame rejection).
- `tests/btproxy.mjs`: passes; chunked Bluetooth proxy write/read of
  2,097,485 bytes (1 MiB chunks), 5,243,657 bytes (4 MiB chunks), and the CLI
  `put`/`get` path on a 2 MiB+ file, with matching SHA-256; largest inner
  request 5,592,594 bytes, under 8 MiB; forwarded proxy operations rejected.
- `aapt2 dump badging`: `versionCode=32`, `versionName=2.2.1`; minSdk 26,
  targetSdk 35.
- APK contains `assets/agent/AGENT.md` and `assets/agent/latchkey.mjs`; the
  client asset is byte-identical to `client/latchkey.mjs` (MD5
  `95598fd387475b7f7f070aa30aa84078`). The bundled guide documents the
  generated `pairing.json`; publication is best-effort and adds no credential.
- `apksigner verify`: same debug certificate as builds 1-30, SHA-256
  `5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd`.
- On 2026-11-16 the running app was paired and the two discovery GETs,
  shared-storage publication (`pairing.json` included), and peer listing were
  verified on hardware. A Bluetooth push/pull larger than 1 MiB remains
  pending because Bluetooth was off.

## Verification (2.0.0+21)

- `tests/selftest.mjs`: passes (pair-link parsing, Node/Java crypto interop,
  RPC round-trip, persistent identity, pairing/credentials/AAD, CLI
  get/put/health).
- The client `--peer` path was exercised against a temporary mock coordinator:
  encrypted `lan-rpc` wrapping, `peers`, success (`ping`), and inner
  `ok:false` propagation all behaved as expected.
- `aapt dump badging`: `versionCode=21`, `versionName=2.0.0`; minSdk 26,
  targetSdk 35; permissions `INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA`,
  `MANAGE_EXTERNAL_STORAGE`; `.ScanActivity` is `exported=false`.
- DEX contains `com/google/zxing/*`, `Lan*`, and `ScanActivity` classes.
- `apksigner verify`: same debug certificate as builds 1-20,
  SHA-256 `5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd`.
- Not verified on hardware: two-phone QR scan/pair, LAN proxy RPC, revocation,
  hotspot behavior, and the AndroidKeyStore TLS handshake. AndroidKeyStore
  requires a normal install; a JVM unit test cannot exercise it.

## Residual risks

- **Full access:** LAN and paired Bluetooth peers can read, write, delete, and
  read/clear logs. This is the approved product decision, not an oversight.
- **Discovery routes:** `/`, `/?format=md`, `/?format=json`,
  `/toolbox.zip`, and `/health` are unauthenticated on loopback. They expose
  only public metadata, documentation, and the client/toolkit; a local app can
  fingerprint the version but cannot obtain a key or pair without the clipboard
  token.
- **Bind:** the listener binds `0.0.0.0`; the private-source filter runs after
  accept but before TLS. Cellular/VPN peers are rejected by the filter.
- **Rate limiting:** there is no per-IP limiter beyond the 12-slot cap and
  timeouts; a private-network attacker can consume connection slots.
- **Client authentication:** the LAN client does not present a TLS client
  certificate; possession of the per-peer key is the authentication boundary.
- **User-mediated pairing:** a user can scan an attacker's QR and pair with the
  attacker's host; the certificate pin only binds the QR to that host.
- **Network topology:** Wi-Fi client isolation, VPN-only routing, and
  cellular-only connectivity prevent LAN pairing. Use a shared Wi-Fi network or
  a hotspot.
- **Clock:** TLS certificate validity and request timestamps depend on
  reasonably accurate device clocks.
- **Debug signing:** the APK is debug-signed for this manual-install setup.

## Compatibility

Build 32 is signed with the same debug key as builds 1-31 and installs over an
existing installation without uninstall. Do not install the external GitHub
`1.3.0-C+20` APK: different signer, and an uninstall would destroy the existing
pairing records.
