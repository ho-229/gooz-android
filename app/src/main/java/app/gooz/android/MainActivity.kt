package app.gooz.android

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.gooz.android.map.loadStartupMap
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.gooz.android.ui.GoozApp
import app.gooz.android.ui.FollowingViewModel
import app.gooz.android.ui.theme.GoozTheme
import app.gooz.android.i18n.AppLanguage

class MainActivity : AppCompatActivity() {
    private var contentReady = false
    override fun onPostResume() {
        super.onPostResume()
        val app = application as GoozApplication
        if (app.applyLanguageOnStart) {
            app.applyLanguageOnStart = false
            // Wait until the first Activity is attached so the framework also
            // delivers the locale configuration to its resources and Compose.
            AppLanguage.applyPending(this)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !contentReady }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK),
        )
        val viewModel = ViewModelProvider(this)[FollowingViewModel::class.java]
        lifecycleScope.launch {
            val startup = withContext(Dispatchers.IO) { runCatching { loadStartupMap(this@MainActivity) } }
            setContent { GoozTheme { GoozApp(viewModel, startup) } }
            contentReady = true
        }
    }
}
