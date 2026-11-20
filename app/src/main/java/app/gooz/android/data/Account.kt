@file:kotlinx.serialization.UseSerializers(InstantSerializer::class)
@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package app.gooz.android.data

import kotlinx.serialization.*
import java.text.Normalizer
import java.time.Instant
import java.util.Locale

@Serializable
enum class Platform(val value: String, val label: String) { @SerialName("x") X("x", "X"), @SerialName("pixiv") PIXIV("pixiv", "Pixiv") }
@Serializable
data class ProfilePost(val id: String, val text: String, val createdAt: Instant? = null)

@Serializable
data class Account(
    val platform: Platform,
    @EncodeDefault val platformUserId: String? = null,
    @EncodeDefault val handle: String? = null,
    @EncodeDefault val displayName: String? = null,
    // null = not fetched; "" = fetched and explicitly empty.
    val bio: String? = null,
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
    val sources: Set<String>,
    val avatarUrl: String? = null,
    val pinnedPosts: List<ProfilePost>? = null,
    val eventEdits: Map<String, EventEdit> = emptyMap(),
) {
    val key: String get() = "${platform.value}:${if (platformUserId != null) "id:$platformUserId" else "handle:$handle"}"
    val profileUrl: String get() = when (platform) {
        Platform.PIXIV -> "https://www.pixiv.net/users/$platformUserId"
        Platform.X -> if (handle != null) "https://x.com/$handle" else "https://x.com/i/user/$platformUserId"
    }
    val title: String get() = displayName?.takeIf { it.isNotBlank() } ?: handle?.let { "@$it" } ?: platformUserId.orEmpty()
    val identityLabel: String get() = handle?.let { "@$it" } ?: "ID $platformUserId"
}

fun normalizeText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

data class MergeResult(val accounts: List<Account>, val added: Int, val updated: Int, val unchanged: Int)

object AccountMerger {
    fun merge(existing: List<Account>, incoming: List<Account>): MergeResult {
        val records = existing.associateByTo(linkedMapOf()) { it.key }
        val handles = mutableMapOf<String, MutableSet<String>>()
        fun index(account: Account, remove: Boolean = false) {
            if (account.platform != Platform.X || account.handle == null) return
            val keys = handles.getOrPut(account.handle) { mutableSetOf() }
            if (remove) keys.remove(account.key) else keys.add(account.key)
        }
        existing.forEach { index(it) }
        for (account in incoming) {
            var next = account
            if (account.platform == Platform.X && account.handle != null) {
                if (account.platformUserId != null) {
                    val placeholder = records.remove("x:handle:${account.handle}")
                    if (placeholder != null) {
                        next = combine(placeholder, next)
                        index(placeholder, true)
                    }
                } else {
                    val candidates = handles[account.handle].orEmpty().mapNotNull(records::get).filter { it.platformUserId != null }
                    if (candidates.size == 1) {
                        // A handle-only record cannot replace verified identity/profile fields.
                        next = candidates.single().copy(
                            firstSeenAt = minOf(account.firstSeenAt, candidates.single().firstSeenAt),
                            lastSeenAt = maxOf(account.lastSeenAt, candidates.single().lastSeenAt),
                            sources = candidates.single().sources + account.sources,
                            eventEdits = EventEdits.merge(candidates.single().eventEdits, account.eventEdits),
                        )
                    }
                }
            }
            records[next.key]?.let { previous ->
                next = combine(previous, next)
                index(previous, true)
            }
            records[next.key] = next
            index(next)
        }
        val old = existing.associateBy { it.key }
        var added = 0
        var updated = 0
        var unchanged = 0
        // Count unique final identities touched by this import, including handle promotions.
        val incomingKeys = incoming.map { it.key }.toSet()
        val incomingHandles = incoming.filter { it.platform == Platform.X }.mapNotNull { it.handle }.toSet()
        for (next in records.values) {
            val previous = old[next.key] ?: if (next.platform == Platform.X && next.handle != null) old["x:handle:${next.handle}"] else null
            if (previous == null) added++
            else if (previous != next) updated++
            else if (next.key in incomingKeys || (next.platform == Platform.X && next.handle in incomingHandles)) unchanged++
        }
        return MergeResult(records.values.toList(), added, updated, unchanged)
    }

    private fun combine(previous: Account, incoming: Account): Account {
        val newer = incoming.lastSeenAt >= previous.lastSeenAt
        val preferred = if (newer) incoming else previous
        val fallback = if (newer) previous else incoming
        return preferred.copy(
            platformUserId = incoming.platformUserId ?: previous.platformUserId,
            handle = preferred.handle ?: fallback.handle,
            displayName = preferred.displayName?.takeIf { it.isNotBlank() } ?: fallback.displayName,
            bio = preferred.bio ?: fallback.bio,
            avatarUrl = preferred.avatarUrl ?: fallback.avatarUrl,
            pinnedPosts = preferred.pinnedPosts ?: fallback.pinnedPosts,
            eventEdits = EventEdits.merge(previous.eventEdits, incoming.eventEdits),
            firstSeenAt = minOf(previous.firstSeenAt, incoming.firstSeenAt),
            lastSeenAt = maxOf(previous.lastSeenAt, incoming.lastSeenAt),
            sources = previous.sources + incoming.sources,
        )
    }
}
