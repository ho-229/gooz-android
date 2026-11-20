package app.gooz.android.map

import app.gooz.android.data.VisitPriority

import app.gooz.android.R
import app.gooz.android.i18n.UiText

internal val VisitPriority.label: UiText get() = UiText(when (this) {
    VisitPriority.MUST -> R.string.text_must_visit
    VisitPriority.NORMAL -> R.string.text_want_to_go
    VisitPriority.OPTIONAL -> R.string.text_if_time_allows
})
