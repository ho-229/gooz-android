package app.gooz.android.map

import android.content.Context
import app.gooz.android.i18n.MapTranslations
import app.gooz.android.i18n.Strings
import app.gooz.android.map.routing.RouteGeometry
import app.gooz.android.map.routing.TourPreviewCache
import app.gooz.android.map.routing.VenueNavigator
import java.io.File

internal data class NavigableVenue(val map: VenueMap, val navigator: VenueNavigator,
    val draft: RouteGeometry?, val indoor: IndoorCatalog, val previews: TourPreviewCache, val outdoorStyle: String?)

internal data class StartupMap(val key: String, val language: String, val venue: Result<NavigableVenue>)

/** Read once before the first Compose frame; startup never waits on UI recomposition. */
internal fun loadStartupMap(context: Context): StartupMap? {
    val store = MapPackageStore(context)
    val pack = store.selected() ?: return null
    val language = context.resources.configuration.locales[0].language
    return StartupMap(pack.key, language, runCatching { loadVenue(context, store, pack, language) })
}

/** Call on IO. Loading and translating a package has one entry point. */
internal fun loadVenue(context: Context, packageKey: String, language: String): NavigableVenue {
    val store = MapPackageStore(context)
    val pack = store.maps().first { it.key == packageKey || it.manifest.id == packageKey }
    return loadVenue(context, store, pack, language)
}

private fun loadVenue(context: Context, store: MapPackageStore, pack: InstalledMap, language: String): NavigableVenue {
    fun asset(name: String) = store.read(pack, name)
    val translations = MapTranslations(asset("translations.json"), language)
    val event = translations.translatedObject(asset("event.json"))
    val map = VenueMap.parse(translations.translatedObject(asset("venue.json")), event, sha256(event.toString().toByteArray()))
    val navigator = VenueNavigator.parse(translations.apply(asset("navigation.json")), map)
    val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    val revision = listOf(installedAt, pack.manifest.files.filterKeys { it in MapPackage.REQUIRED_FILES }.toSortedMap().values.joinToString(), language,
        context.resources.configuration.locales.toLanguageTags()).joinToString("|")
    val previews = TourPreviewCache(File(context.cacheDir, "tour-previews"), pack.manifest.id, revision, Strings(context))
    return NavigableVenue(map, navigator,
        RouteGeometry.parse(asset("routing-draft.json"), map),
        IndoorCatalog.parse(translations.apply(asset("indoor.json")), map, navigator), previews, store.outdoorStyle(pack))
}
