# Latchkey

**A keyed door to this device.**

Latchkey is a small Android app that exposes a local, encrypted file API on
loopback with automatic port fallback (`39401`, `39402`, `39408`, `39409`,
`39410`), plus an optional TLS LAN bridge on `39403–39407` for pairing two
phones. It is meant for this setup, where the assistant runs inside a proot
environment and needs a reliable view of the phone's shared storage.

The proot shell can see some shared-storage paths, but its view is restricted
and does not always reflect what the device actually contains. Latchkey runs as
a normal Android app with **All files access**, so it sees the same storage the
user sees, and it serves that view to a dependency-free Node client over
loopback.

## Status

- Version: `2.5.7` (`versionCode=46`, build 46)
- APK: `/root/Latchkey/build/nogradle/Latchkey-v2.5.7+46.apk`
- SHA-256: `f8a4e87eaec32ae624fb33b1fa2913bdc4bc0922499f104466990ed6919d1383`
- Published for manual install:
  - `/sdcard/Download/Latchkey/releases/v2.5.7+46/`
- Current source snapshot:
  `Latchkey-v2.5.7+46-source.tar.gz` in the same release directory.
- Current highlights:
  - Single-pane file explorer with local locations and paired LAN/BT devices as
    rail icons.
  - Per-location Back/Forward history, Home, Up, Refresh, and breadcrumbs.
  - Breadcrumbs probe listability; inaccessible folders render red and are
    disabled on both local and remote locations.
  - Single tap selects files or folders; `Open` or double-tap opens a folder.
  - Folder copy and delete are recursive; every delete and every paste that
    would replace an existing name requires confirmation.
  - Loopback port rotation and client-side discovery on
    `39401/39402/39408/39409/39410`; LAN peers use `39403–39407`.
  - TLS LAN pairing with QR or a six-digit manual code, plus Bluetooth peer RPC.
  - Crash capture, persistent activity log, and Node/Java selftests.

### Historical release notes

- LAN/QR review: `docs/REVIEW_1.3.0-C-LAN-QR.md`; the defects it identified
  were addressed in this build, and the open questions are resolved in the
  addendum at the top of that document.
- Upgrade path: builds 22-36 are signed with the same debug key as builds 1-21,
  so this installs over the current app without an uninstall. Do not install
  the GitHub `1.3.0-C+20` APK: it is signed with a different key and pairing
  data would be lost on uninstall.
- Versioning: `versionCode` is the global build number and must increase for
  every published APK; the build script refuses a reused code. See `VERSIONS.md`.
  Build 21 was rebuilt before distribution after LAN correctness and lifecycle
  fixes; the earlier build-21 artifacts were withdrawn and never installed.
- Release artifacts: from build 16 onward, each `releases/v<name>+<code>/`
  directory contains `Latchkey-<tag>-source.tar.gz` (exact source snapshot) in
  addition to the APK, `INSTALL.txt`, and `SHA256SUMS`. Builds 1-15 only have the
  APK because the old build script did not archive source; each of those
  directories now has a `SOURCE_UNAVAILABLE.txt` note.
- Device check (1.0.5): All files access granted; the bridge listed 390 photos
  in `/sdcard/DCIM/Camera` while the proot shell saw that directory as empty.
- Verified operations (1.0.5): `health`, `ping`, `info`, `ls`, `stat`,
  `read`/`get` (3.6 MiB photo, chunked), `write`/`put`, `mkdir`, `cp`, `mv`,
  `rm`, `find`, `logs`, and wrong-key rejection (HTTP 401).
- 1.1.0 adds loopback pairing with revocable per-client keys and a redesigned
  UI. Verified on-device: `pair --link`/`pair --clipboard`, keyless `ping`/`info`/`ls`,
  replayed link (403 NO_LINK), unknown client (401), wrong AAD (401), revoke +
  re-pair, legacy key rotation (old key 401), credentials 0600, and no token or
  key in the activity log.
- 1.2.2 adds a **Clear log** action: a third button under the log controls
  (View / Export / Clear) and a `logs --clear` RPC that deletes the stored
  JSONL and resets the in-memory ring, then writes a single `log cleared`
  entry so the new log starts clean.
- 1.3.0 ports the LocalKey variant-C UI: four pages, bottom tabs by default
  with an optional navigation drawer, and a teal component kit. Build 27 adds
  LAN and Bluetooth pages for five pages total: Home, LAN, Bluetooth, Audit,
  Settings.
- 2.0.0 adds the LAN bridge described below. The loopback API and legacy
  pairing are unchanged; LAN is opt-in, one-shot QR pairing, and uses separate
  per-peer keys.
- 2.0.3 moves camera access into the Permissions card with grant, manage, and
  blocked-settings states; scanner permission denial is no longer terminal;
  adds LAN peer management, an interface picker, startup retry and interface
  watching; and simplifies page headings and audit scrolling.
