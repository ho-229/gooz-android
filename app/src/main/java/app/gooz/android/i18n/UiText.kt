package app.gooz.android.i18n

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** Resource references survive configuration changes without retaining an Activity. */
data class UiText(@StringRes val id: Int, val args: List<Any> = emptyList(), val raw: String? = null) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())
    constructor(raw: String) : this(id = 0, args = emptyList<Any>(), raw = raw)
}

class UiException(val text: UiText) : IllegalArgumentException("UI message ${text.id}")
fun requireUi(condition: Boolean, message: () -> UiText) { if (!condition) throw UiException(message()) }
fun errorUi(message: UiText): Nothing = throw UiException(message)

class Strings(private val context: Context) {
    operator fun get(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args.map {
        if (it is UiText) resolve(it) else it
    }.toTypedArray())
    fun day(number: Int?): String? = number?.let { get(app.gooz.android.R.string.event_day, it) }
    fun resolve(text: UiText): String = text.raw ?: get(text.id, *text.args.toTypedArray())
}

@Composable
fun rememberStrings(): Strings {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { Strings(context) }
}
