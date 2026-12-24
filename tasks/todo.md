# Implementation plan: shared collection model and persistence

**Status:** Approved and implemented on `impl/shared-collection-model`; automated verification pending.
**Target branch:** 16-dev
**Scope:** Phase 1 foundation items 1 and 2, treated as one atomic change because adding a persisted Favorites column without its matching upgrade/downgrade path would break existing installs.

## Objective

Turn the existing CollectionInfo base into the single owner of shared collection state, with FolderInfo and GroupInfo as presentation adapters, and persist versioned collection presentation configuration in the Favorites row. Preserve existing launcher behavior and Java call-site compatibility.

## Baseline and constraints

- Original planning baseline: d3f97824e1ac05c24d638772d7b8019c716c94a4.
- Implementation base: f47e8afcd9134b1bade51b16cd09ac8ebfce53f4.
- Current database schema: 33.
- Favorites already persists smartRule; GroupInfo and FolderInfo currently duplicate rule storage and child-list ownership.
- FolderInfo.getContents() returns a mutable ArrayList; preserve that Java-facing signature during the first refactor.
- GroupInfo.getContents() currently returns a copied List; unify this without breaking callers that depend on ordering.
- LauncherDbUtils.copyTable uses Favorites.getColumns(), so a new Favorites column will automatically participate in grid DB copies if added to the schema map.
- LawnchairBackup archives the launcher DB; no parallel backup store or SharedPreferences collection store will be introduced.
- No tasks/lessons.md or tasks/todo.md existed at the start of this pass. This file establishes the implementation plan; lessons.md records the workflow correction.
- Do not modify HereLiesAz/workflows, central CI/release automation, or any repository other than HereLiesAz/lunchheir.

## Step 1 — Complete the direct-mutation and compatibility audit

- [x] Enumerate direct mutation call sites. The direct writes were in Folder.java (ranked add and removeAll), FolderInfo, GroupInfo, and AppPairInfo; FolderNesting and SmartFolderFiller use add(), WorkspaceItemProcessor sorts the mutable list after load, and ModelWriter/BgDataModel only read/remove through CollectionInfo.
- [x] Check FolderInfo/GroupInfo makeShallowCopy and copyFrom behavior. FolderInfo omitted options/smartRule/children on copy; GroupInfo inherited ItemInfo's generic copy and lost its presentation type/children. Both now copy shared state; Folder copies options too.
- [x] Check all CollectionInfo subclasses and getAppContents() consumers. AppPairInfo also had a separate list, so it was moved onto the same base-owned list to make CollectionInfo the actual single owner. Folder's flattening behavior and Group's WorkspaceItemInfo-only behavior remain distinct.
- [x] Preserve Java-facing mutable ArrayList getContents() behavior and route Folder's direct mutations through CollectionInfo.addAt/removeAll.
- [x] Schema 33 is represented by the explicit Favorites column contract and downgrade SQL; upgrade/downgrade regression tests now construct exact schema-33/34 table layouts.

**Verification:** Search results and a source-level call-site list attached to the PR description; no public signature changes without a compatibility shim.

## Step 2 — Refactor CollectionInfo into the shared state owner

- [x] Move the ordered child ArrayList into CollectionInfo (including AppPairInfo, the third CollectionInfo subclass).
- [x] Move smartRule into CollectionInfo and write it once from CollectionInfo.onAddToDatabase().
- [x] Add explicit presentation mode derived from existing itemType values: ITEM_TYPE_FOLDER → FOLDER, ITEM_TYPE_GROUP → AREA.
- [x] Add versioned collectionConfigJson state to CollectionInfo.
- [x] Add common add-at-index, remove, reorder, removeAll, and contiguous-rank normalization methods.
- [x] Keep getContents() Java-compatible as a mutable ArrayList; route Folder's direct writes through shared mutation methods.
- [x] Keep child-type validation presentation-specific: FolderInfo retains supported app/shortcut/app-pair types plus stored one-level nested folders; GroupInfo and AppPairInfo accept WorkspaceItemInfo only.
- [x] Keep getAppContents() semantics explicit; no conversion path uses it to flatten child identity.
- [x] Update FolderInfo, GroupInfo, and AppPairInfo to use the base list/rule state rather than duplicate storage.
- [x] Ensure copyFrom/makeShallowCopy preserve shared list, smartRule, config, and Folder options.

**Verification:** CollectionContentsTest covers both presentations, insertion at index, reorder, removal, rank compaction, shared storage, and copy semantics. Existing Folder/Group behavior remains unchanged.

## Step 3 — Add Favorites collection configuration persistence

- [x] Add Favorites.COLLECTION_CONFIG = "collectionConfig".
- [x] Add nullable TEXT to Favorites.getColumnsToTypes(), so fresh databases and LauncherDbUtils.copyTable include it.
- [x] Write collectionConfigJson from CollectionInfo.onAddToDatabase() and restore it through LoaderCursor/WorkspaceItemProcessor.
- [x] Increment DatabaseHelper.SCHEMA_VERSION from 33 to 34.
- [x] Add the 33 → 34 addTextColumn migration in the existing fall-through switch.
- [x] Set downgrade_schema.json version to 34.
- [x] Add downgrade_to_33 that rebuilds Favorites without collectionConfig while preserving every schema-33 column, especially smartRule.
- [x] Keep Favorites as the source of truth; no separate metadata table or SharedPreferences store.

