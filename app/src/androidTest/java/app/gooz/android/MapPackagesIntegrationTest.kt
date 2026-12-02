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
    private fun assertBoothsVisible() {
        // Fitting an entire hall can leave the camera below the booth layer's minimum zoom.
        native { it.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.zoomTo(18.5)) }
        compose.waitUntil(12_000) {
            var visible = false
            native { visible = it.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "table-fill").isNotEmpty() }
            visible
        }
    }

    private fun shot(name: String) {
        val directory = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "").apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    @Test fun importedIndependentVenueRendersAndSwitchesDays() {
        val store = MapPackageStore(instrumentation.targetContext)
        val original = store.selected() ?: store.maps().first { it.manifest.id == "c109" }
        instrumentation.targetContext.getSharedPreferences("map-packages-v1", 0).edit().remove("selected").commit()
        val imported = instrumentation.context.assets.open("ink-fair.zip").use(store::install)
        try {
            assertEquals(imported.key, store.selected()?.key)
            ready()
            compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("map-options") and
                hasText(imported.manifest.title, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            native { map -> assertNotNull(map.style?.getLayer("table-fill")) }
            compose.onNodeWithTag("map-options").performClick()
            compose.onNodeWithTag("map-day-2").performClick()
            compose.onNodeWithTag("map-options").assertTextContains("2", substring = true)
        } finally {
            store.select(original)
            store.remove(imported)
        }
    }
    @Test fun unselectedMapsOpenOnboardingAndFastRoundTripsKeepNativeMapVisible() {
        val context = instrumentation.targetContext
        val store = MapPackageStore(context)
        val prefs = context.getSharedPreferences("map-packages-v1", 0)
        val previous = prefs.getString("selected", null)
        try {
            prefs.edit().remove("selected").commit()
            assertNull(store.selected())
            compose.activityRule.scenario.recreate()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("map-use-c108").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("map-onboarding").assertExists()
            compose.onNodeWithTag("map-use-c108").performScrollTo().performClick()
            compose.waitUntil(10_000) { MapPackageStore(context).selected()?.manifest?.id == "c108" }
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
                assertBoothsVisible()
            }
            shot("map-fast-switch")
        } finally {
            prefs.edit().apply { if (previous == null) remove("selected") else putString("selected", previous) }.commit()
        }
    }
    @Test fun importedRevisionSwitchesDaysPersistsAndFallsBackWithoutDeletingPlans() {
        val context = instrumentation.targetContext
        val store = MapPackageStore(context)
        val original = store.selected() ?: store.maps().first { it.manifest.id == "c109" }
        val plans = context.getSharedPreferences("tour-plans-v1", 0).all.toMap()
        val manifest = context.assets.open("maps/packages/c109/manifest.json").bufferedReader().use { MapPackageManifest.parse(it.readText()) }
        val files = (manifest.files.keys + "manifest.json").associateWith { name ->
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
            assertEquals("c108", store.selected()?.manifest?.id)
            compose.onNodeWithTag("app-settings").performClick()
            compose.onNodeWithTag("settings-maps").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("map-use-c109").fetchSemanticsNodes().isNotEmpty() }
            shot("map-library")
            val revision = compose.onNodeWithText("integration-check", substring = true)
            revision.assertDoesNotExist()
            val selectedRow = compose.onNodeWithTag("map-selected-c108")
            val originalBounds = selectedRow.fetchSemanticsNode().boundsInRoot
            compose.onNodeWithTag("map-notes-c108").performClick()
            compose.onNode(isDialog()).assertExists()
            revision.assertDoesNotExist()
            pressBack()
            compose.onNodeWithTag("map-notes-c109").performTouchInput { click() }
            revision.assertExists()
            assertEquals(originalBounds, selectedRow.fetchSemanticsNode().boundsInRoot)
            shot("map-library-package-notes")
            compose.onNodeWithText(context.getString(R.string.text_got_it)).performClick()
            assertEquals(originalBounds, selectedRow.fetchSemanticsNode().boundsInRoot)
            revision.assertDoesNotExist()
            compose.onNodeWithTag("map-selected-c108").assertExists()
            compose.onNodeWithTag("map-source-c108").assertHasClickAction()
            compose.onNodeWithTag("map-remove-c108").assertDoesNotExist()
            compose.onNodeWithTag("map-source-c109").assertHasClickAction()
            compose.onNodeWithTag("map-remove-c109").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText(context.getString(R.string.booth_cancel)).performClick()
            assertEquals("c108", store.selected()?.manifest?.id)
            // The strip below the trailing icon buttons also selects the map.
            compose.onNodeWithTag("map-use-c109").performScrollTo().performTouchInput {
                click(androidx.compose.ui.geometry.Offset(width * .90f, height - 2f))
            }
            compose.waitUntil(10_000) { store.selected()?.manifest?.id == "c109" }
            pressBack(); pressBack(); ready()
            compose.onNodeWithTag("map-options").assertTextContains("C109", substring = true).performClick()
            compose.onNodeWithTag("map-day-3").performClick()
            compose.activityRule.scenario.recreate(); ready()
            compose.onNodeWithTag("map-options").assertTextContains("3", substring = true)
            shot("c109-third-day")
            compose.onNodeWithTag("map-options").performClick()
            compose.onNodeWithTag("map-focus-east1").performClick()
            compose.mainClock.advanceTimeBy(1500)
            assertBoothsVisible()
            shot("c109-east")
            store.remove(installed)
            assertTrue(store.selected()?.bundled == true)
            assertEquals("c109", store.selected()?.manifest?.id)
            // Existing entries remain byte-for-byte equal; newly visited editions may add empty defaults.
            val after = context.getSharedPreferences("tour-plans-v1", 0).all
            plans.forEach { (key,value) -> assertEquals(key, value, after[key]) }
        } finally {
            installed?.let { store.remove(it) }
            store.select(store.maps().firstOrNull { it.manifest.id == original.manifest.id } ?: store.maps().last())
        }
    }
}
