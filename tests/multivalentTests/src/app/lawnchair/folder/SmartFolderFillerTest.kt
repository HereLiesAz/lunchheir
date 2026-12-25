package app.lawnchair.folder

import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.launcher3.LauncherSettings.Favorites
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartFolderFillerTest {

    @Test
    fun appIdentity_distinguishesTheSamePackageAcrossProfiles() {
        val personal = AppIdentity("com.example.app", UserHandle.of(0))
        val work = AppIdentity("com.example.app", UserHandle.of(10))

        assertThat(personal).isNotEqualTo(work)
        assertThat(setOf(personal, work)).hasSize(2)
    }

    @Test
    fun appIdentity_deduplicatesTheSamePackageWithinOneProfile() {
        val first = AppIdentity("com.example.app", UserHandle.of(10))
        val second = AppIdentity("com.example.app", UserHandle.of(10))

        assertThat(first).isEqualTo(second)
        assertThat(setOf(first, second)).hasSize(1)
    }

    @Test
    fun selectMatchingIdentities_filtersExistingAppsAndProfileExclusions() {
        val personal = AppIdentity("shared.package", UserHandle.of(10))
        val work = AppIdentity("shared.package", UserHandle.of(11))
        val alreadyPresent = AppIdentity("existing.game", UserHandle.of(0))
        val rule = SmartRule(SmartCategory.GAME).withExcluded("shared.package", 10L)
        val candidates = listOf(
            personal to AppFacts("shared.package", playCategory = android.content.pm.ApplicationInfo.CATEGORY_GAME, userSerial = 10L),
            work to AppFacts("shared.package", playCategory = android.content.pm.ApplicationInfo.CATEGORY_GAME, userSerial = 11L),
            alreadyPresent to AppFacts("existing.game", playCategory = android.content.pm.ApplicationInfo.CATEGORY_GAME, userSerial = 0L),
        )

        assertThat(
            SmartFolderFiller.selectMatchingIdentities(rule, candidates, setOf(alreadyPresent)),
        ).containsExactly(work)
    }

    @Test
    fun oneInstalledInventoryCanFeedDifferentCollectionRules() {
        val game = AppIdentity("game.package", UserHandle.of(0))
        val audio = AppIdentity("audio.package", UserHandle.of(0))
        val inventory = listOf(
            game to AppFacts("game.package", playCategory = android.content.pm.ApplicationInfo.CATEGORY_GAME, userSerial = 0L),
            audio to AppFacts("audio.package", playCategory = android.content.pm.ApplicationInfo.CATEGORY_AUDIO, userSerial = 0L),
        )

        val games = SmartFolderFiller.selectMatchingIdentities(
            SmartRule(SmartCategory.GAME),
            inventory,
            emptySet(),
        )
        val music = SmartFolderFiller.selectMatchingIdentities(
            SmartRule(SmartCategory.AUDIO),
            inventory,
            emptySet(),
        )

        assertThat(games).containsExactly(game)
        assertThat(music).containsExactly(audio)
    }

    @Test
    fun hasCapacity_limitsAreasButNotFolders() {
        val area = com.android.launcher3.model.data.GroupInfo().apply {
            spanX = 2
            spanY = 1
        }
        val folder = com.android.launcher3.model.data.FolderInfo()

        assertThat(SmartFolderFiller.hasCapacity(area, 1)).isTrue()
        assertThat(SmartFolderFiller.hasCapacity(area, 2)).isFalse()
        assertThat(SmartFolderFiller.hasCapacity(folder, 100)).isTrue()
    }

    @Test
    fun shouldRefreshAfterLaunch_onlyRecognizesAppEntries() {
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_APPLICATION)).isTrue()
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_DEEP_SHORTCUT)).isTrue()
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_SHORTCUT)).isTrue()
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_FOLDER)).isFalse()
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_GROUP)).isFalse()
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_APP_PAIR)).isFalse()
        assertThat(SmartFolderFiller.shouldRefreshAfterLaunch(Favorites.ITEM_TYPE_APPWIDGET)).isFalse()
    }

    @Test
    fun appIdentity_keepsDifferentPackagesSeparateWithinOneProfile() {
        val first = AppIdentity("com.example.one", UserHandle.of(10))
        val second = AppIdentity("com.example.two", UserHandle.of(10))

        assertThat(first).isNotEqualTo(second)
    }
}
