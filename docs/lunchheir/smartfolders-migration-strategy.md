# SmartFolders data migration and rollback strategy

> **Status note.** Checked against the source on 2026-12-28 (`0320f18cde`). No tests or builds were run for this update. This is still a contract: no importer, migration journal or rollback exists in Lunch Heir. SmartFolders' side was not re-checked. Since it was written, Lunch Heir gained hosted widgets in Folders and Areas, a website/PWA widget, depth-four nesting and profile-aware exclusions, so "unsupported until Phase 7" now means only that nothing maps the source payload to them. There is also no per-collection config to receive rows, columns, style or autoName: `collectionConfig` currently holds only conversion metadata.

**Status:** Phase 0 migration contract. No runtime importer or cross-app dependency is added by this document.

## 1. Source format and access boundary

The authoritative SmartFolders layout source is LayoutBackup JSON:
- current version is 2;
- version 1 is accepted and has no areas array;
- version 2 contains folders and areas;
- Folder and Area items are recursively serialized;
- LayoutStore writes files atomically to filesDir/smartfolders/layout.json;
- timestamped backups are stored under filesDir/smartfolders/backups, newest first, retaining ten;
- LayoutStore.restore validates a selected file, backs up the current live layout, then replaces it;
- an unreadable/newer live layout is moved aside and the newest readable internal backup is used by SmartFolders.

Lunch Heir cannot read SmartFolders' private filesDir. There is no export action in the audited SmartFolders source tree. A one-time import therefore requires a user-mediated export file. Add an explicit Export layout action to SmartFolders that uses ACTION_CREATE_DOCUMENT and writes LayoutBackup.toJson(snapshot) as application/json. Lunch Heir imports that user-selected JSON through ACTION_OPEN_DOCUMENT. Do not depend on shared private storage, root access, direct database access, package visibility, a content-provider handshake, or the SmartFolders APK at runtime.

The importer accepts a single JSON snapshot, not SmartFolders' private backup directory. The user may select any timestamped layout-N.json backup or the live layout.json after exporting it.

## 2. Version and parser policy

- Accept version 1 and version 2.
- Version 1 imports folders only.
- Version 2 imports folders and areas.
- Reject version 0, missing version, and versions newer than 2 with an actionable error.
- Validate the entire JSON tree before any database write.
- Validate required fields, enum values, item types, unique source IDs, and recursive depth.
- Preserve the original source bytes and SHA-256 digest.
- Do not silently inherit SmartFolders' lossy parser behavior: its current parser drops invalid Web URLs and throws for unknown item types. Lunch Heir must retain unsupported raw item JSON in the migration report/journal and require explicit user acknowledgement or skip the affected item without deleting the source payload.
- A malformed entity must not invalidate unrelated entities unless the snapshot's structure or identity graph cannot be safely interpreted.

## 3. Source-to-native mapping

### Collection parent

| Source field | Native target |
|---|---|
| Folder.id / Area.id | Persist as legacySourceId in collectionConfig/migration journal; never use as Favorites _id. |
| Folder.name / Area.name | Favorites title. |
| Folder.autoName | FolderConfig.autoName; retain on reverse conversion. |
| Folder.updatedAt / Area.updatedAt | Migration metadata only; do not overwrite launcher modified timestamps. |
| Folder.launcherId | Candidate match for an existing native row, after validating the prefix, row ID, and current itemType. Not authoritative by itself. |
| Folder.placement / Area.placement | Favorites container, screen, cellX/Y and parent spanX/Y after collision and bounds validation. |
| Folder.config | Versioned FolderConfig: rows, columns, paging mode, style. |
| Area.config | Versioned AreaConfig: rows, columns, scrollable, style. |
| Folder.smart | Native SmartRule category and exclusions. Area has no source smart rule in version 2. |
| Folder.items / Area.items | Ordered child Favorites rows, with parent ID in container and contiguous rank. |

Source style fields are ARGB integer values or null: background, labelColor, accent, cornerRadiusDp, iconScale, showLabels. Preserve null as inheritance, not zero/transparent. Validate iconScale and dimensions before writing.

### Item variants

