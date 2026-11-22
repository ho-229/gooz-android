package app.gooz.android.map.tour

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.placeSearchKey
import app.gooz.android.map.routing.*
import app.gooz.android.ui.AppButton
import app.gooz.android.ui.AppFilterChip
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppOutlinedButton
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.IconLabel

@Composable
internal fun NavigationPanel(
    session: GuideSession, destinationName: String, targets: List<GuideNode>, origins: List<GuideNode>,
    plan: GuidePlan, previewStep: Int?, modifier: Modifier = Modifier,
    onSession: (GuideSession) -> Unit, onBack: () -> Unit, onPreview: () -> Unit,
    onStart: () -> Unit, onInspect: (Int?) -> Unit,
    startHint: String? = null, verifyOrigin: Boolean = false, fixedOrigin: String? = null, admissionPicker: (@Composable () -> Unit)? = null,
) {
    val strings = rememberStrings()
    var pickingOrigin by rememberSaveable { mutableStateOf(false) }
    val route = plan.route
    val origin = origins.find { it.id == session.originId }
    val path = remember(route) { route?.let(::TrackedRoute) }
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (session.stage == GuideStage.ORIGIN) strings[R.string.text_start_and_destination] else strings[R.string.text_route_preview], style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.testTag("guide-heading"))
                Text(strings[R.string.text_day_119, session.day, route?.destination?.caption ?: destinationName], style = MaterialTheme.typography.labelMedium)
            }
            AppTextButton(onBack, Modifier.testTag("guide-back")) { IconLabel(AppIcon.ArrowLeft, strings[R.string.text_back]) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (session.stage == GuideStage.ORIGIN && targets.size > 1) {
                Text(strings[R.string.text_destination_floor], style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    targets.forEach { node -> AppFilterChip(session.destinationNodeId == node.id,
                        { onSession(session.copy(destinationNodeId = node.id)) }, label = { Text("${node.level} · ${strings.resolve(node.name)}") },
                        modifier = Modifier.testTag("guide-target-${node.id}")) }
                }
            }
            AppOutlinedButton({ pickingOrigin = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("guide-origin"), enabled = fixedOrigin == null) {
                Text(strings[R.string.pos_start, fixedOrigin ?: session.currentOrigin?.let { strings[R.string.text_current_location] } ?: origin?.caption ?: strings[R.string.text_choose]])
            }
            admissionPicker?.invoke()
            if (route != null && path != null) {
                Text(if (route.steps.isEmpty()) strings[R.string.text_start_and_destination_are_the_same] else strings[R.string.text_about_floor_changes, navigationDistance(path.length), route.floorChanges],
                    style = MaterialTheme.typography.titleMedium)
                Text(strings[R.string.pos_route_hint], style = MaterialTheme.typography.bodySmall)
                if (session.stage == GuideStage.PREVIEW) {
                    route.steps.forEachIndexed { index, item ->
                        AppTextButton({ onInspect(index) }, Modifier.fillMaxWidth().testTag("guide-preview-$index"), contentPadding = PaddingValues(8.dp)) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (previewStep == index) AppIcon(AppIcon.Check, strings[R.string.text_current_preview])
                                    Text("${strings.resolve(item.to.name)} · ${item.to.level}", fontWeight = FontWeight.SemiBold)
                                }
                                Text(strings.resolve(item.kind.label), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            } else if (plan.error != null && !(admissionPicker != null && plan.error == UiText(R.string.admission_choose))) Text(strings.resolve(plan.error), style = MaterialTheme.typography.bodySmall)
            else if (plan.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (session.stage == GuideStage.ORIGIN) AppButton(onPreview, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("guide-preview"), enabled = route != null) { IconLabel(AppIcon.Route, strings[R.string.text_preview_route]) }
        else {
            startHint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            AppButton(onStart, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("guide-start"), enabled = verifyOrigin || route != null && startHint == null) { if (verifyOrigin) IconLabel(AppIcon.LocateFixed, strings[R.string.pos_verify_origin]) else IconLabel(AppIcon.Play, strings[R.string.text_start_navigation]) }
        }
    }
    if (pickingOrigin) OriginPicker(origins, session.originId, { pickingOrigin = false }) {
        onSession(session.chooseOrigin(it)); pickingOrigin = false
    }
}

@Composable
internal fun OriginPicker(nodes: List<GuideNode>, selected: String, onDismiss: () -> Unit, title: String? = null, onChoose: (String) -> Unit) {
    val strings = rememberStrings()
    var query by rememberSaveable { mutableStateOf("") }
    val needle = placeSearchKey(query)
    val results = nodes.filter {
        val alias = when (it.placeId) { "south" -> strings[R.string.text_south_halls]; "west" -> strings[R.string.text_west_halls]; else -> "" }
        placeSearchKey("${strings.resolve(it.caption)} $alias").contains(needle)
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title ?: strings[R.string.pos_origin]) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("guide-origin-search"), singleLine = true,
                label = { Text(strings[R.string.text_search_a_landmark_or_floor]) })
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                if (results.isEmpty()) item { Text(strings[R.string.text_no_matching_landmarks_try_a_hall_name_or_floor]) }
                items(results) { node -> AppTextButton({ onChoose(node.id) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("guide-origin-${node.id}")) {
                    if (node.id == selected) AppIcon(AppIcon.Check, strings[R.string.text_selected_start])
                    Text(strings.resolve(node.caption), Modifier.weight(1f))
                } }
            }
        }
    }, confirmButton = { AppTextButton(onDismiss) { Text(strings[R.string.text_cancel]) } })
}
