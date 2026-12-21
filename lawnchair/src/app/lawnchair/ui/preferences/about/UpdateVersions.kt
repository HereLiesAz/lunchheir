package app.lawnchair.ui.preferences.about

/** Reads Lunch Heir's four-part release versions (MAJOR.MINOR.PATCH.BUILD) and picks the newest APK. */
object UpdateVersions {

    data class Version(val major: Int, val minor: Int, val patch: Int, val build: Int) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(
            this,
            other,
            Version::major,
            Version::minor,
            Version::patch,
            Version::build,
        )
    }

    private val pattern = Regex("""(\d+)\.(\d+)\.(\d+)\.(\d+)""")

    /** The four-part version found in [text] (a version name or an asset name), or null. */
    fun parse(text: String?): Version? {
        val match = pattern.find(text.orEmpty()) ?: return null
        val (major, minor, patch, build) = match.destructured
        return Version(major.toInt(), minor.toInt(), patch.toInt(), build.toInt())
    }

    /**
     * The newest APK among the non-draft [releases], with its version taken from the asset name
     * (central releases keep the full four-part version there), or null when there is none.
     */
    fun latestApk(releases: List<GitHubRelease>): Pair<Version, GitHubRelease.GitHubAsset>? = releases
        .filterNot { it.draft }
        .flatMap { it.assets }
        .filter { it.name.endsWith(".apk", ignoreCase = true) }
        .mapNotNull { asset -> parse(asset.name)?.let { it to asset } }
        .maxByOrNull { it.first }
}
