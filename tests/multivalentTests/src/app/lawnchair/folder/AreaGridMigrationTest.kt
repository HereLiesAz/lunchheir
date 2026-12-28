package com.android.launcher3.model

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.filters.SmallTest
import com.android.launcher3.LauncherSettings.Favorites
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner

/** A grid change must not lose an Area or anything inside it. */
@SmallTest
@RunWith(RobolectricTestRunner::class)
class AreaGridMigrationTest {

    @Test
    fun anAreaBecomesAFolderAndKeepsItsContents() {
        SQLiteDatabase.create(null).use { db ->
            db.createTable(Favorites.TABLE_NAME)
            db.row(1, Favorites.ITEM_TYPE_GROUP, Favorites.CONTAINER_DESKTOP, span = 4)
            db.row(2, Favorites.ITEM_TYPE_APPLICATION, 1)

            GridSizeMigrationDBController.areasToFolders(db, Favorites.TABLE_NAME)

            assertThat(db.rows(Favorites.TABLE_NAME))
                .containsExactly(
                    listOf(1, Favorites.ITEM_TYPE_FOLDER, Favorites.CONTAINER_DESKTOP, 1),
                    listOf(2, Favorites.ITEM_TYPE_APPLICATION, 1, 1),
                )
        }
    }

    @Test
    fun aNestedFoldersContentsAreCopied() {
        SQLiteDatabase.create(null).use { db ->
            db.createTable("source")
            db.createTable("target")
            db.row(1, Favorites.ITEM_TYPE_FOLDER, Favorites.CONTAINER_DESKTOP, table = "source")
            db.row(2, Favorites.ITEM_TYPE_FOLDER, 1, table = "source")
            db.row(3, Favorites.ITEM_TYPE_APPLICATION, 2, table = "source")
            var nextId = 10
            val helper = mock<DatabaseHelper> {
                on { writableDatabase } doReturn db
                on { generateNewItemId() } doAnswer { nextId++ }
            }
            val entry = DbEntry().apply {
                id = 1
                itemType = Favorites.ITEM_TYPE_FOLDER
                container = Favorites.CONTAINER_DESKTOP
            }

            GridSizeMigrationDBController.insertEntryInDb(helper, entry, "source", "target", emptyList())

            assertThat(db.rows("target").map { it[0] to it[2] })
                .containsExactly(10 to Favorites.CONTAINER_DESKTOP, 11 to 10, 12 to 11)
        }
    }

    private fun SQLiteDatabase.createTable(name: String) = execSQL(
        "CREATE TABLE $name (_id INTEGER PRIMARY KEY, itemType INTEGER, container INTEGER, " +
            "screen INTEGER, cellX INTEGER, cellY INTEGER, spanX INTEGER, spanY INTEGER)",
    )

    private fun SQLiteDatabase.row(
        id: Int,
        itemType: Int,
        container: Int,
        span: Int = 1,
        table: String = Favorites.TABLE_NAME,
    ) {
        insertOrThrow(
            table,
            null,
            ContentValues().apply {
                put(Favorites._ID, id)
                put(Favorites.ITEM_TYPE, itemType)
                put(Favorites.CONTAINER, container)
                put(Favorites.SPANX, span)
                put(Favorites.SPANY, span)
            },
        )
    }

    /** id, itemType, container, spanX */
    private fun SQLiteDatabase.rows(table: String): List<List<Int>> = query(
        table,
        arrayOf(Favorites._ID, Favorites.ITEM_TYPE, Favorites.CONTAINER, Favorites.SPANX),
        null,
        null,
        null,
        null,
        Favorites._ID,
    ).use { c -> buildList { while (c.moveToNext()) add(List(4) { c.getInt(it) }) } }
}
