# gooz Android

Plan a visit to an exhibition around the artists you follow. gooz reads names, bios and pinned posts for booth locations, places them on an offline map, and builds a route from your entrance.

## Plan your first tour

1. On first launch, open the event map ZIP to start using it. A build with bundled maps also lets you choose one directly.
2. Connect both devices to the same Wi-Fi. On the receiving phone, open **Settings → Your data → Receive following list**. In the browser extension, choose **Send to phone**. To send from another phone, choose **Send following list** under **Your data**. Pair the devices, review the list on the receiving phone and save it. You can also import a following-list JSON file.
3. Choose the event and day in the upper-left corner of the map. Open **Booths** to review locations and set priorities. Tap an avatar on the map to see which artists share that booth.
4. Open **Tour**, choose the entrance for your ticket and generate the day's route. Drag stops to change the order. Artists at the same booth share a stop.

## Back up or move your data

| Action in Settings → Your data | Contents | What happens on the receiving phone |
| --- | --- | --- |
| Transfer a following list or import its JSON export | X and Pixiv accounts and their collected profiles | Merges accounts by identity |
| Restore a user data backup | Following list, booth corrections for each edition, daily priorities, tour plans and edit history | Replaces local user data |

Use a backup when moving to a new phone to keep your reviewed locations and stop order. Import any additional map packages and configure your AI service separately on the new device. [Backup format](app/src/main/java/app/gooz/android/data/UserBackup.kt)

## Build and run

Open the repository root in Android Studio. Install Android SDK 37 and run Gradle with Studio's bundled JBR 25. The app runs on Android 8.0 (API 26) and later.

A clean checkout builds without event maps. For local Android Studio runs, unpack a map ZIP directly into `app/src/debug/assets/maps/packages/<manifest-id>/` and run the app. Each directory contains its own `manifest.json`. Use `app/src/main/assets/maps/packages/` to include a map in every build type. The local map directories are ignored by Git.

The map tests use Python 3.9+ and a sibling `gooz-maps` checkout. Set `goozMapsDir` or `goozPython` to override their locations.

On Windows, run the build and checks, then install Preview on a connected device or emulator.

```powershell
.\scripts\android.ps1 assembleDebug testDebugUnitTest lintDebug
.\scripts\android.ps1 installPreview
```

For the map integration suite, unpack C108 and C109 in the debug assets. Copy `common/fancy-frontier.json` from the map repository to `app/src/debug/assets/maps/recognition/`, then run `connectedDebugAndroidTest` on a disposable emulator.

On other platforms, use `./gradlew` with the same task names. Preview uses an optimized build with debug signing. Use Android Studio’s emulator location controls to test a route. [Build configuration](app/build.gradle.kts)

## Further reading

- [Review booth locations](docs/booth-locations.md) · [Plan and navigate a tour](docs/tours.md)
- [Install and update maps](docs/maps.md) · [Parse booth information with AI](docs/ai-tools.md)
- [User data models](app/src/main/java/app/gooz/android/data) · [Local network transfer](app/src/main/java/app/gooz/android/transfer)
