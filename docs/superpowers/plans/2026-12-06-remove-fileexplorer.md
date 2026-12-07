# Remove FileExplorer from LatchKey Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Completely remove the built-in File Explorer page (`FilesPage`) and all its UI entry points from LatchKey, leaving a clean build with no broken references or runtime crashes.

**Architecture:** The File Explorer is a single page wired into `MainActivity` via a tab bar, navigation drawer, and page stack. Its UI is built in `FilesPage.java`, which uses `TileAdapter` for grid view and defines an `Entry` data class. The plan removes the page class, its adapter, all references in `MainActivity`, updates page indices, and adjusts the selftest suite. No other LatchKey components (pairing, LAN, Bluetooth, RPC server, diagnostics) depend on `FilesPage`.

**Tech Stack:** Java 8 (Android), no Gradle (aapt2/javac/D8 build), Node.js selftest (`tests/selftest.mjs`).

**Spec:** This plan is the spec; no external design doc.

## Global Constraints
- Minimum SDK 26, target SDK 35 (unchanged).
- No new dependencies; only deletions and reference clean‑up.
- Keep versionCode monotonic – bump to next unused value when the branch is merged.
- All existing non‑FileExplorer functionality (Home, Security, Audit, Settings, pairing, LAN, Bluetooth, RPC) must continue to work unchanged.
- Selftest must pass after changes (`node tests/selftest.mjs` → `EXIT=0`).

