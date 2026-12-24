package app.lawnchair.folder

import android.content.Context
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.android.launcher3.LauncherAppState
import java.util.concurrent.TimeUnit

/** Owns the durable six-hour smart collection refresh schedule and deferred refresh marker. */
object SmartFolderRefreshManager {

    internal const val REFRESH_INTERVAL_HOURS = 6L
    private const val WORK_NAME = "smart-collection-periodic-refresh"
    private const val PREFERENCES_NAME = "smart_collection_refresh"
    private const val KEY_PENDING = "pending_refresh"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SmartFolderRefreshWorker>(
            REFRESH_INTERVAL_HOURS,
            TimeUnit.HOURS,
        ).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun markPending(context: Context) {
        preferences(context).edit().putBoolean(KEY_PENDING, true).apply()
    }

    fun hasPending(context: Context): Boolean =
        preferences(context).getBoolean(KEY_PENDING, false)

    fun clearPending(context: Context) {
        preferences(context).edit().remove(KEY_PENDING).apply()
    }

    /**
     * Called after Launcher has completed its initial model bind. Keep the marker until the model
     * task succeeds, so a dropped task or process death cannot silently lose the refresh.
     */
    fun enqueuePending(context: Context) {
        if (!hasPending(context)) return
        val appContext = context.applicationContext
        val model = LauncherAppState.getInstance(appContext).model
        if (!model.isModelLoaded()) return

        model.enqueueModelUpdateTask { taskController, dataModel, _ ->
            if (!hasPending(appContext)) return@enqueueModelUpdateTask
            try {
                SmartFolderFiller.refreshSmartCollections(
                    appContext,
                    dataModel,
                    taskController.getModelWriter(),
                )
                clearPending(appContext)
            } catch (error: Exception) {
                Log.e(TAG, "Deferred smart collection refresh failed; marker retained", error)
            }
        }
    }

    internal fun shouldDeferRefresh(modelLoaded: Boolean): Boolean = !modelLoaded

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private const val TAG = "SmartFolderRefresh"
}
