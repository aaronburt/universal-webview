package dev.webshell

import dev.webshell.config.UrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `preserves path query and non-default port on valid https url`() {
        val result = UrlValidator.isValidEndpoint("  https://app.example.com:8443/ui?tab=1  ", allowLanCleartext = false)
        assertEquals("https://app.example.com:8443/ui?tab=1", (result as UrlValidator.ValidationResult.Valid).normalized)
    }

    @Test
    fun `rejects empty blank malformed and unsafe schemes`() {
        listOf(
            "",
            "   ",
            "not a url",
            "example.com",
            "https://",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://settings/system",
            "ftp://example.com/file"
        ).forEach { bad ->
            assertTrue("Expected invalid for '$bad'", UrlValidator.isValidEndpoint(bad, allowLanCleartext = true) is UrlValidator.ValidationResult.Invalid)
        }
    }

    @Test
    fun `rejects http when cleartext disabled`() {
        val result = UrlValidator.isValidEndpoint("http://192.168.1.10:8123", allowLanCleartext = false)
        assertTrue(result is UrlValidator.ValidationResult.Invalid)
    }

    @Test
    fun `allows private LAN loopback internal and Tailscale http when cleartext enabled`() {
        listOf(
            "http://localhost:8080",
            "http://127.0.0.1:3000",
            "http://10.0.0.5:8123",
            "http://172.16.0.1:8080",
            "http://172.31.255.10:9000",
            "http://192.168.1.25:8080",
            "http://100.64.0.1:3000",
            "http://100.127.255.254:3000",
            "http://mybox.ts.net:8000",
            "http://home.local:8123",
            "http://svc.internal:80",
            "http://nas.home.arpa:5000"
        ).forEach { ok ->
            assertTrue("Expected valid for '$ok'", UrlValidator.isValidEndpoint(ok, true) is UrlValidator.ValidationResult.Valid)
        }
    }

    @Test
    fun `enforces RFC1918 and Tailscale CGNAT boundaries strictly`() {
        assertFalse(UrlValidator.isLocalOrPrivateHost("172.15.255.255"))
        assertFalse(UrlValidator.isLocalOrPrivateHost("172.32.0.1"))
        assertFalse(UrlValidator.isLocalOrPrivateHost("100.63.255.255"))
        assertFalse(UrlValidator.isLocalOrPrivateHost("100.128.0.1"))
        assertFalse(UrlValidator.isLocalOrPrivateHost("example.com"))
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
        assertNull(UrlValidator.toHttpsOriginRule("not-a-url"))
    }

    @Test
    fun `extractHost returns host or original string on malformed input`() {
        assertEquals("app.example.com", UrlValidator.extractHost("https://app.example.com:8443/foo"))
        assertEquals("not-a-url", UrlValidator.extractHost("not-a-url"))
    }
}
