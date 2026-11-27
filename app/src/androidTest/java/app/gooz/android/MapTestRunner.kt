package app.gooz.android

import androidx.test.runner.AndroidJUnitRunner
import app.gooz.android.map.MapPackageStore

class MapTestRunner : AndroidJUnitRunner() {
    override fun onStart() {
        // Map UI suites start after setup. Onboarding tests clear the selection explicitly.
        val store = MapPackageStore(targetContext)
        if (store.selected() == null) {
            store.maps().firstOrNull { it.bundled && it.manifest.id == "c109" }?.let(store::select)
        }
        super.onStart()
    }
}
