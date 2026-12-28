# Native collection unification

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. Source findings and checkboxes are updated. A ticked box means the code and, where named, tests are present, not that it was run on a device. "Base" is where the plan started.

**Status:** Approved implementation direction; staged execution begins with the Area surface.
**Base:** `16-dev` at `60139f0b672f8ad0821873c18f9913d5069773b6`.
**Scope:** Unify Areas and native Folders around Lawnchair's collection interaction infrastructure, then extend both to nested folders and widgets. Preserve Lawnchair-native backup compatibility.

## Product contract

Areas are always-open folders: their contents occupy the Area's homescreen footprint rather than appearing in a floating folder overlay. Folders retain Lawnchair's familiar floating presentation. Both are presentations of one collection system, not separate feature implementations.

The user-visible interaction model must remain Lawnchair-native:
- Tap, long-press, drag initiation/cancellation, drop, reorder, accessibility, and dismissal follow established Lawnchair conventions.
- A long-press menu for either presentation retains every existing Lawnchair folder action and adds only applicable collection actions.
- Shared actions: **Convert to Area / Convert to Folder**, **Auto Add Apps**, and **Uninstall Contents**. Auto Add Apps opens a second-level criteria menu in the same small popup as the long-press menu (initial criteria include Type, Developer, and Install Date); criteria are additive rules, not destructive filters.
- Contextual actions must not be duplicated or shown when inapplicable. No existing folder action may disappear.
- Smart population is a capability of the shared collection model, not a separate Area interaction model.

## Required content progression

1. **Area foundation:** render app/shortcut contents inline in the Area's workspace footprint. Support normal child selection, drag-out, reorder, and drop-in using Lawnchair's drag lifecycle. Never silently hide persisted children; define and test capacity/overflow behavior.
2. **Folders inside Areas:** accept an existing native Folder as a child. Render it as a normal nested Folder surface, preserve its identity, contents, title, options, rules, and profile IDs, and support opening it without opening/closing the containing Area.
3. **Widgets inside Areas:** accept hosted Android app widgets as children. Persist widget IDs/provider/profile/spans and implement normal configure, resize, restore, and deletion lifecycle. Use Android's existing AppWidgetHost infrastructure.
4. **Native Folder parity:** bring nested folders and widgets to ordinary floating Folders through the same shared child/drag/drop infrastructure. Preserve native pagination, open/close animation, accessibility, and folder-specific behavior.
5. **Unified menus and operations:** expose the complete native folder menu plus the three shared actions on both presentations; implement Auto Add Apps as a compact second-level criteria surface; implement Uninstall Contents with per-app Android confirmation and safe handling of nested folders/widgets.
6. **Backup compatibility:** Lunch Heir backups retain full-fidelity collection state. Export/restore through Lawnchair's native backup format must serialize Areas as ordinary native Folder rows, with all supported app children represented using native folder container/rank/local-coordinate conventions. A backup produced by Lunch Heir must restore on Lawnchair without Lunch Heir or orphaning/dropping Area contents. Importing a Lawnchair backup must preserve existing native folders. Round-trip tests must cover both formats.

## Architecture constraints

- Reuse Lawnchair's FolderInfo/Folder/FolderIcon/FolderPagedView, Workspace drag controller, model writer, widget host, and backup pipeline wherever their contracts fit.
- Do not create a parallel gesture/menu/drag engine for Areas.
- Keep one ordered child identity model. Presentation-specific rendering and child acceptance are adapters over shared collection state.
- Folder and Area conversions update existing parent/child rows transactionally; do not replace IDs or flatten nested content.
- Nested graph operations must validate cycles, maximum supported depth, duplicate identities, and capacity before mutation; database writes must be atomic and in-memory state changes happen only after commit.
- Profile identity is part of app-child identity. Exclusions and removals must never affect the same package in another Android profile.
- Widget host IDs and provider/profile metadata must survive backup/restore. Unsupported content must be refused explicitly, never silently discarded.
- Do not claim Lawnchair backup compatibility merely because Lunch Heir's own ZIP contains the launcher database. Verify the actual native export/import transformation and restore behavior.

## Current source findings

