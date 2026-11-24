package app.gooz.android.map

import java.text.Normalizer

data class AddressGroup(val id: String, val parentId: String?, val label: String,
    val aliases: List<String>, val placeId: String?) {
    fun matches(term: String) = label == term || aliases.any { it.equals(term, ignoreCase = true) }
}

/** Groups and booths can both be direct children, including at the root (null). */
class AddressTree(groups: List<AddressGroup>, tables: List<VenueTable>) {
    val byId = groups.associateBy { it.id }
    val byPlace = groups.mapNotNull { g -> g.placeId?.let { it to g } }.toMap()
    private val groupsByParent = groups.groupBy { it.parentId }
    private val tablesByParent = tables.groupBy { it.addressParentId }

    init {
        require(byId.size == groups.size && byPlace.size == groups.count { it.placeId != null })
        require(groups.all { it.id.isNotBlank() && it.label.isNotBlank() })
        require(tables.all { it.addressParentId == null || it.addressParentId in byId })
        // Only trees rooted at null are reachable. Orphans and cycles fail this check.
        require(descendants(null).count() == groups.size) { "Invalid address group ancestry" }
    }

    private fun descendants(parent: String?): Sequence<AddressGroup> = sequence {
        val queue = ArrayDeque(groupsByParent[parent].orEmpty())
        while (queue.isNotEmpty()) {
            val group = queue.removeFirst()
            yield(group)
            queue.addAll(groupsByParent[group.id].orEmpty())
        }
    }

    fun members(group: AddressGroup): Sequence<VenueTable> = sequence {
        yieldAll(tablesByParent[group.id].orEmpty())
        for (child in descendants(group.id)) yieldAll(tablesByParent[child.id].orEmpty())
    }

    fun children(parent: String?, day: Int) = groupsByParent[parent].orEmpty().filter { group ->
        members(group).any { day in it.days }
    }
    fun booths(parent: String?, day: Int) = tablesByParent[parent].orEmpty().filter { day in it.days }
    fun ancestors(group: AddressGroup) = generateSequence(group) { byId[it.parentId] }.toList().asReversed()
}

internal fun VenueMap.caption(group: AddressGroup): String {
    val label = placesById[group.placeId]?.name ?: group.label
    return group.aliases.firstOrNull()?.let { "$label · $it" } ?: label
}

internal fun addressQuery(text: String): String = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC)

/** Expand package-supplied aliases, then use the same address grammar as the printed label. */
internal fun VenueMap.findGroupAddress(query: String, day: Int): List<VenueTable> {
    val term = addressQuery(query)
    return buildList {
        for (group in addressTree.byId.values) {
            val prefix = (group.aliases + group.label).firstOrNull { name ->
                name.isNotEmpty() && term.length > name.length && term.startsWith(name, ignoreCase = name != group.label)
            } ?: continue
            val rest = term.substring(prefix.length).trimStart(' ', '-')
            if (rest.isEmpty()) continue
            val direct = addressTree.booths(group.id, day)
            val printed = direct.filter { it.mapLabel == rest }
            if (printed.isNotEmpty()) addAll(printed)
            else {
                val ids = candidates(group.label + "-" + rest.trimStart('0').lowercase(), day).mapTo(hashSetOf()) { it.id }
                addAll(direct.filter { it.id in ids })
            }
        }
    }.distinctBy { it.id }
}
