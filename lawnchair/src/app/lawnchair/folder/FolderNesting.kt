package app.lawnchair.folder

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.R
import com.android.launcher3.folder.FolderGridOrganizer
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.util.Executors

/** Manages safe Folder nesting and recovery of malformed persisted nesting relationships. */
object FolderNesting {

    private data class ParentChoice(val id: Int, val title: String)

    /** Offers every valid parent; the selected move is revalidated on MODEL_EXECUTOR. */
    @JvmStatic
    fun chooseParent(context: Context, folder: FolderInfo) {
        val app = LauncherAppState.getInstance(context)
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val currentFolder = synchronized(dataModel) {
                dataModel.itemsIdMap[folder.id] as? FolderInfo
            } ?: return@enqueueModelUpdateTask
            val folders = synchronized(dataModel) {
                buildList {
                    dataModel.itemsIdMap.forEach { if (it is FolderInfo) add(it) }
                }
            }
            val groupIds = synchronized(dataModel) {
                buildSet {
                    dataModel.itemsIdMap.forEach { if (it is GroupInfo) add(it.id) }
                }
            }
            val parents = folders
                .filter { it.id != currentFolder.container }
                .filter { FolderNestingRules.canNest(it, currentFolder, folders, groupIds) }
                .map {
                    ParentChoice(
                        id = it.id,
                        title = it.title?.toString().orEmpty()
                            .ifBlank { context.getString(R.string.folder_hint_text) },
                    )
                }
            Executors.MAIN_EXECUTOR.execute {
                showParents(context, currentFolder.id, parents)
            }
        }
    }

    private fun showParents(context: Context, folderId: Int, parents: List<ParentChoice>) {
        if (parents.isEmpty()) return
        AlertDialog.Builder(context)
            .setTitle(R.string.folder_put_inside)
            .setItems(parents.map { it.title }.toTypedArray()) { _, which ->
                move(context, folderId, parents[which].id)
            }
            .show()
    }

    private fun move(context: Context, folderId: Int, parentId: Int) {
        val app = LauncherAppState.getInstance(context)
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val folder = synchronized(dataModel) {
                dataModel.itemsIdMap[folderId] as? FolderInfo
            } ?: return@enqueueModelUpdateTask
            val parent = synchronized(dataModel) {
                dataModel.itemsIdMap[parentId] as? FolderInfo
            } ?: return@enqueueModelUpdateTask
            val folders = synchronized(dataModel) {
                buildList {
                    dataModel.itemsIdMap.forEach { if (it is FolderInfo) add(it) }
                }
            }
            val groupIds = synchronized(dataModel) {
                buildSet {
                    dataModel.itemsIdMap.forEach { if (it is GroupInfo) add(it.id) }
                }
            }
            if (!FolderNestingRules.canNest(parent, folder, folders, groupIds)) {
                return@enqueueModelUpdateTask
            }

            val profile = app.invariantDeviceProfile.supportedProfiles.firstOrNull()
                ?: return@enqueueModelUpdateTask
            val rank = parent.getContents().size
            val organizer = FolderGridOrganizer.createFolderGridOrganizer(profile)
                .setContentSize(rank + 1)
            val position = organizer.getPosForRank(rank)
            val writer = app.model.getWriter(false, null, null)
            val oldParent = synchronized(dataModel) {
                dataModel.itemsIdMap[folder.container] as? CollectionInfo
            }
            oldParent?.remove(folder)
            folder.rank = rank
            writer.moveItemInDatabase(folder, parent.id, 0, position.x, position.y)
            oldParent?.let {
                writer.persistCollectionItemsInDatabase(ArrayList(it.contents), it.id, 0, it)
            }
            app.model.forceReload()
        }
    }

    /** Moves a nested Folder to the first free desktop cell on any existing workspace screen. */
    @JvmStatic
    fun takeOut(context: Context, folder: FolderInfo) {
        val app = LauncherAppState.getInstance(context)
        val idp = app.invariantDeviceProfile
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            val currentFolder = synchronized(dataModel) {
                dataModel.itemsIdMap[folder.id] as? FolderInfo
            } ?: return@enqueueModelUpdateTask
            if (currentFolder.container < 0) return@enqueueModelUpdateTask

            val occupiedByScreen = mutableMapOf<Int, MutableSet<Pair<Int, Int>>>()
            synchronized(dataModel) {
                dataModel.itemsIdMap.forEach { item ->
                    if (item.container == Favorites.CONTAINER_DESKTOP && item.screenId >= 0) {
                        val occupied = occupiedByScreen.getOrPut(item.screenId) { mutableSetOf() }
                        for (x in item.cellX until item.cellX + item.spanX) {
                            for (y in item.cellY until item.cellY + item.spanY) {
                                occupied.add(x to y)
                            }
                        }
                    }
                }
            }
            val screens = (occupiedByScreen.keys + 0).distinct().sorted()
            val placement = screens.firstNotNullOfOrNull { screen ->
                GroupPlacement.firstFree(
                    occupiedByScreen[screen].orEmpty(),
                    idp.numColumns,
                    idp.numRows,
                )?.let { screen to it }
            } ?: return@enqueueModelUpdateTask

            val writer = app.model.getWriter(false, null, null)
            val oldParent = synchronized(dataModel) {
                dataModel.itemsIdMap[currentFolder.container] as? CollectionInfo
            }
            oldParent?.remove(currentFolder)
            writer.moveItemInDatabase(
                currentFolder,
                Favorites.CONTAINER_DESKTOP,
                placement.first,
                placement.second.first,
                placement.second.second,
            )
            oldParent?.let {
                writer.persistCollectionItemsInDatabase(it.contents, it.id, 0, it)
            }
            app.model.forceReload()
        }
    }
}
