# LAN TLS Software-Key Experiment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use executing-plans (native, single-agent). **Subagent-driven execution is prohibited by standing user constraint ("no subagents. ever")** — this overrides the template default.

**Goal:** Determine whether the LAN TLS handshake abort (`fatal decode_error` after ClientHello) is caused by the AndroidKeyStore-backed TLS key/cert by generating a software EC keypair + self-signed cert (stored Keystore-wrapped, like the existing ECDH identity) and serving TLS from it — one variable changed.

**Architecture:** `LanIdentity.loadOrCreateTls()` returns a software-generated identity (same `TlsIdentity{privateKey, certificate, spkiHash, fingerprint}` interface, so callers are untouched). Private key is PKCS#8-wrapped by a new Keystore AES KEK and persisted in SharedPreferences, mirroring `loadOrCreateEc`. `LanTls.serverContext()` loads the software key+cert into an in-memory PKCS12 store and inits the platform `KeyManagerFactory` from it (the 119 mechanism, retained). Cert is hand-assembled DER (no BouncyCastle vendored; SAN/EKU builder APIs absent from android-35 stub — verified by javac).

**Tech Stack:** Java 8 source, Android SDK 35 stub, KeyPairGenerator EC/secp256r1, SHA256withECDSA, Hand-built DER (no new deps).

**Spec:** This plan *is* the spec (session decisions Dec 12, 2026). Evidence base: builds 118–124 logs, wire captures, sign-probe PASS (120).

## Global Constraints

- No subagents. Ever. Single-agent execution only.
- One variable per build (Micro-Debug stop rule). Builds 119 (factory) and 121 (TLSv1.2 pin) already falsified; 122 (cert shape) neutral — do not stack fixes.
- `minSdkVersion=26`, `targetSdkVersion=35`; compile stub is `android-35` — `setSubjectAlternativeNames`/`setKeyUsage` do **not** exist there (javac-verified in 122). No BouncyCastle dependency may be added.
- VersionCode immutability: every published build bumps `next-version.properties` + `AndroidManifest.xml` + `ServerRuntime.VERSION` together (next: **125 / 2.12.51**). Release builds: `RELEASE_BUILD=1` (release key `e1b3ad0f…37bd`), fail-closed.
- Existing LAN pins break once (new SPKI fingerprint) — one-time re-pair is accepted and must be stated in the commit/PR description.
- Fail closed: any software-identity load/generate failure throws `LanException("could not create the LAN TLS identity")`; never fall back silently to the KeyStore alias (that would hide the variable under test).

## Review Focus

1. **Malformed hand-built DER** — a cert-build bug reproduces `decode_error` and falsely indicts the key. Test pins it: parse generated cert via `CertificateFactory`, assert subject/SAN/EKU/keyUsage, self-verify signature.
2. **Wrapped-key persistence regression** — corrupt prefs blob must fail closed, not crash-loop LAN startup (LatchkeyService retry would spin). Test: load-twice returns identical fingerprint; corrupt-blob path logged.
3. **Fingerprint churn** — `loadOrCreateTls()` must be stable across calls (122 deleted unconditionally — the cutoff gate in 123 must be preserved for the legacy path and not reintroduced for software path).
4. **SAN dynamic-IP mismatch** — cert SANs are static (`localhost`, `127.0.0.1`); LAN binds `10/8` etc. Our client pins by SPKI and disables endpoint identification, so this is correct-by-design; reviewers must not "fix" it into per-bind regeneration.
5. **Rollback ambiguity** — if software path fails on device, exit is reinstall 124, not runtime fallback. Test: `LanIdentity.rotate()` must also clear the software blob.

## File Structure

- Modify: `android/app/src/main/java/io/latchkey/bridge/LanIdentity.java` — software TLS identity generation/storage (only place keys are made). Existing `encodeEc/decodeEc/wrap/unwrap/getOrCreateKek` patterns are the template (`LanIdentity.java:305-410`).
- Modify: `android/app/src/main/java/io/latchkey/bridge/LanTls.java` — `serverContext()` only (lines 34–52): in-memory PKCS12 store from supplied identity.
- Modify: `docs/DEFERRED.md` — add LAN-TLS row outcome (superseded/landed) at the end.
- Test: `tests/selftest.mjs` — source assertions (project has no Java unit harness; on-device probes are the behavioral tests, per Micro-Debug Phase 3).
- No new files. No API/protocol changes. `LanPairingManager`, `LanServer`, `Diagnostics` untouched (sign-probe/handshake-probe already read `loadOrCreateTls()`).

