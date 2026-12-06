# LatchKey

**A keyed door to this device.**

LatchKey is an Android app that gives an agent running in a proot shell a reliable, encrypted view of the phone's real shared storage. The shell's own `/sdcard` view is partial; LatchKey runs as a normal app with All-files access, so it sees what the user sees and serves that view over loopback — no root, ADB, or Shizuku.

It is also a usable on-device file explorer for browsing local storage, removable media, and paired phones.

## Why use it

- Your agent can list, read, write, search, hash, move, and verify files as the user sees them.
- Nothing is exposed to the public network by default: the API binds only to `127.0.0.1`.
- Each assistant gets its own revocable key; pairing links expire in 120 seconds and are single-use.
- A fresh agent needs no preinstalled client: the app serves a discovery site and `toolbox.zip`.
- Optional TLS LAN and Bluetooth transports let the same agent reach paired phones, still through loopback proxies.
- The app includes a full control surface: server, pairing, peers, permissions, audit log, colors, styles, and a file explorer.

## Status

- Version: **2.12.13** (`versionCode=87`)
- APK: `/sdcard/Download/Latchkey/releases/v2.12.13+87/Latchkey-v2.12.13+87.apk`
- Source archive: `/sdcard/Download/Latchkey/releases/v2.12.13+87/Latchkey-v2.12.13+87-source.tar.gz`
- Verified with `sha256sum -c SHA256SUMS` and `node scripts/verify-release.mjs <release-dir>`; APK signed with the local debug key, release artifacts signed with Ed25519.
- Target device in this setup: Samsung `SM-S166V`, Android 16 / SDK 36.

Version bumps must update `next-version.properties`, `AndroidManifest.xml`, and `ServerRuntime.VERSION` together; builds are immutable and the build script refuses a reused `versionCode`.

## What it does

### Agent file API

The foreground service runs a raw loopback HTTP server on the first free port among `39401`, `39402`, `39408`, `39409`, and `39410`.

Authenticated RPC commands include:

- `ping`, `info`, `health`
- `ls`, `stat`, `find`
- `read`/`get`, `write`/`put`
- `mkdir`, `cp`, `mv`, `rm`
- `hash` for on-device SHA-256 verification
- `logs` for the persistent activity log
- `logs-verify` for the tamper-evident log hash chain

Requests and responses use AES-256-GCM with a 12-byte nonce and 16-byte tag. Replay protection uses request IDs and timestamps.

### Pairing and trust

1. Tap **Start server**.
2. Tap **Pair assistant**; the app creates a `latchkey://pair?...` link and copies it as a sensitive clip.
3. The client runs `pair --clipboard`, exchanging the one-time token for a per-client key.
4. The key is stored in Android Keystore and independently in `~/.config/latchkey/credentials.json` (mode 0600).

The link is valid for 120 seconds, single-use, never logged, and carries the app certificate fingerprint. Five bad attempts lock pairing for 60 seconds. Pairing can be explicitly opened or closed from the Home page; closing it invalidates any active link and makes `POST /pair` return `PAIR_CLOSED`. Each client has a policy — `Full`, `Read only`, `No delete`, or `No proxy` — editable on the Security page; existing clients remain `Full`. Clients can be revoked individually or all at once; the CLI reuses a stable client identity so re-pairing rotates a key instead of creating duplicates.

Release directories include `RELEASE.sig`, an Ed25519 signature over the canonical `SHA256SUMS` manifest. Verify with `node scripts/verify-release.mjs /sdcard/Download/Latchkey/releases/<tag>`.

### Built-in file explorer

The **Files** page is a single-pane explorer:

