package app.lawnchair.folder

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SmallTest
import com.android.launcher3.R
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog

@SmallTest
@RunWith(RobolectricTestRunner::class)
class CollectionDialogsTest {

    private val context = ContextThemeWrapper(
        ApplicationProvider.getApplicationContext<Context>(),
        R.style.AppTheme_Dark,
    )

    /** A dialog message replaces its list, so the uninstall dialog must not set one. */
    @Test
    fun uninstallContents_listsTheApps() {
        val folder = FolderInfo().apply {
            add(
                WorkspaceItemInfo().apply {
                    title = "Example"
                    intent = Intent().setComponent(ComponentName("com.example", "com.example.Main"))
                },
            )
        }

        CollectionUninstall.show(context, folder)

        val list = shadowOf(ShadowAlertDialog.getLatestDialog() as AlertDialog)
        assertThat(list.items.map { it.toString() }).containsExactly("Example")
    }

    @Test
    fun darkTheme_dialogsUseADarkDialogTheme() {
        val dialog = AlertDialog.Builder(context).create()
        val value = android.util.TypedValue()
        dialog.context.theme.resolveAttribute(android.R.attr.isLightTheme, value, true)

        assertThat(value.data).isEqualTo(0)
    }
}
