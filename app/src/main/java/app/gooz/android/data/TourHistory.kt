package app.gooz.android.data

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

/** Earlier local histories stored each snapshot as a string containing a full plan. */
internal object StopSnapshotSerializer : JsonTransformingSerializer<List<TourStop>>(ListSerializer(TourStop.serializer())) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonPrimitive && element.isString)
            dataJson.parseToJsonElement(element.content).jsonObject.getValue("stops")
        else element
}

private typealias Snapshot = @Serializable(with = StopSnapshotSerializer::class) List<TourStop>

/** Edit history contains list annotations only; undo never rewinds the user's location. */
@Serializable
data class TourHistory(@Required val past: List<Snapshot> = emptyList(), @Required val future: List<Snapshot> = emptyList()) {
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    fun record(before: List<TourStop>, after: List<TourStop>) =
        if (before == after) this else TourHistory((past + listOf(before)).takeLast(50))
    fun undo(current: TourPlan): Pair<TourPlan, TourHistory> = if (!canUndo) current to this else
        current.copy(stops = past.last()) to TourHistory(past.dropLast(1), future + listOf(current.stops))
    fun redo(current: TourPlan): Pair<TourPlan, TourHistory> = if (!canRedo) current to this else
        current.copy(stops = future.last()) to TourHistory(past + listOf(current.stops), future.dropLast(1))
    fun encode() = dataJson.encodeToString(this)

    internal fun validated(strict: Boolean = true): TourHistory {
        fun validate(entries: List<Snapshot>): List<Snapshot> {
            if (strict) require(entries.size <= 50)
            return entries.takeLast(50).map { TourPlan(stops = it).validated(strict).stops }
        }
        return TourHistory(validate(past), validate(future))
    }

    companion object {
        fun decode(text: String) = runCatching { parse(text, strict = false) }.getOrDefault(TourHistory())
        internal fun parse(text: String, strict: Boolean = true) = dataJson.decodeFromString<TourHistory>(text).validated(strict)
    }
}