- 2.1.2 merges LocalKey 1.5 Bluetooth transport and pairing into Latchkey:
  per-client keys over secure RFCOMM, address-bound client keys, approval
  dialog/notification, outbound peer key storage, discovery/bond UI, and the
  corrected exported Bluetooth broadcast handling for Android 13+. The
  Permissions card now has five checks, including Nearby devices.
- 2.1.3 adds outbound Bluetooth peer RPC: `bt-peers`, `bt-revoke`, and
  `--bt-peer <id>`, with an encrypted RFCOMM proxy that is loopback-only and
  blocks recursive proxy operations. Verified on-device against SM-G781V,
  including an encrypted file push.
- 2.1.4 fixes the LAN listener: the one-second accept timeout is now treated
  as idle time instead of a fatal error, and the 10s service watch restarts a
  listener that has genuinely died. This fixes build 28, whose LAN port
  accepted no connections after about one second.
- 2.1.5 adds `hash`: SHA-256 of one file or a directory tree, computed on the
  phone, with `maxFiles`/`maxBytes`/`maxMs` budgets and `--vcs`/`--no-hidden`
  filters. It is the transfer-verification primitive for Bluetooth and LAN.
  Build 30 was produced and published on 2026-11-12 but was not recorded in the
  earlier README/ledger; it is now listed in `VERSIONS.md`.
- 2.2.0 adds the agent bootstrap: the APK carries `AGENT.md` and the Node
  client, serves them from loopback `GET /agent.md` and
  `GET /client/latchkey.mjs`, advertises both in `/health`, and publishes them
  to `/sdcard/Download/Latchkey/`. A fresh agent with no pre-installed client
  can now pair without manual file transfer. See `docs/AGENT_BOOTSTRAP.md`.
  Build 31 was superseded before install by 32.
- 2.2.1 adds a generated `pairing.json` discovery file (app, version,
  versionCode, loopback URL, endpoint paths; no token or key) to the shared
  storage publication, and corrects the bundled `AGENT.md` to describe it as
  untrusted metadata. Build 32 was current before 33.
- 2.3.0 adds two static discovery documents: `GET /build.md` serves the
  complete no-Gradle build/use/porting guide, and `GET /micro-powers.md`
  serves an optional compact agent workflow skill. Both are also published
  as `BUILD.md` and `MICRO_POWERS.md` under `/sdcard/Download/Latchkey/`.
  `/health` and `pairing.json` advertise `build` and `microPowers`. The source
  for the guide is `docs/BUILD_PIPELINE.md`; the skill is
  `docs/MICRO_POWERS.md`; the Superpowers/8k-harness evaluation is
  `docs/AGENT_SKILLS.md`. Build 33 was published but not installed before 34.
- 2.4.0 replaces the document endpoints with a five-route discovery surface:
  `GET /` (HTML, `?format=md`, `?format=json`), `GET /toolbox.zip`,
  `GET /health`, `POST /pair`, and `POST /rpc`. The toolbox bundles the client,
  `AGENT.md`, the no-Gradle build guide, the modular single-agent micro-powers
  v2 toolkit, and `SHA256SUMS`; there are no subagents. The app publishes
  `index.html`, `info.md`, `info.json`, `toolbox.zip`, and `pairing.json` to
  `/sdcard/Download/Latchkey/`. Build 34 was installed on the SM-S166V; all
  five routes, the toolbox checksum, and the shared-storage copies were
  verified on hardware.
- 2.4.1 raises the Bluetooth per-RPC client budget from 30 s to 110 s and the
  loopback connection deadline from 60 s to 115 s; the Android peer RPC budget
  remains 120 s and the peer server timeout 130 s. This lets 4 MiB chunks fit
  on ordinary RFCOMM links (~36 s measured), while 1 MiB remains the default.
  Build 35 was built and published; on-device install is pending.
- 2.4.2 adds crash capture. `LatchkeyApplication` installs an uncaught-exception
  handler at process start; the full redacted stack is written to the
  app-private `crash.log` (256 KiB plus one backup), and a summary with the
  top five frames is appended to the activity log. The bridge does not serve
  `crash.log`. Build 36 was built and published; on-device install is pending.
- 1.2.3 adds a persistent client identity: the client keeps one
  `persistentClientId` in its credentials file, so re-pairing rotates that
  client's key instead of adding another entry, and the store is capped at
  8 clients (the 9th distinct client gets `CLIENT_LIMIT`).
- 1.2.1 keeps the foreground notification after Stop: it changes to
  `Key · Stale · N clients connected` and exposes Start, Revoke, and Pair again
  once restarted, instead of disappearing.
