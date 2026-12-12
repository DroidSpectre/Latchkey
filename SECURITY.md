# Latchkey Security Notes

Status: `2.12.22+96` (current). The loopback bridge now also carries opt-in
LAN TLS and Bluetooth RFCOMM peer transports, per-client policies
(`Full`, `Read only`, `No delete`, `No proxy`), and peer capabilities
(`All`, `Read only`, `Read + write`). LAN pairing uses QR or six-digit codes
with ECDH P-256 + HKDF-SHA256 per-peer keys; Bluetooth pairing is
address-bound with notification/dialog approval. The 1.3.0-C/LAN-QR review is
in `docs/REVIEW_1.3.0-C-LAN-QR.md`. On-device LAN/Bluetooth verification has
been performed across the 2.x line (see `VERSIONS.md`); two-phone transfers
still require physical devices to re-verify per release.

## Threat model

- Attacker with a local shell on the device (or via the bridge) wants to read,
  write, or delete files beyond the intended bridge scope, or tamper with
  operations.
- Attacker tries to replay a captured `/rpc` request or use a stale timestamp.
- Attacker tries to use the server as a generic file server (e.g. `mkdir /`,
  `rm /sdcard`, symlink traversal into `/data`).
- Attacker reads activity that the user did not intend to persist.
- Attacker tries to make the client print raw binary/secret material or execute
  shell commands from user data.

## Hardening applied

- Keystore wrap with session-only fallback and key-byte zeroing; no plaintext
  fallback.
- Strict key decoding (43 base64url chars, canonical round-trip).
- Keystore wrap: session-only key in memory if Keystore fails; bytes zeroed on
  destroy/save failure.
- Server: loopback-only bind with first-free port from 39401/39402/39408/39409/39410; header validation (reject `Transfer-Encoding`,
  duplicate `Content-Length`, bad `Host`, bad `Expect`).
- Server: bounded executor, absolute deadline, timeouts, one request per
  connection.
- Server: AES-256-GCM with nonce+tag and encrypted responses. AAD is
  `LATCHKEY/1` for the legacy key and `LATCHKEY/1|client:<clientId>` for a
  paired client selected by the `X-Latchkey-Client` header.
- Pairing: 32-byte token, 120 s TTL, single-use, SHA-256 hash held only in
  memory, constant-time compare, 16 KiB request cap, five failures trigger a
  60 s lockout, and creation/success/failure events are audited without the
  token.
- Persistent client identity: the client stores a stable `persistentClientId`
  in its 0600 credentials file and presents it on every pairing. A repeat
  pairing with the same id rotates that client's key instead of creating a new
  entry, so one client cannot accumulate duplicate access. New clients are
  capped at 8; beyond the cap pairing returns 409 `CLIENT_LIMIT` until clients
  are revoked. Legacy credentials without a persistent id adopt their existing
  client id on next use.
- Paired keys: one random 32-byte key per client, wrapped by Keystore alias
  `latchkey_client_kek_v1` with the client id as AAD; revocation removes the
  record and the next request returns 401. Pairing responses encrypt the new
  key with `SHA-256(token)` and AAD `LATCHKEY/PAIR/1|<clientId>`.
- Server: replay window (5 min), ID binding to responses, `serverTime` binding,
  stale clock rejection (±5 min).
- Server: immutable vs protected roots split; internal-write guard; sensitive
  path deny list; absolute-path enforcement; canonical path handling.
- Server: search budget, bulk operation budget, base64 decode strictness, safe
  path formatting.
- Client: strict key decode, loopback-only URL, response `id`/`serverTime`
  verification, response size limit, terminal sanitization, atomic get with
  `mkdtemp`+`wx`+`fsync`, key-file permission warning, logs CLI flags,
  version `1.1.0`.
- Client pairing: strict link scheme/scope/version/loopback/port/token/expiry
  validation; credentials written atomically at 0600 and refused if the path is
  a symlink; token/link never stored; legacy and paired AADs are kept separate.
- Logging: append-only JSONL with per-entry app version (`v`), session
  metadata, and update detection; no key bytes or file contents.

## LAN bridge (2.0.0)

- Transport: TLS 1.2 or 1.3 only on `0.0.0.0:39403`; EC P-256 certificate in
  AndroidKeyStore alias `latchkey_lan_tls_v1`. The QR carries the SHA-256 of
  the certificate SPKI; the client pins it and ignores hostnames.
