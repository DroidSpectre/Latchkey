# Review: Latchkey 1.3.0-C (build 20) and LAN/QR Pairing Package

## Resolution addendum (2026-11-08)

This addendum records what was done after the review. It does not rewrite the
original findings below.

- The external package was **not** copied or merged. The LAN bridge was
  implemented directly in our tree as 2.0.0+21, using our existing `RpcHandler`,
  `Crypto`, `EventLog`, and Keystore patterns.
- Fixed in the implementation: a 32-hex client id is generated from 16 random
  bytes; the guest supplies a stable id that the host stores as the peer id;
  the claim body is capped at 64 KiB; LAN requests cannot call `lan-*`; unknown
  paths and `/health` return 404; source addresses must be private IPv4; the
  inner `ok:false` survives the coordinator proxy.
- User decisions that override the draft's open questions: TLS 1.2+ (not
  plaintext), port 39403, QR/camera pairing, **full access for LAN peers**,
  coordinator proxy with no key export, and no biometric gate on showing the
  QR (the dialog uses `FLAG_SECURE` and a 120 s countdown instead).
- Deliberate implementation deviations: bind `0.0.0.0` with a private-source
  filter; legacy Camera API; no mDNS; no per-IP rate limiter; no client
  certificate; single-use offers only.
- On-device LAN verification (two phones, QR scan, proxy RPC, revocation,
  hotspot) is still pending. The APK and source were built and statically
  verified; `tests/selftest.mjs` passes.
- The "Open questions" section below is retained for history; the decisions
  above are authoritative for 2.0.0+21.

Review date: 2026-11-07
Sources:
- GitHub `https://github.com/DroidSpectre/Latchkey`, branch `main`, HEAD `492da1ec48bc7ed7e8f856dc1c55166f1b1e8611`
- `LatchKey-1.3.1-LAN-QR-Pairing-Package.md` (2112 lines, quoted line numbers refer to this file)
- Reference tree: `/root/Latchkey` (v1.2.3+19)

Scope: read-only review. No source changes have been made. This document is the
file-by-file defect and patch plan required before integration.

Severity legend:
- **S0** build or runtime blocker; the feature cannot work as written.
- **S1** security defect or violation of the approved threat model.
- **S2** correctness, robustness, or denial-of-service issue.
- **S3** plan gap, documentation, or polish.

---

## 0. Executive summary

The 1.3.0-C tree is a **UI-only migration** on top of `1.2.3-grok+19`, which is
`1.2.2+18` plus a portability change. Every backend file is byte-identical to
our tree except the version string. The 1.3.0-C tree **does not contain our
v1.2.3+19 persistent-client fix** and would regress it if adopted wholesale.

The LAN/QR package is a serious first draft with a sound identity and token
model, but it is **not shippable**:

1. It cannot compile or build against the actual 1.3.0-C source (four compile
   errors, one wrong version property, one service-scope error, one wrong build
   variable set).
2. Even after compiling, pairing cannot succeed because `claim` hashes the
   base64 token string while `createOffer` hashed the raw token bytes. Every
   claim returns `403 BAD_TOKEN`.
3. On Android 9+ the scanner's `HttpURLConnection` claim is blocked by the
   default cleartext-traffic policy (no `usesCleartextTraffic` or network
   security config exists).
4. The claim sends the token in cleartext, allowing a same-LAN attacker to
   sniff and race the claim for full RPC access. This is exactly the attack the
   approved plan chose TLS to prevent.
5. It violates most of the plan's trust requirements: no host approval, no
   read-only default, no per-peer capabilities, no LAN peer cap, the legacy
   loopback key is accepted on the LAN listener, `/health` is exposed on LAN,
   the QR is not `FLAG_SECURE`, and there is no coordinator proxy.

Recommendation: keep `/root/Latchkey` (1.2.3+19) as canonical; port the
1.3.0-C UI as a separate 1.3.0+20 release; implement LAN/QR as 2.0.0+21 after
fixing the defects below and either adopting TLS (plan) or obtaining explicit
sign-off for an encrypted-claim redesign.

---

## 1. Repository and lineage

### 1.1 Contents

The repository is an archive dump, not a clean source repository:

- `source/` — 1.3.0-C / versionCode 20 tree, no LAN code.
- `apk/Latchkey-v1.3.0-C+20.apk` — SHA-256
  `f5aa7ff874592de0d197d86405b927c6258d87a4766be1038bac0975eb69f855`,
  120,849 bytes, signed by `2C:70:68:80:41:CE:AA:9E:...`.
- `LatchKey-1.3.1-LAN-QR-Pairing-Package.md` — the only LAN/QR material.
- `LatchKey_v1.2.3_grok-source-and-apk.tar.gz`, `LatchKey_v1.2.4_grok_(20).zip`,
  `Latchkey-v1.2.0+15.apk`, `Latchkey-v1.2.2+18-source.tar.gz`,
  `LocalBridge-source-2026-10-24.tar.gz`, `LocalKey-1.3.0-source-and-apks.zip`
  — historical archives. The `v1.2.4_grok_(20)` zip contains 1.3.0-C+20.
- No `SECURITY_REPORT.md` for 1.3.0-C; `BUILD_VERIFICATION.txt` states the
  build was not tested on a device.

### 1.2 Lineage

