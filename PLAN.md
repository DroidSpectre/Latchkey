# Latchkey Plan

## Objective

Give the assistant a reliable, keyed view of the Android device's shared
storage from inside the proot shell, without Shizuku, adb, or root.

The immediate problem: the proot shell's `/sdcard` view is restricted and does
not consistently reflect user-created or user-managed files. A normal Android
app with All files access sees the device the way the user does.

## Constraints

- Device: Samsung `SM-S166V`, Android 16, SDK 36, arm64.
- No Shizuku (connection times out) and no adb.
- The user installs APKs manually from `/sdcard/Download/...`.
- The assistant's shell runs inside a proot environment; the app and the shell
  share the device's loopback interface.
- Avoid disruptive intents. Do not open Settings unless the user taps the
  in-app Grant or Battery button.
- Build without Gradle, using the Android SDK jars and copied `aapt2`/D8.

## Architecture

```
Node client (proot)
  ├─ POST /pair (token exchange, 120 s single-use)
  ├─ POST /rpc  (encrypted; legacy key or per-client key)
  └─ lan-list / lan-rpc / lan-revoke (loopback proxy)
       └─ Latchkey app (foreground service)
            ├─ RpcServer: raw HTTP, loopback only
            ├─ LanServer: TLS 1.2+ on 0.0.0.0:39403 (opt-in)
            ├─ PairingManager + PairStore: tokens, client keys, revocation
            ├─ LanPairingManager + LanStore: QR offers, per-peer keys/caps
            ├─ RpcHandler: AES-GCM, timestamp, replay cache, scope
            └─ FileApi: java.nio.file + Android Environment
```

- Envelope: `nonce(12) || ciphertext || tag(16)`, AES-256-GCM. Legacy AAD is
  `LATCHKEY/1`; paired clients use `LATCHKEY/1|client:<clientId>` and send
  `X-Latchkey-Client` to select their key.
- Legacy key: 32 random bytes, base64url without padding, generated on first
  launch, wrapped by Android Keystore.
- Paired clients: one random 32-byte key per assistant, wrapped by a separate
  Android Keystore key (`latchkey_client_kek_v1`) with the client id as AAD.
  Pairing uses a 120 s, single-use, clipboard-delivered token.
- Transport: plain HTTP on loopback; TLS 1.2+ on the optional LAN listener.
  Confidentiality and integrity are in the AES-GCM envelope; TLS adds channel
  confidentiality and pinning on LAN.
- Authentication: successful decryption plus a valid `ts` and unused `id`.
  The `X-Latchkey-Client` header selects a paired key; no header uses the
  legacy key.
- UI: four pages (Home, Connect, Audit, Settings) with color-coded status,
  permission, assistant pairing, legacy key, counters, and log controls;
  bottom tabs by default, optional navigation drawer (1.3.0+20).

## Version Roadmap

- **v1.0.x** — legacy loopback-only encrypted bridge (1.0.5+11).
- **v1.1.0** — same-device loopback pairing, revocable per-client keys, and the
  modernized color-coded UI (1.1.0+14).
- **v1.2.x** — log controls, notification pair/revoke actions, persistent
  client identity with key rotation on re-pair, and an 8-client cap
  (1.2.3+19).
- **v1.3.0** — LocalKey variant-C UI refresh (four pages, tabs/drawer, teal
  component kit) on the 1.2.3+19 backend; no protocol or permission changes
  (1.3.0+20).
- **v2.0.0** — LAN listener, QR pairing, per-peer keys/capabilities, and
  coordinator proxy (implemented in 2.0.0+21; LAN peers have full access by
  user decision). Builds after 1.3.0 and the review in
  `docs/REVIEW_1.3.0-C-LAN-QR.md`.
- **v3.0.0** — ADB transport for local wireless debugging and hotspot devices,
  with a separate trust model and security review. Builds after v2.

## Milestones

1. **Scaffold** — manifest, theme, icons, layout, versioning, Gradle-free build.
2. **Crypto** — AES-256-GCM Java implementation, key encoding, fingerprint.
3. **Server** — loopback HTTP, 8 MiB cap, health endpoint, connection pool.
4. **File API** — list/stat/read/write/mkdir/delete/move/copy/search with
   protected-root and self-copy guards.
