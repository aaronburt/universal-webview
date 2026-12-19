# Adding a New Branded App

1. Copy this folder to `apps/<your-slug>/` (lowercase letters, digits, hyphens — e.g. `apps/my-dashboard/`).
2. Edit `apps/<your-slug>/app-config.json`:
   - Set **baked identity**: `appId`, `appName`, `versionName`, `versionCode`, and `primaryColor`.
   - Toggle **chrome elements** individually (`enabled`, `showLogo`, `showAppName`, `showHost`, `showMtlsBadge`, `showReloadButton`, `showSettingsButton`, `showProgressBar`, `pullToRefresh`, `showFloatingGearWhenHidden`).
   - Set each **feature policy** independently to `"DISABLED"`, `"LOCKED_HIDDEN"`, `"READ_ONLY"`, or `"USER_EDITABLE"`.
   - Choose `distribution.profile`: `"storeStrict"` (HTTPS-only default) or `"selfHostedFlexible"` (permits explicit LAN/VPN cleartext + user-imported CA pinning).
3. *(Optional)* Override icons by placing Android drawable/mipmap resources in `app/src/<camelCaseFlavor>/res/`.
4. Build:
   ```bash
   ./gradlew assemble<CamelCaseFlavor>Debug
   ./gradlew assemble<CamelCaseFlavor>Release
   ```
