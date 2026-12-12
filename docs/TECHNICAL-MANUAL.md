# LatchKey Technical Manual

## A keyed door to your Android device: encrypted, policy-bound file access for on-device AI assistants

**Version baseline:** 2.12.52+126 (`versionCode` 126)
**Repository:** https://github.com/DroidSpectre/LatchKey
**License:** Apache License 2.0

---

## Front matter

### Title and purpose

This manual describes LatchKey as built and verified at version 2.12.52+126: what the system is, how each subsystem works, how it is secured, how it is built and released, and what its known limits are. It is the car-manual counterpart to the short technical `README.md` (developer overview) and `README-ELI5.md` (plain-words guide): where the README tells a builder how to start, this manual tells a reader how the whole machine fits together and why.

### Writer and publication information

- **Project author:** Droid Spectre (GitHub: `DroidSpectre/LatchKey`)
- **Assistant:** Muse Spark (model identifier `opencode/muse-ember-1.1-free`), operating through OpenCode, single-agent native execution
- **Contributions model:** ideas, guiding observations, feedback, manual on-device testing, UI/layout/content direction, hardware and service decisions, and design choices by the author; implementation, verification, and documentation drafting by the assistant under the author's direction (see Methodology)
- **Baseline commit:** `bb9a400` — "feat: diagnostics honesty (raw-socket health probe, D-04 probe recording); README/SECURITY current; local v2.12.52+126"
- **Access and verification date:** December 12, 2026. Every external URL in the Bibliography was fetched and returned HTTP 200 on this date (see Verification notes).
- **License:** Apache License 2.0. Permissive reuse, including closed derivatives, with mandatory copyright, LICENSE, and NOTICE citation. AI systems are not copyright authors.

### Methodology

The manual was produced by the same disciplined process used to build the software it describes:

1. **Single-agent native execution.** No subagents were used at any stage (standing author constraint). All research, drafting, verification, and conversion were performed directly.
2. **Root cause before fixes (Micro-Debug).** Every substantive claim in this manual about *why* a component behaves as it does was traced to code, logs, or a controlled experiment — never to assumption. The LAN TLS history (Chapter 7) is the worked example: four hypotheses raised and falsified on hardware (builds 119–124) before the software-key experiment (125) isolated the true variable.
3. **Evidence before claims (verification-before-completion).** Statements about shipped behavior cite this-session command output: test suites (`tests/selftest.mjs`, `tests/btproxy.mjs`), release verification (`scripts/verify-release.mjs`), on-device diagnostics from both phones, and live network probes (OpenSSL, curl).
4. **Hermetic grading of sources.** Bibliography entries were selected by primary-source preference (official specifications and project documentation first, maintained FOSS and standards guidance second, marketplace research last and labeled as such), then live-checked.

### How to read this manual

- **Builders** should start at Chapters 1–3, then 15–17 (build, signing, distribution).
- **Operators** (phone owners running an assistant) should start at Chapters 4–8 and 20 (operation, limits, troubleshooting).
- **Reviewers** should read Chapters 6–8 (cryptography and transports), Chapter 18 (Guardrails), and the Bibliography.
- Chapter-end **Verification status** lines distinguish three states throughout: *implemented and device-verified*, *implemented (code + tests, limited hardware evidence)*, and *deferred/planned*. Nothing deferred is described as shipped.

### Conventions

- Code references use `path:line` form against the baseline commit.
- "Assistant" means the on-device AI agent (for example OpenCode with a shell), not a cloud service.
- "Peer" means a second phone paired over LAN or Bluetooth.
- Version stamps appear as `versionName+versionCode`, for example `2.12.52+126`.

---

## Introduction: why LatchKey exists

Modern phones are competent computers whose files an on-device AI assistant often cannot see: sandboxing, scoped storage, and per-app permissions fence the assistant away from the very documents, downloads, and projects it is asked to help with. The usual escapes — rooting, ADB, Shizuku, or bespoke per-app bridges — are powerful, fragile, or both.

LatchKey takes a narrower, more durable position: a small foreground-service app that listens **only on the loopback interface by default**, speaks an **encrypted, authenticated RPC envelope**, and exposes a **policy-bound file API** to explicitly paired assistants. The owner pairs each assistant once (120-second single-use link), can revoke each key independently, and can watch every action in a tamper-evident log. Optional LAN and Bluetooth transports extend the same envelope to a second paired phone — still through the owner's device as the trust root.

The design bet, validated across builds 107–126, is that *local trust with strong cryptography and honest diagnostics* beats network exposure: no default LAN listener, no cleartext fallback, no silent failures. When something is broken, the diagnostic says so (Chapter 13); when a hypothesis is wrong, the build log says that too (Chapter 7).

---

## Chapter 1. Umbrella product summary

LatchKey is an Android application (Java, no Gradle) plus a self-hosting distribution system. One APK contains: an encrypted loopback RPC server; a pairing and policy engine; a LAN TLS transport with QR pairing; a Bluetooth RFCOMM transport; a tamper-evident log; two diagnostic suites (in-app, 39 checks; CLI, 25 checks); a four-page UI with three theme styles; and a discovery site that serves its own client tooling. The paired `toolbox.zip` additionally bundles the Node CLI client, an MCP adapter, the full diagnostic suite, a reusable no-Gradle build pipeline, the GitHub Guardrails skill, and the Micro-Powers skill modules — so an agent that pairs once receives everything needed to operate, diagnose, and even rebuild the system.

Scale at baseline: 49 Java classes, ~20,800 lines across Java/client/scripts/tests, 32 client commands, 26 RPC operations, 39 in-app diagnostic checks, three transports (loopback, LAN, Bluetooth).

