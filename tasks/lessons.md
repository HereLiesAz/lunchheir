# Engineering lessons

## 2026-12-24 — Follow explicit merge sequencing

- When the user explicitly directs that each completed item be merged immediately, do not add an unrequested CI-success gate before merging.
- Merge the completed change using the current PR head SHA, then report the CI state separately.
- Never claim verification passed while checks are pending. If CI fails after merge, fix forward in a new PR and report the failure plainly.
- Do not keep polling an in-progress run indefinitely while blocking the next backlog item. Check it at meaningful milestones and continue the ordered work.
- Keep merge safety checks limited to actual GitHub mergeability/conflicts and expected-head protection; do not invent additional approval conditions.

## 2026-12-24 — Keep audit and implementation separate

- A source audit or architecture document is not a runtime fix. Record concrete defects and their tests, then address them in their own ordered implementation items.
- Do not mark tests complete because a test file was created; report CI/build results separately.
- Preserve user-owned downstream code when syncing upstream. Never resolve all conflicts with a blanket ours/theirs choice.

## 2026-12-24 — Preserve all existing subclass contracts when changing a base API

- Before narrowing or widening a base-class return type, enumerate every subclass override, including immutable or prediction-only subclasses that do not participate in the main feature.
- Keep the base contract broad enough for all subclasses; provide covariant mutable return types only on concrete classes that own mutable storage.
- Do not expose a Kotlin protected backing property directly to Java subclasses; use the public/protected accessor.
- Compile the complete app target immediately after a model API change. A focused unit test cannot catch Kotlin override incompatibilities in another subclass.

## 2026-12-24 — Preserve unrelated public behavior during model refactors

- When consolidating subclass storage, do not rewrite a subclass from memory or only migrate its fields. Compare the complete original class and preserve every public method, especially methods called from Java.
- Add explicit compatibility tests or compile checks for Java consumers of Kotlin model classes.

## 2026-12-24 — Spotless preserves blank lines between Kotlin `when` branches

- When hand-resolving Kotlin formatter conflicts, preserve blank lines between sibling `when` branches, including before `else`; matching indentation alone is not enough. Use the repository's pinned Spotless formatter as the final authority and inspect its exact diff before merging.


## 2026-12-24 — Merge backup creation separately from restore application

- Keep upstream's staged, marker-last, rollback-safe restore pipeline. Do not reintroduce direct deletion/replacement of active launcher databases or reload backed-up preferences into a running process; those are precisely the hazards staging avoids.
- Preserve independent Lunch Heir backup creation behavior when integrating: flush in-memory preferences, checkpoint Room before copying files, open SAF output in truncate mode, keep the Lunch Heir filename/extension, and retain the tested ZIP writer plus the shared screenshot capture helper.

- The staged backup restore is not complete when `LawnchairBackup.kt` compiles: wire `applyPendingRestore` before `super.onCreate()` reads launcher state, and `finishPendingRestore` after app initialization. Preserve existing main-process startup work around those hooks.
## 2026-12-24 — Keep drop eligibility aligned with the drop handler

- A drop target's eligibility predicate must accept only item types its commit handler can actually persist and render.
- Do not treat a pending/deferred item as equivalent to its eventual workspace item; verify the runtime object passed at drop time.
- Add a regression test for every accepted/rejected item type, especially when the workspace removes the dragged view before invoking the target handler.

## 2026-12-24 — Preserve View long-press handling in custom scrolling containers

- A custom ViewGroup that overrides `onTouchEvent` must delegate gestures it does not consume to `super.onTouchEvent`; returning `true` directly bypasses Android's built-in click and long-press dispatch.
- Do not reset a scroll-interception state in `onInterceptTouchEvent(ACTION_UP/CANCEL)` before the intercepted event reaches `onTouchEvent`.
- Keep native item long-click listeners on collection surfaces and verify parent long-press, child drag, and scroll gestures independently.

## 2026-12-24 — Publish model callbacks only after transactional persistence