- `1.2.2+18` — last release in the repository's own chain.
- `1.2.3-grok+19` — build-path-only portability change; **versionCode 19
  collides with our 1.2.3+19**. SHA-256 `736e8930...`. Our build 19 is
  `1.2.3+19`, SHA-256 `7c66831a...`. These are different binaries with the
  same versionCode; only one may be installed.
- `1.3.0-C+20` — LocalKey variant-C UI (programmatic `Ui.java`), new signing
  key, no backend or client fixes.

### 1.3 What is salvageable

- `MainActivity.java`, `Ui.java`, drawables, colors, and theme changes: portable
  to our tree; the backend methods they call are unchanged.
- The LAN identity/token/ECDH design: usable as a base after the fixes below.
- Nothing else: the 1.3.0-C build artifacts and version names are not
  adoptable and must not be installed over our app.

---

## 2. Build-spec compliance

| Requirement | Status | Detail |
|---|---|---|
| Unique monotonic versionCode | FAIL | `1.2.3-grok+19` reuses 19; two different build-19 binaries exist |
| Semantic versionName | FAIL | `-grok`, `-C` suffixes; mirrored into `ServerRuntime.VERSION` and the client |
| Upgrade-compatible signing | FAIL | 1.3.0-C uses `2C:70:68:80...`; our installed app uses `5C:57:95:52...`; installing 1.3.0-C requires uninstall, which wipes the legacy key and all pairings |
| Ledger correctness | FAIL | `VERSIONS.md` row 19 out of order; row 20 appended outside the table |
| Docs describe the artifact | FAIL | `source/README.md` line 18 says SHA `736e...` and 108,543 bytes; root README says 104,471 bytes; actual APK is `f5aa...`, 120,849 bytes |
| Per-release report | FAIL | No `SECURITY_REPORT.md` for 1.3.0-C; verification file says no device run |
| Tests | FAIL | No LAN/QR tests, no new selftest cases |
| Release naming | FAIL | `v1.2.4_grok_(20)` archive contains 1.3.0-C+20 |
| Source matches APK | UNVERIFIED | The archives were not rebuilt from the published tree in this review |

### 2.1 Version fields in the QR package

The package proposes:

```
version=1.3.1
versionCode=21
```

`scripts/build-apk-nogradle.sh` reads `versionName=` and `versionCode=`
(lines 107-108), cross-checks `AndroidManifest.xml` and
`ServerRuntime.VERSION`, and aborts on mismatch. The package updates only the
properties file and uses the wrong key, so the build aborts with
`VERSION MISMATCH`. It also does not update the manifest or the client
`CLIENT_VERSION`.

**Patch plan**

- Use `versionName=2.0.0`, `versionCode=21` for the LAN build; if the UI is
  released separately, use `versionName=1.3.0`, `versionCode=20` first.
- Update `AndroidManifest.xml`, `ServerRuntime.VERSION`, and
  `client/latchkey.mjs` `CLIENT_VERSION` in the same commit.
- Add the ledger row, release notes, `SECURITY_REPORT.md`, and test matrix.
- Record `1.2.3-grok+19` and `1.3.0-C+20` as foreign/rejected artifacts; note
  the signing-key mismatch.

---

## 3. File-by-file review of the LAN/QR package

Line numbers in this section refer to `LatchKey-1.3.1-LAN-QR-Pairing-Package.md`.

### 3.1 `LanQrPayload.java` (lines 47-206)

**S0/S1 defects**

1. **IP validation is prefix-only.** `PRIVATE_V4.matcher(ip).find()` at line
   134 uses a pattern anchored with `^` (lines 70-73), so it accepts
   `10.evil.example`, `192.168.1.5.attacker.test`, and similar. The subsequent
   `new URL("http://" + payload.ip + ...)` at line 950 can resolve and connect
   off-LAN. The allowlist also includes `169.254/16` (link-local) and
   `100.64/10` (carrier-grade NAT, i.e. the cellular range), both of which the
   plan explicitly excludes.
2. **Token length is a range, not the exact size.** Lines 149-151 accept
   16-64 bytes; the server expects exactly 32 bytes (43 base64url chars).
   A scanner must reject anything that is not exactly 32 bytes.
3. **Public-key validation is weak.** Lines 152-154 accept 60-140 bytes;
   `KeyFactory` is the only check. Validate that the decoded payload is an
   uncompressed P-256 point (`0x04` + 64 bytes) or a canonical compressed point
   (`0x02`/`0x03` + 32 bytes), and normalize to uncompressed before pinning.
4. **Identity metadata is unsanitized.** `id` is any 8-64 chars (line 147);
   the host expects lowercase hex (32 chars). `nm` (lines 148, 176-178) accepts
   control characters and any 1-64 chars. Constrain `id` to
   `[0-9a-f]{32}` and strip control characters from `nm`.
5. **Whole-payload size is unbounded before base64 decode.** A multi-megabyte
   QR string is decoded first; cap the input at 4 KiB.

**S2/S3 defects**

6. The error message includes the attacker-controlled IP (line 135); it is
   displayed verbatim in a toast (`ScanActivity` line 1715). Sanitize and
   truncate before display.
7. `exp` is accepted without a clock-skew allowance; the host enforces its own
   TTL, so this is display/UX only. Allow ±120 s and always rely on the host.
8. The temporary decode buffer is wiped only on failure (lines 195+); wipe on
   success too.
9. `v` is only checked for equality with 1 (line 144); define the rejection
   message and keep forward compatibility explicit.

**Patch plan**

