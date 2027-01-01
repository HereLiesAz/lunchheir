package app.lawnchair.backup

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.launcher3.LauncherFiles
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LauncherDbMigrationTest {

    @Test
    fun prepareDatabase_migratesLegacyDatabaseBeforeInstallingStagedRestore() {
        val baseContext = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseDir = File(baseContext.cacheDir, "launcher-db-migration-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val context = object : ContextWrapper(baseContext) {
            override fun getDatabasePath(name: String): File = File(databaseDir, name)
        }
        val prefs = baseContext.getSharedPreferences(LauncherFiles.SHARED_PREFERENCES_KEY, Context.MODE_PRIVATE)
        val originalSlot = prefs.getString("pref_currentDbSlot", null)

        try {
            prefs.edit().putString("pref_currentDbSlot", "a").commit()
            val legacyDb = context.getDatabasePath("launcher.db")
            val legacyJournal = File("${legacyDb.path}-journal")
            val gridDb = context.getDatabasePath("grid.db")
            val gridJournal = File("${gridDb.path}-journal")
            val restoredDb = context.getDatabasePath(LawnchairBackup.RESTORED_DB_FILE_NAME)
            val openDb = context.getDatabasePath("open-grid.db")

            legacyDb.writeText("legacy database")
            legacyJournal.writeText("legacy journal")
            restoredDb.writeText("staged restore")

            LauncherDbMigration.prepareDatabase(context, gridDb.name, openDb.name)

            assertThat(gridDb.readText()).isEqualTo("legacy database")
            assertThat(gridJournal.readText()).isEqualTo("legacy journal")
            assertThat(legacyDb.exists()).isFalse()
            assertThat(legacyJournal.exists()).isFalse()
            assertThat(openDb.readText()).isEqualTo("staged restore")
            assertThat(restoredDb.exists()).isFalse()
        } finally {
            if (originalSlot == null) {
                prefs.edit().remove("pref_currentDbSlot").commit()
            } else {
                prefs.edit().putString("pref_currentDbSlot", originalSlot).commit()
            }
            databaseDir.deleteRecursively()
        }
    }
}
