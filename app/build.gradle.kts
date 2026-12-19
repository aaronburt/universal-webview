import groovy.json.JsonOutput
import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

/**
 * Discovers every flavor directory under ../apps/ (ignoring directories prefixed with '_')
 * that contains an app-config.json file.
 *
 * Adding a new branded app requires zero edits to build files:
 *   copy apps/_template/ -> apps/<your-slug>/ and edit app-config.json.
 */
fun slugToFlavorName(slug: String): String {
    val parts = slug.split("-", "_").filter { it.isNotBlank() }
    return parts.mapIndexed { idx, part ->
        if (idx == 0) part.lowercase() else part.replaceFirstChar { it.uppercaseChar() }
    }.joinToString("")
}

fun escapeKotlinString(raw: String): String =
    raw.replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")

data class BrandEntry(
    val slug: String,
    val flavorName: String,
    val configFile: File,
    val rawJson: String,
    val parsed: Map<*, *>
)

val appsDir = rootProject.file("apps")
val brandEntries: List<BrandEntry> = appsDir.listFiles()
    ?.filter { it.isDirectory && !it.name.startsWith("_") && File(it, "app-config.json").isFile }
    ?.sortedBy { it.name }
    ?.map { dir ->
        val cfgFile = File(dir, "app-config.json")
        val raw = cfgFile.readText(Charsets.UTF_8)
        @Suppress("UNCHECKED_CAST")
        val parsed = JsonSlurper().parseText(raw) as Map<*, *>
        BrandEntry(
            slug = dir.name,
            flavorName = slugToFlavorName(dir.name),
            configFile = cfgFile,
            rawJson = JsonOutput.toJson(parsed), // Compact canonical JSON for BuildConfig
            parsed = parsed
        )
    }
    ?: emptyList()

if (brandEntries.isEmpty()) {
    throw GradleException("No app profiles found under ${appsDir.absolutePath}. Add at least one apps/<slug>/app-config.json.")
}

val generatedResDir = layout.buildDirectory.dir("generated/webshellRes")