- Replace the regex with a strict IPv4 parser: exactly four decimal octets,
  0-255, no leading zeros, no hostname (reject any non-digit/dot), and only
  10/8, 172.16/12, 192.168/16. Reject loopback, multicast, 0/8, 169.254/16,
  and 100.64/10.
- Require exactly 32 token bytes.
- Decode and validate the point; store the canonical uncompressed encoding.
- Sanitize `id`/`nm`; cap the raw payload.
- Add `decodeStrict` tests for every rejected form.

### 3.2 `LanNetwork.java` (lines 210-314)

**S1 defect**

1. **Wrong interface on dual-network devices.** `hotspotAddress` (lines
   290-296) returns the first candidate's first site-local address. A phone
   connected to home Wi-Fi while also running a hotspot can return the home
   Wi-Fi address; the QR then points the peer at an address the peer cannot
   reach, and the host may bind the wrong network. The plan requires selecting
   the interface the peer is on.

**S2 defects**

2. `sameSubnet` (lines 262-271) accepts a prefix length of 0 (any IPv4) and
   does not reject invalid prefixes. Clamp to 8-30 or fail closed.
3. `toInt` returns 0 for invalid input; `sameSubnet` guards `a != 0 && b != 0`,
   but a legitimate `0.0.0.0` is rejected rather than diagnosed. Fine, but
   return an explicit error.
4. The address is sampled once at offer time; if the hotspot/Wi-Fi address
   changes, the running listener keeps the old address and the QR is stale.
   Add a network callback or a periodic re-check.

**Patch plan**

- Enumerate all candidates and prefer the AP/tether interface (`swlan*`,
  `ap*`) over `wlan*`; if more than one candidate remains, show a picker in
  the QR dialog.
- Return a `Candidate` object with interface name, address, and prefix.
- Keep the selected address with the listener; restart the listener on change.
- Add a unit test for dual-network and /0 cases.

### 3.3 `LanIdentity.java` (lines 318-442)

**S1 defect**

1. **Silent identity rotation.** `seedIfNeeded` (lines 388-394) generates a new
   identity when the Keystore value is missing or unreadable and ignores the
   `commit` result. If the Keystore key is invalidated, the app silently uses
   an ephemeral identity; every previously issued QR pin becomes wrong with no
   revocation event. `pub()` (lines 341-346) can trigger this just by opening
   the pairing dialog.

**S2 defects**

2. `unwrap` has no blob length check (lines 434-440); a short blob reaches
   `doFinal` with a negative length and throws an opaque exception. Fail with
   a clear message.
3. `decodePoint` (lines 363-380) checks the format byte but not the point's
   validity; `KeyAgreement` is the practical on-curve check. Document this and
   catch the failure at the call site.
4. `cached` is not cleared on rotation; `getOrCreate` is synchronized, so
   correctness is fine, but add an explicit `rotate()` for key rotation and
   invalidate all peer pins in the same operation.

**Patch plan**

- Distinguish "no identity yet" from "identity unreadable"; only generate on
  the former. On the latter, surface a clear error and require the user to
  rotate identity and re-pair peers.
- Check `commit`; never use an unpersisted identity for a QR.
- Add a 12-byte minimum blob check.
- Add `rotateIdentity(context)` that replaces the key and records a rotation
  event; invalidate `LanPairingManager` offers on rotation.

### 3.4 `LanStore.java` (lines 446-713)

**S1/S2 defects**

1. **No peer cap.** The plan caps LAN peers at 8. `issueInbound` appends
   without a limit, so a user can pair unlimited peers; the UI has no count.
2. **No capabilities.** Every peer gets full read/write/delete and event-log
   access. The plan requires read-only by default and per-peer
   read/write/delete/log grants.
3. **No last-seen and no socket revocation.** `revoke` (lines 663-678)
   removes the record but does not close active connections; a revoked peer's
   open socket remains usable until it closes. Add a socket registry keyed by
   `clientId` in `LanServer` and close on revoke.
4. **No `lastSeen`/`createdAt` persistence.** Add fields and update
   (throttled) on each successful RPC; the plan requires last-seen display.
5. **Duplicate `cid` records.** `issueInbound` replaces only by `peerId`
   (lines 617-628); a re-pair from a different peerId with the same `cid`
   leaves two records. Clean up by `cid` or enforce uniqueness.
6. **Metadata is unauthenticated.** The JSON fields (`name`, `lastSeen`, `fp`)
   can be edited; the key is GCM-protected but the metadata is not. Low risk;
   either HMAC the metadata or document that it is UI-only.

**S3 defects**

7. `fp` is stored but unused. In the TLS design it should be the server SPKI
   pin; in the ECDH design remove it or use it for post-claim consistency.
8. `list` returns an entry with a null key for malformed JSON (line 519);
   skip malformed records and log them instead.
9. `commit` always returns null; document or return a boolean.
10. `wrap` leaves the caller's `key` array unzeroed; zeroize after use.
11. No store schema version; add `"v":1` and fail closed on unknown versions.

**Patch plan**

- Add `MAX_PEERS=8` with a `PEER_LIMIT` error; surface in the UI.
- Add a `caps` object per peer (`read`, `write`, `delete`, `logs`), default
  read-only; enforce in `RpcHandler`/`FileApi`.
- Add `createdAt`, `lastSeen`, and a `revokeAll` helper.
- Add a `clientId -> socket` registry in `LanServer`; close on revoke.
- Deduplicate by `cid`; version the store; zeroize key arrays.

### 3.5 `LanPairingManager.java` (lines 717-1106)

