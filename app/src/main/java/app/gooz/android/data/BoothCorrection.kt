package app.gooz.android.data

import org.json.JSONObject
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/** Corrections are local to an event, separate from imported names and biographies. */
@Serializable
internal data class BoothLocation(val address: String, val day: Int, val boothId: String? = null)
@Serializable
internal data class BoothCorrection(@Required val locations: List<BoothLocation> = emptyList(), val status: EditionStatus? = null,
    @Required val reviewed: Boolean = false) {
    init {
        require(locations.all { it.day in 1..7 })
        require(locations.distinctBy { it.day }.size == locations.size)
    }
}

internal fun encodeBoothLocations(locations: Map<String, BoothCorrection>): String = dataJson.encodeToString(locations)

internal fun decodeBoothLocations(text: String): Map<String, BoothCorrection> =
    dataJson.decodeFromString<Map<String, BoothCorrection>>(text)

internal fun readStoredBoothLocations(json: JSONObject): Map<String, BoothCorrection> {
    for (key in json.keys().asSequence().toList()) {
        val legacy = json.optJSONArray(key)
        if (legacy == null) {
            val item = json.getJSONObject(key)
            if (!item.has("reviewed")) item.put("reviewed", false)
            continue
        }
        val status = (0 until legacy.length()).map {
            EditionStatus.valueOf(legacy.getJSONObject(it).optString("status", "CONFIRMED"))
        }.distinct().singleOrNull() ?: EditionStatus.PENDING
        json.put(key, JSONObject().put("locations", legacy).put("status", status.name).put("reviewed", false))
    }
    return decodeBoothLocations(json.toString())
}
