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

**Verification:** Fresh schema, schema 33 → 34, schema 34 → 33, and grid-copy tests. Verify existing Favorites rows, IDs, smartRule, item types, profiles, ranks, and positions survive.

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

- [ ] Run Kotlin/Java formatting checks.
- [ ] Run targeted CollectionContentsTest, DatabaseHelperTest, LauncherDbUtilsTest, and new LawnchairBackup round-trip tests.
- [ ] Run the repository's full Lunch Heir CI/debug build.
- [x] Inspect the complete diff against the starting base; 20 expected source, test, and documentation files only.
- [x] Merge PR #45 immediately after GitHub reported it mergeable. Merge commit: a26072f87e08cfe6ea4fc40b802259aabfbc27b9.
- [ ] Report CI status separately and fix any post-merge failures in a follow-up PR.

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
- All targeted tests and CI results are reported truthfully.
- No central workflow or unrelated repository changes.


## Results review — 2026-12-24

- Merged PR #45 into `16-dev` (merge commit `a26072f87e08cfe6ea4fc40b802259aabfbc27b9`).
- PR #45's Lunch Heir CI run `51576114926` failed during `:compileLawnWithQuickstepGithubDebugKotlin`: `PredictedContainerInfo.getContents(): List<ItemInfo>` was incompatible with the new base `ArrayList<ItemInfo>` return type.
- Fixed forward in PR #46, merged as `95dfe9f2ed58e4989a971c02d0f31dc72ccede79`. The base API now returns `List<ItemInfo>`, with mutable ArrayList overrides on FolderInfo/GroupInfo and a shared sort API. PR #46 CI run `51577581471` is still in progress.
- No unrelated repositories or centralized workflows were changed.
- Next Phase 1 backlog item is transactional Folder ↔ Area conversion, governed by [transactional-collection-conversion.md](../docs/lunchheir/transactional-collection-conversion.md). It needs its own implementation plan and tests before runtime changes.


# Next backlog item: transactional, reversible Folder ↔ Area conversion

**Status:** Implemented and merged in PR #47; CI run 51578513119 is pending. PR #45's compile regression was fixed forward in PR #46.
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
- [ ] UI/device tests cover reverse conversion entry point and workspace reflow.

## Execution order

1. Inspect current GroupPromotion, model transaction APIs, FolderGridOrganizer, GroupView binding, and Folder/Group long-press surfaces.
2. Implement config envelope and pure conversion plan.
3. Implement transactional apply with DB revalidation and checked update counts.
4. Wire both UI directions and remove the old destructive replacement path.
5. Add focused unit/instrumentation tests and update docs.
6. Create PR, inspect complete diff, merge immediately once GitHub reports it mergeable, and report CI separately. Fix any post-merge failures forward.

## Explicit exclusions

- Depth-four nested collection support and cycle-safe recursive conversion.
- Widgets and Web/PWA.
- Profile-aware smart-rule exclusions.
- Smart fill lifecycle/rank persistence outside conversion.
- Central workflows, release automation, or other repositories.


## Results review — reversible conversion

- PR #47 merged into `16-dev`. Parent and child identities are retained; Folder ↔ Area changes are transactional.
- CI run `51578513119` is pending. No build/test success is claimed until the run completes.
- PR #46 compatibility fix CI run `51577581471` failed because AppPairInfo.shouldReportDisabled(Context) was inadvertently dropped during the class refactor. Restored in PR #49; CI run `51579800132` is in progress.
- PR #47 CI run `51578513119` failed only on Spotless formatting. Formatting fix merged in PR #48; CI run `51579629041` is in progress.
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

1. Inspect WorkspaceItemProcessor load order, LoaderCursor pending collections, FolderInfo.add, ModelWriter move semantics, and screen occupancy.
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
- PR #56 fixed the post-merge Spotless failures in CollectionConversion, FolderNestingRecovery, and FolderNestingRules. It was merged; CI run 51588400288 and the resulting 16-dev run 51588424993 were still running at the time this review was written.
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
5. Run targeted tests and CI, inspect the complete diff, open the PR, and merge as soon as GitHub reports it mergeable. Report CI separately.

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
- PR #57 CI run 51588985288 was still in progress at the time of this review. A separate pre-existing Spotless failure in FolderNestingRules was fixed forward in PR #58; its CI is tracked separately.


# Next backlog item: refresh smart Folders when opened

