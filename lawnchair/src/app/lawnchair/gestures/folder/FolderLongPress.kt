package app.lawnchair.gestures.folder

import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.lawnchair.folder.CollectionLongPressMenu
import app.lawnchair.override.CustomizeFolderDialog
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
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
            override fun shouldStartDrag(distanceDragged: Double) = CollectionLongPressMenu.shouldStartDrag(distanceDragged, threshold)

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

    /** Upstream's folder customisation sheet: name and cover mode. */
    fun showCustomizeSheet(launcher: Launcher, folderIcon: FolderIcon) {
        val folderInfo = folderIcon.mInfo
        AbstractFloatingView.closeAllOpenViews(launcher)
        ComposeBottomSheet.show(
            context = launcher,
        ) {
            var title by remember { mutableStateOf(folderInfo.title?.toString() ?: "") }
            var coverMode by remember { mutableStateOf(FolderCoverMode.isEnabled(folderInfo)) }
            val icon = remember(coverMode) {
                val folderSize = launcher.deviceProfile.folderIconSizePx
                val outObj = Array<Any?>(1) { null }
                if (coverMode) {
                    // render differently for instant preview
                    val coverItem = folderIcon.mInfo.getContents().firstOrNull() as? WorkspaceItemInfo
                    coverItem?.newIcon(launcher)
                } else {
                    Utilities.loadFullDrawableWithoutTheme(launcher, folderInfo, folderSize, folderSize, outObj)
                }
            }

            DisposableEffect(Unit) {
                onDispose {
                    if (title != (folderInfo.title?.toString() ?: "")) {
                        folderInfo.setTitle(title, launcher.modelWriter)
                        folderIcon.onTitleChanged(title)
                        folderIcon.folder?.reapplyItemInfo()
                    }
                }
            }

            CustomizeFolderDialog(
                icon = {
                    AndroidView(
                        factory = { context ->
                            ImageView(context).apply {
                                scaleType = ImageView.ScaleType.FIT_CENTER
                            }
                        },
                        update = { imageView ->
                            imageView.setImageDrawable(
                                if (icon is AdaptiveIconDrawable) {
                                    LayerDrawable(
                                        arrayOf(
                                            icon.background,
                                            icon.foreground,
                                        ),
                                    )
                                } else {
                                    icon
                                },
                            )
                        },
                        modifier = Modifier.size(54.dp),
                    )
                },
                title = title,
                coverMode = coverMode,
                onTitleChange = { title = it },
                onCoverModeChange = {
                    coverMode = it
                    folderInfo.setOption(FolderInfo.FLAG_COVER_MODE, it, launcher.modelWriter)
                    folderIcon.updateCoverMode()
                },
            )
        }
    }
}
