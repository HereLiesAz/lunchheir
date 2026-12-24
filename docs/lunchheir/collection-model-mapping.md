# SmartFolders to Lunch Heir collection-model mapping

Audit baseline: `HereLiesAz/SmartFolders` main at `9eecd25361b7c0384bef5092c3330797b9684a29`; Lunch Heir `16-dev` at `1fc5125a56449c050d8420e70e0fbeb7cf9bfea5`.

This is a source-level field and persistence map. It is not a claim of parity or a migration implementation.

## 1. Source model

SmartFolders stores its own layout as a versioned JSON snapshot (`LayoutBackup.VERSION = 2`) containing top-level `folders` and `areas`. `LayoutStore` persists that snapshot as `filesDir/smartfolders/layout.json`, writes atomically, retains timestamped backups, and falls back to a readable backup if the live file is corrupt.

| SmartFolders type / field | Meaning and persistence | Lunch Heir destination today | Gap / migration rule |
|---|---|---|---|
| `Folder.id` | UUID-like stable string | `FolderInfo.id` (SQLite `favorites._id`) | IDs are different domains. Preserve a source-ID → launcher-ID mapping; do not parse a SmartFolders ID as a DB row ID. |
| `Folder.name` | Display name | `ItemInfo.title` / Favorites `title` | Direct mapping, preserving empty vs null where possible. |
| `Folder.autoName` | Whether title may be inferred | No equivalent persisted flag identified in `FolderInfo` | Add an explicit persisted setting or retain source metadata; do not infer from title text. |
| `Folder.items` | Ordered heterogeneous list | Folder child rows where `container = FolderInfo.id`; rank is the child order | Preserve order using rank; current Folder supports `WorkspaceItemInfo`, `AppPairInfo`, and nested `FolderInfo` in its stored list. |
| `Folder.config.rows/columns` | 1..12 grid dimensions | No equivalent per-folder grid configuration identified | Must be added as collection presentation metadata; do not confuse with device workspace grid. |
| `Folder.config.mode` | PAGINATED or SCROLL | Launcher folder's existing open/close/paging behavior | Map only after checking native folder implementation and preference scope. |
| `Folder.config.style` | Background, label color, accent, radius, icon scale, labels | No complete per-folder style model identified | Persist separately; map each supported property explicitly and preserve unknown values for round-trip. |
| `Folder.updatedAt` | Last mutation time (epoch millis) | No collection modified timestamp identified | Add metadata if sort-by-recent is required; don't reuse DB row `modified` without confirming semantics. |
| `Folder.smart` | Optional category plus excluded package names | `FolderInfo.smartRule` JSON in Favorites `smart_rule` | Lunch Heir rule is richer (Play, Flowerpot, package-prefix, name matchers) but its exclusions are package-only, not profile-scoped. Convert category to `Matcher.Play`; preserve exclusions and unknown rule fields. |
| `Folder.launcherId` | Optional external identity such as `lawnchair:42` | No source-specific mapping field identified | Migration bookkeeping only; never treat as the authoritative launcher row ID. |
| `Folder.placement` | Container, screen, cellX/Y, spanX/Y | `ItemInfo.container/screenId/cellX/cellY/spanX/spanY` | Translate container semantics explicitly. SmartFolders' `-100/-101` match desktop/hotseat constants, but screen/cell mapping must be validated against the current grid. |
| `Area.id/name/items` | Stable ID, label, ordered items | No native Area model | `GroupInfo` is only the closest existing inline collection, not a complete Area. |
| `Area.config.rows/columns/scrollable/style` | Inline grid, optional scrolling, styling | `GroupInfo.spanX/spanY` describes workspace footprint only | Span is not the same as item grid configuration. Area config needs independent persisted fields. |
| `Area.updatedAt/placement` | Last change and workspace widget placement | Group workspace placement is stored in ItemInfo fields | Area has no native equivalent or widget placement semantics yet. |

## 2. Item mapping

SmartFolders' `FolderItem.id` values are derived identifiers, not globally stable database IDs. Its variants are:

