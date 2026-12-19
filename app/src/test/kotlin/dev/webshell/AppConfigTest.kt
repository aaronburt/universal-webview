package dev.webshell

import dev.webshell.config.AppConfig
import dev.webshell.config.CustomHeaderEntry
import dev.webshell.config.DistributionConfig
import dev.webshell.config.DistributionProfile
import dev.webshell.config.EndpointConfig
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.HeadersConfig
import dev.webshell.config.InstanceProfile
import dev.webshell.ui.ShellUiState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `storeStrict never enables LAN cleartext even if flag is true`() {
        val cfg = DistributionConfig(
            profile = DistributionProfile.storeStrict,
            allowUserLanCleartext = true
        )
        assertFalse(cfg.effectiveAllowLanCleartext)
    }

    @Test
    fun `selfHostedFlexible enables LAN cleartext only when opted in`() {
        val optedIn = DistributionConfig(
            profile = DistributionProfile.selfHostedFlexible,
            allowUserLanCleartext = true
        )
        val optedOut = DistributionConfig(
            profile = DistributionProfile.selfHostedFlexible,
            allowUserLanCleartext = false
        )
        assertTrue(optedIn.effectiveAllowLanCleartext)
        assertFalse(optedOut.effectiveAllowLanCleartext)
    }

    @Test
    fun `locked hidden policy ignores user headers and returns build defaults`() {
        val buildDefaultHeader = CustomHeaderEntry("X-Shell", "locked", setOf("https://example.com"))
        val userHeader = CustomHeaderEntry("X-Evil", "override", setOf("https://example.com"))
        val cfg = AppConfig(
            endpoint = EndpointConfig(policy = FeaturePolicy.LOCKED_HIDDEN, defaultUrl = "https://example.com"),
            headers = HeadersConfig(policy = FeaturePolicy.LOCKED_HIDDEN, defaults = listOf(buildDefaultHeader))
        )
        val state = ShellUiState()
        val resolved = state.resolveActiveInstance(cfg)!!
        assertEquals("https://example.com", resolved.baseUrl)
        assertEquals(listOf(buildDefaultHeader), state.effectiveHeaders(cfg, InstanceProfile("x", "x", "https://example.com", customHeaders = listOf(userHeader))))
    }

    @Test
    fun `disabled headers policy emits empty list`() {
        val cfg = AppConfig(
            headers = HeadersConfig(
                policy = FeaturePolicy.DISABLED,
                defaults = listOf(CustomHeaderEntry("X-Shell", "value"))
            )
        )
        val state = ShellUiState()
        val result = state.effectiveHeaders(cfg, InstanceProfile("1", "Test", "https://example.com"))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `deserializes minimal json with safe defaults`() {
        val parsed = json.decodeFromString(AppConfig.serializer(), """{"schemaVersion":1}""")
        assertEquals(DistributionProfile.storeStrict, parsed.distribution.profile)
        assertFalse(parsed.distribution.effectiveAllowLanCleartext)
        assertTrue(parsed.headers.originScopedOnly)
    }
}
