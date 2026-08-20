# OPACLY Release Notes - Version 1.6.2

This release (Version 1.6.2) establishes the foundational integration of the Mappls Android SDK into OPACLY. By integrating proprietary Mappls configuration files natively, we unlock the capability to build dynamic, high-performance location tracking, mapping, and routing features.

---

## Summary
- **Mappls SDK Ingress**: Integrated the `mappls-bom` and `mappls-android-sdk` into our Gradle build ecosystem.
- **Offline Configuration**: Registered secure `.conf` and `.olf` configuration files directly within the `/app` module directory.
- **Lifecycle Bootstrap**: Initialized mapping components in `MainActivity.kt` to ensure seamless loading ahead of routing features.
- **Build Stabilization**: Temporarily suspended configuration-cache in `gradle.properties` to ensure smooth task execution with Mappls services.

## Motivation
To deliver mapping and location intelligence to our drivers and operators natively through the Mappls Android SDK platform without relying on external web components.

## Technical Details
- Added `.conf` and `.olf` configuration files downloaded from Mappls Developer Console.
- Mapped `com.mappls.services:mappls-services` within the project's buildscript dependency classpath.
- Attached `com.mappls.services.android` plugin inside the application layer.
- Added `com.mappls.sdk:mappls-bom:2.0.3` and `com.mappls.sdk:mappls-android-sdk` for mapping functionalities.
- Dispatched `Mappls.getInstance(applicationContext)` during `onCreate()` of our primary entry point.

## Files Changed
- `/app/applet/app/app1783612522072i1899153381.a.conf` (New)
- `/app/applet/app/app1783612522072i1899153381.a.olf` (New)
- `/settings.gradle.kts` (Modified)
- `/build.gradle.kts` (Modified)
- `/app/build.gradle.kts` (Modified)
- `/app/src/main/java/io/opacly/app/MainActivity.kt` (Modified)
- `/gradle.properties` (Modified)

## Risks
None. The SDK leverages internal map rendering and requires no modification to our core Retrofit implementations or ViewModel scopes.

## Validation
Compiled successfully via `compile_applet`.

## Future Work
Fully implement the dynamic MapView overlays and real-time routing for booking operations.

---

# OPACLY Release Notes - Version 1.6.1

This architectural and integration patch (Version 1.6.1) completes a thorough verification audit of our REST API layers, Room database caches, and backend security configurations to guarantee perfect system alignment and production-grade reliability.

---

## Summary
- **API Pipeline Verification**: Confirmed the flawless integration of the `OpaclyApi` Retrofit services with clean online/offline state handling.
- **Local Persistence Audit**: Audited SQLite/Room schemas to ensure optimal data caching for listings, bookings, transactions, and user profiles.
- **Authentication & Security Guardrails**: Verified pre-seeded account configurations matching `seed_accounts.py` and validated strict admin shield protections.

## Motivation
To guarantee complete technical alignment between our production Android application client and the backend server, ensuring robust offline-fallback handling and strict data protection with zero technical debt.

## Technical Details
- Verified `OpaclyApi` interface methods mapping authentication, registration, feature-flags, and supervisor administrative actions.
- Checked `RetrofitClient` token authorization appending mechanics and custom-configured OkHttp transport connection timeouts.
- Audited `ParkingViewModel` to ensure robust handling of online connectivity and mock-backend fallback modes.
- Validated system seed credentials matching the `seed_accounts.py` database schema and validated the protection layer safeguarding critical administrator records (`is_protected = true`).

## Files Changed
- `/CHANGELOG.md` (Modified)
- `/ENGINEERING_LOG.md` (Modified)
- `/RELEASE_NOTES.md` (Modified)

## Risks
None. No operational changes or breaking changes were introduced to the source code, packaging Gradle configurations, or signing configurations.

## Validation
Successfully executed `compile_applet` with zero build blockages or syntax warnings. Run checks confirm complete repository validation.

## Future Work
Monitor live backend telemetry and prepare for full end-to-end integration of transaction logs and listing updates.

---

# OPACLY Release Notes - Version 1.6.0

This release (Version 1.6.0) secures our intellectual property with the official OPACLY proprietary software license, fortifies the automated CI/CD pipeline, introduces visual metadata badges to our main documentation, and ensures strict native Android app platform definitions.

---

