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

/** What the rule engine knows about one app. Filled in by the model, so the rule logic stays pure. */
data class AppFacts(
    val packageName: String,
    val label: String = "",
    /** [ApplicationInfo.category]; often undefined. */
    val playCategory: Int = ApplicationInfo.CATEGORY_UNDEFINED,
    /** The Flowerpot category name, or null when Flowerpot has none. */
    val flowerpotCategory: String? = null,
    /** Stable UserCache serial number; null only for callers without profile context. */
    val userSerial: Long? = null,
    /** Package first-install time in epoch milliseconds, when available. */
    val firstInstallTime: Long? = null,
)

/** A package excluded from one Android profile without affecting the same package elsewhere. */
data class ProfileAppIdentity(val packageName: String, val userSerial: Long)

/** One way of recognising apps. A rule accepts an app if any of its matchers does. */
sealed class Matcher {
    abstract fun matches(app: AppFacts): Boolean

    /** The Play Store category. */
    data class Play(val category: SmartCategory) : Matcher() {
        override fun matches(app: AppFacts) = SmartCategory.of(app.playCategory) == category
    }

    /** Lawnchair's Flowerpot category, which covers far more apps than the Play Store's. */
    data class Flowerpot(val name: String) : Matcher() {
        override fun matches(app: AppFacts) = app.flowerpotCategory.equals(name, ignoreCase = true)
    }

    /** A package name or prefix, e.g. `com.google` for everything from Google. */
    data class PackagePrefix(val prefix: String) : Matcher() {
        override fun matches(app: AppFacts) = prefix.isNotBlank() &&
            (app.packageName == prefix || app.packageName.startsWith("$prefix."))
    }

    /** A word in the app's name, ignoring case. */
    data class NameContains(val word: String) : Matcher() {
        override fun matches(app: AppFacts) = word.isNotBlank() && app.label.contains(word, ignoreCase = true)
    }

    /** Apps installed on or after the selected local calendar date. */
    data class InstalledAfter(val timestamp: Long) : Matcher() {
        override fun matches(app: AppFacts) = app.firstInstallTime?.let { it >= timestamp } == true
    }

    fun toJson(): JSONObject = when (this) {
        is Play -> JSONObject().put("type", "play").put("value", category.name)
        is Flowerpot -> JSONObject().put("type", "flowerpot").put("value", name)
        is PackagePrefix -> JSONObject().put("type", "package").put("value", prefix)
        is NameContains -> JSONObject().put("type", "name").put("value", word)
        is InstalledAfter -> JSONObject().put("type", "installed_after").put("value", timestamp)
    }

    companion object {
        fun fromJson(obj: JSONObject): Matcher? = runCatching {
            val value = obj.getString("value")
            when (obj.getString("type")) {
                "play" -> Play(SmartCategory.valueOf(value))
                "flowerpot" -> Flowerpot(value)
                "package" -> PackagePrefix(value)
                "name" -> NameContains(value)
                "installed_after" -> InstalledAfter(value.toLong())
                else -> null
            }
        }.getOrNull()
    }
}

/**
 * "Keep this folder stocked": every launchable app that the Play [category] or any of the
 * [matchers] recognises joins the folder, except the apps the user took out ([excluded]).
 * A rule only ever adds apps. Pure logic; where it is stored and when it runs belong to the
 * folder and the model.
 */
