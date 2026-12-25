package app.lawnchair.folder

/**
 * Where a group can grow from the cell of the folder it replaces. Pure logic: the caller supplies
 * which cells of the page are taken.
 */
object GroupPlacement {

    /** The size of a group, in cells. */
    data class Span(val x: Int, val y: Int) {
        val cells get() = x * y
    }

    /**
     * A free rectangle that can hold [wanted] items and starts at ([originX], [originY]). It must
     * fit the [gridX] by [gridY] page and avoid [occupied] cells (the origin itself counts as free
     * because the Folder being replaced sits there).
     *
     * The shape a Folder would open to wins: 2x2 for three or four, 3x2 for five. When that doesn't
     * fit, the smallest that does, wider first, and a one-cell-wide column only as a last resort.
     */
    fun fit(
        occupied: Set<Pair<Int, Int>>,
        originX: Int,
        originY: Int,
        gridX: Int,
        gridY: Int,
        wanted: Int,
    ): Span {
        val required = wanted.coerceAtLeast(1)
        val folder = folderGrid(wanted, (gridX - originX).coerceAtLeast(1), (gridY - originY).coerceAtLeast(1))
        val preference = compareBy<Span>({ it != folder }, { it.x == 1 && it.y > 1 }, { it.cells }, { -it.x })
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

    /**
     * The grid `FolderGridOrganizer` opens a Folder of [count] items to, within [maxX] by [maxY]:
     * columns and rows grow in turn, columns first. A single item still gets two columns.
     */
    private fun folderGrid(count: Int, maxX: Int, maxY: Int): Span {
        if (count == 1) return Span(minOf(2, maxX), 1)
        var x = 0
        var y = 0
        while (x * y < count && (x < maxX || y < maxY)) {
            if ((x <= y || y == maxY) && x < maxX) x++ else y++
            if (y == 0) y = 1
        }
        return Span(x, y)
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
