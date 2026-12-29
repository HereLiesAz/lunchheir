package app.lawnchair.folder

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.Launcher

/**
 * The collection pickers and prompts, drawn in Lawnchair's bottom sheet so they follow its theme.
 * The menus that lead here are popups ([com.android.launcher3.views.OptionsPopupView]).
 */
internal object CollectionSheets {

    class Choice(val label: String, val onClick: () -> Unit)

    fun show(context: Context, content: @Composable ComposeBottomSheet<Launcher>.() -> Unit) {
        ComposeBottomSheet.show(Launcher.getLauncher(context), content = content)
    }

    fun choose(context: Context, title: Int, choices: List<Choice>, text: Int? = null) {
        show(context) {
            Sheet(
                title = stringResource(title),
                text = text?.let { stringResource(it) },
                onCancel = { close(true) },
            ) {
                Rows {
                    items(choices.size) { index ->
                        PreferenceTemplate(
                            title = { Text(choices[index].label) },
                            onClick = {
                                close(true)
                                choices[index].onClick()
                            },
                        )
                    }
                }
            }
        }
    }

    /** Asks for a line of text. A blank answer is dropped unless [allowBlank]. */
    fun askText(
        context: Context,
        title: Int,
        hint: Int,
        initial: String = "",
        allowBlank: Boolean = false,
        onText: (String) -> Unit,
    ) {
        show(context) {
            var text by remember { mutableStateOf(initial) }
            Sheet(
                title = stringResource(title),
                onCancel = { close(true) },
                onConfirm = {
                    close(true)
                    text.trim().takeIf { allowBlank || it.isNotEmpty() }?.let(onText)
                },
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
        }
    }

    /** A title, optional explanation and body, over Cancel and an optional confirm button. */
    @Composable
    fun Sheet(
        title: String,
        onCancel: () -> Unit,
        modifier: Modifier = Modifier,
        text: String? = null,
        cancelLabel: String = stringResource(android.R.string.cancel),
        confirmLabel: String = stringResource(android.R.string.ok),
        onConfirm: (() -> Unit)? = null,
        content: (@Composable () -> Unit)? = null,
    ) {
        ModalBottomSheetContent(
            title = { Text(title) },
            text = text?.let { { Text(it) } },
            buttons = {
                OutlinedButton(onClick = onCancel) { Text(cancelLabel) }
                if (onConfirm != null) {
                    Spacer(Modifier.requiredWidth(8.dp))
                    Button(onClick = onConfirm) { Text(confirmLabel) }
                }
            },
            modifier = modifier,
            content = content,
        )
    }

    /** A scrolling list that leaves room for the title and buttons. */
    @Composable
    fun Rows(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
        LazyColumn(
            modifier = modifier.fillMaxWidth().heightIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}