---

### Task 1: Failing tests first

**Files:**
- Modify: `tests/selftest.mjs` (near existing Diagnostics assertions, ~line 412-442)

**Interfaces:**
- Consumes: nothing.
- Produces: assertions later tasks must satisfy (exact strings).

- [ ] **Step 1: Write the failing assertions**

After the existing `diagnosticsSource` ID loop, add:

```js
const lanIdentitySource = fs.readFileSync(path.join(root,
  'android', 'app', 'src', 'main', 'java', 'io', 'latchkey', 'bridge', 'LanIdentity.java'), 'utf8');
assert.ok(lanIdentitySource.includes('loadOrCreateTlsSoftware'),
  'software TLS identity loader is missing');
assert.ok(lanIdentitySource.includes('LATCHKEY/LAN/TLS/1'),
  'software TLS wrap AAD is missing');
assert.ok(lanIdentitySource.includes('buildSelfSignedCert'),
  'hand-built cert builder is missing');
const lanTlsSource = fs.readFileSync(path.join(root,
  'android', 'app', 'src', 'main', 'java', 'io', 'latchkey', 'bridge', 'LanTls.java'), 'utf8');
assert.ok(lanTlsSource.includes('PKCS12'),
  'serverContext does not use an in-memory PKCS12 store');
console.log('lan tls software-key wiring ok');
```

- [ ] **Step 2: Run to verify it fails**

Run: `node tests/selftest.mjs`
Expected: FAIL with `software TLS identity loader is missing`

- [ ] **Step 3: Commit**

```bash
git add tests/selftest.mjs
git commit -m "test: LAN TLS software-key wiring assertions (red)"
```

### Task 2: Software TLS identity in `LanIdentity.java`

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/LanIdentity.java:65-204` (`TlsIdentity` + `loadOrCreateTls`)

**Interfaces:**
- Consumes: existing `encodeEc/decodeEc` framing (`:305-340`), `getOrCreateKek()` pattern (`:355-371`), `wrap/unwrap` (`:373-410`).
- Produces: `static TlsIdentity loadOrCreateTlsSoftware(Context)` (new, package-private); `loadOrCreateTls()` delegates to it (signature unchanged for callers in `LanPairingManager.java:118`, `LatchkeyService.java:331`, `Diagnostics.java` probe).

- [ ] **Step 1: Add software storage plumbing**

New constants: `TLS_SOFT_PREF = "tls_soft"`, `TLS_KEK_ALIAS = "latchkey_lan_tls_kek_v1"`, `TLS_AAD = "LATCHKEY/LAN/TLS/1"`. New `getOrCreateTlsKek()` mirroring `getOrCreateKek()` (AES-256-GCM, PURPOSE_ENCRYPT|DECRYPT, no auth required). New `wrapTls/unwrapTls` mirroring `wrap/unwrap` but with `TLS_AAD`. Persist blob in existing `PREFS` under `TLS_SOFT_PREF` with `.commit()`; failure throws (fail-closed, same as EC identity at `:113-118`).

- [ ] **Step 2: Implement `buildSelfSignedCert(PrivateKey, PublicKey.SPKI, notBefore, notAfter)` returning DER bytes**

Hand-rolled DER (helpers `derLength/derSeq/derSet/derOid/derUtf8/derIa5/derBitString/derOctetString/derInteger/derUtcTime/derExplicit` in this file). Structure:

```
Certificate ::= SEQUENCE {
  tbsCertificate TBSCertificate,
  signatureAlgorithm AlgorithmIdentifier (SHA256withECDSA, no params),
  signatureValue BIT STRING (ECDSA-Sig-Value from Signature.sign()) }
