# Launcher collection lifecycle audit

Audit baseline: `HereLiesAz/lunchheir:16-dev` at `77298a57aa0269c34c8cb528604e2c16f1e01fab`.

Scope: trace creation, loading, rendering, drag/drop, ordering, removal, and backup/restore for existing FolderInfo and GroupInfo. This is a source trace, not a claim that all Area requirements are already implemented.

## 1. Creation

### Ordinary Folder

1. Workspace drag/drop detects shortcut-on-shortcut through `Workspace.createUserFolderIfNecessary`; dropping onto an existing folder uses `Workspace.addToExistingFolderIfNecessary`.
2. `Launcher.addFolder` creates `FolderInfo`.
3. `ModelWriter.addItemToDatabase` persists the parent row and assigns its database ID.
4. `ItemInflater.inflateItem` creates the `FolderIcon`, then `Workspace.addInScreen` attaches it.

Adding an item to a folder is handled by `Folder.addFolderContent`: it inserts at a clamped rank, uses `FolderGridOrganizer.updateRankAndPos`, writes the item through `ModelWriter.addOrMoveItemInDatabase`, normalizes the folder's child positions, and binds/animates the new view.

### Group

Group creation currently occurs through `GroupPromotion.promote`, not the standard workspace drop-to-create-folder path.

Promotion only accepts a desktop FolderInfo. It calculates a contiguous workspace rectangle, inserts a GroupInfo parent, moves each supported child row under the new group with local cell coordinates/rank, deletes the old Folder row, and commits all DB operations in one transaction. It then forces a model reload. Unsupported children or insufficient contiguous space cause a safe refusal.

There is no direct Workspace drop target or standard add-to-existing-Group flow. A Group is therefore not yet an editable Area surface.

## 2. Loading and model reconstruction

1. `LoaderTask` reads Favorites rows through `LoaderCursor`.
2. `LoaderCursor.checkAndAddItem` recognizes Folder, Group, AppPair, app and shortcut rows. Child rows whose container is not desktop/hotseat are added to a parent returned by `findOrMakeFolder`.
3. `findOrMakeFolder` may create a FolderInfo placeholder when children are encountered before their parent row.
4. `WorkspaceItemProcessor.processFolderOrAppPair` upgrades that placeholder to AppPairInfo or GroupInfo when the actual parent row is processed, copying the accumulated children.
5. The processor restores common parent fields, title, Group spanX/spanY and smartRule, Folder options and smartRule, and rank.
6. `finalizeData` runs `processFolderItems`, which sorts and normalizes FolderInfo child ranks.

**Important difference:** `processFolderItems` only handles FolderInfo, not GroupInfo. Group child order currently relies on the stored child-row traversal/order and GroupInfo's insertion list. The loader does not run the same explicit sort/rank compaction for GroupInfo. Add tests proving group child order is stable across a database reload and after removal; do not assume Folder's ordering pass covers Groups.

## 3. Rendering and binding

- `ItemInflater` maps ITEM_TYPE_FOLDER to FolderIcon and ITEM_TYPE_GROUP to GroupView.
- FolderIcon hosts the ordinary open/close interaction; FolderPagedView renders the paginated child grid and page indicator.
- GroupView renders GroupInfo children inline in a row-major grid using the Group's workspace span.
- Each Group child is created as a shortcut view with the Group ID as its container.
- Each Group child long-press is redirected to the GroupView's long-press handler. The Group moves as one workspace item; an individual child cannot currently be dragged out through this surface.
- GroupView hides children beyond span capacity. Promotion and install-time filling attempt to prevent overflow, but restored or otherwise over-capacity data can still become invisible.

There is no Group editor/open surface for Area-level settings, app picking, child reordering, scrolling, style, or overflow management.

## 4. Drag, drop, and reorder

### Folder

- Workspace creates a Folder when a supported shortcut is dropped onto another supported shortcut.
- Workspace adds an item to an existing FolderIcon when its drop radius and acceptDrop checks pass.
- Folder's own drag/drop handlers remove and reinsert children, preserve the intended rank, and update DB positions using FolderGridOrganizer.
- FolderPagedView.arrangeChildren repositions children and updates ranks across pages.
- Dragging an app out of a smart Folder adds its package name to SmartRule exclusions before the normal folder-removal flow completes.

### Group

- Workspace treats the GroupView as one draggable workspace object.
- Its child long-press is explicitly redirected to the GroupView, so per-child drag, reorder, and drag-to-another-container are unavailable.
- Workspace's existing add-to-folder target checks are for FolderIcon; no equivalent add-to-Group target exists.
- The audited Folder.java exclusion logic is FolderInfo-specific. No equivalent GroupInfo child-removal exclusion path was found. Even if a Group child is removed by another lifecycle path, the Group's smart rule can add that package again later.
- Group child insertion writes a local rank/cell at promotion time. SmartFolderFiller currently appends matching apps without assigning a non-zero rank; this can leave persisted Group/Folder child ordering inconsistent after reload.
- Removing a Group child updates CollectionInfo's in-memory contents through BgDataModel.removeItem, but there is no Group-specific reorder/position normalization pass comparable to FolderGridOrganizer.

