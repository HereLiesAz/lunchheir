package app.lawnchair.folder

import android.content.pm.ApplicationInfo
import org.json.JSONArray
import org.json.JSONObject

/** The kinds of app a smart folder can keep itself stocked with. */
enum class SmartCategory(val applicationCategory: Int) {
    GAME(ApplicationInfo.CATEGORY_GAME),
    AUDIO(ApplicationInfo.CATEGORY_AUDIO),
    VIDEO(ApplicationInfo.CATEGORY_VIDEO),
    IMAGE(ApplicationInfo.CATEGORY_IMAGE),
    SOCIAL(ApplicationInfo.CATEGORY_SOCIAL),
    NEWS(ApplicationInfo.CATEGORY_NEWS),
    MAPS(ApplicationInfo.CATEGORY_MAPS),
    PRODUCTIVITY(ApplicationInfo.CATEGORY_PRODUCTIVITY),
    ACCESSIBILITY(ApplicationInfo.CATEGORY_ACCESSIBILITY),
    ;

    companion object {
        /** The category for an [ApplicationInfo.category] value, or null for undefined or unmapped ones. */
        fun of(applicationCategory: Int): SmartCategory? = entries.firstOrNull { it.applicationCategory == applicationCategory }
    }
}

/**
 * "Keep this folder stocked": every launchable app of [category] joins the folder, except the apps
 * the user took out ([excluded]). A rule only ever adds apps. Pure logic; where it is stored and
 * when it runs belong to the folder and the model.
 */
data class SmartRule(val category: SmartCategory, val excluded: Set<String> = emptySet()) {

    /** True when an app with [packageName] and [applicationCategory] belongs in the folder. */
    fun accepts(packageName: String, applicationCategory: Int): Boolean = packageName !in excluded &&
        SmartCategory.of(applicationCategory) == category

    /**
     * Which of [candidates] (package name to [ApplicationInfo.category]) to add, in order, given the
     * packages the folder already [have]. Each package is returned once.
     */
    fun missing(candidates: Collection<Pair<String, Int>>, have: Set<String>): List<String> = candidates
        .filter { (pkg, cat) -> pkg !in have && accepts(pkg, cat) }
        .map { it.first }
        .distinct()

    /** The rule after the user takes [packageName] out of the folder: it stays out. */
    fun withExcluded(packageName: String): SmartRule = if (packageName in excluded) this else copy(excluded = excluded + packageName)

    fun toJson(): String = JSONObject()
        .put(KEY_CATEGORY, category.name)
        .put(KEY_EXCLUDED, JSONArray(excluded.sorted()))
        .toString()

    companion object {
        private const val KEY_CATEGORY = "category"
        private const val KEY_EXCLUDED = "excluded"

        /**
         * Reads a rule saved by [toJson]. Blank, damaged or unknown-category text gives null (no rule), never
         * an exception: a bad value in the database must not stop the launcher loading.
         */
        fun fromJson(json: String?): SmartRule? {
            if (json.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(json)
                val category = SmartCategory.valueOf(obj.getString(KEY_CATEGORY))
                val excluded = obj.optJSONArray(KEY_EXCLUDED)?.let { array -> (0 until array.length()).map(array::getString).toSet() }.orEmpty()
                SmartRule(category, excluded)
            }.getOrNull()
        }
    }
}
