package app.lawnchair.web

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WebUrlPolicyTest {
    @Test
    fun acceptsHttpsSitesAndPorts() {
        assertTrue(WebUrlPolicy.isAllowedUrl("https://example.com"))
        assertTrue(WebUrlPolicy.isAllowedUrl("https://example.com:8443/app"))
    }

    @Test
    fun rejectsCleartextMalformedAndCredentialUrls() {
        assertFalse(WebUrlPolicy.isAllowedUrl("http://example.com"))
        assertFalse(WebUrlPolicy.isAllowedUrl("javascript:alert(1)"))
        assertFalse(WebUrlPolicy.isAllowedUrl("https://user:pass@example.com"))
        assertFalse(WebUrlPolicy.isAllowedUrl("not a URL"))
    }

    @Test
    fun rejectsLoopbackAndLinkLocalHosts() {
        assertFalse(WebUrlPolicy.isAllowedUrl("https://localhost"))
        assertFalse(WebUrlPolicy.isAllowedUrl("https://sub.localhost"))
        assertFalse(WebUrlPolicy.isAllowedUrl("https://127.0.0.1"))
        assertFalse(WebUrlPolicy.isAllowedUrl("https://169.254.169.254"))
        assertFalse(WebUrlPolicy.isAllowedUrl("https://[::1]"))
    }

    @Test
    fun typedAddressWithoutASchemeIsHttps() {
        assertEquals("https://example.com/a", WebUrlPolicy.withDefaultScheme(" example.com/a "))
        assertEquals("http://example.com", WebUrlPolicy.withDefaultScheme("http://example.com"))
        assertEquals("", WebUrlPolicy.withDefaultScheme("  "))
        assertFalse(WebUrlPolicy.isAllowedUrl(WebUrlPolicy.withDefaultScheme("javascript:alert(1)")))
    }

    // The address box was under the status bar and couldn't be tapped.
    @Test
    fun webScreensPadForSystemBarsWithoutAccumulating() {
        val view = View(ApplicationProvider.getApplicationContext()).apply { setPadding(1, 2, 3, 4) }
        view.padForSystemBars()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 60, 0, 40))
            .build()

        repeat(2) { ViewCompat.dispatchApplyWindowInsets(view, insets) }

        assertEquals(62, view.paddingTop)
        assertEquals(44, view.paddingBottom)
        assertEquals(1, view.paddingLeft)
    }

    @Test
    fun selectorIsolationDoesNotRunForFullPage() {
        assertTrue(WebUrlPolicy.isolationScript(emptyList()).isBlank())
    }

    @Test
    fun selectorIsolationEncodesUserProvidedSelectorsAsJson() {
        val script = WebUrlPolicy.isolationScript(listOf("main", "article"))
        assertTrue(script.contains("""var selectors = ["main","article"];"""))
    }
}
