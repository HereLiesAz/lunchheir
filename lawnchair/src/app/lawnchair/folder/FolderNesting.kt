package app.lawnchair.folder

import android.content.Context
import android.content.ContextWrapper
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.R
import com.android.launcher3.Workspace
import com.android.launcher3.celllayout.CellPosMapper
import com.android.launcher3.folder.FolderGridOrganizer
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.util.Executors

/**
 * Puts a Folder inside another and takes it back out. The rules are [FolderNestingRules]; rows that
 * were saved breaking them are repaired by [FolderNestingRecovery].
 */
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
        CollectionSheets.choose(
            context,
            R.string.folder_put_inside,
            parents.map { CollectionSheets.Choice(it.title) { nest(context, folderId, it.id) } },
        )
    }

    /**
     * Moves a Folder into another, revalidating on MODEL_EXECUTOR. Always rebinds, so a rejected
     * drop puts the already-detached workspace icon back.
     */
    @JvmStatic
    fun nest(context: Context, folderId: Int, parentId: Int) {
        val app = LauncherAppState.getInstance(context)
        app.model.enqueueModelUpdateTask { _, dataModel, _ ->
            try {
                move(app, dataModel, folderId, parentId)
            } finally {
                app.model.forceReload()
            }
        }
    }

    private fun move(app: LauncherAppState, dataModel: BgDataModel, folderId: Int, parentId: Int) {
        val folder = synchronized(dataModel) {
            dataModel.itemsIdMap[folderId] as? FolderInfo
        } ?: return
        val parent = synchronized(dataModel) {
            dataModel.itemsIdMap[parentId] as? FolderInfo
        } ?: return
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
            return
        }

        val profile = app.invariantDeviceProfile.supportedProfiles.firstOrNull()
            ?: return
        val rank = parent.getContents().size
        val organizer = FolderGridOrganizer.createFolderGridOrganizer(profile)
            .setContentSize(rank + 1)
        val position = organizer.getPosForRank(rank)
        val writer = app.model.getWriter(false, CellPosMapper.DEFAULT, null)
        val oldParent = synchronized(dataModel) {
            dataModel.itemsIdMap[folder.container] as? CollectionInfo
        }
        oldParent?.remove(folder)
        folder.rank = rank
        writer.moveItemInDatabase(folder, parent.id, 0, position.x, position.y)
        oldParent?.let {
            writer.persistCollectionItemsInDatabase(ArrayList(it.getContents()), it.id, 0, it)
        }
    }

    private fun Context.findLauncher(): Launcher? {
        var current: Context? = this
        while (current != null) {
            if (current is Launcher) return current
            current = (current as? ContextWrapper)?.baseContext
        }
        return null
    }

    /** Moves a nested Folder to the first free cell on the first persisted workspace screen. */
    @JvmStatic
    fun takeOut(context: Context, folder: FolderInfo) {
        val launcher = context.findLauncher() ?: return
        val app = LauncherAppState.getInstance(context)
        val idp = app.invariantDeviceProfile
        val screenOrder = launcher.workspace.screenOrder.let { order ->
            (0 until order.size()).map(order::get)
        }
        if (screenOrder.isEmpty()) return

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

            val preferences = PreferenceManager2.getInstance(context)
            val reserveSmartspace = preferences.enableSmartspace.firstCached() &&
                !preferences.allowWidgetOverlap.firstCached()
            val firstScreen = screenOrder.first()
            val reservedTopRowCells = if (reserveSmartspace && firstScreen == Workspace.FIRST_SCREEN_ID) {
                idp.numSearchContainerColumns
            } else {
                0
            }
            val placement = GroupPlacement.firstFreeOnFirstScreen(
                screenOrder,
                occupiedByScreen,
                idp.numColumns,
                idp.numRows,
                reservedTopRowCells,
            ) ?: return@enqueueModelUpdateTask

            val writer = app.model.getWriter(false, CellPosMapper.DEFAULT, null)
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
                writer.persistCollectionItemsInDatabase(ArrayList(it.getContents()), it.id, 0, it)
            }
            app.model.forceReload()
        }
    }
}