**S0 defect**

1. **Token hash mismatch.** `createOffer` stores `Crypto.sha256(token)` over
   the raw 32 bytes (line 797). `claim` computes
   `Crypto.sha256(token.getBytes(UTF_8))` over the 43-char base64url string
   (line 856), compares it with the raw hash (line 881), and uses it as the
   HKDF salt (line 902). The scanner hashes the raw bytes (line 985).
   Result: every claim returns `403 BAD_TOKEN` after five attempts and locks
   out; even if the compare were bypassed, the session keys would differ.

   Fix (choose one canonical form; prefer raw bytes):
   ```java
   byte[] tokenBytes = Base64.getUrlDecoder().decode(token);
   byte[] incomingHash = Crypto.sha256(tokenBytes);
   Arrays.fill(tokenBytes, (byte) 0);
   ```
   The scanner already sends the base64url string; `claim` decodes it before
   hashing, matching `createOffer` and `performClaim`.

**S1 defects**

2. **Cleartext claim.** `performClaim` posts the token, peer public key, host
   id, and name to `http://<ip>:39402/pair/claim` (line 945). Any same-LAN
   peer (WPA2 hotspot peers share the PSK; ARP spoofing on home Wi-Fi) can
   sniff the claim, race it with its own `pk`/`id`, win the single-use token,
   and obtain full RPC access; the legitimate scanner sees `NO_LINK`. The pin
   check happens only on the response (lines 972-976), so it cannot prevent
   the outbound leak. This is the exact threat the plan's TLS mandate
   addresses.
3. **Android cleartext policy blocks the claim.** The app targets SDK 35 and
   sets neither `android:usesCleartextTraffic="true"` nor a network security
   config (verified in `AndroidManifest.xml`). `HttpURLConnection` to
   `http://192.168.x.x:39402` throws
   `UnknownServiceException: CLEARTEXT communication ... not permitted by
   network security policy`. The server is a raw `ServerSocket` and is
   unaffected; the in-app scanner is the blocked side. This is a second
   independent reason the claim cannot succeed as written.
4. **No forward secrecy.** Both sides use long-term static identity keys for
   ECDH. A recorded claim (which contains the token) plus later compromise of
   either identity key yields the session key. TLS with ephemeral ECDHE (the
   plan) fixes this.

**S2 defects**

5. **Redirects are followed.** `HttpURLConnection` defaults to following
   redirects; a hostile/compromised peer can redirect the token to another
   host. Call `setInstanceFollowRedirects(false)` and verify the connection
   URL host/port.
6. **Null error stream.** `readFully` (lines 1076-1086) does not handle a null
   stream; a bodyless error response throws NPE and is reported as "could not
   reach the peer". Return an empty string for null.
7. **Token burn is a DoS lever.** The token is burned before the ECDH
   (line 894) but after length checks; a malformed `pk` (valid base64, bad
   point) burns the offer and forces a re-scan. Validate the point and the
   client id shape before burning, then burn atomically before storing.
8. **Offer invalidation is not token-scoped.** `invalidate()` (lines 815-821)
   always clears the current offer. `MainActivity` schedules it with
   `handler.postDelayed(..., 120000)` (lines 2011-2016) and calls it from
   `onDismiss` (line 2004). A timer from QR1 can fire after QR2 is displayed
   and clear QR2. Fix: capture the offer token and add
   `invalidateIfCurrent(token)`, cancel the callback on dismiss/new offer, and
   compute the delay from the payload `exp`.
9. **No response `id` check.** `performClaim` accepts any `cid` matching
   `[a-f0-9]{16,64}` (line 979); it should equal
   `clientIdFor(hostId, peerId)`. Add the check.
10. **Fingerprint definition.** `fingerprint` hashes the first 32 bytes of the
    encoded point (line 1060), not the full point or SPKI. Both sides agree,
    so it works, but it is not a standard SPKI pin; document it or switch to
    SHA-256 of the X.509 SPKI for TLS.
11. **HKDF hygiene.** `hkdfExpand` leaves `t` unzeroed and `hkdfExtract`
    leaves `prk` unzeroed on the error path; minor, but zeroize.
12. **No tests.** Add known-answer tests for HKDF and the token hash.

**Patch plan**

- Fix the token hash as above; add a selftest vector.
- Replace the HTTP claim with TLS 1.2+ (preferred; plan) or an ECIES-encrypted
  claim to the QR public key; in either case the token must not travel in
  cleartext.
- Disable redirects; cap the response; handle null streams; verify `cid`.
- Validate `pk` before burning; burn atomically; token-scope invalidation.
- Add HKDF/token tests and zeroization.

### 3.6 `LanServer.java` (lines 1110-1447)

**S0 defects**

1. `BuildInfo.versionName` (line 1297) does not exist; use
   `ServerRuntime.VERSION`.
2. `ServerRuntime.uptime()` (line 1299) does not exist; the actual method is
   `uptimeMs()` (`ServerRuntime.java:63`).

**S1 defects**

3. **Legacy loopback key accepted on LAN.** When the `x-latchkey-client`
   header is missing, `RpcHandler` falls back to the loopback key
   (lines 1328-1337; `RpcHandler.java:61-69`). The plan says the loopback key
   is never accepted on LAN. Fix at the handler level with an explicit scope:
   - `RpcHandler.handle(request, ..., Scope.LAN)` resolves only `LanStore`
     and rejects a missing/empty client id with 401; or
   - a separate `LanRpcHandler` that never consults `PairStore`.
