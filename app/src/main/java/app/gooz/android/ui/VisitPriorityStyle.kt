package app.gooz.android.ui

import androidx.compose.ui.graphics.Color
import app.gooz.android.data.VisitPriority

import app.gooz.android.R
import app.gooz.android.i18n.UiText

internal val VisitPriority.label: UiText get() = UiText(when (this) {
    VisitPriority.MUST -> R.string.text_must_visit
    VisitPriority.NORMAL -> R.string.text_want_to_go
    VisitPriority.OPTIONAL -> R.string.text_if_time_allows
})

internal val VisitPriority.color: Color get() = when (this) {
    VisitPriority.MUST -> Color(0xFFB63E2B)
    VisitPriority.NORMAL -> Color(0xFF2B6F78)
    VisitPriority.OPTIONAL -> Color(0xFF596273)
}
