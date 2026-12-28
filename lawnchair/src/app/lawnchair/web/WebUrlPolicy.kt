package app.lawnchair.web

import java.net.InetAddress
import java.net.URI
import org.json.JSONArray

/** URL and navigation rules shared by configuration, live rendering, and snapshot rendering. */
object WebUrlPolicy {
    /** A typed address without a scheme means HTTPS. Any other scheme is left to be refused. */
    fun withDefaultScheme(value: String): String {
        val url = value.trim()
        return if (url.isEmpty() || "://" in url) url else "https://$url"
    }

    fun isAllowedUrl(value: String): Boolean = runCatching {
        val uri = URI(value.trim())
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.host.isNullOrBlank() ||
            uri.rawUserInfo != null
        ) {
            return false
        }

        val host = uri.host.trim('[', ']').lowercase().trimEnd('.')
        if (host.isBlank() || host == "localhost" || host.endsWith(".localhost")) return false
        if (isAddressLiteral(host)) isAllowedAddress(InetAddress.getByName(host)) else true
    }.getOrDefault(false)

    /** Resolves DNS away from the main thread and rejects a host if any answer is local-only. */
    fun isSafeResolvedUrl(value: String): Boolean {
        if (!isAllowedUrl(value)) return false
        return runCatching {
            val host = URI(value.trim()).host.trim('[', ']')
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.all(::isAllowedAddress)
        }.getOrDefault(false)
    }

    fun isolationScript(selectors: List<String>): String {
        if (selectors.isEmpty()) return ""
        val encoded = JSONArray(selectors.distinct()).toString()
        return """
            (function() {
              var selectors = $encoded;
              var hits = [];
              selectors.forEach(function(selector) {
                try { document.querySelectorAll(selector).forEach(function(node) { hits.push(node); }); }
                catch (error) { }
              });
              if (!hits.length) return;
              var keep = new Set();
              hits.forEach(function(node) {
                for (var current = node; current; current = current.parentElement) keep.add(current);
              });
              var style = document.createElement('style');
              style.textContent = '[data-lh-web-hidden="1"]{display:none!important}';
              (document.head || document.documentElement).appendChild(style);
              keep.forEach(function(node) {
                if (!node.parentElement) return;
                Array.from(node.parentElement.children).forEach(function(child) {
                  if (!keep.has(child) && child.tagName !== 'STYLE' && child.tagName !== 'SCRIPT') {
                    child.setAttribute('data-lh-web-hidden', '1');
                  }
                });
              });
            })();
        """.trimIndent()
    }

    /** Enables direct, user-driven element selection without exposing a JavaScript bridge. */
    fun selectionScript(): String = """
        (function() {
          if (window.__lunchHeirSelectionInstalled) return;
          window.__lunchHeirSelectionInstalled = true;
          window.__lunchHeirSelected = [];
          var style = document.createElement('style');
          style.textContent = '.__lh_web_selected{outline:3px solid #448aff!important;outline-offset:2px!important;cursor:crosshair!important}';
          (document.head || document.documentElement).appendChild(style);
          function cssEscape(value) {
            return window.CSS && CSS.escape ? CSS.escape(value) : value.replace(/[^a-zA-Z0-9_-]/g, '\\\\$&');
          }
          function selectorFor(element) {
            if (element.id) return '#' + cssEscape(element.id);
            var parts = [];
            var current = element;
            while (current && current.nodeType === 1 && current !== document.body) {
              var part = current.tagName.toLowerCase();
              if (current.classList.length) {
                part += '.' + Array.from(current.classList).slice(0, 2).map(cssEscape).join('.');
              }
              var siblings = Array.from(current.parentElement ? current.parentElement.children : [])
                .filter(function(node) { return node.tagName === current.tagName; });
              if (siblings.length > 1) part += ':nth-of-type(' + (siblings.indexOf(current) + 1) + ')';
              parts.unshift(part);
              current = current.parentElement;
            }
            return parts.join(' > ');
          }
          document.addEventListener('click', function(event) {
            var target = event.target && event.target.nodeType === 1 ? event.target : event.target.parentElement;
            if (!target || target === document.body || target === document.documentElement) return;
            event.preventDefault();
            event.stopPropagation();
            event.stopImmediatePropagation();
            var selector = selectorFor(target);
            var index = window.__lunchHeirSelected.indexOf(selector);
            if (index >= 0) {
              window.__lunchHeirSelected.splice(index, 1);
              target.classList.remove('__lh_web_selected');
            } else {
              window.__lunchHeirSelected.push(selector);
              target.classList.add('__lh_web_selected');
            }
          }, true);
        })();
    """.trimIndent()

    private fun isAddressLiteral(host: String): Boolean = host.contains(':') || host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))

    private fun isAllowedAddress(address: InetAddress): Boolean = !address.isLoopbackAddress &&
        !address.isAnyLocalAddress &&
        !address.isLinkLocalAddress &&
        !address.isMulticastAddress
}