- Do not notify other launcher callbacks before a batched database move commits.
- Check that every expected row was updated; a partial batch is a failed operation, not success.
- Apply model verification and item callbacks only after commit. If a transaction fails after callers have optimistically changed in-memory objects, force a model reload so database state remains authoritative.
- Keep parent collection notifications in the same successful completion path as child position updates.

## 2026-12-24 — Handle drag cancellation before the drag actually starts

- Launcher drag controllers can finish a pre-drag long-press without calling the DragSource drop-completion callback.
- A custom DragSource must clean up its temporary state from the drag-end listener as well as from drop completion.
- If the drag view was detached, restore it when the drag ends without a successful completion; avoid duplicating a child that never left its parent.
- Test both cancellation before the drag threshold and cancellation after the source view was detached.

## 2026-12-24 — Treat Spotless output as a required source correction

- A passing compile or visually consistent Kotlin indentation does not establish formatter compliance.
- When CI reports a Spotless diff, apply the exact reported transformation to the current branch head before continuing.
- Re-run the full verification workflow after formatting; do not infer that later commits fixed a formatter failure unless the checked SHA includes the correction.

## 2026-12-24 — Reconcile collection views after the database commit

- A model write does not guarantee that the owning Workspace callback will rebind a custom collection's child hierarchy.
- For Area drop, reorder, and removal, update the GroupView children only from the successful persistence callback.
- Attach the already-inflated drag child after commit; detach a removed child after commit. Preserve the child's existing click behavior and reapply the Area child long-press adapter.
- Ignore stale removal callbacks when the exact child identity is no longer present. Test both the persisted model and the rendered child order.


## 2026-12-24 — Move collection children across parents atomically

- A target collection transaction followed by a separate source compaction is not an atomic move; a failure can leave the two in-memory parents disagreeing until reload.
- Persist every affected source and target child row in one database transaction, then replace both in-memory child lists and publish both parent callbacks only after commit.
- Test successful moves across model reload and force a late target-row failure to prove the earlier source and target writes roll back together.


## 2026-12-24 — Keep Area extraction atomic with workspace placement

- When a GroupView child is dropped onto the workspace, do not enqueue the desktop move and Area sibling compaction as separate writes.
- Persist the moved item's workspace coordinates and the source Area's compacted child rows in one transaction; update the source collection only after commit.
- Reuse the existing dragged child view and preserve widget spans, Folder identity, hotseat placement, and normal Workspace animation behavior.
- Cover both successful extraction/reload and a late source-row failure that must roll back the workspace move.

## 2026-12-24 — Match updater assets to the installed APK variant

- Never choose an update using version and file extension alone when releases contain multiple product channels or build types.
- Derive the supported release channel from the installed application ID, match both channel and build type in the generated asset name, and keep unsupported channels out of the updater flow.
- Test release, debug, nightly, GitHub, and unsupported Play variants independently. Add install permission to each manifest that actually exposes the installer flow.

## 2026-12-24 — Use persisted Workspace order and loader reservations for Folder extraction

- Never infer the first visible workspace page from screen ID zero; capture the actual Workspace screen order before dispatching model work.
- Keep placement on the first ordered page and use the same screen ID for occupancy and the database move.
- Mirror LoaderCursor's Smartspace reservation exactly: reserve numSearchContainerColumns on Workspace.FIRST_SCREEN_ID only when Smartspace is enabled and widget overlap is disabled.
- Cover reordered screen IDs, full first pages, and reserved top-row cells with pure placement tests.


## 2026-12-24 — Preserve native Folder rank semantics in cross-container moves

- Area children use a span-aware local grid, but native Folder persistence is ordered by rank and rendered by FolderPagedView across pages. Never feed Folder children through the Area cell-packing algorithm.
- For Area ↔ Folder moves, compute each parent's persisted representation according to its own presentation contract, then write both child sets in one SQLite transaction.
- Suppress the native source/target completion write only for the drag whose transaction owns both parents. A failed transaction must trigger model reload without a second partial write.
- Apply profile-aware smart-rule exclusions only after the cross-parent transaction commits.
- Test both directions across reload and inject a late target-row failure to prove neither parent is partially changed.


## 2026-12-24 — Never persist deferred add-flow objects as collection children