## Step 4 — Backup/restore compatibility

- [x] Confirm native backup includes collectionConfig through the launcher DB archive (the complete Favorites database is archived).
- [x] Add a focused ZIP/database round-trip test with Folder and Group collectionConfig and smartRule values.
- [x] Add grid-copy coverage asserting collectionConfig and smartRule survive Favorites table copies.
- [x] Configuration is stored as opaque JSON and copied/loaded without parsing or resetting unknown versions; presentation-specific consumers must validate before interpreting it.

**Verification:** Backup/restore test asserts parent IDs, child IDs, ranks, profile IDs, smartRule, and config JSON are identical after restore.

## Step 5 — Documentation consistency

- [x] Update docs/lunchheir/groups.md to remove obsolete overlay paths, SharedPreferences SmartGroupRegistry claims, obsolete CONTAINER_GROUP semantics, and unsupported auto-accept claims.
- [x] Update docs/lunchheir/features.md to remove obsolete overlay and feature-toggle architecture claims.
- [x] Link the current model, persistence, conversion, and test-matrix records.
- [x] Keep the authoritative roadmap and Phase 0 audit records intact.

**Verification:** Every documented path, item type, persistence field, and runtime trigger is checked against the current 16-dev source.

## Step 6 — Verification and merge

- [x] Merge PR #45 immediately after GitHub reported it mergeable. Merge commit: a26072f87e08cfe6ea4fc40b802259aabfbc27b9.

## Explicitly out of scope

- Folder ↔ Area conversion implementation.
- Profile-aware smart-rule exclusions.
- SmartFolderFiller rank and lifecycle fixes.
- Area UI, child editing, capacity/overflow, and depth-four nesting.
- SmartFolders JSON importer/exporter.
- Hosted widgets and Web/PWA support.
- Central workflows, release automation, or other repositories.

## Risks and mitigations

| Risk | Mitigation |
|---|---|
| Kotlin/Java return-type incompatibility for getContents() | Preserve ArrayList return type and existing method surface; use new APIs for new code. |
| Existing callers mutate the list directly | Audit all call sites; keep compatibility temporarily and add tests; migrate only within scope. |
| FolderInfo and GroupInfo have different child policies | Keep validation in presentation adapters while storage/order live in CollectionInfo. |
| GroupInfo shallow copies omit children | Add explicit copy semantics and tests. |
| Existing DBs are schema 33 | Ship upgrade and downgrade with the column in the same PR. |
| Downgrade accidentally drops smartRule | Rebuild schema-33 column set explicitly and assert smartRule survives. |
| Backup/grid copies omit new config | Use Favorites.getColumns() and test both paths. |
| Old docs describe removed overlay architecture | Update the stale files as part of this change. |

## Completion criteria

- One CollectionInfo-owned child list and smartRule field.
- FolderInfo/GroupInfo remain functional adapters with unchanged current behavior.
- Collection config is stored in Favorites and survives fresh DB creation, upgrade, downgrade, grid copy, backup, and restore.
- No central workflow or unrelated repository changes.

## Results review — 2026-12-24

- Merged PR #45 into `16-dev` (merge commit `a26072f87e08cfe6ea4fc40b802259aabfbc27b9`).
- No unrelated repositories or centralized workflows were changed.
- Next Phase 1 backlog item is transactional Folder ↔ Area conversion, governed by [transactional-collection-conversion.md](../docs/lunchheir/transactional-collection-conversion.md). It needs its own implementation plan and tests before runtime changes.

# Next backlog item: transactional, reversible Folder ↔ Area conversion

**Governing contract:** `docs/lunchheir/transactional-collection-conversion.md`.
**Scope:** Implement both conversion directions as one atomic item. Keep unsupported content refusal; do not broaden the supported child matrix.

## Required implementation

- [x] Replace GroupPromotion's insert-new-parent/move-children/delete-old-parent flow with an update of the existing Favorites parent row. Parent ID and every child ID/container identity remain unchanged.
- [x] Add a versioned collection-config envelope that retains Folder configuration and Area span/configuration across repeated conversions. Unknown versions are refused.
- [x] Preflight against current model state on MODEL_EXECUTOR: source type, desktop placement, child type, unique IDs, ranks, profile IDs, and target placement/capacity.
- [x] Revalidate the parent and exact ordered child identity set inside the SQLite transaction to reject stale plans.
- [x] Folder → Area: update parent itemType/span/config; retain title, smartRule, options, screen/cell, and child IDs; update child rank/local coordinates.
- [x] Area → Folder: update the same parent row to ITEM_TYPE_FOLDER and 1×1; preserve Area span/config in metadata; recompute Folder-local coordinates without changing child IDs or order.
- [x] Require exactly one affected row for parent and each child; any failure rolls back all writes.
- [x] Reload the launcher model only after commit; repeated requests for the current presentation are idempotent no-ops.
- [x] Expose reverse conversion through the Group's native long-press/pre-drag surface.
- [x] Keep Group's supported content limited to WorkspaceItemInfo; refuse AppPairInfo, nested FolderInfo, widgets, and unknown types without mutation.

