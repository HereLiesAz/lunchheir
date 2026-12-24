# SmartFolders → native Lunch Heir: roadmap

## Product direction (authoritative)

Lunch Heir absorbs **all SmartFolders capabilities into the launcher itself**. This is a native implementation, not a permanent integration, companion-app dependency, or launcher-to-widget hand-off. SmartFolders is the behavioral and feature reference. The end state is that users get the complete collection experience from Lunch Heir without installing or running the separate SmartFolders app.

The governing collection model has two user-facing presentations:

- **Folder** — a conventional, openable/collapsible launcher folder.
- **Area** — an always-visible, inline collection on a workspace page; it does not collapse and does not paginate.

They are two presentations of the same native collection concept. A Lawnchair folder must be convertible into an Area, and an Area must be convertible back into a Lawnchair folder. Conversion must preserve identity where possible, title, item membership, item order, supported item types, and user-authored smart-fill rules. It must be reversible and must not silently discard items or settings.

**Do not reinterpret this as keeping SmartFolders as a separate app or merely syncing folders into it.** Remove the separate-app dependency once native parity and migration are complete.

## Current Lunch Heir baseline (verified on 16-dev)

The project is not starting from zero. Preserve and audit these existing implementation points before designing replacements:

- `FolderInfo.smartRule` is persisted through the Favorites database as JSON. `GroupInfo.smartRule` is persisted as well.
- `SmartRule` already supports Play categories, Flowerpot categories, package-prefix matching, name matching, exclusions, and learning from manually added apps.
- `SmartFolderFiller` can enumerate installed launchable apps, fill a Folder from its rule, and add matching apps to both `FolderInfo` and `GroupInfo` when invoked for an install.
- `SmartRuleDialog` exposes manual app selection, category selection, learning, name matching, nested-folder actions, Group promotion, and turning the rule off.
- `GroupInfo`, `GroupView`, and `GroupPlacement` provide a native non-collapsing workspace collection, and `GroupPromotion` converts an eligible desktop Folder into a Group while carrying its title and smart rule.
- `FolderNesting` is present, but its own source describes one-level nesting. It does not yet meet SmartFolders' maximum depth of four.

These are verified source facts, not proof of complete parity. In particular:

- A Group is the nearest existing Area-like concept, but it is not yet a full SmartFolders Area implementation or a unified Folder/Area model.
- No reverse Group/Area → ordinary Folder conversion has been established by this audit.
- `GroupInfo.add` accepts `WorkspaceItemInfo` only. `GroupPromotion` derives its transferred contents through `FolderInfo.getAppContents()`; therefore non-app folder contents and nested collection structure need explicit preservation tests before treating promotion as lossless.
- Smart-rule persistence and install-time matching exist, but the SmartFolders refresh lifecycle, user-removal exclusions, smart learning, and auto-population semantics must be compared end-to-end. Do not assume the launcher implementation already matches the separate app.
- No native Area surface, shared collection management experience, or SmartFolders data migration has been established yet.

The first implementation work should therefore be a parity/gap audit and safe extension of these existing classes, not a wholesale rewrite or a second competing smart-fill engine.

## Feature contract

### 1. Native collections and two-way conversion

- Use a single Lunch Heir-owned collection model with a presentation mode (FOLDER or AREA) rather than maintaining unrelated folder and area data stores.
- Integrate with Lawnchair's existing FolderInfo, model/database, drag-and-drop, workspace rendering, and backup flows.
- Convert existing Lawnchair folders into Areas.
- Convert Areas into normal Lawnchair folders.
- Provide an explicit, discoverable conversion action; never make conversion destructive or implicit.
- Preserve title, ordered contents, nested relationships, layout settings, smart-fill configuration, and supported app/shortcut/widget/web entries.
- Define deterministic handling for incompatible content during conversion. Explain any unavoidable limitation before conversion and retain recoverable data.
- Make conversion transactional and idempotent; guard against duplicate rows, orphaned children, cycles, and partial writes.
- Support nested collections with a hard depth limit of four and cycle protection.