5. **Key persistence** — Android Keystore wrap; session-only fallback, zeroing.
6. **UI/service** — permission flow, start/stop/restart, notification, battery
   exemption, request log.
7. **Client** — dependency-free Node CLI with chunked read/write and atomic get.
8. **Verification** — Node crypto, Node↔Java interop, mock RPC, CLI tests.
9. **Device verification** — install, grant all files, start, ping, ls, read,
   write, find, delete, copy, stop/start, key rotation.
10. **Docs** — README, protocol, install notes, troubleshooting.
11. **Loopback pairing (implemented, v1.1.0)** — **Pair assistant** copies a
    120 s single-use `latchkey://pair?...` link; the client exchanges it over
    loopback for a revocable per-client key. Keys are Keystore-wrapped and
    bound to the client id; tokens are hashed in memory, reject after five bad
    attempts, and are never logged. Client credentials live at
    `~/.config/latchkey/credentials.json` (0600) and load automatically.
     **v1.2.3** adds a persistent `persistentClientId` so the same client
     re-pairs into a key rotation instead of a duplicate entry, and caps the
     store at 8 clients (HTTP 409 `CLIENT_LIMIT` beyond the cap).
     **v1.3.0** ports the LocalKey variant-C shell; the backend is unchanged.
12. **LAN pairing (implemented, v2.0.0)** — TLS 1.2+ listener on port 39403,
    QR pairing with a one-time token and pinned SPKI, ECDH/HKDF per-peer keys,
    revocation, and the `--peer` coordinator proxy; see
    `docs/LAN_PAIRING_PLAN.md`. Deviations from the draft: LAN peers get
    `CAP_ALL` by user decision; the server binds all interfaces and filters
    non-private source addresses; the scanner uses the legacy Camera API; there
    is no mDNS. The external `1.3.0-C` tree and the proposed package were
    reviewed in `docs/REVIEW_1.3.0-C-LAN-QR.md`; its defects were fixed before
    implementing this version rather than shipping the package as-is.
13. **ADB transport (planned, v3.0.0)** — separate high-privilege path for
    same-device wireless debugging and hotspot-connected devices; requires
    Developer options and its own security review. Not part of v2; outline in
    `docs/ADB_TRANSPORT_PLAN.md`.
14. **Full activity logging & hardening (1.0.1+2)** — persistent JSONL `EventLog`,
    `logs` RPC + CLI + UI, strict key/URL/response validation, bounded thread
    pool, absolute deadline, header hardening, immutable/force roots split,
    internal-write guard, sensitive-path deny, terminal sanitization,
    key-zeroing on stop, replay cache increase, tapjacking protection; UI
    screenshots re-enabled with a masked key in 1.0.3.

## Test Plan