**Verification status:** implemented and device-verified (Samsung SM-S166V, Android 16, both phones on 126 reported in-app GREEN 39/39 on 2026-12-12).

## Chapter 2. System architecture at a glance

```
Assistant (CLI/MCP) ──loopback 39401──▶ ┌──────────────────────────────┐
                                        │ LatchKey foreground service  │
Phone B ──LAN TLS 39403 (SPKI pin)───▶  │ RpcServer → RpcHandler       │
Phone B ──Bluetooth RFCOMM (proxy)───▶  │   → FileApi (policy-gated)   │
                                        │ EventLog (hash-chained)      │
                                        │ Diagnostics (39 checks)      │
                                        └──────────────┬───────────────┘
                                                       ▼
                                        Shared storage / app files /
                                        removable volumes
```

- **Trust root:** the owner's phone (`LatchkeyService` foreground service, `ServerRuntime`).
- **Transports:** loopback HTTP (encrypted envelope over plaintext HTTP on 127.0.0.1), LAN TLS (39403, SPKI-pinned), Bluetooth RFCOMM (proxied through the owner device).
- **Envelope:** AES-256-GCM with per-client keys, day-session derivation, replay protection (Chapter 6).
- **Policy:** per-client policies and peer capabilities gate every operation (Chapter 5).
- **Observation:** hash-chained activity log (Chapter 12), diagnostics (Chapter 13).

**Verification status:** implemented and device-verified (both phones, 2026-12-12).

## Chapter 3. The Android application and foreground service

`LatchkeyApplication` (process entry), `LatchkeyService` (foreground service), `ServerRuntime` (process-wide state), `RpcServer` (loopback listener).

**Lifecycle.** Tapping **Start server** starts the foreground service, which loads the wrapped access key, binds the loopback listener, enables LAN (if configured) and Bluetooth sharing, and runs a background startup self-probe against its own LAN listener. **Stop** tears the listeners down in reverse order. The service coordinates LAN candidate selection (wlan0 IPv4 private address), Bluetooth RFCOMM listening, and peer-status refresh without blocking the UI thread.

**Port selection.** The loopback server binds the first free port from `ServerRuntime.LOOPBACK_PORTS = {39401, 39402, 39408, 39409, 39410}` (`ServerRuntime.java:8`, `PORT = 39401` at line 7). Clients discover the port via `/health` and the discovery document; the CLI auto-discovers. LAN binds the selected candidate address on port 39403 (`LanNetwork.LAN_PORT`).

**Resilience.** Battery-optimization exemption and notification permission are first-class diagnostic checks (Chapter 13) because Android will otherwise kill a long-lived foreground service on aggressive OEM battery managers. Interface switches trigger LAN retry with backoff rather than failure.

**Verification status:** implemented and device-verified (service uptime, port rotation, and startup probe observed in exported logs on both phones, 2026-12-12).

## Chapter 4. Loopback encrypted RPC

`RpcServer` (HTTP listener + five-route dispatch), `RpcHandler` (decrypt → policy → dispatch → encrypt), `Crypto` (AES-GCM envelope), `Json` (minimal JSON helpers).

**Routes.** `GET /` (discovery site; `?format=md|json` variants), `GET /client-kit.zip` (public starter kit, no pairing needed), `GET /health` (plaintext JSON status), `POST /pair` (plaintext token exchange, 120-second single-use), `POST /rpc` (encrypted operations). Direct `GET /toolbox.zip` is refused (403); the full toolbox is fetched only as the encrypted `toolbox` RPC operation after pairing (Chapter 11).

**Envelope.** Each RPC body is an AES-256-GCM ciphertext under the caller's key (identity key, or day-session key derived per Chapter 6) with AAD bound to the operation context. Wrong-key and wrong-AAD decryptions fail closed; the in-app diagnostic includes a wrong-AAD rejection check (Chapter 13). Replay protection combines timestamps with a seen-request cache; `RpcHandler` rejects stale or replayed frames before dispatch.

**Dispatch.** Twenty-six operations: file ops (`list`, `stat`, `read`, `write`, `mkdir`, `move`, `copy`, `delete`, `find`, `search`, `hash`), control (`ping`, `info`, `health`, `toolbox`), log ops (`logs`, `logs-clear`, `logs-verify`), and proxy ops (`lan-list`, `lan-status`, `lan-rpc`, `lan-revoke`, `bt-list`, `bt-status`, `bt-rpc`, `bt-revoke`). Remote (LAN/BT-originated) requests may not invoke proxy-management ops — a peer cannot reconfigure the coordinator that hosts it (`RpcHandler.java:245-249`).

**Loopback posture.** Loopback carries no TLS by design: the threat model treats same-device processes as the user's own, and the envelope provides confidentiality and authenticity against other local apps that lack the key. LAN adds TLS *plus* the envelope (Chapters 5, 7).

**Verification status:** implemented and device-verified (ping/info/hash round trips over loopback and both peer transports, 2026-12-12).

## Chapter 5. Pairing, identity, and policy

`PairingManager` (token lifecycle), `PairStore` (per-client key/policy storage), `PairManager` (UI-facing pairing), `KeyStoreManager` (wrapped key material).

**Loopback pairing.** **Pair assistant** mints a `latchkey://pair?…` link carrying a 120-second single-use token (`PairingManager.TOKEN_TTL_MS = 120000`), host identity, and expiry. The client exchanges the token at `POST /pair` for a long-lived per-client key; five failed exchanges lock pairing for 60 seconds (`MAX_FAILURES = 5`). The client persists credentials in `~/.config/latchkey/credentials.json` at mode 0600 — never in the repo, never in chat.

