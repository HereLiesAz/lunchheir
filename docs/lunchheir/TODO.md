# Lunch Heir SmartFolders absorption — TODO

> **Implementation architecture update (2026-12-24):** The approved Area-first unified collection sequence and acceptance gates are now tracked in [native-collection-unification.md](native-collection-unification.md). That document supersedes the older phase ordering where it conflicts: implement the interactive Area surface first, then nested Folders in Areas, hosted widgets in Areas, parity in native Folders, unified menus/operations, and verified Lawnchair-native backup interoperability.

This checklist tracks the authoritative roadmap in roadmap.md. The objective is complete native SmartFolders capability inside Lunch Heir; do not build a permanent cross-app integration.

## Phase 0 — Audit and architecture
- [x] Inventory the top-level SmartFolders feature contract from its README and identify the main core/data/UI/web/widget source packages. Continue the file-by-file audit before porting.
- [x] Complete the field-by-field mapping from SmartFolders Folder/Area/FolderItem to Lawnchair FolderInfo, GroupInfo, Favorites database, workspace item model, and backup format. See [collection-model-mapping.md](collection-model-mapping.md); remaining gaps are tracked below.
- [x] Audit the existing SmartRule, SmartFolderFiller, SmartRuleDialog, GroupPromotion, GroupView, GroupPlacement, and FolderNesting implementations against SmartFolders behavior. Findings and ordered fixes: [smart-collection-parity-audit.md](smart-collection-parity-audit.md).
- [x] Trace launcher folder creation, loading, rendering, drag/drop, reorder, deletion, and backup/restore paths in the current 16-dev tree. Findings and lifecycle tests: [launcher-collection-lifecycle-audit.md](launcher-collection-lifecycle-audit.md).
- [x] Loader audit confirmed GroupInfo reconstruction exists; fixed a restart bug where persisted Group spanX/spanY were not restored and groups therefore reloaded as 1×1.
- [x] Identify the safest native representation for an Area and for a Folder; document workspace sizing and child coordinate semantics. Decision: [adr-native-collection-representation.md](adr-native-collection-representation.md).
- [x] Specify a single collection model with presentation mode and stable item identity/order, reusing existing FolderInfo/GroupInfo code where safe instead of creating a parallel smart-fill engine. Contract: [unified-collection-model-spec.md](unified-collection-model-spec.md).
- [x] Confirmed GroupPromotion previously flattened app pairs and silently omitted nested folders because it used getAppContents() before deleting the source folder.
- [x] Added a safety guard: promotion now refuses unsupported child types and refuses layouts that cannot display every child, rather than losing or hiding content.
- [x] Add automated preservation, capacity, and rollback tests for Folder → Area promotion. Tests: GroupPromotionTest and GroupPlacementTest.
- [x] Trace exactly when SmartFolderFiller is invoked and whether launch/open/periodic refresh and user-removal exclusions are fully wired. Verified call graph and gaps: [smart-fill-lifecycle-audit.md](smart-fill-lifecycle-audit.md).
- [x] Specify transactional, reversible Folder ↔ Area conversion, including unsupported content handling. Contract and rollback matrix: [transactional-collection-conversion.md](transactional-collection-conversion.md).
- [x] Define SmartFolders-data migration and rollback strategy. Import format, profile resolution, idempotency, journal, and rollback: [smartfolders-migration-strategy.md](smartfolders-migration-strategy.md).
- [x] Add architecture decision records and a test matrix before implementation. Consolidated decisions and test gates: [phase0-architecture-test-matrix.md](phase0-architecture-test-matrix.md).

## Phase 1 — Native collection foundation
- [x] Add the Lunch Heir-owned collection model and persistence schema. Merged in PR #45.
- [x] Add schema/version migration and backup compatibility (schema 34, upgrade/downgrade, grid copy, backup archive tests). Merged in PR #45.
- [x] Implement transactional Lawnchair Folder → Area conversion. PR #47 preserves the existing Favorites parent and child IDs.
- [x] Implement transactional Area → Lawnchair Folder conversion. PR #47 restores the same Folder parent and child order.
- [x] Preserve title, item order, item identity, nested relationships, smart-fill rules, and exclusions across conversion.
- [x] Add cycle detection, maximum nesting depth (4), duplicate prevention, and orphan recovery. Folder nesting now treats Areas as valid roots and preserves ranks when moving/extracting nested Folders; reload/device verification remains.
- [ ] Add unit tests for round-trip conversion, idempotence, rollback, and partial failure. (`CollectionConversionTest` covers round-trip, rollback and partial failure; no explicit idempotence test.)

## Phase 2 — Native Folder and Area parity
- [ ] Complete native Folder parity by extending existing FolderInfo/SmartRuleDialog/SmartFolderFiller behavior, not duplicating it.
- [x] Implement native Area workspace presentation (non-collapsing, with folder pages).
- [ ] Implement Folder pagination (swipe + dots), optional scrolling, and rows/columns per page. (Pagination and global grid sliders exist; no optional scrolling.)
- [x] Complete the Area grid using native workspace spans and inline child placement, with overflow on further pages; no separate Edit Area workflow.
- [ ] Implement native collection picker: search, grid, multi-select, drag-to-add. (Add apps… is a multi-select list only.)
- [ ] Implement add/remove/reorder/move interactions across folders, areas, and workspace.
- [ ] Implement and verify nested collections across Areas and native Folders, including cycle/depth overflow and reload recovery. Implemented; on-device verification remains.
- [ ] Implement empty-state affordances and collection-specific settings.
- [ ] Port styling controls (Material You colors, radius, icon scale, labels).
- [ ] Verify accessibility, touch targets, drag cancellation, and workspace reflow.

