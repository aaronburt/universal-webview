package dev.webshell.config

import kotlinx.coroutines.flow.Flow

/**
 * Storage contract for encrypted instance profiles and opaque secret blobs (PKCS#12 / private CAs).
 * Implemented by [ProfileVault] on device and in-memory fakes in JVM unit tests.
 */
interface VaultStore {
    val stateFlow: Flow<VaultState>
    suspend fun currentState(): VaultState
    suspend fun saveState(state: VaultState)
    suspend fun upsertInstance(profile: InstanceProfile, setActive: Boolean = true): VaultState
    suspend fun removeInstance(id: String): VaultState
    suspend fun setActiveInstance(id: String)
    suspend fun setBiometricLockEnabled(enabled: Boolean)
    suspend fun putSecretBlob(payload: ByteArray, existingId: String? = null): String
    suspend fun getSecretBlob(id: String): ByteArray?
    suspend fun deleteSecretBlob(id: String)
}