4. **`/health` is exposed on LAN.** Lines 1293-1301 return version, port,
   uptime, and counts. The plan forbids `/health` on LAN. Remove it or require
   a peer key; keep `/health` loopback-only.
5. **`/pair/claim` always returns HTTP 200.** Lines 1304-1317 write 200
   regardless of `result.ok`. Map: 200 success, 400 malformed, 403 bad token,
   429 locked, 409 limit, 503 unavailable. The scanner should check status
   and body.
6. **No LAN scope for logs.** `RpcHandler` handles `logs`/`logs-clear` before
   `api.handle` (lines 111-118); a LAN peer can read and clear the event log.
   The plan says deny `logs` to LAN peers by default.
7. **Bind is 0.0.0.0.** Line 1149 binds all interfaces; only the Host-header
   check limits reachability. Bind to the selected private address
   (`new ServerSocket(port, backlog, bindAddress)`) as defense in depth.

**S2 defects**

8. **Pre-auth 8 MiB body limit.** Lines 1359-1373 allow 8 MiB per connection
   before authentication; two workers allow 16 MiB. Use 64 KiB for
   `/pair/claim` and the existing 8 MiB only for authenticated `/rpc`.
9. **Slowloris.** `setSoTimeout(30s)` is per read; a peer can hold a worker
   for 30 s per byte. Add an absolute request deadline (e.g., 45 s) and a
   hard cap on concurrent connections.
10. **Unbounded worker queue.** A fixed pool of 2 with an unbounded queue lets
    a connection flood queue sockets. Use a bounded queue/semaphore (e.g., 16)
    and close excess connections with 503.
11. **Duplicate headers are overwritten.** Lines 1268-1281 silently keep the
    last value. Reject duplicate `Content-Length` and
    `x-latchkey-client`, and reject conflicting `Transfer-Encoding`.
12. **No `Expect: 100-continue` handling.** A client that sends `Expect`
    waits for a 100 response; the server reads the body and can deadlock until
    the timeout. Reply `417 Expectation Failed` or send `100 Continue`.
13. **No per-IP rate limit.** Add a small token bucket for claim attempts and
    auth failures; the global 5/60 s lockout protects the token but not the
    service.
14. **No socket registry.** `Client` stores only `(socket, remote)` (lines
    1169-1180); add `clientId` and a registry for revocation and per-peer
    connection caps.
15. **`stop()` does not close active clients.** Lines 1185-1200 close only the
    listener; track and close active sockets.
16. **IP metadata logging.** The accept path logs `ip:port` (line 1182); add
    an opt-in debug flag if the privacy posture requires no IP logging.
17. **HTTP reason table** lacks 409/413/429/503; add for clarity.
18. **`requestLine.split(" ")`** accepts malformed spacing; validate exactly
    method/path/version.

**Patch plan**

- Fix the two compile errors.
- Add a `Scope` parameter to `RpcHandler`; reject null client id on LAN; deny
  `logs`; enforce per-peer caps.
- Remove `/health` from the LAN path.
- Map claim status codes; add endpoint-specific body limits, an absolute
  deadline, and a bounded connection semaphore.
- Bind to the selected address; add a socket registry and close on revoke.
- Add TLS (plan): `SSLContext` with a self-signed P-256 certificate whose
  SPKI hash is in the QR; require TLS 1.2+.
- Add request/response size caps and tests for malformed requests.

### 3.7 `ScanActivity.java` (lines 1455-1829)

**S0 defect**

1. **Missing `import android.graphics.ImageFormat`.** `ImageFormat` is used at
   lines 1567-1569 but is absent from the imports (1458-1470). Compile fails.

**S2 defects**

2. **Handler initialization order.** `reader.setOnImageAvailableListener(...,
   cameraHandler)` (lines 1570-1583) runs before `startBackgroundThread()`
   (line 1585) assigns `cameraHandler`. A null handler is accepted by the API
   and means "an arbitrary thread", so the preview callback can run on a
   binder thread. Initialize the handler first.
3. **Y-plane stride assumption.** The luminance copy (lines 1688-1690) uses
   the row stride but ignores `pixelStride`; a device with `pixelStride != 1`
   produces a skewed image and decode failures. Copy per pixel or use zxing's
   planar source with both strides, and fall back to `RGBLuminanceSource` on
   unusual formats.
4. **Rotation 270 handled as 90.** `rotate90` (lines 1671-1674) is applied for
   both 90 and 270; QR decoding is rotation-tolerant, but the preview and
   bounding boxes are wrong. Implement `rotate270`.
5. **Token left in memory on failure.** `payload.wipe()` is called only on
   success (line 1730); wipe in `finally` after the claim completes.
6. **Double-decode race.** `claiming` is set before decoding (line 1705), so a
   malformed QR logs the user out of the scanner until they re-open; reset is
   handled, but confirm `reopen()` is safe when the camera is already closed.
7. **Camera permission denial is terminal** (lines 1608-1614); offer a
   settings deep link.
8. **QR decode runs on the UI thread** (lines 1711-1715). Move it to the
   camera/background thread and post only the result.
9. **`rotate90` allocates a new image per frame**; acceptable but note the GC
   churn on low-end devices.

**Positive:** the claim itself is correctly run on a background thread (lines
1721-1722); there is no `NetworkOnMainThreadException`.

**Patch plan**

