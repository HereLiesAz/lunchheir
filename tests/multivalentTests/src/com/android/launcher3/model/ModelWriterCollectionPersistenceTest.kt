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
        setupWorkspacesWithSpaces(screen0 = listOf(Rect(0, 0, 2, 1)))
    }

    private fun createArea(): GroupInfo {
        val area = GroupInfo().apply {
            title = "Persistence test Area"
            spanX = 2
            spanY = 1
        }
        model.getWriter(false, CellPosMapper.DEFAULT, null)
            .addItemToDatabase(area, Favorites.CONTAINER_DESKTOP, 0, 0, 0)
        flushModelTasks()
        return area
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
}
