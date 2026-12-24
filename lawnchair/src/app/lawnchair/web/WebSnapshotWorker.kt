package app.lawnchair.web

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Renders periodic home/collection previews; the live page is opened in WebContentActivity. */
class WebSnapshotWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, WebWidgetProvider::class.java))
        WebSnapshotStore.retain(applicationContext, ids.toSet())
        var failed = false
        for (widgetId in ids) {
            val config = WebWidgetStore.get(applicationContext, widgetId) ?: continue
            try {
                val safe = withContext(Dispatchers.IO) {
                    WebUrlPolicy.isSafeResolvedUrl(config.url)
                }
                if (!safe) {
                    Log.w(TAG, "Skipping blocked web widget $widgetId")
                    continue
                }
                val bitmap = render(applicationContext, config)
                try {
                    WebSnapshotStore.save(applicationContext, widgetId, bitmap)
                } finally {
                    bitmap.recycle()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Could not refresh web widget $widgetId", error)
                failed = true
            }
        }
        WebWidgetProvider.updateAll(applicationContext)
        return if (failed) Result.retry() else Result.success()
    }

    companion object {
        private const val TAG = "WebSnapshotWorker"
        private const val PERIODIC_WORK = "lunchheir-web-widget-snapshots"
        private const val IMMEDIATE_WORK = "lunchheir-web-widget-snapshots-now"
        private const val SIZE = 400
        private const val LOAD_TIMEOUT_MS = 30_000L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WebSnapshotWorker>(60, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun renderNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<WebSnapshotWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        @SuppressLint("SetJavaScriptEnabled")
        private suspend fun render(context: Context, config: WebWidgetConfig): Bitmap =
            withContext(Dispatchers.Main.immediate) {
                val view = WebView(context)
                try {
                    view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    view.settings.javaScriptEnabled = true
                    view.settings.domStorageEnabled = true
                    view.settings.allowFileAccess = false
                    view.settings.allowContentAccess = false
                    view.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    view.settings.javaScriptCanOpenWindowsAutomatically = false
                    view.settings.setSupportMultipleWindows(false)
                    view.settings.safeBrowsingEnabled = true

                    val loaded = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
                        suspendCancellableCoroutine<Unit> { continuation ->
                            view.webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                    if (request.isForMainFrame && !WebUrlPolicy.isSafeResolvedUrl(request.url.toString())) {
                                        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                                    }
                                    return null
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean = !WebUrlPolicy.isAllowedUrl(request.url.toString())

                                override fun onPageStarted(
                                    view: WebView,
                                    url: String?,
                                    favicon: android.graphics.Bitmap?,
                                ) {
                                    if (url != null && !WebUrlPolicy.isAllowedUrl(url)) {
                                        view.stopLoading()
                                        if (continuation.isActive) {
                                            continuation.resumeWithException(IOException("Blocked web navigation"))
                                        }
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: android.webkit.WebResourceError,
                                ) {
                                    if (request.isForMainFrame && continuation.isActive) {
                                        continuation.resumeWithException(IOException(error.description.toString()))
                                    }
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    if (!continuation.isActive) return
                                    val script = WebUrlPolicy.isolationScript(config.selectors)
                                    if (script.isBlank()) {
                                        continuation.resume(Unit)
                                    } else {
                                        view.evaluateJavascript(script) {
                                            if (continuation.isActive) continuation.resume(Unit)
                                        }
                                    }
                                }
                            }
                            continuation.invokeOnCancellation { view.stopLoading() }
                            view.layout(0, 0, SIZE, SIZE)
                            view.loadUrl(config.url)
                        }
                        delay(800)
                        true
                    }
                    check(loaded == true) { "Web page load timed out" }

                    view.measure(
                        View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY),
                    )
                    view.layout(0, 0, SIZE, SIZE)
                    Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
                        view.draw(Canvas(it))
                    }
                } finally {
                    view.stopLoading()
                    view.destroy()
                }
            }
    }
}
