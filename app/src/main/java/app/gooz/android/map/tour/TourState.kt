package app.gooz.android.map.tour

import android.content.SharedPreferences
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.gooz.android.data.TourHistory
import app.gooz.android.data.TourPlan
import app.gooz.android.ui.rememberPlannerPreferences

/** One persistent itinerary per event/day; account import never replaces manual route edits. */
@Composable
internal fun rememberTourState(event: String, day: Int): MutableState<TourPlan> {
    val key = "$event-$day"
    val prefs = rememberPlannerPreferences()
    val initial = remember(prefs, key) { TourPlan.decode(prefs.getString(key, "").orEmpty()) }
    val state = remember(prefs, key) { mutableStateOf(initial) }
    LaunchedEffect(state) {
        var saved = initial
        snapshotFlow { state.value }.collect { plan ->
            if (plan != saved) {
                prefs.edit().putString(key, plan.encode()).apply()
                saved = plan
            }
        }
    }
    return state
}

/** Load the undo stack off the UI thread. An edit made during loading still uses the saved stack. */
internal class TourHistoryState(private val prefs: SharedPreferences, private val key: String) {
    private val initial = lazy { TourHistory.decode(prefs.getString(key, "").orEmpty()) }
    private var current by mutableStateOf<TourHistory?>(null)
    val canUndo get() = current?.canUndo == true
    val canRedo get() = current?.canRedo == true

    suspend fun load() {
        val stored = withContext(Dispatchers.IO) { initial.value }
        if (current == null) current = stored
    }

    var value: TourHistory
        get() = current ?: initial.value
        set(next) {
            if (value == next) return
            current = next
            prefs.edit().putString(key, next.encode()).apply()
        }
}

@Composable
internal fun rememberTourHistory(event: String, day: Int): TourHistoryState {
    val prefs = rememberPlannerPreferences()
    val history = remember(prefs, event, day) { TourHistoryState(prefs, "$event-$day-history") }
    LaunchedEffect(history) { history.load() }
    return history
}
