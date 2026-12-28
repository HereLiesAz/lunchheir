# SmartFolders behavior parity audit: existing Lunch Heir collection code

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. The findings below describe the baseline commit; the table in "Required implementation order" gives their state now. SmartFolders was not re-checked. For current behavior see [groups.md](groups.md).

Audit baseline: SmartFolders `main` at `9eecd25361b7c0384bef5092c3330797b9684a29`; Lunch Heir `16-dev` at `156452313fb3bdbaff6811ee78eddd6ed86c0952`.

Scope: `SmartRule`, `SmartFolderFiller`, `SmartRuleDialog`, `GroupPromotion`, `GroupView`, `GroupPlacement`, and `FolderNesting`. This records observed behavior and defects to fix in later implementation items. It does not change runtime code.

## Findings by subsystem

### Smart rules and app facts

**Lunch Heir already exceeds SmartFolders' current rule expressiveness in several ways.**

- SmartFolders `SmartRule` stores one coarse `AppCategory` plus excluded package names.
- Lunch Heir `SmartRule` supports Play category, Flowerpot category, package-prefix, and name-contains matchers, combined additively, plus exclusions.
- Both engines are additive: a matching app is added; existing members are not automatically removed.
- Lunch Heir's `learn` infers a Flowerpot matcher when at least two examples share a category, otherwise a package-vendor prefix when at least two examples share the first two package segments. A single example teaches nothing.

**Parity gaps / risks**

1. Lunch Heir exclusions are `Set<String>` package names while installed-app identity is `AppIdentity(packageName, UserHandle)`. Removing one profile's app can therefore exclude the same package in another profile. Make exclusions profile-aware before migration/Area parity.
2. SmartFolders derives an auto-title from the dominant installed-app category (`AutoNamer`); no equivalent auto-name field/engine is present in the audited Lunch Heir collection classes.
3. SmartFolders has a single category rule; Lunch Heir's richer matcher format must be versioned and round-tripped, not flattened to one category during import.
4. SmartFolders' category `OTHER` is deliberately not a smart rule. Lunch Heir's category enum also omits OTHER, which is safe.
5. Unknown Lunch Heir matcher types are skipped by `Matcher.fromJson`; an unknown category currently causes the entire rule parse to fail. Forward-compatible parsing should preserve opaque unknown rule data rather than erase the rule.

### SmartFolderFiller

**Existing behavior**

- Enumerates launchable apps across `UserCache.userProfiles`.
- Uses `AppIdentity(packageName, user)` for deduplication and existing-member checks.
- Uses Play category, label, and Flowerpot category to evaluate rules.
- Install-time additions target both FolderInfo and GroupInfo.
- Manual population and `fillFolder` currently target FolderInfo; GroupInfo is not exposed to the same fill flow.
- Group additions stop at `spanX * spanY`; they do not resize the Group or report skipped matches.

**Confirmed defects / constraints**

1. **Child order is not persisted when SmartFolderFiller adds apps.** Both `addApps` and `addNewlyInstalledApp` compute an index but never assign it to `WorkspaceItemInfo.rank`. `ItemInfo.rank` defaults to zero and `ModelWriter` persists rank when adding/moving. The in-memory append order can therefore disagree with database order after reload. Set rank before writing and add restart/order tests.
2. **Group capacity silently drops matches.** When full, install-time additions are skipped. This is incompatible with SmartFolders' unbounded Folder list and with Area scrollability. The future Area model must define deterministic growth/overflow behavior; never silently lose a matching candidate.
3. **Group smart population is incomplete.** Only install-time additions are provided for GroupInfo. There is no equivalent public Group fill operation from a saved rule and no Group-specific rule editor.
4. **Rule exclusions are not profile-aware**, despite profile-aware membership checks (see SmartRule finding 1).
5. `columnsFor(FolderInfo)` is hard-coded to 4. SmartFolders supports per-folder dimensions from 1 to 12. Group uses `spanX`, which is a workspace footprint and not an independent Area grid setting.
6. `packagesIn` only sees `WorkspaceItemInfo` with a non-null `targetPackage`; nested FolderInfo and AppPairInfo contents are not included in the direct membership check. Define whether smart population deduplicates recursively and by profile.

### Refresh lifecycle

SmartFolders schedules a unique six-hour periodic `SmartSyncWorker`, enqueues an initial run at application startup, and requests another run when FolderActivity and AreaActivity start.

Lunch Heir's audited `SmartFolderFiller` documents and implements install-time additions, and `SmartRuleDialog.apply` can fill a Folder when a rule is set. No equivalent six-hour periodic worker or open/start refresh was established in this audit. The separate TODO item to trace all launcher creation/loading/open/launch/package-added triggers remains necessary before wiring refresh. Do not mark refresh parity complete based on the install callback alone.

### SmartRuleDialog

**Existing behavior**

- Folder-only menu for manual app selection, category, learn, name matcher, nesting, promotion, and disabling the rule.
- Manual add and rule application use a staged ModelWriter delete plus Undo/Keep confirmation.
- Undo calls `abortDelete`, which cancels staged deletion and reloads; Keep commits the deletion queue. Cancel commits by design.
- Rule selection stores the rule before the fill batch, so Undo removes newly added apps but leaves the user's selected rule enabled.

**Gaps**

1. The editor accepts `FolderInfo` only. It cannot configure a Group, and there is no Area presentation yet.
2. No auto-name behavior is tied to collection contents.
3. Manual additions only extend an existing smart rule through `learn`; a plain folder's manual additions do not create a rule automatically. The explicit Learn action is separate.
4. The Learn action uses current FolderInfo WorkspaceItemInfo contents; it does not learn from AppPairInfo or nested folders.
5. UI strings are partly hard-coded in the confirmation dialog rather than localized resources.
6. The menu's populate/undo path is Folder-only; Area and Group require the same semantics after the unified model exists.