| Test | Expected |
|---|---|
| `node tests/selftest.mjs` | all checks pass |
| `health` before start | connection refused, clear message |
| Install and grant all files | UI shows Granted, no crash |
| Start server | notification appears, status shows loopback |
| `ping` | fingerprint matches the app |
| `info` | allFiles=true, storage figures plausible |
| `ls /sdcard` | sees user directories, not a filtered view |
| `ls /sdcard/Download` | sees exported APK and user files |
| `read` a small file | bytes match |
| `get` a large file | chunked, progress, hash matches |
| `put` a file | content and size match |
| `find` by name/glob | finds expected paths, respects max-depth |
| `hash` a file or tree | SHA-256 matches local `sha256sum`; budgets set `truncated`/`timedOut` |
| `GET /`, `/?format=md`, `/?format=json`, `/toolbox.zip` | HTTP 200 without a key; formats and toolbox match `info.json` |
| `GET /health` fields | `agent`, `website`, `info`, and `toolbox` advertised |
| Shared-storage publication | `index.html`, `info.md`, `info.json`, `toolbox.zip`, and `pairing.json` appear after start |
| `pairing.json` | static metadata only; no token, key, credential, or file content |
| Bluetooth multi-chunk transfer | 2.5 MiB and 5 MiB round trips match SHA-256; inner frame < 8 MiB |
| `mkdir` / `rm` | create and remove a test directory |
| `cp` / `mv` | copies/moves; self-copy rejected |
| Wrong key | HTTP 401, no operation performed |
| Replay same request | REPLAY error |
| Stale timestamp | BAD_CLOCK |
| Stop server | connections closed, `health` fails |
| Regenerate key | old key rejected, new key works |
| Reboot | server off until app is opened and started |
| `logs` command | returns last N entries, supports --tail, --since, --min-level, --cat, -o |
| `logs` RPC | works, authenticated |
| Exported log file | valid JSONL, permissions 600 |
| Pair assistant | copies a `latchkey://pair?...` link, valid 120 s |
| `pair --clipboard` | pairs, saves 0600 credentials, verification ping succeeds |
| Keyless command | `ping`/`ls` works from stored paired credentials |
| Revoke | paired client gets HTTP 401 immediately; legacy key still works |
| Pair replay/expiry | reused or expired token rejected; five bad attempts lock 60 s |
| Re-pair same client | same persistent id rotates the key; client count stays 1; old key 401 |
| Ninth distinct client | pairing returns 409 `CLIENT_LIMIT`; existing clients unaffected |
| New legacy key | old legacy key rejected; paired clients unchanged |

## Verification Result (LAN, 2.0.0+21)

- Built with zxing `core-3.5.3.jar` (SHA-256
  `8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82`);
  `tests/selftest.mjs` passes.
- `aapt dump badging`: `versionCode=21`, `versionName=2.0.0`; permissions
  include `CAMERA` and `ACCESS_NETWORK_STATE`; `.ScanActivity` is
  `exported=false`; signer is the same debug certificate.
- Fixed before distribution: the claim response `cid` is 32 hex characters
  (16 random bytes, not 64), inbound records store the guest-supplied client
  id as the peer id, inner `ok:false` is preserved through the proxy, and
  pending offers are invalidated on stop/revoke.
- The client `--peer` path was exercised against a temporary mock coordinator
  (encrypted `lan-rpc` wrapping, `peers`, `ping`, inner error propagation).
- Two-phone LAN pairing, QR scan, proxy RPC, revocation, and hotspot behavior
  have **not** been tested on hardware yet. The app/service must be installed
  normally for AndroidKeyStore to work.

## Known Limitations

- LAN peers have full file access in 2.0.0. The LAN listener has no per-IP
  rate limiter and does not require a client certificate.
- The server is available only while the app's foreground service is running.
- Android doze and Samsung sleeping-app policies can interrupt long idle
  periods; battery exemption helps but is not a guarantee.
- All files access does not grant other apps' private `/data/data` directories.
- Recursive copy dereferences symlinks; recursive delete removes links, not
  their targets.
- A single RPC request body is capped at 8 MiB. The client chunks file writes,
  but custom clients must do the same.
- `list` returns at most 20,000 entries per call; use `offset` to page.
- Search stops at its limit and reports `truncated`; also reports `timedOut` if
  the 15 s budget is exceeded.
- Loopback uses plain HTTP; the AES-GCM envelope is the security boundary and
  any local process can reach `/health`. LAN uses TLS 1.2+ with a pinned
  self-signed certificate in addition to the envelope.
- The legacy key is displayed in the app and can be copied to the clipboard.
  Anyone who sees it can use the bridge.
- A pairing link is a bearer secret for up to 120 seconds and is handled via
  the Android clipboard; it is single-use and never logged. The client stores
  the resulting key in a 0600 file, which any process running as the same user
  can read.
- Loopback paired-client revocation is all-or-nothing through 2.0.0; LAN peers
  can be revoked individually with `peer-revoke` or the app's revoke action.
- Regenerating the legacy key does not revoke paired clients; use **Revoke**.
- If Android Keystore is unavailable, the app uses a session-only key; on
  process restart a new key is generated (the user must recopy it).
- Debug signing key is used for the APK; a production build would use a
  release key.

## Risks