## 5. Deletion and removal

### Folder and Group parent

- `Launcher.removeItem` handles any `CollectionInfo` by removing the workspace view and, when persistent deletion is requested, calling `ModelWriter.deleteCollectionAndContentsFromDatabase`.
- ModelWriter deletes all rows whose container is the collection ID, then deletes the parent row, then updates BgDataModel.
- This method assumes a single collection level in its SQL child deletion; deeper nested collection deletion requires explicit recursive handling and tests before depth-four nesting is safe.

### Individual child

- Launcher.removeItem has a FolderIcon-specific visual removal path. Other contained items fall through to workspace view removal before the database delete.
- BgDataModel.removeItem synchronizes the in-memory parent CollectionInfo list by looking up `itemsIdMap[item.container]` and calling `CollectionInfo.remove(item)`. This applies to GroupInfo as well as FolderInfo.
- This keeps the parent model list and global item map synchronized, but it does not by itself normalize remaining Group child ranks/cell coordinates.
- Workspace's folder-specific removal and uninstall handling needs an explicit Group traversal/binding test so nested child views cannot remain stale after app removal.

## 6. Backup and restore

### Native backup

`LawnchairBackup.create` writes a ZIP containing:
- `info.pb` with backup version, content flags, grid state and preview metadata;
- the current launcher database (Favorites rows, including Folder/Group parent and child rows);
- shared-preferences XML;
- preferences database and DataStore file;
- screenshot when layout/settings are selected;
- wallpaper only when its separate content flag is selected.

There is no separate Group/collection JSON backup. Group persistence depends on the Favorites rows and all required Group fields being written to the database.

### Restore

`LawnchairBackup.restore` extracts the selected launcher DB and preference files, loads backed-up preferences into the live preference store, writes the grid state, then calls `RestoreDbTask.performRestore`. The next normal loader reconstructs FolderInfo/GroupInfo through LoaderCursor and WorkspaceItemProcessor.

Group restore therefore depends on:
- ITEM_TYPE_GROUP remaining recognized by LoaderCursor and WorkspaceItemProcessor;
- parent spanX/spanY and smartRule being serialized;
- child container, rank, cellX/cellY, profileId and shortcut metadata remaining valid;
- grid migration/restore validation not deleting or overlapping Group parent/child rows.

A DB backup includes Groups only if the corresponding layout/settings backup content is selected. Wallpaper is independent.

## 7. Concrete lifecycle gaps to close

1. Add a stable Group child-order normalization pass after load, insert, remove, and restore.
2. Persist child rank in both SmartFolderFiller insertion paths.
3. Add Group-aware child removal exclusions and profile-aware exclusion identity.
4. Add a real Group/Area editing flow: add, remove, reorder, move, and per-collection settings.
5. Add Workspace drop/add support for Groups where the Area interaction contract requires it.
6. Define a capacity/overflow policy that never hides persisted Group children or silently skips matching apps.
7. Make collection deletion recursive and transactional before supporting nesting deeper than the current single level.
8. Add app-uninstall/reinstall tests for child views nested inside GroupView.
9. Add backup/restore round-trip tests covering Group title, span, smartRule, ordered children, profiles, and nested data.
10. Verify restore/grid migration behavior for Groups with spans that do not fit the target grid.

## 8. Test matrix

- Create Folder by drag; add/reorder across pages; restart; verify order and rank.
- Promote Folder to Group; restart; verify span, title, smart rule, child order, and workspace placement.
- Inject failures at Group parent insert, each child update, and source parent delete; verify rollback leaves the original Folder intact.
- Remove/uninstall one Group child; verify the view and CollectionInfo list update, remaining children compact, and excluded apps stay excluded.
- Reinstall an excluded app; verify it is not re-added.
- Delete a Folder/Group with children; verify no orphan rows or stale in-memory children.
- Backup and restore a Group with multiple children and profile variants; verify all supported state and order.
- Restore across smaller/larger grids; verify Group footprint and child visibility.
- Attempt nested collection deletion; verify descendants are either recursively handled or the operation is refused without data loss.

## Source paths

- Creation and parent removal: `src/com/android/launcher3/Launcher.java`, `src/com/android/launcher3/Workspace.java`.
- Folder interactions: `src/com/android/launcher3/folder/Folder.java`, `FolderIcon.java`, `FolderPagedView.java`.
- Loading: `src/com/android/launcher3/model/LoaderTask.java`, `LoaderCursor.java`, `WorkspaceItemProcessor.kt`.
- In-memory model: `src/com/android/launcher3/model/BgDataModel.kt`, `ModelWriter.java`.
- Group presentation: `src/com/android/launcher3/util/ItemInflater.kt`, `lawnchair/src/app/lawnchair/folder/GroupView.kt`, `GroupInfo.kt`.
- Conversion and placement: `lawnchair/src/app/lawnchair/folder/GroupPromotion.kt`, `GroupPlacement.kt`.
- Backup/restore: `lawnchair/src/app/lawnchair/backup/LawnchairBackup.kt`, `src/com/android/launcher3/provider/RestoreDbTask.java`.
