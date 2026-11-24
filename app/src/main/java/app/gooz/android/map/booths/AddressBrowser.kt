package app.gooz.android.map.booths

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.map.*
import app.gooz.android.ui.*

@Composable
internal fun AddressPathBar(venue: VenueMap, group: AddressGroup?, table: VenueTable?,
    root: () -> Unit, open: (AddressGroup) -> Unit, close: () -> Unit) {
    val strings = rememberStrings()
    val path = remember(venue, group) { group?.let(venue.addressTree::ancestors).orEmpty() }
    val scroll = rememberScrollState()
    LaunchedEffect(group?.id, table?.id, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("address-path"),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            if (group == null && table == null) {
                Text(strings[R.string.browse_addresses], Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
            } else {
                AppIconButton(root, Modifier.testTag("address-root")) {
                    AppIcon(AppIcon.Map, strings[R.string.browse_addresses], Modifier.size(20.dp))
                }
                path.forEach { segment ->
                    PathSeparator()
                    if (segment == group && table == null) {
                        PathTitle(venue.caption(segment), if (group.placeId != null) "selected-place" else "selected-group")
                    } else {
                        AppTextButton({ open(segment) }, Modifier.testTag("address-ancestor-${segment.id}"),
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(venue.caption(segment), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
                if (table != null) {
                    PathSeparator()
                    PathTitle(if (path.isEmpty()) table.label else table.mapLabel, "selected-table", table.label)
                }
            }
        }
        AppIconButton(close, Modifier.testTag(if (table == null) "address-close" else "booth-close")) {
            AppIcon(AppIcon.X, strings[R.string.text_close_details], Modifier.size(20.dp))
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun PathTitle(label: String, tag: String, fullLabel: String? = null) {
    val semantics = if (fullLabel == null) Modifier else Modifier.semantics { contentDescription = fullLabel }
    Text(label, Modifier.padding(horizontal = 8.dp).then(semantics).testTag(tag),
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
private fun PathSeparator() {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
        AppIcon(AppIcon.ChevronRight, modifier = Modifier.size(14.dp))
    }
}

@Composable
internal fun AddressChildren(venue: VenueMap, parent: String?, day: Int, open: (AddressGroup) -> Unit, booth: (String) -> Unit) {
    val groups = remember(venue, parent, day) { venue.addressTree.children(parent, day) }
    val booths = remember(venue, parent, day) { venue.addressTree.booths(parent, day) }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val groupColumns = (maxWidth / (116.dp * scale)).toInt().coerceIn(1, 5)
        val boothColumns = (maxWidth / (64.dp * scale)).toInt().coerceIn(1, 9)
        Column {
            groups.chunked(groupColumns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { child ->
                        Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(MaterialTheme.shapes.medium)
                            .clickable(role = Role.Button) { open(child) }.testTag("address-group-${child.id}")
                            .padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(venue.placesById[child.placeId]?.name ?: child.label,
                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                child.aliases.firstOrNull()?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                                    color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            PathSeparator()
                        }
                    }
                    repeat(groupColumns - row.size) { Spacer(Modifier.weight(1f)) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            booths.chunked(boothColumns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { table ->
                        AppTextButton({ booth(table.id) }, Modifier.weight(1f).testTag("address-booth-${table.id}"),
                            contentPadding = PaddingValues(horizontal = 4.dp)) { Text(table.mapLabel) }
                    }
                    repeat(boothColumns - row.size) { Spacer(Modifier.weight(1f)) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
