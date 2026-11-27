package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import app.gooz.android.map.*
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MapSearchIntegrationTest {
    @Test fun browseJapaneseBlocksAndSearchWithALatinKeyboard() {
        prefs.edit().clear().commit()
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c109") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("browse-addresses").performClick()
        compose.onNodeWithTag("map-search").assertDoesNotExist()
        compose.onNodeWithTag("booth-search-toggle").assertDoesNotExist()
        compose.onNodeWithTag("address-group-east1").performScrollTo().performClick()
        compose.onNodeWithTag("address-group-east1/シ").performScrollTo().performClick()
        compose.onNodeWithTag("selected-group").assertTextContains("シ · shi", substring = true)
        compose.onNodeWithText("44").performScrollTo().performClick()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東シ-44")
        compose.onNodeWithTag("map-search").assertDoesNotExist()
        compose.onNodeWithTag("address-ancestor-east1/シ").assertHasClickAction()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("selected-group").assertTextContains("シ · shi", substring = true)
        compose.onNodeWithTag("address-ancestor-east1").performClick()
        compose.onNodeWithTag("address-group-east1/シ").assertExists()
        compose.onNodeWithTag("booth-search-toggle").assertDoesNotExist()
        compose.onNodeWithTag("address-close").performClick()
        compose.onNodeWithTag("map-search").performTextReplacement("shi 44")
        compose.waitUntil(8_000) { compose.onAllNodesWithTag("map-result-東シ-44").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("map-result-東シ-44").performClick()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東シ-44")
    }

    @Test fun westHallPathJumpsToAnyAncestorAndReturnsToSearch() {
        prefs.edit().clear().commit()
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c109") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("browse-addresses").performClick()
        compose.onNodeWithTag("address-group-west").performScrollTo().performClick()
        compose.onNodeWithTag("address-group-west2").performScrollTo().performClick()
        compose.onNodeWithTag("booth-search-toggle").assertDoesNotExist()
        compose.onNodeWithTag("address-ancestor-west").assertHasClickAction()
        shot("west2-address-browser")
        compose.onNodeWithTag("address-group-west2/し").performScrollTo().performClick()
        compose.onNodeWithTag("address-ancestor-west").performScrollTo().performClick()
        compose.onNodeWithTag("address-group-west2").assertExists()
        compose.onNodeWithTag("address-root").performClick()
        compose.onNodeWithTag("address-group-west").assertExists()
        compose.onNodeWithTag("address-close").performClick()
        compose.onNodeWithTag("map-search").assertExists()
    }

    @Test fun completePlacementSurvivesConfirmationAndEmptyReviewCanBeResetFromTheList() {
        prefs.edit().clear().commit()
        val artist = profile(1, "#C109 1日目 参加", "C109 1日目 西あ31ab").let {
            testProfile(it.account.copy(pinnedPosts = listOf(ProfilePost("one", "#C109"))))
        }
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(listOf(artist), null, 1, {}, {}, packageKey = "c109") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        val edit = "booth-edit-x:id:1"
        val booth = "search-booth-x:id:1-西あ-31"
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(booth).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(booth).assertIsDisplayed()
        compose.onNodeWithTag(edit).performClick()
        compose.onNodeWithTag("booth-edit-address-1").assertTextContains("西あ-31ab")
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.onNodeWithTag(booth).assertIsDisplayed()
        compose.onNodeWithTag(edit).performClick()
        compose.onNodeWithTag("booth-edit-address-1").performTextClearance()
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.onNodeWithTag(booth).assertDoesNotExist()
        compose.waitUntil(5_000) { compose.onNodeWithText(compose.activity.getString(R.string.booth_not_attending)).isDisplayed() }
        compose.onNodeWithText(compose.activity.getString(R.string.text_day_not_stated), substring = true).assertDoesNotExist()
        compose.onNodeWithTag(edit).performClick()
        compose.onNodeWithTag("booth-edit-reset").performClick()
        compose.onNodeWithTag(booth).assertIsDisplayed()
    }

    @Test fun editingHidesCatalogHeaderAndListDoesNotShowSourceText() {
        prefs.edit().clear().commit()
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val artist = profile(1, "Artist", "Unique source evidence. C109 1日目 西あ31a")
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(listOf(artist), null, 1, {}, {}, packageKey = "c109") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("booth-edit-x:id:1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Unique source evidence", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("booth-search-toggle").assertIsDisplayed()
        compose.onNodeWithTag("booth-edit-x:id:1").performClick()
        compose.onNodeWithTag("booth-search-toggle").assertDoesNotExist()
        compose.onNodeWithTag("map-search").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-save").assertIsDisplayed().assertIsEnabled()
        shot("booth-editor-no-catalog-header")
        compose.onNodeWithTag("booth-edit-close").performScrollTo().performClick()
        compose.onNodeWithTag("booth-search-toggle").assertExists()
    }
    @Test fun excludedBoothReturnsToEditableListAndCanBeRestored() {
        prefs.edit().clear().commit()
        val artist = profile(1, "画师 · (土)東ア32ab", "illustration")
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(listOf(artist), null, 1, {}, {}, packageKey = "c108") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-booth-x:id:1-東ア-32").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("search-booth-x:id:1-東ア-32").performClick()
        compose.onNodeWithTag("booth-edition-x:id:1-1").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-x:id:1").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-status").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-status-EXCLUDED").performClick()
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("selected-table").fetchSemanticsNodes().isEmpty() &&
            compose.onAllNodesWithTag("search-booth-x:id:1-東ア-32").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("booth-edit-x:id:1").performClick()
        compose.onNodeWithTag("booth-edit-status").assertTextEquals(instrumentation.targetContext.getString(R.string.booth_edition_excluded))
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled()
        compose.onNodeWithTag("booth-edit-status").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-status-CONFIRMED").performClick()
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-booth-x:id:1-東ア-32").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("booth-edition-x:id:1-1").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-x:id:1").performClick()
        compose.onNodeWithTag("booth-edit-status").assertTextEquals(instrumentation.targetContext.getString(R.string.booth_edition_current))
    }

    @Test fun browsingPositionSurvivesDetailsCancelAndSave() {
        prefs.edit().clear().commit()
        val artists = (1..120).map { profile(it, "Artist $it", "C108 1日目 東W48a") }
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(artists, null, 1, {}, {}, packageKey = "c108") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextInput("Artist")
        compose.onNodeWithTag("map-search").performImeAction()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-person-x:id:1").fetchSemanticsNodes().isNotEmpty() }
        val edit = "booth-edit-x:id:80"
        scroll(edit)
        compose.onNodeWithTag("search-booth-x:id:80-東W-48").performClick()
        compose.onNodeWithTag("selected-table").assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("selected-table").assertDoesNotExist()
        File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "scroll-return-tree.txt").writeText(compose.onRoot().printToString())
        shot("scroll-return")
        compose.onNodeWithTag(edit).assertIsDisplayed()
        compose.onNodeWithTag(edit).performClick()
        compose.onNodeWithTag("booth-edit-close").performClick()
        compose.onNodeWithTag(edit).assertIsDisplayed()
        compose.onNodeWithTag(edit).performClick()
        compose.onNodeWithTag("booth-edit-address-1").performTextReplacement("東W47a")
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-booth-x:id:80-東W-47").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(edit).assertIsDisplayed()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").assertTextContains("Artist")
    }
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val prefs = instrumentation.targetContext.getSharedPreferences("search-integration-only", 0)
    private fun plan() = TourPlan.decode(prefs.getString("C108-1", "").orEmpty())
    private fun profile(id: Int, name: String, bio: String, platform: Platform = Platform.X) = testProfile(
        Account(platform, "$id", if (platform == Platform.X) "artist$id" else null, name, bio,
            Instant.EPOCH, Instant.EPOCH, setOf("test")))
    private fun scroll(tag: String) { compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag(tag)) }
    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val file = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name-${compose.activity.resources.configuration.orientation}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }

    @Test fun locationEditsValidatePersistAndRestoreOriginalClues() {
        prefs.edit().clear().commit()
        val artist = profile(1, "画师 · C108(土)東ア32ab", "illustration")
        val restore = StateRestorationTester(compose)
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(listOf(artist), null, 1, {}, {}, packageKey = "c108") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("booth-edit-x:id:1").fetchSemanticsNodes().isNotEmpty() }
        shot("booth-location-list")
        compose.onNodeWithTag("booth-edit-x:id:1").performClick()
        compose.onNodeWithTag("booth-edit-address-1").performTextReplacement("東Z99")
        compose.onNodeWithTag("booth-edit-save").assertIsNotEnabled()
        compose.onNodeWithTag("booth-edit-address-1").performTextReplacement("西あ01a")
        compose.onNodeWithTag("booth-edit-address-2").performScrollTo().performTextReplacement("東ア32ab")
        shot("booth-location-editor")
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.waitUntil(10_000) { JSONObject(prefs.getString("C108-booth-locations-by-day", "{}").orEmpty()).has("x:id:1") }
        assertEquals(2, JSONObject(prefs.getString("C108-booth-locations-by-day", "{}").orEmpty()).getJSONObject("x:id:1").getJSONArray("locations").length())
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-booth-x:id:1-西あ-01").fetchSemanticsNodes().isNotEmpty() }
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("search-booth-x:id:1-西あ-01").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("search-booth-x:id:1-西あ-01").performClick()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("西あ-01")
        compose.onNodeWithTag("booth-priority-西あ-01-MUST").performClick().assertIsSelected()
        shot("booth-location-details")
        compose.onNodeWithTag("booth-edit-x:id:1").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-reset").performClick()
        compose.waitUntil(5_000) { !JSONObject(prefs.getString("C108-booth-locations-by-day", "{}").orEmpty()).has("x:id:1") }
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-1").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-booth-x:id:1-東ア-32").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("画师 · C108(土)東ア32ab", artist.account.displayName)
    }

    @Test fun defaultCluesLabelsSocialLinksAndAddingToTheRoute() {
        prefs.edit().clear().putString("C108-1", TourPlan("east7@1F").add("東W-47").encode()).commit()
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val profiles = listOf(
            profile(1, "霧雨 / Watercolor", "水彩と風景を描いています。C108 1日目 東W48a"),
            profile(2, "しろ · 夏の新刊", "イラストと漫画。C108 1日目 東W47a", Platform.PIXIV),
            profile(3, "Mori", "C108 申込 / original illustration"),
            profile(4, "夏海", "C108 1日目 東Z99a"),
            profile(5, "翌日", "C108 2日目 東W48a"),
            profile(6, "旧届", "C107 1日目 東W48a"),
        )
        var opened: String? = null
        val restore = StateRestorationTester(compose)
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(profiles, null, 1, {}, { opened = it.account.profileUrl }, packageKey = "c108") }
        } }
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("drawer-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("4 位画师有线索").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").assertTextContains("摊位")
        compose.onNodeWithTag("map-search").assertDoesNotExist()
        compose.onNodeWithTag("booth-search-toggle").assertIsDisplayed()
        shot("search-default")
        compose.onNodeWithTag("booth-expand-x:id:1").assertDoesNotExist()
        scroll("search-open-x:id:1")
        compose.onNodeWithTag("search-open-x:id:1").performClick()
        assertEquals("https://x.com/artist1", opened)
        compose.onNodeWithText("来自个人简介").assertDoesNotExist()
        compose.onNode(isDialog()).assertDoesNotExist()
        scroll("search-priority-x:id:1-MUST")
        compose.onNodeWithTag("search-priority-x:id:1-MUST").performClick().assertIsSelected()
        compose.waitUntil(5_000) { JSONObject(prefs.getString("C108-1-clue-priorities", "{}").orEmpty()).optString("x:id:1") == "MUST" }
        assertEquals(listOf("東W-47"), plan().stops.map { it.tableId })
        scroll("search-open-x:id:1")
        compose.onNodeWithTag("search-open-x:id:1").performClick()
        assertEquals("https://x.com/artist1", opened)
        scroll("search-open-pixiv:id:2")
        compose.onNodeWithTag("search-open-pixiv:id:2").performClick()
        assertEquals("https://www.pixiv.net/users/2", opened)
        scroll("search-person-x:id:4")
        compose.onNodeWithTag("search-person-x:id:4").assertIsDisplayed()
        compose.onNodeWithTag("search-booth-x:id:4-東Z-99").assertDoesNotExist()
        shot("search-unmapped")
        // Fixed header remains reachable after scrolling through the catalog.
        compose.onNodeWithTag("booth-search-toggle").assertIsDisplayed().performClick()
        compose.onNodeWithTag("map-search").performTextInput("C107")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("没有匹配结果，试试其他关键词。").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("清除搜索").performClick()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").assertDoesNotExist()
        scroll("search-booth-x:id:1-東W-48")
        compose.onNodeWithTag("search-booth-x:id:1-東W-48").performClick()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東W-48")
        compose.onNodeWithText("来自个人简介").assertExists()
        compose.onNode(isDialog()).assertDoesNotExist()
        shot("booth-details")
        compose.onNodeWithTag("tour-add-selected").performScrollTo().performClick()
        compose.waitUntil(5_000) { plan().stops.size == 2 }
        val order = plan().stops.map { it.tableId }
        assertEquals(listOf("東W-47", "東W-48"), order)
        assertEquals(VisitPriority.MUST, plan().stops.last().priority)
        compose.onNodeWithTag("drawer-search").performClick()
        scroll("search-priority-x:id:1-OPTIONAL")
        compose.onNodeWithTag("search-priority-x:id:1-OPTIONAL").performClick().assertIsSelected()
        compose.waitUntil(5_000) { plan().stops.last().priority == VisitPriority.OPTIONAL }
        assertEquals(order, plan().stops.map { it.tableId })
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.onNodeWithTag("tour-undo").performClick()
        compose.waitUntil(5_000) { plan().stops.last().priority == VisitPriority.MUST }
        compose.onNodeWithTag("drawer-search").performClick()
        scroll("search-priority-x:id:1-MUST")
        compose.onNodeWithTag("search-priority-x:id:1-MUST").assertIsSelected()
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("map-search-list").fetchSemanticsNodes().isNotEmpty() }
        scroll("search-priority-x:id:1-MUST")
        compose.onNodeWithTag("search-priority-x:id:1-MUST").assertIsSelected()
        compose.onNodeWithTag("map-search-list").performScrollToIndex(0)
        shot("search-priorities")
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performClick().performTextInput("watercolor")
        compose.onNodeWithTag("map-search").assertIsDisplayed()
        compose.onNodeWithTag("booth-search-toggle").assertIsDisplayed()
        shot("booth-search-keyboard")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("search-person-x:id:1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("search-person-pixiv:id:2").assertDoesNotExist()
        compose.onNodeWithContentDescription("清除搜索").performClick()
        compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-2").performClick()
        compose.waitUntil(5_000) { compose.activity.window.decorView.hasWindowFocus() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("2 位画师有线索").fetchSemanticsNodes().isNotEmpty() }
        scroll("search-priority-x:id:3-MUST")
        compose.onNodeWithTag("search-priority-x:id:3-MUST").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { JSONObject(prefs.getString("C108-2-clue-priorities", "{}").orEmpty()).optString("x:id:3") == "MUST" }
        assertFalse(JSONObject(prefs.getString("C108-1-clue-priorities", "{}").orEmpty()).has("x:id:3"))
    }
}