- Left rail: `MainStorage`, `Downloads`, `Images`, `Recycle Bin`, removable SDCARD when present, then paired LAN/BT devices.
- Bottom of rail: **Settings** for Hidden Files and List/Grid view.
- Top tools: Home, Back, Up, Forward, Refresh, and an icon-only Sort button.
- Per-location history, breadcrumbs, hidden-files toggle, nine sort modes, list/grid with thumbnails.
- Single tap selects; Open or double-tap enters a folder.
- Copy → navigate → Paste, including local ↔ LAN/BT transfers; recursive folder copy and delete.
- Paste conflicts offer Rename / Replace / Skip / Cancel; deletes require confirmation.
- Device `.Trash` entries are shown read-only in Recycle Bin.
- **Details** shows Type, Size with exact bytes, Contents (folders/files), Modified, Path, Permissions, and Hidden.

### Peer transports

- **LAN:** opt-in TLS 1.2+ listener on `39403–39407`, QR or six-digit pairing, pinned certificate, ECDH P-256 + HKDF-SHA256 per-peer keys. Route with `--peer <id>`.
- **Bluetooth:** secure RFCOMM pairing, address-bound per-client keys, notification/dialog approval, and outbound peer RPC. Route with `--bt-peer <id>`.
- Both transports are loopback-only from the agent's perspective; proxy recursion is blocked. Each peer has capabilities (`All`, `Read only`, `Read + write`) shown in its card; existing peers migrate to `All` so behavior does not change.

### Agent bootstrap

The app serves five loopback routes:

| Route | Purpose |
|---|---|
| `GET /` | HTML discovery guide; `?format=md` and `?format=json` variants |
| `GET /toolbox.zip` | Client, guides, micro-powers, checksums |
| `GET /health` | Plaintext reachability and discovery metadata |
| `POST /pair` | One-time token exchange |
| `POST /rpc` | Encrypted file and control operations |

No route contains a token, key, credential, or file content. Shared-storage copies of the site (`index.html`, `info.md`, `info.json`, `toolbox.zip`, `pairing.json`) are published under `/sdcard/Download/Latchkey/`.

## New-user quick start

1. Open `/sdcard/Download/Latchkey/` in the device file manager.
2. Open `releases/v2.8.5+66/`, tap the APK, and allow installs from that source.
3. Open **Latchkey**.
4. In Settings → Access & permissions, tap **Grant** and enable **Allow access to manage all files**. Battery optimization and notifications are optional but recommended.
5. On Home, tap **Start server**. The status should say **Listening on loopback**.
6. Tap **Pair assistant**. The link is valid for two minutes.
7. Bootstrap from the agent shell and pair:

   ```sh
   curl -fsS http://127.0.0.1:39401/toolbox.zip -o /tmp/toolbox.zip
   unzip -q /tmp/toolbox.zip -d /root
   node /root/latchkey-toolbox/client/latchkey.mjs pair --clipboard
   ```

8. Verify:

   ```sh
   node /root/latchkey-toolbox/client/latchkey.mjs health
   node /root/latchkey-toolbox/client/latchkey.mjs ping
   node /root/latchkey-toolbox/client/latchkey.mjs info
   ```

Later commands load the saved credential automatically.

## Client quick start

From this repository, the client is `client/latchkey.mjs`; a wrapper is at `bin/latchkey`.

```sh
cd /root/Latchkey

# Pair once after tapping "Pair assistant"
node client/latchkey.mjs pair --clipboard

# Routine commands
node client/latchkey.mjs doctor
node client/latchkey.mjs health
node client/latchkey.mjs ping
node client/latchkey.mjs info
node client/latchkey.mjs ls /sdcard/Download
node client/latchkey.mjs find /sdcard -name invoice --max-depth 6
node client/latchkey.mjs get /sdcard/DCIM/Camera/photo.jpg ./photo.jpg
node client/latchkey.mjs put ./notes.txt /sdcard/Documents/notes.txt
node client/latchkey.mjs hash /sdcard/Download/project -o project.sha256.tsv
node client/latchkey.mjs logs --tail 200
```

Peer routing:

```sh
node client/latchkey.mjs peers
node client/latchkey.mjs --peer <id> ls /sdcard/Download
node client/latchkey.mjs bt-peers
node client/latchkey.mjs --bt-peer <id> ping
```

Global options: `--key`, `--key-file`, `--url`, `--credentials`, `--peer`, `--bt-peer`, and `--json`.

