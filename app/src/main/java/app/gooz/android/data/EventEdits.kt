@file:kotlinx.serialization.UseSerializers(InstantSerializer::class)

package app.gooz.android.data

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
data class Edit<T>(val updatedAt: Instant, val value: T)
@Serializable
enum class EditionStatus { PENDING, CONFIRMED, EXCLUDED }
@Serializable
data class EventLocation(val address: String, val day: Int, val updatedAt: Instant? = null)
@Serializable
data class EventEdit(val locations: Edit<List<EventLocation>?>? = null, val priorities: Map<Int, Edit<String?>> = emptyMap(),
    val edition: Edit<EditionStatus?>? = null)

object EventEdits {
    fun merge(a: Map<String, EventEdit>, b: Map<String, EventEdit>): Map<String, EventEdit> {
        fun <T> newer(x: Edit<T>?, y: Edit<T>?): Edit<T>? = when {
            x == null -> y; y == null -> x; y.updatedAt > x.updatedAt -> y; else -> x
        }
        return (a.keys + b.keys).associateWith { event ->
            val x = a[event]; val y = b[event]
            EventEdit(newer(x?.locations, y?.locations), (x?.priorities.orEmpty().keys + y?.priorities.orEmpty().keys)
                .associateWith { newer(x?.priorities?.get(it), y?.priorities?.get(it))!! }, newer(x?.edition, y?.edition))
        }
    }

    internal fun validate(edits: Map<String, EventEdit>) {
        require(edits.size <= 50)
        for ((event, edit) in edits) {
            require(eventId.matches(event))
            val locations = edit.locations?.value.orEmpty()
            require(locations.size <= 7 && locations.distinctBy { it.day }.size == locations.size)
            require(locations.all { it.day in 1..7 && it.address.length <= 80 })
            require(edit.priorities.all { (day, priority) ->
                day in 1..7 && (priority.value == null || VisitPriority.entries.any { it.name == priority.value })
            })
        }
    }

    private val eventId = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
}