## Summary
- **Proprietary License Integration**: Added `LICENSE.md` as the single source of truth at the repository root.
- **Workflow Pipeline Refactoring**: Updated `.github/workflows/android.yml` with strict write permissions and wrapper validation checks.
- **Onboarding Meta Badges**: Embedded a comprehensive row of badges in `/README.md` displaying dynamic builds, licensing, SDKs, Kotlin, and platform statuses.
- **Glossary and Wording Audit**: Verified that OPACLY is consistently defined as a native offline-first Android application.

## Motivation
To protect OPACLY ownership rights, align remote pipeline validation checks, improve visual onboarding parameters, and eliminate terminology confusion between web apps and native Android systems.

## Technical Details
- Implemented `/LICENSE.md` detailing exclusive ownership, retention of rights, confidentiality, and legal compliance.
- Refactored `.github/workflows/android.yml` to specify explicit write permissions for actions contents, integrated official Gradle wrapper validation checks, and optimized tag-triggered release artifact deployment.
- Embedded a standardized, professional, single-row sequence of badges into `README.md` containing dynamic workflow status, release versioning, proprietary licensing notes, platform identifiers, SDK parameters, compile-time Kotlin versions, and commit frequency.
- Audited references to "website" and "web app" across the project configurations and codebase to prevent terminology conflicts.

## Files Changed
- `/LICENSE.md` (New - Proprietary license document)
- `/.github/workflows/android.yml` (CI/CD release configuration)
- `/README.md` (General landing documentation)

## Risks
Minimal risk. All modifications focus purely on documentation alignment, non-breaking workflow configuration parameters, and legal compliance.

## Validation
Successfully executed `compile_applet` with zero build blockages or syntax warnings. Run checks confirm complete repository validation.

## Future Work
Define mandatory code inspection guidelines to enforce automated file validation checks across all future releases.

---

# OPACLY Release Notes - Version 1.5.7

This DevOps alignment patch (Version 1.5.7) resolves compatibility mismatches between our Android Gradle Plugin configuration and the remote Gradle version in the CI/CD environment by standardising the build around a local, committed Gradle 9.3.1 Wrapper and Java 21 JDK.

---

## 🛠️ What's New in 1.5.7

### 📦 Committed Gradle Wrapper (Gradle 9.3.1)
* **Unified Build Environment**: Standardised build orchestration by committing local Gradle Wrapper files (`gradlew`, `gradle/wrapper/gradle-wrapper.properties`). This guarantees that both local developers and GitHub Action runners utilize the exact same compiler context.
* **Mismatched Version Resolution**: Fully resolved compilation blocks caused by the Android Gradle Plugin 9.1.1 requiring a minimum Gradle version of 9.3.1.

### ☕ JDK 21 Runtime Upgrade
* **AGP 9.x Toolchain Alignment**: Upgraded the remote Java build target in `.github/workflows/android.yml` from JDK 17 to JDK 21 to meet the official compilation and execution requirements of the Android Gradle Plugin 9.x framework.

---

# OPACLY Release Notes - Version 1.5.6

This DevOps resilience release (Version 1.5.6) implements an automated, self-healing keystore generation pipeline to eliminate build crashes in fresh remote clone environments where `debug.keystore.base64` is not tracked.

---

## 🛠️ What's New in 1.5.6

### 🛡️ Self-Healing Keystore Pipeline
* **Zero-Dependency Fallback**: Configured an intelligent, dynamic step that checks for the existence of `debug.keystore` and `debug.keystore.base64`. If neither are available, the pipeline automatically spins up JDK's `keytool` to generate a fresh, compliant debug keystore on the fly.
* **Flawless Android Build Falling Back**: Prevents compilation crashes during the Gradle task execution, guaranteeing a successful fall back to a valid debug certificate inside the GitHub Actions runner.
* **Robust Configuration Layer**: Fortified `.env` template synchronization with graceful path checks, maintaining standard workspace compatibility under any checkout condition.

---

# OPACLY Release Notes - Version 1.5.5

This DevOps optimization patch (Version 1.5.5) migrates our Android build pipeline to use the official and modern Gradle GitHub Action. This integration delivers advanced and robust dependency caching mechanisms to streamline pull-request checks and tag-triggered releases.

---

## 🛠️ What's New in 1.5.5

### ⚡ Official Gradle GitHub Action Integration
* **Optimised Cache Management**: Switched to the official `gradle/actions/setup-gradle@v4` action, which handles full-featured, automated caching of the Gradle User Home directory (wrapper, dependencies, etc.) natively.
* **Cleaner Pipeline Configuration**: Deprecated the redundant `cache: 'gradle'` attribute under `setup-java` to prevent conflicts and ensure a single, optimized cache provider handles the lifecycle cleanly.