data class SmartRule(
    val category: SmartCategory? = null,
    /** Legacy package-wide exclusions retained for backward compatibility. */
    val excluded: Set<String> = emptySet(),
    val matchers: List<Matcher> = emptyList(),
    val excludedIdentities: Set<ProfileAppIdentity> = emptySet(),
) {

    /** True when [app] belongs in the folder. */
    fun accepts(app: AppFacts): Boolean = app.packageName !in excluded &&
        (app.userSerial == null || ProfileAppIdentity(app.packageName, app.userSerial) !in excludedIdentities) &&
        (
            (category != null && SmartCategory.of(app.playCategory) == category) ||
                matchers.any { it.matches(app) }
            )

    /** True when an app with [packageName] and [applicationCategory] belongs in the folder. */
    fun accepts(packageName: String, applicationCategory: Int): Boolean = accepts(AppFacts(packageName, playCategory = applicationCategory))

    /**
     * Which of [candidates] (package name to [ApplicationInfo.category]) to add, in order, given the
     * packages the folder already [have]. Each package is returned once.
     */
    fun missing(candidates: Collection<Pair<String, Int>>, have: Set<String>): List<String> = candidates
        .filter { (pkg, cat) -> pkg !in have && accepts(pkg, cat) }
        .map { it.first }
        .distinct()

    /** Same as [missing], for apps with full [AppFacts]. */
    fun missingApps(candidates: Collection<AppFacts>, have: Set<String>): List<String> = candidates
        .filter { it.packageName !in have && accepts(it) }
        .map { it.packageName }
        .distinct()

    /** Legacy package-wide exclusion. New drag-out paths should use the profile-aware overload. */
    fun withExcluded(packageName: String): SmartRule = if (packageName in excluded) this else copy(excluded = excluded + packageName)

    /** Excludes [packageName] only from the Android profile identified by [userSerial]. */
    fun withExcluded(packageName: String, userSerial: Long): SmartRule {
        val identity = ProfileAppIdentity(packageName, userSerial)
        return if (identity in excludedIdentities) this else copy(excludedIdentities = excludedIdentities + identity)
    }

    fun withMatcher(matcher: Matcher): SmartRule = if (matcher in matchers) this else copy(matchers = matchers + matcher)

    /**
     * Learns from apps the user put in the folder by hand: when two or more [examples] share a
     * Flowerpot category, that category becomes a matcher; failing that, two or more sharing a vendor
     * (the first two package segments) make a package matcher. A single example teaches nothing.
     * Dropping an app in again also lifts its exclusion.
     */
    fun learn(examples: List<AppFacts>): SmartRule {
        val examplePackages = examples.map { it.packageName }.toSet()
        val exampleIdentities = examples.mapNotNull { app ->
            app.userSerial?.let { ProfileAppIdentity(app.packageName, it) }
        }.toSet()
        var rule = copy(
            excluded = excluded - examplePackages,
            excludedIdentities = excludedIdentities - exampleIdentities,
        )
        val pot = examples.mapNotNull { it.flowerpotCategory }.groupingBy { it }.eachCount()
            .filterValues { it >= 2 }.maxByOrNull { it.value }?.key
        if (pot != null) return rule.withMatcher(Matcher.Flowerpot(pot))
        val vendor = examples.map { vendorOf(it.packageName) }.groupingBy { it }.eachCount()
            .filterKeys { it.contains('.') }.filterValues { it >= 2 }.maxByOrNull { it.value }?.key
        if (vendor != null) rule = rule.withMatcher(Matcher.PackagePrefix(vendor))
        return rule
    }

    fun toJson(): String = JSONObject()
        .apply { category?.let { put(KEY_CATEGORY, it.name) } }
        .put(KEY_EXCLUDED, JSONArray(excluded.sorted()))
        .put(KEY_MATCHERS, JSONArray(matchers.map { it.toJson() }))
        .put(
            KEY_EXCLUDED_IDENTITIES,
            JSONArray(
                excludedIdentities
                    .sortedWith(compareBy(ProfileAppIdentity::packageName, ProfileAppIdentity::userSerial))
                    .map { JSONObject().put(KEY_PACKAGE, it.packageName).put(KEY_USER_SERIAL, it.userSerial) },
            ),
        )
        .toString()

    companion object {
        private const val KEY_CATEGORY = "category"
        private const val KEY_EXCLUDED = "excluded"
        private const val KEY_MATCHERS = "matchers"
        private const val KEY_EXCLUDED_IDENTITIES = "excludedIdentities"
        private const val KEY_PACKAGE = "package"
        private const val KEY_USER_SERIAL = "userSerial"

        fun vendorOf(packageName: String): String = packageName.split('.').take(2).joinToString(".")

        /**
         * Reads a rule saved by [toJson], including the older category-only form. Blank, damaged or
         * rule-less text gives null (no rule), never an exception: a bad value in the database must
         * not stop the launcher loading.
         */
        fun fromJson(json: String?): SmartRule? {
            if (json.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(json)
                val category = obj.optString(KEY_CATEGORY).takeIf { it.isNotEmpty() }
                    ?.let { SmartCategory.valueOf(it) }
                val excluded = obj.optJSONArray(KEY_EXCLUDED)?.let { array -> (0 until array.length()).map(array::getString).toSet() }.orEmpty()
                val matchers = obj.optJSONArray(KEY_MATCHERS)?.let { array ->
                    (0 until array.length()).mapNotNull { Matcher.fromJson(array.getJSONObject(it)) }
                }.orEmpty()
                val excludedIdentities = obj.optJSONArray(KEY_EXCLUDED_IDENTITIES)?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        val identity = array.optJSONObject(index) ?: return@mapNotNull null
                        val packageName = identity.optString(KEY_PACKAGE).takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        val userSerial = runCatching { identity.getLong(KEY_USER_SERIAL) }.getOrNull()
                            ?: return@mapNotNull null
                        ProfileAppIdentity(packageName, userSerial)
                    }.toSet()
                }.orEmpty()
                if (category == null && matchers.isEmpty()) {
                    null
                } else {
                    SmartRule(category, excluded, matchers, excludedIdentities)
                }
            }.getOrNull()
        }
    }
}
