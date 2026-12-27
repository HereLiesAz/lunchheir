package app.lawnchair.folder

import com.android.launcher3.model.data.CollectionInfo
import android.database.sqlite.SQLiteDatabase
import app.lawnchair.LawnchairApp
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.folder.Folder
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.model.isVisibleOnWorkspace
import com.android.launcher3.util.ActivityContextWrapper
import com.android.launcher3.util.SandboxApplication
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

// The theme reads LawnchairApp.instance.
@Config(application = LawnchairApp::class)
@RunWith(RobolectricTestRunner::class)
class CollectionLoadAndOrderTest {
    @get:Rule
    val sandbox = SandboxApplication()

    @Test
    fun everyAreaChildIsOnTheWorkspace() {
        assertThat(isVisibleOnWorkspace(GroupInfo(), 40, emptyList())).isTrue()
        assertThat(isVisibleOnWorkspace(FolderInfo(), 40, emptyList())).isFalse()
    }

    @Test
    fun aRearrangedFolderSavesEveryRank() {
        // The folder background asks whether glass can be used, which reads all-files access.
        ShadowEnvironment.addExternalDir("sdcard")
        val writer = mock<ModelWriter>()
        val context = object : ActivityContextWrapper(sandbox) {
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

    @Test
    fun loadingKeepsTheSavedOrder() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE favorites (_id INTEGER PRIMARY KEY, rank INTEGER)")
            // Saved order is the reverse of the order the rows were created in.
            listOf(1 to 2, 2 to 1, 3 to 0).forEach { (id, rank) ->
                db.execSQL("INSERT INTO favorites VALUES ($id, $rank)")
            }
            val group = GroupInfo()
            db.query("favorites", null, null, null, null, null, CollectionInfo.LOAD_ORDER).use {
                while (it.moveToNext()) {
                    group.add(
                        WorkspaceItemInfo().apply {
                            id = it.getInt(0)
                            rank = it.getInt(1)
                        },
                    )
                }
            }

            assertThat(group.getContents().map { it.id }).containsExactly(3, 2, 1).inOrder()
        }
    }
}
