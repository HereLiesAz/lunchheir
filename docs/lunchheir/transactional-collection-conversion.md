# Transactional, reversible Folder ↔ Area conversion specification

**Status:** Implemented in PR #47. This contract governs the runtime path in CollectionConversion.kt.

Related decisions:
- adr-native-collection-representation.md
- unified-collection-model-spec.md
- smart-collection-parity-audit.md
- launcher-collection-lifecycle-audit.md

## 1. Non-negotiable conversion invariants

1. Preserve the existing Favorites parent _id. A conversion changes presentation, not collection identity.
2. Preserve every child row _id, profileId, intent/shortcut metadata, and semantic identity.
3. Keep each child's container equal to the unchanged parent ID.
4. Preserve canonical child order. Rank is contiguous, zero-based, and authoritative.
5. Preserve title and smart-rule state, including profile-aware exclusions.
6. Preserve collection configuration in versioned collectionConfig metadata, including settings that only apply to the source presentation so reverse conversion can restore them.
7. Never flatten nested collections or AppPairInfo through getAppContents().
8. Never silently discard, replace, or hide unsupported content.
9. Mutate the DB in one SQLite transaction; update the in-memory model only after commit.
10. A failed validation or transaction leaves the source collection byte-for-byte unchanged in the relevant Favorites rows and config.

## 2. Current supported conversion matrix

| Source | Target | Current safe content | Refusal conditions |
|---|---|---|---|
| FolderInfo | Area/GroupInfo | WorkspaceItemInfo apps and supported shortcuts | AppPairInfo, nested FolderInfo, widgets, Web/PWA, unknown item type, hotseat/nested parent placement, insufficient contiguous workspace space |
| GroupInfo | FolderInfo | Current WorkspaceItemInfo apps and supported shortcuts | Any future Area-only item not accepted by FolderInfo, unknown item type, invalid child identity/rank |

This matrix is intentionally conservative. The unified model may expand it after the destination presentation has a renderer and persistence implementation for the new child type.

## 3. Folder → Area algorithm

All work runs on MODEL_EXECUTOR.

### Preflight

1. Resolve the current parent from BgDataModel by stable parent ID. Do not trust a stale FolderInfo instance captured by a dialog.
2. Verify that the current item is still ITEM_TYPE_FOLDER and is still on CONTAINER_DESKTOP. A hotseat or nested Folder cannot become an Area in place; refuse without changing it until a user-directed desktop placement flow exists.
3. Load the current ordered child rows from the model/DB and validate:
   - each row belongs to the parent ID;
   - every child row ID is unique;
   - each profileId is valid;
   - rank can be normalized without ambiguity;
   - each item type has an Area renderer and persistence path;
   - nested references contain no cycles and do not exceed depth four.
4. Preserve the source Folder config and options in the conversion plan.
5. Calculate the Area workspace footprint at the same screen/cell using the current occupancy map. Exclude the source Folder itself from occupancy. If no contiguous footprint can display the Area, refuse before opening the transaction. A later UX may let the user choose another desktop location.
6. Calculate Area-local child coordinates from rank and AreaConfig.columns. The workspace footprint and Area internal grid are separate.

### Transaction

Begin one transaction using ModelDbController.newTransaction.

1. Update the existing parent row by _id:
   - itemType = ITEM_TYPE_GROUP;
   - preserve _id, title, smartRule, container, screen, cellX, cellY and rank;
   - set spanX/spanY to the selected workspace footprint;
   - write versioned collectionConfig with Area config and retained Folder config/options.
2. For each child, update only collection-local fields:
   - container remains parent ID;
   - screen = 0;
   - rank = normalized index;
   - cellX = rank % AreaConfig.columns;
   - cellY = rank / AreaConfig.columns;
   - profileId and all item-specific fields remain unchanged.
3. Require exactly one affected row for the parent and each child. A zero/multiple row count is a hard failure.
4. Verify the resulting row set inside the transaction: parent exists once, every child points to it, ranks are contiguous, and all child IDs match the preflight snapshot.
5. Commit once. Any exception or failed invariant closes the transaction without setTransactionSuccessful, rolling back every update.

### Post-commit

- Do not mutate FolderInfo/GroupInfo contents before commit.
- Force a model reload after commit so WorkspaceItemProcessor reconstructs the correct presentation.
- Report success only after the model reload is queued; report failure without changing the source model.
- Repeated conversion to Area is idempotent: if the row is already ITEM_TYPE_GROUP, return AlreadyConverted rather than create another row.

## 4. Area → Folder algorithm

All work runs on MODEL_EXECUTOR.

### Preflight

