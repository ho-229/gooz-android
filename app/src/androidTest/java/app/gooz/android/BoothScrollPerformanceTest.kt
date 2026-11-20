package app.gooz.android

import app.gooz.android.data.TourPlan

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.AccountJson
import app.gooz.android.map.*
import app.gooz.android.ui.theme.GoozTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/** Opt-in repeatable scroll trace, separate from Compose's virtual test clock and user data. */
class BoothScrollPerformanceTest {
    @Test fun fastScrollFrameTimings() {
        val records = JSONArray((1..4000).map { id -> JSONObject().put("key", "x:id:$id").put("platform", "x")
            .put("platformUserId", "$id").put("handle", "artist$id").put("displayName", "画师 $id / Illustration")
            .put("bio", "水彩と漫画を描きます。C108 1日目 東W48a").put("profileUrl", "https://x.com/artist$id")
            .put("firstSeenAt", "2026-01-01T00:00:00Z").put("lastSeenAt", "2026-01-01T00:00:00Z").put("sources", JSONArray(listOf("api"))) })
        val profiles = AccountJson.decode(JSONObject().put("schemaVersion", 1).put("coverage", "partial").put("accounts", records).toString()).map(::testProfile)
        val people = cluePeople(profiles, testVenue, 1, "")
        val clues = profiles.map { MapClue(it, "東W-48", 1, "東W48a", "C108 1日目 東W48a") }
        val frames = ConcurrentLinkedQueue<Double>()
        val recording = AtomicBoolean(false)
        val thread = HandlerThread("scroll-frame-metrics").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (recording.get()) frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0)
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var x = 0; var start = 0; var end = 0
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { activity ->
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
                val display = activity.resources.displayMetrics
                x = display.widthPixels / 2; start = (display.heightPixels * .8).toInt(); end = (display.heightPixels * .2).toInt()
                activity.setContent { GoozTheme { MapSearchPanel(testVenue, "", people, emptyList(), emptyList(), clues,
                    TourPlan().add("東W-48"), emptyMap(), { _, _ -> }, {}, {}, {}, Modifier.fillMaxSize()) } }
            }
            SystemClock.sleep(2000)
            fun fling() {
                instrumentation.uiAutomation.executeShellCommand("input swipe $x $start $x $end 180").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                }
                SystemClock.sleep(400)
            }
            repeat(2) { fling() }
            recording.set(true)
            repeat(12) { fling() }
            SystemClock.sleep(500)
            recording.set(false)
            val sorted = frames.sorted()
            check(sorted.size > 60) { "Too few frames: ${sorted.size}" }
            fun percentile(p: Double) = sorted[((sorted.size - 1) * p).toInt()]
            val label = InstrumentationRegistry.getArguments().getString("scrollLabel") ?: "scroll"
            val report = "frames=${sorted.size}, p50=${percentile(.5)}, p90=${percentile(.9)}, p95=${percentile(.95)}, over16ms=${sorted.count { it > 16.67 }}, over32ms=${sorted.count { it > 32 }}, max=${sorted.last()}"
            File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$label.txt").writeText(report)
            android.util.Log.i("BoothScroll", report)
        } finally {
            scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            scenario.close()
            thread.quitSafely()
        }
    }
}