### 2. Folder experience

Reproduce the SmartFolders folder behavior natively:

- Folder management/listing and per-folder settings.
- Paginated folder contents by default, with swipe and page dots; optional scrolling.
- Configurable rows and columns per page.
- Native launcher open/close interaction and polished folder surface.
- Add, remove, reorder, move, and batch-select items.
- Drag items between collections; drag onto a folder/collection to move into it.
- Support apps, legacy shortcuts, and (in the later web phase) hosted widgets and web/PWA entries.
- Empty folder affordance that exposes the native app picker/add flow.
- Style controls for Material You colors, radius, icon scale, and labels.

### 3. Area experience

Reproduce SmartFolders Areas as native workspace objects:

- Areas are literal regions on a workspace page, not folder icons.
- Areas never collapse and do not paginate.
- Scrolling is opt-in and off by default.
- Render a configurable grid, up to six columns on the home-screen surface (editor may allow up to twelve).
- Apps, shortcuts, and nested collections appear directly in the Area.
- Area moves as a single workspace object; children retain their relative positions.
- Support the same add/remove/reorder/move interactions and smart population as folders.
- Provide an empty-state add affordance.

### 4. Content-driven smart population (folders AND areas)

Both presentation modes must be able to derive and maintain their contents from the items already inside them, following SmartFolders' smart-folder behavior. This is a core requirement, not a folder-only feature.

- Allow a user to choose a population kind/rule (for example games, video, photography, developer tools, or another supported category).
- Infer/suggest a category and title from the current members.
- Use current members and the title/rule as mutual signals to suggest additional installed apps.
- Keep the population live: evaluate when a collection is opened, after an app launch, and on a periodic schedule (SmartFolders currently checks every six hours).
- Add matching apps; do not silently remove existing members.
- Treat an explicit user removal as an exclusion so the same app is not immediately re-added by automation.
- Allow manual additions and edits without disabling smart population.
- Make smart-fill available equally to Folders and Areas, regardless of presentation.
- Keep the on-device heuristic path private, offline, deterministic/testable, and always available.
- Any optional cloud/LLM refinement must be opt-in, require the user's own credentials, clearly disclose what inventory data leaves the device, and fail back to the on-device result without breaking collection behavior.

### 5. Unified editing and management

- Bring SmartFolders' collection screens, per-collection settings, and app-wide settings into native Lunch Heir surfaces.
- Provide a native management screen listing all Folders and Areas, newest-created/updated first, with collection-specific settings on each collection's own screen and launcher-wide options in launcher Settings.
- Keep collection-specific options with that collection; launcher-wide options belong in launcher Settings.
- Provide a native app picker with search, grid selection, multi-select, and drag-to-add.
- Support long-press drag between items, collections, and workspace destinations.
- Support batch operations that make sense for launcher-owned items.
- Ensure accessibility, keyboard/focus navigation where applicable, and responsive layouts.

### 6. Additional SmartFolders capabilities

Absorb the remaining non-web capabilities where they make sense in a launcher-owned implementation:

- Batch operations for collection contents, including uninstalling contained apps with the required Android system confirmation for each app.
- APK backup and reinstall flows, subject to Android install permissions and platform policy; preserve the system-confirmation fallback.
- Optional root-assisted operations (Magisk/KernelSU) only where they add real value, with timeouts and safe fallback to ordinary Android system dialogs. Root must never be required for normal collection use.
- Optional Smartspacer integration for Folder contents as At a Glance cards where the companion app is installed; treat it as an optional display/launch integration, not a dependency. Respect that these cards cannot accept drops.
- Replace the old third-party drag/drop probe with native launcher drag/drop diagnostics and regression tests; do not retain an overlay permission solely for a diagnostic that is no longer needed.
- Retain or deliberately replace SmartFolders' daily release-update check/notification only if it fits Lunch Heir's own release/update policy; this is app-wide infrastructure, not a collection-model dependency.

### 7. Migration and compatibility