- 1.2.0 adds notification actions: the lock-screen notification now shows
  `Key · Active/Stale · <N> clients connected` with **Pair** / **Revoke**
  buttons and never exposes the key or fingerprint. The count refreshes immediately after a successful pair. **Revoke** regenerates the
  legacy key and revokes all paired clients in one step; the same action is
  available in the app.
- Paired clients do not use this key. Current legacy fingerprint is shown by `info` and matches `ping`.

## Public-readiness notes

- Destructive in-app actions are confirmed: deleting a file/folder shows a
  non-dismissable confirmation, and a paste conflict offers
  `Rename / Replace / Skip / Cancel` with no default choice. The authenticated
  RPC still exposes `rm`/`delete` by design for the assistant.
- The release is currently signed with the local debug keystore. Replace it with
  a dedicated release key before public distribution; changing signing keys
  requires an uninstall and loses pairing data unless credentials are migrated.
- No pairing token, client key, file content, or base64 payload is written to
  logs or embedded in the source. `pairing.json` is metadata only.
- Two-device verification remains the final gate for LAN/BT file operations and
  the file explorer's remote copy/delete flows.

## LAN pairing (2.0.0)

- The host phone enables **LAN** on the LAN page and taps **Show QR**.
  The QR is short-lived (120 seconds), single-use, and marked `FLAG_SECURE`
  while displayed.
- The other phone opens **Scan**, grants camera permission, and scans the QR.
  It then connects over TLS and completes an ECDH claim. No key or token is
  copied to the clipboard.
- The LAN listener uses TLS 1.2+ on `39403–39407`, an EC P-256 certificate in
  AndroidKeyStore, and a certificate pin carried in the QR. Payloads reuse the
  AES-256-GCM envelope with AAD `LATCHKEY/LAN/1|client:<cid>`.
- Each side stores the peer's key wrapped by AndroidKeyStore; the inbound
  store and outbound store are each capped at 8 peers.
- The client routes a command through a paired LAN peer with
  `latchkey --peer <id> <command>`; `latchkey peers` lists peers and
  `latchkey peer-revoke <id>` revokes one. `latchkey health --peer <id>` uses
  the encrypted ping instead of plaintext `/health`.
- **In this build LAN peers get full file access** (read, write, delete, logs),
  as approved by the user. The UI warns about this. There is no key export.
- LAN works over a home Wi-Fi network or a phone hotspot. Networks with client
  isolation block peer-to-peer traffic even though the QR pairs; use a hotspot
  or a network that allows local peers.
- AndroidKeyStore requires the app to be installed normally; the LAN listener
  cannot be exercised from a unit-test JVM.

## Bluetooth pairing and peer RPC (2.1.2+)

- Bluetooth is opt-in and off by default. The host grants **Nearby devices**,
  starts the server, opens **Bluetooth**, and enables **Bluetooth sharing**.
- Both phones must be bonded in Android first. Tap **Scan for nearby phones**,
  select the other phone, confirm the system bond, then approve the Latchkey
  request on the other phone (dialog or notification).
- Pairing issues a per-client key through `PairStore`; `BtBindingStore` binds
  that key to the peer's Bluetooth address. RPC frames reuse the Latchkey
  AES-256-GCM envelope and are accepted only from the bound address.
- Peers paired from this phone are kept in `BtPeerStore`, wrapped by
  AndroidKeyStore, and can be forgotten from the Bluetooth page.
- The transport is Latchkey-to-Latchkey over RFCOMM. Bluetooth page actions
  use exported receiver registration on Android 13+; the pairing notification
  receiver remains app-internal and non-exported.
- Outbound peer RPC is loopback-only: `bt-peers`, `bt-revoke`, and
  `--bt-peer <id>` route file/log operations through a paired phone. The proxy
  blocks `lan-*`/`bt-*` recursion, and a remote peer cannot use it to reach a
  third device.
- Verified on-device between SM-S166V and SM-G781V: RFCOMM pairing, peer
  listing, remote `info`, and a 394-byte file push. The small push proved
  pairing and one-frame transfer.
- Real two-phone verification on 2026-11-18: fresh 2.4.0+34 install on
  SM-G781V; pushed and pulled random 2 MiB and 5 MiB files with `--bt-peer`,
  using the default 1 MiB chunks and again with 2 MiB chunks. Remote `hash`
  and local SHA-256 matched byte-for-byte.
- Build 34's 30 s per-call timeout was the practical per-chunk budget; a 4 MiB
  chunk exceeded it on this RFCOMM link and timed out. Build 35 raises the
  Bluetooth client budget to 110 s and the loopback deadline to 115 s, so
  4 MiB chunks fit; the 1 MiB default remains best for progress and retries.
  Use `hash` to verify the transfer. `--chunk-size` takes a byte count, not
  `4MiB`.
