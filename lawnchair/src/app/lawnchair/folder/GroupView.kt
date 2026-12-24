package app.lawnchair.folder

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.android.launcher3.AppWidgetResizeFrame
import com.android.launcher3.DragSource
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.widget.LauncherAppWidgetHostView
import kotlin.math.abs

/**
 * Lunch Heir: draws a group inline. The workspace span is the viewport; children beyond that
 * viewport remain reachable by scrolling inside the Area rather than being hidden.
 */
class GroupView(context: Context, val group: GroupInfo) :
    ViewGroup(context),
    DraggableView,
    DragSource,
    DragController.DragListener {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var draggingContent = false
    private var draggedChild: View? = null
    private var draggedItem: ItemInfo? = null
    private var draggedRank = -1
    private var dropCommittedForSource = false

    init {
        tag = group
        clipChildren = true
        clipToPadding = true
        isVerticalScrollBarEnabled = true
        setWillNotDraw(false)
    }

    override fun getViewType(): Int = DraggableView.DRAGGABLE_ICON

    fun startLongPressAction() = GroupLongPress.startLongPressAction(this)

    /**
     * Starts an ordinary Lawnchair workspace drag for an Area child. The model keeps its original
     * contents until a successful drop commits; cancellation only has to restore the child view.
     */
    fun startChildDrag(child: View): Boolean {
        if (draggedChild != null || child.parent !== this) return false
        val item = child.tag as? ItemInfo ?: return false
        if (item !is WorkspaceItemInfo && item !is FolderInfo &&
            item !is LauncherAppWidgetInfo
        ) {
            return false
        }
        val launcher = Launcher.getLauncher(context)
        draggedChild = child
        draggedItem = item
        draggedRank = indexOfChild(child)
        dropCommittedForSource = false
        launcher.dragController.addDragListener(this)
        val dragOptions = DragOptions()
        if (child is FolderIcon) {
            dragOptions.preDragCondition = FolderLongPress.startLongPressAction(child)
        }
        launcher.workspace.beginDragShared(child, this, dragOptions)
        if (!launcher.dragController.isDragging()) {
            launcher.dragController.removeDragListener(this)
            draggedChild = null
            draggedItem = null
            draggedRank = -1
            return false
        }
        return true
    }

    override fun onDragStart(dragObject: DropTarget.DragObject, options: DragOptions) {
        if (dragObject.dragSource !== this) return
        val child = draggedChild ?: return
        removeView(child)
        requestLayout()
    }

    override fun onDragEnd() {
        Launcher.getLauncher(context).dragController.removeDragListener(this)
        // A long-press popup can cancel before the drag threshold, and a drag can end without a
        // drop target. Both paths may skip onDropCompleted, so restore any detached child here.
        draggedChild?.let { restoreChildAfterUncompletedDrag(it, draggedRank) }
        draggedChild = null
        draggedItem = null
        draggedRank = -1
        dropCommittedForSource = false
    }

    override fun onDropCompleted(target: View?, d: DropTarget.DragObject, success: Boolean) {
        val child = draggedChild
        val item = draggedItem
        if (child == null || item == null) return

        if (success && (
                d.dragInfo === item ||
                    (item.id != ItemInfo.NO_ID && d.dragInfo.id == item.id)
                )
        ) {
            if (dropCommittedForSource) {
                dropCommittedForSource = false
            } else {
                val launcher = Launcher.getLauncher(context)
                val remainingItems = group.getContents().filterNot {
                    it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
                }
                persistChildPositions(launcher, remainingItems, notifyParent = false) {
                    if (isAttachedToWindow) {
                        requestLayout()
                    } else {
                        launcher.modelWriter.notifyItemModified(group)
                    }
                    updateSmartRuleForItem(item, excluded = true, launcher)
                }
            }
        } else {
            dropCommittedForSource = false
            restoreChildAfterUncompletedDrag(child, draggedRank)
        }

        draggedChild = null
        draggedItem = null
        draggedRank = -1
        dropCommittedForSource = false
    }

    fun markDropCommittedForExternalMove() {
        dropCommittedForSource = true
    }

    fun onExternalChildMoveCommitted(item: ItemInfo) {
        requestLayout()
        updateSmartRuleForItem(item, excluded = true, Launcher.getLauncher(context))
    }

    fun getDraggedChildView(): View? = draggedChild

    internal fun restoreChildAfterUncompletedDrag(child: View, rank: Int) {
        if (child.parent !== this) {
            addView(child, rank.coerceIn(0, childCount))
            requestLayout()
        }
    }

    /** Persists a native child removal initiated by a launcher action. */
    fun removeChildItem(child: View) {
        val item = child.tag as? ItemInfo ?: return
        val remainingItems = group.getContents().filterNot {
            it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
        }
        val launcher = Launcher.getLauncher(context)
        persistChildPositions(launcher, remainingItems, notifyParent = false) {
            if (isAttachedToWindow) {
                removeCommittedChild(child)
            } else {
                launcher.modelWriter.notifyItemModified(group)
            }
            updateSmartRuleForItem(item, excluded = true, launcher)
        }
    }

    fun attachCommittedChild(child: View, rank: Int) {
        (child.parent as? ViewGroup)?.removeView(child)
        val item = child.tag as? ItemInfo
        val spanX = item?.let(::itemSpanX) ?: 1
        val spanY = item?.let(::itemSpanY) ?: 1
        child.layoutParams = CellLayoutLayoutParams(
            item?.cellX ?: rank % columns,
            item?.cellY ?: rank / columns,
            spanX,
            spanY,
        )
        child.setOnLongClickListener { startChildDrag(child) }
        addView(child, rank.coerceIn(0, childCount))
        requestLayout()
        if (child is LauncherAppWidgetHostView) {
            child.post {
                if (child.parent === this) {
                    AppWidgetResizeFrame.showForWidget(child, this)
                }
            }
        }
    }

    internal fun removeCommittedChild(child: View) {
        if (child.parent === this) removeView(child)
        requestLayout()
    }

    fun acceptsDrop(item: ItemInfo): Boolean {
        // Only persisted launcher items may enter the collection database. PendingAddItemInfo
        // instances are configuration requests, not workspace rows; their creation flow must
        // finish first and then call addChildItem with the resulting WorkspaceItemInfo or
        // LauncherAppWidgetInfo. Persisting a pending object here creates an invalid collection
        // child that cannot be restored or rendered after model reload.
        val supported = when (item) {
            is WorkspaceItemInfo, is FolderInfo -> true
            is LauncherAppWidgetInfo -> item.spanX.coerceAtLeast(1) <= columns
            else -> false
        }
        return supported && (
            isDraggedChild(item) ||
                group.getContents().none { it === item || (item.id != ItemInfo.NO_ID && it.id == item.id) }
            )
    }

    /** Adds a configured native shortcut after its Lawnchair shortcut-creation flow completes. */
    fun addChildItem(child: View, rank: Int): Boolean {
        val item = child.tag as? ItemInfo ?: return false
        if (!acceptsDrop(item)) return false
        val launcher = Launcher.getLauncher(context)
        val insertionRank = rank.coerceIn(0, group.getContents().size)
        val orderedItems = orderedItemsForDrop(item, insertionRank)
        persistChildPositions(launcher, orderedItems, notifyParent = false) {
            if (isAttachedToWindow) {
                attachCommittedChild(child, insertionRank)
            } else {
                launcher.modelWriter.notifyItemModified(group)
            }
            updateSmartRuleForItem(item, excluded = false, launcher)
        }
        return true
    }

    /**
     * Commits a native collection child drop using the same model path as Lawnchair folders.
     * The workspace supplies its already-inflated child view, avoiding a second inflation.
     */
    fun onDrop(dragObject: DropTarget.DragObject, child: View): Boolean {
        val item = child.tag as? ItemInfo ?: return false
        if (!acceptsDrop(item)) return false

        val launcher = Launcher.getLauncher(context)
        val insertionRank = getInsertionRank(dragObject, launcher)
        val orderedItems = orderedItemsForDrop(item, insertionRank)
        val sourceView = dragObject.dragSource as? GroupView
        val sourceFolder = dragObject.dragSource as? Folder
        if (sourceView != null && sourceView !== this && sourceView.isDraggedChild(item)) {
            val sourceItems = sourceView.group.getContents().filterNot {
                it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
            }
            launcher.modelWriter.persistCollectionMoveInDatabase(
                sourceView.group,
                sourceItems,
                sourceView.columns,
                group,
                orderedItems,
                columns,
            ) {
                if (sourceView.isAttachedToWindow) sourceView.requestLayout()
                if (isAttachedToWindow) {
                    attachCommittedChild(child, insertionRank)
                } else {
                    launcher.modelWriter.notifyItemModified(group)
                }
                sourceView.updateSmartRuleForItem(item, excluded = true, launcher)
                updateSmartRuleForItem(item, excluded = false, launcher)
            }
            sourceView.dropCommittedForSource = true
        } else if (sourceFolder != null && !sourceFolder.isInAppDrawer()) {
            val sourceItems = sourceFolder.getInfo().getContents().filterNot {
                it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
            }
            sourceFolder.markCollectionMoveCommitted()
            launcher.modelWriter.persistCollectionMoveInDatabase(
                sourceFolder.getInfo(),
                sourceItems,
                1,
                group,
                orderedItems,
                columns,
            ) {
                sourceFolder.onExternalCollectionMoveCommitted(item)
                if (isAttachedToWindow) {
                    attachCommittedChild(child, insertionRank)
                } else {
                    launcher.modelWriter.notifyItemModified(group)
                }
                updateSmartRuleForItem(item, excluded = false, launcher)
            }
        } else {
            if (isDraggedChild(item)) {
                dropCommittedForSource = true
            }
            persistChildPositions(launcher, orderedItems, notifyParent = false) {
                if (isAttachedToWindow) {
                    attachCommittedChild(child, insertionRank)
                } else {
                    launcher.modelWriter.notifyItemModified(group)
                }
                updateSmartRuleForItem(item, excluded = false, launcher)
            }
        }
        return true
    }

    private fun isDraggedChild(item: ItemInfo): Boolean = draggedItem?.let { it === item || (it.id != ItemInfo.NO_ID && it.id == item.id) } == true

    fun orderedItemsForDrop(item: ItemInfo, insertionRank: Int): List<ItemInfo> {
        val items = group.getContents().filterNot {
            it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
        }.toMutableList()
        items.add(insertionRank.coerceIn(0, items.size), item)
        return items
    }

    private fun getInsertionRank(dragObject: DropTarget.DragObject, launcher: Launcher): Int {
        val center = dragObject.getVisualCenter(null)
        val dragLayerLocation = IntArray(2)
        val viewLocation = IntArray(2)
        launcher.dragLayer.getLocationInWindow(dragLayerLocation)
        getLocationInWindow(viewLocation)

        val localX = (center[0] + dragLayerLocation[0] - viewLocation[0]).toInt()
        val localY = (center[1] + dragLayerLocation[1] - viewLocation[1] + scrollY).toInt()
        return insertionRankForPoint(localX, localY)
    }

    fun insertionRankForPoint(localX: Int, localY: Int): Int {
        val cellWidth = (width / columns).coerceAtLeast(1)
        val cellHeight = (height / rows).coerceAtLeast(1)
        val column = (localX / cellWidth).coerceIn(0, columns - 1)
        val row = (localY / cellHeight).coerceAtLeast(0)
        if (hasWidgets) {
            val index = group.getContents().indexOfFirst {
                it.cellY > row || (it.cellY == row && it.cellX >= column)
            }
            return if (index < 0) group.getContents().size else index
        }
        return (row * columns + column).coerceIn(0, group.getContents().size)
    }

    fun getInsertionRankForDrop(dragObject: DropTarget.DragObject, launcher: Launcher): Int = getInsertionRank(dragObject, launcher)

    fun getInsertionCell(dragObject: DropTarget.DragObject, launcher: Launcher): IntArray {
        val rank = getInsertionRank(dragObject, launcher)
        return intArrayOf(rank % columns, rank / columns)
    }

    private fun updateSmartRuleForItem(item: ItemInfo, excluded: Boolean, launcher: Launcher) {
        val rule = SmartRule.fromJson(group.smartRule) ?: return
        val apps = mutableListOf<WorkspaceItemInfo>()
        val visitedCollections = mutableSetOf<Int>()

        fun collect(candidate: ItemInfo) {
            when (candidate) {
                is WorkspaceItemInfo -> apps.add(candidate)

                is CollectionInfo -> {
                    if (candidate.id == ItemInfo.NO_ID || visitedCollections.add(candidate.id)) {
                        candidate.getContents().forEach(::collect)
                    }
                }
            }
        }

        collect(item)
        val facts = apps.mapNotNull { app ->
            val packageName = app.targetPackage ?: return@mapNotNull null
            AppFacts(
                packageName = packageName,
                label = app.title.toString(),
                userSerial = UserCache.getInstance(context).getSerialNumberForUser(app.user) ?: return@mapNotNull null,
            )
        }
        if (facts.isEmpty()) return

        val updatedRule = if (excluded) {
            facts.fold(rule) { current, fact ->
                fact.userSerial?.let { current.withExcluded(fact.packageName, it) } ?: current
            }
        } else {
            rule.learn(facts)
        }
        group.smartRule = updatedRule.toJson()
        launcher.modelWriter.updateItemInDatabase(group)
    }

    private fun persistChildPositions(
        launcher: Launcher,
        orderedItems: List<ItemInfo>,
        notifyParent: Boolean = true,
        onComplete: () -> Unit = {},
    ) {
        launcher.modelWriter.persistCollectionItemsInDatabase(
            group,
            orderedItems,
            group.id,
            0,
            columns,
            notifyParent,
            onComplete,
        )
    }

    override fun getWorkspaceVisualDragBounds(bounds: Rect) {
        bounds.set(0, 0, width, height)
    }

    fun getCollectionColumns(): Int = columns

    private val columns get() = group.spanX.coerceAtLeast(1)
    private val rows get() = group.spanY.coerceAtLeast(1)
    private val hasWidgets get() = group.getContents().any { it is LauncherAppWidgetInfo }
    private val contentRows: Int
        get() = if (hasWidgets) {
            group.getContents().maxOfOrNull { it.cellY + it.spanY.coerceAtLeast(1) } ?: 0
        } else {
            (childCount + columns - 1) / columns
        }
    private val cellHeight get() = (height / rows).coerceAtLeast(1)

    fun getResizeCellWidth(): Int = (width / columns).coerceAtLeast(1)

    fun getResizeCellHeight(): Int = cellHeight

    fun getResizeCountX(): Int = columns

    fun getResizeCountY(widget: LauncherAppWidgetInfo, maxSpanY: Int): Int =
        maxOf(rows, contentRows, widget.cellY + maxSpanY)

    /**
     * Validates resize previews against the same deterministic first-fit packing used by
     * ModelWriter. A resize is refused if that persisted packing cannot retain the previewed
     * widget origin, so the frame never previews a layout that changes after commit.
     */
    fun createAreaForResize(
        cellX: Int,
        cellY: Int,
        spanX: Int,
        spanY: Int,
        widgetView: View,
        commit: Boolean,
    ): Boolean {
        val widget = widgetView.tag as? LauncherAppWidgetInfo ?: return false
        if (spanX <= 0 || spanY <= 0 || cellX < 0 || cellY < 0 ||
            cellX + spanX > columns
        ) {
            return false
        }

        val occupied = mutableSetOf<Long>()
        var resizedPositionMatches = false
        for (item in group.getContents()) {
            val itemSpanX = if (item === widget) spanX else itemSpanX(item)
            val itemSpanY = if (item === widget) spanY else itemSpanY(item)
            var placed = false
            var y = 0
            while (!placed) {
                if (itemSpanX > columns) return false
                for (x in 0..(columns - itemSpanX)) {
                    var vacant = true
                    for (dy in 0 until itemSpanY) {
                        for (dx in 0 until itemSpanX) {
                            val key = (((y + dy).toLong()) shl 32) or (x + dx).toLong()
                            if (key in occupied) {
                                vacant = false
                                break
                            }
                        }
                        if (!vacant) break
                    }
                    if (vacant) {
                        if (item === widget) {
                            resizedPositionMatches = x == cellX && y == cellY
                        }
                        for (dy in 0 until itemSpanY) {
                            for (dx in 0 until itemSpanX) {
                                occupied.add((((y + dy).toLong()) shl 32) or (x + dx).toLong())
                            }
                        }
                        placed = true
                        break
                    }
                }
                if (!placed) y++
            }
        }
        if (!resizedPositionMatches) return false

        val layoutParams = widgetView.layoutParams as? CellLayoutLayoutParams
        if (commit) {
            widget.cellX = cellX
            widget.cellY = cellY
            widget.spanX = spanX
            widget.spanY = spanY
            layoutParams?.setCellX(cellX)
            layoutParams?.setCellY(cellY)
            layoutParams?.cellHSpan = spanX
            layoutParams?.cellVSpan = spanY
            layoutParams?.useTmpCoords = false
            persistChildPositions(Launcher.getLauncher(context), group.getContents())
        } else {
            layoutParams?.setTmpCellX(cellX)
            layoutParams?.setTmpCellY(cellY)
            layoutParams?.cellHSpan = spanX
            layoutParams?.cellVSpan = spanY
            layoutParams?.useTmpCoords = true
        }
        requestLayout()
        return true
    }

    private fun cellPosition(index: Int, item: ItemInfo): Pair<Int, Int> = if (hasWidgets) item.cellX to item.cellY else index % columns to index / columns

    private fun itemSpanX(item: ItemInfo) = if (item is LauncherAppWidgetInfo) item.spanX.coerceAtLeast(1) else 1

    private fun itemSpanY(item: ItemInfo) = if (item is LauncherAppWidgetInfo) item.spanY.coerceAtLeast(1) else 1

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val childWidth = width / columns
        val childHeight = height / rows
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val item = child.tag as? ItemInfo
            val lp = child.layoutParams as? CellLayoutLayoutParams
            val spanX = if (lp?.useTmpCoords == true) {
                lp.cellHSpan
            } else {
                item?.let(::itemSpanX) ?: 1
            }
            val spanY = if (lp?.useTmpCoords == true) {
                lp.cellVSpan
            } else {
                item?.let(::itemSpanY) ?: 1
            }
            child.visibility = View.VISIBLE
            child.measure(
                MeasureSpec.makeMeasureSpec(childWidth * spanX, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childHeight * spanY, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val childWidth = (r - l) / columns
        val childHeight = (b - t) / rows
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val item = child.tag as? ItemInfo
            val lp = child.layoutParams as? CellLayoutLayoutParams
            val fallback = item?.let { cellPosition(index, it) }
                ?: (index % columns to index / columns)
            val cellX = when {
                !hasWidgets -> fallback.first
                lp?.useTmpCoords == true -> lp.tmpCellX
                item != null -> item.cellX
                else -> lp?.cellX ?: fallback.first
            }
            val cellY = when {
                !hasWidgets -> fallback.second
                lp?.useTmpCoords == true -> lp.tmpCellY
                item != null -> item.cellY
                else -> lp?.cellY ?: fallback.second
            }
            val spanX = if (lp?.useTmpCoords == true) lp.cellHSpan else item?.let(::itemSpanX) ?: 1
            val spanY = if (lp?.useTmpCoords == true) lp.cellVSpan else item?.let(::itemSpanY) ?: 1
            val x = cellX * childWidth
            val y = cellY * childHeight
            child.layout(x, y, x + childWidth * spanX, y + childHeight * spanY)
        }
        scrollTo(0, scrollY.coerceIn(0, maxScrollY()))
    }

    private fun maxScrollY(): Int = ((contentRows - rows).coerceAtLeast(0)) * cellHeight

    override fun scrollTo(x: Int, y: Int) {
        super.scrollTo(x.coerceAtLeast(0), y.coerceIn(0, maxScrollY()))
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                lastY = event.y
                draggingContent = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!draggingContent && abs(event.y - downY) > touchSlop &&
                    maxScrollY() > 0
                ) {
                    draggingContent = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return draggingContent
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!draggingContent) {
            return super.onTouchEvent(event)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val delta = (lastY - event.y).toInt()
                lastY = event.y
                scrollTo(0, (scrollY + delta).coerceIn(0, maxScrollY()))
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingContent = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }
}
