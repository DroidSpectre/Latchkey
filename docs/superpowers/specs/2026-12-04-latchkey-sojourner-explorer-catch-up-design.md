# LatchKey File Explorer — Sojourner catch-up design

Status: Approved 2026-12-04 — implemented in v2.8.3+64.

Date: 2026-12-04.

## Context

Sojourner is the upstream file-explorer lineage. Its latest tree is `v1.7.0+12` at
`/root/Aetherix-Explorer` (HEAD `d01ee41`, release
`/sdcard/Download/Aetherix-Explorer/releases/v1.7.0+12/`). LatchKey is currently
`v2.8.2+63` at `/root/Latchkey` (latest release
`/sdcard/Download/Latchkey/releases/v2.8.2+63/`).

LatchKey's `docs/FILEEXPLORER_SOJOURNER_PATCHES.md` is still marked “proposed,
not implemented”. Only P5 (removable-storage discovery) from that document was
ported; P1–P4 were not. The user asked for the targeted catch-up plus hidden-files
toggle, Sort, and Grid/thumbnails, explicitly excluding archive viewing and any
change that would break LatchKey's bridge features.

## Intent and why

Bring LatchKey's built-in `FilesPage` up to the parts of Sojourner that matter for
an agent-facing loopback explorer: correct dialog behavior, stable navigation,
adaptive layout on narrow screens, display control (hidden files, sort, grid), and
local thumbnails. Preserve LatchKey's LAN/BT peers, RPC-backed remote browsing,
pairing, theme/style system, and current five-page shell.

## Goals

- Port the four documented Sojourner patches P1–P4.
- Add hidden-files toggle, nine-mode Sort, List/Grid switch, and local thumbnails.
- Keep every setting local to LatchKey and scoped to `FilesPage`.
- Add regression checks before each patch (TDD: RED then GREEN).
- Ship one new immutable release with a single version bump.

## Non-goals

- Archive viewer, archive creation/extraction, or archive virtual directories.
- Sojourner's own trash/restore/empty flows; device-trash display stays as-is.
- Search, activity-log UI, permission/SAF settings screens, themes/settings pane.
- Any change to `FileApi` operations, RPC envelopes, pairing, or loopback binding.
- `File.listFiles()` replacement with a different storage abstraction.
- Page-level `ScrollView`, AndroidX, RecyclerView, native libraries, or image libs.
- Remote thumbnail decoding over LAN/BT.

## Constraints

- Java 7-style code: anonymous inner classes, explicit generic types, no lambdas,
  no diamond operator.
- Framework-only widgets: `GridView`, `BaseAdapter`, `AlertDialog`,
  `BitmapFactory`, `ThumbnailUtils`, `LruCache`/`LinkedHashMap`, `SharedPreferences`.
- Preferences live in `latchkey_ui`; new keys use `files_show_hidden`,
  `files_sort_mode`, `files_view_mode`.
- Use `Ui.TEAL`, `Ui.CARD_DEEP`, `Ui.CARD`, `Ui.TEXT`, `Ui.MUTED`, `Ui.FAINT`;
  there is no `Ui.ACCENT` in LatchKey.
- LAN/BT rail entries must remain below local locations. `isRemote()` stays keyed
  on location type only.
- Remote `list` is page-local (`offset=0, limit=500`); sorting/filtering remote
  rows happens in the UI, never by changing `FileApi.list()`.
- New dynamically created views must call `setFilterTouchesWhenObscured(true)`.
- `EventLog.info("ui", ...)` is available before `FilesPage.build()`.
- `Scripts/build-apk-nogradle.sh` refuses reused version codes; build only after
  committing the complete patch set.

## Approaches considered

1. **Targeted patches (chosen):** port only the documented gaps plus the four
   requested extras. Low risk; preserves LatchKey-specific code. This is the
   approach the user selected.
2. **Broad catch-up (rejected):** also port own trash, archive browsing,
   permission/SAF panes and Sojourner's full settings UI. Too large and conflicts
   with LatchKey's file-root/RPC model.
3. **Full replacement (rejected):** swap in Sojourner's `FilesPage` and re-adapt
   peers/RPC. Highest fidelity but most likely to break LatchKey behavior.

## Ordered patch specification

Each patch below is committed separately. Before each code change, add structural
assertions to `/root/Latchkey/tests/selftest.mjs`, watch them fail, then implement
until `node tests/selftest.mjs` passes. Line numbers are current at `e14dbb0` and
may drift; method names are the stable anchors.

