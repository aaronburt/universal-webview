package dev.webshell.webengine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.webkit.ClientCertRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.browser.customtabs.CustomTabsIntent
import dev.webshell.config.AppConfig
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.MtlsSource
import dev.webshell.config.UrlValidator
import dev.webshell.mtls.MtlsManager
import dev.webshell.mtls.UnlockedClientIdentity
import kotlinx.coroutines.CoroutineScope

sealed interface WebShellError {
    data class Offline(val description: String) : WebShellError
    data class TlsBlocked(val host: String, val detail: String) : WebShellError
    data object RendererGone : WebShellError
}

class ShellWebViewClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val config: AppConfig,
    private val mtlsManager: MtlsManager,
    private val activeInstanceHost: () -> String?,
    private val activeMtlsSource: () -> MtlsSource,
    private val onPageUrlChanged: (String) -> Unit,
    private val onCanGoBackChanged: (Boolean) -> Unit,
    private val onError: (WebShellError?) -> Unit,
    private val onMtlsPromptNeeded: (host: String, onResolved: (UnlockedClientIdentity?) -> Unit) -> Unit
) : WebViewClient() {

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false

        if (scheme != "https" && scheme != "http") {
            return openExternalIntent(uri)
        }

        val host = uri.host?.lowercase() ?: return false

        // External OAuth / SSO bounce to Chrome Custom Tabs (avoids WebView OAuth block)
        if (config.endpoint.externalAuthHosts.any { host == it.lowercase() || host.endsWith(".${it.lowercase()}") }) {
            return openCustomTab(uri)
        }

        val allowedHost = activeInstanceHost()?.lowercase()
        if (allowedHost != null && host != allowedHost && !host.endsWith(".$allowedHost")) {
            // Keep same-origin traffic in WebView; open external third-party links in Custom Tabs
            return openCustomTab(uri)
        }

        return false
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (!url.isNullOrBlank()) {
            onPageUrlChanged(url)
        }
        onCanGoBackChanged(view.canGoBack())
    }

    override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        if (!url.isNullOrBlank()) {
            onPageUrlChanged(url)
        }
        onCanGoBackChanged(view.canGoBack())
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError
    ) {
        super.onReceivedError(view, request, error)
        if (request.isForMainFrame) {
            onError(WebShellError.Offline(error.description?.toString() ?: "Unable to reach server."))
        }
    }

    override fun onReceivedSslError(
        view: WebView,
        handler: SslErrorHandler,
        error: SslError
    ) {
        // Strict fail-closed TLS policy: NEVER call handler.proceed()!
        handler.cancel()
        val host = error.url?.let { UrlValidator.extractHost(it) } ?: "server"
        val detail = when (error.primaryError) {
            SslError.SSL_EXPIRED -> "Server certificate has expired."
            SslError.SSL_IDMISMATCH -> "Hostname does not match the server certificate."
            SslError.SSL_NOTYETVALID -> "Server certificate is not yet valid."
            SslError.SSL_UNTRUSTED -> "Certificate issuer is not trusted on this device."
            else -> "TLS certificate verification failed (code ${error.primaryError})."
        }
        onError(WebShellError.TlsBlocked(host = host, detail = detail))
    }

    override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) {
        if (config.mtls.policy == FeaturePolicy.DISABLED) {
            request.ignore()
            return
        }
        mtlsManager.handleWebViewClientCertRequest(
            scope = scope,
            request = request,
            configuredSource = activeMtlsSource(),
            onPromptUser = onMtlsPromptNeeded
        )
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onError(WebShellError.RendererGone)
        return true // Keep the native app alive and let UI tear down + recreate WebView
    }

    private fun openCustomTab(uri: Uri): Boolean = runCatching {
        CustomTabsIntent.Builder().build().launchUrl(context, uri)
        true
    }.getOrElse { openExternalIntent(uri) }

    private fun openExternalIntent(uri: Uri): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(true)
}
