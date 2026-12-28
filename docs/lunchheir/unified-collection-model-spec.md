# Unified collection model implementation specification

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. This is the Phase 0 specification, partly implemented; its "must" and "proposed" wording is the original. For what exists now see [groups.md](groups.md).
>
> - **Implemented:** `CollectionInfo` as shared owner with `PresentationMode`, ordered list and rank normalization; rank-ordered loading; schema 34 `collectionConfig`; in-place conversion both ways; profile-aware exclusions; depth-four cycle-safe nesting; Areas holding apps, shortcuts, Folders and widgets; a shared rule menu and one six-hour worker.
> - **Not implemented:** `FolderConfig` / `AreaConfig` / `CollectionStyle` / `OverflowMode` (overflow pages like a Folder); the `addItem`/`removeItem`/`moveItem` mutation API of section 6 (writes go through `ModelWriter` and `CollectionConversion`); a single central child-acceptance policy. `smartRule` is still a JSON string, and contents are still exposed as a mutable list.
> - **Differs:** exclusions coexist with legacy package-only ones; Area child cells are counted in `spanX` columns.

**Status:** Phase 0 design specification. No runtime code is changed by this document.

Related decision: adr-native-collection-representation.md. This document turns that decision into concrete model responsibilities, identity rules, ordering invariants, and implementation boundaries.

## 1. Model shape

The existing CollectionInfo base is the single logical collection model. FolderInfo and GroupInfo remain launcher-compatible presentation adapters, not separate sources of truth.

Proposed conceptual types:

~~~kotlin
enum class CollectionPresentation { FOLDER, AREA }

sealed interface CollectionConfig {
    val version: Int
}
data class FolderConfig(
    val rows: Int,
    val columns: Int,
    val paging: PagingMode,
    val style: CollectionStyle,
    val autoName: Boolean,
) : CollectionConfig

data class AreaConfig(
    val rows: Int,
    val columns: Int,
    val scrollable: Boolean,
    val style: CollectionStyle,
    val overflow: OverflowMode,
) : CollectionConfig

data class CollectionStyle(
    val background: Int?,
    val labelColor: Int?,
    val accent: Int?,
    val cornerRadiusDp: Int?,
    val iconScale: Float,
    val showLabels: Boolean,
)

data class CollectionItemIdentity(
    val rowId: Int,
    val profileSerial: Long,
    val itemType: Int,
)

data class AppIdentity(
    val packageName: String,
    val profileSerial: Long,
)
~~~

This is the model contract, not a demand to copy these exact declarations verbatim. Keep Kotlin/Java interop and existing launcher APIs in mind when choosing implementation details.

### CollectionInfo responsibilities

CollectionInfo owns:
- stable parent row ID (Favorites _id);
- presentation mode;
- title and common options that are genuinely shared;
- one ordered mutable child list;
- shared smart-rule data;
- versioned presentation config;
- validated add/remove/move/reorder operations;
- profile-aware semantic membership and exclusion checks.

FolderInfo and GroupInfo provide only presentation-specific behavior:
- FolderInfo binds to FolderIcon/FolderPagedView and FolderGridOrganizer.
- GroupInfo binds to GroupView and workspace footprint sizing.
- Neither subclass owns an independent child list or separate smart-rule implementation.

Move the duplicated smartRule field and duplicated contents ownership into CollectionInfo. Preserve existing method signatures initially where needed by Java call sites; migrate callers to shared mutation methods incrementally. Do not expose mutable list access to new code.

## 2. Identity: three distinct concepts

Do not conflate database row identity, app identity, and imported source identity.

### Collection identity

- The Favorites parent row _id is the stable launcher collection identity.
- Folder ↔ Area conversion updates that same row in place. Parent ID and all child container references remain unchanged.
- Never derive a launcher row ID from a SmartFolders UUID/string.

### Persisted child identity

- A child row's _id identifies that exact Favorites row.
- profileId identifies the Android user/profile associated with the row.
- The tuple (rowId, profileId, itemType) is a safe persisted identity for mutation/reconciliation.
- Reordering must not recreate child rows or change their IDs.

