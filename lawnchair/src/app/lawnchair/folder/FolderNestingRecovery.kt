package app.lawnchair.folder

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.IntSparseArrayMap

/**
 * Repairs malformed nested rows without deleting or replacing their Favorites identities.
 *
 * Invalid direct children are moved to free desktop cells. Their own descendants remain attached,
 * so recovering a missing/cyclic parent never flattens a valid subtree.
 */
internal object FolderNestingRecovery {
    private const val TAG = "FolderNestingRecovery"

    internal data class Row(
        val id: Int,
        val itemType: Int,
        val container: Int,
        val screen: Int,
        val cellX: Int,
        val cellY: Int,
        val spanX: Int,
        val spanY: Int,
        val rank: Int,
    )

    internal data class Recovery(
        val id: Int,
        val oldContainer: Int,
        val screen: Int,
        val cellX: Int,
        val cellY: Int,
    )

    /**
     * Repairs the rows in [db] and brings [loadedItems] into line with them. Returns true when a
     * repaired item or parent is not among [loadedItems], so the model has to be loaded again.
     */
    fun recoverInvalidNesting(
        loadedItems: IntSparseArrayMap<ItemInfo>,
        db: SQLiteDatabase,
        gridX: Int,
        gridY: Int,
        folderColumns: Int = gridX,
        folderRows: Int = gridY,
    ): Boolean {
        val duplicateRankParents = findDuplicateRankParents(db)
        val recoveries = recoverInvalidRows(
            db,
            gridX,
            gridY,
            folderColumns = folderColumns,
            folderRows = folderRows,
        )
        var needsReload = duplicateRankParents.any { loadedItems[it] !is CollectionInfo }
        val parentsToNormalize = duplicateRankParents + recoveries.map { it.oldContainer }

        recoveries.forEach { recovery ->
            val item = loadedItems[recovery.id]
            if (item == null) {
                needsReload = true
            } else {
                (loadedItems[recovery.oldContainer] as? CollectionInfo)?.remove(item)
                item.container = Favorites.CONTAINER_DESKTOP
                item.screenId = recovery.screen
                item.cellX = recovery.cellX
                item.cellY = recovery.cellY
                item.rank = 0
            }
        }
        parentsToNormalize.distinct().forEach { parentId ->
            (loadedItems[parentId] as? CollectionInfo)?.normalizeRanks()
        }
        return needsReload
    }

    private fun findDuplicateRankParents(db: SQLiteDatabase): Set<Int> = db.query(
        Favorites.TABLE_NAME,
        arrayOf(Favorites.CONTAINER, Favorites.RANK),
        "${Favorites.CONTAINER}>=0",
        null,
        null,
        null,
        null,
    ).use { cursor ->
        val ranksByParent = mutableMapOf<Int, MutableSet<Int>>()
        val duplicateParents = mutableSetOf<Int>()
        while (cursor.moveToNext()) {
            val parentId = cursor.getInt(0)
            val rank = cursor.getInt(1)
            val ranks = ranksByParent.getOrPut(parentId) { mutableSetOf() }
            if (!ranks.add(rank)) duplicateParents.add(parentId)
        }
        duplicateParents
    }

