package app.lawnchair.folder

import android.content.ContentValues
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import app.lawnchair.LawnchairApp
import app.lawnchair.ShadowModelLauncherApps
import app.lawnchair.ShadowNoSubscriptionsPolicy
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.GroupInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.Executors
import com.android.launcher3.util.ModelTestExtensions.addItem
import com.android.launcher3.util.ModelTestExtensions.bgDataModel
import com.android.launcher3.util.ModelTestExtensions.clearModelDb
import com.android.launcher3.util.ModelTestExtensions.loadModelSync
import com.android.launcher3.util.ModelTestExtensions.initItems
import com.android.launcher3.util.SandboxApplication
import com.android.launcher3.util.TestUtil
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@SmallTest
// The theme reads LawnchairApp.instance.
@Config(
    application = LawnchairApp::class,
    shadows = [ShadowModelLauncherApps::class, ShadowNoSubscriptionsPolicy::class],
)
// Model loading blocks on the main thread, so the test cannot run on it.
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@RunWith(AndroidJUnit4::class)
class GroupPromotionTest {

    @get:Rule val context = SandboxApplication().withModelDependency()

    private val model
        get() = LauncherAppState.getInstance(context).model

    @Before
    fun setUp() {
        model.clearModelDb()
    }

    @After
    fun tearDown() {
        model.clearModelDb()
    }

    @Test
    fun createPlan_preservesChildOrderAndFindsAContiguousSpan() {
        val first = WorkspaceItemInfo()
        val second = WorkspaceItemInfo()
        val folder = FolderInfo().apply {
            cellX = 0
            cellY = 0
            add(first)
            add(second)
        }

        val result = GroupPromotion.createPlan(folder, emptySet(), 4, 5)

        assertThat(result).isInstanceOf(GroupPromotion.PlanResult.Ready::class.java)
        val plan = result as GroupPromotion.PlanResult.Ready
        assertThat(plan.items).containsExactly(first, second).inOrder()
        assertThat(plan.placement.span.cells).isAtLeast(2)
    }

    @Test
    fun createPlan_keepsNestedFoldersAndSizesTheAreaForWidgets() {
        val nested = FolderInfo()
        val widget = LauncherAppWidgetInfo().apply {
            spanX = 3
            spanY = 2
        }
        val folder = FolderInfo().apply {
            cellX = 0
            cellY = 0
            add(nested)
            add(widget)
        }

        val result = GroupPromotion.createPlan(folder, emptySet(), 4, 5) as GroupPromotion.PlanResult.Ready

        assertThat(result.items).containsExactly(nested, widget).inOrder()
        assertThat(result.placement.span.x).isAtLeast(3)
        assertThat(result.placement.span.y).isAtLeast(2)
    }

    @Test
    fun createPlan_refusesAnAppPairWithoutMutatingFolder() {
        val app = WorkspaceItemInfo()
        val pair = AppPairInfo()
        val folder = FolderInfo().apply {
            cellX = 0
            cellY = 0
            add(app)
            add(pair)
        }

        val result = GroupPromotion.createPlan(folder, emptySet(), 4, 5)

        assertThat(result).isEqualTo(GroupPromotion.PlanResult.UnsupportedChild)
        assertThat(folder.getContents()).containsExactly(app, pair).inOrder()
    }

    @Test
    fun createPlan_takesWhateverRoomThereIsButNotASingleCell() {
        val folder = FolderInfo().apply {
            cellX = 0
            cellY = 0
            add(WorkspaceItemInfo())
            add(WorkspaceItemInfo())
            add(WorkspaceItemInfo())
        }

        val result = GroupPromotion.createPlan(folder, emptySet(), 2, 1) as GroupPromotion.PlanResult.Ready

        assertThat(result.placement.span).isEqualTo(GroupPlacement.Span(2, 1))
        // A one-cell Area is a Folder already.
        assertThat(GroupPromotion.createPlan(folder, setOf(1 to 0), 2, 1))
            .isEqualTo(GroupPromotion.PlanResult.NoRoom)
    }

