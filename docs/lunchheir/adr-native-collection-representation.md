# ADR: Native Folder and Area representation

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. The decision below is kept as written; this is how the code compares.
>
> - **Done:** `CollectionInfo` owns the child list, `smartRule`, `collectionConfigJson` and rank normalization; `FolderInfo` and `GroupInfo` are the presentation types. Folder ↔ Area conversion updates the parent row in place (`CollectionConversion`). The `collectionConfig` column exists (schema 34).
> - **Differs:** `collectionConfig` holds only the conversion envelope (`CollectionConfigEnvelope`: retained config strings and the Area span). There is no per-collection rows, columns, scrollable or style setting; Areas use the Folder grid settings. Saved Area child cells are still counted in `spanX` columns. Overflow pages with `FolderPagedView` rather than scrolling or showing a count. Areas also hold nested Folders and hosted widgets.
> - **Not met:** invariant 8 for grid migration. From reading `GridSizeMigrationDBController.DbReader`, `ITEM_TYPE_GROUP` falls into the "Invalid item type" branch and the row is removed. Not reproduced.
> - For current behavior see [groups.md](groups.md).

**Status:** Accepted as the Phase 0 design direction; implementation and schema changes are separate backlog items.

## Context

SmartFolders has two presentations of one logical collection: Folder is openable and paginated/scrollable; Area is always visible inline on the workspace, has no pagination, and may scroll.

Lunch Heir currently has two launcher row types:
- FolderInfo (ITEM_TYPE_FOLDER): FolderIcon + FolderPagedView; child rows use the parent ID as container and rank as canonical ordering.
- GroupInfo (ITEM_TYPE_GROUP = 100): GroupView inline workspace surface; parent spanX/spanY define the workspace rectangle; it currently accepts WorkspaceItemInfo children only.

Both extend CollectionInfo, but maintain separate child lists and duplicated smart-rule persistence. Group span is not an Area's internal rows/columns. FolderInfo has existing options and paginated behavior. A second collection database or SmartFolders runtime dependency is not acceptable.

## Decision

### 1. Keep the existing Favorites parent row and ID; make CollectionInfo the shared model owner

Use one logical collection model, implemented by strengthening the existing CollectionInfo base rather than adding a parallel app database or retaining SmartFolders' separate data store.

- CollectionInfo becomes the shared owner of stable launcher ID, ordered child list, smart rule, presentation metadata, and common add/remove/reorder invariants.
- FolderInfo and GroupInfo remain compatibility/runtime presentation adapters for existing launcher binding code. They must not each own divergent copies of collection state.
- Presentation is explicit: FOLDER or AREA. Existing Favorites itemType values remain the compatibility discriminator for current database loading and view inflation (ITEM_TYPE_FOLDER and ITEM_TYPE_GROUP).
- Keep the same parent _id during Folder ↔ Area conversion. Keep child row IDs, profile IDs, and container = parent.id unchanged. Changing presentation must not rebuild children or create a new identity.
- Keep smartRule in the shared collection model. Rules and profile-aware exclusions must behave identically for both presentations.

This is a shared logical model with two launcher view adapters, not two independent collection systems.

### 2. Store collection presentation configuration on the Favorites parent row

Add a nullable TEXT column such as collectionConfig to Favorites. Store a versioned JSON value containing only collection-internal presentation settings:

- schema/config version;
- Folder: rows, columns, paging mode, style, auto-name state;
- Area: rows, columns, scrollable flag, style, overflow presentation;
- optional source migration metadata required for rollback.

Do not store workspace position in this JSON. Workspace position already belongs to ItemInfo's container, screen, cellX/cellY and spanX/spanY fields.

Why a Favorites column rather than a new standalone metadata table:
- Favorites.addTableToDb and Favorites.getColumns define the complete row schema.
- LauncherDbUtils.copyTable copies using Favorites.getColumns; the new field will therefore travel through grid database copies/migrations automatically.
- LawnchairBackup already backs up the launcher DB as a whole, so config is included in native backup/restore.
- A separate table would require every grid copy, restore, cleanup, and orphan-recovery path to be extended and tested.

Required schema work when implementation begins:
- Increment DatabaseHelper.SCHEMA_VERSION from 33 to 34.
- Add the column to Favorites.getColumnsToTypes and new-table creation.
- Add the version-33 → 34 migration using the existing addTextColumn pattern.
- Update res/raw/downgrade_schema.json to version 34 and add downgrade_to_33 that removes only the new config column while preserving every current column, especially smartRule.
- Test fresh DB creation, 33→34 upgrade, 34→33 downgrade, grid copy, backup/restore, and interrupted migration.
- Unknown config versions must be retained as opaque data or cause a safe conversion refusal; never silently reset user configuration.

### 3. Keep workspace footprint separate from the Area's internal grid