### MCP adapter

`node client/latchkey.mjs mcp-serve` exposes a read-only MCP tool surface over stdio. `mcp-serve --tools all` also exposes write/delete tools, subject to the paired client's server-side policy. It uses the same credentials and RPC layer as the CLI; see `docs/MCP.md`.

### Full diagnostic

The Audit page has a **Full diagnostic** card with a red/yellow/green indicator. It runs the in-app check matrix and exports standalone JSON/Markdown reports to `/sdcard/Download/Latchkey/diagnostics/`.

The agent-side half is bundled in `toolbox.zip` under `diagnostics/`:

```sh
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --list
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --out /sdcard/Download/Latchkey/diagnostics --merge-inapp
```

It runs every selftest checkpoint, btproxy, doctor, MCP, and release-signature verification. Reports contain no tokens, keys, credentials, file contents, or base64 payloads. See `diagnostics/report-schema.md` in the toolbox.

Bluetooth pairing errors, probe floods, decrypt failures, and file-open behavior are documented in `docs/BLUETOOTH_DIAGNOSTICS.md`.

## App pages

| Page | Purpose |
|---|---|
| Home | Start/stop server, Pair assistant, LAN pairing, Bluetooth pairing, status |
| Files | Local/removable/peer explorer, copy/paste/delete/details, view settings |
| Security | Paired clients, legacy access key, Bluetooth peers, LAN pairs |
| Audit | Activity log, recent events, server statistics, About |
| Settings | Access & permissions, network information, navigation layout, Colors, Styles |

The app bar shows the current page. For Files it shows **File explorer** instead of a card count. Pages use component-level scrolling only; there is no page-level `ScrollView`.

## Components

| Piece | Path | Purpose |
|---|---|---|
| Android UI | `MainActivity.java` | Five pages, tabs/drawer, app bar, accordions, themes/styles |
| File explorer | `FilesPage.java` | Rail, navigation, selection, copy/paste, sort, view modes, details |
| Thumbnails | `ThumbnailCache.java`, `TileAdapter.java` | Local image/video/APK thumbnails and grid tiles |
| Foreground service | `LatchkeyService.java` | Keeps the loopback server alive |
| RPC server | `RpcServer.java` | Loopback HTTP, port rotation, five-route discovery surface |
| RPC dispatch | `RpcHandler.java` | Decrypt, timestamp/replay checks, dispatch, encrypt |
| File operations | `FileApi.java` | list/stat/hash/read/write/mkdir/delete/move/copy/search |
| Pairing | `PairingManager.java`, `PairStore.java` | One-time tokens and revocable per-client keys |
| LAN | `LanServer.java`, `LanPairingManager.java`, `LanStore.java` | TLS listener, QR pairing, peer keys |
| Bluetooth | `BluetoothRpcServer.java`, `BluetoothClient.java`, `BtProxy.java` | Secure RFCOMM pairing and loopback proxy |
| Event log | `EventLog.java` | Persistent activity log and `logs` RPC |
| Crypto | `Crypto.java`, `KeyStoreManager.java` | AES-256-GCM, encoding, Keystore wrapping |
| Node client | `client/latchkey.mjs` | Dependency-free encrypted CLI |
| Discovery generator | `scripts/build-discovery.mjs` | Deterministic site and toolbox generation |
| Build | `scripts/build-apk-nogradle.sh` | aapt2 + javac + D8 + zipalign + apksigner |
| Tests | `tests/selftest.mjs`, `tests/btproxy.mjs`, `tests/BtFramesTest.java` | Crypto, CLI, site sync, frames, and proxy round trips |

See `docs/PROTOCOL.md` for the full wire format and operation list.

## Security model