    @Test
    fun createPlan_rejectsInvalidWorkspaceOrigin() {
        val folder = FolderInfo().apply {
            cellX = 4
            cellY = 0
            add(WorkspaceItemInfo())
        }

        assertThat(GroupPromotion.createPlan(folder, emptySet(), 4, 5))
            .isEqualTo(GroupPromotion.PlanResult.InvalidPlacement)
    }

    @Test
    fun promote_preservesParentIdentityMetadataChildIdsAndOrder() {
        val folder = seedFolder()
        GroupPromotion.promote(context, folder)
        drainModelExecutor()

        // Repeating the same request after reload is an idempotent no-op.
        GroupPromotion.promote(context, folder)
        drainModelExecutor()

        val group = readSingleGroup()
        var loadedItem: Any? = null
        // The conversion forces a reload, and only a loaded model answers.
        model.loadModelSync()
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            loadedItem = model.bgDataModel.itemsIdMap[1]
        }
        assertThat(loadedItem).isInstanceOf(GroupInfo::class.java)
        val loadedGroup = loadedItem as GroupInfo
        assertThat(loadedGroup.spanX).isEqualTo(group.spanX)
        assertThat(loadedGroup.spanY).isEqualTo(group.spanY)
        assertThat(loadedGroup.collectionConfigJson).isEqualTo(group.collectionConfig)
        assertThat(group.id).isEqualTo(1)
        assertThat(group.title).isEqualTo("Preserved folder")
        assertThat(group.smartRule).isEqualTo(testRule)
        assertThat(group.spanX * group.spanY).isAtLeast(2)
        assertThat(group.childIds).containsExactly(2, 3).inOrder()
        assertThat(group.childRanks).containsExactly(0, 1).inOrder()
        assertThat(group.childContainers).containsExactly(1, 1)
        assertThat(group.parentRowExists).isTrue()
        assertThat(group.collectionConfig).isEqualTo(
            CollectionConfigEnvelope(areaSpanX = group.spanX, areaSpanY = group.spanY).encode(),
        )
    }

    @Test
    fun areaToFolder_reloadsOriginalParentAndOrderedChildren() {
        val folder = seedFolder()
        GroupPromotion.promote(context, folder)
        drainModelExecutor()
        // As a running launcher would, or the request finds no loaded model and is dropped.
        model.loadModelSync()

        CollectionConversion.toFolder(context, folder.id)
        drainModelExecutor()

        // Repeating the reverse request is also an idempotent no-op.
        CollectionConversion.toFolder(context, folder.id)
        drainModelExecutor()

        var loadedItem: Any? = null
        // The conversion forces a reload, and only a loaded model answers.
        model.loadModelSync()
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            loadedItem = model.bgDataModel.itemsIdMap[folder.id]
        }
        assertThat(loadedItem).isInstanceOf(FolderInfo::class.java)
        val restored = loadedItem as FolderInfo
        assertThat(restored.id).isEqualTo(1)
        assertThat(restored.title).isEqualTo("Preserved folder")
        assertThat(restored.smartRule).isEqualTo(testRule)
        assertThat(restored.spanX).isEqualTo(1)
        assertThat(restored.spanY).isEqualTo(1)
        assertThat(restored.getContents().map { it.id }).containsExactly(2, 3).inOrder()
        assertThat(restored.getContents().map { it.rank }).containsExactly(0, 1).inOrder()
        val config = CollectionConfigEnvelope.decode(
            restored.collectionConfigJson,
            com.android.launcher3.model.data.CollectionInfo.PresentationMode.FOLDER,
        )
        assertThat(config.areaSpanX).isEqualTo(2)
        assertThat(config.areaSpanY).isEqualTo(1)
    }

    @Test
    fun promote_rollsBackParentAndChildUpdatesWhenParentUpdateFails() {
        val folder = seedFolder()
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            model.modelDbController.getDb().execSQL(
                "CREATE TRIGGER reject_group_promotion_update " +
                    "BEFORE UPDATE OF itemType ON favorites WHEN OLD._id = 1 " +
                    "BEGIN SELECT RAISE(ABORT, 'forced conversion failure'); END",
            )
        }

        GroupPromotion.promote(context, folder)
        drainModelExecutor()

        val state = readRollbackState()
        assertThat(state.folderRowExists).isTrue()
        assertThat(state.groupRowCount).isEqualTo(0)
        assertThat(state.childContainers).containsExactly(1, 1).inOrder()
        assertThat(state.childRanks).containsExactly(0, 1).inOrder()
    }

    // Nesting wrote through a ModelWriter with no position mapper and crashed the model thread.
    @Test
    fun nest_movesAFolderIntoAnother() {
        seedFolder()
        model.addItem(
            title = "Outer folder",
            type = Favorites.ITEM_TYPE_FOLDER,
            container = Favorites.CONTAINER_DESKTOP,
            x = 1,
            y = 1,
            id = 4,
        )
        // An empty Folder does not survive a load.
        model.addItem(
            title = "Third app",
            type = Favorites.ITEM_TYPE_APPLICATION,
            container = 4,
            x = 0,
            y = 0,
            id = 5,
            restoreFlags = WorkspaceItemInfo.FLAG_RESTORED_ICON or WorkspaceItemInfo.FLAG_RESTORE_STARTED,
        )
        // Seeding marked the model loaded; reload so it reads the rows added since.
        model.forceReload()
        model.loadModelSync()

        FolderNesting.nest(context, 1, 4)
        drainModelExecutor()

        model.loadModelSync()
        var container: Int? = null
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            container = model.bgDataModel.itemsIdMap[1]?.container
        }
        assertThat(container).isEqualTo(4)
    }

    private val testRule = SmartRule(SmartCategory.GAME).toJson()

    /**
     * Row 0 of the first screen belongs to the smartspace, and apps that are not installed
     * survive a reload only while they are being restored.
     */
    private fun seedFolder(): FolderInfo {
        model.addItem(
            title = "Preserved folder",
            type = Favorites.ITEM_TYPE_FOLDER,
            container = Favorites.CONTAINER_DESKTOP,
            x = 0,
            y = 1,
            id = 1,
        )
        model.addItem(
            title = "First app",
            type = Favorites.ITEM_TYPE_APPLICATION,
            container = 1,
            x = 0,
            y = 0,
            id = 2,
            restoreFlags = WorkspaceItemInfo.FLAG_RESTORED_ICON or WorkspaceItemInfo.FLAG_RESTORE_STARTED,
        )
        model.addItem(
            title = "Second app",
            type = Favorites.ITEM_TYPE_APPLICATION,
            container = 1,
            x = 1,
            y = 0,
            id = 3,
            restoreFlags = WorkspaceItemInfo.FLAG_RESTORED_ICON or WorkspaceItemInfo.FLAG_RESTORE_STARTED,
        )

        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            model.modelDbController.update(
                ContentValues().apply { put(Favorites.SMART_RULE, testRule) },
                "${Favorites._ID} = ?",
                arrayOf("1"),
            )
            model.modelDbController.update(
                ContentValues().apply { put(Favorites.RANK, 0) },
                "${Favorites._ID} = ?",
                arrayOf("2"),
            )
            model.modelDbController.update(
                ContentValues().apply { put(Favorites.RANK, 1) },
                "${Favorites._ID} = ?",
                arrayOf("3"),
            )
        }

        val first = WorkspaceItemInfo().apply {
            id = 2
            itemType = Favorites.ITEM_TYPE_APPLICATION
            container = 1
            screenId = 0
            cellX = 0
            cellY = 0
            rank = 0
            user = Process.myUserHandle()
            title = "First app"
        }
        val second = WorkspaceItemInfo().apply {
            id = 3
            itemType = Favorites.ITEM_TYPE_APPLICATION
            container = 1
            screenId = 0
            cellX = 1
            cellY = 0
            rank = 1
            user = Process.myUserHandle()
            title = "Second app"
        }
        return FolderInfo().apply {
            id = 1
            itemType = Favorites.ITEM_TYPE_FOLDER
            container = Favorites.CONTAINER_DESKTOP
            screenId = 0
            cellX = 0
            cellY = 1
            spanX = 1
            spanY = 1
            title = "Preserved folder"
            smartRule = testRule
            add(first)
            add(second)
        }.also { folder ->
            model.bgDataModel.initItems(folder, first, second)
        }
    }

    private fun drainModelExecutor() {
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {}
    }

    private data class GroupState(
        val id: Int,
        val title: String,
        val smartRule: String?,
        val spanX: Int,
        val spanY: Int,
        val collectionConfig: String?,
        val childIds: List<Int>,
        val childRanks: List<Int>,
        val childContainers: List<Int>,
        val parentRowExists: Boolean,
    )

    private fun readSingleGroup(): GroupState {
        var state: GroupState? = null
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            val db = model.modelDbController.getDb()
            db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(
                        Favorites._ID,
                        Favorites.TITLE,
                        Favorites.SMART_RULE,
                        Favorites.SPANX,
                        Favorites.SPANY,
                        Favorites.COLLECTION_CONFIG,
                    ),
                    "${Favorites.ITEM_TYPE} = ?",
                    arrayOf(Favorites.ITEM_TYPE_GROUP.toString()),
                    null,
                    null,
                    Favorites._ID,
                )
                .use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    val id = cursor.getInt(0)
                    val title = cursor.getString(1)
                    val smartRule = cursor.getString(2)
                    val spanX = cursor.getInt(3)
                    val spanY = cursor.getInt(4)
                    val collectionConfig = cursor.getString(5)
                    val childIds = mutableListOf<Int>()
                    val childRanks = mutableListOf<Int>()
                    val childContainers = mutableListOf<Int>()
                    db.query(
                            Favorites.TABLE_NAME,
                            arrayOf(Favorites._ID, Favorites.RANK, Favorites.CONTAINER),
                            "${Favorites.CONTAINER} = ?",
                            arrayOf(id.toString()),
                            null,
                            null,
                            "${Favorites.RANK} ASC",
                        )
                        .use { children ->
                            while (children.moveToNext()) {
                                childIds += children.getInt(0)
                                childRanks += children.getInt(1)
                                childContainers += children.getInt(2)
                            }
                        }
                    val folderExists =
                        db.query(
                                Favorites.TABLE_NAME,
                                arrayOf(Favorites._ID),
                                "${Favorites._ID} = ?",
                                arrayOf("1"),
                                null,
                                null,
                                null,
                            )
                            .use { it.count > 0 }
                    state =
                        GroupState(
                            id,
                            title,
                            smartRule,
                            spanX,
                            spanY,
                            collectionConfig,
                            childIds,
                            childRanks,
                            childContainers,
                            folderExists,
                        )
                }
        }
        return state!!
    }

    private data class RollbackState(
        val folderRowExists: Boolean,
        val groupRowCount: Int,
        val childContainers: List<Int>,
        val childRanks: List<Int>,
    )

    private fun readRollbackState(): RollbackState {
        var state: RollbackState? = null
        TestUtil.runOnExecutorSync(Executors.MODEL_EXECUTOR) {
            val db = model.modelDbController.getDb()
            val folderExists =
                db.query(
                        Favorites.TABLE_NAME,
                        arrayOf(Favorites._ID),
                        "${Favorites._ID} = ?",
                        arrayOf("1"),
                        null,
                        null,
                        null,
                    )
                    .use { it.count > 0 }
            val groupCount =
                db.query(
                        Favorites.TABLE_NAME,
                        arrayOf(Favorites._ID),
                        "${Favorites.ITEM_TYPE} = ?",
                        arrayOf(Favorites.ITEM_TYPE_GROUP.toString()),
                        null,
                        null,
                        null,
                    )
                    .use { it.count }
            val containers = mutableListOf<Int>()
            val ranks = mutableListOf<Int>()
            db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(Favorites.CONTAINER, Favorites.RANK),
                    "${Favorites._ID} IN (2, 3)",
                    null,
                    null,
                    null,
                    "${Favorites._ID} ASC",
                )
                .use { cursor ->
                    while (cursor.moveToNext()) {
                        containers += cursor.getInt(0)
                        ranks += cursor.getInt(1)
                    }
                }
            state = RollbackState(folderExists, groupCount, containers, ranks)
        }
        return state!!
    }
}
