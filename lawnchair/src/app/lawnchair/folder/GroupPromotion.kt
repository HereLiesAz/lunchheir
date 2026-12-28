package app.lawnchair.folder

import android.content.Context
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo

/**
 * Turns a Folder on the home screen into an Area (a group): the same apps, folders and widgets,
 * drawn inline instead of hidden.
 */
object GroupPromotion {
    internal sealed class PlanResult {
        data class Ready(
            val items: List<ItemInfo>,
            val placement: GroupPlacement.Placement,
        ) : PlanResult()

        object UnsupportedChild : PlanResult()
        object InvalidPlacement : PlanResult()
        object NoRoom : PlanResult()
    }

    /** What an Area holds: exactly what a Folder can give it and take back. See GroupInfo.add. */
    internal fun isAreaChild(item: ItemInfo) = item is WorkspaceItemInfo || item is FolderInfo || item is LauncherAppWidgetInfo

    /** The smallest Area that shows [items]: its largest widget has to fit. */
    internal fun minSpan(items: List<ItemInfo>): GroupPlacement.Span {
        val widgets = items.filterIsInstance<LauncherAppWidgetInfo>()
        return GroupPlacement.Span(
            widgets.maxOfOrNull { it.spanX } ?: 1,
            widgets.maxOfOrNull { it.spanY } ?: 1,
        )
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
        if (!contents.all(::isAreaChild)) {
            return PlanResult.UnsupportedChild
        }

        val min = minSpan(contents)
        val placement = GroupPlacement.fit(
            occupied,
            folder.cellX,
            folder.cellY,
            gridX,
            gridY,
            contents.size.coerceAtLeast(1),
            folderColumns,
            folderRows,
            min,
        )
        // One cell is a Folder (see GroupView.becomeFolderIfOneCell), so that is no room at all.
        if (placement.span.cells < 2 || placement.span.x < min.x || placement.span.y < min.y) {
            return PlanResult.NoRoom
        }
        return PlanResult.Ready(contents, placement)
    }

    /** Converts the Folder in place, retaining the existing Favorites parent and child IDs. */
    @JvmStatic
    fun promote(context: Context, folder: FolderInfo) {
        CollectionConversion.toArea(context, folder.id)
    }
}
