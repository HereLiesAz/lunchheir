# SmartFolders to Lunch Heir collection-model mapping

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. The Lunch Heir columns below have been brought up to date; the SmartFolders side is still the audit of `9eecd253` and was not re-checked. No SmartFolders importer exists yet. For current Area behavior see [groups.md](groups.md).

Audit baseline: `HereLiesAz/SmartFolders` main at `9eecd25361b7c0384bef5092c3330797b9684a29`; Lunch Heir `16-dev` at `1fc5125a56449c050d8420e70e0fbeb7cf9bfea5`.

This is a source-level field and persistence map. It is not a claim of parity or a migration implementation.

## 1. Source model

SmartFolders stores its own layout as a versioned JSON snapshot (`LayoutBackup.VERSION = 2`) containing top-level `folders` and `areas`. `LayoutStore` persists that snapshot as `filesDir/smartfolders/layout.json`, writes atomically, retains timestamped backups, and falls back to a readable backup if the live file is corrupt.

| SmartFolders type / field | Meaning and persistence | Lunch Heir destination today | Gap / migration rule |
|---|---|---|---|
| `Folder.id` | UUID-like stable string | `FolderInfo.id` (SQLite `favorites._id`) | IDs are different domains. Preserve a source-ID → launcher-ID mapping; do not parse a SmartFolders ID as a DB row ID. |
| `Folder.name` | Display name | `ItemInfo.title` / Favorites `title` | Direct mapping, preserving empty vs null where possible. |
| `Folder.autoName` | Whether title may be inferred | No equivalent persisted flag identified in `FolderInfo` | Add an explicit persisted setting or retain source metadata; do not infer from title text. |
| `Folder.items` | Ordered heterogeneous list | Folder child rows where `container = FolderInfo.id`; rank is the child order | Preserve order using rank; a Folder holds `WorkspaceItemInfo`, `AppPairInfo`, nested `FolderInfo` and `LauncherAppWidgetInfo`. |
| `Folder.config.rows/columns` | 1..12 grid dimensions | No equivalent per-folder grid configuration identified | Must be added as collection presentation metadata; do not confuse with device workspace grid. |
| `Folder.config.mode` | PAGINATED or SCROLL | Launcher folder's existing open/close/paging behavior | Map only after checking native folder implementation and preference scope. |
| `Folder.config.style` | Background, label color, accent, radius, icon scale, labels | No complete per-folder style model identified | Persist separately; map each supported property explicitly and preserve unknown values for round-trip. |
| `Folder.updatedAt` | Last mutation time (epoch millis) | No collection modified timestamp identified | Add metadata if sort-by-recent is required; don't reuse DB row `modified` without confirming semantics. |
| `Folder.smart` | Optional category plus excluded package names | `FolderInfo.smartRule` JSON in Favorites `smart_rule` | Lunch Heir rule is richer (Play, Flowerpot, package-prefix, name matchers) but its exclusions are scoped to package plus profile serial (older package-only ones still apply to every profile). Convert category to `Matcher.Play`; preserve exclusions and unknown rule fields. |
| `Folder.launcherId` | Optional external identity such as `lawnchair:42` | No source-specific mapping field identified | Migration bookkeeping only; never treat as the authoritative launcher row ID. |
| `Folder.placement` | Container, screen, cellX/Y, spanX/Y | `ItemInfo.container/screenId/cellX/cellY/spanX/spanY` | Translate container semantics explicitly. SmartFolders' `-100/-101` match desktop/hotseat constants, but screen/cell mapping must be validated against the current grid. |
| `Area.id/name/items` | Stable ID, label, ordered items | `GroupInfo` (`ITEM_TYPE_GROUP`) is the native Area | Source IDs still need a source-ID → launcher-ID mapping. |
| `Area.config.rows/columns/scrollable/style` | Inline grid, optional scrolling, styling | `GroupInfo.spanX/spanY` describes workspace footprint only | Span is not the same as item grid configuration. No independent Area rows/columns/scrollable/style fields exist yet; the grid follows the Folder settings. |
| `Area.updatedAt/placement` | Last change and workspace widget placement | Group workspace placement is stored in ItemInfo fields | Placement maps to the Area row; `updatedAt` has no equivalent. |

