package app.lawnchair.folder

import android.content.Context
import android.content.pm.LauncherApps
import android.widget.Toast
import com.android.launcher3.R
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import java.util.Collections
import java.util.IdentityHashMap

/** Opens each collection app's profile-correct system details page for user-confirmed removal. */
object CollectionUninstall {
    private data class AppEntry(val item: WorkspaceItemInfo)

    fun show(context: Context, collection: CollectionInfo) {
        val entries = collectApps(collection)
        if (entries.isEmpty()) {
            Toast.makeText(context, R.string.smart_collection_uninstall_empty, Toast.LENGTH_SHORT).show()
            return
        }

        CollectionSheets.choose(
            context,
            R.string.smart_collection_uninstall_contents,
            entries.map { CollectionSheets.Choice(it.item.title.toString()) { openDetails(context, it.item) } },
            text = R.string.smart_collection_uninstall_explanation,
        )
    }

    private fun openDetails(context: Context, item: WorkspaceItemInfo) {
        val component = item.intent?.component ?: return
        try {
            context.getSystemService(LauncherApps::class.java)
                .startAppDetailsActivity(component, item.user, null, null)
        } catch (error: RuntimeException) {
            Toast.makeText(
                context,
                R.string.smart_collection_uninstall_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun collectApps(collection: CollectionInfo): List<AppEntry> {
        val entries = linkedMapOf<String, AppEntry>()
        val visitedCollections = Collections.newSetFromMap(
            IdentityHashMap<CollectionInfo, Boolean>(),
        )
        val visitedCollectionIds = mutableSetOf<Int>()

        fun visit(item: ItemInfo) {
            when (item) {
                is WorkspaceItemInfo -> {
                    val packageName = item.intent?.component?.packageName ?: return
                    val key = "$packageName:${item.user}"
                    entries.putIfAbsent(key, AppEntry(item))
                }

                is CollectionInfo -> {
                    if (!visitedCollections.add(item)) return
                    if (item.id != ItemInfo.NO_ID && !visitedCollectionIds.add(item.id)) return
                    item.getContents().forEach(::visit)
                }
            }
        }

        visit(collection)
        return entries.values.sortedBy { it.item.title.toString().lowercase() }
    }
}