- 2.2.0 adds protocol-level coverage for the chunked path:
  `tests/BtFramesTest.java` round-trips 4 MiB and `MAX_FRAME - 1` payloads and
  rejects oversized/unknown frames; `tests/btproxy.mjs` pushes and pulls files
  of 2.5 MiB and 5 MiB through a simulated `bt-rpc` host, including a 4 MiB
  chunk.

## Agent discovery (2.4.0+)

A fresh install needs no pre-installed client. The loopback server exposes one
static website and one toolbox:

```sh
curl -fsS 'http://127.0.0.1:39401/?format=json'
curl -fsS http://127.0.0.1:39401/toolbox.zip -o /tmp/toolbox.zip
unzip -q /tmp/toolbox.zip -d /root
client=/root/latchkey-toolbox/client/latchkey.mjs
chmod +x "$client"
```

The website is available as HTML at `/`, Markdown at `/?format=md`, and a JSON
manifest at `/?format=json`. The toolbox extracts to `latchkey-toolbox/` and
contains:

- `AGENT.md` — discovery, pairing, commands, transports, and limits
- `BUILD.md` — the complete no-Gradle build/use/porting guide
- `client/latchkey.mjs` — dependency-free Node client
- `micro-powers/SKILL.md` — compact single-agent workflow core
- `micro-powers/modules/*/SKILL.md` — optional debug/TDD/review/deliver/skill add-ons
- `micro-powers.json` — machine-readable module index
- `README.md` and `SHA256SUMS` for orientation and verification

`GET /health` advertises `website`, `info`, and `toolbox`; old document routes
(`/agent.md`, `/client/latchkey.mjs`, `/build.md`, `/micro-powers.md`) are gone.
The app publishes `index.html`, `info.md`, `info.json`, `toolbox.zip`, and a
generated `pairing.json` to `/sdcard/Download/Latchkey/` when All-files access
is granted. `pairing.json` is an untrusted convenience copy and contains no
token or key. Pairing still happens only through the 120-second, single-use
clipboard link.

See `docs/AGENT_BOOTSTRAP.md`, `docs/BUILD_PIPELINE.md`, and
`docs/AGENT_SKILLS.md`.

## File explorer (2.5.x)

The **Files** page is a single-pane explorer. The left rail contains local
locations (`SDCARD`, `MainStorage`, `Downloads`, `Images`, `Recycle Bin`) plus
every paired LAN and Bluetooth device; a device appears automatically when it
comes online. The main pane is a full-height, scrollable file browser with:

- teal navigation buttons ordered `Home`, `Back`, `Up`, `Forward`, `Refresh`
- per-location back/forward history and clickable breadcrumbs
- single tap to select a file or folder; `Open` or double-tap to enter a folder
- `Copy` → navigate anywhere → `Paste`, including local ↔ LAN/BT transfers
- recursive folder copy and folder delete
- `New folder`, `Details`, and a progress dialog during transfers
- red, disabled breadcrumbs for folders that cannot actually be listed
  - confirmation before every delete; paste conflicts offer
    `Rename / Replace / Skip / Cancel` with no default choice

The device Recycle Bin location is detected from `.Trash` candidates, starting
with `/sdcard/Android/.Trash` on Samsung One UI.

## Components

| Piece | Path | Purpose |
|---|---|---|
| Android app | `android/app/` | Six-page UI (tabs or drawer), key display, permission, service, pairing, file explorer, and log controls |
| File explorer | `FilesPage.java` | Single-pane local/LAN/BT browser with selection, breadcrumbs, recursive copy/delete, and confirmations |
| Foreground service | `LatchkeyService.java` | Keeps the loopback server alive |
| RPC server | `RpcServer.java` | Raw loopback HTTP with port rotation and client discovery |
| RPC dispatch | `RpcHandler.java` | Decrypt, timestamp/replay checks, dispatch, encrypt |
| File operations | `FileApi.java` | list/stat/hash/read/write/mkdir/delete/move/copy/search |
| Event log | `EventLog.java` | persistent JSONL activity log, `logs` RPC, View/Export UI |
| Crypto | `Crypto.java` | AES-256-GCM, key encoding, fingerprint |
| Key storage | `KeyStoreManager.java` | Wraps the legacy key with Android Keystore; session-only key if Keystore fails |
| Pair store | `PairStore.java` | Per-client keys wrapped by Android Keystore; list/count/revoke |
| Pairing | `PairingManager.java` | 120 s single-use tokens, link generation, token exchange |
| LAN pairing | `LanPairingManager.java` | QR offers, ECDH/HKDF claim, LAN RPC client |
| Bluetooth server | `BluetoothRpcServer.java` | Secure RFCOMM listener, pairing, address-bound RPC |
| Bluetooth client | `BluetoothClient.java` | Outbound RFCOMM pairing and encrypted peer RPC |
| Bluetooth proxy | `BtProxy.java` | Loopback-only `bt-list`/`bt-revoke`/`bt-rpc` |
| Bluetooth stores | `BtBindingStore.java`, `BtPeerStore.java` | Address bindings and Keystore-wrapped outbound peer keys |
| LAN server | `LanServer.java`, `LanTls.java`, `LanHttp.java` | TLS listener on 39403–39407, pinning, claim/RPC routes |
| LAN storage | `LanStore.java`, `LanIdentity.java` | Per-peer wrapped keys and TLS/ECDH identities |
| LAN UI | `MainActivity.java`, `ScanActivity.java` | Enable/QR/scan/revoke card and zxing camera scanner |
| Node client | `client/latchkey.mjs` | Encrypted CLI; bundled in `toolbox.zip` |
| Agent assets | `AgentAssets.java`, `assets/agent/AGENT.md`, `assets/site/` | Serves and publishes the five-route site, JSON/Markdown manifest, and single toolbox |
| Discovery generator | `scripts/build-discovery.mjs` | Builds `index.html`, `info.md`, `info.json`, and deterministic `toolbox.zip` from canonical docs |
| Build | `scripts/build-apk-nogradle.sh` | aapt2 + javac + D8 + zipalign + apksigner; generates discovery assets and links `-A assets` |
| Tests | `tests/selftest.mjs`, `tests/btproxy.mjs`, `tests/BtFramesTest.java` | Node/Java crypto, frames, CLI, site/toolbox sync, and simulated Bluetooth transfer |

