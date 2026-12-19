package dev.webshell.mtls

import dev.webshell.config.MtlsSource
import dev.webshell.config.VaultStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

@Serializable
private data class StoredPkcs12(
    val p12Bytes: ByteArray,
    val password: String
)

data class UnlockedClientIdentity(
    val privateKey: PrivateKey,
    val certificateChain: Array<X509Certificate>
)

/**
 * Parses PKCS#12 (.p12 / .pfx) archives in memory, extracts display metadata,
 * and persists both bytes and passphrase exclusively inside Tink-encrypted DataStore.
 */
class Pkcs12Vault(private val vault: VaultStore) : ClientCertStore {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun importArchive(
        displayName: String,
        archiveBytes: ByteArray,
        password: String
    ): Result<MtlsSource.Pkcs12> = runCatching {
        val unlocked = parseInMemory(archiveBytes, password)
        val leaf = unlocked.certificateChain.firstOrNull()
            ?: error("Archive does not contain an X.509 client certificate chain.")

        val payload = json.encodeToString(
            StoredPkcs12.serializer(),
            StoredPkcs12(p12Bytes = archiveBytes, password = password)
        ).encodeToByteArray()

        val vaultId = vault.putSecretBlob(payload)
        MtlsSource.Pkcs12(
            vaultId = vaultId,
            displayName = displayName,
            commonName = extractSubjectCn(leaf),
            issuer = extractIssuerCn(leaf),
            expiresAtEpochMs = leaf.notAfter?.time,
            keyAlgorithm = unlocked.privateKey.algorithm
        )
    }

    override suspend fun unlockIdentity(source: MtlsSource.Pkcs12): UnlockedClientIdentity? {
        val raw = vault.getSecretBlob(source.vaultId) ?: return null
        return runCatching {
            val stored = json.decodeFromString(StoredPkcs12.serializer(), raw.decodeToString())
            parseInMemory(stored.p12Bytes, stored.password)
        }.getOrNull()
    }

    override suspend fun deleteIdentity(source: MtlsSource.Pkcs12) {
        vault.deleteSecretBlob(source.vaultId)
    }

    fun parseInMemory(archiveBytes: ByteArray, password: String): UnlockedClientIdentity {
        val ks = KeyStore.getInstance("PKCS12")
        val pwd = password.toCharArray()
        ByteArrayInputStream(archiveBytes).use { input ->
            ks.load(input, pwd)
        }
        val alias = ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) }
            ?: error("No private key entry found in PKCS#12 archive.")
        val privateKey = ks.getKey(alias, pwd) as? PrivateKey
            ?: error("Could not unlock private key.")
        val chain = ks.getCertificateChain(alias)
            ?.filterIsInstance<X509Certificate>()
            ?.toTypedArray()
            ?: error("No certificate chain found for alias '$alias'.")
        return UnlockedClientIdentity(privateKey = privateKey, certificateChain = chain)
    }

    private fun extractSubjectCn(cert: X509Certificate): String? =
        extractDnField(cert.subjectX500Principal.name, "CN")

    private fun extractIssuerCn(cert: X509Certificate): String? =
        extractDnField(cert.issuerX500Principal.name, "CN")

    private fun extractDnField(dn: String, field: String): String? =
        dn.split(',')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$field=", ignoreCase = true) }
            ?.substringAfter('=')
}
