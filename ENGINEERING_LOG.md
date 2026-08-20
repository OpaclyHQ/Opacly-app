# OPACLY Engineering Log

This log is the official engineering record for the **OPACLY** Android application, documenting architecture refactoring, compilation fixes, dependency updates, and feature rollouts.

---

## [1.6.2] - 2026-07-09
* **Author:** Principal Software Architect
* **Summary:** Integrated Mappls Android SDK offline configuration files (.conf and .olf) and initialized mapping capabilities within the application context.

### Files Modified
* `/app/applet/app/app1783612522072i1899153381.a.conf` (New)
* `/app/applet/app/app1783612522072i1899153381.a.olf` (New)
* `/settings.gradle.kts` (Added Mappls maven repository)
* `/build.gradle.kts` (Added Mappls services classpath)
* `/app/build.gradle.kts` (Applied mappls services plugin and SDK dependencies)
* `/app/src/main/java/io/opacly/app/MainActivity.kt` (Initialized Mappls SDK)
* `/gradle.properties` (Disabled configuration-cache temporarily due to plugin compatibility)

### Major Changes
1. **SDK Authentication Configuration**:
   - Injected the secure, proprietary `<appId>.a.conf` and `<appId>.a.olf` files generated from the Mappls Developer Console into the module root (`/app`) directory to enable the Map SDK.
2. **BoM & SDK Injection**:
   - Added `mappls-bom` and `mappls-android-sdk` dependencies for location services.
3. **App-wide SDK Initialization**:
   - Registered `Mappls.getInstance(applicationContext)` within the primary `MainActivity` lifecycle to ensure mapping dependencies load optimally at edge.

### Validation
- Compiled successfully with `compile_applet`.

---

## [1.6.1] - 2026-07-04
* **Author:** Principal Software Architect
* **Summary:** Completed a comprehensive codebase-wide verification audit of the REST API, local database persistence layer, and authentication mechanisms to confirm seamless end-to-end integration and security.

### Files Modified
* `/CHANGELOG.md` (Modified)
* `/ENGINEERING_LOG.md` (Modified)
* `/RELEASE_NOTES.md` (Modified)

### Major Verification & Security Milestones
1. **API Endpoints Alignment Audit**:
   - Confirmed the `OpaclyApi` declaration fully maps login, registration, feature-flag querying, and administrative operations.
   - Audited the `RetrofitClient` interceptor mechanics, ensuring token authentication is seamlessly injected via `SecureStorage`.
2. **Local Schema Caching Verification**:
   - Audited the SQLite / Room database configurations, ensuring stable caching schemas are in place for user profiles, list records, wallet ledger logs, and bookings.
3. **Pre-Seeded Security Validation**:
   - Assured alignment of system credentials against the `seed_accounts.py` mapping schema.
   - Confirmed that administrative safety shields (`is_protected = true`) are strictly applied, rejecting deletions or alterations to critical global supervisor accounts.

### Validation
- Compiled successfully with `compile_applet`. Zero build warnings or errors observed.

---

## [1.6.0] - 2026-07-04
* **Author:** Release Manager & Engineering Documentation Owner

## Summary
Completed full proprietary licensing and CI/CD workflow security fortification, integrated a dynamic meta-badge row within `/README.md`, and validated repository-wide terminology for consistency with our native Android application platform.

## Motivation
To protect OPACLY ownership, align remote pipeline validation checks, improve visual onboarding parameters, and avoid terminology confusion between web apps and native Android assets.

## Technical Details
- Created `/LICENSE.md` as the single source of truth defining strict usage, intellectual property scope, commercialization limits, and Indian legal jurisdiction.
- Refactored `/.github/workflows/android.yml` to declare explicit `write` permissions under GITHUB_TOKEN scope, integrated the official Gradle wrapper validation step to safeguard execution dependencies, and configured softprops release target bindings.
- Embedded a clean, single-row meta badge series in `/README.md` tracking compilation, licensing, Kotlin, and platform states.
- Audited references to "website" and "web app" across configurations, scripts, and documentation files to ensure proper alignment.