**Policies.** Each client carries one policy — `Full`, `Read only`, `No delete`, or `No proxy` — enforced server-side at dispatch, not client-side by convention. Revocation is per-client: removing one assistant never disturbs others or the legacy key.

**Legacy compatibility.** The original app key (`key.legacy` diagnostic) still authenticates older clients; new pairings use per-client keys. Key material is wrapped by an AndroidKeyStore key (`key.keystore` diagnostic); if wrapping is unavailable the app falls back to a session-scoped key loudly rather than silently weakening (Chapter 6).

**Verification status:** implemented and device-verified (pair → ping → revoke cycles on both phones; 2 full-policy clients on the dev device at baseline).

## Chapter 6. Cryptography and session keys

`Crypto` (envelope primitives), `KeyStoreManager` (wrapped storage), `SessionKeys` (day-session derivation).

**Envelope primitives.** AES-256-GCM with a 12-byte nonce and 128-bit tag (`Crypto.NONCE_BYTES = 12`, `TAG_BITS = 128`, AAD `LATCHKEY/1`). Every RPC payload is encrypted under the caller's key; tampering fails tag verification.

**Wrapped storage.** The legacy access key and per-client keys are wrapped by AndroidKeyStore keys. The wrapper exists so plaintext keys never rest in app storage; if the Keystore is unavailable the app degrades to a session-scoped key and says so in diagnostics (`key.keystore` WARN/FAIL), never silently continuing with weaker material.

**Day sessions (build 114).** Identity proves *who*; session keys prove *this connection, recently*. `deriveSessionKey` runs HKDF-SHA256 (`LATCHKEY/SESSION/1|<scope>` info string) over the identity key into a 24-hour UTC-window session key (`SessionKeys.java:44`; client mirror at `client/latchkey.mjs:91-94`). The server accepts the current and previous window (grace for clock skew at window boundaries), then falls back to the identity key for legacy clients. The client retries once transparently with a fresh window (single-flight), so the 24-hour rotation is invisible in normal use — new users tapping between tabs no longer storm re-pairing.

**Verification status:** implemented and device-verified (session ping/info immediately after the 123→124, 124→125, and 125→126 upgrades, with no re-pairing).

## Chapter 7. LAN TLS transport and QR pairing — the long debug

`LanTls` (contexts, pinning, staged connect logging), `LanIdentity` (ECDH + TLS identities), `LanServer` (listener + staged handler logging), `LanPairingManager` (QR offers/claims), `LanNetwork` (interface candidates, port 39403), `LanQrPayload`, `LanTlsProbe` (self-handshake), `LanProxy`, `LanHttp`, `LanStore`.

**Pairing flow.** The host shows a QR payload (`LanQrPayload`): address, ephemeral ECDH offer, SPKI fingerprint pin, 120-second expiry (`OFFER_TTL_MS = 120000`, `MAX_OFFERS = 4`). The guest claims over TLS, completes ECDH, and presents the offer token; approval is explicit on the host. Per-source-IP claim limiting (5 failures → 60 s lockout, `IP_MAX_FAILURES`/`IP_LOCKOUT_MS`) blunts online guessing. Established peers are stored (`LanStore`) with capability masks (Chapter 9) and reached via `LanProxy`.

**The long debug (builds 118–125) — read this before touching LAN.** LAN TLS worked on paper from 2.0.0+21 but had never completed a handshake on hardware: the server accepted TCP, then sent `fatal decode_error` after every valid ClientHello and never a ServerHello. The staged investigation falsified, in order: the custom key-manager (119, platform factory — identical abort); "the key cannot sign" (120, sign-probe PASS: `signed 71B sha256withECDSA verify=true`); the generic `"TLS"` context (121, `TLSv1.2` pin — identical abort); cert shape (122, regenerate — neutral, and it introduced per-load fingerprint churn because backdated certs always fell before the calendar cutoff gate). Network path, ClientHello bytes, and cert validity were all proven sound; truncated/junk probes received *correct* alerts, isolating the abort to valid hellos.

**Root cause and fix (125).** The AndroidKeyStore-backed EC key in the Conscrypt server-signing path. Build 125 generates a **software** EC P-256 keypair (default provider), hand-builds a DER self-signed cert (SAN `127.0.0.1`/`localhost`, EKU serverAuth, KU digitalSignature — builder APIs absent from the android-35 stub), persists the private key Keystore-wrapped under a dedicated KEK (`latchkey_lan_tls_kek_v1`, AAD `LATCHKEY/LAN/TLS/1`) mirroring the ECDH identity storage, and serves TLS via an in-memory PKCS12 store + platform `KeyManagerFactory` (`LanTls.serverContext()`). One variable changed; the `"TLS"` context was retained (121 had falsified the pin). Fingerprints are now stable across loads.

**Verification status:** implemented and device-verified — OpenSSL TLS 1.2 and 1.3 handshakes complete (cert presented, ECDSA, X25519 temp key), curl receives HTTP 404 JSON over TLS, startup probe `handshake ok`, QR pairing completed **both directions** on 2026-12-12 (`paired-in` + `paired-out`, TLS 1.3, peer ping/info over LAN). The 1.3.1 plaintext design (port 39402) remains the historical reference and documented fallback architecture.

## Chapter 8. Bluetooth RFCOMM transport

`BluetoothRpcServer` (RFCOMM listener), `BluetoothClient` (outbound RPC), `BluetoothPairing` + `BtPairingReceiver` (link-layer pairing), `BtFrames` (wire framing), `BtPeerStore` (peer keys), `BtBindingStore` (device binding), `BtProxy` (loopback proxy ops `bt-list/status/rpc/revoke`).

