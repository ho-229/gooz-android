package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import app.gooz.android.map.*
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Isolated fixture preferences, using the real Activity/window configuration. */
class BoothEditorWindowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun keyboardKeepsFieldAndConfirmationInsideTheWindow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("booth-window-test-only", 0)
        prefs.edit().clear().commit()
        val artist = testProfile(Account(Platform.X, "918273645", "artist", "Artist",
            "C109 1日目 西あ31a", Instant.EPOCH, Instant.EPOCH, setOf("test")))
        val orientation = if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "portrait")
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        compose.runOnUiThread { compose.activity.requestedOrientation = orientation }
        val expected = if (orientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
        compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == expected }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnUiThread { compose.activity.setContent {
            CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
                GoozTheme { VenueMapScreen(listOf(artist), null, 1, {}, {}, packageKey = "c109") }
            }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("booth-edit-x:id:918273645").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("booth-edit-x:id:918273645").performClick()
        compose.onNodeWithTag("booth-edit-address-3").performScrollTo().performClick()
        compose.waitUntil(5_000) { ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
        android.os.SystemClock.sleep(600)
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(context.getExternalFilesDir("test-artifacts"), "booth-real-keyboard.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        listOf("booth-edit-address-3", "booth-edit-save").forEach { tag ->
            val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
            val editor = compose.onNodeWithTag("booth-editor").fetchSemanticsNode().boundsInWindow
            assertTrue("$tag must stay inside the editor: $bounds / $editor", bounds.top >= editor.top && bounds.bottom <= editor.bottom)
            compose.onNodeWithTag(tag).assertIsDisplayed()
        }
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.waitUntil(5_000) { ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) != true }
        compose.onNodeWithTag("booth-search-toggle").assertExists()
    }
}