## Files Changed
- `/LICENSE.md` (New)
- `/.github/workflows/android.yml` (Modified)
- `/README.md` (Modified)

## Risks
None. No operational changes were introduced to the source code, packaging Gradle files, package paths, or signing keys.

## Validation
Successfully executed full compilation tasks (`compile_applet`) with zero errors.

## Future Work
Define mandatory code inspection guidelines to enforce automated file validation checks across all future releases.

---

## [1.5.7] - 2026-07-04
* **Author:** Principal DevOps Engineer
* **Summary:** Resolved compatibility mismatch between Android Gradle Plugin (9.1.1) and Gradle version in GitHub Actions by generating and committing a local Gradle 9.3.1 Wrapper. Aligned JDK version to Java 21 to meet the runtime requirements of AGP 9.x.

### Files Modified
* `/.github/workflows/android.yml` (Upgraded JDK to 21, removed redundant wrapper generation command, relied on auto-detection of local wrapper)
* `/gradle/wrapper/gradle-wrapper.properties` (New local Gradle wrapper configuration pointing to Gradle 9.3.1)
* `/gradle/wrapper/gradle-wrapper.jar` (New local Gradle wrapper executor)
* `/gradlew` (New local shell script launcher)
* `/gradlew.bat` (New local Windows script launcher)

---

## [1.5.6] - 2026-07-04
* **Author:** Principal DevOps Engineer
* **Summary:** Resolved a critical remote build execution failure on checkout by designing and implementing a self-healing, zero-dependency `debug.keystore` generation mechanism. This eliminates failures from missing `debug.keystore.base64` assets on fresh clean runner configurations.

### Files Modified
* `/.github/workflows/android.yml` (Implemented dynamic keytool fallback block for debug.keystore, robustified .env extraction)

---

## [1.5.5] - 2026-07-04
* **Author:** Principal DevOps Engineer
* **Summary:** Integrated the official `gradle/actions/setup-gradle@v4` action to modernise and robustify the caching system, removing deprecated caching properties from the JDK setup stage.

### Files Modified
* `/.github/workflows/android.yml` (Integrated official setup-gradle action, optimized dependency caching)

---

## [1.5.4] - 2026-07-04
* **Author:** Principal DevOps Engineer
* **Summary:** Resolved remote GitHub Actions execution failures. Reconstituted the `debug.keystore` from tracked base64 files, added automatic Gradle wrapper bootstrapping on runners, and generated `.env` variables to prevent Secrets Gradle Plugin exceptions on clean workspace checkout.

### Files Modified
* `/.github/workflows/android.yml` (Added debug.keystore base64 decoding, gradle wrapper auto-generation, and .env template generation)

---

## [1.5.3] - 2026-07-04
* **Author:** Principal DevOps Engineer
* **Summary:** Fixed validation error on line 5 of `.github/workflows/android.yml` caused by strict parser interpretation of single-quoted wildcards and trailing inline comments.

### Files Modified
* `/.github/workflows/android.yml` (Sanitized spaces, replaced single quotes with double quotes, and cleaned comments)

---

## [1.5.2] - 2026-07-04
* **Author:** Principal DevOps Engineer
* **Summary:** Resolved a critical deployment blocker by correcting syntactical formatting, indentation, and structure in the GitHub Actions workflow pipeline, restoring validation compliance and automated packaging triggers.

### Files Modified
* `/.github/workflows/android.yml` (Corrected YAML syntax and indentation)

### Major Changes
1. **GitHub Actions Syntax Resolution**:
   - Refactored the invalid nesting that put jobs and triggers inside tag arrays.
   - Restored standard indentation, separating `on` triggers from `jobs` execution definitions.
2. **Standard Trigger Separation**:
   - Separated tag-push triggers from manual `workflow_dispatch` entry points at the top level.

