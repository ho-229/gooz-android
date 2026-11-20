package app.gooz.android.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream

@Serializable
private data class BackupFile(val format: String, val following: FollowingFile, val editions: Map<String, EditionBackup>)

@Serializable
private data class EditionBackup(val days: Map<String, DayBackup>, val locations: Map<String, BoothCorrection>? = null)

@Serializable
private data class DayBackup(
    val plan: TourPlan? = null,
    val history: TourHistory? = null,
    val priorities: Map<String, VisitPriority>? = null,
)

/** Personal data only. All edition and booth references remain usable without an installed map. */
internal class UserBackup private constructor(val accounts: List<Account>, private val editions: Map<String, EditionBackup>) {
    val editionCount get() = editions.size

    fun encode(): ByteArray {
        val following = AccountJson.payload(accounts)
        return dataJson.encodeToString(BackupFile(FORMAT, following, editions)).encodeToByteArray()
            .also { require(it.size <= MAX_BYTES) }
    }

    fun preferences(): Map<String, String> = buildMap {
        for ((id, edition) in editions) {
            require(id.isNotBlank() && id.length <= 64)
            edition.locations?.let { put("$id-booth-locations-by-day", encodeBoothLocations(it)) }
            for ((day, data) in edition.days) {
                require(day in dayKeys)
                val key = "$id-$day"
                data.plan?.let { put(key, it.validated().encode()) }
                data.history?.let { put("$key-history", it.validated().encode()) }
                data.priorities?.let { put("$key-clue-priorities", dataJson.encodeToString(it)) }
            }
        }
    }

    companion object {
        private const val FORMAT = "gooz-user-backup"
        private const val MAX_BYTES = 64 * 1024 * 1024
        private val dayKeys = (1..7).map(Int::toString)
        private val dayKey = Regex("(.+)-([1-7])(?:-(clue-priorities|history))?")

        fun capture(accounts: List<Account>, prefs: Map<String, *>): UserBackup {
            val locations = mutableMapOf<String, Map<String, BoothCorrection>>()
            val days = mutableMapOf<String, MutableMap<String, DayBackup>>()
            for ((key, raw) in prefs) {
                if (key.endsWith("-booth-locations-by-day")) {
                    locations[key.removeSuffix("-booth-locations-by-day")] = readStoredBoothLocations(JSONObject(raw as String))
                    continue
                }
                val (id, day, type) = dayKey.matchEntire(key)?.destructured ?: continue
                val edition = days.getOrPut(id) { mutableMapOf() }
                val previous = edition[day] ?: DayBackup()
                val value = raw as String
                edition[day] = when (type) {
                    "history" -> previous.copy(history = TourHistory.parse(value, strict = false))
                    "clue-priorities" -> previous.copy(priorities = dataJson.decodeFromString<Map<String, VisitPriority>>(value))
                    else -> previous.copy(plan = TourPlan.parse(value, strict = false))
                }
            }
            val editions = (locations.keys + days.keys).associateWith { EditionBackup(days[it].orEmpty(), locations[it]) }
            return UserBackup(accounts.map { it.copy(eventEdits = emptyMap()) }, editions).also { it.preferences() }
        }

        fun read(stream: InputStream): UserBackup {
            val text = stream.readBounded(MAX_BYTES) { throw IllegalArgumentException("Backup exceeds size limit") }
                .decodeToString(throwOnInvalidSequence = true)
            val file = Json.decodeFromString<BackupFile>(text)
            require(file.format == FORMAT)
            require(dataJson.encodeToString(file.following).encodeToByteArray().size <= AccountJson.MAX_BYTES)
            val accounts = AccountJson.accounts(file.following)
            require(accounts.distinctBy { it.key }.size == accounts.size && accounts.all { it.eventEdits.isEmpty() })
            return UserBackup(accounts, file.editions).also { it.preferences() }
        }
    }
}

internal class UserBackupStore(context: Context, private val repository: AccountRepository) {
    private val prefs = context.getSharedPreferences("tour-plans-v1", Context.MODE_PRIVATE)
    private val pending = AtomicFile(File(context.filesDir, "pending-user-restore.json"))
    fun snapshot() = UserBackup.capture(repository.load(), prefs.all)

    fun restore(backup: UserBackup) {
        val bytes = backup.encode()
        val stream = pending.startWrite()
        try { stream.write(bytes); pending.finishWrite(stream) }
        catch (error: Throwable) { pending.failWrite(stream); throw error }
        apply(backup)
    }

    fun recover(): Boolean {
        val stream = try { pending.openRead() } catch (_: java.io.FileNotFoundException) { return false }
        apply(stream.use(UserBackup::read))
        return true
    }

    private fun apply(backup: UserBackup) {
        val entries = backup.preferences()
        repository.save(backup.accounts)
        val changes = prefs.edit().clear()
        entries.forEach { (key, value) -> changes.putString(key, value) }
        check(changes.commit())
        pending.delete()
    }
}
