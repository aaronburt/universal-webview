package dev.webshell

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.ValueCallback
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.NavigationParameters
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.webshell.config.InstanceProfile
import dev.webshell.config.MtlsSource
import dev.webshell.config.UrlValidator
import dev.webshell.ui.MtlsCertSheet
import dev.webshell.ui.OnboardingScreen
import dev.webshell.ui.SettingsSheet
import dev.webshell.ui.ShellViewModel
import dev.webshell.ui.WebShellScreen
import dev.webshell.ui.theme.ShellTheme
import dev.webshell.webengine.ShellChromeClient
import dev.webshell.webengine.ShellWebViewClient
import dev.webshell.webengine.WebEngineFactory
import dev.webshell.webengine.WebShellError

/**
 * Thin Android framework host delegating state and business logic to [ShellViewModel].
 * Owns only Activity-scoped framework edges: SplashScreen, edge-to-edge, BiometricPrompt,
 * ActivityResultContracts (SAF/file uploads), and WebView lifecycle cleanup.
 */
class MainActivity : FragmentActivity() {

    private val app: CompanionApp by lazy { application as CompanionApp }

    private val viewModel: ShellViewModel by viewModels {
        ShellViewModel.Factory(
            config = app.appConfig,
            vault = app.profileVault,
            pkcs12Vault = app.pkcs12Vault,
            mtlsManager = app.mtlsManager,
            connectionProbe = app.connectionProbe
        )
    }

