package com.android.launcher3.model

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.LauncherSettings.Favorites.TABLE_NAME
import com.android.launcher3.LauncherSettings.Favorites.TMP_TABLE
import com.android.launcher3.LauncherSettings.Favorites.addTableToDb
import com.android.launcher3.pm.UserCache
import com.android.launcher3.provider.LauncherDbUtils
import com.android.launcher3.util.IOUtils
import com.android.launcher3.util.ModelTestExtensions
import java.util.function.ToLongFunction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val INSERTION_SQL = "databases/v30_workspace_items.sql"

private const val ICON_PACKAGE = "iconPackage"
private const val ICON_RESOURCE = "iconResource"

@SmallTest
@RunWith(AndroidJUnit4::class)
class DatabaseHelperTest {
    val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    // v30 - 21 columns
    lateinit var db: SQLiteDatabase

    @Before
    fun setUp() {
        db = ModelTestExtensions.createInMemoryDb(INSERTION_SQL)
    }

    @After
    fun tearDown() {
        db.close()
    }

    /**
     * b/304687723 occurred when a return was accidentally added to a case statement in
     * DatabaseHelper.onUpgrade, which stopped the final data migration from successfully occurring.
     * This test loads an in-memory db from a text file containing SQL statements, and then performs
     * the migration on the db, and verifies that the correct columns have been deleted.
     */
    @Test
    fun onUpgrade_to_version_32_from_30() {
        val userSerialProvider =
            ToLongFunction<UserHandle> {
                UserCache.INSTANCE.get(context).getSerialNumberForUser(it)
            }
        val dbHelper = DatabaseHelper(context, null, userSerialProvider) {}

        dbHelper.onUpgrade(db, 30, 32)

        assertFalse(hasFavoritesColumn(db, ICON_PACKAGE))
        assertFalse(hasFavoritesColumn(db, ICON_RESOURCE))
    }

    /**
     * b/304687723 causes a crash due to copying a table with 21 columns to a table with 19 columns.
     * This test loads an in-memory db from a text file containing SQL statements, and then copies
     * data from the created table into a temporary one, and verifies that no exception is thrown.
     */
    @Test
    fun after_migrating_from_db_v30_to_v32_copy_table() {
        addTableToDb(db, 1, true, TMP_TABLE)
        LauncherDbUtils.copyTable(db, TABLE_NAME, db, TMP_TABLE, context)

        val c1 = db.query(TABLE_NAME, null, null, null, null, null, null)
        val c2 = db.query(TMP_TABLE, null, null, null, null, null, null)

        assertEquals(21, c1.columnCount)
        assertEquals(20, c2.columnCount)
        assertEquals(c1.count, c2.count)

        c1.close()
        c2.close()
    }

    @Test
    fun onUpgrade_fromVersion33_addsCollectionConfigWithoutChangingSmartRule() {
        db.close()
        db = SQLiteDatabase.create(null)
        db.execSQL(
            "CREATE TABLE favorites(" +
                "_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, " +
                "screen INTEGER, cellX INTEGER, cellY INTEGER, spanX INTEGER, spanY INTEGER, " +
                "itemType INTEGER, appWidgetId INTEGER NOT NULL DEFAULT -1, icon BLOB, " +
                "appWidgetProvider TEXT, modified INTEGER NOT NULL DEFAULT 0, " +
                "restored INTEGER NOT NULL DEFAULT 0, profileId INTEGER DEFAULT 0, " +
                "rank INTEGER NOT NULL DEFAULT 0, options INTEGER NOT NULL DEFAULT 0, " +
                "appWidgetSource INTEGER NOT NULL DEFAULT -1, smartRule TEXT)"
        )
        db.execSQL(
            "INSERT INTO favorites(_id, title, smartRule) VALUES(1, 'Work', '{\"category\":\"PRODUCTIVITY\"}')"
        )

        val dbHelper = DatabaseHelper(
            context,
            null,
            ToLongFunction { UserCache.INSTANCE.get(context).getSerialNumberForUser(it) },
        ) {}
        dbHelper.onUpgrade(db, 33, 34)

        assertTrue(hasFavoritesColumn(db, Favorites.COLLECTION_CONFIG))
        db.query(TABLE_NAME, arrayOf(Favorites.SMART_RULE), "_id=1", null, null, null, null).use {
            assertTrue(it.moveToFirst())
            assertEquals("{\"category\":\"PRODUCTIVITY\"}", it.getString(0))
        }
    }

    @Test
    fun downgrade_fromVersion34_to33_preservesSmartRuleAndExistingRows() {
        db.close()
        db = SQLiteDatabase.create(null)
        addTableToDb(db, 1, false)
        val values = ContentValues().apply {
            put(Favorites._ID, 7)
            put(Favorites.TITLE, "Games")
            put(Favorites.SMART_RULE, "{\"category\":\"GAME\"}")
            put(Favorites.COLLECTION_CONFIG, "{\"version\":1,\"columns\":4}")
        }
        db.insertOrThrow(TABLE_NAME, null, values)

        val schema = context.resources.openRawResource(com.android.launcher3.R.raw.downgrade_schema)
            .use(IOUtils::toByteArray)
        DbDowngradeHelper.parse(schema).onDowngrade(db, 34, 33)

        assertFalse(hasFavoritesColumn(db, Favorites.COLLECTION_CONFIG))
        assertTrue(hasFavoritesColumn(db, Favorites.SMART_RULE))
        db.query(TABLE_NAME, arrayOf(Favorites._ID, Favorites.SMART_RULE), "_id=7", null, null, null, null).use {
            assertTrue(it.moveToFirst())
            assertEquals(7, it.getInt(0))
            assertEquals("{\"category\":\"GAME\"}", it.getString(1))
        }
    }

    private fun hasFavoritesColumn(db: SQLiteDatabase, columnName: String): Boolean {
        db.query(TABLE_NAME, null, null, null, null, null, null).use { c ->
            return c.getColumnIndex(columnName) >= 0
        }
    }
}
