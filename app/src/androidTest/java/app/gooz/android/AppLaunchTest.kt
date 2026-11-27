package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.gooz.android.map.MapPackageStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLaunchTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun mapRouteAndDateSurviveActivityRecreation() {
        compose.waitUntil(15_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-2").performClick()
        val map = requireNotNull(MapPackageStore(compose.activity).selected())
        val expected = compose.activity.getString(R.string.text_day_93, map.manifest.title, 2)
        compose.activityRule.scenario.recreate()
        compose.waitUntil(15_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("map-options").assertTextContains(expected)
        compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        compose.waitUntil(15_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("map-options").assertTextContains(expected)
        compose.onNodeWithTag("drawer-following").performClick()
        compose.onNodeWithText("gooz").assertDoesNotExist()
        compose.onNodeWithTag("following-import").assertIsDisplayed()
    }

    @Test fun launcherActivityCreatesViewModelAndRestoresSearchAfterRecreation() {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("drawer-following").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-following").performClick()
        compose.onNodeWithText("gooz").assertDoesNotExist()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("following-import").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("搜索关注").performClick()
        compose.onNodeWithText("搜索名字、简介、ID 或展会").performTextInput("c105")
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { compose.onNodeWithText("c105").isDisplayed() }
        compose.onNodeWithText("c105").assertIsDisplayed()
        compose.runOnUiThread {
            val window = compose.activity.window
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        }
        val original = compose.activity.requestedOrientation
        try {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("c105").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) { compose.onNodeWithText("c105").isDisplayed() }
            compose.onNodeWithText("c105").assertIsDisplayed()
            compose.onNodeWithText("搜索名字、简介、ID 或展会").performImeAction()
            compose.onNodeWithTag("following-import").assertIsDisplayed()
        } finally {
            compose.runOnUiThread { compose.activity.requestedOrientation = original }
        }
    }
}
