package app.gooz.android

import app.gooz.android.map.VenueMap

import java.io.File

internal val generatedMaps = File(checkNotNull(System.getProperty("gooz.testMaps")))

internal fun fixtureDirectory(id: String): File =
    when (id) {
        "c107", "ink-fair" -> generatedMaps.resolve("fixtures/$id")
        else -> generatedMaps.resolve("assets/maps/packages/$id")
    }

internal fun fixtureVenue(id: String): VenueMap =
    VenueMap.load { fixtureDirectory(id).resolve(it).readText() }

internal fun VenueMap.testCalendar() = mapOf(event to dates.map(java.time.LocalDate::parse))
