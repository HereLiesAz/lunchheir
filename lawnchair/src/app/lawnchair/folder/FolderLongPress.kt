package app.lawnchair.folder

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.views.OptionsPopupView

/**
 * Home-screen folders use Lawnchair's OptionsPopupView for their contextual actions, then
 * transition into the native drag lifecycle only after the standard pre-drag threshold.
 */
object FolderLongPress {

    fun startLongPressAction(folderIcon: FolderIcon): DragOptions.PreDragCondition? {
        val folderInfo = folderIcon.mInfo
        // App-drawer folders show their own popup and never reach this path.
        if (folderInfo.container == ItemInfo.NO_ID) return null

        val launcher = Launcher.getLauncher(folderIcon.context)
        val bounds = Rect()
        launcher.dragLayer.getDescendantRectRelativeToSelf(folderIcon, bounds)
        val popup = OptionsPopupView.show<Launcher>(
            launcher,
            RectF(bounds),
            CollectionLongPressMenu.buildOptions(launcher, folderInfo, folderIcon),
            true,
        ) ?: return null

        val threshold = folderIcon.resources.getDimensionPixelSize(
            R.dimen.deep_shortcuts_start_drag_threshold,
        )
        return object : DragOptions.PreDragCondition {
            override fun shouldStartDrag(distanceDragged: Double) =
                CollectionLongPressMenu.shouldStartDrag(distanceDragged, threshold)

            override fun onPreDragStart(dragObject: DropTarget.DragObject) {
                folderIcon.setIconVisible(false)
            }

            override fun onPreDragEnd(dragObject: DropTarget.DragObject, dragStarted: Boolean) {
                folderIcon.setIconVisible(true)
                if (dragStarted) {
                    popup.close(true)
                } else {
                    folderIcon.visibility = View.VISIBLE
                }
            }
        }
    }
}
