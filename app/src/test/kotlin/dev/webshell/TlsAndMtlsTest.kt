package dev.webshell

import dev.webshell.config.CustomHeaderEntry
import dev.webshell.config.MtlsSource
import dev.webshell.config.VaultState
import dev.webshell.config.VaultStore
import dev.webshell.mtls.Pkcs12Vault
import dev.webshell.network.ConnectionProbe
import dev.webshell.network.ProbeStatus
import dev.webshell.network.TrustManagerHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.UUID

class TlsAndMtlsTest {

    private lateinit var server: MockWebServer
    private lateinit var rootCa: HeldCertificate
    private lateinit var serverCert: HeldCertificate
    private lateinit var clientCert: HeldCertificate

    @Before
    fun setUp() {
        server = MockWebServer()
        rootCa = HeldCertificate.Builder()
            .certificateAuthority(1)
            .commonName("WebShell Test Root CA")
            .build()
        serverCert = HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .signedBy(rootCa)
            .build()
        clientCert = HeldCertificate.Builder()
            .commonName("mobile-device@test.local")
            .signedBy(rootCa)
            .build()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun buildPkcs12Bytes(
        held: HeldCertificate,
        chain: Array<X509Certificate>,
        password: String,
        includePrivateKey: Boolean = true
    ): ByteArray {
        val ks = KeyStore.getInstance("PKCS12")
        val pwd = password.toCharArray()
        ks.load(null, pwd)
        if (includePrivateKey) {
            ks.setKeyEntry("client", held.keyPair.private, pwd, chain)
        } else {
            ks.setCertificateEntry("cert-only", held.certificate)
        }
        return ByteArrayOutputStream().use { out ->
            ks.store(out, pwd)
            out.toByteArray()
        }
    }

    @Test
    fun `TrustManagerHelper accepts pinned CA and rejects untrusted CA`() {
        val caPem = rootCa.certificatePem().encodeToByteArray()

        val systemOnly = TrustManagerHelper.buildTrustManager(null)
        var rejected = false
        try {
            systemOnly.checkServerTrusted(arrayOf(serverCert.certificate, rootCa.certificate), "RSA")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("System trust must reject self-signed test CA", rejected)

        val pinned = TrustManagerHelper.buildTrustManager(caPem)
        pinned.checkServerTrusted(arrayOf(serverCert.certificate, rootCa.certificate), "RSA")
    }

    @Test
    fun `TrustManagerHelper handles empty pem cleanly`() {
        val tm = TrustManagerHelper.buildTrustManager(ByteArray(0))
        assertTrue(tm.acceptedIssuers.isNotEmpty())
    }

    @Test
    fun `Pkcs12Vault imports unlocks extracts metadata and deletes cleanly`() = runTest {
        val fakeVault = InMemoryVaultStore()
        val p12Vault = Pkcs12Vault(fakeVault)
        val p12Bytes = buildPkcs12Bytes(
            held = clientCert,
            chain = arrayOf(clientCert.certificate, rootCa.certificate),
            password = "correct-password"
        )

        val importResult = p12Vault.importArchive("device.p12", p12Bytes, "correct-password")
        assertTrue(importResult.isSuccess)
        val source = importResult.getOrThrow()
        assertEquals("device.p12", source.displayName)
        assertEquals("mobile-device@test.local", source.commonName)
        assertEquals("WebShell Test Root CA", source.issuer)
        assertNotNull(source.expiresAtEpochMs)
        assertNotNull(source.keyAlgorithm)

        val unlocked = p12Vault.unlockIdentity(source)
        assertNotNull(unlocked)
        assertEquals(2, unlocked!!.certificateChain.size)

        p12Vault.deleteIdentity(source)
        assertNull(p12Vault.unlockIdentity(source))
    }

    @Test
    fun `Pkcs12Vault rejects wrong password empty bytes and cert-only archive`() = runTest {
        val p12Vault = Pkcs12Vault(InMemoryVaultStore())
        val p12Bytes = buildPkcs12Bytes(
            held = clientCert,
            chain = arrayOf(clientCert.certificate, rootCa.certificate),
            password = "secret"
        )
        assertTrue(p12Vault.importArchive("bad.p12", p12Bytes, "wrong").isFailure)
        assertTrue(p12Vault.importArchive("empty.p12", ByteArray(0), "secret").isFailure)

        val certOnly = buildPkcs12Bytes(
            held = clientCert,
            chain = arrayOf(clientCert.certificate),
            password = "secret",
            includePrivateKey = false
        )
        assertTrue(p12Vault.importArchive("certonly.p12", certOnly, "secret").isFailure)
    }

    @Test
    fun `ConnectionProbe rejects untrusted TLS server and succeeds when CA pinned`() = runTest {
        val serverHandshake = HandshakeCertificates.Builder()
            .heldCertificate(serverCert, rootCa.certificate)
            .build()
        server.useHttps(serverHandshake.sslSocketFactory(), false)
        server.start()
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val probe = ConnectionProbe()
        val url = server.url("/secure").toString()

        // Without pinning CA -> must FAIL (never bypass!)
        val untrustedReport = probe.runProbe(url, emptyList(), clientIdentity = null, customCaPem = null)
        assertFalse(untrustedReport.overallSuccess)
        assertTrue(untrustedReport.steps.any { it.status == ProbeStatus.FAIL })

        // With pinned CA -> must PASS
        val trustedReport = probe.runProbe(
            url,
            listOf(CustomHeaderEntry("CF-Access-Client-Id", "abc"), CustomHeaderEntry("   ", "ignored")),
            clientIdentity = null,
            customCaPem = rootCa.certificatePem().encodeToByteArray()
        )
        assertTrue(trustedReport.overallSuccess)
        assertEquals(200, trustedReport.httpCode)
        val req = server.takeRequest()
        assertEquals("abc", req.getHeader("CF-Access-Client-Id"))
    }

    @Test
    fun `ConnectionProbe enforces real mutual TLS handshake`() = kotlinx.coroutines.runBlocking {
        val serverHandshake = HandshakeCertificates.Builder()
            .heldCertificate(serverCert, rootCa.certificate)
            .addTrustedCertificate(rootCa.certificate)
            .build()
        server.useHttps(serverHandshake.sslSocketFactory(), false)
        server.requireClientAuth()
        server.start()
        server.enqueue(MockResponse().setResponseCode(200).setBody("mtls-ok"))

        val probe = ConnectionProbe()
        val url = server.url("/mtls").toString()
        val caPem = rootCa.certificatePem().encodeToByteArray()

        // No client cert -> server MUST reject mTLS handshake
        val withoutCert = probe.runProbe(url, emptyList(), clientIdentity = null, customCaPem = caPem)
        assertFalse(withoutCert.overallSuccess)
        assertTrue(withoutCert.steps.any { it.status == ProbeStatus.FAIL })

        // Valid PKCS#12 client cert -> handshake succeeds with 200 OK
        val p12Vault = Pkcs12Vault(InMemoryVaultStore())
        val p12Bytes = buildPkcs12Bytes(
            held = clientCert,
            chain = arrayOf(clientCert.certificate, rootCa.certificate),
            password = "pw"
        )
        val identity = p12Vault.parseInMemory(p12Bytes, "pw")
        val withCert = probe.runProbe(url, emptyList(), clientIdentity = identity, customCaPem = caPem)
        assertTrue(withCert.overallSuccess)
        assertEquals(200, withCert.httpCode)
        assertTrue(withCert.steps.any { it.label == "mTLS Identity Presented" && it.status == ProbeStatus.PASS })
    }

    @Test
    fun `ConnectionProbe handles 403 warning 500 failure and connection refused`() = runTest {
        server.start()
        val probe = ConnectionProbe()

        server.enqueue(MockResponse().setResponseCode(403))
        val forbidden = probe.runProbe(server.url("/admin").toString(), emptyList(), null, null)
        assertEquals(403, forbidden.httpCode)
        assertTrue(forbidden.overallSuccess)
        assertTrue(forbidden.steps.any { it.status == ProbeStatus.WARN })

        server.enqueue(MockResponse().setResponseCode(500))
        val serverErr = probe.runProbe(server.url("/boom").toString(), emptyList(), null, null)
        assertEquals(500, serverErr.httpCode)
        assertFalse(serverErr.overallSuccess)
        assertTrue(serverErr.steps.any { it.status == ProbeStatus.FAIL })

        val deadUrl = server.url("/").toString()
        server.shutdown()
        val refused = probe.runProbe(deadUrl, emptyList(), null, null)
        assertFalse(refused.overallSuccess)
        assertTrue(refused.steps.any { it.status == ProbeStatus.FAIL })
    }

    @Test
    fun `TrustManagerHelper returns system trust when pem has no certs and ConnectionProbe handles invalid pem`() = runTest {
        val whitespaceTm = TrustManagerHelper.buildTrustManager("   \n\n".encodeToByteArray())
        assertTrue(whitespaceTm.acceptedIssuers.isNotEmpty())

        val probe = ConnectionProbe()
        val badCaReport = probe.runProbe("https://localhost/", emptyList(), null, "not-a-valid-pem".encodeToByteArray())
        assertFalse(badCaReport.overallSuccess)
        assertEquals("TLS Trust Setup", badCaReport.steps.single().label)
        assertEquals(ProbeStatus.FAIL, badCaReport.steps.single().status)
    }

    @Test
    fun `ConnectionProbe reports DNS failure timeout and generic SSL failure deterministically`() = runTest {
        val unknownDns = object : okhttp3.Dns {
            override fun lookup(hostname: String) = throw java.net.UnknownHostException("no such host")
        }
        val unknownReport = ConnectionProbe(dns = unknownDns).runProbe("https://missing.invalid/", emptyList(), null, null)
        assertFalse(unknownReport.overallSuccess)
        assertTrue(unknownReport.steps.single().detail.contains("Host not found"))

        val timeoutDns = object : okhttp3.Dns {
            override fun lookup(hostname: String) = throw java.net.SocketTimeoutException("timed out")
        }
        val timeoutReport = ConnectionProbe(dns = timeoutDns).runProbe("https://slow.invalid/", emptyList(), null, null)
        assertFalse(timeoutReport.overallSuccess)
        assertTrue(timeoutReport.steps.single().detail.contains("Timed out"))

        val sslDns = object : okhttp3.Dns {
            override fun lookup(hostname: String) = throw javax.net.ssl.SSLException("bad record mac")
        }
        val sslReport = ConnectionProbe(dns = sslDns).runProbe("https://bad-tls.invalid/", emptyList(), null, null)
        assertFalse(sslReport.overallSuccess)
        assertEquals("TLS / mTLS Handshake", sslReport.steps.single().label)

        val genericDns = object : okhttp3.Dns {
            override fun lookup(hostname: String) = throw IllegalStateException("unexpected error")
        }
        val genericReport = ConnectionProbe(dns = genericDns).runProbe("https://err.invalid/", emptyList(), null, null)
        assertFalse(genericReport.overallSuccess)
        assertEquals("Connection", genericReport.steps.single().label)
    }

    @Test
    fun `ConnectionProbe handles HTTP 302 redirect and 404 non-success cleanly`() = runTest {
        server.start()
        val probe = ConnectionProbe()

        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/final"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("arrived"))
        val redirected = probe.runProbe(server.url("/start").toString(), emptyList(), null, null)
        assertTrue(redirected.overallSuccess)
        assertEquals(200, redirected.httpCode)

        server.enqueue(MockResponse().setResponseCode(404))
        val notFound = probe.runProbe(server.url("/missing").toString(), emptyList(), null, null)
        assertFalse(notFound.overallSuccess)
        assertEquals(404, notFound.httpCode)
        assertTrue(notFound.steps.any { it.label == "mTLS Identity" && it.status == ProbeStatus.SKIPPED })
    }

    @Test
    fun `Pkcs12Vault handles missing vault blob and extracts DN metadata`() = runTest {
        val ouCert = HeldCertificate.Builder()
            .organizationalUnit("NoCNUnit")
            .build()
        val p12Bytes = buildPkcs12Bytes(ouCert, arrayOf(ouCert.certificate), "pw")
        val p12Vault = Pkcs12Vault(InMemoryVaultStore())
        val imported = p12Vault.importArchive("nocn.p12", p12Bytes, "pw").getOrThrow()
        assertEquals("nocn.p12", imported.displayName)
        assertNotNull(imported.expiresAtEpochMs)
        assertNotNull(imported.keyAlgorithm)

        assertNull(p12Vault.unlockIdentity(MtlsSource.Pkcs12("missing-id", "ghost.p12")))
    }
}

internal class InMemoryVaultStore(
    initial: VaultState = VaultState()
) : VaultStore {
    private val flow = MutableStateFlow(initial)
    private val blobs = mutableMapOf<String, ByteArray>()

    override val stateFlow: Flow<VaultState> = flow
    override suspend fun currentState(): VaultState = flow.value
    override suspend fun saveState(state: VaultState) { flow.value = state }

    override suspend fun upsertInstance(profile: dev.webshell.config.InstanceProfile, setActive: Boolean): VaultState {
        val cur = flow.value
        val updated = cur.instances.toMutableList()
        val idx = updated.indexOfFirst { it.id == profile.id }
        if (idx >= 0) updated[idx] = profile else updated.add(profile)
        val next = cur.copy(
            instances = updated,
            activeInstanceId = if (setActive) profile.id else (cur.activeInstanceId ?: profile.id)
        )
        flow.value = next
        return next
    }

    override suspend fun removeInstance(id: String): VaultState {
        val cur = flow.value
        val removed = cur.instances.firstOrNull { it.id == id }
        val remaining = cur.instances.filterNot { it.id == id }
        val next = cur.copy(
            instances = remaining,
            activeInstanceId = if (cur.activeInstanceId == id) remaining.firstOrNull()?.id else cur.activeInstanceId
        )
        flow.value = next
        if (removed?.mtlsSource is MtlsSource.Pkcs12) blobs.remove(removed.mtlsSource.vaultId)
        if (removed?.customCaVaultId != null) blobs.remove(removed.customCaVaultId)
        return next
    }

    override suspend fun setActiveInstance(id: String) {
        val cur = flow.value
        if (cur.instances.any { it.id == id }) flow.value = cur.copy(activeInstanceId = id)
    }

    override suspend fun setBiometricLockEnabled(enabled: Boolean) {
        flow.value = flow.value.copy(biometricLockEnabled = enabled)
    }

    override suspend fun putSecretBlob(payload: ByteArray, existingId: String?): String {
        val id = existingId ?: UUID.randomUUID().toString()
        blobs[id] = payload
        return id
    }

    override suspend fun getSecretBlob(id: String): ByteArray? = blobs[id]
    override suspend fun deleteSecretBlob(id: String) { blobs.remove(id) }
}
