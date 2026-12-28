package app.lawnchair.web

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Full-screen live rendering for a website/PWA widget. No JavaScript bridge is exposed. */
class WebContentActivity : ComponentActivity() {
    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val selectors = intent.getStringArrayListExtra(EXTRA_SELECTORS).orEmpty()
        if (!WebUrlPolicy.isAllowedUrl(url)) {
            finish()
            return
        }
        setTitle(title)
        val view = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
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
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    val script = WebUrlPolicy.isolationScript(selectors)
                    if (script.isNotEmpty()) view.evaluateJavascript(script, null)
                }
            }
        }
        webView = view
        setContentView(
            FrameLayout(this).apply {
                padForSystemBars()
                addView(view)
            },
        )
        lifecycleScope.launch {
            val safe = withContext(Dispatchers.IO) { WebUrlPolicy.isSafeResolvedUrl(url) }
            if (safe && !isFinishing) {
                view.loadUrl(url)
            } else {
                Toast.makeText(this@WebContentActivity, "This website address is not allowed", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onDestroy() {
        webView?.let {
            it.stopLoading()
            it.destroy()
        }
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "app.lawnchair.web.URL"
        const val EXTRA_TITLE = "app.lawnchair.web.TITLE"
        const val EXTRA_SELECTORS = "app.lawnchair.web.SELECTORS"
    }
}
