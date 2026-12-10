# Reusable no-Gradle build pipeline

A **project-agnostic** Android APK pipeline: one generic builder +
per-project `build.json` + hooks. Nothing project-specific is baked in;
LatchKey, Sojourner, and BionicShell contributed the reference shapes
(see `examples/`), but the pipeline itself knows none of them.

> Tools (JDK, SDK, NDK, ECJ, …) are **never bundled**. Fetch them per
> [`fetch-tools.sh`](fetch-tools.sh) and point env vars at them.
> Secrets (keystores, passwords) are never committed — `build.json`
> names the keystore path; you supply the file locally.

## Pipeline

```
build.json ──► build-apk.sh
  pre_build hooks ──► aapt2 compile ──► aapt2 link (+R.java, +assets)
  ──► javac (or ECJ) ──► D8 ──► zip dex ──► zipalign ──► apksigner
  ──► post_build hooks ──► publish + SHA256SUMS (+ optional source tarball)
```

Universal rules (inherited from all three reference projects):

- `versionCode` is immutable identity: publishing refuses a reused code
  (dev rebuilds need `--overwrite`).
- Every publish writes `SHA256SUMS`; projects may add Ed25519 signing
  via a `post_build` hook (LatchKey does).
- Toolchain via env: `JAVA_HOME`, `ANDROID_HOME`, `AAPT2`, `R8JAR`,
  `ANDROID_JAR`, `ZIPALIGN`, `APKSIGNER`, `ECJ_JAR` (optional).

## Usage

```sh
# copy the example, edit versions/paths/signing/hooks:
cp docs/build-pipeline/build.json.example build.json
# …or start from a worked example:
cp docs/build-pipeline/examples/latchkey.build.json build.json

bash docs/build-pipeline/build-apk.sh --dry-run   # config + toolchain check
bash docs/build-pipeline/build-apk.sh             # full build + publish
bash docs/build-pipeline/build-apk.sh --overwrite # dev rebuild of same version
```

Requirements on the host: `python3`, JDK 17, Android SDK platform
(android-35+), build-tools 36.0.0 (`aapt2`, `d8.jar`, `zipalign`,
`apksigner`), `zip`, `tar`. Node is needed *only* if a project's hooks
use it (LatchKey discovery/SBOM signing).

## `build.json` schema

| Field | Meaning |
|---|---|
| `versionName` / `versionCode` | Stamps; keep in sync with manifest/version.properties (pipeline refuses mismatch only if your hook checks — add a `pre_build` check) |
| `app.name` / `app.package` / `app.minSdk` / `app.targetSdk` | APK naming, package, SDK levels |
| `paths.src/res/manifest/assets/out/releaseDir/publishDir` | Layout (`publishDir` = on-device Download mirror; empty = local only) |
| `signing.keystore/alias/storePass/keyPass` | Local debug/release key (gitignored) |
| `publish.sourceArchive` | `true` → whole-tree tarball excluding `build/`, keystores, `tools/` |
| `hooks.pre_build[]` / `hooks.post_build[]` | Shell commands, cwd = project root, run in order; non-zero aborts |

Vendored jars under `<root>/libs/*.jar` are auto-discovered onto the
compile/dex classpath (both reference shell pipelines do this).

## Special cases / incorporating extra steps (worked examples)

- **LatchKey** (`examples/latchkey.build.json`): discovery + SBOM +
  Ed25519 signing live in `pre_build`/`post_build` hooks calling the
  project's own `scripts/*.mjs` — the generic builder stays clean.
  Assets (`-A`) are passed only when `paths.assets` exists.
- **Sojourner** (`examples/sojourner.build.json`): plain pipeline, no
  hooks; `libs/` holds archive jars. `--overwrite` replaces its
  `OVERWRITE_RELEASE=1` convention.
- **BionicShell** (`examples/bionicshell.build.json`): ECJ instead of
  javac (`ECJ_JAR` env), native compile + llama fetch as `pre_build`
  hooks (`scripts/build_native.py`, `fetch_llama.py`), JUnit/script
  tests as `post_build`. Its version source is `app/version.properties`
  — mirror it into `build.json` (or generate `build.json` from it in a
  hook). Payload `.so` files stay gitignored/fetchable, never committed.

Adding your own step: put it in `pre_build` (prep/generated code) or
`post_build` (tests, signing manifests, publishing extras). If a step
must run *between* compile and dex, split it into a project wrapper
script invoked from `pre_build` that stages inputs — keep the generic
builder free of project logic.

## Migrating an existing app

1. Copy `build.json.example`, fill versions/paths/signing.
2. Move project-only prep (generated site, native builds, signing) into hooks.
3. Run `--dry-run`, fix toolchain paths, run full build, compare APK
   badging (`aapt2 dump badging`) with the old artifact, verify checksums.
4. Keep the old script one release as fallback; delete after parity.

## Fetching the tools

Run [`fetch-tools.sh`](fetch-tools.sh) — it *prints* the commands
(nothing auto-executes). Summary: JDK 17 + Android SDK
(`sdkmanager "platforms;android-35" "build-tools;36.0.0"`) + your own
`keytool`-generated keystore. Optional: ECJ jar, NDK, cross-compilers,
llama fetch — only for projects whose hooks need them.
