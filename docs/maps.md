# Install and update maps

The Android app includes offline booth maps for C108 and C109 and an outdoor basemap around Tokyo Big Sight. To add a map, open **Settings → Maps**, import its ZIP file and select the event. On first launch, gooz opens the available event with the latest start date. Subsequent launches restore your selection.

An imported package takes precedence over a bundled map with the same ID. Removing it restores the bundled version when one exists. The app stores following lists, booth corrections and daily tours separately. When revising a map, keep booth IDs stable so saved stops still point to the correct tables.

## Maintain the bundled maps

Edit the geometry, booth layouts, recognition rules and translations in the `gooz-maps` checkout. The Android build runs its packer and writes the event packages and test fixtures under `app/build/generated/goozMaps/`. Gradle also includes the outdoor basemap and attribution directly from the map checkout. Rebuild the app to embed a map change, or run `python tools/package_maps.py` in the map repository and import the resulting ZIP on a device. Use the same map checkout revision to reproduce a particular APK. [Build setup](../README.md#build-and-run)

Each package's `manifest.json` records the edition, event dates, sources, permitted uses and SHA-256 digest of each data file. The importer checks these digests and validates references between venues, floors, booths and navigation nodes. After editing the source JSON, rebuild the ZIP to regenerate the digests. [Package validation](../app/src/main/java/app/gooz/android/map/MapPackage.kt)

The C108 and C109 manifests mark their event layers as `permission-needed`. The map repository supplies the attribution and licenses in `assets/maps/NOTICE.txt` and `assets/maps/outdoor/`. The APK includes these notices alongside the maps.