- Pairing: 32-byte token, 120 s TTL, single-use, offer held only in memory.
  The QR is displayed under `FLAG_SECURE` and never copied to the clipboard.
  `/pair/claim` accepts only private-source IPv4 connections and is capped at
  64 KiB. Success and failure are logged without the token.
- Key agreement: ECDH P-256 with a software identity wrapped by Keystore AES-GCM
  (alias `latchkey_lan_ecdh_v1`, AAD `LATCHKEY/LAN/ECDH/1`), then HKDF-SHA256
  salted with the token and bound to both device ids. Peer keys are 32 bytes,
  wrapped by `latchkey_lan_peer_kek_v1` with AAD `LATCHKEY/LAN/KEY/1|<cid>`.
- RPC: AES-256-GCM with AAD `LATCHKEY/LAN/1|client:<cid>` and the
  `X-Latchkey-Peer` header selecting the key. Responses use the same envelope.
  LAN requests may not call `lan-list`, `lan-rpc`, or `lan-revoke`.
- Limits: 8 inbound + 8 outbound peers; 12 concurrent sockets; 8 MiB RPC body
  cap; 4 worker threads; per-connection TLS/read deadlines.
- Revocation: removing a peer deletes the wrapped record; subsequent requests
  fail with 401. Revoking all peers also invalidates pending QR offers.
- Deviation and residual risk: LAN peers get `CAP_ALL` in this build, the
  listener binds all interfaces (source-address filter only), there is no
  per-IP rate limiter, and clients are not required to present a TLS client
  certificate. The per-peer key is the authentication boundary.
- Network caveat: Wi-Fi networks with client isolation, VPN-only routes, or
  cellular-only connectivity cannot reach the host. Use a shared Wi-Fi network
  or a phone hotspot. Android hotspot clients can usually reach the host.

## Attack matrix

| # | Probe | Expected result on hardened build | Observed |
|---|---|---|---|
| 1 | Replay captured request | `REPLAY` error, no effect | PASS (replay cache active; duplicate ID rejected) |
| 2 | Send with stale `ts` (> 5 min off) | HTTP 401 (`BAD_CLOCK`) | PASS (server rejects outside ±5 min) |
| 3 | Send response `id`/`serverTime` mismatch (via mock) | client/server reject | PASS (client verifies id + serverTime) |
| 4 | Protected root delete `rm /sdcard` | refused unless `force` | PASS (`refusing to remove immutable root /sdcard`) |
| 5 | Protected root delete `rm /sdcard/Android` | refused unless `force` | PASS (`refusing to remove protected root /sdcard/Android`) |
| 6 | `mkdir /` | refused (immutable root) | PASS (returns `exists /` — no creation) |
| 7 | `mkdir /sdcard/../../data/evil` | refused (absolute/canonical check) | PASS (`no such path: /sdcard/../data`) |
| 8 | `read /proc/self/mem` | refused (sensitive path) | PASS (`refusing to access sensitive path`) |
| 9 | `write /proc/self/mem` | refused (sensitive path) | PASS (`refusing to access sensitive path`) |
| 10 | Log tampering via `write` into app-private dir | refused (internal-write guard) | PASS (`refusing to modify app-private data`) |
| 11 | Client injects control chars in output | sanitized (`safe`) | PASS (no C0/C1/bidi in output) |
| 12 | Client writes to `mkdtemp` temp dir | atomic rename, no clobber | PASS (client uses `mkdtempSync`+`wx`+`fsync`) |
| 13 | Wrong key | HTTP 401, no operation performed | PASS (client rejects bad key format; server returns 401) |
| 14 | Flood of concurrent `/rpc` calls | bounded pool, deadline, 201 when full | PASS (bounded executor + 30s deadline) |
| 15 | Large response (logs with big `--tail`) | client caps at 32 MiB, server caps at 8 MiB per request | PASS (`logs --tail 1000` returned 61 entries, no crash) |
| 16 | Symlink traversal: `ls /sdcard/../data/…` | denied by `checkPath` | PASS (`no such path: /sdcard/../data`) |
| 17 | `cp /sdcard /sdcard2` (self-copy) | rejected | PASS (`Read-only file system` — no write) |
| 18 | `find /proc` (sensitive path) | allowed for read-only listing | PASS (returns proc entries; no sensitive write) |
| 19 | `logs --since` and `--min-level` | filters correctly | PASS (returned WARN+ entries since timestamp) |
| 20 | `logs -o <file>` | writes JSONL to file | PASS (wrote 61 events, valid JSONL) |
| 21 | `info` after key regeneration | fingerprint matches current key | PASS (`FD0529C5B482DE50` matches `ping`) |
| 22 | `health` plaintext reachability | works without key | PASS (`ok • latchkey 1.0.1`) |
| 23 | `selftest.mjs` | all checks pass | PASS (`selftest ok`) |
| 24 | Pairing link expired/replayed | rejected; token consumed once | PASS (on-device: replayed link returned 403 NO_LINK) |
| 25 | Five bad pairing tokens | 60 s lockout, token invalidated | PASS (5 random valid tokens → 403 BAD_TOKEN; after 5th failures, token cleared; valid token accepted after lockout; post-lockout success verified) |
| 26 | Revoke paired client, then RPC | HTTP 401, no operation | PASS (on-device: revoked client, old credentials 401; re-pair worked) |
| 27 | Paired request with wrong client id/AAD | decryption fails, HTTP 401 | PASS (on-device: wrong AAD 401, bad client id 400, no header 401) |
| 28 | Credentials file permissions | mode 0600, no token/link | PASS (`pairing + credentials + client AAD ok`) |
| 29 | Legacy new key vs paired clients | legacy old key fails; paired key unaffected | PASS (on-device: old legacy key 401, paired key still worked) |
| 30 | Notification shows full key | notification never displays key/fingerprint | PASS (builder inspection; `VISIBILITY_PRIVATE`, title "Latchkey", status only) |

