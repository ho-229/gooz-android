package app.gooz.android

import android.app.Application
import android.os.Build
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.AccountRepository
import app.gooz.android.transfer.*
import app.gooz.android.ui.FollowingViewModel
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.NetworkInterface
import java.util.UUID

/** Opt-in real Wi-Fi test. No Activity, real account files, real pairing preferences, or USB forwarding. */
@RunWith(AndroidJUnit4::class)
class LanDeviceTest {
    @Test fun browserClientToRealDevice(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("goozLanHarness") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as Application
        if (Build.VERSION.SDK_INT >= 37) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.ACCESS_LOCAL_NETWORK")
        val directory = File(app.cacheDir, "lan-device-test-${System.nanoTime()}").apply { mkdirs() }
        val info = File(app.cacheDir, "lan-test-info.json")
        val phase1 = File(app.cacheDir, "lan-test-phase1")
        val done = File(app.cacheDir, "lan-test-done")
        phase1.delete(); done.delete(); info.delete()
        val repository = AccountRepository(directory)
        val pairs = object : LanPairStore {
            override val deviceId = UUID.randomUUID().toString()
            private var pair: PairedDevice? = null
            override fun read() = pair
            override fun save(pair: PairedDevice) { this.pair = pair }
        }
        val model = withContext(Dispatchers.Main) { FollowingViewModel(app, SavedStateHandle(), repository, pairs) }
        suspend fun waitFor(timeout: Long = 60_000, predicate: () -> Boolean) = withTimeout(timeout) { while (!predicate()) delay(50) }
        suspend fun start(phase: Int) {
            withContext(Dispatchers.Main) { model.startLan() }
            waitFor(10_000) { model.state.value.lan?.address?.isNotEmpty() == true || model.state.value.error != null }
            assertNull(model.state.value.error)
            val lan = model.state.value.lan!!
            val tunnels = NetworkInterface.getNetworkInterfaces().toList().filter { it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.toList() }.map { it.hostAddress }
            assertFalse("Receiver must not advertise a VPN tunnel", lan.address.substringBefore(':') in tunnels)
            info.writeText(JSONObject().put("phase", phase).put("address", lan.address).put("code", lan.code).toString())
        }
        suspend fun confirm() {
            withContext(Dispatchers.Main) { model.confirmImport() }
            waitFor(15_000) { model.state.value.preview == null && model.state.value.busy == null }
        }
        try {
            waitFor(10_000) { model.state.value.ready && model.state.value.busy == null }
            start(1)
            waitFor(120_000) { model.state.value.preview != null }
            assertEquals(3, model.state.value.preview!!.result.added)
            confirm()
            assertEquals(3, repository.load().size)
            waitFor { model.state.value.preview != null }
            assertEquals(0, model.state.value.preview!!.result.added)
            assertEquals(0, model.state.value.preview!!.result.updated)
            confirm()
            waitFor { model.state.value.preview != null }
            assertEquals(1, model.state.value.preview!!.result.updated)
            withContext(Dispatchers.Main) { model.cancelImport() }
            assertTrue(repository.load().none { it.bio == "C106 参加" })
            waitFor(30_000) { phase1.exists() }
            withContext(Dispatchers.Main) { model.stopLan() }
            start(2)
            waitFor { model.state.value.preview != null }
            assertEquals(0, model.state.value.preview!!.result.added)
            confirm()
            waitFor(30_000) { done.exists() }
            withContext(Dispatchers.Main) { model.stopLan() }
            assertNull(model.state.value.lan)
            assertEquals(3, repository.load().size)
        } finally {
            withContext(Dispatchers.Main) { model.stopLan(); model.viewModelScope.cancel() }
            directory.deleteRecursively(); info.delete(); phase1.delete(); done.delete()
        }
    }
}
