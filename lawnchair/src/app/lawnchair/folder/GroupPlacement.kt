package app.lawnchair.folder

import com.android.launcher3.folder.FolderGridOrganizer
import kotlin.math.abs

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

    /** Where a group goes: its top left cell and its size. */
    data class Placement(val cellX: Int, val cellY: Int, val span: Span)

    /**
     * The free rectangle covering ([originX], [originY]) that the [wanted] items go in. It must fit
     * the [gridX] by [gridY] page and avoid [occupied] cells (the origin itself counts as free
     * because the Folder being replaced sits there).
     *
     * No side is shorter than [minSpan]; when no free rectangle is that big, the result is the
     * single origin cell, so the caller has to check. One that holds everything wins, or else the
     * one holding most: the Area pages the rest. Then
     * the shape a Folder would open to, within the Folder grid
     * settings ([folderColumns] by [folderRows]): 2x2 for three or four, 3x2 for five. Then the
     * smallest, wider first, with a single row or column only as a last resort. Among equals, the
     * one that starts nearest the origin: it grows right and down when it can, left or up when not.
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
        minSpan: Span = Span(1, 1),
    ): Placement {
        val required = wanted.coerceAtLeast(1)
        val organizer = FolderGridOrganizer(
            minOf(folderColumns, gridX).coerceAtLeast(1),
            minOf(folderRows, gridY).coerceAtLeast(1),
        ).setContentSize(wanted.coerceAtLeast(0))
        val folder = Span(organizer.countX, organizer.countY)
        val preference = compareBy<Placement>(
            { -minOf(it.span.cells, required) },
            { it.span != folder },
            { it.span.isStrip },
            { it.span.cells },
            { -it.span.x },
            { abs(originX - it.cellX) + abs(originY - it.cellY) },
        )
        var best: Placement? = null
        for (top in 0..originY) {
            for (left in 0..originX) {
                for (height in originY - top + 1..gridY - top) {
                    for (width in originX - left + 1..gridX - left) {
                        val candidate = Placement(left, top, Span(width, height))
                        if (width < minSpan.x || height < minSpan.y) continue
                        if (!isFree(occupied, originX, originY, candidate)) continue
                        if (best == null || preference.compare(candidate, best) < 0) {
                            best = candidate
                        }
                    }
                }
            }
        }
        return best ?: Placement(originX, originY, Span(1, 1))
    }

    /** Whether every cell of [placement] is free, counting the origin as free. */
    fun isFree(
        occupied: Set<Pair<Int, Int>>,
        originX: Int,
        originY: Int,
        placement: Placement,
    ): Boolean = (placement.cellX until placement.cellX + placement.span.x).all { x ->
        (placement.cellY until placement.cellY + placement.span.y).all { y ->
            (x == originX && y == originY) || (x to y) !in occupied
        }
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
