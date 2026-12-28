# Phase 0 architecture decisions and verification matrix

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. "Current test location" now names tests that exist; "None found" means no matching test was found by name. CI's unit-test task compiles only `tests/multivalentTests/src/app/lawnchair` and `tests/unit/src` (`testLawn` in `build.gradle`), so tests under `com/android/launcher3` (marked †) exist but are not run by it.

This matrix consolidates the Phase 0 design decisions and the regression coverage required before native Folder/Area implementation is considered complete.

## Accepted architecture decisions

| Decision | Record | Result |
|---|---|---|
| Shared logical collection model with Folder/Area presentation adapters | adr-native-collection-representation.md | CollectionInfo owns shared state; FolderInfo and GroupInfo remain compatibility adapters. |
| Stable parent/child identity and canonical ordering | unified-collection-model-spec.md | Favorites _id remains collection identity; child _id/profileId remain stable; rank is canonical. |
| Workspace footprint vs collection-internal grid | adr-native-collection-representation.md | Parent spanX/spanY is workspace geometry; rows/columns are collection presentation config. |
| Transactional reversible conversion | transactional-collection-conversion.md | Update existing parent row and child rows in one transaction; no delete/reinsert identity churn. |
| SmartFolders import and rollback | smartfolders-migration-strategy.md | SAF JSON v1/v2 import, digest idempotency, migration journal, safe rollback. |
| Runtime behavior gaps | smart-collection-parity-audit.md and smart-fill-lifecycle-audit.md | Profile-aware exclusions, refresh triggers, rank persistence, Area editing, depth-four nesting and paged overflow are implemented; Area smart-fill capacity and the other items in those audits' status notes remain. |
| Launcher persistence/lifecycle | launcher-collection-lifecycle-audit.md | Creation, loader, binding, drag/drop, deletion and backup paths are traced. |

## Verification matrix

### A. Pure model tests

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| M-01 | Same package in two Android profiles | Distinct semantic identities | SmartFolderFillerTest |
| M-02 | Same package repeated in one profile | One semantic app identity | SmartFolderFillerTest |
| M-03 | SmartRule category/matcher/exclusion | Deterministic additive matching | SmartRuleTest |
| M-04 | Rule JSON round-trip | Known fields preserved; unknown fields handled safely | SmartRuleTest (unknown matchers are skipped, not preserved) |
| M-05 | Collection add/remove | One ordered child list stays synchronized | CollectionContentsTest |
| M-06 | Rank normalization | Ranks are contiguous 0..n-1 after every mutation | CollectionContentsTest |
| M-07 | Profile-aware exclusion | Excluding one profile does not suppress another | SmartRuleTest |
| M-08 | Nested collection depth | Depth 4 accepted, depth 5 and cycles rejected | FolderNestingRulesTest |
| M-09 | Area local coordinates | cellX = rank % columns; cellY = rank / columns | None found (local cells are written by CollectionConversion and ModelWriter) |
| M-10 | Non-scrollable overflow | All rows retained; overflow count is explicit | Superseded: Areas page (GroupViewTest) |
| M-11 | Scrollable overflow | All rows accessible without pagination | Superseded: Areas page (GroupViewTest) |

### B. Workspace placement and rendering

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| W-01 | Find a contiguous workspace rectangle | Never overlap another workspace item | GroupPlacementTest |
| W-02 | Insufficient capacity | Conversion refuses before mutation | GroupPlacementTest, GroupPromotionTest |
| W-03 | Invalid origin/grid dimensions | Conversion refuses instead of returning an out-of-bounds span | GroupPromotionTest |
| W-04 | Area workspace span differs from internal columns | Changing Area columns does not move/resize workspace parent | Superseded: no separate Area column setting |
| W-05 | Group children exceed capacity | No persisted child is silently hidden or lost | GroupViewTest |
| W-06 | Area non-scroll overflow | Explicit overflow indicator/action | GroupViewTest (further pages); device test outstanding |
| W-07 | Whole Area drag | Parent moves; child rows remain attached | GroupViewTest (drag bounds); device test outstanding |
| W-08 | Individual child editing | Add/remove/reorder/move updates model and DB | GroupViewTest, ModelWriterCollectionPersistenceTest†; device test outstanding |

### C. Database and transaction tests

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| D-01 | Folder → Area success | Parent title/rule, child IDs, ranks and profiles preserved | GroupPromotionTest, CollectionConversionTest |
| D-02 | Unsupported child | No DB mutation | GroupPromotionTest |
| D-03 | Insufficient capacity | No DB mutation | GroupPromotionTest |
| D-04 | Parent insert/update failure | Full transaction rollback | GroupPromotionTest, CollectionConversionTest |
| D-05 | Child update failure | Full transaction rollback | CollectionConversionTest |
| D-06 | Source parent delete failure | Replacement parent and child moves rolled back | Obsolete: conversion no longer deletes the source row |
| D-07 | Folder ↔ Area round trip | Same parent and child IDs survive both directions | CollectionConversionTest |
| D-08 | Duplicate conversion request | Idempotent no-op | None found |
| D-09 | Stale preflight snapshot | Abort without writing if source changed | CollectionConversionTest |
| D-10 | Collection deletion with nested descendants | Recursive delete or safe refusal; no orphan rows | None found; the behavior is not implemented |
| D-11 | Child uninstall/removal | Parent contents and persisted rank remain synchronized | CollectionContentsTest (contents only); no package-removal test found |
| D-12 | Child order after reload | Folder and Area reconstruct in rank order | CollectionLoadAndOrderTest |

