package app.lawnchair.backup

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.android.launcher3.LauncherSettings.Favorites
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Makes Lunch Heir Areas readable as ordinary Lawnchair Folders in exported launcher databases.
 *
 * The sidecar is deliberately additive: Lawnchair ignores it, while Lunch Heir uses it to restore
 * the original Area item type and workspace footprint. Unsupported children are rejected rather
 * than silently omitted or exported into a Folder that cannot bind them.
 */
internal object AreaBackupCompatibility {
    const val METADATA_FILE_NAME = "lunchheir_areas.json"
    private const val METADATA_VERSION = 1

    fun exportDatabase(source: File, destination: File): String {
        source.copyTo(destination, overwrite = true)
        val metadata = JSONArray()
        SQLiteDatabase.openDatabase(destination.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val areas = mutableListOf<Triple<Long, Int, Int>>()
            db.query(
                Favorites.TABLE_NAME,
                arrayOf(Favorites._ID, Favorites.SPANX, Favorites.SPANY),
                "${Favorites.ITEM_TYPE}=?",
                arrayOf(Favorites.ITEM_TYPE_GROUP.toString()),
                null,
                null,
                Favorites._ID,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    areas += Triple(
                        cursor.getLong(0),
                        cursor.getInt(1).coerceAtLeast(1),
                        cursor.getInt(2).coerceAtLeast(1),
                    )
                }
            }

            areas.forEach { (id, spanX, spanY) ->
                db.query(
                    Favorites.TABLE_NAME,
                    arrayOf(
                        Favorites.ITEM_TYPE,
                        Favorites.CELLX,
                        Favorites.CELLY,
                        Favorites.SPANX,
                        Favorites.SPANY,
                    ),
                    "${Favorites.CONTAINER}=?",
                    arrayOf(id.toString()),
                    null,
                    null,
                    null,
                ).use { children ->
                    while (children.moveToNext()) {
                        val itemType = children.getInt(0)
                        val folderCompatible = itemType == Favorites.ITEM_TYPE_APPLICATION ||
                            itemType == Favorites.ITEM_TYPE_FOLDER ||
                            itemType == Favorites.ITEM_TYPE_DEEP_SHORTCUT ||
                            itemType == Favorites.ITEM_TYPE_APP_PAIR ||
                            itemType == Favorites.ITEM_TYPE_APPWIDGET ||
                            itemType == Favorites.ITEM_TYPE_CUSTOM_APPWIDGET
                        if (!folderCompatible) {
                            throw IOException(
                                "Area $id contains item type $itemType, which native Lawnchair Folders cannot restore",
                            )
                        }
                        if (itemType == Favorites.ITEM_TYPE_APPWIDGET ||
                            itemType == Favorites.ITEM_TYPE_CUSTOM_APPWIDGET
                        ) {
                            val cellX = children.getInt(1)
                            val cellY = children.getInt(2)
                            val childSpanX = children.getInt(3)
                            val childSpanY = children.getInt(4)
                            if (cellX < 0 || cellY < 0 || childSpanX <= 0 || childSpanY <= 0 ||
                                cellX + childSpanX > spanX
                            ) {
                                throw IOException(
                                    "Area $id contains a hosted widget with invalid Area placement",
                                )
                            }
                        }
                    }
                }
                metadata.put(
                    JSONObject()
                        .put("id", id)
                        .put("spanX", spanX)
                        .put("spanY", spanY),
                )
            }

            db.beginTransaction()
            try {
                areas.forEach { (id, _, _) ->
                    val values = ContentValues().apply {
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_FOLDER)
                        put(Favorites.SPANX, 1)
                        put(Favorites.SPANY, 1)
                    }
                    val updated = db.update(
                        Favorites.TABLE_NAME,
                        values,
                        "${Favorites._ID}=? AND ${Favorites.ITEM_TYPE}=?",
                        arrayOf(id.toString(), Favorites.ITEM_TYPE_GROUP.toString()),
                    )
                    if (updated != 1) throw IOException("Area $id changed during backup conversion")
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return JSONObject()
            .put("version", METADATA_VERSION)
            .put("areas", metadata)
            .toString()
    }

    fun restoreDatabase(database: File, metadataJson: String) {
        val root = JSONObject(metadataJson)
        if (root.optInt("version") != METADATA_VERSION) {
            throw IOException("Unsupported Lunch Heir Area backup metadata version")
        }
        val areas = root.optJSONArray("areas") ?: JSONArray()
        SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.beginTransaction()
            try {
                for (index in 0 until areas.length()) {
                    val area = areas.getJSONObject(index)
                    val id = area.getLong("id")
                    val values = ContentValues().apply {
                        put(Favorites.ITEM_TYPE, Favorites.ITEM_TYPE_GROUP)
                        put(Favorites.SPANX, area.getInt("spanX").coerceAtLeast(1))
                        put(Favorites.SPANY, area.getInt("spanY").coerceAtLeast(1))
                    }
                    val updated = db.update(
                        Favorites.TABLE_NAME,
                        values,
                        "${Favorites._ID}=? AND ${Favorites.ITEM_TYPE}=?",
                        arrayOf(id.toString(), Favorites.ITEM_TYPE_FOLDER.toString()),
                    )
                    if (updated != 1) throw IOException("Restored Area $id is missing or not a Folder")
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }
}