### Semantic identity for matching and deduplication

| Item kind | Semantic key |
|---|---|
| App | package name + profile serial |
| Deep shortcut | package/component + shortcut ID + profile serial |
| Legacy shortcut | validated intent identity + profile serial; retain original intent URI |
| Nested collection | child collection row ID |
| App pair | AppPair row ID; member identities remain profile-aware |
| Hosted widget | host widget ID plus owning launcher install; not portable across installs |
| Web/PWA | stable migrated source ID or generated launcher ID; URL is content, not identity |

Runtime code may use UserHandle, but persisted exclusions and migration mappings must use the stable profile serial from UserCache. A package-only exclusion is insufficient because the same package can exist in personal and work profiles.

SmartFolders currently stores App by package name only. If migration finds the same package in multiple profiles, it must apply a documented deterministic policy (default profile only) or surface an ambiguity. It must not silently add the app from every profile or merge two distinct user items.

## 3. Ordered child-list invariants

One collection owns one ordered list. The Favorites child rows are its persistence representation.

- Parent row: itemType is the presentation adapter, _id is the collection ID.
- Child row: container = parent ID, screen = 0.
- rank is the canonical zero-based order and must be contiguous from 0 to childCount - 1.
- cellX/cellY are derived presentation coordinates, not independent ordering authorities.
- All child add, remove, move, and reorder operations update the in-memory list and DB rows as one logical operation.
- Persist the final rank and local coordinates in one SQLite transaction.
- Loader reconstruction sorts all collection children by rank, including GroupInfo. It must not rely on SQLite cursor iteration order.
- After uninstall or removal, remaining ranks are compacted. After restore, duplicate or missing ranks are repaired deterministically and logged.
- A rejected operation leaves both the DB and in-memory list unchanged.

### Presentation coordinate rules

Folder:
- rank determines page and cell through FolderGridOrganizer.
- screen remains the collection-local screen convention (0).
- rows/columns/paging config determines the visual mapping.

Area:
- rank determines local cellX = rank modulo configured columns.
- local cellY = integer division of rank by configured columns.
- scrollable Area allows local cellY beyond configured visible rows.
- non-scrollable Area preserves every child but renders the visible capacity and explicit overflow state.
- parent spanX/spanY is only the workspace rectangle and never determines Area's internal columns.

## 4. Child acceptance policy

Use one central validation policy that takes the target presentation and item type. Do not scatter type checks through UI, model loader, and conversion code.

Initial native parity scope:
- Folder: retain existing app, legacy/deep shortcut, AppPair, and currently supported nested Folder data. Do not regress existing saved layouts.
- Area: app and supported shortcuts first. Nested collections are permitted only after depth/cycle and child-view rendering are implemented.
- AppPairInfo is not currently renderable as a GroupView child. Conversion must refuse it until an Area child adapter exists.
- Widgets and Web/PWA remain deferred to Phase 7. Preserve their source payload during import/export; never allocate/reuse a widget ID as if it were portable.
- Unknown future item types are preserved as unsupported metadata or cause an explicit conversion refusal. Never drop them.

## 5. Smart-rule integration

Smart rules are collection behavior, not Folder UI behavior.

- Move rule storage to CollectionInfo.
- SmartFolderFiller accepts CollectionInfo and uses one evaluator for Folder and Area.
- Installed app identity is (packageName, profileSerial).
- Exclusions use the same profile-aware identity.
- All additions go through the ordered collection mutation API so rank, cell coordinates, UI updates, and DB writes stay synchronized.
- Capacity/overflow is a presentation concern, not a reason to discard matching candidates.
- Rule editor, manual additions, learning, and Undo/Keep are available for both presentations.
- Refresh scheduling is one launcher-owned worker; it scans all collections once and applies the shared engine. No separate Folder and Area engines.

## 6. Mutation API contract

The model layer should expose operations equivalent to:

