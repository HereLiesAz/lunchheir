package app.lawnchair.folder

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.android.launcher3.R
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.Executors

/** Native smart population and child-management actions for Folder and Area collections. */
object SmartRuleDialog {

    @JvmStatic
    fun show(context: Context, folder: FolderInfo, writer: ModelWriter?) {
        val options = listOf(
            R.string.folder_add_apps to { addApps(context, folder, writer) },
            R.string.smart_rule_category to { chooseCategory(context, folder, writer) },
            R.string.smart_rule_learn to { learn(context, folder, writer) },
            R.string.smart_rule_name to { chooseName(context, folder, writer) },
            R.string.folder_put_inside to { FolderNesting.chooseParent(context, folder) },
            R.string.folder_take_out to { FolderNesting.takeOut(context, folder) },
            R.string.folder_make_group to { GroupPromotion.promote(context, folder) },
            R.string.smart_rule_off to { apply(context, folder, writer, null) },
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_title)
            .setItems(options.map { context.getString(it.first) }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    @JvmStatic
    fun showArea(context: Context, area: GroupInfo, writer: ModelWriter?) {
        val options = listOf(
            R.string.folder_add_apps to { addApps(context, area, writer) },
            R.string.smart_rule_category to { chooseCategory(context, area, writer) },
            R.string.smart_rule_learn to { learn(context, area, writer) },
            R.string.smart_rule_name to { chooseName(context, area, writer) },
            R.string.group_remove_apps to { removeApps(context, area, writer) },
            R.string.smart_rule_off to { apply(context, area, writer, null) },
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.group_manage_area)
            .setItems(options.map { context.getString(it.first) }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun addApps(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        Executors.MODEL_EXECUTOR.execute {
            val have = SmartFolderFiller.packagesIn(collection)
            val capacity = if (collection is GroupInfo) {
                (collection.spanX * collection.spanY - collection.getContents().size).coerceAtLeast(0)
            } else {
                Int.MAX_VALUE
            }
            val candidates = if (capacity == 0) {
                emptyList()
            } else {
                SmartFolderFiller.installedApps(context)
                    .filter { it.identity !in have }
                    .sortedBy { it.facts.label.lowercase() }
                    .take(capacity)
            }

            Executors.MAIN_EXECUTOR.execute {
                if (candidates.isNotEmpty()) {
                    val picked = BooleanArray(candidates.size)
                    AlertDialog.Builder(context)
                        .setTitle(R.string.folder_add_apps)
                        .setMultiChoiceItems(
                            candidates.map { it.facts.label }.toTypedArray(),
                            picked,
                        ) { _, which, checked ->
                            picked[which] = checked
                        }
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            val chosen = candidates.filterIndexed { index, _ -> picked[index] }
                            if (chosen.isNotEmpty()) {
                                Executors.MODEL_EXECUTOR.execute {
                                    val added = SmartFolderFiller.addApps(context, collection, writer, chosen)
                                    val addedIdentities = added.mapNotNull { item ->
                                        item.targetPackage?.let { AppIdentity(it, item.user) }
                                    }.toSet()
                                    val learnedRule = if (added.isNotEmpty()) {
                                        SmartRule.fromJson(collection.smartRule)?.learn(
                                            chosen.filter { it.identity in addedIdentities }.map { it.facts },
                                        )
                                    } else {
                                        null
                                    }
                                    Executors.MAIN_EXECUTOR.execute {
                                        showPopulateUndo(context, writer, added) {
                                            if (learnedRule != null) {
                                                collection.smartRule = learnedRule.toJson()
                                                writer?.updateItemInDatabase(collection)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun current(collection: CollectionInfo) =
        SmartRule.fromJson(collection.smartRule) ?: SmartRule()

    private fun chooseCategory(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val categories = SmartCategory.entries
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_category)
            .setItems(categories.map { it.name.lowercase().replaceFirstChar(Char::uppercase) }.toTypedArray()) { _, which ->
                apply(context, collection, writer, current(collection).copy(category = categories[which]))
            }
            .show()
    }

    private fun chooseName(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val input = EditText(context).apply { setHint(R.string.smart_rule_name_hint) }
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_name)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val word = input.text.toString().trim()
                if (word.isNotEmpty()) {
                    apply(context, collection, writer, current(collection).withMatcher(Matcher.NameContains(word)))
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun learn(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        Executors.MODEL_EXECUTOR.execute {
            val examples = collection.getContents().filterIsInstance<WorkspaceItemInfo>().map {
                AppFacts(
                    packageName = it.targetPackage.orEmpty(),
                    label = it.title?.toString().orEmpty(),
                    flowerpotCategory = it.targetComponent?.let { component ->
                        SmartFolderFiller.flowerpotCategoryOf(context, AppInfo(component, it.title, it.user, it.intent))
                    },
                    userSerial = SmartFolderFiller.userSerialOf(context, it.user),
                )
            }
            val oldRule = current(collection)
            val learned = oldRule.learn(examples)
            if (learned != oldRule) {
                Executors.MAIN_EXECUTOR.execute { apply(context, collection, writer, learned) }
            }
        }
    }

    private fun removeApps(context: Context, area: GroupInfo, writer: ModelWriter?) {
        if (writer == null) return
        val candidates = area.getAppContents().sortedBy { it.title?.toString()?.lowercase().orEmpty() }
        if (candidates.isEmpty()) return
        val picked = BooleanArray(candidates.size)
        AlertDialog.Builder(context)
            .setTitle(R.string.group_remove_apps)
            .setMultiChoiceItems(candidates.map { it.title?.toString().orEmpty() }.toTypedArray(), picked) { _, which, checked ->
                picked[which] = checked
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val removed = candidates.filterIndexed { index, _ -> picked[index] }
                if (removed.isNotEmpty()) {
                    Executors.MODEL_EXECUTOR.execute {
                        val identities = removed.mapNotNull { item ->
                            item.targetPackage?.takeIf { it.isNotBlank() }?.let { packageName ->
                                ProfileAppIdentity(packageName, SmartFolderFiller.userSerialOf(context, item.user))
                            }
                        }
                        Executors.MAIN_EXECUTOR.execute {
                            showRemovalUndo(context, area, writer, removed) {
                                val oldRule = SmartRule.fromJson(area.smartRule)
                                if (oldRule != null && identities.isNotEmpty()) {
                                    val updatedRule = identities.fold(oldRule) { rule, identity ->
                                        rule.withExcluded(identity.packageName, identity.userSerial)
                                    }
                                    area.smartRule = updatedRule.toJson()
                                    writer.updateItemInDatabase(area)
                                }
                            }
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun apply(context: Context, collection: CollectionInfo, writer: ModelWriter?, rule: SmartRule?) {
        collection.smartRule = rule?.toJson()
        writer?.updateItemInDatabase(collection)
        if (rule != null) {
            Executors.MODEL_EXECUTOR.execute {
                val added = SmartFolderFiller.fillCollection(context, collection, writer)
                Executors.MAIN_EXECUTOR.execute { showPopulateUndo(context, writer, added) {} }
            }
        }
    }

    /**
     * ModelWriter supports staged deletes: Undo aborts the queued deletion and reloads the model;
     * Keep commits it. This makes a populate batch reversible without reconstructing item IDs.
     */
    private fun showPopulateUndo(
        context: Context,
        writer: ModelWriter?,
        added: List<WorkspaceItemInfo>,
        onKeep: () -> Unit,
    ) {
        if (added.isEmpty() || writer == null) {
            onKeep()
            return
        }

        Handler(Looper.getMainLooper()).post {
            writer.prepareToUndoDelete()
            writer.deleteItemsFromDatabase(added, "undo smart collection populate")
            val dialog = AlertDialog.Builder(context)
                .setTitle("Apps added")
                .setMessage("${added.size} apps were added to this collection.")
                .setPositiveButton("Undo") { _, _ -> writer.abortDelete() }
                .setNegativeButton("Keep") { _, _ ->
                    writer.commitDelete()
                    onKeep()
                }
                .create()
            dialog.setOnCancelListener {
                writer.commitDelete()
                onKeep()
            }
            dialog.show()
        }
    }

    /** Stages an Area removal; the smart-rule exclusion is written only when the user keeps it. */
    private fun showRemovalUndo(
        context: Context,
        area: GroupInfo,
        writer: ModelWriter,
        removed: List<WorkspaceItemInfo>,
        onKeep: () -> Unit,
    ) {
        if (removed.isEmpty()) return
        Handler(Looper.getMainLooper()).post {
            writer.prepareToUndoDelete()
            area.removeAll(removed)
            writer.deleteItemsFromDatabase(removed, "remove apps from Area")
            val dialog = AlertDialog.Builder(context)
                .setTitle(R.string.group_apps_removed)
                .setMessage(
                    context.resources.getQuantityString(
                        R.plurals.group_apps_removed_message,
                        removed.size,
                        removed.size,
                    ),
                )
                .setPositiveButton("Undo") { _, _ -> writer.abortDelete() }
                .setNegativeButton("Keep") { _, _ ->
                    onKeep()
                    writer.commitDelete()
                }
                .create()
            dialog.setOnCancelListener {
                onKeep()
                writer.commitDelete()
            }
            dialog.show()
        }
    }
}