### Security Improvements
* **Automated Signing Fallback**: Ensured local `debug.keystore` fallback logic is cleanly mapped so release pipeline runs do not crash on missing private production keys.

---

## [1.5.1] - 2026-07-04
* **Author:** Principal Security Architect
* **Summary:** Successfully removed the "Hackathon / Audit Seed Accounts Quick-Fill" panel from the public authentication screen while preserving secure internal access. Designed a multi-channel unlocking mechanism requiring local Debug builds, ViewModel feature flags, or a hidden logo gesture (7 taps on the main logo). Built a simulated "Forgot Password" flow and refined public registration options.

### Files Modified
* `app/src/main/java/io/opacly/app/ui/Screens.kt` (Enforced `AnimatedVisibility` check for seed accounts, added gesture click listeners to logo, integrated simulated "Forgot Password", modified role selection labels)
* `app/src/main/java/io/opacly/app/ui/ParkingViewModel.kt` (Added `seed_accounts_quickfill_enabled` feature flag, disabled by default)

### Major Changes
1. **Isolated Developer/Auditor Quick-Fill Tool**:
   - Wrapped the entire seed accounts quick-fill panel card inside a conditional layout based on `BuildConfig.DEBUG`, a secret logo-tapping gesture state, or a secure remote feature flag.
2. **Hidden Logo Gesture Detection**:
   - Attached an onClick counting mechanism to the `app_logo_canvas` logo Box. Tapping the brand logo 7 times triggers developer mode activation and emits an instructional Toast message.
3. **Simulated "Forgot Password" Feature**:
   - Integrated a clean recovery button matching M3 specifications on the public Sign In view, which provides visual and simulated delivery feedback.

### Security Improvements
* **Credential Protection**: Ensured that development credentials and quick-fill options remain fully concealed on production builds by default.
* **Non-Bypassable Sign In**: Locked selecting seed credentials to strictly fill email and password values, maintaining the requirement for manual user login authentication.
* **Disabled Admin Registration**: Ensured that the backend/ViewModel permanently disallows user registrations using the `ADMIN` role.

---

## [1.5.0] - 2026-07-04
* **Author:** Engineering Documentation Lead
* **Summary:** Successfully fixed all major build-blocking issues, resolved multiple critical unresolved symbols across Screens and ViewModels, integrated a customized brand-aligned visual theme system, re-engineered the Google Gemini API OkHttp REST client, introduced deep-linking parameter injection in `MainActivity`, and implemented supervision features in `AdminPortal` alongside CI/CD pipeline enhancements.

### Files Modified
* `app/src/main/java/io/opacly/app/ui/Screens.kt` (Refactored `AdminPortal`, added imports)
* `app/src/main/java/io/opacly/app/ui/ParkingViewModel.kt` (Refactored to support deep links and AI models)
* `app/src/main/java/io/opacly/app/ui/theme/Color.kt` (New - Created Opacly theme color variables)
* `app/src/main/java/io/opacly/app/ui/theme/Theme.kt` (New - Created Material 3 Theme setup)
* `app/src/main/java/io/opacly/app/data/GeminiService.kt` (New - Re-implemented OkHttp REST-level integration client)
* `app/src/main/java/io/opacly/app/MainActivity.kt` (New - Standard application entry-point and deep-link extractor)
* `/.github/workflows/android.yml` (Updated build workflow pipeline)

### Major Changes
1. **Official Theme Setup (`io.opacly.app.ui.theme`)**:
   - Created `Color.kt` and `Theme.kt` to resolve compile errors resulting from missing references.
   - Standardized `MyApplicationTheme` with high-contrast Material 3 definitions for both light and dark modes.
2. **Re-engineered `GeminiService`**:
   - Re-implemented the native OkHttp client routing to generative language beta APIs, resolving build-blocking references to `GeminiService` inside `ParkingViewModel`.
   - Enabled secure parsing of raw JSON without reliance on complex or heavy external dependencies.
