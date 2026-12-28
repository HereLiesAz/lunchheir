# Smart auto-fill (Auto Add Apps)

A Folder or Area can carry a `SmartRule` that keeps adding matching installed apps. It is offline and rule-based: no
AI, no network, no title inference. It only adds; it never removes. Code: `lawnchair/src/app/lawnchair/folder/`.

## Rules

An app is added if any criterion matches and it isn't excluded.

| Menu entry | Matches |
| --- | --- |
| Keep stocked with a category… | the app's Android category: Game, Audio, Video, Image, Social, News, Maps, Productivity, Accessibility |
| Apps from a developer… | a package name or prefix, such as `com.google` |
| Apps installed on or after… | first-install date |
| Apps whose name contains… | a word in the label, ignoring case |
| Learn from the apps in here | what two or more members share: a Flowerpot category, else a vendor (first two package segments) |

**Add apps…** is a manual picker; if a rule exists, it also learns from the picked apps. **Turn off** removes the rule.
When a rule or picker adds apps from the menu, a sheet offers Keep or Undo.

The rule is JSON in the Favorites `smartRule` column.

## Exclusions

Dragging an app out of a smart Folder or Area excludes it for that Android profile, so it isn't re-added. Adding it
with Add apps… lifts the exclusion, as does dragging it into an Area (not into a Folder). Older package-only exclusions apply to every profile.

## When it runs

- when an app is installed;
- when a smart Folder is opened;
- on return to the launcher after launching an app or shortcut (all smart collections);
- every six hours (WorkManager; Android may delay it). If the launcher model isn't loaded, the refresh runs after the
  next load.

Apps are matched per package and profile. Rules and Add apps… stop filling an Area at `spanX × spanY` items.
