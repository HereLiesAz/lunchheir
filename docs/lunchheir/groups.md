# Groups (Areas)

A **Group** is a non-collapsing collection rendered inline on a workspace page. Its parent Favorites row occupies a persisted multi-cell rectangle; its children remain normal Favorites rows whose `container` is the Group parent ID. The Group moves as one workspace item.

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

- A Folder inside a Folder or an Area that drops to one item is replaced there by that item, at the same rank; an empty one is removed. Nothing is moved to the Workspace.

## Loading and order

- The loader reads rows by `rank` (`CollectionInfo.LOAD_ORDER`): adding a child ranks it by arrival, so reading in any other order overwrites the saved order.

Area icons load at full resolution with the workspace. A rearranged Folder saves every child's rank.

## Grid limits

The Folder column and row sliders in Folders & Groups, which Areas share, go one past the home screen's: 11, or 21 with the larger home screen grid turned on.

## Hosted widgets in native Folders

Native floating Folders can contain configured hosted widgets alongside shortcuts and nested native Folders. Widget-picker drops must land in an open Folder so the normal bind/configuration flow can complete before a `LauncherAppWidgetInfo` child is persisted; deferred `PendingAddWidgetInfo` request objects are never stored as Folder children.

Folder pages use a span-aware first-fit packer. Widgets occupy their persisted spans, page overflow is calculated from occupied rectangles rather than child count, and widget views are inflated through `ItemInflater` and `LauncherWidgetHolder` so pending-provider and restore states retain Lawnchair's host lifecycle. The native `AppWidgetResizeFrame` has a Folder-specific resize path that repacks children and persists the widget's spans and local origin without treating the Folder page as a Workspace screen. Widgets are omitted from the closed Folder icon preview, and a Folder remains a Folder when its only child is a hosted widget.

The model and persistence contract is described in [the native collection ADR](adr-native-collection-representation.md), [the unified collection model](unified-collection-model-spec.md), and [the schema/test matrix](phase0-architecture-test-matrix.md).

## Creating a Group

Long-pressing an open Folder's label invokes `GroupPromotion`.

Folder → Area conversion:
1. Requires the source Folder to be on the desktop.
2. Validates that every child is a `WorkspaceItemInfo`, IDs are unique, ranks are unambiguous, and profile identities still match the database.
3. Finds the smallest free workspace rectangle that can hold every child, including non-factor item counts.
4. Updates the existing Favorites parent row in place. The parent ID, title, smart rule, Folder options, and workspace position are preserved.
5. Keeps every child row ID and its existing parent container; only canonical rank and Area-local coordinates change.
6. Revalidates the source rows and checks every affected-row count inside one SQLite transaction.
7. Reloads the model only after commit.

Area → Folder conversion is available from the Group's native long-press menu. It updates the same parent row to `ITEM_TYPE_FOLDER` with a 1×1 workspace span, preserves the Area span/config in versioned conversion metadata, and recomputes Folder-local coordinates without replacing child rows.

Both directions refuse unsupported children, invalid placement, stale source data, insufficient capacity, or unknown config versions without mutating the source. The transaction has rollback tests for parent/child write failures, post-write invariant failure, and commit failure.

See `lawnchair/src/app/lawnchair/folder/CollectionConversion.kt`, `CollectionConfigEnvelope.kt`, `GroupLongPress.kt`, and `GroupPlacement.kt`.

## Rendering and interaction

`GroupView` hosts the same `FolderPagedView` an open Folder uses (`FolderPagedView.Host`), so an Area has nothing of its own for layout or dragging:

- **Grid and pages** — `CellLayout` pages with page dots. The grid is the Folder settings grid, reshaped to what the span fits. An Area holding widgets uses its covered workspace cells.
- **Reordering** — holding elsewhere than over an icon's middle moves the others aside; holding at a side turns the page.
- **Folder creation** — holding over an icon's middle draws the Workspace's ring (`CollectionMerge.Hover`, shared with Folder). Lingering there makes the icon step aside, as a folder does on the Workspace. Dropping on the ring plays `FolderIcon.performCreateAnimation`.
- **Resizing** — the widget's `AppWidgetResizeFrame`, shown after a long press or a move. An Area can't shrink below its largest widget.
- **Hosted widgets** — resized with the Folder page resize path.
- **One cell** — an Area resized (or saved) at 1x1 becomes a Folder.
- **Converting to a Folder** — from the Area's long-press menu, or an icon's inside it (a full Area has no empty space).

A multi-page Area takes sideways swipes ahead of the Workspace, from just beside it too (`GroupPageSwipeController`). A single-page Area leaves swipes to the Workspace. The Group moves as one workspace item; tapping a child launches it.

See `lawnchair/src/app/lawnchair/folder/GroupView.kt`.

## Smart population

`SmartFolderFiller` evaluates installed app facts against each Folder or Group's persisted `SmartRule`. Matching apps are added once per package/profile identity. Group additions respect the current `spanX × spanY` capacity.

Smart rules are shared by Folders and Groups and are parsed by `SmartRule`. Their matchers include Play category, Flowerpot category, package prefix, and app-name text. New user-removal exclusions are scoped to package plus stable Android profile serial. Older package-name-only exclusions remain global when read, preserving existing rule behavior.

Opening a smart Folder queues an additive refresh on MODEL_EXECUTOR. Returning to Lunch Heir after a successful app launch queues a refresh across all smart Folders and Areas using one installed-app inventory snapshot. A six-hour WorkManager refresh is also scheduled; Android may defer its execution for battery and background-work restrictions. If the launcher model is not loaded when the worker runs, it records a pending refresh and the next successful model bind performs it. Package and Flowerpot inventory queries do not run on the UI thread, existing children are never removed, and new items are rebound into the open Folder. Install-time filing and manual population remain separate triggers.

See `lawnchair/src/app/lawnchair/folder/SmartFolderFiller.kt` and `SmartRule.kt`.

## Current limitations

- Folder ↔ Area conversion is implemented in place; the same Favorites parent ID and child IDs survive both directions.
- Promotion refuses AppPairInfo and other unsupported children; native nested Folders and hosted widgets are supported.
- Groups currently have no child-level editor or overflow UI.
- The workspace span determines the Area viewport and smart-fill capacity. Additional persisted content remains accessible through vertical scrolling.
- Profile-aware exclusions are implemented for the existing Folder drag-out surface. Open, post-launch, and six-hour periodic refresh triggers are implemented for both Folder and Area collections. Area child-level removal/editing is not yet available, so users cannot currently create an Area-specific exclusion through the UI.

The transactional conversion contract and refusal matrix are in [transactional-collection-conversion.md](transactional-collection-conversion.md).
