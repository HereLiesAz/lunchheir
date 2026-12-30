package app.lawnchair.folder

import android.content.Intent
import android.graphics.Rect
import android.os.UserHandle
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import app.lawnchair.LawnchairApp
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager
import com.android.launcher3.DropTarget
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.CellLayout
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.Workspace
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.folder.FolderPagedView
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.ActivityContextWrapper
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
    val sandbox = SandboxApplication()

    // FolderPagedView needs an ActivityContext for its device profile and view cache.
    private val context by lazy { ActivityContextWrapper(sandbox) }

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

    private fun icon(id: Int = 0) = TextView(context).apply { tag = WorkspaceItemInfo().also { it.id = id } }

    private fun area(width: Int, height: Int, icons: Int, spanX: Int = 2): GroupView {
        val view = GroupView(context, GroupInfo().also { it.spanX = spanX })
        repeat(icons) { view.addItemView(icon(it + 1)) }
        view.lay(width, height)
        return view
    }

    private fun GroupView.lay(width: Int, height: Int) {
        measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        layout(0, 0, width, height)
    }

    private val GroupView.pages get() = findViewById<FolderPagedView>(R.id.folder_content)

    private val View.cell get() = (layoutParams as CellLayoutLayoutParams).let { it.getCellX() to it.getCellY() }

    @Test
    fun iconsAreCellsOfFolderPages() {
        val view = area(1200, 1200, icons = 4)

        view.itemViews.forEach { assertThat(view.pages.getPageForView(it)).isNotNull() }
        assertThat(view.itemViews.map { it.cell }).containsExactly(0 to 0, 1 to 0, 0 to 1, 1 to 1).inOrder()
        // Whole icons, inside their page.
        view.itemViews.forEach {
            assertThat(it.top).isAtLeast(0)
            assertThat(it.bottom).isAtMost(view.height)
        }
    }

    @Test
    fun iconsBeyondWhatFitsGoOnFurtherPagesAndOnlyThenTakeSwipes() {
        val idp = InvariantDeviceProfile.INSTANCE[context]
        val perPage = idp.numFolderColumns[InvariantDeviceProfile.INDEX_DEFAULT] *
            idp.numFolderRows[InvariantDeviceProfile.INDEX_DEFAULT]

        assertThat(area(1200, 1200, icons = 2).consumesTouch()).isFalse()
        val full = area(4000, 4000, icons = perPage + 1)

        assertThat(full.pages.pageCount).isEqualTo(2)
        assertThat(full.consumesTouch()).isTrue()
    }

    @Test
    fun cancelledChildDragRestoresTheViewAtItsRank() {
        val view = area(1200, 1200, icons = 2)
        val (first, second) = view.itemViews

        view.removeCommittedChild(first)
        view.restoreChildAfterUncompletedDrag(first, 0)
        view.restoreChildAfterUncompletedDrag(second, 0)

        assertThat(view.itemViews).containsExactly(first, second).inOrder()
    }

    @Test
    fun committedDropAttachesTheChildAtItsPersistedRank() {
        val view = area(1200, 1200, icons = 1)
        val dropped = icon(9)

        view.attachCommittedChild(dropped, 0)

        assertThat(view.itemViews.first()).isSameInstanceAs(dropped)
        assertThat(dropped.cell).isEqualTo(0 to 0)
        assertThat(GroupView.of(dropped)).isSameInstanceAs(view)
    }

    @Test
    fun theFooterHasTheDotsLeftAndTheNameRightUnderThePages() {
        val group = GroupInfo().apply {
            spanX = 4
            title = "Tools"
        }
        val view = GroupView(context, group)
        repeat(80) { view.addItemView(icon(it + 1)) }
        view.lay(800, 800)
        view.lay(800, 800)

        val dots = view.findViewById<View>(R.id.folder_page_indicator)
        val title = view.findViewById<TextView>(R.id.area_title)
        assertThat(title.text.toString()).isEqualTo("Tools")
        assertThat(title.hasOnClickListeners()).isTrue()
        assertThat(dots.right).isAtMost(title.left)
        assertThat(dots.left).isLessThan(view.width / 4)
        assertThat(title.right).isGreaterThan(view.width * 3 / 4)
        listOf(dots, title).forEach {
            assertThat(it.top).isAtLeast(view.pages.bottom)
            assertThat(it.bottom).isLessThan(view.height)
        }
    }

    // The name is what opens the menu, so there is always one to tap.
    @Test
    fun anUntitledAreaStillHasANameToTap() {
        val title = GroupView(context, GroupInfo()).findViewById<TextView>(R.id.area_title)

        assertThat(title.text.toString()).isEqualTo("Group")
    }

    @Test
    fun anItemInAnAreaHasNoWorkspacePosition() {
        val view = area(width = 400, height = 400, icons = 1)

        assertThat(Workspace.workspaceGridOf(view.itemViews.single())).isNull()
    }

    @Test
    fun aRenamedAreaShowsItsNewName() {
        val group = GroupInfo()
        val view = GroupView(context, group)

        group.title = "Tools"
        view.refreshTitle()

        assertThat(view.findViewById<TextView>(R.id.area_title).text.toString()).isEqualTo("Tools")
    }

    @Test
    fun anEmptyAreaStillHasAPageToDropOnto() {
        assertThat(area(600, 600, icons = 0).pages.pageCount).isEqualTo(1)
    }

    @Test
    fun onlyAOneCellAreaOnTheHomeScreenIsTurnedIntoAFolder() {
        fun group(x: Int, y: Int) = GroupInfo().apply {
            container = LauncherSettings.Favorites.CONTAINER_DESKTOP
            spanX = x
            spanY = y
        }

        assertThat(GroupView.isOneCell(group(1, 1))).isTrue()
        assertThat(GroupView.isOneCell(group(2, 1))).isFalse()
        assertThat(GroupView.isOneCell(group(1, 2))).isFalse()
    }

    @Test
    fun theWorkspaceGridDoesNotPadAnAreaAsItWouldAnIcon() {
        val view = GroupView(context, GroupInfo().also { it.id = 1 })
        val themed = ActivityContextWrapper(sandbox, R.style.AppTheme)
        val cells = (LayoutInflater.from(themed).inflate(R.layout.workspace_screen, null) as CellLayout).apply {
            setCellDimensions(-1, -1)
            setGridSize(4, 4)
        }
        cells.addViewToCellLayout(view, -1, 1, CellLayoutLayoutParams(0, 0, 2, 2), true)

        cells.measure(
            MeasureSpec.makeMeasureSpec(800, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(1600, MeasureSpec.EXACTLY),
        )

        assertThat(view.paddingTop).isEqualTo(0)
        assertThat(view.paddingLeft).isEqualTo(0)
        // The pages, which are what take swipes, reach the Area's sides and stop at the footer.
        assertThat(view.pages.measuredWidth).isEqualTo(view.measuredWidth)
        assertThat(view.pages.measuredHeight).isEqualTo(view.measuredHeight - view.footerStrip)
    }

    @Test
    fun aPagingSwipeMayStartBesideAnAreaButNotAboveOrBelowIt() {
        val area = Rect(100, 100, 300, 300)

        assertThat(GroupPageSwipeController.inSwipeZone(area, 80, 200, 24)).isTrue()
        assertThat(GroupPageSwipeController.inSwipeZone(area, 320, 200, 24)).isTrue()
        assertThat(GroupPageSwipeController.inSwipeZone(area, 60, 200, 24)).isFalse()
        assertThat(GroupPageSwipeController.inSwipeZone(area, 200, 90, 24)).isFalse()
        assertThat(GroupPageSwipeController.inSwipeZone(area, 200, 310, 24)).isFalse()
    }

    @Test
    fun aFolderInsideAFolderCanBeAnimated() {
        val themed = ActivityContextWrapper(sandbox, R.style.AppTheme)
        val icon = FolderIcon.inflateIcon(R.layout.folder_icon, themed, null, FolderInfo())

        assertThat(FolderAnimationSpringBuilderManager.getBubbleTextView(icon))
            .isSameInstanceAs(icon.folderName)
    }

    @Test
    fun anAreaCannotShrinkBelowItsWidgets() {
        val group = GroupInfo().apply {
            add(LauncherAppWidgetInfo().apply { spanX = 3; spanY = 2 })
        }
        val view = GroupView(context, group)

        assertThat(view.getMinSpanX()).isEqualTo(3)
        assertThat(view.getMinSpanY()).isEqualTo(2)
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
