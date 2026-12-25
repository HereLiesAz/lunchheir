package app.lawnchair.folder

import android.content.Context
import android.view.View
import com.android.launcher3.Launcher
import com.android.launcher3.folder.PreviewBackground
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemFactory
import com.android.launcher3.model.data.WorkspaceItemInfo

/**
 * Lawnchair's "drop an app on an app to make a folder", for the places Launcher3 does not offer it:
 * inside an open folder and inside an Area.
 */
object CollectionMerge {

    /**
     * Whether dropping [dragged] on [target], a child of [parent], should merge the two rather than
     * reorder. [fromParent] is true when [dragged] is already a child of [parent]. [lookup] resolves
     * a container id to its item.
     */
    @JvmStatic
    fun canMerge(
        parent: CollectionInfo,
        target: ItemInfo,
        dragged: ItemInfo,
        fromParent: Boolean,
        lookup: (Int) -> ItemInfo?,
    ): Boolean {
        val isApp = dragged is WorkspaceItemInfo || dragged is AppPairInfo ||
            dragged is WorkspaceItemFactory
        if (!isApp || target === dragged) return false
        return when (target) {
            is FolderInfo -> true

            is WorkspaceItemInfo, is AppPairInfo ->
                parent !is FolderInfo ||
                    // A folder left holding only the new folder would be pointless.
                    (parent.getContents().size - (if (fromParent) 1 else 0) >= 2 && canHoldSubfolder(parent, lookup))

            else -> false
        }
    }

    private fun canHoldSubfolder(folder: FolderInfo, lookup: (Int) -> ItemInfo?): Boolean {
        var depth = 1
        var container = folder.container
        while (container >= 0 && depth < FolderNestingRules.MAX_DEPTH) {
            val parent = lookup(container) ?: return false
            if (parent is GroupInfo) break
            depth++
            container = parent.container
        }
        return depth < FolderNestingRules.MAX_DEPTH
    }

    /** Persists a new folder in [parentId] holding [target] then [dragged]. */
    @JvmStatic
    fun createFolder(
        launcher: Launcher,
        parentId: Int,
        cellX: Int,
        cellY: Int,
        target: ItemInfo,
        dragged: ItemInfo,
    ): FolderInfo {
        val writer = launcher.modelWriter
        val folder = FolderInfo()
        writer.addItemToDatabase(folder, parentId, 0, cellX, cellY)
        listOf(target, dragged).forEachIndexed { rank, item ->
            folder.add(item)
            item.rank = rank
            writer.addOrMoveItemInDatabase(item, folder.id, 0, rank, 0)
        }
        return folder
    }

    /** The folder-creation ring Lawnchair draws under an icon, sized for [target]. */
    @JvmStatic
    fun ring(context: Context, launcher: Launcher, delegate: View, target: View) = PreviewBackground(context).apply {
        setup(context, launcher, delegate, target.measuredWidth, target.paddingTop)
        isClipping = false
    }
}
