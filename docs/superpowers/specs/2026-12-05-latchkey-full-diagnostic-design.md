# LatchKey Full Diagnostic — design

Status: Proposed — awaiting approval.

Date: 2026-12-05.

## Intent

Create one meta-test that knows how LatchKey is supposed to be played — grant access, start the loopback bridge, pair a revocable client, browse/transfer files safely, maintain peers, and leave a verifiable audit trail — and checks each step against that expectation.

The diagnostic has two halves that produce one report format:

1. **In-app diagnostic** — everything the Android app can verify directly from its own process and private state.
2. **CLI/Agent diagnostic** — the complete offline test suite that requires Node/JVM and the paired client.

The CLI/Agent diagnostic ships inside the existing `toolbox.zip` under `diagnostics/`, not as a separate archive.

## Goals

- Add an Audit-page button that runs the in-app diagnostic offline.
- Write a standalone diagnostic report separate from the normal activity log.
- Show a red/yellow/green status indicator in the app without adding an in-app report viewer.
- Cover every in-app-checkable function, with explicit `SKIP/AGENT-ONLY` entries for checks that need the CLI.
- Reuse and double-check every existing self-test group in the new routine.
- Bundle the complete CLI/Agent test suite in `toolbox.zip` and expose it through the client CLI.
- Keep the report readable by both humans and agents.

## Non-goals

- No in-app report viewer.
- No cloud upload, internet dependency, ADB, Shizuku, root, or new transport.
- No destructive checks that modify user files, revoke clients, or alter peers.
- No bundling of the full source tree inside the APK for runtime comparison.
- No replacement of the existing `doctor`, `selftest.mjs`, JVM tests, or activity log.

## Constraints

- Android source remains Java 7-style, framework-only, no AndroidX, no native libraries.
- Report directory: `/sdcard/Download/Latchkey/diagnostics/`.
- Report files: `diagnostic-<tag>-<timestamp>.json` and `diagnostic-<tag>-<timestamp>.md`, mode 0600 where applicable.
- Status values: `GREEN` (all in-app checks pass), `YELLOW` (warnings or agent-only checks remain), `RED` (any in-app check fails).
- The diagnostic itself must not write secrets, tokens, keys, file contents, or base64 payloads into the report.
- Release version bumps must update `next-version.properties`, `AndroidManifest.xml`, and `ServerRuntime.VERSION` together.
- Commit before build; commit regenerated discovery assets after build.

## Approaches considered

1. **In-app only** — strongest device-side truth, but cannot run Node/JVM tests or MCP driver tests. Rejected as incomplete.
2. **Separate diagnostic archive** — clean separation, but adds a second discovery path, second checksum surface, and version-drift risk. Rejected.
3. **Hybrid, diagnostics inside the toolbox (chosen)** — in-app engine plus CLI/Agent runner in `diagnostics/`, sharing one version stamp, one manifest, and one bootstrap path.

## In-app check matrix

The in-app diagnostic owns these checks:

- **Build/identity:** package name, versionName, versionCode, `ServerRuntime.VERSION`, signing certificate fingerprint, generated-site version stamp.
- **Permissions:** All-files access, notification access, battery optimization exemption, nearby-devices permission, camera permission for QR scanning.
- **Keys and pairing:** legacy key availability/fingerprint, Keystore wrapper availability, paired-client count, per-client policies, pairing open/closed state, active-link remaining time, failure/lockout state.
- **Loopback server:** running state, bound port, port fallback range, `/health` reachability from the device itself, Host-header guard source assertion.
- **Crypto:** AES-GCM round trip, key canonical encoding, fingerprint stability, AAD construction for legacy and paired clients.
- **RPC surface:** encrypted ping/info round trip using the current key path; rejection of wrong AAD/unknown client where testable without state changes.
- **File API:** list/stat of shared storage, protected-root write denial, `Android/data` read restriction, path traversal rejection, trash-root detection, removable-storage root discovery.
- **Explorer settings:** hidden-files, sort mode, list/grid mode values are readable and within allowed ranges; rail/order rules are checked from source-level constants where runtime state is insufficient.
- **Audit/log integrity:** `EventLog.verifyChain()` is green, log rotation inventory is sane, crash log exists only in app-private storage.
- **Peers:** LAN/BT listener state, peer counts, capability masks migrate to `ALL` when absent/legacy, proxy recursion guards present.
- **Toolbox assets:** generated HTML/MD/JSON, `toolbox.zip`, public key, and SHA256SUMS exist in assets and shared-storage publication paths.
- **Doctor parity:** every `doctor` check that can be evaluated in-process is represented; agent-only checks are marked `SKIP/AGENT-ONLY`.

