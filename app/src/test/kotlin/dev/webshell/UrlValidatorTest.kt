package dev.webshell

import dev.webshell.config.UrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlValidatorTest {

    @Test
    fun `accepts valid https endpoint and normalizes trailing slash`() {
        val result = UrlValidator.isValidEndpoint("https://example.com", allowLanCleartext = false)
        assertTrue(result is UrlValidator.ValidationResult.Valid)
        assertEquals("https://example.com/", (result as UrlValidator.ValidationResult.Valid).normalized)
    }

    @Test
    fun `rejects http when cleartext disabled`() {
        val result = UrlValidator.isValidEndpoint("http://192.168.1.10:8123", allowLanCleartext = false)
        assertTrue(result is UrlValidator.ValidationResult.Invalid)
    }

    @Test
    fun `allows private LAN and Tailscale http when cleartext enabled`() {
        assertTrue(UrlValidator.isValidEndpoint("http://192.168.1.25:8080", true) is UrlValidator.ValidationResult.Valid)
        assertTrue(UrlValidator.isValidEndpoint("http://100.80.12.34:3000", true) is UrlValidator.ValidationResult.Valid)
        assertTrue(UrlValidator.isValidEndpoint("http://mybox.ts.net:8000", true) is UrlValidator.ValidationResult.Valid)
        assertTrue(UrlValidator.isValidEndpoint("http://home.local:8123", true) is UrlValidator.ValidationResult.Valid)
    }

    @Test
    fun `rejects public http even when LAN cleartext enabled`() {
        val result = UrlValidator.isValidEndpoint("http://example.com", allowLanCleartext = true)
        assertTrue(result is UrlValidator.ValidationResult.Invalid)
    }

    @Test
    fun `origin rule only allows https and preserves non-default port`() {
        assertEquals("https://example.com", UrlValidator.toHttpsOriginRule("https://example.com/app/dashboard"))
        assertEquals("https://example.com:8443", UrlValidator.toHttpsOriginRule("https://example.com:8443/api"))
        assertEquals("https://example.com", UrlValidator.toHttpsOriginRule("https://example.com:443/path"))
        assertNull(UrlValidator.toHttpsOriginRule("http://192.168.1.10:8080"))
    }
}
