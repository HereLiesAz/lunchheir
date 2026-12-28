package app.lawnchair.folder

import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo

/** Shared graph rules for interactive Folder nesting and persisted-row recovery. */
object FolderNestingRules {
    const val MAX_DEPTH = 4
    private val WIDGET_TYPES = intArrayOf(
        Favorites.ITEM_TYPE_APPWIDGET,
        Favorites.ITEM_TYPE_CUSTOM_APPWIDGET,
    )

    internal data class FolderRow(
        val id: Int,
        val itemType: Int,
        val container: Int,
        val cellX: Int = 0,
        val cellY: Int = 0,
        val spanX: Int = 1,
        val spanY: Int = 1,
    )

    private data class Subtree(
        val ids: Set<Int>,
        val depth: Int,
    )

    /**
     * Cheap main-thread check for dragging one top-level Folder onto another. The model task
     * revalidates the whole graph before anything is written.
     */
    @JvmStatic
    fun canDropInto(dragged: ItemInfo, parent: FolderInfo): Boolean = dragged is FolderInfo &&
        isTopLevel(dragged) &&
        isTopLevel(parent) &&
        parent.canNest(dragged) &&
        1 + height(dragged, MAX_DEPTH) <= MAX_DEPTH

    private fun isTopLevel(folder: FolderInfo) = folder.container == Favorites.CONTAINER_DESKTOP ||
        folder.container == Favorites.CONTAINER_HOTSEAT

    private fun height(folder: FolderInfo, limit: Int): Int = if (limit == 0) {
        1
    } else {
        1 + (folder.getContents().filterIsInstance<FolderInfo>().maxOfOrNull { height(it, limit - 1) } ?: 0)
    }

    /**
     * The full check: whether [child] can go into [parent] given every Folder in [folders], with no
     * cycle, no repeated id or rank, and no more than [MAX_DEPTH] levels. An id in [groupIds] is an
     * Area, where a chain of parents ends.
     */
    internal fun canNest(
        parent: FolderInfo,
        child: FolderInfo,
        folders: Collection<FolderInfo>,
        groupIds: Set<Int> = emptySet(),
    ): Boolean {
        if (!parent.canNest(child)) return false
        val parentContents = parent.getContents()
        if (!hasUniquePersistedIds(parentContents)) return false
        val parentRanks = parentContents.map { it.rank }
        if (parentRanks.distinct().size != parentRanks.size) return false

        val foldersById = folders.associateBy { it.id }
        if (foldersById[parent.id] !== parent || foldersById[child.id] !== child) return false

        val parentPath = ancestorPath(parent, foldersById, groupIds) ?: return false
        val childSubtree = subtree(child) ?: return false
        if (child.id in parentPath || parent.id in childSubtree.ids) return false

        return parentPath.size + childSubtree.depth <= MAX_DEPTH
    }

    /** Returns the rows that must be moved to desktop to break invalid persisted relationships. */
    internal fun invalidNestedIds(
        rows: List<FolderRow>,
        folderColumns: Int = Int.MAX_VALUE,
        folderRows: Int = Int.MAX_VALUE,
    ): Set<Int> {
        val byId = rows.associateBy { it.id }
        val invalid = mutableSetOf<Int>()

        rows.forEach { row ->
            if (row.container >= 0) {
                val parent = byId[row.container]
                if (parent == null || !isAllowedChild(parent.itemType, row.itemType) ||
                    !isValidChildPlacement(parent, row, folderColumns, folderRows)
                ) {
                    invalid.add(row.id)
                }
            } else if (row.itemType in WIDGET_TYPES &&
                row.container != Favorites.CONTAINER_DESKTOP &&
                row.container != Favorites.CONTAINER_HOTSEAT
            ) {
                // Folders are checked below; a widget in any other container is never drawn.
                invalid.add(row.id)
            }
        }

        rows.filter { it.itemType == Favorites.ITEM_TYPE_FOLDER }.forEach { folder ->
            val path = mutableListOf<FolderRow>()
            val pathIndices = mutableMapOf<Int, Int>()
            var current = folder
            var invalidChain = false

            while (true) {
                val cycleStart = pathIndices[current.id]
                if (cycleStart != null) {
                    invalid.add(path.subList(cycleStart, path.size).minOf { it.id })
                    invalidChain = true
                    break
                }

                pathIndices[current.id] = path.size
                path.add(current)

                when {
                    current.container == Favorites.CONTAINER_DESKTOP ||
                        current.container == Favorites.CONTAINER_HOTSEAT -> break

                    current.container < 0 -> {
                        invalid.add(current.id)
                        invalidChain = true
                        break
                    }

                    else -> {
                        val parent = byId[current.container]
                        when {
                            parent == null -> {
                                invalid.add(current.id)
                                invalidChain = true
                                break
                            }

                            parent.itemType == Favorites.ITEM_TYPE_GROUP -> break

                            parent.itemType != Favorites.ITEM_TYPE_FOLDER -> {
                                invalid.add(current.id)
                                invalidChain = true
                                break
                            }

                            else -> current = parent
                        }
                    }
                }
            }

            if (!invalidChain && path.size > MAX_DEPTH) {
                invalid.add(path[path.size - MAX_DEPTH - 1].id)
            }
        }

        return invalid
    }