- Add the import; initialize the thread before the listener; handle
  `pixelStride` and 270° rotation.
- Move decode off the UI thread; wipe payload in `finally`.
- Add a permission rationale with a settings link.

### 3.8 `RpcHandler` patch (lines 1833-1860)

**S1 defect**

1. The fallback chain still accepts a loopback client id on LAN if the caller
   supplies one (see 3.6.3). The patch must be scope-aware, not a fallback.

**S2 gaps**

2. No capabilities: `logs`/`logs-clear` are handled before `api.handle` and
   are not scoped; LAN peers can read/clear logs.
3. `FileApi` never sees the caller identity, so per-peer read/write/delete
   grants cannot be enforced. Introduce a `Caller { scope, cid, peerId, caps }`
   and pass it to `api.handle`; thread it into `FileApi` operations.
4. The LAN key is zeroed (`temporary`), which is correct; keep that behavior
   for both scopes.

**Patch plan**

- Add `Scope` and `Caller`; reject null client on LAN; deny logs unless
  granted; enforce caps in `FileApi`; keep key zeroization.
- Add tests for: loopback key on LAN, LAN cid on loopback, missing header,
  revoked peer, read-only peer, logs denied.

### 3.9 `AndroidManifest.xml` patch (lines 1864-1880)

**S0/S1 gaps**

1. **Cleartext claim is blocked.** No `usesCleartextTraffic` and no network
   security config; see 3.5.3. If the claim remains HTTP, add a
   `network_security_config.xml` that permits cleartext (app-wide, because
   CIDR cannot be expressed) or, better, use TLS and leave the default.
2. **`ACCESS_NETWORK_STATE` missing** if a network callback is added for LAN
   address changes.
3. `uses-feature android.hardware.camera` should be `required=false` to avoid
   filtering on devices without a camera (the app is sideloaded, but the
   manifest should be correct).
4. `ScanActivity` should be `exported="false"` and have an explicit
   orientation/theme; confirm the intent is not externally launchable.

**Patch plan**

- Add `CAMERA`, `uses-feature required=false`, `ACCESS_NETWORK_STATE`,
  `ScanActivity exported=false`.
- TLS removes the cleartext configuration; if HTTP is retained, add the
  config and document the broader allowance.
- No `FOREGROUND_SERVICE_CAMERA` is needed because the camera is used from a
  visible activity, not the service.

### 3.10 `MainActivity` patch (lines 1884-2024)

**S0 defect**

1. **`toast(...)` does not exist in `MainActivity`.** The patch calls
   `toast("Could not create...")` at line 1969; `MainActivity` uses
   `Toast.makeText` inline and has no helper. Add a helper or inline the call.

**S1 defects**

2. **QR dialog is not `FLAG_SECURE`.** The plan requires it; screenshot
   malware can steal a live token. Set
   `dialog.getWindow().setFlags(FLAG_SECURE, FLAG_SECURE)` in
   `setOnShowListener`.
3. **No countdown and no screen-on flag.** Add a countdown `TextView` updated
   every second and `setKeepScreenOn(true)` on the dialog window; cancel on
   dismiss.

**S2 defects**

4. **Stale auto-invalidate timer.** See 3.5.8; the timer calls `invalidate()`
   with no token. Cancel the callback on dismiss and on new offers; use
   `invalidateIfCurrent(token)` and the payload `exp`.
5. **No LAN status/toggle/peer list.** The section is always visible; it does
   not show running/stopped, the selected IP, the peer count, last-seen, or a
   revoke action. Add a LAN card: toggle, address picker, peer list with
   last-seen and revoke, and the 8-peer cap.
6. **`LAN_PORT` duplicates the port.** Use a single `LanServer.PORT` constant;
   decide 39402 vs 39403 (the plan says 39403).
7. **`hotspotAddress` may pick the wrong interface** (3.2); show all
   candidates and let the user choose.
8. **Raw `Button`/`LinearLayout` in `buildLanSection`** instead of the `Ui`
   component kit; inconsistent styling and accessibility. Use `Ui` components,
   content descriptions, and the existing theme.
9. **No camera permission entry point check.** If the permission is denied,
   the Scan button should explain and link to settings.
10. **QR bitmap lifetime** is fine, but recycle it on dismiss if the dialog is
    reused (it is not).

**Patch plan**

- Add the `toast` fix, `FLAG_SECURE`, countdown, keep-screen-on.
- Token-scope the timer; compute the delay from `exp`.
- Add the LAN card with toggle/status/address/peer list/revoke; use `Ui`.
- Add accessibility labels and a permission link.

### 3.11 `LatchkeyService` patch (lines 2028-2057)

**S0/S2 defects**

1. **Missing `lanServer` field.** The snippet references `lanServer` without
   declaring it; add `private static volatile LanServer lanServer;`.
2. **Scope/order.** `handler` is a local variable inside the start block
   (`LatchkeyService.java:117`); insert the LAN start after `handler` is
   assigned and after `server.start`, or use a `startLan()` helper.
3. **Later `START_STICKY` skips LAN.** The snippet starts LAN only when
   `server == null`; a subsequent sticky start with a live server never
   starts LAN. Start LAN on every start if it is not running.
4. **No stop path.** Patch `stopServer`/`onDestroy` to call `lanServer.stop()`
   and null the field.
5. **No network-change handling.** If the AP/Wi-Fi address changes, the
   listener keeps the old bind address. Add a network callback or a periodic
   check and restart; surface failures in the notification/UI.
