package app.gooz.android.map.tour

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import app.gooz.android.data.dataJson
import app.gooz.android.map.routing.RouteProgress
import app.gooz.android.map.routing.RouteStroke
import app.gooz.android.map.routing.TourLocation
import kotlinx.serialization.Serializable

@Serializable
data class NavigationState(val progress: RouteProgress = RouteProgress(),
    val follow: Boolean = true, val legOrigins: Map<String, TourLocation> = emptyMap(),
    val previousTrail: List<RouteStroke> = emptyList()) {
    fun encode() = dataJson.encodeToString(this)

    companion object {
        fun decode(value: String) = runCatching {
            dataJson.decodeFromString<NavigationState>(value)
        }.getOrDefault(NavigationState())
    }
}

@Composable
internal fun rememberNavigationState() = rememberSaveable(stateSaver = Saver<NavigationState, String>(
    save = { it.encode() }, restore = { NavigationState.decode(it) })) { mutableStateOf(NavigationState()) }
