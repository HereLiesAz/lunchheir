package app.lawnchair.folder

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.IntSparseArrayMap
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderNestingRecoveryTest {

    @Test
    fun validDepthFourTree_isNotModified() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 1)
            insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_FOLDER, container = 2)
            insertRow(db, id = 4, itemType = Favorites.ITEM_TYPE_FOLDER, container = 3)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries).isEmpty()
            assertRow(db, 4, 3, 0, 0, 0)
        } finally {
            db.close()
        }
    }


    @Test
    fun validFolderSubtreeAndWidgetInsideArea_areNotRecovered() {
        val db = createDatabase()
        try {
            insertRow(
                db, id = 1, itemType = Favorites.ITEM_TYPE_GROUP,
                container = Favorites.CONTAINER_DESKTOP, spanX = 3, spanY = 2,
            )
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 1, rank = 0)
            insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 2)
            insertRow(
                db, id = 4, itemType = Favorites.ITEM_TYPE_APPWIDGET, container = 1,
                cellX = 1, spanX = 2, spanY = 2, rank = 1,
            )
            insertRow(
                db, id = 5, itemType = Favorites.ITEM_TYPE_CUSTOM_APPWIDGET, container = 2,
                spanX = 2, spanY = 2, rank = 1,
            )

            val recoveries = FolderNestingRecovery.recoverInvalidRows(
                db, 4, 4, folderColumns = 3, folderRows = 3,
            )

            assertThat(recoveries).isEmpty()
            assertRow(db, 2, 1, 0, 0, 0)
            assertRow(db, 3, 2, 0, 0, 0)
            assertRow(db, 4, 1, 0, 1, 0)
            assertRow(db, 5, 2, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun widgetWithUnsupportedNegativeContainerIsRecoveredToDesktop() {
        val db = createDatabase()
        try {
            insertRow(
                db, id = 2, itemType = Favorites.ITEM_TYPE_APPWIDGET,
                container = -102, spanX = 2, spanY = 1,
            )

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries.map { it.id }).containsExactly(2)
            assertRow(db, 2, Favorites.CONTAINER_DESKTOP, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun oversizedNativeFolderWidgetIsRecoveredToDesktopWithItsIdentityAndSpan() {
        val db = createDatabase()
        try {
            insertRow(
                db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER,
                container = Favorites.CONTAINER_DESKTOP,
            )
            insertRow(
                db, id = 2, itemType = Favorites.ITEM_TYPE_APPWIDGET, container = 1,
                spanX = 4, spanY = 1,
            )

            val recoveries = FolderNestingRecovery.recoverInvalidRows(
                db, 4, 4, folderColumns = 3, folderRows = 3,
            )

            assertThat(recoveries.map { it.id }).containsExactly(2)
            assertRow(db, 2, Favorites.CONTAINER_DESKTOP, 0, 0, 1)
            db.query(
                Favorites.TABLE_NAME,
                arrayOf(Favorites.SPANX, Favorites.SPANY),
                Favorites._ID + "=?",
                arrayOf("2"),
                null,
                null,
                null,
            ).use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(4)
                assertThat(cursor.getInt(1)).isEqualTo(1)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun widgetWiderThanAreaIsRecoveredToDesktopWithoutChangingId() {
        val db = createDatabase()
        try {
            insertRow(
                db, id = 1, itemType = Favorites.ITEM_TYPE_GROUP,
                container = Favorites.CONTAINER_DESKTOP, spanX = 2, spanY = 2,
            )
            insertRow(
                db, id = 2, itemType = Favorites.ITEM_TYPE_APPWIDGET, container = 1,
                spanX = 3, spanY = 1,
            )

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries.map { it.id }).containsExactly(2)
            assertRow(db, 2, Favorites.CONTAINER_DESKTOP, 0, 0, 2)
        } finally {
            db.close()
        }
    }

    @Test
    fun missingParentRecovery_movesRowToFreeDesktopCellAndPreservesId() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_APPLICATION, container = Favorites.CONTAINER_DESKTOP)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 999)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 2, 2)

            assertThat(recoveries.map { it.id }).containsExactly(2)
            assertRow(db, 2, Favorites.CONTAINER_DESKTOP, 0, 1, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun cycleRecovery_reparentsOneCycleRootAndKeepsDescendantLink() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = 2)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 1)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries.map { it.id }).containsExactly(1)
            assertRow(db, 1, Favorites.CONTAINER_DESKTOP, 0, 0, 0)
            assertRow(db, 2, 1, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun depthOverflowRecovery_movesDepthFiveFolderToDesktop() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 1)
            insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_FOLDER, container = 2)
            insertRow(db, id = 4, itemType = Favorites.ITEM_TYPE_FOLDER, container = 3)
            insertRow(db, id = 5, itemType = Favorites.ITEM_TYPE_FOLDER, container = 4)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries.map { it.id }).containsExactly(5)
            assertRow(db, 5, Favorites.CONTAINER_DESKTOP, 0, 1, 0)
            assertRow(db, 4, 3, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun unsupportedNestedCollection_movesToDesktopAndRetainsItsChildren() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
            insertRow(
                db,
                id = 2,
                itemType = Favorites.ITEM_TYPE_GROUP,
                container = 1,
                spanX = 2,
            )
            insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 2)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries.map { it.id }).containsExactly(2)
            assertRow(db, 2, Favorites.CONTAINER_DESKTOP, 0, 1, 0)
            assertRow(db, 3, 2, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun recoveryCompactsRemainingChildRanksInSameTransaction() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 1, rank = 0)
            insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 1, rank = 5)
            insertRow(db, id = 4, itemType = Favorites.ITEM_TYPE_GROUP, container = 1, rank = 7)

            FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertRank(db, 2, 0)
            assertRank(db, 3, 1)
            assertRow(db, 4, Favorites.CONTAINER_DESKTOP, 0, 1, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun loadedOrphan_isReparentedInMemoryWithoutAnotherLoad() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = 999)
            val folder = FolderInfo().apply {
                id = 1
                container = 999
            }
            val loadedItems = IntSparseArrayMap<ItemInfo>().apply { put(folder.id, folder) }

            val needsReload = FolderNestingRecovery.recoverInvalidNesting(loadedItems, db, 2, 2)

            assertThat(needsReload).isFalse()
            assertThat(folder.container).isEqualTo(Favorites.CONTAINER_DESKTOP)
            assertThat(folder.screenId).isEqualTo(0)
            assertThat(folder.cellX).isEqualTo(0)
            assertThat(folder.cellY).isEqualTo(0)
        } finally {
            db.close()
        }
    }

    @Test
    fun loadedCycleRecovery_removesOnlyTheBrokenParentReference() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = 2)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 1)
            val first = FolderInfo().apply {
                id = 1
                container = 2
            }
            val second = FolderInfo().apply {
                id = 2
                container = 1
            }
            first.add(second)
            second.add(first)
            val loadedItems = IntSparseArrayMap<ItemInfo>().apply {
                put(first.id, first)
                put(second.id, second)
            }

            val needsReload = FolderNestingRecovery.recoverInvalidNesting(loadedItems, db, 3, 3)

            assertThat(needsReload).isFalse()
            assertThat(first.container).isEqualTo(Favorites.CONTAINER_DESKTOP)
            assertThat(first.getContents().map { it.id }).containsExactly(2)
            assertThat(second.getContents()).isEmpty()
        } finally {
            db.close()
        }
    }

    @Test
    fun unmaterializedOrphan_requestsFollowUpLoad() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_GROUP, container = 999)
            val loadedItems = IntSparseArrayMap<ItemInfo>()

            val needsReload = FolderNestingRecovery.recoverInvalidNesting(loadedItems, db, 2, 2)

            assertThat(needsReload).isTrue()
            assertRow(db, 1, Favorites.CONTAINER_DESKTOP, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun duplicateRanks_areCompactedEvenWithoutAnOrphan() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 1, rank = 0)
            insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 1, rank = 0)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 4, 4)

            assertThat(recoveries).isEmpty()
            assertRank(db, 2, 0)
            assertRank(db, 3, 1)
        } finally {
            db.close()
        }
    }

    @Test
    fun noFreeDesktopRectangle_leavesOrphanRowUntouched() {
        val db = createDatabase()
        try {
            insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
            insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_FOLDER, container = 999)

            val recoveries = FolderNestingRecovery.recoverInvalidRows(db, 1, 1)

            assertThat(recoveries).isEmpty()
            assertRow(db, 2, 999, 0, 0, 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun failureAfterEachRecoveryWrite_rollsBackAllRowsAndRanks() {
        for (failureAfter in 1..2) {
            val db = createDatabase()
            try {
                insertRow(db, id = 1, itemType = Favorites.ITEM_TYPE_FOLDER, container = Favorites.CONTAINER_DESKTOP)
                insertRow(db, id = 2, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 1, rank = 0)
                insertRow(db, id = 3, itemType = Favorites.ITEM_TYPE_APPLICATION, container = 1, rank = 5)
                insertRow(db, id = 4, itemType = Favorites.ITEM_TYPE_GROUP, container = 1, rank = 7)

                var thrown = false
                try {
                    FolderNestingRecovery.recoverInvalidRows(db, 4, 4) { write ->
                        if (write == failureAfter) error("injected recovery failure $write")
                    }
                } catch (_: IllegalStateException) {
                    thrown = true
                }

                assertThat(thrown).isTrue()
                assertRow(db, 4, 1, 0, 0, 0)
                assertRank(db, 2, 0)
                assertRank(db, 3, 5)
            } finally {
                db.close()
            }
        }
    }

    private fun createDatabase(): SQLiteDatabase =
        SQLiteDatabase.create(null).also { Favorites.addTableToDb(it, 1, false) }

    private fun insertRow(
        db: SQLiteDatabase,
        id: Int,
        itemType: Int,
        container: Int,
        screen: Int = 0,
        cellX: Int = 0,
        cellY: Int = 0,
        spanX: Int = 1,
        spanY: Int = 1,
        rank: Int = 0,
    ) {
        db.insertOrThrow(
            Favorites.TABLE_NAME,
            null,
            ContentValues().apply {
                put(Favorites._ID, id)
                put(Favorites.ITEM_TYPE, itemType)
                put(Favorites.CONTAINER, container)
                put(Favorites.SCREEN, screen)
                put(Favorites.CELLX, cellX)
                put(Favorites.CELLY, cellY)
                put(Favorites.SPANX, spanX)
                put(Favorites.SPANY, spanY)
                put(Favorites.PROFILE_ID, 1)
                put(Favorites.RANK, rank)
                put(Favorites.TITLE, "Item $id")
            },
        )
    }

    private fun assertRow(
        db: SQLiteDatabase,
        id: Int,
        expectedContainer: Int,
        expectedScreen: Int,
        expectedCellX: Int,
        expectedCellY: Int,
    ) {
        db.query(
            Favorites.TABLE_NAME,
            arrayOf(
                Favorites.CONTAINER,
                Favorites.SCREEN,
                Favorites.CELLX,
                Favorites.CELLY,
            ),
            Favorites._ID + "=?",
            arrayOf(id.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(expectedContainer)
            assertThat(cursor.getInt(1)).isEqualTo(expectedScreen)
            assertThat(cursor.getInt(2)).isEqualTo(expectedCellX)
            assertThat(cursor.getInt(3)).isEqualTo(expectedCellY)
        }
    }

    private fun assertRank(db: SQLiteDatabase, id: Int, expectedRank: Int) {
        db.query(
            Favorites.TABLE_NAME,
            arrayOf(Favorites.RANK),
            Favorites._ID + "=?",
            arrayOf(id.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(expectedRank)
        }
    }
}
