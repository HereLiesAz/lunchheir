package app.lawnchair.ui.preferences.about

import app.lawnchair.ui.preferences.about.GitHubRelease.GitHubAsset
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UpdateVersionsTest {

    private fun release(vararg names: String, draft: Boolean = false) = GitHubRelease(
        tagName = "t",
        draft = draft,
        assets = names.map { GitHubAsset(name = it, browserDownloadUrl = "https://x/$it") },
    )

    @Test
    fun parse_readsTheFourPartVersionFromNamesAndNothingElse() {
        assertThat(UpdateVersions.parse("1.0.5.87565")).isEqualTo(UpdateVersions.Version(1, 0, 5, 87565))
        assertThat(UpdateVersions.parse("Lunch.Heir-v1.2.3.40.apk")).isEqualTo(UpdateVersions.Version(1, 2, 3, 40))
        assertThat(UpdateVersions.parse("16.Dev.(#4)")).isNull()
        assertThat(UpdateVersions.parse(null)).isNull()
    }

    @Test
    fun versions_compareFieldByFieldNotAsText() {
        assertThat(UpdateVersions.parse("1.0.5.100")!! > UpdateVersions.parse("1.0.5.99")!!).isTrue()
        assertThat(UpdateVersions.parse("1.1.0.1")!! > UpdateVersions.parse("1.0.9.999")!!).isTrue()
    }

    @Test
    fun latestApk_picksTheNewestApkAcrossReleasesAndSkipsDraftsAndOtherAssets() {
        val releases = listOf(
            release("LunchHeir-1.0.5.100.apk", "mapping-1.0.5.999.txt"),
            release("LunchHeir-1.0.5.120.apk"),
            release("LunchHeir-1.0.6.1.apk", draft = true),
        )
        val latest = UpdateVersions.latestApk(releases)!!
        assertThat(latest.first).isEqualTo(UpdateVersions.Version(1, 0, 5, 120))
        assertThat(latest.second.name).isEqualTo("LunchHeir-1.0.5.120.apk")
        assertThat(UpdateVersions.latestApk(emptyList())).isNull()
    }
}
