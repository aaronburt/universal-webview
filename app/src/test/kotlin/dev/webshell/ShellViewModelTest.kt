package dev.webshell

import dev.webshell.config.AppConfig
import dev.webshell.config.EndpointConfig
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.FeaturesConfig
import dev.webshell.config.InstanceProfile
import dev.webshell.config.MtlsSource
import dev.webshell.config.VaultState
import dev.webshell.mtls.ClientCertStore
import dev.webshell.mtls.IdentityResolver
import dev.webshell.mtls.Pkcs12Vault
import dev.webshell.mtls.UnlockedClientIdentity
import dev.webshell.network.ConnectionProbe
import dev.webshell.ui.ShellViewModel
import dev.webshell.webengine.WebShellError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(
        config: AppConfig = AppConfig(),
        initialVault: VaultState = VaultState(),
        resolver: IdentityResolver = FakeIdentityResolver()
    ): Pair<ShellViewModel, InMemoryVaultStore> {
        val vault = InMemoryVaultStore(initialVault)
        val p12Vault = Pkcs12Vault(vault)
        val vm = ShellViewModel(
            config = config,
            vault = vault,
            pkcs12Vault = p12Vault,
            mtlsManager = resolver,
            connectionProbe = ConnectionProbe(testDispatcher),
            ioDispatcher = testDispatcher
        )
        return vm to vault
    }

    private fun sampleP12(password: String): Pair<ByteArray, UnlockedClientIdentity> {
        val held = HeldCertificate.Builder().commonName("vm-test-user").build()
        val ks = KeyStore.getInstance("PKCS12")
        val pwd = password.toCharArray()
        ks.load(null, pwd)
        ks.setKeyEntry("k", held.keyPair.private, pwd, arrayOf(held.certificate))
        val bytes = ByteArrayOutputStream().use { ks.store(it, pwd); it.toByteArray() }
        return bytes to UnlockedClientIdentity(held.keyPair.private, arrayOf(held.certificate))
    }

    @Test
    fun `initialize opens onboarding when no endpoint is saved and URL is editable`() = runTest {
        val (vm, _) = createVm()
        var bioCalled = false
        vm.initialize { bioCalled = true }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.isLoaded)
        assertTrue(state.isUnlocked)
        assertTrue(state.showOnboarding)
        assertFalse(bioCalled)
        assertEquals(0L, state.navigationNonce)
    }

    @Test
    fun `initialize skips onboarding and bumps nonce when locked URL is configured`() = runTest {
        val cfg = AppConfig(
            endpoint = EndpointConfig(policy = FeaturePolicy.LOCKED_HIDDEN, defaultUrl = "https://locked.example.com")
        )
        val (vm, _) = createVm(config = cfg)
        vm.initialize {}
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.showOnboarding)
        assertEquals(1L, state.navigationNonce)
        assertEquals("https://locked.example.com", state.resolveActiveInstance(cfg)?.baseUrl)
    }

    @Test
    fun `biometric lock gates unlock only when policy allows it`() = runTest {
        val (vmEnabled, _) = createVm(
            config = AppConfig(features = FeaturesConfig(biometricLockPolicy = FeaturePolicy.USER_EDITABLE)),
            initialVault = VaultState(biometricLockEnabled = true)
        )
        var bioPrompted = false
        vmEnabled.initialize { bioPrompted = true }
        advanceUntilIdle()
        assertTrue(bioPrompted)
        assertFalse(vmEnabled.uiState.value.isUnlocked)
        vmEnabled.onBiometricUnlocked()
        assertTrue(vmEnabled.uiState.value.isUnlocked)

        val (vmDisabled, _) = createVm(
            config = AppConfig(features = FeaturesConfig(biometricLockPolicy = FeaturePolicy.DISABLED)),
            initialVault = VaultState(biometricLockEnabled = true)
        )
        var bioPromptedWhenDisabled = false
        vmDisabled.initialize { bioPromptedWhenDisabled = true }
        advanceUntilIdle()
        assertFalse(bioPromptedWhenDisabled)
        assertTrue(vmDisabled.uiState.value.isUnlocked)
    }

    @Test
    fun `save select and delete instance manage vault and navigation nonce`() = runTest {
        val (vm, _) = createVm()
        vm.initialize {}
        advanceUntilIdle()

        val first = InstanceProfile("i1", "One", "https://one.example.com/")
        val second = InstanceProfile("i2", "Two", "https://two.example.com/")
        vm.saveInstance(first)
        advanceUntilIdle()
        assertEquals("i1", vm.uiState.value.vault.activeInstanceId)
        assertFalse(vm.uiState.value.showOnboarding)
        val nonce1 = vm.uiState.value.navigationNonce

        vm.saveInstance(second)
        advanceUntilIdle()
        assertEquals("i2", vm.uiState.value.vault.activeInstanceId)
        assertTrue(vm.uiState.value.navigationNonce > nonce1)

        vm.selectInstance("i1")
        advanceUntilIdle()
        assertEquals("i1", vm.uiState.value.vault.activeInstanceId)

        vm.deleteInstance("i1")
        advanceUntilIdle()
        assertEquals("i2", vm.uiState.value.vault.activeInstanceId)
        assertEquals(1, vm.uiState.value.vault.instances.size)
    }

    @Test
    fun `overlay state transitions and web callbacks update UiState cleanly`() = runTest {
        val (vm, _) = createVm()
        val inst = InstanceProfile("i1", "One", "https://one.example.com/")
        vm.saveInstance(inst)
        advanceUntilIdle()

        vm.openSettings()
        assertTrue(vm.uiState.value.showSettings)
        vm.openOnboardingForAdd()
        assertFalse(vm.uiState.value.showSettings)
        assertTrue(vm.uiState.value.showOnboarding)
        vm.cancelOnboarding()
        assertFalse(vm.uiState.value.showOnboarding)

        vm.openOnboardingForEdit(inst)
        assertEquals(inst, vm.uiState.value.editingInstance)
        vm.cancelOnboarding()

        vm.onPageUrlChanged("https://one.example.com/page")
        vm.onProgressChanged(55)
        vm.onCanGoBackChanged(true)
        vm.onWebError(WebShellError.Offline("no network"))
        assertEquals("https://one.example.com/page", vm.uiState.value.activePageUrl)
        assertEquals(55, vm.uiState.value.progress)
        assertTrue(vm.uiState.value.canGoBack)
        assertNotNull(vm.uiState.value.webError)

        vm.requestReloadOrHome(clearError = true)
        assertNull(vm.uiState.value.webError)

        vm.toggleBiometricLock(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.vault.biometricLockEnabled)

        vm.notifyToast("hello")
        assertEquals("hello", vm.uiState.value.pendingToast)
        vm.consumeToast()
        assertNull(vm.uiState.value.pendingToast)
    }

    @Test
    fun `mTLS sheet handles KeyChain callback PKCS12 unlock revoke CA pin and dismiss`() = runTest {
        val (p12Bytes, fakeIdentity) = sampleP12("pw123")
        val resolver = FakeIdentityResolver(fakeIdentity)
        val (vm, vault) = createVm(resolver = resolver)
        val inst = InstanceProfile("i1", "One", "https://one.example.com/")
        vm.saveInstance(inst)
        advanceUntilIdle()

        // Empty PKCS#12 file sets validation error
        vm.onPkcs12FilePicked("empty.p12", ByteArray(0))
        assertNotNull(vm.uiState.value.pendingPkcs12Error)

        // Valid PKCS#12 import + wrong password + right password
        var callbackIdentity: UnlockedClientIdentity? = null
        vm.openMtlsSheet(host = "one.example.com") { callbackIdentity = it }
        vm.onPkcs12FilePicked("client.p12", p12Bytes)
        vm.unlockAndSavePkcs12("wrong")
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.pendingPkcs12Error)

        vm.unlockAndSavePkcs12("pw123")
        advanceUntilIdle()
        assertNotNull(callbackIdentity)
        assertTrue(vm.uiState.value.resolveActiveInstance(vm.config)?.mtlsSource is MtlsSource.Pkcs12)

        // Revoke removes cert cleanly
        vm.revokeMtlsIdentity()
        advanceUntilIdle()
        assertEquals(MtlsSource.None, vm.uiState.value.resolveActiveInstance(vm.config)?.mtlsSource)

        // KeyChain selection
        vm.openMtlsSheet()
        vm.onKeyChainAliasSelected(MtlsSource.KeyChain("corp_alias", "one.example.com"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.resolveActiveInstance(vm.config)?.mtlsSource is MtlsSource.KeyChain)

        // Dismiss passes null to pending callback so WebView never hangs
        var dismissedWithNull = false
        vm.openMtlsSheet(host = "one.example.com") { if (it == null) dismissedWithNull = true }
        vm.dismissMtlsSheet()
        assertTrue(dismissedWithNull)

        // Custom CA pinning stores blob in vault
        vm.importCustomCa("FAKE-CA-PEM".encodeToByteArray())
        advanceUntilIdle()
        val caId = vm.uiState.value.resolveActiveInstance(vm.config)?.customCaVaultId
        assertNotNull(caId)
        assertEquals("FAKE-CA-PEM", vault.getSecretBlob(caId!!)?.decodeToString())
    }

    @Test
    fun `runDiagnosticsForActiveInstance invokes ConnectionProbe and updates report`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200))
            val (vm, _) = createVm()
            val inst = InstanceProfile("i1", "Probe", server.url("/").toString())
            vm.saveInstance(inst)
            advanceUntilIdle()

            vm.runDiagnosticsForActiveInstance()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isProbing)
            assertEquals(200, vm.uiState.value.probeReport?.httpCode)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `covers remaining ShellUiState and ShellViewModel edge branches`() = runTest {
        val defaultHeader = dev.webshell.config.CustomHeaderEntry("X-Def", "1", setOf("https://def.example.com"))
        val customHeader = dev.webshell.config.CustomHeaderEntry("X-Custom", "2", setOf("https://def.example.com"))
        val cfg = AppConfig(
            endpoint = EndpointConfig(policy = FeaturePolicy.USER_EDITABLE, defaultUrl = "https://def.example.com"),
            headers = dev.webshell.config.HeadersConfig(policy = FeaturePolicy.USER_EDITABLE, defaults = listOf(defaultHeader))
        )
        val (vm, vault) = createVm(
            config = cfg,
            initialVault = VaultState(activeInstanceId = "stale-id", instances = emptyList())
        )
        vm.initialize {}
        advanceUntilIdle()
        // Falls back to config_default when no saved instances exist
        val fallbackInst = vm.uiState.value.resolveActiveInstance(cfg)!!
        assertEquals(dev.webshell.ui.ShellUiState.DEFAULT_CONFIG_INSTANCE_ID, fallbackInst.id)
        assertEquals("https://def.example.com", fallbackInst.baseUrl)
        assertNull(fallbackInst.fallbackUrl)

        // Second initialize() is idempotent
        val nonceBefore = vm.uiState.value.navigationNonce
        vm.initialize {}
        advanceUntilIdle()
        assertEquals(nonceBefore, vm.uiState.value.navigationNonce)

        // USER_EDITABLE effectiveHeaders uses custom when present, defaults when empty
        assertEquals(listOf(defaultHeader), vm.uiState.value.effectiveHeaders(cfg, fallbackInst.copy(customHeaders = emptyList())))
        assertEquals(listOf(customHeader), vm.uiState.value.effectiveHeaders(cfg, fallbackInst.copy(customHeaders = listOf(customHeader))))

        // Stale activeInstanceId falls back to first saved instance
        val saved = InstanceProfile("real-1", "Real", "https://real.example.com/", fallbackUrl = "http://192.168.1.5:8080/")
        vault.saveState(VaultState(activeInstanceId = "nonexistent", instances = listOf(saved)))
        val withStale = dev.webshell.ui.ShellUiState(vault = vault.currentState())
        assertEquals("real-1", withStale.resolveActiveInstance(cfg)?.id)
        assertEquals("http://192.168.1.5:8080/", saved.fallbackUrl)

        // closeSettings & requestReloadOrHome(clearError = false)
        vm.openSettings()
        vm.closeSettings()
        assertFalse(vm.uiState.value.showSettings)
        vm.onWebError(WebShellError.RendererGone)
        vm.requestReloadOrHome(clearError = false)
        assertEquals(WebShellError.RendererGone, vm.uiState.value.webError)

        // No-op guards when inputs are null / empty
        vm.onPkcs12FilePicked("missing.p12", null)
        assertNotNull(vm.uiState.value.pendingPkcs12Error)
        vm.onKeyChainAliasSelected(null)
        vm.unlockAndSavePkcs12("pw")
        advanceUntilIdle()

        // Commit & revoke during onboarding keep vault unchanged
        vm.openOnboardingForAdd()
        val (p12Bytes, _) = sampleP12("abc")
        vm.onPkcs12FilePicked("onb.p12", p12Bytes)
        vm.unlockAndSavePkcs12("abc")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.draftMtlsSource is MtlsSource.Pkcs12)
        vm.revokeMtlsIdentity()
        advanceUntilIdle()
        assertEquals(MtlsSource.None, vm.uiState.value.draftMtlsSource)

        // runProbe with pinned customCaVaultId
        val caId = vault.putSecretBlob("not-a-ca".encodeToByteArray())
        vm.openOnboardingForEdit(saved.copy(customCaVaultId = caId))
        vm.runProbe("https://real.example.com/", emptyList())
        advanceUntilIdle()
        assertFalse(vm.uiState.value.probeReport!!.overallSuccess)

        // No-active-instance guards for diagnostics & importCustomCa
        val (emptyVm, _) = createVm(config = AppConfig(endpoint = EndpointConfig(policy = FeaturePolicy.USER_EDITABLE, defaultUrl = "")))
        emptyVm.runDiagnosticsForActiveInstance()
        emptyVm.importCustomCa("pem".encodeToByteArray())
        advanceUntilIdle()
        assertNull(emptyVm.uiState.value.probeReport)
    }

    private class FakeIdentityResolver(
        private val identity: UnlockedClientIdentity? = null
    ) : IdentityResolver {
        override suspend fun resolveIdentity(source: MtlsSource): UnlockedClientIdentity? =
            if (source is MtlsSource.None) null else identity
    }
}
