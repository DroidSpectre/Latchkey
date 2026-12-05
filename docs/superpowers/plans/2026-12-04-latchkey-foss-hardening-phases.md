# LatchKey FOSS Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Harden LatchKey in five independently shippable phases: signed provenance, tamper-evident logs, client policies, pairing lifecycle, diagnostics/assurance, peer capabilities, and an optional MCP adapter.

**Architecture:** Keep the existing loopback AES-GCM RPC, Node CLI, PairStore, and file explorer intact. Add policy and capability checks at the RPC boundary, provenance and audit integrity around releases/logs, and an MCP adapter that translates tool calls into existing RPC ops. No new storage backend.

**Tech Stack:** Java 7-style Android source, framework APIs only, Node 22 dependency-free CLI, Ed25519 via Node `crypto`, aapt2/javac/D8 no-Gradle build, existing `tests/selftest.mjs` harness.

**Spec:** `docs/superpowers/specs/2026-12-04-latchkey-foss-hardening-design.md`

## Global Constraints

- Java 7-style Android source: no lambdas, no AndroidX, no native libraries.
- Loopback default remains `127.0.0.1` with ports `39401/39402/39408/39409/39410`.
- LAN listener remains opt-in; Bluetooth remains opt-in.
- No cloud, root, Shizuku, Gradle, or public network exposure.
- One immutable release per phase; bump `next-version.properties`, `AndroidManifest.xml`, and `ServerRuntime.VERSION` together.
- Commit before every build; commit regenerated discovery assets after build.
- Existing paired clients migrate to policy `FULL`; existing LAN/BT peers migrate to full capabilities.
- Private release key stays at `~/.config/latchkey/release-signing.key` with mode `0600`; only the public key is committed at `docs/release-public-key.pem`.
- Audit entries must never contain tokens, keys, file contents, or base64 payloads.
- `node tests/selftest.mjs` must pass after every task.

## Review Focus

- **Tampered release artifact:** `verifyRelease()` must reject a modified APK/toolbox with the changed path; tested in Task A1 Step 1.
- **Tampered or truncated log line:** `logs --verify` must report `ok: false` and `firstBad`; tested in Task A2 Step 1.
- **Legacy paired client after policy migration:** a client record without `policy` must remain fully functional; tested in Task A3 Step 1.
- **Pairing link while pairing is closed:** `POST /pair` must return `PAIR_CLOSED` and cancel must invalidate the token; tested in Task B1 Step 1.
- **MCP tool escalation:** `tools/call` for write/delete must be rejected under the default read-only tool set; tested in Task E1 Step 1.

---

## Phase A — Trust hardening (target `2.9.0+67`)

### Task 1: Signed release manifest and verifier (Phase A)

**Files:**
- Create: `scripts/sign-release.mjs`
- Create: `scripts/verify-release.mjs`
- Modify: `scripts/build-apk-nogradle.sh`
- Modify: `.gitignore`
- Test: `tests/selftest.mjs`

**Interfaces:**
- Consumes: existing release directory containing `SHA256SUMS`, APK, source tar, `toolbox.zip`.
- Produces:
  - `signRelease(dir, privateKeyPath) -> {ok, manifest, signature}`
  - `verifyRelease(dir, publicKeyPem) -> {ok, files, error}`
  - CLI: `node scripts/sign-release.mjs [--init] <dir>`
  - CLI: `node scripts/verify-release.mjs <dir>`
  - `RELEASE.sig` in each release directory.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, import `signRelease` and `verifyRelease`. Build a temp directory with two files and a `SHA256SUMS`. Generate an Ed25519 keypair. Assert `verifyRelease(temp, publicKey)` returns `ok: true`; modify one byte in a file; assert `ok: false` and `error` contains the changed filename.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `signRelease is not exported` or equivalent.

- [ ] **Step 3: Implement signing and verification**

Use Ed25519. Manifest is canonical JSON with sorted `{path, sha256}` entries for every file except `RELEASE.sig` itself. Signature is base64 over the canonical manifest bytes. `--init` creates `~/.config/latchkey/release-signing.key` (0600) and prints the PEM public key. `.gitignore` excludes `*signing*.key`. Build script calls `sign-release.mjs <release-dir>` after `SHA256SUMS` is written.

- [ ] **Step 4: Initialize the local signing key and commit the public key**

Run: `node scripts/sign-release.mjs --init`
Copy the printed public key to `docs/release-public-key.pem` if absent; commit only the public key.

