package app.gooz.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import app.gooz.android.ui.AccountAvatar
import app.gooz.android.ui.accountAvatarRequest
import app.gooz.android.ui.theme.GoozTheme
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.SuccessResult
import coil3.decode.DataSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Path.Companion.toPath
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

class AvatarIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun avatarLoadsOnceCachesOfflineAndOpensProfile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val requests = AtomicInteger()
        val bytes = ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(210, 76, 58)) }
                .let { bitmap -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); bitmap.recycle() }
        }.toByteArray()
        val directory = File(context.cacheDir, "avatar-test-${System.nanoTime()}")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals("https://www.pixiv.net/", chain.request().header("Referer"))
            check(requests.incrementAndGet() == 1) { "Repeated network request instead of cached avatar" }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody("image/png".toMediaType())).build()
        }.build()
        val loader = ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .diskCache { DiskCache.Builder().directory(directory.absolutePath.toPath()).maxSizeBytes(1024 * 1024).build() }.build()
        try {
            val account = Account(Platform.PIXIV, "123", null, "画师", "illustration", Instant.EPOCH, Instant.EPOCH, setOf("api"),
                "https://i.pximg.net/user-profile/123.jpg")
            val request = accountAvatarRequest(context, account)!!.newBuilder().size(80, 80).build()
            assertEquals(DataSource.NETWORK, (loader.execute(request) as SuccessResult).dataSource)
            loader.memoryCache?.clear()
            assertEquals(DataSource.DISK, (loader.execute(request) as SuccessResult).dataSource)
            var opened = false
            compose.setContent { GoozTheme { AccountAvatar(account, { opened = true }, loader) } }
            compose.onNodeWithTag("account-avatar-pixiv:id:123").assertIsDisplayed().performClick()
            assertTrue(opened)
            compose.waitUntil(5_000) {
                val pixel = compose.onNodeWithTag("account-avatar-pixiv:id:123").captureToImage().toPixelMap()[24, 24]
                pixel.red > .7f && pixel.green < .4f
            }
            assertEquals(1, requests.get())
        } finally {
            loader.shutdown(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll()
            directory.deleteRecursively()
        }
    }
}
