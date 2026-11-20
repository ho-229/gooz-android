package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.ViewAction
import androidx.test.espresso.UiController
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import org.hamcrest.Matcher
import org.maplibre.android.maps.MapView
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import app.gooz.android.i18n.Strings
import app.gooz.android.i18n.UiText
import java.util.Locale
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SettingsLocalizationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun ready() = compose.waitUntil(25_000) {
        compose.onAllNodes(hasTestTag("venue-map") and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            compose.activity.getString(R.string.text_map_ready))).fetchSemanticsNodes().isNotEmpty()
    }
    private fun back() = compose.onNodeWithContentDescription(compose.activity.getString(R.string.text_back)).performClick()
    private fun zoomToWestFloors() {
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Zoom into the West hall floor selector"
            override fun perform(controller: UiController, view: View) {
                (view as MapView).getMapAsync { it.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(35.628797274, 139.794989742), 18.0)) }
                controller.loopMainThreadForAtLeast(700)
            }
        })
        compose.waitUntil(10_000) { compose.onNodeWithTag("indoor-floor-picker").isDisplayed() }
    }
    private fun settings() {
        compose.onNodeWithTag("app-settings").performClick()
        compose.waitUntil(5_000) { compose.onNodeWithTag("settings-page").isDisplayed() }
    }
    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
    @Test fun settingsSwitchThreeLanguagesPreservingMapDayAndSupportLandscape() {
        ready()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-2").performClick()
        settings()
        shot("settings-opening")
        listOf("maps", "data", "language", "about").forEach { compose.onNodeWithTag("settings-$it").assertIsDisplayed() }
        shot("settings-home")
        compose.onNodeWithTag("settings-data").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.lan_receive_following)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.lan_send)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.text_import_json)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.text_export_json)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.user_backup_heading)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.backup_restore)).performScrollTo().assertIsDisplayed()
        back()
        compose.onNodeWithTag("settings-language").performClick()
        listOf("en", "ja", "zh").forEach { tag ->
            val before = compose.activity
            val languageBefore = before.resources.configuration.locales[0].language
            compose.onNodeWithTag("language-$tag").performClick()
            compose.waitForIdle()
            assertSame("Selecting must not recreate the Activity", before, compose.activity)
            assertEquals(languageBefore, compose.activity.resources.configuration.locales[0].language)
            if (app.gooz.android.i18n.AppLanguage.pending(compose.activity) != null) {
                // The choice survives leaving this screen without immediately applying it.
                back(); compose.onNodeWithTag("settings-language").performClick()
                compose.onNodeWithTag("language-$tag").assertIsSelected()
                if (tag == "en") {
                    compose.activityRule.scenario.recreate()
                    compose.onNodeWithTag("language-$tag").assertIsSelected()
                    assertEquals("A configuration recreation must not apply the pending choice", languageBefore, compose.activity.resources.configuration.locales[0].language)
                }
                compose.onNodeWithTag("language-restart").performClick()
            }
            compose.waitUntil(20_000) { compose.activity.resources.configuration.locales[0].language == tag }
            compose.onNodeWithTag("language-$tag").assertIsSelected()
            shot("language-$tag")
            back(); back(); ready()
            compose.onNodeWithTag("map-options")
                .assertTextContains("C108", substring = true)
                .assertTextContains(compose.activity.getString(R.string.text_day, 2), substring = true)
            settings(); compose.onNodeWithTag("settings-language").performClick()
        }
        back(); back(); ready()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-focus-west").performClick()
        zoomToWestFloors()
        val picker = compose.onNodeWithTag("indoor-floor-picker").fetchSemanticsNode().boundsInRoot
        val mapBounds = compose.onNodeWithTag("venue-map").fetchSemanticsNode().boundsInRoot
        val drawer = compose.onNodeWithTag("map-drawer").fetchSemanticsNode().boundsInRoot
        assertTrue(picker.right < mapBounds.center.x && picker.bottom <= drawer.top)
        assertTrue(drawer.top - picker.bottom < picker.width)
        compose.onNodeWithTag("indoor-floor-4F").performClick().assertIsSelected()
        shot("floor-picker-portrait")
        compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(15_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        ready()
        zoomToWestFloors()
        val widePicker = compose.onNodeWithTag("indoor-floor-picker").fetchSemanticsNode().boundsInRoot
        val sideDrawer = compose.onNodeWithTag("map-side-drawer").fetchSemanticsNode().boundsInRoot
        val wideMap = compose.onNodeWithTag("venue-map").fetchSemanticsNode().boundsInRoot
        assertTrue(widePicker.left >= sideDrawer.right && widePicker.left - sideDrawer.right < widePicker.width)
        assertTrue(wideMap.bottom - widePicker.bottom < widePicker.height)
        shot("map-landscape")
        settings()
        compose.onNodeWithTag("settings-language").performClick()
        compose.onNodeWithTag("language-en").performClick()
        compose.onNodeWithTag("language-restart").performScrollTo().performClick()
        compose.waitUntil(20_000) { compose.activity.resources.configuration.locales[0].language == "en" }
        shot("language-en-landscape")
    }
    @Test fun everyLanguageFormatsResourcesAndNestedMessages() {
        listOf("en", "zh", "ja").forEach { tag ->
            val config = Configuration(instrumentation.targetContext.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
            val context = instrumentation.targetContext.createConfigurationContext(config)
            val strings = Strings(context)
            R.string::class.java.fields.forEach { field ->
                val id = field.getInt(null)
                val raw = context.getString(id)
                if ('%' in raw) {
                    val args: Array<Any> = Array(12) { "test" }
                    Regex("%(?:(\\d+)\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?([sdf])").findAll(raw).forEachIndexed { index, match ->
                        val position = match.groupValues[1].toIntOrNull()?.minus(1) ?: index
                        args[position] = when (match.groupValues[2]) { "d" -> 2; "f" -> 1.25; else -> "test" }
                    }
                    assertFalse("$tag ${field.name}", strings.get(id, *args).contains("UiText("))
                }
            }
            val message = strings.resolve(UiText(R.string.text_account_is_invalid, 2, UiText(R.string.text_invalid_list_format)))
            assertFalse(message.contains("UiText("))
            assertTrue(message.contains("2"))
        }
    }

    @Test fun stageLanguageForColdStart() {
        // Explicitly invoked by the host, then force-stop / launch verifies Application startup.
        val tag = InstrumentationRegistry.getArguments().getString("stageLanguage")
        org.junit.Assume.assumeNotNull(tag)
        ready(); settings()
        compose.onNodeWithTag("settings-language").performClick()
        val before = compose.activity
        compose.onNodeWithTag("language-$tag").performClick()
        compose.waitForIdle()
        assertSame(before, compose.activity)
        assertEquals(tag, app.gooz.android.i18n.AppLanguage.pending(compose.activity))
    }

}