## Phase 3 — Smart population for BOTH Folders and Areas
- [ ] Extract/adapt SmartFolders' content-based suggestion and auto-title behavior into launcher-owned code.
- [x] Make population rules apply to either presentation without duplicated engines.
- [ ] Support category/rule selection and inferred category/title from existing members.
- [ ] Implement member/title mutual refinement and installed-app matching.
- [x] Refresh on collection open, after app launch, and periodically (target: six-hour interval). Open, post-launch, and six-hour WorkManager triggers are merged in PRs #61, #62, and #66.
- [x] Keep population additive; never auto-remove existing items.
- [x] Persist explicit user removals as profile-aware exclusions for native Folder and Area child drag-out/removal; Area uses Lawnchair's native drag lifecycle, with device verification still pending.
- [ ] Ensure manual edits and additions coexist with smart population.
- [x] Keep offline/on-device rule matching as the always-available baseline.
- [ ] Add optional cloud refinement only with explicit consent, user-supplied credentials, data disclosure, and safe fallback.
- [ ] Test identical smart-fill semantics for Folder and Area; test that excluded apps stay excluded.

## Phase 4 — Remaining SmartFolders capabilities
- [x] Add batch operations for contained apps: Uninstall Contents (per-app Android confirmation, or one step with root).
- [ ] Add APK backup/reinstall where platform and distribution policy permit; keep system-confirmation fallback.
- [ ] Evaluate optional Magisk/KernelSU-assisted operations with timeouts and non-root fallback. (Root is used with non-root fallback; no explicit timeout.)
- [ ] Add optional Smartspacer At a Glance cards for Folder contents; no dependency and no drag acceptance.
- [ ] Replace the external drag probe with native launcher drag/drop diagnostics and regression tests.
- [ ] Decide whether SmartFolders' daily update check belongs in Lunch Heir's release/update policy.

## Phase 5 — Migration and backup
- [ ] Implement one-time import of SmartFolders folders, areas, settings, order, styling, rules, exclusions, and nested collections.
- [x] Convert existing Lawnchair folders into native Areas.
- [x] Convert native Areas back into ordinary Lawnchair folders on request.
- [ ] Preserve pre-migration state and provide rollback/recovery.
- [ ] Extend Lunch Heir backup/restore for all native collection state.
- [ ] Test legacy Lawnchair backup import and current Lunch Heir backup round trips.
- [ ] Test repeated migration, interrupted migration, missing apps, and unsupported item types.
- [ ] Remove SmartFolders backup-file synchronization and cross-app hand-off after parity is proven.

## Phase 6 — Parity cleanup
- [ ] Verify all non-widget SmartFolders capabilities are native and documented.
- [ ] Remove SmartFolders APK/runtime dependency for collection functionality.
- [ ] Remove obsolete integration code, toggles, permissions, and documentation only after confirming no remaining callers.
- [ ] Run full unit, integration, build, and on-device regression suites.
- [ ] Update README, settings help, migration guide, and release notes.

## Phase 7 — Web/PWA
- [x] Audit SmartFolders hosted-widget and web/PWA implementation and its platform constraints.
- [x] Add HTTPS website/PWA widgets with full-page and user-selected-element modes.
- [x] Add safe preview snapshots with hourly unmetered refresh and immediate refresh after configuration.
- [x] Add live WebView rendering when a website/PWA widget is opened.
- [x] Enforce HTTPS URL validation, local-address restrictions, redirect/navigation checks, load timeouts, and no JavaScript bridge.
- [x] Persist widget configuration in Lunch Heir layout backups; snapshots are regenerated cache data.
- [ ] Add instrumentation coverage for real WebView lifecycle, provider configuration, and host-ID restore on supported Android versions.
- [x] Document the RemoteViews limit: snapshots render in widgets; live content opens in a full-screen launcher-owned WebView.

## Definition of done
- [ ] Users can use the complete non-widget SmartFolders collection experience without installing SmartFolders.
- [ ] Every Lawnchair folder can be converted into an Area and every Area can be converted back, without losing supported content or settings.
- [ ] Both Folders and Areas can populate themselves from their existing contents; user removals remain respected.
- [ ] Migration and backup/restore are safe, repeatable, and recoverable.
- [ ] Area widget support is implemented before native Folder parity; web/PWA preview and live rendering are now implemented.


### Results review — six-hour refresh
- PR #66 merged the unique six-hour WorkManager refresh, durable pending marker, worker completion handling, and deferred execution after model bind.
- PR #67 fixed the post-merge Spotless-only failure in the refresh manager.
- Area child removal now follows Lawnchair's native drag/removal lifecycle and persists profile-aware exclusions. A separate Edit Area workflow is explicitly out of scope.
