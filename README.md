# Android WebShell — Universal Companion App Shell

A lightweight, reusable, config-driven Android shell built on **Android 16 (`targetSdk = 36`)**, **Jetpack Compose (Material 3)**, **`androidx.webkit:1.18.0`**, and **Zero-GMS** — designed to stamp out branded APK releases for any web UI, dashboard, AI interface, or self-hosted service via a single `app-config.json`.

## Key Features
- **One Core Engine, Any Number of Apps** — Drop a folder in `apps/<slug>/app-config.json` and Gradle auto-creates a flavor with baked `appId`, `appName`, colors, splash theme, and `network_security_config.xml`.
- **Baked Build-Time Identity** — App name, package ID, adaptive + Android 13+ monochrome icons, and theme tokens are compiled in (never dynamically renamed or swapped at runtime).
- **Per-Feature Developer Policy** — Every configurable option (`endpoint`, `multiInstance`, `headers`, `mtls`, `biometricLock`, `diagnostics`) supports `DISABLED`, `LOCKED_HIDDEN`, `READ_ONLY`, or `USER_EDITABLE`.
- **Granular Chrome Control** — Toggle the entire bar/rail or individual elements (`Logo`, `App Name`, `URL/Host`, `mTLS Badge`, `Refresh`, `Settings`, `Progress Bar`, `Pull-to-Refresh`, `Floating Gear`).
- **Origin-Scoped Custom Headers** — Uses stable `Profile.addCustomHeader()` (`androidx.webkit:1.18.0`) so headers attach to navigations, sub-resources, `fetch()`, service workers, and prefetch without leaking to third-party origins. *(Note: WebSocket handshakes are not covered by `Profile.addCustomHeader`; use cookies or short-lived query tokens.)*
- **Dual-Mode mTLS** — System `KeyChain` (MDM/hardware-backed) and in-app `.p12`/`.pfx` import encrypted with **Google Tink AEAD + Android Keystore** (zero deprecated `EncryptedSharedPreferences`).
- **Built-In Connection Probe** — Lightweight `OkHttp` diagnostic check run only during onboarding/diagnostics (never proxies WebView traffic).
- **Modern Android Security & Resilience** — Edge-to-edge `WindowInsets`, Predictive Back, adaptive large-screen `NavigationRail` (`sw ≥ 600dp`), `onRenderProcessGone()` recovery, strict fail-closed `onReceivedSslError()`, and `allowBackup="false"`.

## Quick Start
```bash
# Run unit tests for the universal companion flavor
./gradlew testDefaultCompanionDebugUnitTest

# Build universal companion APK (all options exposed)
./gradlew assembleDefaultCompanionDebug

# Build zero-UI fixed-endpoint sample APK
./gradlew assembleLockedSampleDebug
```

## Stamping Out a New Branded App
1. Copy `apps/_template/` to `apps/<your-slug>/`.
2. Edit `apps/<your-slug>/app-config.json`.
3. *(Optional)* Add custom adaptive/monochrome icons in `app/src/<camelCaseFlavor>/res/`.
4. Run `./gradlew assemble<CamelCaseFlavor>Release`.

For the full schema reference, icon safe-zone rules, CI registration steps, known wiring gaps, and a copy-paste AI agent prompt, see [docs/STAMP_OUT_GUIDE.md](docs/STAMP_OUT_GUIDE.md) and [ARCHITECTURE.md](ARCHITECTURE.md).
