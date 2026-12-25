package app.lawnchair.ui.preferences.about

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lawnchair.ui.preferences.about.GitHubRelease.GitHubAsset
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateVersionsTest {

    private fun release(vararg names: String, draft: Boolean = false) = GitHubRelease(
        tagName = "t",
        draft = draft,
        assets = names.map { GitHubAsset(name = it, browserDownloadUrl = "https://x/$it") },
    )

    @Test
    fun parse_readsTheFourPartVersionFromNamesAndNothingElse() {
        assertThat(UpdateVersions.parse("1.0.5.87565")).isEqualTo(UpdateVersions.Version(1, 0, 5, 87565))
        assertThat(UpdateVersions.parse("LunchHeir.1.2.3.40.github.release.apk"))
            .isEqualTo(UpdateVersions.Version(1, 2, 3, 40))
        assertThat(UpdateVersions.parse("16.Dev.(#4)")).isNull()
        assertThat(UpdateVersions.parse(null)).isNull()
    }

    @Test
    fun versions_compareFieldByFieldNotAsText() {
        assertThat(UpdateVersions.parse("1.0.5.100")!! > UpdateVersions.parse("1.0.5.99")!!).isTrue()
        assertThat(UpdateVersions.parse("1.1.0.1")!! > UpdateVersions.parse("1.0.9.999")!!).isTrue()
    }

    @Test
    fun channelFor_supportsOnlyUpdaterReleaseChannels() {
        assertThat(UpdateVersions.channelFor("com.hereliesaz.lunchheir")).isEqualTo("github")
        assertThat(UpdateVersions.channelFor("com.hereliesaz.lunchheir.debug")).isEqualTo("github")
        assertThat(UpdateVersions.channelFor("com.hereliesaz.lunchheir.nightly")).isEqualTo("nightly")
        assertThat(UpdateVersions.channelFor("com.hereliesaz.lunchheir.nightly.debug")).isEqualTo("nightly")
        assertThat(UpdateVersions.channelFor("com.hereliesaz.lunchheir.play")).isNull()
        assertThat(UpdateVersions.channelFor("com.hereliesaz.lunchheir.play.debug")).isNull()
    }

    @Test
    fun latestApk_selectsOnlyTheInstalledChannelAndBuildType() {
        val releases = listOf(
            release(
                "LunchHeir.1.0.5.100.github.release.apk",
                "LunchHeir.1.0.5.999.nightly.release.apk",
                "LunchHeir.1.0.5.998.github.debug.apk",
                "mapping-1.0.5.999.txt",
            ),
            release("LunchHeir.1.0.5.120.github.release.apk"),
            release("LunchHeir.1.0.6.1.github.release.apk", draft = true),
        )

        val latest = UpdateVersions.latestApk(releases, "github", "release")!!
        assertThat(latest.first).isEqualTo(UpdateVersions.Version(1, 0, 5, 120))
        assertThat(latest.second.name).isEqualTo("LunchHeir.1.0.5.120.github.release.apk")
        assertThat(UpdateVersions.latestApk(releases, "nightly", "release")!!.second.name)
            .isEqualTo("LunchHeir.1.0.5.999.nightly.release.apk")
        assertThat(UpdateVersions.latestApk(releases, "github", "debug")!!.second.name)
            .isEqualTo("LunchHeir.1.0.5.998.github.debug.apk")
        assertThat(UpdateVersions.latestApk(emptyList(), "github", "release")).isNull()
    }
}
