/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.model

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.celllayout.CellPosMapper
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.util.Executors
import com.android.launcher3.util.ModelTestExtensions.bgDataModel
import com.android.launcher3.util.ModelTestExtensions.loadModelSync
import com.android.launcher3.util.TestUtil
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ModelWriterCollectionPersistenceTest : AbstractWorkspaceModelTest() {

    @Before
    override fun setup() {
        super.setup()
        setupWorkspacesWithSpaces(screen0 = listOf(Rect(0, 0, 4, 1)))
    }

    private fun createArea(cellX: Int = 0): GroupInfo {
        val area = GroupInfo().apply {
            title = "Persistence test Area"
            spanX = 2
            spanY = 1
        }
        model.getWriter(false, CellPosMapper.DEFAULT, null)
            .addItemToDatabase(area, Favorites.CONTAINER_DESKTOP, 0, cellX, 0)
        flushModelTasks()
        return area
    }

    private fun createFolder(cellX: Int = 0): FolderInfo {
        val folder = FolderInfo().apply {
            title = "Persistence test Folder"
        }
        model.getWriter(false, CellPosMapper.DEFAULT, null)
            .addItemToDatabase(folder, Favorites.CONTAINER_DESKTOP, 0, cellX, 0)
        flushModelTasks()
        return folder
    }

    private fun flushModelTasks() {
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {}
        TestUtil.runOnExecutorSync(Executors.MAIN_EXECUTOR) {}
    }

    private fun countRows(selection: String, args: Array<String>): Int {
        var count = -1
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            model.modelDbController.query(
                arrayOf(Favorites._ID),
                selection,
                args,
                null,
            ).use { count = it.count }
        }
        return count
    }

    @Test
    fun insertsNewShortcutAndPublishesAreaContentsAfterCommit() {
        val area = createArea()
        val shortcut = getNewItem().apply { title = "Committed child" }

        model.getWriter(false, CellPosMapper.DEFAULT, null)
            .persistCollectionItemsInDatabase(area, listOf(shortcut), area.id, 0, 2, null)
        flushModelTasks()

        assertThat(shortcut.id).isNotEqualTo(com.android.launcher3.model.data.ItemInfo.NO_ID)
        assertThat(area.contents).containsExactly(shortcut)
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND ${Favorites.RANK}=0",
                arrayOf(shortcut.id.toString(), area.id.toString()),
            ),
        ).isEqualTo(1)

        model.forceReload()
        model.loadModelSync()
        val reloadedArea = model.bgDataModel.itemsIdMap[area.id] as GroupInfo
        assertThat(reloadedArea.contents.map { it.id }).containsExactly(shortcut.id)
    }

    @Test
    fun movesChildrenBetweenAreasInOneTransactionAndReloadsBothParents() {
        val source = createArea()
        val target = createArea(cellX = 2)
        val moved = getNewItem().apply { title = "Moved child" }
        val sourceSibling = getNewItem().apply { title = "Source sibling" }
        val targetExisting = getNewItem().apply { title = "Target child" }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)

        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sourceSibling), source.id, 0, 2, null,
        )
        writer.persistCollectionItemsInDatabase(
            target, listOf(targetExisting), target.id, 0, 2, null,
        )
        flushModelTasks()

        writer.persistCollectionMoveInDatabase(
            source,
            listOf(sourceSibling),
            2,
            target,
            listOf(targetExisting, moved),
            2,
            null,
        )
        flushModelTasks()

        assertThat(source.contents).containsExactly(sourceSibling)
        assertThat(target.contents).containsExactly(targetExisting, moved).inOrder()
        assertThat(moved.container).isEqualTo(target.id)
        assertThat(sourceSibling.rank).isEqualTo(0)
        assertThat(moved.rank).isEqualTo(1)

        model.forceReload()
        model.loadModelSync()
        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as GroupInfo
        val reloadedTarget = model.bgDataModel.itemsIdMap[target.id] as GroupInfo
        assertThat(reloadedSource.contents.map { it.id }).containsExactly(sourceSibling.id)
        assertThat(reloadedTarget.contents.map { it.id })
            .containsExactly(targetExisting.id, moved.id).inOrder()
    }

    @Test
    fun crossAreaMoveRollsBackBothParentsWhenAnyTargetRowFails() {
        val source = createArea()
        val target = createArea(cellX = 2)
        val moved = getNewItem().apply { title = "Must remain in source" }
        val sourceSibling = getNewItem().apply { title = "Source sibling" }
        val targetExisting = getNewItem().apply { title = "Target child" }
        val missingTarget = getNewItem().apply {
            id = Int.MAX_VALUE
            title = "Missing target row"
        }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)

        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sourceSibling), source.id, 0, 2, null,
        )
        writer.persistCollectionItemsInDatabase(
            target, listOf(targetExisting), target.id, 0, 2, null,
        )
        flushModelTasks()

        writer.persistCollectionMoveInDatabase(
            source,
            listOf(sourceSibling),
            2,
            target,
            listOf(moved, targetExisting, missingTarget),
            2,
            null,
        )
        flushModelTasks()
        model.loadModelSync()

        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as GroupInfo
        val reloadedTarget = model.bgDataModel.itemsIdMap[target.id] as GroupInfo
        assertThat(reloadedSource.contents.map { it.id })
            .containsExactly(moved.id, sourceSibling.id).inOrder()
        assertThat(reloadedTarget.contents.map { it.id }).containsExactly(targetExisting.id)
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND ${Favorites.RANK}=0",
                arrayOf(moved.id.toString(), source.id.toString()),
            ),
        ).isEqualTo(1)
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND ${Favorites.RANK}=0",
                arrayOf(targetExisting.id.toString(), target.id.toString()),
            ),
        ).isEqualTo(1)
    }

    @Test
    fun extractsChildToWorkspaceAndCompactsAreaInOneTransaction() {
        val source = createArea()
        val moved = getNewItem().apply { title = "Workspace child" }
        val sibling = getNewItem().apply { title = "Remaining child" }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)
        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sibling), source.id, 0, 2, null,
        )
        flushModelTasks()

        var completed = false
        writer.persistCollectionMoveToWorkspaceInDatabase(
            source, listOf(sibling), 2, moved,
            Favorites.CONTAINER_DESKTOP, 0, 2, 0,
        ) { completed = true }
        flushModelTasks()

        assertThat(completed).isTrue()
        assertThat(source.contents).containsExactly(sibling)
        assertThat(sibling.rank).isEqualTo(0)
        assertThat(moved.container).isEqualTo(Favorites.CONTAINER_DESKTOP)
        assertThat(moved.cellX).isEqualTo(2)

        model.forceReload()
        model.loadModelSync()
        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as GroupInfo
        assertThat(reloadedSource.contents.map { it.id }).containsExactly(sibling.id)
        assertThat(model.bgDataModel.itemsIdMap[moved.id]?.container)
            .isEqualTo(Favorites.CONTAINER_DESKTOP)
    }

    @Test
    fun workspaceExtractionRollsBackWhenSourceCompactionFails() {
        val source = createArea()
        val moved = getNewItem().apply { title = "Must remain in Area" }
        val sibling = getNewItem().apply { title = "Source sibling" }
        val missingSibling = getNewItem().apply {
            id = Int.MAX_VALUE
            title = "Missing sibling"
        }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)
        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sibling), source.id, 0, 2, null,
        )
        flushModelTasks()

        var completed = false
        writer.persistCollectionMoveToWorkspaceInDatabase(
            source, listOf(sibling, missingSibling), 2, moved,
            Favorites.CONTAINER_DESKTOP, 0, 2, 0,
        ) { completed = true }
        flushModelTasks()
        model.loadModelSync()

        assertThat(completed).isFalse()
        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as GroupInfo
        assertThat(reloadedSource.contents.map { it.id })
            .containsExactly(moved.id, sibling.id).inOrder()
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=?",
                arrayOf(moved.id.toString(), source.id.toString()),
            ),
        ).isEqualTo(1)
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND ${Favorites.RANK}=1",
                arrayOf(sibling.id.toString(), source.id.toString()),
            ),
        ).isEqualTo(1)
    }

    @Test
    fun partialBatchFailureRollsBackEarlierShortcutInsert() {
        val area = createArea()
        val newShortcut = getNewItem().apply { title = "Must roll back" }
        val missingExistingItem = getNewItem().apply {
            id = Int.MAX_VALUE
            title = "Missing existing row"
        }

        model.getWriter(false, CellPosMapper.DEFAULT, null)
            .persistCollectionItemsInDatabase(
                area,
                listOf(newShortcut, missingExistingItem),
                area.id,
                0,
                2,
                null,
            )
        flushModelTasks()
        model.loadModelSync()

        assertThat(area.contents).isEmpty()
        val reloadedArea = model.bgDataModel.itemsIdMap[area.id] as GroupInfo
        assertThat(reloadedArea.contents).isEmpty()
        assertThat(
            countRows(
                "${Favorites.TITLE}=?",
                arrayOf("Must roll back"),
            ),
        ).isEqualTo(0)
    }

    @Test
    fun movesChildrenFromAreaToNativeFolderInOneTransactionAndReloadsBothParents() {
        val source = createArea()
        val target = createFolder(cellX = 2)
        val moved = getNewItem().apply { title = "Area to Folder" }
        val sourceSibling = getNewItem().apply { title = "Area sibling" }
        val targetExisting = getNewItem().apply { title = "Folder child" }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)

        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sourceSibling), source.id, 0, 2, null,
        )
        writer.persistCollectionItemsInDatabase(
            target, listOf(targetExisting), target.id, 0, 2, null,
        )
        flushModelTasks()

        var completed = false
        writer.persistCollectionMoveInDatabase(
            source,
            listOf(sourceSibling),
            2,
            target,
            listOf(targetExisting, moved),
            4,
        ) { completed = true }
        flushModelTasks()

        assertThat(completed).isTrue()
        assertThat(source.contents).containsExactly(sourceSibling)
        assertThat(target.contents).containsExactly(targetExisting, moved).inOrder()
        assertThat(moved.container).isEqualTo(target.id)
        assertThat(moved.rank).isEqualTo(1)
        assertThat(moved.cellX).isEqualTo(0)
        assertThat(moved.cellY).isEqualTo(0)

        model.forceReload()
        model.loadModelSync()
        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as GroupInfo
        val reloadedTarget = model.bgDataModel.itemsIdMap[target.id] as FolderInfo
        assertThat(reloadedSource.contents.map { it.id }).containsExactly(sourceSibling.id)
        assertThat(reloadedTarget.contents.map { it.id })
            .containsExactly(targetExisting.id, moved.id).inOrder()
    }

    @Test
    fun movesChildrenFromNativeFolderToAreaInOneTransactionAndReloadsBothParents() {
        val source = createFolder()
        val target = createArea(cellX = 2)
        val moved = getNewItem().apply { title = "Folder to Area" }
        val sourceSibling = getNewItem().apply { title = "Folder sibling" }
        val targetExisting = getNewItem().apply { title = "Area child" }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)

        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sourceSibling), source.id, 0, 2, null,
        )
        writer.persistCollectionItemsInDatabase(
            target, listOf(targetExisting), target.id, 0, 2, null,
        )
        flushModelTasks()

        var completed = false
        writer.persistCollectionMoveInDatabase(
            source,
            listOf(sourceSibling),
            4,
            target,
            listOf(targetExisting, moved),
            2,
        ) { completed = true }
        flushModelTasks()

        assertThat(completed).isTrue()
        assertThat(source.contents).containsExactly(sourceSibling)
        assertThat(target.contents).containsExactly(targetExisting, moved).inOrder()
        assertThat(moved.container).isEqualTo(target.id)
        assertThat(sourceSibling.rank).isEqualTo(0)

        model.forceReload()
        model.loadModelSync()
        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as FolderInfo
        val reloadedTarget = model.bgDataModel.itemsIdMap[target.id] as GroupInfo
        assertThat(reloadedSource.contents.map { it.id }).containsExactly(sourceSibling.id)
        assertThat(reloadedTarget.contents.map { it.id })
            .containsExactly(targetExisting.id, moved.id).inOrder()
    }

    @Test
    fun areaToFolderMoveRollsBackBothParentsWhenTargetRowFails() {
        val source = createArea()
        val target = createFolder(cellX = 2)
        val moved = getNewItem().apply { title = "Must remain in Area" }
        val sourceSibling = getNewItem().apply { title = "Area sibling" }
        val targetExisting = getNewItem().apply { title = "Folder child" }
        val missingTarget = getNewItem().apply {
            id = Int.MAX_VALUE
            title = "Missing Folder row"
        }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)

        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sourceSibling), source.id, 0, 2, null,
        )
        writer.persistCollectionItemsInDatabase(
            target, listOf(targetExisting), target.id, 0, 2, null,
        )
        flushModelTasks()

        var completed = false
        writer.persistCollectionMoveInDatabase(
            source,
            listOf(sourceSibling),
            2,
            target,
            listOf(moved, targetExisting, missingTarget),
            4,
        ) { completed = true }
        flushModelTasks()
        model.loadModelSync()

        assertThat(completed).isFalse()

        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as GroupInfo
        val reloadedTarget = model.bgDataModel.itemsIdMap[target.id] as FolderInfo
        assertThat(reloadedSource.contents.map { it.id })
            .containsExactly(moved.id, sourceSibling.id).inOrder()
        assertThat(reloadedTarget.contents.map { it.id }).containsExactly(targetExisting.id)
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND ${Favorites.RANK}=0",
                arrayOf(moved.id.toString(), source.id.toString()),
            ),
        ).isEqualTo(1)
    }

    @Test
    fun folderToAreaMoveRollsBackBothParentsWhenTargetRowFails() {
        val source = createFolder()
        val target = createArea(cellX = 2)
        val moved = getNewItem().apply { title = "Must remain in Folder" }
        val sourceSibling = getNewItem().apply { title = "Folder sibling" }
        val targetExisting = getNewItem().apply { title = "Area child" }
        val missingTarget = getNewItem().apply {
            id = Int.MAX_VALUE
            title = "Missing Area row"
        }
        val writer = model.getWriter(false, CellPosMapper.DEFAULT, null)

        writer.persistCollectionItemsInDatabase(
            source, listOf(moved, sourceSibling), source.id, 0, 2, null,
        )
        writer.persistCollectionItemsInDatabase(
            target, listOf(targetExisting), target.id, 0, 2, null,
        )
        flushModelTasks()

        var completed = false
        writer.persistCollectionMoveInDatabase(
            source,
            listOf(sourceSibling),
            4,
            target,
            listOf(moved, targetExisting, missingTarget),
            2,
        ) { completed = true }
        flushModelTasks()
        model.loadModelSync()

        assertThat(completed).isFalse()

        val reloadedSource = model.bgDataModel.itemsIdMap[source.id] as FolderInfo
        val reloadedTarget = model.bgDataModel.itemsIdMap[target.id] as GroupInfo
        assertThat(reloadedSource.contents.map { it.id })
            .containsExactly(moved.id, sourceSibling.id).inOrder()
        assertThat(reloadedTarget.contents.map { it.id }).containsExactly(targetExisting.id)
        assertThat(
            countRows(
                "${Favorites._ID}=? AND ${Favorites.CONTAINER}=? AND ${Favorites.RANK}=0",
                arrayOf(moved.id.toString(), source.id.toString()),
            ),
        ).isEqualTo(1)
    }

}
