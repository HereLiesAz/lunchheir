package app.lawnchair.backup.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.lawnchair.backup.LawnchairBackup
import app.lawnchair.util.FileAccessManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class CreateBackupViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {
    val screenshot = MutableStateFlow(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    val screenshotDone = MutableStateFlow(false)

    private val fileAccessManager = FileAccessManager.getInstance(application)
    val allFilesAccessState = fileAccessManager.allFilesAccessState
    val wallpaperAccessState = fileAccessManager.wallpaperAccessState

    fun refreshFilePermissionStates() {
        fileAccessManager.refresh()
    }

    val backupContents = savedStateHandle.getStateFlow(
        "contents",
        LawnchairBackup.INCLUDE_LAYOUT_AND_SETTINGS or LawnchairBackup.INCLUDE_WALLPAPER,
    )

    init {
        viewModelScope.launch {
            runCatching { LawnchairBackup.captureScreenshot(getApplication()) }
                .getOrNull()
                ?.let { screenshot.value = it }
            screenshotDone.value = true
        }
    }

    fun setBackupContents(contents: Int) {
        savedStateHandle["contents"] = contents
    }
}
