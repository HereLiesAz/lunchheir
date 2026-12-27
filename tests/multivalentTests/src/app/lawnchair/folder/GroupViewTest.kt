package app.lawnchair.folder

import android.content.Intent
import android.graphics.Rect
import android.os.UserHandle
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import app.lawnchair.LawnchairApp
import com.android.launcher3.DropTarget
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherSettings
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.SandboxApplication
import com.android.launcher3.widget.PendingAddShortcutInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@SmallTest
// The Folder grid settings come from LawnchairApp.
@Config(application = LawnchairApp::class)
@RunWith(AndroidJUnit4::class)
class GroupViewTest {

    @get:Rule
    val context = SandboxApplication()

    // The folder background asks whether glass can be used, which reads all-files access.
    @Before
    fun addExternalStorage() {
        ShadowEnvironment.addExternalDir("sdcard")
    }

    @Test
    fun wholeAreaDragBoundsCoverTheCompleteWorkspaceFootprint() {
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
        }
        val view = GroupView(context, group)
        view.measure(
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 100)

        val bounds = Rect()
        view.getWorkspaceVisualDragBounds(bounds)

        assertThat(bounds).isEqualTo(Rect(0, 0, 200, 100))
    }

    @Test
    fun aDropIntoAnAreaDoesNotLeaveTheDragImageBehind() {
        val drag = DropTarget.DragObject(context)

        GroupView(context, GroupInfo()).releaseDragView(drag, target = null)

        assertThat(drag.deferDragViewCleanupPostAnimation).isFalse()
    }

    @Test
    fun anAreaHasAVisibleBackground() {
        assertThat(GroupView(context, GroupInfo()).background).isNotNull()
    }

    @Test
    fun iconsUseTheFolderGridRatherThanTheCoveredCells() {
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
        }
        val view = GroupView(context, group).apply {
            repeat(3) { addView(TextView(context)) }
        }

        view.measure(
            MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 600, 400)

        assertThat(view.getChildAt(2).left).isEqualTo(0)
        assertThat(view.getChildAt(2).top).isEqualTo(200)
    }

    @Test
    fun iconsNeverOverlapInASpanTooSmallForTheFolderGrid() {
        val group = GroupInfo().apply {
            spanX = 1
            spanY = 1
        }
        val view = GroupView(context, group).apply {
            repeat(4) { addView(TextView(context)) }
        }

        view.measure(
            MeasureSpec.makeMeasureSpec(60, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(90, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 60, 90)

        // One to a page.
        assertThat((0 until 4).map { view.getChildAt(it).left }).containsExactly(0, 60, 120, 180).inOrder()
    }

    @Test
    fun openGap_movesIconsOutOfTheWayAndClosingItPutsThemBack() {
        val view = GroupView(context, GroupInfo().apply { spanX = 2 }).apply {
            repeat(3) { addView(TextView(context)) }
        }
        view.measure(
            MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 600, 400)
        fun positions() = (0 until view.childCount).map { view.getChildAt(it).let { child -> child.left to child.top } }
        val atRest = positions()

        view.openGap(1)

        assertThat(positions()).containsExactly(atRest[0], atRest[2], 300 to 200).inOrder()

        view.openGap(null)

        assertThat(positions()).isEqualTo(atRest)
    }

    @Test
    fun childrenBeyondOnePageGoOnTheNext() {
        val idp = InvariantDeviceProfile.INSTANCE[context]
        val columns = idp.numFolderColumns[InvariantDeviceProfile.INDEX_DEFAULT]
        val rows = idp.numFolderRows[InvariantDeviceProfile.INDEX_DEFAULT]
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
        }
        // One more than a full Folder page.
        val view = GroupView(context, group).apply {
            repeat(columns * rows + 1) { addView(TextView(context)) }
        }

        view.measure(
            MeasureSpec.makeMeasureSpec(100 * columns, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100 * rows, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 100 * columns, 100 * rows)

        val overflow = view.getChildAt(columns * rows)
        assertThat(overflow.visibility).isEqualTo(View.VISIBLE)
        assertThat(overflow.left).isEqualTo(100 * columns)
        assertThat(overflow.top).isEqualTo(0)

        view.scrollTo(100 * columns, 100)

        assertThat(view.scrollX).isEqualTo(100 * columns)
        assertThat(view.scrollY).isEqualTo(0)
    }

    @Test
    fun childrenWithinWorkspaceSpanDoNotCreateAnOverflowRange() {
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 2
        }
        val view = GroupView(context, group).apply {
            repeat(4) { addView(TextView(context)) }
        }

        view.measure(
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 200)
        view.scrollTo(0, 100)

        assertThat(view.scrollY).isEqualTo(0)
        assertThat((0 until view.childCount).all { view.getChildAt(it).visibility == View.VISIBLE })
            .isTrue()
    }

    @Test
    fun cancelledChildDragRestoresDetachedViewAtOriginalRank() {
        val group = GroupInfo().apply { spanX = 2; spanY = 1 }
        val view = GroupView(context, group)
        val first = TextView(context)
        val second = TextView(context)
        view.addView(first)
        view.addView(second)

        view.removeView(first)
        view.restoreChildAfterUncompletedDrag(first, 0)

        assertThat(view.childCount).isEqualTo(2)
        assertThat(view.getChildAt(0)).isSameInstanceAs(first)
        assertThat(view.getChildAt(1)).isSameInstanceAs(second)
    }

    @Test
    fun preDragCancellationDoesNotDuplicateAttachedChild() {
        val group = GroupInfo().apply { spanX = 2; spanY = 1 }
        val view = GroupView(context, group)
        val child = TextView(context)
        view.addView(child)

        view.restoreChildAfterUncompletedDrag(child, 0)

        assertThat(view.childCount).isEqualTo(1)
        assertThat(view.getChildAt(0)).isSameInstanceAs(child)
    }

    @Test
    fun acceptsPersistedShortcutsNativeFoldersAndWidgetsButRejectsPendingItemsAreasAndDuplicates() {
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
        }
        val view = GroupView(context, group)
        val shortcut = WorkspaceItemInfo()

        val folder = FolderInfo()
        val widget = LauncherAppWidgetInfo().apply { spanX = 2; spanY = 2 }
        assertThat(view.acceptsDrop(shortcut)).isTrue()
        assertThat(view.acceptsDrop(folder)).isTrue()
        assertThat(view.acceptsDrop(widget)).isTrue()
        val pendingShortcut = PendingAddShortcutInfo().apply {
            itemType = LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT
        }
        assertThat(view.acceptsDrop(pendingShortcut)).isFalse()
        assertThat(view.acceptsDrop(GroupInfo())).isFalse()

        group.add(shortcut)
        group.add(folder)
        group.add(widget)

        assertThat(view.acceptsDrop(shortcut)).isFalse()
        assertThat(view.acceptsDrop(folder)).isFalse()
        assertThat(view.acceptsDrop(widget)).isFalse()
    }

    @Test
    fun samePackageFromDifferentProfilesRemainsASeparateAreaChild() {
        val group = GroupInfo()
        val view = GroupView(context, group)
        val personal = WorkspaceItemInfo().apply {
            id = 101
            user = UserHandle.of(0)
            intent = Intent().setPackage("com.example.shared")
        }
        val work = WorkspaceItemInfo().apply {
            id = 102
            user = UserHandle.of(10)
            intent = Intent().setPackage("com.example.shared")
        }
        group.add(personal)

        assertThat(view.acceptsDrop(work)).isTrue()
    }

    @Test
    fun insertionRankUsesVisibleGridPositionAndScrollOffset() {
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
            repeat(4) { add(WorkspaceItemInfo()) }
        }
        val view = GroupView(context, group)

        view.measure(
            MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 400, 400)

        assertThat(view.insertionRankForPoint(300, 100)).isEqualTo(1)
        assertThat(view.insertionRankForPoint(300, 300)).isEqualTo(3)
    }
    @Test
    fun committedDropAttachesTheChildAtItsPersistedRank() {
        val group = GroupInfo().apply { spanX = 2; spanY = 1 }
        val view = GroupView(context, group)
        val first = TextView(context)
        val second = TextView(context)

        view.addView(first)
        view.attachCommittedChild(second, 0)

        assertThat(view.childCount).isEqualTo(2)
        assertThat(view.getChildAt(0)).isSameInstanceAs(second)
        assertThat(view.getChildAt(1)).isSameInstanceAs(first)
    }

    @Test
    fun committedRemovalDetachesTheChildView() {
        val group = GroupInfo().apply { spanX = 2; spanY = 1 }
        val view = GroupView(context, group)
        val child = TextView(context)
        view.addView(child)

        view.removeCommittedChild(child)

        assertThat(view.childCount).isEqualTo(0)
        assertThat(child.parent).isNull()
    }


    @Test
    fun hostedWidgetMeasuresAcrossItsPersistedAreaSpan() {
        val widget = LauncherAppWidgetInfo().apply {
            id = 7
            spanX = 2
            spanY = 2
            cellX = 0
            cellY = 0
        }
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 2
            add(widget)
        }
        val view = GroupView(context, group)
        val child = TextView(context).apply { tag = widget }
        view.addView(child)

        view.measure(
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 200)

        assertThat(child.measuredWidth).isEqualTo(200)
        assertThat(child.measuredHeight).isEqualTo(200)
    }

    @Test
    fun droppingAnExistingChildReordersWithoutDuplicatingIt() {
        val first = WorkspaceItemInfo().apply { id = 1 }
        val second = WorkspaceItemInfo().apply { id = 2 }
        val third = WorkspaceItemInfo().apply { id = 3 }
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
            add(first)
            add(second)
            add(third)
        }
        val view = GroupView(context, group)

        assertThat(view.orderedItemsForDrop(first, 2))
            .containsExactly(second, third, first)
            .inOrder()
    }

    @Test
    fun widgetResizeRejectsOverlappingAndOutOfBoundsSpans() {
        val widget = LauncherAppWidgetInfo().apply {
            id = 11
            cellX = 0
            cellY = 0
            spanX = 1
            spanY = 1
        }
        val shortcut = WorkspaceItemInfo().apply {
            id = 12
            cellX = 1
            cellY = 0
        }
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
            add(widget)
            add(shortcut)
        }
        val view = GroupView(context, group)

        assertThat(view.canResizeWidget(widget, 0, 0, 2, 1)).isFalse()
        assertThat(view.canResizeWidget(widget, 0, 0, 1, 2)).isTrue()
        assertThat(view.canResizeWidget(widget, 1, 0, 1, 1)).isFalse()
        assertThat(view.canResizeWidget(widget, 0, 0, 3, 1)).isFalse()
    }

    @Test
    fun widgetResizeCanMoveItsOriginIntoFreeCells() {
        val widget = LauncherAppWidgetInfo().apply {
            id = 13
            cellX = 1
            cellY = 0
            spanX = 1
            spanY = 1
        }
        val group = GroupInfo().apply {
            spanX = 3
            spanY = 1
            add(widget)
        }
        val view = GroupView(context, group)

        assertThat(view.applyWidgetResize(widget, 0, 0, 2, 1, commit = false)).isTrue()
        assertThat(widget.cellX).isEqualTo(0)
        assertThat(widget.cellY).isEqualTo(0)
        assertThat(widget.spanX).isEqualTo(2)
        assertThat(widget.spanY).isEqualTo(1)
    }

    @Test
    fun widgetChildrenReceiveNativeCellLayoutParams() {
        val widget = LauncherAppWidgetInfo().apply {
            cellX = 1
            cellY = 2
            spanX = 2
            spanY = 3
        }
        val group = GroupInfo().apply { spanX = 3; spanY = 2; add(widget) }
        val view = GroupView(context, group)
        val child = TextView(context).apply { tag = widget }
        view.addView(child)
        view.measure(
            MeasureSpec.makeMeasureSpec(300, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
        )

        val params = child.layoutParams as CellLayoutLayoutParams
        assertThat(params.getCellX()).isEqualTo(1)
        assertThat(params.getCellY()).isEqualTo(2)
        assertThat(params.cellHSpan).isEqualTo(2)
        assertThat(params.cellVSpan).isEqualTo(3)
    }

    @Test
    fun appContentsIncludeAppsInsideNestedFolders() {
        val group = GroupInfo()
        val folder = FolderInfo()
        val shortcut = WorkspaceItemInfo()
        folder.add(shortcut)
        group.add(folder)

        assertThat(group.getAppContents()).containsExactly(shortcut)
    }
}
