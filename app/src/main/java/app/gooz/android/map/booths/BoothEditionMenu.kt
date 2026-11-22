package app.gooz.android.map.booths

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.data.EditionStatus
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppTextButton

internal val EditionStatus.label: Int get() = when (this) {
    EditionStatus.PENDING -> R.string.booth_edition_pending
    EditionStatus.CONFIRMED -> R.string.booth_edition_current
    EditionStatus.EXCLUDED -> R.string.booth_edition_excluded
}

@Composable
internal fun BoothEditionMenu(status: EditionStatus, onChange: (EditionStatus) -> Unit, tag: String) {
    val strings = rememberStrings()
    var open by remember { mutableStateOf(false) }
    Box {
        AppTextButton({ open = true }, Modifier.testTag(tag)) {
            Text(strings[status.label], style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(4.dp)); AppIcon(AppIcon.ChevronDown, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
            EditionStatus.entries.forEach { value ->
                DropdownMenuItem(text = { Text(strings[value.label]) }, onClick = { open = false; onChange(value) },
                    trailingIcon = { if (status == value) AppIcon(AppIcon.Check, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("$tag-${value.name}"))
            }
        }
    }
}