### P1 — Conflict-dialog fix (Sojourner v1.5.1)

Source: `/root/Aetherix-Explorer/.../FilesPage.java` `dialogTitle()` ~1895 and
conflict branch ~1938–1962; commit `0649284`.

Landing spot: `/root/Latchkey/android/app/src/main/java/io/latchkey/bridge/FilesPage.java`,
method `pasteClipboard()` (currently ~698–738).

Changes:
- Add `private TextView dialogTitle(String title, String detail)` using
  `Ui.text(activity, title + "\n\n" + detail, 15f, Ui.TEXT, Ui.sansMedium())`,
  padding `Ui.dp(activity, 24)`, `Ui.dp(activity, 20)`,
  `Ui.dp(activity, 24)`, `Ui.dp(activity, 8)`.
- Replace the broken `.setTitle(...).setMessage(message).setCancelable(false).setItems(...)`
  builder with `.setCustomTitle(dialogTitle("Name already exists", message))`
  plus the same four `setItems` choices and `which` branches.
- Remove `setCancelable(false)`; Back dismisses normally.
- Do not touch the `deleteSelected()` confirmation dialog.

Tests: no builder block contains both `setMessage(` and `setItems(`;
`dialogTitle(` exists; conflict still has Rename/Replace/Skip text.

### P2 — Rail home reset (Sojourner v1.6.0)

Source: Sojourner `renderRail()` ~617–620 and `Location.copy()` ~2758; commit
`0188632`.

Landing spot: `FilesPage.java`, `Location` (~1087–1108) and `renderRail()` click
listener (~364–376).

Changes:
- Add `Location copy()` constructing a new `Location(type, id, label,
  defaultPath, icon)` and copying `path`.
- In the rail click listener use `current = location.copy(); current.path =
  location.defaultPath;` before clearing selection and refreshing.
- Keep `openPeer()`'s direct assignment unchanged.

Tests: rail click contains `location.copy()` and `defaultPath`; `Location copy()`
exists.

### P3 — Adaptive primary tool row (Sojourner v1.6.0)

Source: Sojourner `iconButton()` ~437–450 and tools row ~235; commit `0188632`.

Landing spot: `FilesPage.java`, `buildView()` tools block (~122–145) and
`iconButton()` (~229–240).

Changes:
- Give the tools row explicit `LinearLayout.LayoutParams(MATCH_PARENT,
  WRAP_CONTENT)` when added to `pane`.
- In `iconButton()` use text size `15f`, `setMinWidth(0)`/`setMinimumWidth(0)`,
  horizontal padding `Ui.dp(activity, 2)`, params
  `(0, Ui.dp(activity, 36), 1f)`, right margin `Ui.dp(activity, 2)`, and
  `Ui.TEAL`.
- Keep the existing five navigation buttons only.

Tests: tools row has `MATCH_PARENT`; `iconButton()` has
`0, Ui.dp(activity, 36), 1f` and no fixed 44×38 dp params.

### P4 — Adaptive rail width and order (Sojourner v1.6.0)

Source: Sojourner `loadLocations()` ~468–482 and `renderRail()` ~610–611.

Landing spot: `FilesPage.java` field near `rail` (~46), `buildView()` (~91–103),
`renderRail()` (~340–379), `loadLocations()` (~256–289).

Changes:
- Add `private int railWidthDp = 78;`.
- Compute `railWidthDp = (int) Math.max(78f, Math.min(104f, widthDp * 0.24f))`
  from `activity.getResources().getDisplayMetrics()` with a density guard.
- Use `Ui.dp(activity, railWidthDp)` for the rail width.
- In `renderRail()`, use `iconSize = Math.max(20, Math.min(28, railWidthDp / 4))`
  and label size `11f`.
- Reorder local locations to MainStorage, Downloads, Images, Recycle Bin, SDCARD,
  then keep existing LAN loop and BT loop at the bottom.

Tests: `railWidthDp` formula present; local order markers appear before LAN/BT
loops; no raw `new File("/storage")` scan.

### P5 — Hidden-files toggle

Source: Sojourner `showHidden` (~96), `toggleHidden()` (~864–871), and
`listEntries(..., boolean includeHidden)` (~1632–1762).

