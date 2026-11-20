package app.gooz.android

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.AccountRepository
import app.gooz.android.transfer.*
import app.gooz.android.ui.*
import app.gooz.android.ui.theme.GoozTheme
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.Socket
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LanLifecycleTest {
    @get:Rule val compose = createComposeRule()
    @Test fun receiverLocalizesProtocolErrorsForEachSupportedLanguage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val messages = listOf("en", "zh", "ja").map { language ->
            val config = android.content.res.Configuration(context.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(language))
            val localized = context.createConfigurationContext(config)
            val strings = app.gooz.android.i18n.Strings(localized)
            LanHttpServer(java.net.InetAddress.getLoopbackAddress(), 0, strings::resolve) {
                throw LanHttpError(404, R.string.lan_error_unknown_route)
            }.use { server ->
                Socket(java.net.InetAddress.getLoopbackAddress(), server.port).use { socket ->
                    socket.soTimeout = 3000
                    socket.getOutputStream().write("GET /missing HTTP/1.1\r\nHost: ${server.address}\r\n\r\n".toByteArray())
                    val response = socket.getInputStream().bufferedReader().readText()
                    assertTrue(response.startsWith("HTTP/1.1 404"))
                    val message = org.json.JSONObject(response.substringAfter("\r\n\r\n")).getString("error")
                    assertEquals(localized.getString(R.string.lan_error_unknown_route), message)
                    message
                }
            }
        }
        assertEquals(3, messages.distinct().size)
    }

    @Test fun receiverOpensWithPermissionAndClosesWithoutChangingAccounts(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as Application
        if (Build.VERSION.SDK_INT >= 37) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.ACCESS_LOCAL_NETWORK")
        val directory = File(app.cacheDir, "lan-lifecycle-${System.nanoTime()}").apply { mkdirs() }
        val pairs = object : LanPairStore {
            override val deviceId = UUID.randomUUID().toString()
            override fun read(): PairedDevice? = null
            override fun save(pair: PairedDevice) = Unit
        }
        val repository = AccountRepository(directory)
        val model = withContext(Dispatchers.Main) { FollowingViewModel(app, SavedStateHandle(), repository, pairs) }
        try {
            compose.setContent { GoozTheme { GoozApp(model) } }
            compose.waitUntil(10_000) { model.state.value.ready && model.state.value.busy == null }
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("drawer-following").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("drawer-following").performClick()
            compose.onNodeWithTag("following-import").performClick()
            compose.waitUntil(10_000) { model.state.value.lan?.address?.isNotEmpty() == true || model.state.value.error != null }
            assertNull(model.state.value.error)
            val address = model.state.value.lan!!.address
            assertEquals(8, model.state.value.lan!!.code.length)
            compose.onNodeWithText(app.getString(R.string.text_stop_receiving)).assertIsDisplayed()
            compose.waitForIdle()
            android.os.SystemClock.sleep(750)
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            File(app.getExternalFilesDir("test-artifacts"), "lan-receive.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            withContext(Dispatchers.IO) {
                Socket(address.substringBefore(':'), address.substringAfter(':').toInt()).use {
                    it.soTimeout = 3000
                    it.getOutputStream().write("GET /v1/hello HTTP/1.1\r\nHost: $address\r\n\r\n".toByteArray())
                    assertTrue(it.getInputStream().bufferedReader().readText().contains("\"protocol\":1"))
                }
            }
            compose.onNodeWithText(app.getString(R.string.text_stop_receiving)).performClick()
            assertNull(model.state.value.lan)
            withContext(Dispatchers.IO) {
                assertThrows(Exception::class.java) { Socket(address.substringBefore(':'), address.substringAfter(':').toInt()).close() }
            }
            assertTrue(repository.load().isEmpty())
        } finally {
            withContext(Dispatchers.Main) { model.stopLan(); model.viewModelScope.cancel() }
            directory.deleteRecursively()
        }
    }
}
