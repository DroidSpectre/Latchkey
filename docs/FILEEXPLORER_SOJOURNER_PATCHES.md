# LatchKey FileExplorer — Sojourner patch spec

Date: 2026-12-02
Status: P1-P5 implemented in v2.8.3+64; P6-P9 added by the approved follow-up design
Follow-up: `docs/superpowers/specs/2026-12-04-latchkey-sojourner-explorer-catch-up-design.md`
Line numbers below are historical; use the named methods as anchors in the current source.

## Intent

LatchKey 2.5.7+46 is the source Sojourner was ported from. Since the port,
Sojourner has fixed two real FileExplorer bugs and several layout problems.
LatchKey's `FilesPage.java` still contains the same defects, so a user can get a
paste-conflict dialog with no visible choices and no working Back button, and
rail icons can open a stale breadcrumb folder instead of their home folder.

Port only the targeted fixes. Do not turn LatchKey's FileExplorer into Sojourner.

## Goals

- Make the paste-conflict dialog usable and dismissible.
- Make rail clicks always open the rail location's home path.
- Make the rail and top tool row fit the available width.
- Discover the removable SDCard through public storage APIs instead of scanning
  raw `/storage` directories.
- Preserve LatchKey's LAN/BT rail entries, pairing, and the agent-facing `FileApi`.

## Non-goals / anti-goals

- No Sojourner Trash index, Restore, Delete forever, or Empty Trash port.
- Original scope excluded hidden-file toggle, themes, Grid view and sort control;
  hidden files, Sort and Grid/thumbnails were later added by the approved follow-up design.
- No multi-select or archive support in the FileExplorer.
- No changes to `FileApi`'s `/storage` root, RPC operations, or pairing flows.
- No LAN/BT feature work; LatchKey keeps those locations.
- No wholesale replacement of `FilesPage.java` with Sojourner's version — that
  would drop LAN/BT and break LatchKey's bridge-focused UI.

## Constraints

- LatchKey was at `versionCode=46`, `versionName=2.5.7` when this spec was written;
  this port ships as `2.8.3+64`. Never overwrite an existing release directory or
  source archive. Commit the work before building.
- Java 7-style source, no lambdas, no AndroidX, no native libraries.
- LatchKey now has mutable theme colors in `Ui.java`; use `Ui.TEAL`, not Sojourner's
  `Ui.ACCENT`.
- LatchKey has five primary tools (Home, Back, Up, Forward, Refresh) plus a compact
  options row; there is no Settings rail item in LatchKey.
- LatchKey has a git repository; commit before every build.

## Approaches considered

1. **Wholesale port of Sojourner's `FilesPage.java`** — rejected: it removes
   LAN/BT locations and assumes Sojourner-only classes (`ArchiveService`,
   `AppLogStore`, `RemovableStore`, `ThemePalette`, `DataRegistry`).
2. **Targeted patches only** — chosen: five small, independent edits with low
   regression risk and no bridge/API changes.
3. **Leave LatchKey unchanged** — rejected: the conflict-dialog and rail-home
   defects are confirmed in source and are user-visible.

## Chosen patches

### P1 — Conflict dialog (highest priority)

Current: `android/app/src/main/java/io/latchkey/bridge/FilesPage.java:642-666`
uses `setTitle("Name already exists")`, `setMessage(message)`,
`setCancelable(false)`, and `setItems(new CharSequence[] { "Rename", "Replace",
"Skip", "Cancel" }, ...)`. Android's `AlertController` only attaches the item
list when no message is set, so no choices render and Back cannot dismiss it.

Apply the Sojourner v1.5.1 pattern (Sojourner `FilesPage.java:1895`,
`dialogTitle()`):

- Build a `TextView` containing `title + "\n\n" + detail` with `Ui.text(...)`,
  `Ui.TEXT`, `Ui.sansMedium()`, and padding from `Ui.dp(...)`.
- Use `.setCustomTitle(view)` instead of `.setTitle(...).setMessage(...)`.
- Keep the exact four-item `setItems(...)` array and the existing `which`
  branch logic.
- Remove `.setCancelable(false)` and add `setOnCancelListener(...)` that sets
  status to `Paste cancelled`.

Leave `deleteSelected()`'s confirmation dialog at `:848` alone: it has positive
and negative buttons, so it is not affected by this bug.

### P2 — Rail home reset

Current: `:353-361` assigns `current = location` and then `refresh()`;
`navigate()`/`back()`/`forward()`/`home()` mutate `current.path` on the shared
`Location` objects defined at `:1016-1035`.

