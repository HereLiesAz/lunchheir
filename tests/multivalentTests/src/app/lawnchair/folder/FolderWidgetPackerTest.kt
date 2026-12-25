package app.lawnchair.folder

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.launcher3.folder.FolderWidgetPacker
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderWidgetPackerTest {

    @Test
    fun pack_respectsWidgetSpansAndMovesOverflowToAnotherPage() {
        val first = WorkspaceItemInfo()
        val widget = LauncherAppWidgetInfo().apply {
            spanX = 3
            spanY = 2
        }
        val second = WorkspaceItemInfo()
        val third = WorkspaceItemInfo()

        val placements = FolderWidgetPacker.pack(
            listOf<ItemInfo>(first, widget, second, third),
            4,
            2,
        )

        assertThat(placements[0].page).isEqualTo(0)
        assertThat(placements[1].page).isEqualTo(0)
        assertThat(placements[1].cellX).isEqualTo(1)
        assertThat(placements[1].cellY).isEqualTo(0)
        assertThat(placements[2].page).isEqualTo(0)
        assertThat(placements[2].cellX).isEqualTo(0)
        assertThat(placements[2].cellY).isEqualTo(1)
        assertThat(placements[3].page).isEqualTo(1)
    }

    @Test
    fun pack_preservesAvailableWidgetOrigin() {
        val shortcut = WorkspaceItemInfo()
        val widget = LauncherAppWidgetInfo().apply {
            spanX = 2
            spanY = 1
            cellX = 2
            cellY = 0
        }

        val placements = FolderWidgetPacker.pack(
            listOf<ItemInfo>(shortcut, widget),
            4,
            2,
        )

        assertThat(placements[1].cellX).isEqualTo(2)
        assertThat(placements[1].cellY).isEqualTo(0)
        assertThat(widget.cellX).isEqualTo(2)
        assertThat(widget.cellY).isEqualTo(0)
    }

    @Test
    fun pack_relocatesWidgetWhenItsPreferredOriginCollides() {
        val shortcut = WorkspaceItemInfo()
        val widget = LauncherAppWidgetInfo().apply {
            spanX = 2
            spanY = 1
            cellX = 0
            cellY = 0
        }

        val placements = FolderWidgetPacker.pack(
            listOf<ItemInfo>(shortcut, widget),
            4,
            2,
        )

        assertThat(placements[1].cellX).isEqualTo(1)
        assertThat(placements[1].cellY).isEqualTo(0)
    }
}
