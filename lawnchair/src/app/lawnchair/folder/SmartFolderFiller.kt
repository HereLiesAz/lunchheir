package app.lawnchair.folder

import android.content.Context
import app.lawnchair.flowerpot.Flowerpot
import android.content.pm.LauncherApps
import android.os.UserHandle
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.WorkspaceItemInfo

/**
 * Files a newly installed app into every smart folder whose [SmartRule] accepts it.
 * Runs on the model thread from the package-added task.
 */
object SmartFolderFiller {

    fun addNewlyInstalledApp(
        context: Context,
        packageName: String,
        user: UserHandle,
        writer: ModelWriter,
        dataModel: BgDataModel,
    ) {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        val activity = launcherApps.getActivityList(packageName, user).firstOrNull() ?: return
        val appInfo = AppInfo(context, activity, user)
        val facts = AppFacts(
            packageName = packageName,
            label = activity.label?.toString().orEmpty(),
            playCategory = activity.applicationInfo.category,
            flowerpotCategory = flowerpotCategoryOf(context, appInfo),
        )

        val folders = mutableListOf<FolderInfo>()
        synchronized(dataModel) {
            dataModel.itemsIdMap.forEach { if (it is FolderInfo) folders.add(it) }
        }
        for (folder in folders) {
            val rule = SmartRule.fromJson(folder.smartRule) ?: continue
            if (!rule.accepts(facts)) continue
            val have = folder.getContents().filterIsInstance<WorkspaceItemInfo>()
                .mapNotNull { it.targetPackage }
                .toSet()
            if (packageName in have) continue
            val workspaceItem = appInfo.makeWorkspaceItem(context)
            folder.add(workspaceItem)
            val index = folder.getContents().size - 1
            writer.addOrMoveItemInDatabase(workspaceItem, folder.id, 0, index % 4, index / 4)
        }
    }

    /** The Flowerpot category of [app], or null when Flowerpot has none or fails. */
    fun flowerpotCategoryOf(context: Context, app: AppInfo): String? = runCatching {
        Flowerpot.Manager.getInstance(context).categorizeApps(listOf(app)).keys.firstOrNull()
    }.getOrNull()
}
