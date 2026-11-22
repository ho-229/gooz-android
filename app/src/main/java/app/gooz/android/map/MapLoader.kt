package app.gooz.android.map

import android.content.Context
import app.gooz.android.i18n.MapTranslations
import app.gooz.android.map.routing.RouteGeometry
import app.gooz.android.map.routing.VenueNavigator

internal data class NavigableVenue(val map: VenueMap, val navigator: VenueNavigator,
    val draft: RouteGeometry?, val indoor: IndoorCatalog)

internal data class StartupMap(val key: String, val language: String, val venue: Result<NavigableVenue>)

/** Read once before the first Compose frame; startup never waits on UI recomposition. */
internal fun loadStartupMap(context: Context): StartupMap {
    val key = MapPackageStore(context).selected().key
    val language = context.resources.configuration.locales[0].language
    return StartupMap(key, language, runCatching { loadVenue(context, key, language) })
}

/** Call on IO. Loading and translating a package has one entry point. */
internal fun loadVenue(context: Context, packageKey: String, language: String): NavigableVenue {
    val store = MapPackageStore(context)
    val pack = store.maps().first { it.key == packageKey || it.manifest.id == packageKey }
    fun asset(name: String) = store.read(pack, name)
    val translations = MapTranslations(asset("translations.json"), language)
    val map = VenueMap.load { translations.apply(asset(it)) }
    val navigator = VenueNavigator.parse(translations.apply(asset("navigation.json")), map)
    return NavigableVenue(map, navigator,
        RouteGeometry.parse(asset("routing-draft.json"), map),
        IndoorCatalog.parse(translations.apply(asset("indoor.json")), map, navigator))
}
