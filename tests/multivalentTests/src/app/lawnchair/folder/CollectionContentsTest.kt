package app.lawnchair.folder

import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CollectionContentsTest {

    @Test
    fun folderRemove_updatesItsOrderedContents() {
        val folder = FolderInfo()
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        folder.add(first)
        folder.add(second)

        assertThat(folder.remove(first)).isTrue()
        assertThat(folder.getContents()).containsExactly(second).inOrder()
    }

    @Test
    fun groupRemove_updatesItsOrderedContents() {
        val group = GroupInfo()
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        group.add(first)
        group.add(second)

        assertThat(group.remove(first)).isTrue()
        assertThat(group.getContents()).containsExactly(second).inOrder()
    }

    @Test
    fun remove_returnsFalseForAnItemNotInTheCollection() {
        val group = GroupInfo()
        assertThat(group.remove(WorkspaceItemInfo())).isFalse()
        assertThat(group.getContents()).isEmpty()
    }
}
