package app.lawnchair.folder

import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NestedFolderCollapseTest {
    private fun app(id: Int) = WorkspaceItemInfo().apply { this.id = id }

    private fun folder(id: Int, vararg children: ItemInfo) = FolderInfo().apply {
        this.id = id
        children.forEach(::add)
    }

    @Test
    fun theLastItemTakesTheNestedFoldersPlace() {
        val last = app(1)
        val nested = folder(5, last)
        val parent = folder(10, app(2), nested, app(3))

        assertThat(NestedFolderCollapse.swapInParent(parent, nested)).isSameInstanceAs(last)
        assertThat(parent.getContents().map { it.id }).containsExactly(2, 1, 3).inOrder()
        assertThat(last.rank).isEqualTo(1)
        assertThat(nested.getContents()).isEmpty()
    }

    @Test
    fun anEmptyNestedFolderJustLeaves() {
        val nested = folder(5)
        val parent = folder(10, app(2), nested)

        assertThat(NestedFolderCollapse.swapInParent(parent, nested)).isNull()
        assertThat(parent.getContents().map { it.id }).containsExactly(2)
    }
}
