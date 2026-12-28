# SmartFolderFiller invocation and refresh lifecycle audit

> **Superseded.** This audit describes commit `1c15ad01`; most of its gaps have since been closed. Current behavior is in the "Smart population" section of [groups.md](groups.md) and in `SmartFolderFiller.kt`. (Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update.)
>
> Current callers: `PackageUpdatedTask` (OP_ADD), `SmartRuleDialog` (manual add and rule changes, Folders and Areas), `Folder` (on open), `Launcher` (after a successful app launch), and `SmartFolderRefreshWorker` / `SmartFolderRefreshManager` (every six hours, deferred to the next model bind if the model is not loaded; scheduled in `LawnchairApp`).
>
> Of section 4: items 1, 3 (Folder open; an Area has no open event), 4, 5, 7, 9 and 10 are implemented, and 8 covers drag-out and Area child removal. Still open: item 2 (no reconciliation at startup), item 6 (OP_UPDATE does not run the filler). Area fill also stops at `spanX × spanY` items.

Audit baseline: Lunch Heir 16-dev at 1c15ad01df4143a6a4ca196f447e719a8acc06f9.

## 1. Complete invocation inventory

The current SmartFolderFiller call graph has only these production entry points:

| Entry point | Trigger | Scope |
|---|---|---|
| PackageUpdatedTask.execute | OP_ADD package event | Calls addNewlyInstalledApp once per package, for the event's UserHandle, on the model thread. Scans all loaded FolderInfo and GroupInfo with a saved smartRule. |
| SmartRuleDialog.apply | User selects/changes a rule in the Folder smart-rule dialog | Calls fillFolder once for that FolderInfo and writes its rule. |
| SmartRuleDialog.addApps | User manually selects apps in the Folder editor | Calls addApps for the chosen items; if a rule already exists, it may learn from the examples after Keep. |

There is no other production caller of fillFolder or addNewlyInstalledApp in the audited tree.

## 2. Trigger coverage

### App install

PackageUpdatedTask invokes the filler only inside its mOp == OP_ADD block. It is correctly called on the model thread and receives the package's Android UserHandle. The filler gets the first launchable activity for the package, derives app facts, scans loaded FolderInfo and GroupInfo, evaluates the saved rule, and adds the app if not already present.

Gaps:
- OP_UPDATE is not wired to the filler. PackageUpdatedTask explicitly treats OP_UPDATE as a newly available APK for promise-app resolution, and its comment notes system apps can send OP_UPDATE when enabled. A package becoming newly available through this path will not be filed into matching smart collections.
- The filler sees only collections currently present in BgDataModel. It is not a full reconciliation pass for apps already installed before a rule is set, except when the user explicitly applies a rule through SmartRuleDialog.
- It uses only the first LauncherActivityInfo returned for a package, intentionally treating a package/profile as one app. Confirm this matches the desired multi-activity policy.

### Launcher startup / process recreation

No SmartFolderFiller invocation is present in LawnchairApp.onCreate, LauncherAppState initialization, LauncherModel loader completion, or the startup binding path. Existing rules are not reconciled against all installed apps on startup.

### Folder open

Folder.open/animateOpen and FolderPagedView binding do not call SmartFolderFiller. Opening a Folder does not refresh its contents.

### Area/Group display

GroupView and ItemInflater only render existing GroupInfo children. There is no Group editor/rule application path and no Group open/start refresh. Group can receive OP_ADD additions if it already has a persisted smartRule (for example, carried over during Folder promotion), but cannot be configured or manually populated through the audited dialog.

### App launch

Launcher activity/resume and workspace app-launch paths do not call SmartFolderFiller. Launching a member app does not trigger a refresh.

### Periodic refresh

There is no SmartSyncWorker or smart-fill PeriodicWorkRequest in Lunch Heir. WorkManager usage found in this tree belongs to DailyBackupManager/DailyBackupWorker. No six-hour reconciliation is scheduled.

### Package update, disable, uninstall, and profile events

