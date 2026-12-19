package dev.webshell.config

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.vaultDataStore by preferencesDataStore(name = "webshell_encrypted_vault")

/**
 * Encrypted persistence layer built on Jetpack DataStore + Google Tink AEAD
 * backed by an Android Keystore master key (replacing deprecated EncryptedSharedPreferences).
 */
class ProfileVault(private val context: Context) : VaultStore {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREF_FILE)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            .getPrimitive(Aead::class.java)
    }

    override val stateFlow: Flow<VaultState> = context.vaultDataStore.data.map { prefs ->
        val encoded = prefs[KEY_VAULT_STATE] ?: return@map VaultState()
        runCatching {
            val plaintext = decryptBytes(Base64.decode(encoded, Base64.NO_WRAP), ASSOCIATED_DATA_STATE)
            json.decodeFromString(VaultState.serializer(), plaintext.decodeToString())
        }.getOrDefault(VaultState())
    }

    override suspend fun currentState(): VaultState = stateFlow.first()

    override suspend fun saveState(state: VaultState): Unit = withContext(Dispatchers.IO) {
        val raw = json.encodeToString(VaultState.serializer(), state).encodeToByteArray()
        val ciphertext = encryptBytes(raw, ASSOCIATED_DATA_STATE)
        val encoded = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_VAULT_STATE] = encoded
        }
    }

    override suspend fun upsertInstance(profile: InstanceProfile, setActive: Boolean): VaultState =
        withContext(Dispatchers.IO) {
            val cur = currentState()
            val updated = cur.instances.toMutableList()
            val idx = updated.indexOfFirst { it.id == profile.id }
            if (idx >= 0) updated[idx] = profile else updated.add(profile)
            val next = cur.copy(
                instances = updated,
                activeInstanceId = if (setActive) profile.id else (cur.activeInstanceId ?: profile.id)
            )
            saveState(next)
            next
        }

    override suspend fun removeInstance(id: String): VaultState = withContext(Dispatchers.IO) {
        val cur = currentState()
        val removed = cur.instances.firstOrNull { it.id == id }
        val remaining = cur.instances.filterNot { it.id == id }
        val next = cur.copy(
            instances = remaining,
            activeInstanceId = if (cur.activeInstanceId == id) remaining.firstOrNull()?.id else cur.activeInstanceId
        )
        saveState(next)
        if (removed?.mtlsSource is MtlsSource.Pkcs12) {
            deleteSecretBlob(removed.mtlsSource.vaultId)
        }
        if (removed?.customCaVaultId != null) {
            deleteSecretBlob(removed.customCaVaultId)
        }
        next
    }

    override suspend fun setActiveInstance(id: String) = withContext(Dispatchers.IO) {
        val cur = currentState()
        if (cur.instances.any { it.id == id }) {
            saveState(cur.copy(activeInstanceId = id))
        }
    }

    override suspend fun setBiometricLockEnabled(enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        val cur = currentState()
        saveState(cur.copy(biometricLockEnabled = enabled))
    }

    override suspend fun putSecretBlob(payload: ByteArray, existingId: String?): String =
        withContext(Dispatchers.IO) {
            val id = existingId ?: UUID.randomUUID().toString()
            val encrypted = encryptBytes(payload, id.encodeToByteArray())
            val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            context.vaultDataStore.edit { prefs ->
                prefs[stringPreferencesKey(BLOB_PREFIX + id)] = encoded
            }
            id
        }

    override suspend fun getSecretBlob(id: String): ByteArray? = withContext(Dispatchers.IO) {
        val prefs = context.vaultDataStore.data.first()
        val encoded = prefs[stringPreferencesKey(BLOB_PREFIX + id)] ?: return@withContext null
        runCatching {
            decryptBytes(Base64.decode(encoded, Base64.NO_WRAP), id.encodeToByteArray())
        }.getOrNull()
    }

    override suspend fun deleteSecretBlob(id: String): Unit = withContext(Dispatchers.IO) {
        context.vaultDataStore.edit { prefs ->
            prefs.remove(stringPreferencesKey(BLOB_PREFIX + id))
        }
    }

    private fun encryptBytes(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.encrypt(plaintext, associatedData)

    private fun decryptBytes(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.decrypt(ciphertext, associatedData)

    companion object {
        private const val KEYSET_NAME = "webshell_aead_keyset"
        private const val KEYSET_PREF_FILE = "webshell_aead_prefs"
        private const val MASTER_KEY_URI = "android-keystore://webshell_master_key"
        private const val BLOB_PREFIX = "blob_"
        private val KEY_VAULT_STATE = stringPreferencesKey("vault_state_enc")
        private val ASSOCIATED_DATA_STATE = "webshell_vault_state_v1".encodeToByteArray()
    }
}
