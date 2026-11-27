# Install and update maps

On first launch, open an event ZIP to start using its map, or choose an available map. Later launches restore that selection. Open **Settings → Maps** to import, switch or remove maps. If your selected map becomes unavailable, choose another on the setup screen.

An imported package takes precedence over a bundled map with the same ID. Removing it restores the bundled version when one exists. The app stores following lists, booth corrections and daily tours separately. When revising a map, keep booth IDs stable so saved stops still point to the correct tables.

## Maintain the bundled maps

Edit geometry, booth layouts, recognition rules and translations in the `gooz-maps` checkout. Run `python tools/package_maps.py` there to produce distributable ZIPs. Import a ZIP on the emulator through the system file picker, or unpack it into the Android debug assets and rebuild to test it as a bundled map. [Build setup](../README.md#build-and-run)

Each package's `manifest.json` records the edition, event dates, sources, permitted uses and SHA-256 digest of each data file. The importer checks these digests and validates references between venues, floors, booths and navigation nodes. After editing the source JSON, rebuild the ZIP to regenerate the digests. [Package validation](../app/src/main/java/app/gooz/android/map/MapPackage.kt)

The C108 and C109 manifests mark their event layers as `permission-needed`. The map repository supplies the attribution and licenses in `assets/maps/NOTICE.txt` and `assets/maps/outdoor/`. Bundled builds include these notices alongside the maps. Current Big Sight ZIPs carry their outdoor tiles, style resources and notices. Older ZIPs without outdoor resources show venue geometry on a default installation.