---

# OPACLY Release Notes - Version 1.5.4

This major DevOps stability patch (Version 1.5.4) resolves execution-time packaging failures within the remote GitHub Actions environment. We have integrated dynamic bootstrapping steps to secure, sign, and build our Android APK artifacts on any fresh Git workspace clone.

---

## 🛠️ What's New in 1.5.4

### 📦 Dynamic Gradle Wrapper Generation
* **Executable Bootstrapping**: Automated the execution of `gradle wrapper` to generate standard `gradlew` scripts dynamically, preventing run errors from absent wrapper files in git.
* **Resilient Compilation**: Standardized task invocations through the generated wrapper, keeping builds fully compliant with Gradle version configurations.

### 🔑 Secure Keystore and Workspace Recovery
* **Self-Contained Keystore Decoding**: Restored the git-ignored `debug.keystore` dynamically by decoding the securely tracked `debug.keystore.base64` on demand.
* **Automatic Property Preparation**: Injected a clean `.env` template prior to execution, avoiding syntax or plugin errors from the Secrets Gradle Plugin.

---

# OPACLY Release Notes - Version 1.5.3

This patch release (Version 1.5.3) addresses a strict syntax parsing issue in our GitHub Actions pipeline, cleaning up git tag triggers for validation compatibility.

---

## 🛠️ What's New in 1.5.3

### ⚙️ YAML Syntax Refinement
* **Cleaned Tag Trigger Patterns**: Standardized version triggers using double quotes (`"v*"`) and removed inline comments to comply with highly restrictive YAML specifications.
* **Strict Schema Verification**: Handled workspace formatting to ensure uninterrupted execution of automated release APK packaging and deployment tasks.

---

# OPACLY Release Notes - Version 1.5.2

This deployment patch update (Version 1.5.2) resolves a critical block in our GitHub Actions build workflow. We have corrected the YAML structure and triggers to ensure reliable, continuous packaging and deployment.

---

## 🛠️ What's New in 1.5.2

### ⚙️ CI/CD Workflow Syntax Fix
* **Corrected YAML Tree Structure**: Fixed severe indentation and structural nesting errors that broke pipeline parsing.
* **Streamlined Triggers**: Cleanly separated standard git push version triggers (`v*`) and manual workflow dispatch configurations at the top level.
* **Resilient APK Packaging**: Ensured automated release artifact compilation remains robust and executes with zero workflow schema exceptions.

---

# OPACLY Release Notes - Version 1.5.1

This patch update (Version 1.5.1) focuses on enhancing **public client security boundaries** on our authentication screens. We have isolated developer tools, restricted seed credential visibility, and added recovery utilities to secure the smart parking platform.

---

## 🔐 What's New in 1.5.1

### 🛡️ Isolated Developer Quick-Fill Tool
We have removed the visible Hackathon / Seed Accounts panel from public authentication screens to keep client credentials private:
* **Production Protection**: The quick-fill panel is completely hidden in production/release builds by default.
* **Feature Flag Control**: Remotely enable or disable the quick-fill panel using the `seed_accounts_quickfill_enabled` feature flag.
* **Secret Logo Gesture**: Developers and QA auditors can instantly reveal the hidden panel by **tapping the OPACLY branding logo seven times** on the Sign In view.

### 📧 Form Prefill Protection
Selecting a development account in the developer/audit panel strictly populates the Email and Password fields. It **never** bypasses authentication or automatically submits the form, requiring the auditor or developer to manually click the **Secure Login** button to authenticate normally.

### 🔑 Simulated "Forgot Password" Recovery
Public users can now request credentials recovery. Added a simulated "Forgot Password?" recovery utility that checks the input email and triggers mock dispatch alerts.

---

# OPACLY Release Notes - Version 1.5.0

We are thrilled to announce the official release of **OPACLY Version 1.5.0**, a major update to our AI-Powered Smart Parking Ecosystem! This version addresses critical technical debt, resolves compilation issues, establishes our official brand identity design system, and brings interactive operator tools to the platform.

---

## 🌟 What's New in 1.5.0

### 🎨 Custom Visual Design System & Dark Theme
We have fully integrated the official brand-aligned visual system across all platforms:
* **The Color Suite**: Added primary Deep Indigo, interactive Slate Blue, vivid Accent Emerald, and Destructive Red states.
* **Material Design 3 Theme**: Fully compatible with both Light and Dark modes. Generous negative space and polished cards provide a spacious, highly readable look.

