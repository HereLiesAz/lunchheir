package app.lawnchair.web

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class WebWidgetConfig(
    val url: String,
    val title: String,
    val selectors: List<String> = emptyList(),
)

/** Durable per-widget web configuration. Included in Lunch Heir layout backups. */
object WebWidgetStore {
    const val FILE_NAME = "web-widgets.json"
    private val lock = Any()

    fun backupFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun get(context: Context, widgetId: Int): WebWidgetConfig? = synchronized(lock) {
        decode(backupFile(context)).optJSONObject(widgetId.toString())?.toConfig()
    }

    fun all(context: Context): Map<Int, WebWidgetConfig> = synchronized(lock) {
        val root = decode(backupFile(context))
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val id = key.toIntOrNull() ?: continue
                root.optJSONObject(key)?.toConfig()?.let { put(id, it) }
            }
        }
    }

    fun save(context: Context, widgetId: Int, config: WebWidgetConfig) = synchronized(lock) {
        require(widgetId >= 0)
        require(WebUrlPolicy.isAllowedUrl(config.url))
        val root = decode(backupFile(context))
        root.put(widgetId.toString(), config.toJson())
        write(backupFile(context), root)
    }

    fun remove(context: Context, widgetId: Int) = synchronized(lock) {
        val root = decode(backupFile(context))
        root.remove(widgetId.toString())
        write(backupFile(context), root)
    }

    fun restoreIds(context: Context, oldIds: IntArray, newIds: IntArray) = synchronized(lock) {
        val root = decode(backupFile(context))
        oldIds.zip(newIds).forEach { (oldId, newId) ->
            root.optJSONObject(oldId.toString())?.let { root.put(newId.toString(), it) }
            root.remove(oldId.toString())
        }
        write(backupFile(context), root)
    }

    private fun decode(file: File): JSONObject =
        runCatching {
            AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use {
                JSONObject(it.readText())
            }
        }.getOrDefault(JSONObject())

    private fun write(file: File, value: JSONObject) {
        file.parentFile?.mkdirs()
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(value.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            atomic.failWrite(output)
            throw error
        }
    }

    private fun WebWidgetConfig.toJson() = JSONObject()
        .put("url", url)
        .put("title", title)
        .put("selectors", JSONArray(selectors.distinct()))

    private fun JSONObject.toConfig(): WebWidgetConfig? = runCatching {
        val url = getString("url")
        if (!WebUrlPolicy.isAllowedUrl(url)) return null
        val selectors = optJSONArray("selectors") ?: JSONArray()
        WebWidgetConfig(
            url = url,
            title = optString("title").ifBlank { UriHost.label(url) },
            selectors = buildList {
                for (index in 0 until selectors.length()) {
                    selectors.optString(index).takeIf(String::isNotBlank)?.let(::add)
                }
            }.distinct(),
        )
    }.getOrNull()

    private object UriHost {
        fun label(url: String): String = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
    }
}