**Model.** Bluetooth is a *transport*, not a second trust system: pairing binds a device (address + stored peer key + clientId), after which the same encrypted envelope rides RFCOMM framed by `BtFrames`. The loopback proxy (`BtProxy.handle`) lets a local assistant `ping`/`info`/`ls` a BT peer without managing sockets; large transfers chunk through `bt-rpc` (test payloads to ~5.2 MB verified in `tests/btproxy.mjs`).

**Status.** `bt-status` performs a live encrypted ping to the peer address (`BtProxy.handleStatus`); results feed `PeerStatus` (Chapter 9). The in-app diagnostic's `bluetooth.sharing` check reports whether the RFCOMM server is up.

**Verification status:** implemented and device-verified (pairing both ways, `--bt-peer ping` live, 5 MB-class transfers; one peer bound on each dev phone at baseline).

## Chapter 9. Peer capabilities and status probing

`PeerCaps` (capability masks), `PeerStatus` (cache + probing), `LanProxy` (LAN peer RPC).

**Capabilities.** Each peer carries a mask: `ALL` (31 at baseline — every capability), `READ`, or `READ + WRITE`. The `toolbox` operation is classified under READ (build 109) so read-only peers can fetch the paired kit but nothing more. Remote peers may not invoke proxy-management ops (Chapter 4). The diagnostic's `peer.caps` check fails on invalid masks (≤0 without ALL).

**Status cache.** `PeerStatus` caches per-peer `online`/`offline`/`unknown` with TTLs: LAN 300 s (`FRESH_MS`); BT online 300 s, failure 10 s (`BT_ONLINE_FRESH_MS`/`BT_FAILURE_FRESH_MS`); probe timeout 5 s (`PROBE_MS`); at most 4 probes in flight (`MAX_IN_FLIGHT`). `probeAsync` runs off-thread with waiter coalescing; synchronous `probe()` (used by diagnostics) now records its result (build 126) so freshness reflects measurement, not cache age.

**Verification status:** implemented and device-verified (`peer.lan … handshake=ok`, `bluetooth.status_cache 1/1 fresh` on both phones at 126).

## Chapter 10. File API and storage boundaries

`FileApi` (operations + path policy), `RemovablePaths`/`RemovableStore` (volume enumeration), `LatchkeyFileProvider` (open-via-provider for peers).

**Operations.** `list`, `stat`, `read` (offset/length/chunked), `write` (create/append/no-mkdirs), `mkdir`, `move`, `copy`, `delete`, `find` (name/glob/depth/hidden filters), `search`, `hash` (SHA-256 tree hashing on-device). Chunked reads/writes keep memory bounded for multi-megabyte files.

**Boundaries.** All paths canonicalize before checks. Protected roots (app-private data, system dirs) are immutable without explicit `force`; writes under `Android/data` are denied by policy (`fileapi.android_data` check: writeDeny=/data). Removable storage enumerates public volumes only. The manifest declares `android:usesCleartextTraffic="false"` explicitly (build 110, verified in the built manifest) with a legacy-storage exit note in `SECURITY.md`.

**Verification status:** implemented and device-verified (list/stat/hash/read/write round trips over loopback, LAN, and BT; protected-root and Android/data denies exercised by diagnostics).

## Chapter 11. Discovery site and two-archive distribution

`AgentAssets` (asset serving), `RpcServer` (routes), `scripts/build-discovery.mjs` (deterministic generation of site + both archives from canonical docs/client/powers trees).

**Two-archive split (builds 108, 115).** Before 108, a single `toolbox.zip` (client, adapters, diagnostics, build pipeline, GitHub toolkit, Micro-Powers) was served to anyone who asked — a reconnaissance gift. The split: **public** `client-kit.zip` (client + MCP adapter + `AGENT.md` + short README + checksums; no pairing) at `GET /client-kit.zip`, versus **behind-wall** `toolbox.zip` (full kit) fetched only via the encrypted `toolbox` RPC operation after pairing — size and SHA-256 verified client-side, written atomically at mode 0600. Direct `GET /toolbox.zip` returns 403. The public JSON manifest (`/?format=json`) shows existence + hash only (build 115); the behind-wall inventory (`files[]`, paired docs, `microPowers{}`) is served solely via the paired `info` RPC (`toolboxInventory`, parsed live from the asset zip).

**Signing.** Two Ed25519 manifest keys (Chapter 18): a front/public key for the client kit and the existing release key behind the wall. `docs/release-public-key.pem` and `docs/clientkit-public-key.pem` are the only tracked `.pem` files (public keys; checker-verified by content since guardrails v3.2).

**Verification status:** implemented and device-verified (unauthenticated kit = 5 front files only; paired toolbox fetch SHA-verified; CLI + in-app diagnostics GREEN).

## Chapter 12. Tamper-evident activity log

`EventLog` (structured, chained log + export), `CrashLog`, `RequestLog`.

**Format.** Append-only JSONL segments (2 MiB each, 4 retained in the live chain at baseline observation — 522 entries in the 124-chain check), each entry carrying `prev`/`h` hash linkage so tampering or truncation is detectable (`log.chain` diagnostic; `logs-verify` RPC op). Entries record category, event, level, message, version tag, and structured data — the primary forensic record for every investigation in this manual (notably Chapter 7).

**Hygiene (build 113).** Exports prune to newest 3 files / ≤8 MiB total in the logs directory, and per-request HTTP/RPC `ok` lines were demoted INFO→DEBUG so the log stays readable at collection scale. Log *viewing* caps response size client-side; the RPC can return up to 5,000 entries.

