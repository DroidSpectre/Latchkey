# Deferred decisions register

Running list of modifications we considered and chose **not** to implement
(yet), why, what would trigger implementation, and what we do instead.
Consolidated from SECURITY.md, PLAN.md, LAN_PAIRING_PLAN.md,
BUILD_PIPELINE.md, REVIEW_1.3.0-C-LAN-QR.md, and session decisions
(Dec 2026). When a trigger fires, promote the row to a plan and delete or
supersede it here — do not leave stale rows.

**Categories:** structural · security · encryption · diagnostic ·
transport · build · ci/release · UX

---

## Security / encryption

### D-01 · Session-key layer on top of identity keys — SUPERSEDED by 2.12.40+114
- **Category:** encryption / security
- **Landed:** 24 h HKDF day-session keys (`SessionKeys.java`, current+previous
  window grace, single-flight transparent client retry, identity-key legacy
  fallback). This row is retained for history; see SECURITY.md §Key model.
- **Deferred (original):** separate short-lived session keys derived from the long-term
  per-client identity key (identity proves *who*, session proves *this
  connection, recently*). Today one key does both jobs.
- **Why not now:** loopback-only posture + 120 s pair token + lockout +
  revoke already meet standard (NIST SP 800-57 cryptoperiods are years for
  auth keys). Adding a session layer is complexity without a threat it
  uniquely stops locally.
- **Trigger:** LAN sees real multi-user/shared-device use, or a credential
  file leak incident — exposure window shrinks from "until revoked" to
  "until session expiry".
- **Instead:** revoke-all + regenerate legacy key; per-client revoke for
  paired clients. Identity vs session explainer in SECURITY.md §Key model.

### D-02 · Forced periodic re-pairing / key rotation cadence
- **Category:** security / UX
- **Deferred:** scheduled forced re-pair (e.g. every 90 days).
- **Why not:** NIST/2026 companion guidance: rotate on compromise or
  1–3 yr cadence with overlap; forced churn breaks users without reducing
  real risk (threat is credential *exposure*, not key *age*).
- **Trigger:** LAN fleet/multi-user use (see D-01).
- **Instead:** manual revoke/regenerate; re-pair rotates that client's key.

### D-03 · Per-client revoke parity for BT/LAN peers
- **Category:** security / UX
- **Deferred:** unified per-peer revoke UX across loopback clients, LAN
  peers, BT peers (loopback has per-client revoke; LAN/BT listing exists but
  revoke paths differ).
- **Why not:** works today; unification is polish, not a hole.
- **Trigger:** user confusion report or multi-peer fleet use.
- **Instead:** per-store revoke (Security page lists all stores separately).

## Diagnostic

### D-04 · Probe-on-diagnose for stale BT peer cache — LANDED in 2.12.52+126
- **Category:** diagnostic
- **Landed:** synchronous `PeerStatus.probe()` now records its result, so the
  diagnostic's probe-on-diagnose actually refreshes the cache it then judges
  (previously only `probeAsync` recorded; sync probes were no-ops and the
  WARN was permanent for idle peers).
- **Deferred (original):** in-app diagnostic auto-probes stale BT peers before judging
  `bluetooth.status_cache` (currently WARNs forever-yellow for an unused
  stale peer: `0/1 fresh`).
- **Why not:** cosmetic; user workaround exists (open BT peers card to
  probe, or revoke the unused peer).
- **Trigger:** next diagnostic-touching build (bundle with other diag fixes).
- **Instead:** accepted WARN; CLI suite unaffected. Probe-on-diagnose is the
  designed fix (diagnostic should measure, not report its own staleness).

## Transport

### D-05 · ADB transport
- **Category:** transport
- **Deferred:** ADB as a fourth transport (documented in
  `docs/ADB_TRANSPORT_PLAN.md`, deferred to v3.0.0 workstream).
- **Why not:** loopback+LAN+BT cover the use cases; ADB adds host-tooling
  surface for marginal gain.
- **Trigger:** desktop-hosted agent becomes a primary use case.
- **Instead:** loopback (default) / LAN TLS / BT RFCOMM.

### D-06 · IPv6 LAN support
- **Category:** transport
- **Deferred:** IPv6 listener/peers (LAN v1 is IPv4-only; `isPrivate` is
  RFC1918).
- **Why not:** target networks are IPv4 Wi-Fi/hotspots; IPv6 adds binding +
  filter complexity.
- **Trigger:** user network is IPv6-only.
- **Instead:** IPv4 private-range only, documented limitation.

### D-07 · LAN SAS (numeric comparison) association
- **Category:** transport / security UX
- **Deferred:** SAS-style numeric-confirm pairing for LAN (name+IP+approval+
  fingerprint used instead; PLAN recommends "later").
- **Why not:** QR ECDH + approval dialog already authenticate; SAS adds a
  second factor path with UX cost.
- **Trigger:** confusing-pairing user reports (PLAN §310 condition).
- **Instead:** QR (ECDH P-256 + HKDF) + on-screen approval.

### D-08 · Typed-code LAN pairing fallback
- **Category:** transport / UX
- **Deferred:** manual code entry when QR scan is unavailable.
- **Why not:** QR works on target devices; fallback is extra surface.
- **Trigger:** headless-host LAN pairing becomes common.
- **Instead:** QR only (+ clipboard for loopback).