## Review Focus
1. **Active page index shift** – After removing `PAGE_FILES`, the remaining pages (Home=0, Security=1, Audit=2, Settings=3) must be referenced correctly in `MainActivity` page array, tab bar, drawer, and `activePage` checks. *Test:* `MainActivity` page array length and order.
2. **TileAdapter removal** – No other class imports `TileAdapter` or `FilesPage.Entry`. *Test:* grep for `TileAdapter` / `FilesPage.Entry` in `android/app/src/main/java` after deletion.
3. **Selftest references to PAGE_FILES / FilesPage** – All assertions that expect the Files page must be removed or rewritten. *Test:* `node tests/selftest.mjs` passes.
4. **Manifest / resources** – No layout XML or menu resources reference the Files page (they don't, but verify). *Test:* grep `Files` in `res/`.
5. **No dangling imports** – After deleting `FilesPage.java` and `TileAdapter.java`, `MainActivity` must compile without `import io.latchkey.bridge.FilesPage` or `TileAdapter`. *Test:* `javac` compilation succeeds.

---

### Task 1: Delete FilesPage and TileAdapter source files

**Files:**
- Delete: `android/app/src/main/java/io/latchkey/bridge/FilesPage.java`
- Delete: `android/app/src/main/java/io/latchkey/bridge/TileAdapter.java`

**Interfaces:**
- Consumes: none
- Produces: removal of `FilesPage` class (including `Entry` inner class) and `TileAdapter` class.

- [ ] **Step 1: Write failing test** – Add a temporary selftest assertion that the files no longer exist (will fail until deletion).
```js
const fs = require('fs');
assert.ok(!fs.existsSync('android/app/src/main/java/io/latchkey/bridge/FilesPage.java'), 'FilesPage.java must be deleted');
assert.ok(!fs.existsSync('android/app/src/main/java/io/latchkey/bridge/TileAdapter.java'), 'TileAdapter.java must be deleted');
```

- [ ] **Step 2: Run test to verify it fails**  
  `node tests/selftest.mjs` → expect assertion error for existing files.

- [ ] **Step 3: Delete the two files** (`rm` the files).

- [ ] **Step 4: Run test to verify it passes**  
  `node tests/selftest.mjs` → the new assertions pass.

- [ ] **Step 5: Commit**  
  ```bash
  git add android/app/src/main/java/io/latchkey/bridge/FilesPage.java android/app/src/main/java/io/latchkey/bridge/TileAdapter.java tests/selftest.mjs
  git commit -m "chore: delete FilesPage and TileAdapter source files"
  ```

---

### Task 2: Remove Files page wiring from MainActivity

**Files:**
- Modify: `android/app/src/main/java/io/latchkey/bridge/MainActivity.java` (lines around PAGE constants, page array, tab bar, drawer, activePage checks)

**Interfaces:**
- Consumes: `PAGE_HOME`, `PAGE_SECURITY`, `PAGE_AUDIT`, `PAGE_SETTINGS` constants (renumbered).
- Produces: Updated constants, `pages[]` array without Files page, tab bar without Files tab, drawer without Files entry, `activePage` logic adjusted.

- [ ] **Step 1: Write failing test** – Selftest assertion that `PAGE_FILES` constant is absent and `pages.length == 4`.
```js
const mainSource = fs.readFileSync('android/app/src/main/java/io/latchkey/bridge/MainActivity.java','utf8');
assert.ok(!/PAGE_FILES\s*=/.test(mainSource), 'PAGE_FILES constant must be removed');
assert.ok(/pages\s*=\s*new View\[\]\s*\{\s*buildHomePage\(\),\s*buildSecurityPage\(\),\s*buildAuditPage\(\),\s*buildSettingsPage\(\)/.test(mainSource), 'pages array must have four entries in correct order');
```

- [ ] **Step 2: Run test to verify it fails** (constant still present, pages array has 5 entries).

- [ ] **Step 3: Edit MainActivity.java**  
  - Remove `private static final int PAGE_FILES = 1;`.  
  - Shift subsequent constants: `PAGE_SECURITY = 1`, `PAGE_AUDIT = 2`, `PAGE_SETTINGS = 3`.  
  - Update `PAGE_TITLES` array to `{"Home","Security","Audit","Settings"}`.  
  - Change `pages = new View[] { buildHomePage(), FilesPage.build(this), buildSecurityPage(), buildAuditPage(), buildSettingsPage() };` to `pages = new View[] { buildHomePage(), buildSecurityPage(), buildAuditPage(), buildSettingsPage() };`.  
  - Remove the tab item for Files (the `tabItem(PAGE_FILES, "Files", R.drawable.ic_folder)` block).  
  - Remove the drawer item for Files (`drawerItem(PAGE_FILES, "Files", R.drawable.ic_folder)`).  
  - Update any `activePage == PAGE_FILES` checks (e.g., line 1566) – remove or adjust to new indices.  
  - Remove import `import io.latchkey.bridge.FilesPage;` if present.

- [ ] **Step 4: Run test to verify it passes**  
  `node tests/selftest.mjs` → new assertions pass; also run `javac` compilation (see Task 5) to ensure no import errors.

- [ ] **Step 5: Commit**  
  ```bash
  git add android/app/src/main/java/io/latchkey/bridge/MainActivity.java tests/selftest.mjs
  git commit -m "refactor: remove Files page from MainActivity wiring"
  ```

---

### Task 3: Update selftest suite – remove FilesPage‑specific assertions

**Files:**
- Modify: `tests/selftest.mjs` (remove or rewrite assertions that reference `PAGE_FILES`, `FilesPage`, `showRailSettings`, `viewSelected`, etc.)

**Interfaces:**
- Consumes: updated source after Tasks 1‑2.
- Produces: a selftest that passes without Files page.

- [ ] **Step 1: Write failing test** – The existing selftest already contains the assertions; they will fail once FilesPage is gone (they expect the code to exist). We'll replace them with a single assertion that the removed strings are absent.

- [ ] **Step 2: Run test to verify it fails** (current selftest passes before removal; after Tasks 1‑2 it will fail on missing `FilesPage`).

- [ ] **Step 3: Edit selftest.mjs** – Delete the blocks:
  - `assert.match(updatePageLabelSource, /activePage == PAGE_FILES/...` (line ~318)
  - The whole FilesPage source loading block (`const filesPageSource = ...` line ~361) and subsequent assertions (`showRailSettings`, `viewSelected`, remote open, etc.).
  - Keep unrelated tests (pairing, crypto, bluetooth, diagnostics, etc.).

- [ ] **Step 4: Run test to verify it passes**  
  `node tests/selftest.mjs` → `EXIT=0`.

- [ ] **Step 5: Commit**  
  ```bash
  git add tests/selftest.mjs
  git commit -m "test: remove FilesPage assertions from selftest"
  ```

---

### Task 4: Verify clean compilation and release build

**Files:**
- No source changes (verification only)

**Interfaces:**
- Consumes: all previous tasks.
- Produces: successful `javac`, D8, aapt2 link, signed APK.

- [ ] **Step 1: Run full build**  
  ```bash
  cd /root/Latchkey && bash scripts/build-apk-nogradle.sh
  ```
  Expected: `BUILD_EXIT=0`, APK produced at `build/nogradle/Latchkey-vX.Y.Z+CODE.apk`.

- [ ] **Step 2: Run release verifier**  
  ```bash
  node scripts/verify-release.mjs /sdcard/Download/Latchkey/releases/vX.Y.Z+CODE
  (cd /sdcard/Download/Latchkey/releases/vX.Y.Z+CODE && sha256sum -c SHA256SUMS)
  /opt/android-sdk/build-tools/36.0.0/aapt2 dump badging <apk> | grep '^package:'
  ```
  Expected: all checks pass, versionCode bumped.

- [ ] **Step 3: Commit version bump** (if versionCode updated in `next-version.properties`, `AndroidManifest.xml`, `ServerRuntime.java`, `README.md`).
  ```bash
  git add next-version.properties android/app/src/main/AndroidManifest.xml android/app/src/main/java/io/latchkey/bridge/ServerRuntime.java README.md
  git commit -m "chore: bump version for FileExplorer removal"
  ```

---

### Task 5: Documentation cleanup (optional but recommended)

**Files:**
- Modify/Delete: `docs/FILEEXPLORER_SOJOURNER_PATCHES.md`, `docs/superpowers/specs/2026-12-04-latchkey-sojourner-explorer-catch-up-design.md` – remove or mark as obsolete.
- Update: `README.md` – remove any mention of "File Explorer" feature.

**Interfaces:** None (docs only).

- [ ] **Step 1: Edit README.md** – delete the "File Explorer" row from the App pages table and any descriptive paragraph.

- [ ] **Step 2: Move or delete the two spec docs** (e.g., rename to `*.obsolete.md` or delete).

- [ ] **Step 3: Commit**  
  ```bash
  git add README.md docs/FILEEXPLORER_SOJOURNER_PATCHES.md docs/superpowers/specs/2026-12-04-latchkey-sojourner-explorer-catch-up-design.md
  git commit -m "docs: remove File Explorer documentation"
  ```

---

## Self‑Review Checklist (per writing‑plans skill)

1. **Spec coverage** – All references to FilesPage identified (MainActivity, TileAdapter, selftest, docs). Each has a task.
2. **Step scan** – Every step is a single verifiable action (delete file, edit constant, run test, build).
3. **Type consistency** – No new types introduced; only removals.
4. **Review Focus** – Five risk items listed with owning tasks (Tasks 2, 3, 4).
5. **Proportion** – Plan length ~200 lines vs. spec (one sentence). No code bodies beyond minimal test snippets.

---

**Plan complete and saved to `docs/superpowers/plans/2026-12-06-remove-fileexplorer.md`.**  
Please review the plan. Which execution approach would you prefer?

- **Subagent-driven** – A fresh subagent implements each task and a fresh reviewer checks it before the next one starts, then a whole‑branch review at the end. Most thorough; costs a fresh context per task and per review.
- **Native** – I implement every task myself in this session, the way this harness runs work, then one fresh reviewer on the most capable model checks the whole branch. Cheapest and fastest; no independent review until the end. Runs well with a mid‑tier session model, since the plan carries the design.

**For this plan I recommend Native, because the tasks are sequential deletions/edits with minimal inter‑task interface coupling and a single final build verification. Does the plan capture what you want, and which approach should we use?**