### Folder → Group promotion and Group rendering

**Existing safety improvements**

- Promotion is restricted to desktop folders.
- It copies title and smartRule, and transfers children in existing order.
- It refuses child types that GroupInfo cannot represent rather than flattening AppPairInfo or dropping nested FolderInfo.
- It computes a contiguous free rectangle and refuses if every child cannot fit.
- The parent insert, child moves, and source folder deletion occur in one database transaction; failure aborts the transaction and leaves the original folder.
- GroupView restores children to VISIBLE when a later measure has more capacity, and hides children beyond the current span instead of allowing overlap.

**Gaps / risks**

1. No reverse Group → Folder conversion exists.
2. Promotion only supports desktop folders; hotseat and nested folders are rejected.
3. GroupInfo accepts WorkspaceItemInfo only. AppPairInfo, nested FolderInfo, hosted widgets, and web items are not representable; refusal is safe but means conversion parity is incomplete.
4. Group span is a workspace footprint, not SmartFolders Area rows/columns/style/scrollability.
5. Group capacity is fixed at promotion time. Later matching apps are skipped when full; GroupView hides excess restored children. The model needs an explicit resize/overflow policy and an invariant that no persisted child becomes invisible.
6. Promotion preserves title, smartRule, rank, position, span, and eligible children, but not FolderInfo.options (including manual-label/cover-mode state). Decide which Folder options have Area equivalents and preserve or explicitly migrate them.
7. Promotion is a custom SQLite transaction followed by full model reload. Tests must cover every failed insert/update/delete, rollback, duplicate invocation, stale source object, and child ordering.
8. The placement search needs boundary validation for invalid origins/grid sizes. Current `GroupPlacement.fit` coerces negative remaining dimensions to one, which can return a 1×1 span even when the origin is outside the grid. Add input validation and boundary tests.

### Folder nesting

- SmartFolders `Nesting` supports a maximum depth of four and checks self/descendant cycles.
- Lunch Heir `FolderInfo.canNest` and `FolderNesting` intentionally support only one nested level. This is a known parity gap.
- Nesting writes a fixed four-column child position and rank; this is not derived from a persisted per-folder grid config.
- Taking a folder out always moves it to the first free cell on workspace screen 0. The original desktop page/cell is not preserved.
- The take-out path is not a reversible restoration of the previous placement.
- Parent candidates are selected on the model thread and shown later; revalidate both source and destination before applying a move so stale dialogs cannot mutate a changed tree.
- No explicit depth-four/cycle-preservation tests exist in the audited implementation.

## Required implementation order

| # | Item | State now |
|---|---|---|
| 1 | Persist rank in both SmartFolderFiller insertion paths | Done: `CollectionInfo.add` assigns it; load order follows it. |
| 2 | Profile-aware exclusions | Done (`ProfileAppIdentity`); legacy package-only exclusions stay global. |
| 3 | Area overflow and resizing; never skip matches or hide children | Mostly done: pages and resize handles. **Open:** smart fill still stops at `spanX × spanY` without saying so. |
| 4 | Rule editor and population for Areas | Done (`SmartRuleDialog`, `fillCollection`). |
| 5 | Refresh lifecycle | Done: install (OP_ADD), Folder open, after app launch, six-hour worker. **Open:** OP_UPDATE, startup reconciliation. |
| 6 | Depth-four, cycle-safe nesting; reversible placement | Depth and cycles done. **Open:** taking a Folder out does not restore its earlier placement. |
| 7 | Reverse conversion and Area configuration | Reverse conversion done. **Open:** Area presentation settings. |
| 8 | Transaction, rollback, idempotence, persistence tests | `CollectionConversionTest`, `GroupPromotionTest`, `CollectionLoadAndOrderTest` exist; no duplicate-request test was found. |

Other findings: auto-naming is still absent. Unknown matcher types are still skipped (and so lost when the rule is saved), and an unknown category still discards the rule. `columnsFor` still uses 4 for Folders. `packagesIn` still looks only at direct `WorkspaceItemInfo` children. The populate confirmation strings are still hard-coded. `FolderInfo.options` is now kept through conversion. `GroupPromotion.createPlan` now rejects an origin outside the grid.

## Acceptance test matrix

- Two Android users with the same package: remove one, verify the other remains eligible.
- Add several apps to a smart Folder and Group, restart/reload, verify exact order.
- Fill a Group to capacity, install another matching app, verify explicit growth/overflow behavior and no invisible child.
- Undo, Keep, and cancel populate confirmation; verify both DB and in-memory collection state.
- Promote Folder with apps; reject AppPairInfo/nested folder without mutation; inject DB failures at each transaction stage and verify rollback.
- Promote and reverse-convert with title, smart rule, order, position, and supported options preserved.
- Nest to depth four; reject depth five and cycles; move out and restore placement.
- Refresh on startup/open, after launch/install, and six-hour periodic schedule; verify idempotence and exclusions.

## Sources inspected

- SmartFolders: `core/Model.kt`, `core/Area.kt`, `core/AutoNamer.kt`, `core/SmartSync.kt`, `core/Nesting.kt`, `data/SmartSyncWorker.kt`, `data/Graph.kt`.
- Lunch Heir: `SmartRule.kt`, `SmartFolderFiller.kt`, `SmartRuleDialog.kt`, `GroupInfo.kt` (now under `src/com/android/launcher3/model/data/`), `GroupPromotion.kt`, `GroupView.kt`, `GroupPlacement.kt`, `FolderNesting.kt`, `FolderInfo.java`, `ModelWriter.java`, `ItemInfo.java`.