- Android 16 foreground-service policy: `specialUse` is declared with a subtype
  and the matching permission; verify the service starts on the actual device.
- Samsung battery management may stop the service; the Battery button requests
  an exemption.
- The proot `/sdcard` view is restricted; the bridge is the workaround. Verify
  `ls /sdcard` through the bridge, not only through the shell.
- Loopback connectivity between the app and the proot process must be verified
  on-device; both use the same network namespace in principle.
- Manual install means the user must tap through unknown-source and all-files
  prompts. Clear instructions are in the release `INSTALL.txt` and README.
- “100% secure” is unattainable; see `SECURITY.md` for residual risks.

## Verification Result (agent bootstrap, 2.2.1+32)

- `tests/selftest.mjs` passes, including the new `BtFramesTest` (4 MiB and
  `MAX_FRAME - 1` round trips; oversized/unknown frame rejection).
- `tests/btproxy.mjs` passes: 2,097,485 bytes with 1 MiB chunks, 5,243,657
  bytes with 4 MiB chunks, and the CLI `put`/`get` path on a 2 MiB+ file over a
  simulated `bt-rpc` host; SHA-256 matches on all; the largest inner request
  was 5,592,594 bytes, under the 8 MiB frame limit; the client's
  `nextOffset`/`eof` read contract is exercised; recursive proxy operations are
  rejected.
- APK `Latchkey-v2.2.1+32.apk` (465,222 bytes) contains
  `assets/agent/AGENT.md` and a byte-identical `assets/agent/latchkey.mjs`
  (MD5 `95598fd387475b7f7f070aa30aa84078`); `aapt2 dump badging` reports
  `versionCode=32`, `versionName=2.2.1`; signed with the same debug
  certificate.
- Build 30 (`v2.1.5+30`, `hash`) was found in the release directory and
  reconciled into `VERSIONS.md`; its source was diffed against 29 before
  recording.
- On 2026-11-16 the running 2.2.1+32 app was paired and verified on hardware:
  `/health`, `/agent.md`, and `/client/latchkey.mjs` were fetched without a
  key; `/sdcard/Download/Latchkey/{AGENT.md,latchkey.mjs,pairing.json}` match;
  `pairing.json` has version 2.2.1/32 and no token/key. The remaining hardware
  check is a >1 MiB two-phone Bluetooth push/pull with `hash` comparison.

## Verification Result (build guide + micro-powers, 2.3.0+33)

- `docs/BUILD_PIPELINE.md`, `docs/MICRO_POWERS.md`, and
  `docs/AGENT_SKILLS.md` were written; the build, micro-powers skill, and
  8k-harness/Superpowers evaluation are documented.
- `AgentAssets.java` now serves `GET /build.md` and
  `GET /micro-powers.md`; `RpcServer.health()` and `pairing.json` advertise
  `build` and `microPowers`; the server publishes `BUILD.md` and
  `MICRO_POWERS.md` beside `AGENT.md` and `latchkey.mjs`.
- The build script syncs `docs/BUILD_PIPELINE.md` and
  `docs/MICRO_POWERS.md` into `assets/agent/` before `aapt2 -A`;
  `selftest.mjs` now fails if the packaged client, build guide, or skill is
  out of sync with its repository source.
- `node tests/selftest.mjs` passes (`agent asset sync ok` plus all prior
  checks); `node tests/btproxy.mjs` passes with 20 bt-rpc calls, max inner
  5,592,594 bytes.
- APK `Latchkey-v2.3.0+33.apk` (481,747 bytes, SHA-256
  `043ac8649210edc1c2985019971c3661ee48e7dcb3aa6a527666be2ecf29cb9a`)
  contains `BUILD.md` (24,152 bytes) and `MICRO_POWERS.md` (6,673 bytes);
  `aapt2 dump badging` reports `versionCode=33`, `versionName=2.3.0`;
  the DEX contains `/build.md` and `/micro-powers.md`; signature and
  zip alignment verify.
- Still pending on hardware: install 2.3.0+33, fetch the two new discovery
  documents, confirm the shared-storage copies and `pairing.json` fields, then
  run the Bluetooth >1 MiB push/pull.