6. **No LAN state in the notification.** The plan wants the peer count and
   LAN status visible; update the foreground notification (second line or a
   separate channel).
7. **No LAN toggle.** Add a persisted preference and start/stop the listener
   accordingly; the default should be off until the user enables it.

**Patch plan**

- Declare the field; start/stop in `startServer`/`stopServer`/`onDestroy`;
  handle sticky restarts; add a network callback; update the notification;
  add the toggle.

### 3.12 Build integration (lines 2061-2084)

**S0/S2 defects**

1. **zxing download is unpinned.** A build-time network fetch is a supply
   chain risk and breaks offline/reproducible builds. Vendor
   `libs/core-3.5.3.jar`, pin the SHA-256, and include it in the source
   tarball.
2. **Wrong build variables.** The doc's D8 snippet uses `$OBJ` and
   `$DEX_OUT`; the actual script uses `$OUT/classes` and `$OUT/dex`
   (`scripts/build-apk-nogradle.sh:84-96`). Add the jar to `javac -cp` and to
   the D8 input list.
3. **License notice.** Apache-2.0 requires the license/NOTICE in the
   distribution; add it to the source tarball and docs.
4. **APK size.** zxing core adds roughly 2.5 MB; note it in the release.
5. **No Dockerfile change is needed** unless the tests require it; the doc's
   optional Docker patch is unnecessary.

**Patch plan**

- Vendor and pin the jar; update `javac`/D8; add the license; verify the
  APK contains `com/google/zxing`; build offline; record the hash.

### 3.13 Client integration (lines 2097-2099)

**S1/S3 gap**

The package says "a flag like `--lan <peerId>` is enough". That is not true.
The outbound LAN key is stored app-private in `LanStore` (Keystore-wrapped);
the Termux/Node client cannot read it, so it cannot encrypt LAN RPCs. The
plan's coordinator proxy (gate G3) is unimplemented.

**Patch plan**

Implement the coordinator proxy (recommended):

- Add loopback RPCs: `lan-list`, `lan-rpc` (peer, op, path/body), `lan-revoke`.
- The app resolves the peer's outbound key, performs the LAN RPC (TLS), and
  returns the plaintext response to the loopback client.
- Authorize the proxy to the paired loopback assistant only; enforce the
  peer's caps; never expose `logs` unless granted.
- Add `--peer <id>` routing to `client/latchkey.mjs`; no LAN secrets in the
  client.
- Alternative (not recommended): export the outbound key; it moves the key
  out of the Keystore-wrapped store and into the client's file.

### 3.14 Tests and documentation

**Gaps**

- No unit tests for IP validation, token/HKDF vectors, store wrap/unwrap,
  HTTP parsing/status codes, or scope enforcement.
- No two-device matrix.
- No protocol update; the package drifts from `docs/LAN_PAIRING_PLAN.md`
  (port, header, AAD, payload, TLS).
- No `SECURITY_REPORT.md`, no `SECURITY.md` update, no `PLAN.md`/`VERSIONS.md`
  row.

**Patch plan**

- Unit tests: `LanQrPayloadTest` (all rejected IP forms), `LanPairingTest`
  (token/hash/HKDF vectors), `LanStoreTest` (cap/caps/revoke), `LanServerTest`
  (status codes/limits), `RpcHandlerTest` (scope).
- Selftest additions: loopback unaffected; LAN disabled by default; LAN
  toggle; peer cap.
- Two-device matrix: hotspot + Wi-Fi; wrong/expired token; five failures;
  re-pair; revoke; cap; cellular-only; VPN; dual-network; rotation; denied
  camera; cleartext policy; background/foreground; service restart; IP
  change; AP isolation; screenshot/countdown.
- Docs: align the plan and protocol to the final design; update
  `SECURITY.md`, `PLAN.md`, `VERSIONS.md`, `README.md`,
  `SECURITY_REPORT.md`, `PROTOCOL.md`.

---

## 4. Consolidated security findings

| # | Severity | Finding | Fix |
|---|---|---|---|
| 1 | S1 | Plaintext claim leaks the token to same-LAN attackers; race yields full RPC access | TLS 1.2+ (plan) or ECIES claim; never send the token in cleartext |
| 2 | S1 | No host approval, no read-only default, no per-peer capabilities | Approval dialog + caps; default read-only; deny logs |
| 3 | S1 | Legacy loopback key accepted on LAN | Scope-aware handler; reject null client on LAN |
| 4 | S1 | QR dialog is not `FLAG_SECURE`; no countdown | Set window flags; add countdown |
| 5 | S1 | IP validation accepts hostnames/DNS, link-local, and CGNAT | Strict IPv4 literal + private ranges only |
| 6 | S1 | No forward secrecy (static ECDH both sides) | TLS with ephemeral ECDHE |
| 7 | S1 | Silent identity rotation can invalidate pins without notice | Explicit rotation; fail closed on unreadable identity |
| 8 | S2 | No peer cap/last-seen/socket-close-on-revoke | Store cap; last-seen; socket registry |
| 9 | S2 | `/health` exposed on LAN | Loopback only |
| 10 | S2 | Claim returns 200 for errors; header duplication; 8 MiB pre-auth; slowloris; 2 workers | Status mapping; strict headers; endpoint caps; deadline; semaphore |
| 11 | S2 | QR auto-invalidate timer clears newer offers | Token-scoped invalidation; cancel timer; use `exp` |
| 12 | S2 | Redirects followed; null error stream; no cid check | Disable redirects; null-safe read; verify cid |
| 13 | S2 | `pixelStride`/270° rotation; handler init order | Fix strides/rotation/order |
| 14 | S2 | zxing downloaded unpinned | Vendor + pin + license |
| 15 | S3 | Port/header/AAD/payload drift from plan | Align code or revise plan |

