package app.lawnchair.folder

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.lawnchair.gestures.folder.FolderLongPress
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.drawable.DrawableTokens
import app.lawnchair.util.resolveFolderBackgroundColor
import com.android.launcher3.Alarm
import com.android.launcher3.AppWidgetResizeFrame
import com.android.launcher3.BubbleTextView
import com.android.launcher3.CellLayout
import com.android.launcher3.CheckLongPressHelper
import com.android.launcher3.DragSource
import com.android.launcher3.DropTarget
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.R
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderGridOrganizer
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.FolderPagedView
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.Themes
import com.android.launcher3.views.ActivityContext
import com.android.launcher3.views.OptionsPopupView
import com.android.launcher3.widget.LauncherAppWidgetHostView
import com.android.launcher3.widget.PendingAddWidgetInfo

/**
 * Lunch Heir: draws a group inline. The workspace span is the viewport. Its pages are the ones an
 * open Folder uses ([FolderPagedView]): the same grid of cells, paging, move-out-of-the-way
 * animation, folder-creation ring and hosted widget resizing. The grid is the one a Folder of the
 * same size would open to (Folder settings), reshaped to what the span can show. An Area holding
 * widgets uses the workspace cells it covers, since widget sizes are measured in them. A footer
 * under the pages carries the page dots and the name, which opens the menu.
 *
 * Saved child positions are always in covered cells ([footprintColumns]), whatever is drawn.
 */