## Verification Result (discovery site + toolbox, 2.4.0+34)

- Replaced the per-document discovery endpoints with five routes: `GET /`
  (HTML, `?format=md`, `?format=json`), `GET /toolbox.zip`, `GET /health`,
  `POST /pair`, and `POST /rpc`.
- `scripts/build-discovery.mjs` generates `assets/site/index.html`,
  `info.md`, `info.json`, and a deterministic `toolbox.zip` from one manifest.
  The archive contains `AGENT.md`, `BUILD.md`, `README.md`, the client,
  micro-powers core plus five optional modules, `micro-powers.json`, and
  `SHA256SUMS`.
- `AgentAssets.java` serves and publishes the site/toolbox; `RpcServer.java`
  handles the root formats and ZIP, advertises `website`/`info`/`toolbox` in
  `/health`, and no longer exposes `/agent.md`, `/client/latchkey.mjs`,
  `/build.md`, or `/micro-powers.md`.
- Micro-powers v2 is single-agent only: core (~1,978 tokens) plus
  `micro-debug` (~735), `micro-tdd` (~568), `micro-review` (~656),
  `micro-deliver` (~500), and `micro-skill` (~602). No subagents.
- `node tests/selftest.mjs` passes (`discovery site + toolbox sync ok` plus all
  prior checks); `node tests/btproxy.mjs` passes with 20 bt-rpc calls, max
  inner 5,592,594 bytes.
- APK `Latchkey-v2.4.0+34.apk` (502,284 bytes, SHA-256
  `40c821abdff97eb90351b8b427cad36d80e4cdaa818488f4b059eea84d5cf673`)
  contains `assets/agent/AGENT.md` and the four `assets/site/` files;
  `aapt2 dump badging` reports `versionCode=34`, `versionName=2.4.0`;
  signature and zip alignment verify.
- Generated site: `toolbox.zip` 41,073 bytes, SHA-256
  `5f30d30fba9ad25bbd163abcc38d4a67b0dea47eea3d3a1c34f14cfacd2b7028`.
- Installed 2.4.0+34 on the SM-S166V and paired the client; `ping` succeeded.
- On-device routes: `/` 13,191 B HTML, `/?format=md` 3,506 B Markdown,
  `/?format=json` 7,861 B JSON, and `/toolbox.zip` 41,073 B ZIP, all HTTP 200;
  `/agent.md`, `/client/latchkey.mjs`, `/build.md`, and `/micro-powers.md`
  return 404.
- `/health` reports `2.4.0`/34 with `website`, `info`, and `toolbox`; the served
  toolbox hash is `5f30d30f...`; `sha256sum -c` passes inside the archive.
- Shared-storage copies have the same hashes as the served files:
  `index.html` `870c7de6...`, `info.md` `5539c754...`, `info.json`
  `70e5a41f...`, `toolbox.zip` `5f30d30f...`; `pairing.json` is 263 B and
  contains no token or key.
- Real two-phone Bluetooth verification: fresh 2.4.0+34 install on the
  SM-G781V, paired to the SM-S166V; random 2 MiB and 5 MiB files pushed and
  pulled with default 1 MiB and 2 MiB chunks, and SHA-256 matched on both ends.
  A 4 MiB chunk exceeded the client's 30 s per-call budget on this link.

## Verification Result (Bluetooth RPC budget, 2.4.1+35)

- The limiting timeout was the Node client's 30 s RPC budget, not RFCOMM or the
  8 MiB frame cap. The loopback HTTP connection deadline was 60 s, and the
  Android peer RPC/server budgets were already 120 s/130 s.
- Raised the Bluetooth client budget to 110 s and the loopback connection
  deadline to 115 s; 1 MiB remains the default chunk and 4 MiB the maximum.
- APK `Latchkey-v2.4.1+35.apk` (502,284 bytes, SHA-256
  `e4fe774472a3df4a5e912cb74259f4d2289567283e736f3ef109063ee0042fe4`);
  toolbox 41,129 bytes, SHA-256
  `106ee7ec6dd93ed82cd586ec8703829377e2c4019850e20d5b6e4d5bdd320e58`.
  `aapt2` reports `versionCode=35`, `versionName=2.4.1`; signature and zip
  alignment verify.
