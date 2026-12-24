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
