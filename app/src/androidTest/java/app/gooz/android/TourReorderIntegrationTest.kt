package app.gooz.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.TourHistory
import app.gooz.android.data.TourPlan
import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.VisitStatus
import app.gooz.android.map.tour.TourPanel
import app.gooz.android.ui.theme.GoozTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TourReorderIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun dragAcrossOffscreenRowsBothWaysKeepsLabelsAndVisitedState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val venue = fixtureVenue("c108")
        val ids = (1..12).map { "東W-%02d".format(it) }
        var plan by mutableStateOf(ids.fold(TourPlan()) { plan, id -> plan.add(id) }
            .priority(ids.first(), VisitPriority.MUST).status(ids.first(), VisitStatus.VISITED))
        val original = plan
        var history by mutableStateOf(TourHistory())
        var dragStart: List<TourStop>? = null
        compose.setContent { GoozTheme { Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            // This is also the narrow width of the landscape drawer.
            Box(Modifier.fillMaxSize()) { TourPanel(plan, 1, venue, emptyList(), emptyList(), false, null, 100.0,
                { if (dragStart == null) history = history.record(plan.stops, it.stops); plan = it }, {}, {}, {}, {}, Modifier.width(344.dp).fillMaxHeight(),
                onDragStart = { dragStart = plan.stops }, onDragEnd = { dragStart?.let { history = history.record(it, plan.stops) }; dragStart = null }) }
        } } }
        val panel = compose.onNodeWithTag("tour-panel")
        panel.performScrollToNode(hasTestTag("tour-stop-${ids.first()}"))
        val bounds = panel.fetchSemanticsNode().boundsInWindow
        val start = compose.onNodeWithTag("tour-drag-${ids.first()}").fetchSemanticsNode().boundsInWindow.center
        dragOnScreen(start, start.copy(y = bounds.bottom - 12), 4_000) { compose.mainClock.advanceTimeBy(it) }
        compose.waitForIdle()
        assertTrue("Dragging at the bottom must scroll and cross offscreen rows: ${plan.stops.map { it.tableId }}",
            plan.stops.indexOfFirst { it.tableId == ids.first() } >= 8)
        assertEquals("One full drag must be one undo step", 1, history.past.size)
        assertEquals(original.stops, history.undo(plan).first.stops)
        panel.performScrollToNode(hasTestTag("tour-drag-${ids.first()}"))
        val back = compose.onNodeWithTag("tour-drag-${ids.first()}").fetchSemanticsNode().boundsInWindow.center
        dragOnScreen(back, back.copy(y = bounds.top + 12), 6_000) { compose.mainClock.advanceTimeBy(it) }
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().let { bitmap ->
            java.io.File(context.getExternalFilesDir("test-artifacts"), "long-drag-return.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }; bitmap.recycle()
        }
        assertEquals(ids, plan.stops.map { it.tableId })
        assertEquals(VisitPriority.MUST, plan.stops.first().priority)
        assertEquals(VisitStatus.VISITED, plan.stops.first().status)
        panel.performScrollToNode(hasTestTag("tour-visited-${ids.first()}"))
        compose.onNodeWithTag("tour-visited-${ids.first()}").assertIsOn().performClick()
        compose.onNodeWithTag("tour-visited-${ids.first()}").assertIsOff()
        compose.onNodeWithTag("tour-priority-${ids.first()}-OPTIONAL").assertDoesNotExist()
        assertEquals(ids, plan.stops.map { it.tableId })
        assertEquals(plan, TourPlan.decode(plan.encode()))
    }
}
