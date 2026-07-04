# OPACLY Changelog

All notable changes to the **OPACLY** Android application will be documented in this file. This log is maintained as an **append-only** record. Past logs must not be altered.

---

## [1.1.1] - 2026-07-03

### Changed
- **OkHttp / Logging Interceptor Upgrade**: Upgraded `okhttp` and `logging-interceptor` from version `4.10.0` to stable `4.12.0` in `/gradle/libs.versions.toml` to secure improved thread scheduling, connection-pooling enhancements, and TLS layer fixes.

---

## [1.1.0] - 2026-07-03

### Added
- **Hardware Feature Declaration**: Added `<uses-feature android:name="android.hardware.camera" android:required="false" />` to `AndroidManifest.xml` to fix Google Play / ChromeOS compatibility warnings when declaring camera permissions.
- **Persistent Change and Error Logging**: Added `/change-log.md` and `/error-log.md` to ensure rigorous tracking of architecture changes and runtime/compile-time bugs.

### Changed
- **Kotlin & KSP Dependency Downgrade**: Downgraded Kotlin from `2.2.10` to `2.1.0` and Google Devtools KSP plugin from `2.3.5` to `2.1.0-1.0.29` in `/gradle/libs.versions.toml` to prevent compilation failures and IDE/KSP NullPointerExceptions on code generation tasks.
- **Deep Link Intent-Filters**: Removed `android:autoVerify="true"` from the generic redirect `<intent-filter>` in `/app/src/main/AndroidManifest.xml` to resolve AppLinkUrlError during strict Lint scans.
- **Build Configuration Properties**: Enabled `android.disallowKotlinSourceSets=false` in `/gradle.properties` to ensure built-in Kotlin compatibility with the updated KSP plugin output paths.
- **README Updates**: Enhanced `/README.md` to contain full references to structural configurations, logging mechanisms, and dependency mappings.

---

## [1.0.1] - 2026-07-03 (Earlier Turn)

### Added
- **Network Callback Cleanup**: Added a persistent `networkCallback` property of type `ConnectivityManager.NetworkCallback?` to `ParkingViewModel.kt`.
- **ViewModel Lifecycle Security**: Overrode `onCleared()` in `ParkingViewModel` to explicitly unregister the active `networkCallback` via the system connectivity service, resolving a memory leak risk where network callbacks could persist after the UI/ViewModel was destroyed.
- **Detailed Platform README**: Created the primary `/README.md` detailing the multi-role ecosystem (Drivers, Owners, Admins), local database caching (Room schemas), Gemini model integrations, visual themes, and test environments.