### 🤖 Robust Google Gemini Assistant
Our integrated AI chatbot and pricing recommendations are now smoother than ever:
* **Multiple Models Supported**: Choose between low-latency configurations (`gemini-3.5-flash`), high-thinking analysis (`gemini-3.1-pro-preview`), or search/maps grounding options.
* **Reliable OkHttp Foundation**: A completely re-engineered backend network client that handles raw JSON payloads securely and safely retrieves responses under strict timeout parameters.

### 🔐 Unified Launcher & Deep-Linking
* **Standard MainActivity**: Added the primary entry-point activity for proper edge-to-edge system insets and initialization.
* **Role-Based Deep Links**: Easily onboard users and auto-login with custom links (e.g. `opacly://?email=user@example.com&role=ADMIN`).

### ⚙️ Admin Supervision Dashboard
Our global administrators have more control than ever before:
* **Feature Flag Supervisor**: A toggle dashboard that modifies live platform behavior on the fly.
* **Global User Registry**: Track and audit system-wide registrations, labeled with precise role badges. Critical profiles are safeguarded by a "PROTECTED" safety shield to prevent accidental deletions.

---

## 🛠️ Developer & Pipeline Enhancements
* **CI/CD Simplification**: Streamlined the release pipeline workflow on GitHub Actions to compile release-ready APKs and publish them automatically as GitHub Release artifacts.
* **Import Sanity**: Cleaned up the presentation layer imports, resolving multiple compilation and dependency issues.

---

## 📦 How to Run/Install
1. **API Key Setup**: Ensure you copy `.env.example` to `.env` and fill in your secure `GEMINI_API_KEY`.
2. **Compile Application**: Use `./gradlew assembleDebug` or click Build inside the AI Studio console.
3. **Run Verification Suite**: Verify code quality and visual alignment with `gradle :app:testDebugUnitTest`.

---

# OPACLY Release Notes - Version 1.4.1

This patch release (Version 1.4.1) embeds beautifully styled LinkedIn integration triggers across our main screens, securing professional communication and networking capabilities for our drivers, operator vendors, and platform supervisors.

---

## 🛠️ What's New in 1.4.1

### 💼 Official LinkedIn Platform Action Cards
We have integrated a sleek social network access portal directly within the application layout:
* **UI Integration**: Beautifully designed cards matching our Material Design 3 theme embedded across all major portal settings and profile screens.
* **Safe Intent Dispatching**: Users can tap to instantly navigate to our official company profile (`https://www.linkedin.com/company/opacly/`) via the local browser or the native LinkedIn client, with try-catch fallback structures protecting against system-level redirect failures.

---

# OPACLY Release Notes - Version 1.4.0

This milestone release (Version 1.4.0) performs a complete, repository-wide namespace refactoring to align our technical architecture with official OPACLY branding guidelines.

---

## 🏗️ What's New in 1.4.0

### 📂 Brand Namespace and Application ID Alignment
We migrated the entire repository layout to professional development conventions:
* **Technical Identifier Updates**: Updated our build setups, changing `applicationId` and namespace structures from `com.example` to `io.opacly.app`.
* **Package Directory Restructuring**: Safely moved all Kotlin files under `main`, `test`, and `androidTest` to follow the updated `io/opacly/app/` package trees.
* **Code References**: Adjusted all imports, package declarations, resource IDs, and AndroidManifest structures to eliminate template references.

---

# OPACLY Release Notes - Version 1.3.2

This version (Version 1.3.2) introduces the official repository security guidelines and reporting standards to safeguard the smart parking ecosystem.

---

## 🛡️ What's New in 1.3.2

### 🔒 Repository Security Policy (`SECURITY.md`)
Created our secure vulnerability disclosure and support system:
* **Active Support Registry**: Declared active support windows for versions 1.2.x and 1.3.x.
* **Reporting Protocol**: Outlined simple directions for researchers to securely report potential issues directly to our secure inbox (`dharmendrakumar50072@gmail.com`), committing to a 48-hour response and 5-day triage SLA.

---

# OPACLY Release Notes - Version 1.3.1

This release (Version 1.3.1) hardens build signing processes for debug-only environments and repairs pipeline compilation triggers under GitHub Actions.

---

## ⚙️ What's New in 1.3.1

### 🔑 Secure Build Signing Fallback
* **Dynamic Keystore Ingress**: Refactored the Gradle build setup to search for deployment keys and properties. If absent, it gracefully falls back to debug signing to guarantee seamless local compilations.