| Source item | Native handling |
|---|---|
| App(packageName) | Resolve package and Android profile; create WorkspaceItemInfo with the correct launch component. Identity is package + profile serial. |
| Shortcut(packageName, shortcutId, label, intentUri) | Resolve pinned/deep shortcut for the selected profile. If unavailable but intentUri resolves safely, preserve as a legacy shortcut. Otherwise retain as unresolved source payload and report it. |
| Sub(Folder) | Recursively import a child Folder collection; preserve nested parent/child order and source IDs. Enforce depth 4 and cycle detection. |
| Widget(appWidgetId, spans) | Do not copy/reuse the source widget ID. Preserve the complete raw payload as unsupported until Phase 7 can allocate and bind a new host widget safely. |
| Web(widgetId, url, title, selectors, spans) | Validate and preserve the complete raw payload; defer native creation until Phase 7 Web/PWA support. |

AppPairInfo has no SmartFolders source equivalent and is not part of the import mapping. Existing native app pairs must remain untouched unless explicitly matched through a validated launcherId conversion.

### Profile ambiguity

SmartFolders App stores only packageName; it does not record Android UserHandle/profile. Lunch Heir identity is package + profile serial.

Resolution policy:
1. If exactly one profile has the package, use that profile.
2. If multiple profiles have it, mark the source item ambiguous and ask the user to choose a profile in the preview/review step.
3. If no profile has it installed, retain it as unresolved and allow retry after installation or skip.
4. Never duplicate one package-only source item into every profile.
5. Never use package-only exclusions to suppress all profiles. Resolve a source exclusion to one profile only when unambiguous; otherwise preserve it as a legacy ambiguous exclusion for review.

### Smart rules

Map source AppCategory to native Play-category matcher:
- GAME, AUDIO, VIDEO, IMAGE, SOCIAL, NEWS, MAPS, PRODUCTIVITY, ACCESSIBILITY map to their matching native categories.
- OTHER has no SmartFolders smart-rule equivalent and must not become a catch-all matcher.
- Excluded package names are profile-ambiguous. Resolve as above or retain for review.
- Preserve source rule JSON if its category is unknown or not supported by the current native rule parser.

## 4. Placement and collision policy

SmartFolders Placement uses container -100 for desktop and -101 for dock, plus screen, cellX/Y and spanX/Y.

- Map the documented container values to LauncherSettings.Favorites constants; reject any other container value.
- Preserve valid desktop placement if the target cells are free and the target grid supports the footprint.
- Preserve a Folder's dock placement only if the native Folder supports it and the slot is free.
- Areas must be placed on desktop. A source Area placement in the dock is invalid and requires a user-selected desktop location.
- If a screen ID is not present, create/allocate a valid workspace screen in the same transaction.
- If placement is occupied or outside the current grid, propose the nearest valid free placement in the preview. Do not silently overwrite existing workspace items.
- For a Folder nested under another Folder, placement belongs to the parent collection and local rank; do not interpret it as a workspace position.
- Keep source placement in migration metadata so rollback can restore the pre-import arrangement.

## 5. Matching existing Lawnchair folders

If Folder.launcherId is present and matches the strict format lawnchair:<numeric-id>:
1. Resolve the row by ID.
2. Verify that the row exists and is currently ITEM_TYPE_FOLDER.
3. Verify the source Folder contents/config can be merged without loss.
4. Reuse that row ID for the imported native collection and preserve child row IDs where a semantic match is unambiguous.
5. If any check fails, do not reinterpret the ID as an arbitrary row reference. Treat it as unmatched and show a conflict in the preview.

If no valid launcherId match exists, allocate a new Favorites parent ID. Store the source Folder/Area ID as legacySourceId to make repeat imports idempotent.

Areas have no launcherId in source version 2; match only through a prior migration journal or create a new parent.

## 6. Import flow

1. User chooses a JSON export via ACTION_OPEN_DOCUMENT.
2. Read the exact document bytes and compute SHA-256.
3. Parse v1/v2 snapshot and validate the entire source graph without mutating Launcher state.
4. Build an immutable import plan containing:
   - source digest/version;
   - source entity IDs and nested relationships;
   - existing launcherId matches;
   - proposed new parent/child row IDs;
   - profile resolutions and ambiguities;
   - supported/unsupported item counts;
   - workspace placements and conflicts;
   - rules, exclusions, styles, and source timestamps.
