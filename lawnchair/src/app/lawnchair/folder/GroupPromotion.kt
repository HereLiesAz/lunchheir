package app.lawnchair.folder

import android.content.ContentValues
import android.content.Context
import android.util.Log
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.provider.LauncherDbUtils
import com.android.launcher3.util.ContentWriter

/** Turns a folder on the home screen into a group: the same apps, drawn inline instead of hidden. */
object GroupPromotion {
    private const val TAG = "GroupPromotion"

    /**
     * Replaces [folder] with a group at its cell, keeping its title, smart rule, and every child.
     *
     * Promotion is refused when the folder contains a child type that GroupInfo cannot represent,
     * or when the workspace has no contiguous space for every child. In particular, do not use
     * FolderInfo.getAppContents() here: it flattens app pairs and omits nested folders, which would
     * silently destroy collection structure when the source folder is deleted.
     *
     * The database replacement is one SQLite transaction. The in-memory model is reloaded only
     * after the transaction commits, so a failed insert, child move, or folder delete leaves the
     * original folder and all of its children intact.
     *
     * Does nothing for a folder that is not on a home-screen page (hotseat, nested), or when a
     * lossless representation cannot be placed.
     */
    @JvmStatic
    fun promote(context: Context, folder: FolderInfo) {
        if (folder.container != Favorites.CONTAINER_DESKTOP) return
        val app = LauncherAppState.getInstance(context)
        val idp = app.invariantDeviceProfile
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val contents = folder.getContents().toList()
            // GroupInfo currently supports WorkspaceItemInfo children only. Reject unsupported
            // types rather than flattening or dropping them during conversion.
            if (contents.any { it !is WorkspaceItemInfo }) return@enqueueModelUpdateTask
            val apps = contents.filterIsInstance<WorkspaceItemInfo>()

            val occupied = mutableSetOf<Pair<Int, Int>>()
            synchronized(dataModel) {
                dataModel.itemsIdMap.forEach { item: ItemInfo ->
                    if (item.container == Favorites.CONTAINER_DESKTOP &&
                        item.screenId == folder.screenId && item.id != folder.id
                    ) {
                        for (x in item.cellX until item.cellX + item.spanX) {
                            for (y in item.cellY until item.cellY + item.spanY) {
                                occupied.add(x to y)
                            }
                        }
                    }
                }
            }
            val span = GroupPlacement.fit(
                occupied,
                folder.cellX,
                folder.cellY,
                idp.numColumns,
                idp.numRows,
                apps.size.coerceAtLeast(1),
            )

            // GroupView can only display children inside the group's span. Never move children
            // into cells that the view will hide.
            if (span.cells < apps.size) return@enqueueModelUpdateTask

            val group = GroupInfo().apply {
                title = folder.title
                smartRule = folder.smartRule
                rank = folder.rank
                spanX = span.x
                spanY = span.y
                container = Favorites.CONTAINER_DESKTOP
                screenId = folder.screenId
                cellX = folder.cellX
                cellY = folder.cellY
            }

            val db = app.model.modelDbController
            try {
                group.id = db.generateNewItemId()
                db.newTransaction().use { transaction ->
                    val groupValues = ContentWriter(context).also { group.onAddToDatabase(it) }
                        .put(Favorites._ID, group.id)
                        .getValues(context)
                    check(db.insert(groupValues) >= 0) {
                        "Failed to insert replacement group"
                    }

                    apps.forEachIndexed { index, item ->
                        val values = ContentValues().apply {
                            put(Favorites.CONTAINER, group.id)
                            put(Favorites.SCREEN, 0)
                            put(Favorites.CELLX, index % span.x)
                            put(Favorites.CELLY, index / span.x)
                            put(Favorites.RANK, index)
                        }
                        check(db.update(values, LauncherDbUtils.itemIdMatch(item.id), null) == 1) {
                            "Failed to move child ${item.id} into replacement group"
                        }
                    }

                    check(db.delete(LauncherDbUtils.itemIdMatch(folder.id), null) == 1) {
                        "Failed to delete replaced folder ${folder.id}"
                    }
                    transaction.commit()
                }
            } catch (error: Exception) {
                Log.e(TAG, "Folder-to-group promotion rolled back for folder ${folder.id}", error)
                return@enqueueModelUpdateTask
            }

            app.model.forceReload()
        }
    }
}