**Status:** Implemented and merged in PR #61. CI run 51590106124 is in progress.
**Roadmap phase:** 3 — Smart population.
**Scope:** When a user opens a smart Folder, refresh it additively from current installed apps. Do not run inventory queries on the UI thread. Keep app-launch and six-hour periodic refresh as separate follow-up items.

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

1. Inspect FolderInfo listener/model binding behavior and ModelWriter's model-thread contract.
2. Extract a single-collection refresh path and preserve the existing install/manual-fill APIs.
3. Add the Folder-open trigger through LauncherModel.enqueueModelUpdateTask.
4. Add focused pure/model tests and verify repeated-open idempotence.
5. Update documentation, run CI, inspect the complete diff, open the PR, and merge once GitHub reports it mergeable. Report CI separately.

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
- PR #57 CI run 51588985288 was still running when the next backlog item began. A pre-existing Spotless failure in FolderNestingRules was fixed forward in PR #58; verification is tracked separately.


## Results review — refresh smart Folders when opened

- SmartFolderFiller now has a shared Folder/Area refresh path. It uses package/profile identity, honors exclusions, and respects Area capacity.
- Folder.animateOpen queues refresh through LauncherModel.enqueueModelUpdateTask. Installed-app and Flowerpot queries run on MODEL_EXECUTOR; the open Folder is rebound only after additions complete and only if it is still open and not dragging.
- Added candidate-selection and Area-capacity tests. The refresh path is additive and does not delete existing contents.
- Implementation is on `impl/smart-fill-open-refresh`; PR creation and CI verification remain.


## Results review — refresh smart Folders when opened

- PR #61 merged the open-triggered refresh into `16-dev`.
- SmartFolderFiller now has a shared Folder/Area refresh path. It uses package/profile identity, honors exclusions, respects Area capacity, and never removes existing children.
- Folder.animateOpen enqueues refresh through LauncherModel on MODEL_EXECUTOR. Inventory queries run off the UI thread; the open Folder is rebound only after additions complete and only if it remains open and is not dragging.
- Added tests for existing-identity filtering, profile exclusions, and Area capacity. CI run 51590106124 was still running when the next item began; no device-level UI test is claimed.


# Next backlog item: refresh all smart collections after app use

**Status:** Implemented and merged in PR #62. CI follow-up is tracked separately.
**Roadmap phase:** 3 — Smart population.
**Scope:** After a successful app launch returns to Lunch Heir, refresh every smart Folder and Area from one installed-app inventory snapshot. Do not run inventory queries on the UI thread. Six-hour periodic refresh remains a separate item.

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
5. Update docs, run CI, inspect the full diff, open the PR, and merge as soon as GitHub reports it mergeable. Report CI separately.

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
- PR #62 CI run 51590830272 failed before project configuration because Gradle could not resolve the published KSP plugin marker from the configured plugin repositories. PR #64 added Maven Central explicitly to pluginManagement. CI verification after that fix is pending.
- PR #61's Spotless-only capacity predicate issue was fixed forward in PR #63.


# Next backlog item: six-hour periodic smart collection refresh

**Status:** Implemented and merged in PR #66; post-merge Spotless correction merged in PR #67.
**Roadmap phase:** 3 — Smart population.
**Scope:** Schedule a six-hour WorkManager refresh. When the launcher model is not loaded, persist a pending-refresh marker and run it after the next successful model bind. Never treat a dropped model task as a successful refresh.

## Required implementation

- [x] Schedule unique periodic work every six hours from the main app process after WorkManager initialization; use KEEP so app launches do not reset the cadence.
- [x] Worker refreshes all smart Folders and Areas through LauncherModel when the model is loaded and waits for completion before returning success.
- [x] If the model is not loaded, persist a pending marker and return success; consume the marker from Launcher.bindComplete after the model has loaded.
- [x] If the queued task is dropped, times out, or throws, retain the pending marker and return retry where appropriate.
- [x] Keep refresh additive, profile-aware, capacity-aware, and based on one installed-app inventory snapshot.
- [x] Do not require network connectivity or run LauncherApps/Flowerpot inventory work on the UI thread.
- [x] Add tests for pending-marker lifecycle, model-not-loaded deferral, six-hour interval/unique scheduling contract, and worker completion/error behavior where test seams allow.
- [x] Document that WorkManager timing is inexact and may be deferred by Android battery/background restrictions.

