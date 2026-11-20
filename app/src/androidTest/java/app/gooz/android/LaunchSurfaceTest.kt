package app.gooz.android

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.ui.LaunchSurface
import app.gooz.android.ui.theme.GoozTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LaunchSurfaceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun loadingDoesNotRepeatBrandingAndErrorsHaveAnExit() {
        var failed by mutableStateOf(false)
        var retries = 0
        var settings = 0
        compose.setContent { GoozTheme { LaunchSurface(failed, { retries++ }, { settings++ }) } }
        compose.onNodeWithTag("app-launch").assertIsDisplayed()
        compose.onNodeWithTag("launch-retry").assertDoesNotExist()
        compose.onNodeWithText("gooz").assertDoesNotExist()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(0)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "launch-surface.png")
        compose.onRoot().captureToImage().asAndroidBitmap().also { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.runOnIdle { failed = true }
        compose.onNodeWithTag("launch-retry").performClick()
        compose.onNodeWithTag("launch-settings").performClick()
        assertEquals(1, retries); assertEquals(1, settings)
    }
}