- [ ] **Step 5: Run tests**

Run: `node tests/selftest.mjs`
Expected: PASS, including the tamper-rejection case.

- [ ] **Step 6: Commit**

```bash
git add scripts/sign-release.mjs scripts/verify-release.mjs scripts/build-apk-nogradle.sh .gitignore docs/release-public-key.pem tests/selftest.mjs
git commit -m "feat: signed release manifests and verifier"
```

### Task 2: Tamper-evident activity log (Phase A)

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/EventLog.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/RpcHandler.java`
- Modify: `client/latchkey.mjs`
- Create: `tests/LogChainTest.java`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: existing JSONL log files and `EventLog.log(...)`.
- Produces:
  - `EventLog.verifyChain(File base) -> JSONObject {ok, entries, firstBad, lastHash}`
  - `EventLog.rpcVerify(JSONObject request) -> JSONObject`
  - RPC op `logs-verify`
  - CLI flag `logs --verify`
  - Log fields `prev` and `h`.

- [ ] **Step 1: Write the failing test**

In `tests/LogChainTest.java`, call `EventLog.initAt(temp)`, log three events, assert `verifyChain(temp).ok == true`, tamper one line in `events.log`, assert `ok == false` and `firstBad` is the tampered index, then call `clear()` and assert the next log starts a fresh chain.

- [ ] **Step 2: Run the test to verify it fails**

Run: `javac -source 8 -target 8 -Xlint:-options -cp /opt/android-sdk/platforms/android-35/android.jar:/root/BuildKey/toolkit/lib/json.jar:libs/core-3.5.3.jar -d /tmp/lk-logtest tests/LogChainTest.java $(find android/app/src/main/java build/nogradle/gen -name '*.java')`
Expected: FAIL because `verifyChain` is missing.

- [ ] **Step 3: Implement the hash chain**

Add `prev` and `h` to each entry inside `log()`. Canonical hash input is `t|level|cat|event|msg|v|data.toString()` plus `prev`. Store the last hash in `latchkey-meta`/`logLastHash`. Rotation preserves the chain; `clear()` resets it. Never hash or log key bytes or base64 payloads.

- [ ] **Step 4: Add the RPC op and CLI flag**

`RpcHandler` routes `logs-verify` to `EventLog.rpcVerify`. `client/latchkey.mjs` `commandLogs` accepts `--verify` and prints `ok`, `entries`, `firstBad`, and `lastHash`.

- [ ] **Step 5: Run tests**

Run: `node tests/selftest.mjs`; then compile as in Step 2 and run `java -cp /tmp/lk-logtest:/root/BuildKey/toolkit/lib/json.jar:/opt/android-sdk/platforms/android-35/android.jar io.latchkey.bridge.LogChainTest`.
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/EventLog.java android/app/src/main/java/io/latchkey/bridge/RpcHandler.java client/latchkey.mjs tests/LogChainTest.java tests/selftest.mjs
git commit -m "feat: tamper-evident activity log"
```

