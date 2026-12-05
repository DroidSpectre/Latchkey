# LatchKey Full Diagnostic Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an in-app meta-diagnostic with a red/yellow/green Audit indicator and a standalone report, plus a CLI/Agent diagnostic bundled inside the existing toolbox that runs and reports every offline test group.

**Architecture:** A pure Java report model produces one JSON/Markdown schema used by both layers. An Android `Diagnostics` engine gathers device-local checks; `MainActivity` exposes a button and exports the report to shared storage. A Node `diagnostics/full-diagnostic.mjs` runner drives the project's existing CLI/JVM tests and can merge an in-app report. Diagnostics live under `diagnostics/` inside `toolbox.zip`, not in a separate archive.

**Tech Stack:** Java 7-style Android framework code, `org.json`, Node 22 dependency-free CLI, existing `tests/*.mjs` and `tests/*.java`, aapt2/javac/D8 no-Gradle build.

**Spec:** `docs/superpowers/specs/2026-12-05-latchkey-full-diagnostic-design.md`

## Global Constraints

- Java 7-style Android source: no lambdas, no AndroidX, no native libraries.
- Loopback default remains `127.0.0.1` with ports `39401/39402/39408/39409/39410`.
- LAN and Bluetooth remain opt-in.
- Report directory is `/sdcard/Download/Latchkey/diagnostics/`.
- Report files are `diagnostic-<tag>-<timestamp>.json` and `.md`.
- Status values are `GREEN`, `YELLOW`, `RED`; check states are `PASS`, `WARN`, `FAIL`, `SKIP`, `AGENT-ONLY`.
- `AGENT-ONLY` or `SKIP` results force at least `YELLOW`; never `GREEN`.
- Reports must not contain tokens, keys, credentials, file contents, or base64 payloads.
- Diagnostics are bundled in `toolbox.zip` under `diagnostics/`.
- One immutable release per plan; bump `next-version.properties`, `AndroidManifest.xml`, and `ServerRuntime.VERSION` together.
- Commit before build; commit regenerated discovery assets after build.

## Review Focus

- **Secret leakage in reports:** a report containing `tok=`, a key, or base64 payload is a serious failure; tested by `DiagnosticReportTest` redaction assertions in Task 1.
- **False green:** any `WARN`, `SKIP`, or `AGENT-ONLY` must prevent `GREEN`; tested by `DiagnosticReportTest` status assertions in Task 1.
- **In-app failure must be visible:** a `FAIL` check must produce `RED`; tested by `DiagnosticReportTest` status assertions in Task 1.
- **Toolbox drift:** diagnostics files missing from `toolbox.zip` break the agent path; tested by expected-entry assertions in Task 5.
- **CLI runner must choose newest release by versionCode:** lexicographic release selection regressed before; pinned by the existing `findSignedRelease` assertion extended in Task 4.

---

### Task 1: Diagnostic report model

**Files:**
- Create: `android/app/src/main/java/io/latchkey/bridge/DiagnosticReport.java`
- Create: `tests/DiagnosticReportTest.java`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `DiagnosticReport(String tag, int versionCode, String versionName)`
  - `DiagnosticReport.add(String id, String title, String state, String detail)`
  - `DiagnosticReport.status() -> String`
  - `DiagnosticReport.redact(String value) -> String`
  - `DiagnosticReport.toJson() -> JSONObject`
  - `DiagnosticReport.toMarkdown() -> String`
  - `DiagnosticReport.summary() -> JSONObject`.

- [ ] **Step 1: Write the failing test**

In `tests/DiagnosticReportTest.java`, assert:
  - a report with only `PASS` has `status() == "GREEN"`;
  - adding `WARN` or `AGENT-ONLY` changes status to `YELLOW`;
  - adding `FAIL` changes status to `RED`;
  - `redact("latchkey://pair?tok=SECRET&x=1")` contains `tok=[REDACTED]` and does not contain `SECRET`;
  - `toMarkdown()` contains the report tag and every check id.

- [ ] **Step 2: Run the test to verify it fails**

Run: `javac -cp /root/BuildKey/toolkit/lib/json.jar -d /tmp/lk-diag-report tests/DiagnosticReportTest.java android/app/src/main/java/io/latchkey/bridge/DiagnosticReport.java`
Expected: FAIL because `DiagnosticReport` is missing.

- [ ] **Step 3: Implement the report model**