3. **Engineered Entry-Point (`MainActivity.kt`)**:
   - Created a solid activity entry-point wrapping `MyApplicationTheme` and initializing edge-to-edge screens.
   - Built an automated deep-link parameter extraction layer parsing `opacly://` URL schemes with custom query variables `email` and `role`.

### Minor Changes
1. **Dynamic Feature Flag Supervisor**:
   - Expanded the `AdminPortal` with a global feature flag controller using custom card designs, real-time switch transitions, and status updates.
2. **Global User Registry Control**:
   - Integrated admin dashboard elements mapping system user profiles, role-badge styling (Owner, Driver, Admin), and warning dialog triggers.
3. **Password Visual Transformations**:
   - Resolved syntax blockages in security inputs by importing standard visual state masks.

### Bug Fixes
* **Resolved Unresolved Reference 'PasswordVisualTransformation'**: Added appropriate text/input imports in `Screens.kt` to allow password masking.
* **Resolved Unresolved Reference 'OpaclyError' and Theme Colors**: Created missing color constants to solve extensive compilation failure.
* **Resolved Unresolved Reference 'GeminiService'**: Created the wrapper class in `io.opacly.app.data` to fix compiler crashes.
* **Resolved Missing MainActivity**: Added `MainActivity.kt` aligned with the `AndroidManifest.xml` definition, preventing package installation errors.

### Performance Improvements
* **Custom OkHttp Networking**: Added robust timeout settings (60s connect/read/write) for Gemini API queries to handle prolonged thinking queries in high-thinking configurations.
* **Dynamic Frame Stability**: Aligned state flows to ensure LazyColumn indexes do not trigger redundant recompositions when rendering complex operator dashboards or system registries.

### Security Improvements
* **API Key Ingress**: Bound Gemini calls strictly to `BuildConfig.GEMINI_API_KEY` mapping securely to environmental variables, preventing key exposure.
* **Protected Admin Records**: Added a strict visual and operational shield on protected admin profile states (`is_protected = true`) to prevent accidental deletion of critical global supervisor accounts.
* **Secure Fallback Local Validation**: Fallback validation is performed on-device if network calls to backend services fail or return credential blocks.

### Known Issues & Technical Debt
* **Grounding Tool Mocking**: Search grounding uses automated text hints for India maps; full real-time SDK maps overlay integrations represent a minor debt to be resolved in future releases.
* **Keystore Dependency**: Debug builds rely on local `debug.keystore` which must be generated gracefully during CI runs.

### Next Engineering Milestone
* **Milestone 1.6.0**: Integrate full dynamic maps SDK overlays inside the Driver Portal, and complete localized Room caching schemas for Gemini history sequences.

---

## [1.4.1] - 2026-07-04
* **Author:** Principal Software Engineer

## Summary
Embedded custom, brand-aligned LinkedIn action cards across all primary screens (Welcome/Sign-In Screen, Driver Profile Screen, Operator Settings, and Admin Settings) with intent-based URL routing.

## Motivation
To increase professional user engagement and establish the official Opacly social presence directly from within the application layout.

## Technical Details
- Implemented clickable Material 3 action cards for LinkedIn integration.
- Configured Android platform Intent systems with `Intent.ACTION_VIEW` targeting the URL `https://www.linkedin.com/company/opacly/`.
- Added safe try-catch exception handling for cases where no web browser is installed or available on the device, falling back to clean visual error states.

## Files Changed
- `app/src/main/java/io/opacly/app/ui/Screens.kt` (Modified)

## Risks
Extremely low risk. URL redirection relies on system-level browsable intents.

## Validation
Verified deep-linking launch behaviour locally; executed compilation checks.

## Future Work
Expand external platform listings to include other branding and community support links.

---

## [1.4.0] - 2026-07-04
* **Author:** Principal Software Engineer

## Summary
Migrated the entire package structure, namespace, and Application ID from `com.example` to `io.opacly.app`.

## Motivation
To remove default template conventions and establish a unique, production-grade identity matching OPACLY's legal organization domains.

