package app.lawnchair.folder

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.lawnchair.folder.GroupPromotion.PlanResult
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.R
import com.android.launcher3.Workspace
import com.android.launcher3.folder.FolderGridOrganizer
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.provider.LauncherDbUtils.SQLiteTransaction

/**
 * Performs reversible Folder/Area presentation changes without replacing the Favorites parent row
 * or reparenting child rows. All database writes are one transaction on MODEL_EXECUTOR.
 */
object CollectionConversion {
    private const val TAG = "CollectionConversion"

    internal data class ParentSnapshot(
        val id: Int,
        val itemType: Int,
        val container: Int,
        val screen: Int,
        val cellX: Int,
        val cellY: Int,
        val spanX: Int,
        val spanY: Int,
        val title: String?,
        val smartRule: String?,
        val collectionConfig: String?,
        val options: Int,
        val profileId: Long,
        val rank: Int,
    )

    internal data class ChildSnapshot(
        val id: Int,
        val itemType: Int,
        val profileId: Long,
        val rank: Int,
        val screen: Int,
        val cellX: Int,
        val cellY: Int,
        val newRank: Int,
        val newCellX: Int,
        val newCellY: Int,
    )

    internal data class Plan(
        val parent: ParentSnapshot,
        val targetItemType: Int,
        val targetSpanX: Int,
        val targetSpanY: Int,
        val targetConfig: String,
        val children: List<ChildSnapshot>,
        val targetCellX: Int = parent.cellX,
        val targetCellY: Int = parent.cellY,
    )

