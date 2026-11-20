# gooz Android

Plan a visit to an exhibition around the artists you follow. gooz reads names, bios and pinned posts for booth locations, places them on an offline map, and builds a route from your entrance.

## Plan your first tour

1. Connect both devices to the same Wi-Fi. On the receiving phone, open **Settings → Your data → Receive following list**. In the browser extension, choose **Send to phone**. To send from another phone, choose **Send following list** under **Your data**. Pair the devices, review the list on the receiving phone and save it. You can also import a following-list JSON file.
2. Choose the event and day in the upper-left corner of the map. Open **Booths** to review locations and set priorities. Tap an avatar on the map to see which artists share that booth.
3. Open **Tour**, choose the entrance for your ticket and generate the day's route. Drag stops to change the order. Artists at the same booth share a stop. Debug and Preview builds let you rehearse the route with simulated walking.

## Back up or move your data

| Action in Settings → Your data | Contents | What happens on the receiving phone |
| --- | --- | --- |
| Transfer a following list or import its JSON export | X and Pixiv accounts and their collected profiles | Merges accounts by identity |
| Restore a user data backup | Following list, booth corrections for each edition, daily priorities, tour plans and edit history | Replaces local user data |

Use a backup when moving to a new phone to keep your reviewed locations and stop order. Import any additional map packages and configure your AI service separately on the new device. [Backup format](app/src/main/java/app/gooz/android/data/UserBackup.kt)

## Build and run

Open the repository root in Android Studio. Install Android SDK 37 and run Gradle with Studio's bundled JBR 25. The app runs on Android 8.0 (API 26) and later.

Check out `gooz-maps` beside this repository and install Python 3.9 or later. Gradle builds the bundled maps from that checkout. For a different location, set `goozMapsDir` in your user Gradle properties or pass `-PgoozMapsDir=/path/to/gooz-maps`. You can set `goozPython` to select a specific Python executable.

On Windows, run the build and checks, then install Preview on a connected device or emulator.

```powershell
.\scripts\android.ps1 assembleDebug testDebugUnitTest lintDebug
.\scripts\android.ps1 installPreview
```

On other platforms, use `./gradlew` with the same task names. Preview uses an optimized build with debug signing and supports simulated navigation. Release disables simulated positioning. [Build configuration](app/build.gradle.kts)

## Further reading

- [Review booth locations](docs/booth-locations.md) · [Plan and navigate a tour](docs/tours.md)
- [Install and update maps](docs/maps.md) · [Parse booth information with AI](docs/ai-tools.md)
- [User data models](app/src/main/java/app/gooz/android/data) · [Local network transfer](app/src/main/java/app/gooz/android/transfer)
