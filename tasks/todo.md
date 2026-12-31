# Active implementation tasks

No active implementation tasks remain in the current approved PWA widget scope.


## 2026-12-25 — Folder conversion, drag-nesting, smart-rule crash

- [x] Folder→Area no longer reports "changed" for loader-renumbered ranks
- [x] Folder dragged onto folder nests; lingering 1s makes the target step aside
- [x] Smart-rule and "Put inside folder" dialogs no longer crash
- [x] Nested folders draw a preview glyph and survive the open animation
- [ ] CI build and tests
- [ ] On-device: nest, open the nested folder, convert to Area, star button

Review: not compiled locally (no Android SDK).


## Unit tests in CI (2026-12-25)

- [x] Wire the fork's tests into `testLawn*UnitTest`
- [x] Recover widgets left in an unknown container
- [x] Add Launcher3's Dagger test harness so the three excluded test files run
- [x] Size and draw areas with the Folder grid (`FolderGridOrganizer`, Folder settings)

Review: full CI command run locally before push.

## Folder drag behaviour everywhere

- [x] Open folder: a drop keeps its new position instead of snapping back.
- [x] Open folder: app held over app makes a folder inside; over a folder, adds to it.
- [x] Area: icons move out of the way; app held over app makes a folder; over a folder, adds to it.
- [x] Area: a drop lands anywhere within its bounds, not only near a cell centre.
- [x] Tests: `CollectionMergeTest`, `GroupViewTest.openGap_*`.
- [ ] Not verified on a device.

## 2026-12-25 — Areas: no refusals, pages, background

- [x] Area takes the best block covering the folder's cell, growing any direction
- [x] Icons never overlap; overflow is on swipeable pages
- [x] Folder-shaped background; opacity and outline under Folders & groups
- [ ] Device check: the pile of unlabelled icons in the 2026-12-25 screenshot (not reproduced)

## 2026-12-26 — Folder dialogs

- [x] Uninstall Contents lists the apps
- [x] Dark-theme dialog text is readable
- [x] "Turn off" / "Take this folder out" only when they can do something
- [ ] Confirm on device

## 2026-12-26 — Root actions

- [x] Recents, notifications, quick settings: root command before the accessibility service
- [x] Uninstall Contents: multi-select removal with root
- [x] Notification dots: root grants listener access
- [ ] Confirm on a rooted device

## 2026-12-26 — Area drag leftovers

- [x] Drops into an Area remove the drag image (frozen icons, blank icons under labels)
- [x] Long-press on an Area beats the workspace's wallpaper menu
- [ ] Confirm on device
- [ ] Open: stacked/side-by-side Areas touch with no gap; two Areas in the screenshots look empty

## 2026-12-27 — Upstream merge (glass & blur)

- [x] Merge `LawnchairLauncher/lawnchair` `16-dev`; keep the fork's names and version overrides
- [x] Robolectric storage setup for `GroupViewTest` (folder background now checks all-files access)
- [ ] Confirm on device, including Areas with Glass & blur on
- [ ] Merge this PR with a merge commit, never a squash

## 2026-12-27 — Uninstall Contents reinvented uninstall

- [x] App rows are Lawnchair's `AppItem`; removal is `SecondaryDropTarget.performUninstall` (root still silent)
- [ ] Confirm on device, including picking several without root
- [ ] Open: Areas draw empty while their contents list is not

## 2026-12-27 — Areas on Lawnchair's Folder pages and widget resize

- [x] Area content is `FolderPagedView`; custom grid, paging, gap and widget-resize code removed
- [x] Resize frame (`AppWidgetResizeFrame`) for Areas
- [x] "Convert to folder" on the long-press menu of icons in an Area
- [x] Folder-creation ring and animation; icons move aside
- [ ] Confirm on device: resize, clipped icons, vanishing on hold, animation, move-aside, widget Areas (now paged, not scrolled)

## 2026-12-27 — Area screenshots after PR 109

- [x] Blank space, overlapping and cut-off icons: the home grid padded an Area like an icon
- [x] Icons stuck as colour circles: load high resolution
- [x] Resize frame didn't follow the Area; its menu covered it while resizing; menu label cut off
- [x] Areas holding folders or widgets convert both ways
- [x] A 1x1 Area becomes a Folder; a Folder with no room to grow stays one
- [ ] Confirm on device

## 2026-12-27 — Area paging swipes

- [x] Sideways swipes on or just beside a multi-page Area page it, ahead of the Workspace
- [ ] Confirm on device

## 2026-12-27 — Crash closing a folder that holds a folder

- [x] Spring folder animations accept a nested FolderIcon
- [ ] Confirm on device

## 2026-12-27 — Icons do not move aside while reordering

- [x] In folders and Areas, an icon the drag lingers on steps aside (Workspace dodge timing)
- [ ] Confirm on device

## Nested folder collapse (2026-12-27)

- [x] A nested folder with one item is replaced in its parent, not on the Workspace
- [ ] Device check: the FolderIcon crash folder's real contents

## Area paging swipes (2026-12-27)

- [x] Swipes that start on an Area's pages reach them
- [ ] Device check

## 2026-12-27 — Grid limits, order, icons, menu

- [x] Folder column and row sliders go one past the home screen's (PR 116)
- [x] A rearranged folder saves every rank; Areas load full-resolution icons (PR 117)
- [x] Auto Add Apps is the small long-press popup (PR 117)
- [x] The loader reads rows by rank, so saved order survives a restart (PR 118)
- [ ] Confirm on device
- [ ] Open: apps and folders disappearing (cause unknown; needs a backup)
- [ ] Open: feed not showing with AIDL bridge (needs the Google app version)

## 2026-12-28 — Documentation update

- [ ] User-facing and behaviour docs match the code
- [ ] Design and audit docs carry their real status
- [ ] In-code documentation matches the code

## 2026-12-30 — Apps disappearing from groups

- [x] A refresh no longer removes apps from a group
- [ ] Confirm on device


## Central Upstream Sync hand-off (2026-12-31)

- [x] Keep the daily schedule, release push filters, and manual dispatch triggers, but remove obsolete `WORKFLOWS_GATEWAY_URL`/OIDC dispatch from both central target trackers (`upstream-sync.yml` and `android-github-release.yml`).
- [ ] Verify the central Upstream Sync run and its target check after the tracker is merged.

## Upstream sync compile repair (2026-12-31)

- [x] Update `PackageUpdatedTask` to pass the current `ModelTaskController` to `LawndeckManager.addNewlyInstalledApp` after the upstream API signature change.
- [x] Verify the full 16-dev CI build: [run #53048871432](https://github.com/HereLiesAz/lunchheir/actions/runs/53048871432) passed on JDK 21; central signed Android GitHub Release [run #53048878487](https://github.com/HereLiesAz/workflows/actions/runs/53048878487) also passed.


## Results review — LawndeckManager API repair (2026-12-31)

- PR #127 merged the Java call-site update to the current Kotlin `ModelTaskController` signature.
- Full 16-dev CI passed on JDK 21; the central signed release build and release publication completed successfully.