5. Show a preview: folders, areas, nested collections, apps, shortcuts, unresolved apps, ambiguous profiles, unsupported widgets/Web items, and placement conflicts.
6. Require explicit confirmation for skipped/unsupported/ambiguous content.
7. Capture a pre-import recovery snapshot of every existing Favorites row that will be changed, plus source config and relevant collection state.
8. Commit all imported rows, config, source mappings, and migration journal in one SQLite transaction.
9. Verify parent/child row counts, source-ID uniqueness, contiguous ranks, profile identities, placements, and supported item payloads before commit.
10. Reload the model only after commit and show a migration report.

A parse, validation, or transaction failure leaves the database and source file unchanged.

## 7. Idempotency and repeated imports

Persist a migration journal with:
- source SHA-256 and source version;
- import timestamp and result counts;
- each source entity ID mapped to its native parent ID;
- created row IDs and reused/updated row IDs;
- original row/config snapshots for reused folders;
- post-import row/config hashes used to detect later user edits;
- unresolved/unsupported source payloads.

Rules:
- Re-importing the same digest is a no-op and reports AlreadyImported.
- A different digest is not an automatic overwrite. Present a diff against existing source-ID mappings and require explicit update/merge or a separate import.
- Never create duplicates for an existing legacySourceId.
- If an existing native collection has been modified since the previous import, do not overwrite it silently. Offer a conflict report and explicit user choice.
- An interrupted transaction leaves no committed migration journal; the same file can be retried safely.

## 8. Rollback

### Transaction failure

The whole import is one SQLite transaction. Any insert/update/validation failure rolls back all new rows, reused-folder updates, config writes, and journal writes. No in-memory collection is mutated before commit.

### User-requested rollback after a successful import

Rollback is journal-driven and also transactional:
1. Verify every affected imported collection still matches its recorded post-import hash.
2. If an imported collection has changed since migration, refuse automatic rollback for that entity and export its current state for manual recovery.
3. Delete rows created by the import, deepest descendants first.
4. Restore exact pre-import Favorites rows/config for any reused or converted Lawnchair folder.
5. Restore original workspace placement and child ranks.
6. Delete the migration journal only after all restore operations verify.
7. Commit once, then reload.

Never delete the original SmartFolders export. Never remove user edits made after import as part of automatic rollback.

## 9. Backup and restore

- Native collection config and legacySourceId live on the Favorites parent row, so the existing launcher DB backup includes them.
- The migration journal/recovery snapshot must be included in the native backup format or stored in a versioned backup entry.
- Backup/restore tests must cover import, backup, restore, repeated import detection, and rollback after restore.
- Unsupported widget/Web source payload must remain available in the journal/source export until Phase 7 support is implemented.
- Keep the original source JSON available to the user independently of native backup.

## 10. Acceptance tests

- v1 folders-only import and v2 folders+areas import.
- Unknown/newer version rejected with no DB mutation.
- Malformed nested item, duplicate source ID, cycle, depth five, unknown item type and invalid style are reported safely.
- App resolves in one profile; same package in two profiles requires explicit choice; missing package remains recoverable.
- Shortcut resolves as deep shortcut or safe legacy shortcut; unresolved shortcut payload is retained.
- Nested Sub folders preserve depth, title, style, item order and rules.
- Area placement conflict proposes a free desktop cell; no existing item is overwritten.
- Valid launcherId reuses a Folder row ID; invalid/stale launcherId never points at an unrelated row.
- Same source digest re-import is a no-op; changed digest requires explicit conflict resolution.
- Failure injected at every write step rolls back all rows and journal.
- User rollback restores unchanged imported state exactly and refuses to overwrite post-import edits.
- Native backup/restore retains migration journal and source mappings.

## Source files inspected

SmartFolders:
- core/LayoutBackup.kt
- data/LayoutStore.kt
- core/Model.kt
- core/Area.kt

Lunch Heir:
- docs/lunchheir/collection-model-mapping.md
- docs/lunchheir/adr-native-collection-representation.md
- docs/lunchheir/unified-collection-model-spec.md
- docs/lunchheir/transactional-collection-conversion.md
