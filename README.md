<p align="center"><img src="branding/throne-icon-500.png" width="160" alt="An empty throne with a crown and an OUT TO LUNCH sign"></p>

# Lunch Heir

**Lunch Heir** (`com.hereliesaz.lunchheir`) is a fork of [Lawnchair](https://github.com/LawnchairLauncher/lawnchair)
(Launcher3-based), tracking its `16-dev` branch.

It exists so that the SmartFolders widget can be a real part of the home screen: a stock launcher never lets a
widget accept an app dropped onto it, so that has to be done inside the launcher.

## Status

Stock Lawnchair 16-dev with Lunch Heir's name, application ID (`com.hereliesaz.lunchheir`) and icon. Nothing else
has been changed yet.

Planned, in order:

1. Port the folders work (groups that never collapse, nested folders, smart auto-fill); see `docs/lunchheir/`.
2. Accept an app icon dropped onto a SmartFolders widget and hand the app to the widget app.
3. Offer the launcher's own folders to SmartFolders, replacing the backup-file sync.

The SmartFolders widget is a separate app and a separate APK.

## License

GPLv3, like Lawnchair; see `LICENSE.txt`. Lawnchair is the work of the Lawnchair contributors.
