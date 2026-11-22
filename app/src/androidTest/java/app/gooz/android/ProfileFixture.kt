package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.Account
import app.gooz.android.map.*
import app.gooz.android.map.rules.EditionVocabulary
import app.gooz.android.map.rules.EventRules

internal val testVenue by lazy { app.gooz.android.map.VenueMap.load { name ->
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.assets
            .open("maps/packages/c108/$name").bufferedReader().use { it.readText() }
    } }
private val testRules by lazy {
    val frontier = org.json.JSONObject(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.assets.open("maps/recognition/fancy-frontier.json").bufferedReader().use { it.readText() })
    RecognitionRules(listOf(testVenue.vocabulary, EditionVocabulary(null, frontier.getString("seriesId"), EventRules.parse(frontier, 0))), emptyMap())
}

internal fun testProfile(account: Account, calendars: EditionCalendars = emptyMap()) =
    AccountProfile.create(account, testRules.copy(calendars = calendars))