- `node tests/selftest.mjs` and `node tests/btproxy.mjs` pass; selftest now
  guards the client budget / HTTP deadline relationship.
- On-device install of 35 is pending; Device-B's 34 peer server already allows
  130 s, so only Device-A needs 35 for the 4 MiB chunk retest.

## Verification Result (crash capture, 2.4.2+36)

- Added `LatchkeyApplication`; it initializes `EventLog` and installs
  `CrashLog` as the process-wide uncaught-exception handler before any activity
  or service starts.
- `CrashLog` writes a redacted stack to app-private `crash.log` (256 KiB plus
  one backup), rotates on overflow, and appends a summary with the exception
  and top five frames to the activity log. `crash.log` is not served by the
  bridge.
- APK `Latchkey-v2.4.2+36.apk` (506,380 bytes, SHA-256
  `44476c56d575a8515b55a3e5bf6d4b24454026c59bab7c54dac6e780b4b27a3c`);
  toolbox 41,234 bytes, SHA-256
  `b050d5597eaefa18fafe72e0d47d98752f405199bea2fe8bd1e1209e7370f126`;
  embedded `AGENT.md` 7,311 bytes. `aapt2` reports `versionCode=36`,
  `versionName=2.4.2`; signature and zip alignment verify.
- `node tests/selftest.mjs` and `node tests/btproxy.mjs` pass, including new
  checks that the application installs crash capture and that crash reports
  stay app-private.
- The crash path has not been exercised on-device yet; installation is pending.

## Next Actions

- **Install 2.4.2+36 on Device-A**: retest a 5 MiB transfer with
  `--chunk-size 4194304`; keep Device-B on 34 (its peer server already waits
  130 s), then install 36 on B when convenient.
- **On-device LAN test**: two phones on the same Wi-Fi or hotspot; enable LAN;
  show/scan the QR; verify one inbound and one outbound peer; run
  `latchkey peers` and `latchkey --peer <id> ping/ls/read/write/logs`; revoke
  and confirm 401; re-pair and confirm the old record is replaced.
- **Source archive**: `Latchkey-v2.4.2+36-source.tar.gz` was repackaged after
  the docs were updated; the extracted `selftest` and `btproxy` pass and the
  release `SHA256SUMS` verifies.
- **v2 follow-ups**: add a per-IP rate limiter, consider binding only the
  selected private interface, add optional SAS confirmation, document the LAN
  API in `docs/PROTOCOL.md`, and accept size suffixes such as `4MiB` for
  `--chunk-size` (currently a raw byte count).
- **v3 ADB transport**: Outline exists in `docs/ADB_TRANSPORT_PLAN.md` and is
  a separate future workstream, not part of v2.
- **Security report**: `SECURITY_REPORT.md` is updated for 2.4.2+36 and the
  crash-capture boundary; refresh it after the on-device and LAN checks.

## Verification Result

On 2026-11-05 the bridge was verified against the device:

- `info`: `all files yes`, `read yes`, `write yes`, Android 16 / SDK 36.
- `ls /sdcard/DCIM/Camera`: 390 photos through the bridge; the proot shell
  showed the same directory as empty.
- Read/write round trip in `/sdcard/Documents`: SHA-256 matched, then deleted.
- Chunked `get` of a 3.6 MiB camera JPEG: valid JPEG, 4080x3060.
- `cp`, `mv`, `mkdir`, `rm`, and `find` passed.
- Wrong key: HTTP 401 `unauthorized`.
- All test files created during verification were removed.

## Verification Result (stage transition, 2026-11-07)

The Latchkey v1.2.x line was extended to 1.2.2+18 and then 1.2.3+19:

- **Clear-log feature (1.2.2)**: `RPC logs-clear`, `client logs --clear`, UI
  “Clear log” button with confirmation dialog. Selftest passes. Log reviewed:
  881 entries (831 INFO, 50 WARN, 0 ERROR); no critical errors; stale
  `log refresh` entries from older builds present but benign.