### Task 3: Per-client policy profiles (Phase A)

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/PairStore.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/PairingManager.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/RpcHandler.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/MainActivity.java` (`clientsCard()`)
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: `PairStore.Client`, `PairStore.issue`, `PairStore.getKey`.
- Produces:
  - `PairStore.Policy.FULL=0`, `READ_ONLY=1`, `NO_DELETE=2`, `NO_PROXY=3`
  - `PairStore.Policy.allows(int policy, String op) -> boolean`
  - `PairStore.Policy.label(int policy) -> String`
  - `PairStore.issue(context, clientId, name, policy)`
  - `PairStore.getPolicy(context, clientId) -> int`
  - `PairStore.setPolicy(context, clientId, int) -> boolean`
  - `PairStore.revokeOne(context, clientId) -> boolean`
  - `PairStore.Client.policy`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, assert the sources contain `getPolicy`, `setPolicy`, `revokeOne`, `Policy.allows`, `PairStore.Policy.FULL`, `optString("policy"`, `getPolicy(context`, and that `clientsCard()` contains `"Policy"` and `"Revoke"`. Also assert the migration branch treats missing `policy` as `FULL`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `per-client policy is missing`.

- [ ] **Step 3: Implement `PairStore` policy storage and migration**

Records without `policy` read as `FULL`. `issue()` default overload stores `FULL`. `setPolicy` and `revokeOne` log policy/revoke events.

- [ ] **Step 4: Accept optional policy during pairing**

In `PairingManager.pair`, read `client.policy` as a lowercase string and pass the parsed value to `PairStore.issue`; unknown or absent values map to `FULL`.

- [ ] **Step 5: Enforce policy in RPC dispatch**

In `RpcHandler.process`, after decrypt/auth and before op dispatch, reject operations not allowed by `Policy.allows`. Read ops remain allowed for `READ_ONLY`; write ops require write capability; proxy ops require no-proxy not set.

- [ ] **Step 6: Add client-card controls**

In `MainActivity.clientsCard()`, show a policy label per client and a button that cycles `FULL → READ_ONLY → NO_DELETE → NO_PROXY → FULL`; add per-client Revoke. Keep the existing Revoke all action.

- [ ] **Step 7: Run tests**

Run: `node tests/selftest.mjs` and the javac syntax check.
Expected: PASS.

- [ ] **Step 8: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/PairStore.java android/app/src/main/java/io/latchkey/bridge/PairingManager.java android/app/src/main/java/io/latchkey/bridge/RpcHandler.java android/app/src/main/java/io/latchkey/bridge/MainActivity.java tests/selftest.mjs
git commit -m "feat: per-client policy profiles"
```

### Task 4: Phase A release gate

**Files:**
- Modify: `next-version.properties`, `AndroidManifest.xml`, `ServerRuntime.java`, `README.md`, `docs/PROTOCOL.md`
- Auto-modified: `android/app/src/main/assets/site/*`

- [ ] **Step 1: Bump and document**

Set `versionCode=67`, `versionName=2.9.0`. Document signed releases, `logs --verify`, and client policies in README/PROTOCOL.

- [ ] **Step 2: Commit before build**

```bash
git add -A
git commit -m "release: v2.9.0 trust hardening"
```

- [ ] **Step 3: Build**

Run: `bash scripts/build-apk-nogradle.sh`
Expected: release `v2.9.0+67` published with `RELEASE.sig`.

- [ ] **Step 4: Verify**

Run: `node tests/selftest.mjs`, `node scripts/verify-release.mjs /sdcard/Download/Latchkey/releases/v2.9.0+67`, `sha256sum -c SHA256SUMS`, and `aapt2 dump badging`.
Expected: PASS.

- [ ] **Step 5: Commit generated assets**

```bash
git add -A
git commit -m "chore: refresh discovery assets for v2.9.0"
```

---

## Phase B — Pairing lifecycle (target `2.9.1+68`)

### Task 5: Pairing lock and lifecycle UI (Phase B)

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/PairingManager.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/MainActivity.java` (`assistantCard()`)
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: `PairingManager.createLink`, `invalidate`, `pair`.
- Produces:
  - `PairingManager.isEnabled(Context) -> boolean`
  - `PairingManager.setEnabled(Context, boolean)`
  - `PairingManager.status(Context) -> JSONObject {enabled, active, expiresAt, failures, lockoutUntil}`
  - `PairingManager.cancelLink()`
  - Pair error code `PAIR_CLOSED`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, assert `PairingManager` contains `isEnabled`, `setEnabled`, `status(`, `PAIR_CLOSED`, and `cancelLink`, and that `assistantCard()` contains `"Pairing open"`, `"Pairing closed"`, `"Cancel link"`, and `status(`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `pairing lifecycle is missing`.

- [ ] **Step 3: Implement lifecycle state**

Persist enabled state in `latchkey-pairing`/`pairing_enabled`. `createLink` refuses when closed. `setEnabled(false)` calls `invalidate()`. `status()` reports remaining time and failure count. `pair()` returns `PAIR_CLOSED` when disabled.

- [ ] **Step 4: Implement UI**

In `assistantCard()`, add an Open/Close control, remaining-time text updated by the existing ticker, failure count, and Cancel link button. All changes log `pair/lifecycle` events.

- [ ] **Step 5: Run tests**

Run: `node tests/selftest.mjs` and javac syntax check.
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/PairingManager.java android/app/src/main/java/io/latchkey/bridge/MainActivity.java tests/selftest.mjs
git commit -m "feat: pairing lifecycle controls"
```

### Task 6: Phase B release gate

- [ ] **Step 1: Bump to `2.9.1+68`, update README/PROTOCOL, commit before build.**
- [ ] **Step 2: Build and verify** with `node tests/selftest.mjs`, release verifier, checksums, badging.
- [ ] **Step 3: Commit regenerated discovery assets.**

---

## Phase C — Doctor and assurance (target `2.9.2+69`)

### Task 7: `latchkey doctor` command (Phase C)

**Files:**
- Modify: `client/latchkey.mjs`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: `health`, `ping`, `info`, `logs-verify`, `verifyRelease`, credentials path.
- Produces: `commandDoctor(ctx, args)` and CLI command `doctor`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, assert `clientSource` contains `case 'doctor'`, `commandDoctor`, `credentials.json`, `logs-verify`, and a `doctor` line in `--help`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `doctor command is missing`.

- [ ] **Step 3: Implement the command**

`doctor` runs reachability, authenticated ping, info, log verification, credentials mode check (0600), peer list, and release verification for the current release directory under `/sdcard/Download/Latchkey/releases/` when `RELEASE.sig` exists; otherwise that check is `WARN`. Print `PASS`, `WARN`, or `FAIL` per check and a final summary. Exit nonzero on any FAIL.

- [ ] **Step 4: Run CLI smoke test**

Run: `node client/latchkey.mjs --help` and `node client/latchkey.mjs doctor`.
Expected: help lists `doctor`; doctor runs against the live server.

- [ ] **Step 5: Commit**

```bash
git add client/latchkey.mjs tests/selftest.mjs
git commit -m "feat: latchkey doctor"
```

### Task 8: Assurance tests and SBOM (Phase C)

**Files:**
- Create: `scripts/build-sbom.mjs`
- Create: `docs/sbom.json`
- Modify: `scripts/build-apk-nogradle.sh`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Produces: `buildSbom(root) -> JSONObject` and generated `docs/sbom.json`.
- Program-level checks for malformed JSON, oversized payload constants, and duplicate Content-Length guards in `RpcServer.java`.

- [ ] **Step 1: Write the failing tests**

In `tests/selftest.mjs`, assert `docs/sbom.json` exists, contains entries for `android.jar`, `core-3.5.3.jar`, `aapt2`, `r8.jar`, Node, and contains `MAX_BODY`, `MAX_PAIR_BODY`, and `Content-Length` guards in `RpcServer.java`.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `SBOM is missing`.

- [ ] **Step 3: Implement SBOM generation and guards**

`build-sbom.mjs` records tool name, version, path, and SHA-256 where available. The build script regenerates `docs/sbom.json`. Add the source-level guard assertions for malformed JSON and header limits.

- [ ] **Step 4: Run tests**

Run: `node tests/selftest.mjs`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add scripts/build-sbom.mjs docs/sbom.json scripts/build-apk-nogradle.sh tests/selftest.mjs
git commit -m "test: assurance checks and SBOM"
```

### Task 9: Phase C release gate

- [ ] **Step 1: Bump to `2.9.2+69`, update README, commit before build.**
- [ ] **Step 2: Build and verify** with selftest, release verifier, checksums, badging, and `doctor`.
- [ ] **Step 3: Commit regenerated discovery assets.**

---

## Phase D — Peer access controls (target `2.10.0+70`)

### Task 10: Shared peer capabilities (Phase D)

**Files:**
- Create: `android/app/src/main/java/io/latchkey/bridge/PeerCaps.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/LanStore.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/BtPeerStore.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/RpcHandler.java`
- Modify: `android/app/src/main/java/io/latchkey/bridge/MainActivity.java` (`lanPairsCard()`, `bluetoothPeersCard()`)
- Create: `tests/PeerCapsTest.java`
- Modify: `tests/selftest.mjs`

**Interfaces:**
- Consumes: existing `LanStore.Peer.caps` and `BtPeerStore.Peer`.
- Produces:
  - `PeerCaps.CAP_READ=1`, `CAP_WRITE=2`, `CAP_DELETE=4`, `CAP_LOGS=8`, `CAP_PROXY=16`
  - `PeerCaps.ALL=31`
  - `PeerCaps.label(int caps) -> String`
  - `PeerCaps.allows(int caps, String op) -> boolean`
  - `PeerCaps.parse(String value) -> int`
  - `BtPeerStore.Peer.caps`.

- [ ] **Step 1: Write the failing test**

In `tests/PeerCapsTest.java`, assert `allows(ALL, "rm") == true`, `allows(CAP_READ, "rm") == false`, `allows(CAP_READ | CAP_WRITE, "write") == true`, and `parse("read,write") == 3`. Add selftest source assertions for `PeerCaps.allows` in `RpcHandler.java` and UI references in both peer cards.

- [ ] **Step 2: Run the test to verify it fails**

Run: `javac -cp /opt/android-sdk/platforms/android-35/android.jar -d /tmp/lk-peercaps tests/PeerCapsTest.java android/app/src/main/java/io/latchkey/bridge/PeerCaps.java`
Expected: FAIL because `PeerCaps` is missing.

- [ ] **Step 3: Implement capability checks**

Existing peers without `caps` or with the legacy `15` migrate to `PeerCaps.ALL=31` (legacy `15` includes read/write/delete/logs; add proxy). `RpcHandler` checks `PeerCaps.allows(caps, op)` for LAN and BT before dispatch. Log rejected operations with peer id and op.

- [ ] **Step 4: Implement UI**

In both peer cards, show a capability label and a button that cycles `ALL → READ → READ+WRITE → ALL`. Persist changes and log them.

- [ ] **Step 5: Run tests**

Run: `node tests/selftest.mjs`; then compile as in Step 2 and run `java -cp /tmp/lk-peercaps PeerCapsTest`.
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/PeerCaps.java android/app/src/main/java/io/latchkey/bridge/LanStore.java android/app/src/main/java/io/latchkey/bridge/BtPeerStore.java android/app/src/main/java/io/latchkey/bridge/RpcHandler.java android/app/src/main/java/io/latchkey/bridge/MainActivity.java tests/PeerCapsTest.java tests/selftest.mjs
git commit -m "feat: per-peer capability controls"
```

### Task 11: Phase D release gate

- [ ] **Step 1: Bump to `2.10.0+70`, update README/PROTOCOL, commit before build.**
- [ ] **Step 2: Build and verify** with selftest, release verifier, checksums, badging, and two-device LAN/BT smoke list.
- [ ] **Step 3: Commit regenerated discovery assets.**

---

## Phase E — MCP adapter (target `2.11.0+71`)

### Task 12: MCP stdio adapter (Phase E)

**Files:**
- Create: `client/mcp-adapter.mjs`
- Modify: `client/latchkey.mjs`
- Modify: `tests/selftest.mjs`
- Create: `docs/MCP.md`
- Modify: `README.md`

**Interfaces:**
- Consumes: exported `rpcCall(ctx, op, params)`, existing paired credentials.
- Produces:
  - `startMcpAdapter({stdin, stdout, ctx, allowTools}) -> Promise`
  - CLI: `latchkey mcp-serve [--tools read-only|all]`
  - Tools: `latchkey_info`, `latchkey_list`, `latchkey_stat`, `latchkey_read`, `latchkey_find`, `latchkey_hash`, `latchkey_logs`, `latchkey_write`, `latchkey_mkdir`, `latchkey_delete`.

- [ ] **Step 1: Write the failing test**

In `tests/selftest.mjs`, assert `clientSource` contains `case 'mcp-serve'`, `tools/list`, `tools/call`, `latchkey_list`, and that `docs/MCP.md` exists. Add a driver test that sends `initialize`, `tools/list`, and `tools/call latchkey_write` against a fake stdio pair and asserts write is rejected under the default `read-only` tool set.

- [ ] **Step 2: Run the test to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `MCP adapter is missing`.

- [ ] **Step 3: Implement the adapter**

Use JSON-RPC 2.0 over stdio. `initialize` returns protocol/server info; `tools/list` returns tool schemas; `tools/call` maps tool names to `rpcCall` ops. Default `allowTools=read-only` permits only info/list/stat/read/find/hash/logs. `--tools all` adds write/mkdir/delete, still subject to server-side client policy.

- [ ] **Step 4: Run tests**

Run: `node tests/selftest.mjs` and `node client/latchkey.mjs --help`.
Expected: PASS; help lists `mcp-serve`.

- [ ] **Step 5: Commit**

```bash
git add client/mcp-adapter.mjs client/latchkey.mjs docs/MCP.md README.md tests/selftest.mjs
git commit -m "feat: optional MCP adapter"
```

### Task 13: Phase E release gate

- [ ] **Step 1: Bump to `2.11.0+71`, finalize MCP docs, commit before build.**
- [ ] **Step 2: Build and verify** with selftest, release verifier, checksums, badging, doctor, and MCP smoke test.
- [ ] **Step 3: Commit regenerated discovery assets.**

---

## Completion criteria

- Phases A–E are released in order, each with an immutable version directory.
- Every task ends with a passing `node tests/selftest.mjs`.
- Existing paired clients and peers retain `FULL`/`ALL` behavior after migration.
- No task introduces AndroidX, Gradle, root, Shizuku, cloud, or a public listener.