- OP_UPDATE refreshes package metadata and resolves promises but does not invoke SmartFolderFiller.
- OP_REMOVE deletes matching app rows from launcher data; it does not record a user exclusion. That is appropriate for uninstall itself, because an uninstall is not necessarily a request to exclude a future reinstall.
- OP_USER_AVAILABILITY_CHANGE updates workspace items for a profile but does not invoke the filler.
- A reinstall that arrives as OP_ADD is considered again by the filler; a persisted exclusion can suppress it.

## 3. User-removal exclusion coverage

### Folder

Folder.onDropCompleted records an exclusion only when:
- the drag succeeded;
- the drag originated inside this Folder;
- the drop target is not this Folder;
- the Folder is not an app-drawer Folder;
- more than one item remains;
- the dragged item is WorkspaceItemInfo;
- a valid SmartRule exists and targetPackage is non-null.

It updates FolderInfo.smartRule through ModelWriter. This correctly distinguishes a deliberate drag-out from a temporary failed drag. If the last item is removed, the Folder is deleted/replaced instead, so there is no remaining rule to exclude from.

Gaps:
- Exclusion identity is package-only even though matching identity is package + UserHandle. Removing an app from one profile can exclude that package in another profile.
- This path covers drag-out, not every possible explicit removal route. Any future editor remove action must use the same exclusion API.
- There is no corresponding GroupInfo child removal path. Current GroupView redirects long-press of every child to the parent Group, so an individual child cannot be deliberately dragged out through the Area surface.

### Group

GroupInfo has no explicit member-removal UI, no drag-out exclusion handler, and no rule editor. A Group with a saved rule may re-add an app after it is removed through another code path, because no profile-aware exclusion is recorded.

## 4. Required implementation

1. Create one shared refresh coordinator over CollectionInfo, not separate Folder and Area engines.
2. Run an initial additive reconciliation after the launcher model has loaded and installed apps/profiles are available.
3. Run refresh when a Folder opens and when an Area editor/display is entered, with debounce to avoid repeated work.
4. Run after app launch according to the product lifecycle contract; do not refresh synchronously on the UI thread.
5. Schedule unique six-hour periodic WorkManager work. It must be idempotent, constrained appropriately, and safe across process death.
6. Invoke the same reconciliation for OP_ADD and newly available OP_UPDATE events, while excluding ordinary metadata-only updates if unnecessary.
7. Keep app membership and exclusions profile-aware using persisted profile serials.
8. Route every explicit member removal through a shared exclusion mutation before removing the item.
9. Provide the same rule editor, manual add, Learn, and Undo/Keep semantics for Folder and Area.
10. Fix rank persistence in the filler before adding more refresh triggers; otherwise periodic population can produce unstable order after reload.

## 5. Acceptance tests

- OP_ADD files an eligible app into a matching Folder and Area exactly once.
- OP_UPDATE newly enables a system app and files it exactly once.
- Startup reconciliation fills missing eligible apps without duplicates.
- Folder-open and Area-entry refresh are debounced and do not block UI.
- App launch triggers background refresh only once per configured policy window.
- Six-hour periodic work is unique, survives process death, and does not duplicate children.
- Same package in personal/work profiles is independent for membership and exclusions.
- Dragging a child out of Folder persists exclusion; failed drag and drag back do not.
- Removing an Area child persists exclusion and the app is not re-added on next refresh.
- App uninstall removes the item without accidentally creating a user exclusion; reinstall behavior follows the explicit exclusion state.
- All refresh paths preserve contiguous rank and stable child order.

## Sources inspected

- src/com/android/launcher3/model/PackageUpdatedTask.java
- src/com/android/launcher3/Launcher.java
- src/com/android/launcher3/LauncherModel.kt
- src/com/android/launcher3/folder/Folder.java
- lawnchair/src/app/lawnchair/folder/SmartFolderFiller.kt
- lawnchair/src/app/lawnchair/folder/SmartRuleDialog.kt
- lawnchair/src/app/lawnchair/backup/DailyBackupManager.kt
- lawnchair/src/app/lawnchair/backup/DailyBackupWorker.kt
