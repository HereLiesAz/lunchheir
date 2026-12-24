package app.lawnchair.backup

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException

class DailyBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!DailyBackupManager.isEnabled(applicationContext)) return Result.success()
        val uri = DailyBackupManager.destination(applicationContext) ?: return Result.failure()

        return try {
            val screenshot = LawnchairBackup.captureScreenshot(applicationContext)
                ?: return Result.retry()
            LawnchairBackup.create(
                context = applicationContext,
                contents = DailyBackupManager.contents(applicationContext),
                screenshotBitmap = screenshot,
                fileUri = uri,
            )
            DailyBackupManager.saveSuccessfulRun(applicationContext)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SecurityException) {
            Log.e(TAG, "Persisted permission for the daily backup destination was revoked", error)
            DailyBackupManager.setEnabled(applicationContext, false)
            Result.failure()
        } catch (error: Exception) {
            Log.e(TAG, "Daily backup failed; WorkManager will retry", error)
            Result.retry()
        }
    }

    private companion object {
        const val TAG = "DailyBackupWorker"
    }
}
