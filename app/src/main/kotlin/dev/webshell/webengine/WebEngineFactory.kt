package dev.webshell.webengine

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import dev.webshell.BuildConfig
import dev.webshell.config.AppConfig
import dev.webshell.config.UrlValidator

object WebEngineFactory {

    @androidx.annotation.OptIn(Profile.ExperimentalPreconnect::class)
    fun warmup(context: Context, config: AppConfig, preconnectUrl: String?) {
        runCatching {
            if (BuildConfig.DEBUG) {
                WebView.setWebContentsDebuggingEnabled(true)
            }
            if (preconnectUrl != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val origin = UrlValidator.toHttpsOriginRule(preconnectUrl) ?: return
                val profile = ProfileStore.getInstance().getOrCreateProfile(Profile.DEFAULT_PROFILE_NAME)
                if (WebViewFeature.isFeatureSupported(WebViewFeature.PRECONNECT)) {
                    runCatching { profile.preconnect(origin) }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun createConfiguredWebView(
        context: Context,
        config: AppConfig,
        webViewClient: ShellWebViewClient,
        chromeClient: ShellChromeClient
    ): WebView = WebView(context).apply {
        // Give the WebView explicit layout params. Without them the view is
        // measured as if it were wrap_content, and Android's WebView then gives
        // the page a zero-height initial containing block: `height: 100%` and
        // `100vh` resolve to 0 even though `window.innerHeight` is correct, so
        // full-height web apps collapse (a bottom-pinned composer ends up at
        // the top of the screen).
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = false

        settings.apply {
            javaScriptEnabled = config.features.javaScriptEnabled
            domStorageEnabled = config.features.domStorageEnabled

            // Security hardening
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)

            // Responsive modern rendering
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            javaScriptCanOpenWindowsAutomatically = false

            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, true)
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                WebSettingsCompat.setSafeBrowsingEnabled(this, true)
            }
            if (!config.performance.downloadFavicons &&
                WebViewFeature.isFeatureSupported(WebViewFeature.DOWNLOAD_FAVICONS_ENABLED)
            ) {
                runCatching { WebSettingsCompat.setDownloadFaviconsEnabled(this, false) }
            }
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

        this.webViewClient = webViewClient
        this.webChromeClient = chromeClient
    }
}
