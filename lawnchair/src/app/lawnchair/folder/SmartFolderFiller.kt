package app.lawnchair.folder

import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserHandle
import app.lawnchair.flowerpot.Flowerpot
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache

/**
 * Identifies an installed package within one Android user/profile.
 *
 * Package names are not globally unique across Android profiles.
 */
data class AppIdentity(val packageName: String, val user: UserHandle)

/**
 * Files apps into smart folders and groups whose [SmartRule] accepts them.
 * Install-time additions run on the model thread from the package-added task.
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
            userSerial = userSerialOf(context, user),
            firstInstallTime = firstInstallTime(context, user, packageName),
        )

        val collections = mutableListOf<CollectionInfo>()
        synchronized(dataModel) {
            dataModel.itemsIdMap.forEach {
                if (it is FolderInfo || it is GroupInfo) collections.add(it as CollectionInfo)
            }
        }
        for (collection in collections) {
            val rule = SmartRule.fromJson(collection.smartRule) ?: continue
            if (!rule.accepts(facts)) continue
            val have = packagesIn(collection)
            if (AppIdentity(packageName, user) in have) continue
            val index = collection.getContents().size
            if (!hasCapacity(collection, index)) continue
            val workspaceItem = appInfo.makeWorkspaceItem(context)
            collection.add(workspaceItem)
            val columns = columnsFor(collection)
            writer.addOrMoveItemInDatabase(workspaceItem, collection.id, 0, index % columns, index / columns)
        }
    }

    private fun columnsFor(collection: CollectionInfo): Int = if (collection is GroupInfo) collection.spanX.coerceAtLeast(1) else 4

    /** An installed launchable app with what the rules know about it. */
    class Installed(val facts: AppFacts, val info: AppInfo) {
        val identity = AppIdentity(facts.packageName, info.user)
    }

    fun packagesIn(collection: CollectionInfo): Set<AppIdentity> = collection.getContents().filterIsInstance<WorkspaceItemInfo>()
        .mapNotNull { item ->
            item.targetPackage?.let { AppIdentity(it, item.user) }
        }
        .toSet()

    /** Every launchable app of every profile, once per package/profile identity. */
    fun installedApps(context: Context): List<Installed> {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val seen = mutableSetOf<AppIdentity>()
        val result = mutableListOf<Installed>()
        for (user in UserCache.getInstance(context).userProfiles) {
            for (activity in launcherApps.getActivityList(null, user)) {
                val packageName = activity.componentName.packageName
                if (!seen.add(AppIdentity(packageName, user))) continue
                val info = AppInfo(context, activity, user)
                val facts = AppFacts(
                    packageName = packageName,
                    label = activity.label?.toString().orEmpty(),
                    playCategory = activity.applicationInfo.category,
                    flowerpotCategory = flowerpotCategoryOf(context, info),
                    userSerial = userSerialOf(context, user),
                    firstInstallTime = firstInstallTime(context, user, packageName),
                )
                result.add(Installed(facts, info))
            }
        }
        return result
    }

    /**
     * Adds [apps] to [collection] and returns exactly the new workspace items.
     * The caller owns any undo/confirmation UX for this batch.
     */
    fun addApps(
        context: Context,
        collection: CollectionInfo,
        writer: ModelWriter?,
        apps: List<Installed>,
    ): List<WorkspaceItemInfo> {
        val added = mutableListOf<WorkspaceItemInfo>()
        val columns = columnsFor(collection)
        for (app in apps) {
            if (app.identity in packagesIn(collection)) continue
            val index = collection.getContents().size
            if (!hasCapacity(collection, index)) break
            val item = app.info.makeWorkspaceItem(context)
            collection.add(item)
            writer?.addOrMoveItemInDatabase(item, collection.id, 0, index % columns, index / columns)
            added.add(item)
        }
        return added
    }

    /**
     * Adds installed apps accepted by a Folder or Area rule. Existing children are never removed.
     */
    fun fillCollection(
        context: Context,
        collection: CollectionInfo,
        writer: ModelWriter?,
    ): List<WorkspaceItemInfo> {
        if (collection !is FolderInfo && collection !is GroupInfo) return emptyList()
        val rule = SmartRule.fromJson(collection.smartRule) ?: return emptyList()
        return fillCollection(context, collection, rule, writer, installedApps(context))
    }

    /** Refreshes every smart Folder and Area from one installed-app snapshot. */
    fun refreshSmartCollections(
        context: Context,
        dataModel: BgDataModel,
        writer: ModelWriter?,
    ): List<WorkspaceItemInfo> {
        val collections = mutableListOf<CollectionInfo>()
        synchronized(dataModel) {
            dataModel.itemsIdMap.forEach {
                if (it is FolderInfo || it is GroupInfo) collections.add(it as CollectionInfo)
            }
        }
        val smartCollections = collections.mapNotNull { collection ->
            SmartRule.fromJson(collection.smartRule)?.let { collection to it }
        }
        if (smartCollections.isEmpty()) return emptyList()

        val installed = installedApps(context)
        return smartCollections.flatMap { (collection, rule) ->
            fillCollection(context, collection, rule, writer, installed)
        }
    }

    private fun fillCollection(
        context: Context,
        collection: CollectionInfo,
        rule: SmartRule,
        writer: ModelWriter?,
        installed: List<Installed>,
    ): List<WorkspaceItemInfo> {
        val candidates = selectMatchingIdentities(
            rule,
            installed.map { it.identity to it.facts },
            packagesIn(collection),
        ).toSet()
        return addApps(context, collection, writer, installed.filter { it.identity in candidates })
    }

    fun shouldRefreshAfterLaunch(itemType: Int): Boolean = itemType == Favorites.ITEM_TYPE_APPLICATION ||
        itemType == Favorites.ITEM_TYPE_DEEP_SHORTCUT ||
        itemType == Favorites.ITEM_TYPE_SHORTCUT

    /** Adds every installed app accepted by [folder]'s rule and returns the inserted items. */
    fun fillFolder(
        context: Context,
        folder: FolderInfo,
        writer: ModelWriter?,
    ): List<WorkspaceItemInfo> = fillCollection(context, folder, writer)

    internal fun selectMatchingIdentities(
        rule: SmartRule,
        candidates: Collection<Pair<AppIdentity, AppFacts>>,
        have: Set<AppIdentity>,
    ): List<AppIdentity> = candidates
        .filter { (identity, facts) -> identity !in have && rule.accepts(facts) }
        .map { it.first }
        .distinct()

    internal fun hasCapacity(collection: CollectionInfo, index: Int): Boolean = collection !is GroupInfo || index < collection.spanX * collection.spanY

    private fun firstInstallTime(context: Context, user: UserHandle, packageName: String): Long? =
        runCatching {
            context.createContextAsUser(user, 0).packageManager.getPackageInfo(packageName, 0).firstInstallTime
        }.getOrNull()

    /** Stable profile identity used by persisted smart-rule exclusions. */
    fun userSerialOf(context: Context, user: UserHandle): Long = UserCache.getInstance(context).getSerialNumberForUser(user)

    /** The Flowerpot category of [app], or null when Flowerpot has none or fails. */
    fun flowerpotCategoryOf(context: Context, app: AppInfo): String? = runCatching {
        Flowerpot.Manager.getInstance(context).categorizeApps(listOf(app)).keys.firstOrNull()
    }.getOrNull()
}