| SmartFolders item | Stored fields | Lunch Heir candidate | Current limitation / required handling |
|---|---|---|---|
| `App` | packageName | `WorkspaceItemInfo` application row | Match by package **and Android user/profile**. SmartFolders' key is package-only; Lunch Heir's app identity must include `UserHandle` / Favorites `profileId`. |
| `Shortcut` | packageName, shortcutId, label, optional intentUri | `WorkspaceItemInfo` deep/legacy shortcut | Preserve shortcut ID, intent URI, label, and profile. Verify legacy shortcut restoration rather than silently converting to an app launch intent. |
| `Sub` | Nested complete `Folder` | `FolderInfo` child row in another Folder | Lunch Heir currently documents one nested level; SmartFolders enforces depth 4. Cycles and effective depth must be checked before import. Group cannot contain nested collections. |
| `Widget` | appWidgetId, spanRows, spanCols | `LauncherAppWidgetInfo` only as a workspace widget | Launcher widgets are not currently legal FolderInfo/GroupInfo children. Widget IDs are host-owned and cannot be copied across app installs; migration must rebind/reallocate or retain as unsupported recoverable data. |
| `Web` | widgetId, URL, title, selectors, spans | No native Folder/Group item type | Requires the final hosted-widget/web phase. Validate URL and selectors; preserve original export data until native support exists. |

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
- `title` and `options` are written by `FolderInfo.onAddToDatabase`.
- `smart_rule` stores Lunch Heir's JSON `SmartRule`.
- Children refer to the parent with `container = folder.id`.
- `FolderInfo.contents` is an in-memory ordered list. It may contain workspace items, app pairs, and nested FolderInfo, despite ordinary drag acceptance being more restrictive.

### Group parent row (Area-like only)

- `itemType = ITEM_TYPE_GROUP` (Lunch Heir value 100).
- `title` and `smart_rule` are written by `GroupInfo.onAddToDatabase`.
- `spanX/spanY` define the inline workspace rectangle.
- Children refer to the Group with `container = group.id`; GroupPromotion stores child `screen = 0`, local `cellX/cellY`, and sequential `rank`.
- `GroupInfo.contents` accepts **WorkspaceItemInfo only**. It does not currently represent nested FolderInfo, AppPairInfo, hosted widgets, or web items.

The Group is therefore a useful rendering/persistence primitive for an Area prototype, but is not a drop-in implementation of SmartFolders Area. In particular, SmartFolders Area's rows/columns/style/scrollability are not represented by Group span alone.

## 4. Smart population mapping

SmartFolders `SmartRule` currently stores one `AppCategory` and a set of excluded package names. `SmartSync.apply` recursively tops up folders from installed apps, is additive/idempotent, and `removeItem` records an exclusion. Its current source implementation syncs folders; Areas do not have a smart-rule field.

Lunch Heir `SmartRule` supports an optional Play category, Flowerpot category, package-prefix and name matchers, plus exclusions. `SmartFolderFiller` matches by `AppIdentity(packageName, UserHandle)` and can add to FolderInfo and GroupInfo on install. The category/rule UI is currently Folder-oriented. The install-time path is not proof of open-time or six-hour refresh parity.

Migration rules:
- Translate SmartFolders category to a Play-category matcher.
- Carry exclusions forward; extend them to profile-aware identities before treating same-package apps in different Android users as interchangeable.
- Preserve manually-added items and order; smart population must remain additive.
- Do not claim Area smart-fill until Area can persist and evaluate the same rule model.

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

1. No unified collection entity/presentation mode exists. FolderInfo and GroupInfo are separate ItemInfo types with different child acceptance.
2. GroupInfo only stores WorkspaceItemInfo; current promotion refuses unsupported children and cannot losslessly convert every Folder.
3. FolderInfo supports nested FolderInfo in its in-memory contents but existing nesting UI/behavior is one level; SmartFolders supports depth four.
4. Group span is workspace footprint, not Area's rows/columns. Area scrolling/style/overflow configuration has no native persistence.
5. SmartFolders Shortcut, Widget, Web, and Sub items do not all map to currently legal Group children. Widget IDs cannot be migrated as ordinary persistent identifiers.
6. SmartFolders app matching is package-only; Android profile identity must be made explicit in migration and exclusions.
7. Lunch Heir SmartRule is richer than SmartFolders' category-only rule, but lifecycle parity (open, after launch, six-hour periodic refresh) and Area support are not established.
8. Folder per-item styling, autoName, updatedAt, and source launcherId have no complete direct mapping.
9. Native backup captures launcher DB and preferences, so schema additions must be included in backup/restore and database migration tests.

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

The concrete schema and conversion design remains a Phase 0 architecture decision, not an implementation decision made by this mapping alone.
