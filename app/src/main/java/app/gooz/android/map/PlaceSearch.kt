package app.gooz.android.map

import app.gooz.android.data.normalizeText

internal fun placeSearchKey(text: String) = normalizeText(text)
    .replace(" ", "").replace("東", "东").replace("館", "馆")

private val stationTerms = setOf("station", "车站", "車站", "駅")

internal fun MapPlace.matchesPlaceQuery(key: String) =
    placeSearchKey("$name $aliases").contains(key) || (kind == "station" && key in stationTerms)