## Required tests

- [x] Pure/preflight tests: supported content, unsupported content, invalid placement, capacity, duplicate IDs, stale source, and unknown config version.
- [x] SQLite success tests: stable parent ID, stable child IDs/profile IDs, smartRule/title/options preservation, canonical rank, local coordinates.
- [x] Round-trip Folder → Area → Folder → Area preserves identity, order, and both presentation configs.
- [x] Failure injection after parent update, each child update, post-write invariant corruption, and deferred-FK commit failure leaves all rows unchanged.
- [x] Repeated conversion requests are idempotent and never create duplicate parent rows.
- [x] Model reload reconstructs the correct concrete type and persisted span/config in the promotion/reverse-conversion integration tests.

## Execution order

2. Implement config envelope and pure conversion plan.
3. Implement transactional apply with DB revalidation and checked update counts.
4. Wire both UI directions and remove the old destructive replacement path.
5. Add focused unit/instrumentation tests and update docs.

## Explicit exclusions

- Depth-four nested collection support and cycle-safe recursive conversion.
- Widgets and Web/PWA.
- Profile-aware smart-rule exclusions.
- Smart fill lifecycle/rank persistence outside conversion.
- Central workflows, release automation, or other repositories.

## Results review — reversible conversion

- PR #47 merged into `16-dev`. Parent and child identities are retained; Folder ↔ Area changes are transactional.
- Device-level touch/drag/reflow testing remains outstanding.

# Next backlog item: safe nested Folder graph and orphan recovery

**Status:** Implemented and merged in PRs #52–#54; post-merge Spotless correction merged in PR #56. Area nesting remains unsupported until the Area renderer supports nested children.
**Scope:** Folder → Folder nesting up to four levels; safe loader recovery for malformed/orphaned nested rows. Do not flatten or delete child collections.

## Required implementation

- [x] Replace the one-level-only FolderInfo.canNest rule with a graph-aware FolderNesting validator.
- [x] Define root depth as 1 and enforce a maximum Folder depth of 4.
- [x] Reject self-nesting, ancestor/descendant cycles, existing cycles, duplicate child IDs, duplicate ranks, missing parent rows, and unsupported parent/child type combinations.
- [x] Revalidate the current parent/child graph on MODEL_EXECUTOR immediately before moving; do not trust the stale objects captured by the dialog.
- [x] Keep Folder nesting restricted to FolderInfo parents. GroupInfo and AppPairInfo accept WorkspaceItemInfo only.
- [x] Make FolderInfo, GroupInfo, and AppPairInfo add operations idempotent by child ID so loader replay cannot duplicate a child reference.
- [x] On model load, scan persisted nested rows and identify missing parents, invalid parent types, cycles, and depth overflow.
- [x] Recover invalid/orphaned rows by moving the smallest invalid subtree root to a free desktop cell, preserving its own child rows and IDs. If a row cannot be safely placed, leave its database row intact and log the recovery failure.
- [x] Apply recovery and remaining-child rank compaction in one SQLite transaction; mutate in-memory collections only after commit.
- [x] If a malformed row could not be instantiated during the current load, schedule a model reload after the current loader task so the repaired row becomes visible.
- [x] Keep Folder → Area conversion refusing nested folders until Area has a native nested-child renderer.

## Required tests

- [x] Pure graph tests for depths 1–4 accepted and depth 5 rejected.
- [x] Self-cycle, two-node cycle, longer cycle, missing parent, wrong parent type, and duplicate child ID tests.
- [x] Moving a nested subtree between valid parents preserves its children and does not exceed depth 4.
- [x] Revalidation rejects a stale move after either parent or child changes.
- [x] Loader recovery reparents orphan/cyclic/depth-overflow roots without deleting rows or changing descendant IDs/containers.
- [x] Recovery compacts remaining child ranks transactionally and rolls back on injected write failure.
- [x] Recovered rows appear after model reload; valid nested Folder trees remain unchanged.
- [x] Folder → Area continues to refuse nested Folder children without DB mutation.

## Execution order

2. Implement a pure graph validator and use it for parent selection and move-time revalidation.
3. Add duplicate-by-ID guards to collection add methods.
4. Implement transactional persisted-row validation/recovery and rank compaction.
5. Wire recovery into WorkspaceItemProcessor.finalizeData and schedule a follow-up load only when a repaired row was not materialized in memory.
6. Add pure/SQLite tests, update the conversion and nesting documentation, then create and merge the PR once GitHub reports it mergeable.

## Explicit exclusions

- Nested Group/Area children or Folder ↔ Area conversion of nested trees.
- Widgets/Web/PWA migration.
- Automatic deletion of malformed or orphaned rows.
- Central workflows, release automation, or other repositories.

