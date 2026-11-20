package app.gooz.android.map

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ClueContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlinx.serialization.Serializable

@Serializable
data class PlanPoint(val x: Double, val y: Double)
data class VenueHall(val id: String, val name: String, val polygon: List<PlanPoint>, val level: String, val note: String, val closed: Boolean)
data class MapPlace(val id: String, val name: String, val point: PlanPoint, val kind: String, val level: String, val note: String, val aliases: String)
data class MapConnection(val id: String, val name: String, val points: List<PlanPoint>, val level: String, val note: String)
data class MapLabel(val text: String, val point: PlanPoint, val hall: String)
data class VenueTable(
    val id: String,
    val routingArea: String?,
    val labelGroup: String?,
    val label: String,
    val mapLabel: String,
    val level: String,
    val aliases: List<String>,
    val approachNodeId: String?,
    val polygon: List<PlanPoint>,
    val days: Set<Int>,
) {
    val center: PlanPoint get() = PlanPoint(polygon.map { it.x }.average(), polygon.map { it.y }.average())
}
data class VenueMap(val event: String, val halls: List<VenueHall>, val tables: List<VenueTable>, val labels: List<MapLabel>,
    val places: List<MapPlace>, val connections: List<MapConnection>, val bounds: List<Double>, val overview: List<Double>,
    val dates: List<String>,
    val admissionConfirmed: Boolean = true, val sourceUrl: String = "", val seriesId: String = "", val venueId: String = "", val timeZone: String = "UTC",
    val eventDigest: String = "", val rules: EventRules = EventRules(), val title: String = event, val basemap: String = "venue-only", val admissions: List<Admission> = emptyList()) {
    val days get() = 1..dates.size
    val byId = tables.associateBy { it.id }
    val placesById = places.associateBy { it.id }
    private val addresses = buildMap<String, MutableSet<VenueTable>> {
        for (table in tables) for (name in table.aliases + table.label)
            getOrPut(addressKey(name)) { linkedSetOf() }.add(table)
    }
    internal val vocabulary = EditionVocabulary(event, seriesId, rules, title, addresses.keys)
    fun candidates(address: String, day: Int? = null): List<VenueTable> {
        val exact = addresses[addressKey(address)].orEmpty()
        val matches = exact.ifEmpty { rules.boothSyntax?.whole(address)?.label?.let(addresses::get).orEmpty() }
        return matches.filter { day == null || day in it.days }
    }
    fun resolve(address: String, day: Int? = null) = candidates(address, day).singleOrNull()?.id
    fun sameAddress(left: String?, right: String, day: Int?): Boolean {
        if (left.isNullOrBlank() || right.isBlank()) return false
        return addressKey(left) == addressKey(right) || resolve(left, day)?.let { it == resolve(right, day) } == true
    }
    fun dayLabel(day: Int) = dates.getOrNull(day - 1)?.split('-')?.let { "${it[1].toInt()}/${it[2].toInt()} 第${listOf("一", "二", "三", "四", "五", "六", "七").getOrNull(day - 1) ?: day}天" } ?: "第 $day 天"
    fun contains(point: PlanPoint) = point.x in bounds[0]..bounds[2] && point.y in bounds[1]..bounds[3]
    companion object {
        fun load(read: (String) -> String) = parse(read("venue.json"), read("event.json"))
        fun parse(venueJson: String, eventJson: String): VenueMap {
            val root = JSONObject(venueJson)
            val event = JSONObject(eventJson)
            require(event.getString("venueId") == root.getString("id"))
            require(root.getString("coordinateSystem") == "WGS84-longitude-latitude")
            val halls = root.getJSONArray("halls").objects().map {
                VenueHall(it.getString("id"), it.getString("name"), it.getJSONArray("polygon").points(),
                    it.getString("level"), it.getString("note"), it.optBoolean("closed"))
            }
            val tables = event.getJSONArray("booths").objects().map {
                val days = it.getJSONArray("days")
                VenueTable(it.getString("id"), it.optString("routingArea").ifBlank { null }, it.optString("labelGroup").ifBlank { null }, it.getString("label"),
                    it.optString("mapLabel", it.getString("label")), it.getString("levelId"), it.optJSONArray("aliases")?.strings().orEmpty(), it.optString("approachNodeId").ifBlank { null },
                    it.getJSONArray("polygon").points(), (0 until days.length()).map(days::getInt).toSet())
            }
            require(tables.map { it.id }.distinct().size == tables.size)
            val dates = event.getJSONArray("dates").strings()
            require(dates.size in 1..7 && dates.distinct().size == dates.size)
            dates.forEach { java.time.LocalDate.parse(it) }
            require(tables.all { t -> t.polygon.size >= 3 && t.days.isNotEmpty() && t.days.all { it in 1..dates.size } && (t.approachNodeId != null || halls.any { it.id == t.routingArea }) })
            val map = VenueMap(event.getString("editionId"), halls, tables, event.getJSONArray("labels").objects().map {
                MapLabel(it.getString("text"), PlanPoint(it.getDouble("x"), it.getDouble("y")), it.getString("hall"))
            }, root.getJSONArray("places").objects().map { p ->
                MapPlace(p.getString("id"), p.getString("name"), p.getJSONArray("point").point(), p.getString("kind"),
                    p.getString("level"), p.getString("note"), p.getString("aliases"))
            }, root.getJSONArray("connections").objects().map {
                MapConnection(it.getString("id"), it.getString("name"), it.getJSONArray("points").points(), it.getString("level"), it.getString("note"))
            }, root.getJSONArray("bounds").doubles(), root.getJSONArray("overview").doubles(),
                dates = dates, admissionConfirmed = event.optBoolean("admissionConfirmed", true), sourceUrl = event.optString("sourceUrl"),
                seriesId = event.getString("seriesId"), venueId = root.getString("id"), timeZone = java.time.ZoneId.of(event.getString("timeZone")).id,
                eventDigest = sha256(eventJson.toByteArray()), rules = EventRules.parse(event, dates.size), title = event.optString("title", event.getString("editionId")), basemap = root.getString("basemap"), admissions = event.getJSONArray("admissions").objects().map(Admission::parse))
            require(map.bounds.size == 4 && map.overview.size == 4)
            require(map.placesById.size == map.places.size)
            require((halls.flatMap { it.polygon } + tables.flatMap { it.polygon } + map.places.map { it.point }).all(map::contains))
            return map
        }
    }
}

