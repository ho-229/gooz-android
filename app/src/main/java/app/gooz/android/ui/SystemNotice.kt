package app.gooz.android.ui

import android.content.Context
import android.widget.Toast

/** Use the platform's appearance and lifetime; replace stale feedback instead of queueing it. */
internal object SystemNotice {
    private var current: Toast? = null
    fun show(context: Context, text: String) {
        current?.cancel()
        current = Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).also { it.show() }
    }
}