## 2. Item mapping

SmartFolders' `FolderItem.id` values are derived identifiers, not globally stable database IDs. Its variants are:

| SmartFolders item | Stored fields | Lunch Heir candidate | Current limitation / required handling |
|---|---|---|---|
| `App` | packageName | `WorkspaceItemInfo` application row | Match by package **and Android user/profile**. SmartFolders' key is package-only; Lunch Heir's app identity must include `UserHandle` / Favorites `profileId`. |
| `Shortcut` | packageName, shortcutId, label, optional intentUri | `WorkspaceItemInfo` deep/legacy shortcut | Preserve shortcut ID, intent URI, label, and profile. Verify legacy shortcut restoration rather than silently converting to an app launch intent. |
| `Sub` | Nested complete `Folder` | `FolderInfo` child row in another Folder | Lunch Heir also enforces depth 4 (`FolderNestingRules.MAX_DEPTH`), and Areas can contain Folders. Cycles and effective depth must still be checked on import. |
| `Widget` | appWidgetId, spanRows, spanCols | `LauncherAppWidgetInfo` only as a workspace widget | Hosted widgets are legal Folder and Area children. Widget IDs are host-owned and cannot be copied across app installs; migration must rebind/reallocate or retain as unsupported recoverable data. |
| `Web` | widgetId, URL, title, selectors, spans | A website/PWA widget (`app.lawnchair.web.WebWidgetProvider`), hosted like any widget | No mapping from the source payload exists yet. Validate URL and selectors; preserve original export data until native support exists. |

Item identity must not be reduced to package name: the target can have multiple profiles for one package, and shortcut IDs / widget host IDs have different lifecycle rules.

## 3. Lunch Heir persistence model

### Shared item columns

Launcher items are persisted in the Favorites table. The relevant common fields are:

- `_id`: launcher-assigned row identity.
- `itemType`: distinguishes app, shortcut, folder, app pair, Group, widget, etc.
- `container`: desktop/hotseat or parent collection row ID.
- `screen`: workspace page (or collection-local screen convention).
- `cellX/cellY`: item cell within its parent.
- `spanX/spanY`: workspace footprint or supported item span.
- `rank`: ordering for items inside a folder.
- `profileId`: Android user/profile identity.
- `title`, `intent`, shortcut/widget-specific columns and icon metadata as applicable.

`ModelWriter` writes/moves item container, screen, cell, rank and span values. Folder children are ordered by rank; workspace screen is not a substitute for folder order.

### Folder parent row

- `itemType = ITEM_TYPE_FOLDER`.
- `title`, `smartRule` and `collectionConfig` are written by `CollectionInfo.onAddToDatabase`, and `options` by `FolderInfo`.
- `smartRule` stores Lunch Heir's JSON `SmartRule`.
- Children refer to the parent with `container = folder.id`.
- `FolderInfo.contents` is an in-memory ordered list. It may contain workspace items, app pairs, and nested FolderInfo, despite ordinary drag acceptance being more restrictive.

### Group parent row (Area-like only)

- `itemType = ITEM_TYPE_GROUP` (Lunch Heir value 100).
- `title`, `smartRule` and `collectionConfig` are written by `CollectionInfo.onAddToDatabase`.
- `spanX/spanY` define the inline workspace rectangle.
- Children refer to the Group with `container = group.id`, with `screen = 0`, local `cellX/cellY`, and sequential `rank`.
- `GroupInfo` accepts `WorkspaceItemInfo`, `FolderInfo` and `LauncherAppWidgetInfo` (which covers website/PWA widgets). It does not accept `AppPairInfo`.

At the audit the Group was only a prototype for an Area. It is now the native Area, but SmartFolders Area's own rows/columns/style/scrollability still have no persisted equivalent.