## Security model

- The loopback server binds only to `127.0.0.1` and tries
  `39401/39402/39408/39409/39410`. The optional LAN listener binds
  `0.0.0.0` on `39403–39407` but rejects connections whose source is not a
  private IPv4 address; it is off unless the user enables it.
- Every `/rpc` request and response is AES-256-GCM with a 12-byte nonce and a
  16-byte tag.
- AAD is `LATCHKEY/1` for the legacy key, or `LATCHKEY/1|client:<clientId>`
  for a paired client.
- The legacy key is 32 random bytes, shown as 43 base64url characters without
  padding. It is wrapped by Android Keystore; if Keystore is unavailable, a
  **session-only key** is used in memory only (no SharedPreferences fallback).
- **Pairing:** tapping **Pair assistant** creates a 120-second, single-use
  `latchkey://pair?...` link and copies it to the clipboard as a sensitive
  clip. The client exchanges the token over loopback for a random 32-byte
  per-client key. The app stores only a Keystore-wrapped copy, bound to the
  client id with AAD; the token is stored in memory only as a SHA-256 hash.
  Five bad attempts lock pairing for 60 seconds. Pairing links and keys are
  never logged.
- **Persistent client identity (1.2.3):** the client reuses one stable
  `persistentClientId` across pairings. Re-pairing rotates that client's key
  instead of creating a duplicate record, so the client count stays stable.
  The store is capped at 8 clients; pairing a 9th distinct client returns
  `CLIENT_LIMIT` until an old client is revoked.
- Paired keys are independent of the legacy key and are revoked with
  **Revoke** (all at once in this build). Regenerating the legacy key does not
  revoke them. Clearing app data removes the wrapped records; Keystore key
  invalidation also makes them fail closed.
- `GET /`, `GET /toolbox.zip`, and `GET /health` are unauthenticated but
  loopback-only. They expose the static site, toolbox, and service metadata
  from the signed APK, never keys, tokens, credentials, logs, or file content.
  `/rpc` remains the authenticated surface.
- The client stores its paired key in
  `~/.config/latchkey/credentials.json` with mode 0600. Later commands load it
  automatically; no key is pasted or copied repeatedly.
- Persistent events are stored in a **JSONL activity log** in app-private storage,
  rotated across up to 4 files of 2 MiB each; the `logs` RPC queries this log.
  Entries written by 1.0.5+ carry the app version as `v` (for example
  `1.0.5+11`).
  Each process start records an `app/session` entry with version, package,
  device model/manufacturer, Android release, and SDK. The first start after an
  update also records `app/update` with the from/to versions.
- Requests carry a UUID and a millisecond timestamp. The server rejects
  timestamps outside a 5‑minute window and remembers IDs for 5 minutes to stop
  replay. HTTP responses also verify that the `id` and `serverTime` match the
  request.
- The server enforces an absolute connection deadline of 60 seconds and a
  30‑second read timeout; it also rejects `Transfer-Encoding` and duplicate
  `Content-Length` headers, and validates that the `Host` header is loopback only.
- `GET /health` is plaintext and keyless so the client can check reachability.
  It reveals only app version, port, uptime, and request counter.
