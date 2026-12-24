package app.lawnchair.folder

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Lunch Heir: draws a group inline. The group's children fill the cells the group spans, row by
 * row; children that do not fit are hidden rather than overlapping.
 */
class GroupView(
    context: Context,
    val group: GroupInfo,
    private val childInflater: (WorkspaceItemInfo, ViewGroup) -> View,
) : ViewGroup(context), DraggableView {

    private val refreshPosted = AtomicBoolean(false)
    private val pendingContents = AtomicReference<List<WorkspaceItemInfo>?>(null)
    private val contentsChangedListener = CollectionInfo.ContentsChangedListener { contents ->
        pendingContents.set(contents)
        scheduleContentsRefresh()
    }

    init {
        tag = group
        clipChildren = false
        clipToPadding = false
    }

    private fun scheduleContentsRefresh() {
        if (refreshPosted.compareAndSet(false, true)) {
            post {
                val contents = pendingContents.getAndSet(null)
                refreshPosted.set(false)
                if (isAttachedToWindow && contents != null) bindContents(contents)
                if (pendingContents.get() != null) scheduleContentsRefresh()
            }
        }
    }

    fun bindContents(contents: List<WorkspaceItemInfo> = group.getAppContents().toList()) {
        removeAllViews()
        contents.forEach { item ->
            val child = childInflater(item, this)
            child.setOnLongClickListener { performLongClick() }
            addView(child)
        }
        requestLayout()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pendingContents.set(null)
        refreshPosted.set(false)
        group.addContentsChangedListener(contentsChangedListener)
        bindContents(group.getAppContents().toList())
    }

    override fun onDetachedFromWindow() {
        pendingContents.set(null)
        refreshPosted.set(false)
        group.removeContentsChangedListener(contentsChangedListener)
        super.onDetachedFromWindow()
    }

    override fun getViewType(): Int = DraggableView.DRAGGABLE_ICON

    fun startLongPressAction() = GroupLongPress.startLongPressAction(this)

    override fun getWorkspaceVisualDragBounds(bounds: Rect) {
        bounds.set(0, 0, width, height)
    }

    private val columns get() = group.spanX.coerceAtLeast(1)
    private val rows get() = group.spanY.coerceAtLeast(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val cellWidth = width / columns
        val cellHeight = height / rows
        val visibleCells = columns * rows
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (index >= visibleCells) {
                child.visibility = View.GONE
                continue
            }
            // A group's span can grow after population or a resize. Restore children hidden by a
            // previous, smaller span before measuring them again.
            child.visibility = View.VISIBLE
            child.measure(
                MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cellHeight, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cellWidth = (r - l) / columns
        val cellHeight = (b - t) / rows
        for (index in 0 until childCount.coerceAtMost(columns * rows)) {
            val x = index % columns * cellWidth
            val y = index / columns * cellHeight
            getChildAt(index).layout(x, y, x + cellWidth, y + cellHeight)
        }
    }
}
