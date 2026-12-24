package app.lawnchair.folder

import com.google.common.truth.Truth.assertThat
import org.junit.Test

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