1. Resolve the current GroupInfo by stable parent ID and verify it is still ITEM_TYPE_GROUP.
2. Validate all child types against FolderInfo's actual accepted type policy.
3. Verify child IDs and profile IDs, rank uniqueness, and nested depth/cycle invariants.
4. Read AreaConfig and the retained source Folder config. If no retained Folder config exists, apply documented defaults without changing child order.
5. Determine Folder presentation coordinates using FolderGridOrganizer and rank. The Folder parent returns to its normal 1×1 workspace footprint; its screen/cell remain unchanged.
6. Preserve all Area config in metadata until the conversion commits so an Undo or later reverse conversion can restore it if the product supports that workflow.

### Transaction

1. Update the existing parent row by _id:
   - itemType = ITEM_TYPE_FOLDER;
   - preserve _id, title, smartRule, container, screen, cellX, cellY and rank;
   - spanX = 1 and spanY = 1;
   - write FolderConfig and retain AreaConfig in conversion metadata where round-trip requirements need it.
2. Update every child row with the same parent ID and screen = 0; write contiguous rank and FolderGridOrganizer-derived cellX/cellY. Preserve child _id, profileId, intent and shortcut metadata.
3. Require exactly one updated row per child and parent.
4. Verify exact child identity/order and contiguous ranks inside the transaction.
5. Commit once; any failure rolls back all parent/child changes.

### Post-commit

Reload the model after commit. If already ITEM_TYPE_FOLDER, return AlreadyConverted. Never create a second parent row.

## 5. Transaction implementation contract

Use ModelDbController's transaction and row-update APIs on MODEL_EXECUTOR. Do not sequence independent ModelWriter calls and assume they are atomic.

Each conversion should be represented by a pure immutable plan containing:
- source parent ID and expected source itemType;
- expected parent modified/version state;
- target presentation and config;
- target workspace placement;
- ordered child IDs and expected profiles/item types;
- child ranks and local coordinates;
- source config/options to preserve for reverse conversion.

The transaction must revalidate the expected source state immediately before mutation. If the collection changed after preflight, abort as StaleSource and ask the caller to reload/retry.

Use conditional updates keyed by _id plus expected container/itemType where possible. Every update count must be checked. Any failure must throw inside the transaction scope so the transaction is not marked successful.

Do not generate a new parent ID. Do not delete/reinsert the parent. Do not delete/reinsert child rows.

## 6. Unsupported content and refusal behavior

A refusal is not a partial conversion.

- AppPairInfo: refuse until Area has a native AppPair child renderer and shared model representation.
- Nested FolderInfo: refuse until Area can render nested collections and recursive deletion/backup is safe.
- Widget and Web/PWA: defer to Phase 7; preserve original data and never treat an appWidgetId as portable.
- Unknown item types or unknown config versions: preserve opaque payload and refuse conversion.
- Folder in hotseat or nested inside a Folder: refuse until the user chooses a valid desktop Area placement.
- Insufficient contiguous workspace space: refuse before DB transaction. Never truncate the child list or create an Area that hides persisted children.
- Invalid profile identity, duplicate row IDs, rank ambiguity, or cycles: refuse and report the exact item/reason.

The UI must explain the unsupported item and leave the original collection usable. Do not silently fall back to a lossy conversion.

## 7. Rollback and idempotency tests

Inject failures at each transaction boundary:
- parent update;
- first child update;
- middle child update;
- final child update;
- post-update invariant check;
- commit.

For each injected failure, verify:
- parent _id, itemType, title, options, smartRule, config, container, screen, cell and span are unchanged;
- all child row IDs, item types, profiles, intents, containers, ranks and cells are unchanged;
- in-memory CollectionInfo is unchanged;
- no orphan rows or duplicate parents exist.

Success tests must verify:
- Folder → Area → Folder round trip preserves parent ID, child IDs, profiles, order, title, smart rule, source config and supported item metadata;
- repeated Folder → Area or Area → Folder requests are idempotent;
- stale source plans abort;
- unsupported child types refuse without DB writes;
- grid boundary/capacity failure refuses without DB writes;
- backup/restore after either presentation preserves the converted state.

## 8. Migration from current GroupPromotion

The previous GroupPromotion implementation created a new Group row, moved child containers to the new ID, then deleted the Folder row. PR #47 replaces that path with CollectionConversion:
- update the existing parent row's itemType/span/config;
- keep parent and child IDs and child container values unchanged;
- update rank and presentation-local coordinates;
- validate source rows and affected counts inside one SQLite transaction;
- reload only after commit;
- expose reverse conversion from GroupLongPress.

The schema 34 collectionConfig field and LoaderCursor/WorkspaceItemProcessor loading path are in place. GroupPromotion remains as a compatibility entry point and delegates to CollectionConversion.toArea. The current supported child matrix remains conservative: WorkspaceItemInfo only for Area conversion; unsupported types are refused. Automated tests cover both directions, round-trip identity/config, idempotent UI requests, stale source, rank compaction, rollback after each write, post-write invariant failure, and commit failure. Device-level interaction/reflow verification remains outstanding.
