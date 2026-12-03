# The LatchKey no-Gradle Android build pipeline

Status: current for `2.4.2+36`. This document is both an operator manual and a
porting guide. It describes the exact pipeline in `scripts/build-apk-nogradle.sh`
and how to assemble the same pipeline on a fresh machine for another small
Java-only Android app.

The short version:

```
res/ + AndroidManifest.xml + assets/
        |
        v
aapt2 compile -> aapt2 link (+R.java, +assets)
        |
        v
javac (Java 8 bytecode, JDK 17)
        |
        v
D8 (min-api 26) -> zip classes.dex into the linked APK
        |
        v
zipalign -> apksigner -> SHA-256 -> release directory -> source tarball
```

No Gradle, no Android Gradle Plugin, no dependency resolution, no Kotlin, no
AndroidX, no Compose, no lint, and no incremental build. The trade is a small,
inspectable, offline pipeline that can run inside proot on the phone.

---

## 1. What the pipeline assumes

- A single Android application module with a standard `src/main` layout.
- Java source only (no Kotlin sources, no annotation processors).
- XML resources in `res/`; assets in `assets/`.
- One vendored Java library (`libs/core-3.5.3.jar`, ZXing core) compiled into
  the app. Additional libraries must be vendored the same way.
- `minSdkVersion 26`, `targetSdkVersion 35`, `compileSdkVersion 35`.
- A 64-bit Linux host, or proot on a 64-bit Android device.
- A debug signing key. This pipeline is for sideloaded debug/release-candidate
  builds, not for Play Store production signing.
- The build output is published to `/sdcard/Download/Latchkey/` when that path
  exists; otherwise the APK is left in `build/nogradle/`.

The current tree is `/root/Latchkey`. The reference application is LatchKey
(`io.latchkey.bridge`), a loopback file bridge with a Java Android service and a
dependency-free Node client.

---

## 2. Toolchain inventory

This is the toolchain that produced `2.4.2+36`; pin or record versions in your
own release notes.

| Tool | Version in this environment | Path / source |
|---|---|---|
| JDK | OpenJDK 17.0.20.1 | `/usr/lib/jvm/java-17-openjdk-arm64` |
| `javac` | 17.0.20.1 | same |
| `aapt2` | 2.20 (SOONG placeholder build) | `tools/aapt2` (arm64; copied from `/opt/android-sdk/build-tools/arm64/aapt2`) |
| D8 / R8 | 8.3.37 | `tools/r8.jar` |
| Android platform jar | android-35 | `/opt/android-sdk/platforms/android-35/android.jar` |
| `zipalign` | 0.9 (Debian package) | `/usr/bin/zipalign` |
| `apksigner` | 0.9 (Debian package) | `/usr/bin/apksigner` |
| `keytool` | JDK 17 | `/usr/bin/keytool` |
| `zip` / `unzip` | Debian | `/usr/bin/zip`, `/usr/bin/unzip` |
| `tar` | GNU tar | `/usr/bin/tar` |
| ZXing core | 3.5.3 | `libs/core-3.5.3.jar` |
| Debug keystore | RSA 2048, SHA256withRSA, valid to 2056 | `debug.keystore` |
| Debug key alias/password | `latchkey` / `latchkey` | local only |

Notes:

- The Debian `zipalign`/`apksigner` 0.9 tools work for this APK. A modern
  Android SDK build-tools installation is a valid substitute; keep the same
  order (`zipalign` before signing, `apksigner` last).
- `aapt2` is architecture-specific. An x86-64 host needs an x86-64 `aapt2`
  binary; the arm64 phone needs the arm64 binary. An `Exec format error`
  almost always means the wrong architecture.
- `r8.jar` is only used as a D8 container (`com.android.tools.r8.D8`). R8
  shrinking/obfuscation is not enabled.
- The debug keystore is intentionally non-secret. It is still excluded from
  source archives and must never be used to sign a production release.

---

## 3. Assembling the toolchain from scratch

### 3.1 Base packages

On Debian/Ubuntu or a Debian proot:

```sh
apt-get update
apt-get install -y openjdk-17-jdk-headless zip unzip tar coreutils
```

Verify:

```sh
java -version
javac -version
```

`java` and `javac` must be 17.x. JDK 17 can emit Java 8 bytecode with
`-source 8 -target 8`, which is what the build uses.

### 3.2 Android platform

