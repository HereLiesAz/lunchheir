package app.lawnchair.folder

import androidx.test.filters.SmallTest
import com.android.launcher3.model.ModelWriter
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner

/** Undo removes what a populate added; it once did the opposite of Keep and Undo. */
@SmallTest
@RunWith(RobolectricTestRunner::class)
class PopulateUndoTest {

    @Test
    fun undoDeletesTheAddedAppsForGood() {
        val writer = mock<ModelWriter>()
        val added = listOf(WorkspaceItemInfo())
        var reloaded = false

        SmartRuleDialog.undoPopulate(writer, added) { reloaded = true }

        verify(writer).deleteItemsFromDatabase(eq(added), any())
        // A staged delete can be discarded or run later, which is how the buttons got reversed.
        verify(writer, never()).prepareToUndoDelete()
        assertThat(reloaded).isTrue()
    }
}
