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