class GroupView(context: Context, val group: GroupInfo) :
    FrameLayout(context),
    DraggableView,
    DragSource,
    DragController.DragListener,
    FolderPagedView.Host {

    // Fires ahead of the Workspace's own long press, which would otherwise open the
    // wallpaper menu over an Area.
    private val longPress = CheckLongPressHelper(this) { performLongClick() }
    private var draggedChild: View? = null
    private var draggedItem: ItemInfo? = null
    private var draggedRank = -1
    private var dropCommittedForSource = false

    /** The item views in rank order; [pages] lays them out. */
    private val views = ArrayList<View>()
    internal val pages: FolderPagedView
    private var grid = 0 to 0
    private var arrangeNeeded = true

    /** Whether [pages] is holding an empty cell open for a drag, and which. */
    private var previewing = false
    private var emptyRank = 0
    private var targetRank = -1
    private val reorderAlarm = Alarm(Looper.getMainLooper())
    private val pageAlarm = Alarm(Looper.getMainLooper())
    private var pendingPage: Int? = null
    private val merge = CollectionMerge.Hover()

    private val title: TextView by lazy { findViewById(R.id.area_title) }

    init {
        tag = group
        clipChildren = true
        setWillNotDraw(false)
        background = areaBackground(context)
        LayoutInflater.from(context).inflate(R.layout.area_content, this)
        pages = findViewById(R.id.folder_content)
        pages.setHost(this, this)

        refreshTitle()
        title.setTextColor(Themes.getAttrColor(context, R.attr.workspaceTextColor))
        title.setOnClickListener(::showMenu)
        // Held, the name picks the Area up, as the rest of its empty space does.
        title.setOnLongClickListener { performLongClick() }
    }

    fun refreshTitle() {
        title.text = group.title?.takeUnless { it.isBlank() } ?: context.getString(R.string.group_untitled)
    }

    /** The menu a long press opens, pointing at the name. */
    private fun showMenu(anchor: View) {
        val launcher = Launcher.getLauncher(context)
        val bounds = Rect()
        launcher.dragLayer.getDescendantRectRelativeToSelf(anchor, bounds)
        OptionsPopupView.show<Launcher>(
            launcher,
            RectF(bounds),
            CollectionLongPressMenu.buildOptions(launcher, group),
            true,
        )
    }

    val itemViews: List<View> get() = views.toList()

    /** An Area of one cell has no room to show anything inline, so it is turned into a Folder. */
    fun becomeFolderIfOneCell() {
        if (isOneCell(group)) CollectionConversion.toFolder(context, group.id)
    }

    // Also catches one saved that way, however it got there.
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { if (isAttachedToWindow) becomeFolderIfOneCell() }
    }

    fun addItemView(view: View, rank: Int = views.size) {
        (view.parent as? ViewGroup)?.removeView(view)
        views.remove(view)
        views.add(rank.coerceIn(0, views.size), view)
        rearrange()
    }

    private fun removeItemView(view: View) {
        views.remove(view)
        pages.removeItem(view)
        rearrange()
    }

    private fun rearrange() {
        previewing = false
        arrangeNeeded = true
        requestLayout()
        if (width > 0 && height > 0) {
            arrange(views)
        }
    }

    private fun arrange(list: List<View?>) {
        if (measuredWidth <= 0 || measuredHeight <= 0) return
        // Inflated views arrive with whatever params their inflater gave them.
        list.filterNotNull().forEach {
            if (it.layoutParams !is CellLayoutLayoutParams) it.layoutParams = CellLayoutLayoutParams(0, 0, 1, 1)
        }
        grid = pageGrid(list.size)
        pages.setOrganizer(FolderGridOrganizer(grid.first, grid.second))
        pages.arrangeChildren(list)
        // The model loads collection items at low resolution; an Area shows all of them.
        list.forEach { (it as? BubbleTextView)?.verifyHighRes() }
        arrangeNeeded = false
    }

    override fun getViewType(): Int = DraggableView.DRAGGABLE_ICON

    // FolderPagedView.Host

    override fun getInfo(): CollectionInfo = group

    override fun isLayoutRtl(): Boolean = layoutDirection == LAYOUT_DIRECTION_RTL

    override fun getIconsInReadingOrder(): ArrayList<View> = ArrayList(views)

    override fun getActivityContext(): ActivityContext = ActivityContext.lookupContext(context)

    // CellLayout divides the page between its cells.
    override fun sizePage(page: CellLayout) = page.setCellDimensions(-1, -1)

    override fun persistResizedItems() {
        Launcher.getLauncher(context).modelWriter.persistCollectionItemsInDatabase(
            group,
            group.getContents(),
            group.id,
            0,
            footprintColumns,
            false,
            true,
        ) { requestLayout() }
    }

    // A single page has nothing to swipe to, so swipes on it belong to the Workspace.
    override fun consumesTouch(): Boolean = pages.pageCount > 1

    fun startLongPressAction() = GroupLongPress.startLongPressAction(this)

    /**
     * Starts an ordinary Lawnchair workspace drag for an Area child. The model keeps its original
     * contents until a successful drop commits; cancellation only has to restore the child view.
     */
    fun startChildDrag(child: View): Boolean {
        if (draggedChild != null || child !in views) return false
        val item = child.tag as? ItemInfo ?: return false
        if (item !is WorkspaceItemInfo && item !is FolderInfo &&
            item !is LauncherAppWidgetInfo
        ) {
            return false
        }
        val launcher = Launcher.getLauncher(context)
        draggedChild = child
        draggedItem = item
        draggedRank = views.indexOf(child)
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
        // As in a Folder: the cell stays empty, for the others to move into.
        views.remove(child)
        pages.removeItem(child)
        previewing = true
        emptyRank = draggedRank
    }

    override fun onDragEnd() {
        Launcher.getLauncher(context).dragController.removeDragListener(this)
        // A long-press popup can cancel before the drag threshold, and a drag can end without a
        // drop target. Both paths may skip onDropCompleted, so restore any detached child here.
        draggedChild?.let { restoreChildAfterUncompletedDrag(it, draggedRank) }
        endDragPreview(completing = false)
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
                        rearrange()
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

    /** Whoever takes the dragged child saves this Area too, so [onDropCompleted] must not. */
    fun markDropCommittedForExternalMove() {
        dropCommittedForSource = true
    }

    /** Runs once a move out of this Area is saved: the smart rule stops bringing [item] back. */
    fun onExternalChildMoveCommitted(item: ItemInfo) {
        requestLayout()
        updateSmartRuleForItem(item, excluded = true, Launcher.getLauncher(context))
    }

    fun getDraggedChildView(): View? = draggedChild

    internal fun restoreChildAfterUncompletedDrag(child: View, rank: Int) {
        if (child !in views) addItemView(child, rank)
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
        child.setOnLongClickListener { startChildDrag(child) }
        addItemView(child, rank)
        (child as? LauncherAppWidgetHostView)?.let {
            // The frame measures against the page the widget is on, once it is laid out.
            post { AppWidgetResizeFrame.showForWidget(it, pages) }
        }
    }

    fun removeCommittedChild(child: View) {
        if (child in views) removeItemView(child)
    }

    /**
     * The span a widget from the picker gets here (the larger of its default and minimum), or null
     * if that is wider than the Area.
     */
    fun getWidgetSpanForDrop(info: PendingAddWidgetInfo): IntArray? {
        val spanX = maxOf(info.spanX, info.minSpanX, 1)
        val spanY = maxOf(info.spanY, info.minSpanY, 1)
        if (spanX > footprintColumns) return null
        return intArrayOf(spanX, spanY)
    }

    /**
     * Gives a drag over this Area the folder behaviour: holding over the middle of an icon offers a
     * folder of the two, holding elsewhere moves the icons out of the way.
     */
    fun onDragOverArea(dragObject: DropTarget.DragObject, launcher: Launcher) {
        if (!acceptsDrop(dragObject.dragInfo)) return
        val (x, y) = localPoint(dragObject, launcher)
        dragOverPoint(x, y, dragObject.dragInfo, launcher)
    }

    internal fun dragOverPoint(x: Int, y: Int, dragged: ItemInfo, launcher: Launcher) {
        if (!previewing) {
            // An empty cell at the end, as a Folder opens with for a drag from outside.
            val others = views.filterNot { it === draggedChild }
            arrange(others + null)
            previewing = true
            emptyRank = others.size
            targetRank = -1
        }
        turnPageNearEdge(x)
        val page = pages.currentCellLayout ?: return

        val rank = pages.findNearestArea(x, y)
        val stepAside = Runnable {
            pages.realTimeReorder(emptyRank, rank)
            emptyRank = rank
        }
        val offered = !hasWidgets &&
            merge.update(
                launcher,
                page,
                x,
                y,
                isLayoutRtl(),
                { target ->
                    val info = target.tag as? ItemInfo
                    info != null && target !== draggedChild &&
                        CollectionMerge.canMerge(group, info, dragged, isDraggedChild(dragged)) { null }
                },
                stepAside,
            )
        if (offered) {
            reorderAlarm.cancelAlarm()
            targetRank = -1
            return
        }

        if (rank != targetRank) {
            targetRank = rank
            reorderAlarm.cancelAlarm()
            reorderAlarm.setOnAlarmListener { stepAside.run() }
            reorderAlarm.setAlarm(REORDER_DELAY_MS)
        }
    }

    /**
     * Stops reacting to a drag. When a drop is [completing] here, the empty cell and merge target
     * are kept for [onDrop].
     */
    fun endDragPreview(completing: Boolean) {
        reorderAlarm.cancelAlarm()
        pageAlarm.cancelAlarm()
        pendingPage = null
        targetRank = -1
        if (completing) {
            // Not every drop reaches onDrop: a widget or shortcut still to be configured doesn't.
            post { if (previewing) endDragPreview(completing = false) }
            return
        }
        merge.clear()
        if (previewing) {
            previewing = false
            pages.completePendingPageChanges()
            arrange(views)
        }
    }

    /** Holding a drag at a side turns to the page there, as in a folder. */
    private fun turnPageNearEdge(x: Int) {
        val edge = width * PAGE_EDGE_FACTOR
        val current = pages.nextPage
        val page = when {
            x < edge -> current - 1
            x > width - edge -> current + 1
            else -> current
        }.coerceIn(0, (pages.pageCount - 1).coerceAtLeast(0))
        if (page == current) {
            pageAlarm.cancelAlarm()
            pendingPage = null
        } else if (page != pendingPage) {
            pendingPage = page
            pages.showScrollHint(if (page < current) Folder.SCROLL_LEFT else Folder.SCROLL_RIGHT)
            pageAlarm.cancelAlarm()
            pageAlarm.setOnAlarmListener {
                pendingPage = null
                pages.snapToPage(page)
            }
            pageAlarm.setAlarm(PAGE_DELAY_MS)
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
            merge.clear()
            target.onDrop(dragObject, false)
            rearrange()
            if (fromSelf) persistChildPositions(launcher, remaining, notifyParent = false) { requestLayout() }
            return true
        }

        val rank = remaining.indexOf(targetInfo).coerceAtLeast(0)
        remaining.remove(targetInfo)
        val folder = CollectionMerge.createEmptyFolder(launcher, group.id, targetInfo.cellX, targetInfo.cellY)
        val icon = FolderIcon.inflateFolderAndIcon(R.layout.folder_icon, launcher, this, folder)
        icon.setOnLongClickListener { startChildDrag(icon) }
        merge.handOver()?.let(icon::setFolderBackground)

        val location = Rect()
        val scale = launcher.dragLayer.getDescendantRectRelativeToSelf(target, location)
        views[views.indexOf(target)] = icon
        pages.removeItem(target)
        rearrange()
        // The animation Lawnchair plays when an app is dropped on an app on the Workspace.
        icon.performCreateAnimation(targetInfo, target, item, dragObject, location, scale)

        remaining.add(rank, folder)
        persistChildPositions(launcher, remaining, notifyParent = false) { requestLayout() }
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

    /** Adds a new shortcut, once its Lawnchair creation flow is done, at [rank]. */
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

        reorderAlarm.cancelAlarm()
        pages.completePendingPageChanges()
        val target = merge.target
        if (target != null) return mergeDrop(dragObject, child, target)
        merge.clear()

        val launcher = Launcher.getLauncher(context)
        val insertionRank = if (previewing) emptyRank else views.size
        val orderedItems = orderedItemsForDrop(item, insertionRank)
        attachCommittedChild(child, insertionRank)
        if (dragObject.dragView?.hasDrawn() == true) {
            launcher.dragLayer.animateViewIntoPosition(dragObject.dragView, child, null)
        } else {
            releaseDragView(dragObject, null)
        }
        val sourceView = dragObject.dragSource as? GroupView
        val sourceFolder = dragObject.dragSource as? Folder
        if (sourceView != null && sourceView !== this && sourceView.isDraggedChild(item)) {
            val sourceItems = sourceView.group.getContents().filterNot {
                it === item || (item.id != ItemInfo.NO_ID && it.id == item.id)
            }
            launcher.modelWriter.persistCollectionMoveInDatabase(
                sourceView.group,
                sourceItems,
                sourceView.footprintColumns,
                group,
                orderedItems,
                footprintColumns,
            ) {
                if (sourceView.isAttachedToWindow) sourceView.rearrange()
                if (!isAttachedToWindow) launcher.modelWriter.notifyItemModified(group)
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
                footprintColumns,
            ) {
                sourceFolder.onExternalCollectionMoveCommitted(item)
                if (!isAttachedToWindow) launcher.modelWriter.notifyItemModified(group)
                updateSmartRuleForItem(item, excluded = false, launcher)
            }
        } else {
            if (isDraggedChild(item)) {
                dropCommittedForSource = true
            }
            persistChildPositions(launcher, orderedItems, notifyParent = false) {
                if (!isAttachedToWindow) launcher.modelWriter.notifyItemModified(group)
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

    /** Where a drop lands: the cell held open under the drag, else after everything else. */
    fun getInsertionRankForDrop(): Int = if (previewing) emptyRank else views.size

    fun getInsertionCell(): IntArray {
        val rank = getInsertionRankForDrop()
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

    /** The smallest an Area can be resized to: its largest widget has to fit. */
    fun getMinSpanX(): Int = group.getContents().maxOfOrNull(::itemSpanX) ?: 1

    fun getMinSpanY(): Int = group.getContents().maxOfOrNull(::itemSpanY) ?: 1

    /** The height the footer takes from the pages. */
    internal val footerStrip
        get() = resources.getDimensionPixelSize(R.dimen.area_footer_height) +
            resources.getDimensionPixelSize(R.dimen.area_footer_bottom_margin)
    private val footprintColumns get() = group.spanX.coerceAtLeast(1)
    private val hasWidgets get() = views.any { it.tag is LauncherAppWidgetInfo }

    private fun itemSpanX(item: ItemInfo) = if (item is LauncherAppWidgetInfo) item.spanX.coerceAtLeast(1) else 1

    private fun itemSpanY(item: ItemInfo) = if (item is LauncherAppWidgetInfo) item.spanY.coerceAtLeast(1) else 1

    /** Columns and rows of one page holding [size] items. */
    private fun pageGrid(size: Int): Pair<Int, Int> {
        if (hasWidgets) return footprintColumns to group.spanY.coerceAtLeast(1)
        val idp = InvariantDeviceProfile.INSTANCE[context]
        val profile = getActivityContext().deviceProfile
        val count = size.coerceAtLeast(1)
        val settingColumns = idp.numFolderColumns[InvariantDeviceProfile.INDEX_DEFAULT]
        val settingRows = idp.numFolderRows[InvariantDeviceProfile.INDEX_DEFAULT]
        val folder = FolderGridOrganizer(settingColumns, settingRows).setContentSize(count)

        // How many whole icons and labels fit, up to the Folder settings.
        val label = profile.iconTextSizePx * 2
        val iconHeight = profile.iconSizePx + profile.iconDrawablePaddingPx + label
        val maxColumns = minOf((measuredWidth / profile.iconSizePx.coerceAtLeast(1)).coerceAtLeast(1), settingColumns)
        fun rowsIn(height: Int) = minOf((height / iconHeight.coerceAtLeast(1)).coerceAtLeast(1), settingRows)
        val maxRows = rowsIn(measuredHeight - footerStrip)

        var x = minOf(folder.countX, maxColumns)
        var y = minOf(folder.countY, maxRows)
        if (x * y < count) y = minOf(maxRows, (count + x - 1) / x)
        if (x * y < count) x = minOf(maxColumns, (count + y - 1) / y)
        return x.coerceAtLeast(1) to y.coerceAtLeast(1)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        if (!previewing && (arrangeNeeded || grid != pageGrid(views.size))) arrange(views)
        // The footer gets its own strip rather than covering the last row.
        (pages.layoutParams as LayoutParams).bottomMargin = footerStrip
        limitTitle(MeasureSpec.getSize(widthMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** A long name is cut short rather than run into the page dots. */
    private fun limitTitle(width: Int) {
        val dots = findViewById<View>(R.id.folder_page_indicator)
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        dots.measure(unspecified, unspecified)
        val dotsWidth = if (dots.visibility == View.VISIBLE) dots.measuredWidth else 0
        val margins = 2 * resources.getDimensionPixelSize(R.dimen.area_footer_side_margin)
        title.maxWidth = (width - dotsWidth - margins).coerceAtLeast(0)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isOnItem(event.x.toInt(), event.y.toInt()) && !isOnTitle(event)) longPress.onTouchEvent(event)
            }

            else -> longPress.onTouchEvent(event)
        }
        return false
    }

    // The name handles its own presses; arming ours too would answer a hold twice.
    private fun isOnTitle(event: MotionEvent) = Rect().also(title::getHitRect)
        .contains(event.x.toInt(), event.y.toInt())

    private fun isOnItem(x: Int, y: Int): Boolean = views.any {
        val bounds = Rect()
        it.getDrawingRect(bounds)
        it.isDescendantOf(this) &&
            bounds.apply { offsetDescendantRectToMyCoords(it, this) }.contains(x, y)
    }

    private fun View.isDescendantOf(ancestor: View): Boolean = generateSequence(parent) { it.parent }.any { it === ancestor }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept) longPress.cancelLongPress()
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    override fun cancelLongPress() {
        super.cancelLongPress()
        longPress.cancelLongPress()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Only touches no child took arrive here, so this never steals an icon's long press.
        longPress.onTouchEvent(event)
        return super.onTouchEvent(event)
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

    companion object {
        private const val REORDER_DELAY_MS = 250L
        private const val PAGE_EDGE_FACTOR = 0.2f
        private const val PAGE_DELAY_MS = 500L
        private const val OUTLINE_WIDTH_DP = 1.5f

        internal fun isOneCell(group: GroupInfo) = group.container == Favorites.CONTAINER_DESKTOP && group.spanX == 1 && group.spanY == 1

        /** The Area [view] is an item of, if any. */
        @JvmStatic
        fun of(view: View): GroupView? = generateSequence(view.parent) { it.parent }
            .filterIsInstance<GroupView>()
            .firstOrNull()
    }
}
