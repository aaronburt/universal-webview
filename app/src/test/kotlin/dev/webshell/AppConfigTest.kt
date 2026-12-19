package dev.webshell

import dev.webshell.config.AppConfig
import dev.webshell.config.CustomHeaderEntry
import dev.webshell.config.DistributionConfig
import dev.webshell.config.DistributionProfile
import dev.webshell.config.EndpointConfig
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.HeadersConfig
import dev.webshell.config.InstanceProfile
import dev.webshell.config.UrlValidator
import dev.webshell.ui.ShellUiState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppConfigTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val hexColorRegex = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")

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
        val state = ShellUiState(
            vault = dev.webshell.config.VaultState(
                activeInstanceId = "u1",
                instances = listOf(InstanceProfile("u1", "Evil", "https://attacker.invalid", customHeaders = listOf(userHeader)))
            )
        )
        val resolved = state.resolveActiveInstance(cfg)!!
        assertEquals("https://example.com", resolved.baseUrl)
        assertEquals(listOf(buildDefaultHeader), state.effectiveHeaders(cfg, InstanceProfile("x", "x", "https://example.com", customHeaders = listOf(userHeader))))
    }

    @Test
    fun `read only headers policy enforces build defaults`() {
        val buildDefaultHeader = CustomHeaderEntry("X-Shell", "ro", setOf("https://example.com"))
        val cfg = AppConfig(
            headers = HeadersConfig(policy = FeaturePolicy.READ_ONLY, defaults = listOf(buildDefaultHeader))
        )
        val state = ShellUiState()
        val result = state.effectiveHeaders(
            cfg,
            InstanceProfile("1", "Test", "https://example.com", customHeaders = listOf(CustomHeaderEntry("X-User", "bad")))
        )
        assertEquals(listOf(buildDefaultHeader), result)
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
        assertTrue(parsed.features.javaScriptEnabled)
        assertTrue(parsed.features.domStorageEnabled)
    }

    @Test
    fun `every app-config json under apps directory is valid and unique`() {
        val appsDir = File("../apps").takeIf { it.isDirectory } ?: File("apps")
        assertTrue("Expected apps/ directory at ${appsDir.absolutePath}", appsDir.isDirectory)

        val configs = appsDir.listFiles()
            ?.filter { it.isDirectory && File(it, "app-config.json").isFile }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("Expected at least one app-config.json under apps/", configs.isNotEmpty())

        val seenAppIds = mutableSetOf<String>()
        configs.forEach { dir ->
            val raw = File(dir, "app-config.json").readText(Charsets.UTF_8)
            val cfg = json.decodeFromString(AppConfig.serializer(), raw)
            assertEquals("schemaVersion in ${dir.name}", 1, cfg.schemaVersion)
            assertTrue("appId must be non-blank in ${dir.name}", cfg.identity.appId.isNotBlank())
            assertTrue("appId should be reverse-DNS in ${dir.name}", cfg.identity.appId.contains('.'))
            assertTrue("appName must be non-blank in ${dir.name}", cfg.identity.appName.isNotBlank())
            assertTrue("versionCode >= 1 in ${dir.name}", cfg.identity.versionCode >= 1)
            assertTrue("primaryColor invalid in ${dir.name}", hexColorRegex.matches(cfg.identity.primaryColor))
            assertTrue("surfaceLight invalid in ${dir.name}", hexColorRegex.matches(cfg.identity.surfaceLight))
            assertTrue("surfaceDark invalid in ${dir.name}", hexColorRegex.matches(cfg.identity.surfaceDark))
            assertTrue("originScopedOnly must stay true in ${dir.name}", cfg.headers.originScopedOnly)

            if (cfg.endpoint.policy == FeaturePolicy.LOCKED_HIDDEN) {
                val validated = UrlValidator.isValidEndpoint(
                    cfg.endpoint.defaultUrl,
                    cfg.distribution.effectiveAllowLanCleartext
                )
                assertTrue(
                    "LOCKED_HIDDEN flavor ${dir.name} must have valid defaultUrl, got: ${cfg.endpoint.defaultUrl}",
                    validated is UrlValidator.ValidationResult.Valid
                )
            }

            if (!dir.name.startsWith("_")) {
                assertTrue(
                    "Duplicate appId '${cfg.identity.appId}' found in ${dir.name}",
                    seenAppIds.add(cfg.identity.appId)
                )
            }
        }
    }
}
