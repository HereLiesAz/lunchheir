package app.lawnchair.folder

import com.android.launcher3.model.data.CollectionInfo
import org.json.JSONObject

/**
 * Keeps the opaque configuration belonging to each presentation while the Favorites row changes
 * itemType. The marker is deliberately distinct from a presentation config's own "version" field.
 */
internal data class CollectionConfigEnvelope(
    val folderConfigJson: String? = null,
    val areaConfigJson: String? = null,
    val areaSpanX: Int? = null,
    val areaSpanY: Int? = null,
) {
    fun encode(): String = JSONObject()
        .put(KEY_MARKER, VERSION)
        .put(KEY_FOLDER_CONFIG, folderConfigJson ?: JSONObject.NULL)
        .put(KEY_AREA_CONFIG, areaConfigJson ?: JSONObject.NULL)
        .put(KEY_AREA_SPAN_X, areaSpanX ?: JSONObject.NULL)
        .put(KEY_AREA_SPAN_Y, areaSpanY ?: JSONObject.NULL)
        .toString()

    companion object {
        private const val VERSION = 1
        private const val KEY_MARKER = "_collectionConversionVersion"
        private const val KEY_FOLDER_CONFIG = "folderConfigJson"
        private const val KEY_AREA_CONFIG = "areaConfigJson"
        private const val KEY_AREA_SPAN_X = "areaSpanX"
        private const val KEY_AREA_SPAN_Y = "areaSpanY"

        /**
         * Reads what [encode] wrote, or wraps a bare config that belongs to the [source]
         * presentation. Throws for a version it does not know, or text that is not JSON.
         */
        fun decode(
            raw: String?,
            source: CollectionInfo.PresentationMode,
        ): CollectionConfigEnvelope {
            if (raw.isNullOrBlank()) return CollectionConfigEnvelope()
            val json = JSONObject(raw)
            if (json.has(KEY_MARKER)) {
                require(json.getInt(KEY_MARKER) == VERSION) {
                    "Unsupported collection conversion metadata version"
                }
                return CollectionConfigEnvelope(
                    folderConfigJson = json.optNullableString(KEY_FOLDER_CONFIG),
                    areaConfigJson = json.optNullableString(KEY_AREA_CONFIG),
                    areaSpanX = json.optNullableInt(KEY_AREA_SPAN_X),
                    areaSpanY = json.optNullableInt(KEY_AREA_SPAN_Y),
                )
            }

            // A pre-envelope config belongs to whichever presentation is currently stored.
            // Refuse a future config version instead of wrapping and obscuring it.
            if (json.has("version")) {
                require(json.optInt("version", -1) == 1) {
                    "Unsupported collection configuration version"
                }
            }
            return when (source) {
                CollectionInfo.PresentationMode.FOLDER ->
                    CollectionConfigEnvelope(folderConfigJson = raw)

                CollectionInfo.PresentationMode.AREA ->
                    CollectionConfigEnvelope(areaConfigJson = raw)
            }
        }

        private fun JSONObject.optNullableString(key: String): String? = if (!has(key) || isNull(key)) null else getString(key)

        private fun JSONObject.optNullableInt(key: String): Int? = if (!has(key) || isNull(key)) null else getInt(key)
    }
}
