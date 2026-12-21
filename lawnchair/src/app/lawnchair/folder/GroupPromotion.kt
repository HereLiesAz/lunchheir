package app.lawnchair.folder

import android.content.Context
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo

/** Turns a folder on the home screen into a group: the same apps, drawn inline instead of hidden. */
object GroupPromotion {

    /**
     * Replaces [folder] with a group at its cell, as large as the free cells around it allow for its
     * apps, keeping its title and smart rule, then reloads the home screen. Does nothing for a folder
     * that is not on a home-screen page (hotseat, nested).
     */
    @JvmStatic
    fun promote(context: Context, folder: FolderInfo) {
        if (folder.container != Favorites.CONTAINER_DESKTOP) return
        val app = LauncherAppState.getInstance(context)
        val idp = app.invariantDeviceProfile
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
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
            val apps = folder.getAppContents()
            val span = GroupPlacement.fit(occupied, folder.cellX, folder.cellY, idp.numColumns, idp.numRows, apps.size)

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
