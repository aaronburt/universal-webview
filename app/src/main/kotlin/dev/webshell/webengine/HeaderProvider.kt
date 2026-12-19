package dev.webshell.webengine

import androidx.annotation.UiThread
import androidx.webkit.CustomHeader
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import dev.webshell.config.CustomHeaderEntry
import dev.webshell.config.UrlValidator

sealed interface HeaderApplyResult {
    data class Applied(val count: Int) : HeaderApplyResult
    data object UnsupportedWebView : HeaderApplyResult
    data object Skipped : HeaderApplyResult
}

/**
 * Abstraction layer for applying custom HTTP headers to WebView requests.
 * Currently backed by stable androidx.webkit:1.18.0 Profile.addCustomHeader(),
 * making a future swap to addHeaderInterceptor (1.19.0+) a single-file change.
 */
interface HeaderProvider {
    @UiThread
    fun applyHeaders(
        headers: List<CustomHeaderEntry>,
        instanceBaseUrl: String,
        originScopedOnly: Boolean
    ): HeaderApplyResult

    @UiThread
    fun clearHeaders(names: Collection<String>)
}

class ProfileHeaderProvider : HeaderProvider {

    private val appliedNames = mutableSetOf<String>()

    @UiThread
    override fun applyHeaders(
        headers: List<CustomHeaderEntry>,
        instanceBaseUrl: String,
        originScopedOnly: Boolean
    ): HeaderApplyResult {
        val supported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.CUSTOM_REQUEST_HEADERS)
        if (!supported) {
            return HeaderApplyResult.UnsupportedWebView
        }

        val profile = ProfileStore.getInstance()
            .getOrCreateProfile(Profile.DEFAULT_PROFILE_NAME)

        // Always clear prior header names before re-adding to avoid comma-concatenated duplicates
        val namesToClear = appliedNames.toSet() + headers.map { it.name.trim() }.filter { it.isNotEmpty() }
        namesToClear.forEach { name ->
            runCatching { profile.clearCustomHeader(name) }
        }
        appliedNames.clear()

        if (headers.isEmpty()) return HeaderApplyResult.Applied(0)

        val defaultOrigin = UrlValidator.toHttpsOriginRule(instanceBaseUrl)
        var appliedCount = 0

        headers.forEach { entry ->
            val name = entry.name.trim()
            if (name.isEmpty()) return@forEach

            val origins = if (entry.originRules.isNotEmpty()) {
                entry.originRules.mapNotNull { UrlValidator.toHttpsOriginRule(it) }.toSet()
            } else if (defaultOrigin != null) {
                setOf(defaultOrigin)
            } else {
                emptySet()
            }

            if (originScopedOnly && origins.isEmpty()) return@forEach

            if (origins.isNotEmpty()) {
                profile.addCustomHeader(CustomHeader(name, entry.value, origins))
                appliedNames += name
                appliedCount++
            }
        }
        return HeaderApplyResult.Applied(appliedCount)
    }

    @UiThread
    override fun clearHeaders(names: Collection<String>) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.CUSTOM_REQUEST_HEADERS)
        ) return
        val profile = ProfileStore.getInstance()
            .getOrCreateProfile(Profile.DEFAULT_PROFILE_NAME)
        (names + appliedNames).distinct().forEach { name ->
            runCatching { profile.clearCustomHeader(name) }
        }
        appliedNames.clear()
    }
}
