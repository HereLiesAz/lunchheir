# Phase 0 architecture decisions and verification matrix

This matrix consolidates the Phase 0 design decisions and the regression coverage required before native Folder/Area implementation is considered complete.

## Accepted architecture decisions

| Decision | Record | Result |
|---|---|---|
| Shared logical collection model with Folder/Area presentation adapters | adr-native-collection-representation.md | CollectionInfo owns shared state; FolderInfo and GroupInfo remain compatibility adapters. |
| Stable parent/child identity and canonical ordering | unified-collection-model-spec.md | Favorites _id remains collection identity; child _id/profileId remain stable; rank is canonical. |
| Workspace footprint vs collection-internal grid | adr-native-collection-representation.md | Parent spanX/spanY is workspace geometry; rows/columns are collection presentation config. |
| Transactional reversible conversion | transactional-collection-conversion.md | Update existing parent row and child rows in one transaction; no delete/reinsert identity churn. |
| SmartFolders import and rollback | smartfolders-migration-strategy.md | SAF JSON v1/v2 import, digest idempotency, migration journal, safe rollback. |
| Runtime behavior gaps | smart-collection-parity-audit.md and smart-fill-lifecycle-audit.md | Profile-aware exclusions, refresh triggers, rank persistence, Group capacity/editing, nesting and overflow remain implementation work. |
| Launcher persistence/lifecycle | launcher-collection-lifecycle-audit.md | Creation, loader, binding, drag/drop, deletion and backup paths are traced. |

## Verification matrix

### A. Pure model tests

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| M-01 | Same package in two Android profiles | Distinct semantic identities | SmartFolderFillerTest |
| M-02 | Same package repeated in one profile | One semantic app identity | SmartFolderFillerTest |
| M-03 | SmartRule category/matcher/exclusion | Deterministic additive matching | SmartRuleTest |
| M-04 | Rule JSON round-trip | Known fields preserved; unknown fields handled safely | SmartRuleTest; extend for opaque forward compatibility |
| M-05 | Collection add/remove | One ordered child list stays synchronized | CollectionContentsTest |
| M-06 | Rank normalization | Ranks are contiguous 0..n-1 after every mutation | Required new CollectionModelTest |
| M-07 | Profile-aware exclusion | Excluding one profile does not suppress another | Required new SmartRuleTest |
| M-08 | Nested collection depth | Depth 4 accepted, depth 5 and cycles rejected | Required new CollectionModelTest |
| M-09 | Area local coordinates | cellX = rank % columns; cellY = rank / columns | Required new AreaLayoutTest |
| M-10 | Non-scrollable overflow | All rows retained; overflow count is explicit | Required new AreaLayoutTest |
| M-11 | Scrollable overflow | All rows accessible without pagination | Required new AreaLayoutTest |

### B. Workspace placement and rendering

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| W-01 | Find a contiguous workspace rectangle | Never overlap another workspace item | GroupPlacementTest |
| W-02 | Insufficient capacity | Conversion refuses before mutation | GroupPromotionTest |
| W-03 | Invalid origin/grid dimensions | Conversion refuses instead of returning an out-of-bounds span | GroupPromotionTest |
| W-04 | Area workspace span differs from internal columns | Changing Area columns does not move/resize workspace parent | Required new AreaView test |
| W-05 | Group children exceed capacity | No persisted child is silently hidden or lost | Required new GroupView test |
| W-06 | Area non-scroll overflow | Explicit overflow indicator/action | Required device/UI test |
| W-07 | Whole Area drag | Parent moves; child rows remain attached | Required device test |
| W-08 | Individual child editing | Add/remove/reorder/move updates model and DB | Required device test |

### C. Database and transaction tests

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| D-01 | Folder → Area success | Parent title/rule, child IDs, ranks and profiles preserved | GroupPromotionTest covers current promotion behavior |
| D-02 | Unsupported child | No DB mutation | GroupPromotionTest covers refusal planning |
| D-03 | Insufficient capacity | No DB mutation | GroupPromotionTest covers refusal planning |
| D-04 | Parent insert/update failure | Full transaction rollback | Required conversion transaction test |
| D-05 | Child update failure | Full transaction rollback | Required conversion transaction test |
| D-06 | Source parent delete failure | Replacement parent and child moves rolled back | GroupPromotionTest |
| D-07 | Folder ↔ Area round trip | Same parent and child IDs survive both directions | Required conversion transaction test |
| D-08 | Duplicate conversion request | Idempotent no-op | Required conversion transaction test |
| D-09 | Stale preflight snapshot | Abort without writing if source changed | Required conversion transaction test |
| D-10 | Collection deletion with nested descendants | Recursive delete or safe refusal; no orphan rows | Required ModelWriter integration test |
| D-11 | Child uninstall/removal | Parent contents and persisted rank remain synchronized | Required package-removal integration test |
| D-12 | Child order after reload | Folder and Area reconstruct in rank order | Required WorkspaceItemProcessor test |