Obtain an Android SDK platform for API 35. With the Android command-line tools:

```sh
sdkmanager "platforms;android-35"
```

If you already have an SDK, the only required file is:

```
<SDK>/platforms/android-35/android.jar
```

The build script defaults to `/opt/android-sdk/platforms/android-35/android.jar`
and accepts `ANDROID_JAR=/path/to/android.jar`.

You do not need a full Android Studio installation, an emulator, or the
Android Gradle Plugin.

### 3.3 aapt2, D8/R8, zipalign, apksigner

Options:

1. Use the copies already in this repository (`tools/aapt2`, `tools/r8.jar`)
   and the host's `zipalign`/`apksigner`.
2. Copy `aapt2` from an SDK build-tools directory for the host architecture.
3. Copy `r8.jar` from the SDK / R8 distribution.
4. Install `zipalign` and `apksigner` from the Android SDK build-tools, or use
   the Debian packages (current environment).

Checks:

```sh
tools/aapt2 version
java -cp tools/r8.jar com.android.tools.r8.D8 --version
zipalign -h | head
apksigner version
```

Make `tools/aapt2` executable if needed:

```sh
chmod +x tools/aapt2
```

### 3.4 Vendored Java dependencies

Place jars in `libs/` and add them in two places:

1. `javac -cp` so the compiler sees the classes.
2. The D8 command line so the classes are dexed into `classes.dex`.

This repository uses:

```
libs/core-3.5.3.jar
```

There is no Maven/Gradle resolver. A new dependency is a new vendored jar plus
both classpath edits, and it increases the single dex's method count.

### 3.5 Debug keystore

The build script creates one if it is missing:

```sh
keytool -genkeypair -keystore debug.keystore -alias latchkey \
  -storepass latchkey -keypass latchkey \
  -keyalg RSA -keysize 2048 -validity 10950 \
  -dname "CN=Latchkey Debug,O=Latchkey,C=US"
```

