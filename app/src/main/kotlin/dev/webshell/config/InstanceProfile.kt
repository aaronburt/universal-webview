package dev.webshell.config

import kotlinx.serialization.Serializable

@Serializable
sealed interface MtlsSource {
    @Serializable
    data object None : MtlsSource

    @Serializable
    data class KeyChain(val alias: String, val host: String? = null) : MtlsSource

    @Serializable
    data class Pkcs12(
        val vaultId: String,
        val displayName: String,
        val commonName: String? = null,
        val issuer: String? = null,
        val expiresAtEpochMs: Long? = null,
        val keyAlgorithm: String? = null
    ) : MtlsSource
}

@Serializable
data class InstanceProfile(
    val id: String,
    val label: String,
    val baseUrl: String,
    val fallbackUrl: String? = null,
    val customHeaders: List<CustomHeaderEntry> = emptyList(),
    val mtlsSource: MtlsSource = MtlsSource.None,
    val customCaVaultId: String? = null
)

@Serializable
data class VaultState(
    val activeInstanceId: String? = null,
    val instances: List<InstanceProfile> = emptyList(),
    val biometricLockEnabled: Boolean = false
)
