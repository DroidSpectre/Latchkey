# LatchKey FOSS hardening — approved phased design

Status: Approved 2026-12-04.

Source: user-approved sequence A → B → C → D → E after the FOSS comparison of Haven, RedTerm, DroidMCP, AndroidMCP, Termux-MCP, LanLink, KDE Connect, Material Files, and LocalSend.

## Intent

Harden LatchKey without turning it into a different app. LatchKey stays a small, local-first Android app that gives an agent an encrypted, revocable view of shared storage. The FOSS comparison showed that the biggest gaps are not file-manager features; they are provenance, audit integrity, client policy, and interoperability.

## Goals

- Signed release/toolbox provenance with a verifier.
- Tamper-evident activity log verifiable from the CLI.
- Per-client capability profiles with safe defaults for existing clients.
- A managed pairing lifecycle with an explicit open/closed state.
- A `doctor` command and assurance tests before adding new interfaces.
- Per-peer LAN/BT capability controls.
- An optional MCP adapter that reuses the existing RPC and policy layer.

## Non-goals

- No AndroidX, Gradle, Shizuku, root, cloud, or public network exposure.
- No replacement of the Node CLI or the AES-GCM RPC envelope.
- No new file backend; no archive viewer, search UI, or own-trash restore.
- No wholesale Haven/MCP redesign of the app shell.
- No behavior change for existing paired clients or existing peers: all migrations default to `full`.

## Constraints

- Java 7-style Android source; no lambdas, no AndroidX.
- One immutable release per phase: bump `next-version.properties`, `AndroidManifest.xml`, and `ServerRuntime.VERSION` together.
- Commit before every build; commit regenerated discovery assets after build.
- Private signing keys stay outside the repo (mode 0600); only public keys are committed.
- `node tests/selftest.mjs` must pass after every task.
- Loopback-only default; LAN listener remains opt-in; BT remains opt-in.
- Audit entries must never contain tokens, keys, file contents, or base64 payloads.

## Phase A — Trust hardening

- `RELEASE.sig` and `SHA256SUMS` are produced for each release directory.
- Ed25519 private key lives at `~/.config/latchkey/release-signing.key`; public key is committed at `docs/release-public-key.pem`.
- `scripts/verify-release.mjs <dir>` verifies APK, source tar, toolbox, and checksums against the pinned public key.
- `EventLog` entries gain `prev` and `h` fields forming a SHA-256 hash chain; `logs --verify` calls a new RPC op `logs-verify`.
- `PairStore` gains policy profiles: `full`, `read-only`, `no-delete`, `no-proxy`; default `full`. Add per-client revoke and rotation.
- `RpcHandler` enforces policy before dispatch for paired clients.

## Phase B — Pairing lifecycle

- `PairingManager` gains an explicit enabled/locked state, `status(context)`, `setEnabled(context, boolean)`, and cancel-link support.
- `assistantCard()` shows pairing open/closed, remaining time, failure count, and Cancel link.
- Disabling pairing returns `PAIR_CLOSED` from `POST /pair`; existing tokens are invalidated.

## Phase C — Doctor and assurance

- `latchkey doctor` checks server reachability, authentication, credentials mode, log chain, release verifier, toolbox signature, and peer status.
- Add protocol/fuzzing checks, SBOM generation, and regression tests for verifier, hash chain, and policy parsing.
- This phase validates A and B before any new interface is added.

## Phase D — Peer access controls

- Introduce shared `PeerCaps` with `CAP_READ=1`, `CAP_WRITE=2`, `CAP_DELETE=4`, `CAP_LOGS=8`, `CAP_PROXY=16`, and `ALL=31`.
- Existing LAN/BT peers with stored `caps=15` migrate to `ALL=31` so behavior does not change.
- UI in `lanPairsCard()` and `bluetoothPeersCard()` cycles per-peer capabilities.
- `RpcHandler` checks peer caps for LAN/BT before dispatch.

## Phase E — MCP adapter

- Add `latchkey mcp-serve`, a stdio JSON-RPC adapter implementing MCP `initialize`, `tools/list`, and `tools/call`.
- The adapter uses the existing paired credentials and `rpcCall`; it does not reimplement storage, crypto, or policy.
- Default tool set is read-only; `--tools all` enables write/delete tools, still subject to server-side policy.
- Node CLI remains canonical and continues to work unchanged.

## Approaches considered

1. **Phased adoption (chosen):** take narrow, testable ideas from FOSS peers; preserve LatchKey’s architecture.
2. **Clone Haven:** rejected; too large, AGPL-heavy, remote-desktop scope.
3. **RedTerm-style proot bridge replacement:** rejected; terminal-first and unauthenticated compared with LatchKey.
4. **MCP-first rewrite:** rejected; interoperability should be an adapter, not the core.

## Risks

- Policy changes could lock out agents; mitigated by defaulting every migration to `full`.
- Signed releases fail if the private key is lost; mitigated by documenting key backup outside the repo.
- MCP can widen the attack surface; mitigated by read-only default, allowlist, and server-side policy.
- Peer caps can break remote writes; mitigated by full-cap migration and per-peer UI.
