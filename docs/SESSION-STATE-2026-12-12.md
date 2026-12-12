# LatchKey Session State — 2026-12-12 (pre-compaction handoff)

> Purpose: durable continuation point after context compaction.
> Read this first, then the LAN TLS plan linked below. Do not restart
> completed work or re-litigate falsified hypotheses.

## Immediate next action after compaction

1. Verify:
   - `git -C /root/Latchkey status --short`
   - `git -C /root/Latchkey log --oneline -12`
   - `curl -s http://127.0.0.1:39401/health`
2. Read `docs/superpowers/plans/2026-12-12-lan-tls-software-key.md`.
3. Execute that plan **natively, single-agent — no subagents, ever**
   (standing user constraint), starting at Task 1 (failing tests).
4. Do not push anything without a fresh Gate 4 approval for the exact
   local HEAD / tag / release assets.

## Repository and release state

- Repo: `/root/Latchkey`, branch `master`.
- Local HEAD at handoff (before this doc + plan):
  `9a479ca fix: LAN startup probe off main thread (NetworkOnMainThread false-FAIL); local v2.12.50+124 (not pushed)`
- Remote `origin/main`: `7dbaec703fdc6a28c408ba63d35f4a6d8133d393`
  (`7dbaec7`, tag `v2.12.43+117`).
- Public release: `v2.12.43+117` — pushed, annotated SSH-signed tag
  (tag object `642bb96f0e2beb084fc62c1ab6223995a0a2bba0`; GitHub API
  `verified:true`), APK + source tarball attached. **Last public release.**
- Unpushed local backlog: builds **118–124** (commits `5ad96c8`,
  `417db61`, `4907ba6`, `393f54c`, `0261f57`, `9a479ca`, plus version/docs
  commits between them). None of 118+ is tagged/released upstream yet.
- At handoff, the only uncommitted changes should be this handoff doc and
  the LAN TLS plan doc (verify with `git status`).

## Device state (last verified at handoff)

- Health endpoint reported **2.12.49 (build 123)**; build 124 was built
  locally but **not confirmed installed** at handoff time. Always re-check
  `/health` after compaction — do not assume.
- Device: Samsung SM-S166V, Android 16 (SDK 36).
- Loopback server reachable at `127.0.0.1:39401`; LAN listener when enabled:
  `10.0.0.68:39403` (wlan0, /24); other phone claim seen from `10.0.0.61`.
- Signing identity for builds ≥117: release key
  `CN=Latchkey Release`, cert SHA-256
  `e1b3ad0f492181d54ad6db13e7153526e8027315339ff48f215615b70cad37bd`.
  Same-signer installs over the top work; 117 was the one-time
  debug→release migration (uninstall once; from 117 onward no signer change).

## What has shipped in this overall effort

### GitHub guardrails skill (v3.0 + v3.1) — shipped in 117 release

- Research cycles A–G completed (exact-commit CI verdicts, Actions audit,
  protection drift baselines, release integrity/tag peel, known limitations,
  BLOCK/FIX-FIRST/NOTE tiers, AUP behavioral guideline).
