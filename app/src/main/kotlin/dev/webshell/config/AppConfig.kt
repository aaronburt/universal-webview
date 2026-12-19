package dev.webshell.config

import dev.webshell.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class FeaturePolicy {
    DISABLED,
    LOCKED_HIDDEN,
    READ_ONLY,
    USER_EDITABLE
}

@Serializable
enum class DistributionProfile {
    storeStrict,
    selfHostedFlexible
}

@Serializable
data class AppConfig(
    val schemaVersion: Int = 1,
    val identity: IdentityConfig = IdentityConfig(),
    val chrome: ChromeConfig = ChromeConfig(),
    val distribution: DistributionConfig = DistributionConfig(),
    val endpoint: EndpointConfig = EndpointConfig(),
    val headers: HeadersConfig = HeadersConfig(),
    val mtls: MtlsConfig = MtlsConfig(),
    val features: FeaturesConfig = FeaturesConfig(),
    val performance: PerformanceConfig = PerformanceConfig()
) {
    companion object {
        private val parser = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun fromBuildConfig(): AppConfig =
            runCatching {
                parser.decodeFromString(serializer(), BuildConfig.APP_CONFIG_JSON)
            }.getOrElse { AppConfig() }
    }
}

@Serializable
data class IdentityConfig(
    val appId: String = "dev.webshell.companion",
    val appName: String = "Companion App",
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val primaryColor: String = "#2563EB",
    val surfaceLight: String = "#FFFFFF",
    val surfaceDark: String = "#0F172A",
    val enableDynamicColor: Boolean = false
)

@Serializable
data class ChromeConfig(
    val enabled: Boolean = true,
    val showLogo: Boolean = true,
    val showAppName: Boolean = true,
    val showHost: Boolean = true,
    val showMtlsBadge: Boolean = true,
    val showReloadButton: Boolean = true,
    val showSettingsButton: Boolean = true,
    val showProgressBar: Boolean = true,
    val pullToRefresh: Boolean = true,
    val showFloatingGearWhenHidden: Boolean = true
)

@Serializable
data class DistributionConfig(
    val profile: DistributionProfile = DistributionProfile.storeStrict,
    val allowUserLanCleartext: Boolean = false,
    val allowUserCaImport: Boolean = true,
    val githubRepo: String = ""
) {
    val effectiveAllowLanCleartext: Boolean
        get() = profile == DistributionProfile.selfHostedFlexible && allowUserLanCleartext
}

@Serializable
data class EndpointConfig(
    val policy: FeaturePolicy = FeaturePolicy.USER_EDITABLE,
    val defaultUrl: String = "",
    val multiInstancePolicy: FeaturePolicy = FeaturePolicy.USER_EDITABLE,
    val externalAuthHosts: List<String> = emptyList()
)

@Serializable
data class CustomHeaderEntry(
    val name: String,
    val value: String,
    val originRules: Set<String> = emptySet()
)

@Serializable
data class HeadersConfig(
    val policy: FeaturePolicy = FeaturePolicy.USER_EDITABLE,
    val defaults: List<CustomHeaderEntry> = emptyList(),
    val originScopedOnly: Boolean = true
)

@Serializable
data class MtlsConfig(
    val policy: FeaturePolicy = FeaturePolicy.USER_EDITABLE,
    val allowKeyChain: Boolean = true,
    val allowPkcs12Import: Boolean = true,
    val bundledCaFile: String? = null
)

@Serializable
data class FeaturesConfig(
    val connectionProbe: Boolean = true,
    val biometricLockPolicy: FeaturePolicy = FeaturePolicy.USER_EDITABLE,
    val fileUpload: Boolean = true,
    val downloads: Boolean = true,
    val diagnosticsPolicy: FeaturePolicy = FeaturePolicy.USER_EDITABLE,
    val javaScriptEnabled: Boolean = true,
    val domStorageEnabled: Boolean = true
)

@Serializable
data class PerformanceConfig(
    val downloadFavicons: Boolean = false,
    val maxHttpCacheBytes: Long = 52_428_800L
)
