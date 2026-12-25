package app.lawnchair.workspace

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.launcher3.Workspace
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.kotlin.mock

@RunWith(AndroidJUnit4::class)
class RemoveWorkspaceItemTest {

    /** Dragging an item to Remove deletes it with no view left to detach. */
    @Test
    fun removeWorkspaceItem_toleratesANullView() {
        val workspace = mock<Workspace<*>>(defaultAnswer = Answers.CALLS_REAL_METHODS)
        workspace.removeWorkspaceItem(null)
    }
}