Landing spots: `FilesPage.java` fields (~51–67), constructor (~69–71), options
row in `buildView()` (after P3), `listEntries()` (~554–592), `copyTree()` (~783–797),
`Entry` (~1071–1085).

Changes:
- Add `private boolean showHidden;`, loaded from
  `latchkey_ui` / `files_show_hidden` (default `false`).
- Add a compact second `options` row directly under the primary tools row with
  three weighted buttons (`HIDDEN`, `SORT ⇅`, `GRID`/`LIST`); P6/P7 reuse it.
  Use `actionButton`-style buttons and `setFilterTouchesWhenObscured(true)`.
- Add `private void toggleHidden()` that flips the field, persists with
  `.apply()`, logs `EventLog.info("ui", "files", "hidden " + on)`, refreshes,
  and updates the options-row label/styling.
- Change `listEntries(Location, String)` to
  `listEntries(Location, String, boolean includeHidden)`:
  - remote rows: skip `row.optBoolean("hidden", false)` when filtering;
  - local rows: skip `child.getName().startsWith(".")` when filtering.
- Add `final boolean hidden` to `Entry`, populated from remote JSON and local
  names.
- `refresh()` passes `showHidden`; internal copy enumeration
  `copyTree()` calls `listEntries(source, fromDir, true)` so hidden files are
  never dropped during copy.
- The toggle controls display only; no `FileApi`/RPC change.

Tests: `files_show_hidden` key; `listEntries(..., boolean includeHidden)`;
`listEntries(source, fromDir, true)` in `copyTree()`; both filter guards present.

### P6 — Nine-mode Sort

Source: Sojourner `SORT_LABELS`/`SORT_VALUES` (~53–60), `showSortDialog()`
(~1492–1517), `sortEntries()`/`typeRank()` (~1519–1552); commit `0188632`/v1.2.3.

Landing spots: `FilesPage.java` fields/constructor (~51–71), `showSortDialog()`
and comparator helpers near `formatSize()` (~1025–1029), `listEntries()` remote
and local branches (~554–592), options row from P5.

Changes:
- Add exact parallel arrays:
  `SORT_LABELS = {"No Sort","Name ▲","Name ▼","Size ▲","Size ▼","Date ▲","Date ▼","Type ▲","Type ▼"}`
  and
  `SORT_VALUES = {"none","name_asc","name_desc","size_asc","size_desc","date_asc","date_desc","type_asc","type_desc"}`.
- Add `private int sortMode;` persisted as `latchkey_ui` / `files_sort_mode`,
  default mode `name_asc`, label index resolved from `SORT_VALUES`.
- Wire the options-row `SORT ⇅` button to `showSortDialog()` using
  `AlertDialog.Builder(activity).setCustomTitle(...).setSingleChoiceItems(...)`
  and `setNegativeButton("Cancel", null)`. Never combine `setMessage()` with
  item lists; Back must dismiss.
- Selecting applies immediately, persists, logs, refreshes, dismisses.
- `sortEntries(List<Entry>)` semantics follow Sojourner: `none` returns raw order;
  directories always first; descending negates only the intra-group comparison;
  tie-break is case-insensitive name; `type` uses `typeRank(dir<link<file<other)`
  then extension then name.
- Apply `sortEntries(out)` at the end of both remote and local `listEntries()`
  branches. Remote list stays page-local (500 entries); no `FileApi` sort param.

Tests: all nine labels/values; `setSingleChoiceItems`; no `setMessage` in sort
dialog; `sortEntries(` called in both branches; `files_sort_mode` key.

### P7 — List/Grid view switch

Source: Sojourner fields (~81–86), `chooseViewMode()` (~857–862),
`updateViewVisibility()` (~1485–1490), `notifyEntries()` (~1476–1483).

Landing spots: `FilesPage.java` fields (~51–67), constructor (~69–71),
`buildView()` list slot (~162–188), options row from P5, `refresh()` (~478–500),
`finishRefresh()` (~545–552), adapters (~1031–1069).

Changes:
- Add `viewMode` (`"list"`/`"grid"`) persisted as
  `latchkey_ui` / `files_view_mode` (default `list`), plus fields `grid`,
  `gridAdapter`, and a shared `AdapterView.OnItemClickListener`.
- Factor the existing `ListView` item click/long-click listeners into fields and
  reuse the exact same listeners for the `GridView`.
