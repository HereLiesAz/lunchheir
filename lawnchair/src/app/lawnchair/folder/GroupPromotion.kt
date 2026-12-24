package app.lawnchair.folder

import android.content.Context
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo

/** Turns a folder on the home screen into a group: the same apps, drawn inline instead of hidden. */
object GroupPromotion {

    /**
     * Replaces [folder] with a group at its cell, keeping its title, smart rule, and every child.
     *
     * Promotion is deliberately refused when the folder contains a child type that GroupInfo
     * cannot represent, or when the workspace has no contiguous space for every child. In
     * particular, do not use FolderInfo.getAppContents() here: it flattens app pairs and omits
     * nested folders, which would silently destroy collection structure when the source folder
     * is deleted.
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
            // GroupInfo currently supports WorkspaceItemInfo children only. Reject unsupported
            // types rather than flattening or dropping them during conversion.
            val contents = folder.getContents().toList()
            if (contents.any { it !is WorkspaceItemInfo }) return@enqueueModelUpdateTask
            val apps = contents.filterIsInstance<WorkspaceItemInfo>()

            val occupied = mutableSetOf<Pair<Int, Int>>()
            synchronized(dataModel) {
                dataModel.itemsIdMap.forEach { item: ItemInfo ->
                    if (item.container == Favorites.CONTAINER_DESKTOP && item.screenId == folder.screenId && item.id != folder.id) {
                        for (x in item.cellX until item.cellX + item.spanX) {
                            for (y in item.cellY until item.cellY + item.spanY) occupied.add(x to y)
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
                spanX = span.x
                spanY = span.y
            }
            val writer = app.model.getWriter(false, null, null)
            writer.addItemToDatabase(group, Favorites.CONTAINER_DESKTOP, folder.screenId, folder.cellX, folder.cellY)
            apps.forEachIndexed { index, item ->
                item.rank = index
                writer.moveItemInDatabase(item, group.id, 0, index % span.x, index / span.x)
            }
            writer.deleteItemFromDatabase(folder, "promoted to a group")
            app.model.forceReload()
        }
    }
}
