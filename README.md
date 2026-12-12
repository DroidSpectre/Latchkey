# LatchKey

**A keyed door to your Android device.**

**For phone owners running an AI assistant on the device:** your assistant
(OpenCode, Termux agents, and similar) often lives in a sandbox that can't see
all of your storage. LatchKey is a small Android app you install and start —
it gives that assistant a safe, encrypted view of the *same* files you see in
your file manager, over `127.0.0.1` only. No root, no ADB, no Shizuku, nothing
exposed to your network unless you explicitly enable it.

**New here?** Install the APK (below), grant All-files access, tap
**Start server** → **Pair assistant**, then run the three bootstrap commands.
That's the whole setup — no developer tools needed.

**New here? Start with [`README-ELI5.md`](README-ELI5.md)** — the plain-words version (no jargon). This README is the technical overview; the full car-manual treatment of every subsystem is [`docs/TECHNICAL-MANUAL.md`](docs/TECHNICAL-MANUAL.md) (PDF alongside it).

![Version](https://img.shields.io/badge/version-2.12.51%2B125-blue) ![License](https://img.shields.io/badge/license-Apache--2.0-green)

> **Current release:** [`v2.12.51+125`](https://github.com/DroidSpectre/LatchKey/releases/tag/v2.12.51%2B125)
> — download `Latchkey-v2.12.51+125.apk` from Releases, verify with `SHA256SUMS`, then follow
> [Quick start](#quick-start).

The app has four pages: **Home**, **Security**, **Audit**, and **Settings**.

## Why use it

- Your agent can list, read, write, search, hash, move, and verify files as the user sees them.
- Nothing is exposed to the public network by default: the API binds only to `127.0.0.1`.
- Each assistant gets its own revocable key; pairing links expire in 120 seconds and are single-use.
- A fresh agent needs no preinstalled client: the app serves a discovery site, a public `client-kit.zip`, and a paired full toolbox.
- Optional TLS LAN and Bluetooth transports let the same agent reach paired phones, still through loopback proxies.
- Per-client policies (`Full`, `Read only`, `No delete`, `No proxy`) and peer capabilities (`All`, `Read only`, `Read + write`) bound what each identity may do.

## Status

- Version: **2.12.51** (`versionCode=125`)
- Download: GitHub Release `v2.12.51+125` — `Latchkey-v2.12.51+125.apk` and `Latchkey-v2.12.51+125-source.tar.gz` (SHA-256 in the Release `SHA256SUMS`; verify before install)
- Verified with `sha256sum -c SHA256SUMS` and `node scripts/verify-release.mjs <release-dir>`; APK signed with the release key (`CN=Latchkey Release`), release artifacts signed with Ed25519 (`docs/release-public-key.pem`).
- Versioning: `versionCode` is the global build number and must increase for every published APK; the build script refuses a reused code. See [`VERSIONS.md`](VERSIONS.md).
- Works on Android 8+ (API 26+); tested on current Samsung phones — any device that can grant All-files access should work.

> **Warning — rejected external builds:** `1.2.3-grok+19` and `1.3.0-C+20` found in older
> archives are **not** part of this ledger and must not be installed (see `VERSIONS.md` →
> "Rejected external builds"). The canonical `v1.3.0+20` is signed with the original debug key.

(Maintainers: version bumps sync `next-version.properties` +
`AndroidManifest.xml` + `ServerRuntime.VERSION`; builds are immutable.
Details in [`VERSIONS.md`](VERSIONS.md) and the Developer section below.)

## What it does

### Agent file API

The foreground service runs a raw loopback HTTP server on the first free port among
`39401`, `39402`, `39408`, `39409`, and `39410`.

Authenticated RPC commands include:

- `ping`, `info`, `health`
- `list`, `stat`, `search`
- `read`, `write`
- `mkdir`, `copy`, `move`, `delete`
- `hash` for on-device SHA-256 verification
- `logs` for the persistent activity log
- `logs-verify` for the tamper-evident log hash chain
- `open` / file-provider read for target viewers (e.g. opening a photo in the user's gallery app)

Requests and responses use AES-256-GCM with a 12-byte nonce and 16-byte tag. Replay
protection uses request IDs and timestamps; timestamps outside ±5 minutes and replayed
IDs are rejected.

### Pairing and trust

1. Tap **Start server**.
2. Tap **Pair assistant**; the app creates a `latchkey://pair?...` link and copies it as a sensitive clip.
3. The client runs `pair --clipboard`, exchanging the one-time token for a per-client key.
4. The key is stored in Android Keystore and independently in `~/.config/latchkey/credentials.json` (mode 0600).

The link is valid for 120 seconds, single-use, never logged, and carries the app certificate
fingerprint. Five bad attempts lock pairing for 60 seconds. Pairing can be explicitly opened
or closed from Home; closing it invalidates any active link and makes `POST /pair` return
`PAIR_CLOSED`. Each client has a policy — `Full`, `Read only`, `No delete`, or `No proxy` —
editable on Security; existing clients remain `Full`. Clients can be revoked individually or
all at once; the CLI reuses a stable client identity so re-pairing rotates a key instead of
creating duplicates.

Release directories include `RELEASE.sig`, an Ed25519 signature over the canonical
`SHA256SUMS` manifest. Verify with
`node scripts/verify-release.mjs <release-dir>` (public key in `docs/release-public-key.pem`).

### Peer transports

- **LAN:** opt-in TLS 1.2+ listener on `39403–39407`, QR or six-digit pairing, pinned certificate, ECDH P-256 + HKDF-SHA256 per-peer keys. Route with `--peer <id>`.
- **Bluetooth:** secure RFCOMM pairing, address-bound per-client keys, notification/dialog approval, and outbound peer RPC. Route with `--bt-peer <id>`.
- Both transports are loopback-only from the agent's perspective; proxy recursion is blocked. Each peer has capabilities (`All`, `Read only`, `Read + write`) shown in its card; existing peers migrate to `All` so behavior does not change.
- Bluetooth peer status is probed on demand with single-flight deduplication, a global in-flight cap, and a short failure TTL. The 1-second UI ticker never probes peers. Probe budget is 5 s (raised from 2.5 s in `2.12.22` after cold-start probes measured ~4.2 s).

### Agent bootstrap

The app serves five loopback routes:

| Route | Purpose |
|---|---|
| `GET /` | HTML discovery guide; `?format=md` and `?format=json` variants |
| `GET /client-kit.zip` | Public starter kit: client, adapter, agent guide (no pairing needed) |
| `POST /rpc` op `toolbox` | Full paired archive (build guides, GitHub toolkit, skills) — direct GET refused |
| `GET /health` | Plaintext reachability and discovery metadata |
| `POST /pair` | One-time token exchange |
| `POST /rpc` | Encrypted file and control operations |

No route contains a token, key, credential, or file content. Shared-storage copies of the
site (`index.html`, `info.md`, `info.json`, `client-kit.zip`, `pairing.json`) are published under
`/sdcard/Download/Latchkey/` on the device.

## Quick start

### 1. Install the APK

1. Download `Latchkey-v2.12.51+125.apk` from the [v2.12.51+125 Release](https://github.com/DroidSpectre/LatchKey/releases/tag/v2.12.51%2B125) and verify:

   ```sh
   sha256sum -c SHA256SUMS
   ```

2. Copy the APK to the phone and tap it in the file manager (allow installs from that source if prompted).
3. Open **LatchKey**.

### 2. Grant access and start the server

1. In **Settings → Access & permissions**, tap **Grant** and enable **Allow access to manage all files**. Battery optimization and notifications are optional but recommended.
2. On **Home**, tap **Start server**. The status should say **Listening on loopback**.

### 3. Pair the agent (proot shell on the same phone)

1. Tap **Pair assistant** — the link is valid for two minutes.
2. Bootstrap the client from the app itself and pair:

   ```sh
   curl -fsS http://127.0.0.1:39401/client-kit.zip -o /tmp/client-kit.zip
   unzip -q /tmp/client-kit.zip -d "$HOME"
   node "$HOME/latchkey-client-kit/client/latchkey.mjs" pair --clipboard
   ```

3. Verify:

   ```sh
   node "$HOME/latchkey-client-kit/client/latchkey.mjs" health
   node "$HOME/latchkey-client-kit/client/latchkey.mjs" ping
   node "$HOME/latchkey-client-kit/client/latchkey.mjs" info
   node "$HOME/latchkey-client-kit/client/latchkey.mjs" toolbox -o /tmp/toolbox.zip
   ```

Later commands load the saved credential automatically (stored at
`~/.config/latchkey/credentials.json`, mode 0600). No key needs to be pasted again.
Each UTC day derives a session key from that credential (24 h window,
transparent refresh) — tab-outs and app restarts need no re-pairing.

## Client quick start

From a clone of this repository, the client is `client/latchkey.mjs`; a wrapper is at `bin/latchkey`.

```sh
git clone https://github.com/DroidSpectre/LatchKey.git
cd LatchKey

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
Legacy-key fallback works via `--key`, `LATCHKEY_KEY`, or `--key-file` (see [`docs/PROTOCOL.md`](docs/PROTOCOL.md)).

### MCP adapter

`node client/latchkey.mjs mcp-serve` exposes a read-only MCP tool surface over stdio.
`mcp-serve --tools all` also exposes write/delete tools, subject to the paired client's
server-side policy. It uses the same credentials and RPC layer as the CLI; see [`docs/MCP.md`](docs/MCP.md).

### Full diagnostic

The Audit page has a **Full diagnostic** card with a red/yellow/green indicator. It runs the
in-app check matrix and exports standalone JSON/Markdown reports to
`/sdcard/Download/Latchkey/diagnostics/` on the device.

The agent-side half is bundled in `toolbox.zip` under `diagnostics/`:

```sh
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --list
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --out ./diagnostics --merge-inapp
```

It runs every selftest checkpoint, btproxy, doctor, MCP, and release-signature verification.
Reports contain no tokens, keys, credentials, file contents, or base64 payloads. See
`diagnostics/report-schema.md` in the toolbox and [`diagnostics/README.md`](diagnostics/README.md).

Bluetooth pairing errors, probe floods, decrypt failures, and file-open behavior are
documented in [`docs/BLUETOOTH_DIAGNOSTICS.md`](docs/BLUETOOTH_DIAGNOSTICS.md).

### GitHub toolkit (using GitHub as an agent)

LatchKey bundles a GitHub operating toolkit so an agent can work with *your*
GitHub safely instead of improvising credentials and pushes:

- [`docs/github-toolkit/README.md`](docs/github-toolkit/README.md) — index and TL;DR gates
- [`docs/github-toolkit/01-agent-model.md`](docs/github-toolkit/01-agent-model.md) — the three surfaces (SSH git, `gh`/API, MCP/Actions) and trust boundaries
- [`docs/github-toolkit/02-what-you-provide.md`](docs/github-toolkit/02-what-you-provide.md) — what you supply (public-key registration, browser approvals, `APPROVE`) and what you must never supply (passwords/tokens/private keys in chat)
- [`docs/github-toolkit/03-ssh-keys.md`](docs/github-toolkit/03-ssh-keys.md) — agent generates the keypair, you register only `.pub`, fingerprint verification, rotation
- [`docs/github-toolkit/04-using-ssh-and-gh.md`](docs/github-toolkit/04-using-ssh-and-gh.md) — daily SSH/`gh` recipes, scopes, identity
- [`docs/github-toolkit/05-daily-workflows.md`](docs/github-toolkit/05-daily-workflows.md) — PR flow, stale-repo refresh, tagging/releases, GitHub MCP, Actions agent
- [`docs/github-toolkit/06-security-and-emergencies.md`](docs/github-toolkit/06-security-and-emergencies.md) — protection/push-protection setup, leaked-secret response, recovery
- [`docs/github-toolkit/07-troubleshooting.md`](docs/github-toolkit/07-troubleshooting.md) — symptom → cause → fix

It also ships in `toolbox.zip` under `github-toolkit/` (checksummed in
`SHA256SUMS`), so a fresh agent gets it with the client and no pre-install.

### Bundled skill: `github-guardrails` v3.2

[`docs/github-toolkit/skill/github-guardrails/`](docs/github-toolkit/skill/github-guardrails/SKILL.md)
(+ project copy at [`.opencode/skills/github-guardrails/`](.opencode/skills/github-guardrails/SKILL.md))
encodes the push gates: fresh fetch + recorded SHA (lease), secret scan,
this-session tests, and an explicit human `APPROVE` before any remote write —
bare `git push --force` is forbidden. Install and use instructions:
[`docs/github-toolkit/skill/INSTALL-AND-USE.md`](docs/github-toolkit/skill/INSTALL-AND-USE.md)
(copy to `~/.opencode/skills/` or `.opencode/skills/`, restart OpenCode,
verify with `opencode debug skill`). The read-only checker ships as
`scripts/pre-push-check.sh`; run its fixture suite with
`scripts/selftest-guardrail.sh` after any checker edit.

## App pages

| Page | Purpose |
|---|---|
| Home | Start/stop server, Pair assistant, LAN pairing, Bluetooth pairing and paired-phone summary, status |
| Security | Paired clients, legacy access key, Bluetooth peers, LAN pairs |
| Audit | Activity log, recent events, server statistics, About, Full diagnostic |
| Settings | Access & permissions, network information, navigation layout, Colors, Styles |

Home and Security use page-level scrolling; Audit and Settings use component-level scrolling.

## Components

| Piece | Path | Purpose |
|---|---|---|
| Android UI | `MainActivity.java` | Four pages, tabs/drawer, app bar, accordions, themes/styles |
| Foreground service | `LatchkeyService.java` | Keeps the loopback server alive |
| RPC server | `RpcServer.java` | Loopback HTTP, port rotation, five-route discovery surface |
| RPC dispatch | `RpcHandler.java` | Decrypt, timestamp/replay checks, dispatch, encrypt |
| File operations | `FileApi.java` | list/stat/hash/read/write/mkdir/delete/move/copy/search |
| Pairing | `PairingManager.java`, `PairStore.java` | One-time tokens and revocable per-client keys |
| LAN | `LanServer.java`, `LanPairingManager.java`, `LanStore.java` | TLS listener, QR pairing, peer keys |
| Bluetooth | `BluetoothRpcServer.java`, `BluetoothClient.java`, `BtProxy.java`, `PeerStatus.java` | Secure RFCOMM pairing, loopback proxy, cached status |
| Event log | `EventLog.java` | Persistent activity log and `logs` RPC |
| Crypto | `Crypto.java`, `KeyStoreManager.java` | AES-256-GCM, encoding, Keystore wrapping |
| Node client | `client/latchkey.mjs` | Dependency-free encrypted CLI |
| GitHub toolkit | `docs/github-toolkit/` | Agent GitHub operating model (SSH/`gh`/MCP/Actions, emergencies) |
| GitHub guardrails skill | `docs/github-toolkit/skill/github-guardrails/` (also `.opencode/skills/`) | Bundled v3.2 push gates, recipes, pre-push checker + self-test |
| Discovery generator | `scripts/build-discovery.mjs` | Deterministic site and toolbox generation |
| Build | `scripts/build-apk-nogradle.sh` | aapt2 + javac + D8 + zipalign + apksigner |
| Tests | `tests/selftest.mjs`, `tests/btproxy.mjs`, `tests/BtFramesTest.java` | Crypto, CLI, site sync, frames, and proxy round trips |

See [`docs/PROTOCOL.md`](docs/PROTOCOL.md) for the full wire format and operation list,
[`SECURITY.md`](SECURITY.md) for the threat model and hardening notes, and
[`docs/github-toolkit/README.md`](docs/github-toolkit/README.md) for using GitHub as an agent.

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

## For developers: building from source

No Gradle (inspectable, offline pipeline). From a checkout:

```sh
git clone https://github.com/DroidSpectre/LatchKey.git
cd LatchKey
bash scripts/build-apk-nogradle.sh
```

A project-agnostic reusable pipeline lives in [`docs/build-pipeline/`](docs/build-pipeline/README.md) (`build-apk.sh` + `build.json` + `fetch-tools.sh`; LatchKey/Sojourner/BionicShell are worked examples, tools are fetched, never bundled). The script generates the discovery site and toolbox (`scripts/build-discovery.mjs`), compiles
with `javac -source 8 -target 8`, dexes with D8, packages, aligns, signs, and publishes to a
fresh release directory with `INSTALL.txt` and `SHA256SUMS`.

Toolchain (override via environment variables):

| Variable | Default | Purpose |
|---|---|---|
| `JAVA_HOME` | JDK 17 (`/usr/lib/jvm/java-17-openjdk-arm64`) | `javac`/`java` |
| `AAPT2` | `tools/aapt2` (Android SDK build-tools) | Resource compile/link |
| `R8JAR` | `tools/r8.jar` (Android SDK) | D8 dexing |
| `ANDROID_JAR` | SDK `platforms/android-35/android.jar` | Compile classpath |
| `ZXING_JAR` | `libs/core-3.5.3.jar` (vendored, Apache-2.0) | QR pairing |

`aapt2`/`r8.jar` are **not** committed; install the Android SDK build-tools and point
`AAPT2`/`R8JAR` at them, or drop copies in `tools/`. The debug signing key is
**local-only and gitignored** — create your own with `keytool` and never commit it
(`KS`/`KS_PASS`/`KS_ALIAS` in `scripts/build-apk-nogradle.sh`; choose your own
password, do not publish it). Node.js 18+ and `zip` are required on the host.

On-device publish target defaults to `/sdcard/Download/Latchkey/` when present; the APK is
always left in `build/nogradle/`.

## For developers: tests

```sh
node tests/selftest.mjs
node tests/btproxy.mjs
```

The self-test covers AES-GCM round trips, Java/Node interop, Bluetooth frames, pairing-link
parsing, per-client AAD, credentials mode, site/toolbox sync, RPC ping/list, CLI get/put,
atomic download behavior, and source-level UI regressions. `btproxy.mjs` simulates chunked
Bluetooth transfers and verifies SHA-256 equality. Two-phone QR/RFCOMM transfer still requires
physical devices.

## Troubleshooting

| Symptom | Check |
|---|---|
| `cannot connect to 127.0.0.1:39401` | Is the server started? Is the notification visible? |
| `unauthorized` | Credentials were revoked or app data was cleared. Tap **Pair assistant** and run `pair --clipboard` again. For a legacy key, copy it again. |
| `PERMISSION_DENIED` / empty listing | All files access is not granted, or the path is not readable. |
| Server stops when screen is off | Allow the app to ignore battery optimization; Samsung may also have sleeping-app controls. |
| App won't install | Allow installs from the file manager, or use the release folder's `INSTALL.txt`. Verify the APK signature matches the expected debug cert before updating in place. |
| Server error on start | Port in use or Keystore failure. Read the status card and logcat if available. |
| GitHub push rejected / `Permission denied (publickey)` | SSH key not registered, wrong `IdentityFile`, or branch protection | See [`docs/github-toolkit/07-troubleshooting.md`](docs/github-toolkit/07-troubleshooting.md) and load the `github-guardrails` skill before retrying |

## Design notes

- `specialUse` foreground service type was chosen because Android 15 imposes time limits on `dataSync`. The subtype is `local_loopback_file_bridge`.
- The app does not use `VpnService`, a local socket via adb, or Shizuku. It is a plain app plus a loopback HTTP server.
- Request bodies are capped at 8 MiB; read responses are capped at 4 MiB per chunk by default. The client chunks reads and writes.
- Protected roots (`/`, `/sdcard`, `/data`, `/system`, etc.) require `force=true` to delete. Copy and move reject a destination inside the source.
- Symlinks are reported but not followed during recursive search or delete.

## License

Apache License 2.0 — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
Copyright 2026 Droid Spectre and LatchKey contributors. The `NOTICE`
carries the required citation, the human-contribution statement, and
the AI-assistance disclosure (OpenCode / Zen / OpenRouter free-route
models, under human direction and approval). The vendored
`libs/core-3.5.3.jar` (ZXing) is also Apache-2.0; see
`libs/ZXING-NOTICE.txt`. You may reuse, modify, and redistribute —
including in closed derivatives — provided you keep the copyright,
license, and `NOTICE` attribution and note your changes (Apache-2.0 §4).
