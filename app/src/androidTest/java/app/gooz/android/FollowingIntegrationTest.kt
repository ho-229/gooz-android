package app.gooz.android

import android.app.Application
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import android.net.Uri
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasData
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import app.gooz.android.ui.FollowingViewModel
import app.gooz.android.ui.GoozApp
import app.gooz.android.ui.theme.GoozTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class FollowingIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val application get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private lateinit var directory: File
    private lateinit var repository: AccountRepository
    private lateinit var model: FollowingViewModel

    @Before fun prepare(): Unit = runBlocking {
        directory = File(application.cacheDir, "following-test-${System.nanoTime()}").apply { mkdirs() }
        repository = AccountRepository(directory)
        model = withContext(Dispatchers.Main) { FollowingViewModel(application, SavedStateHandle(), repository) }
        awaitIdle()
    }
    @After fun cleanup() {
        model.viewModelScope.cancel()
        directory.deleteRecursively()
    }
    private suspend fun awaitIdle() = withTimeout(15_000) {
        model.state.first { it.busy == null && !it.filtering && (it.ready || it.error != null) }
    }
    private fun fixture(id: Int, platform: Platform = Platform.X, bio: String? = "Ｃ１０５ ２日目 東Ａ−０１ａ 参加"): Account = Account(
        platform, id.toString(), if (platform == Platform.X) "artist$id" else null,
        "画师$id", bio, Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-11-04T00:00:00Z"), setOf("api"),
    )
    private suspend fun import(accounts: List<Account>, name: String = "input.json") {
        val file = File(directory, name).apply { writeText(AccountJson.encode(accounts)) }
        withContext(Dispatchers.Main) { model.prepareImport(Uri.fromFile(file)) }
        awaitIdle()
    }
    private suspend fun confirm() { withContext(Dispatchers.Main) { model.confirmImport() }; awaitIdle() }
    private fun openFollowing() {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        compose.setContent { GoozTheme { GoozApp(model) } }
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("drawer-following").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-following").performClick()
    }
    private fun openSearch() {
        compose.onNodeWithContentDescription("搜索关注").performClick()
    }
    private fun screenshot(name: String) {
        val outputDir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File)
            ?: application.getExternalFilesDir("test-artifacts")!!
        val target = File(outputDir, name)
        target.parentFile!!.mkdirs()
        compose.waitForIdle()
        // Compose idleness does not include the platform dialog window transition.
        android.os.SystemClock.sleep(750)
        val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        target.outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
    }

    @Test fun previewCancelCommitRestartAndExport() = runBlocking {
        val accounts = listOf(fixture(1), fixture(2, Platform.PIXIV))
        import(accounts)
        assertEquals(2, model.state.value.preview!!.result.added)
        assertTrue(repository.load().isEmpty())
        withContext(Dispatchers.Main) { model.cancelImport() }
        assertTrue(repository.load().isEmpty())
        import(accounts)
        confirm()
        assertEquals(accounts, AccountRepository(directory).load())
        assertEquals(2, model.state.value.total)
        import(accounts)
        assertEquals(0, model.state.value.preview!!.result.added)
        assertEquals(0, model.state.value.preview!!.result.updated)
        confirm()
        val target = File(directory, "export.json")
        withContext(Dispatchers.Main) { model.export(Uri.fromFile(target)) }
        awaitIdle()
        assertEquals(accounts, target.inputStream().use(AccountJson::read))
        model.viewModelScope.cancel()
        model = withContext(Dispatchers.Main) { FollowingViewModel(application, SavedStateHandle(), AccountRepository(directory)) }
        awaitIdle()
        assertEquals(2, model.state.value.total)
        assertEquals("C105", model.state.value.filtered.first().clues.single().event)
    }

    @Test fun invalidImportLeavesSavedDataAndEmptyBioRetractsClues() = runBlocking {
        import(listOf(fixture(1)))
        confirm()
        val invalid = File(directory, "invalid.json").apply { writeText("{\"schemaVersion\":7}") }
        withContext(Dispatchers.Main) { model.prepareImport(Uri.fromFile(invalid)) }
        awaitIdle()
        assertNotNull(model.state.value.error)
        assertNull(model.state.value.preview)
        assertEquals(1, repository.load().size)
        import(listOf(fixture(1, bio = "")))
        confirm()
        assertEquals("", repository.load().single().bio)
        assertTrue(model.state.value.filtered.single().clues.isEmpty())
    }

    @Test fun corruptLocalDataIsRetainedAndImportBlocked() = runBlocking {
        model.viewModelScope.cancel()
        val file = File(directory, "following-v1.json").apply { writeText("broken local file") }
        model = withContext(Dispatchers.Main) { FollowingViewModel(application, SavedStateHandle(), repository) }
        awaitIdle()
        assertFalse(model.state.value.ready)
        assertNotNull(model.state.value.error)
        assertEquals("broken local file", file.readText())
    }

    @Test fun continuousListOpensProfilesRestoresPositionAndHasSettings() = runBlocking {
        openFollowing()
        compose.onNodeWithText("gooz").assertDoesNotExist()
        compose.onNodeWithText("展馆地图", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("following-import").assertIsDisplayed()
        screenshot("following-empty.png")
        import((1..20).map { fixture(it, if (it % 2 == 0) Platform.PIXIV else Platform.X) })
        compose.onNodeWithText("新增 20 个 · 更新 0 个").assertIsDisplayed()
        screenshot("following-import.png")
        compose.onNodeWithText("导入并保存").performClick()
        awaitIdle()
        compose.onNodeWithText("画师1", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("下一页").assertDoesNotExist()
        compose.onNodeWithText("上一页").assertDoesNotExist()
        screenshot("following-list-notice.png")
        compose.onNodeWithText("收起").performClick()
        compose.onNodeWithTag("following-list").performScrollToNode(hasTestTag("following-account-pixiv:id:2"))
        compose.onNodeWithText("画师2", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("following-list").performScrollToIndex(0)
        screenshot("following-list.png")
        Intents.init()
        try {
            Intents.intending(hasAction(Intent.ACTION_VIEW)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
            compose.onNodeWithTag("following-account-x:id:1").performClick()
            Intents.intended(hasData("https://x.com/i/user/1"))
            compose.onNodeWithTag("drawer-following").assertIsSelected()
        } finally { Intents.release() }
        compose.onNodeWithTag("following-bio-x:id:1").assertDoesNotExist()
        compose.onNodeWithTag("following-list").performScrollToNode(hasTestTag("following-account-pixiv:id:20"))
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("drawer-following").performClick()
        compose.onNodeWithTag("following-account-pixiv:id:20").assertIsDisplayed()
        Intents.init()
        try {
            Intents.intending(hasAction(Intent.ACTION_VIEW)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
            compose.onNodeWithTag("following-account-pixiv:id:20").performClick()
            Intents.intended(hasData("https://www.pixiv.net/users/20"))
        } finally { Intents.release() }
        compose.onNodeWithText("导入 JSON").assertDoesNotExist()
        compose.onNodeWithTag("app-settings").performClick()
        compose.onNodeWithTag("settings-data").performClick()
        compose.onNodeWithTag("settings-page").assertIsDisplayed()
        compose.onNodeWithText("导入 JSON").assertIsDisplayed()
        compose.onNodeWithText("导出 JSON").assertIsDisplayed()
        screenshot("following-settings.png")
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithTag("following-account-pixiv:id:20").assertIsDisplayed()
        openSearch()
        compose.onNodeWithText("搜索名字、简介、ID 或展会").performTextInput("artist1")
        compose.waitUntil(10_000) { !model.state.value.filtering && model.state.value.query == "artist1" }
        assertTrue(model.state.value.filtered.all { it.account.platform == Platform.X })
        compose.onNodeWithContentDescription("清除搜索").performClick()
        val pixivFilter = compose.onNode(hasText("Pixiv") and isSelectable())
        screenshot("following-search-keyboard.png")
        compose.onNodeWithContentDescription("收起搜索").assertIsDisplayed()
        compose.onNodeWithText("搜索名字、简介、ID 或展会").performImeAction()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Pixiv") and isSelectable()).fetchSemanticsNodes().isNotEmpty() }
        pixivFilter.assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { !model.state.value.filtering && model.state.value.platform == Platform.PIXIV }
        assertEquals(10, model.state.value.filtered.size)
        assertTrue(model.state.value.filtered.all { it.account.platform == Platform.PIXIV })
    }

    @Test fun documentPickerResultReachesPreviewAndCanBeCancelled(): Unit = runBlocking {
        val input = File(directory, "selected.json").apply { writeText(AccountJson.encode(listOf(fixture(1)))) }
        openFollowing()
        Intents.init()
        try {
            Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWith(
                Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(input))),
            )
        compose.onNodeWithTag("app-settings").performClick()
        compose.onNodeWithTag("settings-data").performClick()
            compose.onNodeWithText(compose.activity.getString(R.string.text_import_json)).performClick()
            withTimeout(10_000) { model.state.first { it.preview != null || it.error != null } }
            compose.onNodeWithText(compose.activity.getString(R.string.text_new_updated, 1, 0)).assertIsDisplayed()
            screenshot("following-import-preview-native.png")
            compose.onNodeWithText(compose.activity.getString(R.string.text_cancel)).performClick()
            assertTrue(repository.load().isEmpty())
            Intents.intended(hasAction(Intent.ACTION_OPEN_DOCUMENT))
        } finally { Intents.release() }
    }
}
