# Universal WebView — Developer & AI Agent Stamp-Out Guide

This guide gives **zero-ambiguity, step-by-step instructions** for stamping out a brand-new, signed, Android 16 (`targetSdk = 36`) APK from `aaronburt/universal-webview` without missing a single config key, asset constraint, CI update, or security invariant.

---

## 0. Non-Negotiable Architecture Rules

Before creating or editing anything, keep these invariants intact:

1. **Recommended pattern — keep the core Kotlin code (`app/src/main/kotlin/`) untouched when branding.** You're completely free to fork this repo and edit the code however you like, but keeping per-app changes inside `apps/<slug>/` and `app/src/<flavorName>/res/` (either in this repo or in a fork that tracks `upstream`) is the recommended approach — it keeps every app effortless to stamp out and makes pulling future SDK, WebKit, or security updates a clean one-step merge instead of manual porting.
2. **Identity is ALWAYS baked at build time.** Never add runtime launcher icon switching (`<activity-alias>`), user-uploaded launcher icons, or dynamic app renaming.
3. **Never disable TLS globally.** Never add `handler.proceed()` in `ShellWebViewClient.onReceivedSslError()`.
4. **Never proxy WebView traffic through OkHttp** (`shouldInterceptRequest` + OkHttp strips POST bodies and misses redirects). `OkHttp` is strictly for `ConnectionProbe`.
5. **Never switch storage to `EncryptedSharedPreferences`** (deprecated). Use `ProfileVault` (Jetpack DataStore + Google Tink `AES256_GCM` + Android Keystore).
6. **Keep `allowBackup="false"` and `data_extraction_rules.xml` intact.**
7. **Keep the app Zero-GMS.** Do not add Firebase / Google Play Services dependencies unless explicitly requested.

---

## 1. Pick Your Slug & Know All Derived Names

Pick a lowercase **slug** using only letters, digits, and hyphens (e.g., `jammy-chat`, `home-dash`).

`app/build.gradle.kts` converts `<slug>` using `slugToFlavorName()`:
- Splits on `-` and `_`, lowercases the first segment, TitleCases each remaining segment, and joins them.

| Input `<slug>` | Directory | Gradle `flavorName` | Resource Override Path | Gradle Task Prefix |
| :--- | :--- | :--- | :--- | :--- |
| `jammy` | `apps/jammy/` | `jammy` | `app/src/jammy/res/` | `Jammy` |
| `home-dash` | `apps/home-dash/` | `homeDash` | `app/src/homeDash/res/` | `HomeDash` |
| `my_ai_app` | `apps/my_ai_app/` | `myAiApp` | `app/src/myAiApp/res/` | `MyAiApp` |

> **Rule:** Never prefix a real app folder with `_` (directories starting with `_`, like `apps/_template/`, are ignored by Gradle).

---

## 2. Step-by-Step Stamp-Out Procedure

### Step 1 — Copy the Template
```bash
cp -r apps/_template apps/<slug>
```
Remove `apps/<slug>/README.md` if you don't need it.