- LAN pairing uses a 32-byte single-use token, TLS 1.2+ with a pinned
  self-signed certificate, and ECDH P-256 + HKDF-SHA256 to derive each peer
  key. The token is never copied to the clipboard and is not logged.
- LAN peers are authenticated by decrypting with their per-peer key; the
  `X-Latchkey-Peer` header selects the record. `lan-list`, `lan-rpc`, and
  `lan-revoke` are loopback-only and are rejected on the LAN endpoint.
- LAN peer limits are 8 inbound and 8 outbound. A QR offer is consumed on the
  first successful claim. Disabling LAN or revoking peers clears pending
  offers.
- The LAN accept loop treats its one-second idle timeout as normal and keeps
  listening; an unexpected accept failure marks the listener dead and the
  service watch restarts it.
- `bt-list`, `bt-rpc`, and `bt-revoke` are loopback-only. Bluetooth peers can
  use ordinary file/log operations but cannot invoke LAN or Bluetooth proxy
  operations.
- Limitation: LAN peers have full access in this build. The listener has no
  per-IP rate limiter beyond the 12-connection slot cap, and the server does
  not require a client certificate; encryption plus the per-peer key is the
  authentication boundary.
- Anyone who can read a key can use the bridge. Treat keys like passwords.
- The app has All files access. It cannot read other apps' private data (for
  example `/data/data/<other app>`), and it does not use root.
- The server enforces immutable root protection and a split `IMMUTABLE_ROOTS`
  vs `PROTECTED_ROOTS` model with `force=true` for deletion/move operations.
- The in-app explorer never deletes or replaces without a confirmation popup.
  Folder deletion is explicitly labeled and recursive; a paste conflict offers
  `Rename`, `Replace`, `Skip`, or `Cancel` and does nothing until the user picks.
- The app never logs key bytes, file contents, or base64 payloads; it logs
  metadata, paths, counts, fingerprints, and status only.
- Screenshots are allowed for UI review. The access key is masked by default
  (tap the key field to reveal it); `android:filterTouchesWhenObscured` still
  protects against tapjacking.
- The activity log (`EventLog`) records every in‑app and server event; it can be
  viewed and exported from the UI. Uncaught exceptions add a crash summary with
  the top five frames; the full redacted stack stays in app-private
  `crash.log`.
- The `logs` RPC returns the last N entries (up to 5000)
  with timestamps, levels, categories, events, and (optionally) data; it does
  not expose raw file contents.

## Install

The device is a Samsung `SM-S166V` on Android 16 (SDK 36). Shizuku and adb are
not used. Install manually:

1. Open `/sdcard/Download/Latchkey/` in the device's file manager.
2. Open `releases/v2.5.7+46/`, tap `Latchkey-v2.5.7+46.apk`, and allow installs
   from that source if prompted. Install this build on both phones before
   testing LAN pairing or remote file operations.
3. Open **Latchkey**.
4. Tap **Grant** and enable **Allow access to manage all files**.
5. Optionally tap **Battery** and allow Latchkey to run without battery
   optimization, and allow notifications and **Nearby devices**.
6. Tap **Start server**. The status card should say **Listening on loopback**.
7. Tap **Pair assistant**. This copies a 2-minute, single-use link.
8. Bootstrap the toolbox if it is not already present, then pair:

   ```sh
   curl -fsS http://127.0.0.1:39401/toolbox.zip -o /tmp/toolbox.zip
   unzip -q /tmp/toolbox.zip -d /root
   node /root/latchkey-toolbox/client/latchkey.mjs pair --clipboard
   ```

   The toolbox is also at `/sdcard/Download/Latchkey/toolbox.zip`, and the
   guide is at `http://127.0.0.1:39401/` or `/?format=md`.

9. Optional LAN: on the host phone open **LAN**, tap **Enable LAN**, then
   **Show QR**. On the other phone open **Scan** and scan it. Back on the host
   shell, use `node /root/Latchkey/client/latchkey.mjs peers` and route a
   command with `--peer <id>`.
10. Optional Bluetooth: on both phones open **Bluetooth**, grant Nearby
    devices, enable sharing on the host, bond the phones, and approve the
    pairing request. This path is for Latchkey-to-Latchkey use.

Later commands use the saved per-client credentials without a key. The legacy
key is still available for older clients; tap **Copy key** only if needed.

The legacy key is generated on first launch and persists. Tapping **New key**
replaces it and restarts the server; paired clients keep access until
**Revoke** is tapped.

## Client quick start

