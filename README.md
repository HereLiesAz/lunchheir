<p align="center"><img src="branding/throne-icon-500.png" width="160" alt="An empty throne with a crown and an OUT TO LUNCH sign"></p>

# Lunch Heir

**Lunch Heir** (`com.hereliesaz.lunchheir`) is an Android launcher built on
[Lawnchair 16](https://github.com/LawnchairLauncher/lawnchair) (a Launcher3 derivative). This repository is a plain
fork of Lawnchair's `16-dev` branch: Lunch Heir's changes go straight into the Lawnchair tree.

It exists to bring SmartFolders' folder, area, and smart-population features into the launcher itself, without a
separate SmartFolders APK. Parity is partial; see the roadmap and TODO checklist.

Lunch Heir is GPLv3, like Lawnchair — see `LICENSE.txt`.

## What Lunch Heir adds

Everything else is Lawnchair.

- **Areas** (called *groups* in the code and parts of the UI) — collections drawn inline on a home screen page. They
  page like folders, are resized like widgets, hold apps, folders and widgets, and convert to and from folders.
- **Folders** — nesting up to four deep, hosted widgets as contents, drag-to-merge inside folders, and grid sliders
  that go one past the home screen's.
- **Long-press menu** — convert, Auto Add Apps, Uninstall Contents.
- **Auto Add Apps** — additive rules (category, developer, name, install date, learned) applied on install, on folder
  open, after app launches, and every six hours. Offline.
- **Website widgets** — an HTTPS page, or elements picked from it, shown as a cached preview; tapping opens it live.
- **Root shortcuts** — where root exists, some gestures, notification access and uninstalls skip the usual detours.
- **Backups** — Areas are written as ordinary folders plus Lunch Heir metadata that restores them.

## Documentation

- [docs/lunchheir/roadmap.md](docs/lunchheir/roadmap.md) — authoritative plan to absorb SmartFolders as native Lunch Heir collections, with two-way Folder ↔ Area conversion; hosted widgets and web/PWA are last.
- [docs/lunchheir/TODO.md](docs/lunchheir/TODO.md) — implementation checklist and definition of done.
- [`docs/lunchheir/features.md`](docs/lunchheir/features.md) — each Lunch Heir feature and its entry point.
- [`docs/lunchheir/groups.md`](docs/lunchheir/groups.md) — Areas and nested folders in depth.
- [`docs/lunchheir/smart-fill.md`](docs/lunchheir/smart-fill.md) — Auto Add Apps rules and when they run.
- [`docs/lunchheir/legacy/`](docs/lunchheir/legacy/) — the overlay architecture and release docs from the first
  repository; they describe a layout this fork does not use.
