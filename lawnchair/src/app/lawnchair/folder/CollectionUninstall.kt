package app.lawnchair.folder

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.lawnchair.root.RootActions
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import com.android.launcher3.R
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Removes a collection's apps: in one go with root, otherwise through each app's
 * profile-correct system details page.
 */
object CollectionUninstall {
    private data class AppEntry(val item: WorkspaceItemInfo)

    fun show(context: Context, collection: CollectionInfo) {
        val entries = collectApps(collection)
        if (entries.isEmpty()) {
            Toast.makeText(context, R.string.smart_collection_uninstall_empty, Toast.LENGTH_SHORT).show()
            return
        }

        CollectionSheets.show(context) {
            val rooted by produceState<Boolean?>(null) { value = RootActions.isRoot() }
            val items = entries.map { it.item }
            val removable = items.filter { isRemovable(context, it) }
            when {
                rooted == null -> Unit

                rooted == true && removable.isNotEmpty() ->
                    RemoveSheet(removable, onCancel = { close(true) }) {
                        close(true)
                        uninstall(context, it)
                    }

                else -> CollectionSheets.Sheet(
                    title = stringResource(R.string.smart_collection_uninstall_contents),
                    text = stringResource(R.string.smart_collection_uninstall_explanation),
                    onCancel = { close(true) },
                ) {
                    CollectionSheets.Rows {
                        items(items) { item ->
                            PreferenceTemplate(
                                title = { Text(item.title.toString()) },
                                onClick = {
                                    close(true)
                                    openDetails(context, item)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /** With root: tick any number of apps and remove them in one go. */
    @Composable
    private fun RemoveSheet(
        items: List<WorkspaceItemInfo>,
        onCancel: () -> Unit,
        modifier: Modifier = Modifier,
        onRemove: (List<WorkspaceItemInfo>) -> Unit,
    ) {
        val picked = remember { mutableStateListOf<WorkspaceItemInfo>() }
        CollectionSheets.Sheet(
            title = stringResource(R.string.smart_collection_uninstall_contents),
            modifier = modifier,
            onCancel = onCancel,
            confirmLabel = stringResource(R.string.uninstall_drop_target_label),
            onConfirm = { onRemove(picked.toList()) },
        ) {
            CollectionSheets.Rows {
                items(items) { item ->
                    val toggle = { if (!picked.remove(item)) picked.add(item) }
                    PreferenceTemplate(
                        title = { Text(item.title.toString()) },
                        endWidget = {
                            Checkbox(checked = item in picked, onCheckedChange = { toggle() })
                        },
                        onClick = { toggle() },
                    )
                }
            }
        }
    }

    /** System apps cannot really be uninstalled, so root leaves them to the system page. */
    fun isRemovable(context: Context, item: WorkspaceItemInfo): Boolean {
        val packageName = item.targetPackage ?: return false
        return try {
            val info = context.getSystemService(LauncherApps::class.java)
                .getApplicationInfo(packageName, 0, item.user)
            info.flags and ApplicationInfo.FLAG_SYSTEM == 0
        } catch (error: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun uninstall(context: Context, items: List<WorkspaceItemInfo>) {
        MainScope().launch {
            val failed = items.filterNot { item ->
                // UserHandle.hashCode() is the user id `pm` expects.
                RootActions.run(RootActions.uninstall(item.targetPackage!!, item.user.hashCode()))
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
