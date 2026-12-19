package dev.webshell.network

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Builds an X509TrustManager trusting Android system CAs plus an optional
 * explicitly imported private root CA certificate (never disables TLS globally).
 */
object TrustManagerHelper {

    fun buildTrustManager(additionalCaPem: ByteArray?): X509TrustManager {
        val defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        val systemTrust = defaultTmf.trustManagers.filterIsInstance<X509TrustManager>().first()

        if (additionalCaPem == null || additionalCaPem.isEmpty() || additionalCaPem.decodeToString().isBlank()) {
            return systemTrust
        }

        val cf = CertificateFactory.getInstance("X.509")
        val extraCerts = ByteArrayInputStream(additionalCaPem).use { stream ->
            cf.generateCertificates(stream).filterIsInstance<X509Certificate>()
        }
        if (extraCerts.isEmpty()) return systemTrust

        val combinedKs = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            systemTrust.acceptedIssuers.forEachIndexed { i, cert ->
                setCertificateEntry("sys_$i", cert)
            }
            extraCerts.forEachIndexed { i, cert ->
                setCertificateEntry("custom_$i", cert)
            }
        }
        val combinedTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(combinedKs)
        }
        return combinedTmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}
