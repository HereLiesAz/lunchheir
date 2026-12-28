package app.lawnchair.backup

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lawnchair.LawnchairApp
import app.lawnchair.LawnchairProto.BackupInfo
import app.lawnchair.LawnchairProto.GridState
import app.lawnchair.web.WebWidgetStore
import com.android.launcher3.LauncherSettings.Favorites
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class LawnchairBackupTest {

    // getFiles reads the device profile, which needs the real application.
    @Config(application = LawnchairApp::class)
    @Test
    fun layoutBackupIncludesWebsiteWidgetConfiguration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val files = LawnchairBackup.getFiles(context, forRestore = false)
        assertThat(files).containsKey(WebWidgetStore.FILE_NAME)
        assertThat(files[WebWidgetStore.FILE_NAME]).isEqualTo(WebWidgetStore.backupFile(context))
    }

    // info.pb counts dock slots; reading that as columns squeezed a two-row dock into twelve columns.
    @Test
    fun restoreKeepsTheBackedUpDockColumns() {
        assertThat(restoredDockColumns(slots = 12, "pref_hotseatColumns" to 6, "pref_hotseatRows" to 2))
            .isNull()
        assertThat(restoredDockColumns(slots = 24, "pref_hotseatRows" to 2, "pref_dockPages" to 2))
            .isEqualTo(6)
        assertThat(restoredDockColumns(slots = 5)).isEqualTo(5)
    }

    private fun restoredDockColumns(slots: Int, vararg prefs: Pair<String, Int>): Int? {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = File.createTempFile("dock-info", ".pb", context.cacheDir)
        val xml = File.createTempFile("dock-prefs", ".xml", context.cacheDir)
        try {
            info.outputStream().use {
                BackupInfo.newBuilder()
                    .setGridState(GridState.newBuilder().setGridSize("6,6").setHotseatCount(slots))
                    .build()
                    .writeTo(it)
            }
            xml.writeText(
                prefs.joinToString("", "<map>", "</map>") { (key, value) ->
                    """<int name="$key" value="$value" />"""
                },
            )
            return LawnchairBackup.gridPreferences(info, xml)["pref_hotseatColumns"]
        } finally {
            info.delete()
            xml.delete()
        }
    }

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

    @Test
    fun areaBackupConversion_roundTripsAreaIdentityAndWorkspaceFootprint() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("area-backup-source", ".db", context.cacheDir)
        val exported = File.createTempFile("area-backup-exported", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(source.path, null).use { db ->
                Favorites.addTableToDb(db, 1, false)
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 10)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_GROUP)
                        put(Favorites.SPANX, 2)
                        put(Favorites.SPANY, 3)
                        put(Favorites.TITLE, "Area")
                        put(Favorites.SMART_RULE, """{"category":"GAME"}""")
                        put(Favorites.COLLECTION_CONFIG, """{"version":1,"columns":3}""")
                    },
                )
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 11)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_APPLICATION)
                        put(Favorites.CONTAINER, 10)
                        put(Favorites.TITLE, "Child")
                    },
                )
            }

            val metadata = AreaBackupCompatibility.exportDatabase(source, exported)
            SQLiteDatabase.openDatabase(exported.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(Favorites.ITEM_TYPE, Favorites.SPANX, Favorites.SPANY),
                    "${Favorites._ID}=?",
                    arrayOf("10"),
                    null,
                    null,
                    null,
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_FOLDER)
                    assertThat(cursor.getInt(1)).isEqualTo(1)
                    assertThat(cursor.getInt(2)).isEqualTo(1)
                }
            }

            AreaBackupCompatibility.restoreDatabase(exported, metadata)
            SQLiteDatabase.openDatabase(exported.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(Favorites.ITEM_TYPE, Favorites.SPANX, Favorites.SPANY, Favorites.SMART_RULE),
                    "${Favorites._ID}=?",
                    arrayOf("10"),
                    null,
                    null,
                    null,
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_GROUP)
                    assertThat(cursor.getInt(1)).isEqualTo(2)
                    assertThat(cursor.getInt(2)).isEqualTo(3)
                    assertThat(cursor.getString(3)).isEqualTo("""{"category":"GAME"}""")
                }
            }
        } finally {
            source.delete()
            exported.delete()
        }
    }

    @Test
    fun areaBackupConversion_preservesHostedWidgetIdentityAndRestoreState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("area-widget-backup-source", ".db", context.cacheDir)
        val exported = File.createTempFile("area-widget-backup-exported", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(source.path, null).use { db ->
                Favorites.addTableToDb(db, 1, false)
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 20)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_GROUP)
                        put(Favorites.SPANX, 2)
                        put(Favorites.SPANY, 2)
                    },
                )
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 21)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_APPWIDGET)
                        put(Favorites.CONTAINER, 20)
                        put(Favorites.CELLX, 0)
                        put(Favorites.CELLY, 0)
                        put(Favorites.SPANX, 2)
                        put(Favorites.SPANY, 1)
                        put(Favorites.RANK, 0)
                        put(Favorites.APPWIDGET_ID, 123)
                        put(Favorites.APPWIDGET_PROVIDER, "com.example/.Widget")
                        put(Favorites.PROFILE_ID, 1)
                        put(Favorites.RESTORED, 5)
                        put(Favorites.OPTIONS, 7)
                    },
                )
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 22)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_CUSTOM_APPWIDGET)
                        put(Favorites.CONTAINER, 20)
                        put(Favorites.CELLX, 0)
                        put(Favorites.CELLY, 1)
                        put(Favorites.SPANX, 1)
                        put(Favorites.SPANY, 1)
                        put(Favorites.RANK, 1)
                        put(Favorites.APPWIDGET_ID, 124)
                        put(Favorites.APPWIDGET_PROVIDER, "com.example/.CustomWidget")
                        put(Favorites.PROFILE_ID, 1)
                        put(Favorites.RESTORED, 3)
                        put(Favorites.OPTIONS, 2)
                    },
                )
            }

            val metadata = AreaBackupCompatibility.exportDatabase(source, exported)
            SQLiteDatabase.openDatabase(exported.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(Favorites.ITEM_TYPE, Favorites.SPANX, Favorites.SPANY),
                    "${Favorites._ID}=?",
                    arrayOf("20"),
                    null,
                    null,
                    null,
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_FOLDER)
                    assertThat(cursor.getInt(1)).isEqualTo(1)
                    assertThat(cursor.getInt(2)).isEqualTo(1)
                }
                assertWidgetRow(
                    db, 21, Favorites.ITEM_TYPE_APPWIDGET, 123, "com.example/.Widget",
                    2, 1, 5, 7,
                )
                assertWidgetRow(
                    db, 22, Favorites.ITEM_TYPE_CUSTOM_APPWIDGET, 124,
                    "com.example/.CustomWidget", 1, 1, 3, 2,
                )
            }

            AreaBackupCompatibility.restoreDatabase(exported, metadata)
            SQLiteDatabase.openDatabase(exported.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(Favorites.ITEM_TYPE, Favorites.SPANX, Favorites.SPANY),
                    "${Favorites._ID}=?",
                    arrayOf("20"),
                    null,
                    null,
                    null,
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_GROUP)
                    assertThat(cursor.getInt(1)).isEqualTo(2)
                    assertThat(cursor.getInt(2)).isEqualTo(2)
                }
                assertWidgetRow(
                    db, 21, Favorites.ITEM_TYPE_APPWIDGET, 123, "com.example/.Widget",
                    2, 1, 5, 7,
                )
                assertWidgetRow(
                    db, 22, Favorites.ITEM_TYPE_CUSTOM_APPWIDGET, 124,
                    "com.example/.CustomWidget", 1, 1, 3, 2,
                )
            }
        } finally {
            source.delete()
            exported.delete()
        }
    }

    @Test
    fun areaBackupConversion_rejectsUnsupportedChildrenInsteadOfDroppingThem() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("area-unsupported-backup-source", ".db", context.cacheDir)
        val exported = File.createTempFile("area-unsupported-backup-exported", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(source.path, null).use { db ->
                Favorites.addTableToDb(db, 1, false)
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 30)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_GROUP)
                    },
                )
                db.insertOrThrow(
                    Favorites.TABLE_NAME,
                    null,
                    android.content.ContentValues().apply {
                        put(Favorites._ID, 31)
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_SEARCH_ACTION)
                        put(Favorites.CONTAINER, 30)
                    },
                )
            }
            assertThat(runCatching {
                AreaBackupCompatibility.exportDatabase(source, exported)
            }.isFailure).isTrue()
        } finally {
            source.delete()
            exported.delete()
        }
    }

    private fun assertWidgetRow(
        db: SQLiteDatabase,
        id: Int,
        expectedType: Int,
        expectedWidgetId: Int,
        expectedProvider: String,
        expectedSpanX: Int,
        expectedSpanY: Int,
        expectedRestoreFlags: Int,
        expectedOptions: Int,
    ) {
        db.query(
            Favorites.TABLE_NAME,
            arrayOf(
                Favorites.ITEM_TYPE,
                Favorites.APPWIDGET_ID,
                Favorites.APPWIDGET_PROVIDER,
                Favorites.PROFILE_ID,
                Favorites.SPANX,
                Favorites.SPANY,
                Favorites.RESTORED,
                Favorites.OPTIONS,
            ),
            "${Favorites._ID}=?",
            arrayOf(id.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(expectedType)
            assertThat(cursor.getInt(1)).isEqualTo(expectedWidgetId)
            assertThat(cursor.getString(2)).isEqualTo(expectedProvider)
            assertThat(cursor.getInt(3)).isEqualTo(1)
            assertThat(cursor.getInt(4)).isEqualTo(expectedSpanX)
            assertThat(cursor.getInt(5)).isEqualTo(expectedSpanY)
            assertThat(cursor.getInt(6)).isEqualTo(expectedRestoreFlags)
            assertThat(cursor.getInt(7)).isEqualTo(expectedOptions)
        }
    }

}
