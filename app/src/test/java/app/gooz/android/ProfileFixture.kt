package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.Account
import app.gooz.android.data.ProfilePost
import app.gooz.android.map.rules.EditionVocabulary
import app.gooz.android.map.rules.EventRules

internal val testVenue by lazy { fixtureVenue("c108") }
private val testRules by lazy {
    val frontier = org.json.JSONObject(generatedMaps.resolve("assets/maps/recognition/fancy-frontier.json").readText())
    RecognitionRules(listOf(testVenue.vocabulary, EditionVocabulary(null, frontier.getString("seriesId"), EventRules.parse(frontier, 0))), emptyMap())
}

internal fun testProfile(account: Account, calendars: EditionCalendars = emptyMap()) =
    AccountProfile.create(account, testRules.copy(calendars = calendars))

internal fun parseProfile(name: String, bio: String, pinnedPosts: List<ProfilePost> = emptyList(), calendars: EditionCalendars = emptyMap()) =
    ProfileParser.parse(name, bio, pinnedPosts, testRules.copy(calendars = calendars))
