package app.gooz.android

import android.app.Application
import app.gooz.android.i18n.AppLanguage

class GoozApplication : Application() {
    var applyLanguageOnStart = false
    override fun onCreate() {
        super.onCreate()
        applyLanguageOnStart = AppLanguage.pending(this) != null
    }
}
