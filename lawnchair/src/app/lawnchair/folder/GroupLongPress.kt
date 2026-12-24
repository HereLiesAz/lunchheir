package app.lawnchair.folder

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.views.OptionsPopupView

/** Gives an Area a native long-press action without sacrificing whole-Area drag behavior. */
object GroupLongPress {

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
            listOf(
                OptionsPopupView.OptionItem(
                    launcher,
                    R.string.group_convert_to_folder,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    CollectionConversion.toFolder(groupView.context, groupView.group.id)
                    true
                },
                OptionsPopupView.OptionItem(
                    launcher,
                    R.string.smart_collection_uninstall_contents,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    CollectionUninstall.show(launcher, groupView.group)
                    true
                },
                OptionsPopupView.OptionItem(
                    launcher,
                    R.string.smart_collection_auto_add,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    SmartRuleDialog.show(launcher, groupView.group, launcher.modelWriter)
                    true
                },
            ),
            true,
        ) ?: return null

        val threshold = groupView.resources.getDimensionPixelSize(
            R.dimen.deep_shortcuts_start_drag_threshold,
        )
        return object : DragOptions.PreDragCondition {
            override fun shouldStartDrag(distanceDragged: Double) = distanceDragged > threshold

            override fun onPreDragStart(dragObject: DropTarget.DragObject) {
                groupView.visibility = View.INVISIBLE
            }

            override fun onPreDragEnd(dragObject: DropTarget.DragObject, dragStarted: Boolean) {
                groupView.visibility = View.VISIBLE
                if (dragStarted) popup.close(true)
            }
        }
    }
}
