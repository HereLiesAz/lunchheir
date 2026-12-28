package app.lawnchair.folder

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import com.android.launcher3.AppWidgetResizeFrame
import com.android.launcher3.CellLayout
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.views.OptionsPopupView

/** Gives an Area the shared native collection menu without sacrificing whole-Area drag behavior. */
object GroupLongPress {

    /** Opens the menu; null, for a plain drag, when the Area is not on the home screen. */
    fun startLongPressAction(groupView: GroupView): DragOptions.PreDragCondition? {
        if (groupView.group.container != com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP) {
            return null
        }
        val launcher = Launcher.getLauncher(groupView.context)
        val bounds = Rect()
        launcher.dragLayer.getDescendantRectRelativeToSelf(groupView, bounds)
        val popup = OptionsPopupView.show<Launcher>(
            launcher,
            RectF(bounds),
            CollectionLongPressMenu.buildOptions(launcher, groupView.group),
            true,
        ) ?: return null

        val threshold = groupView.resources.getDimensionPixelSize(
            R.dimen.deep_shortcuts_start_drag_threshold,
        )
        return object : DragOptions.PreDragCondition {
            override fun shouldStartDrag(distanceDragged: Double) = CollectionLongPressMenu.shouldStartDrag(distanceDragged, threshold)

            override fun onPreDragStart(dragObject: DropTarget.DragObject) {
                groupView.visibility = View.INVISIBLE
            }

            override fun onPreDragEnd(dragObject: DropTarget.DragObject, dragStarted: Boolean) {
                groupView.visibility = View.VISIBLE
                if (dragStarted) {
                    popup.close(true)
                } else {
                    // Held and let go: resize handles, as for a widget.
                    groupView.post { showResizeFrame(launcher, groupView) }
                }
            }
        }
    }

    fun showResizeFrame(launcher: Launcher, groupView: GroupView) {
        val cellLayout = groupView.parent?.parent as? CellLayout ?: return
        AppWidgetResizeFrame.showForArea(groupView, cellLayout)
    }
}