- addItem(collectionId, item, requestedIndex?)
- removeItem(collectionId, childIdentity, removalReason)
- moveItem(sourceCollectionId, childIdentity, destinationCollectionId, requestedIndex?)
- reorderItem(collectionId, childIdentity, requestedIndex)
- setPresentation(collectionId, presentation, config, workspacePlacement)
- normalizeRanks(collectionId)
- validateConversion(collectionId, targetPresentation)

Each operation:
1. Resolves the current collection and child rows on the model thread.
2. Validates identity, allowed item type, profile, cycles, depth, and target capacity/overflow policy.
3. Calculates the resulting ordered list.
4. Writes parent/child changes in one DB transaction.
5. Updates the in-memory CollectionInfo and workspace binding only after commit.
6. Emits one model update/reload as appropriate.

Do not mutate a FolderInfo or GroupInfo list first and hope the DB write succeeds. Do not update DB first and leave a stale in-memory list on failure.

## 7. Existing code migration map

| Existing code | Required disposition |
|---|---|
| CollectionInfo.kt | Becomes the shared state owner and mutation contract. |
| FolderInfo.java | Keep as Folder presentation adapter; remove duplicate child/rule ownership. |
| GroupInfo.kt | Keep as Area presentation adapter; remove duplicate child/rule ownership; accept the shared supported child model. |
| SmartRule.kt | Extend exclusions to profile-aware identity; keep the evaluator pure and shared. |
| SmartFolderFiller.kt | Refactor to operate on CollectionInfo and persist rank/coordinates for every add path. |
| SmartRuleDialog.kt | Separate rule/editor behavior from FolderInfo; support both presentations. |
| GroupPromotion.kt | Replace one-way Folder→Group operation with transactional setPresentation in both directions. |
| GroupView.kt | Read AreaConfig; separate workspace span from internal grid; expose overflow rather than hiding data. |
| FolderNesting.kt | Move cycle/depth checks into shared model; preserve/recover placement and support depth four. |
| BgDataModel.kt | Keep parent child list synchronized through shared CollectionInfo APIs; validate Group deletion too. |
| LoaderCursor / WorkspaceItemProcessor.kt | Reconstruct either presentation from parent itemType and shared config; normalize child rank for both. |
| ModelWriter.java | Provide or call transaction-capable shared mutation paths; avoid independent rank writes. |
| LawnchairBackup.kt / DatabaseHelper.java | Persist config in Favorites and include schema upgrade/downgrade + restore tests. |

## 8. Test requirements before implementation is considered complete

Pure model tests:
- identity distinguishes same package across profiles;
- duplicate semantic app within one profile is rejected;
- child row IDs remain unchanged through reorder and conversion;
- rank normalization is contiguous and stable;
- Folder and Area share identical smart-rule evaluation;
- exclusion of one profile does not exclude another;
- nested collection depth four succeeds, depth five and cycles fail;
- unsupported item types refuse conversion without mutating input.

Database/model tests:
- add/remove/move/reorder writes rank and coordinates atomically;
- rollback leaves DB and in-memory state identical;
- Group and Folder reload in exact rank order;
- app uninstall removes the right profile's item and compacts order;
- conversion preserves parent/child IDs, profile IDs, title, rule, and config;
- duplicate conversion is idempotent;
- backup/restore and grid copy retain config and ordered children.

Device tests:
- Folder paging and scrolling;
- Area inline rendering with independent workspace span/internal columns;
- Area scroll and non-scroll overflow;
- touch targets, long-press, drag whole Area, edit/move individual children;
- accessibility traversal and announcements;
- rotation, fold/unfold, grid resize, restore to smaller grid.

## 9. Implementation gate

This specification is ready for review as the Phase 0 model contract. Runtime implementation should be a separate planned task, beginning with CollectionInfo ownership and pure model tests. Do not start schema changes, conversion code, or UI rewrites until the implementation plan identifies exact files, migration order, rollback strategy, and verification commands.
