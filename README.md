<p align="center"><img src="branding/throne-icon-500.png" width="160" alt="An empty throne with a crown and an OUT TO LUNCH sign"></p>

# Lunch Heir

**Lunch Heir** (`com.hereliesaz.lunchheir`) is an Android launcher built on
[Lawnchair 16](https://github.com/LawnchairLauncher/lawnchair) (a Launcher3 derivative). This repository is a plain
fork of Lawnchair's `16-dev` branch: Lunch Heir's changes go straight into the Lawnchair tree.

It exists so that the SmartFolders widget can be a real part of the home screen. A stock launcher never lets a
widget accept an app dropped onto it, so that has to be done inside the launcher. The SmartFolders widget is a
separate app and a separate APK.

Lunch Heir is GPLv3, like Lawnchair — see `LICENSE.txt`.

## Status

Stock Lawnchair 16-dev with Lunch Heir's name, application ID (`com.hereliesaz.lunchheir`) and icon. Nothing else
has been ported yet: everything under **What Lunch Heir adds** is carried over from the first Lunch Heir repository
(an overlay on a pristine Lawnchair submodule) and is being brought into this fork.

Next, in order:

1. Port the folders work below; see `docs/lunchheir/`.
2. Accept an app icon dropped onto a SmartFolders widget and hand the app to the widget app.
3. Offer the launcher's own folders to SmartFolders, replacing the backup-file sync.

## What Lunch Heir adds

Every feature is an independent toggle (`LunchHeirPrefs`); **turn them all off and you have plain
Lawnchair** — there is no master switch by design.

- **Live recents bar + second hotseat** — a swipe-to-dismiss recent-apps row and a second persistent
  hotseat row, in the DragLayer so they persist across home pages.
- **Groups** — folders that **never collapse**: they render their apps inline, move as a unit,
  **auto-accept** new installs, and a **smart** group continuously pulls in apps that fit and
  auto-titles itself.
- **Smart auto-fill** — an on-device heuristic engine plus an optional, provider-agnostic cloud LLM
  refiner (bring your own key — OpenAI-compatible, Anthropic, or any custom endpoint).
- **Nested folders** — a folder inside a folder (opt-in), with a cycle/depth guard.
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
