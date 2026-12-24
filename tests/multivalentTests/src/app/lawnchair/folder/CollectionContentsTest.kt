package app.lawnchair.folder

import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CollectionContentsTest {

    @Test
    fun folderRemove_updatesItsOrderedContentsAndRanks() {
        val folder = FolderInfo()
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        folder.add(first)
        folder.add(second)

        assertThat(folder.remove(first)).isTrue()
        assertThat(folder.getContents()).containsExactly(second).inOrder()
        assertThat(second.rank).isEqualTo(0)
    }

    @Test
    fun groupRemove_updatesItsOrderedContentsAndRanks() {
        val group = GroupInfo()
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        group.add(first)
        group.add(second)

        assertThat(group.remove(first)).isTrue()
        assertThat(group.getContents()).containsExactly(second).inOrder()
        assertThat(second.rank).isEqualTo(0)
    }

    @Test
    fun groupContentMutationsNotifyAttachedViews() {
        val group = GroupInfo()
        var notifications = 0
        val listener = CollectionInfo.ContentsChangedListener { notifications++ }
        val first = WorkspaceItemInfo().apply { id = 20 }
        val second = WorkspaceItemInfo().apply { id = 21 }

        group.addContentsChangedListener(listener)
        group.add(first)
        group.add(first)
        group.add(second)
        group.remove(first)
        group.removeContentsChangedListener(listener)
        group.add(first)

        assertThat(notifications).isEqualTo(3)
        assertThat(group.getContents().map { it.id }).containsExactly(21, 20).inOrder()
    }

    @Test
    fun groupRemove_preservesAreaMetadataAndRemainingChildIdentity() {
        val group = GroupInfo().apply {
            id = 42
            title = "Tools"
            spanX = 3
            spanY = 2
            smartRule = """{"category":"PRODUCTIVITY"}"""
        }
        val removed = WorkspaceItemInfo().apply { id = 10 }
        val remaining = WorkspaceItemInfo().apply { id = 11 }
        group.add(removed)
        group.add(remaining)

        assertThat(group.remove(removed)).isTrue()

        assertThat(group.id).isEqualTo(42)
        assertThat(group.title.toString()).isEqualTo("Tools")
        assertThat(group.spanX).isEqualTo(3)
        assertThat(group.spanY).isEqualTo(2)
        assertThat(group.smartRule).isEqualTo("""{"category":"PRODUCTIVITY"}""")
        assertThat(group.getContents().map { it.id }).containsExactly(11)
        assertThat(remaining.rank).isEqualTo(0)
    }

    @Test
    fun addAtAndMoveItem_keepCanonicalOrderAndRanks() {
        val group = GroupInfo()
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        val third = WorkspaceItemInfo()
        group.add(first)
        group.add(second)
        group.addAt(third, 1)

        assertThat(group.getContents()).containsExactly(first, third, second).inOrder()
        assertThat(group.getContents().map { it.rank }).containsExactly(0, 1, 2).inOrder()

        assertThat(group.moveItem(second, 0)).isTrue()
        assertThat(group.getContents()).containsExactly(second, first, third).inOrder()
        assertThat(group.getContents().map { it.rank }).containsExactly(0, 1, 2).inOrder()
    }

    @Test
    fun removeAll_compactsRanks() {
        val folder = FolderInfo()
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        val third = WorkspaceItemInfo()
        folder.add(first)
        folder.add(second)
        folder.add(third)

        assertThat(folder.removeAll(listOf(first, third))).isTrue()
        assertThat(folder.getContents()).containsExactly(second).inOrder()
        assertThat(second.rank).isEqualTo(0)
    }

    @Test
    fun groupShallowCopy_preservesPresentationChildrenAndSharedMetadata() {
        val group = GroupInfo().apply {
            id = 42
            spanX = 3
            spanY = 2
            smartRule = """{"category":"PRODUCTIVITY"}"""
            collectionConfigJson = """{"version":1,"columns":3}"""
        }
        val child = WorkspaceItemInfo()
        group.add(child)

        val copy = group.makeShallowCopy() as GroupInfo

        assertThat(copy.id).isEqualTo(42)
        assertThat(copy.itemType).isEqualTo(group.itemType)
        assertThat(copy.spanX).isEqualTo(3)
        assertThat(copy.spanY).isEqualTo(2)
        assertThat(copy.getContents()).containsExactly(child).inOrder()
        assertThat(copy.smartRule).isEqualTo(group.smartRule)
        assertThat(copy.collectionConfigJson).isEqualTo(group.collectionConfigJson)
    }

    @Test
    fun folderShallowCopy_preservesOptionsChildrenAndSharedMetadata() {
        val folder = FolderInfo().apply {
            options = FolderInfo.FLAG_COVER_MODE
            smartRule = """{"category":"GAME"}"""
            collectionConfigJson = """{"version":1,"rows":2}"""
        }
        val child = WorkspaceItemInfo()
        folder.add(child)

        val copy = folder.makeShallowCopy() as FolderInfo

        assertThat(copy.options).isEqualTo(folder.options)
        assertThat(copy.getContents()).containsExactly(child).inOrder()
        assertThat(copy.smartRule).isEqualTo(folder.smartRule)
        assertThat(copy.collectionConfigJson).isEqualTo(folder.collectionConfigJson)
    }

    @Test
    fun appPairUsesCollectionOwnedContentsAndCopiesThem() {
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        val pair = AppPairInfo(listOf(first, second))

        val copy = pair.makeShallowCopy() as AppPairInfo

        assertThat(pair.getContents()).containsExactly(first, second).inOrder()
        assertThat(copy.getContents()).containsExactly(first, second).inOrder()
        assertThat(copy.remove(first)).isTrue()
        assertThat(copy.getContents()).containsExactly(second).inOrder()
    }

    @Test
    fun remove_returnsFalseForAnItemNotInTheCollection() {
        val group = GroupInfo()
        assertThat(group.remove(WorkspaceItemInfo())).isFalse()
        assertThat(group.getContents()).isEmpty()
    }
}
