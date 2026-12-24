package app.lawnchair.folder

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.android.launcher3.LauncherAppState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Periodically refreshes smart collections. When Launcher has not loaded its model, the worker
 * records a pending refresh for Launcher.bindComplete instead of reporting a dropped task as done.
 */
class SmartFolderRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val model = LauncherAppState.getInstance(applicationContext).model
            if (SmartFolderRefreshManager.shouldDeferRefresh(model.isModelLoaded())) {
                SmartFolderRefreshManager.markPending(applicationContext)
                return Result.success()
            }

            val completed = CompletableDeferred<Unit>()
            model.enqueueModelUpdateTask { taskController, dataModel, _ ->
                try {
                    SmartFolderFiller.refreshSmartCollections(
                        applicationContext,
                        dataModel,
                        taskController.getModelWriter(),
                    )
                    completed.complete(Unit)
                } catch (error: Exception) {
                    completed.completeExceptionally(error)
                }
            }

            withTimeout(REFRESH_TIMEOUT_MS) {
                completed.await()
            }
            SmartFolderRefreshManager.clearPending(applicationContext)
            Result.success()
        } catch (timeout: TimeoutCancellationException) {
            SmartFolderRefreshManager.markPending(applicationContext)
            Log.w(TAG, "Model did not complete periodic smart refresh before timeout", timeout)
            Result.retry()
        } catch (cancelled: CancellationException) {
            SmartFolderRefreshManager.markPending(applicationContext)
            throw cancelled
        } catch (error: Exception) {
            SmartFolderRefreshManager.markPending(applicationContext)
            Log.e(TAG, "Periodic smart collection refresh failed", error)
            Result.retry()
        }
    }

    private companion object {
        const val REFRESH_TIMEOUT_MS = 90_000L
        const val TAG = "SmartFolderRefreshWorker"
    }
}
