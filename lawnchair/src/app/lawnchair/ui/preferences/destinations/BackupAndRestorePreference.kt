package app.lawnchair.ui.preferences.destinations

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.backup.DailyBackupManager
import app.lawnchair.backup.LawnchairBackup
import app.lawnchair.backup.ui.restoreBackupOpener
import app.lawnchair.backup.ui.restoreNovaBackupOpener
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.navigation.CreateBackup
import com.android.launcher3.R

@Composable
fun BackupAndRestorePreference(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var dailyBackupEnabled by remember { mutableStateOf(DailyBackupManager.isEnabled(context)) }
    var backupDestination by remember {
        mutableStateOf(DailyBackupManager.destination(context)?.lastPathSegment)
    }

    val destinationPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val data = result.data ?: return@rememberLauncherForActivityResult
        val uri = data.data ?: return@rememberLauncherForActivityResult
        try {
            DailyBackupManager.configure(context, uri, data.flags)
            dailyBackupEnabled = true
            backupDestination = uri.lastPathSegment
            Toast.makeText(context, R.string.daily_backup_configured, Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(context, R.string.daily_backup_setup_error, Toast.LENGTH_LONG).show()
        }
    }

    fun chooseBackupFile() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = LawnchairBackup.MIME_TYPE
            putExtra(Intent.EXTRA_TITLE, "LunchHeir_Daily_Backup.lunchheirbackup")
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
        }
        destinationPicker.launch(intent)
    }

    PreferenceLayout(
        label = stringResource(R.string.backup_and_restore_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        PreferenceGroup {
            NavigationActionPreference(
                label = stringResource(R.string.create_backup),
                subtitle = stringResource(R.string.create_backup_description),
                destination = CreateBackup,
            )
            ClickablePreference(
                label = stringResource(R.string.restore_backup),
                subtitle = stringResource(R.string.restore_backup_description),
                onClick = restoreBackupOpener(),
            )
        }
        PreferenceGroup {
            SwitchPreference(
                checked = dailyBackupEnabled,
                onCheckedChange = { enabled ->
                    if (enabled && DailyBackupManager.destination(context) == null) {
                        chooseBackupFile()
                    } else {
                        DailyBackupManager.setEnabled(context, enabled)
                        dailyBackupEnabled = enabled
                    }
                },
                label = stringResource(R.string.daily_backup_label),
                description = stringResource(R.string.daily_backup_description),
            )
            ClickablePreference(
                label = stringResource(R.string.daily_backup_file),
                subtitle = backupDestination
                    ?: stringResource(R.string.daily_backup_file_not_selected),
                onClick = { chooseBackupFile() },
            )
        }
        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.restore_nova_backup),
                subtitle = stringResource(R.string.restore_nova_backup_description),
                onClick = restoreNovaBackupOpener(),
            )
        }
    }
}
