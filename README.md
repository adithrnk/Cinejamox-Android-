# Cinejamox Android Wrapper

Full-screen edge-to-edge  Android WebView wrapper for **https://adithrnk.github.io**.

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

- **Edge-to-Edge Cinema UI**: No ActionBar or Toolbar. Solid `#08080c` splash and window background prevent white flash. Light system bar icons render cleanly over `#08080c` while applying window-inset padding so web app headers are never clipped.
- **Live Auto-Update Caching**: Always loads `https://adithrnk.github.io` directly with zero bundled web assets. Uses `LOAD_NO_CACHE` with `no-cache` headers online so GitHub Pages updates appear immediately, falling back to `LOAD_CACHE_ELSE_NETWORK` when offline.
- **Navigation & Media**: Hardware/gesture back navigates WebView history (`canGoBack()`) before exiting. Supports fullscreen video rotation (landscape + immersive bars), YouTube and Google Drive embeds (with third-party cookies), multi-file uploads (`onShowFileChooser`), and origin-checked camera/microphone runtime permissions.

## Build with GitHub Actions

1. Unzip or push this project to a GitHub repository (such as a dedicated branch or repo alongside `https://github.com/adithrnk/adithrnk.github.io`).
2. Push to `main` / `master`, or open **Actions → Build Cinejamox Android APK → Run workflow**.
3. Download `Cinejamox-debug-apk` from the completed workflow run artifacts.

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

When all four secrets are set, GitHub Actions decodes the keystore to `$RUNNER_TEMP` during the build, uploads `Cinejamox-release-apk`, and deletes the temporary keystore afterward.

## Local Build

```bash
gradle wrapper --gradle-version 8.9   # first time if wrapper jar is absent
./gradlew :app:assembleDebug
```