- **Probe 25** (five bad pairing tokens → 60 s lockout): **passed on-device**.
  Five random valid tokens were rejected with HTTP 403 `BAD_TOKEN`; the 5th
  failure set the 60 s lockout and cleared the token; a subsequent attempt
  with the original valid token was accepted after the window.
- **Persistent client identity (1.2.3)**: the client stores a stable
  `persistentClientId` in its 0600 credentials file; re-pairing rotates that
  client's key instead of adding a duplicate. New clients are capped at 8
  (`409 CLIENT_LIMIT` beyond). Legacy credentials adopt their existing
  `clientId`. Selftest covers reuse and legacy adoption.
- Source rebuilt and repackaged (`Latchkey-v1.2.2+18-source.tar.gz`, then
  `Latchkey-v1.2.3+19-source.tar.gz`) with the updated docs (`README.md`,
  `PLAN.md`, `SECURITY.md`, `SECURITY_REPORT.md`, `VERSIONS.md`) plus
  `docs/ADB_TRANSPORT_PLAN.md`. SHA-256SUMS refreshed.
- Exports live under `/sdcard/Download/Latchkey/{releases,docs-*}/`.

## Verification Result (UI port, 2026-11-07)

- `1.3.0+20` built by porting `MainActivity.java` and `Ui.java` from the
  external 1.3.0-C tree onto the 1.2.3+19 backend; drawables/colors/themes
  replaced; `layout/activity_main.xml` and `values-night` removed. Backend
  files were diffed and are unchanged apart from the version string.
- APK SHA-256 `d30c50e3499c52776ef8cae09820d4799a7f2406f24cd8eb96bbab9cae6eee84`
  (120,873 bytes), signed with the original debug certificate
  `5C:57:95:52:33:4D:BC:50...`. `aapt dump badging` reports
  `versionCode=20`, `versionName=1.3.0`; the dex contains `MainActivity` and
  `Ui`.
- `tests/selftest.mjs` passes, including persistent identity, pairing,
  credentials, and CLI checks.
- Not yet installed; the on-device UI smoke test is the only pending check.
- The external GitHub `1.3.0-C+20` APK was rejected: different signing key,
  no persistent-client fix, and its `1.2.3-grok+19` predecessor collides with
  our versionCode 19. The LAN/QR package was reviewed read-only in
  `docs/REVIEW_1.3.0-C-LAN-QR.md`.

## Known Limitations

- LAN peers have full file access in 2.0.0. The LAN listener has no per-IP
  rate limiter and does not require a client certificate.
- The server is available only while the app's foreground service is running.
- Android doze and Samsung sleeping-app policies can interrupt long idle
  periods; battery exemption helps but is not a guarantee.
- All files access does not grant other apps' private `/data/data` directories.
- Recursive copy dereferences symlinks; recursive delete removes links, not
  their targets.
- A single RPC request body is capped at 8 MiB. The client chunks file writes,
  but custom clients must do the same.
- `list` returns at most 20,000 entries per call; use `offset` to page.
- Search stops at its limit and reports `truncated`; also reports `timedOut` if
  the 15 s budget is exceeded.
- Loopback uses plain HTTP; the AES-GCM envelope is the security boundary and
  any local process can reach `/health`. LAN uses TLS 1.2+ with a pinned
  self-signed certificate in addition to the envelope.
- The legacy key is displayed in the app and can be copied to the clipboard.
  Anyone who sees it can use the bridge.
- A pairing link is a bearer secret for up to 120 seconds and is handled via
  the Android clipboard; it is single-use and never logged. The client stores
  the resulting key in a 0600 file, which any process running as the same user
  can read.
- Loopback paired-client revocation is all-or-nothing through 2.0.0; LAN peers
  can be revoked individually with `peer-revoke` or the app's revoke action.
- Regenerating the legacy key does not revoke paired clients; use **Revoke**.
- If Android Keystore is unavailable, the app uses a session-only key; on
  process restart a new key is generated (the user must recopy it).
- Debug signing key is used for the APK; a production build would use a release
  key.
