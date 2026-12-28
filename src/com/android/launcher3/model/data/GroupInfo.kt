package com.android.launcher3.model.data

import android.content.Context
import com.android.launcher3.LauncherSettings
import com.android.launcher3.logger.LauncherAtom

/**
 * Lunch Heir: a collection that never collapses, called an Area in the UI. Its apps, native Folder
 * icons, and hosted widgets are drawn inline on the workspace in the cells it spans, and it moves as
 * one unit. Shared state and ordering are owned by CollectionInfo.
 */
class GroupInfo() : CollectionInfo() {

    init {
        itemType = LauncherSettings.Favorites.ITEM_TYPE_GROUP
    }

    override fun getContents(): ArrayList<ItemInfo> = collectionContents

    override fun add(item: ItemInfo) {
        if (item !is WorkspaceItemInfo && item !is FolderInfo && item !is LauncherAppWidgetInfo) {
            throw RuntimeException("tried to add an illegal type into a group")
        }
        if (item.id != ItemInfo.NO_ID && collectionContents.any { it.id == item.id }) return
        if (collectionContents.any { it === item }) return
        collectionContents.add(item)
        normalizeRanks()
    }

    override fun getAppContents(): List<WorkspaceItemInfo> {
        val result = mutableListOf<WorkspaceItemInfo>()
        val visitedFolders = mutableSetOf<Int>()

        fun collect(item: ItemInfo) {
            when (item) {
                is WorkspaceItemInfo -> result.add(item)
                is FolderInfo -> {
                    if (item.id == ItemInfo.NO_ID || visitedFolders.add(item.id)) {
                        item.getContents().forEach(::collect)
                    }
                }
                is AppPairInfo -> result.addAll(item.getAppContents())
            }
        }

        collectionContents.forEach(::collect)
        return result
    }

    override fun makeShallowCopy(): ItemInfo = GroupInfo().also { it.copyFrom(this) }

    override fun buildProto(cInfo: CollectionInfo?, context: Context): LauncherAtom.ItemInfo {
        val icon = LauncherAtom.FolderIcon.newBuilder().setCardinality(getContents().size)
        icon.setLabelInfo(title.toString())
        return getDefaultItemInfoBuilder(context)
            .setFolderIcon(icon)
            .setRank(rank)
            .setContainerInfo(getContainerInfo())
            .build()
    }
}
