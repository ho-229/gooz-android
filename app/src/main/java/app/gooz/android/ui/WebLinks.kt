package app.gooz.android.ui

import android.content.Context
import android.net.Uri
import android.provider.Browser
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/** A browser-backed page attached to the app, rather than a new ordinary browser tab. */
internal fun webLinkIntent(context: Context, url: String) = CustomTabsIntent.Builder().setShowTitle(true).build().intent.apply {
    data = url.toUri()
    // Browsers without Custom Tabs may use this to reuse the app's external tab.
    putExtra(Browser.EXTRA_APPLICATION_ID, context.packageName)
}

internal fun openWebLink(context: Context, url: String) = context.startActivity(webLinkIntent(context, url))