Confirmed non-issues (avoid false positives):

- The scanner's claim runs on a background thread (`ScanActivity` lines
  1721-1722), so there is no `NetworkOnMainThreadException`.
- `LanStore` wrap/unwrap uses the same AAD (`LATCHKEY/LAN/1|client:<cid>`) and
  the same `clientId` for the Keystore AAD; consistent.
- The HKDF expansion loop is correct for the 32-byte output.
- The 5/60 s lockout and single-use token logic are sound once the token hash
  is fixed.

---

## 5. Plan-compliance matrix

| Plan requirement (`docs/LAN_PAIRING_PLAN.md`) | Package status |
|---|---|
| Loopback remains the only listener until approved | FAIL — LAN auto-starts |
| TLS 1.2+ on LAN; token never cleartext | FAIL — HTTP/ECDH |
| One-time token, 120 s TTL, 5/60 s lockout | PASS except the hash bug |
| Explicit Allow + read-only default + per-peer caps | FAIL — auto-grant full access |
| Max 8 peers | FAIL — unbounded |
| Loopback key never on LAN | FAIL — fallback |
| No `/health` on LAN | FAIL — exposed |
| `FLAG_SECURE` QR + countdown | FAIL |
| Last-seen + close sockets on revoke | FAIL |
| Notification peer count/status | FAIL |
| Coordinator proxy (G3) | FAIL — not implemented |
| Interface-bound listener + subnet check | PARTIAL — bind 0.0.0.0; Host/remote checks |
| QR MITM pin | PASS |
| No key/token logging | PASS |
| Versioning/docs/tests | FAIL |

---

## 6. Patch plan and release sequencing

### Phase 0 — Decisions (before code)

1. Claim transport: TLS 1.2+ (recommended, matches plan) or ECIES-encrypted
   claim with explicit sign-off.
2. Port: 39403 (plan) or 39402 (package); pick one and update all references.
3. Capabilities: read-only default (recommended) with explicit grants.
4. Client integration: coordinator proxy (recommended) vs key export.
5. Versioning: UI 1.3.0+20 and LAN 2.0.0+21 (recommended) vs LAN 1.3.1+21.

### Phase 1 — UI port (1.3.0+20)

Goal: ship the 1.3.0-C UI on our 1.2.3+19 backend, preserving the persistent
client fix and our signing key.

Files to copy from `source/`:
- `MainActivity.java` (replace ours), `Ui.java`, drawables, colors, themes.
- Remove `res/layout/activity_main.xml`, `res/values-night` if unused; verify
  no `R.layout` references remain.
- Keep our `PairStore`, `PairingManager`, `LatchkeyService` backend, client,
  and versioning fixes.
- Bump to 1.3.0/20; update docs/ledger; build with
  `/root/Latchkey/debug.keystore`; run selftest; publish; on-device verify.

### Phase 2 — LAN/QR (2.0.0+21)

Order:
1. Fix `LanQrPayload`, `LanNetwork`, `LanIdentity`, `LanStore`.
2. Fix `LanPairingManager` (token hash, TLS/ECIES, redirects, cid, timer).
3. Fix `LanServer` (compile, scope, status, limits, bind, TLS, registry).
4. Fix `RpcHandler`/`FileApi` (scope, caps, logs).
5. Fix `ScanActivity` (imports, strides, rotation, background decode).
6. Fix `MainActivity` (toast, `FLAG_SECURE`, countdown, LAN card, timer).
7. Fix `LatchkeyService` (field, lifecycle, network callback, notification).
8. Add manifest entries and the zxing vendored jar.
9. Add the coordinator proxy and client `--peer` routing.
10. Add tests, docs, selftest, release notes.

### Phase 3 — Verification

- Build gates: version cross-checks, signature, SHA-256, source tarball,
  SHA256SUMS, docs export.
- Unit tests + selftest.
- Two-device matrix (Section 3.14).
- On-device 1.2.3+19 verification still pending: install, Revoke & rotate to
  clear the three stale records, re-pair twice, confirm no duplicates.

---

## 7. Open questions for the user

1. Claim transport: TLS or ECIES?
2. Port 39402 or 39403?
3. UI release 1.3.0+20 before LAN 2.0.0+21, or one combined 2.0.0+21?
4. Coordinator proxy vs key export for the Termux client?
5. Is the 1.3.0-C UI visual design approved as-is, or should it be adapted to
   the existing `Ui` kit/theme?

---

## 8. Positive findings

- Token model (32 random bytes, single-use, hashed at rest, 120 s TTL,
  5/60 s lockout, burn-before-crypto) is sound once the hash bug is fixed.
- Keystore-wrapped per-peer keys with separate aliases and AAD namespaces are
  the right shape.
- Listener bound to a private address with Host/remote subnet checks is a good
  defense-in-depth pattern (keep it, and bind to the address).
- QR MITM pin and deterministic bidirectional client ids are correct.
- Camera2 + zxing avoids Play Services and keeps the permission policy clean.
- The scanner claim already runs off the main thread.
- The 1.3.0-C UI is portable and the backend files are unchanged, which keeps
  the port low risk.