TBSCertificate ::= SEQUENCE {
  [0] EXPLICIT Version v3 (INTEGER 2),
  serialNumber INTEGER (16 random bytes, high bit cleared),
  signature AlgorithmIdentifier (same OID, no params),
  issuer Name = SEQUENCE{ SET{ SEQUENCE{ OID 2.5.4.3, UTF8 "Latchkey LAN" } } },
  validity SEQUENCE { UTCTime notBefore, UTCTime notAfter (+10y) },
  subject (identical Name), subjectPublicKeyInfo (publicKey.getEncoded()),
  extensions [3] EXPLICIT SEQUENCE {
    BasicConstraints 2.5.29.19 critical OCTET(SEQUENCE{})          // CA:false
    KeyUsage         2.5.29.15 critical OCTET(BITSTRING 07 80)     // digitalSignature
    SubjectAltName   2.5.29.17 OCTET(SEQUENCE{ [7] 127.0.0.1, [7] 10.0.0.1?, [2] "localhost" })
    ExtendedKeyUsage 2.5.29.37 OCTET(SEQUENCE{ OID 1.3.6.1.5.5.7.3.1 })  // serverAuth
  } }
```

Note on SAN IPs: VLAN/dynamic bind addresses cannot be enumerated in a static cert; include `127.0.0.1` + DNS `localhost`. Our client pins SPKI and disables endpoint identification (`LanTls.java:72`), so SAN mismatch is inert — stated in code comment.

Sign `tbs` with `SHA256withECDSA` using the generated private key; parse result via `CertificateFactory.getInstance("X.509")`; verify self-signature (`cert.verify(cert.getPublicKey())`) before persisting — throw on mismatch.

- [ ] **Step 3: Implement `loadOrCreateTlsSoftware`**

Load blob from `TLS_SOFT_PREF` → `unwrapTls` → decode `(PKCS8 priv, SPKI pub, cert DER)` (reuse `encodeEc/decodeEc` framing) → `TlsIdentity`. On absence: generate EC P-256 keypair (default provider, **not** AndroidKeyStore), build cert, wrap, commit, return. Log the existing `tls-identity` cert-debugging line (subject/validity/SAN/EKU/KU/fingerprint-prefix) unchanged. Wipe plaintext (`Arrays.fill`) in `finally`, mirroring `:91-92`.

- [ ] **Step 4: Repoint `loadOrCreateTls()`**

Body becomes: `return loadOrCreateTlsSoftware(context)` needing a `Context` param — callers: `LanPairingManager.createOffer(Context)` `:118` already has one; `LatchkeyService.java:331` has one; `Diagnostics` probe has one. Change signature to `loadOrCreateTls(Context)` and update those three call sites (only signature change). **Preserve the 123 cutoff gate semantics**: legacy AndroidKeyStore alias is left dormant (not deleted) so rollback to 124 remains possible; add comment saying so.

- [ ] **Step 5: Update `rotate()`**

Also clear `TLS_SOFT_PREF` (prefs clear already covers it at `:292-295` — verify; add explicit comment only if prefs-clear changes).

- [ ] **Step 6: Run tests**

Run: `node tests/selftest.mjs`
Expected: still FAIL only on `LanTls` PKCS12 assertion (Task 3 pending); no other failures.

### Task 3: In-memory PKCS12 server context in `LanTls.java`

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/LanTls.java:34-52` (`serverContext`)

**Interfaces:**
- Consumes: `LanIdentity.TlsIdentity{privateKey, certificate}` (unchanged fields).
- Produces: unchanged `serverContext(TlsIdentity)` signature.

- [ ] **Step 1: Implement**

```java
java.security.KeyStore store = java.security.KeyStore.getInstance("PKCS12");
store.load(null, null);
store.setKeyEntry("latchkey-lan", identity.privateKey, null,
        new java.security.cert.Certificate[]{identity.certificate});
javax.net.ssl.KeyManagerFactory factory = javax.net.ssl.KeyManagerFactory.getInstance(
        javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
factory.init(store, null);
SSLContext context = SSLContext.getInstance("TLSv1.2"); // retained from H4 build 121
context.init(factory.getKeyManagers(), null, RNG);
```

