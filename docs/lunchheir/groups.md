# Groups (Areas)

A **Group** is a non-collapsing collection rendered inline on a workspace page. Its parent Favorites row occupies a persisted multi-cell rectangle; its children remain normal Favorites rows whose `container` is the Group parent ID. The Group moves as one workspace item.

## Data model and persistence

- `GroupInfo` extends `CollectionInfo`, as does `FolderInfo`. Shared child ordering and smart-rule state belong to `CollectionInfo`; presentation-specific child validation remains in the concrete type.
- `ITEM_TYPE_GROUP` identifies the parent row. The parent is placed on the desktop and stores its workspace footprint in `spanX` / `spanY`.
- Each child row uses the parent ID as `container`; `rank` is the canonical order and `cellX` / `cellY` are local coordinates within the Group.
- `smartRule` is persisted in the Favorites row, not in a SharedPreferences registry.
- `collectionConfig` stores nullable, versioned presentation-specific JSON. It is copied with the Favorites table and included in the launcher database backup.
- Group children are currently restricted to `WorkspaceItemInfo`. App pairs, nested folders, widgets, and other collection types are not silently flattened into a Group.

The model and persistence contract is described in [the native collection ADR](adr-native-collection-representation.md), [the unified collection model](unified-collection-model-spec.md), and [the schema/test matrix](phase0-architecture-test-matrix.md).

## Creating a Group

Long-pressing an open Folder's label invokes `GroupPromotion`.

Promotion:
1. Requires the source Folder to be on the desktop.
2. Validates that every child is a `WorkspaceItemInfo`.
3. Finds a contiguous workspace rectangle large enough for the children.
4. Creates a Group parent at the Folder's workspace position, retaining its title and smart rule.
5. Moves child rows into the Group with contiguous ranks and local coordinates.
6. Deletes the old Folder row in the same SQLite transaction.
7. Reloads the model only after the transaction commits.

Unsupported children, invalid placement, or insufficient workspace capacity cause a refusal before database mutation. The conversion intentionally does not use `getAppContents()`, because that helper can flatten nested content and lose collection identity.

See `lawnchair/src/app/lawnchair/folder/GroupPromotion.kt` and `GroupPlacement.kt`.

## Rendering and interaction

`GroupView` lays children out row-by-row using the Group's persisted workspace span. The view restores children that were hidden by a smaller previous span when the Group grows. Children beyond the current cell capacity are hidden by the view; the current promotion and smart-fill paths prevent adding more children than the Group can hold.

The Group is a single draggable workspace item. Tapping a child launches it.

See `lawnchair/src/app/lawnchair/folder/GroupView.kt`.

## Smart population

`SmartFolderFiller` evaluates installed app facts against each Folder or Group's persisted `SmartRule`. Matching apps are added once per package/profile identity. Group additions respect the current `spanX × spanY` capacity.

Smart rules are shared by Folders and Groups and are parsed by `SmartRule`. Their matchers include Play category, Flowerpot category, package prefix, and app-name text. Current exclusions are package-name based; profile-aware exclusions remain a separate backlog item.

See `lawnchair/src/app/lawnchair/folder/SmartFolderFiller.kt` and `SmartRule.kt`.

## Current limitations

- Promotion is Folder → Group only; reversible in-place conversion is specified separately but not yet implemented.
- Promotion refuses AppPairInfo, nested FolderInfo, and other unsupported children.
- Groups currently have no child-level editor or overflow UI.
- The workspace span determines both the Group's rendered cell capacity and the current smart-fill limit.
- Profile-aware smart-rule exclusions and a complete refresh lifecycle remain outstanding implementation work.

The transactional conversion contract and refusal matrix are in [transactional-collection-conversion.md](transactional-collection-conversion.md).
