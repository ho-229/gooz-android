package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.ui.AppIcon

/** The three destinations always have one selected tab, including while viewing a search result. */
@Composable
internal fun MapDrawerTabs(selected: String, onSelect: (String) -> Unit) {
    val strings = rememberStrings()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("tour" to strings[R.string.text_tour], "search" to strings[R.string.text_booths], "following" to strings[R.string.text_following]).forEach { (id, label) ->
            val active = selected == id
            Row(Modifier.weight(1f).height(48.dp).clip(MaterialTheme.shapes.medium)
                .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                .testTag("drawer-$id").selectable(active, role = Role.Tab) { onSelect(id) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                AppIcon(when (id) { "tour" -> AppIcon.Route; "search" -> AppIcon.MapPin; else -> AppIcon.Users }, modifier = Modifier.size(20.dp))
                Text(label, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
