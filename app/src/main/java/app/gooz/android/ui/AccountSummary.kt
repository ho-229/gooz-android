package app.gooz.android.ui

import app.gooz.android.R
import app.gooz.android.i18n.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gooz.android.analysis.AccountProfile

/** The same compact identity hierarchy in the following list and booth drawer. */
@Composable
internal fun AccountSummary(profile: AccountProfile, modifier: Modifier = Modifier, footer: String? = null, onOpen: (() -> Unit)? = null, showBio: Boolean = true) {
    val strings = rememberStrings()
    val account = profile.account
    val bioPreview = remember(account.bio, strings) {
        account.bio?.ifBlank { strings[R.string.text_no_bio] }?.let { text ->
            text.take(180).replace('\n', ' ').replace('\r', ' ') + if (text.length > 180) "…" else ""
        } ?: strings[R.string.text_bio_not_imported]
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
    AccountAvatar(account, onOpen)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(account.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${account.platform.label} · ${account.identityLabel}", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showBio) Text(bioPreview, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        footer?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AppIcon(AppIcon.MapPin, modifier = Modifier.size(12.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    }
}
