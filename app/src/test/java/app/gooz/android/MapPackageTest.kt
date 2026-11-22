package app.gooz.android

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ClueContext
import app.gooz.android.analysis.RecognitionRules
import app.gooz.android.data.BoothCorrection
import app.gooz.android.data.BoothLocation
import app.gooz.android.data.TourPlan
import app.gooz.android.map.*
import app.gooz.android.map.booths.*
import app.gooz.android.map.routing.*
import app.gooz.android.map.rules.EditionVocabulary
import app.gooz.android.map.rules.EventRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MapPackageTest {
    private fun content(id: String = "c109") = fixtureDirectory(id).listFiles()!!.associate { it.name to it.readBytes() }
    private fun zip(files: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { z -> files.forEach { (name, data) -> z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() } }
    }.toByteArray()
    private fun rejects(files: Map<String, ByteArray>) {
        assertTrue(runCatching { MapPackage.read(zip(files).inputStream()) }.isFailure)
    }
    private fun rehash(files: Map<String, ByteArray>): Map<String, ByteArray> {
        val manifest = JSONObject(files.getValue("manifest.json").toString(Charsets.UTF_8))
        MapPackage.REQUIRED_FILES.forEach { manifest.getJSONObject("files").put(it, sha256(files.getValue(it))) }
        return files + ("manifest.json" to manifest.toString().toByteArray())
    }
    @Test fun anotherFairResolvesPrintedLabelsByDayAndNavigatesToTheApproachFloor() {
        val files = fixtureDirectory("ink-fair").listFiles()!!.associate { it.name to it.readBytes() }
        val pack = MapPackage.read(zip(files).inputStream())
        val map = VenueMap.load(pack::text)
        assertEquals(setOf("n17", "g05"), map.candidates("Ａ１７", 1).map { it.id }.toSet())
        assertNull(map.resolve("A17", 1))
        assertEquals("g05", map.resolve("A17", 2))
        assertEquals("b42", map.resolve("42", 1))
        val nav = VenueNavigator.parse(pack.text("navigation.json"), map)
        val geometry = RouteGeometry.parse(pack.text("routing-draft.json"), map)
        val planner = TourPlanner(map, nav, geometry)
        val trip = TourPlan().chooseAdmission(map.admissions.single()).add("b42").add("g05")
        val path = planner.prepare(TourPlan.decode(trip.encode()), 2)!!.path
        assertEquals("upper", path.route.destination.level)
        assertEquals(nav.byId.getValue("gallery-desk").point, path.route.destination.point)
        assertEquals("g05", path.route.destination.id)
        assertEquals(1, path.route.floorChanges)
        val floors = IndoorCatalog.parse(pack.text("indoor.json"), map, nav)
        assertEquals("up", floors.routeTransfers(path.route, "ground").single().direction)
        val artist = AccountProfile.create(account().copy(displayName = map.title, bio = ""), RecognitionRules(listOf(map.vocabulary), map.testCalendar()))
        assertEquals(ClueContext.MENTION, venueProfiles(listOf(artist), map).single().clues.single().context)
        val correction = BoothCorrection(listOf(BoothLocation("A17", 1, "g05")), reviewed = true)
        val renamed = map.copy(tables = map.tables.map { if (it.id == "g05") it.copy(label = "Gallery 5", aliases = emptyList()) else it })
        val confirmed = venueProfiles(listOf(artist), renamed, mapOf(artist.account.key to correction))
        assertEquals("g05", MapMatching.clues(confirmed, renamed).single().tableId)
        val comiket = testProfile(account().copy(displayName = "木曜 西ひ28b"))
        assertTrue(MapMatching.clues(venueProfiles(listOf(comiket), map), map).isEmpty())
    }

    @Test fun packageVocabularyControlsExtractionWithoutChangingFormat() {
        val files = fixtureDirectory("ink-fair").listFiles()!!.associate { it.name to it.readBytes() }
        val pack = MapPackage.read(zip(files).inputStream())
        val venue = VenueMap.load(pack::text)
        fun placements(text: String, map: VenueMap = venue): List<MapClue> {
            val rules = RecognitionRules(listOf(map.vocabulary), map.testCalendar())
            val profile = AccountProfile.create(account().copy(displayName = text, bio = ""), rules)
            return MapMatching.clues(venueProfiles(listOf(profile), map), map)
        }
        val source = "春墨27 末日 摊位 A17"
        val match = placements(source).single()
        assertEquals("g05", match.tableId)
        assertEquals(2, match.day)
        assertEquals(source, match.excerpt)
        assertTrue(placements(source, fixtureVenue("c109")).isEmpty())
        assertTrue(placements("春墨27 首日 摊位 A17").isEmpty())
        assertTrue(placements("春墨27 末日 摊位 A17 不参加").isEmpty())
        assertTrue(placements("Ink Spring 270 final day booth 42").isEmpty())
        assertTrue(placements("https://example.org/春墨27 末日 摊位 42").isEmpty())
        assertTrue(placements(source, venue.copy(rules = EventRules())).isEmpty())
        assertEquals("b42", placements("春墨27 首日 Desk #42").single().tableId)
        assertEquals("b42", venue.resolve("Desk #42", 1))
        assertTrue(placements("春墨27 首日 Desk #43").isEmpty())
        val colliding = venue.copy(rules = venue.rules.copy(editionAliases = listOf("Desk #42")))
        assertTrue(placements("Desk #42 首日", colliding).isEmpty())
        val wrongDay = JSONObject(pack.text("event.json"))
        wrongDay.getJSONObject("rules").getJSONObject("dayAliases").put("3", org.json.JSONArray().put("Final day"))
        rejects(rehash(files + ("event.json" to wrongDay.toString().toByteArray())))
    }

    @Test fun thirdPartyPackageWorksFromProfileToMapAndAiEvidence() {
        val directory = fixtureDirectory("ink-fair")
        val venue = VenueMap.load { File(directory, it).readText() }
        val vocabulary = EditionVocabulary.fromEvent(JSONObject(File(directory, "event.json").readText()))
        val rules = RecognitionRules(listOf(testVenue.vocabulary, vocabulary), venue.testCalendar())
        val original = "春墨27 首日 Desk #42 / 末日 摊位 A17"
        val artist = account().copy(displayName = original, bio = "")
        val profile = AccountProfile.create(artist, rules)
        assertEquals(listOf(1, 2), profile.clues.map { it.day })
        assertTrue(profile.clues.all { it.event == venue.event && it.excerpt == original.substring(it.start, it.end) })
        assertEquals(listOf("b42", "g05"), MapMatching.clues(venueProfiles(listOf(profile), venue), venue).map { it.tableId })
        val pending = AccountProfile.create(artist.copy(displayName = "春墨27 摊位 A17"), rules)
        assertNull(pending.clues.single().day)
        assertTrue(MapMatching.clues(venueProfiles(listOf(pending), testVenue), testVenue).isEmpty())
        assertTrue(app.gooz.android.analysis.LlmAssist.needsHelp(pending, venue))
        val row = JSONObject().put("edition", venue.event).put("source", "name")
            .put("quote", original).put("day", 2).put("booth", "A17")
        val result = JSONObject().put("locations", org.json.JSONArray().put(row))
        assertEquals(2, app.gooz.android.analysis.LlmAssist.validate(result, artist, venue).single().day)
        val mixedPost = app.gooz.android.data.ProfilePost("42", "#C109\nInk Fair\n1日目 東A01a")
        val mixed = AccountProfile.create(artist.copy(displayName = "", pinnedPosts = listOf(mixedPost)), rules)
        assertTrue(mixed.clues.filter { it.booth != null }.single().editionUnspecified)
        row.put("edition", "C109")
        assertTrue(app.gooz.android.analysis.LlmAssist.validate(result, artist, venue).isEmpty())
    }

    @Test fun implicitPlacementsRequireOneSeriesAndOrdinalsCanExceedThree() {
        val directory = fixtureDirectory("ink-fair")
        val event = JSONObject(File(directory, "event.json").readText())
        event.getJSONObject("rules").getJSONObject("recognition").put("implicitAddress", true)
        val vocab = EditionVocabulary.fromEvent(event)
        val artist = account().copy(displayName = "day 4 Desk #42", bio = "")
        fun parse(vararg entries: EditionVocabulary) = AccountProfile.create(artist, RecognitionRules(entries.toList(), emptyMap())).clues
        assertEquals(4, parse(vocab).single().day)
        assertTrue(parse(vocab, vocab.copy(series = "other-fair", event = "other-edition")).isEmpty())
    }

    @Test fun installedEditionControlsProfileExtractionAndManualLookup() {
        val original = content()
        val event = JSONObject(original.getValue("event.json").toString(Charsets.UTF_8))
        val form = JSONObject().put("pattern", "Desk#([0-9]{2})").put("label", "西あ-{1}")
        event.getJSONObject("rules").put("boothSyntax", JSONObject().put("forms", org.json.JSONArray().put(form)))
        fun files() = rehash(original + ("event.json" to event.toString().toByteArray()))
        val pack = MapPackage.read(zip(files()).inputStream())
        val venue = VenueMap.load(pack::text)
        val rules = RecognitionRules(listOf(venue.vocabulary), venue.testCalendar())
        val artist = account().copy(displayName = "C109 1日目 Desk#31", bio = "")
        val raw = AccountProfile.create(artist, rules)
        val id = venue.resolve("西あ-31", 1)
        assertNotNull(id)
        assertEquals(id, venue.resolve("Desk#31", 1))
        assertEquals(id, MapMatching.clues(venueProfiles(listOf(raw), venue), venue).single().tableId)
        assertTrue(AccountProfile.create(artist, rules.copy(editions = listOf(venue.vocabulary.copy(rules = venue.rules.copy(boothSyntax = null))))).clues.none { it.booth != null })
        form.put("label", "{2}")
        rejects(files())
        form.put("label", "{1}").put("pattern", "[")
        rejects(files())
    }

    @Test fun packagesValidateAndKeepThreeDaysAndOfficialOmissions() {
        MapPackage.read(zip(content("c108")).inputStream())
        val pack = MapPackage.read(zip(content()).inputStream())
        val map = VenueMap.load(pack::text)
        assertEquals(listOf(1, 2, 3), map.days.toList())
        assertEquals(listOf(5599, 5547, 5511), map.days.map { day -> map.tables.count { day in it.days } })
        assertEquals(setOf(1, 2), map.byId.getValue("東イ-01").days)
        assertEquals(setOf(1, 2), map.byId.getValue("東O-01").days)
        assertEquals(setOf(1, 2, 3), map.byId.getValue("東P-01").days)
        assertEquals(setOf(1, 3), map.byId.getValue("西き-01").days)
        for (id in listOf("東ア-89", "西あ-35", "西あ-62", "西め-20", "西め-65", "東ヨ-01")) assertNull(id, map.byId[id])
        assertFalse(map.admissionConfirmed)
        val nav = VenueNavigator.parse(pack.text("navigation.json"), map)
        assertEquals("C108", JSONObject(pack.text("navigation.json")).getString("admissionBasedOn"))
        val planner = TourPlanner(map, nav, RouteGeometry.parse(pack.text("routing-draft.json"), map))
        for (admission in map.admissions) {
            assertTrue(nav.byId.containsKey(admission.nodeId))
            assertNotNull(planner.prepare(TourPlan().chooseAdmission(admission).add("南t-01"), 1))
        }
        assertEquals(3, GuideSession.decode(GuideSession(day = 3).encode()).day)
        assertNull(nav.plan(map, GuideSession().begin("西き-01", 2, "west2@1F").chooseOrigin("west@1F")).route)
        assertNotNull(nav.plan(map, GuideSession().begin("西き-01", 3, "west2@1F").chooseOrigin("west@1F")).route)
    }
    @Test fun thirdDayWeekdayClueResolvesUsingPackageCalendar() {
        val pack = MapPackage.validate(content())
        val map = VenueMap.load(pack::text)
        val account = account(id = "1").copy(displayName = "C109(木)東W48a", bio = "")
        val profile = testProfile(account)
        val clues = MapMatching.clues(venueProfiles(listOf(profile), map), map)
        assertEquals(3, clues.single().day)
        assertEquals("東W-48", clues.single().tableId)
    }
    @Test fun datesUseTheSelectedPackageAndConflictsDoNotProduceTargets() {
        val map = VenueMap.load(MapPackage.validate(content())::text)
        for (name in listOf("C109 12/31 東W48a", "C109 １２月３１日 東W48a", "C109 三日目 東W48a")) {
            val profile = testProfile(account(id = "1").copy(displayName = name, bio = ""))
            assertEquals(name, 3, MapMatching.clues(venueProfiles(listOf(profile), map), map).single().day)
        }
        val profile = testProfile(account(id = "2").copy(displayName = "C109 12/31 (水) 東W48a", bio = ""))
        val resolved = venueProfiles(listOf(profile), map)
        assertEquals(ClueContext.UNCERTAIN, resolved.single().clues.single().context)
        assertTrue(MapMatching.clues(resolved, map).isEmpty())
    }
    @Test fun archiveRejectsUnexpectedPathsOversizeAndCorruption() {
        rejects(content() + ("../outside.json" to byteArrayOf(1)))
        rejects(content() + ("script.js" to byteArrayOf(1)))
        rejects(content() - "indoor.json")
        rejects(content() + ("event.json" to "{}".toByteArray()))
        rejects(content() + ("event.json" to ByteArray(8 * 1024 * 1024 + 1)))
    }
    @Test fun matchingHashesDoNotHideCrossEditionMismatch() {
        val files = content()
        val nav = JSONObject(files.getValue("navigation.json").toString(Charsets.UTF_8)).put("event", "C108")
        rejects(rehash(files + ("navigation.json" to nav.toString().toByteArray())))
        val manifest = JSONObject(files.getValue("manifest.json").toString(Charsets.UTF_8)).put("basemap", "arbitrary-url")
        rejects(files + ("manifest.json" to manifest.toString().toByteArray()))
    }
}