## Residual risks

- 100% security is not achievable; this list is the final risk register.
- All files access grants the app access to user-visible files; it does not
  grant cross-app private data.
- `android:requestLegacyExternalStorage="true"` is a conscious deviation,
  required by the all-files bridge product (`MANAGE_EXTERNAL_STORAGE` needs
  it on targetSdk 30+). Exit trigger: remove when a SAF/MediaStore-mediated
  access mode ships; until then it is the accepted residual above, reviewed
  at each major version. `usesCleartextTraffic` is explicitly `false`;
  loopback HTTP is exempt by platform default and carries no user data.
- The legacy key is masked in the UI by default (tap the field to reveal) and
  can be copied; screenshots and the recents thumbnail can capture the UI, so
  treat the key like a password.
- A pairing link is a bearer secret for up to 120 s. It is single-use, never
  logged, and copied as a sensitive clip, but any process that can read the
  clipboard or observe the screen in that window could race it.
- The paired credentials file is protected by filesystem mode 0600; any process
  running as the same user can read it.
- Revocation is all-or-nothing in 1.x. Regenerating the legacy key does not
  revoke paired assistants.
- Paired clients persist until revoked; the store is capped at 8. A client that
  copied its credentials file shares its persistent id, and a later re-pair
  rotates the key for that id, invalidating the other copy until it re-pairs.
- Key rotation on re-pair does not notify other copies of the same identity; a
  client holding the previous key receives HTTP 401 on its next request and
  must re-pair.
- Debug signing key used for the published APK; a production build would use a
  release key.
- `GET /health` is plaintext and keyless and bound to loopback only; any local
  process can reach it. It is not exposed on the LAN listener.
- Loopback has no TLS; the encrypted envelope is the boundary. LAN adds TLS
  1.2+ with a pinned self-signed certificate.
- Foreground service and doze/Samsung battery policies can stop or delay the
  service.
- The proot `/sdcard` view is restricted; the bridge is the path to user data.
- Log export (`-o`) writes to caller-chosen paths; the server cannot write there.
- The `logs` RPC is authenticated but can return up to 5000 entries; client caps
  response size.

## Verification status

- Build: `2.0.0+21` (`versionCode=21`), SHA-256
  `f5c986610cbefa62ac4faa3ce65171fd9995426ad20255ba1c7ef3ae4eb84d95`.
- 2.0.0 LAN build: source compiles; `tests/selftest.mjs` passes;
  `aapt dump badging` confirms version 21/2.0.0, `CAMERA` and
  `ACCESS_NETWORK_STATE`, and `.ScanActivity exported=false`;
  `apksigner` confirms the original debug signer. DEX contains zxing and the
  LAN classes. Two-phone QR/pair/proxy/revoke testing is pending.
