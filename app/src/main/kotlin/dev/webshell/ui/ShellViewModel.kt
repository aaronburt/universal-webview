package dev.webshell.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.webshell.config.AppConfig
import dev.webshell.config.CustomHeaderEntry
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.InstanceProfile
import dev.webshell.config.MtlsSource
import dev.webshell.config.VaultState
import dev.webshell.config.VaultStore
import dev.webshell.mtls.ClientCertStore
import dev.webshell.mtls.IdentityResolver
import dev.webshell.mtls.UnlockedClientIdentity
import dev.webshell.network.ConnectionProbe
import dev.webshell.network.ProbeReport
import dev.webshell.webengine.WebShellError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Immutable UI snapshot driving the native Android shell.
 * Kept free of Android framework View/WebView references for clarity and testability.
 */
data class ShellUiState(
    val isLoaded: Boolean = false,
    val isUnlocked: Boolean = false,
    val vault: VaultState = VaultState(),
    val showOnboarding: Boolean = false,
    val editingInstance: InstanceProfile? = null,
    val showSettings: Boolean = false,
    val showMtlsSheet: Boolean = false,
    val mtlsPromptHost: String? = null,
    val draftMtlsSource: MtlsSource = MtlsSource.None,
    val pendingPkcs12Name: String? = null,
    val pendingPkcs12Error: String? = null,
    val probeReport: ProbeReport? = null,
    val isProbing: Boolean = false,
    val activePageUrl: String = "",
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val webError: WebShellError? = null,
    val navigationNonce: Long = 0L,
    val pendingToast: String? = null
) {
    fun resolveActiveInstance(config: AppConfig): InstanceProfile? =
        if (config.endpoint.policy == FeaturePolicy.LOCKED_HIDDEN) {
            InstanceProfile(
                id = LOCKED_INSTANCE_ID,
                label = config.identity.appName,
                baseUrl = config.endpoint.defaultUrl,
                customHeaders = config.headers.defaults
            )
        } else {
            vault.instances.firstOrNull { it.id == vault.activeInstanceId }
                ?: vault.instances.firstOrNull()
                ?: config.endpoint.defaultUrl.takeIf { it.isNotBlank() }?.let { defUrl ->
                    InstanceProfile(
                        id = DEFAULT_CONFIG_INSTANCE_ID,
                        label = config.identity.appName,
                        baseUrl = defUrl,
                        customHeaders = config.headers.defaults
                    )
                }
        }

    fun effectiveHeaders(config: AppConfig, profile: InstanceProfile): List<CustomHeaderEntry> =
        when (config.headers.policy) {
            FeaturePolicy.DISABLED -> emptyList()
            FeaturePolicy.LOCKED_HIDDEN, FeaturePolicy.READ_ONLY -> config.headers.defaults
            FeaturePolicy.USER_EDITABLE -> profile.customHeaders.ifEmpty { config.headers.defaults }
        }

    companion object {
        const val LOCKED_INSTANCE_ID = "locked_default"
        const val DEFAULT_CONFIG_INSTANCE_ID = "config_default"
    }
}

/**
 * Coordinates encrypted vault persistence, ConnectionProbe diagnostics, mTLS identity
 * selection/import, and shell overlay state without leaking WebView logic into UI screens.
 */
