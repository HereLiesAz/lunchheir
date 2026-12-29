package app.lawnchair.folder

import app.lawnchair.gestures.folder.FolderLongPress
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.views.OptionsPopupView

/** One contextual action list shared by native Folders and always-open Areas. */
object CollectionLongPressMenu {

    enum class Action {
        CUSTOMIZE,
        RENAME,
        CONVERT_TO_AREA,
        CONVERT_TO_FOLDER,
        AUTO_ADD_APPS,
        UNINSTALL_CONTENTS,
    }

    fun actions(isFolder: Boolean): List<Action> = buildList {
        // A Folder is renamed in its Customize sheet; an Area has none.
        add(if (isFolder) Action.CUSTOMIZE else Action.RENAME)
        add(if (isFolder) Action.CONVERT_TO_AREA else Action.CONVERT_TO_FOLDER)
        add(Action.AUTO_ADD_APPS)
        add(Action.UNINSTALL_CONTENTS)
    }

    /** The popup rows for [collection]. A Folder needs its [folderIcon], which Customize acts on. */
    fun buildOptions(
        launcher: Launcher,
        collection: CollectionInfo,
        folderIcon: FolderIcon? = null,
    ): List<OptionsPopupView.OptionItem> {
        val folder = collection as? FolderInfo
        return actions(folder != null).map { action ->
            when (action) {
                Action.CUSTOMIZE -> {
                    val icon = checkNotNull(folderIcon)
                    OptionsPopupView.OptionItem(
                        launcher,
                        R.string.action_customize,
                        R.drawable.ic_edit,
                        StatsLogManager.LauncherEvent.IGNORE,
                    ) {
                        FolderLongPress.showCustomizeSheet(launcher, icon)
                        true
                    }
                }

                Action.RENAME -> OptionsPopupView.OptionItem(
                    launcher,
                    R.string.group_rename,
                    R.drawable.ic_edit,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    rename(launcher, collection)
                    true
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
                    val anchor = folderIcon ?: launcher.workspace.getGroupViewById(collection.id)
                    anchor?.let { SmartRuleDialog.show(it, collection, launcher.modelWriter) }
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

    private fun rename(launcher: Launcher, area: CollectionInfo) {
        CollectionSheets.askText(
            launcher,
            R.string.group_rename,
            R.string.group_name_hint,
            initial = area.title?.toString().orEmpty(),
            allowBlank = true,
        ) { name ->
            area.title = name
            launcher.modelWriter.updateItemInDatabase(area)
            launcher.workspace.getGroupViewById(area.id)?.refreshTitle()
        }
    }

    fun shouldStartDrag(distanceDragged: Double, threshold: Int): Boolean = distanceDragged > threshold
}
