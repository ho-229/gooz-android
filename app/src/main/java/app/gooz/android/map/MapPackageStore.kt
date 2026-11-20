package app.gooz.android.map

import android.content.Context
import app.gooz.android.data.dataJson
import java.io.File
import java.io.InputStream

internal data class InstalledMap(val manifest: MapPackageManifest, val token: String?, val bytes: Long) {
    val bundled get() = token == null
    val key get() = "${manifest.id}:${token ?: manifest.revision}"
}

/** Installed revisions are immutable; switch the index only after complete validation/write. */
internal class MapPackageStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("map-packages-v1", 0)
    private val root = File(context.filesDir, "map-packages")
    private fun index(): Map<String, String> = runCatching {
        dataJson.decodeFromString<Map<String, String>>(prefs.getString("installed", "{}").orEmpty()).filter { (id, token) ->
            id.matches(Regex("[a-z0-9][a-z0-9-]{0,47}")) && token.matches(Regex("[a-f0-9]{64}"))
        }
    }.getOrDefault(emptyMap())
    private fun bundled(id: String) = context.assets.open("maps/packages/$id/manifest.json").bufferedReader().use { MapPackageManifest.parse(it.readText()) }
    fun maps(): List<InstalledMap> {
        val included = context.assets.list("maps/packages").orEmpty().mapNotNull { id -> runCatching { InstalledMap(bundled(id), null, 0) }.getOrNull() }.associateBy { it.manifest.id }
        val installed = index().mapNotNull { (id, token) -> runCatching {
            val directory = File(root, token)
            val manifest = MapPackageManifest.parse(File(directory, "manifest.json").readText())
            require(manifest.id == id)
            InstalledMap(manifest, token, directory.listFiles().orEmpty().sumOf { it.length() })
        }.getOrNull() }.associateBy { it.manifest.id }
        return (included + installed).values.sortedByDescending { it.manifest.dates.first() }
    }
    fun selected(maps: List<InstalledMap> = maps()): InstalledMap {
        val id = prefs.getString("selected", null)
        return maps.find { it.manifest.id == id } ?: maps.first()
    }
    fun select(map: InstalledMap) { check(prefs.edit().putString("selected", map.manifest.id).commit()) }
    fun read(map: InstalledMap, name: String): String {
        require(name in MapPackage.REQUIRED_FILES)
        return if (map.token != null) File(File(root, map.token), name).readText()
        else context.assets.open("maps/packages/${map.manifest.id}/$name").bufferedReader().use { it.readText() }
    }
    fun install(input: InputStream): InstalledMap {
        val pack = MapPackage.read(input)
        val destination = File(root, pack.digest)
        if (!destination.exists()) {
            root.mkdirs()
            val staging = File(root, "staging-${java.util.UUID.randomUUID()}")
            check(staging.mkdir())
            try {
                pack.content.forEach { (name, data) -> File(staging, name).writeBytes(data) }
                check(staging.renameTo(destination))
            } finally { staging.deleteRecursively() }
        }
        val previous = index()
        check(prefs.edit().putString("installed", dataJson.encodeToString(previous + (pack.manifest.id to pack.digest))).commit())
        previous[pack.manifest.id]?.takeIf { it != pack.digest && it !in index().values }?.let { File(root, it).deleteRecursively() }
        return InstalledMap(pack.manifest, pack.digest, pack.content.values.sumOf { it.size.toLong() })
    }
    fun remove(map: InstalledMap) {
        if (map.token == null) return
        val next = index() - map.manifest.id
        check(prefs.edit().putString("installed", dataJson.encodeToString(next)).commit())
        if (map.token !in next.values) File(root, map.token).deleteRecursively()
        // A bundled revision with the same id becomes available again. Personal plans stay separate.
        val remaining = maps()
        if (remaining.none { it.manifest.id == map.manifest.id }) select(remaining.first())
    }
}
