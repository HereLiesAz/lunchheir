# Transactional, reversible Folder ↔ Area conversion specification

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. Implemented in `CollectionConversion.kt`. Sections 2–6 are updated to what the code does now; see also [groups.md](groups.md).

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

| Source | Target | Accepted children | Refusal conditions |
|---|---|---|---|
| FolderInfo | Area/GroupInfo | WorkspaceItemInfo, FolderInfo, LauncherAppWidgetInfo (`GroupPromotion.isAreaChild`) | AppPairInfo, hotseat/nested parent, no free rectangle of at least two cells that fits the largest widget |
| GroupInfo | FolderInfo | The same | Area not on the desktop, unsupported child, duplicate or mismatched child rows |

## 3. Folder → Area algorithm

All work runs on MODEL_EXECUTOR.

### Preflight

1. Resolve the current parent from BgDataModel by stable parent ID. Do not trust a stale FolderInfo instance captured by a dialog.
2. Verify that the current item is still ITEM_TYPE_FOLDER and is still on CONTAINER_DESKTOP. A hotseat or nested Folder cannot become an Area in place; refuse without changing it until a user-directed desktop placement flow exists.
3. Load the current ordered child rows from the model/DB and validate:
   - each row belongs to the parent ID;
   - every child row ID is unique;
   - each profileId is valid;
   - the persisted rows match the model's children in membership, type and profile;
   - each item type is an Area child.
4. Preserve the source Folder config and options in the conversion plan.
5. Choose the Area footprint on the same screen (`GroupPlacement.fit`), counting the source Folder's cell and excluding At a Glance cells. It may start left of or above the Folder's cell. A saved Area span is reused if still free and large enough. An Area with more items than cells pages them.
6. Child cells are `index % span.x`, `index / span.x`. This does not account for widget spans.

### Transaction

Begin one transaction using ModelDbController.newTransaction.

1. Update the existing parent row by _id:
   - itemType = ITEM_TYPE_GROUP;
   - preserve _id, title, smartRule, options, container, screen and rank;
   - set cellX/cellY and spanX/spanY to the selected footprint;
   - write the versioned conversion envelope (retained config strings and Area span) to collectionConfig.
2. For each child, update only collection-local fields:
   - container remains parent ID;
   - screen = 0;
   - rank = normalized index;
   - cellX = rank % span.x;
   - cellY = rank / span.x;
   - profileId and all item-specific fields remain unchanged.
3. Require exactly one affected row for the parent and each child. A zero/multiple row count is a hard failure.
4. Verify the resulting row set inside the transaction: parent exists once, every child points to it, ranks are contiguous, and all child IDs match the preflight snapshot.
5. Commit once. Any exception or failed invariant closes the transaction without setTransactionSuccessful, rolling back every update.

### Post-commit

- Do not mutate FolderInfo/GroupInfo contents before commit.
- Force a model reload after commit so WorkspaceItemProcessor reconstructs the correct presentation.
- Failures show a toast and leave the source model unchanged.
- A repeated request is a no-op: the task returns if the item is no longer a Folder.

## 4. Area → Folder algorithm

All work runs on MODEL_EXECUTOR.

### Preflight

1. Resolve the current GroupInfo by stable parent ID and verify it is still ITEM_TYPE_GROUP.
2. Validate that every child is an Area child (the same three types).
3. Verify child IDs, types and profile IDs against the persisted rows.
4. Read the conversion envelope and record the current Area span in it.
5. Determine Folder presentation coordinates using FolderGridOrganizer and rank. The Folder parent returns to its normal 1×1 workspace footprint; its screen/cell remain unchanged.
6. Preserve the Area span in metadata until the conversion commits so an Undo or later reverse conversion can restore it if the product supports that workflow.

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

Reload the model after commit. The task returns without writing if the item is no longer an Area. Never create a second parent row. This conversion also runs automatically when an Area is resized (or saved) at 1×1.

## 5. Transaction implementation contract

Use one transaction (`SQLiteTransaction` over the launcher database, in `CollectionConversion.applyPlan`) on MODEL_EXECUTOR. Do not sequence independent ModelWriter calls and assume they are atomic.

Each conversion should be represented by a pure immutable plan containing:
- source parent ID and expected source itemType;
- expected parent modified/version state;
- target presentation and config;
- target workspace placement;
- ordered child IDs and expected profiles/item types;
- child ranks and local coordinates;
- source config/options to preserve for reverse conversion.

The transaction must revalidate the expected source state immediately before mutation. If the collection changed after preflight, abort and tell the user to retry.

Use conditional updates keyed by _id plus expected container/itemType where possible. Every update count must be checked. Any failure must throw inside the transaction scope so the transaction is not marked successful.

Do not generate a new parent ID. Do not delete/reinsert the parent. Do not delete/reinsert child rows.

## 6. Unsupported content and refusal behavior

A refusal is not a partial conversion.

- AppPairInfo: refused until Area has a native AppPair child renderer.
- Nested FolderInfo and hosted widgets (including website/PWA widgets): accepted.
- Unknown config or envelope versions: refused, payload preserved.
- Folder in hotseat or nested inside a Folder: refused until it is moved onto the Workspace.
- No free footprint of at least two cells that fits the largest widget: refused before the DB transaction.
- Mismatched rows, profiles or duplicate IDs: refused.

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
- expose reverse conversion from the long-press menu (`CollectionLongPressMenu`).

The schema 34 `collectionConfig` column and its loading path are in place. `GroupPromotion` remains the planning and entry point and delegates to `CollectionConversion.toArea`. `CollectionConversionTest` and `GroupPromotionTest` contain cases for both directions, identity/config round trip, stale source, rank compaction, rollback after each write, post-write invariant failure and commit failure. No idempotency test was found. Device-level interaction/reflow verification remains outstanding.

**Known concern (read from source, not reproduced):** because step 6 ignores widget spans, a multi-cell widget can be saved past the Area's right edge, and `FolderNestingRecovery` moves such a widget to the desktop on the reload that follows.