    /** SQLite seam used by tests to inject failures after every repair write. */
    internal fun recoverInvalidRows(
        db: SQLiteDatabase,
        gridX: Int,
        gridY: Int,
        folderColumns: Int = gridX,
        folderRows: Int = gridY,
        afterWrite: (Int) -> Unit = {},
    ): List<Recovery> {
        val recoveries = mutableListOf<Recovery>()
        db.beginTransaction()
        try {
            val rows = readRows(db)
            val rowsById = rows.associateBy { it.id }
            val invalidIds = FolderNestingRules.invalidNestedIds(
                rows.map {
                    FolderNestingRules.FolderRow(
                        it.id,
                        it.itemType,
                        it.container,
                        it.cellX,
                        it.cellY,
                        it.spanX,
                        it.spanY,
                    )
                },
                folderColumns,
                folderRows,
            )
            val occupiedByScreen = mutableMapOf<Int, MutableSet<Pair<Int, Int>>>()
            rows.filter { it.container == Favorites.CONTAINER_DESKTOP && it.screen >= 0 }.forEach { row ->
                val occupied = occupiedByScreen.getOrPut(row.screen) { mutableSetOf() }
                addRect(occupied, row.cellX, row.cellY, row.spanX, row.spanY)
            }
            val screens = (occupiedByScreen.keys + 0).distinct().sorted()
            val affectedParents = mutableSetOf<Int>()
            rows.filter { it.container >= 0 }
                .groupBy { it.container }
                .filterValues { children -> children.map { it.rank }.distinct().size != children.size }
                .keys
                .forEach { affectedParents.add(it) }
            var writeCount = 0

            invalidIds.sorted().forEach { id ->
                val row = rowsById[id] ?: return@forEach
                val placement = screens.firstNotNullOfOrNull { screen ->
                    findFreeRect(
                        occupiedByScreen[screen].orEmpty(),
                        gridX,
                        gridY,
                        row.spanX,
                        row.spanY,
                    )?.let { screen to it }
                }
                if (placement == null) {
                    Log.w(TAG, "No free workspace rectangle to recover nested item $id")
                    return@forEach
                }

                val values = ContentValues().apply {
                    put(Favorites.CONTAINER, Favorites.CONTAINER_DESKTOP)
                    put(Favorites.SCREEN, placement.first)
                    put(Favorites.CELLX, placement.second.first)
                    put(Favorites.CELLY, placement.second.second)
                    put(Favorites.RANK, 0)
                    put(Favorites.MODIFIED, System.currentTimeMillis())
                }
                val updated = db.update(
                    Favorites.TABLE_NAME,
                    values,
                    "${Favorites._ID}=? AND ${Favorites.CONTAINER}=?",
                    arrayOf(row.id.toString(), row.container.toString()),
                )
                check(updated == 1) { "Expected one orphan recovery update for $id, got $updated" }
                recoveries.add(
                    Recovery(
                        id = id,
                        oldContainer = row.container,
                        screen = placement.first,
                        cellX = placement.second.first,
                        cellY = placement.second.second,
                    ),
                )
                writeCount++
                afterWrite(writeCount)
                affectedParents.add(row.container)
                addRect(
                    occupiedByScreen.getOrPut(placement.first) { mutableSetOf() },
                    placement.second.first,
                    placement.second.second,
                    row.spanX,
                    row.spanY,
                )
            }

            affectedParents.forEach { parentId ->
                compactChildRanks(db, parentId) {
                    writeCount++
                    afterWrite(writeCount)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return recoveries
    }

    private fun readRows(db: SQLiteDatabase): List<Row> = db.query(
        Favorites.TABLE_NAME,
        arrayOf(
            Favorites._ID,
            Favorites.ITEM_TYPE,
            Favorites.CONTAINER,
            Favorites.SCREEN,
            Favorites.CELLX,
            Favorites.CELLY,
            Favorites.SPANX,
            Favorites.SPANY,
            Favorites.RANK,
        ),
        null,
        null,
        null,
        null,
        null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    Row(
                        id = cursor.getInt(0),
                        itemType = cursor.getInt(1),
                        container = cursor.getInt(2),
                        screen = cursor.getInt(3),
                        cellX = cursor.getInt(4),
                        cellY = cursor.getInt(5),
                        spanX = cursor.getInt(6),
                        spanY = cursor.getInt(7),
                        rank = cursor.getInt(8),
                    ),
                )
            }
        }
    }

    private fun compactChildRanks(
        db: SQLiteDatabase,
        parentId: Int,
        afterWrite: (Int) -> Unit,
    ) {
        val children = db.query(
            Favorites.TABLE_NAME,
            arrayOf(Favorites._ID, Favorites.RANK),
            "${Favorites.CONTAINER}=?",
            arrayOf(parentId.toString()),
            null,
            null,
            "${Favorites.RANK} ASC, ${Favorites._ID} ASC",
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getInt(0) to cursor.getInt(1))
            }
        }

        var writes = 0
        children.forEachIndexed { index, (id, oldRank) ->
            if (oldRank != index) {
                val updated = db.update(
                    Favorites.TABLE_NAME,
                    ContentValues().apply {
                        put(Favorites.RANK, index)
                        put(Favorites.MODIFIED, System.currentTimeMillis())
                    },
                    "${Favorites._ID}=? AND ${Favorites.CONTAINER}=?",
                    arrayOf(id.toString(), parentId.toString()),
                )
                check(updated == 1) { "Expected one rank compaction update for $id, got $updated" }
                writes++
                afterWrite(writes)
            }
        }
    }

    private fun findFreeRect(
        occupied: Set<Pair<Int, Int>>,
        gridX: Int,
        gridY: Int,
        spanX: Int,
        spanY: Int,
    ): Pair<Int, Int>? {
        if (spanX <= 0 || spanY <= 0 || spanX > gridX || spanY > gridY) return null
        for (y in 0..(gridY - spanY)) {
            for (x in 0..(gridX - spanX)) {
                val free = (x until x + spanX).all { cellX ->
                    (y until y + spanY).all { cellY -> (cellX to cellY) !in occupied }
                }
                if (free) return x to y
            }
        }
        return null
    }

    private fun addRect(
        occupied: MutableSet<Pair<Int, Int>>,
        originX: Int,
        originY: Int,
        spanX: Int,
        spanY: Int,
    ) {
        for (x in originX until originX + spanX) {
            for (y in originY until originY + spanY) occupied.add(x to y)
        }
    }
}
