package app.gooz.android

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant
import java.util.UUID

class UserBackupStoreTest {
    @Test fun restoreReplacesAllEditionsAndInterruptedRestoreCanBeReplayed() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "backup-test-" + UUID.randomUUID()
        val directory = File(app.cacheDir, name).apply { mkdirs() }
        val isolated = object : ContextWrapper(app) {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(key: String, mode: Int) = app.getSharedPreferences(name, mode)
        }
        val prefs = isolated.getSharedPreferences("tour-plans-v1", 0)
        try {
            val accounts = AccountRepository(directory)
            val store = UserBackupStore(isolated, accounts)
            val artist = Account(Platform.X, "42", null, "Test", "", Instant.EPOCH, Instant.EPOCH, setOf("api"))
            accounts.save(listOf(artist))
            val plan = TourPlan().add("booth-17").status("booth-17", VisitStatus.VISITED)
            prefs.edit().putString("demo-3", plan.encode()).commit()
            val backup = store.snapshot()
            accounts.save(emptyList())
            prefs.edit().clear().putString("other-1", TourPlan().encode()).commit()
            store.restore(UserBackup.read(backup.encode().inputStream()))
            assertEquals(listOf(artist), accounts.load())
            assertEquals(plan, TourPlan.decode(prefs.getString("demo-3", "")!!))
            assertFalse(prefs.contains("other-1"))
            assertFalse(store.recover())

            File(directory, "pending-user-restore.json").writeBytes(backup.encode())
            prefs.edit().clear().commit()
            assertTrue(store.recover())
            assertEquals(plan, TourPlan.decode(prefs.getString("demo-3", "")!!))
            assertFalse(store.recover())
        } finally {
            app.deleteSharedPreferences(name)
            directory.deleteRecursively()
        }
    }
}