For an Area:
- Parent row spanX/spanY is strictly the workspace footprint in device-grid cells.
- Area config columns/rows is strictly the internal content grid.
- These are independent dimensions. A Group spanning 2×2 workspace cells may display six internal columns by scaling child icons; six internal columns must not require six workspace columns.
- Area's workspace parent remains one draggable workspace item. Moving it moves the whole Area.
- Only desktop workspace placements are valid for an Area. A Folder currently in the hotseat or nested inside another Folder cannot be silently converted in place. Conversion UX must request a valid desktop placement or refuse with a clear explanation and preserve the source Folder.

For a Folder:
- Parent workspace footprint remains 1×1 (or existing Folder launcher semantics).
- Folder rows/columns/paging/style live in collectionConfig, not in the device workspace grid.
- Existing FolderGridOrganizer remains responsible for mapping ordered child ranks to Folder page/cell coordinates.

### 4. Canonical child order and coordinates

Use the child row's rank as the canonical ordered-list index for both presentations.

- On every add, move, reorder, and delete, assign contiguous ranks 0..n-1 and persist them transactionally.
- Child container is the stable parent Favorites ID.
- Child screen is 0 for collection-local children.
- For Folder, derive child cellX/cellY from rank through FolderGridOrganizer; rank remains authoritative.
- For Area, derive child cellX = rank % columns and cellY = rank / columns. These are Area-local grid coordinates, not workspace coordinates.
- For a scrollable Area, cellY may exceed configured visible rows. The parent workspace span remains fixed; the Area's internal child container scrolls.
- For a non-scrollable Area, preserve every child row and rank. Render the configured visible capacity and expose an explicit overflow count/action for the hidden remainder. Never delete, reparent, or silently discard overflow items.
- Nested collection children retain their own parent IDs and recursive content. Enforce a maximum depth of four and cycle detection in the shared model.

The current GroupView uses parent spanX as child columns. That coupling must be removed when the Area config is introduced.

### 5. Conversion semantics

Conversions must update the existing parent row and child positions in one SQLite transaction.

Folder → Area:
1. Validate supported child types and nesting depth.
2. Choose/validate a desktop placement and a valid workspace footprint.
3. Preserve parent _id, title, smart rule, child IDs, child profiles, and child order.
4. Change presentation/itemType to Group/Area, store Area config, set parent spanX/spanY, and derive Area-local child coordinates.
5. Commit once; reload only after commit.

Area → Folder:
1. Validate all child types are representable by FolderInfo and the selected Folder config.
2. Preserve parent _id, title, smart rule, child IDs, profiles, and order.
3. Change presentation/itemType to Folder, set normal Folder workspace footprint, store Folder config, and derive Folder child positions from rank.
4. Commit once; reload only after commit.

Any unsupported item must cause a refusal before mutation, with the original collection left intact and a recoverable explanation/export path. No flattening, silent skipping, or deletion of unsupported nested content.

## Rejected alternatives

### Use GroupInfo unchanged as the Area model
Rejected. GroupInfo currently conflates workspace span with internal grid columns, has fixed capacity, only accepts WorkspaceItemInfo, hides excess children, and has no shared config/editing layer.

### Create a separate Area table and parallel data model
Rejected. It duplicates collection identity/order/rules, complicates app uninstall and drag/drop, and requires custom backup, grid-copy, restore, and orphan-recovery paths.

### Replace FolderInfo and GroupInfo with a brand-new item type immediately
Rejected for the initial migration. The existing launcher has many type-specific creation, loader, binding, and view paths. Retaining existing itemType values and thin adapters reduces migration risk while consolidating ownership in CollectionInfo.

### Encode Area internal rows/columns in parent spanX/spanY
Rejected. Parent span is constrained by the workspace grid and controls the physical region; internal content columns/rows are independent presentation settings.

## Invariants

1. One stable parent ID per logical collection across conversion.
2. One canonical ordered child list; rank is contiguous and authoritative.
3. Child container IDs always refer to the parent Favorites row.
4. Workspace footprint and internal content grid are never conflated.
5. Folder and Area share rule evaluation, exclusions, item identity, and lifecycle semantics.
6. Conversion is transactional, reversible, idempotent, and lossless for supported item types.
7. Unsupported content is retained in the original collection and never silently dropped.
8. Config survives DB upgrade/downgrade, grid-copy migration, backup, and restore.
9. Scrollable Area overflow does not consume or hide data; non-scrollable overflow is explicitly reported.
10. Maximum nested collection depth is four, with cycle protection.

## Implementation sequence

1. Add shared CollectionInfo state and versioned config serialization without changing behavior.
2. Add schema 34 migration/downgrade and backup/grid-copy tests.
3. Add pure model tests for rank normalization, profile-aware identities, depth, and cycle checks.
4. Refactor GroupView to use AreaConfig columns/rows and explicit overflow behavior.
5. Implement Folder ↔ Area conversion in one transaction while preserving parent/child IDs.
6. Add shared add/remove/reorder/move and smart-population APIs for both presentations.
7. Add on-device tests for workspace sizing, touch/drag, accessibility, and restart/restore.

No runtime implementation is included in this ADR. The implementation stages must be planned and verified separately.
