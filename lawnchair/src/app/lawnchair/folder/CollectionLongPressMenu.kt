package app.lawnchair.folder

import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.views.OptionsPopupView

/** One contextual action list shared by native Folders and always-open Areas. */
internal object CollectionLongPressMenu {

    internal enum class Action {
        COVER_MODE,
        CONVERT_TO_AREA,
        CONVERT_TO_FOLDER,
        AUTO_ADD_APPS,
        UNINSTALL_CONTENTS,
    }

    internal fun actions(isFolder: Boolean): List<Action> = buildList {
        if (isFolder) add(Action.COVER_MODE)
        add(if (isFolder) Action.CONVERT_TO_AREA else Action.CONVERT_TO_FOLDER)
        add(Action.AUTO_ADD_APPS)
        add(Action.UNINSTALL_CONTENTS)
    }

    fun buildOptions(
        launcher: Launcher,
        collection: CollectionInfo,
        folderIcon: FolderIcon? = null,
    ): List<OptionsPopupView.OptionItem> {
        val folder = collection as? FolderInfo
        return actions(folder != null).map { action ->
            when (action) {
                Action.COVER_MODE -> {
                    val icon = checkNotNull(folderIcon)
                    OptionsPopupView.OptionItem(
                        launcher,
                        if (FolderCoverMode.isEnabled(checkNotNull(folder))) {
                            R.string.disable_cover_mode
                        } else {
                            R.string.enable_cover_mode
                        },
                        R.drawable.ic_apps,
                        StatsLogManager.LauncherEvent.IGNORE,
                    ) {
                        icon.toggleCoverMode()
                        true
                    }
                }

                Action.CONVERT_TO_AREA -> OptionsPopupView.OptionItem(
                    launcher,
                    R.string.folder_make_group,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    GroupPromotion.promote(launcher, checkNotNull(folder))
                    true
                }

                Action.CONVERT_TO_FOLDER -> OptionsPopupView.OptionItem(
                    launcher,
                    R.string.group_convert_to_folder,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    CollectionConversion.toFolder(launcher, collection.id)
                    true
                }

                Action.AUTO_ADD_APPS -> OptionsPopupView.OptionItem(
                    launcher,
                    R.string.smart_collection_auto_add,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    SmartRuleDialog.show(launcher, collection, launcher.modelWriter)
                    true
                }

                Action.UNINSTALL_CONTENTS -> OptionsPopupView.OptionItem(
                    launcher,
                    R.string.smart_collection_uninstall_contents,
                    R.drawable.ic_apps,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    CollectionUninstall.show(launcher, collection)
                    true
                }
            }
        }
    }

    internal fun shouldStartDrag(distanceDragged: Double, threshold: Int): Boolean =
        distanceDragged > threshold
}
