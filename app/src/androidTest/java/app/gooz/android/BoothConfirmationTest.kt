package app.gooz.android

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import app.gooz.android.map.booths.*
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BoothConfirmationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun choose(tag: String, status: EditionStatus) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.onNodeWithTag("$tag-${status.name}").performClick()
    }
    private fun shot(name: String) {
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; image.recycle()
    }

    @Test fun editorKeepsConfirmationVisibleWhenSpaceIsShortAndTheFormScrolls() {
        val venue = fixtureVenue("c109")
        val account = Account(Platform.X, "789", "artist", "Artist", "C109 西あ31a", Instant.EPOCH, Instant.EPOCH, setOf("test"))
        val profile = testProfile(account)
        var height by mutableStateOf(520.dp)
        compose.setContent { GoozTheme {
            BoothLocationEditor(profile, venue, 1, null, {}, {}, Modifier.fillMaxWidth().height(height))
        } }
        compose.onNodeWithTag("booth-edit-save").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("booth-edit-address-3").assertIsDisplayed()
        shot("booth-editor-compact")
        compose.runOnIdle { height = 300.dp }
        compose.onNodeWithTag("booth-edit-save").assertIsDisplayed()
        compose.onNodeWithTag("booth-edit-address-3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("booth-edit-save").assertIsDisplayed()
        shot("booth-editor-short")
    }

    @Test fun unchangedContentsCanBeConfirmedAndBlankDaysStayAbsentAfterReload() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("booth-attendance-test-only", 0)
        prefs.edit().clear().commit()
        val venue = fixtureVenue("c109")
        val account = Account(Platform.X, "456", "artist", "C109 西あ31a", "Illustrator",
            Instant.EPOCH, Instant.EPOCH, setOf("test"))
        val profile = testProfile(account)
        val restore = StateRestorationTester(compose)
        var result = profile
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) { GoozTheme {
            var locations by rememberBoothLocations(venue.event)
            var editing by remember { mutableStateOf(false) }
            val resolved = venueProfiles(listOf(profile), venue, locations).single()
            result = resolved
            if (editing) BoothLocationEditor(resolved, venue, 2, locations[account.key], { editing = false }, { value ->
                locations = if (value == null) locations - account.key else locations + (account.key to value)
                editing = false
            }, Modifier)
            else Column(Modifier.verticalScroll(rememberScrollState())) {
                BoothProfile(venue, resolved, resolved.clues, MapMatching.clues(listOf(resolved), venue),
                    null, {}, {}, {}, showEvidence = true, showPriority = false, onEdit = { editing = true })
            }
        } } }
        fun edit() = compose.onNodeWithTag("booth-edit-${account.key}").performScrollTo().performClick()
        fun save() = compose.onNodeWithTag("booth-edit-save").performClick()
        edit()
        compose.onNodeWithTag("booth-edit-days-all").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-address-2").assertTextContains("西あ-31a")
        compose.onNodeWithTag("booth-edit-address-1").assertTextContains(context.getString(R.string.text_day, 1))
        compose.onNodeWithTag("booth-edit-day-risk").performScrollTo().assertExists()
        compose.onNodeWithTag("booth-edit-confirm-hint").assertExists()
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled().assertTextEquals(context.getString(R.string.booth_save))
        shot("booth-confirm-incomplete")
        save()
        compose.runOnIdle {
            assertEquals(setOf(2), MapMatching.clues(listOf(result), venue).map { it.day }.toSet())
            assertTrue(result.clues.all { it.reviewed })
            assertTrue(cluePeople(listOf(result), venue, 1, "").isEmpty())
        }
        restore.emulateSavedInstanceStateRestore()
        edit()
        compose.onNodeWithTag("booth-edit-address-2").assertTextContains("西あ-31a")
        compose.onNodeWithTag("booth-edit-day-risk").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled()
        save()
        compose.runOnIdle { assertEquals(setOf(2), MapMatching.clues(listOf(result), venue).map { it.day }.toSet()) }
        edit()
        compose.onNodeWithTag("booth-edit-address-2").performScrollTo().performTextClearance()
        save()
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertTrue(MapMatching.clues(listOf(result), venue).isEmpty())
            assertTrue(result.clues.all { it.reviewed && !it.editionExcluded })
            venue.days.forEach { assertEquals(1, cluePeople(listOf(result), venue, it, "").size) }
            assertTrue(org.json.JSONObject(prefs.getString("${venue.event}-booth-locations-by-day", "{}").orEmpty())
                .getJSONObject(account.key).getBoolean("reviewed"))
        }
        edit()
        compose.onNodeWithTag("booth-edit-confirm-hint").assertExists()
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled()
        shot("booth-confirm-empty")
    }

    @Test fun oneEditionChoiceCoversAllDaysAndPersistsAfterRecreation() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("booth-confirmation-test-only", 0)
        prefs.edit().clear().commit()
        val venue = fixtureVenue("c109")
        val account = Account(Platform.X, "123", "artist", "1日目 西あ31a", "Unique biography",
            Instant.EPOCH, Instant.EPOCH, setOf("test"), pinnedPosts = listOf(ProfilePost("123", "3日目 西さ18a")))
        val profile = testProfile(account)
        val restore = StateRestorationTester(compose)
        var actual = emptyList<MapClue>()
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) { GoozTheme {
            var locations by rememberBoothLocations(venue.event)
            var editing by remember { mutableStateOf(false) }
            val resolved = venueProfiles(listOf(profile), venue, locations).single()
            actual = MapMatching.clues(listOf(resolved), venue)
            if (editing) BoothLocationEditor(resolved, venue, 1, locations[account.key], { editing = false }, { value ->
                locations = if (value == null) locations - account.key else locations + (account.key to value)
                editing = false
            }, Modifier)
            else Column(Modifier.verticalScroll(rememberScrollState())) {
                BoothProfile(venue, resolved, resolved.clues, actual, null, {}, {}, {}, showEvidence = true,
                    showPriority = false, onEdit = { editing = true })
            }
        } } }
        compose.onAllNodesWithText("Unique biography").assertCountEquals(1)
        compose.onNodeWithTag("booth-edition-x:id:123-1").assertDoesNotExist()
        compose.onNodeWithText("C109").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-x:id:123").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled()
        choose("booth-edit-status", EditionStatus.CONFIRMED)
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.onNodeWithTag("booth-edit-x:id:123").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled()
        compose.onNodeWithTag("booth-edit-status").assertTextEquals(context.getString(R.string.booth_edition_current))
        compose.onNodeWithTag("booth-edit-status-1").assertDoesNotExist()
        compose.onNodeWithTag("booth-edit-status-3").assertDoesNotExist()
        compose.onNodeWithText("C109").assertDoesNotExist()
        choose("booth-edit-status", EditionStatus.EXCLUDED)
        compose.onNodeWithTag("booth-edit-address-1").assertIsNotEnabled()
        compose.onNodeWithTag("booth-edit-address-3").assertIsNotEnabled()
        shot("edition-editor")
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.runOnIdle { assertTrue(actual.isEmpty()) }
        compose.onAllNodesWithText(context.getString(R.string.booth_edition_excluded), substring = true).assertCountEquals(2)
        compose.onNodeWithText("3日目 西さ18a").assertExists()
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertTrue(actual.isEmpty()) }
        compose.onNodeWithTag("booth-edit-x:id:123").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-status").assertTextEquals(context.getString(R.string.booth_edition_excluded))
        compose.onNodeWithTag("booth-edit-save").assertIsEnabled()
        choose("booth-edit-status", EditionStatus.PENDING)
        compose.onNodeWithTag("booth-edit-save").performClick()
        compose.runOnIdle { assertEquals(setOf(1, 3), actual.map { it.day }.toSet()) }
        compose.onNodeWithTag("booth-edit-x:id:123").performScrollTo().performClick()
        compose.onNodeWithTag("booth-edit-status").assertTextEquals(context.getString(R.string.booth_edition_pending))
        compose.onNodeWithTag("booth-edit-reset").performClick()
        compose.onNodeWithTag("booth-edit-status").assertDoesNotExist()
        compose.onNodeWithTag("booth-edition-x:id:123-1").assertDoesNotExist()
        compose.runOnIdle { assertEquals(setOf(1, 3), actual.map { it.day }.toSet()) }
        compose.onNodeWithText(context.getString(R.string.event_day, 3), substring = true).assertExists()
        shot("edition-restored")
    }
}
