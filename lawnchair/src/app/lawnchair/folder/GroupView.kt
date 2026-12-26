package app.lawnchair.folder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.Scroller
import androidx.core.graphics.ColorUtils
import app.lawnchair.gestures.folder.FolderLongPress
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.drawable.DrawableTokens
import app.lawnchair.util.resolveFolderBackgroundColor
import com.android.launcher3.Alarm
import com.android.launcher3.AppWidgetResizeFrame
import com.android.launcher3.CheckLongPressHelper
import com.android.launcher3.DragSource
import com.android.launcher3.DropTarget
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderGridOrganizer
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.PreviewBackground
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.widget.LauncherAppWidgetHostView
import com.android.launcher3.widget.PendingAddWidgetInfo
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lunch Heir: draws a group inline. The workspace span is the viewport. Icons are laid out in the
 * grid a Folder of the same size would open to (Folder settings), reshaped to what the span can
 * show without overlapping, and the rest are on further pages reached by swiping sideways. An Area
 * holding widgets uses the workspace cells it covers, since widget sizes are measured in them, and
 * scrolls vertically.
 *
 * Saved child positions are always in covered cells ([footprintColumns]), whatever is drawn.
 */
class GroupView(context: Context, val group: GroupInfo) :
    ViewGroup(context),
    DraggableView,
    DragSource,
    DragController.DragListener {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downScrollX = 0
    private var draggingPage = false
    private val scroller = Scroller(context)

    // Fires ahead of the Workspace's own long press, which would otherwise open the
    // wallpaper menu over an Area.
    private val longPress = CheckLongPressHelper(this) { performLongClick() }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val pageAlarm = Alarm(Looper.getMainLooper())
    private var pendingPage: Int? = null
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
        background = areaBackground(context)
    }

    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = CellLayoutLayoutParams(0, 0, 1, 1)

    override fun generateLayoutParams(params: ViewGroup.LayoutParams): ViewGroup.LayoutParams = if (params is CellLayoutLayoutParams) {
        CellLayoutLayoutParams(params)
    } else {
        CellLayoutLayoutParams(params).apply {
            cellHSpan = 1
            cellVSpan = 1
        }
    }

    override fun checkLayoutParams(params: ViewGroup.LayoutParams): Boolean = params is CellLayoutLayoutParams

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
        child.layoutParams = CellLayoutLayoutParams(
            item?.cellX ?: 0,
            item?.cellY ?: 0,
            item?.let(::itemSpanX) ?: 1,
            item?.let(::itemSpanY) ?: 1,
        )
        child.setOnLongClickListener { startChildDrag(child) }
        addView(child, rank.coerceIn(0, childCount))
        requestLayout()
        (child as? LauncherAppWidgetHostView)?.let {
            AppWidgetResizeFrame.showForWidget(it, this)
        }
    }

    internal fun removeCommittedChild(child: View) {
        if (child.parent === this) removeView(child)
        requestLayout()
    }

    /** Returns the provider's preferred valid span for a widget-picker drop into this Area. */
    fun getWidgetSpanForDrop(info: PendingAddWidgetInfo): IntArray? {
        val spanX = maxOf(info.spanX, info.minSpanX, 1)
        val spanY = maxOf(info.spanY, info.minSpanY, 1)
        if (spanX > footprintColumns) return null
        return intArrayOf(spanX, spanY)
    }

    /** Where a gap is being held open for the item dragged over this Area. */
    private var gapRank: Int? = null
    private var pendingGapRank: Int? = null
    private var mergeTarget: View? = null
    private var mergeBackground: PreviewBackground? = null
    private val gapAlarm = Alarm(Looper.getMainLooper())

    /**
     * Gives a drag over this Area the folder behaviour: holding over the middle of an icon offers a
     * folder of the two, holding elsewhere moves the icons out of the way.
     */
    fun onDragOverArea(dragObject: DropTarget.DragObject, launcher: Launcher) {
        if (hasWidgets || !acceptsDrop(dragObject.dragInfo)) return
        val (x, y) = localPoint(dragObject, launcher)
        dragOverPoint(x, y, dragObject.dragInfo, launcher)
    }

    internal fun dragOverPoint(x: Int, y: Int, dragged: ItemInfo, launcher: Launcher) {
        val cellWidth = (width / columns).coerceAtLeast(1)
        val cellHeight = (height / rows).coerceAtLeast(1)
        turnPageNearEdge(x)
        val column = (x / cellWidth).coerceIn(0, columns - 1)
        val row = ((y + scrollY) / cellHeight).coerceIn(0, if (hasWidgets) Int.MAX_VALUE else rows - 1)
        val slot = currentPage * pageSize + row * columns + column

        val child = childAtSlot(slot)
        val info = child?.tag as? ItemInfo
        val distance = hypot(
            x - (column + 0.5f) * cellWidth,
            y + scrollY - (row + 0.5f) * cellHeight,
        )
        // The same proportion of a cell that CellLayout.getFolderCreationRadius covers.
        if (info != null && distance <= minOf(cellWidth, cellHeight) * MERGE_RADIUS_FACTOR &&
            CollectionMerge.canMerge(group, info, dragged, isDraggedChild(dragged)) { null }
        ) {
            cancelGap()
            showMergeTarget(child, launcher)
            return
        }

        clearMergeTarget()
        val rank = slot.coerceIn(0, childCount)
        if (rank == gapRank) {
            cancelGap()
        } else if (rank != pendingGapRank) {
            pendingGapRank = rank
            gapAlarm.cancelAlarm()
            gapAlarm.setOnAlarmListener { openGap(rank) }
            gapAlarm.setAlarm(GAP_DELAY_MS)
        }
    }

    /**
     * Stops reacting to a drag. When a drop is [completing] here, the gap and merge target are kept
     * for [onDrop].
     */
    fun endDragPreview(completing: Boolean) {
        cancelGap()
        pageAlarm.cancelAlarm()
        pendingPage = null
        if (completing) return
        clearMergeTarget()
        openGap(null)
    }

    /** Holding a drag at a side turns to the page there, as in a folder. */
    private fun turnPageNearEdge(x: Int) {
        val edge = width * PAGE_EDGE_FACTOR
        val page = when {
            x < edge -> currentPage - 1
            x > width - edge -> currentPage + 1
            else -> currentPage
        }.coerceIn(0, pageCount - 1)
        if (page == currentPage) {
            pageAlarm.cancelAlarm()
            pendingPage = null
        } else if (page != pendingPage) {
            pendingPage = page
            pageAlarm.cancelAlarm()
            pageAlarm.setOnAlarmListener {
                pendingPage = null
                snapToPage(page)
            }
            pageAlarm.setAlarm(PAGE_DELAY_MS)
        }
    }

    internal fun snapToPage(page: Int) {
        val target = page.coerceIn(0, pageCount - 1) * width
        scroller.startScroll(scrollX, 0, target - scrollX, 0, GAP_ANIMATION_MS.toInt())
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, scrollY)
            postInvalidateOnAnimation()
        }
    }

    private fun cancelGap() {
        gapAlarm.cancelAlarm()
        pendingGapRank = null
    }

    internal fun openGap(rank: Int?) {
        pendingGapRank = null
        if (rank == gapRank) return
        val previous = (0 until childCount).map { getChildAt(it) }.map { it to (it.left to it.top) }
        gapRank = rank
        if (width == 0) return
        onLayout(false, left, top, right, bottom)
        previous.forEach { (child, position) ->
            child.translationX = (position.first - child.left).toFloat()
            child.translationY = (position.second - child.top).toFloat()
            child.animate().translationX(0f).translationY(0f).setDuration(GAP_ANIMATION_MS).start()
        }
    }

    private fun childAtSlot(slot: Int): View? {
        val gap = gapRank
        val index = when {
            gap == null || slot < gap -> slot
            slot == gap -> return null
            else -> slot - 1
        }
        return getChildAt(index)
    }

    private fun showMergeTarget(child: View, launcher: Launcher) {
        if (child === mergeTarget) return
        clearMergeTarget()
        mergeTarget = child
        mergeBackground = CollectionMerge.ring(context, launcher, this, child).apply { animateToAccept() }
    }

    private fun clearMergeTarget() {
        mergeTarget = null
        mergeBackground = null
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        // The workspace doesn't clip children, so other pages have to be cut off here.
        val clip = canvas.save()
        canvas.clipRect(scrollX, scrollY, scrollX + width, scrollY + height)
        val target = mergeTarget
        val background = mergeBackground
        if (target != null && background != null) {
            val save = canvas.save()
            canvas.translate(target.left.toFloat(), target.top.toFloat())
            background.drawBackground(canvas)
            canvas.restoreToCount(save)
        }
        super.dispatchDraw(canvas)
        drawPageDots(canvas)
        canvas.restoreToCount(clip)
    }

    private fun drawPageDots(canvas: Canvas) {
        val pages = pageCount
        if (pages < 2) return
        val radius = DOT_RADIUS_DP * resources.displayMetrics.density
        val start = scrollX + width / 2f - (pages - 1) * radius * 2
        for (page in 0 until pages) {
            dotPaint.alpha = if (page == currentPage) 255 else 100
            canvas.drawCircle(start + page * radius * 4, scrollY + height - radius * 1.5f, radius, dotPaint)
        }
    }

    /** Drops [child] onto [target], making a folder of the two or adding to the target folder. */
    private fun mergeDrop(dragObject: DropTarget.DragObject, child: View, target: View): Boolean {
        val item = child.tag as? ItemInfo ?: return false
        val targetInfo = target.tag as? ItemInfo ?: return false
        val launcher = Launcher.getLauncher(context)
        val fromSelf = dragObject.dragSource === this
        if (fromSelf) dropCommittedForSource = true

        val remaining = group.getContents().filterNot {
            it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
        }.toMutableList()

        if (target is FolderIcon) {
            target.onDrop(dragObject, false)
            if (fromSelf) persistChildPositions(launcher, remaining, notifyParent = false) { requestLayout() }
            return true
        }

        val rank = remaining.indexOf(targetInfo).coerceAtLeast(0)
        remaining.remove(targetInfo)
        val folder = CollectionMerge.createFolder(launcher, group.id, targetInfo.cellX, targetInfo.cellY, targetInfo, item)
        remaining.add(rank, folder)
        removeView(target)
        dragObject.deferDragViewCleanupPostAnimation = false
        persistChildPositions(launcher, remaining, notifyParent = false) {
            val icon = FolderIcon.inflateFolderAndIcon(R.layout.folder_icon, launcher, this, folder)
            icon.tag = folder
            attachCommittedChild(icon, rank)
        }
        return true
    }

    private fun localPoint(dragObject: DropTarget.DragObject, launcher: Launcher): Pair<Int, Int> {
        val center = dragObject.getVisualCenter(null)
        val dragLayerLocation = IntArray(2)
        val viewLocation = IntArray(2)
        launcher.dragLayer.getLocationInWindow(dragLayerLocation)
        getLocationInWindow(viewLocation)
        return (center[0] + dragLayerLocation[0] - viewLocation[0]).toInt() to
            (center[1] + dragLayerLocation[1] - viewLocation[1]).toInt()
    }

    fun acceptsDrop(item: ItemInfo): Boolean {
        // Only persisted launcher items may enter the collection database. PendingAddItemInfo
        // instances are configuration requests, not workspace rows; their creation flow must
        // finish first and then call addChildItem with the resulting WorkspaceItemInfo or
        // LauncherAppWidgetInfo. Persisting a pending object here creates an invalid collection
        // child that cannot be restored or rendered after model reload.
        val supported = when (item) {
            is WorkspaceItemInfo, is FolderInfo -> true
            is LauncherAppWidgetInfo -> item.spanX.coerceAtLeast(1) <= footprintColumns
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

        val merge = mergeTarget
        val gap = gapRank
        endDragPreview(completing = false)
        releaseDragView(dragObject, merge)
        if (merge != null) return mergeDrop(dragObject, child, merge)

        val launcher = Launcher.getLauncher(context)
        val insertionRank = gap ?: getInsertionRank(dragObject, launcher)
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

    /**
     * The drag image outlives a drop until whoever takes the drop removes it. Only a folder
     * [target] animates it away itself; otherwise it would stay frozen on screen, the drag would
     * never end, and the real icon underneath would stay blank.
     */
    internal fun releaseDragView(dragObject: DropTarget.DragObject, target: View?) {
        if (target !is FolderIcon) dragObject.deferDragViewCleanupPostAnimation = false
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
        val (x, y) = localPoint(dragObject, launcher)
        return insertionRankForPoint(x, y + scrollY)
    }

    fun insertionRankForPoint(localX: Int, localY: Int): Int {
        val cellWidth = (width / columns).coerceAtLeast(1)
        val cellHeight = (height / rows).coerceAtLeast(1)
        val column = (localX / cellWidth).coerceIn(0, columns - 1)
        val row = (localY / cellHeight).coerceIn(0, if (hasWidgets) Int.MAX_VALUE else rows - 1)
        if (hasWidgets) {
            val index = group.getContents().indexOfFirst {
                it.cellY > row || (it.cellY == row && it.cellX >= column)
            }
            return if (index < 0) group.getContents().size else index
        }
        return (currentPage * pageSize + row * columns + column).coerceIn(0, group.getContents().size)
    }

    fun getInsertionRankForDrop(dragObject: DropTarget.DragObject, launcher: Launcher): Int = getInsertionRank(dragObject, launcher)

    fun getInsertionCell(dragObject: DropTarget.DragObject, launcher: Launcher): IntArray {
        val rank = getInsertionRank(dragObject, launcher)
        return intArrayOf(rank % footprintColumns, rank / footprintColumns)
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
            footprintColumns,
            notifyParent,
            onComplete,
        )
    }

    override fun getWorkspaceVisualDragBounds(bounds: Rect) {
        bounds.set(0, 0, width, height)
    }

    fun getCollectionColumns(): Int = footprintColumns

    fun getWidgetCellWidth(): Int = (width / columns).coerceAtLeast(1)

    fun getWidgetCellHeight(): Int = (height / rows).coerceAtLeast(1)

    fun getWidgetGridColumnCount(): Int = columns

    fun getWidgetGridRowCount(): Int = (contentRows + rows).coerceAtLeast(rows)

    fun canResizeWidget(
        widget: LauncherAppWidgetInfo,
        cellX: Int,
        cellY: Int,
        spanX: Int,
        spanY: Int,
    ): Boolean {
        if (group.getContents().none {
                it === widget ||
                    (widget.id != ItemInfo.NO_ID && it.id == widget.id)
            }
        ) {
            return false
        }
        if (cellX < 0 || cellY < 0 || spanX < 1 || spanY < 1 || cellX + spanX > columns) {
            return false
        }
        return group.getContents().withIndex().all { (index, item) ->
            if (item === widget) return@all true
            val (otherX, otherY) = cellPosition(index, item)
            val otherSpanX = itemSpanX(item)
            val otherSpanY = itemSpanY(item)
            cellX + spanX <= otherX || otherX + otherSpanX <= cellX ||
                cellY + spanY <= otherY || otherY + otherSpanY <= cellY
        }
    }

    /** Applies a native resize preview and persists the final packed child geometry on dismissal. */
    fun applyWidgetResize(
        widget: LauncherAppWidgetInfo,
        cellX: Int,
        cellY: Int,
        spanX: Int,
        spanY: Int,
        commit: Boolean,
    ): Boolean {
        if (!canResizeWidget(widget, cellX, cellY, spanX, spanY)) return false

        val items = group.getContents()
        val placements = LinkedHashMap<ItemInfo, Pair<Int, Int>>()
        val occupied = mutableSetOf<Pair<Int, Int>>()
        items.forEach { item ->
            val targetSpanX = if (item === widget) spanX else itemSpanX(item)
            val targetSpanY = if (item === widget) spanY else itemSpanY(item)
            var placed: Pair<Int, Int>? = null
            if (item === widget) {
                val cells = (cellX until cellX + targetSpanX).flatMap { x ->
                    (cellY until cellY + targetSpanY).map { y -> x to y }
                }
                if (cells.any { it in occupied }) return false
                placed = cellX to cellY
                occupied.addAll(cells)
            } else {
                var y = 0
                while (placed == null) {
                    for (x in 0..(columns - targetSpanX)) {
                        val cells = (x until x + targetSpanX).flatMap { cx ->
                            (y until y + targetSpanY).map { cy -> cx to cy }
                        }
                        if (cells.none { it in occupied }) {
                            placed = x to y
                            occupied.addAll(cells)
                            break
                        }
                    }
                    y++
                }
            }
            placements[item] = placed ?: return false
        }

        placements.forEach { (item, position) ->
            item.cellX = position.first
            item.cellY = position.second
        }
        widget.spanX = spanX
        widget.spanY = spanY
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.tag === widget) {
                (child.layoutParams as? CellLayoutLayoutParams)?.apply {
                    setCellX(cellX)
                    setTmpCellX(cellX)
                    setCellY(cellY)
                    setTmpCellY(cellY)
                    cellHSpan = spanX
                    cellVSpan = spanY
                }
                break
            }
        }
        requestLayout()

        if (commit) {
            val launcher = Launcher.getLauncher(context)
            launcher.modelWriter.persistCollectionItemsInDatabase(
                group,
                items,
                group.id,
                0,
                columns,
                false,
                true,
            ) {
                requestLayout()
            }
        }
        return true
    }

    private val footprintColumns get() = group.spanX.coerceAtLeast(1)
    private val columns get() = if (hasWidgets) footprintColumns else iconGrid().first
    private val rows get() = if (hasWidgets) group.spanY.coerceAtLeast(1) else iconGrid().second

    /** Columns and rows of one page of icons. */
    private fun iconGrid(): Pair<Int, Int> {
        val idp = InvariantDeviceProfile.INSTANCE[context]
        val count = maxOf(group.getContents().size, childCount).coerceAtLeast(1)
        val settingColumns = idp.numFolderColumns[InvariantDeviceProfile.INDEX_DEFAULT]
        val settingRows = idp.numFolderRows[InvariantDeviceProfile.INDEX_DEFAULT]
        val folder = FolderGridOrganizer(settingColumns, settingRows).setContentSize(count)

        // How many icons and their labels fit side by side, up to the Folder settings.
        val metrics = resources.displayMetrics
        val iconWidth = idp.iconSize[InvariantDeviceProfile.INDEX_DEFAULT] * metrics.density
        val iconHeight = iconWidth +
            idp.iconTextSize[InvariantDeviceProfile.INDEX_DEFAULT] * metrics.scaledDensity * 2
        val maxColumns = minOf(fitting(measuredWidth, iconWidth), settingColumns)
        val maxRows = minOf(fitting(measuredHeight, iconHeight), settingRows)

        var x = minOf(folder.countX, maxColumns)
        var y = minOf(folder.countY, maxRows)
        if (x * y < count) y = minOf(maxRows, (count + x - 1) / x)
        if (x * y < count) x = minOf(maxColumns, (count + y - 1) / y)
        return x.coerceAtLeast(1) to y.coerceAtLeast(1)
    }

    private fun fitting(available: Int, each: Float): Int = if (available <= 0 || each <= 0f) Int.MAX_VALUE else (available / each).toInt().coerceAtLeast(1)

    private val pageSize get() = columns * rows
    private val pageCount: Int
        get() {
            if (hasWidgets) return 1
            val slots = childCount + if (gapRank != null) 1 else 0
            return ((slots + pageSize - 1) / pageSize).coerceAtLeast(1)
        }
    private val currentPage get() = if (width == 0) 0 else (scrollX + width / 2) / width
    private val hasWidgets get() = group.getContents().any { it is LauncherAppWidgetInfo }
    private val contentRows: Int
        get() = if (hasWidgets) {
            group.getContents().maxOfOrNull { it.cellY + it.spanY.coerceAtLeast(1) } ?: 0
        } else {
            rows
        }
    private val cellHeight get() = height / rows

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
            val spanX = item?.let(::itemSpanX) ?: 1
            val spanY = item?.let(::itemSpanY) ?: 1
            (child.layoutParams as? CellLayoutLayoutParams)?.apply {
                item?.let {
                    setCellX(it.cellX)
                    setTmpCellX(it.cellX)
                    setCellY(it.cellY)
                    setTmpCellY(it.cellY)
                }
                cellHSpan = spanX
                cellVSpan = spanY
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
            val slot = gapRank?.let { if (index >= it) index + 1 else index } ?: index
            val page = if (hasWidgets) 0 else slot / pageSize
            val onPage = if (hasWidgets) slot else slot % pageSize
            val (cellX, cellY) = item?.let { cellPosition(onPage, it) }
                ?: (onPage % columns to onPage / columns)
            val spanX = item?.let(::itemSpanX) ?: 1
            val spanY = item?.let(::itemSpanY) ?: 1
            val x = page * (r - l) + cellX * childWidth
            val y = cellY * childHeight
            child.layout(x, y, x + childWidth * spanX, y + childHeight * spanY)
        }
        scrollTo(scrollX, scrollY)
    }

    private fun maxScrollY(): Int = ((contentRows - rows).coerceAtLeast(0)) * cellHeight

    override fun scrollTo(x: Int, y: Int) {
        super.scrollTo(x.coerceIn(0, (pageCount - 1) * width), y.coerceIn(0, maxScrollY()))
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> startGesture(event)
            MotionEvent.ACTION_MOVE -> if (!draggingContent && !draggingPage) detectSwipe(event)
        }
        return draggingContent || draggingPage
    }

    private fun startGesture(event: MotionEvent) {
        scroller.forceFinished(true)
        downX = event.x
        downY = event.y
        lastY = event.y
        downScrollX = scrollX
        draggingContent = false
        draggingPage = false
    }

    private fun detectSwipe(event: MotionEvent) {
        val dx = abs(event.x - downX)
        val dy = abs(event.y - downY)
        if (pageCount > 1 && dx > touchSlop && dx > dy) {
            draggingPage = true
        } else if (dy > touchSlop && maxScrollY() > 0) {
            draggingContent = true
        } else {
            return
        }
        cancelLongPress()
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun cancelLongPress() {
        super.cancelLongPress()
        longPress.cancelLongPress()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Only touches no child took arrive here, so this never steals an icon's long press.
        longPress.onTouchEvent(event)
        // A swipe that starts between the icons comes straight here.
        if (!draggingContent && !draggingPage) {
            val handled = super.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> startGesture(event)
                MotionEvent.ACTION_MOVE -> detectSwipe(event)
            }
            return handled || pageCount > 1
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (draggingPage) {
                scrollTo(downScrollX + (downX - event.x).toInt(), scrollY)
            } else {
                val delta = (lastY - event.y).toInt()
                lastY = event.y
                scrollTo(0, scrollY + delta)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (draggingPage) {
                    val start = downScrollX / width.coerceAtLeast(1)
                    val moved = scrollX - downScrollX
                    snapToPage(
                        when {
                            moved > width * PAGE_EDGE_FACTOR -> start + 1
                            moved < -width * PAGE_EDGE_FACTOR -> start - 1
                            else -> start
                        },
                    )
                }
                draggingContent = false
                draggingPage = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    /** A folder's shape and colour, with the opacity and outline from the Groups settings. */
    private fun areaBackground(context: Context): Drawable {
        val prefs = PreferenceManager2.getInstance(context)
        val shape = DrawableTokens.RoundRectFolder.resolve(context).mutate() as GradientDrawable
        val alpha = (prefs.groupBackgroundOpacity.firstCached() * 255).toInt()
        shape.setColor(ColorUtils.setAlphaComponent(resolveFolderBackgroundColor(context), alpha))
        if (prefs.groupOutline.firstCached()) {
            val width = (OUTLINE_WIDTH_DP * resources.displayMetrics.density).toInt().coerceAtLeast(1)
            shape.setStroke(width, Color.WHITE)
        }
        return shape
    }

    private companion object {
        const val GAP_DELAY_MS = 250L
        const val GAP_ANIMATION_MS = 230L
        const val MERGE_RADIUS_FACTOR = 0.3f
        const val PAGE_EDGE_FACTOR = 0.2f
        const val PAGE_DELAY_MS = 500L
        const val DOT_RADIUS_DP = 2.5f
        const val OUTLINE_WIDTH_DP = 1.5f
    }
}
