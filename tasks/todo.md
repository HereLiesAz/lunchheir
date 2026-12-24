# Active implementation tasks

**Target:** `16-dev` in `HereLiesAz/lunchheir`

## 1. Repair the current build break

- Fix the Java lambda capture in `Workspace.onDrop` for Area child extraction. The dragged item reference is reassigned earlier in the method, so capture its final identity before using it in `removeIf` and the completion callback.

## 2. Finish native Folder and Area menu unification

- Replace the duplicated Folder/Area long-press option construction with one shared contextual menu composition.
- Preserve every existing native Folder action, including Cover Mode and Folder-to-Area conversion.
- Preserve Area-to-Folder conversion.
- Expose Auto Add Apps and Uninstall Contents on both presentations.
- Keep Folder-only nesting and promotion actions available only where applicable.
- Keep Lawnchair's native OptionsPopupView and pre-drag threshold behavior.