## Results review — bounded Folder nesting and recovery

- PR #52 introduced bounded Folder nesting, graph validation, and transactional malformed-row recovery.
- PR #53 added duplicate-rank validation/repair and rank recovery hardening.
- PR #54 added stale-child-subtree revalidation coverage, complementing stale-parent coverage.
- The pure and SQLite test cases listed above exist in the test sources. Device-level interaction testing remains outstanding; no device test is claimed.

# Next backlog item: profile-aware smart-rule exclusions

**Status:** Implemented and merged in PR #57. CI verification is tracked separately.
**Problem:** SmartRule currently stores exclusions by package name only. The launcher already distinguishes installed app identity by package plus Android profile, so dragging an app out of one profile currently excludes the same package from every profile.
**Scope:** Make newly created exclusions profile-specific without changing the behavior of legacy package-wide exclusions. Keep this item limited to the existing Folder drag-out removal surface; Area child removal/editing is a separate UI-parity item.

## Required implementation

- [x] Add a stable profile identity to AppFacts using UserCache's user serial number; do not serialize transient UserHandle identifiers.
- [x] Add profile-scoped excluded app identities to SmartRule JSON while continuing to read and honor the legacy `excluded` package-name array.
- [x] Add a profile-aware exclusion API and make SmartRule.accepts check both legacy global and profile-scoped exclusions.
- [x] Update install-time and manual-fill AppFacts creation to include the correct profile serial.
- [x] Update Folder drag-out handling to exclude only the dragged package/profile pair.
- [x] Update manual learning so re-adding an app lifts only that profile's scoped exclusion while retaining legacy global-exclusion compatibility.
- [x] Preserve unknown/legacy JSON behavior and avoid a database schema change; smartRule remains stored in Favorites.

## Required tests

- [x] Same package excluded in profile A remains eligible in profile B.
- [x] Same package remains excluded in profile A after JSON round-trip.
- [x] Legacy package-only exclusions continue to exclude that package across profiles.
- [x] Re-adding an app removes only its matching profile exclusion.
- [x] Existing category/matcher exclusions and old JSON without profile keys still round-trip unchanged.
- [x] Drag-out integration uses the dragged item's profile serial, not the launcher process profile.

## Execution order

1. Add profile identity to AppFacts and a backward-compatible JSON field to SmartRule.
2. Thread UserCache serials through install-time and manual-fill candidate creation.
3. Update Folder drag-out to persist the dragged app's package/profile identity.
4. Add pure rule and JSON regression tests plus a focused drag-out helper test if the existing UI path can be isolated cleanly.

## Explicit exclusions

- Area child removal/editing and Area exclusion UI.
- SmartFolders periodic refresh lifecycle, category/title inference, and cloud/LLM suggestions.
- Widgets/Web/PWA and migration work.
- Central workflows or any repository other than `HereLiesAz/lunchheir`.

## Results review — profile-aware smart-rule exclusions

- PR #57 merged the profile-scoped exclusion format and drag-out wiring into `16-dev`.
- Legacy package-only exclusions remain global and continue to be read from the existing `excluded` JSON array. New drag-outs persist package plus UserCache serial in `excludedIdentities`.
- Install-time candidates and manual learning now carry profile serials; re-adding one profile's app lifts only that profile-scoped exclusion.
- Pure rule tests cover cross-profile behavior, JSON compatibility, and exclusion lifting. No Favorites schema change was required.

# Next backlog item: refresh smart Folders when opened

**Roadmap phase:** 3 — Smart population.

## Required implementation

- [x] Generalize SmartFolderFiller to refresh one CollectionInfo presentation (Folder or Area) using current installed app/profile facts.
- [x] Keep the refresh additive: never remove existing children; respect global and profile-scoped exclusions; deduplicate by package/profile identity.
- [x] Respect Group/Area span capacity and preserve canonical child rank/local coordinates.
- [x] Enqueue the refresh on MODEL_EXECUTOR when a Folder is opened; do not block the folder-opening animation on LauncherApps or Flowerpot queries.
- [x] Skip collections without a valid SmartRule and avoid creating duplicate children when open is triggered repeatedly.
- [x] Ensure newly added items become visible in an already-open Folder through the existing collection/model binding path.
- [x] Update docs to distinguish open-triggered refresh from install-time filing and manual population.

## Required tests

- [x] Refresh adds matching apps that are not already present.
- [x] Refresh does not add a package/profile identity already present.
- [x] Profile-specific and legacy global exclusions are honored.
- [x] Refresh never removes manually existing children.
- [x] Area capacity prevents overfilling while Folder refresh remains unbounded by Area span.
- [x] Opening a Folder schedules model-thread work rather than querying LauncherApps on the UI thread.

## Execution order

2. Extract a single-collection refresh path and preserve the existing install/manual-fill APIs.
3. Add the Folder-open trigger through LauncherModel.enqueueModelUpdateTask.

## Explicit exclusions

- Refresh after launching another app.
- Six-hour periodic refresh scheduling.
- SmartFolders category/title inference and optional cloud/LLM refinement.
- Area child editor/removal UI.
- Widgets/Web/PWA and migration.
- Central workflows or any repository other than `HereLiesAz/lunchheir`.