    private fun ancestorPath(
        folder: FolderInfo,
        folders: Map<Int, FolderInfo>,
        groupIds: Set<Int>,
    ): List<Int>? {
        val path = mutableListOf<Int>()
        var current = folder
        while (true) {
            if (current.id in path) return null
            path.add(current.id)
            when (current.container) {
                Favorites.CONTAINER_DESKTOP, Favorites.CONTAINER_HOTSEAT -> return path

                in groupIds -> return path

                else -> {
                    if (current.container < 0) return null
                    val parent = folders[current.container] ?: return null
                    val parentContents = parent.getContents()
                    if (parentContents.none { it.id == current.id }) return null
                    if (!hasUniquePersistedIds(parentContents)) return null
                    if (parentContents.map { it.rank }.distinct().size != parentContents.size) return null
                    current = parent
                }
            }
        }
    }

    private fun subtree(folder: FolderInfo): Subtree? {
        val path = mutableSetOf<Int>()
        val seen = mutableSetOf<Int>()

        fun visit(current: FolderInfo): Int? {
            if (!path.add(current.id) || !seen.add(current.id)) return null
            val contents = current.getContents()
            if (contents.map { it.rank }.distinct().size != contents.size) return null
            if (!hasUniquePersistedIds(contents)) return null

            var depth = 1
            contents.filterIsInstance<FolderInfo>().forEach { child ->
                if (child.container != current.id) return null
                val childDepth = visit(child) ?: return null
                depth = maxOf(depth, childDepth + 1)
            }
            path.remove(current.id)
            return depth
        }

        val depth = visit(folder) ?: return null
        return Subtree(seen, depth)
    }

    private fun hasUniquePersistedIds(contents: List<ItemInfo>): Boolean {
        val ids = contents.map { it.id }.filter { it != ItemInfo.NO_ID }
        return ids.distinct().size == ids.size
    }

    private fun isValidChildPlacement(
        parent: FolderRow,
        child: FolderRow,
        folderColumns: Int,
        folderRows: Int,
    ): Boolean {
        val isWidget = child.itemType == Favorites.ITEM_TYPE_APPWIDGET ||
            child.itemType == Favorites.ITEM_TYPE_CUSTOM_APPWIDGET
        if (!isWidget) return true
        if (child.spanX <= 0 || child.spanY <= 0) return false

        return when (parent.itemType) {
            Favorites.ITEM_TYPE_GROUP ->
                child.cellX >= 0 && child.cellY >= 0 &&
                    child.cellX + child.spanX <= parent.spanX

            Favorites.ITEM_TYPE_FOLDER ->
                child.cellX >= 0 && child.cellY >= 0 &&
                    child.spanX <= folderColumns && child.spanY <= folderRows

            else -> true
        }
    }

    private fun isAllowedChild(parentType: Int, childType: Int): Boolean = when (parentType) {
        Favorites.ITEM_TYPE_FOLDER ->
            childType == Favorites.ITEM_TYPE_FOLDER ||
                childType == Favorites.ITEM_TYPE_APPLICATION ||
                childType == Favorites.ITEM_TYPE_DEEP_SHORTCUT ||
                childType == Favorites.ITEM_TYPE_APP_PAIR ||
                childType == Favorites.ITEM_TYPE_APPWIDGET ||
                childType == Favorites.ITEM_TYPE_CUSTOM_APPWIDGET

        Favorites.ITEM_TYPE_GROUP ->
            childType == Favorites.ITEM_TYPE_FOLDER ||
                childType == Favorites.ITEM_TYPE_APPLICATION ||
                childType == Favorites.ITEM_TYPE_DEEP_SHORTCUT ||
                childType == Favorites.ITEM_TYPE_SHORTCUT ||
                childType == Favorites.ITEM_TYPE_SEARCH_ACTION ||
                childType == Favorites.ITEM_TYPE_APPWIDGET ||
                childType == Favorites.ITEM_TYPE_CUSTOM_APPWIDGET

        Favorites.ITEM_TYPE_APP_PAIR ->
            childType == Favorites.ITEM_TYPE_APPLICATION ||
                childType == Favorites.ITEM_TYPE_DEEP_SHORTCUT ||
                childType == Favorites.ITEM_TYPE_SHORTCUT

        else -> false
    }
}