private fun addressKey(value: String) = Normalizer.normalize(value.trim(), Normalizer.Form.NFKC)
private fun JSONArray.strings() = (0 until length()).map(::getString)
private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
private fun JSONArray.points() = (0 until length()).map { getJSONArray(it).let { p -> PlanPoint(p.getDouble(0), p.getDouble(1)) } }
private fun JSONArray.point() = PlanPoint(getDouble(0), getDouble(1))
private fun JSONArray.doubles() = (0 until length()).map(::getDouble)

data class MapClue(val profile: AccountProfile, val tableId: String, val day: Int?, val address: String, val excerpt: String,
    val needsConfirmation: Boolean = false)

object MapMatching {
    fun clues(profiles: List<AccountProfile>, venue: VenueMap): List<MapClue> = profiles.flatMap { profile ->
        venue.displayBoothClues(profile.clues).filter { it.event == venue.event && !it.editionExcluded && it.context == ClueContext.DECLARED && it.booth != null }.mapNotNull { clue ->
            val day = clue.day
            if (day != null && day !in venue.days) return@mapNotNull null
            val address = clue.booth ?: return@mapNotNull null
            val id = if (clue.boothId != null) venue.byId[clue.boothId]?.takeIf { day == null || day in it.days }?.id
                else venue.resolve(address, day)
            if (id == null) return@mapNotNull null
            MapClue(profile, id, day, address, clue.excerpt,
                needsConfirmation = !clue.reviewed && (day == null || (clue.editionUnspecified && !clue.confirmed)))
        }.distinctBy { Triple(it.tableId, it.day, it.address) }
    }
}

