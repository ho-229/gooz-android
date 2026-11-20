package app.gooz.android

import android.content.Intent
import android.provider.Browser
import androidx.browser.customtabs.CustomTabsIntent
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.ui.webLinkIntent
import org.junit.Assert.*
import org.junit.Test

class WebLinksTest {
    @Test fun socialLinkUsesAnAppAttachedBrowserPageAndDoesNotForceANewTask() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = webLinkIntent(context, "https://x.com/artist")
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://x.com/artist", intent.data.toString())
        assertTrue(intent.hasExtra(CustomTabsIntent.EXTRA_SESSION))
        assertEquals(context.packageName, intent.getStringExtra(Browser.EXTRA_APPLICATION_ID))
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