## Execution order

1. Add SmartFolderRefreshManager with a unique periodic request and persisted pending marker.
2. Add a CoroutineWorker that queues the shared refresh model task and awaits its completion with a bounded timeout.
3. Schedule the periodic work from LawnchairApp after WorkManager initialization.
4. Consume pending refresh from Launcher.bindComplete, only after the model is loaded.
5. Add focused tests, update docs, inspect the complete diff, open the PR, and merge as soon as GitHub reports it mergeable. Report CI separately.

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
- The post-merge CI run failed only at `spotlessKotlinCheck` in `SmartFolderRefreshManager.kt`; no compile or test task ran in that attempt.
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

- [ ] Device tests for child extraction, cancellation, smart-fill exclusion, and model reload.
- [ ] Failure-injection coverage for stale child identity and database rollback is tracked in the active collection-unification plan.

## Explicit exclusions

- No separate Edit Area workflow or parallel child editor.
- App picking, batch add, resize, nested collections, widgets, and backup interoperability are tracked in the active collection-unification plan.
- Central workflows, release automation, or any repository other than `HereLiesAz/lunchheir`.

# Current active plan: native Area/Folder collection unification

**Status:** In progress on `feature/native-collection-unification`; PR #69 has been merged; draft follow-up PR #70 targets `16-dev`. Do not merge partial stages.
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

- [ ] Complete cross-container atomicity for Area ↔ native Folder moves. Both directions are wired to one SQLite transaction; native Folder ordering remains rank-based. CI and device verification are pending.
- [ ] Extend failure-injection and reload coverage to Area ↔ native Folder moves. Success/reload and late-failure rollback tests are authored for both directions; CI execution is pending.
- [ ] Verify Area scroll, drag-out, reorder, drop-in, and widget configure/restore on device.
- [ ] Implement widget resize-frame behavior inside Areas and verify widget host lifecycle across restore/provider loss.
- [ ] Complete native Folder parity for nested folders and hosted widgets without breaking FolderPagedView pagination or floating open/close.
- [ ] Unify Folder/Area long-press menus while preserving every existing Lawnchair Folder action; add conversion, Auto Add Apps criteria, and Uninstall Contents.
- [ ] Implement Lawnchair-native backup export: serialize Areas as ordinary native Folders with supported child content; verify reverse import and Lunch Heir full-fidelity restore.
- [ ] Run formatting, targeted tests, full Lunch Heir CI, and device verification. Report each result separately; pending is not passing.

## Results review — 2026-12-24

- Area scrolling and native child drag/drop/reorder paths are implemented but not yet device-verified.
- Area widget model, loader, span-aware layout, picker insertion/configuration, native drag-in/out, and removal paths are wired. Resize frames and backup/restore interoperability remain.
- PR #69 merged; follow-up PR #70 remains draft because multi-parent transaction semantics and the remaining acceptance gates are not complete.


## Results review — atomic Area moves and extraction (2026-12-24)

- Added one ModelWriter transaction for Area-to-Area moves. It writes both source and target child rows, updates both in-memory parents only after commit, and publishes both parent callbacks together.
- Added one ModelWriter transaction for Area-to-workspace/hotseat extraction. It writes the destination coordinates and compacts source ranks together; the smart-fill exclusion callback runs only after commit.
- Added persistence tests for successful Area-to-Area moves across reload, late target-row failure rolling back both parents, successful workspace extraction, and source-compaction failure rolling back the workspace move. Extraction callback assertions verify success-only notification.
- Shortcut-provider drops retain Lawnchair's configuration activity flow and commit the configured shortcut into the Area's ordered child transaction.
- PR #70 remains draft. The latest GitHub CI run is queued/pending; no passing build or test result is claimed. Area ↔ native Folder atomicity and device verification remain.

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

- [ ] Run Spotless checks.
- [ ] Run UpdateVersionsTest and GroupPlacementTest.
- [ ] Build GitHub debug and nightly debug variants; verify merged manifests contain REQUEST_INSTALL_PACKAGES only for supported updater variants.
- [ ] Inspect the complete diff against 16-dev.
- [ ] Reply to and resolve each source review thread only after the corresponding fixes are verified.
- [ ] Report CI results separately; do not mark pending checks as passed.

## Results review

Implementation is committed to the current-base follow-up branch. No test, formatting, or build success is claimed until GitHub Actions completes.