## 4. Smart population mapping

SmartFolders `SmartRule` currently stores one `AppCategory` and a set of excluded package names. `SmartSync.apply` recursively tops up folders from installed apps, is additive/idempotent, and `removeItem` records an exclusion. Its current source implementation syncs folders; Areas do not have a smart-rule field.

Lunch Heir `SmartRule` supports an optional Play category, Flowerpot category, package-prefix and name matchers, plus exclusions. `SmartFolderFiller` matches by `AppIdentity(packageName, UserHandle)` and adds to FolderInfo and GroupInfo on install. The rule menu (`SmartRuleDialog`) serves both. Refresh also runs on Folder open, after an app launch, and every six hours. There is also an install-date matcher.

Migration rules:
- Translate SmartFolders category to a Play-category matcher.
- Carry exclusions forward; native exclusions are profile-aware, so resolve each one to a profile.
- Preserve manually-added items and order; smart population must remain additive.
- Areas persist and evaluate the same rule model; fill stops at `spanX × spanY` items in an Area.

## 5. Backup and restore mapping

SmartFolders backup is its own versioned JSON layout snapshot and timestamped file backups. It contains all Folder/Area model fields and item variants described above.

Lunch Heir's `LawnchairBackup.create` writes a ZIP containing:
- `info.pb` with backup version, content flags, grid state and preview metadata;
- the launcher database (`launcher.db` or current grid DB name), which contains Favorites collection rows and child relationships;
- shared preferences XML;
- the preferences database and DataStore file;
- screenshot preview when layout/settings are included;
- wallpaper only when the wallpaper content flag is selected.

Therefore existing Folder/Group rows and their supported metadata are carried by the database backup, not by a separate collection JSON file. Any new Area presentation/configuration fields must be included in the launcher DB or an explicitly versioned backup entry and must survive restore/grid migration. External SmartFolders JSON import is a separate migration input and must not be confused with the native Lunch Heir backup format.

## 6. Confirmed gaps and implementation constraints

The audit's nine gaps, with their state now:

1. ~~No unified collection entity.~~ **Closed:** `CollectionInfo` is shared and `presentationMode` gives FOLDER or AREA.
2. ~~GroupInfo only stores WorkspaceItemInfo.~~ **Mostly closed:** it also holds Folders and widgets. **Open:** conversion refuses `AppPairInfo`.
3. ~~Nesting is one level.~~ **Closed:** depth four with cycle checks (`FolderNestingRules`).
4. **Open:** Area rows/columns/style/scrolling have no persisted configuration. Overflow is handled by paging.
5. **Partly open:** Shortcut, Widget and Sub have native child types; importing them (and Web) is not implemented.
6. **Open for migration:** SmartFolders app matching is package-only. Native exclusions are profile-aware.
7. ~~Refresh parity and Area rule support not established.~~ **Closed** for Folder open, app launch, six-hour and install triggers; there is no startup reconciliation beyond a deferred six-hour run.
8. **Open:** per-item styling, autoName, updatedAt, and source launcherId have no direct mapping.
9. **Partly closed:** backup tests exist (`LawnchairBackupTest`, `DatabaseHelperTest`). **Open:** grid migration does not handle Area rows (see the status note in the [ADR](adr-native-collection-representation.md)).

## 7. Safe architecture direction

Do not replace FolderInfo or GroupInfo wholesale. Introduce a launcher-owned collection metadata/model layer that:
- owns a stable collection identity and presentation mode (FOLDER or AREA);
- references existing Favorites parent rows where they are suitable;
- stores presentation config and migration metadata separately from workspace footprint;
- uses profile-aware item identity and explicit ordered child records;
- supports shared smart-rule semantics and exclusions for both presentations;
- validates supported item types before conversion and keeps unsupported payloads recoverable;
- is committed transactionally with launcher parent/child rows;
- is versioned and covered by backup/restore and database migration tests.

The schema and conversion design were settled in the [ADR](adr-native-collection-representation.md) and implemented in part; see the status notes there.