**Verification status:** implemented and device-verified (chain checks PASS in-app; exports pulled over LAN RPC used as evidence for Chapters 7 and 13).

## Chapter 13. Diagnostics: in-app and CLI suites

`Diagnostics` (in-app suite), `DiagnosticReport` (schema, redaction, rendering), `diagnostics/full-diagnostic.mjs` (CLI suite).

**In-app suite (39 checks).** Build/signature, five permissions, keys and pairing state, server (running/loopback/health), crypto/RPC round trips (including wrong-AAD rejection), file-API guards, log chain, peers (LAN/BT/caps), Bluetooth detail (sharing/status-cache/open-dir/provider), LAN probes, asset presence. Status is RED (any FAIL), YELLOW (any WARN), or GREEN (all PASS) — an `AGENT-ONLY` stub was removed in build 112 precisely so GREEN is reachable on-device. The LAN pair is the honest core: `lan.tls_sign_probe` (can the key sign? — falsified H1 in build 120) and `lan.handshake_probe` (in-process self-handshake cached for `peer.lan`, whose FAIL comparison was case-fixed in 125). The health check moved to a raw socket in 126 (the `HttpURLConnection` cleartext false-FAIL).

**CLI suite (25 checks).** Selftest battery (21), BT-proxy round trip, reachability doctor, `mcp-serve` surface check, release-signature verification. `--merge-inapp` folds the exported in-app report into the CLI report (canonical diagnostics dir, with `--inapp-dir` override).

**Verification status:** implemented and device-verified — at 126 both phones report in-app **GREEN 39/39** (first fully-green in-app diagnostic with LAN enabled); CLI suite GREEN 25/25.

## Chapter 14. Node.js CLI client

`client/latchkey.mjs` (~1,900 lines, zero dependencies, ES modules).

**Commands (32).** Pairing: `pair` (clipboard/link, `--wait` for fresh links in detached shells). Session: `health`, `ping`, `info`, `welcome`. Files: `ls`, `stat`, `read`/`get`, `write`/`put`, `cp`, `mv`, `rm`, `mkdir`, `find`, `hash`. Operations: `logs`, `toolbox`, `peers`, `peer-revoke`, `bt-peers`, `bt-revoke`. Assurance: `doctor`, `full-diagnostic`, `mcp-serve`. Global flags: `--key`/`--key-file`/`--url`, `--credentials`, `--peer <id>` / `--bt-peer <id>` routing, `--json`.

**Identity.** `getOrCreatePersistentClientId` mints one stable client identity per credentials file (0600), reused across re-pairings with legacy adoption — so revocation targets are stable and auditable. Day-session derivation mirrors the server exactly (`deriveSessionKey`, Chapter 6), with single-flight transparent retry on window rollover.

**Verification status:** implemented and device-verified (full command surface exercised over loopback and both peer transports during the 125/126 arcs, including a 622.7 KiB APK push to the peer in 0.9 s with checksum match).

## Chapter 15. MCP adapter

`client/mcp-adapter.mjs`. A Model Context Protocol (MCP) stdio server exposing the LatchKey RPC surface to MCP clients (OpenCode and compatible hosts) without a second auth system: tools delegate to the same `rpcCall` core and credential store as the CLI.

**Posture.** Default tool set is read-only; write-class tools require `--tools all`. Authentication, policies, and capabilities are enforced by the phone exactly as for CLI callers — the adapter adds no authority, only translation. The CLI suite's `mcp.mcp_serve` check verifies the surface is present (Chapter 13).

**Verification status:** implemented and test-verified (adapter exercised by `tests/selftest.mjs`; surface check PASS in CLI diagnostics).

## Chapter 16. Android UI, themes, and QR scanning

`MainActivity` (~3,900 lines; UI + orchestration), `Ui` (widgets/helpers), `ThemePalette` (styles), `ScanActivity` (ZXing camera QR), `ThumbnailCache`, `LatchkeyFileProvider` (Chapter 10).

