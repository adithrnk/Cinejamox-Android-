# Cinejamox Android Wrapper

Full-screen edge-to-edge  Android WebView wrapper for **https://adithrnk.github.io/CINEJAMOX/**.

## Project Settings

| Setting | Value |
| --- | --- |
| App Name | Cinejamox |
| Package / applicationId | `com.sini.sini.jamox` |
| Version | `versionCode 102` · `versionName "1.1"` |
| Theme Background | `#08080c` |
| SDK Levels | `minSdk 24` · `compileSdk 35` · `targetSdk 35` |
| Toolchain | Java 17 · Gradle 8.9 · AGP 8.7.3 · Kotlin 2.0.21 |

## Key Features

- **Edge-to-Edge Cinema UI**: No ActionBar or Toolbar. Web content draws behind transparent system bars without inset padding that would shift page layout. System bars follow the website's `theme-color` metadata, and native back plus a left-edge swipe navigate WebView history.
- **Live Auto-Update Caching**: Always loads `https://adithrnk.github.io/CINEJAMOX/` directly with zero bundled web assets. Uses `LOAD_NO_CACHE` with `no-cache` headers online so GitHub Pages updates appear immediately, falling back to `LOAD_CACHE_ELSE_NETWORK` when offline.
- **Navigation, Auth & Media**: Hardware/gesture back and a left-edge swipe navigate WebView history before exiting. Google Sign-In uses Android Credential Manager with the Firebase Web OAuth client ID; the hosted web app keeps handling content and attempts a no-popup redirect in older APKs, though Google may block OAuth inside embedded WebViews.

## Build with GitHub Actions

1. Push changes to the `main` branch to trigger the **Android CI** workflow.
2. Download `debug-apk` for testing, or `Cinejamox-release-apk` for distribution when release-signing secrets are configured.

Without release-signing secrets, debug APKs use the runner-generated Android debug key and are not suitable for reliable updates between CI runs. With a release keystore configured, debug and release builds use that same key. Before moving from a previously installed APK signed with a different key to a signed build, uninstall the old app; after that, keep using the same keystore so Android accepts updates.

> Note: If `gradle/wrapper/gradle-wrapper.jar` is not present in the repository, the workflow automatically runs `gradle wrapper --gradle-version 8.9` before invoking `./gradlew`.

## Optional Signed Release Builds

No signing credentials are stored in code. To produce a signed release APK in CI, add these four repository secrets under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64` (or `SIGNING_KEY`) — Base64-encoded contents of your existing release `.jks` keystore:
  ```bash
  base64 -w 0 cinejamox-release.jks
  ```
- `KEYSTORE_PASSWORD` — Store password for the keystore
- `KEY_ALIAS` — Alias of the signing key inside the keystore
- `KEY_PASSWORD` — Password for that signing key

For native Google Sign-In, the Web OAuth client ID `510630094974-ssckfkbaseoruh21mp0m7hgppd44v0fi.apps.googleusercontent.com` is included as public build configuration; its project number matches the Firebase project's `messagingSenderId` (`510630094974`). Enable Google as a Firebase Authentication provider, authorize `adithrnk.github.io`, and register this Android package (`com.sini.sini.jamox`) plus the SHA-1/SHA-256 fingerprints of the actual APK signing certificate in Firebase/Google Cloud. The sign-in flow prevents duplicate launches and falls back to the all-accounts credential picker if the button-specific request has no eligible credential. A changing CI debug signing key cannot be pre-registered reliably; configure the stable release signing secrets and register that certificate for repeatable authentication and APK updates.

When all four secrets are set, GitHub Actions decodes the keystore to `$RUNNER_TEMP`, builds and uploads `Cinejamox-release-apk`, then deletes the temporary keystore. Keep the same signing key for future releases so Android can install updates over existing copies. A signed sideloaded APK may still trigger a Play Protect warning; publishing through Google Play is the supported way to avoid the unknown-source install flow.

The site and its authentication flow are delivered remotely, so web changes update existing installs on their next page load. Native Credential Manager support requires installing an APK that contains the bridge once; the older APK can only attempt the hosted redirect fallback, since native capabilities cannot be added remotely.

## Local Build

```bash
gradle wrapper --gradle-version 8.9   # first time if wrapper jar is absent
./gradlew :app:assembleDebug
```
