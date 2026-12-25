package app.lawnchair.folder

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartFolderRefreshManagerTest {

    @Test
    fun periodicRefreshRunsOnSixHourInterval() {
        assertThat(SmartFolderRefreshManager.REFRESH_INTERVAL_HOURS).isEqualTo(6L)
    }

    @Test
    fun unloadedModelDefersRefreshUntilLauncherBind() {
        assertThat(SmartFolderRefreshManager.shouldDeferRefresh(modelLoaded = false)).isTrue()
        assertThat(SmartFolderRefreshManager.shouldDeferRefresh(modelLoaded = true)).isFalse()
    }
}
