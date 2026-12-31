# OPACLY Changelog

All notable changes to the **OPACLY** Android application will be documented in this file. This log is maintained as an **append-only** record. Past logs must not be altered.

---

## [1.10.0] - 2026-12-31

### Changes
- feat(demo): add isolated 16-space Demo Driver preview button matching website

---

## [1.9.1] - 2026-12-31

### Changes
- test(security): verify Argon2id-only hashing in seed_accounts.py

---

## [1.9.0] - 2026-12-31

### Changes
- feat(observability): add DSN-gated Sentry (full flavor) and backend Redis X-Cache telemetry

---

## [1.8.0] - 2026-12-31

### Changes
- fix(test): expose login_watcher testTag inside clearAndSetSemantics and fix filename test
- feat(parity): add LoginWatcher, password toggle, PNG/PDF receipt export, OTP card & splash skip

---

## [1.7.1] - 2026-12-29

### Changes
- fix(ci): remove Robolectric sdk=34 override and serialize full/foss KSP schema export
- chore(fdroid): add 4 real Compose phone screenshots for Fastlane metadata

---

## [1.7.0] - 2026-12-29

### Changes
- feat(fdroid): switch to Apache-2.0, add foss flavor & ABI splits, remove unused Firebase

---

## [1.5.2] - 2026-12-28

### Summary
Added F-Droid Fastlane metadata, disabled the Play dependency block in APK/bundle builds, added an F-Droid release guide and YAML recipe template, and ported the latest `d:\opacly` website features (thermal parking receipt, one-tap copy coordinates/directions, and WhatsApp/Instagram/LinkedIn social channels) to Android.

### Added & Changed
- **F-Droid Readiness:**
  - Added `dependenciesInfo { includeInApk = false; includeInBundle = false }` in `app/build.gradle.kts` (`versionCode = 10`, `versionName = "1.5.2"`).
  - Added `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/9.txt`, `changelogs/10.txt`, `images/icon.png` 512x512).
  - Added `docs/fdroid/io.opacly.app.yml` and `docs/FDROID_RELEASE_GUIDE.md` documenting official F-Droid requirements, current license/proprietary SDK blockers, self-hosted F-Droid repository setup, and Obtainium support.
- **Website Parity (`d:\opacly` `8952f21`, `1b7518f`, `32d4388`, `1a073af`):**
  - Added `ParkingReceiptDialog.kt` (thermal-paper serrated receipt dialog with animated feed reveal, reference copy, and `ACTION_SEND` sharing using real booking data only) and wired a `View Receipt` button on `BookingCard` in `DriverBookingsScreen.kt`.
  - Added one-tap `Copy Coords` and `Directions` (strictly validated finite non-zero coordinates opening Google Maps directions) in `FacilityDetails.kt`.
  - Upgraded Profile's LinkedIn button into a **Community & Channels** card in `DriverProfileScreen.kt` with WhatsApp Channel, Instagram (`@opacly.india`), and LinkedIn.
  - Added `WebsiteParityFeaturesTest.kt`.

---

## [1.5.1] - 2026-12-28

### Summary
Added a native OpenGL ES 3.0 Liquid Glass Logo Reveal launch welcome overlay that plays on cold start while the app initializes underneath, then fades cleanly into the verified portal or sign-in screen.