    /** Converts an existing desktop Folder to an Area, preserving its parent and child IDs. */
    @JvmStatic
    fun toArea(context: Context, folderId: Int) {
        val app = LauncherAppState.getInstance(context)
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val folder = synchronized(dataModel) {
                dataModel.itemsIdMap[folderId] as? FolderInfo
            } ?: return@enqueueModelUpdateTask
            if (folder.itemType != Favorites.ITEM_TYPE_FOLDER) return@enqueueModelUpdateTask
            if (folder.container != Favorites.CONTAINER_DESKTOP) {
                notifyUser(context, R.string.group_conversion_invalid_placement)
                return@enqueueModelUpdateTask
            }

            if (folder.getContents().any { !GroupPromotion.isAreaChild(it) }) {
                notifyUser(context, R.string.group_conversion_unsupported)
                return@enqueueModelUpdateTask
            }

            try {
                val db = app.model.modelDbController.db
                val snapshot = snapshot(context, db, folder) ?: run {
                    notifyUser(context, R.string.group_conversion_stale)
                    return@enqueueModelUpdateTask
                }
                val occupied = occupiedCells(dataModel, folder) +
                    smartspaceCells(context, app.invariantDeviceProfile, folder.screenId)
                val basePlan = GroupPromotion.createPlan(
                    folder,
                    occupied,
                    app.invariantDeviceProfile.numColumns,
                    app.invariantDeviceProfile.numRows,
                    app.invariantDeviceProfile.numFolderColumns[InvariantDeviceProfile.INDEX_DEFAULT],
                    app.invariantDeviceProfile.numFolderRows[InvariantDeviceProfile.INDEX_DEFAULT],
                )
                if (basePlan !is PlanResult.Ready) {
                    val message = when (basePlan) {
                        PlanResult.UnsupportedChild -> R.string.group_conversion_unsupported
                        PlanResult.InvalidPlacement -> R.string.group_conversion_invalid_placement
                        PlanResult.NoRoom -> R.string.group_conversion_no_room
                        is PlanResult.Ready -> return@enqueueModelUpdateTask
                    }
                    notifyUser(context, message)
                    return@enqueueModelUpdateTask
                }

                val config = CollectionConfigEnvelope.decode(
                    folder.collectionConfigJson,
                    CollectionInfo.PresentationMode.FOLDER,
                )
                val saved = savedAreaSpanIfAvailable(
                    config,
                    occupied,
                    folder.cellX,
                    folder.cellY,
                    app.invariantDeviceProfile.numColumns,
                    app.invariantDeviceProfile.numRows,
                )?.takeIf {
                    val min = GroupPromotion.minSpan(folder.getContents())
                    it.cells > 1 && it.x >= min.x && it.y >= min.y
                }
                val span = saved ?: basePlan.placement.span
                val targetConfig = config.copy(areaSpanX = span.x, areaSpanY = span.y).encode()
                val plan = Plan(
                    parent = snapshot.first,
                    targetItemType = Favorites.ITEM_TYPE_GROUP,
                    targetSpanX = span.x,
                    targetSpanY = span.y,
                    targetConfig = targetConfig,
                    targetCellX = if (saved == null) basePlan.placement.cellX else folder.cellX,
                    targetCellY = if (saved == null) basePlan.placement.cellY else folder.cellY,
                    children = snapshot.second.mapIndexed { index, child ->
                        child.copy(
                            newRank = index,
                            newCellX = index % span.x,
                            newCellY = index / span.x,
                        )
                    },
                )
                applyPlan(db, plan)
                app.model.forceReload()
            } catch (error: IllegalArgumentException) {
                Log.e(TAG, "Unsupported Folder configuration for $folderId", error)
                notifyUser(context, R.string.group_conversion_config_unsupported)
            } catch (error: Exception) {
                Log.e(TAG, "Folder-to-Area conversion failed for $folderId", error)
                notifyUser(context, R.string.group_conversion_failed)
            }
        }
    }

    /** Converts an existing desktop Area back into a normal Folder, preserving all row IDs. */
    @JvmStatic
    fun toFolder(context: Context, groupId: Int) {
        val app = LauncherAppState.getInstance(context)
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val group = synchronized(dataModel) {
                dataModel.itemsIdMap[groupId] as? GroupInfo
            } ?: return@enqueueModelUpdateTask
            if (group.itemType != Favorites.ITEM_TYPE_GROUP) return@enqueueModelUpdateTask
            if (group.container != Favorites.CONTAINER_DESKTOP) {
                notifyUser(context, R.string.group_conversion_invalid_placement)
                return@enqueueModelUpdateTask
            }

            if (group.getContents().any { !GroupPromotion.isAreaChild(it) }) {
                notifyUser(context, R.string.group_conversion_unsupported)
                return@enqueueModelUpdateTask
            }

            try {
                val db = app.model.modelDbController.db
                val snapshot = snapshot(context, db, group) ?: run {
                    notifyUser(context, R.string.group_conversion_stale)
                    return@enqueueModelUpdateTask
                }
                val config = CollectionConfigEnvelope.decode(
                    group.collectionConfigJson,
                    CollectionInfo.PresentationMode.AREA,
                ).copy(areaSpanX = group.spanX, areaSpanY = group.spanY)

                val profile = app.invariantDeviceProfile.supportedProfiles.firstOrNull()
                    ?: run {
                        notifyUser(context, R.string.group_conversion_failed)
                        return@enqueueModelUpdateTask
                    }
                val organizer = FolderGridOrganizer.createFolderGridOrganizer(profile)
                    .setContentSize(snapshot.second.size)
                val targetConfig = config.encode()
                val plan = Plan(
                    parent = snapshot.first,
                    targetItemType = Favorites.ITEM_TYPE_FOLDER,
                    targetSpanX = 1,
                    targetSpanY = 1,
                    targetConfig = targetConfig,
                    children = snapshot.second.mapIndexed { index, child ->
                        val position = organizer.getPosForRank(index)
                        child.copy(
                            newRank = index,
                            newCellX = position.x,
                            newCellY = position.y,
                        )
                    },
                )
                applyPlan(db, plan)
                app.model.forceReload()
            } catch (error: IllegalArgumentException) {
                Log.e(TAG, "Unsupported Area configuration for $groupId", error)
                notifyUser(context, R.string.group_conversion_config_unsupported)
            } catch (error: Exception) {
                Log.e(TAG, "Area-to-Folder conversion failed for $groupId", error)
                notifyUser(context, R.string.group_conversion_failed)
            }
        }
    }

    /**
     * Applies an immutable plan to an SQLite database. The callback is an internal test seam for
     * injecting failures after each write; throwing from it must roll back the entire transaction.
     */
    internal fun hasUniqueChildIds(ids: List<Int>): Boolean = ids.distinct().size == ids.size

    internal fun applyPlan(
        db: SQLiteDatabase,
        plan: Plan,
        afterWrite: (Int) -> Unit = {},
    ) {
        SQLiteTransaction(db).use { transaction ->
            revalidate(db, plan)

            val now = System.currentTimeMillis()
            val parentValues = ContentValues().apply {
                put(Favorites.ITEM_TYPE, plan.targetItemType)
                put(Favorites.CELLX, plan.targetCellX)
                put(Favorites.CELLY, plan.targetCellY)
                put(Favorites.SPANX, plan.targetSpanX)
                put(Favorites.SPANY, plan.targetSpanY)
                put(Favorites.COLLECTION_CONFIG, plan.targetConfig)
                put(Favorites.MODIFIED, now)
            }
            val parentUpdated = db.update(
                Favorites.TABLE_NAME,
                parentValues,
                "${Favorites._ID}=? AND ${Favorites.ITEM_TYPE}=?",
                arrayOf(plan.parent.id.toString(), plan.parent.itemType.toString()),
            )
            check(parentUpdated == 1) { "Expected one parent update, got $parentUpdated" }
            afterWrite(0)

            plan.children.forEachIndexed { index, child ->
                val childValues = ContentValues().apply {
                    put(Favorites.RANK, child.newRank)
                    put(Favorites.CELLX, child.newCellX)
                    put(Favorites.CELLY, child.newCellY)
                    put(Favorites.SCREEN, 0)
                    put(Favorites.MODIFIED, now)
                }
                val childUpdated = db.update(
                    Favorites.TABLE_NAME,
                    childValues,
                    "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND " +
                        "${Favorites.ITEM_TYPE}=? AND ${Favorites.PROFILE_ID}=? AND ${Favorites.RANK}=?",
                    arrayOf(
                        child.id.toString(),
                        plan.parent.id.toString(),
                        child.itemType.toString(),
                        child.profileId.toString(),
                        child.rank.toString(),
                    ),
                )
                check(childUpdated == 1) {
                    "Expected one child update for ${child.id}, got $childUpdated"
                }
                afterWrite(index + 1)
            }

            verifyTargetState(db, plan)
            transaction.commit()
        }
    }

    private fun snapshot(
        context: Context,
        db: SQLiteDatabase,
        collection: CollectionInfo,
    ): Pair<ParentSnapshot, List<ChildSnapshot>>? {
        val parent = readParent(db, collection.id) ?: return null
        val expectedMode = when (collection) {
            is FolderInfo -> Favorites.ITEM_TYPE_FOLDER
            is GroupInfo -> Favorites.ITEM_TYPE_GROUP
            else -> return null
        }
        if (parent.itemType != expectedMode ||
            parent.container != Favorites.CONTAINER_DESKTOP ||
            parent.screen != collection.screenId ||
            parent.cellX != collection.cellX ||
            parent.cellY != collection.cellY ||
            parent.spanX != collection.spanX ||
            parent.spanY != collection.spanY ||
            parent.title.orEmpty() != collection.title?.toString().orEmpty() ||
            parent.smartRule != collection.smartRule ||
            parent.collectionConfig != collection.collectionConfigJson ||
            parent.rank != collection.rank ||
            parent.profileId != UserCache.INSTANCE.get(context).getSerialNumberForUser(collection.user)
        ) {
            return null
        }
        if (collection is FolderInfo && parent.options != collection.options) return null

        val modelChildren = collection.getContents()
        if (!hasUniqueChildIds(modelChildren.map { it.id })) return null
        if (!modelChildren.all(GroupPromotion::isAreaChild)) return null

        val userCache = UserCache.INSTANCE.get(context)
        val children = matchChildren(
            modelChildren.map {
                ModelChild(it.id, it.itemType, userCache.getSerialNumberForUser(it.user))
            },
            readChildren(db, collection.id),
        ) ?: return null
        return parent to children
    }

    internal data class ModelChild(val id: Int, val itemType: Int, val profileId: Long)

    /**
     * Returns the persisted rows in the model's canonical order, or null if the two disagree on
     * membership or identity. Ranks and cells are deliberately not compared: the loader sorts and
     * renumbers collection contents in memory without writing them back, and conversion rewrites
     * both anyway.
     */
    internal fun matchChildren(
        model: List<ModelChild>,
        rows: List<ChildSnapshot>,
    ): List<ChildSnapshot>? {
        if (model.size != rows.size) return null
        val byId = rows.associateBy { it.id }
        return model.map { child ->
            byId[child.id]?.takeIf {
                it.itemType == child.itemType && it.profileId == child.profileId
            } ?: return null
        }
    }

    private fun readParent(db: SQLiteDatabase, id: Int): ParentSnapshot? = db.query(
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
            Favorites.TITLE,
            Favorites.SMART_RULE,
            Favorites.COLLECTION_CONFIG,
            Favorites.OPTIONS,
            Favorites.PROFILE_ID,
            Favorites.RANK,
        ),
        "${Favorites._ID}=?",
        arrayOf(id.toString()),
        null,
        null,
        null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) return null
        ParentSnapshot(
            id = cursor.getInt(0),
            itemType = cursor.getInt(1),
            container = cursor.getInt(2),
            screen = cursor.getInt(3),
            cellX = cursor.getInt(4),
            cellY = cursor.getInt(5),
            spanX = cursor.getInt(6),
            spanY = cursor.getInt(7),
            title = cursor.getString(8),
            smartRule = cursor.getString(9),
            collectionConfig = cursor.getString(10),
            options = cursor.getInt(11),
            profileId = cursor.getLong(12),
            rank = cursor.getInt(13),
        )
    }

    private fun readChildren(db: SQLiteDatabase, parentId: Int): List<ChildSnapshot> = db.query(
        Favorites.TABLE_NAME,
        arrayOf(
            Favorites._ID,
            Favorites.ITEM_TYPE,
            Favorites.PROFILE_ID,
            Favorites.RANK,
            Favorites.SCREEN,
            Favorites.CELLX,
            Favorites.CELLY,
        ),
        "${Favorites.CONTAINER}=?",
        arrayOf(parentId.toString()),
        null,
        null,
        "${Favorites.RANK} ASC, ${Favorites._ID} ASC",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    ChildSnapshot(
                        id = cursor.getInt(0),
                        itemType = cursor.getInt(1),
                        profileId = cursor.getLong(2),
                        rank = cursor.getInt(3),
                        screen = cursor.getInt(4),
                        cellX = cursor.getInt(5),
                        cellY = cursor.getInt(6),
                        newRank = cursor.getInt(3),
                        newCellX = cursor.getInt(5),
                        newCellY = cursor.getInt(6),
                    ),
                )
            }
        }
    }

    private fun revalidate(db: SQLiteDatabase, plan: Plan) {
        check(readParent(db, plan.parent.id) == plan.parent) { "Collection parent changed after preflight" }
        val currentChildren = readChildren(db, plan.parent.id)
        val currentById = currentChildren.associateBy { it.id }
        check(currentChildren.size == plan.children.size) { "Collection children changed after preflight" }
        plan.children.forEach { planned ->
            val current = currentById[planned.id]
            check(
                current != null &&
                    current.itemType == planned.itemType &&
                    current.profileId == planned.profileId &&
                    current.rank == planned.rank &&
                    current.screen == planned.screen &&
                    current.cellX == planned.cellX &&
                    current.cellY == planned.cellY,
            ) { "Collection child ${planned.id} changed after preflight" }
        }
    }

    private fun verifyTargetState(db: SQLiteDatabase, plan: Plan) {
        val parent = readParent(db, plan.parent.id)
            ?: error("Converted collection parent disappeared")
        check(parent.id == plan.parent.id && parent.itemType == plan.targetItemType) {
            "Converted collection has the wrong identity or item type"
        }
        check(
            parent.container == plan.parent.container &&
                parent.screen == plan.parent.screen &&
                parent.cellX == plan.targetCellX &&
                parent.cellY == plan.targetCellY,
        ) { "Converted collection is in the wrong place" }
        check(parent.spanX == plan.targetSpanX && parent.spanY == plan.targetSpanY) {
            "Converted collection has the wrong workspace span"
        }
        check(
            parent.title == plan.parent.title &&
                parent.smartRule == plan.parent.smartRule &&
                parent.options == plan.parent.options &&
                parent.profileId == plan.parent.profileId &&
                parent.rank == plan.parent.rank,
        ) { "Converted collection lost parent metadata" }
        check(parent.collectionConfig == plan.targetConfig) { "Converted collection config was not saved" }

        val children = readChildren(db, plan.parent.id)
        check(children.size == plan.children.size) { "Converted collection child count changed" }
        plan.children.forEachIndexed { index, expected ->
            val actual = children[index]
            check(
                actual.id == expected.id &&
                    actual.itemType == expected.itemType &&
                    actual.profileId == expected.profileId &&
                    actual.rank == expected.newRank &&
                    actual.screen == 0 &&
                    actual.cellX == expected.newCellX &&
                    actual.cellY == expected.newCellY,
            ) { "Converted collection child ${expected.id} failed post-write verification" }
        }
    }

    private fun occupiedCells(dataModel: BgDataModel, source: CollectionInfo): Set<Pair<Int, Int>> {
        val occupied = mutableSetOf<Pair<Int, Int>>()
        synchronized(dataModel) {
            dataModel.itemsIdMap.forEach { item: ItemInfo ->
                if (item.container == Favorites.CONTAINER_DESKTOP &&
                    item.screenId == source.screenId &&
                    item.id != source.id
                ) {
                    for (x in item.cellX until item.cellX + item.spanX) {
                        for (y in item.cellY until item.cellY + item.spanY) {
                            occupied.add(x to y)
                        }
                    }
                }
            }
        }
        return occupied
    }

    /** The cells of the first page that At a Glance holds. */
    private fun smartspaceCells(
        context: Context,
        idp: InvariantDeviceProfile,
        screenId: Int,
    ): Set<Pair<Int, Int>> {
        val preferences = PreferenceManager2.getInstance(context)
        val reserved = screenId == Workspace.FIRST_SCREEN_ID &&
            preferences.enableSmartspace.firstCached() &&
            !preferences.allowWidgetOverlap.firstCached()
        if (!reserved) return emptySet()
        return (0 until idp.numSearchContainerColumns).mapTo(mutableSetOf()) { it to 0 }
    }

    private fun notifyUser(context: Context, message: Int) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun savedAreaSpanIfAvailable(
        config: CollectionConfigEnvelope,
        occupied: Set<Pair<Int, Int>>,
        originX: Int,
        originY: Int,
        gridX: Int,
        gridY: Int,
    ): GroupPlacement.Span? {
        val width = config.areaSpanX ?: return null
        val height = config.areaSpanY ?: return null
        if (width <= 0 || height <= 0) return null
        if (originX + width > gridX || originY + height > gridY) return null
        val available = (originX until originX + width).all { x ->
            (originY until originY + height).all { y ->
                (x == originX && y == originY) || (x to y) !in occupied
            }
        }
        return if (available) GroupPlacement.Span(width, height) else null
    }
}
