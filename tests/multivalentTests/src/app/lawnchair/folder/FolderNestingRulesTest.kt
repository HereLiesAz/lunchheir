package app.lawnchair.folder

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderNestingRulesTest {

    @Test
    fun canNest_acceptsDepthFourAndRejectsDepthFive() {
        val root = folder(1, Favorites.CONTAINER_DESKTOP)
        val levelTwo = folder(2, root.id).also(root::add)
        val levelThree = folder(3, levelTwo.id).also(levelTwo::add)
        val levelFour = folder(4, levelThree.id).also(levelThree::add)
        val candidateAtDepthFour = folder(5, Favorites.CONTAINER_DESKTOP)
        val candidateAtDepthFive = folder(6, Favorites.CONTAINER_DESKTOP)

        val folders = listOf(
            root,
            levelTwo,
            levelThree,
            levelFour,
            candidateAtDepthFour,
            candidateAtDepthFive,
        )
        assertThat(FolderNestingRules.canNest(levelThree, candidateAtDepthFour, folders)).isTrue()
        assertThat(FolderNestingRules.canNest(levelFour, candidateAtDepthFive, folders)).isFalse()
    }

    @Test
    fun canNest_includesTheChildSubtreeDepth() {
        val parent = folder(1, Favorites.CONTAINER_DESKTOP)
        val child = folder(2, Favorites.CONTAINER_DESKTOP)
        val grandchild = folder(3, child.id).also(child::add)
        val greatGrandchild = folder(4, grandchild.id).also(grandchild::add)
        val folders = listOf(parent, child, grandchild, greatGrandchild)

        assertThat(FolderNestingRules.canNest(parent, child, folders)).isTrue()

        val fifthLevel = folder(5, greatGrandchild.id).also(greatGrandchild::add)
        assertThat(
            FolderNestingRules.canNest(parent, child, folders + fifthLevel),
        ).isFalse()
    }

    @Test
    fun canNest_rejectsDuplicateRanksInParentAndChildSubtree() {
        val parent = folder(1, Favorites.CONTAINER_DESKTOP)
        val firstApp = WorkspaceItemInfo().apply {
            id = 10
            rank = 0
        }
        val secondApp = WorkspaceItemInfo().apply {
            id = 11
            rank = 0
        }
        parent.add(firstApp)
        parent.add(secondApp)
        secondApp.rank = 0

        val child = folder(2, Favorites.CONTAINER_DESKTOP)
        assertThat(FolderNestingRules.canNest(parent, child, listOf(parent, child))).isFalse()

        parent.remove(firstApp)
        parent.remove(secondApp)
        val nested = folder(3, child.id)
        val duplicateRankChild = folder(4, child.id)
        child.add(nested)
        child.add(duplicateRankChild)
        duplicateRankChild.rank = nested.rank

        assertThat(FolderNestingRules.canNest(parent, child, listOf(parent, child, nested, duplicateRankChild)))
            .isFalse()
    }

    @Test
    fun canNest_rejectsSelfAncestorAndDescendantCycles() {
        val root = folder(1, Favorites.CONTAINER_DESKTOP)
        val child = folder(2, root.id).also(root::add)
        val folders = listOf(root, child)

        assertThat(FolderNestingRules.canNest(root, root, folders)).isFalse()
        assertThat(FolderNestingRules.canNest(child, root, folders)).isFalse()
    }

    @Test
    fun canNest_rejectsStaleParentAfterTheChildWasAlreadyAdded() {
        val parent = folder(1, Favorites.CONTAINER_DESKTOP)
        val child = folder(2, Favorites.CONTAINER_DESKTOP)
        val folders = listOf(parent, child)

        assertThat(FolderNestingRules.canNest(parent, child, folders)).isTrue()

        parent.add(child)
        child.container = parent.id
        assertThat(FolderNestingRules.canNest(parent, child, folders)).isFalse()
    }

    @Test
    fun canNest_rejectsChildAfterItsSubtreeChangesToACycle() {
        val parent = folder(1, Favorites.CONTAINER_DESKTOP)
        val child = folder(2, Favorites.CONTAINER_DESKTOP)
        val descendant = folder(3, child.id)
        val folders = listOf(parent, child, descendant)

        assertThat(FolderNestingRules.canNest(parent, child, folders)).isTrue()

        child.add(descendant)
        descendant.add(child)
        child.container = descendant.id

        assertThat(FolderNestingRules.canNest(parent, child, folders)).isFalse()
    }

    @Test
    fun canNest_rejectsExistingCyclesAndDuplicateSubtreeIds() {
        val destination = folder(1, Favorites.CONTAINER_DESKTOP)
        val first = folder(2, Favorites.CONTAINER_DESKTOP)
        val second = folder(3, first.id).also(first::add)
        first.add(second)
        second.add(first)
        first.container = second.id

        assertThat(FolderNestingRules.canNest(destination, first, listOf(destination, first, second)))
            .isFalse()
    }

    @Test
    fun invalidNestedIds_recoversMissingParentsWrongTypesCyclesAndDepthOverflow() {
        val rows = listOf(
            FolderNestingRules.FolderRow(1, Favorites.ITEM_TYPE_FOLDER, Favorites.CONTAINER_DESKTOP),
            FolderNestingRules.FolderRow(2, Favorites.ITEM_TYPE_FOLDER, 1),
            FolderNestingRules.FolderRow(3, Favorites.ITEM_TYPE_FOLDER, 2),
            FolderNestingRules.FolderRow(4, Favorites.ITEM_TYPE_FOLDER, 3),
            FolderNestingRules.FolderRow(5, Favorites.ITEM_TYPE_FOLDER, 4),
            FolderNestingRules.FolderRow(6, Favorites.ITEM_TYPE_FOLDER, 7),
            FolderNestingRules.FolderRow(7, Favorites.ITEM_TYPE_FOLDER, 6),
            FolderNestingRules.FolderRow(8, Favorites.ITEM_TYPE_FOLDER, 999),
            FolderNestingRules.FolderRow(9, Favorites.ITEM_TYPE_GROUP, 1),
            FolderNestingRules.FolderRow(10, Favorites.ITEM_TYPE_APPLICATION, 9),
            FolderNestingRules.FolderRow(11, Favorites.ITEM_TYPE_FOLDER, 9),
        )

        assertThat(FolderNestingRules.invalidNestedIds(rows))
            .containsExactly(5, 6, 8, 9)
    }

    @Test
    fun invalidNestedIds_allowsHostedWidgetsInsideNativeFolders() {
        val rows = listOf(
            FolderNestingRules.FolderRow(
                1, Favorites.ITEM_TYPE_FOLDER, Favorites.CONTAINER_DESKTOP,
            ),
            FolderNestingRules.FolderRow(
                2, Favorites.ITEM_TYPE_APPWIDGET, 1, spanX = 2, spanY = 2,
            ),
            FolderNestingRules.FolderRow(
                3, Favorites.ITEM_TYPE_CUSTOM_APPWIDGET, 1, spanX = 3, spanY = 1,
            ),
        )

        assertThat(FolderNestingRules.invalidNestedIds(rows, folderColumns = 3, folderRows = 3))
            .isEmpty()
    }

    @Test
    fun invalidNestedIds_rejectsFolderWidgetsThatExceedPageBounds() {
        val rows = listOf(
            FolderNestingRules.FolderRow(
                1, Favorites.ITEM_TYPE_FOLDER, Favorites.CONTAINER_DESKTOP,
            ),
            FolderNestingRules.FolderRow(
                2, Favorites.ITEM_TYPE_APPWIDGET, 1, spanX = 4, spanY = 1,
            ),
            FolderNestingRules.FolderRow(
                3, Favorites.ITEM_TYPE_CUSTOM_APPWIDGET, 1, spanX = 2, spanY = 4,
            ),
        )

        assertThat(FolderNestingRules.invalidNestedIds(rows, folderColumns = 3, folderRows = 3))
            .containsExactly(2, 3)
    }

    @Test
    fun invalidNestedIds_detectsSelfAndLongerCycles() {
        val rows = listOf(
            FolderNestingRules.FolderRow(1, Favorites.ITEM_TYPE_FOLDER, 1),
            FolderNestingRules.FolderRow(2, Favorites.ITEM_TYPE_FOLDER, 3),
            FolderNestingRules.FolderRow(3, Favorites.ITEM_TYPE_FOLDER, 4),
            FolderNestingRules.FolderRow(4, Favorites.ITEM_TYPE_FOLDER, 2),
        )

        assertThat(FolderNestingRules.invalidNestedIds(rows)).containsExactly(1, 2)
    }

    @Test
    fun movingNestedSubtreeBetweenValidParents_preservesDescendants() {
        val oldParent = folder(1, Favorites.CONTAINER_DESKTOP)
        val newParent = folder(2, Favorites.CONTAINER_DESKTOP)
        val child = folder(3, oldParent.id)
        val descendant = folder(4, child.id)
        oldParent.add(child)
        child.add(descendant)
        val folders = listOf(oldParent, newParent, child, descendant)

        assertThat(FolderNestingRules.canNest(newParent, child, folders)).isTrue()

        oldParent.remove(child)
        newParent.add(child)
        child.container = newParent.id

        assertThat(oldParent.getContents()).isEmpty()
        assertThat(newParent.getContents().map { it.id }).containsExactly(3)
        assertThat(child.getContents().map { it.id }).containsExactly(4)
        assertThat(descendant.container).isEqualTo(child.id)
    }

    @Test
    fun invalidNestedIds_allowsValidFolderGroupAndAppPairChildren() {
        val rows = listOf(
            FolderNestingRules.FolderRow(1, Favorites.ITEM_TYPE_FOLDER, Favorites.CONTAINER_HOTSEAT),
            FolderNestingRules.FolderRow(2, Favorites.ITEM_TYPE_FOLDER, 1),
            FolderNestingRules.FolderRow(3, Favorites.ITEM_TYPE_APPLICATION, 2),
            FolderNestingRules.FolderRow(4, Favorites.ITEM_TYPE_APP_PAIR, 2),
            FolderNestingRules.FolderRow(5, Favorites.ITEM_TYPE_GROUP, Favorites.CONTAINER_DESKTOP),
            FolderNestingRules.FolderRow(6, Favorites.ITEM_TYPE_APPLICATION, 5),
            FolderNestingRules.FolderRow(7, Favorites.ITEM_TYPE_DEEP_SHORTCUT, 5),
            FolderNestingRules.FolderRow(8, Favorites.ITEM_TYPE_APP_PAIR, Favorites.CONTAINER_DESKTOP),
            FolderNestingRules.FolderRow(9, Favorites.ITEM_TYPE_SHORTCUT, 8),
        )

        assertThat(FolderNestingRules.invalidNestedIds(rows)).isEmpty()
    }

    @Test
    fun collectionAddMethods_areIdempotentByChildId() {
        val child = WorkspaceItemInfo().apply { id = 42 }
        val duplicate = WorkspaceItemInfo().apply { id = 42 }

        val folder = FolderInfo()
        folder.add(child)
        folder.add(duplicate)
        assertThat(folder.getContents()).hasSize(1)

        val group = GroupInfo()
        group.add(child)
        group.add(duplicate)
        assertThat(group.getContents()).hasSize(1)

        val pair = AppPairInfo()
        pair.add(child)
        pair.add(duplicate)
        assertThat(pair.getContents()).hasSize(1)
    }

    @Test
    fun canNest_acceptsFoldersWhoseRootIsAnArea() {
        val area = GroupInfo().apply {
            id = 1
            container = Favorites.CONTAINER_DESKTOP
        }
        val parent = folder(2, area.id).also(area::add)
        val child = folder(3, Favorites.CONTAINER_DESKTOP)

        assertThat(
            FolderNestingRules.canNest(parent, child, listOf(parent, child), setOf(area.id)),
        ).isTrue()
    }

    @Test
    fun invalidNestedIds_allowsFolderSubtreesInsideAreas() {
        val rows = listOf(
            FolderNestingRules.FolderRow(
                1,
                Favorites.ITEM_TYPE_GROUP,
                Favorites.CONTAINER_DESKTOP,
            ),
            FolderNestingRules.FolderRow(2, Favorites.ITEM_TYPE_FOLDER, 1),
            FolderNestingRules.FolderRow(3, Favorites.ITEM_TYPE_FOLDER, 2),
            FolderNestingRules.FolderRow(4, Favorites.ITEM_TYPE_APPLICATION, 3),
        )

        assertThat(FolderNestingRules.invalidNestedIds(rows)).isEmpty()
    }

    @Test
    fun canDropInto_acceptsTopLevelFoldersOnly() {
        val target = folder(1, Favorites.CONTAINER_DESKTOP)
        val dragged = folder(2, Favorites.CONTAINER_HOTSEAT)
        val nested = folder(3, target.id)

        assertThat(FolderNestingRules.canDropInto(dragged, target)).isTrue()
        assertThat(FolderNestingRules.canDropInto(target, target)).isFalse()
        assertThat(FolderNestingRules.canDropInto(nested, dragged)).isFalse()
        assertThat(FolderNestingRules.canDropInto(WorkspaceItemInfo(), target)).isFalse()
    }

    @Test
    fun canDropInto_refusesSubtreesThatWouldExceedMaxDepth() {
        val target = folder(1, Favorites.CONTAINER_DESKTOP)
        val dragged = folder(2, Favorites.CONTAINER_DESKTOP)
        val second = folder(3, dragged.id).also(dragged::add)
        val third = folder(4, second.id).also(second::add)

        assertThat(FolderNestingRules.canDropInto(dragged, target)).isTrue()
        folder(5, third.id).also(third::add)
        assertThat(FolderNestingRules.canDropInto(dragged, target)).isFalse()
    }

    private fun folder(id: Int, container: Int) = FolderInfo().apply {
        this.id = id
        this.container = container
    }
}