Keep the same keystore for every build that must upgrade an installed app.
Android refuses an update when the signer changes (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
Back it up outside the repository; never put it in a source archive or a public
release.

### 3.6 Verify the assembled environment

```sh
cd /root/Latchkey
test -x tools/aapt2
test -f tools/r8.jar
test -f /opt/android-sdk/platforms/android-35/android.jar
test -f libs/core-3.5.3.jar
java -version
javac -version
tools/aapt2 version
java -cp tools/r8.jar com.android.tools.r8.D8 --version
```

If all of these pass, the pipeline is ready.

---

## 4. Repository layout

```
Latchkey/
  android/app/src/main/
    AndroidManifest.xml
    java/io/latchkey/bridge/*.java
    res/                         XML resources
    assets/agent/AGENT.md        canonical agent bootstrap
    assets/site/                 generated index.html, info.md, info.json,
                                 toolbox.zip (do not hand-edit)
  client/latchkey.mjs            canonical Node client
  bin/latchkey                   launcher
  libs/core-3.5.3.jar            vendored dependency
  tools/aapt2                    architecture-specific resource compiler
  tools/r8.jar                   D8/R8 container
  scripts/build-apk-nogradle.sh  the pipeline
  scripts/build-discovery.mjs    site + toolbox generator
  scripts/package-source.sh      source snapshot
  tests/selftest.mjs             protocol/crypto/CLI tests
  tests/btproxy.mjs              Bluetooth proxy/chunk tests
  tests/BtFramesTest.java        Java frame tests
  docs/                          protocol, bootstrap, pipeline, plans
  docs/micro-powers/             core skill plus optional modules
  debug.keystore                 local signing key (never published)
  next-version.properties        versionCode/versionName source of truth
  build/nogradle/                disposable build output
```

Important: `build/nogradle/` is deleted at the start of every build. Do not put
source files, notes, or the only copy of anything there.

---

## 5. Versioning and the release collision guard

`next-version.properties` is the source of truth:

```properties
versionCode=36
versionName=2.4.2
```

The build script cross-checks:

1. `AndroidManifest.xml` `android:versionCode` and `android:versionName`.
2. `ServerRuntime.VERSION` in `ServerRuntime.java`.
3. Existing release directories whose name contains `+<versionCode>` or
   `+<versionCode>-r`.

If any check fails, the build refuses to run. `versionCode` is Android's update
counter and the only identity the package manager compares. Never reuse it. A
new APK always gets a new `versionCode`, even if the source change is tiny.

Tag and artifact naming:

```
v<versionName>+<versionCode>
Latchkey-v<versionName>+<versionCode>.apk
Latchkey-v<versionName>+<versionCode>-source.tar.gz
```

Examples from this repository: `v2.1.5+30` (hash feature), `v2.2.0+31`
(bootstrap), `v2.2.1+32` (pairing.json), `v2.3.0+33` (build guide and
micro-powers), `v2.4.2+36` (discovery site and toolbox).

The ledger in `VERSIONS.md` records every published build, its SHA-256, and
whether it was installed or superseded. Update the ledger in the same commit
that produces the build.

Before bumping, check what exists:

```sh
ls /sdcard/Download/Latchkey/releases/
```

---

## 6. The build, stage by stage

Run from the repository root:

```sh
cd /root/Latchkey
bash scripts/build-apk-nogradle.sh
```

The script is intentionally linear and deletes `build/nogradle` first.

### Stage 1/7: compile resources

```sh
aapt2 compile --dir android/app/src/main/res -o build/nogradle/res
```

This produces `.flat` files, one per resource. Any XML/resource error fails
here, before Java compilation.

### Stage 2/7: generate discovery assets and link

```sh
node scripts/build-discovery.mjs . 2.4.2 36
```

The generator reads the canonical client, `AGENT.md`, build guide, and
micro-powers tree, then writes exactly four files under
`android/app/src/main/assets/site/`:

```
index.html   info.md   info.json   toolbox.zip
```

`toolbox.zip` is deterministic (fixed timestamps, sorted paths, `zip -X`) and
contains `README.md`, `AGENT.md`, `BUILD.md`, `client/latchkey.mjs`,
`micro-powers/SKILL.md`, the optional modules, `micro-powers.json`, and
`SHA256SUMS`. Never hand-edit `assets/site/`; edit the sources and regenerate.

Then:

```sh
aapt2 link \
  -o build/nogradle/base.apk \
  -I /opt/android-sdk/platforms/android-35/android.jar \
  --manifest android/app/src/main/AndroidManifest.xml \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --java build/nogradle/gen \
  -A android/app/src/main/assets \
  -R build/nogradle/res/*.flat
```

This creates `base.apk` (resources + manifest) and `R.java` under
`build/nogradle/gen`. The `-A` flag is mandatory for assets; without it the app
builds but `/`, `/?format=md`, `/?format=json`, and `/toolbox.zip` are missing
or empty.

### Stage 3/7: compile Java

```sh
find android/app/src/main/java build/nogradle/gen -name '*.java' \
  > build/nogradle/sources.txt

javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options \
  -cp /opt/android-sdk/platforms/android-35/android.jar:libs/core-3.5.3.jar \
  -d build/nogradle/classes \
  @build/nogradle/sources.txt
```

`R.java` is included because it was generated by `aapt2 link`. `-source 8
-target 8` keeps the bytecode consumable by D8 at `--min-api 26`. JDK 17 emits
the expected "source value 8 is obsolete" warning unless suppressed; the build
uses `-Xlint:-options` to keep it quiet.

### Stage 4/7: D8 dex

```sh
java -cp tools/r8.jar com.android.tools.r8.D8 \
  --lib /opt/android-sdk/platforms/android-35/android.jar \
  --min-api 26 \
  --output build/nogradle/dex \
  $(find build/nogradle/classes -name '*.class') \
  libs/core-3.5.3.jar
```

This produces `build/nogradle/dex/classes.dex`. The app is small enough for one
dex. If a future dependency pushes past the 64K method limit, this pipeline has
no multidex step and the build will fail; split the dependency or add a
multidex configuration deliberately.

### Stage 5/7: package and keystore

```sh
cp build/nogradle/base.apk build/nogradle/unsigned.apk
(cd build/nogradle && zip -qj unsigned.apk dex/classes.dex)
```

`zip -j` adds `classes.dex` at the APK root and discards the directory prefix.
The keystore is created here if absent (section 3.5).

### Stage 6/7: zipalign

```sh
zipalign -f 4 build/nogradle/unsigned.apk build/nogradle/aligned.apk
zipalign -c 4 build/nogradle/aligned.apk
```

Always align before signing. Aligning after signing invalidates the signature.

### Stage 7/7: sign and verify

```sh
apksigner sign \
  --ks debug.keystore \
  --ks-key-alias latchkey \
  --ks-pass pass:latchkey \
  --key-pass pass:latchkey \
  --out build/nogradle/Latchkey-v2.4.2+36.apk \
  build/nogradle/aligned.apk

apksigner verify --print-certs build/nogradle/Latchkey-v2.4.2+36.apk
```

Record the signer certificate SHA-256 in the release notes. The current debug
certificate SHA-256 is:

```
5c579552334dbc508588364c23145b37d4abc0a7854d342c41fd79ab603a6acd
```

### After stage 7: source archive and publication

The build script then:

1. Prints the APK path and SHA-256.
2. Runs `scripts/package-source.sh` to create
   `Latchkey-v2.4.2+36-source.tar.gz`.
3. Creates `/sdcard/Download/Latchkey/releases/v2.4.2+36/` when shared storage
   is available.
4. Copies the APK, source archive, and an `INSTALL.txt`.
5. Writes `SHA256SUMS` with both hashes.
6. Copies the APK and source archive to the top-level
   `/sdcard/Download/Latchkey/` directory for easy tapping.
7. Prints `published: <release directory>`.

If `/sdcard/Download` is absent, publication is skipped with a warning and the
APK remains in `build/nogradle/`.

---

## 7. Using the pipeline day to day

### 7.1 Before a build

```sh
cd /root/Latchkey
node tests/selftest.mjs
node tests/btproxy.mjs
```

These do not require the Android app to be installed. `selftest.mjs` compiles
and runs the Java crypto interop and Bluetooth frame tests with the host JDK;
`btproxy.mjs` simulates the host Bluetooth proxy.

### 7.2 Make the change

- Java: add or edit under `android/app/src/main/java/io/latchkey/bridge/`.
  The `find` in stage 3 picks up new files automatically.
- Resources: add XML under `res/`; reference it through `R`.
- Assets: add canonical text under `docs/` or `client/`, then add it to
  `scripts/build-discovery.mjs` and regenerate `assets/site/`. The ZIP and all
  three website formats come from the same manifest.
- Manifest: permissions/components go in `AndroidManifest.xml`; `aapt2 link`
  validates it.
- Dependency: vendor the jar in `libs/`; add it to both the `javac -cp` and the
  D8 command.
- Node client: edit `client/latchkey.mjs`, then regenerate the toolbox. The
  website lists its size and hash from the generated manifest.

### 7.3 Bump and build

```sh
# edit next-version.properties, AndroidManifest.xml, ServerRuntime.VERSION
bash scripts/build-apk-nogradle.sh
```

If the version values disagree, the script stops before compiling. If the
`versionCode` already exists in the release directory, it stops before
publishing. Fix the version, do not bypass the guard.

### 7.4 Inspect the result

```sh
APK=build/nogradle/Latchkey-v2.4.2+36.apk
sha256sum "$APK"
ls -l "$APK"
unzip -l "$APK" | grep -E 'classes.dex|assets/agent/|assets/site/'
aapt2 dump badging "$APK" | head
apksigner verify --print-certs "$APK"
zipalign -c 4 "$APK"
```

Confirm:

- `classes.dex` exists at the root.
- `assets/agent/AGENT.md` and all four `assets/site/` files are present and
  non-zero.
- Badging reports the intended package, `versionCode`, and `versionName`.
- The signer is the expected debug certificate.
- `zipalign -c 4` prints no error.

### 7.5 Install

If `adb` is available:

```sh
adb install -r "$APK"
```

Otherwise tap the APK in the release folder and allow install from this source.
The package name and signer must match the installed app. If the signer
changed, Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`; uninstalling
loses app data and paired credentials, so preserve signer continuity instead.

### 7.6 Post-install smoke test

```sh
curl -fsS http://127.0.0.1:39401/health
curl -fsS http://127.0.0.1:39401/ | head
curl -fsS 'http://127.0.0.1:39401/?format=md' | head
curl -fsS 'http://127.0.0.1:39401/?format=json' | python3 -m json.tool | head
curl -fsS http://127.0.0.1:39401/toolbox.zip -o /tmp/toolbox.zip
unzip -t /tmp/toolbox.zip
cat /sdcard/Download/Latchkey/pairing.json
```

The site and toolbox are served from the APK, so their hashes must match the
generated `assets/site/` files. The discovery surface is loopback-only and
unauthenticated; it serves only static documentation and the toolbox.

---

## 8. Changing the discovery surface

There are exactly five routes: `GET /`, `GET /toolbox.zip`, `GET /health`,
`POST /pair`, and `POST /rpc`. `GET /` returns HTML by default, Markdown for
`?format=md`, and the JSON manifest for `?format=json`. Do not add a route per
document and do not add directory listings or path parameters.

To change the human or agent documentation:

1. Edit the canonical source under `docs/`, `client/`, or
   `android/app/src/main/assets/agent/AGENT.md`.
2. Edit `scripts/build-discovery.mjs` if the file set or description changes.
3. Run:
   ```sh
   node scripts/build-discovery.mjs . 2.4.2 36
   ```
4. Confirm `assets/site/index.html`, `info.md`, and `info.json` agree with the
   generated `toolbox.zip` manifest and `SHA256SUMS`.
5. Run `node tests/selftest.mjs`; it checks that the packaged site/toolbox
   matches the generated assets and that no old document routes are exposed.
6. Build and smoke-test the five routes. Bump `versionCode`; never republish
   the old code.

The ZIP is the only download. Old per-document endpoints are intentionally
absent; agents fetch `/?format=json`, follow the `toolbox.url`, and read the
files from the extracted archive.

## 9. Source archive and release integrity

`scripts/package-source.sh` creates a snapshot with:

- `android/app/src/main/`
- `client/`, `scripts/`, `tests/`, `docs/`, `bin/`, `libs/`
- selected root files: `README.md`, `PLAN.md`, `SECURITY.md`, `VERSIONS.md`,
  `SECURITY_REPORT.md`, `FULL_ACCESS_PROBE_REPORT.md`,
  `next-version.properties`
- `SOURCE.txt` with tag, versionName, versionCode, and UTC timestamp

It excludes:

- `debug.keystore`
- `tools/aapt2` and `tools/r8.jar`
- `build/`
- release APK/source copies

The tar is created with normalized ownership and sorted names:

```sh
tar --sort=name --owner=0 --group=0 --numeric-owner -czf ...
```

Keep the release `SHA256SUMS` with the APK and source archive. Before sharing,
extract the source archive into a clean directory and run the tests:

```sh
mkdir -p /tmp/release-check
tar -xzf Latchkey-v2.4.2+36-source.tar.gz -C /tmp/release-check
cd /tmp/release-check/Latchkey-v2.4.2+36
node tests/selftest.mjs
node tests/btproxy.mjs
```

If the extracted tree passes, the archive is complete enough to rebuild the
app (after supplying the excluded tools and keystore).

---

## 10. Verification matrix

| Check | Command | Pass condition |
|---|---|---|
| Version consistency | build script | no `VERSION MISMATCH` |
| versionCode unused | build script | no `REFUSING TO PUBLISH` |
| APK exists | `ls -l build/nogradle/*.apk` | expected size |
| Signature | `apksigner verify --print-certs` | verifies, expected cert |
| Alignment | `zipalign -c 4` | exit 0 |
| Badging | `aapt2 dump badging` | expected package/version |
| Assets | `unzip -l` | AGENT and four site assets present, non-zero |
| Toolbox sync | generated `toolbox.zip` vs APK asset | identical |
| Website formats | `curl /`, `/?format=md`, `/?format=json` | HTML, Markdown, valid JSON |
| Old routes | `curl /agent.md`, `/build.md`, `/micro-powers.md` | 404 |
| Selftest | `node tests/selftest.mjs` | `selftest ok` |
| BT proxy | `node tests/btproxy.mjs` | `bt proxy ok` |
| Source archive | extract + tests | both pass |
| Loopback health | `curl /health` | `ok:true`, expected version |
| Discovery | `curl /`, `/?format=md`, `/?format=json`, `/toolbox.zip` | HTTP 200, expected content |
| Pairing metadata | `cat pairing.json` | static fields, no token/key |
| On-device RPC | `node client/latchkey.mjs ping` | `pong` |
| Bluetooth transfer | push/pull >1 MiB with `--bt-peer` | SHA-256 matches |

---

## 11. Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| `aapt2: not executable` | permission bit lost | `chmod +x tools/aapt2` |
| `Exec format error` | x86-64 binary on arm64 or vice versa | use a matching `aapt2` |
| `android.jar missing` | wrong `ANDROID_JAR` or SDK not installed | install `platforms;android-35` or set `ANDROID_JAR` |
| `error: failed to compile resources` | malformed XML or wrong resource directory | fix `res/`; check `aapt2 compile` output |
| `package ... has no default activity` | manifest missing launcher intent | fix manifest |
| `R.java` not found by javac | `aapt2 link` failed or `--java` path wrong | rerun stage 2; check `build/nogradle/gen` |
| `cannot find symbol` | missing jar/classpath entry | add jar to `javac -cp` |
| `Program type already present` in D8 | duplicate classes across jars | remove the duplicate jar |
| `Cannot fit requested classes in a single dex` | >64K methods | remove dependency or add multidex deliberately |
| `zip: not found` | missing `zip` package | `apt-get install zip` |
| `apksigner: command not found` | build-tools not on PATH | add build-tools to `PATH` or use full path |
| `Failed to load signer` | wrong keystore path/password/alias | use `debug.keystore`, alias `latchkey` |
| `zipalign -c` fails | signed before aligning or old output | align, then sign; rebuild |
| `VERSION MISMATCH` | three version fields disagree | update all three together |
| `REFUSING TO PUBLISH` | versionCode already in releases | bump `versionCode` and `versionName` |
| Install signature mismatch | different keystore | restore the original key; do not uninstall casually |
| `/sdcard/Download` publish skipped | shared storage unavailable | copy from `build/nogradle/`; grant All-files |
| APK lacks assets | `aapt2 link` missing `-A` | add `-A android/app/src/main/assets` |
| Served client is old/truncated | asset sync missing or stale | check the `cp` line and rebuild |
| `btproxy` hangs or reads zero bytes | mock read lacks `nextOffset`/`eof` | return the full FileApi read contract |

---

## 12. Security notes

- The debug key is shared and non-secret. It provides update continuity for
  sideloaded builds, not production security.
- Do not publish `debug.keystore` or source archives containing it. The
  packaging script excludes it.
- Assets are public to any local app that can reach loopback. Never put a
  token, key, credential, or private file path in an asset.
- The APK signature and release `SHA256SUMS` are the integrity boundary. Verify
  both before installing.
- `MANAGE_EXTERNAL_STORAGE` is required for full shared-storage access. This is
  a sideload app, not a Play Store target.
- The build is not byte-for-byte reproducible: timestamps and signing can
  change the hash. Treat a new build as a new artifact and record its hash.
- Rebuilding the same source is not an excuse to reuse a `versionCode`.

---

## 13. Porting the pipeline to another app

1. Copy the tree structure: `android/app/src/main/{java,res,assets}`,
   `scripts/`, `libs/`, `tools/`, `debug.keystore`,
   `next-version.properties`.
2. Change the package in `AndroidManifest.xml`, Java package directories, and
   `R` imports.
3. Change the launcher activity and app label.
4. Set `minSdkVersion`/`targetSdkVersion` and install the matching
   `android.jar`.
5. Remove LatchKey-specific code, endpoints, permissions, and publication
   paths.
6. Replace the agent assets and client, or remove them.
7. Replace the version consistency check paths (`ServerRuntime.VERSION` is
   LatchKey-specific).
8. Replace the release directory and collision guard with your app's name.
9. Add your tests; keep the source archive and SHA-256 step.
10. On first build, verify badging, assets, signer, alignment, and install.

The non-negotiable invariants are: unique `versionCode`, matching signer,
`zipalign` before `apksigner`, assets linked with `-A`, and a source snapshot
whose tests pass after extraction.

---

## 14. Known limitations

- No Gradle means no AAR resource merging, no dependency graph, and no
  transitive dependency resolution. Vendor every jar.
- No Kotlin compiler, Compose, AndroidX, Data Binding, or annotation
  processing. This is a Java/XML pipeline.
- No native libraries are packaged. Adding JNI requires a separate `jniLibs`
  step.
- No multidex. The app must fit in one dex.
- No R8 shrinking or obfuscation. `classes.dex` contains the app and the
  vendored library as compiled.
- No lint, no unit-test runner, and no instrumentation-test runner. Tests are
  ordinary Node/Java programs under `tests/`.
- No incremental compilation; every build recompiles everything.
- No CI configuration. The pipeline is a shell script plus a deterministic
  source snapshot.
- The debug signer is not production-grade.

These limitations are acceptable for LatchKey's scope and are the reason the
pipeline stays small enough to audit and run on the phone.
