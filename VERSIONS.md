# Latchkey versioning and build ledger

## Rule

- **Build number**: one per produced APK. `v1.0.0+1` is build 1.
- **versionCode**: equals the build number; it is Android's update counter and
  must always increase. A code is never reused.
- **versionName**: semantic version of the app, bumped for behavior changes.
- **Tag / folder / APK name**: `v<versionName>+<versionCode>`.
- The build script refuses to publish an existing `versionCode`; there are no
  silent `-rN` rebuild suffixes.

## Ledger

| Build | Tag | versionName | versionCode | SHA-256 | Notes |
|---|---|---|---|---|---|
| 1 | `v1.0.0+1` | 1.0.0 | 1 | `71e208eb69cf7a0f8918693569bddadd0ac89853032f3a56edb3d1e12138fb4d` | initial build |
| 2 | `v1.0.1+2` | 1.0.1 | 2 | `68ae1908b0433c38a4c7e7387d05de3a18fde90d2c0f7623d4060a97a43f3aca` | first 1.0.1 |
| 3 | `v1.0.1+2-r2` | 1.0.1 | 2 | `3a7fd7083bf141f5d9c7821e781b8d34e7f2292440ac49678aec09a14ce2242b` | hardened rebuild; code was not bumped |
| 4 | `v1.0.1+2-r3` | 1.0.1 | 2 | `21291d068ce8cabf21e0a6cd0a9455b66250459a28d590b25c8f1542aed992c2` | UI/log page rebuild; code was not bumped |
| 5 | `v1.0.1+2-r4` | 1.0.1 | 2 | `d89b527daf41d63741880af0ef9232e5b5b015725581ac6140db8117550e6ab8` | notification restart fix; code was not bumped |
| 6 | `v1.0.1+2-r5` | 1.0.1 | 2 | `b5e8cb7763339a0cac78afa6e9678f1d33702e3395a4fd2e0e96e8c1d0fff1e6` | scrollable main page restored; code was not bumped |
| 7 | `v1.0.1+2-r6` | 1.0.1 | 2 | `6ec2d5e303e03cea0889ef067e73d2b90edeea1ae2cf663272802fe4291162b9` | log-spam fix; superseded and deleted |
| 8 | `v1.0.2+8` | 1.0.2 | 8 | `5cb4c78e79e393db65cc7f4f2df75128736b2921f2f4d71c5c0b9be25ef5d3e7` | versioning fix + log-spam fix; previous |
| 9 | `v1.0.3+9` | 1.0.3 | 9 | `310635829f8523d1d64550c96fa2f2820869ef472f1c2f71ae14133a3101ad7c` | screenshots allowed; key masked by default; previous |
| 10 | `v1.0.4+10` | 1.0.4 | 10 | `894b2f40012cbe966114e226540f01f50b96dfb67593bb707d66c351c4e07f99` | tighter spacing so footer clears the nav bar; previous |
| 11 | `v1.0.5+11` | 1.0.5 | 11 | `8b5bd163c2f786cdedc4aa40e275bd4cf27c51f55f3082b0fde7c54ab24219de` | log session/update entries, per-entry app version, device metadata; previous |
| 12 | `v1.1.0+12` | 1.1.0 | 12 | `f11b237ca1ab4af15f7cb3317625aef29a11542b815073ddfb0bbe09b4cafee2` | loopback pairing, per-client keys, modern UI; superseded before install by 13 |
| 13 | `v1.1.0+13` | 1.1.0 | 13 | `a46fd785350becde0b00cf07b7149077b6a85571e7634b65b2352ce8606833f0` | disables platform button tint so custom palette renders; superseded before install by 14 |
| 14 | `v1.1.0+14` | 1.1.0 | 14 | `bd2858f2dba37dbef1971bef2b7ec7674aae2a50a11a4977390b63d4acf201c1` | darkens primary/violet/stop gradients for WCAG text contrast |
| 15 | `v1.2.0+15` | 1.2.0 | 15 | `07ddda58050266435ea2856d8546cbcc9b48f85acf28ebf2dd76b7420900cc15` | notification actions (Pair/Revoke) with status only, no key; revoke rotates legacy key and revokes paired clients; probes 24 and 26-29 verified on-device, 25 pending |
| 16 | `v1.2.0+16` | 1.2.0 | 16 | `59d09f8922d4733e56b997904ee545f144e4a4916eaca0a046804e9fd7125a58` | notification refreshes client count immediately after a successful pair |
| 17 | `v1.2.1+17` | 1.2.1 | 17 | `29340fcaaa22255b8bc086cbb3f0bd3fe9684ee9cf8cb50d7bda95606f19d0e0` | Stop keeps the foreground notification as `Key · Stale · N clients` with Start/Revoke; start restores Pair |
| 18 | `v1.2.2+18` | 1.2.2 | 18 | `6badca3225006c26a2f8f973eeda600d019a86db8336dafca16d36adcdfa39cd` | adds a **Clear log** action (UI button + `logs --clear` RPC) that deletes the stored JSONL and resets the in-memory ring |
| 19 | `v1.2.3+19` | 1.2.3 | 19 | `7c66831a547a08b03573e70a01de0a03e29a8ca58bb013a98c078c7af02378ed` | persistent client identity + key rotation on re-pair (no duplicate clients), max 8 paired clients, `SECURITY_REPORT.md` in source archives |
| 20 | `v1.3.0+20` | 1.3.0 | 20 | `d30c50e3499c52776ef8cae09820d4799a7f2406f24cd8eb96bbab9cae6eee84` | 1.3.0-C UI port (four pages, bottom tabs or drawer, teal component kit) on the 1.2.3+19 backend; persistent client identity retained; same debug signer `5C:57:95:52:33:4D:BC:50...` |
| 21 | `v2.0.0+21` | 2.0.0 | 21 | `f5c986610cbefa62ac4faa3ce65171fd9995426ad20255ba1c7ef3ae4eb84d95` | LAN QR pairing: TLS 1.2+ on port 39403, ECDH/HKDF per-peer keys, QR display + camera scan, `--peer` client proxy, full-access LAN peers; first 21 artifacts were withdrawn before install and rebuilt after LAN correctness and lifecycle fixes (client-id length, inbound peer id, proxy `ok`, offer invalidation, peer cap, socket cleanup, camera callback); on-device LAN verification pending |
| 22 | `v2.0.1+22` | 2.0.1 | 22 | `453d18e27a82a3a1b38587f180c1720b8552ff3f8f3a0c63a3d676c77f27831d` | UI/LAN update: camera moved into Permissions as a fourth row; scanner denial kept non-terminal; LAN card split into Nearby phones + Settings LAN network with interface picker, retry, and selected-address binding; page heading/audit cleanup; superseded before install by 23 |
| 23 | `v2.0.2+23` | 2.0.2 | 23 | `a191665ee2d99ba8afd8d9ebc79981059de7d5aa340d98066cd9c892f53dc6fb` | permission-state refresh after returning to the app; superseded before install by 24 |
| 24 | `v2.0.3+24` | 2.0.3 | 24 | `b227271058db3785cd514e83b455a07e0643cf24e409be9ca5ba312220dd6801` | final UI/LAN update: Permissions camera row with grant/manage/settings states, shared camera-asked state, non-terminal scanner permission panel; LAN peer management, interface picker, 10s interface watch, Start/Disable waiting state, TLS address mismatch guard; single page eyebrow headings and scrollable audit; on-device LAN verification pending |
| 25 | `v2.1.0+25` | 2.1.0 | 25 | `31c24434aa12b6d666c5dd156e681ad6a743ed3fe8a777dde3e27f563badf5f7` | first Bluetooth merge: LocalKey 1.5 RFCOMM transport, five pages (Home/LAN/Bluetooth/Audit/Settings), per-client keys bound to Bluetooth addresses, outbound peer store, discovery/bond UI, notification approval, exported system receiver registration; superseded before install by 26 |
| 26 | `v2.1.1+26` | 2.1.1 | 26 | `0790978f8a414c0be17555d99467424da672ac1250cb9c961be01bbce0003217` | Bluetooth lifecycle cleanup: reuse the stored client id when re-pairing the same address, prune orphaned address bindings, start/restart dead listeners, handle bond-permission loss; superseded before install by 27 |
| 27 | `v2.1.2+27` | 2.1.2 | 27 | `0b2e9589cc59a19850129eaa1336fb625b8c75f07796179115aeacb21d236900` | fixes the Bluetooth-disable service start path so it never requests a foreground start without entering foreground; five-page Bluetooth/LAN merge complete; superseded by 28 |
| 28 | `v2.1.3+28` | 2.1.3 | 28 | `ecaff508fc593de399b76da44158f6d9a023ed658ea82766890be81b923b8f63` | outbound Bluetooth peer RPC (`bt-peers`, `bt-revoke`, `--bt-peer`), encrypted RFCOMM peer requests, loopback-only proxy guards; verified on-device between SM-S166V and SM-G781V; superseded by 29 because the LAN accept loop treated its 1 s idle timeout as fatal and exited |
| 29 | `v2.1.4+29` | 2.1.4 | 29 | `83dd675a929b01ffca37df66776468863f9ff536f67f2e2a22af1ff722a3b18a` | fixes the LAN accept loop to treat a 1 s SocketTimeoutException as normal idle time and the LAN service watch to restart a genuinely dead listener; build/sign verified; LAN two-phone verification pending after install; superseded by 30 |
| 30 | `v2.1.5+30` | 2.1.5 | 30 | `2e59c1f24c6598b27cc3f2b32fde2e235ba114f84c1d0b7ab4955f3c8ab6921f` | adds `hash`: on-phone SHA-256 of a file or tree with `maxFiles`/`maxBytes`/`maxMs` budgets, hidden/VCS filters, and `CAP_READ` enforcement; built and published 2026-11-12 but omitted from the README and ledger at the time; reconciled during the 2.2.0 work; superseded by 31 |
| 31 | `v2.2.0+31` | 2.2.0 | 31 | `5635f028ec4c034d391003300b88f66b68bccdfd9c0e9fab2124580bc8586438` | agent bootstrap: APK ships `AGENT.md` + the client, serves loopback `GET /agent.md` and `GET /client/latchkey.mjs`, advertises both in `/health`, publishes to `/sdcard/Download/Latchkey/`; build syncs the client asset and uses `aapt2 -A`; Bluetooth regression coverage (`BtFramesTest.java`, `btproxy.mjs`) verifies 4 MiB frames and multi-MiB chunked transfers; on-device two-phone >1 MiB push/pull pending; superseded before install by 32 |
| 32 | `v2.2.1+32` | 2.2.1 | 32 | `3a8cc2f052a485e76d2bee8b3e0bd010e741ce755fb65df5634402113a83c46b` | adds a generated `/sdcard/Download/Latchkey/pairing.json` discovery file (app, version, versionCode, loopback URL, endpoint paths; no token or key) to the agent publication and corrects the bundled `AGENT.md`; build 31 was superseded before install; Bluetooth frame/chunk tests and CLI `put`/`get` pass; paired on-device and discovery verified; superseded by 33 |
| 33 | `v2.3.0+33` | 2.3.0 | 33 | `043ac8649210edc1c2985019971c3661ee48e7dcb3aa6a527666be2ecf29cb9a` | serves the complete no-Gradle build/use/porting guide at `GET /build.md` and the optional micro-powers skill at `GET /micro-powers.md`; packages `assets/agent/BUILD.md` and `MICRO_POWERS.md`, publishes both to `/sdcard/Download/Latchkey/`, and advertises `build`/`microPowers` in `/health` and `pairing.json`; adds asset-sync checks; includes 8k-harness/Superpowers evaluation; build 33 was published but not installed; superseded by 34 |
| 34 | `v2.4.0+34` | 2.4.0 | 34 | `40c821abdff97eb90351b8b427cad36d80e4cdaa818488f4b059eea84d5cf673` | replaces per-document endpoints with five routes (`GET /` HTML/Markdown/JSON, `GET /toolbox.zip`, `GET /health`, `POST /pair`, `POST /rpc`); adds deterministic toolbox with AGENT, BUILD, client, micro-powers v2 core plus five single-agent modules, manifest and checksums; publishes `index.html`/`info.md`/`info.json`/`toolbox.zip`/`pairing.json`; removes legacy asset copies and old health fields; on-device install, five routes, toolbox checksum, and shared publication verified; real two-phone Bluetooth 2 MiB and 5 MiB push/pull verified with default 1 MiB and 2 MiB chunks (4 MiB chunks exceed the client's 30 s per-call budget on this RFCOMM link); superseded by 35 |
| 35 | `v2.4.1+35` | 2.4.1 | 35 | `e4fe774472a3df4a5e912cb74259f4d2289567283e736f3ef109063ee0042fe4` | raises the Bluetooth client RPC budget to 110 s and the loopback HTTP connection deadline to 115 s (Android peer RPC remains 120 s, peer server 130 s); enables 4 MiB chunks, which took ~36 s on the tested RFCOMM link; build/sign verified, extracted selftest/btproxy pass; on-device install pending; superseded by 36 |
| 36 | `v2.4.2+36` | 2.4.2 | 36 | `44476c56d575a8515b55a3e5bf6d4b24454026c59bab7c54dac6e780b4b27a3c` | adds process-wide crash capture: `LatchkeyApplication` installs an uncaught-exception handler; full redacted stack in app-private `crash.log` (256 KiB plus one backup), summary and top five frames in the event log; no new permissions or routes; build/sign verified, selftest/btproxy pass; on-device install pending; superseded by 37 |
| 92 | `v2.12.18+92` | 2.12.18 | 92 | `f9e83080cfda7740b47f475187e6eb29cf8e068019fa455db0c039ef0449fc5d` | intermediate Bluetooth UX/status fix: scrollable Home/Security pages, compact Home paired-phone summary with Refresh, busy spinners, serialized manual peer checks, no 1 s probing, short failure TTL and stale-to-`UNKNOWN`; build/sign and selftests pass; superseded before install by 93 |
| 93 | `v2.12.19+93` | 2.12.19 | 93 | `ed817fdc392c92d6d402a2a3ade8d3901caa070c935b7b9194c8e80d2d8bbd9d` | Bluetooth UX/status completion: real-RPC success/failure cache updates, adapter-state invalidation, and listener lifecycle fix; build/sign, selftest/btproxy, checksums, and release verification pass; superseded before install by 94 after cap/version polish |
| 94 | `v2.12.20+94` | 2.12.20 | 94 | `ee528b91ccbb88380000d9f07a9cc1509c59a33fa07d01363091b1986b2a3783` | final Bluetooth UX/status fix: global probe cap 4, status-version-driven row refresh, serialized manual Refresh, no ticker probing, short failure TTL, stale-to-`UNKNOWN`, and listener `running` reset; `selftest`, `btproxy`, checksums, badging, and release verification pass; on-device install confirmed, Security/Home Refresh and scan spinner verified, peer status online with no probe flood; superseded by 95 |

| 95 | `v2.12.21+95` | 2.12.21 | 95 | `bf9b10fdd6ccb5253e938b961231ab7ca1c13f0bd2a2723f8727e5323b584e56` | cleanup after 94 verification: removed obsolete `explorer.prefs`/`explorer.rail_order` in-app checks, repaired the corrupted README, and made the CLI diagnostic accept `selftest ok` as covering all selftest checkpoints; `selftest`, `btproxy`, CLI diagnostic (25/25 PASS), badging, checksums, and release verification pass; installed on both phones; superseded by 96 after cold-start probe timing |

| 96 | `v2.12.22+96` | 2.12.22 | 96 | `03b03fde707f96ebeb3ebbd70d7defba8dfa1d8cff283185643174538134d8b9` | raises the Bluetooth status probe budget from 2.5 s to 5 s after verification showed the first post-idle probe taking ~4.2 s; applies to `PeerStatus` and the `bt-status` default; `selftest`, `btproxy`, CLI diagnostic (25/25 PASS), badging, checksums, and release verification pass; superseded by 97 (toolkit rebuild) |

| 97 | `v2.12.23+97` | 2.12.23 | 97 | `264d60411ff0777a33b8aff84e9ce2775c4efaaf8b7d0265425adef874710ff6` | rebuild carrying the GitHub toolkit (`docs/github-toolkit/`: agent model, SSH/`gh` operating guides, security/emergencies, troubleshooting) and the bundled `github-guardrails` v1 skill in `toolbox.zip` (81,177 bytes); GitHub-ready README refresh; no wire/protocol change vs 96; `selftest`, `btproxy`, checksums (`sha256sum -c` OK), and `verify-release` (4 files) pass; superseded by 98 (LICENSE/NOTICE rebuild) |

| 98 | `v2.12.24+98` | 2.12.24 | 98 | `27f895cc9283d45fdc1fb88a59f63b3dc6687f439d79b2eacb6cc01e84c92e50` | adds Apache-2.0 `LICENSE` + `NOTICE` (Droid Spectre citation, human-contribution statement, OpenCode AI-disclosure with models); `package-source.sh` now includes LICENSE/NOTICE; toolkit toolbox carried from 97; no wire/protocol change; `selftest`/`btproxy` pass, checksums (`sha256sum -c` OK), `verify-release` (4 files) pass, embedded `info.json` 2.12.24/98; superseded by 104 |

| 104 | `v2.12.30+104` | 2.12.30 | 104 | `bdd412cdfebedb65a012a21e6c44b54c4fd2e5efbf09be26904ca903a5a2dda3` | bundled `github-guardrails` skill updated v1 -> v2 (mandatory pre-finalization + pre-publication security scans incl. bare `BEGIN…PRIVATE KEY` headers and `ghp_…{20,}` shapes; hit-triage + hash-refresh discipline); toolkit labels/discovery updated to v2; no wire/protocol change vs 103; SHA filled at build | current |

Builds 37-91 and 99-103 were published before this ledger was resumed per-row (99-103: see git history/tags). Their release
directories under `/sdcard/Download/Latchkey/releases/` and the git history are
authoritative; they are not reconstructed here to avoid inventing notes. Builds
92-94 record the Bluetooth UX/status work above.

Starting with build 16, each release directory also contains
`Latchkey-<tag>-source.tar.gz`, a complete source snapshot excluding the debug
keystore, bundled build tools, and build output. Builds 1-15 were APK-only;
their directories carry `SOURCE_UNAVAILABLE.txt` because their exact source was
not preserved.

Build 30 was built and published on 2026-11-12 but was not entered in this
ledger or the README at the time; the ledger appeared to end at 29. During the
2.2.0 work its source archive was diffed against 2.1.4+29: the functional
changes are the `hash` operation, `LanStore` read-capability wiring, and the
client `hash` command, plus the version stamps. Build 30 is recorded in the
table above and was not reused; the bootstrap work used the fresh
`versionCode` 31 (superseded before install by 32). Its APK and source archive
remain in `releases/v2.1.5+30/`.

Build 8 replaces an intermediate `v1.0.2+3` mis-stamp (versionCode 3, SHA-256
`be6a7cc948a8ad3af925bb2f13583d457a6bdb0518fd6cd63f6be309b701d26d`), which was
discarded before installation.

## Rejected external builds

The GitHub archive `DroidSpectre/Latchkey` contains builds that are not part of
this ledger and must not be installed:

- `1.2.3-grok+19` (SHA-256 `736e8930...`) reuses versionCode 19. It is a
  different binary from our `v1.2.3+19` and lacks the persistent-client fix.
- `1.3.0-C+20` (SHA-256 `f5aa7ff8...`) is signed with a different key
  (`2C:70:68:80:41:CE:AA:9E:...`), so it cannot update our app; installing it
  requires an uninstall, which wipes the legacy key and all pairings. The
  GitHub tree also predates our persistent-client fix.

Both were left uninstalled. The canonical build 20 is our `v1.3.0+20`, signed
with the original debug key.

## Why builds 3-7 shared `versionCode=2`

They were rebuilds published while the version fields were left untouched; the
`-rN` suffix was only added to the release folder name, so Android and the app
still saw every one as `1.0.1 (2)`. Build 8 is the first artifact stamped with
its true ordinal.
