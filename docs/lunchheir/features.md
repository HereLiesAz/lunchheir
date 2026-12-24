# Lunch Heir features

This document describes the collection-related behavior currently present in the repository. It is not a registry of hypothetical or overlay-injected features. The authoritative implementation is the source under `src/` and `lawnchair/src/`.

## Folders

Folders use Launcher3's `FolderInfo` model and persist in the Favorites table. Lunch Heir adds:

- **Cover mode** — `FolderCoverMode` and `FolderCoverModeGestureListener` provide the first-child cover interaction.
- **Nested folders** — `FolderNesting` and `FolderInfo.canNest` support the currently permitted one-level nesting behavior. Unsupported or deeper structures must not be silently flattened.
- **Smart rules** — a Folder may store a JSON `SmartRule` in the Favorites `smartRule` column and be populated by `SmartFolderFiller`.

## Groups (Areas)

Groups are non-collapsing collections displayed inline on the workspace. See [groups.md](groups.md) for the data model, persistence, promotion, rendering, smart population, and limitations.

- **Promotion** — `GroupPromotion` converts an eligible desktop Folder to a Group in one SQLite transaction.
- **Rendering** — `GroupView` displays the Group's children within its persisted workspace span.
- **Smart population** — `SmartFolderFiller` uses the same persisted rule model for Folders and Groups.

There is no current `SmartGroupRegistry` SharedPreferences source of truth and no overlay-only `CONTAINER_GROUP` child model. Group children reference the Group parent's Favorites ID.

## Smart rules and population

`SmartRule` is a pure matcher model. It supports Play category, Flowerpot category, package-prefix, and app-name matchers. `SmartFolderFiller` gathers installed apps by Android profile, checks package/profile identity, and adds accepted apps to Folders and Groups. Group additions stop at the Group's current cell capacity.

The current exclusion representation stores package names without profile identity. Profile-aware exclusions, broader refresh triggers, and complete ordering persistence remain tracked follow-up work.

## Backup compatibility

The native launcher backup archives the launcher database. Collection rules and versioned collection configuration are stored in Favorites, so they travel with that database. Backup/restore continues to use the existing launcher database archive rather than a separate collection metadata store.

For the database schema and backup verification contract, see [the Phase 0 architecture and test matrix](phase0-architecture-test-matrix.md).
