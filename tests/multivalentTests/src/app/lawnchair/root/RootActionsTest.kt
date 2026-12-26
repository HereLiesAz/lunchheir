package app.lawnchair.root

import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@SmallTest
@RunWith(RobolectricTestRunner::class)
class RootActionsTest {

    @Test
    fun uninstall_targetsOnlyTheGivenProfile() {
        assertThat(RootActions.uninstall("com.example.app", 10))
            .isEqualTo("pm uninstall --user 10 'com.example.app'")
    }

    @Test
    fun allowNotificationListener_quotesInnerClassNames() {
        assertThat(RootActions.allowNotificationListener("a.b/a.b.C\$D"))
            .isEqualTo("cmd notification allow_listener 'a.b/a.b.C\$D'")
    }
}