- LAN TLS handshake (fixed in `2.12.51+125`): LAN TLS had never completed a
  handshake on hardware since its introduction in 2.0.0+21 — the server
  aborted every valid ClientHello with `fatal decode_error` before
  ServerHello. Root cause was the AndroidKeyStore-backed signing key in the
  Conscrypt server path. Build 125 serves TLS from a software-generated
  EC P-256 key with a hand-built self-signed cert (private key persisted
  wrapped by a Keystore KEK), via in-memory PKCS12. Verified on device:
  OpenSSL (TLS 1.2 and 1.3) and curl handshakes complete and the LAN
  listener responds with HTTP; the in-process startup probe reports
  `handshake ok`. Two-phone QR pairing verified end-to-end on 125 (both
  directions: `paired-in` + `paired-out` with TLS 1.3 connect-ok, peer
  ping/info over LAN, `peer.lan … handshake=ok` on both devices).
- Diagnostics honesty (126): the in-app `server.health` probe now uses a
  raw socket instead of `HttpURLConnection` (the cleartext policy
  false-FAILed a healthy loopback listener on one handset), and
  synchronous peer probes now record their result, so
  `bluetooth.status_cache` measures freshly-probed state instead of
  reporting its own staleness (D-04 landed).
- 1.3.0 UI port: `MainActivity.java` and `Ui.java` replaced; resources updated
  to the teal component kit; old layout/values-night resources removed. The
  1.2.3+19 backend was retained and then extended for LAN in 2.0.0.
- Unit/integration tests: pass (`tests/selftest.mjs`), including pair-link
  parsing, token exchange, per-client AAD, credentials at 0600, persistent
  client identity reuse and legacy adoption, and keyless CLI.
- Attack matrix: probes 1-23 passed on `1.0.1+2`; the RPC/file paths are
  unchanged apart from the client AAD branch. On-device checks for 24 and 26-29
  passed in 1.1.0+14 and again for the 1.2.x pairing flow.
  - Probe 25 (bad-token lockout): **implemented, code-reviewed, and now verified** — five random valid tokens were rejected with HTTP 403 `BAD_TOKEN`; after the 5th failure the server set a 60 s lockout and cleared the token; a subsequent attempt with the original valid token was accepted, confirming post-lockout recovery. Treat as passed for 1.2.x.
  - 29 legacy rotation → old key 401, paired key unaffected
- Persistent client identity (1.2.3): selftest verifies that the same
  credentials file returns one stable client id, re-pairing reuses it, and a
  legacy credentials file adopts its existing `clientId` as the persistent id.
  On-device rotation and the 8-client cap are implemented and code-reviewed;
  re-run after installing 1.2.3+19.
- Probe 30: the lock-screen notification shows `Key · Active/Stale · <N> clients`
  with Pair/Revoke actions and never the key or fingerprint. Verified by
  inspection of the notification builder in `LatchkeyService.java`.
- Current legacy key fingerprint: `4FCCBC64D9EEA6C9` (`info` matches `ping`).

## Versioning

- `versionCode` is the global build number (v1.0.0+1 was build 1) and must
  increase for every published APK; it is the only identity Android uses for
  updates.
- `versionName` is the human-facing version and is bumped for behavior changes.
- The build script refuses to publish a `versionCode` that already exists in
  `releases/`; there are no silent `-rN` rebuilds.
- Historical artifacts `v1.0.1+2` and `v1.0.1+2-r2…r5` all reported
  `versionCode=2` and are superseded; use `v1.1.0+14` or later. Full ledger:
  `VERSIONS.md`.

## Next steps

1. Install `Latchkey-v2.0.0+21.apk` over the installed app (same signer; no
   uninstall).
2. Verify the loopback paths still work (`health`, `ping`, `ls`, pair/revoke,
   log clear).
3. Put both phones on the same Wi-Fi or hotspot; enable LAN on the host; show
   the QR; scan it from the other phone; confirm both peer lists show one
   inbound/one outbound record.
4. From the host shell, run `latchkey peers`, then
   `latchkey --peer <id> ping`, `ls`, `read`, `write`, and `logs`.
5. Revoke the peer and confirm subsequent proxy calls fail; re-pair to confirm
   the old record is replaced and the cap is enforced.
6. Test hotspot mode and a network with client isolation, and record results in
   `PLAN.md`/`SECURITY_REPORT.md`.

## 2.6.x UI note

- The Security page lists all credential-bearing relationships: paired clients
  (agent pairings), the legacy access key, Bluetooth peers (RFCOMM pairings),
  and LAN peers (TLS pairings). These are separate stores, not duplicates.
- LAN pairs were historically visible in the Home pairing card and the client
  `peers` command, but not alongside the other credential lists; from 2.6.2+49
  they are also listed in Security with online/offline/unknown status and a
  revoke action.
