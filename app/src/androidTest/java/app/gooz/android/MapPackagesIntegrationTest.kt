package app.gooz.android

import android.graphics.Bitmap
import android.graphics.RectF
import android.view.View
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.hamcrest.Matcher
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/** Run on the disposable emulator, never against a user's imported account data. */
class MapPackagesIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun ready() {
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("venue-map") and SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, compose.activity.getString(R.string.text_map_ready))).fetchSemanticsNodes().isNotEmpty() }
        native { assertNotNull(it.style) }
    }
    private fun native(block: (MapLibreMap) -> Unit) {
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Wait for MapLibre's native frame, independent of Compose's clock"
            override fun perform(controller: UiController, view: View) {
                controller.loopMainThreadForAtLeast(1200)
                (view as MapView).getMapAsync(block)
            }
        })
    }
    private fun shot(name: String) {
        val directory = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "").apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    @Test fun importedIndependentVenueRendersAndSwitchesDays() {
        val store = MapPackageStore(instrumentation.targetContext)
        val original = store.selected()
        val imported = instrumentation.context.assets.open("ink-fair.zip").use(store::install)
        try {
            store.select(imported)
            compose.activityRule.scenario.recreate()
            ready()
            native { map -> assertNotNull(map.style?.getLayer("table-fill")) }
            compose.onNodeWithTag("map-options").performClick()
            compose.onNodeWithTag("map-day-2").performClick()
            compose.onNodeWithTag("map-options").assertTextContains("2", substring = true)
        } finally {
            store.select(original)
            store.remove(imported)
        }
    }
    @Test fun latestIsDefaultAndFastRoundTripsKeepNativeMapVisible() {
        val context = instrumentation.targetContext
        val store = MapPackageStore(context)
        val prefs = context.getSharedPreferences("map-packages-v1", 0)
        val previous = prefs.getString("selected", null)
        try {
            prefs.edit().remove("selected").commit()
            assertEquals("c109", store.selected().manifest.id)
            store.select(store.maps().first { it.manifest.id == "c108" })
            assertEquals("c108", MapPackageStore(context).selected().manifest.id)
            store.select(store.maps().first { it.manifest.id == "c109" })
            compose.activityRule.scenario.recreate(); ready()
            repeat(3) {
                compose.onNodeWithTag("app-settings").performClick()
                compose.onNodeWithTag("settings-maps").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("map-use-c108").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("map-use-c108").performScrollTo().performClick()
                compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("map-use-c109") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                // Return immediately, without waiting for the previous map to load.
                compose.onNodeWithTag("map-use-c109").performScrollTo().performClick()
                pressBack(); pressBack(); ready()
                compose.onNodeWithTag("map-options").assertTextContains("C109", substring = true).performClick()
                compose.onNodeWithTag("map-focus-east1").performClick()
                native { map ->
                    assertNotNull(map.style?.getLayer("table-fill"))
                    assertFalse("Native map must still render booths after switching", map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "table-fill").isEmpty())
                }
            }
            shot("map-fast-switch")
        } finally {
            prefs.edit().apply { if (previous == null) remove("selected") else putString("selected", previous) }.commit()
        }
    }
    @Test fun importedRevisionSwitchesDaysPersistsAndFallsBackWithoutDeletingPlans() {
        val context = instrumentation.targetContext
        val store = MapPackageStore(context)
        val original = store.selected()
        val plans = context.getSharedPreferences("tour-plans-v1", 0).all.toMap()
        val files = (MapPackage.REQUIRED_FILES + "manifest.json").associateWith { name ->
            context.assets.open("maps/packages/c109/$name").use { it.readBytes() }
        }.toMutableMap()
        files["manifest.json"] = JSONObject(files.getValue("manifest.json").toString(Charsets.UTF_8))
            .put("revision", "integration-check").toString().toByteArray()
        val archive = ByteArrayOutputStream().also { output -> ZipOutputStream(output).use { zip ->
            files.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        } }.toByteArray()
        var installed: InstalledMap? = null
        try {
            store.select(store.maps().first { it.manifest.id == "c108" })
            compose.activityRule.scenario.recreate(); ready()
            installed = store.install(archive.inputStream())
            assertFalse(installed.bundled)
            assertEquals("c108", store.selected().manifest.id)
            compose.onNodeWithTag("app-settings").performClick()
            compose.onNodeWithTag("settings-maps").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("map-use-c109").fetchSemanticsNodes().isNotEmpty() }
            shot("map-library")
            compose.onNodeWithTag("map-use-c109").performScrollTo().performClick()
            compose.waitUntil(10_000) { store.selected().manifest.id == "c109" }
            pressBack(); pressBack(); ready()
            compose.onNodeWithTag("map-options").assertTextContains("C109", substring = true).performClick()
            compose.onNodeWithTag("map-day-3").performClick()
            compose.activityRule.scenario.recreate(); ready()
            compose.onNodeWithTag("map-options").assertTextContains("3", substring = true)
            shot("c109-third-day")
            compose.onNodeWithTag("map-options").performClick()
            compose.onNodeWithTag("map-focus-east1").performClick()
            compose.mainClock.advanceTimeBy(1500)
            native { map -> assertFalse(map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "table-fill").isEmpty()) }
            shot("c109-east")
            store.remove(installed)
            assertTrue(store.selected().bundled)
            assertEquals("c109", store.selected().manifest.id)
            // Existing entries remain byte-for-byte equal; newly visited editions may add empty defaults.
            val after = context.getSharedPreferences("tour-plans-v1", 0).all
            plans.forEach { (key,value) -> assertEquals(key, value, after[key]) }
        } finally {
            installed?.let { store.remove(it) }
            store.select(store.maps().firstOrNull { it.manifest.id == original.manifest.id } ?: store.maps().last())
        }
    }
}
