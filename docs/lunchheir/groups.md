# Areas (groups)

An **Area** (`GroupInfo` in code) is a non-collapsing collection rendered inline on a workspace page. Its parent Favorites row occupies a persisted multi-cell rectangle; its children remain normal Favorites rows whose `container` is the Area's ID. The Area moves as one workspace item. Its footer shows the title, which is also kept for conversion back to a Folder.

## Data model and persistence

- `GroupInfo` extends `CollectionInfo`, as does `FolderInfo`. Shared child ordering and smart-rule state belong to `CollectionInfo`; presentation-specific child validation remains in the concrete type.
- `ITEM_TYPE_GROUP` identifies the parent row. The parent is placed on the desktop and stores its workspace footprint in `spanX` / `spanY`.
- Each child row uses the parent ID as `container`; `rank` is the canonical order and `cellX` / `cellY` are local coordinates within the Group.
- `smartRule` is persisted in the Favorites row, not in a SharedPreferences registry.
- `collectionConfig` stores nullable, versioned presentation-specific JSON. It is copied with the Favorites table and included in the launcher database backup.
- Group children support `WorkspaceItemInfo`, native `FolderInfo`, and `LauncherAppWidgetInfo`. Native Folder children retain their Folder identity and contents; widgets retain their provider identity and local spans. App pairs and unsupported collection types are rejected rather than flattened.

## Folder nesting safety

- Folder → Folder nesting supports a maximum depth of four, counting the desktop/hotseat root Folder as level one.
- Parent selection validates the complete current Folder graph. Self-nesting, moving an ancestor into its descendant, existing cycles, duplicate child IDs, missing parent chains, and depth overflow are refused.
- The move is revalidated on MODEL_EXECUTOR immediately before persistence; the dialog's captured Folder objects are never trusted as current state.
- FolderInfo, GroupInfo, and AppPairInfo child insertion is idempotent by persisted child ID. Multiple not-yet-persisted items are not collapsed merely because their IDs are still NO_ID.
- Taking a nested Folder out places it on the first page in the persisted Workspace screen order, not the page whose screen ID happens to be zero. When that page is the loader's Smartspace-reserved first screen, the configured search-container columns are excluded from placement whenever Smartspace is enabled and widget overlap is disabled.
- During workspace load, malformed nested rows are checked against the Favorites parent graph. Missing parents, unsupported parent/child combinations, cycles, and depth-five Folder roots are moved to a free desktop rectangle in one SQLite transaction. Their own child rows and IDs remain intact, and remaining parent ranks are compacted in that transaction.
- If no safe desktop rectangle exists, the row is left untouched and the failure is logged. If a repaired row could not be materialized during the current load, a follow-up model load is queued.
- Areas render nested native Folders as `FolderIcon` children, preserving their identity and contents. Folder → Area conversion and direct child moves retain those Folder rows.

- Inside an open Folder or an Area, dropping an app on an app makes a new Folder, and dropping on a Folder adds to it. In a Folder this needs at least two other items left and room under the depth limit; an Area holding widgets offers no merge.
- A Folder inside a Folder or an Area that drops to one item is replaced there by that item, at the same rank; an empty one is removed. Nothing is moved to the Workspace.

## Grid changes

Changing the home grid, or restoring onto a different one, turns Areas into folders holding the same
items. Grid migration has no notion of an Area.

Restoring a backup onto the same grid keeps Areas. A backup's grid record counts dock slots
(columns x rows x pages), so restore takes dock columns from the backed-up settings.

## Loading and order

- The loader reads rows by `rank` (`CollectionInfo.LOAD_ORDER`): adding a child ranks it by arrival, so reading in any other order overwrites the saved order.

Area icons load at full resolution with the workspace. A rearranged Folder saves every child's rank.

## Grid limits

The Folder column and row sliders in Folders & Groups, which Areas share, go one past the home screen's: 11, or 21 with the larger home screen grid turned on.

## Hosted widgets in native Folders

Native floating Folders can contain configured hosted widgets alongside shortcuts and nested native Folders. Widget-picker drops must land in an open Folder so the normal bind/configuration flow can complete before a `LauncherAppWidgetInfo` child is persisted; deferred `PendingAddWidgetInfo` request objects are never stored as Folder children.

