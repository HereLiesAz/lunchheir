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
     * The smallest free rectangle that can hold [wanted] cells and starts at ([originX], [originY]).
     * It must fit the [gridX] by [gridY] page and avoid [occupied] cells (the origin itself counts
     * as free because the Folder being replaced sits there). Wider shapes win equal-area ties.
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
                if (free && (best == null || span.cells < best.cells || (span.cells == best.cells && span.x > best.x))) {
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