- Loopback server binds only to `127.0.0.1`; the optional LAN listener is off until enabled.
- `/rpc` uses AES-256-GCM with AAD `LATCHKEY/1` for legacy clients or `LATCHKEY/1|client:<clientId>` for paired clients.
- Pairing tokens are single-use, in-memory hashes only, and never logged. Pairing links and keys are sensitive.
- Client keys are wrapped by Android Keystore; credentials on the client are mode 0600.
- Requests carry a UUID and timestamp; timestamps outside ±5 minutes and replayed IDs are rejected.
- Discovery routes are loopback-only and contain no keys, tokens, credentials, logs, or file content.
- LAN and Bluetooth peers are authenticated with separate Keystore-wrapped keys; proxy recursion is blocked.
- All-files access does not grant root or access to other apps' private data.
- Immutable roots and protected-root rules govern destructive RPC operations.
- The app logs metadata, paths, counts, fingerprints, and status — never key bytes, file contents, or base64 payloads.
- Screenshots are allowed for UI review; the access key is masked by default and touch filtering protects against tapjacking.
- Uncaught exceptions are redacted and written to app-private `crash.log`; only a summary reaches the activity log.

## Build

No Gradle. From `/root/Latchkey`:

```sh
bash scripts/build-apk-nogradle.sh
```

The script generates the discovery site and toolbox, compiles with `javac -source 8 -target 8`, dexes with D8, packages, aligns, signs, and publishes to a fresh release directory with `INSTALL.txt` and `SHA256SUMS`.

Toolchain: JDK 17, copied `aapt2`/`r8.jar`, Android SDK 35 `android.jar`, zxing core jar, Node.js, and `zip`.

## Tests

```sh
cd /root/Latchkey
node tests/selftest.mjs
node tests/btproxy.mjs
```

The self-test covers AES-GCM round trips, Java/Node interop, Bluetooth frames, pairing-link parsing, per-client AAD, credentials mode, site/toolbox sync, RPC ping/list, CLI get/put, atomic download behavior, and source-level UI regressions. `btproxy.mjs` simulates chunked Bluetooth transfers and verifies SHA-256 equality. Two-phone QR/RFCOMM transfer still requires physical devices.

## Troubleshooting

| Symptom | Check |
|---|---|
| `cannot connect to 127.0.0.1:<port>` | Is the server started? Check the notification and ports `39401/39402/39408/39409/39410`. |
| `unauthorized` | Credentials were revoked or app data was cleared. Pair again from Home. |
| `PERMISSION_DENIED` or empty listing | All-files access is not granted or the path is unreadable. |
| Server stops when screen is off | Allow battery optimization exemption and check Samsung sleeping-app settings. |
| App will not install | Allow installs from the file manager or read the release `INSTALL.txt`. |
| Details looks sparse | Ensure the selected item is opened through the Files page, not a stale cached selection. |

## Design notes and limits

- Foreground service type is `specialUse` with subtype `local_loopback_file_bridge`.
- No `VpnService`, adb socket, Shizuku, or root.
- Request bodies are capped at 8 MiB; reads/writes are chunked. Bluetooth defaults to 1 MiB chunks with a 4 MiB maximum.
- Protected roots require `force=true` for destructive operations. Copy/move into the source tree is rejected.
- Symlinks are reported but not followed during recursive search or delete.
- Archive viewing, search in the explorer, own-trash restore, and document/PDF viewing are intentionally absent.
- The release is signed with the local debug key. Use a dedicated release key before public distribution; changing keys requires uninstall and pairing migration.

## History

Per-build details are in `VERSIONS.md`; design decisions are in `docs/DECISIONS.md`. Major milestones:

- **1.x** — loopback bridge, per-client pairing, activity log, notification actions.
- **2.0–2.2** — TLS LAN peers, Bluetooth pairing/RPC, agent bootstrap and toolbox.
- **2.3–2.4** — five-route discovery surface, crash capture, larger Bluetooth budgets.
- **2.5** — Sojourner-derived removable-storage discovery and explorer fixes.
- **2.6–2.8** — page restructuring, accordions, pairing/status UI, dual color pickers, separate Styles card.
- **2.8.3** — Sojourner explorer catch-up: conflict dialog, rail reset, adaptive layout, hidden files, sort, grid/thumbnails.
- **2.8.4–2.8.5** — explorer UI refinements and File Manager+-style Details fields.
