package app.gooz.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.*
import app.gooz.android.map.position.PositionMode
import app.gooz.android.map.position.PositionState
import app.gooz.android.map.routing.GuideSession
import app.gooz.android.map.routing.NavigationFix
import app.gooz.android.map.routing.TrackedRoute

/** A deterministic stream of observations, owned entirely by the instrumentation APK. */
internal class TestPositionFeed {
    val venue by lazy { loadVenue(InstrumentationRegistry.getInstrumentation().targetContext, "c108", "zh") }
    private var clock = 0L
    private var reading by mutableStateOf(NavigationFix(PlanPoint(0.0, 0.0), "1F", 0.0, clock))

    @Composable
    fun Connect(state: PositionState, active: Boolean) {
        LaunchedEffect(state, active, reading) {
            if (active) {
                if (state.mode != PositionMode.DEVICE) state.select(PositionMode.DEVICE)
                state.fix = reading
                state.message = null
            }
        }
    }

    fun at(point: PlanPoint, level: String) {
        clock = maxOf(clock + 1000L, android.os.SystemClock.elapsedRealtime())
        reading = NavigationFix(point, level, 0.0, clock)
    }

    fun atNode(id: String) {
        val node = venue.draft!!.node(venue.navigator.byId.getValue(id))
        at(node.point, node.level)
    }

    fun guide(from: String, target: String, node: String): TrackedRoute {
        val session = GuideSession().begin(target, 1, node).chooseOrigin(from)
        return TrackedRoute(venue.draft!!.complete(venue.navigator.plan(venue.map, session).route!!))
    }

    fun walk(path: TrackedRoute, settle: () -> Unit) {
        var distance = 0.0
        while (distance < path.length) {
            val segment = path.segments.first { it.end > distance }
            at(path.pointAt(distance), segment.level)
            settle()
            distance += 8.0
        }
        repeat(3) {
            at(path.route.destination.point, path.route.destination.level)
            settle()
        }
    }
}
