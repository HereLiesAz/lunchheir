package app.lawnchair.folder

import android.graphics.Rect
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.CellLayout
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.folder.FolderPagedView
import com.android.launcher3.util.TouchController
import kotlin.math.abs

/**
 * Lunch Heir: gives a sideways swipe to a multi-page Area ahead of the Workspace, including one
 * that starts just outside the Area's sides, where a thumb paging it tends to land. Taps and
 * long presses out there still belong to whatever is under the finger.
 */
class GroupPageSwipeController(private val launcher: Launcher) : TouchController {

    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop
    private val reach = (SIDE_REACH_DP * launcher.resources.displayMetrics.density).toInt()
    private var down: MotionEvent? = null
    private val handover = SwipeHandover { forward(it) }
    private var pages: FolderPagedView? = null

    override fun onControllerInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                pages = pagesAt(event.x.toInt(), event.y.toInt())
                if (pages != null) down = MotionEvent.obtain(event)
            }

            MotionEvent.ACTION_MOVE -> {
                val start = down ?: return false
                val dx = abs(event.x - start.x)
                val dy = abs(event.y - start.y)
                if (dx > touchSlop && dx > dy) {
                    // The pages see the gesture from where it began, once the touch is ours.
                    handover.hold(start, event)
                    return true
                }
                if (dy > touchSlop) reset()
            }

            else -> reset()
        }
        return false
    }

    override fun onControllerTouchEvent(event: MotionEvent): Boolean {
        handover.deliver(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            reset()
        }
        return true
    }

    private fun forward(event: MotionEvent) {
        val target = pages ?: return
        val bounds = boundsOf(target)
        val local = MotionEvent.obtain(event)
        local.offsetLocation(-bounds.left.toFloat(), -bounds.top.toFloat())
        target.onTouchEvent(local)
        local.recycle()
    }

    private fun reset() {
        down?.recycle()
        down = null
        handover.clear()
        pages = null
    }

    private fun boundsOf(view: android.view.View): Rect = Rect().also {
        launcher.dragLayer.getDescendantRectRelativeToSelf(view, it)
    }

    private fun pagesAt(x: Int, y: Int): FolderPagedView? {
        val busy = !launcher.isInState(LauncherState.NORMAL) ||
            launcher.dragController.isDragging ||
            AbstractFloatingView.getTopOpenViewWithType(
                launcher,
                AbstractFloatingView.TYPE_ALL and AbstractFloatingView.TYPE_WIDGET_RESIZE_FRAME.inv(),
            ) != null
        if (busy) return null
        val workspace = launcher.workspace
        val page = workspace.getChildAt(workspace.currentPage) as? CellLayout ?: return null
        val cells = page.shortcutsAndWidgets
        return (0 until cells.childCount)
            .asSequence()
            .mapNotNull { cells.getChildAt(it) as? GroupView }
            .filter { it.consumesTouch() && inSwipeZone(boundsOf(it), x, y, reach) }
            .firstOrNull()
            ?.pages
    }

    companion object {
        private const val SIDE_REACH_DP = 24

        /** Whether ([x], [y]) is in [area], widened by [reach] at its sides only. */
        internal fun inSwipeZone(area: Rect, x: Int, y: Int, reach: Int) = x >= area.left - reach && x < area.right + reach && y >= area.top && y < area.bottom
    }
}
