package app.lawnchair.folder

import androidx.test.core.app.ApplicationProvider
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.folder.Folder
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.model.isVisibleOnWorkspace
import com.android.launcher3.util.ActivityContextWrapper
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CollectionLoadAndOrderTest {
    @Test
    fun everyAreaChildIsOnTheWorkspace() {
        assertThat(isVisibleOnWorkspace(GroupInfo(), 40, emptyList())).isTrue()
        assertThat(isVisibleOnWorkspace(FolderInfo(), 40, emptyList())).isFalse()
    }

    @Test
    fun aRearrangedFolderSavesEveryRank() {
        val writer = mock<ModelWriter>()
        val context = object : ActivityContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getModelWriter() = writer
        }
        val apps = (1..3).map { WorkspaceItemInfo().apply { id = it } }
        val info = FolderInfo().apply {
            id = 10
            container = CONTAINER_DESKTOP
            apps.forEach(::add)
        }
        val folder = Folder(context, null).apply { mInfo = info }

        // As a drop does: the model reorders and renumbers before anything is saved.
        info.addAt(apps[2], 0)
        Folder::class.java
            .getDeclaredMethod("updateItemLocationsInDatabaseBatch", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(folder, false)

        val saved = argumentCaptor<ArrayList<ItemInfo>>()
        verify(writer).moveItemsInDatabase(saved.capture(), eq(10), eq(0))
        assertThat(saved.firstValue.map { it.id to it.rank }).containsExactly(3 to 0, 1 to 1, 2 to 2).inOrder()
    }
}
