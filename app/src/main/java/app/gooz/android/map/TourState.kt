package app.gooz.android.map

import app.gooz.android.data.TourHistory
import app.gooz.android.data.TourPlan

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.content.SharedPreferences

internal val LocalTourPreferences = staticCompositionLocalOf<SharedPreferences?> { null }

/** One persistent itinerary per event/day; account import never replaces manual route edits. */
@Composable
internal fun rememberTourState(event: String, day: Int): MutableState<TourPlan> {
    val context = LocalContext.current
    val preferences = LocalTourPreferences.current ?: remember(context) { context.getSharedPreferences("tour-plans-v1", 0) }
    val key = "$event-$day"
    val state = remember(key) { mutableStateOf(TourPlan.decode(preferences.getString(key, "").orEmpty())) }
    LaunchedEffect(key, state.value) { preferences.edit().putString(key, state.value.encode()).apply() }
    return state
}

@Composable
internal fun rememberTourHistory(event: String, day: Int): MutableState<TourHistory> {
    val context = LocalContext.current
    val preferences = LocalTourPreferences.current ?: remember(context) { context.getSharedPreferences("tour-plans-v1", 0) }
    val key = "$event-$day-history"
    val state = remember(key) { mutableStateOf(TourHistory.decode(preferences.getString(key, "").orEmpty())) }
    LaunchedEffect(key, state.value) { preferences.edit().putString(key, state.value.encode()).apply() }
    return state
}