- Build a `GridView` with `GridView.AUTO_FIT`, `Ui.dp(activity, 110)` column
  width, and `Ui.dp(activity, 8)` spacing, using the same `entries` list and
  `LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)` slot as the `ListView`.
  Never add a second permanently visible weighted child; swap visibility.
- Add `updateViewVisibility()` and call it from `finishRefresh()`.
- `notifyEntries()` notifies both adapters and pushes selection into the grid
  tile adapter.
- Wire the options-row `GRID`/`LIST` button to flip/persist `viewMode` and call
  `updateViewVisibility()` directly (no `activity.recreate()`; current folder,
  clipboard and selection must survive).
- Call `setFilterTouchesWhenObscured(true)` on the grid and generated tiles.

Tests: `GridView.AUTO_FIT`; `view_mode` key; both listeners reused; visibility
swap method present; no page-level `ScrollView` assertion still passes.

### P8 — Local thumbnails and tile adapter

Source: Sojourner `ThumbnailCache.java` (~166 lines) and `TileAdapter.java`
(~77 lines).

Landing spots: new files
`/root/Latchkey/android/app/src/main/java/io/latchkey/bridge/ThumbnailCache.java`
and `.../TileAdapter.java`; `FilesPage.java` fields/constructor and grid adapter
from P7.

Changes:
- Port a framework-only `ThumbnailCache` with `MAX_ENTRIES = 64`, access-order
  LRU, one daemon worker named `latchkey-thumbnails`, `get(File, int, ImageView)`,
  generation token via `System.nanoTime()`, and `activity.runOnUiThread`.
- Decode local images with `BitmapFactory`, videos with
  `ThumbnailUtils.createVideoThumbnail`, APK icons via `PackageManager`. Use a
  local extension helper; do not depend on Sojourner's `FileOps`.
- Port `TileAdapter extends BaseAdapter` with `selected` and `selectedIds`
  setters, `Ui.card(activity, Ui.CARD_DEEP, Ui.TEAL, 10)` selection, 64dp image,
  name and meta text using `Ui.sansMedium()`/`Ui.mono()`.
- Thumbnails apply only to local `dir`/`file` entries. LAN/BT and virtual/error
  entries get generic icons; no remote reads for thumbnails.
- Keep selection behavior identical to list mode.
- No resources, AndroidX, native libs, image-loading libraries, or archive code.

Tests: both new Java files exist; `ThumbnailCache` has `MAX_ENTRIES`,
`runOnUiThread`, `BitmapFactory`; `TileAdapter` has `selectedIds`; build stays
framework-only.

### P9 — Verification, docs, version and release

Not a function patch; the release gate after P1–P8.

- Add all structural checks to `tests/selftest.mjs` first, RED→GREEN per patch.
- Run `node tests/selftest.mjs` (includes Java interop, RPC, CLI/pairing, and
  existing source checks).
- Update `docs/FILEEXPLORER_SOJOURNER_PATCHES.md`: mark status superseded/completed
  for P1–P5, note P6–P9 added, correct stale line numbers, remove obsolete
  “no git repository” claim. Leave historical decisions intact.
- Bump `2.8.2+63` → `2.8.3+64` in `next-version.properties`,
  `AndroidManifest.xml`, and `ServerRuntime.VERSION`.
- Commit all changes before building; run
  `bash scripts/build-apk-nogradle.sh`; commit regenerated discovery assets.
- Verify `sha256sum -c SHA256SUMS`, `aapt2 dump badging`, DEX string checks for
  new labels, selftest, and prior-release integrity.
- Publish to a fresh `/sdcard/Download/Latchkey/releases/v2.8.3+64/`.

## Manual on-device checks

- Hidden off by default; dotfiles disappear; toggle hides/shows and persists.
- Copy a folder containing dotfiles while hidden is off — dotfiles still copy.
- All nine sort modes apply immediately, current mode checked, Cancel no-op;
  directories always first; works in List and Grid.
- Grid thumbnails appear for local images/videos/APKs; peers show generic icons.
- Rail taps always reset to each location's default path.
- LAN/BT peers remain at the bottom and still browse over loopback proxies.
- No page-level scrolling regression; narrow-screen tool row and rail stay usable.
- Theme/style changes still apply and do not break explorer colors.

## What is left to the builder

Implementation order, exact code shapes, and test regexes are the builder's call
within this design. Any discovery that requires changing `FileApi`, RPC, pairing,
storage roots, or adding AndroidX/native libraries stops the work and returns to
the user before proceeding.
