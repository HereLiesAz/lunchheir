package app.lawnchair.folder

import android.content.Intent
import android.graphics.Rect
import android.os.UserHandle
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.launcher3.LauncherSettings
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.SandboxApplication
import com.android.launcher3.widget.PendingAddShortcutInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class GroupViewTest {

    @get:Rule
    val context = SandboxApplication()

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
    fun childrenBeyondWorkspaceSpanRemainMeasuredAndScrollable() {
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
        }
        val view = GroupView(context, group).apply {
            repeat(3) { addView(TextView(context)) }
        }

        view.measure(
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 100)

        assertThat(view.childCount).isEqualTo(3)
        assertThat(view.getChildAt(2).visibility).isEqualTo(View.VISIBLE)
        assertThat(view.getChildAt(2).top).isEqualTo(100)

        view.scrollTo(0, 100)

        assertThat(view.scrollY).isEqualTo(100)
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
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 100)

        assertThat(view.insertionRankForPoint(150, 50)).isEqualTo(1)
        assertThat(view.insertionRankForPoint(150, 150)).isEqualTo(3)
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
    fun widgetResizePreviewRejectsOverlapAndPreservesThePackedOrigin() {
        val widget = LauncherAppWidgetInfo().apply {
            id = 71
            spanX = 1
            spanY = 1
            cellX = 1
            cellY = 0
        }
        val precedingShortcut = WorkspaceItemInfo().apply {
            id = 70
            cellX = 0
            cellY = 0
        }
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
            add(precedingShortcut)
            add(widget)
        }
        val view = GroupView(context, group)
        val widgetView = TextView(context).apply {
            tag = widget
            layoutParams = com.android.launcher3.celllayout.CellLayoutLayoutParams(1, 0, 1, 1)
        }

        assertThat(view.createAreaForResize(0, 0, 2, 1, widgetView, false)).isFalse()
        assertThat(view.createAreaForResize(1, 0, 1, 1, widgetView, false)).isTrue()
    }

    @Test
    fun committedWidgetPositionsUsePersistedModelCoordinatesAfterReorder() {
        val first = WorkspaceItemInfo().apply {
            id = 80
            cellX = 0
            cellY = 0
        }
        val widget = LauncherAppWidgetInfo().apply {
            id = 81
            spanX = 1
            spanY = 1
            cellX = 1
            cellY = 0
        }
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
            add(first)
            add(widget)
        }
        val view = GroupView(context, group)
        val shortcutView = TextView(context).apply {
            tag = first
            layoutParams = com.android.launcher3.celllayout.CellLayoutLayoutParams(1, 0, 1, 1)
        }
        val widgetView = TextView(context).apply {
            tag = widget
            layoutParams = com.android.launcher3.celllayout.CellLayoutLayoutParams(0, 0, 1, 1)
        }
        view.addView(shortcutView)
        view.addView(widgetView)

        view.measure(
            MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 100)

        assertThat(shortcutView.left).isEqualTo(0)
        assertThat(widgetView.left).isEqualTo(100)
    }

    @Test
    fun widgetResizePreviewUsesScrollableAreaRows() {
        val widget = LauncherAppWidgetInfo().apply {
            id = 72
            spanX = 1
            spanY = 1
            cellX = 0
            cellY = 0
        }
        val group = GroupInfo().apply {
            spanX = 2
            spanY = 1
            add(widget)
        }
        val view = GroupView(context, group)

        assertThat(view.getResizeCountY(widget, 4)).isAtLeast(4)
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
    fun appContentsIncludeAppsInsideNestedFolders() {
        val group = GroupInfo()
        val folder = FolderInfo()
        val shortcut = WorkspaceItemInfo()
        folder.add(shortcut)
        group.add(folder)

        assertThat(group.appContents).containsExactly(shortcut)
    }
}
