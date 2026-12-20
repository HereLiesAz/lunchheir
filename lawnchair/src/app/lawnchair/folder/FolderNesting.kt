package app.lawnchair.folder

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.android.launcher3.LauncherAppState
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
}