Use `org.json` objects. `toMarkdown()` renders a title, status, summary counts, and one line per check. `redact()` masks `tok`, `key`, `token`, `password`, `secret`, and long base64-looking runs. `summary()` counts each state.

- [ ] **Step 4: Run the test to verify it passes**

Run: `javac ... && java -cp /tmp/lk-diag-report:/root/BuildKey/toolkit/lib/json.jar io.latchkey.bridge.DiagnosticReportTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/DiagnosticReport.java tests/DiagnosticReportTest.java
git commit -m "feat: diagnostic report model"
```

---

### Task 2: In-app diagnostic engine

**Files:**
- Create: `android/app/src/main/java/io/latchkey/bridge/Diagnostics.java`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: `DiagnosticReport`.
- Produces: `Diagnostics.run(Context context, String tag) -> DiagnosticReport`, with check ids:
  - `build.version`, `build.signature`
  - `permission.files`, `permission.notifications`, `permission.battery`, `permission.nearby`, `permission.camera`
  - `key.legacy`, `key.keystore`, `pairing.clients`, `pairing.policy`, `pairing.state`
  - `server.running`, `server.loopback`, `server.health`
  - `crypto.roundtrip`, `crypto.fingerprint`
  - `rpc.ping`, `rpc.info`, `rpc.wrong_aad`
  - `fileapi.list`, `fileapi.protected`, `fileapi.android_data`, `fileapi.trash_root`, `fileapi.removable`
  - `explorer.prefs`, `explorer.rail_order`
  - `log.chain`, `log.private`
  - `peer.lan`, `peer.bt`, `peer.caps`
  - `assets.site`, `assets.toolbox`, `assets.public_key`
  - `diagnostics.mcp` (`AGENT-ONLY`).

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, read `Diagnostics.java` and assert it contains every check id above and `DiagnosticReport(`. Assert `DiagnosticReport.java` contains `static String redact(`; redaction is owned by the report model, not duplicated in the engine.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `in-app diagnostic engine is missing`.

- [ ] **Step 3: Implement the engine**

`Diagnostics.run` appends each check with a bounded local operation. Use existing helpers (`PairStore`, `PairingManager`, `ServerRuntime`, `Crypto`, `RpcHandler`, `FileApi`, `EventLog`, `RemovableStore`, `LanStore`, `BtPeerStore`). Do not read raw key bytes into report details; report fingerprints/counts/status only. Mark `diagnostics.mcp` as `AGENT-ONLY`.

- [ ] **Step 4: Run tests**

Run: `node tests/selftest.mjs` and the javac syntax check.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/Diagnostics.java tests/selftest.mjs
git commit -m "feat: in-app diagnostic engine"
```

---

### Task 3: Audit button, status indicator, and report export

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/MainActivity.java`
- Modify: `android/app/src/main/res/values/strings.xml`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: `Diagnostics.run(Context, String)`, `DiagnosticReport`.
- Produces:
  - `private void runFullDiagnostic()`
  - `private void writeDiagnosticReport(DiagnosticReport report)`
  - Audit card controls `diagnosticBtn`, `diagnosticStatusPill`, `diagnosticSummary`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, assert `MainActivity.java` contains `runFullDiagnostic`, `writeDiagnosticReport`, `diagnosticStatusPill`, `"Full diagnostic"`, and `"/sdcard/Download/Latchkey/diagnostics/"`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `Audit diagnostic control is missing`.

- [ ] **Step 3: Implement the UI**

Add a collapsible **Full diagnostic** card to `buildAuditPage()` with a Run button, status pill, one-line summary, and last-run text. Tapping Run calls `Diagnostics.run`, writes JSON/Markdown via `writeDiagnosticReport`, updates the pill, and shows a Toast with the export path. No in-app viewer.

- [ ] **Step 4: Run tests**