### D. Database schema, migration and backup

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| B-01 | Fresh schema creation | collectionConfig column exists with null default | Required DatabaseHelperTest |
| B-02 | Schema 33 → 34 | Existing Favorites rows and smartRule survive | Required DatabaseHelperTest |
| B-03 | Schema 34 → 33 downgrade | Only new config is dropped; all prior columns survive | Required DatabaseHelperTest |
| B-04 | Grid database copy | New config column copied with Favorites.getColumns | Required LauncherDbUtilsTest |
| B-05 | Native backup/restore | Folder/Area config, rules, order and profiles survive | Required LawnchairBackup test |
| B-06 | Migration journal backup/restore | Idempotency and rollback metadata survive | Required migration integration test |
| B-07 | Unsupported config version | Data retained or conversion refused; never reset silently | Required config parser test |

### E. Smart population lifecycle

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| S-01 | OP_ADD package event | Eligible app added once to matching collections | Required PackageUpdatedTask test |
| S-02 | Newly enabled OP_UPDATE app | Eligible app added once | Required PackageUpdatedTask test |
| S-03 | Initial model-loaded reconciliation | Existing eligible apps filled once | Required refresh coordinator test |
| S-04 | Folder open refresh | Debounced background refresh | Required Folder lifecycle test |
| S-05 | Area editor/entry refresh | Same shared evaluator as Folder | Required Area lifecycle test |
| S-06 | App launch refresh | Background refresh under defined throttle | Required Launcher launch test |
| S-07 | Six-hour periodic refresh | Unique, idempotent WorkManager request | Required worker test |
| S-08 | User removes Folder child | Profile-aware exclusion persisted | Required Folder removal test |
| S-09 | User removes Area child | Same exclusion API; app stays excluded | Required Area editor test |
| S-10 | App uninstall/reinstall | Uninstall itself is not an exclusion; reinstall respects existing exclusion | Required PackageUpdatedTask test |
| S-11 | Smart-fill add/reload | Rank persists and order remains stable | Required SmartFolderFillerTest |

### F. Import and rollback

| ID | Scenario | Expected invariant | Current test location |
|---|---|---|---|
| I-01 | SmartFolders v1 JSON | Folders import; areas default empty | Required importer parser test |
| I-02 | SmartFolders v2 JSON | Folders and areas parse | Required importer parser test |
| I-03 | Newer version/unknown type | Explicit refusal and preserved source payload | Required importer parser test |
| I-04 | Nested Sub folders | Depth/cycle checks and child order preserved | Required importer model test |
| I-05 | Same package across profiles | Explicit ambiguity resolution | Required importer profile test |
| I-06 | Valid launcherId | Existing Folder matched only after strict validation | Required importer integration test |
| I-07 | Occupied/out-of-bounds placement | Preview proposes safe placement; no overwrite | Required importer placement test |
| I-08 | Same file imported twice | Second import is no-op | Required importer integration test |
| I-09 | Failure during any write | Entire import and journal roll back | Required importer DB test |
| I-10 | Post-import rollback unchanged state | Pre-import state restored exactly | Required importer rollback test |
| I-11 | Post-import user edits | Automatic rollback refuses to destroy edits | Required importer rollback test |
| I-12 | Widgets/Web payload | Preserved as unsupported until Phase 7 | Required importer test |

## Existing test coverage vs outstanding coverage

Existing tests in the 16-dev tree:
- CollectionContentsTest
- GroupPlacementTest
- SmartFolderFillerTest
- SmartRuleTest
- FolderTest
- FolderPagedViewTest
- LoaderCursorTest
- WorkspaceItemProcessorTest
- DatabaseHelperTest
- LauncherDbUtilsTest

New tests added in the current backlog sequence:
- GroupPromotionTest: pure planning/refusal checks, persisted metadata/child ID/order preservation, and SQLite rollback after a forced source-folder delete failure.

The existence of a test file is not evidence that it has passed. CI/build results must be recorded separately for each commit.

## Implementation gates

1. Phase 1 model work cannot begin until the CollectionInfo shared ownership contract and identity tests are implemented.
2. Schema 34 work cannot merge without fresh DB, 33→34, 34→33, and grid-copy tests.
3. Conversion work cannot merge without success, unsupported-content, capacity, rollback-at-each-write, idempotency, and reload tests.
4. Smart refresh cannot merge until profile-aware exclusions and persisted rank are fixed.
5. Migration cannot merge until same-file idempotency, ambiguous profiles, transactional failure, and post-import rollback are tested.
6. UI parity cannot be declared complete until device tests cover workspace sizing, touch, drag cancellation, accessibility, and restore.

No architecture decision is considered verified merely because its document exists. Each implementation gate requires the corresponding automated tests and a real CI result.
