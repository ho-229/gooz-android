package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight

@Composable
internal fun FloorPicker(building: IndoorBuilding, level: String, onLevel: (String) -> Unit, modifier: Modifier = Modifier, horizontal: Boolean = false) {
    val strings = rememberStrings()
    Surface(modifier.testTag("indoor-floor-picker"), shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
        val floors: @Composable () -> Unit = {
            (if (horizontal) building.levels else building.levels.asReversed()).forEach { floor ->
                val selected = level == floor.id
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                    .testTag("indoor-floor-${floor.id}")
                    .semantics { contentDescription = strings[R.string.text_label, building.name, floor.id, floor.label, if (selected) strings[R.string.text_selected] else ""] }
                    .selectable(selected, role = Role.Tab) { onLevel(floor.id) }, contentAlignment = Alignment.Center) {
                    Text(floor.id, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (horizontal) Row(Modifier.widthIn(max = 208.dp).horizontalScroll(rememberScrollState()).padding(4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) { floors() }
        else Column(Modifier.width(56.dp).heightIn(max = 208.dp).verticalScroll(rememberScrollState()).padding(4.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)) { floors() }
    }
}
