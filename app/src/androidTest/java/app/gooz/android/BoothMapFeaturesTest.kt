package app.gooz.android

import android.graphics.*
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import app.gooz.android.map.*
import app.gooz.android.map.booths.MapMatching
import app.gooz.android.map.booths.venueProfiles
import app.gooz.android.map.render.*
import app.gooz.android.map.render.GuideOverlay
import app.gooz.android.map.routing.*
import app.gooz.android.ui.theme.GoozTheme
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point

class BoothMapFeaturesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun native(block: (MapLibreMap) -> Unit) {
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Inspect rendered map symbols"
            override fun perform(controller: UiController, view: View) {
                controller.loopMainThreadForAtLeast(1000)
                (view as MapView).getMapAsync(block)
            }
        })
    }
    private fun shot(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name.png")
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    @Test fun tappingPrintedLabelHighlightsOnlyItsBlock() {
        val venue = fixtureVenue("c109")
        val block = venue.addressTree.byId.getValue("east1/シ")
        val label = venue.labels.first { it.groupId == block.id }
        var camera by mutableStateOf(listOf(label.point.y, label.point.x, 20.0, 0.0))
        var selection by mutableStateOf<AddressGroup?>(null)
        var ready by mutableStateOf(false)
        compose.setContent { GoozTheme {
            NativeVenueMap(venue, 1, emptySet(), null, selection?.placeId, false, CameraCommand(0, "campus"),
                camera, { camera = it }, {}, {}, { ready = true }, { throw AssertionError(it) },
                Modifier.fillMaxSize().testTag("block-map"), selectedGroup = selection, onGroup = { selection = it })
        } }
        compose.waitUntil(25_000) { ready }
        var point: Offset? = null
        compose.waitUntil(15_000) {
            native { map ->
                val screen = map.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(label.point.y, label.point.x))
                if (map.queryRenderedFeatures(screen, "blocks").any { it.getStringProperty("groupId") == block.id }) {
                    point = Offset(screen.x, screen.y)
                }
            }
            point != null
        }
        compose.onNodeWithTag("block-map").performTouchInput { click(checkNotNull(point)) }
        compose.waitUntil(5_000) { selection == block }
        val members = venue.addressTree.members(block).map { it.id }.toSet()
        var rendered = emptySet<String>()
        compose.waitUntil(10_000) {
            native { map ->
                rendered = map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "selected-area-fill")
                    .map { it.getStringProperty("id") }.toSet()
            }
            rendered.size > 1
        }
        assertTrue(members.containsAll(rendered))
    }

    @Test fun hallLabelSelectsItsFootprintAndClearingRemovesIt() {
        val venue = fixtureVenue("c109")
        val hall = venue.placesById.getValue("east1")
        var selected by mutableStateOf<String?>(null)
        var camera by mutableStateOf(listOf(hall.point.y, hall.point.x, 17.0, 0.0))
        var ready by mutableStateOf(false)
        compose.setContent { GoozTheme {
            NativeVenueMap(venue, 1, emptySet(), null, selected, false, CameraCommand(0, hall.id),
                camera, { camera = it }, {}, { selected = it }, { ready = true }, { throw AssertionError(it) },
                Modifier.fillMaxSize().testTag("hall-map"), selectedGroup = venue.addressTree.byPlace[selected])
        } }
        compose.waitUntil(25_000) { ready }
        var hit: Offset? = null
        compose.waitUntil(10_000) {
            native { map ->
                val screen = map.projection.toScreenLocation(hall.point.latLng())
                if (map.queryRenderedFeatures(screen, "hall-labels").any { it.getStringProperty("id") == hall.id }) {
                    hit = Offset(screen.x, screen.y)
                }
            }
            hit != null
        }
        compose.onNodeWithTag("hall-map").performTouchInput { click(checkNotNull(hit)) }
        compose.waitUntil(5_000) { selected == hall.id }
        fun highlighted(): Boolean {
            var filled = false
            native { map ->
                val center = map.projection.toScreenLocation(hall.point.latLng())
                filled = map.queryRenderedFeatures(center, "selected-area-fill").isNotEmpty()
            }
            return filled
        }
        compose.waitUntil(10_000) { highlighted() }
        var children = emptySet<String>()
        compose.waitUntil(10_000) {
            native { map ->
                children = map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "address-child-labels")
                    .map { it.getStringProperty("groupId") }.toSet()
            }
            children.isNotEmpty()
        }
        assertTrue(children.all { venue.addressTree.byId.getValue(it).parentId == "east1" })
        compose.runOnIdle { selected = null }
        compose.waitUntil(10_000) { !highlighted() }
    }

    @OptIn(DelicateCoilApi::class)
    @Test fun avatarsRenderAtBoothsAndFloorSymbolsScaleAtTheirTrueAnchor() {
        val context = instrumentation.targetContext
        fun asset(name: String) = context.assets.open("maps/packages/c108/$name").bufferedReader().use { it.readText() }
        val venue = fixtureVenue("c108")
        val navigator = VenueNavigator.parse(asset("navigation.json"), venue)
        val indoor = IndoorCatalog.parse(asset("indoor.json"), venue, navigator)
        val table = venue.byId.getValue("西あ-01")
        val artist = testProfile(Account(Platform.PIXIV, "123", null, "Map artist", "1日目 西あ01a",
            Instant.EPOCH, Instant.EPOCH, setOf("api"), "https://i.pximg.net/user-profile/test-map.jpg"))
        var clues by mutableStateOf(MapMatching.clues(venueProfiles(listOf(artist), venue), venue))
        val image = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(55, 120, 180)) }
        val bytes = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals("https://www.pixiv.net/", chain.request().header("Referer"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody("image/png".toMediaType())).build()
        }.build()
        val previous = SingletonImageLoader.get(context)
        val loader = ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }.build()
        SingletonImageLoader.setUnsafe(loader)
        var ready = false
        var camera by mutableStateOf(listOf(table.center.y, table.center.x, 20.5, 0.0))
        var level by mutableStateOf("1F")
        var overlay by mutableStateOf<GuideOverlay?>(null)
        var stops by mutableStateOf(emptyList<TourStop>())
        try {
            compose.setContent { GoozTheme {
                NativeVenueMap(venue, 1, setOf(table.id), null, null, false, CameraCommand(0, table.id), camera,
                    { camera = it }, {}, {}, { ready = true }, { throw AssertionError(it) }, Modifier.fillMaxSize(),
                    navigation = overlay, indoor = indoor, viewedLevel = level, followedClues = clues, tourStops = stops)
            } }
            compose.waitUntil(25_000) { ready }
            var photoLoaded = false
            compose.waitUntil(15_000) {
                native { map ->
                    val key = boothAvatars(clues, venue, table.center).single().imageKey
                    val bitmap = map.style?.getImage(key)
                    photoLoaded = bitmap != null && Color.blue(bitmap.getPixel(40, 40)) > 150
                }; photoLoaded
            }
            var hits = 0
            native { map ->
                hits = map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "followed-avatar-markers").size
                assertTrue(map.style!!.getLayerAs<SymbolLayer>("followed-avatar-markers")!!.iconSize.expression.toString().contains("zoom"))
                assertTrue(map.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "indoor-transfer-icons").isEmpty())
            }
            assertEquals(1, hits); native { }; native { }; shot("booth-map-avatar")
            val pendingKey = boothAvatars(clues, venue, table.center).single().imageKey
            native { map -> assertTrue(Color.red(map.style!!.getImage(pendingKey)!!.getPixel(65, 5)) < 50) }
            compose.runOnIdle {
                clues = MapMatching.clues(venueProfiles(listOf(artist), venue, mapOf(artist.account.key to
                    BoothCorrection(listOf(BoothLocation("西あ01a", 1)), EditionStatus.PENDING, reviewed = true))), venue)
            }
            var badgeCleared = false
            compose.waitUntil(10_000) {
                native { map ->
                    val key = boothAvatars(clues, venue, table.center).single().imageKey
                    badgeCleared = map.style?.getImage(key)?.let { Color.red(it.getPixel(65, 5)) > 200 } == true && map.style?.getImage(pendingKey) == null
                }; badgeCleared
            }
            shot("booth-map-avatar-confirmed")
            val geometry = RouteGeometry.parse(asset("routing-draft.json"), venue)
            val walkingRoute = geometry.between(navigator, "west1@1F", table.id, 1)
            compose.runOnIdle { stops = listOf(TourStop(table.id)); overlay = GuideOverlay(walkingRoute) }
            native { map ->
                val style = map.style!!
                val point = style.getSourceAs<GeoJsonSource>("tour-stops")!!.querySourceFeatures(null).first().geometry() as Point
                val end = walkingRoute.steps.last().geometry.last()
                assertEquals(table.center.x, point.longitude(), .0000001)
                assertEquals(table.center.y, point.latitude(), .0000001)
                assertNotEquals(table.center, end)
                val layers = style.layers.map { it.id }
                assertTrue(layers.indexOf("tour-stop-markers") > layers.indexOf("guide-lines"))
                assertTrue(layers.indexOf("followed-avatar-markers") > layers.indexOf("guide-lines"))
                assertTrue(layers.indexOf("followed-avatar-markers") > layers.indexOf("guide-context"))
                assertFalse(map.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "tour-stop-markers").isEmpty())
            }; shot("booth-route-marker")
            compose.runOnIdle { level = "4F"; overlay = null }
            native { assertTrue(it.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "followed-avatar-markers", "tour-stop-markers").isEmpty()) }
            val original = navigator.plan(venue, GuideSession().begin("west", 1, "west@4F").chooseOrigin("west@1F")).route!!
            // Simulate a corrected landing while the catalog retains the original landmark.
            val point = original.origin.point.let { PlanPoint(it.x + .00004, it.y) }
            val route = original.copy(steps = original.steps.map { step ->
                step.copy(geometry = listOf(point, step.to.point))
            })
            compose.runOnIdle { level = "1F"; stops = emptyList(); overlay = GuideOverlay(route) }
            native { it.moveCamera(CameraUpdateFactory.newLatLngZoom(point.latLng(), 18.0)) }
            native { map ->
                val anchor = map.style!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).first().geometry() as Point
                val facility = indoor.transfers.single { it.id == original.origin.id }.point
                assertEquals(facility.x, anchor.longitude(), .0000001)
                assertEquals(facility.y, anchor.latitude(), .0000001)
                val layer = map.style!!.getLayerAs<SymbolLayer>("indoor-transfer-icons")!!
                assertEquals(listOf(0f, 0f), layer.iconOffset.value!!.toList())
                assertTrue(layer.iconSize.expression.toString().contains("zoom"))
                assertFalse(map.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "indoor-transfer-icons").isEmpty())
                assertFalse(map.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "blocks").isEmpty())
                assertTrue(map.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "guide-origin-label", "guide-destination-label").isEmpty())
            }; shot("booth-floor-18")
            native { it.moveCamera(CameraUpdateFactory.zoomTo(20.0)) }; native { }; shot("booth-floor-20")
            compose.runOnIdle { overlay = null }
            native { assertTrue(it.queryRenderedFeatures(RectF(0f,0f,3000f,3000f), "indoor-transfer-icons").isEmpty()) }
        } finally {
            SingletonImageLoader.setUnsafe(previous); loader.shutdown(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll()
        }
    }
}
