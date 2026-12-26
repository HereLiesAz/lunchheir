package app.lawnchair.folder

import androidx.test.filters.SmallTest
import com.android.launcher3.R
import com.android.launcher3.model.data.FolderInfo
import com.google.common.truth.Truth.assertThat
import java.util.Calendar
import java.util.TimeZone
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@SmallTest
@RunWith(RobolectricTestRunner::class)
class SmartRuleMenuTest {

    @Test
    fun choices_omitRowsThatWouldDoNothing() {
        val folder = FolderInfo().apply { container = -100 }

        assertThat(SmartRuleDialog.choices(folder))
            .containsNoneOf(R.string.smart_rule_off, R.string.folder_take_out)
    }

    @Test
    fun choices_offerTurnOffAndTakeOutWhenTheyApply() {
        val folder = FolderInfo().apply {
            container = 7
            smartRule = "{}"
        }

        assertThat(SmartRuleDialog.choices(folder))
            .containsAtLeast(R.string.smart_rule_off, R.string.folder_take_out)
    }

    @Test
    fun localStartOfDay_keepsThePickedDate() {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.MARCH, 5)
        }

        val local = Calendar.getInstance().apply {
            timeInMillis = SmartRuleDialog.localStartOfDay(utc.timeInMillis)
        }

        assertThat(local.get(Calendar.DAY_OF_MONTH)).isEqualTo(5)
        assertThat(local.get(Calendar.HOUR_OF_DAY)).isEqualTo(0)
    }
}
