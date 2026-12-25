package app.lawnchair.folder

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.launcher3.LauncherSettings.Favorites
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionConversionTest {

    @Test
    fun folderToArea_keepsParentAndChildIdentityAndMetadata() {
        val db = createDatabase()
        try {
            val plan = folderToAreaPlan()
            CollectionConversion.applyPlan(db, plan)

            db.query(
                Favorites.TABLE_NAME,
                arrayOf(
                    Favorites._ID,
                    Favorites.ITEM_TYPE,
                    Favorites.SPANX,
                    Favorites.SPANY,
                    Favorites.TITLE,
                    Favorites.SMART_RULE,
                    Favorites.OPTIONS,
                    Favorites.COLLECTION_CONFIG,
                ),
                Favorites._ID + "=100",
                null,
                null,
                null,
                null,
            ).use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(100)
                assertThat(cursor.getInt(1)).isEqualTo(Favorites.ITEM_TYPE_GROUP)
                assertThat(cursor.getInt(2)).isEqualTo(2)
                assertThat(cursor.getInt(3)).isEqualTo(1)
                assertThat(cursor.getString(4)).isEqualTo("Games")
                assertThat(cursor.getString(5)).isEqualTo("""{"category":"GAME"}""")
                assertThat(cursor.getInt(6)).isEqualTo(16)
                assertThat(cursor.getString(7)).isEqualTo(plan.targetConfig)
            }
            assertChildren(db, listOf(101, 102), listOf(0, 1), listOf(0, 1))
        } finally {
            db.close()
        }
    }

    @Test
    fun areaToFolderToArea_roundTripKeepsStableIdsAndBothPresentationConfigs() {
        val db = createDatabase()
        try {
            val folderPlan = folderToAreaPlan()
            CollectionConversion.applyPlan(db, folderPlan)

            val areaParent = folderPlan.parent.copy(
                itemType = Favorites.ITEM_TYPE_GROUP,
                spanX = 2,
                spanY = 1,
                collectionConfig = folderPlan.targetConfig,
            )
            val areaChildren = folderPlan.children.map { child ->
                child.copy(
                    rank = child.newRank,
                    screen = 0,
                    cellX = child.newCellX,
                    cellY = child.newCellY,
                )
            }
            val folderConfig = CollectionConfigEnvelope(
                folderConfigJson = """{"version":1,"rows":2}""",
                areaConfigJson = null,
                areaSpanX = 2,
                areaSpanY = 1,
            ).encode()
            val areaToFolder = CollectionConversion.Plan(
                parent = areaParent,
                targetItemType = Favorites.ITEM_TYPE_FOLDER,
                targetSpanX = 1,
                targetSpanY = 1,
                targetConfig = folderConfig,
                children = areaChildren.mapIndexed { index, child ->
                    child.copy(newRank = index, newCellX = index, newCellY = 0)
                },
            )
            CollectionConversion.applyPlan(db, areaToFolder)

            val folderParent = areaParent.copy(
                itemType = Favorites.ITEM_TYPE_FOLDER,
                spanX = 1,
                spanY = 1,
                collectionConfig = folderConfig,
            )
            val folderChildren = areaToFolder.children.map { child ->
                child.copy(
                    rank = child.newRank,
                    screen = 0,
                    cellX = child.newCellX,
                    cellY = child.newCellY,
                )
            }
            val areaConfig = CollectionConfigEnvelope(
                folderConfigJson = """{"version":1,"rows":2}""",
                areaSpanX = 2,
                areaSpanY = 1,
            ).encode()
            val backToArea = CollectionConversion.Plan(
                parent = folderParent,
                targetItemType = Favorites.ITEM_TYPE_GROUP,
                targetSpanX = 2,
                targetSpanY = 1,
                targetConfig = areaConfig,
                children = folderChildren.mapIndexed { index, child ->
                    child.copy(newRank = index, newCellX = index, newCellY = 0)
                },
            )
            CollectionConversion.applyPlan(db, backToArea)

            db.query(
                Favorites.TABLE_NAME,
                arrayOf(Favorites._ID, Favorites.ITEM_TYPE, Favorites.SPANX, Favorites.SPANY),
                Favorites._ID + "=100",
                null,
                null,
                null,
                null,
            ).use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(100)
                assertThat(cursor.getInt(1)).isEqualTo(Favorites.ITEM_TYPE_GROUP)
                assertThat(cursor.getInt(2)).isEqualTo(2)
                assertThat(cursor.getInt(3)).isEqualTo(1)
            }
            assertChildren(db, listOf(101, 102), listOf(0, 1), listOf(0, 1))
        } finally {
            db.close()
        }
    }

    @Test
    fun conversionCompactsUniqueLegacyRankGaps() {
        val db = createDatabase()
        try {
            db.execSQL("UPDATE favorites SET rank=5 WHERE _id=102")
            val plan = folderToAreaPlan().copy(
                children = folderToAreaPlan().children.mapIndexed { index, child ->
                    if (index == 1) child.copy(rank = 5) else child
                },
            )

            CollectionConversion.applyPlan(db, plan)

            assertChildren(db, listOf(101, 102), listOf(0, 1), listOf(0, 1))
        } finally {
            db.close()
        }
    }

    @Test
    fun failureAfterEveryWrite_rollsBackParentAndAllChildren() {
        for (failureAfter in 0..2) {
            val db = createDatabase()
            try {
                val plan = folderToAreaPlan()
                var thrown = false
                try {
                    CollectionConversion.applyPlan(db, plan) { writeIndex ->
                        if (writeIndex == failureAfter) error("injected failure $failureAfter")
                    }
                } catch (_: IllegalStateException) {
                    thrown = true
                }
                assertThat(thrown).isTrue()
                assertOriginalState(db)
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun postWriteInvariantFailure_rollsBackAllChanges() {
        val db = createDatabase()
        try {
            var thrown = false
            try {
                CollectionConversion.applyPlan(db, folderToAreaPlan()) { writeIndex ->
                    if (writeIndex == 2) {
                        db.execSQL("UPDATE favorites SET title='Corrupted' WHERE _id=100")
                    }
                }
            } catch (_: IllegalStateException) {
                thrown = true
            }
            assertThat(thrown).isTrue()
            assertOriginalState(db)
        } finally {
            db.close()
        }
    }

    @Test
    fun staleParentSnapshot_abortsWithoutMutation() {
        val db = createDatabase()
        try {
            db.execSQL("UPDATE favorites SET title='Changed' WHERE _id=100")
            var thrown = false
            try {
                CollectionConversion.applyPlan(db, folderToAreaPlan())
            } catch (_: IllegalStateException) {
                thrown = true
            }
            assertThat(thrown).isTrue()
            db.query(
                Favorites.TABLE_NAME,
                arrayOf(Favorites.ITEM_TYPE, Favorites.TITLE),
                Favorites._ID + "=100",
                null,
                null,
                null,
                null,
            ).use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(Favorites.ITEM_TYPE_FOLDER)
                assertThat(cursor.getString(1)).isEqualTo("Changed")
            }
            assertChildren(db, listOf(101, 102), listOf(0, 1), listOf(0, 1))
        } finally {
            db.close()
        }
    }

    @Test
    fun commitFailure_rollsBackParentAndChildren() {
        // On disk: a failed COMMIT leaves SQLite's transaction open, so only reopening shows
        // what was persisted.
        val file = File.createTempFile("commit-failure", ".db").apply { delete() }
        var db = createDatabase(file)
        try {
            db.execSQL("PRAGMA foreign_keys=ON")
            db.execSQL(
                "CREATE TABLE deferred_guard(parent_id INTEGER REFERENCES favorites(_id) " +
                    "DEFERRABLE INITIALLY DEFERRED)",
            )
            var thrown = false
            try {
                CollectionConversion.applyPlan(db, folderToAreaPlan()) { writeIndex ->
                    if (writeIndex == 2) {
                        db.execSQL("INSERT INTO deferred_guard(parent_id) VALUES(999)")
                    }
                }
            } catch (_: Exception) {
                thrown = true
            }
            assertThat(thrown).isTrue()
            db.close()
            db = SQLiteDatabase.openOrCreateDatabase(file, null)
            assertOriginalState(db)
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun duplicateChildIds_areRejectedByPreflight() {
        assertThat(CollectionConversion.hasUniqueChildIds(listOf(1, 2, 3))).isTrue()
        assertThat(CollectionConversion.hasUniqueChildIds(listOf(1, 2, 1))).isFalse()
    }

    @Test
    fun matchChildren_toleratesRanksTheLoaderRenumberedInMemory() {
        val rows = folderToAreaPlan().children.map { it.copy(rank = 0) }
        val model = rows.reversed().map {
            CollectionConversion.ModelChild(it.id, it.itemType, it.profileId)
        }

        val matched = CollectionConversion.matchChildren(model, rows)

        assertThat(matched?.map { it.id }).containsExactly(102, 101).inOrder()
    }

    @Test
    fun matchChildren_refusesChangedMembership() {
        val rows = folderToAreaPlan().children
        val model = listOf(CollectionConversion.ModelChild(999, Favorites.ITEM_TYPE_APPLICATION, 1))

        assertThat(CollectionConversion.matchChildren(model, rows.take(1))).isNull()
    }

    @Test
    fun unorderedLegacyRanks_convertInModelOrder() {
        val db = createDatabase()
        try {
            db.execSQL("UPDATE favorites SET rank=0 WHERE _id=102")
            val base = folderToAreaPlan()
            val plan = base.copy(
                children = listOf(
                    base.children[1].copy(rank = 0, newRank = 0, newCellX = 0),
                    base.children[0].copy(newRank = 1, newCellX = 1),
                ),
            )

            CollectionConversion.applyPlan(db, plan)

            assertChildren(db, listOf(102, 101), listOf(0, 1), listOf(0, 1))
        } finally {
            db.close()
        }
    }

    @Test
    fun unknownConversionMetadataVersion_isRefused() {
        var thrown = false
        try {
            CollectionConfigEnvelope.decode(
                """{"_collectionConversionVersion":99}""",
                com.android.launcher3.model.data.CollectionInfo.PresentationMode.FOLDER,
            )
        } catch (_: IllegalArgumentException) {
            thrown = true
        }
        assertThat(thrown).isTrue()
    }

    private fun folderToAreaPlan(): CollectionConversion.Plan {
        val parent = CollectionConversion.ParentSnapshot(
            id = 100,
            itemType = Favorites.ITEM_TYPE_FOLDER,
            container = Favorites.CONTAINER_DESKTOP,
            screen = 2,
            cellX = 1,
            cellY = 1,
            spanX = 1,
            spanY = 1,
            title = "Games",
            smartRule = """{"category":"GAME"}""",
            collectionConfig = """{"version":1,"rows":2}""",
            options = 16,
            profileId = 1,
            rank = 0,
        )
        val children = listOf(
            CollectionConversion.ChildSnapshot(
                id = 101,
                itemType = Favorites.ITEM_TYPE_APPLICATION,
                profileId = 1,
                rank = 0,
                screen = 0,
                cellX = 0,
                cellY = 0,
                newRank = 0,
                newCellX = 0,
                newCellY = 0,
            ),
            CollectionConversion.ChildSnapshot(
                id = 102,
                itemType = Favorites.ITEM_TYPE_APPLICATION,
                profileId = 1,
                rank = 1,
                screen = 0,
                cellX = 1,
                cellY = 0,
                newRank = 1,
                newCellX = 1,
                newCellY = 0,
            ),
        )
        return CollectionConversion.Plan(
            parent = parent,
            targetItemType = Favorites.ITEM_TYPE_GROUP,
            targetSpanX = 2,
            targetSpanY = 1,
            targetConfig = CollectionConfigEnvelope(
                folderConfigJson = """{"version":1,"rows":2}""",
                areaSpanX = 2,
                areaSpanY = 1,
            ).encode(),
            children = children,
        )
    }

    private fun createDatabase(file: File? = null): SQLiteDatabase {
        val db = file?.let { SQLiteDatabase.openOrCreateDatabase(it, null) } ?: SQLiteDatabase.create(null)
        Favorites.addTableToDb(db, 1, false)
        db.insertOrThrow(
            Favorites.TABLE_NAME,
            null,
            ContentValues().apply {
                put(Favorites._ID, 100)
                put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_FOLDER)
                put(Favorites.CONTAINER, Favorites.CONTAINER_DESKTOP)
                put(Favorites.SCREEN, 2)
                put(Favorites.CELLX, 1)
                put(Favorites.CELLY, 1)
                put(Favorites.SPANX, 1)
                put(Favorites.SPANY, 1)
                put(Favorites.TITLE, "Games")
                put(Favorites.SMART_RULE, """{"category":"GAME"}""")
                put(Favorites.COLLECTION_CONFIG, """{"version":1,"rows":2}""")
                put(Favorites.OPTIONS, 16)
                put(Favorites.PROFILE_ID, 1)
                put(Favorites.RANK, 0)
            },
        )
        listOf(101 to 0, 102 to 1).forEach { (id, rank) ->
            db.insertOrThrow(
                Favorites.TABLE_NAME,
                null,
                ContentValues().apply {
                    put(Favorites._ID, id)
                    put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_APPLICATION)
                    put(Favorites.CONTAINER, 100)
                    put(Favorites.SCREEN, 0)
                    put(Favorites.CELLX, rank)
                    put(Favorites.CELLY, 0)
                    put(Favorites.SPANX, 1)
                    put(Favorites.SPANY, 1)
                    put(Favorites.PROFILE_ID, 1)
                    put(Favorites.RANK, rank)
                },
            )
        }
        return db
    }

    private fun assertOriginalState(db: SQLiteDatabase) {
        db.query(
            Favorites.TABLE_NAME,
            arrayOf(Favorites._ID, Favorites.ITEM_TYPE, Favorites.SPANX, Favorites.SPANY, Favorites.TITLE),
            Favorites._ID + "=100",
            null,
            null,
            null,
            null,
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(100)
            assertThat(cursor.getInt(1)).isEqualTo(Favorites.ITEM_TYPE_FOLDER)
            assertThat(cursor.getInt(2)).isEqualTo(1)
            assertThat(cursor.getInt(3)).isEqualTo(1)
            assertThat(cursor.getString(4)).isEqualTo("Games")
        }
        assertChildren(db, listOf(101, 102), listOf(0, 1), listOf(0, 1))
    }

    private fun assertChildren(
        db: SQLiteDatabase,
        expectedIds: List<Int>,
        expectedRanks: List<Int>,
        expectedCellsX: List<Int>,
    ) {
        db.query(
            Favorites.TABLE_NAME,
            arrayOf(Favorites._ID, Favorites.CONTAINER, Favorites.RANK, Favorites.CELLX),
            Favorites.CONTAINER + "=100",
            null,
            null,
            null,
            Favorites.RANK,
        ).use { cursor ->
            assertThat(cursor.count).isEqualTo(expectedIds.size)
            expectedIds.indices.forEach { index ->
                assertThat(cursor.moveToNext()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(expectedIds[index])
                assertThat(cursor.getInt(1)).isEqualTo(100)
                assertThat(cursor.getInt(2)).isEqualTo(expectedRanks[index])
                assertThat(cursor.getInt(3)).isEqualTo(expectedCellsX[index])
            }
        }
    }
}