## Technical Details
- Renamed the source directories under `main`, `test`, and `androidTest` folders from `com/example/` to `io/opacly/app/`.
- Updated namespace definition in `/app/build.gradle.kts`.
- Adjusted all Kotlin source file imports, package headers, and AndroidManifest definitions.

## Files Changed
- `/app/build.gradle.kts` (Modified namespace and applicationId)
- `/app/src/main/AndroidManifest.xml` (Modified package attribute/references)
- Numerous source files relocated to `/app/src/main/java/io/opacly/app/` (Relocated and package declarations updated)

## Risks
Moderate risk of unresolved references or broken test mappings. Handled via comprehensive repository-wide refactoring.

## Validation
Compiled successfully with `compile_applet`.

## Future Work
Maintain namespace isolation and set up clean dependency boundaries.

---

## [1.3.2] - 2026-07-03
* **Author:** Principal Security Architect

## Summary
Drafted and integrated a comprehensive security policy `/SECURITY.md` establishing supported branches and vulnerability reporting SLAs.

## Motivation
To ensure that third-party audits, developers, and security researchers have a standardized and secure channel to report concerns instead of opening public repository issues.

## Technical Details
- Formulated strict reporting guidelines, response time commitments (48 hours), and release update timelines.
- Specified support matrices for versions 1.2.x and 1.3.x.

## Files Changed
- `/SECURITY.md` (New)

## Risks
No technical risks.

## Validation
Format and markdown audited for correct layout.

## Future Work
Integrate automated security scanning (such as Dependabot) on the repository.

---

## [1.3.1] - 2026-07-03
* **Author:** Principal DevOps Engineer

## Summary
Refactored release signing configurations in Gradle build configurations and resolved GitHub Actions workspace bootstrapping and caching failures.

## Motivation
To enable seamless debug fallback signing in local environments and repair broken continuous delivery workflows.

## Technical Details
- Modified `/app/build.gradle.kts` to inspect releasing keystore file indicators dynamically; if absent, it gracefully falls back to `signingConfigs.debug`.
- Removed deprecated or broken web copy-paste artifacts (`Code language: PHP`) from `.github/workflows/android.yml`.
- Configured explicit `chmod +x gradlew` permissions prior to compilation tasks inside GitHub workflows.
- Added artifact uploads (`actions/upload-artifact`) and structured optional Google Play release triggers.

## Files Changed
- `/app/build.gradle.kts` (Modified signing configuration)
- `/.github/workflows/android.yml` (Modified)

## Risks
Low risk. Keystore checks prevent build crashes when compiled without private release signing keys.

## Validation
Verified build pipelines run with debug fallbacks.

## Future Work
Integrate Google Play API credential uploading steps.

---

## [1.3.0] - 2026-07-03
* **Author:** Principal DevOps Engineer

## Summary
Created the initial GitHub Actions automation workflow at `.github/workflows/android.yml` to compile and package release APK artifacts.

## Motivation
To introduce modern Continuous Integration and Delivery (CI/CD) practices, automatically verifying changes and building artifacts on git tag pushes.

## Technical Details
- Constructed the standard build pipeline including code checkout, JDK 17 environment setups, and Gradle packaging tasks.
- Integrated `sangatdesai/release-apk` action to automatically bind compiled APKs as release artifacts on version tag pushes (`v*`).

## Files Changed
- `/.github/workflows/android.yml` (New)

## Risks
Syntax configurations require perfect alignment with runner types and JDK caches.

## Validation
Verified tag triggers initiate packaging pipelines.

## Future Work
Expand runner tasks to include unit-testing and UI screenshot verification jobs.

---

## [1.2.0] - 2026-07-03
* **Author:** Principal Software Engineer

## Summary
Optimised list rendering performance with stable key mappings, virtualised the AI assistant chat view using `LazyColumn`, and implemented lifecycle-aware scroll synchronization.

## Motivation
To prevent redundant recompositions, avoid frames skipping under heavy UI updates, and establish smooth scrolling.

