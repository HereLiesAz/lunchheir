package app.lawnchair.folder

import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo

/** What a folder inside a folder or an Area leaves behind when it has one item or none. */
object NestedFolderCollapse {
    /**
     * Replaces [nested] in [parent] with its remaining item, keeping the rank.
     * Returns that item, or null if [nested] was empty.
     */
    @JvmStatic
    fun swapInParent(parent: CollectionInfo, nested: FolderInfo): ItemInfo? {
        val rank = parent.getContents().indexOf(nested)
        val item = nested.getContents().firstOrNull()
        parent.remove(nested)
        if (item != null) {
            nested.remove(item)
            parent.addAt(item, rank.coerceIn(0, parent.getContents().size))
        }
        return item
    }
}
