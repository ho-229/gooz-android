package app.gooz.android.map

import app.gooz.android.data.dataJson
import app.gooz.android.map.routing.RouteGeometry
import app.gooz.android.map.routing.VenueNavigator
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.ZipInputStream
import kotlinx.serialization.Serializable
import org.json.JSONObject

@Serializable
internal data class MapPackageManifest(
    val schemaVersion: Int, val basemap: String, val id: String, val event: String, val title: String,
    val revision: String, val dates: List<String>, val author: String, val sourceUrl: String, val license: String,
    val redistribution: String, val quality: String, val files: Map<String, String>,
) {
    private fun validate() {
        require(schemaVersion == 1 && basemap in setOf("venue-only", "tokyo-bigsight-v1"))
        require(id.matches(Regex("[a-z0-9][a-z0-9-]{0,47}")))
        require(event.isNotBlank() && event.length <= 40 && revision.isNotBlank() && revision.length <= 80)
        require(listOf(title, author, license, quality).all { it.isNotBlank() && it.length <= 200 })
        require(dates.size in 1..7 && dates.distinct() == dates && dates.sorted() == dates)
        dates.forEach { LocalDate.parse(it) }
        require(sourceUrl.length <= 2048 && URI(sourceUrl).let { it.scheme == "https" && it.host != null && it.userInfo == null })
        require(files.keys.containsAll(MapPackage.REQUIRED_FILES) && files.values.all { hash.matches(it) })
        val outdoor = files.keys - MapPackage.REQUIRED_FILES
        if (outdoor.isNotEmpty()) require(basemap == "tokyo-bigsight-v1" &&
            outdoor.containsAll(MapPackage.REQUIRED_OUTDOOR) && outdoor.all(MapPackage::isOutdoorFile))
        require(redistribution in setOf("permission-needed", "licensed"))
    }

    companion object {
        private val hash = Regex("[a-f0-9]{64}")
        fun parse(text: String) = dataJson.decodeFromString<MapPackageManifest>(text).also { it.validate() }
    }
}

/** Accept only bounded event files and known offline basemap resources. */
internal data class MapPackage(val manifest: MapPackageManifest, val content: Map<String, ByteArray>) {
    val digest get() = sha256(content.getValue("manifest.json"))
    fun text(name: String) = content.getValue(name).toString(Charsets.UTF_8)
    companion object {
        val REQUIRED_FILES = setOf("venue.json", "event.json", "navigation.json", "routing-draft.json", "indoor.json", "translations.json")
        val REQUIRED_OUTDOOR = setOf("style.json", "bigsight.pmtiles", "sprite.png", "sprite.json",
            "sprite@2x.png", "sprite@2x.json", "NOTICE.txt", "NOTO-OFL.txt", "POSITRON-LICENSE.md",
            "OPENFREEMAP-LICENSE.md").map { "outdoor/$it" }.toSet()
        private val glyphFile = Regex("""outdoor/fonts/Noto Sans Regular/[0-9]{1,5}-[0-9]{1,5}\.pbf""")
        fun isOutdoorFile(name: String) = name in REQUIRED_OUTDOOR || name == "outdoor/manifest.json" || glyphFile.matches(name)
        private const val MAX_FILE = 8 * 1024 * 1024
        private const val MAX_TOTAL = 48 * 1024 * 1024
        fun read(input: InputStream): MapPackage {
            val content = linkedMapOf<String, ByteArray>()
            var total = 0
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(content.size < 512 && (entry.name in REQUIRED_FILES || entry.name == "manifest.json" || isOutdoorFile(entry.name)) && !entry.isDirectory && entry.name !in content)
                    val limit = if (entry.name == "manifest.json") 64 * 1024 else MAX_FILE
                    val buffer = ByteArray(8192)
                    val output = ByteArrayOutputStream()
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= limit && total + output.size() + count <= MAX_TOTAL)
                        output.write(buffer, 0, count)
                    }
                    val data = output.toByteArray()
                    total += data.size
                    require(data.size <= limit && total <= MAX_TOTAL)
                    content[entry.name] = data
                }
            }
            return validate(content)
        }
        fun validate(content: Map<String, ByteArray>): MapPackage {
            require(content.keys.containsAll(REQUIRED_FILES + "manifest.json"))
            val manifest = MapPackageManifest.parse(content.getValue("manifest.json").toString(Charsets.UTF_8))
            require(content.keys == manifest.files.keys + "manifest.json")
            content["outdoor/style.json"]?.let { JSONObject(it.toString(Charsets.UTF_8)).getJSONArray("layers") }
            manifest.files.forEach { (name, hash) -> require(sha256(content.getValue(name)) == hash) }
            val pack = MapPackage(manifest, content)
            val venue = VenueMap.load(pack::text)
            require(venue.event == manifest.event && venue.dates == manifest.dates && venue.sourceUrl == manifest.sourceUrl)
            require(venue.halls.size <= 100 && venue.tables.size <= 30_000 && venue.places.size <= 500 && venue.labels.size <= 2_000 && venue.connections.size <= 500)
            if (venue.basemap == "tokyo-bigsight-v1") require(venue.bounds[0] >= 139.775 && venue.bounds[1] >= 35.615 && venue.bounds[2] <= 139.813 && venue.bounds[3] <= 35.645)
            val nav = VenueNavigator.parse(pack.text("navigation.json"), venue)
            require(venue.basemap == manifest.basemap)
            require(venue.bounds.let { (w,s,e,n) -> w >= -180 && e <= 180 && s >= -85 && n <= 85 && w < e && s < n })
            require(venue.overview.let { (w,s,e,n) -> w < e && s < n && venue.contains(PlanPoint(w,s)) && venue.contains(PlanPoint(e,n)) })
            require(venue.tables.all { it.id.isNotBlank() && it.label.length in 1..200 && it.mapLabel.length in 1..120 && it.level.isNotBlank() })
            require(venue.admissions.map { it.id }.distinct().size == venue.admissions.size)
            require(venue.admissions.all { it.nodeId in nav.byId && it.days.isNotEmpty() && it.days.all(venue.days::contains) })
            require(venue.tables.all { t -> t.approachNodeId == null || nav.byId[t.approachNodeId]?.level == t.level })
            require(venue.tables.none { it.id in nav.byId || it.id in venue.placesById })
            require(nav.nodes.size <= 1_000 && nav.edges.size <= 5_000)
            IndoorCatalog.parse(pack.text("indoor.json"), venue, nav)
            RouteGeometry.parse(pack.text("routing-draft.json"), venue).outdoor?.validate(nav)
            val translations = JSONObject(pack.text("translations.json"))
            require(translations.keys().asSequence().all { it in setOf("en", "zh", "ja") })
            return pack
        }
    }
}

internal fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).toHexString()
