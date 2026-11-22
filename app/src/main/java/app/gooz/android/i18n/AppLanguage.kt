package app.gooz.android.i18n

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.content.edit

/** Selecting a language never tears down the map. Apply on cold start or explicit restart. */
object AppLanguage {
    val supported = listOf("en", "zh", "ja").associateWith { tag ->
        val locale = java.util.Locale.forLanguageTag(tag)
        locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }

    private fun preferences(context: Context) = context.getSharedPreferences("app-language", Context.MODE_PRIVATE)
    fun active(): String = AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty()
    fun pending(context: Context): String? = preferences(context).getString("pending", null)
    fun select(context: Context, language: String) {
        require(language.isEmpty() || language in supported)
        preferences(context).edit {
            if (language == active()) remove("pending") else putString("pending", language)
        }
    }
    fun applyPending(context: Context) {
        val language = pending(context) ?: return
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
        preferences(context).edit { remove("pending") }
    }
}
