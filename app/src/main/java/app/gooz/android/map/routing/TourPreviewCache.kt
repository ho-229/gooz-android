package app.gooz.android.map.routing

import app.gooz.android.data.TourPlan
import app.gooz.android.i18n.Strings
import app.gooz.android.i18n.UiText
import java.io.File
import java.io.IOException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual

/** Last ticket-based preview per map/day. Live origins and reroutes always use their current fix. */
internal class TourPreviewCache(private val directory: File, private val mapId: String, private val revision: String, strings: Strings) {
    @Serializable
    private data class Preview(val revision: String, val plan: TourPlan, val legs: List<GuideRoute>)

    // Package translations and Android locale are both part of the cache revision.
    private val json = Json {
        serializersModule = SerializersModule {
            contextual(UiText::class, object : KSerializer<UiText> {
                override val descriptor = PrimitiveSerialDescriptor("RouteCaption", PrimitiveKind.STRING)
                override fun serialize(encoder: Encoder, value: UiText) = encoder.encodeString(strings.resolve(value))
                override fun deserialize(decoder: Decoder) = UiText(decoder.decodeString())
            })
        }
    }

    fun prepare(planner: TourPlanner, plan: TourPlan, day: Int): PreparedTour? {
        if (plan.stops.isEmpty()) return null
        val file = File(directory, "$mapId-$day.json")
        val cached = try {
            if (file.isFile) json.decodeFromString<Preview>(file.readText()) else null
        } catch (_: IOException) { null } catch (_: SerializationException) { null }
        if (cached != null && cached.revision == revision && cached.plan == plan &&
            cached.legs.map { it.destination.id } == plan.pending.map { it.tableId } && cached.legs.all { it.day == day }) {
            return PreparedTour.fromRoutes(cached.legs)
        }

        val prepared = planner.prepare(plan, day) ?: return null
        try {
            directory.mkdirs()
            val temp = File.createTempFile("preview-", ".tmp", directory)
            try {
                temp.writeText(json.encodeToString(Preview(revision, plan, prepared.legs.map { it.route })))
                temp.renameTo(file)
            } finally { temp.delete() }
        } catch (_: IOException) { /* Storage pressure should not prevent navigation. */ }
        return prepared
    }
}