### Step 2 — Author `apps/<slug>/app-config.json`
Fill out **every** section deliberately. Refer to the exact field reference in [Section 3](#3-complete-app-configjson-reference) and preset recipes in [Section 4](#4-common-configuration-recipes).

Validate JSON syntax before building:
```bash
python3 -m json.tool apps/<slug>/app-config.json > /dev/null && echo "JSON_OK"
```

### Step 3 — Override App Icon & Splash Vector (Optional but Recommended)
Create flavor-specific icon overrides under `app/src/<flavorName>/res/drawable/`:

- `app/src/<flavorName>/res/drawable/ic_launcher_foreground.xml`
- `app/src/<flavorName>/res/drawable/ic_launcher_monochrome.xml`

**Critical Vector Constraints (easy to get wrong!):**
- Canvas: `android:width="108dp" android:height="108dp"`, `viewportWidth="108"`, `viewportHeight="108"`.
- **Safe zone:** Keep ALL visible artwork inside the center **`66dp` circle** (coordinates roughly `21..87` on both X and Y axes). OEM circle/squircle/rounded-square masks clip anything outside that zone.
- **Monochrome layer:** Use `#000000` solid paths (Android 13+ automatically tints it to match the user's wallpaper theme).
- **Single-color vs. multi-color gotcha:** `ic_launcher_foreground` is currently reused in:
  1. Adaptive launcher icon (rendered on top of `@color/brand_primary`)
  2. Android 12+ Splash Screen (`windowSplashScreenAnimatedIcon`)
  3. Compose UI (`OnboardingScreen`, `SettingsSheet`, `WebShellScreen`) via `Icon(..., tint = MaterialTheme.colorScheme.primary)`!
  - If your new logo is **multi-color**, keep `ic_launcher_foreground.xml` multi-color for the launcher/splash **and** add a separate drawable for in-app UI (or swap `Icon(..., tint = ...)` to `Image(...)` in Compose) so Compose doesn't flatten your logo into a single solid color blob.
- **Adaptive icon background:** Defaults to `@color/brand_primary` (auto-generated from `identity.primaryColor`). Override `app/src/<flavorName>/res/mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` only if you need a custom gradient/multi-layer background.

> **Do NOT** put `app_name` or `brand_colors.xml` in `res/values/` — Gradle auto-generates both from `app-config.json`.

### Step 4 — Verify Custom CA / mTLS Files (If Applicable)
If `mtls.bundledCaFile` is set (e.g., `"ca-bundle.pem"`):
- Place the PEM file at `apps/<slug>/ca-bundle.pem`.
- Gradle copies it to `build/generated/webshellRes/<flavorName>/raw/bundled_ca.pem` (build fails if the file is missing).
- **Important current limitation (see [Section 6](#6-known-gotchas--current-wiring-gaps)):** Today `bundled_ca.pem` is copied into `res/raw/`, **not** yet referenced in the generated `network_security_config.xml` or loaded automatically by `ConnectionProbe`. If your app requires a bundled private root CA, wire `<certificates src="@raw/bundled_ca" />` inside `app/build.gradle.kts`'s `nscXml` generator and pass `resources.openRawResource(R.raw.bundled_ca)` into `ConnectionProbe`.

### Step 5 — Register the New Flavor in GitHub Actions Workflows
`app/build.gradle.kts` and **`.github/workflows/pr-build.yml`** both auto-discover new folders under `apps/`, **but `ci.yml` and `release-apk.yml` do NOT auto-discover them yet**. Update both files:

1. **`.github/workflows/ci.yml`** — add `test<TaskPrefix>DebugUnitTest`.
2. **`.github/workflows/release-apk.yml`** — add `<flavorName>` to `strategy.matrix.flavor`:
   ```yaml
   strategy:
     matrix:
       flavor: [defaultCompanion, lockedSample, <flavorName>]
   ```

### Step 6 — Check App Signing & Package ID Uniqueness
- Choose a globally unique reverse-DNS `identity.appId` (e.g., `dev.<owner>.<slug>`). Never reuse an existing flavor's `appId`.
- Debug builds automatically append `.debug` and `-debug`, so debug and release can sit side by side on the same phone.
- For GitHub Releases signed APKs, ensure these repository secrets are configured (once per repo):
  - `ANDROID_KEYSTORE_BASE64` (`base64 -w0 release.jks`)
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
- **Never commit** `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `keystore.properties`, or `local.properties`.

### Step 7 — Run the Full Verification Suite
Replace `<TaskPrefix>` and `<flavorName>` with your derived names:

```bash
# 1. Unit tests
./gradlew test<TaskPrefix>DebugUnitTest

# 2. Android Lint (must exit 0 with zero errors)
./gradlew lint<TaskPrefix>Debug

# 3. Debug APK build
./gradlew assemble<TaskPrefix>Debug

# 4. R8 minified Release APK build
./gradlew assemble<TaskPrefix>Release

# 5. 16 KB memory page-size alignment check
/opt/android-sdk/build-tools/35.0.0/zipalign -c -P 16 4 \
  app/build/outputs/apk/<flavorName>/release/app-<flavorName>-release*.apk

# 6. Check SHA-256 and APK size
ls -lh app/build/outputs/apk/<flavorName>/release/*.apk
sha256sum app/build/outputs/apk/<flavorName>/release/*.apk
```

### Step 8 — Manual Device Smoke Test Checklist
Before cutting a GitHub release tag (`v*`):
- [ ] Cold launch shows correct **baked app name**, **adaptive icon** (circle/squircle/square), **Android 13+ monochrome icon**, and **light/dark Splash Screen**.
- [ ] Edge-to-edge layout has zero overlap with status bar, punch-hole cutout, gesture nav bar, or keyboard (IME).
- [ ] Rotate phone / resize split-screen / test foldable or tablet (`sw >= 600dp`) — **page does NOT reload** and `NavigationRail` appears when `chrome.enabled = true`.
- [ ] Swipe back on inner pages navigates WebView history; swipe back at root plays Predictive Back exit animation.
- [ ] Verify exact `chrome.*` toggles match expectations (including zero-UI if disabled).
- [ ] If `endpoint.policy == USER_EDITABLE`: test onboarding URL validation, `Test Connection` probe, editing, and switching/deleting instances.
- [ ] If custom headers are configured: verify server logs show headers on navigation, `fetch()`, and sub-resources — and **NOT** on third-party origins.
- [ ] If mTLS is enabled: test System `KeyChain` selection and `.p12`/`.pfx` import (correct & wrong password), revoke, and reconnect.
- [ ] If VPN/LAN is targeted: verify over WireGuard/Tailscale/LAN while on mobile data and Wi-Fi.
- [ ] Toggle Airplane Mode → Offline fallback appears and Retry recovers cleanly.
- [ ] Visit an untrusted HTTPS cert → TLS Blocked screen appears (**no unsafe bypass**).
- [ ] Confirm **zero** leftover references to `default-companion`, `locked-sample`, or `example.com`.

---

## 3. Complete `app-config.json` Reference

### `FeaturePolicy` Values
| Value | Meaning |
| :--- | :--- |
| `"DISABLED"` | Turned off completely (omitted from UI and pipeline). |
| `"LOCKED_HIDDEN"` | Enforced from build-time config defaults; hidden from end user. |
| `"READ_ONLY"` | Shown in Settings for transparency/support; cannot be edited. |
| `"USER_EDITABLE"` | Exposed as interactive Material 3 controls; persisted in Tink-encrypted DataStore. |

### Schema Sections

| Key | Type | Notes / Rules |
| :--- | :--- | :--- |
| `schemaVersion` | `Int` | Always `1`. |
| `identity.appId` | `String` | **Required.** Unique reverse-DNS package ID. |
| `identity.appName` | `String` | **Required.** Baked launcher label (`@string/app_name`). |
| `identity.versionName` | `String` | SemVer display version (e.g. `"1.0.0"`). |
| `identity.versionCode` | `Int` | Strictly incrementing integer per release. |
| `identity.primaryColor` | `Hex String` | `#RRGGBB` — drives adaptive icon background & Material 3 primary. |
| `identity.surfaceLight` | `Hex String` | `#RRGGBB` — light Splash Screen & scaffold background. |
| `identity.surfaceDark` | `Hex String` | `#RRGGBB` — dark Splash Screen & scaffold background. |
| `identity.enableDynamicColor` | `Boolean` | Android 12+ Material You wallpaper colors (`false` preserves brand colors). |
| `chrome.enabled` | `Boolean` | `false` hides the entire TopBar / NavigationRail. |
| `chrome.showLogo` | `Boolean` | Shows/hides icon inside TopBar / Rail. |
| `chrome.showAppName` | `Boolean` | Shows/hides title in TopBar. |
| `chrome.showHost` | `Boolean` | Shows/hides monospace host subtitle in TopBar. |
| `chrome.showMtlsBadge` | `Boolean` | Shows/hides mTLS shield indicator when mTLS is active. |
| `chrome.showReloadButton` | `Boolean` | Shows/hides reload icon. |
| `chrome.showSettingsButton` | `Boolean` | Shows/hides settings gear icon. |
| `chrome.showProgressBar` | `Boolean` | Shows/hides `2.5dp` loading bar along top edge. |
| `chrome.pullToRefresh` | `Boolean` | Enables/disables `PullToRefreshBox`. Disable for canvas/map/chat apps with custom pull gestures! |
| `chrome.showFloatingGearWhenHidden` | `Boolean` | When `chrome.enabled = false`, shows a subtle corner gear button. Set `false` for pure zero-UI. |
| `distribution.profile` | `"storeStrict"` \| `"selfHostedFlexible"` | Use `"storeStrict"` for HTTPS-only hardened builds. Use `"selfHostedFlexible"` ONLY when LAN/VPN cleartext HTTP is genuinely needed. |
| `distribution.allowUserLanCleartext` | `Boolean` | **Silently forced `false` unless `profile == "selfHostedFlexible"`.** Even then, `UrlValidator` permits HTTP **only** for `localhost`, `*.local`, `*.internal`, `*.home.arpa`, `*.ts.net`, RFC1918, and Tailscale `100.64.0.0/10`. |
| `distribution.allowUserCaImport` | `Boolean` | Adds `<certificates src="user" />` to generated `network_security_config.xml` and shows Private CA import button in Settings when URL is editable. |
| `distribution.githubRepo` | `String` | Optional `"owner/repo"` metadata (see [Section 6](#6-known-gotchas--current-wiring-gaps)). |
| `endpoint.policy` | `FeaturePolicy` | If `"LOCKED_HIDDEN"`, `defaultUrl` **must** be a valid non-empty URL. |
| `endpoint.defaultUrl` | `String` | Pre-filled URL (or required fixed URL when locked). |
| `endpoint.multiInstancePolicy` | `FeaturePolicy` | `"USER_EDITABLE"` enables instance label + Add/Switch/Delete servers in Settings. |
| `endpoint.externalAuthHosts` | `String[]` | Hostnames bounced out to Chrome Custom Tabs (e.g. `["accounts.google.com"]`) because Google blocks OAuth in embedded WebViews. |
| `headers.policy` | `FeaturePolicy` | Governs custom headers. |
| `headers.defaults` | `Array` | Objects of `{ "name": "...", "value": "...", "originRules": ["https://host"] }`. |
| `headers.originScopedOnly` | `Boolean` | Keep `true`. Only `https://` origins are accepted by `ProfileHeaderProvider`. |
| `mtls.policy` | `FeaturePolicy` | Governs mTLS client certificate authentication. |
| `mtls.allowKeyChain` | `Boolean` | Allows picking from Android System `KeyChain`. |
| `mtls.allowPkcs12Import` | `Boolean` | Allows importing `.p12`/`.pfx` into Tink-encrypted DataStore. |
| `mtls.bundledCaFile` | `String \| null` | Relative filename inside `apps/<slug>/` (see [Section 6](#6-known-gotchas--current-wiring-gaps)). |
| `features.connectionProbe` | `Boolean` | Enables OkHttp diagnostic check during onboarding/settings. |
| `features.biometricLockPolicy` | `FeaturePolicy` | Controls optional `BiometricPrompt` gate on launch. |
| `features.fileUpload` | `Boolean` | Enables SAF `OpenMultipleDocuments` file chooser. |
| `features.downloads` | `Boolean` | Reserved flag (see [Section 6](#6-known-gotchas--current-wiring-gaps)). |
| `features.diagnosticsPolicy` | `FeaturePolicy` | Shows/hides diagnostics button on error screens and Settings. |
| `features.javaScriptEnabled` | `Boolean` | Keep `true` for modern web apps. |
| `features.domStorageEnabled` | `Boolean` | Keep `true` for `localStorage` / `IndexedDB`. |
| `performance.downloadFavicons` | `Boolean` | `false` saves RAM & bandwidth via `WebSettingsCompat.setDownloadFaviconsEnabled`. |
| `performance.maxHttpCacheBytes` | `Long` | Reserved flag (see [Section 6](#6-known-gotchas--current-wiring-gaps)). |

---

## 4. Common Configuration Recipes

### Recipe A — Pure Zero-UI Fixed-Endpoint App
- `chrome`: **all `false`** (including `enabled`, `showProgressBar`, `pullToRefresh`, `showFloatingGearWhenHidden`)
- `distribution.profile`: `"storeStrict"`, `allowUserLanCleartext`: `false`, `allowUserCaImport`: `false`
- `endpoint.policy`: `"LOCKED_HIDDEN"`, `defaultUrl`: `"https://app.yourdomain.com"`, `multiInstancePolicy`: `"DISABLED"`
- `headers.policy`: `"LOCKED_HIDDEN"` (or `"DISABLED"`), `mtls.policy`: `"DISABLED"` (or `"LOCKED_HIDDEN"`)
- `features.connectionProbe`: `false`, `biometricLockPolicy`: `"DISABLED"`, `diagnosticsPolicy`: `"DISABLED"`

### Recipe B — Self-Hosted Companion App (Home Assistant / AI Chat Style)
- `chrome`: `enabled: true`, choose whichever bar elements fit (tip: set `pullToRefresh: false` if the web UI is a chat/canvas app that handles its own scroll!)
- `distribution.profile`: `"selfHostedFlexible"`, `allowUserLanCleartext`: `true`, `allowUserCaImport`: `true`
- `endpoint.policy`: `"USER_EDITABLE"`, `defaultUrl`: `""`, `multiInstancePolicy`: `"USER_EDITABLE"`
- `endpoint.externalAuthHosts`: `["accounts.google.com", "github.com"]` (add any SSO provider)
- `headers.policy`: `"USER_EDITABLE"`, `mtls.policy`: `"USER_EDITABLE"`
- `features.connectionProbe`: `true`, `biometricLockPolicy`: `"USER_EDITABLE"`, `diagnosticsPolicy`: `"USER_EDITABLE"`

### Recipe C — Managed Internal / Reverse-Proxy App
- `chrome`: `enabled: true`, `showLogo: true`, `showAppName: true`, `showHost: false`, `showMtlsBadge: true`, `showReloadButton: true`, `showSettingsButton: true`
- `endpoint.policy`: `"READ_ONLY"`, `defaultUrl`: `"https://internal.company.com"`, `multiInstancePolicy`: `"DISABLED"`
- `headers.policy`: `"LOCKED_HIDDEN"`, `defaults`: `[{ "name": "CF-Access-Client-Id", "value": "...", "originRules": ["https://internal.company.com"] }]`
- `mtls.policy`: `"USER_EDITABLE"` (or `"READ_ONLY"` if MDM-provisioned via `KeyChain`)
- `features.biometricLockPolicy`: `"USER_EDITABLE"`

> **Security Warning:** Never hardcode sensitive secrets (like `CF-Access-Client-Secret` or production API keys) in a **public** GitHub repo's `app-config.json`. For public companion apps, set `headers.policy: "USER_EDITABLE"` so users enter their own credentials locally into Tink-encrypted storage.

---

## 5. Deep Technical Caveats (WebView Engine)

- **WebSockets do NOT receive `Profile.addCustomHeader()` headers.** Authenticated WebSockets must use cookies or short-lived token query parameters.
- **Rotating/dynamic headers:** `Profile.addCustomHeader()` is designed for **fixed** values and only applies to documents started *after* it is called. For rotating per-request auth tokens, use server-set `HttpOnly` session cookies (until `androidx.webkit:1.19.0` stabilizes `addHeaderInterceptor`).
- **Origin rule matching:** `https://example.com` matches that exact host on port 443 only (NOT subdomains, NOT port 8443). Specify non-default ports explicitly (`https://example.com:8443`).
- **External OAuth:** Google Sign-In blocks embedded `WebView` user agents. Always list external SSO domains in `endpoint.externalAuthHosts`.

---

## 6. Known Gotchas & Current Wiring Gaps

Be aware of these exact current-state details in the codebase so you don't assume something is wired when it isn't yet:

1. **`mtls.bundledCaFile`** — Gradle copies the PEM file to `res/raw/bundled_ca.pem`, **but** the generated `network_security_config.xml` does not yet include `<certificates src="@raw/bundled_ca" />`, and `ConnectionProbe` does not yet load `R.raw.bundled_ca`. Wire those if your app depends on a bundled private CA.
2. **`features.downloads`** — Config flag is parsed, but no `WebView.setDownloadListener` / `DownloadManager` hook is attached yet.
3. **`distribution.githubRepo`** — Config metadata only; no in-app GitHub Releases update-check prompt is implemented yet.
4. **`performance.maxHttpCacheBytes`** — Config flag is parsed, not yet passed to `Profile.getHttpCache()`.
5. **`endpoint.externalAuthHosts` OAuth return** — Outbound SSO opens Chrome Custom Tabs, but returning straight back into the app requires adding an App Link / custom-scheme `<intent-filter>` in `AndroidManifest.xml` (or flavor manifest overlay `app/src/<flavorName>/AndroidManifest.xml`) if your web app redirects to a deep link.
6. **Multi-color `ic_launcher_foreground.xml`** — Compose currently draws `ic_launcher_foreground` via `Icon(..., tint = primary)` which flattens multi-color paths to one tint color. Use monochrome vector shapes for `ic_launcher_foreground.xml` OR change Compose call sites to `Image(...)`.
7. **Secrets in `apps/<slug>/app-config.json`** — Remember `BuildConfig.APP_CONFIG_JSON` is embedded in the APK and trivial to extract. Only put **non-secret defaults** there.

---

## 7. Copy-Paste Prompt for Another AI Agent

Hand this exact prompt (filling in the bracketed block) to any coding agent working in `aaronburt/universal-webview`:

```text
Stamp out a new branded Android flavor in this repository following docs/STAMP_OUT_GUIDE.md strictly.

New App Requirements:
- Slug: [e.g., jammy]
- App Name: [e.g., Jammy]
- App ID (package): [e.g., dev.aaronburt.jammy]
- Version: [e.g., 1.0.0 (code 1)]
- Primary / Light Surface / Dark Surface colors: [e.g., #2563EB / #FFFFFF / #0F172A]
- Icon: [describe vector glyph OR path to SVG; keep within 66dp safe zone of 108dp canvas + monochrome XML]
- Distribution Profile: [storeStrict | selfHostedFlexible]
- Allow LAN/Tailscale HTTP: [true | false]
- Allow Private CA Import: [true | false]
- Endpoint Policy: [LOCKED_HIDDEN | READ_ONLY | USER_EDITABLE] (defaultUrl: [...])
- Multi-Instance Policy: [DISABLED | USER_EDITABLE]
- External Auth Hosts: [e.g., accounts.google.com]
- Custom Headers Policy: [DISABLED | LOCKED_HIDDEN | READ_ONLY | USER_EDITABLE]
- mTLS Policy: [DISABLED | LOCKED_HIDDEN | READ_ONLY | USER_EDITABLE]
- Chrome Toggles: [Full | Minimal | Zero-UI | explicit booleans]
- Pull-to-Refresh: [true | false]
- Biometric Lock Policy: [DISABLED | USER_EDITABLE]
- Diagnostics / Probe: [true | false]

Mandatory Rules & Checks:
1. Prefer leaving core Kotlin code under app/src/main/kotlin/ untouched (keep customization in apps/<slug>/ and app/src/<flavorName>/res/ for easy upstream upgrades) unless custom behavior or a listed wiring gap is explicitly needed.
2. Keep baked build-time identity only (no <activity-alias>, no runtime renaming/icon uploads).
3. Never commit secrets, keystores, *.p12, *.pfx, or local.properties.
4. Copy apps/_template/ to apps/<slug>/ and author apps/<slug>/app-config.json (validate JSON).
5. Add adaptive foreground & Android 13+ monochrome icon drawables in app/src/<flavorName>/res/drawable/ (check safe zone and note if multi-color icon requires Image() instead of tinted Icon()).
6. Add the new flavor to .github/workflows/ci.yml and .github/workflows/release-apk.yml matrix.
7. Run and pass ALL of:
   - ./gradlew test<TaskPrefix>DebugUnitTest
   - ./gradlew lint<TaskPrefix>Debug
   - ./gradlew assemble<TaskPrefix>Debug assemble<TaskPrefix>Release
   - zipalign -c -P 16 4 on the release APK
8. Report exact APK path, size, SHA-256, test counts, Lint result, and any wiring gaps from Section 6 that apply to this app.
```