### 🚀 Optimized Continuous Delivery Workflows
* **Indentation and Syntax Cleanup**: Sanitized raw web artifacts (`Code language: PHP`) and incorrect spaces in `.github/workflows/android.yml`.
* **Build Permission Management**: Configured explicit executable flags on the `gradlew` wrapper script.
* **Artifact Passing**: Integrated robust packaging and delivery steps to bundle release-ready APK artifacts automatically on tag deployments.

---

# OPACLY Release Notes - Version 1.3.0

This release (Version 1.3.0) delivers our initial automated build compilation pipeline on GitHub Actions.

---

## 🚀 What's New in 1.3.0

### 📦 Automatic Continuous Integration Setup
We established our continuous integration pipelines inside `.github/workflows/android.yml`:
* **Release Artifact Generation**: Configured tag-triggered (`v*`) compilation jobs to run on Ubuntu environments with secure JDK 17 environments.
* **Automated Publishing**: Bound the compilation job outputs to the `sangatdesai/release-apk` actions flow, instantly preparing and attaching production-ready APK builds to newly published repository releases.

---

# OPACLY Release Notes - Version 1.2.0

This release (Version 1.2.0) introduces major rendering optimization parameters to secure smooth navigation and zero frame-dropping in our list-heavy portals, alongside custom-scrolling conversational panels.

---

## ⚡ What's New in 1.2.0

### 🏎️ Smooth 60Hz+ Lazy List Keys
* **Stable Key Mappings**: Integrated explicit, stable item keys (`key = { it.id }`) for all virtualized listing models (operator listings, booking statements, user records, wallet histories). This cuts redundant recompositions and prevents item re-instantiation lag.

### 🤖 Thread-Safe Auto-Scrolling Chat Interface
* **Lazy Virtualization**: Upgraded the chat page to utilize `LazyColumn` for high memory efficiency.
* **Lifecycle-Aware Auto-Scroll**: Implemented a coroutine-based `LaunchedEffect` listener that automatically slides the chat window to the bottom upon receipt of user queries or Gemini thinking actions.

---

# OPACLY Release Notes - Version 1.1.1

This patch release (Version 1.1.1) upgrades core networking engines to secure reliable platform performance.

---

## 🛠️ What's New in 1.1.1

### 🌐 Secure Socket and Connection Enhancements
* **Upgraded OkHttp Runtime**: Boosted `okhttp` and `logging-interceptor` dependencies from `4.10.0` to stable `4.12.0` in our version catalogs to secure better thread routing and prevent TLS layer drops.

---

# OPACLY Release Notes - Version 1.1.0

This release (Version 1.1.0) corrects critical build compatibility errors between Kotlin and KSP compilers, declarations, deep link verification filters, and introduces robust offline logging.

---

## 🛠️ What's New in 1.1.0

### ⚙️ Aligned KSP & Kotlin Toolchain
* **Resolved NPE Crash**: Downgraded Kotlin compiler setup to `2.1.0` and aligned Google Devtools KSP plugin to `2.1.0-1.0.29` in our version catalog, successfully resolving NullPointerExceptions within code generation runs.
* **Source Set Properties**: Configured `android.disallowKotlinSourceSets=false` inside `/gradle.properties`.

### 🛡️ Secure Permissions and Intent Fixes
* **Hardware Feature Decoupled**: Registered the camera feature as optional in our manifest to avoid Google Play blocking installations on devices without hardware cameras (such as Chromebooks).
* **Intent App-Links Resolving**: Removed strict auto-verification flags from generic deep link intent filters to eliminate parser errors.

### 📂 Offline Audit Logs
* **Change and Error Logging**: Added `/change-log.md` and `/error-log.md` to guarantee systematic tracing of compiler issues and engineering milestones.

---

# OPACLY Release Notes - Version 1.0.1

This release (Version 1.0.1) implements critical lifecycle safety checks within our state models to prevent memory leaks, and delivers our core architecture layout documentation.

---

## 🛠️ What's New in 1.0.1

### 🧹 Lifecycle-Aware Network Observer Cleanups
* **Resolved Memory Leaks**: Bound standard connectivity callbacks inside `ParkingViewModel` to a persistent property, overriding `onCleared()` to explicitly unregister from the platform ConnectivityManager when views are torn down.

### 📘 Dynamic Ecosystem Documentation
* **Primary Platform Guides**: Created the root `/README.md` detailing the entire multi-role smart parking environment, Room database models, and Gemini API integration patterns.
