package app.lawnchair.folder

import com.android.launcher3.folder.FolderGridOrganizer

/**
 * Where a group can grow from the cell of the folder it replaces. Pure logic: the caller supplies
 * which cells of the page are taken.
 */
object GroupPlacement {

    /** The size of a group, in cells. */
    data class Span(val x: Int, val y: Int) {
        val cells get() = x * y

        /** A single row or column. */
        val isStrip get() = minOf(x, y) == 1 && cells > 1
    }

    /**
     * A free rectangle that can hold [wanted] items and starts at ([originX], [originY]). It must
     * fit the [gridX] by [gridY] page and avoid [occupied] cells (the origin itself counts as free
     * because the Folder being replaced sits there).
     *
     * The shape a Folder would open to, within the Folder grid settings ([folderColumns] by
     * [folderRows]), wins: 2x2 for three or four, 3x2 for five. When that doesn't
     * fit, the smallest that does, wider first; a single row or column only as a last resort.
     */
    fun fit(
        occupied: Set<Pair<Int, Int>>,
        originX: Int,
        originY: Int,
        gridX: Int,
        gridY: Int,
        wanted: Int,
        folderColumns: Int = gridX,
        folderRows: Int = gridY,
    ): Span {
        val required = wanted.coerceAtLeast(1)
        val organizer = FolderGridOrganizer(
            minOf(folderColumns, gridX - originX).coerceAtLeast(1),
            minOf(folderRows, gridY - originY).coerceAtLeast(1),
        ).setContentSize(wanted.coerceAtLeast(0))
        val folder = Span(organizer.countX, organizer.countY)
        val preference = compareBy<Span>({ it != folder }, { it.isStrip }, { it.cells }, { -it.x })
        var best: Span? = null
        for (height in 1..(gridY - originY).coerceAtLeast(1)) {
            for (width in 1..(gridX - originX).coerceAtLeast(1)) {
                val span = Span(width, height)
                if (span.cells < required) continue
                val free = (originX until originX + width).all { x ->
                    (originY until originY + height).all { y ->
                        (x == originX && y == originY) || (x to y) !in occupied
                    }
                }
                if (free && (best == null || preference.compare(span, best) < 0)) {
                    best = span
                }
            }
        }
        return best ?: Span(1, 1)
    }

    /** The first free cell of the page, scanning rows then columns, or null when the page is full. */
    fun firstFree(
        occupied: Set<Pair<Int, Int>>,
        gridX: Int,
        gridY: Int,
        reservedTopRowCells: Int = 0,
    ): Pair<Int, Int>? {
        for (y in 0 until gridY) {
            for (x in 0 until gridX) {
                if (y == 0 && x < reservedTopRowCells) continue
                if ((x to y) !in occupied) return x to y
            }
        }
        return null
    }

    /** Finds a free cell on the first screen in the persisted Workspace order. */
    fun firstFreeOnFirstScreen(
        screenOrder: List<Int>,
        occupiedByScreen: Map<Int, Set<Pair<Int, Int>>>,
        gridX: Int,
        gridY: Int,
        reservedTopRowCells: Int = 0,
    ): Pair<Int, Pair<Int, Int>>? {
        val firstScreen = screenOrder.firstOrNull() ?: return null
        val cell = firstFree(
            occupiedByScreen[firstScreen].orEmpty(),
            gridX,
            gridY,
            reservedTopRowCells,
        ) ?: return null
        return firstScreen to cell
    }
}