- `PendingAddItemInfo` is configuration metadata, not a persisted workspace item. A drop-target predicate must not accept it merely because its eventual item type is supported.
- Let the native shortcut/widget creation flow finish first; persist only the resulting `WorkspaceItemInfo` or `LauncherAppWidgetInfo` through the collection writer.
- Regression-test pending shortcut rejection separately from configured shortcut, native Folder, and bound-widget acceptance.


## 2026-12-24 — Re-read edited source after automated transformations

- A sequence of string substitutions can leave a file syntactically plausible but internally inconsistent when only some declarations match.
- Before committing a multi-function refactor, fetch the complete resulting file and scan for stale identifiers/imports and unresolved references.
- Prefer replacing a small cohesive file in full when the refactor changes its model contract; then review the complete result before the next edit.

## 2026-12-24 — Keep cross-launcher backups reversible and lossless

- Export custom collection rows as native collection types only in a copied database; never mutate the live launcher database for backup compatibility.
- Store fork-specific identity and geometry in a versioned ZIP sidecar that stock Lawnchair can ignore and Lunch Heir can apply before the staged restore is committed.
- Validate every child against the destination collection's real acceptance contract. Reject unsupported content before writing a backup rather than silently omitting it or producing a database the target launcher cannot bind.
- Apply sidecar restoration to the staged database before writing the marker-last ready file, so the existing rollback-safe restore pipeline remains authoritative.
- Test export and restore round-trips, and test that unsupported hosted widgets fail explicitly.



## 2026-12-24 — Trace widget restore through the loader and nesting recovery

- UI drop acceptance and FolderPagedView rendering do not prove that a hosted widget survives process restart. Always trace `WorkspaceItemProcessor.processWidget`, `LoaderCursor.checkAndAddItem`, and `FolderNestingRules.invalidNestedIds` when adding collection widget support.
- Let valid Folder/Area children enter the model, then use the transactional nesting-recovery pass to move orphaned or out-of-bounds widgets to desktop. Preserve their widget ID, provider, profile, spans, and restore flags; do not delete them just because the parent is unsupported.
- Backup tests must assert the actual widget identity and restore columns across export and sidecar restoration, not merely the parent collection type.


## 2026-12-24 — Capture reassigned Java locals before lambda use

- When a local is reassigned during drag/drop setup, Java no longer treats it as effectively final even if its value is stable at the later branch.
- Capture the exact moved object and its stable ID in final locals before using them in collection filters or asynchronous completion callbacks.


## 2026-12-25 — Compare only what the loader preserves

- `processFolderItems` sorts and renumbers collection ranks in memory without persisting. A model-vs-database staleness check must compare membership and identity, never rank or cell.
- Launcher activity themes are not AppCompat: dialogs launched from the launcher use `android.app.AlertDialog`, never `androidx.appcompat.app.AlertDialog`.
- A new collection child type needs every renderer checked (preview drawable, open/close animation), not only the model and drop acceptance.


## 2026-12-25 — Run CI's command; a green test task may be empty

- `verify` stops at the first failure, so a style error hid compile errors across two merges. Run CI's full command before calling a change verified.
- A test task can pass while `NO-SOURCE`. Confirm a new test actually ran.
- CI runs `tests/multivalentTests/src/app/lawnchair` on Robolectric, with Launcher3's Dagger harness from `tests/unit/src`.
- Robolectric's `android-all` jar carries an older `com.android.launcher3.Flags`; `build.gradle` excludes ours from instrumentation so it wins.
- Use the code that already does the job (`FolderGridOrganizer`) instead of mirroring it.
- The inside of an area is not the launcher grid: it follows the Folder grid settings.


## 2026-12-25 — A failing test can be the spec

- I changed an expectation to match the code; the test was right. When the two disagree on product behaviour, ask before editing either.
- A nullable Java parameter gets one early return; guarding only the first dereference left the next one to crash.

- A drag inside a folder or Area should behave as Lawnchair's folders already do (reorder, make
  room, hold-over-to-merge). Extend that behaviour; do not invent another.

## 2026-12-25 — Upstream merges and renamed directories

