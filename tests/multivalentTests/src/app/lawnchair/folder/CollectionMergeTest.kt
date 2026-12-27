package app.lawnchair.folder

import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit
import com.android.launcher3.Workspace
import androidx.test.core.app.ApplicationProvider
import android.view.View
import android.os.Looper
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CollectionMergeTest {
    private fun app(id: Int) = WorkspaceItemInfo().apply { this.id = id }

    private fun folder(id: Int, container: Int, vararg children: ItemInfo) = FolderInfo().apply {
        this.id = id
        this.container = container
        children.forEach(::add)
    }

    @Test
    fun appOnApp_mergesWhenTheFolderKeepsAnotherIcon() {
        val (a, b, c) = Triple(app(1), app(2), app(3))
        val parent = folder(10, Favorites.CONTAINER_DESKTOP, a, b, c)

        assertThat(CollectionMerge.canMerge(parent, a, b, true) { null }).isTrue()
    }

    @Test
    fun appOnApp_doesNotMergeTheOnlyTwoIconsOfAFolder() {
        val (a, b) = app(1) to app(2)
        val parent = folder(10, Favorites.CONTAINER_DESKTOP, a, b)

        assertThat(CollectionMerge.canMerge(parent, a, b, true) { null }).isFalse()
    }

    @Test
    fun appOnApp_stopsAtTheNestingLimit() {
        val items = mutableMapOf<Int, ItemInfo>()
        var container = Favorites.CONTAINER_DESKTOP
        for (id in 10 until 10 + FolderNestingRules.MAX_DEPTH - 1) {
            items[id] = folder(id, container)
            container = id
        }
        val deepest = folder(20, container, app(1), app(2))

        assertThat(CollectionMerge.canMerge(deepest, deepest.getContents()[0], app(3), false, items::get)).isFalse()
    }

    @Test
    fun appOnAppInAnArea_merges() {
        val a = app(1)
        val area = GroupInfo().apply { add(a) }

        assertThat(CollectionMerge.canMerge(area, a, app(2), false) { null }).isTrue()
    }

    @Test
    fun aFolderIsNeverMergedOntoAnApp() {
        val a = app(1)
        val area = GroupInfo().apply { add(a) }

        assertThat(CollectionMerge.canMerge(area, a, folder(5, Favorites.CONTAINER_DESKTOP), false) { null }).isFalse()
    }

    @Test
    fun anIconTheDragLingersOnStepsAside() {
        val hover = CollectionMerge.Hover()
        val icon = View(ApplicationProvider.getApplicationContext())
        var steppedAside = 0

        assertThat(hover.offer(icon) { steppedAside++ }).isTrue()
        shadowOf(Looper.getMainLooper()).idleFor(Workspace.NEST_DODGE_TIMEOUT.toLong(), TimeUnit.MILLISECONDS)

        assertThat(steppedAside).isEqualTo(1)
        assertThat(hover.target).isNull()
        assertThat(hover.offer(icon) { steppedAside++ }).isFalse()
    }

    @Test
    fun anIconTheDragLeavesInTimeStaysPut() {
        val hover = CollectionMerge.Hover()
        var steppedAside = 0

        hover.offer(View(ApplicationProvider.getApplicationContext())) { steppedAside++ }
        hover.clear()
        shadowOf(Looper.getMainLooper()).idleFor(Workspace.NEST_DODGE_TIMEOUT.toLong(), TimeUnit.MILLISECONDS)

        assertThat(steppedAside).isEqualTo(0)
    }
}