Folder pages use a span-aware first-fit packer. Widgets occupy their persisted spans, page overflow is calculated from occupied rectangles rather than child count, and widget views are inflated through `ItemInflater` and `LauncherWidgetHolder` so pending-provider and restore states retain Lawnchair's host lifecycle. The native `AppWidgetResizeFrame` has a Folder-specific resize path that repacks children and persists the widget's spans and local origin without treating the Folder page as a Workspace screen. Widgets are omitted from the closed Folder icon preview, and a Folder remains a Folder when its only child is a hosted widget.

The model and persistence contract is described in [the native collection ADR](adr-native-collection-representation.md), [the unified collection model](unified-collection-model-spec.md), and [the schema/test matrix](phase0-architecture-test-matrix.md).

## Converting both ways

Folder → Area is **Make this a group** in the Folder's long-press menu or Auto Add Apps popup. It:

1. Requires the Folder to be on the desktop (not the hotseat or nested).
2. Accepts apps/shortcuts, Folders and widgets; refuses app pairs and other types.
3. Reuses the span saved by an earlier conversion if it is still free. Otherwise it picks a free rectangle around the Folder's cell, preferring one that holds everything, then the Folder's own shape; the Area pages whatever doesn't fit. It needs at least two cells, and enough for the largest widget. At a Glance cells are avoided.
4. Updates the parent row in place, keeping ID, title, smart rule and Folder options. Child rows keep their IDs; only rank and local cell change.
5. Revalidates the source rows and checks every affected-row count inside one SQLite transaction, then reloads the model.

Area → Folder is **Convert to folder**. It makes the same row a 1×1 Folder at the Area's top-left cell, remembers the Area span, and recomputes child positions.

A conversion that is refused (unsupported child, no room, stale data, unknown config version) changes nothing. The transaction has rollback tests.

See `lawnchair/src/app/lawnchair/folder/CollectionConversion.kt`, `CollectionConfigEnvelope.kt`, `GroupLongPress.kt`, and `GroupPlacement.kt`.

## Rendering and interaction

`GroupView` hosts the same `FolderPagedView` an open Folder uses (`FolderPagedView.Host`), so an Area has no layout or drag code of its own for its pages:

- **Footer** — page dots bottom left, the name bottom right. Tapping the name opens the long-press menu, which includes Rename; a blank name reads "Group".
- **Grid and pages** — `CellLayout` pages with page dots. The grid is the Folder settings grid, reshaped to what the span fits. An Area holding widgets uses its covered workspace cells.
- **Reordering** — holding elsewhere than over an icon's middle moves the others aside; holding at a side turns the page.
- **Folder creation** — holding over an icon's middle draws the Workspace's ring (`CollectionMerge.Hover`, shared with Folder). Lingering there makes the icon step aside. Dropping on the ring plays `FolderIcon.performCreateAnimation`.
- **Dragging in and out** — apps, shortcuts, Folders and widgets can be dropped in, and dragged out with Lawnchair's native drag.
- **Resizing** — the widget's `AppWidgetResizeFrame`, shown after a long press or a move. An Area can't shrink below its largest widget.
- **Hosted widgets** — resized with the Folder page resize path.
- **One cell** — an Area resized (or saved) at 1×1 becomes a Folder.

A multi-page Area takes sideways swipes ahead of the Workspace, from just beside it too (`GroupPageSwipeController`). A single-page Area leaves swipes to the Workspace.

See `lawnchair/src/app/lawnchair/folder/GroupView.kt`.

## Smart population

Areas and Folders share rules and triggers; see [smart-fill.md](smart-fill.md). Rules and Add apps… stop filling an Area at `spanX × spanY` items, even though the Area can page. Drag-in has no such limit.

Dragging an app out of an Area or Folder that has a rule excludes it for that profile.

## Current limitations

- Areas have no Customize entry.
- App pairs and other unsupported types can't go in an Area.
- Open: apps and folders disappearing has been reported; the cause is unknown (see `tasks/todo.md`).

The transactional conversion contract and refusal matrix are in [transactional-collection-conversion.md](transactional-collection-conversion.md).