## Results review — profile-aware smart-rule exclusions

- PR #57 merged profile-scoped exclusions and Folder drag-out wiring into `16-dev`.
- Legacy package-only exclusions remain global and continue to be read from the existing `excluded` JSON array. New drag-outs persist package plus UserCache serial in `excludedIdentities`.
- Install-time candidates and manual learning now carry profile serials; re-adding one profile's app lifts only that profile-scoped exclusion.
- Pure rule tests cover cross-profile behavior, JSON compatibility, and exclusion lifting. No Favorites schema change was required.

## Results review — refresh smart Folders when opened

- SmartFolderFiller now has a shared Folder/Area refresh path. It uses package/profile identity, honors exclusions, and respects Area capacity.
- Added candidate-selection and Area-capacity tests. The refresh path is additive and does not delete existing contents.
- Implementation is on `impl/smart-fill-open-refresh`; PR creation and CI verification remain.

## Results review — refresh smart Folders when opened

- PR #61 merged the open-triggered refresh into `16-dev`.
- SmartFolderFiller now has a shared Folder/Area refresh path. It uses package/profile identity, honors exclusions, respects Area capacity, and never removes existing children.

# Next backlog item: refresh all smart collections after app use

**Status:** Implemented and merged in PR #62. CI follow-up is tracked separately.
**Roadmap phase:** 3 — Smart population.

## Required implementation

- [x] Add a model-thread refresh that snapshots all FolderInfo and GroupInfo collections from BgDataModel and evaluates each against one installed-app/profile inventory.
- [x] Keep refresh additive, honor profile-scoped and legacy global exclusions, deduplicate by package/profile identity, and respect Area capacity.
- [x] Trigger the refresh from the successful app-launch RunnableList callback, so it runs when the user returns to Lunch Heir; skip non-app workspace items and failed launches.
- [x] Ensure refresh is queued through LauncherModel and never blocks activity launch or the UI thread.
- [x] Preserve current collection order/ranks and avoid duplicate writes when no new matching apps exist.
- [x] Add tests for refreshing multiple collections from one inventory, app-type trigger filtering, exclusions, and Area capacity.
- [x] Update docs to distinguish Folder-open refresh, post-launch refresh, install-time filing, and manual population.

## Execution order

1. Add SmartFolderFiller.refreshSmartCollections with one installed-app snapshot shared across all collections.
2. Add a narrow app-item predicate for application, deep-shortcut, and legacy-shortcut launches.
3. Enqueue the refresh from the activity-return callback in Launcher.startActivitySafely.
4. Add focused tests for candidate selection and app-trigger filtering.

## Explicit exclusions

- Six-hour periodic refresh scheduling.
- SmartFolders category/title inference and optional cloud/LLM refinement.
- Area child editor/removal UI.
- Widgets/Web/PWA and migration.
- Central workflows or any repository other than `HereLiesAz/lunchheir`.

## Results review — post-launch smart collection refresh

- SmartFolderFiller now snapshots all smart Folder and Area objects from BgDataModel, computes installed app/profile facts once, and reuses that inventory for each collection.
- The refresh remains additive, honors both exclusion formats, deduplicates by package/profile identity, and respects Area capacity.
- Launcher.startActivitySafely attaches the refresh to the successful app launch's RunnableList. It executes when the user returns to Lunch Heir and queues work through LauncherModel; non-app item types are excluded.
- Added app-type trigger tests. Existing candidate-selection, exclusion, and capacity tests cover the shared refresh logic.
- Implementation is on `impl/smart-fill-after-launch`; PR creation and CI verification remain. No device-level lifecycle test is claimed.

## Results review — post-launch smart collection refresh

- PR #62 merged the post-launch refresh into `16-dev`.
- SmartFolderFiller snapshots all smart Folder and Area collections, computes installed app/profile facts once, and reuses that inventory across collections.
- Launcher.startActivitySafely attaches refresh to the successful app launch's RunnableList; the refresh runs when the user returns to Lunch Heir and is queued through LauncherModel.
- Added tests for one inventory evaluated against multiple rules and for app-item trigger filtering. Existing tests cover exclusions and Area capacity.
- PR #61's Spotless-only capacity predicate issue was fixed forward in PR #63.

# Next backlog item: six-hour periodic smart collection refresh

**Status:** Implemented and merged in PR #66; post-merge Spotless correction merged in PR #67.
**Roadmap phase:** 3 — Smart population.

## Required implementation

- [x] Schedule unique periodic work every six hours from the main app process after WorkManager initialization; use KEEP so app launches do not reset the cadence.
- [x] Worker refreshes all smart Folders and Areas through LauncherModel when the model is loaded and waits for completion before returning success.
- [x] If the model is not loaded, persist a pending marker and return success; consume the marker from Launcher.bindComplete after the model has loaded.
- [x] If the queued task is dropped, times out, or throws, retain the pending marker and return retry where appropriate.
- [x] Keep refresh additive, profile-aware, capacity-aware, and based on one installed-app inventory snapshot.
- [x] Add tests for pending-marker lifecycle, model-not-loaded deferral, six-hour interval/unique scheduling contract, and worker completion/error behavior where test seams allow.
- [x] Document that WorkManager timing is inexact and may be deferred by Android battery/background restrictions.

