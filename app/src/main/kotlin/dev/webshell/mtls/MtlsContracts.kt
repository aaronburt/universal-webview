package dev.webshell.mtls

import dev.webshell.config.MtlsSource

/**
 * Contract for importing, unlocking, and deleting PKCS#12 client certificate archives.
 */
interface ClientCertStore {
    suspend fun importArchive(
        displayName: String,
        archiveBytes: ByteArray,
        password: String
    ): Result<MtlsSource.Pkcs12>

    suspend fun unlockIdentity(source: MtlsSource.Pkcs12): UnlockedClientIdentity?
    suspend fun deleteIdentity(source: MtlsSource.Pkcs12)
}

/**
 * Contract for resolving a configured [MtlsSource] to an unlocked private key + cert chain.
 */
interface IdentityResolver {
    suspend fun resolveIdentity(source: MtlsSource): UnlockedClientIdentity?
}
