package app.gooz.android

import app.gooz.android.map.VenueMap

import androidx.test.platform.app.InstrumentationRegistry

internal fun fixtureVenue(id: String): VenueMap {
    val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
    return VenueMap.load { assets.open("maps/packages/$id/$it").bufferedReader().use { reader -> reader.readText() } }
}
