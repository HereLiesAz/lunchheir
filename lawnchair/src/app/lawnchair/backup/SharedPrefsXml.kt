package app.lawnchair.backup

import android.content.SharedPreferences
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Reads the XML that Android writes for a SharedPreferences file, and loads it into live preferences.
 *
 * Why restore cannot just overwrite the file: a running process keeps its SharedPreferences in
 * memory, and the next write of any key rewrites the whole file from that memory. A restored file
 * is therefore wiped by the first write that follows it (the restore itself writes the grid state),
 * leaving only what was written after. Loading the backed-up values into the live preferences makes
 * memory and file agree.
 */
object SharedPrefsXml {

    /** The values in [input], by key. Unknown elements and unreadable values are skipped. */
    fun parse(input: InputStream): Map<String, Any> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // The file is trusted app data, but a backup is user-supplied: allow no external entities.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val root = factory.newDocumentBuilder().parse(input).documentElement
        val values = linkedMapOf<String, Any>()
        val nodes = root.childNodes
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            val name = element.getAttribute("name").takeIf { it.isNotEmpty() } ?: continue
            readValue(element)?.let { values[name] = it }
        }
        return values
    }

    private fun readValue(element: Element): Any? = runCatching {
        when (element.tagName) {
            "string" -> element.textContent

            "boolean" -> element.getAttribute("value").toBooleanStrict()

            "int" -> element.getAttribute("value").toInt()

            "long" -> element.getAttribute("value").toLong()

            "float" -> element.getAttribute("value").toFloat()

            "set" -> {
                val items = linkedSetOf<String>()
                val children = element.childNodes
                for (i in 0 until children.length) {
                    (children.item(i) as? Element)?.takeIf { it.tagName == "string" }?.let { items.add(it.textContent) }
                }
                items
            }

            else -> null
        }
    }.getOrNull()

    /**
     * Replaces everything in [prefs] with [values] (plus whatever [extra] puts on top) and writes it
     * out before returning.
     */
    @Suppress("UNCHECKED_CAST")
    fun replaceAll(prefs: SharedPreferences, values: Map<String, Any>, extra: (SharedPreferences.Editor) -> Unit = {}) {
        val editor = prefs.edit().clear()
        for ((key, value) in values) {
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value as Set<String>)
            }
        }
        extra(editor)
        editor.commit()
    }
}