class ShellViewModel(
    val config: AppConfig,
    private val vault: VaultStore,
    private val pkcs12Vault: ClientCertStore,
    private val mtlsManager: IdentityResolver,
    private val connectionProbe: ConnectionProbe,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShellUiState())
    val uiState: StateFlow<ShellUiState> = _uiState.asStateFlow()

    private var pendingPkcs12Bytes: ByteArray? = null
    private var pendingClientCertCallback: ((UnlockedClientIdentity?) -> Unit)? = null

    fun initialize(onRequireBiometric: () -> Unit) {
        if (_uiState.value.isLoaded) return
        viewModelScope.launch {
            val loaded = vault.currentState()
            val needsBiometric = config.features.biometricLockPolicy == FeaturePolicy.USER_EDITABLE &&
                loaded.biometricLockEnabled

            val draftState = _uiState.value.copy(
                isLoaded = true,
                isUnlocked = !needsBiometric,
                vault = loaded
            )
            val hasEndpoint = draftState.resolveActiveInstance(config) != null
            _uiState.value = draftState.copy(
                showOnboarding = !hasEndpoint && config.endpoint.policy == FeaturePolicy.USER_EDITABLE,
                navigationNonce = if (hasEndpoint) 1L else 0L
            )
            if (needsBiometric) {
                onRequireBiometric()
            }
        }
    }

    fun onBiometricUnlocked() {
        _uiState.update { it.copy(isUnlocked = true) }
    }

    fun onPageUrlChanged(url: String) {
        _uiState.update { it.copy(activePageUrl = url) }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update { it.copy(progress = progress) }
    }

    fun onCanGoBackChanged(canGoBack: Boolean) {
        _uiState.update { it.copy(canGoBack = canGoBack) }
    }

    fun onWebError(error: WebShellError?) {
        _uiState.update { it.copy(webError = error) }
    }

    fun requestReloadOrHome(clearError: Boolean = true) {
        _uiState.update {
            it.copy(
                webError = if (clearError) null else it.webError,
                navigationNonce = it.navigationNonce + 1L
            )
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(showSettings = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(showSettings = false) }
    }

    fun openOnboardingForAdd() {
        _uiState.update {
            it.copy(
                editingInstance = null,
                draftMtlsSource = MtlsSource.None,
                probeReport = null,
                showSettings = false,
                showOnboarding = true
            )
        }
    }

    fun openOnboardingForEdit(instance: InstanceProfile) {
        _uiState.update {
            it.copy(
                editingInstance = instance,
                draftMtlsSource = instance.mtlsSource,
                probeReport = null,
                showSettings = false,
                showOnboarding = true
            )
        }
    }

    fun cancelOnboarding() {
        _uiState.update {
            it.copy(
                editingInstance = null,
                probeReport = null,
                showOnboarding = false
            )
        }
    }

    fun saveInstance(profile: InstanceProfile) {
        viewModelScope.launch {
            val updated = vault.upsertInstance(profile, setActive = true)
            _uiState.update {
                it.copy(
                    vault = updated,
                    editingInstance = null,
                    probeReport = null,
                    showOnboarding = false,
                    webError = null,
                    navigationNonce = it.navigationNonce + 1L
                )
            }
        }
    }

    fun selectInstance(id: String) {
        viewModelScope.launch {
            vault.setActiveInstance(id)
            val refreshed = vault.currentState()
            _uiState.update {
                it.copy(
                    vault = refreshed,
                    showSettings = false,
                    webError = null,
                    navigationNonce = it.navigationNonce + 1L
                )
            }
        }
    }

    fun deleteInstance(id: String) {
        viewModelScope.launch {
            val updated = vault.removeInstance(id)
            _uiState.update { it.copy(vault = updated, navigationNonce = it.navigationNonce + 1L) }
        }
    }

    fun toggleBiometricLock(enabled: Boolean) {
        viewModelScope.launch {
            vault.setBiometricLockEnabled(enabled)
            _uiState.update { it.copy(vault = vault.currentState()) }
        }
    }

    fun runProbe(url: String, headers: List<CustomHeaderEntry>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isProbing = true) }
            val current = _uiState.value
            val identity = mtlsManager.resolveIdentity(current.draftMtlsSource)
            val caBytes = current.editingInstance?.customCaVaultId?.let { vault.getSecretBlob(it) }
            val report = connectionProbe.runProbe(url, headers, identity, caBytes)
            _uiState.update { it.copy(probeReport = report, isProbing = false) }
        }
    }

    fun runDiagnosticsForActiveInstance() {
        val active = _uiState.value.resolveActiveInstance(config) ?: return
        openOnboardingForEdit(active)
        runProbe(active.baseUrl, active.customHeaders)
    }

    fun openMtlsSheet(host: String? = null, callback: ((UnlockedClientIdentity?) -> Unit)? = null) {
        pendingClientCertCallback = callback
        val currentSource = _uiState.value.resolveActiveInstance(config)?.mtlsSource ?: MtlsSource.None
        _uiState.update {
            it.copy(
                mtlsPromptHost = host,
                draftMtlsSource = if (it.showOnboarding) it.draftMtlsSource else currentSource,
                showSettings = false,
                showMtlsSheet = true,
                pendingPkcs12Name = null,
                pendingPkcs12Error = null
            )
        }
    }

    fun onPkcs12FilePicked(displayName: String, bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) {
            _uiState.update { it.copy(pendingPkcs12Error = "Could not read selected file.") }
            return
        }
        pendingPkcs12Bytes = bytes
        _uiState.update { it.copy(pendingPkcs12Name = displayName, pendingPkcs12Error = null) }
    }

    fun onKeyChainAliasSelected(chosen: MtlsSource.KeyChain?) {
        if (chosen == null) return
        commitMtlsSource(chosen, toast = "KeyChain certificate selected")
    }

    fun unlockAndSavePkcs12(password: String) {
        val bytes = pendingPkcs12Bytes ?: return
        val name = _uiState.value.pendingPkcs12Name ?: "client-cert.p12"
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                pkcs12Vault.importArchive(name, bytes, password)
            }
            result.onSuccess { pkcs12 ->
                pendingPkcs12Bytes = null
                _uiState.update { it.copy(pendingPkcs12Name = null, pendingPkcs12Error = null) }
                commitMtlsSource(pkcs12, toast = "Client certificate encrypted & saved")
            }.onFailure { err ->
                _uiState.update {
                    it.copy(pendingPkcs12Error = err.message ?: "Incorrect password or invalid archive.")
                }
            }
        }
    }

    fun revokeMtlsIdentity() {
        val prev = _uiState.value.draftMtlsSource
        viewModelScope.launch {
            if (prev is MtlsSource.Pkcs12) {
                pkcs12Vault.deleteIdentity(prev)
            }
            val current = _uiState.value
            val updatedVault = if (!current.showOnboarding) {
                current.resolveActiveInstance(config)?.let { inst ->
                    vault.upsertInstance(inst.copy(mtlsSource = MtlsSource.None), setActive = true)
                } ?: current.vault
            } else current.vault

            _uiState.update {
                it.copy(
                    vault = updatedVault,
                    draftMtlsSource = MtlsSource.None,
                    pendingToast = "Client certificate cleared"
                )
            }
        }
    }

    fun dismissMtlsSheet() {
        pendingPkcs12Bytes = null
        pendingClientCertCallback?.invoke(null)
        pendingClientCertCallback = null
        _uiState.update {
            it.copy(
                showMtlsSheet = false,
                pendingPkcs12Name = null,
                pendingPkcs12Error = null
            )
        }
    }

    fun importCustomCa(bytes: ByteArray) {
        val target = _uiState.value.resolveActiveInstance(config) ?: return
        viewModelScope.launch {
            val id = vault.putSecretBlob(bytes, target.customCaVaultId)
            val updated = vault.upsertInstance(target.copy(customCaVaultId = id), setActive = true)
            _uiState.update {
                it.copy(vault = updated, pendingToast = "Private CA pinned for ${target.label}")
            }
        }
    }

    fun notifyToast(message: String) {
        _uiState.update { it.copy(pendingToast = message) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(pendingToast = null) }
    }

    private fun commitMtlsSource(source: MtlsSource, toast: String) {
        viewModelScope.launch {
            val current = _uiState.value
            val updatedVault = if (!current.showOnboarding) {
                current.resolveActiveInstance(config)?.let { inst ->
                    vault.upsertInstance(inst.copy(mtlsSource = source), setActive = true)
                } ?: current.vault
            } else current.vault

            val resolved = mtlsManager.resolveIdentity(source)
            pendingClientCertCallback?.invoke(resolved)
            pendingClientCertCallback = null

            _uiState.update {
                it.copy(
                    vault = updatedVault,
                    draftMtlsSource = source,
                    showMtlsSheet = false,
                    pendingToast = toast
                )
            }
        }
    }

    class Factory(
        private val config: AppConfig,
        private val vault: VaultStore,
        private val pkcs12Vault: ClientCertStore,
        private val mtlsManager: IdentityResolver,
        private val connectionProbe: ConnectionProbe
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ShellViewModel(config, vault, pkcs12Vault, mtlsManager, connectionProbe) as T
    }
}
