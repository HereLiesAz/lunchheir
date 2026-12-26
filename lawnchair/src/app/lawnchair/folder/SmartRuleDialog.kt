package app.lawnchair.folder

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import com.android.launcher3.R
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import java.util.Calendar

/** Configure additive app rules for a native Folder or an inline Area. */
object SmartRuleDialog {

    @JvmStatic
    fun show(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val options = mutableListOf<Pair<Int, () -> Unit>>(
            R.string.folder_add_apps to { addApps(context, collection, writer) },
            R.string.smart_rule_category to { chooseCategory(context, collection, writer) },
            R.string.smart_rule_developer to { chooseDeveloper(context, collection, writer) },
            R.string.smart_rule_install_date to { chooseInstallDate(context, collection, writer) },
            R.string.smart_rule_learn to { learn(context, collection, writer) },
            R.string.smart_rule_name to { chooseName(context, collection, writer) },
        )
        if (collection.smartRule != null) {
            options.add(R.string.smart_rule_off to { apply(context, collection, writer, null) })
        }
        if (collection is FolderInfo) {
            options.add(R.string.folder_put_inside to { FolderNesting.chooseParent(context, collection) })
            if (collection.container >= 0) {
                options.add(R.string.folder_take_out to { FolderNesting.takeOut(context, collection) })
            }
            options.add(R.string.folder_make_group to { GroupPromotion.promote(context, collection) })
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_collection_auto_add)
            .setItems(options.map { context.getString(it.first) }.toTypedArray()) { _, which ->
                options[which].second()
            }
            .show()
    }

    private fun addApps(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val candidates = SmartFolderFiller.installedApps(context)
            .filter { it.identity !in SmartFolderFiller.packagesIn(collection) }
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
                val learnedRule = SmartRule.fromJson(collection.smartRule)
                    ?.learn(chosen.map { it.facts })
                    ?.toJson()
                val added = SmartFolderFiller.addApps(context, collection, writer, chosen)
                showPopulateUndo(context, writer, added) {
                    if (learnedRule != null) {
                        collection.smartRule = learnedRule
                        writer?.updateItemInDatabase(collection)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun current(collection: CollectionInfo) = SmartRule.fromJson(collection.smartRule) ?: SmartRule()

    private fun chooseCategory(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val categories = SmartCategory.entries
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_category)
            .setItems(categories.map { it.name.lowercase().replaceFirstChar(Char::uppercase) }.toTypedArray()) { _, which ->
                apply(context, collection, writer, current(collection).copy(category = categories[which]))
            }
            .show()
    }

    private fun chooseDeveloper(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val input = EditText(context).apply { setHint(R.string.smart_rule_developer_hint) }
        AlertDialog.Builder(context)
            .setTitle(R.string.smart_rule_developer)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val developer = input.text.toString().trim()
                if (developer.isNotEmpty()) {
                    apply(
                        context,
                        collection,
                        writer,
                        current(collection).withMatcher(Matcher.PackagePrefix(developer)),
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseInstallDate(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val today = Calendar.getInstance()
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val startOfDay = Calendar.getInstance().apply {
                    set(year, month, day, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                apply(
                    context,
                    collection,
                    writer,
                    current(collection).withMatcher(Matcher.InstalledAfter(startOfDay)),
                )
            },
            today.get(Calendar.YEAR),
            today.get(Calendar.MONTH),
            today.get(Calendar.DAY_OF_MONTH),
        ).show()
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
        val learned = current(collection).learn(examples)
        if (learned != current(collection)) apply(context, collection, writer, learned)
    }

    private fun apply(
        context: Context,
        collection: CollectionInfo,
        writer: ModelWriter?,
        rule: SmartRule?,
    ) {
        collection.smartRule = rule?.toJson()
        writer?.updateItemInDatabase(collection)
        val added = if (rule != null) {
            SmartFolderFiller.fillCollection(context, collection, writer)
        } else {
            emptyList()
        }
        showPopulateUndo(context, writer, added) {}
    }

    /**
     * ModelWriter stages the inserted rows for Undo. Keep commits the batch; Undo aborts it.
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
            writer.deleteItemsFromDatabase(added, "undo smart-collection populate")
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
}