android {
    namespace = "dev.webshell"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    flavorDimensions += "brand"

    productFlavors {
        brandEntries.forEach { brand ->
            val identity = brand.parsed["identity"] as Map<*, *>
            val distribution = brand.parsed["distribution"] as Map<*, *>
            val distProfile = distribution["profile"]?.toString() ?: "storeStrict"
            val allowLanCleartext = (distribution["allowUserLanCleartext"] as? Boolean) == true &&
                distProfile == "selfHostedFlexible"
            val allowUserCa = (distribution["allowUserCaImport"] as? Boolean) == true

            val flavorDir = generatedResDir.get().dir(brand.flavorName).asFile
            val xmlDir = File(flavorDir, "xml")
            val valuesDir = File(flavorDir, "values")
            xmlDir.mkdirs()
            valuesDir.mkdirs()

            // Generate per-flavor network_security_config.xml
            val trustAnchors = buildString {
                appendLine("""            <certificates src="system" />""")
                if (allowUserCa) {
                    appendLine("""            <certificates src="user" />""")
                }
            }
            val nscXml = """<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config cleartextTrafficPermitted="${allowLanCleartext}">
        <trust-anchors>
$trustAnchors        </trust-anchors>
    </base-config>
    <debug-overrides>
        <trust-anchors>
            <certificates src="user" />
        </trust-anchors>
    </debug-overrides>
</network-security-config>
""".trimIndent()
            File(xmlDir, "network_security_config.xml").writeText(nscXml, Charsets.UTF_8)

            // Generate baked primary color token so Splash Screen matches brand instantly
            val primaryColor = identity["primaryColor"]?.toString() ?: "#2563EB"
            val surfaceLight = identity["surfaceLight"]?.toString() ?: "#FFFFFF"
            val surfaceDark = identity["surfaceDark"]?.toString() ?: "#0F172A"
            val brandColorsXml = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="brand_primary">$primaryColor</color>
    <color name="brand_surface_light">$surfaceLight</color>
    <color name="brand_surface_dark">$surfaceDark</color>
</resources>
""".trimIndent()
            File(valuesDir, "brand_colors.xml").writeText(brandColorsXml, Charsets.UTF_8)

            // Copy optional bundled CA cert into res/raw/bundled_ca.pem if provided
            val mtlsMap = brand.parsed["mtls"] as? Map<*, *>
            val bundledCaRel = mtlsMap?.get("bundledCaFile")?.toString()
            if (!bundledCaRel.isNullOrBlank()) {
                val srcCa = File(brand.configFile.parentFile, bundledCaRel)
                if (srcCa.isFile) {
                    val rawDir = File(flavorDir, "raw").apply { mkdirs() }
                    srcCa.copyTo(File(rawDir, "bundled_ca.pem"), overwrite = true)
                } else {
                    throw GradleException("Configured bundledCaFile not found: ${srcCa.absolutePath}")
                }
            }

            create(brand.flavorName) {
                dimension = "brand"
                applicationId = identity["appId"]?.toString()
                    ?: throw GradleException("Missing identity.appId in ${brand.configFile}")
                versionCode = (identity["versionCode"] as? Number)?.toInt() ?: 1
                versionName = identity["versionName"]?.toString() ?: "1.0.0"

                val appName = identity["appName"]?.toString() ?: "Companion App"
                resValue("string", "app_name", appName)
                buildConfigField("String", "BRAND_SLUG", "\"${escapeKotlinString(brand.slug)}\"")
                buildConfigField("String", "APP_CONFIG_JSON", "\"${escapeKotlinString(brand.rawJson)}\"")
                buildConfigField("boolean", "ALLOW_LAN_CLEARTEXT", allowLanCleartext.toString())
            }
        }
    }

    sourceSets {
        brandEntries.forEach { brand ->
            named(brand.flavorName) {
                res.srcDir(generatedResDir.get().dir(brand.flavorName))
            }
        }
    }

    signingConfigs {
        // Optional release signing via env vars (used by GitHub Actions release-apk.yml)
        val ksPath = System.getenv("ANDROID_KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank() && File(ksPath).isFile) {
            create("releaseEnv") {
                storeFile = File(ksPath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val envSigning = signingConfigs.findByName("releaseEnv")
            if (envSigning != null) {
                signingConfig = envSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.google.tink.android)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.kotlinx.coroutines.test)
}

jacoco {
    toolVersion = "0.8.12"
}

val coverageIncludes = listOf(
    "**/dev/webshell/config/AppConfig*.class",
    "**/dev/webshell/config/IdentityConfig*.class",
    "**/dev/webshell/config/ChromeConfig*.class",
    "**/dev/webshell/config/DistributionConfig*.class",
    "**/dev/webshell/config/EndpointConfig*.class",
    "**/dev/webshell/config/HeadersConfig*.class",
    "**/dev/webshell/config/MtlsConfig*.class",
    "**/dev/webshell/config/FeaturesConfig*.class",
    "**/dev/webshell/config/PerformanceConfig*.class",
    "**/dev/webshell/config/CustomHeaderEntry*.class",
    "**/dev/webshell/config/InstanceProfile*.class",
    "**/dev/webshell/config/MtlsSource*.class",
    "**/dev/webshell/config/VaultState*.class",
    "**/dev/webshell/config/UrlValidator*.class",
    "**/dev/webshell/mtls/Pkcs12Vault*.class",
    "**/dev/webshell/mtls/UnlockedClientIdentity*.class",
    "**/dev/webshell/network/TrustManagerHelper*.class",
    "**/dev/webshell/network/ConnectionProbe*.class",
    "**/dev/webshell/network/ProbeReport*.class",
    "**/dev/webshell/network/ProbeStep*.class",
    "**/dev/webshell/network/ProbeStatus*.class",
    "**/dev/webshell/ui/ShellUiState*.class",
    "**/dev/webshell/ui/ShellViewModel*.class"
)

val coverageExcludes = listOf(
    "**/*\$\$serializer.class",
    "**/*\$Companion.class",
    "**/*\$Factory.class",
    "**/R.class",
    "**/R\$*.class",
    "**/BuildConfig*.class"
)

val coverageClasses = fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/defaultCompanionDebug")) {
    include(coverageIncludes)
    exclude(coverageExcludes)
}

val coverageExec = fileTree(layout.buildDirectory.dir("jacoco")) {
    include("testDefaultCompanionDebugUnitTest.exec")
}

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("testDefaultCompanionDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(false)
    }
    sourceDirectories.setFrom(files("src/main/kotlin"))
    classDirectories.setFrom(coverageClasses)
    executionData.setFrom(coverageExec)
}

tasks.register<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    dependsOn("testDefaultCompanionDebugUnitTest")
    sourceDirectories.setFrom(files("src/main/kotlin"))
    classDirectories.setFrom(coverageClasses)
    executionData.setFrom(coverageExec)
    violationRules {
        rule {
            element = "BUNDLE"
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.95".toBigDecimal()
            }
            limit {
                counter = "INSTRUCTION"
                value = "COVEREDRATIO"
                minimum = "0.90".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

