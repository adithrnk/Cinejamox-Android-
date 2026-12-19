# Cinejamox Android Wrapper

Full-screen edge-to-edge Android WebView wrapper for **https://adithrnk.github.io/CINEJAMOX/**.

## Project Settings

| Setting | Value |
| --- | --- |
| App Name | Cinejamox |
| Package / applicationId | `com.sini.sini.jamox` |
| Version | `versionCode 101` · `versionName "1.0"` |
| Theme Background | `#08080c` |
| SDK Levels | `minSdk 24` · `compileSdk 35` · `targetSdk 35` |
| Toolchain | Java 17 · Gradle 8.9 · AGP 8.7.3 · Kotlin 2.0.21 |

## Key Features

- **Edge-to-Edge Cinema UI**: No ActionBar or Toolbar. Web content draws behind transparent system bars without inset padding that would shift page layout. System bars follow the website's `theme-color` metadata, and native back plus a left-edge swipe navigate WebView history.
- **Live Auto-Update Caching**: Always loads `https://adithrnk.github.io/CINEJAMOX/` directly with zero bundled web assets. Uses `LOAD_NO_CACHE` with `no-cache` headers online so GitHub Pages updates appear immediately, falling back to `LOAD_CACHE_ELSE_NETWORK` when offline.
- **Navigation & Media**: Hardware/gesture back navigates WebView history (`canGoBack()`) before exiting. Supports fullscreen video rotation (landscape + immersive bars), YouTube and Google Drive embeds (with third-party cookies), multi-file uploads (`onShowFileChooser`), and origin-checked camera/microphone runtime permissions.

## Build with GitHub Actions

1. Push changes to the `main` branch to trigger the **Android CI** workflow.
2. Download `debug-apk` for testing, or `Cinejamox-release-apk` for distribution when release-signing secrets are configured.

Debug APKs use the runner-generated Android debug key and are not suitable for reliable updates between CI runs. Before moving from a previously installed debug APK to the first signed release, uninstall the debug app; after that, keep using releases signed with the same keystore so Android accepts updates.

> Note: If `gradle/wrapper/gradle-wrapper.jar` is not present in the repository, the workflow automatically runs `gradle wrapper --gradle-version 8.9` before invoking `./gradlew`.

## Optional Signed Release Builds

No signing credentials are stored in code. To produce a signed release APK in CI, add these four repository secrets under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64` — Base64-encoded contents of your release `.jks` keystore:
  ```bash
  base64 -w 0 cinejamox-release.jks
  ```
- `KEYSTORE_PASSWORD` — Store password for the keystore
- `KEY_ALIAS` — Alias of the signing key inside the keystore
- `KEY_PASSWORD` — Password for that signing key

When all four secrets are set, GitHub Actions decodes the keystore to `$RUNNER_TEMP`, builds and uploads `Cinejamox-release-apk`, then deletes the temporary keystore. Keep the same signing key for future releases so Android can install updates over existing copies. A signed sideloaded APK may still trigger a Play Protect warning; publishing through Google Play is the supported way to avoid the unknown-source install flow.

## Local Build

```bash
gradle wrapper --gradle-version 8.9   # first time if wrapper jar is absent
./gradlew :app:assembleDebug
```
