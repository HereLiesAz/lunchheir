package app.lawnchair.web

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.android.launcher3.R
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONTokener

/** Configure a website/PWA widget and optionally select page elements by tapping them. */
class WebWidgetConfigActivity : ComponentActivity() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var urlInput: EditText
    private lateinit var titleInput: EditText
    private lateinit var webView: WebView
    private var pageLoaded = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        if (provider != android.content.ComponentName(this, WebWidgetProvider::class.java)) {
            finish()
            return
        }

        val existing = WebWidgetStore.get(this, widgetId)
        urlInput = EditText(this).apply {
            hint = "https://example.com"
            setSingleLine(true)
            setText(existing?.url.orEmpty())
        }
        titleInput = EditText(this).apply {
            hint = "Widget title"
            setSingleLine(true)
            setText(existing?.title.orEmpty())
        }
        webView = WebView(this).apply {
            configureWebSettings()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (request.isForMainFrame && !WebUrlPolicy.isSafeResolvedUrl(request.url.toString())) {
                        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                    return null
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !WebUrlPolicy.isAllowedUrl(request.url.toString())

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (url != null && !WebUrlPolicy.isAllowedUrl(url)) view.stopLoading()
                    pageLoaded = false
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    pageLoaded = true
                    view.evaluateJavascript(WebUrlPolicy.selectionScript(), null)
                    if (titleInput.text.isNullOrBlank()) titleInput.setText(view.title.orEmpty())
                }
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 12)
            padForSystemBars()
        }
        root.addView(
            TextView(this).apply {
                setText(R.string.web_widget_help)
                textSize = 13f
            },
        )
        root.addView(
            urlInput,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            titleInput,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(
            Button(this).apply {
                text = "Load"
                setOnClickListener { loadPage(urlInput.text.toString()) }
            },
        )
        controls.addView(
            Button(this).apply {
                text = "Use PWA URL"
                setOnClickListener { usePwaStartUrl() }
            },
        )
        controls.addView(
            Button(this).apply {
                text = "Save"
                setOnClickListener { save() }
            },
        )
        root.addView(controls)
        root.addView(
            webView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        setContentView(root)

        if (!existing?.url.isNullOrBlank()) loadPage(existing!!.url)
    }

    private fun loadPage(value: String) {
        val url = WebUrlPolicy.withDefaultScheme(value)
        urlInput.setText(url)
        if (!WebUrlPolicy.isAllowedUrl(url)) {
            toast("Enter an HTTPS address on a public or private network host")
            return
        }
        lifecycleScope.launch {
            val safe = withContext(Dispatchers.IO) { WebUrlPolicy.isSafeResolvedUrl(url) }
            if (safe && !isFinishing) {
                pageLoaded = false
                webView.loadUrl(url)
            } else {
                toast("This website address is not allowed")
            }
        }
    }

    private fun usePwaStartUrl() {
        if (!pageLoaded) {
            toast("Load the website first")
            return
        }
        webView.evaluateJavascript(
            """
            (function() {
              var link = document.querySelector('link[rel~="manifest"]');
              if (!link) return false;
              fetch(link.href).then(function(response) { return response.json(); })
                .then(function(manifest) {
                  var start = new URL(manifest.start_url || '.', link.href).href;
                  document.documentElement.setAttribute('data-lh-pwa-start', start);
                }).catch(function() {});
              return true;
            })();
            """.trimIndent(),
        ) { result ->
            val found = result == "true"
            if (!found) {
                toast("No readable PWA manifest was found")
                return@evaluateJavascript
            }
            pollPwaStartUrl(0)
        }
    }

    private fun pollPwaStartUrl(attempt: Int) {
        webView.evaluateJavascript(
            "document.documentElement.getAttribute('data-lh-pwa-start')",
        ) { result ->
            val value = runCatching { JSONTokener(result).nextValue() as? String }.getOrNull()
            if (!value.isNullOrBlank()) {
                urlInput.setText(value)
                loadPage(value)
            } else if (attempt < 8) {
                mainHandler.postDelayed({ pollPwaStartUrl(attempt + 1) }, 500)
            } else {
                toast("The PWA manifest did not provide a usable start URL")
            }
        }
    }

    private fun save() {
        val url = WebUrlPolicy.withDefaultScheme(urlInput.text.toString())
        if (!WebUrlPolicy.isAllowedUrl(url)) {
            toast("Only HTTPS website addresses are supported")
            return
        }
        lifecycleScope.launch {
            val safe = withContext(Dispatchers.IO) { WebUrlPolicy.isSafeResolvedUrl(url) }
            if (!safe || isFinishing) {
                toast("This website address is not allowed")
                return@launch
            }
            val selectors = if (pageLoaded) readSelectedSelectors() else emptyList()
            val title = titleInput.text.toString().trim().ifBlank {
                runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
            }
            WebWidgetStore.save(this@WebWidgetConfigActivity, widgetId, WebWidgetConfig(url, title, selectors))
            WebWidgetProvider.update(
                this@WebWidgetConfigActivity,
                AppWidgetManager.getInstance(this@WebWidgetConfigActivity),
                widgetId,
            )
            WebSnapshotWorker.renderNow(this@WebWidgetConfigActivity)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }
    }

    private suspend fun readSelectedSelectors(): List<String> = kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        webView.evaluateJavascript("JSON.stringify(window.__lunchHeirSelected || [])") { result ->
            val raw = runCatching { JSONTokener(result).nextValue() as? String }.getOrNull()
            val selectors = runCatching { JSONArray(raw.orEmpty()) }.getOrNull()
            if (continuation.isActive) {
                continuation.resume(
                    buildList {
                        if (selectors != null) {
                            for (index in 0 until selectors.length()) {
                                selectors.optString(index).takeIf(String::isNotBlank)?.let(::add)
                            }
                        }
                    }.distinct(),
                )
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }
}