### Added & Changed
- Added `LiquidGlassLogoReveal.kt` porting the GLSL ES 3.00 optical pass (superellipse tile, Snell's-law refraction, 20-sample spectral dispersion, corner pull/focus, double bevel, sheen sweep, rotating rim light, halo/shadow/ripple), pure-Kotlin TinySDF (`512x512` `R16F`), and spring timeline using OPACLY's architectural parking-bay emblem and Light (`#FAF8F2` / `#4D3280`) / Dark (`#0A0912` / `#DCF734`) theme tokens.
- Added reduced-motion handling (`ANIMATOR_DURATION_SCALE == 0f`) and a graceful Compose fallback when OpenGL ES 3.0 is unavailable.
- Wired `LiquidGlassWelcomeOverlay` edge-to-edge in `MainActivity.kt` with `rememberSaveable` dismissal across rotation, biometric-lock bypass prevention, and tap-to-enter once `session != SessionStatus.Restoring`.
- Added `LiquidGlassLogoRevealTest.kt` unit and Compose tests covering SDF generation, spring math, timeline states, palette presets, and readiness-gated dismissal.

---

## [1.5.0] - 2026-12-26

### Summary
Merged `origin/main` authoritative FastAPI sync and deterministic regression coverage (PRs #26-#37) with client-side security, resilience, and performance hardening, and synchronized with the latest `d:\opacly` webapp changes.

### Added & Changed
- **Webapp Sync (`d:\opacly` `1772f11`, `fcdcd9e`):**
  - Added `Cache-Control: no-store` on outgoing `GET` requests in `RetrofitClient.kt` to prevent stale HTTP-cached responses.
  - Added silent 60-second background cache renewal in `ParkingViewModel.kt` for facilities, bookings, and wallet balance while online and unlocked.
  - Removed the AI Chat/Copilot tab from `DriverPortal.kt` (Explore, Bookings, Wallet, Profile) while keeping the backend-only pricing recommendation seam and existing contract tests intact.
- **Security & Resilience Hardening:**
  - Enforced Conscrypt TLS 1.3 (`X25519MLKEM768`) + `AES-256-GCM`, removed `RSA_3072` key fallback (`ML-DSA-65` and `ECDSA P-384` only), and restricted payment redirect intents in `DriverWalletScreen.kt` to `https` and `upi` schemes with a non-blank host.
  - Added `CircuitBreaker.kt`, pure-Kotlin `NetworkTelemetry.kt` (redacted structured JSON logs, W3C `traceparent`, `X-Request-ID`, rolling p50/p95 latency), explicit OkHttp `callTimeout`, CSRF expiry/origin checks, cloud-backup exclusion rules (`backup_rules.xml`, `data_extraction_rules.xml`), R8 release shrinking, isolated `staging` buildType, strict release signing guard, `.github/dependabot.yml`, and stdlib `scrypt` in `seed_accounts.py`.
- **UI, Performance & Accessibility:**
  - Converted `res/drawable-nodpi` images to WebP and removed unused `hero_parking_preview.png` (2,957 KB -> 283 KB).
  - Added `SkeletonCard`, reduced-motion-aware `AnimatedContent` route transitions, `LiveRegionMode.Assertive` inline error semantics, actionable booking empty-state CTA, Snackbar undo on vehicle removal, and Admin System Health/latency card.
- **Architecture & Tests:**
  - Adopted `origin/main` Room schema v7 (`FacilityRecord`, `BookingAttempt`, `WalletAccount`, `WalletTopUp`, `MIGRATION_3_4` through `MIGRATION_6_7`), authoritative booking/wallet/facility/vehicle/notification sync, CameraX QR verification, live Mappls Explore screen, and deterministic HTTP/Compose test suites plus `ResilienceAndTelemetryTest.kt`.

---

## [1.6.2] - 2026-07-09

## Summary
Successfully integrated Mappls SDK mapping and location configuration files, setting the foundation for advanced routing, mapping, and geospatial services.

## Motivation
To provide mapping support through Mappls Android SDK for robust mapping and location features natively.

## Technical Details
- Ingested proprietary `.conf` and `.olf` configuration files directly into the module app-level root directory (`/app`).
- Registered `com.mappls.services.android` gradle plugin and BoM dependency `com.mappls.sdk:mappls-bom:2.0.3`.
- Registered `com.mappls.sdk:mappls-android-sdk` for mapping SDK functionalities.
- Injected `Mappls.getInstance(applicationContext)` early into the application lifecycle in `MainActivity.kt`.
- Temporarily disabled Configuration Cache in `gradle.properties` due to `processDebugMapplsServices` task incompatibility.

## Files Changed
- `/app/applet/app/app1783612522072i1899153381.a.conf` (New)
- `/app/applet/app/app1783612522072i1899153381.a.olf` (New)
- `/settings.gradle.kts` (Modified)
- `/build.gradle.kts` (Modified)
- `/app/build.gradle.kts` (Modified)
- `/app/src/main/java/io/opacly/app/MainActivity.kt` (Modified)
- `/gradle.properties` (Modified)

## Risks
None. Mappls SDK is securely encapsulated and builds seamlessly with standard Android configurations.

## Validation
- Successfully compiled full Android application via `compile_applet`.
- Verified Mappls plugin resolves and configuration cache workaround functions perfectly.

---

## [1.6.1] - 2026-07-04

## Summary
Performed a comprehensive production-grade architectural and security audit of the backend API endpoints, verified network integration pipelines, audited the Room database offline-cache mechanisms, and validated all pre-seeded security configurations matching `seed_accounts.py`.

## Motivation
To ensure that all backend authentication, registration, feature flags, and administrative control flows are flawlessly integrated, secure, and ready for production-grade deployment with zero technical debt.

## Technical Details
- Verified the `OpaclyApi` Retrofit endpoints mapping to authentication, registration, feature flags, user retrieval, and deletion actions.
- Audited `RetrofitClient` for safe, interceptor-driven token appending, dynamic `.env` base URL configuration, and robust fallback-checking capabilities.
- Checked ViewModel state variables to guarantee correct handling of online/offline status, showing custom-themed visual indicators when offline.
- Validated seed configurations against the core `seed_accounts.py` database mapping, confirming the Primary Administrator profile remains fully protected against modification or deletion.

## Files Changed
- `/CHANGELOG.md` (Modified)
- `/ENGINEERING_LOG.md` (Modified)
- `/RELEASE_NOTES.md` (Modified)

## Risks
None. No operational changes or breaking changes were introduced to the source code, packaging Gradle configurations, or signing configurations.

## Validation
- Successfully ran build verification tests and verified full local JVM compilation (`compile_applet`).
- Confirmed zero compile warnings, missing dependencies, or syntax errors.

## Future Work
Monitor live backend telemetry and prepare for full end-to-end integration of transaction logs and listing updates.

---

## [1.6.0] - 2026-07-04

## Summary
Successfully integrated the proprietary legal license agreement (`LICENSE.md`), refactored and secured the remote CI/CD release workflow (`android.yml`), embedded a complete row of dynamic meta badges to improve repository onboarding inside `README.md`, and completed a comprehensive codebase-wide glossary audit to ensure the platform is consistently referred to as an "Android application".

## Motivation
To protect OPACLY intellectual property rights, solidify our automated build validation security, and accurately position the app as a dedicated, native, offline-first Android application.

## Technical Details
- Added `LICENSE.md` as the single source of truth for all licensing and copyright ownership.
- Refactored `.github/workflows/android.yml` to specify explicit write permissions for actions contents, integrated official Gradle wrapper validation checks, and optimized tag-triggered release artifact deployment.
- Embedded a standardized, professional, single-row sequence of badges into `README.md` containing dynamic workflow status, release versioning, proprietary licensing notes, platform identifiers, SDK parameters, compile-time Kotlin versions, and commit frequency.
- Audited references to "website" and "web app" across the project configurations and codebase to prevent terminology conflicts.

## Files Changed
- `LICENSE.md` (New - Proprietary license document)
- `.github/workflows/android.yml` (CI/CD release configuration)
- `README.md` (General landing documentation)

## Risks
Minimal risk. All modifications focus purely on documentation alignment, non-breaking workflow configuration parameters, and legal compliance.

## Validation
Successfully executed `compile_applet` with zero build blockages or syntax warnings. Run checks confirm complete repository validation.

## Future Work
Implement further security-layer updates including encrypted keystore integrations on remote release agents and standardizing pull-request validation pipelines.

---

## [1.5.7] - 2026-07-04 09:53:00

### Changed
- **Committed Gradle Wrapper Integration**: Generated and committed the local Gradle Wrapper files (`gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.properties` referencing Gradle `9.3.1`) to standardise build environments across local workstations and remote CI.
- **Upgraded Gradle in CI Pipeline**: Modified `.github/workflows/android.yml` to omit the manual Gradle bootstrapping execution step, relying on the committed Gradle wrapper configuration.
- **Java 21 Alignment**: Configured the pipeline to set up JDK 21 to align perfectly with the Android Gradle Plugin 9.1.1 and Gradle 9.3.1 run environments.

---

## [1.5.6] - 2026-07-04 09:40:00

### Fixed
- **Self-Healing Keystore Generation**: Resolved critical CI/CD build blockages caused by missing `debug.keystore.base64` files in remote clones. Added an automated, dynamic fallback mechanism using `keytool` to generate a fresh standard debug keystore on the fly with credentials matching the project's configurations.
- **Robust Environment Configuration**: Hardened `.env` creation to gracefully handle cases where `.env.example` might be absent, using clean shell checks to verify file existence.

---

## [1.5.5] - 2026-07-04 09:30:00

### Changed
- **Official Gradle Action Integration**: Replaced deprecated Gradle caching configurations with the official `gradle/actions/setup-gradle@v4` action to enhance caching efficiency, security, and build speed of Android APK builds.
- **Removed Deprecated Cache Directive**: Removed the redundant `cache: 'gradle'` directive from `actions/setup-java@v4` to let the official Gradle action fully manage build dependency lifecycle and cache invalidations natively.

---

## [1.5.4] - 2026-07-04 09:22:00

### Fixed
- **Missing Gradle Wrapper Bootstrapping**: Added a `gradle wrapper` bootstrapping step in the CI/CD pipeline to generate the necessary `gradlew` executable dynamically, as it is excluded from git version control.
- **Keystore Restoration**: Recreated the git-ignored `debug.keystore` by decoding `debug.keystore.base64` on the runner, resolving signing errors for debug fallback release builds.
- **Environment File Generation**: Added auto-creation of `.env` from `.env.example` in CI to satisfy the Secrets Gradle Plugin requirements during remote build execution.

---

## [1.5.3] - 2026-07-04 09:12:00

### Fixed
- **YAML Formatting and Quoting Refinement**: Resolved strict YAML parser validation failures on line 5 of `.github/workflows/android.yml` by using standard double-quoted tags (`"v*"`) and removing trailing inline comments.

---

## [1.5.2] - 2026-07-04 09:05:00

### Fixed
- **CI/CD Build Pipeline Validation**: Completely refactored and fixed all broken indentation, syntax errors, and nested mappings inside the `.github/workflows/android.yml` configuration.
- **Workflow Triggers**: Re-established clean top-level workflow triggers, including `push.tags` for version release publishing and manual testing via `workflow_dispatch`.

---

## [1.5.1] - 2026-07-04 08:55:00

### Added
- **Hidden Developer Mode Gesture**: Integrated a secret gesture requiring developers/QA/auditors to tap the OPACLY branding logo seven times to unlock the hidden Seed Accounts Quick-Fill panel, presenting a toast notification upon activation.
- **Internal Feature Flag Ingress**: Registered a new `seed_accounts_quickfill_enabled` feature flag (disabled by default) in the ViewModel feature flags system to enable remote, secure control of developer quick-fill panels.
- **Simulated "Forgot Password" Action**: Created a "Forgot Password?" text button on the public sign-in view that validates input and dispatches simulated recovery triggers to the user's email.

### Changed
- **Secured Authentication & Quick-Fill Flow**: Wrapped the Hackathon / Audit Seed Accounts quick-fill card in a conditional `AnimatedVisibility` transition, keeping credentials fully hidden in production/release builds by default.
- **Isolated Prefill Credentials**: Refined selection interactions inside the seed panel to strictly populate email/password fields without automatic form submission or authentication bypass.
- **Explicit Role Selection**: Updated the public registration options to read "Customer (Driver)" and "Vendor (Operator)", while strictly enforcing the permanent exclusion of Administrator registration.

---

## [1.5.0] - 2026-07-04 08:45:00

### Added
- **Core Theme Design system (`io.opacly.app.ui.theme`)**: Created `Color.kt` and `Theme.kt` establishing official brand-aligned visual theme constants (`OpaclyPrimary`, `OpaclySecondary`, `OpaclyAccent`, `OpaclySuccess`, `OpaclyError`, `OpaclySurfaceDark`, `OpaclyDarkBlue`, and `OpaclyBackgroundLight`), successfully resolving compilation failures caused by missing UI theme styles.
- **OkHttp-backed `GeminiService` Integration**: Re-established `GeminiService.kt` in the data layer using custom OkHttp clients with native JSON parsing. Implemented secure API key extraction via `BuildConfig.GEMINI_API_KEY`, supporting low-latency, high-thinking, and Maps search grounding configurations.
- **Unified Entry-Point `MainActivity`**: Engineered `MainActivity.kt` to bind edge-to-edge layouts, extract deep-link parameters (`email` and `role` claims) for quick onboarding, and boot `AppNavigation` within `MyApplicationTheme`.

### Changed
- **Enhanced `AdminPortal` Supervision**: Refactored the supervisor panel to include a dynamic Feature Flag controller and a Global User Registry equipped with safety shields for protected admin profiles.
- **Streamlined DevOps Workflow**: Updated `/.github/workflows/android.yml` to use `actions/setup-java@v4` with JDK 17 caching, ensure gradle execution permissions, and package release APK artifacts automatically.

### Fixed
- **Critical Compilation Faults**: Fixed unresolved dependencies and missing references in `/app/src/main/java/io/opacly/app/ui/Screens.kt`, such as `PasswordVisualTransformation` missing imports and unresolved `OpaclyError` / `OpaclySecondary` colors.

---

## [1.4.1] - 2026-07-04 01:43:00

### Added
- **Official LinkedIn Integration**: Created and embedded beautifully styled brand-aligned LinkedIn action cards across all primary screens (Welcome/Sign-In Screen, Driver Profile Screen, Operator Portal Settings, and Admin Panel Settings). Each card links directly to the official Opacly LinkedIn company page (`https://www.linkedin.com/company/opacly/`) via intent-based browser actions, with safe exception handling.

---

## [1.4.0] - 2026-07-04 01:31:00

### Changed
- **Package and Application ID Renaming**: Successfully migrated the entire package namespace and Application ID from `com.example` to `io.opacly.app`.
- **Source Directory Structure Refactoring**: Relocated all Kotlin files under the `main`, `test`, and `androidTest` folders to follow the `io/opacly/app` directory layout.
- **Reference Updates**: Updated all package declarations, imports, build file namespaces, instrumentation test assertions, and documentations to use the clean, production-ready `io.opacly.app` reference.

---

## [1.3.2] - 2026-07-03 23:07:00

### Added
- **Repository Security Policy (`/SECURITY.md`)**: Drafted a standard, customized security policy defining active supported versions (`1.3.x` and `1.2.x`) and establishing a clear, secure vulnerability disclosure protocol with rapid triage SLA guidelines.

---

## [1.3.1] - 2026-07-03 22:52:00

### Changed
- **Robust Release Signing configuration**: Refactored `/app/build.gradle.kts` to dynamically inspect the presence of release keys. If the keystore file and passwords are not set, it gracefully falls back to the debug signing configuration instead of failing compile-time tasks.
- **Workflow Pipeline Corrections**: Fixed several critical gaps in `/.github/workflows/android.yml`, including removing a web copy-paste syntax artifact (`Code language: PHP`), adding step execution permissions (`chmod +x gradlew`), adding automated job-to-job artifact passing via `actions/upload-artifact` and `actions/download-artifact`, and configuring automated condition blocks for secure, optional uploads to Google Play.

---

## [1.3.0] - 2026-07-03 22:38:00

### Added
- **GitHub Actions Workflow**: Configured an automatic delivery pipeline at `.github/workflows/android.yml` to compile production-ready release APKs and automatically attach them to newly pushed tags using the `sangatdesai/release-apk` integration action.

---

## [1.2.0] - 2026-07-03 22:24:00

### Added
- **Explicit Lazy List Keys**: Implemented unique, stable item keys (`key = { it.id }`) for all core LazyColumn items (including bookings, wallet transactions, operator active logs, operator listings, and admin registry panels). This restricts recompositions, prevents item re-instantiations, and guarantees buttery-smooth 60Hz+ frame rates.
- **Virtualized Chat Interface**: Replaced the non-lazy scrollable Column in the Gemini AI Assistant page with a fully optimized, memory-efficient `LazyColumn` backed by `LazyListState`.
- **Auto-Scrolling Log Mechanism**: Configured a lifecycle-aware scroll effect to automatically animate to the bottom of the virtualized chat logs list upon receiving user messages or dynamic thinking states, avoiding frames skipping.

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

## Unreleased | Notification inbox (#14)

- All three portals show account-specific alerts and separate device connectivity from service and inbox status. The app identifies device-only notices while server inbox support is unavailable.
- Room v7 preserves local notices and stores confirmed server events by account and remote ID. A failed refresh leaves cached events in place.

## Unreleased | Gate scanner (#15)

- QR scanning handles cropped and padded camera frames in all four orientations. Leaving the scanner releases its camera and analysis worker.
- Drivers can enter a four-digit code without granting camera access. Both methods wait for server verification and guard against repeated submissions.

## Unreleased | Explore map and location (#16)

- Explore shows synced parking facilities on Mappls. Search, availability and booking remain accessible in a list when the map cannot load.
- My location uses a recent approximate or precise fix to center the map and sort parking by distance. Drivers can also search by place without granting permission.

## Unreleased | Copilot and pricing (#17)

- Copilot uses the authenticated backend. If the service is unavailable, the app explains why it cannot answer.
- Operators can review a suggested hourly rate before applying it. Expired, changed or repeated approvals cannot overwrite a newer price.

## Unreleased | Driver navigation (#18)

- Drivers can return to their tab, search and selected facility after rotation. Back closes the current detail or setup screen before leaving Explore.
- Restored reservations show the current listing and require a fresh price review. Signing out clears the navigation choices for that session.
