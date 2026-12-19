package dev.webshell.config

import java.net.URI

/**
 * Pure URL & origin validation helpers shared across config parsing,
 * HeaderProvider, Onboarding, and unit tests.
 */
object UrlValidator {

    private val RFC1918_OR_LOCAL = listOf(
        Regex("^127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"),
        Regex("^10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"),
        Regex("^192\\.168\\.\\d{1,3}\\.\\d{1,3}$"),
        Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.\\d{1,3}\\.\\d{1,3}$"),
        Regex("^100\\.(6[4-9]|[7-9]\\d|1[0-1]\\d|12[0-7])\\.\\d{1,3}\\.\\d{1,3}$") // Tailscale CGNAT
    )

    fun isValidEndpoint(raw: String, allowLanCleartext: Boolean): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ValidationResult.Invalid("Enter a server URL.")

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return ValidationResult.Invalid("URL syntax is invalid.")
        val scheme = uri.scheme?.lowercase()
            ?: return ValidationResult.Invalid("URL must include https://")
        val host = uri.host?.lowercase()
            ?: return ValidationResult.Invalid("URL must include a hostname or IP address.")

        return when (scheme) {
            "https" -> ValidationResult.Valid(normalizedUrl(uri))
            "http" -> {
                if (!allowLanCleartext) {
                    ValidationResult.Invalid("Only HTTPS is allowed in this build profile.")
                } else if (isLocalOrPrivateHost(host)) {
                    ValidationResult.Valid(normalizedUrl(uri))
                } else {
                    ValidationResult.Invalid("Cleartext HTTP is restricted to local/LAN/VPN addresses.")
                }
            }
            else -> ValidationResult.Invalid("Unsupported scheme: $scheme")
        }
    }

    fun isLocalOrPrivateHost(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".internal") || h.endsWith(".home.arpa") || h.endsWith(".ts.net")) {
            return true
        }
        return RFC1918_OR_LOCAL.any { it.matches(h) }
    }

    /**
     * Converts any URL to a strict origin rule compatible with androidx.webkit Profile.addCustomHeader().
     * Only HTTPS origins are allowed for custom headers to protect secrets from cleartext exposure.
     */
    fun toHttpsOriginRule(rawUrl: String): String? {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host ?: return null
        val portPart = if (uri.port != -1 && uri.port != 443) ":${uri.port}" else ""
        return "https://$host$portPart"
    }

    fun extractHost(rawUrl: String): String =
        runCatching { URI(rawUrl.trim()).host ?: rawUrl }.getOrDefault(rawUrl)

    private fun normalizedUrl(uri: URI): String {
        val s = uri.toString()
        return if (uri.path.isNullOrEmpty()) "$s/" else s
    }

    sealed interface ValidationResult {
        data class Valid(val normalized: String) : ValidationResult
        data class Invalid(val reason: String) : ValidationResult
    }
}