- Read existing Lawnchair folders directly as native collections; no backup-file sync loop.
- Provide a one-time import/migration path for SmartFolders data and settings, including folder/area membership, ordering, styling, smart rules, exclusions, nested content, and supported item metadata.
- Preserve a recoverable backup before migration; make repeated migration safe.
- Keep existing Lawnchair backup import working and extend Lunch Heir backup/restore for the unified model.
- Document unsupported or lossy legacy items and offer an export/recovery path.
- Retire SmartFolders-specific cross-app synchronization and hand-off only after native parity, migration, and regression tests are verified.

### 8. Hosted widgets and web/PWA content — LAST

Do not start this phase until native folders, areas, conversions, smart population, editing, and migration are complete and tested.

Then bring over the remaining SmartFolders content capabilities:

- Hosted Android app widgets as collection contents.
- HTTPS websites and PWAs as collection contents.
- Whole-site entries and user-selected page elements.
- Web/PWA preview snapshots on supported home surfaces, refreshed under documented network/battery constraints.
- Live WebView content when a folder or Area is opened.
- Safe URL validation, cleartext/network restrictions, timeouts, and no unsafe JavaScript bridge.
- Explicitly account for Android RemoteViews limitations: a standard home-screen widget cannot embed a live WebView or another widget. Implement the native launcher surface instead of pretending those limitations do not exist.
- Preserve reordering/removal and make the UI clear about which content types can be launched, previewed, or edited.

## Delivery phases and acceptance gates

| Phase | Scope | Exit criteria |
|---|---|---|
| 0. Audit and architecture | Inventory SmartFolders behavior/data; map it to Lawnchair's model, workspace, persistence, settings, and backup architecture. | A reviewed capability map, migration plan, and tested collection-model design. |
| 1. Native collection foundation | Unified model, persistence, rendering hooks, item identity/order, transactional conversion primitives. | Model tests prove Folder ↔ Area conversion preserves supported state and is safe to repeat. |
| 2. Folder/Area parity | Native Folder and Area surfaces, layouts, picker, drag/edit flows, settings, nested collections. | Core SmartFolders folder/area behavior works without the SmartFolders APK. |
| 3. Smart population | Content-derived title/category, user-selected rules, additive matching, exclusions, refresh triggers, offline engine. | The same smart-fill tests pass for Folder and Area presentations; removals stay removed. |
| 4. Additional capabilities | Batch app operations, optional root assistance, Smartspacer cards, native drag diagnostics, update-policy decision. | Optional integrations do not become runtime requirements; Android restrictions and fallback paths are tested. |
| 5. Migration and backup | Import existing SmartFolders data, Lawnchair folder conversion, backup/restore, rollback/recovery. | Existing users can migrate without losing collections or items; repeat/restore tests pass. |
| 6. Parity cleanup | Remove cross-app dependency, sync hand-off, obsolete toggles/design remnants; docs and UX polish. | Lunch Heir works independently and SmartFolders is no longer needed for collection functionality. |
| 7. Widgets and web/PWA (last) | Hosted Android widgets, Folder/Area widget faces, websites/PWAs, snapshots and live web surfaces. | Content-type-specific safety, lifecycle, performance, and platform-limit tests pass. |

## Non-negotiable invariants

1. Lunch Heir owns the feature and its data. SmartFolders is not a runtime dependency.
2. Folder and Area are interchangeable presentations of one collection model.
3. Conversion works in both directions, preserves data, and is safe to repeat.
4. Smart population works for both Folders and Areas, deriving suggestions from their existing contents.
5. Smart population is additive; user removals are respected.
6. PWA and hosted-widget work is the final implementation phase, not a prerequisite for native collections.
7. No phase is considered complete based solely on compilation; add model/unit tests and verify on-device behavior for workspace interactions.
8. Optional features such as root mode and Smartspacer must never become requirements for ordinary native Folder/Area use.\n8. Optional features such as root mode and Smartspacer must never become requirements for ordinary native Folder/Area use.
