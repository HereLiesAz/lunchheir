package app.lawnchair.backup

import android.content.Context
import android.net.Uri
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Owns the persisted SAF destination and the daily backup schedule.
 *
 * The selected document URI is retained across process restarts. Backups always write to that
 * exact URI, so the provider replaces the same document rather than creating dated copies.
 */
object DailyBackupManager {
    private const val PREFS = "daily_backup"
    private const val KEY_URI = "destination_uri"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_SUCCESS = "last_success"
    private const val KEY_CONTENTS = "contents"

    private const val PERIODIC_WORK = "daily_launcher_backup"
    private const val INITIAL_WORK = "daily_launcher_backup_initial"
    private const val WORK_TAG = "daily_launcher_backup"

    const val DEFAULT_CONTENTS = LawnchairBackup.INCLUDE_LAYOUT_AND_SETTINGS

    fun destination(context: Context): Uri? =
        preferences(context).getString(KEY_URI, null)?.let(Uri::parse)

    fun isEnabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_ENABLED, false)

    fun contents(context: Context): Int =
        preferences(context).getInt(KEY_CONTENTS, DEFAULT_CONTENTS)

    fun lastSuccess(context: Context): Long =
        preferences(context).getLong(KEY_LAST_SUCCESS, 0L)

    fun saveSuccessfulRun(context: Context) {
        preferences(context).edit().putLong(KEY_LAST_SUCCESS, System.currentTimeMillis()).apply()
    }

    fun configure(context: Context, uri: Uri, grantedFlags: Int) {
        val accessFlags = grantedFlags and (
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        val requiredFlags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        require((accessFlags and requiredFlags) == requiredFlags) {
            "The selected backup document must grant read and write access"
        }
        context.contentResolver.takePersistableUriPermission(uri, accessFlags)
        val previousUri = destination(context)
        preferences(context).edit()
            .putString(KEY_URI, uri.toString())
            .putInt(KEY_CONTENTS, DEFAULT_CONTENTS)
            .remove(KEY_LAST_SUCCESS)
            .putBoolean(KEY_ENABLED, true)
            .apply()
        if (previousUri != null && previousUri != uri) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    previousUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        enable(context)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled && destination(context) == null) return
        preferences(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) enable(context) else disableWork(context)
    }

    fun clearDestination(context: Context) {
        setEnabled(context, false)
        val uri = destination(context)
        if (uri != null) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        preferences(context).edit().remove(KEY_URI).remove(KEY_LAST_SUCCESS).apply()
    }

    private fun enable(context: Context) {
        val initial = OneTimeWorkRequestBuilder<DailyBackupWorker>()
            .addTag(WORK_TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            INITIAL_WORK,
            ExistingWorkPolicy.KEEP,
            initial,
        )

        val daily = PeriodicWorkRequestBuilder<DailyBackupWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(24, TimeUnit.HOURS)
            .addTag(WORK_TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            daily,
        )
    }

    private fun disableWork(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(INITIAL_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