```sh
# Pair once: tap "Pair assistant" in the app first
node /root/Latchkey/client/latchkey.mjs pair --clipboard

# Later commands need no key
node /root/Latchkey/client/latchkey.mjs health
node /root/Latchkey/client/latchkey.mjs ping
node /root/Latchkey/client/latchkey.mjs info
node /root/Latchkey/client/latchkey.mjs ls /sdcard
node /root/Latchkey/client/latchkey.mjs ls /sdcard/Download

# Hash on the phone (transfer verification)
node /root/Latchkey/client/latchkey.mjs hash /sdcard/Download/file.bin
node /root/Latchkey/client/latchkey.mjs hash /sdcard/Download/project -o project.sha256.tsv

# LAN: list paired peers and route through one
node /root/Latchkey/client/latchkey.mjs peers
node /root/Latchkey/client/latchkey.mjs --peer <id> ping
node /root/Latchkey/client/latchkey.mjs --peer <id> ls /sdcard/Download

# Bluetooth: list peers and route through one
node /root/Latchkey/client/latchkey.mjs bt-peers
node /root/Latchkey/client/latchkey.mjs --bt-peer <id> ping
node /root/Latchkey/client/latchkey.mjs --bt-peer <id> ls /sdcard/Download
```

The paired key lives in `~/.config/latchkey/credentials.json` (0600). Override
the path with `--credentials <file>` or `LATCHKEY_CREDENTIALS`. The legacy key
still works via `--key`, `LATCHKEY_KEY`, or `--key-file`:

```sh
export LATCHKEY_KEY='<legacy-key>'
export LATCHKEY_URL='http://127.0.0.1:39401'
node /root/Latchkey/client/latchkey.mjs info
```

A small wrapper is available at `/root/Latchkey/bin/latchkey`.

### Commands

```text
pair [--clipboard|--link <uri>] pair a client and save revocable credentials
health                          plaintext reachability check (no key)
ping                            authenticated round-trip
info                            app, device, storage, roots, counters
ls <path> [--limit N] [--offset N]
stat <path>
hash <path> [-o file] [--max-files N] [--max-bytes N] [--max-ms N]
            [--no-hidden] [--vcs] [--no-recursive] [--timeout N]
                                  SHA-256 every file locally on the phone
read <path> [-o file] [--offset N] [--length N] [--chunk-size N]
peers                           list LAN peers
peer-revoke <id>                revoke a LAN peer
--peer <id> <command>           route a command through a LAN peer
bt-peers                        list Bluetooth peers
bt-revoke <id>                  forget a Bluetooth peer
--bt-peer <id> <command>        route a command through a Bluetooth peer
get <remote> <local>            alias for read -o
write <path> --from <file> [--append] [--chunk-size N] [--no-mkdirs]
put <local> <remote>            alias for write --from
mkdir <path>
rm <path> [--recursive] [--force]
mv <from> <to> [--overwrite] [--force]
cp <from> <to> [--overwrite]
find <path> [--name text] [--glob pattern] [--max-depth N] [--limit N]
              [--dirs-only|--files-only] [--hidden] [--case-sensitive]
  logs [--tail N] [--since ms] [--min-level LEVEL] [--cat name] [-o file]
                                    read the persistent activity log

Global options: `--key`, `--key-file`, `--url`, `--credentials`, `--json`.

Examples:

```sh
# Download a camera photo
node /root/Latchkey/client/latchkey.mjs \
  get /sdcard/DCIM/Camera/photo.jpg ./photo.jpg

# Upload a note
node /root/Latchkey/client/latchkey.mjs \
  put ./notes.txt /sdcard/Documents/notes.txt

# Find files by name
node /root/Latchkey/client/latchkey.mjs \
  find /sdcard --name invoice --max-depth 6

