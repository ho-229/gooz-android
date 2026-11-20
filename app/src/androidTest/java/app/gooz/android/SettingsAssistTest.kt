package app.gooz.android

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.analysis.*
import app.gooz.android.ui.*
import app.gooz.android.ui.theme.GoozTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class SettingsAssistTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
    @Test fun aiToolsRequireExplicitRunAndApiConfigurationHasItsOwnPage() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("llm-assist", 0)
        prefs.edit().clear().commit()
        var requests = 0
        var received = false
        fun back() = compose.onNodeWithContentDescription(context.getString(R.string.text_back)).performClick()
        try {
            compose.setContent {
                var send by remember { mutableStateOf(false) }
                var config by remember { mutableStateOf(LlmStore(context).config()) }
                GoozTheme {
                    SettingsPanel(true, 2, {}, {}, {}, { received = true }, {},
                        ai = AiSettings(config, null, { next, done -> LlmStore(context).save(next); config = next; done() }, { _, _ -> requests++ }, {}),
                        onSend = { send = true })
                    if (send) LanSendDialog(emptyList()) { send = false }
                }
            }
            compose.onNodeWithTag("settings-ai").performClick()
            compose.onNodeWithTag("ai-url").assertDoesNotExist()
            compose.onNodeWithTag("ai-api").assertIsDisplayed()
            compose.onNodeWithTag("llm-enabled").assertDoesNotExist()
            shot("ai-tools")
            compose.onNodeWithTag("ai-booth").performClick()
            compose.onNodeWithTag("ai-run").assertIsNotEnabled()
            compose.onNodeWithTag("ai-booth-api").assertDoesNotExist()
            compose.onNodeWithTag("ai-api").assertDoesNotExist()
            back()
            compose.onNodeWithTag("ai-api").performClick()
            compose.onNodeWithTag("ai-provider-deepseek").performScrollTo().performClick()
            compose.onNodeWithTag("ai-url").assertTextContains("https://api.deepseek.com")
            compose.onNodeWithTag("ai-model").assertTextContains("deepseek-flash")
            compose.onNodeWithTag("ai-model-deepseek-v4-pro").performScrollTo().performClick()
            compose.onNodeWithTag("ai-model").assertTextContains("deepseek-v4-pro")
            compose.onNodeWithTag("ai-save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("ai-key").performScrollTo().performTextInput("test-only-key")
            closeSoftKeyboard()
            compose.onNodeWithTag("ai-save").performScrollTo().performClick()
            compose.onNodeWithText("deepseek-v4-pro").assertIsDisplayed()
            compose.onNodeWithText("https://api.deepseek.com").assertIsDisplayed()
            shot("ai-tools-configured")
            compose.onNodeWithTag("ai-booth").performClick()
            compose.onNodeWithTag("ai-run").assertIsEnabled()
            compose.onNodeWithTag("ai-api").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals("test-only-key", LlmStore(context).config().apiKey)
                assertFalse(prefs.getString("key", "")!!.contains("test-only-key"))
                assertEquals(0, requests)
            }
            shot("ai-booth-tool")
            compose.onNodeWithTag("ai-run").performClick()
            compose.runOnIdle { assertEquals(1, requests) }
            back()
            compose.onNodeWithTag("ai-api").performClick()
            compose.onNodeWithTag("ai-provider-qwen").performScrollTo().performClick()
            compose.onNodeWithTag("ai-key").assertTextContains("")
            compose.onNodeWithTag("ai-save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("ai-endpoint-singapore").performScrollTo().performClick()
            compose.onNodeWithTag("ai-url").assertTextContains("https://dashscope-intl.aliyuncs.com/compatible-mode/v1")
            compose.onNodeWithTag("ai-provider-qwen").performScrollTo()
            shot("ai-api-presets")
            back()
            compose.onNodeWithTag("ai-api").assertIsDisplayed()
            back()
            compose.onNodeWithTag("settings-data").performClick()
            compose.onNodeWithText(context.getString(R.string.lan_receive_following)).performClick()
            compose.runOnIdle { assertTrue(received) }
            compose.onNodeWithText(context.getString(R.string.lan_send)).performClick()
            compose.onNodeWithTag("lan-send-address").assertIsDisplayed()
            compose.runOnIdle { assertEquals(1, requests) }
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun outputLimitShowsFailureInsteadOfCompletedAccountsAndSurvivesNavigation() {
        val report = AiRunReport(event = "C109", model = "test-model", total = 250, remaining = 250,
            requests = 1, responses = 1, outputTokens = 16_384, reasoningTokens = 16_384,
            truncatedResponses = 1, status = AiRunStatus.FAILED, problem = LlmProblem.TRUNCATED.name)
        var requests = 0
        compose.setContent { GoozTheme {
            SettingsPanel(true, 250, {}, {}, {}, {}, {}, ai = AiSettings(LlmConfig("https://api.example.test/v1", "test", "test-model"),
                null, { _, _ -> }, { _, _ -> requests++ }, {}, report))
        } }
        compose.onNodeWithTag("settings-ai").performClick()
        compose.onNodeWithTag("ai-booth").performClick()
        compose.onNodeWithTag("ai-report-truncated").performScrollTo().assertTextEquals(compose.activity.getString(R.string.ai_truncated_responses, 1))
        compose.onNodeWithText(compose.activity.getString(R.string.ai_reasoning_usage, 16_384)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_error_truncated)).performScrollTo().assertIsDisplayed()
        shot("ai-output-limit")
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.text_back)).performClick()
        compose.onNodeWithTag("ai-booth").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.ai_report_failed)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ai-report-truncated").assertExists()
        compose.onNodeWithTag("ai-report-details").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, requests) }
    }

    @Test fun resultsRemainVisibleAfterLeavingToolAndRerunIsExplicit() {
        val context = instrumentation.targetContext
        val report = AiRunReport(event = "C109", model = "test-model", total = 3, requests = 2, responses = 2,
            completed = 2, remaining = 1, inputTokens = 12000, outputTokens = 1800, status = AiRunStatus.PARTIAL,
            problem = LlmProblem.RESPONSE.name, durationMs = 18000, rows = listOf(
                AiResultRow("1", "Sample Artist", AiOutcome.ADDED, listOf(AiPlace("西あ-31ab", 1))),
                AiResultRow("2", "No booth artist", AiOutcome.NO_MATCH), AiResultRow("3", "Unverified artist", AiOutcome.REJECTED)))
        var forced: Boolean? = null
        compose.setContent { GoozTheme {
            SettingsPanel(true, 3, {}, {}, {}, {}, {}, ai = AiSettings(LlmConfig("https://api.example.test/v1", "test", "test-model"),
                null, { _, _ -> }, { _, force -> forced = force }, {}, report))
        } }
        compose.onNodeWithTag("settings-ai").performClick()
        compose.onNodeWithTag("ai-booth").performClick()
        compose.onNodeWithTag("ai-report-api").performScrollTo().assertTextEquals(context.getString(R.string.ai_api_responses, 2, 2))
        compose.onNodeWithTag("ai-report-details").performScrollTo()
        shot("ai-run-report")
        compose.onNodeWithTag("ai-report-details").performClick()
        compose.onNodeWithText("Sample Artist").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.text_back)).performClick()
        compose.onNodeWithTag("ai-booth").performClick()
        compose.onNodeWithTag("ai-report-api").performScrollTo().assertExists()
        compose.runOnIdle { assertNull(forced) }
        compose.onNodeWithTag("ai-rerun").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, forced) }
    }
}
