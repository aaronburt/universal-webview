# Architecture

`universal-webview` is a **single-core, config-driven Android shell** built on **Android 16 (`targetSdk = 36`, `minSdk = 26`)**, **Jetpack Compose (Material 3)**, and **`androidx.webkit:1.18.0`**, with **Zero-GMS** dependencies.

## Layers

```text
apps/<slug>/app-config.json   (declarative brand + policy + chrome config)
            │
            ▼  (Gradle flavor generator in app/build.gradle.kts)
BuildConfig.APP_CONFIG_JSON + brand_colors.xml + network_security_config.xml
            │
            ▼
┌─────────────────────────────────────────────────────────────────────────┐
│ Presentation (ui/)                                                      │
│  MainActivity (thin host) ──► ShellViewModel (StateFlow<ShellUiState>)  │
│  WebShellScreen · OnboardingScreen · SettingsSheet · MtlsCertSheet      │
└───────────────────┬───────────────────────────────┬─────────────────────┘
                    │                               │
                    ▼                               ▼
┌───────────────────────────────────┐  ┌──────────────────────────────────┐
│ WebEngine (webengine/)            │  │ Security & Diagnostics           │
│  WebEngineFactory                 │  │  ProfileVault (DataStore + Tink) │
│  HeaderProvider (Profile API)     │  │  Pkcs12Vault / MtlsManager       │
│  ShellWebViewClient (mTLS / SSL)  │  │  TrustManagerHelper              │
│  ShellChromeClient (progress/SAF) │  │  ConnectionProbe (OkHttp only)   │
└───────────────────────────────────┘  └──────────────────────────────────┘
```

## Design Invariants

1. **Baked Identity Only** — `appName`, `appId`, launcher icons (adaptive + Android 13+ monochrome), and theme tokens are compiled in at build time. Users never rename the app or swap the launcher icon at runtime.
2. **Per-Feature Policy Gating** — Every user-facing capability (`endpoint`, `multiInstance`, `headers`, `mtls`, `biometricLock`, `diagnostics`) is strictly gated by `FeaturePolicy` (`DISABLED`, `LOCKED_HIDDEN`, `READ_ONLY`, `USER_EDITABLE`).
3. **Origin-Scoped Headers** — `ProfileHeaderProvider` uses stable `Profile.addCustomHeader()` (`androidx.webkit:1.18.0`) and enforces HTTPS-only exact origins so credentials never leak to third-party domains.
4. **No Request Proxying** — `OkHttp` is used **only** by `ConnectionProbe` during onboarding/diagnostics. `WebView` traffic flows natively through Chromium, preserving POST bodies, cookies, redirects, and service workers.
5. **Fail-Closed TLS** — `ShellWebViewClient.onReceivedSslError()` always calls `handler.cancel()`. Private CAs must be explicitly pinned per instance or bundled at build time.
6. **Hardware-Backed Encrypted Storage** — Replaces deprecated `EncryptedSharedPreferences` with Jetpack DataStore + Google Tink (`AES256_GCM`) keyed via Android Keystore, with `allowBackup="false"`.
7. **Zero-Leak Lifecycle** — `MainActivity.onDestroy()` clears pending file-upload callbacks and calls `WebView.stopLoading()` + `WebView.destroy()`. `onRenderProcessGone()` rebuilds a fresh WebView without crashing the host app.

## Known Platform Caveats

- **WebSockets** — Neither `Profile.addCustomHeader()` nor experimental `addHeaderInterceptor` attaches headers to WebSocket handshakes. Use session cookies or short-lived token query parameters.
- **Rotating Headers** — `Profile.addCustomHeader()` targets fixed header values (e.g., proxy auth secrets, channel/tenant IDs). `HeaderProvider` isolates this call so migrating to `addHeaderInterceptor` (`androidx.webkit:1.19.0+`) when stable is a single-file swap.
- **External OAuth** — Configure `endpoint.externalAuthHosts` to bounce SSO flows (e.g. Google Sign-In) out to Chrome Custom Tabs instead of embedded WebView.
