package app.lawnchair.folder

import android.content.Context
import android.content.pm.LauncherApps
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.android.launcher3.R
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo

/** Opens each collection app's profile-correct system details page for user-confirmed removal. */
object CollectionUninstall {
    private data class AppEntry(val item: WorkspaceItemInfo, val packageName: String)

    fun show(context: Context, collection: CollectionInfo) {
        val entries = collectApps(collection)
        if (entries.isEmpty()) {
            Toast.makeText(context, R.string.smart_collection_uninstall_empty, Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(context)
            .setTitle(R.string.smart_collection_uninstall_contents)
            .setMessage(R.string.smart_collection_uninstall_explanation)
            .setItems(entries.map { it.item.title.toString() }.toTypedArray()) { _, index ->
                val entry = entries[index]
                val component = entry.item.intent?.component ?: return@setItems
                try {
                    context.getSystemService(LauncherApps::class.java).startAppDetailsActivity(
                        component,
                        entry.item.user,
                        null,
                        null,
                    )
                } catch (error: RuntimeException) {
                    Toast.makeText(
                        context,
                        R.string.smart_collection_uninstall_unavailable,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun collectApps(collection: CollectionInfo): List<AppEntry> {
        val entries = linkedMapOf<String, AppEntry>()
        val visitedCollections = mutableSetOf<Int>()

        fun visit(item: ItemInfo) {
            when (item) {
                is WorkspaceItemInfo -> {
                    val packageName = item.intent?.component?.packageName ?: return
                    val key = "$packageName:${item.user}"
                    entries.putIfAbsent(key, AppEntry(item, packageName))
                }
                is CollectionInfo -> {
                    if (item.id == ItemInfo.NO_ID || visitedCollections.add(item.id)) {
                        item.getContents().forEach(::visit)
                    }
                }
            }
        }

        visit(collection)
        return entries.values.sortedBy { it.item.title.toString().lowercase() }
    }
}
