package app.lawnchair.folder

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.R
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.util.Executors

/** Puts a folder inside another folder, one level deep. */
object FolderNesting {

    /** Offers every folder that [folder] may go into; the pick moves it and reloads the home screen. */
    @JvmStatic
    fun chooseParent(context: Context, folder: FolderInfo) {
        val model = LauncherAppState.getInstance(context).model
        model.enqueueModelUpdateTask { _, dataModel, _ ->
            val parents = mutableListOf<FolderInfo>()
            synchronized(dataModel) {
                dataModel.itemsIdMap.forEach { if (it is FolderInfo && it.canNest(folder)) parents.add(it) }
            }
            Executors.MAIN_EXECUTOR.execute { showParents(context, folder, parents) }
        }
    }

    private fun showParents(context: Context, folder: FolderInfo, parents: List<FolderInfo>) {
        if (parents.isEmpty()) return
        val names = parents.map { it.title?.toString().orEmpty().ifBlank { context.getString(R.string.folder_hint_text) } }
        AlertDialog.Builder(context)
            .setTitle(R.string.folder_put_inside)
            .setItems(names.toTypedArray()) { _, which -> move(context, folder, parents[which]) }
            .show()
    }

    private fun move(context: Context, folder: FolderInfo, parent: FolderInfo) {
        val model = LauncherAppState.getInstance(context).model
        val index = parent.getContents().size
        folder.rank = index
        model.getWriter(false, null, null).moveItemInDatabase(folder, parent.id, 0, index % 4, index / 4)
        model.forceReload()
    }

    /** Moves a nested [folder] back to the first free cell of the first home-screen page, then reloads. */
    @JvmStatic
    fun takeOut(context: Context, folder: FolderInfo) {
        if (folder.container < 0) return
        val app = LauncherAppState.getInstance(context)
        val idp = app.invariantDeviceProfile
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val occupied = mutableSetOf<Pair<Int, Int>>()
            synchronized(dataModel) {
                dataModel.itemsIdMap.forEach { item ->
                    if (item.container == Favorites.CONTAINER_DESKTOP && item.screenId == 0) {
                        for (x in item.cellX until item.cellX + item.spanX) {
                            for (y in item.cellY until item.cellY + item.spanY) occupied.add(x to y)
                        }
                    }
                }
            }
            val cell = GroupPlacement.firstFree(occupied, idp.numColumns, idp.numRows) ?: return@enqueueModelUpdateTask
            app.model.getWriter(false, null, null)
                .moveItemInDatabase(folder, Favorites.CONTAINER_DESKTOP, 0, cell.first, cell.second)
            app.model.forceReload()
        }
    }
}