Apply the Sojourner v1.6 pattern (Sojourner `FilesPage.java:619-620`):

- Add `Location.copy()` that creates a new `Location` with the same fields and
  copies `path`.
- In the rail click listener use `current = location.copy();` followed by
  `current.path = location.defaultPath;` before clearing selection.

LatchKey has no persisted explorer state, so no buildView restore change is
needed.

### P3 — Adaptive top tool row

Current: `iconButton()` at `:229-240` uses fixed `44 x 38 dp` buttons with `4 dp`
right margins.

Apply the Sojourner v1.6 pattern (Sojourner `FilesPage.java:438`):

- Layout params `new LinearLayout.LayoutParams(0, Ui.dp(activity, 36), 1f)`.
- Right margin `2 dp`, min width `0`, padding `2 dp`, glyph text size `15 f`.
- Give the tools row an explicit `MATCH_PARENT` width so the five weighted
  buttons share it.

### P4 — Adaptive rail sizing and order

Current: fixed `78 dp` rail at `:100-102`, `20 dp` icons at `:347`, SDCARD-first
order in `loadLocations()` at `:256-290`.

Apply the Sojourner v1.6 pattern (Sojourner `FilesPage.java:182`, `:77`,
`:468`):

- Compute `railWidthDp` from `DisplayMetrics` as
  `max(78, min(104, widthDp * 0.24))`.
- Scale rail icon size with the rail: `max(20, min(28, railWidthDp / 4))`, label
  `11 f`.
- Reorder to MainStorage, Downloads, Images, Recycle Bin, removable SDCard,
  then the existing LAN and BT peer locations. Keep peers at the bottom; there
  is no Settings item to move.

### P5 — Removable storage discovery

Current: `removableStorage()` at `:292-303` scans `new File("/storage")` and
returns the first readable child that is not `emulated` or `self`.

Apply a minimal version of Sojourner's v1.5 `RemovableStore`/`RemovablePaths`
approach:

- Derive candidate roots from `Context.getExternalFilesDirs(null)` and
  `StorageManager.getStorageVolumes()` / `StorageVolume.getDirectory()`.
- Check mounted state with `Environment.MEDIA_MOUNTED` and
  `MEDIA_MOUNTED_READ_ONLY`.
- Keep one `SDCARD` rail location so the rest of `FilesPage` is unchanged.
- Do **not** add SAF grant buttons or Settings status rows — LatchKey's Home
  page already owns permission state.
- Do **not** change `FileApi`'s `/storage` root or any RPC path handling.

### No patch — Trash

`trashPath()` at `:315-328` already detects device `.Trash` candidates. Sojourner
v1.7 adopted this pattern (read-only) in `deviceTrashRoot()` /
`collectDeviceTrash()` (Sojourner `FilesPage.java:517`, `:532`). No LatchKey
change is needed here.

## Verification plan

- Add structural checks equivalent to Sojourner's `dialogs`, `v160`, and `v170`
  audit modes:
  - no dialog builder block combines `setMessage(` with `setItems(`;
  - rail click contains `location.copy()` and `defaultPath`;
  - rail order check for main → downloads → images → trash → sdcard → lan/bt;
  - no raw `new File("/storage")` scan in `FilesPage.java`.
- Re-run LatchKey's existing JVM tests (`tests/BtFramesTest.java`,
  `tests/CryptoInterop.java`, `tests/selftest.mjs`).
- Build `2.6.0+47` into a new release directory; verify `SHA256SUMS`, badging,
  and that earlier release directories are unchanged.
- Manual device check: paste onto an existing name shows four choices and Back
  cancels; breadcrumb then rail click opens the rail home; all tools fit; SD card
  location appears when a card is mounted; LAN/BT locations still appear.

## Left to the builder

- Exact placement of the new helper methods in `FilesPage.java`.
- Whether to share Sojourner's path helper verbatim or inline the small
  derivation in LatchKey; prefer inline because LatchKey has no data-layer
  abstraction for one location.
- Final version name (`2.6.0+47` recommended given two bug fixes plus UX work).

## Port status, 2026-12-04

- P1 conflict dialog — done.
- P2 rail home reset — done.
- P3 adaptive primary tool row — done.
- P4 adaptive rail width and local order — done.
- P5 removable discovery — already present from an earlier release.
- P6 hidden files, P7 nine-mode Sort, P8 List/Grid, P9 thumbnails — added by the
  approved follow-up design, which supersedes this document's original scope and
  version recommendation. Build target is `2.8.3+64`.
