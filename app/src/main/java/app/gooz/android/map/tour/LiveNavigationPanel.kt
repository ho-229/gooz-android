package app.gooz.android.map.tour

import app.gooz.android.ui.AppButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.routing.Maneuver
import app.gooz.android.map.routing.RouteProgress
import app.gooz.android.map.routing.TrackedRoute
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppTonalButton
import kotlin.math.ceil
import kotlin.math.roundToInt

internal fun navigationDistance(metres: Double): UiText = if (metres >= 1000) UiText(R.string.text_1f_km, metres / 1000)
    else UiText(R.string.text_m, (metres / 5).roundToInt().coerceAtLeast(if (metres > 0) 1 else 0) * 5)

internal val Maneuver.icon: AppIcon get() = when (this) {
    Maneuver.JOIN_WALKWAY -> AppIcon.Route
    Maneuver.ARRIVE -> AppIcon.Check
    Maneuver.OFF_ROUTE -> AppIcon.Triangle
    Maneuver.CHANGE_FLOOR -> AppIcon.ArrowUpDown
    Maneuver.RIGHT -> AppIcon.CornerUpRight
    Maneuver.LEFT -> AppIcon.CornerUpLeft
    Maneuver.DESTINATION -> AppIcon.Flag
}

@Composable
internal fun NavigationManeuver(path: TrackedRoute, progress: RouteProgress, modifier: Modifier = Modifier, compact: Boolean = false,
    positionHint: String?) {
    val strings = rememberStrings()
    val cue = path.cue(progress)
    val transfer = path.segments.firstOrNull { it.end > progress.metres }?.takeIf { it.floorChange }
    Surface(modifier, shape = MaterialTheme.shapes.large, tonalElevation = 2.dp) {
        Row(Modifier.padding(if (compact) 10.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(cue.maneuver.icon, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                if (!compact && cue.distance > 3) Text(if (cue.maneuver == Maneuver.JOIN_WALKWAY) strings.resolve(navigationDistance(cue.distance)) else strings[R.string.text_in, navigationDistance(cue.distance)],
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("navigation-turn-distance"))
                Text(if (cue.maneuver == Maneuver.JOIN_WALKWAY) strings.resolve(cue.instruction) else if (transfer != null) "${transfer.level} → ${transfer.endLevel}" else if (compact && cue.distance > 3) strings[R.string.text_in_69, navigationDistance(cue.distance), cue.instruction] else strings.resolve(cue.instruction),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("navigation-maneuver").semantics { liveRegion = LiveRegionMode.Polite })
                positionHint?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable
internal fun LiveNavigationPanel(path: TrackedRoute, state: NavigationState, arrived: Boolean,
    onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val strings = rememberStrings()
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (arrived) strings[R.string.text_arrived_at, path.route.destination.name] else strings[R.string.text_to, path.route.destination.name],
                Modifier.weight(1f).testTag("navigation-destination"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            AppTonalButton(onEnd, Modifier.testTag("navigation-end")) { Text(if (arrived) strings[R.string.text_done] else strings[R.string.text_end]) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (arrived) strings[R.string.text_near_your_destination] else strings[R.string.text_remaining, navigationDistance(path.remaining(state.progress))],
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("navigation-remaining"))
                Text(if (arrived) strings[R.string.text_navigation_ended_automatically] else strings[R.string.text_about_min_route_estimate, ceil(path.remaining(state.progress) / 1.35 / 60).toInt().coerceAtLeast(1)],
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun EndNavigationDialog(onEnd: () -> Unit, onDismiss: () -> Unit) {
    val strings = rememberStrings()
    AlertDialog(onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large, containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        title = { Text(strings[R.string.text_end_navigation], style = MaterialTheme.typography.titleLarge) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(onEnd, Modifier.fillMaxWidth().testTag("guide-confirm-end")) { Text(strings[R.string.text_end_navigation_215]) }
                AppTonalButton(onDismiss, Modifier.fillMaxWidth()) { Text(strings[R.string.text_continue_navigation]) }
            }
        })
}
