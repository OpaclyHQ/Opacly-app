# OPACLY Engineering Log

This log is the official engineering record for the **OPACLY** Android application, documenting architecture refactoring, compilation fixes, dependency updates, and feature rollouts.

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
