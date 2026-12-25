package app.lawnchair.web

import androidx.test.ext.junit.runners.AndroidJUnit4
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
    fun selectorIsolationDoesNotRunForFullPage() {
        assertTrue(WebUrlPolicy.isolationScript(emptyList()).isBlank())
    }

    @Test
    fun selectorIsolationEncodesUserProvidedSelectorsAsJson() {
        val script = WebUrlPolicy.isolationScript(listOf("main", "article"))
        assertTrue(script.contains("""var selectors = ["main","article"];"""))
    }
}
