# Implementation plan: shared collection model and persistence

**Status:** Awaiting approval before runtime implementation.
**Target branch:** 16-dev
**Scope:** Phase 1 foundation items 1 and 2, treated as one atomic change because adding a persisted Favorites column without its matching upgrade/downgrade path would break existing installs.

## Objective

Turn the existing CollectionInfo base into the single owner of shared collection state, with FolderInfo and GroupInfo as presentation adapters, and persist versioned collection presentation configuration in the Favorites row. Preserve existing launcher behavior and Java call-site compatibility.

## Baseline and constraints

- Current base commit: d3f97824e1ac05c24d638772d7b8019c716c94a4.
- Current database schema: 33.
- Favorites already persists smartRule; GroupInfo and FolderInfo currently duplicate rule storage and child-list ownership.
- FolderInfo.getContents() returns a mutable ArrayList; preserve that Java-facing signature during the first refactor.
- GroupInfo.getContents() currently returns a copied List; unify this without breaking callers that depend on ordering.
- LauncherDbUtils.copyTable uses Favorites.getColumns(), so a new Favorites column will automatically participate in grid DB copies if added to the schema map.
- LawnchairBackup archives the launcher DB; no parallel backup store or SharedPreferences collection store will be introduced.
- No tasks/lessons.md or tasks/todo.md existed at the start of this pass. This file establishes the implementation plan; lessons.md records the workflow correction.
- Do not modify HereLiesAz/workflows, central CI/release automation, or any repository other than HereLiesAz/lunchheir.

## Step 1 — Complete the direct-mutation and compatibility audit

- [ ] Enumerate all Java/Kotlin call sites that mutate getContents() directly.
- [ ] Check FolderInfo/GroupInfo makeShallowCopy and copyFrom behavior.
- [ ] Check all CollectionInfo subclasses and all getAppContents() consumers.
- [ ] Record any method signatures that Java callers assign to ArrayList or mutate directly.
- [ ] Confirm the schema migration and downgrade test fixtures represent schema 33 exactly.

**Verification:** Search results and a source-level call-site list attached to the PR description; no public signature changes without a compatibility shim.

## Step 2 — Refactor CollectionInfo into the shared state owner

- [ ] Move the ordered child ArrayList into CollectionInfo.
- [ ] Move smartRule into CollectionInfo and write it once from CollectionInfo.onAddToDatabase().
- [ ] Add explicit presentation mode derived from existing itemType values: ITEM_TYPE_FOLDER → FOLDER, ITEM_TYPE_GROUP → AREA.
- [ ] Add versioned collectionConfigJson state to CollectionInfo.
- [ ] Add common add-at-index, remove, reorder, and contiguous-rank normalization methods.
- [ ] Keep getContents() Java-compatible during migration; new code must use the mutation methods.
- [ ] Keep child-type validation presentation-specific: FolderInfo retains its current accepted types and stored one-level nested-folder behavior; GroupInfo initially accepts WorkspaceItemInfo only.
- [ ] Keep getAppContents() semantics explicit; conversion must never use a flattening helper as a substitute for the ordered child list.
- [ ] Update FolderInfo and GroupInfo to use the base list/rule state rather than duplicate storage.
- [ ] Ensure copyFrom/makeShallowCopy preserve the shared list, smartRule, config, and presentation-specific Folder options.

**Verification:** CollectionContentsTest covers both presentations, insertion at index, reorder, removal, rank compaction, shared storage, and copy semantics. Existing Folder/Group behavior remains unchanged.

## Step 3 — Add Favorites collection configuration persistence

- [ ] Add Favorites.COLLECTION_CONFIG = "collectionConfig".
- [ ] Add nullable TEXT to Favorites.getColumnsToTypes(), so fresh databases and LauncherDbUtils.copyTable include it.
- [ ] Write collectionConfigJson from CollectionInfo.onAddToDatabase().
- [ ] Increment DatabaseHelper.SCHEMA_VERSION from 33 to 34.
- [ ] Add the 33 → 34 addTextColumn migration in the existing fall-through switch.
- [ ] Set downgrade_schema.json version to 34.
- [ ] Add downgrade_to_33 that rebuilds Favorites without collectionConfig while preserving every schema-33 column, especially smartRule.
- [ ] Do not add a separate metadata table or SharedPreferences source of truth.

**Verification:** Fresh schema, schema 33 → 34, schema 34 → 33, and grid-copy tests. Verify existing Favorites rows, IDs, smartRule, item types, profiles, ranks, and positions survive.

## Step 4 — Backup/restore compatibility

- [ ] Confirm native backup includes collectionConfig through the launcher DB archive.
- [ ] Add a focused LawnchairBackup round-trip test with Folder and Group collectionConfig values.
- [ ] Verify restore and grid migration preserve collectionConfig and smartRule.
- [ ] Verify a null/unknown config version is retained or safely refused by the parser; never silently reset it.

**Verification:** Backup/restore test asserts parent IDs, child IDs, ranks, profile IDs, smartRule, and config JSON are identical after restore.

## Step 5 — Documentation consistency

- [ ] Update docs/lunchheir/groups.md: remove obsolete overlay paths, SharedPreferences SmartGroupRegistry claims, obsolete CONTAINER_GROUP semantics, and the claim that plain Groups auto-accept apps.
- [ ] Update docs/lunchheir/features.md where it describes removed overlay/toggle architecture.
- [ ] Link the current model and persistence ADRs.
- [ ] Keep the authoritative roadmap and Phase 0 audit records intact.

**Verification:** Every documented path, item type, persistence field, and runtime trigger is checked against the current 16-dev source.

## Step 6 — Verification and merge

- [ ] Run Kotlin/Java formatting checks.
- [ ] Run targeted CollectionContentsTest, DatabaseHelperTest, LauncherDbUtilsTest, and new LawnchairBackup round-trip tests.
- [ ] Run the repository's full Lunch Heir CI/debug build.
- [ ] Inspect the complete diff against the starting base; no unrelated files.
- [ ] Merge the completed PR as directed; report CI status separately and fix any post-merge failures in a follow-up PR.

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
