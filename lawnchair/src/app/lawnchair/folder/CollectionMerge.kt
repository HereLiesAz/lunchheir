package app.lawnchair.folder

import android.content.Context
import android.os.Looper
import android.view.View
import com.android.launcher3.Alarm
import com.android.launcher3.CellLayout
import com.android.launcher3.Launcher
import com.android.launcher3.Workspace
import com.android.launcher3.folder.PreviewBackground
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemFactory
import com.android.launcher3.model.data.WorkspaceItemInfo
import java.util.function.Predicate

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

    /**
     * The merge offer under a drag: which icon it is over the middle of, ringed as on the workspace.
     * As a folder does there, an icon the drag lingers on steps aside and the offer is withdrawn.
     */
    class Hover {
        var target: View? = null
            private set
        private var background: PreviewBackground? = null
        private var dodged: View? = null
        private val dodge = Alarm(Looper.getMainLooper())

        fun update(
            launcher: Launcher,
            page: CellLayout,
            x: Int,
            y: Int,
            rtl: Boolean,
            accepts: Predicate<View>,
            stepAside: Runnable,
        ): Boolean {
            val cell = page.findNearestAreaIgnoreOccupied(x, y, 1, 1, IntArray(2))
            if (rtl) cell[0] = page.countX - cell[0] - 1
            val over = page.getChildAt(cell[0], cell[1])
            if (over == null ||
                page.getDistanceFromWorkspaceCellVisualCenter(x.toFloat(), y.toFloat(), cell) >
                page.getFolderCreationRadius(cell) ||
                !accepts.test(over)
            ) {
                clear()
                return false
            }
            if (!offer(over, stepAside)) return false
            if (background == null) {
                background = ring(page.context, launcher, page, over).apply { animateToAccept(page, cell[0], cell[1]) }
            }
            return true
        }

        /** Whether [over] is on offer: false once the drag has stayed on it too long. */
        internal fun offer(over: View, stepAside: Runnable): Boolean {
            if (over === dodged) return false
            if (over !== target) {
                clear()
                target = over
                dodge.setOnAlarmListener {
                    clear()
                    dodged = over
                    stepAside.run()
                }
                dodge.setAlarm(Workspace.NEST_DODGE_TIMEOUT.toLong())
            }
            return true
        }

        fun clear() {
            dodge.cancelAlarm()
            background?.animateToRest()
            background = null
            target = null
            dodged = null
        }

        /** Gives the ring to the folder icon replacing [target], which animates on from it. */
        fun handOver(): PreviewBackground? = background.also {
            background = null
            clear()
        }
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
        val folder = createEmptyFolder(launcher, parentId, cellX, cellY)
        listOf(target, dragged).forEachIndexed { rank, item ->
            folder.add(item)
            item.rank = rank
            launcher.modelWriter.addOrMoveItemInDatabase(item, folder.id, 0, rank, 0)
        }
        return folder
    }

    /** For callers that let [com.android.launcher3.folder.FolderIcon.performCreateAnimation] fill it. */
    fun createEmptyFolder(launcher: Launcher, parentId: Int, cellX: Int, cellY: Int) = FolderInfo().also {
        launcher.modelWriter.addItemToDatabase(it, parentId, 0, cellX, cellY)
    }

    /** The folder-creation ring Lawnchair draws under an icon, sized for [target]. */
    @JvmStatic
    fun ring(context: Context, launcher: Launcher, delegate: View, target: View) = PreviewBackground(context).apply {
        setup(context, launcher, delegate, target.measuredWidth, target.paddingTop)
        isClipping = false
    }
}
