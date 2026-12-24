package app.lawnchair.folder

import android.content.Context
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.android.launcher3.R
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.WorkspaceItemInfo

/** The folder's "smart folder" menu: choose how the folder keeps itself stocked. */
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

    private fun addApps(context: Context, folder: FolderInfo, writer: ModelWriter?) {
        val candidates = SmartFolderFiller.installedApps(context)
            .filter { it.facts.packageName !in SmartFolderFiller.packagesIn(folder) }
            .sortedBy { it.facts.label.lowercase() }
        if (candidates.isEmpty()) return
        val picked = BooleanArray(candidates.size)
        AlertDialog.Builder(context)
            .setTitle(R.string.folder_add_apps)
            .setMultiChoiceItems(candidates.map { it.facts.label }.toTypedArray(), picked) { _, which, checked ->
                picked[which] = checked
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val chosen = candidates.filterIndexed { index, _ -> picked[index] }
                val previousRule = folder.smartRule
                val added = SmartFolderFiller.addApps(context, folder, writer, chosen)
                // Apps dropped in by hand teach the rule, and lift any exclusion.
                SmartRule.fromJson(folder.smartRule)?.let { rule ->
                    folder.smartRule = rule.learn(chosen.map { it.facts }).toJson()
                    writer?.updateItemInDatabase(folder)
                }
                showPopulateUndo(context, folder, writer, added, previousRule)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun current(folder: FolderInfo) = SmartRule.fromJson(folder.smartRule) ?: SmartRule()

    private fun chooseCategory(context: Context, folder: FolderInfo, writer: ModelWriter?) {
        val categories = SmartCategory.entries
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_category)
            .setItems(categories.map { it.name.lowercase().replaceFirstChar(Char::uppercase) }.toTypedArray()) { _, which ->
                apply(context, folder, writer, current(folder).copy(category = categories[which]))
            }
            .show()
    }

    private fun chooseName(context: Context, folder: FolderInfo, writer: ModelWriter?) {
        val input = EditText(context).apply { setHint(R.string.smart_rule_name_hint) }
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_name)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val word = input.text.toString().trim()
                if (word.isNotEmpty()) apply(context, folder, writer, current(folder).withMatcher(Matcher.NameContains(word)))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun learn(context: Context, folder: FolderInfo, writer: ModelWriter?) {
        val examples = folder.getContents().filterIsInstance<WorkspaceItemInfo>().map {
            AppFacts(
                packageName = it.targetPackage.orEmpty(),
                label = it.title?.toString().orEmpty(),
                flowerpotCategory = it.targetComponent?.let { component ->
                    SmartFolderFiller.flowerpotCategoryOf(context, AppInfo(component, it.title, it.user, it.intent))
                },
            )
        }
        val learned = current(folder).learn(examples)
        if (learned != current(folder)) apply(context, folder, writer, learned)
    }

    private fun apply(context: Context, folder: FolderInfo, writer: ModelWriter?, rule: SmartRule?) {
        val previousRule = folder.smartRule
        folder.smartRule = rule?.toJson()
        writer?.updateItemInDatabase(folder)
        val added = if (rule != null) {
            SmartFolderFiller.fillFolder(context, folder, writer)
        } else {
            emptyList()
        }
        showPopulateUndo(context, folder, writer, added, previousRule)
    }

    /**
     * ModelWriter already supports staged deletes: Undo aborts the queued deletion and reloads
     * the model; Keep commits it. This makes the populate batch reversible without trying to
     * reconstruct item IDs or collection ordering by hand.
     */
    private fun showPopulateUndo(
        context: Context,
        folder: FolderInfo,
        writer: ModelWriter?,
        added: List<WorkspaceItemInfo>,
        previousRule: String?,
    ) {
        if (writer == null || added.isEmpty()) return

        writer.prepareToUndoDelete()
        writer.deleteItemsFromDatabase(added, "undo smart-folder populate")
        val dialog = AlertDialog.Builder(context)
            .setTitle("Apps added")
            .setMessage("${added.size} apps were added to this folder.")
            .setPositiveButton("Undo") { _, _ ->
                folder.smartRule = previousRule
                writer.updateItemInDatabase(folder)
                writer.abortDelete()
            }
            .setNegativeButton("Keep") { _, _ -> writer.commitDelete() }
            .create()
        dialog.setOnCancelListener { writer.commitDelete() }
        dialog.show()
    }
}
