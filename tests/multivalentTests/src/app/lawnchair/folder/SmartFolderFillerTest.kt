package app.lawnchair.folder

import android.os.UserHandle
import com.google.common.truth.Truth.assertThat
import org.junit.Test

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
    fun appIdentity_keepsDifferentPackagesSeparateWithinOneProfile() {
        val first = AppIdentity("com.example.one", UserHandle.of(10))
        val second = AppIdentity("com.example.two", UserHandle.of(10))

        assertThat(first).isNotEqualTo(second)
    }
}
