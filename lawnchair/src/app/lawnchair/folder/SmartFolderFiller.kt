package app.lawnchair.folder

import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserHandle
import app.lawnchair.flowerpot.Flowerpot
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache

/**
 * Files a newly installed app into every smart folder or group whose [SmartRule] accepts it.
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

        val collections = mutableListOf<CollectionInfo>()
        synchronized(dataModel) {
            dataModel.itemsIdMap.forEach { if (it is FolderInfo || it is GroupInfo) collections.add(it as CollectionInfo) }
        }
        for (collection in collections) {
            val rule = SmartRule.fromJson(smartRuleOf(collection)) ?: continue
            if (!rule.accepts(facts)) continue
            val have = collection.getContents().filterIsInstance<WorkspaceItemInfo>()
                .mapNotNull { it.targetPackage }
                .toSet()
            if (packageName in have) continue
            val index = collection.getContents().size
            // A group shows only the cells it spans: a full one cannot take more.
            if (collection is GroupInfo && index >= collection.spanX * collection.spanY) continue
            val workspaceItem = appInfo.makeWorkspaceItem(context)
            collection.add(workspaceItem)
            val columns = if (collection is GroupInfo) collection.spanX.coerceAtLeast(1) else 4
            writer.addOrMoveItemInDatabase(workspaceItem, collection.id, 0, index % columns, index / columns)
        }
    }

    private fun smartRuleOf(collection: CollectionInfo): String? = when (collection) {
        is FolderInfo -> collection.smartRule
        is GroupInfo -> collection.smartRule
        else -> null
    }

    /** An installed launchable app with what the rules know about it. */
    class Installed(val facts: AppFacts, val info: AppInfo)

    fun packagesIn(folder: FolderInfo): Set<String> = folder.getContents().filterIsInstance<WorkspaceItemInfo>()
        .mapNotNull { it.targetPackage }
        .toSet()

    /** Every launchable app of every profile, once per package. */
    fun installedApps(context: Context): List<Installed> {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val seen = mutableSetOf<String>()
        val result = mutableListOf<Installed>()
        for (user in UserCache.getInstance(context).userProfiles) {
            for (activity in launcherApps.getActivityList(null, user)) {
                val packageName = activity.componentName.packageName
                if (!seen.add(packageName)) continue
                val info = AppInfo(context, activity, user)
                val facts = AppFacts(
                    packageName = packageName,
                    label = activity.label?.toString().orEmpty(),
                    playCategory = activity.applicationInfo.category,
                    flowerpotCategory = flowerpotCategoryOf(context, info),
                )
                result.add(Installed(facts, info))
            }
        }
        return result
    }

    /** Puts [apps] into [folder] and saves them. */
    fun addApps(context: Context, folder: FolderInfo, writer: ModelWriter?, apps: List<Installed>) {
        for (app in apps) {
            val item = app.info.makeWorkspaceItem(context)
            folder.add(item)
            val index = folder.getContents().size - 1
            writer?.addOrMoveItemInDatabase(item, folder.id, 0, index % 4, index / 4)
        }
    }

    /** Adds every installed app that [folder]'s rule accepts and that is not in it yet. */
    fun fillFolder(context: Context, folder: FolderInfo, writer: ModelWriter?) {
        val rule = SmartRule.fromJson(folder.smartRule) ?: return
        val have = packagesIn(folder)
        addApps(context, folder, writer, installedApps(context).filter { it.facts.packageName !in have && rule.accepts(it.facts) })
    }

    /** The Flowerpot category of [app], or null when Flowerpot has none or fails. */
    fun flowerpotCategoryOf(context: Context, app: AppInfo): String? = runCatching {
        Flowerpot.Manager.getInstance(context).categorizeApps(listOf(app)).keys.firstOrNull()
    }.getOrNull()
}