- Upstream moved three files from `lawnchair/folder` to `lawnchair/gestures/folder`; git's directory
  rename detection then drags the fork's `folder/` files along. Merge with
  `git -c merge.directoryRenames=false merge upstream/16-dev`, and merge the sync PR with a merge
  commit, never a squash.
- "Check" means the outcomes listed in `.github/workflows/README.md`, not only GitHub check runs.

## 2026-12-25 — Screenshots

- Zoom into a screenshot and list every defect in it before touching code; answering only the
  text of the report misses the rest.
- An Area never refuses for lack of room: it takes what shape fits and pages the rest.

## 2026-12-26 — Framework dialogs

- `setMessage` hides `setItems`: an AlertDialog shows one or the other.
- Lawnchair already has themed sheets (`ComposeBottomSheet`, `ModalBottomSheetContent`, `AppItem`):
  use them for launcher menus, never a framework dialog or a new theme.

## 2026-12-26 — Drop targets own the drag image

- A `DropTarget` that accepts a drop must animate `dragView` away or set
  `deferDragViewCleanupPostAnimation = false`.
- A custom container's long press must use `CheckLongPressHelper`, or the Workspace's wins.

## 2026-12-27 — Search Lawnchair before writing any feature (repeat offence)

- Before adding UI or an action, grep for the existing one (rows: `AppItem`; uninstall:
  `SecondaryDropTarget.performUninstall`; sheets: `ComposeBottomSheet`) and call it.

## 2026-12-27 — A new collection view hosts Lawnchair's, never redraws it

- Grid, paging, reorder animation, merge ring, resize handles: host `FolderPagedView` /
  `AppWidgetResizeFrame`. Extend with an interface; don't write a second layout.

## 2026-12-27 — A new workspace child gets the icon treatment unless excluded

- `ShortcutAndWidgetContainer.measureChild` pads anything it doesn't recognise. Test a custom
  view inside a real `CellLayout`, not only on its own.

## 2026-12-27 — Nested folders reach every folder code path

- A folder's content may be a `FolderIcon`. Casts of folder children to `BubbleTextView` crash.

## 2026-12-27 — A hover offer must give way

- An offer that cancels reordering needs a timeout. Use the Workspace's existing dodge, not a new timing.

- A crash fix that only tolerates a bad state is not done: find what creates the state, and say what is proven.
- Folders can sit inside folders and Areas. Any code using `info.container` must handle a collection id.

- Replaying a gesture to a descendant from onInterceptTouchEvent loses it: the framework's CANCEL arrives after. Test touch handover through real view dispatch, starting on the target.

## Saved state: check the read path, not only the write path

- PR 117 fixed a missed write and called the order bug fixed; the loader was overwriting ranks too.
- Rule: for "it doesn't persist", trace save **and** load, and test a round trip.

## Stored counts: check the unit at both ends

A backup wrote dock slots and restore read dock columns, which forced a grid migration on an
unchanged grid. Before adding behavior to a path (migration), check what else reaches it.

## Nullable collaborators

`getWriter` accepted a null position mapper, which only moves dereference. Make a required
collaborator non-null, and run each model write path in a test.

## A CellLayout is not always the workspace

Area pages are CellLayouts, so "parent is a CellLayout" read an Area child as a desktop item. A
refresh then "moved" it, and the remove half of the rebind saved the removal. When reusing a
Launcher3 view inside a new container, check every place that identifies it by parent type, and
never let a rebind write to the model.

## Plain View screens

Android draws them edge to edge. A screen built without Compose must pad for the system bars and
keyboard, or its top controls can't be tapped.


## Centralized workflows

A target workflow tracker must preserve its original triggers and central source digest but contain no second dispatcher, gateway URL, or OIDC flow. The central Worker owns dispatch; the target file is an inert hand-off marker. Apply this to every centrally managed tracker, not just the primary CI or release file.


## Upstream API signature changes

When an upstream sync changes a helper to accept a `ModelTaskController`, update custom call sites to pass the controller itself rather than stale `ModelWriter` and `BgDataModel` arguments. The controller owns those model dependencies; do not reconstruct or pass an outdated signature.
