package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.ui.AppFilterChip
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.AppButton
import app.gooz.android.ui.AppTonalButton
import androidx.compose.foundation.horizontalScroll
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
import kotlin.math.ceil
import kotlin.math.roundToInt
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.IconLabel

internal fun navigationDistance(metres: Double): UiText = if (metres >= 1000) UiText(R.string.text_1f_km, metres / 1000)
    else UiText(R.string.text_m, (metres / 5).roundToInt().coerceAtLeast(if (metres > 0) 1 else 0) * 5)

@Composable
internal fun NavigationManeuver(path: TrackedRoute, progress: RouteProgress, modifier: Modifier = Modifier, compact: Boolean = false,
    heading: DeviceHeading = DeviceHeading()) {
    val strings = rememberStrings()
    val cue = path.cue(progress)
    val transfer = path.segments.firstOrNull { it.end > progress.metres }?.takeIf { it.floorChange }
    Surface(modifier, shape = MaterialTheme.shapes.large, tonalElevation = 2.dp) {
        Row(Modifier.padding(if (compact) 10.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(when (cue.maneuver) {
                Maneuver.ARRIVE -> AppIcon.Check; Maneuver.OFF_ROUTE -> AppIcon.Triangle; Maneuver.CHANGE_FLOOR -> AppIcon.ArrowUpDown
                Maneuver.RIGHT -> AppIcon.CornerUpRight; Maneuver.LEFT -> AppIcon.CornerUpLeft; Maneuver.DESTINATION -> AppIcon.Flag
            }, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                if (!compact) Text(if (cue.distance > 3) strings[R.string.text_in, navigationDistance(cue.distance)] else if (progress.arrived) strings[R.string.text_destination] else strings[R.string.text_now],
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("navigation-turn-distance"))
                Text(if (transfer != null) "${transfer.level} → ${transfer.endLevel}" else if (compact && cue.distance > 3) strings[R.string.text_in_69, navigationDistance(cue.distance), cue.instruction] else strings.resolve(cue.instruction),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("navigation-maneuver").semantics { liveRegion = LiveRegionMode.Polite })
                Text(if (transfer != null) strings[R.string.text_simulating_floor_change, (((progress.metres - transfer.start) / transfer.length).coerceIn(0.0, 1.0) * 100).toInt()]
                    else strings[R.string.text_simulated_location, progress.level.ifEmpty { path.route.origin.level }, heading.label], style = MaterialTheme.typography.labelMedium)
                if (transfer != null) LinearProgressIndicator(
                    progress = { ((progress.metres - transfer.start) / transfer.length).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("navigation-floor-progress"))
            }
        }
    }
}

@Composable
internal fun LiveNavigationPanel(path: TrackedRoute, state: NavigationPlayback, arrived: Boolean,
    onState: (NavigationPlayback) -> Unit, onRestart: () -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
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
            if (!arrived) AppTonalButton({ onState(state.copy(playing = !state.playing)) }, Modifier.heightIn(min = 48.dp).testTag("simulation-pause")) {
                IconLabel(if (state.playing) AppIcon.Pause else AppIcon.Play, if (state.playing) strings[R.string.text_pause_simulation] else strings[R.string.text_resume_simulation])
            } else AppButton(onRestart, Modifier.testTag("simulation-restart")) { IconLabel(AppIcon.RotateCcw, strings[R.string.text_replay]) }
        }
        if (!arrived) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(strings[R.string.text_simulation], style = MaterialTheme.typography.labelMedium)
            listOf(1, 5, 20).forEach { speed -> AppFilterChip(state.speed == speed,
                { onState(state.copy(speed = speed)) }, label = { Text("${speed}×") }, modifier = Modifier.testTag("simulation-speed-$speed")) }
            AppTextButton(onRestart, Modifier.testTag("simulation-restart")) { IconLabel(AppIcon.RotateCcw, strings[R.string.text_replay_84]) }
        }
    }
}