- `GroupInfo` (`src/com/android/launcher3/model/data/GroupInfo.kt`) accepts app shortcuts, `FolderInfo` and `LauncherAppWidgetInfo`.
- `GroupView` hosts the open Folder's `FolderPagedView`: paged overflow, move-aside reordering, folder creation on hover, hosted widgets, and Lawnchair's child drag/drop. It no longer scrolls vertically.
- Areas resize with the widget `AppWidgetResizeFrame`; one resized to 1×1 becomes a Folder. A multi-page Area takes sideways swipes ahead of the Workspace (`GroupPageSwipeController`).
- `Workspace` accepts drops of shortcuts and native Folders onto Areas. Configured shortcut and widget results are inserted through `ModelWriter`'s ordered collection transaction.
- `FolderNestingRules` and `FolderNestingRecovery` treat an Area as a valid root for nested Folders. A Folder inside a Folder or Area that drops to one item is replaced by it (`NestedFolderCollapse`).
- `CollectionLongPressMenu` lists Convert, Auto Add Apps and Uninstall Contents for both, plus Customize (which holds Cover Mode) for Folders. Folder-only nesting and promotion rows are in the Auto Add Apps popup (`SmartRuleDialog`).
- `AreaBackupCompatibility` exports Areas as native Folder rows with a `lunchheir_areas.json` sidecar.
- Grid-size migration does not handle `ITEM_TYPE_GROUP` and removes such rows (read from `GridSizeMigrationDBController`, not reproduced).

## Execution stages and acceptance gates

### Stage 1 — Area as an interactive always-open Folder
- [ ] Replace GroupView's shortcut-only rendering assumptions with a native collection child surface that supports child click, long-press, drag-out, reorder, and drop-in. Shortcut child drag-out and drag insertion/reorder use Lawnchair's native Workspace drag lifecycle. Configured shortcut-provider drops now route through `PendingAddShortcutInfo` and `Launcher.completeAddShortcut` into the Area's ordered transaction; device verification remains pending.
- [ ] Add Workspace drop acceptance for Area app children and fully atomic source/target model/database updates. Native Workspace hover/drop routing is implemented. Target-side collection inserts/reorders and widget inserts are transactional, validate affected rows, and publish callbacks only after commit. Area-to-Area moves now update both ordered parent collections and all affected child rows in one ModelWriter transaction; success/reload and partial-batch rollback tests cover both parents. Area-to-Workspace extraction now commits the moved item row and source rank compaction in one transaction; success/reload and failure rollback tests cover it. Area↔native-Folder child moves now share one cross-parent SQLite transaction. Folder rows retain native rank ordering (FolderPagedView remains the layout authority); Area rows use span-aware local grid placement. (Code and `ModelWriterCollectionPersistenceTest` are present; that test is outside the unit-test source set CI compiles, see the [test matrix](phase0-architecture-test-matrix.md).) Source and target parent lists/callbacks update only after commit. Device verification remains pending.
- [ ] Preserve whole-Area movement when the drag starts on the Area surface rather than a child. The surface now uses Lawnchair's native workspace long-click listener and GroupView pre-drag menu; device verification remains.
- [ ] Normalize child ranks and local coordinates on insert, remove, reorder, load, and restore. Insert/remove/reorder normalize and persist them; load sorts by saved rank (`CollectionInfo.LOAD_ORDER`, `CollectionLoadAndOrderTest`); restore verification remains.
- [x] Define overflow behavior that never hides persisted items: overflow goes on further Folder pages (this replaced the earlier vertical scrolling), with `GroupViewTest` coverage. Device gesture verification remains pending.
- [ ] Add regression tests for drag cancellation, child extraction, cross-profile identity, drop-in, reorder, model reload, and rollback. Added focused tests for pre-drag cancellation, detached-child restoration, accepted pending shortcut types, insertion order, and child attachment. ModelWriter tests now cover Area-to-Area commit/reload and rollback across both parents. ModelWriter tests now cover both Area↔Folder move directions, model reload of both parents, and late target-row failures rolling back both parents. End-to-end shortcut configuration, cross-profile UI, and device tests remain.

### Stage 2 — Nested native Folders in Areas
- [x] Extend Area child validation and renderer to host FolderIcon/Folder without flattening.
- [ ] Implement cycle/depth/capacity preflight and transactional reparenting. Depth/cycle checks and transactional Area moves exist; `FolderNesting` still moves the Folder and compacts the old parent in separate writes.
- [ ] Preserve child Folder ID, contents, rules, options, profile identity, and ordering through reload/conversion. Conversion keeps child rows; reload and device verification remain.
- [ ] Add nested-folder interaction and deletion tests. The code accepts FolderInfo children, renders native FolderIcon views inline, routes child drag through the native Workspace lifecycle, preserves nested Folder identity/contents, and treats Area as a root in FolderNestingRules/recovery. Unit coverage covers Area-rooted Folder subtrees and app-content flattening; open/close, cross-Area drag, deletion, reload, and device tests remain.

