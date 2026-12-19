package dev.webshell.mtls

import android.app.Activity
import android.content.Context
import android.security.KeyChain
import android.webkit.ClientCertRequest
import dev.webshell.config.MtlsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.Principal

/**
 * Unified mTLS resolver handling both Android System KeyChain (MDM/hardware-backed)
 * and Tink-encrypted PKCS#12 (.p12 / .pfx) archives.
 */
class MtlsManager(
    private val context: Context,
    private val pkcs12Vault: ClientCertStore
) : IdentityResolver {

    override suspend fun resolveIdentity(source: MtlsSource): UnlockedClientIdentity? =
        withContext(Dispatchers.IO) {
            when (source) {
                MtlsSource.None -> null
                is MtlsSource.KeyChain -> runCatching {
                    val key = KeyChain.getPrivateKey(context, source.alias) ?: return@runCatching null
                    val chain = KeyChain.getCertificateChain(context, source.alias) ?: return@runCatching null
                    UnlockedClientIdentity(privateKey = key, certificateChain = chain)
                }.getOrNull()
                is MtlsSource.Pkcs12 -> pkcs12Vault.unlockIdentity(source)
            }
        }

    fun chooseFromSystemKeyChain(
        activity: Activity,
        host: String? = null,
        port: Int = -1,
        keyTypes: Array<String>? = null,
        principals: Array<Principal>? = null,
        onSelected: (MtlsSource.KeyChain?) -> Unit
    ) {
        val safeKeyTypes = keyTypes?.filter {
            it == "RSA" || it == "EC"
        }?.toTypedArray()?.takeIf { it.isNotEmpty() }

        @Suppress("WrongConstant")
        KeyChain.choosePrivateKeyAlias(
            activity,
            { alias ->
                activity.runOnUiThread {
                    onSelected(alias?.let { MtlsSource.KeyChain(alias = it, host = host) })
                }
            },
            safeKeyTypes,
            principals,
            host,
            port,
            null
        )
    }

    fun handleWebViewClientCertRequest(
        scope: CoroutineScope,
        request: ClientCertRequest,
        configuredSource: MtlsSource,
        onPromptUser: (host: String, onResolved: (UnlockedClientIdentity?) -> Unit) -> Unit
    ) {
        scope.launch(Dispatchers.IO) {
            val identity = resolveIdentity(configuredSource)
            if (identity != null) {
                request.proceed(identity.privateKey, identity.certificateChain)
                return@launch
            }
            withContext(Dispatchers.Main) {
                onPromptUser(request.host) { chosen ->
                    if (chosen != null) {
                        request.proceed(chosen.privateKey, chosen.certificateChain)
                    } else {
                        request.ignore()
                    }
                }
            }
        }
    }
}