Remove the AndroidKeyStore `load(null)` path added in 119. Keep the explanatory comment, updated: software key via PKCS12 store (KeyManagerFactory path retained).

- [ ] **Step 2: Run tests**

Run: `node tests/selftest.mjs && node tests/btproxy.mjs`
Expected: PASS (`lan tls software-key wiring ok` printed).

- [ ] **Step 3: Commit**

```bash
git add android/app/src/main/java/io/latchkey/bridge/LanIdentity.java \
        android/app/src/main/java/io/latchkey/bridge/LanTls.java \
        android/app/src/main/java/io/latchkey/bridge/LanPairingManager.java \
        android/app/src/main/java/io/latchkey/bridge/LatchkeyService.java \
        android/app/src/main/java/io/latchkey/bridge/Diagnostics.java \
        tests/selftest.mjs
git commit -m "feat: software-generated LAN TLS identity (Keystore-wrapped, hand-built cert)"
```

### Task 4: Build 125 + on-device verification gate

**Files:** version stamps only (`next-version.properties`, `AndroidManifest.xml`, `ServerRuntime.java`) → **125 / 2.12.51**.

- [ ] **Step 1: Bump + release build**

Run: `RELEASE_BUILD=1 sh scripts/build-apk-nogradle.sh`
Expected: exit 0, `RELEASE BUILD: signer=latchkey-release`, APK published.

- [ ] **Step 2: Full tests**

Run: `node tests/selftest.mjs && node tests/btproxy.mjs && node scripts/verify-release.mjs /sdcard/Download/Latchkey/releases/v2.12.51+125`
Expected: all PASS / `verified 4 files`.

- [ ] **Step 3: On-device probes (after user installs 125 over 124)**

Run (from shell, LAN enabled):
`openssl s_client -connect <hostIP>:39403 -tls1_2 -brief` → **expect certificate + completed handshake** (pre-fix: EOF/`decode_error`).
`curl -k https://<hostIP>:39403/health` → **expect 404 JSON** (not EOF).
Fetch in-app diagnostic → `lan.handshake_probe PASS`, `lan.tls_sign_probe PASS`, `peer.lan` detail `handshake=ok`.
Two-phone QR pair both ways; `peers` shows inbound+outbound.

- [ ] **Step 4: Verdict branch**

If probes pass: root cause = AndroidKeyStore-backed key in Conscrypt server signing; record in `docs/DEFERRED.md` (supersede LAN-TLS rows) + SECURITY.md residual-risk line; commit docs.
If identical `decode_error`: hypothesis falsified — **stop, no third guess stacked**; next discussion is architecture (plaintext-envelope revert, the 1.3.1 model) per Micro-Debug Phase 4.5.

- [ ] **Step 5: Commit**

```bash
git commit -m "release: local build v2.12.51+125 — software LAN TLS identity experiment (not pushed)"
```

---

## GitHub older-version check (read-only, done)

- **Tags on `DroidSpectre/Latchkey`:** `v2.12.43+117`, `v2.12.32+106`, `v2.12.30+104`, `v2.12.29+103`, `v2.12.28+102`…`v2.12.24+98`, `V1.2.2+18`, `Alpha`. No v1.0/v1.1/v1.3 source tags.
- **`Alpha` tree (3 files only):** `Latchkey-v1.2.0+15.apk`, `README.md`, `SECURITY.md` — binary only, **no LAN/TLS source**.
- **`V1.2.2+18` tree:** grep `Lan|Tls|Identity` → **no matches**. No source diff vs current is possible from GitHub either tag.
- **Best local proxy (Downloads):** `LatchKey-1.3.1-LAN-QR-Pairing-Package.md` (2,112 lines) — plaintext `ServerSocket` on **39402**, `HttpURLConnection` claim, no TLS. Diff vs current (39403 TLS): transport, pinning, claim channel, and key storage all changed in 2.0.0+21; the TLS handshake was documented “not verified on hardware” from day one. So: **nothing was mangled recently; TLS LAN likely never worked**, and the plaintext design is the only proven-working LAN architecture in project history.