Run: `node tests/selftest.mjs` and javac syntax check.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/MainActivity.java android/app/src/main/res/values/strings.xml tests/selftest.mjs
git commit -m "feat: audit diagnostic button and report export"
```

---

### Task 4: CLI/Agent full diagnostic runner

**Files:**
- Create: `diagnostics/full-diagnostic.mjs`
- Modify: `client/latchkey.mjs`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: existing `tests/selftest.mjs`, `tests/btproxy.mjs`, JVM tests, `findSignedRelease`, `verifyRelease`, `doctor` checks.
- Produces:
  - `export const DIAGNOSTIC_CHECKS`
  - `export async function runFullDiagnostic(options) -> report`
  - CLI: `latchkey full-diagnostic [--out <dir>] [--merge-inapp] [--list]`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, assert `clientSource` contains `case 'full-diagnostic'`, `findSignedRelease`, and a `full-diagnostic` help line. Spawn `node client/latchkey.mjs full-diagnostic --list` and assert stdout contains all existing selftest checkpoint names, `btproxy`, `doctor`, `mcp`, and `release signature`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `full-diagnostic command is missing`.

- [ ] **Step 3: Implement the runner**

`--list` prints the check catalog without executing. Default mode runs each command with a timeout, captures stdout/stderr, maps `console.log` checkpoint lines to `PASS` checks, and maps nonzero exit to `FAIL`. Use the same report schema as `DiagnosticReport`. `--merge-inapp` reads the newest `diagnostic-*.json` from the diagnostics directory and appends it as an `inApp` section. Never print raw command secrets.

- [ ] **Step 4: Run tests**

Run: `node tests/selftest.mjs` and `node client/latchkey.mjs full-diagnostic --list`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add diagnostics/full-diagnostic.mjs client/latchkey.mjs tests/selftest.mjs
git commit -m "feat: CLI full diagnostic runner"
```

---

### Task 5: Toolbox diagnostics docs and staging

**Files:**
- Create: `diagnostics/README.md`
- Create: `diagnostics/report-schema.md`
- Modify: `android/app/src/main/assets/agent/AGENT.md`
- Modify: `scripts/build-discovery.mjs`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: `diagnostics/full-diagnostic.mjs`.
- Produces: staged toolbox paths:
  - `latchkey-toolbox/diagnostics/README.md`
  - `latchkey-toolbox/diagnostics/report-schema.md`
  - `latchkey-toolbox/diagnostics/full-diagnostic.mjs`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, add the three staged paths to `expectedEntries` and assert `AGENT.md` contains `Full diagnostic`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with expected-entry mismatch.

- [ ] **Step 3: Implement staging and docs**

Stage the three diagnostics files in `build-discovery.mjs`. Add a short AGENT section instructing agents to run `node latchkey-toolbox/client/latchkey.mjs full-diagnostic` and read the JSON report. Document schema and report directory in the two new docs.

- [ ] **Step 4: Run tests**

Run: `node scripts/build-discovery.mjs /root/Latchkey 2.11.2 73` then `node tests/selftest.mjs`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add diagnostics/README.md diagnostics/report-schema.md android/app/src/main/assets/agent/AGENT.md scripts/build-discovery.mjs tests/selftest.mjs android/app/src/main/assets/site/*
git commit -m "docs: bundle diagnostics in toolbox"
```

---

### Task 6: Diagnostic parity release gate (target `2.12.0+74`)

**Files:**
- Modify: `next-version.properties`, `AndroidManifest.xml`, `ServerRuntime.java`, `README.md`
- Auto-modified: `android/app/src/main/assets/site/*`

- [ ] **Step 1: Bump and document**

Set `versionCode=74`, `versionName=2.12.0`. Document the Audit button, CLI command, report directory, and toolbox path in README.

- [ ] **Step 2: Commit before build**

```bash
git add -A
git commit -m "release: v2.12.0 full diagnostic"
```

- [ ] **Step 3: Build**

Run: `bash scripts/build-apk-nogradle.sh`
Expected: release `v2.12.0+74` published with `RELEASE.sig` and diagnostics inside `toolbox.zip`.

- [ ] **Step 4: Verify**

Run: `node tests/selftest.mjs`, `node client/latchkey.mjs full-diagnostic --list`, `node scripts/verify-release.mjs /sdcard/Download/Latchkey/releases/v2.12.0+74`, `sha256sum -c SHA256SUMS`, and `aapt2 dump badging`.
Expected: PASS.

- [ ] **Step 5: Commit generated assets**

```bash
git add -A
git commit -m "chore: refresh discovery assets for v2.12.0"
```

---

## Completion criteria

- Audit page has a red/yellow/green diagnostic indicator and exports standalone reports.
- In-app checks cover every device-local function listed in the spec.
- CLI diagnostic covers every existing selftest/JVM/doctor/MCP/release group.
- Diagnostics are inside `toolbox.zip`, not a separate archive.
- Reports use one schema and contain no secrets, keys, tokens, or file contents.
- Final release is immutable and all verification commands pass.