- Scorecard (#7) explicitly rejected by user. #16 restored as behavioral
  guideline (account-safety section), not a scanner gate.
- Personal-email hardline added after audit: relay-only identity, tiered
  email checks, never a committed blocklist.
- Skill copies synced byte-identical across repo toolkit, project
  `.opencode`, and global skill dirs at v3.1. If skill changes again, re-sync
  **all** copies and fix stale "v1" labels in toolkit README/INSTALL guide.
- SpectreGen email scrub was pushed separately (`5a5cb6b` in that repo);
  14-repo historical email rewrite remains documented only
  (`docs/github-toolkit/08-email-history-scrub-plan.md`), default
  accept-and-monitor. Global git identity on this host is the noreply relay.

### LatchKey 107–117 (all in 117 public release)

- 107: 16 KB page-size guard in both builders (native `lib/*.so` ⇒
  `zipalign -P 16`, fail-closed; pure-Java unaffected). Host zipalign 0.9
  lacks `-P`; real SDK ≥35 binary needed when native libs arrive.
- 108: two-archive split — public `client-kit.zip` (client+adapter+AGENT+
  short README) vs paired `toolbox.zip` behind encrypted RPC op `toolbox`;
  dual Ed25519 signing keys (front client-kit key generated; behind =
  existing release-signing key). MCP doc + release public key stay behind.
- 109: `toolbox` op classified under PeerCaps READ (fixes BT/LAN peer deny).
- 110: explicit `usesCleartextTraffic="false"`; legacy-storage exit note.
- 111: release keystore wiring (`RELEASE_BUILD=1` fail-closed), LAN per-IP
  claim limiter, SBOM logical paths, `scripts/reproduce-check.sh`.
- 112: removed AGENT-ONLY MCP stub from in-app diagnostics (GREEN reachable);
  `--merge-inapp` reads canonical diagnostics dir + `--inapp-dir` override.
- 113: log export pruning (newest 3 / ≤8 MiB) + per-request INFO→DEBUG gate.
- 114: day-session layer (identity → 24 h HKDF session keys, current+previous
  window grace, single-flight transparent retry, identity-key legacy
  fallback). New file `SessionKeys.java`.
- 115: public manifest shows existence+hash only; behind-wall inventory
  (`files[]`, paired docs, `microPowers`) only via paired `info` RPC
  (`toolboxInventory`, parsed live from asset zip).
- 116: first-run notes in AGENT.md (detached pair/tmux, day sessions, 0600
  meaning, diagnostic color legend, gate self-check); README/PROTOCOL
  current; new public `README-ELI5.md`.
- 117: D-04 probe-on-diagnose, client `usage()` toolbox line, deterministic
  zip (`zip -X`), first release-key-signed build. **Pushed/tagged/released.**

### Builds 118–124 (local only — LAN TLS debug arc)

- 118: LAN TLS instrumentation (staged server/client/claim logging, cert
  debug fields, startup candidate logging).
- 119: platform `KeyManagerFactory` swap in `LanTls.serverContext()`.
  **Falsified live** — identical handshake abort.
- 120: `lan.tls_sign_probe` diagnostic. **PASS** on device
  (`signed 71B sha256withECDSA verify=true`) — falsifies "key cannot sign".
- 121: `SSLContext.getInstance("TLSv1.2")` pin. **Falsified live** — identical
  `decode_error`.
- 122: cert delete+recreate. **Neutral** (still EOF) and introduced a churn
  bug (delete+recreate on every load). SAN/EKU builder APIs proved absent
  from android-35 stub (javac-verified) — do not retry them without a newer
  compile SDK or vendored ASN.1.
- 123: `lan.handshake_probe` diagnostic (in-process self-handshake),
  honest `peer.lan` intent, cert-cutoff gate (only pre-2026-12-12 certs
  regenerate), un-swallowed claim/RPC/probe causes, startup self-probe.
  **Bug introduced here:** startup probe ran on main thread →
  `NetworkOnMainThreadException` false-FAILED log line.
- 124: startup probe moved to background thread (fix). Built + tests green;
  install not confirmed at handoff.

## LAN TLS problem — current technical state (do not re-derive)

**Failure:** LAN listener accepts TCP, then aborts TLS after ClientHello
with `fatal decode_error`; no ServerHello/Certificate ever sent. User sees
`Pair failed: could not connect to peer` (wrapper in `LanTls.connect`).

**Proven:**
- Network path OK (ping 0% loss, TCP open, real phone claim from
  `10.0.0.61` arrived server-side and died at handshake).
- ClientHello bytes are well-formed (parsed extensions clean).
- Server cert valid (2026→2036 window observed), EC P-256,
  `digitalSignature` key usage, no SAN, no EKU.
- Key signs standalone (probe PASS).
- Variant matrix all fail identically: custom manager vs platform factory,
  `"TLS"` vs `"TLSv1.2"`, TLS 1.2/1.3 clients, ECDSA-only sigalgs,
  ECDHE-only cipher, ALPN, SNI, OpenSSL/curl/Python clients.
- Truncated/junk probes get *correct* alerts — parsing path works; abort
  is specific to valid hellos.
- `LanTls.java`/`LanNetwork.java` byte-identical since 2.6.2 import;
  recent changes are claim limiter + instrumentation only. **Nothing
  recent mangled LAN.**
- History: 1.3.1 package (plaintext ServerSocket 39402) is the only
  proven-working LAN design; TLS 39403 landed in 2.0.0+21 and every
  contemporaneous record says on-device LAN/TLS verification was pending.
  No v1.x source exists on GitHub (`Alpha` = APK only, `V1.2.2+18` = no LAN
  files) and Downloads cleanup deleted local v1.x sources. Do not chase
  a v1.x diff further.

**Current hypothesis (plan implements it):** AndroidKeyStore-backed key
object in Conscrypt server signing path. Plan:
`docs/superpowers/plans/2026-12-12-lan-tls-software-key.md` — software EC
keypair + hand-built self-signed cert (Keystore-wrapped storage mirroring
`loadOrCreateEc`), served via in-memory PKCS12 + platform factory.
One variable. If still `decode_error`: stop per Micro-Debug (2 falsified
already — 119, 121 — plus this would be 3rd), then architecture discussion:
plaintext-envelope revert (1.3.1 model) vs deeper TLS-stack work.

**Known small bug to fix alongside (found in 123 report):**
`Diagnostics.checkPeers` compares probe state to `"FAIL"` but
`LanTlsProbe.lastState()` returns lowercase `"fail"`, so `peer.lan` stayed
PASS while `lan.handshake_probe` correctly FAILed/RED overall.
Fix the comparison (or constants) in the next diagnostics touch.

**BT note:** `bluetooth.status_cache 0/1 fresh` WARN persists even with
D-04 probe-on-diagnose (self-probe via BtProxy doesn't complete for the
self-peer entry). BT pairing itself works both ways and
`--bt-peer ping` succeeds live. WARN is cosmetic; do not chase re-pairing.

## Pending work (in order)

1. **Execute LAN TLS software-key plan** (Tasks 1–4, build 125). Failing
   selftest assertions first; DER helpers in `LanIdentity.java`; PKCS12
   store in `LanTls.serverContext()`; then on-device OpenSSL + curl +
   diagnostic + two-phone QR probes.
2. **Fix `peer.lan` FAIL-comparison bug** (above) — fold into whichever
   build next touches Diagnostics; one line.
3. **Install/verify 124→125 chain on device** (same signer; pairing and
   day-sessions survive). Confirm in-app diagnostic colors after fixes.
4. **Gate 4 push of backlog 118–125+** (fresh fetch/lease, signed annotated
   tag with peel check, checksummed release assets). Nothing pushes
   without explicit user APPROVE referencing exact SHAs.
5. **Deferred register** (`docs/DEFERRED.md`, created this session):
   D-01 session layer landed in 114 (mark superseded when next edited);
   D-04 probe-on-diagnose landed in 117 (BT cache WARN residue above);
   typed/paste LAN payload (D-08) still deferred — needed for the
   shattered-screen phone, independent of TLS fix; plaintext-revert is
   the fallback architecture if software-key falsifies.
6. **Optional/parked:** historical email rewrites (14 repos, documented
   plan only); sandbox-exec gate and AUP scanner intentionally skipped;
   Actions/SLSA attestation (local builds cannot attest — honestly labeled).

## Verification commands (standard gate per build)

```sh
node tests/selftest.mjs
node tests/btproxy.mjs
node scripts/verify-release.mjs /sdcard/Download/Latchkey/releases/<tag>
sha256sum -c SHA256SUMS   # run inside the release dir
curl -s http://127.0.0.1:39401/health
node client/latchkey.mjs ping
```

Release builds: `RELEASE_BUILD=1 sh scripts/build-apk-nogradle.sh`
(dev builds without it use the debug signer and must never be published).

Reproducibility status: entry contents byte-identical across worktree
builds; residual variance is zip header extras (fixed with `zip -X` in 117)
plus apksigner META-INF timestamps (accepted, documented).

## Key files

| Area | Files |
|---|---|
| LAN TLS (active debug) | `LanTls.java`, `LanIdentity.java`, `LanServer.java`, `LanPairingManager.java`, `LanTlsProbe.java`, `Diagnostics.java` |
| Sessions | `SessionKeys.java`, `RpcHandler.java`, `client/latchkey.mjs` (`deriveSessionKey`, `rpcCall`) |
| Discovery/archives | `scripts/build-discovery.mjs`, `AgentAssets.java`, `RpcServer.java`, `FileApi.java` (`toolbox` op) |
| Signing | `scripts/sign-release.mjs` (two-key helpers), `scripts/verify-release.mjs`, `scripts/build-apk-nogradle.sh` (`RELEASE_BUILD` gate) |
| Docs | `SECURITY.md`, `README.md`, `README-ELI5.md`, `docs/DEFERRED.md`, `docs/github-toolkit/08-email-history-scrub-plan.md`, this file, `docs/superpowers/plans/2026-12-12-lan-tls-software-key.md` |

## Secrets / backups (locations only — never print contents)

- Release signing keys: `~/.config/latchkey/release-signing.key` (behind),
  `~/.config/latchkey/clientkit-signing.key` (front), mode 0600.
- APK release keystore + password: `~/.config/latchkey/release.keystore` /
  `release-keystore.password` (0600); backup copy in
  `/sdcard/Download/LatchKey-keys-backup/`. Back up in a second offline
  location — loss = permanent reinstall for all users.
- SSH commit/tag signing: `~/.ssh/id_ed25519_github` (fingerprint
  `SHA256:mlM2M2qiJkigrAftceewODUtoC9aqzSJnWwcOeuWlg4`); registered on GitHub
  as both authentication and signing keys. `tag.gpgSign=true` is set;
  `commit.gpgsign` intentionally off; vigilant mode intentionally off.
- Client credentials: `~/.config/latchkey/credentials.json` (0600).
  Device pairing state is separate (app-private; dies on uninstall).

## Standing user constraints

- **No subagents, ever.** Single-agent, native execution.
- Micro-Debug iron law: root cause before fixes; one variable per build;
  stop after falsified hypotheses — discuss architecture instead of stacking.
- Verification-before-completion: fresh test output before any success claim.
- No remote writes without Gate 4 approval (fetch + lease + scans + tests +
  explicit APPROVE). Bare `--force` forbidden everywhere.
- VersionCode is immutable identity: bump, never reuse.
