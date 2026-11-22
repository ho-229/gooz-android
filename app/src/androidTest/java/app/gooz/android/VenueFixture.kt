package app.gooz.android

import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.VenueMap

internal fun fixtureVenue(id: String): VenueMap {
    val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
    return VenueMap.load { assets.open("maps/packages/$id/$it").bufferedReader().use { reader -> reader.readText() } }
}
