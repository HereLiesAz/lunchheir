package app.lawnchair.folder

import android.content.Context
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.WorkspaceItemInfo

/** Turns a folder on the home screen into a group: the same apps, drawn inline instead of hidden. */
object GroupPromotion {
    internal sealed class PlanResult {
        data class Ready(
            val apps: List<WorkspaceItemInfo>,
            val span: GroupPlacement.Span,
        ) : PlanResult()

        object UnsupportedChild : PlanResult()
        object InvalidPlacement : PlanResult()
        object InsufficientCapacity : PlanResult()
    }

    /** Pure validation/planning step, kept separate so refusal paths are regression-tested. */
    internal fun createPlan(
        folder: FolderInfo,
        occupied: Set<Pair<Int, Int>>,
        gridX: Int,
        gridY: Int,
        folderColumns: Int = gridX,
        folderRows: Int = gridY,
    ): PlanResult {
        if (gridX <= 0 || gridY <= 0 ||
            folder.cellX !in 0 until gridX || folder.cellY !in 0 until gridY
        ) {
            return PlanResult.InvalidPlacement
        }

        val contents = folder.getContents().toList()
        if (contents.any { it !is WorkspaceItemInfo }) {
            return PlanResult.UnsupportedChild
        }

        val apps = contents.filterIsInstance<WorkspaceItemInfo>()
        val span = GroupPlacement.fit(
            occupied,
            folder.cellX,
            folder.cellY,
            gridX,
            gridY,
            apps.size.coerceAtLeast(1),
            folderColumns,
            folderRows,
        )
        if (span.cells < apps.size) {
            return PlanResult.InsufficientCapacity
        }
        return PlanResult.Ready(apps, span)
    }

    /** Converts the Folder in place, retaining the existing Favorites parent and child IDs. */
    @JvmStatic
    fun promote(context: Context, folder: FolderInfo) {
        CollectionConversion.toArea(context, folder.id)
    }
}
