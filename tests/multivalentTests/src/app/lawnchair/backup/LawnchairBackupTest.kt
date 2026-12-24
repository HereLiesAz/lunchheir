package app.lawnchair.backup

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.android.launcher3.LauncherSettings.Favorites
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Test

class LawnchairBackupTest {

    @Test
    fun databaseArchiveRoundTrip_preservesFolderAndGroupConfiguration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("collection-backup-source", ".db", context.cacheDir)
        val restored = File.createTempFile("collection-backup-restored", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(source.path, null).use { db ->
                Favorites.addTableToDb(db, 1, false)
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 10)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_FOLDER)
                        put(Favorites.TITLE, "Folder")
                        put(Favorites.SMART_RULE, """{"category":"GAME"}""")
                        put(Favorites.COLLECTION_CONFIG, """{"version":1,"rows":2}""")
                    },
                )
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 11)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_GROUP)
                        put(Favorites.TITLE, "Area")
                        put(Favorites.SMART_RULE, """{"category":"PRODUCTIVITY"}""")
                        put(Favorites.COLLECTION_CONFIG, """{"version":1,"columns":3}""")
                    },
                )
            }

            val archive = ByteArrayOutputStream()
            ZipOutputStream(archive).use { zip ->
                LawnchairBackup.writeFilesToZip(mapOf(LawnchairBackup.LAUNCHER_DB_FILE_NAME to source), zip)
            }

            ZipInputStream(ByteArrayInputStream(archive.toByteArray())).use { zip ->
                assertThat(zip.nextEntry.name).isEqualTo(LawnchairBackup.LAUNCHER_DB_FILE_NAME)
                FileOutputStream(restored).use { output -> zip.copyTo(output) }
            }

            SQLiteDatabase.openDatabase(restored.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(Favorites.ITEM_TYPE, Favorites.SMART_RULE, Favorites.COLLECTION_CONFIG),
                    null,
                    null,
                    null,
                    null,
                    Favorites._ID,
                ).use { cursor ->
                    assertThat(cursor.count).isEqualTo(2)
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_FOLDER)
                    assertThat(cursor.getString(1)).isEqualTo("""{"category":"GAME"}""")
                    assertThat(cursor.getString(2)).isEqualTo("""{"version":1,"rows":2}""")
                    assertThat(cursor.moveToNext()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_GROUP)
                    assertThat(cursor.getString(1)).isEqualTo("""{"category":"PRODUCTIVITY"}""")
                    assertThat(cursor.getString(2)).isEqualTo("""{"version":1,"columns":3}""")
                }
            }
        } finally {
            source.delete()
            restored.delete()
        }
    }
}