### D-09 · Coordinator/proxy (G3) for LAN/BT
- **Category:** transport / structural
- **Deferred:** coordinator-proxy mode (REVIEW_1.3.0-C: "G3 FAIL — not
  implemented"). Remote peers reach loopback proxy ops only via the host.
- **Why not:** single-host topology suffices; proxy chaining is multi-hop
  complexity.
- **Trigger:** device-to-device mesh use case appears.
- **Instead:** loopback proxy ops (`lan-rpc`/`bt-rpc`) from the host only;
  remote→remote forwarding explicitly forbidden (`FORBIDDEN` in RpcHandler).

## Structural / platform

### D-10 · Remove `requestLegacyExternalStorage`
- **Category:** structural / platform
- **Deferred:** scoped-storage redesign (SAF/MediaStore-mediated access).
- **Why not:** all-files bridge *is* the product; removal breaks it.
  Exit trigger documented in SECURITY.md Residual risks.
- **Trigger:** SAF-mediated mode ships.
- **Instead:** `MANAGE_EXTERNAL_STORAGE` + legacy flag, consciously accepted.

### D-11 · Work profile / multi-user support
- **Category:** structural
- **Deferred:** per-user app data isolation (PLAN: "out of scope; app data
  is per user").
- **Why not:** single-user device assumption.
- **Trigger:** shared-device deployment.
- **Instead:** per-user stores as-is.

### D-12 · 64K-method-count overflow path
- **Category:** build / structural
- **Deferred:** multidex/shrinking contingency if a future dependency pushes
  past 64K methods (BUILD_PIPELINE.md note; current D8 single-dex).
- **Why not:** no dependency nears the limit today.
- **Trigger:** `MethodTooLarge`/dex merge failure on a dependency bump.
- **Instead:** single dex; R8 available in pipeline.

## Build / release

### D-13 · SLSA build provenance / attestations
- **Category:** build / ci
- **Deferred:** GitHub Actions builds with `actions/attest` (SLSA L2/L3).
- **Why not:** local/phone pipeline cannot attest; honest labeling instead
  (SECURITY.md, release notes). Reproducibility preferred over theater.
- **Trigger:** cloud builds adopted (e.g. Actions-based release path).
- **Instead:** SSH-signed annotated tags + Ed25519 release manifest +
  SHA256SUMS + SBOM (logical paths) + source tarballs.

### D-14 · Split-job signing in cloud builds
- **Category:** build / security
- **Deferred:** Actions split (build-no-secrets → sign-binaries-only →
  publish) — documented analogy only (research note Dec 2026).
- **Why not:** principle satisfied locally (nothing untrusted executes;
  keystore env-only, fail-closed). Mechanism is Actions-shaped.
- **Trigger:** cloud build adoption (with D-13).
- **Instead:** local single-context builds, fail-closed RELEASE_BUILD=1.

### D-15 · CI (GitHub Actions) for this repo
- **Category:** ci/release
- **Deferred:** workflow-based CI on LatchKey itself (repo has none; Cycle A
  verdict is CONDITIONAL GO by construction).
- **Why not:** phone-host build reliability > runner minutes for now;
  local double-build reproducibility check scripted instead.
- **Trigger:** contributor count grows or build flakiness appears.
- **Instead:** local selftest/btproxy/verify gates per build.

### D-16 · `zipalign -P 16` unconditional
- **Category:** build
- **Deferred:** always-on `-P 16` (currently guard-triggered only when
  `lib/*.so` present; pure-Java unaffected). Host zipalign 0.9 lacks `-P`;
  real SDK ≥35 binary needed when native libs arrive.
- **Why not:** zero native libs today (verified); unconditional flag would
  fail-closed every build on this host for no benefit.
- **Trigger:** first native-lib app in pipeline (BionicShell/Vane payloads).
- **Instead:** listing-based guard + refuse message with fetch instructions.

### LAN TLS handshake abort — RESOLVED in 2.12.51+125 (not deferred)
- **Root cause:** AndroidKeyStore-backed TLS key in the Conscrypt server
  signing path. Every valid ClientHello died with `fatal decode_error`
  before ServerHello (builds 118–124 all identical). Falsified en route:
  platform `KeyManagerFactory` swap (119), `"TLSv1.2"` pin (121), cert
  regeneration shape (122, neutral); key sign-probe passed throughout (120).
- **Fix (125):** software-generated EC P-256 keypair + hand-built DER
  self-signed cert (SAN `127.0.0.1`/`localhost`, EKU serverAuth, KU
  digitalSignature), private key persisted Keystore-wrapped by a dedicated
  KEK (`latchkey_lan_tls_kek_v1`, AAD `LATCHKEY/LAN/TLS/1`), served via
  in-memory PKCS12 + platform factory. Fingerprint stable (the 122–124
  per-load churn from the backdated-cert cutoff gate is gone with the
  legacy path). Legacy AndroidKeyStore alias left dormant for rollback.
- **Verified on device (125):** OpenSSL TLS 1.2 + 1.3 handshakes complete,
  cert presented (ECDSA, X25519 temp key); `curl -k https://…:39403/health`
  returns HTTP 404 JSON (TLS completed); startup probe `handshake ok`.
  Two-phone QR pairing verified both ways on 125 (`paired-in` +
  `paired-out`, TLS 1.3, peer ping/info over LAN).
- **Note:** SPKI pin changed once at 124→125 (one-time re-pair if LAN peers
  exist; none existed on the dev device at upgrade time).

---

*How to use:* before building anything new, grep this file for the category.
When a trigger fires, copy the row into a plan, implement, then mark the row
SUPERSEDED with the version that landed it.