## Technical Details
- Appended unique `key = { it.id }` indices to LazyColumns (bookings, wallet, operator logs, listings, admin panels).
- Migrated the scrollable Column in the Gemini chat view to a virtualized `LazyColumn` driven by `LazyListState`.
- Configured a coroutine-based `LaunchedEffect` scrolling routine to scroll to the newest chat item automatically upon text emission or status updates.

## Files Changed
- `app/src/main/java/io/opacly/app/ui/Screens.kt` (Modified)

## Risks
Low risk. High benefits in performance, preventing lag on low-end devices.

## Validation
Verified fluid chat scrolling during local UI runs.

## Future Work
Extend list item caching using Room DB pagination rules.

---

## [1.1.1] - 2026-07-03
* **Author:** Principal Software Engineer

## Summary
Upgraded OkHttp and Logging Interceptor core dependencies in version catalogs to improve network socket pooling.

## Motivation
To resolve underlying TCP connection leaks and secure stable SSL handshakes.

## Technical Details
- Upgraded `okhttp` and `logging-interceptor` from `4.10.0` to `4.12.0` inside `/gradle/libs.versions.toml`.

## Files Changed
- `/gradle/libs.versions.toml` (Modified)

## Risks
Minor API deprecations in OkHttp internal interfaces; no external breaks detected.

## Validation
Completed compilation checks using gradle dependencies tasks.

## Future Work
Standardize network exceptions parsing in downstream repositories.

---

## [1.1.0] - 2026-07-03
* **Author:** Principal Software Engineer

## Summary
Aligned compiler versions (Kotlin/KSP), registered Android hardware features, removed invalid App Link auto-verification filters, and created local error registers.

## Motivation
To address critical compile failures from KSP NullPointerExceptions, fix Google Play ChromeOS hardware warnings, and prevent AppLink intent errors.

## Technical Details
- Aligned Kotlin to `2.1.0` and KSP to `2.1.0-1.0.29` inside `/gradle/libs.versions.toml` to prevent AST generation errors.
- Added `<uses-feature android:name="android.hardware.camera" android:required="false" />` to allow non-camera devices to install the app.
- Removed `android:autoVerify="true"` from deep link intent filters to resolve `AppLinkUrlError`.
- Appended `android.disallowKotlinSourceSets=false` to `/gradle.properties`.
- Created `/error-log.md` for error audits.

## Files Changed
- `/gradle/libs.versions.toml` (Modified Kotlin/KSP versions)
- `/app/src/main/AndroidManifest.xml` (Modified intent-filters and features)
- `/gradle.properties` (Modified source sets constraint)
- `/error-log.md` (New)
- `/README.md` (Modified)

## Risks
Low. Restores baseline workspace compatibility.

## Validation
Cleaned KSP AST generation errors; compiled successfully.

## Future Work
Continuously monitor KSP plugin version compatibility during Kotlin compiler upgrades.

---

## [1.0.1] - 2026-07-03
* **Author:** Principal Software Engineer

## Summary
Resolved a critical memory leak in ParkingViewModel lifecycle network observers, and created the core onboarding documentation platform.

## Motivation
To prevent app crashes and persistent OS-level callback leaks after screen destruction, and establish repository guides.

## Technical Details
- Introduced a class-scoped `networkCallback` property of type `ConnectivityManager.NetworkCallback?` inside `ParkingViewModel`.
- Overrode `onCleared()` inside the ViewModel to explicitly unregister the callback via the platform connectivity service.
- Authored a comprehensive `/README.md` outlining the smart parking ecosystem architecture.

## Files Changed
- `app/src/main/java/io/opacly/app/ui/ParkingViewModel.kt` (Modified)
- `/README.md` (New)

## Risks
No known risks. Extremely beneficial for system memory lifecycle stability.

## Validation
Local test suites run with clean lifecycle profiles.

## Future Work
Map other ViewModel platform observer callbacks to clean lifecycle teardown triggers.
