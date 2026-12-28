package app.lawnchair.folder

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.lawnchair.root.RootActions
import app.lawnchair.ui.preferences.components.AppItem
import com.android.launcher3.R
import com.android.launcher3.SecondaryDropTarget
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Removes a collection's apps with Lawnchair's own app rows and uninstall flow. With root they go
 * in one step; otherwise the system asks about each.
 */
object CollectionUninstall {
    private data class AppEntry(val item: WorkspaceItemInfo)

    fun show(context: Context, collection: CollectionInfo) {
        val items = collectApps(collection).map { it.item }
        if (items.isEmpty()) {
            Toast.makeText(context, R.string.smart_collection_uninstall_empty, Toast.LENGTH_SHORT).show()
            return
        }

        CollectionSheets.show(context) {
            val picked = remember { mutableStateListOf<WorkspaceItemInfo>() }
            CollectionSheets.Sheet(
                title = stringResource(R.string.smart_collection_uninstall_contents),
                onCancel = { close(true) },
                confirmLabel = stringResource(R.string.uninstall_drop_target_label),
                onConfirm = {
                    close(true)
                    uninstall(context, picked.toList())
                },
            ) {
                CollectionSheets.Rows {
                    items(items) { item ->
                        val toggle = { if (!picked.remove(item)) picked.add(item) }
                        AppItem(
                            label = item.title.toString(),
                            icon = item.bitmap.icon,
                            onClick = { toggle() },
                            endWidget = {
                                Checkbox(checked = item in picked, onCheckedChange = { toggle() })
                            },
                        )
                    }
                }
            }
        }
    }

    /**
     * The component to uninstall, or null if [item] has none, its package is not found, or it is a
     * system app, which Lawnchair's uninstall then reports as such.
     */
    fun uninstallTarget(context: Context, item: WorkspaceItemInfo): ComponentName? {
        val component = item.intent?.component ?: return null
        return try {
            val info = context.getSystemService(LauncherApps::class.java)
                .getApplicationInfo(component.packageName, 0, item.user)
            component.takeIf { info.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
        } catch (error: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun uninstall(context: Context, items: List<WorkspaceItemInfo>) {
        MainScope().launch {
            val rooted = RootActions.isRoot()
            val failed = items.filterNot { item ->
                val target = uninstallTarget(context, item)
                if (rooted && target != null) {
                    // UserHandle.hashCode() is the user id `pm` expects.
                    RootActions.run(RootActions.uninstall(target.packageName, item.user.hashCode()))
                } else {
                    SecondaryDropTarget.performUninstall(context, target, item)
                    true
                }
            }
            if (failed.isNotEmpty()) {
                val message = context.getString(
                    R.string.smart_collection_uninstall_failed,
                    failed.joinToString { it.title.toString() },
                )
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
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
