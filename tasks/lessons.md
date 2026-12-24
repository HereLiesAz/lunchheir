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