### Stage 3 — Hosted Widgets in Areas
- [x] Extend collection child model and loader to allow LauncherAppWidgetInfo. GroupInfo, LoaderCursor, FolderNestingRules, ModelWriter, and focused span/recovery tests now cover widget children.
- [ ] Complete widget add/configure/bind, parent-local placement, drag, host lifecycle, and removal. These paths are wired through Workspace and Launcher, and Area and widget resize frames are enabled; device/configuration lifecycle verification remains. Deleting a whole Area or Folder does not release its widgets' host IDs.
- [ ] Preserve widget IDs/provider/profile/spans through backup and restore; test host ID remapping and missing providers.
- [x] No database migration is currently required; the existing Favorites schema already stores widget IDs, provider, spans, container, rank, and local coordinates.

### Stage 4 — Native Folder parity
- [x] Reuse the shared nested collection/widget child infrastructure in Folder, including configured hosted widgets.
- [x] Preserve FolderPagedView pagination and native floating open/close behavior with span-aware widget pages and native AppWidgetResizeFrame resizing.
- [x] Load persisted Folder widgets through WorkspaceItemProcessor and FolderNestingRules; recover invalid parent/span rows to desktop without deleting widget identity.
- [x] Add regression coverage for Folder widget acceptance, span-aware packing, page overflow, and invalid-span recovery.
- [ ] Complete device-level widget configuration, drag, resize, and provider-removal verification.

### Stage 5 — Menus and operations
- [x] Inventory the native Folder long-press actions and preserve Cover Mode and Folder-to-Area conversion.
- [x] Compose one shared contextual action list for Folder and Area using Lawnchair's native OptionsPopupView. Show only the applicable conversion action, plus Auto Add Apps and Uninstall Contents on both.
- [x] Keep Auto Add Apps as a compact second-level criteria surface with Type/category, Developer/package prefix, app name, Install Date, and learn-from-examples criteria. Keep Folder-only nesting and promotion actions conditional on FolderInfo.
- [x] Traverse nested collections safely and list the apps in a checklist using Lawnchair's app rows (`CollectionUninstall`). Selected apps go through Lawnchair's uninstall flow, so Android asks about each; with root they are uninstalled in one step without the system prompt. System apps are reported by the uninstall flow. Collections and widgets are never deleted.
- [x] Cover Folder/Area action parity, contextual visibility, and the shared native drag threshold with focused regression tests.

### Stage 6 — Backup/restore interoperability
- [x] Implement the native-Folder export transform for Area parent rows and a versioned sidecar that restores Area type and workspace footprint.
- [x] Export hosted and custom widget children without rewriting their widget IDs, provider components, profile IDs, spans, options, or restore flags.
- [x] Reject unsupported child types and invalid Area-local widget placement before the destination backup is opened or truncated.
- [x] Restore Area sidecar metadata into the staged database before writing the marker-last restore-ready file.
- [ ] Verify widget host ID remapping and missing-provider behavior on device and across supported Lawnchair restore targets.
- [ ] Verify grid migration, nested folders, profiles, ranks, and Area-local coordinates on device. Grid migration currently removes Area rows (see source findings), so it needs a fix first.

## Verification protocol

For each stage:
1. Inspect the full current implementation and all direct callers before changing shared APIs.
2. Update focused unit/instrumentation tests alongside code and update the authoritative roadmap.
3. Run Spotless, focused tests, and the relevant debug build. Run full repository CI where available.
4. Inspect the complete diff against the stage's starting SHA; no unrelated workflow/version changes.
5. Open a focused PR, report CI independently from mergeability, and fix post-merge failures forward.

### Stage 7 — Website and PWA widgets

- [x] Add a native AppWidgetProvider that renders a cached page snapshot inside the same hosted-widget infrastructure used by Folder and Area children.
- [x] Add a configuration activity for HTTPS URLs, PWA manifest start-URL discovery, and explicit tap-to-select DOM elements. An empty selection means the full page.
- [x] Open the live page in a full-screen WebView when the widget is tapped. JavaScript is enabled for modern sites, but no JavaScript bridge is exposed; file/content access and mixed content are disabled.
- [x] Validate HTTPS URLs and reject loopback, unspecified, link-local, multicast, and unsafe navigation targets. Revalidate DNS answers before rendering.
- [x] Refresh previews on an unmetered hourly WorkManager schedule and immediately after configuration; snapshots are atomically replaced and regenerated after restore.
- [x] Include widget URL, title, and selected selectors in Lunch Heir layout backups. Snapshot images remain disposable cache data.
- [ ] Add instrumentation coverage for real WebView lifecycle, provider configuration, and host-ID restore on supported Android versions.

## Explicit non-goals for these stages

- A live WebView cannot be embedded in RemoteViews. Website/PWA entries use a native hosted widget snapshot and open a full-screen, isolated WebView for live interaction.
- Cloud-based inference or any network-dependent smart population baseline.
- A custom interaction language or custom drag engine that diverges from Lawnchair.
