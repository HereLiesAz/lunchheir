<p align="center"><img src="branding/throne-icon-500.png" width="160" alt="An empty throne with a crown and an OUT TO LUNCH sign"></p>

# Lunch Heir

**Lunch Heir** (`com.hereliesaz.lunchheir`) is an Android launcher built on
[Lawnchair 16](https://github.com/LawnchairLauncher/lawnchair) (a Launcher3 derivative). This repository is a plain
fork of Lawnchair's `16-dev` branch: Lunch Heir's changes go straight into the Lawnchair tree.

It exists to bring SmartFolders' folder, area, and smart-population capabilities into the launcher itself. Those capabilities are intended to become native Lunch Heir features, not depend on a separate SmartFolders APK. The current implementation is partial; see the roadmap and TODO checklist.

Lunch Heir is GPLv3, like Lawnchair — see `LICENSE.txt`.

## Status

Lunch Heir is a Lawnchair 16-dev fork with a partial native implementation of the SmartFolders direction already present: folder smart rules, content-based app matching, nested-folder entry points, and non-collapsing workspace Groups. These pieces are incomplete and are not yet full SmartFolders parity. The README and older design notes previously understated this work; the roadmap now starts from the existing implementation and extends it rather than replacing it.

Next, in order:

1. Audit and consolidate the existing folder smart-rule, Group, nesting, model, and persistence work.
2. Design and implement the unified native collection model and reversible Lawnchair Folder ↔ Area conversion.
3. Bring full Folder/Area parity and smart population to both presentations, then migrate existing SmartFolders data.
4. Port hosted widgets and web/PWA content last.

## What Lunch Heir adds

Every feature is an independent toggle (`LunchHeirPrefs`); **turn them all off and you have plain
Lawnchair** — there is no master switch by design.

- **Live recents bar + second hotseat** — a swipe-to-dismiss recent-apps row and a second persistent
  hotseat row, in the DragLayer so they persist across home pages.
- **Groups** — non-collapsing workspace collections that render apps inline and move as a unit. Existing smart rules can match newly installed apps; full content-derived auto-titling and ongoing smart population remain roadmap work.
- **Smart auto-fill** — native category/rule matching with exclusions and learning; richer content-derived population and any optional cloud refinement remain roadmap work.
- **Nested folders** — current one-level nesting entry points; SmartFolders parity requires cycle-safe nesting to depth four.
- **Website/PWA widgets** — HTTPS pages or user-selected elements render as cached previews inside native Folders and Areas; tapping opens the live page in an isolated WebView.
- **Pixel-Bridge feed** — a separate, user-installed feed-provider companion for the Discover feed
  (the launcher guides you to download it; it never installs it for you). Trusted by signature.
- **One-directional backup compatibility** — reads Lawnchair backups; writes its own that stock
  Lawnchair can't read back.

## Documentation

- [docs/lunchheir/roadmap.md](docs/lunchheir/roadmap.md) — authoritative plan to absorb SmartFolders as native Lunch Heir collections, with two-way Folder ↔ Area conversion; hosted widgets and web/PWA are last.
- [docs/lunchheir/TODO.md](docs/lunchheir/TODO.md) — implementation checklist and definition of done.
- [`docs/lunchheir/features.md`](docs/lunchheir/features.md) — every feature, its toggle, and its entry point.
- [`docs/lunchheir/groups.md`](docs/lunchheir/groups.md) — Groups (inline collections) in depth.
- [`docs/lunchheir/smart-fill.md`](docs/lunchheir/smart-fill.md) — the smart auto-fill engine + any-AI cloud refiner.
- [`docs/lunchheir/legacy/`](docs/lunchheir/legacy/) — the overlay architecture and release docs from the first
  repository; they describe a layout this fork does not use.