**Pages.** **Home** — start/stop, Pair assistant, LAN pairing QR, Bluetooth pairing + paired-phone summary, status. **Security** — paired clients, legacy key, BT peers, LAN pairs, per-store revoke. **Audit** — activity log (view/export/clear), server statistics, About, Full diagnostic (pill + counts + last-report path; runs on a background thread since build 124's lesson — network probes must never touch the main thread). **Settings** — access & permissions, network information, navigation layout, Colors, Styles. Home and Security scroll at page level; Audit and Settings at component level.

**Themes.** Three page styles persisted across launches: Classic, Textured/Soft, MonoChrome/Retro (`ThemePalette.STYLE_*`). Accordion cards keep Settings navigable at small widths; collapsible sections are the default.

**QR scanning.** `ScanActivity` (ZXing, `exported=false`) accepts LAN offers; the six-digit display code retries the same QR→claim flow (a typed-code fallback remains deferred — D-08, Chapter 21).

**Verification status:** implemented and device-verified (pairing by QR both directions, diagnostic run/export from the Audit page on both phones, theme persistence across upgrades).

## Chapter 17. Build pipeline (no-Gradle)

`scripts/build-apk-nogradle.sh` (7-step pipeline), `scripts/build-discovery.mjs` (site/archives), `scripts/build-sbom.mjs`, `scripts/package-source.sh`, `scripts/reproduce-check.sh`, `docs/build-pipeline/` (generic builder + worked examples). The same pipeline builds the author's sibling projects (BionicShell, Sojourner, Aetherix-HF) — they are mentioned here as pipeline consumers for context, not as sources for this manual.

**Pipeline.** (1) aapt2 compile resources; (2) aapt2 link + `R.java`; (3) javac against the android-35 stub; (4) D8 dexing; (5) package + `zip -X` deterministic dex zip; (6) zipalign; (7) apksigner sign + verify. Discovery assets regenerate inside the build so the shipped `toolbox.zip` always matches the tree. Tool binaries are fetched via environment, never bundled or committed.

**16 KB guard (build 107).** If `lib/*.so` entries are present, the build requires 16 KB-page alignment (`zipalign -P 16`) and verifies it; absent that support it refuses (exit 1) rather than shipping a misaligned APK. Pure-Java builds (LatchKey at baseline; the pipeline's other current consumers are likewise pure-Java) take the legacy path unchanged. The host zipalign 0.9 lacks `-P`; a real SDK ≥35 binary is required before any native-lib app in the pipeline can pass (D-16).

**Reproducibility.** Entry contents are byte-identical across worktree builds; residual variance is limited to zip header extras (eliminated by `zip -X`, build 117) and apksigner META-INF timestamps (accepted and documented).

**Verification status:** implemented and device-verified (release builds 117, 125, 126 all exit 0 with signer verification; double-build entry-content comparison at 116).

## Chapter 18. Signing, release integrity, and immutability

`scripts/sign-release.mjs` (two-key Ed25519 helpers), `scripts/verify-release.mjs` (release verification), `~/.config/latchkey/` (key material, 0600; backup in `/sdcard/Download/LatchKey-keys-backup/`).

**APK signing.** Builds ≥117 are signed with the release keystore (`CN=Latchkey Release, O=Latchkey, C=US`, cert SHA-256 `e1b3ad0f492181d54ad6db13e7153526e8027315339ff48f215615b70cad37bd`). `RELEASE_BUILD=1` is required and fail-closed (missing keystore/password aborts); plain builds use the debug signer and must never be published. The 117 build was the one-time debug→release migration (single uninstall; same-signer upgrades thereafter). Losing the keystore means permanent reinstall for all users — hence the offline backup.

**Manifest signing.** Two Ed25519 keys: behind-wall = existing release-signing key; front/public = client-kit key generated for the split (public keys committed as `docs/release-public-key.pem` / `docs/clientkit-public-key.pem`). The APK signing identity stays single — splitting it would break updates.

**Immutability.** A `versionCode` once published is never reused for different bytes. Every release bumps `next-version.properties` + `AndroidManifest.xml` + `ServerRuntime.VERSION` together. Tags are annotated SSH-signed objects, never moved; peel (`<tag>^{commit}`) must equal the approved SHA before push.

**Verification status:** implemented and device-verified (125/126 releases: signer digest matched, `verify-release: verified 4 files`, GitHub tag verification `valid, verified=true`).

## Chapter 19. GitHub Guardrails and the GitHub toolkit

`docs/github-toolkit/` (guides 01–08 + README), bundled `github-guardrails` skill v3.2 (`SKILL.md`, `references/push-recipes.md`, `references/github-settings-checklist.md`, `scripts/pre-push-check.sh`, `scripts/selftest-guardrail.sh`), synced byte-identical across toolkit, project `.opencode/`, and global skill directories.

**Gates.** 0 Auth & identity (relay-only git identity; SSH signing; token hygiene). 1 Fresh remote state (fetch, recorded SHA/lease, divergence, optional protection-drift baseline). 2 Secret & artifact scan — run **twice** per release (pre-finalization + pre-publication), including bare `BEGIN … PRIVATE KEY` headers and the personal-email hardline (own address in bytes = BLOCK; new non-relay commits = BLOCK; third-party emails = WARN count). 2b Actions-workflow audit when `.github/workflows/` exists (injection + privileged-trigger+checkout = BLOCK; write-all/unpinned/persist-credentials = FIX-FIRST; deeper option `zizmor`, fetched on demand, never bundled). 3 Current-session verification with exact-commit CI verdict (GO / CONDITIONAL GO / NO-GO; no-CI ⇒ CONDITIONAL GO with local evidence). 4 Approval block with exact SHAs — no remote write without explicit APPROVE; bare `--force` forbidden everywhere. 5 Approved push shapes only (fast-forward; `--force-with-lease` with recorded lease for rewrites). 6 Post-push verification (remote SHA == approved tip; tag verified state printed verbatim).

**Checker.** `pre-push-check.sh` (Gates 0–2 + 2b, BLOCK/FIX-FIRST/NOTE tiers, exits non-zero on BLOCK) content-inspects tracked `.pem` files (public-key headers pass; any PRIVATE KEY header blocks) and triages `latchkey://pair?` placeholders to NOTE. `selftest-guardrail.sh` proves it against fixture repos (12 assertions). Toolkit 08 documents the email-history scrub plan (default accept-and-monitor; rewrites are breaking and need per-repo Gate 4).

**Verification status:** implemented and exercised — gates 0–6 ran end-to-end for the 125, v3.2-tooling, and 126 pushes (all fast-forwards; signed+verified tags; CONDITIONAL GO verdicts with local evidence, honestly labeled).

## Chapter 20. Micro-Powers, operations, and troubleshooting

`docs/micro-powers/` (router + micro-debug, micro-tdd, micro-review, micro-deliver, micro-skill): root-cause-first debugging (one variable per build; stop after falsified hypotheses), failing-test-first development, evidence-before-claims verification, single-agent delivery discipline. These are behavioral guidelines, deliberately not scanner gates.

**Daily operations.** Start/stop from Home; pair via clipboard (loopback) or QR (LAN); export diagnostics/logs from Audit; read the pill: GREEN = all pass, YELLOW = review WARNs, RED = FAILs (each with a one-line detail). Detached shells need `tmux`/`nohup` for pairing pollers (device codes live ~15 minutes; detached `gh` dies with its shell).

**Common failures.** *Port in use* — the server rotates among five loopback ports; check `/health`. *Cleartext health FAIL* (fixed in 126) — raw-socket probe replaced `HttpURLConnection`. *Stale status WARN* (fixed in 126, D-04) — probes now record results. *LAN switching interfaces* — re-pair after Wi-Fi/hotspot change; the claim fails closed with a clear message. *`BAD_DECRYPT` auth WARN* — benign stale-session retry noise present since 117; a `key load` + success line follows.

**Verification status:** operational procedures exercised daily on both dev phones across builds 117–126.

## Chapter 21. Deferred work, limits, and roadmap

`docs/DEFERRED.md` is the living register (D-01…D-16), each entry carrying category, deferred decision, rationale, trigger, and interim measure. Salient at baseline: D-01 session layer **superseded by 114** (landed); D-04 probe-on-diagnose **landed in 126**; D-08 typed-code LAN pairing fallback (needed for headless/shattered-screen pairing; independent enhancement); D-09 coordinator proxy; D-06 IPv6 (IPv4-private only today); D-05 ADB transport (documented plan, deferred to a desktop-host workstream); D-13 SLSA provenance and D-15 CI (local/phone pipelines cannot mint GitHub attestations — honestly labeled, never implied); D-16 unconditional `zipalign -P 16` (awaits a ≥35 SDK binary and the first native-lib app); D-10 legacy-storage removal, D-11 multi-user, D-12 64K methods, D-14 split-job signing (principle already satisfied locally).

**Known limitations.** Guidance + checker, not physical enforcement (Guardrails Known limitations). Static scans see text at rest, not runtime behavior. Workflow audit is text-level. History rewrites never erase (old commits stay reachable by SHA/forks until purge). Branch protection is off by default and snapshot drift is FIX-FIRST, never a required check.

**Verification status:** register maintained at baseline commit; every landed row marked with its version.

---

## Conclusion

LatchKey's through-line is *honest local trust*: strong envelope cryptography, explicit pairing, fail-closed builds, diagnostics that report failure instead of masking it, and a release process that refuses unapproved writes. The 2.0.0–2.12.51 LAN TLS saga — five years of "pending verification" resolved by one controlled variable — is the emblem: the system worked slowly, but it worked verifiably. Builds 125–126 close the last never-verified transport and the last permanently-yellow diagnostic, leaving a small, auditable tool an ordinary phone owner can run for their assistant with a keyed door they control.

<div style="page-break-before: always;"></div>

## Bibliography

*APA 7th edition style. Every URL below was fetched on December 12, 2026, and returned HTTP 200 (see Verification notes in Front matter). Bracketed notes identify the chapters each source supports; they are part of this manual's apparatus, not of the cited works.*

Agensi. (2024). *Agensi marketplace — AI agent skills catalog.* https://agensi.io/ [Market-comparative research base for Chapters 19–20; the project's 195-listing census was conducted against this catalog in December 2026.]

Android Developers. (2026). *Android KeyStore system.* https://developer.android.com/privacy-and-security/keystore [Chapters 5–7: wrapped-key storage design.]

Android Developers. (2026). *Bluetooth overview.* https://developer.android.com/guide/topics/connectivity/bluetooth [Chapter 8.]

Android Developers. (2026). *Network security configuration.* https://developer.android.com/privacy-and-security/security-config [Chapter 10: cleartext policy; Chapter 13: the 126 raw-socket health-probe fix.]

Apache Software Foundation. (2004). *Apache License, Version 2.0.* https://www.apache.org/licenses/LICENSE-2.0 [Front matter; Chapter 18.]

GitHub, Inc. (2026). *About protected branches.* https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches [Chapter 19: branch-protection baseline and drift.]

GitHub, Inc. (2026). *Automatic token authentication.* https://docs.github.com/en/actions/security-for-github-actions/security-guides/automatic-token-authentication [Chapter 19: Gate 0 credential hygiene.]

GitHub, Inc. (2026). *Creating a personal access token.* https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/creating-a-personal-access-token [Chapter 19: Gate 0.]

GitHub, Inc. (2026). *Secret scanning.* https://docs.github.com/en/code-security/secret-scanning/about-secret-scanning [Chapter 19: Gate 2 push-protection context.]

Internet Engineering Task Force. (2018). *The Transport Layer Security (TLS) Protocol Version 1.3* (RFC 8446). https://datatracker.ietf.org/doc/html/rfc8446 [Chapter 7: TLS 1.3 handshake that the software key restored.]

Internet Engineering Task Force. (2019). *Internet X.509 Public Key Infrastructure Certificate and Certificate Revocation List (CRL) Profile* (RFC 5280). https://datatracker.ietf.org/doc/html/rfc5280 [Chapter 7: hand-built DER certificate structure.]

Internet Engineering Task Force. (2010). *HMAC-based Extract-and-Expand Key Derivation Function (HKDF)* (RFC 5869). https://datatracker.ietf.org/doc/html/rfc5869 [Chapter 6: day-session derivation.]

Internet Engineering Task Force. (2022). *HTTP Semantics* (RFC 9110). https://www.rfc-editor.org/rfc/rfc9110 [Chapter 4: five-route HTTP surface; Chapter 13: health status-line parsing.]

Model Context Protocol contributors. (2026). *Model Context Protocol — Introduction.* https://modelcontextprotocol.io/introduction [Chapter 15: MCP adapter surface.]

National Institute of Standards and Technology. (2007). *Recommendation for Block Cipher Modes of Operation: Galois/Counter Mode (GCM) and GMAC* (NIST SP 800-38D). https://csrc.nist.gov/pubs/sp/800/38/d/final [Chapter 6: AES-GCM envelope parameters.]

National Institute of Standards and Technology. (2020). *Recommendation for Key Management: Part 1 — General* (Rev. 5, NIST SP 800-57 Pt. 1). https://csrc.nist.gov/pubs/sp/800/57/pt1/r5/final [Chapter 6: cryptoperiod rationale for day sessions; Chapter 21: D-01/D-02 triggers.]

National Institute of Standards and Technology. (2023). *Key Management publication landing page.* https://www.nist.gov/publications/recommendation-key-management-part-1-general [Chapter 6.]

Open Web Application Security Project. (2025). *MASTG-KNOW-0014: Android Network Security Configuration.* https://mas.owasp.org/MASTG/knowledge/android/MASVS-NETWORK/MASTG-KNOW-0014/ [Chapter 10: cleartext defaults by API level — the mechanism behind the peer-phone health FAIL fixed in 126.]

Open Web Application Security Project. (2026). *OWASP Mobile Application Security Testing Guide (MASTG).* https://mas.owasp.org/MASTG/ [Chapters 6, 10, 13: testing methodology.]

SANS Institute. (2026). *White papers.* https://www.sans.org/white-papers/ [General security-research context; no single paper relied upon.]

SLSA contributors. (2023). *SLSA specification v1.0.* https://slsa.dev/spec/v1.0/ [Chapter 21: D-13 provenance limits for local builds — honestly labeled absence.]

Spectre, D. (2026). *LatchKey* [Computer software, v2.12.52+126]. https://github.com/DroidSpectre/LatchKey [The system described; primary source for all chapters.]

ZXing contributors. (2026). *ZXing ("Zebra Crossing") barcode processing library.* https://github.com/zxing/zxing [Chapter 16: QR scanning (`ScanActivity`).]

### In-text citation key

Chapter claims cite the bibliography as (Author, Year) on first use per chapter — e.g., the TLS 1.3 handshake analysis (Internet Engineering Task Force, 2018), HKDF day sessions (Internet Engineering Task Force, 2010), GCM parameters (National Institute of Standards and Technology, 2007), cleartext-policy behavior (Android Developers, 2026; Open Web Application Security Project, 2025), and branch-protection drift (GitHub, Inc., 2026). The Agensi census (Agensi, 2024) is cited only as market-comparative evidence for tooling choices in Chapters 19–20, never as normative technical authority.

## Appendix A. Command and operation index

**CLI commands (32):** `bt-peers`, `bt-revoke`, `cat`, `copy`, `cp`, `delete`, `doctor`, `find`, `full-diagnostic`, `get`, `hash`, `health`, `info`, `list`, `logs`, `ls`, `mcp-serve`, `mkdir`, `move`, `mv`, `pair`, `peer-revoke`, `peers`, `ping`, `put`, `read`, `rm`, `search`, `stat`, `toolbox`, `welcome`, `write`.

**RPC operations (26):** `bt-list`, `bt-revoke`, `bt-rpc`, `bt-status`, `copy`, `delete`, `find`, `hash`, `health`, `info`, `lan-list`, `lan-revoke`, `lan-rpc`, `lan-status`, `list`, `logs`, `logs-clear`, `logs-verify`, `mkdir`, `move`, `ping`, `read`, `search`, `stat`, `toolbox`, `write`.

**HTTP routes (5):** `GET /`, `GET /client-kit.zip`, `GET /health`, `POST /pair`, `POST /rpc` (loopback; LAN mirrors the authenticated subset over TLS on 39403).

## Appendix B. File and class index

**Java (49 classes, `android/app/src/main/java/io/latchkey/bridge/`):** AgentAssets, BluetoothClient, BluetoothPairing, BluetoothRpcServer, BtBindingStore, BtFrames, BtPairingReceiver, BtPeerStore, BtProxy, CrashLog, Crypto, DiagnosticReport, Diagnostics, EventLog, FileApi, Json, KeyStoreManager, LanException, LanHttp, LanIdentity, LanNetwork, LanPairingManager, LanProxy, LanQrPayload, LanServer, LanStore, LanTls, LanTlsProbe, LatchkeyApplication, LatchkeyFileProvider, LatchkeyService, MainActivity, PairManager, PairStore, PairingManager, PeerCaps, PeerStatus, RemovablePaths, RemovableStore, RequestLog, RpcError, RpcHandler, RpcServer, ScanActivity, ServerRuntime, SessionKeys, ThemePalette, ThumbnailCache, Ui.

**Client/tooling:** `client/latchkey.mjs`, `client/mcp-adapter.mjs`, `diagnostics/full-diagnostic.mjs`, `scripts/build-apk-nogradle.sh`, `scripts/build-discovery.mjs`, `scripts/build-sbom.mjs`, `scripts/package-source.sh`, `scripts/reproduce-check.sh`, `scripts/sign-release.mjs`, `scripts/verify-release.mjs`, `tests/selftest.mjs`, `tests/btproxy.mjs`, `tests/BtFramesTest.java`, `tests/CryptoInterop.java`, `tests/DiagnosticReportTest.java`, `tests/LogChainTest.java`, `tests/PeerCapsTest.java`, `tests/RemovablePathsTest.java`.

**Bundled (toolbox):** `docs/github-toolkit/` (01–08 + skill), `docs/micro-powers/` (6 modules), `docs/build-pipeline/` (generic builder + examples), `diagnostics/` suite.