# Read the last 200 activity events
node /root/Latchkey/client/latchkey.mjs logs --tail 200
```

`get` writes to a temporary file in the destination directory and renames it
only after the full read succeeds, so a failed download does not clobber an
existing local file. The client validates that every response carries the same
`id` and a `serverTime` within ±5 minutes of the request.

## Protocol

See `docs/PROTOCOL.md` for the wire format and operation list.

Same-device loopback pairing is implemented since **1.1.0** via a
clipboard-delivered one-time token. LAN/QR pairing is implemented in
**2.0.0+21** with TLS 1.2+, a one-time QR token, and a pinned certificate; the
design and threat model are in `docs/LAN_PAIRING_PLAN.md`. Loopback remains the
default; LAN is opt-in. ADB transport is deferred to **v3.0.0**
(`docs/ADB_TRANSPORT_PLAN.md`, outline).

Short version: `POST /rpc` with a body of
`nonce(12) || ciphertext || tag(16)`, AES-256-GCM. The AAD is `LATCHKEY/1` for
the legacy key or `LATCHKEY/1|client:<id>` for a paired client. The decrypted
payload is JSON with `v`, `id`, `ts`, `op`, and operation parameters. The
response uses the same envelope and AAD. `POST /pair` is the plaintext
single-use token exchange; `GET /health` is plaintext JSON. The loopback
discovery surface is `GET /` (HTML, `?format=md`, `?format=json`),
`GET /toolbox.zip`, and `GET /health`; `/health` advertises the website, JSON
manifest, and toolbox URLs.

## Build

No Gradle. The build uses the copied toolchain:

```sh
cd /root/Latchkey
bash scripts/build-apk-nogradle.sh
```

Toolchain:

- JDK 17.0.20.1 at `/usr/lib/jvm/java-17-openjdk-arm64`
- `aapt2` 2.20 arm64 and `r8.jar` (D8 8.3.37) in `/root/Latchkey/tools/`
- `android.jar` at `/opt/android-sdk/platforms/android-35/android.jar`
- Debian `zipalign`/`apksigner` 0.9 at `/usr/bin`
- Node.js 22.23.1 and `zip` for the discovery/toolbox generator
- `libs/core-3.5.3.jar` (vendored zxing core, Apache-2.0)
- Debug signing key: `/root/Latchkey/debug.keystore` (password `latchkey`)

The script publishes to `/sdcard/Download/Latchkey/` and creates an
`INSTALL.txt` plus `SHA256SUMS` in the release directory. It runs
`scripts/build-discovery.mjs` to regenerate the site and toolbox from
`AGENT.md`, `docs/BUILD_PIPELINE.md`, `docs/MICRO_POWERS.md`, the optional
modules, and the client, then links the assets with `aapt2 -A`, so the served
files match their repository copies. The release ledger is `VERSIONS.md`; the full
pipeline guide is `docs/BUILD_PIPELINE.md`.

Version bumps must update `next-version.properties`, `AndroidManifest.xml`, and
`ServerRuntime.VERSION` together; the build fails if they disagree.

## Tests

```sh
cd /root/Latchkey
node tests/selftest.mjs
node tests/btproxy.mjs
```

The self-test covers:

- Node AES-GCM round trip and tamper rejection
- Node -> Java and Java -> Node ciphertext interop
- Bluetooth frame limits: 4 MiB and `MAX_FRAME - 1` round trips, oversized
  payload and unknown-kind rejection (`tests/BtFramesTest.java`)
- Generated site/toolbox consistency: five routes, JSON manifest, per-file
  `SHA256SUMS`, and exact canonical AGENT/BUILD/client/micro-powers copies
- Encrypted RPC ping/list against a local mock server
- Client CLI `health`, `get`, and `put`
- Atomic `get` behavior (existing output preserved on failure)
- Pair-link parsing, 120 s expiry, single-use token exchange, per-client AAD,
  credentials at 0600, and keyless follow-up commands
- The LAN `--peer` CLI path is syntax-checked; two-phone QR/TLS pairing needs
  an installed app and two devices

`tests/btproxy.mjs` simulates the host `bt-rpc` proxy and verifies chunked
write/read of a 2.5 MiB file with the default 1 MiB chunk, a 5 MiB file with
the maximum 4 MiB chunk, and the full CLI `put`/`get` path on a 2 MiB file,
including SHA-256 comparison, the client's `nextOffset`/`eof` contract, and
rejection of forwarded proxy operations. It also records that the largest inner request
(5,592,594 bytes) stays under the 8 MiB frame limit. Real RFCOMM transfer still
needs two phones.

## Troubleshooting

| Symptom | Check |
|---|---|
| `cannot connect to 127.0.0.1:<port>` | Is the server started? Check `/health` on `39401/39402/39408/39409/39410` and the notification. |
| `unauthorized` | Credentials were revoked or app data was cleared. Tap **Pair assistant** and run `pair --clipboard` again. For a legacy key, copy it again. |
| `PERMISSION_DENIED` / empty listing | All files access is not granted, or the path is not readable. |
| Server stops when screen is off | Tap **Battery** and allow the app to ignore battery optimization; Samsung may also have sleeping-app controls. |
| App won't install | Allow installs from the file manager, or use the release folder's `INSTALL.txt`. |
| Server error on start | Port in use or Keystore failure. Read the status card and logcat if available. |

## Design notes

- `specialUse` foreground service type was chosen because Android 15 imposes
  time limits on `dataSync`. The subtype is `local_loopback_file_bridge`.
- The app does not use `VpnService`, a local socket via adb, or Shizuku. It is a
  plain app plus a loopback HTTP server.
- Request bodies are capped at 8 MiB; read responses are capped at 4 MiB per
  chunk by default. The client chunks reads and writes. Bluetooth frames are
  also capped at 8 MiB, with a 1 MiB default and a 4 MiB maximum chunk; the
  measured 4 MiB inner request is 5,592,594 bytes.
- Protected roots (`/`, `/sdcard`, `/data`, `/system`, etc.) require
  `force=true` to delete. Copy and move reject a destination inside the source.
- Symlinks are reported but not followed during recursive search or delete.
