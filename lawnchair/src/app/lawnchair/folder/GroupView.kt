package app.lawnchair.folder

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.ceil
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.model.data.GroupInfo

/**
 * Lunch Heir: draws a group inline. The workspace span is the viewport; children beyond that
 * viewport remain reachable by scrolling inside the Area rather than being hidden.
 */
class GroupView(context: Context, val group: GroupInfo) :
    ViewGroup(context),
    DraggableView {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var draggingContent = false

    init {
        tag = group
        clipChildren = true
        clipToPadding = true
        isVerticalScrollBarEnabled = true
        setWillNotDraw(false)
    }

    override fun getViewType(): Int = DraggableView.DRAGGABLE_ICON

    fun startLongPressAction() = GroupLongPress.startLongPressAction(this)

    override fun getWorkspaceVisualDragBounds(bounds: Rect) {
        bounds.set(0, 0, width, height)
    }

    private val columns get() = group.spanX.coerceAtLeast(1)
    private val rows get() = group.spanY.coerceAtLeast(1)
    private val contentRows get() = ceil(childCount.toDouble() / columns).toInt()
    private val cellHeight get() = height / rows

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val childWidth = width / columns
        val childHeight = height / rows
        for (index in 0 until childCount) {
            getChildAt(index).apply {
                visibility = View.VISIBLE
                measure(
                    MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY),
                )
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val childWidth = (r - l) / columns
        val childHeight = (b - t) / rows
        for (index in 0 until childCount) {
            val x = index % columns * childWidth
            val y = index / columns * childHeight
            getChildAt(index).layout(x, y, x + childWidth, y + childHeight)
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
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingContent = false
            }
        }
        return draggingContent
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastY = event.y
                return true
            }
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
