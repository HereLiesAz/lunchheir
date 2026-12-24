package app.lawnchair.backup

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.ContextThemeWrapper
import android.view.View.MeasureSpec
import android.view.View.MeasureSpec.EXACTLY
import androidx.core.graphics.drawable.toBitmap
import app.lawnchair.LawnchairProto.BackupInfo
import app.lawnchair.data.AppDatabase
import app.lawnchair.util.hasFlag
import app.lawnchair.util.scaleDownTo
import app.lawnchair.util.scaleDownToDisplaySize
import app.lawnchair.views.LauncherPreviewView
import app.lawnchair.wallpaper.WallpaperColorsCompat
import app.lawnchair.wallpaper.WallpaperManagerCompat
import com.android.launcher3.BuildConfig
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherFiles
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.icons.BitmapRenderer
import com.android.launcher3.model.DeviceGridState
import com.android.launcher3.model.ModelDbController
import com.android.launcher3.provider.RestoreDbTask
import com.google.protobuf.Timestamp
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class LawnchairBackup(
    private val context: Context,
    private val uri: Uri,
) {
    lateinit var info: BackupInfo
    var screenshot: Bitmap? = null
    var wallpaper: Bitmap? = null

    suspend fun readInfoAndPreview() {
        var tmpScreenshot: Bitmap? = null
        var tmpWallpaper: Bitmap? = null
        readZip(
            mapOf(
                INFO_FILE_NAME to { info = BackupInfo.newBuilder().mergeFrom(it).build() },
                SCREENSHOT_FILE_NAME to { tmpScreenshot = BitmapFactory.decodeStream(it) },
                WALLPAPER_FILE_NAME to { tmpWallpaper = BitmapFactory.decodeStream(it) },
            ),
        )
        val size = max(info.previewWidth, info.previewHeight).coerceAtMost(4000)
        screenshot = tmpScreenshot?.scaleDownTo(size)
        wallpaper = tmpWallpaper?.scaleDownToDisplaySize(context)
    }

    suspend fun restore(selectedContents: Int) {
        val handlers = mutableMapOf<String, suspend (InputStream) -> Unit>()
        val contents = selectedContents and info.contents
        if (contents.hasFlag(INCLUDE_LAYOUT_AND_SETTINGS)) {
            handlers.putAll(
                getFiles(context, forRestore = true).mapValues { entry ->
                    {
                        val file = entry.value
                        file.parentFile?.mkdirs()
                        file.outputStream().use { out -> it.copyTo(out) }
                    }
                },
            )
        }
        if (contents.hasFlag(INCLUDE_WALLPAPER)) {
            handlers[WALLPAPER_FILE_NAME] = {
                val wallpaperManager = WallpaperManager.getInstance(context)
                wallpaperManager.setBitmap(BitmapFactory.decodeStream(it))
            }
        }
        val restoreLayoutAndSettings = contents.hasFlag(INCLUDE_LAYOUT_AND_SETTINGS)
        // Only replaced when they are being restored: a wallpaper-only restore must not wipe the layout.
        if (restoreLayoutAndSettings) {
            context.getDatabasePath(LAUNCHER_DB_FILE_NAME).parentFile?.deleteRecursively()
        }
        readZip(handlers)
        if (!restoreLayoutAndSettings) return
        // The preferences file was just extracted, but this process still holds the old values in
        // memory and rewrites the whole file from them on the next write. Load the backed-up values
        // into the live preferences first, so that write (the grid state below, then the restore
        // task) saves them instead of wiping them.
        loadBackedUpPreferences(context)
        // Written after the zip has been extracted: the backed up preferences file is one of
        // the restored entries, so writing the grid state first would let it be overwritten.
        DeviceGridState(info.gridState).writeToPrefs(context, true)

        val dbController = ModelDbController(context)
        RestoreDbTask.performRestore(context, dbController)
    }

    private suspend fun readZip(handlers: Map<String, suspend (InputStream) -> Unit>) {
        withContext(Dispatchers.IO) {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")!!
            pfd.use {
                FileInputStream(it.fileDescriptor).use { inStream ->
                    ZipInputStream(inStream).use { zipIs ->
                        var entry: ZipEntry?
                        while (true) {
                            entry = zipIs.nextEntry
                            if (entry == null) break
                            handlers[entry.name]?.invoke(zipIs)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val BACKUP_VERSION = 1
        private const val PREFS_FILE_NAME = "${LauncherFiles.SHARED_PREFERENCES_KEY}.xml"
        private const val PREFS_DB_FILE_NAME = "preferences"
        private const val PREFS_DATASTORE_FILE_NAME = "preferences.preferences_pb"

        const val INFO_FILE_NAME = "info.pb"
        const val WALLPAPER_FILE_NAME = "wallpaper.png"
        const val SCREENSHOT_FILE_NAME = "screenshot.png"
        const val LAUNCHER_DB_FILE_NAME = "launcher.db"
        const val RESTORED_DB_FILE_NAME = "restored.db"

        const val INCLUDE_LAYOUT_AND_SETTINGS = 1 shl 0
        const val INCLUDE_WALLPAPER = 1 shl 1

        const val MIME_TYPE = "application/zip"
        val EXTRA_MIME_TYPES = arrayOf(MIME_TYPE, "application/x-zip", "application/octet-stream")

        val contentOptions = listOf(
            INCLUDE_LAYOUT_AND_SETTINGS to R.string.backup_content_layout_and_settings,
            INCLUDE_WALLPAPER to R.string.backup_content_wallpaper,
        )

        suspend fun captureScreenshot(context: Context): Bitmap? = withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val app = context.applicationContext
                val config = Configuration(app.resources.configuration).apply {
                    orientation = Configuration.ORIENTATION_PORTRAIT
                    val width = screenWidthDp
                    val height = screenHeightDp
                    screenWidthDp = minOf(width, height)
                    screenHeightDp = maxOf(width, height)
                }
                val previewContext = app.createConfigurationContext(config)
                val themedContext = ContextThemeWrapper(previewContext, R.style.Theme_Lawnchair)
                val idp = LauncherAppState.getIDP(themedContext)
                val previewView = LauncherPreviewView(
                    themedContext,
                    idp,
                    dummySmartspace = true,
                    dummyInsets = true,
                    appContext = themedContext,
                )
                continuation.invokeOnCancellation {
                    com.android.launcher3.util.Executors.MAIN_EXECUTOR.execute {
                        previewView.destroy()
                    }
                }
                previewView.addOnReadyCallback {
                    if (!continuation.isActive) {
                        previewView.destroy()
                        return@addOnReadyCallback
                    }
                    try {
                        val dp = idp.getDeviceProfile(themedContext)
                        val width = dp.deviceProperties.widthPx
                        val height = dp.deviceProperties.heightPx
                        previewView.measure(
                            MeasureSpec.makeMeasureSpec(width, EXACTLY),
                            MeasureSpec.makeMeasureSpec(height, EXACTLY),
                        )
                        previewView.layout(0, 0, width, height)
                        val bitmap = BitmapRenderer.createHardwareBitmap(
                            width,
                            height,
                            previewView::draw,
                        )
                        continuation.resume(bitmap)
                    } catch (error: Throwable) {
                        continuation.resumeWithException(error)
                    } finally {
                        previewView.destroy()
                    }
                }
            }
        }

        /** Writes the selected backup files as ZIP entries. Kept separate for round-trip tests. */
        internal fun writeFilesToZip(files: Map<String, File>, out: ZipOutputStream) {
            files.forEach { (name, file) ->
                if (!file.exists()) return@forEach
                out.putNextEntry(ZipEntry(name))
                file.inputStream().use { input -> input.copyTo(out) }
                out.closeEntry()
            }
        }

        fun generateBackupFileName(): String {
            val fileName =
                "LunchHeir_Backup ${SimpleDateFormat.getDateTimeInstance().format(Date())}"
            return "$fileName.lunchheirbackup"
        }

        fun getFiles(context: Context, forRestore: Boolean): Map<String, File> {
            return mapOf(
                LAUNCHER_DB_FILE_NAME to launcherDbFile(context, forRestore),
                PREFS_FILE_NAME to prefsFile(context),
                PREFS_DB_FILE_NAME to prefsDbFile(context),
                PREFS_DATASTORE_FILE_NAME to prefsDataStoreFile(context),
            )
        }

        @SuppressLint("MissingPermission")
        suspend fun create(
            context: Context,
            contents: Int,
            screenshotBitmap: Bitmap,
            fileUri: Uri,
        ) {
            val idp = LauncherAppState.getIDP(context)
            val createdAt = Timestamp.newBuilder()
                .setSeconds(System.currentTimeMillis() / 1000)
            val colorHints =
                WallpaperManagerCompat.INSTANCE.get(context).wallpaperColors?.colorHints ?: 0
            val wallpaperSupportsDarkText =
                (colorHints and WallpaperColorsCompat.HINT_SUPPORTS_DARK_TEXT) != 0
            val info = BackupInfo.newBuilder()
                .setLawnchairVersion(BuildConfig.VERSION_CODE)
                .setBackupVersion(BACKUP_VERSION)
                .setCreatedAt(createdAt)
                .setContents(contents)
                .setGridState(DeviceGridState(idp).toProtoMessage())
                .setPreviewWidth(screenshotBitmap.width)
                .setPreviewHeight(screenshotBitmap.height)
                .setPreviewDarkText(wallpaperSupportsDarkText)
                .build()

            val pfd = context.contentResolver.openFileDescriptor(fileUri, "rwt")!!
            withContext(Dispatchers.IO) {
                // The zip copies files from disk, so what is still queued in memory has to reach
                // them first: pending preference writes, and the icon-override database's journal.
                LauncherPrefs.getPrefs(context).edit().commit()
                AppDatabase.INSTANCE.get(context).checkpoint()
                pfd.use {
                    ZipOutputStream(FileOutputStream(pfd.fileDescriptor).buffered()).use { out ->
                        out.putNextEntry(ZipEntry(INFO_FILE_NAME))
                        info.writeTo(out)

                        if (contents.hasFlag(INCLUDE_WALLPAPER)) {
                            val wallpaperManager = WallpaperManager.getInstance(context)
                            val wallpaperBitmap = wallpaperManager.drawable?.toBitmap()
                            if (wallpaperBitmap != null) {
                                out.putNextEntry(ZipEntry(WALLPAPER_FILE_NAME))
                                wallpaperBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            }
                        }
                        if (contents.hasFlag(INCLUDE_LAYOUT_AND_SETTINGS)) {
                            out.putNextEntry(ZipEntry(SCREENSHOT_FILE_NAME))
                            screenshotBitmap.compress(Bitmap.CompressFormat.PNG, 85, out)
                        }

                        writeFilesToZip(getFiles(context, forRestore = false), out)
                    }
                }
            }
        }

        /** Loads the extracted preferences file into this process's live preferences. */
        private fun loadBackedUpPreferences(context: Context) {
            val file = prefsFile(context)
            if (!file.exists()) return
            val values = file.inputStream().use { SharedPrefsXml.parse(it) }
            SharedPrefsXml.replaceAll(LauncherPrefs.getPrefs(context), values)
        }

        private fun launcherDbFile(context: Context, forRestore: Boolean): File {
            val dbName =
                if (forRestore) RESTORED_DB_FILE_NAME else LauncherAppState.getIDP(context).dbFile
            return context.getDatabasePath(dbName)
        }

        private fun prefsFile(context: Context): File {
            val dir = context.cacheDir.parent
            return File(dir, "shared_prefs/$PREFS_FILE_NAME")
        }

        private fun prefsDbFile(context: Context): File {
            return context.getDatabasePath(PREFS_DB_FILE_NAME)
        }

        private fun prefsDataStoreFile(context: Context): File {
            return File(context.filesDir, "datastore/${PREFS_DATASTORE_FILE_NAME}")
        }
    }
}