## Execution order

1. Add SmartFolderRefreshManager with a unique periodic request and persisted pending marker.
2. Add a CoroutineWorker that queues the shared refresh model task and awaits its completion with a bounded timeout.
3. Schedule the periodic work from LawnchairApp after WorkManager initialization.
4. Consume pending refresh from Launcher.bindComplete, only after the model is loaded.

## Explicit exclusions

- Content/usage-based category or title inference and optional cloud/LLM refinement.
- Area child editor/removal UI.
- Widgets/Web/PWA and migration.
- Central workflows or any repository other than `HereLiesAz/lunchheir`.

## Results review — six-hour periodic smart collection refresh

- Added a unique six-hour WorkManager periodic request with ExistingPeriodicWorkPolicy.KEEP, scheduled only in the main app process after explicit WorkManager initialization.
- The worker queues the shared all-collection refresh on LauncherModel and waits up to 90 seconds for completion. Errors/timeouts return retry and preserve the pending marker.
- If the model is not loaded, the worker records a pending marker and exits successfully. Launcher.bindComplete queues that refresh after the next successful model bind; the marker is cleared only after the model task succeeds.
- The worker requires no network and performs LauncherApps/Flowerpot work on MODEL_EXECUTOR. Documentation records WorkManager's inexact timing and Android background restrictions.
- Added unit tests for the six-hour interval and model-not-loaded deferral. Pending marker/worker completion paths have source-level verification; no device-level background execution test is claimed.
- PR #66 merged the six-hour WorkManager refresh into `16-dev`. PR #67 fixed the post-merge Spotless formatting failure in `SmartFolderRefreshManager.kt`.

## Results review — periodic smart collection refresh follow-up

- PR #66 merged the six-hour WorkManager schedule, durable pending marker, bounded worker wait, and deferred refresh after Launcher.bindComplete.
- PR #67 applied the exact formatter changes and merged into `16-dev`. Verification for the formatting-only fix is tracked separately.
- The next phase-2 gap remains Area child editing/removal and the broader collection move/reorder experience. No device-level interaction test is claimed.

# Superseded backlog item: Area child removal and profile-aware exclusions

**Status:** Implemented through Lawnchair's native Area child drag/removal lifecycle. A separate Edit Area workflow is explicitly out of scope.
**Roadmap phase:** Native Area foundation.
**Scope:** Removing a child from an Area uses the existing Lawnchair child drag/removal interaction. Smart Areas persist a profile-scoped exclusion after the removal commits. Preserve the Area and every remaining child identity.

## Implemented

- [x] Child long-press starts Lawnchair's native drag lifecycle; cancellation restores the child at its original rank.
- [x] Successful child extraction removes the child from the Area and compacts remaining ranks/local coordinates transactionally.
- [x] Persist profile-aware smart-fill exclusions for explicitly removed app children.
- [x] Keep the Area parent ID and all remaining child IDs/profile identities.
- [x] Reconcile the rendered GroupView only after the persistence transaction commits.

## Remaining verification

## Explicit exclusions

- No separate Edit Area workflow or parallel child editor.
- App picking, batch add, resize, nested collections, widgets, and backup interoperability are tracked in the active collection-unification plan.
- Central workflows, release automation, or any repository other than `HereLiesAz/lunchheir`.

# Current active plan: native Area/Folder collection unification

**Status:** Area/Folder unification, hosted Folder widgets, collection widget restore, and Area widget backup interoperability are implemented and merged in PRs #69, #89, and #90. Automated verification and device lifecycle checks remain outstanding.
**Governing design:** `docs/lunchheir/native-collection-unification.md`.
**Interaction constraint:** use Lawnchair's existing Workspace/Folder drag, click, long-press, and menu conventions. No parallel gesture engine and no separate Edit Area workflow.

## Implemented in the draft branch

- [x] Area overflow is a clipped, vertically scrollable viewport; regression tests cover overflow and no-overflow bounds.
- [x] Area child long-press starts Lawnchair's native drag lifecycle; cancellation restores the child.
- [x] Native Workspace hover/drop routing recognizes Areas and existing app/folder children.
- [x] FolderInfo children render as native FolderIcon views inside Areas; nested Folder identity and contents are retained.
- [x] LauncherAppWidgetInfo is supported by GroupInfo, LoaderCursor, FolderNestingRules, ModelWriter, and span-aware GroupView layout.
- [x] Widget-picker drops route into Areas, configured widgets persist in the Area's local grid, and existing widgets can drag into/out of Areas.
- [x] Workspace lifecycle scans include Area children for widget lookup, drop-target cleanup, and package/removal handling.
- [x] Invalid persisted widget spans are recovered to desktop without replacing the Favorites row ID.
- [x] Focused tests cover widget acceptance/layout and nested-widget recovery.

