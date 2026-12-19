package dev.webshell

import android.app.Application
import dev.webshell.config.AppConfig
import dev.webshell.config.ProfileVault
import dev.webshell.mtls.MtlsManager
import dev.webshell.mtls.Pkcs12Vault
import dev.webshell.network.ConnectionProbe
import dev.webshell.webengine.HeaderProvider
import dev.webshell.webengine.ProfileHeaderProvider
import dev.webshell.webengine.WebEngineFactory

class CompanionApp : Application() {

    lateinit var appConfig: AppConfig
        private set
    lateinit var profileVault: ProfileVault
        private set
    lateinit var pkcs12Vault: Pkcs12Vault
        private set
    lateinit var mtlsManager: MtlsManager
        private set
    lateinit var headerProvider: HeaderProvider
        private set
    lateinit var connectionProbe: ConnectionProbe
        private set

    override fun onCreate() {
        super.onCreate()
        appConfig = AppConfig.fromBuildConfig()
        profileVault = ProfileVault(this)
        pkcs12Vault = Pkcs12Vault(profileVault)
        mtlsManager = MtlsManager(this, pkcs12Vault)
        headerProvider = ProfileHeaderProvider()
        connectionProbe = ConnectionProbe()

        val warmupUrl = appConfig.endpoint.defaultUrl.takeIf { it.isNotBlank() }
        WebEngineFactory.warmup(this, appConfig, warmupUrl)
    }
}
