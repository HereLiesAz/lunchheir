# Lunch Heir features

What Lunch Heir adds to Lawnchair today. The source under `src/` and `lawnchair/src/` is authoritative.
"Area" is what the code and some menu text call a *group*.

## Long-press menu

Long-press a home screen folder, or an empty part of an Area:

| Entry | Folder | Area |
| --- | --- | --- |
| Customize (name, cover mode) | yes | no |
| Make this a group | yes | no |
| Convert to folder | no | yes |
| Auto Add Apps… | yes | yes |
| Uninstall Contents… | yes | yes |

Dragging on past the threshold moves the item instead. A full Area has no empty part, so long-pressing an icon in it
also offers **Convert to folder**.

**Auto Add Apps…** opens a second popup: Add apps…, category, developer, install date, learn, name, Turn off (when a
rule exists), and for folders Put this folder inside…, Take this folder out (when nested) and Make this a group.
An open folder's smart rule button shows the same popup. See [smart-fill.md](smart-fill.md).

**Uninstall Contents…** opens a sheet listing the apps in the collection, nested folders included, once per app and
profile. Tick apps and press Uninstall. With root they are removed at once; otherwise Lawnchair's uninstall flow asks
for each, and reports system apps.

## Folders

- **Nesting** — up to four deep. Drag a top-level folder onto another, or use Put this folder inside…. Inside a folder,
  drop an app on another app to make a subfolder. A nested folder left with one item is replaced by that item.
- **Widgets** — folders can hold hosted widgets.
- **Drag behaviour** — hold over an icon's middle for the merge ring; linger and the icon steps aside.
- **Grid sliders** — the column and row sliders (Folders & groups) go to 11, or 21 with the larger home screen grid on.

Cover mode is upstream Lawnchair's.

## Areas

A collection drawn inline, with folder pages and widget-style resizing. See [groups.md](groups.md). Folders & groups
has two Area settings: background opacity and outline.

## Website widgets

The **Website** widget shows an HTTPS page, or elements you pick from it, as a preview image. It refreshes after
configuration and hourly on unmetered networks. Tapping opens the live page in a launcher WebView with no JavaScript
bridge. The setup screen explains this, and an address typed without a scheme is taken as HTTPS. Loopback, link-local, wildcard and multicast addresses are refused.

## Root

Used where available; unrooted devices keep the normal route.

- Recents, notifications and quick settings gestures run directly, without an accessibility service.
- Notification access (for notification dots) is granted without opening Settings.
- Uninstall Contents removes ticked apps without per-app prompts.

## Backup

Exported databases hold each Area as an ordinary 1×1 folder, plus `lunchheir_areas.json`, which Lunch Heir uses to turn
them back into Areas. Website widget settings are included. Smart rules live in the database.

For the database schema, see [the Phase 0 architecture and test matrix](phase0-architecture-test-matrix.md).