## Remaining implementation gates

- [x] Complete cross-container atomicity for Area ↔ native Folder moves. Both directions use one SQLite transaction; native Folder ordering remains rank-based.
- [x] Add failure-injection and reload coverage to Area ↔ native Folder moves, including late-failure rollback for both directions.

- [x] Reuse Lawnchair's native AppWidgetResizeFrame for Area widgets, with span-aware collision handling, movable resize origins, persisted local geometry, and safe handling when a provider is unavailable.
- [x] Preserve nested native Folder children inside floating Folders through FolderPagedView pagination and native open/close behavior.
- [x] Implement hosted widgets inside native floating Folders with span-aware page packing, widget configuration, drag, resize, and host lifecycle.
- [x] Keep Folder and Area long-press menus on Lawnchair's OptionsPopupView interaction model. Preserve Folder Cover Mode and conversion; expose Auto Add Apps and profile-aware Uninstall Contents on both presentations.
- [x] Implement reversible Lawnchair backup export/import for Areas whose children are native-Folder-compatible: export Area rows as ordinary Folder rows and preserve Area identity, smart rules, configuration, IDs, profiles, children, and workspace footprint through a versioned sidecar.
- [x] Extend backup interoperability to Areas containing hosted widgets. Export validates Area-local placement; widget IDs, providers, profiles, spans, options, and restore flags remain unchanged in child rows across sidecar export/import.

## Results review — hosted Folder widgets merged

- PR #89 merged into `16-dev` as `aea5ac58b1ad3a134f688870bfbf463407806733`.
- The merge triggered Lunch Heir CI run #370 and Android GitHub Release run #77. The Android release workflow succeeded. CI run #370 failed compilation on six Folder-widget integration errors; PR #90 fixed those errors. Device interaction remains unverified.
- Automated review services did not provide code feedback: Sourcery exhausted its monthly open-source review allowance until 1 January 2027, and Codex code review hit its usage limit.

## Results review — hosted widgets in native Folders

- FolderInfo now accepts persisted hosted widgets; deferred widget-picker request objects remain configuration metadata and are never persisted as children.
- Open-Folder widget drops use Launcher’s two-stage bind/configuration flow and commit the resulting LauncherAppWidgetInfo into the owning Folder, including nested open Folders.
- FolderPagedView inflates widgets through ItemInflater/LauncherWidgetHolder and uses a span-aware page packer. Widget resize uses the native AppWidgetResizeFrame with a Folder-specific collision/persistence path; page membership and rank handling account for multi-cell children, and iteration visits each spanning view once.
- Newly added widgets receive native resize handles when the Folder is open or next opened, including widgets dropped onto a closed Folder icon.
- Folder icon previews exclude hosted widgets, and single-widget Folders are retained rather than collapsed into a Workspace widget.
- Regression coverage includes Folder widget acceptance and pure page-packing cases for collisions, preserved origins, and page overflow. Automated build/test and device interaction results are not yet verified.

## Results review — 2026-12-24

- Area scrolling and native child drag/drop/reorder paths are implemented but not yet device-verified.
- Area widget model, loader, span-aware layout, picker insertion/configuration, native drag-in/out, removal, and native resize frames are implemented.
- PR #69, #89, #90, #91, and #92 are merged. Hosted Folder widgets use native Folder pages and resize behavior; collection widgets survive loader recovery; Area widget backup interoperability is implemented. Final GitHub verification and device checks remain pending.

## Results review — atomic Area moves and extraction (2026-12-24)

- Added one ModelWriter transaction for Area-to-Area moves. It writes both source and target child rows, updates both in-memory parents only after commit, and publishes both parent callbacks together.
- Added one ModelWriter transaction for Area-to-workspace/hotseat extraction. It writes the destination coordinates and compacts source ranks together; the smart-fill exclusion callback runs only after commit.
- Shortcut-provider drops retain Lawnchair's configuration activity flow and commit the configured shortcut into the Area's ordered child transaction.

# Follow-up: resolve remaining recent pull-request review findings

**Status:** Implemented on fix/review-followups-current-2026-12-24; automated verification and review-thread closure pending.
**Source findings:** PR #15 (two Folder extraction findings), PR #16 (updater asset variant selection), and PR #19 (GitHub installer permission).

## Required corrections

- [x] Select updater APKs by the installed application channel and build type, using the repository's generated asset naming contract.
- [x] Gate the updater to supported GitHub and nightly application IDs; do not expose it for Play builds.
- [x] Add REQUEST_INSTALL_PACKAGES to the GitHub source-set manifest, where the updater UI is enabled.
- [x] Resolve the first visible Workspace screen from Workspace.getScreenOrder(), not hard-coded screen ID zero.
- [x] Use that same first screen for occupancy calculation and the database move.
- [x] Mirror LoaderCursor's Smartspace reservation when Smartspace is enabled and widget overlap is disabled.
- [x] Add tests for channel/build type matching, unsupported channels, reordered screen IDs, full first pages, and Smartspace-reserved cells.
- [x] Update Groups documentation and engineering lessons.

