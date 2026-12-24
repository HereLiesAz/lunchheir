package com.android.launcher3.model.data

import android.content.Context
import com.android.launcher3.LauncherSettings
import com.android.launcher3.logger.LauncherAtom
import com.android.launcher3.util.ContentWriter

/**
 * Lunch Heir: a collection that never collapses. Its apps are drawn inline on the workspace in the
 * cells it spans, and it moves as one unit. [smartRule] (see app.lawnchair.folder.SmartRule) keeps
 * it stocked, exactly as for a folder.
 */
class GroupInfo() : CollectionInfo() {
    private val contents = mutableListOf<WorkspaceItemInfo>()

    /** JSON smart rule, or null for a plain group. */
    var smartRule: String? = null

    init {
        itemType = LauncherSettings.Favorites.ITEM_TYPE_GROUP
    }

    override fun add(item: ItemInfo) {
        if (item !is WorkspaceItemInfo) {
            throw RuntimeException("tried to add an illegal type into a group")
        }
        contents.add(item)
    }

    override fun getContents(): List<ItemInfo> = contents.toList()

    override fun remove(item: ItemInfo): Boolean =
        (item as? WorkspaceItemInfo)?.let(contents::remove) ?: false

    override fun getAppContents(): List<WorkspaceItemInfo> = contents

    override fun onAddToDatabase(writer: ContentWriter) {
        super.onAddToDatabase(writer)
        writer.put(LauncherSettings.Favorites.SMART_RULE, smartRule)
    }

    override fun buildProto(cInfo: CollectionInfo?, context: Context): LauncherAtom.ItemInfo {
        val icon = LauncherAtom.FolderIcon.newBuilder().setCardinality(contents.size)
        icon.setLabelInfo(title.toString())
        return getDefaultItemInfoBuilder(context)
            .setFolderIcon(icon)
            .setRank(rank)
            .setContainerInfo(getContainerInfo())
            .build()
    }
}