## Results review — atomic Area ↔ native Folder moves (2026-12-24)

- Generalized ModelWriter's cross-parent transaction to accept Area and native Folder parents while validating each parent's child-type contract.
- Folder children persist native ordered ranks; FolderPagedView/FolderGridOrganizer remain responsible for page and cell presentation. Area children retain span-aware local grid placement.
- Wired Area → Folder and Folder → Area child drops through the same atomic transaction used for Area → Area moves. Source views suppress their second persistence pass; smart-rule exclusions are applied after commit.
- Added success/reload tests in both directions and late target-row failure tests proving both parents remain unchanged.
- CI run `51623507445` for an earlier head failed only at `:spotlessKotlinCheck` in four existing GroupView expression-wrapping lines. Applied the exact formatter output in commit `b425196`; the latest-head verification run is pending.
- Device verification remains outstanding. No passing build, test, or device interaction result is claimed.


# Follow-up: shared Folder and Area auto-add menu

**Status:** Merged into `16-dev` in PR #78 (merge commit `09e1958179013fa3e19512f01cffe0a5db8a185a`). Automated verification and device verification were not completed at merge time.
**Scope:** Keep the existing native Folder cover-mode action and add the same collection-level auto-add rule entry point to both native Folders and Areas.

- [x] Keep the native Folder cover-mode toggle in its long-press popup.
- [x] Add Folder → Area conversion to the Folder long-press popup.
- [x] Add Area → Folder conversion and Auto Add Apps entry to the Area long-press popup.
- [x] Generalize the shared smart-rule dialog to operate on CollectionInfo, so Areas and Folders use the same additive app picker and rule persistence.
- [x] Expose Type/category, Developer/package-prefix, app-name, Install Date, and learn-from-examples criteria for both collection presentations.
- [x] Preserve Folder-only nesting and promotion actions inside the Folder smart-rule dialog.
- [x] Add a regression test for developer package-prefix matching.
- [ ] Run Spotless, targeted SmartRuleTest/SmartFolderFillerTest, and the full GitHub debug build.
- [x] Add Uninstall Contents action to Folder and Area menus. It recursively lists installed apps across nested collections and opens each selected app's system App Info page through LauncherApps with its owning UserHandle; Android's system UI performs the actual uninstall confirmation.
- [ ] Verify long-press menu behavior on device and confirm every native Folder action remains available.

## Results review

- Shared auto-add rules are now exposed from both Folder and Area long-press popups, using CollectionInfo as the common model.
- Folder-specific nesting and conversion actions remain conditional on FolderInfo.
- Install Date matching now uses each app's first-install timestamp in its own Android profile and has matching/JSON round-trip tests. Uninstall confirmation and device verification remain open. No build or device success is claimed.


## Results review — shared Folder and Area auto-add menus

- PR #78 merged into `16-dev` at `09e1958179013fa3e19512f01cffe0a5db8a185a`.
- Both presentations now expose shared Auto Add Apps rules, including Type/category, Developer/package prefix, app name, Install Date, and learn-from-examples. Folder cover mode and conversion actions remain available.
- The PR description explicitly records GitHub Actions verification as pending. No formatting, build, test, or device pass is claimed.
- Uninstall Contents and a complete inventory of native Folder menu actions remain unfinished.

## Post-merge verification correction — PR #78

- The merged head's Lunch Heir CI run `51628404752` failed at `:spotlessKotlinCheck` only. The exact violation was the line wrap of `SmartRuleDialog.current(CollectionInfo)`; the formatter's requested one-line expression was applied directly to `16-dev` in commit `6f97b9cf15632b281b46f9f28b087dd343b7b5e4`.
- The run did not reach the targeted tests or GitHub debug build. No passing verification is claimed. A new verification run for the correction has not appeared in the push-event run listing.


## Results review — profile-aware collection app removal

- PR #80 merged into `16-dev` at `cb8c7718c4a9fb7c84a65bd1b1449bcd2d2c026e`.
- Folder and Area long-press menus now expose Uninstall Contents while retaining their existing actions.
- The picker traverses nested collections, deduplicates by package/profile, and opens the selected app's system App Info page using LauncherApps and the item's UserHandle. The user confirms uninstall in Android Settings; the launcher does not silently remove packages or attempt privileged PackageInstaller calls.
- Automated verification and device-level profile checks remain pending.
