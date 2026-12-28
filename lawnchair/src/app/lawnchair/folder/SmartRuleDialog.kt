package app.lawnchair.folder

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.preferences.components.AppItem
import app.lawnchair.util.appsState
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherAppState
import com.android.launcher3.R
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.views.OptionsPopupView
import java.util.Calendar
import java.util.TimeZone

/**
 * The Auto Add Apps menu: additive app rules for a native Folder or an inline Area and, for a
 * Folder, nesting and conversion to an Area.
 */
object SmartRuleDialog {

    /** Shows the rules in the small popup the long-press menu uses, pointing at [anchor]. */
    @JvmStatic
    fun show(anchor: View, collection: CollectionInfo, writer: ModelWriter?) {
        val context = anchor.context
        val launcher = Launcher.getLauncher(context)
        val options = choices(collection).map { label ->
            OptionsPopupView.OptionItem(
                launcher,
                label,
                R.drawable.ic_apps,
                StatsLogManager.LauncherEvent.IGNORE,
            ) {
                when (label) {
                    R.string.folder_add_apps -> addApps(context, collection, writer)
                    R.string.smart_rule_category -> chooseCategory(context, collection, writer)
                    R.string.smart_rule_developer -> chooseDeveloper(context, collection, writer)
                    R.string.smart_rule_install_date -> chooseInstallDate(context, collection, writer)
                    R.string.smart_rule_learn -> learn(context, collection, writer)
                    R.string.smart_rule_name -> chooseName(context, collection, writer)
                    R.string.smart_rule_off -> apply(context, collection, writer, null)
                    R.string.folder_put_inside -> FolderNesting.chooseParent(context, collection as FolderInfo)
                    R.string.folder_take_out -> FolderNesting.takeOut(context, collection as FolderInfo)
                    R.string.folder_make_group -> GroupPromotion.promote(context, collection as FolderInfo)
                }
                true
            }
        }
        val bounds = Rect()
        launcher.dragLayer.getDescendantRectRelativeToSelf(anchor, bounds)
        OptionsPopupView.show<Launcher>(launcher, RectF(bounds), options, true)
    }

    /** The menu rows that can do something for [collection]. */
    fun choices(collection: CollectionInfo): List<Int> = buildList {
        add(R.string.folder_add_apps)
        add(R.string.smart_rule_category)
        add(R.string.smart_rule_developer)
        add(R.string.smart_rule_install_date)
        add(R.string.smart_rule_learn)
        add(R.string.smart_rule_name)
        if (collection.smartRule != null) add(R.string.smart_rule_off)
        if (collection is FolderInfo) {
            add(R.string.folder_put_inside)
            if (collection.container >= 0) add(R.string.folder_take_out)
            add(R.string.folder_make_group)
        }
    }

    private fun addApps(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        val candidates = SmartFolderFiller.installedApps(context)
            .filter { it.identity !in SmartFolderFiller.packagesIn(collection) }
            .associateBy { ComponentKey(it.info.componentName, it.info.user) }
        if (candidates.isEmpty()) return
        CollectionSheets.show(context) {
            val apps by appsState()
            val picked = remember { mutableStateListOf<ComponentKey>() }
            CollectionSheets.Sheet(
                title = stringResource(R.string.folder_add_apps),
                onCancel = { close(true) },
                onConfirm = {
                    close(true)
                    add(context, collection, writer, picked.mapNotNull(candidates::get))
                },
            ) {
                CollectionSheets.Rows {
                    items(apps.filter { it.key in candidates }, key = { it.key.toString() }) { app ->
                        val toggle = { if (!picked.remove(app.key)) picked.add(app.key) }
                        AppItem(
                            app = app,
                            onClick = { toggle() },
                            endWidget = {
                                Checkbox(checked = app.key in picked, onCheckedChange = { toggle() })
                            },
                        )
                    }
                }
            }
        }
    }

    private fun add(
        context: Context,
        collection: CollectionInfo,
        writer: ModelWriter?,
        chosen: List<SmartFolderFiller.Installed>,
    ) {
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

    private fun current(collection: CollectionInfo) = SmartRule.fromJson(collection.smartRule) ?: SmartRule()

    private fun chooseCategory(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        CollectionSheets.choose(
            context,
            R.string.smart_rule_category,
            SmartCategory.entries.map { category ->
                CollectionSheets.Choice(category.name.lowercase().replaceFirstChar(Char::uppercase)) {
                    apply(context, collection, writer, current(collection).copy(category = category))
                }
            },
        )
    }

    private fun chooseDeveloper(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        askText(context, R.string.smart_rule_developer, R.string.smart_rule_developer_hint) {
            apply(context, collection, writer, current(collection).withMatcher(Matcher.PackagePrefix(it)))
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun chooseInstallDate(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        CollectionSheets.show(context) {
            val picker = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
            CollectionSheets.Sheet(
                title = stringResource(R.string.smart_rule_install_date),
                onCancel = { close(true) },
                onConfirm = {
                    close(true)
                    picker.selectedDateMillis?.let {
                        val since = Matcher.InstalledAfter(localStartOfDay(it))
                        apply(context, collection, writer, current(collection).withMatcher(since))
                    }
                },
            ) {
                DatePicker(state = picker, title = null)
            }
        }
    }

    /** The picker reports UTC midnight; the rule wants midnight of that date here. */
    fun localStartOfDay(utcMillis: Long): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
        return Calendar.getInstance().apply {
            clear()
            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    private fun chooseName(context: Context, collection: CollectionInfo, writer: ModelWriter?) {
        askText(context, R.string.smart_rule_name, R.string.smart_rule_name_hint) {
            apply(context, collection, writer, current(collection).withMatcher(Matcher.NameContains(it)))
        }
    }

    private fun askText(context: Context, title: Int, hint: Int, onText: (String) -> Unit) {
        CollectionSheets.show(context) {
            var text by remember { mutableStateOf("") }
            CollectionSheets.Sheet(
                title = stringResource(title),
                onCancel = { close(true) },
                onConfirm = {
                    close(true)
                    text.trim().takeIf { it.isNotEmpty() }?.let(onText)
                },
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
        }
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
     * Offers to take back a populate. The apps are already saved, so Keep has nothing to do but
     * [onKeep], and only Undo deletes them.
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
            CollectionSheets.show(context) {
                var undone by remember { mutableStateOf(false) }
                // Every way out other than Undo (Keep, swipe, back, home) keeps the apps.
                DisposableEffect(Unit) {
                    onDispose { if (!undone) onKeep() }
                }
                CollectionSheets.Sheet(
                    title = "Apps added",
                    text = "${added.size} apps were added to this collection.",
                    cancelLabel = "Keep",
                    onCancel = { close(true) },
                    confirmLabel = "Undo",
                    onConfirm = {
                        undone = true
                        undoPopulate(writer, added) { LauncherAppState.getInstance(context).model.forceReload() }
                        close(true)
                    },
                )
            }
        }
    }

    /** Removes the apps a populate added, then reloads so the open launcher stops showing them. */
    internal fun undoPopulate(writer: ModelWriter, added: List<WorkspaceItemInfo>, reload: () -> Unit) {
        writer.deleteItemsFromDatabase(added, "undo smart-collection populate")
        reload()
    }
}