### D. Database schema, migration and backup

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| B-01 | Fresh schema creation | collectionConfig column exists with null default | None found |
| B-02 | Schema 33 → 34 | Existing Favorites rows and smartRule survive | DatabaseHelperTest† |
| B-03 | Schema 34 → 33 downgrade | Only new config is dropped; all prior columns survive | DatabaseHelperTest† |
| B-04 | Grid database copy | New config column copied with Favorites.getColumns | LauncherDbUtilsTest† (under tests/src) |
| B-05 | Native backup/restore | Folder/Area config, rules, order and profiles survive | LawnchairBackupTest |
| B-06 | Migration journal backup/restore | Idempotency and rollback metadata survive | None: no migration journal exists |
| B-07 | Unsupported config version | Data retained or conversion refused; never reset silently | CollectionConversionTest |

### E. Smart population lifecycle

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| S-01 | OP_ADD package event | Eligible app added once to matching collections | None found |
| S-02 | Newly enabled OP_UPDATE app | Eligible app added once | None; OP_UPDATE does not run the filler |
| S-03 | Initial model-loaded reconciliation | Existing eligible apps filled once | SmartFolderRefreshManagerTest (deferral only; no startup reconciliation) |
| S-04 | Folder open refresh | Debounced background refresh | None found (implemented in Folder) |
| S-05 | Area editor/entry refresh | Same shared evaluator as Folder | None; an Area has no open event |
| S-06 | App launch refresh | Background refresh under defined throttle | SmartFolderFillerTest (which item types trigger it) |
| S-07 | Six-hour periodic refresh | Unique, idempotent WorkManager request | SmartFolderRefreshManagerTest (interval only) |
| S-08 | User removes Folder child | Profile-aware exclusion persisted | SmartRuleTest (rule logic only) |
| S-09 | User removes Area child | Same exclusion API; app stays excluded | SmartRuleTest (rule logic only) |
| S-10 | App uninstall/reinstall | Uninstall itself is not an exclusion; reinstall respects existing exclusion | None found |
| S-11 | Smart-fill add/reload | Rank persists and order remains stable | None found |

### F. Import and rollback

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| I-01 | SmartFolders v1 JSON | Folders import; areas default empty | None: the importer does not exist |
| I-02 | SmartFolders v2 JSON | Folders and areas parse | None: the importer does not exist |
| I-03 | Newer version/unknown type | Explicit refusal and preserved source payload | None: the importer does not exist |
| I-04 | Nested Sub folders | Depth/cycle checks and child order preserved | None: the importer does not exist |
| I-05 | Same package across profiles | Explicit ambiguity resolution | None: the importer does not exist |
| I-06 | Valid launcherId | Existing Folder matched only after strict validation | None: the importer does not exist |
| I-07 | Occupied/out-of-bounds placement | Preview proposes safe placement; no overwrite | None: the importer does not exist |
| I-08 | Same file imported twice | Second import is no-op | None: the importer does not exist |
| I-09 | Failure during any write | Entire import and journal roll back | None: the importer does not exist |
| I-10 | Post-import rollback unchanged state | Pre-import state restored exactly | None: the importer does not exist |
| I-11 | Post-import user edits | Automatic rollback refuses to destroy edits | None: the importer does not exist |
| I-12 | Widgets/Web payload | Preserved as unsupported until Phase 7 | None: the importer does not exist |

## Existing test coverage vs outstanding coverage

Fork tests under `tests/multivalentTests/src/app/lawnchair` (run by CI's unit-test task):
- folder: CollectionContentsTest, CollectionConversionTest, CollectionLoadAndOrderTest, CollectionLongPressMenuTest, CollectionMergeTest, FolderNestingRecoveryTest, FolderNestingRulesTest, FolderWidgetPackerTest, GroupPlacementTest, GroupPromotionTest, GroupViewTest, NestedFolderCollapseTest, SmartFolderFillerTest, SmartFolderRefreshManagerTest, SmartRuleMenuTest, SmartRuleTest, SwipeHandoverTest
- backup and web: LawnchairBackupTest, SharedPrefsXmlTest, WebUrlPolicyTest

Present but outside that source set (†): ModelWriterCollectionPersistenceTest, DatabaseHelperTest, LoaderCursorTest, WorkspaceItemProcessorTest, FolderTest, FolderPagedViewTest, LauncherDbUtilsTest, GridSizeMigrationTest.

The existence of a test file is not evidence that it has passed. CI/build results must be recorded separately for each commit.

## Implementation gates

1. Phase 1 model work cannot begin until the CollectionInfo shared ownership contract and identity tests are implemented.
2. Schema 34 work cannot merge without fresh DB, 33→34, 34→33, and grid-copy tests.
3. Conversion work cannot merge without success, unsupported-content, capacity, rollback-at-each-write, idempotency, and reload tests.
4. Smart refresh cannot merge until profile-aware exclusions and persisted rank are fixed.
5. Migration cannot merge until same-file idempotency, ambiguous profiles, transactional failure, and post-import rollback are tested.
6. UI parity cannot be declared complete until device tests cover workspace sizing, touch, drag cancellation, accessibility, and restore.

Gates 1–4 have been passed in the sense that the work merged; that is not evidence that every listed test exists (see the tables above). Gate 5 applies to work not yet started, and gate 6 is still unmet.

No architecture decision is considered verified merely because its document exists. Each implementation gate requires the corresponding automated tests and a real CI result.
