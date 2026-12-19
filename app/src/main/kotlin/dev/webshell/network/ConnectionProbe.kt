package dev.webshell.network

import dev.webshell.config.CustomHeaderEntry
import dev.webshell.mtls.UnlockedClientIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509KeyManager

enum class ProbeStatus {
    PASS,
    WARN,
    FAIL,
    SKIPPED
}

data class ProbeStep(
    val label: String,
    val status: ProbeStatus,
    val detail: String
)

data class ProbeReport(
    val steps: List<ProbeStep>,
    val httpCode: Int? = null,
    val overallSuccess: Boolean
)

/**
 * Lightweight OkHttp diagnostic probe used strictly by Connect Instance / Diagnostics UI.
 * Never proxies WebView traffic (preserving POST bodies, cookies, redirects, and WebSockets).
 */
class ConnectionProbe(
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val dns: okhttp3.Dns = okhttp3.Dns.SYSTEM
) {

    suspend fun runProbe(
        url: String,
        headers: List<CustomHeaderEntry>,
        clientIdentity: UnlockedClientIdentity?,
        customCaPem: ByteArray?
    ): ProbeReport = withContext(ioDispatcher) {
        val steps = mutableListOf<ProbeStep>()

        val trustManager = runCatching {
            TrustManagerHelper.buildTrustManager(customCaPem)
        }.getOrElse { err ->
            return@withContext ProbeReport(
                steps = listOf(ProbeStep("TLS Trust Setup", ProbeStatus.FAIL, err.message ?: "Invalid CA PEM")),
                overallSuccess = false
            )
        }

        val keyManagers = clientIdentity?.let { identity ->
            arrayOf<X509KeyManager>(SingleIdentityKeyManager(identity))
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(keyManagers, arrayOf(trustManager), SecureRandom())
        }

        val client = OkHttpClient.Builder()
            .dns(dns)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { entry ->
            if (entry.name.isNotBlank()) {
                reqBuilder.header(entry.name.trim(), entry.value)
            }
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                steps += ProbeStep("Reachable (DNS / VPN)", ProbeStatus.PASS, "Connected to ${resp.request.url.host}")
                if (resp.isSuccessful || resp.handshake != null) {
                    val tls = resp.handshake?.tlsVersion?.javaName ?: "HTTP (cleartext)"
                    steps += ProbeStep("TLS Trust Verified", if (resp.handshake != null) ProbeStatus.PASS else ProbeStatus.WARN, tls)
                }
                if (clientIdentity != null) {
                    steps += ProbeStep("mTLS Identity Presented", ProbeStatus.PASS, clientIdentity.privateKey.algorithm)
                } else {
                    steps += ProbeStep("mTLS Identity", ProbeStatus.SKIPPED, "Not configured")
                }

                val code = resp.code
                val headerStatus = when {
                    code in 200..399 -> ProbeStatus.PASS
                    code == 401 || code == 403 -> ProbeStatus.WARN
                    else -> ProbeStatus.FAIL
                }
                val headerDetail = when {
                    code in 200..399 -> "HTTP $code OK"
                    code == 401 || code == 403 -> "HTTP $code (check auth headers / login)"
                    else -> "HTTP $code"
                }
                steps += ProbeStep("Headers / Server Response", headerStatus, headerDetail)

                ProbeReport(
                    steps = steps,
                    httpCode = code,
                    overallSuccess = code in 200..399 || code == 401 || code == 403
                )
            }
        } catch (e: UnknownHostException) {
            steps += ProbeStep("Reachable (DNS / VPN)", ProbeStatus.FAIL, "Host not found — check URL or VPN/Tailscale.")
            ProbeReport(steps = steps, overallSuccess = false)
        } catch (e: SocketTimeoutException) {
            steps += ProbeStep("Reachable (DNS / VPN)", ProbeStatus.FAIL, "Timed out — check firewall, port, or VPN tunnel.")
            ProbeReport(steps = steps, overallSuccess = false)
        } catch (e: SSLHandshakeException) {
            steps += ProbeStep("Reachable (DNS / VPN)", ProbeStatus.PASS, "TCP connection established")
            steps += ProbeStep("TLS / mTLS Handshake", ProbeStatus.FAIL, e.localizedMessage ?: "Untrusted CA or rejected client cert.")
            ProbeReport(steps = steps, overallSuccess = false)
        } catch (e: SSLException) {
            steps += ProbeStep("TLS / mTLS Handshake", ProbeStatus.FAIL, e.localizedMessage ?: "TLS negotiation failed.")
            ProbeReport(steps = steps, overallSuccess = false)
        } catch (e: Exception) {
            steps += ProbeStep("Connection", ProbeStatus.FAIL, e.localizedMessage ?: e.javaClass.simpleName)
            ProbeReport(steps = steps, overallSuccess = false)
        }
    }

    private class SingleIdentityKeyManager(
        private val identity: UnlockedClientIdentity
    ) : X509ExtendedKeyManager() {
        private val alias = "webshell_client_cert"
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> = arrayOf(alias)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String = alias
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = identity.certificateChain
        override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey
    }
}