## Verification

## Results review

Implementation is committed to the current-base follow-up branch. No test, formatting, or build success is claimed until GitHub Actions completes.

## Results review — atomic Area ↔ native Folder moves (2026-12-24)

- Generalized ModelWriter's cross-parent transaction to accept Area and native Folder parents while validating each parent's child-type contract.
- Folder children persist native ordered ranks; FolderPagedView/FolderGridOrganizer remain responsible for page and cell presentation. Area children retain span-aware local grid placement.
- Wired Area → Folder and Folder → Area child drops through the same atomic transaction used for Area → Area moves. Source views suppress their second persistence pass; smart-rule exclusions are applied after commit.
- Added success/reload tests in both directions and late target-row failure tests proving both parents remain unchanged.

# Follow-up: shared Folder and Area auto-add menu

**Scope:** Keep the existing native Folder cover-mode action and add the same collection-level auto-add rule entry point to both native Folders and Areas.

- [x] Keep the native Folder cover-mode toggle in its long-press popup.
- [x] Add Folder → Area conversion to the Folder long-press popup.
- [x] Add Area → Folder conversion and Auto Add Apps entry to the Area long-press popup.
- [x] Generalize the shared smart-rule dialog to operate on CollectionInfo, so Areas and Folders use the same additive app picker and rule persistence.
- [x] Expose Type/category, Developer/package-prefix, app-name, Install Date, and learn-from-examples criteria for both collection presentations.
- [x] Preserve Folder-only nesting and promotion actions inside the Folder smart-rule dialog.
- [x] Add a regression test for developer package-prefix matching.
- [x] Add Uninstall Contents action to Folder and Area menus. It recursively lists installed apps across nested collections and opens each selected app's system App Info page through LauncherApps with its owning UserHandle; Android's system UI performs the actual uninstall confirmation.

## Results review

- Shared auto-add rules are now exposed from both Folder and Area long-press popups, using CollectionInfo as the common model.
- Folder-specific nesting and conversion actions remain conditional on FolderInfo.

## Results review — shared Folder and Area auto-add menus

- PR #78 merged into `16-dev` at `09e1958179013fa3e19512f01cffe0a5db8a185a`.
- Both presentations now expose shared Auto Add Apps rules, including Type/category, Developer/package prefix, app name, Install Date, and learn-from-examples. Folder cover mode and conversion actions remain available.
- The PR description explicitly records GitHub Actions verification as pending. No formatting, build, test, or device pass is claimed.
- Uninstall Contents and a complete inventory of native Folder menu actions remain unfinished.

## Post-merge verification correction — PR #78

## Results review — profile-aware collection app removal

- PR #80 merged into `16-dev` at `cb8c7718c4a9fb7c84a65bd1b1449bcd2d2c026e`.
- Folder and Area long-press menus now expose Uninstall Contents while retaining their existing actions.
- The picker traverses nested collections, deduplicates by package/profile, and opens the selected app's system App Info page using LauncherApps and the item's UserHandle. The user confirms uninstall in Android Settings; the launcher does not silently remove packages or attempt privileged PackageInstaller calls.
- Automated verification and device-level profile checks remain pending.


## Follow-up — collection widget restore and backup interoperability

**Status:** Merged in PR #90; callback compatibility correction merged in PR #91 and Spotless correction merged in PR #92. GitHub verification and device lifecycle checks pending.

- [x] Load hosted widgets whose parent is a native Folder or Area instead of deleting every non-workspace widget row.
- [x] Extend Folder nesting validation to accept hosted widgets in native Folders and validate their page spans.
- [x] Recover orphaned or oversized collection widgets to free desktop cells while preserving row IDs, widget IDs, providers, profiles, spans, and restore flags.
- [x] Export supported Area widgets as native Folder children while rejecting unsupported child types and invalid Area-local widget placement.
- [x] Add regression coverage for Folder widget row acceptance, span-bound recovery, and backup round-trips of appWidgetId, provider, profile, spans, restore flags, and options.
- [ ] Verify CI, Android restore on-device, widget host ID remapping, and missing-provider behavior.


## Results review — collection widget restore and Area backup interoperability (2026-12-24)

- PR #90 merged the loader, nesting-recovery, backup-transform, and regression-test changes into `16-dev`.
- `WorkspaceItemProcessor.processWidget` no longer deletes every widget whose container is not desktop/hotseat. Valid Folder/Area children load into their collection; invalid parents or spans are moved to free desktop cells without changing widget IDs, provider components, profiles, spans, or restore flags.
- Area backup export now accepts hosted and custom widget children after validating their Area-local horizontal placement. The child rows remain untouched; the versioned sidecar restores the Area parent type and footprint. Tests assert appWidgetId, provider, profile, spans, restore flags, and options across export and restore.
- PR #89's first CI run exposed six compile errors; PR #90 fixed them. PR #90's first verification run stopped on Spotless formatting; PR #91 preserved the recovery test callback signature and PR #92 applied the required formatting.
- Final verification run #51641133988 is still in progress. No passing build/test result or device-level widget lifecycle result is claimed.