    private var webView: WebView? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val fileUploadLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            fileUploadCallback?.onReceiveValue(uris.toTypedArray())
            fileUploadCallback = null
        }

    private val pkcs12PickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val bytes = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            viewModel.onPkcs12FilePicked(queryDisplayName(uri) ?: "client-cert.p12", bytes)
        }

    private val caPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val bytes = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                viewModel.importCustomCa(bytes)
            }
        }

    @androidx.annotation.OptIn(WebViewCompat.ExperimentalNavigate::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        splashScreen.setKeepOnScreenCondition { !viewModel.uiState.value.isLoaded }
        viewModel.initialize(
            onRequireBiometric = {
                promptBiometric(
                    onSuccess = { viewModel.onBiometricUnlocked() },
                    onFailure = { finish() }
                )
            }
        )

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            val config = viewModel.config
            val activeInstance = state.resolveActiveInstance(config)

            LaunchedEffect(state.pendingToast) {
                state.pendingToast?.let { msg ->
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    viewModel.consumeToast()
                }
            }

            LaunchedEffect(state.isLoaded, state.isUnlocked, state.showOnboarding, state.navigationNonce) {
                if (!state.isLoaded || !state.isUnlocked || state.showOnboarding) return@LaunchedEffect
                val target = activeInstance ?: return@LaunchedEffect
                val wv = webView ?: createWebView(scope).also { webView = it }
                navigateTo(wv, target)
            }

            ShellTheme(identity = config.identity) {
                if (state.isLoaded && state.isUnlocked) {
                    if (state.showOnboarding) {
                        OnboardingScreen(
                            config = config,
                            initialProfile = state.editingInstance,
                            selectedMtlsSource = state.draftMtlsSource,
                            probeReport = state.probeReport,
                            isProbing = state.isProbing,
                            onConfigureMtls = { viewModel.openMtlsSheet() },
                            onRunProbe = viewModel::runProbe,
                            onSaveAndConnect = viewModel::saveInstance,
                            onCancel = if (activeInstance != null) viewModel::cancelOnboarding else null
                        )
                    } else if (activeInstance != null && webView != null) {
                        val currentWebView = webView!!
                        WebShellScreen(
                            config = config,
                            webView = currentWebView,
                            activeUrl = state.activePageUrl.ifBlank { activeInstance.baseUrl },
                            progress = state.progress,
                            canGoBack = state.canGoBack,
                            mtlsSource = activeInstance.mtlsSource,
                            error = state.webError,
                            onGoBack = { if (currentWebView.canGoBack()) currentWebView.goBack() },
                            onHome = { viewModel.requestReloadOrHome(clearError = true) },
                            onReload = {
                                if (state.webError == WebShellError.RendererGone) {
                                    destroyWebView()
                                    val rebuilt = createWebView(scope)
                                    webView = rebuilt
                                    navigateTo(rebuilt, activeInstance)
                                } else {
                                    viewModel.onWebError(null)
                                    currentWebView.reload()
                                }
                            },
                            onOpenSettings = viewModel::openSettings,
                            onOpenMtls = { viewModel.openMtlsSheet() }
                        )
                    }

                    if (state.showSettings) {
                        SettingsSheet(
                            config = config,
                            instances = state.vault.instances,
                            activeInstance = activeInstance,
                            biometricEnabled = state.vault.biometricLockEnabled,
                            onSelectInstance = viewModel::selectInstance,
                            onEditInstance = viewModel::openOnboardingForEdit,
                            onAddInstance = viewModel::openOnboardingForAdd,
                            onDeleteInstance = viewModel::deleteInstance,
                            onConfigureMtls = { viewModel.openMtlsSheet() },
                            onImportCustomCa = {
                                caPickerLauncher.launch(arrayOf("application/x-x509-ca-cert", "application/pkix-cert", "*/*"))
                            },
                            onToggleBiometric = viewModel::toggleBiometricLock,
                            onRunDiagnostics = viewModel::runDiagnosticsForActiveInstance,
                            onClearCache = {
                                webView?.clearCache(true)
                                viewModel.notifyToast("WebView cache cleared")
                            },
                            onDismiss = viewModel::closeSettings
                        )
                    }

                    if (state.showMtlsSheet) {
                        MtlsCertSheet(
                            host = state.mtlsPromptHost,
                            mtlsConfig = config.mtls,
                            currentSource = state.draftMtlsSource,
                            pendingArchiveName = state.pendingPkcs12Name,
                            importError = state.pendingPkcs12Error,
                            onChooseKeyChain = {
                                app.mtlsManager.chooseFromSystemKeyChain(
                                    activity = this@MainActivity,
                                    host = state.mtlsPromptHost ?: activeInstance?.baseUrl?.let { UrlValidator.extractHost(it) },
                                    onSelected = viewModel::onKeyChainAliasSelected
                                )
                            },
                            onPickPkcs12File = {
                                pkcs12PickerLauncher.launch(arrayOf("application/x-pkcs12", "*/*"))
                            },
                            onUnlockPkcs12 = viewModel::unlockAndSavePkcs12,
                            onRevoke = viewModel::revokeMtlsIdentity,
                            onDismiss = viewModel::dismissMtlsSheet
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        fileUploadCallback?.onReceiveValue(null)
        fileUploadCallback = null
        destroyWebView()
        super.onDestroy()
    }

    private fun createWebView(scope: kotlinx.coroutines.CoroutineScope): WebView {
        val client = ShellWebViewClient(
            context = this,
            scope = scope,
            config = viewModel.config,
            mtlsManager = app.mtlsManager,
            activeInstanceHost = {
                viewModel.uiState.value.resolveActiveInstance(viewModel.config)?.baseUrl?.let {
                    UrlValidator.extractHost(it)
                }
            },
            activeMtlsSource = {
                viewModel.uiState.value.resolveActiveInstance(viewModel.config)?.mtlsSource ?: MtlsSource.None
            },
            onPageUrlChanged = viewModel::onPageUrlChanged,
            onCanGoBackChanged = viewModel::onCanGoBackChanged,
            onError = viewModel::onWebError,
            onMtlsPromptNeeded = { host, callback ->
                viewModel.openMtlsSheet(host = host, callback = callback)
            }
        )
        val chrome = ShellChromeClient(
            fileUploadEnabled = viewModel.config.features.fileUpload,
            onProgressChanged = viewModel::onProgressChanged,
            onShowFileChooser = { callback ->
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = callback
                fileUploadLauncher.launch(arrayOf("*/*"))
            }
        )
        return WebEngineFactory.createConfiguredWebView(this, viewModel.config, client, chrome)
    }

    @androidx.annotation.OptIn(WebViewCompat.ExperimentalNavigate::class)
    private fun navigateTo(targetWebView: WebView, profile: InstanceProfile) {
        val state = viewModel.uiState.value
        val headers = state.effectiveHeaders(viewModel.config, profile)
        app.headerProvider.applyHeaders(
            headers = headers,
            instanceBaseUrl = profile.baseUrl,
            originScopedOnly = viewModel.config.headers.originScopedOnly
        )
        viewModel.onWebError(null)
        viewModel.onPageUrlChanged(profile.baseUrl)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEBVIEW_NAVIGATE_EXPERIMENTAL_V1)) {
            runCatching {
                WebViewCompat.navigate(targetWebView, profile.baseUrl, NavigationParameters.Builder().build())
            }.onFailure { targetWebView.loadUrl(profile.baseUrl) }
        } else {
            targetWebView.loadUrl(profile.baseUrl)
        }
    }

    private fun destroyWebView() {
        webView?.let { wv ->
            wv.stopLoading()
            wv.destroy()
        }
        webView = null
    }

    private fun promptBiometric(onSuccess: () -> Unit, onFailure: () -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onSuccess()
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFailure()
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock ${app.appConfig.identity.appName}")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
