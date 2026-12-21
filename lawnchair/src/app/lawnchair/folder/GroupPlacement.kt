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
     * The largest free rectangle of at most [wanted] cells that starts at ([originX], [originY]) and
     * fits the [gridX] by [gridY] page, given the [occupied] cells (the origin itself counts as free:
     * the folder being replaced sits there). Wider shapes win ties, so a group reads as a block.
     * Always at least 1x1.
     */
    fun fit(
        occupied: Set<Pair<Int, Int>>,
        originX: Int,
        originY: Int,
        gridX: Int,
        gridY: Int,
        wanted: Int,
    ): Span {
        var best = Span(1, 1)
        for (height in 1..(gridY - originY).coerceAtLeast(1)) {
            for (width in 1..(gridX - originX).coerceAtLeast(1)) {
                val span = Span(width, height)
                if (span.cells > wanted.coerceAtLeast(1)) continue
                val free = (originX until originX + width).all { x ->
                    (originY until originY + height).all { y ->
                        (x == originX && y == originY) || (x to y) !in occupied
                    }
                }
                if (free && (span.cells > best.cells || (span.cells == best.cells && span.x > best.x))) best = span
            }
        }
        return best
    }
}
