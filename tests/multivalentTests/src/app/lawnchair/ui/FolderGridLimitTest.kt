package app.lawnchair.ui

import app.lawnchair.ui.preferences.destinations.maxFolderGridSize
import app.lawnchair.ui.preferences.destinations.maxHomeGridSize
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FolderGridLimitTest {
    @Test
    fun foldersOfferOneMoreThanTheHomeScreen() {
        listOf(false, true).forEach {
            assertThat(maxFolderGridSize(it)).isEqualTo(maxHomeGridSize(it) + 1)
        }
    }
}
