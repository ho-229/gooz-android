package app.gooz.android.data

import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*

enum class VisitPriority { MUST, NORMAL, OPTIONAL }
enum class VisitStatus { PENDING, VISITED }
@Serializable
data class TourStop(@SerialName("id") val tableId: String, @Required val priority: VisitPriority = VisitPriority.NORMAL,
    @Required val status: VisitStatus = VisitStatus.PENDING)
@Serializable
data class TourPlan(
    @Required @SerialName("entry") val entryId: String = "",
    @Required val stops: List<TourStop> = emptyList(),
    @SerialName("resume") val resumeId: String? = null,
    @SerialName("admission") val admissionId: String? = null,
) {
    fun add(id: String) = if (stops.any { it.tableId == id }) this else copy(stops = stops + TourStop(id))
    fun remove(id: String) = copy(stops = stops.filterNot { it.tableId == id })
    fun move(id: String, offset: Int): TourPlan {
        val from = stops.indexOfFirst { it.tableId == id }
        if (from < 0) return this
        val list = stops.toMutableList(); val item = list.removeAt(from)
        list.add((from + offset).coerceIn(0, list.size), item)
        return copy(stops = list)
    }
    fun priority(id: String, value: VisitPriority) = copy(stops = stops.map { if (it.tableId == id) it.copy(priority = value) else it })
    // Visiting is a user annotation. Only a location-derived arrival changes the route origin.
    fun status(id: String, value: VisitStatus) = copy(
        stops = stops.map { if (it.tableId == id) it.copy(status = value) else it })
    fun arrive(id: String) = if (stops.none { it.tableId == id }) this else copy(resumeId = id)
    val pending get() = stops.filter { it.status == VisitStatus.PENDING }
    fun encode(): String = dataJson.encodeToString(this)

    companion object {
        fun decode(value: String): TourPlan = runCatching { parse(value, strict = false) }.getOrDefault(TourPlan())

        internal fun parse(text: String, strict: Boolean = true): TourPlan {
            val plan = try {
                dataJson.decodeFromString<TourPlan>(text)
            } catch (error: SerializationException) {
                if (strict) throw error
                // Previously stored local plans used additional visit states.
                val root = dataJson.parseToJsonElement(text).jsonObject
                val stops = root.getValue("stops").jsonArray.map { element ->
                    val row = element.jsonObject
                    if (row["status"]?.jsonPrimitive?.content == "VISITED") row
                    else JsonObject(row + ("status" to JsonPrimitive("PENDING")))
                }
                dataJson.decodeFromJsonElement<TourPlan>(JsonObject(root + ("stops" to JsonArray(stops))))
            }
            return plan.validated(strict)
        }
    }

    internal fun validated(strict: Boolean = true): TourPlan {
        val unique = stops.distinctBy { it.tableId }
        require(unique.all { it.tableId.isNotBlank() })
        if (strict) require(unique.size == stops.size)
        return copy(stops = unique, resumeId = resumeId?.takeIf(String::isNotBlank),
            admissionId = admissionId?.takeIf(String::isNotBlank))
    }
}
