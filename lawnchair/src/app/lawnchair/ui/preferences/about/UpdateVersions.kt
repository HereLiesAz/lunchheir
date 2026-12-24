package app.lawnchair.ui.preferences.about

/** Reads Lunch Heir's four-part release versions (MAJOR.MINOR.PATCH.BUILD) and selects matching APKs. */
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

    private val pattern = Regex("""(\\d+)\\.(\\d+)\\.(\\d+)\\.(\\d+)""")

    /** The four-part version found in [text] (a version name or an asset name), or null. */
    fun parse(text: String?): Version? {
        val match = pattern.find(text.orEmpty()) ?: return null
        val (major, minor, patch, build) = match.destructured
        return Version(major.toInt(), minor.toInt(), patch.toInt(), build.toInt())
    }

    /** Maps the installed application ID to a release channel, excluding unsupported Play builds. */
    fun channelFor(applicationId: String): String? {
        val releaseId = applicationId.removeSuffix(".debug")
        return when {
            releaseId == "com.hereliesaz.lunchheir" -> "github"
            releaseId == "com.hereliesaz.lunchheir.nightly" -> "nightly"
            else -> null
        }
    }

    /**
     * The newest non-draft APK for the installed [channel] and [buildType]. Asset names are
     * generated as LunchHeir.<version>.<channel>.<buildType>.apk.
     */
    fun latestApk(
        releases: List<GitHubRelease>,
        channel: String,
        buildType: String,
    ): Pair<Version, GitHubRelease.GitHubAsset>? {
        val expectedSuffix = ".$channel.$buildType.apk"
        return releases
            .filterNot { it.draft }
            .flatMap { it.assets }
            .filter { it.name.startsWith("LunchHeir.") && it.name.endsWith(expectedSuffix, ignoreCase = true) }
            .mapNotNull { asset -> parse(asset.name)?.let { it to asset } }
            .maxByOrNull { it.first }
    }
}