Each check returns `{id, title, state, detail}`. States are `PASS`, `WARN`, `FAIL`, `SKIP`, and `AGENT-ONLY`.

## CLI/Agent check matrix

The toolbox diagnostic owns these checks:

- All current `tests/selftest.mjs` checkpoints:
  - discovery site + toolbox sync
  - pair-link parsing
  - Node crypto round trip and tamper rejection
  - Node ↔ Java AES-GCM interop
  - Bluetooth frame limits and rejections
  - RPC client/server round trip
  - persistent client identity
  - pairing, credentials, and client AAD
  - CLI `health`, `get`, `put`
  - atomic `get`
  - local source-level UI regressions
  - tamper-evident log source checks
  - signed release verification
- JVM tests: `BtFramesTest`, `CryptoInterop`, `LogChainTest`, `PeerCapsTest`, `RemovablePathsTest`.
- `tests/btproxy.mjs` simulated Bluetooth transfer.
- `latchkey doctor` seven checks.
- MCP adapter driver: initialize, tools/list, read-only write denial, `--tools all` tool presence.
- Release verification for the newest release by versionCode, not lexicographic name.
- Report merge: if an in-app report is present, include it as a section.

## Toolbox layout

Diagnostics are a tool inside the existing box:

```text
latchkey-toolbox/
  AGENT.md
  BUILD.md
  MCP.md
  README.md
  SHA256SUMS
  docs/release-public-key.pem
  client/latchkey.mjs
  client/mcp-adapter.mjs
  diagnostics/
    README.md
    full-diagnostic.mjs
    report-schema.md
  micro-powers/
  micro-powers.json
  scripts/verify-release.mjs
```

New CLI command: `latchkey full-diagnostic [--out <dir>] [--merge-inapp]`.

`AGENT.md` gains a short “Full diagnostic” section pointing to `diagnostics/README.md`.

## Report format

JSON is authoritative; Markdown is a human-readable rendering.

```json
{
  "schema": "latchkey-diagnostic/1",
  "generatedAt": 1796500000000,
  "version": "2.12.0",
  "versionCode": 74,
  "source": "in-app|cli|merged",
  "status": "GREEN|YELLOW|RED",
  "summary": { "pass": 0, "warn": 0, "fail": 0, "skip": 0, "agentOnly": 0 },
  "checks": [
    { "id": "pairing.active_link", "title": "Pairing link state", "state": "PASS", "detail": "closed" }
  ],
  "agentOnly": []
}
```

No report includes a raw token, key, credential, file content, or base64 payload.

## Audit UI

Add a new collapsible **Full diagnostic** card to the Audit page:

- Button: **Run diagnostic**.
- Status pill: `GREEN`, `YELLOW`, or `RED`, defaulting to `YELLOW / NOT RUN`.
- One-line summary: `22 pass · 3 warn · 0 fail · 7 agent-only`.
- Small text: last run time and report directory.
- No in-app report viewer; a Toast reports the export path and status.

## Source-code question

Do not bundle a source copy inside the APK for runtime comparison. The APK contains compiled classes, not the source tree, and an in-APK source copy would be easy to tamper with and hard to keep synchronized. Keep the exact source tar in the immutable release directory and verify signatures/checksums of shipped artifacts. In-app checks should verify version stamps, asset manifests, and public-key-signed metadata.

## Risks

- In-app checks may be over-broad and slow; keep them local and bounded.
- Duplicate logic between in-app and CLI diagnostics; keep one report schema and one check-id namespace so results remain comparable.
- Report files may leak sensitive metadata; enforce a redaction helper and source-level assertions.
- Agent-only checks may be marked `SKIP` and produce a false green; default to `YELLOW` whenever agent-only checks remain.
